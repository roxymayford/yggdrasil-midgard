package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import java.util.IdentityHashMap
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Fungsi matematika murni tanpa dependensi Android untuk efek status bot (`CRT glitch/scanlines`,
 * `spawn pixel dissolve`, dan `selected 1px outline pulse`).
 */
internal object BotStatusFxMath {

    const val SPAWN_DISSOLVE_DURATION_MS: Long = 650L

    /** Mengembalikan `true` jika skin bot bertipe monitor CRT (Sloth, Greed, atau Commander). */
    fun isCrtBotSkin(skin: CharacterSkin): Boolean = when (skin) {
        CharacterSkin.ENGINEER,
        CharacterSkin.CYBORG,
        CharacterSkin.COMMANDER -> true
        else -> false
    }

    /** Intensitas efek CRT untuk skin tertentu (`1.0f` penuh untuk CRT bot, `0.55f` untuk bot lain). */
    fun crtIntensityFor(skin: CharacterSkin): Float =
        if (isCrtBotSkin(skin)) 1.0f else 0.55f

    /** Menghitung progres pixel dissolve spawn bot (`0f..1f`, selesai pada `650 ms`). */
    fun computeSpawnDissolveProgress(currentElapsedMs: Long, spawnElapsedMs: Long): Float {
        if (spawnElapsedMs < 0L) return 1f
        val elapsed = (currentElapsedMs - spawnElapsedMs).coerceAtLeast(0L)
        if (elapsed >= SPAWN_DISSOLVE_DURATION_MS) return 1f
        val t = elapsed.toFloat() / SPAWN_DISSOLVE_DURATION_MS.toFloat()
        // Ease-out smooth agar materialisasi bawah-ke-atas terasa responsif.
        return (1f - (1f - t) * (1f - t)).coerceIn(0f, 1f)
    }

    /** Menghitung pulsa outline seleksi `0f..1f` (`0f` bila tidak dipilih). */
    fun computeHighlightPulse(
        elapsedMs: Long,
        isHighlighted: Boolean,
        allowPulsing: Boolean
    ): Float {
        if (!isHighlighted) return 0f
        if (!allowPulsing) return 0.72f
        val phase = ((elapsedMs % 1_600L).toFloat() / 1_600f) * (2.0 * PI)
        return (0.35f + 0.65f * (0.5f + 0.5f * sin(phase).toFloat())).coerceIn(0f, 1f)
    }

    /** Mengisi warna RGB `[0..1]` outline seleksi berdasarkan [status] bot tanpa alokasi objek. */
    fun outlineColorRgb(status: AgentStatus, outRgb: FloatArray) {
        if (outRgb.size < 3) return
        when (status) {
            AgentStatus.ERROR -> {
                outRgb[0] = 1.00f
                outRgb[1] = 0.22f
                outRgb[2] = 0.30f
            }
            AgentStatus.WAITING_APPROVAL -> {
                outRgb[0] = 1.00f
                outRgb[1] = 0.78f
                outRgb[2] = 0.18f
            }
            AgentStatus.WORKING -> {
                outRgb[0] = 0.26f
                outRgb[1] = 0.90f
                outRgb[2] = 1.00f
            }
            AgentStatus.IDLE,
            AgentStatus.OFFLINE -> {
                outRgb[0] = 1.00f
                outRgb[1] = 0.84f
                outRgb[2] = 0.30f
            }
        }
    }
}

private interface BotStatusShaderBridge {
    val isAvailable: Boolean

    fun drawBotStatusSprite(
        drawScope: DrawScope,
        sheetBitmap: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        srcW: Int,
        srcH: Int,
        dstLeft: Float,
        dstTop: Float,
        dstW: Float,
        dstH: Float,
        flipX: Boolean,
        pixelSize: Float,
        timeSec: Float,
        pulseScale: Float,
        errorGlitch: Float,
        dissolveProgress: Float,
        highlightPulse: Float,
        outlineR: Float,
        outlineG: Float,
        outlineB: Float,
        isCrtBot: Float
    ): Boolean

    fun clearCaches()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslBotStatusShaderBackend : BotStatusShaderBridge {
    private val statusShader: RuntimeShader? = compile("bot_status_fx", HdShaderSources.BOT_STATUS_FX_AGSL)
    private val paint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
    }
    private val spriteMatrix = Matrix()
    private val shaderCache = IdentityHashMap<Bitmap, BitmapShader>()

