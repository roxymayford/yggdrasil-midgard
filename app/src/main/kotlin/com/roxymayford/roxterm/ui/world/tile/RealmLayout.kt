package com.roxymayford.roxterm.ui.world.tile

import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.domain.model.CharacterSkin
import kotlin.math.abs

/**
 * Definisi satu bilik agen (platform datar, pintu portal terminal, papan penanda, dan posisi Bot)
 * di dalam zona Neraka atau Surga pada dunia *Seven Sins Realm*.
 */
@Immutable
data class BoothSlot(
    val slotIndex: Int,
    val id: String,
    val x: Float,
    val y: Float,
    val doorX: Float,
    val doorY: Float,
    val signX: Float,
    val signY: Float,
    val preferredSkin: CharacterSkin,
    val title: String,
    val zone: WorldZone = WorldZone.HELL
)

/**
 * Titik jangkar sumber cahaya (obor api di Neraka atau lentera suci di Surga).
 */
@Immutable
data class TorchAnchor(
    val x: Float,
    val y: Float,
    val isBrazier: Boolean = false,
    val zone: WorldZone = WorldZone.HELL
)

/**
 * Geometri kolisi atap sirap kayu & dinding samping gubuk Sarang NPC (`npc_nest_shelter`, `240×120`, anchor `(120, 116)`)
 * sehingga kepingan salju dan hembusan badai salju berhenti tepat di atap kayu dan dinding samping.
 */
@Immutable
data class NestShelterBounds(
    val centerX: Float,
    val floorY: Float,
    val roofLeftX: Float = centerX - 118f,
    val roofRightX: Float = centerX + 118f,
    val roofPeakY: Float = floorY - 108f,
    val roofEavesY: Float = floorY - 82f,
    val leftWallX: Float = centerX - 108f,
    val rightWallX: Float = centerX + 108f
) {
    /** Mengembalikan koordinat Y permukaan atas atap kayu miring pada posisi dunia [worldX]. */
    fun roofSurfaceYAt(worldX: Float): Float {
        val halfSpan = ((roofRightX - roofLeftX) * 0.5f).coerceAtLeast(1f)
        val frac = (abs(worldX - centerX) / halfSpan).coerceIn(0f, 1f)
        return roofPeakY + frac * (roofEavesY - roofPeakY)
    }

    /** Bernilai `true` apabila titik dunia `(worldX, worldY)` berada di dalam area terlindung gubuk kayu. */
    fun isInsideShelter(worldX: Float, worldY: Float): Boolean {
        if (worldX < leftWallX || worldX > rightWallX) return false
        return worldY >= roofSurfaceYAt(worldX) && worldY <= floorY + 2f
    }

    /** Bernilai `true` apabila posisi horizontal [worldX] berada di bawah bentangan atap kayu. */
    fun isUnderRoofSpan(worldX: Float): Boolean = worldX in roofLeftX..roofRightX
}

/**
 * Satu platform atau pulau langit khusus arena tempur di dalam Stringstar Fields (`WorldZone.HELL`).
 *
 * @property thicknessTiles ketebalan vertikal struktur dalam satuan ubin (`2` untuk pulau langit padat,
 *   `1` untuk jembatan/balkon terakota satu arah).
 * @property isFloatingIsland `true` apabila merupakan pulau langit padat 2-ubin berlumut, `false` untuk
 *   jembatan/balkon cantilever terakota tipis.
 */
@Immutable
data class HellArenaPlatform(
    val sectionIndex: Int,
    val leftX: Float,
    val rightX: Float,
    val surfaceY: Float,
    val thicknessTiles: Int = 1,
    val isFloatingIsland: Boolean = false
)

/**
 * Paket tata letak lengkap dunia *Seven Sins Realm* hasil pembangkitan deterministik [RealmLayout.build].
 */
