package com.roxymayford.roxterm.ui.world.render.hd

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import com.roxymayford.roxterm.ui.world.RollingSnowballState
import com.roxymayford.roxterm.ui.world.SnowmanEntity
import com.roxymayford.roxterm.ui.world.SnowmanPhysicsController
import com.roxymayford.roxterm.ui.world.SnowmanVariant
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Perender pixel-art **Snowman kolaboratif & Bola Salju Gelinding** (nol alokasi pada 60 fps):
 * - Bola salju gelinding membesar secara fisik mengikuti langkah NPC pembangun.
 * - Snowman dirender bertahap (`base` -> `torso + kancing + lengan ranting` -> `kepala + wortel + topi/syal`)
 *   dengan transformasi pegas goyang (`tiltAngleRad`, `squashAmount`), pelelehan halus, dan shading arah cahaya!
 */
object SnowmanRenderer {

    private val snowOutline = Color(0xFF47648A)
    private val snowBase = Color(0xFFEBF6FF)
    private val snowHighlight = Color(0xFFFFFFFF)
    private val snowShade = Color(0xFFB5D4F0)
    private val coalBlack = Color(0xFF1A1E2E)
    private val carrotOrange = Color(0xFFFF7A22)
    private val twigBrown = Color(0xFF6B4226)
    private val scarfCrimson = Color(0xFFD93044)
    private val scarfGold = Color(0xFFFFC94A)
    private val topHatDark = Color(0xFF212438)
    private val bucketSteel = Color(0xFF6E7D96)
    private val bucketHighlight = Color(0xFFA9B8D0)
    private val meltPuddleColor = Color(0xFF8CC4F0)

    fun drawSnowmenAndSnowballs(
        drawScope: DrawScope,
        controller: SnowmanPhysicsController,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        sunAngleRad: Float,
        elapsedMs: Long,
        windPhaseSec: Float,
        windStrength: Float
    ) {
        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        if (viewportW <= 1f || viewportH <= 1f) return

        val lightFromLeft = cos(sunAngleRad.toDouble()).toFloat() < 0f

        // 1. Bola salju yang sedang digulung oleh para NPC roaming.
        val balls = controller.rollingSnowballs
        for (i in balls.indices) {
            val ball = balls[i]
            if (!ball.active) continue
            drawRollingSnowball(
                drawScope = drawScope,
                ball = ball,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale,
                viewportW = viewportW,
                lightFromLeft = lightFromLeft
            )
        }

        // 2. Seluruh Snowman (sedang dibangun, selesai, atau meleleh).
        val snowmen = controller.snowmen
        for (i in snowmen.indices) {
            val sm = snowmen[i]
            if (!sm.active || sm.buildProgress <= 0.02f) continue
            drawSingleSnowman(
                drawScope = drawScope,
                sm = sm,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale,
                viewportW = viewportW,
                lightFromLeft = lightFromLeft,
                elapsedMs = elapsedMs,
                windPhaseSec = windPhaseSec,
                windStrength = windStrength
            )
        }
    }

    private fun drawRollingSnowball(
        drawScope: DrawScope,
        ball: RollingSnowballState,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        viewportW: Float,
        lightFromLeft: Boolean
    ) {
        val sx = (ball.worldX - cameraOriginX) * worldScale
        if (sx < -48f || sx > viewportW + 48f) return
        val rPx = (ball.radiusPx * worldScale).coerceAtLeast(2f)
        val cy = (ball.worldY - cameraOriginY) * worldScale - rPx + worldScale
        val px = maxOf(1f, worldScale.roundToInt().toFloat())

        drawScope.drawOval(
            color = snowOutline,
            topLeft = Offset(sx - rPx - px * 0.5f, cy - rPx - px * 0.5f),
            size = Size((rPx * 2f) + px, (rPx * 2f) + px)
        )
        drawScope.drawOval(
            color = snowBase,
            topLeft = Offset(sx - rPx, cy - rPx),
            size = Size(rPx * 2f, rPx * 2f)
        )
        val shadeShift = if (lightFromLeft) rPx * 0.28f else -rPx * 0.28f
        drawScope.drawOval(
            color = snowShade,
            topLeft = Offset(sx - rPx * 0.65f + shadeShift, cy - rPx * 0.45f),
            size = Size(rPx * 1.3f, rPx * 1.2f),
            alpha = 0.58f
        )
        // Titik piksel berputar agar gerakan menggelinding terlihat nyata.
        val dotX = sx + cos(ball.rollAngleRad.toDouble()).toFloat() * rPx * 0.48f
        val dotY = cy + sin(ball.rollAngleRad.toDouble()).toFloat() * rPx * 0.48f
        drawScope.drawRect(
            color = snowHighlight,
            topLeft = Offset(dotX - px * 0.5f, dotY - px * 0.5f),
            size = Size(px * 1.4f, px * 1.4f)
        )
    }

