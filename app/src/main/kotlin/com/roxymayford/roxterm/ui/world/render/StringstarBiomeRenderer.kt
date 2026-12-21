package com.roxymayford.roxterm.ui.world.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Perender prop & atmosfer hidup biome *Stringstar Fields* (`tree_big`, `tree_small`,
 * `hanging_stars`, `moss_rock`, `moss_bush`, halo cahaya bintang, bintang jatuh senja,
 * kelopak koral, kunang-kunang, dan kabut lembah alang-alang) bebas alokasi objek di jalur
 * `60 Hz` dengan culling viewport serta `FilterQuality.None` (*Nearest-Neighbor*).
 */
object StringstarBiomeRenderer {

    private val TREE_BIG_TILE_XS = intArrayOf(2, 29, 34, 59, 84, 112)
    private val TREE_SMALL_TILE_XS = intArrayOf(62, 71, 101, 123)
    private val MOSS_ROCK_TILE_XS = intArrayOf(3, 30, 51, 61, 72, 87, 98, 104, 108, 117)
    private val MOSS_BUSH_TILE_XS = intArrayOf(1, 27, 41, 58, 77, 93, 96, 102, 107, 120)

    // Koordinat relatif (dari titik jangkar prop) ujung bintang gantung pada sprite `hanging_stars`, `tree_big`, `tree_small`.
    private val HANGING_STAR_TIP_DX = floatArrayOf(-41f, -25f, 7f, 32f)
    private val HANGING_STAR_TIP_DY = floatArrayOf(34f, 52f, 20f, 82f)
    private val TREE_BIG_STAR_TIP_DX = floatArrayOf(-63f, -27f, 9f, 37f, 55f)
    private val TREE_BIG_STAR_TIP_DY = floatArrayOf(-96f, -50f, -106f, -110f, -80f)
    private val TREE_SMALL_STAR_TIP_DX = floatArrayOf(-36f, -8f, 20f)
    private val TREE_SMALL_STAR_TIP_DY = floatArrayOf(-44f, -50f, -24f)

    // Parameter 3 bintang jatuh senja (periode detik, offset fase detik, fraksi X awal di Stringstar, Y awal, dx, dy).
    private val SHOOTING_PERIOD_SEC = floatArrayOf(7.4f, 9.6f, 11.8f)
    private val SHOOTING_OFFSET_SEC = floatArrayOf(1.2f, 4.7f, 8.3f)
    private val SHOOTING_START_X_FRAC = floatArrayOf(0.20f, 0.56f, 0.84f)
    private val SHOOTING_START_Y = floatArrayOf(58f, 98f, 48f)
    private val SHOOTING_DX = floatArrayOf(148f, -138f, -132f)
    private val SHOOTING_DY = floatArrayOf(46f, 48f, 40f)

    // Pra-alokasi warna atmosfer Stringstar agar nol alokasi heap di onDraw 60 Hz.
    private val STAR_HALO_COLOR = Color(0xFFFFE58F)
    private val FIREFLY_CORE_COLOR = Color(0xFFFFF0A8)
    private val CORAL_PETAL_COLOR = Color(0xFFE88868)
    private val SHOOTING_HEAD_COLOR = Color(0xFFFFFFFF)
    private val MIST_DEEP_COLOR = Color(0xFF2B4268)
    private val MIST_MID_COLOR = Color(0xFF4F547C)
    private val MIST_WARM_COLOR = Color(0xFF8C6274)

    private const val REED_VALLEY_START_TX = 64
    private const val REED_VALLEY_END_TX = 70
    private const val FLYING_OBELISK_TILE_X = 16
    private const val FLYING_OBELISK_WORLD_Y = 18f * RealmLayout.TILE_SIZE
    private const val FLYING_OBELISK_FPS = 8L
    private const val TWO_PI = (PI * 2.0).toFloat()

