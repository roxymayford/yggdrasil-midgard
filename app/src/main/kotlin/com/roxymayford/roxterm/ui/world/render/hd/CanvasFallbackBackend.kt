package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.ui.world.render.TorchLightMath
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Backend HD Shader berbasis Canvas + bitmap *pre-baked* yang berjalan mulus 60 fps di seluruh
 * Android API 29–37 (termasuk perangkat API 29–32 tanpa dukungan AGSL `RuntimeShader`).
 *
 * Seluruh bitmap bloom, vignette, berkas god rays, dan kabut horizon dipanggang sekali saat
 * inisialisasi sehingga fase `onDraw` benar-benar **bebas alokasi objek**.
 */
class CanvasFallbackBackend {
    private val warmTorchBloom: ImageBitmap = buildRadialBloomBitmap(
        innerRgb = 0xFFE8A4,
        midRgb = 0xFF8C2A,
        outerRgb = 0xE6381C
    )
    private val heavenHolyBloom: ImageBitmap = buildRadialBloomBitmap(
        innerRgb = 0xFFFDF0,
        midRgb = 0xFFE58F,
        outerRgb = 0x7CEBFF
    )
    private val lavaEmberBloom: ImageBitmap = buildRadialBloomBitmap(
        innerRgb = 0xFFC25C,
        midRgb = 0xFF5A1A,
        outerRgb = 0xB81822
    )
    private val excaliburGoldBloom: ImageBitmap = buildRadialBloomBitmap(
        innerRgb = 0xFFFBE0,
        midRgb = 0xFFD24A,
        outerRgb = 0x62E6FF
    )
    private val demonCrimsonBloom: ImageBitmap = buildRadialBloomBitmap(
        innerRgb = 0xFF8A7A,
        midRgb = 0xE6253A,
        outerRgb = 0x7A0B2E
    )
    private val portalArcanaBloom: ImageBitmap = buildRadialBloomBitmap(
        innerRgb = 0xE5D4FF,
        midRgb = 0x9C63FF,
        outerRgb = 0x45B7FF
    )
    private val eyeGlintBloom: ImageBitmap = buildRadialBloomBitmap(
        innerRgb = 0xFFFFFF,
        midRgb = 0xFFE07D,
        outerRgb = 0xFF425A
    )

    private val vignetteBitmap: ImageBitmap = buildVignetteBitmap()
    private val godRayFanBitmap: ImageBitmap = buildGodRayFanBitmap()
    private val hellHazeBitmap: ImageBitmap = buildHorizontalHazeBitmap(rgb = 0xFF5428)
    private val earthWarmHazeBitmap: ImageBitmap = buildHorizontalHazeBitmap(rgb = 0xFFB068)
    private val earthCoolHazeBitmap: ImageBitmap = buildHorizontalHazeBitmap(rgb = 0x4B6CC4)
    private val heavenHazeBitmap: ImageBitmap = buildHorizontalHazeBitmap(rgb = 0xFFF1C6)

    /** Menggambar kabut jarak jauh parallax (*atmospheric depth haze*) di antara langit dan tile depan. */
    fun drawAtmosphericHaze(drawScope: DrawScope, ctx: HdFrameContext) {
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val hellEnd = ctx.hellSeamScreenX.coerceIn(0f, viewportW)
        val earthEnd = ctx.heavenSeamScreenX.coerceIn(hellEnd, viewportW)
        val pulse = 0.92f + 0.08f * ctx.pulseWave(periodMs = 6_400f)

        if (hellEnd > 1f) {
            drawHazeSpan(
                drawScope = drawScope,
                bitmap = hellHazeBitmap,
                leftPx = 0f,
                rightPx = hellEnd,
                viewportH = viewportH,
                alpha = (0.24f * pulse).coerceIn(0f, 0.30f)
            )
        }
        if (earthEnd > hellEnd + 1f) {
            val useWarm = ctx.sunsetFactor >= 0.15f || ctx.dawnFactor >= 0.15f
            val earthBitmap = if (useWarm) earthWarmHazeBitmap else earthCoolHazeBitmap
            val baseAlpha = when {
                ctx.sunsetFactor > 0.1f -> 0.14f + ctx.sunsetFactor * 0.12f
                ctx.dawnFactor > 0.1f -> 0.13f + ctx.dawnFactor * 0.11f
                ctx.nightFactor > 0.2f -> 0.12f + ctx.nightFactor * 0.08f
                else -> 0.08f
            }
            drawHazeSpan(
                drawScope = drawScope,
                bitmap = earthBitmap,
                leftPx = hellEnd,
                rightPx = earthEnd,
                viewportH = viewportH,
                alpha = (baseAlpha * pulse).coerceIn(0f, 0.28f)
            )
        }
        if (viewportW > earthEnd + 1f) {
            drawHazeSpan(
                drawScope = drawScope,
                bitmap = heavenHazeBitmap,
                leftPx = earthEnd,
                rightPx = viewportW,
                viewportH = viewportH,
                alpha = (0.22f * pulse).coerceIn(0f, 0.28f)
            )
        }
    }

