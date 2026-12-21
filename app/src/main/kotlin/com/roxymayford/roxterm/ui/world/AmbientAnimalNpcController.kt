package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.TileMap
import kotlin.math.abs
import kotlin.math.sin

/**
 * Status perilaku aktif satu hewan NPC 2.5D, masing-masing terhubung ke klip animasi
 * pada sprite sheet (`idle`, `walk`, `run`, `jump`, `fly`, `special`, `sleep`, `eat`,
 * `mischief`, `affection`, `build_snowman`).
 */
enum class AmbientAnimalState(val clipName: String) {
    IDLE("idle"),
    WALK("walk"),
    RUN("run"),
    JUMP("jump"),
    FLY("fly"),
    SPECIAL("special"),
    SLEEP("sleep"),
    EAT("eat"),
    MISCHIEF("mischief"),
    AFFECTION("affection"),
    BUILD_SNOWMAN("build_snowman")
}

/**
 * Fase jadwal harian seluruh hewan NPC berdasarkan waktu lokal perangkat & cuaca badai salju:
 * - `NEST_SLEEP`: pukul 23:00–06:00, seluruh NPC berkumpul tidur di Sarang (`npc_nest`) sebelah Yggdrasil.
 * - `STORM_SHELTER`: saat Badai Salju musim dingin aktif, seluruh NPC berteduh tenang di dalam gubuk kayu Sarang.
 * - `MORNING_MEAL`: pukul 06:00–06:30, seluruh NPC sarapan bersama di Tempat Makan (`npc_dining`).
 * - `FREE_ROAM`: pukul 06:30–23:00 saat tidak badai, seluruh NPC berpatroli tenang di zona masing-masing.
 */
enum class AmbientSchedulePhase {
    FREE_ROAM,
    NEST_SLEEP,
    MORNING_MEAL,
    STORM_SHELTER,
    PLAYER_FEAST
}

/**
 * Konstanta jadwal harian hewan NPC tanpa alokasi heap untuk evaluasi setiap frame.
 */
object AmbientSchedule {
    const val SECONDS_PER_DAY = 86_400f
    const val NEST_SLEEP_START_SEC = 23f * 3_600f
    const val MORNING_MEAL_START_SEC = 6f * 3_600f
    const val MORNING_MEAL_END_SEC = 6.5f * 3_600f
    const val DEFAULT_DAYTIME_SECONDS = 12f * 3_600f

    /** Menentukan [AmbientSchedulePhase] aktif dari detik lokal hari berjalan (`0f..<86_400f`). */
    fun phaseFor(daySeconds: Float): AmbientSchedulePhase {
        val wrapped = ((daySeconds % SECONDS_PER_DAY) + SECONDS_PER_DAY) % SECONDS_PER_DAY
        return when {
            wrapped >= NEST_SLEEP_START_SEC || wrapped < MORNING_MEAL_START_SEC -> AmbientSchedulePhase.NEST_SLEEP
            wrapped < MORNING_MEAL_END_SEC -> AmbientSchedulePhase.MORNING_MEAL
            else -> AmbientSchedulePhase.FREE_ROAM
        }
    }

    /**
     * Memecah jadwal aktif dengan mempertimbangkan badai salju musim dingin:
     * tidur malam (`23:00–06:00`) tetap prioritas utama, sedangkan badai salju siang/pagi
     * membuat seluruh hewan NPC segera berlindung di dalam gubuk kayu Sarang (`STORM_SHELTER`).
     */
    fun resolvePhase(daySeconds: Float, isSnowstormActive: Boolean): AmbientSchedulePhase {
        val base = phaseFor(daySeconds)
        if (base == AmbientSchedulePhase.NEST_SLEEP) return base
        return if (isSnowstormActive) AmbientSchedulePhase.STORM_SHELTER else base
    }
}

/**
 * State satu hewan NPC 2.5D (`bat_bot`, `cat_bot`, `dog_bot`, `dragon_bot`, `wild_dragon`)
 * dengan rutinitas tenang siang hari serta jadwal malam di Sarang (23:00–06:00) dan
 * sarapan pagi di Tempat Makan (06:00–06:30). Dimutasi in-place pada 60 Hz.
 */
