package com.roxymayford.roxterm.domain.repository

import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.SshKeyIdentity
import com.roxymayford.roxterm.domain.model.SshProfile

/**
 * Kontrak penyimpanan terenkripsi untuk profil SSH, kunci privat Ed25519, dan host key pin TOFU.
 */
interface VaultRepository {
    suspend fun loadDefaultProfile(): SshProfile?

    suspend fun saveDefaultProfile(profile: SshProfile)

    suspend fun getKeyIdentity(alias: String): SshKeyIdentity?

    suspend fun generateOrLoadEd25519Key(alias: String, comment: String = "roxterm@android"): SshKeyIdentity

    suspend fun importPrivateKeyPem(alias: String, privateKeyText: String, passphrase: String? = null): SshKeyIdentity

    suspend fun loadPrivateKeyText(alias: String): String?

    suspend fun deleteKey(alias: String)

    suspend fun getHostKeyPin(host: String, port: Int): HostKeyPin?

    suspend fun saveHostKeyPin(pin: HostKeyPin)

    suspend fun deleteHostKeyPin(host: String, port: Int)
}
