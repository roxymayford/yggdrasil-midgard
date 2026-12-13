package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.tile.NestShelterBounds
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.sin

/**
 * Pengontrol partikel musiman & badai salju musim dingin bebas-alokasi di jalur 60 Hz untuk
 * **semua tingkat grafik (`Off..Max`)**.
 *
 * - [WorldSeason.SPRING] (Semi): kelopak bunga sakura/pastel melayang lembut.
 * - [WorldSeason.SUMMER] (Kemarau): serbuk emas hangat & partikel angin kering.
 * - [WorldSeason.AUTUMN] (Gugur): dedaunan oranye/merah berguguran tertiup angin.
 * - [WorldSeason.WINTER] (Salju): kepingan salju piksel dan siklus **Badai Salju (*Snowstorm*)**
 *   yang otomatis berhenti tepat di atap kayu serta dinding samping gubuk Sarang NPC ([NestShelterBounds]).
 */
class WorldSeasonController {
    val active = BooleanArray(MAX_SEASON_PARTICLES)
    val x = FloatArray(MAX_SEASON_PARTICLES)
    val y = FloatArray(MAX_SEASON_PARTICLES)
    val vx = FloatArray(MAX_SEASON_PARTICLES)
    val vy = FloatArray(MAX_SEASON_PARTICLES)
    val ageMs = FloatArray(MAX_SEASON_PARTICLES)
    val ttlMs = FloatArray(MAX_SEASON_PARTICLES)
    val sizePx = FloatArray(MAX_SEASON_PARTICLES)
    val colorArgb = IntArray(MAX_SEASON_PARTICLES)
    val swaySeed = FloatArray(MAX_SEASON_PARTICLES)

    // Kolam kepulan tumbukan salju pada atap kayu & dinding samping gubuk Sarang NPC.
    val puffActive = BooleanArray(MAX_SHELTER_PUFFS)
    val puffX = FloatArray(MAX_SHELTER_PUFFS)
    val puffY = FloatArray(MAX_SHELTER_PUFFS)
    val puffAgeMs = FloatArray(MAX_SHELTER_PUFFS)
    val puffTtlMs = FloatArray(MAX_SHELTER_PUFFS)

    var lastSeason: WorldSeason = WorldSeason.DEFAULT
        private set

    /** Intensitas badai salju musim dingin (`0f` = salju tenang, `1f` = badai salju penuh). */
    var snowstormIntensity: Float = 0f
        private set

    /** Fase animasi angin badai salju untuk garis hembusan angin & kabut es. */
    var windPhaseSec: Float = 0f
        private set

    /** Jumlah tumbukan salju yang berhasil ditahan atap & dinding kayu (berguna untuk pengujian). */
    var blockedByShelterCount: Int = 0
        private set

    /** Bernilai `true` saat musim dingin sedang berada dalam fase Badai Salju aktif. */
    val isSnowstormActive: Boolean
        get() = lastSeason == WorldSeason.WINTER && snowstormIntensity >= SNOWSTORM_ACTIVE_THRESHOLD

    private var winterStormCycleMs: Float = 0f
    private var spawnAccumMs: Float = 0f
    private var writeCursor: Int = 0
    private var puffCursor: Int = 0
    private var rngState: Int = 0x6D2B79F5

    fun activeCount(): Int {
        var count = 0
        for (i in 0 until MAX_SEASON_PARTICLES) {
            if (active[i]) count++
        }
        return count
    }

    fun activePuffCount(): Int {
        var count = 0
        for (i in 0 until MAX_SHELTER_PUFFS) {
            if (puffActive[i]) count++
        }
        return count
    }

    fun clear() {
        for (i in 0 until MAX_SEASON_PARTICLES) active[i] = false
        for (i in 0 until MAX_SHELTER_PUFFS) puffActive[i] = false
        spawnAccumMs = 0f
        snowstormIntensity = 0f
        blockedByShelterCount = 0
    }

