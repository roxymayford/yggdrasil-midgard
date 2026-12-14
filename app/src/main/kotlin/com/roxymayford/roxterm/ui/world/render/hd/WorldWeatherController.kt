package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.tile.WorldZone

/**
 * Pengontrol cuaca dinamis deterministik & bebas alokasi objek di jalur 60 Hz untuk mode HD Shader `MAX`.
 *
 * - **Bumi (Earth):** siklus hujan otomatis (atau override `Cerah`/`Hujan`) lengkap dengan
 *   tetesan miring, cipratan permukaan tanah, kilau tanah basah (*wetness*), serta kabut subuh pekat.
 * - **Neraka (Hell):** petir vulkanik latar berkala (nonaktif penuh bila `reduceFlashing = true`)
 *   dan penggerak fase asap vulkanik.
 * - **Surga (Heaven):** penggerak fase awan volumetrik berlapis.
 */
class WorldWeatherController {
    val rainX = FloatArray(MAX_RAIN_DROPS)
    val rainY = FloatArray(MAX_RAIN_DROPS)
    val rainVx = FloatArray(MAX_RAIN_DROPS)
    val rainVy = FloatArray(MAX_RAIN_DROPS)
    val rainLen = FloatArray(MAX_RAIN_DROPS)
    val rainActive = BooleanArray(MAX_RAIN_DROPS)

    val splashX = FloatArray(MAX_SPLASHES)
    val splashY = FloatArray(MAX_SPLASHES)
    val splashAgeMs = FloatArray(MAX_SPLASHES)
    val splashTtlMs = FloatArray(MAX_SPLASHES)
    val splashActive = BooleanArray(MAX_SPLASHES)

    var rainIntensity: Float = 0f
        private set
    var wetness: Float = 0f
        private set
    var dawnFogIntensity: Float = 0f
        private set
    var hellLightningFlash: Float = 0f
        private set
    var earthLightningFlash: Float = 0f
        private set
    var lightningBoltSeed: Int = 1
        private set
    var lightningBoltNormX: Float = 0.5f
        private set
    var windStrength: Float = 0.25f
        private set
    var windPhaseSec: Float = 0f
        private set
    var cloudPhaseSec: Float = 0f
        private set
    var smokePhaseSec: Float = 0f
        private set

    val globalLightningFlash: Float
        get() = maxOf(hellLightningFlash, earthLightningFlash)

    private var autoCycleElapsedMs: Float = 0f
    private var rainSpawnAccumMs: Float = 0f
    private var lightningCooldownMs: Float = 14_000f
    private var earthLightningCooldownMs: Float = 16_000f
    private var rainCursor: Int = 0
    private var splashCursor: Int = 0
    private var rngState: Int = 0x3C6EF35F

    fun activeRainCount(): Int {
        var count = 0
        for (i in 0 until MAX_RAIN_DROPS) {
            if (rainActive[i]) count++
        }
        return count
    }

    fun activeSplashCount(): Int {
        var count = 0
        for (i in 0 until MAX_SPLASHES) {
            if (splashActive[i]) count++
        }
        return count
    }

    fun clear() {
        for (i in 0 until MAX_RAIN_DROPS) rainActive[i] = false
        for (i in 0 until MAX_SPLASHES) splashActive[i] = false
        rainIntensity = 0f
        wetness = 0f
        dawnFogIntensity = 0f
        hellLightningFlash = 0f
        earthLightningFlash = 0f
        rainSpawnAccumMs = 0f
    }

    /** Memajukan simulasi angin halus untuk goyangan rumput/bunga/kain (aktif mulai level `BALANCED`). */
    fun stepWind(dtMs: Float, snowstormIntensity: Float = 0f) {
        if (dtMs <= 0f) return
        val dtSec = (dtMs / 1_000f).coerceAtMost(0.1f)
        val storm = snowstormIntensity.coerceIn(0f, 1f)
        val targetWind = (0.26f + rainIntensity * 0.62f + storm * 0.72f).coerceIn(0.20f, 1.10f)
        windStrength = approach(windStrength, targetWind, 0.45f * dtSec)
        val windSpeed = 0.95f + windStrength * 0.95f
        windPhaseSec = (windPhaseSec + dtSec * windSpeed) % 3_600f
    }

