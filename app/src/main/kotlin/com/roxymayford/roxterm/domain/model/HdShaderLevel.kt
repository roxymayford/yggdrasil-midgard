package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable

/**
 * Tingkat kualitas HD Shader untuk dunia 2D *Seven Sins Realm* di Android.
 *
 * - [OFF]: hanya memakai pencahayaan standar (obor, atmosfer subuh/sore, oklusi badan).
 * - [BALANCED]: 4 efek ringan 60 fps (color grading + vignette, selective bloom, god rays, 48 partikel ambien).
 * - [ULTRA]: seluruh efek [BALANCED] ditambah kabut atmosfer 1-lapis, cuaca dinamis, pantulan air danau,
 *   heat shimmer, dynamic 2D rim-light, serta **bayangan arah cahaya 2D ringan** (96 partikel).
 * - [EXTREME]: efek **HDR Bloom 1-pass (4-tap cepat)** terpadu, kabut 2-lapis, distorsi UV,
 *   **bayangan shader penumbra penumbra-lembut cepat (6-step)**, dan **genangan air hujan interaktif** (112 partikel).
 * - [MAX]: puncak visual (tidak diubah) — seluruh efek generasi berikutnya lengkap dengan **HDR Bloom
 *   multi-pass Gaussian GPU** (`Threshold -> Blur -> Plus`), distorsi UV terpadu, normal map per-pixel,
 *   **bayangan shader multi-cahaya berpenumbra halus + proyeksi siluet penuh**, **genangan air hujan
 *   reflektif + riak fisika**, cuaca dinamis, pantulan planar Surga/lava, awan & asap volumetrik,
 *   kabut 3-lapis + kabut lantai depan, DoF parallax jauh, serta CA + film grain (128 partikel).
 */
enum class HdShaderLevel(
    val storageValue: String,
    val displayLabel: String
) {
    OFF(storageValue = "off", displayLabel = "Off"),
    BALANCED(storageValue = "balanced", displayLabel = "Balanced"),
    ULTRA(storageValue = "ultra", displayLabel = "Ultra"),
    EXTREME(storageValue = "extreme", displayLabel = "Extreme"),
    MAX(storageValue = "max", displayLabel = "Max");

    val isUltraOrHigher: Boolean
        get() = this == ULTRA || this == EXTREME || this == MAX

    val isExtremeOrMax: Boolean
        get() = this == EXTREME || this == MAX

    /** Memutar tingkat shader saat tombol toggle ditekan: Off -> Balanced -> Ultra -> Extreme -> Max -> Off. */
    fun next(): HdShaderLevel = when (this) {
        OFF -> BALANCED
        BALANCED -> ULTRA
        ULTRA -> EXTREME
        EXTREME -> MAX
        MAX -> OFF
    }

    /** Menurunkan kualitas shader sebanyak 1 tingkat untuk proteksi baterai/suhu. */
    fun downgradeOneStep(): HdShaderLevel = when (this) {
        MAX -> EXTREME
        EXTREME -> ULTRA
        ULTRA -> BALANCED
        BALANCED -> OFF
        OFF -> OFF
    }

    /** Membatasi tingkat shader agar tidak melebihi [maxLevel]. */
    fun capBy(maxLevel: HdShaderLevel): HdShaderLevel =
        if (this.ordinal <= maxLevel.ordinal) this else maxLevel

    companion object {
        val DEFAULT: HdShaderLevel = BALANCED

        fun fromStorageValue(raw: String?): HdShaderLevel {
            if (raw.isNullOrBlank()) return DEFAULT
            return entries.firstOrNull {
                it.storageValue.equals(raw.trim(), ignoreCase = true) ||
                    it.name.equals(raw.trim(), ignoreCase = true)
            } ?: DEFAULT
        }
    }
}

/**
 * Empat musim dunia *Seven Sins Realm* yang berganti setiap **2 hari waktu nyata**
 * secara persisten lintas sesi aplikasi dan aktif di **semua tingkat grafik (`Off..Max`)**.
 */
