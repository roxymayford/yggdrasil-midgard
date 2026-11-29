package com.roxymayford.roxterm.data.ssh

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListeningPortScannerTest {

    private class FakeExecSshRepository(
        private val onExec: (String) -> SshResult<String>
    ) : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("ubuntu@server:22"))

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun disconnect() = Unit

        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> =
            onExec(command)

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> = SshResult.Failure.CommandRejected("unused")
    }

    private fun TestScope.testDispatchers(): AppDispatchers {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return object : AppDispatchers {
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val main: CoroutineDispatcher = dispatcher
        }
    }

    @Test
    fun `parses ss -ltnpH output filtering loopback or wildcard and prioritizing dev ports`() {
        val sampleSs = """
            LISTEN 0      511        127.0.0.1:3000       0.0.0.0:*    users:(("node",pid=1234,fd=21))
            LISTEN 0      511            [::1]:5173          [::]:*    users:(("vite",pid=2345,fd=19))
            LISTEN 0      511        127.0.0.1:5173       0.0.0.0:*
            LISTEN 0      128          0.0.0.0:22         0.0.0.0:*    users:(("sshd",pid=812,fd=3))
            LISTEN 0      4096   127.0.0.53%lo:53         0.0.0.0:*    users:(("systemd-resolve",pid=412,fd=14))
            LISTEN 0      100      100.64.0.10:9000       0.0.0.0:*    users:(("tailscaled",pid=500,fd=4))
            LISTEN 0      511                *:8080             *:*    users:(("python3",pid=3001,fd=5))
        """.trimIndent()

        val parsed = ListeningPortParser.parse(sampleSs)

        assertEquals(listOf(3000, 5173, 8080, 22), parsed.map { it.port })
        assertEquals("node", parsed[0].processName)
        assertEquals("127.0.0.1", parsed[0].bindAddress)
        assertFalse(parsed[0].isSystemPort)

        assertEquals("vite", parsed[1].processName)
        assertEquals("127.0.0.1", parsed[1].bindAddress)
        assertFalse(parsed[1].isSystemPort)

        assertEquals("python3", parsed[2].processName)
        assertEquals("0.0.0.0", parsed[2].bindAddress)
        assertFalse(parsed[2].isSystemPort)

        assertEquals("sshd", parsed[3].processName)
        assertTrue(parsed[3].isSystemPort)
    }

    @Test
    fun `parses netstat fallback output and handles empty or header-only output`() {
        val sampleNetstat = """
            Active Internet connections (only servers)
            Proto Recv-Q Send-Q Local Address           Foreign Address         State       PID/Program name
            tcp        0      0 127.0.0.1:4000          0.0.0.0:*               LISTEN      4521/uvicorn
            tcp6       0      0 :::8888                 :::*                    LISTEN      -
            tcp        0      0 0.0.0.0:22              0.0.0.0:*               LISTEN      901/sshd
        """.trimIndent()

        val parsed = ListeningPortParser.parse(sampleNetstat)
        assertEquals(listOf(4000, 8888, 22), parsed.map { it.port })
        assertEquals("uvicorn", parsed[0].processName)
        assertNull(parsed[1].processName)
        assertTrue(parsed[2].isSystemPort)

        assertTrue(ListeningPortParser.parse("").isEmpty())
        assertTrue(
            ListeningPortParser.parse(
                "State      Recv-Q Send-Q Local Address:Port Peer Address:Port"
            ).isEmpty()
        )
    }

    @Test
    fun `scanner executes scan command and propagates ssh failures`() = runTest {
        val okRepo = FakeExecSshRepository { cmd ->
            assertTrue(cmd.contains("ss -ltnpH"))
            SshResult.Success("LISTEN 0 511 127.0.0.1:3000 0.0.0.0:* users:((\"next-server\",pid=99,fd=12))")
        }
        val okScanner = ListeningPortScanner(okRepo, testDispatchers())
        val okResult = okScanner.scan()
        assertTrue(okResult is SshResult.Success)
        assertEquals(3000, (okResult as SshResult.Success).data.single().port)

        val failRepo = FakeExecSshRepository {
            SshResult.Failure.NetworkUnreachable("offline")
        }
        val failScanner = ListeningPortScanner(failRepo, testDispatchers())
        val failResult = failScanner.scan()
        assertTrue(failResult is SshResult.Failure.NetworkUnreachable)
    }
}
