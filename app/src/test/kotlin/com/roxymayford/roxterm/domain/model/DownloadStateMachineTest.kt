package com.roxymayford.roxterm.domain.model

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.data.local.DownloadQueueDataStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DownloadStateMachineTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `enforces 2 GB download limit, scaled sha256 timeout, network rules, and risky open policy`() {
        assertNull(DownloadQuotaPolicy.validateDownloadSize("ok.bin", DownloadQuotaPolicy.MAX_DOWNLOAD_FILE_BYTES))
        assertNotNull(
            DownloadQuotaPolicy.validateDownloadSize(
                "huge.bin",
                DownloadQuotaPolicy.MAX_DOWNLOAD_FILE_BYTES + 1L
            )
        )

        assertEquals(30L, DownloadQuotaPolicy.computeSha256TimeoutSeconds(1_024L))
        assertEquals(30L, DownloadQuotaPolicy.computeSha256TimeoutSeconds(500L * 1024L * 1024L))
        assertEquals(102L, DownloadQuotaPolicy.computeSha256TimeoutSeconds(DownloadQuotaPolicy.MAX_DOWNLOAD_FILE_BYTES))
        assertEquals(300L, DownloadQuotaPolicy.computeSha256TimeoutSeconds(10L * 1024L * 1024L * 1024L))

        assertTrue(
            DownloadQuotaPolicy.requiresCellularConfirmation(
                policy = DownloadNetworkPolicy.CONFIRM_CELLULAR_OVER_100MB,
                totalBytes = 120L * 1024L * 1024L,
                isUnmeteredWifi = false
            )
        )
        assertFalse(
            DownloadQuotaPolicy.requiresCellularConfirmation(
                policy = DownloadNetworkPolicy.CONFIRM_CELLULAR_OVER_100MB,
                totalBytes = 120L * 1024L * 1024L,
                isUnmeteredWifi = true
            )
        )
        assertTrue(
            DownloadQuotaPolicy.requiresUnmeteredWifi(
                policy = DownloadNetworkPolicy.WIFI_ONLY_OVER_100MB,
                totalBytes = 150L * 1024L * 1024L,
                forceBypassWifiOnly = false
            )
        )
        assertFalse(
            DownloadQuotaPolicy.requiresUnmeteredWifi(
                policy = DownloadNetworkPolicy.WIFI_ONLY_OVER_100MB,
                totalBytes = 150L * 1024L * 1024L,
                forceBypassWifiOnly = true
            )
        )

        assertFalse(DownloadQuotaPolicy.canOpenDirectly(isRisky = true))
        assertTrue(DownloadQuotaPolicy.canOpenDirectly(isRisky = false))
    }

    @Test
    fun `persists download lifecycle transitions, interrupted recovery, and keeps saved history`() = runTest {
        val ds = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempDir.resolve("dl_queue.preferences_pb").toFile() }
        )
        val store = DownloadQueueDataStore(ds, testDispatchers)

        val queued = sampleTask(taskId = "dl-1", state = DownloadState.QUEUED)
        val interrupted = sampleTask(taskId = "dl-2", state = DownloadState.DOWNLOADING)
        val saved = sampleTask(
            taskId = "dl-3",
            state = DownloadState.SAVED,
            verificationStatus = DownloadVerificationStatus.VERIFIED
        )
        store.enqueueTasks(listOf(queued, interrupted, saved))

        store.resetInterruptedActiveTasksToQueued(nowMs = 2_000L)
        val recovered = store.getTasksSnapshot().first { it.taskId == "dl-2" }
        assertEquals(DownloadState.QUEUED, recovered.state)

        store.markCancelled("dl-1", nowMs = 3_000L)
        assertEquals(DownloadState.CANCELLED, store.getTasksSnapshot().first { it.taskId == "dl-1" }.state)

        val cleared = store.clearFinishedQueueTasks()
        assertEquals(listOf("dl-1"), cleared.map { it.taskId })
        val remainingIds = store.getTasksSnapshot().map { it.taskId }
        assertEquals(listOf("dl-2", "dl-3"), remainingIds)

        store.markQueuedForRetry("dl-2", forceBypassWifiOnly = true, nowMs = 4_000L)
        val forced = store.getTasksSnapshot().first { it.taskId == "dl-2" }
        assertTrue(forced.forceBypassWifiOnly)

        assertEquals(1, store.clearSavedHistory())
        assertEquals(listOf("dl-2"), store.getTasksSnapshot().map { it.taskId })
    }

    private fun sampleTask(
        taskId: String,
        state: DownloadState,
        verificationStatus: DownloadVerificationStatus = DownloadVerificationStatus.PENDING
    ): DownloadTaskItem {
        return DownloadTaskItem(
            taskId = taskId,
            remotePath = "/home/ubuntu/roxterm-outbox/sloth/report.pdf",
            allowedRootPath = "/home/ubuntu/roxterm-outbox/sloth",
            relativePath = "report.pdf",
            agentSession = "sloth",
            originalRawName = "report.pdf",
            sanitizedFileName = "report.pdf",
            localPartPath = "/tmp/$taskId.part",
            totalBytes = 4096L,
            state = state,
            verificationStatus = verificationStatus
        )
    }
}
