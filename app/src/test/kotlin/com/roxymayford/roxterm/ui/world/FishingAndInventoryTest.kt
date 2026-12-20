package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.FishDropTable
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.WorldEquippedItem
import com.roxymayford.roxterm.domain.model.WorldInventoryCodec
import com.roxymayford.roxterm.domain.model.WorldInventoryState
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.hud.InventoryBarMode
import com.roxymayford.roxterm.ui.world.render.hd.HdShaderSources
import com.roxymayford.roxterm.ui.world.render.hd.LakeWaterRenderer
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit menyeluruh untuk fitur Danau Bumi, tabel drop rate ikan (`0.1%` Kraken, `1%` Hiu,
 * `10%` Ikan Mas, dll.), kotak Inventory bergaya Growtopia, mesin memancing [FishingController],
 * pesta makan pet [DiningFeastController], pembekuan musim salju, serta isolasi anti-konflik
 * dengan interaksi hewan roaming [LivingWorldInteractionController].
 */
class FishingAndInventoryTest {

    @Test
    fun `fish drop table weights sum to exactly 2000 units with kraken at 0_05 percent and 3 monsters at 0_5 to 0_8 percent`() {
        val totalWeight = FishSpecies.entries.sumOf { it.weightPermille }
        assertEquals(FishDropTable.TOTAL_WEIGHT_PERMILLE, totalWeight)
        assertEquals(2_000, totalWeight)

        val counts = HashMap<FishSpecies, Int>()
        for (roll in 0 until 2_000) {
            val fish = FishDropTable.roll(roll)
            counts[fish] = (counts[fish] ?: 0) + 1
        }
        assertEquals(1, counts[FishSpecies.KRAKEN], "Kraken wajib 0.05% (1/2000)")
        assertEquals(10, counts[FishSpecies.MOBY_DICK], "Moby Dick wajib 0.5% (10/2000)")
        assertEquals(12, counts[FishSpecies.MEGALODON], "Megalodon wajib 0.6% (12/2000)")
        assertEquals(16, counts[FishSpecies.MOSASAURUS], "Mosasaurus wajib 0.8% (16/2000)")
        assertEquals(20, counts[FishSpecies.SHARK], "Hiu wajib persis 1% (20/2000)")
        assertEquals(40, counts[FishSpecies.TUNA], "Ikan Tuna wajib persis 2% (40/2000)")
        assertEquals(200, counts[FishSpecies.GOLDFISH], "Ikan Mas wajib persis 10% (200/2000)")
        assertEquals(220, counts[FishSpecies.CARP], "Ikan Mujair wajib 11% (220/2000)")
        assertEquals(400, counts[FishSpecies.CATFISH], "Ikan Lele wajib persis 20% (400/2000)")
        assertEquals(500, counts[FishSpecies.SARDINE], "Ikan Sarden wajib persis 25% (500/2000)")
        assertEquals(581, counts[FishSpecies.MINNOW], "Ikan Teri wajib 29.05% (581/2000)")

        // Verifikasi batas ujung & clamp aman di luar rentang.
        assertEquals(FishSpecies.KRAKEN, FishDropTable.roll(-5))
        assertEquals(FishSpecies.KRAKEN, FishDropTable.roll(0))
        assertEquals(FishSpecies.MOBY_DICK, FishDropTable.roll(1))
        assertEquals(FishSpecies.MOBY_DICK, FishDropTable.roll(10))
        assertEquals(FishSpecies.MEGALODON, FishDropTable.roll(11))
        assertEquals(FishSpecies.MEGALODON, FishDropTable.roll(22))
        assertEquals(FishSpecies.MOSASAURUS, FishDropTable.roll(23))
        assertEquals(FishSpecies.MOSASAURUS, FishDropTable.roll(38))
        assertEquals(FishSpecies.SHARK, FishDropTable.roll(39))
        assertEquals(FishSpecies.SHARK, FishDropTable.roll(58))
        assertEquals(FishSpecies.GOLDFISH, FishDropTable.roll(99))
        assertEquals(FishSpecies.MINNOW, FishDropTable.roll(1_999))
        assertEquals(FishSpecies.MINNOW, FishDropTable.roll(5_000))
    }

