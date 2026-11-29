package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable

/**
 * Representasi satu berkas di inbox server untuk evaluasi kebijakan retensi 7 hari,
 * pembersihan berkas yatim `.part` 24 jam, dan pemangkasan kuota 5 GB.
 */
@Immutable
data class InboxFileCandidate(
    val path: String,
    val sizeBytes: Long,
    val modifiedAtEpochMs: Long,
    val isPartFile: Boolean = false,
    val hasFinalCounterpart: Boolean = false
)

/**
 * Rencana pembersihan deterministik untuk menguji dan menyinkronkan kebijakan retensi inbox server.
 */
@Immutable
data class InboxCleanupPlan(
    val orphanPartPaths: List<String>,
    val expiredPaths: List<String>,
    val quotaEvictionPaths: List<String>,
    val projectedRemainingBytes: Long
) {
    val allPathsToDelete: List<String>
        get() = orphanPartPaths + expiredPaths + quotaEvictionPaths
}

/**
 * Evaluator murni kebijakan pembersihan inbox (`7 hari` retensi, `.part > 24 jam`, batas total `5 GB`)
 * serta ambang peringatan kapasitas bagi UI Riwayat.
 */
object InboxCleanupPolicy {

    private const val MILLIS_PER_HOUR = 60L * 60L * 1000L
    private const val MILLIS_PER_DAY = 24L * MILLIS_PER_HOUR
    private const val QUOTA_WARNING_PERCENT = 85L
    private const val DISK_WARNING_EXTRA_BYTES = 1024L * 1024L * 1024L

    /**
     * Menghitung berkas yang wajib dihapus berdasarkan umur `.part`, umur retensi final,
     * serta batas maksimal total kuota inbox (menghapus yang paling tua lebih dulu).
     */
    fun evaluateCleanupPlan(
        candidates: List<InboxFileCandidate>,
        nowEpochMs: Long,
        retentionDays: Int = UploadQuotaPolicy.RETENTION_DAYS,
        orphanPartHours: Int = UploadQuotaPolicy.ORPHAN_PART_MAX_AGE_HOURS,
        maxInboxBytes: Long = UploadQuotaPolicy.MAX_INBOX_BYTES
    ): InboxCleanupPlan {
        val partCutoffMs = nowEpochMs - orphanPartHours.coerceAtLeast(1) * MILLIS_PER_HOUR
        val retentionCutoffMs = nowEpochMs - retentionDays.coerceAtLeast(1) * MILLIS_PER_DAY

        val orphanParts = mutableListOf<String>()
        val expired = mutableListOf<String>()
        val surviving = mutableListOf<InboxFileCandidate>()

        for (item in candidates) {
            when {
                item.isPartFile && item.modifiedAtEpochMs < partCutoffMs && !item.hasFinalCounterpart -> {
                    orphanParts.add(item.path)
                }
                item.modifiedAtEpochMs < retentionCutoffMs -> {
                    expired.add(item.path)
                }
                else -> {
                    surviving.add(item)
                }
            }
        }

        var remainingBytes = surviving.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val quotaEvictions = mutableListOf<String>()

        if (remainingBytes > maxInboxBytes.coerceAtLeast(0L)) {
            val oldestFirst = surviving.sortedWith(
                compareBy<InboxFileCandidate> { it.modifiedAtEpochMs }.thenBy { it.path }
            )
            for (item in oldestFirst) {
                if (remainingBytes <= maxInboxBytes) break
                quotaEvictions.add(item.path)
                remainingBytes = (remainingBytes - item.sizeBytes.coerceAtLeast(0L)).coerceAtLeast(0L)
            }
        }

        return InboxCleanupPlan(
            orphanPartPaths = orphanParts,
            expiredPaths = expired,
            quotaEvictionPaths = quotaEvictions,
            projectedRemainingBytes = remainingBytes
        )
    }

    /**
     * Mengembalikan `true` jika pemakaian inbox telah mencapai atau melampaui 85% kuota 5 GB.
     */
    fun isInboxQuotaWarning(
        inboxUsedBytes: Long,
        maxInboxBytes: Long = UploadQuotaPolicy.MAX_INBOX_BYTES
    ): Boolean {
        if (maxInboxBytes <= 0L) return false
        return (inboxUsedBytes.coerceAtLeast(0L) * 100L) >= (maxInboxBytes * QUOTA_WARNING_PERCENT)
    }

    /**
     * Mengembalikan `true` jika sisa ruang disk server mendekati atau di bawah ambang aman 2 GB + 1 GB penyangga.
     */
    fun isDiskLowWarning(
        filesystemAvailableBytes: Long,
        minFreeBytes: Long = UploadQuotaPolicy.MIN_SERVER_FREE_BYTES
    ): Boolean {
        return filesystemAvailableBytes in 1L..(minFreeBytes + DISK_WARNING_EXTRA_BYTES) ||
            filesystemAvailableBytes == 0L
    }
}
