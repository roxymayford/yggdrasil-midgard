package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable

/**
 * Tingkat kelangkaan ikan hasil memancing di Danau Bumi dengan warna bingkai & lencana kontras tinggi.
 */
enum class FishRarity(
    val label: String,
    val borderColorArgb: Long,
    val badgeBgArgb: Long
) {
    COMMON(
        label = "BIASA",
        borderColorArgb = 0xFF8AA0B8L,
        badgeBgArgb = 0xFF1F2A3AL
    ),
    UNCOMMON(
        label = "UNIK",
        borderColorArgb = 0xFF7BF08CL,
        badgeBgArgb = 0xFF183626L
    ),
    RARE(
        label = "LANGKA",
        borderColorArgb = 0xFF54A8FFL,
        badgeBgArgb = 0xFF162C4AL
    ),
    EPIC(
        label = "EPIK",
        borderColorArgb = 0xFFB072FFL,
        badgeBgArgb = 0xFF2D1B4AL
    ),
    MYTHIC(
        label = "MITOS",
        borderColorArgb = 0xFFFFC82EL,
        badgeBgArgb = 0xFF4A1822L
    )
}

/**
 * Daftar 11 spesies ikan & monster laut pixel-art Danau Bumi dengan tabel bobot probabilitas persis
 * `1000 / 1000` (`100.0%`) dan skala proporsional realistis:
 * - `Kraken` (`0.1%`, 1/1000 — Mythic, 288×144 sebesar penuh Danau!)
 * - `Moby Dick` (`0.5%`, 5/1000 — Mythic, 224×104)
 * - `Megalodon` (`0.6%`, 6/1000 — Mythic, 192×96)
 * - `Mosasaurus` (`0.8%`, 8/1000 — Epic, 176×64)
 * - `Hiu` (`1%`, 10/1000 — Epic, 104×52)
 * - `Ikan Tuna` (`2%`, 20/1000 — Rare, 64×32)
 * - `Ikan Mas` (`10%`, 100/1000 — Uncommon, 24×24)
 * - `Ikan Mujair` (`11%`, 110/1000 — Uncommon, 32×32)
 * - `Ikan Lele` (`20%`, 200/1000 — Common, 30×30)
 * - `Ikan Sarden` (`25%`, 250/1000 — Common, 19×19)
 * - `Ikan Teri` (`29%`, 290/1000 — Common, 14×14)
 */
