package com.roxymayford.roxterm.ui.home

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.export.HomeDirectoryBrowser
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.CreatedHomeDirectory
import com.roxymayford.roxterm.domain.model.SshProfile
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HomeDirectoryViewModelTest {

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `opens home directory, navigates subfolder, creates folder, and triggers create agent here`() = runTest {
        val repo = FakeHomeViewModelSshRepo()
        val browser = HomeDirectoryBrowser(repo, testDispatchers)
        val vm = HomeDirectoryViewModel(browser, repo, testDispatchers)

        val createdEvents = mutableListOf<CreatedHomeDirectory>()
        val createdJob = backgroundScope.launch(testDispatchers.main) {
            vm.createdDirectoryEvents.collect { createdEvents.add(it) }
        }
        val openSessionPaths = mutableListOf<String>()
        val sessionJob = backgroundScope.launch(testDispatchers.main) {
            vm.openCreateSessionAtPathEvents.collect { openSessionPaths.add(it) }
        }

        vm.openDialog()
        val initial = vm.uiState.value
        assertTrue(initial.isDialogOpen)
        assertEquals("/home/ubuntu", initial.listingPage?.currentPath)
        assertEquals(2, initial.listingPage?.entries?.size)

        // Ketuk folder 'projects' -> masuk ke subdirektori
        val projectsEntry = initial.listingPage?.entries?.first { it.isDirectory }
        assertNotNull(projectsEntry)
        vm.onEntryClicked(requireNotNull(projectsEntry))
        assertEquals("/home/ubuntu/projects", vm.uiState.value.currentPath)
        assertEquals("/home/ubuntu/projects", vm.uiState.value.listingPage?.currentPath)

        // Buat folder baru 'alpha-app' di dalam /home/ubuntu/projects
        vm.openCreateFolderModal()
        assertTrue(vm.uiState.value.showCreateFolderModal)

        vm.onCreateFolderDraftChanged("bad/slash")
        vm.confirmCreateFolder()
        assertNotNull(vm.uiState.value.createFolderError)
        assertTrue(vm.uiState.value.showCreateFolderModal)

        vm.onCreateFolderDraftChanged("alpha-app")
        vm.confirmCreateFolder()
        assertFalse(vm.uiState.value.showCreateFolderModal)
        assertTrue(vm.uiState.value.statusBanner?.contains("alpha-app") == true)
        assertTrue(vm.uiState.value.listingPage?.entries?.any { it.rawName == "alpha-app" && it.isDirectory } == true)
        assertEquals(1, createdEvents.size)
        assertEquals("/home/ubuntu/projects/alpha-app", createdEvents.single().createdPath)

        // Ketuk file biasa -> hanya membuka info read-only (tanpa hapus)
        val newFolder = vm.uiState.value.listingPage?.entries?.first { it.rawName == "alpha-app" }
        assertNotNull(newFolder)
        vm.onEntryClicked(requireNotNull(newFolder))
        assertEquals("/home/ubuntu/projects/alpha-app", vm.uiState.value.listingPage?.currentPath)

        // Ketuk "+ Agen di Sini" -> menutup dialog & mengirim path ke pembuka + Agen Baru
        vm.requestCreateAgentInCurrentDirectory()
        assertFalse(vm.uiState.value.isDialogOpen)
        assertEquals(listOf("/home/ubuntu/projects/alpha-app"), openSessionPaths)

        createdJob.cancel()
        sessionJob.cancel()
    }

    @Test
    fun `navigating up stops at home root and file tap opens read-only info`() = runTest {
        val repo = FakeHomeViewModelSshRepo()
        val browser = HomeDirectoryBrowser(repo, testDispatchers)
        val vm = HomeDirectoryViewModel(browser, repo, testDispatchers)

        vm.openDialog()
        val projects = vm.uiState.value.listingPage?.entries?.first { it.isDirectory }!!
        vm.onEntryClicked(projects)
        assertEquals("/home/ubuntu/projects", vm.uiState.value.listingPage?.currentPath)

        vm.navigateUpDirectory()
        assertNull(vm.uiState.value.currentPath)
        assertEquals("/home/ubuntu", vm.uiState.value.listingPage?.currentPath)

        // Tidak bisa naik lebih tinggi dari $HOME
        vm.navigateUpDirectory()
        assertEquals("/home/ubuntu", vm.uiState.value.listingPage?.currentPath)

        // Ketuk file biasa -> membuka selectedFileInfo
        val readme = vm.uiState.value.listingPage?.entries?.first { it.isRegularFile }!!
        vm.onEntryClicked(readme)
        assertEquals("/home/ubuntu/README.md", vm.uiState.value.selectedFileInfo?.remotePath)
        vm.dismissFileInfo()
        assertNull(vm.uiState.value.selectedFileInfo)
    }

    private class FakeHomeViewModelSshRepo : SshRepository {
        private val dirs = linkedSetOf("/home/ubuntu", "/home/ubuntu/projects")
        private val files = linkedMapOf("/home/ubuntu/README.md" to 128L)

        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("ubuntu@host:22", 10L))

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
                    SshResult.Success(if (remotePath == ".") "/home/ubuntu" else remotePath)

                override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
                    val info = when {
                        remotePath in dirs -> RemoteStatInfo(RemoteFileType.DIRECTORY, 4096L, 1_000L)
                        files.containsKey(remotePath) -> RemoteStatInfo(
                            RemoteFileType.REGULAR,
                            files.getValue(remotePath),
                            1_000L
                        )
                        else -> null
                    }
                    return SshResult.Success(info)
                }

                override suspend fun mkdirWithPermissions(
                    remotePath: String,
                    permissionsMode: Int
                ): SshResult<Unit> {
                    dirs.add(remotePath)
                    return SshResult.Success(Unit)
                }

                override suspend fun listDirectory(remotePath: String): SshResult<List<RemoteDirEntry>> {
                    val prefix = "$remotePath/"
                    val entries = mutableListOf<RemoteDirEntry>()
                    for (d in dirs) {
                        if (d.startsWith(prefix)) {
                            val rest = d.removePrefix(prefix)
                            if (!rest.contains('/')) {
                                entries.add(RemoteDirEntry(rest, d, RemoteFileType.DIRECTORY, 4096L, 1_000L))
                            }
                        }
                    }
                    for ((f, sz) in files) {
                        if (f.startsWith(prefix)) {
                            val rest = f.removePrefix(prefix)
                            if (!rest.contains('/')) {
                                entries.add(RemoteDirEntry(rest, f, RemoteFileType.REGULAR, sz, 1_000L))
                            }
                        }
                    }
                    return SshResult.Success(entries)
                }

                override fun close() = Unit
            })
        }
    }
}
