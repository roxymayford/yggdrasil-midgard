package com.roxymayford.roxterm.data.local.room

import com.roxymayford.roxterm.domain.model.ButlerDailyBriefingSettings
import com.roxymayford.roxterm.domain.model.ButlerGamificationStats
import com.roxymayford.roxterm.domain.model.ButlerTaskStatus
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.domain.model.TodoPriority

/**
 * Mengonversi baris tabel [ButlerTodoEntity] menjadi model domain [ButlerTodoItem]
 * dengan pemulihan enum yang toleran terhadap nilai tak dikenal.
 */
fun ButlerTodoEntity.toDomain(): ButlerTodoItem {
    val parsedPriority = TodoPriority.entries.firstOrNull { it.name == priority } ?: TodoPriority.NORMAL
    val parsedStatus = ButlerTaskStatus.entries.firstOrNull { it.name == taskStatus } ?: ButlerTaskStatus.TODO
    return ButlerTodoItem(
        id = id,
        title = title,
        notes = notes,
        priority = parsedPriority,
        dueAtEpochMs = dueAtEpochMs,
        completed = completed,
        completedAtEpochMs = completedAtEpochMs,
        createdAtEpochMs = createdAtEpochMs,
        linkedAgent = linkedAgent,
        lastNotifiedDueAtMs = lastNotifiedDueAtMs,
        taskStatus = if (completed) ButlerTaskStatus.DONE else parsedStatus,
        dispatchedAtEpochMs = dispatchedAtEpochMs,
        queuePosition = queuePosition,
        agentObservedWorking = agentObservedWorking,
        rewardClaimed = rewardClaimed,
        updatedAtEpochMs = updatedAtEpochMs
    )
}

/**
 * Mengonversi model domain [ButlerTodoItem] menjadi entitas Room [ButlerTodoEntity].
 */
fun ButlerTodoItem.toEntity(): ButlerTodoEntity {
    return ButlerTodoEntity(
        id = id,
        title = title,
        notes = notes,
        priority = priority.name,
        dueAtEpochMs = dueAtEpochMs,
        completed = completed,
        completedAtEpochMs = completedAtEpochMs,
        createdAtEpochMs = createdAtEpochMs,
        linkedAgent = linkedAgent,
        lastNotifiedDueAtMs = lastNotifiedDueAtMs,
        taskStatus = taskStatus.name,
        dispatchedAtEpochMs = dispatchedAtEpochMs,
        queuePosition = queuePosition,
        agentObservedWorking = agentObservedWorking,
        rewardClaimed = rewardClaimed,
        updatedAtEpochMs = updatedAtEpochMs
    )
}

/**
 * Mengekstrak statistik gamifikasi [ButlerGamificationStats] dari baris profil Butler.
 */
fun ButlerProfileEntity.toStats(): ButlerGamificationStats {
    return ButlerGamificationStats(
        totalXp = totalXp.coerceAtLeast(0),
        totalGems = totalGems.coerceAtLeast(0),
        currentStreakDays = currentStreakDays.coerceAtLeast(0),
        bestStreakDays = bestStreakDays.coerceAtLeast(0),
        lastCompletionDateIso = lastCompletionDateIso,
        totalCompletedEver = totalCompletedEver.coerceAtLeast(0),
        lastCelebrationEpochMs = lastCelebrationEpochMs.coerceAtLeast(0L)
    )
}

/**
 * Mengekstrak pengaturan jadwal ringkasan harian [ButlerDailyBriefingSettings] dari baris profil Butler.
 */
fun ButlerProfileEntity.toBriefingSettings(): ButlerDailyBriefingSettings {
    return ButlerDailyBriefingSettings(
        enabled = dailyBriefingEnabled,
        hour = dailyBriefingHour.coerceIn(0, 23),
        minute = dailyBriefingMinute.coerceIn(0, 59)
    )
}

/**
 * Mengembalikan salinan [ButlerProfileEntity] dengan nilai statistik gamifikasi terbaru.
 */
fun ButlerProfileEntity.withStats(stats: ButlerGamificationStats): ButlerProfileEntity {
    return copy(
        totalXp = stats.totalXp.coerceAtLeast(0),
        totalGems = stats.totalGems.coerceAtLeast(0),
        currentStreakDays = stats.currentStreakDays.coerceAtLeast(0),
        bestStreakDays = stats.bestStreakDays.coerceAtLeast(0),
        lastCompletionDateIso = stats.lastCompletionDateIso,
        totalCompletedEver = stats.totalCompletedEver.coerceAtLeast(0),
        lastCelebrationEpochMs = stats.lastCelebrationEpochMs.coerceAtLeast(0L)
    )
}

/**
 * Mengembalikan salinan [ButlerProfileEntity] dengan pengaturan ringkasan harian terbaru.
 */
fun ButlerProfileEntity.withBriefingSettings(settings: ButlerDailyBriefingSettings): ButlerProfileEntity {
    return copy(
        dailyBriefingEnabled = settings.enabled,
        dailyBriefingHour = settings.hour.coerceIn(0, 23),
        dailyBriefingMinute = settings.minute.coerceIn(0, 59)
    )
}
