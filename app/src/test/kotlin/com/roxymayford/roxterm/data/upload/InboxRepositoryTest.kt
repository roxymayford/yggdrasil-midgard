package com.roxymayford.roxterm.data.upload

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.local.UploadPreferencesDataStore
import com.roxymayford.roxterm.data.local.UploadQueueDataStore
import com.roxymayford.roxterm.domain.model.AgentSession
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ChatDeliveryStatus
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.ProjectDirectory
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.UploadErrorCode
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadSourceKind
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.domain.repository.TmuxRepository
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

class InboxRepositoryTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `syncs server inbox, resends derived frames to tmux, and deletes server entry cleanly`() = runTest {
        val queueDs = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempDir.resolve("q_${System.nanoTime()}.preferences_pb").toFile() }
        )
        val prefsDs = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempDir.resolve("p_${System.nanoTime()}.preferences_pb").toFile() }
        )
        val queueDataStore = UploadQueueDataStore(queueDs, testDispatchers)
        val prefsDataStore = UploadPreferencesDataStore(prefsDs, testDispatchers)

        val videoPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-210000_aa11.mp4"
        val framePath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-210000_aa11_frame_01.jpg"
        val infoPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-210000_aa11.info.txt"
        val expiredPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-01/20261101-100000_bb22.log"

        queueDataStore.enqueueTasks(
            listOf(
                UploadTaskItem(
                    taskId = "local-vid",
                    targetAgent = "sloth",
                    originalName = "crash_demo.mp4",
                    safeName = "20261116-210000_aa11.mp4",
                    mimeType = "video/mp4",
                    category = UploadFileCategory.VIDEO,
                    sourceKind = UploadSourceKind.PHOTO_PICKER,
                    totalBytes = 2048L,
                    state = UploadState.SENT_TO_CHAT,
                    remoteFinalPath = videoPath,
                    caption = "Video awal",
                    updatedAtEpochMs = 1794838000000L
                ),
                UploadTaskItem(
                    taskId = "local-expired",
                    targetAgent = "sloth",
                    originalName = "old.log",
                    safeName = "20261101-100000_bb22.log",
                    mimeType = "text/plain",
                    category = UploadFileCategory.DOCUMENT,
                    sourceKind = UploadSourceKind.SAF,
                    totalBytes = 512L,
                    state = UploadState.SENT_TO_CHAT,
                    remoteFinalPath = expiredPath,
                    updatedAtEpochMs = 1793540000000L
                )
            )
        )

        val fakeSsh = FakeSyncSshRepository(
            listResponse = SshResult.Success(
                """
                ROX_INBOX_ROOT=/home/ubuntu/roxterm-inbox
                ROX_DF_AVAIL_KB=12000000
                ROX_INBOX_USED_KB=1024
                ROX_ITEM=1794838000|2048|$videoPath|
                ROX_ARTIFACT=$videoPath|$framePath
                ROX_ARTIFACT=$videoPath|$infoPath
                """.trimIndent()
            ),
            deleteResponse = SshResult.Success("ROX_DF_AVAIL_KB=12000002\nROX_INBOX_USED_KB=0\nROX_DELETED=1\n")
        )
        val fakeTmux = FakeSyncTmuxRepository()
        val repo = InboxRepository(
            sshRepository = fakeSsh,
            queueDataStore = queueDataStore,
            preferencesDataStore = prefsDataStore,
            tmuxSender = TmuxSender(fakeTmux),
            agentStatusProvider = { mapOf("sloth" to AgentStatus.IDLE) },
            dispatchers = testDispatchers,
            clockMs = { 1794839000000L }
        )

        val syncRes = repo.syncServerInbox()
        assertTrue(syncRes is SshResult.Success)
        val stateAfterSync = repo.syncState.value
        assertEquals(1, stateAfterSync.entries.size)
        assertEquals(1, stateAfterSync.expiredLocalItems.size)
        assertEquals("local-expired", stateAfterSync.expiredLocalItems.single().taskId)

        val entry = stateAfterSync.entries.single()
        assertEquals("crash_demo.mp4", entry.originalName)
        assertEquals(2, entry.derivedArtifactPaths.size)

        val delivery = repo.resendEntryToChat(entry)
        assertEquals(ChatDeliveryStatus.INSERTED_WITHOUT_ENTER, delivery.status)
        assertEquals(1, fakeTmux.sentCalls.size)
        assertTrue(fakeTmux.sentCalls.single().text.contains("_frame_01.jpg"))
        assertTrue(fakeTmux.sentCalls.single().text.contains(".info.txt"))

        val deleteRes = repo.deleteServerEntry(entry)
        assertTrue(deleteRes is SshResult.Success)
        assertTrue(repo.syncState.value.entries.isEmpty())
        assertEquals(0L, repo.syncState.value.inboxUsedBytes)
        assertEquals(1, queueDataStore.getTasksSnapshot().size)

        repo.dismissExpiredLocalItem("local-expired")
        assertTrue(queueDataStore.getTasksSnapshot().isEmpty())
        assertTrue(repo.syncState.value.expiredLocalItems.isEmpty())
    }

    @Test
    fun `exposes categorized error descriptor when sync fails due to network disconnect`() = runTest {
        val queueDs = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempDir.resolve("q2_${System.nanoTime()}.preferences_pb").toFile() }
        )
        val prefsDs = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempDir.resolve("p2_${System.nanoTime()}.preferences_pb").toFile() }
        )
        val fakeSsh = FakeSyncSshRepository(
            listResponse = SshResult.Failure.NetworkUnreachable("SSH connection timed out")
        )
        val repo = InboxRepository(
            sshRepository = fakeSsh,
            queueDataStore = UploadQueueDataStore(queueDs, testDispatchers),
            preferencesDataStore = UploadPreferencesDataStore(prefsDs, testDispatchers),
            tmuxSender = TmuxSender(FakeSyncTmuxRepository()),
            dispatchers = testDispatchers
        )

        val res = repo.syncServerInbox()
        assertTrue(res is SshResult.Failure)
        val err = repo.syncState.value.syncError
        assertNotNull(err)
        assertEquals(UploadErrorCode.SSH_DISCONNECTED, err?.code)
        assertNull(repo.syncState.value.lastSyncedAtEpochMs)
    }

    private class FakeSyncTmuxRepository : TmuxRepository {
        data class SentCall(val session: String, val text: String, val enter: Boolean)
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

    private class FakeSyncSshRepository(
        private val listResponse: SshResult<String>,
        private val deleteResponse: SshResult<String> = SshResult.Success("")
    ) : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("ubuntu@10.0.0.1:22"))

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)
        override suspend fun disconnect() = Unit
        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> {
            return if (command.contains("ROX_DELETED=1")) {
                deleteResponse
            } else {
                listResponse
            }
        }

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> = SshResult.Failure.NetworkUnreachable("unused")

        override suspend fun openSftpChannel(): SshResult<SftpTransferChannel> =
            SshResult.Failure.NetworkUnreachable("unused")
    }
}
