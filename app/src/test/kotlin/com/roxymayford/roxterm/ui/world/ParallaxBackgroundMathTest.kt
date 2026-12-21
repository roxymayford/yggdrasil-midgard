package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.ui.world.render.AtlasAnimation
import com.roxymayford.roxterm.ui.world.render.AtlasPoint
import com.roxymayford.roxterm.ui.world.render.CelestialOrbitMath
import com.roxymayford.roxterm.ui.world.render.CharacterAtlas
import com.roxymayford.roxterm.ui.world.render.ParallaxBackgroundMath
import com.roxymayford.roxterm.ui.world.render.TorchLightMath
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import com.roxymayford.roxterm.ui.world.tile.ZoneBounds
import kotlin.math.cos
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit test JUnit 5 untuk fungsi matematika murni [ParallaxBackgroundMath]:
 * periodisitas gelombang masker Bayer 8×8, penyelarasan ubin vertikal, dan jangkar langit atas.
 */
class ParallaxBackgroundMathTest {

    @Test
    fun `bayerWaveShift wraps seamlessly across full period height`() {
        val period = 360
        assertEquals(
            ParallaxBackgroundMath.bayerWaveShift(0, period),
            ParallaxBackgroundMath.bayerWaveShift(period, period),
            1e-4f
        )
        assertEquals(
            ParallaxBackgroundMath.bayerWaveShift(12, period),
            ParallaxBackgroundMath.bayerWaveShift(12 + period, period),
            1e-4f
        )
    }

    @Test
    fun `computeVerticalTileStart aligns phase to anchorY and covers top edge`() {
        val tileH = 1080
        for (anchorY in listOf(724, 1128, 0, -50, 1080, 2160, -1080)) {
            val startY = ParallaxBackgroundMath.computeVerticalTileStart(anchorY, tileH)
            assertTrue(startY <= 0, "startY ($startY) harus <= 0 untuk anchorY=$anchorY")
            assertTrue(startY + tileH > 0, "startY + tileH (${startY + tileH}) harus > 0")
            assertEquals(
                0,
                (((anchorY - startY) % tileH) + tileH) % tileH,
                "Selisih anchorY ($anchorY) dan startY ($startY) harus kelipatan $tileH"
            )
        }
    }

    @Test
    fun `computeUpperSkyTop joins flush at bgScreenTop without gap or overlap`() {
        val scaledUpperH = ParallaxBackgroundMath.UPPER_SKY_HEIGHT_PX * 3
        val bgScreenTop = 1128
        val upperTop = ParallaxBackgroundMath.computeUpperSkyTop(bgScreenTop, scaledUpperH)
        assertEquals(bgScreenTop, upperTop + scaledUpperH)
    }

    @Test
    fun `celestial orbit angles match 24h local clock and wrap cleanly`() {
        val sunrise = CelestialOrbitMath.sunAngleRad(21_600f)
        val moonSunrise = CelestialOrbitMath.moonAngleRad(21_600f)
        assertEquals(-1f, cos(sunrise.toDouble()).toFloat(), 1e-4f)
        assertEquals(0f, sin(sunrise.toDouble()).toFloat(), 1e-4f)
        assertEquals(1f, cos(moonSunrise.toDouble()).toFloat(), 1e-4f)
        assertEquals(0f, sin(moonSunrise.toDouble()).toFloat(), 1e-4f)

        val noon = CelestialOrbitMath.sunAngleRad(43_200f)
        val moonNoon = CelestialOrbitMath.moonAngleRad(43_200f)
        assertEquals(0f, cos(noon.toDouble()).toFloat(), 1e-4f)
        assertEquals(1f, sin(noon.toDouble()).toFloat(), 1e-4f)
        assertTrue(CelestialOrbitMath.isBodyVisible(noon))
        assertEquals(-1f, sin(moonNoon.toDouble()).toFloat(), 1e-4f)
        assertFalse(CelestialOrbitMath.isBodyVisible(moonNoon))

        val sunset = CelestialOrbitMath.sunAngleRad(64_800f)
        val moonSunset = CelestialOrbitMath.moonAngleRad(64_800f)
        assertEquals(1f, cos(sunset.toDouble()).toFloat(), 1e-4f)
        assertEquals(0f, sin(sunset.toDouble()).toFloat(), 1e-4f)
        assertEquals(-1f, cos(moonSunset.toDouble()).toFloat(), 1e-4f)

        val midnightSun = CelestialOrbitMath.sunAngleRad(0f)
        val midnightMoon = CelestialOrbitMath.moonAngleRad(0f)
        assertEquals(-1f, sin(midnightSun.toDouble()).toFloat(), 1e-4f)
        assertFalse(CelestialOrbitMath.isBodyVisible(midnightSun))
        assertEquals(1f, sin(midnightMoon.toDouble()).toFloat(), 1e-4f)
        assertTrue(CelestialOrbitMath.isBodyVisible(midnightMoon))

        assertEquals(
            sin(CelestialOrbitMath.sunAngleRad(0f).toDouble()),
            sin(CelestialOrbitMath.sunAngleRad(CelestialOrbitMath.SECONDS_PER_DAY).toDouble()),
            1e-4
        )
        assertEquals(
            cos(CelestialOrbitMath.sunAngleRad(64_800f).toDouble()),
            cos(CelestialOrbitMath.sunAngleRad(-21_600f).toDouble()),
            1e-4
        )
    }

