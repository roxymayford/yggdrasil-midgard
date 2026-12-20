package com.roxymayford.roxterm.widget

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class RatatoskrWidgetLogicTest {

    @Test
    fun `bubble slide wraps forward and handles negative indices cleanly`() {
        assertEquals(RatatoskrBubbleSlide.ACTIVE_AGENTS, RatatoskrBubbleSlide.fromIndex(0))
        assertEquals(RatatoskrBubbleSlide.WORKING_AGENTS, RatatoskrBubbleSlide.ACTIVE_AGENTS.next())
        assertEquals(RatatoskrBubbleSlide.PENDING_TASKS, RatatoskrBubbleSlide.WORKING_AGENTS.next())
        assertEquals(RatatoskrBubbleSlide.SCREEN_TIME, RatatoskrBubbleSlide.PENDING_TASKS.next())
        assertEquals(RatatoskrBubbleSlide.ACTIVE_AGENTS, RatatoskrBubbleSlide.SCREEN_TIME.next())
        assertEquals(RatatoskrBubbleSlide.SCREEN_TIME, RatatoskrBubbleSlide.fromIndex(-1))
        assertEquals(RatatoskrBubbleSlide.WORKING_AGENTS, RatatoskrBubbleSlide.fromIndex(5))
    }

    @Test
    fun `formatWorkDuration formats sub-minute, minutes, whole hours, and hours-minutes`() {
        assertEquals("< 1 menit", RatatoskrWidgetFormatter.formatWorkDuration(-500L))
        assertEquals("< 1 menit", RatatoskrWidgetFormatter.formatWorkDuration(59_999L))
        assertEquals("35 menit", RatatoskrWidgetFormatter.formatWorkDuration(35L * 60_000L))
        assertEquals("1 jam", RatatoskrWidgetFormatter.formatWorkDuration(60L * 60_000L))
        assertEquals("2 jam 7 mnt", RatatoskrWidgetFormatter.formatWorkDuration(127L * 60_000L))
    }

    @Test
    fun `buildBubble formats active agents, working agents, pending tasks, and screentime slides`() {
        val base = RatatoskrWidgetSnapshot(
            userName = "Roxy",
            activeAgentCount = 3,
            workingAgentCount = 2,
            pendingTaskCount = 4,
            overdueTaskCount = 1,
            todayScreenTimeMs = 127L * 60_000L,
            isSshConnected = true,
            butlerLevel = 2,
            slideIndex = 0
        )

        val slide0 = RatatoskrWidgetFormatter.buildBubble(base.copy(slideIndex = 0))
        assertEquals("AGENT AKTIF", slide0.badgeLabel)
        assertEquals("1/4", slide0.counterText)
        assertEquals("Tuan Roxy, ada 3 agent aktif sekarang!", slide0.message)
        assertEquals(RatatoskrPetMood.PROUD, slide0.petMood)
        assertFalse(slide0.opensButlerOnPetTap)

        val offlineSlide0 = RatatoskrWidgetFormatter.buildBubble(
            base.copy(slideIndex = 0, activeAgentCount = 0, isSshConnected = false)
        )
        assertEquals("Tuan Roxy, SSH offline — 0 agent aktif.", offlineSlide0.message)
        assertEquals(RatatoskrPetMood.CALM, offlineSlide0.petMood)

        val onlineIdleSlide0 = RatatoskrWidgetFormatter.buildBubble(
            base.copy(slideIndex = 0, activeAgentCount = 0, isSshConnected = true)
        )
        assertEquals("Tuan Roxy, belum ada agent aktif saat ini.", onlineIdleSlide0.message)

        val slide1 = RatatoskrWidgetFormatter.buildBubble(base.copy(slideIndex = 1))
        assertEquals("AGENT WORK", slide1.badgeLabel)
        assertEquals("2/4", slide1.counterText)
        assertEquals("Ada 2 agent lagi work, Tuan Roxy!", slide1.message)
        assertEquals(RatatoskrPetMood.WORKING, slide1.petMood)

        val idleAgentsSlide1 = RatatoskrWidgetFormatter.buildBubble(
            base.copy(slideIndex = 1, workingAgentCount = 0, activeAgentCount = 2)
        )
        assertEquals("0 agent work (2 siap siaga), Tuan Roxy.", idleAgentsSlide1.message)
        assertEquals(RatatoskrPetMood.CALM, idleAgentsSlide1.petMood)

        val slide2Overdue = RatatoskrWidgetFormatter.buildBubble(base.copy(slideIndex = 2))
        assertEquals("TASK BELUM SELESAI", slide2Overdue.badgeLabel)
        assertEquals("3/4", slide2Overdue.counterText)
        assertEquals("4 task belum selesai (1 telat!), Tuan!", slide2Overdue.message)
        assertEquals(RatatoskrPetMood.ALERT, slide2Overdue.petMood)
        assertTrue(slide2Overdue.opensButlerOnPetTap)

        val slide2Pending = RatatoskrWidgetFormatter.buildBubble(
            base.copy(slideIndex = 2, overdueTaskCount = 0, pendingTaskCount = 2)
        )
        assertEquals("Masih ada 2 task belum selesai, Tuan Roxy!", slide2Pending.message)
        assertEquals(RatatoskrPetMood.WORKING, slide2Pending.petMood)

        val slide2Done = RatatoskrWidgetFormatter.buildBubble(
            base.copy(slideIndex = 2, overdueTaskCount = 0, pendingTaskCount = 0)
        )
        assertEquals("Semua task sudah selesai, Tuan Roxy!", slide2Done.message)
        assertEquals(RatatoskrPetMood.PROUD, slide2Done.petMood)

        val slide3 = RatatoskrWidgetFormatter.buildBubble(base.copy(slideIndex = 3))
        assertEquals("SCREENTIME YGG", slide3.badgeLabel)
        assertEquals("4/4", slide3.counterText)
        assertEquals("Tuan 'Roxy' kamu sudah menghabiskan 2 jam 7 mnt untuk bekerja", slide3.message)
        assertEquals(RatatoskrPetMood.PROUD, slide3.petMood)

        val slide3Tired = RatatoskrWidgetFormatter.buildBubble(
            base.copy(
                slideIndex = 3,
                userName = "   ",
                todayScreenTimeMs = RatatoskrWidgetFormatter.TIRED_WORK_THRESHOLD_MS
            )
        )
        assertEquals("Tuan 'ygg' kamu sudah menghabiskan 6 jam untuk bekerja", slide3Tired.message)
        assertEquals(RatatoskrPetMood.TIRED, slide3Tired.petMood)
    }

    @Test
    fun `buildAllBubbles emits all 4 ordered slides for ViewFlipper`() {
        val snapshot = RatatoskrWidgetSnapshot(
            userName = "Roxy",
            activeAgentCount = 2,
            workingAgentCount = 1,
            pendingTaskCount = 3,
            overdueTaskCount = 0,
            todayScreenTimeMs = 90L * 60_000L,
            isSshConnected = true,
            butlerLevel = 3,
            slideIndex = 2
        )

        val all = RatatoskrWidgetFormatter.buildAllBubbles(snapshot)
        assertEquals(4, all.size)
        assertEquals(
            listOf(
                RatatoskrBubbleSlide.ACTIVE_AGENTS,
                RatatoskrBubbleSlide.WORKING_AGENTS,
                RatatoskrBubbleSlide.PENDING_TASKS,
                RatatoskrBubbleSlide.SCREEN_TIME
            ),
            all.map { it.slide }
        )
        assertEquals(listOf("1/4", "2/4", "3/4", "4/4"), all.map { it.counterText })
        assertFalse(all[0].opensButlerOnPetTap)
        assertFalse(all[1].opensButlerOnPetTap)
        assertTrue(all[2].opensButlerOnPetTap)
        assertFalse(all[3].opensButlerOnPetTap)
        assertEquals("Tuan 'Roxy' kamu sudah menghabiskan 1 jam 30 mnt untuk bekerja", all[3].message)
    }

    @Test
    fun `screen time tracker accumulates across sessions without double-counting and splits midnight rollover`() {
        val utc = ZoneId.of("UTC")
        var wallMs = Instant.parse("2026-12-11T23:45:00Z").toEpochMilli()
        var elapsedMs = 10_000L
        val storage = InMemoryScreenTimeStorage()
        val tracker = YggScreenTimeTracker(
            storage = storage,
            wallClockMs = { wallMs },
            elapsedClockMs = { elapsedMs },
            zoneIdProvider = { utc }
        )

        tracker.onForeground()
        elapsedMs += 5L * 60_000L
        wallMs += 5L * 60_000L
        assertEquals(5L * 60_000L, tracker.flushAndReadTodayMs())

        elapsedMs += 5L * 60_000L
        wallMs += 5L * 60_000L
        assertEquals(10L * 60_000L, tracker.onBackground())
        assertEquals("2026-12-11", storage.readDateIso())

        // Masuk foreground lagi pada 23:57 UTC (3 menit sebelum tengah malam)
        wallMs = Instant.parse("2026-12-11T23:57:00Z").toEpochMilli()
        elapsedMs += 2L * 60_000L
        tracker.onForeground()

        // Melewati tengah malam hingga 00:08 UTC pada 2026-12-12 (total 11 menit sesi, hanya 8 menit di hari baru)
        wallMs = Instant.parse("2026-12-12T00:08:00Z").toEpochMilli()
        elapsedMs += 11L * 60_000L
        val newDayTotal = tracker.flushAndReadTodayMs()
        assertEquals("2026-12-12", storage.readDateIso())
        assertEquals(8L * 60_000L, newDayTotal)

        // Lompatan negatif jam monotonic tidak boleh mengurangi akumulasi hari ini
        elapsedMs -= 60_000L
        assertEquals(8L * 60_000L, tracker.onBackground())
    }
}
