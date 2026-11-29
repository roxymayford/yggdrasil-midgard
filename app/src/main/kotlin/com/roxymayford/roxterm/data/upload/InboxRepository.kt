package com.roxymayford.roxterm.data.upload

import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.local.UploadPreferencesDataStore
import com.roxymayford.roxterm.data.local.UploadQueueDataStore
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ChatDeliveryStatus
import com.roxymayford.roxterm.domain.model.TmuxDeliveryResult
import com.roxymayford.roxterm.domain.model.UploadErrorCatalog
import com.roxymayford.roxterm.domain.model.UploadErrorCode
import com.roxymayford.roxterm.domain.model.UploadErrorDescriptor
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Status sinkronisasi tab **Riwayat Server** beserta metrik kuota dan error terstruktur.
 */
@Immutable
data class InboxSyncState(
    val isSyncing: Boolean = false,
    val hasSyncedAtLeastOnce: Boolean = false,
    val inboxRootRealPath: String = "",
    val inboxUsedBytes: Long = 0L,
    val filesystemAvailableBytes: Long = 0L,
    val entries: List<ServerInboxEntry> = emptyList(),
    val expiredLocalItems: List<ExpiredLocalHistoryItem> = emptyList(),
    val lastSyncedAtEpochMs: Long? = null,
    val syncError: UploadErrorDescriptor? = null
)

/**
 * Repositori penyinkron isi `~/roxterm-inbox/` di server dengan riwayat antrean lokal (`UploadQueueDataStore`),
 * pengelola aksi kirim ulang ke sesi `tmux`, serta penghapusan berkas (+ metadata & frame) di server.
 */
