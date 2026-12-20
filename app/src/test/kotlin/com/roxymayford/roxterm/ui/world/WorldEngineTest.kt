package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.HostKeyMismatchInfo
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.PaletteVariant
import com.roxymayford.roxterm.ui.world.input.GameAction
import com.roxymayford.roxterm.ui.world.input.PlatformerInputController
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit mesin dunia platformer 2D untuk kolam partikel zero-allocation,
 * pengontrol input multitouch/latch, deteksi kedekatan bot/pintu/bilik kosong,
 * format gelembung bebas ANSI, kebijakan umpan balik [WorldFeedbackPolicy], dan [WorldSimulationState].
 */
class WorldEngineTest {

    @Test
    fun `particlePool respects bounded capacity and emits platformer dust and door bursts`() {
        val pool = ParticlePool(capacity = ParticlePool.MAX_PARTICLES)
        assertEquals(160, pool.capacity)

        for (i in 0 until 240) {
            pool.spawn(
                particleKind = ParticlePool.KIND_EMBER,
                startX = i.toFloat(),
                startY = 100f,
                velocityX = 0f,
                velocityY = -10f,
                lifetimeMs = 1_000f,
                pixelSize = 1f,
                argb = 0xFFFF6A1A.toInt()
            )
        }
        assertEquals(ParticlePool.MAX_PARTICLES, pool.activeCount())

        pool.step(1_100f)
        assertEquals(0, pool.activeCount())

        pool.emitJumpDust(240f, 640f)
        assertEquals(6, pool.countByKind(ParticlePool.KIND_DUST))

        pool.emitDoorPoof(208f, 576f)
        assertEquals(12, pool.countByKind(ParticlePool.KIND_DOOR_POOF))

        pool.emitLandingDust(240f, 640f, impactSpeed = 420f)
        assertEquals(15, pool.countByKind(ParticlePool.KIND_DUST))

        pool.emitRespawnSparkles(1200f, 640f)
        assertEquals(14, pool.countByKind(ParticlePool.KIND_EXCALIBUR_SPARKLE))

        pool.clear()
        assertEquals(0, pool.activeCount())
    }

    @Test
    fun `platformer input controller latches edge presses across zero-tick frames and clears cleanly`() {
        val controller = PlatformerInputController()
        controller.setActionHeld(GameAction.MOVE_RIGHT, true)
        controller.setActionHeld(GameAction.JUMP, true)

        val tick1 = controller.consumePhysicsTickInput()
        assertTrue(tick1.right)
        assertTrue(tick1.jumpPressed)
        assertTrue(tick1.jumpHeld)

        // Tick kedua selama tombol ditahan tidak memicu ulang jumpPressed.
        val tick2 = controller.consumePhysicsTickInput()
        assertTrue(tick2.right)
        assertFalse(tick2.jumpPressed)
        assertTrue(tick2.jumpHeld)

        controller.clearAll()
        val afterClear = controller.consumePhysicsTickInput()
        assertFalse(afterClear.isAnyInputActive)
    }

