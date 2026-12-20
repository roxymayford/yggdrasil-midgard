package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.repository.SshRepository
import java.util.Locale

/**
 * Hasil permintaan `sha256sum` server dengan timeout berskala ukuran berkas (`30..300 dtk`).
 */
sealed interface ServerSha256Result {
    data class Computed(val sha256Hex: String) : ServerSha256Result
    data object TimedOut : ServerSha256Result
    data class Unavailable(val reason: String) : ServerSha256Result
    data class Rejected(val reason: String) : ServerSha256Result
    data class NetworkError(val reason: String) : ServerSha256Result
}

/**
 * Klien verifikasi `sha256sum` di sisi server memakai `nice -n 19`, `ionice -c 3` (bila ada),
 * `timeout` berskala ukuran berkas (`clamp(size / 20 MB/s, 30..300 s)`), dan guard symlink/`realpath`.
 */
class ServerExportHashClient(
    private val sshRepository: SshRepository
) {

    /**
     * Menghitung SHA-256 berkas [remotePath] di dalam [allowedRoot] pada server jarak jauh.
     */
    suspend fun computeRemoteSha256(
        allowedRoot: String,
        remotePath: String,
        fileSizeBytes: Long
    ): ServerSha256Result {
        val timeoutSec = DownloadQuotaPolicy.computeSha256TimeoutSeconds(fileSizeBytes)
        val cmd = try {
            buildSha256Command(
                allowedRoot = allowedRoot,
                remotePath = remotePath,
                timeoutSeconds = timeoutSec
            )
        } catch (e: IllegalArgumentException) {
            return ServerSha256Result.Rejected(e.message ?: "Path berkas export tidak valid.")
        }

        val execTimeout = timeoutSec + EXEC_OVERHEAD_SECONDS
        return when (val res = sshRepository.execCommand(cmd, timeoutSeconds = execTimeout)) {
            is SshResult.Success -> parseSha256Output(res.data)
            is SshResult.Failure.NetworkUnreachable -> ServerSha256Result.NetworkError(res.message)
            is SshResult.Failure.HostKeyUntrusted,
            is SshResult.Failure.HostKeyMismatch,
            is SshResult.Failure.AuthenticationFailed -> ServerSha256Result.Rejected(res.message)
            is SshResult.Failure.CommandRejected -> {
                val msg = res.message
                when {
                    msg.contains("ROX_ERR:CONTAINMENT") -> ServerSha256Result.Rejected(
                        "Path ditolak oleh pemeriksaan kontainment server."
                    )
                    msg.contains("ROX_ERR:SYMLINK") -> ServerSha256Result.Rejected(
                        "Target berkas merupakan symlink dan diblokir."
                    )
                    msg.contains("ROX_ERR:NO_FILE") -> ServerSha256Result.Rejected(
                        "Berkas sudah tidak ditemukan di server."
                    )
                    else -> ServerSha256Result.Unavailable(msg)
                }
            }
            is SshResult.Failure.UnknownError -> {
                SafeLogger.w(TAG, "Unexpected error checking server sha256sum: ${res.message}")
                ServerSha256Result.NetworkError(res.message)
            }
        }
    }

    companion object {
        private const val TAG = "ServerExportHash"
        private const val EXEC_OVERHEAD_SECONDS = 15L
        private val shaHexRegex = Regex("^[0-9a-f]{64}$")

        /**
         * Membangun perintah shell POSIX aman untuk menghitung `sha256sum` berkas di dalam [allowedRoot].
         */
        fun buildSha256Command(
            allowedRoot: String,
            remotePath: String,
            timeoutSeconds: Long
        ): String {
            val normRoot = OutboxPathValidator.validateNormalizedAbsolutePath(allowedRoot)
            val parentDir = remotePath.substringBeforeLast('/')
            val leafName = remotePath.substringAfterLast('/')
            OutboxPathValidator.validateServerLeafEntryPath(
                parentDir = parentDir,
                leafName = leafName,
                allowedRoot = normRoot
            )

            val safeTimeout = timeoutSeconds.coerceIn(
                DownloadQuotaPolicy.MIN_SHA256_TIMEOUT_SEC,
                DownloadQuotaPolicy.MAX_SHA256_TIMEOUT_SEC
            )
            val qRoot = ShellQuoteEscaper.escapeSingleQuotes(normRoot)
            val qParent = ShellQuoteEscaper.escapeSingleQuotes(parentDir)
            val qLeaf = ShellQuoteEscaper.escapeSingleQuotes(leafName)

            return buildString {
                append("set -e; ")
                append("ROOT_REAL=\$(realpath -m -- $qRoot); ")
                append("DIR_REAL=\$(realpath -- $qParent); ")
                append("case \"\$DIR_REAL/\" in \"\$ROOT_REAL/\"*) ;; *) echo 'ROX_ERR:CONTAINMENT'; exit 41;; esac; ")
                append("TARGET_PATH=\"\$DIR_REAL/\"$qLeaf; ")
                append("if [ -L \"\$TARGET_PATH\" ]; then echo 'ROX_ERR:SYMLINK'; exit 41; fi; ")
                append("if [ ! -f \"\$TARGET_PATH\" ]; then echo 'ROX_ERR:NO_FILE'; exit 42; fi; ")
                append("if ! command -v sha256sum >/dev/null 2>&1; then echo 'ROX_EXPORT_SHA256_STATUS=NO_TOOL'; exit 0; fi; ")
                append("NICE_PREFIX=''; if command -v nice >/dev/null 2>&1; then NICE_PREFIX='nice -n 19'; fi; ")
                append("IONICE_PREFIX=''; if command -v ionice >/dev/null 2>&1; then IONICE_PREFIX='ionice -c 3'; fi; ")
                append("set +e; ")
                append("OUT=\$(\$NICE_PREFIX \$IONICE_PREFIX timeout ${safeTimeout}s sha256sum -- \"\$TARGET_PATH\" 2>/dev/null); ")
                append("RC=\$?; ")
                append("set -e; ")
                append("if [ \"\$RC\" -eq 124 ] || [ \"\$RC\" -eq 137 ] || [ \"\$RC\" -eq 143 ]; then ")
                append("echo 'ROX_EXPORT_SHA256_STATUS=TIMEOUT'; exit 0; ")
                append("fi; ")
                append("if [ \"\$RC\" -ne 0 ]; then echo 'ROX_EXPORT_SHA256_STATUS=FAILED'; exit 0; fi; ")
                append("LINE=\$(printf '%s\\n' \"\$OUT\" | head -n 1); ")
                append("LINE=\${LINE#\\\\}; ")
                append("HASH=\$(printf '%s' \"\$LINE\" | awk '{print \$1}'); ")
                append("printf 'ROX_EXPORT_SHA256=%s\\n' \"\$HASH\"")
            }
        }

        /**
         * Mengurai keluaran stdout dari perintah [buildSha256Command].
         */
        fun parseSha256Output(rawStdout: String): ServerSha256Result {
            for (line in rawStdout.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.startsWith("ROX_EXPORT_SHA256_STATUS=")) {
                    return when (val status = trimmed.substringAfter("ROX_EXPORT_SHA256_STATUS=")) {
                        "TIMEOUT" -> ServerSha256Result.TimedOut
                        else -> ServerSha256Result.Unavailable("Status verifikasi server: $status")
                    }
                }
                if (trimmed.startsWith("ROX_EXPORT_SHA256=")) {
                    val candidate = trimmed
                        .substringAfter("ROX_EXPORT_SHA256=")
                        .trim()
                        .lowercase(Locale.ROOT)
                    if (shaHexRegex.matches(candidate)) {
                        return ServerSha256Result.Computed(candidate)
                    }
                }
            }
            return ServerSha256Result.Unavailable("Format keluaran sha256sum server tidak dikenali.")
        }
    }
}
