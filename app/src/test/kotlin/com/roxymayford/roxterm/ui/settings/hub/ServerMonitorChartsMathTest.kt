package com.roxymayford.roxterm.ui.settings.hub

import com.roxymayford.roxterm.domain.model.ServerHistoryPoint
import com.roxymayford.roxterm.domain.model.ServerResourceMetrics
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ServerMonitorChartsMathTest {

    @Test
    fun `cpu range summary aggregates average and peak across entire history`() {
        val pts = listOf(
            ServerHistoryPoint(ts = 1_000L, label = "00:16", cpuAvg = 10f, cpuPeak = 20f),
            ServerHistoryPoint(ts = 1_900L, label = "00:31", cpuAvg = 30f, cpuPeak = 90f),
            ServerHistoryPoint(ts = 2_800L, label = "00:46", cpuAvg = 20f, cpuPeak = 40f)
        )
        val summary = ServerChartMath.computeCpuRangeSummary(pts, fallbackCurrent = 5f)
        assertEquals(20f, summary.currentPct, 0.01f)
        assertEquals(20f, summary.averagePct, 0.01f)
        assertEquals(90f, summary.peakPct, 0.01f)

        val empty = ServerChartMath.computeCpuRangeSummary(emptyList(), fallbackCurrent = 42f)
        assertEquals(42f, empty.currentPct, 0.01f)
        assertEquals(42f, empty.averagePct, 0.01f)
        assertEquals(42f, empty.peakPct, 0.01f)
    }

    @Test
    fun `cpu 15 minute bucketing leaves missing periods blank instead of zero`() {
        val pts = listOf(
            ServerHistoryPoint(ts = 0L + 3_600L, label = "01:00", cpuAvg = 20f, cpuPeak = 45f),
            ServerHistoryPoint(ts = 3_600L + 300L, label = "01:05", cpuAvg = 40f, cpuPeak = 65f),
            // Gap: 01:15..01:30 & 01:30..01:45 empty!
            ServerHistoryPoint(ts = 3_600L + 2_700L, label = "01:45", cpuAvg = 100f, cpuPeak = 100f)
        )
        val buckets = ServerChartMath.computeCpuBuckets(pts, preferredBucketSec = 900L, maxBuckets = 12)
        assertEquals(4, buckets.size)
        assertTrue(buckets[0].hasData)
        assertEquals(30f, buckets[0].avgPct, 0.01f)
        assertEquals(65f, buckets[0].peakPct, 0.01f)
        assertFalse(buckets[1].hasData, "Empty 15m bucket must stay blank")
        assertFalse(buckets[2].hasData, "Empty 15m bucket must stay blank")
        assertTrue(buckets[3].hasData)
        assertEquals(100f, buckets[3].avgPct, 0.01f)
    }

    @Test
    fun `memory summary computes free memory as total minus used`() {
        val res = ServerResourceMetrics(memUsedMb = 1_200L, memTotalMb = 2_000L, memCachedMb = 300L, memBuffersMb = 50L)
        val mem = ServerChartMath.computeMemorySummary(res, emptyList())
        assertEquals(60f, mem.usedPct, 0.01f)
        assertEquals(1_200L, mem.usedMb)
        assertEquals(800L, mem.freeMb)
        assertEquals(350L, mem.cachedBufMb)
        assertEquals(2_000L, mem.totalMb)
    }

    @Test
    fun `timestamp segments split on missing data gaps and handle edge cases`() {
        assertTrue(ServerChartMath.buildTimestampSegments(emptyList()) { it.load1 }.isEmpty())

        val single = listOf(ServerHistoryPoint(ts = 100L, label = "00:01", load1 = 0f))
        val singleSegs = ServerChartMath.buildTimestampSegments(single) { it.load1 }
        assertEquals(1, singleSegs.size)
        assertEquals(1, singleSegs[0].size)

        val gapped = listOf(
            ServerHistoryPoint(ts = 1_000L, label = "00:16", load1 = 0.5f),
            ServerHistoryPoint(ts = 1_300L, label = "00:21", load1 = 0.7f),
            // 30-min gap (> 900s) -> must break into 2 segments!
            ServerHistoryPoint(ts = 3_100L, label = "00:51", load1 = 1.2f),
            ServerHistoryPoint(ts = 3_400L, label = "00:56", load1 = 1.0f)
        )
        val segs = ServerChartMath.buildTimestampSegments(gapped) { it.load1 }
        assertEquals(2, segs.size, "Missing 30m data gap must split chart into 2 segments")
        assertEquals(0f, segs[0][0].xFrac, 0.01f)
        assertEquals(1f, segs[1][1].xFrac, 0.01f)
        assertTrue(segs[0][1].xFrac < 0.20f, "Timestamp X spacing must reflect real time gap")
    }

    @Test
    fun `tooltip placement avoids covering selected anchor`() {
        val (rx, _) = ServerChartMath.computeTooltipPlacement(
            anchorX = 40,
            anchorY = 60,
            plotW = 280,
            plotH = 120,
            tipW = 90,
            tipH = 42,
            gapPx = 10
        )
        assertTrue(rx >= 50, "Left anchor should push tooltip right")

        val (lx, _) = ServerChartMath.computeTooltipPlacement(
            anchorX = 250,
            anchorY = 60,
            plotW = 280,
            plotH = 120,
            tipW = 90,
            tipH = 42,
            gapPx = 10
        )
        assertTrue(lx + 90 <= 240, "Right anchor should push tooltip left")
    }
}
