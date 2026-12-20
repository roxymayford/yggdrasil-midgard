package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * Status siklus hidup satu berkas pada alur antrean hingga terkirim ke agent.
 */
@Serializable
enum class UploadState {
    QUEUED,
    PREPARING,
    UPLOADING,
    VERIFYING,
    DELIVERED,
    SENT_TO_CHAT,
    FAILED,
    CANCELLED
}

/**
 * Klasifikasi jenis berkas unggahan untuk menentukan perlakuan praproses & peringatan risiko.
 */
@Serializable
enum class UploadFileCategory {
    IMAGE,
    VIDEO,
    DOCUMENT,
    ARCHIVE,
    AUDIO,
    RISKY,
    OTHER
}

/**
 * Asal sumber berkas yang dipilih pengguna dari perangkat Android.
 */
@Serializable
enum class UploadSourceKind {
    PHOTO_PICKER,
    SAF,
    SHARE_SHEET,
    CAMERA_CAPTURE
}

/**
 * Kode kesalahan deterministik untuk memetakan pesan yang jelas dan menentukan kelayakan retry.
 */
@Serializable
enum class UploadErrorCode {
    FILE_TOO_LARGE,
    BATCH_LIMIT_EXCEEDED,
    INBOX_QUOTA_EXCEEDED,
    SERVER_DISK_LOW,
    CONTAINMENT_VIOLATION,
    HASH_MISMATCH,
    INVALID_AGENT,
    SSH_DISCONNECTED,
    HOST_KEY_BLOCKED,
    IO_FAILURE,
    LOCAL_FILE_MISSING,
    CANCELLED
}

/**
 * Hasil pengecekan kuota lokal maupun kapasitas server sebelum SFTP dimulai.
 */
sealed interface UploadQuotaValidation {
    data object Allowed : UploadQuotaValidation

    data class Rejected(
        val errorCode: UploadErrorCode,
        val message: String
    ) : UploadQuotaValidation
}

/**
 * Potret kondisi folder inbox dan ruang bebas filesystem di server sebelum transfer dimulai.
 */
@Immutable
data class ServerStorageSnapshot(
    val inboxRootRealPath: String,
    val targetDirRealPath: String,
    val filesystemAvailableBytes: Long,
    val inboxUsedBytes: Long,
    val existingPartBytes: Long = 0L
) {
    init {
        require(filesystemAvailableBytes >= 0L) { "filesystemAvailableBytes tidak boleh negatif." }
        require(inboxUsedBytes >= 0L) { "inboxUsedBytes tidak boleh negatif." }
        require(existingPartBytes >= 0L) { "existingPartBytes tidak boleh negatif." }
    }
}

/**
 * Aturan kuota, batas berkas, retensi, serta klasifikasi kategori berkas fitur upload.
 */
object UploadQuotaPolicy {
    const val MAX_FILE_BYTES: Long = 200L * 1024L * 1024L
    const val MAX_BATCH_FILES: Int = 10
    const val MAX_INBOX_BYTES: Long = 5L * 1024L * 1024L * 1024L
    const val MIN_SERVER_FREE_BYTES: Long = 2L * 1024L * 1024L * 1024L
    const val RETENTION_DAYS: Int = 7
    const val ORPHAN_PART_MAX_AGE_HOURS: Int = 24
    const val LARGE_FILE_WIFI_THRESHOLD_BYTES: Long = 20L * 1024L * 1024L
    const val IMAGE_RESIZE_MAX_DIM_PX: Int = 1568
    const val THUMBNAIL_MAX_DIM_PX: Int = 256
    const val VIDEO_MAX_FRAMES: Int = 6
    const val MAX_AUTO_RETRIES: Int = 5
    const val INBOX_DIR_NAME: String = "roxterm-inbox"

    private val riskyExtensions = setOf(
        "apk", "sh", "bash", "zsh", "exe", "bat", "cmd", "ps1",
        "msi", "bin", "elf", "dll", "so", "jar", "deb", "rpm", "appimage"
    )
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp")
    private val videoExtensions = setOf("mp4", "mkv", "mov", "webm", "3gp", "avi", "m4v")
    private val archiveExtensions = setOf("zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar")
    private val audioExtensions = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    private val documentExtensions = setOf(
        "pdf", "txt", "md", "markdown", "csv", "tsv", "json", "yaml", "yml", "xml",
        "html", "css", "js", "ts", "tsx", "jsx", "kt", "kts", "java", "py", "rs",
        "go", "c", "cpp", "h", "hpp", "sql", "log", "toml", "ini", "conf", "docx",
        "xlsx", "pptx"
    )