enum class FishSpecies(
    val itemId: String,
    val displayName: String,
    val rarity: FishRarity,
    val weightPermille: Int,
    val dropRateLabel: String,
    val bitesToConsume: Int,
    val worldReelingWidthPx: Float,
    val worldReelingHeightPx: Float,
    val worldHeldWidthPx: Float,
    val worldHeldHeightPx: Float,
    val worldDiningWidthPx: Float,
    val worldDiningHeightPx: Float,
    val fightZoneHalfSize: Float,
    val fightAgility: Float,
    val fightCatchRatePerSec: Float,
    val fightDrainRatePerSec: Float,
    val fightSurgeIntervalSec: Float
) {
    KRAKEN(
        itemId = "fish_kraken",
        displayName = "Kraken",
        rarity = FishRarity.MYTHIC,
        weightPermille = 1,
        dropRateLabel = "0.1%",
        bitesToConsume = 7,
        worldReelingWidthPx = 288f,
        worldReelingHeightPx = 144f,
        worldHeldWidthPx = 52f,
        worldHeldHeightPx = 52f,
        worldDiningWidthPx = 46f,
        worldDiningHeightPx = 46f,
        fightZoneHalfSize = 0.088f,
        fightAgility = 1.32f,
        fightCatchRatePerSec = 0.115f,
        fightDrainRatePerSec = 0.17f,
        fightSurgeIntervalSec = 1.65f
    ),
    MOBY_DICK(
        itemId = "fish_moby_dick",
        displayName = "Moby Dick",
        rarity = FishRarity.MYTHIC,
        weightPermille = 5,
        dropRateLabel = "0.5%",
        bitesToConsume = 7,
        worldReelingWidthPx = 224f,
        worldReelingHeightPx = 104f,
        worldHeldWidthPx = 94f,
        worldHeldHeightPx = 44f,
        worldDiningWidthPx = 70f,
        worldDiningHeightPx = 33f,
        fightZoneHalfSize = 0.092f,
        fightAgility = 1.24f,
        fightCatchRatePerSec = 0.125f,
        fightDrainRatePerSec = 0.165f,
        fightSurgeIntervalSec = 1.75f
    ),
    MEGALODON(
        itemId = "fish_megalodon",
        displayName = "Megalodon",
        rarity = FishRarity.MYTHIC,
        weightPermille = 6,
        dropRateLabel = "0.6%",
        bitesToConsume = 6,
        worldReelingWidthPx = 192f,
        worldReelingHeightPx = 96f,
        worldHeldWidthPx = 90f,
        worldHeldHeightPx = 45f,
        worldDiningWidthPx = 68f,
        worldDiningHeightPx = 34f,
        fightZoneHalfSize = 0.095f,
        fightAgility = 1.28f,
        fightCatchRatePerSec = 0.13f,
        fightDrainRatePerSec = 0.16f,
        fightSurgeIntervalSec = 1.80f
    ),
    MOSASAURUS(
        itemId = "fish_mosasaurus",
        displayName = "Mosasaurus",
        rarity = FishRarity.EPIC,
        weightPermille = 8,
        dropRateLabel = "0.8%",
        bitesToConsume = 6,
        worldReelingWidthPx = 176f,
        worldReelingHeightPx = 64f,
        worldHeldWidthPx = 86f,
        worldHeldHeightPx = 32f,
        worldDiningWidthPx = 64f,
        worldDiningHeightPx = 24f,
        fightZoneHalfSize = 0.098f,
        fightAgility = 1.22f,
        fightCatchRatePerSec = 0.14f,
        fightDrainRatePerSec = 0.155f,
        fightSurgeIntervalSec = 1.90f
    ),
    SHARK(
        itemId = "fish_shark",
        displayName = "Hiu",
        rarity = FishRarity.EPIC,
        weightPermille = 10,
        dropRateLabel = "1%",
        bitesToConsume = 5,
        worldReelingWidthPx = 104f,
        worldReelingHeightPx = 52f,
        worldHeldWidthPx = 74f,
        worldHeldHeightPx = 37f,
        worldDiningWidthPx = 54f,
        worldDiningHeightPx = 27f,
        fightZoneHalfSize = 0.10f,
        fightAgility = 1.15f,
        fightCatchRatePerSec = 0.15f,
        fightDrainRatePerSec = 0.15f,
        fightSurgeIntervalSec = 2.0f
    ),
    TUNA(
        itemId = "fish_tuna",
        displayName = "Ikan Tuna",
        rarity = FishRarity.RARE,
        weightPermille = 20,
        dropRateLabel = "2%",
        bitesToConsume = 4,
        worldReelingWidthPx = 64f,
        worldReelingHeightPx = 32f,
        worldHeldWidthPx = 46f,
        worldHeldHeightPx = 23f,
        worldDiningWidthPx = 40f,
        worldDiningHeightPx = 20f,
        fightZoneHalfSize = 0.115f,
        fightAgility = 0.95f,
        fightCatchRatePerSec = 0.19f,
        fightDrainRatePerSec = 0.135f,
        fightSurgeIntervalSec = 2.6f
    ),
    GOLDFISH(
        itemId = "fish_goldfish",
        displayName = "Ikan Mas",
        rarity = FishRarity.UNCOMMON,
        weightPermille = 100,
        dropRateLabel = "10%",
        bitesToConsume = 3,
        worldReelingWidthPx = 24f,
        worldReelingHeightPx = 24f,
        worldHeldWidthPx = 20f,
        worldHeldHeightPx = 20f,
        worldDiningWidthPx = 18f,
        worldDiningHeightPx = 18f,
        fightZoneHalfSize = 0.135f,
        fightAgility = 0.74f,
        fightCatchRatePerSec = 0.23f,
        fightDrainRatePerSec = 0.115f,
        fightSurgeIntervalSec = 3.6f
    ),
    CARP(
        itemId = "fish_carp",
        displayName = "Ikan Mujair",
        rarity = FishRarity.UNCOMMON,
        weightPermille = 110,
        dropRateLabel = "11%",
        bitesToConsume = 3,
        worldReelingWidthPx = 32f,
        worldReelingHeightPx = 32f,
        worldHeldWidthPx = 27f,
        worldHeldHeightPx = 27f,
        worldDiningWidthPx = 24f,
        worldDiningHeightPx = 24f,
        fightZoneHalfSize = 0.14f,
        fightAgility = 0.68f,
        fightCatchRatePerSec = 0.25f,
        fightDrainRatePerSec = 0.11f,
        fightSurgeIntervalSec = 3.8f
    ),
    CATFISH(
        itemId = "fish_catfish",
        displayName = "Ikan Lele",
        rarity = FishRarity.COMMON,
        weightPermille = 200,
        dropRateLabel = "20%",
        bitesToConsume = 2,
        worldReelingWidthPx = 30f,
        worldReelingHeightPx = 30f,
        worldHeldWidthPx = 25f,
        worldHeldHeightPx = 25f,
        worldDiningWidthPx = 22f,
        worldDiningHeightPx = 22f,
        fightZoneHalfSize = 0.15f,
        fightAgility = 0.60f,
        fightCatchRatePerSec = 0.28f,
        fightDrainRatePerSec = 0.10f,
        fightSurgeIntervalSec = 0f
    ),
    SARDINE(
        itemId = "fish_sardine",
        displayName = "Ikan Sarden",
        rarity = FishRarity.COMMON,
        weightPermille = 250,
        dropRateLabel = "25%",
        bitesToConsume = 2,
        worldReelingWidthPx = 19f,
        worldReelingHeightPx = 19f,
        worldHeldWidthPx = 16f,
        worldHeldHeightPx = 16f,
        worldDiningWidthPx = 15f,
        worldDiningHeightPx = 15f,
        fightZoneHalfSize = 0.16f,
        fightAgility = 0.50f,
        fightCatchRatePerSec = 0.32f,
        fightDrainRatePerSec = 0.095f,
        fightSurgeIntervalSec = 0f
    ),
    MINNOW(
        itemId = "fish_minnow",
        displayName = "Ikan Teri",
        rarity = FishRarity.COMMON,
        weightPermille = 290,
        dropRateLabel = "29%",
        bitesToConsume = 2,
        worldReelingWidthPx = 14f,
        worldReelingHeightPx = 14f,
        worldHeldWidthPx = 12f,
        worldHeldHeightPx = 12f,
        worldDiningWidthPx = 12f,
        worldDiningHeightPx = 12f,
        fightZoneHalfSize = 0.17f,
        fightAgility = 0.42f,
        fightCatchRatePerSec = 0.36f,
        fightDrainRatePerSec = 0.09f,
        fightSurgeIntervalSec = 0f
    );

    companion object {
        private val byItemId: Map<String, FishSpecies> = entries.associateBy { it.itemId }

        /** Mengembalikan [FishSpecies] berdasarkan [itemId] atau `null` bila bukan item ikan. */
        fun fromItemId(itemId: String?): FishSpecies? = if (itemId == null) null else byItemId[itemId]
    }
}

