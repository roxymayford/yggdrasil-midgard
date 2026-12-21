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
 * @property thicknessTiles ketebalan vertikal struktur dalam satuan ubin (`3` untuk pulau langit padat,
 *   `1` untuk jembatan/balkon terakota satu arah).
 * @property isFloatingIsland `true` apabila merupakan pulau langit padat 3-ubin berlumut, `false` untuk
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
    val hellBattlePlatforms: List<HellArenaPlatform> = emptyList(),
    val fallenThroneLeftX: Float = RealmLayout.FALLEN_THRONE_START_TX * RealmLayout.TILE_SIZE.toFloat(),
    val fallenThroneRightX: Float = (RealmLayout.FALLEN_THRONE_END_TX + 1) * RealmLayout.TILE_SIZE.toFloat(),
    val fallenThroneFloorY: Float = RealmLayout.FALLEN_THRONE_FLOOR_ROW * RealmLayout.TILE_SIZE.toFloat(),
    val fallenThronePortalEntryX: Float = RealmLayout.FALLEN_THRONE_PORTAL_ENTRY_TX * RealmLayout.TILE_SIZE + 16f,
    val fallenThronePortalEntryY: Float = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat(),
    val fallenThronePortalExitX: Float = RealmLayout.FALLEN_THRONE_PORTAL_EXIT_TX * RealmLayout.TILE_SIZE + 16f,
    val fallenThronePortalExitY: Float = RealmLayout.FALLEN_THRONE_FLOOR_ROW * RealmLayout.TILE_SIZE.toFloat()
) {
    /** Batas kiri zona Starlit Meadow (`Section 1`, berbatasan langsung dengan `Section 2`). */
    val hellOutskirtsLeftX: Float
        get() = hellArcaneHallsRightX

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
    const val BASE_HEIGHT_TILES = 32
    const val BASE_BOOTH_CAPACITY = 12

    const val GROUND_SURFACE_ROW = 28
    const val SUBSURFACE_ROW = 29
    const val BEDROCK_START_ROW = 30
    const val LOWER_BOOTH_ROW = 26
    const val UPPER_BOOTH_ROW = 24
    const val BOOTH_BAY_PITCH_TILES = 8
    const val BOOTH_FLOOR_WIDTH_TILES = 7
    const val SIDE_OUTER_MARGIN_TILES = 2
    const val SIDE_INNER_MARGIN_TILES = 5
    const val LAVA_PIT_WIDTH_TILES = 2

    // Perluasan Stringstar Fields (240 tile total, 5 section tanah + 2 section pulau langit):
    // Reaper's Citadel (52) + Demon Lord's Sanctum (52) + Twilight Bridge (22)
    // + Floating Canopy (62) + Starlit Meadow (52) = 240 tile.
    const val HELL_LAST_BOSS_WIDTH_TILES = 52
    const val HELL_BOSS_SANCTUM_WIDTH_TILES = 52
    const val HELL_THRESHOLD_WIDTH_TILES = 22
    const val HELL_ARCANE_HALLS_WIDTH_TILES = 62
    const val HELL_OUTSKIRTS_WIDTH_TILES = 52
    const val HELL_BATTLEGROUND_EXTENSION_TILES =
        HELL_LAST_BOSS_WIDTH_TILES + HELL_BOSS_SANCTUM_WIDTH_TILES +
            HELL_THRESHOLD_WIDTH_TILES + HELL_ARCANE_HALLS_WIDTH_TILES
    const val HELL_TOTAL_WIDTH_TILES =
        HELL_LAST_BOSS_WIDTH_TILES + HELL_BOSS_SANCTUM_WIDTH_TILES +
            HELL_THRESHOLD_WIDTH_TILES + HELL_ARCANE_HALLS_WIDTH_TILES + HELL_OUTSKIRTS_WIDTH_TILES

    // Landmark bersama zona Stringstar Fields untuk sinkronisasi geometri & renderer.
    const val FLYING_OBELISK_TILE_X = 26
    const val TWILIGHT_REED_START_TX = 107
    const val TWILIGHT_REED_END_TX = 122
    const val TWILIGHT_BRIDGE_START_TX = 106
    const val TWILIGHT_BRIDGE_END_TX = 123

    // Menara tebing panjat khusus Knight & dataran tempur Pulau Langit tinggi (row 11).
    const val SKY_CLIMB_WALL_LEFT_TX = 194
    const val SKY_CLIMB_WALL_RIGHT_TX = 195
    const val SKY_CLIMB_WALL_TOP_ROW = 11
    const val SKY_CLIMB_WALL_BOTTOM_ROW = 22
    const val SKY_ISLAND_ROW = 11
    const val SKY_FROST_DIVIDER_TX = 104

    // Ruang Tahta 1v1 Fallen King (Boss Phase 4, sectionIndex = 8) di langit barat (row 11).
    const val FALLEN_THRONE_START_TX = 2
    const val FALLEN_THRONE_END_TX = 36
    const val FALLEN_THRONE_FLOOR_ROW = 11
    const val FALLEN_THRONE_LEDGE_ROW = 8
    const val FALLEN_THRONE_PORTAL_ENTRY_TX = 5
    const val FALLEN_THRONE_PORTAL_EXIT_TX = 33

    private const val BASE_SIDE_BOOTHS = 10
    private const val BASE_CENTER_TILE_X =
        HELL_TOTAL_WIDTH_TILES + EARTH_LEFT_RADIUS_TILES

    /** Koordinat X spawn bawaan (pusat White Door di peta dasar). */
    const val DEFAULT_SPAWN_X = BASE_CENTER_TILE_X * TILE_SIZE + 16f

    /** Koordinat Y permukaan tanah spawn bawaan (`row 28`). */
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

        // Dasar bedrock penuh di baris 30..31 seluruh dunia.
        builder.fillRect(0, BEDROCK_START_ROW, widthTiles - 1, heightTiles - 1, TileType.BEDROCK)

        // 1. ZONA NERAKA / STRINGSTAR FIELDS (kiri, 240 tile): permukaan obsidian + bata obsidian di baris 29 + kolam lava 2 ubin.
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

        // 3. ZONA SURGA (kanan, 87 tile dasar): permukaan awan + marmer/emas di baris 29.
        builder.fillRect(heavenStartTileX, GROUND_SURFACE_ROW, widthTiles - 2, GROUND_SURFACE_ROW, TileType.CLOUD_TOP)
        builder.fillRect(heavenStartTileX, SUBSURFACE_ROW, widthTiles - 1, SUBSURFACE_ROW, TileType.MARBLE_BRICK)

        val torches = ArrayList<TorchAnchor>(boothCount + 24)
        val hellBattlePlatforms = ArrayList<HellArenaPlatform>(25)

        fun fillSolidMossyTerrace(x0: Int, x1: Int, surfaceRow: Int) {
            builder.fillRect(x0, surfaceRow, x1, surfaceRow, TileType.OBSIDIAN_TOP)
            builder.fillRect(x0, surfaceRow + 1, x1, SUBSURFACE_ROW, TileType.OBSIDIAN_BRICK)
        }

        fun addFloatingSkyIsland(
            sectionIndex: Int,
            x0: Int,
            x1: Int,
            topRow: Int,
            thicknessTiles: Int = 3
        ) {
            val safeThickness = thicknessTiles.coerceAtLeast(1)
            builder.fillRect(x0, topRow, x1, topRow, TileType.OBSIDIAN_TOP)
            if (safeThickness > 1) {
                builder.fillRect(
                    x0,
                    topRow + 1,
                    x1,
                    topRow + safeThickness - 1,
                    TileType.OBSIDIAN_BRICK
                )
            }
            hellBattlePlatforms.add(
                HellArenaPlatform(
                    sectionIndex = sectionIndex,
                    leftX = x0 * TILE_SIZE.toFloat(),
                    rightX = (x1 + 1) * TILE_SIZE.toFloat(),
                    surfaceY = topRow * TILE_SIZE.toFloat(),
                    thicknessTiles = safeThickness,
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

        // ── SECTION 5 · REAPER'S CITADEL (tx 1..51) ──
        fillSolidMossyTerrace(x0 = 1, x1 = 8, surfaceRow = GROUND_SURFACE_ROW - 1)
        fillSolidMossyTerrace(x0 = 44, x1 = 51, surfaceRow = GROUND_SURFACE_ROW - 1)
        addTerracottaLedge(sectionIndex = 5, x0 = 10, x1 = 17, row = 25, trimLeft = true, trimRight = true)
        addTerracottaLedge(sectionIndex = 5, x0 = 35, x1 = 42, row = 25, trimLeft = true, trimRight = true)
        addFloatingSkyIsland(sectionIndex = 5, x0 = 22, x1 = 30, topRow = 21, thicknessTiles = 3)

        // ── SECTION 4 · DEMON LORD'S SANCTUM (tx 52..103) ──
        fillSolidMossyTerrace(x0 = 53, x1 = 60, surfaceRow = GROUND_SURFACE_ROW - 1)
        fillSolidMossyTerrace(x0 = 95, x1 = 102, surfaceRow = GROUND_SURFACE_ROW - 1)
        addTerracottaLedge(sectionIndex = 4, x0 = 62, x1 = 69, row = 25, trimLeft = true, trimRight = true)
        addTerracottaLedge(sectionIndex = 4, x0 = 86, x1 = 93, row = 25, trimLeft = true, trimRight = true)
        addFloatingSkyIsland(sectionIndex = 4, x0 = 73, x1 = 82, topRow = 21, thicknessTiles = 3)

        // ── SECTION 3 · TWILIGHT BRIDGE (tx 104..125, bebas mob & tanpa pilar BG_WALL!) ──
        fillSolidMossyTerrace(x0 = 104, x1 = 105, surfaceRow = GROUND_SURFACE_ROW - 1)
        fillSolidMossyTerrace(x0 = 124, x1 = 125, surfaceRow = GROUND_SURFACE_ROW - 1)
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

        // ── SECTION 2 · FLOATING CANOPY (tx 126..187, pulau tebal 3 ubin + lapang untuk pohon raksasa!) ──
        fillSolidMossyTerrace(x0 = 149, x1 = 158, surfaceRow = GROUND_SURFACE_ROW - 1)
        // 1. West Canopy Island + cantilever wings
        addFloatingSkyIsland(sectionIndex = 2, x0 = 129, x1 = 136, topRow = 22, thicknessTiles = 3)
        addTerracottaLedge(sectionIndex = 2, x0 = 126, x1 = 128, row = 24)
        addTerracottaLedge(sectionIndex = 2, x0 = 137, x1 = 140, row = 24, trimRight = true)
        // 2. High Starlight Spire Island + terracotta wing (terapit clearing terbuka 141..150 & 164..173)
        addFloatingSkyIsland(sectionIndex = 2, x0 = 151, x1 = 158, topRow = 19, thicknessTiles = 3)
        addTerracottaLedge(sectionIndex = 2, x0 = 159, x1 = 163, row = 21, trimRight = true)
        // 3. East Canopy Island + cantilever wing
        addFloatingSkyIsland(sectionIndex = 2, x0 = 174, x1 = 181, topRow = 22, thicknessTiles = 3)
        addTerracottaLedge(sectionIndex = 2, x0 = 182, x1 = 185, row = 24, trimRight = true)

        // ── SECTION 1 · STARLIT MEADOW (tx 188..239, padang lapang penyambut dari Bumi) ──
        fillSolidMossyTerrace(x0 = 197, x1 = 210, surfaceRow = GROUND_SURFACE_ROW - 1)
        addFloatingSkyIsland(sectionIndex = 1, x0 = 197, x1 = 205, topRow = 21, thicknessTiles = 3)
        addTerracottaLedge(sectionIndex = 1, x0 = 206, x1 = 211, row = 23, trimRight = true)
        addTerracottaLedge(sectionIndex = 1, x0 = 212, x1 = 217, row = 25, trimRight = true)

        // ── MENARA TEBING PANJAT KHUSUS KNIGHT (tx 194..195, row 12..22; row 23..27 tetap terbuka!) ──
        builder.fillRect(
            SKY_CLIMB_WALL_LEFT_TX,
            SKY_CLIMB_WALL_TOP_ROW + 1,
            SKY_CLIMB_WALL_RIGHT_TX,
            SKY_CLIMB_WALL_BOTTOM_ROW,
            TileType.OBSIDIAN_BRICK
        )

        // ── SECTION 6 · SKY-ISLAND LOWER & MID ARENAS (row 11, tebal 3 ubin: Deck A, Bridge A-B, Deck B) ──
        addFloatingSkyIsland(sectionIndex = 6, x0 = 152, x1 = 195, topRow = SKY_ISLAND_ROW, thicknessTiles = 3)
        addTerracottaLedge(sectionIndex = 6, x0 = 145, x1 = 151, row = SKY_ISLAND_ROW)
        addFloatingSkyIsland(sectionIndex = 6, x0 = 106, x1 = 144, topRow = SKY_ISLAND_ROW, thicknessTiles = 3)

        // ── SECTION 7 · FROST CITADEL SKY-ISLAND (row 11, tebal 3 ubin: Bridge B-C, Deck C Boss Phase 3) ──
        addTerracottaLedge(sectionIndex = 7, x0 = 98, x1 = 105, row = SKY_ISLAND_ROW)
        addFloatingSkyIsland(sectionIndex = 7, x0 = 42, x1 = 97, topRow = SKY_ISLAND_ROW, thicknessTiles = 3)

        // ── SECTION 8 · FALLEN KING 1v1 THRONE CHAMBER (tx 2..36, row 11, Boss Phase 4) ──
        addFloatingSkyIsland(
            sectionIndex = 8,
            x0 = FALLEN_THRONE_START_TX,
            x1 = FALLEN_THRONE_END_TX,
            topRow = FALLEN_THRONE_FLOOR_ROW,
            thicknessTiles = 3
        )
        // Jembatan batu penghubung dari Frost Citadel (Phase 3) menuju Ruang Tahta (Phase 4).
        addTerracottaLedge(
            sectionIndex = 8,
            x0 = 38,
            x1 = 40,
            row = FALLEN_THRONE_FLOOR_ROW,
            trimLeft = true,
            trimRight = true
        )
        // Dua balkon taktis simetris di dalam Ruang Tahta untuk menghindar selama duel 1v1.
        addTerracottaLedge(
            sectionIndex = 8,
            x0 = 6,
            x1 = 10,
            row = FALLEN_THRONE_LEDGE_ROW,
            trimLeft = true,
            trimRight = true
        )
        addTerracottaLedge(
            sectionIndex = 8,
            x0 = 28,
            x1 = 32,
            row = FALLEN_THRONE_LEDGE_ROW,
            trimLeft = true,
            trimRight = true
        )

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
            6 to true,
            FLYING_OBELISK_TILE_X to true,
            46 to true,
            56 to true,
            77 to true,
            98 to true,
            133 to false,
            154 to false,
            178 to false,
            202 to false,
            226 to false,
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
        val fallenThroneSurfaceY = FALLEN_THRONE_FLOOR_ROW * TILE_SIZE.toFloat()
        for (tx in listOf(6, 14, 24, 32)) {
            torches.add(
                TorchAnchor(
                    x = tx * TILE_SIZE + 16f,
                    y = fallenThroneSurfaceY - 20f,
                    isBrazier = true,
                    zone = WorldZone.HELL
                )
            )
        }
        val fallenThronePortalEntryX = FALLEN_THRONE_PORTAL_ENTRY_TX * TILE_SIZE + 16f
        val fallenThronePortalEntryY = hellGroundSurfaceYAt(tileMap, fallenThronePortalEntryX)
        val fallenThronePortalExitX = FALLEN_THRONE_PORTAL_EXIT_TX * TILE_SIZE + 16f
        val fallenThronePortalExitY = fallenThroneSurfaceY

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
            hellBattlePlatforms = hellBattlePlatforms,
            fallenThroneLeftX = FALLEN_THRONE_START_TX * TILE_SIZE.toFloat(),
            fallenThroneRightX = (FALLEN_THRONE_END_TX + 1) * TILE_SIZE.toFloat(),
            fallenThroneFloorY = fallenThroneSurfaceY,
            fallenThronePortalEntryX = fallenThronePortalEntryX,
            fallenThronePortalEntryY = fallenThronePortalEntryY,
            fallenThronePortalExitX = fallenThronePortalExitX,
            fallenThronePortalExitY = fallenThronePortalExitY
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
