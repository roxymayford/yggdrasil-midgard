package com.roxymayford.roxterm.data.ssh

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.TunnelStatus
import com.roxymayford.roxterm.domain.repository.SshLocalPortForward
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class PortForwardManagerTest {

    private class FakeLocalPortForward(
        private val serverSocket: ServerSocket,
        override val remoteHost: String,
        override val remotePort: Int
    ) : SshLocalPortForward {

        private val releaseLatch = CountDownLatch(1)

        @Volatile
        private var closed = false

        @Volatile
        private var dropped = false

        override val localPort: Int = serverSocket.localPort

        override val isActive: Boolean
            get() = !closed && !dropped && !serverSocket.isClosed

        override fun listenBlocking() {
            try {
                releaseLatch.await()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        fun simulateDrop() {
            dropped = true
            releaseLatch.countDown()
            runCatching { serverSocket.close() }
        }

        override fun close() {
            closed = true
            releaseLatch.countDown()
            runCatching { serverSocket.close() }
        }
    }

    private class FakeForwardSshRepository : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("ubuntu@server:22"))

        val openForwardCalls = AtomicInteger(0)
        val createdForwards = mutableListOf<FakeLocalPortForward>()
        var failOpenForward: SshResult.Failure? = null

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun disconnect() = Unit

        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> =
            SshResult.Success("")

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> = SshResult.Failure.CommandRejected("unused")

        override suspend fun openLocalPortForward(
            serverSocket: ServerSocket,
            remoteHost: String,
            remotePort: Int
        ): SshResult<SshLocalPortForward> {
            failOpenForward?.let { return it }
            openForwardCalls.incrementAndGet()
            val handle = FakeLocalPortForward(
                serverSocket = serverSocket,
                remoteHost = remoteHost,
                remotePort = remotePort
            )
            synchronized(createdForwards) {
                createdForwards.add(handle)
            }
            return SshResult.Success(handle)
        }
    }

    private fun ioDispatchers(): AppDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.IO
        override val default: CoroutineDispatcher = Dispatchers.Default
        override val main: CoroutineDispatcher = Dispatchers.Default
    }

    @Test
    fun `rejects invalid ports and non-loopback remote hosts`() = runTest {
        val repo = FakeForwardSshRepository()
        val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val manager = PortForwardManager(repo, managerScope, ioDispatchers())
        try {
            assertTrue(manager.open(0) is SshResult.Failure.CommandRejected)
            assertTrue(manager.open(-5) is SshResult.Failure.CommandRejected)
            assertTrue(manager.open(65536) is SshResult.Failure.CommandRejected)
            assertTrue(
                manager.open(3000, remoteHost = "192.168.1.25") is SshResult.Failure.CommandRejected
            )
            assertTrue(
                manager.open(3000, remoteHost = "example.com") is SshResult.Failure.CommandRejected
            )
            assertEquals(0, repo.openForwardCalls.get())
        } finally {
            manager.closeAll()
            managerScope.cancel()
        }
    }

    @Test
    fun `ref-counts same port leases and closes socket only when final lease closes`() = runTest {
        val repo = FakeForwardSshRepository()
        val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val manager = PortForwardManager(
            sshRepository = repo,
            scope = managerScope,
            dispatchers = ioDispatchers(),
            socketFactory = { PortForwardManager.bindLoopbackSocket(0) }
        )
        try {
            val lease1Result = manager.open(5173)
            val lease2Result = manager.open(5173)
            assertTrue(lease1Result is SshResult.Success)
            assertTrue(lease2Result is SshResult.Success)

            val lease1 = (lease1Result as SshResult.Success).data
            val lease2 = (lease2Result as SshResult.Success).data
            assertEquals(lease1.tunnel.localPort, lease2.tunnel.localPort)
            assertNotEquals(lease1.leaseId, lease2.leaseId)
            assertEquals(1, repo.openForwardCalls.get())
            assertEquals(1, manager.tunnels.value.size)
            assertEquals(TunnelStatus.ACTIVE, manager.tunnels.value.single().status)

            // Tutup lease pertama: tunnel harus tetap hidup untuk lease kedua
            manager.close(lease1.leaseId)
            assertEquals(1, manager.tunnels.value.size)
            assertTrue(repo.createdForwards.single().isActive)

            // Tutup lease terakhir: tunnel dan socket ditutup penuh
            manager.close(lease2.leaseId)
            assertTrue(manager.tunnels.value.isEmpty())
            assertTrue(!repo.createdForwards.single().isActive)
        } finally {
            manager.closeAll()
            managerScope.cancel()
        }
    }

    @Test
    fun `bindLoopbackSocket strictly binds loopback and falls back cleanly when port busy`() {
        val busySocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        var fallbackSocket: ServerSocket? = null
        try {
            val busyPort = busySocket.localPort
            fallbackSocket = PortForwardManager.bindLoopbackSocket(busyPort)
            assertTrue(fallbackSocket.inetAddress.isLoopbackAddress)
            assertNotEquals(busyPort, fallbackSocket.localPort)
            assertTrue(fallbackSocket.localPort in 1024..65535)
        } finally {
            runCatching { fallbackSocket?.close() }
            runCatching { busySocket.close() }
        }
    }

    @Test
    fun `restoreAll re-establishes active tunnel leases after connection drop`() = runTest {
        val repo = FakeForwardSshRepository()
        val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val manager = PortForwardManager(
            sshRepository = repo,
            scope = managerScope,
            dispatchers = ioDispatchers(),
            socketFactory = { PortForwardManager.bindLoopbackSocket(0) }
        )
        try {
            val res = manager.open(3000)
            assertTrue(res is SshResult.Success)
            val firstHandle = repo.createdForwards.first()

            // Simulasikan socket/SSH putus sehingga listener berhenti
            firstHandle.simulateDrop()
            // Beri kesempatan IO coroutine menyelesaikan markReconnectingIfCurrent
            withContext(Dispatchers.Default) {
                withTimeout(2_000L) {
                    manager.tunnels.first { it.firstOrNull()?.status == TunnelStatus.RECONNECTING }
                }
            }
            assertEquals(TunnelStatus.RECONNECTING, manager.tunnels.value.single().status)

            manager.restoreAll()
            assertEquals(2, repo.openForwardCalls.get())
            assertEquals(TunnelStatus.ACTIVE, manager.tunnels.value.single().status)
            assertTrue(repo.createdForwards.last().isActive)
        } finally {
            manager.closeAll()
            managerScope.cancel()
        }
    }
}
