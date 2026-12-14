package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.ui.world.AmbientAnimalNpc
import com.roxymayford.roxterm.ui.world.WorldPlayerPose
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import com.roxymayford.roxterm.ui.world.render.WorldSpriteBundle
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Kontrak backend AGSL agnostik API untuk merender permukaan genangan air hujan HD (API 33+).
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
        soilWetness: Float,
        seed: Float,
        pixelSize: Float,
        windPhase: Float,
        windStrength: Float,
        pulseScale: Float,
        skyR: Float,
        skyG: Float,
        skyB: Float,
        horizonR: Float,
        horizonG: Float,
        horizonB: Float,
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
        rip2S: Float,
        rip3X: Float,
        rip3Y: Float,
        rip3R: Float,
        rip3S: Float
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
    private val paint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
    }

    override val isAvailable: Boolean = shader != null

    override fun drawPuddle(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        timeSec: Float,
        waterLevel: Float,
        soilWetness: Float,
        seed: Float,
        pixelSize: Float,
        windPhase: Float,
        windStrength: Float,
        pulseScale: Float,
        skyR: Float,
        skyG: Float,
        skyB: Float,
        horizonR: Float,
        horizonG: Float,
        horizonB: Float,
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
        rip2S: Float,
        rip3X: Float,
        rip3Y: Float,
        rip3R: Float,
        rip3S: Float
    ): Boolean {
        val runtimeShader = shader ?: return false
        runtimeShader.setFloatUniform("iRect", left, top, right, bottom)
        runtimeShader.setFloatUniform("iTime", timeSec)
        runtimeShader.setFloatUniform("iWaterLevel", waterLevel)
        runtimeShader.setFloatUniform("iSoilWetness", soilWetness)
        runtimeShader.setFloatUniform("iSeed", seed)
        runtimeShader.setFloatUniform("iPixelSize", pixelSize)
        runtimeShader.setFloatUniform("iWindPhase", windPhase)
        runtimeShader.setFloatUniform("iWindStrength", windStrength)
        runtimeShader.setFloatUniform("iPulseScale", pulseScale)
        runtimeShader.setFloatUniform("iSkyReflectCol", skyR, skyG, skyB)
        runtimeShader.setFloatUniform("iSkyHorizonCol", horizonR, horizonG, horizonB)
        runtimeShader.setFloatUniform("iTorchReflectCol", torchR, torchG, torchB)
        runtimeShader.setFloatUniform("iTorchFactor", torchFactor)
        runtimeShader.setFloatUniform("iLightningFlash", lightningFlash)
        runtimeShader.setFloatUniform("iRipple0", rip0X, rip0Y, rip0R, rip0S)
        runtimeShader.setFloatUniform("iRipple1", rip1X, rip1Y, rip1R, rip1S)
        runtimeShader.setFloatUniform("iRipple2", rip2X, rip2Y, rip2R, rip2S)
        runtimeShader.setFloatUniform("iRipple3", rip3X, rip3Y, rip3R, rip3S)

        paint.shader = runtimeShader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(left, top, right, bottom, paint)
        return true
    }

    companion object {
        private const val TAG = "AgslRainPuddle"
    }
}

