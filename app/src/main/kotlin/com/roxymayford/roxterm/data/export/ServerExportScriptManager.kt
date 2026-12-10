package com.roxymayford.roxterm.data.export

import android.content.Context
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.ServerExportScriptStatus
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.Base64

@Serializable
data class ServerArchiveEntryJson(
    val name: String = "",
    val sizeBytes: Long = 0L,
    val compressedBytes: Long = 0L,
    val isDir: Boolean = false,
    val isSymlink: Boolean = false,
    val isSuspicious: Boolean = false,
    val isEncrypted: Boolean = false
)

@Serializable
data class ServerExportScriptResponse(
    val status: String = "ERROR",
    val version: String = "",
    val sha256: String = "",
    val pillow: Boolean = false,
    val webp: Boolean = false,
    val thumbPath: String = "",
    val mime: String = "",
    val origWidth: Int? = null,
    val origHeight: Int? = null,
    val thumbWidth: Int? = null,
    val thumbHeight: Int? = null,
    val cached: Boolean = false,
    val deletedCount: Int = 0,
    val cacheBytes: Long = 0L,
    val freeBytes: Long? = null,
    val archiveFormat: String = "",
    val entries: List<ServerArchiveEntryJson> = emptyList(),
    val totalEntries: Int = 0,
    val totalCompressedBytes: Long = 0L,
    val totalUncompressedBytes: Long = 0L,
    val truncated: Boolean = false,
    val suspiciousCount: Int = 0,
    val hasEncryptedEntries: Boolean = false,
    val bombDetected: Boolean = false,
    val zipPath: String = "",
    val fileCount: Int = 0,
    val totalBytes: Long = 0L,
    val zipBytes: Long = 0L,
    val skippedSymlinks: Int = 0,
    val suggestedName: String = "",
    val deleted: Boolean = false,
    val message: String = ""
) {
    val parsedStatus: ServerExportScriptStatus
        get() = ServerExportScriptStatus.entries.firstOrNull { it.name == status }
            ?: ServerExportScriptStatus.ERROR
}

/**
 * Mengelola instalasi/pembaruan otomatis skrip `roxterm-export.py` di `~/.local/lib/roxterm/`
 * (`chmod 700`) lewat SFTP jika versi/hash berbeda, serta membungkus eksekusinya dalam
 * `systemd-run --user --scope -p MemoryMax=128M -p MemorySwapMax=0`, `timeout 15s`, `nice -n 19`, `ionice -c 3`.
 */
