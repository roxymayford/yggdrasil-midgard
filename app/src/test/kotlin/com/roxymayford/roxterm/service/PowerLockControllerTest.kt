package com.roxymayford.roxterm.service

import com.roxymayford.roxterm.ui.navigation.InMemoryUiPreferencesStorage
import com.roxymayford.roxterm.ui.navigation.RoxHapticsController
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PowerLockControllerTest {

    private class FakeSystemLockBackend : SystemLockBackend {
        var wifiAcquireCalls = 0
        var wifiReleaseCalls = 0
        var wakeAcquireCalls = 0
        var wakeReleaseCalls = 0
        var wifiHeld = false
        var wakeHeld = false

        override fun acquireWifiLock() {
            wifiAcquireCalls += 1
            wifiHeld = true
        }

        override fun releaseWifiLock() {
            wifiReleaseCalls += 1
            wifiHeld = false
        }

        override fun acquireWakeLock() {
            wakeAcquireCalls += 1
            wakeHeld = true
        }

        override fun releaseWakeLock() {
            wakeReleaseCalls += 1
            wakeHeld = false
        }
    }

    @Test
    fun `wifiLock is acquired automatically while active and wakeLock defaults to OFF`() {
        val backend = FakeSystemLockBackend()
        val storage = InMemoryUiPreferencesStorage()
        val controller = PowerLockController(backend = backend, storage = storage)

        assertFalse(controller.isWakeLockEnabled.value)
        assertFalse(controller.isWifiLockHeld.value)
        assertFalse(controller.isWakeLockHeld.value)

        controller.setSessionActive(true)
        assertTrue(controller.isWifiLockHeld.value)
        assertTrue(backend.wifiHeld)
        assertFalse(controller.isWakeLockHeld.value)
        assertFalse(backend.wakeHeld)
        assertEquals(1, backend.wifiAcquireCalls)
        assertEquals(0, backend.wakeAcquireCalls)

        // Pemanggilan berulang bersifat idempoten
        controller.setSessionActive(true)
        assertEquals(1, backend.wifiAcquireCalls)

        controller.setSessionActive(false)
        assertFalse(controller.isWifiLockHeld.value)
        assertFalse(backend.wifiHeld)
        assertEquals(1, backend.wifiReleaseCalls)
    }

    @Test
    fun `toggleWakeLock persists preference and acquires or releases only when session active`() {
        val backend = FakeSystemLockBackend()
        val storage = InMemoryUiPreferencesStorage()
        val controller = PowerLockController(backend = backend, storage = storage)

        // Toggle ON sebelum sesi aktif hanya menyimpan preferensi tanpa mengunci CPU dulu
        assertTrue(controller.toggleWakeLock())
        assertTrue(controller.isWakeLockEnabled.value)
        assertTrue(storage.readBoolean(RoxHapticsController.KEY_WAKELOCK_ENABLED, false))
        assertFalse(controller.isWakeLockHeld.value)
        assertEquals(0, backend.wakeAcquireCalls)

        // Saat sesi menjadi aktif, kedua lock langsung diambil
        controller.setSessionActive(true)
        assertTrue(controller.isWifiLockHeld.value)
        assertTrue(controller.isWakeLockHeld.value)
        assertTrue(backend.wakeHeld)
        assertEquals(1, backend.wakeAcquireCalls)

        // Toggle OFF saat sesi aktif langsung melepas WakeLock sementara WifiLock tetap aktif
        assertFalse(controller.toggleWakeLock())
        assertFalse(controller.isWakeLockEnabled.value)
        assertFalse(controller.isWakeLockHeld.value)
        assertFalse(backend.wakeHeld)
        assertTrue(controller.isWifiLockHeld.value)
        assertEquals(1, backend.wakeReleaseCalls)
    }

    @Test
    fun `releaseAll releases hardware locks without erasing saved wakeLock preference`() {
        val backend = FakeSystemLockBackend()
        val storage = InMemoryUiPreferencesStorage()
        val controller = PowerLockController(backend = backend, storage = storage)

        controller.setWakeLockEnabled(true)
        controller.setSessionActive(true)
        assertTrue(controller.isWifiLockHeld.value)
        assertTrue(controller.isWakeLockHeld.value)

        controller.releaseAll()
        assertFalse(controller.isWifiLockHeld.value)
        assertFalse(controller.isWakeLockHeld.value)
        assertFalse(backend.wifiHeld)
        assertFalse(backend.wakeHeld)
        assertTrue(storage.readBoolean(RoxHapticsController.KEY_WAKELOCK_ENABLED, false))

        // Instans baru membaca preferensi WakeLock yang tersimpan
        val reloaded = PowerLockController(backend = backend, storage = storage)
        assertTrue(reloaded.isWakeLockEnabled.value)
    }
}
