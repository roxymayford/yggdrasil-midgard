package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable

/**
 * Ringkasan status kesehatan penyimpanan server & retensi 7 hari untuk ditampilkan pada
 * banner Outbox Browser (`EXPORT_SPEC.md` Bagian 10.5 & `TESTING.md` 7.2).
 */
@Immutable
data class ExportRetentionBannerState(
    val serverFreeBytes: Long? = null,
    val isServerDiskLow: Boolean = false,
    val lowDiskWarningText: String? = null,
    val expiringSoonCount: Int = 0,
    val expiringWarningText: String? = null,
    val retentionSummaryText: String? = null
)

/**
 * Evaluator murni banner peringatan disk server `< 2 GB` serta pengingat masa retensi 7 hari
 * untuk entri di dalam `~/roxterm-outbox/`.
 */
object ExportRetentionBannerPolicy {

    /**
     * Membangun [ExportRetentionBannerState] dari sisa disk server dan daftar entri Outbox saat ini.
     */
    fun evaluate(
        rootKind: OutboxRootKind,
        entries: List<OutboxEntry>,
        serverFreeBytes: Long?,
        nowEpochSec: Long = System.currentTimeMillis() / 1_000L
    ): ExportRetentionBannerState {
        val lowDisk = serverFreeBytes != null &&
            serverFreeBytes < PreviewQuotaPolicy.SERVER_MIN_FREE_BYTES
        val lowDiskText = if (lowDisk && serverFreeBytes != null) {
            "Peringatan server: sisa disk ${UploadQuotaPolicy.formatHumanSize(serverFreeBytes)} " +
                "(< 2 GB); cache thumbnail & zip sementara ditahan."
        } else {
            null
        }

        val isOutboxScope = rootKind != OutboxRootKind.ALLOWLIST_PROJECT
        val expiringSoonCount = if (isOutboxScope) {
            entries.count { entry ->
                entry.isRegularFile &&
                    OutboxPolicy.computeRetentionDaysRemaining(entry.modifiedAtEpochSec, nowEpochSec) <= 1
            }
        } else {
            0
        }

        val expiringText = if (expiringSoonCount > 0) {
            "$expiringSoonCount berkas Outbox mendekati batas retensi ${OutboxPolicy.RETENTION_DAYS} hari " +
                "(segera unduh agar tidak terhapus otomatis)."
        } else {
            null
        }

        val summaryText = if (isOutboxScope) {
            "Retensi server: Outbox & Inbox ${OutboxPolicy.RETENTION_DAYS} hari • Cache <= 256 MB (24 jam)"
        } else {
            null
        }

        return ExportRetentionBannerState(
            serverFreeBytes = serverFreeBytes,
            isServerDiskLow = lowDisk,
            lowDiskWarningText = lowDiskText,
            expiringSoonCount = expiringSoonCount,
            expiringWarningText = expiringText,
            retentionSummaryText = summaryText
        )
    }
}
