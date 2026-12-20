package com.roxymayford.roxterm.midgard.kernel

import androidx.compose.runtime.Immutable

/**
 * Tingkatan tekanan memori perangkat untuk memberi peringatan dini sebelum OOM di `:midgard_kernel`.
 */
enum class MemoryPressureLevel {
    NORMAL,
    LOW,
    CRITICAL
}

/**
 * Ringkasan pembacaan memori perangkat dan saran mitigasi untuk notebook Midgard.
 */
@Immutable
data class MidgardMemoryStatus(
    val level: MemoryPressureLevel = MemoryPressureLevel.NORMAL,
    val availableMb: Long = 0L,
    val totalMb: Long = 0L,
    val warningMessage: String? = null
)

/**
 * Penilai kondisi memori perangkat murni tanpa ketergantungan Android Context agar mudah diuji JVM.
 */
object MidgardMemoryGuard {

    private const val BYTES_PER_MB = 1024L * 1024L
    private const val CRITICAL_AVAIL_MB = 250L
    private const val LOW_AVAIL_MB = 450L
    private const val CRITICAL_AVAIL_PERCENT = 10
    private const val LOW_AVAIL_PERCENT = 15
    private const val TRIM_LEVEL_BACKGROUND = 40
    private const val TRIM_LEVEL_COMPLETE = 80

    fun evaluate(
        availMemBytes: Long,
        totalMemBytes: Long,
        isLowMemoryFlag: Boolean,
        trimLevel: Int = 0
    ): MidgardMemoryStatus {
        val availMb = availMemBytes.coerceAtLeast(0L) / BYTES_PER_MB
        val totalMb = totalMemBytes.coerceAtLeast(0L) / BYTES_PER_MB
        val availPct = if (totalMb > 0L) {
            ((availMb * 100L) / totalMb).toInt()
        } else {
            100
        }

        val level = when {
            isLowMemoryFlag ||
                availMb < CRITICAL_AVAIL_MB ||
                (totalMb > 0L && availPct < CRITICAL_AVAIL_PERCENT) ||
                trimLevel >= TRIM_LEVEL_COMPLETE -> MemoryPressureLevel.CRITICAL
            availMb < LOW_AVAIL_MB ||
                (totalMb > 0L && availPct < LOW_AVAIL_PERCENT) ||
                trimLevel >= TRIM_LEVEL_BACKGROUND -> MemoryPressureLevel.LOW
            else -> MemoryPressureLevel.NORMAL
        }

        val warning = if (level == MemoryPressureLevel.NORMAL) {
            null
        } else {
            "RAM tersisa rendah (~${availMb} MB). Hindari n_jobs=-1 pada scikit-learn dan restart kernel jika terasa berat."
        }

        return MidgardMemoryStatus(
            level = level,
            availableMb = availMb,
            totalMb = totalMb,
            warningMessage = warning
        )
    }
}

/**
 * Kebijakan deterministik kapan `:midgard_kernel` naik ke Foreground Service (`specialUse`)
 * serta kapan kernel idle dimatikan otomatis di background untuk menghemat RAM MIUI/Android.
 */
object MidgardLifecyclePolicy {

    const val IDLE_SHUTDOWN_TIMEOUT_MS: Long = 10L * 60L * 1000L

    fun shouldPromoteForeground(
        isAppBackground: Boolean,
        isExecutingCell: Boolean
    ): Boolean = isAppBackground && isExecutingCell

    fun shouldScheduleIdleShutdown(
        isAppBackground: Boolean,
        isExecutingCell: Boolean,
        isKernelInitialized: Boolean
    ): Boolean = isAppBackground && !isExecutingCell && isKernelInitialized
}
