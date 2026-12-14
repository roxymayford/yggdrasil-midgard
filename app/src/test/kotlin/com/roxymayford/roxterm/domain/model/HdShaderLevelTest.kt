package com.roxymayford.roxterm.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit untuk [HdShaderLevel], [WeatherOverrideMode], dan [HdShaderFeatureResolver]
 * lintas level `Off / Balanced / Ultra / Extreme / Max`, API 29–32 vs API 33+, serta `reduceFlashing`.
 */
class HdShaderLevelTest {

    @Test
    fun `cycle, downgrade, cap, and storage parsing behave deterministically including EXTREME and MAX`() {
        assertEquals(HdShaderLevel.BALANCED, HdShaderLevel.DEFAULT)
        assertEquals(HdShaderLevel.BALANCED, HdShaderLevel.OFF.next())
        assertEquals(HdShaderLevel.ULTRA, HdShaderLevel.BALANCED.next())
        assertEquals(HdShaderLevel.EXTREME, HdShaderLevel.ULTRA.next())
        assertEquals(HdShaderLevel.MAX, HdShaderLevel.EXTREME.next())
        assertEquals(HdShaderLevel.OFF, HdShaderLevel.MAX.next())

        assertEquals(HdShaderLevel.EXTREME, HdShaderLevel.MAX.downgradeOneStep())
        assertEquals(HdShaderLevel.ULTRA, HdShaderLevel.EXTREME.downgradeOneStep())
        assertEquals(HdShaderLevel.BALANCED, HdShaderLevel.ULTRA.downgradeOneStep())
        assertEquals(HdShaderLevel.OFF, HdShaderLevel.BALANCED.downgradeOneStep())
        assertEquals(HdShaderLevel.OFF, HdShaderLevel.OFF.downgradeOneStep())

        assertEquals(HdShaderLevel.EXTREME, HdShaderLevel.MAX.capBy(HdShaderLevel.EXTREME))
        assertEquals(HdShaderLevel.ULTRA, HdShaderLevel.EXTREME.capBy(HdShaderLevel.ULTRA))
        assertEquals(HdShaderLevel.OFF, HdShaderLevel.OFF.capBy(HdShaderLevel.BALANCED))

        assertTrue(HdShaderLevel.ULTRA.isUltraOrHigher)
        assertTrue(HdShaderLevel.EXTREME.isUltraOrHigher)
        assertTrue(HdShaderLevel.MAX.isUltraOrHigher)
        assertFalse(HdShaderLevel.BALANCED.isUltraOrHigher)
        assertTrue(HdShaderLevel.EXTREME.isExtremeOrMax)
        assertTrue(HdShaderLevel.MAX.isExtremeOrMax)
        assertFalse(HdShaderLevel.ULTRA.isExtremeOrMax)

        assertEquals(HdShaderLevel.OFF, HdShaderLevel.fromStorageValue("off"))
        assertEquals(HdShaderLevel.BALANCED, HdShaderLevel.fromStorageValue("BALANCED"))
        assertEquals(HdShaderLevel.ULTRA, HdShaderLevel.fromStorageValue("  ultra  "))
        assertEquals(HdShaderLevel.EXTREME, HdShaderLevel.fromStorageValue("extreme"))
        assertEquals(HdShaderLevel.EXTREME, HdShaderLevel.fromStorageValue("  EXTREME "))
        assertEquals(HdShaderLevel.MAX, HdShaderLevel.fromStorageValue("MAX"))
        assertEquals(HdShaderLevel.BALANCED, HdShaderLevel.fromStorageValue(null))
        assertEquals(HdShaderLevel.BALANCED, HdShaderLevel.fromStorageValue("unknown"))

        assertEquals(WeatherOverrideMode.CLEAR, WeatherOverrideMode.AUTO.next())
        assertEquals(WeatherOverrideMode.RAIN, WeatherOverrideMode.CLEAR.next())
        assertEquals(WeatherOverrideMode.AUTO, WeatherOverrideMode.RAIN.next())
        assertEquals(WeatherOverrideMode.RAIN, WeatherOverrideMode.fromStorageValue("rain"))
        assertEquals(WeatherOverrideMode.AUTO, WeatherOverrideMode.fromStorageValue("invalid"))

        assertEquals(SeasonOverrideMode.SPRING, SeasonOverrideMode.AUTO.next())
        assertEquals(SeasonOverrideMode.SUMMER, SeasonOverrideMode.SPRING.next())
        assertEquals(SeasonOverrideMode.AUTUMN, SeasonOverrideMode.SUMMER.next())
        assertEquals(SeasonOverrideMode.WINTER, SeasonOverrideMode.AUTUMN.next())
        assertEquals(SeasonOverrideMode.AUTO, SeasonOverrideMode.WINTER.next())
        assertEquals(SeasonOverrideMode.WINTER, SeasonOverrideMode.fromStorageValue("winter"))
        assertEquals(SeasonOverrideMode.AUTO, SeasonOverrideMode.fromStorageValue("unknown"))
    }

