package com.roxymayford.roxterm.ui.settings.hub

import com.roxymayford.roxterm.domain.model.AggressiveIpEntry
import com.roxymayford.roxterm.domain.model.ExternalLoginEntry
import com.roxymayford.roxterm.domain.model.ServerHistoryPoint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ServerMonitorChartsMathTest {

    @Test
    fun `mapXToPointIndex handles edge counts and clamps out-of-range taps`() {
        assertEquals(0, mapXToPointIndex(x = 50f, width = 200f, pointCount = 0))
        assertEquals(0, mapXToPointIndex(x = 50f, width = 200f, pointCount = 1))
        assertEquals(0, mapXToPointIndex(x = 50f, width = 0f, pointCount = 5))
        assertEquals(0, mapXToPointIndex(x = -25f, width = 200f, pointCount = 5))
        assertEquals(2, mapXToPointIndex(x = 100f, width = 200f, pointCount = 5))
        assertEquals(4, mapXToPointIndex(x = 260f, width = 200f, pointCount = 5))
    }

    @Test
    fun `valueToY projects values inside vertical bounds and clamps extremes`() {
        assertEquals(110f, valueToY(value = 0f, yMax = 100f, verticalPad = 10f, usableHeight = 100f), 0.01f)
        assertEquals(60f, valueToY(value = 50f, yMax = 100f, verticalPad = 10f, usableHeight = 100f), 0.01f)
        assertEquals(10f, valueToY(value = 100f, yMax = 100f, verticalPad = 10f, usableHeight = 100f), 0.01f)
        assertEquals(10f, valueToY(value = 250f, yMax = 100f, verticalPad = 10f, usableHeight = 100f), 0.01f)
        assertEquals(110f, valueToY(value = -10f, yMax = 100f, verticalPad = 10f, usableHeight = 100f), 0.01f)
    }

    @Test
    fun `buildTimeAxisLabels returns balanced labels for empty single short and long series`() {
        assertTrue(buildTimeAxisLabels(emptyList()).isEmpty())

        val single = listOf(ServerHistoryPoint(label = "", fullTime = "23:05"))
        assertEquals(listOf("23:05"), buildTimeAxisLabels(single))

        val short = listOf(
            ServerHistoryPoint(label = "10:00"),
            ServerHistoryPoint(label = "10:05"),
            ServerHistoryPoint(label = "10:10")
        )
        assertEquals(listOf("10:00", "10:05", "10:10"), buildTimeAxisLabels(short))

        val long = (0..9).map { idx -> ServerHistoryPoint(label = "10:0$idx") }
        assertEquals(listOf("10:00", "10:03", "10:06", "10:09"), buildTimeAxisLabels(long))
    }

    @Test
    fun `computeNiceLoadCeiling and computeNiceBytesCeiling choose readable upper steps`() {
        assertEquals(0.5f, computeNiceLoadCeiling(0f), 0.01f)
        assertEquals(0.5f, computeNiceLoadCeiling(0.35f), 0.01f)
        assertEquals(1.0f, computeNiceLoadCeiling(0.75f), 0.01f)
        assertEquals(2.0f, computeNiceLoadCeiling(1.5f), 0.01f)
        assertEquals(4.0f, computeNiceLoadCeiling(3.0f), 0.01f)
        assertEquals(8.0f, computeNiceLoadCeiling(6.0f), 0.01f)
        assertEquals(13.0f, computeNiceLoadCeiling(10.2f), 0.01f)

        assertEquals(1024f, computeNiceBytesCeiling(0f), 0.01f)
        assertEquals(4f * 1024f, computeNiceBytesCeiling(2_000f), 0.01f)
        assertEquals(1024f * 1024f, computeNiceBytesCeiling(700f * 1024f), 0.01f)
        assertEquals(110f * 1024f * 1024f, computeNiceBytesCeiling(90f * 1024f * 1024f), 0.01f)
    }

    @Test
    fun `formatDecimals and formatCompactUptime sanitize invalid values and format units`() {
        assertEquals("0.0", formatDecimals(-5f, 1))
        assertEquals("0.00", formatDecimals(Float.NaN, 2))
        assertEquals("0.0", formatDecimals(Float.POSITIVE_INFINITY, 1))
        assertEquals("18.5", formatDecimals(18.52f, 1))

        assertEquals("0m", formatCompactUptime(-10L))
        assertEquals("42m", formatCompactUptime(42L * 60L))
        assertEquals("2j 15m", formatCompactUptime(2L * 3_600L + 15L * 60L))
        assertEquals("3h 4j 5m", formatCompactUptime(3L * 86_400L + 4L * 3_600L + 5L * 60L))
    }

    @Test
    fun `rankAggressiveIpsForLeaderboard sorts descending assigns tiers and clamps bar fractions`() {
        assertTrue(rankAggressiveIpsForLeaderboard(emptyList()).isEmpty())
        assertTrue(
            rankAggressiveIpsForLeaderboard(
                listOf(AggressiveIpEntry(ip = "1.2.3.4", attempts = 10)),
                limit = 0
            ).isEmpty()
        )

        val entries = listOf(
            AggressiveIpEntry(ip = "203.0.113.10", attempts = 1),
            AggressiveIpEntry(ip = " 45.148.10.92 ", attempts = 1000),
            AggressiveIpEntry(ip = "185.220.101.4", attempts = 250),
            AggressiveIpEntry(ip = "91.200.12.5", attempts = 500),
            AggressiveIpEntry(ip = "   ", attempts = 50),
            AggressiveIpEntry(ip = "198.51.100.9", attempts = 250),
            AggressiveIpEntry(ip = "192.0.2.77", attempts = -4)
        )
        val ranked = rankAggressiveIpsForLeaderboard(entries, limit = 5)
        assertEquals(5, ranked.size)

        assertEquals(1, ranked[0].rank)
        assertEquals("45.148.10.92", ranked[0].ip)
        assertEquals(1000, ranked[0].attempts)
        assertEquals(1.0f, ranked[0].barFraction, 0.001f)
        assertEquals(IpLeaderboardTier.GOLD, ranked[0].tier)

        assertEquals(2, ranked[1].rank)
        assertEquals("91.200.12.5", ranked[1].ip)
        assertEquals(0.5f, ranked[1].barFraction, 0.001f)
        assertEquals(IpLeaderboardTier.SILVER, ranked[1].tier)

        assertEquals(3, ranked[2].rank)
        assertEquals("185.220.101.4", ranked[2].ip)
        assertEquals(IpLeaderboardTier.BRONZE, ranked[2].tier)

        assertEquals(4, ranked[3].rank)
        assertEquals("198.51.100.9", ranked[3].ip)
        assertEquals(IpLeaderboardTier.STANDARD, ranked[3].tier)

        assertEquals(5, ranked[4].rank)
        assertEquals("-", ranked[4].ip)
        assertEquals(IpLeaderboardTier.STANDARD, ranked[4].tier)
        assertEquals(0.08f, ranked[4].barFraction, 0.001f)

        val skewed = rankAggressiveIpsForLeaderboard(
            listOf(
                AggressiveIpEntry(ip = "10.0.0.1", attempts = 1000),
                AggressiveIpEntry(ip = "10.0.0.2", attempts = 1)
            )
        )
        assertEquals(0.08f, skewed[1].barFraction, 0.001f)

        val allZero = rankAggressiveIpsForLeaderboard(
            listOf(
                AggressiveIpEntry(ip = "10.0.0.9", attempts = 0),
                AggressiveIpEntry(ip = "10.0.0.2", attempts = -5)
            )
        )
        assertEquals("10.0.0.2", allZero[0].ip)
        assertEquals(0, allZero[0].attempts)
        assertEquals(0.08f, allZero[0].barFraction, 0.001f)
    }

    @Test
    fun `rankExternalLoginsForLeaderboard sorts descending and normalizes blank fields`() {
        assertTrue(rankExternalLoginsForLeaderboard(emptyList()).isEmpty())

        val logins = listOf(
            ExternalLoginEntry(ip = "100.64.12.34", user = "ubuntu", count = 2),
            ExternalLoginEntry(ip = " ", user = "", count = 5),
            ExternalLoginEntry(ip = "100.64.12.35", user = "roxy", count = -1)
        )
        val ranked = rankExternalLoginsForLeaderboard(logins, limit = 2)
        assertEquals(2, ranked.size)

        assertEquals(1, ranked[0].rank)
        assertEquals("-", ranked[0].ip)
        assertEquals("-", ranked[0].user)
        assertEquals(5, ranked[0].count)

        assertEquals(2, ranked[1].rank)
        assertEquals("100.64.12.34", ranked[1].ip)
        assertEquals("ubuntu", ranked[1].user)
        assertEquals(2, ranked[1].count)
    }
}
