package com.roxymayford.roxterm.widget

import androidx.compose.runtime.Immutable

/**
 * Empat mode pesan bergilir pada gelembung bicara pet Ratatoskr di widget home screen 2x2.
 */
enum class RatatoskrBubbleSlide(val index: Int) {
    ACTIVE_AGENTS(0),
    WORKING_AGENTS(1),
    PENDING_TASKS(2),
    SCREEN_TIME(3);

    /**
     * Mengembalikan slide berikutnya secara siklis (`0 -> 1 -> 2 -> 3 -> 0`).
     */
    fun next(): RatatoskrBubbleSlide = fromIndex(index + 1)

    companion object {
        /**
         * Memetakan indeks bulat apa pun (termasuk negatif/wrap) ke [RatatoskrBubbleSlide] yang valid.
         */
        fun fromIndex(raw: Int): RatatoskrBubbleSlide {
            val count = entries.size
            val normalized = ((raw % count) + count) % count
            return entries[normalized]
        }
    }
}

/**
 * Ekspresi visual sprite pet Ratatoskr pada widget home screen.
 */
enum class RatatoskrPetMood {
    CALM,
    WORKING,
    ALERT,
    PROUD,
    TIRED
}

/**
 * Snapshot state persisten untuk widget home screen 2x2 Ratatoskr.
 */
@Immutable
data class RatatoskrWidgetSnapshot(
    val userName: String = DEFAULT_USER_NAME,
    val activeAgentCount: Int = 0,
    val workingAgentCount: Int = 0,
    val pendingTaskCount: Int = 0,
    val overdueTaskCount: Int = 0,
    val todayScreenTimeMs: Long = 0L,
    val isSshConnected: Boolean = false,
    val butlerLevel: Int = 1,
    val slideIndex: Int = 0,
    val updatedAtEpochMs: Long = 0L
) {
    companion object {
        const val DEFAULT_USER_NAME = "ygg"
    }
}

/**
 * Konten siap-render untuk satu slide bubble widget Ratatoskr beserta mood pet pendampingnya.
 */
@Immutable
data class RatatoskrBubbleContent(
    val slide: RatatoskrBubbleSlide,
    val badgeLabel: String,
    val message: String,
    val counterText: String,
    val petMood: RatatoskrPetMood,
    val opensButlerOnPetTap: Boolean
)

/**
 * Pemformat teks dan logika pemilihan ekspresi pet murni JVM untuk widget Ratatoskr 2x2.
 */
object RatatoskrWidgetFormatter {

    const val TIRED_WORK_THRESHOLD_MS = 6L * 60L * 60L * 1000L
    const val PROUD_WORK_THRESHOLD_MS = 30L * 60L * 1000L

    /**
     * Memformat durasi pemakaian YGG harian dalam Bahasa Indonesia yang ringkas
     * (contoh: `"< 1 menit"`, `"35 menit"`, `"1 jam"`, `"2 jam 7 mnt"`).
     */
    fun formatWorkDuration(durationMs: Long): String {
        val safeMs = durationMs.coerceAtLeast(0L)
        val totalMinutes = safeMs / 60_000L
        return when {
            totalMinutes < 1L -> "< 1 menit"
            totalMinutes < 60L -> "$totalMinutes menit"
            else -> {
                val hours = totalMinutes / 60L
                val remMinutes = totalMinutes % 60L
                if (remMinutes == 0L) {
                    "$hours jam"
                } else {
                    "$hours jam $remMinutes mnt"
                }
            }
        }
    }

