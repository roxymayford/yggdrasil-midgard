package com.roxymayford.roxterm.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.navigation.AppDependencies
import kotlinx.coroutines.CancellationException

/**
 * Worker latar belakang `WorkManager` untuk memicu notifikasi pengingat tugas Butler
 * walaupun aplikasi tidak sedang berada di layar depan.
 */
class ButlerReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val deps = AppDependencies.getInstance(applicationContext)
        return try {
            deps.butlerReminderScheduler.syncScheduleAndDeliverDue()
            Result.success()
        } catch (e: CancellationException) {
            SafeLogger.i(TAG, "ButlerReminderWorker cancelled")
            throw e
        } catch (e: Exception) {
            SafeLogger.w(TAG, "ButlerReminderWorker failed; scheduling retry", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "ButlerReminderWorker"
    }
}
