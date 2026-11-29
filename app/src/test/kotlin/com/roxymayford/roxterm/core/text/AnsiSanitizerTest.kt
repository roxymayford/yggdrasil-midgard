package com.roxymayford.roxterm.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AnsiSanitizerTest {

    @Test
    fun `strips CSI colors, cursor sequences, and OSC window titles`() {
        val esc = '\u001B'
        val bel = '\u0007'
        val raw = "${esc}]0;agy-1${bel}${esc}[2J${esc}[1;32mSUCCESS:${esc}[0m Build done\r\nNext line   "

        val clean = AnsiSanitizer.sanitize(raw)
        assertEquals("SUCCESS: Build done\nNext line", clean)
    }

    @Test
    fun `extracts concise last snippet capped at maxChars`() {
        val text = "line 1\n\n   " + "A".repeat(100) + "\n   "
        val snippet = AnsiSanitizer.extractLastSnippet(text, maxChars = 20)
        assertEquals("AAAAAAAAAAAAAAAAA...", snippet)
        assertEquals(20, snippet.length)
    }

    @Test
    fun `returns empty string for empty input`() {
        assertEquals("", AnsiSanitizer.sanitize(""))
        assertEquals("", AnsiSanitizer.extractLastSnippet("   \n  "))
    }

    @Test
    fun `extractLastSnippet skips trailing TUI chrome and footer hints`() {
        val tuiOutput = """
            ⣻  Running command...
            └ Tip: Press shift+tab to cycle modes
            ────────────────────────────────────────────────────────
            >
            ────────────────────────────────────────────────────────
            ? for shortcuts                Gemini 4 Hydrogen · xhigh
        """.trimIndent()
        assertEquals("⣻  Running command...", AnsiSanitizer.extractLastSnippet(tuiOutput))
    }
}
