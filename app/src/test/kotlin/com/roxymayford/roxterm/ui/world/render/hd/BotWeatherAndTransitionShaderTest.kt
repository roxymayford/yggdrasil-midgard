package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.ui.navigation.RoxRoutes
import com.roxymayford.roxterm.ui.world.render.TileMapRenderer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit untuk kontrak matematika & uniform AGSL pada pengembangan shader #5, #6, dan #7:
 * - #5 Efek Status Bot ([BotStatusFxMath], `BOT_STATUS_FX_AGSL`)
 * - #6 Cuaca Kaya ([TileMapRenderer.computeWindSwayPx], `LENS_RAINDROPS_AGSL`, `WIND_SWAY_AGSL`)
 * - #7 Transisi Layar Dunia <-> Terminal ([ScreenTransitionMath], `SCREEN_TRANSITION_PIXELATE_AGSL`)
 */
class BotWeatherAndTransitionShaderTest {

    @Test
    fun `bot status fx math detects CRT skins, eases spawn dissolve, pulses highlight, and maps status colors`() {
        assertTrue(BotStatusFxMath.isCrtBotSkin(CharacterSkin.ENGINEER))
        assertTrue(BotStatusFxMath.isCrtBotSkin(CharacterSkin.CYBORG))
        assertTrue(BotStatusFxMath.isCrtBotSkin(CharacterSkin.COMMANDER))
        assertFalse(BotStatusFxMath.isCrtBotSkin(CharacterSkin.WRATH))
        assertEquals(1.0f, BotStatusFxMath.crtIntensityFor(CharacterSkin.ENGINEER), 0.0001f)
        assertEquals(0.55f, BotStatusFxMath.crtIntensityFor(CharacterSkin.GLUTTONY), 0.0001f)

        assertEquals(0f, BotStatusFxMath.computeSpawnDissolveProgress(1_000L, 1_000L), 0.0001f)
        val mid = BotStatusFxMath.computeSpawnDissolveProgress(1_325L, 1_000L)
        assertTrue(mid > 0.5f && mid < 1f)
        assertEquals(1f, BotStatusFxMath.computeSpawnDissolveProgress(1_650L, 1_000L), 0.0001f)
        assertEquals(1f, BotStatusFxMath.computeSpawnDissolveProgress(500L, -1L), 0.0001f)

        assertEquals(0f, BotStatusFxMath.computeHighlightPulse(400L, isHighlighted = false, allowPulsing = true), 0.0001f)
        assertEquals(0.72f, BotStatusFxMath.computeHighlightPulse(400L, isHighlighted = true, allowPulsing = false), 0.0001f)
        val activePulse = BotStatusFxMath.computeHighlightPulse(400L, isHighlighted = true, allowPulsing = true)
        assertTrue(activePulse in 0.35f..1f)

        val rgb = FloatArray(3)
        BotStatusFxMath.outlineColorRgb(AgentStatus.ERROR, rgb)
        assertTrue(rgb[0] > 0.9f && rgb[1] < 0.35f)
        BotStatusFxMath.outlineColorRgb(AgentStatus.WORKING, rgb)
        assertTrue(rgb[2] > 0.9f)
        BotStatusFxMath.outlineColorRgb(AgentStatus.WAITING_APPROVAL, rgb)
        assertTrue(rgb[0] > 0.9f && rgb[1] > 0.7f)
    }

