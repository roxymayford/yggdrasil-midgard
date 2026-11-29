package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.OutboxEntry
import com.roxymayford.roxterm.domain.model.OutboxEntryType
import com.roxymayford.roxterm.domain.model.OutboxPolicy
import com.roxymayford.roxterm.domain.model.OutboxRootKind
import com.roxymayford.roxterm.domain.model.OutboxSortOrder
import com.roxymayford.roxterm.domain.model.OutboxTypeFilter
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.repository.RemoteDirEntry
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.RemoteStatInfo
import com.roxymayford.roxterm.domain.repository.SftpBrowseChannel
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OutboxBrowserTest {

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `auto creates agent outbox, lists entries, blocks symlinks, and hides dotfiles by default`() = runTest {
        val nowSec = 1_795_000_000L
        val fs = FakeRemoteFilesystem(homeReal = "/home/ubuntu")
        fs.addDir("/home/ubuntu/roxterm-outbox", mtime = nowSec - 100L)
        fs.addDir("/home/ubuntu/roxterm-outbox/sloth", mtime = nowSec - 50L)
        fs.addFile("/home/ubuntu/roxterm-outbox/sloth/report.pdf", size = 10_240L, mtime = nowSec - 86_400L)
        fs.addFile("/home/ubuntu/roxterm-outbox/sloth/.env", size = 128L, mtime = nowSec - 10L)
        fs.addFile("/home/ubuntu/roxterm-outbox/sloth/id_ed25519", size = 400L, mtime = nowSec - 10L)
        fs.addSymlink("/home/ubuntu/roxterm-outbox/sloth/leak_etc", target = "/etc/passwd", mtime = nowSec - 10L)
        fs.addFile(
            "/home/ubuntu/roxterm-outbox/sloth/hostile\u202E\nname.txt",
            size = 42L,
            mtime = nowSec - 5L
        )

        val browser = OutboxBrowser(
            sshRepository = FakeBrowseSshRepository(fs),
            dispatchers = testDispatchers,
            clockSec = { nowSec }
        )

        val res = browser.listDirectoryPage(
            OutboxBrowseRequest(
                rootKind = OutboxRootKind.AGENT_OUTBOX,
                agentSession = "sloth",
                showHiddenFiles = false
            )
        )
        assertTrue(res is SshResult.Success)
        val page = (res as SshResult.Success).data
        assertEquals(2, page.entries.size)
        assertEquals(1, page.blockedSymlinkCount)
        assertEquals(2, page.hiddenFilteredCount)
        assertFalse(page.isReadOnly)

        val first = page.entries[0]
        assertTrue(first.hasHostileDisplayName)
        assertFalse(first.displayName.contains('\u202E'))
        assertFalse(first.displayName.contains('\n'))
        assertEquals(7, first.retentionDaysRemaining)

        val pdfEntry = page.entries[1]
        assertEquals("report.pdf", pdfEntry.displayName)
        assertEquals(6, pdfEntry.retentionDaysRemaining)

        // Mengaktifkan showHiddenFiles memunculkan .env & id_ed25519 dengan flag sensitif, tetapi symlink tetap diblokir.
        val showHiddenRes = browser.listDirectoryPage(
            OutboxBrowseRequest(
                rootKind = OutboxRootKind.AGENT_OUTBOX,
                agentSession = "sloth",
                showHiddenFiles = true
            )
        ) as SshResult.Success
        assertEquals(4, showHiddenRes.data.entries.size)
        assertEquals(1, showHiddenRes.data.blockedSymlinkCount)
        assertTrue(showHiddenRes.data.entries.any { it.rawName == ".env" && it.isSensitive })
        assertTrue(showHiddenRes.data.entries.any { it.rawName == "id_ed25519" && it.isSensitive })
    }

    @Test
    fun `rejects symlink directory escape and parent traversal paths`() = runTest {
        val fs = FakeRemoteFilesystem(homeReal = "/home/ubuntu")
        fs.addDir("/home/ubuntu/roxterm-outbox", mtime = 1_000L)
        fs.addSymlink("/home/ubuntu/roxterm-outbox/sloth", target = "/etc", mtime = 1_000L)

        val browser = OutboxBrowser(
            sshRepository = FakeBrowseSshRepository(fs),
            dispatchers = testDispatchers
        )

        val symlinkRootRes = browser.listDirectoryPage(
            OutboxBrowseRequest(rootKind = OutboxRootKind.AGENT_OUTBOX, agentSession = "sloth")
        )
        assertTrue(symlinkRootRes is SshResult.Failure.CommandRejected)

        fs.addDir("/home/ubuntu/roxterm-outbox/greed", mtime = 1_000L)
        val traversalRes = browser.listDirectoryPage(
            OutboxBrowseRequest(
                rootKind = OutboxRootKind.AGENT_OUTBOX,
                agentSession = "greed",
                currentPath = "/home/ubuntu/roxterm-outbox/greed/../sloth"
            )
        )
        assertTrue(traversalRes is SshResult.Failure.CommandRejected)
    }

    @Test
    fun `paginates 5200 entries into 500-item pages and filters heavy dirs in allowlist`() = runTest {
        val nowSec = 1_795_000_000L
        val fs = FakeRemoteFilesystem(homeReal = "/home/ubuntu")
        fs.addDir("/home/ubuntu/RoxTerm", mtime = nowSec)
        fs.addDir("/home/ubuntu/RoxTerm/.git", mtime = nowSec)
        fs.addDir("/home/ubuntu/RoxTerm/node_modules", mtime = nowSec)
        for (i in 0 until 5_200) {
            fs.addFile(
                path = "/home/ubuntu/RoxTerm/item_${i.toString().padStart(4, '0')}.txt",
                size = i.toLong() + 1L,
                mtime = nowSec - i
            )
        }

        val browser = OutboxBrowser(
            sshRepository = FakeBrowseSshRepository(fs),
            dispatchers = testDispatchers,
            clockSec = { nowSec }
        )

        val page0 = (
            browser.listDirectoryPage(
                OutboxBrowseRequest(
                    rootKind = OutboxRootKind.ALLOWLIST_PROJECT,
                    allowlistRootPath = "~/RoxTerm",
                    sortOrder = OutboxSortOrder.NAME_ASC,
                    pageIndex = 0
                )
            ) as SshResult.Success
            ).data

        assertEquals(OutboxPolicy.PAGE_SIZE, page0.entries.size)
        assertEquals(5_200, page0.totalFilteredCount)
        assertEquals(11, page0.totalPages)
        assertTrue(page0.hasNextPage)
        assertFalse(page0.hasPreviousPage)
        assertEquals(2, page0.hiddenFilteredCount)
        assertTrue(page0.isReadOnly)
        assertNull(page0.entries.first().retentionDaysRemaining)

        val lastPage = (
            browser.listDirectoryPage(
                OutboxBrowseRequest(
                    rootKind = OutboxRootKind.ALLOWLIST_PROJECT,
                    allowlistRootPath = "~/RoxTerm",
                    sortOrder = OutboxSortOrder.NAME_ASC,
                    pageIndex = 10
                )
            ) as SshResult.Success
            ).data
        assertEquals(200, lastPage.entries.size)
        assertFalse(lastPage.hasNextPage)
        assertTrue(lastPage.hasPreviousPage)
    }

    @Test
    fun `merges all agent outboxes in ALL_OUTBOX and checks mtime before full readdir`() = runTest {
        val nowSec = 1_795_000_000L
        val fs = FakeRemoteFilesystem(homeReal = "/home/ubuntu")
        fs.addDir("/home/ubuntu/roxterm-outbox", mtime = 100L)
        fs.addDir("/home/ubuntu/roxterm-outbox/sloth", mtime = 200L)
        fs.addDir("/home/ubuntu/roxterm-outbox/greed", mtime = 300L)
        fs.addFile("/home/ubuntu/roxterm-outbox/sloth/a.png", size = 500L, mtime = 200L)
        fs.addFile("/home/ubuntu/roxterm-outbox/greed/b.log", size = 900L, mtime = 300L)

        val browser = OutboxBrowser(
            sshRepository = FakeBrowseSshRepository(fs),
            dispatchers = testDispatchers,
            clockSec = { nowSec }
        )

        val allReq = OutboxBrowseRequest(
            rootKind = OutboxRootKind.ALL_OUTBOX,
            typeFilter = OutboxTypeFilter.ALL
        )
        val first = (browser.listDirectoryPage(allReq) as SshResult.Success).data
        assertEquals(2, first.entries.size)
        assertTrue(first.entries.any { it.agentSession == "sloth" && it.displayName == "a.png" })
        assertTrue(first.entries.any { it.agentSession == "greed" && it.displayName == "b.log" })

        val unchanged = (browser.checkDirectoryChanged(allReq, first.currentDirMtimeSec) as SshResult.Success).data
        assertFalse(unchanged)

        fs.addFile("/home/ubuntu/roxterm-outbox/greed/c.txt", size = 100L, mtime = 400L)
        fs.updateDirMtime("/home/ubuntu/roxterm-outbox/greed", 400L)
        val changed = (browser.checkDirectoryChanged(allReq, first.currentDirMtimeSec) as SshResult.Success).data
        assertTrue(changed)
    }

    @Test
    fun `deletes valid outbox regular file safely and blocks read-only, folder, symlink, and escape targets`() = runTest {
        val nowSec = 1_795_000_000L
        val fs = FakeRemoteFilesystem(homeReal = "/home/ubuntu")
        fs.addDir("/home/ubuntu/roxterm-outbox", mtime = nowSec)
        fs.addDir("/home/ubuntu/roxterm-outbox/sloth", mtime = nowSec)
        fs.addFile("/home/ubuntu/roxterm-outbox/sloth/keep_or_del.txt", size = 256L, mtime = nowSec)
        fs.addSymlink("/home/ubuntu/roxterm-outbox/sloth/link_out", target = "/etc/passwd", mtime = nowSec)
        fs.addDir("/home/ubuntu/projects", mtime = nowSec)
        fs.addFile("/home/ubuntu/projects/main.kt", size = 128L, mtime = nowSec)

        val browser = OutboxBrowser(
            sshRepository = FakeBrowseSshRepository(fs),
            dispatchers = testDispatchers,
            clockSec = { nowSec }
        )

        val roEntry = OutboxEntry(
            id = "ro_1",
            rawName = "main.kt",
            displayName = "main.kt",
            remotePath = "/home/ubuntu/projects/main.kt",
            relativePath = "main.kt",
            agentSession = null,
            entryType = OutboxEntryType.FILE,
            category = UploadFileCategory.DOCUMENT,
            typeFilter = OutboxTypeFilter.TEXT_CODE,
            sizeBytes = 128L,
            modifiedAtEpochSec = nowSec,
            isReadOnly = true
        )
        assertTrue(browser.deleteOutboxFile(roEntry) is SshResult.Failure.CommandRejected)
        assertNotNullStat(fs.lstat("/home/ubuntu/projects/main.kt"))

        val folderEntry = OutboxEntry(
            id = "dir_1",
            rawName = "sloth",
            displayName = "sloth",
            remotePath = "/home/ubuntu/roxterm-outbox/sloth",
            relativePath = "sloth",
            agentSession = "sloth",
            entryType = OutboxEntryType.DIRECTORY,
            category = UploadFileCategory.OTHER,
            typeFilter = OutboxTypeFilter.ALL,
            sizeBytes = 4096L,
            modifiedAtEpochSec = nowSec
        )
        assertTrue(browser.deleteOutboxFile(folderEntry) is SshResult.Failure.CommandRejected)

        val sneakyOutside = OutboxEntry(
            id = "sneaky_1",
            rawName = "authorized_keys",
            displayName = "authorized_keys",
            remotePath = "/home/ubuntu/.ssh/authorized_keys",
            relativePath = "authorized_keys",
            agentSession = null,
            entryType = OutboxEntryType.FILE,
            category = UploadFileCategory.OTHER,
            typeFilter = OutboxTypeFilter.OTHER,
            sizeBytes = 64L,
            modifiedAtEpochSec = nowSec,
            isReadOnly = false
        )
        assertTrue(browser.deleteOutboxFile(sneakyOutside) is SshResult.Failure.CommandRejected)

        val forgedSymlink = sneakyOutside.copy(
            id = "sym_1",
            rawName = "link_out",
            displayName = "link_out",
            remotePath = "/home/ubuntu/roxterm-outbox/sloth/link_out",
            relativePath = "link_out"
        )
        assertTrue(browser.deleteOutboxFile(forgedSymlink) is SshResult.Failure.CommandRejected)

        val validFile = OutboxEntry(
            id = "ok_1",
            rawName = "keep_or_del.txt",
            displayName = "keep_or_del.txt",
            remotePath = "/home/ubuntu/roxterm-outbox/sloth/keep_or_del.txt",
            relativePath = "keep_or_del.txt",
            agentSession = "sloth",
            entryType = OutboxEntryType.FILE,
            category = UploadFileCategory.DOCUMENT,
            typeFilter = OutboxTypeFilter.TEXT_CODE,
            sizeBytes = 256L,
            modifiedAtEpochSec = nowSec
        )
        val delRes = browser.deleteOutboxFile(validFile)
        assertTrue(delRes is SshResult.Success)
        assertNull(fs.lstat("/home/ubuntu/roxterm-outbox/sloth/keep_or_del.txt"))
    }

    @Test
    fun `deletes outbox folder recursively via SFTP without following symlinks and blocks read-only or root`() = runTest {
        val nowSec = 1_795_000_000L
        val fs = FakeRemoteFilesystem(homeReal = "/home/ubuntu")
        fs.addDir("/home/ubuntu/roxterm-outbox", mtime = nowSec)
        fs.addDir("/home/ubuntu/roxterm-outbox/sloth", mtime = nowSec)
        fs.addDir("/home/ubuntu/roxterm-outbox/sloth/reports", mtime = nowSec)
        fs.addDir("/home/ubuntu/roxterm-outbox/sloth/reports/nested", mtime = nowSec)
        fs.addFile("/home/ubuntu/roxterm-outbox/sloth/reports/a.txt", size = 64L, mtime = nowSec)
        fs.addFile("/home/ubuntu/roxterm-outbox/sloth/reports/nested/b.txt", size = 128L, mtime = nowSec)
        fs.addSymlink("/home/ubuntu/roxterm-outbox/sloth/reports/link_outside", target = "/etc/passwd", mtime = nowSec)
        fs.addFile("/etc/passwd", size = 500L, mtime = nowSec)
        fs.addDir("/home/ubuntu/projects", mtime = nowSec)

        val browser = OutboxBrowser(
            sshRepository = FakeBrowseSshRepository(fs),
            dispatchers = testDispatchers,
            clockSec = { nowSec }
        )

        val roFolder = OutboxEntry(
            id = "ro_dir",
            rawName = "projects",
            displayName = "projects",
            remotePath = "/home/ubuntu/projects",
            relativePath = "projects",
            agentSession = null,
            entryType = OutboxEntryType.DIRECTORY,
            category = UploadFileCategory.OTHER,
            typeFilter = OutboxTypeFilter.ALL,
            sizeBytes = 4096L,
            modifiedAtEpochSec = nowSec,
            isReadOnly = true
        )
        assertTrue(browser.deleteOutboxEntry(roFolder) is SshResult.Failure.CommandRejected)
        assertNotNullStat(fs.lstat("/home/ubuntu/projects"))

        val outboxRootEntry = roFolder.copy(
            id = "outbox_root",
            rawName = "roxterm-outbox",
            displayName = "roxterm-outbox",
            remotePath = "/home/ubuntu/roxterm-outbox",
            relativePath = "",
            isReadOnly = false
        )
        assertTrue(browser.deleteOutboxEntry(outboxRootEntry) is SshResult.Failure.CommandRejected)

        val reportsFolder = OutboxEntry(
            id = "dir_reports",
            rawName = "reports",
            displayName = "reports",
            remotePath = "/home/ubuntu/roxterm-outbox/sloth/reports",
            relativePath = "reports",
            agentSession = "sloth",
            entryType = OutboxEntryType.DIRECTORY,
            category = UploadFileCategory.OTHER,
            typeFilter = OutboxTypeFilter.ALL,
            sizeBytes = 4096L,
            modifiedAtEpochSec = nowSec,
            isReadOnly = false
        )
        val res = browser.deleteOutboxEntry(reportsFolder)
        assertTrue(res is SshResult.Success)
        assertNull(fs.lstat("/home/ubuntu/roxterm-outbox/sloth/reports"))
        assertNull(fs.lstat("/home/ubuntu/roxterm-outbox/sloth/reports/nested"))
        assertNull(fs.lstat("/home/ubuntu/roxterm-outbox/sloth/reports/nested/b.txt"))
        assertNotNullStat(fs.lstat("/etc/passwd"))
        assertNotNullStat(fs.lstat("/home/ubuntu/roxterm-outbox/sloth"))
    }

    private fun assertNotNullStat(stat: RemoteStatInfo?) {
        assertTrue(stat != null)
    }

    private class FakeRemoteFilesystem(val homeReal: String) {
        private data class Node(
            val type: RemoteFileType,
            val size: Long,
            val mtime: Long,
            val symlinkTarget: String? = null
        )

        private val nodes = linkedMapOf<String, Node>()

        init {
            nodes[homeReal] = Node(RemoteFileType.DIRECTORY, 4096L, 1L)
        }

        fun addDir(path: String, mtime: Long) {
            nodes[path] = Node(RemoteFileType.DIRECTORY, 4096L, mtime)
        }

        fun updateDirMtime(path: String, mtime: Long) {
            val prev = nodes[path] ?: return
            nodes[path] = prev.copy(mtime = mtime)
        }

        fun addFile(path: String, size: Long, mtime: Long) {
            nodes[path] = Node(RemoteFileType.REGULAR, size, mtime)
        }

        fun addSymlink(path: String, target: String, mtime: Long) {
            nodes[path] = Node(RemoteFileType.SYMLINK, 0L, mtime, symlinkTarget = target)
        }

        fun canonicalize(path: String): String {
            if (path == ".") return homeReal
            val existing = nodes[path]
            if (existing?.type == RemoteFileType.SYMLINK && existing.symlinkTarget != null) {
                return existing.symlinkTarget
            }
            return path
        }

        fun lstat(path: String): RemoteStatInfo? {
            val n = nodes[path] ?: return null
            return RemoteStatInfo(type = n.type, sizeBytes = n.size, modifiedAtEpochSec = n.mtime)
        }

        fun mkdir(path: String) {
            nodes[path] = Node(RemoteFileType.DIRECTORY, 4096L, 1_000L)
        }

        fun rm(path: String) {
            nodes.remove(path)
        }

        fun ls(dirPath: String): List<RemoteDirEntry> {
            val prefix = "$dirPath/"
            val result = mutableListOf<RemoteDirEntry>()
            for ((path, node) in nodes) {
                if (path.startsWith(prefix)) {
                    val rest = path.removePrefix(prefix)
                    if (!rest.contains('/')) {
                        result.add(
                            RemoteDirEntry(
                                name = rest,
                                path = path,
                                type = node.type,
                                sizeBytes = node.size,
                                modifiedAtEpochSec = node.mtime
                            )
                        )
                    }
                }
            }
            return result
        }
    }

    private class FakeBrowseSshRepository(
        private val fs: FakeRemoteFilesystem
    ) : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("ubuntu@host:22", 12L))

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
            return SshResult.Success(object : SftpBrowseChannel {
                override suspend fun canonicalize(remotePath: String): SshResult<String> {
                    return SshResult.Success(fs.canonicalize(remotePath))
                }

                override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
                    return SshResult.Success(fs.lstat(remotePath))
                }

                override suspend fun mkdirWithPermissions(
                    remotePath: String,
                    permissionsMode: Int
                ): SshResult<Unit> {
                    fs.mkdir(remotePath)
                    return SshResult.Success(Unit)
                }

                override suspend fun listDirectory(remotePath: String): SshResult<List<RemoteDirEntry>> {
                    return SshResult.Success(fs.ls(remotePath))
                }

                override fun close() = Unit
            })
        }

        override suspend fun openSftpChannel(): SshResult<SftpTransferChannel> {
            return SshResult.Success(object : SftpTransferChannel {
                override suspend fun statSizeOrNull(remotePath: String): SshResult<Long?> =
                    SshResult.Success(fs.lstat(remotePath)?.sizeBytes)

                override suspend fun uploadFileFromOffset(
                    localFile: File,
                    remotePartPath: String,
                    resumeOffset: Long,
                    onProgressBytes: (Long) -> Unit
                ): SshResult<Long> = SshResult.Success(0L)

                override suspend fun writeSmallTextFile(
                    remotePath: String,
                    content: String,
                    permissionsMode: Int
                ): SshResult<Unit> = SshResult.Success(Unit)

                override suspend fun chmod(remotePath: String, permissionsMode: Int): SshResult<Unit> =
                    SshResult.Success(Unit)

                override suspend fun rename(oldPath: String, newPath: String): SshResult<Unit> =
                    SshResult.Success(Unit)

                override suspend fun removeIfExists(remotePath: String): SshResult<Unit> {
                    fs.rm(remotePath)
                    return SshResult.Success(Unit)
                }

                override suspend fun removeDirectoryIfExists(remotePath: String): SshResult<Unit> {
                    if (fs.ls(remotePath).isNotEmpty()) {
                        return SshResult.Failure.CommandRejected("Direktori tidak kosong: $remotePath")
                    }
                    fs.rm(remotePath)
                    return SshResult.Success(Unit)
                }

                override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> =
                    SshResult.Success(fs.lstat(remotePath))

                override fun close() = Unit
            })
        }
    }
}
