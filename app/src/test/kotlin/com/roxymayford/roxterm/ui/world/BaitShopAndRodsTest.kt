package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.BaitShopSchedule
import com.roxymayford.roxterm.domain.model.DailyBaitResetSchedule
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.domain.model.FishingBaitType
import com.roxymayford.roxterm.domain.model.FishingRodTier
import com.roxymayford.roxterm.domain.model.WorldEquippedItem
import com.roxymayford.roxterm.domain.model.WorldInventoryCodec
import com.roxymayford.roxterm.domain.model.WorldInventoryState
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit test JUnit 5 untuk **Bait Shop (00:00–03:00 tutup)**, ekonomi jual ikan & 7 tier joran meta
 * (`Steel`, `Diamond`, `Zombie`, `Golden`, `Heavenly`, `Hell`, `Yggdrasil` dengan batas tegas `+100%..+200%`),
 * interaksi direct-tap-only (tanpa auto-interact), serta klip animasi memancing karakter Devil.
 */
class BaitShopAndRodsTest {

    @Test
    fun `bait shop is strictly closed from 00_00 to 03_00 and open from 03_00 to 24_00`() {
        assertFalse(BaitShopSchedule.isOpen(0f), "00:00 harus tutup")
        assertFalse(BaitShopSchedule.isOpen(1.5f * 3_600f), "01:30 harus tutup")
        assertFalse(BaitShopSchedule.isOpen(2f * 3_600f + 59f * 60f + 59f), "02:59:59 harus tutup")

        assertTrue(BaitShopSchedule.isOpen(3f * 3_600f), "03:00 tepat harus buka")
        assertTrue(BaitShopSchedule.isOpen(12f * 3_600f), "12:00 siang harus buka")
        assertTrue(BaitShopSchedule.isOpen(23f * 3_600f + 59f * 60f + 59f), "23:59:59 harus buka")

        // Uji wrap-around 24 jam aman.
        assertFalse(BaitShopSchedule.isOpen(86_400f + 300f), "24:05 (wrap 00:05) harus tutup")
        assertTrue(BaitShopSchedule.isOpen(-3_600f), "-01:00 (wrap 23:00) harus buka")
    }

    @Test
    fun `all 8 shop rods stay strictly within 100 to 200 percent fight ease cap with distinct meta`() {
        val shopRods = FishingRodTier.SHOP_RODS
        assertEquals(8, shopRods.size)
        assertEquals(
            listOf(
                FishingRodTier.STEEL,
                FishingRodTier.DIAMOND,
                FishingRodTier.ZOMBIE,
                FishingRodTier.GOLDEN,
                FishingRodTier.HEAVENLY,
                FishingRodTier.HELL,
                FishingRodTier.YGGDRASIL,
                FishingRodTier.GOD
            ),
            shopRods
        )
        var prevEase = 0
        var prevPrice = 0
        for (rod in shopRods) {
            assertTrue(
                rod.easeBonusPct in FishingRodTier.MIN_SHOP_EASE_BONUS_PCT..FishingRodTier.MAX_SHOP_EASE_BONUS_PCT,
                "${rod.displayName} ease ${rod.easeBonusPct}% wajib dalam rentang 100%..200%"
            )
            assertTrue(rod.fightEaseMultiplier in 2.0f..3.0f)
            assertTrue(rod.easeBonusPct >= prevEase, "${rod.displayName} harus >= tier sebelumnya")
            assertTrue(rod.priceCoins > prevPrice, "${rod.displayName} harga harus bertingkat")
            prevEase = rod.easeBonusPct
            prevPrice = rod.priceCoins
        }
        assertEquals(100, FishingRodTier.STEEL.easeBonusPct)
        assertEquals(200, FishingRodTier.YGGDRASIL.easeBonusPct)
        assertEquals(200, FishingRodTier.GOD.easeBonusPct)
        assertEquals(0, FishingRodTier.BAMBOO.easeBonusPct)
    }