    /**
     * Merakit konten bubble dan mood pet Ratatoskr untuk slide aktif dalam [snapshot].
     */
    fun buildBubble(snapshot: RatatoskrWidgetSnapshot): RatatoskrBubbleContent {
        val slide = RatatoskrBubbleSlide.fromIndex(snapshot.slideIndex)
        val user = snapshot.userName.trim().ifEmpty { RatatoskrWidgetSnapshot.DEFAULT_USER_NAME }
        val active = snapshot.activeAgentCount.coerceAtLeast(0)
        val working = snapshot.workingAgentCount.coerceAtLeast(0)
        val pending = snapshot.pendingTaskCount.coerceAtLeast(0)
        val overdue = snapshot.overdueTaskCount.coerceAtLeast(0)
        val counterText = "${slide.index + 1}/${RatatoskrBubbleSlide.entries.size}"

        return when (slide) {
            RatatoskrBubbleSlide.ACTIVE_AGENTS -> {
                val message = when {
                    active > 0 -> "Tuan $user, ada $active agent aktif sekarang!"
                    !snapshot.isSshConnected -> "Tuan $user, SSH offline — 0 agent aktif."
                    else -> "Tuan $user, belum ada agent aktif saat ini."
                }
                RatatoskrBubbleContent(
                    slide = slide,
                    badgeLabel = "AGENT AKTIF",
                    message = message,
                    counterText = counterText,
                    petMood = if (active > 0) RatatoskrPetMood.PROUD else RatatoskrPetMood.CALM,
                    opensButlerOnPetTap = false
                )
            }
            RatatoskrBubbleSlide.WORKING_AGENTS -> {
                val message = when {
                    working > 0 -> "Ada $working agent lagi work, Tuan $user!"
                    active > 0 -> "0 agent work ($active siap siaga), Tuan $user."
                    else -> "Belum ada agent yang lagi work, Tuan $user."
                }
                RatatoskrBubbleContent(
                    slide = slide,
                    badgeLabel = "AGENT WORK",
                    message = message,
                    counterText = counterText,
                    petMood = if (working > 0) RatatoskrPetMood.WORKING else RatatoskrPetMood.CALM,
                    opensButlerOnPetTap = false
                )
            }
            RatatoskrBubbleSlide.PENDING_TASKS -> {
                val message = when {
                    overdue > 0 -> "$pending task belum selesai ($overdue telat!), Tuan!"
                    pending > 0 -> "Masih ada $pending task belum selesai, Tuan $user!"
                    else -> "Semua task sudah selesai, Tuan $user!"
                }
                val mood = when {
                    overdue > 0 -> RatatoskrPetMood.ALERT
                    pending > 0 -> RatatoskrPetMood.WORKING
                    else -> RatatoskrPetMood.PROUD
                }
                RatatoskrBubbleContent(
                    slide = slide,
                    badgeLabel = "TASK BELUM SELESAI",
                    message = message,
                    counterText = counterText,
                    petMood = mood,
                    opensButlerOnPetTap = true
                )
            }
            RatatoskrBubbleSlide.SCREEN_TIME -> {
                val durationLabel = formatWorkDuration(snapshot.todayScreenTimeMs)
                val mood = when {
                    snapshot.todayScreenTimeMs >= TIRED_WORK_THRESHOLD_MS -> RatatoskrPetMood.TIRED
                    snapshot.todayScreenTimeMs >= PROUD_WORK_THRESHOLD_MS -> RatatoskrPetMood.PROUD
                    else -> RatatoskrPetMood.CALM
                }
                RatatoskrBubbleContent(
                    slide = slide,
                    badgeLabel = "SCREENTIME YGG",
                    message = "Tuan '$user' kamu sudah menghabiskan $durationLabel untuk bekerja",
                    counterText = counterText,
                    petMood = mood,
                    opensButlerOnPetTap = false
                )
            }
        }
    }

    /**
     * Merakit keempat slide bubble secara berurutan untuk komponen `<ViewFlipper>` otomatis.
     */
    fun buildAllBubbles(snapshot: RatatoskrWidgetSnapshot): List<RatatoskrBubbleContent> {
        return RatatoskrBubbleSlide.entries.map { slide ->
            buildBubble(snapshot.copy(slideIndex = slide.index))
        }
    }
}
