package com.roxymayford.roxterm.ui.terminal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit test JUnit 5 untuk logika gestur tarik-sembunyi/tarik-tampil dan pemilihan animasi
 * popup Erebus [TerminalErebusPeekLogic].
 */
class TerminalErebusPeekLogicTest {

    @Test
    fun `clampDragOffsetPx restricts vertical drag between upward overshoot and hidden distance`() {
        assertEquals(
            -24f,
            TerminalErebusPeekLogic.clampDragOffsetPx(
                rawOffsetPx = -80f,
                maxUpOvershootPx = -24f,
                hiddenOffsetPx = 198f
            )
        )
        assertEquals(
            198f,
            TerminalErebusPeekLogic.clampDragOffsetPx(
                rawOffsetPx = 320f,
                maxUpOvershootPx = -24f,
                hiddenOffsetPx = 198f
            )
        )
        assertEquals(
            64f,
            TerminalErebusPeekLogic.clampDragOffsetPx(
                rawOffsetPx = 64f,
                maxUpOvershootPx = -24f,
                hiddenOffsetPx = 198f
            )
        )
    }

    @Test
    fun `shouldHideAfterDrag honors distance threshold and downward fling velocity`() {
        val threshold = 70f
        assertTrue(TerminalErebusPeekLogic.shouldHideAfterDrag(70f, 0f, threshold))
        assertTrue(TerminalErebusPeekLogic.shouldHideAfterDrag(95f, -50f, threshold))
        assertFalse(TerminalErebusPeekLogic.shouldHideAfterDrag(40f, 120f, threshold))
        assertTrue(TerminalErebusPeekLogic.shouldHideAfterDrag(18f, 520f, threshold))
        assertFalse(TerminalErebusPeekLogic.shouldHideAfterDrag(2f, 800f, threshold))
        assertFalse(TerminalErebusPeekLogic.shouldHideAfterDrag(20f, -600f, threshold))
    }

    @Test
    fun `shouldRevealAfterDrag honors upward drag distance and upward fling velocity`() {
        val threshold = 42f
        assertTrue(TerminalErebusPeekLogic.shouldRevealAfterDrag(-42f, 0f, threshold))
        assertTrue(TerminalErebusPeekLogic.shouldRevealAfterDrag(-10f, -420f, threshold))
        assertFalse(TerminalErebusPeekLogic.shouldRevealAfterDrag(-10f, -100f, threshold))
        assertFalse(TerminalErebusPeekLogic.shouldRevealAfterDrag(24f, 300f, threshold))
    }

    @Test
    fun `resolveErebusAnimationName respects state priority`() {
        assertEquals(
            "working",
            TerminalErebusPeekLogic.resolveErebusAnimationName(
                activeTransferCount = 2,
                hasOutboxNotification = true,
                isGreeting = true,
                isOffline = true
            )
        )
        assertEquals(
            "greet",
            TerminalErebusPeekLogic.resolveErebusAnimationName(
                activeTransferCount = 0,
                hasOutboxNotification = true,
                isGreeting = true,
                isOffline = true
            )
        )
        assertEquals(
            "ready",
            TerminalErebusPeekLogic.resolveErebusAnimationName(
                activeTransferCount = 0,
                hasOutboxNotification = true,
                isGreeting = false,
                isOffline = true
            )
        )
        assertEquals(
            "offline",
            TerminalErebusPeekLogic.resolveErebusAnimationName(
                activeTransferCount = 0,
                hasOutboxNotification = false,
                isGreeting = false,
                isOffline = true
            )
        )
        assertEquals(
            "idle",
            TerminalErebusPeekLogic.resolveErebusAnimationName(
                activeTransferCount = 0,
                hasOutboxNotification = false,
                isGreeting = false,
                isOffline = false
            )
        )
    }
}
