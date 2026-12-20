package com.roxymayford.roxterm.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.data.upload.UploadQueueProcessor
import com.roxymayford.roxterm.ui.navigation.AppDependencies
import kotlinx.coroutines.CancellationException

/**
 * Worker latar belakang WorkManager untuk mengeksekusi antrean SFTP lewat layanan latar depan
 * `FOREGROUND_SERVICE_TYPE_DATA_SYNC` sehingga transfer file besar tetap berjalan saat layar
 * dimatikan atau aplikasi diminimalkan.
 */
class UploadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val hintAgent = inputData.getString(KEY_HINT_AGENT).orEmpty().ifBlank { "agent" }
        return UploadNotificationHelper.buildForegroundInfo(
            context = applicationContext,
            targetAgent = hintAgent,
            currentIndex = 1,
            totalCount = 1,
            percent = UploadNotificationHelper.INDETERMINATE_PROGRESS
        )
    }

    override suspend fun doWork(): Result {
        val requireUnmetered = inputData.getBoolean(KEY_REQUIRE_UNMETERED, false)
        val processor: UploadQueueProcessor = testProcessorProvider?.invoke(applicationContext)
            ?: AppDependencies.getInstance(applicationContext).uploadQueueProcessor

        if (!processor.hasEligibleTasks(unmeteredWifiAvailable = requireUnmetered)) {
            SafeLogger.d(TAG, "No eligible upload tasks for unmetered=$requireUnmetered; exiting cleanly")
            return Result.success()
        }

        try {
            setForeground(
                UploadNotificationHelper.buildForegroundInfo(
                    context = applicationContext,
                    targetAgent = inputData.getString(KEY_HINT_AGENT).orEmpty().ifBlank { "agent" },
                    currentIndex = 1,
                    totalCount = 1,
                    percent = UploadNotificationHelper.INDETERMINATE_PROGRESS
                )
            )
        } catch (ise: IllegalStateException) {
            SafeLogger.w(TAG, "Foreground promotion skipped by OS policy; continuing worker", ise)
        }

        return try {
            val outcome = processor.processEligibleTasks(
                unmeteredWifiAvailable = requireUnmetered,
                onProgressUpdate = { targetAgent, index, total, percent ->
                    runCatching {
                        setForeground(
                            UploadNotificationHelper.buildForegroundInfo(
                                context = applicationContext,
                                targetAgent = targetAgent,
                                currentIndex = index,
                                totalCount = total,
                                percent = percent
                            )
                        )
                    }
                }
            )

            UploadNotificationHelper.notifySummaryResult(
                context = applicationContext,
                targetAgentLabel = outcome.lastTargetAgent,
                deliveredCount = outcome.deliveredCount,
                failedCount = outcome.failedCount,
                waitingWifiCount = outcome.waitingWifiCount
            )

            when {
                outcome.needsTransientRetry -> Result.retry()
                outcome.permanentFailure && outcome.deliveredCount == 0 -> Result.failure()
                else -> Result.success()
            }
        } catch (ce: CancellationException) {
            SafeLogger.i(TAG, "UploadWorker cancelled by WorkManager")
            throw ce
        } catch (e: Exception) {
            SafeLogger.w(TAG, "Unexpected UploadWorker error", e)
            Result.retry()
        }
    }

    companion object {
        const val KEY_REQUIRE_UNMETERED = "require_unmetered"
        const val KEY_HINT_AGENT = "hint_agent"
        const val UNIQUE_WORK_CONNECTED = "roxterm_upload_queue_connected"
        const val UNIQUE_WORK_UNMETERED = "roxterm_upload_queue_wifi"
        private const val TAG = "UploadWorker"

        @Volatile
        internal var testProcessorProvider: ((Context) -> UploadQueueProcessor)? = null
    }
}
