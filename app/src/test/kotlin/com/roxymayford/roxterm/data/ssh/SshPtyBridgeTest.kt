package com.roxymayford.roxterm.data.ssh

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Pengujian unit JUnit 5 untuk [SshPtyBridge] mencakup validasi nama sesi, pompa UTF-8 dua arah,
 * penyesuaian dimensi jendela PTY, ketahanan *timeout* baca saat idle, serta *detach* bersih.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SshPtyBridgeTest {

    @Test
    fun `attach rejects unsafe tmux session name without opening SSH channel`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val fakeRepo = FakeSshRepository()
        val bridge = SshPtyBridge(
            sshRepository = fakeRepo,
            dispatchers = TestAppDispatchers(testDispatcher)
        )
        val sink = RecordingSink()

        val result = bridge.attach(
            scope = backgroundScope,
            sessionName = "agent; rm -rf /",
            cols = 80,
            rows = 24,
            widthPx = 1080,
            heightPx = 1920,
            sink = sink
        )

        assertTrue(result is SshResult.Failure.CommandRejected)
        assertEquals(0, fakeRepo.openCalls)
        assertTrue(bridge.state.value is PtyBridgeState.Error)
    }

    @Test
    fun `bidirectional UTF-8 pump preserves split multi-byte characters and survives idle socket timeout`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val fullMessage = "Halo agen 🚀 siap kerja ─ ok\r\n"
        val utf8Bytes = fullMessage.toByteArray(Charsets.UTF_8)
        // Pecah tepat di tengah emoji 4-byte agar menguji integritas byte melintasi batas baca.
        val emojiFirstByte = "🚀".toByteArray(Charsets.UTF_8)[0]
        val splitIndex = utf8Bytes.indexOf(emojiFirstByte) + 2

        val ptySession = FakeScriptedPtySession(
            sessionName = "claude_main-01",
            readSteps = ArrayDeque<ReadStep>().apply {
                add(ReadStep.Bytes(utf8Bytes.copyOfRange(0, splitIndex)))
                add(ReadStep.Timeout)
                add(ReadStep.Bytes(utf8Bytes.copyOfRange(splitIndex, utf8Bytes.size)))
                add(ReadStep.Eof)
            }
        )
        val fakeRepo = FakeSshRepository(nextPty = ptySession)
        val bridge = SshPtyBridge(
            sshRepository = fakeRepo,
            dispatchers = TestAppDispatchers(testDispatcher)
        )
        val sink = RecordingSink()
        // Gunakan child scope foreground agar advanceUntilIdle() menguras readerJob & writerJob.
        val sessionScope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]))

        try {
            val attachResult = bridge.attach(
                scope = sessionScope,
                sessionName = "claude_main-01",
                cols = 90,
                rows = 30,
                widthPx = 1080,
                heightPx = 1800,
                sink = sink
            )
            assertTrue(attachResult is SshResult.Success)
            assertEquals("claude_main-01", fakeRepo.lastRequestedSessionName)
            assertEquals(90 to 30, fakeRepo.lastRequestedColsRows)

            assertTrue(bridge.sendText("ls -la\r"))
            assertTrue(bridge.sendPaste("echo \u001b[31maman\nbaris2", bracketedPaste = true))

            advanceUntilIdle()

            assertEquals(fullMessage, sink.receivedBytes().decodeToString())
            val written = ptySession.capturedOutboundUtf8()
            assertTrue(written.startsWith("ls -la\r"))
            assertTrue(written.contains("\u001b[200~echo [31maman\rbaris2\u001b[201~"))
            assertTrue(sink.closedCount >= 1)
            assertFalse(fakeRepo.disconnectCalled)
        } finally {
            bridge.detach()
            sessionScope.cancel()
        }
    }

    @Test
    fun `resize forwards deduplicated window dimensions to active PTY session`() = runTest {
        val ioExecutor = Executors.newFixedThreadPool(3)
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        val mainDispatcher = StandardTestDispatcher(testScheduler)
        val blockingPty = FakeBlockingPtySession(sessionName = "codex-02")
        val fakeRepo = FakeSshRepository(nextPty = blockingPty)
        val bridge = SshPtyBridge(
            sshRepository = fakeRepo,
            dispatchers = object : AppDispatchers {
                override val io: CoroutineDispatcher = ioDispatcher
                override val default: CoroutineDispatcher = mainDispatcher
                override val main: CoroutineDispatcher = mainDispatcher
            }
        )
        val sink = RecordingSink()

        try {
            val attachResult = bridge.attach(
                scope = backgroundScope,
                sessionName = "codex-02",
                cols = 80,
                rows = 24,
                widthPx = 800,
                heightPx = 1200,
                sink = sink
            )
            assertTrue(attachResult is SshResult.Success)
            assertTrue(blockingPty.awaitFirstReadEntered(timeoutMs = 2_000L))

            bridge.resize(100, 36, 1080, 1600)
            bridge.resize(100, 36, 1080, 1600)
            bridge.resize(72, 20, 1080, 900)

            assertEquals(
                listOf(
                    WindowResizeCall(100, 36, 1080, 1600),
                    WindowResizeCall(72, 20, 1080, 900)
                ),
                blockingPty.snapshotResizeCalls()
            )
        } finally {
            bridge.detach()
            advanceUntilIdle()
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }

    @Test
    fun `detach cleanly closes blocked PTY channel without disconnecting SSH or killing remote agent`() = runTest {
        val ioExecutor = Executors.newFixedThreadPool(3)
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        val mainDispatcher = StandardTestDispatcher(testScheduler)
        try {
            val blockingPty = FakeBlockingPtySession(sessionName = "gemini-live")
            val fakeRepo = FakeSshRepository(nextPty = blockingPty)
            val bridge = SshPtyBridge(
                sshRepository = fakeRepo,
                dispatchers = object : AppDispatchers {
                    override val io: CoroutineDispatcher = ioDispatcher
                    override val default: CoroutineDispatcher = mainDispatcher
                    override val main: CoroutineDispatcher = mainDispatcher
                }
            )
            val sink = RecordingSink()

            val attachResult = bridge.attach(
                scope = backgroundScope,
                sessionName = "gemini-live",
                cols = 80,
                rows = 24,
                widthPx = 1080,
                heightPx = 1920,
                sink = sink
            )
            assertTrue(attachResult is SshResult.Success)
            assertTrue(blockingPty.awaitFirstReadEntered(timeoutMs = 2_000L))

            bridge.detach(reason = "User detached")
            advanceUntilIdle()

            assertTrue(blockingPty.closed)
            assertFalse(blockingPty.isOpen)
            assertFalse(fakeRepo.disconnectCalled)
            assertEquals("", blockingPty.capturedOutboundUtf8())
            assertTrue(bridge.state.value is PtyBridgeState.Detached)
        } finally {
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }

    private class TestAppDispatchers(
        private val dispatcher: CoroutineDispatcher
    ) : AppDispatchers {
        override val io: CoroutineDispatcher = dispatcher
        override val default: CoroutineDispatcher = dispatcher
        override val main: CoroutineDispatcher = dispatcher
    }

    private class RecordingSink : TerminalOutputSink {
        private val buffer = ByteArrayOutputStream()
        var closedCount: Int = 0
            private set

        @Synchronized
        override fun appendBytes(bytes: ByteArray, length: Int) {
            buffer.write(bytes, 0, length)
        }

        override fun onSessionClosed(reason: String?) {
            closedCount += 1
        }

        @Synchronized
        fun receivedBytes(): ByteArray = buffer.toByteArray()
    }

    private sealed interface ReadStep {
        data class Bytes(val payload: ByteArray) : ReadStep
        data object Timeout : ReadStep
        data object Eof : ReadStep
    }

    private data class WindowResizeCall(
        val cols: Int,
        val rows: Int,
        val widthPx: Int,
        val heightPx: Int
    )

    private class FakeScriptedPtySession(
        override val sessionName: String,
        private val readSteps: ArrayDeque<ReadStep>
    ) : SshPtySession {
        private val outbound = ByteArrayOutputStream()
        val resizeCalls = mutableListOf<WindowResizeCall>()
        var closed: Boolean = false
            private set

        override val isOpen: Boolean
            get() = !closed

        override val inputStream: InputStream = object : InputStream() {
            override fun read(): Int {
                val single = ByteArray(1)
                val n = read(single, 0, 1)
                return if (n <= 0) -1 else single[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (closed || readSteps.isEmpty()) return -1
                return when (val step = readSteps.removeFirst()) {
                    ReadStep.Eof -> -1
                    ReadStep.Timeout -> throw SocketTimeoutException("idle")
                    is ReadStep.Bytes -> {
                        val copyLen = minOf(len, step.payload.size)
                        System.arraycopy(step.payload, 0, b, off, copyLen)
                        if (copyLen < step.payload.size) {
                            readSteps.addFirst(
                                ReadStep.Bytes(step.payload.copyOfRange(copyLen, step.payload.size))
                            )
                        }
                        copyLen
                    }
                }
            }
        }

        override val outputStream: OutputStream = object : OutputStream() {
            override fun write(b: Int) {
                outbound.write(b)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                outbound.write(b, off, len)
            }
        }

        override fun resizeWindow(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
            resizeCalls.add(WindowResizeCall(cols, rows, widthPx, heightPx))
        }

        override fun close() {
            closed = true
        }

        fun capturedOutboundUtf8(): String = outbound.toByteArray().decodeToString()
    }

    private class FakeBlockingPtySession(
        override val sessionName: String
    ) : SshPtySession {
        private val queue = LinkedBlockingQueue<ByteArray>()
        private val readEnteredLatch = CountDownLatch(1)
        private val outbound = ByteArrayOutputStream()
        private val resizeCalls = mutableListOf<WindowResizeCall>()
        @Volatile
        var closed: Boolean = false
            private set

        override val isOpen: Boolean
            get() = !closed

        override val inputStream: InputStream = object : InputStream() {
            override fun read(): Int {
                val single = ByteArray(1)
                val n = read(single, 0, 1)
                return if (n <= 0) -1 else single[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (closed) return -1
                readEnteredLatch.countDown()
                val packet = try {
                    queue.take()
                } catch (_: InterruptedException) {
                    return -1
                }
                if (packet.isEmpty() || closed) return -1
                val copyLen = minOf(len, packet.size)
                System.arraycopy(packet, 0, b, off, copyLen)
                return copyLen
            }
        }

        override val outputStream: OutputStream = object : OutputStream() {
            override fun write(b: Int) {
                outbound.write(b)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                outbound.write(b, off, len)
            }
        }

        @Synchronized
        override fun resizeWindow(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
            resizeCalls.add(WindowResizeCall(cols, rows, widthPx, heightPx))
        }

        override fun close() {
            closed = true
            queue.offer(ByteArray(0))
        }

        fun awaitFirstReadEntered(timeoutMs: Long): Boolean {
            return readEnteredLatch.await(timeoutMs, TimeUnit.MILLISECONDS)
        }

        @Synchronized
        fun snapshotResizeCalls(): List<WindowResizeCall> = resizeCalls.toList()

        fun capturedOutboundUtf8(): String = outbound.toByteArray().decodeToString()
    }

    private class FakeSshRepository(
        private val nextPty: SshPtySession? = null
    ) : SshRepository {
        private val _connectionState = MutableStateFlow<ConnectionState>(
            ConnectionState.Connected("user@host:22", 12L)
        )
        override val connectionState: StateFlow<ConnectionState> = _connectionState

        var openCalls: Int = 0
            private set
        var disconnectCalled: Boolean = false
            private set
        var lastRequestedSessionName: String? = null
            private set
        var lastRequestedColsRows: Pair<Int, Int>? = null
            private set

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun disconnect() {
            disconnectCalled = true
        }

        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> {
            return SshResult.Success("")
        }

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> {
            openCalls += 1
            lastRequestedSessionName = sessionName
            lastRequestedColsRows = cols to rows
            val session = nextPty
                ?: return SshResult.Failure.NetworkUnreachable("No fake PTY configured")
            return SshResult.Success(session)
        }
    }
}