    @Test
    fun `earth sky tints and world night factor respond cleanly to solar elevation`() {
        assertEquals(0f, CelestialOrbitMath.earthNightFactor(1f), 1e-5f)
        assertEquals(0f, CelestialOrbitMath.earthNightTintAlpha(1f), 1e-5f)
        assertEquals(0f, CelestialOrbitMath.earthTwilightTintAlpha(1f), 1e-5f)
        assertEquals(0f, CelestialOrbitMath.earthWorldDarknessAlpha(1f), 1e-5f)

        assertEquals(0.34f, CelestialOrbitMath.earthTwilightTintAlpha(0f), 1e-5f)
        assertEquals(0.45f, CelestialOrbitMath.earthNightFactor(0f), 1e-5f)

        assertEquals(1f, CelestialOrbitMath.earthNightFactor(-1f), 1e-5f)
        assertEquals(0.88f, CelestialOrbitMath.earthNightTintAlpha(-1f), 1e-5f)
        assertEquals(0.64f, CelestialOrbitMath.earthWorldDarknessAlpha(-1f), 1e-5f)
        assertEquals(0.74f, CelestialOrbitMath.earthWorldDarknessAlpha(-1f, isUltraOrHigher = true), 1e-5f)
        assertTrue(
            CelestialOrbitMath.earthWorldDarknessAlpha(-1f, isUltraOrHigher = true) >
                CelestialOrbitMath.earthWorldDarknessAlpha(-1f, isUltraOrHigher = false)
        )
        assertEquals(0f, CelestialOrbitMath.earthTwilightTintAlpha(-1f), 1e-5f)
    }

    @Test
    fun `torchLightIntensity is off in bright daytime and strengthens on earth when lit at dusk and night`() {
        val dayEarth = CelestialOrbitMath.torchLightIntensity(WorldZone.EARTH, 1f)
        val unlitNightEarth = CelestialOrbitMath.torchLightIntensity(WorldZone.EARTH, -1f, isLit = false)
        val litEveningEarth = CelestialOrbitMath.torchLightIntensity(WorldZone.EARTH, 0.25f, isLit = true)
        val duskEarth = CelestialOrbitMath.torchLightIntensity(WorldZone.EARTH, 0f, isLit = true)
        val nightEarth = CelestialOrbitMath.torchLightIntensity(WorldZone.EARTH, -1f, isLit = true)
        assertEquals(0f, dayEarth, 1e-5f)
        assertEquals(0f, unlitNightEarth, 1e-5f)
        assertTrue(litEveningEarth >= 0.55f)
        assertTrue(duskEarth > dayEarth && duskEarth < nightEarth)
        assertEquals(1.0f, nightEarth, 1e-5f)
        assertEquals(0.58f, CelestialOrbitMath.torchLightIntensity(WorldZone.HELL, 1f), 1e-5f)
        assertEquals(0.42f, CelestialOrbitMath.torchLightIntensity(WorldZone.HEAVEN, 1f), 1e-5f)
    }

