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
 * tepat di atas pintu (`GROUND_SURFACE_ROW - 2`), perluasan simetris bilik ganjil/genap, serta
 * keterjangkauan fisika nyata [PlatformerPhysics].
 */
class RealmLayoutTest {

    @Test
    fun `base build creates 400x32 three-zone open-air world with 240-tile stringstar fields and zero hell bg walls`() {
        val world = RealmLayout.build(agentCount = 5)
        val map = world.tileMap
        val bounds = world.zoneBounds
        val gRow = RealmLayout.GROUND_SURFACE_ROW
        val subRow = RealmLayout.SUBSURFACE_ROW
        val bedRow = RealmLayout.BEDROCK_START_ROW

        assertEquals(400, map.width)
        assertEquals(32, map.height)
        assertEquals(32, RealmLayout.BASE_HEIGHT_TILES)
        assertEquals(240, RealmLayout.HELL_TOTAL_WIDTH_TILES)
        assertEquals(28, gRow)
        assertEquals(11, RealmLayout.SKY_ISLAND_ROW)
        assertEquals(32, map.tileSize)
        assertEquals(12_800f, map.worldWidthPx)
        assertEquals(1_024f, map.worldHeightPx)
        assertEquals(12, world.booths.size)

        // Stringstar/Hell 240 tile (8 seksi incl. Sky-Island & Fallen King Throne), 25 platform arena & 0 bilik agen,
        // Bumi tx 240..312 (73 tile, center 289), Surga tx 313..399 (87 tile, 10 bilik dasar).
        assertEquals(289, bounds.centerTileX)
        assertEquals(239, bounds.hellEndTileX)
        assertEquals(313, bounds.heavenStartTileX)
        assertEquals(237, world.lavaStartTileX)
        val hellTiles = bounds.hellEndTileX + 1
        val earthTiles = bounds.heavenStartTileX - bounds.hellEndTileX - 1
        val heavenTiles = map.width - bounds.heavenStartTileX
        assertEquals(240, hellTiles)
        assertEquals(73, earthTiles)
        assertEquals(87, heavenTiles)

        assertEquals(52 * 32f, world.hellLastBossRightX)
        assertEquals(104 * 32f, world.hellBossSanctumRightX)
        assertEquals(126 * 32f, world.hellThresholdRightX)
        assertEquals(188 * 32f, world.hellArcaneHallsRightX)
        assertEquals(188 * 32f, world.hellOutskirtsLeftX)

        // Pastikan nol tile BG_WALL di seluruh zona Stringstar/Hell (tx 1..239).
        for (tx in 1..bounds.hellEndTileX) {
            for (ty in 0 until map.height) {
                assertNotEqualsBgWall(map.bgTileAt(tx, ty), tx, ty)
            }
        }

        assertEquals(25, world.hellBattlePlatforms.size)
        val sec1Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 1 }
        val sec2Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 2 }
        val sec3Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 3 }
        val sec4Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 4 }
        val sec5Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 5 }
        val sec6Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 6 }
        val sec7Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 7 }
        val sec8Plats = world.hellBattlePlatforms.filter { it.sectionIndex == 8 }
        assertEquals(3, sec1Plats.size)
        assertEquals(1, sec1Plats.count { it.isFloatingIsland && it.thicknessTiles == 3 })
        assertEquals(7, sec2Plats.size)
        assertEquals(3, sec2Plats.count { it.isFloatingIsland && it.thicknessTiles == 3 })
        assertEquals(0, sec3Plats.size)
        assertEquals(3, sec4Plats.size)
        assertEquals(1, sec4Plats.count { it.isFloatingIsland && it.thicknessTiles == 3 })
        assertEquals(3, sec5Plats.size)
        assertEquals(1, sec5Plats.count { it.isFloatingIsland && it.thicknessTiles == 3 })
        assertEquals(3, sec6Plats.size)
        assertEquals(2, sec6Plats.count { it.isFloatingIsland && it.thicknessTiles == 3 })
        assertEquals(2, sec7Plats.size)
        assertEquals(1, sec7Plats.count { it.isFloatingIsland && it.thicknessTiles == 3 })
        assertEquals(4, sec8Plats.size)
        assertEquals(1, sec8Plats.count { it.isFloatingIsland && it.thicknessTiles == 3 })
        assertEquals(3, sec8Plats.count { !it.isFloatingIsland && it.thicknessTiles == 1 })

        assertEquals(WorldZone.HELL, bounds.zoneAtTile(126))
        assertEquals(WorldZone.HELL, bounds.zoneAtTile(239))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(240))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(289))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(312))
        assertEquals(WorldZone.HEAVEN, bounds.zoneAtTile(313))

        // Posisi spawn & White Door di pusat Bumi di atas Bedrock, dengan blok Dirt Lock solid di row gRow - 2.
        val centerTx = bounds.centerTileX
        val floorRow = (world.spawnY / map.tileSize).toInt()
        assertEquals(centerTx * 32f + 16f, world.spawnX)
        assertEquals(gRow * 32f, world.spawnY)
        assertEquals(world.spawnX, world.whiteDoorX)
        assertEquals(world.spawnY, world.whiteDoorY)
        assertEquals(TileType.BEDROCK, map.tileAt(centerTx, floorRow))
        assertEquals(TileType.AIR, map.tileAt(centerTx, floorRow - 1))
        assertFalse(map.isSolid(centerTx, floorRow - 1))
        assertEquals(TileType.WORLD_LOCK, map.tileAt(centerTx, floorRow - 2))
        assertTrue(map.isSolid(centerTx, floorRow - 2))

        // Cekungan Danau Bumi 16 ubin di sisi kiri Tempat Makan: gRow WATER, subRow WATER_DEEP, bedRow..31 BEDROCK.
        val lakeStart = world.lakeStartTileX
        val lakeEnd = lakeStart + world.lakeWidthTiles - 1
        assertEquals(RealmLayout.LAKE_WIDTH_TILES, world.lakeWidthTiles)
        assertEquals(centerTx - RealmLayout.LAKE_OFFSET_FROM_CENTER_TILES, lakeStart)
        for (tx in lakeStart..lakeEnd) {
            assertEquals(TileType.WATER, map.tileAt(tx, gRow))
            assertEquals(TileType.WATER_DEEP, map.tileAt(tx, subRow))
            assertTrue(map.isLiquid(tx, gRow))
            assertTrue(map.isLiquid(tx, subRow))
            assertFalse(map.isSolid(tx, gRow, isWaterFrozen = false))
            assertTrue(map.isSolid(tx, gRow, isWaterFrozen = true))
        }
        // Tepi kiri & kanan Danau tetap rumput solid di dalam zona Bumi.
        assertEquals(TileType.GRASS_TOP, map.tileAt(lakeStart - 1, gRow))
        assertEquals(TileType.GRASS_TOP, map.tileAt(lakeEnd + 1, gRow))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(lakeStart - 1))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(lakeEnd + 1))

        // Tanah Bumi sisi non-danau memiliki grass_top di gRow dan dirt di subRow, dikelilingi bedrock bedRow..31.
        for (tx in (bounds.hellEndTileX + 1) until bounds.heavenStartTileX) {
            if (tx in lakeStart..lakeEnd) continue
            assertEquals(TileType.DIRT, map.tileAt(tx, subRow))
            if (tx != centerTx) {
                assertEquals(TileType.GRASS_TOP, map.tileAt(tx, gRow))
            }
        }
        for (tx in 0 until map.width) {
            assertEquals(TileType.BEDROCK, map.tileAt(tx, bedRow))
            assertEquals(TileType.BEDROCK, map.tileAt(tx, bedRow + 1))
        }

        // Open-air tanpa atap, dengan pembatas kiri obsidian dan pembatas kanan marmer.
        assertEquals(TileType.AIR, map.tileAt(centerTx, 0))
        assertEquals(TileType.OBSIDIAN_BRICK, map.tileAt(0, 0))
        assertEquals(TileType.MARBLE_BRICK, map.tileAt(map.width - 1, 0))

        // Sungai alang-alang koral 2 tile di perbatasan Stringstar (tx 237..238), lembah alang-alang Twilight Bridge (tx 107..122),
        // serta awan+marmer di zona Surga.
        assertEquals(107, RealmLayout.TWILIGHT_REED_START_TX)
        assertEquals(122, RealmLayout.TWILIGHT_REED_END_TX)
        assertEquals(106, RealmLayout.TWILIGHT_BRIDGE_START_TX)
        assertEquals(123, RealmLayout.TWILIGHT_BRIDGE_END_TX)
        assertEquals(TileType.LAVA, map.tileAt(world.lavaStartTileX, gRow))
        assertEquals(TileType.LAVA, map.tileAt(world.lavaStartTileX + 1, gRow))
        assertEquals(TileType.OBSIDIAN_TOP, map.tileAt(world.lavaStartTileX - 1, gRow))
        assertEquals(TileType.OBSIDIAN_TOP, map.tileAt(world.lavaStartTileX + 2, gRow))
        for (tx in RealmLayout.TWILIGHT_REED_START_TX..RealmLayout.TWILIGHT_REED_END_TX) {
            assertEquals(TileType.LAVA, map.tileAt(tx, gRow))
        }
        for (tx in RealmLayout.TWILIGHT_BRIDGE_START_TX..RealmLayout.TWILIGHT_BRIDGE_END_TX) {
            assertEquals(TileType.ONE_WAY_HELL, map.tileAt(tx, RealmLayout.LOWER_BOOTH_ROW))
        }
        assertEquals(TileType.CLOUD_TOP, map.tileAt(bounds.heavenStartTileX, gRow))
        assertEquals(TileType.MARBLE_BRICK, map.tileAt(bounds.heavenStartTileX, subRow))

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

    private fun assertNotEqualsBgWall(bg: TileType, tx: Int, ty: Int) {
        assertFalse(bg == TileType.BG_WALL, "Unexpected BG_WALL in Hell at ($tx, $ty)")
    }

    @Test
    fun `world expands strictly in heaven beyond twelve agents without overlapping booths`() {
        val world14 = RealmLayout.build(agentCount = 14)
        assertEquals(416, world14.tileMap.width)
        assertEquals(239, world14.zoneBounds.hellEndTileX)
        assertEquals(14, world14.booths.size)
        assertEquals(2, world14.booths.count { it.zone == WorldZone.EARTH })
        assertEquals(0, world14.booths.count { it.zone == WorldZone.HELL })
        assertEquals(12, world14.booths.count { it.zone == WorldZone.HEAVEN })

        val world16 = RealmLayout.build(agentCount = 16)
        assertEquals(432, world16.tileMap.width)
        assertEquals(239, world16.zoneBounds.hellEndTileX)
        assertEquals(16, world16.booths.size)
        assertEquals(2, world16.booths.count { it.zone == WorldZone.EARTH })
        assertEquals(0, world16.booths.count { it.zone == WorldZone.HELL })
        assertEquals(14, world16.booths.count { it.zone == WorldZone.HEAVEN })

        // Zona Stringstar/Hell tetap 240 tile, sementara Surga meluas menampung bilik tambahan & White Door tetap di offset Bumi.
        val hellWidth16 = world16.zoneBounds.hellEndTileX + 1
        val heavenWidth16 = world16.tileMap.width - world16.zoneBounds.heavenStartTileX
        assertEquals(240, hellWidth16)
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
                    assertTrue(RealmLayout.GROUND_SURFACE_ROW - platformRow <= 2)
                } else {
                    val prevRow = (zoneBooths[i - 1].y / map.tileSize).toInt()
                    assertTrue(abs(platformRow - prevRow) <= 2, "Beda tinggi antar bilik > 2 ubin")
                }
            }
        }

        // Seluruh 25 platform Stringstar, Sky-Island & Fallen King Throne: 10 pulau padat 3-ubin & 15 one-way.
        assertEquals(25, world.hellBattlePlatforms.size)
        for (plat in world.hellBattlePlatforms) {
            val platRow = (plat.surfaceY / map.tileSize).toInt()
            val startTx = (plat.leftX / map.tileSize).toInt()
            val endTx = (plat.rightX / map.tileSize).toInt() - 1
            if (plat.isFloatingIsland) {
                assertEquals(3, plat.thicknessTiles, "Pulau langit Stringstar wajib setebal 3 tile")
                assertTrue(endTx - startTx + 1 >= 4, "Pulau langit section ${plat.sectionIndex} harus >= 4 tile")
                if (plat.sectionIndex >= 6) {
                    assertEquals(RealmLayout.SKY_ISLAND_ROW, platRow, "Sky-Island Deck harus di row 11")
                } else {
                    assertTrue(platRow in 19..23, "Pulau langit harus di row 19..23, didapat $platRow")
                }
                for (tx in startTx..endTx) {
                    assertEquals(TileType.OBSIDIAN_TOP, map.tileAt(tx, platRow))
                    assertEquals(TileType.OBSIDIAN_BRICK, map.tileAt(tx, platRow + 1))
                    assertEquals(TileType.OBSIDIAN_BRICK, map.tileAt(tx, platRow + 2))
                }
            } else {
                assertEquals(1, plat.thicknessTiles, "Cantilever terakota wajib setebal 1 tile")
                assertTrue(endTx - startTx + 1 >= 2, "Cantilever section ${plat.sectionIndex} harus >= 2 tile")
                when {
                    plat.sectionIndex == 8 -> assertTrue(
                        platRow == RealmLayout.FALLEN_THRONE_FLOOR_ROW ||
                            platRow == RealmLayout.FALLEN_THRONE_LEDGE_ROW,
                        "Platform Section 8 harus di row 11 atau row 8, didapat $platRow"
                    )
                    plat.sectionIndex >= 6 -> assertEquals(
                        RealmLayout.SKY_ISLAND_ROW,
                        platRow,
                        "Jembatan Sky-Island harus di row 11"
                    )
                    else -> assertTrue(platRow in 21..26, "Cantilever terakota harus di row 21..26, didapat $platRow")
                }
                for (tx in startTx..endTx) {
                    assertEquals(TileType.ONE_WAY_HELL, map.tileAt(tx, platRow))
                }
            }
        }
    }

    @Test
    fun `hellGroundSurfaceYAt returns stepped hill row on terraces and ground row on meadow ignoring sky islands`() {
        val world = RealmLayout.build(agentCount = 5)
        val hillY = (RealmLayout.GROUND_SURFACE_ROW - 1) * RealmLayout.TILE_SIZE.toFloat()
        val groundY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // Bukit berundak row 27 di Sec 5..Sec 1 (termasuk tx 155 & tx 202 yang memiliki pulau langit di atasnya).
        for (tx in listOf(4, 48, 56, 98, 105, 124, 155, 202)) {
            val wx = tx * RealmLayout.TILE_SIZE + 16f
            assertEquals(
                hillY,
                world.hellGroundSurfaceYAt(wx),
                0.01f,
                "Stepped hill tx=$tx harus mengembalikan row 27 ($hillY)"
            )
        }

        // Padang rumput & lantai arena row 28 (termasuk tx 26 Reaper's Citadel, tx 76 Sanctum, tx 132 & 178 di bawah pulau langit).
        for (tx in listOf(26, 76, 132, 178, 224)) {
            val wx = tx * RealmLayout.TILE_SIZE + 16f
            assertEquals(
                groundY,
                world.hellGroundSurfaceYAt(wx),
                0.01f,
                "Meadow/arena tx=$tx harus mengembalikan row 28 ($groundY) tanpa terkecoh pulau langit/jembatan"
            )
        }
    }

    @Test
    fun `real player walks under dirt lock cleanly jumps onto it clears lava and reaches hell and heaven booths`() {
        val world = RealmLayout.build(agentCount = 5)
        val tuning = PlatformerTuning()
        val gRow = RealmLayout.GROUND_SURFACE_ROW
        val hillRow = gRow - 1
        val lockRow = gRow - 2
        val bridgeRow = RealmLayout.LOWER_BOOTH_ROW

        // 1. Pemain berjalan ke kanan & kiri melewati bawah Dirt Lock (gRow - 2) tanpa tersangkut.
        val walker = PlayerBody(posX = world.spawnX, posY = world.spawnY, grounded = true)
        repeat(30) {
            PlatformerPhysics.step(walker, InputState(right = true), world.tileMap, tuning)
        }
        assertTrue(walker.posX > world.spawnX + 48f, "Pemain harus leluasa berjalan di bawah Dirt Lock")

        // 2. Melompat tepat di bawah Dirt Lock (spawnX) tertahan oleh blok solid lockRow tanpa menembus.
        val ceilingTester = PlayerBody(posX = world.spawnX, posY = world.spawnY, grounded = true)
        for (t in 1..25) {
            PlatformerPhysics.step(
                body = ceilingTester,
                input = InputState(jumpPressed = (t == 1), jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            assertTrue(
                ceilingTester.posY - tuning.bodyHeight >= (lockRow + 1) * 32f - 0.5f,
                "Pemain tidak boleh menembus ke dalam blok Dirt Lock dari bawah (posY=${ceilingTester.posY})"
            )
        }

        // 3. Melompat dari samping ke atas blok solid Dirt Lock (lockRow).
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
                abs(lockJumper.posY - lockRow * 32f) < 0.5f &&
                abs(lockJumper.posX - world.spawnX) <= 18f
            ) {
                landedOnDirtLock = true
                break
            }
        }
        assertTrue(landedOnDirtLock, "Pemain harus bisa melompat & memijak blok solid Dirt Lock di row $lockRow")

        // 4. Melompati sungai alang-alang koral Stringstar 2 ubin (tx 237..238) menuju padang rumput kiri.
        val lavaRunner = PlayerBody(
            posX = (world.lavaStartTileX + 2) * 32f + 16f,
            posY = gRow * 32f,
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
                lavaRunner.posY > gRow * 32f
            ) {
                dippedIntoLava = true
            }
        }
        assertFalse(dippedIntoLava, "Pemain tidak boleh terperosok ke dalam sungai alang-alang koral saat melompat")
        assertTrue(lavaRunner.posX < world.lavaStartTileX * 32f, "Pemain harus mendarat di sisi kiri sungai alang-alang")
        assertTrue(lavaRunner.grounded && lavaRunner.posY <= gRow * 32f)

        // 5. Melompat/naik dari padang rumput row 28 ke bukit berundak Starlit Meadow row 27 (tx 197..210).
        val hillClimber = PlayerBody(posX = 212f * 32f + 16f, posY = gRow * 32f, grounded = true)
        var reachedHilltop = false
        for (t in 1..90) {
            val shouldJump = hillClimber.grounded && hillClimber.posX <= 211.6f * 32f
            PlatformerPhysics.step(
                body = hillClimber,
                input = InputState(left = true, jumpPressed = shouldJump, jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (hillClimber.grounded &&
                abs(hillClimber.posY - hillRow * 32f) < 0.5f &&
                hillClimber.posX in (197f * 32f)..(211f * 32f)
            ) {
                reachedHilltop = true
                break
            }
        }
        assertTrue(reachedHilltop, "Pemain harus bisa naik ke puncak bukit berundak Starlit Meadow row $hillRow")

        // 6. Menyeberangi Twilight Bridge (row 26, tx 106..123) di atas lembah alang-alang tx 107..122 tanpa jatuh.
        val bridgeCrosser = PlayerBody(posX = 124f * 32f + 16f, posY = hillRow * 32f, grounded = true)
        var fellIntoValley = false
        var crossedBridge = false
        for (t in 1..260) {
            PlatformerPhysics.step(
                body = bridgeCrosser,
                input = InputState(left = true, jumpPressed = (t == 1), jumpHeld = (t <= 15)),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (bridgeCrosser.posX in (RealmLayout.TWILIGHT_REED_START_TX * 32f)..((RealmLayout.TWILIGHT_REED_END_TX + 1) * 32f) &&
                bridgeCrosser.posY > hillRow * 32f
            ) {
                fellIntoValley = true
            }
            if (bridgeCrosser.grounded &&
                abs(bridgeCrosser.posY - bridgeRow * 32f) < 0.5f &&
                bridgeCrosser.posX <= (RealmLayout.TWILIGHT_BRIDGE_START_TX + 1) * 32f
            ) {
                crossedBridge = true
                break
            }
        }
        assertFalse(fellIntoValley, "Pemain tidak boleh jatuh ke lembah alang-alang saat menyeberangi Twilight Bridge")
        assertTrue(crossedBridge, "Pemain harus mampu menyeberangi Twilight Bridge row $bridgeRow sampai sisi barat")

        // 7. Memanjat tangga terakota cantilever -> Pulau Langit (Sky-Island) di Section 1 & Section 2.
        val sec1Ledge25 = world.hellBattlePlatforms.first {
            it.sectionIndex == 1 && !it.isFloatingIsland && abs(it.surfaceY - 25f * 32f) < 0.5f
        }
        val sec1Ledge23 = world.hellBattlePlatforms.first {
            it.sectionIndex == 1 && !it.isFloatingIsland && abs(it.surfaceY - 23f * 32f) < 0.5f
        }
        val sec1SkyIsland = world.hellBattlePlatforms.first {
            it.sectionIndex == 1 && it.isFloatingIsland
        }
        val skyClimber = PlayerBody(posX = sec1Ledge25.rightX + 20f, posY = gRow * 32f, grounded = true)
        var reachedLedge25 = false
        var reachedLedge23 = false
        var reachedSec1Island = false
        for (t in 1..260) {
            val wantJump = skyClimber.grounded
            val moveLeft = skyClimber.posX > (sec1SkyIsland.leftX + sec1SkyIsland.rightX) * 0.5f
            PlatformerPhysics.step(
                body = skyClimber,
                input = InputState(left = moveLeft, jumpPressed = wantJump, jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (skyClimber.grounded && abs(skyClimber.posY - sec1Ledge25.surfaceY) < 0.5f) {
                reachedLedge25 = true
            }
            if (skyClimber.grounded && abs(skyClimber.posY - sec1Ledge23.surfaceY) < 0.5f) {
                reachedLedge23 = true
            }
            if (skyClimber.grounded &&
                abs(skyClimber.posY - sec1SkyIsland.surfaceY) < 0.5f &&
                skyClimber.posX in sec1SkyIsland.leftX..sec1SkyIsland.rightX
            ) {
                reachedSec1Island = true
                break
            }
        }
        assertTrue(reachedLedge25 && reachedLedge23, "Pemain harus bisa memanjat cantilever terakota row 25 -> 23")
        assertTrue(reachedSec1Island, "Pemain harus dapat mencapai Pulau Langit Section 1 (row 21)")

        // Verifikasi 2 pulau canopy Sec 2 (West 129..136, East 174..181) terjangkau dari sayap terakotanya.
        val sec2WestIsland = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && it.isFloatingIsland && it.leftX < 135f * 32f
        }
        val sec2WestWing = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && !it.isFloatingIsland && it.leftX < 129f * 32f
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
        assertTrue(reachedWestIsland, "Pemain harus dapat mencapai West Canopy Island (tx 129..136, row 22)")

        val sec2EastIsland = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && it.isFloatingIsland && it.leftX >= 174f * 32f
        }
        val sec2EastWing = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && !it.isFloatingIsland && it.leftX >= 182f * 32f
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
        assertTrue(reachedEastIsland, "Pemain harus dapat mencapai East Canopy Island (tx 174..181, row 22)")

        // 8. Section 5 Reaper's Citadel: teras berundak (tx 1..8 & tx 44..51 row 27) dan Sky-Island (tx 22..30 row 21) terjangkau!
        val sec5EastTerraceClimber = PlayerBody(posX = 42f * 32f + 16f, posY = gRow * 32f, grounded = true)
        var reachedSec5EastTerrace = false
        for (t in 1..90) {
            val jumpNow = sec5EastTerraceClimber.grounded && sec5EastTerraceClimber.posX >= 42.3f * 32f
            PlatformerPhysics.step(
                body = sec5EastTerraceClimber,
                input = InputState(right = true, jumpPressed = jumpNow, jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (sec5EastTerraceClimber.grounded &&
                abs(sec5EastTerraceClimber.posY - hillRow * 32f) < 0.5f &&
                sec5EastTerraceClimber.posX in (44f * 32f)..(52f * 32f)
            ) {
                reachedSec5EastTerrace = true
                break
            }
        }
        assertTrue(reachedSec5EastTerrace, "Pemain harus dapat mencapai teras timur Section 5 (tx 44..51, row $hillRow)")

        val sec5WestTerraceClimber = PlayerBody(posX = 10f * 32f + 16f, posY = gRow * 32f, grounded = true)
        var reachedSec5WestTerrace = false
        for (t in 1..90) {
            val jumpNow = sec5WestTerraceClimber.grounded && sec5WestTerraceClimber.posX <= 9.7f * 32f
            PlatformerPhysics.step(
                body = sec5WestTerraceClimber,
                input = InputState(left = true, jumpPressed = jumpNow, jumpHeld = true),
                tileMap = world.tileMap,
                tuning = tuning
            )
            if (sec5WestTerraceClimber.grounded &&
                abs(sec5WestTerraceClimber.posY - hillRow * 32f) < 0.5f &&
                sec5WestTerraceClimber.posX in (1f * 32f)..(9f * 32f)
            ) {
                reachedSec5WestTerrace = true
                break
            }
        }
        assertTrue(reachedSec5WestTerrace, "Pemain harus dapat mencapai teras barat Section 5 (tx 1..8, row $hillRow)")

        val sec5RightLedge = world.hellBattlePlatforms.first {
            it.sectionIndex == 5 && !it.isFloatingIsland && it.leftX > 30f * 32f
        }
        val sec5SkyIsland = world.hellBattlePlatforms.first {
            it.sectionIndex == 5 && it.isFloatingIsland
        }
        val sec5LedgeClimber = PlayerBody(
            posX = 44f * 32f + 16f,
            posY = hillRow * 32f,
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
        assertTrue(reachedSec5Ledge, "Pemain harus dapat melompat ke cantilever Section 5 (row 25)")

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
        assertTrue(reachedSec5Island, "Pemain harus dapat mencapai Sky-Island Section 5 (tx 22..30, row 21)")

        val earthBooth = world.booths[0]
        val earthClimber = PlayerBody(posX = earthBooth.doorX - 48f, posY = gRow * 32f, grounded = true)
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
        val heavenClimber = PlayerBody(posX = heavenBooth.doorX - 48f, posY = gRow * 32f, grounded = true)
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
        val gRow = RealmLayout.GROUND_SURFACE_ROW
        for (row in (gRow - 4) until gRow) {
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
                for (row in (RealmLayout.GROUND_SURFACE_ROW - 3)..(RealmLayout.GROUND_SURFACE_ROW - 2)) {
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

        // Semua pohon tetap di dalam Neraka/Stringstar (sebelum lava gerbang Bumi), tidak saling menimpa,
        // dan tidak menabrak menara panjat (tx 194..195) atau pulau langit rendah.
        val allTrees = (
            StringstarBiomeRenderer.TREE_BIG_TILE_XS.toList() + StringstarBiomeRenderer.TREE_SMALL_TILE_XS.toList()
            ).sorted()
        assertTrue(allTrees.first() - 1 >= 1)
        assertTrue(allTrees.last() + 1 < world.lavaStartTileX)
        for (i in 1 until allTrees.size) {
            assertTrue(allTrees[i] - allTrees[i - 1] >= 3, "Pohon ${allTrees[i - 1]} dan ${allTrees[i]} terlalu rapat")
        }
        for (tx in StringstarBiomeRenderer.TREE_BIG_TILE_XS) {
            assertFalse(
                tx in (RealmLayout.SKY_CLIMB_WALL_LEFT_TX - 2)..(RealmLayout.SKY_CLIMB_WALL_RIGHT_TX + 2),
                "tree_big tx=$tx menabrak menara tebing panjat"
            )
        }
        for (tx in StringstarBiomeRenderer.TREE_SMALL_TILE_XS) {
            assertFalse(
                tx in RealmLayout.SKY_CLIMB_WALL_LEFT_TX..RealmLayout.SKY_CLIMB_WALL_RIGHT_TX,
                "tree_small tx=$tx menabrak menara tebing panjat"
            )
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
        assertEquals(21f * RealmLayout.TILE_SIZE - 8f, StringstarBiomeRenderer.FLYING_OBELISK_WORLD_Y, 0.01f)
        assertTrue(StringstarBiomeRenderer.FLYING_OBELISK_WORLD_Y <= 21f * RealmLayout.TILE_SIZE)
        assertEquals(21f * RealmLayout.TILE_SIZE, skyIsland.surfaceY, 0.01f)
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
        val skyRow = RealmLayout.SKY_ISLAND_ROW

        // Menara tebing panjat (tx 194..195, row 12..22) solid OBSIDIAN_BRICK dengan gerbang bawah terbuka (row 23..27).
        for (tx in RealmLayout.SKY_CLIMB_WALL_LEFT_TX..RealmLayout.SKY_CLIMB_WALL_RIGHT_TX) {
            for (row in (RealmLayout.SKY_CLIMB_WALL_TOP_ROW + 1)..RealmLayout.SKY_CLIMB_WALL_BOTTOM_ROW) {
                assertEquals(TileType.OBSIDIAN_BRICK, map.tileAt(tx, row))
                assertTrue(map.isSolid(tx, row))
            }
            for (row in (RealmLayout.SKY_CLIMB_WALL_BOTTOM_ROW + 1) until RealmLayout.GROUND_SURFACE_ROW) {
                assertEquals(TileType.AIR, map.tileAt(tx, row))
                assertFalse(map.isSolid(tx, row))
            }
        }

        // Verifikasi 3 deck & 2 jembatan di row 11.
        val deckA = world.hellBattlePlatforms.first {
            it.sectionIndex == 6 && it.isFloatingIsland && it.rightX > 190f * tile
        }
        val deckB = world.hellBattlePlatforms.first {
            it.sectionIndex == 6 && it.isFloatingIsland && it.leftX < 110f * tile
        }
        val deckC = world.hellBattlePlatforms.single { it.sectionIndex == 7 && it.isFloatingIsland }
        assertEquals(152f * tile, deckA.leftX, 0.01f)
        assertEquals(196f * tile, deckA.rightX, 0.01f)
        assertEquals(106f * tile, deckB.leftX, 0.01f)
        assertEquals(145f * tile, deckB.rightX, 0.01f)
        assertEquals(42f * tile, deckC.leftX, 0.01f)
        assertEquals(98f * tile, deckC.rightX, 0.01f)

        // 1. Non-Knight (`canWallClimb = false`) dari Pulau Langit Sec 1 (tx 198, row 21) tertahan & gagal ke Deck A.
        val nonKnight = PlayerBody(posX = 198f * tile + 16f, posY = 21f * tile, grounded = true)
        var blocked = false
        var nonKnightReachedDeckA = false
        repeat(200) {
            PlatformerPhysics.step(
                body = nonKnight,
                input = InputState(left = true, jumpPressed = (it == 0), jumpHeld = true),
                tileMap = map,
                tuning = tuning,
                canWallClimb = false
            )
            if (nonKnight.blockedClimbWallThisTick) blocked = true
            if (nonKnight.grounded && abs(nonKnight.posY - skyRow * tile) < 0.5f) nonKnightReachedDeckA = true
        }
        assertTrue(blocked, "Non-Knight must trigger blockedClimbWallThisTick on the climb wall")
        assertFalse(nonKnightReachedDeckA, "Non-Knight must NOT climb onto Sky-Island Deck A (row $skyRow)")

        // 2. Hell Knight (`canWallClimb = true`) dari tx 198, row 21 memanjat bersih ke Deck A (y = 11*32f).
        val knight = PlayerBody(posX = 198f * tile + 16f, posY = 21f * tile, grounded = true)
        var sawClimb = false
        var knightLandedDeckA = false
        repeat(220) {
            PlatformerPhysics.step(
                body = knight,
                input = InputState(left = true, jumpPressed = (it == 0), jumpHeld = true),
                tileMap = map,
                tuning = tuning,
                canWallClimb = true
            )
            if (knight.isWallClimbing) sawClimb = true
            if (knight.grounded &&
                abs(knight.posY - skyRow * tile) < 0.01f &&
                knight.posX in deckA.leftX..deckA.rightX
            ) {
                knightLandedDeckA = true
                return@repeat
            }
        }
        assertTrue(sawClimb, "Knight must enter isWallClimbing while ascending tx 195")
        assertTrue(knightLandedDeckA, "Knight must land solidly on Sky-Island Deck A (row $skyRow)")

        // 3. Wall-slide menahan kecepatan jatuh vy <= 56f & wall-jump menyetel justWallJumped = true.
        val slider = PlayerBody(posX = 196f * tile + 10.5f, posY = 16f * tile, vy = 200f, grounded = false)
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

        val wallJumper = PlayerBody(posX = 196f * tile + 10.5f, posY = 16f * tile, vy = 40f, grounded = false)
        PlatformerPhysics.step(
            body = wallJumper,
            input = InputState(left = false, jumpPressed = true, jumpHeld = true),
            tileMap = map,
            tuning = tuning,
            canWallClimb = true
        )
        assertTrue(wallJumper.justWallJumped, "Wall-jump must set justWallJumped = true")
        assertTrue(wallJumper.vx > 0f && wallJumper.facingRight, "Wall-jump off right edge of tx 195 must launch right")
    }

    @Test
    fun `player body exposes justAirJumped and justTurnedAround cues for hero animations`() {
        val world = RealmLayout.build(agentCount = 5)
        val map = world.tileMap
        val tuning = PlatformerTuning()

        // 1. Air jump sets justAirJumped = true alongside justDoubleJumped
        //    (use open sky away from WORLD_LOCK at spawnX).
        val jumper = PlayerBody(posX = world.spawnX + 64f, posY = world.spawnY, grounded = true)
        PlatformerPhysics.step(jumper, InputState(jumpPressed = true, jumpHeld = true), map, tuning)
        assertFalse(jumper.justAirJumped, "Initial ground jump must not set justAirJumped")
        repeat(8) {
            PlatformerPhysics.step(jumper, InputState(jumpHeld = true), map, tuning)
        }
        assertFalse(jumper.grounded, "Player must remain airborne in open sky before double jump")
        PlatformerPhysics.step(jumper, InputState(jumpPressed = true, jumpHeld = true), map, tuning)
        assertTrue(jumper.justDoubleJumped, "Second jump in mid-air must set justDoubleJumped")
        assertTrue(jumper.justAirJumped, "Second jump in mid-air must set justAirJumped")

        // 2. Grounded running reversal sets justTurnedAround = true for turn-around animation.
        val runner = PlayerBody(posX = world.spawnX, posY = world.spawnY, grounded = true)
        repeat(20) {
            PlatformerPhysics.step(runner, InputState(right = true), map, tuning)
        }
        assertTrue(runner.vx >= 28f && runner.facingRight)
        PlatformerPhysics.step(runner, InputState(left = true), map, tuning)
        assertTrue(runner.justTurnedAround, "Reversing direction while running on ground must trigger justTurnedAround")
    }

    @Test
    fun `fallen king throne chamber sits in section 8 with zero bg walls vertical clearance and reachable ledges`() {
        val world = RealmLayout.build(agentCount = 5)
        val map = world.tileMap
        val tile = RealmLayout.TILE_SIZE.toFloat()
        val tuning = PlatformerTuning()

        assertEquals(2, RealmLayout.FALLEN_THRONE_START_TX)
        assertEquals(36, RealmLayout.FALLEN_THRONE_END_TX)
        assertEquals(11, RealmLayout.FALLEN_THRONE_FLOOR_ROW)
        assertEquals(8, RealmLayout.FALLEN_THRONE_LEDGE_ROW)
        assertEquals(5, RealmLayout.FALLEN_THRONE_PORTAL_ENTRY_TX)
        assertEquals(33, RealmLayout.FALLEN_THRONE_PORTAL_EXIT_TX)

        assertEquals(2f * tile, world.fallenThroneLeftX, 0.01f)
        assertEquals(37f * tile, world.fallenThroneRightX, 0.01f)
        assertEquals(1_120f, world.fallenThroneRightX - world.fallenThroneLeftX, 0.01f)
        assertEquals(11f * tile, world.fallenThroneFloorY, 0.01f)
        assertEquals(5f * tile + 16f, world.fallenThronePortalEntryX, 0.01f)
        assertEquals(33f * tile + 16f, world.fallenThronePortalExitX, 0.01f)
        assertEquals(11f * tile, world.fallenThronePortalExitY, 0.01f)

        val sec8 = world.hellBattlePlatforms.filter { it.sectionIndex == 8 }
        assertEquals(4, sec8.size)
        val mainFloor = sec8.single { it.isFloatingIsland }
        assertEquals(2f * tile, mainFloor.leftX, 0.01f)
        assertEquals(37f * tile, mainFloor.rightX, 0.01f)
        assertEquals(11f * tile, mainFloor.surfaceY, 0.01f)
        assertEquals(3, mainFloor.thicknessTiles)

        val bridge = sec8.single { !it.isFloatingIsland && it.surfaceY == 11f * tile }
        assertEquals(38f * tile, bridge.leftX, 0.01f)
        assertEquals(41f * tile, bridge.rightX, 0.01f)

        val balconies = sec8.filter { !it.isFloatingIsland && it.surfaceY == 8f * tile }.sortedBy { it.leftX }
        assertEquals(2, balconies.size)
        assertEquals(6f * tile, balconies[0].leftX, 0.01f)
        assertEquals(11f * tile, balconies[0].rightX, 0.01f)
        assertEquals(28f * tile, balconies[1].leftX, 0.01f)
        assertEquals(33f * tile, balconies[1].rightX, 0.01f)

        for (tx in 2..40) {
            for (ty in 0..14) {
                assertNotEqualsBgWall(map.bgTileAt(tx, ty), tx, ty)
            }
        }

        val throneBraziers = world.torches.filter {
            it.zone == WorldZone.HELL && it.isBrazier && abs(it.y - (11f * tile - 20f)) < 0.01f
        }.map { ((it.x - 16f) / tile).toInt() }.sorted()
        assertEquals(listOf(6, 14, 24, 32), throneBraziers)

        // Jarak vertikal aman di atas Pulau Langit Section 5 (tx 22..30, row 21): 7 baris kosong penuh (row 14..20).
        for (tx in 22..30) {
            for (row in 14..20) {
                assertEquals(
                    TileType.AIR,
                    map.tileAt(tx, row),
                    "Baris kosong antara lantai Tahta (row 13) & Pulau Sec 5 (row 21) harus AIR di ($tx, $row)"
                )
            }
        }

        // Section 8 tidak mengacaukan hellGroundSurfaceYAt di dasar Reaper's Citadel.
        assertEquals(27f * tile, world.hellGroundSurfaceYAt(5f * tile + 16f), 0.01f)
        assertEquals(28f * tile, world.hellGroundSurfaceYAt(26f * tile + 16f), 0.01f)

        // Jangkar portal menempel persis di atas ubin solid dengan ruang udara tepat di atasnya.
        val entryTx = (world.fallenThronePortalEntryX / tile).toInt()
        val entryRow = (world.fallenThronePortalEntryY / tile).toInt()
        assertEquals(world.hellGroundSurfaceYAt(world.fallenThronePortalEntryX), world.fallenThronePortalEntryY, 0.01f)
        assertEquals(27, entryRow)
        assertEquals(TileType.OBSIDIAN_TOP, map.tileAt(entryTx, entryRow))
        assertTrue(map.isSolid(entryTx, entryRow))
        assertEquals(TileType.AIR, map.tileAt(entryTx, entryRow - 1))

        val exitTx = (world.fallenThronePortalExitX / tile).toInt()
        val exitRow = (world.fallenThronePortalExitY / tile).toInt()
        assertTrue(world.fallenThronePortalExitX in world.fallenThroneLeftX..world.fallenThroneRightX)
        assertEquals(11, exitRow)
        assertEquals(TileType.OBSIDIAN_TOP, map.tileAt(exitTx, exitRow))
        assertTrue(map.isSolid(exitTx, exitRow))
        assertEquals(TileType.AIR, map.tileAt(exitTx, exitRow - 1))

        // Keterjangkauan fisika 1: menyeberang dari Frost Citadel (tx 43, row 11) menuju Ruang Tahta (tx 35, row 11).
        val crosser = PlayerBody(posX = 43f * tile + 16f, posY = 11f * tile, grounded = true)
        var reachedThrone = false
        for (t in 1..220) {
            val jumpNearEdge = crosser.grounded && (
                crosser.posX in (41.8f * tile)..(42.9f * tile) ||
                    crosser.posX in (37.8f * tile)..(38.9f * tile)
                )
            PlatformerPhysics.step(
                body = crosser,
                input = InputState(
                    left = true,
                    jumpPressed = jumpNearEdge,
                    jumpHeld = jumpNearEdge || !crosser.grounded
                ),
                tileMap = map,
                tuning = tuning
            )
            if (crosser.grounded &&
                abs(crosser.posY - 11f * tile) < 0.5f &&
                crosser.posX <= 35.5f * tile
            ) {
                reachedThrone = true
                break
            }
        }
        assertTrue(reachedThrone, "Pemain harus bisa menyeberang dari Frost Citadel ke Ruang Tahta (tx 35, row 11)")

        // Keterjangkauan fisika 2: melompat naik ke balkon kiri (tx 6..10, row 8) & balkon kanan (tx 28..32, row 8).
        fun canReachBalcony(startTx: Float, target: ClosedFloatingPointRange<Float>): Boolean {
            val climber = PlayerBody(posX = startTx * tile + 16f, posY = 11f * tile, grounded = true)
            val targetCenterX = (target.start + target.endInclusive) * 0.5f
            var usedDoubleJump = false
            for (t in 1..120) {
                val wantDouble = !usedDoubleJump && !climber.grounded && climber.airJumpsRemaining > 0 &&
                    climber.vy >= -20f
                if (wantDouble) usedDoubleJump = true
                val deltaX = targetCenterX - climber.posX
                PlatformerPhysics.step(
                    body = climber,
                    input = InputState(
                        left = deltaX < -12f,
                        right = deltaX > 12f,
                        jumpPressed = (t == 1) || wantDouble,
                        jumpHeld = true
                    ),
                    tileMap = map,
                    tuning = tuning
                )
                if (climber.grounded &&
                    abs(climber.posY - 8f * tile) < 0.5f &&
                    climber.posX in target
                ) {
                    return true
                }
            }
            return false
        }
        assertTrue(
            canReachBalcony(startTx = 12f, target = (6f * tile)..(11f * tile)),
            "Pemain harus bisa naik ke balkon taktis kiri (tx 6..10, row 8)"
        )
        assertTrue(
            canReachBalcony(startTx = 26f, target = (28f * tile)..(33f * tile)),
            "Pemain harus bisa naik ke balkon taktis kanan (tx 28..32, row 8)"
        )
    }
}
