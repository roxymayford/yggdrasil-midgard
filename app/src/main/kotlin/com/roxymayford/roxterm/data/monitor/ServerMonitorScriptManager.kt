package com.roxymayford.roxterm.data.monitor

import android.content.Context
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.AggressiveIpEntry
import com.roxymayford.roxterm.domain.model.ExternalLoginEntry
import com.roxymayford.roxterm.domain.model.ServerMonitorInstallState
import com.roxymayford.roxterm.domain.model.ServerMonitorSnapshot
import com.roxymayford.roxterm.domain.model.ServerMonitorVersionInfo
import com.roxymayford.roxterm.domain.model.ServerResourceMetrics
import com.roxymayford.roxterm.domain.model.ServerSecuritySummary24h
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/**
 * DTO JSON keluaran skrip `roxterm-monitor.py` untuk subperintah `version` dan `snapshot`.
 */
@Serializable
data class ServerMonitorScriptResponse(
    val status: String = "ERROR",
    val version: String = "",
    val sha256: String = "",
    val hostname: String = "",
    val serverIp: String = "",
    val reportDate: String = "",
    val reportTime: String = "",
    val uptimeSec: Long = 0L,
    val cpuCores: Int = 1,
    val cpuPercent: Float = 0f,
    val load1: Float = 0f,
    val load5: Float = 0f,
    val load15: Float = 0f,
    val memUsedMb: Long = 0L,
    val memTotalMb: Long = 0L,
    val swapUsedMb: Long = 0L,
    val swapTotalMb: Long = 0L,
    val diskUsedGb: Float = 0f,
    val diskTotalGb: Float = 0f,
    val tmuxSessionCount: Int = 0,
    val sshClientCount: Int = 0,
    val fail2banStatus: String = "unknown",
    val failedLoginAttempts24h: Int = 0,
    val bannedLast24h: Int = 0,
    val currentlyBanned: Int = 0,
    val totalBanned: Int = 0,
    val topAggressiveIps: List<AggressiveIpEntry> = emptyList(),
    val successfulExternalLogins: List<ExternalLoginEntry> = emptyList(),
    val permissionNote: String = "",
    val message: String = ""
)

/**
 * Mengelola siklus skrip pemantau on-demand `roxterm-monitor.py` di `~/.local/lib/roxterm/`
 * (`chmod 700`) secara eksplisit atas permintaan pengguna: cek status tanpa auto-install,
 * pasang/perbarui lewat SFTP, hapus dari server, dan ambil snapshot di dalam cgroup `64M`.
 */
