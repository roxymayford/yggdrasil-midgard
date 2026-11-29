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
    var landedSpeed: Float = 0f,
    var animName: String = "idle"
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
        landedSpeed = 0f
        animName = "idle"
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

    /**
     * Memajukan simulasi [body] sebanyak satu langkah fisika (`dt` bawaan `1/60 s`).
     */
    fun step(
        body: PlayerBody,
        input: InputState,
        tileMap: TileMap,
        tuning: PlatformerTuning = PlatformerTuning(),
        dt: Float = tuning.fixedDt
    ) {
        if (dt <= 0f) return

        body.tick += 1
        body.justLanded = false
        body.justJumped = false
        body.justDoubleJumped = false
        body.landedSpeed = 0f

        if (body.landTimerTicks > 0) {
            body.landTimerTicks -= 1
        }
        if (body.dropThroughTicksRemaining > 0) {
            body.dropThroughTicksRemaining -= 1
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
        if (input.down && body.grounded && isStandingOnlyOnOneWay(body, tileMap, tuning)) {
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
            body.landTimerTicks = 0
            if (!input.jumpHeld) {
                body.vy *= tuning.jumpCutMultiplier
            }
        }

        if (jumpReleasedThisTick && body.vy < 0f) {
            body.vy *= tuning.jumpCutMultiplier
        }

        // Akselerasi horizontal (kontrol udara 0.65x akselerasi tanah).
        val targetVx = when {
            input.left && !input.right -> -tuning.runSpeed
            input.right && !input.left -> tuning.runSpeed
            else -> 0f
        }
        if (targetVx > 0f) {
            body.facingRight = true
        } else if (targetVx < 0f) {
            body.facingRight = false
        }
        val accel = if (targetVx != 0f) {
            if (body.grounded) tuning.groundAccel else tuning.airAccel
        } else {
            if (body.grounded) tuning.groundDecel else tuning.airDecel
        }
        body.vx = moveToward(body.vx, targetVx, accel * dt)

        // Gravitasi asimetris + apex hang saat mendekati puncak lompatan.
        var gravity = if (body.vy > 0f) tuning.fallGravity else tuning.riseGravity
        if (!body.grounded && input.jumpHeld && abs(body.vy) < tuning.apexThreshold) {
            gravity *= tuning.apexHangGravityMult
        }

        // Integrator half-step (paruh pertama sebelum perpindahan posisi).
        body.vy = minOf(body.vy + 0.5f * gravity * dt, tuning.maxFallSpeed)

        // Resolusi tumbukan terpisah: sumbu X dahulu, kemudian sumbu Y.
        moveHorizontalAndResolve(body, tileMap, dt, tuning)
        val stoppedVertically = moveVerticalAndResolve(body, tileMap, dt, tuning)

        // Paruh kedua gravitasi hanya jika tidak terhenti oleh lantai atau langit-langit.
        if (!stoppedVertically) {
            body.vy = minOf(body.vy + 0.5f * gravity * dt, tuning.maxFallSpeed)
        }

        // Konsumsi jump buffer tepat pada tick pendaratan agar lompatan instan tanpa jeda 1 frame.
        if (body.justLanded && !triggeredDropThrough && (body.tick - body.lastPressTick) <= tuning.jumpBufferTicks) {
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

        body.animName = resolveLocomotionAnimation(body)
    }

    private fun resolveLocomotionAnimation(body: PlayerBody): String = when {
        !body.grounded -> if (body.vy < 0f) "jump_up" else "fall"
        body.landTimerTicks > 0 && abs(body.vx) < 20f -> "land"
        abs(body.vx) >= 12f -> "walk"
        else -> "idle"
    }

    private fun moveHorizontalAndResolve(
        body: PlayerBody,
        tileMap: TileMap,
        dt: Float,
        tuning: PlatformerTuning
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
                if (hasSolidVerticalSpan(tileMap, col, rowStart, rowEnd)) {
                    body.posX = col * tileSize - halfW
                    body.vx = 0f
                    return
                }
            } else {
                val col = floor((candidateX - halfW + EPS) / tileSize).toInt()
                if (hasSolidVerticalSpan(tileMap, col, rowStart, rowEnd)) {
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
        tuning: PlatformerTuning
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
                    if (hasSolidHorizontalSpan(tileMap, colStart, colEnd, row)) {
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

                if (hasSolidHorizontalSpan(tileMap, colStart, colEnd, topRow)) {
                    val nudged = tryCeilingCornerCorrection(
                        body = body,
                        tileMap = tileMap,
                        nextTop = nextTop,
                        topRow = topRow,
                        tuning = tuning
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
        tuning: PlatformerTuning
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
                if (!hasSolidHorizontalSpan(tileMap, colStart, colEnd, topRow) &&
                    !overlapsAnySolidBox(tileMap, candX, nextBottom, tuning)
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
        tuning: PlatformerTuning
    ): Boolean {
        val tileSize = tileMap.tileSize.toFloat()
        val halfW = tuning.bodyWidth * 0.5f
        val colStart = floor((centerX - halfW + EPS) / tileSize).toInt()
        val colEnd = floor((centerX + halfW - EPS) / tileSize).toInt()
        val rowStart = floor((bottomY - tuning.bodyHeight + EPS) / tileSize).toInt()
        val rowEnd = floor((bottomY - EPS) / tileSize).toInt()
        for (row in rowStart..rowEnd) {
            if (hasSolidHorizontalSpan(tileMap, colStart, colEnd, row)) {
                return true
            }
        }
        return false
    }

    private fun isStandingOnlyOnOneWay(
        body: PlayerBody,
        tileMap: TileMap,
        tuning: PlatformerTuning
    ): Boolean {
        val tileSize = tileMap.tileSize.toFloat()
        val halfW = tuning.bodyWidth * 0.5f
        val colStart = floor((body.posX - halfW + EPS) / tileSize).toInt()
        val colEnd = floor((body.posX + halfW - EPS) / tileSize).toInt()
        val rowBelow = floor((body.posY + 1f) / tileSize).toInt()
        var foundOneWay = false
        for (col in colStart..colEnd) {
            if (tileMap.isSolid(col, rowBelow)) return false
            if (tileMap.isOneWay(col, rowBelow)) foundOneWay = true
        }
        return foundOneWay
    }

    private fun hasSolidVerticalSpan(tileMap: TileMap, col: Int, rowStart: Int, rowEnd: Int): Boolean {
        for (row in rowStart..rowEnd) {
            if (tileMap.isSolid(col, row)) return true
        }
        return false
    }

    private fun hasSolidHorizontalSpan(tileMap: TileMap, colStart: Int, colEnd: Int, row: Int): Boolean {
        for (col in colStart..colEnd) {
            if (tileMap.isSolid(col, row)) return true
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
