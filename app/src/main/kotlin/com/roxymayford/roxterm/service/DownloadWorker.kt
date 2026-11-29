package com.roxymayford.roxterm.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.data.export.DownloadQueueProcessor
import com.roxymayford.roxterm.ui.navigation.AppDependencies
import kotlinx.coroutines.CancellationException

/**
 * Worker WorkManager berjenis `FOREGROUND_SERVICE_TYPE_DATA_SYNC` untuk mengeksekusi
 * antrean unduhan Outbox dan resume `.part` meskipun aplikasi diminimalkan atau layar mati.
 */
class DownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val hintAgent = inputData.getString(KEY_HINT_AGENT).orEmpty().ifBlank { "outbox" }
        return DownloadNotificationHelper.buildForegroundInfo(
            context = applicationContext,
            sourceAgent = hintAgent,
            currentIndex = 1,
            totalCount = 1,
            percent = 0
        )
    }

    override suspend fun doWork(): Result {
        val requireUnmetered = inputData.getBoolean(KEY_REQUIRE_UNMETERED, false)
        val processor: DownloadQueueProcessor = testProcessorProvider?.invoke(applicationContext)
            ?: AppDependencies.getInstance(applicationContext).downloadQueueProcessor

        if (!processor.hasEligibleTasks(unmeteredWifiAvailable = requireUnmetered)) {
            SafeLogger.d(TAG, "No eligible download tasks for unmetered=$requireUnmetered; exiting cleanly")
            return Result.success()
        }

        try {
            setForeground(
                DownloadNotificationHelper.buildForegroundInfo(
                    context = applicationContext,
                    sourceAgent = inputData.getString(KEY_HINT_AGENT).orEmpty().ifBlank { "outbox" },
                    currentIndex = 1,
                    totalCount = 1,
                    percent = 0
                )
            )
        } catch (ise: IllegalStateException) {
            SafeLogger.w(TAG, "Foreground promotion skipped by OS policy; continuing download worker", ise)
        }

        return try {
            val outcome = processor.processEligibleTasks(
                unmeteredWifiAvailable = requireUnmetered,
                onProgressUpdate = { agentLabel, index, total, percent ->
                    runCatching {
                        setForeground(
                            DownloadNotificationHelper.buildForegroundInfo(
                                context = applicationContext,
                                sourceAgent = agentLabel,
                                currentIndex = index,
                                totalCount = total,
                                percent = percent
                            )
                        )
                    }
                }
            )

            DownloadNotificationHelper.notifySummaryResult(
                context = applicationContext,
                sourceAgentLabel = outcome.lastSourceAgent,
                savedCount = outcome.savedCount,
                verifySkippedCount = outcome.verifySkippedCount,
                failedCount = outcome.failedCount,
                waitingWifiCount = outcome.waitingWifiCount
            )

            when {
                outcome.needsTransientRetry -> Result.retry()
                outcome.permanentFailure && outcome.savedCount == 0 -> Result.failure()
                else -> Result.success()
            }
        } catch (ce: CancellationException) {
            SafeLogger.i(TAG, "DownloadWorker cancelled by WorkManager")
            throw ce
        } catch (e: Exception) {
            SafeLogger.w(TAG, "Unexpected DownloadWorker error", e)
            Result.retry()
        }
    }

    companion object {
        const val KEY_REQUIRE_UNMETERED = "require_unmetered"
        const val KEY_HINT_AGENT = "hint_agent"
        const val UNIQUE_WORK_CONNECTED = "roxterm_download_queue_connected"
        const val UNIQUE_WORK_UNMETERED = "roxterm_download_queue_wifi"
        private const val TAG = "DownloadWorker"

        @Volatile
        internal var testProcessorProvider: ((Context) -> DownloadQueueProcessor)? = null
    }
}
