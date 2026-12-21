package com.roxymayford.roxterm.ui.world.physics

import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.ui.world.input.InputState
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.TileMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Konstanta fisika platformer terkalibrasi dari `jump_tuner.py` (`ART_DIRECTION.md`)
 * untuk lompatan `2.8` ubin (`89.6 px`), jatuh `1.8x` lebih tajam, dan batas kecepatan bebas *tunnelling*.
 */
@Immutable
data class PlatformerTuning(
    val fixedDt: Float = 1f / 60f,
    val tileSizePx: Float = 32f,
    val riseGravity: Float = 1462.86f,
    val fallGravity: Float = 2633.14f,
    val jumpVelocity: Float = -512.0f,
    val maxFallSpeed: Float = 480.0f,
    val runSpeed: Float = 152.0f,
    val groundAccel: Float = 1800f,
    val groundDecel: Float = 2000f,
    val airAccel: Float = 1170f,
    val airDecel: Float = 900f,
    val jumpCutMultiplier: Float = 0.50f,
    val apexHangGravityMult: Float = 0.50f,
    val apexThreshold: Float = 200f,
    val coyoteTicks: Int = 6,
    val jumpBufferTicks: Int = 7,
    val cornerCorrectionPx: Float = 8f,
    val bodyWidth: Float = 20f,
    val bodyHeight: Float = 32f,
    val dropThroughTicks: Int = 10,
    val maxAirJumps: Int = 1,
    val doubleJumpVelocity: Float = -480.0f
)

/**
 * Status tubuh fisika pemain pada simulasi fixed-timestep `60 Hz` dengan AABB `20 × 32 px`
 * berpusat horizontal di `posX` dan telapak kaki di `posY` (cocok dengan anchor sprite `48, 88`).
 */
class PlayerBody(
    var posX: Float = RealmLayout.DEFAULT_SPAWN_X,
    var posY: Float = RealmLayout.DEFAULT_SPAWN_Y,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var facingRight: Boolean = true,
    var grounded: Boolean = false,
    var tick: Int = 0,
    var lastGroundTick: Int = NEVER_TICK,
    var lastPressTick: Int = NEVER_TICK,
    var prevJumpHeld: Boolean = false,
    var dropThroughTicksRemaining: Int = 0,
    var landTimerTicks: Int = 0,
    var airJumpsRemaining: Int = 1,
    var justLanded: Boolean = false,
    var justJumped: Boolean = false,
    var justDoubleJumped: Boolean = false,
    var justAirJumped: Boolean = false,
    var justTurnedAround: Boolean = false,
    var turnAroundTicksRemaining: Int = 0,
    var landedSpeed: Float = 0f,
    var animName: String = "idle",
    var inWater: Boolean = false,
    var onIce: Boolean = false,
    var justEnteredWater: Boolean = false,
    var justExitedWater: Boolean = false,
    var wallContactDir: Int = 0,
    var isWallClinging: Boolean = false,
    var isWallClimbing: Boolean = false,
    var justWallJumped: Boolean = false,
    var blockedClimbWallThisTick: Boolean = false
) {
    /** Mengatur ulang posisi dan timer tubuh (misalnya saat respawn atau teleport). */
    fun reset(x: Float, y: Float) {
        posX = x
        posY = y
        vx = 0f
        vy = 0f
        facingRight = true
        grounded = false
        lastGroundTick = NEVER_TICK
        lastPressTick = NEVER_TICK
        prevJumpHeld = false
        dropThroughTicksRemaining = 0
        landTimerTicks = 0
        airJumpsRemaining = 1
        justLanded = false
        justJumped = false
        justDoubleJumped = false
        justAirJumped = false
        justTurnedAround = false
        turnAroundTicksRemaining = 0
        landedSpeed = 0f
        animName = "idle"
        inWater = false
        onIce = false
        justEnteredWater = false
        justExitedWater = false
        wallContactDir = 0
        isWallClinging = false
        isWallClimbing = false
        justWallJumped = false
        blockedClimbWallThisTick = false
    }

    companion object {
        const val NEVER_TICK = -1_000_000
    }
}

/**
 * Mesin fisika platformer 2D murni Kotlin (zero Android dependencies) dengan integrasi *half-step*,
 * *tick-stamped* coyote time & jump buffer, pemotongan tinggi lompatan, *apex hang*, *ceiling corner correction*,
 * dan resolusi AABB terpisah sumbu X/Y terhadap [TileMap].
 */
object PlatformerPhysics {

    const val FIXED_DT = 1f / 60f
    private const val EPS = 0.001f
    private const val ONE_WAY_SNAP_TOLERANCE_PX = 2f
    private const val LAND_ANIM_TICKS = 13

