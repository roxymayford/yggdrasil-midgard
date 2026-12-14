package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Pengontrol fisika **Genangan Air Hujan (*Refined Rain Puddles*)** bebas-alokasi di jalur 60 Hz,
 * aktif khusus saat hujan pada opsi grafik `EXTREME` dan `MAX`.
 *
 * Fitur fisika nyata:
 * 1. **Cekungan Cekung 2-Fase (`soilWetness` + `waterLevel`):** tanah lembap membasah lebih dulu di
 *    cekungan tanah terbuka Bumi (selalu menghindari Danau & ruang dalam Gubuk kayu), lalu cermin air
 *    melebar secara cekung (`radius ∝ sqrt(waterLevel)`). Ketika hujan berhenti, air menguap menyusut
 *    ke tengah sementara cincin tanah basah mengering lebih lambat.
 * 2. **Gelombang Riak Interferensi + Mahkota Cipratan (*Crown Splashes*):** tetesan hujan, langkah kaki,
 *    dan pendaratan memicu gelombang riak konsentris teredam eksponensial dan mahkota air mikro di titik jatuh.
 * 3. **Jejak Sepatu Basah (*Trailing Wet Footprints*):** ketika pemain keluar dari genangan air,
 *    sepatu basah meninggalkan jejak lembap tipis yang perlahan mengering di permukaan tanah.
 */
class RainPuddlePhysicsController {

    val puddleCenterX = FloatArray(MAX_PUDDLES)
    val puddleHalfWidth = FloatArray(MAX_PUDDLES)
    val puddleMaxDepthPx = FloatArray(MAX_PUDDLES)
    val puddleWaterLevel = FloatArray(MAX_PUDDLES)
    val puddleSoilWetness = FloatArray(MAX_PUDDLES)
    val puddleFillRate = FloatArray(MAX_PUDDLES)
    val puddleSeed = FloatArray(MAX_PUDDLES)
    var puddleCount: Int = 0
        private set

    // Ring buffer gelombang riak air pada permukaan genangan (0 alokasi).
    val rippleActive = BooleanArray(MAX_RIPPLES)
    val ripplePuddleIdx = IntArray(MAX_RIPPLES)
    val rippleWorldX = FloatArray(MAX_RIPPLES)
    val rippleAgeSec = FloatArray(MAX_RIPPLES)
    val rippleMaxAgeSec = FloatArray(MAX_RIPPLES)
    val rippleWaveSpeed = FloatArray(MAX_RIPPLES)
    val rippleInitialAmp = FloatArray(MAX_RIPPLES)

    // Ring buffer mahkota cipratan mikro (raindrop crown) tepat di permukaan genangan.
    val crownActive = BooleanArray(MAX_CROWNS)
    val crownWorldX = FloatArray(MAX_CROWNS)
    val crownAgeSec = FloatArray(MAX_CROWNS)
    val crownMaxAgeSec = FloatArray(MAX_CROWNS)
    val crownScale = FloatArray(MAX_CROWNS)

    // Ring buffer jejak sepatu basah saat pemain baru melangkah keluar dari genangan air.
    val wetPrintActive = BooleanArray(MAX_WET_PRINTS)
    val wetPrintWorldX = FloatArray(MAX_WET_PRINTS)
    val wetPrintAgeSec = FloatArray(MAX_WET_PRINTS)
    val wetPrintMaxAgeSec = FloatArray(MAX_WET_PRINTS)
    val wetPrintStrength = FloatArray(MAX_WET_PRINTS)

    var playerWetBootsSec: Float = 0f
        private set

    private var initializedWorldWidth: Int = -1
    private var initializedCenterTile: Int = -1
    private var rippleCursor: Int = 0
    private var crownCursor: Int = 0
    private var wetPrintCursor: Int = 0
    private var playerStepCooldownSec: Float = 0f
    private var npcStepCooldownSec: Float = 0f
    private var lastWetPrintX: Float = Float.NaN