    /**
     * Memvalidasi jumlah berkas per kiriman agar tidak melewati batas 10 berkas.
     */
    fun validateBatchCount(count: Int): UploadQuotaValidation {
        if (count <= 0) {
            return UploadQuotaValidation.Rejected(
                errorCode = UploadErrorCode.BATCH_LIMIT_EXCEEDED,
                message = "Pilih minimal 1 file untuk diunggah."
            )
        }
        if (count > MAX_BATCH_FILES) {
            return UploadQuotaValidation.Rejected(
                errorCode = UploadErrorCode.BATCH_LIMIT_EXCEEDED,
                message = "Maksimal $MAX_BATCH_FILES file per kiriman (dipilih $count file)."
            )
        }
        return UploadQuotaValidation.Allowed
    }

    /**
     * Menentukan apakah tugas membutuhkan jaringan unmetered (Wi-Fi) sesuai kebijakan pengguna.
     */
    fun requiresUnmeteredWifi(
        policy: UploadNetworkPolicy,
        totalBytes: Long,
        forceBypassWifiOnly: Boolean
    ): Boolean {
        if (forceBypassWifiOnly) return false
        return when (policy) {
            UploadNetworkPolicy.ALLOW_CELLULAR -> false
            UploadNetworkPolicy.WIFI_ONLY_LARGE -> totalBytes > LARGE_FILE_WIFI_THRESHOLD_BYTES
            UploadNetworkPolicy.WIFI_ONLY_ALL -> true
        }
    }

    /**
     * Memvalidasi ukuran satu berkas di sisi perangkat sebelum staging/SFTP dimulai.
     */
    fun validateLocalFileSize(fileName: String, sizeBytes: Long): UploadQuotaValidation {
        if (sizeBytes < 0L) {
            return UploadQuotaValidation.Rejected(
                errorCode = UploadErrorCode.LOCAL_FILE_MISSING,
                message = "Ukuran file '$fileName' tidak dapat dibaca."
            )
        }
        if (sizeBytes > MAX_FILE_BYTES) {
            return UploadQuotaValidation.Rejected(
                errorCode = UploadErrorCode.FILE_TOO_LARGE,
                message = "File '$fileName' (${formatHumanSize(sizeBytes)}) melebihi batas maksimal 200 MB."
            )
        }
        return UploadQuotaValidation.Allowed
    }

    /**
     * Memvalidasi kapasitas total inbox (maks 5 GB) dan ruang bebas disk server (minimal 2 GB tersisa).
     */
    fun validateServerCapacity(
        fileName: String,
        fileSizeBytes: Long,
        existingPartBytes: Long,
        serverSnapshot: ServerStorageSnapshot
    ): UploadQuotaValidation {
        val localCheck = validateLocalFileSize(fileName, fileSizeBytes)
        if (localCheck is UploadQuotaValidation.Rejected) {
            return localCheck
        }

        val effectiveExistingPart = existingPartBytes.coerceIn(0L, fileSizeBytes)
        val remainingBytesToWrite = (fileSizeBytes - effectiveExistingPart).coerceAtLeast(0L)

        val projectedInboxBytes = serverSnapshot.inboxUsedBytes + remainingBytesToWrite
        if (projectedInboxBytes > MAX_INBOX_BYTES) {
            return UploadQuotaValidation.Rejected(
                errorCode = UploadErrorCode.INBOX_QUOTA_EXCEEDED,
                message = "Kuota inbox server penuh (${formatHumanSize(serverSnapshot.inboxUsedBytes)} / 5 GB). Hapus file lama terlebih dahulu."
            )
        }

        val projectedFreeBytes = serverSnapshot.filesystemAvailableBytes - remainingBytesToWrite
        if (projectedFreeBytes < MIN_SERVER_FREE_BYTES) {
            return UploadQuotaValidation.Rejected(
                errorCode = UploadErrorCode.SERVER_DISK_LOW,
                message = "Ruang disk server hampir habis (tersisa ${formatHumanSize(serverSnapshot.filesystemAvailableBytes)}, batas aman minimal 2 GB)."
            )
        }

        return UploadQuotaValidation.Allowed
    }