/**
 * Perender **Genangan Air Hujan HD** (khusus `EXTREME` & `MAX`, nol alokasi pada 60 fps):
 * - Cincin tanah lembap & cekungan air organik multi-lobus terkuantisasi piksel.
 * - 4 paket gelombang riak interferensi + kilau kapiler angin + pantulan obor & kilat.
 * - Pantulan planar terklip & bergelombang untuk Devil (dan NPC roaming pada `MAX`) di dalam genangan.
 * - Mahkota cipratan mikro tetes hujan + jejak sepatu basah yang mengering perlahan di tanah!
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

    private val wetSoilColor = Color(0xFF0C101A)
    private val recessedLipColor = Color(0xFF080D16)
    private val rippleHighlightColor = Color(0xFFE6FAFF)
    private val crownSplashColor = Color(0xFFF2FCFF)
    private val torchReflectColor = Color(0xFFFFA844)
    private val wetFootprintColor = Color(0xFF0A111D)

    fun drawPuddles(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        puddles: RainPuddlePhysicsController,
        weather: WorldWeatherController,
        world: RealmWorld,
        spriteBundle: WorldSpriteBundle?,
        playerPose: WorldPlayerPose,
        isHoldingDefaultSwords: Boolean,
        animalNpcs: List<AmbientAnimalNpc>,
        elapsedMs: Long
    ) {
        if (!ctx.features.rainPuddles || !puddles.hasVisiblePuddles()) return
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val scale = ctx.worldScale
        val px = maxOf(1f, scale.roundToInt().toFloat())
        val groundWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val groundScreenY = (groundWorldY - ctx.cameraOriginY) * scale
        if (groundScreenY < -40f * scale || groundScreenY > viewportH + 40f * scale) return

        val timeSec = (ctx.elapsedMs % 600_000L) / 1_000f
        val pulseScale = if (ctx.features.allowPulsingEffects) 1f else 0f
        val lightning = if (ctx.features.allowPulsingEffects) weather.earthLightningFlash.coerceIn(0f, 1f) else 0f

        // 1. Jejak sepatu basah yang ditinggalkan Devil saat baru keluar dari genangan air.
        drawWetFootprints(
            drawScope = drawScope,
            puddles = puddles,
            ctx = ctx,
            groundScreenY = groundScreenY,
            scale = scale,
            px = px
        )

        // Warna pantulan langit (atas) & cakrawala (bawah) sesuai waktu hari Bumi.
        val skyR: Float
        val skyG: Float
        val skyB: Float
        val horR: Float
        val horG: Float
        val horB: Float
        when {
            ctx.sunsetFactor > 0.14f -> {
                skyR = 0.56f
                skyG = 0.36f
                skyB = 0.52f
                horR = 0.98f
                horG = 0.62f
                horB = 0.36f
            }
            ctx.dawnFactor > 0.14f -> {
                skyR = 0.54f
                skyG = 0.48f
                skyB = 0.68f
                horR = 0.96f
                horG = 0.74f
                horB = 0.76f
            }
            ctx.nightFactor > 0.25f -> {
                skyR = 0.14f
                skyG = 0.24f
                skyB = 0.48f
                horR = 0.32f
                horG = 0.48f
                horB = 0.80f
            }
            else -> {
                skyR = 0.32f
                skyG = 0.58f
                skyB = 0.86f
                horR = 0.68f
                horG = 0.86f
                horB = 0.98f
            }
        }
        val skyColor = Color(skyR, skyG, skyB, 1f)
        val horizonColor = Color(horR, horG, horB, 1f)
        val bridge = if (ctx.features.usesAgslBackend) agslBridge else null
        val torches = world.torches
        val isMaxTier = ctx.features.effectiveLevel == HdShaderLevel.MAX

        for (i in 0 until puddles.puddleCount) {
            val waterLevel = puddles.puddleWaterLevel[i]
            val soilWet = puddles.puddleSoilWetness[i]
            if (waterLevel <= 0.02f && soilWet <= 0.03f) continue

            val centerWorldX = puddles.puddleCenterX[i]
            val basinHalfW = puddles.puddleHalfWidth[i]
            val basinDepthWorld = puddles.puddleMaxDepthPx[i]

            val cx = (centerWorldX - ctx.cameraOriginX) * scale
            val halfWPx = basinHalfW * scale
            val left = cx - halfWPx
            val right = cx + halfWPx
            if (right < -8f || left > viewportW + 8f) continue

            // Posisikan rata/terbenam di permukaan rumput Bumi (perspektif 2.5D pipih elegan).
            val heightPx = (basinDepthWorld * 2.15f * scale).coerceIn(4f * scale, 10.5f * scale)
            val top = groundScreenY - 0.8f * scale
            val bottom = top + heightPx

            var torchFactor = 0f
            for (tIdx in torches.indices) {
                val t = torches[tIdx]
                if (t.zone != WorldZone.EARTH) continue
                val distX = abs(t.x - centerWorldX)
                if (distX < 108f) {
                    val f = 1f - distX / 108f
                    if (f > torchFactor) torchFactor = f
                }
            }

            // Ambil hingga 4 riak terkuat milik genangan ini untuk dikirim ke shader AGSL.
            var r0x = 0f
            val r0y = heightPx * 0.5f
            var r0r = 0f
            var r0s = 0f
            var r1x = 0f
            val r1y = heightPx * 0.5f
            var r1r = 0f
            var r1s = 0f
            var r2x = 0f
            val r2y = heightPx * 0.5f
            var r2r = 0f
            var r2s = 0f
            var r3x = 0f
            val r3y = heightPx * 0.5f
            var r3r = 0f
            var r3s = 0f

            var maxRipStrength = 0f
            var picked = 0
            for (rIdx in 0 until RainPuddlePhysicsController.MAX_RIPPLES) {
                if (!puddles.rippleActive[rIdx] || puddles.ripplePuddleIdx[rIdx] != i) continue
                val strength = puddles.rippleCurrentStrength(rIdx)
                if (strength <= 0.02f) continue
                if (strength > maxRipStrength) maxRipStrength = strength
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
                    3 -> {
                        r3x = localX
                        r3r = localR
                        r3s = strength
                    }
                }
                picked++
                if (picked >= 4) break
            }

            val drewAgsl = bridge != null && bridge.drawPuddle(
                drawScope = drawScope,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                timeSec = timeSec,
                waterLevel = waterLevel,
                soilWetness = soilWet,
                seed = puddles.puddleSeed[i],
                pixelSize = px,
                windPhase = weather.windPhaseSec,
                windStrength = weather.windStrength,
                pulseScale = pulseScale,
                skyR = skyR,
                skyG = skyG,
                skyB = skyB,
                horizonR = horR,
                horizonG = horG,
                horizonB = horB,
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
                rip2S = r2s,
                rip3X = r3x,
                rip3Y = r3y,
                rip3R = r3r,
                rip3S = r3s
            )

            if (!drewAgsl) {
                drawCanvasFallbackPuddle(
                    drawScope = drawScope,
                    left = left,
                    top = top,
                    width = right - left,
                    height = heightPx,
                    waterLevel = waterLevel,
                    soilWetness = soilWet,
                    seed = puddles.puddleSeed[i],
                    skyColor = skyColor,
                    horizonColor = horizonColor,
                    torchFactor = torchFactor,
                    lightning = lightning,
                    puddleIdx = i,
                    puddles = puddles,
                    ctx = ctx,
                    scale = scale,
                    px = px
                )
            }

            // 2. Pantulan planar terklip & bergelombang untuk Devil (+ NPC roaming di MAX) di atas cermin genangan!
            if (waterLevel >= 0.22f && spriteBundle != null) {
                val effHalfWWorld = puddles.effectiveWaterHalfWidth(i)
                val poolLeftPx = ((centerWorldX - effHalfWWorld) - ctx.cameraOriginX) * scale
                val poolRightPx = ((centerWorldX + effHalfWWorld) - ctx.cameraOriginX) * scale
                val reflTop = top + px * 0.5f
                val reflBottom = (bottom - px * 0.5f).coerceAtLeast(reflTop + 1f)
                val waveShiftPx = if (ctx.features.allowPulsingEffects) {
                    sin((timeSec * 6.5f + puddles.puddleSeed[i]).toDouble()).toFloat() *
                        (0.65f + maxRipStrength * 2.1f) * scale
                } else {
                    0f
                }

                drawScope.clipRect(
                    left = poolLeftPx.coerceIn(0f, viewportW),
                    top = reflTop.coerceIn(0f, viewportH),
                    right = poolRightPx.coerceIn(0f, viewportW),
                    bottom = reflBottom.coerceIn(0f, viewportH)
                ) {
                    val devilKey = if (isHoldingDefaultSwords) "devil" else "devil_unarmed"
                    val devilAtlas = spriteBundle.characters[devilKey] ?: spriteBundle.characters["devil"]
                    if (devilAtlas != null &&
                        abs(playerPose.x - centerWorldX) <= effHalfWWorld + 22f &&
                        abs(playerPose.y - groundWorldY) <= 72f
                    ) {
                        val feetGap = (groundWorldY - playerPose.y).coerceAtLeast(0f)
                        val gapFade = (1f - feetGap / 72f).coerceIn(0.15f, 1f)
                        drawPuddleSpriteReflection(
                            drawScope = drawScope,
                            loaded = devilAtlas,
                            worldX = playerPose.x,
                            surfaceWorldY = groundWorldY + 1f,
                            feetGapWorldY = feetGap,
                            ctx = ctx,
                            facingRight = playerPose.facingRight,
                            animName = playerPose.animName,
                            animElapsedMs = playerPose.animElapsedMs,
                            alpha = (waterLevel * 0.28f * gapFade).coerceIn(0.06f, 0.30f),
                            verticalSquash = 0.26f,
                            waveOffsetPx = waveShiftPx
                        )
                    }

                    if (isMaxTier) {
                        for (nIdx in animalNpcs.indices) {
                            val npc = animalNpcs[nIdx]
                            if (!npc.isEarthResident || npc.isAirborne) continue
                            if (abs(npc.x - centerWorldX) > effHalfWWorld + 18f) continue
                            if (abs(npc.y - groundWorldY) > 36f) continue
                            val npcAtlas = spriteBundle.ambientAnimalAtlas(npc.spriteId) ?: continue
                            drawPuddleSpriteReflection(
                                drawScope = drawScope,
                                loaded = npcAtlas,
                                worldX = npc.x,
                                surfaceWorldY = groundWorldY + 1f,
                                feetGapWorldY = (groundWorldY - npc.y).coerceAtLeast(0f),
                                ctx = ctx,
                                facingRight = npc.facingRight,
                                animName = npc.animName,
                                animElapsedMs = npc.animElapsedMs,
                                alpha = (waterLevel * 0.22f).coerceIn(0.05f, 0.24f),
                                verticalSquash = 0.24f,
                                waveOffsetPx = waveShiftPx
                            )
                        }
                    }
                }
            }
        }

        // 3. Mahkota cipratan mikro (raindrop crowns) tepat di permukaan genangan.
        drawMicroCrowns(
            drawScope = drawScope,
            puddles = puddles,
            ctx = ctx,
            groundScreenY = groundScreenY,
            scale = scale,
            px = px
        )
    }

    private fun drawWetFootprints(
        drawScope: DrawScope,
        puddles: RainPuddlePhysicsController,
        ctx: HdFrameContext,
        groundScreenY: Float,
        scale: Float,
        px: Float
    ) {
        val viewportW = ctx.viewportW
        val printW = (5.5f * scale).coerceAtLeast(px * 2f)
        val printH = (2.0f * scale).coerceAtLeast(px)
        for (i in 0 until RainPuddlePhysicsController.MAX_WET_PRINTS) {
            if (!puddles.wetPrintActive[i]) continue
            val sx = (puddles.wetPrintWorldX[i] - ctx.cameraOriginX) * scale
            if (sx < -16f || sx > viewportW + 16f) continue
            val life = (puddles.wetPrintAgeSec[i] / puddles.wetPrintMaxAgeSec[i]).coerceIn(0f, 1f)
            val alpha = ((1f - life) * puddles.wetPrintStrength[i] * 0.42f).coerceIn(0f, 0.42f)
            if (alpha <= 0.02f) continue
            drawScope.drawOval(
                color = wetFootprintColor,
                topLeft = Offset(sx - printW * 0.5f, groundScreenY + px * 0.4f),
                size = Size(printW, printH),
                alpha = alpha
            )
        }
    }

    private fun drawMicroCrowns(
        drawScope: DrawScope,
        puddles: RainPuddlePhysicsController,
        ctx: HdFrameContext,
        groundScreenY: Float,
        scale: Float,
        px: Float
    ) {
        val viewportW = ctx.viewportW
        val dot = maxOf(1.2f, px * 0.85f)
        for (i in 0 until RainPuddlePhysicsController.MAX_CROWNS) {
            if (!puddles.crownActive[i]) continue
            val sx = (puddles.crownWorldX[i] - ctx.cameraOriginX) * scale
            if (sx < -24f || sx > viewportW + 24f) continue
            val prog = (puddles.crownAgeSec[i] / puddles.crownMaxAgeSec[i]).coerceIn(0f, 1f)
            val arc = sin(prog * PI).toFloat().coerceIn(0f, 1f)
            val alpha = ((1f - prog) * 0.78f).coerceIn(0f, 0.80f)
            val cs = puddles.crownScale[i]
            val spread = (1.6f + prog * 5.2f * cs) * scale
            val lift = arc * (3.6f * cs) * scale
            val baseY = groundScreenY + px * 0.6f
            // 3 titik mahkota air melengkung naik (kiri, tengah, kanan).
            drawScope.drawRect(crownSplashColor, Offset(sx - spread, baseY - lift), Size(dot, dot), alpha = alpha)
            drawScope.drawRect(crownSplashColor, Offset(sx + spread, baseY - lift), Size(dot, dot), alpha = alpha)
            if (prog < 0.65f) {
                drawScope.drawRect(
                    color = rippleHighlightColor,
                    topLeft = Offset(sx - dot * 0.5f, baseY - lift * 1.18f),
                    size = Size(dot, dot),
                    alpha = alpha * 0.85f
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
        waterLevel: Float,
        soilWetness: Float,
        seed: Float,
        skyColor: Color,
        horizonColor: Color,
        torchFactor: Float,
        lightning: Float,
        puddleIdx: Int,
        puddles: RainPuddlePhysicsController,
        ctx: HdFrameContext,
        scale: Float,
        px: Float
    ) {
        // 1. Cincin tanah basah organik (2 lobus menyatu agar tidak kaku).
        val soilExpand = 0.72f + 0.28f * sqrt(soilWetness.coerceIn(0f, 1f).toDouble()).toFloat()
        val soilW = width * soilExpand
        val soilLeft = left + (width - soilW) * 0.5f
        val soilAlpha = (0.14f + soilWetness * 0.26f).coerceIn(0f, 0.42f)
        drawScope.drawOval(
            color = wetSoilColor,
            topLeft = Offset(soilLeft, top - px * 0.4f),
            size = Size(soilW, height + px * 0.8f),
            alpha = soilAlpha
        )
        val sideShift = if ((seed.toInt() and 1) == 0) width * 0.22f else -width * 0.22f
        drawScope.drawOval(
            color = wetSoilColor,
            topLeft = Offset(left + width * 0.25f + sideShift * 0.6f, top + height * 0.14f),
            size = Size(width * 0.52f * soilExpand, height * 0.76f),
            alpha = soilAlpha * 0.85f
        )

        if (waterLevel <= 0.06f) return

        // 2. Cekungan cermin air membesar cekung (r ~ sqrt(waterLevel)).
        val poolFill = ((waterLevel - 0.06f) / 0.94f).coerceIn(0f, 1f)
        val poolScale = 0.30f + 0.62f * sqrt(poolFill.toDouble()).toFloat()
        val poolW = width * poolScale
        val poolH = height * (0.68f + 0.24f * poolScale)
        val poolLeft = left + (width - poolW) * 0.5f
        val poolTop = top + (height - poolH) * 0.5f

        // Bayangan bibir cekungan atas (efek terbenam ke tanah).
        drawScope.drawOval(
            color = recessedLipColor,
            topLeft = Offset(poolLeft, poolTop - px * 0.45f),
            size = Size(poolW, poolH * 0.65f),
            alpha = (0.28f + poolFill * 0.24f).coerceIn(0f, 0.52f)
        )

        // Permukaan air + gradien cakrawala lembut.
        drawScope.drawOval(
            color = skyColor,
            topLeft = Offset(poolLeft, poolTop),
            size = Size(poolW, poolH),
            alpha = (0.34f + poolFill * 0.40f + lightning * 0.20f).coerceIn(0f, 0.82f)
        )
        drawScope.drawOval(
            color = horizonColor,
            topLeft = Offset(poolLeft + poolW * 0.10f, poolTop + poolH * 0.26f),
            size = Size(poolW * 0.80f, poolH * 0.54f),
            alpha = (0.22f + poolFill * 0.26f).coerceIn(0f, 0.52f)
        )

        // Kilau meniskus tipis di tepi bawah.
        drawScope.drawOval(
            color = rippleHighlightColor,
            topLeft = Offset(poolLeft + poolW * 0.14f, poolTop + poolH * 0.74f),
            size = Size(poolW * 0.72f, maxOf(1.2f, px * 0.9f)),
            alpha = (0.16f + poolFill * 0.20f).coerceIn(0f, 0.38f),
            blendMode = BlendMode.Plus
        )

        // Pantulan obor lokal hangat.
        if (torchFactor > 0.08f) {
            drawScope.drawOval(
                color = torchReflectColor,
                topLeft = Offset(poolLeft + poolW * 0.18f, poolTop + poolH * 0.16f),
                size = Size(poolW * 0.64f, poolH * 0.64f),
                alpha = (torchFactor * poolFill * 0.34f).coerceIn(0f, 0.38f),
                blendMode = BlendMode.Plus
            )
        }

        // Gelombang riak konsentris teredam.
        val strokeW = maxOf(1f, scale * 0.45f)
        val cy = poolTop + poolH * 0.52f
        for (rIdx in 0 until RainPuddlePhysicsController.MAX_RIPPLES) {
            if (!puddles.rippleActive[rIdx] || puddles.ripplePuddleIdx[rIdx] != puddleIdx) continue
            val strength = puddles.rippleCurrentStrength(rIdx)
            if (strength <= 0.03f) continue
            val rx = (puddles.rippleRadiusWorld(rIdx) * scale).coerceAtMost(poolW * 0.48f)
            val ry = (rx * 0.24f).coerceAtMost(poolH * 0.44f)
            val rcx = ((puddles.rippleWorldX[rIdx] - ctx.cameraOriginX) * scale)
                .coerceIn(poolLeft + rx, poolLeft + poolW - rx)
            drawScope.drawOval(
                color = rippleHighlightColor,
                topLeft = Offset(rcx - rx, cy - ry),
                size = Size(maxOf(2f, rx * 2f), maxOf(1.2f, ry * 2f)),
                alpha = (strength * 0.68f).coerceIn(0f, 0.72f),
                style = Stroke(width = strokeW)
            )
        }
    }

    private fun drawPuddleSpriteReflection(
        drawScope: DrawScope,
        loaded: LoadedCharacterAtlas,
        worldX: Float,
        surfaceWorldY: Float,
        feetGapWorldY: Float,
        ctx: HdFrameContext,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        alpha: Float,
        verticalSquash: Float,
        waveOffsetPx: Float
    ) {
        val atlas = loaded.atlas
        val clip = atlas.animations[animName] ?: atlas.animations["idle"] ?: atlas.animations.values.firstOrNull()
        val frameIndex = if (clip != null) SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs) else 0
        val col = frameIndex % atlas.columns
        val row = frameIndex / atlas.columns

        val scale = ctx.worldScale
        val anchorX = (worldX - ctx.cameraOriginX) * scale + waveOffsetPx
        val surfaceY = (surfaceWorldY - ctx.cameraOriginY) * scale
        val gapPx = feetGapWorldY * scale * verticalSquash
        val dstW = (atlas.frameWidth * scale).roundToInt().coerceAtLeast(1)
        val dstH = (atlas.frameHeight * scale).roundToInt().coerceAtLeast(1)
        val dstLeft = (anchorX - atlas.anchor.x * scale).roundToInt()
        val dstTop = (surfaceY - atlas.anchor.y * scale).roundToInt()

        drawScope.withTransform({
            translate(left = 0f, top = gapPx)
            scale(
                scaleX = if (facingRight) 1f else -1f,
                scaleY = -verticalSquash,
                pivot = Offset(anchorX, surfaceY)
            )
        }) {
            drawScope.drawImage(
                image = loaded.bodySheet,
                srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight),
                srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
                dstOffset = IntOffset(dstLeft, dstTop),
                dstSize = IntSize(dstW, dstH),
                alpha = alpha,
                filterQuality = FilterQuality.None
            )
        }
    }
}
