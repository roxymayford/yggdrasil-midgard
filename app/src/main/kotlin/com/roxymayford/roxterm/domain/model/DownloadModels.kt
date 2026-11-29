package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * Siklus hidup satu tugas unduhan berkas dari Outbox server menuju `MediaStore.Downloads` HP.
 */
@Serializable
enum class DownloadState {
    QUEUED,
    DOWNLOADING,
    VERIFYING,
    SAVED,
    FAILED,
    CANCELLED
}

/**
 * Status verifikasi SHA-256 berkas unduhan antara `.part` lokal dan `sha256sum` server.
 */
@Serializable
enum class DownloadVerificationStatus {
    PENDING,
    VERIFIED,
    VERIFY_SKIPPED,
    FAILED_MISMATCH
}

/**
 * Kode kesalahan deterministik fitur unduhan Outbox untuk pemetaan retry vs gagal permanen.
 */
@Serializable
enum class DownloadErrorCode {
    FILE_TOO_LARGE,
    CONTAINMENT_VIOLATION,
    SYMLINK_BLOCKED,
    REMOTE_FILE_MISSING,
    HASH_MISMATCH,
    LOCAL_DISK_FULL,
    MEDIASTORE_WRITE_FAILED,
    SSH_DISCONNECTED,
    HOST_KEY_BLOCKED,
    IO_FAILURE,
    CANCELLED
}

/**
 * Kebijakan jaringan seluler/Wi-Fi untuk unduhan berkas dari server (`EXPORT_SPEC.md` Bagian 11).
 */
@Serializable
enum class DownloadNetworkPolicy(val label: String) {
    CONFIRM_CELLULAR_OVER_100MB("Konfirmasi Seluler > 100 MB"),
    WIFI_ONLY_OVER_100MB("Hanya Wi-Fi (> 100 MB)"),
    WIFI_ONLY_ALL("Hanya Wi-Fi (Semua)"),
    ALLOW_ALL("Izinkan Semua")
}

/**
 * Aturan kuota, timeout SHA-256 berskala ukuran berkas, kebijakan seluler, dan keamanan buka file.
 */
object DownloadQuotaPolicy {
    const val MAX_DOWNLOAD_FILE_BYTES: Long = 2L * 1024L * 1024L * 1024L
    const val CELLULAR_CONFIRM_THRESHOLD_BYTES: Long = 100L * 1024L * 1024L
    const val MAX_AUTO_RETRIES: Int = 5
    const val MIN_SHA256_TIMEOUT_SEC: Long = 30L
    const val MAX_SHA256_TIMEOUT_SEC: Long = 300L
    const val SHA256_THROUGHPUT_BYTES_PER_SEC: Long = 20L * 1024L * 1024L
    const val MIN_FREE_STORAGE_MARGIN_BYTES: Long = 16L * 1024L * 1024L

    /**
     * Menghitung timeout `sha256sum` server: `clamp(sizeBytes / 20 MB/s, 30 s, 300 s)`.
     */
    fun computeSha256TimeoutSeconds(sizeBytes: Long): Long {
        val safeBytes = sizeBytes.coerceAtLeast(0L)
        val estimatedSeconds = safeBytes / SHA256_THROUGHPUT_BYTES_PER_SEC
        return estimatedSeconds.coerceIn(MIN_SHA256_TIMEOUT_SEC, MAX_SHA256_TIMEOUT_SEC)
    }

    /**
     * Memeriksa apakah tugas antrean wajib menunggu jaringan `UNMETERED` (Wi-Fi) di WorkManager.
     */
    fun requiresUnmeteredWifi(
        policy: DownloadNetworkPolicy,
        totalBytes: Long,
        forceBypassWifiOnly: Boolean
    ): Boolean {
        if (forceBypassWifiOnly) return false
        return when (policy) {
            DownloadNetworkPolicy.ALLOW_ALL,
            DownloadNetworkPolicy.CONFIRM_CELLULAR_OVER_100MB -> false
            DownloadNetworkPolicy.WIFI_ONLY_OVER_100MB -> totalBytes > CELLULAR_CONFIRM_THRESHOLD_BYTES
            DownloadNetworkPolicy.WIFI_ONLY_ALL -> true
        }
    }

