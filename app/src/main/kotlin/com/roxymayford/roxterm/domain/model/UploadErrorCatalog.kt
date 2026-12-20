package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.core.common.SshResult
import java.util.Locale

/**
 * Deskripsi kesalahan terstruktur beserta saran pemulihan bagi pengguna pada antrean, riwayat,
 * dan notifikasi unggahan.
 */
@Immutable
data class UploadErrorDescriptor(
    val code: UploadErrorCode,
    val title: String,
    val userMessage: String,
    val recoveryHint: String,
    val isRetryable: Boolean
)

/**
 * Katalog pemetaan terpusat untuk seluruh [UploadErrorCode] dan pesan kesalahan umum
 * (kuota, ruang disk server, kontainment path, hash, koneksi SSH/SFTP, host key, dan pembatalan).
 */
object UploadErrorCatalog {

    /**
     * Mengembalikan [UploadErrorDescriptor] lengkap untuk [errorCode] yang sudah terklasifikasi.
     */
    fun describe(
        errorCode: UploadErrorCode,
        detailMessage: String? = null
    ): UploadErrorDescriptor {
        val cleanDetail = detailMessage?.trim()?.takeIf { it.isNotEmpty() }
        return when (errorCode) {
            UploadErrorCode.FILE_TOO_LARGE -> UploadErrorDescriptor(
                code = errorCode,
                title = "Ukuran Berkas Melebihi 200 MB",
                userMessage = cleanDetail ?: "Berkas melebihi batas maksimal 200 MB per file.",
                recoveryHint = "Pilih berkas <= 200 MB atau aktifkan opsi Perkecil Foto (1568 px).",
                isRetryable = false
            )
            UploadErrorCode.BATCH_LIMIT_EXCEEDED -> UploadErrorDescriptor(
                code = errorCode,
                title = "Batas 10 Berkas per Kiriman",
                userMessage = cleanDetail ?: "Maksimal 10 berkas dalam satu batch pengiriman.",
                recoveryHint = "Kurangi pilihan atau bagi menjadi beberapa batch terpisah.",
                isRetryable = false
            )
            UploadErrorCode.INBOX_QUOTA_EXCEEDED -> UploadErrorDescriptor(
                code = errorCode,
                title = "Kuota Inbox Server Penuh (5 GB)",
                userMessage = cleanDetail ?: "Total isi ~/roxterm-inbox mencapai batas 5 GB.",
                recoveryHint = "Buka tab Riwayat dan hapus berkas lama agar unggahan baru dapat masuk.",
                isRetryable = false
            )
            UploadErrorCode.SERVER_DISK_LOW -> UploadErrorDescriptor(
                code = errorCode,
                title = "Ruang Disk Server Hampir Habis (< 2 GB)",
                userMessage = cleanDetail ?: "Sisa disk server berada di bawah ambang aman 2 GB.",
                recoveryHint = "Hapus berkas lama di tab Riwayat atau bebaskan penyimpanan di server.",
                isRetryable = false
            )
            UploadErrorCode.CONTAINMENT_VIOLATION -> UploadErrorDescriptor(
                code = errorCode,
                title = "Path Ditolak Keamanan Server",
                userMessage = cleanDetail ?: "Target path berada di luar folder ~/roxterm-inbox atau memakai symlink.",
                recoveryHint = "Pastikan ~/roxterm-inbox adalah folder normal berizin 700, bukan symlink.",
                isRetryable = false
            )
            UploadErrorCode.HASH_MISMATCH -> UploadErrorDescriptor(
                code = errorCode,
                title = "Verifikasi SHA-256 Tidak Cocok",
                userMessage = cleanDetail ?: "Checksum berkas di server tidak identik dengan berkas sumber di HP.",
                recoveryHint = "Tekan Ulangi agar berkas diunggah ulang dari awal dengan verifikasi penuh.",
                isRetryable = true
            )
            UploadErrorCode.INVALID_AGENT -> UploadErrorDescriptor(
                code = errorCode,
                title = "Nama Agen Tujuan Tidak Valid",
                userMessage = cleanDetail ?: "Sesi agen tmux tujuan belum dipilih atau tidak valid.",
                recoveryHint = "Pilih sesi agen tmux aktif pada tab Kirim File.",
                isRetryable = false
            )
            UploadErrorCode.SSH_DISCONNECTED -> UploadErrorDescriptor(
                code = errorCode,
                title = "Koneksi SSH Terputus",
                userMessage = cleanDetail ?: "Sesi SSH ke server tidak aktif atau jaringan terputus.",
                recoveryHint = "Periksa jaringan/Tailscale lalu tekan Ulangi; transfer akan resume dari offset .part.",
                isRetryable = true
            )
            UploadErrorCode.HOST_KEY_BLOCKED -> UploadErrorDescriptor(
                code = errorCode,
                title = "Verifikasi Host Key Diblokir",
                userMessage = cleanDetail ?: "Fingerprint host key SSH belum dipercaya atau berubah.",
                recoveryHint = "Buka layar Pengaturan Koneksi untuk memeriksa dan mempercayai ulang host key.",
                isRetryable = false
            )
            UploadErrorCode.IO_FAILURE -> UploadErrorDescriptor(
                code = errorCode,
                title = "Gangguan Transfer SFTP",
                userMessage = cleanDetail ?: "Terjadi galat baca/tulis saat mentransfer berkas ke server.",
                recoveryHint = "Pastikan izin folder ~/roxterm-inbox benar (700) lalu tekan Ulangi.",
                isRetryable = true
            )
            UploadErrorCode.LOCAL_FILE_MISSING -> UploadErrorDescriptor(
                code = errorCode,
                title = "Berkas Lokal Tidak Dapat Dibaca",
                userMessage = cleanDetail ?: "Berkas staging atau URI sumber sudah tidak tersedia di perangkat.",
                recoveryHint = "Pilih ulang berkas melalui tombol Foto/Video atau Semua File.",
                isRetryable = false
            )
            UploadErrorCode.CANCELLED -> UploadErrorDescriptor(
                code = errorCode,
                title = "Unggahan Dibatalkan",
                userMessage = cleanDetail ?: "Unggahan dibatalkan oleh pengguna dan berkas .part dibersihkan.",
                recoveryHint = "Pilih ulang berkas jika masih ingin dikirim ke agen.",
                isRetryable = false
            )
        }
    }

