package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode as AndroidBlendMode
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.TorchAnchor
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import java.util.IdentityHashMap
import kotlin.math.cos
import kotlin.math.sin

/**
 * Kontrak agnostik API untuk efek GPU `RenderEffect` + pencahayaan per-pixel normal map mode `MAX`
 * agar pemanggil di `WorldScreen` dan `HdShaderPipeline` bebas pelanggaran Android Lint `NewApi`.
 */
interface MaxRenderEffectBridge {
    val isAvailable: Boolean

    /** Mengembalikan efek Depth of Field (blur lembut parallax jauh) yang sudah di-cache. */
    fun backdropDofEffect(): ComposeRenderEffect?

    /**
     * Memperbarui uniform rantai GPU `RenderEffect` untuk layer dunia depan:
     * UV Distortion -> HDR Bloom (Threshold + Blur + Plus) -> Cinematic Post-Process (CA + Grain + Grade + Vignette).
     */
    fun buildWorldChainEffect(
        ctx: HdFrameContext,
        wetness: Float,
        enablePostFx: Boolean
    ): ComposeRenderEffect?

    /**
     * Menggambar satu frame sprite dengan pencahayaan per-pixel Normal Map (Sobel + bevel)
     * menggunakan filter *Nearest-Neighbor* (`FILTER_MODE_NEAREST`) agar pixel art tetap tajam.
     */
    fun drawNormalLitSprite(
        drawScope: DrawScope,
        albedoBitmap: Bitmap,
        normalBitmap: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        srcW: Int,
        srcH: Int,
        dstLeft: Float,
        dstTop: Float,
        dstW: Float,
        dstH: Float,
        flipX: Boolean,
        ctx: HdFrameContext,
        worldX: Float,
        worldY: Float,
        torches: List<TorchAnchor>
    ): Boolean

    fun clearShaderCaches()
}

