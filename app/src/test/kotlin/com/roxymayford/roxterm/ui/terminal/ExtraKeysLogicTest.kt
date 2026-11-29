package com.roxymayford.roxterm.ui.terminal

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit JUnit 5 untuk mesin logika `ExtraKeysBar` dan perilaku modifier *sticky* `CTRL`/`ALT`.
 */
class ExtraKeysLogicTest {

    @Test
    fun `two-row extra keys match simplified Termux 2x7 layout with aligned arrows and modifiers`() {
        assertEquals(
            listOf("ESC", "/", "-", "HOME", "↑", "END", "PgUp"),
            ExtraKeysLogic.rowOneKeys.map { it.label }
        )
        assertEquals(
            listOf("TAB", "CTRL", "ALT", "←", "↓", "→", "PgDn"),
            ExtraKeysLogic.rowTwoKeys.map { it.label }
        )
        assertEquals(
            (ExtraKeysLogic.rowOneKeys + ExtraKeysLogic.rowTwoKeys).toSet(),
            ExtraKeysLogic.singleRowKeys.toSet()
        )
        assertEquals(14, ExtraKeysLogic.singleRowKeys.size)
        assertEquals(
            listOf("ESC", "TAB", "CTRL", "ALT"),
            ExtraKeysLogic.singleRowKeys.take(4).map { it.label }
        )
    }

    @Test
    fun `sticky CTRL applies control byte to next character and resets after key`() {
        val afterToggle = ExtraKeysLogic.onKeyPressed(
            key = ExtraKeySpec.ModifierToggle.CTRL,
            modifiers = ExtraKeysModifierState()
        )
        assertTrue(afterToggle.nextModifiers.ctrlActive)
        assertFalse(afterToggle.nextModifiers.altActive)
        assertNull(afterToggle.bytesToSend)

        // Simulasi penekanan huruf 'c' untuk mengirim Ctrl+C (0x03).
        val afterCtrlC = ExtraKeysLogic.onCodePointInput(
            codePoint = 'c'.code,
            modifiers = afterToggle.nextModifiers
        )
        assertArrayEquals(byteArrayOf(0x03), afterCtrlC.bytesToSend)
        assertFalse(afterCtrlC.nextModifiers.ctrlActive)
        assertFalse(afterCtrlC.nextModifiers.altActive)

        // Ketikan berikutnya harus kembali normal tanpa modifier sticky.
        val nextNormal = ExtraKeysLogic.onCodePointInput(
            codePoint = 'c'.code,
            modifiers = afterCtrlC.nextModifiers
        )
        assertArrayEquals("c".toByteArray(Charsets.UTF_8), nextNormal.bytesToSend)
    }

    @Test
    fun `sticky ALT prepends ESC before next char key and resets immediately`() {
        val altEnabled = ExtraKeysLogic.onKeyPressed(
            key = ExtraKeySpec.ModifierToggle.ALT,
            modifiers = ExtraKeysModifierState()
        ).nextModifiers
        assertTrue(altEnabled.altActive)

        val result = ExtraKeysLogic.onKeyPressed(
            key = ExtraKeySpec.CharKey('/'),
            modifiers = altEnabled
        )
        assertArrayEquals(byteArrayOf(0x1B, '/'.code.toByte()), result.bytesToSend)
        assertFalse(result.nextModifiers.ctrlActive)
        assertFalse(result.nextModifiers.altActive)
    }

    @Test
    fun `combining sticky CTRL and ALT sends ESC plus control byte and clears both toggles`() {
        val step1 = ExtraKeysLogic.onKeyPressed(
            ExtraKeySpec.ModifierToggle.CTRL,
            ExtraKeysModifierState()
        ).nextModifiers
        val step2 = ExtraKeysLogic.onKeyPressed(
            ExtraKeySpec.ModifierToggle.ALT,
            step1
        ).nextModifiers
        assertTrue(step2.ctrlActive && step2.altActive)

        val dispatched = ExtraKeysLogic.onCodePointInput(
            codePoint = 'b'.code,
            modifiers = step2
        )
        assertArrayEquals(byteArrayOf(0x1B, 0x02), dispatched.bytesToSend)
        assertEquals(ExtraKeysModifierState(), dispatched.nextModifiers)
    }