    /**
     * Mengklasifikasikan jenis berkas berdasarkan ekstensi dan tipe MIME untuk praproses & keamanan.
     */
    fun classifyFile(extension: String, mimeType: String?): UploadFileCategory {
        val ext = extension.trim().trimStart('.').lowercase(Locale.ROOT)
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            ext in riskyExtensions ||
                mime == "application/vnd.android.package-archive" ||
                mime == "application/x-sh" ||
                mime == "application/x-executable" ||
                mime == "application/x-msdownload" -> UploadFileCategory.RISKY
            ext in imageExtensions || mime.startsWith("image/") -> UploadFileCategory.IMAGE
            ext in videoExtensions || mime.startsWith("video/") -> UploadFileCategory.VIDEO
            ext in archiveExtensions -> UploadFileCategory.ARCHIVE
            ext in audioExtensions || mime.startsWith("audio/") -> UploadFileCategory.AUDIO
            ext in documentExtensions || mime.startsWith("text/") || mime == "application/pdf" || mime == "application/json" -> {
                UploadFileCategory.DOCUMENT
            }
            else -> UploadFileCategory.OTHER
        }
    }

    /**
     * Memformat ukuran byte menjadi string ramah pengguna (`B`, `KB`, `MB`, `GB`).
     */
    fun formatHumanSize(bytes: Long): String {
        val safeBytes = bytes.coerceAtLeast(0L)
        return when {
            safeBytes < 1024L -> "$safeBytes B"
            safeBytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safeBytes / 1024.0)
            safeBytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safeBytes / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", safeBytes / (1024.0 * 1024.0 * 1024.0))
        }
    }
}

/**
 * Metadata sidecar JSON (`<safeName>.meta.json`) yang disimpan di server bersama berkas unggahan.
 */
@Serializable
@Immutable
data class UploadMetadataSidecar(
    val schemaVersion: Int = 1,
    val taskId: String,
    val originalName: String,
    val safeName: String,
    val relativePath: String,
    val sizeBytes: Long,
    val mimeType: String,
    val category: UploadFileCategory,
    val sha256: String,
    val uploadedAtIso: String,
    val targetAgent: String,
    val sourceKind: UploadSourceKind,
    val exifStripped: Boolean = false,
    val resizedMaxPx: Int? = null,
    val derivedArtifacts: List<String> = emptyList()
)

/**
 * Preset format penyisipan path file unggahan ke sesi CLI `tmux` tiap agent.
 */
@Serializable
enum class AgentUploadPreset(
    val label: String,
    val sampleFormat: String
) {
    PLAIN_PATH(
        label = "Path Polos",
        sampleFormat = "{path} {caption}"
    ),
    AT_PATH(
        label = "Awalan @ (@path)",
        sampleFormat = "@{path} {caption}"
    ),
    CUSTOM(
        label = "Template Kustom",
        sampleFormat = "{path} ({name}) {caption}"
    )
}

/**
 * Kebijakan jaringan antrean upload latar belakang (digunakan penuh oleh WorkManager pada Tahap U3).
 */
@Serializable
enum class UploadNetworkPolicy(val label: String) {
    ALLOW_CELLULAR("Wi-Fi & Seluler"),
    WIFI_ONLY_LARGE("Hanya Wi-Fi (> 20 MB)"),
    WIFI_ONLY_ALL("Hanya Wi-Fi (Semua)")
}

/**
 * Konfigurasi penyisipan chat per sesi agent di `UploadPreferencesDataStore`.
 */
@Serializable
@Immutable
data class AgentUploadConfig(
    val sessionName: String = "",
    val preset: AgentUploadPreset = AgentUploadPreset.PLAIN_PATH,
    val customTemplate: String = DEFAULT_CUSTOM_TEMPLATE,
    val autoEnter: Boolean = false,
    val wrapUntrustedNotice: Boolean = false
) {
    companion object {
        const val DEFAULT_CUSTOM_TEMPLATE = "{path} {caption}"
    }
}

/**
 * Snapshot pengaturan fitur upload global + per agent yang disimpan persisten di perangkat.
 */