    @Test
    fun `proximity detection distinguishes bot, portal door, and empty booth accurately`() {
        val world = RealmLayout.build(agentCount = 5)
        val b0 = world.booths[0]
        val b1 = world.booths[1]
        val slothNode = sampleNode(
            sessionName = "sloth-agent",
            slotIndex = b0.slotIndex,
            x = b0.x,
            y = b0.y,
            doorX = b0.doorX,
            doorY = b0.doorY
        )
        val greedNode = sampleNode(
            sessionName = "greed-agent",
            slotIndex = b1.slotIndex,
            x = b1.x,
            y = b1.y,
            doorX = b1.doorX,
            doorY = b1.doorY
        )
        val nodes = listOf(slothNode, greedNode)

        // Di posisi spawn dasar, tidak ada bot/pintu yang dalam jangkauan.
        assertNull(WorldMovementMath.findNearestBotInRange(world.spawnX, world.spawnY, nodes))
        assertNull(WorldMovementMath.findDoorAtPlayer(world.spawnX, world.spawnY, nodes))

        // Berdiri di depan pintu Sloth Booth -> mendeteksi doorNode.
        val atSlothDoor = WorldMovementMath.findDoorAtPlayer(b0.doorX + 6f, b0.doorY, nodes)
        assertEquals("sloth-agent", atSlothDoor?.sessionName)

        // Berdiri di dekat Greed Bot -> mendeteksi Greed Bot.
        val nearGreed = WorldMovementMath.findNearestBotInRange(b1.x - 32f, b1.y, nodes)
        assertEquals("greed-agent", nearGreed?.sessionName)

        // Berdiri di bilik kosong ke-2 (index 2) -> mengabaikan slot 0 & 1 yang sudah terisi.
        val emptyBooth = WorldMovementMath.findNearestEmptyBooth(
            playerX = world.booths[2].x,
            playerY = world.booths[2].y,
            nodes = nodes,
            booths = world.booths
        )
        assertNotNull(emptyBooth)
        assertEquals(2, emptyBooth?.slotIndex)
    }

    @Test
    fun `feedback policy triggers proximity enter, prioritized alerts, and task done cues accurately`() {
        assertNull(WorldFeedbackPolicy.detectProximityEnterCue(null, null))
        assertEquals(
            WorldFeedbackCue.PROXIMITY_ENTER,
            WorldFeedbackPolicy.detectProximityEnterCue(null, "sloth-agent")
        )
        assertNull(WorldFeedbackPolicy.detectProximityEnterCue("sloth-agent", "sloth-agent"))
        assertEquals(
            WorldFeedbackCue.PROXIMITY_ENTER,
            WorldFeedbackPolicy.detectProximityEnterCue("sloth-agent", "greed-agent")
        )
        assertNull(WorldFeedbackPolicy.detectProximityEnterCue("greed-agent", null))

        val prev = mapOf(
            "sloth-agent" to AgentStatus.WORKING,
            "greed-agent" to AgentStatus.WAITING_APPROVAL
        )
        val unchangedUrgent = listOf(
            sampleNode("sloth-agent", 0, 200f, 576f, status = AgentStatus.WORKING),
            sampleNode("greed-agent", 1, 500f, 512f, status = AgentStatus.WAITING_APPROVAL)
        )
        assertNull(WorldFeedbackPolicy.detectStatusAlertCue(prev, unchangedUrgent))
        assertNull(WorldFeedbackPolicy.detectTaskDoneCue(prev, unchangedUrgent))

        val transitionedToWait = listOf(
            sampleNode("sloth-agent", 0, 200f, 576f, status = AgentStatus.WAITING_APPROVAL),
            sampleNode("greed-agent", 1, 500f, 512f, status = AgentStatus.IDLE)
        )
        assertEquals(
            WorldFeedbackCue.AGENT_ATTENTION_ALERT,
            WorldFeedbackPolicy.detectStatusAlertCue(prev, transitionedToWait)
        )

        // ERROR memprioritaskan AGENT_ERROR_ALERT di atas WAITING_APPROVAL, termasuk transisi WAITING_APPROVAL -> ERROR.
        val bothUrgentWithError = listOf(
            sampleNode("sloth-agent", 0, 200f, 576f, status = AgentStatus.WAITING_APPROVAL),
            sampleNode("greed-agent", 1, 500f, 512f, status = AgentStatus.ERROR)
        )
        assertEquals(
            WorldFeedbackCue.AGENT_ERROR_ALERT,
            WorldFeedbackPolicy.detectStatusAlertCue(prev, bothUrgentWithError)
        )

        // WORKING -> IDLE memicu AGENT_TASK_DONE; IDLE -> IDLE tidak memicu.
        val finishedWork = listOf(
            sampleNode("sloth-agent", 0, 200f, 576f, status = AgentStatus.IDLE),
            sampleNode("greed-agent", 1, 500f, 512f, status = AgentStatus.IDLE)
        )
        assertEquals(
            WorldFeedbackCue.AGENT_TASK_DONE,
            WorldFeedbackPolicy.detectTaskDoneCue(prev, finishedWork)
        )
        assertNull(
            WorldFeedbackPolicy.detectTaskDoneCue(
                mapOf("sloth-agent" to AgentStatus.IDLE),
                listOf(sampleNode("sloth-agent", 0, 200f, 576f, status = AgentStatus.IDLE))
            )
        )
    }

