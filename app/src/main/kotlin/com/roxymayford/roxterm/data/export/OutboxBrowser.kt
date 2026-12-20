package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.OutboxEntry
import com.roxymayford.roxterm.domain.model.OutboxListingPage
import com.roxymayford.roxterm.domain.model.OutboxPolicy
import com.roxymayford.roxterm.domain.model.OutboxRootKind
import com.roxymayford.roxterm.domain.model.OutboxSortOrder
import com.roxymayford.roxterm.domain.model.OutboxTypeFilter
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.SftpBrowseChannel
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.withContext

/**
 * Permintaan terstruktur untuk mengambil satu halaman isi direktori Outbox/Allowlist.
 */
data class OutboxBrowseRequest(
    val rootKind: OutboxRootKind,
    val agentSession: String? = null,
    val allowlistRootPath: String? = null,
    val currentPath: String? = null,
    val knownAgents: List<String> = emptyList(),
    val showHiddenFiles: Boolean = false,
    val typeFilter: OutboxTypeFilter = OutboxTypeFilter.ALL,
    val sortOrder: OutboxSortOrder = OutboxSortOrder.NEWEST,
    val searchQuery: String = "",
    val pageIndex: Int = 0,
    val pageSize: Int = OutboxPolicy.PAGE_SIZE
)

/**
 * Penjelajah isi Outbox (`~/roxterm-outbox/<agent>/`) dan folder allowlist read-only di atas saluran
 * SFTP terisolasi (`ls` + `lstat`). Memvalidasi containment path, menolak seluruh symlink tanpa
 * diikuti, menyaring dotfile/berkas sensitif, serta memecah hasil per halaman maks `500` entri.
 */
