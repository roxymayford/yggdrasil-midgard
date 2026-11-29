package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.ui.world.camera.CameraConfig
import com.roxymayford.roxterm.ui.world.camera.CameraController
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit test JUnit 5 untuk pengendali kamera [CameraController]:
 * pemulusan eksponensial independen frame rate, deadzone, eased look-ahead,
 * pembatasan viewport pada batas peta, pixel snapping, dan trauma shake.
 */
class CameraControllerTest {

    @Test
    fun `camera ignores small motion inside deadzone and shifts only by overflow outside`() {
        val cam = CameraController(
            config = CameraConfig(deadzoneHalfW = 36f, deadzoneHalfH = 24f, lookAheadDist = 0f),
            initialTargetX = 500f,
            initialTargetY = 400f
        )

        // Bergerak di dalam kotak deadzone tidak mengubah focusX/focusY.
        cam.update(
            targetX = 525f,
            targetY = 415f,
            facingRight = true,
            dtSec = 1f / 60f,
            viewportWorldW = 360f,
            viewportWorldH = 320f,
            worldWidthPx = 1920f,
            worldHeightPx = 768f,
            reduceCameraShake = false
        )
        assertEquals(500f, cam.focusX, 0.001f)
        assertEquals(400f, cam.focusY, 0.001f)

        // Bergerak 56 px ke kanan (overflow = 56 - 36 = 20 px) menggeser focusX tepat 20 px.
        cam.update(
            targetX = 556f,
            targetY = 434f,
            facingRight = true,
            dtSec = 1f / 60f,
            viewportWorldW = 360f,
            viewportWorldH = 320f,
            worldWidthPx = 1920f,
            worldHeightPx = 768f,
            reduceCameraShake = false
        )
        assertEquals(520f, cam.focusX, 0.001f)
        assertEquals(410f, cam.focusY, 0.001f)
    }

    @Test
    fun `exponential smoothing converges consistently across 30 fps and 144 fps`() {
        val cam30 = CameraController(
            config = CameraConfig(deadzoneHalfW = 0f, deadzoneHalfH = 0f, lookAheadDist = 0f, followRateX = 8f),
            initialTargetX = 300f,
            initialTargetY = 300f
        )
        val cam144 = CameraController(
            config = CameraConfig(deadzoneHalfW = 0f, deadzoneHalfH = 0f, lookAheadDist = 0f, followRateX = 8f),
            initialTargetX = 300f,
            initialTargetY = 300f
        )

        var targetX = 300f
        val steps30 = 60 // 2 detik @ 30 Hz
        for (i in 0 until steps30) {
            val dt = 1f / 30f
            targetX += 300f * dt
            cam30.update(targetX, 300f, true, dt, 360f, 320f, 1920f, 768f, false)
        }
        val lag30 = targetX - cam30.centerX

        targetX = 300f
        val steps144 = 288 // 2 detik @ 144 Hz
        for (i in 0 until steps144) {
            val dt = 1f / 144f
            targetX += 300f * dt
            cam144.update(targetX, 300f, true, dt, 360f, 320f, 1920f, 768f, false)
        }
        val lag144 = targetX - cam144.centerX

        // Kedua frame rate mengejar dengan jarak ketinggalan yang sebanding (~33..38 px pada rate 8).
        assertTrue(abs(lag30 - lag144) < 6f, "Selisih lag 30Hz ($lag30) vs 144Hz ($lag144) terlalu besar")
    }

    @Test
    fun `viewport clamps strictly inside world bounds and snaps to integer pixels`() {
        val cam = CameraController(initialTargetX = 10f, initialTargetY = 10f)
        cam.snapTo(
            targetX = 0f,
            targetY = 0f,
            facingRight = false,
            viewportWorldW = 360f,
            viewportWorldH = 320f,
            worldWidthPx = 1920f,
            worldHeightPx = 768f
        )
        assertEquals(0f, cam.originX)
        assertEquals(0f, cam.originY)

        cam.snapTo(
            targetX = 1920f,
            targetY = 768f,
            facingRight = true,
            viewportWorldW = 360f,
            viewportWorldH = 320f,
            worldWidthPx = 1920f,
            worldHeightPx = 768f
        )
        assertEquals(1920f - 360f, cam.originX)
        assertEquals(768f - 320f, cam.originY)

        // Pastikan output originX dan originY selalu berupa piksel integer.
        cam.update(950.4f, 412.7f, true, 1f / 60f, 360f, 320f, 1920f, 768f, false)
        assertEquals(cam.originX.roundToInt().toFloat(), cam.originX)
        assertEquals(cam.originY.roundToInt().toFloat(), cam.originY)
    }

    @Test
    fun `look-ahead eases smoothly on direction flip and trauma respects reduceCameraShake`() {
        val cam = CameraController(
            config = CameraConfig(lookAheadDist = 28f, lookAheadRate = 6f, traumaDecayRate = 1.4f),
            initialTargetX = 500f,
            initialTargetY = 400f
        )
        assertEquals(28f, cam.lookAheadX, 0.01f)

        // Membalik arah ke kiri harus menghaluskan lookAheadX secara bertahap (tidak langsung -28).
        cam.update(500f, 400f, false, 1f / 60f, 360f, 320f, 1920f, 768f, false)
        assertTrue(cam.lookAheadX < 28f && cam.lookAheadX > 0f)

        repeat(60) {
            cam.update(500f, 400f, false, 1f / 60f, 360f, 320f, 1920f, 768f, false)
        }
        assertTrue(cam.lookAheadX < -27f)

        // Trauma bertambah lalu meluruh ke 0; reduceCameraShake memadamkannya seketika.
        cam.addTrauma(0.6f, reduceCameraShake = false)
        assertEquals(0.6f, cam.trauma, 0.001f)
        repeat(60) {
            cam.update(500f, 400f, false, 1f / 60f, 360f, 320f, 1920f, 768f, false)
        }
        assertEquals(0f, cam.trauma, 0.001f)
        assertEquals(0f, cam.shakeOffsetX, 0.001f)

        cam.addTrauma(0.9f, reduceCameraShake = true)
        assertEquals(0f, cam.trauma, 0.001f)
        assertEquals(0f, cam.shakeOffsetY, 0.001f)
    }
}