    override val isAvailable: Boolean = statusShader != null

    override fun drawBotStatusSprite(
        drawScope: DrawScope,
        sheetBitmap: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        srcW: Int,
        srcH: Int,
        dstLeft: Float,
        dstTop: Float,
        dstW: Float,
        dstH: Float,
        flipX: Boolean,
        pixelSize: Float,
        timeSec: Float,
        pulseScale: Float,
        errorGlitch: Float,
        dissolveProgress: Float,
        highlightPulse: Float,
        outlineR: Float,
        outlineG: Float,
        outlineB: Float,
        isCrtBot: Float
    ): Boolean {
        val shader = statusShader ?: return false
        if (sheetBitmap.isRecycled || srcW <= 0 || srcH <= 0 || dstW <= 0.5f || dstH <= 0.5f) {
            return false
        }

        val bitmapShader = obtainNearestShader(sheetBitmap)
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
        bitmapShader.setLocalMatrix(spriteMatrix)

        val dstRight = dstLeft + dstW
        val dstBottom = dstTop + dstH
        val pad = maxOf(pixelSize, 1f)

        shader.setInputShader("iSprite", bitmapShader)
        shader.setFloatUniform("iDstRect", dstLeft, dstTop, dstRight, dstBottom)
        shader.setFloatUniform("iPixelSize", pad)
        shader.setFloatUniform("iTime", timeSec)
        shader.setFloatUniform("iPulseScale", pulseScale)
        shader.setFloatUniform("iErrorGlitch", errorGlitch)
        shader.setFloatUniform("iDissolveProgress", dissolveProgress)
        shader.setFloatUniform("iHighlightPulse", highlightPulse)
        shader.setFloatUniform("iOutlineColor", outlineR, outlineG, outlineB)
        shader.setFloatUniform("iIsCrtBot", isCrtBot)

        paint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(
            dstLeft - pad,
            dstTop - pad,
            dstRight + pad,
            dstBottom + pad,
            paint
        )
        return true
    }

    override fun clearCaches() {
        shaderCache.clear()
    }

    private fun obtainNearestShader(bitmap: Bitmap): BitmapShader {
        val existing = shaderCache[bitmap]
        if (existing != null) return existing
        if (shaderCache.size >= MAX_CACHED_SHADERS) {
            shaderCache.clear()
        }
        val created = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_NEAREST
        }
        shaderCache[bitmap] = created
        return created
    }

    private fun compile(name: String, source: String): RuntimeShader? {
        return try {
            RuntimeShader(source)
        } catch (error: RuntimeException) {
            SafeLogger.w(TAG, "Gagal kompilasi AGSL shader '$name', pakai fallback Canvas", error)
            null
        }
    }

    companion object {
        private const val TAG = "AgslBotStatusShader"
        private const val MAX_CACHED_SHADERS = 32
    }
}

/**
 * Perender efek status bot nol-alokasi 60 fps (`CRT glitch/scanline`, `spawn pixel dissolve`,
 * dan `1px outline pulse`) untuk API 33+ via AGSL serta fallback Canvas bersih pada API 29–32.
 */
