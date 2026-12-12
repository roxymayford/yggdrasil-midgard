package com.roxymayford.roxterm.widget

import android.content.Context
import android.content.SharedPreferences

/**
 * Implementasi [ScreenTimeStorage] berbasis [SharedPreferences] privat aplikasi
 * untuk menyimpan tanggal aktif (`YYYY-MM-DD`) dan akumulasi waktu foreground YGG harian.
 */
class SharedPreferencesScreenTimeStorage(
    context: Context
) : ScreenTimeStorage {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        RatatoskrWidgetStore.PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun readDateIso(): String = prefs.getString(KEY_SCREEN_TIME_DATE, "").orEmpty()

    override fun readAccumulatedMs(): Long = prefs.getLong(KEY_SCREEN_TIME_MS, 0L).coerceAtLeast(0L)

    override fun write(dateIso: String, accumulatedMs: Long) {
        prefs.edit()
            .putString(KEY_SCREEN_TIME_DATE, dateIso)
            .putLong(KEY_SCREEN_TIME_MS, accumulatedMs.coerceAtLeast(0L))
            .apply()
    }

    companion object {
        private const val KEY_SCREEN_TIME_DATE = "screen_time_date_iso"
        private const val KEY_SCREEN_TIME_MS = "screen_time_accumulated_ms"
    }
}

/**
 * Penyimpanan snapshot persisten thread-safe untuk widget home screen 2x2 Ratatoskr.
 */