    @Test
    fun `world simulation state dispatches jump, footstep, and real landing sfx without phantom spawn land`() {
        val world = RealmLayout.build(agentCount = 5)
        val sim = WorldSimulationState()
        sim.cameraSnapshot.viewportWidthPx = 640f
        sim.cameraSnapshot.viewportHeightPx = 360f
        sim.cameraSnapshot.worldScale = 1f

        var jumps = 0
        var footsteps = 0
        val landingSpeeds = mutableListOf<Float>()
        sim.sfxSink = object : WorldSfxSink {
            override fun onJump() {
                jumps += 1
            }

            override fun onLand(impactSpeed: Float) {
                landingSpeeds.add(impactSpeed)
            }

            override fun onFootstep() {
                footsteps += 1
            }
        }

        // Frame awal settle di spawn tidak boleh memicu suara landing palsu.
        repeat(3) {
            sim.stepFrame(rawDtMs = 16.67f, world = world, nodes = emptyList(), reduceCameraShake = false)
        }
        assertTrue(sim.playerBody.grounded)
        assertEquals(0, landingSpeeds.size)

        // Berjalan kanan cukup lama memicu suara langkah kaki secara berkala.
        sim.inputController.setActionHeld(GameAction.MOVE_RIGHT, true)
        repeat(24) {
            sim.stepFrame(rawDtMs = 16.67f, world = world, nodes = emptyList(), reduceCameraShake = false)
        }
        assertTrue(footsteps >= 1)
        sim.inputController.setActionHeld(GameAction.MOVE_RIGHT, false)
        repeat(6) {
            sim.stepFrame(rawDtMs = 16.67f, world = world, nodes = emptyList(), reduceCameraShake = false)
        }

        // Melompat lalu mendarat memicu onJump dan onLand nyata.
        sim.inputController.setActionHeld(GameAction.JUMP, true)
        repeat(24) {
            sim.stepFrame(rawDtMs = 16.67f, world = world, nodes = emptyList(), reduceCameraShake = false)
        }
        sim.inputController.setActionHeld(GameAction.JUMP, false)
        repeat(36) {
            sim.stepFrame(rawDtMs = 16.67f, world = world, nodes = emptyList(), reduceCameraShake = false)
        }
        assertEquals(1, jumps)
        assertEquals(1, landingSpeeds.size)
        assertTrue(landingSpeeds[0] >= 60f)
    }

    @Test
    fun `bubble snippet formatter strips ANSI codes truncates at 34 chars and validates session names`() {
        val raw = "\u001B[32m  running gradle testDebugUnitTest --info extra-long-output  \u001B[0m\n\n  All tests passed!  "
        val lines = WorldMovementMath.formatBubbleSnippetLines(raw, AgentStatus.WORKING, isMissing = false)
        assertEquals(2, lines.size)
        assertTrue(lines[0].length <= 34)
        assertTrue(lines[0].endsWith("…"))
        assertFalse(lines[0].contains("\u001B"))
        assertEquals("All tests passed!", lines[1])

        assertTrue(WorldMovementMath.isValidSessionName("sloth-agent_01.prod"))
        assertFalse(WorldMovementMath.isValidSessionName("bad; rm -rf /"))
        assertFalse(WorldMovementMath.isValidSessionName("   "))

        assertTrue(WorldMovementMath.isValidWorkdir("~"))
        assertTrue(WorldMovementMath.isValidWorkdir(""))
        assertTrue(WorldMovementMath.isValidWorkdir("/opt/anelinda/deploy"))
        assertFalse(WorldMovementMath.isValidWorkdir("~/../../etc"))
        assertFalse(WorldMovementMath.isValidWorkdir("/tmp/bad;whoami"))
    }

