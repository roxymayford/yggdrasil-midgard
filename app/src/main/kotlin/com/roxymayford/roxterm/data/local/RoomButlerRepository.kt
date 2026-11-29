package com.roxymayford.roxterm.data.local

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.data.local.room.ButlerDatabase
import com.roxymayford.roxterm.data.local.room.ButlerProfileDao
import com.roxymayford.roxterm.data.local.room.ButlerProfileEntity
import com.roxymayford.roxterm.data.local.room.ButlerTodoDao
import com.roxymayford.roxterm.data.local.room.toBriefingSettings
import com.roxymayford.roxterm.data.local.room.toDomain
import com.roxymayford.roxterm.data.local.room.toEntity
import com.roxymayford.roxterm.data.local.room.toStats
import com.roxymayford.roxterm.data.local.room.withBriefingSettings
import com.roxymayford.roxterm.data.local.room.withStats
import com.roxymayford.roxterm.domain.model.ButlerBackupBundle
import com.roxymayford.roxterm.domain.model.ButlerBackupCodec
import com.roxymayford.roxterm.domain.model.ButlerCompletionOutcome
import com.roxymayford.roxterm.domain.model.ButlerDailyBriefingSettings
import com.roxymayford.roxterm.domain.model.ButlerGamificationStats
import com.roxymayford.roxterm.domain.model.ButlerImportMode
import com.roxymayford.roxterm.domain.model.ButlerImportSummary
import com.roxymayford.roxterm.domain.model.ButlerRewardGrant
import com.roxymayford.roxterm.domain.model.ButlerTaskStatus
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.domain.model.ButlerTodoLogic
import com.roxymayford.roxterm.domain.repository.ButlerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Implementasi [ButlerRepository] berbasis Room SQLite lengkap dengan migrasi satu kali dari
 * [ButlerTodoDataStore] lama, pembaruan hadiah XP/Gems/Streak atomik, antrean agent per sesi,
 * dan impor/ekspor JSON.
 */
