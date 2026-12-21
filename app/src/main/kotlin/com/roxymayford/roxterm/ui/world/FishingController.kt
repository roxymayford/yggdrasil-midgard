package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.FishDropTable
import com.roxymayford.roxterm.domain.model.FishRarity
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.domain.model.FishingBaitType
import com.roxymayford.roxterm.domain.model.FishingRodTier
import com.roxymayford.roxterm.ui.world.render.hd.LakeWaterRenderer
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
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
    val bossEmergeTriggered: Boolean = false,
    val bossEmergeIsSaga: Boolean = false,
    val bossBiteTriggered: Boolean = false,
    val bossSplashTriggered: Boolean = false,
    val bossSurgeTriggered: Boolean = false,
    val godCastTriggered: Boolean = false,
    val caughtFish: FishSpecies? = null,
    val caughtCount: Int = 1,
    val bonusCoins: Int = 0,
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
    var activeRodTier: FishingRodTier = FishingRodTier.BAMBOO
        private set
    var activeBaitType: FishingBaitType = FishingBaitType.NORMAL
        private set
    var castFacingRight: Boolean = false
        private set
    var fishingAnimElapsedMs: Long = 0L
        private set
    var catchCelebrateRemainingSec: Float = 0f
        private set
    var failRecoverRemainingSec: Float = 0f
        private set
    private var lastIsNightOrWeather: Boolean = false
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
    private var waitTargetSec: Float = MIN_WAIT_SEC

    /** Target waktu tunggu acak lemparan pancing saat ini (`5 detik .. 5 menit`). */
    val currentWaitTargetSec: Float
        get() = waitTargetSec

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
    private var fightWaterX: Float = 0f
    private var fightWaterTargetX: Float = 0f
    private var fightWaterSprintTimerSec: Float = 0f

    /** `true` apabila ikan saat ini berada di dalam bar zona tangkap pemain. */
    val isFishInZone: Boolean
        get() {
            if (hookedFish == null) return false
            return abs(fightFishPos - fightZonePos) <= activeZoneHalfSize
        }

    /** Separuh lebar zona tangkap aktif (`0f..0.155f`, atau hingga `0.175f` khusus God Rod). */
    val activeZoneHalfSize: Float
        get() {
            val base = hookedFish?.fightZoneHalfSize ?: 0.10f
            val cap = if (activeRodTier == FishingRodTier.GOD) 0.175f else 0.155f
            return (base * activeRodTier.catchZoneBonusMult).coerceAtMost(cap)
        }

    /** Klip animasi karakter Devil saat memancing/selebrasi/kalah, atau `null` bila sedang tidak memancing. */
    val devilFishingAnimName: String?
        get() = when (phase) {
            FishingPhase.CASTING -> "fish_cast"
            FishingPhase.WAITING -> "fish_wait"
            FishingPhase.BITE -> "fish_bite"
            FishingPhase.FIGHTING,
            FishingPhase.REELING -> "fish_fight"
            FishingPhase.IDLE -> when {
                catchCelebrateRemainingSec > 0f -> "fish_catch"
                failRecoverRemainingSec > 0f -> "fish_fail"
                else -> null
            }
        }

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
     * Progres kemunculan **Boss Danau Kolosal** (`Umibozu`, `Hydra`, `Leviathan`, atau `Kraken`)
     * sebesar danau (`0f` tersembunyi .. `1f` muncul penuh + efek tepi danau dramatis!).
     */
    var krakenEmergence: Float = 0f
        private set
    var krakenShowcaseRemainingSec: Float = 0f
        private set
    var krakenAnimElapsedMs: Long = 0L
        private set
    var lakeBossIntroElapsedMs: Long = 0L
        private set
    var activeLakeBoss: FishSpecies? = null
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

    /** `true` bila Boss Danau kolosal (`Aspidochelone`/`Umibozu`/`Hydra`/`Leviathan`) sedang memutar intro 16-frame memakan umpan. */
    val isLakeBossIntroPlaying: Boolean
        get() = phase == FishingPhase.BITE &&
            (hookedFish == FishSpecies.ASPIDOCHELONE ||
                hookedFish == FishSpecies.UMIBOZU ||
                hookedFish == FishSpecies.HYDRA ||
                hookedFish == FishSpecies.LEVIATHAN)

    /** `true` bila Boss Danau kolosal (`Umibozu`/`Hydra`/`Leviathan`/`Kraken`) sedang mengamuk/thrashing. */
    val isKrakenThrashing: Boolean
        get() = ((hookedFish?.isLakeBoss == true) && (isFishSurging || phase == FishingPhase.FIGHTING)) ||
            (reelingFish?.isLakeBoss == true) ||
            krakenShowcaseRemainingSec > 2.2f

    /** Memicu gelombang riak baru pada permukaan air danau di koordinat [worldX]. */
    fun triggerWaterRipple(worldX: Float) {
        lastRippleWorldX = worldX
        lastRippleAgeSec = 0f
    }

    /** Memeriksa apakah posisi pemain `(playerX, playerY)` berada di tepi kanan (dermaga) atau kiri danau. */
    fun isWithinFishingShore(playerX: Float, playerY: Float, world: RealmWorld): Boolean =
        isWithinShore(playerX, playerY, world)

    /** Memulai lemparan kail dari tepi danau ke dalam air; Yggdrasil Rod dapat menembus lapisan es Musim Salju! */
    fun startCast(
        playerX: Float,
        playerY: Float,
        world: RealmWorld,
        isLakeFrozen: Boolean,
        rodTier: FishingRodTier = FishingRodTier.BAMBOO,
        isNightOrWeather: Boolean = false,
        baitType: FishingBaitType = FishingBaitType.NORMAL
    ): FishingCastOutcome {
        if (!isWithinFishingShore(playerX, playerY, world)) {
            return FishingCastOutcome.NOT_AT_SHORE
        }
        if (isLakeFrozen && !rodTier.canFishFrozenLake) {
            return FishingCastOutcome.LAKE_FROZEN
        }
        activeRodTier = rodTier
        activeBaitType = baitType
        lastIsNightOrWeather = isNightOrWeather
        catchCelebrateRemainingSec = 0f
        failRecoverRemainingSec = 0f
        fishingAnimElapsedMs = 0L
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
        waitTargetSec = computeWaitTargetSec(nextUnitFloat(), rodTier, baitType)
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
                    FishRarity.SAGA -> 0.72f
                    FishRarity.MYTHIC -> 0.55f
                    FishRarity.EPIC -> 0.34f
                    FishRarity.RARE -> 0.22f
                    else -> 0.14f
                }
                val fightHint = when (caught) {
                    FishSpecies.ASPIDOCHELONE -> "ASPIDOCHELONE (SAGA) BANGKIT! Pulau raksasa menyambar!"
                    FishSpecies.UMIBOZU -> "UMIBOZU (SAGA) BANGKIT! Tahan TARIK & ulur saat merah!"
                    FishSpecies.HYDRA -> "HYDRA 5 KEPALA (SAGA) MENYAMBAR! Tahan TARIK & ulur saat merah!"
                    FishSpecies.JORMUNGANDR -> "JÖRMUNGANDR (SAGA) MENYAMBAR! Tahan TARIK & ulur saat merah!"
                    FishSpecies.LEVIATHAN -> "LEVIATHAN (MITOS) MENYAMBAR! Tahan TARIK & ulur saat merah!"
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
        catchCelebrateRemainingSec = 0f
        failRecoverRemainingSec = 0f
        fishingAnimElapsedMs = 0L
        krakenShowcaseRemainingSec = 0f
        krakenEmergence = 0f
        krakenAnimElapsedMs = 0L
        lastRippleAgeSec = -1f
    }

    /**
     * Memajukan waktu tunggu pancing (`WAITING`) sejumlah [elapsedSec] detik saat pemain kembali
     * dari layar lain (mis. membuka Bot Terminal), ditahan tepat sebelum sambaran agar ikan tidak lepas
     * saat pemain sedang tidak melihat danau!
     */
    fun advanceBackgroundWaiting(elapsedSec: Float) {
        if (elapsedSec <= 0f || phase != FishingPhase.WAITING) return
        val maxWaitProgress = (waitTargetSec - 0.15f).coerceAtLeast(0f)
        phaseElapsedSec = (phaseElapsedSec + elapsedSec).coerceAtMost(maxWaitProgress)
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
        reelHeld: Boolean = false,
        isNightOrWeather: Boolean = lastIsNightOrWeather,
        isOverlayPaused: Boolean = false
    ): FishingStepResult {
        if (dtSec <= 0f) return EMPTY_RESULT
        val clampedDt = dtSec.coerceAtMost(0.1f)
        lastIsNightOrWeather = isNightOrWeather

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
        if (catchCelebrateRemainingSec > 0f) {
            catchCelebrateRemainingSec = (catchCelebrateRemainingSec - clampedDt).coerceAtLeast(0f)
            fishingAnimElapsedMs += (clampedDt * 1_000f).toLong().coerceAtLeast(1L)
            if (playerMovedOrJumped) {
                catchCelebrateRemainingSec = 0f
            }
        }
        if (failRecoverRemainingSec > 0f) {
            failRecoverRemainingSec = (failRecoverRemainingSec - clampedDt).coerceAtLeast(0f)
            fishingAnimElapsedMs += (clampedDt * 1_000f).toLong().coerceAtLeast(1L)
            if (playerMovedOrJumped) {
                failRecoverRemainingSec = 0f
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

        fishingAnimElapsedMs += (clampedDt * 1_000f).toLong().coerceAtLeast(1L)

        // Pastikan ujung joran selalu mengikuti ujung batang joran yang berputar di genggaman Devil!
        val dir = if (castFacingRight) 1f else -1f
        updateRodTipFromDevilPose(playerX, playerY)

        // Saat dialog Bot atau Mimir Shop sedang terbuka, pancing TIDAK dibatalkan!
        // Fase WAITING tetap berjalan hingga tepat sebelum sambaran; fase BITE/FIGHTING dijeda aman.
        if (isOverlayPaused) {
            if (phase == FishingPhase.WAITING) {
                val holdAt = (waitTargetSec - 0.15f).coerceAtLeast(0f)
                phaseElapsedSec = (phaseElapsedSec + clampedDt).coerceAtMost(holdAt)
            }
            return EMPTY_RESULT
        }

        // Pembatalan aman bila danau mendadak membeku di musim Salju (kecuali Yggdrasil Rod), ganti item, atau pemain berjalan pergi.
        if (isLakeFrozen && !activeRodTier.canFishFrozenLake) {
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
                        hookedFish = rollFishForActiveRod()
                    }
                    triggerWaterRipple(bobberTargetX)
                    FishingStepResult(
                        splashWorldX = bobberTargetX,
                        splashWorldY = waveSurfaceY,
                        godCastTriggered = activeRodTier == FishingRodTier.GOD,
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
                    hookedFish = rollFishForActiveRod()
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
                    val rolled = hookedFish ?: rollFishForActiveRod()
                    hookedFish = rolled
                    phase = FishingPhase.BITE
                    phaseElapsedSec = 0f
                    fishingAnimElapsedMs = 0L
                    lakeBossIntroElapsedMs = 0L
                    isLiveFishVisibleInWater = true
                    liveFishX = bobberTargetX
                    liveFishY = waveSurfaceY + 10f
                    liveFishFacingRight = bobberTargetX >= approachStartX
                    liveFishAnimClip = "bite"
                    triggerWaterRipple(bobberTargetX)
                    val isMonsterBite = isSeaMonster(rolled) || rolled == FishSpecies.SHARK
                    val isBossRarity = rolled.rarity.ordinal >= FishRarity.MYTHIC.ordinal
                    FishingStepResult(
                        splashWorldX = bobberTargetX,
                        splashWorldY = waveSurfaceY,
                        bigSplash = isMonsterBite,
                        biteTriggered = true,
                        bossEmergeTriggered = isBossRarity,
                        bossEmergeIsSaga = rolled.rarity == FishRarity.SAGA,
                        bossBiteTriggered = isBossRarity,
                        cameraTrauma = when {
                            rolled.isLakeBoss && rolled.rarity == FishRarity.SAGA -> 0.50f
                            rolled.isLakeBoss -> 0.42f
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
                if (isLakeBossIntroPlaying) {
                    lakeBossIntroElapsedMs += (clampedDt * 1_000f).toLong().coerceAtLeast(1L)
                }
                val biteWindowSec = if (isLakeBossIntroPlaying) BOSS_INTRO_BITE_WINDOW_SEC else BITE_WINDOW_SEC
                if (phaseElapsedSec >= biteWindowSec) {
                    cancelInternal()
                    failRecoverRemainingSec = FAIL_RECOVER_DURATION_SEC
                    fishingAnimElapsedMs = 0L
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
                val duration = when {
                    fish?.isLakeBoss == true -> KRAKEN_REEL_DURATION_SEC
                    fish == FishSpecies.JORMUNGANDR ||
                        fish == FishSpecies.MOBY_DICK ||
                        fish == FishSpecies.MEGALODON ||
                        fish == FishSpecies.MOSASAURUS -> MONSTER_REEL_DURATION_SEC
                    else -> REEL_DURATION_SEC
                }
                val t = (phaseElapsedSec / duration).coerceIn(0f, 1f)
                if (fish?.isLakeBoss == true) {
                    // Boss Danau (Umibozu/Hydra/Leviathan/Kraken) bangkit kolosal di tengah danau!
                    val lakeCenterX = (world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f
                    reelingFishX = lakeCenterX
                    reelingFishY = world.lakeSurfaceWorldY
                    liveFishX = lakeCenterX
                    liveFishY = world.lakeSurfaceWorldY
                    liveFishPitchDeg = 0f
                    bobberX = lakeCenterX + sin((t * Math.PI * 6.0)).toFloat() * 14f
                    bobberY = waveSurfaceY - t * 28f
                } else if (fish == FishSpecies.JORMUNGANDR ||
                    fish == FishSpecies.MOBY_DICK ||
                    fish == FishSpecies.MEGALODON ||
                    fish == FishSpecies.MOSASAURUS
                ) {
                    // Monster laut kolosal melompat breaching dramatis dari tengah Danau Bumi!
                    val lakeCenterX = (world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f
                    val targetX = lakeCenterX + dir * 24f
                    val arcHeight = when (fish) {
                        FishSpecies.JORMUNGANDR -> 126f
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
                    val usedRod = activeRodTier
                    cancelInternal()
                    if (caught != null) {
                        catchPopupFish = caught
                        catchPopupRemainingSec = if (isSeaMonster(caught)) {
                            KRAKEN_POPUP_DURATION_SEC
                        } else {
                            CATCH_POPUP_DURATION_SEC
                        }
                        catchCelebrateRemainingSec = CATCH_CELEBRATE_DURATION_SEC
                        fishingAnimElapsedMs = 0L
                        if (caught.isLakeBoss) {
                            activeLakeBoss = caught
                            krakenShowcaseRemainingSec = KRAKEN_SHOWCASE_DURATION_SEC
                            krakenEmergence = 1f
                        }
                        val doubleProc = usedRod.doubleCatchChance > 0f &&
                            !caught.isLakeBoss &&
                            caught.rarity != FishRarity.SAGA &&
                            nextUnitFloat() < usedRod.doubleCatchChance
                        val caughtQty = if (doubleProc) 2 else 1
                        val bonusGold = if (usedRod.goldBonusPct > 0) {
                            (caught.sellPriceCoins * caughtQty * usedRod.goldBonusPct / 100f)
                                .roundToInt()
                                .coerceAtLeast(1)
                        } else {
                            0
                        }
                        val prefix = when (caught.rarity) {
                            FishRarity.SAGA -> "SAGA! "
                            FishRarity.MYTHIC -> "MITOS! "
                            FishRarity.EPIC -> "EPIK! "
                            FishRarity.RARE -> "LANGKA! "
                            else -> ""
                        }
                        val qtyTag = if (caughtQty > 1) " x2!" else ""
                        val goldTag = if (bonusGold > 0) " (+$bonusGold koin)" else ""
                        val lakeMid = (world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f
                        FishingStepResult(
                            splashWorldX = if (isSeaMonster(caught)) lakeMid else null,
                            splashWorldY = if (isSeaMonster(caught)) world.lakeSurfaceWorldY else null,
                            bigSplash = isSeaMonster(caught) || caught == FishSpecies.SHARK,
                            caughtFish = caught,
                            caughtCount = caughtQty,
                            bonusCoins = bonusGold,
                            cameraTrauma = when {
                                caught.rarity == FishRarity.SAGA -> 0.85f
                                caught.isLakeBoss -> 0.78f
                                isSeaMonster(caught) -> 0.58f
                                caught == FishSpecies.SHARK -> 0.36f
                                else -> 0.12f
                            },
                            noticeMessage = "${prefix}Dapat ${caught.displayName}$qtyTag (${caught.dropRateLabel})$goldTag!",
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
        fishingAnimElapsedMs = 0L
        fightFishPos = 0.45f
        fightFishTarget = 0.55f
        fightFishMoveTimerSec = 0.45f
        fightZonePos = 0.45f
        fightZoneVel = 0f
        fightCatchProgress = INITIAL_FIGHT_PROGRESS
        lineTension = 0f
        isFishSurging = false
        fightWaterX = bobberX
        fightWaterTargetX = bobberX
        fightWaterSprintTimerSec = 0.22f
        val surgeFreqMult = activeRodTier.surgeFrequencyMult
        surgeTimerSec = if (fish.fightSurgeIntervalSec > 0f) {
            fish.fightSurgeIntervalSec * surgeFreqMult * (0.65f + nextUnitFloat() * 0.45f)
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
        val rod = activeRodTier
        // Pengali kemudahan tegas sesuai batas +100%..+200% (1.0x Starter, 2.0x..3.0x Rod Toko).
        val easeMult = rod.fightEaseMultiplier.coerceIn(1f, 3f)

        // 1. Update siklus amukan (SURGE) dengan pasif penjinak amukan (Heavenly / Yggdrasil Rod).
        var justStartedSurge = false
        if (fish.fightSurgeIntervalSec > 0f) {
            surgeTimerSec -= dtSec
            if (surgeTimerSec <= 0f) {
                if (isFishSurging) {
                    isFishSurging = false
                    surgeTimerSec = fish.fightSurgeIntervalSec * rod.surgeFrequencyMult * (0.75f + nextUnitFloat() * 0.55f)
                } else {
                    isFishSurging = true
                    justStartedSurge = true
                    val calmDurationFactor = (1f / rod.surgeFrequencyMult).coerceIn(0.62f, 1f)
                    surgeTimerSec = if (fish.isLakeBoss) {
                        (1.15f + nextUnitFloat() * 0.35f) * calmDurationFactor
                    } else {
                        (0.82f + nextUnitFloat() * 0.32f) * calmDurationFactor
                    }
                    fightFishTarget = if (fightFishPos > 0.5f) {
                        (0.08f + nextUnitFloat() * 0.22f)
                    } else {
                        (0.70f + nextUnitFloat() * 0.24f)
                    }
                    fightFishMoveTimerSec = 0.35f
                }
            }
        }

        // 2. AI pergerakan ikan target di track 0..1 (aktif & menantang di gauge kiri yang besar!).
        fightFishMoveTimerSec -= dtSec
        if (fightFishMoveTimerSec <= 0f) {
            val minT = 0.06f
            val maxT = 0.94f
            val hopSpan = (0.26f + fish.fightAgility * 0.34f).coerceAtMost(0.76f)
            val delta = (nextUnitFloat() * 2f - 1f) * hopSpan
            fightFishTarget = (fightFishPos + delta).coerceIn(minT, maxT)
            val baseInterval = (0.92f / fish.fightAgility.coerceAtLeast(0.45f)).coerceIn(0.26f, 1.10f)
            fightFishMoveTimerSec = baseInterval * (0.55f + nextUnitFloat() * 0.65f)
        }
        val agilityBoost = if (isFishSurging) 1.28f else 1.0f
        val rodControlDamping = 1f / (1f + (easeMult - 1f) * 0.15f)
        val maxFishStep = fish.fightAgility * 0.78f * agilityBoost * rodControlDamping * dtSec
        val diff = fightFishTarget - fightFishPos
        fightFishPos = if (abs(diff) <= maxFishStep) {
            fightFishTarget
        } else {
            (fightFishPos + if (diff > 0f) maxFishStep else -maxFishStep).coerceIn(0.05f, 0.95f)
        }

        // 3. Fisika bar zona tangkap pemain (lebar zona mendapat bonus Diamond / Yggdrasil Rod).
        val half = activeZoneHalfSize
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

        // 4. Ketegangan senar (Steel anti-snap & Heavenly pemulihan cepat!).
        val baseTensionRiseRate = when (fish) {
            FishSpecies.ASPIDOCHELONE -> 0.60f
            FishSpecies.UMIBOZU -> 0.58f
            FishSpecies.HYDRA -> 0.57f
            FishSpecies.JORMUNGANDR -> 0.55f
            FishSpecies.LEVIATHAN -> 0.53f
            FishSpecies.KRAKEN -> 0.50f
            FishSpecies.MOBY_DICK,
            FishSpecies.MEGALODON -> 0.48f
            FishSpecies.MOSASAURUS -> 0.46f
            FishSpecies.SHARK -> 0.46f
            FishSpecies.TUNA -> 0.42f
            else -> 0.38f
        }
        val tensionRiseRate = baseTensionRiseRate * rod.surgeTensionMult
        if (isFishSurging && reelHeld) {
            lineTension = (lineTension + tensionRiseRate * dtSec).coerceAtMost(1f)
        } else if (!reelHeld) {
            lineTension = (lineTension - TENSION_COOL_RELEASE_PER_SEC * rod.tensionCoolBonusMult * dtSec)
                .coerceAtLeast(0f)
        } else {
            val coolRate = (if (isFishInZone) 0.28f else 0.10f) * rod.tensionCoolBonusMult
            lineTension = (lineTension - coolRate * dtSec).coerceAtLeast(0f)
        }

        if (lineTension >= 1f) {
            cancelInternal()
            failRecoverRemainingSec = FAIL_RECOVER_DURATION_SEC
            fishingAnimElapsedMs = 0L
            return FishingStepResult(
                splashWorldX = bobberX,
                splashWorldY = waveSurfaceY,
                bigSplash = true,
                cameraTrauma = 0.30f,
                noticeMessage = "Senar putus! Ulur tombol TARIK saat ikan mengamuk (merah)!"
            )
        }

        // 5. Progres tangkapan diskalakan sesuai batas kemudahan +100%..+200% & pasif rod.
        //    Khusus Boss MITOS & SAGA: tetap menantang namun adil & terasa kuat saat memakai rod tingkat tinggi!
        val inZone = abs(fightFishPos - fightZonePos) <= half
        val monsterBonus = if (isSeaMonster(fish) || fish == FishSpecies.SHARK) rod.monsterReelBonusMult else 1f
        val isEpicBoss = fish.rarity.ordinal >= FishRarity.MYTHIC.ordinal
        val effectiveCatchRate = if (isEpicBoss) {
            val bossRodSpeedScale = (1f + (easeMult - 1f) * 0.35f) * (1f + (monsterBonus - 1f) * 0.70f)
            fish.fightCatchRatePerSec * bossRodSpeedScale
        } else {
            fish.fightCatchRatePerSec * (1f + (easeMult - 1f) * 0.55f) * monsterBonus
        }
        val effectiveDrainRate = (fish.fightDrainRatePerSec / (1f + (easeMult - 1f) * 0.35f)) * rod.outOfZoneDrainMult
        if (inZone && !(isFishSurging && reelHeld)) {
            if (isFishSurging) {
                // Saat ikan mengamuk & pemain tertib melepas tarik sambil menjaga zona, progres hanya melambat tipis.
                fightCatchProgress = (fightCatchProgress - effectiveDrainRate * 0.08f * dtSec).coerceAtLeast(0f)
            } else {
                fightCatchProgress = (fightCatchProgress + effectiveCatchRate * dtSec).coerceAtMost(1f)
            }
        } else {
            val drainMult = if (isFishSurging && !reelHeld) 0.30f else 1.0f
            fightCatchProgress = (fightCatchProgress - effectiveDrainRate * drainMult * dtSec).coerceAtLeast(0f)
        }

        // Gerak pelampung & ikan hidup melesat JAUH melintasi danau 512 px (menarik umpan menjauh saat melawan/SURGE,
        // lalu perlahan tertarik mendekati dermaga ketika pemain menahan ikan di dalam zona hijau!).
        val prevFishX = liveFishX
        val minW = world.lakeLeftWorldX + 24f
        val maxW = world.lakeRightWorldX - 24f
        val lakeSpan = (maxW - minW).coerceAtLeast(120f)
        val awayDir = if (castFacingRight) 1f else -1f
        val shoreSideX = if (castFacingRight) minW + 24f else maxW - 24f
        val farSideX = if (castFacingRight) maxW - 14f else minW + 14f

        val maxRoamSpan = when {
            isSeaMonster(fish) -> lakeSpan * 0.90f
            fish == FishSpecies.SHARK -> lakeSpan * 0.74f
            fish == FishSpecies.TUNA -> lakeSpan * 0.58f
            else -> lakeSpan * 0.42f
        }
        val sprintSpeed = when {
            isSeaMonster(fish) -> 185f
            fish == FishSpecies.SHARK -> 150f
            fish == FishSpecies.TUNA -> 125f
            else -> 92f
        } * (if (isFishSurging) 1.55f else 1.0f)

        fightWaterSprintTimerSec -= dtSec
        if (justStartedSurge) {
            // Saat SURGE, ikan kabur kencang menarik senar jauh ke seberang danau!
            val farBias = 0.68f + nextUnitFloat() * 0.28f
            fightWaterTargetX = (shoreSideX + awayDir * maxRoamSpan * farBias).coerceIn(minW, maxW)
            fightWaterSprintTimerSec = 0.70f + nextUnitFloat() * 0.45f
        } else if (fightWaterSprintTimerSec <= 0f) {
            // Lari melintang liar ke kiri/kanan danau; makin rendah progres makin jauh ke seberang!
            val escapeFactor = (1f - fightCatchProgress * 0.55f).coerceIn(0.32f, 1f)
            val roamFrac = (0.20f + nextUnitFloat() * 0.80f) * escapeFactor
            val rawTarget = shoreSideX + awayDir * maxRoamSpan * roamFrac
            // Sesekali berbalik mendadak ke arah berlawanan agar gerakan tarik-ulur terasa hidup!
            val dartShift = (nextUnitFloat() * 2f - 1f) * (maxRoamSpan * 0.35f)
            fightWaterTargetX = (rawTarget + dartShift).coerceIn(minW, maxW)
            fightWaterSprintTimerSec = (0.55f + nextUnitFloat() * 0.65f) / fish.fightAgility.coerceAtLeast(0.6f)
        }

        // Tarikan aktif pemain saat di zona hijau menarik ikan bertahap ke dermaga; jika lepas/SURGE ikan menyeret jauh!
        val effectiveTargetX = if (inZone && !isFishSurging) {
            val reelAnchorX = shoreSideX + awayDir * (maxRoamSpan * (1f - fightCatchProgress * 0.72f))
            fightWaterTargetX * 0.45f + reelAnchorX * 0.55f
        } else if (isFishSurging) {
            farSideX
        } else {
            fightWaterTargetX
        }.coerceIn(minW, maxW)

        val waterDx = effectiveTargetX - fightWaterX
        val maxStepX = sprintSpeed * dtSec
        fightWaterX = if (abs(waterDx) <= maxStepX) {
            effectiveTargetX
        } else {
            (fightWaterX + if (waterDx > 0f) maxStepX else -maxStepX).coerceIn(minW, maxW)
        }

        val pullOsc = sin((phaseElapsedSec * (if (isFishSurging) 24f else 13f)).toDouble()).toFloat()
        bobberX = (fightWaterX + pullOsc * 4.5f).coerceIn(minW, maxW)
        bobberY = waveSurfaceY + (if (isFishSurging) 6.5f else 3.5f) + abs(pullOsc) * 2.5f

        isLiveFishVisibleInWater = true
        liveFishX = bobberX
        val depthTarget = waveSurfaceY + 12f + (1f - fightFishPos) * 24f - (if (isFishSurging) 5f else 0f)
        liveFishY = depthTarget + sin((phaseElapsedSec * 14f).toDouble()).toFloat() * 3f
        val dxFish = liveFishX - prevFishX
        if (abs(dxFish) > 0.25f) {
            liveFishFacingRight = dxFish >= 0f
        } else {
            liveFishFacingRight = castFacingRight
        }
        val thrashTilt = sin((phaseElapsedSec * (if (isFishSurging) 28f else 16f)).toDouble()).toFloat() *
            (if (isFishSurging) 22f else 12f)
        liveFishPitchDeg = thrashTilt
        liveFishAnimClip = if (isFishSurging || !isFishInZone || abs(dxFish) > 1.8f) "struggle" else "swim"
        val animSpeed = if (isFishSurging || abs(dxFish) > 2.2f) 1_600f else 1_050f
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
                fish.rarity == FishRarity.SAGA -> 0.80f
                fish.isLakeBoss -> 0.68f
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
                bossSplashTriggered = fish.rarity.ordinal >= FishRarity.MYTHIC.ordinal,
                cameraTrauma = trauma,
                overrideFacingRight = castFacingRight
            )
        }
        if (fightCatchProgress <= 0f) {
            cancelInternal()
            failRecoverRemainingSec = FAIL_RECOVER_DURATION_SEC
            fishingAnimElapsedMs = 0L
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
            justStartedSurge && fish.isLakeBoss -> if (fish.rarity == FishRarity.SAGA) 0.44f else 0.36f
            justStartedSurge && fish == FishSpecies.SHARK -> 0.20f
            justStartedSurge -> 0.12f
            else -> 0f
        }
        return FishingStepResult(
            splashWorldX = if (emitSplash) bobberX else null,
            splashWorldY = if (emitSplash) waveSurfaceY else null,
            bigSplash = isFishSurging || fish.isLakeBoss,
            bossSplashTriggered = emitSplash && !justStartedSurge && fish.rarity.ordinal >= FishRarity.MYTHIC.ordinal,
            bossSurgeTriggered = justStartedSurge && fish.rarity.ordinal >= FishRarity.MYTHIC.ordinal,
            cameraTrauma = fightTrauma,
            overrideFacingRight = castFacingRight
        )
    }

    private fun updateKrakenEmergence(dtSec: Float) {
        val currentBoss = when {
            phase == FishingPhase.REELING && reelingFish?.isLakeBoss == true -> reelingFish
            (phase == FishingPhase.FIGHTING || phase == FishingPhase.BITE) && hookedFish?.isLakeBoss == true -> hookedFish
            krakenShowcaseRemainingSec > 0f -> activeLakeBoss ?: FishSpecies.KRAKEN
            else -> null
        }
        if (currentBoss != null) {
            activeLakeBoss = currentBoss
        }
        val target = when {
            krakenShowcaseRemainingSec > 0f -> {
                if (krakenShowcaseRemainingSec < 1.1f) {
                    (krakenShowcaseRemainingSec / 1.1f).coerceIn(0f, 1f)
                } else {
                    1f
                }
            }
            phase == FishingPhase.REELING && reelingFish?.isLakeBoss == true -> 1f
            phase == FishingPhase.FIGHTING && hookedFish?.isLakeBoss == true -> {
                (0.76f + fightCatchProgress * 0.24f).coerceIn(0.76f, 1.0f)
            }
            phase == FishingPhase.BITE && isLakeBossIntroPlaying -> 1f
            phase == FishingPhase.BITE && hookedFish?.isLakeBoss == true -> 0.18f
            else -> 0f
        }
        val blendRate = when {
            isLakeBossIntroPlaying -> 14.0f
            target > krakenEmergence -> 2.6f
            else -> 1.8f
        }
        val delta = target - krakenEmergence
        val maxStep = blendRate * dtSec
        krakenEmergence = if (abs(delta) <= maxStep) target else (krakenEmergence + if (delta > 0f) maxStep else -maxStep)
        if (krakenEmergence > 0.01f) {
            krakenAnimElapsedMs += (dtSec * 1_000f).toLong().coerceAtLeast(1L)
        } else if (target == 0f) {
            activeLakeBoss = null
        }
    }

    /** Memicu langsung fase sambaran ikan (opsional dengan spesies tertentu) untuk pengujian unit deterministik. */
    internal fun forceBiteForTest(forcedFish: FishSpecies? = null) {
        if (phase == FishingPhase.CASTING || phase == FishingPhase.WAITING) {
            hookedFish = forcedFish ?: FishDropTable.rollUnit(nextUnitFloat())
            phase = FishingPhase.BITE
            phaseElapsedSec = 0f
            lakeBossIntroElapsedMs = 0L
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

    private fun updateRodTipFromDevilPose(playerX: Float, playerY: Float) {
        val dir = if (castFacingRight) 1f else -1f
        val castStep = ((fishingAnimElapsedMs / 92L).toInt()).coerceIn(0, 3)
        val waitStep = ((fishingAnimElapsedMs / 265L).toInt()) % 4
        val biteStep = ((fishingAnimElapsedMs / 110L).toInt()) % 4
        val fightStep = ((fishingAnimElapsedMs / 105L).toInt()) % 4
        val handDx = when (phase) {
            FishingPhase.CASTING -> when (castStep) {
                0 -> 7f
                1 -> 4f
                2 -> 16f
                else -> 14f
            }
            FishingPhase.WAITING -> 14f
            FishingPhase.BITE -> when (biteStep) {
                1 -> 10f
                3 -> 13f
                else -> 12f
            }
            FishingPhase.FIGHTING,
            FishingPhase.REELING -> when (fightStep) {
                0 -> 10f
                1 -> 7f
                2 -> 13f
                else -> 8f
            }
            FishingPhase.IDLE -> 12f
        }
        val handDy = when (phase) {
            FishingPhase.CASTING -> when (castStep) {
                0 -> -32f
                1 -> -36f
                2 -> -28f
                else -> -24f
            }
            FishingPhase.WAITING -> if (waitStep in 1..2) -23f else -24f
            FishingPhase.BITE -> when (biteStep) {
                1 -> -30f
                3 -> -26f
                else -> -28f
            }
            FishingPhase.FIGHTING,
            FishingPhase.REELING -> when (fightStep) {
                0 -> -25f
                1 -> -27f
                2 -> -24f
                else -> -27f
            }
            FishingPhase.IDLE -> -24f
        }
        val tiltDeg = when (phase) {
            FishingPhase.CASTING -> when (castStep) {
                0 -> -36f
                1 -> -62f
                2 -> 20f
                else -> 4f
            }
            FishingPhase.WAITING -> if (waitStep in 1..2) 1f else 0f
            FishingPhase.BITE -> when (biteStep) {
                0 -> -18f
                1 -> -26f
                2 -> -16f
                else -> -10f
            }
            FishingPhase.FIGHTING,
            FishingPhase.REELING -> when (fightStep) {
                0 -> -18f
                1 -> -32f
                2 -> 4f
                else -> -28f
            }
            FishingPhase.IDLE -> -8f
        }
        val rad = Math.toRadians(tiltDeg.toDouble())
        val ca = cos(rad).toFloat()
        val sa = sin(rad).toFloat()
        // Vektor gagang (10,36) -> ujung joran (44,6) = (+34, -30)
        val rotTipX = 34f * ca - (-30f) * sa
        val rotTipY = 34f * sa + (-30f) * ca
        rodTipX = playerX + dir * (handDx + rotTipX)
        rodTipY = playerY + handDy + rotTipY
    }

    private fun rollFishForActiveRod(): FishSpecies =
        rollFishForRodAndBait(nextUnitFloat(), activeRodTier, activeBaitType, lastIsNightOrWeather)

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
        const val MIN_WAIT_SEC = 5.0f
        const val MAX_WAIT_SEC = 300.0f
        const val WAIT_SPAN_SEC = MAX_WAIT_SEC - MIN_WAIT_SEC
        const val APPROACH_DURATION_SEC = 1.6f
        const val BITE_WINDOW_SEC = 2.4f
        const val BOSS_INTRO_BITE_WINDOW_SEC = 3.2f
        const val REEL_DURATION_SEC = 0.62f
        const val MONSTER_REEL_DURATION_SEC = 0.92f
        const val KRAKEN_REEL_DURATION_SEC = 1.05f
        const val CATCH_POPUP_DURATION_SEC = 2.8f
        const val KRAKEN_POPUP_DURATION_SEC = 5.2f
        const val KRAKEN_SHOWCASE_DURATION_SEC = 6.0f
        const val CATCH_CELEBRATE_DURATION_SEC = 1.35f
        const val FAIL_RECOVER_DURATION_SEC = 1.25f
        const val INITIAL_FIGHT_PROGRESS = 0.22f
        private const val ZONE_LIFT_ACCEL = 3.05f
        private const val ZONE_GRAVITY = 2.65f
        private const val MAX_ZONE_VEL = 1.38f
        private const val TENSION_COOL_RELEASE_PER_SEC = 1.05f
        private const val MIN_CAST_DISTANCE_PX = 84f
        private const val CAST_DISTANCE_SPAN_PX = 210f
        private const val ROD_TIP_OFFSET_X = 38f
        private const val ROD_TIP_OFFSET_Y = 50f
        private const val MAX_RIPPLE_AGE_SEC = 1.8f
        private val EMPTY_RESULT = FishingStepResult()

        /**
         * Mengundi spesies ikan dengan menerapkan bonus keberuntungan joran [rodTier] + bonus rate
         * umpan [baitType] (`+100%..+130%` = `2.0x..2.3x`) secara deterministik sambil menjaga Kraken tetap terlangka.
         */
        fun rollFishForRod(
            unitFloat: Float,
            rodTier: FishingRodTier,
            isNightOrWeather: Boolean
        ): FishSpecies = rollFishForRodAndBait(
            unitFloat = unitFloat,
            rodTier = rodTier,
            baitType = FishingBaitType.NORMAL,
            isNightOrWeather = isNightOrWeather
        )

        /**
         * Menghitung waktu tunggu gigitan acak realistis pada rentang penuh **`5 detik` .. `5 menit`**
         * (`5.0f..300.0f`), dipercepat secara aditif oleh buff kecepatan sambaran joran (`+100%..+200%`)
         * dan umpan (`+100%..+500%`, total hingga `+700%` = `8x` lebih cepat), namun tidak pernah < `5 detik`!
         */
        fun computeWaitTargetSec(
            unitFloat: Float,
            rodTier: FishingRodTier = FishingRodTier.BAMBOO,
            baitType: FishingBaitType = FishingBaitType.NORMAL
        ): Float {
            val u = unitFloat.coerceIn(0f, 1f)
            val shaped = u * u * 0.45f + u * 0.55f
            val totalSpeedMult = (1f + (rodTier.biteSpeedBonusPct + baitType.biteSpeedBonusPct) / 100f)
                .coerceIn(1f, 8f)
            return (MIN_WAIT_SEC + (shaped * WAIT_SPAN_SEC) / totalSpeedMult)
                .coerceIn(MIN_WAIT_SEC, MAX_WAIT_SEC)
        }

        /**
         * Menghitung pengali probabilitas khusus spesies **MITOS & SAGA** secara eksak & aditif:
         * - **God Rod** saja = **`7x`**
         * - **God Bait** saja = **`7x`**
         * - **God Rod + God Bait ditumpuk** = **`14x`** (**aditif `7 + 7`, BUKAN `7 × 7 = 49x`!**)
         */
        fun mythicSagaRateMultiplier(
            rodTier: FishingRodTier,
            baitType: FishingBaitType,
            isNightOrWeather: Boolean = false
        ): Float {
            val rodIsGod = rodTier == FishingRodTier.GOD
            val baitIsGod = baitType == FishingBaitType.GOD_BAIT
            if (rodIsGod && baitIsGod) return 14f
            if (rodIsGod) return 7f + (baitType.rateBonusPct / 100f)
            if (baitIsGod) {
                val rodBonus = (rodTier.monsterLuckBoostPct +
                    if (isNightOrWeather) rodTier.nightOrWeatherMonsterBoostPct else 0) / 100f
                return 7f + rodBonus
            }
            val monsterBoostPct = rodTier.monsterLuckBoostPct +
                if (isNightOrWeather) rodTier.nightOrWeatherMonsterBoostPct else 0
            return (1f + monsterBoostPct / 100f) * baitType.rateMultiplier.coerceIn(1f, 2.30f)
        }

        fun rollFishForRodAndBait(
            unitFloat: Float,
            rodTier: FishingRodTier,
            baitType: FishingBaitType,
            isNightOrWeather: Boolean
        ): FishSpecies {
            val isDivine = rodTier == FishingRodTier.GOD || baitType == FishingBaitType.GOD_BAIT
            if (isDivine) {
                val divineMult = mythicSagaRateMultiplier(rodTier, baitType, isNightOrWeather)
                var mythicSagaSum = 0f
                var otherBaseSum = 0f
                for (sp in FishSpecies.entries) {
                    if (sp.rarity.ordinal >= FishRarity.MYTHIC.ordinal) {
                        mythicSagaSum += sp.weightPermille * divineMult
                    } else {
                        otherBaseSum += sp.weightPermille.toFloat()
                    }
                }
                val targetTotal = FishDropTable.TOTAL_WEIGHT_PERMILLE.toFloat()
                val otherScale = ((targetTotal - mythicSagaSum) / otherBaseSum.coerceAtLeast(1f))
                    .coerceAtLeast(0.05f)
                var totalWeight = 0f
                val weights = FloatArray(FishSpecies.entries.size)
                for (idx in FishSpecies.entries.indices) {
                    val sp = FishSpecies.entries[idx]
                    val w = if (sp.rarity.ordinal >= FishRarity.MYTHIC.ordinal) {
                        sp.weightPermille * divineMult
                    } else {
                        sp.weightPermille * otherScale
                    }
                    weights[idx] = w
                    totalWeight += w
                }
                val target = unitFloat.coerceIn(0f, 0.999999f) * totalWeight
                var acc = 0f
                for (idx in FishSpecies.entries.indices) {
                    acc += weights[idx]
                    if (target < acc) return FishSpecies.entries[idx]
                }
                return FishSpecies.MINNOW
            }

            val monsterBoostPct = rodTier.monsterLuckBoostPct +
                if (isNightOrWeather) rodTier.nightOrWeatherMonsterBoostPct else 0
            val baitRateMult = baitType.rateMultiplier.coerceIn(1f, 2.30f)
            if (monsterBoostPct <= 0 && rodTier != FishingRodTier.GOLDEN && baitRateMult <= 1f) {
                return FishDropTable.rollUnit(unitFloat)
            }
            val monsterScale = (1f + monsterBoostPct / 100f) * baitRateMult
            val rareScale = (if (rodTier == FishingRodTier.GOLDEN) 1.30f else 1f) * baitRateMult
            val goldenUncommonScale = if (rodTier == FishingRodTier.GOLDEN) 1.30f else 1f
            var totalWeight = 0f
            val weights = FloatArray(FishSpecies.entries.size)
            for (idx in FishSpecies.entries.indices) {
                val sp = FishSpecies.entries[idx]
                val w = when {
                    isSeaMonster(sp) || sp == FishSpecies.SHARK -> sp.weightPermille * monsterScale
                    sp == FishSpecies.TUNA -> sp.weightPermille * rareScale
                    sp == FishSpecies.GOLDFISH -> sp.weightPermille * goldenUncommonScale
                    else -> sp.weightPermille.toFloat()
                }
                weights[idx] = w
                totalWeight += w
            }
            val target = unitFloat.coerceIn(0f, 0.999999f) * totalWeight
            var acc = 0f
            for (idx in FishSpecies.entries.indices) {
                acc += weights[idx]
                if (target < acc) return FishSpecies.entries[idx]
            }
            return FishSpecies.MINNOW
        }

        /** Bernilai `true` bagi 9 monster laut kolosal (Aspidochelone, Umibozu, Hydra, Jörmungandr, Leviathan, Kraken, Moby Dick, Megalodon, Mosasaurus). */
        fun isSeaMonster(species: FishSpecies?): Boolean = when (species) {
            FishSpecies.ASPIDOCHELONE,
            FishSpecies.UMIBOZU,
            FishSpecies.HYDRA,
            FishSpecies.JORMUNGANDR,
            FishSpecies.LEVIATHAN,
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
