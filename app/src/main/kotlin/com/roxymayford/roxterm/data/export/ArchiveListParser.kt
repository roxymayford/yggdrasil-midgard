package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.text.OutboxSanitizer
import com.roxymayford.roxterm.domain.model.ArchiveEntryRow
import com.roxymayford.roxterm.domain.model.ArchivePreviewSummary
import com.roxymayford.roxterm.domain.model.PreviewQuotaPolicy
import com.roxymayford.roxterm.domain.model.ServerExportScriptStatus

/**
 * Hasil validasi & parsing respons subperintah `archive-list` tanpa ekstraksi arsip.
 */
sealed interface ArchiveListParseOutcome {
    data class Ready(
        val summary: ArchivePreviewSummary,
        val serverFreeBytes: Long? = null
    ) : ArchiveListParseOutcome

    data class FallbackMetadata(
        val reason: String,
        val isBusy: Boolean = false,
        val isUnsupported: Boolean = false,
        val isZipBomb: Boolean = false,
        val isError: Boolean = false,
        val serverFreeBytes: Long? = null
    ) : ArchiveListParseOutcome
}

/**
 * Validator lapis klien untuk respons `archive-list` (`roxterm-export.py`):
 * menegakkan batas `500` baris, sanitasi nama entri, serta deteksi lapis kedua terhadap *zip bomb*.
 */
object ArchiveListParser {

    fun parseServerResponse(
        response: ServerExportScriptResponse,
        fileName: String
    ): ArchiveListParseOutcome {
        return when (response.parsedStatus) {
            ServerExportScriptStatus.BUSY -> ArchiveListParseOutcome.FallbackMetadata(
                reason = response.message.ifBlank { "Server sedang memproses arsip/pratinjau lain." },
                isBusy = true,
                serverFreeBytes = response.freeBytes
            )
            ServerExportScriptStatus.ZIP_BOMB -> ArchiveListParseOutcome.FallbackMetadata(
                reason = response.message.ifBlank {
                    "Arsip terdeteksi berisiko (zip bomb / rasio kompresi ekstrem) dan tidak diekstrak."
                },
                isZipBomb = true,
                serverFreeBytes = response.freeBytes
            )
            ServerExportScriptStatus.UNSUPPORTED -> ArchiveListParseOutcome.FallbackMetadata(
                reason = response.message.ifBlank {
                    "Format arsip '$fileName' menampilkan metadata saja; gunakan Unduh."
                },
                isUnsupported = true,
                serverFreeBytes = response.freeBytes
            )
            ServerExportScriptStatus.NO_SPACE -> ArchiveListParseOutcome.FallbackMetadata(
                reason = response.message.ifBlank {
                    "Ruang disk server < 2 GB; daftar isi arsip ditahan."
                },
                isError = true,
                serverFreeBytes = response.freeBytes
            )
            ServerExportScriptStatus.SYMLINK_BLOCKED,
            ServerExportScriptStatus.CONTAINMENT,
            ServerExportScriptStatus.NOT_FOUND,
            ServerExportScriptStatus.TOO_LARGE,
            ServerExportScriptStatus.ERROR -> ArchiveListParseOutcome.FallbackMetadata(
                reason = response.message.ifBlank {
                    "Daftar isi arsip tidak tersedia (${response.status}); metadata lstat ditampilkan."
                },
                isError = true,
                serverFreeBytes = response.freeBytes
            )
            ServerExportScriptStatus.OK -> buildValidatedOkOutcome(response, fileName)
        }
    }