enum class WorldSeason(
    val storageValue: String,
    val displayLabel: String
) {
    SPRING(storageValue = "spring", displayLabel = "Semi"),
    SUMMER(storageValue = "summer", displayLabel = "Kemarau"),
    AUTUMN(storageValue = "autumn", displayLabel = "Gugur"),
    WINTER(storageValue = "winter", displayLabel = "Salju");

    fun next(): WorldSeason = when (this) {
        SPRING -> SUMMER
        SUMMER -> AUTUMN
        AUTUMN -> WINTER
        WINTER -> SPRING
    }

    companion object {
        val DEFAULT: WorldSeason = SPRING

        fun fromStorageValue(raw: String?): WorldSeason {
            if (raw.isNullOrBlank()) return DEFAULT
            return entries.firstOrNull {
                it.storageValue.equals(raw.trim(), ignoreCase = true) ||
                    it.name.equals(raw.trim(), ignoreCase = true)
            } ?: DEFAULT
        }
    }
}

/**
 * Mode penentuan musim: [AUTO] mengikuti kalender persisten 2 hari waktu nyata per musim,
 * atau pengguna dapat mengunci musim tertentu untuk pratinjau langsung.
 */
enum class SeasonOverrideMode(
    val storageValue: String,
    val displayLabel: String,
    val forcedSeason: WorldSeason?
) {
    AUTO(storageValue = "auto", displayLabel = "Auto", forcedSeason = null),
    SPRING(storageValue = "spring", displayLabel = "Semi", forcedSeason = WorldSeason.SPRING),
    SUMMER(storageValue = "summer", displayLabel = "Kemarau", forcedSeason = WorldSeason.SUMMER),
    AUTUMN(storageValue = "autumn", displayLabel = "Gugur", forcedSeason = WorldSeason.AUTUMN),
    WINTER(storageValue = "winter", displayLabel = "Salju", forcedSeason = WorldSeason.WINTER);

    fun next(): SeasonOverrideMode = when (this) {
        AUTO -> SPRING
        SPRING -> SUMMER
        SUMMER -> AUTUMN
        AUTUMN -> WINTER
        WINTER -> AUTO
    }

    companion object {
        val DEFAULT: SeasonOverrideMode = AUTO

        fun fromStorageValue(raw: String?): SeasonOverrideMode {
            if (raw.isNullOrBlank()) return DEFAULT
            return entries.firstOrNull {
                it.storageValue.equals(raw.trim(), ignoreCase = true) ||
                    it.name.equals(raw.trim(), ignoreCase = true)
            } ?: DEFAULT
        }
    }
}

/**
 * Snapshot hasil resolusi kalender musim 2 hari waktu nyata.
 */
@Immutable
data class SeasonCalendarStatus(
    val activeSeason: WorldSeason,
    val remainingDays: Int,
    val isAutoCalendar: Boolean
)

/**
 * Kalender musim deterministik berdurasi **2 hari penuh waktu nyata** per musim (`172.800.000 ms`)
 * berbasis timestamp jangkar persisten sehingga menutup/membuka HP tidak pernah mengubah musim tiba-tiba.
 */
object WorldSeasonCalendar {
    const val ONE_DAY_MS: Long = 24L * 60L * 60L * 1_000L
    const val SEASON_DURATION_DAYS: Int = 2
    const val SEASON_DURATION_MS: Long = SEASON_DURATION_DAYS.toLong() * ONE_DAY_MS

    fun resolveStatus(
        nowEpochMs: Long,
        anchorEpochMs: Long,
        overrideMode: SeasonOverrideMode
    ): SeasonCalendarStatus {
        val forced = overrideMode.forcedSeason
        if (forced != null) {
            return SeasonCalendarStatus(
                activeSeason = forced,
                remainingDays = 0,
                isAutoCalendar = false
            )
        }
        val effectiveAnchor = if (anchorEpochMs > 0L) anchorEpochMs else nowEpochMs
        val elapsedMs = (nowEpochMs - effectiveAnchor).coerceAtLeast(0L)
        val cycleIndex = (elapsedMs / SEASON_DURATION_MS)
        val seasonIdx = (cycleIndex % WorldSeason.entries.size.toLong()).toInt()
        val intoCycleMs = elapsedMs % SEASON_DURATION_MS
        val remainingMs = SEASON_DURATION_MS - intoCycleMs
        val remainingDays = ((remainingMs + ONE_DAY_MS - 1L) / ONE_DAY_MS).toInt()
            .coerceIn(1, SEASON_DURATION_DAYS)
        return SeasonCalendarStatus(
            activeSeason = WorldSeason.entries[seasonIdx],
            remainingDays = remainingDays,
            isAutoCalendar = true
        )
    }
}

