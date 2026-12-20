package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.domain.model.CreatedHomeDirectory
import com.roxymayford.roxterm.domain.model.HomeDirectoryEntry
import com.roxymayford.roxterm.domain.model.HomeDirectoryListingPage
import com.roxymayford.roxterm.domain.model.OutboxPolicy
import com.roxymayford.roxterm.domain.model.OutboxSortOrder
import com.roxymayford.roxterm.domain.model.OutboxTypeFilter
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.withContext

/**
 * Permintaan penjelajahan satu halaman direktori `$HOME` (`~`).
 */
data class HomeBrowseRequest(
    val currentPath: String? = null,
    val showHiddenFiles: Boolean = false,
    val typeFilter: OutboxTypeFilter = OutboxTypeFilter.ALL,
    val sortOrder: OutboxSortOrder = OutboxSortOrder.NAME_ASC,
    val searchQuery: String = "",
    val pageIndex: Int = 0,
    val pageSize: Int = OutboxPolicy.PAGE_SIZE
)

/**
 * Penjelajah & pembuat direktori khusus `$HOME` (`~`) melalui SFTP terisolasi.
 * Hanya mendukung lihat direktori/berkas dan membuat folder baru (`mkdir`), tanpa fitur hapus
 * (operasi hapus tetap dibatasi khusus di Inbox dan Outbox).
 */