    @Test
    fun `inventory supports selling fish, buying and equipping 7 rods, and codec roundtrip`() {
        var inv = WorldInventoryState()
            .addFish(FishSpecies.MINNOW, 10)
            .addFish(FishSpecies.TUNA, 2)
            .addFish(FishSpecies.KRAKEN, 1)
            .equipItem(FishSpecies.TUNA.itemId)

        // Jual cepat melindungi Epik & Mitos (Kraken tetap aman di tas!).
        val quickSell = inv.sellAllFish(includeHighRarity = false)
        assertNotNull(quickSell)
        val (afterQuick, soldCount, earnedCoins) = requireNotNull(quickSell)
        assertEquals(12, soldCount)
        assertEquals(10 * FishSpecies.MINNOW.sellPriceCoins + 2 * FishSpecies.TUNA.sellPriceCoins, earnedCoins)
        assertEquals(1, afterQuick.fishCounts[FishSpecies.KRAKEN])
        assertEquals(WorldEquippedItem.DefaultSwords, afterQuick.equippedItem)

        // Saldo 410 cukup untuk beli Steel Rod (250), belum cukup untuk Diamond Rod (750).
        assertNull(afterQuick.buyShopRod(FishingRodTier.DIAMOND))
        val afterSteel = requireNotNull(afterQuick.buyShopRod(FishingRodTier.STEEL))
        assertEquals(earnedCoins - FishingRodTier.STEEL.priceCoins, afterSteel.coins)
        assertTrue(afterSteel.ownsRod(FishingRodTier.STEEL))
        assertEquals(FishingRodTier.STEEL, afterSteel.equippedRodTier)
        assertTrue(afterSteel.isHoldingFishingRod)
        assertNull(afterSteel.buyShopRod(FishingRodTier.STEEL), "Tidak boleh membeli joran yang sudah dimiliki")

        // Roundtrip codec DataStore bebas-refleksi.
        val encodedRods = WorldInventoryCodec.encodeOwnedShopRods(afterSteel.ownedShopRods)
        val decodedRods = WorldInventoryCodec.decodeOwnedShopRods(encodedRods)
        assertEquals(afterSteel.ownedShopRods, decodedRods)
        val sanitized = WorldInventoryCodec.sanitizeEquippedId(
            rawId = FishingRodTier.STEEL.itemId,
            hasFishingRod = false,
            fishCounts = afterSteel.fishCounts,
            ownedShopRods = decodedRods
        )
        assertEquals(FishingRodTier.STEEL.itemId, sanitized)

        // Rak Joran Sarang diperluas: bisa menyimpan & memilih joran mana saja (Bambu maupun joran Mimir Shop).
        val stowedSteel = afterSteel.stowRodToRack(FishingRodTier.STEEL)
        assertTrue(stowedSteel.ownsRod(FishingRodTier.STEEL))
        assertTrue(stowedSteel.isRodOnRack(FishingRodTier.STEEL))
        assertFalse(stowedSteel.isRodInInventory(FishingRodTier.STEEL))
        assertTrue(stowedSteel.hasAnyRodOnRack)
        assertEquals(WorldEquippedItem.DefaultSwords, stowedSteel.equippedItem)
        assertEquals(listOf(FishingRodTier.BAMBOO, FishingRodTier.STEEL), stowedSteel.rackAvailableRods)

        val retrievedSteel = stowedSteel.takeRodFromRack(FishingRodTier.STEEL)
        assertFalse(retrievedSteel.isRodOnRack(FishingRodTier.STEEL))
        assertTrue(retrievedSteel.isRodInInventory(FishingRodTier.STEEL))
        assertEquals(FishingRodTier.STEEL, retrievedSteel.equippedRodTier)
    }

