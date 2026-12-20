package com.roxymayford.roxterm.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InboxCleanupPolicyTest {

    @Test
    fun `identifies expired final files over 7 days and orphan part files over 24 hours`() {
        val nowMs = 1_800_000_000_000L
        val hourMs = 60L * 60L * 1000L
        val dayMs = 24L * hourMs

        val candidates = listOf(
            InboxFileCandidate(
                path = "/home/ubuntu/roxterm-inbox/sloth/2026-11-15/old.bin.part",
                sizeBytes = 500_000L,
                modifiedAtEpochMs = nowMs - 25L * hourMs,
                isPartFile = true,
                hasFinalCounterpart = false
            ),
            InboxFileCandidate(
                path = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/active.bin.part",
                sizeBytes = 500_000L,
                modifiedAtEpochMs = nowMs - 2L * hourMs,
                isPartFile = true,
                hasFinalCounterpart = false
            ),
            InboxFileCandidate(
                path = "/home/ubuntu/roxterm-inbox/sloth/2026-11-01/expired.log",
                sizeBytes = 100_000L,
                modifiedAtEpochMs = nowMs - 8L * dayMs
            ),
            InboxFileCandidate(
                path = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/fresh.png",
                sizeBytes = 250_000L,
                modifiedAtEpochMs = nowMs - 3L * dayMs
            )
        )

        val plan = InboxCleanupPolicy.evaluateCleanupPlan(
            candidates = candidates,
            nowEpochMs = nowMs,
            retentionDays = UploadQuotaPolicy.RETENTION_DAYS,
            orphanPartHours = UploadQuotaPolicy.ORPHAN_PART_MAX_AGE_HOURS,
            maxInboxBytes = UploadQuotaPolicy.MAX_INBOX_BYTES
        )

        assertEquals(listOf("/home/ubuntu/roxterm-inbox/sloth/2026-11-15/old.bin.part"), plan.orphanPartPaths)
        assertEquals(listOf("/home/ubuntu/roxterm-inbox/sloth/2026-11-01/expired.log"), plan.expiredPaths)
        assertTrue(plan.quotaEvictionPaths.isEmpty())
        assertEquals(750_000L, plan.projectedRemainingBytes)
    }

    @Test
    fun `evicts oldest surviving files first when total inbox exceeds quota limit`() {
        val nowMs = 1_800_000_000_000L
        val hourMs = 60L * 60L * 1000L

        val candidates = listOf(
            InboxFileCandidate("oldest.bin", sizeBytes = 3_000L, modifiedAtEpochMs = nowMs - 10L * hourMs),
            InboxFileCandidate("middle.bin", sizeBytes = 3_000L, modifiedAtEpochMs = nowMs - 5L * hourMs),
            InboxFileCandidate("newest.bin", sizeBytes = 2_000L, modifiedAtEpochMs = nowMs - 1L * hourMs)
        )

        val plan = InboxCleanupPolicy.evaluateCleanupPlan(
            candidates = candidates,
            nowEpochMs = nowMs,
            maxInboxBytes = 5_500L
        )

        assertEquals(listOf("oldest.bin"), plan.quotaEvictionPaths)
        assertEquals(5_000L, plan.projectedRemainingBytes)
    }

    @Test
    fun `detects inbox quota and disk free warning thresholds`() {
        assertFalse(InboxCleanupPolicy.isInboxQuotaWarning(4_000_000_000L))
        assertTrue(InboxCleanupPolicy.isInboxQuotaWarning(4_600_000_000L))

        assertFalse(InboxCleanupPolicy.isDiskLowWarning(5L * 1024L * 1024L * 1024L))
        assertTrue(InboxCleanupPolicy.isDiskLowWarning(2500L * 1024L * 1024L))
    }
}