class AmbientAnimalNpc(
    val spriteId: String,
    val isFlying: Boolean,
    val canSoar: Boolean,
    var x: Float,
    var y: Float,
    val baseY: Float,
    val minX: Float,
    val maxX: Float,
    val moveSpeedPxPerSec: Float,
    val bobAmplitudePx: Float,
    val bobFreqRadPerSec: Float,
    val phaseOffsetRad: Float,
    var facingRight: Boolean,
    var behavior: AmbientAnimalState,
    var stateDurationSec: Float,
    var stateRemainingSec: Float,
    val nestSpotX: Float,
    val nestSpotY: Float,
    val nestFacingRight: Boolean,
    val diningSpotX: Float,
    val diningSpotY: Float,
    val diningFacingRight: Boolean,
    val lavaLeftX: Float,
    val lavaRightX: Float,
    val lakeLeftX: Float = 0f,
    val lakeRightX: Float = 0f,
    val isEarthResident: Boolean = false,
    var animElapsedMs: Long = 0L,
    private var routineStep: Int = 0,
    private var routineCycle: Int = 0,
    private val slotSeed: Int = 0,
    var activeSchedulePhase: AmbientSchedulePhase = AmbientSchedulePhase.FREE_ROAM,
    var settledInScheduleSpot: Boolean = false,
    val canClimbPlatforms: Boolean = spriteId == "cat_bot" || spriteId == "dog_bot" || spriteId.startsWith("pet_")
) {
    /** True jika NPC ini adalah Pet Chibi hasil konversi spesies MITOS/SAGA di Mimir Shop. */
    val isChibiPet: Boolean
        get() = spriteId.startsWith("pet_")
    private var returningToFreeRoam: Boolean = false
    var surfaceY: Float = baseY
        private set
    var vy: Float = 0f
        private set
    var controlledByInteraction: Boolean = false
    var controlledBySnowmanBuild: Boolean = false
    private var platformJumpCooldownSec: Float = 2f + (slotSeed % 4) * 1.1f
    private var platformStayRemainingSec: Float = 0f
    private var droppingFromPlatform: Boolean = false
    private var dropIgnorePlatformY: Float = -1f

    /** Nama klip animasi aktif (`"idle"`, `"walk"`, `"run"`, `"jump"`, `"fly"`, `"special"`, `"sleep"`, `"eat"`, `"mischief"`, `"affection"`). */
    val animName: String
        get() = behavior.clipName

    /** Bernilai `true` saat hewan sedang melayang di udara sehingga bayangan menempel di kaki disembunyikan. */
    val isAirborne: Boolean
        get() = when {
            settledInScheduleSpot && (behavior == AmbientAnimalState.SLEEP || activeSchedulePhase == AmbientSchedulePhase.STORM_SHELTER) -> false
            controlledByInteraction || controlledBySnowmanBuild -> isFlying
            isFlying -> true
            canClimbPlatforms -> y < surfaceY - AIRBORNE_SHADOW_THRESHOLD_PX
            else -> y < baseY - AIRBORNE_SHADOW_THRESHOLD_PX
        }

    /**
     * Memajukan simulasi jadwal harian ([schedulePhase]) atau patroli tenang siang hari satu langkah [dtSec].
     */
    fun step(
        dtSec: Float,
        elapsedSec: Float,
        schedulePhase: AmbientSchedulePhase = AmbientSchedulePhase.FREE_ROAM,
        tileMap: TileMap? = null
    ) {
        if (dtSec <= 0f) return
        animElapsedMs += (dtSec * 1_000f).toLong().coerceAtLeast(1L)

        if (controlledByInteraction || controlledBySnowmanBuild) {
            return
        }

        if (schedulePhase != activeSchedulePhase) {
            val prevPhase = activeSchedulePhase
            activeSchedulePhase = schedulePhase
            settledInScheduleSpot = false
            returningToFreeRoam = schedulePhase == AmbientSchedulePhase.FREE_ROAM &&
                prevPhase != AmbientSchedulePhase.FREE_ROAM
            if (schedulePhase != AmbientSchedulePhase.FREE_ROAM && canClimbPlatforms) {
                surfaceY = baseY
                droppingFromPlatform = y < baseY - 2f
                dropIgnorePlatformY = -1f
            }
        }

        when (schedulePhase) {
            AmbientSchedulePhase.NEST_SLEEP -> {
                stepCommuteOrSettle(
                    dtSec = dtSec,
                    elapsedSec = elapsedSec,
                    targetX = nestSpotX,
                    targetY = nestSpotY,
                    targetFacingRight = nestFacingRight,
                    settledState = AmbientAnimalState.SLEEP,
                    eatBob = false
                )
            }
            AmbientSchedulePhase.STORM_SHELTER -> {
                stepCommuteOrSettle(
                    dtSec = dtSec,
                    elapsedSec = elapsedSec,
                    targetX = nestSpotX,
                    targetY = nestSpotY,
                    targetFacingRight = nestFacingRight,
                    settledState = AmbientAnimalState.IDLE,
                    eatBob = false
                )
            }
            AmbientSchedulePhase.MORNING_MEAL,
            AmbientSchedulePhase.PLAYER_FEAST -> {
                stepCommuteOrSettle(
                    dtSec = dtSec,
                    elapsedSec = elapsedSec,
                    targetX = diningSpotX,
                    targetY = diningSpotY,
                    targetFacingRight = diningFacingRight,
                    settledState = AmbientAnimalState.EAT,
                    eatBob = true
                )
            }
            AmbientSchedulePhase.FREE_ROAM -> {
                if (returningToFreeRoam) {
                    stepFreeRoamReturn(dtSec)
                } else {
                    stepDaytimeRoutine(dtSec, elapsedSec, tileMap)
                }
            }
        }
    }

    /**
     * Memajukan timer state secara langsung sejumlah [advanceSec] detik (untuk pengujian rutinitas panjang
     * serta transisi jadwal malam/makan tanpa meloop ratusan ribu frame 16 ms).
     */
    internal fun fastForwardForTest(
        advanceSec: Float,
        elapsedSec: Float,
        schedulePhase: AmbientSchedulePhase = AmbientSchedulePhase.FREE_ROAM
    ) {
        var remaining = advanceSec
        var simElapsed = elapsedSec
        while (remaining > 0f) {
            val chunk = if (schedulePhase == AmbientSchedulePhase.FREE_ROAM && !returningToFreeRoam) {
                minOf(remaining, stateRemainingSec.coerceAtLeast(0.016f))
            } else {
                minOf(remaining, 0.05f)
            }
            val moveStep = chunk.coerceAtMost(0.1f)
            if (schedulePhase == AmbientSchedulePhase.FREE_ROAM && !returningToFreeRoam) {
                stateRemainingSec -= (chunk - moveStep)
            }
            simElapsed += chunk
            step(moveStep, simElapsed, schedulePhase)
            remaining -= chunk
        }
    }

    private fun stepCommuteOrSettle(
        dtSec: Float,
        elapsedSec: Float,
        targetX: Float,
        targetY: Float,
        targetFacingRight: Boolean,
        settledState: AmbientAnimalState,
        eatBob: Boolean
    ) {
        val dx = targetX - x
        val distX = abs(dx)
        val distY = abs(targetY - y)

        if (settledInScheduleSpot || (distX <= ARRIVAL_EPSILON_PX && distY <= ARRIVAL_EPSILON_PX)) {
            x = targetX
            facingRight = targetFacingRight
            settledInScheduleSpot = true
            switchClipIfNeeded(settledState)
            y = if (eatBob) {
                computeEatBobY(targetY, elapsedSec)
            } else {
                targetY
            }
            return
        }

        settledInScheduleSpot = false
        if (distX > 0.5f) {
            facingRight = dx >= 0f
        }
        moveTowardsTarget(dtSec = dtSec, targetX = targetX, targetY = targetY)
    }

    private fun stepFreeRoamReturn(dtSec: Float) {
        val safeLeft = (minX + HOME_RETURN_MARGIN_PX).coerceAtMost((minX + maxX) * 0.5f)
        val safeRight = (maxX - HOME_RETURN_MARGIN_PX).coerceAtLeast((minX + maxX) * 0.5f)
        val targetHomeX = x.coerceIn(safeLeft, safeRight)
        val dx = targetHomeX - x
        val distX = abs(dx)
        val distY = abs(baseY - y)

        val arrivedHome = distX <= ARRIVAL_EPSILON_PX &&
            (distY <= ARRIVAL_EPSILON_PX || (isFlying && distY <= bobAmplitudePx + 2f))
        if (arrivedHome) {
            x = x.coerceIn(minX, maxX)
            y = baseY
            surfaceY = baseY
            vy = 0f
            droppingFromPlatform = false
            returningToFreeRoam = false
            settledInScheduleSpot = false
            routineStep = 0
            ensureClearDirection()
            enterState(AmbientAnimalState.WALK, durationFor(AmbientAnimalState.WALK))
            return
        }

        if (distX > 0.5f) {
            facingRight = dx >= 0f
        }
        moveTowardsTarget(dtSec = dtSec, targetX = targetHomeX, targetY = baseY)
    }

    private fun moveTowardsTarget(
        dtSec: Float,
        targetX: Float,
        targetY: Float
    ) {
        val dx = targetX - x
        val distX = abs(dx)
        val nearOrCrossingHazard = crossesLavaRange(x, targetX) || crossesLakeRange(x, targetX)
        val closeToHazard = isCloseToLava(x) || isCloseToLake(x)
        val awaitingHazardAscent = !isFlying && canSoar &&
            nearOrCrossingHazard &&
            closeToHazard &&
            y > baseY - LAVA_CLEARANCE_ALTITUDE_PX

        when {
            isFlying -> {
                switchClipIfNeeded(AmbientAnimalState.FLY)
                val speed = maxOf(moveSpeedPxPerSec * BAT_COMMUTE_MULT, MIN_BAT_COMMUTE_SPEED)
                if (!awaitingHazardAscent) {
                    x = stepScalar(x, targetX, speed * dtSec)
                }
                val desiredY = if (distX > 120f) baseY else targetY
                y = stepScalar(y, desiredY, VERTICAL_SETTLE_SPEED * dtSec)
            }
            canSoar -> {
                val mustStayAirborne = nearOrCrossingHazard && closeToHazard
                val shouldFly = mustStayAirborne ||
                    ((distX > DRAGON_COMMUTE_FLY_DIST_PX || nearOrCrossingHazard) && distX > 72f) ||
                    (y < baseY - 10f && distX > 72f)
                if (shouldFly) {
                    switchClipIfNeeded(AmbientAnimalState.FLY)
                    val speed = maxOf(moveSpeedPxPerSec * DRAGON_COMMUTE_MULT, MIN_DRAGON_COMMUTE_SPEED)
                    if (!awaitingHazardAscent) {
                        x = stepScalar(x, targetX, speed * dtSec)
                    }
                    y = stepScalar(y, baseY - DRAGON_COMMUTE_ALTITUDE_PX, DRAGON_CLIMB_SPEED * dtSec)
                } else {
                    switchClipIfNeeded(AmbientAnimalState.WALK)
                    val speed = maxOf(moveSpeedPxPerSec * DRAGON_WALK_COMMUTE_MULT, MIN_DRAGON_WALK_SPEED)
                    if (!awaitingHazardAscent) {
                        x = stepScalar(x, targetX, speed * dtSec)
                    }
                    y = stepScalar(y, targetY, DRAGON_CLIMB_SPEED * dtSec)
                }
            }
            else -> {
                val clip = if (y < targetY - 3f) {
                    AmbientAnimalState.JUMP
                } else if (distX > 150f) {
                    AmbientAnimalState.RUN
                } else {
                    AmbientAnimalState.WALK
                }
                switchClipIfNeeded(clip)
                val speed = maxOf(moveSpeedPxPerSec * PET_COMMUTE_MULT, MIN_PET_COMMUTE_SPEED)
                x = stepScalar(x, targetX, speed * dtSec)
                if (droppingFromPlatform || y < targetY - 1f) {
                    vy += PET_PLATFORM_GRAVITY * dtSec
                    y += vy * dtSec
                    if (y >= targetY) {
                        y = targetY
                        surfaceY = targetY
                        vy = 0f
                        droppingFromPlatform = false
                    }
                } else {
                    y = stepScalar(y, targetY, VERTICAL_SETTLE_SPEED * dtSec)
                    surfaceY = y
                }
            }
        }
    }

    private fun crossesLavaRange(fromX: Float, toX: Float): Boolean {
        if (lavaRightX <= lavaLeftX) return false
        val low = minOf(fromX, toX)
        val high = maxOf(fromX, toX)
        return high >= lavaLeftX - LAVA_APPROACH_MARGIN_PX && low <= lavaRightX + LAVA_APPROACH_MARGIN_PX
    }

    private fun isCloseToLava(posX: Float): Boolean {
        if (lavaRightX <= lavaLeftX) return false
        return posX in (lavaLeftX - LAVA_ASCENT_GUARD_PX)..(lavaRightX + LAVA_ASCENT_GUARD_PX)
    }

    private fun crossesLakeRange(fromX: Float, toX: Float): Boolean {
        if (lakeRightX <= lakeLeftX) return false
        val low = minOf(fromX, toX)
        val high = maxOf(fromX, toX)
        return high >= lakeLeftX - LAVA_APPROACH_MARGIN_PX && low <= lakeRightX + LAVA_APPROACH_MARGIN_PX
    }

    private fun isCloseToLake(posX: Float): Boolean {
        if (lakeRightX <= lakeLeftX) return false
        return posX in (lakeLeftX - LAVA_ASCENT_GUARD_PX)..(lakeRightX + LAVA_ASCENT_GUARD_PX)
    }

    private fun computeEatBobY(targetY: Float, elapsedSec: Float): Float {
        return if (isFlying) {
            targetY + sin((elapsedSec * 3.2f + phaseOffsetRad).toDouble()).toFloat() * 2.5f
        } else {
            targetY
        }
    }

    private fun stepDaytimeRoutine(dtSec: Float, elapsedSec: Float, tileMap: TileMap?) {
        if (canClimbPlatforms && tileMap != null && stepPlatformClimbing(dtSec, tileMap)) {
            return
        }

        stateRemainingSec -= dtSec
        val progress = (1f - (stateRemainingSec / stateDurationSec.coerceAtLeast(0.05f))).coerceIn(0f, 1f)
        val dir = if (facingRight) 1f else -1f

        when (behavior) {
            AmbientAnimalState.WALK -> {
                advanceHorizontalOnSurface(dir * moveSpeedPxPerSec * dtSec, tileMap)
                y = computeBaseOrHoverY(elapsedSec, hoverScale = 1f)
            }
            AmbientAnimalState.RUN -> {
                val speedMult = when {
                    canSoar -> DRAGON_RUN_SPEED_MULT
                    isFlying -> BAT_TURBO_SPEED_MULT
                    else -> GROUND_RUN_SPEED_MULT
                }
                advanceHorizontalOnSurface(dir * moveSpeedPxPerSec * speedMult * dtSec, tileMap)
                y = if (isFlying) {
                    computeBaseOrHoverY(elapsedSec, hoverScale = 1.15f)
                } else {
                    surfaceY
                }
            }
            AmbientAnimalState.JUMP -> {
                val speedMult = if (isFlying) BAT_SWOOP_SPEED_MULT else JUMP_HORIZ_SPEED_MULT
                advanceHorizontal(dir * moveSpeedPxPerSec * speedMult * dtSec)
                y = when {
                    canSoar -> baseY - progress * DRAGON_SOAR_ALTITUDE_PX
                    isFlying -> baseY + sin((progress * Math.PI * 2.0)).toFloat() * BAT_SWOOP_ARC_PX
                    else -> surfaceY - (4f * progress * (1f - progress)) * GROUND_JUMP_HEIGHT_PX
                }
            }
            AmbientAnimalState.FLY -> {
                val speedMult = when {
                    canSoar -> DRAGON_SOAR_SPEED_MULT
                    isFlying -> BAT_TURBO_SPEED_MULT
                    else -> GROUND_RUN_SPEED_MULT
                }
                advanceHorizontal(dir * moveSpeedPxPerSec * speedMult * dtSec)
                y = when {
                    canSoar -> {
                        val hover = sin((elapsedSec * DRAGON_BOB_FREQ + phaseOffsetRad).toDouble()).toFloat() *
                            DRAGON_BOB_AMP_PX
                        val landingFrac = if (stateRemainingSec < DRAGON_LANDING_SEC) {
                            (stateRemainingSec / DRAGON_LANDING_SEC).coerceIn(0f, 1f)
                        } else {
                            1f
                        }
                        baseY - (DRAGON_SOAR_ALTITUDE_PX + hover) * landingFrac
                    }
                    isFlying -> computeBaseOrHoverY(elapsedSec, hoverScale = 1.25f)
                    else -> surfaceY - abs(sin((elapsedSec * ZOOMIE_HOP_FREQ + phaseOffsetRad).toDouble())).toFloat() *
                        ZOOMIE_HOP_HEIGHT_PX
                }
            }
            AmbientAnimalState.IDLE -> {
                y = computeBaseOrHoverY(elapsedSec, hoverScale = 0.7f)
            }
            AmbientAnimalState.SPECIAL -> {
                y = computeBaseOrHoverY(elapsedSec, hoverScale = 0.5f)
            }
            AmbientAnimalState.SLEEP -> {
                y = computeBaseOrHoverY(elapsedSec, hoverScale = 0.35f)
            }
            AmbientAnimalState.EAT,
            AmbientAnimalState.MISCHIEF,
            AmbientAnimalState.AFFECTION,
            AmbientAnimalState.BUILD_SNOWMAN -> {
                y = computeBaseOrHoverY(elapsedSec, hoverScale = 0.6f)
            }
        }

        if (stateRemainingSec <= 0f) {
            transitionNextState()
        }
    }

    /**
     * Memicu lompatan nyata bagi `cat_bot` dan `dog_bot` menuju platform satu arah (`ONE_WAY`)
     * di atasnya, berpatroli di atas platform, dan turun kembali ke tanah atau jadwal dengan mulus.
     */
    internal fun triggerPlatformJumpForTest(dirRight: Boolean): Boolean {
        if (!canClimbPlatforms) return false
        facingRight = dirRight
        vy = PET_PLATFORM_JUMP_VELOCITY
        droppingFromPlatform = false
        dropIgnorePlatformY = -1f
        platformJumpCooldownSec = 6f
        switchClipIfNeeded(AmbientAnimalState.JUMP)
        return true
    }

    private fun stepPlatformClimbing(dtSec: Float, tileMap: TileMap): Boolean {
        val tileSize = tileMap.tileSize.toFloat()

        // 1. Jika sedang melayang di udara (melompat ke atas platform atau turun ke tanah)
        if (y < surfaceY - 0.5f || abs(vy) > 0.5f || droppingFromPlatform) {
            val prevY = y
            vy = (vy + PET_PLATFORM_GRAVITY * dtSec).coerceAtMost(PET_MAX_FALL_SPEED)
            y += vy * dtSec
            val dir = if (facingRight) 1f else -1f
            advanceHorizontal(dir * maxOf(moveSpeedPxPerSec * PET_PLATFORM_JUMP_HORIZ_MULT, 46f) * dtSec)
            switchClipIfNeeded(AmbientAnimalState.JUMP)

            if (vy >= 0f) {
                val landedPlatY = findLandingOneWayY(tileMap, prevY, y)
                if (landedPlatY != null &&
                    landedPlatY < baseY - 4f &&
                    (!droppingFromPlatform || abs(landedPlatY - dropIgnorePlatformY) > 4f)
                ) {
                    y = landedPlatY
                    surfaceY = landedPlatY
                    vy = 0f
                    droppingFromPlatform = false
                    dropIgnorePlatformY = -1f
                    platformStayRemainingSec = 8f + ((slotSeed + routineCycle) % 4) * 3f
                    platformJumpCooldownSec = 3.2f
                    enterState(AmbientAnimalState.WALK, durationFor(AmbientAnimalState.WALK))
                    return true
                }
                if (y >= baseY) {
                    y = baseY
                    surfaceY = baseY
                    vy = 0f
                    droppingFromPlatform = false
                    dropIgnorePlatformY = -1f
                    platformJumpCooldownSec = 4.5f
                    enterState(AmbientAnimalState.WALK, durationFor(AmbientAnimalState.WALK))
                    return true
                }
            }
            return true
        }

        // 2. Sedang menapak di atas tanah atau di atas platform: hitung mundur cooldown lompat
        if (platformJumpCooldownSec > 0f) {
            platformJumpCooldownSec = (platformJumpCooldownSec - dtSec).coerceAtLeast(0f)
        }
        val onElevatedPlatform = surfaceY < baseY - 1f
        if (onElevatedPlatform) {
            if (!hasOneWayTileAtWorld(tileMap, x, surfaceY)) {
                // Terlepas dari tepi platform -> turun mulus ke platform bawah atau tanah
                droppingFromPlatform = true
                dropIgnorePlatformY = surfaceY
                surfaceY = baseY
                vy = 10f
                switchClipIfNeeded(AmbientAnimalState.JUMP)
                return true
            }
            if (platformStayRemainingSec > 0f) {
                platformStayRemainingSec = (platformStayRemainingSec - dtSec).coerceAtLeast(0f)
            }
            if (platformStayRemainingSec <= 0f &&
                (behavior == AmbientAnimalState.WALK || behavior == AmbientAnimalState.RUN)
            ) {
                // Pilih antara terus ke tepi untuk melompat turun atau turun lewat platform
                droppingFromPlatform = true
                dropIgnorePlatformY = surfaceY
                surfaceY = baseY
                vy = -120f
                switchClipIfNeeded(AmbientAnimalState.JUMP)
                return true
            }
        }

        // Jika akan tidur atau sedang idle lama di atas platform, diam tenang; saat berjalan cari platform di atas!
        val canProbeJump = platformJumpCooldownSec <= 0f &&
            (behavior == AmbientAnimalState.WALK || behavior == AmbientAnimalState.RUN)
        if (canProbeJump) {
            val dirInt = if (facingRight) 1 else -1
            val currentTileX = (x / tileSize).toInt().coerceIn(0, tileMap.width - 1)
            val surfaceRow = (surfaceY / tileSize).toInt()
            for (ahead in 1..2) {
                val probeTx = currentTileX + dirInt * ahead
                if (probeTx !in 0 until tileMap.width) continue
                val probeWorldX = probeTx * tileSize + tileSize * 0.5f
                if (probeWorldX !in minX..maxX || isCloseToLava(probeWorldX) || isCloseToLake(probeWorldX)) continue
                for (rowOffset in 2..3) {
                    val targetRow = surfaceRow - rowOffset
                    if (targetRow >= 1 && tileMap.isOneWay(probeTx, targetRow)) {
                        vy = PET_PLATFORM_JUMP_VELOCITY
                        droppingFromPlatform = false
                        dropIgnorePlatformY = -1f
                        platformJumpCooldownSec = 6.5f
                        switchClipIfNeeded(AmbientAnimalState.JUMP)
                        return true
                    }
                }
            }
        }

        return false
    }

    private fun advanceHorizontalOnSurface(dx: Float, tileMap: TileMap?) {
        if (tileMap != null && canClimbPlatforms && surfaceY < baseY - 1f) {
            val nextX = (x + dx).coerceIn(minX, maxX)
            if (!hasOneWayTileAtWorld(tileMap, nextX, surfaceY)) {
                if (platformStayRemainingSec <= 1.5f) {
                    droppingFromPlatform = true
                    dropIgnorePlatformY = surfaceY
                    surfaceY = baseY
                    vy = -110f
                    switchClipIfNeeded(AmbientAnimalState.JUMP)
                    x = nextX
                } else {
                    facingRight = !facingRight
                }
                return
            }
        }
        advanceHorizontal(dx)
    }

    private fun hasOneWayTileAtWorld(tileMap: TileMap, worldX: Float, platformTopY: Float): Boolean {
        val tileSize = tileMap.tileSize.toFloat()
        val tx = (worldX / tileSize).toInt().coerceIn(0, tileMap.width - 1)
        val row = (platformTopY / tileSize).toInt()
        return tileMap.isOneWay(tx, row)
    }

    private fun findLandingOneWayY(tileMap: TileMap, prevY: Float, nextY: Float): Float? {
        val tileSize = tileMap.tileSize.toFloat()
        val tx = (x / tileSize).toInt().coerceIn(0, tileMap.width - 1)
        val startRow = ((prevY - 4f) / tileSize).toInt().coerceIn(0, tileMap.height - 1)
        val endRow = ((nextY + 2f) / tileSize).toInt().coerceIn(0, tileMap.height - 1)
        for (row in startRow..endRow) {
            if (!tileMap.isOneWay(tx, row)) continue
            val platTop = row * tileSize
            if (prevY <= platTop + 6f && nextY >= platTop) {
                return platTop
            }
        }
        return null
    }

    internal fun syncSurfaceAfterInteraction() {
        vy = 0f
        droppingFromPlatform = false
        dropIgnorePlatformY = -1f
        if (isFlying && y > baseY - 24f) {
            y = baseY
        } else if (!isFlying && !canSoar && y > baseY) {
            y = baseY
            surfaceY = baseY
        }
    }

    private fun switchClipIfNeeded(target: AmbientAnimalState) {
        if (behavior != target) {
            behavior = target
            animElapsedMs = 0L
        }
    }

    private fun computeBaseOrHoverY(elapsedSec: Float, hoverScale: Float): Float {
        if (!isFlying) return surfaceY
        return baseY + sin((elapsedSec * bobFreqRadPerSec + phaseOffsetRad).toDouble()).toFloat() *
            bobAmplitudePx * hoverScale
    }

    private fun advanceHorizontal(dx: Float) {
        x += dx
        if (x <= minX) {
            x = minX
            facingRight = true
        } else if (x >= maxX) {
            x = maxX
            facingRight = false
        }
    }

    private fun transitionNextState() {
        val schedule = when {
            isChibiPet -> CHIBI_PET_ROUTINE
            canSoar -> DRAGON_ROUTINE
            isFlying -> BAT_ROUTINE
            else -> GROUND_PET_ROUTINE
        }
        routineStep = (routineStep + 1) % schedule.size
        if (routineStep == 0) {
            routineCycle++
        }
        val next = schedule[routineStep]
        if (next == AmbientAnimalState.WALK || next == AmbientAnimalState.RUN) {
            ensureClearDirection()
        }
        enterState(next, durationFor(next))
    }

    private fun durationFor(state: AmbientAnimalState): Float {
        val hash = (routineCycle * 7 + slotSeed * 3 + routineStep) and 0x7FFF
        val frac = (hash % 5) / 4f // 0.0, 0.25, 0.5, 0.75, 1.0 (teratur & tenang)
        if (isChibiPet) {
            return when (state) {
                AmbientAnimalState.WALK -> 16f + frac * 16f
                AmbientAnimalState.RUN -> 10f + frac * 8f
                AmbientAnimalState.IDLE,
                AmbientAnimalState.EAT,
                AmbientAnimalState.MISCHIEF,
                AmbientAnimalState.BUILD_SNOWMAN -> 6f + frac * 6f
                AmbientAnimalState.AFFECTION -> 2.8f
                AmbientAnimalState.JUMP -> JUMP_DURATION_SEC
                AmbientAnimalState.FLY -> 14f + frac * 10f
                AmbientAnimalState.SPECIAL -> 2.8f
                AmbientAnimalState.SLEEP -> 24f + frac * 20f
            }
        }
        return when (state) {
            AmbientAnimalState.WALK -> WALK_MIN_SEC + frac * WALK_SPAN_SEC
            AmbientAnimalState.RUN -> RUN_MIN_SEC + frac * RUN_SPAN_SEC
            AmbientAnimalState.IDLE,
            AmbientAnimalState.EAT,
            AmbientAnimalState.MISCHIEF,
            AmbientAnimalState.AFFECTION,
            AmbientAnimalState.BUILD_SNOWMAN -> IDLE_MIN_SEC + frac * IDLE_SPAN_SEC
            AmbientAnimalState.JUMP -> JUMP_DURATION_SEC
            AmbientAnimalState.FLY -> FLY_MIN_SEC + frac * FLY_SPAN_SEC
            AmbientAnimalState.SPECIAL -> SPECIAL_DURATION_SEC
            AmbientAnimalState.SLEEP -> {
                // Tidur tenang 10 menit s/d 60 menit (kelipatan rapi 5 menit: 600s..3600s)
                val stepIdx = (routineCycle * 3 + slotSeed * 2) % SLEEP_STEP_COUNT
                SLEEP_MIN_SEC + stepIdx * SLEEP_STEP_SEC
            }
        }
    }

    private fun ensureClearDirection() {
        val span = (maxX - minX).coerceAtLeast(1f)
        val nearLeft = (x - minX) < span * EDGE_TURN_MARGIN
        val nearRight = (maxX - x) < span * EDGE_TURN_MARGIN
        if (nearLeft) {
            facingRight = true
        } else if (nearRight) {
            facingRight = false
        }
    }

    private fun enterState(next: AmbientAnimalState, durationSec: Float) {
        behavior = next
        stateDurationSec = durationSec.coerceAtLeast(0.1f)
        stateRemainingSec = stateDurationSec
        animElapsedMs = 0L
    }

    companion object {
        private const val EDGE_TURN_MARGIN = 0.14f
        private const val AIRBORNE_SHADOW_THRESHOLD_PX = 2.5f
        private const val ARRIVAL_EPSILON_PX = 2.5f
        private const val HOME_RETURN_MARGIN_PX = 24f
        private const val GROUND_JUMP_HEIGHT_PX = 28f
        private const val JUMP_HORIZ_SPEED_MULT = 1.25f
        private const val BAT_SWOOP_SPEED_MULT = 1.45f
        private const val BAT_SWOOP_ARC_PX = 18f
        private const val BAT_TURBO_SPEED_MULT = 1.55f
        private const val DRAGON_RUN_SPEED_MULT = 1.85f
        private const val GROUND_RUN_SPEED_MULT = 1.75f
        private const val DRAGON_SOAR_ALTITUDE_PX = 68f
        private const val DRAGON_SOAR_SPEED_MULT = 1.55f
        private const val DRAGON_BOB_FREQ = 2.8f
        private const val DRAGON_BOB_AMP_PX = 9f
        private const val DRAGON_LANDING_SEC = 0.80f
        private const val ZOOMIE_HOP_FREQ = 12f
        private const val ZOOMIE_HOP_HEIGHT_PX = 5f
        private const val PET_PLATFORM_JUMP_VELOCITY = -410f
        private const val PET_PLATFORM_GRAVITY = 1_040f
        private const val PET_MAX_FALL_SPEED = 420f
        private const val PET_PLATFORM_JUMP_HORIZ_MULT = 1.65f

        private const val BAT_COMMUTE_MULT = 1.85f
        private const val MIN_BAT_COMMUTE_SPEED = 72f
        private const val DRAGON_COMMUTE_MULT = 2.45f
        private const val MIN_DRAGON_COMMUTE_SPEED = 84f
        private const val DRAGON_WALK_COMMUTE_MULT = 1.65f
        private const val MIN_DRAGON_WALK_SPEED = 52f
        private const val PET_COMMUTE_MULT = 1.80f
        private const val MIN_PET_COMMUTE_SPEED = 54f
        private const val DRAGON_COMMUTE_FLY_DIST_PX = 270f
        private const val DRAGON_COMMUTE_ALTITUDE_PX = 56f
        private const val DRAGON_CLIMB_SPEED = 110f
        private const val VERTICAL_SETTLE_SPEED = 95f
        private const val LAVA_APPROACH_MARGIN_PX = 32f
        private const val LAVA_ASCENT_GUARD_PX = 36f
        private const val LAVA_CLEARANCE_ALTITUDE_PX = 36f

        // Timer tenang & konsisten (tidak hiperaktif berubah tiap 2 detik)
        internal const val JUMP_DURATION_SEC = 0.68f
        internal const val SPECIAL_DURATION_SEC = 2.1f
        internal const val IDLE_MIN_SEC = 45f
        internal const val IDLE_SPAN_SEC = 75f          // 45 dtk – 2 menit
        internal const val WALK_MIN_SEC = 180f
        internal const val WALK_SPAN_SEC = 240f         // 3 – 7 menit
        internal const val RUN_MIN_SEC = 55f
        internal const val RUN_SPAN_SEC = 65f           // 55 dtk – 2 menit
        internal const val FLY_MIN_SEC = 150f
        internal const val FLY_SPAN_SEC = 180f          // 2.5 – 5.5 menit
        internal const val SLEEP_MIN_SEC = 600f         // 10 menit
        internal const val SLEEP_MAX_SEC = 3_600f       // 60 menit (1 jam)
        private const val SLEEP_STEP_SEC = 300f         // kenaikan rapi per 5 menit
        private const val SLEEP_STEP_COUNT = 11         // 600, 900, ..., 3600 detik

        private val DRAGON_ROUTINE = arrayOf(
            AmbientAnimalState.WALK,
            AmbientAnimalState.IDLE,
            AmbientAnimalState.RUN,
            AmbientAnimalState.JUMP,
            AmbientAnimalState.FLY,
            AmbientAnimalState.SPECIAL,
            AmbientAnimalState.WALK,
            AmbientAnimalState.SLEEP
        )

        private val GROUND_PET_ROUTINE = arrayOf(
            AmbientAnimalState.WALK,
            AmbientAnimalState.IDLE,
            AmbientAnimalState.RUN,
            AmbientAnimalState.SPECIAL,
            AmbientAnimalState.WALK,
            AmbientAnimalState.SLEEP
        )

        private val CHIBI_PET_ROUTINE = arrayOf(
            AmbientAnimalState.WALK,
            AmbientAnimalState.IDLE,
            AmbientAnimalState.AFFECTION,
            AmbientAnimalState.WALK,
            AmbientAnimalState.SPECIAL,
            AmbientAnimalState.IDLE,
            AmbientAnimalState.WALK,
            AmbientAnimalState.SLEEP
        )

        private val BAT_ROUTINE = arrayOf(
            AmbientAnimalState.WALK,
            AmbientAnimalState.FLY,
            AmbientAnimalState.IDLE,
            AmbientAnimalState.SPECIAL,
            AmbientAnimalState.SLEEP
        )

        private fun stepScalar(current: Float, target: Float, maxDelta: Float): Float {
            val diff = target - current
            return if (abs(diff) <= maxDelta) target else current + if (diff > 0f) maxDelta else -maxDelta
        }
    }
}

