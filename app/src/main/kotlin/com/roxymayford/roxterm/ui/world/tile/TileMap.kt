package com.roxymayford.roxterm.ui.world.tile

/**
 * Perhitungan peta grid ubin 2D datar berbasis `IntArray` untuk lapisan depan & latar dunia.
 *
 * Seluruh operasi kueri koordinat dan autotile bersifat bebas-alokasi dan murni Kotlin tanpa ketergantungan Android
 * sehingga dapat dijalankan di JVM unit test maupun pada simulasi 60 Hz.
 */
class TileMap(
    val width: Int,
    val height: Int,
    val tileSize: Int = DEFAULT_TILE_SIZE,
    private val fgTiles: IntArray,
    private val bgTiles: IntArray
) {
    init {
        require(width > 0) { "Lebar TileMap harus > 0, diterima $width" }
        require(height > 0) { "Tinggi TileMap harus > 0, diterima $height" }
        require(tileSize > 0) { "Ukuran tileSize harus > 0, diterima $tileSize" }
        val expectedSize = width * height
        require(fgTiles.size == expectedSize) {
            "Ukuran fgTiles (${fgTiles.size}) harus sama dengan width * height ($expectedSize)"
        }
        require(bgTiles.size == expectedSize) {
            "Ukuran bgTiles (${bgTiles.size}) harus sama dengan width * height ($expectedSize)"
        }
    }

    /** Lebar total dunia dalam piksel logis (`1x`). */
    val worldWidthPx: Float
        get() = (width * tileSize).toFloat()

    /** Tinggi total dunia dalam piksel logis (`1x`). */
    val worldHeightPx: Float
        get() = (height * tileSize).toFloat()

    /** Memeriksa apakah koordinat grid `(x, y)` berada di dalam batas peta. */
    fun inBounds(x: Int, y: Int): Boolean = x in 0 until width && y in 0 until height

    /** Mengembalikan [TileType] lapisan depan pada koordinat grid `(x, y)`, atau [TileType.AIR] di luar batas. */
    fun tileAt(x: Int, y: Int): TileType {
        if (!inBounds(x, y)) return TileType.AIR
        return TileType.fromId(fgTiles[y * width + x])
    }

    /** Mengembalikan [TileType] lapisan latar belakang pada koordinat grid `(x, y)`, atau [TileType.AIR] di luar batas. */
    fun bgTileAt(x: Int, y: Int): TileType {
        if (!inBounds(x, y)) return TileType.AIR
        return TileType.fromId(bgTiles[y * width + x])
    }

    /** Mengembalikan `true` jika ubin lapisan depan di `(x, y)` bertipe tumbukan [TileCollision.SOLID]. */
    fun isSolid(x: Int, y: Int): Boolean = isSolid(x, y, isWaterFrozen = false)

    /**
     * Mengembalikan `true` jika ubin lapisan depan di `(x, y)` padat; saat [isWaterFrozen] bernilai `true`
     * (musim Salju), permukaan danau [TileType.WATER] membeku menjadi lapisan es padat yang dapat diinjak.
     */
    fun isSolid(x: Int, y: Int, isWaterFrozen: Boolean): Boolean {
        val tile = tileAt(x, y)
        if (tile.collision == TileCollision.SOLID) return true
        return isWaterFrozen && tile == TileType.WATER
    }

    /** Mengembalikan `true` jika ubin lapisan depan di `(x, y)` bertipe cairan [TileCollision.LIQUID]. */
    fun isLiquid(x: Int, y: Int): Boolean = tileAt(x, y).collision == TileCollision.LIQUID

    /** Mengembalikan `true` jika ubin di `(x, y)` adalah permukaan danau yang membeku menjadi es. */
    fun isFrozenWaterSurface(x: Int, y: Int, isWaterFrozen: Boolean): Boolean =
        isWaterFrozen && tileAt(x, y) == TileType.WATER

    /** Mengembalikan `true` jika ubin lapisan depan di `(x, y)` bertipe [TileCollision.ONE_WAY]. */
    fun isOneWay(x: Int, y: Int): Boolean = tileAt(x, y).collision == TileCollision.ONE_WAY

    /**
     * Menghitung bitmask autotile 4-arah cardinal (`N=1, E=2, S=4, W=8`) berdasarkan grup material ubin `(x, y)`.
     *
     * Mengembalikan `0` apabila ubin pada `(x, y)` tidak termasuk ke dalam [AutotileGroup].
     */
    fun cardinalMask(x: Int, y: Int): Int {
        val group = tileAt(x, y).autotileGroup
        if (group == AutotileGroup.NONE) return 0
        var mask = 0
        if (isSameGroupNeighbor(x, y - 1, group)) mask = mask or MASK_NORTH
        if (isSameGroupNeighbor(x + 1, y, group)) mask = mask or MASK_EAST
        if (isSameGroupNeighbor(x, y + 1, group)) mask = mask or MASK_SOUTH
        if (isSameGroupNeighbor(x - 1, y, group)) mask = mask or MASK_WEST
        return mask
    }

    private fun isSameGroupNeighbor(x: Int, y: Int, group: AutotileGroup): Boolean {
        if (!inBounds(x, y)) return false
        val neighbor = tileAt(x, y)
        if (neighbor.autotileGroup == group) return true
        return group != AutotileGroup.CLOUD && neighbor == TileType.BEDROCK
    }

    companion object {
        const val DEFAULT_TILE_SIZE = 32
        const val MASK_NORTH = 1
        const val MASK_EAST = 2
        const val MASK_SOUTH = 4
        const val MASK_WEST = 8
    }
}