    @Test
    fun `fishing rod passives work mechanically including Yggdrasil winter ice piercing and Devil fishing clips`() {
        val world = RealmLayout.build()
        val shoreX = world.lakeRightWorldX + 24f
        val shoreY = world.lakeSurfaceWorldY

        // 1. Yggdrasil Rod dapat memancing menembus es Musim Salju; Bamboo Rod ditolak!
        val bambooCtrl = FishingController(initialSeed = 101)
        assertEquals(
            FishingCastOutcome.LAKE_FROZEN,
            bambooCtrl.startCast(shoreX, shoreY, world, isLakeFrozen = true, rodTier = FishingRodTier.BAMBOO)
        )
        val yggCtrl = FishingController(initialSeed = 101)
        assertEquals(
            FishingCastOutcome.STARTED,
            yggCtrl.startCast(shoreX, shoreY, world, isLakeFrozen = true, rodTier = FishingRodTier.YGGDRASIL)
        )
        assertEquals("fish_cast", yggCtrl.devilFishingAnimName)

        // 2. Diamond Rod memberi zona tangkap lebih lebar daripada Bamboo Rod.
        val bambooZoneCtrl = FishingController(initialSeed = 42)
        bambooZoneCtrl.startCast(shoreX, shoreY, world, isLakeFrozen = false, rodTier = FishingRodTier.BAMBOO)
        bambooZoneCtrl.forceBiteForTest(FishSpecies.SHARK)
        assertEquals("fish_bite", bambooZoneCtrl.devilFishingAnimName)
        bambooZoneCtrl.onActionPressed()
        assertEquals("fish_fight", bambooZoneCtrl.devilFishingAnimName)

        val diamondCtrl = FishingController(initialSeed = 42)
        diamondCtrl.startCast(shoreX, shoreY, world, isLakeFrozen = false, rodTier = FishingRodTier.DIAMOND)
        diamondCtrl.forceBiteForTest(FishSpecies.SHARK)
        diamondCtrl.onActionPressed()
        assertTrue(diamondCtrl.activeZoneHalfSize > bambooZoneCtrl.activeZoneHalfSize)

        // 3. Steel Rod memperlambat kenaikan tegangan SURGE dibanding Bamboo Rod.
        val steelCtrl = FishingController(initialSeed = 42)
        steelCtrl.startCast(shoreX, shoreY, world, isLakeFrozen = false, rodTier = FishingRodTier.STEEL)
        steelCtrl.forceBiteForTest(FishSpecies.SHARK)
        steelCtrl.onActionPressed()
        steelCtrl.forceSurgeForTest(true)
        bambooZoneCtrl.forceSurgeForTest(true)
        steelCtrl.step(0.1f, shoreX, shoreY, false, true, false, world, 100L, false, reelHeld = true)
        bambooZoneCtrl.step(0.1f, shoreX, shoreY, false, true, false, world, 100L, false, reelHeld = true)
        assertTrue(steelCtrl.lineTension < bambooZoneCtrl.lineTension, "Steel Rod wajib meredam ketegangan SURGE")

        // 4. Golden Rod memberi bonus +50% koin emas langsung saat tangkapan berhasil + memicu animasi fish_catch!
        val goldenCtrl = FishingController(initialSeed = 55)
        goldenCtrl.startCast(shoreX, shoreY, world, isLakeFrozen = false, rodTier = FishingRodTier.GOLDEN)
        goldenCtrl.forceBiteForTest(FishSpecies.TUNA)
        goldenCtrl.onActionPressed()
        var bonusGold = 0
        var caughtFish: FishSpecies? = null
        var elapsedMs = 0L
        for (tick in 0 until 300) {
            elapsedMs += 33L
            if (goldenCtrl.phase == FishingPhase.FIGHTING) goldenCtrl.alignZoneToFishForTest()
            val res = goldenCtrl.step(
                dtSec = 0.033f,
                playerX = shoreX,
                playerY = shoreY,
                playerMovedOrJumped = false,
                isHoldingRod = true,
                isLakeFrozen = false,
                world = world,
                elapsedMs = elapsedMs,
                reduceFlashing = false,
                reelHeld = !goldenCtrl.isFishSurging
            )
            if (res.caughtFish != null) {
                caughtFish = res.caughtFish
                bonusGold = res.bonusCoins
                break
            }
        }
        assertEquals(FishSpecies.TUNA, caughtFish)
        assertEquals(FishSpecies.TUNA.sellPriceCoins / 2, bonusGold)
        assertEquals("fish_catch", goldenCtrl.devilFishingAnimName)

        // 4B. Saat kalah / ikan lepas, Devil masuk klip serius `fish_fail` lalu kembali normal saat bergerak.
        val failCtrl = FishingController(initialSeed = 88)
        failCtrl.startCast(shoreX, shoreY, world, isLakeFrozen = false, rodTier = FishingRodTier.BAMBOO)
        failCtrl.forceBiteForTest(FishSpecies.MINNOW)
        var failMs = 0L
        repeat(60) {
            failMs += 50L
            failCtrl.step(
                dtSec = 0.05f,
                playerX = shoreX,
                playerY = shoreY,
                playerMovedOrJumped = false,
                isHoldingRod = true,
                isLakeFrozen = false,
                world = world,
                elapsedMs = failMs,
                reduceFlashing = false
            )
        }
        assertEquals("fish_fail", failCtrl.devilFishingAnimName)
        failCtrl.step(
            dtSec = 0.05f,
            playerX = shoreX + 6f,
            playerY = shoreY,
            playerMovedOrJumped = true,
            isHoldingRod = true,
            isLakeFrozen = false,
            world = world,
            elapsedMs = failMs + 50L,
            reduceFlashing = false
        )
        assertNull(failCtrl.devilFishingAnimName)

        // 5. Hell Rod meningkatkan peluang monster laut tanpa merusak urutan kelangkaan SAGA (Jörmungandr) < MYTHIC (Kraken < Moby Dick).
        var bambooMonsters = 0
        var hellMonsters = 0
        var hellJormungandr = 0
        var hellKraken = 0
        var hellMoby = 0
        val samples = 20_000
        for (i in 0 until samples) {
            val u = (i + 0.5f) / samples.toFloat()
            val b = FishingController.rollFishForRod(u, FishingRodTier.BAMBOO, isNightOrWeather = false)
            val h = FishingController.rollFishForRod(u, FishingRodTier.HELL, isNightOrWeather = false)
            if (FishingController.isSeaMonster(b) || b == FishSpecies.SHARK) bambooMonsters++
            if (FishingController.isSeaMonster(h) || h == FishSpecies.SHARK) hellMonsters++
            if (h == FishSpecies.JORMUNGANDR) hellJormungandr++
            if (h == FishSpecies.KRAKEN) hellKraken++
            if (h == FishSpecies.MOBY_DICK) hellMoby++
        }
        assertTrue(hellMonsters > bambooMonsters, "Hell Rod wajib meningkatkan rate monster laut")
        assertTrue(hellJormungandr in 1 until hellKraken, "Jörmungandr (SAGA) wajib lebih langka daripada Kraken (MITOS)")
        assertTrue(hellKraken in 1 until hellMoby, "Kraken wajib tetap lebih langka daripada Moby Dick")
    }

