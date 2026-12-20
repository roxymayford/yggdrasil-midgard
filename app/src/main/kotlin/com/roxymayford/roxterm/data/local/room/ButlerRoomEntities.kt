package com.roxymayford.roxterm.data.local.room

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.roxymayford.roxterm.domain.model.ButlerDailyBriefingSettings

/**
 * Entitas tabel SQLite Room `butler_todos` untuk menyimpan agenda To-Do, pengingat,
 * serta status orkestrasi & antrean per-agent dengan indeks kueri cepat.
 */
@Entity(
    tableName = "butler_todos",
    indices = [
        Index(value = ["completed", "dueAtEpochMs"]),
        Index(value = ["linkedAgent", "taskStatus", "queuePosition"])
    ]
)
data class ButlerTodoEntity(
    @PrimaryKey val id: String,
    val title: String,
    val notes: String = "",
    val priority: String = "NORMAL",
    val dueAtEpochMs: Long? = null,
    val completed: Boolean = false,
    val completedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = 0L,
    val linkedAgent: String? = null,
    val lastNotifiedDueAtMs: Long? = null,
    val taskStatus: String = "TODO",
    val dispatchedAtEpochMs: Long? = null,
    val queuePosition: Int? = null,
    val agentObservedWorking: Boolean = false,
    val rewardClaimed: Boolean = false,
    val updatedAtEpochMs: Long = 0L
)

/**
 * Entitas baris tunggal profil Butler untuk progres gamifikasi (XP/Gems/Streak),
 * jadwal ringkasan harian, stempel sync server SSH, dan status migrasi DataStore lama.
 */
@Entity(tableName = "butler_profile")
data class ButlerProfileEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val totalXp: Int = 0,
    val totalGems: Int = 0,
    val currentStreakDays: Int = 0,
    val bestStreakDays: Int = 0,
    val lastCompletionDateIso: String? = null,
    val totalCompletedEver: Int = 0,
    val lastCelebrationEpochMs: Long = 0L,
    val dailyBriefingEnabled: Boolean = true,
    val dailyBriefingHour: Int = ButlerDailyBriefingSettings.DEFAULT_BRIEFING_HOUR,
    val dailyBriefingMinute: Int = 0,
    val lastServerSyncEpochMs: Long? = null,
    val legacyMigrationDone: Boolean = false
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
