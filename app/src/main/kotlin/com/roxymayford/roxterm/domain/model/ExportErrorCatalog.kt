package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.core.common.SshResult
import java.util.Locale

/**
 * Deskripsi kesalahan terstruktur beserta saran pemulihan untuk antrean unduhan Outbox,
 * eksekusi skrip pratinjau/zip server, dan riwayat unduhan.
 */
@Immutable
data class ExportErrorDescriptor(
    val codeLabel: String,
    val title: String,
    val userMessage: String,
    val recoveryHint: String,
    val isRetryable: Boolean
)

/**
 * Katalog pemetaan terpusat untuk seluruh [DownloadErrorCode], [ServerExportScriptStatus],
 * serta kegagalan SSH/SFTP pada fitur Export (`EXPORT_SPEC.md` & `TESTING.md` 7.2).
 */
object ExportErrorCatalog {

    /**
     * Mengembalikan [ExportErrorDescriptor] lengkap untuk [errorCode] unduhan Outbox.
     */
    fun describe(
        errorCode: DownloadErrorCode,
        detailMessage: String? = null
    ): ExportErrorDescriptor {
        val cleanDetail = detailMessage?.trim()?.takeIf { it.isNotEmpty() }
        return when (errorCode) {
            DownloadErrorCode.FILE_TOO_LARGE -> ExportErrorDescriptor(
                codeLabel = errorCode.name,
                title = "Ukuran Melebihi Batas Aman",
                userMessage = cleanDetail ?: "Berkas atau kumpulan berkas melebihi batas transfer yang diizinkan.",
                recoveryHint = "Unduh sebagian berkas lebih dulu atau pecah isi folder sebelum diunduh.",
                isRetryable = false
            )
            DownloadErrorCode.CONTAINMENT_VIOLATION -> ExportErrorDescriptor(
                codeLabel = errorCode.name,
                title = "Path Di Luar Root Terizinkan",
                userMessage = cleanDetail ?: "Path target melanggar batas containment Outbox/Allowlist.",
                recoveryHint = "Pastikan berkas berada di ~/roxterm-outbox/ atau folder allowlist yang sah.",
                isRetryable = false
            )
            DownloadErrorCode.SYMLINK_BLOCKED -> ExportErrorDescriptor(
                codeLabel = errorCode.name,
                title = "Symlink Ditolak Demi Keamanan",
                userMessage = cleanDetail ?: "RoxTerm menolak symlink atau komponen path yang melalui symlink.",
                recoveryHint = "Salin berkas asli langsung ke dalam folder Outbox tanpa tautan simbolik.",
                isRetryable = false
            )
            DownloadErrorCode.REMOTE_FILE_MISSING -> ExportErrorDescriptor(
                codeLabel = errorCode.name,
                title = "Berkas Tidak Lagi Ada di Server",
                userMessage = cleanDetail ?: "Berkas target sudah dihapus, dipindah, atau terkena retensi 7 hari.",
                recoveryHint = "Muat ulang daftar Outbox atau minta agen membuat ulang berkas hasil.",
                isRetryable = false
            )
            DownloadErrorCode.HASH_MISMATCH -> ExportErrorDescriptor(
                codeLabel = errorCode.name,
                title = "Checksum SHA-256 Tidak Cocok",
                userMessage = cleanDetail ?: "Hash berkas hasil unduhan tidak cocok dengan SHA-256 di server.",
                recoveryHint = "Tekan Ulangi untuk mengunduh ulang secara utuh dan memastikan berkas tidak korup.",
                isRetryable = true
            )
            DownloadErrorCode.LOCAL_DISK_FULL -> ExportErrorDescriptor(
                codeLabel = errorCode.name,
                title = "Penyimpanan HP Hampir Penuh",
                userMessage = cleanDetail ?: "Ruang kosong penyimpanan lokal ponsel tidak mencukupi.",
                recoveryHint = "Kosongkan ruang penyimpanan di HP lalu tekan Ulangi (Resume).",
                isRetryable = true
            )
            DownloadErrorCode.MEDIASTORE_WRITE_FAILED -> ExportErrorDescriptor(
                codeLabel = errorCode.name,
                title = "Gagal Menyimpan ke Folder Download",
                userMessage = cleanDetail ?: "MediaStore Downloads menolak penulisan atau gagal memfinalisasi berkas.",
                recoveryHint = "Periksa sisa penyimpanan HP dan izin penyimpanan, lalu tekan Ulangi.",
                isRetryable = true
            )
            DownloadErrorCode.SSH_DISCONNECTED -> ExportErrorDescriptor(
                codeLabel = errorCode.name,
                title = "Koneksi SSH Terputus",
                userMessage = cleanDetail ?: "Sesi SSH/SFTP terputus sebelum transfer selesai.",
                recoveryHint = "Pulihkan koneksi SSH; berkas .part tersimpan dapat dilanjutkan (resume).",
                isRetryable = true
            )
            DownloadErrorCode.HOST_KEY_BLOCKED -> ExportErrorDescriptor(
                codeLabel = errorCode.name,
                title = "Verifikasi Host Key Server Ditolak",
                userMessage = cleanDetail ?: "Koneksi diblokir karena sidik jari kunci host SSH tidak sesuai pin.",
                recoveryHint = "Periksa identitas server Anda di Setelan Koneksi sebelum melanjutkan.",
                isRetryable = false
            )
            DownloadErrorCode.IO_FAILURE -> ExportErrorDescriptor(
                codeLabel = errorCode.name,
                title = "Gangguan I/O Transfer Outbox",
                userMessage = cleanDetail ?: "Terjadi kegagalan baca/tulis SFTP saat mengunduh berkas.",
                recoveryHint = "Periksa stabilitas jaringan dan server, lalu tekan Ulangi (Resume).",
                isRetryable = true
            )
            DownloadErrorCode.CANCELLED -> ExportErrorDescriptor(
                codeLabel = errorCode.name,
                title = "Unduhan Dibatalkan",
                userMessage = cleanDetail ?: "Proses unduhan dihentikan oleh pengguna.",
                recoveryHint = "Tekan Ulangi jika Anda masih memerlukan berkas ini.",
                isRetryable = true
            )
        }
    }

