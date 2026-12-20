package com.roxymayford.roxterm.ui.world.tile

/**
 * Perilaku tumbukan fisik sebuah jenis ubin pada dunia platformer *Seven Sins Realm*.
 */
enum class TileCollision {
    /** Padat di keempat sisi: menahan gerakan horizontal maupun vertikal. */
    SOLID,

    /** Platform satu arah: ditembus dari bawah, dapat dipijak dari atas, dan dapat dituruni. */
    ONE_WAY,

    /** Tidak memiliki kolisi fisik (latar belakang, penanda, dekorasi). */
    NONE,

    /** Ubin bahaya visual (lava animasi) tanpa kolisi padat; dasar bedrock di bawahnya menahan pemain. */
    HAZARD_VISUAL,

    /** Ubin cairan danau (berenang saat cair, membeku menjadi es padat di musim Salju). */
    LIQUID
}

/**
 * Grup autotile 4-bit cardinal agar material berbeda tidak saling menyambung di perbatasan zona.
 */
enum class AutotileGroup {
    NONE,
    OBSIDIAN,
    EARTH,
    CLOUD
}

/**
 * Daftar seluruh jenis ubin dunia 2D *Seven Sins Realm* bergaya *Growtopia* (`32 × 32 px`).
 */
enum class TileType(
    val id: Int,
    val collision: TileCollision,
    val autotileGroup: AutotileGroup = AutotileGroup.NONE
) {
    AIR(id = 0, collision = TileCollision.NONE),
    BEDROCK(id = 1, collision = TileCollision.SOLID),
    OBSIDIAN_TOP(id = 2, collision = TileCollision.SOLID, autotileGroup = AutotileGroup.OBSIDIAN),
    OBSIDIAN_BRICK(id = 3, collision = TileCollision.SOLID, autotileGroup = AutotileGroup.OBSIDIAN),
    LAVA(id = 4, collision = TileCollision.HAZARD_VISUAL),
    ONE_WAY_PLATFORM(id = 5, collision = TileCollision.ONE_WAY),
    BG_WALL(id = 6, collision = TileCollision.NONE),
    SIGN(id = 7, collision = TileCollision.NONE),
    BOOTH_TRIM(id = 8, collision = TileCollision.NONE),
    GRASS_TOP(id = 9, collision = TileCollision.SOLID, autotileGroup = AutotileGroup.EARTH),
    DIRT(id = 10, collision = TileCollision.SOLID, autotileGroup = AutotileGroup.EARTH),
    CLOUD_TOP(id = 11, collision = TileCollision.SOLID, autotileGroup = AutotileGroup.CLOUD),
    MARBLE_BRICK(id = 12, collision = TileCollision.SOLID, autotileGroup = AutotileGroup.CLOUD),
    WORLD_LOCK(id = 13, collision = TileCollision.SOLID),
    ONE_WAY_HELL(id = 14, collision = TileCollision.ONE_WAY),
    ONE_WAY_CLOUD(id = 15, collision = TileCollision.ONE_WAY),
    BUSH(id = 16, collision = TileCollision.NONE),
    FLOWER(id = 17, collision = TileCollision.NONE),
    SIGN_HEAVEN(id = 18, collision = TileCollision.NONE),
    BOOTH_TRIM_HEAVEN(id = 19, collision = TileCollision.NONE),
    WATER(id = 20, collision = TileCollision.LIQUID),
    WATER_DEEP(id = 21, collision = TileCollision.LIQUID);

    companion object {
        private val byId = entries.toTypedArray()

        /**
         * Mengembalikan [TileType] berdasarkan [id] integer atau [AIR] bila di luar jangkauan.
         */
        fun fromId(id: Int): TileType =
            if (id in byId.indices) byId[id] else AIR
    }
}
