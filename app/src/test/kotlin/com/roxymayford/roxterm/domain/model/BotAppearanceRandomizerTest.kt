package com.roxymayford.roxterm.domain.model

import com.roxymayford.roxterm.ui.world.WorldMovementMath
import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit test JUnit 5 untuk [BotAppearanceRandomizer]:
 * memastikan pengacakan bot mencakup seluruh 8 skin bot (termasuk [CharacterSkin.GLUTTONY],
 * [CharacterSkin.WRATH], [CharacterSkin.ENVY], [CharacterSkin.LUST], dan [CharacterSkin.PRIDE]),
 * memprioritaskan skin yang belum dipakai, variasi palet, serta menghindari pengulangan skin
 * berturut-turut.
 */
class BotAppearanceRandomizerTest {

    @Test
    fun `random rolls span all 8 bot skins including envy lust and pride and never pick devil`() {
        val rng = Random(42)
        val seenSkins = HashSet<CharacterSkin>()
        val seenVariants = HashSet<PaletteVariant>()

        repeat(120) {
            val pick = BotAppearanceRandomizer.pickRandomAppearance(
                existingRoster = emptyList(),
                previousSkin = null,
                random = rng
            )
            seenSkins.add(pick.skin)
            seenVariants.add(pick.paletteVariant)
            assertFalse(pick.skin == CharacterSkin.DEVIL, "Skin pemain DEVIL tidak boleh dipilih otomatis untuk bot")
        }

        assertEquals(
            setOf(
                CharacterSkin.ENGINEER,
                CharacterSkin.CYBORG,
                CharacterSkin.COMMANDER,
                CharacterSkin.GLUTTONY,
                CharacterSkin.WRATH,
                CharacterSkin.ENVY,
                CharacterSkin.LUST,
                CharacterSkin.PRIDE
            ),
            seenSkins
        )
        assertEquals(
            setOf(PaletteVariant.DEFAULT, PaletteVariant.CYBER_ENVY, PaletteVariant.CRIMSON_WRATH),
            seenVariants
        )
    }

    @Test
    fun `prefers least-used skins before repeating already placed skins`() {
        val rosterWithThreeBots = listOf(
            AgentRosterEntry(sessionName = "a", assignedSkin = CharacterSkin.ENGINEER),
            AgentRosterEntry(sessionName = "b", assignedSkin = CharacterSkin.CYBORG),
            AgentRosterEntry(sessionName = "c", assignedSkin = CharacterSkin.COMMANDER)
        )
        val rng = Random(7)
        repeat(20) {
            val pick = BotAppearanceRandomizer.pickRandomAppearance(
                existingRoster = rosterWithThreeBots,
                previousSkin = null,
                random = rng
            )
            assertTrue(
                pick.skin in setOf(
                    CharacterSkin.GLUTTONY,
                    CharacterSkin.WRATH,
                    CharacterSkin.ENVY,
                    CharacterSkin.LUST,
                    CharacterSkin.PRIDE
                ),
                "Ketika ENGINEER/CYBORG/COMMANDER sudah dipakai, harus memilih sin bot yang belum dipakai (dapat ${pick.skin})"
            )
        }
    }

    @Test
    fun `avoids repeating previousSkin on consecutive rolls`() {
        val rng = Random(99)
        var prev: CharacterSkin? = null
        repeat(20) {
            val pick = BotAppearanceRandomizer.pickRandomAppearance(
                existingRoster = emptyList(),
                previousSkin = prev,
                random = rng
            )
            if (prev != null) {
                assertNotEquals(prev, pick.skin, "Skin berturut-turut tidak boleh sama")
            }
            prev = pick.skin
        }
    }

    @Test
    fun `defaultSessionBaseName returns valid tmux session names for every skin`() {
        for (skin in CharacterSkin.entries) {
            val base = BotAppearanceRandomizer.defaultSessionBaseName(skin)
            assertTrue(WorldMovementMath.isValidSessionName(base), "Nama sesi dasar $base untuk $skin harus valid")
        }
    }
}