/**
 * Mode kontrol cuaca dinamis pada tingkat HD Shader [HdShaderLevel.ULTRA] dan [HdShaderLevel.MAX].
 */
enum class WeatherOverrideMode(
    val storageValue: String,
    val displayLabel: String
) {
    AUTO(storageValue = "auto", displayLabel = "Auto"),
    CLEAR(storageValue = "clear", displayLabel = "Cerah"),
    RAIN(storageValue = "rain", displayLabel = "Hujan");

    fun next(): WeatherOverrideMode = when (this) {
        AUTO -> CLEAR
        CLEAR -> RAIN
        RAIN -> AUTO
    }

    companion object {
        val DEFAULT: WeatherOverrideMode = AUTO

        fun fromStorageValue(raw: String?): WeatherOverrideMode {
            if (raw.isNullOrBlank()) return DEFAULT
            return entries.firstOrNull {
                it.storageValue.equals(raw.trim(), ignoreCase = true) ||
                    it.name.equals(raw.trim(), ignoreCase = true)
            } ?: DEFAULT
        }
    }
}

/**
 * Alasan penurunan kualitas HD Shader otomatis oleh pemantau daya & suhu perangkat.
 */
enum class PowerDowngradeReason(val shortLabel: String) {
    LOW_BATTERY("baterai <=15%"),
    BATTERY_SAVER("hemat daya"),
    THERMAL_SEVERE("suhu panas")
}

/**
 * Snapshot fitur HD Shader aktif per frame, dihitung secara murni dari level efektif,
 * versi Android (API 29-32 fallback Canvas vs API 33+ AGSL/RenderEffect), dan opsi aksesibilitas.
 */
@Immutable
data class HdShaderFeatureFlags(
    val requestedLevel: HdShaderLevel,
    val effectiveLevel: HdShaderLevel,
    val usesAgslBackend: Boolean,
    val colorGradingAndVignette: Boolean,
    val selectiveBloom: Boolean,
    val godRays: Boolean,
    val ambientParticles: Boolean,
    val maxAmbientParticles: Int,
    val atmosphericHaze: Boolean,
    val heatShimmer: Boolean,
    val dynamicRimLight: Boolean,
    val trueUvDistortion: Boolean,
    val hdrSinglePassBloom: Boolean,
    val hdrMultiPassBloom: Boolean,
    val normalMapPerPixelLighting: Boolean,
    val dynamicCastShadows: Boolean,
    val shadowQualityTier: Int = 0,
    val rainPuddles: Boolean = false,
    val dynamicWeather: Boolean,
    val planarReflections: Boolean,
    val volumetricCloudsAndSmoke: Boolean,
    val depthOfFieldBlur: Boolean,
    val cinematicChromaticAndGrain: Boolean,
    val allowPulsingEffects: Boolean,
    val requiresAndroid13Note: Boolean,
    val volumetricFogLayers: Int,
    val foregroundVolumetricMist: Boolean,
    val lakeSurfaceReflections: Boolean,
    val lakeFloorCaustics: Boolean,
    val botStatusShaders: Boolean,
    val windSwayFoliage: Boolean,
    val lensRaindrops: Boolean,
    val globalLightningBolts: Boolean
) {
    val isAnyHdEffectEnabled: Boolean
        get() = effectiveLevel != HdShaderLevel.OFF

    /** Aktif di mode `EXTREME` & `MAX` pada Android 13+ agar `OFF/BALANCED/ULTRA` tetap 1-Canvas nol overhead. */
    val requiresMultiLayerRenderEffect: Boolean
        get() = effectiveLevel.isExtremeOrMax && usesAgslBackend
}

/**
 * Pemecah matriks fitur HD Shader yang deterministik agar mudah diverifikasi di unit test JVM.
 */
object HdShaderFeatureResolver {
    const val AGSL_MIN_API_LEVEL = 33
    const val MAX_AMBIENT_PARTICLES_OFF = 0
    const val MAX_AMBIENT_PARTICLES_BALANCED = 48
    const val MAX_AMBIENT_PARTICLES_ULTRA = 96
    const val MAX_AMBIENT_PARTICLES_EXTREME = 112
    const val MAX_AMBIENT_PARTICLES_MAX = 128