    private const val WATER_RUN_SPEED_MULT = 0.64f
    private const val WATER_GRAVITY_MULT = 0.16f
    private const val WATER_MAX_FALL_SPEED = 88f
    private const val WATER_SWIM_IMPULSE = -255f
    private const val WATER_HOLD_SWIM_SPEED = -155f
    private const val WATER_SURFACE_JUMP_MULT = 0.92f
    private const val ICE_DECEL_MULT = 0.34f
    private const val ICE_ACCEL_MULT = 0.72f
    private const val SNOW_MAX_SPEED_DRAG = 0.14f
    private const val SNOW_DECEL_BOOST = 0.25f

    private const val WALL_PROBE_PX = 1f
    private const val MIN_CLIMB_WALL_TILES = 3
    private const val WALL_CLIMB_SPEED = -132f
    private const val WALL_SLIDE_MAX_SPEED = 56f
    private const val WALL_JUMP_VX = 195f
    private const val WALL_JUMP_VY_MULT = 0.96f
    private const val LEDGE_MANTLE_VY = -275f
    private const val LEDGE_MANTLE_VX = 135f
    private const val LEDGE_MANTLE_NUDGE_PX = 4f
    private const val WALL_HANG_ANIM_VY_THRESHOLD = 10f

    private const val WALL_MODE_NONE = 0
    private const val WALL_MODE_CLIMB = 1
    private const val WALL_MODE_MANTLE = 2
    private const val WALL_MODE_SLIDE = 3
    private const val WALL_MODE_JUMP = 4
    private const val TURN_AROUND_MIN_VX = 28f
    private const val TURN_AROUND_TICKS = 8