@Immutable
data class RealmWorld(
    val tileMap: TileMap,
    val zoneBounds: ZoneBounds,
    val booths: List<BoothSlot>,
    val torches: List<TorchAnchor>,
    val spawnX: Float,
    val spawnY: Float,
    val whiteDoorX: Float,
    val whiteDoorY: Float,
    val lavaStartTileX: Int,
    val lavaWidthTiles: Int,
    val butlerX: Float = spawnX - 48f,
    val butlerY: Float = spawnY,
    val erebusX: Float = spawnX + RealmLayout.TILE_SIZE * 2f,
    val erebusY: Float = spawnY,
    val yggdrasilX: Float = spawnX - RealmLayout.TILE_SIZE * 4f,
    val yggdrasilY: Float = spawnY,
    val nestX: Float = spawnX - RealmLayout.TILE_SIZE * 11f,
    val nestY: Float = spawnY,
    val diningX: Float = spawnX - RealmLayout.TILE_SIZE * 18f,
    val diningY: Float = spawnY,
    val hearthBotX: Float = nestX + 86f,
    val hearthBotY: Float = nestY,
    val nestShelter: NestShelterBounds = NestShelterBounds(centerX = nestX, floorY = nestY),
    val lakeStartTileX: Int = (spawnX / RealmLayout.TILE_SIZE).toInt() - RealmLayout.LAKE_OFFSET_FROM_CENTER_TILES,
    val lakeWidthTiles: Int = RealmLayout.LAKE_WIDTH_TILES,
    val lakeDockX: Float = (lakeStartTileX + lakeWidthTiles) * RealmLayout.TILE_SIZE.toFloat() + 12f,
    val lakeDockY: Float = spawnY,
    val baitShopX: Float = spawnX - RealmLayout.TILE_SIZE * 23f,
    val baitShopY: Float = spawnY,
    val fishingRackX: Float = nestX - 88f,
    val fishingRackY: Float = nestY,
    val hellLastBossRightX: Float = RealmLayout.HELL_LAST_BOSS_WIDTH_TILES * RealmLayout.TILE_SIZE.toFloat(),
    val hellBossSanctumRightX: Float = (RealmLayout.HELL_LAST_BOSS_WIDTH_TILES +
        RealmLayout.HELL_BOSS_SANCTUM_WIDTH_TILES) * RealmLayout.TILE_SIZE.toFloat(),
    val hellThresholdRightX: Float = (RealmLayout.HELL_LAST_BOSS_WIDTH_TILES +
        RealmLayout.HELL_BOSS_SANCTUM_WIDTH_TILES +
        RealmLayout.HELL_THRESHOLD_WIDTH_TILES) * RealmLayout.TILE_SIZE.toFloat(),
    val hellArcaneHallsRightX: Float = (RealmLayout.HELL_LAST_BOSS_WIDTH_TILES +
        RealmLayout.HELL_BOSS_SANCTUM_WIDTH_TILES +
        RealmLayout.HELL_THRESHOLD_WIDTH_TILES +
        RealmLayout.HELL_ARCANE_HALLS_WIDTH_TILES) * RealmLayout.TILE_SIZE.toFloat(),
    val hellBattlePlatforms: List<HellArenaPlatform> = emptyList()
) {
    /** Koordinat X dunia tepi kiri cekungan danau Bumi. */
    val lakeLeftWorldX: Float
        get() = lakeStartTileX * RealmLayout.TILE_SIZE.toFloat()

    /** Koordinat X dunia tepi kanan cekungan danau Bumi (berbatasan dengan dermaga & tempat makan). */
    val lakeRightWorldX: Float
        get() = (lakeStartTileX + lakeWidthTiles) * RealmLayout.TILE_SIZE.toFloat()

    /** Koordinat Y dunia permukaan air danau (sejajar permukaan rumput Bumi). */
    val lakeSurfaceWorldY: Float
        get() = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

    /** Koordinat Y dunia dasar bedrock cekungan danau. */
    val lakeBottomWorldY: Float
        get() = RealmLayout.BEDROCK_START_ROW * RealmLayout.TILE_SIZE.toFloat()

    /**
     * Mengembalikan koordinat Y permukaan lantai solid yang tersambung ke tanah dasar di zona
     * Stringstar/Hell pada posisi dunia [worldX] (memindai `GROUND_SURFACE_ROW - 2` hingga
     * `GROUND_SURFACE_ROW`), sehingga pulau langit melayang (`row <= 16`) dan jembatan satu arah
     * tidak pernah dikira sebagai permukaan tanah dasar.
     */
    fun hellGroundSurfaceYAt(worldX: Float): Float =
        RealmLayout.hellGroundSurfaceYAt(tileMap, worldX)
}

/**
 * Generator tata letak dunia platformer terbuka 3-zona *Seven Sins Realm* bergaya *Growtopia*:
 * - **Neraka (kiri, 47 tile dasar):** Obsidian, kolam lava 2 ubin, Hell Gate Door, obor, & **5 bilik awal**
 *   (meluas simetris bila agen > 12).
 * - **Bumi (tengah, radius ±23 tile = 47 tile):** Lobby utama berisi White Door di atas Bedrock tengah,
 *   blok **Dirt Lock** solid di atas pintu (`row 18`), Pohon Raksasa Yggdrasil (`192×224`), Ratatoskr tepat di
 *   sampingnya, Erebus, **2 bilik bot utama** di sisi kanan spawn, serta area sanctuary sebelah kiri Yggdrasil
 *   berisi **Sarang NPC (`npc_nest`)** dan **Tempat Makan Pagi (`npc_dining`)** di padang rumput terbuka.
 * - **Surga (kanan, 47 tile dasar):** Permukaan awan, marmer/emas, Pearly Gate Door, lentera suci, & **5 bilik awal**
 *   (meluas simetris bila agen > 12).
 *
 * Ketiga zona memiliki lebar dasar yang **seimbang sama besar (47 / 47 / 47 ubin = 141 ubin total)**.
 * Seluruh kenaikan vertikal (`<= 2` ubin) dan celah horizontal (`<= 2` ubin) mengikuti metrik `jump_tuner.py`
 * (`apex = 2.80` ubin, `gap_reach = 3.01` ubin) dengan margin keselamatan `0.7x`.
 */
object RealmLayout {

    const val TILE_SIZE = 32
    const val EARTH_RADIUS_TILES = 23
    const val EARTH_LEFT_EXTENSION_TILES = 26
    const val EARTH_LEFT_RADIUS_TILES = EARTH_RADIUS_TILES + EARTH_LEFT_EXTENSION_TILES
    const val EARTH_WIDTH_TILES = EARTH_LEFT_RADIUS_TILES + 1 + EARTH_RADIUS_TILES
    const val LAKE_WIDTH_TILES = 16
    const val LAKE_OFFSET_FROM_CENTER_TILES = 44
    const val EARTH_BASE_BOOTH_COUNT = 2
    const val BASE_HEIGHT_TILES = 24
    const val BASE_BOOTH_CAPACITY = 12

