package com.roxymayford.roxterm.ui.world.render.hd

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Perender efek musim (*Semi / Kemarau / Gugur / Salju + Badai Salju*) bebas-alokasi yang berjalan ringan di
 * **seluruh tingkat grafik (`Off`, `Balanced`, `Ultra`, `Extreme`, `Max`)** pada zona Bumi.
 */
object WorldSeasonRenderer {

    private val springTint = Color(0xFFFFD8EC)
    private val springFlowerA = Color(0xFFFF9BC7)
    private val springFlowerB = Color(0xFFFFF5B8)

    private val summerTint = Color(0xFFFFD478)
    private val summerDryGrassStrip = Color(0xFFD6B046)

    private val autumnTint = Color(0xFFFF984A)
    private val autumnLeafA = Color(0xFFE6562C)
    private val autumnLeafB = Color(0xFFFFB238)

    private val winterTint = Color(0xFFB8DCFF)
    private val blizzardVeilColor = Color(0xFF9ACAF5)
    private val blizzardGustColor = Color(0xFFEAF7FF)
    private val winterSnowCap = Color(0xFFF2FAFF)
    private val winterSnowHighlight = Color(0xFFFFFFFF)
    private val winterSnowShadow = Color(0xFFC4E2FA)

    /**
     * Menggambar lapisan aksen permukaan lantai musiman (lapisan salju di luar gubuk kayu,
     * daun gugur, bunga semi, atau rumput kering kemarau), kabut/hembusan badai salju yang berhenti
     * di atap & dinding kayu, kepulan tumbukan salju, serta partikel musiman melayang di zona Bumi.
     */
    fun draw(
        drawScope: DrawScope,
        season: WorldSeason,
        controller: WorldSeasonController,
        world: RealmWorld,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        reduceFlashing: Boolean,
        playerWarmthLevel: Float = 0f,
        hasDynamicSnowSurface: Boolean = false
    ) {
        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        if (viewportW <= 1f || viewportH <= 1f) return

        val earthLeft = ((world.zoneBounds.hellEndWorldX - cameraOriginX) * worldScale).coerceIn(0f, viewportW)
        val earthRight = ((world.zoneBounds.heavenStartWorldX - cameraOriginX) * worldScale).coerceIn(earthLeft, viewportW)
        if (earthRight - earthLeft <= 2f) return

        val groundSurfaceWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val groundScreenY = (groundSurfaceWorldY - cameraOriginY) * worldScale
        val storm = if (season == WorldSeason.WINTER) controller.snowstormIntensity.coerceIn(0f, 1f) else 0f
        val shelter = world.nestShelter
        val shelterLeftPx = (shelter.leftWallX - cameraOriginX) * worldScale
        val shelterRightPx = (shelter.rightWallX - cameraOriginX) * worldScale
        val shelterEavesPx = (shelter.roofEavesY - cameraOriginY) * worldScale

        drawScope.clipRect(left = earthLeft, top = 0f, right = earthRight, bottom = viewportH) {
            // 1. Nuansa atmosfer musiman tipis di zona Bumi (terjaga agar pixel art tetap tajam).
            when (season) {
                WorldSeason.SPRING -> drawScope.drawRect(
                    color = springTint,
                    topLeft = Offset(earthLeft, 0f),
                    size = Size(earthRight - earthLeft, viewportH),
                    alpha = 0.045f
                )
                WorldSeason.SUMMER -> drawScope.drawRect(
                    color = summerTint,
                    topLeft = Offset(earthLeft, 0f),
                    size = Size(earthRight - earthLeft, viewportH),
                    alpha = 0.065f
                )
                WorldSeason.AUTUMN -> drawScope.drawRect(
                    color = autumnTint,
                    topLeft = Offset(earthLeft, 0f),
                    size = Size(earthRight - earthLeft, viewportH),
                    alpha = 0.075f
                )
                WorldSeason.WINTER -> {
                    val warmthRelief = (1f - playerWarmthLevel.coerceIn(0f, 1f) * 0.65f)
                    val winterBaseAlpha = (0.085f + storm * 0.13f) * warmthRelief
                    drawScope.drawRect(
                        color = if (storm > 0.25f) blizzardVeilColor else winterTint,
                        topLeft = Offset(earthLeft, 0f),
                        size = Size(earthRight - earthLeft, viewportH),
                        alpha = winterBaseAlpha.coerceIn(0.04f, 0.22f)
                    )
                }
            }

            // 2. Aksen permukaan tanah musiman di atas garis rumput Bumi (bagian dalam gubuk kayu tetap kering!).
            // Saat musim Salju memakai tumpukan salju deformabel dinamis, lewati pita salju statis datar.
            if (groundScreenY in -24f..(viewportH + 24f) && !(season == WorldSeason.WINTER && hasDynamicSnowSurface)) {
                drawGroundSeasonAccents(
                    drawScope = drawScope,
                    season = season,
                    world = world,
                    earthLeft = earthLeft,
                    earthRight = earthRight,
                    shelterLeftPx = shelterLeftPx,
                    shelterRightPx = shelterRightPx,
                    groundScreenY = groundScreenY,
                    cameraOriginX = cameraOriginX,
                    worldScale = worldScale,
                    stormIntensity = storm
                )
            }

            // 3. Hembusan garis angin badai salju (dibatasi di luar gubuk kayu agar berhenti di atap & dinding!).
            if (season == WorldSeason.WINTER && storm > 0.22f) {
                drawBlizzardWindGusts(
                    drawScope = drawScope,
                    earthLeft = earthLeft,
                    earthRight = earthRight,
                    viewportH = viewportH,
                    shelterLeftPx = shelterLeftPx,
                    shelterRightPx = shelterRightPx,
                    shelterEavesPx = shelterEavesPx,
                    groundScreenY = groundScreenY,
                    worldScale = worldScale,
                    storm = storm,
                    windPhaseSec = controller.windPhaseSec,
                    reduceFlashing = reduceFlashing
                )
            }

            // 4. Partikel musiman melayang (sakura / serbuk kemarau / daun gugur / kepingan & jalur badai salju).
            val alphaFloor = if (reduceFlashing) 0.72f else 0.94f
            for (i in 0 until WorldSeasonController.MAX_SEASON_PARTICLES) {
                if (!controller.active[i]) continue
                val sx = ((controller.x[i] - cameraOriginX) * worldScale).roundToInt().toFloat()
                val sy = ((controller.y[i] - cameraOriginY) * worldScale).roundToInt().toFloat()
                if (sx < earthLeft - 24f || sx > earthRight + 24f || sy < -24f || sy > viewportH + 24f) continue

                val life = (controller.ageMs[i] / controller.ttlMs[i]).coerceIn(0f, 1f)
                val envelope = sin(life * PI).toFloat().coerceIn(0f, 1f)
                val alpha = (envelope * alphaFloor).coerceIn(0f, 1f)
                if (alpha <= 0.03f) continue

                val side = maxOf(1.5f, (controller.sizePx[i] * worldScale).roundToInt().toFloat())
                val color = Color(controller.colorArgb[i])

                when (season) {
                    WorldSeason.WINTER -> {
                        if (storm > 0.35f && (i and 1) == 0) {
                            // Garis salju miring terbawa angin badai — ujung garis ditahan agar tidak menembus gubuk.
                            val streakDx = (4.5f + storm * 6.5f) * worldScale
                            val streakDy = (2.2f + storm * 2.8f) * worldScale
                            var endX = sx - streakDx
                            var endY = sy + streakDy
                            if (sx >= shelterRightPx && sy >= shelterEavesPx - 6f && endX < shelterRightPx) {
                                endX = shelterRightPx
                            }
                            if (endX in shelterLeftPx..shelterRightPx && sy <= shelterEavesPx && endY > shelterEavesPx) {
                                endY = shelterEavesPx
                            }
                            drawScope.drawLine(
                                color = color,
                                start = Offset(sx, sy),
                                end = Offset(endX, endY),
                                strokeWidth = maxOf(1.4f, side * 0.55f),
                                alpha = (alpha * 0.86f).coerceIn(0f, 0.92f)
                            )
                        } else if (side >= 2.5f * worldScale * 0.75f) {
                            // Kepingan salju silang piksel kecil yang tajam.
                            val arm = side * 0.75f
                            drawScope.drawRect(color, Offset(sx - arm, sy), Size(side + arm * 2f, side * 0.65f), alpha = alpha)
                            drawScope.drawRect(color, Offset(sx, sy - arm), Size(side * 0.65f, side + arm * 2f), alpha = alpha)
                        } else {
                            drawScope.drawRect(color, Offset(sx, sy), Size(side, side), alpha = alpha)
                        }
                    }
                    WorldSeason.AUTUMN,
                    WorldSeason.SPRING -> {
                        drawScope.drawRect(color, Offset(sx, sy), Size(side * 1.35f, side * 0.78f), alpha = alpha)
                    }
                    WorldSeason.SUMMER -> {
                        drawScope.drawRect(color, Offset(sx, sy), Size(side, side), alpha = alpha * 0.78f)
                    }
                }
            }

            // 5. Kepulan tumbukan salju saat berhenti tepat di atap kayu & dinding samping gubuk!
            if (season == WorldSeason.WINTER) {
                for (i in 0 until WorldSeasonController.MAX_SHELTER_PUFFS) {
                    if (!controller.puffActive[i]) continue
                    val sx = ((controller.puffX[i] - cameraOriginX) * worldScale).roundToInt().toFloat()
                    val sy = ((controller.puffY[i] - cameraOriginY) * worldScale).roundToInt().toFloat()
                    if (sx < earthLeft - 16f || sx > earthRight + 16f || sy < -16f || sy > viewportH + 16f) continue
                    val prog = (controller.puffAgeMs[i] / controller.puffTtlMs[i]).coerceIn(0f, 1f)
                    val a = ((1f - prog) * 0.85f).coerceIn(0f, 0.88f)
                    val dot = maxOf(1.5f, (1.4f * worldScale).roundToInt().toFloat())
                    val spread = (1.2f + prog * 3.8f) * worldScale
                    val lift = sin(prog * PI).toFloat() * 2.2f * worldScale
                    drawScope.drawRect(winterSnowHighlight, Offset(sx - spread, sy - lift), Size(dot, dot), alpha = a)
                    drawScope.drawRect(winterSnowCap, Offset(sx + spread * 0.6f, sy - lift * 0.8f), Size(dot, dot), alpha = a)
                }
            }
        }
    }

