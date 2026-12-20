package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * Profil koneksi SSH yang disimpan aman tanpa menyimpan passphrase atau private key di dalamnya.
 */
@Serializable
@Immutable
data class SshProfile(
    val id: String = "default",
    val label: String = "Server Utama",
    val host: String,
    val port: Int = 22,
    val username: String,
    val keyAlias: String = "roxterm_ed25519"
) {
    init {
        require(port in 1..65535) { "Port SSH harus di antara 1 sampai 65535." }
    }
}
