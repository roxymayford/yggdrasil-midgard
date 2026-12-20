package com.roxymayford.roxterm.audio

import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.HostKeyMismatchInfo
import com.roxymayford.roxterm.domain.model.HostKeyPin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Pengujian unit deterministik untuk [ConnectionSoundPolicy] atas seluruh transisi [ConnectionState].
 */
class ConnectionSoundPolicyTest {

    private val pin = HostKeyPin(
        host = "100.64.0.1",
        port = 22,
        algorithm = "ssh-ed25519",
        sha256Fingerprint = "SHA256:test",
        publicKeyBlobBase64 = "AAAA",
        firstSeenEpochMs = 1L
    )

    private val mismatch = HostKeyMismatchInfo(
        host = "100.64.0.1",
        port = 22,
        expectedFingerprint = "SHA256:old",
        actualFingerprint = "SHA256:new",
        actualAlgorithm = "ssh-ed25519"
    )

    @Test
    fun `initial null previous state never triggers audio`() {
        assertNull(ConnectionSoundPolicy.detect(null, ConnectionState.Disconnected))
        assertNull(ConnectionSoundPolicy.detect(null, ConnectionState.Connected("u@h:22")))
        assertNull(ConnectionSoundPolicy.detect(null, ConnectionState.Reconnecting("u@h:22", 1)))
        assertNull(ConnectionSoundPolicy.detect(null, ConnectionState.Failed("err")))
    }

    @Test
    fun `transitions into Connected emit CONNECTED once and ignore same-state refreshes`() {
        val connected = ConnectionState.Connected("u@h:22", serverLatencyMs = 18L)
        assertEquals(
            SfxId.CONNECTED,
            ConnectionSoundPolicy.detect(ConnectionState.Connecting("u@h:22"), connected)
        )
        assertEquals(
            SfxId.CONNECTED,
            ConnectionSoundPolicy.detect(ConnectionState.Reconnecting("u@h:22", 2), connected)
        )
        assertEquals(
            SfxId.CONNECTED,
            ConnectionSoundPolicy.detect(ConnectionState.Disconnected, connected)
        )
        assertEquals(
            SfxId.CONNECTED,
            ConnectionSoundPolicy.detect(ConnectionState.AwaitingHostKeyTrust(pin), connected)
        )
        assertNull(
            ConnectionSoundPolicy.detect(
                ConnectionState.Connected("u@h:22", serverLatencyMs = 12L),
                connected
            )
        )
    }

    @Test
    fun `only first reconnect attempt from Connected emits RECONNECTING`() {
        val connected = ConnectionState.Connected("u@h:22")
        assertEquals(
            SfxId.RECONNECTING,
            ConnectionSoundPolicy.detect(connected, ConnectionState.Reconnecting("u@h:22", 1))
        )
        assertNull(
            ConnectionSoundPolicy.detect(connected, ConnectionState.Reconnecting("u@h:22", 2))
        )
        assertNull(
            ConnectionSoundPolicy.detect(
                ConnectionState.Reconnecting("u@h:22", 1),
                ConnectionState.Reconnecting("u@h:22", 2)
            )
        )
        assertNull(
            ConnectionSoundPolicy.detect(
                ConnectionState.Connecting("u@h:22"),
                ConnectionState.Reconnecting("u@h:22", 1)
            )
        )
    }

    @Test
    fun `dropping from active or pending connection into Disconnected or Failed emits DISCONNECTED`() {
        val activeStates = listOf(
            ConnectionState.Connected("u@h:22"),
            ConnectionState.Reconnecting("u@h:22", 1),
            ConnectionState.Connecting("u@h:22")
        )
        for (prev in activeStates) {
            assertEquals(SfxId.DISCONNECTED, ConnectionSoundPolicy.detect(prev, ConnectionState.Disconnected))
            assertEquals(SfxId.DISCONNECTED, ConnectionSoundPolicy.detect(prev, ConnectionState.Failed("lost")))
        }

        assertNull(ConnectionSoundPolicy.detect(ConnectionState.Disconnected, ConnectionState.Failed("bad")))
        assertNull(ConnectionSoundPolicy.detect(ConnectionState.Disconnected, ConnectionState.Connecting("u@h:22")))
        assertNull(ConnectionSoundPolicy.detect(ConnectionState.Connected("u@h:22"), ConnectionState.HostKeyMismatch(mismatch)))
        assertNull(ConnectionSoundPolicy.detect(ConnectionState.Connecting("u@h:22"), ConnectionState.AwaitingHostKeyTrust(pin)))
    }
}