    @Test
    fun `WorldSeasonCalendar holds each season for 7 real-time days and never jumps on reopen`() {
        val anchor = 1_700_000_000_000L
        val day = WorldSeasonCalendar.ONE_DAY_MS

        // Hari 0..6 (termasuk tutup/buka HP berkali-kali): tetap Semi.
        val day0 = WorldSeasonCalendar.resolveStatus(anchor + 10_000L, anchor, SeasonOverrideMode.AUTO)
        assertEquals(WorldSeason.SPRING, day0.activeSeason)
        assertEquals(7, day0.remainingDays)
        assertTrue(day0.isAutoCalendar)

        val day6Late = WorldSeasonCalendar.resolveStatus(anchor + 6 * day + 23 * 3_600_000L, anchor, SeasonOverrideMode.AUTO)
        assertEquals(WorldSeason.SPRING, day6Late.activeSeason)
        assertEquals(1, day6Late.remainingDays)

        // Hari ke-7 -> Kemarau; hari ke-14 -> Gugur; hari ke-21 -> Salju; hari ke-28 -> kembali Semi.
        assertEquals(WorldSeason.SUMMER, WorldSeasonCalendar.resolveStatus(anchor + 7 * day, anchor, SeasonOverrideMode.AUTO).activeSeason)
        assertEquals(WorldSeason.AUTUMN, WorldSeasonCalendar.resolveStatus(anchor + 14 * day, anchor, SeasonOverrideMode.AUTO).activeSeason)
        assertEquals(WorldSeason.WINTER, WorldSeasonCalendar.resolveStatus(anchor + 21 * day, anchor, SeasonOverrideMode.AUTO).activeSeason)
        assertEquals(WorldSeason.SPRING, WorldSeasonCalendar.resolveStatus(anchor + 28 * day, anchor, SeasonOverrideMode.AUTO).activeSeason)

        // Override manual langsung mengunci musim pilihan.
        val forcedSnow = WorldSeasonCalendar.resolveStatus(anchor + 2 * day, anchor, SeasonOverrideMode.WINTER)
        assertEquals(WorldSeason.WINTER, forcedSnow.activeSeason)
        assertFalse(forcedSnow.isAutoCalendar)
    }

    @Test
    fun `OFF disables every HD and MAX effect on all API levels`() {
        val flags = HdShaderFeatureResolver.resolve(
            requestedLevel = HdShaderLevel.OFF,
            effectiveLevel = HdShaderLevel.OFF,
            apiLevel = 35,
            reduceFlashing = false
        )
        assertFalse(flags.isAnyHdEffectEnabled)
        assertFalse(flags.requiresMultiLayerRenderEffect)
        assertFalse(flags.usesAgslBackend)
        assertFalse(flags.colorGradingAndVignette)
        assertFalse(flags.selectiveBloom)
        assertFalse(flags.godRays)
        assertFalse(flags.ambientParticles)
        assertEquals(0, flags.maxAmbientParticles)
        assertFalse(flags.atmosphericHaze)
        assertFalse(flags.heatShimmer)
        assertFalse(flags.dynamicRimLight)
        assertFalse(flags.trueUvDistortion)
        assertFalse(flags.hdrSinglePassBloom)
        assertFalse(flags.hdrMultiPassBloom)
        assertFalse(flags.normalMapPerPixelLighting)
        assertFalse(flags.dynamicCastShadows)
        assertEquals(0, flags.shadowQualityTier)
        assertFalse(flags.rainPuddles)
        assertFalse(flags.dynamicWeather)
        assertFalse(flags.planarReflections)
        assertFalse(flags.volumetricCloudsAndSmoke)
        assertFalse(flags.depthOfFieldBlur)
        assertFalse(flags.cinematicChromaticAndGrain)
        assertFalse(flags.requiresAndroid13Note)
        assertEquals(0, flags.volumetricFogLayers)
        assertFalse(flags.foregroundVolumetricMist)
        assertFalse(flags.lakeSurfaceReflections)
        assertFalse(flags.lakeFloorCaustics)
        assertFalse(flags.botStatusShaders)
        assertFalse(flags.windSwayFoliage)
        assertFalse(flags.lensRaindrops)
        assertFalse(flags.globalLightningBolts)
    }