    /**
     * Memajukan simulasi [body] sebanyak satu langkah fisika (`dt` bawaan `1/60 s`).
     * Saat [isWaterFrozen] bernilai `true` (musim Salju), permukaan danau [TileType.WATER]
     * membeku menjadi es padat yang licin halus dan aman diinjak; jika pemain sedang berenang
     * saat transisi beku terjadi, pemain otomatis terangkat aman ke atas permukaan es.
     * Saat [canWallClimb] bernilai `true` (wujud Knight), dinding solid interior setinggi penuh
     * dapat dipanjat, dicengkeram (*wall-slide*), dan dilompati (*wall-jump*).
     */
    fun step(
        body: PlayerBody,
        input: InputState,
        tileMap: TileMap,
        tuning: PlatformerTuning = PlatformerTuning(),
        dt: Float = tuning.fixedDt,
        isWaterFrozen: Boolean = false,
        snowDragFactor: Float = 0f,
        canWallClimb: Boolean = false
    ) {
        if (dt <= 0f) return

        body.tick += 1
        body.justLanded = false
        body.justJumped = false
        body.justDoubleJumped = false
        body.justAirJumped = false
        body.justTurnedAround = false
        body.justEnteredWater = false
        body.justExitedWater = false
        body.wallContactDir = 0
        body.isWallClinging = false
        body.isWallClimbing = false
        body.justWallJumped = false
        body.blockedClimbWallThisTick = false
        body.landedSpeed = 0f

        // Pengaman anti-terjebak: bila danau membeku saat pemain berada di dalam air, angkat langsung ke permukaan es.
        if (isWaterFrozen && liftOutOfFrozenLakeIfSubmerged(body, tileMap, tuning)) {
            body.inWater = false
            body.onIce = true
            body.grounded = true
            body.vy = 0f
            body.lastGroundTick = body.tick
            body.airJumpsRemaining = tuning.maxAirJumps
        }

        val wasInWater = body.inWater
        val nowInWater = !isWaterFrozen && isBodyInLiquid(body, tileMap, tuning)
        body.inWater = nowInWater
        body.justEnteredWater = !wasInWater && nowInWater
        body.justExitedWater = wasInWater && !nowInWater
        if (nowInWater) {
            body.airJumpsRemaining = tuning.maxAirJumps
            body.onIce = false
        } else {
            body.onIce = isWaterFrozen && body.grounded && isStandingOnFrozenIce(body, tileMap, tuning)
        }

        if (body.landTimerTicks > 0) {
            body.landTimerTicks -= 1
        }
        if (body.dropThroughTicksRemaining > 0) {
            body.dropThroughTicksRemaining -= 1
        }
        if (body.turnAroundTicksRemaining > 0) {
            body.turnAroundTicksRemaining -= 1
        }

        // Refresh stempel coyote & kuota air jump hanya saat benar-benar menapak dan tidak sedang naik.
        if (body.grounded && body.vy >= 0f) {
            body.lastGroundTick = body.tick
            body.airJumpsRemaining = tuning.maxAirJumps
        } else if (body.airJumpsRemaining > tuning.maxAirJumps) {
            body.airJumpsRemaining = tuning.maxAirJumps
        }

        val jumpPressedThisTick = input.jumpPressed || (!body.prevJumpHeld && input.jumpHeld)
        val jumpReleasedThisTick = body.prevJumpHeld && !input.jumpHeld
        body.prevJumpHeld = input.jumpHeld

        // Turun melewati platform satu arah bila menekan `down` di atas one-way (bukan solid).
        var triggeredDropThrough = false
        if (input.down && body.grounded && isStandingOnlyOnOneWay(body, tileMap, tuning, isWaterFrozen)) {
            body.dropThroughTicksRemaining = tuning.dropThroughTicks
            body.grounded = false
            body.lastGroundTick = PlayerBody.NEVER_TICK
            body.posY += ONE_WAY_SNAP_TOLERANCE_PX + 0.5f
            body.vy = maxOf(body.vy, 32f)
            triggeredDropThrough = true
        }

        if (jumpPressedThisTick && !triggeredDropThrough) {
            body.lastPressTick = body.tick
        }

        var wallMode = WALL_MODE_NONE
        var activeWallDir = 0
        if (!nowInWater && !body.grounded && !triggeredDropThrough) {
            activeWallDir = detectAdjacentWallDir(body, tileMap, input, tuning, isWaterFrozen)
            wallMode = evaluateWallAction(
                body = body,
                input = input,
                tileMap = tileMap,
                tuning = tuning,
                isWaterFrozen = isWaterFrozen,
                canWallClimb = canWallClimb,
                wallDir = activeWallDir,
                jumpPressedThisTick = jumpPressedThisTick,
                allowWallJump = true
            )
        }

        if (nowInWater) {
            // Fisika renang ringan & lompatan keluar permukaan air ke tepi daratan.
            val nearSurface = isNearWaterSurface(body, tileMap)
            if (jumpPressedThisTick) {
                body.vy = if (nearSurface) {
                    tuning.jumpVelocity * WATER_SURFACE_JUMP_MULT
                } else {
                    WATER_SWIM_IMPULSE
                }
                body.grounded = false
                body.lastPressTick = PlayerBody.NEVER_TICK
                body.justJumped = true
                body.landTimerTicks = 0
            } else if (input.jumpHeld && body.vy > WATER_HOLD_SWIM_SPEED) {
                body.vy = moveToward(body.vy, WATER_HOLD_SWIM_SPEED, 720f * dt)
            }
        } else if (wallMode == WALL_MODE_NONE) {
            val withinBuffer = (body.tick - body.lastPressTick) <= tuning.jumpBufferTicks
            val withinCoyote = (body.tick - body.lastGroundTick) <= tuning.coyoteTicks
            if (!triggeredDropThrough && withinBuffer && withinCoyote) {
                body.vy = tuning.jumpVelocity
                body.grounded = false
                body.lastPressTick = PlayerBody.NEVER_TICK
                body.lastGroundTick = PlayerBody.NEVER_TICK
                body.justJumped = true
                body.landTimerTicks = 0
                if (!input.jumpHeld) {
                    body.vy *= tuning.jumpCutMultiplier
                }
            } else if (
                !triggeredDropThrough &&
                jumpPressedThisTick &&
                !body.grounded &&
                !withinCoyote &&
                body.airJumpsRemaining > 0
            ) {
                // Double jump di udara melalui kepakan sayap tanpa memengaruhi lompatan coyote pertama.
                body.airJumpsRemaining -= 1
                body.vy = tuning.doubleJumpVelocity
                body.grounded = false
                body.lastPressTick = PlayerBody.NEVER_TICK
                body.lastGroundTick = PlayerBody.NEVER_TICK
                body.justDoubleJumped = true
                body.justAirJumped = true
                body.landTimerTicks = 0
                if (!input.jumpHeld) {
                    body.vy *= tuning.jumpCutMultiplier
                }
            }

            if (jumpReleasedThisTick && body.vy < 0f) {
                body.vy *= tuning.jumpCutMultiplier
            }
        }

        // Akselerasi horizontal (kontrol udara 0.65x akselerasi tanah, air 0.64x kecepatan, es meluncur halus,
        // dan salju tebal lembut memberi hambatan halus maksimal 14% tanpa merusak jangkauan lompatan).
        if (wallMode != WALL_MODE_JUMP && wallMode != WALL_MODE_MANTLE) {
            val clampedSnowDrag = if (body.grounded && !nowInWater && !body.onIce) {
                snowDragFactor.coerceIn(0f, 1f)
            } else {
                0f
            }
            val effectiveRunSpeed = when {
                nowInWater -> tuning.runSpeed * WATER_RUN_SPEED_MULT
                clampedSnowDrag > 0.01f -> tuning.runSpeed * (1f - clampedSnowDrag * SNOW_MAX_SPEED_DRAG)
                else -> tuning.runSpeed
            }
            val targetVx = when {
                input.left && !input.right -> -effectiveRunSpeed
                input.right && !input.left -> effectiveRunSpeed
                else -> 0f
            }
            val prevFacingRight = body.facingRight
            if (targetVx > 0f) {
                body.facingRight = true
            } else if (targetVx < 0f) {
                body.facingRight = false
            }
            if (body.grounded &&
                !nowInWater &&
                prevFacingRight != body.facingRight &&
                abs(body.vx) >= TURN_AROUND_MIN_VX &&
                ((targetVx > 0f && body.vx < 0f) || (targetVx < 0f && body.vx > 0f))
            ) {
                body.turnAroundTicksRemaining = TURN_AROUND_TICKS
            }
            val accel = if (targetVx != 0f) {
                when {
                    nowInWater -> tuning.airAccel * 0.85f
                    body.onIce -> tuning.groundAccel * ICE_ACCEL_MULT
                    body.grounded -> tuning.groundAccel
                    else -> tuning.airAccel
                }
            } else {
                when {
                    nowInWater -> tuning.airDecel * 0.75f
                    body.onIce -> tuning.groundDecel * ICE_DECEL_MULT
                    body.grounded -> tuning.groundDecel * (1f + clampedSnowDrag * SNOW_DECEL_BOOST)
                    else -> tuning.airDecel
                }
            }
            body.vx = moveToward(body.vx, targetVx, accel * dt)
        }

        // Resolusi horizontal terlebih dahulu agar tabrakan dinding pada tick ini langsung terdeteksi untuk wall-climb.
        moveHorizontalAndResolve(body, tileMap, dt, tuning, isWaterFrozen)
        if (!nowInWater && !body.grounded && !triggeredDropThrough && wallMode == WALL_MODE_NONE) {
            activeWallDir = detectAdjacentWallDir(body, tileMap, input, tuning, isWaterFrozen)
            wallMode = evaluateWallAction(
                body = body,
                input = input,
                tileMap = tileMap,
                tuning = tuning,
                isWaterFrozen = isWaterFrozen,
                canWallClimb = canWallClimb,
                wallDir = activeWallDir,
                jumpPressedThisTick = false,
                allowWallJump = false
            )
        }

        // Gravitasi asimetris + apex hang saat mendekati puncak lompatan (dilewati saat panjat lurus ke atas).
        val effectiveMaxFall = when {
            nowInWater -> WATER_MAX_FALL_SPEED
            wallMode == WALL_MODE_SLIDE -> WALL_SLIDE_MAX_SPEED
            else -> tuning.maxFallSpeed
        }
        var gravity = when {
            wallMode == WALL_MODE_CLIMB -> 0f
            nowInWater -> tuning.fallGravity * WATER_GRAVITY_MULT
            body.vy > 0f -> tuning.fallGravity
            else -> tuning.riseGravity
        }
        if (wallMode == WALL_MODE_NONE &&
            !nowInWater &&
            !body.grounded &&
            input.jumpHeld &&
            abs(body.vy) < tuning.apexThreshold
        ) {
            gravity *= tuning.apexHangGravityMult
        }

        // Integrator half-step (paruh pertama sebelum perpindahan posisi vertikal).
        body.vy = minOf(body.vy + 0.5f * gravity * dt, effectiveMaxFall)

        val stoppedVertically = moveVerticalAndResolve(body, tileMap, dt, tuning, isWaterFrozen)

        // Paruh kedua gravitasi hanya jika tidak terhenti oleh lantai atau langit-langit.
        if (!stoppedVertically) {
            body.vy = minOf(body.vy + 0.5f * gravity * dt, effectiveMaxFall)
        }

        // Setelah gerak vertikal mengangkat Knight melewati bibir dinding, dorong masuk 4 px bila bebas kolisi
        // dan pulihkan momentum horizontal mantle agar mendarat mantap di atas dek pulau langit.
        if (wallMode == WALL_MODE_MANTLE && activeWallDir != 0) {
            val halfW = tuning.bodyWidth * 0.5f
            val maxWorldX = maxOf(halfW, tileMap.worldWidthPx - halfW)
            val nudgedX = (body.posX + activeWallDir * LEDGE_MANTLE_NUDGE_PX).coerceIn(halfW, maxWorldX)
            if (!overlapsAnySolidBox(tileMap, nudgedX, body.posY, tuning, isWaterFrozen)) {
                body.posX = nudgedX
                body.vx = activeWallDir * LEDGE_MANTLE_VX
            }
        }

        // Perbarui status es sesudah posisi selesai terselesaikan.
        body.onIce = isWaterFrozen && body.grounded && isStandingOnFrozenIce(body, tileMap, tuning)

        // Konsumsi jump buffer tepat pada tick pendaratan agar lompatan instan tanpa jeda 1 frame.
        if (!nowInWater &&
            body.justLanded &&
            !triggeredDropThrough &&
            (body.tick - body.lastPressTick) <= tuning.jumpBufferTicks
        ) {
            body.vy = tuning.jumpVelocity
            body.grounded = false
            body.lastPressTick = PlayerBody.NEVER_TICK
            body.lastGroundTick = PlayerBody.NEVER_TICK
            body.justJumped = true
            body.landTimerTicks = 0
            if (!input.jumpHeld) {
                body.vy *= tuning.jumpCutMultiplier
            }
        }

        if (!body.grounded || nowInWater || body.justJumped || body.isWallClimbing || body.isWallClinging) {
            body.turnAroundTicksRemaining = 0
            body.justTurnedAround = false
        } else if (body.turnAroundTicksRemaining > 0) {
            body.justTurnedAround = true
        }

        body.animName = resolveLocomotionAnimation(body)
    }

