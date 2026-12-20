package com.roxymayford.roxterm.data.security

import com.roxymayford.roxterm.domain.model.SshKeyIdentity
import net.i2p.crypto.eddsa.EdDSASecurityProvider
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.userauth.password.PasswordUtils
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.util.io.pem.PemObject
import org.bouncycastle.util.io.pem.PemWriter
import java.io.StringWriter
import java.security.KeyPair
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Security
import java.util.Base64

/**
 * Memastikan penyedia kriptografi BouncyCastle penuh & EdDSA terdaftar dengan benar
 * agar tidak tertimpa implementasi BC bawaan Android yang terpotong.
 */
object CryptoProviderInitializer {
    private val initLock = Any()

    @Volatile
    private var initialized = false

    fun ensureInitialized() {
        if (initialized) return
        synchronized(initLock) {
            if (initialized) return
            val existingBc = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME)
            if (existingBc == null || existingBc !is BouncyCastleProvider) {
                Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
                Security.insertProviderAt(BouncyCastleProvider(), 1)
            }
            if (Security.getProvider("EdDSA") == null) {
                Security.addProvider(EdDSASecurityProvider())
            }
            initialized = true
        }
    }
}

/**
 * Hasil generasi pasangan kunci SSH dalam format PEM OpenSSH + metadata identitas publik.
 */
data class GeneratedSshKeyPair(
    val identity: SshKeyIdentity,
    val privateKeyPem: String
)

/**
 * Encoder/decoder pasangan kunci SSH (Ed25519 generasi baru serta impor PEM).
 */
object SshKeyCodec {

    /**
     * Menghasilkan pasangan kunci Ed25519 baru dalam format `OPENSSH PRIVATE KEY` & string `authorized_keys`.
     */
    fun generateEd25519KeyPair(
        alias: String,
        comment: String = "roxterm@android",
        nowEpochMs: Long = System.currentTimeMillis()
    ): GeneratedSshKeyPair {
        CryptoProviderInitializer.ensureInitialized()

        val generator = Ed25519KeyPairGenerator()
        generator.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val pair = generator.generateKeyPair()
        val privateParams = pair.private as Ed25519PrivateKeyParameters
        val publicParams = pair.public as Ed25519PublicKeyParameters

        val privateWireBytes = OpenSSHPrivateKeyUtil.encodePrivateKey(privateParams)
        val publicWireBytes = OpenSSHPublicKeyUtil.encodePublicKey(publicParams)

        val privateKeyPem = writePem("OPENSSH PRIVATE KEY", privateWireBytes)
        val publicBlobBase64 = Base64.getEncoder().encodeToString(publicWireBytes)
        val sanitizedComment = comment.trim().ifEmpty { "roxterm@android" }
        val openSshPublicKey = "ssh-ed25519 $publicBlobBase64 $sanitizedComment"
        val fingerprint = computeSha256Fingerprint(publicWireBytes)

        val identity = SshKeyIdentity(
            alias = alias,
            algorithm = "ssh-ed25519",
            openSshPublicKey = openSshPublicKey,
            sha256Fingerprint = fingerprint,
            createdAtEpochMs = nowEpochMs
        )
        return GeneratedSshKeyPair(identity = identity, privateKeyPem = privateKeyPem)
    }

    /**
     * Memvalidasi kunci privat impor dan menormalkannya agar dapat dimuat vault tanpa passphrase tersimpan.
     */
    fun inspectAndNormalizePrivateKey(
        alias: String,
        privateKeyText: String,
        passphrase: String? = null,
        comment: String = "roxterm-imported",
        nowEpochMs: Long = System.currentTimeMillis()
    ): GeneratedSshKeyPair {
        CryptoProviderInitializer.ensureInitialized()
        val normalizedRaw = privateKeyText.trim()
        require(normalizedRaw.isNotEmpty()) { "Teks private key tidak boleh kosong." }

        val client = SSHClient()
        val finder = passphrase?.takeIf { it.isNotEmpty() }?.let {
            PasswordUtils.createOneOff(it.toCharArray())
        }
        val keyProvider = client.loadKeys(normalizedRaw, null, finder)
        val publicKey = keyProvider.public
            ?: error("Public key tidak dapat diekstrak dari private key impor.")

        val wireBytes = encodePublicKeyWire(publicKey)
        val algorithm = KeyType.fromKey(publicKey).toString()
        val publicBlobBase64 = Base64.getEncoder().encodeToString(wireBytes)
        val fingerprint = computeSha256Fingerprint(wireBytes)
        val openSshPublicKey = "$algorithm $publicBlobBase64 $comment"

        val storedPem = if (finder == null) {
            normalizedRaw + "\n"
        } else {
            val privateKey = keyProvider.private
                ?: error("Private key tidak dapat didekripsi dari kunci terenkripsi.")
            val pkcs8Bytes = privateKey.encoded
                ?: error("Format private key tidak mendukung ekspor internal PKCS#8.")
            val unencryptedPem = if (KeyType.fromKey(publicKey) == KeyType.ED25519) {
                val asymmetricKey = PrivateKeyFactory.createKey(pkcs8Bytes)
                val ed25519Params = asymmetricKey as? Ed25519PrivateKeyParameters
                    ?: error("Private key Ed25519 terdekripsi tidak valid untuk pengkodean ulang OpenSSH.")
                writePem("OPENSSH PRIVATE KEY", OpenSSHPrivateKeyUtil.encodePrivateKey(ed25519Params))
            } else {
                writePem("PRIVATE KEY", pkcs8Bytes)
            }
            // Pastikan hasil normalisasi dapat dibaca kembali oleh sshj tanpa passphrase.
            SSHClient().loadKeys(unencryptedPem, null, null)
            unencryptedPem
        }

        val identity = SshKeyIdentity(
            alias = alias,
            algorithm = algorithm,
            openSshPublicKey = openSshPublicKey,
            sha256Fingerprint = fingerprint,
            createdAtEpochMs = nowEpochMs
        )
        return GeneratedSshKeyPair(identity = identity, privateKeyPem = storedPem)
    }

    /**
     * Memuat objek [KeyPair] atau memvalidasi kunci lewat [SSHClient.loadKeys] dengan PEM tersimpan.
     */
    fun validateLoadable(privateKeyPem: String): Boolean {
        CryptoProviderInitializer.ensureInitialized()
        val provider = SSHClient().loadKeys(privateKeyPem, null, null)
        return provider.public != null && provider.private != null
    }

    /**
     * Mengubah [PublicKey] JCA menjadi wire bytes kanonik OpenSSH sesuai RFC SSH.
     */
    fun encodePublicKeyWire(publicKey: PublicKey): ByteArray {
        return Buffer.PlainBuffer().putPublicKey(publicKey).compactData
    }

    /**
     * Menghitung sidik jari standar OpenSSH `SHA256:<base64-tanpa-padding>`.
     */
    fun computeSha256Fingerprint(publicKeyWireBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyWireBytes)
        val b64 = Base64.getEncoder().withoutPadding().encodeToString(digest)
        return "SHA256:$b64"
    }

    private fun writePem(type: String, content: ByteArray): String {
        return StringWriter().use { sw ->
            PemWriter(sw).use { pw ->
                pw.writeObject(PemObject(type, content))
            }
            sw.toString()
        }
    }
}
