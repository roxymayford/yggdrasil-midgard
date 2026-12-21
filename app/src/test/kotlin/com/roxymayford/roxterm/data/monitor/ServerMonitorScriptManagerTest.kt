package com.roxymayford.roxterm.data.monitor

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.AggressiveIpEntry
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.ExternalLoginEntry
import com.roxymayford.roxterm.domain.model.ServerHistoryPoint
import com.roxymayford.roxterm.domain.model.ServerMetricFormatter
import com.roxymayford.roxterm.domain.model.ServerMonitorInstallState
import com.roxymayford.roxterm.domain.model.ServerRamProcessEntry
import com.roxymayford.roxterm.domain.model.ServerSecurityReportFormatter
import com.roxymayford.roxterm.domain.model.ServerSecuritySummary24h
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.RemoteDirEntry
import com.roxymayford.roxterm.domain.repository.RemoteStatInfo
import com.roxymayford.roxterm.domain.repository.SftpBrowseChannel
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.MessageDigest

/**
 * Pengujian unit deterministik untuk [ServerMonitorScriptManager] dan [ServerSecurityReportFormatter].
 */
class ServerMonitorScriptManagerTest {

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    private val scriptBytes = "#!/usr/bin/env python3\nprint('roxterm-monitor')\n".toByteArray(Charsets.UTF_8)
    private val expectedSha256 = MessageDigest.getInstance("SHA-256")
        .digest(scriptBytes)
        .joinToString("") { "%02x".format(it) }

    @Test
    fun `checkStatus reports NOT_INSTALLED, OUTDATED, and INSTALLED without auto-installing`() = runTest {
        val fakeRepo = FakeMonitorSshRepository()
        val manager = ServerMonitorScriptManager(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { scriptBytes }
        )

        // 1. Belum terpasang (marker NOT_INSTALLED)
        fakeRepo.execResponder = { SshResult.Success("__ROXTERM_MONITOR_NOT_INSTALLED__\n") }
        val notInstalledRes = manager.checkStatus()
        assertTrue(notInstalledRes is SshResult.Success)
        val notInstalled = (notInstalledRes as SshResult.Success).data
        assertEquals(ServerMonitorInstallState.NOT_INSTALLED, notInstalled.state)
        assertEquals(ServerMonitorScriptManager.SCRIPT_VERSION, notInstalled.expectedVersion)
        assertEquals(expectedSha256, notInstalled.expectedSha256)
        assertEquals(0, fakeRepo.sftpOpenCount)
        assertEquals(0, fakeRepo.sftpWriteCount)

        // 2. Keluaran kosong / tanpa JSON version -> OUTDATED (tidak auto-install)
        fakeRepo.execResponder = { SshResult.Success("") }
        val emptyOutRes = manager.checkStatus()
        assertTrue(emptyOutRes is SshResult.Success)
        assertEquals(
            ServerMonitorInstallState.OUTDATED,
            (emptyOutRes as SshResult.Success).data.state
        )
        assertEquals(0, fakeRepo.sftpWriteCount)

        // 3. Versi salah -> OUTDATED
        fakeRepo.execResponder = {
            SshResult.Success("""{"status":"OK","version":"0.9.0","sha256":"$expectedSha256"}""")
        }
        val wrongVersionRes = manager.checkStatus()
        assertTrue(wrongVersionRes is SshResult.Success)
        val wrongVersion = (wrongVersionRes as SshResult.Success).data
        assertEquals(ServerMonitorInstallState.OUTDATED, wrongVersion.state)
        assertEquals("0.9.0", wrongVersion.installedVersion)
        assertEquals(0, fakeRepo.sftpWriteCount)

        // 4. SHA-256 tidak cocok -> OUTDATED
        fakeRepo.execResponder = {
            SshResult.Success("""{"status":"OK","version":"2.0.0","sha256":"deadbeef"}""")
        }
        val badHashRes = manager.checkStatus()
        assertTrue(badHashRes is SshResult.Success)
        assertEquals(
            ServerMonitorInstallState.OUTDATED,
            (badHashRes as SshResult.Success).data.state
        )
        assertEquals(0, fakeRepo.sftpWriteCount)

        // 5. Versi 2.0.0 & SHA-256 cocok -> INSTALLED
        fakeRepo.execResponder = {
            SshResult.Success("""{"status":"OK","version":"2.0.0","sha256":"$expectedSha256"}""")
        }
        val installedRes = manager.checkStatus()
        assertTrue(installedRes is SshResult.Success)
        val installed = (installedRes as SshResult.Success).data
        assertEquals(ServerMonitorInstallState.INSTALLED, installed.state)
        assertEquals("2.0.0", installed.installedVersion)
        assertEquals(expectedSha256, installed.installedSha256)
        assertEquals(0, fakeRepo.sftpWriteCount)
    }