    /**
     * Memetakan status terstruktur skrip helper server (`roxterm-export.py`) menjadi [ExportErrorDescriptor].
     */
    fun fromScriptStatus(
        status: ServerExportScriptStatus,
        detailMessage: String? = null
    ): ExportErrorDescriptor {
        val cleanDetail = detailMessage?.trim()?.takeIf { it.isNotEmpty() }
        return when (status) {
            ServerExportScriptStatus.OK -> ExportErrorDescriptor(
                codeLabel = "OK",
                title = "Skrip Server Siap",
                userMessage = cleanDetail ?: "Operasi pratinjau/arsip server berhasil.",
                recoveryHint = "Tidak ada tindakan yang diperlukan.",
                isRetryable = false
            )
            ServerExportScriptStatus.BUSY -> ExportErrorDescriptor(
                codeLabel = "BUSY",
                title = "Server Sedang Memproses Tugas Lain",
                userMessage = cleanDetail ?: "Lock eksekusi roxterm-export sedang dipakai operasi lain.",
                recoveryHint = "Tunggu beberapa detik lalu muat ulang pratinjau.",
                isRetryable = true
            )
            ServerExportScriptStatus.TOO_LARGE -> ExportErrorDescriptor(
                codeLabel = "TOO_LARGE",
                title = "Ukuran Melebihi Batas Proses Server",
                userMessage = cleanDetail ?: "Gambar > 20 MB / > 40 MP atau bundling ZIP > 200 MB / > 1.000 berkas.",
                recoveryHint = "Unduh berkas langsung tanpa thumbnail atau kurangi jumlah file dalam pilihan.",
                isRetryable = false
            )
            ServerExportScriptStatus.NO_SPACE -> ExportErrorDescriptor(
                codeLabel = "NO_SPACE",
                title = "Ruang Disk Server Kritis (< 2 GB)",
                userMessage = cleanDetail ?: "Sisa ruang disk server < 2 GB sehingga pratinjau/ZIP sementara ditahan.",
                recoveryHint = "Bersihkan berkas lama di server agar sisa disk kembali >= 2 GB.",
                isRetryable = false
            )
            ServerExportScriptStatus.SYMLINK_BLOCKED -> describe(
                DownloadErrorCode.SYMLINK_BLOCKED,
                cleanDetail
            )
            ServerExportScriptStatus.CONTAINMENT -> describe(
                DownloadErrorCode.CONTAINMENT_VIOLATION,
                cleanDetail
            )
            ServerExportScriptStatus.NOT_FOUND -> describe(
                DownloadErrorCode.REMOTE_FILE_MISSING,
                cleanDetail
            )
            ServerExportScriptStatus.ZIP_BOMB -> ExportErrorDescriptor(
                codeLabel = "ZIP_BOMB",
                title = "Arsip Berpotensi Berbahaya (Zip Bomb)",
                userMessage = cleanDetail ?: "Rasio kompresi > 100:1 atau ukuran ekstrak > 10 GB terdeteksi.",
                recoveryHint = "Pratinjau diblokir untuk melindungi memori server. Periksa sumber arsip terlebih dahulu.",
                isRetryable = false
            )
            ServerExportScriptStatus.UNSUPPORTED -> ExportErrorDescriptor(
                codeLabel = "UNSUPPORTED",
                title = "Format Tidak Didukung Skrip Server",
                userMessage = cleanDetail ?: "Format gambar/arsip belum didukung di skrip helper server.",
                recoveryHint = "Anda tetap dapat mengunduh berkas mentah langsung ke folder Download/roxterm/.",
                isRetryable = false
            )
            ServerExportScriptStatus.ERROR -> fromMessage(cleanDetail)
        }
    }