    fun step(
        dtMs: Float,
        season: WorldSeason,
        currentZone: WorldZone,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        groundSurfaceWorldY: Float,
        blizzardBoost: Boolean = false,
        weatherOverrideMode: WeatherOverrideMode = WeatherOverrideMode.AUTO,
        shelterBounds: NestShelterBounds? = null
    ) {
        if (dtMs <= 0f) return
        if (season != lastSeason) {
            clear()
            lastSeason = season
            winterStormCycleMs = 0f
        }

        val dtSec = (dtMs / 1_000f).coerceAtMost(0.1f)
        windPhaseSec = (windPhaseSec + dtSec) % 3_600f

        // 1. Evaluasi intensitas Badai Salju (Snowstorm) saat musim Salju (aktif di semua level grafik).
        if (season == WorldSeason.WINTER) {
            winterStormCycleMs = (winterStormCycleMs + dtMs) % AUTO_WINTER_STORM_CYCLE_MS
            val targetStorm = when {
                blizzardBoost || weatherOverrideMode == WeatherOverrideMode.RAIN -> 1f
                weatherOverrideMode == WeatherOverrideMode.CLEAR -> 0f
                else -> computeAutoSnowstormTarget(winterStormCycleMs)
            }
            val rate = if (targetStorm > snowstormIntensity) 0.55f else 0.45f
            snowstormIntensity = approach(snowstormIntensity, targetStorm, rate * dtSec)
        } else {
            snowstormIntensity = 0f
        }

        val storm = snowstormIntensity
        val targetCap = when (season) {
            WorldSeason.WINTER -> (54 + (storm * (MAX_SEASON_PARTICLES - 54)).toInt())
                .coerceIn(54, MAX_SEASON_PARTICLES)
            WorldSeason.SPRING -> 38
            WorldSeason.AUTUMN -> 42
            WorldSeason.SUMMER -> 26
        }

        if (currentZone == WorldZone.EARTH && visibleWorldW > 1f && visibleWorldH > 1f) {
            val tickMs = when (season) {
                WorldSeason.WINTER -> (56f - storm * 44f).coerceAtLeast(10f)
                WorldSeason.AUTUMN -> 72f
                WorldSeason.SPRING -> 78f
                WorldSeason.SUMMER -> 115f
            }
            spawnAccumMs += dtMs
            var activeNow = activeCount()
            while (spawnAccumMs >= tickMs && activeNow < targetCap) {
                spawnAccumMs -= tickMs
                spawnParticle(
                    season = season,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    visibleWorldW = visibleWorldW,
                    visibleWorldH = visibleWorldH,
                    stormIntensity = storm,
                    shelterBounds = shelterBounds
                )
                activeNow++
            }
            if (spawnAccumMs > tickMs * 2f) {
                spawnAccumMs = 0f
            }
        }

        val rightCullMargin = if (season == WorldSeason.WINTER && storm > 0.2f) 200f else 96f
        for (i in 0 until MAX_SEASON_PARTICLES) {
            if (!active[i]) continue
            val nextAge = ageMs[i] + dtMs
            if (nextAge >= ttlMs[i]) {
                active[i] = false
                continue
            }
            ageMs[i] = nextAge

            val swayFreq = when (season) {
                WorldSeason.SPRING -> 0.0034f
                WorldSeason.AUTUMN -> 0.0042f
                WorldSeason.WINTER -> if (storm > 0.25f) 0.0052f else 0.0028f
                WorldSeason.SUMMER -> 0.0022f
            }
            val swayAmp = when (season) {
                WorldSeason.SPRING -> 14f
                WorldSeason.AUTUMN -> 18f
                WorldSeason.WINTER -> 11f + storm * 24f
                WorldSeason.SUMMER -> 8f
            }
            val prevX = x[i]
            val prevY = y[i]
            val sway = sin((nextAge * swayFreq + swaySeed[i]).toDouble()).toFloat() * swayAmp
            val gustBoostX = if (season == WorldSeason.WINTER && storm > 0.1f) {
                -storm * (45f + 25f * sin((windPhaseSec * 2.1f + swaySeed[i] * 0.4f).toDouble()).toFloat())
            } else {
                0f
            }
            val nextX = prevX + (vx[i] + gustBoostX + sway) * dtSec
            val nextY = prevY + vy[i] * dtSec

            // Kolisi partikel salju dengan atap sirap kayu & dinding samping gubuk Sarang NPC.
            if (season == WorldSeason.WINTER &&
                shelterBounds != null &&
                checkAndBlockAtShelter(prevX, prevY, nextX, nextY, shelterBounds)
            ) {
                active[i] = false
                blockedByShelterCount++
                continue
            }

            x[i] = nextX
            y[i] = nextY

            if (nextY >= groundSurfaceWorldY + 4f ||
                nextX < cameraOriginX - 112f ||
                nextX > cameraOriginX + visibleWorldW + rightCullMargin
            ) {
                active[i] = false
            }
        }

        updateShelterPuffs(dtMs)
    }