/**
 * Pengelola seluruh hewan NPC 2.5D (`bat_bot`, `cat_bot`, `dog_bot`, `dragon_bot`, `wild_dragon`)
 * yang berkeliaran tenang di Bumi dan Surga, lalu berkumpul tidur di Sarang (23:00–06:00)
 * dan sarapan bersama di Tempat Makan (06:00–06:30).
 */
class AmbientAnimalNpcController {

    private var syncedWorldWidthTiles: Int = -1
    private var syncedSpawnX: Float = Float.NaN
    private var syncedNestX: Float = Float.NaN
    private var syncedActiveChibiPets: Set<FishSpecies> = emptySet()
    private val mutableNpcs = ArrayList<AmbientAnimalNpc>(DEFAULT_NPC_COUNT + FishSpecies.CHIBI_PET_SPECIES.size)

    /** Daftar baca-saja seluruh hewan NPC aktif (9 hewan bawaan + Pet Chibi MITOS/SAGA yang aktif). */
    val npcs: List<AmbientAnimalNpc>
        get() = mutableNpcs

    /**
     * Memastikan roster NPC sinkron dengan dimensi [world] & daftar [activeChibiPets], lalu memajukan simulasi satu frame
     * sesuai waktu lokal [daySeconds], status badai salju [isSnowstormActive], serta kehadiran
     * ikan hasil pancingan yang ditaruh pemain di Tempat Makan ([hasPlayerFoodAtDining]).
     */
    fun update(
        world: RealmWorld,
        dtSec: Float,
        elapsedMs: Long,
        daySeconds: Float = AmbientSchedule.DEFAULT_DAYTIME_SECONDS,
        isSnowstormActive: Boolean = false,
        hasPlayerFoodAtDining: Boolean = false,
        activeChibiPets: Set<FishSpecies> = emptySet()
    ) {
        ensureSynced(world, daySeconds, isSnowstormActive)
        syncChibiPets(activeChibiPets, world, daySeconds, isSnowstormActive)
        val clampedDt = dtSec.coerceIn(0f, MAX_STEP_DT_SEC)
        val elapsedSec = elapsedMs / 1_000f
        val basePhase = AmbientSchedule.resolvePhase(daySeconds, isSnowstormActive)
        for (i in mutableNpcs.indices) {
            val npc = mutableNpcs[i]
            val effectivePhase = if (basePhase == AmbientSchedulePhase.FREE_ROAM &&
                hasPlayerFoodAtDining &&
                npc.isEarthResident
            ) {
                AmbientSchedulePhase.PLAYER_FEAST
            } else {
                basePhase
            }
            npc.step(clampedDt, elapsedSec, effectivePhase, world.tileMap)
        }
    }

