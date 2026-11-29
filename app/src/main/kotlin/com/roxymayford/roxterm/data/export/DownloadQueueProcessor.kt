package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.data.local.DownloadQueueDataStore
import com.roxymayford.roxterm.data.local.ExportPreferencesDataStore
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.data.ssh.SshTransferReadyHelper
import com.roxymayford.roxterm.data.ssh.SshTransferReadyResult
import com.roxymayford.roxterm.domain.model.DownloadErrorCode
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.model.DownloadState
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import com.roxymayford.roxterm.domain.model.DownloadVerificationStatus
import com.roxymayford.roxterm.domain.model.SingleDownloadOutcome
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.domain.repository.VaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Hasil agregat eksekusi antrean unduhan oleh [DownloadQueueProcessor] untuk menentukan
 * hasil [com.roxymayford.roxterm.service.DownloadWorker].
 */
data class DownloadQueueRunResult(
    val savedCount: Int = 0,
    val verifySkippedCount: Int = 0,
    val failedCount: Int = 0,
    val waitingWifiCount: Int = 0,
    val needsTransientRetry: Boolean = false,
    val permanentFailure: Boolean = false,
    val lastSourceAgent: String = "outbox"
)

/**
 * Mesin eksekutor antrean unduhan Outbox persisten di atas koneksi SSH tunggal, berbagi
 * [transferMutex] dan *active transfer lease* bersama antrean upload.
 */
