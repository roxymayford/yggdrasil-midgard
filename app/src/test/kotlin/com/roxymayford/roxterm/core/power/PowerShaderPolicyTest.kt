package com.roxymayford.roxterm.core.power

import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.PowerDowngradeReason
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit untuk [PowerShaderPolicy] — proteksi downgrade 1 tingkat saat baterai rendah,
 * Battery Saver aktif, atau suhu perangkat mencapai `THERMAL_STATUS_SEVERE`.
 */
class PowerShaderPolicyTest {

    @Test
    fun `normal battery and cool thermal produce no downgrade`() {
        val constraint = PowerShaderPolicy.evaluate(
            batteryPercent = 65,
            isCharging = false,
            isPowerSaveMode = false,
            thermalStatus = 1
        )
        assertFalse(constraint.shouldDowngradeOneStep)
        assertNull(constraint.reason)
        assertEquals(
            HdShaderLevel.ULTRA,
            PowerShaderPolicy.resolveEffectiveLevel(HdShaderLevel.ULTRA, constraint)
        )
    }

    @Test
    fun `battery at or below 15 percent while discharging triggers downgrade`() {
        val atBoundary = PowerShaderPolicy.evaluate(
            batteryPercent = 15,
            isCharging = false,
            isPowerSaveMode = false,
            thermalStatus = 0
        )
        assertTrue(atBoundary.shouldDowngradeOneStep)
        assertEquals(PowerDowngradeReason.LOW_BATTERY, atBoundary.reason)
        assertEquals(
            HdShaderLevel.EXTREME,
            PowerShaderPolicy.resolveEffectiveLevel(HdShaderLevel.MAX, atBoundary)
        )
        assertEquals(
            HdShaderLevel.ULTRA,
            PowerShaderPolicy.resolveEffectiveLevel(HdShaderLevel.EXTREME, atBoundary)
        )
        assertEquals(
            HdShaderLevel.BALANCED,
            PowerShaderPolicy.resolveEffectiveLevel(HdShaderLevel.ULTRA, atBoundary)
        )
        assertEquals(
            HdShaderLevel.OFF,
            PowerShaderPolicy.resolveEffectiveLevel(HdShaderLevel.BALANCED, atBoundary)
        )

        val aboveBoundary = PowerShaderPolicy.evaluate(
            batteryPercent = 16,
            isCharging = false,
            isPowerSaveMode = false,
            thermalStatus = 0
        )
        assertFalse(aboveBoundary.shouldDowngradeOneStep)

        val chargingAt10 = PowerShaderPolicy.evaluate(
            batteryPercent = 10,
            isCharging = true,
            isPowerSaveMode = false,
            thermalStatus = 0
        )
        assertFalse(chargingAt10.shouldDowngradeOneStep)
    }

    @Test
    fun `battery saver and severe thermal trigger downgrade with expected priority`() {
        val saver = PowerShaderPolicy.evaluate(
            batteryPercent = 80,
            isCharging = false,
            isPowerSaveMode = true,
            thermalStatus = 1
        )
        assertTrue(saver.shouldDowngradeOneStep)
        assertEquals(PowerDowngradeReason.BATTERY_SAVER, saver.reason)

        val thermal = PowerShaderPolicy.evaluate(
            batteryPercent = 10,
            isCharging = false,
            isPowerSaveMode = true,
            thermalStatus = PowerShaderPolicy.THERMAL_STATUS_SEVERE_THRESHOLD
        )
        assertTrue(thermal.shouldDowngradeOneStep)
        assertEquals(PowerDowngradeReason.THERMAL_SEVERE, thermal.reason)
    }

    @Test
    fun `transitionBannerMessage reports downgrade and recovery cleanly`() {
        val downMsg = PowerShaderPolicy.transitionBannerMessage(
            previousEffective = HdShaderLevel.ULTRA,
            newEffective = HdShaderLevel.BALANCED,
            requestedLevel = HdShaderLevel.ULTRA,
            reason = PowerDowngradeReason.THERMAL_SEVERE
        )
        assertNotNull(downMsg)
        assertTrue(downMsg?.contains("Balanced") == true)

        val upMsg = PowerShaderPolicy.transitionBannerMessage(
            previousEffective = HdShaderLevel.BALANCED,
            newEffective = HdShaderLevel.ULTRA,
            requestedLevel = HdShaderLevel.ULTRA,
            reason = null
        )
        assertNotNull(upMsg)
        assertTrue(upMsg?.contains("Ultra") == true)

        val unchanged = PowerShaderPolicy.transitionBannerMessage(
            previousEffective = HdShaderLevel.BALANCED,
            newEffective = HdShaderLevel.BALANCED,
            requestedLevel = HdShaderLevel.BALANCED,
            reason = null
        )
        assertNull(unchanged)
    }
}