    private fun resolveLocomotionAnimation(body: PlayerBody): String = when {
        body.isWallClimbing -> "wall_climb"
        body.isWallClinging -> if (body.vy > WALL_HANG_ANIM_VY_THRESHOLD) "wall_slide" else "wall_hang"
        !body.grounded -> if (body.vy < 0f) "jump_up" else "fall"
        body.landTimerTicks > 0 && abs(body.vx) < 20f -> "land"
        abs(body.vx) >= 12f -> "walk"
        else -> "idle"
    }

    private fun evaluateWallAction(
        body: PlayerBody,
        input: InputState,
        tileMap: TileMap,
        tuning: PlatformerTuning,
        isWaterFrozen: Boolean,
        canWallClimb: Boolean,
        wallDir: Int,
        jumpPressedThisTick: Boolean,
        allowWallJump: Boolean
    ): Int {
        if (wallDir == 0) return WALL_MODE_NONE
        val pushingWall = (wallDir == -1 && input.left) || (wallDir == 1 && input.right)
        val wallCol = adjacentWallCol(body, tileMap, tuning, wallDir)
        val tileSize = tileMap.tileSize.toFloat()
        val headRow = floor((body.posY - tuning.bodyHeight + EPS) / tileSize).toInt()
        val footRow = floor((body.posY - EPS) / tileSize).toInt()

        if (pushingWall) {
            if (!canWallClimb) {
                if (hasClimbableWallHeight(tileMap, wallCol, headRow, footRow, isWaterFrozen)) {
                    body.blockedClimbWallThisTick = true
                }
                return WALL_MODE_NONE
            }

            body.wallContactDir = wallDir
            body.facingRight = wallDir > 0
            body.isWallClinging = true
            body.airJumpsRemaining = tuning.maxAirJumps

            if (input.jumpHeld) {
                body.lastPressTick = PlayerBody.NEVER_TICK
                body.isWallClimbing = true
                val headClear = !tileMap.isSolid(wallCol, headRow, isWaterFrozen)
                val lowerTouching = tileMap.isSolid(wallCol, footRow, isWaterFrozen)
                return if (headClear && lowerTouching) {
                    body.vy = LEDGE_MANTLE_VY
                    body.vx = wallDir * LEDGE_MANTLE_VX
                    WALL_MODE_MANTLE
                } else {
                    body.vy = WALL_CLIMB_SPEED
                    WALL_MODE_CLIMB
                }
            }

            body.vy = minOf(body.vy, WALL_SLIDE_MAX_SPEED)
            return WALL_MODE_SLIDE
        }

        if (canWallClimb && allowWallJump && jumpPressedThisTick) {
            body.vy = tuning.jumpVelocity * WALL_JUMP_VY_MULT
            body.vx = -wallDir * WALL_JUMP_VX
            body.facingRight = wallDir < 0
            body.justWallJumped = true
            body.isWallClinging = false
            body.lastPressTick = PlayerBody.NEVER_TICK
            body.lastGroundTick = PlayerBody.NEVER_TICK
            body.landTimerTicks = 0
            return WALL_MODE_JUMP
        }

        return WALL_MODE_NONE
    }

