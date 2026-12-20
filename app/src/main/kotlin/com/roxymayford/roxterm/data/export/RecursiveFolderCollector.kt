package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.core.text.OutboxSanitizer
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.model.OutboxEntry
import com.roxymayford.roxterm.domain.model.OutboxEntryType
import com.roxymayford.roxterm.domain.model.OutboxPolicy
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.ZipOptionPolicy
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.SftpBrowseChannel
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.withContext

/**
 * Hasil ekspansi rekursif folder atau pilihan multi-item lewat SFTP sebelum diantrekan ke [DownloadManager].
 */
sealed interface FolderExpansionOutcome {
    data class Ready(
        val files: List<OutboxEntry>,
        val totalBytes: Long,
        val skippedSymlinks: Int = 0,
        val skippedOversizedNames: List<String> = emptyList(),
        val hasSensitiveOrRisky: Boolean = false
    ) : FolderExpansionOutcome

    data class TooManyFiles(
        val limit: Int,
        val countSoFar: Int
    ) : FolderExpansionOutcome

    data class Empty(val reason: String) : FolderExpansionOutcome

    data class Failed(val message: String) : FolderExpansionOutcome
}

/**
 * Penjelajah rekursif direktori Outbox via SFTP read-only (`ls` + `lstat`) untuk unduhan folder
 * tanpa membebani CPU/disk server, memblokir seluruh symlink, dan menegakkan batas aman `2.000` file.
 */
