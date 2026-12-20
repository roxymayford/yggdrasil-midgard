package com.roxymayford.roxterm.ui.world.camera

import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/**
 * Fungsi matematika murni (zero Android dependencies) untuk perhitungan batas & skala zoom kamera
 * di dunia *Seven Sins Realm*:
 * - Default zoom = `1.0f` (skala integer bawaan).
 * - Batas zoom-out maksimal = `1/3` dari skala default (`3×` lebih luas daripada tampilan default).
 * - Batas zoom-in maksimal = skala yang membuat karakter pemain (Devil, siluet `~104 × 114 px` dunia)
 *   mengisi penuh layar perangkat tanpa terpotong di Portrait maupun Landscape.
 */
object WorldZoomMath {

    const val DEFAULT_ZOOM_FACTOR: Float = 1.0f
    const val MIN_ZOOM_FACTOR: Float = 1f / 3f
    const val MIN_SAFE_WORLD_SCALE: Float = 0.3f

    /** Dimensi jendela dunia yang pas diisi penuh oleh karakter Devil (badan + sayap + pedang). */
    const val CHAR_FILL_WORLD_WIDTH: Float = 104f
    const val CHAR_FILL_WORLD_HEIGHT: Float = 114f

    /** Offset vertikal target kamera: default platformer (`26 px`) -> pusat tubuh Devil saat zoom-in (`50 px`). */
    const val DEFAULT_CAMERA_TARGET_OFFSET_Y: Float = 26f
    const val CHAR_CENTER_TARGET_OFFSET_Y: Float = 50f

    private const val MIN_MAX_ZOOM_FACTOR: Float = 2.0f
    private const val ABS_MAX_ZOOM_FACTOR: Float = 6.0f

    /** Menghitung skala integer bawaan dunia agar tinggi peta tercakup tanpa celah pada zoom `1.0×`. */
    fun computeBaseIntegerWorldScale(
        viewportW: Float,
        viewportH: Float,
        worldHeightPx: Float,
        isLandscape: Boolean
    ): Float {
        if (viewportW <= 1f || viewportH <= 1f || worldHeightPx <= 1f) return 1f
        val targetVisibleW = if (isLandscape) 640f else 360f
        val scaleByWidth = floor((viewportW / targetVisibleW).toDouble()).toInt().coerceAtLeast(1)
        val minScaleForHeight = ceil((viewportH / worldHeightPx).toDouble()).toInt().coerceAtLeast(1)
        return maxOf(scaleByWidth, minScaleForHeight).toFloat()
    }

    /**
     * Menghitung batas faktor zoom-in maksimal agar karakter Devil memenuhi layar HP secara utuh
     * (Portrait dibatasi lebar sayap/pedang `104 px`; Landscape dibatasi tinggi tubuh `114 px`).
     */
    fun computeMaxZoomFactor(
        viewportW: Float,
        viewportH: Float,
        baseScale: Float
    ): Float {
        if (viewportW <= 1f || viewportH <= 1f) return MIN_MAX_ZOOM_FACTOR
        val safeBase = baseScale.coerceAtLeast(1f)
        val fitCharScale = minOf(viewportW / CHAR_FILL_WORLD_WIDTH, viewportH / CHAR_FILL_WORLD_HEIGHT)
        return (fitCharScale / safeBase).coerceIn(MIN_MAX_ZOOM_FACTOR, ABS_MAX_ZOOM_FACTOR)
    }

    /** Meng-clamp faktor zoom mentah ke rentang aman `[MIN_ZOOM_FACTOR, maxZoomFactor]`. */
    fun clampZoomFactor(
        rawZoom: Float,
        viewportW: Float,
        viewportH: Float,
        baseScale: Float
    ): Float {
        if (!rawZoom.isFinite() || rawZoom <= 0f) return DEFAULT_ZOOM_FACTOR
        val maxZ = computeMaxZoomFactor(viewportW, viewportH, baseScale)
        return rawZoom.coerceIn(MIN_ZOOM_FACTOR, maxZ)
    }

    /**
     * Sumber kebenaran tunggal (*single source of truth*) skala render dunia efektif yang dipakai
     * serentak oleh seluruh lapisan Canvas, RenderEffect, kamera, input tap, dan speech bubble.
     */
    fun computeEffectiveWorldScale(
        viewportW: Float,
        viewportH: Float,
        worldHeightPx: Float,
        isLandscape: Boolean,
        zoomFactor: Float
    ): Float {
        val base = computeBaseIntegerWorldScale(viewportW, viewportH, worldHeightPx, isLandscape)
        val clamped = clampZoomFactor(zoomFactor, viewportW, viewportH, base)
        return (base * clamped).coerceAtLeast(MIN_SAFE_WORLD_SCALE)
    }

