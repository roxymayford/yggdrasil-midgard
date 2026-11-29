package com.roxymayford.roxterm.data.ssh

import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.data.security.SshKeyCodec
import com.roxymayford.roxterm.domain.model.HostKeyMismatchInfo
import com.roxymayford.roxterm.domain.model.HostKeyPin
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import java.security.MessageDigest
import java.security.PublicKey
import java.util.Base64

/**
 * Verifikator kunci host Strict TOFU (Trust On First Use).
 * Kunci host baru TIDAK pernah diterima otomatis dan kunci yang berubah akan langsung memutus jabat tangan.
 */
class PinningHostKeyVerifier(
    private val expectedHost: String,
    private val expectedPort: Int,
    private val existingPin: HostKeyPin?,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) : HostKeyVerifier {

    sealed interface VerificationOutcome {
        data object NotInvoked : VerificationOutcome
        data object Verified : VerificationOutcome
        data class UntrustedNewKey(val pendingPin: HostKeyPin) : VerificationOutcome
        data class Mismatch(val info: HostKeyMismatchInfo) : VerificationOutcome
        data class VerificationError(val reason: String) : VerificationOutcome
    }

    @Volatile
    var outcome: VerificationOutcome = VerificationOutcome.NotInvoked
        private set

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        if (!hostname.equals(expectedHost, ignoreCase = true) || port != expectedPort) {
            outcome = VerificationOutcome.VerificationError(
                "Host tujuan tidak cocok ($hostname:$port vs $expectedHost:$expectedPort)"
            )
            return false
        }

        return try {
            val liveWireBytes = SshKeyCodec.encodePublicKeyWire(key)
            val algorithm = KeyType.fromKey(key).toString()
            val liveFingerprint = SshKeyCodec.computeSha256Fingerprint(liveWireBytes)
            val liveBlobBase64 = Base64.getEncoder().encodeToString(liveWireBytes)

            val pin = existingPin
            if (pin == null) {
                outcome = VerificationOutcome.UntrustedNewKey(
                    HostKeyPin(
                        host = expectedHost.trim(),
                        port = expectedPort,
                        algorithm = algorithm,
                        sha256Fingerprint = liveFingerprint,
                        publicKeyBlobBase64 = liveBlobBase64,
                        firstSeenEpochMs = nowProvider()
                    )
                )
                SafeLogger.i(TAG, "New host key observed (unpinned) for $expectedHost:$expectedPort fp=$liveFingerprint")
                false
            } else {
                val pinnedBytes = Base64.getDecoder().decode(pin.publicKeyBlobBase64)
                val sameBlob = MessageDigest.isEqual(pinnedBytes, liveWireBytes)
                val sameAlg = pin.algorithm == algorithm
                if (sameBlob && sameAlg) {
                    outcome = VerificationOutcome.Verified
                    true
                } else {
                    val info = HostKeyMismatchInfo(
                        host = expectedHost,
                        port = expectedPort,
                        expectedFingerprint = pin.sha256Fingerprint,
                        actualFingerprint = liveFingerprint,
                        actualAlgorithm = algorithm
                    )
                    outcome = VerificationOutcome.Mismatch(info)
                    SafeLogger.w(
                        TAG,
                        "Host key mismatch for $expectedHost:$expectedPort expected=${pin.sha256Fingerprint} actual=$liveFingerprint"
                    )
                    false
                }
            }
        } catch (e: Exception) {
            outcome = VerificationOutcome.VerificationError(
                e.message ?: "Gagal memeriksa kunci publik server."
            )
            SafeLogger.e(TAG, "Error verifying host key", e)
            false
        }
    }

    override fun findExistingAlgorithms(hostname: String, port: Int): MutableList<String> {
        val pin = existingPin
        return if (pin != null && hostname.equals(expectedHost, ignoreCase = true) && port == expectedPort) {
            mutableListOf(pin.algorithm)
        } else {
            mutableListOf()
        }
    }

    private companion object {
        const val TAG = "PinningHostKeyVerifier"
    }
}
