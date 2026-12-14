package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.ui.world.render.CelestialOrbitMath
import com.roxymayford.roxterm.ui.world.tile.TorchAnchor
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.abs
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit fisika optik [DirectionalShadowMath]: memverifikasi bahwa bayangan selalu
 * memanjang berlawanan terhadap arah sumber cahaya (Matahari, Bulan, Obor, & Hearth Bot),
 * mendukung dual-light di EXTREME/MAX, dan memudar/bergeser halus saat melompat.
 */
class DirectionalShadowMathTest {

    @Test
    fun `sun on left at sunrise casts shadow strictly to right and sun on right at sunset casts to left`() {
        val out = CastShadowProjection()

        // 07:00 pagi -> Matahari di sebelah kiri (cos < 0) -> bayangan wajib mengarah ke KANAN (+X).
        val morningAngle = CelestialOrbitMath.sunAngleRad(7f * 3_600f)
        val morningElev = sin(morningAngle.toDouble()).toFloat()
        DirectionalShadowMath.solveProjection(
            casterX = 1_200f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = morningAngle,
            sunElev = morningElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = emptyList(),
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = out
        )
        assertTrue(out.primaryActive)
        assertTrue(out.primaryCastOffsetX > 18f, "Morning sun on left must cast shadow right, got ${out.primaryCastOffsetX}")
        assertTrue(out.primarySkewX > 0.1f)

        // 12:00 siang -> Matahari di zenit -> bayangan pendek tepat di bawah kaki.
        val noonAngle = CelestialOrbitMath.sunAngleRad(12f * 3_600f)
        val noonElev = sin(noonAngle.toDouble()).toFloat()
        DirectionalShadowMath.solveProjection(
            casterX = 1_200f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = noonAngle,
            sunElev = noonElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = emptyList(),
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = out
        )
        assertTrue(out.primaryActive)
        assertTrue(abs(out.primaryCastOffsetX) < 4f, "Noon zenith sun should keep shadow centered, got ${out.primaryCastOffsetX}")

        // 17:00 sore -> Matahari di sebelah kanan (cos > 0) -> bayangan wajib mengarah ke KIRI (-X).
        val sunsetAngle = CelestialOrbitMath.sunAngleRad(17f * 3_600f)
        val sunsetElev = sin(sunsetAngle.toDouble()).toFloat()
        DirectionalShadowMath.solveProjection(
            casterX = 1_200f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = sunsetAngle,
            sunElev = sunsetElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = emptyList(),
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = out
        )
        assertTrue(out.primaryActive)
        assertTrue(out.primaryCastOffsetX < -18f, "Sunset sun on right must cast shadow left, got ${out.primaryCastOffsetX}")
        assertTrue(out.primarySkewX < -0.1f)
    }

    @Test
    fun `local torch on left casts shadow right and torch on right casts shadow left`() {
        val out = CastShadowProjection()
        val nightAngle = CelestialOrbitMath.sunAngleRad(23f * 3_600f)
        val nightElev = sin(nightAngle.toDouble()).toFloat()

        // Obor di sebelah KIRI karakter (x = 950 vs caster 1000) -> bayangan wajib ke KANAN (+).
        val leftTorch = listOf(TorchAnchor(x = 950f, y = 620f, isBrazier = true, zone = WorldZone.EARTH))
        DirectionalShadowMath.solveProjection(
            casterX = 1_000f,
            casterGroundY = 640f,
            casterHeightWorld = 52f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = nightAngle,
            sunElev = nightElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = leftTorch,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = out
        )
        assertTrue(out.primaryCastOffsetX > 15f, "Torch on left must cast shadow right, got ${out.primaryCastOffsetX}")

        // Obor di sebelah KANAN karakter (x = 1050 vs caster 1000) -> bayangan wajib ke KIRI (-).
        val rightTorch = listOf(TorchAnchor(x = 1_050f, y = 620f, isBrazier = true, zone = WorldZone.EARTH))
        DirectionalShadowMath.solveProjection(
            casterX = 1_000f,
            casterGroundY = 640f,
            casterHeightWorld = 52f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = nightAngle,
            sunElev = nightElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = rightTorch,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = out
        )
        assertTrue(out.primaryCastOffsetX < -15f, "Torch on right must cast shadow left, got ${out.primaryCastOffsetX}")
    }

    @Test
    fun `dual shadow activates on EXTREME and MAX with opposing lights and jump height softens alpha`() {
        val groundOut = CastShadowProjection()
        val airOut = CastShadowProjection()
        val nightAngle = CelestialOrbitMath.sunAngleRad(21f * 3_600f)
        val nightElev = sin(nightAngle.toDouble()).toFloat()
        val opposingTorches = listOf(
            TorchAnchor(x = 945f, y = 620f, isBrazier = true, zone = WorldZone.HELL),
            TorchAnchor(x = 1_075f, y = 620f, isBrazier = false, zone = WorldZone.HELL)
        )

        DirectionalShadowMath.solveProjection(
            casterX = 1_000f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 0f,
            zone = WorldZone.HELL,
            sunAngleRad = nightAngle,
            sunElev = nightElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = opposingTorches,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = true,
            out = groundOut
        )
        assertTrue(groundOut.primaryActive)
        assertTrue(groundOut.secondaryActive, "Opposing torches in EXTREME/MAX should cast a secondary shadow")
        assertTrue(groundOut.primaryCastOffsetX > 0f && groundOut.secondaryCastOffsetX < 0f)

        // Saat melompat 64 px di atas lantai, bayangan bergeser sepanjang sinar, lebih lembut, dan memudar.
        DirectionalShadowMath.solveProjection(
            casterX = 1_000f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 64f,
            zone = WorldZone.HELL,
            sunAngleRad = nightAngle,
            sunElev = nightElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = opposingTorches,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = airOut
        )
        assertFalse(airOut.secondaryActive)
        assertTrue(airOut.primaryAlpha < groundOut.primaryAlpha)
        assertTrue(airOut.primarySoftness > groundOut.primarySoftness)
        assertTrue(airOut.primaryOriginShiftX > 0f)
    }
}
