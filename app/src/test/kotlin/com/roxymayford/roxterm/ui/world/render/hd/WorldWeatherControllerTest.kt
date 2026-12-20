package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.tile.NestShelterBounds
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit untuk [WorldWeatherController] (hujan, cipratan, kebasahan, kabut subuh, petir Neraka)
 * dan [MaxFpsWatchdog] (peringatan FPS rendah mode `MAX`).
 */
class WorldWeatherControllerTest {

    @Test
    fun `earth rain spawns drops, splashes on ground, and builds wetness`() {
        val weather = WorldWeatherController()
        repeat(160) {
            weather.step(
                dtMs = 33f,
                currentZone = WorldZone.EARTH,
                dawnFactor = 0.8f,
                overrideMode = WeatherOverrideMode.RAIN,
                reduceFlashing = false,
                cameraOriginX = 400f,
                cameraOriginY = 0f,
                visibleWorldW = 360f,
                visibleWorldH = 200f,
                groundSurfaceWorldY = 160f
            )
        }
        assertTrue(weather.rainIntensity > 0.7f)
        assertTrue(weather.wetness > 0.5f)
        assertTrue(weather.dawnFogIntensity > 0.4f)
        assertTrue(weather.activeRainCount() > 0)
        assertTrue(weather.activeRainCount() <= WorldWeatherController.MAX_RAIN_DROPS)
        assertTrue(weather.activeSplashCount() > 0)
    }

    @Test
    fun `hell lightning flashes periodically when allowed and stays zero when reduceFlashing is active`() {
        val weatherAllowed = WorldWeatherController()
        var sawFlash = false
        repeat(400) {
            weatherAllowed.step(
                dtMs = 60f,
                currentZone = WorldZone.HELL,
                dawnFactor = 0f,
                overrideMode = WeatherOverrideMode.AUTO,
                reduceFlashing = false,
                cameraOriginX = 0f,
                cameraOriginY = 0f,
                visibleWorldW = 360f,
                visibleWorldH = 200f,
                groundSurfaceWorldY = 160f
            )
            if (weatherAllowed.hellLightningFlash > 0.2f) {
                sawFlash = true
            }
        }
        assertTrue(sawFlash)

        val weatherReduced = WorldWeatherController()
        repeat(400) {
            weatherReduced.step(
                dtMs = 60f,
                currentZone = WorldZone.HELL,
                dawnFactor = 0f,
                overrideMode = WeatherOverrideMode.AUTO,
                reduceFlashing = true,
                cameraOriginX = 0f,
                cameraOriginY = 0f,
                visibleWorldW = 360f,
                visibleWorldH = 200f,
                groundSurfaceWorldY = 160f
            )
            assertEquals(0f, weatherReduced.hellLightningFlash)
        }
    }

    @Test
    fun `MaxFpsWatchdog warns once after 5 seconds below 38 fps and ignores idle throttle`() {
        val watchdog = MaxFpsWatchdog(lowFpsThreshold = 38f, sustainedWindowMs = 5_000f)

        // 60 fps tidak pernah memicu peringatan.
        repeat(400) {
            assertNull(watchdog.recordFrame(dtMs = 16.6f, isMaxModeActive = true, isThrottledIdle = false))
        }

        // Mode idle throttle (30 fps sengaja) juga diabaikan.
        repeat(300) {
            assertNull(watchdog.recordFrame(dtMs = 34f, isMaxModeActive = true, isThrottledIdle = true))
        }

        // 25 fps aktif (~40ms/frame) selama >5 detik memicu tepat 1 peringatan.
        var warnings = 0
        var lastFps: Int? = null
        repeat(200) {
            val w = watchdog.recordFrame(dtMs = 40f, isMaxModeActive = true, isThrottledIdle = false)
            if (w != null) {
                warnings++
                lastFps = w
            }
        }
        assertEquals(1, warnings)
        assertNotNull(lastFps)
        assertTrue((lastFps ?: 99) < 38)
    }

    @Test
    fun `WorldSeasonController spawns bounded seasonal particles and winter replaces liquid rain`() {
        val seasonCtrl = WorldSeasonController()
        repeat(80) {
            seasonCtrl.step(
                dtMs = 60f,
                season = WorldSeason.WINTER,
                currentZone = WorldZone.EARTH,
                cameraOriginX = 400f,
                cameraOriginY = 0f,
                visibleWorldW = 360f,
                visibleWorldH = 200f,
                groundSurfaceWorldY = 160f,
                blizzardBoost = true
            )
        }
        assertTrue(seasonCtrl.activeCount() in 1..WorldSeasonController.MAX_SEASON_PARTICLES)

        // Beralih musim membersihkan partikel musim lama seketika.
        seasonCtrl.step(
            dtMs = 16f,
            season = WorldSeason.SPRING,
            currentZone = WorldZone.EARTH,
            cameraOriginX = 400f,
            cameraOriginY = 0f,
            visibleWorldW = 360f,
            visibleWorldH = 200f,
            groundSurfaceWorldY = 160f
        )
        assertEquals(WorldSeason.SPRING, seasonCtrl.lastSeason)
        assertTrue(seasonCtrl.activeCount() <= 2)

        // Di musim Salju, hujan cair tidak aktif (digantikan badai salju).
        val weather = WorldWeatherController()
        repeat(60) {
            weather.step(
                dtMs = 33f,
                currentZone = WorldZone.EARTH,
                dawnFactor = 0f,
                overrideMode = WeatherOverrideMode.RAIN,
                reduceFlashing = false,
                cameraOriginX = 400f,
                cameraOriginY = 0f,
                visibleWorldW = 360f,
                visibleWorldH = 200f,
                groundSurfaceWorldY = 160f,
                activeSeason = WorldSeason.WINTER
            )
        }
        assertEquals(0f, weather.rainIntensity)
    }

