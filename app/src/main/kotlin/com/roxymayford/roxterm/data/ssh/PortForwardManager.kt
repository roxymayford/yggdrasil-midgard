package com.roxymayford.roxterm.data.ssh

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.TunnelInfo
import com.roxymayford.roxterm.domain.model.TunnelLease
import com.roxymayford.roxterm.domain.model.TunnelStatus
import com.roxymayford.roxterm.domain.repository.SshLocalPortForward
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.UUID

/**
 * Mengelola siklus hidup SSH local port forwarding (`127.0.0.1:localPort -> remoteHost:remotePort`)
 * dengan ref-counting per port tujuan, binding khusus loopback, fallback port bentrok,
 * serta pemulihan otomatis seluruh tunnel aktif setelah koneksi SSH tersambung kembali.
 */
class PortForwardManager(
    private val sshRepository: SshRepository,
    private val scope: CoroutineScope,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val socketFactory: (preferredPort: Int) -> ServerSocket = ::bindLoopbackSocket
) {

    private data class TargetKey(
        val remoteHost: String,
        val remotePort: Int
    )

    private class ManagedTunnel(
        val id: String,
        val remoteHost: String,
        val remotePort: Int,
        var localPort: Int,
        var status: TunnelStatus,
        var errorMessage: String? = null,
        var handle: SshLocalPortForward? = null,
        var listenJob: Job? = null,
        val leaseIds: MutableSet<String> = linkedSetOf()
    ) {
        fun toInfo(): TunnelInfo = TunnelInfo(
            id = id,
            localPort = localPort,
            remoteHost = remoteHost,
            remotePort = remotePort,
            status = status,
            errorMessage = errorMessage
        )
    }

    private val mutex = Mutex()
    private val entries = LinkedHashMap<TargetKey, ManagedTunnel>()

    private val _tunnels = MutableStateFlow<List<TunnelInfo>>(emptyList())
    val tunnels: StateFlow<List<TunnelInfo>> = _tunnels.asStateFlow()

    /**
     * Membuka (atau meminjam tunnel aktif yang sudah ada) menuju `[remoteHost]:[remotePort]`
     * dan mengembalikan [TunnelLease] dengan port loopback lokal siap pakai.
     */
    suspend fun open(
        remotePort: Int,
        remoteHost: String = DEFAULT_REMOTE_HOST
    ): SshResult<TunnelLease> {
        if (remotePort !in 1..65535) {
            return SshResult.Failure.CommandRejected(
                "Port tujuan tidak valid: $remotePort (harus 1..65535)."
            )
        }
        val cleanHost = remoteHost.trim().lowercase()
        if (cleanHost !in ALLOWED_REMOTE_HOSTS) {
            return SshResult.Failure.CommandRejected(
                "Host tujuan tunnel ditolak demi keamanan (hanya loopback diizinkan)."
            )
        }

        val target = TargetKey(remoteHost = cleanHost, remotePort = remotePort)
        val leaseId = UUID.randomUUID().toString()

        return mutex.withLock {
            val existing = entries[target]
            if (existing != null) {
                existing.leaseIds.add(leaseId)
                if (existing.status != TunnelStatus.ACTIVE || existing.handle?.isActive != true) {
                    rebindEntryLocked(existing, preferredPort = existing.localPort)
                }
                publishTunnelsLocked()
                return@withLock SshResult.Success(TunnelLease(leaseId = leaseId, tunnel = existing.toInfo()))
            }

            val socket = try {
                withContext(dispatchers.io) {
                    socketFactory(remotePort)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                SafeLogger.w(TAG, "Failed to bind local loopback socket for port $remotePort", e)
                return@withLock SshResult.Failure.NetworkUnreachable(
                    e.message ?: "Gagal mengikat port lokal 127.0.0.1."
                )
            }

            val forwardResult = try {
                sshRepository.openLocalPortForward(
                    serverSocket = socket,
                    remoteHost = cleanHost,
                    remotePort = remotePort
                )
            } catch (e: CancellationException) {
                runCatching { socket.close() }
                throw e
            }

            when (forwardResult) {
                is SshResult.Success -> {
                    val handle = forwardResult.data
                    val entry = ManagedTunnel(
                        id = UUID.randomUUID().toString(),
                        remoteHost = cleanHost,
                        remotePort = remotePort,
                        localPort = handle.localPort,
                        status = TunnelStatus.ACTIVE,
                        handle = handle
                    )
                    entry.leaseIds.add(leaseId)
                    entry.listenJob = launchListener(target, entry.id, handle)
                    entries[target] = entry
                    publishTunnelsLocked()
                    SshResult.Success(TunnelLease(leaseId = leaseId, tunnel = entry.toInfo()))
                }
                is SshResult.Failure -> {
                    runCatching { socket.close() }
                    forwardResult
                }
            }
        }
    }

    /**
     * Melepas satu lease tab; bila tidak ada tab lain yang memakai port yang sama,
     * listener dan socket tunnel langsung ditutup rapi.
     */
    suspend fun close(leaseId: String) {
        mutex.withLock {
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                val (_, entry) = iterator.next()
                if (entry.leaseIds.remove(leaseId)) {
                    if (entry.leaseIds.isEmpty()) {
                        iterator.remove()
                        closeEntryHandlesLocked(entry)
                    }
                    publishTunnelsLocked()
                    return@withLock
                }
            }
        }
    }

    /**
     * Menutup paksa seluruh tunnel yang sedang berjalan (misalnya saat user menekan Exit/Disconnect).
     */
    suspend fun closeAll() {
        mutex.withLock {
            for (entry in entries.values) {
                entry.leaseIds.clear()
                closeEntryHandlesLocked(entry)
            }
            entries.clear()
            publishTunnelsLocked()
        }
    }

    /**
     * Membuka ulang seluruh tunnel yang masih memiliki lease aktif setelah koneksi SSH pulih.
     */
    suspend fun restoreAll() {
        mutex.withLock {
            for (entry in entries.values) {
                if (entry.leaseIds.isEmpty()) continue
                rebindEntryLocked(entry, preferredPort = entry.localPort)
            }
            publishTunnelsLocked()
        }
    }

    /**
     * Memeriksa kesehatan setiap tunnel aktif selama heartbeat latar belakang dan memulihkan
     * tunnel yang listener-nya terhenti tanpa dilepas oleh UI.
     */
    suspend fun ensureHealthy() {
        mutex.withLock {
            var changed = false
            for (entry in entries.values) {
                if (entry.leaseIds.isEmpty()) continue
                val healthy = entry.status == TunnelStatus.ACTIVE &&
                    entry.handle?.isActive == true &&
                    entry.listenJob?.isActive == true
                if (!healthy) {
                    rebindEntryLocked(entry, preferredPort = entry.localPort)
                    changed = true
                }
            }
            if (changed) {
                publishTunnelsLocked()
            }
        }
    }

    private suspend fun rebindEntryLocked(entry: ManagedTunnel, preferredPort: Int) {
        closeEntryHandlesLocked(entry)
        val socket = try {
            withContext(dispatchers.io) {
                socketFactory(preferredPort)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            entry.status = TunnelStatus.ERROR
            entry.errorMessage = e.message ?: "Gagal mengikat port lokal."
            SafeLogger.w(TAG, "Failed to rebind local port for ${entry.remotePort}", e)
            return
        }

        val forwardResult = try {
            sshRepository.openLocalPortForward(
                serverSocket = socket,
                remoteHost = entry.remoteHost,
                remotePort = entry.remotePort
            )
        } catch (e: CancellationException) {
            runCatching { socket.close() }
            throw e
        }

        when (forwardResult) {
            is SshResult.Success -> {
                val handle = forwardResult.data
                entry.localPort = handle.localPort
                entry.status = TunnelStatus.ACTIVE
                entry.errorMessage = null
                entry.handle = handle
                entry.listenJob = launchListener(
                    target = TargetKey(entry.remoteHost, entry.remotePort),
                    entryId = entry.id,
                    handle = handle
                )
            }
            is SshResult.Failure -> {
                runCatching { socket.close() }
                entry.status = if (forwardResult is SshResult.Failure.NetworkUnreachable) {
                    TunnelStatus.RECONNECTING
                } else {
                    TunnelStatus.ERROR
                }
                entry.errorMessage = forwardResult.message
            }
        }
    }

    private fun launchListener(
        target: TargetKey,
        entryId: String,
        handle: SshLocalPortForward
    ): Job {
        return scope.launch(dispatchers.io) {
            var failureMessage: String? = null
            try {
                runInterruptible(dispatchers.io) {
                    handle.listenBlocking()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failureMessage = e.message ?: "Listener tunnel terputus."
                SafeLogger.w(TAG, "Tunnel listener stopped for ${target.remotePort}", e)
            } finally {
                runCatching { handle.close() }
            }
            markReconnectingIfCurrent(target, entryId, handle, failureMessage)
        }
    }

    private suspend fun markReconnectingIfCurrent(
        target: TargetKey,
        entryId: String,
        handle: SshLocalPortForward,
        failureMessage: String?
    ) {
        mutex.withLock {
            val current = entries[target] ?: return@withLock
            if (current.id != entryId || current.handle !== handle || current.leaseIds.isEmpty()) {
                return@withLock
            }
            current.handle = null
            current.listenJob = null
            current.status = TunnelStatus.RECONNECTING
            current.errorMessage = failureMessage ?: "Menunggu pemulihan tunnel SSH…"
            publishTunnelsLocked()
        }
    }

    private fun closeEntryHandlesLocked(entry: ManagedTunnel) {
        entry.listenJob?.cancel()
        entry.listenJob = null
        runCatching { entry.handle?.close() }
        entry.handle = null
    }

    private fun publishTunnelsLocked() {
        _tunnels.value = entries.values.map { it.toInfo() }
    }

    companion object {
        private const val TAG = "PortForwardManager"
        const val DEFAULT_REMOTE_HOST = "127.0.0.1"
        val ALLOWED_REMOTE_HOSTS = setOf("127.0.0.1", "localhost", "::1")

        /**
         * Membuka [ServerSocket] khusus pada alamat loopback `127.0.0.1` dengan preferensi memakai
         * nomor port yang sama dengan [preferredPort] bila `>= 1024` dan tersedia, atau fallback ke port acak.
         */
        @Throws(IOException::class)
        fun bindLoopbackSocket(preferredPort: Int): ServerSocket {
            val loopback = InetAddress.getByName("127.0.0.1")
            if (preferredPort in 1024..65535) {
                var preferredSocket: ServerSocket? = null
                try {
                    preferredSocket = ServerSocket()
                    preferredSocket.reuseAddress = true
                    preferredSocket.bind(InetSocketAddress(loopback, preferredPort))
                    return preferredSocket
                } catch (_: IOException) {
                    runCatching { preferredSocket?.close() }
                }
            }
            val fallback = ServerSocket()
            return try {
                fallback.reuseAddress = true
                fallback.bind(InetSocketAddress(loopback, 0))
                fallback
            } catch (e: IOException) {
                runCatching { fallback.close() }
                throw e
            }
        }
    }
}
