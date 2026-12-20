package com.roxymayford.roxterm.data.ssh

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Penerima aliran byte keluaran terminal dari saluran PTY SSH.
 * Seluruh pemanggilan [appendBytes] dipastikan berjalan pada *main thread*.
 */
interface TerminalOutputSink {
    /** Meneruskan potongan byte UTF-8 dari PTY ke emulator terminal. */
    fun appendBytes(bytes: ByteArray, length: Int)

    /** Memberi tahu UI bahwa saluran PTY telah berakhir atau dilepas. */
    fun onSessionClosed(reason: String? = null)
}

/**
 * Status siklus hidup jembatan PTY dua arah.
 */
sealed interface PtyBridgeState {
    data object Idle : PtyBridgeState

    data class Connecting(val sessionName: String) : PtyBridgeState

    data class Attached(
        val sessionName: String,
        val cols: Int,
        val rows: Int
    ) : PtyBridgeState

    data class Detached(val reason: String? = null) : PtyBridgeState

    data class Error(val message: String) : PtyBridgeState
}

/**
 * Jembatan I/O dua arah UTF-8 antara saluran PTY SSH (`tmux attach-session`) dan emulator Termux.
 *
 * Pembacaan/penulisan stream SSH dijalankan di [AppDispatchers.io], sedangkan pengiriman byte
 * tampilan ke emulator dijalankan berurutan di [AppDispatchers.main].
 */
