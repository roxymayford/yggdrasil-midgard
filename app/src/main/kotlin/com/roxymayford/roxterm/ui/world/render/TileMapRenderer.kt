package com.roxymayford.roxterm.ui.world.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.world.render.hd.HdShaderSources
import com.roxymayford.roxterm.ui.world.tile.AutotileGroup
import com.roxymayford.roxterm.ui.world.tile.TileMap
import com.roxymayford.roxterm.ui.world.tile.TileType
import com.roxymayford.roxterm.ui.world.tile.TorchAnchor
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import java.util.IdentityHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Satu chunk statis berukuran hingga `16 × 16` ubin (`512 × 512 px`) yang sudah dipanggang
 * menjadi satu [ImageBitmap] agar fase Draw berjalan dengan jumlah draw call minimal.
 */
class BakedTileChunk(
    val chunkX: Int,
    val chunkY: Int,
    val worldX: Int,
    val worldY: Int,
    val pixelW: Int,
    val pixelH: Int,
    val bitmap: ImageBitmap
)

/**
 * Hasil pemanggangan seluruh lapisan statis [TileMap] ke dalam array chunk `16 × 16`
 * beserta koordinat ubin lava animasi terindeks agar loop 60 Hz tidak memindai seluruh grid.
 */
class BakedTileMap(
    val tileMap: TileMap,
    val chunksX: Int,
    val chunksY: Int,
    val chunkSizePx: Int,
    val chunks: Array<BakedTileChunk>,
    val lavaTileXs: IntArray,
    val lavaTileYs: IntArray,
    val tileset: LoadedTilesetAtlas?,
    val swayTileXs: IntArray = IntArray(0),
    val swayTileYs: IntArray = IntArray(0),
    val swayTileKinds: IntArray = IntArray(0),
    val grassTopTileXs: IntArray = IntArray(0),
    val grassTopTileYs: IntArray = IntArray(0)
)

private interface WindSwayBridge {
    val isAvailable: Boolean

    fun drawWindSwayTile(
        drawScope: DrawScope,
        tilesSheet: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        tileSize: Int,
        dstLeft: Float,
        dstTop: Float,
        dstW: Float,
        dstH: Float,
        windPhaseSec: Float,
        windStrength: Float,
        anchorTop: Float,
        seed: Float,
        pixelSize: Float,
        padX: Float
    ): Boolean
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslWindSwayBackend : WindSwayBridge {
    private val shader: RuntimeShader? = try {
        RuntimeShader(HdShaderSources.WIND_SWAY_AGSL)
    } catch (error: RuntimeException) {
        SafeLogger.w(TAG, "Gagal kompilasi AGSL shader wind sway, pakai fallback Canvas", error)
        null
    }
    private val paint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
    }
    private val matrix = Matrix()
    private val sheetCache = IdentityHashMap<Bitmap, BitmapShader>()

    override val isAvailable: Boolean = shader != null

    override fun drawWindSwayTile(
        drawScope: DrawScope,
        tilesSheet: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        tileSize: Int,
        dstLeft: Float,
        dstTop: Float,
        dstW: Float,
        dstH: Float,
        windPhaseSec: Float,
        windStrength: Float,
        anchorTop: Float,
        seed: Float,
        pixelSize: Float,
        padX: Float
    ): Boolean {
        val runtimeShader = shader ?: return false
        if (tilesSheet.isRecycled || tileSize <= 0 || dstW <= 0.5f || dstH <= 0.5f) return false

        val tileShader = obtainNearestShader(tilesSheet)
        matrix.reset()
        matrix.postTranslate(-srcLeft.toFloat(), -srcTop.toFloat())
        matrix.postScale(dstW / tileSize.toFloat(), dstH / tileSize.toFloat())
        matrix.postTranslate(dstLeft, dstTop)
        tileShader.setLocalMatrix(matrix)

        runtimeShader.setInputShader("iTiles", tileShader)
        runtimeShader.setFloatUniform("iDstRect", dstLeft, dstTop, dstLeft + dstW, dstTop + dstH)
        runtimeShader.setFloatUniform("iTime", windPhaseSec)
        runtimeShader.setFloatUniform("iWindStrength", windStrength)
        runtimeShader.setFloatUniform("iAnchorTop", anchorTop)
        runtimeShader.setFloatUniform("iSeed", seed)
        runtimeShader.setFloatUniform("iPixelSize", pixelSize)

        paint.shader = runtimeShader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(
            dstLeft - padX,
            dstTop,
            dstLeft + dstW + padX,
            dstTop + dstH,
            paint
        )
        return true
    }

    private fun obtainNearestShader(bitmap: Bitmap): BitmapShader {
        val existing = sheetCache[bitmap]
        if (existing != null) return existing
        if (sheetCache.size >= 8) {
            sheetCache.clear()
        }
        val created = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_NEAREST
        }
        sheetCache[bitmap] = created
        return created
    }

    companion object {
        private const val TAG = "AgslWindSway"
    }
}

/**
 * Perender tilemap berbasis chunk `16 × 16` dengan `FilterQuality.None` (*Nearest-Neighbor*),
 * autotiling 4-bit cardinal multi-material (Obsidian, Bumi, Awan), serta overlay lava,
 * obor Neraka, lentera suci Surga, serta vegetasi/kain bergoyang ditiup angin bebas alokasi di `onDraw`.
 */
object TileMapRenderer {

    const val CHUNK_TILES = 16
    const val SWAY_KIND_BUSH = 0
    const val SWAY_KIND_FLOWER = 1
    const val SWAY_KIND_BOOTH_TRIM = 2
    const val SWAY_KIND_BOOTH_TRIM_HEAVEN = 3