class OutboxBrowser(
    private val sshRepository: SshRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1_000L }
) {

    /**
     * Mengembalikan path absolut kanonik direktori `$HOME` pengguna di server via SFTP `canonicalize(".")`.
     */
    suspend fun resolveHomeRealPath(): SshResult<String> = withContext(dispatchers.io) {
        when (val channelRes = sshRepository.openBrowseSftpChannel()) {
            is SshResult.Failure -> channelRes
            is SshResult.Success -> channelRes.data.use { channel ->
                resolveAndValidateHome(channel)
            }
        }
    }

    /**
     * Memeriksa `lstat` `mtime` direktori saat ini secara ringan; hanya mengembalikan `true`
     * jika waktu modifikasi berubah dari [previousMtimeStamp] sehingga polling 30 dtk tidak memicu
     * `readdir` penuh saat tidak ada perubahan.
     */
    suspend fun checkDirectoryChanged(
        request: OutboxBrowseRequest,
        previousMtimeStamp: Long
    ): SshResult<Boolean> = withContext(dispatchers.io) {
        when (val channelRes = sshRepository.openBrowseSftpChannel()) {
            is SshResult.Failure -> channelRes
            is SshResult.Success -> channelRes.data.use { channel ->
                val resolvedTarget = when (val targetRes = resolveTargetContext(channel, request, createIfMissing = false)) {
                    is SshResult.Failure -> return@use targetRes
                    is SshResult.Success -> targetRes.data
                }
                when (val stampRes = computeEffectiveMtimeStamp(channel, resolvedTarget)) {
                    is SshResult.Failure -> stampRes
                    is SshResult.Success -> SshResult.Success(stampRes.data != previousMtimeStamp)
                }
            }
        }
    }

    /**
     * Mengambil satu halaman daftar entri (`<= 500` item) secara aman untuk [request].
     */
    suspend fun listDirectoryPage(request: OutboxBrowseRequest): SshResult<OutboxListingPage> =
        withContext(dispatchers.io) {
            val channelRes = sshRepository.openBrowseSftpChannel()
            if (channelRes is SshResult.Failure) {
                return@withContext channelRes
            }

            val channel = (channelRes as SshResult.Success).data
            channel.use { browseChannel ->
                val resolvedTarget = when (
                    val targetRes = resolveTargetContext(browseChannel, request, createIfMissing = true)
                ) {
                    is SshResult.Failure -> return@use targetRes
                    is SshResult.Success -> targetRes.data
                }

                val currentStamp = when (
                    val stampRes = computeEffectiveMtimeStamp(browseChannel, resolvedTarget)
                ) {
                    is SshResult.Failure -> return@use stampRes
                    is SshResult.Success -> stampRes.data
                }

                val collected = when (
                    val rawRes = collectRawEntries(
                        channel = browseChannel,
                        context = resolvedTarget,
                        knownAgents = request.knownAgents
                    )
                ) {
                    is SshResult.Failure -> return@use rawRes
                    is SshResult.Success -> rawRes.data
                }

                withContext(dispatchers.default) {
                    val nowSec = clockSec()
                    val page = buildFilteredPagedListing(
                        context = resolvedTarget,
                        rawItems = collected.entries,
                        blockedSymlinkCount = collected.blockedSymlinkCount,
                        currentMtimeStamp = currentStamp,
                        request = request,
                        nowEpochSec = nowSec
                    )
                    SshResult.Success(page)
                }
            }
        }

    private suspend fun resolveAndValidateHome(channel: SftpBrowseChannel): SshResult<String> =
        SftpDirectorySupport.resolveAndValidateHome(channel)

    private suspend fun resolveTargetContext(
        channel: SftpBrowseChannel,
        request: OutboxBrowseRequest,
        createIfMissing: Boolean
    ): SshResult<ResolvedBrowseTarget> {
        val homeReal = when (val homeRes = resolveAndValidateHome(channel)) {
            is SshResult.Failure -> return homeRes
            is SshResult.Success -> homeRes.data
        }

        val outboxBase = "$homeReal/${OutboxPolicy.OUTBOX_DIR_NAME}"
        val rootPath: String
        val isReadOnly: Boolean
        val rootAgentSession: String?

        when (request.rootKind) {
            OutboxRootKind.AGENT_OUTBOX -> {
                val rawAgent = request.agentSession?.trim().orEmpty()
                val validAgent = try {
                    ShellQuoteEscaper.validateSafeInboxAgentName(rawAgent)
                } catch (e: IllegalArgumentException) {
                    return SshResult.Failure.CommandRejected(e.message ?: "Nama sesi agent outbox tidak valid.")
                }
                if (createIfMissing) {
                    when (val baseErr = ensureDirectoryNoSymlink(channel, outboxBase, create = true)) {
                        is SshResult.Failure -> return baseErr
                        is SshResult.Success -> Unit
                    }
                    rootPath = "$outboxBase/$validAgent"
                    when (val agentErr = ensureDirectoryNoSymlink(channel, rootPath, create = true)) {
                        is SshResult.Failure -> return agentErr
                        is SshResult.Success -> Unit
                    }
                } else {
                    rootPath = "$outboxBase/$validAgent"
                }
                rootAgentSession = validAgent
                isReadOnly = false
            }

            OutboxRootKind.ALL_OUTBOX -> {
                if (createIfMissing) {
                    when (val baseErr = ensureDirectoryNoSymlink(channel, outboxBase, create = true)) {
                        is SshResult.Failure -> return baseErr
                        is SshResult.Success -> Unit
                    }
                }
                rootPath = outboxBase
                rootAgentSession = null
                isReadOnly = false
            }

            OutboxRootKind.ALLOWLIST_PROJECT -> {
                val allowInput = request.allowlistRootPath.orEmpty()
                rootPath = try {
                    OutboxPathValidator.normalizeAllowlistProjectRoot(allowInput, homeReal)
                } catch (e: IllegalArgumentException) {
                    return SshResult.Failure.CommandRejected(e.message ?: "Path allowlist tidak valid.")
                }
                when (val allowErr = verifyContainmentNoSymlinks(channel, homeReal, rootPath)) {
                    is SshResult.Failure -> return allowErr
                    is SshResult.Success -> Unit
                }
                rootAgentSession = null
                isReadOnly = true
            }
        }

        val targetPath = if (request.currentPath.isNullOrBlank()) {
            rootPath
        } else {
            try {
                OutboxPathValidator.validateTargetWithinRoot(request.currentPath, rootPath)
            } catch (e: IllegalArgumentException) {
                return SshResult.Failure.CommandRejected(e.message ?: "Path berada di luar akar yang diizinkan.")
            }
        }

        val targetCheck = verifyContainmentNoSymlinks(
            channel = channel,
            allowedRoot = rootPath,
            targetPath = targetPath
        )
        if (targetCheck is SshResult.Failure) {
            return targetCheck
        }

        val effectiveAgent = rootAgentSession ?: if (request.rootKind == OutboxRootKind.ALL_OUTBOX &&
            targetPath.startsWith("$rootPath/")
        ) {
            targetPath.removePrefix("$rootPath/").substringBefore('/').takeIf { it.isNotBlank() }
        } else {
            null
        }

        return SshResult.Success(
            ResolvedBrowseTarget(
                rootKind = request.rootKind,
                rootPath = rootPath,
                currentPath = targetPath,
                agentSession = effectiveAgent,
                isReadOnly = isReadOnly
            )
        )
    }

    private suspend fun ensureDirectoryNoSymlink(
        channel: SftpBrowseChannel,
        dirPath: String,
        create: Boolean
    ): SshResult<Unit> {
        val stat = when (val res = channel.lstatOrNull(dirPath)) {
            is SshResult.Failure -> return res
            is SshResult.Success -> res.data
        }
        if (stat == null) {
            if (!create) {
                return SshResult.Failure.CommandRejected("Direktori '$dirPath' tidak ditemukan.")
            }
            val mkRes = channel.mkdirWithPermissions(dirPath, SftpTransferChannel.DEFAULT_DIR_PERMISSIONS)
            if (mkRes is SshResult.Failure) return mkRes
        } else {
            if (stat.type == RemoteFileType.SYMLINK) {
                SafeLogger.w(TAG, "Blocked symlink directory in containment path")
                return SshResult.Failure.CommandRejected("Akses ditolak: direktori outbox berupa symlink.")
            }
            if (stat.type != RemoteFileType.DIRECTORY) {
                return SshResult.Failure.CommandRejected("Akses ditolak: target bukan direktori.")
            }
        }

        val canonical = when (val canRes = channel.canonicalize(dirPath)) {
            is SshResult.Failure -> return canRes
            is SshResult.Success -> canRes.data
        }
        val normDir = OutboxPathValidator.validateNormalizedAbsolutePath(dirPath)
        val normCan = OutboxPathValidator.validateNormalizedAbsolutePath(canonical)
        if (normCan != normDir) {
            SafeLogger.w(TAG, "Canonical path mismatch detected; rejecting directory")
            return SshResult.Failure.CommandRejected("Akses ditolak: path kanonik tidak cocok (indikasi symlink).")
        }
        return SshResult.Success(Unit)
    }

    private suspend fun verifyContainmentNoSymlinks(
        channel: SftpBrowseChannel,
        allowedRoot: String,
        targetPath: String
    ): SshResult<Unit> = SftpDirectorySupport.verifyContainmentNoSymlinks(channel, allowedRoot, targetPath)

    private suspend fun computeEffectiveMtimeStamp(
        channel: SftpBrowseChannel,
        target: ResolvedBrowseTarget
    ): SshResult<Long> {
        val rootStat = when (val res = channel.lstatOrNull(target.currentPath)) {
            is SshResult.Failure -> return res
            is SshResult.Success -> res.data
                ?: return SshResult.Failure.CommandRejected("Direktori tidak ditemukan di server.")
        }
        if (rootStat.type == RemoteFileType.SYMLINK) {
            return SshResult.Failure.CommandRejected("Symlink ditolak oleh aturan keamanan Outbox.")
        }

        if (target.rootKind != OutboxRootKind.ALL_OUTBOX || target.currentPath != target.rootPath) {
            return SshResult.Success(rootStat.modifiedAtEpochSec)
        }

        // Untuk tab "Semua", gabungkan mtime tiap folder agent non-symlink agar file baru di dalamnya terdeteksi.
        val topDirs = when (val listRes = channel.listDirectory(target.rootPath)) {
            is SshResult.Failure -> return listRes
            is SshResult.Success -> listRes.data
        }
        var combined = rootStat.modifiedAtEpochSec
        for (item in topDirs) {
            if (item.type == RemoteFileType.DIRECTORY && !item.name.startsWith(".")) {
                combined = combined * 31L + item.modifiedAtEpochSec + item.name.hashCode()
            }
        }
        return SshResult.Success(combined)
    }

    private suspend fun collectRawEntries(
        channel: SftpBrowseChannel,
        context: ResolvedBrowseTarget,
        knownAgents: List<String>
    ): SshResult<RawCollectionResult> {
        val outEntries = mutableListOf<SftpDirectorySupport.RawBrowseItem>()
        var blockedSymlinks = 0

        if (context.rootKind == OutboxRootKind.ALL_OUTBOX && context.currentPath == context.rootPath) {
            val rootChildren = when (val lsRes = channel.listDirectory(context.rootPath)) {
                is SshResult.Failure -> return lsRes
                is SshResult.Success -> lsRes.data
            }

            val candidateAgents = linkedMapOf<String, String>()
            for (child in rootChildren) {
                if (child.type == RemoteFileType.SYMLINK) {
                    blockedSymlinks += 1
                    continue
                }
                if (child.type == RemoteFileType.DIRECTORY && !child.name.startsWith(".")) {
                    val agentValid = runCatching {
                        ShellQuoteEscaper.validateSafeInboxAgentName(child.name)
                    }.getOrNull()
                    if (agentValid != null) {
                        candidateAgents[agentValid] = "${context.rootPath}/$agentValid"
                    }
                }
            }
            // Pastikan sesi yang baru dikenal pun tetap aman bila belum punya folder fisik.
            for (known in knownAgents) {
                val clean = known.trim()
                if (clean.isNotEmpty() && !candidateAgents.containsKey(clean)) {
                    val agentValid = runCatching {
                        ShellQuoteEscaper.validateSafeInboxAgentName(clean)
                    }.getOrNull()
                    if (agentValid != null) {
                        val candidatePath = "${context.rootPath}/$agentValid"
                        val stat = (channel.lstatOrNull(candidatePath) as? SshResult.Success)?.data
                        if (stat?.type == RemoteFileType.DIRECTORY) {
                            candidateAgents[agentValid] = candidatePath
                        }
                    }
                }
            }

            for ((agentName, agentDir) in candidateAgents) {
                val verifyRes = verifyContainmentNoSymlinks(channel, context.rootPath, agentDir)
                if (verifyRes is SshResult.Failure) {
                    blockedSymlinks += 1
                    continue
                }
                val children = when (val lsAgent = channel.listDirectory(agentDir)) {
                    is SshResult.Failure -> continue
                    is SshResult.Success -> lsAgent.data
                }
                for (item in children) {
                    if (item.type == RemoteFileType.SYMLINK) {
                        blockedSymlinks += 1
                        continue
                    }
                    outEntries.add(
                        SftpDirectorySupport.RawBrowseItem(
                            dirEntry = item,
                            parentDir = agentDir,
                            agentSession = agentName
                        )
                    )
                }
            }
            return SshResult.Success(RawCollectionResult(outEntries, blockedSymlinks))
        }

        val listing = when (val lsRes = channel.listDirectory(context.currentPath)) {
            is SshResult.Failure -> return lsRes
            is SshResult.Success -> lsRes.data
        }
        for (item in listing) {
            if (item.type == RemoteFileType.SYMLINK) {
                blockedSymlinks += 1
                continue
            }
            outEntries.add(
                SftpDirectorySupport.RawBrowseItem(
                    dirEntry = item,
                    parentDir = context.currentPath,
                    agentSession = context.agentSession
                )
            )
        }
        return SshResult.Success(RawCollectionResult(outEntries, blockedSymlinks))
    }

    private fun buildFilteredPagedListing(
        context: ResolvedBrowseTarget,
        rawItems: List<SftpDirectorySupport.RawBrowseItem>,
        blockedSymlinkCount: Int,
        currentMtimeStamp: Long,
        request: OutboxBrowseRequest,
        nowEpochSec: Long
    ): OutboxListingPage {
        val paged = SftpDirectorySupport.filterSortAndPage(
            rawItems = rawItems,
            allowedRoot = context.rootPath,
            isHeavyProjectRoot = context.rootKind == OutboxRootKind.ALLOWLIST_PROJECT,
            showHiddenFiles = request.showHiddenFiles,
            searchQuery = request.searchQuery,
            typeFilter = request.typeFilter,
            sortOrder = request.sortOrder,
            pageIndex = request.pageIndex,
            pageSize = request.pageSize
        ) { raw, canonicalEntryPath, relativePath, entryType, category, typeFilter, displayName, isHidden, isSensitive, isRisky, hasHostile ->
            val retentionDays = if (!context.isReadOnly) {
                OutboxPolicy.computeRetentionDaysRemaining(
                    modifiedAtEpochSec = raw.dirEntry.modifiedAtEpochSec,
                    nowEpochSec = nowEpochSec
                )
            } else {
                null
            }
            OutboxEntry(
                id = canonicalEntryPath,
                rawName = raw.dirEntry.name,
                displayName = displayName,
                remotePath = canonicalEntryPath,
                relativePath = relativePath,
                agentSession = raw.agentSession,
                entryType = entryType,
                category = category,
                typeFilter = typeFilter,
                sizeBytes = raw.dirEntry.sizeBytes,
                modifiedAtEpochSec = raw.dirEntry.modifiedAtEpochSec,
                retentionDaysRemaining = retentionDays,
                isHidden = isHidden,
                isSensitive = isSensitive,
                isRisky = isRisky,
                isReadOnly = context.isReadOnly,
                hasHostileDisplayName = hasHostile
            )
        }

        return OutboxListingPage(
            rootPath = context.rootPath,
            currentPath = context.currentPath,
            rootKind = context.rootKind,
            agentSession = context.agentSession,
            entries = paged.entries,
            pageIndex = paged.pageIndex,
            pageSize = paged.pageSize,
            totalFilteredCount = paged.totalFilteredCount,
            totalRawCount = rawItems.size,
            totalPages = paged.totalPages,
            hasPreviousPage = paged.hasPreviousPage,
            hasNextPage = paged.hasNextPage,
            currentDirMtimeSec = currentMtimeStamp,
            blockedSymlinkCount = blockedSymlinkCount,
            hiddenFilteredCount = paged.hiddenFilteredCount,
            isReadOnly = context.isReadOnly
        )
    }

    private data class ResolvedBrowseTarget(
        val rootKind: OutboxRootKind,
        val rootPath: String,
        val currentPath: String,
        val agentSession: String?,
        val isReadOnly: Boolean
    )

    private data class RawCollectionResult(
        val entries: List<SftpDirectorySupport.RawBrowseItem>,
        val blockedSymlinkCount: Int
    )

    private companion object {
        const val TAG = "OutboxBrowser"
        const val MAX_DELETE_ENTRIES = 5_000
        val WHITESPACE_REGEX = Regex("\\s+")
    }

    /**
     * Memeriksa sisa ruang disk kosong di server pada direktori [targetPath] menggunakan `df -Pk`
     * secara ringan agar peringatan `< 2 GB` (`EXPORT_SPEC.md` 10.5) tampil saat membuka Outbox.
     */
    suspend fun checkServerFreeDiskBytes(
        targetPath: String = "~/${OutboxPolicy.OUTBOX_DIR_NAME}"
    ): SshResult<Long> = withContext(dispatchers.io) {
        val homeRes = resolveHomeRealPath()
        val resolvedDir = when (homeRes) {
            is SshResult.Failure -> return@withContext homeRes
            is SshResult.Success -> {
                val clean = targetPath.trim()
                val rawOutboxRoot = "${homeRes.data.trimEnd('/')}/${OutboxPolicy.OUTBOX_DIR_NAME}"
                if (clean.isEmpty() || clean.startsWith("~/")) {
                    rawOutboxRoot
                } else {
                    OutboxPathValidator.validateNormalizedAbsolutePath(clean)
                }
            }
        }
        val quotedTarget = ShellQuoteEscaper.escapeSingleQuotes(resolvedDir)
        val cmd = "df -Pk -- $quotedTarget 2>/dev/null || df -Pk ."
        when (val execRes = sshRepository.execCommand(cmd)) {
            is SshResult.Failure -> execRes
            is SshResult.Success -> {
                val parsed = parseDfAvailableBytes(execRes.data)
                if (parsed != null) {
                    SshResult.Success(parsed)
                } else {
                    SshResult.Failure.UnknownError("Gagal membaca sisa ruang disk server dari keluaran df.")
                }
            }
        }
    }

    internal fun parseDfAvailableBytes(stdout: String): Long? {
        val lines = stdout.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("Filesystem", ignoreCase = true) }
            .toList()
        for (line in lines.asReversed()) {
            val cols = line.split(WHITESPACE_REGEX)
            if (cols.size >= 4) {
                val availKb = cols[3].toLongOrNull()
                if (availKb != null && availKb >= 0L) {
                    return availKb * 1_024L
                }
            }
        }
        return null
    }

    /**
     * Menghapus SATU berkas reguler secara eksplisit di dalam `~/roxterm-outbox/` melalui SFTP `rm`
     * (tanpa wildcard dan tanpa mengikuti symlink). Menolak keras folder Allowlist RO, direktori,
     * traversal, serta symlink (`EXPORT_SPEC.md` / Tahap E7).
     */
    suspend fun deleteOutboxFile(entry: OutboxEntry): SshResult<Unit> = withContext(dispatchers.io) {
        if (!entry.isRegularFile) {
            return@withContext SshResult.Failure.CommandRejected(
                "Hanya berkas reguler Outbox yang dapat dihapus (folder dan symlink ditolak)."
            )
        }
        deleteOutboxEntry(entry)
    }

    /**
     * Menghapus SATU berkas reguler atau folder (beserta seluruh isinya secara aman tanpa wildcard
     * dan tanpa mengikuti symlink) di dalam `~/roxterm-outbox/`. Menolak keras Allowlist `[RO]`,
     * akar `~/roxterm-outbox`, traversal, serta symlink.
     */
    suspend fun deleteOutboxEntry(entry: OutboxEntry): SshResult<Unit> = withContext(dispatchers.io) {
        if (entry.isReadOnly) {
            return@withContext SshResult.Failure.CommandRejected(
                "Folder Allowlist bersifat Read-Only; penghapusan di server ditolak."
            )
        }
        if (entry.isBlockedSymlink || (!entry.isRegularFile && !entry.isDirectory)) {
            return@withContext SshResult.Failure.CommandRejected(
                "Hanya berkas reguler atau folder Outbox yang dapat dihapus (symlink ditolak)."
            )
        }
        val normalizedTarget = try {
            OutboxPathValidator.validateNormalizedAbsolutePath(entry.remotePath)
        } catch (e: IllegalArgumentException) {
            return@withContext SshResult.Failure.CommandRejected(
                e.message ?: "Path entri Outbox tidak valid untuk dihapus."
            )
        }

        val deletePlanRes = when (val browseRes = sshRepository.openBrowseSftpChannel()) {
            is SshResult.Failure -> return@withContext browseRes
            is SshResult.Success -> browseRes.data.use { browseChannel ->
                buildOutboxDeletePlan(
                    browseChannel = browseChannel,
                    normalizedTarget = normalizedTarget,
                    expectDirectory = entry.isDirectory
                )
            }
        }

        val plan = when (deletePlanRes) {
            is SshResult.Failure -> return@withContext deletePlanRes
            is SshResult.Success -> deletePlanRes.data
        }

        when (val transferRes = sshRepository.openSftpChannel()) {
            is SshResult.Failure -> transferRes
            is SshResult.Success -> transferRes.data.use { transferChannel ->
                if (!plan.isDirectory) {
                    when (val finalStatRes = transferChannel.lstatOrNull(plan.targetPath)) {
                        is SshResult.Failure -> Unit
                        is SshResult.Success -> {
                            val st = finalStatRes.data
                            if (st != null && st.type != RemoteFileType.REGULAR) {
                                return@use SshResult.Failure.CommandRejected(
                                    "Target berubah dan bukan berkas reguler Outbox."
                                )
                            }
                        }
                    }
                    val rmRes = transferChannel.removeIfExists(plan.targetPath)
                    if (rmRes is SshResult.Success) {
                        SafeLogger.i(TAG, "Deleted server outbox regular file")
                    }
                    rmRes
                } else {
                    for (filePath in plan.filesToDelete) {
                        when (val stRes = transferChannel.lstatOrNull(filePath)) {
                            is SshResult.Failure -> return@use stRes
                            is SshResult.Success -> {
                                val st = stRes.data
                                if (st != null && st.type == RemoteFileType.DIRECTORY) {
                                    return@use SshResult.Failure.CommandRejected(
                                        "Struktur folder berubah saat penghapusan; silakan segarkan Outbox."
                                    )
                                }
                            }
                        }
                        when (val rmRes = transferChannel.removeIfExists(filePath)) {
                            is SshResult.Failure -> return@use rmRes
                            is SshResult.Success -> Unit
                        }
                    }
                    for (dirPath in plan.dirsPostOrder.asReversed()) {
                        when (val stRes = transferChannel.lstatOrNull(dirPath)) {
                            is SshResult.Failure -> return@use stRes
                            is SshResult.Success -> {
                                val st = stRes.data
                                if (st != null && st.type != RemoteFileType.DIRECTORY) {
                                    return@use SshResult.Failure.CommandRejected(
                                        "Target direktori berubah atau menjadi symlink saat penghapusan."
                                    )
                                }
                            }
                        }
                        when (val rmdirRes = transferChannel.removeDirectoryIfExists(dirPath)) {
                            is SshResult.Failure -> return@use rmdirRes
                            is SshResult.Success -> Unit
                        }
                    }
                    SafeLogger.i(TAG, "Deleted server outbox directory (${plan.filesToDelete.size} files, ${plan.dirsPostOrder.size} dirs)")
                    SshResult.Success(Unit)
                }
            }
        }
    }

    private suspend fun buildOutboxDeletePlan(
        browseChannel: SftpBrowseChannel,
        normalizedTarget: String,
        expectDirectory: Boolean
    ): SshResult<OutboxDeletePlan> {
        val homeReal = when (val homeRes = resolveAndValidateHome(browseChannel)) {
            is SshResult.Failure -> return homeRes
            is SshResult.Success -> homeRes.data
        }
        val outboxRootRaw = "$homeReal/${OutboxPolicy.OUTBOX_DIR_NAME}"
        val outboxRootStat = when (val rStat = browseChannel.lstatOrNull(outboxRootRaw)) {
            is SshResult.Failure -> return rStat
            is SshResult.Success -> rStat.data
        }
        if (outboxRootStat == null || outboxRootStat.type != RemoteFileType.DIRECTORY) {
            return SshResult.Failure.CommandRejected(
                "Direktori ~/roxterm-outbox/ tidak valid atau merupakan symlink."
            )
        }
        val outboxRoot = when (
            val canRes = SftpDirectorySupport.verifyCanonicalMatches(browseChannel, outboxRootRaw, "Outbox")
        ) {
            is SshResult.Failure -> return canRes
            is SshResult.Success -> canRes.data
        }
        try {
            OutboxPathValidator.validateTargetWithinRoot(normalizedTarget, outboxRoot)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(
                e.message ?: "Penghapusan di luar ~/roxterm-outbox/ ditolak."
            )
        }
        if (normalizedTarget == outboxRoot) {
            return SshResult.Failure.CommandRejected("Tidak dapat menghapus akar Outbox.")
        }

        val parentDir = normalizedTarget.substringBeforeLast('/')
        if (parentDir.length < outboxRoot.length) {
            return SshResult.Failure.CommandRejected("Direktori induk Outbox tidak valid.")
        }
        when (val parentErr = verifyContainmentNoSymlinks(browseChannel, outboxRoot, parentDir)) {
            is SshResult.Failure -> return parentErr
            is SshResult.Success -> Unit
        }

        val leafStat = when (val stRes = browseChannel.lstatOrNull(normalizedTarget)) {
            is SshResult.Failure -> return stRes
            is SshResult.Success -> stRes.data
        } ?: return SshResult.Failure.CommandRejected("Entri sudah tidak ada di server.")

        if (leafStat.type == RemoteFileType.SYMLINK) {
            return SshResult.Failure.CommandRejected("Symlink ditolak saat penghapusan.")
        }
        when (val leafCanRes = SftpDirectorySupport.verifyCanonicalMatches(browseChannel, normalizedTarget, "entri")) {
            is SshResult.Failure -> return leafCanRes
            is SshResult.Success -> Unit
        }

        if (!expectDirectory) {
            if (leafStat.type != RemoteFileType.REGULAR) {
                return SshResult.Failure.CommandRejected("Target bukan berkas reguler Outbox.")
            }
            return SshResult.Success(
                OutboxDeletePlan(
                    targetPath = normalizedTarget,
                    isDirectory = false,
                    filesToDelete = listOf(normalizedTarget),
                    dirsPostOrder = emptyList()
                )
            )
        }

        if (leafStat.type != RemoteFileType.DIRECTORY) {
            return SshResult.Failure.CommandRejected("Target bukan folder Outbox.")
        }
        return collectDirectoryDeletePlan(browseChannel, normalizedTarget)
    }

    private suspend fun collectDirectoryDeletePlan(
        browseChannel: SftpBrowseChannel,
        normalizedTarget: String
    ): SshResult<OutboxDeletePlan> {
        val stack = ArrayDeque<String>()
        val visitedDirs = HashSet<String>()
        val filesToDelete = ArrayList<String>()
        val dirsPostOrder = ArrayList<String>()
        stack.addLast(normalizedTarget)

        while (stack.isNotEmpty()) {
            val curDir = stack.removeLast()
            val validatedCur = try {
                OutboxPathValidator.validateTargetWithinRoot(curDir, normalizedTarget)
            } catch (e: IllegalArgumentException) {
                return SshResult.Failure.CommandRejected(e.message ?: "Path subdirektori Outbox tidak valid.")
            }
            if (!visitedDirs.add(validatedCur)) continue

            val curStat = when (val stRes = browseChannel.lstatOrNull(validatedCur)) {
                is SshResult.Failure -> return stRes
                is SshResult.Success -> stRes.data
            } ?: continue

            if (curStat.type != RemoteFileType.DIRECTORY) {
                return SshResult.Failure.CommandRejected("Subdirektori berupa symlink atau bukan folder.")
            }
            when (val curCan = SftpDirectorySupport.verifyCanonicalMatches(browseChannel, validatedCur, "subdirektori")) {
                is SshResult.Failure -> return curCan
                is SshResult.Success -> Unit
            }

            dirsPostOrder.add(validatedCur)
            val children = when (val lsRes = browseChannel.listDirectory(validatedCur)) {
                is SshResult.Failure -> return lsRes
                is SshResult.Success -> lsRes.data
            }
            for (child in children) {
                val childPath = try {
                    OutboxPathValidator.validateServerLeafEntryPath(
                        parentDir = validatedCur,
                        leafName = child.name,
                        allowedRoot = normalizedTarget
                    )
                } catch (e: IllegalArgumentException) {
                    return SshResult.Failure.CommandRejected(e.message ?: "Nama entri di dalam folder tidak valid.")
                }
                if (filesToDelete.size + dirsPostOrder.size >= MAX_DELETE_ENTRIES) {
                    return SshResult.Failure.CommandRejected(
                        "Folder terlalu besar untuk dihapus sekaligus (maks $MAX_DELETE_ENTRIES entri)."
                    )
                }
                val childStat = when (val stRes = browseChannel.lstatOrNull(childPath)) {
                    is SshResult.Failure -> return stRes
                    is SshResult.Success -> stRes.data
                } ?: continue

                if (childStat.type == RemoteFileType.DIRECTORY) {
                    when (val childCan = SftpDirectorySupport.verifyCanonicalMatches(browseChannel, childPath, "subdirektori")) {
                        is SshResult.Failure -> return childCan
                        is SshResult.Success -> Unit
                    }
                    stack.addLast(childPath)
                } else {
                    // Symlink atau berkas biasa: cukup un-link entri daun tanpa pernah diikuti.
                    filesToDelete.add(childPath)
                }
            }
        }

        return SshResult.Success(
            OutboxDeletePlan(
                targetPath = normalizedTarget,
                isDirectory = true,
                filesToDelete = filesToDelete,
                dirsPostOrder = dirsPostOrder
            )
        )
    }

    private data class OutboxDeletePlan(
        val targetPath: String,
        val isDirectory: Boolean,
        val filesToDelete: List<String>,
        val dirsPostOrder: List<String>
    )
}
