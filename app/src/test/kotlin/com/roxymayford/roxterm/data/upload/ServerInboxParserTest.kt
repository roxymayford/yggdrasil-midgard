package com.roxymayford.roxterm.data.upload

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ServerInboxParserTest {

    @Test
    fun `parses valid prepare inbox command output`() {
        val raw = """
            ROX_ROOT=/home/ubuntu/roxterm-inbox
            ROX_DIR=/home/ubuntu/roxterm-inbox/sloth/2026-11-16
            ROX_DF_AVAIL_KB=15728640
            ROX_INBOX_USED_KB=20480
            ROX_PART_BYTES=4096
        """.trimIndent()

        val snapshot = ServerInboxParser.parsePrepareInboxOutput(raw)
        assertEquals("/home/ubuntu/roxterm-inbox", snapshot.inboxRootRealPath)
        assertEquals("/home/ubuntu/roxterm-inbox/sloth/2026-11-16", snapshot.targetDirRealPath)
        assertEquals(15728640L * 1024L, snapshot.filesystemAvailableBytes)
        assertEquals(20480L * 1024L, snapshot.inboxUsedBytes)
        assertEquals(4096L, snapshot.existingPartBytes)
    }

    @Test
    fun `rejects containment bypass in prepare or finalize paths`() {
        assertThrows(IllegalArgumentException::class.java) {
            ServerInboxParser.validateAbsoluteInboxSubpath(
                inboxRootRealPath = "/home/ubuntu/roxterm-inbox",
                candidatePath = "/home/ubuntu/roxterm-inbox-evil/file.png"
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ServerInboxParser.validateAbsoluteInboxSubpath(
                inboxRootRealPath = "/home/ubuntu/roxterm-inbox",
                candidatePath = "/home/ubuntu/roxterm-inbox/../.ssh/authorized_keys"
            )
        }
    }

    @Test
    fun `builds prepare command with chmod 700 and realpath containment check`() {
        val cmd = ServerInboxParser.buildPrepareInboxCommand(
            agentName = "sloth",
            dateFolder = "2026-11-16",
            partFileName = "20261116-104502_a9f3.png.part"
        )
        assertTrue(cmd.contains("chmod 700"))
        assertTrue(cmd.contains("realpath"))
        assertTrue(cmd.contains("df -Pk"))
        assertTrue(cmd.contains("du -sk"))
        assertTrue(cmd.contains("'sloth'"))
    }

    @Test
    fun `builds verify command enforcing sha256sum, chmod 600, and quotas`() {
        val fakeSha = "a".repeat(64)
        val cmd = ServerInboxParser.buildVerifyAndFinalizeCommand(
            inboxRootRealPath = "/home/ubuntu/roxterm-inbox",
            targetDirRealPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16",
            partFileName = "20261116-104502_a9f3.png.part",
            finalFileName = "20261116-104502_a9f3.png",
            metaFileName = "20261116-104502_a9f3.png.meta.json",
            expectedSha256 = fakeSha
        )
        assertTrue(cmd.contains("sha256sum"))
        assertTrue(cmd.contains("chmod 600"))
        assertTrue(cmd.contains("ROX_ERR:HASH_MISMATCH"))
        assertTrue(cmd.contains(fakeSha))
    }

    @Test
    fun `parses verified finalize output`() {
        val sha = "b".repeat(64)
        val verified = ServerInboxParser.parseVerifyAndFinalizeOutput(
            rawOutput = "ROX_FINAL=/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-104502_a9f3.png\nROX_SHA256=$sha\n",
            inboxRootRealPath = "/home/ubuntu/roxterm-inbox"
        )
        assertEquals("/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-104502_a9f3.png", verified.finalRemotePath)
        assertEquals(sha, verified.sha256)
    }
}
