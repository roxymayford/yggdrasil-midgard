package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * Jenis akar yang sedang dijelajahi di layar Outbox.
 */
@Serializable
enum class OutboxRootKind {
    AGENT_OUTBOX,
    ALL_OUTBOX,
    ALLOWLIST_PROJECT
}

/**
 * Pilihan pengurutan daftar berkas di Outbox.
 */
enum class OutboxSortOrder(val label: String) {
    NEWEST("Terbaru"),
    NAME_ASC("Nama A–Z"),
    SIZE_DESC("Ukuran"),
    TYPE("Jenis")
}

/**
 * Filter jenis berkas di layar Outbox.
 */
enum class OutboxTypeFilter(val label: String) {
    ALL("Semua"),
    TEXT_CODE("Teks & Kode"),
    IMAGE("Gambar"),
    PDF("PDF"),
    VIDEO("Video"),
    ARCHIVE("Arsip"),
    OTHER("Lainnya")
}

/**
 * Jenis entri hasil SFTP `readdir`/`lstat`. Symlink selalu ditandai [SYMLINK_BLOCKED]
 * dan tidak pernah diikuti atau diunduh.
 */
enum class OutboxEntryType {
    FILE,
    DIRECTORY,
    SYMLINK_BLOCKED,
    OTHER_SPECIAL
}

/**
 * Representasi satu berkas atau folder di dalam akar Outbox/Allowlist yang sudah melalui
 * sanitasi nama tampil dan pemeriksaan keamanan.
 */
@Immutable
data class OutboxEntry(
    val id: String,
    val rawName: String,
    val displayName: String,
    val remotePath: String,
    val relativePath: String,
    val agentSession: String? = null,
    val entryType: OutboxEntryType,
    val category: UploadFileCategory,
    val typeFilter: OutboxTypeFilter,
    val sizeBytes: Long,
    val modifiedAtEpochSec: Long,
    val retentionDaysRemaining: Int? = null,
    val isHidden: Boolean = false,
    val isSensitive: Boolean = false,
    val isRisky: Boolean = false,
    val isReadOnly: Boolean = false,
    val hasHostileDisplayName: Boolean = false
) {
    val isDirectory: Boolean
        get() = entryType == OutboxEntryType.DIRECTORY

    val isBlockedSymlink: Boolean
        get() = entryType == OutboxEntryType.SYMLINK_BLOCKED

    val isRegularFile: Boolean
        get() = entryType == OutboxEntryType.FILE
}

/**
 * Hasil satu halaman daftar Outbox (maks [OutboxPolicy.PAGE_SIZE] = `500` entri per halaman).
 */
@Immutable
data class OutboxListingPage(
    val rootPath: String,
    val currentPath: String,
    val rootKind: OutboxRootKind,
    val agentSession: String? = null,
    val entries: List<OutboxEntry>,
    val pageIndex: Int,
    val pageSize: Int,
    val totalFilteredCount: Int,
    val totalRawCount: Int,
    val totalPages: Int,
    val hasPreviousPage: Boolean,
    val hasNextPage: Boolean,
    val currentDirMtimeSec: Long,
    val blockedSymlinkCount: Int = 0,
    val hiddenFilteredCount: Int = 0,
    val isReadOnly: Boolean = false
)

/**
 * Snapshot preferensi fitur Export/Outbox yang disimpan persisten di `ExportPreferencesDataStore`.
 */
@Serializable
@Immutable
data class ExportPreferencesState(
    val showHiddenFiles: Boolean = false,
    val autoRefreshEnabled: Boolean = true,
    val warnSensitiveAndRisky: Boolean = true,
    val verifySha256: Boolean = true,
    val savePerAgentSubfolder: Boolean = true,
    val networkPolicy: DownloadNetworkPolicy = DownloadNetworkPolicy.CONFIRM_CELLULAR_OVER_100MB,
    val allowedProjectRoots: List<String> = emptyList()
)

/**
 * Aturan konstanta, paginasi, retensi, dan klasifikasi filter jenis berkas fitur Export.
 */
object OutboxPolicy {
    const val OUTBOX_DIR_NAME: String = "roxterm-outbox"
    const val PAGE_SIZE: Int = 500
    const val RETENTION_DAYS: Int = 7
    const val AUTO_REFRESH_INTERVAL_MS: Long = 30_000L
    const val MAX_ALLOWLIST_ROOTS: Int = 12

    private val textCodeExtensions = setOf(
        "txt", "md", "markdown", "json", "yaml", "yml", "xml", "csv", "tsv",
        "kt", "kts", "java", "py", "ts", "tsx", "js", "jsx", "rs", "go",
        "c", "cpp", "h", "hpp", "sql", "log", "toml", "ini", "conf",
        "html", "htm", "svg", "css", "scss", "sh", "bash", "zsh", "gradle", "properties"
    )

    /**
     * Menghitung sisa hari sebelum berkas `~/roxterm-outbox/` terkena pembersihan retensi 7 hari.
     * Mengembalikan rentang `0..RETENTION_DAYS`.
     */
    fun computeRetentionDaysRemaining(
        modifiedAtEpochSec: Long,
        nowEpochSec: Long = System.currentTimeMillis() / 1_000L
    ): Int {
        if (modifiedAtEpochSec <= 0L) return RETENTION_DAYS
        val ageSeconds = (nowEpochSec - modifiedAtEpochSec).coerceAtLeast(0L)
        val retentionSeconds = RETENTION_DAYS * 86_400L
        val remainingSeconds = (retentionSeconds - ageSeconds).coerceAtLeast(0L)
        return if (remainingSeconds == 0L) {
            0
        } else {
            ((remainingSeconds + 86_399L) / 86_400L).toInt().coerceIn(1, RETENTION_DAYS)
        }
    }

    /**
     * Memetakan ekstensi berkas menjadi kategori tampilan filter Outbox.
     */
    fun resolveTypeFilter(rawName: String, isDirectory: Boolean): OutboxTypeFilter {
        if (isDirectory) return OutboxTypeFilter.ALL
        val ext = rawName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val category = UploadQuotaPolicy.classifyFile(ext, null)
        return when {
            ext == "pdf" -> OutboxTypeFilter.PDF
            category == UploadFileCategory.IMAGE -> OutboxTypeFilter.IMAGE
            category == UploadFileCategory.VIDEO -> OutboxTypeFilter.VIDEO
            category == UploadFileCategory.ARCHIVE -> OutboxTypeFilter.ARCHIVE
            ext in textCodeExtensions -> OutboxTypeFilter.TEXT_CODE
            else -> OutboxTypeFilter.OTHER
        }
    }
}
