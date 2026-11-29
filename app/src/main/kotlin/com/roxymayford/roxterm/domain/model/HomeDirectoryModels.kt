package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable

/**
 * Representasi satu berkas atau folder di dalam penjelajah direktori `$HOME` (`~`) tanpa aksi hapus.
 */
@Immutable
data class HomeDirectoryEntry(
    val id: String,
    val rawName: String,
    val displayName: String,
    val remotePath: String,
    val relativePath: String,
    val entryType: OutboxEntryType,
    val typeFilter: OutboxTypeFilter,
    val sizeBytes: Long,
    val modifiedAtEpochSec: Long,
    val isHidden: Boolean = false,
    val isSensitive: Boolean = false,
    val isRisky: Boolean = false,
    val hasHostileDisplayName: Boolean = false
) {
    val isDirectory: Boolean
        get() = entryType == OutboxEntryType.DIRECTORY

    val isBlockedSymlink: Boolean
        get() = entryType == OutboxEntryType.SYMLINK_BLOCKED

    val isRegularFile: Boolean
        get() = entryType == OutboxEntryType.FILE
}

/**
 * Hasil satu halaman daftar direktori `$HOME` (`~`) yang sudah disanitasi, difilter, dan diurutkan.
 */
@Immutable
data class HomeDirectoryListingPage(
    val homeRealPath: String,
    val currentPath: String,
    val entries: List<HomeDirectoryEntry>,
    val pageIndex: Int,
    val pageSize: Int,
    val totalFilteredCount: Int,
    val totalRawCount: Int,
    val totalPages: Int,
    val hasPreviousPage: Boolean,
    val hasNextPage: Boolean,
    val blockedSymlinkCount: Int = 0,
    val hiddenFilteredCount: Int = 0
)

/**
 * Hasil pembuatan folder baru di dalam `$HOME` (`~`) via SFTP aman.
 */
@Immutable
data class CreatedHomeDirectory(
    val homeRealPath: String,
    val createdPath: String,
    val folderName: String
)