    fun step(
        dtMs: Float,
        currentZone: WorldZone,
        dawnFactor: Float,
        overrideMode: WeatherOverrideMode,
        reduceFlashing: Boolean,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        groundSurfaceWorldY: Float,
        activeSeason: WorldSeason = WorldSeason.DEFAULT,
        snowstormIntensity: Float = 0f,
        onRaindropLanded: ((Float) -> Unit)? = null
    ) {
        if (dtMs <= 0f) return
        val dtSec = (dtMs / 1_000f).coerceAtMost(0.1f)
        autoCycleElapsedMs = (autoCycleElapsedMs + dtMs) % AUTO_WEATHER_CYCLE_MS
        cloudPhaseSec = (cloudPhaseSec + dtSec) % 3_600f
        smokePhaseSec = (smokePhaseSec + dtSec) % 3_600f

        // 1. Target intensitas hujan di Bumi (musim Salju mengganti hujan cair menjadi badai salju;
        //    musim Kemarau membuat hujan otomatis jauh lebih jarang).
        val targetRain = if (currentZone != WorldZone.EARTH || activeSeason == WorldSeason.WINTER) {
            0f
        } else {
            when (overrideMode) {
                WeatherOverrideMode.CLEAR -> 0f
                WeatherOverrideMode.RAIN -> 0.92f
                WeatherOverrideMode.AUTO -> computeAutoEarthRainTarget(autoCycleElapsedMs, activeSeason)
            }
        }
        val rainRate = if (targetRain > rainIntensity) 0.45f else 0.70f
        rainIntensity = approach(rainIntensity, targetRain, rainRate * dtSec)

        // 2. Kebasahan permukaan tanah (naik saat hujan, mengering perlahan saat cerah).
        val targetWetness = if (currentZone == WorldZone.EARTH) {
            maxOf(rainIntensity, if (dawnFactor > 0.25f) dawnFactor * 0.35f else 0f)
        } else {
            0f
        }
        val wetRate = if (targetWetness > wetness) 0.22f else 0.08f
        wetness = approach(wetness, targetWetness, wetRate * dtSec)

        // 3. Kabut subuh pekat di Bumi saat Subuh.
        val targetDawnFog = if (currentZone == WorldZone.EARTH && dawnFactor > 0.08f) {
            (dawnFactor * 0.88f).coerceIn(0f, 0.90f)
        } else {
            0f
        }
        dawnFogIntensity = approach(dawnFogIntensity, targetDawnFog, 0.50f * dtSec)

        // 4. Petir vulkanik Neraka & petir badai Bumi (seketika 0 bila reduceFlashing aktif).
        if (reduceFlashing) {
            hellLightningFlash = 0f
            earthLightningFlash = 0f
        } else {
            if (currentZone == WorldZone.HELL) {
                if (hellLightningFlash > 0.005f) {
                    hellLightningFlash = (hellLightningFlash - dtSec * 3.2f).coerceAtLeast(0f)
                }
                lightningCooldownMs -= dtMs
                if (lightningCooldownMs <= 0f) {
                    hellLightningFlash = 0.65f + nextUnitFloat() * 0.30f
                    lightningBoltSeed++
                    lightningBoltNormX = 0.16f + nextUnitFloat() * 0.68f
                    lightningCooldownMs = 12_000f + nextUnitFloat() * 16_000f
                }
            } else {
                hellLightningFlash = 0f
            }

            if (currentZone == WorldZone.EARTH && rainIntensity > 0.55f) {
                if (earthLightningFlash > 0.005f) {
                    earthLightningFlash = (earthLightningFlash - dtSec * 3.4f).coerceAtLeast(0f)
                }
                earthLightningCooldownMs -= dtMs
                if (earthLightningCooldownMs <= 0f) {
                    earthLightningFlash = 0.68f + nextUnitFloat() * 0.28f
                    lightningBoltSeed++
                    lightningBoltNormX = 0.14f + nextUnitFloat() * 0.72f
                    earthLightningCooldownMs = 14_000f + nextUnitFloat() * 12_000f
                }
            } else {
                earthLightningFlash = (earthLightningFlash - dtSec * 4.0f).coerceAtLeast(0f)
            }
        }

        stepWind(dtMs = dtMs, snowstormIntensity = snowstormIntensity)

        // 5. Simulasi tetes hujan & cipratan di atas lantai Bumi.
        updateRainDrops(
            dtMs = dtMs,
            dtSec = dtSec,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            visibleWorldW = visibleWorldW,
            visibleWorldH = visibleWorldH,
            groundSurfaceWorldY = groundSurfaceWorldY,
            onRaindropLanded = onRaindropLanded
        )
        updateSplashes(dtMs)
    }

