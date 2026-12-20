package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import java.time.Instant
import java.time.ZoneId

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
    ),
    SAGA(
        label = "SAGA",
        borderColorArgb = 0xFF3BF5C8L,
        badgeBgArgb = 0xFF0E3A36L
    )
}

/**
 * Gaya memegang ikan di tangan Devil berdasarkan skala ukuran asli spesiesnya:
 * - [ONE_HAND_SMALL]: Ikan kecil (`14..32 px`) dipegang santai dengan 1 tangan depan.
 * - [TWO_HAND_HUG]: Ikan besar (`64..104 px`, Tuna & Hiu) dipeluk dengan 2 tangan di depan dada.
 * - [OVERHEAD_COLOSSAL]: Monster laut raksasa (`176..224 px`, Mosasaurus/Megalodon/Moby Dick) diangkat tinggi di atas kepala dengan 2 tangan!
 * - [KRAKEN_ATLAS]: **Kraken kolosal (`256×128 px`)** dipanggul/diangkat ala Raja Iblis di atas bahu & mahkota dengan tentakel melilit lengan!
 */
enum class FishHoldStyle(
    val idleClipName: String,
    val walkClipName: String
) {
    ONE_HAND_SMALL("hold_small_idle", "hold_small_walk"),
    TWO_HAND_HUG("hold_medium_idle", "hold_medium_walk"),
    OVERHEAD_COLOSSAL("hold_giant_idle", "hold_giant_walk"),
    KRAKEN_ATLAS("hold_kraken_idle", "hold_kraken_walk")
}