    /** Menginisialisasi cekungan genangan di permukaan terbuka zona Bumi bila peta berubah. */
    fun ensureInitialized(world: RealmWorld) {
        val width = world.tileMap.width
        val center = world.zoneBounds.centerTileX
        if (width == initializedWorldWidth && center == initializedCenterTile && puddleCount > 0) {
            return
        }
        initializedWorldWidth = width
        initializedCenterTile = center
        puddleCount = 0
        clearTransientEffects()

        val tileSize = RealmLayout.TILE_SIZE.toFloat()
        val earthMinX = (world.zoneBounds.hellEndTileX + 2) * tileSize
        val earthMaxX = (world.zoneBounds.heavenStartTileX - 2) * tileSize
        val lakeLeft = world.lakeLeftWorldX - 20f
        val lakeRight = world.lakeRightWorldX + 20f
        val shelterLeft = world.nestShelter.leftWallX - 8f
        val shelterRight = world.nestShelter.rightWallX + 8f
        val whiteDoorLeft = world.whiteDoorX - 24f
        val whiteDoorRight = world.whiteDoorX + 24f

        // Sebar cekungan genangan organik dengan variasi lebar 42..92 px sepanjang dataran Bumi.
        var cursorX = earthMinX + 34f
        var seed = 0x4F1BBCDC
        while (cursorX < earthMaxX - 36f && puddleCount < MAX_PUDDLES) {
            seed = nextSeed(seed)
            val halfW = 21f + ((seed and 0xFF) / 255f) * 25f
            val left = cursorX - halfW
            val right = cursorX + halfW

            val overlapsLake = right >= lakeLeft && left <= lakeRight
            val overlapsShelter = right >= shelterLeft && left <= shelterRight
            val overlapsDoor = right >= whiteDoorLeft && left <= whiteDoorRight
            if (!overlapsLake && !overlapsShelter && !overlapsDoor) {
                val idx = puddleCount
                puddleCenterX[idx] = cursorX
                puddleHalfWidth[idx] = halfW
                puddleMaxDepthPx[idx] = 2.6f + (((seed ushr 8) and 0xFF) / 255f) * 1.9f
                puddleWaterLevel[idx] = 0f
                puddleSoilWetness[idx] = 0f
                puddleFillRate[idx] = 0.80f + (((seed ushr 16) and 0xFF) / 255f) * 0.42f
                puddleSeed[idx] = (((seed ushr 4) and 0x3FF) / 100f) + 0.5f
                puddleCount = idx + 1
            }

            seed = nextSeed(seed)
            cursorX += halfW + 64f + ((seed and 0xFF) / 255f) * 48f
        }
    }

    fun clear() {
        for (i in 0 until puddleCount) {
            puddleWaterLevel[i] = 0f
            puddleSoilWetness[i] = 0f
        }
        clearTransientEffects()
    }

    private fun clearTransientEffects() {
        for (i in 0 until MAX_RIPPLES) rippleActive[i] = false
        for (i in 0 until MAX_CROWNS) crownActive[i] = false
        for (i in 0 until MAX_WET_PRINTS) wetPrintActive[i] = false
        rippleCursor = 0
        crownCursor = 0
        wetPrintCursor = 0
        playerStepCooldownSec = 0f
        npcStepCooldownSec = 0f
        playerWetBootsSec = 0f
        lastWetPrintX = Float.NaN
    }

