package com.roxymayford.roxterm.data.security

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import com.hierynomus.sshj.transport.cipher.BlockCiphers
import com.hierynomus.sshj.userauth.keyprovider.bcrypt.BCrypt
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.SshProfile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.transport.cipher.Cipher
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.util.io.pem.PemObject
import org.bouncycastle.util.io.pem.PemWriter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.StringWriter
import java.security.SecureRandom

class AndroidKeystoreVaultTest {

    private class InMemoryVaultStorage : VaultStorage {
        var bytes: ByteArray? = null
        override fun readBytes(): ByteArray? = bytes
        override fun writeBytes(bytes: ByteArray) {
            this.bytes = bytes
        }
    }

    private fun createTinkTestCipher(): VaultCipher {
        AeadConfig.register()
        val handle = KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM)
        val aead = handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        return object : VaultCipher {
            override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray =
                aead.encrypt(plaintext, associatedData)

            override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray =
                aead.decrypt(ciphertext, associatedData)
        }
    }

    private fun createTestDispatchers(dispatcher: CoroutineDispatcher): AppDispatchers {
        return object : AppDispatchers {
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val main: CoroutineDispatcher = dispatcher
        }
    }

    private fun generateEncryptedEd25519OpenSshPem(
        passphrase: String,
        comment: String = "encrypted@roxterm"
    ): Pair<String, String> {
        CryptoProviderInitializer.ensureInitialized()
        val generator = Ed25519KeyPairGenerator()
        generator.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val pair = generator.generateKeyPair()
        val privateParams = pair.private as Ed25519PrivateKeyParameters
        val publicParams = pair.public as Ed25519PublicKeyParameters
        val privBytes = privateParams.encoded
        val pubBytes = publicParams.encoded

        val salt = ByteArray(16) { (it + 1).toByte() }
        val rounds = 4
        val kdfOptions = Buffer.PlainBuffer()
            .putBytes(salt)
            .putUInt32(rounds.toLong())
            .compactData

        val pubBlob = Buffer.PlainBuffer()
            .putString("ssh-ed25519")
            .putBytes(pubBytes)
            .compactData

        val checkInt = 0x1A2B3C4DL
        val privatePlain = Buffer.PlainBuffer()
            .putUInt32(checkInt)
            .putUInt32(checkInt)
            .putString("ssh-ed25519")
            .putBytes(pubBytes)
            .putBytes(privBytes + pubBytes)
            .putString(comment)

        // OpenSSHKeyV1KeyFile mewajibkan ukuran bagian privat kelipatan 8 dan byte padding 1..N.
        val blockSize = 16
        val remainder = privatePlain.available() % blockSize
        val padLen = if (remainder == 0) 0 else blockSize - remainder
        for (i in 1..padLen) {
            privatePlain.putByte(i.toByte())
        }
        val privateSection = privatePlain.compactData

        val cipher = BlockCiphers.AES256CTR().create()
        val keySize = cipher.getBlockSize()
        val ivSize = cipher.getIVSize()
        val keyIv = ByteArray(keySize + ivSize)
        BCrypt().pbkdf(passphrase.toByteArray(Charsets.UTF_8), salt, rounds, keyIv)
        val key = keyIv.copyOfRange(0, keySize)
        val iv = keyIv.copyOfRange(keySize, keyIv.size)
        cipher.init(Cipher.Mode.Encrypt, key, iv)
        cipher.update(privateSection, 0, privateSection.size)

        val envelope = Buffer.PlainBuffer()
            .putRawBytes("openssh-key-v1\u0000".toByteArray(Charsets.US_ASCII))
            .putString("aes256-ctr")
            .putString("bcrypt")
            .putBytes(kdfOptions)
            .putUInt32(1L)
            .putBytes(pubBlob)
            .putBytes(privateSection)
            .compactData

        val pem = StringWriter().use { sw ->
            PemWriter(sw).use { pw ->
                pw.writeObject(PemObject("OPENSSH PRIVATE KEY", envelope))
            }
            sw.toString()
        }
        val expectedFingerprint = SshKeyCodec.computeSha256Fingerprint(pubBlob)
        return pem to expectedFingerprint
    }

    @Test
    fun `encrypts SSH profile, Ed25519 private key, and host key pin with Tink AEAD`() = runTest {
        val storage = InMemoryVaultStorage()
        val vault = AndroidKeystoreVault(
            cipher = createTinkTestCipher(),
            storage = storage,
            dispatchers = createTestDispatchers(StandardTestDispatcher(testScheduler))
        )

        val generated = vault.generateOrLoadEd25519Key(alias = "roxterm_ed25519", comment = "pixel@roxterm")
        assertEquals("ssh-ed25519", generated.algorithm)
        assertTrue(generated.openSshPublicKey.startsWith("ssh-ed25519 "))
        assertTrue(generated.sha256Fingerprint.startsWith("SHA256:"))

        // Memanggil ulang dengan alias yang sama bersifat idempoten
        val reloaded = vault.generateOrLoadEd25519Key(alias = "roxterm_ed25519")
        assertEquals(generated.openSshPublicKey, reloaded.openSshPublicKey)

        // Private key PEM hasil generasi harus valid dibaca sshj
        val pem = vault.loadPrivateKeyText("roxterm_ed25519")
        assertNotNull(pem)
        val pemText = pem ?: ""
        assertTrue(pemText.contains("BEGIN OPENSSH PRIVATE KEY"))
        assertTrue(SshKeyCodec.validateLoadable(pemText))

        // Profil dan HostKeyPin tersimpan
        val profile = SshProfile(host = "100.100.10.20", port = 2222, username = "roxy")
        vault.saveDefaultProfile(profile)
        assertEquals(profile, vault.loadDefaultProfile())

        val pin = HostKeyPin(
            host = "100.100.10.20",
            port = 2222,
            algorithm = "ssh-ed25519",
            sha256Fingerprint = "SHA256:TestPin123",
            publicKeyBlobBase64 = "AAAA",
            firstSeenEpochMs = 1_700_000_000_000L
        )
        vault.saveHostKeyPin(pin)
        assertEquals(pin, vault.getHostKeyPin("100.100.10.20", 2222))

        // Payload mentah di storage tidak boleh mengandung plaintext
        val rawText = (storage.bytes ?: ByteArray(0)).toString(Charsets.ISO_8859_1)
        assertFalse(rawText.contains("BEGIN OPENSSH PRIVATE KEY"))
        assertFalse(rawText.contains("100.100.10.20"))

        vault.deleteHostKeyPin("100.100.10.20", 2222)
        assertNull(vault.getHostKeyPin("100.100.10.20", 2222))
    }

    @Test
    fun `SafeLogger redacts private keys and secrets cleanly`() {
        val unsafe = """
            auth error passphrase="super-secret-value" token=ghp_abc123
            -----BEGIN OPENSSH PRIVATE KEY-----
            b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQ==
            -----END OPENSSH PRIVATE KEY-----
        """.trimIndent()

        val redacted = SafeLogger.redact(unsafe)
        assertFalse(redacted.contains("super-secret-value"))
        assertFalse(redacted.contains("ghp_abc123"))
        assertFalse(redacted.contains("b3BlbnNzaC1rZXktdjE"))
        assertTrue(redacted.contains("[REDACTED_PRIVATE_KEY]"))
        assertTrue(redacted.contains("passphrase=[REDACTED]"))
        assertTrue(redacted.contains("token=[REDACTED]"))
    }

    @Test
    fun `imports passphrase-protected Ed25519 OpenSSH key and normalizes to reloadable OpenSSH PEM`() = runTest {
        val (encryptedPem, expectedFingerprint) = generateEncryptedEd25519OpenSshPem(
            passphrase = "test-passphrase-ed25519"
        )
        val storage = InMemoryVaultStorage()
        val vault = AndroidKeystoreVault(
            cipher = createTinkTestCipher(),
            storage = storage,
            dispatchers = createTestDispatchers(StandardTestDispatcher(testScheduler))
        )

        val imported = vault.importPrivateKeyPem(
            alias = "imported_ed25519",
            privateKeyText = encryptedPem,
            passphrase = "test-passphrase-ed25519"
        )
        assertEquals("ssh-ed25519", imported.algorithm)
        assertEquals(expectedFingerprint, imported.sha256Fingerprint)

        val normalizedPem = vault.loadPrivateKeyText("imported_ed25519")
        assertNotNull(normalizedPem)
        val normalizedText = normalizedPem ?: ""
        assertTrue(normalizedText.contains("BEGIN OPENSSH PRIVATE KEY"))
        assertTrue(SshKeyCodec.validateLoadable(normalizedText))

        // Passphrase salah harus gagal secara eksplisit saat dekripsi.
        assertThrows(Exception::class.java) {
            SshKeyCodec.inspectAndNormalizePrivateKey(
                alias = "bad_pass",
                privateKeyText = encryptedPem,
                passphrase = "wrong-passphrase"
            )
        }
    }
}