    @Test
    fun `world simulation state steps fixed physics accumulator and decays camera trauma`() {
        val world = RealmLayout.build(agentCount = 5)
        val sim = WorldSimulationState()
        sim.cameraSnapshot.viewportWidthPx = 640f
        sim.cameraSnapshot.viewportHeightPx = 360f
        sim.cameraSnapshot.worldScale = 1f

        sim.addTrauma(0.8f, reduceCameraShake = false)
        assertEquals(0.8f, sim.cameraController.trauma, 0.001f)

        sim.inputController.setActionHeld(GameAction.MOVE_RIGHT, true)
        repeat(6) {
            sim.stepFrame(
                rawDtMs = 16.67f,
                world = world,
                nodes = emptyList(),
                reduceCameraShake = false
            )
        }
        assertTrue(sim.playerBody.posX > RealmLayout.DEFAULT_SPAWN_X)
        assertTrue(sim.cameraController.trauma < 0.8f)

        sim.addTrauma(0.5f, reduceCameraShake = true)
        assertEquals(0f, sim.cameraController.trauma, 0.001f)
    }

    @Test
    fun `pauseForRouteExit preserves player coordinates and resets horizontal momentum cleanly`() {
        val world = RealmLayout.build(agentCount = 5)
        val sim = WorldSimulationState()
        sim.cameraSnapshot.viewportWidthPx = 640f
        sim.cameraSnapshot.viewportHeightPx = 360f
        sim.cameraSnapshot.worldScale = 1f

        sim.inputController.setActionHeld(GameAction.MOVE_RIGHT, true)
        repeat(15) {
            sim.stepFrame(
                rawDtMs = 16.67f,
                world = world,
                nodes = emptyList(),
                reduceCameraShake = false
            )
        }
        val movedX = sim.playerBody.posX
        val movedY = sim.playerBody.posY
        assertTrue(movedX > RealmLayout.DEFAULT_SPAWN_X)
        assertTrue(sim.cameraSnapped)

        sim.pauseForRouteExit()

        assertEquals(movedX, sim.playerBody.posX, 0.001f)
        assertEquals(movedY, sim.playerBody.posY, 0.001f)
        assertEquals(0f, sim.playerBody.vx, 0.001f)
        assertEquals(movedX, sim.playerPose.x, 0.001f)
        assertEquals(movedY, sim.playerPose.y, 0.001f)
        assertFalse(sim.inputController.hasActiveMovementInput())
        assertFalse(sim.cameraSnapped)

        // Simulasi lanjutan saat kembali dari terminal mempertahankan posisi terakhir & snap kamera ke sana.
        sim.stepFrame(
            rawDtMs = 16.67f,
            world = world,
            nodes = emptyList(),
            reduceCameraShake = false
        )
        assertEquals(movedX, sim.playerBody.posX, 0.001f)
        assertEquals(movedY, sim.playerBody.posY, 0.001f)
        assertTrue(sim.cameraSnapped)
    }