    /**
     * Menggambar seluruh prop biome Stringstar beserta efek atmosfer senja yang terlihat di viewport:
     * - Monumen melayang (`flying_obelisk`) di tengah arena *Reaper's Citadel* (`tx 16`).
     * - Pohon cahaya bintang koral (`tree_big`, `tree_small`) tegak tepat di atas permukaan tanah berundak `hellGroundSurfaceYAt(wx)`.
     * - Batu & semak berlumut memahkotai permukaan atas setiap pulau langit (`plat.isFloatingIsland`) serta padang rumput/bukit.
     * - Rangkaian bintang gantung (`hanging_stars`) di bawah pulau langit (`plat.surfaceY + thicknessTiles * 32f - 4f`)
     *   dan jembatan terakota tipis (`plat.surfaceY + 10f`) dengan ayunan horizontal 1 px halus.
     * - Halo bintang keemasan, 3 bintang jatuh senja, kelopak koral melayang, kunang-kunang cahaya bintang,
     *   serta kabut lembah alang-alang *Twilight Bridge* (`tx 64..69`).
     */
    fun drawStringstarProps(
        drawScope: DrawScope,
        propsBundle: LoadedStringstarPropsBundle?,
        world: RealmWorld,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        worldScale: Float,
        elapsedMs: Long = 0L,
        reduceFlashing: Boolean = false
    ) {
        val tileSize = RealmLayout.TILE_SIZE.toFloat()
        val camRight = cameraOriginX + visibleWorldW
        val camBottom = cameraOriginY + visibleWorldH
        val hellEndX = world.zoneBounds.hellEndWorldX
        val timeSec = if (reduceFlashing) 0f else elapsedMs * 0.001f

        // 1. Tiga bintang jatuh senja lembut di langit berbintang Stringstar (tersembunyi saat reduceFlashing).
        if (!reduceFlashing) {
            drawTwilightShootingStars(
                drawScope = drawScope,
                hellEndWorldX = hellEndX,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                camRight = camRight,
                camBottom = camBottom,
                worldScale = worldScale,
                timeSec = timeSec
            )
        }

        val platforms = world.hellBattlePlatforms

        if (propsBundle != null) {
            // 1b. Monumen obelisk melayang di tengah arena Reaper's Citadel
            // (`tx 16`, 13 frame horizontal 200x400 @ 8 fps).
            val flyingObelisk = propsBundle["flying_obelisk"]
            if (flyingObelisk != null) {
                val frameCount = maxOf(1, flyingObelisk.bitmap.width / flyingObelisk.spec.width)
                val frameIdx = if (reduceFlashing || frameCount <= 1) {
                    0
                } else {
                    ((elapsedMs.coerceAtLeast(0L) * FLYING_OBELISK_FPS / 1000L) % frameCount).toInt()
                }
                drawPropAt(
                    drawScope = drawScope,
                    prop = flyingObelisk,
                    worldX = FLYING_OBELISK_TILE_X * tileSize + 16f,
                    worldY = FLYING_OBELISK_WORLD_Y,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    camRight = camRight,
                    camBottom = camBottom,
                    worldScale = worldScale,
                    frameIdx = frameIdx
                )
            }

            // 2. Batu & semak berlumut di permukaan padang rumput & bukit berundak Stringstar.
            val mossBush = propsBundle["moss_bush"]
            if (mossBush != null) {
                for (i in MOSS_BUSH_TILE_XS.indices) {
                    val wx = MOSS_BUSH_TILE_XS[i] * tileSize + 16f
                    val wy = world.hellGroundSurfaceYAt(wx)
                    drawPropAt(
                        drawScope = drawScope,
                        prop = mossBush,
                        worldX = wx,
                        worldY = wy,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        camRight = camRight,
                        camBottom = camBottom,
                        worldScale = worldScale
                    )
                }
            }

            val mossRock = propsBundle["moss_rock"]
            if (mossRock != null) {
                for (i in MOSS_ROCK_TILE_XS.indices) {
                    val wx = MOSS_ROCK_TILE_XS[i] * tileSize + 16f
                    val wy = world.hellGroundSurfaceYAt(wx)
                    drawPropAt(
                        drawScope = drawScope,
                        prop = mossRock,
                        worldX = wx,
                        worldY = wy,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        camRight = camRight,
                        camBottom = camBottom,
                        worldScale = worldScale
                    )
                }
            }

            // 3. Pohon cahaya bintang koral (`tree_big` & `tree_small`) menempel rata pada bukit berundak & padang rumput.
            val treeBig = propsBundle["tree_big"]
            if (treeBig != null) {
                for (i in TREE_BIG_TILE_XS.indices) {
                    val wx = TREE_BIG_TILE_XS[i] * tileSize + 16f
                    val wy = world.hellGroundSurfaceYAt(wx)
                    drawPropAt(
                        drawScope = drawScope,
                        prop = treeBig,
                        worldX = wx,
                        worldY = wy,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        camRight = camRight,
                        camBottom = camBottom,
                        worldScale = worldScale
                    )
                    drawStarHalosForAnchor(
                        drawScope = drawScope,
                        anchorWorldX = wx,
                        anchorWorldY = wy,
                        offsetsX = TREE_BIG_STAR_TIP_DX,
                        offsetsY = TREE_BIG_STAR_TIP_DY,
                        phaseSeed = i * 1.4f,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        camRight = camRight,
                        camBottom = camBottom,
                        worldScale = worldScale,
                        timeSec = timeSec,
                        reduceFlashing = reduceFlashing
                    )
                }
            }

            val treeSmall = propsBundle["tree_small"]
            if (treeSmall != null) {
                for (i in TREE_SMALL_TILE_XS.indices) {
                    val wx = TREE_SMALL_TILE_XS[i] * tileSize + 16f
                    val wy = world.hellGroundSurfaceYAt(wx)
                    drawPropAt(
                        drawScope = drawScope,
                        prop = treeSmall,
                        worldX = wx,
                        worldY = wy,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        camRight = camRight,
                        camBottom = camBottom,
                        worldScale = worldScale
                    )
                    drawStarHalosForAnchor(
                        drawScope = drawScope,
                        anchorWorldX = wx,
                        anchorWorldY = wy,
                        offsetsX = TREE_SMALL_STAR_TIP_DX,
                        offsetsY = TREE_SMALL_STAR_TIP_DY,
                        phaseSeed = i * 1.9f + 2.3f,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        camRight = camRight,
                        camBottom = camBottom,
                        worldScale = worldScale,
                        timeSec = timeSec,
                        reduceFlashing = reduceFlashing
                    )
                }
            }

            // 4. Mahkota batu ungu & semak berlumut di permukaan atas setiap pulau langit (`plat.isFloatingIsland`).
            for (i in platforms.indices) {
                val plat = platforms[i]
                if (!plat.isFloatingIsland) continue
                val platW = plat.rightX - plat.leftX
                val flip = (i and 1) != 0
                val bushX = if (flip) plat.leftX + platW * 0.68f else plat.leftX + platW * 0.32f
                val rockX = if (flip) plat.leftX + platW * 0.40f else plat.leftX + platW * 0.58f
                if (mossBush != null) {
                    drawPropAt(
                        drawScope = drawScope,
                        prop = mossBush,
                        worldX = bushX,
                        worldY = plat.surfaceY,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        camRight = camRight,
                        camBottom = camBottom,
                        worldScale = worldScale
                    )
                }
                if (mossRock != null) {
                    drawPropAt(
                        drawScope = drawScope,
                        prop = mossRock,
                        worldX = rockX,
                        worldY = plat.surfaceY,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        camRight = camRight,
                        camBottom = camBottom,
                        worldScale = worldScale
                    )
                }
            }

            // 5. Bintang gantung (`hanging_stars`) di sisi bawah pulau langit & jembatan terakota + halo bintang berdenyut.
            val hangingStars = propsBundle["hanging_stars"]
            if (hangingStars != null) {
                for (i in platforms.indices) {
                    val plat = platforms[i]
                    val platW = plat.rightX - plat.leftX
                    val undersideY = if (plat.isFloatingIsland) {
                        plat.surfaceY + plat.thicknessTiles * tileSize - 4f
                    } else {
                        plat.surfaceY + 10f
                    }
                    if (platW >= 160f) {
                        val phaseA = i * 1.37f
                        val swayA = computeHangingSwayX(timeSec, phaseA, reduceFlashing)
                        val wxA = plat.leftX + platW * 0.28f + swayA
                        drawPropAt(
                            drawScope = drawScope,
                            prop = hangingStars,
                            worldX = wxA,
                            worldY = undersideY,
                            cameraOriginX = cameraOriginX,
                            cameraOriginY = cameraOriginY,
                            camRight = camRight,
                            camBottom = camBottom,
                            worldScale = worldScale
                        )
                        drawStarHalosForAnchor(
                            drawScope = drawScope,
                            anchorWorldX = wxA,
                            anchorWorldY = undersideY,
                            offsetsX = HANGING_STAR_TIP_DX,
                            offsetsY = HANGING_STAR_TIP_DY,
                            phaseSeed = phaseA,
                            cameraOriginX = cameraOriginX,
                            cameraOriginY = cameraOriginY,
                            camRight = camRight,
                            camBottom = camBottom,
                            worldScale = worldScale,
                            timeSec = timeSec,
                            reduceFlashing = reduceFlashing
                        )

                        val phaseB = i * 1.37f + 2.15f
                        val swayB = computeHangingSwayX(timeSec, phaseB, reduceFlashing)
                        val wxB = plat.leftX + platW * 0.72f + swayB
                        drawPropAt(
                            drawScope = drawScope,
                            prop = hangingStars,
                            worldX = wxB,
                            worldY = undersideY,
                            cameraOriginX = cameraOriginX,
                            cameraOriginY = cameraOriginY,
                            camRight = camRight,
                            camBottom = camBottom,
                            worldScale = worldScale
                        )
                        drawStarHalosForAnchor(
                            drawScope = drawScope,
                            anchorWorldX = wxB,
                            anchorWorldY = undersideY,
                            offsetsX = HANGING_STAR_TIP_DX,
                            offsetsY = HANGING_STAR_TIP_DY,
                            phaseSeed = phaseB,
                            cameraOriginX = cameraOriginX,
                            cameraOriginY = cameraOriginY,
                            camRight = camRight,
                            camBottom = camBottom,
                            worldScale = worldScale,
                            timeSec = timeSec,
                            reduceFlashing = reduceFlashing
                        )
                    } else {
                        val phase = i * 1.53f + 0.7f
                        val sway = computeHangingSwayX(timeSec, phase, reduceFlashing)
                        val wx = plat.leftX + platW * 0.5f + sway
                        drawPropAt(
                            drawScope = drawScope,
                            prop = hangingStars,
                            worldX = wx,
                            worldY = undersideY,
                            cameraOriginX = cameraOriginX,
                            cameraOriginY = cameraOriginY,
                            camRight = camRight,
                            camBottom = camBottom,
                            worldScale = worldScale
                        )
                        drawStarHalosForAnchor(
                            drawScope = drawScope,
                            anchorWorldX = wx,
                            anchorWorldY = undersideY,
                            offsetsX = HANGING_STAR_TIP_DX,
                            offsetsY = HANGING_STAR_TIP_DY,
                            phaseSeed = phase,
                            cameraOriginX = cameraOriginX,
                            cameraOriginY = cameraOriginY,
                            camRight = camRight,
                            camBottom = camBottom,
                            worldScale = worldScale,
                            timeSec = timeSec,
                            reduceFlashing = reduceFlashing
                        )
                    }
                }
            }
        }

        // 6. Kabut senja tembus pandang di atas lembah alang-alang Twilight Bridge (`tx 64..69`).
        drawReedValleyTwilightMist(
            drawScope = drawScope,
            tileSize = tileSize,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            camRight = camRight,
            camBottom = camBottom,
            worldScale = worldScale,
            timeSec = timeSec,
            reduceFlashing = reduceFlashing
        )

        // 7. Kelopak bunga koral melayang & kunang-kunang cahaya bintang di sekitar tajuk pohon serta pulau langit.
        drawCoralBlossomPetals(
            drawScope = drawScope,
            world = world,
            tileSize = tileSize,
            hellEndWorldX = hellEndX,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            camRight = camRight,
            camBottom = camBottom,
            worldScale = worldScale,
            timeSec = timeSec,
            reduceFlashing = reduceFlashing
        )

        drawStarlightFireflies(
            drawScope = drawScope,
            world = world,
            tileSize = tileSize,
            hellEndWorldX = hellEndX,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            camRight = camRight,
            camBottom = camBottom,
            worldScale = worldScale,
            timeSec = timeSec,
            reduceFlashing = reduceFlashing
        )
    }