    /** Memajukan akumulasi cekung, penguapan, propagasi riak, mahkota cipratan, & jejak sepatu basah. */
    fun step(
        dtSec: Float,
        world: RealmWorld,
        enabled: Boolean,
        rainIntensity: Float,
        activeSeason: WorldSeason
    ) {
        if (dtSec <= 0f) return
        ensureInitialized(world)
        val clampedDt = dtSec.coerceAtMost(0.1f)

        if (playerStepCooldownSec > 0f) {
            playerStepCooldownSec = (playerStepCooldownSec - clampedDt).coerceAtLeast(0f)
        }
        if (npcStepCooldownSec > 0f) {
            npcStepCooldownSec = (npcStepCooldownSec - clampedDt).coerceAtLeast(0f)
        }
        if (playerWetBootsSec > 0f) {
            playerWetBootsSec = (playerWetBootsSec - clampedDt).coerceAtLeast(0f)
        }

        val canHoldLiquid = enabled && activeSeason != WorldSeason.WINTER
        val clampedRain = if (canHoldLiquid) rainIntensity.coerceIn(0f, 1f) else 0f

        for (i in 0 until puddleCount) {
            val curWater = puddleWaterLevel[i]
            val curSoil = puddleSoilWetness[i]
            if (!canHoldLiquid) {
                puddleWaterLevel[i] = (curWater - FAST_CLEAR_RATE_PER_SEC * clampedDt).coerceAtLeast(0f)
                puddleSoilWetness[i] = (curSoil - FAST_CLEAR_RATE_PER_SEC * 0.85f * clampedDt).coerceAtLeast(0f)
            } else if (clampedRain > 0.04f) {
                // Fase 1: tanah lembap membasah lebih cepat sebelum cermin air penuh.
                val targetSoil = ((clampedRain - 0.02f) / 0.35f).coerceIn(0.32f, 1f)
                val nextSoil = if (curSoil < targetSoil) {
                    (curSoil + SOIL_WET_RATE_PER_SEC * clampedRain * puddleFillRate[i] * clampedDt)
                        .coerceAtMost(targetSoil)
                } else {
                    curSoil
                }
                puddleSoilWetness[i] = nextSoil

                // Fase 2: cermin air terisi setelah tanah mulai jenuh lembap.
                val targetWater = ((clampedRain - 0.04f) / 0.48f).coerceIn(0.24f, 1f)
                val poolRate = FILL_RATE_PER_SEC * clampedRain * puddleFillRate[i] * (0.45f + 0.55f * nextSoil)
                puddleWaterLevel[i] = if (curWater < targetWater) {
                    (curWater + poolRate * clampedDt).coerceAtMost(targetWater)
                } else {
                    (curWater - EVAPORATE_RATE_PER_SEC * 0.30f * clampedDt).coerceAtLeast(targetWater)
                }
            } else {
                // Air menguap menyusut lebih dulu; cincin tanah lembap bertahan sedikit lebih lama!
                val nextWater = (curWater - EVAPORATE_RATE_PER_SEC * clampedDt).coerceAtLeast(0f)
                puddleWaterLevel[i] = nextWater
                val soilFloor = (nextWater * 1.15f).coerceAtMost(1f)
                val nextSoil = (curSoil - SOIL_DRY_RATE_PER_SEC * clampedDt).coerceAtLeast(soilFloor)
                puddleSoilWetness[i] = nextSoil
            }
        }

        // Perbarui propagasi & redaman eksponensial seluruh riak aktif.
        for (i in 0 until MAX_RIPPLES) {
            if (!rippleActive[i]) continue
            val nextAge = rippleAgeSec[i] + clampedDt
            val pIdx = ripplePuddleIdx[i]
            if (nextAge >= rippleMaxAgeSec[i] || pIdx !in 0 until puddleCount || puddleWaterLevel[pIdx] <= 0.05f) {
                rippleActive[i] = false
            } else {
                rippleAgeSec[i] = nextAge
            }
        }

        // Perbarui mahkota cipratan mikro tetes hujan di permukaan genangan.
        for (i in 0 until MAX_CROWNS) {
            if (!crownActive[i]) continue
            val nextAge = crownAgeSec[i] + clampedDt
            if (nextAge >= crownMaxAgeSec[i]) {
                crownActive[i] = false
            } else {
                crownAgeSec[i] = nextAge
            }
        }

        // Perbarui pengeringan jejak sepatu basah di tanah.
        for (i in 0 until MAX_WET_PRINTS) {
            if (!wetPrintActive[i]) continue
            val nextAge = wetPrintAgeSec[i] + clampedDt
            if (nextAge >= wetPrintMaxAgeSec[i]) {
                wetPrintActive[i] = false
            } else {
                wetPrintAgeSec[i] = nextAge
            }
        }
    }

    /** Dipanggil saat tetesan hujan jatuh ke permukaan tanah Bumi di [worldX]. */
    fun onRaindropImpact(worldX: Float) {
        val idx = findPuddleAt(worldX, minWaterLevel = 0.10f)
        if (idx < 0) return
        puddleWaterLevel[idx] = (puddleWaterLevel[idx] + 0.014f).coerceAtMost(1f)
        puddleSoilWetness[idx] = (puddleSoilWetness[idx] + 0.020f).coerceAtMost(1f)
        spawnRipple(
            puddleIdx = idx,
            worldX = worldX,
            waveSpeed = 23f,
            maxAgeSec = 0.62f,
            initialAmp = 0.62f
        )
        spawnCrown(worldX = worldX, scale = 0.85f)
    }