class RecursiveFolderCollector(
    private val sshRepository: SshRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val maxFilesPerBatch: Int = ZipOptionPolicy.MAX_RECURSIVE_FOLDER_FILES
) {

    suspend fun expandSelection(
        selectedEntries: List<OutboxEntry>,
        allowedRootPath: String,
        showHiddenFiles: Boolean,
        isReadOnlyAllowlist: Boolean = false
    ): FolderExpansionOutcome = withContext(dispatchers.io) {
        if (selectedEntries.isEmpty()) {
            return@withContext FolderExpansionOutcome.Empty("Belum ada file atau folder yang dipilih.")
        }

        val normRoot = runCatching {
            OutboxPathValidator.validateNormalizedAbsolutePath(allowedRootPath)
        }.getOrElse { err ->
            return@withContext FolderExpansionOutcome.Failed(err.message ?: "Path akar Outbox tidak valid.")
        }

        val openRes = sshRepository.openBrowseSftpChannel()
        if (openRes is SshResult.Failure) {
            return@withContext FolderExpansionOutcome.Failed(openRes.message)
        }
        val channel = (openRes as SshResult.Success).data
        channel.use { browse ->
            val rootValid = verifyContainmentRoot(browse, normRoot)
            if (rootValid is SshResult.Failure) {
                return@use FolderExpansionOutcome.Failed(rootValid.message)
            }

            val collected = ArrayList<OutboxEntry>()
            val seenPaths = HashSet<String>()
            val visitedDirs = HashSet<String>()
            val skippedOversized = ArrayList<String>()
            var skippedSymlinks = 0

            for (item in selectedEntries) {
                if (item.isBlockedSymlink || item.entryType == OutboxEntryType.OTHER_SPECIAL) {
                    skippedSymlinks += 1
                    continue
                }
                if (item.isRegularFile) {
                    if (seenPaths.add(item.remotePath)) {
                        if (collected.size >= maxFilesPerBatch) {
                            return@use FolderExpansionOutcome.TooManyFiles(maxFilesPerBatch, collected.size + 1)
                        }
                        if (item.sizeBytes > DownloadQuotaPolicy.MAX_DOWNLOAD_FILE_BYTES) {
                            skippedOversized.add(item.displayName)
                        } else {
                            collected.add(item)
                        }
                    }
                } else if (item.isDirectory) {
                    val outcome = walkDirectoryRecursive(
                        channel = browse,
                        dirPath = item.remotePath,
                        allowedRoot = normRoot,
                        agentSessionHint = item.agentSession,
                        isReadOnlyAllowlist = isReadOnlyAllowlist,
                        showHiddenFiles = showHiddenFiles,
                        visitedDirs = visitedDirs,
                        seenFilePaths = seenPaths,
                        outFiles = collected,
                        skippedOversized = skippedOversized,
                        onSymlinkSkipped = { skippedSymlinks += 1 }
                    )
                    if (outcome != null) {
                        return@use outcome
                    }
                }
            }

            if (collected.isEmpty()) {
                val msg = if (skippedOversized.isNotEmpty()) {
                    "Semua file di pilihan melebihi batas unduhan 2 GB/file."
                } else {
                    "Pilihan tidak berisi berkas reguler yang dapat diunduh."
                }
                return@use FolderExpansionOutcome.Empty(msg)
            }

            FolderExpansionOutcome.Ready(
                files = collected,
                totalBytes = collected.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                skippedSymlinks = skippedSymlinks,
                skippedOversizedNames = skippedOversized,
                hasSensitiveOrRisky = collected.any { it.isSensitive || it.isRisky }
            )
        }
    }

    private suspend fun verifyContainmentRoot(
        channel: SftpBrowseChannel,
        normRoot: String
    ): SshResult<Unit> {
        val statRes = channel.lstatOrNull(normRoot)
        if (statRes is SshResult.Failure) return statRes
        val stat = (statRes as SshResult.Success).data
            ?: return SshResult.Failure.CommandRejected("Akar Outbox tidak ditemukan di server.")
        if (stat.type == RemoteFileType.SYMLINK || stat.type != RemoteFileType.DIRECTORY) {
            return SshResult.Failure.CommandRejected("Akar Outbox berupa symlink atau bukan direktori.")
        }
        return SshResult.Success(Unit)
    }

    private suspend fun walkDirectoryRecursive(
        channel: SftpBrowseChannel,
        dirPath: String,
        allowedRoot: String,
        agentSessionHint: String?,
        isReadOnlyAllowlist: Boolean,
        showHiddenFiles: Boolean,
        visitedDirs: HashSet<String>,
        seenFilePaths: HashSet<String>,
        outFiles: MutableList<OutboxEntry>,
        skippedOversized: MutableList<String>,
        onSymlinkSkipped: () -> Unit
    ): FolderExpansionOutcome? {
        val validatedDir = runCatching {
            OutboxPathValidator.validateTargetWithinRoot(dirPath, allowedRoot)
        }.getOrElse {
            onSymlinkSkipped()
            return null
        }

        val canonicalRes = channel.canonicalize(validatedDir)
        if (canonicalRes is SshResult.Failure) {
            return FolderExpansionOutcome.Failed(canonicalRes.message)
        }
        val canonicalDir = (canonicalRes as SshResult.Success).data.trimEnd('/').ifEmpty { "/" }
        val rootCanRes = channel.canonicalize(allowedRoot)
        if (rootCanRes is SshResult.Failure) {
            return FolderExpansionOutcome.Failed(rootCanRes.message)
        }
        val rootCan = (rootCanRes as SshResult.Success).data.trimEnd('/').ifEmpty { "/" }
        if (canonicalDir != rootCan && !canonicalDir.startsWith("$rootCan/")) {
            onSymlinkSkipped()
            return null
        }

        val dirStatRes = channel.lstatOrNull(validatedDir)
        if (dirStatRes is SshResult.Failure) {
            return FolderExpansionOutcome.Failed(dirStatRes.message)
        }
        val dirStat = (dirStatRes as SshResult.Success).data ?: return null
        if (dirStat.type == RemoteFileType.SYMLINK || dirStat.type != RemoteFileType.DIRECTORY) {
            onSymlinkSkipped()
            return null
        }

        val stack = ArrayDeque<String>()
        if (visitedDirs.add(canonicalDir)) {
            stack.addLast(validatedDir)
        }

        while (stack.isNotEmpty()) {
            val currentDir = stack.removeFirst()
            val listRes = channel.listDirectory(currentDir)
            if (listRes is SshResult.Failure) {
                return FolderExpansionOutcome.Failed(listRes.message)
            }
            val children = (listRes as SshResult.Success).data.sortedBy { it.name }
            for (child in children) {
                if (child.name == "." || child.name == ".." || child.name == ".ssh") continue
                val isHidden = OutboxSanitizer.isHiddenEntryName(child.name) ||
                    OutboxSanitizer.isHeavyProjectDir(child.name)
                if (!showHiddenFiles && isHidden) continue

                if (child.type == RemoteFileType.SYMLINK) {
                    onSymlinkSkipped()
                    continue
                }
                val safeChildPath = runCatching {
                    OutboxPathValidator.validateServerLeafEntryPath(currentDir, child.name, allowedRoot)
                }.getOrNull() ?: run {
                    onSymlinkSkipped()
                    continue
                }

                when (child.type) {
                    RemoteFileType.DIRECTORY -> {
                        val childCan = (channel.canonicalize(safeChildPath) as? SshResult.Success)?.data
                            ?.trimEnd('/')?.ifEmpty { "/" } ?: continue
                        if ((childCan == rootCan || childCan.startsWith("$rootCan/")) &&
                            visitedDirs.add(childCan)
                        ) {
                            stack.addLast(safeChildPath)
                        } else {
                            onSymlinkSkipped()
                        }
                    }
                    RemoteFileType.REGULAR -> {
                        val entry = buildChildOutboxEntry(
                            rawName = child.name,
                            remotePath = safeChildPath,
                            allowedRoot = allowedRoot,
                            agentSessionHint = agentSessionHint,
                            sizeBytes = child.sizeBytes,
                            modifiedAtSec = child.modifiedAtEpochSec,
                            isReadOnlyAllowlist = isReadOnlyAllowlist
                        )
                        if (seenFilePaths.add(entry.remotePath)) {
                            if (outFiles.size >= maxFilesPerBatch) {
                                return FolderExpansionOutcome.TooManyFiles(maxFilesPerBatch, outFiles.size + 1)
                            }
                            if (entry.sizeBytes > DownloadQuotaPolicy.MAX_DOWNLOAD_FILE_BYTES) {
                                skippedOversized.add(entry.displayName)
                            } else {
                                outFiles.add(entry)
                            }
                        }
                    }
                    RemoteFileType.OTHER -> Unit
                }
            }
        }
        return null
    }

    private fun buildChildOutboxEntry(
        rawName: String,
        remotePath: String,
        allowedRoot: String,
        agentSessionHint: String?,
        sizeBytes: Long,
        modifiedAtSec: Long,
        isReadOnlyAllowlist: Boolean
    ): OutboxEntry {
        val displayName = OutboxSanitizer.sanitizeDisplayFileName(rawName)
        val relPath = remotePath.removePrefix("${allowedRoot.trimEnd('/')}/")
        val derivedAgent = agentSessionHint
            ?: if (!isReadOnlyAllowlist && allowedRoot.endsWith("/${OutboxPolicy.OUTBOX_DIR_NAME}")) {
                relPath.substringBefore('/').takeIf { it.isNotBlank() }
            } else {
                null
            }
        val cleanRelForDownloads = if (!isReadOnlyAllowlist &&
            allowedRoot.endsWith("/${OutboxPolicy.OUTBOX_DIR_NAME}") &&
            derivedAgent != null
        ) {
            relPath.removePrefix("$derivedAgent/").ifBlank { rawName }
        } else {
            relPath
        }
        val ext = rawName.substringAfterLast('.', "")
        val category = UploadQuotaPolicy.classifyFile(ext, null)
        return OutboxEntry(
            id = remotePath,
            rawName = rawName,
            displayName = displayName,
            remotePath = remotePath,
            relativePath = cleanRelForDownloads,
            agentSession = derivedAgent,
            entryType = OutboxEntryType.FILE,
            category = category,
            typeFilter = OutboxPolicy.resolveTypeFilter(rawName = rawName, isDirectory = false),
            sizeBytes = sizeBytes,
            modifiedAtEpochSec = modifiedAtSec,
            isHidden = OutboxSanitizer.isHiddenEntryName(rawName),
            isSensitive = OutboxSanitizer.isSensitiveFileName(rawName),
            isRisky = category == UploadFileCategory.RISKY,
            isReadOnly = isReadOnlyAllowlist,
            hasHostileDisplayName = OutboxSanitizer.hasHostileDisplayChars(rawName)
        )
    }
}
