package com.roxymayford.roxterm.ui.world.render.hd

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.ui.world.FishingController
import com.roxymayford.roxterm.ui.world.FishingPhase
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.LoadedInventoryItemsAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Perender pixel-art **Kraken Raksasa Sebesar Danau (`288×144`)**, **5 Tentakel Artikulasi yang
 * Menerobos Keluar dari Danau ke Tanah & Dermaga**, serta **HUD Minigame Tarik-Ulur Memancing**
 * (seluruh jalur render `60 Hz` bebas alokasi heap dan memakai snapping grid piksel tajam).
 */
object KrakenBossRenderer {

    private val outlineCol = Color(0xFF120D18)
    private val tentacleDark = Color(0xFF28143E)
    private val tentacleMid = Color(0xFF5A2268)
    private val tentacleLit = Color(0xFFA4346C)
    private val tentacleSpec = Color(0xFFD45884)
    private val suckerRim = Color(0xFFBA927E)
    private val suckerFill = Color(0xFFF3DEC0)
    private val foamBlue = Color(0xFF9ADBF8)
    private val foamWhite = Color(0xFFF7F8FC)
    private val dirtSplash = Color(0xFF6A4131)
    private val grassSplash = Color(0xFF499E3D)

    private val hudOuter = Color(0xFF120D18)
    private val hudTrackBg = Color(0xFF102038)
    private val hudBorderCalm = Color(0xFF54A8FF)
    private val hudBorderSurge = Color(0xFFE6253A)
    private val zoneActiveFill = Color(0xFF49C868)
    private val zoneActiveHi = Color(0xFF9AF6A8)
    private val zoneIdleFill = Color(0xFF3E6894)
    private val zoneSurgeFill = Color(0xFFFF6A1A)
    private val progressGold = Color(0xFFFFC82E)
    private val progressGreen = Color(0xFF7BF08C)
    private val tensionOrange = Color(0xFFFF6A1A)
    private val tensionRed = Color(0xFFE6253A)

