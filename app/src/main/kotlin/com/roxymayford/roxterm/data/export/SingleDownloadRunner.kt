package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.domain.model.DownloadErrorCode
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.model.DownloadState
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import com.roxymayford.roxterm.domain.model.DownloadVerificationStatus
import com.roxymayford.roxterm.domain.model.SingleDownloadOutcome
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.RemoteStatInfo
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Orkestrator unduhan satu berkas Outbox:
 * 1. Validasi kontainment path & bebas symlink di server (`canonicalize` + rantai `lstat`).
 * 2. Resume unduhan ke `.part` lokal lewat `RemoteFile.read(offset)` (reset jika `mtime`/ukuran berubah).
 * 3. Verifikasi `SHA-256` lokal vs `sha256sum` server (`30..300s`, fallback `verify_skipped` saat timeout).
 * 4. Penyimpanan atomik ke `MediaStore.Downloads` lewat [FileSaver].
 */
class SingleDownloadRunner(
    private val sshRepository: SshRepository,
    private val fileSaver: FileSaver,
    private val serverHashClient: ServerExportHashClient = ServerExportHashClient(sshRepository),
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val usableSpaceProvider: (File) -> Long = { dir -> dir.usableSpace },
    private val totalSpaceProvider: (File) -> Long = { dir -> dir.totalSpace }
) {

    /**
     * Mengunduh satu entri [task] ke staging `.part`, memverifikasi hash, lalu menyimpannya ke Downloads.
     */
    suspend fun downloadSingleFile(
        task: DownloadTaskItem,
        verifySha256: Boolean,
        savePerAgentSubfolder: Boolean,
        onItemUpdated: suspend (DownloadTaskItem) -> Unit
    ): SingleDownloadOutcome = withContext(dispatchers.io) {
        val normRoot = runCatching {
            OutboxPathValidator.validateNormalizedAbsolutePath(task.allowedRootPath)
        }.getOrElse { err ->
            return@withContext permanentFail(
                task = task,
                errorCode = DownloadErrorCode.CONTAINMENT_VIOLATION,
                message = err.message ?: "Path akar Outbox tidak valid.",
                onItemUpdated = onItemUpdated
            )
        }

        val parentDir = task.remotePath.substringBeforeLast('/')
        val leafName = task.remotePath.substringAfterLast('/')
        val validatedRemotePath = runCatching {
            OutboxPathValidator.validateServerLeafEntryPath(
                parentDir = parentDir,
                leafName = leafName,
                allowedRoot = normRoot
            )
        }.getOrElse { err ->
            return@withContext permanentFail(
                task = task,
                errorCode = DownloadErrorCode.CONTAINMENT_VIOLATION,
                message = err.message ?: "Path berkas server tidak berada dalam akar yang diizinkan.",
                onItemUpdated = onItemUpdated
            )
        }

        val preSizeViolation = DownloadQuotaPolicy.validateDownloadSize(
            fileName = task.sanitizedFileName,
            sizeBytes = task.totalBytes
        )
        if (preSizeViolation != null) {
            return@withContext permanentFail(
                task = task,
                errorCode = DownloadErrorCode.FILE_TOO_LARGE,
                message = preSizeViolation,
                onItemUpdated = onItemUpdated
            )
        }

        val partFile = File(task.localPartPath)
        var currentItem = task.copy(
            remotePath = validatedRemotePath,
            allowedRootPath = normRoot,
            state = DownloadState.DOWNLOADING,
            errorCode = null,
            errorMessage = null,
            updatedAtEpochMs = clockMs()
        )

        val channel = when (val openRes = sshRepository.openSftpChannel()) {
            is SshResult.Success -> openRes.data
            is SshResult.Failure -> {
                val failed = failFromSshResult(currentItem, openRes)
                onItemUpdated(failed.item)
                return@withContext failed
            }
        }

        val remoteStat = try {
            channel.use { sftp ->
                val leafStat = when (
                    val statRes = validateContainmentChainAndStatLeaf(
                        channel = sftp,
                        allowedRoot = normRoot,
                        parentDir = parentDir,
                        leafPath = validatedRemotePath
                    )
                ) {
                    is SshResult.Success -> statRes.data
                    is SshResult.Failure -> {
                        val code = mapSecurityFailureCode(statRes)
                        val isTransient = statRes is SshResult.Failure.NetworkUnreachable ||
                            statRes is SshResult.Failure.UnknownError
                        val failedItem = currentItem.copy(
                            state = DownloadState.FAILED,
                            errorCode = code,
                            errorMessage = statRes.message,
                            updatedAtEpochMs = clockMs()
                        )
                        if (!isTransient) {
                            runCatching { partFile.delete() }
                        }
                        onItemUpdated(failedItem)
                        return@withContext SingleDownloadOutcome.Failed(failedItem, isTransient = isTransient)
                    }
                }

                val liveSizeViolation = DownloadQuotaPolicy.validateDownloadSize(
                    fileName = currentItem.sanitizedFileName,
                    sizeBytes = leafStat.sizeBytes
                )
                if (liveSizeViolation != null) {
                    runCatching { partFile.delete() }
                    return@withContext permanentFail(
                        task = currentItem,
                        errorCode = DownloadErrorCode.FILE_TOO_LARGE,
                        message = liveSizeViolation,
                        onItemUpdated = onItemUpdated
                    )
                }

                val resumeOffset = resolveResumeOffset(
                    partFile = partFile,
                    previousTotalBytes = currentItem.totalBytes,
                    previousModifiedSec = currentItem.remoteModifiedAtEpochSec,
                    liveStat = leafStat
                )

                val remainingBytes = (leafStat.sizeBytes - resumeOffset).coerceAtLeast(0L)
                val stagingParent = partFile.parentFile?.apply { mkdirs() } ?: partFile.absoluteFile.parentFile
                if (stagingParent != null) {
                    val totalCap = totalSpaceProvider(stagingParent)
                    val freeCap = usableSpaceProvider(stagingParent)
                    if (totalCap > 0L && freeCap < remainingBytes + DownloadQuotaPolicy.MIN_FREE_STORAGE_MARGIN_BYTES) {
                        return@withContext permanentFail(
                            task = currentItem,
                            errorCode = DownloadErrorCode.LOCAL_DISK_FULL,
                            message = "Penyimpanan internal HP tidak mencukupi untuk mengunduh berkas ini.",
                            onItemUpdated = onItemUpdated
                        )
                    }
                }

                currentItem = currentItem.copy(
                    totalBytes = leafStat.sizeBytes,
                    bytesDownloaded = resumeOffset,
                    remoteModifiedAtEpochSec = leafStat.modifiedAtEpochSec,
                    verificationStatus = DownloadVerificationStatus.PENDING,
                    updatedAtEpochMs = clockMs()
                )
                onItemUpdated(currentItem)

                if (leafStat.sizeBytes == 0L || resumeOffset < leafStat.sizeBytes) {
                    var lastReportedBytes = resumeOffset
                    var lastReportedTimeMs = 0L
                    val progressChannel = Channel<DownloadTaskItem>(Channel.CONFLATED)
                    val downloadRes = coroutineScope {
                        launch {
                            for (snapshot in progressChannel) {
                                onItemUpdated(snapshot)
                            }
                        }
                        try {
                            sftp.downloadFileFromOffset(
                                remotePath = validatedRemotePath,
                                localPartFile = partFile,
                                resumeOffset = resumeOffset,
                                onProgressBytes = { received ->
                                    val now = clockMs()
                                    val deltaBytes = received - lastReportedBytes
                                    val deltaMs = now - lastReportedTimeMs
                                    if (received >= leafStat.sizeBytes ||
                                        deltaBytes >= PROGRESS_BYTE_STEP ||
                                        deltaMs >= PROGRESS_TIME_STEP_MS
                                    ) {
                                        lastReportedBytes = received
                                        lastReportedTimeMs = now
                                        val snapshot = currentItem.copy(
                                            bytesDownloaded = received.coerceIn(0L, leafStat.sizeBytes),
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

                    if (downloadRes is SshResult.Failure) {
                        val failed = failFromSshResult(currentItem, downloadRes)
                        onItemUpdated(failed.item)
                        return@withContext failed
                    }
                }
                leafStat
            }
        } catch (ce: CancellationException) {
            // Biarkan .part tetap ada; penghapusan .part hanya dilakukan saat pembatalan eksplisit oleh pengguna.
            throw ce
        }

        if (!partFile.isFile || partFile.length() != remoteStat.sizeBytes) {
            runCatching { partFile.delete() }
            return@withContext permanentFail(
                task = currentItem,
                errorCode = DownloadErrorCode.IO_FAILURE,
                message = "Ukuran file .part hasil unduhan tidak sesuai ukuran server (${remoteStat.sizeBytes} B).",
                onItemUpdated = onItemUpdated
            )
        }

        currentItem = currentItem.copy(
            bytesDownloaded = remoteStat.sizeBytes,
            state = DownloadState.VERIFYING,
            updatedAtEpochMs = clockMs()
        )
        onItemUpdated(currentItem)

        val localSha = runCatching { computeFileSha256Hex(partFile) }.getOrElse { err ->
            return@withContext permanentFail(
                task = currentItem,
                errorCode = DownloadErrorCode.IO_FAILURE,
                message = "Gagal menghitung SHA-256 lokal: ${err.message ?: "I/O error"}",
                onItemUpdated = onItemUpdated
            )
        }

        val (verificationStatus, verificationNote, serverSha) = if (!verifySha256) {
            Triple(
                DownloadVerificationStatus.VERIFY_SKIPPED,
                "Verifikasi SHA-256 dinonaktifkan di Pengaturan.",
                ""
            )
        } else {
            when (
                val hashRes = serverHashClient.computeRemoteSha256(
                    allowedRoot = normRoot,
                    remotePath = validatedRemotePath,
                    fileSizeBytes = remoteStat.sizeBytes
                )
            ) {
                is ServerSha256Result.Computed -> {
                    if (!hashRes.sha256Hex.equals(localSha, ignoreCase = true)) {
                        runCatching { partFile.delete() }
                        val mismatchItem = currentItem.copy(
                            state = DownloadState.FAILED,
                            localSha256 = localSha,
                            serverSha256 = hashRes.sha256Hex,
                            verificationStatus = DownloadVerificationStatus.FAILED_MISMATCH,
                            verificationNote = "Hash SHA-256 berbeda dengan server.",
                            errorCode = DownloadErrorCode.HASH_MISMATCH,
                            errorMessage = "Verifikasi SHA-256 gagal (HASH_MISMATCH). Berkas dibuang demi keamanan.",
                            updatedAtEpochMs = clockMs()
                        )
                        SafeLogger.w(TAG, "Download HASH_MISMATCH taskId=${currentItem.taskId}")
                        onItemUpdated(mismatchItem)
                        return@withContext SingleDownloadOutcome.Failed(mismatchItem, isTransient = false)
                    }
                    Triple(DownloadVerificationStatus.VERIFIED, null, hashRes.sha256Hex)
                }
                ServerSha256Result.TimedOut -> {
                    SafeLogger.w(TAG, "Server sha256sum timed out for taskId=${currentItem.taskId}; saving with verify_skipped")
                    Triple(
                        DownloadVerificationStatus.VERIFY_SKIPPED,
                        "Verifikasi SHA-256 server melebihi batas waktu; file tetap disimpan (verify_skipped).",
                        ""
                    )
                }
                is ServerSha256Result.Unavailable -> {
                    Triple(
                        DownloadVerificationStatus.VERIFY_SKIPPED,
                        "Verifikasi server dilewati: ${hashRes.reason}",
                        ""
                    )
                }
                is ServerSha256Result.Rejected -> {
                    runCatching { partFile.delete() }
                    val code = if (hashRes.reason.contains("symlink", ignoreCase = true)) {
                        DownloadErrorCode.SYMLINK_BLOCKED
                    } else if (hashRes.reason.contains("tidak ditemukan", ignoreCase = true)) {
                        DownloadErrorCode.REMOTE_FILE_MISSING
                    } else {
                        DownloadErrorCode.CONTAINMENT_VIOLATION
                    }
                    return@withContext permanentFail(
                        task = currentItem.copy(localSha256 = localSha),
                        errorCode = code,
                        message = hashRes.reason,
                        onItemUpdated = onItemUpdated
                    )
                }
                is ServerSha256Result.NetworkError -> {
                    // Pertahankan .part agar percobaan berikutnya tidak mengunduh ulang dari awal.
                    val retryItem = currentItem.copy(
                        state = DownloadState.FAILED,
                        localSha256 = localSha,
                        errorCode = DownloadErrorCode.SSH_DISCONNECTED,
                        errorMessage = hashRes.reason,
                        updatedAtEpochMs = clockMs()
                    )
                    onItemUpdated(retryItem)
                    return@withContext SingleDownloadOutcome.Failed(retryItem, isTransient = true)
                }
            }
        }

        val saveRes = fileSaver.saveDownloadedPart(
            partFile = partFile,
            rawFileName = currentItem.originalRawName,
            agentSession = currentItem.agentSession,
            relativePath = currentItem.relativePath,
            perAgentSubfolder = savePerAgentSubfolder
        )

        return@withContext saveRes.fold(
            onSuccess = { saved ->
                runCatching { partFile.delete() }
                val completedItem = currentItem.copy(
                    state = DownloadState.SAVED,
                    savedMediaUri = saved.contentUri,
                    savedDisplayName = saved.savedDisplayName,
                    savedRelativePath = saved.savedRelativePath,
                    mimeType = saved.mimeType,
                    localSha256 = localSha,
                    serverSha256 = serverSha,
                    verificationStatus = verificationStatus,
                    verificationNote = verificationNote,
                    errorCode = null,
                    errorMessage = null,
                    updatedAtEpochMs = clockMs()
                )
                SafeLogger.i(TAG, "Saved download taskId=${completedItem.taskId} bytes=${remoteStat.sizeBytes}")
                onItemUpdated(completedItem)
                SingleDownloadOutcome.Saved(completedItem)
            },
            onFailure = { err ->
                val msg = err.message ?: "Gagal menyimpan berkas ke Downloads HP."
                val isSpace = msg.contains("space", ignoreCase = true) ||
                    msg.contains("ENOSPC", ignoreCase = true) ||
                    msg.contains("penuh", ignoreCase = true)
                permanentFail(
                    task = currentItem.copy(
                        localSha256 = localSha,
                        serverSha256 = serverSha,
                        verificationStatus = verificationStatus,
                        verificationNote = verificationNote
                    ),
                    errorCode = if (isSpace) DownloadErrorCode.LOCAL_DISK_FULL else DownloadErrorCode.MEDIASTORE_WRITE_FAILED,
                    message = msg,
                    onItemUpdated = onItemUpdated
                )
            }
        )
    }

    private suspend fun validateContainmentChainAndStatLeaf(
        channel: SftpTransferChannel,
        allowedRoot: String,
        parentDir: String,
        leafPath: String
    ): SshResult<RemoteStatInfo> {
        val rootStatRes = channel.lstatOrNull(allowedRoot)
        if (rootStatRes is SshResult.Failure) return rootStatRes
        val rootStat = (rootStatRes as SshResult.Success).data
            ?: return SshResult.Failure.CommandRejected("Direktori akar '$allowedRoot' tidak ditemukan.")
        if (rootStat.type == RemoteFileType.SYMLINK || rootStat.type != RemoteFileType.DIRECTORY) {
            return SshResult.Failure.CommandRejected("Direktori akar tidak valid atau merupakan symlink.")
        }

        val rootRealRes = channel.canonicalize(allowedRoot)
        if (rootRealRes is SshResult.Failure) return rootRealRes
        val rootReal = (rootRealRes as SshResult.Success).data.trimEnd('/').ifEmpty { "/" }

        val dirChain = OutboxPathValidator.buildContainmentChain(allowedRoot, parentDir)
        for (idx in 1 until dirChain.size) {
            val segmentPath = dirChain[idx]
            val segStatRes = channel.lstatOrNull(segmentPath)
            if (segStatRes is SshResult.Failure) return segStatRes
            val segStat = (segStatRes as SshResult.Success).data
                ?: return SshResult.Failure.CommandRejected("Direktori '$segmentPath' tidak ditemukan.")
            if (segStat.type == RemoteFileType.SYMLINK) {
                return SshResult.Failure.CommandRejected("Symlink pada direktori '$segmentPath' diblokir demi keamanan.")
            }
            if (segStat.type != RemoteFileType.DIRECTORY) {
                return SshResult.Failure.CommandRejected("Segmen '$segmentPath' bukan direktori.")
            }
        }

        val parentRealRes = channel.canonicalize(parentDir)
        if (parentRealRes is SshResult.Failure) return parentRealRes
        val parentReal = (parentRealRes as SshResult.Success).data.trimEnd('/').ifEmpty { "/" }
        if (parentReal != rootReal && !parentReal.startsWith("$rootReal/")) {
            return SshResult.Failure.CommandRejected("Direktori berada di luar akar Outbox yang diizinkan.")
        }

        val leafStatRes = channel.lstatOrNull(leafPath)
        if (leafStatRes is SshResult.Failure) return leafStatRes
        val leafStat = (leafStatRes as SshResult.Success).data
            ?: return SshResult.Failure.CommandRejected("Berkas tidak ditemukan di server.")
        if (leafStat.type == RemoteFileType.SYMLINK) {
            return SshResult.Failure.CommandRejected("Unduhan symlink diblokir demi keamanan.")
        }
        if (leafStat.type != RemoteFileType.REGULAR) {
            return SshResult.Failure.CommandRejected("Hanya berkas reguler yang dapat diunduh sebagai file.")
        }
        return SshResult.Success(leafStat)
    }

    private fun resolveResumeOffset(
        partFile: File,
        previousTotalBytes: Long,
        previousModifiedSec: Long,
        liveStat: RemoteStatInfo
    ): Long {
        if (!partFile.isFile) return 0L
        val localLen = partFile.length()
        if (localLen <= 0L) return 0L
        val sameSize = previousTotalBytes <= 0L || previousTotalBytes == liveStat.sizeBytes
        val sameMtime = previousModifiedSec <= 0L || previousModifiedSec == liveStat.modifiedAtEpochSec
        return if (sameSize && sameMtime && localLen <= liveStat.sizeBytes) {
            localLen
        } else {
            runCatching { partFile.delete() }
            0L
        }
    }

    private suspend fun permanentFail(
        task: DownloadTaskItem,
        errorCode: DownloadErrorCode,
        message: String,
        onItemUpdated: suspend (DownloadTaskItem) -> Unit
    ): SingleDownloadOutcome.Failed {
        val failed = task.copy(
            state = DownloadState.FAILED,
            errorCode = errorCode,
            errorMessage = message,
            updatedAtEpochMs = clockMs()
        )
        SafeLogger.w(TAG, "Download permanent failure taskId=${task.taskId} code=$errorCode")
        onItemUpdated(failed)
        return SingleDownloadOutcome.Failed(failed, isTransient = false)
    }

    private fun failFromSshResult(
        item: DownloadTaskItem,
        failure: SshResult.Failure
    ): SingleDownloadOutcome.Failed {
        val (code, transient) = when (failure) {
            is SshResult.Failure.NetworkUnreachable -> DownloadErrorCode.SSH_DISCONNECTED to true
            is SshResult.Failure.HostKeyUntrusted,
            is SshResult.Failure.HostKeyMismatch,
            is SshResult.Failure.AuthenticationFailed -> DownloadErrorCode.HOST_KEY_BLOCKED to false
            is SshResult.Failure.CommandRejected -> mapSecurityFailureCode(failure) to false
            is SshResult.Failure.UnknownError -> DownloadErrorCode.IO_FAILURE to true
        }
        val failedItem = item.copy(
            state = DownloadState.FAILED,
            errorCode = code,
            errorMessage = failure.message,
            updatedAtEpochMs = clockMs()
        )
        SafeLogger.w(TAG, "Download failed taskId=${item.taskId} code=$code transient=$transient")
        return SingleDownloadOutcome.Failed(failedItem, isTransient = transient)
    }

    private fun mapSecurityFailureCode(failure: SshResult.Failure): DownloadErrorCode {
        val msg = failure.message
        return when {
            msg.contains("symlink", ignoreCase = true) -> DownloadErrorCode.SYMLINK_BLOCKED
            msg.contains("tidak ditemukan", ignoreCase = true) -> DownloadErrorCode.REMOTE_FILE_MISSING
            msg.contains("penuh", ignoreCase = true) ||
                msg.contains("space", ignoreCase = true) -> DownloadErrorCode.LOCAL_DISK_FULL
            msg.contains("2 GB", ignoreCase = true) -> DownloadErrorCode.FILE_TOO_LARGE
            msg.contains("akar", ignoreCase = true) ||
                msg.contains("kontainment", ignoreCase = true) -> DownloadErrorCode.CONTAINMENT_VIOLATION
            else -> DownloadErrorCode.IO_FAILURE
        }
    }

    private fun computeFileSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(HASH_BUFFER_BYTES)
        file.inputStream().buffered(HASH_BUFFER_BYTES).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { b -> "%02x".format(b) }
    }

    private companion object {
        const val TAG = "SingleDownloadRunner"
        const val PROGRESS_BYTE_STEP = 64L * 1024L
        const val PROGRESS_TIME_STEP_MS = 120L
        const val HASH_BUFFER_BYTES = 64 * 1024
    }
}