    /** Menggambar berkas sinar matahari/bulan (*god rays*) memakai tekstur kipas *pre-baked*. */
    fun drawGodRays(drawScope: DrawScope, ctx: HdFrameContext) {
        val intensity = ctx.computeGodRayIntensity()
        if (intensity <= 0.02f) return

        val useMoon = ctx.currentZone == WorldZone.EARTH && ctx.sunElev <= 0.02f
        val originX = when (ctx.currentZone) {
            WorldZone.HEAVEN -> ctx.viewportW * 0.72f
            WorldZone.HELL -> ctx.viewportW * 0.24f
            WorldZone.EARTH -> if (useMoon) ctx.moonScreenX else ctx.sunScreenX
        }
        val originY = when (ctx.currentZone) {
            WorldZone.HEAVEN -> -ctx.viewportH * 0.08f
            WorldZone.HELL -> -ctx.viewportH * 0.05f
            WorldZone.EARTH -> if (useMoon) ctx.moonScreenY else ctx.sunScreenY
        }

        val pulse = 0.90f + 0.10f * ctx.pulseWave(periodMs = 5_200f)
        val fanRadius = maxOf(ctx.viewportW, ctx.viewportH) * 0.95f
        val left = (originX - fanRadius).roundToInt()
        val top = (originY - fanRadius * 0.22f).roundToInt()
        val width = (fanRadius * 2f).roundToInt().coerceAtLeast(1)
        val height = (fanRadius * 1.45f).roundToInt().coerceAtLeast(1)

        drawScope.drawImage(
            image = godRayFanBitmap,
            dstOffset = IntOffset(left, top),
            dstSize = IntSize(width, height),
            alpha = (intensity * pulse * 0.72f).coerceIn(0f, 0.36f),
            filterQuality = FilterQuality.Low,
            blendMode = BlendMode.Plus
        )
    }

    /** Menggambar seluruh pendaran selektif (*selective bloom*) menggunakan `BlendMode.Plus`. */
    fun drawSelectiveBloom(drawScope: DrawScope, ctx: HdFrameContext) {
        val count = ctx.bloomCount
        if (count <= 0) return

        val pulseBoost = if (ctx.features.allowPulsingEffects) {
            0.94f + 0.06f * ctx.pulseWave(periodMs = 2_400f)
        } else {
            1f
        }

        for (i in 0 until count) {
            val radius = ctx.bloomRadiusPx[i]
            val alpha = (ctx.bloomAlpha[i] * pulseBoost).coerceIn(0f, 1f)
            if (radius <= 1f || alpha <= 0.01f) continue

            val bmp = when (ctx.bloomKind[i]) {
                HdBloomKind.HEAVEN_HOLY -> heavenHolyBloom
                HdBloomKind.LAVA_EMBER -> lavaEmberBloom
                HdBloomKind.EXCALIBUR_GOLD -> excaliburGoldBloom
                HdBloomKind.DEMON_CRIMSON -> demonCrimsonBloom
                HdBloomKind.PORTAL_ARCANA -> portalArcanaBloom
                HdBloomKind.EYE_GLINT -> eyeGlintBloom
                else -> warmTorchBloom
            }
            val diameter = (radius * 2f).roundToInt().coerceAtLeast(2)
            val left = (ctx.bloomX[i] - radius).roundToInt()
            val top = (ctx.bloomY[i] - radius).roundToInt()
            drawScope.drawImage(
                image = bmp,
                dstOffset = IntOffset(left, top),
                dstSize = IntSize(diameter, diameter),
                alpha = alpha,
                filterQuality = FilterQuality.Low,
                blendMode = BlendMode.Plus
            )
        }
    }