    private fun computeAutoEarthRainTarget(cycleMs: Float, season: WorldSeason): Float {
        // Musim Kemarau jauh lebih kering (hujan singkat & ringan saja).
        if (season == WorldSeason.SUMMER) {
            return when {
                cycleMs < 156_000f -> 0f
                cycleMs < 168_000f -> 0.34f * ((cycleMs - 156_000f) / 12_000f)
                else -> 0.34f * (1f - (cycleMs - 168_000f) / 12_000f).coerceIn(0f, 1f)
            }
        }
        // Siklus 3 menit: 0..110s cerah, 110..125s gerimis, 125..165s hujan sedang, 165..180s mereda.
        return when {
            cycleMs < 110_000f -> 0f
            cycleMs < 125_000f -> 0.42f * ((cycleMs - 110_000f) / 15_000f)
            cycleMs < 165_000f -> 0.42f + 0.43f * ((cycleMs - 125_000f) / 40_000f).coerceIn(0f, 1f)
            else -> 0.85f * (1f - (cycleMs - 165_000f) / 15_000f).coerceIn(0f, 1f)
        }
    }

    private fun updateRainDrops(
        dtMs: Float,
        dtSec: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        groundSurfaceWorldY: Float,
        onRaindropLanded: ((Float) -> Unit)?
    ) {
        val maxActiveDrops = (rainIntensity * MAX_RAIN_DROPS).toInt().coerceIn(0, MAX_RAIN_DROPS)
        if (maxActiveDrops > 0 && visibleWorldW > 1f && visibleWorldH > 1f) {
            rainSpawnAccumMs += dtMs
            val spawnIntervalMs = (28f - rainIntensity * 18f).coerceAtLeast(8f)
            var currentActive = activeRainCount()
            while (rainSpawnAccumMs >= spawnIntervalMs && currentActive < maxActiveDrops) {
                rainSpawnAccumMs -= spawnIntervalMs
                val idx = nextInactiveRainSlot()
                rainActive[idx] = true
                rainX[idx] = cameraOriginX + nextUnitFloat() * (visibleWorldW + 90f)
                rainY[idx] = cameraOriginY - 12f - nextUnitFloat() * 48f
                rainVx[idx] = -42f - nextUnitFloat() * 18f
                rainVy[idx] = 240f + nextUnitFloat() * 90f
                rainLen[idx] = 8f + nextUnitFloat() * 7f
                currentActive++
            }
            if (rainSpawnAccumMs > spawnIntervalMs * 2f) {
                rainSpawnAccumMs = 0f
            }
        } else {
            rainSpawnAccumMs = 0f
        }

        val cullBottom = minOf(groundSurfaceWorldY, cameraOriginY + visibleWorldH + 24f)
        for (i in 0 until MAX_RAIN_DROPS) {
            if (!rainActive[i]) continue
            rainX[i] += rainVx[i] * dtSec
            rainY[i] += rainVy[i] * dtSec
            if (rainY[i] >= groundSurfaceWorldY) {
                val impactX = rainX[i]
                spawnSplash(impactX, groundSurfaceWorldY - 1f)
                onRaindropLanded?.invoke(impactX)
                rainActive[i] = false
            } else if (rainY[i] > cullBottom + 32f || rainX[i] < cameraOriginX - 80f) {
                rainActive[i] = false
            }
        }
    }

