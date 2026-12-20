package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.ui.world.camera.CameraConfig
import com.roxymayford.roxterm.ui.world.camera.CameraController
import com.roxymayford.roxterm.ui.world.camera.WorldZoomMath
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

    @Test
    fun `world zoom math enforces 3x zoom-out and character-filling max zoom-in on portrait and landscape`() {
        val worldHeight = 768f

        // Portrait 1080x1800: baseScale = 3, max zoom-in dibatasi lebar karakter Devil (104 px dunia).
        val basePortrait = WorldZoomMath.computeBaseIntegerWorldScale(1080f, 1800f, worldHeight, isLandscape = false)
        assertEquals(3f, basePortrait, 0.001f)
        val maxPortrait = WorldZoomMath.computeMaxZoomFactor(1080f, 1800f, basePortrait)
        val scalePortraitMax = WorldZoomMath.computeEffectiveWorldScale(1080f, 1800f, worldHeight, false, maxPortrait)
        val visibleWPortraitMax = 1080f / scalePortraitMax
        assertEquals(WorldZoomMath.CHAR_FILL_WORLD_WIDTH, visibleWPortraitMax, 0.2f)

        // Zoom-out maksimal 3x lebih luas dari default (skala = base / 3).
        val scalePortraitMin = WorldZoomMath.computeEffectiveWorldScale(
            viewportW = 1080f,
            viewportH = 1800f,
            worldHeightPx = worldHeight,
            isLandscape = false,
            zoomFactor = 0.05f
        )
        assertEquals(basePortrait / 3f, scalePortraitMin, 0.001f)
        assertEquals((1080f / basePortrait) * 3f, 1080f / scalePortraitMin, 0.2f)

        // Landscape 2400x1080: baseScale = 3, max zoom-in dibatasi tinggi karakter Devil (114 px dunia).
        val baseLand = WorldZoomMath.computeBaseIntegerWorldScale(2400f, 1080f, worldHeight, isLandscape = true)
        assertEquals(3f, baseLand, 0.001f)
        val maxLand = WorldZoomMath.computeMaxZoomFactor(2400f, 1080f, baseLand)
        val scaleLandMax = WorldZoomMath.computeEffectiveWorldScale(2400f, 1080f, worldHeight, true, maxLand)
        val visibleHLandMax = 1080f / scaleLandMax
        assertEquals(WorldZoomMath.CHAR_FILL_WORLD_HEIGHT, visibleHLandMax, 0.2f)

        // Nilai zoom invalid (NaN, negatif, nol) selalu aman kembali ke 1.0x.
        assertEquals(1f, WorldZoomMath.clampZoomFactor(Float.NaN, 1080f, 1800f, basePortrait), 0.001f)
        assertEquals(1f, WorldZoomMath.clampZoomFactor(-1.5f, 1080f, 1800f, basePortrait), 0.001f)
        assertEquals(1f, WorldZoomMath.clampZoomFactor(0f, 1080f, 1800f, basePortrait), 0.001f)
        assertEquals(maxPortrait, WorldZoomMath.clampZoomFactor(99f, 1080f, 1800f, basePortrait), 0.001f)
        assertEquals(
            WorldZoomMath.MIN_ZOOM_FACTOR,
            WorldZoomMath.clampZoomFactor(0.1f, 1080f, 1800f, basePortrait),
            0.001f
        )
    }

    @Test
    fun `camera anchors bedrock bottom when zoomed out past world height and centers tightly on zoom-in`() {
        val cam = CameraController(initialTargetX = 960f, initialTargetY = 500f)

        // Saat zoom-out 3x (viewportWorldH = 1200 > worldHeight = 768), dasar peta menempel tepi bawah layar.
        cam.recenterOnTargetForZoom(
            targetX = 960f,
            targetY = 500f,
            facingRight = true,
            zoomInTightness = 0f,
            viewportWorldW = 1080f,
            viewportWorldH = 1200f,
            worldWidthPx = 4800f,
            worldHeightPx = 768f
        )
        assertEquals(768f - 1200f, cam.originY, 0.01f)
        assertEquals(768f, cam.originY + 1200f, 0.01f)

        // Saat zoom-in penuh ke karakter (tightness = 1), look-ahead & deadzone menyusut ke 0 agar karakter tepat di tengah.
        val tightness = WorldZoomMath.computeZoomInTightness(3.46f, 3.46f)
        assertEquals(1f, tightness, 0.001f)
        assertEquals(
            WorldZoomMath.CHAR_CENTER_TARGET_OFFSET_Y,
            WorldZoomMath.computeCharacterFocusOffsetY(tightness),
            0.001f
        )
        cam.recenterOnTargetForZoom(
            targetX = 1200f,
            targetY = 480f,
            facingRight = true,
            zoomInTightness = tightness,
            viewportWorldW = 104f,
            viewportWorldH = 173f,
            worldWidthPx = 4800f,
            worldHeightPx = 768f
        )
        assertEquals(0f, cam.lookAheadX, 0.001f)
        assertEquals(1200f, cam.centerX, 0.001f)
        assertEquals(480f, cam.centerY, 0.001f)
        assertEquals((1200f - 52f).roundToInt().toFloat(), cam.originX, 0.01f)

        // Gerak kecil 6 px saat zoom-in penuh harus langsung diikuti tanpa tertahan deadzone.
        cam.update(
            targetX = 1206f,
            targetY = 480f,
            facingRight = false,
            dtSec = 1f / 60f,
            viewportWorldW = 104f,
            viewportWorldH = 173f,
            worldWidthPx = 4800f,
            worldHeightPx = 768f,
            reduceCameraShake = false,
            zoomInTightness = 1f
        )
        assertEquals(1206f, cam.focusX, 0.001f)
        assertEquals(0f, cam.lookAheadX, 0.001f)
    }
}