    /**
     * Progres keketatan kamera ke karakter (`0f` pada zoom `<= 1.0×`, `1f` pada zoom-in maksimal)
     * untuk mengecilkan deadzone & look-ahead sehingga karakter selalu terkunci tepat di tengah layar.
     */
    fun computeZoomInTightness(zoomFactor: Float, maxZoomFactor: Float): Float {
        if (zoomFactor <= DEFAULT_ZOOM_FACTOR) return 0f
        val span = (maxZoomFactor - DEFAULT_ZOOM_FACTOR).coerceAtLeast(0.01f)
        return ((zoomFactor - DEFAULT_ZOOM_FACTOR) / span).coerceIn(0f, 1f)
    }

    /** Offset Y target kamera di atas kaki Devil sesuai keketatan zoom-in. */
    fun computeCharacterFocusOffsetY(zoomInTightness: Float): Float {
        val t = zoomInTightness.coerceIn(0f, 1f)
        return DEFAULT_CAMERA_TARGET_OFFSET_Y +
            (CHAR_CENTER_TARGET_OFFSET_Y - DEFAULT_CAMERA_TARGET_OFFSET_Y) * t
    }
}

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
     * Memusatkan kamera secara instan ke karakter saat jari mencubit zoom-in/zoom-out agar
     * karakter tetap terkunci di pusat zoom tanpa bergoyang atau ketinggalan viewport.
     */
    fun recenterOnTargetForZoom(
        targetX: Float,
        targetY: Float,
        facingRight: Boolean,
        zoomInTightness: Float,
        viewportWorldW: Float,
        viewportWorldH: Float,
        worldWidthPx: Float,
        worldHeightPx: Float
    ) {
        val followFactor = (1f - zoomInTightness.coerceIn(0f, 1f))
        focusX = targetX
        focusY = targetY
        lookAheadX = (if (facingRight) config.lookAheadDist else -config.lookAheadDist) * followFactor
        centerX = focusX + lookAheadX
        centerY = focusY
        updateOriginAndClamp(viewportWorldW, viewportWorldH, worldWidthPx, worldHeightPx)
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
        reduceCameraShake: Boolean,
        zoomInTightness: Float = 0f
    ) {
        val clampedDt = dtSec.coerceIn(0f, 0.1f)
        val tightness = zoomInTightness.coerceIn(0f, 1f)
        val followFactor = 1f - tightness
        val effDeadzoneW = config.deadzoneHalfW * followFactor
        val effDeadzoneH = config.deadzoneHalfH * followFactor
        val effLookAheadDist = config.lookAheadDist * followFactor

        if (clampedDt > 0f) {
            // 1. Evaluasi deadzone terhadap pusat fokus (mengecil ke 0 saat zoom-in penuh ke karakter).
            val dx = targetX - focusX
            if (abs(dx) > effDeadzoneW) {
                focusX += (abs(dx) - effDeadzoneW) * sign(dx)
            }
            val dy = targetY - focusY
            if (abs(dy) > effDeadzoneH) {
                focusY += (abs(dy) - effDeadzoneH) * sign(dy)
            }

            // 2. Haluskan offset look-ahead agar pembalikan arah hadap tidak menyentak viewport.
            val goalLookAhead = if (facingRight) effLookAheadDist else -effLookAheadDist
            val lookAlpha = 1f - exp(-config.lookAheadRate * clampedDt)
            lookAheadX += (goalLookAhead - lookAheadX) * lookAlpha

            // 3. Pemulusan eksponensial independen frame rate (1 - exp(-rate * dt)).
            val desiredX = focusX + lookAheadX
            val desiredY = focusY
            val rateBoost = 1f + tightness * 0.85f
            val followAlphaX = 1f - exp(-config.followRateX * rateBoost * clampedDt)
            val followAlphaY = 1f - exp(-config.followRateY * rateBoost * clampedDt)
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
            // Saat zoom-out melampaui tinggi peta, jangkarkan dasar bedrock di tepi bawah layar
            // agar tidak muncul ruang gelap kosong di bawah tanah dan ruang ekstra terisi langit atas.
            (worldHeightPx - viewportWorldH).roundToInt().toFloat()
        } else {
            val maxY = worldHeightPx - viewportWorldH
            rawOriginY.coerceIn(0f, maxY).roundToInt().toFloat().coerceIn(0f, maxY)
        }

        originX = clampedX
        originY = clampedY
    }
}
