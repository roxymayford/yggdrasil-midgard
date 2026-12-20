package com.roxymayford.roxterm.domain.model

/**
 * Hasil evaluasi kelayakan pengemasan folder sebagai arsip `ZIP_STORED` sementara di server.
 */
sealed interface ZipEligibilityResult {
    data class Eligible(
        val fileCount: Int,
        val totalBytes: Long
    ) : ZipEligibilityResult

    data class Ineligible(
        val reason: String,
        val exceededFileLimit: Boolean = false,
        val exceededSizeLimit: Boolean = false,
        val lowServerDisk: Boolean = false,
        val emptyFolder: Boolean = false
    ) : ZipEligibilityResult
}

/**
 * Kebijakan & batas pengunduhan multi-file / folder rekursif dan opsi ZIP `STORED` server (`EXPORT_SPEC.md` 7.4).
 */
object ZipOptionPolicy {
    const val MAX_ZIP_FILES: Int = 1_000
    const val MAX_ZIP_SOURCE_BYTES: Long = 200L * 1024L * 1024L
    const val MAX_RECURSIVE_FOLDER_FILES: Int = 2_000
    const val MIN_SERVER_FREE_DISK_BYTES: Long = 2L * 1024L * 1024L * 1024L

    /**
     * Mengevaluasi apakah kumpulan berkas ([fileCount], [totalBytes]) memenuhi syarat pembuatan
     * `ZIP_STORED` sementara di server (`<= 1.000` file, `<= 200 MB`, sisa disk `>= 2 GB`).
     */
    fun evaluateZipEligibility(
        fileCount: Int,
        totalBytes: Long,
        serverFreeBytes: Long? = null
    ): ZipEligibilityResult {
        if (fileCount <= 0) {
            return ZipEligibilityResult.Ineligible(
                reason = "Folder tidak berisi file reguler untuk dikemas ke ZIP.",
                emptyFolder = true
            )
        }
        if (fileCount > MAX_ZIP_FILES) {
            return ZipEligibilityResult.Ineligible(
                reason = "Jumlah file ($fileCount) melebihi batas ZIP server ($MAX_ZIP_FILES file); gunakan unduhan rekursif.",
                exceededFileLimit = true
            )
        }
        if (totalBytes > MAX_ZIP_SOURCE_BYTES) {
            return ZipEligibilityResult.Ineligible(
                reason = "Total ukuran (${UploadQuotaPolicy.formatHumanSize(totalBytes)}) melebihi batas ZIP server 200 MB; gunakan unduhan rekursif.",
                exceededSizeLimit = true
            )
        }
        if (serverFreeBytes != null && serverFreeBytes < MIN_SERVER_FREE_DISK_BYTES) {
            return ZipEligibilityResult.Ineligible(
                reason = "Ruang disk server (${UploadQuotaPolicy.formatHumanSize(serverFreeBytes)}) di bawah batas aman 2 GB.",
                lowServerDisk = true
            )
        }
        return ZipEligibilityResult.Eligible(
            fileCount = fileCount,
            totalBytes = totalBytes.coerceAtLeast(0L)
        )
    }

    /**
     * Memvalidasi batas aman ekspansi rekursif folder (`<= 2.000` file per permintaan).
     */
    fun validateRecursiveFileCount(collectedFileCount: Int): String? {
        if (collectedFileCount <= 0) {
            return "Folder yang dipilih tidak memiliki file reguler untuk diunduh."
        }
        if (collectedFileCount > MAX_RECURSIVE_FOLDER_FILES) {
            return "Folder berisi lebih dari $MAX_RECURSIVE_FOLDER_FILES file; perkecil pilihan atau pilih subfolder lebih spesifik."
        }
        return null
    }
}