    fun resolve(
        requestedLevel: HdShaderLevel,
        effectiveLevel: HdShaderLevel = requestedLevel,
        apiLevel: Int,
        reduceFlashing: Boolean,
        cinematicPostFxEnabled: Boolean = true
    ): HdShaderFeatureFlags {
        val supportsAgsl = apiLevel >= AGSL_MIN_API_LEVEL
        val balancedOrHigher = effectiveLevel != HdShaderLevel.OFF
        val ultraOrHigher = effectiveLevel.isUltraOrHigher
        val extremeOrMax = effectiveLevel.isExtremeOrMax
        val isExtreme = effectiveLevel == HdShaderLevel.EXTREME
        val isMax = effectiveLevel == HdShaderLevel.MAX

        return HdShaderFeatureFlags(
            requestedLevel = requestedLevel,
            effectiveLevel = effectiveLevel,
            usesAgslBackend = balancedOrHigher && supportsAgsl,
            colorGradingAndVignette = balancedOrHigher,
            selectiveBloom = balancedOrHigher,
            godRays = balancedOrHigher,
            ambientParticles = balancedOrHigher,
            maxAmbientParticles = when (effectiveLevel) {
                HdShaderLevel.OFF -> MAX_AMBIENT_PARTICLES_OFF
                HdShaderLevel.BALANCED -> MAX_AMBIENT_PARTICLES_BALANCED
                HdShaderLevel.ULTRA -> MAX_AMBIENT_PARTICLES_ULTRA
                HdShaderLevel.EXTREME -> MAX_AMBIENT_PARTICLES_EXTREME
                HdShaderLevel.MAX -> MAX_AMBIENT_PARTICLES_MAX
            },
            atmosphericHaze = ultraOrHigher,
            // Pada EXTREME & MAX API 33+, heat shimmer overlay digantikan oleh trueUvDistortion (`RenderEffect`).
            heatShimmer = effectiveLevel == HdShaderLevel.ULTRA && supportsAgsl,
            dynamicRimLight = ultraOrHigher && supportsAgsl,
            trueUvDistortion = extremeOrMax && supportsAgsl,
            hdrSinglePassBloom = isExtreme && supportsAgsl,
            hdrMultiPassBloom = isMax && supportsAgsl,
            normalMapPerPixelLighting = isMax && supportsAgsl,
            // Bayangan proyeksi berlawanan sumber cahaya aktif mulai ULTRA (Tier 1 ringan),
            // meningkat ke shader penumbra cepat di EXTREME (Tier 2) dan kualitas penuh di MAX (Tier 3).
            dynamicCastShadows = ultraOrHigher,
            shadowQualityTier = when (effectiveLevel) {
                HdShaderLevel.OFF,
                HdShaderLevel.BALANCED -> 0
                HdShaderLevel.ULTRA -> 1
                HdShaderLevel.EXTREME -> 2
                HdShaderLevel.MAX -> 3
            },
            // Genangan air hujan berfisika riak & cipratan aktif khusus pada EXTREME & MAX saat hujan.
            rainPuddles = extremeOrMax,
            // Cuaca dinamis (hujan, lantai basah, kabut subuh, petir Neraka) aktif di ULTRA, EXTREME & MAX;
            // Balanced tetap ringan/standar tanpa hujan (badai salju musim dingin berjalan di semua level).
            dynamicWeather = ultraOrHigher,
            planarReflections = extremeOrMax,
            volumetricCloudsAndSmoke = extremeOrMax,
            depthOfFieldBlur = isMax && supportsAgsl,
            cinematicChromaticAndGrain = extremeOrMax && supportsAgsl && cinematicPostFxEnabled && !reduceFlashing,
            allowPulsingEffects = !reduceFlashing,
            requiresAndroid13Note = requestedLevel.isUltraOrHigher && !supportsAgsl,
            volumetricFogLayers = when (effectiveLevel) {
                HdShaderLevel.OFF,
                HdShaderLevel.BALANCED -> 0
                HdShaderLevel.ULTRA -> 1
                HdShaderLevel.EXTREME -> 2
                HdShaderLevel.MAX -> 3
            },
            foregroundVolumetricMist = isMax,
            lakeSurfaceReflections = ultraOrHigher,
            lakeFloorCaustics = balancedOrHigher,
            botStatusShaders = balancedOrHigher,
            windSwayFoliage = balancedOrHigher,
            lensRaindrops = ultraOrHigher,
            globalLightningBolts = ultraOrHigher && !reduceFlashing
        )
    }
}
