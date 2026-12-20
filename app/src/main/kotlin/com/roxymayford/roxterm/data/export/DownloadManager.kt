package com.roxymayford.roxterm.data.export

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.core.text.OutboxSanitizer
import com.roxymayford.roxterm.data.local.DownloadQueueDataStore
import com.roxymayford.roxterm.data.local.ExportPreferencesDataStore
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.model.DownloadState
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import com.roxymayford.roxterm.domain.model.OutboxEntry
import com.roxymayford.roxterm.domain.model.OutboxEntryType
import com.roxymayford.roxterm.domain.model.OutboxTypeFilter
import com.roxymayford.roxterm.domain.model.ServerExportScriptStatus
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.ZipOptionPolicy
import com.roxymayford.roxterm.service.DownloadWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Hasil permintaan pembuatan & pengantrean paket `ZIP_STORED` folder dari server.
 */
sealed interface ServerZipEnqueueOutcome {
    data class Enqueued(
        val task: DownloadTaskItem,
        val fileCount: Int,
        val totalSourceBytes: Long,
        val skippedSymlinks: Int
    ) : ServerZipEnqueueOutcome

    data class Rejected(val reason: String) : ServerZipEnqueueOutcome
}

/**
 * Koordinator antrean unduhan Outbox tingkat aplikasi yang menjembatani UI Outbox/Queue,
 * [DownloadQueueDataStore], staging `.part`, serta penjadwalan [DownloadWorker].
 */
