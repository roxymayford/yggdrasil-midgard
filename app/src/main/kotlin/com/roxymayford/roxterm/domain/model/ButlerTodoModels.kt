package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Tingkat prioritas tugas pada daftar To-Do & pengingat Butler kerajaan.
 */
@Serializable
enum class TodoPriority(val label: String, val shortBadge: String, val weight: Int) {
    LOW(label = "Rendah", shortBadge = "LOW", weight = 1),
    NORMAL(label = "Normal", shortBadge = "NRM", weight = 2),
    HIGH(label = "Tinggi", shortBadge = "HIGH", weight = 3)
}

/**
 * Siklus eksekusi tugas Butler, termasuk antrean & pemantauan status agen tmux.
 */
@Serializable
enum class ButlerTaskStatus(val label: String, val shortBadge: String) {
    TODO(label = "Siap", shortBadge = "TODO"),
    QUEUED(label = "Antre", shortBadge = "QUEUE"),
    IN_PROGRESS(label = "Dikerjakan", shortBadge = "RUN"),
    WAITING_APPROVAL(label = "Butuh Izin", shortBadge = "WAIT"),
    AWAITING_CONFIRM(label = "Selesai?", shortBadge = "CEK?"),
    DONE(label = "Selesai", shortBadge = "DONE")
}

/**
 * Ekspresi animasi dan suasana hati NPC Royal Butler berdasarkan progres tugas & streak pemain.
 */
enum class ButlerMood(val animName: String, val badgeText: String) {
    PROUD(animName = "celebrate", badgeText = "BANGGA"),
    ALERT(animName = "waiting_input", badgeText = "DARURAT"),
    DISAPPOINTED(animName = "disappointed", badgeText = "KECEWA"),
    BUSY(animName = "working", badgeText = "SIBUK"),
    CALM(animName = "idle", badgeText = "SIAGA")
}

/**
 * Filter tampilan daftar To-Do pada dialog Butler.
 */
enum class ButlerTodoFilter(val label: String) {
    ALL("Semua"),
    PENDING("Aktif"),
    REMINDERS("Reminder"),
    QUEUE("Antrean"),
    DONE("Selesai")
}

/**
 * Satu entri To-Do / reminder / tugas agen yang dikelola NPC Royal Butler dan disimpan secara lokal.
 */
@Immutable
@Serializable
data class ButlerTodoItem(
    val id: String,
    val title: String,
    val notes: String = "",
    val priority: TodoPriority = TodoPriority.NORMAL,
    val dueAtEpochMs: Long? = null,
    val completed: Boolean = false,
    val completedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = 0L,
    val linkedAgent: String? = null,
    val lastNotifiedDueAtMs: Long? = null,
    val taskStatus: ButlerTaskStatus = ButlerTaskStatus.TODO,
    val dispatchedAtEpochMs: Long? = null,
    val queuePosition: Int? = null,
    val agentObservedWorking: Boolean = false,
    val rewardClaimed: Boolean = false,
    val updatedAtEpochMs: Long = 0L
)

/**
 * Statistik progres gamifikasi (XP, Gems, Streak harian) untuk sistem hadiah Butler kerajaan.
 */
@Immutable
@Serializable
data class ButlerGamificationStats(
    val totalXp: Int = 0,
    val totalGems: Int = 0,
    val currentStreakDays: Int = 0,
    val bestStreakDays: Int = 0,
    val lastCompletionDateIso: String? = null,
    val totalCompletedEver: Int = 0,
    val lastCelebrationEpochMs: Long = 0L
)

/**
 * Progres level Butler yang diturunkan secara deterministik dari total XP pemain.
 */
@Immutable
data class ButlerLevelProgress(
    val level: Int,
    val rankTitle: String,
    val xpInCurrentLevel: Int,
    val xpForNextLevel: Int,
    val progressFraction: Float
)

/**
 * Rincian hadiah XP/Gems yang diberikan saat satu tugas diselesaikan untuk pertama kali.
 */
@Immutable
data class ButlerRewardGrant(
    val xpGained: Int = 0,
    val gemsGained: Int = 0,
    val streakDays: Int = 0,
    val leveledUp: Boolean = false,
    val newLevel: Int = 1,
    val newRankTitle: String = ""
)