    @Test
    fun `five boost baits stay strictly within 100 to 130 percent rate cap, consume 1 per cast, and reset 10 free normal bait at 07_00`() {
        // 1. Verifikasi tepat 5 boost bait dengan batas tegas +100%..+130%.
        val boostBaits = FishingBaitType.BOOST_BAITS
        assertEquals(5, boostBaits.size)
        var prevRate = 0
        for (bait in boostBaits) {
            assertTrue(
                bait.rateBonusPct in FishingBaitType.MIN_BOOST_BAIT_RATE_PCT..FishingBaitType.MAX_BOOST_BAIT_RATE_PCT,
                "${bait.displayName} rate ${bait.rateBonusPct}% wajib dalam rentang 100%..130%"
            )
            assertTrue(bait.rateBonusPct > prevRate)
            assertTrue(bait.rateMultiplier in 2.0f..2.30f)
            prevRate = bait.rateBonusPct
        }
        assertEquals(100, FishingBaitType.GOLDEN_WORM.rateBonusPct)
        assertEquals(130, FishingBaitType.LEVIATHAN_RUNE.rateBonusPct)
        assertEquals(0, FishingBaitType.NORMAL.rateBonusPct)
        assertEquals("0.025%", FishSpecies.KRAKEN.dropRateLabel)

        // 2. Konsumsi tepat 1 umpan per lemparan sampai habis (0 -> tidak bisa melempar lagi!).
        var inv = WorldInventoryState()
        assertEquals(10, inv.baitCount(FishingBaitType.NORMAL))
        repeat(10) {
            val res = inv.consumeOneBait()
            assertNotNull(res)
            inv = requireNotNull(res).first
        }
        assertEquals(0, inv.totalBaitCount)
        assertNull(inv.consumeOneBait(), "Saat umpan 0 wajib menolak konsumsi/lemparan baru")

        // 3. Jadwal reset 07:00 pagi oleh Pak Nelayan (+10 Normal Bait gratis sekali per siklus 07:00).
        val utc = ZoneOffset.UTC
        val before7 = LocalDateTime.of(2026, 12, 20, 6, 59).toInstant(utc).toEpochMilli()
        val at7 = LocalDateTime.of(2026, 12, 20, 7, 0).toInstant(utc).toEpochMilli()
        val keyBefore = DailyBaitResetSchedule.cycleKeyFor(before7, utc)
        val keyAt7 = DailyBaitResetSchedule.cycleKeyFor(at7, utc)
        assertEquals("2026-12-19", keyBefore)
        assertEquals("2026-12-20", keyAt7)

        val claimedYesterday = requireNotNull(inv.claimDailyFreeNormalBait(keyBefore))
        assertEquals(10, claimedYesterday.baitCount(FishingBaitType.NORMAL))
        assertNull(claimedYesterday.claimDailyFreeNormalBait(keyBefore), "Tidak boleh klaim 2x di siklus yang sama")

        val claimedAfter7 = requireNotNull(claimedYesterday.claimDailyFreeNormalBait(keyAt7))
        assertEquals(20, claimedAfter7.baitCount(FishingBaitType.NORMAL))

        // 4. Uji pembelian bait + pengali rate +100%..+130% benar-benar meningkatkan peluang monster & Kraken.
        val withRune = requireNotNull(
            claimedAfter7.addCoins(500).buyBait(
                FishingBaitType.LEVIATHAN_RUNE,
                quantity = 1,
                totalCost = FishingBaitType.LEVIATHAN_RUNE.priceSingleCoins
            )
        )
        assertEquals(FishingBaitType.LEVIATHAN_RUNE, withRune.activeBait)
        val (afterRuneCast, usedBait) = requireNotNull(withRune.consumeOneBait())
        assertEquals(FishingBaitType.LEVIATHAN_RUNE, usedBait)
        assertEquals(0, afterRuneCast.baitCount(FishingBaitType.LEVIATHAN_RUNE))
        assertEquals(FishingBaitType.NORMAL, afterRuneCast.activeBait)

        var normalRare = 0
        var runeRare = 0
        val n = 20_000
        for (i in 0 until n) {
            val u = i.toFloat() / n.toFloat()
            val a = FishingController.rollFishForRodAndBait(u, FishingRodTier.BAMBOO, FishingBaitType.NORMAL, false)
            val b = FishingController.rollFishForRodAndBait(u, FishingRodTier.BAMBOO, FishingBaitType.LEVIATHAN_RUNE, false)
            if (a.rarity.ordinal >= com.roxymayford.roxterm.domain.model.FishRarity.RARE.ordinal) normalRare++
            if (b.rarity.ordinal >= com.roxymayford.roxterm.domain.model.FishRarity.RARE.ordinal) runeRare++
        }
        assertTrue(runeRare > normalRare * 1.9, "Leviathan Rune Bait (+130%) wajib menggandakan rate ikan langka & monster")
        assertTrue(runeRare < normalRare * 2.35, "Bonus rate bait wajib tidak melebihi batas +130%")
    }