    private fun computeHangingSwayX(timeSec: Float, phase: Float, reduceFlashing: Boolean): Float {
        if (reduceFlashing) return 0f
        return sin((timeSec * 1.45f + phase).toDouble()).toFloat() * 1.0f
    }

    private fun drawStarHalosForAnchor(
        drawScope: DrawScope,
        anchorWorldX: Float,
        anchorWorldY: Float,
        offsetsX: FloatArray,
        offsetsY: FloatArray,
        phaseSeed: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float,
        reduceFlashing: Boolean
    ) {
        val margin = 14f
        for (i in offsetsX.indices) {
            val wx = anchorWorldX + offsetsX[i]
            val wy = anchorWorldY + offsetsY[i]
            if (wx + margin < cameraOriginX || wx - margin > camRight ||
                wy + margin < cameraOriginY || wy - margin > camBottom
            ) {
                continue
            }
            val pulse = if (reduceFlashing) {
                0.72f
            } else {
                0.55f + 0.45f * sin((timeSec * 2.4f + phaseSeed + i * 1.31f).toDouble()).toFloat()
            }
            val cx = (wx - cameraOriginX) * worldScale
            val cy = (wy - cameraOriginY) * worldScale
            val outerR = (7.5f + 1.5f * pulse) * worldScale
            drawScope.drawCircle(
                color = STAR_HALO_COLOR.copy(alpha = 0.13f * pulse),
                radius = outerR,
                center = Offset(cx, cy)
            )
            // Silang kilau berlian 4-arah di pusat bintang.
            val armHalf = (4.0f + 1.0f * pulse) * worldScale
            val armThick = maxOf(1f, 1.5f * worldScale)
            drawScope.drawRect(
                color = STAR_HALO_COLOR.copy(alpha = 0.28f * pulse),
                topLeft = Offset(cx - armHalf, cy - armThick * 0.5f),
                size = Size(armHalf * 2f, armThick)
            )
            drawScope.drawRect(
                color = STAR_HALO_COLOR.copy(alpha = 0.28f * pulse),
                topLeft = Offset(cx - armThick * 0.5f, cy - armHalf),
                size = Size(armThick, armHalf * 2f)
            )
            val coreSize = 2.6f * worldScale
            drawScope.drawRect(
                color = FIREFLY_CORE_COLOR.copy(alpha = 0.38f * pulse),
                topLeft = Offset(cx - coreSize * 0.5f, cy - coreSize * 0.5f),
                size = Size(coreSize, coreSize)
            )
        }
    }

