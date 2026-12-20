package com.roxymayford.roxterm.ui.upload

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit test JUnit 5 untuk penggabungan dan prioritas daftar agen pada dropdown upload [UploadAgentListMerger].
 */
class UploadAgentListMergerTest {

    @Test
    fun `mergeAgents prioritizes live then world then roster then history while deduplicating`() {
        val merged = UploadAgentListMerger.mergeAgents(
            liveAgents = listOf("web-matkul", "api-worker"),
            worldAgents = listOf("api-worker", "sloth-bot"),
            rosterAgents = listOf("sloth-bot", "greed-bot"),
            historyAgents = listOf("greed-bot", "legacy-bot")
        )

        assertEquals(
            listOf("web-matkul", "api-worker", "sloth-bot", "greed-bot", "legacy-bot"),
            merged
        )
    }

    @Test
    fun `mergeAgents trims whitespace and ignores blank entries`() {
        val merged = UploadAgentListMerger.mergeAgents(
            liveAgents = listOf("  ", " yggdrasil ", "\t"),
            worldAgents = listOf("yggdrasil", "   docs-bot"),
            rosterAgents = listOf("", "docs-bot "),
            historyAgents = listOf("  ")
        )

        assertEquals(listOf("yggdrasil", "docs-bot"), merged)
    }

    @Test
    fun `mergeAgents returns empty list when all sources are blank or empty`() {
        val merged = UploadAgentListMerger.mergeAgents(
            liveAgents = emptyList(),
            worldAgents = listOf("   "),
            rosterAgents = emptyList(),
            historyAgents = listOf("\n")
        )

        assertTrue(merged.isEmpty())
    }
}
