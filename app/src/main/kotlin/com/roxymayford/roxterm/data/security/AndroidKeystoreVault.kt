package com.roxymayford.roxterm.data.security

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.SshKeyIdentity
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.VaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Abstraksi AEAD agar vault produksi (Tink + Android Keystore) dan unit test JVM berbagi jalur yang sama.
 */
interface VaultCipher {
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray

    fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray
}

/**
 * Abstraksi penyimpanan biner terenkripsi di disk/memori untuk ketahanan tulis atomik.
 */
interface VaultStorage {
    fun readBytes(): ByteArray?

    fun writeBytes(bytes: ByteArray)
}

/**
 * Implementasi [VaultCipher] produksi memakai Google Tink AES-256-GCM berakar pada Android Keystore.
 */
class TinkAndroidVaultCipher(context: Context) : VaultCipher {

    private val aead: Aead by lazy {
        AeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(context.applicationContext, KEYSET_NAME, PREF_FILE_NAME)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        return aead.encrypt(plaintext, associatedData)
    }

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray {
        return aead.decrypt(ciphertext, associatedData)
    }

    private companion object {
        const val KEYSET_NAME = "roxterm_vault_keyset"
        const val PREF_FILE_NAME = "roxterm_vault_keyset_prefs"
        const val MASTER_KEY_URI = "android-keystore://roxterm_master_key"
    }
}

/**
 * Penyimpanan berkas atomik (tulis ke file sementara lalu `renameTo`) pada direktori privat aplikasi.
 */
class FileVaultStorage(private val targetFile: File) : VaultStorage {
    override fun readBytes(): ByteArray? {
        if (!targetFile.exists()) return null
        return targetFile.readBytes()
    }

    override fun writeBytes(bytes: ByteArray) {
        val parent = targetFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmpFile = File(parent, "${targetFile.name}.tmp")
        tmpFile.writeBytes(bytes)
        if (!tmpFile.renameTo(targetFile)) {
            targetFile.writeBytes(bytes)
            tmpFile.delete()
        }
    }
}

/**
 * Vault terenkripsi untuk profil SSH, kunci privat Ed25519, dan host key pin TOFU.
 */
