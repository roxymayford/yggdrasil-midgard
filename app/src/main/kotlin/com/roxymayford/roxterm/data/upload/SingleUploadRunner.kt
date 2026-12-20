package com.roxymayford.roxterm.data.upload

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.SingleUploadOutcome
import com.roxymayford.roxterm.domain.model.UploadErrorCode
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadMetadataSidecar
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadQuotaValidation
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Orkestrator unggahan satu berkas untuk Tahap U1:
 * `PREPARING` (validasi kuota & `df` server) -> `UPLOADING` (SFTP `.part` + resume offset) ->
 * `VERIFYING` (`.meta.json`, `sha256sum`, `chmod 600`, rename atomik) -> `DELIVERED`.
 */
class SingleUploadRunner(
    private val sshRepository: SshRepository,
    private val serverInboxClient: ServerInboxClient = ServerInboxClient(sshRepository),
    private val videoInboxExtractor: VideoInboxExtractor? = VideoInboxExtractor(sshRepository),
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val clockMs: () -> Long = System::currentTimeMillis
) {

    private val json = Json {
        encodeDefaults = true
        prettyPrint = true
    }

    /**
     * Mengunggah satu berkas staging [stagingFile] ke `~/roxterm-inbox/<targetAgent>/<dateFolder>/`
     * dan melaporkan setiap transisi status maupun progres byte melalui [onItemUpdated].
     */
    suspend fun uploadSingleFile(
        taskId: String,
        targetAgent: String,
        stagingFile: File,
        originalName: String,
        safeName: String,
        dateFolder: String,
        mimeType: String,
        sha256: String,
        sourceKind: com.roxymayford.roxterm.domain.model.UploadSourceKind,
        exifStripped: Boolean = false,
        resizedMaxPx: Int? = null,
        batchId: String = "",
        caption: String = "",
        forceBypassWifiOnly: Boolean = false,
        autoEnterOverride: Boolean? = null,
        wrapUntrustedNoticeOverride: Boolean? = null,
        retryAttempt: Int = 0,
        createdAtEpochMs: Long? = null,
        thumbnailPath: String? = null,
        onItemUpdated: suspend (UploadTaskItem) -> Unit
    ): SingleUploadOutcome = withContext(dispatchers.io) {
        val startedAt = createdAtEpochMs ?: clockMs()
        val nowStart = clockMs()
        val cleanAgent = try {
            ShellQuoteEscaper.validateSafeInboxAgentName(targetAgent.trim())
        } catch (e: IllegalArgumentException) {
            val failed = UploadTaskItem(
                taskId = taskId,
                batchId = batchId,
                targetAgent = targetAgent,
                originalName = originalName,
                safeName = safeName,
                dateFolder = dateFolder,
                mimeType = mimeType,
                category = UploadQuotaPolicy.classifyFile(
                    safeName.substringAfterLast('.', ""),
                    mimeType
                ),
                sourceKind = sourceKind,
                totalBytes = if (stagingFile.isFile) stagingFile.length() else 0L,
                sha256 = sha256,
                state = UploadState.FAILED,
                localStagingPath = stagingFile.absolutePath,
                caption = caption,
                forceBypassWifiOnly = forceBypassWifiOnly,
                autoEnterOverride = autoEnterOverride,
                wrapUntrustedNoticeOverride = wrapUntrustedNoticeOverride,
                retryAttempt = retryAttempt,
                errorMessage = e.message ?: "Nama agent tujuan tidak valid.",
                errorCode = UploadErrorCode.INVALID_AGENT,
                createdAtEpochMs = startedAt,
                updatedAtEpochMs = nowStart
            )
            onItemUpdated(failed)
            return@withContext SingleUploadOutcome.Failed(failed, isTransient = false)
        }

        val validSafeName = try {
            ShellQuoteEscaper.validateSafeServerFileName(safeName)
        } catch (e: IllegalArgumentException) {
            val failed = UploadTaskItem(
                taskId = taskId,
                batchId = batchId,
                targetAgent = cleanAgent,
                originalName = originalName,
                safeName = safeName,
                dateFolder = dateFolder,
                mimeType = mimeType,
                category = UploadQuotaPolicy.classifyFile("", mimeType),
                sourceKind = sourceKind,
                totalBytes = 0L,
                sha256 = sha256,
                state = UploadState.FAILED,
                localStagingPath = stagingFile.absolutePath,
                caption = caption,
                forceBypassWifiOnly = forceBypassWifiOnly,
                autoEnterOverride = autoEnterOverride,
                wrapUntrustedNoticeOverride = wrapUntrustedNoticeOverride,
                retryAttempt = retryAttempt,
                errorMessage = e.message ?: "Nama berkas server tidak valid.",
                errorCode = UploadErrorCode.CONTAINMENT_VIOLATION,
                createdAtEpochMs = startedAt,
                updatedAtEpochMs = nowStart
            )
            onItemUpdated(failed)
            return@withContext SingleUploadOutcome.Failed(failed, isTransient = false)
        }

        if (!stagingFile.isFile) {
            val failed = UploadTaskItem(
                taskId = taskId,
                batchId = batchId,
                targetAgent = cleanAgent,
                originalName = originalName,
                safeName = validSafeName,
                dateFolder = dateFolder,
                mimeType = mimeType,
                category = UploadQuotaPolicy.classifyFile(validSafeName.substringAfterLast('.', ""), mimeType),
                sourceKind = sourceKind,
                totalBytes = 0L,
                sha256 = sha256,
                state = UploadState.FAILED,
                localStagingPath = stagingFile.absolutePath,
                caption = caption,
                forceBypassWifiOnly = forceBypassWifiOnly,
                autoEnterOverride = autoEnterOverride,
                wrapUntrustedNoticeOverride = wrapUntrustedNoticeOverride,
                retryAttempt = retryAttempt,
                errorMessage = "Berkas lokal tidak ditemukan atau sudah dihapus.",
                errorCode = UploadErrorCode.LOCAL_FILE_MISSING,
                createdAtEpochMs = startedAt,
                updatedAtEpochMs = nowStart
            )
            onItemUpdated(failed)
            return@withContext SingleUploadOutcome.Failed(failed, isTransient = false)
        }

        val fileSize = stagingFile.length()
        val category = UploadQuotaPolicy.classifyFile(validSafeName.substringAfterLast('.', ""), mimeType)
        val partFileName = "$validSafeName.part"
        val metaFileName = "$validSafeName.meta.json"

        var currentItem = UploadTaskItem(
            taskId = taskId,
            batchId = batchId,
            targetAgent = cleanAgent,
            originalName = originalName,
            safeName = validSafeName,
            dateFolder = dateFolder,
            mimeType = mimeType,
            category = category,
            sourceKind = sourceKind,
            totalBytes = fileSize,
            bytesSent = 0L,
            sha256 = sha256,
            state = UploadState.PREPARING,
            localStagingPath = stagingFile.absolutePath,
            caption = caption,
            forceBypassWifiOnly = forceBypassWifiOnly,
            autoEnterOverride = autoEnterOverride,
            wrapUntrustedNoticeOverride = wrapUntrustedNoticeOverride,
            retryAttempt = retryAttempt,
            thumbnailPath = thumbnailPath,
            exifStripped = exifStripped,
            resizedMaxPx = resizedMaxPx,
            createdAtEpochMs = startedAt,
            updatedAtEpochMs = nowStart
        )
        onItemUpdated(currentItem)

        val localCheck = UploadQuotaPolicy.validateLocalFileSize(originalName, fileSize)
        if (localCheck is UploadQuotaValidation.Rejected) {
            val failed = currentItem.copy(
                state = UploadState.FAILED,
                errorMessage = localCheck.message,
                errorCode = localCheck.errorCode,
                updatedAtEpochMs = clockMs()
            )
            onItemUpdated(failed)
            return@withContext SingleUploadOutcome.Failed(failed, isTransient = false)
        }

        var inboxRootPath: String? = null
        var targetDirPath: String? = null

        try {
            val storageSnapshot = when (
                val prep = serverInboxClient.prepareInboxAndCheckQuota(
                    agentName = cleanAgent,
                    dateFolder = dateFolder,
                    partFileName = partFileName
                )
            ) {
                is SshResult.Success -> prep.data
                is SshResult.Failure -> {
                    val failed = failFromSshResult(currentItem, prep)
                    onItemUpdated(failed.item)
                    return@withContext failed
                }
            }

            inboxRootPath = storageSnapshot.inboxRootRealPath
            targetDirPath = storageSnapshot.targetDirRealPath

            val capacityCheck = UploadQuotaPolicy.validateServerCapacity(
                fileName = originalName,
                fileSizeBytes = fileSize,
                existingPartBytes = storageSnapshot.existingPartBytes,
                serverSnapshot = storageSnapshot
            )
            if (capacityCheck is UploadQuotaValidation.Rejected) {
                val failed = currentItem.copy(
                    state = UploadState.FAILED,
                    errorMessage = capacityCheck.message,
                    errorCode = capacityCheck.errorCode,
                    updatedAtEpochMs = clockMs()
                )
                onItemUpdated(failed)
                return@withContext SingleUploadOutcome.Failed(failed, isTransient = false)
            }

            val remotePartPath = "${storageSnapshot.targetDirRealPath}/$partFileName"
            val remoteFinalPath = "${storageSnapshot.targetDirRealPath}/$validSafeName"
            val remoteMetaPath = "${storageSnapshot.targetDirRealPath}/$metaFileName"

            currentItem = currentItem.copy(
                remotePartPath = remotePartPath,
                remoteFinalPath = remoteFinalPath,
                remoteMetaPath = remoteMetaPath,
                bytesSent = storageSnapshot.existingPartBytes.coerceIn(0L, fileSize),
                state = UploadState.UPLOADING,
                updatedAtEpochMs = clockMs()
            )
            onItemUpdated(currentItem)

            val sftpChannel = when (val openRes = sshRepository.openSftpChannel()) {
                is SshResult.Success -> openRes.data
                is SshResult.Failure -> {
                    val failed = failFromSshResult(currentItem, openRes)
                    onItemUpdated(failed.item)
                    return@withContext failed
                }
            }

            sftpChannel.use { channel ->
                val remotePartSize = when (val statRes = channel.statSizeOrNull(remotePartPath)) {
                    is SshResult.Success -> statRes.data ?: 0L
                    is SshResult.Failure -> {
                        val failed = failFromSshResult(currentItem, statRes)
                        onItemUpdated(failed.item)
                        return@withContext failed
                    }
                }

                val resumeOffset = when {
                    remotePartSize in 1L..fileSize -> remotePartSize
                    remotePartSize > fileSize -> {
                        channel.removeIfExists(remotePartPath)
                        0L
                    }
                    else -> 0L
                }

                if (fileSize == 0L || resumeOffset < fileSize) {
                    var lastReportedBytes = resumeOffset
                    var lastReportedTimeMs = 0L
                    val progressChannel = Channel<UploadTaskItem>(Channel.CONFLATED)
                    val uploadRes = coroutineScope {
                        launch {
                            for (snapshot in progressChannel) {
                                onItemUpdated(snapshot)
                            }
                        }
                        try {
                            channel.uploadFileFromOffset(
                                localFile = stagingFile,
                                remotePartPath = remotePartPath,
                                resumeOffset = resumeOffset,
                                onProgressBytes = { sent ->
                                    val now = clockMs()
                                    val deltaBytes = sent - lastReportedBytes
                                    val deltaMs = now - lastReportedTimeMs
                                    if (sent >= fileSize || deltaBytes >= PROGRESS_BYTE_STEP || deltaMs >= PROGRESS_TIME_STEP_MS) {
                                        lastReportedBytes = sent
                                        lastReportedTimeMs = now
                                        val snapshot = currentItem.copy(
                                            bytesSent = sent.coerceIn(0L, fileSize),
                                            updatedAtEpochMs = now
                                        )
                                        currentItem = snapshot
                                        progressChannel.trySend(snapshot)
                                    }
                                }
                            )
                        } finally {
                            progressChannel.close()
                        }
                    }
                    if (uploadRes is SshResult.Failure) {
                        val failed = failFromSshResult(currentItem, uploadRes)
                        onItemUpdated(failed.item)
                        return@withContext failed
                    }
                }

                currentItem = currentItem.copy(
                    bytesSent = fileSize,
                    state = UploadState.VERIFYING,
                    updatedAtEpochMs = clockMs()
                )
                onItemUpdated(currentItem)

                val uploadedAtIso = DateTimeFormatter.ISO_INSTANT.format(
                    Instant.ofEpochMilli(nowStart).atOffset(ZoneOffset.UTC)
                )
                val sidecar = UploadMetadataSidecar(
                    taskId = taskId,
                    originalName = originalName,
                    safeName = validSafeName,
                    relativePath = "$cleanAgent/$dateFolder/$validSafeName",
                    sizeBytes = fileSize,
                    mimeType = mimeType,
                    category = category,
                    sha256 = sha256,
                    uploadedAtIso = uploadedAtIso,
                    targetAgent = cleanAgent,
                    sourceKind = sourceKind,
                    exifStripped = exifStripped,
                    resizedMaxPx = resizedMaxPx
                )
                val sidecarJson = json.encodeToString(UploadMetadataSidecar.serializer(), sidecar)
                when (
                    val metaWrite = channel.writeSmallTextFile(
                        remotePath = remoteMetaPath,
                        content = sidecarJson,
                        permissionsMode = SftpTransferChannel.DEFAULT_FILE_PERMISSIONS
                    )
                ) {
                    is SshResult.Success -> Unit
                    is SshResult.Failure -> {
                        val failed = failFromSshResult(currentItem, metaWrite)
                        onItemUpdated(failed.item)
                        return@withContext failed
                    }
                }
            }

            when (
                val verifyRes = serverInboxClient.verifySha256AndFinalize(
                    inboxRootRealPath = storageSnapshot.inboxRootRealPath,
                    targetDirRealPath = storageSnapshot.targetDirRealPath,
                    partFileName = partFileName,
                    finalFileName = validSafeName,
                    metaFileName = metaFileName,
                    expectedSha256 = sha256
                )
            ) {
                is SshResult.Success -> {
                    var derivedArtifacts = emptyList<String>()
                    if (category == UploadFileCategory.VIDEO && videoInboxExtractor != null) {
                        val extraction = videoInboxExtractor.extractFramesAndMetadata(
                            targetDirRealPath = storageSnapshot.targetDirRealPath,
                            finalFileName = validSafeName,
                            originalName = originalName,
                            sizeBytes = fileSize,
                            sha256 = sha256
                        )
                        derivedArtifacts = extraction.allChatArtifactPaths
                        if (derivedArtifacts.isNotEmpty()) {
                            val updatedSidecar = UploadMetadataSidecar(
                                taskId = taskId,
                                originalName = originalName,
                                safeName = validSafeName,
                                relativePath = "$cleanAgent/$dateFolder/$validSafeName",
                                sizeBytes = fileSize,
                                mimeType = mimeType,
                                category = category,
                                sha256 = sha256,
                                uploadedAtIso = DateTimeFormatter.ISO_INSTANT.format(
                                    Instant.ofEpochMilli(nowStart).atOffset(ZoneOffset.UTC)
                                ),
                                targetAgent = cleanAgent,
                                sourceKind = sourceKind,
                                exifStripped = exifStripped,
                                resizedMaxPx = resizedMaxPx,
                                derivedArtifacts = derivedArtifacts
                            )
                            val updatedJson = json.encodeToString(UploadMetadataSidecar.serializer(), updatedSidecar)
                            val channelRes = sshRepository.openSftpChannel()
                            if (channelRes is SshResult.Success) {
                                runCatching {
                                    channelRes.data.use { ch ->
                                        ch.writeSmallTextFile(
                                            remotePath = remoteMetaPath,
                                            content = updatedJson,
                                            permissionsMode = SftpTransferChannel.DEFAULT_FILE_PERMISSIONS
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val delivered = currentItem.copy(
                        bytesSent = fileSize,
                        remoteFinalPath = verifyRes.data.finalRemotePath,
                        derivedArtifactPaths = derivedArtifacts,
                        state = UploadState.DELIVERED,
                        errorMessage = null,
                        errorCode = null,
                        updatedAtEpochMs = clockMs()
                    )
                    SafeLogger.i(TAG, "Delivered upload taskId=$taskId bytes=$fileSize agent=$cleanAgent")
                    onItemUpdated(delivered)
                    SingleUploadOutcome.Delivered(delivered)
                }
                is SshResult.Failure -> {
                    val failed = failFromSshResult(currentItem, verifyRes)
                    if (failed.item.errorCode == UploadErrorCode.HASH_MISMATCH) {
                        runCatching {
                            serverInboxClient.cleanupRemotePart(
                                inboxRootRealPath = storageSnapshot.inboxRootRealPath,
                                targetDirRealPath = storageSnapshot.targetDirRealPath,
                                partFileName = partFileName,
                                metaFileName = metaFileName
                            )
                        }
                    }
                    onItemUpdated(failed.item)
                    failed
                }
            }
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                val root = inboxRootPath
                val dir = targetDirPath
                if (root != null && dir != null) {
                    runCatching {
                        serverInboxClient.cleanupRemotePart(
                            inboxRootRealPath = root,
                            targetDirRealPath = dir,
                            partFileName = partFileName,
                            metaFileName = metaFileName
                        )
                    }
                }
                val cancelled = currentItem.copy(
                    state = UploadState.CANCELLED,
                    errorMessage = "Unggahan dibatalkan oleh pengguna.",
                    errorCode = UploadErrorCode.CANCELLED,
                    updatedAtEpochMs = clockMs()
                )
                onItemUpdated(cancelled)
            }
            throw ce
        }
    }

    private fun failFromSshResult(
        item: UploadTaskItem,
        failure: SshResult.Failure
    ): SingleUploadOutcome.Failed {
        val (errorCode, isTransient) = when (failure) {
            is SshResult.Failure.NetworkUnreachable -> UploadErrorCode.SSH_DISCONNECTED to true
            is SshResult.Failure.HostKeyUntrusted,
            is SshResult.Failure.HostKeyMismatch,
            is SshResult.Failure.AuthenticationFailed -> UploadErrorCode.HOST_KEY_BLOCKED to false
            is SshResult.Failure.CommandRejected -> {
                val code = when {
                    failure.message.contains("SHA-256", ignoreCase = true) -> UploadErrorCode.HASH_MISMATCH
                    failure.message.contains("200 MB", ignoreCase = true) -> UploadErrorCode.FILE_TOO_LARGE
                    failure.message.contains("5 GB", ignoreCase = true) -> UploadErrorCode.INBOX_QUOTA_EXCEEDED
                    failure.message.contains("2 GB", ignoreCase = true) -> UploadErrorCode.SERVER_DISK_LOW
                    failure.message.contains("inbox", ignoreCase = true) -> UploadErrorCode.CONTAINMENT_VIOLATION
                    else -> UploadErrorCode.IO_FAILURE
                }
                code to false
            }
            is SshResult.Failure.UnknownError -> UploadErrorCode.IO_FAILURE to true
        }

        val failedItem = item.copy(
            state = UploadState.FAILED,
            errorMessage = failure.message,
            errorCode = errorCode,
            updatedAtEpochMs = clockMs()
        )
        SafeLogger.w(TAG, "Upload failed taskId=${item.taskId} code=$errorCode transient=$isTransient")
        return SingleUploadOutcome.Failed(item = failedItem, isTransient = isTransient)
    }

    private companion object {
        const val TAG = "SingleUploadRunner"
        const val PROGRESS_BYTE_STEP = 64L * 1024L
        const val PROGRESS_TIME_STEP_MS = 120L
    }
}
