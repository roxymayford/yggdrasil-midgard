package com.roxymayford.roxterm.ui.world.render.hd

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.roxymayford.roxterm.ui.world.physics.SnowPhysicsController
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Perender 2-lapis **Tumpukan Salju Deformabel** (nol alokasi objek di 60 fps):
 * 1. `drawSnowBack(...)`: digambar sebelum karakter/bayangan — tubuh gumpalan salju berundak piksel,
 *    sorotan puncak selaras arah cahaya Matahari/Bulan, serta cekungan jejak kaki biru es (*compacted snow*).
 * 2. `drawSnowForegroundLip(...)`: digambar setelah karakter/NPC — bibir salju depan tipis setinggi 2–4 px
 *    sehingga sepatu Devil dan kaki NPC tampak benar-benar terbenam menembus tumpukan salju!
 */
object SnowSurfaceRenderer {

    private val snowHighlightCrest = Color(0xFFFFFFFF)
    private val snowBodyFresh = Color(0xFFEAF6FF)
    private val snowBodyCompacted = Color(0xFFC8E3FA)
    private val snowShadowRim = Color(0xFFA2CAE8)
    private val snowDeepShadow = Color(0xFF84B2DC)
    private val snowWarmSunlight = Color(0xFFFFF8E8)

    /**
     * Lapisan belakang tumpukan salju (tubuh gundukan + cekungan jejak kaki padat).
     */
    fun drawSnowBack(
        drawScope: DrawScope,
        snow: SnowPhysicsController,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        sunAngleRad: Float,
        sunElev: Float
    ) {
        if (!snow.hasVisibleSnow()) return
        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        if (viewportW <= 1f || viewportH <= 1f) return

        val groundWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val groundScreenY = (groundWorldY - cameraOriginY) * worldScale
        if (groundScreenY < -48f * worldScale || groundScreenY > viewportH + 48f * worldScale) return

        val colWidthPx = SnowPhysicsController.COLUMN_WIDTH_WORLD * worldScale
        val px = maxOf(1f, worldScale.roundToInt().toFloat())
        val firstCol = ((cameraOriginX - snow.earthStartWorldX) / SnowPhysicsController.COLUMN_WIDTH_WORLD)
            .toInt()
            .coerceIn(0, snow.columnCount - 1)
        val lastCol = (((cameraOriginX + viewportW / worldScale) - snow.earthStartWorldX) /
            SnowPhysicsController.COLUMN_WIDTH_WORLD)
            .toInt()
            .plus(1)
            .coerceIn(firstCol, snow.columnCount - 1)

        // Arah sorotan sisi lereng salju mengikuti posisi horizontal Matahari/Bulan.
        val lightFromLeft = cos(sunAngleRad.toDouble()).toFloat() < 0f
        val crestColor = if (sunElev > 0.12f) snowWarmSunlight else snowHighlightCrest

        for (c in firstCol..lastCol) {
            if (!snow.validColumn[c]) continue
            val depth = snow.depthPx[c]
            if (depth <= 0.25f) continue

            val sx = ((snow.earthStartWorldX + c * SnowPhysicsController.COLUMN_WIDTH_WORLD - cameraOriginX) * worldScale)
            val w = colWidthPx + 0.6f
            val hPx = (depth * worldScale).coerceAtLeast(px)
            val topY = groundScreenY - hPx + px * 1.4f
            val comp = snow.compaction[c]

            // 1. Tubuh utama salju (berubah lebih kebiruan di dasar jejak kaki padat).
            val bodyCol = if (comp > 0.35f) snowBodyCompacted else snowBodyFresh
            drawScope.drawRect(
                color = bodyCol,
                topLeft = Offset(sx, topY),
                size = Size(w, hPx + px * 1.6f),
                alpha = 0.94f
            )

            // 2. Bayangan dasar menempel rumput Bumi + bayangan lereng berlawanan arah cahaya.
            val prevDepth = if (c > 0 && snow.validColumn[c - 1]) snow.depthPx[c - 1] else depth
            val nextDepth = if (c < snow.columnCount - 1 && snow.validColumn[c + 1]) snow.depthPx[c + 1] else depth
            val slopeDelta = nextDepth - prevDepth
            val isShadowedSlope = (lightFromLeft && slopeDelta < -0.55f) || (!lightFromLeft && slopeDelta > 0.55f)
            if (isShadowedSlope || comp > 0.45f) {
                drawScope.drawRect(
                    color = if (comp > 0.55f) snowDeepShadow else snowShadowRim,
                    topLeft = Offset(sx, topY + px),
                    size = Size(w, (hPx * 0.58f).coerceAtLeast(px)),
                    alpha = if (comp > 0.55f) 0.52f else 0.38f
                )
            }

            // 3. Puncak kilau salju (crest) 1 piksel tajam.
            drawScope.drawRect(
                color = crestColor,
                topLeft = Offset(sx, topY),
                size = Size(w, px),
                alpha = if (comp > 0.45f) 0.65f else 0.96f
            )

            // 4. Bayangan lipatan bawah menempel batas atas rumput Bumi.
            drawScope.drawRect(
                color = snowShadowRim,
                topLeft = Offset(sx, groundScreenY + px * 0.6f),
                size = Size(w, px * 1.5f),
                alpha = 0.54f
            )
        }
    }

    /**
     * Lapisan depan tipis tumpukan salju (digambar SETELAH Devil & NPC) agar kaki yang tenggelam
     * ke tumpukan salju tebal benar-benar tertutup bibir salju depan.
     */
    fun drawSnowForegroundLip(
        drawScope: DrawScope,
        snow: SnowPhysicsController,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        if (!snow.hasVisibleSnow()) return
        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        if (viewportW <= 1f || viewportH <= 1f) return

        val groundWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val groundScreenY = (groundWorldY - cameraOriginY) * worldScale
        if (groundScreenY < -48f * worldScale || groundScreenY > viewportH + 48f * worldScale) return

        val colWidthPx = SnowPhysicsController.COLUMN_WIDTH_WORLD * worldScale
        val px = maxOf(1f, worldScale.roundToInt().toFloat())
        val firstCol = ((cameraOriginX - snow.earthStartWorldX) / SnowPhysicsController.COLUMN_WIDTH_WORLD)
            .toInt()
            .coerceIn(0, snow.columnCount - 1)
        val lastCol = (((cameraOriginX + viewportW / worldScale) - snow.earthStartWorldX) /
            SnowPhysicsController.COLUMN_WIDTH_WORLD)
            .toInt()
            .plus(1)
            .coerceIn(firstCol, snow.columnCount - 1)

        for (c in firstCol..lastCol) {
            if (!snow.validColumn[c]) continue
            val depth = snow.depthPx[c]
            if (depth <= 1.8f) continue

            val sx = ((snow.earthStartWorldX + c * SnowPhysicsController.COLUMN_WIDTH_WORLD - cameraOriginX) * worldScale)
            val w = colWidthPx + 0.6f
            val lipH = ((depth * 0.36f) * worldScale).coerceIn(px, 4.2f * worldScale)
            val topY = groundScreenY - lipH + px * 1.4f

            drawScope.drawRect(
                color = snowBodyFresh,
                topLeft = Offset(sx, topY),
                size = Size(w, lipH + px),
                alpha = 0.72f
            )
            drawScope.drawRect(
                color = snowHighlightCrest,
                topLeft = Offset(sx, topY),
                size = Size(w, px * 0.85f),
                alpha = 0.78f
            )
        }
    }
}
