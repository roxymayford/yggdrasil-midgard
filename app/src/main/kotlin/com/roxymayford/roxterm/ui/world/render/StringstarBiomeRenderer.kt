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
 * Perender prop & atmosfer hidup biome *Stringstar Fields* (`240×32` grand realm):
 * - Seluruh 17 prop PNG crisp `2x` (*Nearest-Neighbor*): `tree_big`, `tree_small`, `hanging_stars`,
 *   `hanging_stars_short`, `hanging_stars_tall`, `moss_mound`, `moss_rock`, `moss_bush`,
 *   `moss_cliff_stone`, `coral_wildflowers`, `red_grass_tuft`, `terracotta_bracket_ledge`,
 *   `twisted_red_tree`, `twisted_shadow_tree`, `crimson_altar_sign`, `gothic_pillar`, `flying_obelisk`.
 * - Atmosfer senja bersih tanpa balok cahaya diagonal kasar: bintang berkedip lembut, bintang jatuh,
 *   kelopak koral, kunang-kunang keemasan, kabut lembah alang-alang, rune panjat emas Knight,
 *   serta atmosfer glasial Frost Citadel Deck C — nol alokasi heap pada jalur `60 Hz`.
 */
object StringstarBiomeRenderer {

    // Koordinat penempatan nol-tumpang-tindih terhadap pulau langit, menara panjat, dan lembah lava (240x32).
    internal val TREE_BIG_TILE_XS = intArrayOf(5, 48, 57, 98, 145, 168, 223, 232)
    internal val TREE_SMALL_TILE_XS = intArrayOf(20, 32, 77, 154, 190)
    internal val MOSS_MOUND_TILE_XS = intArrayOf(
        4, 24, 46, 55, 76, 97, 132, 144, 155, 169, 179, 191, 205, 221, 230
    )
    internal val MOSS_ROCK_TILE_XS = intArrayOf(
        3, 16, 28, 37, 45, 59, 68, 81, 96, 104, 125, 130, 142, 152, 165, 176, 188, 200, 215, 226, 234
    )
    internal val MOSS_BUSH_TILE_XS = intArrayOf(
        2, 7, 20, 32, 41, 49, 58, 63, 72, 84, 99, 105, 124, 136, 147, 157, 171, 182, 193, 208, 218, 229, 235
    )
    internal val MOSS_CLIFF_STONE_TILE_XS = intArrayOf(
        12, 26, 40, 62, 78, 90, 131, 143, 160, 175, 196, 207, 225, 235
    )
    internal val CORAL_WILDFLOWERS_TILE_XS = intArrayOf(
        6, 15, 29, 39, 47, 56, 67, 79, 92, 100, 105, 124, 134, 141, 148,
        153, 162, 167, 173, 180, 189, 199, 209, 219, 224, 228, 233
    )
    internal val RED_GRASS_TUFT_TILE_XS = intArrayOf(
        10, 22, 36, 52, 64, 74, 88, 104, 106, 123, 125,
        137, 146, 158, 166, 178, 192, 202, 213, 222, 231, 236
    )

    // Aksen gotik-koral khusus Sec 4 (Demon Lord's Sanctum) & Sec 5 (Reaper's Citadel).
    internal val TWISTED_RED_TREE_TILE_XS = intArrayOf(3, 46, 54, 96, 19, 71)
    internal val TWISTED_SHADOW_TREE_TILE_XS = intArrayOf(7, 50, 59, 101, 33, 84)
    internal val CRIMSON_ALTAR_SIGN_TILE_XS = intArrayOf(18, 61, 83, 94)
    internal val GOTHIC_PILLAR_TILE_XS = intArrayOf(8, 44, 53, 102)