    @Test
    fun `installOrUpdateScript uploads script via SFTP with 700 permissions and verifies version`() = runTest {
        val fakeRepo = FakeMonitorSshRepository()
        fakeRepo.execResponder = { cmd ->
            assertTrue(cmd.contains("'/home/ubuntu/.local/lib/roxterm/roxterm-monitor.py' version"))
            SshResult.Success("""{"status":"OK","version":"2.0.0","sha256":"$expectedSha256"}""")
        }
        val manager = ServerMonitorScriptManager(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { scriptBytes }
        )

        val result = manager.installOrUpdateScript()
        assertTrue(result is SshResult.Success)
        assertEquals("2.0.0", (result as SshResult.Success).data)
        assertEquals(1, fakeRepo.sftpWriteCount)
        assertEquals(
            listOf(
                "/home/ubuntu/.local",
                "/home/ubuntu/.local/lib",
                "/home/ubuntu/.local/lib/roxterm"
            ),
            fakeRepo.lastDirChain
        )
        assertEquals("/home/ubuntu/.local/lib/roxterm/roxterm-monitor.py", fakeRepo.lastWritePath)
        assertEquals(SftpTransferChannel.DEFAULT_DIR_PERMISSIONS, fakeRepo.lastDirPermissions)
        assertEquals(SftpTransferChannel.DEFAULT_DIR_PERMISSIONS, fakeRepo.lastFilePermissions)
        assertArrayEquals(scriptBytes, fakeRepo.lastWrittenBytes)
    }

    @Test
    fun `installOrUpdateScript rejects mismatched sha256 during post-upload verification`() = runTest {
        val fakeRepo = FakeMonitorSshRepository()
        fakeRepo.execResponder = {
            SshResult.Success("""{"status":"OK","version":"2.0.0","sha256":"0000"}""")
        }
        val manager = ServerMonitorScriptManager(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { scriptBytes }
        )

        val result = manager.installOrUpdateScript()
        assertTrue(result is SshResult.Failure.CommandRejected)
        assertEquals(1, fakeRepo.sftpWriteCount)
    }

