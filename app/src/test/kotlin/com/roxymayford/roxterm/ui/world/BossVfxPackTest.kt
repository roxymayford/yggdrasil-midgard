package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.domain.model.FishingBaitType
import com.roxymayford.roxterm.domain.model.FishingRodTier
import com.roxymayford.roxterm.ui.world.render.hd.KrakenBossRenderer
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit JUnit 5 untuk integrasi Boss VFX SAGA & MITOS:
 * - Memastikan seluruh 15 strip PNG & manifest `assets/fx/boss_vfx/boss_vfx.json` tersedia lengkap.
 * - Memastikan animasi VFX Boss baru aktif **setelah 16-frame animasi intro (`2160 ms`) selesai**
 *   atau saat pertarungan (`FIGHTING`) dimulai, sehingga intro 16-frame tampil bersih tanpa tertutup.
 */
class BossVfxPackTest {

    private fun resolveProjectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return when {
            File(cwd, "app/src/main/assets/fx/boss_vfx").isDirectory -> cwd
            cwd.parentFile != null &&
                File(cwd.parentFile, "app/src/main/assets/fx/boss_vfx").isDirectory -> cwd.parentFile
            else -> cwd
        }
    }

    @Test
    fun `boss vfx manifest and all 15 strips exist with attribution`() {
        val root = resolveProjectRoot()
        val dir = File(root, "app/src/main/assets/fx/boss_vfx")
        val manifestFile = File(dir, "boss_vfx.json")
        assertTrue(manifestFile.isFile, "boss_vfx.json must exist")

        val json = Json.parseToJsonElement(manifestFile.readText()).jsonObject
        val attribution = json["attribution"]?.jsonPrimitive?.content.orEmpty()
        assertTrue(attribution.contains("unTied Games"), "Attribution must credit Will Tice / unTied Games")

        val effects = json["effects"]?.jsonObject ?: error("effects object missing")
        assertEquals(15, effects.size, "Expected 15 curated boss VFX strips")
        for ((id, elem) in effects) {
            val obj = elem.jsonObject
            val imgName = obj["image"]?.jsonPrimitive?.content.orEmpty()
            val frameCount = obj["frameCount"]?.jsonPrimitive?.int ?: 0
            assertTrue(File(dir, imgName).isFile, "Missing strip PNG for $id: $imgName")
            assertTrue(frameCount >= 5, "Effect $id should have >= 5 animated frames")
        }
    }

    @Test
    fun `boss vfx waits until 16-frame intro finishes or fight starts`() {
        val world = RealmLayout.build(emptyList())
        val fc = FishingController(initialSeed = 42)
        val castX = world.lakeRightWorldX + 12f
        val castY = world.lakeSurfaceWorldY

        assertEquals(
            FishingCastOutcome.STARTED,
            fc.startCast(
                playerX = castX,
                playerY = castY,
                world = world,
                isLakeFrozen = false,
                rodTier = FishingRodTier.GOD,
                isNightOrWeather = true,
                baitType = FishingBaitType.GOD_BAIT
            )
        )
        fc.forceBiteForTest(FishSpecies.UMIBOZU)
        assertTrue(fc.isLakeBossIntroPlaying)

        // Selama 16-frame intro berjalan (0..2000 ms), VFX Boss wajib belum menutupi intro!
        var tMs = 0L
        repeat(20) {
            tMs += 100L
            fc.step(
                dtSec = 0.1f,
                playerX = castX,
                playerY = castY,
                playerMovedOrJumped = false,
                isHoldingRod = true,
                isLakeFrozen = false,
                world = world,
                elapsedMs = tMs,
                reduceFlashing = false,
                reelHeld = false,
                isNightOrWeather = true
            )
            assertFalse(
                KrakenBossRenderer.shouldRenderBossVfx(fc),
                "VFX Boss dilarang aktif sebelum intro 16-frame selesai (t=${fc.lakeBossIntroElapsedMs}ms)"
            )
        }

        // Begitu lewat 2160 ms (16-frame intro selesai!), VFX Boss langsung aktif!
        repeat(3) {
            tMs += 100L
            fc.step(
                dtSec = 0.1f,
                playerX = castX,
                playerY = castY,
                playerMovedOrJumped = false,
                isHoldingRod = true,
                isLakeFrozen = false,
                world = world,
                elapsedMs = tMs,
                reduceFlashing = false,
                reelHeld = false,
                isNightOrWeather = true
            )
        }
        assertTrue(
            KrakenBossRenderer.shouldRenderBossVfx(fc),
            "VFX Boss wajib aktif segera setelah 16-frame intro selesai (t=${fc.lakeBossIntroElapsedMs}ms)"
        )

        // Begitu masuk fase FIGHTING, VFX Boss tetap aktif penuh!
        fc.onActionPressed()
        assertEquals(FishingPhase.FIGHTING, fc.phase)
        assertTrue(KrakenBossRenderer.shouldRenderBossVfx(fc))
    }
}