    private fun drawBlizzardWindGusts(
        drawScope: DrawScope,
        earthLeft: Float,
        earthRight: Float,
        viewportH: Float,
        shelterLeftPx: Float,
        shelterRightPx: Float,
        shelterEavesPx: Float,
        groundScreenY: Float,
        worldScale: Float,
        storm: Float,
        windPhaseSec: Float,
        reduceFlashing: Boolean
    ) {
        val gustAlpha = (storm * (if (reduceFlashing) 0.14f else 0.24f)).coerceIn(0f, 0.28f)
        val spanW = (earthRight - earthLeft + 260f).coerceAtLeast(260f)
        val clampedShelterLeft = shelterLeftPx.coerceIn(earthLeft, earthRight)
        val clampedShelterRight = shelterRightPx.coerceIn(clampedShelterLeft, earthRight)
        val safeRoofTop = shelterEavesPx.coerceIn(0f, viewportH)
        val safeBottom = (groundScreenY + 4f).coerceIn(safeRoofTop, viewportH)

        fun drawGustSet() {
            val stroke = maxOf(1.2f, worldScale * 0.65f)
            for (i in 0 until 10) {
                val speed = 260f + (i % 4) * 75f
                val len = (36f + (i % 3) * 22f) * worldScale
                val rawX = earthRight + 110f - ((i * 137f + windPhaseSec * speed) % spanW)
                val yFrac = 0.08f + ((i * 0.17f) % 0.78f)
                val gy = (viewportH * yFrac) + sin((windPhaseSec * 2.2f + i).toDouble()).toFloat() * 8f
                drawScope.drawLine(
                    color = blizzardGustColor,
                    start = Offset(rawX, gy),
                    end = Offset(rawX - len, gy + len * 0.24f),
                    strokeWidth = stroke,
                    alpha = gustAlpha,
                    blendMode = BlendMode.Plus
                )
            }
        }

        // Gambar hembusan badai hanya di 3 area luar gubuk kayu: di atas atap, sebelah kiri dinding, dan sebelah kanan dinding!
        if (safeRoofTop > 2f) {
            drawScope.clipRect(left = earthLeft, top = 0f, right = earthRight, bottom = safeRoofTop) {
                drawGustSet()
            }
        }
        if (clampedShelterLeft > earthLeft + 2f && safeBottom > safeRoofTop) {
            drawScope.clipRect(left = earthLeft, top = safeRoofTop, right = clampedShelterLeft, bottom = safeBottom) {
                drawGustSet()
            }
        }
        if (earthRight > clampedShelterRight + 2f && safeBottom > safeRoofTop) {
            drawScope.clipRect(left = clampedShelterRight, top = safeRoofTop, right = earthRight, bottom = safeBottom) {
                drawGustSet()
            }
        }
    }