    @Test
    fun `assignBoothSlot honors preferredSlotIndex and active bots emit particles independently`() {
        val world = RealmLayout.build(agentCount = 5)
        val used = HashSet<Int>()
        val chosen = RealmLayout.assignBoothSlot(
            indexInList = 0,
            skin = CharacterSkin.ENGINEER,
            usedSlotIndices = used,
            booths = world.booths,
            preferredSlotIndex = 3
        )
        assertEquals(3, chosen.slotIndex)

        val sim = WorldSimulationState()
        sim.cameraSnapshot.viewportWidthPx = 640f
        sim.cameraSnapshot.viewportHeightPx = 360f
        sim.cameraSnapshot.worldScale = 1f
        val nodes = listOf(
            sampleNode("bot-1", 0, world.booths[0].x, world.booths[0].y, status = AgentStatus.WAITING_APPROVAL),
            sampleNode("bot-2", 1, world.booths[1].x, world.booths[1].y, status = AgentStatus.ERROR),
            sampleNode("bot-3", 2, world.booths[2].x, world.booths[2].y, status = AgentStatus.WORKING)
        )
        repeat(6) {
            sim.stepFrame(
                rawDtMs = 20f,
                world = world,
                nodes = nodes,
                reduceCameraShake = false
            )
        }
        assertTrue(sim.particlePool.countByKind(ParticlePool.KIND_EXCALIBUR_SPARKLE) > 0)
        assertTrue(sim.particlePool.countByKind(ParticlePool.KIND_EMBER) > 0)
        assertTrue(sim.particlePool.countByKind(ParticlePool.KIND_ZZ_SMOKE) > 0)
    }

    @Test
    fun `playerNamePolicy resolves active SSH username, offline fallback ygg, and sanitized custom override`() {
        // Offline / gagal / TOFU memakai fallback default "ygg" saat nama kustom kosong.
        assertEquals(
            "ygg",
            PlayerNamePolicy.resolveDisplayName(
                customName = "",
                connectionState = ConnectionState.Disconnected,
                configuredHostLabel = "ubuntu@100.64.0.1:22"
            )
        )
        assertEquals(
            "ygg",
            PlayerNamePolicy.resolveDisplayName(
                customName = "   ",
                connectionState = ConnectionState.Failed("timeout")
            )
        )
        assertEquals(
            "ygg",
            PlayerNamePolicy.resolveDisplayName(
                customName = "",
                connectionState = ConnectionState.AwaitingHostKeyTrust(
                    HostKeyPin(
                        host = "100.64.0.1",
                        port = 22,
                        algorithm = "ssh-ed25519",
                        sha256Fingerprint = "SHA256:test",
                        publicKeyBlobBase64 = "AAAA",
                        firstSeenEpochMs = 1L
                    )
                )
            )
        )
        assertEquals(
            "ygg",
            PlayerNamePolicy.resolveDisplayName(
                customName = "",
                connectionState = ConnectionState.HostKeyMismatch(
                    HostKeyMismatchInfo(
                        host = "100.64.0.1",
                        port = 22,
                        expectedFingerprint = "SHA256:old",
                        actualFingerprint = "SHA256:new",
                        actualAlgorithm = "ssh-ed25519"
                    )
                )
            )
        )

        // Saat menyambung / terhubung / menyambung ulang, username SSH diambil otomatis.
        assertEquals(
            "roxy",
            PlayerNamePolicy.resolveDisplayName(
                customName = "",
                connectionState = ConnectionState.Connecting("roxy@10.0.0.2:22")
            )
        )
        assertEquals(
            "ubuntu",
            PlayerNamePolicy.resolveDisplayName(
                customName = "",
                connectionState = ConnectionState.Connected("ubuntu@100.64.0.12:22")
            )
        )
        assertEquals(
            "admin",
            PlayerNamePolicy.resolveDisplayName(
                customName = "",
                connectionState = ConnectionState.Reconnecting("admin@vps.internal:2222", attempt = 2)
            )
        )

        // Nama kustom selalu mengoverride SSH/ygg, membersihkan karakter kontrol, dan dibatasi 24 char.
        assertEquals(
            "DevilKing",
            PlayerNamePolicy.resolveDisplayName(
                customName = "  DevilKing\n\t ",
                connectionState = ConnectionState.Connected("ubuntu@100.64.0.12:22")
            )
        )
        val longRaw = "123456789012345678901234EXTRA"
        val sanitized = PlayerNamePolicy.sanitizeCustomName(longRaw)
        assertEquals(PlayerNamePolicy.MAX_NAME_LENGTH, sanitized.length)
        assertEquals("123456789012345678901234", sanitized)

        // WorldUiState default konsisten memakai "ygg".
        val defaultState = WorldUiState()
        assertEquals("", defaultState.customPlayerName)
        assertEquals("ygg", defaultState.playerDisplayName)
    }