    private fun drawTwilightShootingStars(
        drawScope: DrawScope,
        hellEndWorldX: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float
    ) {
        if (hellEndWorldX <= 96f) return
        val px = maxOf(1f, worldScale.roundToInt().toFloat())
        for (i in SHOOTING_PERIOD_SEC.indices) {
            val period = SHOOTING_PERIOD_SEC[i]
            val localT = (timeSec + SHOOTING_OFFSET_SEC[i]) % period
            val streakDur = 0.95f
            if (localT > streakDur) continue

            val u = (localT / streakDur).coerceIn(0f, 1f)
            val eased = 1f - (1f - u) * (1f - u)
            val envelope = when {
                u < 0.16f -> u / 0.16f
                u > 0.62f -> ((1f - u) / 0.38f).coerceAtLeast(0f)
                else -> 1f
            }
            if (envelope <= 0.02f) continue

            val startX = (hellEndWorldX * SHOOTING_START_X_FRAC[i]).coerceIn(48f, hellEndWorldX - 48f)
            val startY = SHOOTING_START_Y[i]
            val dx = SHOOTING_DX[i]
            val dy = SHOOTING_DY[i]
            val headX = (startX + dx * eased).coerceAtMost(hellEndWorldX - 18f)
            val headY = startY + dy * eased

            if (headX + 48f < cameraOriginX || headX - 48f > camRight ||
                headY + 32f < cameraOriginY || headY - 32f > camBottom
            ) {
                continue
            }

            // 5 segmen jejak piksel dari ekor ke kepala bintang jatuh.
            for (seg in 4 downTo 0) {
                val frac = seg * 0.055f
                val sxWorld = headX - dx * frac
                val syWorld = headY - dy * frac
                if (sxWorld <= 8f || sxWorld >= hellEndWorldX - 12f) continue
                val sx = ((sxWorld - cameraOriginX) * worldScale).roundToInt().toFloat()
                val sy = ((syWorld - cameraOriginY) * worldScale).roundToInt().toFloat()
                val segAlpha = envelope * (1f - seg * 0.18f)
                val segColor = when (seg) {
                    0 -> SHOOTING_HEAD_COLOR.copy(alpha = 0.92f * segAlpha)
                    1 -> FIREFLY_CORE_COLOR.copy(alpha = 0.78f * segAlpha)
                    2 -> STAR_HALO_COLOR.copy(alpha = 0.56f * segAlpha)
                    else -> CORAL_PETAL_COLOR.copy(alpha = 0.38f * segAlpha)
                }
                val segSize = if (seg == 0) px * 2f else px * 1.4f
                drawScope.drawRect(
                    color = segColor,
                    topLeft = Offset(sx, sy),
                    size = Size(segSize, segSize)
                )
            }
        }
    }

