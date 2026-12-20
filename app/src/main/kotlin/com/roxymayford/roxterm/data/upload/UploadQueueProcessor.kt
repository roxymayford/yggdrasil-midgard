package com.roxymayford.roxterm.data.upload

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.data.local.UploadPreferencesDataStore
import com.roxymayford.roxterm.data.local.UploadQueueDataStore
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.data.ssh.SshTransferReadyHelper
import com.roxymayford.roxterm.data.ssh.SshTransferReadyResult
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ChatDeliveryStatus
import com.roxymayford.roxterm.domain.model.SingleUploadOutcome
import com.roxymayford.roxterm.domain.model.UploadErrorCode
import com.roxymayford.roxterm.domain.model.UploadPreferencesState
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.domain.repository.VaultRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Hasil agregat pemrosesan antrean oleh [UploadQueueProcessor] untuk menentukan hasil `ListenableWorker`.
 */
data class UploadQueueRunResult(
    val deliveredCount: Int = 0,
    val failedCount: Int = 0,
    val waitingWifiCount: Int = 0,
    val needsTransientRetry: Boolean = false,
    val permanentFailure: Boolean = false,
    val lastTargetAgent: String = "agent"
)

/**
 * Mesin eksekutor antrean SFTP persisten yang memproses tugas secara sekuensial di atas koneksi SSH
 * tunggal, mengelola resume `.part`, retry backoff hingga batas [UploadQuotaPolicy.MAX_AUTO_RETRIES],
 * penegakan kebijakan Wi-Fi, serta pengiriman batch terverifikasi ke [TmuxSender].
 */