    @Test
    fun `player non-loop clips reset per-clip animElapsedMs for action Cross Slash and jump_up`() {
        val world = RealmLayout.build(agentCount = 5)
        val sim = WorldSimulationState()
        sim.cameraSnapshot.viewportWidthPx = 640f
        sim.cameraSnapshot.viewportHeightPx = 360f
        sim.cameraSnapshot.worldScale = 1f

        // Jalankan simulasi > 1 detik agar global elapsedMs jauh melampaui durasi klip non-loop (520 ms).
        repeat(60) {
            sim.stepFrame(rawDtMs = 20f, world = world, nodes = emptyList(), reduceCameraShake = false)
        }
        assertTrue(sim.elapsedMs >= 1_200L)
        assertEquals("idle", sim.playerPose.animName)

        // Memicu ACT wajib memulai klip "action" dari 0 ms penuh sepanjang 520 ms.
        sim.triggerActionFeedback(atDoor = false)
        assertEquals(520L, RealmLayout.INTERACT_DURATION_MS)
        assertEquals("action", sim.playerPose.animName)
        assertEquals(0L, sim.playerPose.animElapsedMs)

        repeat(10) {
            sim.stepFrame(rawDtMs = 20f, world = world, nodes = emptyList(), reduceCameraShake = false)
        }
        assertEquals("action", sim.playerPose.animName)
        assertEquals(200L, sim.playerPose.animElapsedMs)

        // Setelah melampaui 520 ms, animasi kembali ke idle dan reset pewaktu klip ke 0 ms lagi.
        repeat(16) {
            sim.stepFrame(rawDtMs = 20f, world = world, nodes = emptyList(), reduceCameraShake = false)
        }
        assertEquals("idle", sim.playerPose.animName)
        assertEquals(0L, sim.playerPose.animElapsedMs)

        // Geser keluar dari bawah Dirt Lock (tepat di atas White Door) agar lompatan menuju ruang udara terbuka.
        sim.inputController.setActionHeld(GameAction.MOVE_RIGHT, true)
        repeat(25) {
            sim.stepFrame(rawDtMs = 16.67f, world = world, nodes = emptyList(), reduceCameraShake = false)
        }
        sim.inputController.setActionHeld(GameAction.MOVE_RIGHT, false)
        repeat(10) {
            sim.stepFrame(rawDtMs = 16.67f, world = world, nodes = emptyList(), reduceCameraShake = false)
        }
        assertEquals("idle", sim.playerPose.animName)

        // Transisi lompat juga wajib me-reset animElapsedMs ke 0 ms tepat pada frame perubahan klip.
        sim.inputController.setActionHeld(GameAction.JUMP, true)
        sim.stepFrame(rawDtMs = 16.67f, world = world, nodes = emptyList(), reduceCameraShake = false)
        assertEquals("jump_up", sim.playerPose.animName)
        assertEquals(0L, sim.playerPose.animElapsedMs)

        // Maju 8 tick ke udara sambil tetap di jump_up, lepas lalu tekan lompat lagi -> double jump reset flap!
        repeat(8) {
            sim.stepFrame(rawDtMs = 16.67f, world = world, nodes = emptyList(), reduceCameraShake = false)
        }
        assertTrue(sim.playerPose.animElapsedMs >= 100L)
        sim.inputController.setActionHeld(GameAction.JUMP, false)
        sim.stepFrame(rawDtMs = 16.67f, world = world, nodes = emptyList(), reduceCameraShake = false)
        sim.inputController.setActionHeld(GameAction.JUMP, true)
        sim.stepFrame(rawDtMs = 16.67f, world = world, nodes = emptyList(), reduceCameraShake = false)
        assertTrue(sim.playerBody.justDoubleJumped)
        assertEquals("jump_up", sim.playerPose.animName)
        assertEquals(0L, sim.playerPose.animElapsedMs)
    }