    private fun detectAdjacentWallDir(
        body: PlayerBody,
        tileMap: TileMap,
        input: InputState,
        tuning: PlatformerTuning,
        isWaterFrozen: Boolean
    ): Int {
        val tileSize = tileMap.tileSize.toFloat()
        val halfW = tuning.bodyWidth * 0.5f
        val rowStart = floor((body.posY - tuning.bodyHeight + EPS) / tileSize).toInt()
        val rowEnd = floor((body.posY - EPS) / tileSize).toInt()
        val maxInteriorCol = tileMap.width - 2
        if (maxInteriorCol < 1) return 0

        val leftCol = floor((body.posX - halfW - WALL_PROBE_PX) / tileSize).toInt()
        val rightCol = floor((body.posX + halfW + WALL_PROBE_PX) / tileSize).toInt()
        val leftTouches = leftCol in 1..maxInteriorCol &&
            hasSolidVerticalSpan(tileMap, leftCol, rowStart, rowEnd, isWaterFrozen)
        val rightTouches = rightCol in 1..maxInteriorCol &&
            hasSolidVerticalSpan(tileMap, rightCol, rowStart, rowEnd, isWaterFrozen)

        return when {
            leftTouches && rightTouches -> when {
                input.left && !input.right -> -1
                input.right && !input.left -> 1
                else -> if (body.facingRight) 1 else -1
            }
            leftTouches -> -1
            rightTouches -> 1
            else -> 0
        }
    }

    private fun adjacentWallCol(
        body: PlayerBody,
        tileMap: TileMap,
        tuning: PlatformerTuning,
        wallDir: Int
    ): Int {
        val tileSize = tileMap.tileSize.toFloat()
        val halfW = tuning.bodyWidth * 0.5f
        val probeX = if (wallDir < 0) body.posX - halfW - WALL_PROBE_PX else body.posX + halfW + WALL_PROBE_PX
        return floor(probeX / tileSize).toInt()
    }