class RoomButlerRepository(
    private val todoDao: ButlerTodoDao,
    private val profileDao: ButlerProfileDao,
    private val legacyDataStore: ButlerTodoDataStore? = null,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }
) : ButlerRepository {

    constructor(
        database: ButlerDatabase,
        legacyDataStore: ButlerTodoDataStore? = null,
        dispatchers: AppDispatchers = DefaultAppDispatchers,
        zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }
    ) : this(
        todoDao = database.todoDao(),
        profileDao = database.profileDao(),
        legacyDataStore = legacyDataStore,
        dispatchers = dispatchers,
        zoneIdProvider = zoneIdProvider
    )

    private val mutationMutex = Mutex()
    private val migrationCompleted = AtomicBoolean(false)

    override val todosFlow: Flow<List<ButlerTodoItem>> = todoDao.observeAll()
        .onStart { ensureMigrated() }
        .map { rows -> rows.map { it.toDomain() } }
        .flowOn(dispatchers.io)

    override val statsFlow: Flow<ButlerGamificationStats> = profileDao.observeProfile()
        .onStart { ensureMigrated() }
        .map { profile -> (profile ?: ButlerProfileEntity()).toStats() }
        .flowOn(dispatchers.io)

    override val briefingSettingsFlow: Flow<ButlerDailyBriefingSettings> = profileDao.observeProfile()
        .onStart { ensureMigrated() }
        .map { profile -> (profile ?: ButlerProfileEntity()).toBriefingSettings() }
        .flowOn(dispatchers.io)

    override val lastServerSyncEpochMsFlow: Flow<Long?> = profileDao.observeProfile()
        .onStart { ensureMigrated() }
        .map { profile -> profile?.lastServerSyncEpochMs }
        .flowOn(dispatchers.io)

    override suspend fun getTodosSnapshot(): List<ButlerTodoItem> = withContext(dispatchers.io) {
        ensureMigrated()
        todoDao.getAllSnapshot().map { it.toDomain() }
    }

    override suspend fun getStatsSnapshot(): ButlerGamificationStats = withContext(dispatchers.io) {
        ensureMigrated()
        (profileDao.getProfile() ?: ButlerProfileEntity()).toStats()
    }

    override suspend fun getBriefingSettingsSnapshot(): ButlerDailyBriefingSettings = withContext(dispatchers.io) {
        ensureMigrated()
        (profileDao.getProfile() ?: ButlerProfileEntity()).toBriefingSettings()
    }

    override suspend fun upsertTodo(item: ButlerTodoItem) {
        val cleanTitle = ButlerTodoLogic.sanitizeTitle(item.title)
        require(cleanTitle.isNotEmpty()) { "Judul To-Do tidak boleh kosong" }
        val sanitized = item.copy(
            title = cleanTitle,
            notes = ButlerTodoLogic.sanitizeNotes(item.notes),
            linkedAgent = ButlerTodoLogic.sanitizeLinkedAgent(item.linkedAgent)
        )
        withContext(dispatchers.io) {
            mutationMutex.withLock {
                ensureMigratedLocked()
                todoDao.upsert(sanitized.toEntity())
            }
        }
    }

    override suspend fun setCompletedWithReward(
        id: String,
        completed: Boolean,
        nowEpochMs: Long
    ): ButlerCompletionOutcome? = withContext(dispatchers.io) {
        mutationMutex.withLock {
            ensureMigratedLocked()
            val existing = todoDao.getById(id)?.toDomain() ?: return@withLock null
            val profile = getOrCreateProfileLocked()
            val currentStats = profile.toStats()

            if (completed) {
                val (nextStats, grant) = if (!existing.completed) {
                    ButlerTodoLogic.applyCompletionReward(
                        stats = currentStats,
                        item = existing,
                        nowEpochMs = nowEpochMs,
                        zoneId = zoneIdProvider()
                    )
                } else {
                    currentStats to ButlerRewardGrant()
                }
                val updated = existing.copy(
                    completed = true,
                    completedAtEpochMs = existing.completedAtEpochMs ?: nowEpochMs,
                    taskStatus = ButlerTaskStatus.DONE,
                    queuePosition = null,
                    agentObservedWorking = false,
                    rewardClaimed = existing.rewardClaimed || grant.xpGained > 0,
                    updatedAtEpochMs = nowEpochMs
                )
                todoDao.upsert(updated.toEntity())
                if (grant.xpGained > 0) {
                    profileDao.upsert(profile.withStats(nextStats))
                }
                ButlerCompletionOutcome(
                    item = updated,
                    stats = nextStats,
                    reward = grant
                )
            } else {
                val updated = existing.copy(
                    completed = false,
                    completedAtEpochMs = null,
                    taskStatus = ButlerTaskStatus.TODO,
                    queuePosition = null,
                    agentObservedWorking = false,
                    updatedAtEpochMs = nowEpochMs
                )
                todoDao.upsert(updated.toEntity())
                ButlerCompletionOutcome(
                    item = updated,
                    stats = currentStats,
                    reward = ButlerRewardGrant()
                )
            }
        }
    }

    override suspend fun snoozeTodo(
        id: String,
        newDueAtEpochMs: Long,
        nowEpochMs: Long
    ): ButlerTodoItem? = withContext(dispatchers.io) {
        mutationMutex.withLock {
            ensureMigratedLocked()
            val existing = todoDao.getById(id)?.toDomain() ?: return@withLock null
            val nextStatus = if (existing.completed) ButlerTaskStatus.TODO else existing.taskStatus
            val updated = existing.copy(
                dueAtEpochMs = newDueAtEpochMs,
                completed = false,
                completedAtEpochMs = null,
                lastNotifiedDueAtMs = null,
                taskStatus = nextStatus,
                updatedAtEpochMs = nowEpochMs
            )
            todoDao.upsert(updated.toEntity())
            updated
        }
    }

    override suspend fun markReminderNotified(ids: Collection<String>, notifiedAtEpochMs: Long) {
        if (ids.isEmpty()) return
        withContext(dispatchers.io) {
            mutationMutex.withLock {
                ensureMigratedLocked()
                val targetIds = ids.toSet()
                val entities = todoDao.getAllSnapshot()
                    .filter { it.id in targetIds }
                    .map { entity ->
                        val domain = entity.toDomain()
                        val markStamp = maxOf(notifiedAtEpochMs, domain.dueAtEpochMs ?: notifiedAtEpochMs)
                        domain.copy(lastNotifiedDueAtMs = markStamp).toEntity()
                    }
                if (entities.isNotEmpty()) {
                    todoDao.upsertAll(entities)
                }
            }
        }
    }

    override suspend fun updateTaskExecutionState(
        id: String,
        taskStatus: ButlerTaskStatus,
        dispatchedAtEpochMs: Long?,
        queuePosition: Int?,
        agentObservedWorking: Boolean?,
        updatedAtEpochMs: Long
    ): ButlerTodoItem? = withContext(dispatchers.io) {
        mutationMutex.withLock {
            ensureMigratedLocked()
            val existing = todoDao.getById(id)?.toDomain() ?: return@withLock null
            val updated = existing.copy(
                taskStatus = taskStatus,
                dispatchedAtEpochMs = dispatchedAtEpochMs ?: existing.dispatchedAtEpochMs,
                queuePosition = queuePosition,
                agentObservedWorking = agentObservedWorking ?: existing.agentObservedWorking,
                updatedAtEpochMs = updatedAtEpochMs
            )
            todoDao.upsert(updated.toEntity())
            updated
        }
    }

    override suspend fun enqueueForAgent(
        id: String,
        agentName: String,
        nowEpochMs: Long
    ): ButlerTodoItem? = withContext(dispatchers.io) {
        val cleanAgent = ButlerTodoLogic.sanitizeLinkedAgent(agentName) ?: return@withContext null
        mutationMutex.withLock {
            ensureMigratedLocked()
            val existing = todoDao.getById(id)?.toDomain() ?: return@withLock null
            val nextPos = if (
                existing.taskStatus == ButlerTaskStatus.QUEUED &&
                existing.linkedAgent == cleanAgent &&
                existing.queuePosition != null
            ) {
                existing.queuePosition
            } else {
                (todoDao.maxQueuePositionForAgent(cleanAgent) ?: 0) + 1
            }
            val updated = existing.copy(
                linkedAgent = cleanAgent,
                completed = false,
                completedAtEpochMs = null,
                taskStatus = ButlerTaskStatus.QUEUED,
                queuePosition = nextPos,
                agentObservedWorking = false,
                updatedAtEpochMs = nowEpochMs
            )
            todoDao.upsert(updated.toEntity())
            updated
        }
    }

    override suspend fun cancelQueue(id: String, nowEpochMs: Long): ButlerTodoItem? = withContext(dispatchers.io) {
        mutationMutex.withLock {
            ensureMigratedLocked()
            val existing = todoDao.getById(id)?.toDomain() ?: return@withLock null
            val updated = existing.copy(
                taskStatus = if (existing.completed) ButlerTaskStatus.DONE else ButlerTaskStatus.TODO,
                queuePosition = null,
                agentObservedWorking = false,
                updatedAtEpochMs = nowEpochMs
            )
            todoDao.upsert(updated.toEntity())
            updated
        }
    }

    override suspend fun deleteTodo(id: String) {
        withContext(dispatchers.io) {
            mutationMutex.withLock {
                ensureMigratedLocked()
                todoDao.deleteById(id)
            }
        }
    }

    override suspend fun clearCompleted(): Int = withContext(dispatchers.io) {
        mutationMutex.withLock {
            ensureMigratedLocked()
            todoDao.deleteCompleted()
        }
    }

    override suspend fun getDueItemsNeedingNotification(nowEpochMs: Long): List<ButlerTodoItem> {
        return getTodosSnapshot().filter { ButlerTodoLogic.needsReminderNotification(it, nowEpochMs) }
    }

    override suspend fun updateBriefingSettings(settings: ButlerDailyBriefingSettings) {
        withContext(dispatchers.io) {
            mutationMutex.withLock {
                ensureMigratedLocked()
                val profile = getOrCreateProfileLocked()
                profileDao.upsert(profile.withBriefingSettings(settings))
            }
        }
    }

    override suspend fun recordServerSyncTimestamp(syncedAtEpochMs: Long) {
        withContext(dispatchers.io) {
            mutationMutex.withLock {
                ensureMigratedLocked()
                val profile = getOrCreateProfileLocked()
                profileDao.upsert(profile.copy(lastServerSyncEpochMs = syncedAtEpochMs))
            }
        }
    }

    override suspend fun replaceOrMergeImport(
        bundle: ButlerBackupBundle,
        mode: ButlerImportMode,
        nowEpochMs: Long
    ): ButlerImportSummary = withContext(dispatchers.io) {
        mutationMutex.withLock {
            ensureMigratedLocked()
            val profile = getOrCreateProfileLocked()
            val localItems = todoDao.getAllSnapshot().map { it.toDomain() }

            when (mode) {
                ButlerImportMode.MERGE -> {
                    val (mergedItems, summary) = ButlerBackupCodec.mergeItems(localItems, bundle.items)
                    val mergedStats = ButlerBackupCodec.mergeStats(profile.toStats(), bundle.stats)
                    todoDao.upsertAll(mergedItems.map { it.toEntity() })
                    profileDao.upsert(profile.withStats(mergedStats))
                    summary
                }
                ButlerImportMode.REPLACE -> {
                    todoDao.deleteAll()
                    val capped = bundle.items.take(ButlerBackupCodec.MAX_IMPORT_ITEMS)
                    if (capped.isNotEmpty()) {
                        todoDao.upsertAll(capped.map { it.toEntity() })
                    }
                    profileDao.upsert(
                        profile
                            .withStats(bundle.stats)
                            .withBriefingSettings(bundle.briefingSettings)
                    )
                    ButlerImportSummary(
                        addedCount = capped.size,
                        updatedCount = 0,
                        totalAfterCount = capped.size
                    )
                }
            }
        }
    }

    private suspend fun ensureMigrated() {
        if (migrationCompleted.get()) return
        withContext(dispatchers.io) {
            mutationMutex.withLock {
                ensureMigratedLocked()
            }
        }
    }

    private suspend fun ensureMigratedLocked() {
        if (migrationCompleted.get()) return
        val existingProfile = profileDao.getProfile()
        if (existingProfile?.legacyMigrationDone == true) {
            migrationCompleted.set(true)
            return
        }

        val legacyItems = try {
            legacyDataStore?.getTodosSnapshot().orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLogger.w(TAG, "Failed reading legacy Butler DataStore during Room migration", e)
            emptyList()
        }

        if (legacyItems.isNotEmpty()) {
            val existingIds = todoDao.getAllSnapshot().map { it.id }.toSet()
            val missing = legacyItems.filter { it.id !in existingIds }
            if (missing.isNotEmpty()) {
                todoDao.upsertAll(missing.map { it.toEntity() })
                SafeLogger.i(TAG, "Migrated ${missing.size} legacy Butler To-Do item(s) into Room")
            }
        }

        val updatedProfile = (existingProfile ?: ButlerProfileEntity()).copy(legacyMigrationDone = true)
        profileDao.upsert(updatedProfile)
        migrationCompleted.set(true)
    }

    private suspend fun getOrCreateProfileLocked(): ButlerProfileEntity {
        val existing = profileDao.getProfile()
        if (existing != null) return existing
        val created = ButlerProfileEntity(legacyMigrationDone = migrationCompleted.get())
        profileDao.upsert(created)
        return created
    }

    companion object {
        private const val TAG = "RoomButlerRepository"
    }
}
