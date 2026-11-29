package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxSanitizer
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.model.OutboxEntry
import com.roxymayford.roxterm.domain.model.OutboxEntryType
import com.roxymayford.roxterm.domain.model.OutboxTypeFilter
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.repository.RemoteDirEntry
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.RemoteStatInfo
import com.roxymayford.roxterm.domain.repository.SftpBrowseChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class RecursiveFolderQueueTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    private val rootPath = "/home/ubuntu/roxterm-outbox/sloth"

    @Test
    fun `expands nested folders into per-file Download paths, skips symlinks and hidden dirs`() = runTest {
        val fakeRepo = FakeTreeSshRepository(rootPath)
        fakeRepo.dirs += setOf(
            "$rootPath/bundle",
            "$rootPath/bundle/nested",
            "$rootPath/bundle/node_modules",
            "$rootPath/bundle/.git"
        )
        fakeRepo.dirChildren[rootPath] = listOf(
            RemoteDirEntry("bundle", "$rootPath/bundle", RemoteFileType.DIRECTORY, 4096L, 100L)
        )
        fakeRepo.dirChildren["$rootPath/bundle"] = listOf(
            RemoteDirEntry("nested", "$rootPath/bundle/nested", RemoteFileType.DIRECTORY, 4096L, 100L),
            RemoteDirEntry("node_modules", "$rootPath/bundle/node_modules", RemoteFileType.DIRECTORY, 4096L, 100L),
            RemoteDirEntry(".git", "$rootPath/bundle/.git", RemoteFileType.DIRECTORY, 4096L, 100L),
            RemoteDirEntry(".env", "$rootPath/bundle/.env", RemoteFileType.REGULAR, 20L, 100L),
            RemoteDirEntry("escape_sym", "$rootPath/bundle/escape_sym", RemoteFileType.SYMLINK, 0L, 100L),
            RemoteDirEntry("run.sh", "$rootPath/bundle/run.sh", RemoteFileType.REGULAR, 250L, 100L)
        )
        fakeRepo.dirChildren["$rootPath/bundle/nested"] = listOf(
            RemoteDirEntry("report.pdf", "$rootPath/bundle/nested/report.pdf", RemoteFileType.REGULAR, 1024L, 100L),
            RemoteDirEntry("huge.iso", "$rootPath/bundle/nested/huge.iso", RemoteFileType.REGULAR, DownloadQuotaPolicy.MAX_DOWNLOAD_FILE_BYTES + 10L, 100L)
        )
        fakeRepo.dirChildren["$rootPath/bundle/node_modules"] = listOf(
            RemoteDirEntry("ignored.js", "$rootPath/bundle/node_modules/ignored.js", RemoteFileType.REGULAR, 999L, 100L)
        )

        val collector = RecursiveFolderCollector(fakeRepo, testDispatchers)
        val dirEntry = OutboxEntry(
            id = "$rootPath/bundle",
            rawName = "bundle",
            displayName = "bundle",
            remotePath = "$rootPath/bundle",
            relativePath = "bundle",
            agentSession = "sloth",
            entryType = OutboxEntryType.DIRECTORY,
            category = UploadFileCategory.OTHER,
            typeFilter = OutboxTypeFilter.ALL,
            sizeBytes = 0L,
            modifiedAtEpochSec = 100L
        )

        val outcome = collector.expandSelection(
            selectedEntries = listOf(dirEntry),
            allowedRootPath = rootPath,
            showHiddenFiles = false
        )
        assertTrue(outcome is FolderExpansionOutcome.Ready)
        val ready = outcome as FolderExpansionOutcome.Ready
        assertEquals(2, ready.files.size)
        assertEquals(1274L, ready.totalBytes)
        assertEquals(1, ready.skippedSymlinks)
        assertEquals(listOf("huge.iso"), ready.skippedOversizedNames)
        assertTrue(ready.hasSensitiveOrRisky)

        // Verifikasi FileSaver menyimpan subdirektori nested ke Download/roxterm/sloth/bundle/nested/
        val downloadsRoot = tempDir.resolve("Downloads").toFile()
        val saver = FileSaver(DirectoryDownloadsBackend(downloadsRoot), testDispatchers)
        val pdfEntry = ready.files.first { it.rawName == "report.pdf" }
        val dummyPart = tempDir.resolve("tmp.part").toFile().apply { writeText("PDFDATA") }
        val saved = saver.saveDownloadedPart(
            partFile = dummyPart,
            rawFileName = pdfEntry.rawName,
            agentSession = pdfEntry.agentSession,
            relativePath = pdfEntry.relativePath,
            perAgentSubfolder = true
        )
        assertTrue(saved.isSuccess)
        val savedRes = saved.getOrThrow()
        assertEquals("Download/roxterm/sloth/bundle/nested/", OutboxSanitizer.formatDownloadsRelativePath("sloth", "bundle/nested", true))
        assertTrue(savedRes.savedRelativePath.endsWith("Download/roxterm/sloth/bundle/nested/"))
        assertTrue(File(downloadsRoot, "Download/roxterm/sloth/bundle/nested/report.pdf").isFile)
    }

    @Test
    fun `rejects recursive folder expansion when total files exceed configured safe limit`() = runTest {
        val fakeRepo = FakeTreeSshRepository(rootPath)
        fakeRepo.dirs += "$rootPath/bigdir"
        fakeRepo.dirChildren["$rootPath/bigdir"] = (1..12).map { idx ->
            RemoteDirEntry("f_$idx.txt", "$rootPath/bigdir/f_$idx.txt", RemoteFileType.REGULAR, 64L, 100L)
        }

        val collector = RecursiveFolderCollector(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            maxFilesPerBatch = 10
        )
        val folder = OutboxEntry(
            id = "$rootPath/bigdir",
            rawName = "bigdir",
            displayName = "bigdir",
            remotePath = "$rootPath/bigdir",
            relativePath = "bigdir",
            agentSession = "sloth",
            entryType = OutboxEntryType.DIRECTORY,
            category = UploadFileCategory.OTHER,
            typeFilter = OutboxTypeFilter.ALL,
            sizeBytes = 0L,
            modifiedAtEpochSec = 100L
        )
        val outcome = collector.expandSelection(
            selectedEntries = listOf(folder),
            allowedRootPath = rootPath,
            showHiddenFiles = false
        )
        assertTrue(outcome is FolderExpansionOutcome.TooManyFiles)
        assertEquals(10, (outcome as FolderExpansionOutcome.TooManyFiles).limit)
    }

    private class FakeTreeSshRepository(
        private val rootPath: String
    ) : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("u@host:22", 10L))

        val dirs = mutableSetOf("/home/ubuntu", "/home/ubuntu/roxterm-outbox", rootPath)
        val dirChildren = HashMap<String, List<RemoteDirEntry>>()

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

        override suspend fun openBrowseSftpChannel(): SshResult<SftpBrowseChannel> {
            return SshResult.Success(
                object : SftpBrowseChannel {
                    override suspend fun canonicalize(remotePath: String): SshResult<String> =
                        SshResult.Success(remotePath)

                    override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
                        return if (remotePath in dirs) {
                            SshResult.Success(RemoteStatInfo(RemoteFileType.DIRECTORY, 4096L, 100L))
                        } else {
                            SshResult.Success(null)
                        }
                    }

                    override suspend fun mkdirWithPermissions(remotePath: String, permissionsMode: Int) =
                        SshResult.Success(Unit)

                    override suspend fun listDirectory(remotePath: String): SshResult<List<RemoteDirEntry>> =
                        SshResult.Success(dirChildren[remotePath].orEmpty())

                    override fun close() = Unit
                }
            )
        }
    }
}