    /**
     * Evaluasi interaksi langkah kaki di atas genangan (dan jejak sepatu basah saat melangkah keluar).
     * Mengembalikan `true` bila cipratan air genangan perlu dipancarkan.
     */
    fun onEntityFootstep(
        worldX: Float,
        worldY: Float,
        groundSurfaceWorldY: Float,
        moveSpeedAbs: Float,
        isPlayer: Boolean
    ): Boolean {
        if (abs(worldY - groundSurfaceWorldY) > 6f) return false
        if (moveSpeedAbs < 24f) return false
        val idx = findPuddleAt(worldX, minWaterLevel = 0.16f)

        if (idx < 0) {
            // Bila pemain baru keluar dari genangan dengan sepatu masih basah, tinggalkan jejak lembap tipis!
            if (isPlayer && playerWetBootsSec > 0.15f) {
                val movedEnough = lastWetPrintX.isNaN() || abs(worldX - lastWetPrintX) >= WET_PRINT_SPACING_WORLD
                if (movedEnough) {
                    val strength = (playerWetBootsSec / MAX_WET_BOOTS_SEC).coerceIn(0.18f, 0.85f)
                    spawnWetPrint(worldX = worldX, strength = strength)
                    lastWetPrintX = worldX
                }
            }
            return false
        }

        if (isPlayer) {
            playerWetBootsSec = MAX_WET_BOOTS_SEC
            lastWetPrintX = worldX
            if (playerStepCooldownSec > 0f) return false
            playerStepCooldownSec = PLAYER_STEP_RIPPLE_COOLDOWN_SEC
        } else {
            if (npcStepCooldownSec > 0f) return false
            npcStepCooldownSec = NPC_STEP_RIPPLE_COOLDOWN_SEC
        }

        val speedNorm = (moveSpeedAbs / 160f).coerceIn(0.35f, 1.18f)
        spawnRipple(
            puddleIdx = idx,
            worldX = worldX,
            waveSpeed = if (isPlayer) 34f * speedNorm else 26f * speedNorm,
            maxAgeSec = if (isPlayer) 0.78f else 0.58f,
            initialAmp = if (isPlayer) (0.76f * speedNorm).coerceAtMost(1f) else 0.50f
        )
        spawnCrown(worldX = worldX, scale = if (isPlayer) 1.05f * speedNorm else 0.72f)
        return true
    }

    /**
     * Evaluasi pendaratan lompatan (atau lompatan keluar) di atas genangan; mengembalikan intensitas cipratan (`0f..1f`).
     */
    fun onEntityImpact(
        worldX: Float,
        worldY: Float,
        groundSurfaceWorldY: Float,
        impactSpeed: Float
    ): Float {
        if (abs(worldY - groundSurfaceWorldY) > 8f) return 0f
        val idx = findPuddleAt(worldX, minWaterLevel = 0.12f)
        if (idx < 0) return 0f
        playerWetBootsSec = MAX_WET_BOOTS_SEC
        lastWetPrintX = worldX
        val intensity = (impactSpeed / 360f).coerceIn(0.35f, 1f)
        spawnRipple(
            puddleIdx = idx,
            worldX = worldX,
            waveSpeed = 38f + intensity * 18f,
            maxAgeSec = 0.84f + intensity * 0.24f,
            initialAmp = (0.80f + intensity * 0.20f).coerceAtMost(1f)
        )
        spawnCrown(worldX = worldX, scale = 1.25f + intensity * 0.65f)
        return intensity * puddleWaterLevel[idx]
    }

    /** Lebar setengah cermin air aktual mengikuti hukum cekungan cekung (`∝ sqrt(waterLevel)`). */
    fun effectiveWaterHalfWidth(puddleIdx: Int): Float {
        val level = puddleWaterLevel[puddleIdx].coerceIn(0f, 1f)
        val fillFrac = ((level - 0.06f) / 0.94f).coerceIn(0f, 1f)
        return puddleHalfWidth[puddleIdx] * (0.30f + 0.62f * sqrt(fillFrac.toDouble()).toFloat())
    }

    /** Mengembalikan indeks genangan yang mencakup [worldX] dengan tinggi air `>= minWaterLevel`, atau `-1`. */
    fun findPuddleAt(worldX: Float, minWaterLevel: Float = 0.05f): Int {
        for (i in 0 until puddleCount) {
            val level = puddleWaterLevel[i]
            if (level < minWaterLevel) continue
            if (abs(worldX - puddleCenterX[i]) <= effectiveWaterHalfWidth(i)) {
                return i
            }
        }
        return -1
    }

    /** Menghitung radius gelombang riak (piksel dunia) saat ini untuk slot [rippleIdx]. */
    fun rippleRadiusWorld(rippleIdx: Int): Float =
        rippleAgeSec[rippleIdx] * rippleWaveSpeed[rippleIdx]