/**
 * Pembangun [TileMap] yang ringan untuk menyusun tata letak dunia sebelum membekukan buffer array.
 */
class TileMapBuilder(
    val width: Int,
    val height: Int,
    val tileSize: Int = TileMap.DEFAULT_TILE_SIZE
) {
    private val fgTiles = IntArray(width * height) { TileType.AIR.id }
    private val bgTiles = IntArray(width * height) { TileType.AIR.id }

    /** Menetapkan ubin lapisan depan pada `(x, y)` apabila berada di dalam batas. */
    fun setTile(x: Int, y: Int, type: TileType) {
        if (x in 0 until width && y in 0 until height) {
            fgTiles[y * width + x] = type.id
        }
    }

    /** Menetapkan ubin lapisan latar belakang pada `(x, y)` apabila berada di dalam batas. */
    fun setBgTile(x: Int, y: Int, type: TileType) {
        if (x in 0 until width && y in 0 until height) {
            bgTiles[y * width + x] = type.id
        }
    }

    /** Mengisi persegi panjang ubin lapisan depan pada rentang inklusif `[x0..x1] × [y0..y1]`. */
    fun fillRect(x0: Int, y0: Int, x1: Int, y1: Int, type: TileType) {
        val sx = x0.coerceIn(0, width - 1)
        val ex = x1.coerceIn(0, width - 1)
        val sy = y0.coerceIn(0, height - 1)
        val ey = y1.coerceIn(0, height - 1)
        for (y in sy..ey) {
            val rowOffset = y * width
            for (x in sx..ex) {
                fgTiles[rowOffset + x] = type.id
            }
        }
    }

    /** Mengisi persegi panjang ubin latar belakang pada rentang inklusif `[x0..x1] × [y0..y1]`. */
    fun fillBgRect(x0: Int, y0: Int, x1: Int, y1: Int, type: TileType) {
        val sx = x0.coerceIn(0, width - 1)
        val ex = x1.coerceIn(0, width - 1)
        val sy = y0.coerceIn(0, height - 1)
        val ey = y1.coerceIn(0, height - 1)
        for (y in sy..ey) {
            val rowOffset = y * width
            for (x in sx..ex) {
                bgTiles[rowOffset + x] = type.id
            }
        }
    }

    /** Membangun instans [TileMap] dengan salinan array yang tidak dapat diubah dari luar. */
    fun build(): TileMap = TileMap(
        width = width,
        height = height,
        tileSize = tileSize,
        fgTiles = fgTiles.copyOf(),
        bgTiles = bgTiles.copyOf()
    )
}
