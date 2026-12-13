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
 * Daftar 8 spesies ikan pixel-art Danau Bumi dengan tabel bobot probabilitas persis `1000 / 1000` (`100.0%`):
 * - `Kraken` (`0.1%`, 1/1000 — Mythic)
 * - `Hiu` (`1.0%`, 10/1000 — Epic)
 * - `Ikan Tuna` (`2.0%`, 20/1000 — Rare)
 * - `Ikan Mas` (`10.0%`, 100/1000 — Uncommon)
 * - `Ikan Mujair` (`11.9%`, 119/1000 — Uncommon)
 * - `Ikan Lele` (`20.0%`, 200/1000 — Common)
 * - `Ikan Sarden` (`25.0%`, 250/1000 — Common)
 * - `Ikan Teri` (`30.0%`, 300/1000 — Common)
 */
enum class FishSpecies(
    val itemId: String,
    val displayName: String,
    val rarity: FishRarity,
    val weightPermille: Int,
    val dropRateLabel: String,
    val bitesToConsume: Int
) {
    KRAKEN(
        itemId = "fish_kraken",
        displayName = "Kraken",
        rarity = FishRarity.MYTHIC,
        weightPermille = 1,
        dropRateLabel = "0.1%",
        bitesToConsume = 7
    ),
    SHARK(
        itemId = "fish_shark",
        displayName = "Hiu",
        rarity = FishRarity.EPIC,
        weightPermille = 10,
        dropRateLabel = "1%",
        bitesToConsume = 5
    ),
    TUNA(
        itemId = "fish_tuna",
        displayName = "Ikan Tuna",
        rarity = FishRarity.RARE,
        weightPermille = 20,
        dropRateLabel = "2%",
        bitesToConsume = 4
    ),
    GOLDFISH(
        itemId = "fish_goldfish",
        displayName = "Ikan Mas",
        rarity = FishRarity.UNCOMMON,
        weightPermille = 100,
        dropRateLabel = "10%",
        bitesToConsume = 3
    ),
    CARP(
        itemId = "fish_carp",
        displayName = "Ikan Mujair",
        rarity = FishRarity.UNCOMMON,
        weightPermille = 119,
        dropRateLabel = "11.9%",
        bitesToConsume = 3
    ),
    CATFISH(
        itemId = "fish_catfish",
        displayName = "Ikan Lele",
        rarity = FishRarity.COMMON,
        weightPermille = 200,
        dropRateLabel = "20%",
        bitesToConsume = 2
    ),
    SARDINE(
        itemId = "fish_sardine",
        displayName = "Ikan Sarden",
        rarity = FishRarity.COMMON,
        weightPermille = 250,
        dropRateLabel = "25%",
        bitesToConsume = 2
    ),
    MINNOW(
        itemId = "fish_minnow",
        displayName = "Ikan Teri",
        rarity = FishRarity.COMMON,
        weightPermille = 300,
        dropRateLabel = "30%",
        bitesToConsume = 2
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
     * - `1..10` -> Hiu (`1.0%`)
     * - `11..30` -> Ikan Tuna (`2.0%`)
     * - `31..130` -> Ikan Mas (`10.0%`)
     * - `131..249` -> Ikan Mujair (`11.9%`)
     * - `250..449` -> Ikan Lele (`20.0%`)
     * - `450..699` -> Ikan Sarden (`25.0%`)
     * - `700..999` -> Ikan Teri (`30.0%`)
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