class HomeDirectoryBrowser(
    private val sshRepository: SshRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) {

    /**
     * Mengambil satu halaman isi direktori di dalam `$HOME` (`~`) secara aman (anti-symlink & anti-traversal).
     */
    suspend fun listHomeDirectoryPage(
        request: HomeBrowseRequest = HomeBrowseRequest()
    ): SshResult<HomeDirectoryListingPage> = withContext(dispatchers.io) {
        val channelRes = sshRepository.openBrowseSftpChannel()
        if (channelRes is SshResult.Failure) {
            return@withContext channelRes
        }

        val channel = (channelRes as SshResult.Success).data
        channel.use { browseChannel ->
            val homeReal = when (val homeRes = SftpDirectorySupport.resolveAndValidateHome(browseChannel)) {
                is SshResult.Failure -> return@use homeRes
                is SshResult.Success -> homeRes.data
            }

            val targetPath = if (request.currentPath.isNullOrBlank()) {
                homeReal
            } else {
                try {
                    OutboxPathValidator.validateHomeDirectoryTarget(request.currentPath, homeReal)
                } catch (e: IllegalArgumentException) {
                    return@use SshResult.Failure.CommandRejected(
                        e.message ?: "Path berada di luar direktori Home yang diizinkan."
                    )
                }
            }

            when (val checkRes = SftpDirectorySupport.verifyContainmentNoSymlinks(browseChannel, homeReal, targetPath)) {
                is SshResult.Failure -> return@use checkRes
                is SshResult.Success -> Unit
            }

            val listing = when (val lsRes = browseChannel.listDirectory(targetPath)) {
                is SshResult.Failure -> return@use lsRes
                is SshResult.Success -> lsRes.data
            }

            val rawItems = ArrayList<SftpDirectorySupport.RawBrowseItem>(listing.size)
            var blockedSymlinks = 0
            for (item in listing) {
                if (item.type == RemoteFileType.SYMLINK) {
                    blockedSymlinks += 1
                    continue
                }
                rawItems.add(
                    SftpDirectorySupport.RawBrowseItem(
                        dirEntry = item,
                        parentDir = targetPath,
                        agentSession = null
                    )
                )
            }

            withContext(dispatchers.default) {
                val paged = SftpDirectorySupport.filterSortAndPage(
                    rawItems = rawItems,
                    allowedRoot = homeReal,
                    isHeavyProjectRoot = false,
                    showHiddenFiles = request.showHiddenFiles,
                    searchQuery = request.searchQuery,
                    typeFilter = request.typeFilter,
                    sortOrder = request.sortOrder,
                    pageIndex = request.pageIndex,
                    pageSize = request.pageSize
                ) { raw, canonicalEntryPath, relativePath, entryType, _, resolvedFilter, displayName, isHidden, isSensitive, isRisky, hasHostile ->
                    HomeDirectoryEntry(
                        id = canonicalEntryPath,
                        rawName = raw.dirEntry.name,
                        displayName = displayName,
                        remotePath = canonicalEntryPath,
                        relativePath = relativePath,
                        entryType = entryType,
                        typeFilter = resolvedFilter,
                        sizeBytes = raw.dirEntry.sizeBytes,
                        modifiedAtEpochSec = raw.dirEntry.modifiedAtEpochSec,
                        isHidden = isHidden,
                        isSensitive = isSensitive,
                        isRisky = isRisky,
                        hasHostileDisplayName = hasHostile
                    )
                }

                SshResult.Success(
                    HomeDirectoryListingPage(
                        homeRealPath = homeReal,
                        currentPath = targetPath,
                        entries = paged.entries,
                        pageIndex = paged.pageIndex,
                        pageSize = paged.pageSize,
                        totalFilteredCount = paged.totalFilteredCount,
                        totalRawCount = rawItems.size,
                        totalPages = paged.totalPages,
                        hasPreviousPage = paged.hasPreviousPage,
                        hasNextPage = paged.hasNextPage,
                        blockedSymlinkCount = blockedSymlinks,
                        hiddenFilteredCount = paged.hiddenFilteredCount
                    )
                )
            }
        }
    }

    /**
     * Membuat satu folder baru [rawFolderName] di dalam [parentPath] (default `$HOME` bila kosong/`~`)
     * dengan validasi ketat agar selalu berada di dalam `$HOME`, bebas symlink, dan tidak menyentuh `.ssh`.
     */
    suspend fun createDirectory(
        parentPath: String? = null,
        rawFolderName: String
    ): SshResult<CreatedHomeDirectory> = withContext(dispatchers.io) {
        val safeName = try {
            OutboxPathValidator.validateNewFolderName(rawFolderName)
        } catch (e: IllegalArgumentException) {
            return@withContext SshResult.Failure.CommandRejected(
                e.message ?: "Nama folder baru tidak valid."
            )
        }

        val channelRes = sshRepository.openBrowseSftpChannel()
        if (channelRes is SshResult.Failure) {
            return@withContext channelRes
        }

        val channel = (channelRes as SshResult.Success).data
        channel.use { browseChannel ->
            val homeReal = when (val homeRes = SftpDirectorySupport.resolveAndValidateHome(browseChannel)) {
                is SshResult.Failure -> return@use homeRes
                is SshResult.Success -> homeRes.data
            }

            val targetParent = if (parentPath.isNullOrBlank()) {
                homeReal
            } else {
                try {
                    OutboxPathValidator.validateHomeDirectoryTarget(parentPath, homeReal)
                } catch (e: IllegalArgumentException) {
                    return@use SshResult.Failure.CommandRejected(
                        e.message ?: "Lokasi induk folder berada di luar \$HOME."
                    )
                }
            }

            when (val parentErr = SftpDirectorySupport.verifyContainmentNoSymlinks(browseChannel, homeReal, targetParent)) {
                is SshResult.Failure -> return@use parentErr
                is SshResult.Success -> Unit
            }

            val newDirPath = try {
                OutboxPathValidator.validateHomeDirectoryTarget("$targetParent/$safeName", homeReal)
            } catch (e: IllegalArgumentException) {
                return@use SshResult.Failure.CommandRejected(
                    e.message ?: "Target folder baru ditolak aturan keamanan."
                )
            }

            val existingStat = when (val statRes = browseChannel.lstatOrNull(newDirPath)) {
                is SshResult.Failure -> return@use statRes
                is SshResult.Success -> statRes.data
            }
            if (existingStat != null) {
                val msg = if (existingStat.type == RemoteFileType.DIRECTORY) {
                    "Folder '$safeName' sudah ada di lokasi ini."
                } else {
                    "Nama '$safeName' sudah dipakai oleh berkas/entri lain."
                }
                return@use SshResult.Failure.CommandRejected(msg)
            }

            when (val mkRes = browseChannel.mkdirWithPermissions(newDirPath, SftpTransferChannel.PUBLIC_DIR_PERMISSIONS)) {
                is SshResult.Failure -> return@use mkRes
                is SshResult.Success -> Unit
            }

            val createdStat = when (val verifyStat = browseChannel.lstatOrNull(newDirPath)) {
                is SshResult.Failure -> return@use verifyStat
                is SshResult.Success -> verifyStat.data
            }
            if (createdStat == null || createdStat.type != RemoteFileType.DIRECTORY) {
                return@use SshResult.Failure.CommandRejected("Folder baru gagal diverifikasi setelah dibuat.")
            }

            when (val canRes = SftpDirectorySupport.verifyCanonicalMatches(browseChannel, newDirPath, "folder baru")) {
                is SshResult.Failure -> return@use canRes
                is SshResult.Success -> Unit
            }

            SafeLogger.i(TAG, "Created directory inside \$HOME safely")
            SshResult.Success(
                CreatedHomeDirectory(
                    homeRealPath = homeReal,
                    createdPath = newDirPath,
                    folderName = safeName
                )
            )
        }
    }

    private companion object {
        const val TAG = "HomeDirectoryBrowser"
    }
}
