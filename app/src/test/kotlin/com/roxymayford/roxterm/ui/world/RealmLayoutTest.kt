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
    fun `base build creates 75x24 three-zone open-air world with centered white door and solid dirt lock`() {
        val world = RealmLayout.build(agentCount = 5)
        val map = world.tileMap
        val bounds = world.zoneBounds

        assertEquals(75, map.width)
        assertEquals(24, map.height)
        assertEquals(32, map.tileSize)
        assertEquals(2400f, map.worldWidthPx)
        assertEquals(768f, map.worldHeightPx)
        assertEquals(5, world.booths.size)

        // Zona Bumi berada tepat di tengah (radius ±4 = 9 tile: tx 33..41) dengan center tx = 37.
        assertEquals(37, bounds.centerTileX)
        assertEquals(32, bounds.hellEndTileX)
        assertEquals(42, bounds.heavenStartTileX)
        assertEquals(WorldZone.HELL, bounds.zoneAtTile(32))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(33))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(37))
        assertEquals(WorldZone.EARTH, bounds.zoneAtTile(41))
        assertEquals(WorldZone.HEAVEN, bounds.zoneAtTile(42))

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

        // Tanah Bumi ±4 blok memiliki grass_top di row 20 dan dirt di row 21, dikelilingi bedrock row 22..23.
        for (offset in -RealmLayout.EARTH_RADIUS_TILES..RealmLayout.EARTH_RADIUS_TILES) {
            val tx = centerTx + offset
            assertEquals(TileType.DIRT, map.tileAt(tx, 21))
            if (offset != 0) {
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

        // Bilik ganjil (index 0,2,4) masuk Neraka; bilik genap (index 1,3) masuk Surga.
        assertEquals(WorldZone.HELL, world.booths[0].zone)
        assertEquals(WorldZone.HEAVEN, world.booths[1].zone)
        assertEquals(WorldZone.HELL, world.booths[2].zone)
        assertEquals(WorldZone.HEAVEN, world.booths[3].zone)
        assertEquals(WorldZone.HELL, world.booths[4].zone)
        assertTrue(world.torches.any { it.zone == WorldZone.HELL })
        assertTrue(world.torches.any { it.zone == WorldZone.HEAVEN })
    }

    @Test
    fun `world expands symmetrically across hell and heaven beyond six agents without overlapping booths`() {
        val world8 = RealmLayout.build(agentCount = 8)
        assertEquals(95, world8.tileMap.width)
        assertEquals(8, world8.booths.size)
        assertEquals(4, world8.booths.count { it.zone == WorldZone.HELL })
        assertEquals(4, world8.booths.count { it.zone == WorldZone.HEAVEN })

        val world10 = RealmLayout.build(agentCount = 10)
        assertEquals(115, world10.tileMap.width)
        assertEquals(10, world10.booths.size)

        // Bumi tetap berpusat tepat di tengah peta.
        assertEquals(world10.tileMap.width / 2, world10.zoneBounds.centerTileX)

        val byZone = world10.booths.groupBy { it.zone }
        for ((zone, zoneBooths) in byZone) {
            val sorted = zoneBooths.sortedBy { it.x }
            for (i in sorted.indices) {
                val b = sorted[i]
                assertTrue(b.doorX > 32f && b.x < world10.tileMap.worldWidthPx - 32f)
                assertTrue(b.doorX < b.signX && b.signX < b.x, "Urutan properti bilik $zone tidak valid")
                if (i > 0) {
                    val prev = sorted[i - 1]
                    assertTrue(b.doorX - prev.x >= 5f * 32f, "Bilik $zone terlalu berdekatan")
                }
            }
        }
    }

    @Test
    fun `every booth has flat one-way floor at least 5 tiles wide and reachable step heights`() {
        val world = RealmLayout.build(agentCount = 8)
        val map = world.tileMap

        for (zone in listOf(WorldZone.HELL, WorldZone.HEAVEN)) {
            val expectedTile = if (zone == WorldZone.HELL) TileType.ONE_WAY_HELL else TileType.ONE_WAY_CLOUD
            val zoneBooths = world.booths.filter { it.zone == zone }.sortedBy { it.slotIndex }
            for (i in zoneBooths.indices) {
                val booth = zoneBooths[i]
                val platformRow = (booth.y / map.tileSize).toInt()
                val centerTx = (booth.signX / map.tileSize).toInt()
                var contiguous = 0
                for (tx in (centerTx - 4)..(centerTx + 6)) {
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

        // 4. Melompati kolam lava Neraka 2 ubin menuju lantai obsidian & bilik Neraka 0.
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

        // 5. Dari tanah Surga dekat bilik 1 (Heaven slot 0), melompat naik ke platform one-way awan (row 18).
        val heavenBooth = world.booths[1]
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
    fun `places royal butler on open earth ground right beside white door`() {
        val world = RealmLayout.build()
        assertEquals(world.spawnX + 2f * RealmLayout.TILE_SIZE, world.butlerX)
        assertEquals(world.spawnY, world.butlerY)
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.butlerX))

        val butlerTileX = (world.butlerX / RealmLayout.TILE_SIZE).toInt()
        assertEquals(TileType.GRASS_TOP, world.tileMap.tileAt(butlerTileX, RealmLayout.GROUND_SURFACE_ROW))
        val propAboveFeet = world.tileMap.tileAt(butlerTileX, RealmLayout.GROUND_SURFACE_ROW - 1)
        assertFalse(propAboveFeet == TileType.FLOWER)
        assertFalse(propAboveFeet == TileType.BUSH)
    }

    @Test
    fun `places yggdrasil world tree cleanly on earth ground left of white door`() {
        val world = RealmLayout.build()
        assertEquals(world.spawnX - 3f * RealmLayout.TILE_SIZE, world.yggdrasilX)
        assertEquals(world.spawnY, world.yggdrasilY)
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.yggdrasilX))

        val centerTileX = world.zoneBounds.centerTileX
        val yggTileX = (world.yggdrasilX / RealmLayout.TILE_SIZE).toInt()
        assertEquals(centerTileX - 3, yggTileX)
        // Ruang 3 ubin di sisi kiri White Door bebas dekorasi agar akar 64x96 Yggdrasil tampil bersih.
        for (tx in (yggTileX - 1)..(yggTileX + 1)) {
            assertEquals(TileType.GRASS_TOP, world.tileMap.tileAt(tx, RealmLayout.GROUND_SURFACE_ROW))
            assertEquals(TileType.AIR, world.tileMap.tileAt(tx, RealmLayout.GROUND_SURFACE_ROW - 1))
        }
        assertTrue(world.yggdrasilX < world.whiteDoorX)
        assertTrue(world.whiteDoorX < world.butlerX)
    }
}
