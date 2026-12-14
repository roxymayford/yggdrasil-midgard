package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit fisika [RainPuddlePhysicsController] untuk genangan air hujan khusus EXTREME & MAX:
 * penempatan aman di luar Danau & Gubuk kayu, akumulasi hujan, penguapan, serta gelombang riak langkah & tetes hujan.
 */
class RainPuddlePhysicsTest {

    @Test
    fun `puddles form only on open Earth ground excluding lake and wooden nest shelter`() {
        val world = RealmLayout.build(agentCount = 6)
        val puddles = RainPuddlePhysicsController()
        puddles.ensureInitialized(world)

        assertTrue(puddles.puddleCount >= 4, "Expected several open Earth puddles, got ${puddles.puddleCount}")

        val shelterLeft = world.nestShelter.leftWallX
        val shelterRight = world.nestShelter.rightWallX
        for (i in 0 until puddles.puddleCount) {
            val left = puddles.puddleCenterX[i] - puddles.puddleHalfWidth[i]
            val right = puddles.puddleCenterX[i] + puddles.puddleHalfWidth[i]
            assertFalse(right >= world.lakeLeftWorldX && left <= world.lakeRightWorldX, "Puddle $i overlapped lake")
            assertFalse(right >= shelterLeft && left <= shelterRight, "Puddle $i overlapped wooden shelter interior")
        }
    }

    @Test
    fun `puddles accumulate during rain when enabled, evaporate when dry, and clear when disabled or winter`() {
        val world = RealmLayout.build(agentCount = 4)
        val puddles = RainPuddlePhysicsController()

        // Saat hujan aktif di EXTREME/MAX (enabled = true, musim Semi) -> genangan terisi.
        repeat(60) {
            puddles.step(
                dtSec = 0.1f,
                world = world,
                enabled = true,
                rainIntensity = 0.9f,
                activeSeason = WorldSeason.SPRING
            )
        }
        val wetPeak = puddles.maxWaterLevel()
        assertTrue(wetPeak > 0.45f, "Puddles should fill during heavy rain, got $wetPeak")

        // Hujan berhenti -> genangan menguap perlahan.
        repeat(80) {
            puddles.step(
                dtSec = 0.1f,
                world = world,
                enabled = true,
                rainIntensity = 0f,
                activeSeason = WorldSeason.SPRING
            )
        }
        assertTrue(puddles.maxWaterLevel() < wetPeak, "Puddles should evaporate once rain stops")

        // Saat dimatikan (bukan EXTREME/MAX) atau masuk Winter -> genangan mengering cepat sampai 0.
        repeat(40) {
            puddles.step(
                dtSec = 0.1f,
                world = world,
                enabled = false,
                rainIntensity = 0.9f,
                activeSeason = WorldSeason.SPRING
            )
        }
        assertEquals(0f, puddles.maxWaterLevel(), 0.001f)
    }

    @Test
    fun `raindrop impact, footsteps, and landing spawn expanding damped ripples`() {
        val world = RealmLayout.build(agentCount = 4)
        val puddles = RainPuddlePhysicsController()
        val groundY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        repeat(80) {
            puddles.step(0.1f, world, enabled = true, rainIntensity = 0.9f, activeSeason = WorldSeason.AUTUMN)
        }
        val targetX = puddles.puddleCenterX[0]

        puddles.onRaindropImpact(targetX)
        assertTrue(puddles.activeRippleCount() >= 1)

        val stepped = puddles.onEntityFootstep(
            worldX = targetX,
            worldY = groundY,
            groundSurfaceWorldY = groundY,
            moveSpeedAbs = 140f,
            isPlayer = true
        )
        assertTrue(stepped)

        val impactSplash = puddles.onEntityImpact(
            worldX = targetX,
            worldY = groundY,
            groundSurfaceWorldY = groundY,
            impactSpeed = 320f
        )
        assertTrue(impactSplash > 0.25f)

        val countBefore = puddles.activeRippleCount()
        assertTrue(countBefore >= 3)

        // Majukan waktu sedikit -> radius melebar dan amplitudo mengecil teredam.
        puddles.step(0.15f, world, enabled = true, rainIntensity = 0.9f, activeSeason = WorldSeason.AUTUMN)
        assertTrue(puddles.rippleRadiusWorld(0) > 2f)
        val midStrength = puddles.rippleCurrentStrength(0)
        puddles.step(0.25f, world, enabled = true, rainIntensity = 0.9f, activeSeason = WorldSeason.AUTUMN)
        assertTrue(puddles.rippleCurrentStrength(0) < midStrength)
    }

    @Test
    fun `concave basin soil stays damp longer than standing water and stepping out leaves wet footprints`() {
        val world = RealmLayout.build(agentCount = 4)
        val puddles = RainPuddlePhysicsController()
        val groundY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        repeat(70) {
            puddles.step(0.1f, world, enabled = true, rainIntensity = 0.85f, activeSeason = WorldSeason.SPRING)
        }
        val puddleX = puddles.puddleCenterX[0]

        // Melangkah masuk ke genangan -> sepatu menjadi basah.
        assertTrue(
            puddles.onEntityFootstep(
                worldX = puddleX,
                worldY = groundY,
                groundSurfaceWorldY = groundY,
                moveSpeedAbs = 130f,
                isPlayer = true
            )
        )
        assertTrue(puddles.playerWetBootsSec > 2.5f)

        // Melangkah keluar ke tanah kering (mis. dekat White Door yang selalu bebas genangan) -> jejak sepatu basah.
        val drySpotX = world.whiteDoorX
        assertFalse(
            puddles.onEntityFootstep(
                worldX = drySpotX,
                worldY = groundY,
                groundSurfaceWorldY = groundY,
                moveSpeedAbs = 130f,
                isPlayer = true
            )
        )
        assertTrue(puddles.activeWetPrintCount() >= 1, "Stepping out of puddle should leave wet footprint")

        // Hujan berhenti -> air menguap lebih cepat daripada cincin tanah lembap.
        repeat(160) {
            puddles.step(0.1f, world, enabled = true, rainIntensity = 0f, activeSeason = WorldSeason.SPRING)
        }
        assertTrue(
            puddles.maxSoilWetness() >= puddles.maxWaterLevel(),
            "Damp soil ring should linger at least as long as standing puddle water"
        )
    }
}