    private val windSwayBridge: WindSwayBridge? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val candidate = AgslWindSwayBackend()
            if (candidate.isAvailable) candidate else null
        } else {
            null
        }
    }

    private val lavaColorDeep = Color(0xFF5A1D36)
    private val lavaColorGlow = Color(0xFFE85D5A)
    private val lavaColorCrest = Color(0xFFFFA872)
    private val lavaColorFoam = Color(0xFFFFE58F)
    private val torchWoodColor = Color(0xFF6A4131)
    private val torchBracketColor = Color(0xFF352C47)
    private val torchCharcoalColor = Color(0xFF211A2E)
    private val torchFlameOuter = Color(0xFFE6253A)
    private val torchFlameMid = Color(0xFFFF6A1A)
    private val torchFlameCore = Color(0xFFFFF394)
    private val lanternGoldColor = Color(0xFFFFC82E)
    private val lanternCoreColor = Color(0xFFFFF2CE)
    private val lanternGlowColor = Color(0xFFF7F8FC)
    private val grassBladeBright = Color(0xFF7BF08C)
    private val grassBladeMid = Color(0xFF319C59)
    private val bushOutlineColor = Color(0xFF120D18)
    private val flowerCenterGold = Color(0xFFFFC82E)
    private val clothPurpleColor = Color(0xFF5E3696)
    private val clothWhiteColor = Color(0xFFF7F8FC)

    /** Menghitung simpangan goyang horizontal piksel berbasis angin yang deterministik untuk ubin [tileX]. */
    fun computeWindSwayPx(
        tileX: Int,
        windPhaseSec: Float,
        windStrength: Float,
        worldScale: Float,
        allowMotion: Boolean
    ): Float {
        if (!allowMotion || windStrength <= 0.01f) return 0f
        val seed = tileX * 1.37f
        val wave = sin((windPhaseSec * 2.8f + seed * 1.7f).toDouble()).toFloat() +
            0.35f * sin((windPhaseSec * 5.2f + seed * 3.1f).toDouble()).toFloat()
        return wave * windStrength * maxOf(1f, worldScale) * 1.15f
    }

    /**
     * Memanggang seluruh ubin statis (background & foreground non-animasi) dari [tileMap]
     * ke dalam chunk `16 × 16` di luar jalur frame 60 Hz (`Dispatchers.Default`).
     */
    fun bake(
        tileMap: TileMap,
        tileset: LoadedTilesetAtlas?,
        hellEndTileX: Int = -1
    ): BakedTileMap {
        val detectedHellEndTx = if (hellEndTileX >= 0) hellEndTileX else detectHellEndTileX(tileMap)
        val tileSize = tileMap.tileSize
        val chunkSizePx = CHUNK_TILES * tileSize
        val chunksX = ceil(tileMap.width.toDouble() / CHUNK_TILES).toInt().coerceAtLeast(1)
        val chunksY = ceil(tileMap.height.toDouble() / CHUNK_TILES).toInt().coerceAtLeast(1)

        val lavaXsList = ArrayList<Int>(8)
        val lavaYsList = ArrayList<Int>(8)
        val swayXsList = ArrayList<Int>(32)
        val swayYsList = ArrayList<Int>(32)
        val swayKindsList = ArrayList<Int>(32)
        val grassXsList = ArrayList<Int>(48)
        val grassYsList = ArrayList<Int>(48)
        for (ty in 0 until tileMap.height) {
            for (tx in 0 until tileMap.width) {
                when (tileMap.tileAt(tx, ty)) {
                    TileType.LAVA -> {
                        lavaXsList.add(tx)
                        lavaYsList.add(ty)
                    }
                    TileType.BUSH -> {
                        swayXsList.add(tx)
                        swayYsList.add(ty)
                        swayKindsList.add(SWAY_KIND_BUSH)
                    }
                    TileType.FLOWER -> {
                        swayXsList.add(tx)
                        swayYsList.add(ty)
                        swayKindsList.add(SWAY_KIND_FLOWER)
                    }
                    TileType.BOOTH_TRIM -> {
                        swayXsList.add(tx)
                        swayYsList.add(ty)
                        swayKindsList.add(SWAY_KIND_BOOTH_TRIM)
                    }
                    TileType.BOOTH_TRIM_HEAVEN -> {
                        swayXsList.add(tx)
                        swayYsList.add(ty)
                        swayKindsList.add(SWAY_KIND_BOOTH_TRIM_HEAVEN)
                    }
                    TileType.GRASS_TOP -> {
                        grassXsList.add(tx)
                        grassYsList.add(ty)
                    }
                    else -> Unit
                }
            }
        }

        val tilesAndroidBmp = tileset?.tilesSheet?.asAndroidBitmap()
        val sheetCols = tileset?.spec?.columns ?: 8
        val sheetTileSize = tileset?.spec?.tileSize ?: tileSize

        val paint = Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
        }
        val srcRect = Rect()
        val dstRect = Rect()

        val chunks = Array(chunksY * chunksX) { flatIdx ->
            val cy = flatIdx / chunksX
            val cx = flatIdx % chunksX
            val startTx = cx * CHUNK_TILES
            val startTy = cy * CHUNK_TILES
            val endTx = minOf(tileMap.width, startTx + CHUNK_TILES)
            val endTy = minOf(tileMap.height, startTy + CHUNK_TILES)
            val pixelW = (endTx - startTx) * tileSize
            val pixelH = (endTy - startTy) * tileSize

            val chunkBmp = Bitmap.createBitmap(pixelW, pixelH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(chunkBmp)
            canvas.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

            for (ty in startTy until endTy) {
                val localY = (ty - startTy) * tileSize
                for (tx in startTx until endTx) {
                    val localX = (tx - startTx) * tileSize

                    // 1. Lapisan background (`BG_WALL`) terlebih dahulu.
                    val bgType = tileMap.bgTileAt(tx, ty)
                    if (bgType != TileType.AIR) {
                        drawStaticTile(
                            canvas = canvas,
                            paint = paint,
                            tileType = bgType,
                            autotileMask = 0,
                            localX = localX,
                            localY = localY,
                            tileSize = tileSize,
                            tileset = tileset,
                            tilesBmp = tilesAndroidBmp,
                            sheetCols = sheetCols,
                            sheetTileSize = sheetTileSize,
                            srcRect = srcRect,
                            dstRect = dstRect,
                            tx = tx,
                            ty = ty,
                            isHellZone = tx <= detectedHellEndTx
                        )
                    }

                    // 2. Lapisan foreground statis (kecuali `LAVA`, `WATER`/`WATER_DEEP`, dan vegetasi/kain berayun angin).
                    val fgType = tileMap.tileAt(tx, ty)
                    if (fgType != TileType.AIR &&
                        fgType != TileType.LAVA &&
                        fgType != TileType.WATER &&
                        fgType != TileType.WATER_DEEP &&
                        fgType != TileType.BUSH &&
                        fgType != TileType.FLOWER &&
                        fgType != TileType.BOOTH_TRIM &&
                        fgType != TileType.BOOTH_TRIM_HEAVEN
                    ) {
                        val mask = if (fgType.autotileGroup != AutotileGroup.NONE) {
                            tileMap.cardinalMask(tx, ty)
                        } else {
                            0
                        }
                        drawStaticTile(
                            canvas = canvas,
                            paint = paint,
                            tileType = fgType,
                            autotileMask = mask,
                            localX = localX,
                            localY = localY,
                            tileSize = tileSize,
                            tileset = tileset,
                            tilesBmp = tilesAndroidBmp,
                            sheetCols = sheetCols,
                            sheetTileSize = sheetTileSize,
                            srcRect = srcRect,
                            dstRect = dstRect,
                            tx = tx,
                            ty = ty,
                            isHellZone = tx <= detectedHellEndTx
                        )
                    }
                }
            }

            BakedTileChunk(
                chunkX = cx,
                chunkY = cy,
                worldX = startTx * tileSize,
                worldY = startTy * tileSize,
                pixelW = pixelW,
                pixelH = pixelH,
                bitmap = chunkBmp.asImageBitmap()
            )
        }

        return BakedTileMap(
            tileMap = tileMap,
            chunksX = chunksX,
            chunksY = chunksY,
            chunkSizePx = chunkSizePx,
            chunks = chunks,
            lavaTileXs = lavaXsList.toIntArray(),
            lavaTileYs = lavaYsList.toIntArray(),
            tileset = tileset,
            swayTileXs = swayXsList.toIntArray(),
            swayTileYs = swayYsList.toIntArray(),
            swayTileKinds = swayKindsList.toIntArray(),
            grassTopTileXs = grassXsList.toIntArray(),
            grassTopTileYs = grassYsList.toIntArray()
        )
    }

    /**
     * Menggambar hanya chunk tilemap yang terlihat di viewport beserta overlay lava, obor beranimasi,
     * serta vegetasi & kain bilik bergoyang ditiup angin dengan pembulatan piksel dan nol alokasi heap.
     */
    fun drawVisibleWorld(
        drawScope: DrawScope,
        baked: BakedTileMap,
        torches: List<TorchAnchor>,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean,
        windStrength: Float = 0f,
        windPhaseSec: Float = 0f,
        enableWindSway: Boolean = false,
        torchLitStates: BooleanArray? = null
    ) {
        val cSize = baked.chunkSizePx.toFloat()
        val startCx = floor(cameraOriginX / cSize).toInt().coerceIn(0, baked.chunksX - 1)
        val endCx = floor((cameraOriginX + visibleWorldW) / cSize).toInt().coerceIn(0, baked.chunksX - 1)
        val startCy = floor(cameraOriginY / cSize).toInt().coerceIn(0, baked.chunksY - 1)
        val endCy = floor((cameraOriginY + visibleWorldH) / cSize).toInt().coerceIn(0, baked.chunksY - 1)

        for (cy in startCy..endCy) {
            for (cx in startCx..endCx) {
                val chunk = baked.chunks[cy * baked.chunksX + cx]
                val dstX = ((chunk.worldX - cameraOriginX) * worldScale).roundToInt()
                val dstY = ((chunk.worldY - cameraOriginY) * worldScale).roundToInt()
                val dstRight = ((chunk.worldX + chunk.pixelW - cameraOriginX) * worldScale).roundToInt()
                val dstBottom = ((chunk.worldY + chunk.pixelH - cameraOriginY) * worldScale).roundToInt()
                val dstW = (dstRight - dstX).coerceAtLeast(1)
                val dstH = (dstBottom - dstY).coerceAtLeast(1)

                drawScope.drawImage(
                    image = chunk.bitmap,
                    dstOffset = IntOffset(dstX, dstY),
                    dstSize = IntSize(dstW, dstH),
                    filterQuality = FilterQuality.None
                )
            }
        }

        drawAnimatedLavaTiles(
            drawScope = drawScope,
            baked = baked,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            visibleWorldW = visibleWorldW,
            visibleWorldH = visibleWorldH,
            worldScale = worldScale,
            elapsedMs = elapsedMs,
            reduceFlashing = reduceFlashing
        )

        drawAnimatedTorches(
            drawScope = drawScope,
            torches = torches,
            tileset = baked.tileset,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            visibleWorldW = visibleWorldW,
            visibleWorldH = visibleWorldH,
            worldScale = worldScale,
            elapsedMs = elapsedMs,
            reduceFlashing = reduceFlashing,
            torchLitStates = torchLitStates
        )

        drawWindSwayFoliageAndCloth(
            drawScope = drawScope,
            baked = baked,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            visibleWorldW = visibleWorldW,
            visibleWorldH = visibleWorldH,
            worldScale = worldScale,
            windStrength = windStrength,
            windPhaseSec = windPhaseSec,
            enableWindSway = enableWindSway && !reduceFlashing
        )

        if (enableWindSway && !reduceFlashing && windStrength > 0.01f) {
            drawWindSwayGrassBlades(
                drawScope = drawScope,
                baked = baked,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                visibleWorldW = visibleWorldW,
                visibleWorldH = visibleWorldH,
                worldScale = worldScale,
                windStrength = windStrength,
                windPhaseSec = windPhaseSec
            )
        }
    }

    private fun drawWindSwayFoliageAndCloth(
        drawScope: DrawScope,
        baked: BakedTileMap,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        worldScale: Float,
        windStrength: Float,
        windPhaseSec: Float,
        enableWindSway: Boolean
    ) {
        val xs = baked.swayTileXs
        val ys = baked.swayTileYs
        val kinds = baked.swayTileKinds
        if (xs.isEmpty()) return

        val tileSize = baked.tileMap.tileSize.toFloat()
        val tileset = baked.tileset
        val sheetBitmap = tileset?.tilesSheet?.asAndroidBitmap()
        val sheetCols = tileset?.spec?.columns ?: 8
        val sheetTileSize = tileset?.spec?.tileSize ?: baked.tileMap.tileSize
        val px = maxOf(1f, worldScale.roundToInt().toFloat())
        val effectiveWind = if (enableWindSway) windStrength.coerceIn(0f, 1.25f) else 0f
        val padX = if (effectiveWind > 0.01f) ceil((4f * worldScale).toDouble()).toFloat() else 0f
        val bridge = if (effectiveWind > 0.01f) windSwayBridge else null

        for (i in xs.indices) {
            val tx = xs[i]
            val ty = ys[i]
            val wx = tx * tileSize
            val wy = ty * tileSize
            if (wx + tileSize < cameraOriginX || wx > cameraOriginX + visibleWorldW ||
                wy + tileSize < cameraOriginY || wy > cameraOriginY + visibleWorldH
            ) {
                continue
            }

            val dstLeft = ((wx - cameraOriginX) * worldScale).roundToInt().toFloat()
            val dstTop = ((wy - cameraOriginY) * worldScale).roundToInt().toFloat()
            val dstRight = ((wx + tileSize - cameraOriginX) * worldScale).roundToInt().toFloat()
            val dstBottom = ((wy + tileSize - cameraOriginY) * worldScale).roundToInt().toFloat()
            val dstW = (dstRight - dstLeft).coerceAtLeast(1f)
            val dstH = (dstBottom - dstTop).coerceAtLeast(1f)

            val kind = kinds[i]
            val tileKey = when (kind) {
                SWAY_KIND_BUSH -> "earth_bush"
                SWAY_KIND_FLOWER -> "earth_flower"
                SWAY_KIND_BOOTH_TRIM_HEAVEN -> "booth_trim_heaven"
                else -> "booth_trim"
            }
            val frameIdx = tileset?.spec?.tiles?.get(tileKey)?.firstFrameIndex()
            val swayPx = computeWindSwayPx(
                tileX = tx,
                windPhaseSec = windPhaseSec,
                windStrength = effectiveWind,
                worldScale = worldScale,
                allowMotion = enableWindSway
            )

            if (tileset != null && frameIdx != null && sheetBitmap != null) {
                val col = frameIdx % sheetCols
                val row = frameIdx / sheetCols
                val srcLeft = col * sheetTileSize
                val srcTop = row * sheetTileSize
                if (srcLeft + sheetTileSize <= sheetBitmap.width &&
                    srcTop + sheetTileSize <= sheetBitmap.height
                ) {
                    val handledAgsl = bridge?.drawWindSwayTile(
                        drawScope = drawScope,
                        tilesSheet = sheetBitmap,
                        srcLeft = srcLeft,
                        srcTop = srcTop,
                        tileSize = sheetTileSize,
                        dstLeft = dstLeft,
                        dstTop = dstTop,
                        dstW = dstW,
                        dstH = dstH,
                        windPhaseSec = windPhaseSec,
                        windStrength = effectiveWind,
                        anchorTop = 0f,
                        seed = tx * 1.37f,
                        pixelSize = px,
                        padX = padX
                    ) == true

                    if (!handledAgsl) {
                        val dstIntSize = IntSize(dstW.roundToInt().coerceAtLeast(1), dstH.roundToInt().coerceAtLeast(1))
                        val srcOffset = IntOffset(srcLeft, srcTop)
                        val srcSize = IntSize(sheetTileSize, sheetTileSize)
                        if (effectiveWind <= 0.01f) {
                            drawScope.drawImage(
                                image = tileset.tilesSheet,
                                srcOffset = srcOffset,
                                srcSize = srcSize,
                                dstOffset = IntOffset(dstLeft.roundToInt(), dstTop.roundToInt()),
                                dstSize = dstIntSize,
                                filterQuality = FilterQuality.None
                            )
                        } else {
                            // Fallback Canvas 3-strip horizontal shear (puncak bergoyang, akar tetap menempel).
                            val stripH = dstH / 3f
                            for (s in 0 until 3) {
                                val weight = when (s) {
                                    0 -> 1.0f
                                    1 -> 0.45f
                                    else -> 0f
                                }
                                val shift = (swayPx * weight).roundToInt()
                                val sTop = dstTop + s * stripH
                                val sBottom = sTop + stripH + 0.5f
                                drawScope.clipRect(
                                    left = dstLeft - padX,
                                    top = sTop,
                                    right = dstLeft + dstW + padX,
                                    bottom = sBottom
                                ) {
                                    drawScope.drawImage(
                                        image = tileset.tilesSheet,
                                        srcOffset = srcOffset,
                                        srcSize = srcSize,
                                        dstOffset = IntOffset(dstLeft.roundToInt() + shift, dstTop.roundToInt()),
                                        dstSize = dstIntSize,
                                        filterQuality = FilterQuality.None
                                    )
                                }
                            }
                        }
                    }
                    continue
                }
            }

            // Fallback prosedural jika tileset belum termuat.
            val u = dstW / 32f
            val v = dstH / 32f
            val tipShift = swayPx
            val midShift = swayPx * 0.45f
            when (kind) {
                SWAY_KIND_BUSH -> {
                    drawScope.drawRect(
                        color = bushOutlineColor,
                        topLeft = Offset(dstLeft + 4f * u + midShift, dstTop + 16f * v),
                        size = Size(24f * u, 16f * v)
                    )
                    drawScope.drawRect(
                        color = grassBladeMid,
                        topLeft = Offset(dstLeft + 5f * u + midShift, dstTop + 17f * v),
                        size = Size(22f * u, 15f * v)
                    )
                    drawScope.drawRect(
                        color = grassBladeBright,
                        topLeft = Offset(dstLeft + 7f * u + tipShift, dstTop + 18f * v),
                        size = Size(17f * u, 6f * v)
                    )
                }
                SWAY_KIND_FLOWER -> {
                    drawScope.drawRect(
                        color = grassBladeMid,
                        topLeft = Offset(dstLeft + 15f * u + midShift * 0.5f, dstTop + 22f * v),
                        size = Size(2f * u, 10f * v)
                    )
                    drawScope.drawRect(
                        color = bushOutlineColor,
                        topLeft = Offset(dstLeft + 12f * u + tipShift, dstTop + 16f * v),
                        size = Size(8f * u, 7f * v)
                    )
                    drawScope.drawRect(
                        color = flowerCenterGold,
                        topLeft = Offset(dstLeft + 13f * u + tipShift, dstTop + 17f * v),
                        size = Size(6f * u, 5f * v)
                    )
                }
                else -> {
                    val isHeaven = kind == SWAY_KIND_BOOTH_TRIM_HEAVEN
                    drawScope.drawRect(
                        color = bushOutlineColor,
                        topLeft = Offset(dstLeft + 13f * u + midShift, dstTop + 8f * v),
                        size = Size(6f * u, 24f * v)
                    )
                    drawScope.drawRect(
                        color = if (isHeaven) clothWhiteColor else clothPurpleColor,
                        topLeft = Offset(dstLeft + 14f * u + midShift, dstTop + 10f * v),
                        size = Size(4f * u, 22f * v)
                    )
                    drawScope.drawRect(
                        color = flowerCenterGold,
                        topLeft = Offset(dstLeft + 12f * u + tipShift, dstTop + 6f * v),
                        size = Size(8f * u, 4f * v)
                    )
                }
            }
        }
    }

    private fun drawWindSwayGrassBlades(
        drawScope: DrawScope,
        baked: BakedTileMap,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        worldScale: Float,
        windStrength: Float,
        windPhaseSec: Float
    ) {
        val xs = baked.grassTopTileXs
        val ys = baked.grassTopTileYs
        if (xs.isEmpty()) return

        val tileSize = baked.tileMap.tileSize.toFloat()
        val px = maxOf(1f, worldScale.roundToInt().toFloat())
        val bladeW = maxOf(1f, px)
        val bladeH = maxOf(2f, 3f * worldScale)

        for (i in xs.indices) {
            val tx = xs[i]
            val ty = ys[i]
            val wx = tx * tileSize
            val wy = ty * tileSize
            if (wx + tileSize < cameraOriginX || wx > cameraOriginX + visibleWorldW ||
                wy + tileSize < cameraOriginY || wy > cameraOriginY + visibleWorldH
            ) {
                continue
            }

            val baseLeft = (wx - cameraOriginX) * worldScale
            val baseTop = (wy - cameraOriginY) * worldScale
            val sway = computeWindSwayPx(
                tileX = tx,
                windPhaseSec = windPhaseSec,
                windStrength = windStrength,
                worldScale = worldScale,
                allowMotion = true
            )

            // 3 helai rumput halus per ubin rumput permukaan yang pucuknya melambai.
            for (b in 0 until 3) {
                val fracX = (0.18f + b * 0.30f + ((tx + b) and 1) * 0.04f)
                val bx = baseLeft + fracX * tileSize * worldScale
                val tipShift = sway * (0.75f + b * 0.15f)
                val col = if ((b + tx) % 2 == 0) grassBladeBright else grassBladeMid
                drawScope.drawRect(
                    color = col,
                    topLeft = Offset(bx + tipShift, baseTop - bladeH),
                    size = Size(bladeW, bladeH)
                )
            }
        }
    }

    private fun drawAnimatedLavaTiles(
        drawScope: DrawScope,
        baked: BakedTileMap,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val tileSize = baked.tileMap.tileSize.toFloat()
        val xs = baked.lavaTileXs
        val ys = baked.lavaTileYs
        val tileset = baked.tileset
        val lavaEntry = tileset?.spec?.tiles?.get("lava")
        val frameIdx = if (lavaEntry != null && lavaEntry.frames.isNotEmpty()) {
            val animStep = if (reduceFlashing) 0 else ((elapsedMs / 320L) % lavaEntry.frames.size).toInt()
            lavaEntry.frames[animStep]
        } else {
            -1
        }
        val waveFrame = if (reduceFlashing) 0 else ((elapsedMs / 280L) % 2L).toInt()

        for (i in xs.indices) {
            val wx = xs[i] * tileSize
            val wy = ys[i] * tileSize
            if (wx + tileSize < cameraOriginX || wx > cameraOriginX + visibleWorldW ||
                wy + tileSize < cameraOriginY || wy > cameraOriginY + visibleWorldH
            ) {
                continue
            }

            val dstX = ((wx - cameraOriginX) * worldScale).roundToInt()
            val dstY = ((wy - cameraOriginY) * worldScale).roundToInt()
            val dstRight = ((wx + tileSize - cameraOriginX) * worldScale).roundToInt()
            val dstBottom = ((wy + tileSize - cameraOriginY) * worldScale).roundToInt()
            val dstW = (dstRight - dstX).coerceAtLeast(1)
            val dstH = (dstBottom - dstY).coerceAtLeast(1)

            if (tileset != null && frameIdx >= 0) {
                val cols = tileset.spec.columns
                val ts = tileset.spec.tileSize
                val col = frameIdx % cols
                val row = frameIdx / cols
                drawScope.drawImage(
                    image = tileset.tilesSheet,
                    srcOffset = IntOffset(col * ts, row * ts),
                    srcSize = IntSize(ts, ts),
                    dstOffset = IntOffset(dstX, dstY),
                    dstSize = IntSize(dstW, dstH),
                    filterQuality = FilterQuality.None
                )
            } else {
                val sx = dstX.toFloat()
                val sy = dstY.toFloat()
                val sw = dstW.toFloat()
                val sh = dstH.toFloat()
                val topOffset = sh * 0.16f
                drawScope.drawRect(
                    color = lavaColorDeep,
                    topLeft = Offset(sx, sy + topOffset),
                    size = Size(sw, sh - topOffset)
                )
                drawScope.drawRect(
                    color = lavaColorGlow,
                    topLeft = Offset(sx, sy + topOffset),
                    size = Size(sw, sh * 0.34f)
                )
                drawScope.drawRect(
                    color = lavaColorCrest,
                    topLeft = Offset(sx, sy + topOffset),
                    size = Size(sw, sh * 0.14f)
                )
                val foamX = if (waveFrame == 0) sx + sw * 0.16f else sx + sw * 0.56f
                drawScope.drawRect(
                    color = lavaColorFoam,
                    topLeft = Offset(foamX, sy + topOffset * 0.7f),
                    size = Size(sw * 0.22f, sh * 0.10f)
                )
            }
        }
    }

    private fun drawAnimatedTorches(
        drawScope: DrawScope,
        torches: List<TorchAnchor>,
        tileset: LoadedTilesetAtlas?,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean,
        torchLitStates: BooleanArray? = null
    ) {
        val torchProp = tileset?.spec?.props?.get("torch")
        val torchTile = tileset?.spec?.tiles?.get("torch")
        val torchUnlitIndex = tileset?.spec?.tiles?.get("torch_unlit")?.firstFrameIndex()
        val lanternTile = tileset?.spec?.tiles?.get("holy_lantern")
        val animStep = if (reduceFlashing) 0 else (elapsedMs / 160L).toInt()
        val flickerFrame = animStep % 2

        for (i in torches.indices) {
            val torch = torches[i]
            if (torch.x + 24f < cameraOriginX || torch.x - 24f > cameraOriginX + visibleWorldW ||
                torch.y + 24f < cameraOriginY || torch.y - 24f > cameraOriginY + visibleWorldH
            ) {
                continue
            }
            val isLit = torchLitStates == null || i !in torchLitStates.indices || torchLitStates[i]

            if (torch.zone == WorldZone.HEAVEN) {
                if (tileset != null && lanternTile != null && lanternTile.frames.isNotEmpty()) {
                    val frameIdx = lanternTile.frames[animStep % lanternTile.frames.size]
                    val cols = tileset.spec.columns
                    val ts = tileset.spec.tileSize
                    val col = frameIdx % cols
                    val row = frameIdx / cols
                    val dstX = ((torch.x - ts * 0.5f - cameraOriginX) * worldScale).roundToInt()
                    val dstY = ((torch.y - ts * 0.75f - cameraOriginY) * worldScale).roundToInt()
                    val dstSize = (ts * worldScale).roundToInt().coerceAtLeast(1)
                    drawScope.drawImage(
                        image = tileset.tilesSheet,
                        srcOffset = IntOffset(col * ts, row * ts),
                        srcSize = IntSize(ts, ts),
                        dstOffset = IntOffset(dstX, dstY),
                        dstSize = IntSize(dstSize, dstSize),
                        filterQuality = FilterQuality.None
                    )
                } else {
                    val cx = ((torch.x - cameraOriginX) * worldScale).roundToInt().toFloat()
                    val cy = ((torch.y - cameraOriginY) * worldScale).roundToInt().toFloat()
                    val px = maxOf(1f, worldScale)
                    val pulse = if (flickerFrame == 0) 0f else px
                    drawScope.drawRect(
                        color = torchBracketColor,
                        topLeft = Offset(cx - 2f * px, cy + 4f * px),
                        size = Size(4f * px, 10f * px)
                    )
                    drawScope.drawRect(
                        color = lanternGoldColor,
                        topLeft = Offset(cx - 5f * px, cy - 8f * px),
                        size = Size(10f * px, 12f * px)
                    )
                    drawScope.drawRect(
                        color = lanternCoreColor,
                        topLeft = Offset(cx - 3f * px, cy - 6f * px),
                        size = Size(6f * px, 8f * px)
                    )
                    drawScope.drawRect(
                        color = lanternGlowColor,
                        topLeft = Offset(cx - 1.5f * px, cy - 4f * px - pulse * 0.5f),
                        size = Size(3f * px, 4f * px)
                    )
                }
            } else if (!isLit) {
                if (tileset != null && torchUnlitIndex != null) {
                    val cols = tileset.spec.columns
                    val ts = tileset.spec.tileSize
                    val col = torchUnlitIndex % cols
                    val row = torchUnlitIndex / cols
                    val dstX = ((torch.x - ts * 0.5f - cameraOriginX) * worldScale).roundToInt()
                    val dstY = ((torch.y - ts * 0.75f - cameraOriginY) * worldScale).roundToInt()
                    val dstSize = (ts * worldScale).roundToInt().coerceAtLeast(1)
                    drawScope.drawImage(
                        image = tileset.tilesSheet,
                        srcOffset = IntOffset(col * ts, row * ts),
                        srcSize = IntSize(ts, ts),
                        dstOffset = IntOffset(dstX, dstY),
                        dstSize = IntSize(dstSize, dstSize),
                        filterQuality = FilterQuality.None
                    )
                } else {
                    val cx = ((torch.x - cameraOriginX) * worldScale).roundToInt().toFloat()
                    val cy = ((torch.y - cameraOriginY) * worldScale).roundToInt().toFloat()
                    val px = maxOf(1f, worldScale)
                    drawScope.drawRect(
                        color = torchWoodColor,
                        topLeft = Offset(cx - 2f * px, cy),
                        size = Size(4f * px, 14f * px)
                    )
                    drawScope.drawRect(
                        color = torchBracketColor,
                        topLeft = Offset(cx - 4f * px, cy),
                        size = Size(8f * px, 3f * px)
                    )
                    drawScope.drawRect(
                        color = torchCharcoalColor,
                        topLeft = Offset(cx - 3f * px, cy - 3f * px),
                        size = Size(6f * px, 3f * px)
                    )
                }
            } else if (tileset != null && torchProp != null && torchProp.frames.isNotEmpty()) {
                val frameIdx = torchProp.frames[animStep % torchProp.frames.size]
                val propCols = maxOf(1, tileset.propsSheet.width / torchProp.w)
                val col = frameIdx % propCols
                val row = frameIdx / propCols
                val dstX = ((torch.x - torchProp.anchor.x - cameraOriginX) * worldScale).roundToInt()
                val dstY = ((torch.y - torchProp.anchor.y - cameraOriginY) * worldScale).roundToInt()
                val dstW = (torchProp.w * worldScale).roundToInt().coerceAtLeast(1)
                val dstH = (torchProp.h * worldScale).roundToInt().coerceAtLeast(1)
                drawScope.drawImage(
                    image = tileset.propsSheet,
                    srcOffset = IntOffset(col * torchProp.w, row * torchProp.h),
                    srcSize = IntSize(torchProp.w, torchProp.h),
                    dstOffset = IntOffset(dstX, dstY),
                    dstSize = IntSize(dstW, dstH),
                    filterQuality = FilterQuality.None
                )
            } else if (tileset != null && torchTile != null && torchTile.frames.isNotEmpty()) {
                val frameIdx = torchTile.frames[animStep % torchTile.frames.size]
                val cols = tileset.spec.columns
                val ts = tileset.spec.tileSize
                val col = frameIdx % cols
                val row = frameIdx / cols
                val dstX = ((torch.x - ts * 0.5f - cameraOriginX) * worldScale).roundToInt()
                val dstY = ((torch.y - ts * 0.75f - cameraOriginY) * worldScale).roundToInt()
                val dstSize = (ts * worldScale).roundToInt().coerceAtLeast(1)
                drawScope.drawImage(
                    image = tileset.tilesSheet,
                    srcOffset = IntOffset(col * ts, row * ts),
                    srcSize = IntSize(ts, ts),
                    dstOffset = IntOffset(dstX, dstY),
                    dstSize = IntSize(dstSize, dstSize),
                    filterQuality = FilterQuality.None
                )
            } else {
                val cx = ((torch.x - cameraOriginX) * worldScale).roundToInt().toFloat()
                val cy = ((torch.y - cameraOriginY) * worldScale).roundToInt().toFloat()
                val px = maxOf(1f, worldScale)
                val flameLift = if (flickerFrame == 0) 0f else px
                drawScope.drawRect(
                    color = torchWoodColor,
                    topLeft = Offset(cx - 2f * px, cy),
                    size = Size(4f * px, 14f * px)
                )
                drawScope.drawRect(
                    color = torchBracketColor,
                    topLeft = Offset(cx - 4f * px, cy),
                    size = Size(8f * px, 3f * px)
                )
                drawScope.drawRect(
                    color = torchFlameOuter,
                    topLeft = Offset(cx - 4f * px, cy - 8f * px - flameLift),
                    size = Size(8f * px, 8f * px)
                )
                drawScope.drawRect(
                    color = torchFlameMid,
                    topLeft = Offset(cx - 3f * px, cy - 7f * px - flameLift),
                    size = Size(6f * px, 6f * px)
                )
                drawScope.drawRect(
                    color = torchFlameCore,
                    topLeft = Offset(cx - 1.5f * px, cy - 5f * px - flameLift),
                    size = Size(3f * px, 4f * px)
                )
            }
        }
    }

    private fun detectHellEndTileX(tileMap: TileMap): Int {
        for (tx in 0 until tileMap.width) {
            for (ty in 0 until tileMap.height) {
                val tile = tileMap.tileAt(tx, ty)
                if (tile == TileType.GRASS_TOP || tile == TileType.DIRT ||
                    tile == TileType.WATER || tile == TileType.WATER_DEEP ||
                    tile == TileType.CLOUD_TOP || tile == TileType.MARBLE_BRICK
                ) {
                    return tx - 1
                }
            }
        }
        return -1
    }

    private fun drawHellBedrockTile(
        canvas: Canvas,
        paint: Paint,
        x: Int,
        y: Int,
        s: Int,
        tx: Int,
        ty: Int
    ) {
        // Dasar teal-pinus abisal mulus (#051417) agar menyatu alami tanpa pola kotak grid atau bintik ungu.
        paint.color = 0xFF051417.toInt()
        canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), (y + s).toFloat(), paint)
        val h = ((tx * 73856093) xor (ty * 19349663)) and 0x7FFFFFFF
        val variant = h % 5
        if (variant == 0 || variant == 2) {
            paint.color = 0xFF0B2226.toInt()
            val ox = (h shr 3) % 18
            val oy = (h shr 7) % 18
            canvas.drawRect(x + ox.toFloat(), y + oy.toFloat(), x + ox + 6f, y + oy + 3f, paint)
        }
        if (variant == 1 || variant == 3) {
            paint.color = 0xFF081B1F.toInt()
            val ox = (h shr 5) % 20
            val oy = (h shr 9) % 20
            canvas.drawRect(x + ox.toFloat(), y + oy.toFloat(), x + ox + 8f, y + oy + 2f, paint)
        }
        if (variant == 4) {
            paint.color = 0xFF0B2226.toInt()
            val ox = (h shr 4) % 22
            val oy = (h shr 8) % 22
            canvas.drawRect(x + ox.toFloat(), y + oy.toFloat(), x + ox + 4f, y + oy + 2f, paint)
        }
    }

    private fun enrichHellMossySilhouette(
        canvas: Canvas,
        paint: Paint,
        autotileMask: Int,
        x: Int,
        y: Int,
        s: Int,
        tx: Int,
        ty: Int
    ) {
        val exposedNorth = (autotileMask and TileMap.MASK_NORTH) == 0
        val exposedSouth = (autotileMask and TileMap.MASK_SOUTH) == 0
        val seed = (tx * 29 + ty * 13) and 7

        // Variasi lumut & bintik teal halus agar blok obsidian tebal tidak terlihat rata.
        paint.color = 0xFF0B2226.toInt()
        canvas.drawRect(x + 4f + (seed and 3) * 2f, y + 14f, x + 12f + (seed and 3) * 2f, y + 17f, paint)
        if ((tx + ty) % 2 == 0) {
            paint.color = 0xFF001B23.toInt()
            canvas.drawRect(x + 18f - (seed and 3), y + 22f, x + 24f - (seed and 3), y + 25f, paint)
        }

        if (exposedNorth) {
            paint.color = 0xFF1A3D34.toInt()
            canvas.drawRect(x + (seed % 5) * 2f, y - 1f, x + 6f + (seed % 5) * 2f, y + 2f, paint)
            paint.color = 0xFF2B5B47.toInt()
            canvas.drawRect(x + 12f + (seed % 4), y - 2f, x + 18f + (seed % 4), y + 1f, paint)
            if (seed % 3 == 0) {
                paint.color = 0xFFE88868.toInt()
                canvas.drawRect(x + 8f + (seed and 3), y + 1f, x + 11f + (seed and 3), y + 3f, paint)
            }
        }

        if (exposedSouth) {
            // Jumbai lumut gantung organik di sisi bawah pulau langit Stringstar.
            paint.color = 0xFF051417.toInt()
            canvas.drawRect(x + 3f + (seed % 3), y + s - 2f, x + 8f + (seed % 3), y + s + 1f, paint)
            canvas.drawRect(x + 18f - (seed % 4), y + s - 2f, x + 24f - (seed % 4), y + s + 2f, paint)
            paint.color = 0xFF1A3D34.toInt()
            canvas.drawRect(x + 4f + (seed % 3), y + s - 1f, x + 7f + (seed % 3), y + s + 1f, paint)
            if ((tx + seed) % 2 == 0) {
                canvas.drawRect(x + 19f - (seed % 4), (y + s).toFloat(), x + 23f - (seed % 4), y + s + 2f, paint)
            }
        }
    }

    private fun drawStaticTile(
        canvas: Canvas,
        paint: Paint,
        tileType: TileType,
        autotileMask: Int,
        localX: Int,
        localY: Int,
        tileSize: Int,
        tileset: LoadedTilesetAtlas?,
        tilesBmp: Bitmap?,
        sheetCols: Int,
        sheetTileSize: Int,
        srcRect: Rect,
        dstRect: Rect,
        tx: Int,
        ty: Int,
        isHellZone: Boolean = false
    ) {
        if (isHellZone && tileType == TileType.BEDROCK) {
            drawHellBedrockTile(canvas, paint, localX, localY, tileSize, tx, ty)
            return
        }
        if (tileset != null && tilesBmp != null) {
            val tileKey = when (tileType) {
                TileType.BEDROCK -> "bedrock"
                TileType.OBSIDIAN_TOP -> "obsidian_top"
                TileType.OBSIDIAN_BRICK -> "obsidian_brick"
                TileType.DIRT -> "dirt"
                TileType.GRASS_TOP -> "grass_top"
                TileType.CLOUD_TOP -> "cloud_top"
                TileType.MARBLE_BRICK -> "marble_brick"
                TileType.WORLD_LOCK -> "world_lock"
                TileType.ONE_WAY_PLATFORM -> "platform_oneway"
                TileType.ONE_WAY_HELL -> "oneway_hell"
                TileType.ONE_WAY_CLOUD -> "oneway_cloud"
                TileType.BG_WALL -> "bg_wall"
                TileType.SIGN -> "sign"
                TileType.SIGN_HEAVEN -> "sign_heaven"
                TileType.BOOTH_TRIM -> "booth_trim"
                TileType.BOOTH_TRIM_HEAVEN -> "booth_trim_heaven"
                TileType.BUSH -> "earth_bush"
                TileType.FLOWER -> "earth_flower"
                else -> null
            }
            val index = when (tileType) {
                TileType.OBSIDIAN_TOP, TileType.OBSIDIAN_BRICK -> {
                    tileset.spec.resolveObsidianTileIndex(autotileMask)
                }
                TileType.GRASS_TOP -> {
                    tileset.spec.resolveAutotileIndex("earth", autotileMask, "grass_top")
                }
                TileType.CLOUD_TOP -> {
                    tileset.spec.resolveAutotileIndex("cloud", autotileMask, "cloud_top")
                }
                else -> if (tileKey != null) tileset.spec.tiles[tileKey]?.firstFrameIndex() else null
            }
            if (index != null) {
                val col = index % sheetCols
                val row = index / sheetCols
                srcRect.set(
                    col * sheetTileSize,
                    row * sheetTileSize,
                    (col + 1) * sheetTileSize,
                    (row + 1) * sheetTileSize
                )
                dstRect.set(localX, localY, localX + tileSize, localY + tileSize)
                if (srcRect.right <= tilesBmp.width && srcRect.bottom <= tilesBmp.height) {
                    canvas.drawBitmap(tilesBmp, srcRect, dstRect, paint)
                    if (isHellZone &&
                        (tileType == TileType.OBSIDIAN_TOP || tileType == TileType.OBSIDIAN_BRICK)
                    ) {
                        enrichHellMossySilhouette(canvas, paint, autotileMask, localX, localY, tileSize, tx, ty)
                    }
                    return
                }
            }
        }

        drawProceduralFallbackTile(
            canvas = canvas,
            paint = paint,
            tileType = tileType,
            autotileMask = autotileMask,
            x = localX,
            y = localY,
            s = tileSize,
            tx = tx,
            ty = ty
        )
    }

    private fun drawProceduralFallbackTile(
        canvas: Canvas,
        paint: Paint,
        tileType: TileType,
        autotileMask: Int,
        x: Int,
        y: Int,
        s: Int,
        tx: Int,
        ty: Int
    ) {
        when (tileType) {
            TileType.BG_WALL -> {
                paint.color = 0xFF16253A.toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), (y + s).toFloat(), paint)
                paint.color = 0xFF1E3148.toInt()
                val offset = if (ty % 2 == 0) 2f else 10f
                canvas.drawRect(x + 2f, y + 2f, x + s - 2f, y + s * 0.45f, paint)
                canvas.drawRect(x + offset, y + s * 0.55f, x + s - 2f, y + s - 2f, paint)
            }
            TileType.BEDROCK -> {
                paint.color = 0xFF211A2E.toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), (y + s).toFloat(), paint)
                paint.color = 0xFF352C47.toInt()
                val seed = (tx * 31 + ty * 17) and 3
                canvas.drawRect(x + 4f + seed * 2f, y + 4f, x + 16f + seed * 2f, y + 14f, paint)
                canvas.drawRect(x + 14f, y + 18f, x + 28f, y + 28f, paint)
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), y + 1f, paint)
            }
            TileType.OBSIDIAN_TOP, TileType.OBSIDIAN_BRICK -> {
                val exposedNorth = (autotileMask and TileMap.MASK_NORTH) == 0
                val exposedSouth = (autotileMask and TileMap.MASK_SOUTH) == 0
                val seed = (tx * 31 + ty * 17) and 7

                // Lapisan dasar lumut zamrud gelap mulus (#051417); jika sisi bawah terbuka, sisakan ruang ujung bergerigi.
                paint.color = 0xFF051417.toInt()
                val bodyBottom = if (exposedSouth) (y + s - 6).toFloat() else (y + s).toFloat()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), bodyBottom, paint)

                // Tekstur organik halus di dalam blok agar tidak datar tanpa garis kotak grid.
                paint.color = 0xFF0E2623.toInt()
                canvas.drawRect(x + 4f + seed, y + 10f, x + 10f + seed, y + 14f, paint)
                canvas.drawRect(x + 18f - seed * 0.5f, y + 18f, x + 24f - seed * 0.5f, y + 22f, paint)

                if (exposedNorth) {
                    // Puncak rumput lumut subur (#1A3D34 / #2B5B47) + aksen daun koral hangat (#E88868).
                    paint.color = 0xFF1A3D34.toInt()
                    canvas.drawRect(x.toFloat(), y + 2f, (x + s).toFloat(), y + 9f, paint)
                    paint.color = 0xFF2B5B47.toInt()
                    canvas.drawRect(x.toFloat(), y + 1f, (x + s).toFloat(), y + 5f, paint)
                    // Jumbai lumut menggantung tidak rata ke bawah.
                    paint.color = 0xFF1A3D34.toInt()
                    canvas.drawRect(x + 2f + (seed % 3) * 2f, y + 9f, x + 9f + (seed % 3) * 2f, y + 12f, paint)
                    canvas.drawRect(x + 18f, y + 9f, x + 27f, y + 11f, paint)
                    // Aksen daun/kelopak koral hangat di atas crest lumut.
                    paint.color = 0xFFE88868.toInt()
                    canvas.drawRect(x + 5f + (seed % 4), y + 1f, x + 9f + (seed % 4), y + 3f, paint)
                    canvas.drawRect(x + 21f - (seed % 3), y + 2f, x + 25f - (seed % 3), y + 4f, paint)
                }

                if (exposedSouth) {
                    // Ujung bawah pulau melayang berlumut bergerigi organik (transparent air di sela-sela).
                    paint.color = 0xFF051417.toInt()
                    canvas.drawRect(x + 1f, y + s - 6f, x + 10f, y + s - 2f, paint)
                    canvas.drawRect(x + 12f, y + s - 6f, x + 22f, y + s - 1f, paint)
                    canvas.drawRect(x + 24f, y + s - 6f, x + s - 1f, y + s - 3f, paint)
                    paint.color = 0xFF1A3D34.toInt()
                    canvas.drawRect(x + 3f, y + s - 3f, x + 8f, y + s - 1f, paint)
                    canvas.drawRect(x + 15f, y + s - 2f, x + 20f, (y + s).toFloat(), paint)
                    canvas.drawRect(x + 26f, y + s - 4f, x + 30f, y + s - 2f, paint)
                }
            }
            TileType.DIRT -> {
                paint.color = 0xFF966246.toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), (y + s).toFloat(), paint)
                paint.color = 0xFF6A4131.toInt()
                val seed = (tx * 19 + ty * 13) and 3
                canvas.drawRect(x + 3f + seed * 2f, y + 6f, x + 11f + seed * 2f, y + 12f, paint)
                canvas.drawRect(x + 17f, y + 18f, x + 26f, y + 25f, paint)
            }
            TileType.GRASS_TOP -> {
                paint.color = 0xFF966246.toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), (y + s).toFloat(), paint)
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), y + 1f, paint)
                paint.color = 0xFF7BF08C.toInt()
                canvas.drawRect(x.toFloat(), y + 1f, (x + s).toFloat(), y + 4f, paint)
                paint.color = 0xFF319C59.toInt()
                canvas.drawRect(x.toFloat(), y + 4f, (x + s).toFloat(), y + 8f, paint)
                canvas.drawRect(x + 6f, y + 8f, x + 12f, y + 12f, paint)
                canvas.drawRect(x + 20f, y + 8f, x + 26f, y + 11f, paint)
            }
            TileType.CLOUD_TOP -> {
                paint.color = 0xFF352C47.toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), y + 1f, paint)
                paint.color = 0xFFF7F8FC.toInt()
                canvas.drawRect(x.toFloat(), y + 1f, (x + s).toFloat(), y + 16f, paint)
                paint.color = 0xFFA6B5C9.toInt()
                canvas.drawRect(x.toFloat(), y + 16f, (x + s).toFloat(), (y + s).toFloat(), paint)
                paint.color = 0xFF6B7B99.toInt()
                canvas.drawRect(x.toFloat(), y + s - 2f, (x + s).toFloat(), (y + s).toFloat(), paint)
            }
            TileType.MARBLE_BRICK -> {
                paint.color = 0xFFA6B5C9.toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), (y + s).toFloat(), paint)
                paint.color = 0xFFF7F8FC.toInt()
                canvas.drawRect(x + 2f, y + 2f, x + s * 0.5f - 1f, y + s * 0.5f - 1f, paint)
                canvas.drawRect(x + s * 0.5f + 1f, y + s * 0.5f + 1f, x + s - 2f, y + s - 2f, paint)
                paint.color = 0xFF6B7B99.toInt()
                canvas.drawRect(x.toFloat(), y + s * 0.5f, (x + s).toFloat(), y + s * 0.5f + 1f, paint)
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), y + 1f, paint)
            }
            TileType.WORLD_LOCK -> {
                // Shackle besi di bagian atas + badan blok Dirt Lock berlumut hijau + lubang kunci emas.
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x + 8f, y + 1f, x + 24f, y + 11f, paint)
                paint.color = 0xFFA6B5C9.toInt()
                canvas.drawRect(x + 10f, y + 2f, x + 22f, y + 5f, paint)
                canvas.drawRect(x + 10f, y + 5f, x + 13f, y + 11f, paint)
                canvas.drawRect(x + 19f, y + 5f, x + 22f, y + 11f, paint)
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x + 3f, y + 10f, x + 29f, y + 31f, paint)
                paint.color = 0xFF319C59.toInt()
                canvas.drawRect(x + 4f, y + 11f, x + 28f, y + 15f, paint)
                paint.color = 0xFF966246.toInt()
                canvas.drawRect(x + 4f, y + 15f, x + 28f, y + 30f, paint)
                paint.color = 0xFF6A4131.toInt()
                canvas.drawRect(x + 5f, y + 26f, x + 27f, y + 30f, paint)
                paint.color = 0xFFFFC82E.toInt()
                canvas.drawRect(x + 14f, y + 17f, x + 18f, y + 24f, paint)
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x + 15f, y + 18f, x + 17f, y + 23f, paint)
            }
            TileType.ONE_WAY_PLATFORM, TileType.ONE_WAY_HELL -> {
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), y + 10f, paint)
                paint.color = if (tileType == TileType.ONE_WAY_HELL) 0xFFD98A56.toInt() else 0xFFC99D6F.toInt()
                canvas.drawRect(x.toFloat(), y + 1f, (x + s).toFloat(), y + 4f, paint)
                paint.color = if (tileType == TileType.ONE_WAY_HELL) 0xFF8C4A32.toInt() else 0xFF966246.toInt()
                canvas.drawRect(x.toFloat(), y + 4f, (x + s).toFloat(), y + 8f, paint)
                paint.color = if (tileType == TileType.ONE_WAY_HELL) 0xFF2E7D5B.toInt() else 0xFFFFC82E.toInt()
                canvas.drawRect(x + 3f, y + 7f, x + 7f, y + 10f, paint)
                canvas.drawRect(x + s - 8f, y + 7f, x + s - 4f, y + 10f, paint)
                if (tileType == TileType.ONE_WAY_HELL) {
                    paint.color = 0xFFFFA872.toInt()
                    canvas.drawRect(x + 4f, y + 2f, x + 6f, y + 3f, paint)
                    canvas.drawRect(x + s - 6f, y + 2f, x + s - 4f, y + 3f, paint)
                }
            }
            TileType.ONE_WAY_CLOUD -> {
                paint.color = 0xFF352C47.toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + s).toFloat(), y + 10f, paint)
                paint.color = 0xFFF7F8FC.toInt()
                canvas.drawRect(x.toFloat(), y + 1f, (x + s).toFloat(), y + 5f, paint)
                paint.color = 0xFFA6B5C9.toInt()
                canvas.drawRect(x.toFloat(), y + 5f, (x + s).toFloat(), y + 8f, paint)
                paint.color = 0xFFFFC82E.toInt()
                canvas.drawRect(x.toFloat(), y + 8f, (x + s).toFloat(), y + 9f, paint)
            }
            TileType.BUSH -> {
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x + 4f, y + 16f, x + 28f, (y + s).toFloat(), paint)
                paint.color = 0xFF319C59.toInt()
                canvas.drawRect(x + 5f, y + 17f, x + 27f, (y + s).toFloat(), paint)
                paint.color = 0xFF7BF08C.toInt()
                canvas.drawRect(x + 7f, y + 18f, x + 24f, y + 24f, paint)
            }
            TileType.FLOWER -> {
                paint.color = 0xFF319C59.toInt()
                canvas.drawRect(x + 15f, y + 22f, x + 17f, (y + s).toFloat(), paint)
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x + 12f, y + 16f, x + 20f, y + 23f, paint)
                paint.color = 0xFFFFC82E.toInt()
                canvas.drawRect(x + 13f, y + 17f, x + 19f, y + 22f, paint)
            }
            TileType.SIGN, TileType.SIGN_HEAVEN -> {
                val isHeaven = tileType == TileType.SIGN_HEAVEN
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x + 12f, y + 16f, x + 20f, (y + s).toFloat(), paint)
                paint.color = if (isHeaven) 0xFF6B7B99.toInt() else 0xFF6A4131.toInt()
                canvas.drawRect(x + 13f, y + 16f, x + 19f, (y + s).toFloat(), paint)
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x + 4f, y + 6f, x + 28f, y + 18f, paint)
                paint.color = if (isHeaven) 0xFFF7F8FC.toInt() else 0xFFC99D6F.toInt()
                canvas.drawRect(x + 5f, y + 7f, x + 27f, y + 17f, paint)
                paint.color = if (isHeaven) 0xFFFFC82E.toInt() else 0xFF120D18.toInt()
                canvas.drawRect(x + 8f, y + 10f, x + 24f, y + 11f, paint)
                canvas.drawRect(x + 8f, y + 13f, x + 20f, y + 14f, paint)
            }
            TileType.BOOTH_TRIM, TileType.BOOTH_TRIM_HEAVEN -> {
                val isHeaven = tileType == TileType.BOOTH_TRIM_HEAVEN
                paint.color = 0xFF120D18.toInt()
                canvas.drawRect(x + 13f, y + 8f, x + 19f, (y + s).toFloat(), paint)
                paint.color = if (isHeaven) 0xFFF7F8FC.toInt() else 0xFF5E3696.toInt()
                canvas.drawRect(x + 14f, y + 10f, x + 18f, (y + s).toFloat(), paint)
                paint.color = 0xFFFFC82E.toInt()
                canvas.drawRect(x + 12f, y + 6f, x + 20f, y + 10f, paint)
            }
            else -> Unit
        }
    }
}
