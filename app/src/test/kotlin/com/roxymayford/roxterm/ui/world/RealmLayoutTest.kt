package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.ui.world.input.InputState
import com.roxymayford.roxterm.ui.world.physics.PlatformerPhysics
import com.roxymayford.roxterm.ui.world.physics.PlatformerTuning
import com.roxymayford.roxterm.ui.world.physics.PlayerBody
import com.roxymayford.roxterm.ui.world.render.StringstarBiomeRenderer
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
    fun `base build creates 314x24 three-zone open-air world with 154-tile stringstar fields and earth lake`() {
        val world = RealmLayout.build(agentCount = 5)
        val map = world.tileMap
        val bounds = world.zoneBounds

        assertEquals(314, map.width)
        assertEquals(24, map.height)
        assertEquals(32, map.tileSize)
        assertEquals(10_048f, map.worldWidthPx)
        assertEquals(768f, map.worldHeightPx)
        assertEquals(12, world.booths.size)

        // Stringstar/Hell 154 tile (7 seksi termasuk Sky-Island) dengan 23 platform arena & 0 bilik agen,
        // Bumi tx 154..226 (73 tile, center 203), Surga tx 227..313 (87 tile, 10 bilik dasar).
        assertEquals(203, bounds.centerTileX)
        assertEquals(153, bounds.hellEndTileX)
        assertEquals(227, bounds.heavenStartTileX)
        assertEquals(151, world.lavaStartTileX)
        val hellTiles = bounds.hellEndTileX + 1
        val earthTiles = bounds.heavenStartTileX - bounds.hellEndTileX - 1
        val heavenTiles = map.width - bounds.heavenStartTileX
        assertEquals(154, hellTiles)
        assertEquals(73, earthTiles)
        assertEquals(87, heavenTiles)

        assertEquals(38 * 32f, world.hellLastBossRightX)
        assertEquals(74 * 32f, world.hellBossSanctumRightX)
        assertEquals(88 * 32f, world.hellThresholdRightX)
        assertEquals(122 * 32f, world.hellArcaneHallsRightX)

        assertEquals(23, world.hellBattlePlatforms.size)
        val sec1Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 1 }
        val sec2Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 2 }
        val sec3Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 3 }
        val sec4Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 4 }
        val sec5Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 5 }
        val sec6Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 6 }
        val sec7Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 7 }
        assertEquals(3, sec1Plats.size)
        assertEquals(1, sec1Plats.count { it.isFloatingIsland && it.thicknessTiles == 2 })
        assertEquals(9, sec2Plats.size)
        assertEquals(4, sec2Plats.count { it.isFloatingIsland && it.thicknessTiles == 2 })
        assertEquals(0, sec3Plats.size)
        assertEquals(3, sec4Plats.size)
        assertEquals(1, sec4Plats.count { it.isFloatingIsland && it.thicknessTiles == 2 })
        assertEquals(3, sec5Plats.size)
        assertEquals(1, sec5Plats.count { it.isFloatingIsland && it.thicknessTiles == 2 })
        assertEquals(3, sec6Plats.size)
        assertEquals(2, sec6Plats.count { it.isFloatingIsland && it.thicknessTiles == 2 })
        assertEquals(2, sec7Plats.size)
        assertEquals(1, sec7Plats.count { it.isFloatingIsland && it.thicknessTiles == 2 })

        assertEquals(WorldZone.HELL, bounds.zoneAtTile(95))
        assertEquals(WorldZone.HELL, bounds.zoneAtTile(153))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(154))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(203))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(226))
        assertEquals(WorldZone.HEAVEN, bounds.zoneAtTile(227))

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

        // Sungai alang-alang koral 2 tile di perbatasan Stringstar (tx 151..152), lembah alang-alang Twilight Bridge (tx 76..85),
        // serta awan+marmer di zona Surga.
        assertEquals(76, RealmLayout.TWILIGHT_REED_START_TX)
        assertEquals(85, RealmLayout.TWILIGHT_REED_END_TX)
        assertEquals(75, RealmLayout.TWILIGHT_BRIDGE_START_TX)
        assertEquals(86, RealmLayout.TWILIGHT_BRIDGE_END_TX)
        assertEquals(TileType.LAVA, map.tileAt(world.lavaStartTileX, 20))
        assertEquals(TileType.LAVA, map.tileAt(world.lavaStartTileX + 1, 20))
        assertEquals(TileType.OBSIDIAN_TOP, map.tileAt(world.lavaStartTileX - 1, 20))
        assertEquals(TileType.OBSIDIAN_TOP, map.tileAt(world.lavaStartTileX + 2, 20))
        for (tx in RealmLayout.TWILIGHT_REED_START_TX..RealmLayout.TWILIGHT_REED_END_TX) {
            assertEquals(TileType.LAVA, map.tileAt(tx, 20))
        }
        for (tx in RealmLayout.TWILIGHT_BRIDGE_START_TX..RealmLayout.TWILIGHT_BRIDGE_END_TX) {
            assertEquals(TileType.ONE_WAY_HELL, map.tileAt(tx, RealmLayout.LOWER_BOOTH_ROW))
        }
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
        assertEquals(330, world14.tileMap.width)
        assertEquals(153, world14.zoneBounds.hellEndTileX)
        assertEquals(14, world14.booths.size)
        assertEquals(2, world14.booths.count { it.zone == WorldZone.EARTH })
        assertEquals(0, world14.booths.count { it.zone == WorldZone.HELL })
        assertEquals(12, world14.booths.count { it.zone == WorldZone.HEAVEN })

        val world16 = RealmLayout.build(agentCount = 16)
        assertEquals(346, world16.tileMap.width)
        assertEquals(153, world16.zoneBounds.hellEndTileX)
        assertEquals(16, world16.booths.size)
        assertEquals(2, world16.booths.count { it.zone == WorldZone.EARTH })
        assertEquals(0, world16.booths.count { it.zone == WorldZone.HELL })
        assertEquals(14, world16.booths.count { it.zone == WorldZone.HEAVEN })

        // Zona Stringstar/Hell tetap 154 tile, sementara Surga meluas menampung bilik tambahan & White Door tetap di offset Bumi.
        val hellWidth16 = world16.zoneBounds.hellEndTileX + 1
        val heavenWidth16 = world16.tileMap.width - world16.zoneBounds.heavenStartTileX
        assertEquals(154, hellWidth16)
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

        // Seluruh 23 platform battleground Stringstar & Sky-Island: 10 pulau langit padat 2-ubin & 13 one-way.
        assertEquals(23, world.hellBattlePlatforms.size)
        for (plat in world.hellBattlePlatforms) {
            val platRow = (plat.surfaceY / map.tileSize).toInt()
            val startTx = (plat.leftX / map.tileSize).toInt()
            val endTx = (plat.rightX / map.tileSize).toInt() - 1
            if (plat.isFloatingIsland) {
                assertEquals(2, plat.thicknessTiles, "Pulau langit Stringstar wajib setebal 2 tile")
                assertTrue(endTx - startTx + 1 >= 4, "Pulau langit section ${plat.sectionIndex} harus >= 4 tile")
                if (plat.sectionIndex >= 6) {
                    assertEquals(RealmLayout.SKY_ISLAND_ROW, platRow, "Sky-Island Deck harus di row 7")
                } else {
                    assertTrue(platRow in 12..15, "Pulau langit harus di row 12..15, didapat $platRow")
                }
                for (tx in startTx..endTx) {
                    assertEquals(TileType.OBSIDIAN_TOP, map.tileAt(tx, platRow))
                    assertEquals(TileType.OBSIDIAN_BRICK, map.tileAt(tx, platRow + 1))
                }
            } else {
                assertEquals(1, plat.thicknessTiles, "Cantilever terakota wajib setebal 1 tile")
                assertTrue(endTx - startTx + 1 >= 2, "Cantilever section ${plat.sectionIndex} harus >= 2 tile")
                if (plat.sectionIndex >= 6) {
                    assertEquals(RealmLayout.SKY_ISLAND_ROW, platRow, "Jembatan Sky-Island harus di row 7")
                } else {
                    assertTrue(platRow in 14..18, "Cantilever terakota harus di row 14..18, didapat $platRow")
                }
                for (tx in startTx..endTx) {
                    assertEquals(TileType.ONE_WAY_HELL, map.tileAt(tx, platRow))
                }
            }
        }
    }

    @Test
    fun `hellGroundSurfaceYAt returns row 19 on stepped hills and row 20 on meadow ignoring overhead sky islands`() {
        val world = RealmLayout.build(agentCount = 5)
        val row19Y = 19f * RealmLayout.TILE_SIZE
        val row20Y = 20f * RealmLayout.TILE_SIZE

        // Bukit berundak row 19 di Sec 5..Sec 1 (termasuk tx 103 & tx 133 yang memiliki pulau langit di atasnya).
        for (tx in listOf(4, 36, 41, 70, 74, 87, 103, 133)) {
            val wx = tx * RealmLayout.TILE_SIZE + 16f
            assertEquals(
                row19Y,
                world.hellGroundSurfaceYAt(wx),
                0.01f,
                "Stepped hill tx=$tx harus mengembalikan row 19 ($row19Y)"
            )
        }

        // Padang rumput & lantai arena row 20 (termasuk tx 18 Reaper's Citadel, tx 55 Sanctum, tx 92 & 117 di bawah pulau langit).
        for (tx in listOf(18, 55, 92, 117, 145)) {
            val wx = tx * RealmLayout.TILE_SIZE + 16f
            assertEquals(
                row20Y,
                world.hellGroundSurfaceYAt(wx),
                0.01f,
                "Meadow/arena tx=$tx harus mengembalikan row 20 ($row20Y) tanpa terkecoh pulau langit/jembatan"
            )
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

        // 4. Melompati sungai alang-alang koral Stringstar 2 ubin (tx 125..126) menuju padang rumput kiri.
        val lavaRunner = PlayerBody(
            posX = (world.lavaStartTileX + 2) * 32f + 16f,
            posY = 20f * 32f,
            vx = -tuning.runSpeed,
            grounded = true
        )
        var jumped = false
        var dippedIntoLava = false
        for (t in 1..90) {
            val triggerJump = !jumped && lavaRunner.posX <= (world.lavaStartTileX + 2) * 32f + 8f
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
        assertFalse(dippedIntoLava, "Pemain tidak boleh terperosok ke dalam sungai alang-alang koral saat melompat")
        assertTrue(lavaRunner.posX < world.lavaStartTileX * 32f, "Pemain harus mendarat di sisi kiri sungai alang-alang")
        assertTrue(lavaRunner.grounded && lavaRunner.posY <= 20f * 32f)

        // 5. Melompat/naik dari padang rumput row 20 ke bukit berundak Starlit Meadow row 19 (tx 128..139).
        val hillClimber = PlayerBody(posX = 141f * 32f + 16f, posY = 20f * 32f, grounded = true)
        var reachedHilltop = false
        for (t in 1..90) {
            val shouldJump = hillClimber.grounded && hillClimber.posX <= 140.6f * 32f
            PlatformerPhysics.step(
                body = hillClimber,
                input = InputState(left = true, jumpPressed = shouldJump, jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (hillClimber.grounded &&
                abs(hillClimber.posY - 19f * 32f) < 0.5f &&
                hillClimber.posX in (128f * 32f)..(140f * 32f)
            ) {
                reachedHilltop = true
                break
            }
        }
        assertTrue(reachedHilltop, "Pemain harus bisa naik ke puncak bukit berundak Starlit Meadow row 19")

        // 6. Menyeberangi Twilight Bridge (row 18, tx 75..86) di atas lembah alang-alang tx 76..85 tanpa jatuh.
        val bridgeCrosser = PlayerBody(posX = 87f * 32f + 16f, posY = 19f * 32f, grounded = true)
        var fellIntoValley = false
        var crossedBridge = false
        for (t in 1..220) {
            PlatformerPhysics.step(
                body = bridgeCrosser,
                input = InputState(left = true, jumpPressed = (t == 1), jumpHeld = (t <= 15)),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (bridgeCrosser.posX in (RealmLayout.TWILIGHT_REED_START_TX * 32f)..((RealmLayout.TWILIGHT_REED_END_TX + 1) * 32f) &&
                bridgeCrosser.posY > 19f * 32f
            ) {
                fellIntoValley = true
            }
            if (bridgeCrosser.grounded &&
                abs(bridgeCrosser.posY - 18f * 32f) < 0.5f &&
                bridgeCrosser.posX <= (RealmLayout.TWILIGHT_BRIDGE_START_TX + 1) * 32f
            ) {
                crossedBridge = true
                break
            }
        }
        assertFalse(fellIntoValley, "Pemain tidak boleh jatuh ke lembah alang-alang saat menyeberangi Twilight Bridge")
        assertTrue(crossedBridge, "Pemain harus mampu menyeberangi Twilight Bridge row 18 sampai sisi barat")

        // 7. Memanjat tangga terakota cantilever -> Pulau Langit (Sky-Island) di Section 1 & Section 2 (4 pulau Floating Canopy).
        val sec1Ledge18 = world.hellBattlePlatforms.first {
            it.sectionIndex == 1 && !it.isFloatingIsland && abs(it.surfaceY - 18f * 32f) < 0.5f
        }
        val sec1Ledge16 = world.hellBattlePlatforms.first {
            it.sectionIndex == 1 && !it.isFloatingIsland && abs(it.surfaceY - 16f * 32f) < 0.5f
        }
        val sec1SkyIsland = world.hellBattlePlatforms.first {
            it.sectionIndex == 1 && it.isFloatingIsland
        }
        val skyClimber = PlayerBody(posX = sec1Ledge18.rightX + 20f, posY = 20f * 32f, grounded = true)
        var reachedLedge18 = false
        var reachedLedge16 = false
        var reachedSec1Island = false
        for (t in 1..220) {
            val wantJump = skyClimber.grounded
            val moveLeft = skyClimber.posX > (sec1SkyIsland.leftX + sec1SkyIsland.rightX) * 0.5f
            PlatformerPhysics.step(
                body = skyClimber,
                input = InputState(left = moveLeft, jumpPressed = wantJump, jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (skyClimber.grounded && abs(skyClimber.posY - sec1Ledge18.surfaceY) < 0.5f) {
                reachedLedge18 = true
            }
            if (skyClimber.grounded && abs(skyClimber.posY - sec1Ledge16.surfaceY) < 0.5f) {
                reachedLedge16 = true
            }
            if (skyClimber.grounded &&
                abs(skyClimber.posY - sec1SkyIsland.surfaceY) < 0.5f &&
                skyClimber.posX in sec1SkyIsland.leftX..sec1SkyIsland.rightX
            ) {
                reachedSec1Island = true
                break
            }
        }
        assertTrue(reachedLedge18 && reachedLedge16, "Pemain harus bisa memanjat cantilever terakota row 18 -> 16")
        assertTrue(reachedSec1Island, "Pemain harus dapat mencapai Pulau Langit Section 1 (row 14)")

        val sec2HighSpire = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && it.isFloatingIsland && abs(it.surfaceY - 12f * 32f) < 0.5f
        }
        val sec2Balcony14 = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && !it.isFloatingIsland && abs(it.surfaceY - 14f * 32f) < 0.5f
        }
        val spireClimber = PlayerBody(
            posX = sec2Balcony14.rightX - 16f,
            posY = sec2Balcony14.surfaceY,
            grounded = true
        )
        var reachedSec2HighSpire = false
        for (t in 1..90) {
            PlatformerPhysics.step(
                body = spireClimber,
                input = InputState(left = true, jumpPressed = (t == 1), jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (spireClimber.grounded &&
                abs(spireClimber.posY - sec2HighSpire.surfaceY) < 0.5f &&
                spireClimber.posX in sec2HighSpire.leftX..sec2HighSpire.rightX
            ) {
                reachedSec2HighSpire = true
                break
            }
        }
        assertTrue(reachedSec2HighSpire, "Pemain harus bisa melompat dari balkon terakota row 14 ke High Starlight Spire row 12")

        // Verifikasi 3 pulau Floating Canopy lainnya di Sec 2 (West 90..94, Mid-East 110..113, East 115..119) juga terjangkau.
        val sec2WestIsland = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && it.isFloatingIsland && it.leftX < 95f * 32f
        }
        val sec2WestWing = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && !it.isFloatingIsland && it.leftX < 90f * 32f
        }
        val westClimber = PlayerBody(posX = sec2WestWing.leftX + 16f, posY = sec2WestWing.surfaceY, grounded = true)
        var reachedWestIsland = false
        for (t in 1..90) {
            PlatformerPhysics.step(
                body = westClimber,
                input = InputState(right = true, jumpPressed = (t == 1), jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (westClimber.grounded &&
                abs(westClimber.posY - sec2WestIsland.surfaceY) < 0.5f &&
                westClimber.posX in sec2WestIsland.leftX..sec2WestIsland.rightX
            ) {
                reachedWestIsland = true
                break
            }
        }
        assertTrue(reachedWestIsland, "Pemain harus dapat mencapai West Canopy Island (tx 90..94, row 15)")

        val sec2EastIsland = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && it.isFloatingIsland && it.leftX >= 115f * 32f
        }
        val sec2EastWing = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && !it.isFloatingIsland && it.leftX >= 120f * 32f
        }
        val eastClimber = PlayerBody(posX = sec2EastWing.leftX + 16f, posY = sec2EastWing.surfaceY, grounded = true)
        var reachedEastIsland = false
        for (t in 1..90) {
            PlatformerPhysics.step(
                body = eastClimber,
                input = InputState(left = true, jumpPressed = (t == 1), jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (eastClimber.grounded &&
                abs(eastClimber.posY - sec2EastIsland.surfaceY) < 0.5f &&
                eastClimber.posX in sec2EastIsland.leftX..sec2EastIsland.rightX
            ) {
                reachedEastIsland = true
                break
            }
        }
        assertTrue(reachedEastIsland, "Pemain harus dapat mencapai East Canopy Island (tx 115..119, row 15)")

        // 8. Section 5 Reaper's Citadel: teras berundak (tx 1..5 & tx 33..37 row 19) dan Sky-Island (tx 16..22 row 14) terjangkau!
        val sec5EastTerraceClimber = PlayerBody(posX = 31f * 32f + 16f, posY = 20f * 32f, grounded = true)
        var reachedSec5EastTerrace = false
        for (t in 1..90) {
            val jumpNow = sec5EastTerraceClimber.grounded && sec5EastTerraceClimber.posX >= 31.3f * 32f
            PlatformerPhysics.step(
                body = sec5EastTerraceClimber,
                input = InputState(right = true, jumpPressed = jumpNow, jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (sec5EastTerraceClimber.grounded &&
                abs(sec5EastTerraceClimber.posY - 19f * 32f) < 0.5f &&
                sec5EastTerraceClimber.posX in (33f * 32f)..(38f * 32f)
            ) {
                reachedSec5EastTerrace = true
                break
            }
        }
        assertTrue(reachedSec5EastTerrace, "Pemain harus dapat mencapai teras timur Section 5 (tx 33..37, row 19)")

        val sec5WestTerraceClimber = PlayerBody(posX = 7f * 32f + 16f, posY = 20f * 32f, grounded = true)
        var reachedSec5WestTerrace = false
        for (t in 1..90) {
            val jumpNow = sec5WestTerraceClimber.grounded && sec5WestTerraceClimber.posX <= 6.7f * 32f
            PlatformerPhysics.step(
                body = sec5WestTerraceClimber,
                input = InputState(left = true, jumpPressed = jumpNow, jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (sec5WestTerraceClimber.grounded &&
                abs(sec5WestTerraceClimber.posY - 19f * 32f) < 0.5f &&
                sec5WestTerraceClimber.posX in (1f * 32f)..(6f * 32f)
            ) {
                reachedSec5WestTerrace = true
                break
            }
        }
        assertTrue(reachedSec5WestTerrace, "Pemain harus dapat mencapai teras barat Section 5 (tx 1..5, row 19)")

        val sec5RightLedge = world.hellBattlePlatforms.first {
            it.sectionIndex == 5 && !it.isFloatingIsland && it.leftX > 16f * 32f
        }
        val sec5SkyIsland = world.hellBattlePlatforms.first {
            it.sectionIndex == 5 && it.isFloatingIsland
        }
        val sec5LedgeClimber = PlayerBody(
            posX = 33f * 32f + 16f,
            posY = 19f * 32f,
            grounded = true
        )
        var reachedSec5Ledge = false
        for (t in 1..90) {
            PlatformerPhysics.step(
                body = sec5LedgeClimber,
                input = InputState(left = true, jumpPressed = (t == 1), jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (sec5LedgeClimber.grounded &&
                abs(sec5LedgeClimber.posY - sec5RightLedge.surfaceY) < 0.5f &&
                sec5LedgeClimber.posX in sec5RightLedge.leftX..sec5RightLedge.rightX
            ) {
                reachedSec5Ledge = true
                break
            }
        }
        assertTrue(reachedSec5Ledge, "Pemain harus dapat melompat ke cantilever Section 5 (row 17)")

        val sec5IslandClimber = PlayerBody(
            posX = sec5RightLedge.leftX + 16f,
            posY = sec5RightLedge.surfaceY,
            grounded = true
        )
        var reachedSec5Island = false
        var usedDoubleJump = false
        for (t in 1..120) {
            val wantDoubleJump = !usedDoubleJump &&
                !sec5IslandClimber.grounded &&
                sec5IslandClimber.airJumpsRemaining > 0 &&
                sec5IslandClimber.vy >= -20f
            if (wantDoubleJump) usedDoubleJump = true
            val moveLeft = sec5IslandClimber.posX > (sec5SkyIsland.leftX + sec5SkyIsland.rightX) * 0.5f
            PlatformerPhysics.step(
                body = sec5IslandClimber,
                input = InputState(
                    left = moveLeft,
                    jumpPressed = (t == 1) || wantDoubleJump,
                    jumpHeld = true
                ),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (sec5IslandClimber.grounded &&
                abs(sec5IslandClimber.posY - sec5SkyIsland.surfaceY) < 0.5f &&
                sec5IslandClimber.posX in sec5SkyIsland.leftX..sec5SkyIsland.rightX
            ) {
                reachedSec5Island = true
                break
            }
        }
        assertTrue(reachedSec5Island, "Pemain harus dapat mencapai Sky-Island Section 5 (tx 16..22, row 14)")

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

    @Test
    fun `every Stringstar tree stands on identical solid ground row clear of lava pits and row 17-18 ledges`() {
        val world = RealmLayout.build(agentCount = 5)
        val map = world.tileMap
        val tileSize = RealmLayout.TILE_SIZE

        fun assertPlanted(kind: String, tx: Int, halfSpan: Int) {
            val groundRowOfTrunk = (world.hellGroundSurfaceYAt(tx * tileSize + 16f) / tileSize).toInt()
            for (x in (tx - halfSpan)..(tx + halfSpan)) {
                val groundRow = (world.hellGroundSurfaceYAt(x * tileSize + 16f) / tileSize).toInt()
                assertEquals(
                    groundRowOfTrunk,
                    groundRow,
                    "$kind tx=$tx: kolom $x harus satu baris tanah ($groundRowOfTrunk)"
                )
                assertEquals(
                    TileType.OBSIDIAN_TOP,
                    map.tileAt(x, groundRow),
                    "$kind tx=$tx: kolom $x harus berpijak di OBSIDIAN_TOP (bukan lava/jurang)"
                )
                assertTrue(map.isSolid(x, groundRow), "$kind tx=$tx: kolom $x harus solid")
                for (row in 17..18) {
                    if (row < groundRow) {
                        assertFalse(
                            map.isSolid(x, row) || map.isOneWay(x, row),
                            "$kind tx=$tx: kolom $x tumpang tindih ledge/solid di row $row"
                        )
                    }
                }
            }
        }

        assertTrue(StringstarBiomeRenderer.TREE_BIG_TILE_XS.isNotEmpty())
        assertTrue(StringstarBiomeRenderer.TREE_SMALL_TILE_XS.isNotEmpty())
        for (tx in StringstarBiomeRenderer.TREE_BIG_TILE_XS) {
            assertPlanted("tree_big", tx, halfSpan = 3)
        }
        for (tx in StringstarBiomeRenderer.TREE_SMALL_TILE_XS) {
            assertPlanted("tree_small", tx, halfSpan = 1)
        }

        // Semua pohon tetap di dalam Neraka/Stringstar (sebelum lava gerbang Bumi) dan tidak saling menimpa.
        val allTrees = (
            StringstarBiomeRenderer.TREE_BIG_TILE_XS.toList() + StringstarBiomeRenderer.TREE_SMALL_TILE_XS.toList()
            ).sorted()
        assertTrue(allTrees.first() - 1 >= 1)
        assertTrue(allTrees.last() + 1 < world.lavaStartTileX)
        for (i in 1 until allTrees.size) {
            assertTrue(allTrees[i] - allTrees[i - 1] >= 3, "Pohon ${allTrees[i - 1]} dan ${allTrees[i]} terlalu rapat")
        }
    }

    @Test
    fun `flying obelisk is scaled down and rests above Sec 5 sky island without piercing it`() {
        val world = RealmLayout.build(agentCount = 5)
        val skyIsland = world.hellBattlePlatforms.single {
            it.sectionIndex == 5 && it.isFloatingIsland
        }
        val obeliskX = RealmLayout.FLYING_OBELISK_TILE_X * RealmLayout.TILE_SIZE + 16f

        assertTrue(StringstarBiomeRenderer.FLYING_OBELISK_SCALE <= 0.65f)
        assertTrue(StringstarBiomeRenderer.FLYING_OBELISK_SCALE > 0f)
        assertTrue(StringstarBiomeRenderer.FLYING_OBELISK_WORLD_Y <= 14f * RealmLayout.TILE_SIZE)
        assertEquals(14f * RealmLayout.TILE_SIZE, skyIsland.surfaceY, 0.01f)
        assertTrue(obeliskX in skyIsland.leftX..skyIsland.rightX, "Obelisk harus tepat di atas pulau langit Sec 5")
        // Dasar obelisk (worldY) tidak lebih rendah dari permukaan pulau -> tidak menembus ke bawah.
        assertTrue(StringstarBiomeRenderer.FLYING_OBELISK_WORLD_Y <= skyIsland.surfaceY)
        // Puncak obelisk (sprite 340 px * scale) tetap di dalam dunia (row >= 0).
        val topY = StringstarBiomeRenderer.FLYING_OBELISK_WORLD_Y - 340f * StringstarBiomeRenderer.FLYING_OBELISK_SCALE
        assertTrue(topY >= 0f, "Puncak obelisk tidak boleh keluar dari atas dunia")
    }

    @Test
    fun `climb tower archway stays open and only knight climbs onto sky island deck a`() {
        val world = RealmLayout.build(agentCount = 5)
        val map = world.tileMap
        val tile = RealmLayout.TILE_SIZE.toFloat()
        val tuning = PlatformerTuning()

        // Menara tebing panjat (tx 127..128, row 8..15) solid OBSIDIAN_BRICK dengan gerbang bawah terbuka.
        for (tx in RealmLayout.SKY_CLIMB_WALL_LEFT_TX..RealmLayout.SKY_CLIMB_WALL_RIGHT_TX) {
            for (row in (RealmLayout.SKY_CLIMB_WALL_TOP_ROW + 1)..RealmLayout.SKY_CLIMB_WALL_BOTTOM_ROW) {
                assertEquals(TileType.OBSIDIAN_BRICK, map.tileAt(tx, row))
                assertTrue(map.isSolid(tx, row))
            }
        }
        for (row in 16..19) {
            assertEquals(TileType.AIR, map.tileAt(127, row))
            assertFalse(map.isSolid(127, row))
        }
        for (row in 16..18) {
            assertEquals(TileType.AIR, map.tileAt(128, row))
            assertFalse(map.isSolid(128, row))
        }
        assertEquals(TileType.OBSIDIAN_TOP, map.tileAt(128, 19))

        // Verifikasi 3 deck & 2 jembatan di row 7.
        val deckA = world.hellBattlePlatforms.first {
            it.sectionIndex == 6 && it.isFloatingIsland && it.rightX > 120f * tile
        }
        val deckB = world.hellBattlePlatforms.first {
            it.sectionIndex == 6 && it.isFloatingIsland && it.leftX < 75f * tile
        }
        val deckC = world.hellBattlePlatforms.single { it.sectionIndex == 7 && it.isFloatingIsland }
        assertEquals(104f * tile, deckA.leftX, 0.01f)
        assertEquals(129f * tile, deckA.rightX, 0.01f)
        assertEquals(70f * tile, deckB.leftX, 0.01f)
        assertEquals(100f * tile, deckB.rightX, 0.01f)
        assertEquals(34f * tile, deckC.leftX, 0.01f)
        assertEquals(66f * tile, deckC.rightX, 0.01f)

        // 1. Shadow/Devil (`canWallClimb = false`) dari Pulau Langit Sec 1 (tx 130, row 14) tertahan & gagal ke Deck A.
        val shadow = PlayerBody(posX = 130f * tile + 16f, posY = 14f * tile, grounded = true)
        var shadowBlocked = false
        var shadowReachedDeckA = false
        repeat(180) {
            PlatformerPhysics.step(
                body = shadow,
                input = InputState(left = true, jumpPressed = (it == 0), jumpHeld = true),
                tileMap = map,
                tuning = tuning,
                canWallClimb = false
            )
            if (shadow.blockedClimbWallThisTick) shadowBlocked = true
            if (shadow.grounded && abs(shadow.posY - 7f * tile) < 0.5f) shadowReachedDeckA = true
        }
        assertTrue(shadowBlocked, "Shadow/Devil must trigger blockedClimbWallThisTick on the climb wall")
        assertFalse(shadowReachedDeckA, "Shadow/Devil must NOT climb onto Sky-Island Deck A (row 7)")

        // 2. Hell Knight (`canWallClimb = true`) dari tx 130, row 14 memanjat bersih ke Deck A (y = 7*32f).
        val knight = PlayerBody(posX = 130f * tile + 16f, posY = 14f * tile, grounded = true)
        var sawClimb = false
        var knightLandedDeckA = false
        repeat(180) {
            PlatformerPhysics.step(
                body = knight,
                input = InputState(left = true, jumpPressed = (it == 0), jumpHeld = true),
                tileMap = map,
                tuning = tuning,
                canWallClimb = true
            )
            if (knight.isWallClimbing) sawClimb = true
            if (knight.grounded &&
                abs(knight.posY - 7f * tile) < 0.01f &&
                knight.posX in deckA.leftX..deckA.rightX
            ) {
                knightLandedDeckA = true
                return@repeat
            }
        }
        assertTrue(sawClimb, "Knight must enter isWallClimbing while ascending tx 128")
        assertTrue(knightLandedDeckA, "Knight must land solidly on Sky-Island Deck A (row 7)")

        // 3. Wall-slide menahan kecepatan jatuh vy <= 56f & wall-jump menyetel justWallJumped = true.
        val slider = PlayerBody(posX = 129f * tile + 10.5f, posY = 12f * tile, vy = 200f, grounded = false)
        repeat(20) {
            PlatformerPhysics.step(
                body = slider,
                input = InputState(left = true, jumpHeld = false),
                tileMap = map,
                tuning = tuning,
                canWallClimb = true
            )
            assertTrue(slider.isWallClinging, "Knight pushing wall airborne must cling")
            assertTrue(slider.vy <= 56f, "Wall-slide must cap vy <= 56f, got ${slider.vy}")
        }

        val wallJumper = PlayerBody(posX = 129f * tile + 10.5f, posY = 12f * tile, vy = 40f, grounded = false)
        PlatformerPhysics.step(
            body = wallJumper,
            input = InputState(left = false, jumpPressed = true, jumpHeld = true),
            tileMap = map,
            tuning = tuning,
            canWallClimb = true
        )
        assertTrue(wallJumper.justWallJumped, "Wall-jump must set justWallJumped = true")
        assertTrue(wallJumper.vx > 0f && wallJumper.facingRight, "Wall-jump off right edge of tx 128 must launch right")
    }
}