    @Test
    fun `respawnToSpawn returns player to earth white door and zone bounds match world coordinates`() {
        val world = RealmLayout.build(agentCount = 5)
        val sim = WorldSimulationState()
        assertEquals(WorldZone.EARTH, WorldUiState().currentZone)
        assertEquals(WorldZone.HELL, world.zoneBounds.zoneAtWorldX(200f))
        assertEquals(WorldZone.EARTH, world.zoneBounds.zoneAtWorldX(world.spawnX))
        assertEquals(WorldZone.HEAVEN, world.zoneBounds.zoneAtWorldX(world.tileMap.worldWidthPx - 120f))

        sim.playerBody.posX = world.tileMap.worldWidthPx - 120f
        sim.playerBody.posY = 500f
        sim.respawnToSpawn(world)

        assertEquals(world.spawnX, sim.playerBody.posX, 0.001f)
        assertEquals(world.spawnY, sim.playerBody.posY, 0.001f)
        assertEquals(0f, sim.playerBody.vx, 0.001f)
        assertEquals(0f, sim.playerBody.vy, 0.001f)
        assertFalse(sim.cameraSnapped)
        assertTrue(sim.particlePool.countByKind(ParticlePool.KIND_EXCALIBUR_SPARKLE) >= 14)
    }

    @Test
    fun `yggdrasil tree proximity detection activates beside tree and yields to butler or door`() {
        val world = RealmLayout.build(agentCount = 5)
        assertFalse(WorldMovementMath.isWithinYggdrasilRange(world.spawnX, world.spawnY, world))
        assertTrue(WorldMovementMath.isWithinYggdrasilRange(world.yggdrasilX, world.yggdrasilY, world))
        assertTrue(WorldMovementMath.isWithinYggdrasilRange(world.yggdrasilX - 40f, world.yggdrasilY, world))
        assertFalse(WorldMovementMath.isWithinYggdrasilRange(world.yggdrasilX - 60f, world.yggdrasilY, world))

        // Di posisi Butler (sebelah Yggdrasil) tetap memicu Butler tanpa menabrak jangkauan Yggdrasil atau Erebus.
        assertTrue(WorldMovementMath.isWithinButlerRange(world.butlerX, world.butlerY, world))
        assertFalse(WorldMovementMath.isWithinYggdrasilRange(world.butlerX, world.butlerY, world))
        assertFalse(WorldMovementMath.isWithinErebusRange(world.butlerX, world.butlerY, world))

        // Di posisi Erebus (kanan White Door) hanya memicu jangkauan Erebus tanpa menabrak White Door, Butler, atau Yggdrasil.
        assertTrue(WorldMovementMath.isWithinErebusRange(world.erebusX, world.erebusY, world))
        assertFalse(WorldMovementMath.isWithinButlerRange(world.erebusX, world.erebusY, world))
        assertFalse(WorldMovementMath.isWithinYggdrasilRange(world.erebusX, world.erebusY, world))
        assertFalse(WorldMovementMath.isWithinErebusRange(world.spawnX, world.spawnY, world))
    }

    private fun sampleNode(
        sessionName: String,
        slotIndex: Int,
        x: Float,
        y: Float,
        doorX: Float = x - 48f,
        doorY: Float = y,
        status: AgentStatus = AgentStatus.IDLE
    ): WorldAgentNode = WorldAgentNode(
        sessionName = sessionName,
        slotIndex = slotIndex,
        pedestalX = x,
        pedestalY = y,
        assignedSkin = CharacterSkin.ENGINEER,
        paletteVariant = PaletteVariant.DEFAULT,
        status = status,
        currentCommand = "bash",
        lastLineSnippet = "",
        isSessionMissing = false,
        windowCount = 1,
        attachedClients = 0,
        lastActivityEpochSeconds = 1_700_000_000L,
        doorX = doorX,
        doorY = doorY
    )
}
