package com.roxymayford.roxterm.ui.browser

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BrowserUrlNormalizerTest {

    @Test
    fun `normalizes bare port and port with path shortcuts to local targets`() {
        assertEquals(
            BrowserNavigationTarget.LocalTarget(remotePort = 3000, pathAndQuery = "/"),
            BrowserUrlNormalizer.normalizeInput("3000")
        )
        assertEquals(
            BrowserNavigationTarget.LocalTarget(remotePort = 8080, pathAndQuery = "/api?v=1"),
            BrowserUrlNormalizer.normalizeInput(":8080/api?v=1")
        )
        assertEquals(
            BrowserNavigationTarget.LocalTarget(remotePort = 5173, pathAndQuery = "/dashboard#top"),
            BrowserUrlNormalizer.normalizeInput("5173/dashboard#top")
        )
        assertEquals(
            BrowserNavigationTarget.LocalTarget(remotePort = 3000, pathAndQuery = "/?tab=2"),
            BrowserUrlNormalizer.normalizeInput(":3000?tab=2")
        )
    }

    @Test
    fun `normalizes explicit localhost loopback variants with default and custom ports`() {
        assertEquals(
            BrowserNavigationTarget.LocalTarget(remotePort = 5173, pathAndQuery = "/"),
            BrowserUrlNormalizer.normalizeInput("localhost:5173")
        )
        assertEquals(
            BrowserNavigationTarget.LocalTarget(remotePort = 8000, pathAndQuery = "/docs"),
            BrowserUrlNormalizer.normalizeInput("http://127.0.0.1:8000/docs")
        )
        assertEquals(
            BrowserNavigationTarget.LocalTarget(remotePort = 4000, pathAndQuery = "/"),
            BrowserUrlNormalizer.normalizeInput("http://[::1]:4000")
        )
        assertEquals(
            BrowserNavigationTarget.LocalTarget(remotePort = 8443, pathAndQuery = "/", useHttps = true),
            BrowserUrlNormalizer.normalizeInput("https://localhost:8443")
        )
        assertEquals(
            BrowserNavigationTarget.LocalTarget(remotePort = 80, pathAndQuery = "/"),
            BrowserUrlNormalizer.normalizeInput("http://localhost")
        )
        assertEquals(
            BrowserNavigationTarget.LocalTarget(remotePort = 443, pathAndQuery = "/", useHttps = true),
            BrowserUrlNormalizer.normalizeInput("https://localhost")
        )
    }

    @Test
    fun `routes external domains and prevents loopback spoofing`() {
        assertEquals(
            BrowserNavigationTarget.ExternalUrl("https://example.com/docs"),
            BrowserUrlNormalizer.normalizeInput("https://example.com/docs")
        )
        assertEquals(
            BrowserNavigationTarget.ExternalUrl("https://vite.dev"),
            BrowserUrlNormalizer.normalizeInput("vite.dev")
        )

        assertFalse(BrowserUrlNormalizer.isLoopbackUrl("http://localhost.evil.com:3000"))
        assertFalse(BrowserUrlNormalizer.isLoopbackUrl("http://user@localhost:3000"))
        assertFalse(BrowserUrlNormalizer.isLoopbackUrl("http://localhost@evil.com:3000"))
        assertNull(BrowserUrlNormalizer.extractLocalTarget("https://github.com/roxymayford"))
        assertTrue(BrowserUrlNormalizer.isLoopbackUrl("http://localhost:3000/app"))
        assertTrue(BrowserUrlNormalizer.isLoopbackUrl("http://127.0.0.1:8080"))
    }

    @Test
    fun `rejects invalid ports blank input and dangerous schemes`() {
        assertTrue(BrowserUrlNormalizer.normalizeInput("") is BrowserNavigationTarget.InvalidInput)
        assertTrue(BrowserUrlNormalizer.normalizeInput("0") is BrowserNavigationTarget.InvalidInput)
        assertTrue(BrowserUrlNormalizer.normalizeInput("65536") is BrowserNavigationTarget.InvalidInput)
        assertTrue(
            BrowserUrlNormalizer.normalizeInput("javascript:alert(1)") is BrowserNavigationTarget.InvalidInput
        )
        assertTrue(
            BrowserUrlNormalizer.normalizeInput("file:///etc/passwd") is BrowserNavigationTarget.InvalidInput
        )
        assertTrue(
            BrowserUrlNormalizer.normalizeInput("content://media/external/images/1")
                is BrowserNavigationTarget.InvalidInput
        )
    }

    @Test
    fun `buildLocalUrl and formatDisplayAddress map fallback local ports back to remote port`() {
        val localUrl = BrowserUrlNormalizer.buildLocalUrl(localPort = 49152, pathAndQuery = "api/health")
        assertEquals("http://localhost:49152/api/health", localUrl)

        assertEquals(
            "http://localhost:80/api/health",
            BrowserUrlNormalizer.formatDisplayAddress(
                actualUrl = localUrl,
                localPort = 49152,
                remotePort = 80
            )
        )
        assertEquals(
            "http://localhost:3000/home",
            BrowserUrlNormalizer.formatDisplayAddress(
                actualUrl = "http://localhost:3000/home",
                localPort = 3000,
                remotePort = 3000
            )
        )
    }
}