    private fun checkAndBlockAtShelter(
        prevX: Float,
        prevY: Float,
        nextX: Float,
        nextY: Float,
        shelter: NestShelterBounds
    ): Boolean {
        // 1. Tabrak permukaan atap sirap kayu miring dari atas.
        if (shelter.isUnderRoofSpan(nextX)) {
            val roofY = shelter.roofSurfaceYAt(nextX)
            if (prevY <= roofY + 6f && nextY >= roofY) {
                spawnShelterPuff(nextX, roofY - 1f)
                return true
            }
        }

        // 2. Tabrak dinding kayu samping kanan (arah datang badai angin dari kanan ke kiri).
        val inWallBandY = nextY >= shelter.roofEavesY - 2f && nextY <= shelter.floorY + 2f
        if (inWallBandY && prevX >= shelter.rightWallX - 3f && nextX <= shelter.rightWallX + 3f) {
            spawnShelterPuff(shelter.rightWallX + 1f, nextY)
            return true
        }

        // 3. Tabrak dinding kayu samping kiri.
        if (inWallBandY && prevX <= shelter.leftWallX + 3f && nextX >= shelter.leftWallX - 3f) {
            spawnShelterPuff(shelter.leftWallX - 1f, nextY)
            return true
        }

        // 4. Pengaman akhir: salju dilarang pernah masuk ke ruang dalam gubuk kayu.
        return shelter.isInsideShelter(nextX, nextY)
    }

    private fun spawnShelterPuff(worldX: Float, worldY: Float) {
        val idx = puffCursor
        puffCursor = (puffCursor + 1) % MAX_SHELTER_PUFFS
        puffActive[idx] = true
        puffX[idx] = worldX
        puffY[idx] = worldY
        puffAgeMs[idx] = 0f
        puffTtlMs[idx] = 220f + nextUnitFloat() * 140f
    }

    private fun updateShelterPuffs(dtMs: Float) {
        for (i in 0 until MAX_SHELTER_PUFFS) {
            if (!puffActive[i]) continue
            val nextAge = puffAgeMs[i] + dtMs
            if (nextAge >= puffTtlMs[i]) {
                puffActive[i] = false
            } else {
                puffAgeMs[i] = nextAge
            }
        }
    }

    private fun computeAutoSnowstormTarget(cycleMs: Float): Float {
        // Siklus 2 menit di Musim Salju: 0..38s salju tenang, 38..48s badai menguat,
        // 48..104s badai salju penuh, 104..120s mereda kembali tenang.
        return when {
            cycleMs < 38_000f -> 0f
            cycleMs < 48_000f -> ((cycleMs - 38_000f) / 10_000f).coerceIn(0f, 1f)
            cycleMs < 104_000f -> 0.88f + 0.12f * sin(((cycleMs - 48_000f) * 0.0005).toDouble()).toFloat()
            else -> (1f - (cycleMs - 104_000f) / 16_000f).coerceIn(0f, 1f)
        }
    }