    @Test
    fun `growtopia inventory state supports default swords, nest rod pickup-stow, fish stacking, and codec roundtrip`() {
        val initial = WorldInventoryState()
        assertFalse(initial.hasFishingRod)
        assertTrue(initial.isHoldingDefaultSwords)
        assertEquals(1, initial.buildGrowtopiaSlots().size)
        // Tidak bisa memilih pancingan sebelum diambil di rak Sarang.
        assertEquals(initial, initial.equipItem(WorldInventoryCodec.ITEM_FISHING_ROD))

        // Ambil pancingan dari rak Sarang -> langsung dipegang.
        val withRod = initial.pickupFishingRod()
        assertTrue(withRod.hasFishingRod)
        assertTrue(withRod.isHoldingFishingRod)
        assertEquals(2, withRod.buildGrowtopiaSlots().size)

        // Kembali pilih Pedang Ganda Default.
        val backToSwords = withRod.equipItem(WorldInventoryCodec.ITEM_DEFAULT_SWORDS)
        assertTrue(backToSwords.isHoldingDefaultSwords)
        assertTrue(backToSwords.hasFishingRod)

        // Tangkap beberapa ikan -> masuk kotak Inventory, bisa dipegang & dikonsumsi saat ditaruh di meja makan.
        val withFish = backToSwords
            .addFish(FishSpecies.GOLDFISH, 2)
            .addFish(FishSpecies.KRAKEN, 1)
            .equipItem(FishSpecies.KRAKEN.itemId)
        assertEquals(WorldEquippedItem.HeldFish(FishSpecies.KRAKEN), withFish.equippedItem)
        assertEquals(3, withFish.totalFishCount)
        assertEquals(4, withFish.buildGrowtopiaSlots().size)

        // Mengonsumsi ekor terakhir ikan yang sedang dipegang wajib otomatis fallback ke Pedang Default.
        val afterConsumeKraken = requireNotNull(withFish.consumeFish(FishSpecies.KRAKEN))
        assertNull(afterConsumeKraken.fishCounts[FishSpecies.KRAKEN])
        assertTrue(afterConsumeKraken.isHoldingDefaultSwords)
        assertNull(afterConsumeKraken.consumeFish(FishSpecies.KRAKEN))

        // Taruh kembali pancingan ke rak Sarang.
        val stowed = afterConsumeKraken.equipItem(WorldInventoryCodec.ITEM_FISHING_ROD).stowFishingRod()
        assertFalse(stowed.hasFishingRod)
        assertTrue(stowed.isHoldingDefaultSwords)

        // Codec R8-safe tahan terhadap input cacat & melakukan roundtrip akurat.
        val encoded = WorldInventoryCodec.encodeFishCounts(withFish.fishCounts)
        val decoded = WorldInventoryCodec.decodeFishCounts("$encoded,invalid_item:5,fish_shark:-2,broken_token")
        assertEquals(withFish.fishCounts, decoded)
        assertEquals(
            WorldInventoryCodec.ITEM_DEFAULT_SWORDS,
            WorldInventoryCodec.sanitizeEquippedId("fish_shark", hasFishingRod = false, fishCounts = decoded)
        )
    }

