package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.FishDropTable
import com.roxymayford.roxterm.domain.model.FishRarity
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.ui.world.render.hd.LakeWaterRenderer
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.abs
import kotlin.math.sin

/**
 * Fase mesin status memancing di Danau Bumi:
 * `IDLE` -> `CASTING` (lempar kail melengkung) -> `WAITING` (pelampung mengapung menunggu)
 * -> `BITE` (ikan menyambar, tanda `!` muncul!) -> `REELING` (ikan melompat ke tangan pemain) -> `IDLE`.
 */
enum class FishingPhase {
    IDLE,
    CASTING,
    WAITING,
    BITE,
    REELING
}

/**
 * Hasil permintaan memulai lemparan pancing dari posisi pemain saat ini.
 */
enum class FishingCastOutcome {
    STARTED,
    LAKE_FROZEN,
    NOT_AT_SHORE
}

/**
 * Hasil satu langkah simulasi memancing untuk memicu partikel cipratan, getaran kamera,
 * penambahan ikan ke inventory, dan pesan notifikasi tanpa alokasi pada frame idle.
 */
data class FishingStepResult(
    val splashWorldX: Float? = null,
    val splashWorldY: Float? = null,
    val biteTriggered: Boolean = false,
    val caughtFish: FishSpecies? = null,
    val noticeMessage: String? = null,
    val cameraTrauma: Float = 0f,
    val overrideFacingRight: Boolean? = null
)

/**
 * Pengontrol simulasi memancing murni Kotlin (bebas dependensi Android) dengan RNG deterministik,
 * jendela tarikan ramah layar sentuh (`2.4 dtk`), pelacakan riak air danau, serta pembatalan
 * otomatis yang aman saat pemain bergerak, berganti item, atau danau membeku di musim Salju.
 */
