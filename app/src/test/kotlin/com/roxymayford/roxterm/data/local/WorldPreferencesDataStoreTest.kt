package com.roxymayford.roxterm.data.local

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.domain.model.FishingBaitType
import com.roxymayford.roxterm.domain.model.FishingRodTier
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.SeasonOverrideMode
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldEquippedItem
import com.roxymayford.roxterm.domain.model.WorldInventoryCodec
import com.roxymayford.roxterm.domain.model.WorldInventoryState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

/**
 * Pengujian unit persistensi [WorldPreferencesDataStore] untuk tingkat HD Shader (`Off..Max`),
 * opsi Post-FX & Cuaca mode `MAX`, serta 3 toggle aksesibilitas/kontrol dunia.
 */
class WorldPreferencesDataStoreTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `defaults to BALANCED shader and persists all world and MAX preferences`() = runTest {
        val storeFile = tempDir.resolve("world_prefs.preferences_pb").toFile()
        val store = WorldPreferencesDataStore(
            produceFile = { storeFile },
            dispatchers = testDispatchers,
            scope = backgroundScope
        )

        val initial = store.preferencesFlow.first()
        assertEquals(HdShaderLevel.BALANCED, initial.hdShaderLevel)
        assertFalse(initial.reduceFlashing)
        assertFalse(initial.reduceCameraShake)
        assertFalse(initial.leftHandedDpad)
        assertTrue(initial.cinematicPostFxEnabled)
        assertEquals(WeatherOverrideMode.AUTO, initial.weatherOverrideMode)
        assertEquals(SeasonOverrideMode.AUTO, initial.seasonOverrideMode)
        assertEquals(0L, initial.seasonAnchorEpochMs)
        assertTrue(initial.worldHeaderHiddenByDefault)
        assertTrue(initial.worldInventoryHiddenByDefault)
        assertEquals("GRAFIK", initial.settingsLastTab)

        // Jangkar 7-hari musim hanya ditulis sekali dan tidak tertimpa saat aplikasi dibuka ulang.
        val firstAnchor = store.ensureSeasonAnchorInitialized(1_750_000_000_000L)
        assertEquals(1_750_000_000_000L, firstAnchor)
        val secondAnchor = store.ensureSeasonAnchorInitialized(1_750_100_000_000L)
        assertEquals(1_750_000_000_000L, secondAnchor)

        store.setHdShaderLevel(HdShaderLevel.EXTREME)
        assertEquals(HdShaderLevel.EXTREME, store.preferencesFlow.first().hdShaderLevel)

        store.setHdShaderLevel(HdShaderLevel.MAX)
        store.setReduceFlashing(true)
        store.setReduceCameraShake(true)
        store.setLeftHandedDpad(true)
        store.setCinematicPostFxEnabled(false)
        store.setWeatherOverrideMode(WeatherOverrideMode.RAIN)
        store.setSeasonOverrideMode(SeasonOverrideMode.WINTER)

        val updated = store.preferencesFlow.first()
        assertEquals(HdShaderLevel.MAX, updated.hdShaderLevel)
        assertTrue(updated.reduceFlashing)
        assertTrue(updated.reduceCameraShake)
        assertTrue(updated.leftHandedDpad)
        assertFalse(updated.cinematicPostFxEnabled)
        assertEquals(WeatherOverrideMode.RAIN, updated.weatherOverrideMode)
        assertEquals(SeasonOverrideMode.WINTER, updated.seasonOverrideMode)
        assertEquals(1_750_000_000_000L, updated.seasonAnchorEpochMs)

        store.setHdShaderLevel(HdShaderLevel.OFF)
        store.setWeatherOverrideMode(WeatherOverrideMode.CLEAR)
        store.setWorldHeaderHiddenByDefault(false)
        store.setWorldInventoryHiddenByDefault(false)
        store.setSettingsLastTab("FILE")
        val afterReset = store.preferencesFlow.first()
        assertEquals(HdShaderLevel.OFF, afterReset.hdShaderLevel)
        assertEquals(WeatherOverrideMode.CLEAR, afterReset.weatherOverrideMode)
        assertFalse(afterReset.worldHeaderHiddenByDefault)
        assertFalse(afterReset.worldInventoryHiddenByDefault)
        assertEquals("FILE", afterReset.settingsLastTab)