    /**
     * Menyinkronkan daftar Pet Chibi MITOS/SAGA aktif (`indices >= DEFAULT_NPC_COUNT`) secara idempoten
     * tanpa menggeser indeks 9 hewan bawaan (`0..8`). Mengembalikan `true` jika daftar pet berubah.
     */
    fun syncChibiPets(
        activeChibiPets: Set<FishSpecies>,
        world: RealmWorld,
        daySeconds: Float = AmbientSchedule.DEFAULT_DAYTIME_SECONDS,
        isSnowstormActive: Boolean = false
    ): Boolean {
        val validActive = activeChibiPets.filterTo(LinkedHashSet()) { it.chibiPetSpriteId != null }
        if (validActive == syncedActiveChibiPets) return false

        val desiredSpriteIds = validActive.mapNotNullTo(LinkedHashSet()) { it.chibiPetSpriteId }
        val existingBySpriteId = LinkedHashMap<String, AmbientAnimalNpc>()
        for (i in DEFAULT_NPC_COUNT until mutableNpcs.size) {
            val existing = mutableNpcs[i]
            if (existing.spriteId in desiredSpriteIds) {
                existingBySpriteId[existing.spriteId] = existing
            }
        }
        while (mutableNpcs.size > DEFAULT_NPC_COUNT) {
            mutableNpcs.removeAt(mutableNpcs.lastIndex)
        }

        val initialPhase = AmbientSchedule.resolvePhase(daySeconds, isSnowstormActive)
        for (speciesIdx in FishSpecies.CHIBI_PET_SPECIES.indices) {
            val species = FishSpecies.CHIBI_PET_SPECIES[speciesIdx]
            if (species !in validActive) continue
            val petSpriteId = species.chibiPetSpriteId ?: continue
            val retained = existingBySpriteId[petSpriteId]
            if (retained != null) {
                mutableNpcs.add(retained)
            } else {
                mutableNpcs.add(
                    createChibiPetNpc(
                        petIndex = speciesIdx,
                        spriteId = petSpriteId,
                        world = world,
                        initialPhase = initialPhase
                    )
                )
            }
        }
        syncedActiveChibiPets = validActive
        return true
    }

