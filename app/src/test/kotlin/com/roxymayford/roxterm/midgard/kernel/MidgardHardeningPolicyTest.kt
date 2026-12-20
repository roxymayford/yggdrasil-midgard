package com.roxymayford.roxterm.midgard.kernel

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MidgardHardeningPolicyTest {

    private val mb = 1024L * 1024L

    @Test
    fun `memory guard classifies normal, low, and critical thresholds cleanly`() {
        val normal = MidgardMemoryGuard.evaluate(
            availMemBytes = 1_500L * mb,
            totalMemBytes = 4_000L * mb,
            isLowMemoryFlag = false
        )
        assertEquals(MemoryPressureLevel.NORMAL, normal.level)
        assertNull(normal.warningMessage)

        val low = MidgardMemoryGuard.evaluate(
            availMemBytes = 400L * mb,
            totalMemBytes = 4_000L * mb,
            isLowMemoryFlag = false
        )
        assertEquals(MemoryPressureLevel.LOW, low.level)
        assertNotNull(low.warningMessage)
        assertTrue(low.warningMessage?.contains("n_jobs=-1") == true)

        val criticalByMb = MidgardMemoryGuard.evaluate(
            availMemBytes = 200L * mb,
            totalMemBytes = 4_000L * mb,
            isLowMemoryFlag = false
        )
        assertEquals(MemoryPressureLevel.CRITICAL, criticalByMb.level)

        val criticalByFlag = MidgardMemoryGuard.evaluate(
            availMemBytes = 1_000L * mb,
            totalMemBytes = 4_000L * mb,
            isLowMemoryFlag = true
        )
        assertEquals(MemoryPressureLevel.CRITICAL, criticalByFlag.level)

        val criticalByTrim = MidgardMemoryGuard.evaluate(
            availMemBytes = 1_200L * mb,
            totalMemBytes = 4_000L * mb,
            isLowMemoryFlag = false,
            trimLevel = 80
        )
        assertEquals(MemoryPressureLevel.CRITICAL, criticalByTrim.level)
    }

    @Test
    fun `lifecycle policy promotes FGS only when background and executing and sleeps after 10m idle`() {
        assertEquals(600_000L, MidgardLifecyclePolicy.IDLE_SHUTDOWN_TIMEOUT_MS)

        assertFalse(MidgardLifecyclePolicy.shouldPromoteForeground(isAppBackground = false, isExecutingCell = true))
        assertFalse(MidgardLifecyclePolicy.shouldPromoteForeground(isAppBackground = true, isExecutingCell = false))
        assertTrue(MidgardLifecyclePolicy.shouldPromoteForeground(isAppBackground = true, isExecutingCell = true))

        assertTrue(
            MidgardLifecyclePolicy.shouldScheduleIdleShutdown(
                isAppBackground = true,
                isExecutingCell = false,
                isKernelInitialized = true
            )
        )
        assertFalse(
            MidgardLifecyclePolicy.shouldScheduleIdleShutdown(
                isAppBackground = true,
                isExecutingCell = true,
                isKernelInitialized = true
            )
        )
        assertFalse(
            MidgardLifecyclePolicy.shouldScheduleIdleShutdown(
                isAppBackground = false,
                isExecutingCell = false,
                isKernelInitialized = true
            )
        )
    }
}
