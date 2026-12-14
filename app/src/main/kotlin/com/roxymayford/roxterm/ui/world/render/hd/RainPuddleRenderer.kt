package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.abs

/**
 * Kontrak backend AGSL agnostik API untuk merender permukaan genangan air hujan (API 33+).
 */
private interface RainPuddleShaderBridge {
    val isAvailable: Boolean

    fun drawPuddle(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        timeSec: Float,
        waterLevel: Float,
        pulseScale: Float,
        skyR: Float,
        skyG: Float,
        skyB: Float,
        torchR: Float,
        torchG: Float,
        torchB: Float,
        torchFactor: Float,
        lightningFlash: Float,
        rip0X: Float,
        rip0Y: Float,
        rip0R: Float,
        rip0S: Float,
        rip1X: Float,
        rip1Y: Float,
        rip1R: Float,
        rip1S: Float,
        rip2X: Float,
        rip2Y: Float,
        rip2R: Float,
        rip2S: Float
    ): Boolean
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslRainPuddleBackend : RainPuddleShaderBridge {
    private val shader: RuntimeShader? = try {
        RuntimeShader(HdShaderSources.RAIN_PUDDLE_AGSL)
    } catch (error: RuntimeException) {
        SafeLogger.w(TAG, "Gagal kompilasi RAIN_PUDDLE_AGSL, fallback ke Canvas", error)
        null
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override val isAvailable: Boolean = shader != null

    override fun drawPuddle(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        timeSec: Float,
        waterLevel: Float,
        pulseScale: Float,
        skyR: Float,
        skyG: Float,
        skyB: Float,
        torchR: Float,
        torchG: Float,
        torchB: Float,
        torchFactor: Float,
        lightningFlash: Float,
        rip0X: Float,
        rip0Y: Float,
        rip0R: Float,
        rip0S: Float,
        rip1X: Float,
        rip1Y: Float,
        rip1R: Float,
        rip1S: Float,
        rip2X: Float,
        rip2Y: Float,
        rip2R: Float,
        rip2S: Float
    ): Boolean {
        val runtimeShader = shader ?: return false
        runtimeShader.setFloatUniform("iRect", left, top, right, bottom)
        runtimeShader.setFloatUniform("iTime", timeSec)
        runtimeShader.setFloatUniform("iWaterLevel", waterLevel)
        runtimeShader.setFloatUniform("iPulseScale", pulseScale)
        runtimeShader.setFloatUniform("iSkyReflectCol", skyR, skyG, skyB)
        runtimeShader.setFloatUniform("iTorchReflectCol", torchR, torchG, torchB)
        runtimeShader.setFloatUniform("iTorchFactor", torchFactor)
        runtimeShader.setFloatUniform("iLightningFlash", lightningFlash)
        runtimeShader.setFloatUniform("iRipple0", rip0X, rip0Y, rip0R, rip0S)
        runtimeShader.setFloatUniform("iRipple1", rip1X, rip1Y, rip1R, rip1S)
        runtimeShader.setFloatUniform("iRipple2", rip2X, rip2Y, rip2R, rip2S)

        paint.shader = runtimeShader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(left, top, right, bottom, paint)
        return true
    }

    companion object {
        private const val TAG = "AgslRainPuddle"
    }
}

/**
 * Perender Genangan Air Hujan reflektif dengan gelombang riak fisika (khusus `EXTREME` & `MAX`, nol alokasi).
 */
class RainPuddleRenderer(
    apiLevel: Int = Build.VERSION.SDK_INT
) {
    private val agslBridge: RainPuddleShaderBridge? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            apiLevel >= Build.VERSION_CODES.TIRAMISU
        ) {
            val candidate = AgslRainPuddleBackend()
            if (candidate.isAvailable) candidate else null
        } else {
            null
        }

    private val wetMudRimColor = Color(0xFF0E131D)
    private val rippleHighlightColor = Color(0xFFE4F6FF)
    private val torchReflectColor = Color(0xFFFFA844)

    fun drawPuddles(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        puddles: RainPuddlePhysicsController,
        weather: WorldWeatherController,
        world: RealmWorld
    ) {
        if (!ctx.features.rainPuddles || !puddles.hasVisiblePuddles()) return
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val scale = ctx.worldScale
        val groundWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val groundScreenY = (groundWorldY - ctx.cameraOriginY) * scale
        if (groundScreenY < -32f * scale || groundScreenY > viewportH + 32f * scale) return

        val timeSec = (ctx.elapsedMs % 600_000L) / 1_000f
        val pulseScale = if (ctx.features.allowPulsingEffects) 1f else 0f
        val lightning = if (ctx.features.allowPulsingEffects) weather.earthLightningFlash.coerceIn(0f, 1f) else 0f

        // Warna pantulan langit Bumi sesuai fase waktu (Subuh / Siang / Sore / Malam).
        val skyR: Float
        val skyG: Float
        val skyB: Float
        when {
            ctx.sunsetFactor > 0.14f -> {
                skyR = 0.92f
                skyG = 0.56f
                skyB = 0.36f
            }
            ctx.dawnFactor > 0.14f -> {
                skyR = 0.88f
                skyG = 0.68f
                skyB = 0.72f
            }
            ctx.nightFactor > 0.25f -> {
                skyR = 0.28f
                skyG = 0.44f
                skyB = 0.74f
            }
            else -> {
                skyR = 0.46f
                skyG = 0.74f
                skyB = 0.96f
            }
        }
        val skyColor = Color(skyR, skyG, skyB, 1f)
        val bridge = if (ctx.features.usesAgslBackend) agslBridge else null
        val torches = world.torches

        for (i in 0 until puddles.puddleCount) {
            val level = puddles.puddleWaterLevel[i]
            if (level <= 0.03f) continue

            val centerWorldX = puddles.puddleCenterX[i]
            val effHalfWWorld = puddles.puddleHalfWidth[i] * (0.45f + 0.55f * level)
            val effDepthWorld = puddles.puddleMaxDepthPx[i] * (0.55f + 0.45f * level)

            val cx = (centerWorldX - ctx.cameraOriginX) * scale
            val halfWPx = effHalfWWorld * scale
            val left = cx - halfWPx
            val right = cx + halfWPx
            if (right < -8f || left > viewportW + 8f) continue

            val heightPx = (effDepthWorld * 2.1f * scale).coerceAtLeast(3.5f)
            val top = groundScreenY - heightPx * 0.22f
            val bottom = top + heightPx

            // Cari pengaruh cahaya obor Bumi terdekat untuk pantulan keemasan di permukaan air.
            var torchFactor = 0f
            for (tIdx in torches.indices) {
                val t = torches[tIdx]
                if (t.zone != WorldZone.EARTH) continue
                val distX = abs(t.x - centerWorldX)
                if (distX < 96f) {
                    val f = (1f - distX / 96f)
                    if (f > torchFactor) torchFactor = f
                }
            }

            // Ambil hingga 3 riak terkuat milik genangan ini untuk dikirim ke shader AGSL.
            var r0x = 0f
            var r0y = heightPx * 0.5f
            var r0r = 0f
            var r0s = 0f
            var r1x = 0f
            var r1y = heightPx * 0.5f
            var r1r = 0f
            var r1s = 0f
            var r2x = 0f
            var r2y = heightPx * 0.5f
            var r2r = 0f
            var r2s = 0f

            var picked = 0
            for (rIdx in 0 until RainPuddlePhysicsController.MAX_RIPPLES) {
                if (!puddles.rippleActive[rIdx] || puddles.ripplePuddleIdx[rIdx] != i) continue
                val strength = puddles.rippleCurrentStrength(rIdx)
                if (strength <= 0.02f) continue
                val localX = ((puddles.rippleWorldX[rIdx] - ctx.cameraOriginX) * scale) - left
                val localR = puddles.rippleRadiusWorld(rIdx) * scale
                when (picked) {
                    0 -> {
                        r0x = localX
                        r0r = localR
                        r0s = strength
                    }
                    1 -> {
                        r1x = localX
                        r1r = localR
                        r1s = strength
                    }
                    2 -> {
                        r2x = localX
                        r2r = localR
                        r2s = strength
                    }
                }
                picked++
                if (picked >= 3) break
            }

            val drewAgsl = bridge != null && bridge.drawPuddle(
                drawScope = drawScope,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                timeSec = timeSec,
                waterLevel = level,
                pulseScale = pulseScale,
                skyR = skyR,
                skyG = skyG,
                skyB = skyB,
                torchR = 1.0f,
                torchG = 0.68f,
                torchB = 0.28f,
                torchFactor = torchFactor,
                lightningFlash = lightning,
                rip0X = r0x,
                rip0Y = r0y,
                rip0R = r0r,
                rip0S = r0s,
                rip1X = r1x,
                rip1Y = r1y,
                rip1R = r1r,
                rip1S = r1s,
                rip2X = r2x,
                rip2Y = r2y,
                rip2R = r2r,
                rip2S = r2s
            ) == true

            if (!drewAgsl) {
                drawCanvasFallbackPuddle(
                    drawScope = drawScope,
                    left = left,
                    top = top,
                    width = right - left,
                    height = heightPx,
                    level = level,
                    skyColor = skyColor,
                    torchFactor = torchFactor,
                    lightning = lightning,
                    puddleIdx = i,
                    puddles = puddles,
                    ctx = ctx,
                    scale = scale
                )
            }
        }
    }

    private fun drawCanvasFallbackPuddle(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        level: Float,
        skyColor: Color,
        torchFactor: Float,
        lightning: Float,
        puddleIdx: Int,
        puddles: RainPuddlePhysicsController,
        ctx: HdFrameContext,
        scale: Float
    ) {
        // 1. Tepi tanah basah gelap.
        val pad = maxOf(1.5f, scale * 0.8f)
        drawScope.drawOval(
            color = wetMudRimColor,
            topLeft = Offset(left - pad, top - pad * 0.4f),
            size = Size(width + pad * 2f, height + pad * 0.8f),
            alpha = (0.20f + level * 0.22f).coerceIn(0f, 0.44f)
        )

        // 2. Permukaan air reflektif.
        drawScope.drawOval(
            color = skyColor,
            topLeft = Offset(left, top),
            size = Size(width, height),
            alpha = (0.30f + level * 0.36f + lightning * 0.20f).coerceIn(0f, 0.78f)
        )

        // 3. Kilau obor lokal bila dekat obor Bumi.
        if (torchFactor > 0.08f) {
            drawScope.drawOval(
                color = torchReflectColor,
                topLeft = Offset(left + width * 0.16f, top + height * 0.14f),
                size = Size(width * 0.68f, height * 0.64f),
                alpha = (torchFactor * level * 0.32f).coerceIn(0f, 0.36f),
                blendMode = BlendMode.Plus
            )
        }

        // 4. Gelombang riak konsentris tipis.
        val strokeW = maxOf(1f, scale * 0.45f)
        val cy = top + height * 0.5f
        for (rIdx in 0 until RainPuddlePhysicsController.MAX_RIPPLES) {
            if (!puddles.rippleActive[rIdx] || puddles.ripplePuddleIdx[rIdx] != puddleIdx) continue
            val strength = puddles.rippleCurrentStrength(rIdx)
            if (strength <= 0.03f) continue
            val rx = (puddles.rippleRadiusWorld(rIdx) * scale).coerceAtMost(width * 0.48f)
            val ry = (rx * 0.26f).coerceAtMost(height * 0.45f)
            val rcx = ((puddles.rippleWorldX[rIdx] - ctx.cameraOriginX) * scale)
                .coerceIn(left + rx, left + width - rx)
            drawScope.drawOval(
                color = rippleHighlightColor,
                topLeft = Offset(rcx - rx, cy - ry),
                size = Size(maxOf(2f, rx * 2f), maxOf(1.2f, ry * 2f)),
                alpha = (strength * 0.65f).coerceIn(0f, 0.72f),
                style = Stroke(width = strokeW)
            )
        }
    }
}
