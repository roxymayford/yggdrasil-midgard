package com.roxymayford.roxterm.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.time.ZoneId

class ButlerBackupCodecTest {

    @Test
    fun `encodes and decodes v2 bundle cleanly preserving stats and briefing settings`() {
        val bundle = ButlerBackupBundle(
            schemaVersion = 2,
            exportedAtEpochMs = 1_795_000_000_000L,
            items = listOf(
                ButlerTodoItem(
                    id = "todo-1",
                    title = "Deploy production",
                    notes = "Cek healthcheck",
                    priority = TodoPriority.HIGH,
                    dueAtEpochMs = 1_795_003_600_000L,
                    linkedAgent = "sloth",
                    taskStatus = ButlerTaskStatus.QUEUED,
                    queuePosition = 1,
                    updatedAtEpochMs = 1_795_000_000_000L
                )
            ),
            stats = ButlerGamificationStats(
                totalXp = 180,
                totalGems = 35,
                currentStreakDays = 4,
                bestStreakDays = 6,
                lastCompletionDateIso = "2026-11-22",
                totalCompletedEver = 12
            ),
            briefingSettings = ButlerDailyBriefingSettings(
                enabled = true,
                hour = 7,
                minute = 30
            )
        )

        val encoded = ButlerBackupCodec.encode(bundle)
        val decoded = ButlerBackupCodec.decode(encoded)

        assertEquals(2, decoded.schemaVersion)
        assertEquals(1, decoded.items.size)
        assertEquals("Deploy production", decoded.items.single().title)
        assertEquals(ButlerTaskStatus.QUEUED, decoded.items.single().taskStatus)
        assertEquals(180, decoded.stats.totalXp)
        assertEquals(35, decoded.stats.totalGems)
        assertEquals(7, decoded.briefingSettings.hour)
        assertEquals(30, decoded.briefingSettings.minute)
    }

    @Test
    fun `imports legacy v1 envelope and raw JSON array while sanitizing invalid items`() {
        val v1Json = """
            {
              "schemaVersion": 1,
              "items": [
                { "id": "a", "title": "  Review\nPR  ", "priority": "HIGH", "linkedAgent": " claude " },
                { "id": "blank", "title": "   " },
                { "id": "a", "title": "Duplicate ignored" }
              ]
            }
        """.trimIndent()
        val fromV1 = ButlerBackupCodec.decode(v1Json)
        assertEquals(1, fromV1.items.size)
        assertEquals("Review PR", fromV1.items.single().title)
        assertEquals("claude", fromV1.items.single().linkedAgent)

        val rawArray = """
            [
              { "id": "arr-1", "title": "Check logs", "completed": true }
            ]
        """.trimIndent()
        val fromArray = ButlerBackupCodec.decode(rawArray)
        assertEquals(1, fromArray.items.size)
        assertEquals(ButlerTaskStatus.DONE, fromArray.items.single().taskStatus)

        assertThrows<IllegalArgumentException> { ButlerBackupCodec.decode("") }
        assertThrows<IllegalArgumentException> { ButlerBackupCodec.decode("{invalid-json") }
        assertThrows<IllegalArgumentException> { ButlerBackupCodec.decode("""{"schemaVersion":2}""") }
    }

    @Test
    fun `mergeItems resolves conflicts with LWW and mergeStats takes monotonic maxima`() {
        val local = listOf(
            ButlerTodoItem(id = "1", title = "Local older", updatedAtEpochMs = 1_000L),
            ButlerTodoItem(id = "2", title = "Local newer", updatedAtEpochMs = 5_000L)
        )
        val remote = listOf(
            ButlerTodoItem(id = "1", title = "Remote newer", updatedAtEpochMs = 3_000L),
            ButlerTodoItem(id = "2", title = "Remote older", updatedAtEpochMs = 2_000L),
            ButlerTodoItem(id = "3", title = "Remote new", updatedAtEpochMs = 4_000L)
        )

        val (merged, summary) = ButlerBackupCodec.mergeItems(local, remote)
        val byId = merged.associateBy { it.id }

        assertEquals(3, merged.size)
        assertEquals(1, summary.addedCount)
        assertEquals(1, summary.updatedCount)
        assertEquals("Remote newer", byId.getValue("1").title)
        assertEquals("Local newer", byId.getValue("2").title)
        assertEquals("Remote new", byId.getValue("3").title)

        val mergedStats = ButlerBackupCodec.mergeStats(
            local = ButlerGamificationStats(
                totalXp = 120,
                totalGems = 15,
                currentStreakDays = 2,
                bestStreakDays = 5,
                lastCompletionDateIso = "2026-11-21"
            ),
            remote = ButlerGamificationStats(
                totalXp = 90,
                totalGems = 28,
                currentStreakDays = 3,
                bestStreakDays = 4,
                lastCompletionDateIso = "2026-11-22"
            )
        )
        assertEquals(120, mergedStats.totalXp)
        assertEquals(28, mergedStats.totalGems)
        assertEquals(3, mergedStats.currentStreakDays)
        assertEquals(5, mergedStats.bestStreakDays)
        assertEquals("2026-11-22", mergedStats.lastCompletionDateIso)
    }

    @Test
    fun `renderMarkdownSummary produces structured checklist readable by agents`() {
        val now = Instant.parse("2026-11-22T10:00:00Z").toEpochMilli()
        val items = listOf(
            ButlerTodoItem(
                id = "1",
                title = "Fix auth test",
                notes = "Pastikan JWT valid",
                priority = TodoPriority.HIGH,
                linkedAgent = "sloth",
                taskStatus = ButlerTaskStatus.QUEUED,
                queuePosition = 1
            ),
            ButlerTodoItem(
                id = "2",
                title = "Update changelog",
                completed = true,
                completedAtEpochMs = now - 60_000L
            )
        )
        val md = ButlerBackupCodec.renderMarkdownSummary(
            items = items,
            stats = ButlerGamificationStats(totalXp = 110, totalGems = 14, currentStreakDays = 2),
            nowEpochMs = now,
            zoneId = ZoneId.of("UTC")
        )
        assertTrue(md.contains("# RoxTerm Royal Butler To-Do"))
        assertTrue(md.contains("## Dikerjakan & Antrean Agent"))
        assertTrue(md.contains("`@sloth`"))
        assertTrue(md.contains("`[QUEUE #1]`"))
        assertTrue(md.contains("## Selesai Terbaru"))
        assertTrue(md.contains("- [x] **[NRM]** Update changelog"))
    }
}