/**
 * Hasil atomik penyelesaian tugas beserta pembaruan statistik gamifikasi & hadiah yang diterima.
 */
@Immutable
data class ButlerCompletionOutcome(
    val item: ButlerTodoItem,
    val stats: ButlerGamificationStats,
    val reward: ButlerRewardGrant
)

/**
 * Pengaturan jadwal notifikasi ringkasan harian (*Daily Briefing*) pagi oleh Butler.
 */
@Immutable
@Serializable
data class ButlerDailyBriefingSettings(
    val enabled: Boolean = true,
    val hour: Int = DEFAULT_BRIEFING_HOUR,
    val minute: Int = 0
) {
    companion object {
        const val DEFAULT_BRIEFING_HOUR = 8
    }
}

/**
 * Konten notifikasi ringkasan harian yang dirakit oleh Butler untuk ditampilkan di sistem Android.
 */
@Immutable
data class DailyBriefingPayload(
    val title: String,
    val body: String,
    val dueTodayCount: Int,
    val overdueCount: Int,
    val pendingCount: Int
)

/**
 * Ringkasan status tugas Butler untuk bubble dialog dunia, HUD, dan notifikasi.
 */
@Immutable
data class ButlerSummary(
    val pendingCount: Int = 0,
    val overdueCount: Int = 0,
    val completedCount: Int = 0,
    val nextDueItem: ButlerTodoItem? = null,
    val headlineText: String = "Semua beres, Tuan",
    val queuedCount: Int = 0,
    val activeAgentTaskCount: Int = 0,
    val agentAttentionCount: Int = 0,
    val mood: ButlerMood = ButlerMood.CALM,
    val level: Int = 1,
    val streakDays: Int = 0,
    val totalGems: Int = 0
)

/**
 * Logika murni JVM untuk pengurutan, pemfilteran, sanitasi, ringkasan, gamifikasi,
 * ringkasan harian, dan format waktu pengingat Butler tanpa ketergantungan framework Android.
 */
object ButlerTodoLogic {

    const val MAX_TITLE_LENGTH = 100
    const val MAX_NOTES_LENGTH = 400
    const val SNOOZE_15_MIN_MS = 15L * 60_000L
    const val QUICK_30_MIN_MS = 30L * 60_000L
    const val QUICK_1_HOUR_MS = 60L * 60_000L
    const val QUICK_3_HOURS_MS = 3L * 60L * 60_000L
    const val DEFAULT_MORNING_HOUR = 9
    const val XP_STEP_PER_LEVEL = 100
    const val CELEBRATION_WINDOW_MS = 20_000L
    const val DISAPPOINTED_OVERDUE_THRESHOLD = 3
    private const val MIN_BRIEFING_SCHEDULE_GAP_MS = 60_000L

