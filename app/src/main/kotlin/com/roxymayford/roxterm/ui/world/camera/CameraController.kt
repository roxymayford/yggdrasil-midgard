package com.roxymayford.roxterm.ui.world.camera

import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/**
 * Konfigurasi parameter kamera 2D platformer: kotak *deadzone*, jarak *look-ahead*,
 * laju pemulusan eksponensial, dan parameter *trauma shake*.
 */
@Immutable
data class CameraConfig(
    val deadzoneHalfW: Float = 36f,
    val deadzoneHalfH: Float = 24f,
    val lookAheadDist: Float = 28f,
    val lookAheadRate: Float = 6.0f,
    val followRateX: Float = 8.5f,
    val followRateY: Float = 7.0f,
    val traumaDecayRate: Float = 1.4f,
    val maxShakeOffsetPx: Float = 7.0f
)

/**
 * Pengendali kamera platformer 2D murni Kotlin (zero Android dependencies) dengan *deadzone*,
 * *eased look-ahead*, pemulusan eksponensial independen frame rate `1 - exp(-rate * dt)`,
 * pembatasan (*clamping*) ketat di dalam batas dunia, *pixel snapping*, dan *trauma shake* aditif.
 */
class CameraController(
    private val config: CameraConfig = CameraConfig(),
    initialTargetX: Float = 0f,
    initialTargetY: Float = 0f
) {
    var focusX: Float = initialTargetX
        private set

    var focusY: Float = initialTargetY
        private set

    var lookAheadX: Float = config.lookAheadDist
        private set

    var centerX: Float = initialTargetX + config.lookAheadDist
        private set

    var centerY: Float = initialTargetY
        private set

    var originX: Float = 0f
        private set

    var originY: Float = 0f
        private set

    var trauma: Float = 0f
        private set

    var shakeOffsetX: Float = 0f
        private set

    var shakeOffsetY: Float = 0f
        private set

    private var shakeClockSec: Float = 0f

    /**
     * Memindahkan kamera seketika ke posisi target tanpa pemulusan agar tidak terjadi efek *slingshot* saat spawn/teleport.
     */
    fun snapTo(
        targetX: Float,
        targetY: Float,
        facingRight: Boolean,
        viewportWorldW: Float,
        viewportWorldH: Float,
        worldWidthPx: Float,
        worldHeightPx: Float
    ) {
        focusX = targetX
        focusY = targetY
        lookAheadX = if (facingRight) config.lookAheadDist else -config.lookAheadDist
        centerX = focusX + lookAheadX
        centerY = focusY
        updateOriginAndClamp(viewportWorldW, viewportWorldH, worldWidthPx, worldHeightPx)
    }

    /**
     * Menambahkan nilai trauma `[0..1]` untuk efek guncangan kamera aditif (dinonaktifkan jika [reduceCameraShake] aktif).
     */
    fun addTrauma(amount: Float, reduceCameraShake: Boolean) {
        if (reduceCameraShake) {
            trauma = 0f
            shakeOffsetX = 0f
            shakeOffsetY = 0f
            return
        }
        if (amount > 0f) {
            trauma = (trauma + amount).coerceIn(0f, 1f)
        }
    }

    /**
     * Memperbarui fokus kamera, *look-ahead*, pemulusan independen frame rate, clamping batas dunia,
     * *pixel snapping*, serta peluruhan trauma pada satu frame render.
     */
    fun update(
        targetX: Float,
        targetY: Float,
        facingRight: Boolean,
        dtSec: Float,
        viewportWorldW: Float,
        viewportWorldH: Float,
        worldWidthPx: Float,
        worldHeightPx: Float,
        reduceCameraShake: Boolean
    ) {
        val clampedDt = dtSec.coerceIn(0f, 0.1f)
        if (clampedDt > 0f) {
            // 1. Evaluasi deadzone terhadap pusat fokus.
            val dx = targetX - focusX
            if (abs(dx) > config.deadzoneHalfW) {
                focusX += (abs(dx) - config.deadzoneHalfW) * sign(dx)
            }
            val dy = targetY - focusY
            if (abs(dy) > config.deadzoneHalfH) {
                focusY += (abs(dy) - config.deadzoneHalfH) * sign(dy)
            }

            // 2. Haluskan offset look-ahead agar pembalikan arah hadap tidak menyentak viewport.
            val goalLookAhead = if (facingRight) config.lookAheadDist else -config.lookAheadDist
            val lookAlpha = 1f - exp(-config.lookAheadRate * clampedDt)
            lookAheadX += (goalLookAhead - lookAheadX) * lookAlpha

            // 3. Pemulusan eksponensial independen frame rate (1 - exp(-rate * dt)).
            val desiredX = focusX + lookAheadX
            val desiredY = focusY
            val followAlphaX = 1f - exp(-config.followRateX * clampedDt)
            val followAlphaY = 1f - exp(-config.followRateY * clampedDt)
            centerX += (desiredX - centerX) * followAlphaX
            centerY += (desiredY - centerY) * followAlphaY
        }

        // 4. Clamp viewport (bukan hanya center) agar kamera tidak pernah mengintip ke luar peta + snap piksel bulat.
        updateOriginAndClamp(viewportWorldW, viewportWorldH, worldWidthPx, worldHeightPx)

        // 5. Guncangan trauma aditif di atas hasil pemulusan kamera.
        if (reduceCameraShake || trauma <= 0f) {
            trauma = 0f
            shakeOffsetX = 0f
            shakeOffsetY = 0f
        } else {
            if (clampedDt > 0f) {
                trauma = (trauma - config.traumaDecayRate * clampedDt).coerceAtLeast(0f)
                shakeClockSec += clampedDt
            }
            val shake = trauma * trauma * config.maxShakeOffsetPx
            shakeOffsetX = (sin(shakeClockSec * 37.0) + 0.6 * sin(shakeClockSec * 53.0)).toFloat() * shake
            shakeOffsetY = (sin(shakeClockSec * 43.0) + 0.6 * sin(shakeClockSec * 61.0)).toFloat() * shake
        }
    }

    private fun updateOriginAndClamp(
        viewportWorldW: Float,
        viewportWorldH: Float,
        worldWidthPx: Float,
        worldHeightPx: Float
    ) {
        val rawOriginX = centerX - viewportWorldW * 0.5f
        val rawOriginY = centerY - viewportWorldH * 0.5f

        val clampedX = if (viewportWorldW >= worldWidthPx) {
            (worldWidthPx - viewportWorldW) * 0.5f
        } else {
            val maxX = worldWidthPx - viewportWorldW
            rawOriginX.coerceIn(0f, maxX).roundToInt().toFloat().coerceIn(0f, maxX)
        }

        val clampedY = if (viewportWorldH >= worldHeightPx) {
            (worldHeightPx - viewportWorldH) * 0.5f
        } else {
            val maxY = worldHeightPx - viewportWorldH
            rawOriginY.coerceIn(0f, maxY).roundToInt().toFloat().coerceIn(0f, maxY)
        }

        originX = clampedX
        originY = clampedY
    }
}