    private fun drawReedValleyTwilightMist(
        drawScope: DrawScope,
        tileSize: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float,
        reduceFlashing: Boolean
    ) {
        val valleyLeft = REED_VALLEY_START_TX * tileSize
        val valleyRight = REED_VALLEY_END_TX * tileSize
        val valleySurfaceY = RealmLayout.GROUND_SURFACE_ROW * tileSize
        if (valleyRight + 24f < cameraOriginX || valleyLeft - 24f > camRight ||
            valleySurfaceY + 18f < cameraOriginY || valleySurfaceY - 52f > camBottom
        ) {
            return
        }

        val valleyW = valleyRight - valleyLeft
        for (layer in 0 until 4) {
            val drift = if (reduceFlashing) {
                0f
            } else {
                sin((timeSec * (0.45f + layer * 0.12f) + layer * 1.7f).toDouble()).toFloat() * 7f
            }
            val wx = valleyLeft + valleyW * (0.14f + layer * 0.22f) + drift
            val wy = valleySurfaceY - 18f + (layer % 2) * 7f
            val w = (58f + (layer % 3) * 16f) * worldScale
            val h = (14f + (layer % 2) * 4f) * worldScale
            val sx = (wx - cameraOriginX) * worldScale - w * 0.5f
            val sy = (wy - cameraOriginY) * worldScale - h * 0.5f
            val mistColor = when (layer) {
                0 -> MIST_DEEP_COLOR.copy(alpha = 0.22f)
                1 -> MIST_MID_COLOR.copy(alpha = 0.18f)
                2 -> MIST_WARM_COLOR.copy(alpha = 0.14f)
                else -> MIST_MID_COLOR.copy(alpha = 0.16f)
            }
            drawScope.drawOval(
                color = mistColor,
                topLeft = Offset(sx, sy),
                size = Size(w, h)
            )
        }
    }

