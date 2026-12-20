package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.ui.world.input.InputState
import com.roxymayford.roxterm.ui.world.physics.PlatformerPhysics
import com.roxymayford.roxterm.ui.world.physics.PlatformerTuning
import com.roxymayford.roxterm.ui.world.physics.PlayerBody
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.TileType
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit test JUnit 5 untuk generator tata letak dunia 3-zona *Seven Sins Realm* [RealmLayout]:
 * memverifikasi batas Neraka/Bumi/Surga simetris, White Door di atas Bedrock, blok solid Dirt Lock
 * tepat di atas pintu (`row 18`), perluasan simetris bilik ganjil/genap, serta keterjangkauan
 * fisika nyata [PlatformerPhysics].
 */
class RealmLayoutTest {

    @Test
    fun `base build creates 246x24 three-zone open-air world with stringstar hell battleground and earth lake`() {
        val world = RealmLayout.build(agentCount = 5)
        val map = world.tileMap
        val bounds = world.zoneBounds

        assertEquals(246, map.width)
        assertEquals(24, map.height)
        assertEquals(32, map.tileSize)
        assertEquals(7872f, map.worldWidthPx)
        assertEquals(768f, map.worldHeightPx)
        assertEquals(12, world.booths.size)

        // Stringstar/Hell tetap 86 tile (tx 0..85) dengan 8 battle platform & 0 bilik agen,
        // Bumi tx 86..158 (73 tile, center 135), Surga tx 159..245 (87 tile, 10 bilik dasar).
        assertEquals(135, bounds.centerTileX)
        assertEquals(85, bounds.hellEndTileX)
        assertEquals(159, bounds.heavenStartTileX)
        val hellTiles = bounds.hellEndTileX + 1
        val earthTiles = bounds.heavenStartTileX - bounds.hellEndTileX - 1
        val heavenTiles = map.width - bounds.heavenStartTileX
        assertEquals(86, hellTiles)
        assertEquals(73, earthTiles)
        assertEquals(87, heavenTiles)
        assertEquals(8, world.hellBattlePlatforms.size)
        assertEquals(2, world.hellBattlePlatforms.count { it.sectionIndex == 1 })
        assertEquals(3, world.hellBattlePlatforms.count { it.sectionIndex == 2 })
        assertEquals(0, world.hellBattlePlatforms.count { it.sectionIndex == 3 })
        assertEquals(3, world.hellBattlePlatforms.count { it.sectionIndex == 4 })

        assertEquals(WorldZone.HELL, bounds.zoneAtTile(85))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(86))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(135))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(158))
        assertEquals(WorldZone.HEAVEN, bounds.zoneAtTile(159))

        // Posisi spawn & White Door di pusat Bumi di atas Bedrock, dengan blok Dirt Lock solid di row 18.
        val centerTx = bounds.centerTileX
        val floorRow = (world.spawnY / map.tileSize).toInt()
        assertEquals(centerTx * 32f + 16f, world.spawnX)
        assertEquals(20f * 32f, world.spawnY)
        assertEquals(world.spawnX, world.whiteDoorX)
        assertEquals(world.spawnY, world.whiteDoorY)
        assertEquals(TileType.BEDROCK, map.tileAt(centerTx, floorRow))
        assertEquals(TileType.AIR, map.tileAt(centerTx, floorRow - 1))
        assertFalse(map.isSolid(centerTx, floorRow - 1))
        assertEquals(TileType.WORLD_LOCK, map.tileAt(centerTx, floorRow - 2))
        assertTrue(map.isSolid(centerTx, floorRow - 2))

        // Cekungan Danau Bumi 9 ubin di sisi kiri Tempat Makan: row 20 WATER, row 21 WATER_DEEP, row 22..23 BEDROCK.
        val lakeStart = world.lakeStartTileX
        val lakeEnd = lakeStart + world.lakeWidthTiles - 1
        assertEquals(RealmLayout.LAKE_WIDTH_TILES, world.lakeWidthTiles)
        assertEquals(centerTx - RealmLayout.LAKE_OFFSET_FROM_CENTER_TILES, lakeStart)
        for (tx in lakeStart..lakeEnd) {
            assertEquals(TileType.WATER, map.tileAt(tx, 20))
            assertEquals(TileType.WATER_DEEP, map.tileAt(tx, 21))
            assertTrue(map.isLiquid(tx, 20))
            assertTrue(map.isLiquid(tx, 21))
            assertFalse(map.isSolid(tx, 20, isWaterFrozen = false))
            assertTrue(map.isSolid(tx, 20, isWaterFrozen = true))
        }
        // Tepi kiri & kanan Danau tetap rumput solid di dalam zona Bumi.
        assertEquals(TileType.GRASS_TOP, map.tileAt(lakeStart - 1, 20))
        assertEquals(TileType.GRASS_TOP, map.tileAt(lakeEnd + 1, 20))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(lakeStart - 1))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(lakeEnd + 1))

        // Tanah Bumi sisi non-danau memiliki grass_top di row 20 dan dirt di row 21, dikelilingi bedrock row 22..23.
        for (tx in (bounds.hellEndTileX + 1) until bounds.heavenStartTileX) {
            if (tx in lakeStart..lakeEnd) continue
            assertEquals(TileType.DIRT, map.tileAt(tx, 21))
            if (tx != centerTx) {
                assertEquals(TileType.GRASS_TOP, map.tileAt(tx, 20))
            }
        }
        for (tx in 0 until map.width) {
            assertEquals(TileType.BEDROCK, map.tileAt(tx, 22))
            assertEquals(TileType.BEDROCK, map.tileAt(tx, 23))
        }

        // Open-air tanpa atap, dengan pembatas kiri obsidian dan pembatas kanan marmer.
        assertEquals(TileType.AIR, map.tileAt(centerTx, 0))
        assertEquals(TileType.OBSIDIAN_BRICK, map.tileAt(0, 0))
        assertEquals(TileType.MARBLE_BRICK, map.tileAt(map.width - 1, 0))

        // Kolam lava 2 tile di zona Neraka dan awan+marmer di zona Surga.
        assertEquals(TileType.LAVA, map.tileAt(world.lavaStartTileX, 20))
        assertEquals(TileType.LAVA, map.tileAt(world.lavaStartTileX + 1, 20))
        assertEquals(TileType.OBSIDIAN_TOP, map.tileAt(world.lavaStartTileX - 1, 20))
        assertEquals(TileType.OBSIDIAN_TOP, map.tileAt(world.lavaStartTileX + 2, 20))
        assertEquals(TileType.CLOUD_TOP, map.tileAt(bounds.heavenStartTileX, 20))
        assertEquals(TileType.MARBLE_BRICK, map.tileAt(bounds.heavenStartTileX, 21))

        // 2 bilik utama di sisi kanan Bumi + 0 bilik di Hell/Stringstar + 10 bilik di Surga (total 12 bilik dasar).
        assertEquals(WorldZone.EARTH, world.booths[0].zone)
        assertEquals(WorldZone.EARTH, world.booths[1].zone)
        assertEquals(WorldZone.HEAVEN, world.booths[2].zone)
        assertEquals(WorldZone.HEAVEN, world.booths[3].zone)
        assertEquals(2, world.booths.count { it.zone == WorldZone.EARTH })
        assertEquals(0, world.booths.count { it.zone == WorldZone.HELL })
        assertTrue(world.booths.count { it.zone == WorldZone.HEAVEN } >= 10)
        assertEquals(10, world.booths.count { it.zone == WorldZone.HEAVEN })
        assertTrue(world.torches.any { it.zone == WorldZone.EARTH })
        assertTrue(world.torches.any { it.zone == WorldZone.HELL })
        assertTrue(world.torches.any { it.zone == WorldZone.HEAVEN })
    }

    @Test
    fun `world expands strictly in heaven beyond twelve agents without overlapping booths`() {
        val world14 = RealmLayout.build(agentCount = 14)
        assertEquals(262, world14.tileMap.width)
        assertEquals(85, world14.zoneBounds.hellEndTileX)
        assertEquals(14, world14.booths.size)
        assertEquals(2, world14.booths.count { it.zone == WorldZone.EARTH })
        assertEquals(0, world14.booths.count { it.zone == WorldZone.HELL })
        assertEquals(12, world14.booths.count { it.zone == WorldZone.HEAVEN })

        val world16 = RealmLayout.build(agentCount = 16)
        assertEquals(278, world16.tileMap.width)
        assertEquals(85, world16.zoneBounds.hellEndTileX)
        assertEquals(16, world16.booths.size)
        assertEquals(2, world16.booths.count { it.zone == WorldZone.EARTH })
        assertEquals(0, world16.booths.count { it.zone == WorldZone.HELL })
        assertEquals(14, world16.booths.count { it.zone == WorldZone.HEAVEN })

        // Zona Stringstar/Hell tetap 86 tile, sementara Surga meluas menampung bilik tambahan & White Door tetap di offset Bumi.
        val hellWidth16 = world16.zoneBounds.hellEndTileX + 1
        val heavenWidth16 = world16.tileMap.width - world16.zoneBounds.heavenStartTileX
        assertEquals(86, hellWidth16)
        assertEquals(119, heavenWidth16)
        assertEquals(hellWidth16 + RealmLayout.EARTH_LEFT_RADIUS_TILES, world16.zoneBounds.centerTileX)

        val byZone = world16.booths.groupBy { it.zone }
        for ((zone, zoneBooths) in byZone) {
            val sorted = zoneBooths.sortedBy { it.x }
            for (i in sorted.indices) {
                val b = sorted[i]
                assertTrue(b.doorX > 32f && b.x < world16.tileMap.worldWidthPx - 32f)
                assertTrue(b.doorX < b.signX && b.signX < b.x, "Urutan properti bilik $zone tidak valid")
                if (i > 0) {
                    val prev = sorted[i - 1]
                    assertTrue(b.doorX - prev.x >= 5f * 32f, "Bilik $zone terlalu berdekatan")
                }
            }
        }
    }

    @Test
    fun `every booth and hell battle platform has flat one-way floor and reachable step heights`() {
        val world = RealmLayout.build(agentCount = 16)
        val map = world.tileMap

        assertEquals(0, world.booths.count { it.zone == WorldZone.HELL })
        for (zone in listOf(WorldZone.EARTH, WorldZone.HEAVEN)) {
            val expectedTile = when (zone) {
                WorldZone.EARTH -> TileType.ONE_WAY_PLATFORM
                WorldZone.HELL -> TileType.ONE_WAY_HELL
                WorldZone.HEAVEN -> TileType.ONE_WAY_CLOUD
            }
            val zoneBooths = world.booths.filter { it.zone == zone }.sortedBy { it.slotIndex }
            for (i in zoneBooths.indices) {
                val booth = zoneBooths[i]
                val platformRow = (booth.y / map.tileSize).toInt()
                val centerTx = (booth.signX / map.tileSize).toInt()
                var contiguous = 0
                for (tx in (centerTx - 3)..(centerTx + 5)) {
                    if (map.tileAt(tx, platformRow) == expectedTile) {
                        contiguous++
                    }
                }
                assertTrue(contiguous >= 5, "Lantai bilik $zone slot ${booth.slotIndex} < 5 tile ($contiguous)")
                if (i == 0) {
                    assertTrue(20 - platformRow <= 2)
                } else {
                    val prevRow = (zoneBooths[i - 1].y / map.tileSize).toInt()
                    assertTrue(abs(platformRow - prevRow) <= 2, "Beda tinggi antar bilik > 2 ubin")
                }
            }
        }

        // Seluruh 8 platform battleground Stringstar berada pada ketinggian terjangkau (<= 2 ubin dari tanah atau tier bawah).
        assertEquals(8, world.hellBattlePlatforms.size)
        for (plat in world.hellBattlePlatforms) {
            val platRow = (plat.surfaceY / map.tileSize).toInt()
            val startTx = (plat.leftX / map.tileSize).toInt()
            val endTx = (plat.rightX / map.tileSize).toInt() - 1
            assertTrue(endTx - startTx + 1 >= 6, "Platform Hell section ${plat.sectionIndex} harus >= 6 tile")
            assertTrue(
                platRow == RealmLayout.LOWER_BOOTH_ROW || platRow == RealmLayout.UPPER_BOOTH_ROW,
                "Platform Hell harus di row 18 atau 16, didapat $platRow"
            )
            for (tx in startTx..endTx) {
                assertEquals(TileType.ONE_WAY_HELL, map.tileAt(tx, platRow))
            }
        }
    }

    @Test
    fun `real player walks under dirt lock cleanly jumps onto it clears lava and reaches hell and heaven booths`() {
        val world = RealmLayout.build(agentCount = 5)
        val tuning = PlatformerTuning()

        // 1. Pemain berjalan ke kanan & kiri melewati bawah Dirt Lock (row 18) tanpa tersangkut.
        val walker = PlayerBody(posX = world.spawnX, posY = world.spawnY, grounded = true)
        repeat(30) {
            PlatformerPhysics.step(walker, InputState(right = true), world.tileMap, tuning)
        }
        assertTrue(walker.posX > world.spawnX + 48f, "Pemain harus leluasa berjalan di bawah Dirt Lock")

        // 2. Melompat tepat di bawah Dirt Lock (spawnX) tertahan oleh blok solid row 18 tanpa menembus.
        val ceilingTester = PlayerBody(posX = world.spawnX, posY = world.spawnY, grounded = true)
        for (t in 1..25) {
            PlatformerPhysics.step(
                body = ceilingTester,
                input = InputState(jumpPressed = (t == 1), jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            assertTrue(
                ceilingTester.posY - tuning.bodyHeight >= 19f * 32f - 0.5f,
                "Pemain tidak boleh menembus ke dalam blok Dirt Lock dari bawah (posY=${ceilingTester.posY})"
            )
        }

        // 3. Melompat dari samping ke atas blok solid Dirt Lock (row 18 => y = 576 px).
        val lockJumper = PlayerBody(posX = world.spawnX - 48f, posY = world.spawnY, grounded = true)
        var landedOnDirtLock = false
        for (t in 1..90) {
            val steerRight = lockJumper.posX < world.spawnX - 4f
            PlatformerPhysics.step(
                body = lockJumper,
                input = InputState(right = steerRight, jumpPressed = (t == 1), jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (lockJumper.grounded &&
                abs(lockJumper.posY - 18f * 32f) < 0.5f &&
                abs(lockJumper.posX - world.spawnX) <= 18f
            ) {
                landedOnDirtLock = true
                break
            }
        }
        assertTrue(landedOnDirtLock, "Pemain harus bisa melompat & memijak blok solid Dirt Lock di row 18")

        // 4. Melompati kolam lava/bramble Stringstar 2 ubin menuju lantai obsidian kiri.
        val lavaRunner = PlayerBody(
            posX = (world.lavaStartTileX + 3) * 32f,
            posY = 20f * 32f,
            vx = -tuning.runSpeed,
            grounded = true
        )
        var jumped = false
        var dippedIntoLava = false
        for (t in 1..90) {
            val triggerJump = !jumped && lavaRunner.posX <= (world.lavaStartTileX + 2) * 32f + 16f
            if (triggerJump) jumped = true
            PlatformerPhysics.step(
                body = lavaRunner,
                input = InputState(left = true, jumpPressed = triggerJump, jumpHeld = jumped),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (lavaRunner.posX in (world.lavaStartTileX * 32f)..((world.lavaStartTileX + 2) * 32f) &&
                lavaRunner.posY > 20f * 32f
            ) {
                dippedIntoLava = true
            }
        }
        assertFalse(dippedIntoLava, "Pemain tidak boleh terperosok ke dalam kolam lava saat melompat")
        assertTrue(lavaRunner.posX < world.lavaStartTileX * 32f, "Pemain harus mendarat di sisi kiri lava")
        assertTrue(lavaRunner.grounded && lavaRunner.posY <= 20f * 32f)

        // 5. Dari tanah Bumi, Surga, & Stringstar, melompat naik ke platform one-way bilik Bumi, Surga, dan arena Hell.
        val sec1LowerPlat = world.hellBattlePlatforms.first {
            it.sectionIndex == 1 && abs(it.surfaceY - RealmLayout.LOWER_BOOTH_ROW * 32f) < 0.5f
        }
        val hellClimber = PlayerBody(posX = sec1LowerPlat.leftX - 32f, posY = 20f * 32f, grounded = true)
        var reachedHellPlat = false
        for (t in 1..90) {
            PlatformerPhysics.step(
                body = hellClimber,
                input = InputState(right = true, jumpPressed = (t == 1), jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (hellClimber.grounded && abs(hellClimber.posY - sec1LowerPlat.surfaceY) < 0.5f) {
                reachedHellPlat = true
                break
            }
        }
        assertTrue(reachedHellPlat, "Pemain harus dapat memanjat platform battleground Stringstar Section 1")
        val earthBooth = world.booths[0]
        val earthClimber = PlayerBody(posX = earthBooth.doorX - 48f, posY = 20f * 32f, grounded = true)
        var reachedEarthBooth = false
        for (t in 1..90) {
            PlatformerPhysics.step(
                body = earthClimber,
                input = InputState(right = true, jumpPressed = (t == 1), jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (earthClimber.grounded && abs(earthClimber.posY - earthBooth.y) < 0.5f) {
                reachedEarthBooth = true
                break
            }
        }
        assertTrue(reachedEarthBooth, "Pemain harus dapat memanjat platform bilik utama di Bumi")

        val heavenBooth = world.booths.first { it.zone == WorldZone.HEAVEN }
        val heavenClimber = PlayerBody(posX = heavenBooth.doorX - 48f, posY = 20f * 32f, grounded = true)
        var reachedHeavenBooth = false
        for (t in 1..90) {
            PlatformerPhysics.step(
                body = heavenClimber,
                input = InputState(right = true, jumpPressed = (t == 1), jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (heavenClimber.grounded && abs(heavenClimber.posY - heavenBooth.y) < 0.5f) {
                reachedHeavenBooth = true
                break
            }
        }
        assertTrue(reachedHeavenBooth, "Pemain harus dapat memanjat platform awan bilik Surga")
    }

    @Test
    fun `places ratatoskr butler beside yggdrasil tree and erebus on right of white door`() {
        val world = RealmLayout.build()
        assertEquals(world.spawnX - 48f, world.butlerX)
        assertEquals(world.spawnY, world.butlerY)
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.butlerX))

        assertEquals(world.spawnX + 2f * RealmLayout.TILE_SIZE, world.erebusX)
        assertEquals(world.spawnY, world.erebusY)
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.erebusX))

        val butlerTileX = (world.butlerX / RealmLayout.TILE_SIZE).toInt()
        assertEquals(TileType.GRASS_TOP, world.tileMap.tileAt(butlerTileX, RealmLayout.GROUND_SURFACE_ROW))
        val butlerPropAboveFeet = world.tileMap.tileAt(butlerTileX, RealmLayout.GROUND_SURFACE_ROW - 1)
        assertFalse(butlerPropAboveFeet == TileType.FLOWER)
        assertFalse(butlerPropAboveFeet == TileType.BUSH)

        val erebusTileX = (world.erebusX / RealmLayout.TILE_SIZE).toInt()
        assertEquals(TileType.GRASS_TOP, world.tileMap.tileAt(erebusTileX, RealmLayout.GROUND_SURFACE_ROW))
        val erebusPropAboveFeet = world.tileMap.tileAt(erebusTileX, RealmLayout.GROUND_SURFACE_ROW - 1)
        assertFalse(erebusPropAboveFeet == TileType.FLOWER)
        assertFalse(erebusPropAboveFeet == TileType.BUSH)
    }

    @Test
    fun `places yggdrasil world tree cleanly on earth ground left of white door`() {
        val world = RealmLayout.build()
        assertEquals(world.spawnX - 4f * RealmLayout.TILE_SIZE, world.yggdrasilX)
        assertEquals(world.spawnY, world.yggdrasilY)
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.yggdrasilX))

        val centerTileX = world.zoneBounds.centerTileX
        val yggTileX = (world.yggdrasilX / RealmLayout.TILE_SIZE).toInt()
        assertEquals(centerTileX - 4, yggTileX)
        // Ruang 5 ubin di sisi kiri White Door bebas dekorasi agar akar Pohon Raksasa 192x224 Yggdrasil tampil bersih.
        for (tx in (yggTileX - 2)..(yggTileX + 2)) {
            assertEquals(TileType.GRASS_TOP, world.tileMap.tileAt(tx, RealmLayout.GROUND_SURFACE_ROW))
            assertEquals(TileType.AIR, world.tileMap.tileAt(tx, RealmLayout.GROUND_SURFACE_ROW - 1))
        }
        assertTrue(world.yggdrasilX < world.butlerX)
        assertTrue(world.butlerX < world.whiteDoorX)
        assertTrue(world.whiteDoorX < world.erebusX)
    }

    @Test
    fun `removes floating platforms left of yggdrasil and places sanctuary nest and dining on earth`() {
        val world = RealmLayout.build()
        val map = world.tileMap
        val center = world.zoneBounds.centerTileX

        // Tidak ada platform one-way ataupun bilik bot di sisi kiri Yggdrasil.
        for (row in 16..19) {
            for (tx in (center - 21)..(center - 7)) {
                assertFalse(
                    map.tileAt(tx, row) == TileType.ONE_WAY_PLATFORM,
                    "Tidak boleh ada platform bot di sebelah kiri Yggdrasil (tx=$tx, row=$row)"
                )
                assertEquals(TileType.AIR, map.tileAt(tx, row))
            }
        }
        val earthBooths = world.booths.filter { it.zone == WorldZone.EARTH }
        assertEquals(2, earthBooths.size)
        for (booth in earthBooths) {
            assertTrue(booth.x > world.spawnX, "Bilik Bumi hanya di sisi kanan White Door")
        }

        // Susunan padang rumput terbuka: Danau -> Dermaga -> Obor -> Bait Shop -> Tempat Makan -> Rak Pancingan -> Sarang NPC -> Yggdrasil -> Butler -> White Door.
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.lakeLeftWorldX))
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.lakeDockX))
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.baitShopX))
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.diningX))
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.fishingRackX))
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.nestX))
        assertEquals(world.spawnY, world.baitShopY)
        assertEquals(world.spawnY, world.diningY)
        assertEquals(world.spawnY, world.nestY)
        assertEquals(world.spawnY, world.fishingRackY)
        val dockTorch = world.torches.first { it.zone == WorldZone.EARTH && it.x > world.lakeDockX && it.x < world.baitShopX }
        assertTrue(world.lakeRightWorldX < world.lakeDockX)
        assertTrue(world.lakeDockX < dockTorch.x)
        assertTrue(dockTorch.x < world.baitShopX)
        assertTrue(world.baitShopX < world.diningX)
        assertTrue(world.diningX < world.fishingRackX)
        assertTrue(world.fishingRackX < world.nestX)
        assertTrue(world.nestX < world.yggdrasilX)
        assertTrue(world.yggdrasilX < world.whiteDoorX)
        assertTrue(world.nestX - world.diningX >= 6f * RealmLayout.TILE_SIZE)
        assertTrue(world.yggdrasilX - world.nestX >= 6f * RealmLayout.TILE_SIZE)
        assertTrue(world.nestShelter.isInsideShelter(world.fishingRackX, world.fishingRackY))

        val nestTileX = (world.nestX / RealmLayout.TILE_SIZE).toInt()
        val diningTileX = (world.diningX / RealmLayout.TILE_SIZE).toInt()
        for (tx in (nestTileX - 2)..(nestTileX + 2)) {
            assertEquals(TileType.GRASS_TOP, map.tileAt(tx, RealmLayout.GROUND_SURFACE_ROW))
        }
        for (tx in (diningTileX - 2)..(diningTileX + 2)) {
            assertEquals(TileType.GRASS_TOP, map.tileAt(tx, RealmLayout.GROUND_SURFACE_ROW))
        }
    }
}
