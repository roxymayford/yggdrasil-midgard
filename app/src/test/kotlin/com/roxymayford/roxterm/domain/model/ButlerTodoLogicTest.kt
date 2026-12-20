package com.roxymayford.roxterm.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class ButlerTodoLogicTest {

    @Test
    fun `sanitizeTitle, sanitizeNotes, and sanitizeLinkedAgent normalize whitespace and limits`() {
        val cleanTitle = ButlerTodoLogic.sanitizeTitle("  Periksa\nlog\t  deploy  backend  ")
        assertEquals("Periksa log deploy backend", cleanTitle)

        val longTitle = ButlerTodoLogic.sanitizeTitle("x".repeat(ButlerTodoLogic.MAX_TITLE_LENGTH + 25))
        assertEquals(ButlerTodoLogic.MAX_TITLE_LENGTH, longTitle.length)

        val cleanNotes = ButlerTodoLogic.sanitizeNotes("  catatan penting  ")
        assertEquals("catatan penting", cleanNotes)

        assertNull(ButlerTodoLogic.sanitizeLinkedAgent("   "))
        assertEquals("claude-1", ButlerTodoLogic.sanitizeLinkedAgent(" claude-1 "))
    }

    @Test
    fun `isOverdue and needsReminderNotification prevent duplicate firing and re-arm on snooze`() {
        val dueAt = 1_000_000L
        val item = ButlerTodoItem(
            id = "todo-1",
            title = "Cek PR",
            dueAtEpochMs = dueAt
        )

        assertFalse(ButlerTodoLogic.isOverdue(item, dueAt - 1L))
        assertTrue(ButlerTodoLogic.isOverdue(item, dueAt))
        assertFalse(ButlerTodoLogic.needsReminderNotification(item, dueAt - 1L))
        assertTrue(ButlerTodoLogic.needsReminderNotification(item, dueAt))

        val notified = item.copy(lastNotifiedDueAtMs = dueAt + 5_000L)
        assertFalse(ButlerTodoLogic.needsReminderNotification(notified, dueAt + 10_000L))

        val snoozed = notified.copy(
            dueAtEpochMs = dueAt + ButlerTodoLogic.SNOOZE_15_MIN_MS,
            lastNotifiedDueAtMs = null
        )
        assertTrue(
            ButlerTodoLogic.needsReminderNotification(
                snoozed,
                dueAt + ButlerTodoLogic.SNOOZE_15_MIN_MS
            )
        )

        val completed = item.copy(completed = true, completedAtEpochMs = dueAt)
        assertFalse(ButlerTodoLogic.isOverdue(completed, dueAt + 1_000L))
        assertFalse(ButlerTodoLogic.needsReminderNotification(completed, dueAt + 1_000L))
    }

    @Test
    fun `sortTodos orders overdue first, then upcoming due, unscheduled by priority desc, and done last`() {
        val now = 10_000_000L
        val doneRecent = ButlerTodoItem(
            id = "done-new",
            title = "Selesai baru",
            completed = true,
            completedAtEpochMs = now - 1_000L
        )
        val doneOld = ButlerTodoItem(
            id = "done-old",
            title = "Selesai lama",
            completed = true,
            completedAtEpochMs = now - 5_000L
        )
        val unscheduledLow = ButlerTodoItem(
            id = "unsch-low",
            title = "Rapikan file",
            priority = TodoPriority.LOW,
            createdAtEpochMs = 1L
        )
        val unscheduledHigh = ButlerTodoItem(
            id = "unsch-high",
            title = "Audit SSH key",
            priority = TodoPriority.HIGH,
            createdAtEpochMs = 2L
        )
        val upcomingSoon = ButlerTodoItem(
            id = "up-soon",
            title = "Restart vite",
            dueAtEpochMs = now + 60_000L
        )
        val upcomingLater = ButlerTodoItem(
            id = "up-later",
            title = "Backup DB",
            dueAtEpochMs = now + 300_000L
        )
        val overdueHigh = ButlerTodoItem(
            id = "over-high",
            title = "Approve migrasi",
            priority = TodoPriority.HIGH,
            dueAtEpochMs = now - 30_000L
        )
        val overdueNormal = ButlerTodoItem(
            id = "over-norm",
            title = "Baca error log",
            priority = TodoPriority.NORMAL,
            dueAtEpochMs = now - 90_000L
        )

        val sorted = ButlerTodoLogic.sortTodos(
            items = listOf(
                doneOld,
                unscheduledLow,
                upcomingLater,
                overdueNormal,
                doneRecent,
                unscheduledHigh,
                overdueHigh,
                upcomingSoon
            ),
            nowEpochMs = now
        )

        assertEquals(
            listOf(
                "over-high",
                "over-norm",
                "up-soon",
                "up-later",
                "unsch-high",
                "unsch-low",
                "done-new",
                "done-old"
            ),
            sorted.map { it.id }
        )
    }

    @Test
    fun `filterTodos and summarize produce expected subsets and headline strings`() {
        val now = 5_000_000L
        val overdue = ButlerTodoItem(id = "1", title = "A", dueAtEpochMs = now - 120_000L)
        val upcoming = ButlerTodoItem(id = "2", title = "B", dueAtEpochMs = now + 900_000L)
        val plain = ButlerTodoItem(id = "3", title = "C")
        val done = ButlerTodoItem(id = "4", title = "D", completed = true, completedAtEpochMs = now)
        val items = listOf(overdue, upcoming, plain, done)

        assertEquals(4, ButlerTodoLogic.filterTodos(items, ButlerTodoFilter.ALL).size)
        assertEquals(setOf("1", "2", "3"), ButlerTodoLogic.filterTodos(items, ButlerTodoFilter.PENDING).map { it.id }.toSet())
        assertEquals(setOf("1", "2"), ButlerTodoLogic.filterTodos(items, ButlerTodoFilter.REMINDERS).map { it.id }.toSet())
        assertEquals(listOf("4"), ButlerTodoLogic.filterTodos(items, ButlerTodoFilter.DONE).map { it.id })

        val overdueSummary = ButlerTodoLogic.summarize(items, now)
        assertEquals(3, overdueSummary.pendingCount)
        assertEquals(1, overdueSummary.overdueCount)
        assertEquals(1, overdueSummary.completedCount)
        assertEquals("1 jatuh tempo!", overdueSummary.headlineText)

        val scheduledSummary = ButlerTodoLogic.summarize(listOf(upcoming, plain, done), now)
        assertEquals(2, scheduledSummary.pendingCount)
        assertEquals(0, scheduledSummary.overdueCount)
        assertEquals("2 tugas · 15m lagi", scheduledSummary.headlineText)

        val unscheduledSummary = ButlerTodoLogic.summarize(listOf(plain), now)
        assertEquals("1 tugas aktif", unscheduledSummary.headlineText)

        val emptySummary = ButlerTodoLogic.summarize(listOf(done), now)
        assertEquals("Semua beres, Tuan", emptySummary.headlineText)
    }

    @Test
    fun `computeTomorrowMorningEpochMs schedules next calendar day at 09_00`() {
        val utc = ZoneId.of("UTC")
        val seedMs = Instant.parse("2026-11-22T22:15:30Z").toEpochMilli()
        val tomorrowNineMs = ButlerTodoLogic.computeTomorrowMorningEpochMs(seedMs, utc)
        val zoned = ZonedDateTime.ofInstant(Instant.ofEpochMilli(tomorrowNineMs), utc)

        assertEquals(2026, zoned.year)
        assertEquals(11, zoned.monthValue)
        assertEquals(23, zoned.dayOfMonth)
        assertEquals(9, zoned.hour)
        assertEquals(0, zoned.minute)
    }

    @Test
    fun `formatRelativeDueShort, formatDueLabel, and resolveAgentPrompt handle edge cases`() {
        val utc = ZoneId.of("UTC")
        val now = Instant.parse("2026-11-22T10:00:00Z").toEpochMilli()

        assertEquals("30m lagi", ButlerTodoLogic.formatRelativeDueShort(now + 1_800_000L, now))
        assertEquals("1j 20m lagi", ButlerTodoLogic.formatRelativeDueShort(now + 4_800_000L, now))
        assertEquals("Telat 5m", ButlerTodoLogic.formatRelativeDueShort(now - 300_000L, now))
        assertTrue(ButlerTodoLogic.formatDueLabel(now + 1_800_000L, now, utc).startsWith("Hari ini "))

        val withoutNotes = ButlerTodoItem(id = "x", title = "Run tests")
        val withNotes = ButlerTodoItem(id = "y", title = "Run tests", notes = "focus on Butler")
        assertEquals("Run tests", ButlerTodoLogic.resolveAgentPrompt(withoutNotes))
        assertEquals("Run tests: focus on Butler", ButlerTodoLogic.resolveAgentPrompt(withNotes))
    }

    @Test
    fun `applyCompletionReward grants XP, Gems, streak progression, level up, and prevents duplicate claims`() {
        val utc = ZoneId.of("UTC")
        val day1 = Instant.parse("2026-11-20T08:00:00Z").toEpochMilli()
        val day2 = Instant.parse("2026-11-21T08:00:00Z").toEpochMilli()
        val day3 = Instant.parse("2026-11-22T08:00:00Z").toEpochMilli()

        val highOnTime = ButlerTodoItem(
            id = "h1",
            title = "Deploy patch",
            priority = TodoPriority.HIGH,
            dueAtEpochMs = day1 + 60_000L
        )
        val (s1, r1) = ButlerTodoLogic.applyCompletionReward(ButlerGamificationStats(), highOnTime, day1, utc)
        assertEquals(60, r1.xpGained)
        assertEquals(13, r1.gemsGained)
        assertEquals(1, r1.streakDays)
        assertEquals(1, s1.currentStreakDays)

        val normalTask = ButlerTodoItem(id = "n1", title = "Review diff", priority = TodoPriority.NORMAL)
        val (s2, r2) = ButlerTodoLogic.applyCompletionReward(s1, normalTask, day2, utc)
        assertEquals(25, r2.xpGained)
        assertEquals(5, r2.gemsGained)
        assertEquals(2, r2.streakDays)

        val highTaskDay3 = ButlerTodoItem(id = "h2", title = "Audit key", priority = TodoPriority.HIGH)
        val (s3, r3) = ButlerTodoLogic.applyCompletionReward(s2, highTaskDay3, day3, utc)
        assertEquals(3, r3.streakDays)
        assertEquals(50 + 15, r3.xpGained)
        assertEquals(10 + 2, r3.gemsGained)
        assertTrue(r3.leveledUp)
        assertEquals(2, r3.newLevel)
        assertEquals(3, s3.bestStreakDays)

        val claimedItem = highOnTime.copy(rewardClaimed = true)
        val (sSame, rZero) = ButlerTodoLogic.applyCompletionReward(s3, claimedItem, day3, utc)
        assertEquals(0, rZero.xpGained)
        assertEquals(0, rZero.gemsGained)
        assertEquals(s3, sSame)
    }

    @Test
    fun `resolveMood, sortTodos agent buckets, and QUEUE filter behave deterministically`() {
        val now = 1_000_000L
        val waitingApproval = ButlerTodoItem(
            id = "wait",
            title = "Approve migration",
            linkedAgent = "sloth",
            taskStatus = ButlerTaskStatus.WAITING_APPROVAL
        )
        val awaitingConfirm = ButlerTodoItem(
            id = "confirm",
            title = "Run suite",
            linkedAgent = "greed",
            taskStatus = ButlerTaskStatus.AWAITING_CONFIRM
        )
        val inProgress = ButlerTodoItem(
            id = "run",
            title = "Refactor API",
            linkedAgent = "sloth",
            taskStatus = ButlerTaskStatus.IN_PROGRESS
        )
        val queued2 = ButlerTodoItem(
            id = "q2",
            title = "Second queued",
            linkedAgent = "sloth",
            taskStatus = ButlerTaskStatus.QUEUED,
            queuePosition = 2
        )
        val queued1 = ButlerTodoItem(
            id = "q1",
            title = "First queued",
            linkedAgent = "sloth",
            taskStatus = ButlerTaskStatus.QUEUED,
            queuePosition = 1
        )

        val sorted = ButlerTodoLogic.sortTodos(
            listOf(queued2, inProgress, awaitingConfirm, queued1, waitingApproval),
            now
        )
        assertEquals(listOf("wait", "confirm", "run", "q1", "q2"), sorted.map { it.id })
        assertEquals(5, ButlerTodoLogic.filterTodos(sorted, ButlerTodoFilter.QUEUE).size)

        assertEquals(
            ButlerMood.DISAPPOINTED,
            ButlerTodoLogic.resolveMood(3, 0, 3, ButlerGamificationStats(), now)
        )
        assertEquals(
            ButlerMood.ALERT,
            ButlerTodoLogic.resolveMood(1, 0, 1, ButlerGamificationStats(), now)
        )
        assertEquals(
            ButlerMood.PROUD,
            ButlerTodoLogic.resolveMood(
                0,
                0,
                1,
                ButlerGamificationStats(lastCelebrationEpochMs = now - 5_000L),
                now
            )
        )
        assertEquals(
            ButlerMood.BUSY,
            ButlerTodoLogic.resolveMood(0, 0, 2, ButlerGamificationStats(), now)
        )
        assertEquals(
            ButlerMood.CALM,
            ButlerTodoLogic.resolveMood(0, 0, 0, ButlerGamificationStats(), now)
        )
    }

    @Test
    fun `computeNextDailyBriefingDelayMs and buildDailyBriefing schedule and summarize accurately`() {
        val utc = ZoneId.of("UTC")
        val beforeEight = Instant.parse("2026-11-22T06:30:00Z").toEpochMilli()
        val delaySameDay = ButlerTodoLogic.computeNextDailyBriefingDelayMs(beforeEight, 8, 0, utc)
        assertEquals(90L * 60_000L, delaySameDay)

        val afterEight = Instant.parse("2026-11-22T09:00:00Z").toEpochMilli()
        val delayNextDay = ButlerTodoLogic.computeNextDailyBriefingDelayMs(afterEight, 8, 0, utc)
        assertEquals(23L * 60L * 60_000L, delayNextDay)

        val items = listOf(
            ButlerTodoItem(id = "1", title = "Telat", dueAtEpochMs = beforeEight - 60_000L),
            ButlerTodoItem(id = "2", title = "Hari ini", dueAtEpochMs = beforeEight + 3_600_000L),
            ButlerTodoItem(
                id = "3",
                title = "Antre",
                linkedAgent = "sloth",
                taskStatus = ButlerTaskStatus.QUEUED,
                queuePosition = 1
            )
        )
        val payload = ButlerTodoLogic.buildDailyBriefing(
            items = items,
            stats = ButlerGamificationStats(totalXp = 150, totalGems = 20, currentStreakDays = 4),
            nowEpochMs = beforeEight,
            zoneId = utc
        )
        assertEquals(1, payload.overdueCount)
        assertEquals(1, payload.dueTodayCount)
        assertEquals(3, payload.pendingCount)
        assertTrue(payload.title.contains("1 tugas terlambat"))
        assertTrue(payload.body.contains("Streak 4h"))
        assertTrue(payload.body.contains("20 Gems"))
    }
}
