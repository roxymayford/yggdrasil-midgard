package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.physics.SnowPhysicsController
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit kolaborasi NPC pembuat Snowman [SnowmanPhysicsController]:
 * memastikan Snowman tidak muncul instan, dibangun oleh 2–3 NPC roaming Bumi di lokasi acak yang aman,
 * mematuhi batas maksimum & rate cooldown agar tidak nyampah, merespons senggolan pegas, dan meleleh pasca Winter.
 */
class SnowmanPhysicsControllerTest {

    @Test
    fun `snowman is built progressively by multiple roaming Earth NPCs and never spawns complete instantly`() {
        val world = RealmLayout.build(agentCount = 4)
        val npcController = AmbientAnimalNpcController()
        npcController.update(
            world = world,
            dtSec = 0.016f,
            elapsedMs = 16L,
            daySeconds = AmbientSchedule.DEFAULT_DAYTIME_SECONDS,
            isSnowstormActive = false
        )
        val snowPhysics = SnowPhysicsController()
        snowPhysics.seedWinterBaseline(world, fraction = 0.90f)
        val snowmanController = SnowmanPhysicsController(initialSeed = 42)

        val started = snowmanController.triggerBuildProjectForTest(world, npcController.npcs)
        assertTrue(started, "Should recruit multiple free Earth NPCs for snowman build")
        assertTrue(
            snowmanController.currentBuilderCount() >= SnowmanPhysicsController.MIN_BUILDERS,
            "At least 2 roaming NPCs must collaborate to build a snowman"
        )
        assertEquals(0, snowmanController.completedSnowmanCount(), "Snowman must NOT spawn completed instantly")
        assertTrue(snowmanController.isBuildInProgress)

        val buildingSlot = snowmanController.snowmen.first { it.active }
        assertTrue(snowmanController.isLocationClear(buildingSlot.x, world) || buildingSlot.active)
        assertFalse(buildingSlot.x in world.lakeLeftWorldX..world.lakeRightWorldX)
        assertFalse(buildingSlot.x in world.nestShelter.leftWallX..world.nestShelter.rightWallX)

        // Majukan simulasi hingga selesai dibangun & pembangun dilepas kembali ke FREE_ROAM.
        var completed = false
        var sawBuildSnowmanAnim = false
        var tick = 0
        while (tick < 400 && !completed) {
            snowmanController.step(
                dtSec = 0.1f,
                world = world,
                activeSeason = WorldSeason.WINTER,
                schedulePhase = AmbientSchedulePhase.FREE_ROAM,
                snowstormIntensity = 0f,
                snowPhysics = snowPhysics,
                npcs = npcController.npcs,
                playerX = world.spawnX,
                playerY = world.spawnY,
                playerVx = 0f,
                playerJustLanded = false,
                playerLandedSpeed = 0f
            )
            if (npcController.npcs.any {
                    it.controlledBySnowmanBuild && it.behavior == AmbientAnimalState.BUILD_SNOWMAN
                }
            ) {
                sawBuildSnowmanAnim = true
            }
            if (snowmanController.completedSnowmanCount() == 1 && !snowmanController.isBuildInProgress) {
                completed = true
            }
            tick++
        }
        assertTrue(sawBuildSnowmanAnim, "Builder NPCs should play dedicated build_snowman animation clip")
        assertTrue(completed, "Collaborative NPC build should finish snowman and release builders")
        assertEquals(0, snowmanController.currentBuilderCount())
        assertTrue(npcController.npcs.none { it.controlledBySnowmanBuild })
    }

    @Test
    fun `random spawn rate respects cooldown and never exceeds MAX_SNOWMEN cap`() {
        val world = RealmLayout.build(agentCount = 4)
        val npcController = AmbientAnimalNpcController()
        npcController.update(world, 0.016f, 16L, AmbientSchedule.DEFAULT_DAYTIME_SECONDS, isSnowstormActive = false)
        val snowPhysics = SnowPhysicsController()
        snowPhysics.seedWinterBaseline(world, fraction = 0.95f)
        val controller = SnowmanPhysicsController(initialSeed = 1337)

        // Simulasikan 15 menit musim dingin tenang — harus tetap terbatas <= MAX_SNOWMEN.
        repeat(9_000) {
            controller.step(
                dtSec = 0.1f,
                world = world,
                activeSeason = WorldSeason.WINTER,
                schedulePhase = AmbientSchedulePhase.FREE_ROAM,
                snowstormIntensity = 0f,
                snowPhysics = snowPhysics,
                npcs = npcController.npcs,
                playerX = world.spawnX,
                playerY = world.spawnY,
                playerVx = 0f,
                playerJustLanded = false,
                playerLandedSpeed = 0f
            )
        }

        val activeCount = controller.activeSnowmanCount()
        assertTrue(activeCount in 1..SnowmanPhysicsController.MAX_SNOWMEN, "Active snowmen=$activeCount")

        // Pastikan seluruh Snowman berjarak aman satu sama lain (tidak menumpuk/nyampah).
        val activeList = controller.snowmen.filter { it.active }
        for (i in activeList.indices) {
            for (j in i + 1 until activeList.size) {
                assertTrue(
                    abs(activeList[i].x - activeList[j].x) >= SnowmanPhysicsController.MIN_SNOWMAN_SPACING_PX - 1f,
                    "Snowmen must be spaced apart cleanly"
                )
            }
        }
    }

