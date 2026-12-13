package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit untuk fungsi matematika murni dan kontrak shader AGSL:
 * 1. Refleksi permukaan & kaustik dasar Danau Bumi ([LakeWaterRenderer]).
 * 2. Kabut volumetrik berlapis parallax ([VolumetricFogMath]).
 */
class LakeReflectionAndVolumetricFogTest {

    @Test
    fun `lake reflection math handles position, jump fade, freeze, submersion, and quality tiers`() {
        val left = 640f
        val right = 928f
        val surfaceY = 640f

        assertEquals(0.5f, LakeWaterRenderer.playerReflectionNormX(784f, left, right), 0.001f)
        assertEquals(0f, LakeWaterRenderer.playerReflectionNormX(left, left, right), 0.001f)
        assertEquals(1f, LakeWaterRenderer.playerReflectionNormX(right, left, right), 0.001f)

        // Di permukaan dan tepi danau pada mode ULTRA -> pantulan penuh.
        val shoreStrength = LakeWaterRenderer.playerReflectionStrength(
            playerWorldX = 784f,
            playerWorldY = surfaceY,
            lakeLeftWorldX = left,
            lakeRightWorldX = right,
            lakeSurfaceWorldY = surfaceY,
            isFrozen = false,
            playerInWater = false,
            quality = 2f
        )
        assertEquals(1f, shoreStrength, 0.001f)

        // Melompat di atas danau -> pantulan melemah proporsional, lalu 0 di ketinggian >= 88px.
        val midJumpStrength = LakeWaterRenderer.playerReflectionStrength(
            playerWorldX = 784f,
            playerWorldY = surfaceY - 44f,
            lakeLeftWorldX = left,
            lakeRightWorldX = right,
            lakeSurfaceWorldY = surfaceY,
            isFrozen = false,
            playerInWater = false,
            quality = 2f
        )
        assertEquals(0.5f, midJumpStrength, 0.001f)
        assertEquals(
            0f,
            LakeWaterRenderer.playerReflectionStrength(
                playerWorldX = 784f,
                playerWorldY = surfaceY - 96f,
                lakeLeftWorldX = left,
                lakeRightWorldX = right,
                lakeSurfaceWorldY = surfaceY,
                isFrozen = false,
                playerInWater = false,
                quality = 4f
            ),
            0.001f
        )

        // Beku salju, sedang terendam air, atau level OFF/BALANCED -> pantulan 0.
        assertEquals(
            0f,
            LakeWaterRenderer.playerReflectionStrength(784f, surfaceY, left, right, surfaceY, true, false, 4f),
            0.001f
        )
        assertEquals(
            0f,
            LakeWaterRenderer.playerReflectionStrength(784f, surfaceY, left, right, surfaceY, false, true, 4f),
            0.001f
        )
        assertEquals(
            0f,
            LakeWaterRenderer.playerReflectionStrength(784f, surfaceY, left, right, surfaceY, false, false, 1f),
            0.001f
        )
    }

    @Test
    fun `lake strip reflections and floor caustics scale monotonically and respect reduceFlashing`() {
        val stripCounts = HdShaderLevel.entries.map { LakeWaterRenderer.reflectionStripCountFor(it) }
        assertEquals(listOf(0, 0, 4, 5, 6), stripCounts)

        assertEquals(
            0f,
            LakeWaterRenderer.reflectionStripHorizontalShiftPx(2, 5.4f, 2f, allowPulsing = false),
            0.0001f
        )

        val dayBalanced = LakeWaterRenderer.floorCausticIntensity(0f, 0f, 0f, quality = 1f)
        val dayUltra = LakeWaterRenderer.floorCausticIntensity(0f, 0f, 0f, quality = 2f)
        val dayExtreme = LakeWaterRenderer.floorCausticIntensity(0f, 0f, 0f, quality = 3f)
        val dayMax = LakeWaterRenderer.floorCausticIntensity(0f, 0f, 0f, quality = 4f)
        val nightMax = LakeWaterRenderer.floorCausticIntensity(1f, 0f, 0f, quality = 4f)

        assertEquals(0f, LakeWaterRenderer.floorCausticIntensity(0f, 0f, 0f, quality = 0f), 0.0001f)
        assertTrue(dayBalanced > 0f)
        assertTrue(dayUltra > dayBalanced)
        assertTrue(dayExtreme > dayUltra)
        assertTrue(dayMax > dayExtreme)
        assertTrue(nightMax < dayMax)
    }

