package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.BlendMode as AndroidBlendMode
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.world.tile.WorldZone

/**
 * Kontrak backend runtime shader agnostik versi API agar [HdShaderPipeline] dapat memanggil
 * implementasi AGSL (API 33+) tanpa melanggar pemeriksaan static Android Lint `NewApi`.
 */
interface HdRuntimeShaderBackend {
    val isAvailable: Boolean

    fun drawAtmosphericHaze(drawScope: DrawScope, ctx: HdFrameContext): Boolean

    fun drawForegroundVolumetricMist(drawScope: DrawScope, ctx: HdFrameContext): Boolean

    fun drawLensRaindrops(drawScope: DrawScope, ctx: HdFrameContext): Boolean

    fun drawGodRays(drawScope: DrawScope, ctx: HdFrameContext): Boolean

    fun drawHeatShimmer(drawScope: DrawScope, ctx: HdFrameContext)

    fun drawDynamicRimLights(drawScope: DrawScope, ctx: HdFrameContext)

    fun drawColorGradingAndVignette(drawScope: DrawScope, ctx: HdFrameContext): Boolean
}

/**
 * Backend HD Shader berbasis Android AGSL (`RuntimeShader`, API 33+).
 *
 * Seluruh `RuntimeShader` dan `Paint` dikompilasi dan dialokasikan **satu kali** saat konstruksi
 * di dalam blok `try/catch`. Bila driver GPU menolak kompilasi shader tertentu, [isAvailable]
 * turun ke `false` dan pipeline otomatis jatuh ke [CanvasFallbackBackend] tanpa crash.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class AgslShaderBackend : HdRuntimeShaderBackend {
    private val colorGradeShader: RuntimeShader?
    private val godRaysShader: RuntimeShader?
    private val atmosphericHazeShader: RuntimeShader?
    private val heatShimmerShader: RuntimeShader?
    private val rimLightShader: RuntimeShader?
    private val lensRaindropsShader: RuntimeShader?

    private val srcOverPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val additivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        blendMode = AndroidBlendMode.PLUS
    }

    override val isAvailable: Boolean

    init {
        colorGradeShader = compileShader("color_grade", HdShaderSources.COLOR_GRADE_VIGNETTE_AGSL)
        godRaysShader = compileShader("god_rays", HdShaderSources.GOD_RAYS_AGSL)
        atmosphericHazeShader = compileShader("atmospheric_haze", HdShaderSources.ATMOSPHERIC_HAZE_AGSL)
        heatShimmerShader = compileShader("heat_shimmer", HdShaderSources.HEAT_SHIMMER_AGSL)
        rimLightShader = compileShader("rim_light", HdShaderSources.RIM_LIGHT_AGSL)
        lensRaindropsShader = compileShader("lens_raindrops", HdShaderSources.LENS_RAINDROPS_AGSL)
        isAvailable = colorGradeShader != null && godRaysShader != null
    }

    /** Menggambar kabut volumetrik berlapis parallax (*volumetric parallax fog*) dalam 1 draw call. */
    override fun drawAtmosphericHaze(drawScope: DrawScope, ctx: HdFrameContext): Boolean {
        val shader = atmosphericHazeShader ?: return false
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return true

        bindVolumetricFogUniforms(shader = shader, ctx = ctx, passMode = 0f)
        srcOverPaint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(0f, 0f, viewportW, viewportH, srcOverPaint)
        return true
    }

    /** Menggambar kabut lantai rendah lapisan foreground (1.12x parallax) di sekitar garis tanah. */
    override fun drawForegroundVolumetricMist(drawScope: DrawScope, ctx: HdFrameContext): Boolean {
        val shader = atmosphericHazeShader ?: return false
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return true

        val bandTopY = (ctx.groundSurfaceScreenY - 88f * ctx.worldScale).coerceIn(0f, viewportH)
        val bandBottomY = (ctx.groundSurfaceScreenY + 32f * ctx.worldScale).coerceIn(bandTopY, viewportH)
        if (bandBottomY - bandTopY <= 1f) return true

        bindVolumetricFogUniforms(shader = shader, ctx = ctx, passMode = 1f)
        srcOverPaint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(0f, bandTopY, viewportW, bandBottomY, srcOverPaint)
        return true
    }

    /** Menggambar tetesan hujan pada tepi lensa kamera saat hujan aktif di Bumi (`Ultra..Max`, API 33+). */
    override fun drawLensRaindrops(drawScope: DrawScope, ctx: HdFrameContext): Boolean {
        val shader = lensRaindropsShader ?: return false
        if (ctx.weatherRainIntensity <= 0.08f) return true
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return true

        val timeSec = (ctx.elapsedMs % 600_000L) / 1000f
        val pulseScale = if (ctx.features.allowPulsingEffects) 1f else 0f
        shader.setFloatUniform("iResolution", viewportW, viewportH)
        shader.setFloatUniform("iTime", timeSec)
        shader.setFloatUniform("iPulseScale", pulseScale)
        shader.setFloatUniform("iRainIntensity", ctx.weatherRainIntensity)
        shader.setFloatUniform("iNightFactor", ctx.nightFactor)

        srcOverPaint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(0f, 0f, viewportW, viewportH, srcOverPaint)
        return true
    }

    private fun bindVolumetricFogUniforms(
        shader: RuntimeShader,
        ctx: HdFrameContext,
        passMode: Float
    ) {
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        val timeSec = (ctx.elapsedMs % 600_000L) / 1000f
        val pulseScale = if (ctx.features.allowPulsingEffects) 1f else 0f
        val lavaCenterX = if (ctx.lavaRightScreenX > ctx.lavaLeftScreenX) {
            (ctx.lavaLeftScreenX + ctx.lavaRightScreenX) * 0.5f
        } else {
            ctx.hellSeamScreenX * 0.65f
        }

        val earthR: Float
        val earthG: Float
        val earthB: Float
        val rimR: Float
        val rimG: Float
        val rimB: Float
        when {
            ctx.sunsetFactor > 0.12f -> {
                earthR = 1.00f
                earthG = 0.54f
                earthB = 0.28f
                rimR = 1.00f
                rimG = 0.78f
                rimB = 0.44f
            }
            ctx.dawnFactor > 0.12f -> {
                earthR = 0.96f
                earthG = 0.68f
                earthB = 0.62f
                rimR = 1.00f
                rimG = 0.85f
                rimB = 0.72f
            }
            ctx.nightFactor > 0.20f -> {
                earthR = 0.03f
                earthG = 0.05f
                earthB = 0.14f
                rimR = 0.09f
                rimG = 0.15f
                rimB = 0.30f
            }
            else -> {
                earthR = 0.74f
                earthG = 0.86f
                earthB = 0.98f
                rimR = 0.94f
                rimG = 0.98f
                rimB = 1.00f
            }
        }

        val earthDensity = VolumetricFogMath.computeEarthFogDensity(
            dawnFactor = ctx.dawnFactor,
            sunsetFactor = ctx.sunsetFactor,
            nightFactor = ctx.nightFactor,
            rainIntensity = ctx.weatherRainIntensity,
            dawnFogIntensity = ctx.weatherDawnFogIntensity,
            isExtremeOrMax = ctx.features.effectiveLevel.isExtremeOrMax
        )

        shader.setFloatUniform("iResolution", viewportW, viewportH)
        shader.setFloatUniform("iCameraWorld", ctx.cameraOriginX, ctx.cameraOriginY)
        shader.setFloatUniform("iWorldScale", ctx.worldScale.coerceAtLeast(0.25f))
        shader.setFloatUniform("iTime", timeSec)
        shader.setFloatUniform("iPulseScale", pulseScale)
        shader.setFloatUniform("iHellSeamX", ctx.hellSeamScreenX)
        shader.setFloatUniform("iHeavenSeamX", ctx.heavenSeamScreenX)
        shader.setFloatUniform("iGroundScreenY", ctx.groundSurfaceScreenY)
        shader.setFloatUniform("iLavaCenterX", lavaCenterX)
        shader.setFloatUniform("iEarthColor", earthR, earthG, earthB)
        shader.setFloatUniform("iEarthRimColor", rimR, rimG, rimB)
        shader.setFloatUniform("iEarthDensity", earthDensity)
        shader.setFloatUniform("iLayerCount", ctx.features.volumetricFogLayers.coerceAtLeast(1).toFloat())
        shader.setFloatUniform("iPassMode", passMode)
    }

    /** Menggambar volumetric god rays dari matahari atau bulan dalam 1 draw call AGSL. */
    override fun drawGodRays(drawScope: DrawScope, ctx: HdFrameContext): Boolean {
        val shader = godRaysShader ?: return false
        val intensity = ctx.computeGodRayIntensity()
        if (intensity <= 0.02f) return true

        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return true

        val useMoon = ctx.currentZone == WorldZone.EARTH && ctx.sunElev <= 0.02f
        val lightX = when (ctx.currentZone) {
            WorldZone.HEAVEN -> viewportW * 0.72f
            WorldZone.HELL -> viewportW * 0.24f
            WorldZone.EARTH -> if (useMoon) ctx.moonScreenX else ctx.sunScreenX
        }
        val lightY = when (ctx.currentZone) {
            WorldZone.HEAVEN -> -viewportH * 0.05f
            WorldZone.HELL -> -viewportH * 0.05f
            WorldZone.EARTH -> if (useMoon) ctx.moonScreenY else ctx.sunScreenY
        }

        val rayR: Float
        val rayG: Float
        val rayB: Float
        when {
            ctx.currentZone == WorldZone.HEAVEN -> {
                rayR = 1.00f
                rayG = 0.95f
                rayB = 0.76f
            }
            ctx.currentZone == WorldZone.HELL -> {
                rayR = 0.54f
                rayG = 0.72f
                rayB = 1.00f
            }
            useMoon -> {
                rayR = 0.36f
                rayG = 0.50f
                rayB = 0.78f
            }
            ctx.sunsetFactor > 0.12f -> {
                rayR = 1.00f
                rayG = 0.66f
                rayB = 0.30f
            }
            ctx.dawnFactor > 0.12f -> {
                rayR = 1.00f
                rayG = 0.78f
                rayB = 0.62f
            }
            else -> {
                rayR = 1.00f
                rayG = 0.94f
                rayB = 0.74f
            }
        }

        val timeSec = (ctx.elapsedMs % 600_000L) / 1000f
        val pulseScale = if (ctx.features.allowPulsingEffects) 1f else 0f

        shader.setFloatUniform("iResolution", viewportW, viewportH)
        shader.setFloatUniform("iLightPos", lightX, lightY)
        shader.setFloatUniform("iRayColor", rayR, rayG, rayB)
        shader.setFloatUniform("iTime", timeSec)
        shader.setFloatUniform("iIntensity", intensity)
        shader.setFloatUniform("iPulseScale", pulseScale)

        additivePaint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(0f, 0f, viewportW, viewportH, additivePaint)
        return true
    }

    /** Menggambar gelombang panas (*heat shimmer*) di zona Neraka & atas kolam lava (Ultra API 33+). */
    override fun drawHeatShimmer(drawScope: DrawScope, ctx: HdFrameContext) {
        val shader = heatShimmerShader ?: return
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val hellEnd = ctx.hellSeamScreenX.coerceIn(0f, viewportW)
        val lavaLeft = ctx.lavaLeftScreenX.coerceIn(0f, viewportW)
        val lavaRight = ctx.lavaRightScreenX.coerceIn(lavaLeft, viewportW)
        if (hellEnd <= 2f && lavaRight <= lavaLeft + 2f) return

        val timeSec = (ctx.elapsedMs % 600_000L) / 1000f
        val pulseScale = if (ctx.features.allowPulsingEffects) 1f else 0.15f
        val canvas = drawScope.drawContext.canvas.nativeCanvas

        shader.setFloatUniform("iResolution", viewportW, viewportH)
        shader.setFloatUniform("iTime", timeSec)
        shader.setFloatUniform("iPulseScale", pulseScale)
        additivePaint.shader = shader

        if (hellEnd > 2f) {
            val topY = (viewportH * 0.42f).coerceIn(0f, viewportH)
            shader.setFloatUniform("iRegionRect", 0f, topY, hellEnd, viewportH)
            shader.setFloatUniform("iIntensity", 0.14f)
            canvas.drawRect(0f, topY, hellEnd, viewportH, additivePaint)
        }

        if (lavaRight > lavaLeft + 2f) {
            val shimmerHeight = (88f * ctx.worldScale).coerceAtLeast(48f)
            val topY = (ctx.lavaTopScreenY - shimmerHeight).coerceIn(0f, viewportH)
            val bottomY = (ctx.lavaTopScreenY + 12f * ctx.worldScale).coerceIn(topY + 1f, viewportH)
            shader.setFloatUniform("iRegionRect", lavaLeft, topY, lavaRight, bottomY)
            shader.setFloatUniform("iIntensity", 0.24f)
            canvas.drawRect(lavaLeft, topY, lavaRight, bottomY, additivePaint)
        }
    }

    /** Menggambar rim-light tepi 2D dinamis pada karakter pemain & NPC/bot (Ultra API 33+). */
    override fun drawDynamicRimLights(drawScope: DrawScope, ctx: HdFrameContext) {
        val shader = rimLightShader ?: return
        val count = ctx.rimTargetCount
        if (count <= 0) return

        val canvas = drawScope.drawContext.canvas.nativeCanvas
        additivePaint.shader = shader

        for (i in 0 until count) {
            val cx = ctx.rimCenterX[i]
            val cy = ctx.rimCenterY[i]
            val rx = ctx.rimRadiusX[i]
            val ry = ctx.rimRadiusY[i]
            val padX = rx * 1.38f
            val padY = ry * 1.38f

            shader.setFloatUniform("iCenter", cx, cy)
            shader.setFloatUniform("iRadius", rx, ry)
            shader.setFloatUniform("iLightDir", ctx.rimLightDirX[i], ctx.rimLightDirY[i])
            shader.setFloatUniform("iRimColor", ctx.rimColorR[i], ctx.rimColorG[i], ctx.rimColorB[i])
            shader.setFloatUniform("iIntensity", ctx.rimIntensity[i])

            canvas.drawRect(cx - padX, cy - padY, cx + padX, cy + padY, additivePaint)
        }
    }

    /** Menggambar color grading waktu & vignette sinematik dalam 1 draw call AGSL. */
    override fun drawColorGradingAndVignette(drawScope: DrawScope, ctx: HdFrameContext): Boolean {
        val shader = colorGradeShader ?: return false
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return true

        shader.setFloatUniform("iResolution", viewportW, viewportH)
        shader.setFloatUniform("iGradeColor", ctx.gradeR, ctx.gradeG, ctx.gradeB)
        shader.setFloatUniform("iGradeAlpha", ctx.gradeAlpha)
        shader.setFloatUniform("iVignetteStrength", ctx.vignetteStrength)

        srcOverPaint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(0f, 0f, viewportW, viewportH, srcOverPaint)
        return true
    }

    private fun compileShader(name: String, source: String): RuntimeShader? {
        return try {
            RuntimeShader(source)
        } catch (error: RuntimeException) {
            SafeLogger.w(TAG, "Gagal kompilasi AGSL shader '$name', jatuh ke Canvas fallback", error)
            null
        }
    }

    companion object {
        private const val TAG = "AgslShaderBackend"
    }
}