    /**
     * Menggambar sprite **Kraken Raksasa (`288×144`, selebar penuh Danau Bumi)** muncul dari tengah
     * danau, dipotong rapi di garis permukaan air saat baru muncul sebagian (`emergence < 1f`).
     * Dipanggil tepat sebelum `LakeWaterRenderer.drawLakeWaterFront` agar pangkal badan terendam alami.
     */
    fun drawKrakenBossInLake(
        drawScope: DrawScope,
        krakenAtlas: LoadedCharacterAtlas?,
        fishing: FishingController,
        world: RealmWorld,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val emergence = fishing.krakenEmergence
        if (emergence <= 0.02f || krakenAtlas == null) return

        val lakeCenterX = (world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f
        val surfaceY = world.lakeSurfaceWorldY
        val lakeWidthWorld = (world.lakeRightWorldX - world.lakeLeftWorldX).coerceAtLeast(288f)
        val screenCenterX = (lakeCenterX - cameraOriginX) * worldScale
        val surfaceScreenY = (surfaceY - cameraOriginY) * worldScale

        // Pastikan selebar penuh danau (288 px dunia = 9 tile penuh!)
        val dstW = (lakeWidthWorld * worldScale).roundToInt().coerceAtLeast(1)
        val aspect = krakenAtlas.atlas.frameHeight.toFloat() / krakenAtlas.atlas.frameWidth.toFloat()
        val dstH = (dstW * aspect).roundToInt().coerceAtLeast(1)

        if (screenCenterX + dstW * 0.5f < -24f || screenCenterX - dstW * 0.5f > drawScope.size.width + 24f) {
            return
        }

        val clipName = if (fishing.isKrakenThrashing) "thrash" else "emerge"
        val anim = krakenAtlas.atlas.animations[clipName]
            ?: krakenAtlas.atlas.animations.values.firstOrNull()
            ?: return
        val frameIdx = SpriteAtlasParser.resolveAnimationFrame(anim, fishing.krakenAnimElapsedMs)
        val cols = krakenAtlas.atlas.columns.coerceAtLeast(1)
        val col = frameIdx % cols
        val row = frameIdx / cols
        val srcOffset = IntOffset(col * krakenAtlas.atlas.frameWidth, row * krakenAtlas.atlas.frameHeight)
        val srcSize = IntSize(krakenAtlas.atlas.frameWidth, krakenAtlas.atlas.frameHeight)

        // Saat emergence 0 -> 1, tubuh raksasa naik dari bawah permukaan air danau!
        val anchorRatioY = krakenAtlas.atlas.anchor.y.toFloat() / krakenAtlas.atlas.frameHeight.toFloat()
        val submergedDropPx = (1f - emergence) * (dstH * 0.88f)
        val dstLeft = (screenCenterX - dstW * 0.5f).roundToInt()
        val dstTop = (surfaceScreenY - dstH * anchorRatioY + submergedDropPx).roundToInt()

        // Potong di sedikit bawah garis permukaan air agar tampak benar-benar keluar dari dalam danau.
        val clipBottom = (surfaceScreenY + 14f * worldScale).coerceAtMost(drawScope.size.height)
        drawScope.clipRect(
            left = 0f,
            top = 0f,
            right = drawScope.size.width,
            bottom = clipBottom
        ) {
            drawImage(
                image = krakenAtlas.bodySheet,
                srcOffset = srcOffset,
                srcSize = srcSize,
                dstOffset = IntOffset(dstLeft, dstTop),
                dstSize = IntSize(dstW, dstH),
                filterQuality = FilterQuality.None
            )
        }
    }

    /**
     * Menggambar **5 Tentakel Kraken Pixel-Art Artikulasi** yang menerobos keluar dari Danau Bumi
     * dan **merayap/mencengkeram tanah rumput kiri, dermaga, tanah rumput kanan, serta langit danau**!
     * Dipanggil di atas `LakeWaterRenderer.drawLakeWaterFront` agar tentakel melampaui tepi air ke daratan.
     */
    fun drawKrakenShoreTentacles(
        drawScope: DrawScope,
        fishing: FishingController,
        world: RealmWorld,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val emergence = fishing.krakenEmergence
        if (emergence <= 0.10f) return

        val surfaceY = world.lakeSurfaceWorldY
        val leftBank = world.lakeLeftWorldX
        val rightBank = world.lakeRightWorldX
        val viewportW = drawScope.size.width
        val leftScreen = (leftBank - 84f - cameraOriginX) * worldScale
        val rightScreen = (rightBank + 120f - cameraOriginX) * worldScale
        if (rightScreen < 0f || leftScreen > viewportW) return

        val tSec = if (reduceFlashing) 0f else elapsedMs * 0.001f
        val thrashMult = if (fishing.isKrakenThrashing) 1.55f else 1.0f

        // 1. Tentakel Dermaga & Tanah Kanan Dekat (menerobos tepi kanan -> dermaga -> rumput kanan!)
        val t1Prog = ((emergence - 0.12f) / 0.45f).coerceIn(0f, 1f)
        if (t1Prog > 0.02f) {
            val wave = sin((tSec * 3.8f * thrashMult).toDouble()).toFloat()
            val curl = cos((tSec * 4.6f * thrashMult).toDouble()).toFloat()
            drawArticulatedTentacle(
                drawScope = drawScope,
                p0x = rightBank - 24f,
                p0y = surfaceY + 1f,
                p1x = rightBank - 4f + wave * 4f,
                p1y = surfaceY - 26f * t1Prog + curl * 4f,
                p2x = rightBank + 28f * t1Prog + curl * 4f,
                p2y = surfaceY - 12f * t1Prog + wave * 3f,
                p3x = rightBank + 62f * t1Prog + wave * 3f,
                p3y = surfaceY - 1f - abs(curl) * 3f * t1Prog,
                baseRadiusWorld = 9.5f,
                tipRadiusWorld = 2.4f,
                suckerSide = 1f,
                touchesGround = t1Prog > 0.72f,
                surfaceWorldY = surfaceY,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale
            )
        }

        // 2. Tentakel Tanah Kiri (menerobos tepi kiri danau -> melengkung keluar mencengkeram tanah rumput kiri!)
        val t2Prog = ((emergence - 0.22f) / 0.46f).coerceIn(0f, 1f)
        if (t2Prog > 0.02f) {
            val wave = sin((tSec * 3.4f * thrashMult + 1.4f).toDouble()).toFloat()
            val curl = cos((tSec * 4.2f * thrashMult + 0.8f).toDouble()).toFloat()
            drawArticulatedTentacle(
                drawScope = drawScope,
                p0x = leftBank + 22f,
                p0y = surfaceY + 1f,
                p1x = leftBank + 4f + wave * 4f,
                p1y = surfaceY - 38f * t2Prog - curl * 5f,
                p2x = leftBank - 26f * t2Prog - curl * 4f,
                p2y = surfaceY - 18f * t2Prog + wave * 3f,
                p3x = leftBank - 56f * t2Prog + wave * 3f,
                p3y = surfaceY - 1f - abs(wave) * 3f * t2Prog,
                baseRadiusWorld = 9.5f,
                tipRadiusWorld = 2.4f,
                suckerSide = -1f,
                touchesGround = t2Prog > 0.72f,
                surfaceWorldY = surfaceY,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale
            )
        }

        // 3. Tentakel Jauh Tanah Kanan (melengkung tinggi melewati atas Devil -> menghujam ke tanah rumput jauh kanan!)
        val t3Prog = ((emergence - 0.40f) / 0.45f).coerceIn(0f, 1f)
        if (t3Prog > 0.02f) {
            val wave = sin((tSec * 3.1f * thrashMult + 2.5f).toDouble()).toFloat()
            val curl = cos((tSec * 3.9f * thrashMult + 1.9f).toDouble()).toFloat()
            drawArticulatedTentacle(
                drawScope = drawScope,
                p0x = rightBank - 48f,
                p0y = surfaceY + 1f,
                p1x = rightBank + 4f + wave * 6f,
                p1y = surfaceY - 96f * t3Prog + curl * 6f,
                p2x = rightBank + 74f * t3Prog + curl * 5f,
                p2y = surfaceY - 68f * t3Prog + wave * 5f,
                p3x = rightBank + 104f * t3Prog + wave * 4f,
                p3y = surfaceY - 2f - abs(curl) * 4f * t3Prog,
                baseRadiusWorld = 8.8f,
                tipRadiusWorld = 2.2f,
                suckerSide = 1f,
                touchesGround = t3Prog > 0.78f,
                surfaceWorldY = surfaceY,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale
            )
        }

        // 4. Tentakel Cambuk Udara Kiri (menjulang tinggi mengayun di atas danau sisi kiri)
        val t4Prog = ((emergence - 0.52f) / 0.42f).coerceIn(0f, 1f)
        if (t4Prog > 0.02f) {
            val whip = sin((tSec * 4.5f * thrashMult + 0.5f).toDouble()).toFloat()
            val whip2 = cos((tSec * 5.2f * thrashMult).toDouble()).toFloat()
            drawArticulatedTentacle(
                drawScope = drawScope,
                p0x = leftBank + 54f,
                p0y = surfaceY + 1f,
                p1x = leftBank + 36f + whip * 8f,
                p1y = surfaceY - 46f * t4Prog,
                p2x = leftBank + 16f + whip2 * 14f,
                p2y = surfaceY - 84f * t4Prog,
                p3x = leftBank + 34f + whip * 18f,
                p3y = surfaceY - 104f * t4Prog + whip2 * 8f,
                baseRadiusWorld = 8.8f,
                tipRadiusWorld = 2.0f,
                suckerSide = -1f,
                touchesGround = false,
                surfaceWorldY = surfaceY,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale
            )
        }

        // 5. Tentakel Cambuk Udara Kanan (menjulang tinggi mengayun di atas danau kanan tanpa menutupi Devil!)
        val t5Prog = ((emergence - 0.60f) / 0.38f).coerceIn(0f, 1f)
        if (t5Prog > 0.02f) {
            val whip = sin((tSec * 4.8f * thrashMult + 2.1f).toDouble()).toFloat()
            val whip2 = cos((tSec * 5.5f * thrashMult + 1.1f).toDouble()).toFloat()
            drawArticulatedTentacle(
                drawScope = drawScope,
                p0x = rightBank - 58f,
                p0y = surfaceY + 1f,
                p1x = rightBank - 40f + whip * 8f,
                p1y = surfaceY - 50f * t5Prog,
                p2x = rightBank - 22f + whip2 * 14f,
                p2y = surfaceY - 90f * t5Prog,
                p3x = rightBank - 44f + whip * 16f,
                p3y = surfaceY - 112f * t5Prog + whip2 * 8f,
                baseRadiusWorld = 8.8f,
                tipRadiusWorld = 2.0f,
                suckerSide = 1f,
                touchesGround = false,
                surfaceWorldY = surfaceY,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale
            )
        }
    }

    /**
     * Merender satu tentakel kubik Bézier 26-segmen organik (outline `#120D18`, tubuh ungu-crimson
     * 2.5D, deretan sucker krem gading bulat, terklip mulus di garis air, & buih ombak + debu tanah).
     */
    private fun drawArticulatedTentacle(
        drawScope: DrawScope,
        p0x: Float,
        p0y: Float,
        p1x: Float,
        p1y: Float,
        p2x: Float,
        p2y: Float,
        p3x: Float,
        p3y: Float,
        baseRadiusWorld: Float,
        tipRadiusWorld: Float,
        suckerSide: Float,
        touchesGround: Boolean,
        surfaceWorldY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val px = maxOf(1f, worldScale.roundToInt().toFloat())
        val steps = 26
        val surfaceScreenY = (surfaceWorldY - cameraOriginY) * worldScale
        val clipBottom = (surfaceScreenY + 4f * worldScale).coerceAtMost(drawScope.size.height)

        drawScope.clipRect(left = 0f, top = 0f, right = drawScope.size.width, bottom = clipBottom) {
            // Pass 1: Outline hitam luar (#120D18) bulat mulus menyatu dengan sprite kraken_boss.
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val wx = evalCubic(p0x, p1x, p2x, p3x, t)
                val wy = evalCubic(p0y, p1y, p2y, p3y, t)
                val rad = (baseRadiusWorld * (1f - t * 0.74f) + tipRadiusWorld * t) * worldScale + px
                val sx = ((wx - cameraOriginX) * worldScale).roundToInt().toFloat()
                val sy = ((wy - cameraOriginY) * worldScale).roundToInt().toFloat()
                drawOval(
                    color = outlineCol,
                    topLeft = Offset(sx - rad, sy - rad),
                    size = Size(rad * 2f, rad * 2f)
                )
            }

            // Pass 2: Tubuh ungu-crimson 2.5D organik dengan highlight sisi atas-kiri + bayangan bawah.
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val wx = evalCubic(p0x, p1x, p2x, p3x, t)
                val wy = evalCubic(p0y, p1y, p2y, p3y, t)
                val rad = (baseRadiusWorld * (1f - t * 0.74f) + tipRadiusWorld * t) * worldScale
                val sx = ((wx - cameraOriginX) * worldScale).roundToInt().toFloat()
                val sy = ((wy - cameraOriginY) * worldScale).roundToInt().toFloat()
                drawOval(
                    color = tentacleDark,
                    topLeft = Offset(sx - rad, sy - rad),
                    size = Size(rad * 2f, rad * 2f)
                )
                drawOval(
                    color = tentacleMid,
                    topLeft = Offset(sx - rad * 0.92f, sy - rad * 0.92f),
                    size = Size(rad * 1.66f, rad * 1.60f)
                )
                drawOval(
                    color = if (i % 4 == 0) tentacleSpec else tentacleLit,
                    topLeft = Offset(sx - rad * 0.72f, sy - rad * 0.75f),
                    size = Size((rad * 1.05f).coerceAtLeast(px), (rad * 0.80f).coerceAtLeast(px))
                )
            }

            // Pass 3: Mangkuk pengisap (suckers) krem gading bulat di sisi bawah/dalam tentakel!
            for (i in 3 until steps step 3) {
                val t = i.toFloat() / steps
                val tPrev = ((i - 1).toFloat() / steps)
                val tNext = ((i + 1).toFloat() / steps)
                val wx = evalCubic(p0x, p1x, p2x, p3x, t)
                val wy = evalCubic(p0y, p1y, p2y, p3y, t)
                val tx = evalCubic(p0x, p1x, p2x, p3x, tNext) - evalCubic(p0x, p1x, p2x, p3x, tPrev)
                val ty = evalCubic(p0y, p1y, p2y, p3y, tNext) - evalCubic(p0y, p1y, p2y, p3y, tPrev)
                val len = hypot(tx, ty).coerceAtLeast(0.001f)
                val nx = (-ty / len) * suckerSide
                val ny = (tx / len) * suckerSide
                val rad = (baseRadiusWorld * (1f - t * 0.74f) + tipRadiusWorld * t) * worldScale
                val sr = (rad * 0.36f).coerceAtLeast(px * 1.1f)
                val cx = ((wx - cameraOriginX) * worldScale + nx * rad * 0.74f).roundToInt().toFloat()
                val cy = ((wy - cameraOriginY) * worldScale + ny * rad * 0.74f).roundToInt().toFloat()
                drawOval(
                    color = outlineCol,
                    topLeft = Offset(cx - sr - px * 0.5f, cy - sr - px * 0.5f),
                    size = Size(sr * 2f + px, sr * 2f + px)
                )
                drawOval(
                    color = suckerRim,
                    topLeft = Offset(cx - sr, cy - sr),
                    size = Size(sr * 2f, sr * 2f)
                )
                drawOval(
                    color = suckerFill,
                    topLeft = Offset(cx - sr * 0.62f, cy - sr * 0.62f),
                    size = Size(sr * 1.15f, sr * 1.15f)
                )
            }
        }