class RatatoskrWidgetStore(
    context: Context
) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )
    private val lock = Any()

    /**
     * Membaca snapshot widget terbaru dari penyimpanan lokal.
     */
    fun readSnapshot(): RatatoskrWidgetSnapshot = synchronized(lock) {
        readLocked()
    }

    /**
     * Memperbarui jumlah agent aktif, agent bekerja, serta status SSH; mengembalikan `true` jika ada perubahan.
     */
    fun updateAgentStats(
        activeCount: Int,
        workingCount: Int,
        isConnected: Boolean,
        nowEpochMs: Long
    ): Boolean = synchronized(lock) {
        val current = readLocked()
        val safeActive = activeCount.coerceAtLeast(0)
        val safeWorking = workingCount.coerceAtLeast(0)
        if (current.activeAgentCount == safeActive &&
            current.workingAgentCount == safeWorking &&
            current.isSshConnected == isConnected
        ) {
            return@synchronized false
        }
        val next = current.copy(
            activeAgentCount = safeActive,
            workingAgentCount = safeWorking,
            isSshConnected = isConnected,
            updatedAtEpochMs = nowEpochMs
        )
        writeLocked(next)
        true
    }

    /**
     * Memperbarui jumlah task belum selesai, tugas jatuh tempo, dan level Butler; mengembalikan `true` jika berubah.
     */
    fun updateTaskStats(
        pendingCount: Int,
        overdueCount: Int,
        butlerLevel: Int,
        nowEpochMs: Long
    ): Boolean = synchronized(lock) {
        val current = readLocked()
        val safePending = pendingCount.coerceAtLeast(0)
        val safeOverdue = overdueCount.coerceAtLeast(0)
        val safeLevel = butlerLevel.coerceAtLeast(1)
        if (current.pendingTaskCount == safePending &&
            current.overdueTaskCount == safeOverdue &&
            current.butlerLevel == safeLevel
        ) {
            return@synchronized false
        }
        val next = current.copy(
            pendingTaskCount = safePending,
            overdueTaskCount = safeOverdue,
            butlerLevel = safeLevel,
            updatedAtEpochMs = nowEpochMs
        )
        writeLocked(next)
        true
    }

    /**
     * Memperbarui nama tampilan Tuan/pengguna pada sapaan bubble; mengembalikan `true` jika berubah.
     */
    fun updateUserName(userName: String): Boolean = synchronized(lock) {
        val current = readLocked()
        val clean = userName.trim().ifEmpty { RatatoskrWidgetSnapshot.DEFAULT_USER_NAME }
        if (current.userName == clean) {
            return@synchronized false
        }
        writeLocked(current.copy(userName = clean))
        true
    }

    /**
     * Menyimpan akumulasi screen time YGG hari ini dalam milidetik; mengembalikan `true` jika berubah.
     */
    fun updateScreenTime(todayMs: Long, nowEpochMs: Long): Boolean = synchronized(lock) {
        val current = readLocked()
        val safeMs = todayMs.coerceAtLeast(0L)
        if (current.todayScreenTimeMs == safeMs) {
            return@synchronized false
        }
        writeLocked(
            current.copy(
                todayScreenTimeMs = safeMs,
                updatedAtEpochMs = nowEpochMs
            )
        )
        true
    }

    /**
     * Memajukan slide bubble ke mode berikutnya secara siklis dan mengembalikan snapshot terbaru.
     */
    fun advanceSlide(nowEpochMs: Long): RatatoskrWidgetSnapshot = synchronized(lock) {
        val current = readLocked()
        val nextSlide = RatatoskrBubbleSlide.fromIndex(current.slideIndex).next()
        val updated = current.copy(
            slideIndex = nextSlide.index,
            updatedAtEpochMs = nowEpochMs
        )
        writeLocked(updated)
        updated
    }

    private fun readLocked(): RatatoskrWidgetSnapshot {
        val storedName = prefs.getString(KEY_USER_NAME, RatatoskrWidgetSnapshot.DEFAULT_USER_NAME)
            ?.trim()
            ?.ifEmpty { RatatoskrWidgetSnapshot.DEFAULT_USER_NAME }
            ?: RatatoskrWidgetSnapshot.DEFAULT_USER_NAME
        return RatatoskrWidgetSnapshot(
            userName = storedName,
            activeAgentCount = prefs.getInt(KEY_ACTIVE_AGENTS, 0).coerceAtLeast(0),
            workingAgentCount = prefs.getInt(KEY_WORKING_AGENTS, 0).coerceAtLeast(0),
            pendingTaskCount = prefs.getInt(KEY_PENDING_TASKS, 0).coerceAtLeast(0),
            overdueTaskCount = prefs.getInt(KEY_OVERDUE_TASKS, 0).coerceAtLeast(0),
            todayScreenTimeMs = prefs.getLong(KEY_TODAY_SCREEN_TIME_MS, 0L).coerceAtLeast(0L),
            isSshConnected = prefs.getBoolean(KEY_SSH_CONNECTED, false),
            butlerLevel = prefs.getInt(KEY_BUTLER_LEVEL, 1).coerceAtLeast(1),
            slideIndex = RatatoskrBubbleSlide.fromIndex(prefs.getInt(KEY_SLIDE_INDEX, 0)).index,
            updatedAtEpochMs = prefs.getLong(KEY_UPDATED_AT_MS, 0L)
        )
    }

    private fun writeLocked(snapshot: RatatoskrWidgetSnapshot) {
        prefs.edit()
            .putString(KEY_USER_NAME, snapshot.userName)
            .putInt(KEY_ACTIVE_AGENTS, snapshot.activeAgentCount)
            .putInt(KEY_WORKING_AGENTS, snapshot.workingAgentCount)
            .putInt(KEY_PENDING_TASKS, snapshot.pendingTaskCount)
            .putInt(KEY_OVERDUE_TASKS, snapshot.overdueTaskCount)
            .putLong(KEY_TODAY_SCREEN_TIME_MS, snapshot.todayScreenTimeMs)
            .putBoolean(KEY_SSH_CONNECTED, snapshot.isSshConnected)
            .putInt(KEY_BUTLER_LEVEL, snapshot.butlerLevel)
            .putInt(KEY_SLIDE_INDEX, snapshot.slideIndex)
            .putLong(KEY_UPDATED_AT_MS, snapshot.updatedAtEpochMs)
            .apply()
    }

    companion object {
        const val PREFS_NAME = "roxterm_ratatoskr_widget"

        private const val KEY_USER_NAME = "widget_user_name"
        private const val KEY_ACTIVE_AGENTS = "widget_active_agents"
        private const val KEY_WORKING_AGENTS = "widget_working_agents"
        private const val KEY_PENDING_TASKS = "widget_pending_tasks"
        private const val KEY_OVERDUE_TASKS = "widget_overdue_tasks"
        private const val KEY_TODAY_SCREEN_TIME_MS = "widget_today_screen_time_ms"
        private const val KEY_SSH_CONNECTED = "widget_ssh_connected"
        private const val KEY_BUTLER_LEVEL = "widget_butler_level"
        private const val KEY_SLIDE_INDEX = "widget_slide_index"
        private const val KEY_UPDATED_AT_MS = "widget_updated_at_ms"
    }
}