    /** Menghitung amplitudo teredam eksponensial (`0f..1f`) untuk slot [rippleIdx]. */
    fun rippleCurrentStrength(rippleIdx: Int): Float {
        val age = rippleAgeSec[rippleIdx]
        val maxAge = rippleMaxAgeSec[rippleIdx].coerceAtLeast(0.05f)
        val norm = (age / maxAge).coerceIn(0f, 1f)
        val damp = exp((-norm * 2.4f).toDouble()).toFloat()
        return (rippleInitialAmp[rippleIdx] * damp * (1f - norm)).coerceIn(0f, 1f)
    }

    fun hasVisiblePuddles(): Boolean {
        for (i in 0 until puddleCount) {
            if (puddleWaterLevel[i] > 0.02f || puddleSoilWetness[i] > 0.03f) return true
        }
        for (i in 0 until MAX_WET_PRINTS) {
            if (wetPrintActive[i]) return true
        }
        return false
    }

    fun activeRippleCount(): Int {
        var count = 0
        for (i in 0 until MAX_RIPPLES) {
            if (rippleActive[i]) count++
        }
        return count
    }

    fun activeWetPrintCount(): Int {
        var count = 0
        for (i in 0 until MAX_WET_PRINTS) {
            if (wetPrintActive[i]) count++
        }
        return count
    }

    fun maxWaterLevel(): Float {
        var maxVal = 0f
        for (i in 0 until puddleCount) {
            if (puddleWaterLevel[i] > maxVal) maxVal = puddleWaterLevel[i]
        }
        return maxVal
    }

    fun maxSoilWetness(): Float {
        var maxVal = 0f
        for (i in 0 until puddleCount) {
            if (puddleSoilWetness[i] > maxVal) maxVal = puddleSoilWetness[i]
        }
        return maxVal
    }

    private fun spawnRipple(
        puddleIdx: Int,
        worldX: Float,
        waveSpeed: Float,
        maxAgeSec: Float,
        initialAmp: Float
    ) {
        val slot = rippleCursor
        rippleCursor = (rippleCursor + 1) % MAX_RIPPLES
        rippleActive[slot] = true
        ripplePuddleIdx[slot] = puddleIdx
        rippleWorldX[slot] = worldX
        rippleAgeSec[slot] = 0f
        rippleMaxAgeSec[slot] = maxAgeSec
        rippleWaveSpeed[slot] = waveSpeed
        rippleInitialAmp[slot] = initialAmp.coerceIn(0.1f, 1f)
    }

    private fun spawnCrown(worldX: Float, scale: Float) {
        val slot = crownCursor
        crownCursor = (crownCursor + 1) % MAX_CROWNS
        crownActive[slot] = true
        crownWorldX[slot] = worldX
        crownAgeSec[slot] = 0f
        crownMaxAgeSec[slot] = 0.22f
        crownScale[slot] = scale.coerceIn(0.5f, 2.0f)
    }

    private fun spawnWetPrint(worldX: Float, strength: Float) {
        val slot = wetPrintCursor
        wetPrintCursor = (wetPrintCursor + 1) % MAX_WET_PRINTS
        wetPrintActive[slot] = true
        wetPrintWorldX[slot] = worldX
        wetPrintAgeSec[slot] = 0f
        wetPrintMaxAgeSec[slot] = WET_PRINT_LIFETIME_SEC
        wetPrintStrength[slot] = strength
    }

    private fun nextSeed(state: Int): Int {
        var s = state
        s = s xor (s shl 13)
        s = s xor (s ushr 17)
        s = s xor (s shl 5)
        return s
    }

    companion object {
        const val MAX_PUDDLES = 20
        const val MAX_RIPPLES = 40
        const val MAX_CROWNS = 24
        const val MAX_WET_PRINTS = 16
        private const val SOIL_WET_RATE_PER_SEC = 0.24f
        private const val SOIL_DRY_RATE_PER_SEC = 0.026f
        private const val FILL_RATE_PER_SEC = 0.15f
        private const val EVAPORATE_RATE_PER_SEC = 0.048f
        private const val FAST_CLEAR_RATE_PER_SEC = 0.45f
        private const val PLAYER_STEP_RIPPLE_COOLDOWN_SEC = 0.15f
        private const val NPC_STEP_RIPPLE_COOLDOWN_SEC = 0.26f
        private const val MAX_WET_BOOTS_SEC = 3.2f
        private const val WET_PRINT_SPACING_WORLD = 14f
        private const val WET_PRINT_LIFETIME_SEC = 2.8f
    }
}