    @Test
    fun `fishing controller completes full catch lifecycle and cancels safely on winter freeze or movement`() {
        val world = RealmLayout.build()
        val controller = FishingController(initialSeed = 42)
        val shoreX = world.lakeRightWorldX + 24f
        val shoreY = world.lakeSurfaceWorldY

        // 1. Ditolak di jauh dari danau & ditolak saat danau membeku di musim Salju.
        assertEquals(
            FishingCastOutcome.NOT_AT_SHORE,
            controller.startCast(world.spawnX, world.spawnY, world, isLakeFrozen = false)
        )
        assertEquals(
            FishingCastOutcome.LAKE_FROZEN,
            controller.startCast(shoreX, shoreY, world, isLakeFrozen = true)
        )
        assertFalse(controller.isActive)

        // 2. Mulai lemparan pancing dari tepi danau cair -> CASTING -> WAITING -> BITE -> REELING -> caughtFish.
        assertEquals(
            FishingCastOutcome.STARTED,
            controller.startCast(shoreX, shoreY, world, isLakeFrozen = false)
        )
        assertEquals(FishingPhase.CASTING, controller.phase)
        assertFalse(controller.castFacingRight, "Dari dermaga kanan harus menghadap kiri ke arah danau")

        var elapsedMs = 0L
        var sawWaiting = false
        var sawApproachingFish = false
        var sawBite = false
        for (tick in 0 until 240) {
            elapsedMs += 33L
            val res = controller.step(
                dtSec = 0.033f,
                playerX = shoreX,
                playerY = shoreY,
                playerMovedOrJumped = false,
                isHoldingRod = true,
                isLakeFrozen = false,
                world = world,
                elapsedMs = elapsedMs,
                reduceFlashing = false
            )
            if (controller.phase == FishingPhase.WAITING) {
                sawWaiting = true
                if (controller.isLiveFishVisibleInWater) {
                    sawApproachingFish = true
                }
            }
            if (res.biteTriggered || controller.phase == FishingPhase.BITE) {
                sawBite = true
                break
            }
        }
        assertTrue(sawWaiting, "Pelampung harus masuk fase WAITING setelah lemparan mendarat")
        assertTrue(sawApproachingFish, "Ikan hidup harus terlihat berenang mendekati umpan di dalam danau")
        assertTrue(sawBite, "Ikan harus menyambar kail dalam batas waktu tunggu")
        assertEquals(FishingPhase.BITE, controller.phase)
        assertEquals("bite", controller.liveFishAnimClip)

        // Tarik saat fase BITE -> masuk fase FIGHTING (tarik-ulur), jaga zona hingga REELING -> ikan tertangkap!
        val hookTrigger = controller.onActionPressed()
        assertNotNull(hookTrigger.splashWorldX)
        assertEquals(FishingPhase.FIGHTING, controller.phase)
        assertNotNull(controller.hookedFish)

        var sawReeling = false
        var caught: FishSpecies? = null
        for (tick in 0 until 400) {
            elapsedMs += 33L
            if (controller.phase == FishingPhase.FIGHTING) {
                controller.alignZoneToFishForTest()
            }
            val holdReel = controller.phase == FishingPhase.FIGHTING && !controller.isFishSurging
            val res = controller.step(
                dtSec = 0.033f,
                playerX = shoreX,
                playerY = shoreY,
                playerMovedOrJumped = false,
                isHoldingRod = true,
                isLakeFrozen = false,
                world = world,
                elapsedMs = elapsedMs,
                reduceFlashing = false,
                reelHeld = holdReel
            )
            if (controller.phase == FishingPhase.REELING) sawReeling = true
            if (res.caughtFish != null) {
                caught = res.caughtFish
                break
            }
        }
        assertTrue(sawReeling, "Menang pertarungan FIGHTING wajib masuk fase REELING")
        assertNotNull(caught, "Memenangkan tarik-ulur wajib menghasilkan tangkapan ikan")
        assertEquals(FishingPhase.IDLE, controller.phase)
        assertEquals(caught, controller.catchPopupFish)

        // 2b. Jika jendela sambaran (2.4 detik) terlewat tanpa ditarik, ikan lepas secara bersih.
        assertEquals(FishingCastOutcome.STARTED, controller.startCast(shoreX, shoreY, world, isLakeFrozen = false))
        controller.forceBiteForTest()
        assertEquals(FishingPhase.BITE, controller.phase)
        var escapeNotice: String? = null
        for (tick in 0 until 90) {
            elapsedMs += 33L
            val res = controller.step(
                dtSec = 0.033f,
                playerX = shoreX,
                playerY = shoreY,
                playerMovedOrJumped = false,
                isHoldingRod = true,
                isLakeFrozen = false,
                world = world,
                elapsedMs = elapsedMs,
                reduceFlashing = false
            )
            if (res.noticeMessage != null) {
                escapeNotice = res.noticeMessage
                break
            }
        }
        assertEquals(FishingPhase.IDLE, controller.phase)
        assertNotNull(escapeNotice, "Ikan lepas setelah jendela BITE habis harus menampilkan notifikasi")

        // 3. Pembatalan otomatis saat musim berganti ke Salju (danau membeku mendadak).
        assertEquals(FishingCastOutcome.STARTED, controller.startCast(shoreX, shoreY, world, isLakeFrozen = false))
        val freezeRes = controller.step(
            dtSec = 0.02f,
            playerX = shoreX,
            playerY = shoreY,
            playerMovedOrJumped = false,
            isHoldingRod = true,
            isLakeFrozen = true,
            world = world,
            elapsedMs = elapsedMs + 20L,
            reduceFlashing = false
        )
        assertEquals(FishingPhase.IDLE, controller.phase)
        assertNotNull(freezeRes.noticeMessage)

        // 4. Pembatalan otomatis saat pemain berjalan pergi atau mengganti item dari Pancingan.
        assertEquals(FishingCastOutcome.STARTED, controller.startCast(shoreX, shoreY, world, isLakeFrozen = false))
        controller.step(
            dtSec = 0.02f,
            playerX = shoreX,
            playerY = shoreY,
            playerMovedOrJumped = true,
            isHoldingRod = true,
            isLakeFrozen = false,
            world = world,
            elapsedMs = elapsedMs + 40L,
            reduceFlashing = false
        )
        assertEquals(FishingPhase.IDLE, controller.phase)
    }