    @Test
    fun `screen transition math handles world-terminal transitions, bell curve pixelation, and reducedMotion`() {
        assertTrue(ScreenTransitionMath.isWorldTerminalTransition(RoxRoutes.WORLD, RoxRoutes.TERMINAL_PATTERN))
        assertTrue(ScreenTransitionMath.isWorldTerminalTransition(RoxRoutes.TERMINAL_PATTERN, RoxRoutes.WORLD))
        assertTrue(ScreenTransitionMath.isWorldTerminalTransition(RoxRoutes.WORLD, "terminal/claude-1"))
        assertFalse(ScreenTransitionMath.isWorldTerminalTransition(RoxRoutes.WORLD, RoxRoutes.SETTINGS))
        assertFalse(ScreenTransitionMath.isWorldTerminalTransition(RoxRoutes.GATE, RoxRoutes.WORLD))

        assertEquals(1f, ScreenTransitionMath.transitionDirection(RoxRoutes.WORLD, RoxRoutes.TERMINAL_PATTERN), 0.0001f)
        assertEquals(-1f, ScreenTransitionMath.transitionDirection(RoxRoutes.TERMINAL_PATTERN, RoxRoutes.WORLD), 0.0001f)

        assertEquals(0f, ScreenTransitionMath.computeTransitionIntensity(0f), 0.0001f)
        assertEquals(1f, ScreenTransitionMath.computeTransitionIntensity(0.5f), 0.001f)
        assertEquals(0f, ScreenTransitionMath.computeTransitionIntensity(1f), 0.0001f)

        assertEquals(1f, ScreenTransitionMath.computePixelBlockSizePx(0f), 0.0001f)
        assertEquals(ScreenTransitionMath.MAX_PIXEL_BLOCK_PX, ScreenTransitionMath.computePixelBlockSizePx(0.5f), 0.01f)
        assertEquals(1f, ScreenTransitionMath.computePixelBlockSizePx(1f), 0.0001f)

        assertTrue(ScreenTransitionMath.shouldSkipTransition(reducedMotion = true))
        assertFalse(ScreenTransitionMath.shouldSkipTransition(reducedMotion = false))
    }

    @Test
    fun `wind sway math scales with wind strength and disables cleanly when motion is off`() {
        assertEquals(0f, TileMapRenderer.computeWindSwayPx(10, 1.5f, 0.9f, 2f, allowMotion = false), 0.0001f)
        assertEquals(0f, TileMapRenderer.computeWindSwayPx(10, 1.5f, 0f, 2f, allowMotion = true), 0.0001f)

        val calm = kotlin.math.abs(TileMapRenderer.computeWindSwayPx(4, 0.6f, 0.25f, 2f, allowMotion = true))
        val stormy = kotlin.math.abs(TileMapRenderer.computeWindSwayPx(4, 0.6f, 1.0f, 2f, allowMotion = true))
        assertTrue(stormy > calm * 2.5f)
    }

    @Test
    fun `AGSL shader sources expose all uniforms required for bot fx, lens rain, wind sway, and transitions`() {
        listOf(
            "uniform shader iSprite;",
            "uniform float4 iDstRect;",
            "uniform float iPixelSize;",
            "uniform float iTime;",
            "uniform float iPulseScale;",
            "uniform float iErrorGlitch;",
            "uniform float iDissolveProgress;",
            "uniform float iHighlightPulse;",
            "uniform float3 iOutlineColor;",
            "uniform float iIsCrtBot;"
        ).forEach { decl ->
            assertTrue(HdShaderSources.BOT_STATUS_FX_AGSL.contains(decl), "BOT_STATUS_FX_AGSL missing $decl")
        }

        listOf(
            "uniform float2 iResolution;",
            "uniform float iTime;",
            "uniform float iPulseScale;",
            "uniform float iRainIntensity;",
            "uniform float iNightFactor;"
        ).forEach { decl ->
            assertTrue(HdShaderSources.LENS_RAINDROPS_AGSL.contains(decl), "LENS_RAINDROPS_AGSL missing $decl")
        }

        listOf(
            "uniform shader iTiles;",
            "uniform float4 iDstRect;",
            "uniform float iTime;",
            "uniform float iWindStrength;",
            "uniform float iAnchorTop;",
            "uniform float iSeed;",
            "uniform float iPixelSize;"
        ).forEach { decl ->
            assertTrue(HdShaderSources.WIND_SWAY_AGSL.contains(decl), "WIND_SWAY_AGSL missing $decl")
        }

        listOf(
            "uniform shader iContent;",
            "uniform float2 iResolution;",
            "uniform float iProgress;",
            "uniform float iDirection;",
            "uniform float iMaxBlockPx;"
        ).forEach { decl ->
            assertTrue(
                HdShaderSources.SCREEN_TRANSITION_PIXELATE_AGSL.contains(decl),
                "SCREEN_TRANSITION_PIXELATE_AGSL missing $decl"
            )
        }
    }
}
