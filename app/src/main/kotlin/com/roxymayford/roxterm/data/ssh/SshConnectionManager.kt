package com.roxymayford.roxterm.data.ssh

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.data.security.CryptoProviderInitializer
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.RemoteDirEntry
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.RemoteStatInfo
import com.roxymayford.roxterm.domain.repository.SftpBrowseChannel
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshLocalPortForward
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.domain.repository.VaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.OpenFailException
import net.schmizz.sshj.connection.channel.direct.LocalPortForwarder
import net.schmizz.sshj.connection.channel.direct.Parameters
import net.schmizz.sshj.connection.channel.direct.Session
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.RenameFlags
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException
import net.schmizz.sshj.transport.TransportException
import net.schmizz.sshj.userauth.UserAuthException
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Mengelola satu instance [SSHClient] aktif di atas [Dispatchers.IO] dengan Strict TOFU dan timeout ketat.
 */
class SshConnectionManager(
    private val vaultRepository: VaultRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) : SshRepository {

    private val lifecycleMutex = Mutex()
    private var activeClient: SSHClient? = null
    private var activeProfile: SshProfile? = null

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    override suspend fun connect(profile: SshProfile): SshResult<Unit> = withContext(dispatchers.io) {
        lifecycleMutex.withLock {
            CryptoProviderInitializer.ensureInitialized()
            closeClientQuietly()

            val hostLabel = "${profile.username}@${profile.host}:${profile.port}"
            _connectionState.value = ConnectionState.Connecting(hostLabel)

            val privateKeyPem = vaultRepository.loadPrivateKeyText(profile.keyAlias)
            if (privateKeyPem == null) {
                val msg = "Private key '${profile.keyAlias}' belum dibuat atau diimpor."
                _connectionState.value = ConnectionState.Failed(msg)
                return@withLock SshResult.Failure.AuthenticationFailed(msg)
            }

            val existingPin = vaultRepository.getHostKeyPin(profile.host, profile.port)
            val verifier = PinningHostKeyVerifier(
                expectedHost = profile.host,
                expectedPort = profile.port,
                existingPin = existingPin
            )

            val clientConfig = buildStableSshConfig()
            val client = SSHClient(clientConfig)
            client.connectTimeout = CONNECT_TIMEOUT_MS
            client.timeout = SOCKET_TIMEOUT_MS
            client.connection.keepAlive.keepAliveInterval = KEEP_ALIVE_SECONDS
            client.addHostKeyVerifier(verifier)

            return@withLock try {
                val startNs = System.nanoTime()
                client.connect(profile.host, profile.port)

                val keyProvider = client.loadKeys(privateKeyPem, null, null)
                client.authPublickey(profile.username, keyProvider)

                val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                activeClient = client
                activeProfile = profile
                _connectionState.value = ConnectionState.Connected(
                    hostLabel = hostLabel,
                    serverLatencyMs = latencyMs
                )
                SafeLogger.i(TAG, "Connected to $hostLabel latencyMs=$latencyMs")
                SshResult.Success(Unit)
            } catch (e: CancellationException) {
                closeClientQuietly(client)
                _connectionState.value = ConnectionState.Disconnected
                throw e
            } catch (e: UserAuthException) {
                closeClientQuietly(client)
                val msg = "Autentikasi kunci publik ditolak server untuk user '${profile.username}'."
                _connectionState.value = ConnectionState.Failed(msg)
                SafeLogger.w(TAG, "SSH publickey auth failed for $hostLabel", e)
                SshResult.Failure.AuthenticationFailed(msg)
            } catch (e: TransportException) {
                closeClientQuietly(client)
                mapTransportFailure(verifier.outcome, e)
            } catch (e: UnknownHostException) {
                closeClientQuietly(client)
                val msg = "Host '${profile.host}' tidak ditemukan (DNS gagal)."
                _connectionState.value = ConnectionState.Failed(msg)
                SshResult.Failure.NetworkUnreachable(msg)
            } catch (e: SocketTimeoutException) {
                closeClientQuietly(client)
                val msg = "Koneksi ke ${profile.host}:${profile.port} habis waktu (${CONNECT_TIMEOUT_MS / 1000}d)."
                _connectionState.value = ConnectionState.Failed(msg)
                SshResult.Failure.NetworkUnreachable(msg)
            } catch (e: IOException) {
                closeClientQuietly(client)
                val msg = e.message ?: "Gagal menjangkau server SSH."
                _connectionState.value = ConnectionState.Failed(msg)
                SafeLogger.w(TAG, "SSH IO failure to $hostLabel", e)
                SshResult.Failure.NetworkUnreachable(msg)
            } catch (e: Exception) {
                closeClientQuietly(client)
                val msg = e.message ?: "Kesalahan tidak terduga saat menghubungkan SSH."
                _connectionState.value = ConnectionState.Failed(msg)
                SafeLogger.e(TAG, "Unexpected SSH connect error", e)
                SshResult.Failure.UnknownError(msg)
            }
        }
    }

    override suspend fun disconnect() {
        withContext(dispatchers.io) {
            lifecycleMutex.withLock {
                closeClientQuietly()
                activeProfile = null
                _connectionState.value = ConnectionState.Disconnected
                SafeLogger.i(TAG, "Disconnected active SSH session")
            }
        }
    }

    override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> {
        return withContext(dispatchers.io) {
            val client = lifecycleMutex.withLock { activeClient }
            if (client == null || !client.isConnected) {
                _connectionState.value = ConnectionState.Disconnected
                return@withContext SshResult.Failure.NetworkUnreachable("Tidak ada koneksi SSH yang aktif.")
            }

            val clampedTimeoutSeconds = timeoutSeconds.coerceIn(1L, MAX_EXEC_TIMEOUT_SECONDS)
            try {
                withTimeout(clampedTimeoutSeconds * 1_000L) {
                    client.startSession().use { session ->
                        val cmd = session.exec(command)
                        coroutineScope {
                            // Pastikan pembatalan/timeout langsung menutup kanal sebelum menunggu anak pembaca stream.
                            val closeOnCancel = launch(start = CoroutineStart.UNDISPATCHED) {
                                suspendCancellableCoroutine<Unit> { continuation ->
                                    continuation.invokeOnCancellation {
                                        runCatching { cmd.close() }
                                        runCatching { session.close() }
                                    }
                                }
                            }
                            try {
                                val stdoutDeferred = async {
                                    cmd.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                                }
                                val stderrDeferred = async {
                                    cmd.errorStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                                }
                                cmd.join(clampedTimeoutSeconds, TimeUnit.SECONDS)
                                val stdoutText = stdoutDeferred.await()
                                val stderrText = stderrDeferred.await()

                                val exitStatus = cmd.exitStatus
                                if (exitStatus == null || exitStatus == 0) {
                                    SshResult.Success(stdoutText)
                                } else {
                                    val combined = stderrText.ifBlank { stdoutText }.trim()
                                    SshResult.Failure.CommandRejected(
                                        "Exit $exitStatus: ${combined.ifBlank { "Perintah gagal." }}"
                                    )
                                }
                            } finally {
                                closeOnCancel.cancel()
                                runCatching { cmd.close() }
                            }
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                SafeLogger.w(TAG, "SSH command timed out after ${clampedTimeoutSeconds}s", e)
                SshResult.Failure.NetworkUnreachable(
                    "Perintah SSH habis waktu (${clampedTimeoutSeconds}d)."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                SafeLogger.w(TAG, "SSH command execution failed", e)
                _connectionState.value = ConnectionState.Failed("Koneksi SSH terputus.")
                SshResult.Failure.NetworkUnreachable(formatTransportIoError(e, "Koneksi SSH terputus."))
            } catch (e: Exception) {
                SafeLogger.e(TAG, "Unexpected SSH exec failure", e)
                SshResult.Failure.UnknownError(e.message ?: "Gagal menjalankan perintah SSH.")
            }
        }
    }

    override suspend fun openTmuxPtySession(
        sessionName: String,
        cols: Int,
        rows: Int,
        widthPx: Int,
        heightPx: Int
    ): SshResult<SshPtySession> {
        val validSessionName = try {
            ShellQuoteEscaper.validateSessionName(sessionName)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Nama sesi tmux tidak valid.")
        }

        return withContext(dispatchers.io) {
            val client = lifecycleMutex.withLock { activeClient }
            if (client == null || !client.isConnected) {
                _connectionState.value = ConnectionState.Disconnected
                return@withContext SshResult.Failure.NetworkUnreachable("Tidak ada koneksi SSH yang aktif.")
            }

            val safeCols = cols.coerceAtLeast(1)
            val safeRows = rows.coerceAtLeast(1)
            val safeWidthPx = widthPx.coerceAtLeast(0)
            val safeHeightPx = heightPx.coerceAtLeast(0)

            var session: Session? = null
            var command: Session.Command? = null
            try {
                session = client.startSession()
                session.allocatePTY(
                    PTY_TERM_TYPE,
                    safeCols,
                    safeRows,
                    safeWidthPx,
                    safeHeightPx,
                    emptyMap()
                )
                val quotedName = ShellQuoteEscaper.escapeSingleQuotes(validSessionName)
                // Aktifkan mouse mode pada sesi tmux target sebelum attach agar gulir sentuh dan roda mouse bekerja di luar kotak.
                command = session.exec(
                    "tmux set-option -t $quotedName mouse on >/dev/null 2>&1; " +
                        "exec tmux attach-session -t $quotedName"
                )
                SafeLogger.i(TAG, "Opened tmux PTY session (${safeCols}x$safeRows)")
                SshResult.Success(
                    SshjPtySession(
                        sessionName = validSessionName,
                        client = client,
                        session = session,
                        command = command
                    )
                )
            } catch (e: CancellationException) {
                runCatching { command?.close() }
                runCatching { session?.close() }
                throw e
            } catch (e: IOException) {
                runCatching { command?.close() }
                runCatching { session?.close() }
                SafeLogger.w(TAG, "Failed to open tmux PTY session", e)
                SshResult.Failure.NetworkUnreachable(e.message ?: "Gagal membuka saluran PTY tmux.")
            } catch (e: Exception) {
                runCatching { command?.close() }
                runCatching { session?.close() }
                SafeLogger.e(TAG, "Unexpected error opening tmux PTY session", e)
                SshResult.Failure.UnknownError(e.message ?: "Kesalahan tidak terduga saat membuka PTY.")
            }
        }
    }

    override suspend fun openSftpChannel(): SshResult<SftpTransferChannel> {
        return withContext(dispatchers.io) {
            val client = lifecycleMutex.withLock { activeClient }
            if (client == null || !client.isConnected) {
                _connectionState.value = ConnectionState.Disconnected
                return@withContext SshResult.Failure.NetworkUnreachable("Tidak ada koneksi SSH yang aktif.")
            }

            try {
                val sftpClient = client.newSFTPClient()
                SafeLogger.i(TAG, "Opened SFTP transfer channel over active SSH session")
                SshResult.Success(
                    SshjSftpTransferChannel(
                        client = client,
                        sftpClient = sftpClient,
                        dispatchers = dispatchers,
                        onTransportBroken = {
                            _connectionState.value = ConnectionState.Failed("Koneksi SSH terputus.")
                        }
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                SafeLogger.w(TAG, "Failed to open SFTP channel", e)
                if (!client.isConnected) {
                    _connectionState.value = ConnectionState.Failed("Koneksi SSH terputus.")
                }
                SshResult.Failure.NetworkUnreachable(formatTransportIoError(e, "Gagal membuka saluran SFTP."))
            } catch (e: Exception) {
                SafeLogger.e(TAG, "Unexpected error opening SFTP channel", e)
                SshResult.Failure.UnknownError(e.message ?: "Kesalahan tidak terduga saat membuka SFTP.")
            }
        }
    }

    override suspend fun openLocalPortForward(
        serverSocket: ServerSocket,
        remoteHost: String,
        remotePort: Int
    ): SshResult<SshLocalPortForward> = withContext(dispatchers.io) {
        val client = lifecycleMutex.withLock { activeClient }
        if (client == null || !client.isConnected) {
            _connectionState.value = ConnectionState.Disconnected
            return@withContext SshResult.Failure.NetworkUnreachable("Tidak ada koneksi SSH yang aktif.")
        }

        try {
            val params = Parameters("127.0.0.1", serverSocket.localPort, remoteHost, remotePort)
            val forwarder = client.newLocalPortForwarder(params, serverSocket)
            SafeLogger.i(
                TAG,
                "Opened local port forward 127.0.0.1:${serverSocket.localPort} -> $remoteHost:$remotePort"
            )
            SshResult.Success(
                SshjLocalPortForward(
                    client = client,
                    forwarder = forwarder,
                    serverSocket = serverSocket,
                    remoteHost = remoteHost,
                    remotePort = remotePort
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            SafeLogger.w(TAG, "Failed to open local port forward", e)
            SshResult.Failure.NetworkUnreachable(formatTransportIoError(e, "Gagal membuka tunnel port lokal."))
        } catch (e: Exception) {
            SafeLogger.e(TAG, "Unexpected error opening local port forward", e)
            SshResult.Failure.UnknownError(e.message ?: "Kesalahan tidak terduga saat membuka tunnel.")
        }
    }

    override suspend fun openBrowseSftpChannel(): SshResult<SftpBrowseChannel> {
        return withContext(dispatchers.io) {
            val client = lifecycleMutex.withLock { activeClient }
            if (client == null || !client.isConnected) {
                _connectionState.value = ConnectionState.Disconnected
                return@withContext SshResult.Failure.NetworkUnreachable("Tidak ada koneksi SSH yang aktif.")
            }

            try {
                val sftpClient = client.newSFTPClient()
                SafeLogger.i(TAG, "Opened isolated SFTP browse channel over active SSH session")
                SshResult.Success(
                    SshjSftpBrowseChannel(
                        client = client,
                        sftpClient = sftpClient,
                        dispatchers = dispatchers
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                SafeLogger.w(TAG, "Failed to open SFTP browse channel", e)
                if (!client.isConnected) {
                    _connectionState.value = ConnectionState.Failed("Koneksi SSH terputus.")
                }
                SshResult.Failure.NetworkUnreachable(
                    formatTransportIoError(e, "Gagal membuka saluran SFTP Outbox.")
                )
            } catch (e: Exception) {
                SafeLogger.e(TAG, "Unexpected error opening SFTP browse channel", e)
                SshResult.Failure.UnknownError(e.message ?: "Kesalahan tidak terduga saat membuka SFTP Outbox.")
            }
        }
    }

    private fun mapTransportFailure(
        outcome: PinningHostKeyVerifier.VerificationOutcome,
        cause: TransportException
    ): SshResult.Failure {
        return when (outcome) {
            is PinningHostKeyVerifier.VerificationOutcome.UntrustedNewKey -> {
                _connectionState.value = ConnectionState.AwaitingHostKeyTrust(outcome.pendingPin)
                SshResult.Failure.HostKeyUntrusted(outcome.pendingPin)
            }
            is PinningHostKeyVerifier.VerificationOutcome.Mismatch -> {
                _connectionState.value = ConnectionState.HostKeyMismatch(outcome.info)
                SshResult.Failure.HostKeyMismatch(outcome.info)
            }
            is PinningHostKeyVerifier.VerificationOutcome.VerificationError -> {
                _connectionState.value = ConnectionState.Failed(outcome.reason)
                SshResult.Failure.NetworkUnreachable(outcome.reason)
            }
            PinningHostKeyVerifier.VerificationOutcome.NotInvoked,
            PinningHostKeyVerifier.VerificationOutcome.Verified -> {
                val msg = cause.message ?: "Gagal melakukan jabat tangan SSH."
                _connectionState.value = ConnectionState.Failed(msg)
                SafeLogger.w(TAG, "SSH transport error", cause)
                SshResult.Failure.NetworkUnreachable(msg)
            }
        }
    }

    private fun closeClientQuietly(target: SSHClient? = activeClient) {
        if (target == activeClient) {
            activeClient = null
        }
        try {
            if (target != null && target.isConnected) {
                target.disconnect()
            } else {
                target?.close()
            }
        } catch (ignored: Exception) {
            SafeLogger.d(TAG, "Ignored close error: ${ignored.message.orEmpty()}")
        }
    }

    /**
     * Pembungkus saluran PTY SSHJ aktif yang hanya melepas (*detach*) klien saat ditutup.
     */
    private class SshjPtySession(
        override val sessionName: String,
        private val client: SSHClient,
        private val session: Session,
        private val command: Session.Command
    ) : SshPtySession {

        private val closed = AtomicBoolean(false)

        override val inputStream: InputStream = command.inputStream

        override val outputStream: OutputStream = command.outputStream

        override val isOpen: Boolean
            get() = !closed.get() && client.isConnected && command.isOpen && session.isOpen

        override fun resizeWindow(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
            if (closed.get() || !client.isConnected) return
            val safeCols = cols.coerceAtLeast(1)
            val safeRows = rows.coerceAtLeast(1)
            val safeWidthPx = widthPx.coerceAtLeast(0)
            val safeHeightPx = heightPx.coerceAtLeast(0)
            val shellView = (command as? Session.Shell) ?: (session as? Session.Shell) ?: return
            try {
                shellView.changeWindowDimensions(safeCols, safeRows, safeWidthPx, safeHeightPx)
            } catch (e: IOException) {
                SafeLogger.w(TAG, "PTY window resize failed", e)
            }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            // Menutup saluran PTY hanya melepas klien `tmux attach-session`; sesi server tetap berjalan.
            runCatching { command.close() }
            runCatching { session.close() }
        }
    }

    /**
     * Pembungkus saluran SFTP SSHJ untuk unggah streaming ber-chunk aman (`<= 32 KiB`)
     * dengan dukungan offset resume serta tanpa menahan [lifecycleMutex].
     */
    private class SshjSftpTransferChannel(
        private val client: SSHClient,
        private val sftpClient: SFTPClient,
        private val dispatchers: AppDispatchers,
        private val onTransportBroken: () -> Unit
    ) : SftpTransferChannel {

        private val closed = AtomicBoolean(false)

        override suspend fun statSizeOrNull(remotePath: String): SshResult<Long?> {
            return runSftpOperation("Gagal memeriksa status berkas remote.") {
                sftpClient.statExistence(remotePath)?.size
            }
        }

        override suspend fun uploadFileFromOffset(
            localFile: File,
            remotePartPath: String,
            resumeOffset: Long,
            onProgressBytes: (Long) -> Unit
        ): SshResult<Long> = withContext(dispatchers.io) {
            if (closed.get() || !client.isConnected) {
                return@withContext SshResult.Failure.NetworkUnreachable("Saluran SFTP sudah terputus.")
            }
            if (!localFile.isFile) {
                return@withContext SshResult.Failure.CommandRejected("Berkas staging lokal tidak ditemukan.")
            }

            val safeResumeOffset = resumeOffset.coerceAtLeast(0L)
            val openModes = if (safeResumeOffset <= 0L) {
                EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC)
            } else {
                EnumSet.of(OpenMode.WRITE, OpenMode.CREAT)
            }

            try {
                localFile.inputStream().buffered().use { input ->
                    if (safeResumeOffset > 0L) {
                        skipExact(input, safeResumeOffset)
                    }
                    sftpClient.open(remotePartPath, openModes).use { remoteFile ->
                        val remoteMaxPacket = runCatching {
                            sftpClient.getSFTPEngine().getSubsystem().getRemoteMaxPacketSize()
                        }.getOrDefault(MAX_SFTP_CHUNK_BYTES)
                        val overhead = runCatching {
                            remoteFile.outgoingPacketOverhead
                        }.getOrDefault(DEFAULT_SFTP_OVERHEAD_BYTES)
                        val chunkSize = (remoteMaxPacket - overhead)
                            .coerceIn(MIN_SFTP_CHUNK_BYTES, MAX_SFTP_CHUNK_BYTES)

                        val buffer = ByteArray(chunkSize)
                        var currentOffset = safeResumeOffset
                        onProgressBytes(currentOffset)

                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val bytesRead = input.read(buffer)
                            if (bytesRead <= 0) break
                            remoteFile.write(currentOffset, buffer, 0, bytesRead)
                            currentOffset += bytesRead
                            onProgressBytes(currentOffset)
                            // Beri giliran agar saluran PTY & polling tmux di koneksi tunggal tidak terhambat.
                            yield()
                        }
                        sftpClient.chmod(remotePartPath, SftpTransferChannel.DEFAULT_FILE_PERMISSIONS)
                        SshResult.Success(currentOffset)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                SafeLogger.w(TAG, "SFTP upload chunk IO failure at offset", e)
                if (!client.isConnected) {
                    onTransportBroken()
                }
                SshResult.Failure.NetworkUnreachable(formatTransportIoError(e, "Transfer SFTP terputus."))
            } catch (e: Exception) {
                SafeLogger.e(TAG, "Unexpected SFTP upload failure", e)
                SshResult.Failure.UnknownError(e.message ?: "Kesalahan tidak terduga saat transfer SFTP.")
            }
        }

        override suspend fun writeSmallTextFile(
            remotePath: String,
            content: String,
            permissionsMode: Int
        ): SshResult<Unit> {
            return runSftpOperation("Gagal menulis metadata ke server.") {
                val payload = content.toByteArray(Charsets.UTF_8)
                sftpClient.open(
                    remotePath,
                    EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC)
                ).use { remoteFile ->
                    var offset = 0
                    while (offset < payload.size) {
                        currentCoroutineContext().ensureActive()
                        val chunk = minOf(MAX_SFTP_CHUNK_BYTES, payload.size - offset)
                        remoteFile.write(offset.toLong(), payload, offset, chunk)
                        offset += chunk
                    }
                }
                sftpClient.chmod(remotePath, permissionsMode)
            }
        }

        override suspend fun readSmallTextFileOrNull(
            remotePath: String,
            maxBytes: Int
        ): SshResult<String?> {
            return runSftpOperation("Gagal membaca berkas teks dari server.") {
                val attrs = sftpClient.statExistence(remotePath) ?: return@runSftpOperation null
                if (attrs.size > maxBytes.toLong()) {
                    throw IllegalArgumentException(
                        "Ukuran berkas server melebihi batas aman (${maxBytes / 1024} KB)."
                    )
                }
                val buffer = ByteArray(MAX_SFTP_CHUNK_BYTES)
                val output = ByteArrayOutputStream(attrs.size.toInt().coerceIn(256, maxBytes))
                sftpClient.open(remotePath, EnumSet.of(OpenMode.READ)).use { remoteFile ->
                    var offset = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = remoteFile.read(offset, buffer, 0, buffer.size)
                        if (read <= 0) break
                        if (output.size() + read > maxBytes) {
                            throw IllegalArgumentException(
                                "Ukuran berkas server melebihi batas aman (${maxBytes / 1024} KB)."
                            )
                        }
                        output.write(buffer, 0, read)
                        offset += read
                    }
                }
                output.toString(Charsets.UTF_8.name())
            }
        }

        override suspend fun chmod(remotePath: String, permissionsMode: Int): SshResult<Unit> {
            return runSftpOperation("Gagal mengatur izin berkas remote.") {
                sftpClient.chmod(remotePath, permissionsMode)
            }
        }

        override suspend fun rename(oldPath: String, newPath: String): SshResult<Unit> {
            return runSftpOperation("Gagal mengganti nama berkas remote.") {
                try {
                    sftpClient.rename(oldPath, newPath, EnumSet.of(RenameFlags.OVERWRITE))
                } catch (e: SFTPException) {
                    if (e.statusCode == Response.StatusCode.FAILURE ||
                        e.statusCode == Response.StatusCode.OP_UNSUPPORTED
                    ) {
                        try {
                            sftpClient.rm(newPath)
                        } catch (rmEx: SFTPException) {
                            if (rmEx.statusCode != Response.StatusCode.NO_SUCH_FILE) {
                                throw rmEx
                            }
                        }
                        sftpClient.rename(oldPath, newPath)
                    } else {
                        throw e
                    }
                }
            }
        }

        override suspend fun removeIfExists(remotePath: String): SshResult<Unit> {
            return runSftpOperation("Gagal menghapus berkas remote.") {
                try {
                    sftpClient.rm(remotePath)
                } catch (e: SFTPException) {
                    if (e.statusCode != Response.StatusCode.NO_SUCH_FILE) {
                        throw e
                    }
                }
            }
        }

        override suspend fun removeDirectoryIfExists(remotePath: String): SshResult<Unit> {
            return runSftpOperation("Gagal menghapus direktori remote.") {
                try {
                    sftpClient.rmdir(remotePath)
                } catch (e: SFTPException) {
                    if (e.statusCode != Response.StatusCode.NO_SUCH_FILE) {
                        throw e
                    }
                }
            }
        }

        override suspend fun canonicalize(remotePath: String): SshResult<String> {
            return runSftpOperation("Gagal menormalkan path remote.") {
                sftpClient.canonicalize(remotePath)
            }
        }

        override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
            return runSftpOperation("Gagal membaca atribut lstat berkas remote.") {
                try {
                    sftpClient.lstat(remotePath).toRemoteStatInfo()
                } catch (e: SFTPException) {
                    if (e.statusCode == Response.StatusCode.NO_SUCH_FILE) {
                        null
                    } else {
                        throw e
                    }
                }
            }
        }

        override suspend fun downloadFileFromOffset(
            remotePath: String,
            localPartFile: File,
            resumeOffset: Long,
            onProgressBytes: (Long) -> Unit
        ): SshResult<Long> = withContext(dispatchers.io) {
            if (closed.get() || !client.isConnected) {
                return@withContext SshResult.Failure.NetworkUnreachable("Saluran SFTP sudah terputus.")
            }

            val safeResumeOffset = resumeOffset.coerceAtLeast(0L)
            localPartFile.parentFile?.mkdirs()

            val remoteFile = try {
                sftpClient.open(remotePath, EnumSet.of(OpenMode.READ))
            } catch (e: CancellationException) {
                throw e
            } catch (e: SFTPException) {
                val mapped = if (e.statusCode == Response.StatusCode.NO_SUCH_FILE) {
                    "Berkas tidak ditemukan di server."
                } else {
                    e.message ?: "Gagal membuka berkas remote untuk diunduh."
                }
                SafeLogger.w(TAG, "SFTP download open failure (${e.statusCode})", e)
                return@withContext SshResult.Failure.CommandRejected(mapped)
            } catch (e: IOException) {
                SafeLogger.w(TAG, "SFTP download open IO failure", e)
                return@withContext SshResult.Failure.NetworkUnreachable(
                    e.message ?: "Koneksi SFTP terputus saat membuka berkas."
                )
            }

            try {
                remoteFile.use { rf ->
                    val remoteMaxPacket = runCatching {
                        sftpClient.getSFTPEngine().getSubsystem().getRemoteMaxPacketSize()
                    }.getOrDefault(MAX_SFTP_CHUNK_BYTES)
                    val chunkSize = remoteMaxPacket.coerceIn(MIN_SFTP_CHUNK_BYTES, MAX_SFTP_CHUNK_BYTES)
                    val buffer = ByteArray(chunkSize)

                    RandomAccessFile(localPartFile, "rw").use { raf ->
                        try {
                            raf.setLength(safeResumeOffset)
                            raf.seek(safeResumeOffset)
                        } catch (localErr: IOException) {
                            return@withContext SshResult.Failure.CommandRejected(
                                "Gagal menyiapkan file .part lokal: ${localErr.message ?: "kesalahan penyimpanan"}"
                            )
                        }

                        var currentOffset = safeResumeOffset
                        onProgressBytes(currentOffset)

                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val bytesRead = try {
                                rf.read(currentOffset, buffer, 0, chunkSize)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: SFTPException) {
                                SafeLogger.w(TAG, "SFTP read failure (${e.statusCode})", e)
                                return@withContext SshResult.Failure.CommandRejected(
                                    e.message ?: "Gagal membaca data SFTP dari server."
                                )
                            } catch (e: IOException) {
                                SafeLogger.w(TAG, "SFTP download read IO failure", e)
                                return@withContext SshResult.Failure.NetworkUnreachable(
                                    e.message ?: "Transfer unduhan SFTP terputus."
                                )
                            }
                            if (bytesRead <= 0) break

                            try {
                                raf.write(buffer, 0, bytesRead)
                            } catch (localErr: IOException) {
                                val msg = localErr.message ?: "penyimpanan penuh atau gagal tulis"
                                SafeLogger.w(TAG, "Local .part write IO failure: $msg", localErr)
                                return@withContext SshResult.Failure.CommandRejected(
                                    "Penyimpanan lokal HP penuh/gagal menulis: $msg"
                                )
                            }
                            currentOffset += bytesRead
                            onProgressBytes(currentOffset)
                            yield()
                        }
                        runCatching { raf.fd.sync() }
                        SshResult.Success(currentOffset)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.e(TAG, "Unexpected SFTP download failure", e)
                SshResult.Failure.UnknownError(e.message ?: "Kesalahan tidak terduga saat mengunduh SFTP.")
            }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            runCatching { sftpClient.close() }
        }

        private suspend fun <T> runSftpOperation(
            fallbackError: String,
            block: suspend () -> T
        ): SshResult<T> = withContext(dispatchers.io) {
            if (closed.get() || !client.isConnected) {
                return@withContext SshResult.Failure.NetworkUnreachable("Saluran SFTP sudah terputus.")
            }
            try {
                SshResult.Success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: SFTPException) {
                SafeLogger.w(TAG, "SFTP protocol failure (${e.statusCode}): $fallbackError", e)
                SshResult.Failure.CommandRejected(e.message ?: fallbackError)
            } catch (e: IOException) {
                SafeLogger.w(TAG, "SFTP IO failure: $fallbackError", e)
                if (!client.isConnected) {
                    onTransportBroken()
                }
                SshResult.Failure.NetworkUnreachable(formatTransportIoError(e, fallbackError))
            } catch (e: Exception) {
                SafeLogger.e(TAG, "Unexpected SFTP error: $fallbackError", e)
                SshResult.Failure.UnknownError(e.message ?: fallbackError)
            }
        }

        private fun skipExact(stream: InputStream, bytesToSkip: Long) {
            var remaining = bytesToSkip
            val scratch = ByteArray(SKIP_BUFFER_BYTES)
            while (remaining > 0L) {
                val skipped = stream.skip(remaining)
                if (skipped > 0L) {
                    remaining -= skipped
                } else {
                    val toRead = minOf(remaining, scratch.size.toLong()).toInt()
                    val read = stream.read(scratch, 0, toRead)
                    if (read < 0) {
                        throw IOException("Berkas staging lokal lebih pendek dari offset resume $bytesToSkip.")
                    }
                    remaining -= read
                }
            }
        }
    }

    /**
     * Pembungkus [LocalPortForwarder] SSHJ yang menjaga listener lokal tetap aktif saat server
     * target sedang restart (`OpenFailException`) serta menutup socket aman tanpa NPE.
     */
    private class SshjLocalPortForward(
        private val client: SSHClient,
        private val forwarder: LocalPortForwarder,
        private val serverSocket: ServerSocket,
        override val remoteHost: String,
        override val remotePort: Int
    ) : SshLocalPortForward {

        private val closed = AtomicBoolean(false)

        override val localPort: Int = serverSocket.localPort

        override val isActive: Boolean
            get() = !closed.get() && !serverSocket.isClosed && client.isConnected

        override fun listenBlocking() {
            while (!closed.get() &&
                !serverSocket.isClosed &&
                client.isConnected &&
                !Thread.currentThread().isInterrupted
            ) {
                try {
                    forwarder.listen()
                    break
                } catch (e: OpenFailException) {
                    if (closed.get() || serverSocket.isClosed || !client.isConnected) {
                        break
                    }
                    SafeLogger.d(
                        TAG,
                        "Local port forward target refused connection (${e.reason}); keeping listener alive"
                    )
                } catch (e: IOException) {
                    if (closed.get() || serverSocket.isClosed || Thread.currentThread().isInterrupted) {
                        break
                    }
                    throw e
                }
            }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            runCatching {
                if (forwarder.isRunning()) {
                    forwarder.close()
                } else {
                    serverSocket.close()
                }
            }.onFailure {
                runCatching { serverSocket.close() }
            }
        }
    }

    /**
     * Pembungkus saluran SFTP SSHJ terisolasi untuk operasi penjelajahan Outbox (`canonicalize`,
     * `lstat`, `ls`, `mkdir`) dengan [Mutex] internal karena satu `SFTPClient` tidak thread-safe.
     */
    private class SshjSftpBrowseChannel(
        private val client: SSHClient,
        private val sftpClient: SFTPClient,
        private val dispatchers: AppDispatchers
    ) : SftpBrowseChannel {

        private val closed = AtomicBoolean(false)
        private val opMutex = Mutex()

        override suspend fun canonicalize(remotePath: String): SshResult<String> {
            return runBrowseOp("Gagal menormalkan path remote.") {
                sftpClient.canonicalize(remotePath)
            }
        }

        override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
            return runBrowseOp("Gagal membaca atribut lstat berkas remote.") {
                try {
                    sftpClient.lstat(remotePath).toRemoteStatInfo()
                } catch (e: SFTPException) {
                    if (e.statusCode == Response.StatusCode.NO_SUCH_FILE) {
                        null
                    } else {
                        throw e
                    }
                }
            }
        }

        override suspend fun mkdirWithPermissions(
            remotePath: String,
            permissionsMode: Int
        ): SshResult<Unit> {
            return runBrowseOp("Gagal membuat direktori remote.") {
                sftpClient.mkdir(remotePath)
                sftpClient.chmod(remotePath, permissionsMode)
            }
        }

        override suspend fun listDirectory(remotePath: String): SshResult<List<RemoteDirEntry>> {
            return runBrowseOp("Gagal membaca daftar isi direktori remote.") {
                val resources = sftpClient.ls(remotePath)
                val entries = ArrayList<RemoteDirEntry>(resources.size)
                for (item in resources) {
                    val leaf = item.name
                    if (leaf == "." || leaf == "..") continue
                    val attrs = item.attributes
                    entries.add(
                        RemoteDirEntry(
                            name = leaf,
                            path = item.path,
                            type = attrs.mode?.type.toRemoteFileType(),
                            sizeBytes = attrs.size.coerceAtLeast(0L),
                            modifiedAtEpochSec = attrs.mtime.coerceAtLeast(0L)
                        )
                    )
                }
                entries
            }
        }

        override suspend fun readFileSlice(
            remotePath: String,
            offsetBytes: Long,
            maxBytes: Int
        ): SshResult<ByteArray> {
            return runBrowseOp("Gagal membaca potongan berkas pratinjau dari server.") {
                val safeLimit = maxBytes.coerceAtLeast(0).toLong()
                if (safeLimit == 0L) return@runBrowseOp ByteArray(0)
                val out = ByteArrayOutputStream(minOf(safeLimit, MAX_SFTP_CHUNK_BYTES.toLong()).toInt())
                copyRemoteRangeToStream(
                    remotePath = remotePath,
                    offsetBytes = offsetBytes.coerceAtLeast(0L),
                    maxBytes = safeLimit,
                    out = out
                )
                out.toByteArray()
            }
        }

        override suspend fun readFileToLocalFile(
            remotePath: String,
            destFile: File,
            maxBytes: Long
        ): SshResult<Long> {
            return runBrowseOp("Gagal mengunduh berkas pratinjau ke cache HP.") {
                if (maxBytes <= 0L) {
                    throw SFTPException("Batas ukuran pratinjau tidak valid.")
                }
                val written = FileOutputStream(destFile, false).use { out ->
                    copyRemoteRangeToStream(
                        remotePath = remotePath,
                        offsetBytes = 0L,
                        maxBytes = maxBytes + 1L,
                        out = out
                    )
                }
                if (written > maxBytes) {
                    runCatching { destFile.delete() }
                    throw SFTPException("Ukuran berkas di server melebihi batas pratinjau.")
                }
                written
            }
        }

        private suspend fun copyRemoteRangeToStream(
            remotePath: String,
            offsetBytes: Long,
            maxBytes: Long,
            out: OutputStream
        ): Long {
            val buffer = ByteArray(MAX_SFTP_CHUNK_BYTES)
            var totalWritten = 0L
            sftpClient.open(remotePath, EnumSet.of(OpenMode.READ)).use { rf ->
                var currentOffset = offsetBytes
                var remaining = maxBytes
                while (remaining > 0L) {
                    currentCoroutineContext().ensureActive()
                    val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                    val bytesRead = rf.read(currentOffset, buffer, 0, toRead)
                    if (bytesRead <= 0) break
                    out.write(buffer, 0, bytesRead)
                    currentOffset += bytesRead
                    remaining -= bytesRead
                    totalWritten += bytesRead
                    yield()
                }
            }
            return totalWritten
        }

        override suspend fun writeScriptFileWithPermissions(
            remoteDirChain: List<String>,
            remoteFilePath: String,
            contentBytes: ByteArray,
            dirPermissions: Int,
            filePermissions: Int
        ): SshResult<Unit> {
            return runBrowseOp("Gagal memasang skrip helper ke server.") {
                for (dir in remoteDirChain) {
                    val existing = try {
                        sftpClient.lstat(dir)
                    } catch (e: SFTPException) {
                        if (e.statusCode == Response.StatusCode.NO_SUCH_FILE) null else throw e
                    }
                    if (existing == null) {
                        sftpClient.mkdir(dir)
                        sftpClient.chmod(dir, dirPermissions)
                    } else if (existing.mode?.type == FileMode.Type.SYMLINK ||
                        existing.mode?.type != FileMode.Type.DIRECTORY
                    ) {
                        throw SFTPException("Direktori helper '$dir' tidak valid atau merupakan symlink.")
                    } else {
                        sftpClient.chmod(dir, dirPermissions)
                    }
                }

                val tmpPath = "$remoteFilePath.tmp"
                sftpClient.open(
                    tmpPath,
                    EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC)
                ).use { rf ->
                    var offset = 0
                    while (offset < contentBytes.size) {
                        currentCoroutineContext().ensureActive()
                        val chunk = minOf(MAX_SFTP_CHUNK_BYTES, contentBytes.size - offset)
                        rf.write(offset.toLong(), contentBytes, offset, chunk)
                        offset += chunk
                        yield()
                    }
                }
                sftpClient.chmod(tmpPath, filePermissions)
                runCatching { sftpClient.rm(remoteFilePath) }
                sftpClient.rename(tmpPath, remoteFilePath)
                sftpClient.chmod(remoteFilePath, filePermissions)
            }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            runCatching { sftpClient.close() }
        }

        private suspend fun <T> runBrowseOp(
            fallbackError: String,
            block: suspend () -> T
        ): SshResult<T> = withContext(dispatchers.io) {
            opMutex.withLock {
                if (closed.get() || !client.isConnected) {
                    return@withLock SshResult.Failure.NetworkUnreachable("Saluran SFTP Outbox sudah terputus.")
                }
                try {
                    SshResult.Success(block())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SFTPException) {
                    SafeLogger.w(TAG, "SFTP browse failure (${e.statusCode}): $fallbackError", e)
                    SshResult.Failure.CommandRejected(e.message ?: fallbackError)
                } catch (e: IOException) {
                    SafeLogger.w(TAG, "SFTP browse IO failure: $fallbackError", e)
                    SshResult.Failure.NetworkUnreachable(formatTransportIoError(e, fallbackError))
                } catch (e: Exception) {
                    SafeLogger.e(TAG, "Unexpected SFTP browse error: $fallbackError", e)
                    SshResult.Failure.UnknownError(e.message ?: fallbackError)
                }
            }
        }
    }

    internal companion object {
        private const val TAG = "SshConnectionManager"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val SOCKET_TIMEOUT_MS = 10_000
        private const val KEEP_ALIVE_SECONDS = 15
        private const val MAX_EXEC_TIMEOUT_SECONDS = 360L
        private const val PTY_TERM_TYPE = "xterm-256color"
        private const val MIN_SFTP_CHUNK_BYTES = 4_096
        private const val MAX_SFTP_CHUNK_BYTES = 32_768
        private const val DEFAULT_SFTP_OVERHEAD_BYTES = 64
        private const val SKIP_BUFFER_BYTES = 8_192

        private val PREFERRED_STABLE_CIPHERS = setOf("aes256-ctr", "aes128-ctr", "aes192-ctr")
        private val PREFERRED_STABLE_MACS = setOf("hmac-sha2-256", "hmac-sha2-512")

        /**
         * Membangun konfigurasi [DefaultConfig] yang memprioritaskan cipher AES-CTR & MAC HMAC-SHA2
         * deterministik agar transport SSHJ pada BouncyCastle Android tidak desync paket AEAD/ETM.
         */
        internal fun buildStableSshConfig(): DefaultConfig {
            val config = DefaultConfig().apply {
                keepAliveProvider = KeepAliveProvider.KEEP_ALIVE
            }
            val filteredCiphers = config.getCipherFactories()
                .filter { it.name.lowercase() in PREFERRED_STABLE_CIPHERS }
            if (filteredCiphers.isNotEmpty()) {
                config.setCipherFactories(filteredCiphers)
            }
            val filteredMacs = config.getMACFactories()
                .filter { it.name.lowercase() in PREFERRED_STABLE_MACS }
            if (filteredMacs.isNotEmpty()) {
                config.setMACFactories(filteredMacs)
            }
            return config
        }

        /**
         * Mengubah pesan [IOException] transport mentah (mis. `Broken transport; encountered EOF`)
         * menjadi pesan Bahasa Indonesia bebas dash yang mudah dipahami pengguna.
         */
        internal fun formatTransportIoError(error: IOException, fallback: String): String {
            val raw = error.message.orEmpty().trim()
            val lower = raw.lowercase()
            val isTransportDrop = lower.contains("broken transport") ||
                lower.contains("encountered eof") ||
                lower.contains("connection reset") ||
                lower.contains("socket closed") ||
                lower.contains("broken pipe")
            return when {
                isTransportDrop ->
                    "Koneksi SSH terputus di tengah operasi. Tunggu sambung ulang otomatis lalu coba lagi."
                raw.isNotBlank() -> raw
                else -> fallback
            }
        }
    }
}

private fun FileAttributes.toRemoteStatInfo(): RemoteStatInfo {
    return RemoteStatInfo(
        type = mode?.type.toRemoteFileType(),
        sizeBytes = size.coerceAtLeast(0L),
        modifiedAtEpochSec = mtime.coerceAtLeast(0L)
    )
}

private fun FileMode.Type?.toRemoteFileType(): RemoteFileType {
    return when (this) {
        FileMode.Type.REGULAR -> RemoteFileType.REGULAR
        FileMode.Type.DIRECTORY -> RemoteFileType.DIRECTORY
        FileMode.Type.SYMLINK -> RemoteFileType.SYMLINK
        else -> RemoteFileType.OTHER
    }
}
