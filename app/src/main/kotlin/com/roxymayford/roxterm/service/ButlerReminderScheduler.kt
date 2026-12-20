package com.roxymayford.roxterm.service

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.ButlerDailyBriefingSettings
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.domain.model.ButlerTodoLogic
import com.roxymayford.roxterm.domain.repository.ButlerRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

/**
 * Penjadwal WorkManager dan pengirim pengingat jatuh tempo serta ringkasan harian (*Daily Briefing*)
 * untuk tugas Butler kerajaan.
 */
class ButlerReminderScheduler(
    context: Context,
    private val repository: ButlerRepository,
    private val workManagerProvider: (() -> WorkManager)? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val onNotifyItem: (ButlerTodoItem) -> Unit = { item ->
        ButlerReminderNotificationHelper.showDueReminder(context.applicationContext, item)
    }
) {
    private val appContext = context.applicationContext
    private val syncMutex = Mutex()

    /**
     * Mengirim notifikasi untuk semua tugas jatuh tempo yang belum ternotifikasi, lalu menjadwalkan
     * ulang `WorkManager` untuk pengingat terdekat berikutnya.
     */
    suspend fun syncScheduleAndDeliverDue() = syncMutex.withLock {
        val now = clockMs()
        deliverDueLocked(now)
        scheduleNextLocked(now)
    }

    /**
     * Pemeriksaan ringan untuk dipanggil periodik oleh [RoxTermConnectionService]: hanya menyentuh
     * penjadwal `WorkManager` jika ada pengingat yang baru saja jatuh tempo dan terkirim.
     */
    suspend fun checkAndNotifyDueOnly() = syncMutex.withLock {
        val now = clockMs()
        val notifiedAny = deliverDueLocked(now)
        if (notifiedAny) {
            scheduleNextLocked(now)
        }
    }

    /**
     * Menjadwalkan atau membatalkan pekerja periodik 24 jam (*Daily Briefing*) sesuai preferensi user.
     */
    suspend fun syncDailyBriefingSchedule(settings: ButlerDailyBriefingSettings? = null) = syncMutex.withLock {
        val resolved = settings ?: repository.getBriefingSettingsSnapshot()
        val wm = resolveWorkManager() ?: return@withLock
        if (!resolved.enabled) {
            wm.cancelUniqueWork(UNIQUE_DAILY_BRIEFING_WORK_NAME)
            SafeLogger.d(TAG, "Cancelled Butler daily briefing schedule")
            return@withLock
        }
        val initialDelayMs = ButlerTodoLogic.computeNextDailyBriefingDelayMs(
            nowEpochMs = clockMs(),
            hour = resolved.hour,
            minute = resolved.minute
        )
        val request = PeriodicWorkRequestBuilder<ButlerDailyBriefingWorker>(24L, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .addTag(DAILY_BRIEFING_WORK_TAG)
            .build()
        wm.enqueueUniquePeriodicWork(
            UNIQUE_DAILY_BRIEFING_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
        SafeLogger.d(TAG, "Scheduled Butler daily briefing in ${initialDelayMs}ms")
    }

    private suspend fun deliverDueLocked(nowEpochMs: Long): Boolean {
        val dueItems = repository.getDueItemsNeedingNotification(nowEpochMs)
        if (dueItems.isEmpty()) {
            return false
        }
        for (item in dueItems) {
            onNotifyItem(item)
        }
        repository.markReminderNotified(dueItems.map { it.id }, nowEpochMs)
        return true
    }

    private suspend fun scheduleNextLocked(nowEpochMs: Long) {
        val snapshot = repository.getTodosSnapshot()
        val nextDueTimeMs = nextScheduledReminderMs(snapshot, nowEpochMs)

        val wm = resolveWorkManager() ?: return
        if (nextDueTimeMs == null) {
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        val delayMs = (nextDueTimeMs - nowEpochMs).coerceAtLeast(MIN_DELAY_MS)
        val request = OneTimeWorkRequestBuilder<ButlerReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .addTag(WORK_TAG)
            .build()
        wm.enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
        SafeLogger.d(TAG, "Scheduled next Butler reminder check in ${delayMs}ms")
    }

    private fun resolveWorkManager(): WorkManager? {
        return try {
            workManagerProvider?.invoke() ?: WorkManager.getInstance(appContext)
        } catch (e: IllegalStateException) {
            SafeLogger.w(TAG, "WorkManager unavailable while syncing Butler reminders", e)
            null
        }
    }

    companion object {
        private const val TAG = "ButlerReminderScheduler"
        const val UNIQUE_WORK_NAME = "roxterm_butler_next_reminder"
        const val WORK_TAG = "roxterm_butler_reminder_work"
        const val UNIQUE_DAILY_BRIEFING_WORK_NAME = "roxterm_butler_daily_briefing"
        const val DAILY_BRIEFING_WORK_TAG = "roxterm_butler_daily_briefing_work"
        private const val MIN_DELAY_MS = 1_000L

        internal fun nextScheduledReminderMs(
            items: List<ButlerTodoItem>,
            nowEpochMs: Long
        ): Long? = items
            .asSequence()
            .filter { !it.completed && it.dueAtEpochMs != null && it.dueAtEpochMs > nowEpochMs }
            .filter { item ->
                val notifiedAt = item.lastNotifiedDueAtMs
                val due = item.dueAtEpochMs ?: return@filter false
                notifiedAt == null || notifiedAt < due
            }
            .mapNotNull { it.dueAtEpochMs }
            .minOrNull()
    }
}