    @Test
    fun `BALANCED enables 4 lightweight effects and keeps single-Canvas fast path`() {
        val flags33 = HdShaderFeatureResolver.resolve(
            requestedLevel = HdShaderLevel.BALANCED,
            effectiveLevel = HdShaderLevel.BALANCED,
            apiLevel = 33,
            reduceFlashing = false
        )
        assertTrue(flags33.isAnyHdEffectEnabled)
        assertFalse(flags33.requiresMultiLayerRenderEffect)
        assertTrue(flags33.usesAgslBackend)
        assertTrue(flags33.colorGradingAndVignette)
        assertTrue(flags33.selectiveBloom)
        assertTrue(flags33.godRays)
        assertTrue(flags33.ambientParticles)
        assertEquals(48, flags33.maxAmbientParticles)
        assertFalse(flags33.atmosphericHaze)
        assertFalse(flags33.dynamicWeather)
        assertFalse(flags33.trueUvDistortion)
        assertFalse(flags33.dynamicCastShadows)
        assertEquals(0, flags33.shadowQualityTier)
        assertFalse(flags33.rainPuddles)
        assertFalse(flags33.requiresAndroid13Note)
        assertEquals(0, flags33.volumetricFogLayers)
        assertFalse(flags33.foregroundVolumetricMist)
        assertFalse(flags33.lakeSurfaceReflections)
        assertTrue(flags33.lakeFloorCaustics)
        assertTrue(flags33.botStatusShaders)
        assertTrue(flags33.windSwayFoliage)
        assertFalse(flags33.lensRaindrops)
        assertFalse(flags33.globalLightningBolts)
    }

    @Test
    fun `ULTRA keeps single-Canvas fast path and enables shimmer and rim-light on API 33+`() {
        val api33 = HdShaderFeatureResolver.resolve(
            requestedLevel = HdShaderLevel.ULTRA,
            effectiveLevel = HdShaderLevel.ULTRA,
            apiLevel = 33,
            reduceFlashing = false
        )
        assertFalse(api33.requiresMultiLayerRenderEffect)
        assertTrue(api33.usesAgslBackend)
        assertEquals(96, api33.maxAmbientParticles)
        assertTrue(api33.atmosphericHaze)
        assertTrue(api33.heatShimmer)
        assertTrue(api33.dynamicRimLight)
        assertTrue(api33.dynamicWeather)
        assertFalse(api33.trueUvDistortion)
        assertTrue(api33.dynamicCastShadows)
        assertEquals(1, api33.shadowQualityTier)
        assertFalse(api33.rainPuddles)
        assertFalse(api33.requiresAndroid13Note)
        assertEquals(2, api33.volumetricFogLayers)
        assertFalse(api33.foregroundVolumetricMist)
        assertTrue(api33.lakeSurfaceReflections)
        assertTrue(api33.lakeFloorCaustics)
        assertTrue(api33.botStatusShaders)
        assertTrue(api33.windSwayFoliage)
        assertTrue(api33.lensRaindrops)
        assertTrue(api33.globalLightningBolts)

        val api31 = HdShaderFeatureResolver.resolve(
            requestedLevel = HdShaderLevel.ULTRA,
            effectiveLevel = HdShaderLevel.ULTRA,
            apiLevel = 31,
            reduceFlashing = false
        )
        assertFalse(api31.heatShimmer)
        assertFalse(api31.dynamicRimLight)
        assertTrue(api31.requiresAndroid13Note)
        assertTrue(api31.dynamicCastShadows)
        assertEquals(1, api31.shadowQualityTier)
        assertFalse(api31.rainPuddles)
        assertEquals(2, api31.volumetricFogLayers)
        assertFalse(api31.foregroundVolumetricMist)
        assertTrue(api31.lakeSurfaceReflections)
        assertTrue(api31.lakeFloorCaustics)
        assertTrue(api31.botStatusShaders)
        assertTrue(api31.windSwayFoliage)
        assertTrue(api31.lensRaindrops)
        assertTrue(api31.globalLightningBolts)
    }

