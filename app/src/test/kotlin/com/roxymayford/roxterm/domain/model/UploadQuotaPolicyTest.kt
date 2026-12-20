package com.roxymayford.roxterm.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UploadQuotaPolicyTest {

    @Test
    fun `validates batch count limits up to 10 files`() {
        assertTrue(UploadQuotaPolicy.validateBatchCount(0) is UploadQuotaValidation.Rejected)
        assertEquals(UploadQuotaValidation.Allowed, UploadQuotaPolicy.validateBatchCount(1))
        assertEquals(UploadQuotaValidation.Allowed, UploadQuotaPolicy.validateBatchCount(10))
        val over = UploadQuotaPolicy.validateBatchCount(11) as UploadQuotaValidation.Rejected
        assertEquals(UploadErrorCode.BATCH_LIMIT_EXCEEDED, over.errorCode)
    }

    @Test
    fun `validates single file size limit of 200 MB`() {
        assertEquals(
            UploadQuotaValidation.Allowed,
            UploadQuotaPolicy.validateLocalFileSize("exact.bin", UploadQuotaPolicy.MAX_FILE_BYTES)
        )
        val over = UploadQuotaPolicy.validateLocalFileSize(
            "huge.mp4",
            UploadQuotaPolicy.MAX_FILE_BYTES + 1L
        ) as UploadQuotaValidation.Rejected
        assertEquals(UploadErrorCode.FILE_TOO_LARGE, over.errorCode)
    }

    @Test
    fun `rejects upload when total inbox quota 5 GB would be exceeded`() {
        val snapshot = ServerStorageSnapshot(
            inboxRootRealPath = "/home/ubuntu/roxterm-inbox",
            targetDirRealPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16",
            filesystemAvailableBytes = 10L * 1024L * 1024L * 1024L,
            inboxUsedBytes = UploadQuotaPolicy.MAX_INBOX_BYTES - (5L * 1024L * 1024L),
            existingPartBytes = 0L
        )

        val rejected = UploadQuotaPolicy.validateServerCapacity(
            fileName = "archive.zip",
            fileSizeBytes = 10L * 1024L * 1024L,
            existingPartBytes = 0L,
            serverSnapshot = snapshot
        ) as UploadQuotaValidation.Rejected
        assertEquals(UploadErrorCode.INBOX_QUOTA_EXCEEDED, rejected.errorCode)
    }

    @Test
    fun `rejects upload when server remaining free disk drops below 2 GB`() {
        val snapshot = ServerStorageSnapshot(
            inboxRootRealPath = "/home/ubuntu/roxterm-inbox",
            targetDirRealPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16",
            filesystemAvailableBytes = UploadQuotaPolicy.MIN_SERVER_FREE_BYTES + (2L * 1024L * 1024L),
            inboxUsedBytes = 100L * 1024L * 1024L,
            existingPartBytes = 0L
        )

        val rejected = UploadQuotaPolicy.validateServerCapacity(
            fileName = "video.mp4",
            fileSizeBytes = 10L * 1024L * 1024L,
            existingPartBytes = 0L,
            serverSnapshot = snapshot
        ) as UploadQuotaValidation.Rejected
        assertEquals(UploadErrorCode.SERVER_DISK_LOW, rejected.errorCode)
    }

    @Test
    fun `counts existing part bytes toward remaining upload space`() {
        val fileBytes = 100L * 1024L * 1024L
        val snapshot = ServerStorageSnapshot(
            inboxRootRealPath = "/home/ubuntu/roxterm-inbox",
            targetDirRealPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16",
            filesystemAvailableBytes = UploadQuotaPolicy.MIN_SERVER_FREE_BYTES + (30L * 1024L * 1024L),
            inboxUsedBytes = UploadQuotaPolicy.MAX_INBOX_BYTES - (30L * 1024L * 1024L),
            existingPartBytes = 80L * 1024L * 1024L
        )

        val allowed = UploadQuotaPolicy.validateServerCapacity(
            fileName = "resume.mp4",
            fileSizeBytes = fileBytes,
            existingPartBytes = 80L * 1024L * 1024L,
            serverSnapshot = snapshot
        )
        assertEquals(UploadQuotaValidation.Allowed, allowed)
    }

    @Test
    fun `classifies file categories including risky types`() {
        assertEquals(UploadFileCategory.IMAGE, UploadQuotaPolicy.classifyFile("png", "image/png"))
        assertEquals(UploadFileCategory.VIDEO, UploadQuotaPolicy.classifyFile("mp4", "video/mp4"))
        assertEquals(UploadFileCategory.DOCUMENT, UploadQuotaPolicy.classifyFile("pdf", "application/pdf"))
        assertEquals(UploadFileCategory.ARCHIVE, UploadQuotaPolicy.classifyFile("zip", "application/zip"))
        assertEquals(UploadFileCategory.AUDIO, UploadQuotaPolicy.classifyFile("m4a", "audio/mp4"))
        assertEquals(UploadFileCategory.RISKY, UploadQuotaPolicy.classifyFile("apk", null))
        assertEquals(UploadFileCategory.RISKY, UploadQuotaPolicy.classifyFile("sh", "application/x-sh"))
        assertEquals(UploadFileCategory.RISKY, UploadQuotaPolicy.classifyFile("exe", null))
    }

    @Test
    fun `evaluates Wi-Fi only policy and cellular override per file size`() {
        val smallBytes = 5L * 1024L * 1024L
        val largeBytes = 25L * 1024L * 1024L

        assertEquals(
            false,
            UploadQuotaPolicy.requiresUnmeteredWifi(UploadNetworkPolicy.ALLOW_CELLULAR, largeBytes, false)
        )
        assertEquals(
            false,
            UploadQuotaPolicy.requiresUnmeteredWifi(UploadNetworkPolicy.WIFI_ONLY_LARGE, smallBytes, false)
        )
        assertEquals(
            true,
            UploadQuotaPolicy.requiresUnmeteredWifi(UploadNetworkPolicy.WIFI_ONLY_LARGE, largeBytes, false)
        )
        assertEquals(
            false,
            UploadQuotaPolicy.requiresUnmeteredWifi(UploadNetworkPolicy.WIFI_ONLY_LARGE, largeBytes, true)
        )
        assertEquals(
            true,
            UploadQuotaPolicy.requiresUnmeteredWifi(UploadNetworkPolicy.WIFI_ONLY_ALL, smallBytes, false)
        )
        assertEquals(
            false,
            UploadQuotaPolicy.requiresUnmeteredWifi(UploadNetworkPolicy.WIFI_ONLY_ALL, smallBytes, true)
        )
    }
}
