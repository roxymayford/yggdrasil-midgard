package com.roxymayford.roxterm.ui.settings.hub

import com.roxymayford.roxterm.domain.model.HdShaderFeatureResolver
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.PowerDowngradeReason
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldSeason
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit deterministik untuk logika murni [SettingsTab] dan [SettingsHubLogic].
 */
class SettingsHubLogicTest {

    @Test
    fun `SettingsTab contains 6 ordered tabs including SERVER`() {
        assertEquals(6, SettingsTab.entries.size)
        assertEquals(
            listOf(
                SettingsTab.GRAFIK,
                SettingsTab.SUARA,
                SettingsTab.KONTROL,
                SettingsTab.FILE,
                SettingsTab.SERVER,
                SettingsTab.SISTEM
            ),
            SettingsTab.entries
        )
    }

    @Test
    fun `SettingsTab parses stored names case-insensitively and falls back to GRAFIK`() {
        assertEquals(SettingsTab.GRAFIK, SettingsTab.fromStoredName("GRAFIK"))
        assertEquals(SettingsTab.SUARA, SettingsTab.fromStoredName("suara"))
        assertEquals(SettingsTab.KONTROL, SettingsTab.fromStoredName(" Kontrol "))
        assertEquals(SettingsTab.FILE, SettingsTab.fromStoredName("FILE"))
        assertEquals(SettingsTab.SERVER, SettingsTab.fromStoredName("SERVER"))
        assertEquals(SettingsTab.SERVER, SettingsTab.fromStoredName("server"))
        assertEquals(SettingsTab.SISTEM, SettingsTab.fromStoredName("SISTEM"))
        assertEquals(SettingsTab.GRAFIK, SettingsTab.fromStoredName(null))
        assertEquals(SettingsTab.GRAFIK, SettingsTab.fromStoredName("UNKNOWN_TAB"))
    }

    @Test
    fun `weather selector is enabled on ULTRA or higher or during WINTER only`() {
        for (level in HdShaderLevel.entries) {
            for (season in WorldSeason.entries) {
                val expected = level.isUltraOrHigher || season == WorldSeason.WINTER
                assertEquals(expected, SettingsHubLogic.isWeatherSelectable(level, season))
                val reason = SettingsHubLogic.weatherDisabledReason(level, season)
                if (expected) {
                    assertNull(reason)
                } else {
                    assertNotNull(reason)
                    assertTrue(reason?.isNotBlank() == true)
                }
            }
        }
    }

    @Test
    fun `post-fx toggle requires EXTREME or MAX and reduceFlashing disabled`() {
        assertFalse(SettingsHubLogic.isPostFxSelectable(HdShaderLevel.OFF, reduceFlashing = false))
        assertFalse(SettingsHubLogic.isPostFxSelectable(HdShaderLevel.BALANCED, reduceFlashing = false))
        assertFalse(SettingsHubLogic.isPostFxSelectable(HdShaderLevel.ULTRA, reduceFlashing = false))
        assertTrue(SettingsHubLogic.isPostFxSelectable(HdShaderLevel.EXTREME, reduceFlashing = false))
        assertTrue(SettingsHubLogic.isPostFxSelectable(HdShaderLevel.MAX, reduceFlashing = false))

        assertFalse(SettingsHubLogic.isPostFxSelectable(HdShaderLevel.EXTREME, reduceFlashing = true))
        assertFalse(SettingsHubLogic.isPostFxSelectable(HdShaderLevel.MAX, reduceFlashing = true))

        assertNull(SettingsHubLogic.postFxDisabledReason(HdShaderLevel.MAX, reduceFlashing = false))
        assertTrue(
            SettingsHubLogic.postFxDisabledReason(HdShaderLevel.MAX, reduceFlashing = true)
                ?.contains("Kurangi Kilat") == true
        )
        assertTrue(
            SettingsHubLogic.postFxDisabledReason(HdShaderLevel.ULTRA, reduceFlashing = false)
                ?.contains("Extreme") == true
        )
    }

    @Test
    fun `weatherOptionLabel maps RAIN to Badai during winter and keeps labels otherwise`() {
        assertEquals("Badai", SettingsHubLogic.weatherOptionLabel(WeatherOverrideMode.RAIN, WorldSeason.WINTER))
        assertEquals("Hujan", SettingsHubLogic.weatherOptionLabel(WeatherOverrideMode.RAIN, WorldSeason.SPRING))
        assertEquals("Cerah", SettingsHubLogic.weatherOptionLabel(WeatherOverrideMode.CLEAR, WorldSeason.WINTER))
        assertEquals("Auto", SettingsHubLogic.weatherOptionLabel(WeatherOverrideMode.AUTO, WorldSeason.WINTER))
    }

    @Test
    fun `every HdShaderLevel provides a non-blank description`() {
        for (level in HdShaderLevel.entries) {
            assertTrue(SettingsHubLogic.shaderLevelDescription(level).isNotBlank())
        }
    }

    @Test
    fun `resolveShaderNotice combines power downgrade and Android 13 requirements`() {
        assertNull(
            SettingsHubLogic.resolveShaderNotice(
                requestedLevel = HdShaderLevel.BALANCED,
                effectiveLevel = HdShaderLevel.BALANCED,
                powerDowngradeReason = null,
                sdkInt = 31
            )
        )

        val api31Max = SettingsHubLogic.resolveShaderNotice(
            requestedLevel = HdShaderLevel.MAX,
            effectiveLevel = HdShaderLevel.MAX,
            powerDowngradeReason = null,
            sdkInt = HdShaderFeatureResolver.AGSL_MIN_API_LEVEL - 1
        )
        assertTrue(api31Max?.contains("Android 13+") == true)

        val api34PowerDowngrade = SettingsHubLogic.resolveShaderNotice(
            requestedLevel = HdShaderLevel.MAX,
            effectiveLevel = HdShaderLevel.EXTREME,
            powerDowngradeReason = PowerDowngradeReason.LOW_BATTERY,
            sdkInt = HdShaderFeatureResolver.AGSL_MIN_API_LEVEL + 1
        )
        assertTrue(api34PowerDowngrade?.contains("Extreme") == true)
        assertTrue(api34PowerDowngrade?.contains("baterai") == true)

        val bothReasons = SettingsHubLogic.resolveShaderNotice(
            requestedLevel = HdShaderLevel.ULTRA,
            effectiveLevel = HdShaderLevel.BALANCED,
            powerDowngradeReason = PowerDowngradeReason.THERMAL_SEVERE,
            sdkInt = 30
        )
        assertTrue(bothReasons?.contains("Balanced") == true)
        assertTrue(bothReasons?.contains("Android 13+") == true)
    }
}
