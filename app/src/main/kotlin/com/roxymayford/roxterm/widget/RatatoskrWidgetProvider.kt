package com.roxymayford.roxterm.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.ButlerTodoLogic
import com.roxymayford.roxterm.ui.navigation.AppDependencies
import com.roxymayford.roxterm.ui.world.PlayerNamePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Provider `AppWidgetProvider` untuk widget pet Ratatoskr 2x2 di home screen Android.
 * Mendukung pergantian pesan bubble interaktif, penyegaran otomatis periodik, dan peluncuran cepat ke YGG.
 */
class RatatoskrWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        RatatoskrWidgetUpdater.schedulePeriodicRefresh(context)
    }

    override fun onDisabled(context: Context) {
        RatatoskrWidgetUpdater.cancelPeriodicRefresh(context)
        super.onDisabled(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        val appContext = context.applicationContext
        val deps = AppDependencies.getInstance(appContext)
        val nowMs = System.currentTimeMillis()
        val todayScreenTimeMs = deps.yggScreenTimeTracker.flushAndReadTodayMs()
        deps.ratatoskrWidgetStore.updateScreenTime(todayScreenTimeMs, nowMs)
        RatatoskrWidgetUpdater.updateAllWidgets(
            context = appContext,
            snapshot = deps.ratatoskrWidgetStore.readSnapshot(),
            targetIds = appWidgetIds
        )
        refreshFromRepositoriesAsync(appContext, deps, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action != ACTION_NEXT_BUBBLE && action != ACTION_REFRESH) {
            return
        }
        val appContext = context.applicationContext
        val deps = AppDependencies.getInstance(appContext)
        val nowMs = System.currentTimeMillis()
        val todayScreenTimeMs = deps.yggScreenTimeTracker.flushAndReadTodayMs()
        deps.ratatoskrWidgetStore.updateScreenTime(todayScreenTimeMs, nowMs)

        if (action == ACTION_NEXT_BUBBLE) {
            RatatoskrWidgetUpdater.showNextSlide(appContext)
            return
        }

        RatatoskrWidgetUpdater.updateAllWidgets(appContext, deps.ratatoskrWidgetStore.readSnapshot())
        refreshFromRepositoriesAsync(appContext, deps, targetIds = null)
    }

    private fun refreshFromRepositoriesAsync(
        appContext: Context,
        deps: AppDependencies,
        targetIds: IntArray?
    ) {
        val pendingResult = goAsync() ?: return
        val scope = CoroutineScope(SupervisorJob() + deps.dispatchers.io)
        scope.launch {
            try {
                val completed = withTimeoutOrNull(ASYNC_REFRESH_TIMEOUT_MS) {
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
                    RatatoskrWidgetUpdater.updateAllWidgets(
                        context = appContext,
                        snapshot = deps.ratatoskrWidgetStore.readSnapshot(),
                        targetIds = targetIds
                    )
                }
                if (completed == null) {
                    SafeLogger.w(TAG, "Timed out async Ratatoskr widget refresh")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed async Ratatoskr widget refresh", e)
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    companion object {
        private const val TAG = "RatatoskrWidgetProvider"
        private const val ASYNC_REFRESH_TIMEOUT_MS = 8_000L

        const val ACTION_NEXT_BUBBLE = "com.roxymayford.roxterm.widget.ACTION_NEXT_BUBBLE"
        const val ACTION_REFRESH = "com.roxymayford.roxterm.widget.ACTION_REFRESH"
    }
}
