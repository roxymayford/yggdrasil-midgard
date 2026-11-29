package com.roxymayford.roxterm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.ButlerTaskStatus
import com.roxymayford.roxterm.domain.model.ButlerTodoLogic
import com.roxymayford.roxterm.ui.navigation.AppDependencies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Penerima aksi tombol cepat (`Selesai`, `Belum`, dan `+15 menit`) dari notifikasi pengingat
 * & pemantauan agen Royal Butler.
 */
class ButlerReminderActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val todoId = intent.getStringExtra(ButlerReminderNotificationHelper.EXTRA_TODO_ID)
        if (todoId.isNullOrBlank()) {
            return
        }

        val appContext = context.applicationContext
        ButlerReminderNotificationHelper.cancelNotification(appContext, todoId)

        val pendingResult = goAsync()
        val deps = AppDependencies.getInstance(appContext)
        deps.appScope.launch {
            try {
                val now = System.currentTimeMillis()
                when (action) {
                    ButlerReminderNotificationHelper.ACTION_MARK_DONE -> {
                        deps.butlerRepository.setCompletedWithReward(
                            id = todoId,
                            completed = true,
                            nowEpochMs = now
                        )
                    }
                    ButlerReminderNotificationHelper.ACTION_SNOOZE_15M -> {
                        deps.butlerRepository.snoozeTodo(
                            id = todoId,
                            newDueAtEpochMs = now + ButlerTodoLogic.SNOOZE_15_MIN_MS,
                            nowEpochMs = now
                        )
                    }
                    ButlerReminderNotificationHelper.ACTION_KEEP_ACTIVE -> {
                        deps.butlerRepository.updateTaskExecutionState(
                            id = todoId,
                            taskStatus = ButlerTaskStatus.TODO,
                            queuePosition = null,
                            agentObservedWorking = false,
                            updatedAtEpochMs = now
                        )
                    }
                }
                deps.butlerReminderScheduler.syncScheduleAndDeliverDue()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed handling Butler notification action=$action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ButlerReminderReceiver"
    }
}