    /** Menghitung jumlah hewan NPC yang sudah tiba dan aktif menyantap makanan di Tempat Makan. */
    fun countSettledDiningEaters(): Int {
        var count = 0
        for (i in mutableNpcs.indices) {
            val npc = mutableNpcs[i]
            if (npc.settledInScheduleSpot &&
                (npc.activeSchedulePhase == AmbientSchedulePhase.PLAYER_FEAST ||
                    npc.activeSchedulePhase == AmbientSchedulePhase.MORNING_MEAL)
            ) {
                count++
            }
        }
        return count
    }

    /**
     * Menginisialisasi ulang daftar hewan NPC apabila tata letak dunia berubah ukuran atau bergeser.
     */
    fun ensureSynced(
        world: RealmWorld,
        daySeconds: Float = AmbientSchedule.DEFAULT_DAYTIME_SECONDS,
        isSnowstormActive: Boolean = false
    ) {
        if (syncedWorldWidthTiles == world.tileMap.width &&
            abs(syncedSpawnX - world.spawnX) <= 0.5f &&
            abs(syncedNestX - world.nestX) <= 0.5f &&
            mutableNpcs.isNotEmpty()
        ) {
            return
        }
        syncedWorldWidthTiles = world.tileMap.width
        syncedSpawnX = world.spawnX
        syncedNestX = world.nestX
        val previousChibiPets = syncedActiveChibiPets
        syncedActiveChibiPets = emptySet()
        mutableNpcs.clear()
        populateForWorld(world, mutableNpcs, AmbientSchedule.resolvePhase(daySeconds, isSnowstormActive))
        if (previousChibiPets.isNotEmpty()) {
            syncChibiPets(previousChibiPets, world, daySeconds, isSnowstormActive)
        }
    }