class InboxRepository(
    private val sshRepository: SshRepository,
    private val queueDataStore: UploadQueueDataStore,
    private val preferencesDataStore: UploadPreferencesDataStore,
    private val tmuxSender: TmuxSender,
    private val imagePreprocessor: ImagePreprocessor? = null,
    private val agentStatusProvider: () -> Map<String, AgentStatus> = { emptyMap() },
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val clockMs: () -> Long = System::currentTimeMillis
) {

    private val syncMutex = Mutex()
    private val _syncState = MutableStateFlow(InboxSyncState())
    val syncState: StateFlow<InboxSyncState> = _syncState.asStateFlow()

    private var lastRawServerEntries: List<ServerInboxEntry> = emptyList()

    /**
     * Menyinkronkan daftar file nyata di `~/roxterm-inbox/` dari server dan merekonsiliasikannya
     * dengan catatan tugas lokal di [UploadQueueDataStore].
     */
    suspend fun syncServerInbox(agentFilter: String? = null): SshResult<ServerInboxSyncSnapshot> =
        withContext(dispatchers.io) {
            syncMutex.withLock {
                _syncState.update { it.copy(isSyncing = true, syncError = null) }

                val command = try {
                    ServerInboxSyncParser.buildListInboxCommand(agentFilter = agentFilter)
                } catch (e: IllegalArgumentException) {
                    val desc = UploadErrorCatalog.describe(UploadErrorCode.INVALID_AGENT, e.message)
                    _syncState.update { it.copy(isSyncing = false, syncError = desc) }
                    return@withLock SshResult.Failure.CommandRejected(desc.userMessage)
                }

                when (val execRes = sshRepository.execCommand(command, timeoutSeconds = SYNC_TIMEOUT_SECONDS)) {
                    is SshResult.Success -> {
                        val snapshot = ServerInboxSyncParser.parseListInboxOutput(
                            rawOutput = execRes.data,
                            syncedAtEpochMs = clockMs()
                        )
                        lastRawServerEntries = snapshot.entries
                        val localTasks = queueDataStore.getTasksSnapshot()
                        val reconciled = ServerInboxSyncParser.reconcileHistory(
                            serverEntries = snapshot.entries,
                            localTasks = localTasks
                        )
                        _syncState.update {
                            it.copy(
                                isSyncing = false,
                                hasSyncedAtLeastOnce = true,
                                inboxRootRealPath = snapshot.inboxRootRealPath,
                                inboxUsedBytes = snapshot.inboxUsedBytes,
                                filesystemAvailableBytes = snapshot.filesystemAvailableBytes,
                                entries = reconciled.serverEntries,
                                expiredLocalItems = reconciled.expiredLocalTasks,
                                lastSyncedAtEpochMs = snapshot.syncedAtEpochMs,
                                syncError = null
                            )
                        }
                        SafeLogger.i(
                            TAG,
                            "Synced server inbox: ${reconciled.serverEntries.size} server, ${reconciled.expiredLocalTasks.size} expired"
                        )
                        SshResult.Success(snapshot.copy(entries = reconciled.serverEntries))
                    }
                    is SshResult.Failure -> {
                        val desc = UploadErrorCatalog.fromSshFailure(
                            failure = execRes,
                            detailOverride = ServerInboxParser.mapServerErrorMessage(execRes.message)
                        )
                        _syncState.update { it.copy(isSyncing = false, syncError = desc) }
                        SafeLogger.w(TAG, "Failed to sync server inbox: ${desc.code}")
                        execRes
                    }
                }
            }
        }

    /**
     * Menghitung ulang rekonsiliasi state saat ini terhadap snapshot [UploadQueueDataStore] terbaru
     * tanpa melakukan panggilan SSH baru.
     */
    suspend fun refreshLocalReconciliation() = withContext(dispatchers.io) {
        if (!_syncState.value.hasSyncedAtLeastOnce) return@withContext
        val localTasks = queueDataStore.getTasksSnapshot()
        val reconciled = ServerInboxSyncParser.reconcileHistory(
            serverEntries = lastRawServerEntries,
            localTasks = localTasks
        )
        _syncState.update {
            it.copy(
                entries = reconciled.serverEntries,
                expiredLocalItems = reconciled.expiredLocalTasks
            )
        }
    }

    /**
     * Mengirim ulang path (atau frame video + `.info.txt`) milik [entry] ke prompt `tmux` agen target.
     */
    suspend fun resendEntryToChat(
        entry: ServerInboxEntry,
        targetSessionOverride: String? = null,
        caption: String = ""
    ): TmuxDeliveryResult = withContext(dispatchers.io) {
        val sessionName = targetSessionOverride?.trim()?.takeIf { it.isNotEmpty() } ?: entry.targetAgent
        val prefs = preferencesDataStore.getPreferencesSnapshot()
        val config = prefs.resolveForAgent(sessionName)
        val statusMap = agentStatusProvider()
        val targetPaths = entry.derivedArtifactPaths.ifEmpty { listOf(entry.remotePath) }

        val delivery = tmuxSender.sendUploadedFileToChat(
            sessionName = sessionName,
            remotePaths = targetPaths,
            originalName = entry.originalName,
            caption = caption.ifBlank { entry.lastCaption },
            config = config,
            currentAgentStatus = statusMap[sessionName]
        )

        val localTaskId = entry.localTaskId
        if (localTaskId != null && delivery.status != ChatDeliveryStatus.FAILED) {
            val existing = queueDataStore.getTasksSnapshot().firstOrNull { it.taskId == localTaskId }
            if (existing != null) {
                queueDataStore.upsertTask(
                    existing.copy(
                        chatDeliveryStatus = delivery.status,
                        renderedPromptText = delivery.renderedText,
                        heldReasonStatus = delivery.heldReasonStatus,
                        updatedAtEpochMs = clockMs()
                    )
                )
            }
        }
        refreshLocalReconciliation()
        delivery
    }

    /**
     * Menghapus berkas di server (beserta `.meta.json`, `.info.txt`, dan frame turunan) serta
     * membersihkan catatan tugas & thumbnail lokalnya bila cocok.
     */
    suspend fun deleteServerEntry(entry: ServerInboxEntry): SshResult<Unit> =
        withContext(dispatchers.io) {
            syncMutex.withLock {
                val cmd = try {
                    ServerInboxSyncParser.buildDeleteServerFileCommand(entry.remotePath)
                } catch (e: IllegalArgumentException) {
                    val desc = UploadErrorCatalog.describe(UploadErrorCode.CONTAINMENT_VIOLATION, e.message)
                    return@withLock SshResult.Failure.CommandRejected(desc.userMessage)
                }

                when (val execRes = sshRepository.execCommand(cmd, timeoutSeconds = DELETE_TIMEOUT_SECONDS)) {
                    is SshResult.Success -> {
                        val (usedBytes, availBytes) = ServerInboxSyncParser.parseDeleteOutput(execRes.data)
                        lastRawServerEntries = lastRawServerEntries.filterNot { it.remotePath == entry.remotePath }

                        val matchingLocal = queueDataStore.getTasksSnapshot()
                            .filter { it.remoteFinalPath == entry.remotePath }
                        for (task in matchingLocal) {
                            imagePreprocessor?.deleteThumbnail(task.thumbnailPath)
                            queueDataStore.removeTask(task.taskId)
                        }

                        val localTasks = queueDataStore.getTasksSnapshot()
                        val reconciled = ServerInboxSyncParser.reconcileHistory(
                            serverEntries = lastRawServerEntries,
                            localTasks = localTasks
                        )
                        _syncState.update {
                            it.copy(
                                inboxUsedBytes = usedBytes,
                                filesystemAvailableBytes = availBytes,
                                entries = reconciled.serverEntries,
                                expiredLocalItems = reconciled.expiredLocalTasks,
                                syncError = null
                            )
                        }
                        SafeLogger.i(TAG, "Deleted server inbox entry safeName=${entry.safeName}")
                        SshResult.Success(Unit)
                    }
                    is SshResult.Failure -> {
                        val desc = UploadErrorCatalog.fromSshFailure(
                            failure = execRes,
                            detailOverride = ServerInboxParser.mapServerErrorMessage(execRes.message)
                        )
                        _syncState.update { it.copy(syncError = desc) }
                        execRes
                    }
                }
            }
        }

    /**
     * Menghapus catatan riwayat lokal yang berkasnya di server sudah dibersihkan timer retensi.
     */
    suspend fun dismissExpiredLocalItem(taskId: String) = withContext(dispatchers.io) {
        val target = queueDataStore.getTasksSnapshot().firstOrNull { it.taskId == taskId }
        imagePreprocessor?.deleteThumbnail(target?.thumbnailPath)
        queueDataStore.removeTask(taskId)
        refreshLocalReconciliation()
    }

    private companion object {
        const val TAG = "InboxRepository"
        const val SYNC_TIMEOUT_SECONDS = 15L
        const val DELETE_TIMEOUT_SECONDS = 15L
    }
}