    /**
     * Memetakan kegagalan terstruktur [SshResult.Failure] menjadi [UploadErrorDescriptor] yang konsisten.
     */
    fun fromSshFailure(
        failure: SshResult.Failure,
        detailOverride: String? = null
    ): UploadErrorDescriptor {
        val raw = detailOverride?.takeIf { it.isNotBlank() } ?: failure.message
        return when (failure) {
            is SshResult.Failure.HostKeyMismatch,
            is SshResult.Failure.HostKeyUntrusted -> describe(UploadErrorCode.HOST_KEY_BLOCKED, raw)
            is SshResult.Failure.AuthenticationFailed,
            is SshResult.Failure.NetworkUnreachable -> describe(UploadErrorCode.SSH_DISCONNECTED, raw)
            is SshResult.Failure.CommandRejected,
            is SshResult.Failure.UnknownError -> fromMessage(raw, fallbackCode = UploadErrorCode.IO_FAILURE)
        }
    }

    /**
     * Mengklasifikasikan pesan error mentah (kode `ROX_ERR:*`, I/O, jaringan, atau kuota) menjadi deskriptor jelas.
     */
    fun fromMessage(
        rawMessage: String?,
        fallbackCode: UploadErrorCode = UploadErrorCode.IO_FAILURE
    ): UploadErrorDescriptor {
        val msg = rawMessage?.trim().orEmpty()
        val lower = msg.lowercase(Locale.ROOT)
        val detectedCode = when {
            msg.contains("ROX_ERR:DISK_LOW") ||
                lower.contains("no space left") ||
                lower.contains("disk server hampir habis") ||
                lower.contains("2 gb bebas") -> UploadErrorCode.SERVER_DISK_LOW
            msg.contains("ROX_ERR:INBOX_QUOTA") ||
                lower.contains("kuota total inbox") ||
                lower.contains("kuota inbox server") -> UploadErrorCode.INBOX_QUOTA_EXCEEDED
            msg.contains("ROX_ERR:FILE_TOO_LARGE") ||
                lower.contains("melebihi batas maksimal 200 mb") -> UploadErrorCode.FILE_TOO_LARGE
            msg.contains("ROX_ERR:CONTAINMENT") ||
                lower.contains("luar folder inbox") ||
                lower.contains("traversal") -> UploadErrorCode.CONTAINMENT_VIOLATION
            msg.contains("ROX_ERR:HASH_MISMATCH") ||
                lower.contains("sha-256") ||
                lower.contains("checksum") -> UploadErrorCode.HASH_MISMATCH
            lower.contains("host key") -> UploadErrorCode.HOST_KEY_BLOCKED
            lower.contains("ssh") && (lower.contains("disconnect") || lower.contains("terputus") || lower.contains("belum terhubung")) -> {
                UploadErrorCode.SSH_DISCONNECTED
            }
            lower.contains("timed out") ||
                lower.contains("timeout") ||
                lower.contains("broken pipe") ||
                lower.contains("connection reset") ||
                lower.contains("network") -> UploadErrorCode.SSH_DISCONNECTED
            lower.contains("staging") ||
                lower.contains("file lokal") ||
                lower.contains("no such file") && lower.contains("staging") -> UploadErrorCode.LOCAL_FILE_MISSING
            lower.contains("agen") && lower.contains("tidak valid") -> UploadErrorCode.INVALID_AGENT
            lower.contains("dibatalkan") || lower.contains("cancelled") -> UploadErrorCode.CANCELLED
            else -> fallbackCode
        }
        return describe(detectedCode, msg.ifBlank { null })
    }
}