class BotStatusEffectsRenderer(
    apiLevel: Int = Build.VERSION.SDK_INT
) {
    private val agslBridge: BotStatusShaderBridge? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            apiLevel >= Build.VERSION_CODES.TIRAMISU
        ) {
            val candidate = AgslBotStatusShaderBackend()
            if (candidate.isAvailable) candidate else null
        } else {
            null
        }

    private val scratchRgb = FloatArray(3)
    private val shadowColor = Color(0x7806070D)
    private val dissolveEdgeCyan = Color(0xFF42EBFF)
    private val dissolveEdgeGold = Color(0xFFFFD84C)
    private val scanlineColor = Color(0xFF0A0612)
    private val errorCrimsonTint = Color(0xFFE6253A)

    fun drawBotWithStatusFx(
        drawScope: DrawScope,
        loaded: LoadedCharacterAtlas,
        worldX: Float,
        worldY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        status: AgentStatus,
        skin: CharacterSkin,
        isHighlighted: Boolean,
        dissolveProgress: Float,
        reduceFlashing: Boolean,
        drawShadow: Boolean
    ) {
        val atlas = loaded.atlas
        val clip = atlas.animations[animName] ?: atlas.animations["idle"] ?: atlas.animations.values.firstOrNull()
        val frameIndex = if (clip != null) SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs) else 0
        val col = frameIndex % atlas.columns
        val row = frameIndex / atlas.columns
        val srcLeft = col * atlas.frameWidth
        val srcTop = row * atlas.frameHeight
        val srcW = atlas.frameWidth
        val srcH = atlas.frameHeight

        val anchorScreenX = ((worldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val anchorScreenY = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()
        val dstLeft = (anchorScreenX - atlas.anchor.x * worldScale).roundToInt().toFloat()
        val dstTop = (anchorScreenY - atlas.anchor.y * worldScale).roundToInt().toFloat()
        val dstW = (atlas.frameWidth * worldScale).roundToInt().coerceAtLeast(1).toFloat()
        val dstH = (atlas.frameHeight * worldScale).roundToInt().coerceAtLeast(1).toFloat()

        if (drawShadow) {
            val shadowW = (24f * worldScale).roundToInt().toFloat()
            val shadowH = (6f * worldScale).roundToInt().toFloat()
            drawScope.drawOval(
                color = shadowColor,
                topLeft = Offset(anchorScreenX - shadowW * 0.5f, anchorScreenY - shadowH * 0.4f),
                size = Size(shadowW, shadowH)
            )
        }

        val allowPulsing = !reduceFlashing
        val timeSec = (animElapsedMs % 600_000L) / 1000f
        val pulseScale = if (allowPulsing) 1f else 0f
        val errorGlitch = if (status == AgentStatus.ERROR) {
            if (allowPulsing) 1.0f else 0.45f
        } else {
            0f
        }
        val highlightPulse = BotStatusFxMath.computeHighlightPulse(
            elapsedMs = animElapsedMs,
            isHighlighted = isHighlighted,
            allowPulsing = allowPulsing
        )
        BotStatusFxMath.outlineColorRgb(status, scratchRgb)
        val isCrtBot = if (BotStatusFxMath.isCrtBotSkin(skin)) 1f else 0f
        val px = maxOf(1f, worldScale.roundToInt().toFloat())

        val handled = agslBridge?.drawBotStatusSprite(
            drawScope = drawScope,
            sheetBitmap = loaded.bodySheet.asAndroidBitmap(),
            srcLeft = srcLeft,
            srcTop = srcTop,
            srcW = srcW,
            srcH = srcH,
            dstLeft = dstLeft,
            dstTop = dstTop,
            dstW = dstW,
            dstH = dstH,
            flipX = !facingRight,
            pixelSize = px,
            timeSec = timeSec,
            pulseScale = pulseScale,
            errorGlitch = errorGlitch,
            dissolveProgress = dissolveProgress.coerceIn(0f, 1f),
            highlightPulse = highlightPulse,
            outlineR = scratchRgb[0],
            outlineG = scratchRgb[1],
            outlineB = scratchRgb[2],
            isCrtBot = isCrtBot
        ) == true

        if (!handled) {
            drawBotFallback(
                drawScope = drawScope,
                loaded = loaded,
                srcLeft = srcLeft,
                srcTop = srcTop,
                srcW = srcW,
                srcH = srcH,
                dstLeft = dstLeft,
                dstTop = dstTop,
                dstW = dstW,
                dstH = dstH,
                anchorScreenX = anchorScreenX,
                anchorScreenY = anchorScreenY,
                worldScale = worldScale,
                status = status,
                skin = skin,
                dissolveProgress = dissolveProgress.coerceIn(0f, 1f),
                highlightPulse = highlightPulse,
                outlineR = scratchRgb[0],
                outlineG = scratchRgb[1],
                outlineB = scratchRgb[2],
                animElapsedMs = animElapsedMs,
                allowPulsing = allowPulsing
            )
        }
    }

    private fun drawBotFallback(
        drawScope: DrawScope,
        loaded: LoadedCharacterAtlas,
        srcLeft: Int,
        srcTop: Int,
        srcW: Int,
        srcH: Int,
        dstLeft: Float,
        dstTop: Float,
        dstW: Float,
        dstH: Float,
        anchorScreenX: Float,
        anchorScreenY: Float,
        worldScale: Float,
        status: AgentStatus,
        skin: CharacterSkin,
        dissolveProgress: Float,
        highlightPulse: Float,
        outlineR: Float,
        outlineG: Float,
        outlineB: Float,
        animElapsedMs: Long,
        allowPulsing: Boolean
    ) {
        val px = maxOf(1f, worldScale.roundToInt().toFloat())
        val dstIntSize = IntSize(dstW.roundToInt().coerceAtLeast(1), dstH.roundToInt().coerceAtLeast(1))
        val srcOffset = IntOffset(srcLeft, srcTop)
        val srcSize = IntSize(srcW, srcH)

        // 1. Aura seleksi di bawah & sekitar tubuh bot (API 29-32 fallback).
        if (highlightPulse > 0.01f) {
            val ringCol = Color(red = outlineR, green = outlineG, blue = outlineB, alpha = 1f)
            val ringW = 30f * worldScale * (0.94f + 0.08f * highlightPulse)
            val ringH = 8f * worldScale
            drawScope.drawOval(
                color = ringCol,
                topLeft = Offset(anchorScreenX - ringW * 0.5f, anchorScreenY - ringH * 0.45f),
                size = Size(ringW, ringH),
                alpha = (0.30f + 0.35f * highlightPulse).coerceIn(0f, 0.70f),
                blendMode = BlendMode.Plus
            )
        }

        // 2. Gambar sprite bot (dengan klip bawah-ke-atas saat spawn dissolve berlangsung).
        val visibleTop = if (dissolveProgress < 0.995f) {
            dstTop + dstH * (1f - dissolveProgress)
        } else {
            dstTop
        }
        val sliceCount = if (status == AgentStatus.ERROR && allowPulsing) 4 else 1
        val sliceH = dstH / sliceCount.toFloat()
        val glitchTick = (animElapsedMs / 110L).toInt()
        val glitchMult = BotStatusFxMath.crtIntensityFor(skin)

        drawScope.clipRect(left = dstLeft - px * 4f, top = visibleTop, right = dstLeft + dstW + px * 4f, bottom = dstTop + dstH) {
            for (s in 0 until sliceCount) {
                val shiftX = if (status == AgentStatus.ERROR && allowPulsing && ((glitchTick + s * 3) % 5 == 0)) {
                    (if ((s and 1) == 0) 2.2f else -2.2f) * px * glitchMult
                } else {
                    0f
                }
                val sTop = dstTop + s * sliceH
                val sBottom = sTop + sliceH + 0.5f
                drawScope.clipRect(left = dstLeft - px * 4f, top = sTop, right = dstLeft + dstW + px * 4f, bottom = sBottom) {
                    drawScope.drawImage(
                        image = loaded.bodySheet,
                        srcOffset = srcOffset,
                        srcSize = srcSize,
                        dstOffset = IntOffset((dstLeft + shiftX).roundToInt(), dstTop.roundToInt()),
                        dstSize = dstIntSize,
                        filterQuality = FilterQuality.None
                    )
                }
            }

            // Garis scanline CRT & kilau crimson saat ERROR.
            if (status == AgentStatus.ERROR) {
                var sy = dstTop
                val stepY = maxOf(2f, px * 2f)
                while (sy < dstTop + dstH) {
                    drawScope.drawRect(
                        color = scanlineColor,
                        topLeft = Offset(dstLeft, sy),
                        size = Size(dstW, px * 0.65f),
                        alpha = 0.28f * glitchMult
                    )
                    sy += stepY
                }
                drawScope.drawRect(
                    color = errorCrimsonTint,
                    topLeft = Offset(dstLeft, dstTop),
                    size = Size(dstW, dstH),
                    alpha = 0.16f * glitchMult,
                    blendMode = BlendMode.Plus
                )
            }
        }

        // Pita tepi pendaran cyan-gold di garis batas pixel dissolve saat bot spawn.
        if (dissolveProgress < 0.995f) {
            drawScope.drawRect(
                color = if ((animElapsedMs / 90L) % 2L == 0L) dissolveEdgeCyan else dissolveEdgeGold,
                topLeft = Offset(dstLeft + px * 2f, visibleTop - px),
                size = Size((dstW - px * 4f).coerceAtLeast(px), maxOf(2f, px * 2f)),
                alpha = 0.78f,
                blendMode = BlendMode.Plus
            )
        }
    }

    fun clearCaches() {
        agslBridge?.clearCaches()
    }
}