    private val whitespaceRegex = Regex("\\s+")
    private val dateFormatter = DateTimeFormatter.ofPattern("dd MMM HH:mm", Locale.forLanguageTag("id-ID"))
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.forLanguageTag("id-ID"))

    /**
     * Membersihkan judul tugas satu baris dan membatasi panjang maksimal.
     */
    fun sanitizeTitle(raw: String): String {
        return raw
            .replace('\n', ' ')
            .replace('\r', ' ')
            .replace(whitespaceRegex, " ")
            .trim()
            .take(MAX_TITLE_LENGTH)
    }

    /**
     * Membersihkan catatan tambahan agar rapi dan tidak melewati batas panjang.
     */
    fun sanitizeNotes(raw: String): String {
        return raw.trim().take(MAX_NOTES_LENGTH)
    }

    /**
     * Menormalkan nama sesi agen opsional yang ditautkan ke tugas.
     */
    fun sanitizeLinkedAgent(raw: String?): String? {
        val clean = raw?.trim().orEmpty()
        return clean.ifEmpty { null }
    }

    /**
     * Mengembalikan `true` bila tugas belum selesai dan waktu pengingatnya sudah tiba atau terlewati.
     */
    fun isOverdue(item: ButlerTodoItem, nowEpochMs: Long): Boolean {
        val due = item.dueAtEpochMs ?: return false
        return !item.completed && due <= nowEpochMs
    }

    /**
     * Menentukan apakah tugas berhak memicu notifikasi pengingat baru pada [nowEpochMs].
     */
    fun needsReminderNotification(item: ButlerTodoItem, nowEpochMs: Long): Boolean {
        val due = item.dueAtEpochMs ?: return false
        if (item.completed || due > nowEpochMs) {
            return false
        }
        val notifiedAt = item.lastNotifiedDueAtMs ?: return true
        return notifiedAt < due
    }

    /**
     * Mengurutkan daftar tugas:
     * 1) Tugas yang butuh perhatian/konfirmasi agen (`WAITING_APPROVAL` / `AWAITING_CONFIRM`)
     * 2) Tugas aktif yang sudah jatuh tempo (prioritas tertinggi & terlama menunggu duluan)
     * 3) Tugas yang sedang dikerjakan agen (`IN_PROGRESS`) atau mengantre (`QUEUED`)
     * 4) Tugas aktif terjadwal berikutnya (waktu terdekat duluan)
     * 5) Tugas aktif tanpa jadwal (prioritas tertinggi duluan)
     * 6) Tugas selesai di bagian bawah (terbaru selesai duluan)
     */
    fun sortTodos(items: List<ButlerTodoItem>, nowEpochMs: Long): List<ButlerTodoItem> {
        return items.sortedWith(
            Comparator { a, b ->
                val groupA = sortBucket(a, nowEpochMs)
                val groupB = sortBucket(b, nowEpochMs)
                if (groupA != groupB) {
                    return@Comparator groupA.compareTo(groupB)
                }
                when (groupA) {
                    BUCKET_AGENT_ATTENTION -> {
                        val rankA = attentionSortRank(a.taskStatus)
                        val rankB = attentionSortRank(b.taskStatus)
                        if (rankA != rankB) {
                            rankA.compareTo(rankB)
                        } else {
                            val prioCmp = b.priority.weight.compareTo(a.priority.weight)
                            if (prioCmp != 0) prioCmp else a.createdAtEpochMs.compareTo(b.createdAtEpochMs)
                        }
                    }
                    BUCKET_OVERDUE -> {
                        val prioCmp = b.priority.weight.compareTo(a.priority.weight)
                        if (prioCmp != 0) prioCmp else (a.dueAtEpochMs ?: 0L).compareTo(b.dueAtEpochMs ?: 0L)
                    }
                    BUCKET_AGENT_RUNNING -> {
                        val rankA = if (a.taskStatus == ButlerTaskStatus.IN_PROGRESS) 0 else 1
                        val rankB = if (b.taskStatus == ButlerTaskStatus.IN_PROGRESS) 0 else 1
                        if (rankA != rankB) {
                            rankA.compareTo(rankB)
                        } else {
                            val posCmp = (a.queuePosition ?: Int.MAX_VALUE).compareTo(b.queuePosition ?: Int.MAX_VALUE)
                            if (posCmp != 0) posCmp else a.createdAtEpochMs.compareTo(b.createdAtEpochMs)
                        }
                    }
                    BUCKET_UPCOMING -> {
                        val dueCmp = (a.dueAtEpochMs ?: Long.MAX_VALUE).compareTo(b.dueAtEpochMs ?: Long.MAX_VALUE)
                        if (dueCmp != 0) dueCmp else b.priority.weight.compareTo(a.priority.weight)
                    }
                    BUCKET_UNSCHEDULED -> {
                        val prioCmp = b.priority.weight.compareTo(a.priority.weight)
                        if (prioCmp != 0) prioCmp else a.createdAtEpochMs.compareTo(b.createdAtEpochMs)
                    }
                    else -> {
                        val doneA = a.completedAtEpochMs ?: a.createdAtEpochMs
                        val doneB = b.completedAtEpochMs ?: b.createdAtEpochMs
                        doneB.compareTo(doneA)
                    }
                }
            }
        )
    }

    private fun attentionSortRank(status: ButlerTaskStatus): Int = when (status) {
        ButlerTaskStatus.WAITING_APPROVAL -> 0
        ButlerTaskStatus.AWAITING_CONFIRM -> 1
        else -> 2
    }

    private fun sortBucket(item: ButlerTodoItem, nowEpochMs: Long): Int = when {
        item.completed -> BUCKET_DONE
        item.taskStatus == ButlerTaskStatus.WAITING_APPROVAL ||
            item.taskStatus == ButlerTaskStatus.AWAITING_CONFIRM -> BUCKET_AGENT_ATTENTION
        isOverdue(item, nowEpochMs) -> BUCKET_OVERDUE
        item.taskStatus == ButlerTaskStatus.IN_PROGRESS ||
            item.taskStatus == ButlerTaskStatus.QUEUED -> BUCKET_AGENT_RUNNING
        item.dueAtEpochMs != null -> BUCKET_UPCOMING
        else -> BUCKET_UNSCHEDULED
    }

    /**
     * Menyaring daftar To-Do terurut sesuai tab [filter] yang dipilih user.
     */
    fun filterTodos(items: List<ButlerTodoItem>, filter: ButlerTodoFilter): List<ButlerTodoItem> {
        return when (filter) {
            ButlerTodoFilter.ALL -> items
            ButlerTodoFilter.PENDING -> items.filter { !it.completed }
            ButlerTodoFilter.REMINDERS -> items.filter { !it.completed && it.dueAtEpochMs != null }
            ButlerTodoFilter.QUEUE -> items.filter {
                !it.completed && (
                    it.taskStatus == ButlerTaskStatus.QUEUED ||
                        it.taskStatus == ButlerTaskStatus.IN_PROGRESS ||
                        it.taskStatus == ButlerTaskStatus.WAITING_APPROVAL ||
                        it.taskStatus == ButlerTaskStatus.AWAITING_CONFIRM
                    )
            }
            ButlerTodoFilter.DONE -> items.filter { it.completed }
        }
    }

    /**
     * Menghitung ringkasan status untuk speech bubble NPC Butler, animasi ekspresi, dan lencana menu.
     */
    fun summarize(
        items: List<ButlerTodoItem>,
        nowEpochMs: Long,
        stats: ButlerGamificationStats = ButlerGamificationStats()
    ): ButlerSummary {
        val pendingCount = items.count { !it.completed }
        val overdueCount = items.count { isOverdue(it, nowEpochMs) }
        val completedCount = items.count { it.completed }
        val queuedCount = items.count { !it.completed && it.taskStatus == ButlerTaskStatus.QUEUED }
        val activeAgentTaskCount = items.count {
            !it.completed && (
                it.taskStatus == ButlerTaskStatus.IN_PROGRESS ||
                    it.taskStatus == ButlerTaskStatus.WAITING_APPROVAL
                )
        }
        val waitingApprovalItem = items.firstOrNull {
            !it.completed && it.taskStatus == ButlerTaskStatus.WAITING_APPROVAL
        }
        val awaitingConfirmItem = items.firstOrNull {
            !it.completed && it.taskStatus == ButlerTaskStatus.AWAITING_CONFIRM
        }
        val agentAttentionCount = items.count {
            !it.completed && (
                it.taskStatus == ButlerTaskStatus.WAITING_APPROVAL ||
                    it.taskStatus == ButlerTaskStatus.AWAITING_CONFIRM
                )
        }

        val nextDue = items
            .asSequence()
            .filter { !it.completed && it.dueAtEpochMs != null }
            .minByOrNull { it.dueAtEpochMs ?: Long.MAX_VALUE }

        val mood = resolveMood(
            overdueCount = overdueCount,
            agentAttentionCount = agentAttentionCount,
            activeOrPendingCount = pendingCount,
            stats = stats,
            nowEpochMs = nowEpochMs
        )
        val levelInfo = computeLevelProgress(stats.totalXp)

        val nextDueTime = nextDue?.dueAtEpochMs
        val headlineText = when {
            waitingApprovalItem != null -> {
                val agent = waitingApprovalItem.linkedAgent ?: "agen"
                "@$agent butuh izin!"
            }
            awaitingConfirmItem != null -> {
                val agent = awaitingConfirmItem.linkedAgent ?: "agen"
                "@$agent selesai?"
            }
            overdueCount > 0 -> "$overdueCount jatuh tempo!"
            pendingCount > 0 && nextDueTime != null -> {
                "$pendingCount tugas · ${formatRelativeDueShort(nextDueTime, nowEpochMs)}"
            }
            activeAgentTaskCount > 0 && queuedCount > 0 -> {
                "$activeAgentTaskCount jalan · $queuedCount antre"
            }
            queuedCount > 0 -> "$pendingCount tugas · $queuedCount antre"
            pendingCount > 0 -> "$pendingCount tugas aktif"
            mood == ButlerMood.PROUD && stats.currentStreakDays > 0 -> {
                "Mantap! Streak ${stats.currentStreakDays}h!"
            }
            else -> "Semua beres, Tuan"
        }

        return ButlerSummary(
            pendingCount = pendingCount,
            overdueCount = overdueCount,
            completedCount = completedCount,
            nextDueItem = nextDue,
            headlineText = headlineText,
            queuedCount = queuedCount,
            activeAgentTaskCount = activeAgentTaskCount,
            agentAttentionCount = agentAttentionCount,
            mood = mood,
            level = levelInfo.level,
            streakDays = stats.currentStreakDays,
            totalGems = stats.totalGems
        )
    }

    /**
     * Menentukan suasana hati/ekspresi NPC Butler berdasarkan tugas terlambat, permintaan agen,
     * dan perayaan penyelesaian tugas terkini.
     */
    fun resolveMood(
        overdueCount: Int,
        agentAttentionCount: Int,
        activeOrPendingCount: Int,
        stats: ButlerGamificationStats,
        nowEpochMs: Long
    ): ButlerMood {
        if (overdueCount >= DISAPPOINTED_OVERDUE_THRESHOLD) {
            return ButlerMood.DISAPPOINTED
        }
        if (overdueCount > 0 || agentAttentionCount > 0) {
            return ButlerMood.ALERT
        }
        val recentlyCelebrated = stats.lastCelebrationEpochMs > 0L &&
            (nowEpochMs - stats.lastCelebrationEpochMs) in 0L..CELEBRATION_WINDOW_MS
        if (recentlyCelebrated || (activeOrPendingCount == 0 && stats.currentStreakDays >= 3 && stats.totalCompletedEver > 0)) {
            return ButlerMood.PROUD
        }
        if (activeOrPendingCount > 0) {
            return ButlerMood.BUSY
        }
        return ButlerMood.CALM
    }

    /**
     * Menghitung level dan gelar pangkat Butler dari total XP kumulatif.
     */
    fun computeLevelProgress(totalXp: Int): ButlerLevelProgress {
        var remaining = totalXp.coerceAtLeast(0)
        var level = 1
        while (remaining >= level * XP_STEP_PER_LEVEL) {
            remaining -= level * XP_STEP_PER_LEVEL
            level++
        }
        val required = level * XP_STEP_PER_LEVEL
        val fraction = (remaining.toFloat() / required.toFloat()).coerceIn(0f, 1f)
        val rankTitle = when {
            level >= 15 -> "Legenda Kerajaan"
            level >= 10 -> "Penasihat Agung"
            level >= 6 -> "Kepala Butler"
            level >= 3 -> "Pengurus Istana"
            else -> "Pelayan Baru"
        }
        return ButlerLevelProgress(
            level = level,
            rankTitle = rankTitle,
            xpInCurrentLevel = remaining,
            xpForNextLevel = required,
            progressFraction = fraction
        )
    }

    /**
     * Menghitung hadiah XP, Gems, dan pembaruan streak harian ketika tugas diselesaikan.
     * Menjaga idempotensi bila [item.rewardClaimed] sudah bernilai `true`.
     */
    fun applyCompletionReward(
        stats: ButlerGamificationStats,
        item: ButlerTodoItem,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Pair<ButlerGamificationStats, ButlerRewardGrant> {
        if (item.rewardClaimed) {
            return stats to ButlerRewardGrant()
        }

        val (baseXp, baseGems) = when (item.priority) {
            TodoPriority.LOW -> 10 to 2
            TodoPriority.NORMAL -> 25 to 5
            TodoPriority.HIGH -> 50 to 10
        }
        val onTime = item.dueAtEpochMs != null && nowEpochMs <= item.dueAtEpochMs
        val onTimeXp = if (onTime) 10 else 0
        val onTimeGems = if (onTime) 3 else 0

        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val prevDate = stats.lastCompletionDateIso?.let { raw ->
            runCatching { LocalDate.parse(raw) }.getOrNull()
        }
        val nextStreak = when {
            prevDate == null -> 1
            prevDate == today -> stats.currentStreakDays.coerceAtLeast(1)
            prevDate.plusDays(1) == today -> stats.currentStreakDays.coerceAtLeast(1) + 1
            prevDate.isAfter(today) -> stats.currentStreakDays.coerceAtLeast(1)
            else -> 1
        }
        val nextBestStreak = maxOf(stats.bestStreakDays, nextStreak)
        val streakBonusXp = if (nextStreak >= 3) 5 * minOf(nextStreak, 7) else 0
        val streakBonusGems = if (nextStreak >= 3) 2 else 0

        val xpGained = baseXp + onTimeXp + streakBonusXp
        val gemsGained = baseGems + onTimeGems + streakBonusGems

        val oldLevel = computeLevelProgress(stats.totalXp).level
        val newTotalXp = stats.totalXp + xpGained
        val newLevelInfo = computeLevelProgress(newTotalXp)
        val nextLastDateIso = if (prevDate != null && prevDate.isAfter(today)) {
            stats.lastCompletionDateIso
        } else {
            today.toString()
        }

        val updatedStats = stats.copy(
            totalXp = newTotalXp,
            totalGems = stats.totalGems + gemsGained,
            currentStreakDays = nextStreak,
            bestStreakDays = nextBestStreak,
            lastCompletionDateIso = nextLastDateIso,
            totalCompletedEver = stats.totalCompletedEver + 1,
            lastCelebrationEpochMs = nowEpochMs
        )
        val grant = ButlerRewardGrant(
            xpGained = xpGained,
            gemsGained = gemsGained,
            streakDays = nextStreak,
            leveledUp = newLevelInfo.level > oldLevel,
            newLevel = newLevelInfo.level,
            newRankTitle = newLevelInfo.rankTitle
        )
        return updatedStats to grant
    }

    /**
     * Menghitung selisih waktu tunggu (milidetik) menuju jadwal ringkasan harian berikutnya (`HH:mm`).
     */
    fun computeNextDailyBriefingDelayMs(
        nowEpochMs: Long,
        hour: Int,
        minute: Int,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val nowZoned = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        val todayTarget = nowZoned
            .toLocalDate()
            .atTime(safeHour, safeMinute)
            .atZone(zoneId)
        val todayTargetMs = todayTarget.toInstant().toEpochMilli()
        val targetMs = if (todayTargetMs >= nowEpochMs + MIN_BRIEFING_SCHEDULE_GAP_MS) {
            todayTargetMs
        } else {
            todayTarget.plusDays(1).toInstant().toEpochMilli()
        }
        return (targetMs - nowEpochMs).coerceAtLeast(MIN_BRIEFING_SCHEDULE_GAP_MS)
    }

    /**
     * Merakit teks notifikasi ringkasan harian (*Daily Briefing*) untuk pagi hari atau pratinjau manual.
     */
    fun buildDailyBriefing(
        items: List<ButlerTodoItem>,
        stats: ButlerGamificationStats,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): DailyBriefingPayload {
        val activeItems = items.filter { !it.completed }
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val overdueCount = activeItems.count { isOverdue(it, nowEpochMs) }
        val dueTodayCount = activeItems.count { item ->
            val due = item.dueAtEpochMs ?: return@count false
            if (due <= nowEpochMs) return@count false
            Instant.ofEpochMilli(due).atZone(zoneId).toLocalDate() == today
        }
        val queuedCount = activeItems.count { it.taskStatus == ButlerTaskStatus.QUEUED }
        val attentionCount = activeItems.count {
            it.taskStatus == ButlerTaskStatus.WAITING_APPROVAL ||
                it.taskStatus == ButlerTaskStatus.AWAITING_CONFIRM
        }
        val pendingCount = activeItems.size

        val title = when {
            overdueCount > 0 -> "Briefing Ratatoskr: $overdueCount tugas terlambat!"
            pendingCount > 0 -> "Briefing Ratatoskr: $pendingCount tugas hari ini"
            else -> "Briefing Ratatoskr: Jadwal kerajaan bersih"
        }

        val parts = mutableListOf<String>()
        if (pendingCount == 0) {
            parts.add("Tuan, belum ada tugas aktif hari ini. Istirahatlah sejenak atau tambah titah baru.")
        } else {
            parts.add("Tuan, ada $pendingCount tugas aktif")
            if (dueTodayCount > 0) parts.add("$dueTodayCount jatuh tempo hari ini")
            if (overdueCount > 0) parts.add("$overdueCount terlambat")
            if (queuedCount > 0) parts.add("$queuedCount antrean agent")
            if (attentionCount > 0) parts.add("$attentionCount menunggu respons agent")
        }
        val levelInfo = computeLevelProgress(stats.totalXp)
        val suffix = if (stats.currentStreakDays > 0) {
            " • Lv.${levelInfo.level} · Streak ${stats.currentStreakDays}h (${stats.totalGems} Gems)"
        } else {
            " • Lv.${levelInfo.level}"
        }
        val body = parts.joinToString(", ") + suffix

        return DailyBriefingPayload(
            title = title,
            body = body,
            dueTodayCount = dueTodayCount,
            overdueCount = overdueCount,
            pendingCount = pendingCount
        )
    }

    /**
     * Menghitung timestamp `Besok pukul 09:00` pada zona waktu aktif.
     */
    fun computeTomorrowMorningEpochMs(
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val nowZoned = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        val tomorrowNine = nowZoned
            .toLocalDate()
            .plusDays(1)
            .atTime(DEFAULT_MORNING_HOUR, 0)
            .atZone(zoneId)
        return tomorrowNine.toInstant().toEpochMilli()
    }

    /**
     * Memformat teks ringkas selisih waktu pengingat (contoh: `"15m lagi"`, `"1j 20m lagi"`, `"Telat 5m"`).
     */
    fun formatRelativeDueShort(dueAtEpochMs: Long, nowEpochMs: Long): String {
        val diffMs = dueAtEpochMs - nowEpochMs
        val totalMinutes = kotlin.math.abs(diffMs) / 60_000L
        val durationText = when {
            totalMinutes < 1L -> "<1m"
            totalMinutes < 60L -> "${totalMinutes}m"
            totalMinutes < 24L * 60L -> {
                val hours = totalMinutes / 60L
                val mins = totalMinutes % 60L
                if (mins == 0L) "${hours}j" else "${hours}j ${mins}m"
            }
            else -> "${totalMinutes / (24L * 60L)}h"
        }
        return if (diffMs <= 0L) {
            if (totalMinutes < 1L) "Jatuh tempo!" else "Telat $durationText"
        } else {
            "$durationText lagi"
        }
    }

    /**
     * Memformat label jadwal lengkap yang ramah dibaca pada kartu To-Do & dialog editor.
     */
    fun formatDueLabel(
        dueAtEpochMs: Long,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val nowDate = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val dueZoned = Instant.ofEpochMilli(dueAtEpochMs).atZone(zoneId)
        val dueDate = dueZoned.toLocalDate()
        val clock = timeFormatter.format(dueZoned)
        val datePrefix = when (dueDate) {
            nowDate -> "Hari ini $clock"
            nowDate.plusDays(1) -> "Besok $clock"
            nowDate.minusDays(1) -> "Kemarin $clock"
            else -> dateFormatter.format(dueZoned)
        }
        return "$datePrefix (${formatRelativeDueShort(dueAtEpochMs, nowEpochMs)})"
    }

    /**
     * Menyusun teks instruksi siap-kirim ke sesi tmux agent bila tugas ditautkan ke agent tertentu.
     */
    fun resolveAgentPrompt(item: ButlerTodoItem): String {
        val cleanTitle = sanitizeTitle(item.title)
        val cleanNotes = sanitizeNotes(item.notes)
        return if (cleanNotes.isNotBlank()) {
            "$cleanTitle: $cleanNotes"
        } else {
            cleanTitle
        }
    }

    private const val BUCKET_AGENT_ATTENTION = 0
    private const val BUCKET_OVERDUE = 1
    private const val BUCKET_AGENT_RUNNING = 2
    private const val BUCKET_UPCOMING = 3
    private const val BUCKET_UNSCHEDULED = 4
    private const val BUCKET_DONE = 5
}