    @Test
    fun `fishing minigame breaks line on over-reeling during surge and reveals lake-sized kraken on catch`() {
        val world = RealmLayout.build()
        val shoreX = world.lakeRightWorldX + 24f
        val shoreY = world.lakeSurfaceWorldY
        val lakeWidthPx = world.lakeRightWorldX - world.lakeLeftWorldX

        // 1. Verifikasi skala ikan realistis: Teri < Sarden < Tuna < Hiu < Mosasaurus < Megalodon < Moby Dick < Kraken!
        assertTrue(FishSpecies.MINNOW.worldReelingWidthPx < FishSpecies.SARDINE.worldReelingWidthPx)
        assertTrue(FishSpecies.SARDINE.worldReelingWidthPx < FishSpecies.TUNA.worldReelingWidthPx)
        assertTrue(FishSpecies.TUNA.worldReelingWidthPx < FishSpecies.SHARK.worldReelingWidthPx)
        assertTrue(FishSpecies.SHARK.worldReelingWidthPx < FishSpecies.MOSASAURUS.worldReelingWidthPx)
        assertTrue(FishSpecies.MOSASAURUS.worldReelingWidthPx < FishSpecies.MEGALODON.worldReelingWidthPx)
        assertTrue(FishSpecies.MEGALODON.worldReelingWidthPx < FishSpecies.MOBY_DICK.worldReelingWidthPx)
        assertTrue(FishSpecies.MOBY_DICK.worldReelingWidthPx < FishSpecies.KRAKEN.worldReelingWidthPx)
        assertTrue(FishSpecies.SHARK.worldReelingWidthPx >= 96f, "Hiu harus jauh lebih besar dari ikan kecil")
        assertEquals(
            lakeWidthPx,
            FishSpecies.KRAKEN.worldReelingWidthPx,
            1f,
            "Kraken harus selebar penuh Danau Bumi ($lakeWidthPx px)"
        )

        // 2. Uji aturan anti-spam: menahan terus tombol TARIK saat Kraken SURGE memutus senar!
        val snapCtrl = FishingController(initialSeed = 99)
        assertEquals(FishingCastOutcome.STARTED, snapCtrl.startCast(shoreX, shoreY, world, isLakeFrozen = false))
        snapCtrl.forceBiteForTest(FishSpecies.KRAKEN)
        snapCtrl.onActionPressed()
        assertEquals(FishingPhase.FIGHTING, snapCtrl.phase)
        snapCtrl.forceSurgeForTest(true)
        var snappedMessage: String? = null
        var elapsedMs = 0L
        for (tick in 0 until 80) {
            elapsedMs += 33L
            val res = snapCtrl.step(
                dtSec = 0.033f,
                playerX = shoreX,
                playerY = shoreY,
                playerMovedOrJumped = false,
                isHoldingRod = true,
                isLakeFrozen = false,
                world = world,
                elapsedMs = elapsedMs,
                reduceFlashing = false,
                reelHeld = true
            )
            if (snapCtrl.phase == FishingPhase.IDLE) {
                snappedMessage = res.noticeMessage
                break
            }
        }
        assertEquals(FishingPhase.IDLE, snapCtrl.phase)
        assertNotNull(snappedMessage, "Menahan terus saat SURGE wajib memutus senar dengan peringatan jelas")

        // 3. Uji penangkapan Kraken: muncul bertahap saat FIGHTING lalu meledak muncul penuh selama selebrasi!
        val krakenCtrl = FishingController(initialSeed = 77)
        assertEquals(FishingCastOutcome.STARTED, krakenCtrl.startCast(shoreX, shoreY, world, isLakeFrozen = false))
        krakenCtrl.forceBiteForTest(FishSpecies.KRAKEN)
        krakenCtrl.onActionPressed()
        var sawKrakenEmergingInFight = false
        var caughtKraken: FishSpecies? = null
        for (tick in 0 until 600) {
            elapsedMs += 33L
            if (krakenCtrl.phase == FishingPhase.FIGHTING) {
                krakenCtrl.alignZoneToFishForTest()
            }
            val res = krakenCtrl.step(
                dtSec = 0.033f,
                playerX = shoreX,
                playerY = shoreY,
                playerMovedOrJumped = false,
                isHoldingRod = true,
                isLakeFrozen = false,
                world = world,
                elapsedMs = elapsedMs,
                reduceFlashing = false,
                reelHeld = !krakenCtrl.isFishSurging
            )
            if (krakenCtrl.phase == FishingPhase.FIGHTING && krakenCtrl.isKrakenVisible) {
                sawKrakenEmergingInFight = true
            }
            if (res.caughtFish != null) {
                caughtKraken = res.caughtFish
                break
            }
        }
        assertTrue(sawKrakenEmergingInFight, "Kraken & tentakel harus mulai muncul saat pertarungan")
        assertEquals(FishSpecies.KRAKEN, caughtKraken)
        assertTrue(krakenCtrl.isKrakenVisible, "Kraken sebesar danau harus tetap muncul dalam selebrasi tangkapan")
        assertTrue(krakenCtrl.krakenShowcaseRemainingSec > 4.5f)
        assertEquals(1f, krakenCtrl.krakenEmergence, 0.01f)
    }

