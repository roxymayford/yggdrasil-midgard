package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.RemoteDirEntry
import com.roxymayford.roxterm.domain.repository.RemoteFileType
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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HomeDirectoryBrowserTest {

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `lists home directory entries, hides dotfiles, blocks symlinks, and blocks ssh or outside paths`() = runTest {
        val nowSec = 1_795_000_000L
        val fs = FakeHomeRemoteFs(homeReal = "/home/ubuntu")
        fs.addDir("/home/ubuntu/projects", mtime = nowSec)
        fs.addDir("/home/ubuntu/.ssh", mtime = nowSec)
        fs.addFile("/home/ubuntu/notes.md", size = 512L, mtime = nowSec)
        fs.addFile("/home/ubuntu/.bashrc", size = 200L, mtime = nowSec)
        fs.addSymlink("/home/ubuntu/etc_link", target = "/etc", mtime = nowSec)

        val browser = HomeDirectoryBrowser(
            sshRepository = FakeHomeSshRepository(fs),
            dispatchers = testDispatchers
        )

        val homePageRes = browser.listHomeDirectoryPage(HomeBrowseRequest())
        assertTrue(homePageRes is SshResult.Success)
        val homePage = (homePageRes as SshResult.Success).data
        assertEquals("/home/ubuntu", homePage.homeRealPath)
        assertEquals("/home/ubuntu", homePage.currentPath)
        assertEquals(2, homePage.entries.size)
        assertEquals("projects", homePage.entries[0].displayName)
        assertTrue(homePage.entries[0].isDirectory)
        assertEquals("notes.md", homePage.entries[1].displayName)
        assertEquals(1, homePage.blockedSymlinkCount)
        assertEquals(2, homePage.hiddenFilteredCount)

        // Dengan showHiddenFiles = true, .ssh tampil di daftar tetapi tidak boleh dibuka.
        val showHiddenRes = browser.listHomeDirectoryPage(HomeBrowseRequest(showHiddenFiles = true))
        assertTrue(showHiddenRes is SshResult.Success)
        assertTrue((showHiddenRes as SshResult.Success).data.entries.any { it.rawName == ".ssh" })

        assertTrue(
            browser.listHomeDirectoryPage(HomeBrowseRequest(currentPath = "/home/ubuntu/.ssh"))
                is SshResult.Failure.CommandRejected
        )
        assertTrue(
            browser.listHomeDirectoryPage(HomeBrowseRequest(currentPath = "/etc"))
                is SshResult.Failure.CommandRejected
        )
        assertTrue(
            browser.listHomeDirectoryPage(HomeBrowseRequest(currentPath = "/home/ubuntu/etc_link"))
                is SshResult.Failure.CommandRejected
        )
        assertTrue(
            browser.listHomeDirectoryPage(HomeBrowseRequest(currentPath = "/home/ubuntu/../etc"))
                is SshResult.Failure.CommandRejected
        )
    }

    @Test
    fun `creates folders safely inside home and rejects duplicates, traversal, and ssh creation`() = runTest {
        val nowSec = 1_795_000_000L
        val fs = FakeHomeRemoteFs(homeReal = "/home/ubuntu")
        fs.addDir("/home/ubuntu/projects", mtime = nowSec)
        fs.addFile("/home/ubuntu/existing.txt", size = 32L, mtime = nowSec)

        val browser = HomeDirectoryBrowser(
            sshRepository = FakeHomeSshRepository(fs),
            dispatchers = testDispatchers
        )

        val createdRootRes = browser.createDirectory(parentPath = "~", rawFolderName = "new-workspace")
        assertTrue(createdRootRes is SshResult.Success)
        val createdRoot = (createdRootRes as SshResult.Success).data
        assertEquals("/home/ubuntu/new-workspace", createdRoot.createdPath)
        assertEquals(SftpTransferChannel.PUBLIC_DIR_PERMISSIONS, fs.createdPermissions["/home/ubuntu/new-workspace"])

        val createdNestedRes = browser.createDirectory(
            parentPath = "/home/ubuntu/projects",
            rawFolderName = "api-service"
        )
        assertTrue(createdNestedRes is SshResult.Success)
        assertEquals("/home/ubuntu/projects/api-service", (createdNestedRes as SshResult.Success).data.createdPath)

        // Duplikat folder atau nama file existing ditolak dengan pesan ramah.
        assertTrue(
            browser.createDirectory(parentPath = "/home/ubuntu", rawFolderName = "projects")
                is SshResult.Failure.CommandRejected
        )
        assertTrue(
            browser.createDirectory(parentPath = "/home/ubuntu", rawFolderName = "existing.txt")
                is SshResult.Failure.CommandRejected
        )

        // Pembuatan .ssh atau traversal di luar $HOME ditolak.
        assertTrue(
            browser.createDirectory(parentPath = "/home/ubuntu", rawFolderName = ".ssh")
                is SshResult.Failure.CommandRejected
        )
        assertTrue(
            browser.createDirectory(parentPath = "/home/ubuntu", rawFolderName = "../escape")
                is SshResult.Failure.CommandRejected
        )
        assertTrue(
            browser.createDirectory(parentPath = "/home/ubuntu", rawFolderName = "sub/nested")
                is SshResult.Failure.CommandRejected
        )
        assertTrue(
            browser.createDirectory(parentPath = "/etc", rawFolderName = "evil")
                is SshResult.Failure.CommandRejected
        )
        assertFalse(fs.exists("/etc/evil"))
    }

    private class FakeHomeRemoteFs(val homeReal: String) {
        private data class Node(
            val type: RemoteFileType,
            val size: Long,
            val mtime: Long,
            val symlinkTarget: String? = null
        )

        private val nodes = linkedMapOf<String, Node>()
        val createdPermissions = linkedMapOf<String, Int>()

        init {
            nodes[homeReal] = Node(RemoteFileType.DIRECTORY, 4096L, 1_000L)
        }

        fun addDir(path: String, mtime: Long) {
            nodes[path] = Node(RemoteFileType.DIRECTORY, 4096L, mtime)
        }

        fun addFile(path: String, size: Long, mtime: Long) {
            nodes[path] = Node(RemoteFileType.REGULAR, size, mtime)
        }

        fun addSymlink(path: String, target: String, mtime: Long) {
            nodes[path] = Node(RemoteFileType.SYMLINK, 0L, mtime, symlinkTarget = target)
        }

        fun exists(path: String): Boolean = nodes.containsKey(path)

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

        fun mkdir(path: String, permissionsMode: Int) {
            nodes[path] = Node(RemoteFileType.DIRECTORY, 4096L, 2_000L)
            createdPermissions[path] = permissionsMode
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

    private class FakeHomeSshRepository(
        private val fs: FakeHomeRemoteFs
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
                override suspend fun canonicalize(remotePath: String): SshResult<String> =
                    SshResult.Success(fs.canonicalize(remotePath))

                override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> =
                    SshResult.Success(fs.lstat(remotePath))

                override suspend fun mkdirWithPermissions(
                    remotePath: String,
                    permissionsMode: Int
                ): SshResult<Unit> {
                    fs.mkdir(remotePath, permissionsMode)
                    return SshResult.Success(Unit)
                }

                override suspend fun listDirectory(remotePath: String): SshResult<List<RemoteDirEntry>> =
                    SshResult.Success(fs.ls(remotePath))

                override fun close() = Unit
            })
        }
    }
}