    private fun spawnSplash(worldX: Float, worldY: Float) {
        val idx = splashCursor
        splashCursor = (splashCursor + 1) % MAX_SPLASHES
        splashActive[idx] = true
        splashX[idx] = worldX
        splashY[idx] = worldY
        splashAgeMs[idx] = 0f
        splashTtlMs[idx] = 170f + nextUnitFloat() * 90f
    }

    private fun updateSplashes(dtMs: Float) {
        for (i in 0 until MAX_SPLASHES) {
            if (!splashActive[i]) continue
            val nextAge = splashAgeMs[i] + dtMs
            if (nextAge >= splashTtlMs[i]) {
                splashActive[i] = false
            } else {
                splashAgeMs[i] = nextAge
            }
        }
    }

    private fun nextInactiveRainSlot(): Int {
        for (offset in 0 until MAX_RAIN_DROPS) {
            val probe = (rainCursor + offset) % MAX_RAIN_DROPS
            if (!rainActive[probe]) {
                rainCursor = (probe + 1) % MAX_RAIN_DROPS
                return probe
            }
        }
        val fallback = rainCursor
        rainCursor = (rainCursor + 1) % MAX_RAIN_DROPS
        return fallback
    }

    private fun approach(current: Float, target: Float, maxDelta: Float): Float {
        return when {
            current < target -> (current + maxDelta).coerceAtMost(target)
            current > target -> (current - maxDelta).coerceAtLeast(target)
            else -> target
        }
    }

    private fun nextUnitFloat(): Float {
        var s = rngState
        s = s xor (s shl 13)
        s = s xor (s ushr 17)
        s = s xor (s shl 5)
        rngState = s
        return ((s and 0x7FFFFFFF) % 10_000) / 10_000f
    }

    companion object {
        const val MAX_RAIN_DROPS = 96
        const val MAX_SPLASHES = 32
        private const val AUTO_WEATHER_CYCLE_MS = 180_000f
    }
}

/**
 * Pengawas FPS rolling sederhana khusus mode `MAX`:
 * mengeluarkan peringatan sekali per sesi bila rata-rata FPS bertahan di bawah `38 fps` selama `>= 5 detik`.
 */
class MaxFpsWatchdog(
    private val lowFpsThreshold: Float = 38f,
    private val sustainedWindowMs: Float = 5_000f
) {
    private var accumTimeMs: Float = 0f
    private var frameCount: Int = 0
    private var lowFpsStreakMs: Float = 0f
    private var hasWarnedInSession: Boolean = false

    fun reset() {
        accumTimeMs = 0f
        frameCount = 0
        lowFpsStreakMs = 0f
        hasWarnedInSession = false
    }

    /**
     * Mencatat durasi 1 frame aktif (dalam milidetik) dan mengembalikan estimasi FPS (integer)
     * tepat satu kali bila terdeteksi performa rendah berkepanjangan.
     */
    fun recordFrame(dtMs: Float, isMaxModeActive: Boolean, isThrottledIdle: Boolean): Int? {
        if (!isMaxModeActive || isThrottledIdle) {
            accumTimeMs = 0f
            frameCount = 0
            lowFpsStreakMs = 0f
            if (!isMaxModeActive) {
                hasWarnedInSession = false
            }
            return null
        }
        if (hasWarnedInSession || dtMs <= 0f) return null

        accumTimeMs += dtMs.coerceIn(1f, 250f)
        frameCount++

        if (accumTimeMs >= 1_000f) {
            val fps = (frameCount * 1_000f) / accumTimeMs
            if (fps < lowFpsThreshold) {
                lowFpsStreakMs += accumTimeMs
                if (lowFpsStreakMs >= sustainedWindowMs) {
                    hasWarnedInSession = true
                    accumTimeMs = 0f
                    frameCount = 0
                    lowFpsStreakMs = 0f
                    return fps.toInt().coerceAtLeast(1)
                }
            } else {
                lowFpsStreakMs = 0f
            }
            accumTimeMs = 0f
            frameCount = 0
        }
        return null
    }
}
