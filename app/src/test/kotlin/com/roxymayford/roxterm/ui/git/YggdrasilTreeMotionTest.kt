package com.roxymayford.roxterm.ui.git

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian fungsi matematika animasi kanvas pohon Yggdrasil [YggdrasilTreeMotion].
 */
class YggdrasilTreeMotionTest {

    @Test
    fun `heightFractionFromRoot maps bottom root to 0, top crown to 1, and handles degenerate bounds`() {
        assertEquals(0f, YggdrasilTreeMotion.heightFractionFromRoot(y = 260f, minY = 60f, maxY = 260f), 1e-4f)
        assertEquals(1f, YggdrasilTreeMotion.heightFractionFromRoot(y = 60f, minY = 60f, maxY = 260f), 1e-4f)
        assertEquals(0.5f, YggdrasilTreeMotion.heightFractionFromRoot(y = 160f, minY = 60f, maxY = 260f), 1e-4f)
        assertEquals(1f, YggdrasilTreeMotion.heightFractionFromRoot(y = 56f, minY = 56f, maxY = 56f), 1e-4f)
    }

    @Test
    fun `segmentGrowProgress grows monotonically and reveals lower segments before upper crown`() {
        assertEquals(0f, YggdrasilTreeMotion.segmentGrowProgress(0f, 0.2f, 0.4f))
        assertEquals(1f, YggdrasilTreeMotion.segmentGrowProgress(1f, 0.2f, 0.4f))

        var prevRoot = 0f
        for (step in 0..20) {
            val g = step / 20f
            val p = YggdrasilTreeMotion.segmentGrowProgress(g, startNorm = 0f, endNorm = 0.2f)
            assertTrue(p in 0f..1f)
            assertTrue(p >= prevRoot - 1e-5f)
            prevRoot = p
        }

        val midGlobal = 0.35f
        val rootSeg = YggdrasilTreeMotion.segmentGrowProgress(midGlobal, startNorm = 0f, endNorm = 0.15f)
        val crownSeg = YggdrasilTreeMotion.segmentGrowProgress(midGlobal, startNorm = 0.8f, endNorm = 1f)
        assertTrue(rootSeg > crownSeg)
    }

    @Test
    fun `nodeRevealProgress orders reveal from root to crown across boundaries`() {
        assertEquals(0f, YggdrasilTreeMotion.nodeRevealProgress(0f, 0.5f))
        assertEquals(1f, YggdrasilTreeMotion.nodeRevealProgress(1f, 0.5f))
        val earlyRoot = YggdrasilTreeMotion.nodeRevealProgress(0.30f, nodeNorm = 0f)
        val earlyCrown = YggdrasilTreeMotion.nodeRevealProgress(0.30f, nodeNorm = 0.95f)
        assertTrue(earlyRoot > earlyCrown)
    }

    @Test
    fun `leyLinePulsePosition stays in unit half-open range and staggers seeds`() {
        for (seed in listOf(-5, 0, 1, 7, 42)) {
            for (cycle in listOf(-0.25f, 0f, 0.37f, 0.99f, 1.4f)) {
                val p = YggdrasilTreeMotion.leyLinePulsePosition(cycle, seed)
                assertTrue(p >= 0f && p < 1f, "Pulse out of [0,1): $p")
            }
        }
        val p0 = YggdrasilTreeMotion.leyLinePulsePosition(0.1f, 0)
        val p1 = YggdrasilTreeMotion.leyLinePulsePosition(0.1f, 1)
        assertTrue(p0 != p1)
    }

    @Test
    fun `starTwinkleAlpha stays strictly within soft pixel-night bounds`() {
        for (starIdx in 0 until 28) {
            for (step in 0..10) {
                val alpha = YggdrasilTreeMotion.starTwinkleAlpha(step / 10f, starIdx)
                assertTrue(alpha in 0.14f..0.48f, "Alpha out of bounds: $alpha")
            }
        }
    }