    private fun buildValidatedOkOutcome(
        response: ServerExportScriptResponse,
        fileName: String
    ): ArchiveListParseOutcome {
        if (response.bombDetected || isZipBombMetrics(
                totalUncompressedBytes = response.totalUncompressedBytes,
                totalCompressedBytes = response.totalCompressedBytes
            )
        ) {
            return ArchiveListParseOutcome.FallbackMetadata(
                reason = response.message.ifBlank {
                    "Arsip melebihi batas aman (10 GB / rasio > 100:1) dan ditolak sebagai zip bomb."
                },
                isZipBomb = true,
                serverFreeBytes = response.freeBytes
            )
        }

        val limitedRaw = response.entries.take(PreviewQuotaPolicy.MAX_ARCHIVE_PREVIEW_ROWS)
        val rows = ArrayList<ArchiveEntryRow>(limitedRaw.size)
        var suspiciousCount = 0
        var hasEncrypted = response.hasEncryptedEntries

        for (raw in limitedRaw) {
            if (isEntryZipBombRatio(raw.sizeBytes, raw.compressedBytes)) {
                return ArchiveListParseOutcome.FallbackMetadata(
                    reason = "Entri '${OutboxSanitizer.sanitizeDisplayFileName(raw.name)}' terindikasi zip bomb (> 100:1).",
                    isZipBomb = true,
                    serverFreeBytes = response.freeBytes
                )
            }
            val suspicious = raw.isSuspicious || isSuspiciousArchiveMemberName(raw.name, raw.isSymlink)
            if (suspicious) suspiciousCount += 1
            if (raw.isEncrypted) hasEncrypted = true

            rows.add(
                ArchiveEntryRow(
                    displayName = OutboxSanitizer.sanitizeDisplayFileName(raw.name),
                    sizeBytes = raw.sizeBytes.coerceAtLeast(0L),
                    compressedBytes = raw.compressedBytes.coerceAtLeast(0L),
                    isDir = raw.isDir,
                    isSymlink = raw.isSymlink,
                    isSuspicious = suspicious,
                    isEncrypted = raw.isEncrypted
                )
            )
        }

        val effectiveTotalEntries = maxOf(response.totalEntries, response.entries.size)
        val truncated = response.truncated || response.entries.size > PreviewQuotaPolicy.MAX_ARCHIVE_PREVIEW_ROWS
        val formatLabel = response.archiveFormat.ifBlank {
            fileName.substringAfterLast('.', "archive")
        }

        return ArchiveListParseOutcome.Ready(
            summary = ArchivePreviewSummary(
                archiveFormat = formatLabel,
                entries = rows,
                totalEntries = effectiveTotalEntries,
                totalCompressedBytes = response.totalCompressedBytes.coerceAtLeast(0L),
                totalUncompressedBytes = response.totalUncompressedBytes.coerceAtLeast(0L),
                truncated = truncated,
                suspiciousCount = maxOf(suspiciousCount, response.suspiciousCount),
                hasEncryptedEntries = hasEncrypted,
                bombDetected = false
            ),
            serverFreeBytes = response.freeBytes
        )
    }

    fun isSuspiciousArchiveMemberName(rawName: String, isSymlink: Boolean): Boolean {
        if (isSymlink || rawName.isBlank()) return true
        if (rawName.startsWith("/") || rawName.contains("\\")) return true
        if (OutboxSanitizer.hasHostileDisplayChars(rawName)) return true
        return rawName.split('/').any { it == ".." }
    }

    fun isZipBombMetrics(
        totalUncompressedBytes: Long,
        totalCompressedBytes: Long
    ): Boolean {
        if (totalUncompressedBytes > PreviewQuotaPolicy.MAX_ARCHIVE_UNCOMPRESSED_BYTES) {
            return true
        }
        if (totalUncompressedBytes >= PreviewQuotaPolicy.ARCHIVE_RATIO_MIN_UNCOMPRESSED_BYTES) {
            val comp = totalCompressedBytes.coerceAtLeast(1L).toDouble()
            if ((totalUncompressedBytes.toDouble() / comp) > PreviewQuotaPolicy.MAX_ARCHIVE_COMPRESSION_RATIO) {
                return true
            }
        }
        return false
    }

    private fun isEntryZipBombRatio(uncompressedBytes: Long, compressedBytes: Long): Boolean {
        if (uncompressedBytes < PreviewQuotaPolicy.ARCHIVE_RATIO_MIN_UNCOMPRESSED_BYTES) {
            return false
        }
        if (compressedBytes <= 0L) return true
        return (uncompressedBytes.toDouble() / compressedBytes.toDouble()) >
            PreviewQuotaPolicy.MAX_ARCHIVE_COMPRESSION_RATIO
    }
}
