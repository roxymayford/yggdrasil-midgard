package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * Pin kunci host SSH berdasarkan mekanisme Strict Trust-On-First-Use (TOFU).
 */
@Serializable
@Immutable
data class HostKeyPin(
    val host: String,
    val port: Int = 22,
    val algorithm: String,
    val sha256Fingerprint: String,
    val publicKeyBlobBase64: String,
    val firstSeenEpochMs: Long
)

/**
 * Informasi detail ketika kunci publik server berbeda dari pin tersimpan (potensi MITM).
 */
@Immutable
data class HostKeyMismatchInfo(
    val host: String,
    val port: Int,
    val expectedFingerprint: String,
    val actualFingerprint: String,
    val actualAlgorithm: String
)