    companion object {
        private const val DEFAULT_NPC_COUNT = 9
        private const val MAX_STEP_DT_SEC = 0.1f

        private fun tileCenterX(tileX: Int): Float = tileX * RealmLayout.TILE_SIZE + 16f

        private data class SanctuarySpotSpec(
            val nestDx: Float,
            val nestDy: Float,
            val nestFacingRight: Boolean,
            val diningDx: Float,
            val diningDy: Float,
            val diningFacingRight: Boolean
        )

        private val SPOT_SPECS = arrayOf(
            SanctuarySpotSpec(-18f, -3f, true, -34f, 0f, true),
            SanctuarySpotSpec(6f, -2f, false, -10f, 0f, true),
            SanctuarySpotSpec(-44f, -22f, true, -28f, -32f, true),
            SanctuarySpotSpec(-40f, -4f, true, -54f, 0f, true),
            SanctuarySpotSpec(44f, -22f, false, 28f, -32f, false),
            SanctuarySpotSpec(40f, -4f, false, 54f, 0f, false),
            SanctuarySpotSpec(22f, -3f, false, 14f, 0f, false),
            SanctuarySpotSpec(-62f, -1f, true, -74f, 0f, true),
            SanctuarySpotSpec(50f, -1f, false, 74f, 0f, false)
        )

        private val CHIBI_SPOT_SPECS = arrayOf(
            SanctuarySpotSpec(-54f, -2f, true, -64f, 0f, true),
            SanctuarySpotSpec(-30f, -2f, true, -44f, 0f, true),
            SanctuarySpotSpec(-8f, -2f, true, -22f, 0f, true),
            SanctuarySpotSpec(14f, -2f, false, -2f, 0f, true),
            SanctuarySpotSpec(32f, -2f, false, 24f, 0f, false),
            SanctuarySpotSpec(58f, -2f, false, 44f, 0f, false),
            SanctuarySpotSpec(-70f, -2f, true, 64f, 0f, false),
            SanctuarySpotSpec(70f, -2f, false, -84f, 0f, true)
        )

        private fun createChibiPetNpc(
            petIndex: Int,
            spriteId: String,
            world: RealmWorld,
            initialPhase: AmbientSchedulePhase
        ): AmbientAnimalNpc {
            val bounds = world.zoneBounds
            val center = bounds.centerTileX
            val earthGroundSafeMinTile = world.lakeStartTileX + world.lakeWidthTiles + 1
            val earthEnd = center + RealmLayout.EARTH_RADIUS_TILES
            val groundY = world.spawnY
            val minX = tileCenterX(earthGroundSafeMinTile + 1)
            val maxX = tileCenterX((earthEnd - 3).coerceAtLeast(earthGroundSafeMinTile + 6))
            val spreadFrac = (petIndex + 1f) / (FishSpecies.CHIBI_PET_SPECIES.size + 1f)
            val homeX = (world.baitShopX + (petIndex - 3.5f) * 26f).coerceIn(minX, maxX)
            val spot = CHIBI_SPOT_SPECS[petIndex % CHIBI_SPOT_SPECS.size]
            val nestX = world.nestX + spot.nestDx
            val nestY = world.nestY + spot.nestDy
            val diningX = world.diningX + spot.diningDx
            val diningY = world.diningY + spot.diningDy
            val lavaLeftX = world.lavaStartTileX * RealmLayout.TILE_SIZE.toFloat()
            val lavaRightX = (world.lavaStartTileX + world.lavaWidthTiles) * RealmLayout.TILE_SIZE.toFloat()
            val startX: Float
            val startY: Float
            val startFacing: Boolean
            val startBehavior: AmbientAnimalState
            val settled: Boolean
            when (initialPhase) {
                AmbientSchedulePhase.NEST_SLEEP -> {
                    startX = nestX
                    startY = nestY
                    startFacing = spot.nestFacingRight
                    startBehavior = AmbientAnimalState.SLEEP
                    settled = true
                }
                AmbientSchedulePhase.STORM_SHELTER -> {
                    startX = nestX
                    startY = nestY
                    startFacing = spot.nestFacingRight
                    startBehavior = AmbientAnimalState.IDLE
                    settled = true
                }
                AmbientSchedulePhase.MORNING_MEAL,
                AmbientSchedulePhase.PLAYER_FEAST -> {
                    startX = diningX
                    startY = diningY
                    startFacing = spot.diningFacingRight
                    startBehavior = AmbientAnimalState.EAT
                    settled = true
                }
                AmbientSchedulePhase.FREE_ROAM -> {
                    startX = homeX
                    startY = groundY
                    startFacing = petIndex % 2 == 0
                    startBehavior = AmbientAnimalState.AFFECTION
                    settled = false
                }
            }
            return AmbientAnimalNpc(
                spriteId = spriteId,
                isFlying = false,
                canSoar = false,
                x = startX,
                y = startY,
                baseY = groundY,
                minX = minX,
                maxX = maxX,
                moveSpeedPxPerSec = 26f + (petIndex % 4) * 3f,
                bobAmplitudePx = 0f,
                bobFreqRadPerSec = 0f,
                phaseOffsetRad = spreadFrac * 6.28f,
                facingRight = startFacing,
                behavior = startBehavior,
                stateDurationSec = 2.8f,
                stateRemainingSec = 2.8f,
                nestSpotX = nestX,
                nestSpotY = nestY,
                nestFacingRight = spot.nestFacingRight,
                diningSpotX = diningX,
                diningSpotY = diningY,
                diningFacingRight = spot.diningFacingRight,
                lavaLeftX = lavaLeftX,
                lavaRightX = lavaRightX,
                lakeLeftX = world.lakeLeftWorldX,
                lakeRightX = world.lakeRightWorldX,
                isEarthResident = true,
                animElapsedMs = (petIndex * 180L),
                routineStep = 2,
                slotSeed = 20 + petIndex,
                activeSchedulePhase = initialPhase,
                settledInScheduleSpot = settled,
                canClimbPlatforms = true
            )
        }

        private fun createNpc(
            slotIndex: Int,
            world: RealmWorld,
            initialPhase: AmbientSchedulePhase,
            spriteId: String,
            isFlying: Boolean,
            canSoar: Boolean,
            homeX: Float,
            baseY: Float,
            minX: Float,
            maxX: Float,
            moveSpeedPxPerSec: Float,
            bobAmplitudePx: Float,
            bobFreqRadPerSec: Float,
            phaseOffsetRad: Float,
            homeFacingRight: Boolean,
            homeBehavior: AmbientAnimalState,
            homeDurationSec: Float,
            animElapsedMs: Long,
            routineStep: Int,
            slotSeed: Int,
            isEarthResident: Boolean = false
        ): AmbientAnimalNpc {
            val spot = SPOT_SPECS[slotIndex]
            val nestX = world.nestX + spot.nestDx
            val nestY = world.nestY + spot.nestDy
            val diningX = world.diningX + spot.diningDx
            val diningY = world.diningY + spot.diningDy
            val lavaLeftX = world.lavaStartTileX * RealmLayout.TILE_SIZE.toFloat()
            val lavaRightX = (world.lavaStartTileX + world.lavaWidthTiles) * RealmLayout.TILE_SIZE.toFloat()
            val lakeLeftX = world.lakeLeftWorldX
            val lakeRightX = world.lakeRightWorldX

            val startX: Float
            val startY: Float
            val startFacing: Boolean
            val startBehavior: AmbientAnimalState
            val settled: Boolean
            when (initialPhase) {
                AmbientSchedulePhase.NEST_SLEEP -> {
                    startX = nestX
                    startY = nestY
                    startFacing = spot.nestFacingRight
                    startBehavior = AmbientAnimalState.SLEEP
                    settled = true
                }
                AmbientSchedulePhase.STORM_SHELTER -> {
                    startX = nestX
                    startY = nestY
                    startFacing = spot.nestFacingRight
                    startBehavior = AmbientAnimalState.IDLE
                    settled = true
                }
                AmbientSchedulePhase.MORNING_MEAL,
                AmbientSchedulePhase.PLAYER_FEAST -> {
                    startX = diningX
                    startY = diningY
                    startFacing = spot.diningFacingRight
                    startBehavior = AmbientAnimalState.EAT
                    settled = true
                }
                AmbientSchedulePhase.FREE_ROAM -> {
                    startX = homeX
                    startY = baseY
                    startFacing = homeFacingRight
                    startBehavior = homeBehavior
                    settled = false
                }
            }

            return AmbientAnimalNpc(
                spriteId = spriteId,
                isFlying = isFlying,
                canSoar = canSoar,
                x = startX,
                y = startY,
                baseY = baseY,
                minX = minX,
                maxX = maxX,
                moveSpeedPxPerSec = moveSpeedPxPerSec,
                bobAmplitudePx = bobAmplitudePx,
                bobFreqRadPerSec = bobFreqRadPerSec,
                phaseOffsetRad = phaseOffsetRad,
                facingRight = startFacing,
                behavior = startBehavior,
                stateDurationSec = homeDurationSec,
                stateRemainingSec = homeDurationSec,
                nestSpotX = nestX,
                nestSpotY = nestY,
                nestFacingRight = spot.nestFacingRight,
                diningSpotX = diningX,
                diningSpotY = diningY,
                diningFacingRight = spot.diningFacingRight,
                lavaLeftX = lavaLeftX,
                lavaRightX = lavaRightX,
                lakeLeftX = lakeLeftX,
                lakeRightX = lakeRightX,
                isEarthResident = isEarthResident,
                animElapsedMs = animElapsedMs,
                routineStep = routineStep,
                slotSeed = slotSeed,
                activeSchedulePhase = initialPhase,
                settledInScheduleSpot = settled
            )
        }

        private fun populateForWorld(
            world: RealmWorld,
            out: MutableList<AmbientAnimalNpc>,
            initialPhase: AmbientSchedulePhase
        ) {
            val bounds = world.zoneBounds
            val center = bounds.centerTileX
            // Batas aman sebelah kanan Danau Bumi agar hewan darat Bumi tidak pernah tercebur saat patroli.
            val earthGroundSafeMinTile = world.lakeStartTileX + world.lakeWidthTiles + 2
            val earthEnd = center + RealmLayout.EARTH_RADIUS_TILES
            val groundY = world.spawnY

            // 1. Cyber-Cat di Bumi (bebas melompat naik ke platform bilik kanan Bumi juga)
            out.add(
                createNpc(
                    slotIndex = 0,
                    world = world,
                    initialPhase = initialPhase,
                    spriteId = "cat_bot",
                    isFlying = false,
                    canSoar = false,
                    homeX = tileCenterX(center - 6),
                    baseY = groundY,
                    minX = tileCenterX(earthGroundSafeMinTile + 2),
                    maxX = tileCenterX(center + 14),
                    moveSpeedPxPerSec = 26f,
                    bobAmplitudePx = 0f,
                    bobFreqRadPerSec = 0f,
                    phaseOffsetRad = 0f,
                    homeFacingRight = true,
                    homeBehavior = AmbientAnimalState.WALK,
                    homeDurationSec = 240f,
                    animElapsedMs = 0L,
                    routineStep = 0,
                    slotSeed = 1,
                    isEarthResident = true
                )
            )

            // 2. Cyber-Dog di Bumi
            out.add(
                createNpc(
                    slotIndex = 1,
                    world = world,
                    initialPhase = initialPhase,
                    spriteId = "dog_bot",
                    isFlying = false,
                    canSoar = false,
                    homeX = tileCenterX(center + 6),
                    baseY = groundY,
                    minX = tileCenterX(center - 4),
                    maxX = tileCenterX(earthEnd - 4),
                    moveSpeedPxPerSec = 32f,
                    bobAmplitudePx = 0f,
                    bobFreqRadPerSec = 0f,
                    phaseOffsetRad = 0.4f,
                    homeFacingRight = false,
                    homeBehavior = AmbientAnimalState.IDLE,
                    homeDurationSec = 65f,
                    animElapsedMs = 320L,
                    routineStep = 1,
                    slotSeed = 2,
                    isEarthResident = true
                )
            )

            // 3. Cyber-Bat terbang tenang di udara zona Bumi (boleh melintas di atas Danau)
            val earthBatBaseY = groundY - 94f
            out.add(
                createNpc(
                    slotIndex = 2,
                    world = world,
                    initialPhase = initialPhase,
                    spriteId = "bat_bot",
                    isFlying = true,
                    canSoar = false,
                    homeX = tileCenterX(center - 2),
                    baseY = earthBatBaseY,
                    minX = tileCenterX(world.lakeStartTileX),
                    maxX = tileCenterX(center + 11),
                    moveSpeedPxPerSec = 40f,
                    bobAmplitudePx = 14f,
                    bobFreqRadPerSec = 2.4f,
                    phaseOffsetRad = 0.7f,
                    homeFacingRight = true,
                    homeBehavior = AmbientAnimalState.WALK,
                    homeDurationSec = 210f,
                    animElapsedMs = 150L,
                    routineStep = 0,
                    slotSeed = 3,
                    isEarthResident = true
                )
            )

            // 4. Cyber-Dragon di Bumi
            out.add(
                createNpc(
                    slotIndex = 3,
                    world = world,
                    initialPhase = initialPhase,
                    spriteId = "dragon_bot",
                    isFlying = false,
                    canSoar = true,
                    homeX = tileCenterX(center + 12),
                    baseY = groundY,
                    minX = tileCenterX(center - 12),
                    maxX = tileCenterX(earthEnd - 3),
                    moveSpeedPxPerSec = 29f,
                    bobAmplitudePx = 0f,
                    bobFreqRadPerSec = 0f,
                    phaseOffsetRad = 1.1f,
                    homeFacingRight = false,
                    homeBehavior = AmbientAnimalState.WALK,
                    homeDurationSec = 300f,
                    animElapsedMs = 480L,
                    routineStep = 0,
                    slotSeed = 4,
                    isEarthResident = true
                )
            )

            // 5. Cyber-Bat #2 berpatroli di langit zona Surga
            val tilePx = RealmLayout.TILE_SIZE.toFloat()
            val heavenBatMin = (bounds.heavenStartTileX + 4) * tilePx
            val heavenBatMax = ((world.tileMap.width - 5) * tilePx).coerceAtLeast(heavenBatMin + 160f)
            val heavenBatBaseY = groundY - 104f
            out.add(
                createNpc(
                    slotIndex = 4,
                    world = world,
                    initialPhase = initialPhase,
                    spriteId = "bat_bot",
                    isFlying = true,
                    canSoar = false,
                    homeX = (heavenBatMin + 180f).coerceIn(heavenBatMin, heavenBatMax),
                    baseY = heavenBatBaseY,
                    minX = heavenBatMin,
                    maxX = heavenBatMax,
                    moveSpeedPxPerSec = 44f,
                    bobAmplitudePx = 16f,
                    bobFreqRadPerSec = 2.7f,
                    phaseOffsetRad = 2.1f,
                    homeFacingRight = false,
                    homeBehavior = AmbientAnimalState.FLY,
                    homeDurationSec = 220f,
                    animElapsedMs = 210L,
                    routineStep = 1,
                    slotSeed = 5
                )
            )

            // 6. Cyber-Dragon #2 di jalan awan zona Surga
            val heavenDragonMin = (bounds.heavenStartTileX + 6) * tilePx
            val heavenDragonMax = ((world.tileMap.width - 6) * tilePx).coerceAtLeast(heavenDragonMin + 200f)
            out.add(
                createNpc(
                    slotIndex = 5,
                    world = world,
                    initialPhase = initialPhase,
                    spriteId = "dragon_bot",
                    isFlying = false,
                    canSoar = true,
                    homeX = (heavenDragonMin + 240f).coerceIn(heavenDragonMin, heavenDragonMax),
                    baseY = groundY,
                    minX = heavenDragonMin,
                    maxX = heavenDragonMax,
                    moveSpeedPxPerSec = 31f,
                    bobAmplitudePx = 0f,
                    bobFreqRadPerSec = 0f,
                    phaseOffsetRad = 1.7f,
                    homeFacingRight = true,
                    homeBehavior = AmbientAnimalState.RUN,
                    homeDurationSec = 75f,
                    animElapsedMs = 640L,
                    routineStep = 2,
                    slotSeed = 6
                )
            )

            // 7. Cyber-Cat #2 di permukaan awan Surga
            val heavenCatMin = tileCenterX(bounds.heavenStartTileX + 3)
            val heavenCatMax = tileCenterX((world.tileMap.width - 5).coerceAtLeast(bounds.heavenStartTileX + 8))
            out.add(
                createNpc(
                    slotIndex = 6,
                    world = world,
                    initialPhase = initialPhase,
                    spriteId = "cat_bot",
                    isFlying = false,
                    canSoar = false,
                    homeX = heavenCatMin + (heavenCatMax - heavenCatMin) * 0.4f,
                    baseY = groundY,
                    minX = heavenCatMin,
                    maxX = heavenCatMax,
                    moveSpeedPxPerSec = 27f,
                    bobAmplitudePx = 0f,
                    bobFreqRadPerSec = 0f,
                    phaseOffsetRad = 2.5f,
                    homeFacingRight = true,
                    homeBehavior = AmbientAnimalState.SLEEP,
                    homeDurationSec = 1_500f,
                    animElapsedMs = 90L,
                    routineStep = 5,
                    slotSeed = 7
                )
            )

            // 8. Wild Wyrm (naga organik asli) di Bumi dekat Yggdrasil
            out.add(
                createNpc(
                    slotIndex = 7,
                    world = world,
                    initialPhase = initialPhase,
                    spriteId = "wild_dragon",
                    isFlying = false,
                    canSoar = true,
                    homeX = tileCenterX(center - 10),
                    baseY = groundY,
                    minX = tileCenterX(earthGroundSafeMinTile),
                    maxX = tileCenterX(center + 10),
                    moveSpeedPxPerSec = 34f,
                    bobAmplitudePx = 0f,
                    bobFreqRadPerSec = 0f,
                    phaseOffsetRad = 0.35f,
                    homeFacingRight = true,
                    homeBehavior = AmbientAnimalState.RUN,
                    homeDurationSec = 85f,
                    animElapsedMs = 120L,
                    routineStep = 2,
                    slotSeed = 8,
                    isEarthResident = true
                )
            )

            // 9. Wild Wyrm #2 menjaga cakrawala Surga
            val heavenWyrmMin = tileCenterX(bounds.heavenStartTileX + 2)
            val heavenWyrmMax = tileCenterX((world.tileMap.width - 4).coerceAtLeast(bounds.heavenStartTileX + 8))
            out.add(
                createNpc(
                    slotIndex = 8,
                    world = world,
                    initialPhase = initialPhase,
                    spriteId = "wild_dragon",
                    isFlying = false,
                    canSoar = true,
                    homeX = heavenWyrmMin + (heavenWyrmMax - heavenWyrmMin) * 0.65f,
                    baseY = groundY,
                    minX = heavenWyrmMin,
                    maxX = heavenWyrmMax,
                    moveSpeedPxPerSec = 36f,
                    bobAmplitudePx = 0f,
                    bobFreqRadPerSec = 0f,
                    phaseOffsetRad = 1.9f,
                    homeFacingRight = false,
                    homeBehavior = AmbientAnimalState.WALK,
                    homeDurationSec = 260f,
                    animElapsedMs = 420L,
                    routineStep = 0,
                    slotSeed = 9
                )
            )
        }
    }
}
