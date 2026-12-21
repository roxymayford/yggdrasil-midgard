package com.roxymayford.roxterm.ui.world.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.ui.world.tile.HellArenaPlatform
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

    internal val TREE_BIG_TILE_XS = intArrayOf(16, 22, 55, 104, 116, 133)
    internal val TREE_SMALL_TILE_XS = intArrayOf(3, 35, 41, 70, 92, 99, 111, 124, 138, 149)
    internal val MOSS_ROCK_TILE_XS = intArrayOf(4, 14, 25, 36, 40, 47, 65, 71, 89, 97, 106, 113, 126, 136, 144)
    internal val MOSS_BUSH_TILE_XS = intArrayOf(2, 9, 29, 34, 42, 50, 60, 69, 95, 102, 107, 119, 122, 129, 146)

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

    // Pra-alokasi warna rune obelisk, berkas cahaya senja, & kristal Twilight Bridge/Canopy.
    private val OBELISK_RUNE_GLOW_COLOR = Color(0xFF147E96)
    private val OBELISK_RUNE_OUTER_COLOR = Color(0xFF28D8E8)
    private val OBELISK_RUNE_INNER_COLOR = Color(0xFF66F6FF)
    private val OBELISK_MOTE_CORE_COLOR = Color(0xFF98FFFF)
    private val SHAFT_WARM_GOLD_OUTER = Color(0xFFFFD88A)
    private val SHAFT_WARM_GOLD_CORE = Color(0xFFFFECAF)
    private val SHAFT_LAVENDER_OUTER = Color(0xFFB59CFF)
    private val SHAFT_LAVENDER_CORE = Color(0xFFD9C8FF)
    private val CRYSTAL_CYAN_HALO = Color(0xFF4CE8F4)
    private val CRYSTAL_LAVENDER_BODY = Color(0xFFA888FF)
    private val CRYSTAL_PEARL_CORE = Color(0xFFE8D8FF)

    // Pra-alokasi warna rune panjat emas-amber Knight & atmosfer Frost Citadel Deck C (nol alokasi 60 Hz).
    private val CLIMB_RUNE_GLOW_COLOR = Color(0xFFF5A623)
    private val CLIMB_RUNE_CORE_COLOR = Color(0xFFFFE082)
    private val CLIMB_RUNE_BRIGHT_COLOR = Color(0xFFFFF8DC)
    private val FROST_AURA_COLOR = Color(0xFF4FB8E8)
    private val FROST_RIM_COLOR = Color(0xFF9BE7FF)
    private val FROST_CORE_COLOR = Color(0xFFE8FAFF)
    private val FROST_CRYSTAL_DEEP_COLOR = Color(0xFF2F84C4)
    private const val FROST_SNOWFLAKE_COUNT = 24

    private const val REED_VALLEY_START_TX = RealmLayout.TWILIGHT_REED_START_TX
    private const val REED_VALLEY_END_TX = RealmLayout.TWILIGHT_REED_END_TX + 1
    private const val FLYING_OBELISK_TILE_X = RealmLayout.FLYING_OBELISK_TILE_X
    internal const val FLYING_OBELISK_SCALE = 0.55f
    internal const val FLYING_OBELISK_WORLD_Y = 14f * RealmLayout.TILE_SIZE - 8f
    private const val FLYING_OBELISK_FPS = 8L
    private const val TWO_PI = (PI * 2.0).toFloat()

    /**
     * Menggambar seluruh prop biome Stringstar beserta efek atmosfer senja yang terlihat di viewport:
     * - Monumen melayang (`flying_obelisk`) di atas Pulau Langit Section 5 *Reaper's Citadel* (`tx 19`,
     *   `topRow = 14`, melayang 8 px di atas permukaan dengan skala `0.55f`)
     *   beserta alas lingkaran rune cyan-teal dan partikel energi obelisk yang naik.
     * - Berkas cahaya senja miring (*starlight shafts*) di atas Astral Sanctum (`tx 50..61`),
     *   Twilight Bridge (`tx 75..86`), dan High Starlight Spire (`tx 100..106`).
     * - Pohon cahaya bintang koral (`tree_big`, `tree_small`) tegak tepat di atas permukaan tanah berundak `hellGroundSurfaceYAt(wx)`.
     * - Batu & semak berlumut memahkotai permukaan atas setiap pulau langit (`plat.isFloatingIsland`) serta padang rumput/bukit.
     * - Rangkaian bintang gantung (`hanging_stars`) di bawah pulau langit (`plat.surfaceY + thicknessTiles * 32f - 4f`)
     *   dan jembatan terakota tipis (`plat.surfaceY + 10f`) dengan ayunan horizontal 1 px halus,
     *   serta aksen kristal mutiara senja pada pilar Twilight Bridge (`tx 75, 86`) & bawah pulau Floating Canopy.
     * - Halo bintang keemasan, 3 bintang jatuh senja, kelopak koral melayang, kunang-kunang cahaya bintang,
     *   serta kabut lembah alang-alang *Twilight Bridge* (`tx 76..85`).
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

        // 1. Tiga bintang jatuh senja & berkas cahaya starlight miring (tersembunyi saat reduceFlashing).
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
            drawTwilightStarlightShafts(
                drawScope = drawScope,
                tileSize = tileSize,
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
            // 1b. Monumen obelisk melayang di atas Pulau Langit Section 5 Reaper's Citadel
            // (`tx 19`, skala `0.55f`, 13 frame horizontal 200x400 @ 8 fps) + alas rune & motes energi.
            val obeliskWorldX = FLYING_OBELISK_TILE_X * tileSize + 16f
            val obeliskBaseY = 14f * tileSize
            drawObeliskRunePedestal(
                drawScope = drawScope,
                centerX = obeliskWorldX,
                groundY = obeliskBaseY,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                camRight = camRight,
                camBottom = camBottom,
                worldScale = worldScale,
                timeSec = timeSec,
                reduceFlashing = reduceFlashing
            )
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
                    worldX = obeliskWorldX,
                    worldY = FLYING_OBELISK_WORLD_Y,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    camRight = camRight,
                    camBottom = camBottom,
                    worldScale = worldScale,
                    frameIdx = frameIdx,
                    scale = FLYING_OBELISK_SCALE
                )
            }
            drawObeliskRisingMotes(
                drawScope = drawScope,
                centerX = obeliskWorldX,
                groundY = obeliskBaseY,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                camRight = camRight,
                camBottom = camBottom,
                worldScale = worldScale,
                timeSec = timeSec,
                reduceFlashing = reduceFlashing
            )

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

            // 3. Pohon cahaya bintang koral (`tree_big` & `tree_small`) tertanam +2 px ke rumput berlumut agar akar menapak solid.
            val treeBig = propsBundle["tree_big"]
            if (treeBig != null) {
                for (i in TREE_BIG_TILE_XS.indices) {
                    val wx = TREE_BIG_TILE_XS[i] * tileSize + 16f
                    val wy = world.hellGroundSurfaceYAt(wx) + 2f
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
                    val wy = world.hellGroundSurfaceYAt(wx) + 2f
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
                val bushX = if (plat.sectionIndex == 5) {
                    plat.leftX + platW * 0.14f
                } else if (flip) {
                    plat.leftX + platW * 0.68f
                } else {
                    plat.leftX + platW * 0.32f
                }
                val rockX = if (plat.sectionIndex == 5) {
                    plat.leftX + platW * 0.86f
                } else if (flip) {
                    plat.leftX + platW * 0.40f
                } else {
                    plat.leftX + platW * 0.58f
                }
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

        // 6. Penanda rune panjat emas-amber khusus Knight pada sisi kanan tebing tx 128 & atmosfer Frost Citadel.
        drawKnightClimbWallRunes(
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
        drawFrostCitadelAtmosphere(
            drawScope = drawScope,
            platforms = platforms,
            tileSize = tileSize,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            camRight = camRight,
            camBottom = camBottom,
            worldScale = worldScale,
            timeSec = timeSec,
            reduceFlashing = reduceFlashing
        )

        // 7. Aksen kristal / mutiara lentera senja pada pilar Twilight Bridge (`tx 75, 86`) & bawah Floating Canopy.
        drawTwilightCrystalAccents(
            drawScope = drawScope,
            platforms = platforms,
            tileSize = tileSize,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            camRight = camRight,
            camBottom = camBottom,
            worldScale = worldScale,
            timeSec = timeSec,
            reduceFlashing = reduceFlashing
        )

        // 7. Kabut senja tembus pandang di atas lembah alang-alang Twilight Bridge (`tx 76..85`).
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
        for (layer in 0 until 5) {
            val drift = if (reduceFlashing) {
                0f
            } else {
                sin((timeSec * (0.45f + layer * 0.11f) + layer * 1.7f).toDouble()).toFloat() * 8f
            }
            val wx = valleyLeft + valleyW * (0.10f + layer * 0.20f) + drift
            val wy = valleySurfaceY - 18f + (layer % 2) * 7f
            val w = (64f + (layer % 3) * 18f) * worldScale
            val h = (14f + (layer % 2) * 4f) * worldScale
            val sx = (wx - cameraOriginX) * worldScale - w * 0.5f
            val sy = (wy - cameraOriginY) * worldScale - h * 0.5f
            val mistColor = when (layer) {
                0, 4 -> MIST_DEEP_COLOR.copy(alpha = 0.22f)
                1 -> MIST_MID_COLOR.copy(alpha = 0.18f)
                2 -> MIST_WARM_COLOR.copy(alpha = 0.15f)
                else -> MIST_MID_COLOR.copy(alpha = 0.17f)
            }
            drawScope.drawOval(
                color = mistColor,
                topLeft = Offset(sx, sy),
                size = Size(w, h)
            )
        }
    }

    private fun drawObeliskRunePedestal(
        drawScope: DrawScope,
        centerX: Float,
        groundY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float,
        reduceFlashing: Boolean
    ) {
        val margin = 90f
        if (centerX + margin < cameraOriginX || centerX - margin > camRight ||
            groundY + 32f < cameraOriginY || groundY - 40f > camBottom
        ) {
            return
        }
        val pulse = if (reduceFlashing) {
            0.72f
        } else {
            0.58f + 0.42f * sin((timeSec * 2.1f).toDouble()).toFloat()
        }
        val cx = (centerX - cameraOriginX) * worldScale
        val cy = (groundY - 4f - cameraOriginY) * worldScale

        // Aura lantai teal melebar & cincin rune cyan-teal konsentris.
        val auraW = (136f + 12f * pulse) * worldScale
        val auraH = (24f + 3f * pulse) * worldScale
        drawScope.drawOval(
            color = OBELISK_RUNE_GLOW_COLOR.copy(alpha = 0.20f * pulse),
            topLeft = Offset(cx - auraW * 0.5f, cy - auraH * 0.5f),
            size = Size(auraW, auraH)
        )
        val outerRingW = 96f * worldScale
        val outerRingH = 15f * worldScale
        drawScope.drawOval(
            color = OBELISK_RUNE_OUTER_COLOR.copy(alpha = 0.34f * pulse),
            topLeft = Offset(cx - outerRingW * 0.5f, cy - outerRingH * 0.5f),
            size = Size(outerRingW, outerRingH)
        )
        val innerRingW = 74f * worldScale
        val innerRingH = 10f * worldScale
        drawScope.drawOval(
            color = OBELISK_RUNE_INNER_COLOR.copy(alpha = 0.46f * pulse),
            topLeft = Offset(cx - innerRingW * 0.5f, cy - innerRingH * 0.5f),
            size = Size(innerRingW, innerRingH)
        )

        // 8 titik rune berorbit sepanjang elips alas obelisk.
        val pipSize = maxOf(2f, 2.5f * worldScale)
        val orbitOffset = if (reduceFlashing) 0f else timeSec * 0.55f
        for (k in 0 until 8) {
            val angle = k * (TWO_PI / 8f) + orbitOffset
            val rx = cos(angle.toDouble()).toFloat() * 44f * worldScale
            val ry = sin(angle.toDouble()).toFloat() * 7.5f * worldScale
            drawScope.drawRect(
                color = OBELISK_MOTE_CORE_COLOR.copy(alpha = (0.45f + 0.45f * pulse)),
                topLeft = Offset(cx + rx - pipSize * 0.5f, cy + ry - pipSize * 0.5f),
                size = Size(pipSize, pipSize)
            )
        }
    }

    private fun drawObeliskRisingMotes(
        drawScope: DrawScope,
        centerX: Float,
        groundY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float,
        reduceFlashing: Boolean
    ) {
        val topY = FLYING_OBELISK_WORLD_Y - 340f * FLYING_OBELISK_SCALE
        val spanY = (groundY - 10f - topY).coerceAtLeast(80f)
        if (centerX + 70f < cameraOriginX || centerX - 70f > camRight ||
            groundY + 12f < cameraOriginY || topY - 12f > camBottom
        ) {
            return
        }
        val corePx = maxOf(1.5f, 2.2f * worldScale)
        for (m in 0 until 10) {
            val seed = m * 1.63f + 0.4f
            val progress = if (reduceFlashing) {
                (0.10f + m * 0.09f) % 1f
            } else {
                (timeSec * (0.16f + (m % 3) * 0.03f) + m * 0.11f) % 1f
            }
            val wx = centerX + sin((progress * TWO_PI * 1.5f + seed).toDouble()).toFloat() * (22f + (m % 3) * 9f)
            val wy = (groundY - 10f) - progress * spanY
            if (wx + 8f < cameraOriginX || wx - 8f > camRight ||
                wy + 8f < cameraOriginY || wy - 8f > camBottom
            ) {
                continue
            }
            val fade = when {
                progress < 0.14f -> progress / 0.14f
                progress > 0.78f -> ((1f - progress) / 0.22f).coerceAtLeast(0f)
                else -> 1f
            }
            val sx = (wx - cameraOriginX) * worldScale
            val sy = (wy - cameraOriginY) * worldScale
            drawScope.drawCircle(
                color = OBELISK_RUNE_OUTER_COLOR.copy(alpha = 0.28f * fade),
                radius = 4.6f * worldScale,
                center = Offset(sx, sy)
            )
            drawScope.drawRect(
                color = OBELISK_MOTE_CORE_COLOR.copy(alpha = 0.88f * fade),
                topLeft = Offset(sx - corePx * 0.5f, sy - corePx * 0.5f),
                size = Size(corePx, corePx)
            )
        }
    }

    private fun drawKnightClimbWallRunes(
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
        val wallRightX = (RealmLayout.SKY_CLIMB_WALL_RIGHT_TX + 1) * tileSize
        val startRow = RealmLayout.SKY_CLIMB_WALL_TOP_ROW + 1
        val endRow = RealmLayout.SKY_CLIMB_WALL_BOTTOM_ROW - 1
        val stripTopY = startRow * tileSize
        val stripBottomY = (RealmLayout.SKY_CLIMB_WALL_BOTTOM_ROW + 1) * tileSize

        if (wallRightX + 20f < cameraOriginX || wallRightX - 16f > camRight ||
            stripBottomY + 8f < cameraOriginY || stripTopY - 8f > camBottom
        ) {
            return
        }

        val edgeX = ((wallRightX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val px = maxOf(1.5f, 2f * worldScale)
        val stripPulse = if (reduceFlashing) {
            0.72f
        } else {
            0.55f + 0.45f * sin((timeSec * 1.9f).toDouble()).toFloat()
        }

        // Lajur tipis energi emas-amber pada sisi kanan tebing panjat tx 128.
        drawScope.drawRect(
            color = CLIMB_RUNE_GLOW_COLOR.copy(alpha = 0.24f * stripPulse),
            topLeft = Offset(edgeX - px, (stripTopY - cameraOriginY) * worldScale),
            size = Size(px * 2.5f, (stripBottomY - stripTopY) * worldScale)
        )
        drawScope.drawRect(
            color = CLIMB_RUNE_CORE_COLOR.copy(alpha = 0.48f * stripPulse),
            topLeft = Offset(edgeX - px * 0.4f, (stripTopY - cameraOriginY) * worldScale),
            size = Size(maxOf(1f, 1.2f * worldScale), (stripBottomY - stripTopY) * worldScale)
        )

        // Chevron rune panjat ke atas & suar hangat pada setiap ubin baris 8..14.
        for (row in startRow..endRow) {
            val worldY = row * tileSize + tileSize * 0.5f
            if (worldY + 14f < cameraOriginY || worldY - 14f > camBottom) continue

            val wave = if (reduceFlashing) {
                0.78f
            } else {
                0.42f + 0.58f * (0.5f + 0.5f * sin((timeSec * 3.0f + row * 0.65f).toDouble()).toFloat())
            }
            val cx = ((wallRightX + 6f - cameraOriginX) * worldScale).roundToInt().toFloat()
            val cy = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()

            drawScope.drawCircle(
                color = CLIMB_RUNE_GLOW_COLOR.copy(alpha = 0.22f * wave),
                radius = (8.5f + 1.5f * wave) * worldScale,
                center = Offset(cx, cy)
            )

            // Chevron 5 piksel menunjuk ke atas sebagai penanda jelas jalur panjat Knight.
            val brightColor = CLIMB_RUNE_BRIGHT_COLOR.copy(alpha = 0.92f * wave)
            val coreColor = CLIMB_RUNE_CORE_COLOR.copy(alpha = 0.85f * wave)
            drawScope.drawRect(
                color = brightColor,
                topLeft = Offset(cx - px * 0.5f, cy - 2f * px),
                size = Size(px, px)
            )
            drawScope.drawRect(
                color = coreColor,
                topLeft = Offset(cx - 1.5f * px, cy - px),
                size = Size(px, px)
            )
            drawScope.drawRect(
                color = coreColor,
                topLeft = Offset(cx + 0.5f * px, cy - px),
                size = Size(px, px)
            )
            drawScope.drawRect(
                color = CLIMB_RUNE_GLOW_COLOR.copy(alpha = 0.78f * wave),
                topLeft = Offset(cx - 2.5f * px, cy),
                size = Size(px, px)
            )
            drawScope.drawRect(
                color = CLIMB_RUNE_GLOW_COLOR.copy(alpha = 0.78f * wave),
                topLeft = Offset(cx + 1.5f * px, cy),
                size = Size(px, px)
            )

            // Titik suar kecil menempel pada permukaan batu tebing.
            drawScope.drawRect(
                color = brightColor,
                topLeft = Offset(edgeX - px * 0.3f, cy + 3.2f * px),
                size = Size(px, px)
            )
        }
    }

    private fun drawFrostCitadelAtmosphere(
        drawScope: DrawScope,
        platforms: List<HellArenaPlatform>,
        tileSize: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float,
        reduceFlashing: Boolean
    ) {
        val px = maxOf(1.5f, 2f * worldScale)
        for (i in platforms.indices) {
            val plat = platforms[i]
            if (plat.sectionIndex != 7 || !plat.isFloatingIsland) continue

            val deckLeft = plat.leftX
            val deckRight = plat.rightX
            val deckTopY = plat.surfaceY
            val deckBottomY = plat.surfaceY + plat.thicknessTiles * tileSize
            if (deckRight + 32f < cameraOriginX || deckLeft - 32f > camRight ||
                deckBottomY + 32f < cameraOriginY || deckTopY - 160f > camBottom
            ) {
                continue
            }

            val deckW = deckRight - deckLeft
            val pulse = if (reduceFlashing) {
                0.76f
            } else {
                0.60f + 0.40f * sin((timeSec * 1.45f).toDouble()).toFloat()
            }

            // Aura es glasial lembut di atas dan sekitar permukaan Deck C (Frost Citadel).
            val visLeft = maxOf(deckLeft, cameraOriginX - 48f)
            val visRight = minOf(deckRight, camRight + 48f)
            if (visRight > visLeft) {
                val stripScreenX = (visLeft - cameraOriginX) * worldScale
                val stripScreenW = (visRight - visLeft) * worldScale
                val topScreenY = (deckTopY - cameraOriginY) * worldScale
                drawScope.drawRect(
                    color = FROST_AURA_COLOR.copy(alpha = 0.14f * pulse),
                    topLeft = Offset(stripScreenX, topScreenY - 18f * worldScale),
                    size = Size(stripScreenW, 22f * worldScale)
                )
                drawScope.drawRect(
                    color = FROST_RIM_COLOR.copy(alpha = 0.56f * pulse),
                    topLeft = Offset(stripScreenX, topScreenY - px * 0.6f),
                    size = Size(stripScreenW, maxOf(1.5f, 2.2f * worldScale))
                )
                drawScope.drawRect(
                    color = FROST_CORE_COLOR.copy(alpha = 0.72f * pulse),
                    topLeft = Offset(stripScreenX, topScreenY - px * 0.35f),
                    size = Size(stripScreenW, maxOf(1f, 1.1f * worldScale))
                )
                // Tepi bawah berlapis es biru tua.
                drawScope.drawRect(
                    color = FROST_CRYSTAL_DEEP_COLOR.copy(alpha = 0.42f),
                    topLeft = Offset(stripScreenX, (deckBottomY - 2f - cameraOriginY) * worldScale),
                    size = Size(stripScreenW, maxOf(1.5f, 3f * worldScale))
                )
            }

            // Kabut aura glasial oval halus mengambang di sepanjang arena Deck C.
            for (auraIdx in 0 until 4) {
                val wx = deckLeft + deckW * (0.14f + auraIdx * 0.24f) +
                    if (reduceFlashing) 0f else sin((timeSec * 0.55f + auraIdx * 1.6f).toDouble()).toFloat() * 14f
                val w = 220f * worldScale
                val h = 44f * worldScale
                val sx = (wx - cameraOriginX) * worldScale - w * 0.5f
                val sy = (deckTopY - 10f - cameraOriginY) * worldScale - h * 0.5f
                if (wx + 120f < cameraOriginX || wx - 120f > camRight) continue
                drawScope.drawOval(
                    color = FROST_AURA_COLOR.copy(alpha = 0.11f * pulse),
                    topLeft = Offset(sx, sy),
                    size = Size(w, h)
                )
            }

            // Kristal es di tepi atas & es gantung (icicle) di sisi bawah Deck C setiap 2 ubin.
            val stepPx = tileSize * 2f
            var clusterX = deckLeft + tileSize
            var clusterIdx = 0
            while (clusterX < deckRight - 8f) {
                if (clusterX + 16f >= cameraOriginX && clusterX - 16f <= camRight) {
                    val sx = ((clusterX - cameraOriginX) * worldScale).roundToInt().toFloat()
                    val topY = ((deckTopY - cameraOriginY) * worldScale).roundToInt().toFloat()
                    val botY = ((deckBottomY - cameraOriginY) * worldScale).roundToInt().toFloat()
                    val spireH = (3f + (clusterIdx % 3)) * px
                    val icicleH = (3f + ((clusterIdx + 1) % 3)) * px
                    val crystalGlow = if (reduceFlashing) {
                        0.82f
                    } else {
                        0.66f + 0.34f * sin((timeSec * 2.1f + clusterIdx * 0.9f).toDouble()).toFloat()
                    }

                    // Kristal es atas (lebar dasar + ujung tajam).
                    drawScope.drawRect(
                        color = FROST_CRYSTAL_DEEP_COLOR.copy(alpha = 0.72f),
                        topLeft = Offset(sx - px, topY - spireH * 0.55f),
                        size = Size(px * 2f, spireH * 0.55f)
                    )
                    drawScope.drawRect(
                        color = FROST_RIM_COLOR.copy(alpha = 0.88f * crystalGlow),
                        topLeft = Offset(sx - px * 0.5f, topY - spireH),
                        size = Size(px, spireH)
                    )
                    drawScope.drawRect(
                        color = FROST_CORE_COLOR.copy(alpha = 0.94f * crystalGlow),
                        topLeft = Offset(sx - px * 0.3f, topY - spireH),
                        size = Size(maxOf(1f, px * 0.6f), px)
                    )

                    // Icicle es gantung di bagian bawah pulau langit Deck C.
                    drawScope.drawRect(
                        color = FROST_CRYSTAL_DEEP_COLOR.copy(alpha = 0.74f),
                        topLeft = Offset(sx - px, botY),
                        size = Size(px * 2f, px)
                    )
                    drawScope.drawRect(
                        color = FROST_RIM_COLOR.copy(alpha = 0.82f * crystalGlow),
                        topLeft = Offset(sx - px * 0.5f, botY + px),
                        size = Size(px, icicleH - px)
                    )
                }
                clusterX += stepPx
                clusterIdx += 1
            }

            // Kepingan salju halus yang melayang turun di seluruh arena Frost Citadel Deck C.
            val fallTopY = deckTopY - 148f
            val fallSpanY = 176f
            val flakeSize = maxOf(1.5f, 2.0f * worldScale)
            for (f in 0 until FROST_SNOWFLAKE_COUNT) {
                val seed = f * 2.37f + 0.6f
                val progress = if (reduceFlashing) {
                    (0.12f + f * 0.037f) % 1f
                } else {
                    (timeSec * (0.14f + (f % 4) * 0.03f) + f * 0.137f) % 1f
                }
                val baseX = deckLeft + 12f + ((f + 0.5f) / FROST_SNOWFLAKE_COUNT) * (deckW - 24f)
                val sway = if (reduceFlashing) 0f else sin((progress * TWO_PI + seed).toDouble()).toFloat() * 14f
                val wx = baseX + sway
                val wy = fallTopY + progress * fallSpanY
                if (wx + 8f < cameraOriginX || wx - 8f > camRight ||
                    wy + 8f < cameraOriginY || wy - 8f > camBottom
                ) {
                    continue
                }
                val fade = when {
                    progress < 0.14f -> progress / 0.14f
                    progress > 0.82f -> ((1f - progress) / 0.18f).coerceAtLeast(0f)
                    else -> 1f
                }
                val sx = ((wx - cameraOriginX) * worldScale).roundToInt().toFloat()
                val sy = ((wy - cameraOriginY) * worldScale).roundToInt().toFloat()
                val size = if (f % 3 == 0) flakeSize * 1.4f else flakeSize
                drawScope.drawRect(
                    color = if ((f and 1) == 0) {
                        FROST_CORE_COLOR.copy(alpha = 0.86f * fade)
                    } else {
                        FROST_RIM_COLOR.copy(alpha = 0.68f * fade)
                    },
                    topLeft = Offset(sx, sy),
                    size = Size(size, size)
                )
            }
        }
    }

    private fun drawTwilightStarlightShafts(
        drawScope: DrawScope,
        tileSize: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float
    ) {
        // Berkas cahaya senja miring di Sec 4 Sanctum (`tx 50..61`), Sec 3 Twilight Bridge (`tx 75..86`),
        // dan Sec 2 High Spire (`tx 100..106`).
        drawStarlightShaftPair(
            drawScope = drawScope,
            centerWorldX = 55.5f * tileSize,
            bottomWorldY = 20f * tileSize,
            spanHalfWidth = 5.5f * tileSize,
            isWarmGold = true,
            phase = 0.0f,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            camRight = camRight,
            camBottom = camBottom,
            worldScale = worldScale,
            timeSec = timeSec
        )
        drawStarlightShaftPair(
            drawScope = drawScope,
            centerWorldX = 80.5f * tileSize,
            bottomWorldY = 18.5f * tileSize,
            spanHalfWidth = 5.0f * tileSize,
            isWarmGold = false,
            phase = 1.7f,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            camRight = camRight,
            camBottom = camBottom,
            worldScale = worldScale,
            timeSec = timeSec
        )
        drawStarlightShaftPair(
            drawScope = drawScope,
            centerWorldX = 103.0f * tileSize,
            bottomWorldY = 19f * tileSize,
            spanHalfWidth = 3.0f * tileSize,
            isWarmGold = true,
            phase = 3.1f,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            camRight = camRight,
            camBottom = camBottom,
            worldScale = worldScale,
            timeSec = timeSec
        )
    }

    private fun drawStarlightShaftPair(
        drawScope: DrawScope,
        centerWorldX: Float,
        bottomWorldY: Float,
        spanHalfWidth: Float,
        isWarmGold: Boolean,
        phase: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float
    ) {
        val topWorldY = 24f
        if (centerWorldX + spanHalfWidth + 96f < cameraOriginX ||
            centerWorldX - spanHalfWidth - 96f > camRight ||
            bottomWorldY < cameraOriginY || topWorldY > camBottom
        ) {
            return
        }
        val outerColor = if (isWarmGold) SHAFT_WARM_GOLD_OUTER else SHAFT_LAVENDER_OUTER
        val coreColor = if (isWarmGold) SHAFT_WARM_GOLD_CORE else SHAFT_LAVENDER_CORE
        for (b in 0 until 2) {
            val offsetFrac = if (b == 0) -0.36f else 0.34f
            val shimmer = 0.72f + 0.28f * sin((timeSec * 0.9f + phase + b * 1.9f).toDouble()).toFloat()
            val botX = centerWorldX + spanHalfWidth * offsetFrac
            val topX = botX - 88f
            val start = Offset(
                (topX - cameraOriginX) * worldScale,
                (topWorldY - cameraOriginY) * worldScale
            )
            val end = Offset(
                (botX - cameraOriginX) * worldScale,
                (bottomWorldY - cameraOriginY) * worldScale
            )
            drawScope.drawLine(
                color = outerColor.copy(alpha = 0.055f * shimmer),
                start = start,
                end = end,
                strokeWidth = (56f + b * 14f) * worldScale
            )
            drawScope.drawLine(
                color = coreColor.copy(alpha = 0.045f * shimmer),
                start = start,
                end = end,
                strokeWidth = (22f + b * 6f) * worldScale
            )
        }
    }

    private fun drawTwilightCrystalAccents(
        drawScope: DrawScope,
        platforms: List<HellArenaPlatform>,
        tileSize: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float,
        reduceFlashing: Boolean
    ) {
        // Pilar Twilight Bridge (`tx 75` & `tx 86`, baris 15 & 17).
        val westPillarX = RealmLayout.TWILIGHT_BRIDGE_START_TX * tileSize + 24f
        val eastPillarX = RealmLayout.TWILIGHT_BRIDGE_END_TX * tileSize + 8f
        val upperLanternY = 15.2f * tileSize
        val lowerLanternY = 17.1f * tileSize
        drawCrystalPearl(
            drawScope, westPillarX, upperLanternY, 0.3f,
            cameraOriginX, cameraOriginY, camRight, camBottom, worldScale, timeSec, reduceFlashing
        )
        drawCrystalPearl(
            drawScope, westPillarX, lowerLanternY, 1.4f,
            cameraOriginX, cameraOriginY, camRight, camBottom, worldScale, timeSec, reduceFlashing
        )
        drawCrystalPearl(
            drawScope, eastPillarX, upperLanternY, 2.2f,
            cameraOriginX, cameraOriginY, camRight, camBottom, worldScale, timeSec, reduceFlashing
        )
        drawCrystalPearl(
            drawScope, eastPillarX, lowerLanternY, 3.1f,
            cameraOriginX, cameraOriginY, camRight, camBottom, worldScale, timeSec, reduceFlashing
        )

        // Aksen kristal mutiara di sisi bawah pulau langit Floating Canopy (Section 2).
        for (i in platforms.indices) {
            val plat = platforms[i]
            if (plat.sectionIndex != 2 || !plat.isFloatingIsland) continue
            val undersideY = plat.surfaceY + plat.thicknessTiles * tileSize - 1f
            drawCrystalPearl(
                drawScope, plat.leftX + 14f, undersideY, i * 1.1f + 0.5f,
                cameraOriginX, cameraOriginY, camRight, camBottom, worldScale, timeSec, reduceFlashing
            )
            drawCrystalPearl(
                drawScope, plat.rightX - 14f, undersideY, i * 1.1f + 2.1f,
                cameraOriginX, cameraOriginY, camRight, camBottom, worldScale, timeSec, reduceFlashing
            )
        }
    }

    private fun drawCrystalPearl(
        drawScope: DrawScope,
        wx: Float,
        wy: Float,
        phase: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float,
        timeSec: Float,
        reduceFlashing: Boolean
    ) {
        val margin = 16f
        if (wx + margin < cameraOriginX || wx - margin > camRight ||
            wy + margin < cameraOriginY || wy - margin > camBottom
        ) {
            return
        }
        val pulse = if (reduceFlashing) {
            0.75f
        } else {
            0.60f + 0.40f * sin((timeSec * 2.3f + phase).toDouble()).toFloat()
        }
        val cx = (wx - cameraOriginX) * worldScale
        val cy = (wy - cameraOriginY) * worldScale
        drawScope.drawCircle(
            color = CRYSTAL_CYAN_HALO.copy(alpha = 0.22f * pulse),
            radius = (8.5f + 1.5f * pulse) * worldScale,
            center = Offset(cx, cy)
        )
        val bodyW = 5f * worldScale
        val bodyH = 7f * worldScale
        drawScope.drawRect(
            color = CRYSTAL_LAVENDER_BODY.copy(alpha = 0.85f),
            topLeft = Offset(cx - bodyW * 0.5f, cy - bodyH * 0.5f),
            size = Size(bodyW, bodyH)
        )
        val corePx = 3f * worldScale
        drawScope.drawRect(
            color = CRYSTAL_PEARL_CORE.copy(alpha = 0.95f * pulse),
            topLeft = Offset(cx - corePx * 0.5f, cy - corePx * 0.5f),
            size = Size(corePx, corePx)
        )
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
        frameIdx: Int = 0,
        scale: Float = 1f
    ) {
        val leftWorld = worldX - prop.spec.anchorX * scale
        val topWorld = worldY - prop.spec.anchorY * scale
        val rightWorld = leftWorld + prop.spec.width * scale
        val bottomWorld = topWorld + prop.spec.height * scale

        if (rightWorld < cameraOriginX || leftWorld > camRight ||
            bottomWorld < cameraOriginY || topWorld > camBottom
        ) {
            return
        }

        val dstX = ((leftWorld - cameraOriginX) * worldScale).roundToInt()
        val dstY = ((topWorld - cameraOriginY) * worldScale).roundToInt()
        val dstW = (prop.spec.width * scale * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (prop.spec.height * scale * worldScale).roundToInt().coerceAtLeast(1)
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