/**
 * Mesin pengundian drop rate ikan murni & deterministik berbasis satuan permille (`0..999`).
 */
object FishDropTable {

    const val TOTAL_WEIGHT_PERMILLE: Int = 1_000

    /**
     * Memilih satu [FishSpecies] dari bilangan bulat [rollZeroTo999] (`0..999` di-clamp aman).
     *
     * Rentang inklusif:
     * - `0` -> Kraken (`0.1%`)
     * - `1..5` -> Moby Dick (`0.5%`)
     * - `6..11` -> Megalodon (`0.6%`)
     * - `12..19` -> Mosasaurus (`0.8%`)
     * - `20..29` -> Hiu (`1%`)
     * - `30..49` -> Ikan Tuna (`2%`)
     * - `50..149` -> Ikan Mas (`10%`)
     * - `150..259` -> Ikan Mujair (`11%`)
     * - `260..459` -> Ikan Lele (`20%`)
     * - `460..709` -> Ikan Sarden (`25%`)
     * - `710..999` -> Ikan Teri (`29%`)
     */
    fun roll(rollZeroTo999: Int): FishSpecies {
        val clamped = rollZeroTo999.coerceIn(0, TOTAL_WEIGHT_PERMILLE - 1)
        var cumulative = 0
        for (species in FishSpecies.entries) {
            cumulative += species.weightPermille
            if (clamped < cumulative) {
                return species
            }
        }
        return FishSpecies.MINNOW
    }

    /** Memilih satu [FishSpecies] dari nilai acak pecahan [unitFloat] (`0f..<1f`). */
    fun rollUnit(unitFloat: Float): FishSpecies {
        val safe = unitFloat.coerceIn(0f, 0.999999f)
        return roll((safe * TOTAL_WEIGHT_PERMILLE).toInt())
    }
}

/**
 * Item yang sedang dipegang di tangan Devil dari kotak Inventory bergaya Growtopia.
 */
sealed interface WorldEquippedItem {
    val itemId: String
    val displayName: String

    data object DefaultSwords : WorldEquippedItem {
        override val itemId: String = WorldInventoryCodec.ITEM_DEFAULT_SWORDS
        override val displayName: String = "Pedang Ganda"
    }