    @Test
    fun `converts mythic and saga catches into roaming chibi pets and toggles active state`() {
        assertEquals(8, FishSpecies.CHIBI_PET_SPECIES.size)
        for (species in FishSpecies.CHIBI_PET_SPECIES) {
            assertTrue(species.canConvertToChibiPet)
            assertNotNull(species.chibiPetSpriteId)
        }
        assertFalse(FishSpecies.MOSASAURUS.canConvertToChibiPet)
        assertFalse(FishSpecies.SHARK.canConvertToChibiPet)
        assertFalse(FishSpecies.MINNOW.canConvertToChibiPet)

        var inv = WorldInventoryState()
            .addFish(FishSpecies.SHARK, 2)
            .addFish(FishSpecies.KRAKEN, 1)
            .addFish(FishSpecies.ASPIDOCHELONE, 2)
        // Tidak boleh mengonversi ikan di bawah MITOS
        assertNull(inv.convertFishToChibiPet(FishSpecies.SHARK))
        // Tidak boleh mengonversi spesies MITOS/SAGA jika stok 0
        assertNull(inv.convertFishToChibiPet(FishSpecies.HYDRA))

        // Konversi 1x Kraken -> 0 ekor Kraken tersisa, Pet Chibi Kraken unlock & aktif
        inv = requireNotNull(inv.convertFishToChibiPet(FishSpecies.KRAKEN))
        assertEquals(0, inv.fishCount(FishSpecies.KRAKEN))
        assertTrue(inv.hasChibiPet(FishSpecies.KRAKEN))
        assertTrue(inv.isChibiPetActive(FishSpecies.KRAKEN))
        // Tidak boleh konversi ulang pet yang sudah dimiliki
        assertNull(inv.addFish(FishSpecies.KRAKEN, 1).convertFishToChibiPet(FishSpecies.KRAKEN))

        // Konversi 1x Aspidochelone -> sisa 1 ekor di tas, pet aktif
        inv = requireNotNull(inv.convertFishToChibiPet(FishSpecies.ASPIDOCHELONE))
        assertEquals(1, inv.fishCount(FishSpecies.ASPIDOCHELONE))
        assertTrue(inv.isChibiPetActive(FishSpecies.ASPIDOCHELONE))

        // Toggle SIMPAN / AKTIF
        inv = inv.toggleChibiPetActive(FishSpecies.KRAKEN)
        assertTrue(inv.hasChibiPet(FishSpecies.KRAKEN))
        assertFalse(inv.isChibiPetActive(FishSpecies.KRAKEN))

        // Verifikasi AmbientAnimalNpcController menambah pet aktif di indeks >= 9 tanpa menggeser 9 NPC bawaan
        val world = com.roxymayford.roxterm.ui.world.tile.RealmLayout.build()
        val npcCtrl = AmbientAnimalNpcController()
        npcCtrl.update(world, 0.016f, 16L, activeChibiPets = inv.activeChibiPets)
        assertEquals(10, npcCtrl.npcs.size)
        assertEquals("pet_aspidochelone", npcCtrl.npcs[9].spriteId)
        assertTrue(npcCtrl.npcs[9].isChibiPet)
        assertTrue(npcCtrl.npcs[9].isEarthResident)

        // Aktifkan kembali Kraken -> 11 NPC
        inv = inv.toggleChibiPetActive(FishSpecies.KRAKEN)
        npcCtrl.update(world, 0.016f, 32L, activeChibiPets = inv.activeChibiPets)
        assertEquals(11, npcCtrl.npcs.size)
        assertEquals(
            setOf("pet_aspidochelone", "pet_kraken"),
            npcCtrl.npcs.drop(9).map { it.spriteId }.toSet()
        )
    }