    private fun drawGroundSeasonAccents(
        drawScope: DrawScope,
        season: WorldSeason,
        world: RealmWorld,
        earthLeft: Float,
        earthRight: Float,
        shelterLeftPx: Float,
        shelterRightPx: Float,
        groundScreenY: Float,
        cameraOriginX: Float,
        worldScale: Float,
        stormIntensity: Float
    ) {
        val tileSize = RealmLayout.TILE_SIZE.toFloat()
        val firstEarthTile = world.zoneBounds.hellEndTileX + 1
        val lastEarthTile = world.zoneBounds.heavenStartTileX - 1
        val lakeStartTx = world.lakeStartTileX
        val lakeEndTx = world.lakeStartTileX + world.lakeWidthTiles - 1
        val lakeLeftPx = ((world.lakeLeftWorldX - cameraOriginX) * worldScale).coerceIn(earthLeft, earthRight)
        val lakeRightPx = ((world.lakeRightWorldX - cameraOriginX) * worldScale).coerceIn(lakeLeftPx, earthRight)
        val px = maxOf(1f, worldScale.roundToInt().toFloat())

        when (season) {
            WorldSeason.WINTER -> {
                // Hamparan salju berlapis di permukaan rumput Bumi — melompati danau es (punya shader es sendiri)
                // serta lantai dalam gubuk kayu agar bagian dalam gubuk Sarang tetap kering, hangat, dan bebas salju!
                val capH = ((4f + stormIntensity * 2.5f) * worldScale).coerceAtLeast(2f)
                val dryLeft = shelterLeftPx.coerceIn(earthLeft, earthRight)
                val dryRight = shelterRightPx.coerceIn(dryLeft, earthRight)

                fun drawSnowStrip(left: Float, right: Float) {
                    val w = right - left
                    if (w <= 1f) return
                    drawScope.drawRect(
                        color = winterSnowCap,
                        topLeft = Offset(left, groundScreenY - px),
                        size = Size(w, capH),
                        alpha = 0.88f
                    )
                    drawScope.drawRect(
                        color = winterSnowHighlight,
                        topLeft = Offset(left, groundScreenY - px),
                        size = Size(w, px),
                        alpha = 0.94f
                    )
                    drawScope.drawRect(
                        color = winterSnowShadow,
                        topLeft = Offset(left, groundScreenY + capH - px),
                        size = Size(w, px * 1.5f),
                        alpha = 0.55f
                    )
                }

                drawSnowStrip(earthLeft, lakeLeftPx)
                drawSnowStrip(lakeRightPx, dryLeft)
                drawSnowStrip(dryRight, earthRight)
            }
            WorldSeason.SUMMER -> {
                val stripH = (5f * worldScale).coerceAtLeast(2f)
                if (lakeLeftPx > earthLeft + 1f) {
                    drawScope.drawRect(
                        color = summerDryGrassStrip,
                        topLeft = Offset(earthLeft, groundScreenY),
                        size = Size(lakeLeftPx - earthLeft, stripH),
                        alpha = 0.36f
                    )
                }
                if (earthRight > lakeRightPx + 1f) {
                    drawScope.drawRect(
                        color = summerDryGrassStrip,
                        topLeft = Offset(lakeRightPx, groundScreenY),
                        size = Size(earthRight - lakeRightPx, stripH),
                        alpha = 0.36f
                    )
                }
            }
            WorldSeason.SPRING -> {
                for (tx in firstEarthTile..lastEarthTile) {
                    if (tx in lakeStartTx..lakeEndTx) continue
                    val sx = (tx * tileSize - cameraOriginX) * worldScale
                    if (sx + tileSize * worldScale < earthLeft || sx > earthRight) continue
                    val offset1 = ((tx * 7) % 19 + 4) * worldScale
                    val offset2 = ((tx * 13) % 21 + 6) * worldScale
                    val dot = maxOf(2f, 2f * worldScale)
                    drawScope.drawRect(springFlowerA, Offset(sx + offset1, groundScreenY - dot), Size(dot, dot), alpha = 0.88f)
                    if (tx % 2 == 0) {
                        drawScope.drawRect(springFlowerB, Offset(sx + offset2, groundScreenY - dot * 0.8f), Size(dot, dot), alpha = 0.82f)
                    }
                }
            }
            WorldSeason.AUTUMN -> {
                for (tx in firstEarthTile..lastEarthTile) {
                    if (tx in lakeStartTx..lakeEndTx) continue
                    val sx = (tx * tileSize - cameraOriginX) * worldScale
                    if (sx + tileSize * worldScale < earthLeft || sx > earthRight) continue
                    val o1 = ((tx * 11) % 22 + 3) * worldScale
                    val o2 = ((tx * 5) % 20 + 8) * worldScale
                    val lw = maxOf(2.5f, 3f * worldScale)
                    val lh = maxOf(1.5f, 1.5f * worldScale)
                    drawScope.drawRect(autumnLeafA, Offset(sx + o1, groundScreenY + lh * 0.4f), Size(lw, lh), alpha = 0.84f)
                    drawScope.drawRect(autumnLeafB, Offset(sx + o2, groundScreenY - lh * 0.4f), Size(lw, lh), alpha = 0.80f)
                }
            }
        }
    }
}
