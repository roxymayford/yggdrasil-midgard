package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.core.text.OutboxSanitizer
import com.roxymayford.roxterm.domain.model.OutboxEntryType
import com.roxymayford.roxterm.domain.model.OutboxPolicy
import com.roxymayford.roxterm.domain.model.OutboxSortOrder
import com.roxymayford.roxterm.domain.model.OutboxTypeFilter
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.repository.RemoteDirEntry
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.SftpBrowseChannel
import java.util.Locale

/**
 * Utilitas SFTP terpusat untuk resolusi `$HOME`, verifikasi kontainment anti-symlink, sanitasi entri,
 * penyaringan, pengurutan, dan paginasi antara penjelajah Outbox dan penjelajah Home (`~`).
 */
internal object SftpDirectorySupport {

    private const val TAG = "SftpDirectorySupport"

    data class RawBrowseItem(
        val dirEntry: RemoteDirEntry,
        val parentDir: String,
        val agentSession: String? = null
    )

    data class SanitizedItem<T>(
        val item: T,
        val displayName: String,
        val entryType: OutboxEntryType,
        val typeFilter: OutboxTypeFilter,
        val sizeBytes: Long,
        val modifiedAtEpochSec: Long,
        val isHidden: Boolean,
        val isSensitive: Boolean,
        val agentSession: String?
    ) {
        val isDirectory: Boolean get() = entryType == OutboxEntryType.DIRECTORY
        val isRegularFile: Boolean get() = entryType == OutboxEntryType.FILE
    }

    data class PagedResult<T>(
        val entries: List<T>,
        val pageIndex: Int,
        val pageSize: Int,
        val totalFilteredCount: Int,
        val totalPages: Int,
        val hasPreviousPage: Boolean,
        val hasNextPage: Boolean,
        val hiddenFilteredCount: Int
    )

    suspend fun resolveAndValidateHome(channel: SftpBrowseChannel): SshResult<String> {
        val rawHome = when (val homeRes = channel.canonicalize(".")) {
            is SshResult.Failure -> return homeRes
            is SshResult.Success -> homeRes.data
        }
        return try {
            SshResult.Success(OutboxPathValidator.validateNormalizedAbsolutePath(rawHome))
        } catch (e: IllegalArgumentException) {
            SshResult.Failure.CommandRejected(e.message ?: "Direktori home server tidak valid.")
        }
    }

    suspend fun verifyContainmentNoSymlinks(
        channel: SftpBrowseChannel,
        allowedRoot: String,
        targetPath: String
    ): SshResult<Unit> {
        val chain = try {
            OutboxPathValidator.buildContainmentChain(allowedRoot, targetPath)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Path kontainment tidak valid.")
        }

        for (segmentPath in chain) {
            val stat = when (val res = channel.lstatOrNull(segmentPath)) {
                is SshResult.Failure -> return res
                is SshResult.Success -> res.data
            }
            if (stat == null) {
                return SshResult.Failure.CommandRejected("Direktori tujuan tidak ditemukan di server.")
            }
            if (stat.type == RemoteFileType.SYMLINK) {
                SafeLogger.w(TAG, "Rejected symlink segment during containment check")
                return SshResult.Failure.CommandRejected("Symlink ditolak oleh aturan keamanan SFTP.")
            }
            if (stat.type != RemoteFileType.DIRECTORY) {
                return SshResult.Failure.CommandRejected("Target harus berupa direktori, bukan berkas.")
            }
        }

        val canonicalRes = verifyCanonicalMatches(channel, targetPath, "induk")
        return when (canonicalRes) {
            is SshResult.Failure -> canonicalRes
            is SshResult.Success -> SshResult.Success(Unit)
        }
    }

    suspend fun verifyCanonicalMatches(
        channel: SftpBrowseChannel,
        targetPath: String,
        label: String
    ): SshResult<String> {
        val canonical = when (val canRes = channel.canonicalize(targetPath)) {
            is SshResult.Failure -> return canRes
            is SshResult.Success -> canRes.data
        }
        val normTarget = try {
            OutboxPathValidator.validateNormalizedAbsolutePath(targetPath)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Path $label tidak valid.")
        }
        val normCan = try {
            OutboxPathValidator.validateNormalizedAbsolutePath(canonical)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Path kanonik $label tidak valid.")
        }
        if (normCan != normTarget) {
            SafeLogger.w(TAG, "Rejected path because canonical path differs ($label)")
            return SshResult.Failure.CommandRejected("Path kanonik $label tidak cocok (indikasi symlink).")
        }
        return SshResult.Success(normTarget)
    }

