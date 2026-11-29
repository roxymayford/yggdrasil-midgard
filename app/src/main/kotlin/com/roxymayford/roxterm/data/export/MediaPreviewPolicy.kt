package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.domain.model.PreviewQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import java.util.Locale

/**
 * Kategori berkas media/arsip untuk menentukan alur pratinjau Tahap E4.
 */
enum class E4PreviewRoute {
    PDF_ON_DEVICE,
    VIDEO_ON_DEVICE,
    ARCHIVE_SERVER_LIST,
    ARCHIVE_UNSUPPORTED_METADATA_ONLY,
    OTHER
}

/**
 * Dimensi target render Bitmap halaman PDF agar proporsional dan aman terhadap memori HP.
 */
data class PdfTargetDimensions(
    val widthPx: Int,
    val heightPx: Int
)

/**
 * Aturan & perhitungan murni pratinjau PDF/video (`<= 25 MB` di HP) serta arsip (Tahap E4).
 */
object MediaPreviewPolicy {

    fun classifyFileRoute(fileName: String): E4PreviewRoute {
        return when {
            PreviewQuotaPolicy.isPdfPreviewable(fileName) -> E4PreviewRoute.PDF_ON_DEVICE
            PreviewQuotaPolicy.isVideoPreviewable(fileName) -> E4PreviewRoute.VIDEO_ON_DEVICE
            PreviewQuotaPolicy.isSupportedArchivePreviewable(fileName) -> E4PreviewRoute.ARCHIVE_SERVER_LIST
            PreviewQuotaPolicy.isUnsupportedArchiveExtension(fileName) -> E4PreviewRoute.ARCHIVE_UNSUPPORTED_METADATA_ONLY
            else -> E4PreviewRoute.OTHER
        }
    }

    /**
     * Mengembalikan pesan penolakan jika [sizeBytes] melebihi batas pratinjau PDF/video `25 MB`.
     */
    fun validateMediaSizeForDevicePreview(
        fileName: String,
        sizeBytes: Long
    ): String? {
        if (sizeBytes <= 0L) {
            return "Berkas '$fileName' kosong (0 byte); gunakan Unduh atau periksa file."
        }
        if (!PreviewQuotaPolicy.isMediaSizeWithinPreviewLimit(sizeBytes)) {
            return "Ukuran berkas ${UploadQuotaPolicy.formatHumanSize(sizeBytes)} melebihi batas pratinjau " +
                "otomatis 25 MB. Gunakan tombol Unduh untuk membukanya di HP."
        }
        return null
    }

    /**
     * Menghitung ukuran bitmap render PDF agar muat di [maxWidthPx] x [maxHeightPx] tanpa membebani heap.
     */
    fun computePdfRenderDimensions(
        pageWidthPt: Int,
        pageHeightPt: Int,
        maxWidthPx: Int = PreviewQuotaPolicy.PDF_RENDER_MAX_WIDTH_PX,
        maxHeightPx: Int = PreviewQuotaPolicy.PDF_RENDER_MAX_HEIGHT_PX
    ): PdfTargetDimensions? {
        if (pageWidthPt <= 0 || pageHeightPt <= 0 || maxWidthPx <= 0 || maxHeightPx <= 0) {
            return null
        }
        val widthRatio = maxWidthPx.toDouble() / pageWidthPt.toDouble()
        val heightRatio = maxHeightPx.toDouble() / pageHeightPt.toDouble()
        val scale = minOf(widthRatio, heightRatio, 2.0)
        val outW = (pageWidthPt * scale).toInt().coerceIn(1, maxWidthPx)
        val outH = (pageHeightPt * scale).toInt().coerceIn(1, maxHeightPx)
        return PdfTargetDimensions(widthPx = outW, heightPx = outH)
    }

    fun clampPageIndex(requestedPageIndex: Int, pageCount: Int): Int {
        if (pageCount <= 0) return 0
        return requestedPageIndex.coerceIn(0, pageCount - 1)
    }

    fun formatDurationMs(durationMs: Long?): String {
        if (durationMs == null || durationMs < 0L) return "Durasi tidak diketahui"
        val totalSeconds = durationMs / 1_000L
        val hours = totalSeconds / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun mapPdfFailureReason(throwable: Throwable): String {
        return when (throwable) {
            is SecurityException -> "PDF terkunci kata sandi; gunakan tombol Unduh untuk membuka dengan pembaca PDF."
            is OutOfMemoryError -> "Halaman PDF terlalu padat untuk dirender sebagai pratinjau; gunakan Unduh."
            else -> "Berkas PDF rusak atau tidak valid dan tidak dapat dirender."
        }
    }

    fun mapVideoFailureReason(): String {
        return "Poster video tidak dapat diekstrak (codec tidak didukung atau berkas rusak). Gunakan Unduh."
    }
}