    /** Menggambar grading warna waktu siang/sore/subuh/malam & vignette halus via Canvas fallback. */
    fun drawColorGradingAndVignette(drawScope: DrawScope, ctx: HdFrameContext) {
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        if (ctx.gradeAlpha > 0.005f) {
            drawScope.drawRect(
                color = Color(red = ctx.gradeR, green = ctx.gradeG, blue = ctx.gradeB, alpha = 1f),
                topLeft = Offset.Zero,
                size = Size(viewportW, viewportH),
                alpha = ctx.gradeAlpha,
                blendMode = BlendMode.SrcOver
            )
        }

        if (ctx.vignetteStrength > 0.01f) {
            drawScope.drawImage(
                image = vignetteBitmap,
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(viewportW.roundToInt().coerceAtLeast(1), viewportH.roundToInt().coerceAtLeast(1)),
                alpha = ctx.vignetteStrength.coerceIn(0f, 0.34f),
                filterQuality = FilterQuality.Low,
                blendMode = BlendMode.SrcOver
            )
        }
    }

    private fun drawHazeSpan(
        drawScope: DrawScope,
        bitmap: ImageBitmap,
        leftPx: Float,
        rightPx: Float,
        viewportH: Float,
        alpha: Float
    ) {
        if (rightPx <= leftPx + 1f || alpha <= 0.01f) return
        val topPx = (viewportH * 0.22f).roundToInt()
        val heightPx = (viewportH * 0.62f).roundToInt().coerceAtLeast(1)
        val leftInt = leftPx.roundToInt()
        val widthInt = (rightPx - leftPx).roundToInt().coerceAtLeast(1)
        drawScope.clipRect(left = leftPx, top = 0f, right = rightPx, bottom = viewportH) {
            drawScope.drawImage(
                image = bitmap,
                dstOffset = IntOffset(leftInt, topPx),
                dstSize = IntSize(widthInt, heightPx),
                alpha = alpha,
                filterQuality = FilterQuality.Low,
                blendMode = BlendMode.SrcOver
            )
        }
    }