    private fun hasClimbableWallHeight(
        tileMap: TileMap,
        wallCol: Int,
        startRow: Int,
        endRow: Int,
        isWaterFrozen: Boolean
    ): Boolean {
        var anchorRow = -1
        for (row in startRow..endRow) {
            if (tileMap.isSolid(wallCol, row, isWaterFrozen)) {
                anchorRow = row
                break
            }
        }
        if (anchorRow < 0) return false
        var count = 1
        var row = anchorRow - 1
        while (row >= 0 && tileMap.isSolid(wallCol, row, isWaterFrozen)) {
            count += 1
            if (count >= MIN_CLIMB_WALL_TILES) return true
            row -= 1
        }
        row = anchorRow + 1
        while (row < tileMap.height && tileMap.isSolid(wallCol, row, isWaterFrozen)) {
            count += 1
            if (count >= MIN_CLIMB_WALL_TILES) return true
            row += 1
        }
        return count >= MIN_CLIMB_WALL_TILES
    }

    private fun moveHorizontalAndResolve(
        body: PlayerBody,
        tileMap: TileMap,
        dt: Float,
        tuning: PlatformerTuning,
        isWaterFrozen: Boolean
    ) {
        val totalDx = body.vx * dt
        if (abs(totalDx) <= EPS) return

        val tileSize = tileMap.tileSize.toFloat()
        val halfW = tuning.bodyWidth * 0.5f
        val maxSubStep = tileSize * 0.4f
        val subSteps = maxOf(1, ceil(abs(totalDx) / maxSubStep).toInt())
        val stepDx = totalDx / subSteps

        val rowStart = floor((body.posY - tuning.bodyHeight + EPS) / tileSize).toInt()
        val rowEnd = floor((body.posY - EPS) / tileSize).toInt()
        val minWorldX = halfW
        val maxWorldX = maxOf(halfW, tileMap.worldWidthPx - halfW)

        for (stepIdx in 0 until subSteps) {
            val candidateX = body.posX + stepDx
            if (candidateX <= minWorldX) {
                body.posX = minWorldX
                body.vx = 0f
                return
            }
            if (candidateX >= maxWorldX) {
                body.posX = maxWorldX
                body.vx = 0f
                return
            }

            if (stepDx > 0f) {
                val col = floor((candidateX + halfW - EPS) / tileSize).toInt()
                if (hasSolidVerticalSpan(tileMap, col, rowStart, rowEnd, isWaterFrozen)) {
                    body.posX = col * tileSize - halfW
                    body.vx = 0f
                    return
                }
            } else {
                val col = floor((candidateX - halfW + EPS) / tileSize).toInt()
                if (hasSolidVerticalSpan(tileMap, col, rowStart, rowEnd, isWaterFrozen)) {
                    body.posX = (col + 1) * tileSize + halfW
                    body.vx = 0f
                    return
                }
            }
            body.posX = candidateX
        }
    }