    @Test
    fun `dining feast controller holds up to 6 fish and consumes bites only when pets are eating`() {
        val feast = DiningFeastController()
        assertFalse(feast.hasFish)

        // Taruh 6 ekor ikan -> slot ke-7 ditolak bersih.
        repeat(DiningFeastController.MAX_PLACED_FISH) {
            assertTrue(feast.placeFish(FishSpecies.MINNOW))
        }
        assertFalse(feast.placeFish(FishSpecies.GOLDFISH))
        assertEquals(6, feast.fishCount)

        // Tanpa pet yang duduk makan, ikan tidak berkurang.
        assertNull(feast.step(dtSec = 5.0f, settledEaterCount = 0))
        assertEquals(6, feast.fishCount)

        // Dengan 4 pet makan bersamaan, seluruh 6 ikan habis disantap sampai bersih.
        var bites = 0
        var finished = 0
        repeat(60) {
            val evt = feast.step(dtSec = 0.5f, settledEaterCount = 4)
            if (evt != null) {
                bites++
                if (evt.finishedFish) finished++
            }
        }
        assertEquals(6, finished)
        assertTrue(bites >= 12)
        assertFalse(feast.hasFish)
        assertEquals(0, feast.fishCount)
    }

    @Test
    fun `living interaction never triggers pranks while fishing and never drags player into liquid lake`() {
        val world = RealmLayout.build()
        val npcController = AmbientAnimalNpcController()
        npcController.ensureSynced(world)
        val wyrmIdx = npcController.npcs.indexOfFirst { it.spriteId == "wild_dragon" }
        val wyrm = npcController.npcs[wyrmIdx]

        // 1. Jika pemain sedang memancing, interaksi usil aktif segera dibatalkan agar tidak bentrok.
        val engine = LivingWorldInteractionController(initialSeed = 333)
        val shoreX = world.lakeRightWorldX + 20f
        engine.triggerForTest(wyrmIdx, wyrm, NpcInteractionKind.DRAGON_WING_BITE, shoreX, world.spawnY, world)
        assertTrue(engine.isPlayerGrabbed)
        engine.step(
            dtSec = 0.05f,
            playerX = shoreX,
            playerY = world.spawnY,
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
            npcs = npcController.npcs,
            isPlayerFishing = true,
            isLakeFrozen = false
        )
        assertFalse(engine.isPlayerGrabbed, "Memancing wajib membatalkan prank aktif dengan aman")

        // 2. Saat naga menggigit di dekat tepi danau cair, pemain tidak pernah diseret masuk ke air danau.
        var px = world.lakeRightWorldX + 28f
        engine.triggerForTest(wyrmIdx, wyrm, NpcInteractionKind.DRAGON_WING_BITE, px, world.spawnY, world)
        repeat(40) {
            val res = engine.step(
                dtSec = 0.05f,
                playerX = px,
                playerY = world.spawnY,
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
                npcs = npcController.npcs,
                isPlayerFishing = false,
                isLakeFrozen = false
            )
            res.overridePlayerX?.let { px = it }
            assertFalse(
                px in (world.lakeLeftWorldX - 2f)..(world.lakeRightWorldX + 2f),
                "Naga tidak boleh menyeret pemain ke dalam danau cair (px=$px)"
            )
        }
    }

