package com.roxymayford.roxterm.data.export

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.domain.model.PreviewQuotaPolicy
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Hasil ekstraksi poster video, durasi, & resolusi menggunakan [MediaMetadataRetriever] di perangkat HP.
 */
sealed interface VideoExtractOutcome {
    data class Ready(
        val posterFile: File?,
        val durationMs: Long?,
        val widthPx: Int?,
        val heightPx: Int?,
        val hasAudio: Boolean
    ) : VideoExtractOutcome

    data class Failed(val reason: String) : VideoExtractOutcome
}

/**
 * Pengekstrak frame poster & metadata video untuk berkas `<= 25 MB` di perangkat HP.
 */
open class VideoMetadataExtractor(
    private val lruCache: ExportLruCache,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) {

    open suspend fun extract(
        localVideoFile: File,
        remotePath: String,
        sizeBytes: Long,
        modifiedAtEpochSec: Long
    ): VideoExtractOutcome = withContext(dispatchers.io) {
        if (!localVideoFile.isFile || localVideoFile.length() == 0L) {
            return@withContext VideoExtractOutcome.Failed("Berkas video tidak tersedia atau kosong.")
        }

        val posterKey = lruCache.buildCacheFileName(
            remotePath = remotePath,
            sizeBytes = sizeBytes,
            modifiedAtEpochSec = modifiedAtEpochSec,
            variant = "video_poster",
            extension = "jpg"
        )

        val retriever = MediaMetadataRetriever()
        var frameBitmap: Bitmap? = null
        try {
            retriever.setDataSource(localVideoFile.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val widthPx = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val heightPx = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"

            val existingPoster = lruCache.getIfPresent(posterKey)
            val posterFile = existingPoster ?: extractPosterToCache(
                retriever = retriever,
                durationMs = durationMs,
                posterKey = posterKey,
                onBitmapAllocated = { frameBitmap = it }
            )

            if (posterFile == null && durationMs == null && widthPx == null && heightPx == null) {
                VideoExtractOutcome.Failed(MediaPreviewPolicy.mapVideoFailureReason())
            } else {
                VideoExtractOutcome.Ready(
                    posterFile = posterFile,
                    durationMs = durationMs,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    hasAudio = hasAudio
                )
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            VideoExtractOutcome.Failed(MediaPreviewPolicy.mapVideoFailureReason())
        } finally {
            frameBitmap?.let { bmp ->
                if (!bmp.isRecycled) {
                    bmp.recycle()
                }
            }
            runCatching { retriever.release() }
        }
    }

    private suspend fun extractPosterToCache(
        retriever: MediaMetadataRetriever,
        durationMs: Long?,
        posterKey: String,
        onBitmapAllocated: (Bitmap) -> Unit
    ): File? {
        val targetUs = if (durationMs != null && durationMs > 2_000L) 1_000_000L else 0L
        val maxEdge = PreviewQuotaPolicy.VIDEO_POSTER_MAX_EDGE_PX
        val frame = runCatching {
            retriever.getScaledFrameAtTime(
                targetUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                maxEdge,
                maxEdge
            )
        }.getOrNull() ?: runCatching {
            retriever.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }.getOrNull() ?: return null

        onBitmapAllocated(frame)
        val tmpFile = lruCache.allocateTempFile("video_poster")
        FileOutputStream(tmpFile, false).use { out ->
            frame.compress(Bitmap.CompressFormat.JPEG, POSTER_JPEG_QUALITY, out)
        }
        return lruCache.putFile(posterKey, tmpFile)
    }

    private companion object {
        const val POSTER_JPEG_QUALITY = 86
    }
}