    @Test
    fun `EXTREME enables fast single-pass HDR bloom and next-gen effects on API 33+ and degrades gracefully`() {
        val extreme33 = HdShaderFeatureResolver.resolve(
            requestedLevel = HdShaderLevel.EXTREME,
            effectiveLevel = HdShaderLevel.EXTREME,
            apiLevel = 35,
            reduceFlashing = false,
            cinematicPostFxEnabled = true
        )
        assertTrue(extreme33.requiresMultiLayerRenderEffect)
        assertEquals(112, extreme33.maxAmbientParticles)
        assertTrue(extreme33.trueUvDistortion)
        assertFalse(extreme33.heatShimmer)
        assertTrue(extreme33.hdrSinglePassBloom)
        assertFalse(extreme33.hdrMultiPassBloom)
        assertTrue(extreme33.normalMapPerPixelLighting)
        assertTrue(extreme33.dynamicCastShadows)
        assertEquals(2, extreme33.shadowQualityTier)
        assertTrue(extreme33.rainPuddles)
        assertTrue(extreme33.dynamicWeather)
        assertTrue(extreme33.planarReflections)
        assertTrue(extreme33.volumetricCloudsAndSmoke)
        assertTrue(extreme33.depthOfFieldBlur)
        assertTrue(extreme33.cinematicChromaticAndGrain)
        assertFalse(extreme33.requiresAndroid13Note)
        assertEquals(3, extreme33.volumetricFogLayers)
        assertTrue(extreme33.foregroundVolumetricMist)
        assertTrue(extreme33.lakeSurfaceReflections)
        assertTrue(extreme33.lakeFloorCaustics)
        assertTrue(extreme33.botStatusShaders)
        assertTrue(extreme33.windSwayFoliage)
        assertTrue(extreme33.lensRaindrops)
        assertTrue(extreme33.globalLightningBolts)

        val extremeReduceFlash = HdShaderFeatureResolver.resolve(
            requestedLevel = HdShaderLevel.EXTREME,
            effectiveLevel = HdShaderLevel.EXTREME,
            apiLevel = 35,
            reduceFlashing = true,
            cinematicPostFxEnabled = true
        )
        assertFalse(extremeReduceFlash.cinematicChromaticAndGrain)
        assertFalse(extremeReduceFlash.allowPulsingEffects)
        assertFalse(extremeReduceFlash.globalLightningBolts)

        val extremeApi31 = HdShaderFeatureResolver.resolve(
            requestedLevel = HdShaderLevel.EXTREME,
            effectiveLevel = HdShaderLevel.EXTREME,
            apiLevel = 31,
            reduceFlashing = false,
            cinematicPostFxEnabled = true
        )
        assertFalse(extremeApi31.requiresMultiLayerRenderEffect)
        assertEquals(112, extremeApi31.maxAmbientParticles)
        assertTrue(extremeApi31.dynamicCastShadows)
        assertEquals(2, extremeApi31.shadowQualityTier)
        assertTrue(extremeApi31.rainPuddles)
        assertTrue(extremeApi31.planarReflections)
        assertFalse(extremeApi31.hdrSinglePassBloom)
        assertFalse(extremeApi31.hdrMultiPassBloom)
        assertTrue(extremeApi31.requiresAndroid13Note)
        assertEquals(3, extremeApi31.volumetricFogLayers)
        assertTrue(extremeApi31.foregroundVolumetricMist)
        assertTrue(extremeApi31.lakeSurfaceReflections)
        assertTrue(extremeApi31.lakeFloorCaustics)
        assertTrue(extremeApi31.botStatusShaders)
        assertTrue(extremeApi31.windSwayFoliage)
        assertTrue(extremeApi31.lensRaindrops)
        assertTrue(extremeApi31.globalLightningBolts)
    }

