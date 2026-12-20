package com.roxymayford.roxterm.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.ButlerTodoLogic
import com.roxymayford.roxterm.ui.navigation.AppDependencies
import com.roxymayford.roxterm.ui.world.PlayerNamePolicy
import kotlinx.coroutines.CancellationException

/**
 * Worker latar belakang berkala (`15 menit`) untuk menyinkronkan data task Ratatoskr,
 * mereset screen time harian saat pergantian hari, dan menggilir bubble pesan widget jika aktif.
 */
class RatatoskrWidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            if (!RatatoskrWidgetUpdater.hasActiveWidgets(applicationContext)) {
                RatatoskrWidgetUpdater.cancelPeriodicRefresh(applicationContext)
                return Result.success()
            }
            val deps = AppDependencies.getInstance(applicationContext)
            val nowMs = System.currentTimeMillis()
            val todos = deps.butlerRepository.getTodosSnapshot()
            val stats = deps.butlerRepository.getStatsSnapshot()
            val summary = ButlerTodoLogic.summarize(todos, nowMs, stats)
            deps.ratatoskrWidgetStore.updateTaskStats(
                pendingCount = summary.pendingCount,
                overdueCount = summary.overdueCount,
                butlerLevel = summary.level,
                nowEpochMs = nowMs
            )
            val resolvedName = PlayerNamePolicy.resolveDisplayName(
                customName = deps.customPlayerName.value,
                connectionState = deps.connectionStateMachine.state.value
            )
            deps.ratatoskrWidgetStore.updateUserName(resolvedName)
            val todayMs = deps.yggScreenTimeTracker.flushAndReadTodayMs()
            deps.ratatoskrWidgetStore.updateScreenTime(todayMs, nowMs)
            RatatoskrWidgetUpdater.updateAllWidgets(applicationContext, deps.ratatoskrWidgetStore.readSnapshot())
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLogger.w(TAG, "RatatoskrWidgetRefreshWorker failed", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "RatatoskrWidgetWorker"
    }
}