    data object FishingRod : WorldEquippedItem {
        override val itemId: String = WorldInventoryCodec.ITEM_FISHING_ROD
        override val displayName: String = "Pancingan"
    }

    data class HeldFish(val species: FishSpecies) : WorldEquippedItem {
        override val itemId: String = species.itemId
        override val displayName: String = species.displayName
    }
}

/**
 * Representasi satu kotak item pada grid/hotbar Inventory bergaya Growtopia.
 */
@Immutable
data class GrowtopiaInventorySlot(
    val itemId: String,
    val displayName: String,
    val count: Int,
    val isStackable: Boolean,
    val isEquipped: Boolean,
    val rarity: FishRarity? = null,
    val dropRateLabel: String? = null,
    val fishSpecies: FishSpecies? = null
)

/**
 * State immutable penuh kotak Inventory pemain (Pedang Default, Pancingan dari rak Sarang, & seluruh tangkapan ikan).
 */
@Immutable
data class WorldInventoryState(
    val hasFishingRod: Boolean = false,
    val equippedItemId: String = WorldInventoryCodec.ITEM_DEFAULT_SWORDS,
    val fishCounts: Map<FishSpecies, Int> = emptyMap()
) {
    /** Mengembalikan item aktif yang benar-benar valid dimiliki pemain (fallback aman ke [WorldEquippedItem.DefaultSwords]). */
    val equippedItem: WorldEquippedItem
        get() {
            if (equippedItemId == WorldInventoryCodec.ITEM_FISHING_ROD && hasFishingRod) {
                return WorldEquippedItem.FishingRod
            }
            val fish = FishSpecies.fromItemId(equippedItemId)
            if (fish != null && (fishCounts[fish] ?: 0) > 0) {
                return WorldEquippedItem.HeldFish(fish)
            }
            return WorldEquippedItem.DefaultSwords
        }

    val isHoldingDefaultSwords: Boolean
        get() = equippedItem is WorldEquippedItem.DefaultSwords

    val isHoldingFishingRod: Boolean
        get() = equippedItem is WorldEquippedItem.FishingRod

    val heldFishSpecies: FishSpecies?
        get() = (equippedItem as? WorldEquippedItem.HeldFish)?.species

    val totalFishCount: Int
        get() = fishCounts.values.sum()

    /** Mengambil pancingan dari rak di Sarang dan langsung memegangnya agar siap dipakai memancing. */
    fun pickupFishingRod(): WorldInventoryState = copy(
        hasFishingRod = true,
        equippedItemId = WorldInventoryCodec.ITEM_FISHING_ROD
    )

    /** Menaruh kembali pancingan ke rak di Sarang dan mengembalikan pegangan ke Pedang Default bila sedang dipakai. */
    fun stowFishingRod(): WorldInventoryState = copy(
        hasFishingRod = false,
        equippedItemId = if (equippedItemId == WorldInventoryCodec.ITEM_FISHING_ROD) {
            WorldInventoryCodec.ITEM_DEFAULT_SWORDS
        } else {
            equippedItemId
        }
    )

    /** Memilih item [itemId] dari kotak Inventory; menolak item yang belum dimiliki dengan menjaga state aman. */
    fun equipItem(itemId: String): WorldInventoryState {
        return when {
            itemId == WorldInventoryCodec.ITEM_DEFAULT_SWORDS -> copy(equippedItemId = itemId)
            itemId == WorldInventoryCodec.ITEM_FISHING_ROD && hasFishingRod -> copy(equippedItemId = itemId)
            FishSpecies.fromItemId(itemId)?.let { (fishCounts[it] ?: 0) > 0 } == true -> copy(equippedItemId = itemId)
            else -> this
        }
    }

    /** Menambahkan hasil tangkapan [species] sebanyak [delta] (dibatasi `999` per spesies). */
    fun addFish(species: FishSpecies, delta: Int = 1): WorldInventoryState {
        if (delta <= 0) return this
        val updated = LinkedHashMap(fishCounts)
        val nextCount = ((updated[species] ?: 0) + delta).coerceIn(1, MAX_FISH_STACK)
        updated[species] = nextCount
        return copy(fishCounts = updated)
    }

    /**
     * Mengambil 1 ekor [species] untuk ditaruh di Tempat Makan NPC; mengembalikan `null` jika stok kosong.
     * Jika ekor terakhir dari ikan yang sedang dipegang habis, otomatis kembali ke Pedang Default.
     */
    fun consumeFish(species: FishSpecies): WorldInventoryState? {
        val current = fishCounts[species] ?: 0
        if (current <= 0) return null
        val updated = LinkedHashMap(fishCounts)
        val remaining = current - 1
        if (remaining > 0) {
            updated[species] = remaining
        } else {
            updated.remove(species)
        }
        val nextEquipped = if (remaining == 0 && equippedItemId == species.itemId) {
            WorldInventoryCodec.ITEM_DEFAULT_SWORDS
        } else {
            equippedItemId
        }
        return copy(
            equippedItemId = nextEquipped,
            fishCounts = updated
        )
    }

    /** Menyusun daftar slot kotak Inventory bergaya Growtopia: Pedang Default, Pancingan (bila diambil), lalu ikan. */
    fun buildGrowtopiaSlots(): List<GrowtopiaInventorySlot> {
        val activeId = equippedItem.itemId
        val slots = ArrayList<GrowtopiaInventorySlot>(FishSpecies.entries.size + 2)
        slots.add(
            GrowtopiaInventorySlot(
                itemId = WorldInventoryCodec.ITEM_DEFAULT_SWORDS,
                displayName = "Pedang Ganda",
                count = 1,
                isStackable = false,
                isEquipped = activeId == WorldInventoryCodec.ITEM_DEFAULT_SWORDS
            )
        )
        if (hasFishingRod) {
            slots.add(
                GrowtopiaInventorySlot(
                    itemId = WorldInventoryCodec.ITEM_FISHING_ROD,
                    displayName = "Pancingan",
                    count = 1,
                    isStackable = false,
                    isEquipped = activeId == WorldInventoryCodec.ITEM_FISHING_ROD
                )
            )
        }
        for (species in FishSpecies.entries) {
            val count = fishCounts[species] ?: 0
            if (count > 0) {
                slots.add(
                    GrowtopiaInventorySlot(
                        itemId = species.itemId,
                        displayName = species.displayName,
                        count = count,
                        isStackable = true,
                        isEquipped = activeId == species.itemId,
                        rarity = species.rarity,
                        dropRateLabel = species.dropRateLabel,
                        fishSpecies = species
                    )
                )
            }
        }
        return slots
    }

    companion object {
        const val MAX_FISH_STACK: Int = 999
    }
}