class SshPtyBridge(
    private val sshRepository: SshRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) {

    private val lifecycleMutex = Mutex()
    private val cleanupScope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val detaching = AtomicBoolean(false)

    private var activeSession: SshPtySession? = null
    private var activeSink: TerminalOutputSink? = null
    private var outgoingChannel: Channel<ByteArray>? = null
    private var readerJob: Job? = null
    private var writerJob: Job? = null
    private var lastDimensions: PtyDimensions? = null

    private val _state = MutableStateFlow<PtyBridgeState>(PtyBridgeState.Idle)
    val state: StateFlow<PtyBridgeState> = _state.asStateFlow()

    /**
     * Memvalidasi nama sesi, membuka PTY SSH `xterm-256color`, dan memulai pompa baca/tulis dua arah.
     */
    suspend fun attach(
        scope: CoroutineScope,
        sessionName: String,
        cols: Int,
        rows: Int,
        widthPx: Int,
        heightPx: Int,
        sink: TerminalOutputSink
    ): SshResult<Unit> {
        val validSessionName = try {
            ShellQuoteEscaper.validateSessionName(sessionName)
        } catch (e: IllegalArgumentException) {
            val message = e.message ?: "Nama sesi tmux tidak valid."
            _state.value = PtyBridgeState.Error(message)
            return SshResult.Failure.CommandRejected(message)
        }

        val safeCols = cols.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        val safeWidthPx = widthPx.coerceAtLeast(0)
        val safeHeightPx = heightPx.coerceAtLeast(0)

        return lifecycleMutex.withLock {
            closeActiveResources(detachReason = null, notifySink = false)
            detaching.set(false)
            _state.value = PtyBridgeState.Connecting(validSessionName)

            val openResult = try {
                sshRepository.openTmuxPtySession(
                    sessionName = validSessionName,
                    cols = safeCols,
                    rows = safeRows,
                    widthPx = safeWidthPx,
                    heightPx = safeHeightPx
                )
            } catch (e: CancellationException) {
                _state.value = PtyBridgeState.Detached(null)
                throw e
            }

            when (openResult) {
                is SshResult.Failure -> {
                    _state.value = PtyBridgeState.Error(openResult.message)
                    openResult
                }
                is SshResult.Success -> {
                    val ptySession = openResult.data
                    val outbound = Channel<ByteArray>(capacity = OUTBOUND_CHANNEL_CAPACITY)
                    activeSession = ptySession
                    activeSink = sink
                    outgoingChannel = outbound
                    lastDimensions = PtyDimensions(safeCols, safeRows, safeWidthPx, safeHeightPx)
                    _state.value = PtyBridgeState.Attached(
                        sessionName = validSessionName,
                        cols = safeCols,
                        rows = safeRows
                    )

                    writerJob = scope.launch(dispatchers.io) {
                        runWriterLoop(ptySession, outbound)
                    }
                    readerJob = scope.launch(dispatchers.io) {
                        runReaderLoop(ptySession, sink)
                    }
                    SshResult.Success(Unit)
                }
            }
        }
    }

    /**
     * Mengirim teks UTF-8 (misalnya input ketikan atau urutan escape) ke PTY secara asinkron.
     */
    fun sendText(text: String): Boolean {
        if (text.isEmpty()) return false
        return sendBytes(text.toByteArray(Charsets.UTF_8))
    }

    /**
     * Mengirim salinan buffer byte mentah ke antrean tulis PTY tanpa memblokir *main thread*.
     */
    fun sendBytes(bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || detaching.get()) return false
        val channel = outgoingChannel ?: return false
        val payload = bytes.copyOf()
        val result = channel.trySend(payload)
        if (result.isFailure) {
            SafeLogger.w(TAG, "Dropped PTY outbound packet because queue is closed or full")
            return false
        }
        return true
    }

    /**
     * Membersihkan teks tempel (*paste*) dari urutan kontrol berbahaya lalu mengirimkannya ke PTY.
     */
    fun sendPaste(rawText: String, bracketedPaste: Boolean = false): Boolean {
        if (rawText.isEmpty()) return false
        val sanitized = sanitizePasteText(rawText)
        if (sanitized.isEmpty() && !bracketedPaste) return false

        val payload = buildString {
            if (bracketedPaste) append(BRACKETED_PASTE_START)
            append(sanitized)
            if (bracketedPaste) append(BRACKETED_PASTE_END)
        }.toByteArray(Charsets.UTF_8)

        var offset = 0
        while (offset < payload.size) {
            val end = (offset + MAX_PASTE_CHUNK_BYTES).coerceAtMost(payload.size)
            val chunk = payload.copyOfRange(offset, end)
            if (!sendBytes(chunk)) return false
            offset = end
        }
        return true
    }

    /**
     * Mengirim perubahan dimensi terminal ke PTY jarak jauh bila ukuran benar-benar berubah.
     */
    suspend fun resize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        val safeCols = cols.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        val safeWidthPx = widthPx.coerceAtLeast(0)
        val safeHeightPx = heightPx.coerceAtLeast(0)
        val target = PtyDimensions(safeCols, safeRows, safeWidthPx, safeHeightPx)

        val session = lifecycleMutex.withLock {
            val active = activeSession ?: return
            if (lastDimensions == target) return
            lastDimensions = target
            if (_state.value is PtyBridgeState.Attached) {
                _state.value = PtyBridgeState.Attached(
                    sessionName = active.sessionName,
                    cols = safeCols,
                    rows = safeRows
                )
            }
            active
        }

        withContext(dispatchers.io) {
            if (session.isOpen) {
                session.resizeWindow(safeCols, safeRows, safeWidthPx, safeHeightPx)
            }
        }
    }

    /**
     * Melepas saluran PTY secara bersih tanpa mematikan sesi agen `tmux` di server.
     */
    suspend fun detach(reason: String? = null) {
        withContext(NonCancellable) {
            lifecycleMutex.withLock {
                closeActiveResources(detachReason = reason, notifySink = false)
            }
        }
    }

    /**
     * Pelepasan darurat non-pemblokiran saat komponen pemilik (misalnya ViewModel) dibersihkan.
     */
    fun detachAsync(reason: String? = null) {
        detaching.set(true)
        cleanupScope.launch {
            withTimeoutOrNull(DETACH_CLOSE_TIMEOUT_MS) {
                detach(reason)
            }
        }
    }

    private suspend fun runWriterLoop(
        ptySession: SshPtySession,
        outbound: Channel<ByteArray>
    ) {
        try {
            val stream = ptySession.outputStream
            for (firstPacket in outbound) {
                stream.write(firstPacket)
                // Kuras antrean yang sudah siap agar mengetik cepat atau paste ter-flush efisien.
                while (true) {
                    val next = outbound.tryReceive().getOrNull() ?: break
                    stream.write(next)
                }
                stream.flush()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (!detaching.get() && currentCoroutineContext().isActive) {
                SafeLogger.w(TAG, "PTY writer stream closed unexpectedly", e)
                handleUnexpectedStreamTermination("Aliran tulis PTY terputus.")
            }
        } catch (e: Exception) {
            if (!detaching.get() && currentCoroutineContext().isActive) {
                SafeLogger.e(TAG, "Unexpected PTY writer error", e)
                handleUnexpectedStreamTermination("Kesalahan tulis PTY.")
            }
        }
    }

    private suspend fun runReaderLoop(
        ptySession: SshPtySession,
        sink: TerminalOutputSink
    ) {
        val buffer = ByteArray(READ_BUFFER_SIZE)
        val inputStream = ptySession.inputStream
        try {
            while (currentCoroutineContext().isActive && !detaching.get() && ptySession.isOpen) {
                val bytesRead = try {
                    inputStream.read(buffer)
                } catch (_: SocketTimeoutException) {
                    // Diam berkala di PTY (agen sedang berpikir) tidak memutus sesi interaktif.
                    continue
                }
                if (bytesRead < 0) {
                    break
                }
                if (bytesRead > 0) {
                    val chunk = buffer.copyOf(bytesRead)
                    withContext(dispatchers.main) {
                        if (!detaching.get()) {
                            sink.appendBytes(chunk, chunk.size)
                        }
                    }
                }
            }
            if (!detaching.get() && currentCoroutineContext().isActive) {
                handleUnexpectedStreamTermination(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (!detaching.get() && currentCoroutineContext().isActive) {
                SafeLogger.w(TAG, "PTY reader stream ended with IO exception", e)
                handleUnexpectedStreamTermination("Koneksi PTY terputus.")
            }
        } catch (e: Exception) {
            if (!detaching.get() && currentCoroutineContext().isActive) {
                SafeLogger.e(TAG, "Unexpected PTY reader error", e)
                handleUnexpectedStreamTermination("Kesalahan pembacaan PTY.")
            }
        }
    }

    private suspend fun handleUnexpectedStreamTermination(errorMessage: String?) {
        withContext(NonCancellable) {
            val sinkToNotify: TerminalOutputSink? = lifecycleMutex.withLock {
                if (detaching.get() && activeSession == null) {
                    null
                } else {
                    val sink = activeSink
                    closeActiveResources(detachReason = errorMessage, notifySink = false)
                    if (errorMessage != null) {
                        _state.value = PtyBridgeState.Error(errorMessage)
                    }
                    sink
                }
            }
            if (sinkToNotify != null) {
                withContext(dispatchers.main) {
                    sinkToNotify.onSessionClosed(errorMessage)
                }
            }
        }
    }

    private suspend fun closeActiveResources(
        detachReason: String?,
        notifySink: Boolean
    ) {
        detaching.set(true)
        val session = activeSession
        val sink = activeSink
        val channel = outgoingChannel
        val reader = readerJob
        val writer = writerJob

        activeSession = null
        activeSink = null
        outgoingChannel = null
        readerJob = null
        writerJob = null
        lastDimensions = null

        channel?.close()
        writer?.cancel()
        reader?.cancel()

        withContext(dispatchers.io) {
            // Tutup saluran PTY terlebih dahulu agar panggilan baca yang terblokir segera terbuka.
            runCatching { session?.close() }
        }

        _state.value = PtyBridgeState.Detached(detachReason)
        if (notifySink && sink != null) {
            withContext(dispatchers.main) {
                sink.onSessionClosed(detachReason)
            }
        }
    }

    private data class PtyDimensions(
        val cols: Int,
        val rows: Int,
        val widthPx: Int,
        val heightPx: Int
    )

    companion object {
        private const val TAG = "SshPtyBridge"
        private const val READ_BUFFER_SIZE = 8_192
        private const val OUTBOUND_CHANNEL_CAPACITY = 1_024
        private const val MAX_PASTE_CHUNK_BYTES = 4_096
        private const val DETACH_CLOSE_TIMEOUT_MS = 1_500L
        private const val BRACKETED_PASTE_START = "\u001b[200~"
        private const val BRACKETED_PASTE_END = "\u001b[201~"

        private val UNSAFE_PASTE_CONTROL_REGEX = Regex("(\u001b|[\u0080-\u009f])")
        private val NEWLINE_REGEX = Regex("\r?\n")

        /**
         * Menyaring karakter ESC / C1 dari clipboard sebelum dikirim agar mencegah injeksi urutan kontrol.
         */
        fun sanitizePasteText(rawText: String): String {
            return rawText
                .replace(UNSAFE_PASTE_CONTROL_REGEX, "")
                .replace(NEWLINE_REGEX, "\r")
        }
    }
}