    @Test
    fun `MAX enables all 9 next-gen effects on API 33+ and degrades gracefully on API 29-32 and reduceFlashing`() {
        val max33 = HdShaderFeatureResolver.resolve(
            requestedLevel = HdShaderLevel.MAX,
            effectiveLevel = HdShaderLevel.MAX,
            apiLevel = 35,
            reduceFlashing = false,
            cinematicPostFxEnabled = true
        )
        assertTrue(max33.requiresMultiLayerRenderEffect)
        assertEquals(128, max33.maxAmbientParticles)
        assertTrue(max33.trueUvDistortion)
        assertFalse(max33.heatShimmer)
        assertFalse(max33.hdrSinglePassBloom)
        assertTrue(max33.hdrMultiPassBloom)
        assertTrue(max33.normalMapPerPixelLighting)
        assertTrue(max33.dynamicCastShadows)
        assertEquals(3, max33.shadowQualityTier)
        assertTrue(max33.rainPuddles)
        assertTrue(max33.dynamicWeather)
        assertTrue(max33.planarReflections)
        assertTrue(max33.volumetricCloudsAndSmoke)
        assertTrue(max33.depthOfFieldBlur)
        assertTrue(max33.cinematicChromaticAndGrain)
        assertFalse(max33.requiresAndroid13Note)
        assertEquals(3, max33.volumetricFogLayers)
        assertTrue(max33.foregroundVolumetricMist)
        assertTrue(max33.lakeSurfaceReflections)
        assertTrue(max33.lakeFloorCaustics)
        assertTrue(max33.botStatusShaders)
        assertTrue(max33.windSwayFoliage)
        assertTrue(max33.lensRaindrops)
        assertTrue(max33.globalLightningBolts)

        // reduceFlashing mematikan CA + film grain serta pulsing.
        val maxReduceFlash = HdShaderFeatureResolver.resolve(
            requestedLevel = HdShaderLevel.MAX,
            effectiveLevel = HdShaderLevel.MAX,
            apiLevel = 35,
            reduceFlashing = true,
            cinematicPostFxEnabled = true
        )
        assertFalse(maxReduceFlash.cinematicChromaticAndGrain)
        assertFalse(maxReduceFlash.allowPulsingEffects)
        assertFalse(maxReduceFlash.globalLightningBolts)

        // API 31 fallback: efek geometris/cuaca MAX tetap hidup, efek GPU 33+ nonaktif dengan catatan Android 13+.
        val maxApi31 = HdShaderFeatureResolver.resolve(
            requestedLevel = HdShaderLevel.MAX,
            effectiveLevel = HdShaderLevel.MAX,
            apiLevel = 31,
            reduceFlashing = false,
            cinematicPostFxEnabled = true
        )
        assertFalse(maxApi31.requiresMultiLayerRenderEffect)
        assertEquals(128, maxApi31.maxAmbientParticles)
        assertTrue(maxApi31.dynamicCastShadows)
        assertEquals(3, maxApi31.shadowQualityTier)
        assertTrue(maxApi31.rainPuddles)
        assertTrue(maxApi31.dynamicWeather)
        assertTrue(maxApi31.planarReflections)
        assertTrue(maxApi31.volumetricCloudsAndSmoke)
        assertFalse(maxApi31.trueUvDistortion)
        assertFalse(maxApi31.hdrMultiPassBloom)
        assertFalse(maxApi31.normalMapPerPixelLighting)
        assertFalse(maxApi31.depthOfFieldBlur)
        assertFalse(maxApi31.cinematicChromaticAndGrain)
        assertTrue(maxApi31.requiresAndroid13Note)
        assertEquals(3, maxApi31.volumetricFogLayers)
        assertTrue(maxApi31.foregroundVolumetricMist)
        assertTrue(maxApi31.lakeSurfaceReflections)
        assertTrue(maxApi31.lakeFloorCaustics)
        assertTrue(maxApi31.botStatusShaders)
        assertTrue(maxApi31.windSwayFoliage)
        assertTrue(maxApi31.lensRaindrops)
        assertTrue(maxApi31.globalLightningBolts)
    }
}