@Serializable
@Immutable
data class UploadPreferencesState(
    val defaultPreset: AgentUploadPreset = AgentUploadPreset.PLAIN_PATH,
    val defaultAutoEnter: Boolean = false,
    val networkPolicy: UploadNetworkPolicy = UploadNetworkPolicy.ALLOW_CELLULAR,
    val resizeImages1568: Boolean = false,
    val stripExifAndGps: Boolean = true,
    val perAgentConfigs: Map<String, AgentUploadConfig> = emptyMap()
) {
    /**
     * Mengembalikan konfigurasi khusus untuk [sessionName] atau menurunkan default global bila belum disetel.
     */
    fun resolveForAgent(sessionName: String): AgentUploadConfig {
        val clean = sessionName.trim()
        return perAgentConfigs[clean] ?: AgentUploadConfig(
            sessionName = clean,
            preset = defaultPreset,
            customTemplate = AgentUploadConfig.DEFAULT_CUSTOM_TEMPLATE,
            autoEnter = defaultAutoEnter,
            wrapUntrustedNotice = false
        )
    }
}

/**
 * Hasil spesifik pengiriman path file + caption ke prompt `tmux` oleh `TmuxSender`.
 */
@Serializable
enum class ChatDeliveryStatus {
    INSERTED_WITHOUT_ENTER,
    SENT_WITH_ENTER,
    HELD_FOR_AGENT_BUSY,
    FAILED
}

/**
 * Rincian eksekusi penyisipan pesan file unggahan ke `tmux`.
 */
@Immutable
data class TmuxDeliveryResult(
    val status: ChatDeliveryStatus,
    val renderedText: String = "",
    val pressedEnter: Boolean = false,
    val heldReasonStatus: AgentStatus? = null,
    val errorMessage: String? = null
)

/**
 * Representasi satu item tugas unggah beserta progres, path server, dan informasi kesalahannya.
 */
@Serializable
@Immutable
data class UploadTaskItem(
    val taskId: String,
    val batchId: String = "",
    val targetAgent: String,
    val originalName: String,
    val safeName: String,
    val dateFolder: String = "",
    val mimeType: String,
    val category: UploadFileCategory,
    val sourceKind: UploadSourceKind,
    val totalBytes: Long,
    val bytesSent: Long = 0L,
    val sha256: String = "",
    val state: UploadState = UploadState.QUEUED,
    val localStagingPath: String = "",
    val remotePartPath: String = "",
    val remoteFinalPath: String = "",
    val remoteMetaPath: String = "",
    val caption: String = "",
    val forceBypassWifiOnly: Boolean = false,
    val autoEnterOverride: Boolean? = null,
    val wrapUntrustedNoticeOverride: Boolean? = null,
    val retryAttempt: Int = 0,
    val thumbnailPath: String? = null,
    val exifStripped: Boolean = false,
    val resizedMaxPx: Int? = null,
    val derivedArtifactPaths: List<String> = emptyList(),
    val chatDeliveryStatus: ChatDeliveryStatus? = null,
    val renderedPromptText: String = "",
    val heldReasonStatus: AgentStatus? = null,
    val errorMessage: String? = null,
    val errorCode: UploadErrorCode? = null,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
) {
    val progressFraction: Float
        get() = if (totalBytes <= 0L) {
            if (state == UploadState.DELIVERED || state == UploadState.SENT_TO_CHAT) 1f else 0f
        } else {
            (bytesSent.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        }
}

/**
 * Satu berkas yang sudah langsung di-stage ke cache privat saat Share Sheet diterima agar
 * tetap dapat dibaca walau izin URI sementara dari aplikasi pengirim kedaluwarsa.
 */
@Immutable
data class PendingShareItem(
    val taskId: String,
    val stagingPath: String,
    val originalName: String,
    val safeName: String,
    val dateFolder: String,
    val mimeType: String,
    val category: UploadFileCategory,
    val sizeBytes: Long,
    val sha256: String,
    val sourceKind: UploadSourceKind = UploadSourceKind.SHARE_SHEET,
    val thumbnailPath: String? = null,
    val exifStripped: Boolean = false,
    val resizedMaxPx: Int? = null
)

/**
 * Batch berkas hasil salin awal Share Sheet Android (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`)
 * yang menunggu pengguna memilih target agent & menekan kirim di Composer.
 */
@Immutable
data class PendingShareBatch(
    val shareId: String,
    val items: List<PendingShareItem>,
    val rejectedNotes: List<String> = emptyList(),
    val suggestedCaption: String = ""
)

/**
 * Hasil akhir eksekusi satu berkas dari [SingleUploadRunner].
 */
sealed interface SingleUploadOutcome {
    data class Delivered(val item: UploadTaskItem) : SingleUploadOutcome

    data class Cancelled(val item: UploadTaskItem) : SingleUploadOutcome

    data class Failed(
        val item: UploadTaskItem,
        val isTransient: Boolean
    ) : SingleUploadOutcome
}