    @Test
    fun `winter snowstorm activates automatically and on override while roof and walls block snow inside nest`() {
        val world = RealmLayout.build()
        val shelter: NestShelterBounds = world.nestShelter
        val seasonCtrl = WorldSeasonController()

        // 1. Mode RAIN pada musim Salju memicu Badai Salju instan & atap/dinding kayu menahan salju.
        var sawPuff = false
        repeat(240) {
            seasonCtrl.step(
                dtMs = 33f,
                season = WorldSeason.WINTER,
                currentZone = WorldZone.EARTH,
                cameraOriginX = world.nestX - 180f,
                cameraOriginY = world.nestY - 190f,
                visibleWorldW = 380f,
                visibleWorldH = 220f,
                groundSurfaceWorldY = world.nestY,
                weatherOverrideMode = WeatherOverrideMode.RAIN,
                shelterBounds = shelter
            )
            if (seasonCtrl.activePuffCount() > 0) {
                sawPuff = true
            }
            for (i in 0 until WorldSeasonController.MAX_SEASON_PARTICLES) {
                if (seasonCtrl.active[i]) {
                    assertFalse(
                        shelter.isInsideShelter(seasonCtrl.x[i], seasonCtrl.y[i]),
                        "Kepingan salju tidak boleh menembus bagian dalam gubuk kayu Sarang NPC"
                    )
                }
            }
        }
        assertTrue(seasonCtrl.isSnowstormActive, "Badai salju harus aktif pada override RAIN musim Salju")
        assertTrue(seasonCtrl.snowstormIntensity > 0.85f)
        assertTrue(
            seasonCtrl.blockedByShelterCount > 0,
            "Atap dan dinding kayu Sarang NPC harus menghentikan tumbukan salju"
        )
        assertTrue(sawPuff, "Tumbukan salju di atap/dinding kayu harus memicu kepulan es")

        // 2. Mode CLEAR menurunkan badai kembali ke salju tenang.
        repeat(160) {
            seasonCtrl.step(
                dtMs = 40f,
                season = WorldSeason.WINTER,
                currentZone = WorldZone.EARTH,
                cameraOriginX = world.nestX - 180f,
                cameraOriginY = world.nestY - 190f,
                visibleWorldW = 380f,
                visibleWorldH = 220f,
                groundSurfaceWorldY = world.nestY,
                weatherOverrideMode = WeatherOverrideMode.CLEAR,
                shelterBounds = shelter
            )
        }
        assertFalse(seasonCtrl.isSnowstormActive)
        assertEquals(0f, seasonCtrl.snowstormIntensity, 0.02f)

        // 3. Mode AUTO pada musim Salju juga otomatis masuk fase Badai Salju dalam siklus 2 menit.
        val autoCtrl = WorldSeasonController()
        var sawAutoStorm = false
        repeat(1_200) {
            autoCtrl.step(
                dtMs = 100f,
                season = WorldSeason.WINTER,
                currentZone = WorldZone.EARTH,
                cameraOriginX = world.nestX - 180f,
                cameraOriginY = world.nestY - 190f,
                visibleWorldW = 380f,
                visibleWorldH = 220f,
                groundSurfaceWorldY = world.nestY,
                weatherOverrideMode = WeatherOverrideMode.AUTO,
                shelterBounds = shelter
            )
            if (autoCtrl.isSnowstormActive) {
                sawAutoStorm = true
            }
        }
        assertTrue(sawAutoStorm, "Siklus otomatis musim Salju harus memicu fase Badai Salju")
    }

    @Test
    fun `heavy earth rain triggers global lightning bolts and boosts wind strength while respecting reduceFlashing`() {
        val calmWind = WorldWeatherController()
        calmWind.stepWind(dtMs = 500f, snowstormIntensity = 0f)
        val baseWind = calmWind.windStrength

        val weatherStorm = WorldWeatherController()
        var sawEarthLightning = false
        repeat(600) {
            weatherStorm.step(
                dtMs = 60f,
                currentZone = WorldZone.EARTH,
                dawnFactor = 0f,
                overrideMode = WeatherOverrideMode.RAIN,
                reduceFlashing = false,
                cameraOriginX = 400f,
                cameraOriginY = 0f,
                visibleWorldW = 360f,
                visibleWorldH = 200f,
                groundSurfaceWorldY = 160f,
                snowstormIntensity = 0f
            )
            if (weatherStorm.earthLightningFlash > 0.2f) {
                sawEarthLightning = true
            }
        }
        assertTrue(sawEarthLightning, "Hujan lebat di Bumi harus memicu petir global")
        assertTrue(weatherStorm.windStrength > baseWind + 0.35f)
        assertTrue(weatherStorm.lightningBoltSeed > 1)

        val weatherNoFlash = WorldWeatherController()
        repeat(600) {
            weatherNoFlash.step(
                dtMs = 60f,
                currentZone = WorldZone.EARTH,
                dawnFactor = 0f,
                overrideMode = WeatherOverrideMode.RAIN,
                reduceFlashing = true,
                cameraOriginX = 400f,
                cameraOriginY = 0f,
                visibleWorldW = 360f,
                visibleWorldH = 200f,
                groundSurfaceWorldY = 160f
            )
            assertEquals(0f, weatherNoFlash.earthLightningFlash)
            assertEquals(0f, weatherNoFlash.globalLightningFlash)
        }
    }
}