class UploadQueueProcessor(
    private val queueDataStore: UploadQueueDataStore,
    private val preferencesDataStore: UploadPreferencesDataStore,
    private val localFileStager: LocalFileStager,
    private val singleUploadRunner: SingleUploadRunner,
    private val tmuxSender: TmuxSender,
    private val sshRepository: SshRepository,
    private val vaultRepository: VaultRepository,
    private val connectionStateMachine: ConnectionStateMachine,
    private val agentStatusProvider: () -> Map<String, AgentStatus> = { emptyMap() },
    private val leaseAcquire: () -> Unit = {},
    private val leaseRelease: () -> Unit = {},
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val transferMutex: Mutex = Mutex()
) {

    private val executionMutex = Mutex()
    private val runningTaskJobs = ConcurrentHashMap<String, Job>()
    private val sshReadyHelper = SshTransferReadyHelper(
        sshRepository = sshRepository,
        vaultRepository = vaultRepository,
        connectionStateMachine = connectionStateMachine,
        logTag = TAG
    )

    /**
     * Mengecek apakah ada tugas [UploadState.QUEUED] yang memenuhi syarat jaringan saat ini sebelum
     * mempromosikan `UploadWorker` ke layanan foreground.
     */
    suspend fun hasEligibleTasks(unmeteredWifiAvailable: Boolean): Boolean {
        val prefs = preferencesDataStore.getPreferencesSnapshot()
        val tasks = queueDataStore.getTasksSnapshot()
        return tasks.any { task ->
            val runnableState = task.state == UploadState.QUEUED ||
                task.state == UploadState.PREPARING ||
                task.state == UploadState.UPLOADING ||
                task.state == UploadState.VERIFYING
            runnableState && (
                unmeteredWifiAvailable || !UploadQuotaPolicy.requiresUnmeteredWifi(
                    policy = prefs.networkPolicy,
                    totalBytes = task.totalBytes,
                    forceBypassWifiOnly = task.forceBypassWifiOnly
                )
                )
        }
    }

    /**
     * Membatalkan eksekusi aktif tugas dengan [taskId] tanpa memblokir antrean item lain.
     */
    fun cancelRunningTask(taskId: String) {
        runningTaskJobs[taskId]?.cancel()
    }

    /**
     * Mengeksekusi seluruh tugas antrean yang layak secara berurutan di bawah mutex tunggal.
     */
    suspend fun processEligibleTasks(
        unmeteredWifiAvailable: Boolean,
        onProgressUpdate: suspend (targetAgent: String, index: Int, total: Int, percent: Int) -> Unit = { _, _, _, _ -> }
    ): UploadQueueRunResult = withContext(dispatchers.io) {
        leaseAcquire()
        try {
            executionMutex.withLock {
                queueDataStore.resetInterruptedActiveTasksToQueued(nowMs = clockMs())

                var deliveredCount = 0
                var failedCount = 0
                var needsTransientRetry = false
                var permanentFailure = false
                var lastTargetAgent = "agent"
                val touchedBatchIds = mutableSetOf<String>()

                while (true) {
                    val prefs = preferencesDataStore.getPreferencesSnapshot()
                    val allTasks = queueDataStore.getTasksSnapshot()
                    val queuedTasks = allTasks.filter { it.state == UploadState.QUEUED }
                    val eligibleTasks = queuedTasks.filter { task ->
                        unmeteredWifiAvailable || !UploadQuotaPolicy.requiresUnmeteredWifi(
                            policy = prefs.networkPolicy,
                            totalBytes = task.totalBytes,
                            forceBypassWifiOnly = task.forceBypassWifiOnly
                        )
                    }

                    // Tandai item yang tertunda karena kebijakan Wi-Fi supaya UI menampilkan keterangan jelas.
                    for (waitingTask in queuedTasks) {
                        if (waitingTask !in eligibleTasks &&
                            waitingTask.errorMessage.isNullOrBlank()
                        ) {
                            queueDataStore.upsertTask(
                                waitingTask.copy(
                                    errorMessage = "Menunggu koneksi Wi-Fi sesuai pengaturan.",
                                    updatedAtEpochMs = clockMs()
                                )
                            )
                        }
                    }

                    if (eligibleTasks.isEmpty()) {
                        break
                    }

                    val targetTask = eligibleTasks.first()
                    lastTargetAgent = targetTask.targetAgent
                    touchedBatchIds.add(targetTask.batchId.ifBlank { targetTask.taskId })

                    val sshReady = ensureSshReadyForTasks(eligibleTasks)
                    when (sshReady) {
                        SshReadyStatus.CONNECTED -> Unit
                        SshReadyStatus.TRANSIENT_FAILURE -> {
                            for (t in eligibleTasks) {
                                val nextAttempt = t.retryAttempt + 1
                                if (nextAttempt >= UploadQuotaPolicy.MAX_AUTO_RETRIES) {
                                    queueDataStore.upsertTask(
                                        t.copy(
                                            state = UploadState.FAILED,
                                            retryAttempt = nextAttempt,
                                            errorCode = UploadErrorCode.SSH_DISCONNECTED,
                                            errorMessage = "Koneksi SSH gagal tersambung setelah $nextAttempt percobaan.",
                                            updatedAtEpochMs = clockMs()
                                        )
                                    )
                                    failedCount += 1
                                } else {
                                    queueDataStore.upsertTask(
                                        t.copy(
                                            state = UploadState.QUEUED,
                                            retryAttempt = nextAttempt,
                                            errorCode = UploadErrorCode.SSH_DISCONNECTED,
                                            errorMessage = "Menunggu koneksi SSH (percobaan $nextAttempt/${UploadQuotaPolicy.MAX_AUTO_RETRIES})...",
                                            updatedAtEpochMs = clockMs()
                                        )
                                    )
                                    needsTransientRetry = true
                                }
                            }
                            break
                        }
                        SshReadyStatus.PERMANENT_FAILURE -> {
                            failedCount += eligibleTasks.size
                            permanentFailure = true
                            break
                        }
                    }

                    val stagingFile = localFileStager.resolveExistingStagingFile(targetTask.localStagingPath)
                    if (stagingFile == null) {
                        queueDataStore.upsertTask(
                            targetTask.copy(
                                state = UploadState.FAILED,
                                errorCode = UploadErrorCode.LOCAL_FILE_MISSING,
                                errorMessage = "Berkas staging lokal '${targetTask.originalName}' sudah hilang. Pilih ulang berkas.",
                                updatedAtEpochMs = clockMs()
                            )
                        )
                        failedCount += 1
                        continue
                    }

                    val activeIndex = (deliveredCount + failedCount + 1)
                    val activeTotal = (deliveredCount + failedCount + eligibleTasks.size)
                    var lastReportedPct = Int.MIN_VALUE

                    val outcome = runTaskCancellably(targetTask.taskId) {
                        transferMutex.withLock {
                            singleUploadRunner.uploadSingleFile(
                                taskId = targetTask.taskId,
                            targetAgent = targetTask.targetAgent,
                            stagingFile = stagingFile,
                            originalName = targetTask.originalName,
                            safeName = targetTask.safeName,
                            dateFolder = targetTask.dateFolder.ifBlank {
                                com.roxymayford.roxterm.core.text.ShellQuoteEscaper.formatUtcDateFolder(
                                    targetTask.createdAtEpochMs.takeIf { it > 0L } ?: clockMs()
                                )
                            },
                            mimeType = targetTask.mimeType,
                            sha256 = targetTask.sha256,
                            sourceKind = targetTask.sourceKind,
                            exifStripped = targetTask.exifStripped,
                            resizedMaxPx = targetTask.resizedMaxPx,
                            batchId = targetTask.batchId,
                            caption = targetTask.caption,
                            forceBypassWifiOnly = targetTask.forceBypassWifiOnly,
                            autoEnterOverride = targetTask.autoEnterOverride,
                            wrapUntrustedNoticeOverride = targetTask.wrapUntrustedNoticeOverride,
                            retryAttempt = targetTask.retryAttempt,
                            createdAtEpochMs = targetTask.createdAtEpochMs,
                            thumbnailPath = targetTask.thumbnailPath,
                            onItemUpdated = { progressItem ->
                                val pct = resolveNotificationPercent(progressItem)
                                if (pct != lastReportedPct &&
                                    (pct < 0 || lastReportedPct < 0 || pct - lastReportedPct >= 5 || pct == 100 || pct == 0)
                                ) {
                                    lastReportedPct = pct
                                    onProgressUpdate(targetTask.targetAgent, activeIndex, activeTotal, pct)
                                }
                                queueDataStore.upsertTask(progressItem)
                            }
                            )
                        }
                    }

                    when (outcome) {
                        is TaskRunResult.Completed -> when (val uploadOutcome = outcome.outcome) {
                            is SingleUploadOutcome.Delivered -> {
                                localFileStager.deleteStagingFile(targetTask.localStagingPath)
                                queueDataStore.upsertTask(uploadOutcome.item)
                                deliveredCount += 1
                            }
                            is SingleUploadOutcome.Cancelled -> {
                                localFileStager.deleteStagingFile(targetTask.localStagingPath)
                                queueDataStore.upsertTask(uploadOutcome.item)
                            }
                            is SingleUploadOutcome.Failed -> {
                                if (!uploadOutcome.isTransient) {
                                    localFileStager.deleteStagingFile(targetTask.localStagingPath)
                                    queueDataStore.upsertTask(uploadOutcome.item)
                                    failedCount += 1
                                } else {
                                    val nextAttempt = targetTask.retryAttempt + 1
                                    if (nextAttempt >= UploadQuotaPolicy.MAX_AUTO_RETRIES) {
                                        queueDataStore.upsertTask(
                                            uploadOutcome.item.copy(
                                                state = UploadState.FAILED,
                                                retryAttempt = nextAttempt,
                                                errorMessage = "${uploadOutcome.item.errorMessage ?: "Transfer terputus"} (batas ${UploadQuotaPolicy.MAX_AUTO_RETRIES}x percobaan otomatis tercapai)."
                                            )
                                        )
                                        failedCount += 1
                                    } else {
                                        // Pertahankan file staging lokal & .part di server agar worker retry dapat resume dari offset.
                                        queueDataStore.upsertTask(
                                            uploadOutcome.item.copy(
                                                state = UploadState.QUEUED,
                                                retryAttempt = nextAttempt,
                                                errorMessage = "Koneksi terputus (percobaan $nextAttempt/${UploadQuotaPolicy.MAX_AUTO_RETRIES}), akan dilanjutkan dari offset .part..."
                                            )
                                        )
                                        needsTransientRetry = true
                                        // Jeda pemrosesan antrean sampai WorkManager menjalankan backoff retry.
                                        break
                                    }
                                }
                            }
                        }
                        TaskRunResult.CancelledLocally -> {
                            localFileStager.deleteStagingFile(targetTask.localStagingPath)
                            queueDataStore.markCancelled(targetTask.taskId, nowMs = clockMs())
                        }
                    }
                }

                // Kirim batch file yang sudah DELIVERED ke sesi tmux target secara berkelompok.
                if (touchedBatchIds.isNotEmpty()) {
                    val latestPrefs = preferencesDataStore.getPreferencesSnapshot()
                    val latestTasks = queueDataStore.getTasksSnapshot()
                    for (batchKey in touchedBatchIds) {
                        dispatchBatchIfRunnableDone(
                            batchKey = batchKey,
                            allTasks = latestTasks,
                            prefs = latestPrefs,
                            unmeteredWifiAvailable = unmeteredWifiAvailable
                        )
                    }
                }

                val remainingWifiTasks = queueDataStore.getTasksSnapshot().count { task ->
                    task.state == UploadState.QUEUED && UploadQuotaPolicy.requiresUnmeteredWifi(
                        policy = preferencesDataStore.getPreferencesSnapshot().networkPolicy,
                        totalBytes = task.totalBytes,
                        forceBypassWifiOnly = task.forceBypassWifiOnly
                    )
                }

                UploadQueueRunResult(
                    deliveredCount = deliveredCount,
                    failedCount = failedCount,
                    waitingWifiCount = remainingWifiTasks,
                    needsTransientRetry = needsTransientRetry,
                    permanentFailure = permanentFailure,
                    lastTargetAgent = lastTargetAgent
                )
            }
        } finally {
            leaseRelease()
        }
    }

    /**
     * Mengirim semua file `DELIVERED` pada [batchKey] sekaligus ke sesi `tmux` agen jika tidak ada lagi
     * file yang sedang aktif berjalan dalam batch tersebut (kecuali yang gagal permanen/menunggu Wi-Fi).
     */
    private suspend fun dispatchBatchIfRunnableDone(
        batchKey: String,
        allTasks: List<UploadTaskItem>,
        prefs: UploadPreferencesState,
        unmeteredWifiAvailable: Boolean
    ) {
        val batchItems = allTasks.filter { (it.batchId.ifBlank { it.taskId }) == batchKey }
        val hasPendingRunnable = batchItems.any { item ->
            when (item.state) {
                UploadState.PREPARING,
                UploadState.UPLOADING,
                UploadState.VERIFYING -> true
                UploadState.QUEUED -> unmeteredWifiAvailable || !UploadQuotaPolicy.requiresUnmeteredWifi(
                    policy = prefs.networkPolicy,
                    totalBytes = item.totalBytes,
                    forceBypassWifiOnly = item.forceBypassWifiOnly
                )
                else -> false
            }
        }
        if (hasPendingRunnable) return

        val readyToDeliver = batchItems.filter {
            it.state == UploadState.DELIVERED && it.remoteFinalPath.isNotBlank()
        }
        if (readyToDeliver.isEmpty()) return

        val groupedByAgent = readyToDeliver.groupBy { it.targetAgent }
        val knownStatuses = agentStatusProvider()
        for ((agent, items) in groupedByAgent) {
            val baseConfig = prefs.resolveForAgent(agent)
            val first = items.first()
            val effectiveConfig = baseConfig.copy(
                autoEnter = first.autoEnterOverride ?: baseConfig.autoEnter,
                wrapUntrustedNotice = first.wrapUntrustedNoticeOverride ?: baseConfig.wrapUntrustedNotice
            )
            val sharedCaption = items.firstNotNullOfOrNull { it.caption.takeIf { c -> c.isNotBlank() } }.orEmpty()
            val nameSummary = if (items.size == 1) first.originalName else "${items.size} berkas (${first.originalName}, ...)"
            val chatPaths = items.flatMap { item ->
                if (item.derivedArtifactPaths.isNotEmpty()) {
                    item.derivedArtifactPaths
                } else {
                    listOf(item.remoteFinalPath)
                }
            }

            val delivery = tmuxSender.sendUploadedFileToChat(
                sessionName = agent,
                remotePaths = chatPaths,
                originalName = nameSummary,
                caption = sharedCaption,
                config = effectiveConfig,
                currentAgentStatus = knownStatuses[agent]
            )

            val now = clockMs()
            val ids = items.map { it.taskId }.toSet()
            queueDataStore.updateTasksById(ids) { item ->
                if (delivery.status == ChatDeliveryStatus.FAILED) {
                    item.copy(
                        state = UploadState.DELIVERED,
                        chatDeliveryStatus = ChatDeliveryStatus.FAILED,
                        renderedPromptText = delivery.renderedText,
                        errorMessage = delivery.errorMessage,
                        updatedAtEpochMs = now
                    )
                } else {
                    item.copy(
                        state = UploadState.SENT_TO_CHAT,
                        chatDeliveryStatus = delivery.status,
                        renderedPromptText = delivery.renderedText,
                        heldReasonStatus = delivery.heldReasonStatus,
                        errorMessage = null,
                        errorCode = null,
                        updatedAtEpochMs = now
                    )
                }
            }
        }
    }

    private suspend fun runTaskCancellably(
        taskId: String,
        block: suspend () -> SingleUploadOutcome
    ): TaskRunResult = coroutineScope {
        var result: TaskRunResult = TaskRunResult.CancelledLocally
        val childJob = launch {
            result = TaskRunResult.Completed(block())
        }
        runningTaskJobs[taskId] = childJob
        try {
            childJob.join()
            if (childJob.isCancelled) TaskRunResult.CancelledLocally else result
        } finally {
            runningTaskJobs.remove(taskId, childJob)
        }
    }

    private suspend fun ensureSshReadyForTasks(tasks: List<UploadTaskItem>): SshReadyStatus {
        return when (val ready = sshReadyHelper.ensureReady()) {
            SshTransferReadyResult.Connected -> SshReadyStatus.CONNECTED
            is SshTransferReadyResult.TransientFailure -> SshReadyStatus.TRANSIENT_FAILURE
            is SshTransferReadyResult.PermanentFailure -> {
                markPermanentSshFailure(tasks, ready.reason)
                SshReadyStatus.PERMANENT_FAILURE
            }
        }
    }

    private suspend fun markPermanentSshFailure(tasks: List<UploadTaskItem>, reason: String) {
        val now = clockMs()
        for (t in tasks) {
            queueDataStore.upsertTask(
                t.copy(
                    state = UploadState.FAILED,
                    errorCode = UploadErrorCode.HOST_KEY_BLOCKED,
                    errorMessage = reason,
                    updatedAtEpochMs = now
                )
            )
        }
    }

    private sealed interface TaskRunResult {
        data class Completed(val outcome: SingleUploadOutcome) : TaskRunResult
        data object CancelledLocally : TaskRunResult
    }

    private enum class SshReadyStatus {
        CONNECTED,
        TRANSIENT_FAILURE,
        PERMANENT_FAILURE
    }

    companion object {
        private const val TAG = "UploadQueueProcessor"
        private const val SSH_CONNECT_WAIT_TIMEOUT_MS = 20_000L
        const val INDETERMINATE_PROGRESS_PERCENT = -1

        /**
         * Menentukan persentase progres notifikasi foreground: `-1` untuk mode *indeterminate*
         * (saat antre/mempersiapkan/verifikasi atau awal koneksi `0 B`), dan `1..100` saat transfer berjalan.
         */
        internal fun resolveNotificationPercent(item: UploadTaskItem): Int {
            return when (item.state) {
                UploadState.QUEUED,
                UploadState.PREPARING,
                UploadState.VERIFYING -> INDETERMINATE_PROGRESS_PERCENT
                UploadState.UPLOADING -> {
                    if (item.bytesSent <= 0L) {
                        INDETERMINATE_PROGRESS_PERCENT
                    } else {
                        (item.progressFraction * 100f).toInt().coerceIn(1, 100)
                    }
                }
                UploadState.DELIVERED,
                UploadState.SENT_TO_CHAT -> 100
                UploadState.FAILED,
                UploadState.CANCELLED -> (item.progressFraction * 100f).toInt().coerceIn(0, 100)
            }
        }
    }
}
