package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import java.io.File
import java.util.Locale

/**
 * Batas & konstanta pratinjau berkas hybrid (Tahap E3–E4) sesuai `EXPORT_SPEC.md` Bagian 5–6.
 */
object PreviewQuotaPolicy {
    const val TEXT_CHUNK_BYTES: Int = 65_536
    const val MAX_TEXT_LINE_LENGTH: Int = 2_000
    const val MAX_IMAGE_SOURCE_BYTES: Long = 20L * 1024L * 1024L
    const val MAX_IMAGE_PIXELS: Long = 40_000_000L
    const val THUMBNAIL_MAX_EDGE_PX: Int = 512
    const val MAX_THUMBNAIL_DOWNLOAD_BYTES: Long = 2L * 1024L * 1024L
    const val MAX_MEDIA_PREVIEW_BYTES: Long = 25L * 1024L * 1024L
    const val MAX_ARCHIVE_PREVIEW_ROWS: Int = 500
    const val MAX_ARCHIVE_UNCOMPRESSED_BYTES: Long = 10L * 1024L * 1024L * 1024L
    const val MAX_ARCHIVE_COMPRESSION_RATIO: Double = 100.0
    const val ARCHIVE_RATIO_MIN_UNCOMPRESSED_BYTES: Long = 512L * 1024L
    const val PDF_RENDER_MAX_WIDTH_PX: Int = 1080
    const val PDF_RENDER_MAX_HEIGHT_PX: Int = 1600
    const val VIDEO_POSTER_MAX_EDGE_PX: Int = 720
    const val HP_LRU_CACHE_MAX_BYTES: Long = 200L * 1024L * 1024L
    const val SERVER_CACHE_MAX_BYTES: Long = 256L * 1024L * 1024L
    const val SERVER_MIN_FREE_BYTES: Long = 2L * 1024L * 1024L * 1024L
    const val THUMB_BUSY_MAX_RETRIES: Int = 2
    const val THUMB_BUSY_RETRY_DELAY_MS: Long = 1_000L

    private val textExtensions = setOf(
        "txt", "log", "md", "markdown", "json", "yaml", "yml", "xml", "csv", "tsv",
        "kt", "kts", "java", "py", "ts", "tsx", "js", "jsx", "rs", "go", "c", "cpp",
        "h", "hpp", "sql", "toml", "ini", "conf", "html", "htm", "svg", "css", "scss",
        "sh", "bash", "zsh", "gradle", "properties", "env", "gitignore", "dockerfile"
    )

    private val plainTextMarkupExtensions = setOf("html", "htm", "svg", "md", "markdown")

    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    private val videoExtensions = setOf("mp4", "mkv", "mov", "webm", "3gp")

    private val singleArchiveExtensions = setOf("zip", "tar", "tgz", "tbz2", "txz")

    private val unsupportedArchiveExtensions = setOf("7z", "rar")

    fun isTextPreviewable(rawFileName: String): Boolean {
        val clean = rawFileName.trim().lowercase(Locale.ROOT)
        if (clean.startsWith(".env")) return true
        val ext = clean.substringAfterLast('.', "")
        return ext.isNotEmpty() && ext in textExtensions
    }

    fun isPlainMarkupText(rawFileName: String): Boolean {
        val ext = rawFileName.trim().substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in plainTextMarkupExtensions
    }

    fun isImagePreviewable(rawFileName: String): Boolean {
        val ext = rawFileName.trim().substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in imageExtensions
    }

    fun isPdfPreviewable(rawFileName: String): Boolean {
        val ext = rawFileName.trim().substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext == "pdf"
    }

    fun isVideoPreviewable(rawFileName: String): Boolean {
        val ext = rawFileName.trim().substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in videoExtensions
    }

    fun isSupportedArchivePreviewable(rawFileName: String): Boolean {
        val lower = rawFileName.trim().lowercase(Locale.ROOT)
        if (lower.endsWith(".tar.gz") || lower.endsWith(".tar.bz2") || lower.endsWith(".tar.xz")) {
            return true
        }
        val ext = lower.substringAfterLast('.', "")
        return ext in singleArchiveExtensions
    }

