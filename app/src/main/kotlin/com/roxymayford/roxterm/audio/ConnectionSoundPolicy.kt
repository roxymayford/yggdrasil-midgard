package com.roxymayford.roxterm.audio

import com.roxymayford.roxterm.domain.model.ConnectionState

/**
 * Penilai transisi status koneksi SSH murni untuk memicu efek suara konektivitas tanpa spaming backoff.
 */
object ConnectionSoundPolicy {

    /**
     * Memetakan transisi [prev] -> [next] ke [SfxId] yang tepat, atau `null` bila tidak perlu berbunyi.
     * Emisi awal (`prev == null`) dan emisi ulang status setara selalu diabaikan.
     */
    fun detect(prev: ConnectionState?, next: ConnectionState): SfxId? {
        if (prev == null) return null
        return when (next) {
            is ConnectionState.Connected -> {
                if (prev !is ConnectionState.Connected) SfxId.CONNECTED else null
            }
            is ConnectionState.Reconnecting -> {
                if (prev is ConnectionState.Connected && next.attempt == 1) {
                    SfxId.RECONNECTING
                } else {
                    null
                }
            }
            is ConnectionState.Disconnected,
            is ConnectionState.Failed -> {
                when (prev) {
                    is ConnectionState.Connected,
                    is ConnectionState.Connecting,
                    is ConnectionState.Reconnecting -> SfxId.DISCONNECTED
                    else -> null
                }
            }
            is ConnectionState.Connecting,
            is ConnectionState.AwaitingHostKeyTrust,
            is ConnectionState.HostKeyMismatch -> null
        }
    }
}