class DownloadManager(
    context: Context,
    private val queueDataStore: DownloadQueueDataStore,
    private val preferencesDataStore: ExportPreferencesDataStore,
    private val queueProcessor: DownloadQueueProcessor,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val stagingDir: File = File(context.applicationContext.filesDir, DEFAULT_STAGING_DIR),
    private val workManagerProvider: (() -> WorkManager)? = null,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val scriptManager: ServerExportScriptManager? = null,
    private val folderCollector: RecursiveFolderCollector? = null
) {

    private val appContext = context.applicationContext

    val tasksFlow: Flow<List<DownloadTaskItem>> = queueDataStore.tasksFlow

    /**
     * Memvalidasi satu entri berkas Outbox, menyimpannya ke [DownloadQueueDataStore],
     * lalu menjadwalkan [DownloadWorker].
     */
    suspend fun enqueueFileDownload(
        entry: OutboxEntry,
        allowedRootPath: String,
        forceCellularConfirmed: Boolean = false
    ): DownloadTaskItem = withContext(dispatchers.io) {
        val batchItems = enqueueBatchFileDownloadsInternal(
            entries = listOf(entry),
            allowedRootPath = allowedRootPath,
            forceCellularConfirmed = forceCellularConfirmed
        )
        batchItems.first()
    }

    /**
     * Menelusuri pilihan multi-item atau folder secara rekursif lewat SFTP (`<= 2.000` file, anti-symlink).
     */
    suspend fun expandEntriesForDownload(
        selectedEntries: List<OutboxEntry>,
        allowedRootPath: String,
        showHiddenFiles: Boolean,
        isReadOnlyAllowlist: Boolean = false
    ): FolderExpansionOutcome {
        val collector = folderCollector
            ?: return FolderExpansionOutcome.Failed("Penjelajah folder rekursif belum diinisialisasi.")
        return collector.expandSelection(
            selectedEntries = selectedEntries,
            allowedRootPath = allowedRootPath,
            showHiddenFiles = showHiddenFiles,
            isReadOnlyAllowlist = isReadOnlyAllowlist
        )
    }

    /**
     * Memvalidasi & mengantrekan seluruh berkas [entries] ke dalam satu `batchId` persisten.
     */
    suspend fun enqueueBatchFileDownloads(
        entries: List<OutboxEntry>,
        allowedRootPath: String,
        forceCellularConfirmed: Boolean = false
    ): List<DownloadTaskItem> = withContext(dispatchers.io) {
        enqueueBatchFileDownloadsInternal(entries, allowedRootPath, forceCellularConfirmed)
    }

    /**
     * Meminta server mengemas [folderEntry] menjadi `ZIP_STORED` sementara (`<= 200 MB`, `<= 1.000` file),
     * mengantrekannya ke [DownloadQueueDataStore], dan menandai agar ZIP sementara di server segera dihapus
     * setelah unduhan selesai atau dibatalkan.
     */
    suspend fun requestAndEnqueueServerZip(
        folderEntry: OutboxEntry,
        allowedRootPath: String,
        includeHidden: Boolean,
        forceCellularConfirmed: Boolean = false
    ): ServerZipEnqueueOutcome = withContext(dispatchers.io) {
        if (!folderEntry.isDirectory) {
            return@withContext ServerZipEnqueueOutcome.Rejected("Entri terpilih bukan direktori.")
        }
        val mgr = scriptManager
            ?: return@withContext ServerZipEnqueueOutcome.Rejected("Skrip server ZIP belum diinisialisasi.")
        val normRoot = runCatching {
            OutboxPathValidator.validateNormalizedAbsolutePath(allowedRootPath)
        }.getOrElse { err ->
            return@withContext ServerZipEnqueueOutcome.Rejected(err.message ?: "Path akar tidak valid.")
        }

        val resp = when (
            val zipRes = mgr.requestFolderZip(
                allowedRootPath = normRoot,
                remoteDirPath = folderEntry.remotePath,
                includeHidden = includeHidden
            )
        ) {
            is SshResult.Failure -> return@withContext ServerZipEnqueueOutcome.Rejected(zipRes.message)
            is SshResult.Success -> zipRes.data
        }

        if (resp.parsedStatus != ServerExportScriptStatus.OK || resp.zipPath.isBlank()) {
            val fallbackMsg = when (resp.parsedStatus) {
                ServerExportScriptStatus.BUSY -> "Server sedang memproses ZIP/pratinjau lain. Coba sebentar lagi."
                ServerExportScriptStatus.TOO_LARGE ->
                    resp.message.ifBlank { "Folder melebihi batas ZIP (200 MB / 1.000 file); gunakan unduhan rekursif." }
                ServerExportScriptStatus.NO_SPACE ->
                    resp.message.ifBlank { "Ruang disk server < 2 GB untuk ZIP sementara." }
                else -> resp.message.ifBlank { "Gagal membuat ZIP di server (${resp.status})." }
            }
            return@withContext ServerZipEnqueueOutcome.Rejected(fallbackMsg)
        }

        val zipAllowedRoot = resp.zipPath.substringBeforeLast('/')
        val zipRawName = resp.suggestedName.ifBlank { "${folderEntry.displayName}.zip" }
        val zipSizeViolation = DownloadQuotaPolicy.validateDownloadSize(zipRawName, resp.zipBytes)
        if (zipSizeViolation != null) {
            cleanupTempZipBestEffort(resp.zipPath)
            return@withContext ServerZipEnqueueOutcome.Rejected(zipSizeViolation)
        }

        val syntheticEntry = OutboxEntry(
            id = resp.zipPath,
            rawName = zipRawName,
            displayName = OutboxSanitizer.sanitizeDisplayFileName(zipRawName),
            remotePath = resp.zipPath,
            relativePath = zipRawName,
            agentSession = folderEntry.agentSession,
            entryType = OutboxEntryType.FILE,
            category = UploadFileCategory.ARCHIVE,
            typeFilter = OutboxTypeFilter.ARCHIVE,
            sizeBytes = resp.zipBytes.coerceAtLeast(0L),
            modifiedAtEpochSec = clockMs() / 1_000L
        )

        val item = buildQueuedTaskItem(
            entry = syntheticEntry,
            normRoot = zipAllowedRoot,
            batchId = UUID.randomUUID().toString(),
            forceCellularConfirmed = forceCellularConfirmed,
            nowMs = clockMs(),
            deleteRemoteAfterDownload = true
        )
        queueDataStore.enqueueTasks(listOf(item))
        SafeLogger.i(TAG, "Enqueued server ZIP download taskId=${item.taskId} files=${resp.fileCount} bytes=${resp.zipBytes}")
        schedulePendingWork(hintAgent = folderEntry.agentSession)
        ServerZipEnqueueOutcome.Enqueued(
            task = item,
            fileCount = resp.fileCount,
            totalSourceBytes = resp.totalBytes,
            skippedSymlinks = resp.skippedSymlinks
        )
    }

    private suspend fun enqueueBatchFileDownloadsInternal(
        entries: List<OutboxEntry>,
        allowedRootPath: String,
        forceCellularConfirmed: Boolean
    ): List<DownloadTaskItem> {
        require(entries.isNotEmpty()) { "Daftar unduhan tidak boleh kosong." }
        ZipOptionPolicy.validateRecursiveFileCount(entries.size)?.let { msg ->
            throw IllegalArgumentException(msg)
        }
        val normRoot = OutboxPathValidator.validateNormalizedAbsolutePath(allowedRootPath)
        val batchId = UUID.randomUUID().toString()
        val now = clockMs()
        val tasks = ArrayList<DownloadTaskItem>(entries.size)

        for (entry in entries) {
            require(entry.isRegularFile) {
                "Entri '${entry.displayName}' bukan berkas reguler yang dapat diunduh langsung."
            }
            val parentDir = entry.remotePath.substringBeforeLast('/')
            val leafName = entry.remotePath.substringAfterLast('/')
            val validatedPath = OutboxPathValidator.validateServerLeafEntryPath(
                parentDir = parentDir,
                leafName = leafName,
                allowedRoot = normRoot
            )
            val sizeError = DownloadQuotaPolicy.validateDownloadSize(entry.displayName, entry.sizeBytes)
            require(sizeError == null) { sizeError ?: "Ukuran berkas tidak memenuhi syarat unduhan." }

            tasks.add(
                buildQueuedTaskItem(
                    entry = entry.copy(remotePath = validatedPath),
                    normRoot = normRoot,
                    batchId = batchId,
                    forceCellularConfirmed = forceCellularConfirmed,
                    nowMs = now,
                    deleteRemoteAfterDownload = false
                )
            )
        }

        queueDataStore.enqueueTasks(tasks)
        SafeLogger.i(TAG, "Enqueued batch download batchId=$batchId count=${tasks.size}")
        schedulePendingWork(hintAgent = entries.firstOrNull { !it.agentSession.isNullOrBlank() }?.agentSession)
        return tasks
    }

    private fun buildQueuedTaskItem(
        entry: OutboxEntry,
        normRoot: String,
        batchId: String,
        forceCellularConfirmed: Boolean,
        nowMs: Long,
        deleteRemoteAfterDownload: Boolean
    ): DownloadTaskItem {
        val cleanLocalName = OutboxSanitizer.sanitizeLocalSaveFileName(entry.rawName)
        val mimeType = OutboxSanitizer.guessMimeTypeFromFileName(cleanLocalName)
        val taskId = UUID.randomUUID().toString()
        stagingDir.mkdirs()
        val partPath = File(stagingDir, "$taskId.part").absolutePath
        return DownloadTaskItem(
            taskId = taskId,
            batchId = batchId,
            remotePath = entry.remotePath,
            allowedRootPath = normRoot,
            relativePath = entry.relativePath,
            agentSession = entry.agentSession,
            originalRawName = entry.rawName,
            sanitizedFileName = cleanLocalName,
            localPartPath = partPath,
            mimeType = mimeType,
            category = entry.category,
            totalBytes = entry.sizeBytes,
            bytesDownloaded = 0L,
            remoteModifiedAtEpochSec = entry.modifiedAtEpochSec,
            isRisky = entry.isRisky,
            isSensitive = entry.isSensitive,
            state = DownloadState.QUEUED,
            forceBypassWifiOnly = forceCellularConfirmed,
            deleteRemoteAfterDownload = deleteRemoteAfterDownload,
            createdAtEpochMs = nowMs,
            updatedAtEpochMs = nowMs
        )
    }

    private suspend fun cleanupTempZipBestEffort(remoteZipPath: String) {
        val mgr = scriptManager ?: return
        try {
            mgr.cleanupTempZip(remoteZipPath)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            SafeLogger.w(TAG, "Cleanup of remote temp ZIP failed best-effort", e)
        }
    }

    suspend fun retryTask(
        taskId: String,
        forceBypassWifiOnly: Boolean = false
    ): Boolean = withContext(dispatchers.io) {
        val updated = queueDataStore.markQueuedForRetry(
            taskId = taskId,
            forceBypassWifiOnly = forceBypassWifiOnly,
            nowMs = clockMs()
        ) ?: return@withContext false
        schedulePendingWork(hintAgent = updated.agentSession)
        true
    }

    suspend fun cancelTask(taskId: String) = withContext(dispatchers.io) {
        val cancelled = queueDataStore.markCancelled(taskId, nowMs = clockMs())
        queueProcessor.cancelRunningTask(taskId)
        if (cancelled != null && cancelled.localPartPath.isNotBlank()) {
            runCatching { File(cancelled.localPartPath).delete() }
        }
        if (cancelled?.deleteRemoteAfterDownload == true) {
            cleanupTempZipBestEffort(cancelled.remotePath)
        }
    }

    /**
     * Membatalkan seluruh tugas unduhan yang masih aktif (`QUEUED`/`DOWNLOADING`/`VERIFYING`)
     * sekaligus menghentikan penjadwalan `DownloadWorker`.
     */
    suspend fun cancelActiveTasks(): Int = withContext(dispatchers.io) {
        val activeTasks = queueDataStore.getTasksSnapshot().filter {
            it.state == DownloadState.QUEUED ||
                it.state == DownloadState.DOWNLOADING ||
                it.state == DownloadState.VERIFYING
        }
        for (task in activeTasks) {
            cancelTask(task.taskId)
        }
        runCatching {
            val wm = workManagerProvider?.invoke() ?: WorkManager.getInstance(appContext)
            wm.cancelUniqueWork(DownloadWorker.UNIQUE_WORK_CONNECTED)
            wm.cancelUniqueWork(DownloadWorker.UNIQUE_WORK_UNMETERED)
        }
        activeTasks.size
    }

    /**
     * Mengantrekan ulang seluruh tugas unduhan yang berstatus `FAILED` atau `CANCELLED`.
     */
    suspend fun retryFailedOrCancelledTasks(): Boolean = withContext(dispatchers.io) {
        val retryableTasks = queueDataStore.getTasksSnapshot().filter {
            it.state == DownloadState.FAILED || it.state == DownloadState.CANCELLED
        }
        var firstRequeuedAgent: String? = null
        var anyRequeued = false
        val now = clockMs()
        for (task in retryableTasks) {
            val updated = queueDataStore.markQueuedForRetry(
                taskId = task.taskId,
                forceBypassWifiOnly = false,
                nowMs = now
            )
            if (updated != null) {
                anyRequeued = true
                if (firstRequeuedAgent == null) {
                    firstRequeuedAgent = updated.agentSession
                }
            }
        }
        if (anyRequeued) {
            schedulePendingWork(hintAgent = firstRequeuedAgent)
        }
        anyRequeued
    }

    suspend fun removeTask(taskId: String) = withContext(dispatchers.io) {
        queueProcessor.cancelRunningTask(taskId)
        val removed = queueDataStore.removeTask(taskId)
        if (removed != null && removed.localPartPath.isNotBlank()) {
            runCatching { File(removed.localPartPath).delete() }
        }
        if (removed?.deleteRemoteAfterDownload == true && removed.state != DownloadState.SAVED) {
            cleanupTempZipBestEffort(removed.remotePath)
        }
    }

    suspend fun clearFinishedQueueTasks() = withContext(dispatchers.io) {
        val cleared = queueDataStore.clearFinishedQueueTasks()
        for (item in cleared) {
            if (item.localPartPath.isNotBlank()) {
                runCatching { File(item.localPartPath).delete() }
            }
        }
    }

    suspend fun clearSavedHistory(): Int = withContext(dispatchers.io) {
        queueDataStore.clearSavedHistory()
    }

    suspend fun schedulePendingWork(hintAgent: String? = null) = withContext(dispatchers.io) {
        val prefs = preferencesDataStore.getPreferencesSnapshot()
        val pendingTasks = queueDataStore.getTasksSnapshot().filter {
            it.state == DownloadState.QUEUED ||
                it.state == DownloadState.DOWNLOADING ||
                it.state == DownloadState.VERIFYING
        }
        if (pendingTasks.isEmpty()) return@withContext

        val anyMeteredEligible = pendingTasks.any {
            !DownloadQuotaPolicy.requiresUnmeteredWifi(
                policy = prefs.networkPolicy,
                totalBytes = it.totalBytes,
                forceBypassWifiOnly = it.forceBypassWifiOnly
            )
        }
        val anyUnmeteredRequired = pendingTasks.any {
            DownloadQuotaPolicy.requiresUnmeteredWifi(
                policy = prefs.networkPolicy,
                totalBytes = it.totalBytes,
                forceBypassWifiOnly = it.forceBypassWifiOnly
            )
        }

        val resolvedAgent = hintAgent?.takeIf { it.isNotBlank() }
            ?: pendingTasks.first().agentSession?.takeIf { it.isNotBlank() }
            ?: "outbox"
        val wm = workManagerProvider?.invoke() ?: WorkManager.getInstance(appContext)

        if (anyMeteredEligible) {
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    INITIAL_BACKOFF_SECONDS,
                    TimeUnit.SECONDS
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(
                    workDataOf(
                        DownloadWorker.KEY_REQUIRE_UNMETERED to false,
                        DownloadWorker.KEY_HINT_AGENT to resolvedAgent
                    )
                )
                .build()
            wm.enqueueUniqueWork(
                DownloadWorker.UNIQUE_WORK_CONNECTED,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }

        if (anyUnmeteredRequired) {
            val wifiRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .build()
                )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    INITIAL_BACKOFF_SECONDS,
                    TimeUnit.SECONDS
                )
                .setInputData(
                    workDataOf(
                        DownloadWorker.KEY_REQUIRE_UNMETERED to true,
                        DownloadWorker.KEY_HINT_AGENT to resolvedAgent
                    )
                )
                .build()
            wm.enqueueUniqueWork(
                DownloadWorker.UNIQUE_WORK_UNMETERED,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                wifiRequest
            )
        }
    }

    private companion object {
        const val TAG = "DownloadManager"
        const val DEFAULT_STAGING_DIR = "export_staging"
        const val INITIAL_BACKOFF_SECONDS = 10L
    }
}
