package com.roxymayford.roxterm.ui.terminal

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit JUnit 5 untuk pelacak mode mouse SGR (`?1006h`/`?1006l`) serta pengkodean
 * langkah gulir layar sentuh pada `tmux`/buffer alternatif.
 */
class TerminalTouchScrollLogicTest {

    @Test
    fun `sgr mouse tracker handles combined DECSET sequences, chunk splits, and full reset`() {
        val tracker = TerminalSgrMouseTracker()
        assertFalse(tracker.isSgrMouseModeEnabled)

        val splitEnable = "\u001b[?1000;1002;1006h".toByteArray(Charsets.UTF_8)
        tracker.consume(splitEnable.copyOfRange(0, 7), 7)
        assertFalse(tracker.isSgrMouseModeEnabled)
        tracker.consume(splitEnable.copyOfRange(7, splitEnable.size), splitEnable.size - 7)
        assertTrue(tracker.isSgrMouseModeEnabled)

        val disable = "\u001b[?1006l".toByteArray(Charsets.UTF_8)
        tracker.consume(disable, disable.size)
        assertFalse(tracker.isSgrMouseModeEnabled)

        val enableSingle = "\u001b[?1006h".toByteArray(Charsets.UTF_8)
        tracker.consume(enableSingle, enableSingle.size)
        assertTrue(tracker.isSgrMouseModeEnabled)

        val risReset = "\u001bc".toByteArray(Charsets.UTF_8)
        tracker.consume(risReset, risReset.size)
        assertFalse(tracker.isSgrMouseModeEnabled)
    }

    @Test
    fun `accumulateScrollRows preserves fractional pixels and natural swipe direction`() {
        val step1 = TerminalTouchScrollLogic.accumulateScrollRows(
            accumulatedPx = 0f,
            distanceY = -15f,
            lineSpacingPx = 40f
        )
        assertEquals(0, step1.rowsDelta)
        assertEquals(-15f, step1.remainingPx, 0.001f)

        // Lanjut geser jari ke bawah -> total -45 px => -1 baris (gulir ke atas / riwayat lama).
        val step2 = TerminalTouchScrollLogic.accumulateScrollRows(
            accumulatedPx = step1.remainingPx,
            distanceY = -30f,
            lineSpacingPx = 40f
        )
        assertEquals(-1, step2.rowsDelta)
        assertEquals(-5f, step2.remainingPx, 0.001f)

        // Geser jari ke atas (+85 px) => +2 baris (gulir ke bawah).
        val step3 = TerminalTouchScrollLogic.accumulateScrollRows(
            accumulatedPx = 0f,
            distanceY = 85f,
            lineSpacingPx = 40f
        )
        assertEquals(2, step3.rowsDelta)
        assertEquals(5f, step3.remainingPx, 0.001f)

        val invalidSpacing = TerminalTouchScrollLogic.accumulateScrollRows(10f, 50f, 0f)
        assertEquals(0, invalidSpacing.rowsDelta)
        assertEquals(0f, invalidSpacing.remainingPx, 0.001f)
    }

    @Test
    fun `toOneBasedCoordinates clamps terminal cell indices safely`() {
        assertEquals(1 to 1, TerminalTouchScrollLogic.toOneBasedCoordinates(-3, -1, cols = 80, rows = 24))
        assertEquals(80 to 24, TerminalTouchScrollLogic.toOneBasedCoordinates(120, 99, cols = 80, rows = 24))
        assertEquals(12 to 8, TerminalTouchScrollLogic.toOneBasedCoordinates(11, 7, cols = 80, rows = 24))
    }

    @Test
    fun `buildScrollBytes encodes SGR wheel events when mouse tracking is active`() {
        val scrollUp = TerminalTouchScrollLogic.buildScrollBytes(
            rowsDelta = -2,
            isMouseTrackingActive = true,
            isAlternateBufferActive = true,
            isSgrMouseMode = true,
            isCursorKeysApplicationMode = false,
            col1Based = 12,
            row1Based = 8,
            cols = 80,
            rows = 24
        )
        assertEquals("\u001b[<64;12;8M\u001b[<64;12;8M", scrollUp?.decodeToString())

        val scrollDown = TerminalTouchScrollLogic.buildScrollBytes(
            rowsDelta = 1,
            isMouseTrackingActive = true,
            isAlternateBufferActive = true,
            isSgrMouseMode = true,
            isCursorKeysApplicationMode = false,
            col1Based = 12,
            row1Based = 8,
            cols = 80,
            rows = 24
        )
        assertEquals("\u001b[<65;12;8M", scrollDown?.decodeToString())
    }

    @Test
    fun `buildScrollBytes encodes X10 mouse bytes when SGR 1006 is inactive`() {
        val bytes = TerminalTouchScrollLogic.buildScrollBytes(
            rowsDelta = -1,
            isMouseTrackingActive = true,
            isAlternateBufferActive = true,
            isSgrMouseMode = false,
            isCursorKeysApplicationMode = false,
            col1Based = 5,
            row1Based = 10,
            cols = 80,
            rows = 24
        )
        assertArrayEquals(
            byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), 96, 37, 42),
            bytes
        )

        val outOfX10Bounds = TerminalTouchScrollLogic.buildScrollBytes(
            rowsDelta = -1,
            isMouseTrackingActive = true,
            isAlternateBufferActive = true,
            isSgrMouseMode = false,
            isCursorKeysApplicationMode = false,
            col1Based = 240,
            row1Based = 10,
            cols = 250,
            rows = 24
        )
        assertNull(outOfX10Bounds)
    }

    @Test
    fun `buildScrollBytes sends cursor arrow sequences in alternate buffer without mouse tracking`() {
        val normalUp = TerminalTouchScrollLogic.buildScrollBytes(
            rowsDelta = -2,
            isMouseTrackingActive = false,
            isAlternateBufferActive = true,
            isSgrMouseMode = false,
            isCursorKeysApplicationMode = false,
            col1Based = 1,
            row1Based = 1,
            cols = 80,
            rows = 24
        )
        assertEquals("\u001b[A\u001b[A", normalUp?.decodeToString())

        val appDown = TerminalTouchScrollLogic.buildScrollBytes(
            rowsDelta = 1,
            isMouseTrackingActive = false,
            isAlternateBufferActive = true,
            isSgrMouseMode = false,
            isCursorKeysApplicationMode = true,
            col1Based = 1,
            row1Based = 1,
            cols = 80,
            rows = 24
        )
        assertEquals("\u001bOB", appDown?.decodeToString())
    }

    @Test
    fun `buildScrollBytes returns null on normal buffer or zero delta`() {
        assertNull(
            TerminalTouchScrollLogic.buildScrollBytes(
                rowsDelta = -3,
                isMouseTrackingActive = false,
                isAlternateBufferActive = false,
                isSgrMouseMode = true,
                isCursorKeysApplicationMode = false,
                col1Based = 1,
                row1Based = 1,
                cols = 80,
                rows = 24
            )
        )
        assertNull(
            TerminalTouchScrollLogic.buildScrollBytes(
                rowsDelta = 0,
                isMouseTrackingActive = true,
                isAlternateBufferActive = true,
                isSgrMouseMode = true,
                isCursorKeysApplicationMode = false,
                col1Based = 1,
                row1Based = 1,
                cols = 80,
                rows = 24
            )
        )
    }
}
