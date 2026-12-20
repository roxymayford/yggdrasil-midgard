package com.roxymayford.roxterm.data.upload

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SingleUploadOutcome
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.UploadErrorCode
import com.roxymayford.roxterm.domain.model.UploadMetadataSidecar
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadSourceKind
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Path
import java.security.MessageDigest

class SingleUploadRunnerTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `uploads file to part, writes metadata, verifies sha256, and finalizes atomically`() = runTest {
        val serverInboxRoot = tempDir.resolve("server_home/roxterm-inbox").toFile()
        val payload = "Hello RoxTerm SFTP upload integration test!".repeat(256).toByteArray()
        val stagingFile = tempDir.resolve("local_payload.txt").toFile().apply { writeBytes(payload) }
        val expectedSha = sha256Hex(payload)

        val fakeSsh = FakeUploadSshRepository(serverInboxRoot = serverInboxRoot)
        val runner = SingleUploadRunner(
            sshRepository = fakeSsh,
            dispatchers = testDispatchers,
            clockMs = { 1794825902000L }
        )

        val observedStates = mutableListOf<UploadState>()
        val outcome = runner.uploadSingleFile(
            taskId = "task-1",
            targetAgent = "sloth",
            stagingFile = stagingFile,
            originalName = "my log;rm -rf.txt",
            safeName = "20261116-104502_a9f3.txt",
            dateFolder = "2026-11-16",
            mimeType = "text/plain",
            sha256 = expectedSha,
            sourceKind = UploadSourceKind.SAF,
            onItemUpdated = { observedStates.add(it.state) }
        )

        assertTrue(outcome is SingleUploadOutcome.Delivered)
        val delivered = (outcome as SingleUploadOutcome.Delivered).item
        assertEquals(UploadState.DELIVERED, delivered.state)
        assertEquals(payload.size.toLong(), delivered.bytesSent)
        assertTrue(observedStates.contains(UploadState.PREPARING))
        assertTrue(observedStates.contains(UploadState.UPLOADING))
        assertTrue(observedStates.contains(UploadState.VERIFYING))
        assertEquals(UploadState.DELIVERED, observedStates.last())

        val finalFile = File(delivered.remoteFinalPath)
        assertTrue(finalFile.isFile)
        assertArrayEquals(payload, finalFile.readBytes())
        assertFalse(File(delivered.remotePartPath).exists())