    /**
     * Memeriksa apakah UI wajib memunculkan dialog konfirmasi sebelum mengunduh lewat seluler/terbatas.
     */
    fun requiresCellularConfirmation(
        policy: DownloadNetworkPolicy,
        totalBytes: Long,
        isUnmeteredWifi: Boolean
    ): Boolean {
        if (isUnmeteredWifi) return false
        return when (policy) {
            DownloadNetworkPolicy.CONFIRM_CELLULAR_OVER_100MB -> totalBytes > CELLULAR_CONFIRM_THRESHOLD_BYTES
            DownloadNetworkPolicy.WIFI_ONLY_OVER_100MB,
            DownloadNetworkPolicy.WIFI_ONLY_ALL,
            DownloadNetworkPolicy.ALLOW_ALL -> false
        }
    }

    /**
     * Memvalidasi batas ukuran unduhan maks `2 GB/file`. Mengembalikan `null` bila valid.
     */
    fun validateDownloadSize(fileName: String, sizeBytes: Long): String? {
        if (sizeBytes < 0L) {
            return "Ukuran berkas '$fileName' tidak valid."
        }
        if (sizeBytes > MAX_DOWNLOAD_FILE_BYTES) {
            return "Berkas '$fileName' (${UploadQuotaPolicy.formatHumanSize(sizeBytes)}) melebihi batas unduhan 2 GB per file."
        }
        return null
    }

    /**
     * Kebijakan `Q11`: file berisiko (`.apk`, `.sh`, `.exe`, dll.) tidak pernah menyediakan tombol Buka,
     * melainkan hanya tombol Bagikan lewat Share Sheet.
     */
    fun canOpenDirectly(isRisky: Boolean): Boolean = !isRisky
}

/**
 * Representasi satu tugas unduhan Outbox persisten di [com.roxymayford.roxterm.data.local.DownloadQueueDataStore].
 */
@Serializable
@Immutable
data class DownloadTaskItem(
    val taskId: String,
    val batchId: String = "",
    val remotePath: String,
    val allowedRootPath: String,
    val relativePath: String,
    val agentSession: String? = null,
    val originalRawName: String,
    val sanitizedFileName: String,
    val localPartPath: String,
    val savedMediaUri: String? = null,
    val savedRelativePath: String = "",
    val savedDisplayName: String = "",
    val mimeType: String = "application/octet-stream",
    val category: UploadFileCategory = UploadFileCategory.OTHER,
    val totalBytes: Long = 0L,
    val bytesDownloaded: Long = 0L,
    val remoteModifiedAtEpochSec: Long = 0L,
    val localSha256: String = "",
    val serverSha256: String = "",
    val verificationStatus: DownloadVerificationStatus = DownloadVerificationStatus.PENDING,
    val verificationNote: String? = null,
    val isRisky: Boolean = false,
    val isSensitive: Boolean = false,
    val state: DownloadState = DownloadState.QUEUED,
    val forceBypassWifiOnly: Boolean = false,
    val deleteRemoteAfterDownload: Boolean = false,
    val retryAttempt: Int = 0,
    val errorCode: DownloadErrorCode? = null,
    val errorMessage: String? = null,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
) {
    val canOpenDirectly: Boolean
        get() = DownloadQuotaPolicy.canOpenDirectly(isRisky)

    val progressFraction: Float
        get() = when {
            state == DownloadState.SAVED -> 1f
            totalBytes <= 0L -> 0f
            else -> (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        }
}

/**
 * Hasil penyalinan berkas terverifikasi ke penyimpanan Downloads HP (`MediaStore.Downloads` / backend uji).
 */
@Immutable
data class SavedMediaResult(
    val contentUri: String,
    val savedDisplayName: String,
    val savedRelativePath: String,
    val mimeType: String
)

/**
 * Hasil eksekusi satu berkas dari [com.roxymayford.roxterm.data.export.SingleDownloadRunner].
 */
sealed interface SingleDownloadOutcome {
    data class Saved(val item: DownloadTaskItem) : SingleDownloadOutcome

    data class Cancelled(val item: DownloadTaskItem) : SingleDownloadOutcome

    data class Failed(
        val item: DownloadTaskItem,
        val isTransient: Boolean
    ) : SingleDownloadOutcome
}