    @Test
    fun `god rod and god bait each give 7x mythic and saga rate and stack additively to 14x not 49x`() {
        assertEquals(7f, FishingController.mythicSagaRateMultiplier(FishingRodTier.GOD, FishingBaitType.NORMAL))
        assertEquals(7f, FishingController.mythicSagaRateMultiplier(FishingRodTier.BAMBOO, FishingBaitType.GOD_BAIT))
        assertEquals(14f, FishingController.mythicSagaRateMultiplier(FishingRodTier.GOD, FishingBaitType.GOD_BAIT))

        // Verifikasi sampling penuh 20.000 bucket eksak (0.005% resolusi setelah nerf -2x):
        val samples = 20_000
        var baseMythicSaga = 0
        var godRodOnly = 0
        var godBaitOnly = 0
        var godStacked = 0
        for (i in 0 until samples) {
            val u = (i + 0.5f) / samples.toFloat()
            val b = FishingController.rollFishForRodAndBait(u, FishingRodTier.BAMBOO, FishingBaitType.NORMAL, false)
            val r = FishingController.rollFishForRodAndBait(u, FishingRodTier.GOD, FishingBaitType.NORMAL, false)
            val ba = FishingController.rollFishForRodAndBait(u, FishingRodTier.BAMBOO, FishingBaitType.GOD_BAIT, false)
            val s = FishingController.rollFishForRodAndBait(u, FishingRodTier.GOD, FishingBaitType.GOD_BAIT, false)
            if (b.rarity.ordinal >= com.roxymayford.roxterm.domain.model.FishRarity.MYTHIC.ordinal) baseMythicSaga++
            if (r.rarity.ordinal >= com.roxymayford.roxterm.domain.model.FishRarity.MYTHIC.ordinal) godRodOnly++
            if (ba.rarity.ordinal >= com.roxymayford.roxterm.domain.model.FishRarity.MYTHIC.ordinal) godBaitOnly++
            if (s.rarity.ordinal >= com.roxymayford.roxterm.domain.model.FishRarity.MYTHIC.ordinal) godStacked++
        }
        assertEquals(123, baseMythicSaga)
        assertEquals(123 * 7, godRodOnly, "God Rod wajib tepat 7x rate MITOS & SAGA")
        assertEquals(123 * 7, godBaitOnly, "God Bait wajib tepat 7x rate MITOS & SAGA")
        assertEquals(123 * 14, godStacked, "God Rod + God Bait wajib tepat 14x aditif (BUKAN 49x!)")

        // Verifikasi buff tambahan God Rod (nyala malam, tembus es, 2x gold, 35% double catch, zona terlebar)
        assertTrue(FishingRodTier.GOD.glowsAtNight)
        assertTrue(FishingRodTier.GOD.canFishFrozenLake)
        assertEquals(100, FishingRodTier.GOD.goldBonusPct)
        assertEquals(0.35f, FishingRodTier.GOD.doubleCatchChance)
        assertTrue(FishingRodTier.GOD.surgeTensionMult < FishingRodTier.STEEL.surgeTensionMult)
        assertTrue(FishingRodTier.GOD.catchZoneBonusMult > FishingRodTier.DIAMOND.catchZoneBonusMult)
        assertTrue(FishingRodTier.GOD.waitTimeMult < FishingRodTier.YGGDRASIL.waitTimeMult)
    }

