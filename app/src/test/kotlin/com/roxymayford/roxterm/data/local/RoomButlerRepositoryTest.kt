package com.roxymayford.roxterm.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.data.local.room.ButlerProfileDao
import com.roxymayford.roxterm.data.local.room.ButlerProfileEntity
import com.roxymayford.roxterm.data.local.room.ButlerTodoDao
import com.roxymayford.roxterm.data.local.room.ButlerTodoEntity
import com.roxymayford.roxterm.domain.model.ButlerBackupBundle
import com.roxymayford.roxterm.domain.model.ButlerDailyBriefingSettings
import com.roxymayford.roxterm.domain.model.ButlerGamificationStats
import com.roxymayford.roxterm.domain.model.ButlerImportMode
import com.roxymayford.roxterm.domain.model.ButlerTaskStatus
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.domain.model.TodoPriority
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId

class RoomButlerRepositoryTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `migrates legacy DataStore todos once into Room without duplicating`() = runTest {
        val backingFile = tempDir.resolve("legacy_butler.preferences_pb").toFile()
        val ds = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { backingFile })
        val legacyStore = ButlerTodoDataStore(ds, testDispatchers)
        legacyStore.upsertTodo(
            ButlerTodoItem(
                id = "legacy-1",
                title = "Migrate me",
                priority = TodoPriority.HIGH,
                createdAtEpochMs = 1_000L
            )
        )

        val todoDao = FakeButlerTodoDao()
        val profileDao = FakeButlerProfileDao()
        val repo = RoomButlerRepository(
            todoDao = todoDao,
            profileDao = profileDao,
            legacyDataStore = legacyStore,
            dispatchers = testDispatchers,
            zoneIdProvider = { ZoneId.of("UTC") }
        )

        val migrated = repo.getTodosSnapshot()
        assertEquals(1, migrated.size)
        assertEquals("Migrate me", migrated.single().title)
        assertTrue(profileDao.getProfile()?.legacyMigrationDone == true)

        legacyStore.upsertTodo(ButlerTodoItem(id = "legacy-2", title = "Should not re-migrate"))
        assertEquals(1, repo.getTodosSnapshot().size)
    }

    @Test
    fun `completing todo grants XP and Gems atomically and rejects duplicate farm on uncheck`() = runTest {
        val repo = RoomButlerRepository(
            todoDao = FakeButlerTodoDao(),
            profileDao = FakeButlerProfileDao(),
            dispatchers = testDispatchers,
            zoneIdProvider = { ZoneId.of("UTC") }
        )
        val now = Instant.parse("2026-11-22T10:00:00Z").toEpochMilli()

        repo.upsertTodo(
            ButlerTodoItem(
                id = "xp-1",
                title = "Fix CI",
                priority = TodoPriority.HIGH,
                dueAtEpochMs = now + 60_000L,
                createdAtEpochMs = now - 10_000L
            )
        )

        val firstOutcome = repo.setCompletedWithReward("xp-1", completed = true, nowEpochMs = now)
        assertNotNull(firstOutcome)
        assertEquals(60, firstOutcome?.reward?.xpGained)
        assertEquals(13, firstOutcome?.reward?.gemsGained)
        assertTrue(firstOutcome?.item?.rewardClaimed == true)
        assertEquals(60, repo.getStatsSnapshot().totalXp)

        val unchecked = repo.setCompletedWithReward("xp-1", completed = false, nowEpochMs = now + 1_000L)
        assertEquals(ButlerTaskStatus.TODO, unchecked?.item?.taskStatus)

        val secondComplete = repo.setCompletedWithReward("xp-1", completed = true, nowEpochMs = now + 2_000L)
        assertEquals(0, secondComplete?.reward?.xpGained)
        assertEquals(60, repo.getStatsSnapshot().totalXp)
    }

    @Test
    fun `enqueueForAgent assigns sequential positions and cancelQueue restores TODO`() = runTest {
        val repo = RoomButlerRepository(
            todoDao = FakeButlerTodoDao(),
            profileDao = FakeButlerProfileDao(),
            dispatchers = testDispatchers
        )
        repo.upsertTodo(ButlerTodoItem(id = "t1", title = "Task 1", linkedAgent = "sloth"))
        repo.upsertTodo(ButlerTodoItem(id = "t2", title = "Task 2", linkedAgent = "sloth"))

        val q1 = repo.enqueueForAgent("t1", "sloth", 1_000L)
        val q2 = repo.enqueueForAgent("t2", "sloth", 2_000L)
        assertEquals(1, q1?.queuePosition)
        assertEquals(2, q2?.queuePosition)
        assertEquals(ButlerTaskStatus.QUEUED, q2?.taskStatus)

        val cancelled = repo.cancelQueue("t1", 3_000L)
        assertEquals(ButlerTaskStatus.TODO, cancelled?.taskStatus)
        assertNull(cancelled?.queuePosition)
    }

    @Test
    fun `replaceOrMergeImport supports both MERGE and REPLACE modes plus briefing persistence`() = runTest {
        val repo = RoomButlerRepository(
            todoDao = FakeButlerTodoDao(),
            profileDao = FakeButlerProfileDao(),
            dispatchers = testDispatchers
        )
        repo.upsertTodo(ButlerTodoItem(id = "local-1", title = "Local", updatedAtEpochMs = 5_000L))

        val incoming = ButlerBackupBundle(
            items = listOf(
                ButlerTodoItem(id = "local-1", title = "Older remote", updatedAtEpochMs = 1_000L),
                ButlerTodoItem(id = "remote-2", title = "New remote", updatedAtEpochMs = 4_000L)
            ),
            stats = ButlerGamificationStats(totalXp = 220, totalGems = 40, currentStreakDays = 3),
            briefingSettings = ButlerDailyBriefingSettings(enabled = true, hour = 7, minute = 15)
        )

        val mergeSummary = repo.replaceOrMergeImport(incoming, ButlerImportMode.MERGE, 6_000L)
        assertEquals(1, mergeSummary.addedCount)
        assertEquals(0, mergeSummary.updatedCount)
        assertEquals(2, mergeSummary.totalAfterCount)
        assertEquals("Local", repo.getTodosSnapshot().first { it.id == "local-1" }.title)
        assertEquals(220, repo.getStatsSnapshot().totalXp)

        val replaceSummary = repo.replaceOrMergeImport(incoming, ButlerImportMode.REPLACE, 7_000L)
        assertEquals(2, replaceSummary.totalAfterCount)
        assertEquals("Older remote", repo.getTodosSnapshot().first { it.id == "local-1" }.title)
        assertEquals(7, repo.briefingSettingsFlow.first().hour)
        assertEquals(15, repo.briefingSettingsFlow.first().minute)
    }

    private class FakeButlerTodoDao : ButlerTodoDao {
        private val flow = MutableStateFlow<List<ButlerTodoEntity>>(emptyList())

        override fun observeAll(): Flow<List<ButlerTodoEntity>> = flow

        override suspend fun getAllSnapshot(): List<ButlerTodoEntity> = flow.value

        override suspend fun getById(id: String): ButlerTodoEntity? = flow.value.firstOrNull { it.id == id }

        override suspend fun upsert(entity: ButlerTodoEntity) {
            val mutable = flow.value.toMutableList()
            val idx = mutable.indexOfFirst { it.id == entity.id }
            if (idx >= 0) mutable[idx] = entity else mutable.add(entity)
            flow.value = mutable
        }

        override suspend fun upsertAll(entities: List<ButlerTodoEntity>) {
            val mutable = flow.value.toMutableList()
            for (entity in entities) {
                val idx = mutable.indexOfFirst { it.id == entity.id }
                if (idx >= 0) mutable[idx] = entity else mutable.add(entity)
            }
            flow.value = mutable
        }

        override suspend fun deleteById(id: String) {
            flow.value = flow.value.filterNot { it.id == id }
        }

        override suspend fun deleteCompleted(): Int {
            val kept = flow.value.filterNot { it.completed }
            val removed = flow.value.size - kept.size
            flow.value = kept
            return removed
        }

        override suspend fun deleteAll() {
            flow.value = emptyList()
        }

        override suspend fun maxQueuePositionForAgent(agent: String): Int? {
            return flow.value
                .filter { it.linkedAgent == agent && it.taskStatus == "QUEUED" && !it.completed }
                .mapNotNull { it.queuePosition }
                .maxOrNull()
        }
    }

    private class FakeButlerProfileDao : ButlerProfileDao {
        private val flow = MutableStateFlow<ButlerProfileEntity?>(null)

        override fun observeProfile(): Flow<ButlerProfileEntity?> = flow

        override suspend fun getProfile(): ButlerProfileEntity? = flow.value

        override suspend fun upsert(profile: ButlerProfileEntity) {
            flow.value = profile
        }
    }
}