        // Persistensi kotak Inventory Growtopia (pancingan, item terpegang, & stok ikan).
        assertFalse(afterReset.inventoryState.hasFishingRod)
        assertEquals(WorldEquippedItem.DefaultSwords, afterReset.inventoryState.equippedItem)
        val populatedInventory = WorldInventoryState()
            .pickupFishingRod()
            .addFish(FishSpecies.GOLDFISH, 3)
            .addFish(FishSpecies.SHARK, 1)
            .addFish(FishSpecies.KRAKEN, 1)
            .equipItem(FishSpecies.GOLDFISH.itemId)
        store.setInventoryState(populatedInventory)

        val restoredInv = store.preferencesFlow.first().inventoryState
        assertTrue(restoredInv.hasFishingRod)
        assertEquals(WorldEquippedItem.HeldFish(FishSpecies.GOLDFISH), restoredInv.equippedItem)
        assertEquals(3, restoredInv.fishCounts[FishSpecies.GOLDFISH])
        assertEquals(1, restoredInv.fishCounts[FishSpecies.SHARK])
        assertEquals(1, restoredInv.fishCounts[FishSpecies.KRAKEN])

        // Kembalikan pancingan ke rak & pegang pedang default -> tersimpan persisten.
        val stowed = restoredInv.stowFishingRod().equipItem(WorldInventoryCodec.ITEM_DEFAULT_SWORDS)
        store.setInventoryState(stowed)
        val afterStow = store.preferencesFlow.first().inventoryState
        assertFalse(afterStow.hasFishingRod)
        assertEquals(WorldEquippedItem.DefaultSwords, afterStow.equippedItem)

        // Persistensi koin emas, joran toko Bait Shop, stok umpan, & kunci reset 07:00.
        val withShopRods = requireNotNull(
            requireNotNull(
                requireNotNull(afterStow.addCoins(10_000).buyShopRod(FishingRodTier.DIAMOND))
                    .buyShopRod(FishingRodTier.YGGDRASIL)
            ).buyBait(FishingBaitType.LEVIATHAN_RUNE, quantity = 5, totalCost = FishingBaitType.LEVIATHAN_RUNE.pricePack5Coins)
        )
        val withClaim = requireNotNull(withShopRods.claimDailyFreeNormalBait("2026-12-20"))
        val withChibiPets = requireNotNull(
            requireNotNull(
                withClaim
                    .addFish(FishSpecies.ASPIDOCHELONE, 1)
                    .addFish(FishSpecies.KRAKEN, 1)
                    .convertFishToChibiPet(FishSpecies.ASPIDOCHELONE)
            ).convertFishToChibiPet(FishSpecies.KRAKEN)
        ).toggleChibiPetActive(FishSpecies.KRAKEN)
        store.setInventoryState(withChibiPets)
        val restoredShop = store.preferencesFlow.first().inventoryState
        assertEquals(
            10_000 - FishingRodTier.DIAMOND.priceCoins - FishingRodTier.YGGDRASIL.priceCoins -
                FishingBaitType.LEVIATHAN_RUNE.pricePack5Coins,
            restoredShop.coins
        )
        assertTrue(restoredShop.ownsRod(FishingRodTier.DIAMOND))
        assertTrue(restoredShop.ownsRod(FishingRodTier.YGGDRASIL))
        assertEquals(FishingRodTier.YGGDRASIL, restoredShop.equippedRodTier)
        assertEquals(5, restoredShop.baitCount(FishingBaitType.LEVIATHAN_RUNE))
        assertEquals(20, restoredShop.baitCount(FishingBaitType.NORMAL))
        assertEquals(FishingBaitType.LEVIATHAN_RUNE, restoredShop.selectedBait)
        assertEquals("2026-12-20", restoredShop.lastFreeBaitResetKey)
        assertEquals(setOf(FishSpecies.ASPIDOCHELONE, FishSpecies.KRAKEN), restoredShop.unlockedChibiPets)
        assertEquals(setOf(FishSpecies.ASPIDOCHELONE), restoredShop.activeChibiPets)
    }
}