    // Koordinat relatif (dari jangkar prop) ujung bintang gantung pada setiap sprite bintang.
    private val HANGING_STAR_TIP_DX = floatArrayOf(-41f, -25f, 7f, 29f, 37f)
    private val HANGING_STAR_TIP_DY = floatArrayOf(34f, 52f, 20f, 86f, 70f)
    private val HANGING_SHORT_TIP_DX = floatArrayOf(-22f, 22f)
    private val HANGING_SHORT_TIP_DY = floatArrayOf(20f, 34f)
    private val HANGING_TALL_TIP_DX = floatArrayOf(-40f, -24f, -2f, 20f, 28f)
    private val HANGING_TALL_TIP_DY = floatArrayOf(82f, 100f, 66f, 130f, 114f)
    private val TREE_BIG_STAR_TIP_DX = floatArrayOf(-63f, -27f, 9f, 37f, 55f)
    private val TREE_BIG_STAR_TIP_DY = floatArrayOf(-96f, -50f, -106f, -110f, -80f)
    private val TREE_SMALL_STAR_TIP_DX = floatArrayOf(-36f, -8f, 20f)
    private val TREE_SMALL_STAR_TIP_DY = floatArrayOf(-44f, -50f, -24f)

    // Parameter 3 bintang jatuh senja (periode detik, offset fase, fraksi X, Y awal, dx, dy).
    private val SHOOTING_PERIOD_SEC = floatArrayOf(7.4f, 9.6f, 11.8f)
    private val SHOOTING_OFFSET_SEC = floatArrayOf(1.2f, 4.7f, 8.3f)
    private val SHOOTING_START_X_FRAC = floatArrayOf(0.20f, 0.56f, 0.84f)
    private val SHOOTING_START_Y = floatArrayOf(148f, 198f, 128f)
    private val SHOOTING_DX = floatArrayOf(148f, -138f, -132f)
    private val SHOOTING_DY = floatArrayOf(46f, 48f, 40f)

    // Pra-alokasi warna atmosfer Stringstar agar nol alokasi heap di onDraw 60 Hz.
    private val STAR_HALO_COLOR = Color(0xFFFFE58F)
    private val FIREFLY_CORE_COLOR = Color(0xFFFFF0A8)
    private val CORAL_PETAL_COLOR = Color(0xFFE88868)
    private val MOTE_TWILIGHT_COLOR = Color(0xFF9ED0FF)
    private val SHOOTING_HEAD_COLOR = Color(0xFFFFFFFF)
    private val MIST_DEEP_COLOR = Color(0xFF2B4268)
    private val MIST_MID_COLOR = Color(0xFF3E5E8C)
    private val MIST_WARM_COLOR = Color(0xFF6B658E)

    // Pra-alokasi warna rune obelisk & kristal Twilight Bridge / Floating Canopy.
    private val OBELISK_RUNE_GLOW_COLOR = Color(0xFF147E96)
    private val OBELISK_RUNE_OUTER_COLOR = Color(0xFF28D8E8)
    private val OBELISK_RUNE_INNER_COLOR = Color(0xFF66F6FF)
    private val OBELISK_MOTE_CORE_COLOR = Color(0xFF98FFFF)
    private val CRYSTAL_CYAN_HALO = Color(0xFF4CE8F4)
    private val CRYSTAL_LAVENDER_BODY = Color(0xFFA888FF)
    private val CRYSTAL_PEARL_CORE = Color(0xFFE8D8FF)

    // Pra-alokasi warna rune panjat emas-amber Knight & atmosfer Frost Citadel Deck C.
    private val CLIMB_RUNE_GLOW_COLOR = Color(0xFFF5A623)
    private val CLIMB_RUNE_CORE_COLOR = Color(0xFFFFE082)
    private val CLIMB_RUNE_BRIGHT_COLOR = Color(0xFFFFF8DC)
    private val FROST_AURA_COLOR = Color(0xFF4FB8E8)
    private val FROST_RIM_COLOR = Color(0xFF9BE7FF)
    private val FROST_CORE_COLOR = Color(0xFFE8FAFF)
    private val FROST_CRYSTAL_DEEP_COLOR = Color(0xFF2F84C4)
    private const val FROST_SNOWFLAKE_COUNT = 28

    private const val REED_VALLEY_START_TX = RealmLayout.TWILIGHT_REED_START_TX
    private const val REED_VALLEY_END_TX = RealmLayout.TWILIGHT_REED_END_TX + 1
    private const val FLYING_OBELISK_TILE_X = RealmLayout.FLYING_OBELISK_TILE_X
    internal const val FLYING_OBELISK_SCALE = 0.55f
    internal const val FLYING_OBELISK_WORLD_Y = 21f * RealmLayout.TILE_SIZE - 8f
    private const val FLYING_OBELISK_FPS = 8L
    private const val TWO_PI = (PI * 2.0).toFloat()

