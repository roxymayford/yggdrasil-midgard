package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode as AndroidBlendMode
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import kotlin.math.roundToInt
import kotlin.math.sin

private interface DemonSwordGlowBridge {
    val isAvailable: Boolean

    fun drawBladeGlow(
        drawScope: DrawScope,
        spriteBitmap: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        srcW: Int,
        srcH: Int,
        dstLeft: Float,
        dstTop: Float,
        dstW: Float,
        dstH: Float,
        facingRight: Boolean,
        timeSec: Float,
        strength: Float,
        allowPulse: Boolean
    ): Boolean

    fun clearCaches()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslDemonSwordGlowBackend : DemonSwordGlowBridge {
    private val runtimeShader: RuntimeShader? = try {
        RuntimeShader(HdShaderSources.DEMON_SWORD_GLOW_AGSL)
    } catch (error: RuntimeException) {
        SafeLogger.w(TAG, "Gagal kompilasi AGSL DEMON_SWORD_GLOW_AGSL, fallback ke Canvas", error)
        null
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        blendMode = AndroidBlendMode.PLUS
    }
    private var cachedBitmap: Bitmap? = null
    private var cachedBitmapShader: BitmapShader? = null

    override val isAvailable: Boolean = runtimeShader != null

    override fun drawBladeGlow(
        drawScope: DrawScope,
        spriteBitmap: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        srcW: Int,
        srcH: Int,
        dstLeft: Float,
        dstTop: Float,
        dstW: Float,
        dstH: Float,
        facingRight: Boolean,
        timeSec: Float,
        strength: Float,
        allowPulse: Boolean
    ): Boolean {
        val shader = runtimeShader ?: return false
        if (spriteBitmap.isRecycled || srcW <= 0 || srcH <= 0 || strength <= 0.01f) return false

        // Batasi area gambar ketat ke sub-kotak bilah Demon Sword saja agar biaya fill-rate mendekati 0.
        val scaleX = dstW / srcW.toFloat()
        val scaleY = dstH / srcH.toFloat()
        val bladeLeft = if (facingRight) dstLeft + 4f * scaleX else dstLeft + (srcW - 68f) * scaleX
        val bladeRight = if (facingRight) dstLeft + 68f * scaleX else dstLeft + (srcW - 4f) * scaleX
        val bladeTop = dstTop + 80f * scaleY
        val bladeBottom = dstTop + 125f * scaleY
        val left = bladeLeft.coerceIn(0f, drawScope.size.width)
        val top = bladeTop.coerceIn(0f, drawScope.size.height)
        val right = bladeRight.coerceIn(0f, drawScope.size.width)
        val bottom = bladeBottom.coerceIn(0f, drawScope.size.height)
        if (right <= left + 0.5f || bottom <= top + 0.5f) return true

        val spriteShader = obtainNearestShader(spriteBitmap)
        shader.setInputShader("iSprite", spriteShader)
        shader.setFloatUniform("iSrcRect", srcLeft.toFloat(), srcTop.toFloat(), srcW.toFloat(), srcH.toFloat())
        shader.setFloatUniform("iDstRect", dstLeft, dstTop, dstW, dstH)
        shader.setFloatUniform(
            "iGlowParams",
            if (facingRight) 1f else -1f,
            timeSec,
            strength,
            if (allowPulse) 1f else 0f
        )
        paint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(left, top, right, bottom, paint)
        return true
    }

    override fun clearCaches() {
        cachedBitmap = null
        cachedBitmapShader = null
    }

    private fun obtainNearestShader(bitmap: Bitmap): BitmapShader {
        val existing = cachedBitmapShader
        if (existing != null && cachedBitmap === bitmap) {
            return existing
        }
        val created = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_NEAREST
        }
        cachedBitmap = bitmap
        cachedBitmapShader = created
        return created
    }

    companion object {
        private const val TAG = "AgslDemonSwordGlow"
    }
}