/**
 * Codec deterministik bebas-refleksi (aman terhadap R8 release minify) untuk menyimpan
 * & memulihkan isi kotak Inventory ikan di `WorldPreferencesDataStore`.
 */
object WorldInventoryCodec {
    const val ITEM_DEFAULT_SWORDS = "default_swords"
    const val ITEM_FISHING_ROD = "fishing_rod"

    /** Menyandikan peta jumlah ikan menjadi string ringkas deterministik `"fish_goldfish:2,fish_minnow:5"`. */
    fun encodeFishCounts(counts: Map<FishSpecies, Int>): String {
        if (counts.isEmpty()) return ""
        val sb = StringBuilder()
        for (species in FishSpecies.entries) {
            val qty = (counts[species] ?: 0).coerceIn(0, WorldInventoryState.MAX_FISH_STACK)
            if (qty > 0) {
                if (sb.isNotEmpty()) sb.append(',')
                sb.append(species.itemId).append(':').append(qty)
            }
        }
        return sb.toString()
    }

    /** Memulihkan peta jumlah ikan dari string tersimpan dengan mengabaikan token cacat secara aman. */
    fun decodeFishCounts(raw: String?): Map<FishSpecies, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<FishSpecies, Int>()
        for (token in raw.split(',')) {
            val sep = token.indexOf(':')
            if (sep <= 0 || sep >= token.lastIndex) continue
            val id = token.substring(0, sep).trim()
            val qty = token.substring(sep + 1).trim().toIntOrNull() ?: continue
            val species = FishSpecies.fromItemId(id) ?: continue
            if (qty > 0) {
                result[species] = qty.coerceAtMost(WorldInventoryState.MAX_FISH_STACK)
            }
        }
        return result
    }

    /** Memvalidasi `equippedItemId` agar selalu jatuh kembali ke item valid yang dimiliki pemain. */
    fun sanitizeEquippedId(rawId: String?, hasFishingRod: Boolean, fishCounts: Map<FishSpecies, Int>): String {
        if (rawId == ITEM_FISHING_ROD && hasFishingRod) return ITEM_FISHING_ROD
        val fish = FishSpecies.fromItemId(rawId)
        if (fish != null && (fishCounts[fish] ?: 0) > 0) return fish.itemId
        return ITEM_DEFAULT_SWORDS
    }
}
