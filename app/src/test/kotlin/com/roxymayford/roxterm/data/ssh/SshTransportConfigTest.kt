package com.roxymayford.roxterm.data.ssh

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

/**
 * Pengujian konfigurasi cipher/MAC stabil SSHJ dan pemformatan error transport IO.
 */
class SshTransportConfigTest {

    @Test
    fun `buildStableSshConfig prefers AES-CTR and HMAC-SHA2 without AEAD or ETM algorithms`() {
        val config = SshConnectionManager.buildStableSshConfig()
        val cipherNames = config.getCipherFactories().map { it.name.lowercase() }
        val macNames = config.getMACFactories().map { it.name.lowercase() }

        assertTrue(cipherNames.contains("aes128-ctr") || cipherNames.contains("aes256-ctr"))
        assertFalse(cipherNames.any { it.contains("chacha20") || it.contains("gcm") })
        assertTrue(macNames.contains("hmac-sha2-256"))
        assertFalse(macNames.any { it.contains("-etm") })
    }

    @Test
    fun `formatTransportIoError maps broken transport EOF to clear dash-free Indonesian text`() {
        val msg = SshConnectionManager.formatTransportIoError(
            IOException("Broken transport; encountered EOF"),
            "fallback"
        )
        assertTrue(msg.contains("Koneksi SSH terputus"))
        assertFalse(msg.contains("—"))
        assertFalse(msg.contains(" - "))

        val passthrough = SshConnectionManager.formatTransportIoError(
            IOException("Permission denied"),
            "fallback"
        )
        assertTrue(passthrough == "Permission denied")
    }
}
