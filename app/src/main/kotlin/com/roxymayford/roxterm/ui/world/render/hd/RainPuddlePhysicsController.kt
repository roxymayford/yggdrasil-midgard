package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.abs
import kotlin.math.exp

/**
 * Pengontrol fisika **Genangan Air Hujan (*Rain Puddles*)** bebas-alokasi di jalur 60 Hz,
 * aktif khusus saat hujan pada opsi grafik `EXTREME` dan `MAX`.
 *
 * Fitur fisika:
 * - Cekungan genangan deterministik hanya terbentuk di permukaan tanah terbuka zona Bumi
 *   (secara fisik menghindari kolam Danau dan ruang terlindung atap kayu Gubuk Sarang NPC).
 * - Akumulasi air perlahan naik mengikuti intensitas hujan dan tetesan hujan yang mendarat di cekungan,
 *   lalu menguap alami ketika hujan reda atau mengering/membeku saat musim Salju.
 * - Gelombang riak konsentris berfisika (`radius(t) = v * t`, redaman eksponensial `exp(-d * t)`)
 *   dipicu oleh tetesan hujan, langkah kaki pemain, pendaratan lompatan, dan langkah NPC roaming.
 */
class RainPuddlePhysicsController {

    val puddleCenterX = FloatArray(MAX_PUDDLES)
    val puddleHalfWidth = FloatArray(MAX_PUDDLES)
    val puddleMaxDepthPx = FloatArray(MAX_PUDDLES)
    val puddleWaterLevel = FloatArray(MAX_PUDDLES)
    val puddleFillRate = FloatArray(MAX_PUDDLES)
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

    private var initializedWorldWidth: Int = -1
    private var initializedCenterTile: Int = -1
    private var rippleCursor: Int = 0
    private var playerStepCooldownSec: Float = 0f
    private var npcStepCooldownSec: Float = 0f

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
        clearRipples()

        val tileSize = RealmLayout.TILE_SIZE.toFloat()
        val earthMinX = (world.zoneBounds.hellEndTileX + 2) * tileSize
        val earthMaxX = (world.zoneBounds.heavenStartTileX - 2) * tileSize
        val lakeLeft = world.lakeLeftWorldX - 18f
        val lakeRight = world.lakeRightWorldX + 18f
        val shelterLeft = world.nestShelter.leftWallX - 8f
        val shelterRight = world.nestShelter.rightWallX + 8f
        val whiteDoorLeft = world.whiteDoorX - 24f
        val whiteDoorRight = world.whiteDoorX + 24f

