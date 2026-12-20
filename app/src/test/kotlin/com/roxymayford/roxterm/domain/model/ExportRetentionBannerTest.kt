package com.roxymayford.roxterm.domain.model

import com.roxymayford.roxterm.ui.world.ParticlePool
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExportRetentionBannerTest {

    @Test
    fun `flags server low disk under 2 GB and highlights outbox files nearing 7-day cleanup`() {
        val now = 1_760_000_000L
        val entries = listOf(
            sampleOutboxFile("old.log", modifiedEpochSec = now - (6 * 86_400L) - 3_600L),
            sampleOutboxFile("fresh.log", modifiedEpochSec = now - 3_600L)
        )

        val lowBanner = ExportRetentionBannerPolicy.evaluate(
            rootKind = OutboxRootKind.AGENT_OUTBOX,
            entries = entries,
            serverFreeBytes = PreviewQuotaPolicy.SERVER_MIN_FREE_BYTES - 1L,
            nowEpochSec = now
        )
        assertTrue(lowBanner.isServerDiskLow)
        assertNotNull(lowBanner.lowDiskWarningText)
        assertTrue(lowBanner.lowDiskWarningText?.contains("< 2 GB") == true)
        assertEquals(1, lowBanner.expiringSoonCount)
        assertNotNull(lowBanner.expiringWarningText)
        assertNotNull(lowBanner.retentionSummaryText)

        val healthyBanner = ExportRetentionBannerPolicy.evaluate(
            rootKind = OutboxRootKind.ALLOWLIST_PROJECT,
            entries = entries,
            serverFreeBytes = PreviewQuotaPolicy.SERVER_MIN_FREE_BYTES + 1_024L,
            nowEpochSec = now
        )
        assertFalse(healthyBanner.isServerDiskLow)
        assertNull(healthyBanner.lowDiskWarningText)
        assertEquals(0, healthyBanner.expiringSoonCount)
        assertNull(healthyBanner.retentionSummaryText)
    }

    @Test
    fun `ParticlePool emits outbox gold-cyan sparkles within bounded fixed capacity`() {
        val pool = ParticlePool(capacity = ParticlePool.MAX_PARTICLES)
        assertEquals(0, pool.activeCount())

        pool.emitOutboxReactionSparkles(originX = 120f, originY = 200f)
        assertEquals(10, pool.activeCount())
        assertEquals(10, pool.countByKind(ParticlePool.KIND_EXCALIBUR_SPARKLE))

        pool.step(dtMs = 16.6f)
        assertTrue(pool.activeCount() in 1..ParticlePool.MAX_PARTICLES)

        pool.step(dtMs = 1_200f)
        assertEquals(0, pool.activeCount())
    }

    private fun sampleOutboxFile(name: String, modifiedEpochSec: Long): OutboxEntry {
        return OutboxEntry(
            id = "e_$name",
            remotePath = "/home/ubuntu/roxterm-outbox/sloth/$name",
            relativePath = name,
            rawName = name,
            displayName = name,
            entryType = OutboxEntryType.FILE,
            category = UploadFileCategory.DOCUMENT,
            typeFilter = OutboxTypeFilter.TEXT_CODE,
            sizeBytes = 128L,
            modifiedAtEpochSec = modifiedEpochSec,
            agentSession = "sloth"
        )
    }
}
