package com.roxymayford.roxterm.data.upload

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.UploadErrorCode
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadQuotaValidation
import com.roxymayford.roxterm.domain.model.UploadSourceKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID

/**
 * Hasil staging lokal satu berkas ke direktori privat aplikasi sebelum SFTP dimulai.
 */
sealed interface LocalStagingResult {
    data class Ready(
        val taskId: String,
        val stagingFile: File,
        val originalName: String,
        val safeName: String,
        val dateFolder: String,
        val mimeType: String,
        val category: UploadFileCategory,
        val sizeBytes: Long,
        val sha256: String,
        val sourceKind: UploadSourceKind
    ) : LocalStagingResult

    data class Rejected(
        val errorCode: UploadErrorCode,
        val message: String
    ) : LocalStagingResult
}

/**
 * Menyalin berkas terpilih (`Photo Picker`, `SAF`, atau `Share Sheet`) ke cache privat `filesDir/upload_staging/`
 * secara streaming sambil memvalidasi batas 200 MB dan menghitung hash SHA-256.
 */
class LocalFileStager private constructor(
    private val stagingRootDir: File,
    private val contentResolverProvider: () -> ContentResolver?,
    private val dispatchers: AppDispatchers,
    private val clockMs: () -> Long
) {

    constructor(
        context: Context,
        dispatchers: AppDispatchers = DefaultAppDispatchers,
        clockMs: () -> Long = System::currentTimeMillis
    ) : this(
        stagingRootDir = File(context.applicationContext.filesDir, STAGING_DIR_NAME),
        contentResolverProvider = { context.applicationContext.contentResolver },
        dispatchers = dispatchers,
        clockMs = clockMs
    )

    internal constructor(
        stagingRootDir: File,
        dispatchers: AppDispatchers = DefaultAppDispatchers,
        clockMs: () -> Long = System::currentTimeMillis
    ) : this(
        stagingRootDir = stagingRootDir,
        contentResolverProvider = { null },
        dispatchers = dispatchers,
        clockMs = clockMs
    )

    private val secureRandom = SecureRandom()

    /**
     * Menyalin isi [uri] ke berkas staging privat dan menghitung hash SHA-256 secara streaming (`64 KiB` buffer).
     */
    suspend fun stageFromUri(
        uri: Uri,
        sourceKind: UploadSourceKind
    ): LocalStagingResult = withContext(dispatchers.io) {
        val resolver = contentResolverProvider()
            ?: return@withContext LocalStagingResult.Rejected(
                errorCode = UploadErrorCode.IO_FAILURE,
                message = "ContentResolver tidak tersedia."
            )
        val taskId = UUID.randomUUID().toString()
        val nowMs = clockMs()

        val metadata = queryUriMetadata(uri)
        val originalName = ShellQuoteEscaper.sanitizeOriginalFileName(metadata.displayName)
        val mimeType = resolver.getType(uri)?.trim()?.ifEmpty { null } ?: DEFAULT_MIME_TYPE
        val rawExtension = originalName.substringAfterLast('.', missingDelimiterValue = "")
            .ifBlank { MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType).orEmpty() }
        val safeExtension = ShellQuoteEscaper.sanitizeExtension(rawExtension, mimeType)
        val category = UploadQuotaPolicy.classifyFile(safeExtension, mimeType)

        if (metadata.reportedSizeBytes != null) {
            val sizeCheck = UploadQuotaPolicy.validateLocalFileSize(originalName, metadata.reportedSizeBytes)
            if (sizeCheck is UploadQuotaValidation.Rejected) {
                return@withContext LocalStagingResult.Rejected(sizeCheck.errorCode, sizeCheck.message)
            }
        }

        if (!stagingRootDir.exists() && !stagingRootDir.mkdirs()) {
            return@withContext LocalStagingResult.Rejected(
                errorCode = UploadErrorCode.IO_FAILURE,
                message = "Gagal menyiapkan direktori sementara staging di perangkat."
            )
        }

        val randomHex4 = generateRandomHex4()
        val safeName = ShellQuoteEscaper.buildSafeServerFileName(
            epochMillis = nowMs,
            extension = safeExtension,
            randomHex4 = randomHex4
        )
        val dateFolder = ShellQuoteEscaper.formatUtcDateFolder(nowMs)
        val stagingFile = File(stagingRootDir, "${taskId}_$safeName")

        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var copiedBytes = 0L
            val buffer = ByteArray(COPY_BUFFER_BYTES)

            val inputStream = resolver.openInputStream(uri)
                ?: return@withContext LocalStagingResult.Rejected(
                    errorCode = UploadErrorCode.LOCAL_FILE_MISSING,
                    message = "Tidak dapat membuka file '$originalName' dari penyimpanan perangkat."
                )

            inputStream.use { input ->
                stagingFile.outputStream().buffered().use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        copiedBytes += read
                        if (copiedBytes > UploadQuotaPolicy.MAX_FILE_BYTES) {
                            stagingFile.delete()
                            return@withContext LocalStagingResult.Rejected(
                                errorCode = UploadErrorCode.FILE_TOO_LARGE,
                                message = "File '$originalName' melebihi batas maksimal 200 MB."
                            )
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }

            val sha256 = digest.digest().joinToString("") { b -> String.format(Locale.ROOT, "%02x", b) }
            SafeLogger.i(TAG, "Staged local file taskId=$taskId bytes=$copiedBytes category=$category")

            LocalStagingResult.Ready(
                taskId = taskId,
                stagingFile = stagingFile,
                originalName = originalName,
                safeName = safeName,
                dateFolder = dateFolder,
                mimeType = mimeType,
                category = category,
                sizeBytes = copiedBytes,
                sha256 = sha256,
                sourceKind = sourceKind
            )
        } catch (ce: CancellationException) {
            stagingFile.delete()
            throw ce
        } catch (se: SecurityException) {
            stagingFile.delete()
            SafeLogger.w(TAG, "Permission denied reading selected file URI", se)
            LocalStagingResult.Rejected(
                errorCode = UploadErrorCode.LOCAL_FILE_MISSING,
                message = "Izin akses untuk membaca '$originalName' ditolak atau kedaluwarsa."
            )
        } catch (ioe: IOException) {
            stagingFile.delete()
            SafeLogger.w(TAG, "IO failure while staging selected file", ioe)
            LocalStagingResult.Rejected(
                errorCode = UploadErrorCode.IO_FAILURE,
                message = "Gagal menyalin '$originalName': ${ioe.message ?: "IO error"}."
            )
        }
    }

    /**
     * Menghapus berkas staging lokal tertentu setelah unggahan selesai atau dibatalkan.
     */
    fun deleteStagingFile(path: String) {
        if (path.isBlank()) return
        runCatching {
            val file = File(path)
            if (file.canonicalPath.startsWith(stagingRootDir.canonicalPath + File.separator) && file.exists()) {
                file.delete()
            }
        }
    }

    /**
     * Memastikan [path] menunjuk berkas staging valid di dalam `filesDir/upload_staging/` sebelum di-resume.
     */
    fun resolveExistingStagingFile(path: String): File? {
        if (path.isBlank()) return null
        return runCatching {
            val file = File(path)
            if (file.canonicalPath.startsWith(stagingRootDir.canonicalPath + File.separator) && file.isFile) {
                file
            } else {
                null
            }
        }.getOrNull()
    }

    private fun queryUriMetadata(uri: Uri): UriMetadata {
        val resolver = contentResolverProvider() ?: return UriMetadata(uri.lastPathSegment, null)
        var displayName: String? = uri.lastPathSegment
        var reportedSize: Long? = null

        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        val size = cursor.getLong(sizeIdx)
                        if (size >= 0L) {
                            reportedSize = size
                        }
                    }
                }
            }
        }
        return UriMetadata(displayName = displayName, reportedSizeBytes = reportedSize)
    }

    private fun generateRandomHex4(): String {
        val value = secureRandom.nextInt(0x10000)
        return String.format(Locale.ROOT, "%04x", value)
    }

    private data class UriMetadata(
        val displayName: String?,
        val reportedSizeBytes: Long?
    )

    private companion object {
        const val TAG = "LocalFileStager"
        const val STAGING_DIR_NAME = "upload_staging"
        const val DEFAULT_MIME_TYPE = "application/octet-stream"
        const val COPY_BUFFER_BYTES = 64 * 1024
    }
}