    @Test
    fun `depthFractionFromSurface maps surface to 0 and deepest root to 1`() {
        assertEquals(0f, YggdrasilTreeMotion.depthFractionFromSurface(y = 196f, surfaceY = 196f, maxY = 496f), 1e-4f)
        assertEquals(1f, YggdrasilTreeMotion.depthFractionFromSurface(y = 496f, surfaceY = 196f, maxY = 496f), 1e-4f)
        assertEquals(0.5f, YggdrasilTreeMotion.depthFractionFromSurface(y = 346f, surfaceY = 196f, maxY = 496f), 1e-4f)
        assertEquals(1f, YggdrasilTreeMotion.depthFractionFromSurface(y = 196f, surfaceY = 196f, maxY = 196f), 1e-4f)
    }

    @Test
    fun `cubicBezier hits endpoints and interpolates smoothly`() {
        assertEquals(10f, YggdrasilTreeMotion.cubicBezier(10f, 20f, 40f, 50f, 0f), 1e-4f)
        assertEquals(50f, YggdrasilTreeMotion.cubicBezier(10f, 20f, 40f, 50f, 1f), 1e-4f)
        val mid = YggdrasilTreeMotion.cubicBezier(0f, 0f, 100f, 100f, 0.5f)
        assertEquals(50f, mid, 1e-4f)
    }

    @Test
    fun `rootRadiusAtDepth tapers cleanly from collar to deep tip`() {
        assertEquals(10f, YggdrasilTreeMotion.rootRadiusAtDepth(10f, 3f, 0f), 1e-4f)
        assertEquals(3f, YggdrasilTreeMotion.rootRadiusAtDepth(10f, 3f, 1f), 1e-4f)
        assertEquals(6.5f, YggdrasilTreeMotion.rootRadiusAtDepth(10f, 3f, 0.5f), 1e-4f)
    }

    @Test
    fun `lerpFloat interpolates endpoints and clamps out-of-range fraction`() {
        assertEquals(10f, YggdrasilTreeMotion.lerpFloat(10f, 30f, 0f), 1e-4f)
        assertEquals(30f, YggdrasilTreeMotion.lerpFloat(10f, 30f, 1f), 1e-4f)
        assertEquals(20f, YggdrasilTreeMotion.lerpFloat(10f, 30f, 0.5f), 1e-4f)
        assertEquals(10f, YggdrasilTreeMotion.lerpFloat(10f, 30f, -0.5f), 1e-4f)
        assertEquals(30f, YggdrasilTreeMotion.lerpFloat(10f, 30f, 1.8f), 1e-4f)
    }

    @Test
    fun `smoothstep, connectorBlendX, crossLaneOrganicX, and rootBurlRadiusMultiplier honor bounds and endpoints`() {
        assertEquals(0f, YggdrasilTreeMotion.smoothstep(0f, 10f, -2f), 1e-4f)
        assertEquals(1f, YggdrasilTreeMotion.smoothstep(0f, 10f, 15f), 1e-4f)
        assertEquals(0.5f, YggdrasilTreeMotion.smoothstep(0f, 10f, 5f), 1e-4f)

        assertEquals(100f, YggdrasilTreeMotion.connectorBlendX(100f, 220f, 0f, 200f), 1e-4f)
        assertEquals(220f, YggdrasilTreeMotion.connectorBlendX(100f, 220f, 200f, 200f), 1e-4f)
        val midConnector = YggdrasilTreeMotion.connectorBlendX(100f, 220f, 45f, 200f)
        assertTrue(midConnector in 100f..220f)

        assertEquals(100f, YggdrasilTreeMotion.crossLaneOrganicX(100f, 240f, 0f, 1.3f), 1e-4f)
        assertEquals(240f, YggdrasilTreeMotion.crossLaneOrganicX(100f, 240f, 1f, 1.3f), 1e-4f)
        val midCross = YggdrasilTreeMotion.crossLaneOrganicX(100f, 240f, 0.25f, 1.3f)
        assertTrue(midCross != 100f && midCross != 240f)

        for (y in 0..1000 step 17) {
            val mult = YggdrasilTreeMotion.rootBurlRadiusMultiplier(y.toFloat(), 0.7f)
            assertTrue(mult in 0.85f..1.15f, "Burl multiplier out of bounds: $mult")
        }
    }
}
