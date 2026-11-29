package com.roxymayford.roxterm.ui.world.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.ZoneBounds
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Perender latar belakang parallax 3 lapis (`sky 0x`, `far 0.2x`, `near 0.5x`) untuk tiga zona
 * (*Neraka · Bumi · Surga*) dengan transisi *ordered Bayer 8×8 dither*, pembulatan piksel integer,
 * dan nol alokasi objek memori pada jalur 60 fps.
 */
object ParallaxBackgroundRenderer {

    private const val BG_WORLD_TOP_Y = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE - 264f
    private const val MASK_SLICE_TOP_PX = 1

    private val hellZenithColor = Color(0xFF120D18)
    private val earthZenithColor = Color(0xFF265BB8)
    private val heavenZenithColor = Color(0xFF54A8FF)

    private val hellFallbackMid = Color(0xFF261728)
    private val earthFallbackMid = Color(0xFF6AC0EE)
    private val heavenFallbackMid = Color(0xFF9ADBF8)

    private val bedrockBottomColor = Color(0xFF120D18)

    /**
     * Menggambar seluruh lapisan parallax untuk zona yang terlihat di viewport serta transisi batas zona.
     */
    fun draw(
        drawScope: DrawScope,
        backgrounds: LoadedBackgroundAtlas?,
        zoneBounds: ZoneBounds,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        if (viewportW <= 1f || viewportH <= 1f) return

        val hellSeamScreenX = ((zoneBounds.hellEndWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val heavenSeamScreenX = ((zoneBounds.heavenStartWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()

        if (backgrounds == null) {
            drawProceduralFallback(
                drawScope = drawScope,
                viewportW = viewportW,
                viewportH = viewportH,
                hellSeamX = hellSeamScreenX,
                heavenSeamX = heavenSeamScreenX
            )
            return
        }

        val bgW = backgrounds.spec.width
        val bgH = backgrounds.spec.height
        val scaledBgW = (bgW * worldScale).roundToInt().coerceAtLeast(1)
        val scaledBgH = (bgH * worldScale).roundToInt().coerceAtLeast(1)
        val bgScreenTop = ((BG_WORLD_TOP_Y - cameraOriginY) * worldScale).roundToInt()

        val halfSeamPx = (backgrounds.ditherSeamMask.width * 0.5f * worldScale).roundToInt().toFloat()
        val hellDrawEnd = (hellSeamScreenX + halfSeamPx).coerceIn(0f, viewportW)
        val earthDrawStart = hellDrawEnd
        val earthDrawEnd = (heavenSeamScreenX + halfSeamPx).coerceIn(earthDrawStart, viewportW)
        val heavenDrawStart = earthDrawEnd

        // Dasar gelap untuk area di bawah horizon latar sebelum tertutup bedrock.
        drawScope.drawRect(color = bedrockBottomColor, size = drawScope.size)

        // 1. Gambar zona Neraka (kiri hingga ujung kanan strip transisi Hell|Earth).
        if (hellDrawEnd > 0f) {
            drawZoneSpan(
                drawScope = drawScope,
                zoneBg = backgrounds.hell,
                zenithColor = hellZenithColor,
                leftPx = 0f,
                rightPx = hellDrawEnd,
                viewportH = viewportH,
                bgScreenTop = bgScreenTop,
                bgW = bgW,
                bgH = bgH,
                scaledBgW = scaledBgW,
                scaledBgH = scaledBgH,
                cameraOriginX = cameraOriginX,
                worldScale = worldScale,
                speeds = backgrounds.spec.parallaxSpeeds
            )
        }

        // 2. Gambar zona Bumi (di antara akhir strip Hell|Earth hingga akhir strip Earth|Heaven).
        if (earthDrawEnd > earthDrawStart) {
            drawZoneSpan(
                drawScope = drawScope,
                zoneBg = backgrounds.earth,
                zenithColor = earthZenithColor,
                leftPx = earthDrawStart,
                rightPx = earthDrawEnd,
                viewportH = viewportH,
                bgScreenTop = bgScreenTop,
                bgW = bgW,
                bgH = bgH,
                scaledBgW = scaledBgW,
                scaledBgH = scaledBgH,
                cameraOriginX = cameraOriginX,
                worldScale = worldScale,
                speeds = backgrounds.spec.parallaxSpeeds
            )
        }

        // 3. Gambar zona Surga (dari akhir strip Earth|Heaven hingga tepi kanan layar).
        if (viewportW > heavenDrawStart) {
            drawZoneSpan(
                drawScope = drawScope,
                zoneBg = backgrounds.heaven,
                zenithColor = heavenZenithColor,
                leftPx = heavenDrawStart,
                rightPx = viewportW,
                viewportH = viewportH,
                bgScreenTop = bgScreenTop,
                bgW = bgW,
                bgH = bgH,
                scaledBgW = scaledBgW,
                scaledBgH = scaledBgH,
                cameraOriginX = cameraOriginX,
                worldScale = worldScale,
                speeds = backgrounds.spec.parallaxSpeeds
            )
        }

        // 4. Overlay transisi Bayer 8x8 di atas batas zona Hell|Earth dan Earth|Heaven.
        drawSeamOverlay(
            drawScope = drawScope,
            seamCenterScreenX = hellSeamScreenX,
            halfSeamScaledPx = halfSeamPx,
            rightZoneBg = backgrounds.earth,
            rightZenithColor = earthZenithColor,
            ditherMask = backgrounds.ditherSeamMask,
            viewportW = viewportW,
            viewportH = viewportH,
            bgScreenTop = bgScreenTop,
            bgW = bgW,
            bgH = bgH,
            scaledBgW = scaledBgW,
            scaledBgH = scaledBgH,
            cameraOriginX = cameraOriginX,
            worldScale = worldScale,
            speeds = backgrounds.spec.parallaxSpeeds
        )

        drawSeamOverlay(
            drawScope = drawScope,
            seamCenterScreenX = heavenSeamScreenX,
            halfSeamScaledPx = halfSeamPx,
            rightZoneBg = backgrounds.heaven,
            rightZenithColor = heavenZenithColor,
            ditherMask = backgrounds.ditherSeamMask,
            viewportW = viewportW,
            viewportH = viewportH,
            bgScreenTop = bgScreenTop,
            bgW = bgW,
            bgH = bgH,
            scaledBgW = scaledBgW,
            scaledBgH = scaledBgH,
            cameraOriginX = cameraOriginX,
            worldScale = worldScale,
            speeds = backgrounds.spec.parallaxSpeeds
        )
    }

    private fun drawZoneSpan(
        drawScope: DrawScope,
        zoneBg: LoadedZoneBackground,
        zenithColor: Color,
        leftPx: Float,
        rightPx: Float,
        viewportH: Float,
        bgScreenTop: Int,
        bgW: Int,
        bgH: Int,
        scaledBgW: Int,
        scaledBgH: Int,
        cameraOriginX: Float,
        worldScale: Float,
        speeds: ParallaxSpeeds
    ) {
        if (rightPx <= leftPx) return
        drawScope.clipRect(left = leftPx, top = 0f, right = rightPx, bottom = viewportH) {
            if (bgScreenTop > 0) {
                drawScope.drawRect(
                    color = zenithColor,
                    topLeft = Offset(leftPx, 0f),
                    size = Size(rightPx - leftPx, bgScreenTop.toFloat())
                )
            }
            drawTiledLayer(
                drawScope = drawScope,
                bitmap = zoneBg.sky,
                spanLeft = leftPx,
                spanRight = rightPx,
                dstY = bgScreenTop,
                srcW = bgW,
                srcH = bgH,
                scaledW = scaledBgW,
                scaledH = scaledBgH,
                scrollWorldX = cameraOriginX * speeds.sky,
                worldScale = worldScale
            )
            drawTiledLayer(
                drawScope = drawScope,
                bitmap = zoneBg.far,
                spanLeft = leftPx,
                spanRight = rightPx,
                dstY = bgScreenTop,
                srcW = bgW,
                srcH = bgH,
                scaledW = scaledBgW,
                scaledH = scaledBgH,
                scrollWorldX = cameraOriginX * speeds.far,
                worldScale = worldScale
            )
            drawTiledLayer(
                drawScope = drawScope,
                bitmap = zoneBg.near,
                spanLeft = leftPx,
                spanRight = rightPx,
                dstY = bgScreenTop,
                srcW = bgW,
                srcH = bgH,
                scaledW = scaledBgW,
                scaledH = scaledBgH,
                scrollWorldX = cameraOriginX * speeds.near,
                worldScale = worldScale
            )
        }
    }

    private fun drawSeamOverlay(
        drawScope: DrawScope,
        seamCenterScreenX: Float,
        halfSeamScaledPx: Float,
        rightZoneBg: LoadedZoneBackground,
        rightZenithColor: Color,
        ditherMask: ImageBitmap,
        viewportW: Float,
        viewportH: Float,
        bgScreenTop: Int,
        bgW: Int,
        bgH: Int,
        scaledBgW: Int,
        scaledBgH: Int,
        cameraOriginX: Float,
        worldScale: Float,
        speeds: ParallaxSpeeds
    ) {
        val seamLeft = seamCenterScreenX - halfSeamScaledPx
        val seamRight = seamCenterScreenX + halfSeamScaledPx
        val visLeft = seamLeft.coerceIn(0f, viewportW)
        val visRight = seamRight.coerceIn(0f, viewportW)
        if (visRight <= visLeft) return

        val nativeCanvas = drawScope.drawContext.canvas.nativeCanvas
        nativeCanvas.saveLayer(visLeft, 0f, visRight, viewportH, null)

        drawZoneSpan(
            drawScope = drawScope,
            zoneBg = rightZoneBg,
            zenithColor = rightZenithColor,
            leftPx = visLeft,
            rightPx = visRight,
            viewportH = viewportH,
            bgScreenTop = bgScreenTop,
            bgW = bgW,
            bgH = bgH,
            scaledBgW = scaledBgW,
            scaledBgH = scaledBgH,
            cameraOriginX = cameraOriginX,
            worldScale = worldScale,
            speeds = speeds
        )

        val maskW = ditherMask.width
        val maskH = ditherMask.height
        val dstMaskX = seamLeft.roundToInt()
        val dstMaskW = (seamRight - seamLeft).roundToInt().coerceAtLeast(1)

        if (bgScreenTop > 0) {
            drawScope.drawImage(
                image = ditherMask,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(maskW, MASK_SLICE_TOP_PX),
                dstOffset = IntOffset(dstMaskX, 0),
                dstSize = IntSize(dstMaskW, bgScreenTop),
                blendMode = BlendMode.DstIn,
                filterQuality = FilterQuality.None
            )
        }
        drawScope.drawImage(
            image = ditherMask,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(maskW, maskH),
            dstOffset = IntOffset(dstMaskX, bgScreenTop),
            dstSize = IntSize(dstMaskW, scaledBgH),
            blendMode = BlendMode.DstIn,
            filterQuality = FilterQuality.None
        )
        val bottomStart = bgScreenTop + scaledBgH
        if (bottomStart < viewportH) {
            val remH = ceil((viewportH - bottomStart).toDouble()).toInt().coerceAtLeast(1)
            drawScope.drawImage(
                image = ditherMask,
                srcOffset = IntOffset(0, (maskH - 1).coerceAtLeast(0)),
                srcSize = IntSize(maskW, MASK_SLICE_TOP_PX),
                dstOffset = IntOffset(dstMaskX, bottomStart),
                dstSize = IntSize(dstMaskW, remH),
                blendMode = BlendMode.DstIn,
                filterQuality = FilterQuality.None
            )
        }

        nativeCanvas.restore()
    }

    private fun drawTiledLayer(
        drawScope: DrawScope,
        bitmap: ImageBitmap,
        spanLeft: Float,
        spanRight: Float,
        dstY: Int,
        srcW: Int,
        srcH: Int,
        scaledW: Int,
        scaledH: Int,
        scrollWorldX: Float,
        worldScale: Float
    ) {
        val scrollPx = (scrollWorldX * worldScale).roundToInt()
        val wrapped = ((scrollPx % scaledW) + scaledW) % scaledW
        var cursorX = ((spanLeft.toInt() / scaledW) * scaledW) - wrapped
        while (cursorX > spanLeft) {
            cursorX -= scaledW
        }
        while (cursorX < spanRight) {
            drawScope.drawImage(
                image = bitmap,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(srcW, srcH),
                dstOffset = IntOffset(cursorX, dstY),
                dstSize = IntSize(scaledW, scaledH),
                filterQuality = FilterQuality.None
            )
            cursorX += scaledW
        }
    }

    private fun drawProceduralFallback(
        drawScope: DrawScope,
        viewportW: Float,
        viewportH: Float,
        hellSeamX: Float,
        heavenSeamX: Float
    ) {
        val clampedHell = hellSeamX.coerceIn(0f, viewportW)
        val clampedHeaven = heavenSeamX.coerceIn(clampedHell, viewportW)
        if (clampedHell > 0f) {
            drawScope.drawRect(hellZenithColor, Offset.Zero, Size(clampedHell, viewportH * 0.5f))
            drawScope.drawRect(hellFallbackMid, Offset(0f, viewportH * 0.5f), Size(clampedHell, viewportH * 0.5f))
        }
        if (clampedHeaven > clampedHell) {
            val w = clampedHeaven - clampedHell
            drawScope.drawRect(earthZenithColor, Offset(clampedHell, 0f), Size(w, viewportH * 0.45f))
            drawScope.drawRect(earthFallbackMid, Offset(clampedHell, viewportH * 0.45f), Size(w, viewportH * 0.55f))
        }
        if (viewportW > clampedHeaven) {
            val w = viewportW - clampedHeaven
            drawScope.drawRect(heavenZenithColor, Offset(clampedHeaven, 0f), Size(w, viewportH * 0.45f))
            drawScope.drawRect(heavenFallbackMid, Offset(clampedHeaven, viewportH * 0.45f), Size(w, viewportH * 0.55f))
        }
    }
}
