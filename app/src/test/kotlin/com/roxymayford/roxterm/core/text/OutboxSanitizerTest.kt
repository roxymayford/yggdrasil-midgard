package com.roxymayford.roxterm.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OutboxSanitizerTest {

    @Test
    fun `sanitizes hostile filenames by stripping bidi overrides, newlines, and control chars`() {
        val bidiSpoofed = "invoice_\u202Egpj.exe"
        val cleanBidi = OutboxSanitizer.sanitizeDisplayFileName(bidiSpoofed)
        assertFalse(cleanBidi.contains('\u202E'))
        assertEquals("invoice_gpj.exe", cleanBidi)
        assertTrue(OutboxSanitizer.hasHostileDisplayChars(bidiSpoofed))

        val multiline = "evil\r\nrm -rf\t/\u0000\u001B[31m.txt\u007F"
        val cleanMultiline = OutboxSanitizer.sanitizeDisplayFileName(multiline)
        assertFalse(cleanMultiline.contains('\r'))
        assertFalse(cleanMultiline.contains('\n'))
        assertFalse(cleanMultiline.contains('\u0000'))
        assertFalse(cleanMultiline.contains('\u001B'))
        assertEquals("evil rm -rf /[31m.txt", cleanMultiline)

        assertEquals("file", OutboxSanitizer.sanitizeDisplayFileName(".."))
        assertEquals("file", OutboxSanitizer.sanitizeDisplayFileName("\u2066\u2069"))
        assertEquals(180, OutboxSanitizer.sanitizeDisplayFileName("a".repeat(250)).length)
    }

    @Test
    fun `detects sensitive files, hidden entries, and heavy project directories`() {
        listOf(
            ".env",
            ".env.production",
            "id_rsa",
            "id_ed25519",
            "cert.pem",
            "private.key",
            "keystore.jks",
            "cert.p12",
            "authorized_keys",
            "known_hosts",
            ".ssh"
        ).forEach { name ->
            assertTrue(OutboxSanitizer.isSensitiveFileName(name), "Expected $name to be sensitive")
        }

        assertFalse(OutboxSanitizer.isSensitiveFileName("report.pdf"))
        assertFalse(OutboxSanitizer.isSensitiveFileName("screenshot.png"))

        assertTrue(OutboxSanitizer.isHiddenEntryName(".gitignore"))
        assertFalse(OutboxSanitizer.isHiddenEntryName("notes.md"))

        listOf(".git", "node_modules", "build", ".gradle").forEach { dir ->
            assertTrue(OutboxSanitizer.isHeavyProjectDir(dir))
        }
        assertFalse(OutboxSanitizer.isHeavyProjectDir("src"))
    }

    @Test
    fun `path validator accepts normalized paths strictly inside root and rejects traversal`() {
        val root = "/home/ubuntu/roxterm-outbox/sloth"
        assertEquals(
            "$root/reports/summary.pdf",
            OutboxPathValidator.validateTargetWithinRoot("$root/reports/summary.pdf/", root)
        )
        assertEquals(root, OutboxPathValidator.validateTargetWithinRoot(root, root))

        listOf(
            "$root/../greed/secret.txt",
            "$root/./secret.txt",
            "/home/ubuntu/roxterm-outbox/greed/secret.txt",
            "/etc/passwd",
            "/",
            "$root\\sub\\file.txt",
            "$root/bad\u0000name.txt",
            "$root/bad\nname.txt",
            "relative/path.txt"
        ).forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) {
                OutboxPathValidator.validateTargetWithinRoot(bad, root)
            }
        }
    }

    @Test
    fun `allowlist validator keeps paths strictly under home and blocks ssh or traversal`() {
        val home = "/home/ubuntu"
        assertEquals(
            "/home/ubuntu/RoxTerm",
            OutboxPathValidator.normalizeAllowlistProjectRoot("~/RoxTerm", home)
        )
        assertEquals(
            "/home/ubuntu/web-matkul/dist",
            OutboxPathValidator.normalizeAllowlistProjectRoot("/home/ubuntu/web-matkul/dist/", home)
        )

        listOf(
            "~",
            "~/",
            "/home/ubuntu",
            "/home/ubuntu/.ssh",
            "/home/ubuntu/.ssh/keys",
            "/etc",
            "/var/log",
            "~/../etc",
            "~/RoxTerm\\bad",
            ""
        ).forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) {
                OutboxPathValidator.normalizeAllowlistProjectRoot(bad, home)
            }
        }
    }

    @Test
    fun `builds containment chain from root to nested target`() {
        val chain = OutboxPathValidator.buildContainmentChain(
            allowedRoot = "/home/ubuntu/roxterm-outbox/sloth",
            targetPath = "/home/ubuntu/roxterm-outbox/sloth/2026/reports"
        )
        assertEquals(
            listOf(
                "/home/ubuntu/roxterm-outbox/sloth",
                "/home/ubuntu/roxterm-outbox/sloth/2026",
                "/home/ubuntu/roxterm-outbox/sloth/2026/reports"
            ),
            chain
        )
    }

    @Test
    fun `validates server leaf entries with hostile display chars while blocking traversal`() {
        val root = "/home/ubuntu/roxterm-outbox/sloth"
        val parent = "$root/2026"
        assertEquals(
            "$parent/hostile\u202E\nname.txt",
            OutboxPathValidator.validateServerLeafEntryPath(
                parentDir = parent,
                leafName = "hostile\u202E\nname.txt",
                allowedRoot = root
            )
        )
        assertEquals(
            "$parent/quoted'file\"name.log",
            OutboxPathValidator.validateServerLeafEntryPath(
                parentDir = parent,
                leafName = "quoted'file\"name.log",
                allowedRoot = root
            )
        )
        listOf("", ".", "..", "sub/file.txt", "bad\u0000name.txt").forEach { badLeaf ->
            assertThrows(IllegalArgumentException::class.java) {
                OutboxPathValidator.validateServerLeafEntryPath(
                    parentDir = parent,
                    leafName = badLeaf,
                    allowedRoot = root
                )
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            OutboxPathValidator.validateServerLeafEntryPath(
                parentDir = "/etc",
                leafName = "passwd",
                allowedRoot = root
            )
        }
    }

    @Test
    fun `home directory validator allows home and subdirs while blocking ssh and outside paths`() {
        val home = "/home/ubuntu"
        assertEquals(home, OutboxPathValidator.validateHomeDirectoryTarget("~", home))
        assertEquals(home, OutboxPathValidator.validateHomeDirectoryTarget("~/", home))
        assertEquals(home, OutboxPathValidator.validateHomeDirectoryTarget("/home/ubuntu/", home))
        assertEquals("$home/projects/app", OutboxPathValidator.validateHomeDirectoryTarget("~/projects/app", home))

        listOf(
            "",
            "/etc",
            "/opt/app",
            "/home/ubuntu/.ssh",
            "/home/ubuntu/.ssh/keys",
            "~/.ssh",
            "~/../etc",
            "~/projects\\app",
            "~/bad\u0000dir"
        ).forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) {
                OutboxPathValidator.validateHomeDirectoryTarget(bad, home)
            }
        }
    }

    @Test
    fun `new folder name validator accepts clean single segment and rejects traversal or separators`() {
        assertEquals("my-project", OutboxPathValidator.validateNewFolderName("  my-project  "))
        assertEquals("Catatan 2026", OutboxPathValidator.validateNewFolderName("Catatan 2026"))

        listOf(
            "",
            "   ",
            ".",
            "..",
            "a/b",
            "a\\b",
            "bad\nname",
            "bad\u0000name",
            "a".repeat(129)
        ).forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) {
                OutboxPathValidator.validateNewFolderName(bad)
            }
        }
    }
}
