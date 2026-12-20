package com.roxymayford.roxterm.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.domain.model.UploadErrorCode
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadSourceKind
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class UploadQueueDataStoreTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `enqueues tasks, recovers interrupted active tasks, and preserves dateFolder`() = runTest {
        val backingFile = tempDir.resolve("queue.preferences_pb").toFile()
        val ds = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { backingFile }
        )
        val store = UploadQueueDataStore(ds, testDispatchers)

        val item1 = sampleTask("t1", "b1", UploadState.QUEUED, "2026-11-16")
        val item2 = sampleTask("t2", "b1", UploadState.UPLOADING, "2026-11-16")
        val item3 = sampleTask("t3", "b1", UploadState.SENT_TO_CHAT, "2026-11-15")
        store.enqueueTasks(listOf(item1, item2, item3))

        store.resetInterruptedActiveTasksToQueued(nowMs = 9999L)
        val recovered = store.getTasksSnapshot()
        assertEquals(3, recovered.size)
        assertEquals(UploadState.QUEUED, recovered.first { it.taskId == "t2" }.state)
        assertEquals("2026-11-16", recovered.first { it.taskId == "t2" }.dateFolder)
        assertEquals(UploadState.SENT_TO_CHAT, recovered.first { it.taskId == "t3" }.state)
    }

    @Test
    fun `supports retry bypass wifi, cancel, remove, and clearFinishedTasks`() = runTest {
        val backingFile = tempDir.resolve("queue_actions.preferences_pb").toFile()
        val ds = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { backingFile }
        )
        val store = UploadQueueDataStore(ds, testDispatchers)

        store.enqueueTasks(
            listOf(
                sampleTask("t_fail", "b1", UploadState.FAILED, "2026-11-16"),
                sampleTask("t_done", "b1", UploadState.SENT_TO_CHAT, "2026-11-16"),
                sampleTask("t_active", "b2", UploadState.UPLOADING, "2026-11-16")
            )
        )

        val retried = store.markQueuedForRetry("t_fail", forceBypassWifiOnly = true)
        assertEquals(UploadState.QUEUED, retried?.state)
        assertTrue(retried?.forceBypassWifiOnly == true)

        val cancelled = store.markCancelled("t_active")
        assertEquals(UploadState.CANCELLED, cancelled?.state)
        assertEquals(UploadErrorCode.CANCELLED, cancelled?.errorCode)

        val cleared = store.clearFinishedTasks()
        assertEquals(setOf("t_done", "t_active"), cleared.map { it.taskId }.toSet())

        val remaining = store.getTasksSnapshot()
        assertEquals(1, remaining.size)
        assertEquals("t_fail", remaining.single().taskId)

        val removed = store.removeTask("t_fail")
        assertEquals("t_fail", removed?.taskId)
        assertFalse(store.getTasksSnapshot().any())
    }

    private fun sampleTask(
        taskId: String,
        batchId: String,
        state: UploadState,
        dateFolder: String
    ): UploadTaskItem {
        return UploadTaskItem(
            taskId = taskId,
            batchId = batchId,
            targetAgent = "sloth",
            originalName = "$taskId.png",
            safeName = "20261116-104502_a9f3.png",
            dateFolder = dateFolder,
            mimeType = "image/png",
            category = UploadFileCategory.IMAGE,
            sourceKind = UploadSourceKind.SAF,
            totalBytes = 1024L,
            bytesSent = if (state == UploadState.SENT_TO_CHAT) 1024L else 256L,
            sha256 = "0".repeat(64),
            state = state,
            localStagingPath = "/tmp/staging/$taskId",
            caption = "Cek gambar ini"
        )
    }
}