    private fun moveVerticalAndResolve(
        body: PlayerBody,
        tileMap: TileMap,
        dt: Float,
        tuning: PlatformerTuning,
        isWaterFrozen: Boolean
    ): Boolean {
        val totalDy = body.vy * dt
        val tileSize = tileMap.tileSize.toFloat()
        val halfW = tuning.bodyWidth * 0.5f
        val wasGrounded = body.grounded

        if (totalDy >= 0f) {
            val maxSubStep = tileSize * 0.4f
            val subSteps = maxOf(1, ceil(totalDy / maxSubStep).toInt())
            val stepDy = totalDy / subSteps
            val colStart = floor((body.posX - halfW + EPS) / tileSize).toInt()
            val colEnd = floor((body.posX + halfW - EPS) / tileSize).toInt()

            for (stepIdx in 0 until subSteps) {
                val prevBottom = body.posY
                val nextBottom = prevBottom + stepDy
                if (nextBottom >= tileMap.worldHeightPx) {
                    val impact = body.vy
                    body.posY = tileMap.worldHeightPx
                    body.vy = 0f
                    body.grounded = true
                    body.airJumpsRemaining = tuning.maxAirJumps
                    if (!wasGrounded) {
                        body.justLanded = true
                        body.landedSpeed = impact
                        body.landTimerTicks = LAND_ANIM_TICKS
                    }
                    return true
                }

                val startRow = floor(prevBottom / tileSize).toInt()
                val endRow = floor((nextBottom - EPS) / tileSize).toInt()
                for (row in startRow..endRow) {
                    if (hasSolidHorizontalSpan(tileMap, colStart, colEnd, row, isWaterFrozen)) {
                        val tileTop = row * tileSize
                        val impact = body.vy
                        body.posY = tileTop
                        body.vy = 0f
                        body.grounded = true
                        body.airJumpsRemaining = tuning.maxAirJumps
                        if (!wasGrounded) {
                            body.justLanded = true
                            body.landedSpeed = impact
                            body.landTimerTicks = LAND_ANIM_TICKS
                        }
                        return true
                    }

                    if (body.dropThroughTicksRemaining <= 0 &&
                        hasOneWayHorizontalSpan(tileMap, colStart, colEnd, row)
                    ) {
                        val tileTop = row * tileSize
                        if (prevBottom <= tileTop + ONE_WAY_SNAP_TOLERANCE_PX && body.vy >= 0f) {
                            val impact = body.vy
                            body.posY = tileTop
                            body.vy = 0f
                            body.grounded = true
                            body.airJumpsRemaining = tuning.maxAirJumps
                            if (!wasGrounded) {
                                body.justLanded = true
                                body.landedSpeed = impact
                                body.landTimerTicks = LAND_ANIM_TICKS
                            }
                            return true
                        }
                    }
                }
                body.posY = nextBottom
            }
            body.grounded = false
            return false
        } else {
            body.grounded = false
            val maxSubStep = tileSize * 0.4f
            val subSteps = maxOf(1, ceil(abs(totalDy) / maxSubStep).toInt())
            val stepDy = totalDy / subSteps

            for (stepIdx in 0 until subSteps) {
                val prevTop = body.posY - tuning.bodyHeight
                val nextTop = prevTop + stepDy
                if (nextTop <= 0f) {
                    body.posY = tuning.bodyHeight
                    body.vy = 0f
                    return true
                }

                val colStart = floor((body.posX - halfW + EPS) / tileSize).toInt()
                val colEnd = floor((body.posX + halfW - EPS) / tileSize).toInt()
                val topRow = floor((nextTop + EPS) / tileSize).toInt()

                if (hasSolidHorizontalSpan(tileMap, colStart, colEnd, topRow, isWaterFrozen)) {
                    val nudged = tryCeilingCornerCorrection(
                        body = body,
                        tileMap = tileMap,
                        nextTop = nextTop,
                        topRow = topRow,
                        tuning = tuning,
                        isWaterFrozen = isWaterFrozen
                    )
                    if (nudged) {
                        body.posY = nextTop + tuning.bodyHeight
                    } else {
                        body.posY = (topRow + 1) * tileSize + tuning.bodyHeight
                        body.vy = 0f
                        return true
                    }
                } else {
                    body.posY = nextTop + tuning.bodyHeight
                }
            }
            return false
        }
    }

    private fun tryCeilingCornerCorrection(
        body: PlayerBody,
        tileMap: TileMap,
        nextTop: Float,
        topRow: Int,
        tuning: PlatformerTuning,
        isWaterFrozen: Boolean
    ): Boolean {
        val maxOffset = tuning.cornerCorrectionPx.toInt()
        if (maxOffset <= 0) return false

        val tileSize = tileMap.tileSize.toFloat()
        val halfW = tuning.bodyWidth * 0.5f
        val minX = halfW
        val maxX = maxOf(halfW, tileMap.worldWidthPx - halfW)
        val nextBottom = nextTop + tuning.bodyHeight

        for (offset in 1..maxOffset) {
            for (side in -1..1 step 2) {
                val candX = (body.posX + side * offset).coerceIn(minX, maxX)
                val colStart = floor((candX - halfW + EPS) / tileSize).toInt()
                val colEnd = floor((candX + halfW - EPS) / tileSize).toInt()
                if (!hasSolidHorizontalSpan(tileMap, colStart, colEnd, topRow, isWaterFrozen) &&
                    !overlapsAnySolidBox(tileMap, candX, nextBottom, tuning, isWaterFrozen)
                ) {
                    body.posX = candX
                    return true
                }
            }
        }
        return false
    }

    private fun overlapsAnySolidBox(
        tileMap: TileMap,
        centerX: Float,
        bottomY: Float,
        tuning: PlatformerTuning,
        isWaterFrozen: Boolean
    ): Boolean {
        val tileSize = tileMap.tileSize.toFloat()
        val halfW = tuning.bodyWidth * 0.5f
        val colStart = floor((centerX - halfW + EPS) / tileSize).toInt()
        val colEnd = floor((centerX + halfW - EPS) / tileSize).toInt()
        val rowStart = floor((bottomY - tuning.bodyHeight + EPS) / tileSize).toInt()
        val rowEnd = floor((bottomY - EPS) / tileSize).toInt()
        for (row in rowStart..rowEnd) {
            if (hasSolidHorizontalSpan(tileMap, colStart, colEnd, row, isWaterFrozen)) {
                return true
            }
        }
        return false
    }