    @Test
    fun `orbitWorldX and orbitWorldY stay anchored to world coordinates across 24h`() {
        val bounds = ZoneBounds(hellEndTileX = 46, heavenStartTileX = 94, centerTileX = 70, tileSize = 32)
        val earthCenterX = (bounds.hellEndWorldX + bounds.heavenStartWorldX) * 0.5f

        val sunNoon = CelestialOrbitMath.sunAngleRad(43_200f)
        assertEquals(earthCenterX, CelestialOrbitMath.orbitWorldX(sunNoon, bounds), 1e-2f)
        assertEquals(CelestialOrbitMath.ZENITH_WORLD_Y, CelestialOrbitMath.orbitWorldY(sunNoon), 1e-2f)
        assertTrue(CelestialOrbitMath.ZENITH_WORLD_Y < CelestialOrbitMath.BG_WORLD_TOP_Y)
        assertTrue(CelestialOrbitMath.HORIZON_WORLD_Y <= RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE)

        val sunSunrise = CelestialOrbitMath.sunAngleRad(21_600f)
        assertTrue(CelestialOrbitMath.orbitWorldX(sunSunrise, bounds) < earthCenterX)
        assertEquals(CelestialOrbitMath.HORIZON_WORLD_Y, CelestialOrbitMath.orbitWorldY(sunSunrise), 1e-2f)

        val sunSunset = CelestialOrbitMath.sunAngleRad(64_800f)
        assertTrue(CelestialOrbitMath.orbitWorldX(sunSunset, bounds) > earthCenterX)
        assertEquals(CelestialOrbitMath.HORIZON_WORLD_Y, CelestialOrbitMath.orbitWorldY(sunSunset), 1e-2f)
    }

    @Test
    fun `animationFrameIndex loops 4 frames by elapsedMs and freezes when reduceFlashing is enabled`() {
        val atlas = CharacterAtlas(
            id = "celestial_sun",
            image = "sheet.png",
            frameWidth = 64,
            frameHeight = 64,
            columns = 4,
            anchor = AtlasPoint(32, 32),
            animations = mapOf(
                "idle" to AtlasAnimation(
                    frames = listOf(0, 1, 2, 3),
                    durationsMs = listOf(240, 240, 240, 240),
                    fps = 4.2f,
                    loop = true
                )
            )
        )
        assertEquals(0, CelestialOrbitMath.animationFrameIndex(atlas, 0L, reduceFlashing = false))
        assertEquals(1, CelestialOrbitMath.animationFrameIndex(atlas, 250L, reduceFlashing = false))
        assertEquals(2, CelestialOrbitMath.animationFrameIndex(atlas, 500L, reduceFlashing = false))
        assertEquals(3, CelestialOrbitMath.animationFrameIndex(atlas, 750L, reduceFlashing = false))
        assertEquals(0, CelestialOrbitMath.animationFrameIndex(atlas, 960L, reduceFlashing = false))
        assertEquals(0, CelestialOrbitMath.animationFrameIndex(atlas, 500L, reduceFlashing = true))
    }

    @Test
    fun `currentLocalSecondsOfDay converts positive and wrapped epoch milliseconds cleanly`() {
        val baseDayMs = 1765500000_000L - (1765500000_000L % 86_400_000L)
        assertEquals(43_200f, CelestialOrbitMath.currentLocalSecondsOfDay(baseDayMs + 43_200_000L, 0), 1e-3f)
        assertEquals(
            64_800f,
            CelestialOrbitMath.currentLocalSecondsOfDay(baseDayMs + 43_200_000L, 21_600_000),
            1e-3f
        )
    }

    @Test
    fun `torch lightmap falloff decays monotonically to seamless zero edge`() {
        assertEquals(1f, TorchLightMath.cutoutAlpha(0f), 1e-5f)
        assertEquals(0f, TorchLightMath.cutoutAlpha(1f), 1e-5f)
        assertEquals(0f, TorchLightMath.cutoutAlpha(1.25f), 1e-5f)

        val centerGlow = TorchLightMath.glowAlpha(0f)
        assertTrue(centerGlow in 0.55f..0.70f, "Unexpected center glowAlpha: $centerGlow")
        assertEquals(0f, TorchLightMath.glowAlpha(1f), 1e-5f)
        assertEquals(0f, TorchLightMath.glowAlpha(1.25f), 1e-5f)

        var prevCutout = Float.MAX_VALUE
        var prevGlow = Float.MAX_VALUE
        for (step in 0..10) {
            val d = step / 10f
            val cutout = TorchLightMath.cutoutAlpha(d)
            val glow = TorchLightMath.glowAlpha(d)
            assertTrue(cutout < prevCutout, "cutoutAlpha must strictly decrease at d=$d ($cutout >= $prevCutout)")
            assertTrue(glow < prevGlow, "glowAlpha must strictly decrease at d=$d ($glow >= $prevGlow)")
            prevCutout = cutout
            prevGlow = glow
        }

        assertTrue(TorchLightMath.cutoutAlpha(0.9f) < 0.01f)
        assertTrue(TorchLightMath.glowAlpha(0.9f) < 0.01f)

        assertEquals(0, TorchLightMath.cutoutArgb(1f))
        assertEquals(0, TorchLightMath.warmTorchArgb(1f))
        assertEquals(0, TorchLightMath.heavenLanternArgb(1f))

        assertTrue((TorchLightMath.cutoutArgb(0f) ushr 24) and 0xFF > 0)
        assertTrue((TorchLightMath.warmTorchArgb(0f) ushr 24) and 0xFF > 0)
        assertTrue((TorchLightMath.heavenLanternArgb(0f) ushr 24) and 0xFF > 0)
    }

