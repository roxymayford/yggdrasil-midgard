package com.roxymayford.roxterm.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ZipOptionPolicyTest {

    @Test
    fun `allows stored zip up to 1000 files and 200 MB when server disk is at least 2 GB`() {
        val eligible = ZipOptionPolicy.evaluateZipEligibility(
            fileCount = ZipOptionPolicy.MAX_ZIP_FILES,
            totalBytes = ZipOptionPolicy.MAX_ZIP_SOURCE_BYTES,
            serverFreeBytes = ZipOptionPolicy.MIN_SERVER_FREE_DISK_BYTES
        )
        assertTrue(eligible is ZipEligibilityResult.Eligible)
        assertEquals(ZipOptionPolicy.MAX_ZIP_FILES, (eligible as ZipEligibilityResult.Eligible).fileCount)
        assertEquals(ZipOptionPolicy.MAX_ZIP_SOURCE_BYTES, eligible.totalBytes)

        val empty = ZipOptionPolicy.evaluateZipEligibility(fileCount = 0, totalBytes = 0L)
        assertTrue(empty is ZipEligibilityResult.Ineligible)
        assertTrue((empty as ZipEligibilityResult.Ineligible).emptyFolder)

        val tooMany = ZipOptionPolicy.evaluateZipEligibility(
            fileCount = ZipOptionPolicy.MAX_ZIP_FILES + 1,
            totalBytes = 10_000L
        )
        assertTrue(tooMany is ZipEligibilityResult.Ineligible)
        assertTrue((tooMany as ZipEligibilityResult.Ineligible).exceededFileLimit)

        val tooLarge = ZipOptionPolicy.evaluateZipEligibility(
            fileCount = 10,
            totalBytes = ZipOptionPolicy.MAX_ZIP_SOURCE_BYTES + 1L
        )
        assertTrue(tooLarge is ZipEligibilityResult.Ineligible)
        assertTrue((tooLarge as ZipEligibilityResult.Ineligible).exceededSizeLimit)

        val lowDisk = ZipOptionPolicy.evaluateZipEligibility(
            fileCount = 10,
            totalBytes = 1_024L,
            serverFreeBytes = ZipOptionPolicy.MIN_SERVER_FREE_DISK_BYTES - 1L
        )
        assertTrue(lowDisk is ZipEligibilityResult.Ineligible)
        assertTrue((lowDisk as ZipEligibilityResult.Ineligible).lowServerDisk)
    }

    @Test
    fun `enforces 2000 file limit for recursive folder expansion`() {
        assertNull(ZipOptionPolicy.validateRecursiveFileCount(ZipOptionPolicy.MAX_RECURSIVE_FOLDER_FILES))
        assertNotNull(ZipOptionPolicy.validateRecursiveFileCount(0))
        assertNotNull(ZipOptionPolicy.validateRecursiveFileCount(ZipOptionPolicy.MAX_RECURSIVE_FOLDER_FILES + 1))
    }
}