    private fun isStandingOnlyOnOneWay(
        body: PlayerBody,
        tileMap: TileMap,
        tuning: PlatformerTuning,
        isWaterFrozen: Boolean
    ): Boolean {
        val tileSize = tileMap.tileSize.toFloat()
        val halfW = tuning.bodyWidth * 0.5f
        val colStart = floor((body.posX - halfW + EPS) / tileSize).toInt()
        val colEnd = floor((body.posX + halfW - EPS) / tileSize).toInt()
        val rowBelow = floor((body.posY + 1f) / tileSize).toInt()
        var foundOneWay = false
        for (col in colStart..colEnd) {
            if (tileMap.isSolid(col, rowBelow, isWaterFrozen)) return false
            if (tileMap.isOneWay(col, rowBelow)) foundOneWay = true
        }
        return foundOneWay
    }

    private fun isBodyInLiquid(
        body: PlayerBody,
        tileMap: TileMap,
        tuning: PlatformerTuning
    ): Boolean {
        val tileSize = tileMap.tileSize.toFloat()
        val sampleCol = floor(body.posX / tileSize).toInt()
        val footRow = floor((body.posY - 4f) / tileSize).toInt()
        val midRow = floor((body.posY - tuning.bodyHeight * 0.45f) / tileSize).toInt()
        return tileMap.isLiquid(sampleCol, footRow) || tileMap.isLiquid(sampleCol, midRow)
    }

    private fun isNearWaterSurface(body: PlayerBody, tileMap: TileMap): Boolean {
        val tileSize = tileMap.tileSize.toFloat()
        val sampleCol = floor(body.posX / tileSize).toInt()
        val headRow = floor((body.posY - 26f) / tileSize).toInt()
        val chestRow = floor((body.posY - 18f) / tileSize).toInt()
        return !tileMap.isLiquid(sampleCol, headRow) || !tileMap.isLiquid(sampleCol, chestRow)
    }

    private fun isStandingOnFrozenIce(
        body: PlayerBody,
        tileMap: TileMap,
        tuning: PlatformerTuning
    ): Boolean {
        val tileSize = tileMap.tileSize.toFloat()
        val halfW = tuning.bodyWidth * 0.5f
        val colStart = floor((body.posX - halfW + EPS) / tileSize).toInt()
        val colEnd = floor((body.posX + halfW - EPS) / tileSize).toInt()
        val rowBelow = floor((body.posY + 1f) / tileSize).toInt()
        for (col in colStart..colEnd) {
            if (tileMap.isFrozenWaterSurface(col, rowBelow, isWaterFrozen = true)) {
                return true
            }
        }
        return false
    }

    private fun liftOutOfFrozenLakeIfSubmerged(
        body: PlayerBody,
        tileMap: TileMap,
        tuning: PlatformerTuning
    ): Boolean {
        val tileSize = tileMap.tileSize.toFloat()
        val halfW = tuning.bodyWidth * 0.5f
        val colStart = floor((body.posX - halfW + EPS) / tileSize).toInt()
        val colEnd = floor((body.posX + halfW - EPS) / tileSize).toInt()
        val rowStart = floor((body.posY - tuning.bodyHeight + EPS) / tileSize).toInt()
        val rowEnd = floor((body.posY - EPS) / tileSize).toInt()
        var foundLiquid = false
        for (row in rowStart..rowEnd) {
            for (col in colStart..colEnd) {
                if (tileMap.isLiquid(col, row)) {
                    foundLiquid = true
                    break
                }
            }
            if (foundLiquid) break
        }
        if (!foundLiquid) return false

        // Cari baris permukaan air tertinggi pada rentang kolom pemain agar tubuh terangkat rapi ke atas es.
        var surfaceRow = tileMap.height
        for (col in colStart..colEnd) {
            for (r in 0 until tileMap.height) {
                if (tileMap.isLiquid(col, r)) {
                    if (r < surfaceRow) {
                        surfaceRow = r
                    }
                    break
                }
            }
        }
        if (surfaceRow >= tileMap.height) {
            surfaceRow = RealmLayout.GROUND_SURFACE_ROW
        }
        body.posY = surfaceRow * tileSize
        return true
    }

    private fun hasSolidVerticalSpan(
        tileMap: TileMap,
        col: Int,
        rowStart: Int,
        rowEnd: Int,
        isWaterFrozen: Boolean
    ): Boolean {
        for (row in rowStart..rowEnd) {
            if (tileMap.isSolid(col, row, isWaterFrozen)) return true
        }
        return false
    }

    private fun hasSolidHorizontalSpan(
        tileMap: TileMap,
        colStart: Int,
        colEnd: Int,
        row: Int,
        isWaterFrozen: Boolean
    ): Boolean {
        for (col in colStart..colEnd) {
            if (tileMap.isSolid(col, row, isWaterFrozen)) return true
        }
        return false
    }

    private fun hasOneWayHorizontalSpan(tileMap: TileMap, colStart: Int, colEnd: Int, row: Int): Boolean {
        for (col in colStart..colEnd) {
            if (tileMap.isOneWay(col, row)) return true
        }
        return false
    }

    private fun moveToward(current: Float, target: Float, maxDelta: Float): Float {
        val diff = target - current
        return if (abs(diff) <= maxDelta) target else current + if (diff > 0f) maxDelta else -maxDelta
    }
}
