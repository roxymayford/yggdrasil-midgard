package com.roxymayford.roxterm.ui.world.render

import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.roundToInt

/**
 * Perender prop statis biome *Stringstar Fields* (`tree_big`, `tree_small`, `hanging_stars`,
 * `moss_rock`, `moss_bush`) bebas alokasi objek di jalur `60 Hz` dengan culling viewport
 * dan `FilterQuality.None` (*Nearest-Neighbor*).
 */
object StringstarBiomeRenderer {

    private val TREE_BIG_TILE_XS = intArrayOf(68, 80)
    private val TREE_SMALL_TILE_XS = intArrayOf(2, 27, 65, 82)
    private val MOSS_ROCK_TILE_XS = intArrayOf(19, 29, 40, 55, 66, 72, 76, 85)
    private val MOSS_BUSH_TILE_XS = intArrayOf(9, 36, 45, 61, 64, 70, 75, 79)

    /**
     * Menggambar seluruh prop biome Stringstar yang terlihat di viewport:
     * - Pohon cahaya bintang koral (`tree_big`, `tree_small`) tegak tepat di atas `GROUND_SURFACE_ROW`.
     * - Rangkaian bintang gantung (`hanging_stars`) di bawah setiap platform `hellBattlePlatforms`.
     * - Aksen batu berlumut (`moss_rock`) dan semak berlumut (`moss_bush`) di sepanjang padang rumput.
     */
    fun drawStringstarProps(
        drawScope: DrawScope,
        propsBundle: LoadedStringstarPropsBundle?,
        world: RealmWorld,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        worldScale: Float
    ) {
        if (propsBundle == null) return

        val tileSize = RealmLayout.TILE_SIZE.toFloat()
        val groundY = RealmLayout.GROUND_SURFACE_ROW * tileSize
        val camRight = cameraOriginX + visibleWorldW
        val camBottom = cameraOriginY + visibleWorldH

        // 1. Batu & semak berlumut di permukaan tanah Stringstar Fields.
        val mossRock = propsBundle["moss_rock"]
        if (mossRock != null) {
            for (i in MOSS_ROCK_TILE_XS.indices) {
                val wx = MOSS_ROCK_TILE_XS[i] * tileSize + 16f
                drawPropAt(
                    drawScope = drawScope,
                    prop = mossRock,
                    worldX = wx,
                    worldY = groundY,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    camRight = camRight,
                    camBottom = camBottom,
                    worldScale = worldScale
                )
            }
        }

        val mossBush = propsBundle["moss_bush"]
        if (mossBush != null) {
            for (i in MOSS_BUSH_TILE_XS.indices) {
                val wx = MOSS_BUSH_TILE_XS[i] * tileSize + 16f
                drawPropAt(
                    drawScope = drawScope,
                    prop = mossBush,
                    worldX = wx,
                    worldY = groundY,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    camRight = camRight,
                    camBottom = camBottom,
                    worldScale = worldScale
                )
            }
        }

        // 2. Pohon cahaya bintang koral (`tree_big` & `tree_small`) tegak di atas GROUND_SURFACE_ROW.
        val treeBig = propsBundle["tree_big"]
        if (treeBig != null) {
            for (i in TREE_BIG_TILE_XS.indices) {
                val wx = TREE_BIG_TILE_XS[i] * tileSize + 16f
                drawPropAt(
                    drawScope = drawScope,
                    prop = treeBig,
                    worldX = wx,
                    worldY = groundY,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    camRight = camRight,
                    camBottom = camBottom,
                    worldScale = worldScale
                )
            }
        }

        val treeSmall = propsBundle["tree_small"]
        if (treeSmall != null) {
            for (i in TREE_SMALL_TILE_XS.indices) {
                val wx = TREE_SMALL_TILE_XS[i] * tileSize + 16f
                drawPropAt(
                    drawScope = drawScope,
                    prop = treeSmall,
                    worldX = wx,
                    worldY = groundY,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    camRight = camRight,
                    camBottom = camBottom,
                    worldScale = worldScale
                )
            }
        }

        // 3. Bintang gantung (`hanging_stars`) menggantung rapi dari sisi bawah platform Stringstar (Sections 1, 2, 4).
        val hangingStars = propsBundle["hanging_stars"]
        if (hangingStars != null) {
            val platforms = world.hellBattlePlatforms
            for (i in platforms.indices) {
                val plat = platforms[i]
                val platW = plat.rightX - plat.leftX
                val undersideY = plat.surfaceY + 8f
                if (platW >= 160f) {
                    drawPropAt(
                        drawScope = drawScope,
                        prop = hangingStars,
                        worldX = plat.leftX + platW * 0.28f,
                        worldY = undersideY,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        camRight = camRight,
                        camBottom = camBottom,
                        worldScale = worldScale
                    )
                    drawPropAt(
                        drawScope = drawScope,
                        prop = hangingStars,
                        worldX = plat.leftX + platW * 0.72f,
                        worldY = undersideY,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        camRight = camRight,
                        camBottom = camBottom,
                        worldScale = worldScale
                    )
                } else {
                    drawPropAt(
                        drawScope = drawScope,
                        prop = hangingStars,
                        worldX = plat.leftX + platW * 0.5f,
                        worldY = undersideY,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        camRight = camRight,
                        camBottom = camBottom,
                        worldScale = worldScale
                    )
                }
            }
        }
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
        worldScale: Float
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

        drawScope.drawImage(
            image = prop.bitmap,
            dstOffset = IntOffset(dstX, dstY),
            dstSize = IntSize(dstW, dstH),
            filterQuality = FilterQuality.None
        )
    }
}
