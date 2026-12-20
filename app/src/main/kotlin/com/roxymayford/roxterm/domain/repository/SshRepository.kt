package com.roxymayford.roxterm.domain.repository

import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
import kotlinx.coroutines.flow.StateFlow
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket

/**
 * Kontrak saluran SFTP aman di atas koneksi SSH tunggal untuk transfer berkas ke file `.part`,
 * pengecekan offset resume, izin POSIX ketat (`700`/`600`), dan metadata sidecar.
 */
interface SftpTransferChannel : Closeable {

    /**
     * Mengembalikan ukuran berkas remote dalam byte bila ada, atau `null` bila berkas belum ada.
     */
    suspend fun statSizeOrNull(remotePath: String): SshResult<Long?>

    /**
     * Mengunggah berkas lokal ke [remotePartPath] mulai dari [resumeOffset] byte menggunakan potongan aman
     * dan melaporkan progres byte terkirim melalui [onProgressBytes].
     */
    suspend fun uploadFileFromOffset(
        localFile: File,
        remotePartPath: String,
        resumeOffset: Long,
        onProgressBytes: (Long) -> Unit
    ): SshResult<Long>

    /**
     * Menulis berkas teks kecil (misalnya `.meta.json`) secara utuh dan mengatur izinnya.
     */
    suspend fun writeSmallTextFile(
        remotePath: String,
        content: String,
        permissionsMode: Int = DEFAULT_FILE_PERMISSIONS
    ): SshResult<Unit>

    /**
     * Membaca berkas teks kecil dari server bila tersedia (`null` jika belum ada).
     */
    suspend fun readSmallTextFileOrNull(
        remotePath: String,
        maxBytes: Int = DEFAULT_MAX_SMALL_TEXT_BYTES
    ): SshResult<String?> {
        return SshResult.Failure.CommandRejected("Pembacaan berkas SFTP tidak didukung oleh implementasi ini.")
    }

    /**
     * Mengatur mode izin POSIX berkas/direktori remote.
     */
    suspend fun chmod(remotePath: String, permissionsMode: Int): SshResult<Unit>

    /**
     * Mengganti nama atau memindahkan berkas remote secara atomik.
     */
    suspend fun rename(oldPath: String, newPath: String): SshResult<Unit>

    /**
     * Menghapus berkas remote bila ada tanpa gagal bila berkas sudah tidak ditemukan.
     */
    suspend fun removeIfExists(remotePath: String): SshResult<Unit>

    /**
     * Menghapus direktori kosong remote bila ada tanpa gagal bila sudah tidak ditemukan.
     */
    suspend fun removeDirectoryIfExists(remotePath: String): SshResult<Unit> {
        return SshResult.Failure.CommandRejected("Penghapusan direktori SFTP tidak didukung oleh saluran transfer ini.")
    }

    /**
     * Menormalkan path asli di server via SFTP `REALPATH` pada saluran transfer aktif.
     */
    suspend fun canonicalize(remotePath: String): SshResult<String> {
        return SshResult.Failure.CommandRejected("Canonicalize SFTP tidak didukung oleh saluran transfer ini.")
    }

    /**
     * Membaca atribut `lstat` tanpa mengikuti symlink pada saluran transfer aktif.
     */
    suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
        return SshResult.Failure.CommandRejected("lstat SFTP tidak didukung oleh saluran transfer ini.")
    }

    /**
     * Mengunduh berkas remote menuju [localPartFile] mulai dari [resumeOffset] byte menggunakan
     * chunk `<= 32 KiB` dan `yield()` kooperatif serta melaporkan progres lewat [onProgressBytes].
     */
    suspend fun downloadFileFromOffset(
        remotePath: String,
        localPartFile: File,
        resumeOffset: Long,
        onProgressBytes: (Long) -> Unit
    ): SshResult<Long> {
        return SshResult.Failure.CommandRejected("Unduh SFTP tidak didukung oleh saluran transfer ini.")
    }

    companion object {
        const val DEFAULT_FILE_PERMISSIONS: Int = 0x180 // oktal 0600
        const val DEFAULT_DIR_PERMISSIONS: Int = 0x1C0 // oktal 0700
        const val PUBLIC_DIR_PERMISSIONS: Int = 0x1ED // oktal 0755
        const val DEFAULT_MAX_SMALL_TEXT_BYTES: Int = 1_048_576
    }
}

/**
 * Kontrak saluran PTY interaktif jarak jauh untuk sesi terminal `tmux`.
 * Menutup instans ini hanya melepas (*detach*) klien tanpa menghentikan proses agen `tmux` di server.
 */
interface SshPtySession : Closeable {
    val sessionName: String
    val inputStream: InputStream
    val outputStream: OutputStream
    val isOpen: Boolean

    /**
     * Mengirim permintaan SSH `window-change` agar PTY dan `tmux` menyesuaikan dimensi terminal.
     */
    fun resizeWindow(cols: Int, rows: Int, widthPx: Int, heightPx: Int)
}

/**
 * Jenis entri berkas remote hasil pembacaan atribut SFTP (`lstat` / `readdir`).
 */
enum class RemoteFileType {
    REGULAR,
    DIRECTORY,
    SYMLINK,
    OTHER
}

/**
 * Metadata atribut SFTP tanpa mengikuti symlink (`lstat`).
 */
data class RemoteStatInfo(
    val type: RemoteFileType,
    val sizeBytes: Long,
    val modifiedAtEpochSec: Long
)

/**
 * Satu entri hasil `readdir` (`SFTPClient.ls`) lengkap dengan atributnya.
 */
data class RemoteDirEntry(
    val name: String,
    val path: String,
    val type: RemoteFileType,
    val sizeBytes: Long,
    val modifiedAtEpochSec: Long
)