        // Pass 4: Buih ombak melengkung di pangkal air (p0) + percikan tanah/rumput di titik cengkeram (p3).
        val baseSx = ((p0x - cameraOriginX) * worldScale).roundToInt().toFloat()
        val baseSy = (surfaceScreenY - px).roundToInt().toFloat()
        val foamW = (baseRadiusWorld * 2.8f * worldScale).roundToInt().toFloat()
        val foamH = (5.5f * worldScale).coerceAtLeast(px * 2.5f)
        drawScope.drawOval(
            outlineCol,
            Offset(baseSx - foamW * 0.5f - px, baseSy - foamH * 0.4f - px),
            Size(foamW + px * 2f, foamH + px * 2f)
        )
        drawScope.drawOval(foamBlue, Offset(baseSx - foamW * 0.5f, baseSy - foamH * 0.4f), Size(foamW, foamH))
        drawScope.drawOval(foamWhite, Offset(baseSx - foamW * 0.38f, baseSy - foamH * 0.4f), Size(foamW * 0.76f, foamH * 0.55f))

        if (touchesGround) {
            val tipSx = ((p3x - cameraOriginX) * worldScale).roundToInt().toFloat()
            val tipSy = ((p3y - cameraOriginY) * worldScale).roundToInt().toFloat()
            drawScope.drawRect(dirtSplash, Offset(tipSx - px * 4f, tipSy - px * 2f), Size(px * 3f, px * 2f))
            drawScope.drawRect(grassSplash, Offset(tipSx + px * 2f, tipSy - px * 3f), Size(px * 2.5f, px * 2f))
            drawScope.drawRect(dirtSplash, Offset(tipSx - px, tipSy + px), Size(px * 4f, px * 1.8f))
        }
    }

    /**
     * Menggambar **HUD Minigame Tarik-Ulur Memancing (`FishingPhase.FIGHTING`)** di layar dunia:
     * - Track vertikal dengan **bar zona hijau-emas** (naik saat tahan `TARIK`, turun saat lepas),
     * - **Ikon ikan target** bergerak dinamis di dalam track,
     * - **Bar progres tangkapan** di kanan, dan **bar ketegangan senar (`TENSION`)** + tanda **`!`**
     *   berkedip merah di kiri saat ikan besar mengamuk (*SURGE*) agar pemain tahu kapan harus mengulur!
     */
    @Suppress("UNUSED_PARAMETER")
    fun drawFishingMinigameHud(
        drawScope: DrawScope,
        fishing: FishingController,
        inventoryItems: LoadedInventoryItemsAtlas?,
        playerX: Float,
        playerY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        if (fishing.phase != FishingPhase.FIGHTING) return

        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        if (viewportW <= 1f || viewportH <= 1f) return

        // Posisikan BESAR & jelas di sisi KIRI layar (screen-space, proporsional terhadap resolusi HP
        // agar tetap besar di layar HD 1080x2400 sekalipun & tidak ikut mengecil saat zoom out!).
        val isLandscape = viewportW > viewportH
        val trackH = (viewportH * (if (isLandscape) 0.56f else 0.44f))
            .coerceIn(220f, if (isLandscape) 680f else 920f)
            .roundToInt()
            .toFloat()
        val px = (trackH / 120f).coerceIn(2f, 7f).roundToInt().toFloat()
        val trackW = (trackH * 0.135f).coerceIn(44f, 112f).roundToInt().toFloat()
        val sideBarW = (trackH * 0.052f).coerceIn(18f, 44f).roundToInt().toFloat()
        val gap = (trackH * 0.022f).coerceIn(8f, 20f).roundToInt().toFloat()
        val totalW = sideBarW + gap + trackW + gap + sideBarW

        val shakeX = if (fishing.isFishSurging && !reduceFlashing) {
            sin(elapsedMs * 0.055).toFloat() * (px * 1.1f)
        } else {
            0f
        }
        val marginLeft = (viewportW * 0.032f).coerceIn(18f, 44f)
        val left = (marginLeft + shakeX)
            .coerceIn(10f, (viewportW - totalW - 12f).coerceAtLeast(10f))
            .roundToInt()
            .toFloat()
        val topSafe = (viewportH * 0.14f).coerceAtLeast(110f)
        val bottomSafe = (viewportH * 0.08f).coerceAtLeast(64f)
        val top = ((viewportH - trackH) * 0.46f)
            .coerceIn(topSafe, (viewportH - trackH - bottomSafe).coerceAtLeast(topSafe))
            .roundToInt()
            .toFloat()

        // Latar kartu gelap transparan di belakang ketiga bar agar kontras tajam di atas langit maupun air.
        val padCard = px * 2.5f
        drawScope.drawRect(
            color = hudOuter.copy(alpha = 0.72f),
            topLeft = Offset(left - padCard, top - padCard),
            size = Size(totalW + padCard * 2f, trackH + padCard * 2f)
        )

        val tensionLeft = left
        val trackLeft = tensionLeft + sideBarW + gap
        val progressLeft = trackLeft + trackW + gap

        // 1. Bar Ketegangan Senar (kiri) — menyala oranye/merah saat SURGE!
        val tensionBorder = if (fishing.isFishSurging) hudBorderSurge else hudBorderCalm
        drawScope.drawRect(hudOuter, Offset(tensionLeft - px, top - px), Size(sideBarW + px * 2f, trackH + px * 2f))
        drawScope.drawRect(tensionBorder, Offset(tensionLeft, top), Size(sideBarW, trackH))
        drawScope.drawRect(hudTrackBg, Offset(tensionLeft + px * 0.7f, top + px * 0.7f), Size(sideBarW - px * 1.4f, trackH - px * 1.4f))
        val tensionFillH = (trackH - px * 1.8f) * fishing.lineTension.coerceIn(0f, 1f)
        if (tensionFillH > 1f) {
            val tCol = if (fishing.lineTension > 0.65f || fishing.isFishSurging) tensionRed else tensionOrange
            drawScope.drawRect(
                color = tCol,
                topLeft = Offset(tensionLeft + px * 0.9f, top + trackH - px * 0.9f - tensionFillH),
                size = Size(sideBarW - px * 1.8f, tensionFillH)
            )
        }

        // 2. Track Utama Minigame (tengah — lebar & tinggi dengan garis bantu 25%/50%/75%)
        val mainBorder = if (fishing.isFishSurging) hudBorderSurge else hudBorderCalm
        drawScope.drawRect(hudOuter, Offset(trackLeft - px, top - px), Size(trackW + px * 2f, trackH + px * 2f))
        drawScope.drawRect(mainBorder, Offset(trackLeft, top), Size(trackW, trackH))
        val innerX = trackLeft + px
        val innerY = top + px
        val innerW = trackW - px * 2f
        val innerH = trackH - px * 2f
        drawScope.drawRect(hudTrackBg, Offset(innerX, innerY), Size(innerW, innerH))

        // Garis bantu skala seperempat (25%, 50%, 75%) untuk memudahkan perkiraan posisi & kecepatan ikan.
        for (q in 1..3) {
            val tickY = innerY + innerH * (q * 0.25f)
            drawScope.drawRect(
                color = Color(0x38AAB6C8),
                topLeft = Offset(innerX + px * 0.5f, tickY),
                size = Size(innerW - px, maxOf(1f, px * 0.45f))
            )
        }

        // Bar Zona Tangkap Pemain (hijau menyala bila ikan masuk zona, oranye-merah saat surge)
        val zoneHalfH = (fishing.activeZoneHalfSize * innerH).coerceAtLeast(px * 5f)
        val zoneCenterY = innerY + (1f - fishing.fightZonePos.coerceIn(0f, 1f)) * innerH
        val zoneTop = (zoneCenterY - zoneHalfH).coerceIn(innerY, innerY + innerH - zoneHalfH * 2f)
        val zoneFill = when {
            fishing.isFishSurging -> zoneSurgeFill
            fishing.isFishInZone -> zoneActiveFill
            else -> zoneIdleFill
        }
        drawScope.drawRect(zoneFill, Offset(innerX + px * 0.5f, zoneTop), Size(innerW - px, zoneHalfH * 2f))
        // Garis tepi atas & bawah zona tangkap agar batas perkiraan tajam terbaca.
        val zoneEdgeCol = if (fishing.isFishSurging) tensionRed else zoneActiveHi
        drawScope.drawRect(zoneEdgeCol, Offset(innerX + px * 0.5f, zoneTop), Size(innerW - px, px * 0.8f))
        drawScope.drawRect(
            zoneEdgeCol,
            Offset(innerX + px * 0.5f, zoneTop + zoneHalfH * 2f - px * 0.8f),
            Size(innerW - px, px * 0.8f)
        )
        if (fishing.isFishInZone && !fishing.isFishSurging) {
            drawScope.drawRect(
                color = zoneActiveHi,
                topLeft = Offset(innerX + px, zoneTop + px * 0.8f),
                size = Size(px * 1.4f, (zoneHalfH * 2f - px * 1.6f).coerceAtLeast(1f))
            )
        }

        // Ikon Ikan Target besar di dalam track
        val fishCenterY = innerY + (1f - fishing.fightFishPos.coerceIn(0f, 1f)) * innerH
        val iconSide = (innerW * 0.96f).roundToInt().coerceAtLeast(24)
        val fish = fishing.hookedFish
        val srcOffset = if (fish != null) inventoryItems?.iconSrcOffset(fish.itemId) else null
        if (inventoryItems != null && srcOffset != null) {
            drawScope.drawImage(
                image = inventoryItems.itemsSheet,
                srcOffset = srcOffset,
                srcSize = inventoryItems.iconSrcSize(),
                dstOffset = IntOffset(
                    (innerX + innerW * 0.5f - iconSide * 0.5f).roundToInt(),
                    (fishCenterY - iconSide * 0.5f).roundToInt()
                ),
                dstSize = IntSize(iconSide, iconSide),
                filterQuality = FilterQuality.None
            )
        } else {
            val dotR = innerW * 0.32f
            drawScope.drawRect(
                color = progressGold,
                topLeft = Offset(innerX + innerW * 0.5f - dotR, fishCenterY - dotR),
                size = Size(dotR * 2f, dotR * 2f)
            )
        }

        // 3. Bar Progres Tangkapan (kanan) — mengisi penuh dari bawah ke atas -> MENANG!
        drawScope.drawRect(hudOuter, Offset(progressLeft - px, top - px), Size(sideBarW + px * 2f, trackH + px * 2f))
        drawScope.drawRect(progressGold, Offset(progressLeft, top), Size(sideBarW, trackH))
        drawScope.drawRect(hudTrackBg, Offset(progressLeft + px * 0.7f, top + px * 0.7f), Size(sideBarW - px * 1.4f, trackH - px * 1.4f))
        val progFillH = (trackH - px * 1.8f) * fishing.fightCatchProgress.coerceIn(0f, 1f)
        if (progFillH > 1f) {
            val pCol = if (fishing.fightCatchProgress > 0.72f) progressGreen else progressGold
            drawScope.drawRect(
                color = pCol,
                topLeft = Offset(progressLeft + px * 0.9f, top + trackH - px * 0.9f - progFillH),
                size = Size(sideBarW - px * 1.8f, progFillH)
            )
        }

        // 4. Lencana Peringatan `!` Merah-Kuning di atas track saat ikan mengamuk (SURGE -> ULUR!)
        if (fishing.isFishSurging) {
            val pulse = if (reduceFlashing || ((elapsedMs / 130L) % 2L == 0L)) 1f else 0.55f
            val badgeW = px * 9f
            val badgeH = px * 10f
            val bx = trackLeft + (trackW - badgeW) * 0.5f
            val by = top - badgeH - padCard - px * 1.5f
            drawScope.drawRect(hudOuter, Offset(bx - px, by - px), Size(badgeW + px * 2f, badgeH + px * 2f), alpha = pulse)
            drawScope.drawRect(tensionRed, Offset(bx, by), Size(badgeW, badgeH), alpha = pulse)
            drawScope.drawRect(progressGold, Offset(bx + px * 3.5f, by + px * 1.5f), Size(px * 2f, px * 4.5f), alpha = pulse)
            drawScope.drawRect(progressGold, Offset(bx + px * 3.5f, by + px * 7.2f), Size(px * 2f, px * 1.6f), alpha = pulse)
        }
    }

    private fun evalCubic(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val u = 1f - t
        return u * u * u * p0 + 3f * u * u * t * p1 + 3f * u * t * t * p2 + t * t * t * p3
    }
}