class FishingController(
    initialSeed: Int = DEFAULT_SEED
) {
    private var rngState: Int = if (initialSeed != 0) initialSeed else DEFAULT_SEED

    var phase: FishingPhase = FishingPhase.IDLE
        private set
    var castFacingRight: Boolean = false
        private set
    var rodTipX: Float = 0f
        private set
    var rodTipY: Float = 0f
        private set
    var bobberX: Float = 0f
        private set
    var bobberY: Float = 0f
        private set
    private var castStartX: Float = 0f
    private var castStartY: Float = 0f
    private var bobberTargetX: Float = 0f
    private var bobberSurfaceY: Float = 0f
    private var phaseElapsedSec: Float = 0f
    private var waitTargetSec: Float = 3.0f

    var reelingFish: FishSpecies? = null
        private set
    var reelingFishX: Float = 0f
        private set
    var reelingFishY: Float = 0f
        private set

    var catchPopupFish: FishSpecies? = null
        private set
    var catchPopupRemainingSec: Float = 0f
        private set

    /** Posisi & umur riak permukaan danau terakhir (`< 0f` bila tidak ada riak aktif). */
    var lastRippleWorldX: Float = 0f
        private set
    var lastRippleAgeSec: Float = -1f
        private set

    /** `true` bila proses lempar / tunggu / sambaran / tarik sedang berlangsung. */
    val isActive: Boolean
        get() = phase != FishingPhase.IDLE

    /** `true` bila ikan sedang menyambar kail dan pemain bisa menekan `TARIK!` untuk menangkapnya. */
    val isBiting: Boolean
        get() = phase == FishingPhase.BITE

    /** Memicu gelombang riak baru pada permukaan air danau di koordinat [worldX]. */
    fun triggerWaterRipple(worldX: Float) {
        lastRippleWorldX = worldX
        lastRippleAgeSec = 0f
    }

    /** Memeriksa apakah posisi pemain `(playerX, playerY)` berada di tepi kanan (dermaga) atau kiri danau. */
    fun isWithinFishingShore(playerX: Float, playerY: Float, world: RealmWorld): Boolean =
        isWithinShore(playerX, playerY, world)

    /** Memulai lemparan kail dari tepi danau ke dalam air; menolak dengan aman bila danau membeku di musim Salju. */
    fun startCast(
        playerX: Float,
        playerY: Float,
        world: RealmWorld,
        isLakeFrozen: Boolean
    ): FishingCastOutcome {
        if (!isWithinFishingShore(playerX, playerY, world)) {
            return FishingCastOutcome.NOT_AT_SHORE
        }
        if (isLakeFrozen) {
            return FishingCastOutcome.LAKE_FROZEN
        }
        val lakeMidX = (world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f
        castFacingRight = playerX < lakeMidX
        val dir = if (castFacingRight) 1f else -1f
        val castDist = MIN_CAST_DISTANCE_PX + nextUnitFloat() * CAST_DISTANCE_SPAN_PX
        val minWaterX = world.lakeLeftWorldX + 26f
        val maxWaterX = world.lakeRightWorldX - 26f
        bobberTargetX = (playerX + dir * castDist).coerceIn(minWaterX, maxWaterX)
        bobberSurfaceY = world.lakeSurfaceWorldY + 5f

        rodTipX = playerX + dir * ROD_TIP_OFFSET_X
        rodTipY = playerY - ROD_TIP_OFFSET_Y
        castStartX = rodTipX
        castStartY = rodTipY
        bobberX = castStartX
        bobberY = castStartY
        reelingFish = null
        phaseElapsedSec = 0f
        waitTargetSec = MIN_WAIT_SEC + nextUnitFloat() * WAIT_SPAN_SEC
        phase = FishingPhase.CASTING
        return FishingCastOutcome.STARTED
    }

    /**
     * Menangani penekanan tombol `ACT` (atau ketukan danau) saat memancing aktif:
     * - Jika fase `BITE`, langsung mengundi ikan dari [FishDropTable] dan masuk fase `REELING`;
     * - Jika fase `CASTING`/`WAITING`, menarik pulang pancing dengan bersih.
     */
    fun onActionPressed(): FishingStepResult {
        return when (phase) {
            FishingPhase.BITE -> {
                val caught = FishDropTable.rollUnit(nextUnitFloat())
                reelingFish = caught
                reelingFishX = bobberX
                reelingFishY = bobberY
                phase = FishingPhase.REELING
                phaseElapsedSec = 0f
                triggerWaterRipple(bobberX)
                val trauma = when (caught.rarity) {
                    FishRarity.MYTHIC -> 0.45f
                    FishRarity.EPIC -> 0.30f
                    FishRarity.RARE -> 0.18f
                    else -> 0.10f
                }
                FishingStepResult(
                    splashWorldX = bobberX,
                    splashWorldY = bobberSurfaceY,
                    cameraTrauma = trauma,
                    overrideFacingRight = castFacingRight
                )
            }
            FishingPhase.CASTING,
            FishingPhase.WAITING -> {
                cancelInternal()
                FishingStepResult(noticeMessage = "Pancing ditarik kembali.")
            }
            FishingPhase.REELING,
            FishingPhase.IDLE -> EMPTY_RESULT
        }
    }

    /** Membatalkan sesi memancing seketika tanpa merusak riak atau popup tangkapan terakhir. */
    fun cancel() {
        cancelInternal()
    }

    /** Mengosongkan seluruh state memancing & popup (saat respawn atau keluar layar). */
    fun reset() {
        cancelInternal()
        catchPopupFish = null
        catchPopupRemainingSec = 0f
        lastRippleAgeSec = -1f
    }

    /** Memajukan simulasi pancing satu frame [dtSec] tanpa alokasi saat idle. */
    fun step(
        dtSec: Float,
        playerX: Float,
        playerY: Float,
        playerMovedOrJumped: Boolean,
        isHoldingRod: Boolean,
        isLakeFrozen: Boolean,
        world: RealmWorld,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ): FishingStepResult {
        if (dtSec <= 0f) return EMPTY_RESULT

        if (lastRippleAgeSec >= 0f) {
            lastRippleAgeSec += dtSec
            if (lastRippleAgeSec > MAX_RIPPLE_AGE_SEC) {
                lastRippleAgeSec = -1f
            }
        }
        if (catchPopupRemainingSec > 0f) {
            catchPopupRemainingSec = (catchPopupRemainingSec - dtSec).coerceAtLeast(0f)
            if (catchPopupRemainingSec <= 0f) {
                catchPopupFish = null
            }
        }

        if (phase == FishingPhase.IDLE) {
            return EMPTY_RESULT
        }

        // Pastikan ujung joran selalu mengikuti koordinat Devil saat ini.
        val dir = if (castFacingRight) 1f else -1f
        rodTipX = playerX + dir * ROD_TIP_OFFSET_X
        rodTipY = playerY - ROD_TIP_OFFSET_Y

        // Pembatalan aman bila danau mendadak membeku di musim Salju, ganti item, atau pemain berjalan pergi.
        if (isLakeFrozen) {
            cancelInternal()
            return FishingStepResult(noticeMessage = "Danau membeku di musim salju! Pancing ditarik.")
        }
        if (!isHoldingRod && phase != FishingPhase.REELING) {
            cancelInternal()
            return EMPTY_RESULT
        }
        if (playerMovedOrJumped && phase != FishingPhase.REELING) {
            cancelInternal()
            return EMPTY_RESULT
        }

        phaseElapsedSec += dtSec
        val waveSurfaceY = world.lakeSurfaceWorldY +
            LakeWaterRenderer.surfaceWaveOffsetWorldY(bobberTargetX, elapsedMs, reduceFlashing)

        return when (phase) {
            FishingPhase.CASTING -> {
                val t = (phaseElapsedSec / CAST_DURATION_SEC).coerceIn(0f, 1f)
                bobberX = castStartX + (bobberTargetX - castStartX) * t
                val linearY = castStartY + (waveSurfaceY - castStartY) * t
                val arcLift = sin(t * Math.PI).toFloat() * 34f
                bobberY = linearY - arcLift
                if (t >= 1f) {
                    phase = FishingPhase.WAITING
                    phaseElapsedSec = 0f
                    bobberX = bobberTargetX
                    bobberY = waveSurfaceY
                    triggerWaterRipple(bobberTargetX)
                    FishingStepResult(
                        splashWorldX = bobberTargetX,
                        splashWorldY = waveSurfaceY,
                        overrideFacingRight = castFacingRight
                    )
                } else {
                    FishingStepResult(overrideFacingRight = castFacingRight)
                }
            }
            FishingPhase.WAITING -> {
                bobberX = bobberTargetX
                bobberY = waveSurfaceY
                if (phaseElapsedSec >= waitTargetSec) {
                    phase = FishingPhase.BITE
                    phaseElapsedSec = 0f
                    triggerWaterRipple(bobberTargetX)
                    FishingStepResult(
                        splashWorldX = bobberTargetX,
                        splashWorldY = waveSurfaceY,
                        biteTriggered = true,
                        cameraTrauma = 0.14f,
                        overrideFacingRight = castFacingRight
                    )
                } else {
                    FishingStepResult(overrideFacingRight = castFacingRight)
                }
            }
            FishingPhase.BITE -> {
                bobberX = bobberTargetX + sin((phaseElapsedSec * 38f).toDouble()).toFloat() * 1.8f
                bobberY = waveSurfaceY + 5.5f + abs(sin((phaseElapsedSec * 22f).toDouble())).toFloat() * 2.5f
                if (phaseElapsedSec >= BITE_WINDOW_SEC) {
                    cancelInternal()
                    FishingStepResult(noticeMessage = "Ikan lepas! Coba lempar pancing lagi.")
                } else {
                    FishingStepResult(overrideFacingRight = castFacingRight)
                }
            }
            FishingPhase.REELING -> {
                val t = (phaseElapsedSec / REEL_DURATION_SEC).coerceIn(0f, 1f)
                val targetHandX = playerX + dir * 14f
                val targetHandY = playerY - 26f
                reelingFishX = bobberTargetX + (targetHandX - bobberTargetX) * t
                val baseY = waveSurfaceY + (targetHandY - waveSurfaceY) * t
                reelingFishY = baseY - sin(t * Math.PI).toFloat() * 48f
                bobberX = reelingFishX
                bobberY = reelingFishY
                if (t >= 1f) {
                    val fish = reelingFish
                    cancelInternal()
                    if (fish != null) {
                        catchPopupFish = fish
                        catchPopupRemainingSec = CATCH_POPUP_DURATION_SEC
                        val prefix = when (fish.rarity) {
                            FishRarity.MYTHIC -> "MITOS! "
                            FishRarity.EPIC -> "EPIK! "
                            FishRarity.RARE -> "LANGKA! "
                            else -> ""
                        }
                        FishingStepResult(
                            caughtFish = fish,
                            noticeMessage = "${prefix}Dapat ${fish.displayName} (${fish.dropRateLabel})!",
                            overrideFacingRight = castFacingRight
                        )
                    } else {
                        EMPTY_RESULT
                    }
                } else {
                    FishingStepResult(overrideFacingRight = castFacingRight)
                }
            }
            FishingPhase.IDLE -> EMPTY_RESULT
        }
    }

    /** Memicu langsung fase sambaran ikan untuk pengujian unit deterministik. */
    internal fun forceBiteForTest() {
        if (phase == FishingPhase.CASTING || phase == FishingPhase.WAITING) {
            phase = FishingPhase.BITE
            phaseElapsedSec = 0f
            bobberX = bobberTargetX
            bobberY = bobberSurfaceY
        }
    }

    private fun cancelInternal() {
        phase = FishingPhase.IDLE
        phaseElapsedSec = 0f
        reelingFish = null
    }

    private fun nextUnitFloat(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        if (x == 0) x = DEFAULT_SEED
        rngState = x
        return ((x ushr 8) and 0xFFFF) / 65536f
    }

    companion object {
        private const val DEFAULT_SEED = 0x2F6E2B17
        const val SHORE_REACH_PX = 76f
        const val SHORE_VERTICAL_TOLERANCE_PX = 24f
        const val CAST_DURATION_SEC = 0.34f
        const val MIN_WAIT_SEC = 2.0f
        const val WAIT_SPAN_SEC = 3.2f
        const val BITE_WINDOW_SEC = 2.4f
        const val REEL_DURATION_SEC = 0.52f
        const val CATCH_POPUP_DURATION_SEC = 2.6f
        private const val MIN_CAST_DISTANCE_PX = 68f
        private const val CAST_DISTANCE_SPAN_PX = 112f
        private const val ROD_TIP_OFFSET_X = 38f
        private const val ROD_TIP_OFFSET_Y = 50f
        private const val MAX_RIPPLE_AGE_SEC = 1.8f
        private val EMPTY_RESULT = FishingStepResult()

        /** Pemeriksaan tunggal apakah koordinat `(playerX, playerY)` berada di tepi kiri/kanan Danau Bumi. */
        fun isWithinShore(playerX: Float, playerY: Float, world: RealmWorld): Boolean {
            if (world.lakeWidthTiles <= 0) return false
            if (abs(playerY - world.lakeSurfaceWorldY) > SHORE_VERTICAL_TOLERANCE_PX) return false
            val onRightBank = playerX in (world.lakeRightWorldX - 8f)..(world.lakeRightWorldX + SHORE_REACH_PX)
            val onLeftBank = playerX in (world.lakeLeftWorldX - SHORE_REACH_PX)..(world.lakeLeftWorldX + 8f)
            return onRightBank || onLeftBank
        }
    }
}
