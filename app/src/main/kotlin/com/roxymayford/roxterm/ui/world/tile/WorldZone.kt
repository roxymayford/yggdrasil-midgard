package com.roxymayford.roxterm.ui.world.tile

import androidx.compose.runtime.Immutable
import kotlin.math.floor

/**
 * Tiga alam horizontal pada dunia terbuka *Seven Sins Realm*.
 */
enum class WorldZone(
    val hudLabel: String,
    val displayTitle: String,
    val accentColorArgb: Long
) {
    HELL(
        hudLabel = "STRINGSTAR",
        displayTitle = "STRINGSTAR FIELDS",
        accentColorArgb = 0xFFFFA872L
    ),
    EARTH(
        hudLabel = "EARTH",
        displayTitle = "BUMI",
        accentColorArgb = 0xFF7BF08CL
    ),
    HEAVEN(
        hudLabel = "HEAVEN",
        displayTitle = "SURGA",
        accentColorArgb = 0xFFFFC82EL
    )
}

/**
 * Batas grid dan koordinat dunia (`1x` piksel) untuk ketiga zona [WorldZone].
 */
@Immutable
data class ZoneBounds(
    val hellEndTileX: Int,
    val heavenStartTileX: Int,
    val centerTileX: Int,
    val tileSize: Int = RealmLayout.TILE_SIZE
) {
    /** Batas X dunia akhir zona Neraka (tepi kiri zona Bumi). */
    val hellEndWorldX: Float
        get() = (hellEndTileX + 1) * tileSize.toFloat()

    /** Batas X dunia awal zona Surga (tepi kanan zona Bumi). */
    val heavenStartWorldX: Float
        get() = heavenStartTileX * tileSize.toFloat()

    /** Menentukan [WorldZone] berdasarkan indeks kolom tile [tx]. */
    fun zoneAtTile(tx: Int): WorldZone = when {
        tx <= hellEndTileX -> WorldZone.HELL
        tx >= heavenStartTileX -> WorldZone.HEAVEN
        else -> WorldZone.EARTH
    }

    /** Menentukan [WorldZone] berdasarkan koordinat dunia [worldX] dalam piksel logis `1x`. */
    fun zoneAtWorldX(worldX: Float): WorldZone {
        val tx = floor(worldX / tileSize.toFloat()).toInt()
        return zoneAtTile(tx)
    }
}