class ServerMonitorScriptManager(
    private val sshRepository: SshRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val scriptBytesProvider: () -> ByteArray
) {

    constructor(
        context: Context,
        sshRepository: SshRepository,
        dispatchers: AppDispatchers = DefaultAppDispatchers
    ) : this(
        sshRepository = sshRepository,
        dispatchers = dispatchers,
        scriptBytesProvider = {
            context.applicationContext.assets.open(ASSET_SCRIPT_PATH).use { it.readBytes() }
        }
    )

    private val scriptMutex = Mutex()
    private val scriptPayload: ByteArray by lazy { scriptBytesProvider() }
    private val expectedSha256: String by lazy {
        MessageDigest.getInstance("SHA-256")
            .digest(scriptPayload)
            .joinToString("") { "%02x".format(it) }
    }

    /**
     * Memeriksa apakah `roxterm-monitor.py` sudah terpasang di server dan cocok versi serta SHA-256-nya.
     * Tidak pernah memasang atau menulis apa pun ke server secara otomatis.
     */
    suspend fun checkStatus(): SshResult<ServerMonitorVersionInfo> = withContext(dispatchers.io) {
        scriptMutex.withLock {
            val checkCmd = buildVersionCheckCommand()
            when (val execRes = sshRepository.execCommand(checkCmd, timeoutSeconds = VERSION_TIMEOUT_SEC)) {
                is SshResult.Failure -> execRes
                is SshResult.Success -> {
                    val stdout = execRes.data
                    when {
                        stdout.contains(MARKER_NOT_INSTALLED) -> {
                            SshResult.Success(
                                ServerMonitorVersionInfo(
                                    state = ServerMonitorInstallState.NOT_INSTALLED,
                                    expectedVersion = SCRIPT_VERSION,
                                    expectedSha256 = expectedSha256
                                )
                            )
                        }
                        stdout.contains(MARKER_NO_PYTHON3) -> {
                            SshResult.Failure.CommandRejected(
                                "Python 3 tidak ditemukan di server sehingga pemantauan tidak dapat dijalankan."
                            )
                        }
                        else -> {
                            val parsed = parseJsonOutput(stdout)
                            if (parsed != null && parsed.status.equals(STATUS_OK, ignoreCase = true)) {
                                val matches = parsed.version == SCRIPT_VERSION &&
                                    parsed.sha256.equals(expectedSha256, ignoreCase = true)
                                SshResult.Success(
                                    ServerMonitorVersionInfo(
                                        state = if (matches) {
                                            ServerMonitorInstallState.INSTALLED
                                        } else {
                                            ServerMonitorInstallState.OUTDATED
                                        },
                                        installedVersion = parsed.version,
                                        installedSha256 = parsed.sha256,
                                        expectedVersion = SCRIPT_VERSION,
                                        expectedSha256 = expectedSha256
                                    )
                                )
                            } else {
                                SshResult.Success(
                                    ServerMonitorVersionInfo(
                                        state = ServerMonitorInstallState.OUTDATED,
                                        installedVersion = parsed?.version.orEmpty(),
                                        installedSha256 = parsed?.sha256.orEmpty(),
                                        expectedVersion = SCRIPT_VERSION,
                                        expectedSha256 = expectedSha256
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Mengunggah atau memperbarui `roxterm-monitor.py` ke `~/.local/lib/roxterm/` (`chmod 700`)
     * melalui saluran SFTP lalu memverifikasi keluaran `version` dan hash SHA-256-nya.
     * Mengembalikan versi skrip terverifikasi saat berhasil.
     */
    suspend fun installOrUpdateScript(): SshResult<String> = withContext(dispatchers.io) {
        scriptMutex.withLock {
            val browseChannel = when (val openRes = sshRepository.openBrowseSftpChannel()) {
                is SshResult.Success -> openRes.data
                is SshResult.Failure -> return@withLock openRes
            }

            val targetScriptPath = browseChannel.use { channel ->
                val rawHomeRes = channel.canonicalize(".")
                val homeReal = when (rawHomeRes) {
                    is SshResult.Success -> runCatching {
                        OutboxPathValidator.validateNormalizedAbsolutePath(rawHomeRes.data)
                    }.getOrElse { err ->
                        return@withLock SshResult.Failure.CommandRejected(
                            err.message ?: "Path HOME server tidak valid."
                        )
                    }
                    is SshResult.Failure -> return@withLock rawHomeRes
                }

                val dirChain = listOf(
                    "$homeReal/.local",
                    "$homeReal/.local/lib",
                    "$homeReal/.local/lib/roxterm"
                )
                val targetPath = "$homeReal/$REL_SCRIPT_PATH"
                val writeRes = channel.writeScriptFileWithPermissions(
                    remoteDirChain = dirChain,
                    remoteFilePath = targetPath,
                    contentBytes = scriptPayload,
                    dirPermissions = SftpTransferChannel.DEFAULT_DIR_PERMISSIONS,
                    filePermissions = SftpTransferChannel.DEFAULT_DIR_PERMISSIONS
                )
                if (writeRes is SshResult.Failure) {
                    return@withLock writeRes
                }
                targetPath
            }

            val verifyCmd = "python3 ${ShellQuoteEscaper.escapeSingleQuotes(targetScriptPath)} version"
            when (val verifyRes = sshRepository.execCommand(verifyCmd, timeoutSeconds = VERSION_TIMEOUT_SEC)) {
                is SshResult.Failure -> verifyRes
                is SshResult.Success -> {
                    val parsed = parseJsonOutput(verifyRes.data)
                    if (parsed == null || !parsed.status.equals(STATUS_OK, ignoreCase = true)) {
                        SafeLogger.w(TAG, "Verifikasi version skrip monitor gagal setelah unggah SFTP")
                        SshResult.Failure.CommandRejected(
                            parsed?.message?.ifBlank { null }
                                ?: "Verifikasi skrip monitor setelah pemasangan gagal."
                        )
                    } else if (parsed.version != SCRIPT_VERSION ||
                        !parsed.sha256.equals(expectedSha256, ignoreCase = true)
                    ) {
                        SafeLogger.w(TAG, "Mismatch versi/SHA-256 skrip monitor setelah unggah SFTP")
                        SshResult.Failure.CommandRejected(
                            "Versi atau hash SHA-256 skrip monitor di server tidak sesuai."
                        )
                    } else {
                        SafeLogger.i(TAG, "Installed/updated roxterm-monitor.py v$SCRIPT_VERSION")
                        SshResult.Success(parsed.version)
                    }
                }
            }
        }
    }

    /**
     * Menghapus `roxterm-monitor.py` dari `~/.local/lib/roxterm/` pada server.
     */
    suspend fun uninstallScript(): SshResult<Unit> = withContext(dispatchers.io) {
        scriptMutex.withLock {
            val cmd = "rm -f -- \"\$HOME/$REL_SCRIPT_PATH\""
            when (val execRes = sshRepository.execCommand(cmd, timeoutSeconds = UNINSTALL_TIMEOUT_SEC)) {
                is SshResult.Success -> {
                    SafeLogger.i(TAG, "Uninstalled roxterm-monitor.py from server")
                    SshResult.Success(Unit)
                }
                is SshResult.Failure -> execRes
            }
        }
    }

    /**
     * Menjalankan `roxterm-monitor.py snapshot` secara on-demand di server dengan pembatasan sumber daya
     * (`timeout 12s`, `nice -n 19`, `ionice -c 3`, serta `systemd-run --user --scope -p MemoryMax=64M` bila tersedia).
     */
    suspend fun fetchSnapshot(): SshResult<ServerMonitorSnapshot> = withContext(dispatchers.io) {
        scriptMutex.withLock {
            val cmd = buildConstrainedSnapshotCommand()
            when (val execRes = sshRepository.execCommand(cmd, timeoutSeconds = EXEC_TIMEOUT_SEC)) {
                is SshResult.Failure -> execRes
                is SshResult.Success -> {
                    val stdout = execRes.data
                    if (stdout.contains(MARKER_NOT_INSTALLED)) {
                        return@withLock SshResult.Failure.CommandRejected(
                            "Skrip pemantau belum terpasang di server."
                        )
                    }
                    val parsed = parseJsonOutput(stdout)
                        ?: return@withLock SshResult.Failure.CommandRejected(
                            "Respons JSON snapshot monitor server tidak valid."
                        )
                    if (!parsed.status.equals(STATUS_OK, ignoreCase = true)) {
                        return@withLock SshResult.Failure.CommandRejected(
                            parsed.message.ifBlank {
                                "Eksekusi snapshot monitor server gagal (${parsed.status})."
                            }
                        )
                    }
                    SshResult.Success(parsed.toSnapshot())
                }
            }
        }
    }

    /**
     * Membangun perintah pemeriksaan status versi yang hanya membaca bila skrip tersedia di server.
     */
    fun buildVersionCheckCommand(scriptRelPath: String = REL_SCRIPT_PATH): String {
        val scriptExpr = "\"\$HOME/$scriptRelPath\""
        return buildString {
            append("if [ ! -f $scriptExpr ]; then echo '$MARKER_NOT_INSTALLED'; ")
            append("elif ! command -v python3 >/dev/null 2>&1; then echo '$MARKER_NO_PYTHON3'; ")
            append("else python3 $scriptExpr version 2>/dev/null || echo '$MARKER_BROKEN'; fi")
        }
    }

    /**
     * Membangun perintah eksekusi `snapshot` terbatas (`MemoryMax=64M`, `timeout 12s`, `nice -n 19`, `ionice -c 3`)
     * dengan fallback bersih bila `systemd-run --user` tidak tersedia.
     */
    fun buildConstrainedSnapshotCommand(scriptRelPath: String = REL_SCRIPT_PATH): String {
        val scriptExpr = "\"\$HOME/$scriptRelPath\""
        return buildString {
            append("if [ ! -f $scriptExpr ]; then echo '$MARKER_NOT_INSTALLED'; exit 0; fi; ")
            append("IONICE_CMD=''; if command -v ionice >/dev/null 2>&1; then IONICE_CMD='ionice -c 3'; fi; ")
            append("NICE_CMD=''; if command -v nice >/dev/null 2>&1; then NICE_CMD='nice -n 19'; fi; ")
            append("if command -v systemd-run >/dev/null 2>&1 && ")
            append("systemd-run --user --scope -p MemoryMax=64M -p MemorySwapMax=0 --quiet true 2>/dev/null; then ")
            append("systemd-run --user --scope -p MemoryMax=64M -p MemorySwapMax=0 --quiet ")
            append("\$NICE_CMD \$IONICE_CMD timeout 12s python3 $scriptExpr snapshot; ")
            append("else ")
            append("\$NICE_CMD \$IONICE_CMD timeout 12s python3 $scriptExpr snapshot; ")
            append("fi")
        }
    }

    private fun ServerMonitorScriptResponse.toSnapshot(): ServerMonitorSnapshot = ServerMonitorSnapshot(
        version = version,
        security = ServerSecuritySummary24h(
            hostname = hostname,
            serverIp = serverIp,
            reportDate = reportDate,
            reportTime = reportTime,
            fail2banStatus = fail2banStatus,
            failedLoginAttempts24h = failedLoginAttempts24h,
            bannedLast24h = bannedLast24h,
            currentlyBanned = currentlyBanned,
            totalBanned = totalBanned,
            topAggressiveIps = topAggressiveIps,
            successfulExternalLogins = successfulExternalLogins,
            permissionNote = permissionNote
        ),
        resources = ServerResourceMetrics(
            uptimeSec = uptimeSec,
            cpuCores = cpuCores.coerceAtLeast(1),
            cpuPercent = cpuPercent,
            load1 = load1,
            load5 = load5,
            load15 = load15,
            memUsedMb = memUsedMb,
            memTotalMb = memTotalMb,
            swapUsedMb = swapUsedMb,
            swapTotalMb = swapTotalMb,
            diskUsedGb = diskUsedGb,
            diskTotalGb = diskTotalGb,
            tmuxSessionCount = tmuxSessionCount,
            sshClientCount = sshClientCount
        )
    )

    companion object {
        private const val TAG = "ServerMonitorScriptMgr"
        const val ASSET_SCRIPT_PATH = "server/roxterm-monitor.py"
        const val REL_SCRIPT_PATH = ".local/lib/roxterm/roxterm-monitor.py"
        const val SCRIPT_VERSION = "1.0.0"

        private const val STATUS_OK = "OK"
        private const val MARKER_NOT_INSTALLED = "__ROXTERM_MONITOR_NOT_INSTALLED__"
        private const val MARKER_NO_PYTHON3 = "__ROXTERM_MONITOR_NO_PYTHON3__"
        private const val MARKER_BROKEN = "__ROXTERM_MONITOR_BROKEN__"
        private const val VERSION_TIMEOUT_SEC = 10L
        private const val UNINSTALL_TIMEOUT_SEC = 10L
        private const val EXEC_TIMEOUT_SEC = 16L

        private val jsonCodec = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        fun parseJsonOutput(stdout: String): ServerMonitorScriptResponse? {
            val jsonLine = stdout.lineSequence()
                .map { it.trim() }
                .lastOrNull { it.startsWith("{") && it.endsWith("}") }
                ?: return null
            return runCatching {
                jsonCodec.decodeFromString<ServerMonitorScriptResponse>(jsonLine)
            }.getOrNull()
        }
    }
}