class DownloadQueueProcessor(
    private val queueDataStore: DownloadQueueDataStore,
    private val preferencesDataStore: ExportPreferencesDataStore,
    private val singleDownloadRunner: SingleDownloadRunner,
    private val sshRepository: SshRepository,
    private val vaultRepository: VaultRepository,
    private val connectionStateMachine: ConnectionStateMachine,
    private val leaseAcquire: () -> Unit = {},
    private val leaseRelease: () -> Unit = {},
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val transferMutex: Mutex = Mutex(),
    private val remoteZipCleaner: (suspend (String) -> Unit)? = null
) {

    private val executionMutex = Mutex()
    private val runningTaskJobs = ConcurrentHashMap<String, Job>()
    private val sshReadyHelper = SshTransferReadyHelper(
        sshRepository = sshRepository,
        vaultRepository = vaultRepository,
        connectionStateMachine = connectionStateMachine,
        logTag = TAG
    )

    suspend fun hasEligibleTasks(unmeteredWifiAvailable: Boolean): Boolean {
        val prefs = preferencesDataStore.getPreferencesSnapshot()
        val tasks = queueDataStore.getTasksSnapshot()
        return tasks.any { task ->
            val runnable = task.state == DownloadState.QUEUED ||
                task.state == DownloadState.DOWNLOADING ||
                task.state == DownloadState.VERIFYING
            runnable && (
                unmeteredWifiAvailable || !DownloadQuotaPolicy.requiresUnmeteredWifi(
                    policy = prefs.networkPolicy,
                    totalBytes = task.totalBytes,
                    forceBypassWifiOnly = task.forceBypassWifiOnly
                )
                )
        }
    }

    fun cancelRunningTask(taskId: String) {
        runningTaskJobs[taskId]?.cancel()
    }

    suspend fun processEligibleTasks(
        unmeteredWifiAvailable: Boolean,
        onProgressUpdate: suspend (agentLabel: String, index: Int, total: Int, percent: Int) -> Unit = { _, _, _, _ -> }
    ): DownloadQueueRunResult = withContext(dispatchers.io) {
        leaseAcquire()
        try {
            executionMutex.withLock {
                queueDataStore.resetInterruptedActiveTasksToQueued(nowMs = clockMs())

                var savedCount = 0
                var verifySkippedCount = 0
                var failedCount = 0
                var needsTransientRetry = false
                var permanentFailure = false
                var lastSourceAgent = "outbox"

                while (true) {
                    val prefs = preferencesDataStore.getPreferencesSnapshot()
                    val queuedTasks = queueDataStore.getTasksSnapshot().filter { it.state == DownloadState.QUEUED }
                    val eligibleTasks = queuedTasks.filter { task ->
                        unmeteredWifiAvailable || !DownloadQuotaPolicy.requiresUnmeteredWifi(
                            policy = prefs.networkPolicy,
                            totalBytes = task.totalBytes,
                            forceBypassWifiOnly = task.forceBypassWifiOnly
                        )
                    }

                    for (waitingTask in queuedTasks) {
                        if (waitingTask !in eligibleTasks && waitingTask.errorMessage.isNullOrBlank()) {
                            queueDataStore.upsertTask(
                                waitingTask.copy(
                                    errorMessage = "Menunggu jaringan Wi-Fi sesuai kebijakan unduhan.",
                                    updatedAtEpochMs = clockMs()
                                )
                            )
                        }
                    }

                    if (eligibleTasks.isEmpty()) {
                        break
                    }

                    val targetTask = eligibleTasks.first()
                    lastSourceAgent = targetTask.agentSession?.takeIf { it.isNotBlank() } ?: "outbox"

                    when (val ready = sshReadyHelper.ensureReady()) {
                        SshTransferReadyResult.Connected -> Unit
                        is SshTransferReadyResult.TransientFailure -> {
                            for (t in eligibleTasks) {
                                val nextAttempt = t.retryAttempt + 1
                                if (nextAttempt >= DownloadQuotaPolicy.MAX_AUTO_RETRIES) {
                                    queueDataStore.upsertTask(
                                        t.copy(
                                            state = DownloadState.FAILED,
                                            retryAttempt = nextAttempt,
                                            errorCode = DownloadErrorCode.SSH_DISCONNECTED,
                                            errorMessage = "Koneksi SSH gagal tersambung setelah $nextAttempt percobaan.",
                                            updatedAtEpochMs = clockMs()
                                        )
                                    )
                                    failedCount += 1
                                } else {
                                    queueDataStore.upsertTask(
                                        t.copy(
                                            state = DownloadState.QUEUED,
                                            retryAttempt = nextAttempt,
                                            errorCode = DownloadErrorCode.SSH_DISCONNECTED,
                                            errorMessage = "Menunggu koneksi SSH (percobaan $nextAttempt/${DownloadQuotaPolicy.MAX_AUTO_RETRIES})...",
                                            updatedAtEpochMs = clockMs()
                                        )
                                    )
                                    needsTransientRetry = true
                                }
                            }
                            break
                        }
                        is SshTransferReadyResult.PermanentFailure -> {
                            val now = clockMs()
                            for (t in eligibleTasks) {
                                queueDataStore.upsertTask(
                                    t.copy(
                                        state = DownloadState.FAILED,
                                        errorCode = DownloadErrorCode.HOST_KEY_BLOCKED,
                                        errorMessage = ready.reason,
                                        updatedAtEpochMs = now
                                    )
                                )
                            }
                            failedCount += eligibleTasks.size
                            permanentFailure = true
                            break
                        }
                    }

                    val activeIndex = savedCount + failedCount + 1
                    val activeTotal = savedCount + failedCount + eligibleTasks.size
                    var lastReportedPct = -1

                    val outcome = runTaskCancellably(targetTask.taskId) {
                        transferMutex.withLock {
                            singleDownloadRunner.downloadSingleFile(
                                task = targetTask,
                                verifySha256 = prefs.verifySha256,
                                savePerAgentSubfolder = prefs.savePerAgentSubfolder,
                                onItemUpdated = { progressItem ->
                                    val pct = (progressItem.progressFraction * 100f).toInt().coerceIn(0, 100)
                                    if (pct != lastReportedPct &&
                                        (pct - lastReportedPct >= 5 || pct == 100 || pct == 0)
                                    ) {
                                        lastReportedPct = pct
                                        onProgressUpdate(lastSourceAgent, activeIndex, activeTotal, pct)
                                    }
                                    queueDataStore.upsertTask(progressItem)
                                }
                            )
                        }
                    }

                    when (outcome) {
                        is TaskRunResult.Completed -> when (val downloadOutcome = outcome.outcome) {
                            is SingleDownloadOutcome.Saved -> {
                                queueDataStore.upsertTask(downloadOutcome.item)
                                cleanupRemoteZipIfNeeded(downloadOutcome.item)
                                savedCount += 1
                                if (downloadOutcome.item.verificationStatus == DownloadVerificationStatus.VERIFY_SKIPPED) {
                                    verifySkippedCount += 1
                                }
                            }
                            is SingleDownloadOutcome.Cancelled -> {
                                runCatching { File(targetTask.localPartPath).delete() }
                                queueDataStore.upsertTask(downloadOutcome.item)
                                cleanupRemoteZipIfNeeded(downloadOutcome.item)
                            }
                            is SingleDownloadOutcome.Failed -> {
                                if (!downloadOutcome.isTransient) {
                                    queueDataStore.upsertTask(downloadOutcome.item)
                                    cleanupRemoteZipIfNeeded(downloadOutcome.item)
                                    failedCount += 1
                                } else {
                                    val nextAttempt = targetTask.retryAttempt + 1
                                    if (nextAttempt >= DownloadQuotaPolicy.MAX_AUTO_RETRIES) {
                                        val exhaustedItem = downloadOutcome.item.copy(
                                            state = DownloadState.FAILED,
                                            retryAttempt = nextAttempt,
                                            errorMessage = "${downloadOutcome.item.errorMessage ?: "Unduhan terputus"} (batas ${DownloadQuotaPolicy.MAX_AUTO_RETRIES}x percobaan otomatis tercapai)."
                                        )
                                        queueDataStore.upsertTask(exhaustedItem)
                                        cleanupRemoteZipIfNeeded(exhaustedItem)
                                        failedCount += 1
                                    } else {
                                        // Pertahankan file .part agar percobaan retry melanjutkan dari offset terakhir.
                                        queueDataStore.upsertTask(
                                            downloadOutcome.item.copy(
                                                state = DownloadState.QUEUED,
                                                retryAttempt = nextAttempt,
                                                errorMessage = "Koneksi terputus (percobaan $nextAttempt/${DownloadQuotaPolicy.MAX_AUTO_RETRIES}), melanjutkan dari posisi .part..."
                                            )
                                        )
                                        needsTransientRetry = true
                                        break
                                    }
                                }
                            }
                        }
                        TaskRunResult.CancelledLocally -> {
                            runCatching { File(targetTask.localPartPath).delete() }
                            queueDataStore.markCancelled(targetTask.taskId, nowMs = clockMs())
                            cleanupRemoteZipIfNeeded(targetTask)
                        }
                    }
                }

                val latestPrefs = preferencesDataStore.getPreferencesSnapshot()
                val waitingWifiCount = queueDataStore.getTasksSnapshot().count { task ->
                    task.state == DownloadState.QUEUED && DownloadQuotaPolicy.requiresUnmeteredWifi(
                        policy = latestPrefs.networkPolicy,
                        totalBytes = task.totalBytes,
                        forceBypassWifiOnly = task.forceBypassWifiOnly
                    )
                }

                DownloadQueueRunResult(
                    savedCount = savedCount,
                    verifySkippedCount = verifySkippedCount,
                    failedCount = failedCount,
                    waitingWifiCount = waitingWifiCount,
                    needsTransientRetry = needsTransientRetry,
                    permanentFailure = permanentFailure,
                    lastSourceAgent = lastSourceAgent
                )
            }
        } finally {
            leaseRelease()
        }
    }

    private suspend fun cleanupRemoteZipIfNeeded(item: DownloadTaskItem) {
        if (!item.deleteRemoteAfterDownload) return
        val cleaner = remoteZipCleaner ?: return
        try {
            cleaner(item.remotePath)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            SafeLogger.w(TAG, "Best-effort temp ZIP cleanup failed (2h server TTL will prune)", e)
        }
    }

    private suspend fun runTaskCancellably(
        taskId: String,
        block: suspend () -> SingleDownloadOutcome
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

    private sealed interface TaskRunResult {
        data class Completed(val outcome: SingleDownloadOutcome) : TaskRunResult
        data object CancelledLocally : TaskRunResult
    }

    private companion object {
        const val TAG = "DownloadQueueProcessor"
    }
}