    private fun drawSingleSnowman(
        drawScope: DrawScope,
        sm: SnowmanEntity,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        viewportW: Float,
        lightFromLeft: Boolean,
        elapsedMs: Long,
        windPhaseSec: Float,
        windStrength: Float
    ) {
        val anchorX = (sm.x - cameraOriginX) * worldScale
        if (anchorX < -96f || anchorX > viewportW + 96f) return
        val anchorY = (sm.groundY - cameraOriginY) * worldScale
        val px = maxOf(1f, worldScale.roundToInt().toFloat())

        val meltInv = (1f - sm.meltProgress).coerceIn(0f, 1f)
        if (meltInv <= 0.02f) return

        // Genangan lelehan tipis di dasar saat Snowman mulai mencair pasca musim dingin.
        if (sm.meltProgress > 0.05f) {
            val puddleW = (18f + sm.meltProgress * 22f) * worldScale
            val puddleH = (4.5f * worldScale).coerceAtLeast(2f)
            drawScope.drawOval(
                color = meltPuddleColor,
                topLeft = Offset(anchorX - puddleW * 0.5f, anchorY - puddleH * 0.35f),
                size = Size(puddleW, puddleH),
                alpha = (sm.meltProgress * 0.48f * meltInv).coerceIn(0f, 0.48f)
            )
        }

        val scaleY = ((1f + sm.squashAmount) * (0.35f + 0.65f * meltInv)).coerceIn(0.25f, 1.35f)
        val scaleX = ((1f - sm.squashAmount * 0.55f) * (0.72f + 0.28f * meltInv)).coerceIn(0.55f, 1.30f)
        val tiltDeg = (sm.tiltAngleRad * 57.2958f)

        val baseProg = (sm.buildProgress / 0.36f).coerceIn(0f, 1f)
        val torsoProg = ((sm.buildProgress - 0.34f) / 0.38f).coerceIn(0f, 1f)
        val headProg = ((sm.buildProgress - 0.70f) / 0.30f).coerceIn(0f, 1f)
        val faceSign = if (sm.facingRight) 1f else -1f

        drawScope.withTransform({
            rotate(degrees = tiltDeg, pivot = Offset(anchorX, anchorY))
            scale(scaleX = scaleX, scaleY = scaleY, pivot = Offset(anchorX, anchorY))
        }) {
            // 1. Bola bawah (Base).
            val baseR = (10.5f * baseProg) * worldScale
            val baseCy = anchorY - baseR * 0.85f
            drawSnowSphere(drawScope, anchorX, baseCy, baseR, baseR * 0.90f, px, lightFromLeft)

            // 2. Bola tengah (Torso) + kancing arang + lengan ranting kayu.
            if (torsoProg > 0.04f) {
                val torsoR = (7.8f * torsoProg) * worldScale
                val torsoCy = baseCy - baseR * 0.78f - torsoR * 0.68f

                // Lengan ranting kayu kiri & kanan (muncul setelah torso >= 65%).
                if (torsoProg > 0.65f) {
                    val armAlpha = ((torsoProg - 0.65f) / 0.35f).coerceIn(0f, 1f)
                    val armStroke = maxOf(1.4f, px * 1.1f)
                    val swayArm = sin((windPhaseSec * 2.2f + sm.x * 0.02f).toDouble()).toFloat() * windStrength * worldScale
                    drawScope.drawLine(
                        color = twigBrown,
                        start = Offset(anchorX - torsoR * 0.82f, torsoCy - torsoR * 0.1f),
                        end = Offset(anchorX - torsoR * 2.05f, torsoCy - torsoR * 0.85f + swayArm),
                        strokeWidth = armStroke,
                        alpha = armAlpha
                    )
                    drawScope.drawLine(
                        color = twigBrown,
                        start = Offset(anchorX + torsoR * 0.82f, torsoCy - torsoR * 0.1f),
                        end = Offset(anchorX + torsoR * 2.05f, torsoCy - torsoR * 0.72f - swayArm),
                        strokeWidth = armStroke,
                        alpha = armAlpha
                    )
                }

                drawSnowSphere(drawScope, anchorX, torsoCy, torsoR, torsoR * 0.92f, px, lightFromLeft)

                if (torsoProg > 0.50f) {
                    val btnSz = maxOf(1.6f, px * 1.35f)
                    val bx = anchorX + faceSign * worldScale * 1.2f - btnSz * 0.5f
                    drawScope.drawRect(coalBlack, Offset(bx, torsoCy - torsoR * 0.25f), Size(btnSz, btnSz))
                    drawScope.drawRect(coalBlack, Offset(bx, torsoCy + torsoR * 0.22f), Size(btnSz, btnSz))
                }

                // 3. Bola kepala (Head) + mata arang + hidung wortel + syal/topi variasi.
                if (headProg > 0.04f) {
                    val headR = (5.8f * headProg) * worldScale
                    val headCy = torsoCy - torsoR * 0.80f - headR * 0.72f
                    val neckY = torsoCy - torsoR * 0.82f

                    // Syal hangat melingkar di leher (ujung berkibar tertiup angin!).
                    val scarfW = headR * 2.05f
                    val scarfH = maxOf(2f, 2.6f * worldScale)
                    drawScope.drawRect(
                        color = scarfCrimson,
                        topLeft = Offset(anchorX - scarfW * 0.5f, neckY - scarfH * 0.45f),
                        size = Size(scarfW, scarfH)
                    )
                    val tailWave = sin((windPhaseSec * 3.6f + elapsedMs * 0.002f).toDouble()).toFloat() *
                        (1.6f + windStrength * 2.8f) * worldScale
                    val tailX = anchorX - faceSign * headR * 0.65f
                    drawScope.drawRect(
                        color = scarfCrimson,
                        topLeft = Offset(tailX - px, neckY + scarfH * 0.35f),
                        size = Size(maxOf(2f, 2.4f * worldScale), (5.5f * worldScale) + tailWave * 0.25f)
                    )
                    if (sm.variant == SnowmanVariant.SCARF_CARROT) {
                        drawScope.drawRect(
                            color = scarfGold,
                            topLeft = Offset(anchorX - scarfW * 0.22f, neckY - scarfH * 0.45f),
                            size = Size(scarfW * 0.22f, scarfH)
                        )
                    }

                    drawSnowSphere(drawScope, anchorX, headCy, headR, headR * 0.94f, px, lightFromLeft)

                    if (headProg > 0.55f) {
                        val eyeSz = maxOf(1.5f, px * 1.25f)
                        val eyeY = headCy - headR * 0.28f
                        drawScope.drawRect(
                            color = coalBlack,
                            topLeft = Offset(anchorX + faceSign * headR * 0.10f - eyeSz * 0.5f, eyeY),
                            size = Size(eyeSz, eyeSz)
                        )
                        drawScope.drawRect(
                            color = coalBlack,
                            topLeft = Offset(anchorX + faceSign * headR * 0.52f - eyeSz * 0.5f, eyeY),
                            size = Size(eyeSz, eyeSz)
                        )

                        // Hidung wortel oranye menonjol ke arah pandang!
                        val noseLen = (4.6f * headProg) * worldScale
                        val noseH = maxOf(1.6f, 1.8f * worldScale)
                        val noseX = if (faceSign > 0f) anchorX + headR * 0.32f else anchorX - headR * 0.32f - noseLen
                        drawScope.drawRect(
                            color = carrotOrange,
                            topLeft = Offset(noseX, headCy - noseH * 0.25f),
                            size = Size(noseLen, noseH)
                        )
                    }

                    // Aksesori kepala (muncul di tahap akhir >= 0.78).
                    if (headProg > 0.78f) {
                        val hatTopY = headCy - headR * 0.82f
                        when (sm.variant) {
                            SnowmanVariant.TOP_HAT -> {
                                val brimW = headR * 2.35f
                                val brimH = maxOf(1.6f, 1.8f * worldScale)
                                val crownW = headR * 1.55f
                                val crownH = headR * 1.25f
                                drawScope.drawRect(
                                    color = topHatDark,
                                    topLeft = Offset(anchorX - brimW * 0.5f, hatTopY - brimH * 0.5f),
                                    size = Size(brimW, brimH)
                                )
                                drawScope.drawRect(
                                    color = topHatDark,
                                    topLeft = Offset(anchorX - crownW * 0.5f, hatTopY - crownH),
                                    size = Size(crownW, crownH)
                                )
                                drawScope.drawRect(
                                    color = scarfCrimson,
                                    topLeft = Offset(anchorX - crownW * 0.5f, hatTopY - brimH * 1.4f),
                                    size = Size(crownW, brimH * 0.9f)
                                )
                            }
                            SnowmanVariant.BUCKET_HAT -> {
                                val bw = headR * 1.65f
                                val bh = headR * 1.10f
                                drawScope.drawRect(
                                    color = bucketSteel,
                                    topLeft = Offset(anchorX - bw * 0.5f, hatTopY - bh),
                                    size = Size(bw, bh)
                                )
                                drawScope.drawRect(
                                    color = bucketHighlight,
                                    topLeft = Offset(anchorX - bw * 0.35f, hatTopY - bh + px),
                                    size = Size(bw * 0.26f, bh - px * 2f)
                                )
                            }
                            SnowmanVariant.SCARF_CARROT -> {
                                // Kupluk wol merah-emas hangat dengan pom-pom putih.
                                val capW = headR * 1.85f
                                val capH = headR * 0.95f
                                drawScope.drawOval(
                                    color = scarfCrimson,
                                    topLeft = Offset(anchorX - capW * 0.5f, hatTopY - capH * 0.75f),
                                    size = Size(capW, capH)
                                )
                                drawScope.drawRect(
                                    color = scarfGold,
                                    topLeft = Offset(anchorX - capW * 0.5f, hatTopY - px * 1.4f),
                                    size = Size(capW, maxOf(1.6f, 1.8f * worldScale))
                                )
                                val pomR = maxOf(1.8f, 2.2f * worldScale)
                                drawScope.drawOval(
                                    color = snowHighlight,
                                    topLeft = Offset(anchorX - pomR, hatTopY - capH - pomR * 0.4f),
                                    size = Size(pomR * 2f, pomR * 2f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun drawSnowSphere(
        drawScope: DrawScope,
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        px: Float,
        lightFromLeft: Boolean
    ) {
        if (rx <= 1f || ry <= 1f) return
        drawScope.drawOval(
            color = snowOutline,
            topLeft = Offset(cx - rx - px * 0.6f, cy - ry - px * 0.6f),
            size = Size(rx * 2f + px * 1.2f, ry * 2f + px * 1.2f)
        )
        drawScope.drawOval(
            color = snowBase,
            topLeft = Offset(cx - rx, cy - ry),
            size = Size(rx * 2f, ry * 2f)
        )
        // Bayangan sisi berlawanan arah cahaya (selaras fisika shadow!).
        val shadeOffsetX = if (lightFromLeft) rx * 0.24f else -rx * 0.24f
        drawScope.drawOval(
            color = snowShade,
            topLeft = Offset(cx - rx * 0.68f + shadeOffsetX, cy - ry * 0.42f),
            size = Size(rx * 1.32f, ry * 1.22f),
            alpha = 0.60f
        )
        val hiliteOffsetX = if (lightFromLeft) -rx * 0.36f else rx * 0.14f
        drawScope.drawOval(
            color = snowHighlight,
            topLeft = Offset(cx + hiliteOffsetX, cy - ry * 0.68f),
            size = Size(rx * 0.44f, ry * 0.36f),
            alpha = 0.88f
        )
    }
}