        val metaFile = File(delivered.remoteMetaPath)
        assertTrue(metaFile.isFile)
        val sidecar = Json { ignoreUnknownKeys = true }
            .decodeFromString(UploadMetadataSidecar.serializer(), metaFile.readText())
        assertEquals("my log;rm -rf.txt", sidecar.originalName)
        assertEquals(expectedSha, sidecar.sha256)
        assertEquals("sloth", sidecar.targetAgent)
        assertEquals(0x180, fakeSsh.lastChmodMode[delivered.remoteMetaPath])
    }

    @Test
    fun `resumes from partial part file offset on server`() = runTest {
        val serverInboxRoot = tempDir.resolve("server_resume/roxterm-inbox").toFile()
        val payload = ByteArray(100_000) { idx -> (idx % 251).toByte() }
        val stagingFile = tempDir.resolve("resume_payload.bin").toFile().apply { writeBytes(payload) }
        val expectedSha = sha256Hex(payload)

        val targetDir = File(serverInboxRoot, "greed/2026-11-16").apply { mkdirs() }
        val partFile = File(targetDir, "20261116-104502_b1c2.bin.part")
        partFile.writeBytes(payload.copyOfRange(0, 40_000))

        val fakeSsh = FakeUploadSshRepository(serverInboxRoot = serverInboxRoot)
        val runner = SingleUploadRunner(
            sshRepository = fakeSsh,
            dispatchers = testDispatchers,
            clockMs = { 1794825902000L }
        )

        val outcome = runner.uploadSingleFile(
            taskId = "task-resume",
            targetAgent = "greed",
            stagingFile = stagingFile,
            originalName = "video.bin",
            safeName = "20261116-104502_b1c2.bin",
            dateFolder = "2026-11-16",
            mimeType = "application/octet-stream",
            sha256 = expectedSha,
            sourceKind = UploadSourceKind.PHOTO_PICKER,
            onItemUpdated = {}
        )

        assertTrue(outcome is SingleUploadOutcome.Delivered)
        val delivered = (outcome as SingleUploadOutcome.Delivered).item
        assertEquals(40_000L, fakeSsh.lastResumeOffset)
        assertArrayEquals(payload, File(delivered.remoteFinalPath).readBytes())
    }

    @Test
    fun `supports zero-byte empty file upload`() = runTest {
        val serverInboxRoot = tempDir.resolve("server_empty/roxterm-inbox").toFile()
        val emptyFile = tempDir.resolve("empty.txt").toFile().apply { writeBytes(ByteArray(0)) }
        val emptySha = sha256Hex(ByteArray(0))

        val fakeSsh = FakeUploadSshRepository(serverInboxRoot = serverInboxRoot)
        val runner = SingleUploadRunner(sshRepository = fakeSsh, dispatchers = testDispatchers)

        val outcome = runner.uploadSingleFile(
            taskId = "task-empty",
            targetAgent = "sloth",
            stagingFile = emptyFile,
            originalName = "empty.txt",
            safeName = "20261116-104502_0001.txt",
            dateFolder = "2026-11-16",
            mimeType = "text/plain",
            sha256 = emptySha,
            sourceKind = UploadSourceKind.SAF,
            onItemUpdated = {}
        )

        assertTrue(outcome is SingleUploadOutcome.Delivered)
        val delivered = (outcome as SingleUploadOutcome.Delivered).item
        assertEquals(0L, File(delivered.remoteFinalPath).length())
    }

    @Test
    fun `rejects upload when server available disk drops below 2 GB`() = runTest {
        val serverInboxRoot = tempDir.resolve("server_low_disk/roxterm-inbox").toFile()
        val payload = ByteArray(4_096) { 7 }
        val stagingFile = tempDir.resolve("small.bin").toFile().apply { writeBytes(payload) }

        val fakeSsh = FakeUploadSshRepository(
            serverInboxRoot = serverInboxRoot,
            availableDiskKb = (UploadQuotaPolicy.MIN_SERVER_FREE_BYTES / 1024L) - 10L
        )
        val runner = SingleUploadRunner(sshRepository = fakeSsh, dispatchers = testDispatchers)

        val outcome = runner.uploadSingleFile(
            taskId = "task-disk",
            targetAgent = "sloth",
            stagingFile = stagingFile,
            originalName = "small.bin",
            safeName = "20261116-104502_0002.bin",
            dateFolder = "2026-11-16",
            mimeType = "application/octet-stream",
            sha256 = sha256Hex(payload),
            sourceKind = UploadSourceKind.SAF,
            onItemUpdated = {}
        )

        assertTrue(outcome is SingleUploadOutcome.Failed)
        val failed = outcome as SingleUploadOutcome.Failed
        assertFalse(failed.isTransient)
        assertEquals(UploadErrorCode.SERVER_DISK_LOW, failed.item.errorCode)
        assertFalse(fakeSsh.sftpOpened)
    }

    @Test
    fun `fails cleanly and removes part when server sha256 verification fails`() = runTest {
        val serverInboxRoot = tempDir.resolve("server_hash_fail/roxterm-inbox").toFile()
        val payload = "Real content".toByteArray()
        val stagingFile = tempDir.resolve("hash.txt").toFile().apply { writeBytes(payload) }

        val fakeSsh = FakeUploadSshRepository(
            serverInboxRoot = serverInboxRoot,
            forceHashMismatch = true
        )
        val runner = SingleUploadRunner(sshRepository = fakeSsh, dispatchers = testDispatchers)

        val outcome = runner.uploadSingleFile(
            taskId = "task-hash",
            targetAgent = "sloth",
            stagingFile = stagingFile,
            originalName = "hash.txt",
            safeName = "20261116-104502_0003.txt",
            dateFolder = "2026-11-16",
            mimeType = "text/plain",
            sha256 = sha256Hex(payload),
            sourceKind = UploadSourceKind.SAF,
            onItemUpdated = {}
        )

        assertTrue(outcome is SingleUploadOutcome.Failed)
        val failed = outcome as SingleUploadOutcome.Failed
        assertFalse(failed.isTransient)
        assertEquals(UploadErrorCode.HASH_MISMATCH, failed.item.errorCode)
        assertFalse(File(failed.item.remotePartPath).exists())
    }

    @Test
    fun `rejects invalid agent name before touching ssh`() = runTest {
        val serverInboxRoot = tempDir.resolve("server_invalid/roxterm-inbox").toFile()
        val stagingFile = tempDir.resolve("a.txt").toFile().apply { writeText("hi") }
        val fakeSsh = FakeUploadSshRepository(serverInboxRoot = serverInboxRoot)
        val runner = SingleUploadRunner(sshRepository = fakeSsh, dispatchers = testDispatchers)

        val outcome = runner.uploadSingleFile(
            taskId = "task-bad-agent",
            targetAgent = "../etc",
            stagingFile = stagingFile,
            originalName = "a.txt",
            safeName = "20261116-104502_0004.txt",
            dateFolder = "2026-11-16",
            mimeType = "text/plain",
            sha256 = sha256Hex("hi".toByteArray()),
            sourceKind = UploadSourceKind.SAF,
            onItemUpdated = {}
        )

        assertTrue(outcome is SingleUploadOutcome.Failed)
        assertEquals(UploadErrorCode.INVALID_AGENT, (outcome as SingleUploadOutcome.Failed).item.errorCode)
    }

    @Test
    fun `cleans up remote part on coroutine cancellation`() = runTest {
        val serverInboxRoot = tempDir.resolve("server_cancel/roxterm-inbox").toFile()
        val stagingFile = tempDir.resolve("cancel.bin").toFile().apply { writeBytes(ByteArray(8192)) }
        val fakeSsh = FakeUploadSshRepository(
            serverInboxRoot = serverInboxRoot,
            cancelDuringUpload = true
        )
        val runner = SingleUploadRunner(sshRepository = fakeSsh, dispatchers = testDispatchers)
        val items = mutableListOf<UploadTaskItem>()

        try {
            runner.uploadSingleFile(
                taskId = "task-cancel",
                targetAgent = "sloth",
                stagingFile = stagingFile,
                originalName = "cancel.bin",
                safeName = "20261116-104502_0005.bin",
                dateFolder = "2026-11-16",
                mimeType = "application/octet-stream",
                sha256 = sha256Hex(stagingFile.readBytes()),
                sourceKind = UploadSourceKind.SAF,
                onItemUpdated = { items.add(it) }
            )
            fail("Expected CancellationException to be rethrown")
        } catch (_: CancellationException) {
            // Expected cancellation propagation
        }
        assertEquals(UploadState.CANCELLED, items.last().state)
        assertTrue(fakeSsh.cleanupCommandExecuted)
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }

    private class FakeUploadSshRepository(
        private val serverInboxRoot: File,
        private val availableDiskKb: Long = 10L * 1024L * 1024L,
        private val inboxUsedKb: Long = 1024L,
        private val forceHashMismatch: Boolean = false,
        private val cancelDuringUpload: Boolean = false
    ) : SshRepository {

        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("ubuntu@127.0.0.1:22", 10L))

        var sftpOpened: Boolean = false
        var lastResumeOffset: Long = -1L
        var cleanupCommandExecuted: Boolean = false
        val lastChmodMode = HashMap<String, Int>()

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun disconnect() = Unit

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
                        ROX_DF_AVAIL_KB=$availableDiskKb
                        ROX_INBOX_USED_KB=$inboxUsedKb
                        ROX_PART_BYTES=$partBytes
                        """.trimIndent()
                    )
                }
                command.contains("sha256sum") -> {
                    val dirPath = extractSingleQuotedAfter(command, "DIR_REAL=\$(realpath ")
                    val partName = extractQuotedSegment(command, "PART_PATH=")
                    val finalName = extractQuotedSegment(command, "FINAL_PATH=")
                    val metaName = extractQuotedSegment(command, "META_PATH=")
                    val expectedSha = Regex("""!= '([a-f0-9]{64})'""").find(command)?.groupValues?.get(1).orEmpty()

                    val partFile = File(dirPath, partName)
                    val finalFile = File(dirPath, finalName)
                    val metaFile = File(dirPath, metaName)

                    if (forceHashMismatch) {
                        partFile.delete()
                        metaFile.delete()
                        return SshResult.Failure.CommandRejected("Exit 44: ROX_ERR:HASH_MISMATCH")
                    }

                    val actualSha = MessageDigest.getInstance("SHA-256")
                        .digest(partFile.readBytes())
                        .joinToString("") { "%02x".format(it) }
                    if (actualSha != expectedSha) {
                        partFile.delete()
                        metaFile.delete()
                        return SshResult.Failure.CommandRejected("Exit 44: ROX_ERR:HASH_MISMATCH")
                    }
                    partFile.renameTo(finalFile)
                    SshResult.Success("ROX_FINAL=${finalFile.absolutePath}\nROX_SHA256=$actualSha\n")
                }
                command.contains("rm -f") -> {
                    cleanupCommandExecuted = true
                    SshResult.Success("")
                }
                else -> SshResult.Failure.CommandRejected("Unsupported command in fake: $command")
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
            sftpOpened = true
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
                    lastResumeOffset = resumeOffset
                    if (cancelDuringUpload) {
                        throw CancellationException("Simulated user cancellation")
                    }
                    val target = File(remotePartPath)
                    target.parentFile?.mkdirs()
                    val allBytes = localFile.readBytes()
                    RandomAccessFile(target, "rw").use { raf ->
                        raf.seek(resumeOffset)
                        if (allBytes.size > resumeOffset.toInt()) {
                            raf.write(allBytes, resumeOffset.toInt(), allBytes.size - resumeOffset.toInt())
                        }
                    }
                    onProgressBytes(allBytes.size.toLong())
                    return SshResult.Success(allBytes.size.toLong())
                }

                override suspend fun writeSmallTextFile(
                    remotePath: String,
                    content: String,
                    permissionsMode: Int
                ): SshResult<Unit> {
                    File(remotePath).writeText(content)
                    lastChmodMode[remotePath] = permissionsMode
                    return SshResult.Success(Unit)
                }

                override suspend fun chmod(remotePath: String, permissionsMode: Int): SshResult<Unit> {
                    lastChmodMode[remotePath] = permissionsMode
                    return SshResult.Success(Unit)
                }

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