    @Test
    fun `fishing wait delay spans 5 seconds to 5 minutes and mythic or saga fights last over 1 minute scaled by difficulty`() {
        // 1. Uji rentang delay lemparan acak: tepat 5 detik .. 5 menit (300 detik), tidak pernah < 5 detik walau God Rod!
        assertEquals(5.0f, FishingController.computeWaitTargetSec(0f, FishingRodTier.BAMBOO), 0.01f)
        assertEquals(300.0f, FishingController.computeWaitTargetSec(1f, FishingRodTier.BAMBOO), 0.01f)
        assertEquals(5.0f, FishingController.computeWaitTargetSec(0f, FishingRodTier.GOD), 0.01f)
        val godMaxWait = FishingController.computeWaitTargetSec(1f, FishingRodTier.GOD)
        assertEquals(5.0f + 295.0f / 3.0f, godMaxWait, 0.05f, "God Rod (+200% = 3x speed) maks delay wajib 103.33s")

        // 2. Uji durasi pertarungan 8 Boss MITOS & SAGA walau memakai God Rod + tracking sempurna:
        //    SEMUA wajib >= 60 detik, dan Aspidochelone (SAGA tersulit) jauh lebih lama dari Megalodon (MITOS)!
        val world = RealmLayout.build()
        val shoreX = world.lakeRightWorldX + 24f
        val shoreY = world.lakeSurfaceWorldY
        val orderedBosses = listOf(
            FishSpecies.MEGALODON,
            FishSpecies.MOBY_DICK,
            FishSpecies.KRAKEN,
            FishSpecies.LEVIATHAN,
            FishSpecies.JORMUNGANDR,
            FishSpecies.HYDRA,
            FishSpecies.UMIBOZU,
            FishSpecies.ASPIDOCHELONE
        )
        val durations = LinkedHashMap<FishSpecies, Float>()
        for (boss in orderedBosses) {
            val ctrl = FishingController(initialSeed = 42)
            assertEquals(
                FishingCastOutcome.STARTED,
                ctrl.startCast(shoreX, shoreY, world, isLakeFrozen = false, rodTier = FishingRodTier.GOD)
            )
            ctrl.forceBiteForTest(boss)
            ctrl.onActionPressed()
            var fightSec = 0f
            var elapsedMs = 0L
            var caught: FishSpecies? = null
            for (tick in 0 until 5_000) {
                elapsedMs += 50L
                if (ctrl.phase == FishingPhase.FIGHTING) {
                    fightSec += 0.05f
                    ctrl.alignZoneToFishForTest()
                }
                val res = ctrl.step(
                    dtSec = 0.05f,
                    playerX = shoreX,
                    playerY = shoreY,
                    playerMovedOrJumped = false,
                    isHoldingRod = true,
                    isLakeFrozen = false,
                    world = world,
                    elapsedMs = elapsedMs,
                    reduceFlashing = false,
                    reelHeld = !ctrl.isFishSurging
                )
                if (res.caughtFish != null) {
                    caught = res.caughtFish
                    break
                }
            }
            assertEquals(boss, caught, "${boss.displayName} harus berhasil tertangkap dalam simulasi pertarungan epik")
            assertTrue(
                fightSec >= 60f,
                "${boss.displayName} wajib berlangsung minimal >= 60 detik walau pakai God Rod (aktual ${fightSec}s)"
            )
            durations[boss] = fightSec
        }
        assertTrue(
            durations.getValue(FishSpecies.ASPIDOCHELONE) > durations.getValue(FishSpecies.KRAKEN) &&
                durations.getValue(FishSpecies.KRAKEN) > durations.getValue(FishSpecies.MEGALODON),
            "Durasi pertarungan harus diskalakan dari tingkat kesulitan: Megalodon < Kraken < Aspidochelone ($durations)"
        )
    }