/**
 * Implementasi Android 13+ (API 33+) untuk seluruh efek GPU berat mode `MAX`:
 * - Depth of Field parallax jauh (`createBlurEffect`)
 * - Distorsi UV optik sungguhan (`createRuntimeShaderEffect`)
 * - Bloom HDR multi-pass (`Threshold -> Blur -> BlendMode.PLUS`)
 * - Pencahayaan per-pixel Normal Map (`RuntimeShader` + `BitmapShader.FILTER_MODE_NEAREST`)
 * - Post-process sinematik (Chromatic Aberration tepi + Film Grain + Color Grading + Vignette)
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class AgslMaxRenderEffectBackend : MaxRenderEffectBridge {
    private val hdrThresholdShader: RuntimeShader?
    private val cinematicPostShader: RuntimeShader?
    private val normalLitShader: RuntimeShader?

    private val cachedDofEffect: ComposeRenderEffect?
    private val hdrBlurEffect: AndroidRenderEffect?
    private val identityEffect: AndroidRenderEffect?

    private val normalPaint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
    }
    private val spriteMatrix = Matrix()
    private val bitmapShaderCache = IdentityHashMap<Bitmap, BitmapShader>()

    override val isAvailable: Boolean

    init {
        hdrThresholdShader = compileShader("max_hdr_threshold", HdShaderSources.HDR_BLOOM_THRESHOLD_AGSL)
        cinematicPostShader = compileShader("max_cinematic_post", HdShaderSources.CINEMATIC_POST_PROCESS_AGSL)
        normalLitShader = compileShader("max_normal_lit", HdShaderSources.NORMAL_MAP_LIT_SPRITE_AGSL)

        cachedDofEffect = try {
            AndroidRenderEffect
                .createBlurEffect(DOF_BLUR_RADIUS_PX, DOF_BLUR_RADIUS_PX, Shader.TileMode.CLAMP)
                .asComposeRenderEffect()
        } catch (error: RuntimeException) {
            SafeLogger.w(TAG, "Gagal membuat DoF RenderEffect", error)
            null
        }

        hdrBlurEffect = try {
            AndroidRenderEffect.createBlurEffect(
                HDR_BLOOM_BLUR_RADIUS_PX,
                HDR_BLOOM_BLUR_RADIUS_PX,
                Shader.TileMode.CLAMP
            )
        } catch (error: RuntimeException) {
            SafeLogger.w(TAG, "Gagal membuat HDR Bloom Blur RenderEffect", error)
            null
        }

        identityEffect = try {
            AndroidRenderEffect.createOffsetEffect(0f, 0f)
        } catch (error: RuntimeException) {
            SafeLogger.w(TAG, "Gagal membuat identity RenderEffect", error)
            null
        }

        isAvailable = hdrThresholdShader != null &&
            cinematicPostShader != null &&
            hdrBlurEffect != null &&
            identityEffect != null
    }

    override fun backdropDofEffect(): ComposeRenderEffect? = cachedDofEffect

    override fun buildWorldChainEffect(
        ctx: HdFrameContext,
        wetness: Float,
        enablePostFx: Boolean
    ): ComposeRenderEffect? {
        val postShader = cinematicPostShader ?: return null

        val viewportW = ctx.viewportW.coerceAtLeast(1f)
        val viewportH = ctx.viewportH.coerceAtLeast(1f)
        val timeSec = (ctx.elapsedMs % 600_000L) / 1000f
        val pulseScale = if (ctx.features.allowPulsingEffects) 1f else 0f

        // 1. Update uniform distorsi UV optik terpadu (Neraka, kolam lava, dan lantai basah Bumi).
        val hellEnd = ctx.hellSeamScreenX.coerceIn(0f, viewportW)
        val hellTop = (viewportH * 0.44f).coerceIn(0f, viewportH)
        val lavaLeft = ctx.lavaLeftScreenX.coerceIn(0f, viewportW)
        val lavaRight = ctx.lavaRightScreenX.coerceIn(lavaLeft, viewportW)
        val lavaShimmerH = (96f * ctx.worldScale).coerceAtLeast(52f)
        val lavaTop = (ctx.lavaTopScreenY - lavaShimmerH).coerceIn(0f, viewportH)
        val lavaBottom = (ctx.lavaTopScreenY + 18f * ctx.worldScale).coerceIn(lavaTop, viewportH)

        val earthLeft = hellEnd
        val earthRight = ctx.heavenSeamScreenX.coerceIn(earthLeft, viewportW)
        val groundScreenY = (RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE - ctx.cameraOriginY) * ctx.worldScale
        val wetTop = groundScreenY.coerceIn(0f, viewportH)
        val wetBottom = (groundScreenY + 18f * ctx.worldScale).coerceIn(wetTop, viewportH)

        val lakeLeft = ctx.lakeLeftScreenX.coerceIn(0f, viewportW)
        val lakeRight = ctx.lakeRightScreenX.coerceIn(lakeLeft, viewportW)
        val lakeTop = (ctx.lakeTopScreenY + 4.5f * ctx.worldScale).coerceIn(0f, viewportH)
        val lakeBottom = ctx.lakeBottomScreenY.coerceIn(lakeTop, viewportH)
        val lakeLiquid = if (!ctx.isLakeFrozen && (lakeRight - lakeLeft) > 2f && (lakeBottom - lakeTop) > 2f) 1f else 0f

        val useMultiPassBloom = ctx.features.hdrMultiPassBloom
        val useInlineBloom = ctx.features.hdrSinglePassBloom && !useMultiPassBloom
        val postFxActive = enablePostFx && ctx.features.cinematicChromaticAndGrain

        postShader.setFloatUniform("iResolution", viewportW, viewportH)
        postShader.setFloatUniform("iHellRect", 0f, hellTop, hellEnd, viewportH)
        postShader.setFloatUniform("iLavaRect", lavaLeft, lavaTop, lavaRight, lavaBottom)
        postShader.setFloatUniform("iWetStripRect", earthLeft, wetTop, earthRight, wetBottom)
        postShader.setFloatUniform("iLakeRect", lakeLeft, lakeTop, lakeRight, lakeBottom)
        postShader.setFloatUniform("iLakeLiquid", lakeLiquid)
        postShader.setFloatUniform("iWetness", wetness.coerceIn(0f, 1f))
        postShader.setFloatUniform("iPulseScale", pulseScale)
        postShader.setFloatUniform("iInlineBloomStrength", if (useInlineBloom) EXTREME_INLINE_BLOOM_STRENGTH else 0f)
        postShader.setFloatUniform("iGradeColor", ctx.gradeR, ctx.gradeG, ctx.gradeB)
        postShader.setFloatUniform("iGradeAlpha", ctx.gradeAlpha)
        postShader.setFloatUniform("iVignetteStrength", ctx.vignetteStrength)
        postShader.setFloatUniform("iChromaticPx", if (postFxActive) 1.15f else 0f)
        postShader.setFloatUniform("iGrainStrength", if (postFxActive) 0.024f else 0f)
        postShader.setFloatUniform("iTime", timeSec)

        // Jalur EXTREME (Opsi B): 1 pass RenderEffect tunggal (UV Distortion + HDR Bloom 8-tap + Post-FX).
        if (!useMultiPassBloom) {
            return try {
                AndroidRenderEffect
                    .createRuntimeShaderEffect(postShader, "iContent")
                    .asComposeRenderEffect()
            } catch (error: RuntimeException) {
                SafeLogger.w(TAG, "Gagal menyusun EXTREME RenderEffect, jatuh ke jalur Canvas", error)
                null
            }
        }

        // Jalur MAX (Opsi A): HDR Bloom Gaussian multi-pass GPU (6.5px) -> Post-FX terpadu + UV Distortion.
        val threshShader = hdrThresholdShader ?: return null
        val bloomBlur = hdrBlurEffect ?: return null
        val baseIdentity = identityEffect ?: return null
        threshShader.setFloatUniform("iThreshold", 0.72f)
        threshShader.setFloatUniform("iBloomIntensity", 0.68f)

        return try {
            val thresholded = AndroidRenderEffect.createRuntimeShaderEffect(threshShader, "iContent")
            val blurredBloom = AndroidRenderEffect.createChainEffect(bloomBlur, thresholded)
            val bloomed = AndroidRenderEffect.createBlendModeEffect(
                baseIdentity,
                blurredBloom,
                AndroidBlendMode.PLUS
            )
            val finalEffect = AndroidRenderEffect.createChainEffect(
                AndroidRenderEffect.createRuntimeShaderEffect(postShader, "iContent"),
                bloomed
            )
            finalEffect.asComposeRenderEffect()
        } catch (error: RuntimeException) {
            SafeLogger.w(TAG, "Gagal menyusun rantai MAX RenderEffect, jatuh ke jalur Canvas", error)
            null
        }
    }

    override fun drawNormalLitSprite(
        drawScope: DrawScope,
        albedoBitmap: Bitmap,
        normalBitmap: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        srcW: Int,
        srcH: Int,
        dstLeft: Float,
        dstTop: Float,
        dstW: Float,
        dstH: Float,
        flipX: Boolean,
        ctx: HdFrameContext,
        worldX: Float,
        worldY: Float,
        torches: List<TorchAnchor>
    ): Boolean {
        val shader = normalLitShader ?: return false
        if (albedoBitmap.isRecycled || normalBitmap.isRecycled) return false
        if (srcW <= 0 || srcH <= 0 || dstW <= 0.5f || dstH <= 0.5f) return false

        val albedoShader = obtainNearestBitmapShader(albedoBitmap)
        val normalShader = obtainNearestBitmapShader(normalBitmap)

        val scaleX = dstW / srcW.toFloat()
        val scaleY = dstH / srcH.toFloat()
        spriteMatrix.reset()
        spriteMatrix.postTranslate(-srcLeft.toFloat(), -srcTop.toFloat())
        if (flipX) {
            spriteMatrix.postScale(-scaleX, scaleY)
            spriteMatrix.postTranslate(dstLeft + dstW, dstTop)
        } else {
            spriteMatrix.postScale(scaleX, scaleY)
            spriteMatrix.postTranslate(dstLeft, dstTop)
        }
        albedoShader.setLocalMatrix(spriteMatrix)
        normalShader.setLocalMatrix(spriteMatrix)

        shader.setInputShader("iAlbedo", albedoShader)
        shader.setInputShader("iNormal", normalShader)
        shader.setFloatUniform("iFlipNormalX", if (flipX) -1f else 1f)

        // Cahaya ambien & arah Matahari/Bulan berdasarkan zona & waktu (kontras chiaroscuro sinematik).
        val sunCos = cos(ctx.sunAngleRad.toDouble()).toFloat()
        val sunSin = -sin(ctx.sunAngleRad.toDouble()).toFloat()
        when (ctx.currentZone) {
            WorldZone.HELL -> {
                shader.setFloatUniform("iAmbientColor", 0.46f, 0.30f, 0.34f)
                // Selaras dengan celah cahaya langit Neraka di kiri atas (0.24 viewport).
                shader.setFloatUniform("iSunDir", -0.55f, -0.68f, 0.48f)
                shader.setFloatUniform("iSunColor", 0.64f, 0.32f, 0.22f)
            }
            WorldZone.HEAVEN -> {
                shader.setFloatUniform("iAmbientColor", 0.62f, 0.64f, 0.74f)
                // Selaras dengan cahaya suci Surga di kanan atas (0.72 viewport).
                shader.setFloatUniform("iSunDir", 0.52f, -0.72f, 0.46f)
                shader.setFloatUniform("iSunColor", 0.60f, 0.56f, 0.44f)
            }
            WorldZone.EARTH -> {
                val night = ctx.nightFactor
                val amb = 0.58f - night * 0.24f
                shader.setFloatUniform("iAmbientColor", amb * 0.90f, amb * 0.94f, amb * (1.04f + night * 0.18f))
                shader.setFloatUniform("iSunDir", sunCos, sunSin.coerceAtMost(-0.22f), 0.52f)
                when {
                    ctx.sunsetFactor > 0.12f -> shader.setFloatUniform("iSunColor", 0.72f, 0.42f, 0.22f)
                    ctx.dawnFactor > 0.12f -> shader.setFloatUniform("iSunColor", 0.66f, 0.48f, 0.38f)
                    night > 0.35f -> shader.setFloatUniform("iSunColor", 0.32f, 0.42f, 0.64f)
                    else -> shader.setFloatUniform("iSunColor", 0.62f, 0.60f, 0.50f)
                }
            }
        }

        // Cari 2 obor terdekat dalam radius 240px dunia tanpa alokasi objek.
        var t1Idx = -1
        var t1DistSq = 240f * 240f
        var t2Idx = -1
        var t2DistSq = 240f * 240f
        for (i in torches.indices) {
            val t = torches[i]
            val dx = t.x - worldX
            val dy = (t.y - 10f) - (worldY - 24f)
            val dSq = dx * dx + dy * dy
            if (dSq < t1DistSq) {
                t2Idx = t1Idx
                t2DistSq = t1DistSq
                t1Idx = i
                t1DistSq = dSq
            } else if (dSq < t2DistSq) {
                t2Idx = i
                t2DistSq = dSq
            }
        }

        val scale = ctx.worldScale
        val lightRadiusPx = 220f * scale
        if (t1Idx >= 0) {
            val t1 = torches[t1Idx]
            val sx = (t1.x - ctx.cameraOriginX) * scale
            val sy = (t1.y - 10f - ctx.cameraOriginY) * scale
            shader.setFloatUniform("iLight1Pos", sx, sy, 28f * scale)
            if (t1.zone == WorldZone.HEAVEN) {
                shader.setFloatUniform("iLight1Color", 0.72f, 0.68f, 0.50f)
            } else {
                shader.setFloatUniform("iLight1Color", 0.85f, 0.48f, 0.20f)
            }
            shader.setFloatUniform("iLight1Radius", lightRadiusPx)
        } else {
            shader.setFloatUniform("iLight1Pos", 0f, 0f, 1f)
            shader.setFloatUniform("iLight1Color", 0f, 0f, 0f)
            shader.setFloatUniform("iLight1Radius", 0f)
        }

        if (t2Idx >= 0) {
            val t2 = torches[t2Idx]
            val sx = (t2.x - ctx.cameraOriginX) * scale
            val sy = (t2.y - 10f - ctx.cameraOriginY) * scale
            shader.setFloatUniform("iLight2Pos", sx, sy, 28f * scale)
            if (t2.zone == WorldZone.HEAVEN) {
                shader.setFloatUniform("iLight2Color", 0.62f, 0.60f, 0.46f)
            } else {
                shader.setFloatUniform("iLight2Color", 0.72f, 0.40f, 0.16f)
            }
            shader.setFloatUniform("iLight2Radius", lightRadiusPx)
        } else {
            shader.setFloatUniform("iLight2Pos", 0f, 0f, 1f)
            shader.setFloatUniform("iLight2Color", 0f, 0f, 0f)
            shader.setFloatUniform("iLight2Radius", 0f)
        }

        normalPaint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(
            dstLeft,
            dstTop,
            dstLeft + dstW,
            dstTop + dstH,
            normalPaint
        )
        return true
    }

    override fun clearShaderCaches() {
        bitmapShaderCache.clear()
    }

    private fun obtainNearestBitmapShader(bitmap: Bitmap): BitmapShader {
        val existing = bitmapShaderCache[bitmap]
        if (existing != null) return existing
        if (bitmapShaderCache.size >= MAX_CACHED_BITMAP_SHADERS) {
            bitmapShaderCache.clear()
        }
        val created = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_NEAREST
        }
        bitmapShaderCache[bitmap] = created
        return created
    }

    private fun compileShader(name: String, source: String): RuntimeShader? {
        return try {
            RuntimeShader(source)
        } catch (error: RuntimeException) {
            SafeLogger.w(TAG, "Gagal kompilasi MAX AGSL shader '$name'", error)
            null
        }
    }

    companion object {
        private const val TAG = "AgslMaxRenderEffect"
        private const val DOF_BLUR_RADIUS_PX = 2.6f
        private const val HDR_BLOOM_BLUR_RADIUS_PX = 6.5f
        private const val EXTREME_INLINE_BLOOM_STRENGTH = 0.44f
        private const val MAX_CACHED_BITMAP_SHADERS = 48
    }
}