    @Test
    fun `volumetric fog parallax math wraps cleanly, scales densities, and blends zones smoothly`() {
        assertTrue(VolumetricFogMath.layerParallaxFactor(0) < VolumetricFogMath.layerParallaxFactor(1))
        assertTrue(VolumetricFogMath.layerParallaxFactor(1) < VolumetricFogMath.layerParallaxFactor(2))
        assertTrue(VolumetricFogMath.layerParallaxFactor(2) < VolumetricFogMath.layerParallaxFactor(3))

        // Offset positif terbungkus bahkan saat kamera negatif atau waktu berjalan jauh.
        val wrapped = VolumetricFogMath.computeParallaxOffsetWorld(
            cameraOriginX = -150f,
            parallaxFactor = VolumetricFogMath.PARALLAX_MID,
            timeSec = 25f,
            driftSpeedWorldPerSec = -6.4f,
            allowPulsing = true,
            tileWidthWorld = 240f
        )
        assertTrue(wrapped in 0f..<240f)

        // Saat allowPulsing = false, waktu tidak menggeser offset.
        val frozenA = VolumetricFogMath.computeParallaxOffsetWorld(120f, 0.42f, 10f, 10f, false, 240f)
        val frozenB = VolumetricFogMath.computeParallaxOffsetWorld(120f, 0.42f, 99f, 10f, false, 240f)
        assertEquals(frozenA, frozenB, 0.0001f)

        val clearDay = VolumetricFogMath.computeEarthFogDensity(0f, 0f, 0f, 0f, 0f, isExtremeOrMax = false)
        val rainyDawnExtreme = VolumetricFogMath.computeEarthFogDensity(0.8f, 0f, 0f, 0.9f, 0.85f, isExtremeOrMax = true)
        assertTrue(rainyDawnExtreme > clearDay)
        assertTrue(rainyDawnExtreme <= 0.34f)
        assertTrue(
            VolumetricFogMath.computeForegroundMistDensity(WorldZone.HELL, 0f, 0f, 0f, 0f) in 0.04f..0.22f
        )

        // Blend antar zona selalu berjumlah 1.0f dan mulus di garis perbatasan.
        val weights = FloatArray(3)
        VolumetricFogMath.computeZoneBlendWeights(screenX = 300f, hellSeamX = 300f, heavenSeamX = 900f, outWeights = weights)
        assertEquals(1.0f, weights[0] + weights[1] + weights[2], 0.0001f)
        assertEquals(0.5f, weights[0], 0.02f)
        assertEquals(0.5f, weights[1], 0.02f)

        VolumetricFogMath.computeZoneBlendWeights(screenX = 600f, hellSeamX = 300f, heavenSeamX = 900f, outWeights = weights)
        assertEquals(1.0f, weights[0] + weights[1] + weights[2], 0.0001f)
        assertTrue(weights[1] > 0.98f)
    }

    @Test
    fun `AGSL shader sources expose all uniforms required by lake and volumetric fog backends`() {
        val requiredLakeUniforms = listOf(
            "uniform float4 iRect;",
            "uniform float iTime;",
            "uniform float iPulseScale;",
            "uniform float iDawnFactor;",
            "uniform float iSunsetFactor;",
            "uniform float iNightFactor;",
            "uniform float iRippleNormX;",
            "uniform float iRippleAge;",
            "uniform float iPixelSize;",
            "uniform float iQuality;",
            "uniform float iPlayerNormX;",
            "uniform float iPlayerHeightNorm;",
            "uniform float iPlayerReflStrength;"
        )
        requiredLakeUniforms.forEach { uniformDecl ->
            assertTrue(
                HdShaderSources.LAKE_WATER_AGSL.contains(uniformDecl),
                "LAKE_WATER_AGSL wajib mendeklarasikan $uniformDecl"
            )
        }

        val requiredFogUniforms = listOf(
            "uniform float2 iResolution;",
            "uniform float2 iCameraWorld;",
            "uniform float iWorldScale;",
            "uniform float iTime;",
            "uniform float iPulseScale;",
            "uniform float iHellSeamX;",
            "uniform float iHeavenSeamX;",
            "uniform float iGroundScreenY;",
            "uniform float iLavaCenterX;",
            "uniform float3 iEarthColor;",
            "uniform float3 iEarthRimColor;",
            "uniform float iEarthDensity;",
            "uniform float iLayerCount;",
            "uniform float iPassMode;"
        )
        requiredFogUniforms.forEach { uniformDecl ->
            assertTrue(
                HdShaderSources.ATMOSPHERIC_HAZE_AGSL.contains(uniformDecl),
                "ATMOSPHERIC_HAZE_AGSL wajib mendeklarasikan $uniformDecl"
            )
        }
    }
}
