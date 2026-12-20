package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlin.random.Random

/**
 * Pasangan skin dan varian palet hasil pengacakan saat pengguna menambahkan bot baru.
 */
@Immutable
data class BotAppearance(
    val skin: CharacterSkin,
    val paletteVariant: PaletteVariant
)

/**
 * Pemilih acak penampilan bot (`skin` + `paletteVariant`) dari seluruh karakter bot yang tersedia,
 * memprioritaskan karakter yang belum/jarang dipakai di ruangan serta menghindari pengulangan berturut-turut.
 */
object BotAppearanceRandomizer {

    /** Seluruh skin bot agen yang tersedia (tidak termasuk skin pemain utama [CharacterSkin.DEVIL]). */
    val botSkins: List<CharacterSkin> = listOf(
        CharacterSkin.ENGINEER,
        CharacterSkin.CYBORG,
        CharacterSkin.COMMANDER,
        CharacterSkin.GLUTTONY,
        CharacterSkin.WRATH,
        CharacterSkin.ENVY,
        CharacterSkin.LUST,
        CharacterSkin.PRIDE
    )

    /**
     * Memilih `(skin, paletteVariant)` acak untuk bot baru berdasarkan daftar roster saat ini
     * dan pilihan terakhir [previousSkin] agar tiap penambahan terasa bervariasi.
     */
    fun pickRandomAppearance(
        existingRoster: List<AgentRosterEntry>,
        previousSkin: CharacterSkin? = null,
        random: Random = Random.Default
    ): BotAppearance {
        val counts = HashMap<CharacterSkin, Int>(botSkins.size)
        for (skin in botSkins) {
            counts[skin] = 0
        }
        for (entry in existingRoster) {
            if (entry.assignedSkin in counts) {
                counts[entry.assignedSkin] = counts.getValue(entry.assignedSkin) + 1
            }
        }
        val minCount = counts.values.minOrNull() ?: 0
        val leastUsed = botSkins.filter { counts.getValue(it) == minCount }

        val candidates = when {
            previousSkin != null && leastUsed.size > 1 -> leastUsed.filter { it != previousSkin }
            previousSkin != null && leastUsed.size == 1 && leastUsed.single() == previousSkin ->
                botSkins.filter { it != previousSkin }
            else -> leastUsed
        }
        val chosenSkin = candidates[random.nextInt(candidates.size)]

        val chosenVariant = when (random.nextInt(4)) {
            0, 1 -> PaletteVariant.DEFAULT
            2 -> PaletteVariant.CYBER_ENVY
            else -> PaletteVariant.CRIMSON_WRATH
        }
        return BotAppearance(skin = chosenSkin, paletteVariant = chosenVariant)
    }

    /**
     * Mengembalikan nama sesi dasar yang cocok dengan [skin] saat slot atau dialog belum memberi nama khusus.
     */
    fun defaultSessionBaseName(skin: CharacterSkin): String = when (skin) {
        CharacterSkin.DEVIL -> "agent"
        CharacterSkin.ENGINEER -> "sloth-agent"
        CharacterSkin.CYBORG -> "greed-agent"
        CharacterSkin.COMMANDER -> "commander"
        CharacterSkin.GLUTTONY -> "gluttony-agent"
        CharacterSkin.WRATH -> "wrath-agent"
        CharacterSkin.ENVY -> "envy-agent"
        CharacterSkin.LUST -> "lust-agent"
        CharacterSkin.PRIDE -> "pride-agent"
    }
}
