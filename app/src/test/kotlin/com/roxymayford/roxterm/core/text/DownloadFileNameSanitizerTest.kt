package com.roxymayford.roxterm.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DownloadFileNameSanitizerTest {

    @Test
    fun `sanitizes path traversal, separators, bidi, controls, and quotes for local Downloads`() {
        val raw = "../../dir\\sub/hostile\u202E\r\n'name\":*?<>|.pdf"
        val clean = OutboxSanitizer.sanitizeLocalSaveFileName(raw)
        assertFalse(clean.contains(".."))
        assertFalse(clean.contains('/'))
        assertFalse(clean.contains('\\'))
        assertFalse(clean.contains('\u202E'))
        assertFalse(clean.contains('\n'))
        assertFalse(clean.contains('\r'))
        assertFalse(clean.contains('"'))
        assertFalse(clean.contains('\''))
        assertTrue(clean.endsWith(".pdf"))

        assertEquals("export_file", OutboxSanitizer.sanitizeLocalSaveFileName(""))
        assertEquals("export_file", OutboxSanitizer.sanitizeLocalSaveFileName("../.."))
        assertEquals("export_file", OutboxSanitizer.sanitizeLocalSaveFileName("\u0000\u202E/\\"))
    }

    @Test
    fun `clamps local filename to 180 characters while preserving extension`() {
        val longBase = "a".repeat(260) + ".tar.gz"
        val clean = OutboxSanitizer.sanitizeLocalSaveFileName(longBase)
        assertTrue(clean.length <= 180)
        assertTrue(clean.endsWith(".gz"))
    }

    @Test
    fun `builds safe Downloads relative paths per agent and rejects traversal subdirs`() {
        assertEquals(
            "Download/roxterm/sloth/",
            OutboxSanitizer.formatDownloadsRelativePath(
                agentSession = "sloth",
                relativeSubdir = null,
                perAgentSubfolder = true
            )
        )
        assertEquals(
            "Download/roxterm/",
            OutboxSanitizer.formatDownloadsRelativePath(
                agentSession = "sloth",
                relativeSubdir = "",
                perAgentSubfolder = false
            )
        )
        assertEquals(
            "Download/roxterm/sloth/reports/2026/",
            OutboxSanitizer.formatDownloadsRelativePath(
                agentSession = "sloth",
                relativeSubdir = "reports/../2026/.",
                perAgentSubfolder = true
            )
        )
    }

    @Test
    fun `maps well known extensions to explicit MIME types`() {
        assertEquals("application/pdf", OutboxSanitizer.guessMimeTypeFromFileName("audit.PDF"))
        assertEquals("image/png", OutboxSanitizer.guessMimeTypeFromFileName("diagram.png"))
        assertEquals(
            "application/vnd.android.package-archive",
            OutboxSanitizer.guessMimeTypeFromFileName("build.apk")
        )
        assertEquals("application/x-sh", OutboxSanitizer.guessMimeTypeFromFileName("deploy.sh"))
        assertEquals("application/octet-stream", OutboxSanitizer.guessMimeTypeFromFileName("blob.unknownbin"))
    }
}