    const val GROUND_SURFACE_ROW = 20
    const val SUBSURFACE_ROW = 21
    const val BEDROCK_START_ROW = 22
    const val LOWER_BOOTH_ROW = 18
    const val UPPER_BOOTH_ROW = 16
    const val BOOTH_BAY_PITCH_TILES = 8
    const val BOOTH_FLOOR_WIDTH_TILES = 7
    const val SIDE_OUTER_MARGIN_TILES = 2
    const val SIDE_INNER_MARGIN_TILES = 5
    const val LAVA_PIT_WIDTH_TILES = 2

    // Perluasan Stringstar Fields (154 tile total, 5 section):
    // Reaper's Citadel (38) + Astral Sanctum (36) + Twilight Bridge (14)
    // + Floating Canopy (34) + Starlit Meadow (32) = 154 tile.
    const val HELL_LAST_BOSS_WIDTH_TILES = 38
    const val HELL_BOSS_SANCTUM_WIDTH_TILES = 36
    const val HELL_THRESHOLD_WIDTH_TILES = 14
    const val HELL_ARCANE_HALLS_WIDTH_TILES = 34
    const val HELL_OUTSKIRTS_WIDTH_TILES = 32
    const val HELL_BATTLEGROUND_EXTENSION_TILES =
        HELL_LAST_BOSS_WIDTH_TILES + HELL_BOSS_SANCTUM_WIDTH_TILES +
            HELL_THRESHOLD_WIDTH_TILES + HELL_ARCANE_HALLS_WIDTH_TILES
    const val HELL_TOTAL_WIDTH_TILES =
        HELL_LAST_BOSS_WIDTH_TILES + HELL_BOSS_SANCTUM_WIDTH_TILES +
            HELL_THRESHOLD_WIDTH_TILES + HELL_ARCANE_HALLS_WIDTH_TILES + HELL_OUTSKIRTS_WIDTH_TILES

    // Landmark bersama zona Stringstar Fields untuk sinkronisasi geometri & renderer.
    const val FLYING_OBELISK_TILE_X = 19
    const val TWILIGHT_REED_START_TX = 76
    const val TWILIGHT_REED_END_TX = 85
    const val TWILIGHT_BRIDGE_START_TX = 75
    const val TWILIGHT_BRIDGE_END_TX = 86

    // Menara tebing panjat khusus Knight & dataran tempur Pulau Langit tinggi (row 7).
    const val SKY_CLIMB_WALL_LEFT_TX = 127
    const val SKY_CLIMB_WALL_RIGHT_TX = 128
    const val SKY_CLIMB_WALL_TOP_ROW = 7
    const val SKY_CLIMB_WALL_BOTTOM_ROW = 15
    const val SKY_ISLAND_ROW = 7
    const val SKY_FROST_DIVIDER_TX = 66

    private const val BASE_SIDE_BOOTHS = 10
    private const val BASE_CENTER_TILE_X =
        HELL_TOTAL_WIDTH_TILES + EARTH_LEFT_RADIUS_TILES

    /** Koordinat X spawn bawaan (pusat White Door di peta dasar). */
    const val DEFAULT_SPAWN_X = BASE_CENTER_TILE_X * TILE_SIZE + 16f

    /** Koordinat Y permukaan tanah spawn bawaan (`row 20`). */
    const val DEFAULT_SPAWN_Y = GROUND_SURFACE_ROW * TILE_SIZE.toFloat()

    const val PROXIMITY_RADIUS_PX = 56f
    const val DOOR_HALF_WIDTH_PX = 24f
    const val DOOR_HALF_HEIGHT_PX = 36f
    const val INTERACT_DURATION_MS = 520L

    internal fun hellGroundSurfaceYAt(tileMap: TileMap, worldX: Float): Float {
        val tx = (worldX / TILE_SIZE).toInt().coerceIn(0, tileMap.width - 1)
        for (row in (GROUND_SURFACE_ROW - 2)..GROUND_SURFACE_ROW) {
            val tile = tileMap.tileAt(tx, row)
            val isGroundSolid =
                tile == TileType.OBSIDIAN_TOP ||
                    tile == TileType.OBSIDIAN_BRICK ||
                    tile == TileType.BEDROCK
            val isConnectedToGround =
                row == GROUND_SURFACE_ROW || tileMap.isSolid(tx, row + 1)
            if (isGroundSolid && isConnectedToGround) {
                return row * TILE_SIZE.toFloat()
            }
        }
        return GROUND_SURFACE_ROW * TILE_SIZE.toFloat()
    }

