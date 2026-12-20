package com.roxymayford.roxterm.domain.model

import com.roxymayford.roxterm.core.common.SshResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UploadErrorCatalogTest {

    @Test
    fun `provides complete title, message, and recovery hint for every UploadErrorCode`() {
        for (code in UploadErrorCode.entries) {
            val descriptor = UploadErrorCatalog.describe(code)
            assertEquals(code, descriptor.code)
            assertTrue(descriptor.title.isNotBlank(), "Missing title for $code")
            assertTrue(descriptor.userMessage.isNotBlank(), "Missing userMessage for $code")
            assertTrue(descriptor.recoveryHint.isNotBlank(), "Missing recoveryHint for $code")
        }

        assertTrue(UploadErrorCatalog.describe(UploadErrorCode.SSH_DISCONNECTED).isRetryable)
        assertTrue(UploadErrorCatalog.describe(UploadErrorCode.HASH_MISMATCH).isRetryable)
        assertFalse(UploadErrorCatalog.describe(UploadErrorCode.SERVER_DISK_LOW).isRetryable)
        assertFalse(UploadErrorCatalog.describe(UploadErrorCode.HOST_KEY_BLOCKED).isRetryable)
    }

    @Test
    fun `maps SSH failures and server error markers to clear recovery descriptors`() {
        val hostKeyMismatch = UploadErrorCatalog.fromSshFailure(
            SshResult.Failure.HostKeyMismatch(
                HostKeyMismatchInfo(
                    host = "10.0.0.2",
                    port = 22,
                    expectedFingerprint = "SHA256:old",
                    actualFingerprint = "SHA256:new",
                    actualAlgorithm = "ssh-ed25519"
                )
            )
        )
        assertEquals(UploadErrorCode.HOST_KEY_BLOCKED, hostKeyMismatch.code)
        assertFalse(hostKeyMismatch.isRetryable)

        val diskLow = UploadErrorCatalog.fromSshFailure(
            SshResult.Failure.CommandRejected("ROX_ERR:DISK_LOW")
        )
        assertEquals(UploadErrorCode.SERVER_DISK_LOW, diskLow.code)

        val quotaFull = UploadErrorCatalog.fromSshFailure(
            SshResult.Failure.CommandRejected("ROX_ERR:INBOX_QUOTA")
        )
        assertEquals(UploadErrorCode.INBOX_QUOTA_EXCEEDED, quotaFull.code)

        val hashMismatch = UploadErrorCatalog.fromMessage("ROX_ERR:HASH_MISMATCH")
        assertEquals(UploadErrorCode.HASH_MISMATCH, hashMismatch.code)
        assertTrue(hashMismatch.isRetryable)

        val brokenPipe = UploadErrorCatalog.fromSshFailure(
            SshResult.Failure.UnknownError("Socket closed: Broken pipe")
        )
        assertEquals(UploadErrorCode.SSH_DISCONNECTED, brokenPipe.code)
        assertTrue(brokenPipe.isRetryable)
    }
}
