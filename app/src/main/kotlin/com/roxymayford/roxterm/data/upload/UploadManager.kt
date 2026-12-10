package com.roxymayford.roxterm.data.upload

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.data.local.UploadPreferencesDataStore
import com.roxymayford.roxterm.data.local.UploadQueueDataStore
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ChatDeliveryStatus
import com.roxymayford.roxterm.domain.model.PendingShareItem
import com.roxymayford.roxterm.domain.model.TmuxDeliveryResult
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import com.roxymayford.roxterm.service.UploadWorker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Koordinator antrean upload tingkat aplikasi yang menjembatani UI Composer/Queue Sheet,
 * [UploadQueueDataStore], penjadwalan `WorkManager` FGS ([UploadWorker]), serta aksi ulang/batal/chat.
 */
class UploadManager(
    context: Context,
    private val queueDataStore: UploadQueueDataStore,
    private val preferencesDataStore: UploadPreferencesDataStore,
    private val localFileStager: LocalFileStager,
    private val queueProcessor: UploadQueueProcessor,
    private val tmuxSender: TmuxSender,
    private val imagePreprocessor: ImagePreprocessor? = null,
    private val agentStatusProvider: () -> Map<String, AgentStatus> = { emptyMap() },
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val workManagerProvider: (() -> WorkManager)? = null,
    private val clockMs: () -> Long = System::currentTimeMillis
) {

    private val appContext = context.applicationContext

    val tasksFlow: Flow<List<UploadTaskItem>> = queueDataStore.tasksFlow

    /**
     * Memvalidasi batch `1..10` berkas yang sudah di-stage, menyimpannya ke [UploadQueueDataStore],
     * dan menjadwalkan [UploadWorker] agar SFTP berjalan di latar belakang.
     */
    suspend fun enqueueBatch(
        items: List<PendingShareItem>,
        targetAgent: String,
        caption: String,
        autoEnterOverride: Boolean? = null,
        wrapUntrustedNoticeOverride: Boolean? = null
    ): List<UploadTaskItem> = withContext(dispatchers.io) {
        val validAgent = ShellQuoteEscaper.validateSafeInboxAgentName(targetAgent.trim())
        require(items.isNotEmpty() && items.size <= UploadQuotaPolicy.MAX_BATCH_FILES) {
            "Jumlah berkas per kiriman harus 1..${UploadQuotaPolicy.MAX_BATCH_FILES}."
        }

        val cleanCaption = ShellQuoteEscaper.sanitizeCaptionText(caption)
        val batchId = UUID.randomUUID().toString()
        val now = clockMs()

        val queuedTasks = items.map { staged ->
            UploadTaskItem(
                taskId = staged.taskId,
                batchId = batchId,
                targetAgent = validAgent,
                originalName = staged.originalName,
                safeName = staged.safeName,
                dateFolder = staged.dateFolder,
                mimeType = staged.mimeType,
                category = staged.category,
                sourceKind = staged.sourceKind,
                totalBytes = staged.sizeBytes,
                bytesSent = 0L,
                sha256 = staged.sha256,
                state = UploadState.QUEUED,
                localStagingPath = staged.stagingPath,
                caption = cleanCaption,
                autoEnterOverride = autoEnterOverride,
                wrapUntrustedNoticeOverride = wrapUntrustedNoticeOverride,
                thumbnailPath = staged.thumbnailPath,
                exifStripped = staged.exifStripped,
                resizedMaxPx = staged.resizedMaxPx,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
        }

        queueDataStore.enqueueTasks(queuedTasks)
        SafeLogger.i(TAG, "Enqueued batchId=$batchId count=${queuedTasks.size} agent=$validAgent")
        schedulePendingWork(hintAgent = validAgent)
        queuedTasks
    }

    /**
     * Mengulang tugas yang gagal/dibatalkan (atau memaksa tugas yang menunggu Wi-Fi untuk langsung
     * berjalan melalui data seluler) dan menjadwalkan worker kembali.
     */
    suspend fun retryTask(
        taskId: String,
        forceBypassWifiOnly: Boolean = false
    ): Boolean = withContext(dispatchers.io) {
        val updated = queueDataStore.markQueuedForRetry(
            taskId = taskId,
            forceBypassWifiOnly = forceBypassWifiOnly,
            nowMs = clockMs()
        ) ?: return@withContext false
        schedulePendingWork(hintAgent = updated.targetAgent)
        true
    }

    /**
     * Membatalkan satu tugas di antrean atau yang sedang diunggah serta membersihkan staging lokalnya.
     */
    suspend fun cancelTask(taskId: String) = withContext(dispatchers.io) {
        val cancelled = queueDataStore.markCancelled(taskId, nowMs = clockMs())
        queueProcessor.cancelRunningTask(taskId)
        if (cancelled != null && cancelled.localStagingPath.isNotBlank()) {
            localFileStager.deleteStagingFile(cancelled.localStagingPath)
        }
    }

    /**
     * Membatalkan seluruh tugas unggahan yang masih aktif (`QUEUED`/`PREPARING`/`UPLOADING`/`VERIFYING`)
     * sekaligus menghentikan penjadwalan `UploadWorker`.
     */
    suspend fun cancelActiveTasks(): Int = withContext(dispatchers.io) {
        val activeTasks = queueDataStore.getTasksSnapshot().filter {
            it.state == UploadState.QUEUED ||
                it.state == UploadState.PREPARING ||
                it.state == UploadState.UPLOADING ||
                it.state == UploadState.VERIFYING
        }
        for (task in activeTasks) {
            cancelTask(task.taskId)
        }
        runCatching {
            val wm = workManagerProvider?.invoke() ?: WorkManager.getInstance(appContext)
            wm.cancelUniqueWork(UploadWorker.UNIQUE_WORK_CONNECTED)
            wm.cancelUniqueWork(UploadWorker.UNIQUE_WORK_UNMETERED)
        }
        activeTasks.size
    }

    /**
     * Mengantrekan ulang tugas unggahan berstatus `FAILED` atau `CANCELLED` yang berkas staging-nya masih tersedia.
     */
    suspend fun retryFailedOrCancelledTasks(): Boolean = withContext(dispatchers.io) {
        val retryableTasks = queueDataStore.getTasksSnapshot().filter {
            (it.state == UploadState.FAILED || it.state == UploadState.CANCELLED) &&
                localFileStager.resolveExistingStagingFile(it.localStagingPath) != null
        }
        var firstRequeuedAgent: String? = null
        var anyRequeued = false
        val now = clockMs()
        for (task in retryableTasks) {
            val updated = queueDataStore.markQueuedForRetry(
                taskId = task.taskId,
                forceBypassWifiOnly = false,
                nowMs = now
            )
            if (updated != null) {
                anyRequeued = true
                if (firstRequeuedAgent == null) {
                    firstRequeuedAgent = updated.targetAgent
                }
            }
        }
        if (anyRequeued) {
            schedulePendingWork(hintAgent = firstRequeuedAgent)
        }
        anyRequeued
    }

    /**
     * Menghapus satu entri dari daftar antrean (membatalkan lebih dulu jika masih aktif) dan staging lokalnya.
     */
    suspend fun removeTask(taskId: String) = withContext(dispatchers.io) {
        queueProcessor.cancelRunningTask(taskId)
        val removed = queueDataStore.removeTask(taskId)
        if (removed != null) {
            if (removed.localStagingPath.isNotBlank()) {
                localFileStager.deleteStagingFile(removed.localStagingPath)
            }
            imagePreprocessor?.deleteThumbnail(removed.thumbnailPath)
        }
    }

    /**
     * Membersihkan tugas berstatus `SENT_TO_CHAT` dan `CANCELLED` beserta staging lokal jika masih ada.
     */
    suspend fun clearFinishedTasks() = withContext(dispatchers.io) {
        val cleared = queueDataStore.clearFinishedTasks()
        for (item in cleared) {
            if (item.localStagingPath.isNotBlank()) {
                localFileStager.deleteStagingFile(item.localStagingPath)
            }
            imagePreprocessor?.deleteThumbnail(item.thumbnailPath)
        }
    }

    /**
     * Mengirim ulang referensi file yang sudah `DELIVERED` di server ke sesi `tmux` tanpa mengunggah ulang.
     */
    suspend fun retrySendToChat(taskId: String): TmuxDeliveryResult = withContext(dispatchers.io) {
        val task = queueDataStore.getTasksSnapshot().firstOrNull { it.taskId == taskId }
            ?: return@withContext TmuxDeliveryResult(
                status = ChatDeliveryStatus.FAILED,
                errorMessage = "Tugas upload tidak ditemukan di antrean."
            )
        if (task.remoteFinalPath.isBlank()) {
            return@withContext TmuxDeliveryResult(
                status = ChatDeliveryStatus.FAILED,
                errorMessage = "Berkas belum terverifikasi di server inbox."
            )
        }

        val prefs = preferencesDataStore.getPreferencesSnapshot()
        val baseConfig = prefs.resolveForAgent(task.targetAgent)
        val effectiveConfig = baseConfig.copy(
            autoEnter = task.autoEnterOverride ?: baseConfig.autoEnter,
            wrapUntrustedNotice = task.wrapUntrustedNoticeOverride ?: baseConfig.wrapUntrustedNotice
        )
        val chatPaths = if (task.derivedArtifactPaths.isNotEmpty()) {
            task.derivedArtifactPaths
        } else {
            listOf(task.remoteFinalPath)
        }
        val delivery = tmuxSender.sendUploadedFileToChat(
            sessionName = task.targetAgent,
            remotePaths = chatPaths,
            originalName = task.originalName,
            caption = task.caption,
            config = effectiveConfig,
            currentAgentStatus = agentStatusProvider()[task.targetAgent]
        )
        val now = clockMs()
        val updated = if (delivery.status == ChatDeliveryStatus.FAILED) {
            task.copy(
                chatDeliveryStatus = ChatDeliveryStatus.FAILED,
                renderedPromptText = delivery.renderedText,
                errorMessage = delivery.errorMessage,
                updatedAtEpochMs = now
            )
        } else {
            task.copy(
                state = UploadState.SENT_TO_CHAT,
                chatDeliveryStatus = delivery.status,
                renderedPromptText = delivery.renderedText,
                heldReasonStatus = delivery.heldReasonStatus,
                errorMessage = null,
                errorCode = null,
                updatedAtEpochMs = now
            )
        }
        queueDataStore.upsertTask(updated)
        delivery
    }

    /**
     * Mengirim tombol `Enter` saja ke sesi target dan memperbarui status pengiriman pada [taskId] jika ada.
     */
    suspend fun sendEnterToSession(
        sessionName: String,
        taskId: String? = null
    ): SshResult<Unit> = withContext(dispatchers.io) {
        val res = tmuxSender.sendEnterOnly(sessionName)
        if (res is SshResult.Success && taskId != null) {
            val task = queueDataStore.getTasksSnapshot().firstOrNull { it.taskId == taskId }
            if (task != null) {
                queueDataStore.upsertTask(
                    task.copy(
                        state = UploadState.SENT_TO_CHAT,
                        chatDeliveryStatus = ChatDeliveryStatus.SENT_WITH_ENTER,
                        heldReasonStatus = null,
                        updatedAtEpochMs = clockMs()
                    )
                )
            }
        }
        res
    }

    /**
     * Menjadwalkan `WorkManager` (`CONNECTED` &/atau `UNMETERED`) sesuai daftar tugas `QUEUED` saat ini.
     */
    suspend fun schedulePendingWork(hintAgent: String? = null) = withContext(dispatchers.io) {
        val prefs = preferencesDataStore.getPreferencesSnapshot()
        val pendingTasks = queueDataStore.getTasksSnapshot().filter {
            it.state == UploadState.QUEUED ||
                it.state == UploadState.PREPARING ||
                it.state == UploadState.UPLOADING ||
                it.state == UploadState.VERIFYING
        }
        if (pendingTasks.isEmpty()) return@withContext

        val anyMeteredEligible = pendingTasks.any {
            !UploadQuotaPolicy.requiresUnmeteredWifi(
                policy = prefs.networkPolicy,
                totalBytes = it.totalBytes,
                forceBypassWifiOnly = it.forceBypassWifiOnly
            )
        }
        val anyUnmeteredRequired = pendingTasks.any {
            UploadQuotaPolicy.requiresUnmeteredWifi(
                policy = prefs.networkPolicy,
                totalBytes = it.totalBytes,
                forceBypassWifiOnly = it.forceBypassWifiOnly
            )
        }

        val resolvedAgent = hintAgent?.takeIf { it.isNotBlank() }
            ?: pendingTasks.first().targetAgent
        val wm = workManagerProvider?.invoke() ?: WorkManager.getInstance(appContext)

        if (anyMeteredEligible) {
            val request = OneTimeWorkRequestBuilder<UploadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    INITIAL_BACKOFF_SECONDS,
                    TimeUnit.SECONDS
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(
                    workDataOf(
                        UploadWorker.KEY_REQUIRE_UNMETERED to false,
                        UploadWorker.KEY_HINT_AGENT to resolvedAgent
                    )
                )
                .build()
            wm.enqueueUniqueWork(
                UploadWorker.UNIQUE_WORK_CONNECTED,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }

        if (anyUnmeteredRequired) {
            val wifiRequest = OneTimeWorkRequestBuilder<UploadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .build()
                )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    INITIAL_BACKOFF_SECONDS,
                    TimeUnit.SECONDS
                )
                .setInputData(
                    workDataOf(
                        UploadWorker.KEY_REQUIRE_UNMETERED to true,
                        UploadWorker.KEY_HINT_AGENT to resolvedAgent
                    )
                )
                .build()
            wm.enqueueUniqueWork(
                UploadWorker.UNIQUE_WORK_UNMETERED,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                wifiRequest
            )
        }
    }

    private companion object {
        const val TAG = "UploadManager"
        const val INITIAL_BACKOFF_SECONDS = 10L
    }
}