    private fun spawnParticle(
        season: WorldSeason,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        stormIntensity: Float,
        shelterBounds: NestShelterBounds?
    ) {
        val idx = nextSlot()
        active[idx] = true
        ageMs[idx] = 0f
        swaySeed[idx] = nextUnitFloat() * 6.283f
        val extraRight = if (season == WorldSeason.WINTER && stormIntensity > 0.2f) 170f else 64f
        var spawnX = cameraOriginX - 24f + nextUnitFloat() * (visibleWorldW + extraRight)

        when (season) {
            WorldSeason.SPRING -> {
                x[idx] = spawnX
                y[idx] = cameraOriginY - 6f - nextUnitFloat() * 24f
                vx[idx] = 8f + nextUnitFloat() * 14f
                vy[idx] = 18f + nextUnitFloat() * 16f
                ttlMs[idx] = 4_800f + nextUnitFloat() * 2_800f
                sizePx[idx] = if (nextPositiveInt() % 3 == 0) 2.5f else 1.8f
                colorArgb[idx] = when (nextPositiveInt() % 4) {
                    0 -> 0xFFFFB5D6.toInt()
                    1 -> 0xFFFFD8EC.toInt()
                    2 -> 0xFFFF8BB8.toInt()
                    else -> 0xFFFFF4FA.toInt()
                }
            }
            WorldSeason.SUMMER -> {
                x[idx] = spawnX
                y[idx] = cameraOriginY + visibleWorldH * (0.18f + nextUnitFloat() * 0.70f)
                vx[idx] = 6f + nextUnitFloat() * 12f
                vy[idx] = -2f + nextSignedFloat() * 5f
                ttlMs[idx] = 3_400f + nextUnitFloat() * 2_200f
                sizePx[idx] = if (nextPositiveInt() % 3 == 0) 2f else 1.4f
                colorArgb[idx] = when (nextPositiveInt() % 3) {
                    0 -> 0xFFFFE896.toInt()
                    1 -> 0xFFFFC45C.toInt()
                    else -> 0xFFFFF7CC.toInt()
                }
            }
            WorldSeason.AUTUMN -> {
                x[idx] = spawnX
                y[idx] = cameraOriginY - 8f - nextUnitFloat() * 24f
                vx[idx] = -10f - nextUnitFloat() * 18f
                vy[idx] = 24f + nextUnitFloat() * 20f
                ttlMs[idx] = 4_200f + nextUnitFloat() * 2_400f
                sizePx[idx] = if (nextPositiveInt() % 2 == 0) 2.6f else 2.0f
                colorArgb[idx] = when (nextPositiveInt() % 4) {
                    0 -> 0xFFFF8C32.toInt()
                    1 -> 0xFFE6482E.toInt()
                    2 -> 0xFFFFB838.toInt()
                    else -> 0xFFC84020.toInt()
                }
            }
            WorldSeason.WINTER -> {
                // Saat badai salju kencang, sebagian partikel juga masuk miring dari sisi kanan viewport
                // agar badai terasa penuh dan langsung menabrak dinding kanan gubuk kayu!
                val spawnFromRightEdge = stormIntensity > 0.35f && nextPositiveInt() % 3 == 0
                var spawnY: Float
                if (spawnFromRightEdge) {
                    spawnX = cameraOriginX + visibleWorldW + 8f + nextUnitFloat() * 72f
                    spawnY = cameraOriginY + nextUnitFloat() * (visibleWorldH * 0.82f)
                } else {
                    spawnY = cameraOriginY - 8f - nextUnitFloat() * 28f
                }
                if (shelterBounds != null && shelterBounds.isInsideShelter(spawnX, spawnY)) {
                    spawnY = shelterBounds.roofPeakY - 12f
                }
                x[idx] = spawnX
                y[idx] = spawnY
                vx[idx] = if (stormIntensity > 0.15f) {
                    -(24f + stormIntensity * 115f + nextUnitFloat() * (18f + stormIntensity * 45f))
                } else {
                    -6f + nextSignedFloat() * 8f
                }
                vy[idx] = 22f + stormIntensity * 58f + nextUnitFloat() * (18f + stormIntensity * 32f)
                ttlMs[idx] = if (stormIntensity > 0.35f) {
                    3_400f + nextUnitFloat() * 2_000f
                } else {
                    5_200f + nextUnitFloat() * 2_800f
                }
                sizePx[idx] = if (nextPositiveInt() % 3 == 0) 2.4f else 1.5f
                colorArgb[idx] = when (nextPositiveInt() % 3) {
                    0 -> 0xFFFFFFFF.toInt()
                    1 -> 0xFFDFF4FF.toInt()
                    else -> 0xFFB8E4FF.toInt()
                }
            }
        }
    }

    private fun approach(current: Float, target: Float, maxDelta: Float): Float {
        return when {
            current < target -> (current + maxDelta).coerceAtMost(target)
            current > target -> (current - maxDelta).coerceAtLeast(target)
            else -> target
        }
    }

    private fun nextSlot(): Int {
        for (offset in 0 until MAX_SEASON_PARTICLES) {
            val probe = (writeCursor + offset) % MAX_SEASON_PARTICLES
            if (!active[probe]) {
                writeCursor = (probe + 1) % MAX_SEASON_PARTICLES
                return probe
            }
        }
        val fallback = writeCursor
        writeCursor = (writeCursor + 1) % MAX_SEASON_PARTICLES
        return fallback
    }

    private fun nextPositiveInt(): Int {
        var s = rngState
        s = s xor (s shl 13)
        s = s xor (s ushr 17)
        s = s xor (s shl 5)
        rngState = s
        return s and 0x7FFFFFFF
    }

    private fun nextUnitFloat(): Float = (nextPositiveInt() % 10_000) / 10_000f

    private fun nextSignedFloat(): Float = nextUnitFloat() * 2f - 1f

    companion object {
        const val MAX_SEASON_PARTICLES = 160
        const val MAX_SHELTER_PUFFS = 24
        const val SNOWSTORM_ACTIVE_THRESHOLD = 0.28f
        private const val AUTO_WINTER_STORM_CYCLE_MS = 120_000f
    }
}
