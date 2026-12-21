package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AmbientAnimalNpcControllerTest {

    @Test
    fun `spawns all five animal species safely within walkable bounds`() {
        val world = RealmLayout.build()
        val controller = AmbientAnimalNpcController()
        controller.ensureSynced(world)

        val ids = controller.npcs.map { it.spriteId }.toSet()
        assertEquals(setOf("bat_bot", "cat_bot", "dog_bot", "dragon_bot", "wild_dragon"), ids)

        val lavaLeftX = world.lavaStartTileX * RealmLayout.TILE_SIZE.toFloat()
        val lavaRightX = (world.lavaStartTileX + world.lavaWidthTiles) * RealmLayout.TILE_SIZE.toFloat()
        val lakeLeftX = world.lakeLeftWorldX
        val lakeRightX = world.lakeRightWorldX
        val hellEndX = world.zoneBounds.hellEndWorldX
        for (npc in controller.npcs) {
            assertTrue(npc.minX < npc.maxX)
            assertTrue(npc.x in npc.minX..npc.maxX)
            assertTrue(npc.minX >= hellEndX, "Animal ${npc.spriteId} minX (${npc.minX}) must be outside HELL ($hellEndX)")
            assertTrue(npc.maxX >= hellEndX, "Animal ${npc.spriteId} maxX (${npc.maxX}) must be outside HELL ($hellEndX)")
            assertTrue(npc.x >= hellEndX, "Animal ${npc.spriteId} initial x (${npc.x}) must be outside HELL ($hellEndX)")
            assertTrue(
                world.zoneBounds.zoneAtWorldX(npc.x) != WorldZone.HELL,
                "Zero ambient animal NPCs may spawn inside WorldZone.HELL"
            )
            if (!npc.isFlying) {
                assertEquals(world.spawnY, npc.baseY, 0.01f)
                val overlapsLava = npc.maxX >= lavaLeftX && npc.minX <= lavaRightX
                assertTrue(!overlapsLava, "Ground animal ${npc.spriteId} must stay clear of lava pit")
                val overlapsLake = npc.maxX >= lakeLeftX && npc.minX <= lakeRightX
                assertTrue(!overlapsLake, "Ground animal ${npc.spriteId} must stay clear of Earth lake")
            } else {
                assertTrue(npc.baseY < world.spawnY - 40f)
            }
        }
    }

    @Test
    fun `roaming animals run calmly with long routine timers and 10 to 60 minute sleep`() {
        val world = RealmLayout.build()
        val controller = AmbientAnimalNpcController()
        controller.ensureSynced(world)

        val initialXs = controller.npcs.map { it.x }
        val seenStates = mutableSetOf<AmbientAnimalState>()
        var dragonBotRan = false
        var wildDragonRan = false
        var dragonSoaredAirborne = false
        var wildDragonSoaredAirborne = false
        val observedSleepDurations = mutableListOf<Float>()

        // Simulasikan gerak 60 Hz selama 10 detik: hewan tetap tenang (tidak ganti-ganti state tiap 2 detik)
        var elapsedMs = 0L
        repeat(600) {
            elapsedMs += 16L
            controller.update(world, dtSec = 0.016f, elapsedMs = elapsedMs)
            for (npc in controller.npcs) {
                assertTrue(npc.x in npc.minX..npc.maxX, "Animal ${npc.spriteId} escaped bounds")
                assertTrue(
                    npc.x >= world.zoneBounds.hellEndWorldX,
                    "Animal ${npc.spriteId} patrolled into WorldZone.HELL (x=${npc.x})"
                )
            }
        }
        val movedCount = controller.npcs.indices.count { i ->
            abs(controller.npcs[i].x - initialXs[i]) > 1f
        }
        assertTrue(movedCount >= 5, "Expected active roaming animals to walk or run smoothly")

        // Lanjutkan simulasi rutinitas penuh (~3 jam waktu dunia) untuk memverifikasi transisi tenang
        var simElapsedSec = elapsedMs / 1_000f
        repeat(40) {
            simElapsedSec += 240f
            for (npc in controller.npcs) {
                // Catat setiap transisi state dalam potongan kecil hingga selesai 1 rutinitas penuh
                var remaining = 240f
                while (remaining > 0f) {
                    val stepSec = minOf(remaining, npc.stateRemainingSec.coerceAtLeast(0.05f))
                    npc.fastForwardForTest(stepSec, simElapsedSec)
                    remaining -= stepSec
                    seenStates.add(npc.behavior)
                    assertTrue(npc.x in npc.minX..npc.maxX, "Animal ${npc.spriteId} escaped bounds")

                    when (npc.behavior) {
                        AmbientAnimalState.WALK -> assertTrue(
                            npc.stateDurationSec >= AmbientAnimalNpc.WALK_MIN_SEC,
                            "WALK timer must be calm (>= 3 min), got ${npc.stateDurationSec}"
                        )
                        AmbientAnimalState.RUN -> {
                            assertTrue(
                                npc.stateDurationSec >= AmbientAnimalNpc.RUN_MIN_SEC,
                                "RUN timer must be sustained (>= 55s), got ${npc.stateDurationSec}"
                            )
                            if (npc.spriteId == "dragon_bot") dragonBotRan = true
                            if (npc.spriteId == "wild_dragon") wildDragonRan = true
                        }
                        AmbientAnimalState.SLEEP -> {
                            assertTrue(
                                npc.stateDurationSec in AmbientAnimalNpc.SLEEP_MIN_SEC..AmbientAnimalNpc.SLEEP_MAX_SEC,
                                "SLEEP timer must be 10-60 minutes, got ${npc.stateDurationSec}s"
                            )
                            observedSleepDurations.add(npc.stateDurationSec)
                        }
                        AmbientAnimalState.FLY -> {
                            // Majukan sedikit ke tengah fase terbang untuk memastikan altitude mengudara
                            if (npc.canSoar && npc.stateRemainingSec > 2f) {
                                npc.step(0.05f, simElapsedSec + 1f)
                                if (npc.spriteId == "dragon_bot" && npc.y < npc.baseY - 30f) {
                                    dragonSoaredAirborne = true
                                }
                                if (npc.spriteId == "wild_dragon" && npc.y < npc.baseY - 30f) {
                                    wildDragonSoaredAirborne = true
                                }
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }

        assertTrue(dragonBotRan, "Expected dragon_bot to run on ground")
        assertTrue(wildDragonRan, "Expected wild_dragon to run on ground")
        assertTrue(dragonSoaredAirborne, "Expected dragon_bot to take off and soar mid-air")
        assertTrue(wildDragonSoaredAirborne, "Expected wild_dragon to take off and soar mid-air")
        assertTrue(AmbientAnimalState.SPECIAL in seenStates, "Expected occasional special animations")
        assertTrue(observedSleepDurations.isNotEmpty(), "Expected animals to enter 10-60 minute sleep")
    }

    @Test
    fun `schedule phase resolves exact boundaries for 23-00 sleep and 06-00 to 06-30 meal`() {
        assertEquals(AmbientSchedulePhase.FREE_ROAM, AmbientSchedule.phaseFor(22f * 3_600f + 59f * 60f + 59f))
        assertEquals(AmbientSchedulePhase.NEST_SLEEP, AmbientSchedule.phaseFor(23f * 3_600f))
        assertEquals(AmbientSchedulePhase.NEST_SLEEP, AmbientSchedule.phaseFor(0f))
        assertEquals(AmbientSchedulePhase.NEST_SLEEP, AmbientSchedule.phaseFor(5f * 3_600f + 59f * 60f + 59f))
        assertEquals(AmbientSchedulePhase.MORNING_MEAL, AmbientSchedule.phaseFor(6f * 3_600f))
        assertEquals(AmbientSchedulePhase.MORNING_MEAL, AmbientSchedule.phaseFor(6f * 3_600f + 29f * 60f + 59f))
        assertEquals(AmbientSchedulePhase.FREE_ROAM, AmbientSchedule.phaseFor(6.5f * 3_600f))
    }

    @Test
    fun `spawns all roaming npcs inside nest at night and at dining area during morning meal`() {
        val world = RealmLayout.build()

        val nightController = AmbientAnimalNpcController()
        nightController.ensureSynced(world, daySeconds = 23.5f * 3_600f)
        assertEquals(9, nightController.npcs.size)
        for (npc in nightController.npcs) {
            assertEquals(AmbientAnimalState.SLEEP, npc.behavior)
            assertTrue(npc.settledInScheduleSpot)
            assertEquals(npc.nestSpotX, npc.x, 0.01f)
            assertEquals(npc.nestSpotY, npc.y, 0.01f)
            assertTrue(abs(npc.x - world.nestX) <= 80f)
        }

        val earlyMorningController = AmbientAnimalNpcController()
        earlyMorningController.ensureSynced(world, daySeconds = 3f * 3_600f)
        for (npc in earlyMorningController.npcs) {
            assertEquals(AmbientAnimalState.SLEEP, npc.behavior)
            assertTrue(npc.settledInScheduleSpot)
        }

        val mealController = AmbientAnimalNpcController()
        mealController.ensureSynced(world, daySeconds = 6.25f * 3_600f)
        assertEquals(9, mealController.npcs.size)
        for (npc in mealController.npcs) {
            assertEquals(AmbientAnimalState.EAT, npc.behavior)
            assertEquals("eat", npc.animName)
            assertTrue(npc.settledInScheduleSpot)
            assertEquals(npc.diningSpotX, npc.x, 0.01f)
            assertTrue(abs(npc.x - world.diningX) <= 84f)
        }
    }

    @Test
    fun `all 9 npcs travel safely to nest at 23-00 eat at 06-00 and return home at 06-30`() {
        val world = RealmLayout.build()
        val controller = AmbientAnimalNpcController()
        controller.ensureSynced(world, daySeconds = 22.5f * 3_600f)

        val lavaLeftX = world.lavaStartTileX * RealmLayout.TILE_SIZE.toFloat()
        val lavaRightX = (world.lavaStartTileX + world.lavaWidthTiles) * RealmLayout.TILE_SIZE.toFloat()
        val lakeLeftX = world.lakeLeftWorldX
        val lakeRightX = world.lakeRightWorldX

        // 1. Pukul 23:00: seluruh 9 NPC (dari Bumi, Neraka, & Surga) menuju Sarang & tidur tanpa menyentuh lava/danau.
        var elapsedMs = 0L
        val nightSeconds = 23.2f * 3_600f
        repeat(3_600) {
            elapsedMs += 50L
            controller.update(world, dtSec = 0.05f, elapsedMs = elapsedMs, daySeconds = nightSeconds)
            for (npc in controller.npcs) {
                if (npc.x in lavaLeftX..lavaRightX) {
                    assertTrue(
                        npc.y < world.spawnY - 20f,
                        "${npc.spriteId} crossed lava at ground level going to nest"
                    )
                }
                if (npc.x in lakeLeftX..lakeRightX) {
                    assertTrue(
                        npc.y < world.spawnY - 20f,
                        "${npc.spriteId} crossed lake at ground level going to nest"
                    )
                }
            }
        }
        for (npc in controller.npcs) {
            assertEquals(AmbientAnimalState.SLEEP, npc.behavior)
            assertTrue(npc.settledInScheduleSpot, "${npc.spriteId} must settle in nest")
            assertEquals(npc.nestSpotX, npc.x, 0.5f)
            assertEquals(npc.nestSpotY, npc.y, 0.5f)
        }

        // 2. Pukul 06:00: seluruh 9 NPC bangun dan bergerak ke Tempat Makan sebelah Sarang.
        val mealSeconds = 6.1f * 3_600f
        repeat(1_200) {
            elapsedMs += 50L
            controller.update(world, dtSec = 0.05f, elapsedMs = elapsedMs, daySeconds = mealSeconds)
        }
        for (npc in controller.npcs) {
            assertEquals(AmbientAnimalState.EAT, npc.behavior)
            assertEquals("eat", npc.animName)
            assertTrue(npc.settledInScheduleSpot, "${npc.spriteId} must arrive at dining spot")
            assertEquals(npc.diningSpotX, npc.x, 0.5f)
        }

        // 3. Pukul 06:30: seluruh 9 NPC kembali ke zona patroli masing-masing dengan aman melewati lava.
        val roamSeconds = 6.6f * 3_600f
        repeat(3_600) {
            elapsedMs += 50L
            controller.update(world, dtSec = 0.05f, elapsedMs = elapsedMs, daySeconds = roamSeconds)
            for (npc in controller.npcs) {
                if (npc.x in lavaLeftX..lavaRightX) {
                    assertTrue(
                        npc.y < world.spawnY - 20f,
                        "${npc.spriteId} crossed lava at ground level returning home"
                    )
                }
            }
        }
        for (npc in controller.npcs) {
            assertTrue(
                npc.x in npc.minX..npc.maxX,
                "${npc.spriteId} failed to return to home patrol bounds [${npc.minX}, ${npc.maxX}], x=${npc.x}"
            )
        }
    }

    @Test
    fun `cat and dog climb onto one way platforms by jumping and return cleanly for sleep`() {
        val world = RealmLayout.build()
        val controller = AmbientAnimalNpcController()
        controller.ensureSynced(world)

        val lowerPlatY = RealmLayout.LOWER_BOOTH_ROW * RealmLayout.TILE_SIZE.toFloat()
        val earthBoothCenterTx = world.zoneBounds.centerTileX + 5

        val cat = controller.npcs.first { it.spriteId == "cat_bot" }
        val dog = controller.npcs.first { it.spriteId == "dog_bot" }
        assertTrue(cat.canClimbPlatforms)
        assertTrue(dog.canClimbPlatforms)

        cat.x = (earthBoothCenterTx - 1) * RealmLayout.TILE_SIZE + 16f
        cat.y = world.spawnY
        assertTrue(cat.triggerPlatformJumpForTest(dirRight = true))
        var elapsed = 0f
        repeat(90) {
            elapsed += 0.016f
            cat.step(0.016f, elapsed, AmbientSchedulePhase.FREE_ROAM, world.tileMap)
        }
        assertEquals(lowerPlatY, cat.surfaceY, 0.5f, "cat_bot must land on one-way platform row 18")
        assertEquals(lowerPlatY, cat.y, 0.5f)
        assertTrue(!cat.isAirborne, "Settled cat on platform must cast ground shadow on platform")

        dog.x = (earthBoothCenterTx - 1) * RealmLayout.TILE_SIZE + 16f
        dog.y = world.spawnY
        assertTrue(dog.triggerPlatformJumpForTest(dirRight = true))
        repeat(90) {
            elapsed += 0.016f
            dog.step(0.016f, elapsed, AmbientSchedulePhase.FREE_ROAM, world.tileMap)
        }
        assertEquals(lowerPlatY, dog.surfaceY, 0.5f, "dog_bot must land on one-way platform row 18")

        // Saat jam tidur 23:00 tiba, cat dan dog turun mulus lalu tiba di sarang.
        repeat(1_800) {
            elapsed += 0.05f
            cat.step(0.05f, elapsed, AmbientSchedulePhase.NEST_SLEEP, world.tileMap)
            dog.step(0.05f, elapsed, AmbientSchedulePhase.NEST_SLEEP, world.tileMap)
        }
        assertEquals(AmbientAnimalState.SLEEP, cat.behavior)
        assertEquals(AmbientAnimalState.SLEEP, dog.behavior)
        assertEquals(cat.nestSpotY, cat.y, 1f)
        assertEquals(dog.nestSpotY, dog.y, 1f)
    }

    @Test
    fun `dragon wing bite drags safely and releases via tap tap hold or safety timeout`() {
        val world = RealmLayout.build()
        val controller = AmbientAnimalNpcController()
        controller.ensureSynced(world)
        val wyrmIdx = controller.npcs.indexOfFirst { it.spriteId == "wild_dragon" }
        val wyrm = controller.npcs[wyrmIdx]

        // 1. Break free by rapid tap-tap
        val tapEngine = LivingWorldInteractionController(initialSeed = 12345)
        var playerX = world.spawnX + 96f
        var playerY = world.spawnY
        tapEngine.triggerForTest(wyrmIdx, wyrm, NpcInteractionKind.DRAGON_WING_BITE, playerX, playerY, world)
        assertTrue(tapEngine.isPlayerGrabbed)
        assertEquals(AmbientAnimalState.MISCHIEF, wyrm.behavior)

        var brokeFreeByTap = false
        repeat(12) {
            tapEngine.registerEscapeTap()
            val res = tapEngine.step(
                dtSec = 0.05f,
                playerX = playerX,
                playerY = playerY,
                playerGrounded = true,
                playerIdleSec = 0f,
                leftHeld = false,
                rightHeld = false,
                jumpHeld = false,
                actionHeld = false,
                jumpPressedEdge = false,
                actionPressedEdge = false,
                playerHasMoveInput = false,
                schedulePhase = AmbientSchedulePhase.FREE_ROAM,
                world = world,
                npcs = controller.npcs
            )
            res.overridePlayerX?.let { playerX = it }
            if (!tapEngine.isPlayerGrabbed) {
                brokeFreeByTap = true
                assertEquals(PlayerReactionKind.ANGRY, tapEngine.playerReaction)
                assertEquals("angry", res.activeClipOverride)
                return@repeat
            }
        }
        assertTrue(brokeFreeByTap, "Tap-tap must break free from dragon wing bite")

        // 2. Break free by holding button (jumpHeld = true)
        val holdEngine = LivingWorldInteractionController(initialSeed = 999)
        playerX = world.lavaStartTileX * RealmLayout.TILE_SIZE.toFloat() - 60f
        holdEngine.triggerForTest(wyrmIdx, wyrm, NpcInteractionKind.DRAGON_WING_BITE, playerX, playerY, world)
        assertTrue(holdEngine.isPlayerGrabbed)
        val lavaLeft = world.lavaStartTileX * RealmLayout.TILE_SIZE.toFloat()
        val lavaRight = (world.lavaStartTileX + world.lavaWidthTiles) * RealmLayout.TILE_SIZE.toFloat()
        var brokeFreeByHold = false
        repeat(60) {
            val res = holdEngine.step(
                dtSec = 0.05f,
                playerX = playerX,
                playerY = playerY,
                playerGrounded = true,
                playerIdleSec = 0f,
                leftHeld = false,
                rightHeld = false,
                jumpHeld = true,
                actionHeld = false,
                jumpPressedEdge = false,
                actionPressedEdge = false,
                playerHasMoveInput = true,
                schedulePhase = AmbientSchedulePhase.FREE_ROAM,
                world = world,
                npcs = controller.npcs
            )
            res.overridePlayerX?.let { playerX = it }
            assertTrue(playerX !in lavaLeft..lavaRight, "Dragon must never drag player into lava")
            if (!holdEngine.isPlayerGrabbed) {
                brokeFreeByHold = true
                return@repeat
            }
        }
        assertTrue(brokeFreeByHold, "Holding button must smoothly fill escape gauge and release")
        assertTrue(!wyrm.controlledByInteraction)
    }

    @Test
    fun `cat pee prank bat crown perch dog lick and rate limits behave naturally`() {
        val world = RealmLayout.build()
        val controller = AmbientAnimalNpcController()
        controller.ensureSynced(world)
        val catIdx = controller.npcs.indexOfFirst { it.spriteId == "cat_bot" }
        val batIdx = controller.npcs.indexOfFirst { it.spriteId == "bat_bot" }
        val dogIdx = controller.npcs.indexOfFirst { it.spriteId == "dog_bot" }

        val engine = LivingWorldInteractionController(initialSeed = 77)
        val px = world.spawnX
        val py = world.spawnY

        // 1. Cat pee prank saat idle -> grossed lalu angry, batal jika bergerak
        engine.triggerForTest(catIdx, controller.npcs[catIdx], NpcInteractionKind.CAT_PEE_PRANK, px, py, world)
        assertEquals(AmbientAnimalState.MISCHIEF, controller.npcs[catIdx].behavior)
        assertEquals(PlayerReactionKind.GROSSED, engine.playerReaction)
        val lateStep = List(30) {
            engine.step(
                dtSec = 0.05f,
                playerX = px,
                playerY = py,
                playerGrounded = true,
                playerIdleSec = 5f,
                leftHeld = false,
                rightHeld = false,
                jumpHeld = false,
                actionHeld = false,
                jumpPressedEdge = false,
                actionPressedEdge = false,
                playerHasMoveInput = false,
                schedulePhase = AmbientSchedulePhase.FREE_ROAM,
                world = world,
                npcs = controller.npcs
            )
        }.last()
        assertEquals("angry", lateStep.activeClipOverride)

        // 2. Bat crown perch mengikuti posisi mahkota dan lepas saat melompat
        engine.clear(controller.npcs)
        engine.triggerForTest(batIdx, controller.npcs[batIdx], NpcInteractionKind.BAT_CROWN_PERCH, px + 32f, py, world)
        assertEquals(batIdx, engine.perchedBatIndex)
        assertEquals(px + 32f, controller.npcs[batIdx].x, 0.5f)
        assertTrue(controller.npcs[batIdx].y < py - 50f)
        engine.step(
            dtSec = 0.016f,
            playerX = px + 32f,
            playerY = py,
            playerGrounded = false,
            playerIdleSec = 0f,
            leftHeld = false,
            rightHeld = false,
            jumpHeld = true,
            actionHeld = false,
            jumpPressedEdge = true,
            actionPressedEdge = false,
            playerHasMoveInput = true,
            schedulePhase = AmbientSchedulePhase.FREE_ROAM,
            world = world,
            npcs = controller.npcs
        )
        assertEquals(-1, engine.perchedBatIndex, "Jumping must gently release perched bat")

        // 3. Dog happy lick & jadwal malam menghentikan interaksi aktif serta menahan spam
        engine.triggerForTest(dogIdx, controller.npcs[dogIdx], NpcInteractionKind.DOG_HAPPY_LICK, px, py, world)
        assertEquals(AmbientAnimalState.AFFECTION, controller.npcs[dogIdx].behavior)
        assertEquals(PlayerReactionKind.HAPPY, engine.playerReaction)
        engine.step(
            dtSec = 0.05f,
            playerX = px,
            playerY = py,
            playerGrounded = true,
            playerIdleSec = 0f,
            leftHeld = false,
            rightHeld = false,
            jumpHeld = false,
            actionHeld = false,
            jumpPressedEdge = false,
            actionPressedEdge = false,
            playerHasMoveInput = false,
            schedulePhase = AmbientSchedulePhase.NEST_SLEEP,
            world = world,
            npcs = controller.npcs
        )
        assertTrue(!engine.isAnyInteractionActive, "Schedule sleep phase must cancel active interactions")
    }

    @Test
    fun `winter snowstorm shelters all 9 roaming npcs inside nest and resumes roaming when storm clears`() {
        assertEquals(
            AmbientSchedulePhase.STORM_SHELTER,
            AmbientSchedule.resolvePhase(daySeconds = 12f * 3_600f, isSnowstormActive = true)
        )
        assertEquals(
            AmbientSchedulePhase.NEST_SLEEP,
            AmbientSchedule.resolvePhase(daySeconds = 23.5f * 3_600f, isSnowstormActive = true)
        )
        assertEquals(
            AmbientSchedulePhase.FREE_ROAM,
            AmbientSchedule.resolvePhase(daySeconds = 12f * 3_600f, isSnowstormActive = false)
        )

        val world = RealmLayout.build()
        val shelter = world.nestShelter

        // 1. Spawn langsung di tengah badai salju siang: seluruh 9 NPC langsung berteduh di dalam Sarang.
        val stormSpawn = AmbientAnimalNpcController()
        stormSpawn.ensureSynced(world, daySeconds = 12f * 3_600f, isSnowstormActive = true)
        assertEquals(9, stormSpawn.npcs.size)
        for (npc in stormSpawn.npcs) {
            assertEquals(AmbientSchedulePhase.STORM_SHELTER, npc.activeSchedulePhase)
            assertEquals(AmbientAnimalState.IDLE, npc.behavior)
            assertTrue(npc.settledInScheduleSpot)
            assertTrue(!npc.isAirborne)
            assertTrue(
                shelter.isInsideShelter(npc.x, npc.y),
                "${npc.spriteId} harus berada di dalam batas gubuk kayu saat badai salju"
            )
        }

        // 2. Transisi dari FREE_ROAM siang -> badai salju: semua 9 NPC pulang melintasi lava dengan aman & diam di Sarang.
        val controller = AmbientAnimalNpcController()
        controller.ensureSynced(world, daySeconds = 13f * 3_600f, isSnowstormActive = false)
        val lavaLeftX = world.lavaStartTileX * RealmLayout.TILE_SIZE.toFloat()
        val lavaRightX = (world.lavaStartTileX + world.lavaWidthTiles) * RealmLayout.TILE_SIZE.toFloat()
        var elapsedMs = 0L
        repeat(3_600) {
            elapsedMs += 50L
            controller.update(
                world = world,
                dtSec = 0.05f,
                elapsedMs = elapsedMs,
                daySeconds = 13f * 3_600f,
                isSnowstormActive = true
            )
            for (npc in controller.npcs) {
                if (npc.x in lavaLeftX..lavaRightX) {
                    assertTrue(
                        npc.y < world.spawnY - 20f,
                        "${npc.spriteId} tidak boleh menyentuh lava saat pulang berteduh"
                    )
                }
            }
        }
        for (npc in controller.npcs) {
            assertEquals(AmbientSchedulePhase.STORM_SHELTER, npc.activeSchedulePhase)
            assertEquals(AmbientAnimalState.IDLE, npc.behavior)
            assertTrue(npc.settledInScheduleSpot, "${npc.spriteId} harus tiba dan diam di Sarang")
            assertTrue(!npc.isAirborne, "${npc.spriteId} tidak boleh terus terbang di dalam gubuk")
            assertEquals(npc.nestSpotX, npc.x, 0.5f)
            assertEquals(npc.nestSpotY, npc.y, 0.5f)
            assertTrue(shelter.isInsideShelter(npc.x, npc.y))
        }

        // 3. Setelah badai mereda, seluruh 9 NPC kembali berpatroli ke zona masing-masing dengan aman.
        repeat(3_600) {
            elapsedMs += 50L
            controller.update(
                world = world,
                dtSec = 0.05f,
                elapsedMs = elapsedMs,
                daySeconds = 13.5f * 3_600f,
                isSnowstormActive = false
            )
        }
        for (npc in controller.npcs) {
            assertEquals(AmbientSchedulePhase.FREE_ROAM, npc.activeSchedulePhase)
            assertTrue(
                npc.x in npc.minX..npc.maxX,
                "${npc.spriteId} harus kembali ke batas patroli [${npc.minX}, ${npc.maxX}], x=${npc.x}"
            )
        }
    }

    @Test
    fun `earth roaming pets gather at dining to eat player placed fish and return to roaming when empty`() {
        val world = RealmLayout.build()
        val controller = AmbientAnimalNpcController()
        controller.ensureSynced(world, daySeconds = 13f * 3_600f)

        val earthNpcs = controller.npcs.filter { it.isEarthResident }
        assertTrue(earthNpcs.size >= 4, "Bumi wajib memiliki pet roaming penghuni Bumi")

        // Letakkan ikan di Tempat Makan -> hewan roaming Bumi bergerak menuju dining dan menyantapnya.
        var elapsedMs = 0L
        repeat(1_200) {
            elapsedMs += 50L
            controller.update(
                world = world,
                dtSec = 0.05f,
                elapsedMs = elapsedMs,
                daySeconds = 13f * 3_600f,
                isSnowstormActive = false,
                hasPlayerFoodAtDining = true
            )
        }
        assertEquals(earthNpcs.size, controller.countSettledDiningEaters())
        for (npc in earthNpcs) {
            assertEquals(AmbientSchedulePhase.PLAYER_FEAST, npc.activeSchedulePhase)
            assertEquals(AmbientAnimalState.EAT, npc.behavior)
            assertEquals("eat", npc.animName)
            assertTrue(npc.settledInScheduleSpot)
        }

        // Jadwal tidur malam atau badai salju tetap memprioritaskan Sarang di atas PLAYER_FEAST.
        repeat(10) {
            elapsedMs += 50L
            controller.update(
                world = world,
                dtSec = 0.05f,
                elapsedMs = elapsedMs,
                daySeconds = 13f * 3_600f,
                isSnowstormActive = true,
                hasPlayerFoodAtDining = true
            )
        }
        for (npc in earthNpcs) {
            assertEquals(AmbientSchedulePhase.STORM_SHELTER, npc.activeSchedulePhase)
        }

        // Begitu ikan habis & cuaca cerah siang, hewan roaming Bumi kembali berpatroli normal.
        repeat(1_800) {
            elapsedMs += 50L
            controller.update(
                world = world,
                dtSec = 0.05f,
                elapsedMs = elapsedMs,
                daySeconds = 13.5f * 3_600f,
                isSnowstormActive = false,
                hasPlayerFoodAtDining = false
            )
        }
        assertEquals(0, controller.countSettledDiningEaters())
        for (npc in earthNpcs) {
            assertEquals(AmbientSchedulePhase.FREE_ROAM, npc.activeSchedulePhase)
            assertTrue(npc.x in npc.minX..npc.maxX)
        }
    }
}