    /**
     * Memetakan kegagalan transport [SshResult.Failure] pada jalur Export/Outbox.
     */
    fun fromSshFailure(
        failure: SshResult.Failure,
        detailOverride: String? = null
    ): ExportErrorDescriptor {
        val raw = detailOverride?.takeIf { it.isNotBlank() } ?: failure.message
        return when (failure) {
            is SshResult.Failure.HostKeyMismatch,
            is SshResult.Failure.HostKeyUntrusted -> describe(
                DownloadErrorCode.HOST_KEY_BLOCKED,
                raw
            )
            is SshResult.Failure.AuthenticationFailed,
            is SshResult.Failure.NetworkUnreachable -> describe(
                DownloadErrorCode.SSH_DISCONNECTED,
                raw
            )
            is SshResult.Failure.CommandRejected -> {
                fromMessage(raw).let { mapped ->
                    if (mapped.codeLabel == DownloadErrorCode.IO_FAILURE.name) {
                        describe(DownloadErrorCode.CONTAINMENT_VIOLATION, raw)
                    } else {
                        mapped
                    }
                }
            }
            is SshResult.Failure.UnknownError -> fromMessage(raw)
        }
    }

    /**
     * Memetakan pesan teks mentah menjadi [ExportErrorDescriptor] terstruktur.
     */
    fun fromMessage(rawMessage: String?): ExportErrorDescriptor {
        val msg = rawMessage?.trim().orEmpty()
        val lower = msg.lowercase(Locale.ROOT)
        return when {
            lower.contains("host key") || lower.contains("fingerprint") ->
                describe(DownloadErrorCode.HOST_KEY_BLOCKED, msg)
            lower.contains("symlink") ->
                describe(DownloadErrorCode.SYMLINK_BLOCKED, msg)
            lower.contains("containment") || lower.contains("luar root") || lower.contains("escape") ->
                describe(DownloadErrorCode.CONTAINMENT_VIOLATION, msg)
            lower.contains("zip bomb") || lower.contains("zip_bomb") ->
                fromScriptStatus(ServerExportScriptStatus.ZIP_BOMB, msg)
            lower.contains("2 gb") || lower.contains("no_space") || lower.contains("disk server") ->
                fromScriptStatus(ServerExportScriptStatus.NO_SPACE, msg)
            lower.contains("no space left") || lower.contains("penyimpanan lokal") ->
                describe(DownloadErrorCode.LOCAL_DISK_FULL, msg)
            lower.contains("sha-256") || lower.contains("checksum") || lower.contains("hash") ->
                describe(DownloadErrorCode.HASH_MISMATCH, msg)
            lower.contains("mediastore") || lower.contains("downloads") ->
                describe(DownloadErrorCode.MEDIASTORE_WRITE_FAILED, msg)
            lower.contains("no such file") || lower.contains("tidak ditemukan") || lower.contains("not_found") ->
                describe(DownloadErrorCode.REMOTE_FILE_MISSING, msg)
            lower.contains("200 mb") || lower.contains("too_large") || lower.contains("melebihi") ->
                describe(DownloadErrorCode.FILE_TOO_LARGE, msg)
            lower.contains("terputus") || lower.contains("disconnect") || lower.contains("broken pipe") ->
                describe(DownloadErrorCode.SSH_DISCONNECTED, msg)
            lower.contains("dibatalkan") || lower.contains("cancel") ->
                describe(DownloadErrorCode.CANCELLED, msg)
            else -> describe(
                DownloadErrorCode.IO_FAILURE,
                msg.ifEmpty { "Terjadi gangguan tak terduga pada operasi Export/Outbox." }
            )
        }
    }
}
