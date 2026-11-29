package com.roxymayford.roxterm.data.ssh

import com.roxymayford.roxterm.data.security.CryptoProviderInitializer
import com.roxymayford.roxterm.data.security.SshKeyCodec
import net.schmizz.sshj.SSHClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.PublicKey

class PinningHostKeyVerifierTest {

    private fun generateTestEd25519PublicKey(comment: String): PublicKey {
        CryptoProviderInitializer.ensureInitialized()
        val pair = SshKeyCodec.generateEd25519KeyPair(alias = "test-$comment", comment = comment)
        return SSHClient().loadKeys(pair.privateKeyPem, null, null).public
    }

    @Test
    fun `first connect rejects untrusted new host key and returns TOFU fingerprint`() {
        val hostPublicKey = generateTestEd25519PublicKey("host1")
        val verifier = PinningHostKeyVerifier(
            expectedHost = "100.64.0.10",
            expectedPort = 22,
            existingPin = null,
            nowProvider = { 1_700_000_000_000L }
        )

        val accepted = verifier.verify("100.64.0.10", 22, hostPublicKey)
        assertFalse(accepted)
        assertTrue(verifier.findExistingAlgorithms("100.64.0.10", 22).isEmpty())

        val outcome = verifier.outcome
        assertTrue(outcome is PinningHostKeyVerifier.VerificationOutcome.UntrustedNewKey)
        val pending = (outcome as PinningHostKeyVerifier.VerificationOutcome.UntrustedNewKey).pendingPin
        assertEquals("100.64.0.10", pending.host)
        assertEquals("ssh-ed25519", pending.algorithm)
        assertTrue(pending.sha256Fingerprint.startsWith("SHA256:"))
    }

    @Test
    fun `saved pin accepts identical key and rejects mismatched MITM key`() {
        val realKey = generateTestEd25519PublicKey("real")
        val firstVerifier = PinningHostKeyVerifier("my.server.ts.net", 22, existingPin = null)
        assertFalse(firstVerifier.verify("my.server.ts.net", 22, realKey))
        val savedPin = (firstVerifier.outcome as PinningHostKeyVerifier.VerificationOutcome.UntrustedNewKey).pendingPin

        // Koneksi sah dengan kunci yang sama persis harus lolos
        val secondVerifier = PinningHostKeyVerifier("my.server.ts.net", 22, existingPin = savedPin)
        assertEquals(listOf("ssh-ed25519"), secondVerifier.findExistingAlgorithms("my.server.ts.net", 22))
        assertTrue(secondVerifier.verify("my.server.ts.net", 22, realKey))
        assertEquals(PinningHostKeyVerifier.VerificationOutcome.Verified, secondVerifier.outcome)

        // Koneksi dengan kunci penyerang (berbeda) harus ditolak sebagai Mismatch
        val attackerKey = generateTestEd25519PublicKey("attacker")
        val mitmVerifier = PinningHostKeyVerifier("my.server.ts.net", 22, existingPin = savedPin)
        assertFalse(mitmVerifier.verify("my.server.ts.net", 22, attackerKey))
        assertTrue(mitmVerifier.outcome is PinningHostKeyVerifier.VerificationOutcome.Mismatch)
    }

    @Test
    fun `rejects unexpected hostname or port even with valid key`() {
        val key = generateTestEd25519PublicKey("host")
        val verifier = PinningHostKeyVerifier("expected.internal", 2222, existingPin = null)

        assertFalse(verifier.verify("other.internal", 2222, key))
        assertTrue(verifier.outcome is PinningHostKeyVerifier.VerificationOutcome.VerificationError)
    }
}
