package com.roxymayford.roxterm.data.upload

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.local.UploadPreferencesDataStore
import com.roxymayford.roxterm.data.local.UploadQueueDataStore
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.data.ssh.ConnectionTransport
import com.roxymayford.roxterm.domain.model.AgentSession
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ChatDeliveryStatus
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.HostKeyMismatchInfo
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.ProjectDirectory
import com.roxymayford.roxterm.domain.model.SshKeyIdentity
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadNetworkPolicy
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadSourceKind
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.domain.repository.TmuxRepository
import com.roxymayford.roxterm.domain.repository.VaultRepository
import com.roxymayford.roxterm.service.UploadNotificationHelper
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

class UploadQueueProcessorTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `processes multi-file batch, deletes staging, and sends combined paths once to TmuxSender`() = runTest {
        val harness = createHarness(scope = this)
        val file1Bytes = "BatchFileOne-".repeat(120).toByteArray()
        val file2Bytes = "BatchFileTwo-".repeat(90).toByteArray()
        val st1 = harness.createStagedFile("t1_20261116-104502_0001.png", file1Bytes)
        val st2 = harness.createStagedFile("t2_20261116-104502_0002.log", file2Bytes)

        harness.queueDataStore.enqueueTasks(
            listOf(
                buildQueuedTask("t1", "b1", "20261116-104502_0001.png", st1, file1Bytes, "Bandikan 2 file"),
                buildQueuedTask("t2", "b1", "20261116-104502_0002.log", st2, file2Bytes, "Bandikan 2 file")
            )
        )

        val res = harness.processor.processEligibleTasks(unmeteredWifiAvailable = false)
        assertEquals(2, res.deliveredCount)
        assertEquals(0, res.failedCount)
        assertFalse(res.needsTransientRetry)
        assertEquals(1, harness.leaseAcquireCount.get())
        assertEquals(1, harness.leaseReleaseCount.get())

        assertFalse(st1.exists())
        assertFalse(st2.exists())
        assertEquals(1, harness.fakeTmux.sentCalls.size)
        val sentMsg = harness.fakeTmux.sentCalls.single().text
        assertTrue(sentMsg.contains("20261116-104502_0001.png"))
        assertTrue(sentMsg.contains("20261116-104502_0002.log"))
        assertTrue(sentMsg.endsWith("Bandikan 2 file"))
        assertFalse(harness.fakeTmux.sentCalls.single().pressEnter)

