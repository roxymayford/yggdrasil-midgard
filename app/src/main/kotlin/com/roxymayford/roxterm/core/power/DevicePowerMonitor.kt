package com.roxymayford.roxterm.core.power

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.PowerDowngradeReason
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf

/**
 * Batasan daya & suhu perangkat terhadap tingkat kualitas HD Shader aktif.
 */
@Immutable
data class PowerShaderConstraint(
    val shouldDowngradeOneStep: Boolean = false,
    val reason: PowerDowngradeReason? = null
) {
    companion object {
        val NONE = PowerShaderConstraint(shouldDowngradeOneStep = false, reason = null)
    }
}

/**
 * Kontrak penyedia aliran batasan daya & suhu perangkat agar [WorldViewModel] mudah diuji tanpa Android [Context].
 */
interface PowerConstraintProvider {
    val constraintFlow: Flow<PowerShaderConstraint>

    companion object {
        val UNCONSTRAINED: PowerConstraintProvider = object : PowerConstraintProvider {
            override val constraintFlow: Flow<PowerShaderConstraint> = flowOf(PowerShaderConstraint.NONE)
        }
    }
}

/**
 * Kebijakan murni penentuan downgrade 1 tingkat HD Shader saat baterai kritis (`<= 15%`),
 * Battery Saver aktif, atau status termal perangkat mencapai `THERMAL_STATUS_SEVERE` ke atas.
 */
object PowerShaderPolicy {
    const val LOW_BATTERY_THRESHOLD_PERCENT = 15

    /**
     * Nilai konstanta Android [PowerManager.THERMAL_STATUS_SEVERE] (`3`) diduplikasi sebagai integer murni
     * agar dapat diuji di unit test JVM tanpa ketergantungan stub Android SDK.
     */
    const val THERMAL_STATUS_SEVERE_THRESHOLD = 3

    fun evaluate(
        batteryPercent: Int,
        isCharging: Boolean,
        isPowerSaveMode: Boolean,
        thermalStatus: Int
    ): PowerShaderConstraint {
        if (thermalStatus >= THERMAL_STATUS_SEVERE_THRESHOLD) {
            return PowerShaderConstraint(
                shouldDowngradeOneStep = true,
                reason = PowerDowngradeReason.THERMAL_SEVERE
            )
        }
        if (isPowerSaveMode) {
            return PowerShaderConstraint(
                shouldDowngradeOneStep = true,
                reason = PowerDowngradeReason.BATTERY_SAVER
            )
        }
        if (batteryPercent in 0..LOW_BATTERY_THRESHOLD_PERCENT && !isCharging) {
            return PowerShaderConstraint(
                shouldDowngradeOneStep = true,
                reason = PowerDowngradeReason.LOW_BATTERY
            )
        }
        return PowerShaderConstraint.NONE
    }

    /** Menghitung level shader efektif dari pilihan pengguna dan batasan daya/suhu aktif. */
    fun resolveEffectiveLevel(
        requestedLevel: HdShaderLevel,
        constraint: PowerShaderConstraint
    ): HdShaderLevel = if (constraint.shouldDowngradeOneStep) {
        requestedLevel.downgradeOneStep()
    } else {
        requestedLevel
    }

    /** Pesan banner singkat saat terjadi transisi penurunan atau pemulihan otomatis shader. */
    fun transitionBannerMessage(
        previousEffective: HdShaderLevel,
        newEffective: HdShaderLevel,
        requestedLevel: HdShaderLevel,
        reason: PowerDowngradeReason?
    ): String? {
        if (previousEffective == newEffective) return null
        return if (newEffective.ordinal < previousEffective.ordinal && reason != null) {
            "Shader turun ke ${newEffective.displayLabel} (${reason.shortLabel})"
        } else if (newEffective.ordinal > previousEffective.ordinal && newEffective == requestedLevel) {
            "Shader kembali ke ${newEffective.displayLabel}"
        } else {
            null
        }
    }
}

/**
 * Pemantau reaktif status baterai, mode Hemat Daya (Battery Saver), dan status termal (API 29+)
 * yang membersihkan seluruh listener & BroadcastReceiver secara otomatis di `awaitClose`.
 */
class DevicePowerMonitor(context: Context) : PowerConstraintProvider {
    private val appContext = context.applicationContext

    override val constraintFlow: Flow<PowerShaderConstraint> = callbackFlow {
        val powerManager = appContext.getSystemService(PowerManager::class.java)

        var batteryPercent = 100
        var isCharging = false
        var isPowerSaveMode = safeReadPowerSaveMode(powerManager)
        var thermalStatus = safeReadThermalStatus(powerManager)

        fun updateFromBatteryIntent(intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) {
                batteryPercent = ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
            }
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL ||
                plugged != 0
        }

        fun emitCurrent() {
            trySend(
                PowerShaderPolicy.evaluate(
                    batteryPercent = batteryPercent,
                    isCharging = isCharging,
                    isPowerSaveMode = isPowerSaveMode,
                    thermalStatus = thermalStatus
                )
            )
        }

        val stickyBattery = try {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (error: RuntimeException) {
            SafeLogger.w(TAG, "Gagal membaca status baterai awal", error)
            null
        }
        updateFromBatteryIntent(stickyBattery)
        emitCurrent()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_BATTERY_CHANGED -> {
                        updateFromBatteryIntent(intent)
                        emitCurrent()
                    }
                    PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                        isPowerSaveMode = safeReadPowerSaveMode(powerManager)
                        emitCurrent()
                    }
                }
            }
        }

        val intentFilter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }

        var receiverRegistered = false
        try {
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                intentFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        } catch (error: RuntimeException) {
            SafeLogger.w(TAG, "Gagal mendaftarkan BroadcastReceiver daya", error)
        }

        val thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
            thermalStatus = status
            emitCurrent()
        }
        var thermalRegistered = false
        if (powerManager != null) {
            try {
                powerManager.addThermalStatusListener(thermalListener)
                thermalRegistered = true
            } catch (error: RuntimeException) {
                SafeLogger.w(TAG, "Gagal mendaftarkan thermal listener", error)
            }
        }

        awaitClose {
            if (receiverRegistered) {
                try {
                    appContext.unregisterReceiver(receiver)
                } catch (error: RuntimeException) {
                    SafeLogger.w(TAG, "Gagal melepas BroadcastReceiver daya", error)
                }
            }
            if (thermalRegistered && powerManager != null) {
                try {
                    powerManager.removeThermalStatusListener(thermalListener)
                } catch (error: RuntimeException) {
                    SafeLogger.w(TAG, "Gagal melepas thermal listener", error)
                }
            }
        }
    }.distinctUntilChanged()

    private fun safeReadPowerSaveMode(powerManager: PowerManager?): Boolean {
        return try {
            powerManager?.isPowerSaveMode == true
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun safeReadThermalStatus(powerManager: PowerManager?): Int {
        return try {
            powerManager?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
        } catch (_: RuntimeException) {
            PowerManager.THERMAL_STATUS_NONE
        }
    }

    companion object {
        private const val TAG = "DevicePowerMonitor"
    }
}