    @Test
    fun `sticky CTRL maps Termux control symbol equivalents correctly`() {
        val ctrlOnly = ExtraKeysModifierState(ctrlActive = true)

        assertArrayEquals(
            byteArrayOf(0x1F),
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.CharKey('/'), ctrlOnly).bytesToSend
        )
        assertArrayEquals(
            byteArrayOf(0x00),
            ExtraKeysLogic.onCodePointInput(' '.code, ctrlOnly).bytesToSend
        )
        assertArrayEquals(
            byteArrayOf(0x1B),
            ExtraKeysLogic.onCodePointInput('['.code, ctrlOnly).bytesToSend
        )
    }

    @Test
    fun `special navigation keys emit ANSI and cursor application sequences with modifier support`() {
        val none = ExtraKeysModifierState()
        assertEquals(
            "\u001b[A",
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.ARROW_UP, none, cursorApplicationMode = false)
                .bytesToSend?.decodeToString()
        )
        assertEquals(
            "\u001bOA",
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.ARROW_UP, none, cursorApplicationMode = true)
                .bytesToSend?.decodeToString()
        )
        assertEquals(
            "\u001b[B",
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.ARROW_DOWN, none).bytesToSend?.decodeToString()
        )
        assertEquals(
            "\u001b[D",
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.ARROW_LEFT, none).bytesToSend?.decodeToString()
        )
        assertEquals(
            "\u001b[C",
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.ARROW_RIGHT, none).bytesToSend?.decodeToString()
        )
        assertEquals(
            "\u001b[5~",
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.PAGE_UP, none).bytesToSend?.decodeToString()
        )
        assertEquals(
            "\u001b[6~",
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.PAGE_DOWN, none).bytesToSend?.decodeToString()
        )
        assertEquals(
            "\u001b[H",
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.HOME, none).bytesToSend?.decodeToString()
        )
        assertEquals(
            "\u001b[F",
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.END, none).bytesToSend?.decodeToString()
        )
        assertEquals(
            "\u001b",
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.ESCAPE, none).bytesToSend?.decodeToString()
        )
        assertEquals(
            "\t",
            ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.TAB, none).bytesToSend?.decodeToString()
        )

        val ctrlActive = ExtraKeysModifierState(ctrlActive = true)
        val ctrlArrow = ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.ARROW_UP, ctrlActive)
        assertEquals("\u001b[1;5A", ctrlArrow.bytesToSend?.decodeToString())
        assertFalse(ctrlArrow.nextModifiers.ctrlActive)

        val altActive = ExtraKeysModifierState(altActive = true)
        val altPgDn = ExtraKeysLogic.onKeyPressed(ExtraKeySpec.SpecialKey.PAGE_DOWN, altActive)
        assertEquals("\u001b[6;3~", altPgDn.bytesToSend?.decodeToString())
        assertFalse(altPgDn.nextModifiers.altActive)
    }

    @Test
    fun `copy and paste actions emit UI effects without emitting PTY bytes`() {
        val state = ExtraKeysModifierState(ctrlActive = true)
        val copy = ExtraKeysLogic.onKeyPressed(ExtraKeySpec.ClipboardAction.COPY, state)
        val paste = ExtraKeysLogic.onKeyPressed(ExtraKeySpec.ClipboardAction.PASTE, state)

        assertNull(copy.bytesToSend)
        assertEquals(ExtraKeyUiEffect.COPY_SELECTION, copy.uiEffect)
        assertNull(paste.bytesToSend)
        assertEquals(ExtraKeyUiEffect.PASTE_CLIPBOARD, paste.uiEffect)
    }

    @Test
    fun `encodeCodePointBytes supports supplementary Unicode emojis and rejects surrogates`() {
        val rocketCodePoint = 0x1F680
        val utf8Bytes = ExtraKeysLogic.encodeCodePointBytes(
            codePoint = rocketCodePoint,
            ctrlDown = false,
            altDown = false
        )
        assertEquals("🚀", utf8Bytes.decodeToString())

        assertThrows(IllegalArgumentException::class.java) {
            ExtraKeysLogic.encodeCodePointBytes(codePoint = 0xD800, ctrlDown = false, altDown = false)
        }
    }
}
