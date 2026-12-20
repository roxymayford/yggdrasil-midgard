package com.roxymayford.roxterm.ui.export

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.export.OutboxBrowser
import com.roxymayford.roxterm.data.local.ExportPreferencesDataStore
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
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
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class OutboxViewModelTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `opens preferred agent tab, navigates subfolder, warns on risky file, and skips ls when mtime unchanged`() =
        runTest {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { tempDir.resolve("vm_export_prefs.preferences_pb").toFile() }
            )
            val prefsStore = ExportPreferencesDataStore(dataStore, testDispatchers)
            val sshRepo = FakeCountingBrowseRepo()
            val browser = OutboxBrowser(sshRepo, testDispatchers, clockSec = { 1_795_000_000L })
            val vm = OutboxViewModel(browser, prefsStore, sshRepo, testDispatchers)

            vm.openDialog(preferredAgent = "sloth", availableAgents = listOf("sloth", "greed"))
            val state1 = vm.uiState.value
            assertTrue(state1.isDialogOpen)
            assertEquals(OutboxSourceTab.AgentOutbox("sloth"), state1.selectedTab)
            assertEquals(1, sshRepo.lsCalls)
            assertEquals(2, state1.listingPage?.entries?.size)

            // Polling 30s ketika mtime sama tidak memanggil ls() ulang
            vm.checkAndRefreshIfModified()
            assertEquals(1, sshRepo.lsCalls)

            // Polling 30s ketika mtime berubah langsung me-refresh ls()
            sshRepo.slothMtime += 10L
            vm.checkAndRefreshIfModified()
            assertEquals(2, sshRepo.lsCalls)

            // Ketuk folder 'reports' -> masuk ke subdirektori
            val reportsDir = vm.uiState.value.listingPage?.entries?.first { it.isDirectory }
            assertNotNull(reportsDir)
            vm.onEntryClicked(requireNotNull(reportsDir))
            assertEquals("/home/ubuntu/roxterm-outbox/sloth/reports", vm.uiState.value.currentPath)
            assertEquals(1, vm.uiState.value.listingPage?.entries?.size)

            // Ketuk file berisiko (.sh) -> memicu dialog konfirmasi sensitif/berisiko terlebih dahulu
            val riskySh = vm.uiState.value.listingPage?.entries?.first()
            assertNotNull(riskySh)
            vm.onEntryClicked(requireNotNull(riskySh))
            assertNotNull(vm.uiState.value.sensitiveConfirmEntry)
            assertNull(vm.uiState.value.selectedEntryDetail)

            vm.confirmSensitiveEntryDetail()
            assertNull(vm.uiState.value.sensitiveConfirmEntry)
            assertNotNull(vm.uiState.value.selectedEntryDetail)

            // Navigasi kembali ke root agent
            vm.dismissEntryDetail()
            vm.navigateUpDirectory()
            assertNull(vm.uiState.value.currentPath)

            // E7 (#3): Tolak ReadOnly, lalu konfirmasi hapus berkas reguler Outbox di server.
            val targetEntry = vm.uiState.value.listingPage?.entries?.firstOrNull { it.isRegularFile }
            assertNotNull(targetEntry)
            val regular = requireNotNull(targetEntry)
            vm.requestDeleteOutboxEntry(regular.copy(isReadOnly = true))
            assertNull(vm.uiState.value.pendingDeleteEntry)
            assertTrue(vm.uiState.value.errorMessage?.contains("Read-Only") == true)

            vm.requestDeleteOutboxEntry(regular)
            assertEquals(regular.remotePath, vm.uiState.value.pendingDeleteEntry?.remotePath)
            vm.confirmDeleteOutboxEntry()
            assertNull(vm.uiState.value.pendingDeleteEntry)
            assertTrue(vm.uiState.value.statusBanner?.contains("dihapus") == true)
            assertTrue(sshRepo.deletedPaths.contains(regular.remotePath))
            assertTrue(vm.uiState.value.listingPage?.entries?.none { it.remotePath == regular.remotePath } == true)

            // Hapus folder Outbox beserta file di dalamnya
            val folderToDelete = vm.uiState.value.listingPage?.entries?.firstOrNull { it.isDirectory }
            assertNotNull(folderToDelete)
            val reportsFolder = requireNotNull(folderToDelete)
            vm.requestDeleteOutboxEntry(reportsFolder)
            assertEquals(reportsFolder.remotePath, vm.uiState.value.pendingDeleteEntry?.remotePath)
            vm.confirmDeleteOutboxEntry()
            assertNull(vm.uiState.value.pendingDeleteEntry)
            assertTrue(vm.uiState.value.statusBanner?.contains("Folder") == true)
            assertTrue(sshRepo.deletedPaths.contains(reportsFolder.remotePath))
            assertTrue(sshRepo.deletedPaths.contains("${reportsFolder.remotePath}/deploy.sh"))
            assertTrue(vm.uiState.value.listingPage?.entries?.none { it.remotePath == reportsFolder.remotePath } == true)
        }

    private class FakeCountingBrowseRepo : SshRepository {
        var slothMtime: Long = 1000L
        var lsCalls: Int = 0
        val deletedPaths = mutableSetOf<String>()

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
                override suspend fun canonicalize(remotePath: String): SshResult<String> {
                    return SshResult.Success(if (remotePath == ".") "/home/ubuntu" else remotePath)
                }

                override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
                    val info = when (remotePath) {
                        "/home/ubuntu/roxterm-outbox" -> RemoteStatInfo(RemoteFileType.DIRECTORY, 4096L, 900L)
                        "/home/ubuntu/roxterm-outbox/sloth" -> RemoteStatInfo(RemoteFileType.DIRECTORY, 4096L, slothMtime)
                        "/home/ubuntu/roxterm-outbox/sloth/reports" -> if (remotePath in deletedPaths) {
                            null
                        } else {
                            RemoteStatInfo(RemoteFileType.DIRECTORY, 4096L, 950L)
                        }
                        "/home/ubuntu/roxterm-outbox/sloth/reports/deploy.sh" -> if (remotePath in deletedPaths) {
                            null
                        } else {
                            RemoteStatInfo(RemoteFileType.REGULAR, 512L, 950L)
                        }
                        "/home/ubuntu/roxterm-outbox/sloth/summary.txt" -> if (remotePath in deletedPaths) {
                            null
                        } else {
                            RemoteStatInfo(RemoteFileType.REGULAR, 200L, slothMtime)
                        }
                        else -> null
                    }
                    return SshResult.Success(info)
                }

                override suspend fun mkdirWithPermissions(
                    remotePath: String,
                    permissionsMode: Int
                ): SshResult<Unit> = SshResult.Success(Unit)

                override suspend fun listDirectory(remotePath: String): SshResult<List<RemoteDirEntry>> {
                    lsCalls += 1
                    val list = when (remotePath) {
                        "/home/ubuntu/roxterm-outbox/sloth" -> listOfNotNull(
                            if ("$remotePath/reports" in deletedPaths) {
                                null
                            } else {
                                RemoteDirEntry("reports", "$remotePath/reports", RemoteFileType.DIRECTORY, 4096L, 950L)
                            },
                            if ("$remotePath/summary.txt" in deletedPaths) {
                                null
                            } else {
                                RemoteDirEntry("summary.txt", "$remotePath/summary.txt", RemoteFileType.REGULAR, 200L, slothMtime)
                            }
                        )
                        "/home/ubuntu/roxterm-outbox/sloth/reports" -> listOfNotNull(
                            if ("$remotePath/deploy.sh" in deletedPaths) {
                                null
                            } else {
                                RemoteDirEntry("deploy.sh", "$remotePath/deploy.sh", RemoteFileType.REGULAR, 512L, 950L)
                            }
                        )
                        else -> emptyList()
                    }
                    return SshResult.Success(list)
                }

                override fun close() = Unit
            })
        }

        override suspend fun openSftpChannel(): SshResult<SftpTransferChannel> {
            return SshResult.Success(object : SftpTransferChannel {
                override suspend fun statSizeOrNull(remotePath: String): SshResult<Long?> =
                    SshResult.Success(if (remotePath in deletedPaths) null else 200L)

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
                    deletedPaths.add(remotePath)
                    return SshResult.Success(Unit)
                }

                override suspend fun removeDirectoryIfExists(remotePath: String): SshResult<Unit> {
                    deletedPaths.add(remotePath)
                    return SshResult.Success(Unit)
                }

                override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
                    val info = when {
                        remotePath in deletedPaths -> null
                        remotePath == "/home/ubuntu/roxterm-outbox/sloth/reports" ->
                            RemoteStatInfo(RemoteFileType.DIRECTORY, 4096L, 950L)
                        remotePath == "/home/ubuntu/roxterm-outbox/sloth/reports/deploy.sh" ->
                            RemoteStatInfo(RemoteFileType.REGULAR, 512L, 950L)
                        remotePath == "/home/ubuntu/roxterm-outbox/sloth/summary.txt" ->
                            RemoteStatInfo(RemoteFileType.REGULAR, 200L, slothMtime)
                        else -> null
                    }
                    return SshResult.Success(info)
                }

                override fun close() = Unit
            })
        }
    }
}
