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
 * Satu platform obsidian khusus arena tempur di dalam Hell Battleground (Section 2 & Boss Sanctum).
 */
@Immutable
data class HellArenaPlatform(
    val sectionIndex: Int,
    val leftX: Float,
    val rightX: Float,
    val surfaceY: Float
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
    val hellBossSanctumRightX: Float = RealmLayout.HELL_BOSS_SANCTUM_WIDTH_TILES * RealmLayout.TILE_SIZE.toFloat(),
    val hellThresholdRightX: Float = (RealmLayout.HELL_BOSS_SANCTUM_WIDTH_TILES + RealmLayout.HELL_THRESHOLD_WIDTH_TILES) *
        RealmLayout.TILE_SIZE.toFloat(),
    val hellArcaneHallsRightX: Float = (RealmLayout.HELL_BOSS_SANCTUM_WIDTH_TILES +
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

    // Perluasan Hell Battleground ke kiri: Ruang Boss Khusus (29 tile) + Gerbang Threshold (9 tile) + Arcane Halls (26 tile) = 64 tile!
    const val HELL_BOSS_SANCTUM_WIDTH_TILES = 29
    const val HELL_THRESHOLD_WIDTH_TILES = 9
    const val HELL_ARCANE_HALLS_WIDTH_TILES = 26
    const val HELL_OUTSKIRTS_WIDTH_TILES = 22
    const val HELL_BATTLEGROUND_EXTENSION_TILES =
        HELL_BOSS_SANCTUM_WIDTH_TILES + HELL_THRESHOLD_WIDTH_TILES + HELL_ARCANE_HALLS_WIDTH_TILES
    const val HELL_TOTAL_WIDTH_TILES =
        HELL_BATTLEGROUND_EXTENSION_TILES + HELL_OUTSKIRTS_WIDTH_TILES

    private const val BASE_SIDE_BOOTHS = 10
    private const val BASE_CENTER_TILE_X =
        HELL_TOTAL_WIDTH_TILES + EARTH_LEFT_RADIUS_TILES

    /** Koordinat X spawn bawaan (pusat White Door di peta 14-bilik seimbang). */
    const val DEFAULT_SPAWN_X = BASE_CENTER_TILE_X * TILE_SIZE + 16f

    /** Koordinat Y permukaan tanah spawn bawaan (`row 20`). */
    const val DEFAULT_SPAWN_Y = GROUND_SURFACE_ROW * TILE_SIZE.toFloat()

    const val PROXIMITY_RADIUS_PX = 56f
    const val DOOR_HALF_WIDTH_PX = 24f
    const val DOOR_HALF_HEIGHT_PX = 36f
    const val INTERACT_DURATION_MS = 520L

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

        val torches = ArrayList<TorchAnchor>(boothCount + 16)
        val hellBattlePlatforms = ArrayList<HellArenaPlatform>(8)

        // ── SECTION 4 (Kiri Jauh): RUANG BOSS KHUSUS "DEMON LORD'S SANCTUM" (tx 1..28) ──
        // 3 platform tempur simetris untuk menghindar Meteor Rain, Fire Tornado, & platform leap Boss!
        val sanctumLeft = Triple(3, 8, LOWER_BOOTH_ROW)
        val sanctumMid = Triple(12, 18, UPPER_BOOTH_ROW)
        val sanctumRight = Triple(21, 26, LOWER_BOOTH_ROW)
        for ((sx0, sx1, sRow) in listOf(sanctumLeft, sanctumMid, sanctumRight)) {
            builder.fillRect(sx0, sRow, sx1, sRow, TileType.ONE_WAY_HELL)
            builder.setTile(sx0, sRow - 1, TileType.BOOTH_TRIM)
            builder.setTile(sx1, sRow - 1, TileType.BOOTH_TRIM)
            builder.fillBgRect(sx0 + 1, sRow - 3, sx1 - 1, sRow - 1, TileType.BG_WALL)
            hellBattlePlatforms.add(
                HellArenaPlatform(
                    sectionIndex = 4,
                    leftX = sx0 * TILE_SIZE.toFloat(),
                    rightX = (sx1 + 1) * TILE_SIZE.toFloat(),
                    surfaceY = sRow * TILE_SIZE.toFloat()
                )
            )
        }
        for (tx in listOf(4, 15, 25)) {
            torches.add(
                TorchAnchor(
                    x = tx * TILE_SIZE + 16f,
                    y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                    isBrazier = true,
                    zone = WorldZone.HELL
                )
            )
        }

        // ── SECTION 3: CRIMSON THRESHOLD (Gerbang Pemisah Ruang Boss, tx 29..37, bebas mob!) ──
        builder.fillBgRect(30, GROUND_SURFACE_ROW - 6, 31, GROUND_SURFACE_ROW - 1, TileType.BG_WALL)
        builder.fillBgRect(35, GROUND_SURFACE_ROW - 6, 36, GROUND_SURFACE_ROW - 1, TileType.BG_WALL)
        builder.fillBgRect(30, GROUND_SURFACE_ROW - 6, 36, GROUND_SURFACE_ROW - 5, TileType.BG_WALL)
        torches.add(
            TorchAnchor(
                x = 32 * TILE_SIZE + 16f,
                y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                isBrazier = true,
                zone = WorldZone.HELL
            )
        )
        torches.add(
            TorchAnchor(
                x = 34 * TILE_SIZE + 16f,
                y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                isBrazier = true,
                zone = WorldZone.HELL
            )
        )

        // ── SECTION 2: ARCANE OBSIDIAN HALLS (Zona Wizard & Platform Multi-Tier, tx 38..63) ──
        val hallLeft = Triple(39, 44, LOWER_BOOTH_ROW)
        val hallMid = Triple(47, 53, UPPER_BOOTH_ROW)
        val hallRight = Triple(56, 62, LOWER_BOOTH_ROW)
        for ((hx0, hx1, hRow) in listOf(hallLeft, hallMid, hallRight)) {
            builder.fillRect(hx0, hRow, hx1, hRow, TileType.ONE_WAY_HELL)
            builder.setTile(hx0, hRow - 1, TileType.BOOTH_TRIM)
            builder.setTile(hx1, hRow - 1, TileType.BOOTH_TRIM)
            builder.fillBgRect(hx0 + 1, hRow - 3, hx1 - 1, hRow - 1, TileType.BG_WALL)
            hellBattlePlatforms.add(
                HellArenaPlatform(
                    sectionIndex = 2,
                    leftX = hx0 * TILE_SIZE.toFloat(),
                    rightX = (hx1 + 1) * TILE_SIZE.toFloat(),
                    surfaceY = hRow * TILE_SIZE.toFloat()
                )
            )
        }
        for (tx in listOf(42, 50, 59)) {
            torches.add(
                TorchAnchor(
                    x = tx * TILE_SIZE + 16f,
                    y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                    isBrazier = false,
                    zone = WorldZone.HELL
                )
            )
        }

        // ── SECTION 1: STARLIT MEADOW OUTSKIRTS (2 platform pemandangan Stringstar, tx 64..85, tanpa BG_WALL) ──
        val sec1Left = Triple(66, 71, LOWER_BOOTH_ROW)
        val sec1Right = Triple(74, 79, UPPER_BOOTH_ROW)
        for ((px0, px1, pRow) in listOf(sec1Left, sec1Right)) {
            builder.fillRect(px0, pRow, px1, pRow, TileType.ONE_WAY_HELL)
            builder.setTile(px0, pRow - 1, TileType.BOOTH_TRIM)
            builder.setTile(px1, pRow - 1, TileType.BOOTH_TRIM)
            hellBattlePlatforms.add(
                HellArenaPlatform(
                    sectionIndex = 1,
                    leftX = px0 * TILE_SIZE.toFloat(),
                    rightX = (px1 + 1) * TILE_SIZE.toFloat(),
                    surfaceY = pRow * TILE_SIZE.toFloat()
                )
            )
        }

        // Obor di tepi kolam lava Neraka & lentera penyambut di gerbang masuk Surga.
        torches.add(
            TorchAnchor(
                x = (lavaStartTileX - 1) * TILE_SIZE + 16f,
                y = (GROUND_SURFACE_ROW - 1) * TILE_SIZE + 12f,
                isBrazier = true,
                zone = WorldZone.HELL
            )
        )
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
            tileMap = builder.build(),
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
            hellBossSanctumRightX = HELL_BOSS_SANCTUM_WIDTH_TILES * TILE_SIZE.toFloat(),
            hellThresholdRightX = (HELL_BOSS_SANCTUM_WIDTH_TILES + HELL_THRESHOLD_WIDTH_TILES) * TILE_SIZE.toFloat(),
            hellArcaneHallsRightX = (HELL_BOSS_SANCTUM_WIDTH_TILES +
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
