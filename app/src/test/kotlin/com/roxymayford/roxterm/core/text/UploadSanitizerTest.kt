package com.roxymayford.roxterm.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class UploadSanitizerTest {

    @Test
    fun `rejects dot and traversal segments for inbox agent names`() {
        assertEquals("sloth-agent.1", ShellQuoteEscaper.validateSafeInboxAgentName("sloth-agent.1"))
        listOf(".", "..", "../etc", "sloth/bin", "sloth;id", "", "a".repeat(65)).forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) {
                ShellQuoteEscaper.validateSafeInboxAgentName(bad)
            }
        }
    }

    @Test
    fun `sanitizes hostile original filenames to safe display names`() {
        assertEquals(
            "evil; rm -rf ; \$(id) .txt",
            ShellQuoteEscaper.sanitizeOriginalFileName("evil; rm -rf ; \$(id)\n\t.txt")
        )
        assertEquals("passwd", ShellQuoteEscaper.sanitizeOriginalFileName("../../etc/passwd"))
        assertEquals("file", ShellQuoteEscaper.sanitizeOriginalFileName(".."))
        assertEquals("file", ShellQuoteEscaper.sanitizeOriginalFileName(".\u0000\u0007"))
        assertEquals(
            "hello world.png",
            ShellQuoteEscaper.sanitizeOriginalFileName("folder\\sub\\hello\n\r\tworld\u001B.png")
        )
    }

    @Test
    fun `sanitizes extensions and falls back cleanly from mime type`() {
        assertEquals("jpg", ShellQuoteEscaper.sanitizeExtension(".JPG", "image/jpeg"))
        assertEquals("tar", ShellQuoteEscaper.sanitizeExtension("tar;rm", null))
        assertEquals("jpg", ShellQuoteEscaper.sanitizeExtension(";rm", "image/jpeg"))
        assertEquals("png", ShellQuoteEscaper.sanitizeExtension("", "image/png"))
        assertEquals("pdf", ShellQuoteEscaper.sanitizeExtension(null, "application/pdf; charset=utf-8"))
        assertEquals("bin", ShellQuoteEscaper.sanitizeExtension("$$$", "application/unknown"))
    }

    @Test
    fun `builds deterministic safe server filename without user input characters`() {
        // 2026-11-16T10:45:02Z
        val epochMs = 1794825902000L
        val dateFolder = ShellQuoteEscaper.formatUtcDateFolder(epochMs)
        val serverName = ShellQuoteEscaper.buildSafeServerFileName(
            epochMillis = epochMs,
            extension = "PNG",
            randomHex4 = "A9f3"
        )
        assertEquals("2026-11-16", dateFolder)
        assertEquals("20261116-104502_a9f3.png", serverName)
        assertEquals(serverName, ShellQuoteEscaper.validateSafeServerFileName(serverName))
    }

    @Test
    fun `rejects unsafe or malformed server filenames`() {
        listOf(
            "../20261116-104502_a9f3.png",
            "20261116-104502_a9f3.png;id",
            "Screenshot 2026.png",
            "20261116-104502_zzzz.png"
        ).forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) {
                ShellQuoteEscaper.validateSafeServerFileName(bad)
            }
        }
    }

    @Test
    fun `sanitizes captions by stripping newlines and control characters`() {
        val raw = "Tolong\ncek\r\nlog\tini\u0000\u001B[31m!  dan  perbaiki\u007F"
        val clean = ShellQuoteEscaper.sanitizeCaptionText(raw)
        assertFalse(clean.contains('\n'))
        assertFalse(clean.contains('\r'))
        assertFalse(clean.contains('\u0000'))
        assertFalse(clean.contains('\u001B'))
        assertFalse(clean.contains('\u007F'))
        assertEquals("Tolong cek log ini[31m! dan perbaiki", clean)
    }

    @Test
    fun `validates safe remote inbox paths and rejects traversal or control payloads`() {
        val valid = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-104502_a9f3.png"
        val validFrame = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-104502_a9f3_frame_01.jpg"
        assertEquals(valid, ShellQuoteEscaper.validateSafeRemoteInboxPath(valid))
        assertEquals(validFrame, ShellQuoteEscaper.validateSafeRemoteInboxPath(validFrame))

        listOf(
            "relative/roxterm-inbox/sloth/2026-11-16/20261116-104502_a9f3.png",
            "/etc/passwd",
            "/home/ubuntu/roxterm-inbox/sloth/../other/20261116-104502_a9f3.png",
            "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-104502_a9f3.png\nid",
            "/home/ubuntu/roxterm-inbox/sloth;rm/2026-11-16/20261116-104502_a9f3.png",
            "/home/ubuntu/roxterm-inbox/sloth/bad-date/20261116-104502_a9f3.png",
            "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/customname.png"
        ).forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) {
                ShellQuoteEscaper.validateSafeRemoteInboxPath(bad)
            }
        }
    }

    @Test
    fun `sanitizes custom upload templates and preserves required path placeholder`() {
        assertEquals(
            "Lihat {path} dulu",
            ShellQuoteEscaper.sanitizeCustomUploadTemplate("Lihat\n{path}\u001B dulu")
        )
        assertEquals(
            "Tolong analisa {path}",
            ShellQuoteEscaper.sanitizeCustomUploadTemplate("Tolong analisa")
        )
        assertEquals(
            "{path}",
            ShellQuoteEscaper.sanitizeCustomUploadTemplate("   \n\t  ")
        )
    }
}
