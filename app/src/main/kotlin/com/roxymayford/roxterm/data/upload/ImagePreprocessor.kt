package com.roxymayford.roxterm.data.upload

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import androidx.exifinterface.media.ExifInterface
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Representasi transformasi geometri berbasis tag orientasi EXIF gambar.
 */
data class OrientationTransform(
    val degrees: Float,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false
)

/**
 * Kontrak backend pemrosesan bitmap & thumbnail agar logika sanitasi EXIF serta penskalaan dapat diuji di JVM.
 */
interface MediaBitmapBackend {
    /**
     * Memutar gambar sesuai [transform], opsional mengecilkan sisi terpanjang ke [maxLongestPx],
     * serta menulis gambar baru bebas EXIF ke [outputFile] dan mengembalikan MIME/ekstensi output.
     */
    fun decodeTransformAndWriteClean(
        sourceFile: File,
        outputFile: File,
        transform: OrientationTransform,
        maxLongestPx: Int?,
        preferPng: Boolean
    ): EncodedImageInfo?

    /**
     * Membuat thumbnail JPEG berukuran maks [maxLongestPx] dari berkas gambar atau frame ke-1 video.
     */
    fun generateThumbnail(
        sourceFile: File,
        thumbOutputFile: File,
        isVideo: Boolean,
        transform: OrientationTransform,
        maxLongestPx: Int = UploadQuotaPolicy.THUMBNAIL_MAX_DIM_PX
    ): Boolean
}

data class EncodedImageInfo(
    val mimeType: String,
    val extension: String,
    val width: Int,
    val height: Int
)

/**
 * Hasil praproses satu gambar sebelum diunggah lewat SFTP.
 */
data class PreprocessedImageResult(
    val updatedStagingFile: File,
    val updatedSafeName: String,
    val updatedMimeType: String,
    val updatedSizeBytes: Long,
    val updatedSha256: String,
    val exifStripped: Boolean,
    val resizedMaxPx: Int?
)

/**
 * Pengolah privasi foto dan pembuat thumbnail lokal Tahap U4:
 * - Memutar piksel sesuai orientasi EXIF lalu menghapus seluruh tag EXIF/GPS secara default (`stripExif = true`),
 * - Mendukung opsi pengecilan ke sisi terpanjang `1568 px` (JPEG ~85%),
 * - Mempertahankan GIF animasi bila tidak di-resize,
 * - Menghasilkan thumbnail lokal `<= 256 px` untuk pratinjau UI pada gambar dan video.
 */
