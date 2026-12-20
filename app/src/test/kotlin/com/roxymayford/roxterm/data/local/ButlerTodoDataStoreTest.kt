package com.roxymayford.roxterm.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.domain.model.TodoPriority
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class ButlerTodoDataStoreTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `upserts, updates, completes, and deletes todo items persistently`() = runTest {
        val backingFile = tempDir.resolve("butler_crud.preferences_pb").toFile()
        val ds = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { backingFile }
        )
        val store = ButlerTodoDataStore(ds, testDispatchers)

        store.upsertTodo(
            ButlerTodoItem(
                id = "todo-1",
                title = "  Review\nPR ",
                notes = "cek diff",
                priority = TodoPriority.HIGH,
                createdAtEpochMs = 1_000L,
                linkedAgent = " claude "
            )
        )

        val initial = store.getTodosSnapshot()
        assertEquals(1, initial.size)
        assertEquals("Review PR", initial.single().title)
        assertEquals("claude", initial.single().linkedAgent)

        store.upsertTodo(
            initial.single().copy(title = "Review PR v2", priority = TodoPriority.NORMAL)
        )
        assertEquals("Review PR v2", store.getTodosSnapshot().single().title)

        val completed = store.setCompleted("todo-1", completed = true, nowEpochMs = 5_000L)
        assertTrue(completed?.completed == true)
        assertEquals(5_000L, completed?.completedAtEpochMs)

        store.deleteTodo("todo-1")
        assertTrue(store.getTodosSnapshot().isEmpty())
    }

    @Test
    fun `tracks reminder notification stamps, snooze reset, and clearCompleted`() = runTest {
        val backingFile = tempDir.resolve("butler_reminders.preferences_pb").toFile()
        val ds = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { backingFile }
        )
        val store = ButlerTodoDataStore(ds, testDispatchers)

        store.upsertTodo(
            ButlerTodoItem(
                id = "due-1",
                title = "Deploy server",
                dueAtEpochMs = 10_000L
            )
        )
        store.upsertTodo(
            ButlerTodoItem(
                id = "done-1",
                title = "Old task",
                completed = true,
                completedAtEpochMs = 2_000L
            )
        )

        val dueBeforeNotify = store.getDueItemsNeedingNotification(nowEpochMs = 12_000L)
        assertEquals(listOf("due-1"), dueBeforeNotify.map { it.id })

        store.markReminderNotified(listOf("due-1"), notifiedAtEpochMs = 12_000L)
        assertTrue(store.getDueItemsNeedingNotification(nowEpochMs = 13_000L).isEmpty())

        val snoozed = store.snoozeTodo("due-1", newDueAtEpochMs = 30_000L)
        assertNull(snoozed?.lastNotifiedDueAtMs)
        assertEquals(30_000L, snoozed?.dueAtEpochMs)
        assertEquals(listOf("due-1"), store.getDueItemsNeedingNotification(nowEpochMs = 30_000L).map { it.id })

        val clearedCount = store.clearCompleted()
        assertEquals(1, clearedCount)
        val remaining = store.getTodosSnapshot()
        assertEquals(1, remaining.size)
        assertFalse(remaining.single().completed)
        assertEquals("due-1", remaining.single().id)
    }
}
