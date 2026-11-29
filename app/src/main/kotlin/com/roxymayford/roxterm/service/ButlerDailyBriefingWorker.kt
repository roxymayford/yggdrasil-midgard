package com.roxymayford.roxterm.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.ButlerTodoLogic
import com.roxymayford.roxterm.ui.navigation.AppDependencies
import kotlinx.coroutines.CancellationException

/**
 * Worker latar belakang periodik (`WorkManager`) untuk mengirim ringkasan harian (*Daily Briefing*)
 * pagi milik Royal Butler.
 */
class ButlerDailyBriefingWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val deps = AppDependencies.getInstance(applicationContext)
        return try {
            val settings = deps.butlerRepository.getBriefingSettingsSnapshot()
            if (settings.enabled) {
                val items = deps.butlerRepository.getTodosSnapshot()
                val stats = deps.butlerRepository.getStatsSnapshot()
                val payload = ButlerTodoLogic.buildDailyBriefing(
                    items = items,
                    stats = stats,
                    nowEpochMs = System.currentTimeMillis()
                )
                ButlerReminderNotificationHelper.showDailyBriefing(
                    context = applicationContext,
                    title = payload.title,
                    body = payload.body
                )
            }
            Result.success()
        } catch (e: CancellationException) {
            SafeLogger.i(TAG, "ButlerDailyBriefingWorker cancelled")
            throw e
        } catch (e: Exception) {
            SafeLogger.w(TAG, "ButlerDailyBriefingWorker failed; scheduling retry", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "ButlerDailyBriefingWorker"
    }
}