class ImagePreprocessor internal constructor(
    private val thumbsDir: File,
    private val bitmapBackend: MediaBitmapBackend,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) {

    constructor(
        context: Context,
        dispatchers: AppDispatchers = DefaultAppDispatchers
    ) : this(
        thumbsDir = File(context.applicationContext.filesDir, THUMBS_DIR_NAME),
        bitmapBackend = AndroidMediaBitmapBackend(),
        dispatchers = dispatchers
    )

    /**
     * Menerapkan sanitasi EXIF/GPS & rotasi orientasi (serta opsi resize `1568 px`) pada berkas gambar
     * staging yang sudah tersimpan di cache privat aplikasi.
     */
    suspend fun preprocessImageForUpload(
        stagingFile: File,
        currentSafeName: String,
        currentMimeType: String,
        stripExifAndGps: Boolean,
        resize1568: Boolean
    ): PreprocessedImageResult = withContext(dispatchers.io) {
        if (!stagingFile.isFile) {
            return@withContext PreprocessedImageResult(
                updatedStagingFile = stagingFile,
                updatedSafeName = currentSafeName,
                updatedMimeType = currentMimeType,
                updatedSizeBytes = 0L,
                updatedSha256 = "",
                exifStripped = false,
                resizedMaxPx = null
            )
        }

        val animatedGif = currentMimeType.equals("image/gif", ignoreCase = true) ||
            currentSafeName.endsWith(".gif", ignoreCase = true)
        if (animatedGif && !resize1568 && isAnimatedGifFile(stagingFile)) {
            SafeLogger.i(TAG, "Preserving animated GIF without lossy re-encode")
            return@withContext PreprocessedImageResult(
                updatedStagingFile = stagingFile,
                updatedSafeName = currentSafeName,
                updatedMimeType = "image/gif",
                updatedSizeBytes = stagingFile.length(),
                updatedSha256 = computeFileSha256(stagingFile),
                exifStripped = false,
                resizedMaxPx = null
            )
        }

        val orientation = readExifOrientation(stagingFile)
        val transform = orientationToTransform(orientation)
        val needsPixelRewrite = stripExifAndGps || resize1568 || orientation != ExifInterface.ORIENTATION_NORMAL

        if (!needsPixelRewrite) {
            return@withContext PreprocessedImageResult(
                updatedStagingFile = stagingFile,
                updatedSafeName = currentSafeName,
                updatedMimeType = currentMimeType,
                updatedSizeBytes = stagingFile.length(),
                updatedSha256 = computeFileSha256(stagingFile),
                exifStripped = false,
                resizedMaxPx = null
            )
        }

        val preferPng = !resize1568 &&
            (
                currentMimeType.equals("image/png", ignoreCase = true) ||
                    currentSafeName.endsWith(".png", ignoreCase = true)
                )
        val targetMaxPx = if (resize1568) UploadQuotaPolicy.IMAGE_RESIZE_MAX_DIM_PX else null

        val tempOut = File(stagingFile.parentFile, "${stagingFile.name}.clean_tmp")
        val encoded = runCatching {
            bitmapBackend.decodeTransformAndWriteClean(
                sourceFile = stagingFile,
                outputFile = tempOut,
                transform = transform,
                maxLongestPx = targetMaxPx,
                preferPng = preferPng
            )
        }.getOrNull()

        if (encoded != null && tempOut.isFile && tempOut.length() > 0L) {
            if (stripExifAndGps) {
                scrubSensitiveExifTagsInPlace(tempOut)
            }
            val newSafeName = replaceFileExtension(currentSafeName, encoded.extension)
            val finalStaging = if (currentSafeName == newSafeName) {
                if (tempOut.renameTo(stagingFile)) stagingFile else copyReplace(tempOut, stagingFile)
            } else {
                val renamedTarget = File(
                    stagingFile.parentFile,
                    "${stagingFile.name.substringBeforeLast('_')}_${newSafeName}"
                )
                val dest = if (tempOut.renameTo(renamedTarget)) {
                    stagingFile.delete()
                    renamedTarget
                } else {
                    copyReplace(tempOut, stagingFile)
                }
                dest
            }
            tempOut.delete()
            val newSha = computeFileSha256(finalStaging)
            SafeLogger.i(
                TAG,
                "Preprocessed image bytes=${finalStaging.length()} exifStripped=$stripExifAndGps resizedMaxPx=$targetMaxPx"
            )
            return@withContext PreprocessedImageResult(
                updatedStagingFile = finalStaging,
                updatedSafeName = newSafeName,
                updatedMimeType = encoded.mimeType,
                updatedSizeBytes = finalStaging.length(),
                updatedSha256 = newSha,
                exifStripped = stripExifAndGps,
                resizedMaxPx = targetMaxPx
            )
        }

        tempOut.delete()
        // Fallback aman bila bitmap gagal didekode (mis. format eksotis): scrub tag EXIF di tempat bila JPEG.
        val scrubbed = if (stripExifAndGps) scrubSensitiveExifTagsInPlace(stagingFile) else false
        return@withContext PreprocessedImageResult(
            updatedStagingFile = stagingFile,
            updatedSafeName = currentSafeName,
            updatedMimeType = currentMimeType,
            updatedSizeBytes = stagingFile.length(),
            updatedSha256 = computeFileSha256(stagingFile),
            exifStripped = scrubbed,
            resizedMaxPx = null
        )
    }

    /**
     * Menghasilkan thumbnail lokal maks `256 px` untuk pratinjau UI di `filesDir/upload_thumbs/`.
     */
    suspend fun createThumbnail(
        taskId: String,
        sourceFile: File,
        isVideo: Boolean
    ): String? = withContext(dispatchers.io) {
        if (!sourceFile.isFile) return@withContext null
        if (!thumbsDir.exists() && !thumbsDir.mkdirs()) return@withContext null

        val outFile = File(thumbsDir, "${taskId}_thumb.jpg")
        val transform = if (isVideo) {
            OrientationTransform(degrees = 0f)
        } else {
            orientationToTransform(readExifOrientation(sourceFile))
        }
        val ok = runCatching {
            bitmapBackend.generateThumbnail(
                sourceFile = sourceFile,
                thumbOutputFile = outFile,
                isVideo = isVideo,
                transform = transform,
                maxLongestPx = UploadQuotaPolicy.THUMBNAIL_MAX_DIM_PX
            )
        }.getOrDefault(false)

        if (ok && outFile.isFile && outFile.length() > 0L) {
            outFile.absolutePath
        } else {
            outFile.delete()
            null
        }
    }

    /**
     * Menghapus berkas thumbnail lokal tertentu bila tugas dibatalkan/dihapus dari antrean.
     */
    fun deleteThumbnail(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val file = File(path)
            if (file.canonicalPath.startsWith(thumbsDir.canonicalPath + File.separator) && file.exists()) {
                file.delete()
            }
        }
    }

    private fun replaceFileExtension(safeName: String, newExt: String): String {
        val base = safeName.substringBeforeLast('.')
        return "$base.${newExt.lowercase(Locale.ROOT)}"
    }

    private fun copyReplace(src: File, dst: File): File {
        src.inputStream().use { input ->
            dst.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        src.delete()
        return dst
    }

    companion object {
        private const val TAG = "ImagePreprocessor"
        private const val THUMBS_DIR_NAME = "upload_thumbs"
        private const val MAX_UNRESIZED_DECODE_DIM = 8192
        private const val JPEG_QUALITY_ORIGINAL = 93
        private const val JPEG_QUALITY_RESIZED = 85
        private const val JPEG_QUALITY_THUMB = 78

        private val SENSITIVE_EXIF_TAGS = listOf(
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_PROCESSING_METHOD,
            ExifInterface.TAG_GPS_AREA_INFORMATION,
            ExifInterface.TAG_GPS_SPEED,
            ExifInterface.TAG_GPS_SPEED_REF,
            ExifInterface.TAG_GPS_TRACK,
            ExifInterface.TAG_GPS_TRACK_REF,
            ExifInterface.TAG_GPS_IMG_DIRECTION,
            ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_SOFTWARE,
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_SUBSEC_TIME,
            ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
            ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
            ExifInterface.TAG_USER_COMMENT,
            ExifInterface.TAG_IMAGE_DESCRIPTION,
            ExifInterface.TAG_ARTIST,
            ExifInterface.TAG_COPYRIGHT,
            ExifInterface.TAG_CAMERA_OWNER_NAME,
            ExifInterface.TAG_BODY_SERIAL_NUMBER,
            ExifInterface.TAG_LENS_MAKE,
            ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_LENS_SERIAL_NUMBER,
            ExifInterface.TAG_IMAGE_UNIQUE_ID,
            ExifInterface.TAG_MAKER_NOTE
        )

        /**
         * Menghitung `inSampleSize` kelipatan pangkat 2 untuk mendekode bitmap hemat RAM.
         */
        fun computeInSampleSize(srcWidth: Int, srcHeight: Int, targetMaxDim: Int): Int {
            if (srcWidth <= 0 || srcHeight <= 0 || targetMaxDim <= 0) return 1
            var inSampleSize = 1
            val longest = max(srcWidth, srcHeight)
            while (longest / (inSampleSize * 2) >= targetMaxDim) {
                inSampleSize *= 2
            }
            return inSampleSize
        }

        /**
         * Menghitung dimensi target proporsional sehingga sisi terpanjang tidak melebihi [maxDim].
         */
        fun computeScaledDimensions(srcWidth: Int, srcHeight: Int, maxDim: Int): Pair<Int, Int> {
            val safeW = srcWidth.coerceAtLeast(1)
            val safeH = srcHeight.coerceAtLeast(1)
            val longest = max(safeW, safeH)
            if (maxDim <= 0 || longest <= maxDim) {
                return safeW to safeH
            }
            val scale = maxDim.toFloat() / longest.toFloat()
            val outW = (safeW * scale).roundToInt().coerceAtLeast(1)
            val outH = (safeH * scale).roundToInt().coerceAtLeast(1)
            return outW to outH
        }

        /**
         * Memetakan konstanta orientasi EXIF ke sudut putar & pencerminan.
         */
        fun orientationToTransform(orientation: Int): OrientationTransform {
            return when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> OrientationTransform(degrees = 90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> OrientationTransform(degrees = 180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> OrientationTransform(degrees = 270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> OrientationTransform(degrees = 0f, flipHorizontal = true)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> OrientationTransform(degrees = 0f, flipVertical = true)
                ExifInterface.ORIENTATION_TRANSPOSE -> OrientationTransform(degrees = 90f, flipHorizontal = true)
                ExifInterface.ORIENTATION_TRANSVERSE -> OrientationTransform(degrees = 270f, flipHorizontal = true)
                else -> OrientationTransform(degrees = 0f)
            }
        }

        /**
         * Membaca tag orientasi EXIF secara aman tanpa melempar exception.
         */
        fun readExifOrientation(file: File): Int {
            return runCatching {
                ExifInterface(file).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        }

        /**
         * Menghapus langsung seluruh tag GPS, kamera, dan timestamp EXIF dari berkas JPEG/WebP
         * tanpa re-encode piksel (dipakai sebagai lapisan verifikasi ganda dan fallback format).
         */
        fun scrubSensitiveExifTagsInPlace(file: File): Boolean {
            return runCatching {
                val exif = ExifInterface(file)
                for (tag in SENSITIVE_EXIF_TAGS) {
                    exif.setAttribute(tag, null)
                }
                exif.setAttribute(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL.toString()
                )
                exif.saveAttributes()
                true
            }.getOrDefault(false)
        }

        /**
         * Mendeteksi apakah berkas GIF berisi lebih dari 1 frame gambar animasi (`0x2C` image descriptor).
         */
        fun isAnimatedGifFile(file: File): Boolean {
            return runCatching {
                file.inputStream().use { input ->
                    val header = ByteArray(6)
                    if (input.read(header) < 6) return@use false
                    val sig = String(header, Charsets.US_ASCII)
                    if (!sig.startsWith("GIF8")) return@use false

                    val sample = ByteArray(256 * 1024)
                    val read = input.read(sample)
                    var gceCount = 0
                    for (i in 0 until (read - 2)) {
                        if (sample[i] == 0x21.toByte() && sample[i + 1] == 0xF9.toByte()) {
                            gceCount += 1
                            if (gceCount >= 2) return@use true
                        }
                    }
                    false
                }
            }.getOrDefault(false)
        }

        internal fun computeFileSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            file.inputStream().use { input ->
                while (true) {
                    val r = input.read(buf)
                    if (r <= 0) break
                    digest.update(buf, 0, r)
                }
            }
            return digest.digest().joinToString("") { b -> String.format(Locale.ROOT, "%02x", b) }
        }
    }

    private class AndroidMediaBitmapBackend : MediaBitmapBackend {
        override fun decodeTransformAndWriteClean(
            sourceFile: File,
            outputFile: File,
            transform: OrientationTransform,
            maxLongestPx: Int?,
            preferPng: Boolean
        ): EncodedImageInfo? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val sampleCap = maxLongestPx ?: MAX_UNRESIZED_DECODE_DIM
            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, sampleCap)
            }
            val decoded = try {
                BitmapFactory.decodeFile(sourceFile.absolutePath, opts)
            } catch (_: OutOfMemoryError) {
                opts.inSampleSize *= 2
                BitmapFactory.decodeFile(sourceFile.absolutePath, opts)
            } ?: return null

            var workingBitmap: Bitmap = decoded
            return try {
                val matrix = Matrix()
                if (transform.flipHorizontal || transform.flipVertical) {
                    matrix.postScale(
                        if (transform.flipHorizontal) -1f else 1f,
                        if (transform.flipVertical) -1f else 1f
                    )
                }
                if (transform.degrees != 0f) {
                    matrix.postRotate(transform.degrees)
                }
                if (!matrix.isIdentity) {
                    val rotated = Bitmap.createBitmap(
                        workingBitmap,
                        0,
                        0,
                        workingBitmap.width,
                        workingBitmap.height,
                        matrix,
                        true
                    )
                    if (rotated !== workingBitmap) {
                        workingBitmap.recycle()
                        workingBitmap = rotated
                    }
                }

                if (maxLongestPx != null) {
                    val (targetW, targetH) = computeScaledDimensions(
                        workingBitmap.width,
                        workingBitmap.height,
                        maxLongestPx
                    )
                    if (targetW < workingBitmap.width || targetH < workingBitmap.height) {
                        val scaled = Bitmap.createScaledBitmap(workingBitmap, targetW, targetH, true)
                        if (scaled !== workingBitmap) {
                            workingBitmap.recycle()
                            workingBitmap = scaled
                        }
                    }
                }

                val compressFormat = if (preferPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                val quality = when {
                    preferPng -> 100
                    maxLongestPx != null -> JPEG_QUALITY_RESIZED
                    else -> JPEG_QUALITY_ORIGINAL
                }

                FileOutputStream(outputFile).buffered().use { out ->
                    if (!workingBitmap.compress(compressFormat, quality, out)) {
                        return null
                    }
                    out.flush()
                }

                EncodedImageInfo(
                    mimeType = if (preferPng) "image/png" else "image/jpeg",
                    extension = if (preferPng) "png" else "jpg",
                    width = workingBitmap.width,
                    height = workingBitmap.height
                )
            } finally {
                workingBitmap.recycle()
            }
        }

        override fun generateThumbnail(
            sourceFile: File,
            thumbOutputFile: File,
            isVideo: Boolean,
            transform: OrientationTransform,
            maxLongestPx: Int
        ): Boolean {
            val rawBitmap: Bitmap = if (isVideo) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(sourceFile.absolutePath)
                    retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.frameAtTime
                } finally {
                    runCatching { retriever.release() }
                } ?: return false
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxLongestPx)
                }
                BitmapFactory.decodeFile(sourceFile.absolutePath, opts) ?: return false
            }

            var current = rawBitmap
            return try {
                val matrix = Matrix()
                if (transform.degrees != 0f) matrix.postRotate(transform.degrees)
                if (!matrix.isIdentity) {
                    val rotated = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
                    if (rotated !== current) {
                        current.recycle()
                        current = rotated
                    }
                }
                val (targetW, targetH) = computeScaledDimensions(current.width, current.height, maxLongestPx)
                if (targetW < current.width || targetH < current.height) {
                    val scaled = Bitmap.createScaledBitmap(current, targetW, targetH, true)
                    if (scaled !== current) {
                        current.recycle()
                        current = scaled
                    }
                }
                FileOutputStream(thumbOutputFile).buffered().use { out ->
                    val ok = current.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY_THUMB, out)
                    out.flush()
                    ok
                }
            } finally {
                current.recycle()
            }
        }
    }
}
