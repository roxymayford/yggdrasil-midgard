package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxSanitizer
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.DownloadErrorCode
import com.roxymayford.roxterm.domain.model.DownloadState
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import com.roxymayford.roxterm.domain.model.DownloadVerificationStatus
import com.roxymayford.roxterm.domain.model.SingleDownloadOutcome
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.RemoteStatInfo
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
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Path
import java.security.MessageDigest

class DownloadResumeTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `resumes download from partial part offset, verifies sha256, and saves to Downloads`() = runTest {
        val root = "/home/ubuntu/roxterm-outbox/sloth"
        val remotePath = "$root/report.pdf"
        val payload = ByteArray(40 * 1024) { idx -> ((idx * 17 + 3) and 0xFF).toByte() }
        val sshRepo = FakeDownloadSshRepository(
            dirs = setOf(root),
            files = mutableMapOf(remotePath to FakeRemoteFile(payload, modifiedAtEpochSec = 1_700_000_000L))
        )

        val downloadsDir = tempDir.resolve("Downloads").toFile()
        val stagingDir = tempDir.resolve("staging").toFile().apply { mkdirs() }
        val partFile = File(stagingDir, "dl-resume.part").apply {
            writeBytes(payload.copyOfRange(0, 12 * 1024))
        }

        val runner = SingleDownloadRunner(
            sshRepository = sshRepo,
            fileSaver = FileSaver(DirectoryDownloadsBackend(downloadsDir), testDispatchers),
            serverHashClient = ServerExportHashClient(sshRepo),
            dispatchers = testDispatchers
        )

        val task = baseTask(
            taskId = "dl-resume",
            root = root,
            remotePath = remotePath,
            rawName = "report.pdf",
            partFile = partFile,
            totalBytes = payload.size.toLong(),
            mtimeSec = 1_700_000_000L
        )
        val outcome = runner.downloadSingleFile(
            task = task,
            verifySha256 = true,
            savePerAgentSubfolder = true,
            onItemUpdated = {}
        )

