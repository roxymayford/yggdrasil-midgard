package com.roxymayford.roxterm.domain.repository

import com.roxymayford.roxterm.domain.model.ButlerBackupBundle
import com.roxymayford.roxterm.domain.model.ButlerCompletionOutcome
import com.roxymayford.roxterm.domain.model.ButlerDailyBriefingSettings
import com.roxymayford.roxterm.domain.model.ButlerGamificationStats
import com.roxymayford.roxterm.domain.model.ButlerImportMode
import com.roxymayford.roxterm.domain.model.ButlerImportSummary
import com.roxymayford.roxterm.domain.model.ButlerTaskStatus
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import kotlinx.coroutines.flow.Flow

/**
 * Kontrak repositori persisten offline-first untuk To-Do, antrean agent, gamifikasi XP/Gems/Streak,
 * pengaturan ringkasan harian, serta impor/ekspor cadangan Butler kerajaan.
 */
interface ButlerRepository {

    val todosFlow: Flow<List<ButlerTodoItem>>

    val statsFlow: Flow<ButlerGamificationStats>

    val briefingSettingsFlow: Flow<ButlerDailyBriefingSettings>

    val lastServerSyncEpochMsFlow: Flow<Long?>

    suspend fun getTodosSnapshot(): List<ButlerTodoItem>

    suspend fun getStatsSnapshot(): ButlerGamificationStats

    suspend fun getBriefingSettingsSnapshot(): ButlerDailyBriefingSettings

    suspend fun upsertTodo(item: ButlerTodoItem)

    suspend fun setCompletedWithReward(
        id: String,
        completed: Boolean,
        nowEpochMs: Long
    ): ButlerCompletionOutcome?

    suspend fun snoozeTodo(
        id: String,
        newDueAtEpochMs: Long,
        nowEpochMs: Long = newDueAtEpochMs
    ): ButlerTodoItem?

    suspend fun markReminderNotified(ids: Collection<String>, notifiedAtEpochMs: Long)

    suspend fun updateTaskExecutionState(
        id: String,
        taskStatus: ButlerTaskStatus,
        dispatchedAtEpochMs: Long? = null,
        queuePosition: Int? = null,
        agentObservedWorking: Boolean? = null,
        updatedAtEpochMs: Long
    ): ButlerTodoItem?

    suspend fun enqueueForAgent(
        id: String,
        agentName: String,
        nowEpochMs: Long
    ): ButlerTodoItem?

    suspend fun cancelQueue(id: String, nowEpochMs: Long): ButlerTodoItem?

    suspend fun deleteTodo(id: String)

    suspend fun clearCompleted(): Int

    suspend fun getDueItemsNeedingNotification(nowEpochMs: Long): List<ButlerTodoItem>

    suspend fun updateBriefingSettings(settings: ButlerDailyBriefingSettings)

    suspend fun recordServerSyncTimestamp(syncedAtEpochMs: Long)

    suspend fun replaceOrMergeImport(
        bundle: ButlerBackupBundle,
        mode: ButlerImportMode,
        nowEpochMs: Long
    ): ButlerImportSummary
}