    private fun drawCoralBlossomPetals(
        drawScope: DrawScope,
        world: RealmWorld,
        tileSize: Float,
        hellEndWorldX: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float,
        reduceFlashing: Boolean
    ) {
        val petalW = maxOf(1.5f, 2f * worldScale)
        val petalH = maxOf(1f, 1.5f * worldScale)
        val bigCount = TREE_BIG_TILE_XS.size
        val smallCount = TREE_SMALL_TILE_XS.size
        val totalTrees = bigCount + smallCount

        for (treeIdx in 0 until totalTrees) {
            val isBig = treeIdx < bigCount
            val tx = if (isBig) TREE_BIG_TILE_XS[treeIdx] else TREE_SMALL_TILE_XS[treeIdx - bigCount]
            val anchorX = tx * tileSize + 16f
            val anchorY = world.hellGroundSurfaceYAt(anchorX)
            val canopyTopY = if (isBig) anchorY - 220f else anchorY - 106f
            val spreadX = if (isBig) 78f else 38f
            val fallSpanY = if (isBig) 140f else 84f
            val petalsPerTree = if (isBig) 4 else 2

            for (p in 0 until petalsPerTree) {
                val seed = treeIdx * 3.17f + p * 1.93f
                val progress = if (reduceFlashing) {
                    (0.22f + p * 0.23f) % 1f
                } else {
                    ((timeSec * (0.14f + (p and 1) * 0.04f) + seed * 0.27f) % 1f)
                }
                val swayX = sin((progress * TWO_PI + seed).toDouble()).toFloat() * 14f +
                    cos((seed * 2.1f).toDouble()).toFloat() * spreadX * 0.65f
                val wx = anchorX + swayX
                val wy = canopyTopY + progress * fallSpanY
                if (wx >= hellEndWorldX - 8f || wx < 8f) continue
                if (wx + 8f < cameraOriginX || wx - 8f > camRight ||
                    wy + 8f < cameraOriginY || wy - 8f > camBottom
                ) {
                    continue
                }

                val edgeFade = when {
                    progress < 0.12f -> progress / 0.12f
                    progress > 0.80f -> ((1f - progress) / 0.20f).coerceAtLeast(0f)
                    else -> 1f
                }
                val sx = (wx - cameraOriginX) * worldScale
                val sy = (wy - cameraOriginY) * worldScale
                drawScope.drawRect(
                    color = CORAL_PETAL_COLOR.copy(alpha = 0.78f * edgeFade),
                    topLeft = Offset(sx, sy),
                    size = Size(petalW, petalH)
                )
            }
        }
    }

