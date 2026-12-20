package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.domain.model.PreviewQuotaPolicy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ArchiveListParserTest {

    @Test
    fun `caps archive listing at 500 entries and sanitizes hostile member names`() {
        val rawEntries = (0 until 550).map { idx ->
            when (idx) {
                0 -> ServerArchiveEntryJson(
                    name = "docs/bad\u202E\nname.txt",
                    sizeBytes = 128L,
                    compressedBytes = 64L
                )
                1 -> ServerArchiveEntryJson(
                    name = "../escape_secret",
                    sizeBytes = 64L,
                    compressedBytes = 32L,
                    isSymlink = true,
                    isSuspicious = false
                )
                else -> ServerArchiveEntryJson(
                    name = "dir/file_$idx.txt",
                    sizeBytes = 100L,
                    compressedBytes = 50L
                )
            }
        }
        val response = ServerExportScriptResponse(
            status = "OK",
            archiveFormat = "zip",
            entries = rawEntries,
            totalEntries = 550,
            totalCompressedBytes = 25_000L,
            totalUncompressedBytes = 55_000L,
            truncated = true,
            suspiciousCount = 1,
            freeBytes = 10L * 1024L * 1024L * 1024L
        )

        val outcome = ArchiveListParser.parseServerResponse(response, "bundle.zip")
        assertTrue(outcome is ArchiveListParseOutcome.Ready)
        val summary = (outcome as ArchiveListParseOutcome.Ready).summary
        assertEquals(PreviewQuotaPolicy.MAX_ARCHIVE_PREVIEW_ROWS, summary.entries.size)
        assertEquals(550, summary.totalEntries)
        assertTrue(summary.truncated)
        assertEquals(2, summary.suspiciousCount)

        val hostileRow = summary.entries[0]
        assertTrue(hostileRow.isSuspicious)
        assertFalse(hostileRow.displayName.contains('\n'))
        assertFalse(hostileRow.displayName.contains('\u202E'))

        val traversalRow = summary.entries[1]
        assertTrue(traversalRow.isSymlink)
        assertTrue(traversalRow.isSuspicious)
    }

    @Test
    fun `rejects zip bomb metrics on client defense layer and server status`() {
        val extremeRatioOk = ServerExportScriptResponse(
            status = "OK",
            archiveFormat = "zip",
            entries = listOf(
                ServerArchiveEntryJson(
                    name = "zeros.bin",
                    sizeBytes = 15L * 1024L * 1024L,
                    compressedBytes = 12_000L
                )
            ),
            totalEntries = 1,
            totalCompressedBytes = 12_000L,
            totalUncompressedBytes = 15L * 1024L * 1024L
        )
        val ratioOutcome = ArchiveListParser.parseServerResponse(extremeRatioOk, "bomb.zip")
        assertTrue(ratioOutcome is ArchiveListParseOutcome.FallbackMetadata)
        assertTrue((ratioOutcome as ArchiveListParseOutcome.FallbackMetadata).isZipBomb)

        val huge10Gb = ServerExportScriptResponse(
            status = "OK",
            archiveFormat = "zip",
            entries = emptyList(),
            totalEntries = 1,
            totalCompressedBytes = 10L * 1024L * 1024L * 1024L,
            totalUncompressedBytes = 11L * 1024L * 1024L * 1024L
        )
        val hugeOutcome = ArchiveListParser.parseServerResponse(huge10Gb, "huge.zip")
        assertTrue(hugeOutcome is ArchiveListParseOutcome.FallbackMetadata)
        assertTrue((hugeOutcome as ArchiveListParseOutcome.FallbackMetadata).isZipBomb)

        val serverBomb = ServerExportScriptResponse(
            status = "ZIP_BOMB",
            bombDetected = true,
            message = "Zip bomb terdeteksi"
        )
        val bombOutcome = ArchiveListParser.parseServerResponse(serverBomb, "server_bomb.zip")
        assertTrue(bombOutcome is ArchiveListParseOutcome.FallbackMetadata)
        assertTrue((bombOutcome as ArchiveListParseOutcome.FallbackMetadata).isZipBomb)
    }

    @Test
    fun `maps unsupported busy and error archive responses gracefully`() {
        val unsup = ArchiveListParser.parseServerResponse(
            ServerExportScriptResponse(status = "UNSUPPORTED", message = "Tidak didukung"),
            "legacy.rar"
        )
        assertTrue(unsup is ArchiveListParseOutcome.FallbackMetadata)
        assertTrue((unsup as ArchiveListParseOutcome.FallbackMetadata).isUnsupported)

        val busy = ArchiveListParser.parseServerResponse(
            ServerExportScriptResponse(status = "BUSY"),
            "archive.tar.gz"
        )
        assertTrue(busy is ArchiveListParseOutcome.FallbackMetadata)
        assertTrue((busy as ArchiveListParseOutcome.FallbackMetadata).isBusy)

        val err = ArchiveListParser.parseServerResponse(
            ServerExportScriptResponse(status = "ERROR", message = "Corrupt zip"),
            "broken.zip"
        )
        assertTrue(err is ArchiveListParseOutcome.FallbackMetadata)
        assertTrue((err as ArchiveListParseOutcome.FallbackMetadata).isError)
    }
}