        assertTrue(outcome is SingleDownloadOutcome.Saved)
        val saved = (outcome as SingleDownloadOutcome.Saved).item
        assertEquals(DownloadState.SAVED, saved.state)
        assertEquals(DownloadVerificationStatus.VERIFIED, saved.verificationStatus)
        assertEquals(listOf(12L * 1024L), sshRepo.recordedResumeOffsets)
        assertFalse(partFile.exists())
        val finalFile = File(downloadsDir, "Download/roxterm/sloth/report.pdf")
        assertArrayEquals(payload, finalFile.readBytes())
    }

    @Test
    fun `resets stale part when server mtime changes and saves verified new bytes`() = runTest {
        val root = "/home/ubuntu/roxterm-outbox/sloth"
        val remotePath = "$root/build.log"
        val oldPrefix = "OLD_STALE_PREFIX".toByteArray()
        val newPayload = "FRESH_SERVER_CONTENT_WITH_DIFFERENT_MTIME".toByteArray()
        val sshRepo = FakeDownloadSshRepository(
            dirs = setOf(root),
            files = mutableMapOf(remotePath to FakeRemoteFile(newPayload, modifiedAtEpochSec = 1_700_000_555L))
        )

        val downloadsDir = tempDir.resolve("Downloads").toFile()
        val partFile = tempDir.resolve("staging/dl-reset.part").toFile().apply {
            parentFile?.mkdirs()
            writeBytes(oldPrefix)
        }

        val runner = SingleDownloadRunner(
            sshRepository = sshRepo,
            fileSaver = FileSaver(DirectoryDownloadsBackend(downloadsDir), testDispatchers),
            serverHashClient = ServerExportHashClient(sshRepo),
            dispatchers = testDispatchers
        )

        val outcome = runner.downloadSingleFile(
            task = baseTask(
                taskId = "dl-reset",
                root = root,
                remotePath = remotePath,
                rawName = "build.log",
                partFile = partFile,
                totalBytes = newPayload.size.toLong(),
                mtimeSec = 1_700_000_111L
            ),
            verifySha256 = true,
            savePerAgentSubfolder = true,
            onItemUpdated = {}
        )

        assertTrue(outcome is SingleDownloadOutcome.Saved)
        assertEquals(listOf(0L), sshRepo.recordedResumeOffsets)
        val savedFile = File(downloadsDir, "Download/roxterm/sloth/build.log")
        assertArrayEquals(newPayload, savedFile.readBytes())
    }

    @Test
    fun `marks verify_skipped when server sha256sum times out and rejects HASH_MISMATCH or symlinks`() = runTest {
        val root = "/home/ubuntu/roxterm-outbox/sloth"
        val bigPath = "$root/archive.zip"
        val apkPath = "$root/install.apk"
        val symlinkPath = "$root/escape_passwd"
        val payload = "DOWNLOAD_ARCHIVE_PAYLOAD".toByteArray()

        val sshRepo = FakeDownloadSshRepository(
            dirs = setOf(root),
            files = mutableMapOf(
                bigPath to FakeRemoteFile(payload, modifiedAtEpochSec = 100L),
                apkPath to FakeRemoteFile("APK_BYTES".toByteArray(), modifiedAtEpochSec = 100L)
            ),
            symlinks = setOf(symlinkPath),
            simulateSha256Timeout = true
        )
        val downloadsDir = tempDir.resolve("Downloads").toFile()
        val stagingDir = tempDir.resolve("staging").toFile().apply { mkdirs() }
        val runner = SingleDownloadRunner(
            sshRepository = sshRepo,
            fileSaver = FileSaver(DirectoryDownloadsBackend(downloadsDir), testDispatchers),
            serverHashClient = ServerExportHashClient(sshRepo),
            dispatchers = testDispatchers
        )

        // 1. Timeout sha256sum -> file tetap tersimpan dengan status VERIFY_SKIPPED
        val timeoutOutcome = runner.downloadSingleFile(
            task = baseTask(
                taskId = "dl-timeout",
                root = root,
                remotePath = bigPath,
                rawName = "archive.zip",
                partFile = File(stagingDir, "dl-timeout.part"),
                totalBytes = payload.size.toLong(),
                mtimeSec = 100L
            ),
            verifySha256 = true,
            savePerAgentSubfolder = true,
            onItemUpdated = {}
        )
        assertTrue(timeoutOutcome is SingleDownloadOutcome.Saved)
        val skippedItem = (timeoutOutcome as SingleDownloadOutcome.Saved).item
        assertEquals(DownloadVerificationStatus.VERIFY_SKIPPED, skippedItem.verificationStatus)
        assertTrue(File(downloadsDir, "Download/roxterm/sloth/archive.zip").isFile)

        // 2. HASH_MISMATCH -> part dihapus, tidak masuk ke Downloads
        sshRepo.simulateSha256Timeout = false
        sshRepo.forcedSha256Override = "f".repeat(64)
        val mismatchPart = File(stagingDir, "dl-mismatch.part")
        val mismatchOutcome = runner.downloadSingleFile(
            task = baseTask(
                taskId = "dl-mismatch",
                root = root,
                remotePath = apkPath,
                rawName = "install.apk",
                partFile = mismatchPart,
                totalBytes = 9L,
                mtimeSec = 100L,
                isRisky = true
            ),
            verifySha256 = true,
            savePerAgentSubfolder = true,
            onItemUpdated = {}
        )
        assertTrue(mismatchOutcome is SingleDownloadOutcome.Failed)
        val mismatchFailed = mismatchOutcome as SingleDownloadOutcome.Failed
        assertFalse(mismatchFailed.isTransient)
        assertEquals(DownloadErrorCode.HASH_MISMATCH, mismatchFailed.item.errorCode)
        assertFalse(mismatchPart.exists())
        assertFalse(File(downloadsDir, "Download/roxterm/sloth/install.apk").exists())

        // 3. Symlink -> SYMLINK_BLOCKED, nol byte tersimpan
        val symOutcome = runner.downloadSingleFile(
            task = baseTask(
                taskId = "dl-sym",
                root = root,
                remotePath = symlinkPath,
                rawName = "escape_passwd",
                partFile = File(stagingDir, "dl-sym.part"),
                totalBytes = 100L,
                mtimeSec = 100L
            ),
            verifySha256 = true,
            savePerAgentSubfolder = true,
            onItemUpdated = {}
        )
        assertTrue(symOutcome is SingleDownloadOutcome.Failed)
        assertEquals(DownloadErrorCode.SYMLINK_BLOCKED, (symOutcome as SingleDownloadOutcome.Failed).item.errorCode)

        // 4. File berisiko sukses -> tombol Buka harus nonaktif (canOpenDirectly = false)
        sshRepo.forcedSha256Override = null
        val riskyOutcome = runner.downloadSingleFile(
            task = baseTask(
                taskId = "dl-apk-ok",
                root = root,
                remotePath = apkPath,
                rawName = "install.apk",
                partFile = File(stagingDir, "dl-apk-ok.part"),
                totalBytes = 9L,
                mtimeSec = 100L,
                isRisky = true
            ),
            verifySha256 = true,
            savePerAgentSubfolder = true,
            onItemUpdated = {}
        )
        assertTrue(riskyOutcome is SingleDownloadOutcome.Saved)
        assertFalse((riskyOutcome as SingleDownloadOutcome.Saved).item.canOpenDirectly)
    }

    @Test
    fun `parses GNU sha256sum output including backslash escaped newline filenames and builds safe command`() {
        val root = "/home/ubuntu/roxterm-outbox/sloth"
        val leaf = "hostile\u202E\nname.txt"
        val cmd = ServerExportHashClient.buildSha256Command(
            allowedRoot = root,
            remotePath = "$root/$leaf",
            timeoutSeconds = 45L
        )
        assertTrue(cmd.contains("nice -n 19"))
        assertTrue(cmd.contains("ionice -c 3"))
        assertTrue(cmd.contains("timeout 45s sha256sum --"))
        assertTrue(cmd.contains("realpath"))

        val fakeHex = "a1b2c3".repeat(10) + "dead"
        val parsed = ServerExportHashClient.parseSha256Output("ROX_EXPORT_SHA256=$fakeHex\n")
        assertEquals(ServerSha256Result.Computed(fakeHex), parsed)

        val timeoutParsed = ServerExportHashClient.parseSha256Output("ROX_EXPORT_SHA256_STATUS=TIMEOUT\n")
        assertEquals(ServerSha256Result.TimedOut, timeoutParsed)
    }

    private fun baseTask(
        taskId: String,
        root: String,
        remotePath: String,
        rawName: String,
        partFile: File,
        totalBytes: Long,
        mtimeSec: Long,
        isRisky: Boolean = false
    ): DownloadTaskItem {
        val clean = OutboxSanitizer.sanitizeLocalSaveFileName(rawName)
        return DownloadTaskItem(
            taskId = taskId,
            remotePath = remotePath,
            allowedRootPath = root,
            relativePath = rawName,
            agentSession = "sloth",
            originalRawName = rawName,
            sanitizedFileName = clean,
            localPartPath = partFile.absolutePath,
            mimeType = OutboxSanitizer.guessMimeTypeFromFileName(clean),
            category = if (isRisky) UploadFileCategory.RISKY else UploadFileCategory.DOCUMENT,
            totalBytes = totalBytes,
            remoteModifiedAtEpochSec = mtimeSec,
            isRisky = isRisky
        )
    }

    private class FakeRemoteFile(
        val bytes: ByteArray,
        val modifiedAtEpochSec: Long
    )

    private class FakeDownloadSshRepository(
        private val dirs: Set<String>,
        private val files: MutableMap<String, FakeRemoteFile>,
        private val symlinks: Set<String> = emptySet(),
        var simulateSha256Timeout: Boolean = false,
        var forcedSha256Override: String? = null
    ) : SshRepository {

        val recordedResumeOffsets = mutableListOf<Long>()

        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("ubuntu@test:22", 10L))

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun disconnect() = Unit

        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> {
            if (simulateSha256Timeout) {
                return SshResult.Success("ROX_EXPORT_SHA256_STATUS=TIMEOUT\n")
            }
            forcedSha256Override?.let { hex ->
                return SshResult.Success("ROX_EXPORT_SHA256=$hex\n")
            }
            val matchedEntry = files.entries.firstOrNull { (path, _) ->
                val leaf = path.substringAfterLast('/')
                command.contains(leaf)
            } ?: return SshResult.Failure.CommandRejected("ROX_ERR:NO_FILE")
            val digest = MessageDigest.getInstance("SHA-256").digest(matchedEntry.value.bytes)
            val hex = digest.joinToString("") { "%02x".format(it) }
            return SshResult.Success("ROX_EXPORT_SHA256=$hex\n")
        }

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> {
            return SshResult.Failure.CommandRejected("Not used in download unit test.")
        }

        override suspend fun openSftpChannel(): SshResult<SftpTransferChannel> {
            return SshResult.Success(object : SftpTransferChannel {
                override suspend fun statSizeOrNull(remotePath: String): SshResult<Long?> =
                    SshResult.Success(files[remotePath]?.bytes?.size?.toLong())

                override suspend fun uploadFileFromOffset(
                    localFile: File,
                    remotePartPath: String,
                    resumeOffset: Long,
                    onProgressBytes: (Long) -> Unit
                ): SshResult<Long> = SshResult.Failure.CommandRejected("Not used")

                override suspend fun writeSmallTextFile(
                    remotePath: String,
                    content: String,
                    permissionsMode: Int
                ): SshResult<Unit> = SshResult.Failure.CommandRejected("Not used")

                override suspend fun chmod(remotePath: String, permissionsMode: Int): SshResult<Unit> =
                    SshResult.Success(Unit)

                override suspend fun rename(oldPath: String, newPath: String): SshResult<Unit> =
                    SshResult.Success(Unit)

                override suspend fun removeIfExists(remotePath: String): SshResult<Unit> =
                    SshResult.Success(Unit)

                override suspend fun canonicalize(remotePath: String): SshResult<String> {
                    return if (remotePath in symlinks) {
                        SshResult.Success("/etc/passwd")
                    } else {
                        SshResult.Success(remotePath.trimEnd('/').ifEmpty { "/" })
                    }
                }

                override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
                    val norm = remotePath.trimEnd('/').ifEmpty { "/" }
                    if (norm in symlinks) {
                        return SshResult.Success(
                            RemoteStatInfo(RemoteFileType.SYMLINK, 12L, 100L)
                        )
                    }
                    if (norm in dirs) {
                        return SshResult.Success(
                            RemoteStatInfo(RemoteFileType.DIRECTORY, 4096L, 100L)
                        )
                    }
                    val f = files[norm]
                        ?: return SshResult.Success(null)
                    return SshResult.Success(
                        RemoteStatInfo(RemoteFileType.REGULAR, f.bytes.size.toLong(), f.modifiedAtEpochSec)
                    )
                }

                override suspend fun downloadFileFromOffset(
                    remotePath: String,
                    localPartFile: File,
                    resumeOffset: Long,
                    onProgressBytes: (Long) -> Unit
                ): SshResult<Long> {
                    recordedResumeOffsets.add(resumeOffset)
                    val remote = files[remotePath]
                        ?: return SshResult.Failure.CommandRejected("Berkas tidak ditemukan di server.")
                    localPartFile.parentFile?.mkdirs()
                    RandomAccessFile(localPartFile, "rw").use { raf ->
                        raf.setLength(resumeOffset)
                        raf.seek(resumeOffset)
                        val slice = remote.bytes.copyOfRange(
                            resumeOffset.toInt().coerceAtLeast(0),
                            remote.bytes.size
                        )
                        raf.write(slice)
                    }
                    val end = remote.bytes.size.toLong()
                    onProgressBytes(end)
                    return SshResult.Success(end)
                }

                override fun close() = Unit
            })
        }
    }
}