    @Test
    fun `baits boost bite speed from 100 to 500 percent and overlays or bot navigation never cancel active fishing`() {
        // 1. Verifikasi buff kecepatan sambaran umpan (+100%..+500% = 2x..6x lebih cepat nyamber!)
        val speedBaits = FishingBaitType.SPEED_BUFF_BAITS
        assertEquals(6, speedBaits.size)
        var prevSpeed = 0
        for (bait in speedBaits) {
            assertTrue(
                bait.biteSpeedBonusPct in FishingBaitType.MIN_BITE_SPEED_BONUS_PCT..FishingBaitType.MAX_BITE_SPEED_BONUS_PCT,
                "${bait.displayName} speed ${bait.biteSpeedBonusPct}% wajib dalam rentang 100%..500%"
            )
            assertTrue(bait.biteSpeedBonusPct > prevSpeed)
            prevSpeed = bait.biteSpeedBonusPct
        }
        assertEquals(100, FishingBaitType.GOLDEN_WORM.biteSpeedBonusPct)
        assertEquals(500, FishingBaitType.GOD_BAIT.biteSpeedBonusPct)
        assertEquals(0, FishingBaitType.NORMAL.biteSpeedBonusPct)

        val waitNormalMax = FishingController.computeWaitTargetSec(1f, FishingRodTier.BAMBOO, FishingBaitType.NORMAL)
        val waitWormMax = FishingController.computeWaitTargetSec(1f, FishingRodTier.BAMBOO, FishingBaitType.GOLDEN_WORM)
        val waitGodMax = FishingController.computeWaitTargetSec(1f, FishingRodTier.BAMBOO, FishingBaitType.GOD_BAIT)
        val waitSteelNormal = FishingController.computeWaitTargetSec(1f, FishingRodTier.STEEL, FishingBaitType.NORMAL)
        val waitGodRodAndBait = FishingController.computeWaitTargetSec(1f, FishingRodTier.GOD, FishingBaitType.GOD_BAIT)
        assertEquals(300.0f, waitNormalMax, 0.01f)
        assertEquals(5.0f + 295.0f / 2.0f, waitWormMax, 0.05f)
        assertEquals(5.0f + 295.0f / 6.0f, waitGodMax, 0.05f)
        assertEquals(5.0f + 295.0f / 2.0f, waitSteelNormal, 0.05f)
        assertEquals(5.0f + 295.0f / 8.0f, waitGodRodAndBait, 0.05f)
        assertEquals(5.0f, FishingController.computeWaitTargetSec(0f, FishingRodTier.GOD, FishingBaitType.GOD_BAIT), 0.01f)

        // 1b. Verifikasi seluruh 8 joran toko punya buff kecepatan sambaran dalam rentang tegas 100%..200%
        var prevRodSpeed = 0
        for (rod in FishingRodTier.SHOP_RODS) {
            assertTrue(
                rod.biteSpeedBonusPct in FishingRodTier.MIN_SHOP_BITE_SPEED_BONUS_PCT..FishingRodTier.MAX_SHOP_BITE_SPEED_BONUS_PCT,
                "${rod.displayName} speed ${rod.biteSpeedBonusPct}% wajib dalam rentang 100%..200%"
            )
            assertTrue(rod.biteSpeedBonusPct > prevRodSpeed)
            prevRodSpeed = rod.biteSpeedBonusPct
        }
        assertEquals(100, FishingRodTier.STEEL.biteSpeedBonusPct)
        assertEquals(200, FishingRodTier.GOD.biteSpeedBonusPct)
        assertEquals(0, FishingRodTier.BAMBOO.biteSpeedBonusPct)

        // 2. Membuka Mimir Shop / Bot Modal (isOverlayPaused = true) atau keluar ke Terminal Bot
        //    (pauseForRouteExit) TIDAK boleh membatalkan pancing aktif!
        val world = RealmLayout.build()
        val shoreX = world.lakeRightWorldX + 24f
        val shoreY = world.lakeSurfaceWorldY
        val sim = WorldSimulationState()
        assertEquals(
            FishingCastOutcome.STARTED,
            sim.fishingController.startCast(
                playerX = shoreX,
                playerY = shoreY,
                world = world,
                isLakeFrozen = false,
                rodTier = FishingRodTier.GOD,
                baitType = FishingBaitType.GOD_BAIT
            )
        )
        // Jalankan sampai fase WAITING
        var elapsedMs = 0L
        repeat(20) {
            elapsedMs += 33L
            sim.fishingController.step(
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
        }
        assertEquals(FishingPhase.WAITING, sim.fishingController.phase)

        // Simulasi buka Bot -> pindah ke Terminal -> pauseForRouteExit() TIDAK membatalkan pancing!
        sim.pauseForRouteExit()
        assertTrue(sim.fishingController.isActive, "Keluar rute ke Bot Terminal wajib mempertahankan pancing aktif")
        assertEquals(FishingPhase.WAITING, sim.fishingController.phase)

        // Simulasi buka Mimir Shop / Bot Modal lama (melebihi waitTargetSec) -> tetap WAITING & tidak lepas!
        sim.fishingController.advanceBackgroundWaiting(400f)
        assertEquals(FishingPhase.WAITING, sim.fishingController.phase)
        repeat(60) {
            elapsedMs += 50L
            sim.fishingController.step(
                dtSec = 0.05f,
                playerX = shoreX,
                playerY = shoreY,
                playerMovedOrJumped = true,
                isHoldingRod = true,
                isLakeFrozen = false,
                world = world,
                elapsedMs = elapsedMs,
                reduceFlashing = false,
                isOverlayPaused = true
            )
        }
        assertEquals(FishingPhase.WAITING, sim.fishingController.phase, "Saat Mimir Shop/Bot terbuka pancing tidak boleh batal atau timeout")

        // Tutup modal -> langsung menyambar (BITE) dalam beberapa frame!
        var bitAfterClose = false
        repeat(10) {
            elapsedMs += 50L
            val r = sim.fishingController.step(
                dtSec = 0.05f,
                playerX = shoreX,
                playerY = shoreY,
                playerMovedOrJumped = false,
                isHoldingRod = true,
                isLakeFrozen = false,
                world = world,
                elapsedMs = elapsedMs,
                reduceFlashing = false,
                isOverlayPaused = false
            )
            if (r.biteTriggered || sim.fishingController.phase == FishingPhase.BITE) {
                bitAfterClose = true
            }
        }
        assertTrue(bitAfterClose, "Setelah menutup Mimir Shop/Bot, ikan siap langsung menyambar")
    }
}
