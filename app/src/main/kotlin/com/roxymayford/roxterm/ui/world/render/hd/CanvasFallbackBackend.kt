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
    private val hellHazeBitmap: ImageBitmap = buildParallaxFogWispBitmap(rgb = 0x1E345E, seed = 11)
    private val hellEmberHazeBitmap: ImageBitmap = buildParallaxFogWispBitmap(rgb = 0x628CE0, seed = 23)
    private val earthWarmHazeBitmap: ImageBitmap = buildParallaxFogWispBitmap(rgb = 0xFFB068, seed = 37)
    private val earthCoolHazeBitmap: ImageBitmap = buildParallaxFogWispBitmap(rgb = 0x4B6CC4, seed = 53)
    private val earthNightHazeBitmap: ImageBitmap = buildParallaxFogWispBitmap(rgb = 0x0C1536, seed = 59)
    private val heavenHazeBitmap: ImageBitmap = buildParallaxFogWispBitmap(rgb = 0xFFF1C6, seed = 71)
    private val lensDropDayColor = Color(0xFFD2F0FF)
    private val lensDropNightColor = Color(0xFF94C2FA)

    /** Menggambar kabut volumetrik berlapis parallax (*volumetric parallax fog*) untuk API 29–32 & fallback. */
    fun drawAtmosphericHaze(drawScope: DrawScope, ctx: HdFrameContext) {
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val hellEnd = ctx.hellSeamScreenX.coerceIn(0f, viewportW)
        val earthEnd = ctx.heavenSeamScreenX.coerceIn(hellEnd, viewportW)
        val isExtremeOrMax = ctx.features.effectiveLevel.isExtremeOrMax
        val layerCount = ctx.features.volumetricFogLayers.coerceIn(1, 3)

        if (hellEnd > 1f) {
            val hellDensity = VolumetricFogMath.computeHellFogDensity(isExtremeOrMax)
            drawParallaxFogZoneLayers(
                drawScope = drawScope,
                ctx = ctx,
                bitmap = hellHazeBitmap,
                leftPx = 0f,
                rightPx = hellEnd,
                baseAlpha = hellDensity,
                layerCount = layerCount,
                blendMode = BlendMode.SrcOver
            )
            // Lapisan underglow bara hangat di Neraka bagian bawah.
            drawParallaxFogZoneLayers(
                drawScope = drawScope,
                ctx = ctx,
                bitmap = hellEmberHazeBitmap,
                leftPx = 0f,
                rightPx = hellEnd,
                baseAlpha = (hellDensity * 0.48f).coerceIn(0f, 0.16f),
                layerCount = 1,
                blendMode = BlendMode.Plus
            )
        }
        if (earthEnd > hellEnd + 1f) {
            val useWarm = ctx.sunsetFactor >= 0.15f || ctx.dawnFactor >= 0.15f
            val earthBitmap = when {
                useWarm -> earthWarmHazeBitmap
                ctx.nightFactor > 0.20f -> earthNightHazeBitmap
                else -> earthCoolHazeBitmap
            }
            val earthDensity = VolumetricFogMath.computeEarthFogDensity(
                dawnFactor = ctx.dawnFactor,
                sunsetFactor = ctx.sunsetFactor,
                nightFactor = ctx.nightFactor,
                rainIntensity = ctx.weatherRainIntensity,
                dawnFogIntensity = ctx.weatherDawnFogIntensity,
                isExtremeOrMax = isExtremeOrMax
            )
            drawParallaxFogZoneLayers(
                drawScope = drawScope,
                ctx = ctx,
                bitmap = earthBitmap,
                leftPx = hellEnd,
                rightPx = earthEnd,
                baseAlpha = earthDensity,
                layerCount = layerCount,
                blendMode = BlendMode.SrcOver
            )
        }
        if (viewportW > earthEnd + 1f) {
            val heavenDensity = VolumetricFogMath.computeHeavenFogDensity(isExtremeOrMax)
            drawParallaxFogZoneLayers(
                drawScope = drawScope,
                ctx = ctx,
                bitmap = heavenHazeBitmap,
                leftPx = earthEnd,
                rightPx = viewportW,
                baseAlpha = heavenDensity,
                layerCount = layerCount,
                blendMode = BlendMode.SrcOver
            )
        }
    }

    /** Menggambar kabut lantai rendah foreground (1.12x parallax) untuk API 29–32 & fallback. */
    fun drawForegroundVolumetricMist(drawScope: DrawScope, ctx: HdFrameContext) {
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val hellEnd = ctx.hellSeamScreenX.coerceIn(0f, viewportW)
        val earthEnd = ctx.heavenSeamScreenX.coerceIn(hellEnd, viewportW)
        val topPx = (ctx.groundSurfaceScreenY - 78f * ctx.worldScale).coerceIn(0f, viewportH)
        val bottomPx = (ctx.groundSurfaceScreenY + 26f * ctx.worldScale).coerceIn(topPx, viewportH)
        val heightPx = (bottomPx - topPx).roundToInt()
        if (heightPx <= 2) return

        if (hellEnd > 1f) {
            val hellMistAlpha = VolumetricFogMath.computeForegroundMistDensity(
                zone = WorldZone.HELL,
                dawnFactor = ctx.dawnFactor,
                nightFactor = ctx.nightFactor,
                rainIntensity = ctx.weatherRainIntensity,
                dawnFogIntensity = ctx.weatherDawnFogIntensity
            )
            drawTiledFogSpan(
                drawScope = drawScope,
                ctx = ctx,
                bitmap = hellEmberHazeBitmap,
                leftPx = 0f,
                rightPx = hellEnd,
                topPx = topPx.roundToInt(),
                heightPx = heightPx,
                parallaxFactor = VolumetricFogMath.PARALLAX_FOREGROUND,
                driftSpeedWorldPerSec = 13.5f,
                alpha = hellMistAlpha * 0.85f,
                blendMode = BlendMode.Plus
            )
        }
        if (earthEnd > hellEnd + 1f) {
            val useWarm = ctx.sunsetFactor >= 0.15f || ctx.dawnFactor >= 0.15f
            val earthBitmap = when {
                useWarm -> earthWarmHazeBitmap
                ctx.nightFactor > 0.20f -> earthNightHazeBitmap
                else -> earthCoolHazeBitmap
            }
            val earthMistAlpha = VolumetricFogMath.computeForegroundMistDensity(
                zone = WorldZone.EARTH,
                dawnFactor = ctx.dawnFactor,
                nightFactor = ctx.nightFactor,
                rainIntensity = ctx.weatherRainIntensity,
                dawnFogIntensity = ctx.weatherDawnFogIntensity
            )
            drawTiledFogSpan(
                drawScope = drawScope,
                ctx = ctx,
                bitmap = earthBitmap,
                leftPx = hellEnd,
                rightPx = earthEnd,
                topPx = topPx.roundToInt(),
                heightPx = heightPx,
                parallaxFactor = VolumetricFogMath.PARALLAX_FOREGROUND,
                driftSpeedWorldPerSec = 13.5f,
                alpha = earthMistAlpha,
                blendMode = BlendMode.SrcOver
            )
        }
        if (viewportW > earthEnd + 1f) {
            val heavenMistAlpha = VolumetricFogMath.computeForegroundMistDensity(
                zone = WorldZone.HEAVEN,
                dawnFactor = ctx.dawnFactor,
                nightFactor = ctx.nightFactor,
                rainIntensity = ctx.weatherRainIntensity,
                dawnFogIntensity = ctx.weatherDawnFogIntensity
            )
            drawTiledFogSpan(
                drawScope = drawScope,
                ctx = ctx,
                bitmap = heavenHazeBitmap,
                leftPx = earthEnd,
                rightPx = viewportW,
                topPx = topPx.roundToInt(),
                heightPx = heightPx,
                parallaxFactor = VolumetricFogMath.PARALLAX_FOREGROUND,
                driftSpeedWorldPerSec = 11.5f,
                alpha = heavenMistAlpha,
                blendMode = BlendMode.SrcOver
            )
        }
    }

    /** Fallback API 29–32: menggambar 12 tetesan hujan pada bingkai tepi lensa kamera (0 alokasi). */
    fun drawLensRaindrops(drawScope: DrawScope, ctx: HdFrameContext) {
        val rain = ctx.weatherRainIntensity
        if (rain <= 0.08f) return
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val timeSec = if (ctx.features.allowPulsingEffects) (ctx.elapsedMs % 600_000L) / 1000f else 0f
        val dropCol = if (ctx.nightFactor > 0.45f) lensDropNightColor else lensDropDayColor
        val baseAlpha = (rain * 0.28f).coerceIn(0f, 0.30f)

        for (i in 0 until 12) {
            val isLeft = (i and 1) == 0
            val bandX = if (isLeft) {
                0.03f + ((i * 37) % 13) * 0.011f
            } else {
                0.83f + ((i * 29) % 13) * 0.011f
            }
            val speed = 0.06f + (i % 4) * 0.025f
            val fracY = ((i * 0.19f + timeSec * speed) % 0.88f) + 0.05f
            val cx = viewportW * bandX
            val cy = viewportH * fracY
            val radX = 3.2f + (i % 3) * 1.4f
            val radY = radX * 1.45f

            drawScope.drawOval(
                color = dropCol,
                topLeft = Offset(cx - radX, cy - radY),
                size = Size(radX * 2f, radY * 2f),
                alpha = baseAlpha
            )
            drawScope.drawRect(
                color = Color.White,
                topLeft = Offset(cx - radX * 0.45f, cy - radY * 0.52f),
                size = Size(radX * 0.55f, radX * 0.55f),
                alpha = (baseAlpha * 1.25f).coerceIn(0f, 0.36f),
                blendMode = BlendMode.Plus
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
                alpha = ctx.vignetteStrength.coerceIn(0f, 0.42f),
                filterQuality = FilterQuality.Low,
                blendMode = BlendMode.SrcOver
            )
        }
    }

    private fun drawParallaxFogZoneLayers(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        bitmap: ImageBitmap,
        leftPx: Float,
        rightPx: Float,
        baseAlpha: Float,
        layerCount: Int,
        blendMode: BlendMode
    ) {
        if (rightPx <= leftPx + 1f || baseAlpha <= 0.01f) return
        val viewportH = ctx.viewportH
        for (layer in 0 until layerCount) {
            val parallax = VolumetricFogMath.layerParallaxFactor(layer)
            val topFrac = when (layer) {
                0 -> 0.16f
                1 -> 0.28f
                else -> 0.44f
            }
            val heightFrac = when (layer) {
                0 -> 0.56f
                1 -> 0.50f
                else -> 0.44f
            }
            val layerWeight = when (layer) {
                0 -> 0.46f
                1 -> 0.52f
                else -> 0.44f
            }
            val driftSpeed = when (layer) {
                0 -> 3.8f
                1 -> -6.4f
                else -> 10.2f
            }
            drawTiledFogSpan(
                drawScope = drawScope,
                ctx = ctx,
                bitmap = bitmap,
                leftPx = leftPx,
                rightPx = rightPx,
                topPx = (viewportH * topFrac).roundToInt(),
                heightPx = (viewportH * heightFrac).roundToInt().coerceAtLeast(1),
                parallaxFactor = parallax,
                driftSpeedWorldPerSec = driftSpeed,
                alpha = (baseAlpha * layerWeight).coerceIn(0f, 0.24f),
                blendMode = blendMode
            )
        }
    }

    private fun drawTiledFogSpan(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        bitmap: ImageBitmap,
        leftPx: Float,
        rightPx: Float,
        topPx: Int,
        heightPx: Int,
        parallaxFactor: Float,
        driftSpeedWorldPerSec: Float,
        alpha: Float,
        blendMode: BlendMode
    ) {
        if (rightPx <= leftPx + 1f || alpha <= 0.01f || heightPx <= 1) return
        val scale = ctx.worldScale.coerceAtLeast(1f)
        val tileWorldW = FOG_TILE_WORLD_W
        val tileScreenW = (tileWorldW * scale).roundToInt().coerceAtLeast(32)
        val timeSec = (ctx.elapsedMs % 600_000L) / 1000f
        val offsetWorld = VolumetricFogMath.computeParallaxOffsetWorld(
            cameraOriginX = ctx.cameraOriginX,
            parallaxFactor = parallaxFactor,
            timeSec = timeSec,
            driftSpeedWorldPerSec = driftSpeedWorldPerSec,
            allowPulsing = ctx.features.allowPulsingEffects,
            tileWidthWorld = tileWorldW
        )
        val offsetPx = (offsetWorld * scale).roundToInt()

        drawScope.clipRect(left = leftPx, top = 0f, right = rightPx, bottom = ctx.viewportH) {
            var drawX = leftPx.roundToInt() - offsetPx
            val endX = rightPx.roundToInt()
            while (drawX < endX) {
                drawScope.drawImage(
                    image = bitmap,
                    dstOffset = IntOffset(drawX, topPx),
                    dstSize = IntSize(tileScreenW, heightPx),
                    alpha = alpha,
                    filterQuality = FilterQuality.Low,
                    blendMode = blendMode
                )
                drawX += tileScreenW
            }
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

    private fun buildParallaxFogWispBitmap(rgb: Int, seed: Int): ImageBitmap {
        val w = FOG_BITMAP_W
        val h = FOG_BITMAP_H
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        val invH = 1f / (h - 1).toFloat()
        val seedPhase = seed * 0.73
        for (y in 0 until h) {
            val tY = y * invH
            val bell = sin(tY * PI).toFloat().toDouble().pow(1.45).toFloat()
            val rowOffset = y * w
            for (x in 0 until w) {
                val ax = (2.0 * PI * x) / w.toDouble()
                val w1 = sin(ax + seedPhase + tY * 2.2) * 0.5 + 0.5
                val w2 = cos(ax * 2.0 - tY * 3.6 + seedPhase * 1.6) * 0.5 + 0.5
                val w3 = sin(ax * 3.0 + tY * 5.0 - seedPhase * 0.8) * 0.5 + 0.5
                val wisp = (w1 * 0.50 + w2 * 0.34 + w3 * 0.16).toFloat()
                val alpha = (bell * (0.42f + 0.58f * wisp) * 255f).roundToInt().coerceIn(0, 255)
                pixels[rowOffset + x] = (alpha shl 24) or (rgb and 0xFFFFFF)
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
        private const val FOG_BITMAP_W = 128
        private const val FOG_BITMAP_H = 64
        private const val FOG_TILE_WORLD_W = 240f
    }
}
