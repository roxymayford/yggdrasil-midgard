package com.roxymayford.roxterm.service

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.navigation.RoxHapticsController
import com.roxymayford.roxterm.ui.navigation.UiPreferencesStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Abstraksi backend penguncian daya sistem (WiFi Lock & Partial WakeLock)
 * agar pengelolaan status [PowerLockController] dapat diuji secara deterministik di JVM.
 */
interface SystemLockBackend {
    fun acquireWifiLock()

    fun releaseWifiLock()

    fun acquireWakeLock()

    fun releaseWakeLock()
}

/**
 * Implementasi [SystemLockBackend] Android berbasis [WifiManager.WifiLock]
 * (`WIFI_MODE_FULL_LOW_LATENCY`, tersedia mulai API 29) dan [PowerManager.PARTIAL_WAKE_LOCK].
 */
class AndroidSystemLockBackend(
    context: Context
) : SystemLockBackend {

    private val appContext: Context = context.applicationContext

    private val powerManager: PowerManager? by lazy {
        appContext.getSystemService(PowerManager::class.java)
    }

    private val wifiManager: WifiManager? by lazy {
        appContext.getSystemService(WifiManager::class.java)
    }

    private val wakeLock: PowerManager.WakeLock? by lazy {
        powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG)?.apply {
            setReferenceCounted(false)
        }
    }

    private val wifiLock: WifiManager.WifiLock? by lazy {
        wifiManager?.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, WIFILOCK_TAG)?.apply {
            setReferenceCounted(false)
        }
    }

    override fun acquireWifiLock() {
        try {
            val lock = wifiLock ?: return
            if (!lock.isHeld) {
                lock.acquire()
            }
        } catch (e: RuntimeException) {
            SafeLogger.w(TAG, "Failed to acquire WifiLock", e)
        }
    }

    override fun releaseWifiLock() {
        try {
            val lock = wifiLock ?: return
            if (lock.isHeld) {
                lock.release()
            }
        } catch (e: RuntimeException) {
            SafeLogger.w(TAG, "Failed to release WifiLock", e)
        }
    }

    @SuppressLint("WakelockTimeout")
    override fun acquireWakeLock() {
        try {
            val lock = wakeLock ?: return
            if (!lock.isHeld) {
                lock.acquire()
            }
        } catch (e: RuntimeException) {
            SafeLogger.w(TAG, "Failed to acquire Partial WakeLock", e)
        }
    }

    override fun releaseWakeLock() {
        try {
            val lock = wakeLock ?: return
            if (lock.isHeld) {
                lock.release()
            }
        } catch (e: RuntimeException) {
            SafeLogger.w(TAG, "Failed to release Partial WakeLock", e)
        }
    }

    private companion object {
        const val TAG = "AndroidSystemLockBackend"
        const val WAKELOCK_TAG = "roxterm:ssh_wakelock"
        const val WIFILOCK_TAG = "roxterm:ssh_wifilock"
    }
}

/**
 * Pengendali idempoten untuk `WifiLock` otomatis selama sesi SSH berjalan serta `Partial WakeLock`
 * persisten ala Termux yang dapat diaktifkan/nonaktifkan pengguna dari notifikasi atau Settings.
 */
class PowerLockController(
    private val backend: SystemLockBackend,
    private val storage: UiPreferencesStorage
) {

    private val lock = Any()
    private var sessionActive = false

    private val _isWakeLockEnabled = MutableStateFlow(
        storage.readBoolean(RoxHapticsController.KEY_WAKELOCK_ENABLED, false)
    )
    val isWakeLockEnabled: StateFlow<Boolean> = _isWakeLockEnabled.asStateFlow()

    private val _isWifiLockHeld = MutableStateFlow(false)
    val isWifiLockHeld: StateFlow<Boolean> = _isWifiLockHeld.asStateFlow()

    private val _isWakeLockHeld = MutableStateFlow(false)
    val isWakeLockHeld: StateFlow<Boolean> = _isWakeLockHeld.asStateFlow()

    /**
     * Mengubah status sesi aktif: saat `true`, `WifiLock` selalu diambil otomatis dan `WakeLock`
     * diambil bila preferensi pengguna aktif; saat `false`, seluruh lock dilepas dengan aman.
     */
    fun setSessionActive(active: Boolean) {
        synchronized(lock) {
            sessionActive = active
            if (active) {
                if (!_isWifiLockHeld.value) {
                    backend.acquireWifiLock()
                    _isWifiLockHeld.value = true
                }
                if (_isWakeLockEnabled.value && !_isWakeLockHeld.value) {
                    backend.acquireWakeLock()
                    _isWakeLockHeld.value = true
                }
            } else {
                if (_isWakeLockHeld.value) {
                    backend.releaseWakeLock()
                    _isWakeLockHeld.value = false
                }
                if (_isWifiLockHeld.value) {
                    backend.releaseWifiLock()
                    _isWifiLockHeld.value = false
                }
            }
        }
    }

    /**
     * Mengatur preferensi `WakeLock` persisten pengguna dan langsung menerapkannya bila sesi aktif.
     */
    fun setWakeLockEnabled(enabled: Boolean) {
        synchronized(lock) {
            storage.writeBoolean(RoxHapticsController.KEY_WAKELOCK_ENABLED, enabled)
            _isWakeLockEnabled.value = enabled
            if (sessionActive) {
                if (enabled && !_isWakeLockHeld.value) {
                    backend.acquireWakeLock()
                    _isWakeLockHeld.value = true
                } else if (!enabled && _isWakeLockHeld.value) {
                    backend.releaseWakeLock()
                    _isWakeLockHeld.value = false
                }
            } else if (!enabled && _isWakeLockHeld.value) {
                backend.releaseWakeLock()
                _isWakeLockHeld.value = false
            }
        }
    }

    /**
     * Membalik status toggle `WakeLock` dan mengembalikan status terbaru.
     */
    fun toggleWakeLock(): Boolean {
        synchronized(lock) {
            val next = !_isWakeLockEnabled.value
            setWakeLockEnabled(next)
            return next
        }
    }

    /**
     * Melepas seluruh lock aktif (misalnya saat `Service.onDestroy`) tanpa mengubah preferensi tersimpan.
     */
    fun releaseAll() {
        synchronized(lock) {
            sessionActive = false
            if (_isWakeLockHeld.value) {
                backend.releaseWakeLock()
                _isWakeLockHeld.value = false
            }
            if (_isWifiLockHeld.value) {
                backend.releaseWifiLock()
                _isWifiLockHeld.value = false
            }
        }
    }
}