    @Test
    fun `dawn and sunset shaders activate during subuh and sore without overlapping noon or night`() {
        val midnight = CelestialOrbitMath.sunAngleRad(0f)
        val subuh = CelestialOrbitMath.sunAngleRad(19_800f) // 05:30
        val sunrise = CelestialOrbitMath.sunAngleRad(21_600f) // 06:00
        val noon = CelestialOrbitMath.sunAngleRad(43_200f) // 12:00
        val sore = CelestialOrbitMath.sunAngleRad(63_000f) // 17:30
        val sunset = CelestialOrbitMath.sunAngleRad(64_800f) // 18:00
        val night = CelestialOrbitMath.sunAngleRad(75_600f) // 21:00

        assertEquals(0f, CelestialOrbitMath.earthDawnFactor(midnight), 1e-5f)
        assertEquals(0f, CelestialOrbitMath.earthSunsetFactor(midnight), 1e-5f)

        assertTrue(CelestialOrbitMath.earthDawnFactor(subuh) > 0.55f)
        assertEquals(0f, CelestialOrbitMath.earthSunsetFactor(subuh), 1e-5f)

        assertTrue(CelestialOrbitMath.earthDawnFactor(sunrise) > 0.90f)
        assertEquals(0f, CelestialOrbitMath.earthSunsetFactor(sunrise), 1e-5f)

        assertEquals(0f, CelestialOrbitMath.earthDawnFactor(noon), 1e-5f)
        assertEquals(0f, CelestialOrbitMath.earthSunsetFactor(noon), 1e-5f)

        assertEquals(0f, CelestialOrbitMath.earthDawnFactor(sore), 1e-5f)
        assertTrue(CelestialOrbitMath.earthSunsetFactor(sore) > 0.85f)

        assertEquals(0f, CelestialOrbitMath.earthDawnFactor(sunset), 1e-5f)
        assertTrue(CelestialOrbitMath.earthSunsetFactor(sunset) > 0.90f)

        assertEquals(0f, CelestialOrbitMath.earthDawnFactor(night), 1e-5f)
        assertEquals(0f, CelestialOrbitMath.earthSunsetFactor(night), 1e-5f)
    }

    @Test
    fun `player occlusion dims torch cutout and glow when standing in front of torch`() {
        val torchX = 320f
        val torchFlameY = 420f
        val playerAtTorchY = torchFlameY + TorchLightMath.PLAYER_BODY_CENTER_OFFSET_Y

        val nanCover = TorchLightMath.playerOcclusionCover(torchX, torchFlameY, Float.NaN, playerAtTorchY)
        assertEquals(0f, nanCover, 1e-5f)
        assertEquals(1f, TorchLightMath.occludedGlowAlphaScale(nanCover), 1e-5f)
        assertEquals(1f, TorchLightMath.occludedCutoutScale(nanCover), 1e-5f)
        assertEquals(1f, TorchLightMath.occludedRadiusScale(nanCover), 1e-5f)

        val centerCover = TorchLightMath.playerOcclusionCover(torchX, torchFlameY, torchX, playerAtTorchY)
        assertEquals(1f, centerCover, 1e-5f)
        assertTrue(TorchLightMath.occludedGlowAlphaScale(centerCover) < 0.50f)
        assertTrue(TorchLightMath.occludedCutoutScale(centerCover) < 0.70f)
        assertTrue(TorchLightMath.occludedRadiusScale(centerCover) < 0.90f)

        val farCover = TorchLightMath.playerOcclusionCover(torchX, torchFlameY, torchX + 80f, playerAtTorchY)
        assertEquals(0f, farCover, 1e-5f)
        assertEquals(1f, TorchLightMath.occludedGlowAlphaScale(farCover), 1e-5f)

        var prevCover = Float.MAX_VALUE
        for (dx in listOf(0f, 12f, 20f, 28f, 40f)) {
            val cover = TorchLightMath.playerOcclusionCover(torchX, torchFlameY, torchX + dx, playerAtTorchY)
            assertTrue(cover <= prevCover, "Occlusion cover must decrease with distance dx=$dx ($cover > $prevCover)")
            prevCover = cover
        }
        assertTrue(
            TorchLightMath.playerOcclusionCover(torchX, torchFlameY, torchX + 20f, playerAtTorchY) <
                centerCover
        )
    }
}