    @Test
    fun `script version is 2_0_0 and constrained command enforces MemoryMax 28M below 30 MB`() {
        assertEquals("2.0.0", ServerMonitorScriptManager.SCRIPT_VERSION)
        assertEquals("28M", ServerMonitorScriptManager.CGROUP_MEMORY_MAX)
        val manager = ServerMonitorScriptManager(
            sshRepository = FakeMonitorSshRepository(),
            dispatchers = testDispatchers,
            scriptBytesProvider = { scriptBytes }
        )

        for (sub in listOf("snapshot", "sample")) {
            val cmd = manager.buildConstrainedCommand(subcommand = sub)
            assertTrue(cmd.contains("MemoryMax=28M"), "MemoryMax=28M wajib untuk $sub")
            assertFalse(cmd.contains("MemoryMax=64M"))
            assertTrue(cmd.contains("MemorySwapMax=0"))
            assertTrue(cmd.contains("timeout 12s"))
            assertTrue(cmd.contains("nice -n 19"))
            assertTrue(cmd.contains("ionice -c 3"))
            assertTrue(cmd.contains("roxterm-monitor.py\" $sub"))
        }
        assertEquals(
            manager.buildConstrainedCommand(subcommand = "snapshot"),
            manager.buildConstrainedSnapshotCommand()
        )
        val rejected = runCatching { manager.buildConstrainedCommand(subcommand = "enable-timer") }
        assertTrue(rejected.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `uninstallScript disables timer best effort and removes script history and net state`() = runTest {
        val fakeRepo = FakeMonitorSshRepository()
        fakeRepo.execResponder = { SshResult.Success("") }
        val manager = ServerMonitorScriptManager(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { scriptBytes }
        )

        val result = manager.uninstallScript()
        assertTrue(result is SshResult.Success)
        val cmd = fakeRepo.executedCommands.single()
        assertTrue(cmd.contains("""python3 "${'$'}HOME/.local/lib/roxterm/roxterm-monitor.py" disable-timer"""))
        assertTrue(cmd.contains("|| true"))
        assertTrue(cmd.contains("""rm -f -- "${'$'}HOME/.local/lib/roxterm/roxterm-monitor.py""""))
        assertTrue(cmd.contains("""${'$'}HOME/.local/lib/roxterm/monitor_history.jsonl""""))
        assertTrue(cmd.contains("""${'$'}HOME/.local/lib/roxterm/monitor_net_state.json""""))
        assertTrue(cmd.indexOf("disable-timer") < cmd.indexOf("rm -f --"))
    }

    @Test
    fun `fetchSnapshot parses full JSON security summary and server resource metrics`() = runTest {
        val fakeRepo = FakeMonitorSshRepository()
        val fullSnapshotJson = "{" +
            "\"status\":\"OK\",\"version\":\"2.0.0\",\"hostname\":\"vps-prod\"," +
            "\"serverIp\":\"100.64.12.34\",\"reportDate\":\"20 Dec 2026\",\"reportTime\":\"23.07\"," +
            "\"uptimeSec\":172800,\"cpuCores\":2,\"cpuPercent\":18.5,\"load1\":0.42,\"load5\":0.35," +
            "\"load15\":0.28,\"memUsedMb\":1024,\"memTotalMb\":1945,\"swapUsedMb\":64," +
            "\"swapTotalMb\":512,\"diskUsedGb\":14.5,\"diskTotalGb\":40.0,\"tmuxSessionCount\":3," +
            "\"sshClientCount\":2,\"fail2banStatus\":\"active\",\"failedLoginAttempts24h\":49," +
            "\"bannedLast24h\":8,\"currentlyBanned\":3,\"totalBanned\":42," +
            "\"topAggressiveIps\":[{\"ip\":\"45.148.10.92\",\"attempts\":21}," +
            "{\"ip\":\"91.200.12.5\",\"attempts\":14}]," +
            "\"successfulExternalLogins\":[{\"ip\":\"100.64.12.34\",\"user\":\"ubuntu\",\"count\":2}]," +
            "\"permissionNote\":\"Sebagian log memerlukan akses grup adm.\"}"
        fakeRepo.execResponder = { cmd ->
            assertTrue(cmd.contains("MemoryMax=28M"))
            assertFalse(cmd.contains("MemoryMax=64M"))
            assertTrue(cmd.endsWith("python3 \"\$HOME/.local/lib/roxterm/roxterm-monitor.py\" snapshot; fi"))
            assertTrue(cmd.contains("timeout 12s"))
            assertTrue(cmd.contains("nice -n 19"))
            assertTrue(cmd.contains("ionice -c 3"))
            SshResult.Success(fullSnapshotJson)
        }

        val manager = ServerMonitorScriptManager(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { scriptBytes }
        )

        val result = manager.fetchSnapshot()
        assertTrue(result is SshResult.Success)
        val snap = (result as SshResult.Success).data
        assertEquals("2.0.0", snap.version)

        assertEquals("vps-prod", snap.security.hostname)
        assertEquals("100.64.12.34", snap.security.serverIp)
        assertEquals("20 Dec 2026", snap.security.reportDate)
        assertEquals("23.07", snap.security.reportTime)
        assertEquals("active", snap.security.fail2banStatus)
        assertEquals(49, snap.security.failedLoginAttempts24h)
        assertEquals(8, snap.security.bannedLast24h)
        assertEquals(3, snap.security.currentlyBanned)
        assertEquals(42, snap.security.totalBanned)
        assertEquals(
            listOf(
                AggressiveIpEntry("45.148.10.92", 21),
                AggressiveIpEntry("91.200.12.5", 14)
            ),
            snap.security.topAggressiveIps
        )
        assertEquals(
            listOf(ExternalLoginEntry("100.64.12.34", "ubuntu", 2)),
            snap.security.successfulExternalLogins
        )
        assertEquals("Sebagian log memerlukan akses grup adm.", snap.security.permissionNote)

        assertEquals(172_800L, snap.resources.uptimeSec)
        assertEquals(2, snap.resources.cpuCores)
        assertEquals(18.5f, snap.resources.cpuPercent, 0.01f)
        assertEquals(0.42f, snap.resources.load1, 0.001f)
        assertEquals(0.35f, snap.resources.load5, 0.001f)
        assertEquals(0.28f, snap.resources.load15, 0.001f)
        assertEquals(1024L, snap.resources.memUsedMb)
        assertEquals(1945L, snap.resources.memTotalMb)
        assertEquals(64L, snap.resources.swapUsedMb)
        assertEquals(512L, snap.resources.swapTotalMb)
        assertEquals(14.5f, snap.resources.diskUsedGb, 0.01f)
        assertEquals(40.0f, snap.resources.diskTotalGb, 0.01f)
        assertEquals(3, snap.resources.tmuxSessionCount)
        assertEquals(2, snap.resources.sshClientCount)
    }

    @Test
    fun `fetchSnapshot parses history points top RAM processes and agent peak RAM`() = runTest {
        val fakeRepo = FakeMonitorSshRepository()
        val json = "{" +
            "\"status\":\"OK\",\"version\":\"2.0.0\",\"hostname\":\"vps-prod\"," +
            "\"cpuCores\":2,\"cpuAvg\":21.5,\"cpuPeak\":48.0,\"load1\":0.5," +
            "\"memUsedMb\":900,\"memTotalMb\":1945,\"memAvailableMb\":850," +
            "\"memCachedMb\":120,\"memBuffersMb\":30,\"netRxBps\":2355.0,\"netTxBps\":466.0," +
            "\"agentPeakRamMb\":15.6,\"timerActive\":true," +
            "\"history\":[{\"ts\":1766300000,\"label\":\"14:00\",\"fullTime\":\"21 Des 2026 14:00\"," +
            "\"cpuAvg\":10.5,\"cpuPeak\":30.0,\"memPct\":46.2,\"load1\":0.3,\"diskPct\":36.0," +
            "\"netRxBps\":1200.0,\"netTxBps\":300.0}," +
            "{\"ts\":1766300060,\"label\":\"14:01\",\"fullTime\":\"21 Des 2026 14:01\"," +
            "\"cpuAvg\":12.0,\"cpuPeak\":35.0,\"memPct\":46.5,\"load1\":0.4,\"diskPct\":36.0," +
            "\"netRxBps\":0.0,\"netTxBps\":0.0}]," +
            "\"topRamProcesses\":[{\"pid\":812,\"name\":\"tmux: server\",\"cmd\":\"tmux new -s agent\"," +
            "\"rssMb\":42.5,\"memPct\":2.2,\"user\":\"ubuntu\"}," +
            "{\"pid\":1,\"name\":\"systemd\",\"cmd\":\"/sbin/init\",\"rssMb\":11.0,\"memPct\":0.6," +
            "\"user\":\"root\"}]}"
        fakeRepo.execResponder = { SshResult.Success(json) }
        val manager = ServerMonitorScriptManager(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { scriptBytes }
        )

        val snap = (manager.fetchSnapshot() as SshResult.Success).data
        assertEquals(2, snap.history.size)
        assertEquals(
            ServerHistoryPoint(
                ts = 1_766_300_000L,
                label = "14:00",
                fullTime = "21 Des 2026 14:00",
                cpuAvg = 10.5f,
                cpuPeak = 30.0f,
                memPct = 46.2f,
                load1 = 0.3f,
                diskPct = 36.0f,
                netRxBps = 1200f,
                netTxBps = 300f
            ),
            snap.history.first()
        )
        assertEquals("14:01", snap.history.last().label)
        assertEquals(2, snap.topRamProcesses.size)
        assertEquals(
            ServerRamProcessEntry(
                pid = 812,
                name = "tmux: server",
                cmd = "tmux new -s agent",
                rssMb = 42.5f,
                memPct = 2.2f,
                user = "ubuntu"
            ),
            snap.topRamProcesses.first()
        )
        assertTrue(snap.topRamProcesses.first().rssMb >= snap.topRamProcesses.last().rssMb)
        assertEquals(15.6f, snap.resources.agentPeakRamMb, 0.001f)
        assertTrue(snap.resources.agentPeakRamMb < 28f)
        assertTrue(snap.resources.timerActive)
        assertEquals(21.5f, snap.resources.cpuPercent, 0.001f)
        assertEquals(850L, snap.resources.memAvailableMb)
        assertEquals(120L, snap.resources.memCachedMb)
        assertEquals(30L, snap.resources.memBuffersMb)
        assertEquals(2355f, snap.resources.netRxBps, 0.01f)
        assertEquals(466f, snap.resources.netTxBps, 0.01f)
    }

    @Test
    fun `fetchQuickSample runs sample subcommand and preserves previous security summary`() = runTest {
        val fakeRepo = FakeMonitorSshRepository()
        fakeRepo.execResponder = { cmd ->
            assertTrue(cmd.contains("MemoryMax=28M"))
            assertTrue(cmd.contains("roxterm-monitor.py\" sample"))
            assertFalse(cmd.contains("roxterm-monitor.py\" snapshot"))
            SshResult.Success(
                "{\"status\":\"OK\",\"version\":\"2.0.0\",\"cpuCores\":2,\"cpuAvg\":9.0," +
                    "\"agentPeakRamMb\":14.2,\"history\":[{\"ts\":1,\"label\":\"14:02\"}]}"
            )
        }
        val manager = ServerMonitorScriptManager(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { scriptBytes }
        )
        val previous = ServerSecuritySummary24h(hostname = "vps-prod", failedLoginAttempts24h = 49)

        val withPrev = (manager.fetchQuickSample(previous) as SshResult.Success).data
        assertEquals(previous, withPrev.security)
        assertEquals(9.0f, withPrev.resources.cpuPercent, 0.001f)
        assertEquals(14.2f, withPrev.resources.agentPeakRamMb, 0.001f)
        assertEquals("14:02", withPrev.history.single().label)

        val withoutPrev = (manager.fetchQuickSample() as SshResult.Success).data
        assertEquals(0, withoutPrev.security.failedLoginAttempts24h)
        assertEquals(2, fakeRepo.executedCommands.size)

        fakeRepo.execResponder = { SshResult.Success("__ROXTERM_MONITOR_NOT_INSTALLED__\n") }
        assertTrue(manager.fetchQuickSample() is SshResult.Failure.CommandRejected)
        fakeRepo.execResponder = { SshResult.Success("not json") }
        assertTrue(manager.fetchQuickSample() is SshResult.Failure.CommandRejected)
        fakeRepo.execResponder = { SshResult.Success("""{"status":"ERROR","message":"boom"}""") }
        val failed = manager.fetchQuickSample()
        assertTrue(failed is SshResult.Failure.CommandRejected)
        assertEquals("boom", (failed as SshResult.Failure.CommandRejected).message)
    }

    @Test
    fun `setHistoryTimerEnabled runs enable-timer or disable-timer and returns timerActive`() = runTest {
        val fakeRepo = FakeMonitorSshRepository()
        val manager = ServerMonitorScriptManager(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { scriptBytes }
        )

        fakeRepo.execResponder = { cmd ->
            assertTrue(cmd.contains("roxterm-monitor.py\" enable-timer"))
            SshResult.Success("""{"status":"OK","version":"2.0.0","timerActive":true}""")
        }
        val enabled = manager.setHistoryTimerEnabled(true)
        assertTrue(enabled is SshResult.Success)
        assertTrue((enabled as SshResult.Success).data)

        fakeRepo.execResponder = { cmd ->
            assertTrue(cmd.contains("roxterm-monitor.py\" disable-timer"))
            SshResult.Success("""{"status":"OK","version":"2.0.0","timerActive":false}""")
        }
        val disabled = manager.setHistoryTimerEnabled(false)
        assertTrue(disabled is SshResult.Success)
        assertFalse((disabled as SshResult.Success).data)

        // Systemd user tidak tersedia -> pesan jelas dari skrip, bukan crash.
        fakeRepo.execResponder = {
            SshResult.Success("""{"status":"ERROR","timerActive":false,"message":"systemd user tidak tersedia"}""")
        }
        val unavailable = manager.setHistoryTimerEnabled(true)
        assertTrue(unavailable is SshResult.Failure.CommandRejected)
        assertEquals("systemd user tidak tersedia", (unavailable as SshResult.Failure.CommandRejected).message)

        fakeRepo.execResponder = { SshResult.Success("__ROXTERM_MONITOR_NOT_INSTALLED__\n") }
        assertTrue(manager.setHistoryTimerEnabled(true) is SshResult.Failure.CommandRejected)
        fakeRepo.execResponder = { SshResult.Success("garbage") }
        assertTrue(manager.setHistoryTimerEnabled(false) is SshResult.Failure.CommandRejected)
    }

    @Test
    fun `ServerMetricFormatter formats network rates and axis labels`() {
        assertEquals("0 B/s", ServerMetricFormatter.formatRateBps(0f))
        assertEquals("0 B/s", ServerMetricFormatter.formatRateBps(-5f))
        assertEquals("466 B/s", ServerMetricFormatter.formatRateBps(466f))
        assertEquals("2.3 KB/s", ServerMetricFormatter.formatRateBps(2355f))
        assertEquals("1.4 MB/s", ServerMetricFormatter.formatRateBps(1.4f * 1024f * 1024f))
        assertEquals("0B", ServerMetricFormatter.formatAxisBytes(0f))
        assertEquals("0B", ServerMetricFormatter.formatAxisBytes(Float.NaN))
        assertEquals("488K", ServerMetricFormatter.formatAxisBytes(500_000f))
        assertEquals("1.4M", ServerMetricFormatter.formatAxisBytes(1.4f * 1024f * 1024f))
    }

    @Test
    fun `ServerSecurityReportFormatter masks IPv4 and IPv6 and formats 24h summary`() {
        assertEquals("100.•••.•••.34", ServerSecurityReportFormatter.maskIpAddress("100.64.12.34"))
        assertEquals("2001:••••:1", ServerSecurityReportFormatter.maskIpAddress("2001:db8:85a3::1"))
        assertEquals("", ServerSecurityReportFormatter.maskIpAddress("   "))
        assertEquals("not-an-ip", ServerSecurityReportFormatter.maskIpAddress("not-an-ip"))

        val summary = ServerSecuritySummary24h(
            hostname = "vps-prod",
            serverIp = "100.64.12.34",
            reportDate = "20 Dec 2026",
            reportTime = "23.07",
            fail2banStatus = "active",
            failedLoginAttempts24h = 49,
            bannedLast24h = 8,
            currentlyBanned = 3,
            totalBanned = 42,
            topAggressiveIps = listOf(AggressiveIpEntry("45.148.10.92", 21)),
            successfulExternalLogins = listOf(ExternalLoginEntry("100.64.12.34", "ubuntu", 2))
        )

        val maskedReport = ServerSecurityReportFormatter.format24hSummary(summary, maskIp = true)
        assertTrue(maskedReport.contains("Ringkasan keamanan 24 jam"))
        assertTrue(maskedReport.contains("vps-prod · 100.•••.•••.34 · 20 Dec 2026"))
        assertTrue(maskedReport.contains("fail2ban: active"))
        assertTrue(maskedReport.contains("Percobaan login gagal: 49"))
        assertTrue(maskedReport.contains("IP diblokir (24 jam): 8 · sedang diblokir: 3 · total: 42"))
        assertTrue(maskedReport.contains("21  45.148.10.92"))
        assertTrue(maskedReport.contains("2× 100.64.12.34 (ubuntu)"))
        assertTrue(maskedReport.endsWith("23.07"))

        val unmaskedReport = ServerSecurityReportFormatter.format24hSummary(summary, maskIp = false)
        assertTrue(unmaskedReport.contains("vps-prod · 100.64.12.34 · 20 Dec 2026"))
        assertFalse(unmaskedReport.contains("100.•••.•••.34"))
    }

    private class FakeMonitorSshRepository : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("ubuntu@100.64.12.34:22", 10L))

        val executedCommands = mutableListOf<String>()
        var execResponder: (String) -> SshResult<String> = { SshResult.Success("") }
        var sftpOpenCount: Int = 0
        var sftpWriteCount: Int = 0
        var lastDirChain: List<String> = emptyList()
        var lastWritePath: String = ""
        var lastWrittenBytes: ByteArray = ByteArray(0)
        var lastDirPermissions: Int = 0
        var lastFilePermissions: Int = 0

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun disconnect() = Unit

        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> {
            executedCommands += command
            return execResponder(command)
        }

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> = SshResult.Failure.CommandRejected("unused")

        override suspend fun openBrowseSftpChannel(): SshResult<SftpBrowseChannel> {
            sftpOpenCount += 1
            return SshResult.Success(
                object : SftpBrowseChannel {
                    override suspend fun canonicalize(remotePath: String): SshResult<String> {
                        return SshResult.Success("/home/ubuntu")
                    }

                    override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
                        return SshResult.Success(null)
                    }

                    override suspend fun mkdirWithPermissions(
                        remotePath: String,
                        permissionsMode: Int
                    ): SshResult<Unit> = SshResult.Success(Unit)

                    override suspend fun listDirectory(remotePath: String): SshResult<List<RemoteDirEntry>> {
                        return SshResult.Success(emptyList())
                    }

                    override suspend fun writeScriptFileWithPermissions(
                        remoteDirChain: List<String>,
                        remoteFilePath: String,
                        contentBytes: ByteArray,
                        dirPermissions: Int,
                        filePermissions: Int
                    ): SshResult<Unit> {
                        sftpWriteCount += 1
                        lastDirChain = remoteDirChain
                        lastWritePath = remoteFilePath
                        lastWrittenBytes = contentBytes
                        lastDirPermissions = dirPermissions
                        lastFilePermissions = filePermissions
                        return SshResult.Success(Unit)
                    }

                    override fun close() = Unit
                }
            )
        }
    }
}
