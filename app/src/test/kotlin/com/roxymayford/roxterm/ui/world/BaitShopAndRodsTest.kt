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
    fun `all 7 shop rods stay strictly within 100 to 200 percent fight ease cap with distinct meta`() {
        val shopRods = FishingRodTier.SHOP_RODS
        assertEquals(7, shopRods.size)
        assertEquals(
            listOf(
                FishingRodTier.STEEL,
                FishingRodTier.DIAMOND,
                FishingRodTier.ZOMBIE,
                FishingRodTier.GOLDEN,
                FishingRodTier.HEAVENLY,
                FishingRodTier.HELL,
                FishingRodTier.YGGDRASIL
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
            assertTrue(rod.easeBonusPct > prevEase, "${rod.displayName} harus lebih tinggi dari tier sebelumnya")
            assertTrue(rod.priceCoins > prevPrice, "${rod.displayName} harga harus bertingkat")
            prevEase = rod.easeBonusPct
            prevPrice = rod.priceCoins
        }
        assertEquals(100, FishingRodTier.STEEL.easeBonusPct)
        assertEquals(200, FishingRodTier.YGGDRASIL.easeBonusPct)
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

        // 5. Hell Rod meningkatkan peluang monster laut tanpa merusak status Kraken sebagai yang paling langka.
        var bambooMonsters = 0
        var hellMonsters = 0
        var hellKraken = 0
        var hellMoby = 0
        val samples = 10_000
        for (i in 0 until samples) {
            val u = i.toFloat() / samples.toFloat()
            val b = FishingController.rollFishForRod(u, FishingRodTier.BAMBOO, isNightOrWeather = false)
            val h = FishingController.rollFishForRod(u, FishingRodTier.HELL, isNightOrWeather = false)
            if (FishingController.isSeaMonster(b) || b == FishSpecies.SHARK) bambooMonsters++
            if (FishingController.isSeaMonster(h) || h == FishSpecies.SHARK) hellMonsters++
            if (h == FishSpecies.KRAKEN) hellKraken++
            if (h == FishSpecies.MOBY_DICK) hellMoby++
        }
        assertTrue(hellMonsters > bambooMonsters, "Hell Rod wajib meningkatkan rate monster laut")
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
        assertEquals("0.05%", FishSpecies.KRAKEN.dropRateLabel)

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
}
