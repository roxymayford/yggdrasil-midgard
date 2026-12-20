package com.roxymayford.roxterm.ui.terminal

import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.ssh.TerminalOutputSink
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Pengujian unit JUnit 5 untuk [TerminalViewModel] guna memastikan sink output PTY tetap
 * tersambung setelah UI dibuat ulang dan tidak re-attach saat hanya ukuran layar yang berubah.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TerminalViewModelTest {

    private lateinit var mainExecutor: ExecutorService
    private lateinit var ioExecutor: ExecutorService
    private lateinit var mainDispatcher: CoroutineDispatcher
    private lateinit var ioDispatcher: CoroutineDispatcher

    @BeforeEach
    fun setUp() {
        mainExecutor = Executors.newSingleThreadExecutor()
        ioExecutor = Executors.newFixedThreadPool(3)
        mainDispatcher = mainExecutor.asCoroutineDispatcher()
        ioDispatcher = ioExecutor.asCoroutineDispatcher()
        Dispatchers.setMain(mainDispatcher)
    }

    @AfterEach
    fun tearDown() {
        mainExecutor.shutdown()
        mainExecutor.awaitTermination(2L, TimeUnit.SECONDS)
        try {
            Dispatchers.resetMain()
        } finally {
            mainExecutor.shutdownNow()
            ioExecutor.shutdownNow()
        }
    }

    @Test
    fun `dimension change with same sink resizes without re-attaching PTY`() {
        val fakePty = FakeInteractivePtySession("agent_1")
        val fakeRepo = FakeTerminalSshRepository { _, _ -> fakePty }
        val viewModel = TerminalViewModel(
            rawSessionName = "agent_1",
            sshRepository = fakeRepo,
            dispatchers = ExecutorAppDispatchers(ioDispatcher, mainDispatcher)
        )
        val sink = RecordingOutputSink()

        try {
            onMain {
                viewModel.onTerminalDimensionsChanged(
                    cols = 48,
                    rows = 36,
                    widthPx = 1080,
                    heightPx = 1800,
                    sink = sink
                )
            }
            assertTrue(fakePty.awaitReadEntered(timeoutMs = 2_000L))
            assertEquals(1, fakeRepo.openCalls)

            fakePty.enqueueInbound("portrait ")
            assertTrue(sink.awaitContains("portrait ", timeoutMs = 2_000L))

            // Simulasi rotasi ke lanskap tanpa Activity recreation (sink tetap sama).
            onMain {
                viewModel.onTerminalDimensionsChanged(
                    cols = 96,
                    rows = 16,
                    widthPx = 2160,
                    heightPx = 640,
                    sink = sink
                )
            }
            assertTrue(fakePty.awaitResizeCount(1, timeoutMs = 2_000L))

            assertEquals(1, fakeRepo.openCalls)
            assertEquals(listOf(96 to 16), fakePty.snapshotResizeCalls())

            fakePty.enqueueInbound("landscape")
            assertTrue(sink.awaitContains("portrait landscape", timeoutMs = 2_000L))
            assertEquals("portrait landscape", sink.receivedText())
        } finally {
            fakePty.close()
            detachAndAwait(viewModel)
        }
    }

    @Test
    fun `recreating UI with new sink updates active output target instead of dropping bytes`() {
        val sessions = java.util.Collections.synchronizedList(mutableListOf<FakeInteractivePtySession>())
        val fakeRepo = FakeTerminalSshRepository { _, _ ->
            FakeInteractivePtySession("agent_1").also { sessions.add(it) }
        }
        val viewModel = TerminalViewModel(
            rawSessionName = "agent_1",
            sshRepository = fakeRepo,
            dispatchers = ExecutorAppDispatchers(ioDispatcher, mainDispatcher)
        )
        val oldSink = RecordingOutputSink()
        val newSink = RecordingOutputSink()

        try {
            onMain {
                viewModel.onTerminalDimensionsChanged(
                    cols = 48,
                    rows = 36,
                    widthPx = 1080,
                    heightPx = 1800,
                    sink = oldSink
                )
            }
            assertTrue(fakeRepo.awaitOpenCalls(1, timeoutMs = 2_000L))
            val firstSession = sessions.first()
            assertTrue(firstSession.awaitReadEntered(timeoutMs = 2_000L))

            firstSession.enqueueInbound("before-rotate")
            assertTrue(oldSink.awaitContains("before-rotate", timeoutMs = 2_000L))

            // Simulasi Activity/Compose recreated dengan controller & TerminalView baru.
            onMain {
                viewModel.clearOutputSink(oldSink)
                viewModel.onTerminalDimensionsChanged(
                    cols = 96,
                    rows = 16,
                    widthPx = 2160,
                    heightPx = 640,
                    sink = newSink
                )
            }
            assertTrue(fakeRepo.awaitOpenCalls(2, timeoutMs = 2_000L))
            val secondSession = sessions.last()
            assertTrue(secondSession.awaitReadEntered(timeoutMs = 2_000L))

            secondSession.enqueueInbound("after-rotate")
            assertTrue(newSink.awaitContains("after-rotate", timeoutMs = 2_000L))

            assertEquals("before-rotate", oldSink.receivedText())
            assertEquals("after-rotate", newSink.receivedText())
        } finally {
            sessions.forEach { it.close() }
            detachAndAwait(viewModel)
        }
    }

    @Test
    fun `touch scroll forwards SGR mouse wheel and alternate buffer arrows to PTY outbound stream`() {
        val fakePty = FakeInteractivePtySession("agent_1")
        val fakeRepo = FakeTerminalSshRepository { _, _ -> fakePty }
        val viewModel = TerminalViewModel(
            rawSessionName = "agent_1",
            sshRepository = fakeRepo,
            dispatchers = ExecutorAppDispatchers(ioDispatcher, mainDispatcher)
        )
        val sink = RecordingOutputSink()

        try {
            onMain {
                viewModel.onTerminalDimensionsChanged(
                    cols = 80,
                    rows = 24,
                    widthPx = 1080,
                    heightPx = 1800,
                    sink = sink
                )
            }
            assertTrue(fakePty.awaitReadEntered(timeoutMs = 2_000L))

            // Simulasikan tmux mengirim DECSET ?1006h ke sink PTY.
            fakePty.enqueueInbound("\u001b[?1049h\u001b[?1006h\u001b[?1000hready")
            assertTrue(sink.awaitContains("ready", timeoutMs = 2_000L))

            var sentMouse = false
            onMain {
                sentMouse = viewModel.onTouchScrollSteps(
                    rowsDelta = -1,
                    isMouseTrackingActive = true,
                    isAlternateBufferActive = true,
                    isCursorKeysApplicationMode = false,
                    col1Based = 10,
                    row1Based = 5,
                    cols = 80,
                    rows = 24
                )
            }
            assertTrue(sentMouse)
            assertTrue(fakePty.awaitOutboundContains("\u001b[<64;10;5M", timeoutMs = 2_000L))

            var sentNormal = true
            onMain {
                sentNormal = viewModel.onTouchScrollSteps(
                    rowsDelta = -1,
                    isMouseTrackingActive = false,
                    isAlternateBufferActive = false,
                    isCursorKeysApplicationMode = false,
                    col1Based = 10,
                    row1Based = 5,
                    cols = 80,
                    rows = 24
                )
            }
            assertFalse(sentNormal)
        } finally {
            fakePty.close()
            detachAndAwait(viewModel)
        }
    }

    private fun detachAndAwait(viewModel: TerminalViewModel) {
        val navigatedBack = CountDownLatch(1)
        val collectorScope = CoroutineScope(SupervisorJob() + ioDispatcher)
        val collectorJob = collectorScope.launch {
            viewModel.effects.collect { effect ->
                if (effect == TerminalUiEffect.NavigateBack) {
                    navigatedBack.countDown()
                }
            }
        }
        try {
            onMain { viewModel.detachAndNavigateBack() }
            navigatedBack.await(2L, TimeUnit.SECONDS)
            onMain { viewModel.viewModelScope.cancel() }
            onMain { Unit }
        } finally {
            collectorJob.cancel()
            collectorScope.cancel()
        }
    }

    private fun onMain(block: () -> Unit) {
        mainExecutor.submit(block).get(2L, TimeUnit.SECONDS)
    }

    private class ExecutorAppDispatchers(
        override val io: CoroutineDispatcher,
        override val main: CoroutineDispatcher
    ) : AppDispatchers {
        override val default: CoroutineDispatcher = main
    }

    private class RecordingOutputSink : TerminalOutputSink {
        private val lock = Object()
        private val buffer = ByteArrayOutputStream()

        override fun appendBytes(bytes: ByteArray, length: Int) {
            synchronized(lock) {
                buffer.write(bytes, 0, length)
                lock.notifyAll()
            }
        }

        override fun onSessionClosed(reason: String?) = Unit

        fun receivedText(): String = synchronized(lock) {
            buffer.toByteArray().decodeToString()
        }

        fun awaitContains(expected: String, timeoutMs: Long): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            synchronized(lock) {
                while (!buffer.toByteArray().decodeToString().contains(expected)) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0L) return false
                    lock.wait(remaining)
                }
                return true
            }
        }
    }

    private class FakeInteractivePtySession(
        override val sessionName: String
    ) : SshPtySession {
        private val inboundQueue = LinkedBlockingQueue<ByteArray>()
        private val readEnteredLatch = CountDownLatch(1)
        private val outboundLock = Object()
        private val outbound = ByteArrayOutputStream()
        private val resizeLock = Object()
        private val resizeCalls = mutableListOf<Pair<Int, Int>>()

        @Volatile
        private var closed = false

        override val isOpen: Boolean
            get() = !closed

        override val inputStream: InputStream = object : InputStream() {
            override fun read(): Int {
                val one = ByteArray(1)
                val count = read(one, 0, 1)
                return if (count <= 0) -1 else one[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (closed) return -1
                readEnteredLatch.countDown()
                val packet = try {
                    inboundQueue.take()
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
                synchronized(outboundLock) {
                    outbound.write(b)
                    outboundLock.notifyAll()
                }
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                synchronized(outboundLock) {
                    outbound.write(b, off, len)
                    outboundLock.notifyAll()
                }
            }
        }

        fun enqueueInbound(text: String) {
            inboundQueue.offer(text.toByteArray(Charsets.UTF_8))
        }

        fun awaitOutboundContains(expected: String, timeoutMs: Long): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            synchronized(outboundLock) {
                while (!outbound.toByteArray().decodeToString().contains(expected)) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0L) return false
                    outboundLock.wait(remaining)
                }
                return true
            }
        }

        fun awaitReadEntered(timeoutMs: Long): Boolean {
            return readEnteredLatch.await(timeoutMs, TimeUnit.MILLISECONDS)
        }

        override fun resizeWindow(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
            synchronized(resizeLock) {
                resizeCalls += cols to rows
                resizeLock.notifyAll()
            }
        }

        fun awaitResizeCount(target: Int, timeoutMs: Long): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            synchronized(resizeLock) {
                while (resizeCalls.size < target) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0L) return false
                    resizeLock.wait(remaining)
                }
                return true
            }
        }

        fun snapshotResizeCalls(): List<Pair<Int, Int>> = synchronized(resizeLock) {
            resizeCalls.toList()
        }

        override fun close() {
            closed = true
            inboundQueue.offer(ByteArray(0))
        }
    }

    private class FakeTerminalSshRepository(
        private val sessionFactory: (cols: Int, rows: Int) -> FakeInteractivePtySession
    ) : SshRepository {
        private val _connectionState = MutableStateFlow<ConnectionState>(
            ConnectionState.Connected("user@host:22", 10L)
        )
        override val connectionState: StateFlow<ConnectionState> = _connectionState

        private val openLock = Object()
        var openCalls: Int = 0
            private set

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun disconnect() = Unit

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
            val session = synchronized(openLock) {
                openCalls += 1
                val created = sessionFactory(cols, rows)
                openLock.notifyAll()
                created
            }
            return SshResult.Success(session)
        }

        fun awaitOpenCalls(target: Int, timeoutMs: Long): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            synchronized(openLock) {
                while (openCalls < target) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0L) return false
                    openLock.wait(remaining)
                }
                return true
            }
        }
    }
}
