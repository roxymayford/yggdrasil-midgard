package com.roxymayford.roxterm.ui.world.physics

import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.input.InputState
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit fisika [SnowPhysicsController]: akumulasi tumpukan salju di luar gubuk & danau,
 * kompresi jejak kaki + pemadatan + perpindahan massa samping (gundukan pinggir), pelelehan,
 * serta integrasi hambatan lembut salju pada [PlatformerPhysics].
 */
class SnowPhysicsControllerTest {

    @Test
    fun `snow accumulates on open Earth ground while shelter interior and frozen lake stay strictly clear`() {
        val world = RealmLayout.build(agentCount = 4)
        val snow = SnowPhysicsController()
        snow.ensureInitialized(world)

        repeat(80) {
            snow.step(
                dtSec = 0.1f,
                world = world,
                activeSeason = WorldSeason.WINTER,
                snowstormIntensity = 0.6f,
                autoSeedOnWinterEnter = false
            )
        }

        assertTrue(snow.averageValidSnowDepthPx() > 4.5f, "Open Earth snowdrifts should build up during winter")
        assertEquals(0f, snow.sampleDepthAt(world.nestX), 0.001f, "Inside wooden shelter must stay dry")
        val lakeMidX = (world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f
        assertEquals(0f, snow.sampleDepthAt(lakeMidX), 0.001f, "Frozen lake has its own ice surface")
    }

    @Test
    fun `stepping on snow compresses depth, increases compaction, and displaces mass laterally into rims`() {
        val world = RealmLayout.build(agentCount = 4)
        val snow = SnowPhysicsController()
        val groundY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        snow.seedWinterBaseline(world, fraction = 0.90f)

        // Pilih titik terbuka jauh dari gubuk & danau dengan gumpalan salju cukup tebal.
        var centerCol = snow.worldXToColumn(world.spawnX + 160f)
        for (probe in (centerCol - 12)..(centerCol + 24)) {
            if (probe in 4 until snow.columnCount - 4 &&
                snow.validColumn[probe] &&
                snow.validColumn[probe + 3] &&
                snow.depthPx[probe] >= 4.5f
            ) {
                centerCol = probe
                break
            }
        }
        val sampleX = snow.columnCenterWorldX(centerCol)
        val beforeCenter = snow.depthPx[centerCol]
        val rightBermCol = centerCol + 3
        val beforeRightBerm = snow.depthPx[rightBermCol]

        assertTrue(beforeCenter >= 4.0f, "Expected deep snowdrift column >= 4.0 px, got $beforeCenter")

        val displaced = snow.applyFootprintCompression(
            worldX = sampleX,
            worldY = groundY,
            groundSurfaceWorldY = groundY,
            footHalfWidthWorld = 8f,
            velocityX = 120f,
            pressure = 0.85f
        )

        assertTrue(displaced > 1.0f, "Footprint should displace snow volume, got $displaced")
        assertTrue(snow.depthPx[centerCol] < beforeCenter - 1.2f, "Center of footprint must compress downward")
        assertTrue(snow.compaction[centerCol] > 0.35f, "Stepped snow must become compacted")
        assertTrue(snow.depthPx[rightBermCol] > beforeRightBerm, "Displaced snow must raise lateral rim")
    }

    @Test
    fun `landing creates deeper crater than light step and snow melts smoothly outside winter`() {
        val world = RealmLayout.build(agentCount = 4)
        val snow = SnowPhysicsController()
        val groundY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        snow.seedWinterBaseline(world, fraction = 1.0f)

        val impactX = world.spawnX + 200f
        val displacedLand = snow.applyLandingImpact(
            worldX = impactX,
            worldY = groundY,
            groundSurfaceWorldY = groundY,
            impactSpeed = 380f,
            velocityX = 0f
        )
        assertTrue(displacedLand > 2.5f)

        // Keluar dari musim dingin -> salju meleleh bersih ke 0.
        repeat(180) {
            snow.step(dtSec = 0.1f, world = world, activeSeason = WorldSeason.SPRING, snowstormIntensity = 0f)
        }
        assertEquals(0f, snow.maxSnowDepthPx(), 0.001f)
    }

    @Test
    fun `deep fresh snow applies gentle drag in PlatformerPhysics without breaking jump reach`() {
        val world = RealmLayout.build(agentCount = 4)
        val tuning = PlatformerTuning()
        val bodyClear = PlayerBody(posX = world.spawnX + 120f, posY = world.spawnY, grounded = true)
        val bodySnow = PlayerBody(posX = world.spawnX + 120f, posY = world.spawnY, grounded = true)
        val rightInput = InputState(right = true)

        repeat(45) {
            PlatformerPhysics.step(bodyClear, rightInput, world.tileMap, tuning, snowDragFactor = 0f)
            PlatformerPhysics.step(bodySnow, rightInput, world.tileMap, tuning, snowDragFactor = 1f)
        }
        assertTrue(bodySnow.vx > tuning.runSpeed * 0.80f, "Snow drag should remain gentle and playable")
        assertTrue(bodySnow.vx < bodyClear.vx - 8f, "Deep powder snow should slightly dampen top run speed")
    }
}