/**
 * Kontrak saluran SFTP read-only/penjelajahan yang terisolasi dari transfer upload/download aktif
 * untuk `canonicalize`, `lstat` (anti-symlink), `ls` (`readdir`), dan pembuatan folder outbox `700`.
 */
interface SftpBrowseChannel : Closeable {

    suspend fun canonicalize(remotePath: String): SshResult<String>

    suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?>

    suspend fun mkdirWithPermissions(
        remotePath: String,
        permissionsMode: Int = SftpTransferChannel.DEFAULT_DIR_PERMISSIONS
    ): SshResult<Unit>

    suspend fun listDirectory(remotePath: String): SshResult<List<RemoteDirEntry>>

    /**
     * Membaca potongan byte berkas remote mulai dari [offsetBytes] hingga maksimal [maxBytes]
     * memakai chunk `<= 32 KiB` dan `yield()` (untuk pratinjau teks `64 KB` & unduhan thumbnail kecil).
     */
    suspend fun readFileSlice(
        remotePath: String,
        offsetBytes: Long,
        maxBytes: Int
    ): SshResult<ByteArray> {
        return SshResult.Failure.CommandRejected("Pembacaan potongan SFTP tidak didukung oleh saluran ini.")
    }

    /**
     * Mengalirkan isi berkas remote hingga batas [maxBytes] langsung ke berkas lokal [destFile]
     * menggunakan chunk `<= 32 KiB` dan `yield()` tanpa mengalokasikan seluruh payload di heap RAM.
     */
    suspend fun readFileToLocalFile(
        remotePath: String,
        destFile: File,
        maxBytes: Long
    ): SshResult<Long> {
        if (maxBytes <= 0L) {
            return SshResult.Failure.CommandRejected("Batas unduhan pratinjau tidak valid.")
        }
        val sliceLimit = maxBytes.coerceAtMost(Int.MAX_VALUE.toLong() - 1L).toInt() + 1
        return when (val slice = readFileSlice(remotePath, offsetBytes = 0L, maxBytes = sliceLimit)) {
            is SshResult.Failure -> slice
            is SshResult.Success -> {
                if (slice.data.size.toLong() > maxBytes) {
                    SshResult.Failure.CommandRejected("Ukuran berkas melebihi batas pratinjau yang diizinkan.")
                } else {
                    destFile.writeBytes(slice.data)
                    SshResult.Success(slice.data.size.toLong())
                }
            }
        }
    }

    /**
     * Memastikan rantai direktori skrip berizin [dirPermissions] (tanpa symlink) ada di server lalu menulis
     * skrip/berkas kecil ke [remoteFilePath] berizin [filePermissions].
     */
    suspend fun writeScriptFileWithPermissions(
        remoteDirChain: List<String>,
        remoteFilePath: String,
        contentBytes: ByteArray,
        dirPermissions: Int = SftpTransferChannel.DEFAULT_DIR_PERMISSIONS,
        filePermissions: Int = SftpTransferChannel.DEFAULT_DIR_PERMISSIONS
    ): SshResult<Unit> {
        return SshResult.Failure.CommandRejected("Penulisan skrip SFTP tidak didukung oleh saluran ini.")
    }
}

/**
 * Kontrak pengelolaan siklus koneksi SSH tunggal (`SSHClient`) yang dipakai bersama oleh tmux & PTY.
 */
interface SshRepository {
    val connectionState: StateFlow<ConnectionState>

    suspend fun connect(profile: SshProfile): SshResult<Unit>

    suspend fun disconnect()

    suspend fun execCommand(command: String, timeoutSeconds: Long = 10L): SshResult<String>

    /**
     * Mengalokasikan PTY `xterm-256color` dan menjalankan `tmux attach-session -t 'NAME'`
     * secara aman setelah validasi nama sesi.
     */
    suspend fun openTmuxPtySession(
        sessionName: String,
        cols: Int,
        rows: Int,
        widthPx: Int,
        heightPx: Int
    ): SshResult<SshPtySession>

    /**
     * Membuka saluran SFTP baru di atas koneksi `SSHClient` aktif untuk transfer berkas terenkripsi.
     */
    suspend fun openSftpChannel(): SshResult<SftpTransferChannel> {
        return SshResult.Failure.CommandRejected("SFTP tidak didukung oleh implementasi SshRepository ini.")
    }

    /**
     * Membuka listener SSH local port forwarding (`direct-tcpip`) pada [serverSocket] loopback lokal
     * menuju `[remoteHost]:[remotePort]` di sisi server SSH.
     */
    suspend fun openLocalPortForward(
        serverSocket: ServerSocket,
        remoteHost: String,
        remotePort: Int
    ): SshResult<SshLocalPortForward> {
        return SshResult.Failure.CommandRejected(
            "Local port forwarding tidak didukung oleh implementasi SshRepository ini."
        )
    }

    /**
     * Membuka saluran SFTP terisolasi untuk penjelajahan Outbox (`readdir`/`lstat`) tanpa mengganggu
     * `SFTPClient` transfer aktif.
     */
    suspend fun openBrowseSftpChannel(): SshResult<SftpBrowseChannel> {
        return SshResult.Failure.CommandRejected(
            "Saluran penjelajahan SFTP tidak didukung oleh implementasi SshRepository ini."
        )
    }
}

/**
 * Kontrak pegangan listener SSH local port forwarding yang memblokir di `listenBlocking()`
 * sampai ditutup melalui [close] atau koneksi SSH terputus.
 */
interface SshLocalPortForward : Closeable {
    val localPort: Int
    val remoteHost: String
    val remotePort: Int
    val isActive: Boolean

    @Throws(IOException::class)
    fun listenBlocking()
}