class AndroidKeystoreVault internal constructor(
    private val cipher: VaultCipher,
    private val storage: VaultStorage,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) : VaultRepository {

    constructor(
        context: Context,
        dispatchers: AppDispatchers = DefaultAppDispatchers
    ) : this(
        cipher = TinkAndroidVaultCipher(context.applicationContext),
        storage = FileVaultStorage(File(context.applicationContext.filesDir, "vault/roxterm_vault.bin")),
        dispatchers = dispatchers
    )

    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    private data class StoredPrivateKeyEntry(
        val alias: String,
        val algorithm: String,
        val openSshPublicKey: String,
        val sha256Fingerprint: String,
        val createdAtEpochMs: Long,
        val privateKeyPem: String
    ) {
        fun toIdentity(): SshKeyIdentity = SshKeyIdentity(
            alias = alias,
            algorithm = algorithm,
            openSshPublicKey = openSshPublicKey,
            sha256Fingerprint = sha256Fingerprint,
            createdAtEpochMs = createdAtEpochMs
        )
    }

    @Serializable
    private data class StoredVaultState(
        val defaultProfile: SshProfile? = null,
        val keys: Map<String, StoredPrivateKeyEntry> = emptyMap(),
        val hostKeyPins: Map<String, HostKeyPin> = emptyMap()
    )

    override suspend fun loadDefaultProfile(): SshProfile? = withVaultRead { state ->
        state.defaultProfile
    }

    override suspend fun saveDefaultProfile(profile: SshProfile) {
        withVaultWrite { state ->
            state.copy(defaultProfile = profile)
        }
    }

    override suspend fun getKeyIdentity(alias: String): SshKeyIdentity? = withVaultRead { state ->
        state.keys[alias]?.toIdentity()
    }

    override suspend fun generateOrLoadEd25519Key(alias: String, comment: String): SshKeyIdentity {
        return withContext(dispatchers.io) {
            mutex.withLock {
                val state = readStateLocked()
                val existing = state.keys[alias]
                if (existing != null) {
                    return@withLock existing.toIdentity()
                }
                val generated = SshKeyCodec.generateEd25519KeyPair(alias = alias, comment = comment)
                val entry = StoredPrivateKeyEntry(
                    alias = alias,
                    algorithm = generated.identity.algorithm,
                    openSshPublicKey = generated.identity.openSshPublicKey,
                    sha256Fingerprint = generated.identity.sha256Fingerprint,
                    createdAtEpochMs = generated.identity.createdAtEpochMs,
                    privateKeyPem = generated.privateKeyPem
                )
                val updated = state.copy(keys = state.keys + (alias to entry))
                writeStateLocked(updated)
                SafeLogger.i(TAG, "Generated Ed25519 key alias=$alias fp=${generated.identity.sha256Fingerprint}")
                generated.identity
            }
        }
    }

    override suspend fun importPrivateKeyPem(
        alias: String,
        privateKeyText: String,
        passphrase: String?
    ): SshKeyIdentity {
        return withContext(dispatchers.io) {
            mutex.withLock {
                val state = readStateLocked()
                val imported = SshKeyCodec.inspectAndNormalizePrivateKey(
                    alias = alias,
                    privateKeyText = privateKeyText,
                    passphrase = passphrase
                )
                val entry = StoredPrivateKeyEntry(
                    alias = alias,
                    algorithm = imported.identity.algorithm,
                    openSshPublicKey = imported.identity.openSshPublicKey,
                    sha256Fingerprint = imported.identity.sha256Fingerprint,
                    createdAtEpochMs = imported.identity.createdAtEpochMs,
                    privateKeyPem = imported.privateKeyPem
                )
                val updated = state.copy(keys = state.keys + (alias to entry))
                writeStateLocked(updated)
                SafeLogger.i(TAG, "Imported SSH key alias=$alias fp=${imported.identity.sha256Fingerprint}")
                imported.identity
            }
        }
    }

    override suspend fun loadPrivateKeyText(alias: String): String? = withVaultRead { state ->
        state.keys[alias]?.privateKeyPem
    }

    override suspend fun deleteKey(alias: String) {
        withVaultWrite { state ->
            state.copy(keys = state.keys - alias)
        }
        SafeLogger.i(TAG, "Deleted SSH key alias=$alias")
    }

    override suspend fun getHostKeyPin(host: String, port: Int): HostKeyPin? = withVaultRead { state ->
        state.hostKeyPins[pinKey(host, port)]
    }

    override suspend fun saveHostKeyPin(pin: HostKeyPin) {
        withVaultWrite { state ->
            state.copy(hostKeyPins = state.hostKeyPins + (pinKey(pin.host, pin.port) to pin))
        }
        SafeLogger.i(TAG, "Pinned host key ${pin.host}:${pin.port} alg=${pin.algorithm} fp=${pin.sha256Fingerprint}")
    }

    override suspend fun deleteHostKeyPin(host: String, port: Int) {
        withVaultWrite { state ->
            state.copy(hostKeyPins = state.hostKeyPins - pinKey(host, port))
        }
        SafeLogger.i(TAG, "Removed host key pin ${host.trim().lowercase()}:$port")
    }

    private suspend fun <T> withVaultRead(block: (StoredVaultState) -> T): T {
        return withContext(dispatchers.io) {
            mutex.withLock {
                block(readStateLocked())
            }
        }
    }

    private suspend fun withVaultWrite(transform: (StoredVaultState) -> StoredVaultState) {
        withContext(dispatchers.io) {
            mutex.withLock {
                val current = readStateLocked()
                val next = transform(current)
                writeStateLocked(next)
            }
        }
    }

    private fun readStateLocked(): StoredVaultState {
        val raw = storage.readBytes() ?: return StoredVaultState()
        return try {
            val plaintext = cipher.decrypt(raw, VAULT_ASSOCIATED_DATA)
            json.decodeFromString<StoredVaultState>(plaintext.toString(Charsets.UTF_8))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLogger.e(TAG, "Failed to decrypt or decode encrypted vault", e)
            throw IllegalStateException("Gagal mendekripsi vault lokal; reset vault diperlukan.", e)
        }
    }

    private fun writeStateLocked(state: StoredVaultState) {
        val encoded = json.encodeToString(state).toByteArray(Charsets.UTF_8)
        val encrypted = cipher.encrypt(encoded, VAULT_ASSOCIATED_DATA)
        storage.writeBytes(encrypted)
    }

    private fun pinKey(host: String, port: Int): String = "${host.trim().lowercase()}:$port"

    private companion object {
        const val TAG = "AndroidKeystoreVault"
        val VAULT_ASSOCIATED_DATA = "roxterm-vault-v1".toByteArray(Charsets.UTF_8)
    }
}
