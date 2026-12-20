package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable

/**
 * Metadata publik pasangan kunci SSH Ed25519 yang dikelola vault tanpa mengekspos private key.
 */
@Immutable
data class SshKeyIdentity(
    val alias: String,
    val algorithm: String,
    val openSshPublicKey: String,
    val sha256Fingerprint: String,
    val createdAtEpochMs: Long
)