/**
 * Daftar 11 spesies ikan & monster laut pixel-art Danau Bumi dengan tabel bobot probabilitas persis
 * `2000 / 2000` (`100.00%`, resolusi `0.05%`) dan skala proporsional realistis:
 * - `Kraken` (`0.05%`, 1/2000 — Mythic, 288×144 sebesar penuh Danau!)
 * - `Moby Dick` (`0.5%`, 10/2000 — Mythic, 224×104)
 * - `Megalodon` (`0.6%`, 12/2000 — Mythic, 192×96)
 * - `Mosasaurus` (`0.8%`, 16/2000 — Epic, 176×64)
 * - `Hiu` (`1%`, 20/2000 — Epic, 104×52)
 * - `Ikan Tuna` (`2%`, 40/2000 — Rare, 64×32)
 * - `Ikan Mas` (`10%`, 200/2000 — Uncommon, 24×24)
 * - `Ikan Mujair` (`11%`, 220/2000 — Uncommon, 32×32)
 * - `Ikan Lele` (`20%`, 400/2000 — Common, 30×30)
 * - `Ikan Sarden` (`25%`, 500/2000 — Common, 19×19)
 * - `Ikan Teri` (`29.05%`, 581/2000 — Common, 14×14)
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
    val fightSurgeIntervalSec: Float,
    val sellPriceCoins: Int
) {
    ASPIDOCHELONE(
        itemId = "fish_aspidochelone",
        displayName = "Aspidochelone",
        rarity = FishRarity.SAGA,
        weightPermille = 1,
        dropRateLabel = "0.005%",
        bitesToConsume = 8,
        worldReelingWidthPx = 320f,
        worldReelingHeightPx = 176f,
        worldHeldWidthPx = 320f,
        worldHeldHeightPx = 224f,
        worldDiningWidthPx = 68f,
        worldDiningHeightPx = 44f,
        fightZoneHalfSize = 0.051f,
        fightAgility = 1.65f,
        fightCatchRatePerSec = 0.0062f,
        fightDrainRatePerSec = 0.019f,
        fightSurgeIntervalSec = 1.38f,
        sellPriceCoins = 32_000
    ),
    UMIBOZU(
        itemId = "fish_umibozu",
        displayName = "Umibozu",
        rarity = FishRarity.SAGA,
        weightPermille = 1,
        dropRateLabel = "0.005%",
        bitesToConsume = 8,
        worldReelingWidthPx = 320f,
        worldReelingHeightPx = 176f,
        worldHeldWidthPx = 320f,
        worldHeldHeightPx = 176f,
        worldDiningWidthPx = 64f,
        worldDiningHeightPx = 36f,
        fightZoneHalfSize = 0.052f,
        fightAgility = 1.66f,
        fightCatchRatePerSec = 0.0068f,
        fightDrainRatePerSec = 0.020f,
        fightSurgeIntervalSec = 1.40f,
        sellPriceCoins = 30_000
    ),
    HYDRA(
        itemId = "fish_hydra",
        displayName = "Hydra",
        rarity = FishRarity.SAGA,
        weightPermille = 1,
        dropRateLabel = "0.005%",
        bitesToConsume = 8,
        worldReelingWidthPx = 320f,
        worldReelingHeightPx = 160f,
        worldHeldWidthPx = 320f,
        worldHeldHeightPx = 160f,
        worldDiningWidthPx = 68f,
        worldDiningHeightPx = 34f,
        fightZoneHalfSize = 0.053f,
        fightAgility = 1.64f,
        fightCatchRatePerSec = 0.0074f,
        fightDrainRatePerSec = 0.022f,
        fightSurgeIntervalSec = 1.42f,
        sellPriceCoins = 28_000
    ),
    JORMUNGANDR(
        itemId = "fish_jormungandr",
        displayName = "Jörmungandr",
        rarity = FishRarity.SAGA,
        weightPermille = 1,
        dropRateLabel = "0.005%",
        bitesToConsume = 8,
        worldReelingWidthPx = 288f,
        worldReelingHeightPx = 112f,
        worldHeldWidthPx = 288f,
        worldHeldHeightPx = 112f,
        worldDiningWidthPx = 76f,
        worldDiningHeightPx = 30f,
        fightZoneHalfSize = 0.054f,
        fightAgility = 1.62f,
        fightCatchRatePerSec = 0.0080f,
        fightDrainRatePerSec = 0.024f,
        fightSurgeIntervalSec = 1.45f,
        sellPriceCoins = 25_000
    ),
    LEVIATHAN(
        itemId = "fish_leviathan",
        displayName = "Leviathan",
        rarity = FishRarity.MYTHIC,
        weightPermille = 4,
        dropRateLabel = "0.02%",
        bitesToConsume = 7,
        worldReelingWidthPx = 320f,
        worldReelingHeightPx = 144f,
        worldHeldWidthPx = 320f,
        worldHeldHeightPx = 144f,
        worldDiningWidthPx = 72f,
        worldDiningHeightPx = 32f,
        fightZoneHalfSize = 0.058f,
        fightAgility = 1.56f,
        fightCatchRatePerSec = 0.0092f,
        fightDrainRatePerSec = 0.026f,
        fightSurgeIntervalSec = 1.50f,
        sellPriceCoins = 12_000
    ),
    KRAKEN(
        itemId = "fish_kraken",
        displayName = "Kraken",
        rarity = FishRarity.MYTHIC,
        weightPermille = 5,
        dropRateLabel = "0.025%",
        bitesToConsume = 7,
        worldReelingWidthPx = 288f,
        worldReelingHeightPx = 144f,
        worldHeldWidthPx = 256f,
        worldHeldHeightPx = 128f,
        worldDiningWidthPx = 46f,
        worldDiningHeightPx = 46f,
        fightZoneHalfSize = 0.060f,
        fightAgility = 1.52f,
        fightCatchRatePerSec = 0.0102f,
        fightDrainRatePerSec = 0.028f,
        fightSurgeIntervalSec = 1.55f,
        sellPriceCoins = 8_000
    ),
    MOBY_DICK(
        itemId = "fish_moby_dick",
        displayName = "Moby Dick",
        rarity = FishRarity.MYTHIC,
        weightPermille = 50,
        dropRateLabel = "0.25%",
        bitesToConsume = 7,
        worldReelingWidthPx = 224f,
        worldReelingHeightPx = 104f,
        worldHeldWidthPx = 224f,
        worldHeldHeightPx = 104f,
        worldDiningWidthPx = 70f,
        worldDiningHeightPx = 33f,
        fightZoneHalfSize = 0.062f,
        fightAgility = 1.48f,
        fightCatchRatePerSec = 0.0112f,
        fightDrainRatePerSec = 0.030f,
        fightSurgeIntervalSec = 1.65f,
        sellPriceCoins = 2_400
    ),
    MEGALODON(
        itemId = "fish_megalodon",
        displayName = "Megalodon",
        rarity = FishRarity.MYTHIC,
        weightPermille = 60,
        dropRateLabel = "0.3%",
        bitesToConsume = 6,
        worldReelingWidthPx = 192f,
        worldReelingHeightPx = 96f,
        worldHeldWidthPx = 192f,
        worldHeldHeightPx = 96f,
        worldDiningWidthPx = 68f,
        worldDiningHeightPx = 34f,
        fightZoneHalfSize = 0.066f,
        fightAgility = 1.44f,
        fightCatchRatePerSec = 0.0124f,
        fightDrainRatePerSec = 0.032f,
        fightSurgeIntervalSec = 1.70f,
        sellPriceCoins = 1_500
    ),
    MOSASAURUS(
        itemId = "fish_mosasaurus",
        displayName = "Mosasaurus",
        rarity = FishRarity.EPIC,
        weightPermille = 160,
        dropRateLabel = "0.8%",
        bitesToConsume = 6,
        worldReelingWidthPx = 176f,
        worldReelingHeightPx = 64f,
        worldHeldWidthPx = 176f,
        worldHeldHeightPx = 64f,
        worldDiningWidthPx = 64f,
        worldDiningHeightPx = 24f,
        fightZoneHalfSize = 0.070f,
        fightAgility = 1.38f,
        fightCatchRatePerSec = 0.115f,
        fightDrainRatePerSec = 0.19f,
        fightSurgeIntervalSec = 1.80f,
        sellPriceCoins = 900
    ),
    SHARK(
        itemId = "fish_shark",
        displayName = "Hiu",
        rarity = FishRarity.EPIC,
        weightPermille = 200,
        dropRateLabel = "1%",
        bitesToConsume = 5,
        worldReelingWidthPx = 104f,
        worldReelingHeightPx = 52f,
        worldHeldWidthPx = 104f,
        worldHeldHeightPx = 52f,
        worldDiningWidthPx = 54f,
        worldDiningHeightPx = 27f,
        fightZoneHalfSize = 0.074f,
        fightAgility = 1.30f,
        fightCatchRatePerSec = 0.125f,
        fightDrainRatePerSec = 0.185f,
        fightSurgeIntervalSec = 1.90f,
        sellPriceCoins = 450
    ),
    TUNA(
        itemId = "fish_tuna",
        displayName = "Ikan Tuna",
        rarity = FishRarity.RARE,
        weightPermille = 400,
        dropRateLabel = "2%",
        bitesToConsume = 4,
        worldReelingWidthPx = 64f,
        worldReelingHeightPx = 32f,
        worldHeldWidthPx = 64f,
        worldHeldHeightPx = 32f,
        worldDiningWidthPx = 40f,
        worldDiningHeightPx = 20f,
        fightZoneHalfSize = 0.082f,
        fightAgility = 1.12f,
        fightCatchRatePerSec = 0.145f,
        fightDrainRatePerSec = 0.175f,
        fightSurgeIntervalSec = 2.4f,
        sellPriceCoins = 180
    ),
    GOLDFISH(
        itemId = "fish_goldfish",
        displayName = "Ikan Mas",
        rarity = FishRarity.UNCOMMON,
        weightPermille = 2_000,
        dropRateLabel = "10%",
        bitesToConsume = 3,
        worldReelingWidthPx = 24f,
        worldReelingHeightPx = 24f,
        worldHeldWidthPx = 24f,
        worldHeldHeightPx = 24f,
        worldDiningWidthPx = 18f,
        worldDiningHeightPx = 18f,
        fightZoneHalfSize = 0.090f,
        fightAgility = 0.94f,
        fightCatchRatePerSec = 0.17f,
        fightDrainRatePerSec = 0.16f,
        fightSurgeIntervalSec = 3.2f,
        sellPriceCoins = 60
    ),
    CARP(
        itemId = "fish_carp",
        displayName = "Ikan Mujair",
        rarity = FishRarity.UNCOMMON,
        weightPermille = 2_200,
        dropRateLabel = "11%",
        bitesToConsume = 3,
        worldReelingWidthPx = 32f,
        worldReelingHeightPx = 32f,
        worldHeldWidthPx = 32f,
        worldHeldHeightPx = 32f,
        worldDiningWidthPx = 24f,
        worldDiningHeightPx = 24f,
        fightZoneHalfSize = 0.094f,
        fightAgility = 0.88f,
        fightCatchRatePerSec = 0.18f,
        fightDrainRatePerSec = 0.155f,
        fightSurgeIntervalSec = 3.5f,
        sellPriceCoins = 30
    ),
    CATFISH(
        itemId = "fish_catfish",
        displayName = "Ikan Lele",
        rarity = FishRarity.COMMON,
        weightPermille = 4_000,
        dropRateLabel = "20%",
        bitesToConsume = 2,
        worldReelingWidthPx = 30f,
        worldReelingHeightPx = 30f,
        worldHeldWidthPx = 30f,
        worldHeldHeightPx = 30f,
        worldDiningWidthPx = 22f,
        worldDiningHeightPx = 22f,
        fightZoneHalfSize = 0.100f,
        fightAgility = 0.80f,
        fightCatchRatePerSec = 0.20f,
        fightDrainRatePerSec = 0.15f,
        fightSurgeIntervalSec = 0f,
        sellPriceCoins = 18
    ),
    SARDINE(
        itemId = "fish_sardine",
        displayName = "Ikan Sarden",
        rarity = FishRarity.COMMON,
        weightPermille = 5_000,
        dropRateLabel = "25%",
        bitesToConsume = 2,
        worldReelingWidthPx = 19f,
        worldReelingHeightPx = 19f,
        worldHeldWidthPx = 19f,
        worldHeldHeightPx = 19f,
        worldDiningWidthPx = 15f,
        worldDiningHeightPx = 15f,
        fightZoneHalfSize = 0.106f,
        fightAgility = 0.70f,
        fightCatchRatePerSec = 0.22f,
        fightDrainRatePerSec = 0.145f,
        fightSurgeIntervalSec = 0f,
        sellPriceCoins = 10
    ),
    MINNOW(
        itemId = "fish_minnow",
        displayName = "Ikan Teri",
        rarity = FishRarity.COMMON,
        weightPermille = 5_917,
        dropRateLabel = "29.585%",
        bitesToConsume = 2,
        worldReelingWidthPx = 14f,
        worldReelingHeightPx = 14f,
        worldHeldWidthPx = 14f,
        worldHeldHeightPx = 14f,
        worldDiningWidthPx = 12f,
        worldDiningHeightPx = 12f,
        fightZoneHalfSize = 0.112f,
        fightAgility = 0.62f,
        fightCatchRatePerSec = 0.25f,
        fightDrainRatePerSec = 0.14f,
        fightSurgeIntervalSec = 0f,
        sellPriceCoins = 5
    );

    /** True untuk 5 boss kolosal yang muncul spektakuler sebesar danau saat dipancing. */
    val isLakeBoss: Boolean
        get() = this == ASPIDOCHELONE || this == UMIBOZU || this == HYDRA || this == LEVIATHAN || this == KRAKEN

    /** True untuk seluruh spesies MITOS dan SAGA yang bisa di-convert di Mimir Shop menjadi Pet Chibi. */
    val canConvertToChibiPet: Boolean
        get() = rarity.ordinal >= FishRarity.MYTHIC.ordinal

    /** ID sprite karakter 32-frame di `assets/characters/pet_*` bagi spesies MITOS & SAGA, atau `null`. */
    val chibiPetSpriteId: String?
        get() = when (this) {
            ASPIDOCHELONE -> "pet_aspidochelone"
            UMIBOZU -> "pet_umibozu"
            HYDRA -> "pet_hydra"
            JORMUNGANDR -> "pet_jormungandr"
            LEVIATHAN -> "pet_leviathan"
            KRAKEN -> "pet_kraken"
            MOBY_DICK -> "pet_moby_dick"
            MEGALODON -> "pet_megalodon"
            else -> null
        }

    /** Gaya memegang ikan sesuai skala ukuran asli spesiesnya. */
    val holdStyle: FishHoldStyle
        get() = when (this) {
            ASPIDOCHELONE,
            UMIBOZU,
            HYDRA,
            LEVIATHAN,
            KRAKEN -> FishHoldStyle.KRAKEN_ATLAS
            JORMUNGANDR,
            MOBY_DICK,
            MEGALODON,
            MOSASAURUS -> FishHoldStyle.OVERHEAD_COLOSSAL
            SHARK,
            TUNA -> FishHoldStyle.TWO_HAND_HUG
            GOLDFISH,
            CARP,
            CATFISH,
            SARDINE,
            MINNOW -> FishHoldStyle.ONE_HAND_SMALL
        }

    companion object {
        private val byItemId: Map<String, FishSpecies> = entries.associateBy { it.itemId }

        /** Daftar 8 spesies MITOS & SAGA yang dapat dikonversi menjadi Pet Chibi di Mimir Shop. */
        val CHIBI_PET_SPECIES: List<FishSpecies> = entries.filter { it.canConvertToChibiPet }

        /** Mengembalikan [FishSpecies] berdasarkan [itemId] atau `null` bila bukan item ikan. */
        fun fromItemId(itemId: String?): FishSpecies? = if (itemId == null) null else byItemId[itemId]
    }
}