    private fun buildRadialBloomBitmap(
        innerRgb: Int,
        midRgb: Int,
        outerRgb: Int
    ): ImageBitmap {
        val size = BLOOM_BITMAP_SIZE
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val center = (size - 1) * 0.5f
        val invRadius = 1f / center

        for (y in 0 until size) {
            val dy = (y - center) * invRadius
            val rowOffset = y * size
            for (x in 0 until size) {
                val dx = (x - center) * invRadius
                val dist = sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                pixels[rowOffset + x] = sampleRadialBloomArgb(
                    distNorm = dist,
                    ditherOffset = TorchLightMath.bayerDitherOffset(x, y),
                    innerRgb = innerRgb,
                    midRgb = midRgb,
                    outerRgb = outerRgb
                )
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return bmp.asImageBitmap()
    }

    private fun sampleRadialBloomArgb(
        distNorm: Float,
        ditherOffset: Float,
        innerRgb: Int,
        midRgb: Int,
        outerRgb: Int
    ): Int {
        if (distNorm >= 1f) return 0
        val sm = smoothstep(0f, 1f, 1f - distNorm)
        val core = exp((-14.0 * distNorm * distNorm)).toFloat() * sm
        val halo = exp((-3.2 * distNorm * distNorm)).toFloat() * sm
        val alpha = (0.52f * core + 0.42f * halo).coerceIn(0f, 1f)
        val a = (alpha * 255f + ditherOffset).roundToInt().coerceIn(0, 255)
        if (a <= 0) return 0

        val fromRgb: Int
        val toRgb: Int
        val frac: Float
        if (distNorm <= 0.30f) {
            fromRgb = innerRgb
            toRgb = midRgb
            frac = (distNorm / 0.30f).coerceIn(0f, 1f)
        } else {
            fromRgb = midRgb
            toRgb = outerRgb
            frac = ((distNorm - 0.30f) / 0.70f).coerceIn(0f, 1f)
        }
        val r0 = (fromRgb ushr 16) and 0xFF
        val g0 = (fromRgb ushr 8) and 0xFF
        val b0 = fromRgb and 0xFF
        val r1 = (toRgb ushr 16) and 0xFF
        val g1 = (toRgb ushr 8) and 0xFF
        val b1 = toRgb and 0xFF
        val r = (r0 + (r1 - r0) * frac + ditherOffset).roundToInt().coerceIn(0, 255)
        val g = (g0 + (g1 - g0) * frac + ditherOffset).roundToInt().coerceIn(0, 255)
        val b = (b0 + (b1 - b0) * frac + ditherOffset).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun buildVignetteBitmap(): ImageBitmap {
        val size = VIGNETTE_BITMAP_SIZE
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val invSize = 1f / (size - 1).toFloat()

        for (y in 0 until size) {
            val v = (y * invSize - 0.5f) * 2.08f
            val rowOffset = y * size
            for (x in 0 until size) {
                val u = (x * invSize - 0.5f) * 2.24f
                val dist = sqrt((u * u + v * v).toDouble()).toFloat()
                val edge = smoothstep(0.72f, 1.52f, dist)
                val alpha = (edge * 255f).roundToInt().coerceIn(0, 255)
                // Warna sudut gelap bernuansa ungu obsidian halus.
                pixels[rowOffset + x] = (alpha shl 24) or 0x0A0614
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return bmp.asImageBitmap()
    }

    private fun buildGodRayFanBitmap(): ImageBitmap {
        val size = GOD_RAY_BITMAP_SIZE
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val originX = size * 0.5f
        val originY = size * 0.14f
        val maxDist = size * 0.88f

        for (y in 0 until size) {
            val dy = y - originY
            val rowOffset = y * size
            for (x in 0 until size) {
                val dx = x - originX
                val dist = sqrt((dx * dx + dy * dy).toDouble()).toFloat() / maxDist
                if (dist >= 1f || dy < -size * 0.05f) {
                    pixels[rowOffset + x] = 0
                    continue
                }
                val angle = atan2(dy.toDouble(), dx.toDouble()).toFloat()
                val shaft1 = (sin(angle * 7.0) * 0.5 + 0.5).toFloat()
                val shaft2 = (cos(angle * 13.0 + 0.9) * 0.5 + 0.5).toFloat()
                val shafts = (shaft1 * 0.6f + shaft2 * 0.4f).toDouble().pow(2.0).toFloat()
                val radial = exp((-dist * 2.35f).toDouble()).toFloat() * smoothstep(0.02f, 0.14f, dist)
                val edgeFade = 1f - smoothstep(0.72f, 1f, dist)
                val downward = smoothstep(-0.2f, 0.5f, sin(angle.toDouble()).toFloat())
                val a = (shafts * radial * edgeFade * downward * 235f).roundToInt().coerceIn(0, 255)
                pixels[rowOffset + x] = (a shl 24) or 0xFFF2C8
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return bmp.asImageBitmap()
    }

    private fun buildHorizontalHazeBitmap(rgb: Int): ImageBitmap {
        val w = 8
        val h = 64
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        val invH = 1f / (h - 1).toFloat()
        for (y in 0 until h) {
            val t = y * invH
            // Bentuk lonceng halus (0 di atas, puncak di tengah-bawah, 0 di bawah).
            val bell = sin((t * PI)).toFloat().toDouble().pow(1.4).toFloat()
            val alpha = (bell * 255f).roundToInt().coerceIn(0, 255)
            val argb = (alpha shl 24) or (rgb and 0xFFFFFF)
            val rowOffset = y * w
            for (x in 0 until w) {
                pixels[rowOffset + x] = argb
            }
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp.asImageBitmap()
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    companion object {
        private const val BLOOM_BITMAP_SIZE = 96
        private const val VIGNETTE_BITMAP_SIZE = 96
        private const val GOD_RAY_BITMAP_SIZE = 128
    }
}