    /**
     * Membangun dunia *Seven Sins Realm* dengan ketiga zona Neraka, Bumi, dan Surga sama besar
     * (masing-masing 47 ubin dasar menampung 14 bilik total) yang meluas simetris bila agen > 14.
     */
    fun build(agentCount: Int = BASE_BOOTH_CAPACITY): RealmWorld {
        val boothCount = maxOf(BASE_BOOTH_CAPACITY, agentCount)
        val heavenBoothCount = (boothCount - EARTH_BASE_BOOTH_COUNT).coerceAtLeast(0)
        val sideBooths = maxOf(BASE_SIDE_BOOTHS, heavenBoothCount)

        val sideWidth = SIDE_OUTER_MARGIN_TILES + SIDE_INNER_MARGIN_TILES + sideBooths * BOOTH_BAY_PITCH_TILES
        val hellWidth = HELL_TOTAL_WIDTH_TILES
        val widthTiles = hellWidth + EARTH_WIDTH_TILES + sideWidth
        val heightTiles = BASE_HEIGHT_TILES

        val centerTileX = hellWidth + EARTH_LEFT_RADIUS_TILES
        val hellEndTileX = centerTileX - EARTH_LEFT_RADIUS_TILES - 1
        val heavenStartTileX = centerTileX + EARTH_RADIUS_TILES + 1
        val zoneBounds = ZoneBounds(
            hellEndTileX = hellEndTileX,
            heavenStartTileX = heavenStartTileX,
            centerTileX = centerTileX,
            tileSize = TILE_SIZE
        )

        val builder = TileMapBuilder(width = widthTiles, height = heightTiles, tileSize = TILE_SIZE)

        // Dinding pembatas luar kiri & kanan terbuka (open-air tanpa atap).
        builder.fillRect(0, 0, 0, GROUND_SURFACE_ROW, TileType.OBSIDIAN_BRICK)
        builder.fillRect(widthTiles - 1, 0, widthTiles - 1, GROUND_SURFACE_ROW, TileType.MARBLE_BRICK)

        // Dasar bedrock penuh di baris 22..23 seluruh dunia.
        builder.fillRect(0, BEDROCK_START_ROW, widthTiles - 1, heightTiles - 1, TileType.BEDROCK)

        // 1. ZONA NERAKA (kiri, 47 tile dasar setara Bumi): permukaan obsidian + bata obsidian di baris 21 + kolam lava 2 ubin.
        builder.fillRect(1, GROUND_SURFACE_ROW, hellEndTileX, GROUND_SURFACE_ROW, TileType.OBSIDIAN_TOP)
        builder.fillRect(0, SUBSURFACE_ROW, hellEndTileX, SUBSURFACE_ROW, TileType.OBSIDIAN_BRICK)
        val lavaStartTileX = hellEndTileX - 2
        builder.fillRect(
            lavaStartTileX,
            GROUND_SURFACE_ROW,
            lavaStartTileX + LAVA_PIT_WIDTH_TILES - 1,
            GROUND_SURFACE_ROW,
            TileType.LAVA
        )

        // 2. ZONA BUMI (tengah, perluasan kiri 37 tile utk Danau + kanan 23 tile = 61 tile total).
        val earthStartX = centerTileX - EARTH_LEFT_RADIUS_TILES
        val earthEndX = centerTileX + EARTH_RADIUS_TILES
        builder.fillRect(earthStartX, GROUND_SURFACE_ROW, earthEndX, GROUND_SURFACE_ROW, TileType.GRASS_TOP)
        builder.fillRect(earthStartX, SUBSURFACE_ROW, earthEndX, SUBSURFACE_ROW, TileType.DIRT)
        builder.setTile(centerTileX, GROUND_SURFACE_ROW, TileType.BEDROCK)
        // Blok Dirt Lock solid tepat di atas White Door (row 18 = 64 px / 2.0 ubin dari lantai, aman dilompati).
        builder.setTile(centerTileX, GROUND_SURFACE_ROW - 2, TileType.WORLD_LOCK)

        // Cekungan Danau Bumi luas 16 tile (512 px) di sebelah kiri Mimir Shop & Tempat Makan!
        val lakeStartTileX = centerTileX - LAKE_OFFSET_FROM_CENTER_TILES
        val lakeEndTileX = lakeStartTileX + LAKE_WIDTH_TILES - 1
        builder.fillRect(lakeStartTileX, GROUND_SURFACE_ROW, lakeEndTileX, GROUND_SURFACE_ROW, TileType.WATER)
        builder.fillRect(lakeStartTileX, SUBSURFACE_ROW, lakeEndTileX, SUBSURFACE_ROW, TileType.WATER_DEEP)

        // Dekorasi alam Bumi di kedua tepi zona Bumi (jauh dari danau, area spawn, & bilik bot).
        builder.setTile(earthStartX, GROUND_SURFACE_ROW - 1, TileType.BUSH)
        builder.setTile(earthStartX + 1, GROUND_SURFACE_ROW - 1, TileType.FLOWER)
        builder.setTile(earthEndX - 1, GROUND_SURFACE_ROW - 1, TileType.FLOWER)
        builder.setTile(earthEndX, GROUND_SURFACE_ROW - 1, TileType.BUSH)

        // 3. ZONA SURGA (kanan, 47 tile dasar setara Bumi): permukaan awan + marmer/emas di baris 21.
        builder.fillRect(heavenStartTileX, GROUND_SURFACE_ROW, widthTiles - 2, GROUND_SURFACE_ROW, TileType.CLOUD_TOP)
        builder.fillRect(heavenStartTileX, SUBSURFACE_ROW, widthTiles - 1, SUBSURFACE_ROW, TileType.MARBLE_BRICK)

        val torches = ArrayList<TorchAnchor>(boothCount + 20)
        val hellBattlePlatforms = ArrayList<HellArenaPlatform>(23)

        fun fillSolidMossyTerrace(x0: Int, x1: Int, surfaceRow: Int) {
            builder.fillRect(x0, surfaceRow, x1, surfaceRow, TileType.OBSIDIAN_TOP)
            builder.fillRect(x0, surfaceRow + 1, x1, SUBSURFACE_ROW, TileType.OBSIDIAN_BRICK)
        }

        fun addFloatingSkyIsland(sectionIndex: Int, x0: Int, x1: Int, topRow: Int) {
            builder.fillRect(x0, topRow, x1, topRow, TileType.OBSIDIAN_TOP)
            builder.fillRect(x0, topRow + 1, x1, topRow + 1, TileType.OBSIDIAN_BRICK)
            hellBattlePlatforms.add(
                HellArenaPlatform(
                    sectionIndex = sectionIndex,
                    leftX = x0 * TILE_SIZE.toFloat(),
                    rightX = (x1 + 1) * TILE_SIZE.toFloat(),
                    surfaceY = topRow * TILE_SIZE.toFloat(),
                    thicknessTiles = 2,
                    isFloatingIsland = true
                )
            )
        }

        fun addTerracottaLedge(
            sectionIndex: Int,
            x0: Int,
            x1: Int,
            row: Int,
            trimLeft: Boolean = false,
            trimRight: Boolean = false
        ) {
            builder.fillRect(x0, row, x1, row, TileType.ONE_WAY_HELL)
            if (trimLeft) {
                builder.setTile(x0, row - 1, TileType.BOOTH_TRIM)
            }
            if (trimRight) {
                builder.setTile(x1, row - 1, TileType.BOOTH_TRIM)
            }
            hellBattlePlatforms.add(
                HellArenaPlatform(
                    sectionIndex = sectionIndex,
                    leftX = x0 * TILE_SIZE.toFloat(),
                    rightX = (x1 + 1) * TILE_SIZE.toFloat(),
                    surfaceY = row * TILE_SIZE.toFloat(),
                    thicknessTiles = 1,
                    isFloatingIsland = false
                )
            )
        }

        // ── SECTION 5 · REAPER'S CITADEL (tx 1..37) ──
        fillSolidMossyTerrace(x0 = 1, x1 = 5, surfaceRow = GROUND_SURFACE_ROW - 1)
        fillSolidMossyTerrace(x0 = 33, x1 = 37, surfaceRow = GROUND_SURFACE_ROW - 1)
        addTerracottaLedge(sectionIndex = 5, x0 = 7, x1 = 12, row = 17, trimLeft = true, trimRight = true)
        addTerracottaLedge(sectionIndex = 5, x0 = 26, x1 = 31, row = 17, trimLeft = true, trimRight = true)
        addFloatingSkyIsland(sectionIndex = 5, x0 = 16, x1 = 22, topRow = 14)
        builder.fillBgRect(36, 13, 37, LOWER_BOOTH_ROW, TileType.BG_WALL)

        // ── SECTION 4 · ASTRAL SANCTUM (tx 38..73) ──
        fillSolidMossyTerrace(x0 = 39, x1 = 43, surfaceRow = GROUND_SURFACE_ROW - 1)
        fillSolidMossyTerrace(x0 = 68, x1 = 72, surfaceRow = GROUND_SURFACE_ROW - 1)
        addTerracottaLedge(sectionIndex = 4, x0 = 44, x1 = 49, row = 17, trimLeft = true, trimRight = true)
        addTerracottaLedge(sectionIndex = 4, x0 = 62, x1 = 67, row = 17, trimLeft = true, trimRight = true)
        addFloatingSkyIsland(sectionIndex = 4, x0 = 52, x1 = 59, topRow = 14)

        // ── SECTION 3 · TWILIGHT BRIDGE (tx 74..87, bebas mob!) ──
        fillSolidMossyTerrace(x0 = 74, x1 = 74, surfaceRow = GROUND_SURFACE_ROW - 1)
        fillSolidMossyTerrace(x0 = 87, x1 = 87, surfaceRow = GROUND_SURFACE_ROW - 1)
        builder.fillRect(
            TWILIGHT_REED_START_TX,
            GROUND_SURFACE_ROW,
            TWILIGHT_REED_END_TX,
            GROUND_SURFACE_ROW,
            TileType.LAVA
        )
        builder.fillRect(
            TWILIGHT_BRIDGE_START_TX,
            LOWER_BOOTH_ROW,
            TWILIGHT_BRIDGE_END_TX,
            LOWER_BOOTH_ROW,
            TileType.ONE_WAY_HELL
        )
        builder.fillBgRect(74, 14, 75, LOWER_BOOTH_ROW, TileType.BG_WALL)
        builder.fillBgRect(86, 14, 87, LOWER_BOOTH_ROW, TileType.BG_WALL)

        // ── SECTION 2 · FLOATING CANOPY (tx 88..121, 4 Sky-Islands!) ──
        fillSolidMossyTerrace(x0 = 101, x1 = 108, surfaceRow = GROUND_SURFACE_ROW - 1)
        // 1. West Canopy Island + cantilever wings
        addFloatingSkyIsland(sectionIndex = 2, x0 = 90, x1 = 94, topRow = 15)
        addTerracottaLedge(sectionIndex = 2, x0 = 88, x1 = 89, row = 17)
        addTerracottaLedge(sectionIndex = 2, x0 = 95, x1 = 97, row = 17, trimRight = true)
        // 2. High Starlight Spire Island + terracotta balcony
        addFloatingSkyIsland(sectionIndex = 2, x0 = 100, x1 = 105, topRow = 12)
        addTerracottaLedge(sectionIndex = 2, x0 = 106, x1 = 108, row = 14, trimRight = true)
        // 3. Mid-East Hanging Isle + cantilever step
        addFloatingSkyIsland(sectionIndex = 2, x0 = 110, x1 = 113, topRow = 15)
        addTerracottaLedge(sectionIndex = 2, x0 = 108, x1 = 109, row = 17)
        // 4. East Canopy Island + cantilever wing
        addFloatingSkyIsland(sectionIndex = 2, x0 = 115, x1 = 119, topRow = 15)
        addTerracottaLedge(sectionIndex = 2, x0 = 120, x1 = 121, row = 17, trimRight = true)

        // ── SECTION 1 · STARLIT MEADOW (tx 122..153, berbatasan dengan Bumi) ──
        fillSolidMossyTerrace(x0 = 128, x1 = 139, surfaceRow = GROUND_SURFACE_ROW - 1)
        addFloatingSkyIsland(sectionIndex = 1, x0 = 130, x1 = 136, topRow = 14)
        addTerracottaLedge(sectionIndex = 1, x0 = 137, x1 = 141, row = 16, trimRight = true)
        addTerracottaLedge(sectionIndex = 1, x0 = 142, x1 = 146, row = 18, trimRight = true)

        // ── MENARA TEBING PANJAT KHUSUS KNIGHT (tx 127..128, row 8..15; row 16..19 tetap terbuka!) ──
        builder.fillRect(
            SKY_CLIMB_WALL_LEFT_TX,
            SKY_CLIMB_WALL_TOP_ROW + 1,
            SKY_CLIMB_WALL_RIGHT_TX,
            SKY_CLIMB_WALL_BOTTOM_ROW,
            TileType.OBSIDIAN_BRICK
        )

        // ── SECTION 6 · SKY-ISLAND LOWER & MID ARENAS (row 7: Deck A, Bridge A-B, Deck B) ──
        addFloatingSkyIsland(sectionIndex = 6, x0 = 104, x1 = 128, topRow = SKY_ISLAND_ROW)
        addTerracottaLedge(sectionIndex = 6, x0 = 100, x1 = 103, row = SKY_ISLAND_ROW)
        addFloatingSkyIsland(sectionIndex = 6, x0 = 70, x1 = 99, topRow = SKY_ISLAND_ROW)

        // ── SECTION 7 · FROST CITADEL SKY-ISLAND (row 7: Bridge B-C, Deck C Boss Phase 3) ──
        addTerracottaLedge(sectionIndex = 7, x0 = SKY_FROST_DIVIDER_TX, x1 = 69, row = SKY_ISLAND_ROW)
        addFloatingSkyIsland(sectionIndex = 7, x0 = 34, x1 = 65, topRow = SKY_ISLAND_ROW)

        // Lentera penyambut di gerbang masuk Surga.
        torches.add(
            TorchAnchor(
                x = (heavenStartTileX + 1) * TILE_SIZE + 16f,
                y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                isBrazier = true,
                zone = WorldZone.HEAVEN
            )
        )
        // Sepasang obor hangat di tepi kiri danau, tepi kanan dermaga, padang sanctuary, & pusat Bumi.
        torches.add(
            TorchAnchor(
                x = (lakeStartTileX - 2) * TILE_SIZE + 16f,
                y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                isBrazier = false,
                zone = WorldZone.EARTH
            )
        )
        torches.add(
            TorchAnchor(
                x = (lakeEndTileX + 2) * TILE_SIZE + 16f,
                y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                isBrazier = false,
                zone = WorldZone.EARTH
            )
        )
        torches.add(
            TorchAnchor(
                x = (centerTileX - 15) * TILE_SIZE + 16f,
                y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                isBrazier = false,
                zone = WorldZone.EARTH
            )
        )
        torches.add(
            TorchAnchor(
                x = (centerTileX - 8) * TILE_SIZE + 16f,
                y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                isBrazier = false,
                zone = WorldZone.EARTH
            )
        )
        torches.add(
            TorchAnchor(
                x = (centerTileX - 2) * TILE_SIZE + 16f,
                y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                isBrazier = false,
                zone = WorldZone.EARTH
            )
        )
        torches.add(
            TorchAnchor(
                x = (centerTileX + 3) * TILE_SIZE + 16f,
                y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                isBrazier = false,
                zone = WorldZone.EARTH
            )
        )

        val booths = ArrayList<BoothSlot>(boothCount)
        var heavenSideIdx = 0

        for (index in 0 until boothCount) {
            val zone: WorldZone
            val floorRow: Int
            val bayLeft: Int
            if (index < EARTH_BASE_BOOTH_COUNT) {
                zone = WorldZone.EARTH
                floorRow = if (index == 0) LOWER_BOOTH_ROW else UPPER_BOOTH_ROW
                bayLeft = if (index == 0) centerTileX + 4 else centerTileX + 12
            } else {
                val sideIdx = heavenSideIdx++
                zone = WorldZone.HEAVEN
                floorRow = if (sideIdx % 2 == 0) LOWER_BOOTH_ROW else UPPER_BOOTH_ROW
                bayLeft = (heavenStartTileX + SIDE_INNER_MARGIN_TILES - 1) + sideIdx * BOOTH_BAY_PITCH_TILES
            }

            val platformStartX = bayLeft + 1
            val platformEndX = platformStartX + BOOTH_FLOOR_WIDTH_TILES - 1

            val platformTile = when (zone) {
                WorldZone.EARTH -> TileType.ONE_WAY_PLATFORM
                WorldZone.HELL -> TileType.ONE_WAY_HELL
                WorldZone.HEAVEN -> TileType.ONE_WAY_CLOUD
            }
            val leftTrimTile = when (zone) {
                WorldZone.HEAVEN -> TileType.BOOTH_TRIM_HEAVEN
                WorldZone.EARTH -> TileType.FLOWER
                WorldZone.HELL -> TileType.BOOTH_TRIM
            }
            val rightTrimTile = when (zone) {
                WorldZone.HEAVEN -> TileType.BOOTH_TRIM_HEAVEN
                WorldZone.EARTH -> TileType.BUSH
                WorldZone.HELL -> TileType.BOOTH_TRIM
            }
            val signTile = if (zone == WorldZone.HEAVEN) TileType.SIGN_HEAVEN else TileType.SIGN

            builder.fillRect(platformStartX, floorRow, platformEndX, floorRow, platformTile)
            builder.setTile(platformStartX, floorRow - 1, leftTrimTile)
            builder.setTile(platformEndX, floorRow - 1, rightTrimTile)

            if (zone == WorldZone.HELL) {
                // Tambahan latar reruntuhan kastil pendek di belakang bilik Neraka (tetap open-air).
                builder.fillBgRect(platformStartX + 1, floorRow - 3, platformEndX - 1, floorRow - 1, TileType.BG_WALL)
            }

            val doorTileX = bayLeft + 2
            val signTileX = bayLeft + 3
            val botTileX = bayLeft + 5
            builder.setTile(signTileX, floorRow - 1, signTile)

            val floorSurfaceY = floorRow * TILE_SIZE.toFloat()
            val doorX = doorTileX * TILE_SIZE + 16f
            val signX = signTileX * TILE_SIZE + 16f
            val botX = botTileX * TILE_SIZE + 16f

            torches.add(
                TorchAnchor(
                    x = (platformEndX - 1) * TILE_SIZE + 16f,
                    y = (floorRow - 2) * TILE_SIZE + 16f,
                    isBrazier = false,
                    zone = zone
                )
            )

            booths.add(
                BoothSlot(
                    slotIndex = index,
                    id = boothIdForIndex(index),
                    x = botX,
                    y = floorSurfaceY,
                    doorX = doorX,
                    doorY = floorSurfaceY,
                    signX = signX,
                    signY = floorSurfaceY,
                    preferredSkin = preferredSkinForIndex(index),
                    title = boothTitleForIndex(index),
                    zone = zone
                )
            )
        }

        val tileMap = builder.build()

        // Obor & anglo Stringstar ditempatkan sesudah TileMap terbentuk agar menempel persis di
        // permukaan hellGroundSurfaceYAt(...) atau permukaan jembatan terakota (tanpa terpendam/melayang).
        val hellGroundTorches = listOf(
            5 to true,
            FLYING_OBELISK_TILE_X to true,
            34 to true,
            42 to true,
            55 to true,
            69 to true,
            92 to false,
            104 to false,
            117 to false,
            133 to false,
            (lavaStartTileX - 1) to true
        )
        for ((tx, isBrazier) in hellGroundTorches) {
            val torchX = tx * TILE_SIZE + 16f
            val surfaceY = hellGroundSurfaceYAt(tileMap, torchX)
            torches.add(
                TorchAnchor(
                    x = torchX,
                    y = surfaceY - 20f,
                    isBrazier = isBrazier,
                    zone = WorldZone.HELL
                )
            )
        }
        val bridgeSurfaceY = LOWER_BOOTH_ROW * TILE_SIZE.toFloat()
        for (tx in listOf(TWILIGHT_REED_START_TX, TWILIGHT_REED_END_TX)) {
            torches.add(
                TorchAnchor(
                    x = tx * TILE_SIZE + 16f,
                    y = bridgeSurfaceY - 20f,
                    isBrazier = true,
                    zone = WorldZone.HELL
                )
            )
        }

        val spawnX = centerTileX * TILE_SIZE + 16f
        val spawnY = GROUND_SURFACE_ROW * TILE_SIZE.toFloat()
        val yggdrasilX = (centerTileX - 4) * TILE_SIZE + 16f
        val nestX = (centerTileX - 11) * TILE_SIZE + 16f
        val diningX = (centerTileX - 18) * TILE_SIZE + 16f
        val butlerX = spawnX - 48f
        val erebusX = (centerTileX + 2) * TILE_SIZE + 16f

        val lakeDockX = (lakeStartTileX + LAKE_WIDTH_TILES) * TILE_SIZE.toFloat() + 12f
        val baitShopX = (centerTileX - 23) * TILE_SIZE + 16f
        val fishingRackX = nestX - 88f

        return RealmWorld(
            tileMap = tileMap,
            zoneBounds = zoneBounds,
            booths = booths,
            torches = torches,
            spawnX = spawnX,
            spawnY = spawnY,
            whiteDoorX = spawnX,
            whiteDoorY = spawnY,
            lavaStartTileX = lavaStartTileX,
            lavaWidthTiles = LAVA_PIT_WIDTH_TILES,
            butlerX = butlerX,
            butlerY = spawnY,
            erebusX = erebusX,
            erebusY = spawnY,
            yggdrasilX = yggdrasilX,
            yggdrasilY = spawnY,
            nestX = nestX,
            nestY = spawnY,
            diningX = diningX,
            diningY = spawnY,
            hearthBotX = nestX + 86f,
            hearthBotY = spawnY,
            nestShelter = NestShelterBounds(centerX = nestX, floorY = spawnY),
            lakeStartTileX = lakeStartTileX,
            lakeWidthTiles = LAKE_WIDTH_TILES,
            lakeDockX = lakeDockX,
            lakeDockY = spawnY,
            baitShopX = baitShopX,
            baitShopY = spawnY,
            fishingRackX = fishingRackX,
            fishingRackY = spawnY,
            hellLastBossRightX = HELL_LAST_BOSS_WIDTH_TILES * TILE_SIZE.toFloat(),
            hellBossSanctumRightX = (HELL_LAST_BOSS_WIDTH_TILES + HELL_BOSS_SANCTUM_WIDTH_TILES) *
                TILE_SIZE.toFloat(),
            hellThresholdRightX = (HELL_LAST_BOSS_WIDTH_TILES +
                HELL_BOSS_SANCTUM_WIDTH_TILES +
                HELL_THRESHOLD_WIDTH_TILES) * TILE_SIZE.toFloat(),
            hellArcaneHallsRightX = (HELL_LAST_BOSS_WIDTH_TILES +
                HELL_BOSS_SANCTUM_WIDTH_TILES +
                HELL_THRESHOLD_WIDTH_TILES +
                HELL_ARCANE_HALLS_WIDTH_TILES) * TILE_SIZE.toFloat(),
            hellBattlePlatforms = hellBattlePlatforms
        )
    }