        val finalTasks = harness.queueDataStore.getTasksSnapshot()
        assertTrue(finalTasks.all { it.state == UploadState.SENT_TO_CHAT })
        assertTrue(finalTasks.all { it.chatDeliveryStatus == ChatDeliveryStatus.INSERTED_WITHOUT_ENTER })
    }

    @Test
    fun `resumes partial upload after transient failure and increments retryAttempt`() = runTest {
        val harness = createHarness(scope = this)
        val payload = ByteArray(16_384) { idx -> (idx % 251).toByte() }
        val st1 = harness.createStagedFile("t_retry_20261116-104502_abcd.bin", payload)

        harness.queueDataStore.enqueueTasks(
            listOf(buildQueuedTask("t_retry", "b_retry", "20261116-104502_abcd.bin", st1, payload, "Resume OK"))
        )

        harness.fakeSsh.failWriteAtByteOffset = 6_144L
        val firstRun = harness.processor.processEligibleTasks(unmeteredWifiAvailable = false)
        assertTrue(firstRun.needsTransientRetry)
        assertEquals(0, firstRun.failedCount)
        assertTrue(st1.exists())

        val pausedTask = harness.queueDataStore.getTasksSnapshot().single()
        assertEquals(UploadState.QUEUED, pausedTask.state)
        assertEquals(1, pausedTask.retryAttempt)

        // Simulasikan koneksi kembali pulih; .part harus dilanjutkan dari offset 6144 tanpa mulai dari 0.
        harness.fakeSsh.failWriteAtByteOffset = null
        val secondRun = harness.processor.processEligibleTasks(unmeteredWifiAvailable = false)
        assertEquals(1, secondRun.deliveredCount)
        assertFalse(secondRun.needsTransientRetry)
        assertTrue(harness.fakeSsh.observedResumeOffsets.contains(6_144L))
        assertArrayEquals(
            payload,
            harness.serverInboxRoot.resolve("sloth/2026-11-16/20261116-104502_abcd.bin").readBytes()
        )
        assertEquals(UploadState.SENT_TO_CHAT, harness.queueDataStore.getTasksSnapshot().single().state)
    }

    @Test
    fun `enforces WIFI_ONLY_LARGE by skipping large queued file until unmetered or forced`() = runTest {
        val harness = createHarness(scope = this)
        harness.preferencesDataStore.updateGlobalDefaults(networkPolicy = UploadNetworkPolicy.WIFI_ONLY_LARGE)

        val smallBytes = "SmallNote".toByteArray()
        val smallSt = harness.createStagedFile("small_20261116-104502_0003.txt", smallBytes)
        val bigDummySt = harness.createStagedFile("big_20261116-104502_0004.mp4", smallBytes)

        val largeTask = UploadTaskItem(
            taskId = "t_big",
            batchId = "b_wifi",
            targetAgent = "sloth",
            originalName = "big.mp4",
            safeName = "20261116-104502_0004.mp4",
            dateFolder = "2026-11-16",
            mimeType = "video/mp4",
            category = UploadFileCategory.VIDEO,
            sourceKind = UploadSourceKind.PHOTO_PICKER,
            totalBytes = 25L * 1024L * 1024L,
            sha256 = sha256Hex(smallBytes),
            state = UploadState.QUEUED,
            localStagingPath = bigDummySt.absolutePath
        )
        val smallTask = buildQueuedTask("t_small", "b_small", "20261116-104502_0003.txt", smallSt, smallBytes, "Hi")
        harness.queueDataStore.enqueueTasks(listOf(largeTask, smallTask))

        val cellularRun = harness.processor.processEligibleTasks(unmeteredWifiAvailable = false)
        assertEquals(1, cellularRun.deliveredCount)
        assertEquals(1, cellularRun.waitingWifiCount)

        val tasksAfterCellular = harness.queueDataStore.getTasksSnapshot()
        assertEquals(UploadState.SENT_TO_CHAT, tasksAfterCellular.first { it.taskId == "t_small" }.state)
        assertEquals(UploadState.QUEUED, tasksAfterCellular.first { it.taskId == "t_big" }.state)
    }

    @Test
    fun `reconnects SSH from saved profile on background wakeup and rejects host key mismatch permanently`() = runTest {
        val harness = createHarness(scope = this)
        harness.fakeSsh.connectionStateFlow.value = ConnectionState.Disconnected

        val bytes = "WakeupPayload".toByteArray()
        val stOk = harness.createStagedFile("t_wake_20261116-104502_0006.txt", bytes)
        harness.queueDataStore.enqueueTasks(
            listOf(buildQueuedTask("t_wake", "b_wake", "20261116-104502_0006.txt", stOk, bytes, "Halo"))
        )

        val okRun = harness.processor.processEligibleTasks(unmeteredWifiAvailable = false)
        assertEquals(1, okRun.deliveredCount)
        assertTrue(harness.fakeSsh.connectCallCount >= 1)
        assertEquals(UploadState.SENT_TO_CHAT, harness.queueDataStore.getTasksSnapshot().single().state)

        // Simulasikan SSH terputus dan mengalami HostKeyMismatch saat menyambung ulang.
        harness.fakeSsh.connectionStateFlow.value = ConnectionState.Disconnected
        harness.fakeSsh.nextConnectResult = SshResult.Failure.HostKeyMismatch(
            HostKeyMismatchInfo(
                host = "10.0.0.1",
                port = 22,
                expectedFingerprint = "SHA256:aaa",
                actualFingerprint = "SHA256:bbb",
                actualAlgorithm = "ssh-ed25519"
            )
        )
        val stFail = harness.createStagedFile("t_hk_20261116-104502_0005.txt", bytes)
        harness.queueDataStore.enqueueTasks(
            listOf(buildQueuedTask("t_hk", "b_hk", "20261116-104502_0005.txt", stFail, bytes, ""))
        )

        val failRun = harness.processor.processEligibleTasks(unmeteredWifiAvailable = false)
        assertTrue(failRun.permanentFailure)
        assertFalse(failRun.needsTransientRetry)
        assertEquals(2, harness.leaseAcquireCount.get())
        assertEquals(2, harness.leaseReleaseCount.get())
        assertEquals(
            UploadState.FAILED,
            harness.queueDataStore.getTasksSnapshot().first { it.taskId == "t_hk" }.state
        )
    }

    @Test
    fun `extracts bounded video frames and sends derived frames plus info file to TmuxSender`() = runTest {
        val harness = createHarness(scope = this)
        val videoBytes = "synthetic-mp4-stream".toByteArray()
        val stagedVideo = harness.createStagedFile("t_vid_20261116-104502_0010.mp4", videoBytes)
        val task = buildQueuedTask(
            taskId = "t_vid",
            batchId = "b_vid",
            safeName = "20261116-104502_0010.mp4",
            stagingFile = stagedVideo,
            payload = videoBytes,
            caption = "Cek bug video ini"
        ).copy(mimeType = "video/mp4", category = UploadFileCategory.VIDEO)

        harness.queueDataStore.enqueueTasks(listOf(task))

        val outcome = harness.processor.processEligibleTasks(unmeteredWifiAvailable = true)

        assertEquals(1, outcome.deliveredCount)
        assertEquals(0, outcome.failedCount)

        val saved = harness.queueDataStore.getTasksSnapshot().single()
        assertEquals(UploadState.SENT_TO_CHAT, saved.state)
        assertEquals(ChatDeliveryStatus.INSERTED_WITHOUT_ENTER, saved.chatDeliveryStatus)
        assertEquals(3, saved.derivedArtifactPaths.size)
        assertTrue(saved.derivedArtifactPaths.any { it.endsWith("20261116-104502_0010_frame_01.jpg") })
        assertTrue(saved.derivedArtifactPaths.any { it.endsWith("20261116-104502_0010_frame_02.jpg") })
        assertTrue(saved.derivedArtifactPaths.any { it.endsWith("20261116-104502_0010.info.txt") })

        assertEquals(1, harness.fakeTmux.sentCalls.size)
        val sentText = harness.fakeTmux.sentCalls.single().text
        assertTrue(sentText.contains("_frame_01.jpg"))
        assertTrue(sentText.contains("_frame_02.jpg"))
        assertTrue(sentText.contains(".info.txt"))
        assertTrue(sentText.contains("Cek bug video ini"))
    }

    @Test
    fun `falls back gracefully to original video path when server lacks ffmpeg`() = runTest {
        val harness = createHarness(scope = this)
        harness.fakeSsh.simulateFfmpegMissing = true

        val videoBytes = "synthetic-mp4-no-ffmpeg".toByteArray()
        val stagedVideo = harness.createStagedFile("t_vid2_20261116-104502_0011.mp4", videoBytes)
        val task = buildQueuedTask(
            taskId = "t_vid2",
            batchId = "b_vid2",
            safeName = "20261116-104502_0011.mp4",
            stagingFile = stagedVideo,
            payload = videoBytes,
            caption = "Video tanpa ffmpeg"
        ).copy(mimeType = "video/mp4", category = UploadFileCategory.VIDEO)

        harness.queueDataStore.enqueueTasks(listOf(task))

        val outcome = harness.processor.processEligibleTasks(unmeteredWifiAvailable = true)

        assertEquals(1, outcome.deliveredCount)
        assertEquals(0, outcome.failedCount)

        val saved = harness.queueDataStore.getTasksSnapshot().single()
        assertEquals(UploadState.SENT_TO_CHAT, saved.state)
        assertTrue(saved.derivedArtifactPaths.isEmpty())
        assertTrue(harness.fakeTmux.sentCalls.single().text.contains("20261116-104502_0011.mp4"))
    }

    @Test
    fun `emits indeterminate and determinate upload notification progress with dash-free labels`() = runTest {
        val base = UploadTaskItem(
            taskId = "prog-1",
            targetAgent = "sloth",
            originalName = "asset.bin",
            safeName = "asset.bin",
            mimeType = "application/octet-stream",
            category = UploadFileCategory.OTHER,
            sourceKind = UploadSourceKind.SAF,
            totalBytes = 1000L,
            bytesSent = 0L,
            state = UploadState.QUEUED
        )

        assertEquals(
            UploadQueueProcessor.INDETERMINATE_PROGRESS_PERCENT,
            UploadQueueProcessor.resolveNotificationPercent(base.copy(state = UploadState.PREPARING))
        )
        assertEquals(
            UploadQueueProcessor.INDETERMINATE_PROGRESS_PERCENT,
            UploadQueueProcessor.resolveNotificationPercent(base.copy(state = UploadState.UPLOADING, bytesSent = 0L))
        )
        assertEquals(
            45,
            UploadQueueProcessor.resolveNotificationPercent(base.copy(state = UploadState.UPLOADING, bytesSent = 450L))
        )
        assertEquals(
            UploadQueueProcessor.INDETERMINATE_PROGRESS_PERCENT,
            UploadQueueProcessor.resolveNotificationPercent(base.copy(state = UploadState.VERIFYING, bytesSent = 1000L))
        )
        assertEquals(
            100,
            UploadQueueProcessor.resolveNotificationPercent(base.copy(state = UploadState.DELIVERED, bytesSent = 1000L))
        )

        val indeterminateText = UploadNotificationHelper.formatProgressText(
            currentIndex = 1,
            totalCount = 2,
            percent = UploadNotificationHelper.INDETERMINATE_PROGRESS
        )
        assertTrue(indeterminateText.contains("File 1/2"))
        assertFalse(indeterminateText.contains(" - "))
        assertFalse(indeterminateText.contains("—"))

        val determinateText = UploadNotificationHelper.formatProgressText(
            currentIndex = 1,
            totalCount = 2,
            percent = 45
        )
        assertEquals("File 1/2 • 45% selesai", determinateText)

        val harness = createHarness(scope = this)
        val payload = ByteArray(4096) { 0x41 }
        val staged = harness.createStagedFile("t_prog_20261116-104502_0020.bin", payload)
        harness.queueDataStore.enqueueTasks(
            listOf(buildQueuedTask("t_prog", "b_prog", "20261116-104502_0020.bin", staged, payload, "uji progres"))
        )

        val emittedPercents = mutableListOf<Int>()
        val outcome = harness.processor.processEligibleTasks(
            unmeteredWifiAvailable = true,
            onProgressUpdate = { _, _, _, pct -> emittedPercents.add(pct) }
        )

        assertEquals(1, outcome.deliveredCount)
        assertEquals(UploadQueueProcessor.INDETERMINATE_PROGRESS_PERCENT, emittedPercents.first())
        assertTrue(emittedPercents.contains(100))
    }

    private fun buildQueuedTask(
        taskId: String,
        batchId: String,
        safeName: String,
        stagingFile: File,
        payload: ByteArray,
        caption: String
    ): UploadTaskItem {
        return UploadTaskItem(
            taskId = taskId,
            batchId = batchId,
            targetAgent = "sloth",
            originalName = stagingFile.name,
            safeName = safeName,
            dateFolder = "2026-11-16",
            mimeType = "application/octet-stream",
            category = UploadQuotaPolicy.classifyFile(safeName.substringAfterLast('.', ""), null),
            sourceKind = UploadSourceKind.SAF,
            totalBytes = payload.size.toLong(),
            sha256 = sha256Hex(payload),
            state = UploadState.QUEUED,
            localStagingPath = stagingFile.absolutePath,
            caption = caption
        )
    }

    private fun createHarness(scope: TestScope): ProcessorHarness {
        val inboxRoot = tempDir.resolve("server_home/roxterm-inbox").toFile()
        val stagingRoot = tempDir.resolve("app_staging").toFile().apply { mkdirs() }
        val queueDs = PreferenceDataStoreFactory.create(
            scope = scope.backgroundScope,
            produceFile = { tempDir.resolve("queue_${System.nanoTime()}.preferences_pb").toFile() }
        )
        val prefsDs = PreferenceDataStoreFactory.create(
            scope = scope.backgroundScope,
            produceFile = { tempDir.resolve("prefs_${System.nanoTime()}.preferences_pb").toFile() }
        )
        val queueDataStore = UploadQueueDataStore(queueDs, testDispatchers)
        val preferencesDataStore = UploadPreferencesDataStore(prefsDs, testDispatchers)
        val localFileStager = LocalFileStager(stagingRoot, testDispatchers)
        val fakeSsh = FakeQueueSshRepository(inboxRoot)
        val fakeTmux = FakeQueueTmuxRepository()
        val fakeVault = FakeVaultRepository()
        val runner = SingleUploadRunner(
            sshRepository = fakeSsh,
            dispatchers = testDispatchers,
            clockMs = { 1794825902000L }
        )
        val tmuxSender = TmuxSender(fakeTmux)
        val transport = object : ConnectionTransport {
            override suspend fun connect(profile: SshProfile): SshResult<Unit> = fakeSsh.connect(profile)
            override suspend fun disconnect() = fakeSsh.disconnect()
        }
        val stateMachine = ConnectionStateMachine(
            transport = transport,
            scope = scope.backgroundScope,
            dispatchers = testDispatchers
        )
        val acquires = AtomicInteger(0)
        val releases = AtomicInteger(0)
        val processor = UploadQueueProcessor(
            queueDataStore = queueDataStore,
            preferencesDataStore = preferencesDataStore,
            localFileStager = localFileStager,
            singleUploadRunner = runner,
            tmuxSender = tmuxSender,
            sshRepository = fakeSsh,
            vaultRepository = fakeVault,
            connectionStateMachine = stateMachine,
            agentStatusProvider = { mapOf("sloth" to AgentStatus.IDLE) },
            leaseAcquire = { acquires.incrementAndGet() },
            leaseRelease = { releases.incrementAndGet() },
            dispatchers = testDispatchers,
            clockMs = { 1794825902000L }
        )
        return ProcessorHarness(
            serverInboxRoot = inboxRoot,
            stagingRoot = stagingRoot,
            queueDataStore = queueDataStore,
            preferencesDataStore = preferencesDataStore,
            fakeSsh = fakeSsh,
            fakeTmux = fakeTmux,
            leaseAcquireCount = acquires,
            leaseReleaseCount = releases,
            processor = processor
        )
    }

    private class ProcessorHarness(
        val serverInboxRoot: File,
        val stagingRoot: File,
        val queueDataStore: UploadQueueDataStore,
        val preferencesDataStore: UploadPreferencesDataStore,
        val fakeSsh: FakeQueueSshRepository,
        val fakeTmux: FakeQueueTmuxRepository,
        val leaseAcquireCount: AtomicInteger,
        val leaseReleaseCount: AtomicInteger,
        val processor: UploadQueueProcessor
    ) {
        fun createStagedFile(name: String, bytes: ByteArray): File {
            return File(stagingRoot, name).apply { writeBytes(bytes) }
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private class FakeVaultRepository : VaultRepository {
        override suspend fun loadDefaultProfile(): SshProfile = SshProfile(
            host = "10.0.0.1",
            username = "ubuntu"
        )

        override suspend fun saveDefaultProfile(profile: SshProfile) = Unit
        override suspend fun getKeyIdentity(alias: String): SshKeyIdentity? = null
        override suspend fun generateOrLoadEd25519Key(alias: String, comment: String): SshKeyIdentity {
            return SshKeyIdentity(alias, "Ed25519", "ssh-ed25519 AAA", "SHA256:mock", 0L)
        }
        override suspend fun importPrivateKeyPem(alias: String, privateKeyText: String, passphrase: String?): SshKeyIdentity {
            return SshKeyIdentity(alias, "Ed25519", "ssh-ed25519 AAA", "SHA256:mock", 0L)
        }
        override suspend fun loadPrivateKeyText(alias: String): String? = null
        override suspend fun deleteKey(alias: String) = Unit
        override suspend fun getHostKeyPin(host: String, port: Int): HostKeyPin? = null
        override suspend fun saveHostKeyPin(pin: HostKeyPin) = Unit
        override suspend fun deleteHostKeyPin(host: String, port: Int) = Unit
    }

    private class FakeQueueTmuxRepository : TmuxRepository {
        data class SentCall(val sessionName: String, val text: String, val pressEnter: Boolean)
        val sentCalls = mutableListOf<SentCall>()

        override suspend fun listAgentSessions(): SshResult<List<AgentSession>> = SshResult.Success(emptyList())
        override suspend fun discoverProjectDirectories(): SshResult<List<ProjectDirectory>> =
            SshResult.Success(emptyList())
        override suspend fun createAgentSession(sessionName: String, workdir: String): SshResult<Unit> =
            SshResult.Success(Unit)
        override suspend fun sendKeys(sessionName: String, text: String, pressEnter: Boolean): SshResult<Unit> {
            sentCalls.add(SentCall(sessionName, text, pressEnter))
            return SshResult.Success(Unit)
        }
        override suspend fun capturePane(sessionName: String, lines: Int): SshResult<String> = SshResult.Success("")
        override suspend fun killSession(sessionName: String): SshResult<Unit> = SshResult.Success(Unit)
    }

    private class FakeQueueSshRepository(
        private val serverInboxRoot: File
    ) : SshRepository {
        val connectionStateFlow = MutableStateFlow<ConnectionState>(
            ConnectionState.Connected(hostLabel = "ubuntu@10.0.0.1:22")
        )
        override val connectionState: StateFlow<ConnectionState> = connectionStateFlow

        var nextConnectResult: SshResult<Unit> = SshResult.Success(Unit)
        var connectCallCount: Int = 0
        var failWriteAtByteOffset: Long? = null
        var simulateFfmpegMissing: Boolean = false
        val observedResumeOffsets = mutableListOf<Long>()

        override suspend fun connect(profile: SshProfile): SshResult<Unit> {
            connectCallCount += 1
            if (nextConnectResult is SshResult.Success) {
                connectionStateFlow.value = ConnectionState.Connected("${profile.username}@${profile.host}:${profile.port}")
            }
            return nextConnectResult
        }

        override suspend fun disconnect() {
            connectionStateFlow.value = ConnectionState.Disconnected
        }

        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> {
            return when {
                command.contains("mkdir -p") -> {
                    val agent = extractQuotedSegment(command, "AGENT_RAW=")
                    val date = extractQuotedSegment(command, "DIR_RAW=")
                    val part = extractQuotedSegment(command, "PART_PATH=")
                    val dir = File(serverInboxRoot, "$agent/$date").apply { mkdirs() }
                    val partFile = File(dir, part)
                    val partBytes = if (partFile.isFile) partFile.length() else 0L
                    SshResult.Success(
                        """
                        ROX_ROOT=${serverInboxRoot.absolutePath}
                        ROX_DIR=${dir.absolutePath}
                        ROX_DF_AVAIL_KB=${10L * 1024L * 1024L}
                        ROX_INBOX_USED_KB=128
                        ROX_PART_BYTES=$partBytes
                        """.trimIndent()
                    )
                }
                command.contains("sha256sum") -> {
                    val dirPath = extractSingleQuotedAfter(command, "DIR_REAL=\$(realpath ")
                    val partName = extractQuotedSegment(command, "PART_PATH=")
                    val finalName = extractQuotedSegment(command, "FINAL_PATH=")
                    val partFile = File(dirPath, partName)
                    val finalFile = File(dirPath, finalName)
                    val digestHex = MessageDigest.getInstance("SHA-256")
                        .digest(partFile.readBytes())
                        .joinToString("") { "%02x".format(it) }
                    if (finalFile.exists()) finalFile.delete()
                    partFile.renameTo(finalFile)
                    SshResult.Success("ROX_FINAL=${finalFile.absolutePath}\nROX_SHA256=$digestHex\n")
                }
                command.contains("ROX_VIDEO_STATUS") -> {
                    if (simulateFfmpegMissing) {
                        SshResult.Success("ROX_VIDEO_STATUS=NO_FFMPEG\n")
                    } else {
                        val dirPath = extractSingleQuotedAfter(command, "DIR_REAL=\$(realpath -- ")
                        val baseName = extractQuotedSegment(command, "BASE_NAME=")
                        val dir = File(dirPath).apply { mkdirs() }
                        val f1 = File(dir, "${baseName}_frame_01.jpg").apply { writeText("jpg1") }
                        val f2 = File(dir, "${baseName}_frame_02.jpg").apply { writeText("jpg2") }
                        val info = File(dir, "${baseName}.info.txt").apply { writeText("duration=4.0\n") }
                        SshResult.Success(
                            """
                            ROX_VIDEO_FRAME=${f1.absolutePath}
                            ROX_VIDEO_FRAME=${f2.absolutePath}
                            ROX_VIDEO_INFO=${info.absolutePath}
                            ROX_VIDEO_STATUS=OK
                            """.trimIndent()
                        )
                    }
                }
                command.contains("rm -f") -> SshResult.Success("")
                else -> SshResult.Success("")
            }
        }

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> = SshResult.Failure.CommandRejected("Not used")

        override suspend fun openSftpChannel(): SshResult<SftpTransferChannel> {
            return SshResult.Success(object : SftpTransferChannel {
                override suspend fun statSizeOrNull(remotePath: String): SshResult<Long?> {
                    val f = File(remotePath)
                    return SshResult.Success(if (f.isFile) f.length() else null)
                }

                override suspend fun uploadFileFromOffset(
                    localFile: File,
                    remotePartPath: String,
                    resumeOffset: Long,
                    onProgressBytes: (Long) -> Unit
                ): SshResult<Long> {
                    observedResumeOffsets.add(resumeOffset)
                    val dest = File(remotePartPath)
                    dest.parentFile?.mkdirs()
                    RandomAccessFile(localFile, "r").use { raf ->
                        raf.seek(resumeOffset)
                        RandomAccessFile(dest, "rw").use { out ->
                            out.seek(resumeOffset)
                            val buf = ByteArray(2048)
                            var offset = resumeOffset
                            while (true) {
                                val failAt = failWriteAtByteOffset
                                if (failAt != null && offset >= failAt) {
                                    return SshResult.Failure.NetworkUnreachable("Simulated drop at $offset")
                                }
                                val read = raf.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                offset += read
                                onProgressBytes(offset)
                            }
                            return SshResult.Success(offset)
                        }
                    }
                }

                override suspend fun writeSmallTextFile(
                    remotePath: String,
                    content: String,
                    permissionsMode: Int
                ): SshResult<Unit> {
                    File(remotePath).apply { parentFile?.mkdirs(); writeText(content) }
                    return SshResult.Success(Unit)
                }

                override suspend fun chmod(remotePath: String, permissionsMode: Int): SshResult<Unit> =
                    SshResult.Success(Unit)

                override suspend fun rename(oldPath: String, newPath: String): SshResult<Unit> {
                    File(oldPath).renameTo(File(newPath))
                    return SshResult.Success(Unit)
                }

                override suspend fun removeIfExists(remotePath: String): SshResult<Unit> {
                    File(remotePath).delete()
                    return SshResult.Success(Unit)
                }

                override fun close() = Unit
            })
        }

        private fun extractQuotedSegment(command: String, prefix: String): String {
            val regex = Regex("""$prefix[^']*'(.*?)'""")
            return regex.find(command)?.groupValues?.get(1).orEmpty()
        }

        private fun extractSingleQuotedAfter(command: String, marker: String): String {
            val escapedMarker = Regex.escape(marker)
            val regex = Regex("""$escapedMarker'([^']*)'""")
            return regex.find(command)?.groupValues?.get(1).orEmpty()
        }
    }
}