        // Sebar cekungan genangan alami dengan jarak organik sepanjang dataran Bumi.
        var cursorX = earthMinX + 36f
        var seed = 0x4F1BBCDC
        while (cursorX < earthMaxX - 36f && puddleCount < MAX_PUDDLES) {
            seed = nextSeed(seed)
            val halfW = 16f + ((seed and 0xFF) / 255f) * 20f
            val left = cursorX - halfW
            val right = cursorX + halfW

            val overlapsLake = right >= lakeLeft && left <= lakeRight
            val overlapsShelter = right >= shelterLeft && left <= shelterRight
            val overlapsDoor = right >= whiteDoorLeft && left <= whiteDoorRight
            if (!overlapsLake && !overlapsShelter && !overlapsDoor) {
                val idx = puddleCount
                puddleCenterX[idx] = cursorX
                puddleHalfWidth[idx] = halfW
                puddleMaxDepthPx[idx] = 3.0f + (((seed ushr 8) and 0xFF) / 255f) * 2.2f
                puddleWaterLevel[idx] = 0f
                puddleFillRate[idx] = 0.78f + (((seed ushr 16) and 0xFF) / 255f) * 0.44f
                puddleCount = idx + 1
            }

            seed = nextSeed(seed)
            cursorX += 84f + ((seed and 0xFF) / 255f) * 62f
        }
    }

    fun clear() {
        for (i in 0 until puddleCount) {
            puddleWaterLevel[i] = 0f
        }
        clearRipples()
        playerStepCooldownSec = 0f
        npcStepCooldownSec = 0f
    }

    private fun clearRipples() {
        for (i in 0 until MAX_RIPPLES) {
            rippleActive[i] = false
        }
        rippleCursor = 0
    }

    /** Memajukan akumulasi, penguapan, dan propagasi gelombang riak genangan satu langkah [dtSec]. */
    fun step(
        dtSec: Float,
        world: RealmWorld,
        enabled: Boolean,
        rainIntensity: Float,
        activeSeason: WorldSeason
    ) {
        if (dtSec <= 0f) return
        ensureInitialized(world)

        if (playerStepCooldownSec > 0f) {
            playerStepCooldownSec = (playerStepCooldownSec - dtSec).coerceAtLeast(0f)
        }
        if (npcStepCooldownSec > 0f) {
            npcStepCooldownSec = (npcStepCooldownSec - dtSec).coerceAtLeast(0f)
        }

        val canHoldLiquid = enabled && activeSeason != WorldSeason.WINTER
        val clampedRain = if (canHoldLiquid) rainIntensity.coerceIn(0f, 1f) else 0f

        for (i in 0 until puddleCount) {
            val current = puddleWaterLevel[i]
            val next = if (!canHoldLiquid) {
                (current - FAST_CLEAR_RATE_PER_SEC * dtSec).coerceAtLeast(0f)
            } else if (clampedRain > 0.04f) {
                // Genangan terisi cepat saat hujan deras, target penuh saat rainIntensity >= 0.45.
                val targetLevel = ((clampedRain - 0.04f) / 0.50f).coerceIn(0.22f, 1f)
                val rate = (FILL_RATE_PER_SEC * clampedRain * puddleFillRate[i])
                if (current < targetLevel) {
                    (current + rate * dtSec).coerceAtMost(targetLevel)
                } else {
                    (current - EVAPORATE_RATE_PER_SEC * 0.35f * dtSec).coerceAtLeast(targetLevel)
                }
            } else {
                // Menguap perlahan setelah hujan reda agar genangan tetap terasa hidup sejenak.
                (current - EVAPORATE_RATE_PER_SEC * dtSec).coerceAtLeast(0f)
            }
            puddleWaterLevel[i] = next
        }

        // Perbarui propagasi & redaman eksponensial seluruh riak aktif.
        for (i in 0 until MAX_RIPPLES) {
            if (!rippleActive[i]) continue
            val nextAge = rippleAgeSec[i] + dtSec
            val pIdx = ripplePuddleIdx[i]
            if (nextAge >= rippleMaxAgeSec[i] || pIdx !in 0 until puddleCount || puddleWaterLevel[pIdx] <= 0.04f) {
                rippleActive[i] = false
            } else {
                rippleAgeSec[i] = nextAge
            }
        }
    }

    /** Dipanggil saat tetesan hujan jatuh ke permukaan tanah Bumi di [worldX]. */
    fun onRaindropImpact(worldX: Float) {
        val idx = findPuddleAt(worldX, minWaterLevel = 0.12f)
        if (idx < 0) return
        // Tetesan langsung menambah sedikit volume air lokal & memicu riak konsentris kecil.
        puddleWaterLevel[idx] = (puddleWaterLevel[idx] + 0.012f).coerceAtMost(1f)
        spawnRipple(
            puddleIdx = idx,
            worldX = worldX,
            waveSpeed = 24f,
            maxAgeSec = 0.58f,
            initialAmp = 0.58f
        )
    }

    /**
     * Evaluasi interaksi langkah kaki di atas genangan; mengembalikan `true` bila cipratan air perlu dipancarkan.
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
        val idx = findPuddleAt(worldX, minWaterLevel = 0.18f)
        if (idx < 0) return false

        if (isPlayer) {
            if (playerStepCooldownSec > 0f) return false
            playerStepCooldownSec = PLAYER_STEP_RIPPLE_COOLDOWN_SEC
        } else {
            if (npcStepCooldownSec > 0f) return false
            npcStepCooldownSec = NPC_STEP_RIPPLE_COOLDOWN_SEC
        }

        val speedNorm = (moveSpeedAbs / 160f).coerceIn(0.35f, 1.15f)
        spawnRipple(
            puddleIdx = idx,
            worldX = worldX,
            waveSpeed = if (isPlayer) 32f * speedNorm else 26f * speedNorm,
            maxAgeSec = if (isPlayer) 0.72f else 0.56f,
            initialAmp = if (isPlayer) (0.72f * speedNorm).coerceAtMost(1f) else 0.48f
        )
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
        val idx = findPuddleAt(worldX, minWaterLevel = 0.14f)
        if (idx < 0) return 0f
        val intensity = (impactSpeed / 360f).coerceIn(0.35f, 1f)
        spawnRipple(
            puddleIdx = idx,
            worldX = worldX,
            waveSpeed = 36f + intensity * 16f,
            maxAgeSec = 0.78f + intensity * 0.24f,
            initialAmp = (0.75f + intensity * 0.25f).coerceAtMost(1f)
        )
        return intensity * puddleWaterLevel[idx]
    }

    /** Mengembalikan indeks genangan yang mencakup [worldX] dengan tinggi air `>= minWaterLevel`, atau `-1`. */
    fun findPuddleAt(worldX: Float, minWaterLevel: Float = 0.05f): Int {
        for (i in 0 until puddleCount) {
            val level = puddleWaterLevel[i]
            if (level < minWaterLevel) continue
            val effectiveHalfW = puddleHalfWidth[i] * (0.45f + 0.55f * level)
            if (abs(worldX - puddleCenterX[i]) <= effectiveHalfW) {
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
        val damp = exp((-norm * 2.6f).toDouble()).toFloat()
        return (rippleInitialAmp[rippleIdx] * damp * (1f - norm)).coerceIn(0f, 1f)
    }

    fun hasVisiblePuddles(): Boolean {
        for (i in 0 until puddleCount) {
            if (puddleWaterLevel[i] > 0.03f) return true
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

    fun maxWaterLevel(): Float {
        var maxVal = 0f
        for (i in 0 until puddleCount) {
            if (puddleWaterLevel[i] > maxVal) maxVal = puddleWaterLevel[i]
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

    private fun nextSeed(state: Int): Int {
        var s = state
        s = s xor (s shl 13)
        s = s xor (s ushr 17)
        s = s xor (s shl 5)
        return s
    }

    companion object {
        const val MAX_PUDDLES = 16
        const val MAX_RIPPLES = 32
        private const val FILL_RATE_PER_SEC = 0.14f
        private const val EVAPORATE_RATE_PER_SEC = 0.045f
        private const val FAST_CLEAR_RATE_PER_SEC = 0.45f
        private const val PLAYER_STEP_RIPPLE_COOLDOWN_SEC = 0.16f
        private const val NPC_STEP_RIPPLE_COOLDOWN_SEC = 0.28f
    }
}