    /**
     * Memetakan agen dengan [skin] tertentu ke [BoothSlot] yang belum terpakai tanpa tumpang tindih,
     * dengan menghormati [preferredSlotIndex] bila tersedia.
     */
    fun assignBoothSlot(
        indexInList: Int,
        skin: CharacterSkin,
        usedSlotIndices: MutableSet<Int>,
        booths: List<BoothSlot>,
        preferredSlotIndex: Int? = null
    ): BoothSlot {
        if (preferredSlotIndex != null && !usedSlotIndices.contains(preferredSlotIndex)) {
            val exact = booths.firstOrNull { it.slotIndex == preferredSlotIndex }
            if (exact != null) {
                usedSlotIndices.add(exact.slotIndex)
                return exact
            }
        }
        val preferred = booths.firstOrNull { slot ->
            slot.preferredSkin == skin && !usedSlotIndices.contains(slot.slotIndex)
        }
        if (preferred != null) {
            usedSlotIndices.add(preferred.slotIndex)
            return preferred
        }
        val firstFree = booths.firstOrNull { !usedSlotIndices.contains(it.slotIndex) }
        if (firstFree != null) {
            usedSlotIndices.add(firstFree.slotIndex)
            return firstFree
        }
        val expanded = build(maxOf(booths.size + 1, indexInList + 1)).booths
        val fallback = expanded[indexInList.coerceIn(0, expanded.lastIndex)]
        usedSlotIndices.add(fallback.slotIndex)
        return fallback
    }

    private fun boothIdForIndex(index: Int): String = when (index) {
        0 -> "booth_sloth"
        1 -> "booth_greed"
        2 -> "booth_system"
        3 -> "booth_forge"
        4 -> "booth_vault"
        else -> "booth_agent_${index + 1}"
    }

    private fun preferredSkinForIndex(index: Int): CharacterSkin = when (index % 8) {
        0 -> CharacterSkin.ENGINEER
        1 -> CharacterSkin.CYBORG
        2 -> CharacterSkin.COMMANDER
        3 -> CharacterSkin.GLUTTONY
        4 -> CharacterSkin.WRATH
        5 -> CharacterSkin.ENVY
        6 -> CharacterSkin.LUST
        else -> CharacterSkin.PRIDE
    }

    private fun boothTitleForIndex(index: Int): String = when (index) {
        0 -> "SLOTH BOOTH"
        1 -> "GREED BOOTH"
        2 -> "SYSTEM BOOTH"
        3 -> "FORGE BOOTH"
        4 -> "VALHALLA BOOTH"
        5 -> "HEAVEN BOOTH"
        else -> "BOOTH #${index + 1}"
    }
}