    fun isUnsupportedArchiveExtension(rawFileName: String): Boolean {
        val ext = rawFileName.trim().substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in unsupportedArchiveExtensions
    }

    fun isMediaSizeWithinPreviewLimit(sizeBytes: Long): Boolean {
        return sizeBytes in 0L..MAX_MEDIA_PREVIEW_BYTES
    }
}

/**
 * Potongan teks hasil pembacaan offset SFTP (`<= 64 KB`) yang sudah lolos deteksi biner dan sanitasi.
 */
@Immutable
data class TextPreviewChunk(
    val text: String,
    val offsetBytes: Long,
    val nextOffsetBytes: Long,
    val totalBytes: Long,
    val hasMore: Boolean,
    val truncatedLongLinesCount: Int = 0
)

/**
 * Satu baris entri daftar isi arsip ter-sanitasi hasil pembacaan read-only server (tanpa ekstraksi).
 */
@Immutable
data class ArchiveEntryRow(
    val displayName: String,
    val sizeBytes: Long,
    val compressedBytes: Long,
    val isDir: Boolean = false,
    val isSymlink: Boolean = false,
    val isSuspicious: Boolean = false,
    val isEncrypted: Boolean = false
)

/**
 * Ringkasan daftar isi arsip ter-sanitasi (`<= 500` baris) beserta indikator keutuhan & peringatan zip bomb.
 */
@Immutable
data class ArchivePreviewSummary(
    val archiveFormat: String,
    val entries: List<ArchiveEntryRow>,
    val totalEntries: Int,
    val totalCompressedBytes: Long,
    val totalUncompressedBytes: Long,
    val truncated: Boolean = false,
    val suspiciousCount: Int = 0,
    val hasEncryptedEntries: Boolean = false,
    val bombDetected: Boolean = false,
    val bombReason: String? = null
)

/**
 * Status keluaran eksekusi skrip `roxterm-export.py` di server.
 */
enum class ServerExportScriptStatus {
    OK,
    BUSY,
    TOO_LARGE,
    NO_SPACE,
    SYMLINK_BLOCKED,
    CONTAINMENT,
    NOT_FOUND,
    ZIP_BOMB,
    UNSUPPORTED,
    ERROR
}

/**
 * State tampilan lembar pratinjau berkas Outbox (`OutboxPreviewDialog`).
 */
@Immutable
sealed interface OutboxPreviewState {
    data object Closed : OutboxPreviewState

    data class Loading(
        val entry: OutboxEntry,
        val message: String
    ) : OutboxPreviewState

    data class TextReady(
        val entry: OutboxEntry,
        val accumulatedText: String,
        val loadedBytes: Long,
        val totalBytes: Long,
        val hasMore: Boolean,
        val isPlainTextMarkup: Boolean,
        val truncatedLongLinesCount: Int = 0,
        val isLoadingMore: Boolean = false
    ) : OutboxPreviewState

    data class BinaryRejected(
        val entry: OutboxEntry,
        val reason: String
    ) : OutboxPreviewState

    data class ImageReady(
        val entry: OutboxEntry,
        val thumbnailFile: File?,
        val fullResFile: File? = null,
        val origWidth: Int? = null,
        val origHeight: Int? = null,
        val isLoadingFullRes: Boolean = false,
        val warningMessage: String? = null
    ) : OutboxPreviewState

    data class PdfReady(
        val entry: OutboxEntry,
        val localPdfFile: File,
        val pageImageFile: File?,
        val pageIndex: Int,
        val pageCount: Int,
        val isLoadingPage: Boolean = false,
        val pageErrorMessage: String? = null
    ) : OutboxPreviewState

    data class VideoReady(
        val entry: OutboxEntry,
        val localVideoFile: File,
        val posterFile: File?,
        val durationMs: Long?,
        val widthPx: Int?,
        val heightPx: Int?,
        val hasAudio: Boolean = false
    ) : OutboxPreviewState

    data class ArchiveReady(
        val entry: OutboxEntry,
        val summary: ArchivePreviewSummary
    ) : OutboxPreviewState

    data class MetadataOnly(
        val entry: OutboxEntry,
        val reason: String,
        val isBusyExhausted: Boolean = false,
        val isTooLarge: Boolean = false,
        val isError: Boolean = false
    ) : OutboxPreviewState
}