class ServerExportScriptManager(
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

    private val installMutex = Mutex()
    private val scriptPayload: ByteArray by lazy { scriptBytesProvider() }
    private val expectedSha256: String by lazy {
        MessageDigest.getInstance("SHA-256")
            .digest(scriptPayload)
            .joinToString("") { "%02x".format(it) }
    }

    @Volatile
    private var installedHomeRealPath: String? = null

    /**
     * Memastikan `~/.local/lib/roxterm/roxterm-export.py` terpasang dan hash SHA-256-nya
     * cocok dengan bundel APK terbaru, lalu mengembalikan path absolutnya.
     */
    suspend fun ensureInstalledScriptPath(): SshResult<String> = withContext(dispatchers.io) {
        installMutex.withLock {
            val checkCmd = "python3 \"\$HOME/$REL_SCRIPT_PATH\" version 2>/dev/null || true"
            val versionCheck = sshRepository.execCommand(checkCmd, timeoutSeconds = VERSION_TIMEOUT_SEC)
            if (versionCheck is SshResult.Success) {
                val parsed = parseJsonOutput(versionCheck.data)
                if (parsed?.parsedStatus == ServerExportScriptStatus.OK &&
                    parsed.version == SCRIPT_VERSION &&
                    parsed.sha256.equals(expectedSha256, ignoreCase = true)
                ) {
                    val cachedHome = installedHomeRealPath
                    if (cachedHome != null) {
                        return@withLock SshResult.Success("$cachedHome/$REL_SCRIPT_PATH")
                    }
                }
            } else if (versionCheck is SshResult.Failure.NetworkUnreachable ||
                versionCheck is SshResult.Failure.AuthenticationFailed ||
                versionCheck is SshResult.Failure.HostKeyUntrusted ||
                versionCheck is SshResult.Failure.HostKeyMismatch
            ) {
                return@withLock versionCheck
            }

            val browseChannel = when (val openRes = sshRepository.openBrowseSftpChannel()) {
                is SshResult.Success -> openRes.data
                is SshResult.Failure -> return@withLock openRes
            }
            browseChannel.use { channel ->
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
                val targetScriptPath = "$homeReal/$REL_SCRIPT_PATH"
                val writeRes = channel.writeScriptFileWithPermissions(
                    remoteDirChain = dirChain,
                    remoteFilePath = targetScriptPath,
                    contentBytes = scriptPayload,
                    dirPermissions = SftpTransferChannel.DEFAULT_DIR_PERMISSIONS,
                    filePermissions = SftpTransferChannel.DEFAULT_DIR_PERMISSIONS
                )
                when (writeRes) {
                    is SshResult.Success -> {
                        installedHomeRealPath = homeReal
                        SafeLogger.i(TAG, "Installed/updated roxterm-export.py v$SCRIPT_VERSION")
                        SshResult.Success(targetScriptPath)
                    }
                    is SshResult.Failure -> writeRes
                }
            }
        }
    }

    /**
     * Memanggil subperintah `thumb` pada server memakai `--target-b64` di dalam cgroup `128M`.
     */
    suspend fun requestThumbnail(
        allowedRootPath: String,
        remoteTargetPath: String
    ): SshResult<ServerExportScriptResponse> {
        return runTargetScriptSubcommand(
            subcommand = "thumb",
            allowedRootPath = allowedRootPath,
            remoteTargetPath = remoteTargetPath
        )
    }

    /**
     * Memanggil subperintah `archive-list` tanpa ekstraksi pada server memakai `--target-b64`
     * di dalam cgroup `128M`.
     */
    suspend fun requestArchiveList(
        allowedRootPath: String,
        remoteTargetPath: String
    ): SshResult<ServerExportScriptResponse> {
        return runTargetScriptSubcommand(
            subcommand = "archive-list",
            allowedRootPath = allowedRootPath,
            remoteTargetPath = remoteTargetPath
        )
    }

    /**
     * Mengemas folder menjadi `ZIP_STORED` sementara di server (`<= 200 MB` & `<= 1.000` file)
     * di dalam cgroup `128M`.
     */
    suspend fun requestFolderZip(
        allowedRootPath: String,
        remoteDirPath: String,
        includeHidden: Boolean = false
    ): SshResult<ServerExportScriptResponse> {
        val extraArgs = if (includeHidden) " --include-hidden" else ""
        return runTargetScriptSubcommand(
            subcommand = "zip",
            allowedRootPath = allowedRootPath,
            remoteTargetPath = remoteDirPath,
            extraSuffix = extraArgs
        )
    }

    /**
     * Menghapus file `.zip` sementara di `~/.cache/roxterm-export/zips/` segera sesudah diunduh/dibatalkan.
     */
    suspend fun cleanupTempZip(remoteZipPath: String): SshResult<ServerExportScriptResponse> {
        val scriptPath = when (val installRes = ensureInstalledScriptPath()) {
            is SshResult.Success -> installRes.data
            is SshResult.Failure -> return installRes
        }
        val normZip = runCatching {
            OutboxPathValidator.validateNormalizedAbsolutePath(remoteZipPath)
        }.getOrElse { err ->
            return SshResult.Failure.CommandRejected(err.message ?: "Path zip sementara tidak valid.")
        }
        val zipB64 = Base64.getEncoder().encodeToString(normZip.toByteArray(Charsets.UTF_8))
        val args = "cleanup-zip --zip-path-b64 ${ShellQuoteEscaper.escapeSingleQuotes(zipB64)}"
        return executeScriptCommand(scriptPath, args)
    }

    private suspend fun runTargetScriptSubcommand(
        subcommand: String,
        allowedRootPath: String,
        remoteTargetPath: String,
        extraSuffix: String = ""
    ): SshResult<ServerExportScriptResponse> {
        val scriptPath = when (val installRes = ensureInstalledScriptPath()) {
            is SshResult.Success -> installRes.data
            is SshResult.Failure -> return installRes
        }
        val normRoot = runCatching {
            OutboxPathValidator.validateNormalizedAbsolutePath(allowedRootPath)
        }.getOrElse { err ->
            return SshResult.Failure.CommandRejected(err.message ?: "Path akar tidak valid.")
        }
        val targetB64 = Base64.getEncoder().encodeToString(remoteTargetPath.toByteArray(Charsets.UTF_8))
        val args = "$subcommand --root ${ShellQuoteEscaper.escapeSingleQuotes(normRoot)} " +
            "--target-b64 ${ShellQuoteEscaper.escapeSingleQuotes(targetB64)}$extraSuffix"

        return executeScriptCommand(scriptPath, args)
    }

    /**
     * Memanggil `prune` oportunistis untuk membersihkan cache kedaluwarsa server.
     */
    suspend fun runPrune(): SshResult<ServerExportScriptResponse> {
        val scriptPath = when (val installRes = ensureInstalledScriptPath()) {
            is SshResult.Success -> installRes.data
            is SshResult.Failure -> return installRes
        }
        return executeScriptCommand(scriptPath, "prune")
    }

    /**
     * Membangun perintah POSIX terbatas sesuai `GEMINI.md` Bagian 7.4:
     * `systemd-run --user --scope -p MemoryMax=128M -p MemorySwapMax=0`, `timeout 15s`, `nice -n 19`, `ionice -c 3`.
     */
    fun buildConstrainedScriptCommand(scriptPath: String, subcommandArgs: String): String {
        val qScript = ShellQuoteEscaper.escapeSingleQuotes(scriptPath)
        return buildString {
            append("IONICE_CMD=''; if command -v ionice >/dev/null 2>&1; then IONICE_CMD='ionice -c 3'; fi; ")
            append("NICE_CMD=''; if command -v nice >/dev/null 2>&1; then NICE_CMD='nice -n 19'; fi; ")
            append("if command -v systemd-run >/dev/null 2>&1 && ")
            append("systemd-run --user --scope -p MemoryMax=128M -p MemorySwapMax=0 --quiet true 2>/dev/null; then ")
            append("systemd-run --user --scope -p MemoryMax=128M -p MemorySwapMax=0 --quiet ")
            append("\$NICE_CMD \$IONICE_CMD timeout 15s python3 $qScript $subcommandArgs; ")
            append("else ")
            append("\$NICE_CMD \$IONICE_CMD timeout 15s python3 $qScript $subcommandArgs; ")
            append("fi")
        }
    }

    private suspend fun executeScriptCommand(
        scriptPath: String,
        subcommandArgs: String
    ): SshResult<ServerExportScriptResponse> {
        val cmd = buildConstrainedScriptCommand(scriptPath, subcommandArgs)
        return when (val execRes = sshRepository.execCommand(cmd, timeoutSeconds = EXEC_TIMEOUT_SEC)) {
            is SshResult.Success -> {
                val parsed = parseJsonOutput(execRes.data)
                    ?: return SshResult.Failure.CommandRejected("Respons JSON skrip pratinjau tidak valid.")
                SshResult.Success(parsed)
            }
            is SshResult.Failure -> execRes
        }
    }

    companion object {
        private const val TAG = "ServerExportScriptMgr"
        const val SCRIPT_VERSION = "1.2.0"
        const val ASSET_SCRIPT_PATH = "server/roxterm-export.py"
        const val REL_SCRIPT_PATH = ".local/lib/roxterm/roxterm-export.py"
        private const val VERSION_TIMEOUT_SEC = 10L
        private const val EXEC_TIMEOUT_SEC = 22L

        private val jsonCodec = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        fun parseJsonOutput(stdout: String): ServerExportScriptResponse? {
            val jsonLine = stdout.lineSequence()
                .map { it.trim() }
                .lastOrNull { it.startsWith("{") && it.endsWith("}") }
                ?: return null
            return runCatching {
                jsonCodec.decodeFromString<ServerExportScriptResponse>(jsonLine)
            }.getOrNull()
        }
    }
}
