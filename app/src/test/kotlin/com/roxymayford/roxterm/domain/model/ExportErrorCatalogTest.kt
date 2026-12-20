package com.roxymayford.roxterm.domain.model

import com.roxymayford.roxterm.core.common.SshResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExportErrorCatalogTest {

    @Test
    fun `provides complete title, message, recovery hint, and retryability for every DownloadErrorCode`() {
        for (code in DownloadErrorCode.entries) {
            val desc = ExportErrorCatalog.describe(code)
            assertEquals(code.name, desc.codeLabel)
            assertTrue(desc.title.isNotBlank(), "Missing title for $code")
            assertTrue(desc.userMessage.isNotBlank(), "Missing userMessage for $code")
            assertTrue(desc.recoveryHint.isNotBlank(), "Missing recoveryHint for $code")
        }

        assertTrue(ExportErrorCatalog.describe(DownloadErrorCode.SSH_DISCONNECTED).isRetryable)
        assertTrue(ExportErrorCatalog.describe(DownloadErrorCode.HASH_MISMATCH).isRetryable)
        assertTrue(ExportErrorCatalog.describe(DownloadErrorCode.LOCAL_DISK_FULL).isRetryable)
        assertFalse(ExportErrorCatalog.describe(DownloadErrorCode.SYMLINK_BLOCKED).isRetryable)
        assertFalse(ExportErrorCatalog.describe(DownloadErrorCode.HOST_KEY_BLOCKED).isRetryable)
        assertFalse(ExportErrorCatalog.describe(DownloadErrorCode.CONTAINMENT_VIOLATION).isRetryable)
    }

    @Test
    fun `maps every ServerExportScriptStatus and SshResult Failure accurately`() {
        for (status in ServerExportScriptStatus.entries) {
            val desc = ExportErrorCatalog.fromScriptStatus(status)
            assertTrue(desc.codeLabel.isNotBlank(), "Missing codeLabel for $status")
            assertTrue(desc.title.isNotBlank(), "Missing title for $status")
            assertTrue(desc.recoveryHint.isNotBlank(), "Missing hint for $status")
        }

        assertEquals(
            "ZIP_BOMB",
            ExportErrorCatalog.fromScriptStatus(ServerExportScriptStatus.ZIP_BOMB).codeLabel
        )
        assertFalse(
            ExportErrorCatalog.fromScriptStatus(ServerExportScriptStatus.NO_SPACE).isRetryable
        )

        val mismatch = ExportErrorCatalog.fromSshFailure(
            SshResult.Failure.HostKeyMismatch(
                HostKeyMismatchInfo(
                    host = "10.0.0.5",
                    port = 22,
                    expectedFingerprint = "SHA256:aaa",
                    actualFingerprint = "SHA256:bbb",
                    actualAlgorithm = "ssh-ed25519"
                )
            )
        )
        assertEquals(DownloadErrorCode.HOST_KEY_BLOCKED.name, mismatch.codeLabel)
        assertFalse(mismatch.isRetryable)

        val symlink = ExportErrorCatalog.fromSshFailure(
            SshResult.Failure.CommandRejected("Symlink rejected in outbox")
        )
        assertEquals(DownloadErrorCode.SYMLINK_BLOCKED.name, symlink.codeLabel)

        val ioDisconnect = ExportErrorCatalog.fromSshFailure(
            SshResult.Failure.NetworkUnreachable("Broken pipe while reading SFTP")
        )
        assertEquals(DownloadErrorCode.SSH_DISCONNECTED.name, ioDisconnect.codeLabel)
        assertTrue(ioDisconnect.isRetryable)
    }
}