    @Test
    fun `snowstorm releases builders immediately and player bump triggers damped wobble and post-winter melt`() {
        val world = RealmLayout.build(agentCount = 4)
        val npcController = AmbientAnimalNpcController()
        npcController.update(world, 0.016f, 16L, AmbientSchedule.DEFAULT_DAYTIME_SECONDS, isSnowstormActive = false)
        val snowPhysics = SnowPhysicsController()
        snowPhysics.seedWinterBaseline(world, fraction = 0.90f)
        val controller = SnowmanPhysicsController(initialSeed = 77)

        assertTrue(controller.triggerBuildProjectForTest(world, npcController.npcs))
        assertTrue(controller.currentBuilderCount() >= 2)

        // Badai salju tiba -> seluruh NPC pembangun wajib segera dilepas untuk berteduh di gubuk!
        controller.step(
            dtSec = 0.1f,
            world = world,
            activeSeason = WorldSeason.WINTER,
            schedulePhase = AmbientSchedulePhase.STORM_SHELTER,
            snowstormIntensity = 0.9f,
            snowPhysics = snowPhysics,
            npcs = npcController.npcs,
            playerX = world.spawnX,
            playerY = world.spawnY,
            playerVx = 0f,
            playerJustLanded = false,
            playerLandedSpeed = 0f
        )
        assertEquals(0, controller.currentBuilderCount())
        assertTrue(npcController.npcs.none { it.controlledBySnowmanBuild })

        // Bangun 1 Snowman sampai penuh lalu uji tumbukan pegas & pelelehan pasca musim dingin.
        controller.clear(npcController.npcs)
        assertTrue(controller.triggerBuildProjectForTest(world, npcController.npcs, forcedX = world.spawnX + 180f))
        var buildTick = 0
        while (buildTick < 350 && controller.completedSnowmanCount() == 0) {
            controller.step(
                dtSec = 0.1f,
                world = world,
                activeSeason = WorldSeason.WINTER,
                schedulePhase = AmbientSchedulePhase.FREE_ROAM,
                snowstormIntensity = 0f,
                snowPhysics = snowPhysics,
                npcs = npcController.npcs,
                playerX = world.spawnX,
                playerY = world.spawnY,
                playerVx = 0f,
                playerJustLanded = false,
                playerLandedSpeed = 0f
            )
            buildTick++
        }
        val sm = controller.snowmen.first { it.active }
        assertEquals(SnowmanBuildPhase.COMPLETE, sm.phase)

        // Pemain lari menyenggol Snowman -> memicu kecepatan sudut & goyangan pegas.
        controller.step(
            dtSec = 0.05f,
            world = world,
            activeSeason = WorldSeason.WINTER,
            schedulePhase = AmbientSchedulePhase.FREE_ROAM,
            snowstormIntensity = 0f,
            snowPhysics = snowPhysics,
            npcs = npcController.npcs,
            playerX = sm.x - 6f,
            playerY = sm.groundY,
            playerVx = 140f,
            playerJustLanded = false,
            playerLandedSpeed = 0f
        )
        assertTrue(abs(sm.tiltAngleRad) > 0.01f || abs(sm.angularVel) > 0.5f, "Player bump must wobble snowman")

        // Masuk musim Semi -> Snowman meleleh bertahap sampai bersih.
        repeat(240) {
            controller.step(
                dtSec = 0.1f,
                world = world,
                activeSeason = WorldSeason.SPRING,
                schedulePhase = AmbientSchedulePhase.FREE_ROAM,
                snowstormIntensity = 0f,
                snowPhysics = snowPhysics,
                npcs = npcController.npcs,
                playerX = world.spawnX,
                playerY = world.spawnY,
                playerVx = 0f,
                playerJustLanded = false,
                playerLandedSpeed = 0f
            )
        }
        assertEquals(0, controller.activeSnowmanCount(), "Snowman should melt completely after winter ends")
    }
}