    private fun drawStarlightFireflies(
        drawScope: DrawScope,
        world: RealmWorld,
        tileSize: Float,
        hellEndWorldX: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float,
        reduceFlashing: Boolean
    ) {
        val corePx = maxOf(1.5f, 1.8f * worldScale)
        val platforms = world.hellBattlePlatforms
        // Kunang-kunang di sekitar pulau langit.
        for (i in platforms.indices) {
            val plat = platforms[i]
            if (!plat.isFloatingIsland) continue
            val centerX = (plat.leftX + plat.rightX) * 0.5f
            val spanX = (plat.rightX - plat.leftX) * 0.48f
            for (f in 0 until 3) {
                val seed = i * 2.71f + f * 1.87f
                val wx = centerX + sin((timeSec * 0.65f + seed).toDouble()).toFloat() * spanX
                val wy = plat.surfaceY - 14f + cos((timeSec * 0.92f + seed * 1.3f).toDouble()).toFloat() * 26f
                drawFireflyPoint(
                    drawScope = drawScope,
                    wx = wx,
                    wy = wy,
                    seed = seed,
                    hellEndWorldX = hellEndWorldX,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    camRight = camRight,
                    camBottom = camBottom,
                    worldScale = worldScale,
                    corePx = corePx,
                    timeSec = timeSec,
                    reduceFlashing = reduceFlashing
                )
            }
        }

        // Kunang-kunang tambahan di sekitar tajuk pohon besar Stringstar.
        for (i in TREE_BIG_TILE_XS.indices) {
            val anchorX = TREE_BIG_TILE_XS[i] * tileSize + 16f
            val anchorY = world.hellGroundSurfaceYAt(anchorX) - 120f
            for (f in 0 until 2) {
                val seed = i * 3.41f + f * 2.13f + 5.1f
                val wx = anchorX + cos((timeSec * 0.58f + seed).toDouble()).toFloat() * 66f
                val wy = anchorY + sin((timeSec * 0.86f + seed * 1.2f).toDouble()).toFloat() * 34f
                drawFireflyPoint(
                    drawScope = drawScope,
                    wx = wx,
                    wy = wy,
                    seed = seed,
                    hellEndWorldX = hellEndWorldX,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    camRight = camRight,
                    camBottom = camBottom,
                    worldScale = worldScale,
                    corePx = corePx,
                    timeSec = timeSec,
                    reduceFlashing = reduceFlashing
                )
            }
        }
    }

