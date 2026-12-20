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
 * -> `BITE` (ikan menyambar, tekan cepat `TARIK!`) -> `FIGHTING` (tarik-ulur menjaga zona tangkap
 * sambil mengulur saat ikan mengamuk agar senar tidak putus!) -> `REELING` (ikan melompat keluar
 * sesuai skala aslinya — Kraken muncul sebesar danau!) -> `IDLE`.
 */
enum class FishingPhase {
    IDLE,
    CASTING,
    WAITING,
    BITE,
    FIGHTING,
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
    val bigSplash: Boolean = false,
    val biteTriggered: Boolean = false,
    val caughtFish: FishSpecies? = null,
    val noticeMessage: String? = null,
    val cameraTrauma: Float = 0f,
    val overrideFacingRight: Boolean? = null
)

/**
 * Pengontrol simulasi memancing murni Kotlin (bebas dependensi Android) dengan:
 * - RNG deterministik,
 * - Aturan tarik-ulur interaktif (`FIGHTING`): tahan/lepas tombol untuk menjaga bar zona tepat di atas ikan
 *   serta wajib mengulur saat ikan besar (`Tuna`, `Hiu`, `Kraken`) mengamuk (*SURGE*) agar senar tidak putus,
 * - Kemunculan **Kraken Raksasa sebesar danau (`288×144`)** lengkap dengan tentakel keluar ke daratan saat
 *   melawan & setelah berhasil menangkap Kraken!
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

    /** Ikan yang sedang menyambar (`BITE`) atau dilawan (`FIGHTING`). */
    var hookedFish: FishSpecies? = null
        private set

    /** Posisi ikan target pada track minigame (`0f` bawah .. `1f` atas). */
    var fightFishPos: Float = 0.45f
        private set
    private var fightFishTarget: Float = 0.55f
    private var fightFishMoveTimerSec: Float = 0.6f

    /** Posisi pusat bar zona tangkap pemain (`0f..1f`) & kecepatannya. */
    var fightZonePos: Float = 0.45f
        private set
    private var fightZoneVel: Float = 0f

    /** Progres tangkapan (`0f` lolos .. `1f` berhasil ditarik!). */
    var fightCatchProgress: Float = INITIAL_FIGHT_PROGRESS
        private set

    /** Ketegangan senar (`0f..1f`); mencapai `1f` memutus senar bila pemain nekat menahan saat *SURGE*! */
    var lineTension: Float = 0f
        private set

    /** `true` saat ikan sedang mengamuk (*SURGE*) — senar memerah dan pemain wajib melepas/mengulur! */
    var isFishSurging: Boolean = false
        private set
    private var surgeTimerSec: Float = 0f
    private var splashTimerSec: Float = 0f

    /** `true` apabila ikan saat ini berada di dalam bar zona tangkap pemain. */
    val isFishInZone: Boolean
        get() {
            val fish = hookedFish ?: return false
            return abs(fightFishPos - fightZonePos) <= fish.fightZoneHalfSize
        }

    /** Separuh lebar zona tangkap aktif (`0f..0.2f`) untuk render HUD minigame. */
    val activeZoneHalfSize: Float
        get() = hookedFish?.fightZoneHalfSize ?: 0.14f

    var reelingFish: FishSpecies? = null
        private set
    var reelingFishX: Float = 0f
        private set
    var reelingFishY: Float = 0f
        private set

    /**
     * State visual ikan hidup di dalam air & udara (mendekati umpan -> makan bait -> melawan -> melompat):
     * dimutasi *in-place* pada 60 Hz tanpa alokasi objek!
     */
    var isLiveFishVisibleInWater: Boolean = false
        private set
    var liveFishX: Float = 0f
        private set
    var liveFishY: Float = 0f
        private set
    var liveFishFacingRight: Boolean = true
        private set
    var liveFishPitchDeg: Float = 0f
        private set
    var liveFishAnimClip: String = "swim"
        private set
    var liveFishAnimElapsedMs: Long = 0L
        private set
    private var approachStartX: Float = 0f
    private var approachStartY: Float = 0f

    /** Spesies ikan hidup yang saat ini sedang terlihat di danau atau sedang melompat ditarik. */
    val liveFishSpecies: FishSpecies?
        get() = reelingFish ?: hookedFish

    var catchPopupFish: FishSpecies? = null
        private set
    var catchPopupRemainingSec: Float = 0f
        private set

    /**
     * Progres kemunculan **Kraken Raksasa sebesar danau** (`0f` tersembunyi .. `1f` muncul penuh
     * selebar danau + seluruh 5 tentakel merayap keluar ke tanah kiri, kanan & dermaga!).
     */
    var krakenEmergence: Float = 0f
        private set
    var krakenShowcaseRemainingSec: Float = 0f
        private set
    var krakenAnimElapsedMs: Long = 0L
        private set

    /** Posisi & umur riak permukaan danau terakhir (`< 0f` bila tidak ada riak aktif). */
    var lastRippleWorldX: Float = 0f
        private set
    var lastRippleAgeSec: Float = -1f
        private set

    /** `true` bila proses lempar / tunggu / sambaran / tarik-ulur / angkat sedang berlangsung. */
    val isActive: Boolean
        get() = phase != FishingPhase.IDLE

    /** `true` bila ikan sedang menyambar kail dan pemain bisa menekan `TARIK!` untuk memulai pertarungan. */
    val isBiting: Boolean
        get() = phase == FishingPhase.BITE

    /** `true` bila pemain sedang dalam fase tarik-ulur (`FIGHTING`). */
    val isFighting: Boolean
        get() = phase == FishingPhase.FIGHTING

    /** `true` bila Kraken raksasa & tentakelnya sedang tampak di Danau Bumi. */
    val isKrakenVisible: Boolean
        get() = krakenEmergence > 0.02f

    /** `true` bila Kraken sedang mengamuk/thrashing (saat bertarung surge, reeling, atau puncak selebrasi). */
    val isKrakenThrashing: Boolean
        get() = (hookedFish == FishSpecies.KRAKEN && (isFishSurging || phase == FishingPhase.FIGHTING)) ||
            (reelingFish == FishSpecies.KRAKEN) ||
            krakenShowcaseRemainingSec > 2.2f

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
        hookedFish = null
        reelingFish = null
        isLiveFishVisibleInWater = false
        liveFishAnimClip = "swim"
        liveFishPitchDeg = 0f
        phaseElapsedSec = 0f
        waitTargetSec = MIN_WAIT_SEC + nextUnitFloat() * WAIT_SPAN_SEC
        val lakeMid = (world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f
        approachStartX = if (bobberTargetX >= lakeMid) {
            (world.lakeLeftWorldX + 26f + nextUnitFloat() * 44f)
        } else {
            (world.lakeRightWorldX - 26f - nextUnitFloat() * 44f)
        }
        approachStartY = world.lakeSurfaceWorldY + 34f + nextUnitFloat() * 14f
        phase = FishingPhase.CASTING
        return FishingCastOutcome.STARTED
    }

    /**
     * Menangani penekanan tombol `ACT` (atau ketukan danau) saat memancing aktif:
     * - Jika fase `BITE`: mengait ikan dan masuk fase tarik-ulur **`FIGHTING`**!
     * - Jika fase `FIGHTING`: memberi impuls dorong ke bar zona (memungkinkan gaya tap ritmis selain tahan-lepas).
     * - Jika fase `CASTING`/`WAITING`: menarik pulang pancing dengan bersih.
     */
    fun onActionPressed(): FishingStepResult {
        return when (phase) {
            FishingPhase.BITE -> {
                val caught = hookedFish ?: FishDropTable.rollUnit(nextUnitFloat())
                hookedFish = caught
                startFight(caught)
                triggerWaterRipple(bobberX)
                val trauma = when (caught.rarity) {
                    FishRarity.MYTHIC -> 0.55f
                    FishRarity.EPIC -> 0.34f
                    FishRarity.RARE -> 0.22f
                    else -> 0.14f
                }
                val fightHint = when (caught) {
                    FishSpecies.KRAKEN -> "KRAKEN MENYAMBAR! Tahan TARIK & ulur saat merah!"
                    FishSpecies.MOBY_DICK -> "MOBY DICK MENYAMBAR! Tahan & ulur saat mengamuk!"
                    FishSpecies.MEGALODON -> "MEGALODON MENYAMBAR! Tahan & ulur saat mengamuk!"
                    FishSpecies.MOSASAURUS -> "MOSASAURUS MENYAMBAR! Tahan & ulur saat mengamuk!"
                    FishSpecies.SHARK -> "Ikan raksasa menyambar! Tahan & ulur saat mengamuk!"
                    else -> "Tahan/lepas TARIK agar bar tetap di atas ikan!"
                }
                FishingStepResult(
                    splashWorldX = bobberX,
                    splashWorldY = bobberSurfaceY,
                    bigSplash = caught.rarity.ordinal >= FishRarity.RARE.ordinal,
                    cameraTrauma = trauma,
                    noticeMessage = fightHint,
                    overrideFacingRight = castFacingRight
                )
            }
            FishingPhase.FIGHTING -> {
                // Impuls halus saat tap ritmis agar baik tap-tap berirama maupun tahan-lepas sama-sama responsif!
                if (!isFishSurging) {
                    fightZoneVel = maxOf(fightZoneVel + 0.38f, 0.42f).coerceAtMost(MAX_ZONE_VEL)
                }
                EMPTY_RESULT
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

    /** Mengosongkan seluruh state memancing, popup, dan selebrasi Kraken (saat respawn atau keluar layar). */
    fun reset() {
        cancelInternal()
        catchPopupFish = null
        catchPopupRemainingSec = 0f
        krakenShowcaseRemainingSec = 0f
        krakenEmergence = 0f
        krakenAnimElapsedMs = 0L
        lastRippleAgeSec = -1f
    }

    /**
     * Memajukan simulasi pancing satu frame [dtSec] tanpa alokasi saat idle.
     *
     * @param reelHeld `true` saat pemain sedang menahan tombol `ACT`/`TARIK` (atau menekan layar/Space)
     *                 pada fase tarik-ulur `FIGHTING`.
     */
    fun step(
        dtSec: Float,
        playerX: Float,
        playerY: Float,
        playerMovedOrJumped: Boolean,
        isHoldingRod: Boolean,
        isLakeFrozen: Boolean,
        world: RealmWorld,
        elapsedMs: Long,
        reduceFlashing: Boolean,
        reelHeld: Boolean = false
    ): FishingStepResult {
        if (dtSec <= 0f) return EMPTY_RESULT
        val clampedDt = dtSec.coerceAtMost(0.1f)

        if (lastRippleAgeSec >= 0f) {
            lastRippleAgeSec += clampedDt
            if (lastRippleAgeSec > MAX_RIPPLE_AGE_SEC) {
                lastRippleAgeSec = -1f
            }
        }
        if (catchPopupRemainingSec > 0f) {
            catchPopupRemainingSec = (catchPopupRemainingSec - clampedDt).coerceAtLeast(0f)
            if (catchPopupRemainingSec <= 0f) {
                catchPopupFish = null
            }
        }
        if (krakenShowcaseRemainingSec > 0f) {
            krakenShowcaseRemainingSec = (krakenShowcaseRemainingSec - clampedDt).coerceAtLeast(0f)
        }

        // Perbarui progres kemunculan Kraken Raksasa & timer animasinya.
        updateKrakenEmergence(clampedDt)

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

        phaseElapsedSec += clampedDt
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
                    if (hookedFish == null) {
                        hookedFish = FishDropTable.rollUnit(nextUnitFloat())
                    }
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
                if (hookedFish == null) {
                    hookedFish = FishDropTable.rollUnit(nextUnitFloat())
                }
                val timeLeft = (waitTargetSec - phaseElapsedSec).coerceAtLeast(0f)
                if (timeLeft <= APPROACH_DURATION_SEC) {
                    val prog = (1f - timeLeft / APPROACH_DURATION_SEC).coerceIn(0f, 1f)
                    val ease = prog * prog * (3f - 2f * prog)
                    val baitY = waveSurfaceY + 12f
                    val swimWobble = sin((phaseElapsedSec * 5.2f).toDouble()).toFloat() * (1f - prog) * 5f
                    liveFishX = approachStartX + (bobberTargetX - approachStartX) * ease
                    liveFishY = approachStartY + (baitY - approachStartY) * ease + swimWobble
                    liveFishFacingRight = bobberTargetX >= approachStartX
                    liveFishPitchDeg = if (liveFishFacingRight) -14f * (1f - prog * 0.4f) else 14f * (1f - prog * 0.4f)
                    liveFishAnimClip = if (prog > 0.80f) "bite" else "swim"
                    liveFishAnimElapsedMs += (clampedDt * 1_000f).toLong().coerceAtLeast(1L)
                    isLiveFishVisibleInWater = true
                } else {
                    isLiveFishVisibleInWater = false
                }
                if (phaseElapsedSec >= waitTargetSec) {
                    val rolled = hookedFish ?: FishDropTable.rollUnit(nextUnitFloat())
                    hookedFish = rolled
                    phase = FishingPhase.BITE
                    phaseElapsedSec = 0f
                    isLiveFishVisibleInWater = true
                    liveFishX = bobberTargetX
                    liveFishY = waveSurfaceY + 10f
                    liveFishFacingRight = bobberTargetX >= approachStartX
                    liveFishAnimClip = "bite"
                    triggerWaterRipple(bobberTargetX)
                    val isMonsterBite = isSeaMonster(rolled) || rolled == FishSpecies.SHARK
                    FishingStepResult(
                        splashWorldX = bobberTargetX,
                        splashWorldY = waveSurfaceY,
                        bigSplash = isMonsterBite,
                        biteTriggered = true,
                        cameraTrauma = when {
                            rolled == FishSpecies.KRAKEN -> 0.42f
                            isSeaMonster(rolled) -> 0.34f
                            isMonsterBite -> 0.24f
                            else -> 0.14f
                        },
                        overrideFacingRight = castFacingRight
                    )
                } else {
                    FishingStepResult(overrideFacingRight = castFacingRight)
                }
            }
            FishingPhase.BITE -> {
                val shakeAmp = if (isSeaMonster(hookedFish)) 4.0f else 1.8f
                bobberX = bobberTargetX + sin((phaseElapsedSec * 38f).toDouble()).toFloat() * shakeAmp
                bobberY = waveSurfaceY + 5.5f + abs(sin((phaseElapsedSec * 22f).toDouble())).toFloat() * 2.5f
                isLiveFishVisibleInWater = true
                liveFishX = bobberX + (if (liveFishFacingRight) -4f else 4f)
                liveFishY = bobberY + 8f
                liveFishPitchDeg = (if (liveFishFacingRight) -18f else 18f) +
                    sin((phaseElapsedSec * 24f).toDouble()).toFloat() * 8f
                liveFishAnimClip = "bite"
                liveFishAnimElapsedMs += (clampedDt * 1_250f).toLong().coerceAtLeast(1L)
                if (phaseElapsedSec >= BITE_WINDOW_SEC) {
                    cancelInternal()
                    FishingStepResult(noticeMessage = "Ikan lepas! Coba lempar pancing lagi.")
                } else {
                    FishingStepResult(overrideFacingRight = castFacingRight)
                }
            }
            FishingPhase.FIGHTING -> {
                stepFighting(clampedDt, world, waveSurfaceY, reelHeld)
            }
            FishingPhase.REELING -> {
                val fish = reelingFish
                isLiveFishVisibleInWater = false
                liveFishAnimClip = "struggle"
                liveFishAnimElapsedMs += (clampedDt * 1_450f).toLong().coerceAtLeast(1L)
                val duration = when (fish) {
                    FishSpecies.KRAKEN -> KRAKEN_REEL_DURATION_SEC
                    FishSpecies.MOBY_DICK,
                    FishSpecies.MEGALODON,
                    FishSpecies.MOSASAURUS -> MONSTER_REEL_DURATION_SEC
                    else -> REEL_DURATION_SEC
                }
                val t = (phaseElapsedSec / duration).coerceIn(0f, 1f)
                if (fish == FishSpecies.KRAKEN) {
                    // Kraken muncul kolosal di tengah danau (bukan melompat mungil ke tangan!)
                    val lakeCenterX = (world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f
                    reelingFishX = lakeCenterX
                    reelingFishY = world.lakeSurfaceWorldY
                    liveFishX = lakeCenterX
                    liveFishY = world.lakeSurfaceWorldY
                    liveFishPitchDeg = 0f
                    bobberX = lakeCenterX + sin((t * Math.PI * 6.0)).toFloat() * 14f
                    bobberY = waveSurfaceY - t * 28f
                } else if (fish == FishSpecies.MOBY_DICK ||
                    fish == FishSpecies.MEGALODON ||
                    fish == FishSpecies.MOSASAURUS
                ) {
                    // Monster laut kolosal melompat breaching dramatis dari tengah Danau Bumi!
                    val lakeCenterX = (world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f
                    val targetX = lakeCenterX + dir * 24f
                    val arcHeight = when (fish) {
                        FishSpecies.MOBY_DICK -> 112f
                        FishSpecies.MEGALODON -> 100f
                        else -> 90f
                    }
                    reelingFishX = lakeCenterX + (targetX - lakeCenterX) * t
                    reelingFishY = waveSurfaceY - sin(t * Math.PI).toFloat() * arcHeight
                    liveFishX = reelingFishX
                    liveFishY = reelingFishY
                    liveFishFacingRight = !castFacingRight
                    val arcSlopeDeg = ((0.5f - t) * 56f).coerceIn(-30f, 30f)
                    liveFishPitchDeg = if (liveFishFacingRight) -arcSlopeDeg else arcSlopeDeg
                    bobberX = reelingFishX
                    bobberY = reelingFishY
                } else {
                    val targetHandX = playerX + dir * 14f
                    val targetHandY = playerY - 26f
                    val arcHeight = when (fish) {
                        FishSpecies.SHARK -> 72f
                        FishSpecies.TUNA -> 58f
                        else -> 48f
                    }
                    reelingFishX = bobberTargetX + (targetHandX - bobberTargetX) * t
                    val baseY = waveSurfaceY + (targetHandY - waveSurfaceY) * t
                    reelingFishY = baseY - sin(t * Math.PI).toFloat() * arcHeight
                    liveFishX = reelingFishX
                    liveFishY = reelingFishY
                    liveFishFacingRight = !castFacingRight
                    val flopTilt = sin((t * Math.PI * 5.0)).toFloat() * 24f
                    val arcSlopeDeg = ((0.5f - t) * 48f).coerceIn(-26f, 26f)
                    liveFishPitchDeg = (if (liveFishFacingRight) -arcSlopeDeg else arcSlopeDeg) + flopTilt
                    bobberX = reelingFishX
                    bobberY = reelingFishY
                }
                if (t >= 1f) {
                    val caught = reelingFish
                    cancelInternal()
                    if (caught != null) {
                        catchPopupFish = caught
                        catchPopupRemainingSec = if (isSeaMonster(caught)) {
                            KRAKEN_POPUP_DURATION_SEC
                        } else {
                            CATCH_POPUP_DURATION_SEC
                        }
                        if (caught == FishSpecies.KRAKEN) {
                            krakenShowcaseRemainingSec = KRAKEN_SHOWCASE_DURATION_SEC
                            krakenEmergence = 1f
                        }
                        val prefix = when (caught.rarity) {
                            FishRarity.MYTHIC -> "MITOS! "
                            FishRarity.EPIC -> "EPIK! "
                            FishRarity.RARE -> "LANGKA! "
                            else -> ""
                        }
                        val lakeMid = (world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f
                        FishingStepResult(
                            splashWorldX = if (isSeaMonster(caught)) lakeMid else null,
                            splashWorldY = if (isSeaMonster(caught)) world.lakeSurfaceWorldY else null,
                            bigSplash = isSeaMonster(caught) || caught == FishSpecies.SHARK,
                            caughtFish = caught,
                            cameraTrauma = when {
                                caught == FishSpecies.KRAKEN -> 0.78f
                                isSeaMonster(caught) -> 0.58f
                                caught == FishSpecies.SHARK -> 0.36f
                                else -> 0.12f
                            },
                            noticeMessage = "${prefix}Dapat ${caught.displayName} (${caught.dropRateLabel})!",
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

    private fun startFight(fish: FishSpecies) {
        phase = FishingPhase.FIGHTING
        phaseElapsedSec = 0f
        fightFishPos = 0.45f
        fightFishTarget = 0.55f
        fightFishMoveTimerSec = 0.45f
        fightZonePos = 0.45f
        fightZoneVel = 0f
        fightCatchProgress = INITIAL_FIGHT_PROGRESS
        lineTension = 0f
        isFishSurging = false
        surgeTimerSec = if (fish.fightSurgeIntervalSec > 0f) {
            fish.fightSurgeIntervalSec * (0.65f + nextUnitFloat() * 0.45f)
        } else {
            999f
        }
        splashTimerSec = 0f
    }

    private fun stepFighting(
        dtSec: Float,
        world: RealmWorld,
        waveSurfaceY: Float,
        reelHeld: Boolean
    ): FishingStepResult {
        val fish = hookedFish ?: FishSpecies.MINNOW

        // 1. Update siklus amukan (SURGE) untuk ikan besar/sedang.
        var justStartedSurge = false
        if (fish.fightSurgeIntervalSec > 0f) {
            surgeTimerSec -= dtSec
            if (surgeTimerSec <= 0f) {
                if (isFishSurging) {
                    isFishSurging = false
                    surgeTimerSec = fish.fightSurgeIntervalSec * (0.75f + nextUnitFloat() * 0.55f)
                } else {
                    isFishSurging = true
                    justStartedSurge = true
                    surgeTimerSec = if (fish == FishSpecies.KRAKEN) {
                        1.15f + nextUnitFloat() * 0.35f
                    } else {
                        0.82f + nextUnitFloat() * 0.32f
                    }
                    // Saat mengamuk, ikan langsung meluncur menjauh secara tajam!
                    fightFishTarget = if (fightFishPos > 0.5f) {
                        (0.08f + nextUnitFloat() * 0.22f)
                    } else {
                        (0.70f + nextUnitFloat() * 0.24f)
                    }
                    fightFishMoveTimerSec = 0.35f
                }
            }
        }

        // 2. AI pergerakan ikan target di track 0..1.
        fightFishMoveTimerSec -= dtSec
        if (fightFishMoveTimerSec <= 0f) {
            val minT = 0.08f
            val maxT = 0.92f
            val hopSpan = (0.20f + fish.fightAgility * 0.30f).coerceAtMost(0.68f)
            val delta = (nextUnitFloat() * 2f - 1f) * hopSpan
            fightFishTarget = (fightFishPos + delta).coerceIn(minT, maxT)
            val baseInterval = (1.15f / fish.fightAgility.coerceAtLeast(0.4f)).coerceIn(0.32f, 1.4f)
            fightFishMoveTimerSec = baseInterval * (0.6f + nextUnitFloat() * 0.7f)
        }
        val agilityBoost = if (isFishSurging) 1.55f else 1.0f
        val maxFishStep = fish.fightAgility * 0.62f * agilityBoost * dtSec
        val diff = fightFishTarget - fightFishPos
        fightFishPos = if (abs(diff) <= maxFishStep) {
            fightFishTarget
        } else {
            (fightFishPos + if (diff > 0f) maxFishStep else -maxFishStep).coerceIn(0.05f, 0.95f)
        }

        // 3. Fisika bar zona tangkap pemain (tahan = naik, lepas = turun halus, pantul empuk di batas).
        val half = fish.fightZoneHalfSize
        val minZone = half
        val maxZone = 1f - half
        val accel = if (reelHeld) ZONE_LIFT_ACCEL else -ZONE_GRAVITY
        fightZoneVel = (fightZoneVel + accel * dtSec).coerceIn(-MAX_ZONE_VEL, MAX_ZONE_VEL)
        fightZonePos += fightZoneVel * dtSec
        if (fightZonePos < minZone) {
            fightZonePos = minZone
            fightZoneVel = abs(fightZoneVel) * 0.22f
        } else if (fightZonePos > maxZone) {
            fightZonePos = maxZone
            fightZoneVel = -abs(fightZoneVel) * 0.15f
        }

        // 4. Ketegangan senar (SURGE + menahan TARIK = ketegangan naik cepat; melepas = ulur cepat!).
        val tensionRiseRate = when (fish) {
            FishSpecies.KRAKEN -> 0.86f
            FishSpecies.MOBY_DICK,
            FishSpecies.MEGALODON -> 0.82f
            FishSpecies.MOSASAURUS -> 0.78f
            FishSpecies.SHARK -> 0.74f
            FishSpecies.TUNA -> 0.62f
            else -> 0.52f
        }
        if (isFishSurging && reelHeld) {
            lineTension = (lineTension + tensionRiseRate * dtSec).coerceAtMost(1f)
        } else if (!reelHeld) {
            lineTension = (lineTension - TENSION_COOL_RELEASE_PER_SEC * dtSec).coerceAtLeast(0f)
        } else {
            // Menahan saat tidak surge: ketegangan turun perlahan jika ikan berada di dalam zona.
            val coolRate = if (isFishInZone) 0.28f else 0.10f
            lineTension = (lineTension - coolRate * dtSec).coerceAtLeast(0f)
        }

        if (lineTension >= 1f) {
            cancelInternal()
            return FishingStepResult(
                splashWorldX = bobberX,
                splashWorldY = waveSurfaceY,
                bigSplash = true,
                cameraTrauma = 0.30f,
                noticeMessage = "Senar putus! Ulur tombol TARIK saat ikan mengamuk (merah)!"
            )
        }

        // 5. Progres tangkapan: naik saat ikan di dalam bar zona, turun saat lepas (melambat saat ulur di surge).
        val inZone = abs(fightFishPos - fightZonePos) <= half
        if (inZone && !(isFishSurging && reelHeld)) {
            fightCatchProgress = (fightCatchProgress + fish.fightCatchRatePerSec * dtSec).coerceAtMost(1f)
        } else {
            val drainMult = if (isFishSurging && !reelHeld) 0.30f else 1.0f
            fightCatchProgress = (fightCatchProgress - fish.fightDrainRatePerSec * drainMult * dtSec).coerceAtLeast(0f)
        }

        // Gerak pelampung & ikan hidup dinamis di dalam air danau saat melawan tarikan pancing!
        val prevFishX = liveFishX
        val pullOsc = sin((phaseElapsedSec * (if (isFishSurging) 24f else 13f)).toDouble()).toFloat()
        val lateralAmp = if (isSeaMonster(fish)) 38f else if (fish == FishSpecies.SHARK) 26f else 16f
        val minW = world.lakeLeftWorldX + 20f
        val maxW = world.lakeRightWorldX - 20f
        bobberX = (bobberTargetX + (fightFishPos - 0.5f) * lateralAmp * 1.4f + pullOsc * 3.5f).coerceIn(minW, maxW)
        bobberY = waveSurfaceY + (if (isFishSurging) 6.5f else 3.5f) + abs(pullOsc) * 2.5f

        isLiveFishVisibleInWater = true
        liveFishX = bobberX
        val depthTarget = waveSurfaceY + 12f + (1f - fightFishPos) * 24f - (if (isFishSurging) 5f else 0f)
        liveFishY = depthTarget + sin((phaseElapsedSec * 14f).toDouble()).toFloat() * 3f
        val dxFish = liveFishX - prevFishX
        if (abs(dxFish) > 0.25f) {
            liveFishFacingRight = dxFish >= 0f
        } else {
            // Cenderung menghadap menjauh dari pemancing sambil meronta!
            liveFishFacingRight = castFacingRight
        }
        val thrashTilt = sin((phaseElapsedSec * (if (isFishSurging) 28f else 16f)).toDouble()).toFloat() *
            (if (isFishSurging) 22f else 12f)
        liveFishPitchDeg = thrashTilt
        liveFishAnimClip = if (isFishSurging || !isFishInZone) "struggle" else "swim"
        val animSpeed = if (isFishSurging) 1_550f else 1_050f
        liveFishAnimElapsedMs += (dtSec * animSpeed).toLong().coerceAtLeast(1L)

        // Cek menang / kalah pertarungan.
        if (fightCatchProgress >= 1f) {
            reelingFish = fish
            reelingFishX = bobberX
            reelingFishY = bobberY
            phase = FishingPhase.REELING
            phaseElapsedSec = 0f
            isFishSurging = false
            lineTension = 0f
            triggerWaterRipple(bobberX)
            val trauma = when {
                fish == FishSpecies.KRAKEN -> 0.68f
                isSeaMonster(fish) -> 0.50f
                fish == FishSpecies.SHARK -> 0.38f
                fish == FishSpecies.TUNA -> 0.24f
                else -> 0.14f
            }
            return FishingStepResult(
                splashWorldX = if (isSeaMonster(fish)) {
                    (world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f
                } else {
                    bobberX
                },
                splashWorldY = waveSurfaceY,
                bigSplash = fish.rarity.ordinal >= FishRarity.RARE.ordinal,
                cameraTrauma = trauma,
                overrideFacingRight = castFacingRight
            )
        }
        if (fightCatchProgress <= 0f) {
            cancelInternal()
            return FishingStepResult(
                splashWorldX = bobberX,
                splashWorldY = waveSurfaceY,
                noticeMessage = "Ikan berhasil lolos! Jaga bar hijau tepat di atas ikan."
            )
        }

        // Partikel cipratan & riak berkala selama pertarungan air.
        splashTimerSec += dtSec
        val splashInterval = if (isFishSurging) 0.22f else 0.55f
        val emitSplash = justStartedSurge || splashTimerSec >= splashInterval
        if (emitSplash) {
            splashTimerSec = 0f
            triggerWaterRipple(bobberX)
        }
        val fightTrauma = when {
            justStartedSurge && fish == FishSpecies.KRAKEN -> 0.36f
            justStartedSurge && fish == FishSpecies.SHARK -> 0.20f
            justStartedSurge -> 0.12f
            else -> 0f
        }
        return FishingStepResult(
            splashWorldX = if (emitSplash) bobberX else null,
            splashWorldY = if (emitSplash) waveSurfaceY else null,
            bigSplash = isFishSurging || fish == FishSpecies.KRAKEN,
            cameraTrauma = fightTrauma,
            overrideFacingRight = castFacingRight
        )
    }

    private fun updateKrakenEmergence(dtSec: Float) {
        val target = when {
            krakenShowcaseRemainingSec > 0f -> {
                if (krakenShowcaseRemainingSec < 1.1f) {
                    (krakenShowcaseRemainingSec / 1.1f).coerceIn(0f, 1f)
                } else {
                    1f
                }
            }
            phase == FishingPhase.REELING && reelingFish == FishSpecies.KRAKEN -> 1f
            phase == FishingPhase.FIGHTING && hookedFish == FishSpecies.KRAKEN -> {
                (0.24f + fightCatchProgress * 0.68f).coerceIn(0.24f, 0.94f)
            }
            phase == FishingPhase.BITE && hookedFish == FishSpecies.KRAKEN -> 0.18f
            else -> 0f
        }
        val blendRate = if (target > krakenEmergence) 2.6f else 1.8f
        val delta = target - krakenEmergence
        val maxStep = blendRate * dtSec
        krakenEmergence = if (abs(delta) <= maxStep) target else (krakenEmergence + if (delta > 0f) maxStep else -maxStep)
        if (krakenEmergence > 0.01f) {
            krakenAnimElapsedMs += (dtSec * 1_000f).toLong().coerceAtLeast(1L)
        }
    }

    /** Memicu langsung fase sambaran ikan (opsional dengan spesies tertentu) untuk pengujian unit deterministik. */
    internal fun forceBiteForTest(forcedFish: FishSpecies? = null) {
        if (phase == FishingPhase.CASTING || phase == FishingPhase.WAITING) {
            hookedFish = forcedFish ?: FishDropTable.rollUnit(nextUnitFloat())
            phase = FishingPhase.BITE
            phaseElapsedSec = 0f
            bobberX = bobberTargetX
            bobberY = bobberSurfaceY
            isLiveFishVisibleInWater = true
            liveFishX = bobberX
            liveFishY = bobberY + 8f
            liveFishAnimClip = "bite"
        }
    }

    /** Menyelaraskan posisi bar zona persis ke ikan target untuk menguji kemenangan pertarungan deterministik. */
    internal fun alignZoneToFishForTest() {
        if (phase == FishingPhase.FIGHTING) {
            val half = activeZoneHalfSize
            fightZonePos = fightFishPos.coerceIn(half, 1f - half)
            fightZoneVel = 0f
        }
    }

    /** Memaksa kondisi *SURGE* aktif untuk pengujian ketegangan & putusnya senar secara deterministik. */
    internal fun forceSurgeForTest(active: Boolean) {
        if (phase == FishingPhase.FIGHTING) {
            isFishSurging = active
            surgeTimerSec = if (active) 2.5f else 5.0f
        }
    }

    private fun cancelInternal() {
        phase = FishingPhase.IDLE
        phaseElapsedSec = 0f
        hookedFish = null
        reelingFish = null
        isLiveFishVisibleInWater = false
        isFishSurging = false
        lineTension = 0f
        fightZoneVel = 0f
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
        const val APPROACH_DURATION_SEC = 1.6f
        const val BITE_WINDOW_SEC = 2.4f
        const val REEL_DURATION_SEC = 0.62f
        const val MONSTER_REEL_DURATION_SEC = 0.92f
        const val KRAKEN_REEL_DURATION_SEC = 1.05f
        const val CATCH_POPUP_DURATION_SEC = 2.8f
        const val KRAKEN_POPUP_DURATION_SEC = 5.2f
        const val KRAKEN_SHOWCASE_DURATION_SEC = 6.0f
        const val INITIAL_FIGHT_PROGRESS = 0.30f
        private const val ZONE_LIFT_ACCEL = 3.35f
        private const val ZONE_GRAVITY = 2.45f
        private const val MAX_ZONE_VEL = 1.48f
        private const val TENSION_COOL_RELEASE_PER_SEC = 1.05f
        private const val MIN_CAST_DISTANCE_PX = 68f
        private const val CAST_DISTANCE_SPAN_PX = 112f
        private const val ROD_TIP_OFFSET_X = 38f
        private const val ROD_TIP_OFFSET_Y = 50f
        private const val MAX_RIPPLE_AGE_SEC = 1.8f
        private val EMPTY_RESULT = FishingStepResult()

        /** Bernilai `true` bagi 4 monster laut kolosal (Kraken, Moby Dick, Megalodon, Mosasaurus). */
        fun isSeaMonster(species: FishSpecies?): Boolean = when (species) {
            FishSpecies.KRAKEN,
            FishSpecies.MOBY_DICK,
            FishSpecies.MEGALODON,
            FishSpecies.MOSASAURUS -> true
            else -> false
        }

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