    inline fun <T> filterSortAndPage(
        rawItems: List<RawBrowseItem>,
        allowedRoot: String,
        isHeavyProjectRoot: Boolean,
        showHiddenFiles: Boolean,
        searchQuery: String,
        typeFilter: OutboxTypeFilter,
        sortOrder: OutboxSortOrder,
        pageIndex: Int,
        pageSize: Int,
        crossinline builder: (
            raw: RawBrowseItem,
            canonicalEntryPath: String,
            relativePath: String,
            entryType: OutboxEntryType,
            category: UploadFileCategory,
            typeFilter: OutboxTypeFilter,
            displayName: String,
            isHidden: Boolean,
            isSensitive: Boolean,
            isRisky: Boolean,
            hasHostileDisplayName: Boolean
        ) -> T
    ): PagedResult<T> {
        val mapped = ArrayList<SanitizedItem<T>>(rawItems.size)
        for (raw in rawItems) {
            val item = raw.dirEntry
            val entryType = when (item.type) {
                RemoteFileType.REGULAR -> OutboxEntryType.FILE
                RemoteFileType.DIRECTORY -> OutboxEntryType.DIRECTORY
                RemoteFileType.SYMLINK -> OutboxEntryType.SYMLINK_BLOCKED
                RemoteFileType.OTHER -> OutboxEntryType.OTHER_SPECIAL
            }
            val canonicalEntryPath = runCatching {
                OutboxPathValidator.validateServerLeafEntryPath(
                    parentDir = raw.parentDir,
                    leafName = item.name,
                    allowedRoot = allowedRoot
                )
            }.getOrNull() ?: continue
            val relativePath = canonicalEntryPath.removePrefix("$allowedRoot/")
            val isHiddenDot = OutboxSanitizer.isHiddenEntryName(item.name)
            val isHeavyDir = item.type == RemoteFileType.DIRECTORY &&
                isHeavyProjectRoot &&
                OutboxSanitizer.isHeavyProjectDir(item.name)
            val isSensitive = OutboxSanitizer.isSensitiveFileName(item.name)
            val ext = item.name.substringAfterLast('.', "")
            val category = if (item.type == RemoteFileType.DIRECTORY) {
                UploadFileCategory.OTHER
            } else {
                UploadQuotaPolicy.classifyFile(ext, null)
            }
            val resolvedFilter = OutboxPolicy.resolveTypeFilter(
                rawName = item.name,
                isDirectory = item.type == RemoteFileType.DIRECTORY
            )
            val displayName = OutboxSanitizer.sanitizeDisplayFileName(item.name)
            val isHidden = isHiddenDot || isHeavyDir
            val built = builder(
                raw,
                canonicalEntryPath,
                relativePath,
                entryType,
                category,
                resolvedFilter,
                displayName,
                isHidden,
                isSensitive,
                category == UploadFileCategory.RISKY,
                OutboxSanitizer.hasHostileDisplayChars(item.name)
            )
            mapped.add(
                SanitizedItem(
                    item = built,
                    displayName = displayName,
                    entryType = entryType,
                    typeFilter = resolvedFilter,
                    sizeBytes = item.sizeBytes,
                    modifiedAtEpochSec = item.modifiedAtEpochSec,
                    isHidden = isHidden,
                    isSensitive = isSensitive,
                    agentSession = raw.agentSession
                )
            )
        }

        var hiddenFiltered = 0
        val afterVisibility = if (showHiddenFiles) {
            mapped
        } else {
            mapped.filter { entry ->
                val hide = entry.isHidden || entry.isSensitive
                if (hide) hiddenFiltered += 1
                !hide
            }
        }

        val query = searchQuery.trim()
        val afterSearch = if (query.isEmpty()) {
            afterVisibility
        } else {
            afterVisibility.filter { entry ->
                entry.displayName.contains(query, ignoreCase = true) ||
                    (entry.agentSession?.contains(query, ignoreCase = true) == true)
            }
        }

        val afterType = if (typeFilter == OutboxTypeFilter.ALL) {
            afterSearch
        } else {
            afterSearch.filter { entry ->
                entry.isRegularFile && entry.typeFilter == typeFilter
            }
        }

        val comparator = when (sortOrder) {
            OutboxSortOrder.NEWEST -> compareByDescending<SanitizedItem<T>> { it.isDirectory }
                .thenByDescending { it.modifiedAtEpochSec }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
            OutboxSortOrder.NAME_ASC -> compareByDescending<SanitizedItem<T>> { it.isDirectory }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
            OutboxSortOrder.SIZE_DESC -> compareByDescending<SanitizedItem<T>> { it.isDirectory }
                .thenByDescending { it.sizeBytes }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
            OutboxSortOrder.TYPE -> compareByDescending<SanitizedItem<T>> { it.isDirectory }
                .thenBy { it.typeFilter.ordinal }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
        }
        val sorted = afterType.sortedWith(comparator)

        val safePageSize = pageSize.coerceIn(1, OutboxPolicy.PAGE_SIZE)
        val totalFiltered = sorted.size
        val totalPages = if (totalFiltered == 0) 1 else (totalFiltered + safePageSize - 1) / safePageSize
        val safePageIndex = pageIndex.coerceIn(0, totalPages - 1)
        val fromIdx = safePageIndex * safePageSize
        val toIdx = minOf(fromIdx + safePageSize, totalFiltered)
        val pageEntries = if (fromIdx < toIdx) {
            sorted.subList(fromIdx, toIdx).map { it.item }
        } else {
            emptyList()
        }

        return PagedResult(
            entries = pageEntries,
            pageIndex = safePageIndex,
            pageSize = safePageSize,
            totalFilteredCount = totalFiltered,
            totalPages = totalPages,
            hasPreviousPage = safePageIndex > 0,
            hasNextPage = safePageIndex + 1 < totalPages,
            hiddenFilteredCount = hiddenFiltered
        )
    }
}