/**
 * Mesin pengundian drop rate ikan murni & deterministik berbasis satuan `0.01%` (`0..9999`).
 */
object FishDropTable {

    const val TOTAL_WEIGHT_PERMILLE: Int = 20_000

    /**
     * Memilih satu [FishSpecies] dari bilangan bulat [rollZeroTo9999] (`0..9999` di-clamp aman).
     *
     * Rentang inklusif:
     * - `0` -> Aspidochelone (`0.01%`, SAGA)
     * - `1` -> Umibozu (`0.01%`, SAGA)
     * - `2` -> Hydra (`0.01%`, SAGA)
     * - `3` -> Jörmungandr (`0.01%`, SAGA)
     * - `4..7` -> Leviathan (`0.04%`, MYTHIC)
     * - `8..12` -> Kraken (`0.05%`, MYTHIC)
     * - `13..62` -> Moby Dick (`0.5%`, MYTHIC)
     * - `63..122` -> Megalodon (`0.6%`, MYTHIC)
     * - `123..202` -> Mosasaurus (`0.8%`, EPIC)
     * - `203..302` -> Hiu (`1%`, EPIC)
     * - `303..502` -> Ikan Tuna (`2%`, RARE)
     * - `503..1502` -> Ikan Mas (`10%`, UNCOMMON)
     * - `1503..2602` -> Ikan Mujair (`11%`, UNCOMMON)
     * - `2603..4602` -> Ikan Lele (`20%`, COMMON)
     * - `4603..7102` -> Ikan Sarden (`25%`, COMMON)
     * - `7103..9999` -> Ikan Teri (`28.97%`, COMMON)
     */
    fun roll(rollZeroTo9999: Int): FishSpecies {
        val clamped = rollZeroTo9999.coerceIn(0, TOTAL_WEIGHT_PERMILLE - 1)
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
 * Jadwal reset umpan gratis harian dari **Pak Nelayan** setiap pukul **`07:00` pagi** waktu lokal:
 * memberikan `10x Normal Bait` gratis sekali per siklus 07:00–07:00 berikutnya.
 */
object DailyBaitResetSchedule {
    const val DAILY_FREE_NORMAL_BAIT_AMOUNT: Int = 10
    const val RESET_HOUR_LOCAL: Int = 7

    /**
     * Menghasilkan kunci siklus harian (`"YYYY-MM-DD"`) yang berganti tepat pada pukul `07:00` lokal
     * (pukul `06:59` masih memakai siklus kemarin; pukul `07:00` langsung masuk siklus baru).
     */
    fun cycleKeyFor(nowEpochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val shifted = Instant.ofEpochMilli(nowEpochMs)
            .atZone(zoneId)
            .minusHours(RESET_HOUR_LOCAL.toLong())
        return shifted.toLocalDate().toString()
    }

    /** Mengembalikan `true` bila pemain berhak mengklaim `10x Normal Bait` gratis untuk siklus hari ini. */
    fun canClaimFreeDailyBait(lastClaimedCycleKey: String, currentCycleKey: String): Boolean =
        currentCycleKey.isNotBlank() && lastClaimedCycleKey != currentCycleKey
}

/**
 * Daftar umpan pancing: `1` **Normal Bait** (gratis 10x setiap jam 07:00 dari Pak Nelayan)
 * ditambah **`5` jenis Bait penambah persentase/rate** dengan batas tegas **`+100%` sampai `+130%`**.
 * Setiap lemparan pancing mengonsumsi tepat `1` umpan!
 */
enum class FishingBaitType(
    val itemId: String,
    val displayName: String,
    val rarity: FishRarity,
    val isBoostBait: Boolean,
    val rateBonusPct: Int,
    val biteSpeedBonusPct: Int,
    val priceSingleCoins: Int,
    val pricePack5Coins: Int,
    val hookColorArgb: Long,
    val description: String
) {
    NORMAL(
        itemId = "bait_normal",
        displayName = "Normal Bait",
        rarity = FishRarity.COMMON,
        isBoostBait = false,
        rateBonusPct = 0,
        biteSpeedBonusPct = 0,
        priceSingleCoins = 5,
        pricePack5Coins = 20,
        hookColorArgb = 0xFFFF7A5CL,
        description = "Umpan cacing standar • Gratis 10x setiap reset jam 07:00 pagi dari Pak Nelayan."
    ),
    GOLDEN_WORM(
        itemId = "bait_worm",
        displayName = "Golden Worm Bait",
        rarity = FishRarity.UNCOMMON,
        isBoostBait = true,
        rateBonusPct = 100,
        biteSpeedBonusPct = 100,
        priceSingleCoins = 25,
        pricePack5Coins = 110,
        hookColorArgb = 0xFFFFC82EL,
        description = "+100% rate & +100% kecepatan sambaran • Cacing emas berkilau favorit danau."
    ),
    GLOWING_SHRIMP(
        itemId = "bait_shrimp",
        displayName = "Glowing Shrimp Bait",
        rarity = FishRarity.RARE,
        isBoostBait = true,
        rateBonusPct = 108,
        biteSpeedBonusPct = 160,
        priceSingleCoins = 45,
        pricePack5Coins = 200,
        hookColorArgb = 0xFF6AC0EEL,
        description = "+108% rate & +160% kecepatan sambaran • Udang biru bercahaya penarik Hiu & Tuna."
    ),
    DEEP_SQUID(
        itemId = "bait_squid",
        displayName = "Deep Squid Bait",
        rarity = FishRarity.EPIC,
        isBoostBait = true,
        rateBonusPct = 115,
        biteSpeedBonusPct = 230,
        priceSingleCoins = 75,
        pricePack5Coins = 340,
        hookColorArgb = 0xFF8F5CE6L,
        description = "+115% rate & +230% kecepatan sambaran • Cumi laut dalam kesukaan Mosasaurus & Megalodon."
    ),
    ABYSSAL_MEAT(
        itemId = "bait_blood",
        displayName = "Abyssal Meat Bait",
        rarity = FishRarity.EPIC,
        isBoostBait = true,
        rateBonusPct = 122,
        biteSpeedBonusPct = 310,
        priceSingleCoins = 115,
        pricePack5Coins = 520,
        hookColorArgb = 0xFFE6253AL,
        description = "+122% rate & +310% kecepatan sambaran • Daging jurang merah penarik predator raksasa."
    ),
    LEVIATHAN_RUNE(
        itemId = "bait_royal",
        displayName = "Leviathan Rune Bait",
        rarity = FishRarity.MYTHIC,
        isBoostBait = true,
        rateBonusPct = 130,
        biteSpeedBonusPct = 400,
        priceSingleCoins = 165,
        pricePack5Coins = 750,
        hookColorArgb = 0xFF7BF08CL,
        description = "+130% rate & +400% kecepatan sambaran • Umpan relik pemanggil Kraken & Moby Dick."
    ),
    GOD_BAIT(
        itemId = "bait_god",
        displayName = "God Bait",
        rarity = FishRarity.SAGA,
        isBoostBait = false,
        rateBonusPct = 0,
        biteSpeedBonusPct = 500,
        priceSingleCoins = 350,
        pricePack5Coins = 1_500,
        hookColorArgb = 0xFF4ADAFCL,
        description = "7x rate MITOS & SAGA (14x + God Rod) & +500% kecepatan sambaran!"
    );

    /** Pengali rate ikan langka/monster standar (`1.0x` Normal, `2.00x..2.30x` untuk 5 boost bait `+100%..+130%`). */
    val rateMultiplier: Float
        get() = 1f + rateBonusPct / 100f

    /** Pengali kecepatan sambaran ikan (`1.0x` Normal, `2.0x..6.0x` untuk `+100%..+500%` buff waktu nyamber!). */
    val biteSpeedMultiplier: Float
        get() = 1f + biteSpeedBonusPct / 100f

    /** Pengali khusus spesies MITOS & SAGA (`7.0x` untuk God Bait, `1.0x` untuk umpan lainnya). */
    val mythicSagaBonusMultiplier: Float
        get() = if (this == GOD_BAIT) 7f else 1f

    companion object {
        const val MIN_BOOST_BAIT_RATE_PCT: Int = 100
        const val MAX_BOOST_BAIT_RATE_PCT: Int = 130
        const val MIN_BITE_SPEED_BONUS_PCT: Int = 100
        const val MAX_BITE_SPEED_BONUS_PCT: Int = 500

        /** Daftar tepat 5 jenis bait penambah rate (`+100%..+130%`). */
        val BOOST_BAITS: List<FishingBaitType> = entries.filter { it.isBoostBait }

        /** Daftar seluruh umpan dengan buff kecepatan sambaran (`+100%..+500%`). */
        val SPEED_BUFF_BAITS: List<FishingBaitType> = entries.filter { it.biteSpeedBonusPct > 0 }

        private val byItemId: Map<String, FishingBaitType> = entries.associateBy { it.itemId }

        fun fromItemId(itemId: String?): FishingBaitType? = if (itemId == null) null else byItemId[itemId]
    }
}

/**
 * Jadwal operasional **Bait Shop (Toko Umpan & Pancingan)** di tepi Danau Bumi:
 * - **TUTUP:** pukul `00:00` sampai `03:00` (shutter kayu turun, lentera padam, Pak Nelayan istirahat).
 * - **BUKA:** pukul `03:00` sampai `24:00`.
 */
object BaitShopSchedule {
    const val SECONDS_PER_DAY: Float = 86_400f
    const val CLOSE_START_SEC: Float = 0f
    const val CLOSE_END_SEC: Float = 3f * 3_600f

    /** Mengembalikan `true` bila Bait Shop sedang buka pada detik harian [daySeconds] (`03:00 <= t < 24:00`). */
    fun isOpen(daySeconds: Float): Boolean {
        val wrapped = ((daySeconds % SECONDS_PER_DAY) + SECONDS_PER_DAY) % SECONDS_PER_DAY
        return wrapped >= CLOSE_END_SEC
    }
}

/**
 * Daftar 8 tier joran pancing (1 Starter Bambu + 7 Joran Bait Shop dengan batas tegas
 * bonus kemudahan melawan ikan `+100%` sampai `+200%` dan meta pasif unik masing-masing).
 */
enum class FishingRodTier(
    val itemId: String,
    val displayName: String,
    val rarity: FishRarity,
    val priceCoins: Int,
    val isShopRod: Boolean,
    val easeBonusPct: Int,
    val biteSpeedBonusPct: Int,
    val metaRole: String,
    val bonusDescription: String,
    val catchZoneBonusMult: Float,
    val surgeTensionMult: Float,
    val outOfZoneDrainMult: Float,
    val tensionCoolBonusMult: Float,
    val surgeFrequencyMult: Float,
    val waitTimeMult: Float,
    val monsterLuckBoostPct: Int,
    val nightOrWeatherMonsterBoostPct: Int,
    val monsterReelBonusMult: Float,
    val goldBonusPct: Int,
    val doubleCatchChance: Float,
    val canFishFrozenLake: Boolean,
    val lineColorArgb: Long,
    val bobberTopColorArgb: Long,
    val bobberBotColorArgb: Long
) {
    BAMBOO(
        itemId = WorldInventoryCodec.ITEM_FISHING_ROD,
        displayName = "Pancingan Bambu",
        rarity = FishRarity.COMMON,
        priceCoins = 0,
        isShopRod = false,
        easeBonusPct = 0,
        biteSpeedBonusPct = 0,
        metaRole = "Starter",
        bonusDescription = "Joran bambu standar dari Rak Pancingan di Sarang.",
        catchZoneBonusMult = 1.0f,
        surgeTensionMult = 1.0f,
        outOfZoneDrainMult = 1.0f,
        tensionCoolBonusMult = 1.0f,
        surgeFrequencyMult = 1.0f,
        waitTimeMult = 1.0f,
        monsterLuckBoostPct = 0,
        nightOrWeatherMonsterBoostPct = 0,
        monsterReelBonusMult = 1.0f,
        goldBonusPct = 0,
        doubleCatchChance = 0f,
        canFishFrozenLake = false,
        lineColorArgb = 0xFFD9F0FFL,
        bobberTopColorArgb = 0xFFE6253AL,
        bobberBotColorArgb = 0xFFF7F8FCL
    ),
    STEEL(
        itemId = "rod_steel",
        displayName = "Steel Rod",
        rarity = FishRarity.UNCOMMON,
        priceCoins = 250,
        isShopRod = true,
        easeBonusPct = 100,
        biteSpeedBonusPct = 100,
        metaRole = "Anti Putus",
        bonusDescription = "+100% mudah lawan ikan • Tegangan SURGE -30% & progres turun -25% saat keluar zona.",
        catchZoneBonusMult = 1.08f,
        surgeTensionMult = 0.70f,
        outOfZoneDrainMult = 0.75f,
        tensionCoolBonusMult = 1.10f,
        surgeFrequencyMult = 1.0f,
        waitTimeMult = 0.96f,
        monsterLuckBoostPct = 5,
        nightOrWeatherMonsterBoostPct = 0,
        monsterReelBonusMult = 1.0f,
        goldBonusPct = 0,
        doubleCatchChance = 0f,
        canFishFrozenLake = false,
        lineColorArgb = 0xFFC4D4E6L,
        bobberTopColorArgb = 0xFF54A8FFL,
        bobberBotColorArgb = 0xFFF7F8FCL
    ),
    DIAMOND(
        itemId = "rod_diamond",
        displayName = "Diamond Rod",
        rarity = FishRarity.RARE,
        priceCoins = 750,
        isShopRod = true,
        easeBonusPct = 120,
        biteSpeedBonusPct = 115,
        metaRole = "Presisi Cepat",
        bonusDescription = "+120% mudah lawan ikan • Zona tangkap +25% lebih lebar & waktu tunggu gigitan -20%.",
        catchZoneBonusMult = 1.25f,
        surgeTensionMult = 0.85f,
        outOfZoneDrainMult = 0.88f,
        tensionCoolBonusMult = 1.12f,
        surgeFrequencyMult = 1.05f,
        waitTimeMult = 0.80f,
        monsterLuckBoostPct = 12,
        nightOrWeatherMonsterBoostPct = 0,
        monsterReelBonusMult = 1.05f,
        goldBonusPct = 0,
        doubleCatchChance = 0f,
        canFishFrozenLake = false,
        lineColorArgb = 0xFF9ADBF8L,
        bobberTopColorArgb = 0xFF6AC0EEL,
        bobberBotColorArgb = 0xFFF7F8FCL
    ),
    ZOMBIE(
        itemId = "rod_zombie",
        displayName = "Zombie Rod",
        rarity = FishRarity.RARE,
        priceCoins = 1_300,
        isShopRod = true,
        easeBonusPct = 135,
        biteSpeedBonusPct = 130,
        metaRole = "Malam & 2x Loot",
        bonusDescription = "+135% mudah lawan ikan • Malam/Hujan/Salju +35% rate monster & 15% peluang 2x tangkapan!",
        catchZoneBonusMult = 1.12f,
        surgeTensionMult = 0.82f,
        outOfZoneDrainMult = 0.85f,
        tensionCoolBonusMult = 1.15f,
        surgeFrequencyMult = 1.05f,
        waitTimeMult = 0.90f,
        monsterLuckBoostPct = 15,
        nightOrWeatherMonsterBoostPct = 35,
        monsterReelBonusMult = 1.08f,
        goldBonusPct = 0,
        doubleCatchChance = 0.15f,
        canFishFrozenLake = false,
        lineColorArgb = 0xFF7BF08CL,
        bobberTopColorArgb = 0xFF7BF08CL,
        bobberBotColorArgb = 0xFFE6CFA8L
    ),
    GOLDEN(
        itemId = "rod_golden",
        displayName = "Golden Rod",
        rarity = FishRarity.EPIC,
        priceCoins = 2_000,
        isShopRod = true,
        easeBonusPct = 150,
        biteSpeedBonusPct = 145,
        metaRole = "Farm Koin Emas",
        bonusDescription = "+150% mudah lawan ikan • Bonus +50% koin emas langsung tiap tangkapan & rate ikan bernilai naik!",
        catchZoneBonusMult = 1.15f,
        surgeTensionMult = 0.80f,
        outOfZoneDrainMult = 0.82f,
        tensionCoolBonusMult = 1.18f,
        surgeFrequencyMult = 1.10f,
        waitTimeMult = 0.88f,
        monsterLuckBoostPct = 20,
        nightOrWeatherMonsterBoostPct = 0,
        monsterReelBonusMult = 1.08f,
        goldBonusPct = 50,
        doubleCatchChance = 0f,
        canFishFrozenLake = false,
        lineColorArgb = 0xFFFFF394L,
        bobberTopColorArgb = 0xFFFFC82EL,
        bobberBotColorArgb = 0xFFE6253AL
    ),
    HEAVENLY(
        itemId = "rod_heavenly",
        displayName = "Heavenly Rod",
        rarity = FishRarity.EPIC,
        priceCoins = 3_500,
        isShopRod = true,
        easeBonusPct = 170,
        biteSpeedBonusPct = 160,
        metaRole = "Penjinak Amukan",
        bonusDescription = "+170% mudah lawan ikan • Frekuensi SURGE monster -35% & pemulihan tegangan senar +40% lebih cepat.",
        catchZoneBonusMult = 1.18f,
        surgeTensionMult = 0.72f,
        outOfZoneDrainMult = 0.78f,
        tensionCoolBonusMult = 1.40f,
        surgeFrequencyMult = 1.35f,
        waitTimeMult = 0.86f,
        monsterLuckBoostPct = 28,
        nightOrWeatherMonsterBoostPct = 0,
        monsterReelBonusMult = 1.12f,
        goldBonusPct = 10,
        doubleCatchChance = 0f,
        canFishFrozenLake = false,
        lineColorArgb = 0xFFC8EFFFL,
        bobberTopColorArgb = 0xFFC8EFFFL,
        bobberBotColorArgb = 0xFFFFF394L
    ),
    HELL(
        itemId = "rod_hell",
        displayName = "Hell Rod",
        rarity = FishRarity.MYTHIC,
        priceCoins = 4_500,
        isShopRod = true,
        easeBonusPct = 185,
        biteSpeedBonusPct = 175,
        metaRole = "Pemburu Monster",
        bonusDescription = "+185% mudah lawan ikan • +45% peluang Monster Laut & Kraken plus tarikan ekstra kuat vs monster!",
        catchZoneBonusMult = 1.16f,
        surgeTensionMult = 0.76f,
        outOfZoneDrainMult = 0.80f,
        tensionCoolBonusMult = 1.22f,
        surgeFrequencyMult = 1.15f,
        waitTimeMult = 0.84f,
        monsterLuckBoostPct = 45,
        nightOrWeatherMonsterBoostPct = 15,
        monsterReelBonusMult = 1.22f,
        goldBonusPct = 15,
        doubleCatchChance = 0f,
        canFishFrozenLake = false,
        lineColorArgb = 0xFFFF6A1AL,
        bobberTopColorArgb = 0xFFE6253AL,
        bobberBotColorArgb = 0xFFFFC82EL
    ),
    YGGDRASIL(
        itemId = "rod_yggdrasil",
        displayName = "Yggdrasil Rod",
        rarity = FishRarity.MYTHIC,
        priceCoins = 8_500,
        isShopRod = true,
        easeBonusPct = 200,
        biteSpeedBonusPct = 190,
        metaRole = "Relik 3 Alam",
        bonusDescription = "+200% MAKS mudah • Zona +20%, +50% Monster/Kraken, 20% 2x loot/koin, & tembus es Danau Salju!",
        catchZoneBonusMult = 1.20f,
        surgeTensionMult = 0.75f,
        outOfZoneDrainMult = 0.76f,
        tensionCoolBonusMult = 1.30f,
        surgeFrequencyMult = 1.25f,
        waitTimeMult = 0.78f,
        monsterLuckBoostPct = 50,
        nightOrWeatherMonsterBoostPct = 20,
        monsterReelBonusMult = 1.18f,
        goldBonusPct = 20,
        doubleCatchChance = 0.20f,
        canFishFrozenLake = true,
        lineColorArgb = 0xFF7BF08CL,
        bobberTopColorArgb = 0xFF7BF08CL,
        bobberBotColorArgb = 0xFFFFF394L
    ),
    GOD(
        itemId = "rod_god",
        displayName = "God Rod",
        rarity = FishRarity.SAGA,
        priceCoins = 15_000,
        isShopRod = true,
        easeBonusPct = 200,
        biteSpeedBonusPct = 200,
        metaRole = "Relik Dewa 7x",
        bonusDescription = "7x MITOS/SAGA (14x + God Bait) • Nyala malam, zona +32%, 2x koin, 35% 2x catch, perisai senar & tembus es!",
        catchZoneBonusMult = 1.32f,
        surgeTensionMult = 0.55f,
        outOfZoneDrainMult = 0.60f,
        tensionCoolBonusMult = 1.60f,
        surgeFrequencyMult = 1.50f,
        waitTimeMult = 0.65f,
        monsterLuckBoostPct = 50,
        nightOrWeatherMonsterBoostPct = 20,
        monsterReelBonusMult = 1.35f,
        goldBonusPct = 100,
        doubleCatchChance = 0.35f,
        canFishFrozenLake = true,
        lineColorArgb = 0xFFFFF6A8L,
        bobberTopColorArgb = 0xFF4ADAFCL,
        bobberBotColorArgb = 0xFFFFCE36L
    );

    /** Pengali kemudahan melawan ikan (`1.0x` Starter, `2.0x..3.0x` untuk rod toko sesuai batas `+100%..+200%`). */
    val fightEaseMultiplier: Float
        get() = 1f + easeBonusPct / 100f

    /** Pengali kecepatan sambaran ikan khusus joran (`1.0x` Starter, `2.0x..3.0x` untuk rod toko `+100%..+200%`). */
    val biteSpeedMultiplier: Float
        get() = 1f + biteSpeedBonusPct / 100f

    /** Pengali khusus spesies MITOS & SAGA (`7.0x` untuk God Rod, `1.0x` untuk joran lainnya). */
    val mythicSagaBonusMultiplier: Float
        get() = if (this == GOD) 7f else 1f

    /** True untuk God Rod yang memancarkan cahaya surgawi menyala terang di malam hari. */
    val glowsAtNight: Boolean
        get() = this == GOD

    companion object {
        const val MIN_SHOP_EASE_BONUS_PCT: Int = 100
        const val MAX_SHOP_EASE_BONUS_PCT: Int = 200
        const val MIN_SHOP_BITE_SPEED_BONUS_PCT: Int = 100
        const val MAX_SHOP_BITE_SPEED_BONUS_PCT: Int = 200

        val SHOP_RODS: List<FishingRodTier> = entries.filter { it.isShopRod }

        private val byItemId: Map<String, FishingRodTier> = entries.associateBy { it.itemId }

        /** Mengembalikan [FishingRodTier] berdasarkan [itemId] atau `null` bila bukan joran pancing. */
        fun fromItemId(itemId: String?): FishingRodTier? = if (itemId == null) null else byItemId[itemId]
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

    data class FishingRod(val tier: FishingRodTier = FishingRodTier.BAMBOO) : WorldEquippedItem {
        override val itemId: String = tier.itemId
        override val displayName: String = tier.displayName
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
    val fishSpecies: FishSpecies? = null,
    val rodTier: FishingRodTier? = null
)

/**
 * State immutable penuh kotak Inventory pemain (Pedang Default, Pancingan Starter + 7 Joran Bait Shop,
 * saldo Koin Emas, & seluruh tangkapan ikan).
 */
@Immutable
data class WorldInventoryState(
    val hasFishingRod: Boolean = false,
    val equippedItemId: String = WorldInventoryCodec.ITEM_DEFAULT_SWORDS,
    val fishCounts: Map<FishSpecies, Int> = emptyMap(),
    val coins: Int = 0,
    val ownedShopRods: Set<FishingRodTier> = emptySet(),
    val stowedRods: Set<FishingRodTier> = emptySet(),
    val baitCounts: Map<FishingBaitType, Int> = mapOf(
        FishingBaitType.NORMAL to DailyBaitResetSchedule.DAILY_FREE_NORMAL_BAIT_AMOUNT
    ),
    val selectedBait: FishingBaitType = FishingBaitType.NORMAL,
    val lastFreeBaitResetKey: String = "",
    val unlockedChibiPets: Set<FishSpecies> = emptySet(),
    val activeChibiPets: Set<FishSpecies> = emptySet()
) {
    /** Mengembalikan jumlah stok ikan [species] saat ini. */
    fun fishCount(species: FishSpecies): Int = (fishCounts[species] ?: 0).coerceAtLeast(0)

    /** Mengembalikan `true` jika Pet Chibi untuk spesies MITOS/SAGA [species] sudah di-unlock di Mimir Shop. */
    fun hasChibiPet(species: FishSpecies): Boolean = species in unlockedChibiPets

    /** Mengembalikan `true` jika Pet Chibi [species] sedang aktif berkeliaran di Dunia Bumi. */
    fun isChibiPetActive(species: FishSpecies): Boolean =
        species in unlockedChibiPets && species in activeChibiPets

    /**
     * Mengonversi tepat `1` ekor ikan MITOS/SAGA [species] di Mimir Shop menjadi **Pet Chibi** permanen
     * yang langsung aktif berkeliaran. Mengembalikan `null` jika bukan MITOS/SAGA, sudah punya, atau stok `0`.
     */
    fun convertFishToChibiPet(species: FishSpecies): WorldInventoryState? {
        if (!species.canConvertToChibiPet || hasChibiPet(species)) return null
        val consumed = consumeFish(species) ?: return null
        val nextUnlocked = LinkedHashSet(consumed.unlockedChibiPets).apply { add(species) }
        val nextActive = LinkedHashSet(consumed.activeChibiPets).apply { add(species) }
        return consumed.copy(
            unlockedChibiPets = nextUnlocked,
            activeChibiPets = nextActive
        )
    }

    /** Menyalakan atau menyimpan sementara Pet Chibi [species] yang sudah dimiliki. */
    fun toggleChibiPetActive(species: FishSpecies): WorldInventoryState {
        if (species !in unlockedChibiPets) return this
        val nextActive = LinkedHashSet(activeChibiPets)
        if (!nextActive.remove(species)) {
            nextActive.add(species)
        }
        return copy(activeChibiPets = nextActive)
    }
    /** Mengembalikan jumlah stok umpan [type] saat ini. */
    fun baitCount(type: FishingBaitType): Int = (baitCounts[type] ?: 0).coerceAtLeast(0)

    /** Total seluruh umpan yang dimiliki pemain saat ini. */
    val totalBaitCount: Int
        get() = baitCounts.values.sum()

    /** Mengembalikan umpan aktif yang stoknya `>= 1`, fallback otomatis ke umpan lain yang tersedia, atau `null` bila habis. */
    val activeBait: FishingBaitType?
        get() {
            if (baitCount(selectedBait) > 0) return selectedBait
            return FishingBaitType.entries.firstOrNull { baitCount(it) > 0 }
        }

    /** Memilih umpan aktif [type] untuk lemparan pancing berikutnya. */
    fun selectBait(type: FishingBaitType): WorldInventoryState =
        if (baitCount(type) > 0) copy(selectedBait = type) else this

    /**
     * Mengonsumsi tepat `1` umpan aktif saat melempar pancing; mengembalikan `(stateBaru, umpanDipakai)`
     * atau `null` apabila stok semua umpan sudah habis (`0`).
     */
    fun consumeOneBait(): Pair<WorldInventoryState, FishingBaitType>? {
        val chosen = activeBait ?: return null
        val current = baitCount(chosen)
        if (current <= 0) return null
        val updated = LinkedHashMap(baitCounts)
        val remaining = current - 1
        if (remaining > 0) {
            updated[chosen] = remaining
        } else {
            updated.remove(chosen)
        }
        val nextSelected = if (remaining > 0) {
            chosen
        } else {
            FishingBaitType.entries.firstOrNull { (updated[it] ?: 0) > 0 } ?: FishingBaitType.NORMAL
        }
        return copy(baitCounts = updated, selectedBait = nextSelected) to chosen
    }

    /** Membeli [quantity] umpan [type] seharga [totalCost] koin dan langsung memilihnya sebagai umpan aktif. */
    fun buyBait(type: FishingBaitType, quantity: Int, totalCost: Int): WorldInventoryState? {
        if (quantity <= 0 || totalCost < 0 || coins < totalCost) return null
        val updated = LinkedHashMap(baitCounts)
        val nextQty = (baitCount(type) + quantity).coerceAtMost(MAX_BAIT_STACK)
        updated[type] = nextQty
        return copy(
            coins = coins - totalCost,
            baitCounts = updated,
            selectedBait = type
        )
    }

    /** Mengklaim `10x Normal Bait` gratis harian dari Pak Nelayan (reset pukul `07:00` pagi). */
    fun claimDailyFreeNormalBait(currentCycleKey: String): WorldInventoryState? {
        if (!DailyBaitResetSchedule.canClaimFreeDailyBait(lastFreeBaitResetKey, currentCycleKey)) {
            return null
        }
        val updated = LinkedHashMap(baitCounts)
        val nextQty = (baitCount(FishingBaitType.NORMAL) + DailyBaitResetSchedule.DAILY_FREE_NORMAL_BAIT_AMOUNT)
            .coerceAtMost(MAX_BAIT_STACK)
        updated[FishingBaitType.NORMAL] = nextQty
        val nextSelected = if (baitCount(selectedBait) > 0) selectedBait else FishingBaitType.NORMAL
        return copy(
            baitCounts = updated,
            selectedBait = nextSelected,
            lastFreeBaitResetKey = currentCycleKey
        )
    }
    /** Mengembalikan `true` apabila pemain memiliki joran [tier] (baik di tas maupun tersimpan di Rak Sarang). */
    fun ownsRod(tier: FishingRodTier): Boolean =
        if (!tier.isShopRod) hasFishingRod else tier in ownedShopRods

    /** Mengembalikan `true` apabila joran [tier] sedang dibawa di dalam kotak Inventory (tidak tersimpan di Rak Sarang). */
    fun isRodInInventory(tier: FishingRodTier): Boolean =
        if (!tier.isShopRod) hasFishingRod else (tier in ownedShopRods && tier !in stowedRods)

    /** Mengembalikan `true` apabila joran [tier] saat ini sedang tersimpan di Rak Pancingan Sarang. */
    fun isRodOnRack(tier: FishingRodTier): Boolean =
        if (!tier.isShopRod) !hasFishingRod else (tier in ownedShopRods && tier in stowedRods)

    /** `true` jika minimal satu joran (Bambu atau joran Mimir Shop) sedang tersimpan di Rak Sarang. */
    val hasAnyRodOnRack: Boolean
        get() = !hasFishingRod || stowedRods.any { it in ownedShopRods }

    /** Daftar seluruh joran yang dapat diambil/disimpan di Rak Pancingan Sarang (Bambu + seluruh joran toko dimiliki). */
    val rackAvailableRods: List<FishingRodTier>
        get() = buildList {
            add(FishingRodTier.BAMBOO)
            for (tier in FishingRodTier.SHOP_RODS) {
                if (tier in ownedShopRods) add(tier)
            }
        }

    /** Mengambil joran [tier] dari Rak Pancingan Sarang ke tas & langsung memegangnya. */
    fun takeRodFromRack(tier: FishingRodTier): WorldInventoryState {
        if (!tier.isShopRod) {
            return pickupFishingRod()
        }
        if (tier !in ownedShopRods) return this
        val nextStowed = LinkedHashSet(stowedRods).apply { remove(tier) }
        return copy(
            stowedRods = nextStowed,
            equippedItemId = tier.itemId
        )
    }

    /** Menyimpan joran [tier] ke Rak Pancingan Sarang (mengeluarkan dari tas & kembali ke Pedang bila sedang dipegang). */
    fun stowRodToRack(tier: FishingRodTier): WorldInventoryState {
        if (!tier.isShopRod) {
            return stowFishingRod()
        }
        if (tier !in ownedShopRods) return this
        val nextStowed = LinkedHashSet(stowedRods).apply { add(tier) }
        val nextEquipped = if (equippedItemId == tier.itemId) {
            WorldInventoryCodec.ITEM_DEFAULT_SWORDS
        } else {
            equippedItemId
        }
        return copy(
            stowedRods = nextStowed,
            equippedItemId = nextEquipped
        )
    }

    /** Mengembalikan item aktif yang benar-benar valid di tas pemain (fallback aman ke [WorldEquippedItem.DefaultSwords]). */
    val equippedItem: WorldEquippedItem
        get() {
            val rod = FishingRodTier.fromItemId(equippedItemId)
            if (rod != null && isRodInInventory(rod)) {
                return WorldEquippedItem.FishingRod(rod)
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

    /** Tier joran yang sedang dipegang saat ini, atau `null` bila tidak memegang pancingan. */
    val equippedRodTier: FishingRodTier?
        get() = (equippedItem as? WorldEquippedItem.FishingRod)?.tier

    val heldFishSpecies: FishSpecies?
        get() = (equippedItem as? WorldEquippedItem.HeldFish)?.species

    val totalFishCount: Int
        get() = fishCounts.values.sum()

    /** Total nilai jual (koin) seluruh ikan di Inventory saat ini. */
    val totalFishSellValue: Int
        get() = fishCounts.entries.sumOf { (species, qty) -> species.sellPriceCoins * qty }

    /** Mengambil pancingan bambu dari rak di Sarang dan langsung memegangnya agar siap dipakai memancing. */
    fun pickupFishingRod(): WorldInventoryState = copy(
        hasFishingRod = true,
        equippedItemId = WorldInventoryCodec.ITEM_FISHING_ROD
    )

    /** Menaruh kembali pancingan bambu ke rak di Sarang dan mengembalikan pegangan ke Pedang Default bila sedang dipakai. */
    fun stowFishingRod(): WorldInventoryState = copy(
        hasFishingRod = false,
        equippedItemId = if (equippedItemId == WorldInventoryCodec.ITEM_FISHING_ROD) {
            WorldInventoryCodec.ITEM_DEFAULT_SWORDS
        } else {
            equippedItemId
        }
    )

    /** Memilih item [itemId] dari kotak Inventory; menolak item yang belum ada di tas dengan menjaga state aman. */
    fun equipItem(itemId: String): WorldInventoryState {
        return when {
            itemId == WorldInventoryCodec.ITEM_DEFAULT_SWORDS -> copy(equippedItemId = itemId)
            FishingRodTier.fromItemId(itemId)?.let { isRodInInventory(it) } == true -> copy(equippedItemId = itemId)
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

    /** Menambahkan [delta] koin emas (dibatasi aman agar tidak meluap). */
    fun addCoins(delta: Int): WorldInventoryState {
        if (delta <= 0) return this
        return copy(coins = (coins.toLong() + delta.toLong()).coerceIn(0L, MAX_COINS.toLong()).toInt())
    }

    /**
     * Menjual [quantity] ekor [species] di Bait Shop; mengembalikan `null` bila stok kosong.
     * Mengembalikan pasangan `(stateBaru, totalKoinDidapat)`.
     */
    fun sellFish(species: FishSpecies, quantity: Int = 1): Pair<WorldInventoryState, Int>? {
        val current = fishCounts[species] ?: 0
        if (current <= 0 || quantity <= 0) return null
        val sold = quantity.coerceAtMost(current)
        val earned = sold * species.sellPriceCoins
        val updated = LinkedHashMap(fishCounts)
        val remaining = current - sold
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
        val nextCoins = (coins.toLong() + earned.toLong()).coerceAtMost(MAX_COINS.toLong()).toInt()
        return copy(
            equippedItemId = nextEquipped,
            fishCounts = updated,
            coins = nextCoins
        ) to earned
    }

    /**
     * Menjual seluruh ikan yang memenuhi syarat (`includeHighRarity = false` melindungi Epik & Mitos!).
     * Mengembalikan `null` jika tidak ada ikan yang terjual.
     */
    fun sellAllFish(includeHighRarity: Boolean = false): Triple<WorldInventoryState, Int, Int>? {
        var soldCount = 0
        var earnedTotal = 0
        val remainingMap = LinkedHashMap<FishSpecies, Int>()
        for ((species, qty) in fishCounts) {
            if (qty <= 0) continue
            val isProtected = !includeHighRarity && species.rarity.ordinal >= FishRarity.EPIC.ordinal
            if (isProtected) {
                remainingMap[species] = qty
            } else {
                soldCount += qty
                earnedTotal += qty * species.sellPriceCoins
            }
        }
        if (soldCount <= 0) return null
        val nextEquipped = FishSpecies.fromItemId(equippedItemId)?.let { held ->
            if ((remainingMap[held] ?: 0) > 0) equippedItemId else WorldInventoryCodec.ITEM_DEFAULT_SWORDS
        } ?: equippedItemId
        val nextCoins = (coins.toLong() + earnedTotal.toLong()).coerceAtMost(MAX_COINS.toLong()).toInt()
        return Triple(
            copy(
                equippedItemId = nextEquipped,
                fishCounts = remainingMap,
                coins = nextCoins
            ),
            soldCount,
            earnedTotal
        )
    }

    /**
     * Membeli joran toko [tier] menggunakan saldo koin dan langsung memakainya.
     * Mengembalikan `null` bila bukan joran toko, sudah dimiliki, atau koin tidak cukup.
     */
    fun buyShopRod(tier: FishingRodTier): WorldInventoryState? {
        if (!tier.isShopRod || tier in ownedShopRods || coins < tier.priceCoins) return null
        val updatedRods = LinkedHashSet(ownedShopRods).apply { add(tier) }
        return copy(
            coins = coins - tier.priceCoins,
            ownedShopRods = updatedRods,
            equippedItemId = tier.itemId
        )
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

    /** Menyusun daftar slot kotak Inventory bergaya Growtopia: Pedang Default, Joran dimiliki, lalu ikan. */
    fun buildGrowtopiaSlots(): List<GrowtopiaInventorySlot> {
        val activeId = equippedItem.itemId
        val slots = ArrayList<GrowtopiaInventorySlot>(FishSpecies.entries.size + FishingRodTier.entries.size + 1)
        slots.add(
            GrowtopiaInventorySlot(
                itemId = WorldInventoryCodec.ITEM_DEFAULT_SWORDS,
                displayName = "Pedang Ganda",
                count = 1,
                isStackable = false,
                isEquipped = activeId == WorldInventoryCodec.ITEM_DEFAULT_SWORDS
            )
        )
        for (tier in FishingRodTier.entries) {
            if (isRodInInventory(tier)) {
                slots.add(
                    GrowtopiaInventorySlot(
                        itemId = tier.itemId,
                        displayName = tier.displayName,
                        count = 1,
                        isStackable = false,
                        isEquipped = activeId == tier.itemId,
                        rarity = if (tier.isShopRod) tier.rarity else null,
                        dropRateLabel = if (tier.isShopRod) "+${tier.easeBonusPct}%" else null,
                        rodTier = tier
                    )
                )
            }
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
        const val MAX_BAIT_STACK: Int = 999
        const val MAX_COINS: Int = 99_999_999
    }
}

/**
 * Codec deterministik bebas-refleksi (aman terhadap R8 release minify) untuk menyimpan
 * & memulihkan isi kotak Inventory ikan, joran toko, dan saldo koin di `WorldPreferencesDataStore`.
 */
object WorldInventoryCodec {
    const val ITEM_DEFAULT_SWORDS = "default_swords"
    const val ITEM_FISHING_ROD = "fishing_rod"
    const val ITEM_GOLD_COIN = "gold_coin"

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

    /** Menyandikan himpunan joran toko yang dimiliki menjadi `"rod_steel,rod_diamond"`. */
    fun encodeOwnedShopRods(rods: Set<FishingRodTier>): String {
        if (rods.isEmpty()) return ""
        return FishingRodTier.SHOP_RODS
            .filter { it in rods }
            .joinToString(",") { it.itemId }
    }

    /** Memulihkan himpunan joran toko yang dimiliki dari string tersimpan secara aman. */
    fun decodeOwnedShopRods(raw: String?): Set<FishingRodTier> {
        if (raw.isNullOrBlank()) return emptySet()
        val result = LinkedHashSet<FishingRodTier>()
        for (token in raw.split(',')) {
            val rod = FishingRodTier.fromItemId(token.trim())
            if (rod != null && rod.isShopRod) {
                result.add(rod)
            }
        }
        return result
    }

    /** Menyandikan peta stok umpan menjadi string ringkas deterministik `"bait_normal:10,bait_worm:5"`. */
    fun encodeBaitCounts(counts: Map<FishingBaitType, Int>): String {
        if (counts.isEmpty()) return ""
        val sb = StringBuilder()
        for (bait in FishingBaitType.entries) {
            val qty = (counts[bait] ?: 0).coerceIn(0, WorldInventoryState.MAX_BAIT_STACK)
            if (qty > 0) {
                if (sb.isNotEmpty()) sb.append(',')
                sb.append(bait.itemId).append(':').append(qty)
            }
        }
        return sb.toString()
    }

    /** Memulihkan peta stok umpan dari string tersimpan (`null` berarti belum pernah diinisialisasi -> 10 Normal Bait). */
    fun decodeBaitCounts(raw: String?): Map<FishingBaitType, Int> {
        if (raw == null) {
            return mapOf(FishingBaitType.NORMAL to DailyBaitResetSchedule.DAILY_FREE_NORMAL_BAIT_AMOUNT)
        }
        if (raw.isBlank()) return emptyMap()
        val result = LinkedHashMap<FishingBaitType, Int>()
        for (token in raw.split(',')) {
            val sep = token.indexOf(':')
            if (sep <= 0 || sep >= token.lastIndex) continue
            val id = token.substring(0, sep).trim()
            val qty = token.substring(sep + 1).trim().toIntOrNull() ?: continue
            val bait = FishingBaitType.fromItemId(id) ?: continue
            if (qty > 0) {
                result[bait] = qty.coerceAtMost(WorldInventoryState.MAX_BAIT_STACK)
            }
        }
        return result
    }

    /** Memulihkan umpan aktif terpilih secara aman. */
    fun decodeSelectedBait(rawId: String?, baitCounts: Map<FishingBaitType, Int>): FishingBaitType {
        val parsed = FishingBaitType.fromItemId(rawId)
        if (parsed != null && (baitCounts[parsed] ?: 0) > 0) return parsed
        return FishingBaitType.entries.firstOrNull { (baitCounts[it] ?: 0) > 0 } ?: FishingBaitType.NORMAL
    }

    /** Menyandikan himpunan Pet Chibi MITOS/SAGA menjadi string ringkas deterministik `"fish_kraken,fish_hydra"`. */
    fun encodeChibiPets(pets: Set<FishSpecies>): String {
        if (pets.isEmpty()) return ""
        return FishSpecies.CHIBI_PET_SPECIES
            .filter { it in pets }
            .joinToString(",") { it.itemId }
    }

    /** Memulihkan himpunan Pet Chibi MITOS/SAGA dari string tersimpan secara aman. */
    fun decodeChibiPets(raw: String?): Set<FishSpecies> {
        if (raw.isNullOrBlank()) return emptySet()
        val result = LinkedHashSet<FishSpecies>()
        for (token in raw.split(',')) {
            val species = FishSpecies.fromItemId(token.trim())
            if (species != null && species.canConvertToChibiPet) {
                result.add(species)
            }
        }
        return result
    }

    /** Memvalidasi `equippedItemId` agar selalu jatuh kembali ke item valid yang ada di tas pemain. */
    fun sanitizeEquippedId(
        rawId: String?,
        hasFishingRod: Boolean,
        fishCounts: Map<FishSpecies, Int>,
        ownedShopRods: Set<FishingRodTier> = emptySet(),
        stowedRods: Set<FishingRodTier> = emptySet()
    ): String {
        val rod = FishingRodTier.fromItemId(rawId)
        if (rod != null) {
            if (!rod.isShopRod && hasFishingRod) return rod.itemId
            if (rod.isShopRod && rod in ownedShopRods && rod !in stowedRods) return rod.itemId
        }
        val fish = FishSpecies.fromItemId(rawId)
        if (fish != null && (fishCounts[fish] ?: 0) > 0) return fish.itemId
        return ITEM_DEFAULT_SWORDS
    }
}