    private fun drawFireflyPoint(
        drawScope: DrawScope,
        wx: Float,
        wy: Float,
        seed: Float,
        hellEndWorldX: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        corePx: Float,
        timeSec: Float,
        reduceFlashing: Boolean
    ) {
        if (wx >= hellEndWorldX - 8f || wx < 8f) return
        if (wx + 10f < cameraOriginX || wx - 10f > camRight ||
            wy + 10f < cameraOriginY || wy - 10f > camBottom
        ) {
            return
        }
        val glow = if (reduceFlashing) {
            0.70f
        } else {
            0.35f + 0.65f * (0.5f + 0.5f * sin((timeSec * 2.6f + seed * 1.9f).toDouble()).toFloat())
        }
        val sx = (wx - cameraOriginX) * worldScale
        val sy = (wy - cameraOriginY) * worldScale
        drawScope.drawCircle(
            color = STAR_HALO_COLOR.copy(alpha = 0.22f * glow),
            radius = 4.2f * worldScale,
            center = Offset(sx, sy)
        )
        drawScope.drawRect(
            color = FIREFLY_CORE_COLOR.copy(alpha = 0.90f * glow),
            topLeft = Offset(sx - corePx * 0.5f, sy - corePx * 0.5f),
            size = Size(corePx, corePx)
        )
    }

    private fun drawPropAt(
        drawScope: DrawScope,
        prop: LoadedStringstarProp,
        worldX: Float,
        worldY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        frameIdx: Int = 0
    ) {
        val leftWorld = worldX - prop.spec.anchorX
        val topWorld = worldY - prop.spec.anchorY
        val rightWorld = leftWorld + prop.spec.width
        val bottomWorld = topWorld + prop.spec.height

        if (rightWorld < cameraOriginX || leftWorld > camRight ||
            bottomWorld < cameraOriginY || topWorld > camBottom
        ) {
            return
        }

        val dstX = ((leftWorld - cameraOriginX) * worldScale).roundToInt()
        val dstY = ((topWorld - cameraOriginY) * worldScale).roundToInt()
        val dstW = (prop.spec.width * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (prop.spec.height * worldScale).roundToInt().coerceAtLeast(1)
        val maxSrcX = (prop.bitmap.width - prop.spec.width).coerceAtLeast(0)
        val srcX = (frameIdx * prop.spec.width).coerceIn(0, maxSrcX)

        drawScope.drawImage(
            image = prop.bitmap,
            srcOffset = IntOffset(srcX, 0),
            srcSize = IntSize(prop.spec.width, prop.spec.height),
            dstOffset = IntOffset(dstX, dstY),
            dstSize = IntSize(dstW, dstH),
            filterQuality = FilterQuality.None
        )
    }
}