    /**
     * Menggambar seluruh prop & atmosfer hidup Stringstar Fields yang terlihat di viewport
     * tanpa alokasi heap di loop `60 Hz`.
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

        // 1. Bintang jatuh & partikel bintang senja lembut (pengganti berkas kotak miring).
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
            drawAtmosphericStarMotes(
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
            // 1b. Monumen obelisk melayang di atas Pulau Langit Sec 5 Reaper's Citadel (`tx 26, r21`).
            val obeliskWorldX = FLYING_OBELISK_TILE_X * tileSize + 16f
            val obeliskBaseY = 21f * tileSize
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

            // 2. Gundukan bukit berlumut (background layer flora), batu, semak, bunga koral, & alang-alang merah.
            drawGroundedPropSeries(
                drawScope, propsBundle["moss_mound"], MOSS_MOUND_TILE_XS, world, tileSize,
                yOffset = 2f, cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
            )
            drawGroundedPropSeries(
                drawScope, propsBundle["gothic_pillar"], GOTHIC_PILLAR_TILE_XS, world, tileSize,
                yOffset = 2f, cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
            )
            drawGroundedPropSeries(
                drawScope, propsBundle["twisted_shadow_tree"], TWISTED_SHADOW_TREE_TILE_XS, world, tileSize,
                yOffset = 2f, cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
            )
            drawGroundedPropSeries(
                drawScope, propsBundle["twisted_red_tree"], TWISTED_RED_TREE_TILE_XS, world, tileSize,
                yOffset = 2f, cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
            )
            drawGroundedPropSeries(
                drawScope, propsBundle["crimson_altar_sign"], CRIMSON_ALTAR_SIGN_TILE_XS, world, tileSize,
                yOffset = 2f, cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
            )
            drawGroundedPropSeries(
                drawScope, propsBundle["moss_bush"], MOSS_BUSH_TILE_XS, world, tileSize,
                yOffset = 2f, cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
            )
            drawGroundedPropSeries(
                drawScope, propsBundle["moss_rock"], MOSS_ROCK_TILE_XS, world, tileSize,
                yOffset = 2f, cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
            )
            drawGroundedPropSeries(
                drawScope, propsBundle["moss_cliff_stone"], MOSS_CLIFF_STONE_TILE_XS, world, tileSize,
                yOffset = 2f, cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
            )
            drawGroundedPropSeries(
                drawScope, propsBundle["red_grass_tuft"], RED_GRASS_TUFT_TILE_XS, world, tileSize,
                yOffset = 2f, cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
            )
            drawGroundedPropSeries(
                drawScope, propsBundle["coral_wildflowers"], CORAL_WILDFLOWERS_TILE_XS, world, tileSize,
                yOffset = 2f, cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
            )

            // 3. Pohon cahaya bintang koral (`tree_big` & `tree_small`) tertanam +2 px ke rumput berlumut.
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

            // 4. Mahkota batu, semak, batu tebing kecil, & bunga koral di atas setiap pulau langit.
            val mossBush = propsBundle["moss_bush"]
            val mossRock = propsBundle["moss_rock"]
            val mossCliffStone = propsBundle["moss_cliff_stone"]
            val wildflowers = propsBundle["coral_wildflowers"]
            for (i in platforms.indices) {
                val plat = platforms[i]
                if (!plat.isFloatingIsland || plat.sectionIndex == 7) continue
                val platW = plat.rightX - plat.leftX
                val flip = (i and 1) != 0
                val bushX = if (plat.sectionIndex == 5) {
                    plat.leftX + platW * 0.14f
                } else if (flip) {
                    plat.leftX + platW * 0.68f
                } else {
                    plat.leftX + platW * 0.30f
                }
                val rockX = if (plat.sectionIndex == 5) {
                    plat.leftX + platW * 0.86f
                } else if (flip) {
                    plat.leftX + platW * 0.36f
                } else {
                    plat.leftX + platW * 0.62f
                }
                if (mossBush != null) {
                    drawPropAt(
                        drawScope, mossBush, bushX, plat.surfaceY + 2f,
                        cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
                    )
                }
                if (mossRock != null) {
                    drawPropAt(
                        drawScope, mossRock, rockX, plat.surfaceY + 2f,
                        cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
                    )
                }
                if (mossCliffStone != null && platW >= 240f) {
                    drawPropAt(
                        drawScope, mossCliffStone, plat.leftX + platW * 0.82f, plat.surfaceY + 2f,
                        cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
                    )
                }
                if (wildflowers != null) {
                    drawPropAt(
                        drawScope, wildflowers, plat.leftX + platW * 0.48f, plat.surfaceY + 2f,
                        cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
                    )
                }
            }

            // 5. Dek terakota berornamen (`terracotta_bracket_ledge`) untuk setiap jembatan tipis,
            //    dan bintang gantung bergantian (`short` / `default` / `tall`) di bawah pulau langit.
            val bracketLedge = propsBundle["terracotta_bracket_ledge"]
            val hangingMid = propsBundle["hanging_stars"]
            val hangingShort = propsBundle["hanging_stars_short"]
            val hangingTall = propsBundle["hanging_stars_tall"]

            for (i in platforms.indices) {
                val plat = platforms[i]
                val platW = plat.rightX - plat.leftX
                if (!plat.isFloatingIsland) {
                    if (bracketLedge != null) {
                        drawTerracottaBracketStrip(
                            drawScope = drawScope,
                            prop = bracketLedge,
                            leftWorldX = plat.leftX,
                            rightWorldX = plat.rightX,
                            topWorldY = plat.surfaceY,
                            cameraOriginX = cameraOriginX,
                            cameraOriginY = cameraOriginY,
                            camRight = camRight,
                            camBottom = camBottom,
                            worldScale = worldScale
                        )
                    }
                    if (hangingShort != null && platW >= 128f) {
                        val phase = i * 1.47f + 0.4f
                        val sway = computeHangingSwayX(timeSec, phase, reduceFlashing)
                        val wx = plat.leftX + platW * 0.5f + sway
                        val wy = plat.surfaceY + 8f
                        drawPropAt(
                            drawScope, hangingShort, wx, wy,
                            cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
                        )
                        drawStarHalosForAnchor(
                            drawScope, wx, wy, HANGING_SHORT_TIP_DX, HANGING_SHORT_TIP_DY,
                            phase, cameraOriginX, cameraOriginY, camRight, camBottom,
                            worldScale, timeSec, reduceFlashing
                        )
                    }
                } else if (plat.sectionIndex != 7) {
                    val undersideY = plat.surfaceY + plat.thicknessTiles * tileSize - 2f
                    val clusterCount = when {
                        platW >= 1200f -> 7
                        platW >= 768f -> 5
                        platW >= 420f -> 3
                        platW >= 192f -> 2
                        else -> 1
                    }
                    val padX = if (clusterCount == 1) platW * 0.5f else 56f
                    val usableSpan = (platW - padX * 2f).coerceAtLeast(0f)
                    for (c in 0 until clusterCount) {
                        val variant = (i + c) % 3
                        val prop = when (variant) {
                            0 -> hangingTall ?: hangingMid
                            1 -> hangingMid ?: hangingShort
                            else -> hangingShort ?: hangingMid
                        } ?: continue
                        val tipDx = when (prop) {
                            hangingTall -> HANGING_TALL_TIP_DX
                            hangingShort -> HANGING_SHORT_TIP_DX
                            else -> HANGING_STAR_TIP_DX
                        }
                        val tipDy = when (prop) {
                            hangingTall -> HANGING_TALL_TIP_DY
                            hangingShort -> HANGING_SHORT_TIP_DY
                            else -> HANGING_STAR_TIP_DY
                        }
                        val frac = if (clusterCount == 1) 0f else c.toFloat() / (clusterCount - 1)
                        val phase = i * 1.37f + c * 1.91f
                        val sway = computeHangingSwayX(timeSec, phase, reduceFlashing)
                        val wx = plat.leftX + padX + usableSpan * frac + sway
                        drawPropAt(
                            drawScope, prop, wx, undersideY,
                            cameraOriginX, cameraOriginY, camRight, camBottom, worldScale
                        )
                        drawStarHalosForAnchor(
                            drawScope, wx, undersideY, tipDx, tipDy, phase,
                            cameraOriginX, cameraOriginY, camRight, camBottom,
                            worldScale, timeSec, reduceFlashing
                        )
                    }
                }
            }

            // Dek berornamen di atas Twilight Bridge Sec 3 (`tx 106..123, row 26`).
            if (bracketLedge != null) {
                val bridgeLeft = RealmLayout.TWILIGHT_BRIDGE_START_TX * tileSize
                val bridgeRight = (RealmLayout.TWILIGHT_BRIDGE_END_TX + 1) * tileSize
                drawTerracottaBracketStrip(
                    drawScope = drawScope,
                    prop = bracketLedge,
                    leftWorldX = bridgeLeft,
                    rightWorldX = bridgeRight,
                    topWorldY = 26f * tileSize,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    camRight = camRight,
                    camBottom = camBottom,
                    worldScale = worldScale
                )
            }
        }

        // 6. Penanda rune panjat emas-amber khusus Knight pada sisi kanan tebing & atmosfer Frost Citadel.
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

        // 7. Aksen kristal mutiara senja pada tepian Twilight Bridge & bawah pulau Floating Canopy.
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

        // 8. Kabut senja lembut di atas lembah alang-alang Twilight Bridge.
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

        // 9. Kelopak bunga koral melayang & kunang-kunang cahaya bintang hangat.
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

    private fun drawGroundedPropSeries(
        drawScope: DrawScope,
        prop: LoadedStringstarProp?,
        tileXs: IntArray,
        world: RealmWorld,
        tileSize: Float,
        yOffset: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float
    ) {
        if (prop == null) return
        for (i in tileXs.indices) {
            val wx = tileXs[i] * tileSize + 16f
            val wy = world.hellGroundSurfaceYAt(wx) + yOffset
            drawPropAt(
                drawScope = drawScope,
                prop = prop,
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

    private fun drawTerracottaBracketStrip(
        drawScope: DrawScope,
        prop: LoadedStringstarProp,
        leftWorldX: Float,
        rightWorldX: Float,
        topWorldY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        camRight: Float,
        camBottom: Float,
        worldScale: Float
    ) {
        val stripH = prop.spec.height.toFloat()
        if (rightWorldX < cameraOriginX || leftWorldX > camRight ||
            topWorldY + stripH < cameraOriginY || topWorldY > camBottom
        ) {
            return
        }
        val tileW = prop.spec.width.toFloat().coerceAtLeast(1f)
        var cursorX = leftWorldX
        while (cursorX < rightWorldX - 0.5f) {
            val segW = minOf(tileW, rightWorldX - cursorX)
            if (cursorX + segW >= cameraOriginX && cursorX <= camRight) {
                val srcW = segW.roundToInt().coerceIn(1, prop.spec.width)
                val dstX = ((cursorX - cameraOriginX) * worldScale).roundToInt()
                val dstY = ((topWorldY - cameraOriginY) * worldScale).roundToInt()
                val dstW = (segW * worldScale).roundToInt().coerceAtLeast(1)
                val dstH = (stripH * worldScale).roundToInt().coerceAtLeast(1)
                drawScope.drawImage(
                    image = prop.bitmap,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(srcW, prop.spec.height),
                    dstOffset = IntOffset(dstX, dstY),
                    dstSize = IntSize(dstW, dstH),
                    filterQuality = FilterQuality.None
                )
            }
            cursorX += tileW
        }
    }

    private fun computeHangingSwayX(timeSec: Float, phase: Float, reduceFlashing: Boolean): Float {
        if (reduceFlashing) return 0f
        return sin((timeSec * 1.45f + phase).toDouble()).toFloat() * 1.0f
    }

    private fun drawAtmosphericStarMotes(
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
        val corePx = maxOf(1.5f, 2f * worldScale)
        val count = 36
        for (i in 0 until count) {
            val frac = ((i * 73 + 17) % 997) / 997f
            val baseX = 48f + frac * (hellEndWorldX - 96f)
            val baseY = 120f + (((i * 197 + 41) % 620).toFloat())
            val wx = baseX + sin((timeSec * 0.35f + i * 1.73f).toDouble()).toFloat() * 18f
            val wy = baseY + cos((timeSec * 0.48f + i * 2.11f).toDouble()).toFloat() * 10f
            if (wx + 12f < cameraOriginX || wx - 12f > camRight ||
                wy + 12f < cameraOriginY || wy - 12f > camBottom
            ) {
                continue
            }
            val twinkle = 0.25f + 0.75f * (0.5f + 0.5f * sin((timeSec * 1.8f + i * 1.41f).toDouble()).toFloat())
            val sx = (wx - cameraOriginX) * worldScale
            val sy = (wy - cameraOriginY) * worldScale
            val isWarm = (i % 3) == 0
            val haloColor = if (isWarm) STAR_HALO_COLOR else MOTE_TWILIGHT_COLOR
            val coreColor = if (isWarm) FIREFLY_CORE_COLOR else SHOOTING_HEAD_COLOR
            drawScope.drawCircle(
                color = haloColor.copy(alpha = 0.14f * twinkle),
                radius = (4.5f + 1.5f * twinkle) * worldScale,
                center = Offset(sx, sy)
            )
            drawScope.drawRect(
                color = coreColor.copy(alpha = 0.52f * twinkle),
                topLeft = Offset(sx - corePx * 0.5f, sy - corePx * 0.5f),
                size = Size(corePx, corePx)
            )
        }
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
                color = STAR_HALO_COLOR.copy(alpha = 0.14f * pulse),
                radius = outerR,
                center = Offset(cx, cy)
            )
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
            val w = (76f + (layer % 3) * 20f) * worldScale
            val h = (14f + (layer % 2) * 4f) * worldScale
            val sx = (wx - cameraOriginX) * worldScale - w * 0.5f
            val sy = (wy - cameraOriginY) * worldScale - h * 0.5f
            val mistColor = when (layer) {
                0, 4 -> MIST_DEEP_COLOR.copy(alpha = 0.22f)
                1 -> MIST_MID_COLOR.copy(alpha = 0.18f)
                2 -> MIST_WARM_COLOR.copy(alpha = 0.14f)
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
                drawScope.drawRect(
                    color = FROST_CRYSTAL_DEEP_COLOR.copy(alpha = 0.42f),
                    topLeft = Offset(stripScreenX, (deckBottomY - 2f - cameraOriginY) * worldScale),
                    size = Size(stripScreenW, maxOf(1.5f, 3f * worldScale))
                )
            }

            for (auraIdx in 0 until 5) {
                val wx = deckLeft + deckW * (0.10f + auraIdx * 0.20f) +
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
        val westEdgeX = RealmLayout.TWILIGHT_BRIDGE_START_TX * tileSize + 8f
        val eastEdgeX = (RealmLayout.TWILIGHT_BRIDGE_END_TX + 1) * tileSize - 8f
        val upperLanternY = 23.6f * tileSize
        val lowerLanternY = 25.1f * tileSize
        drawCrystalPearl(
            drawScope, westEdgeX, upperLanternY, 0.3f,
            cameraOriginX, cameraOriginY, camRight, camBottom, worldScale, timeSec, reduceFlashing
        )
        drawCrystalPearl(
            drawScope, westEdgeX, lowerLanternY, 1.4f,
            cameraOriginX, cameraOriginY, camRight, camBottom, worldScale, timeSec, reduceFlashing
        )
        drawCrystalPearl(
            drawScope, eastEdgeX, upperLanternY, 2.2f,
            cameraOriginX, cameraOriginY, camRight, camBottom, worldScale, timeSec, reduceFlashing
        )
        drawCrystalPearl(
            drawScope, eastEdgeX, lowerLanternY, 3.1f,
            cameraOriginX, cameraOriginY, camRight, camBottom, worldScale, timeSec, reduceFlashing
        )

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