/**
 * Perender pendaran bilah **Demon Sword** sejati (mengikuti kontur piksel bilah api secara tepat,
 * nol bola/lingkaran cahaya bulat, 0 alokasi di jalur 60 Hz).
 *
 * - API 33+: memakai shader AGSL `DEMON_SWORD_GLOW_AGSL` (inti pijar magma + aura 2-cincin memeluk bilah).
 * - API 29–32: mengekstrak mask piksel bilah magma 1 kali (di-cache) lalu merender inti + halo bilah
 *   dengan `BlendMode.Plus` mengikuti animasi, arah hadap, dan squash karakter.
 */
class DemonSwordGlowRenderer(
    apiLevel: Int = Build.VERSION.SDK_INT
) {
    private val agslBridge: DemonSwordGlowBridge? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            apiLevel >= Build.VERSION_CODES.TIRAMISU
        ) {
            val candidate = AgslDemonSwordGlowBackend()
            if (candidate.isAvailable) candidate else null
        } else {
            null
        }

    private var fallbackSourceBitmap: Bitmap? = null
    private var fallbackEmissiveSheet: ImageBitmap? = null

    fun clearCaches() {
        agslBridge?.clearCaches()
        fallbackSourceBitmap = null
        fallbackEmissiveSheet = null
    }

    fun drawDemonSwordGlow(
        drawScope: DrawScope,
        devilAtlas: LoadedCharacterAtlas,
        worldX: Float,
        worldY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        squashScaleX: Float,
        squashScaleY: Float,
        nightFactor: Float,
        isHellZone: Boolean,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val atlas = devilAtlas.atlas
        val clip = atlas.animations[animName]
            ?: atlas.animations["idle"]
            ?: atlas.animations.values.firstOrNull()
        val frameIndex = if (clip != null) {
            SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs)
        } else {
            0
        }
        val col = frameIndex % atlas.columns
        val row = frameIndex / atlas.columns
        val srcLeft = col * atlas.frameWidth
        val srcTop = row * atlas.frameHeight

        val anchorScreenX = ((worldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val anchorScreenY = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()
        val scaledW = (atlas.frameWidth * worldScale * squashScaleX).coerceAtLeast(1f)
        val scaledH = (atlas.frameHeight * worldScale * squashScaleY).coerceAtLeast(1f)
        val dstLeft = if (facingRight) {
            anchorScreenX - atlas.anchor.x * worldScale * squashScaleX
        } else {
            anchorScreenX - (atlas.frameWidth - atlas.anchor.x) * worldScale * squashScaleX
        }
        val dstTop = anchorScreenY - atlas.anchor.y * worldScale * squashScaleY
        if (dstLeft + scaledW < 0f || dstLeft > drawScope.size.width ||
            dstTop + scaledH < 0f || dstTop > drawScope.size.height
        ) {
            return
        }

        // Siang hari: pendaran magma tipis elegan; malam & Neraka: menyala terang menembus gelap!
        val strength = when {
            isHellZone -> 0.96f
            else -> (0.48f + 0.54f * nightFactor.coerceIn(0f, 1f)).coerceIn(0.46f, 1.04f)
        }
        val bitmap = devilAtlas.bodySheet.asAndroidBitmap()
        val timeSec = (elapsedMs % 3_600_000L) / 1000f

        val bridge = agslBridge
        if (bridge != null) {
            val drawn = bridge.drawBladeGlow(
                drawScope = drawScope,
                spriteBitmap = bitmap,
                srcLeft = srcLeft,
                srcTop = srcTop,
                srcW = atlas.frameWidth,
                srcH = atlas.frameHeight,
                dstLeft = dstLeft,
                dstTop = dstTop,
                dstW = scaledW,
                dstH = scaledH,
                facingRight = facingRight,
                timeSec = timeSec,
                strength = strength,
                allowPulse = !reduceFlashing
            )
            if (drawn) return
        }

        // Fallback API 29–32: gambar sheet mask bilah Demon Sword yang sudah di-cache dengan BlendMode.Plus.
        val emissive = obtainFallbackEmissiveSheet(bitmap, atlas.frameWidth, atlas.frameHeight) ?: return
        val pulse = if (reduceFlashing) {
            1f
        } else {
            0.90f + 0.10f * sin(timeSec * 4.2f)
        }
        val flipX = if (facingRight) 1f else -1f
        val baseDstLeft = (anchorScreenX - atlas.anchor.x * worldScale).roundToInt()
        val baseDstTop = (anchorScreenY - atlas.anchor.y * worldScale).roundToInt()
        val baseDstW = (atlas.frameWidth * worldScale).roundToInt().coerceAtLeast(1)
        val baseDstH = (atlas.frameHeight * worldScale).roundToInt().coerceAtLeast(1)
        val srcOffset = IntOffset(srcLeft, srcTop)
        val srcSize = IntSize(atlas.frameWidth, atlas.frameHeight)

        drawScope.withTransform({
            scale(
                scaleX = flipX * squashScaleX,
                scaleY = squashScaleY,
                pivot = Offset(anchorScreenX, anchorScreenY)
            )
        }) {
            // Lapis aura rapat 1 piksel di sekeliling bilah.
            val haloExpand = (1.5f * worldScale).roundToInt().coerceAtLeast(1)
            drawImage(
                image = emissive,
                srcOffset = srcOffset,
                srcSize = srcSize,
                dstOffset = IntOffset(baseDstLeft - haloExpand, baseDstTop - haloExpand),
                dstSize = IntSize(baseDstW + haloExpand * 2, baseDstH + haloExpand * 2),
                alpha = (0.52f * strength * pulse).coerceIn(0f, 0.85f),
                filterQuality = FilterQuality.Low,
                blendMode = BlendMode.Plus
            )
            // Lapis inti magma tajam tepat di piksel Demon Sword.
            drawImage(
                image = emissive,
                srcOffset = srcOffset,
                srcSize = srcSize,
                dstOffset = IntOffset(baseDstLeft, baseDstTop),
                dstSize = IntSize(baseDstW, baseDstH),
                alpha = (0.90f * strength * pulse).coerceIn(0f, 1f),
                filterQuality = FilterQuality.None,
                blendMode = BlendMode.Plus
            )
        }
    }

    private fun obtainFallbackEmissiveSheet(
        source: Bitmap,
        frameW: Int,
        frameH: Int
    ): ImageBitmap? {
        if (source.isRecycled || frameW <= 0 || frameH <= 0) return null
        val cached = fallbackEmissiveSheet
        if (cached != null && fallbackSourceBitmap === source) {
            return cached
        }
        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        val outPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        for (y in 0 until h) {
            val ly = y % frameH
            if (ly !in 89..119) continue
            val rowOff = y * w
            for (x in 0 until w) {
                val lx = x % frameW
                if (lx !in 12..60) continue
                val argb = srcPixels[rowOff + x]
                val a = AndroidColor.alpha(argb)
                if (a < 115) continue
                val r = AndroidColor.red(argb)
                val g = AndroidColor.green(argb)
                val b = AndroidColor.blue(argb)
                val isLava = r >= 224 && g in 71..133 && b <= 51
                val isCrimson = r >= 143 && g <= 51 && b <= 71 && (r - g) >= 107
                val isEmberLow = ly >= 96 && r >= 235 && g in 134..179 && b <= 61
                if (isLava || isEmberLow) {
                    outPixels[rowOff + x] = AndroidColor.argb(245, 255, 168, 56)
                } else if (isCrimson) {
                    outPixels[rowOff + x] = AndroidColor.argb(175, 245, 52, 48)
                }
            }
        }
        val outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        outBmp.setPixels(outPixels, 0, w, 0, 0, w, h)
        val img = outBmp.asImageBitmap()
        fallbackSourceBitmap = source
        fallbackEmissiveSheet = img
        return img
    }
}
