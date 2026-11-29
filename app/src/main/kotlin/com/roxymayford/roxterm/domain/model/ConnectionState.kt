package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable

/**
 * Mesin status koneksi SSH tingkat aplikasi yang dikonsumsi oleh lapisan UI.
 */
@Immutable
sealed interface ConnectionState {
    data object Disconnected : ConnectionState

    data class Connecting(val hostLabel: String) : ConnectionState

    data class AwaitingHostKeyTrust(val pendingPin: HostKeyPin) : ConnectionState

    data class HostKeyMismatch(val info: HostKeyMismatchInfo) : ConnectionState

    data class Connected(
        val hostLabel: String,
        val serverLatencyMs: Long? = null
    ) : ConnectionState

    data class Reconnecting(
        val hostLabel: String,
        val attempt: Int
    ) : ConnectionState

    data class Failed(val reason: String) : ConnectionState
}