    @Test
    fun `world simulation integrates fishing rack, lake shore, dining feast, and winter freeze without regressions`() {
        val world = RealmLayout.build()
        val sim = WorldSimulationState()
        sim.cameraSnapshot.viewportWidthPx = 640f
        sim.cameraSnapshot.viewportHeightPx = 360f
        sim.cameraSnapshot.worldScale = 1f

        // Validasi jarak interaksi non-overlap antara Danau, Tempat Makan, Rak Pancingan, dan Yggdrasil.
        assertTrue(WorldMovementMath.isWithinLakeShoreRange(world.lakeDockX, world.lakeDockY, world))
        assertFalse(WorldMovementMath.isWithinDiningRange(world.lakeDockX, world.lakeDockY, world))
        assertTrue(WorldMovementMath.isWithinDiningRange(world.diningX, world.diningY, world))
        assertFalse(WorldMovementMath.isWithinFishingRackRange(world.diningX, world.diningY, world))
        assertTrue(WorldMovementMath.isWithinFishingRackRange(world.fishingRackX, world.fishingRackY, world))
        assertFalse(WorldMovementMath.isWithinYggdrasilRange(world.fishingRackX, world.fishingRackY, world))

        // Taruh ikan ke meja makan -> jalankan stepFrame -> pet Bumi datang makan hingga jumlah ikan berkurang!
        assertTrue(sim.diningFeastController.placeFish(FishSpecies.MINNOW))
        repeat(500) {
            sim.stepFrame(
                rawDtMs = 50f,
                world = world,
                nodes = emptyList(),
                reduceCameraShake = false,
                daySeconds = 13f * 3_600f,
                activeSeason = WorldSeason.SPRING,
                isHoldingFishingRod = false,
                isHoldingDefaultSwords = true
            )
        }
        assertEquals(0, sim.diningFeastController.fishCount, "Pet roaming Bumi wajib datang dan menghabiskan ikan di meja makan")

        // Verifikasi musim Salju membekukan danau: berjalan dari dermaga ke tengah danau tetap menapak di atas es.
        sim.playerBody.reset(world.lakeLeftWorldX + 128f, world.lakeSurfaceWorldY + 24f)
        sim.stepFrame(
            rawDtMs = 16.67f,
            world = world,
            nodes = emptyList(),
            reduceCameraShake = false,
            activeSeason = WorldSeason.WINTER
        )
        assertTrue(sim.playerBody.grounded)
        assertTrue(sim.playerBody.onIce)
        assertFalse(sim.playerBody.inWater)
        assertEquals(world.lakeSurfaceWorldY, sim.playerBody.posY, 0.5f)
    }

    @Test
    fun `inventory bar mode hides to minimal peek tab and steps cleanly between hidden hotbar and expanded`() {
        assertEquals(InventoryBarMode.HOTBAR, InventoryBarMode.HIDDEN.stepUp())
        assertEquals(InventoryBarMode.EXPANDED, InventoryBarMode.HOTBAR.stepUp())
        assertEquals(InventoryBarMode.EXPANDED, InventoryBarMode.EXPANDED.stepUp())

        assertEquals(InventoryBarMode.HOTBAR, InventoryBarMode.EXPANDED.stepDown())
        assertEquals(InventoryBarMode.HIDDEN, InventoryBarMode.HOTBAR.stepDown())
        assertEquals(InventoryBarMode.HIDDEN, InventoryBarMode.HIDDEN.stepDown())

        assertEquals(InventoryBarMode.HIDDEN, InventoryBarMode.fromStoredName("HIDDEN"))
        assertEquals(InventoryBarMode.EXPANDED, InventoryBarMode.fromStoredName("EXPANDED"))
        assertEquals(InventoryBarMode.HIDDEN, InventoryBarMode.fromStoredName("UNKNOWN"))
        assertEquals(InventoryBarMode.HIDDEN, InventoryBarMode.fromStoredName(null))
    }

    @Test
    fun `lake water and frozen ice shaders scale monotonically across all five graphics tiers`() {
        val tiers = HdShaderLevel.entries.map { LakeWaterRenderer.qualityTierFor(it) }
        assertEquals(listOf(0f, 1f, 2f, 3f, 4f), tiers)
        assertTrue(HdShaderSources.LAKE_WATER_AGSL.contains("uniform float iQuality;"))
        assertTrue(HdShaderSources.FROZEN_LAKE_ICE_AGSL.contains("uniform float iQuality;"))
        assertTrue(HdShaderSources.LAKE_WATER_AGSL.contains("belowMask"))
    }
}
