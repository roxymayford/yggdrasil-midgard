package com.roxymayford.roxterm.ui.browser

/**
 * Hasil penguraian alamat yang diketik di address bar browser atau tautan yang diklik di WebView.
 */
sealed interface BrowserNavigationTarget {
    data class LocalTarget(
        val remotePort: Int,
        val pathAndQuery: String,
        val useHttps: Boolean = false
    ) : BrowserNavigationTarget

    data class ExternalUrl(val url: String) : BrowserNavigationTarget

    data class InvalidInput(val reason: String) : BrowserNavigationTarget
}

/**
 * Utilitas murni bebas-Android untuk menormalkan input port/URL localhost,
 * menyaring skema berbahaya, dan mendeteksi apakah URL merupakan target loopback (`localhost`/`127.0.0.1`/`::1`).
 */
object BrowserUrlNormalizer {

    private val FORBIDDEN_SCHEMES = listOf(
        "javascript:",
        "file:",
        "content:",
        "data:",
        "intent:",
        "about:"
    )

    private val PORT_SHORTCUT_REGEX = Regex("""^:?(\d{1,5})([/?#].*)?$""")

    private val LOOPBACK_INPUT_REGEX = Regex(
        """^(https?://)?(localhost|127\.0\.0\.1|\[::1\])(?::(\d{1,5}))?([/?#].*)?$""",
        RegexOption.IGNORE_CASE
    )

    private val LOOPBACK_URL_REGEX = Regex(
        """^(https?)://(localhost|127\.0\.0\.1|\[::1\])(?::(\d{1,5}))?([/?#].*)?$""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Mengubah input pengguna (mis. `"3000"`, `":5173/app"`, `"localhost:8080"`, atau URL eksternal)
     * menjadi [BrowserNavigationTarget].
     */
    fun normalizeInput(rawInput: String): BrowserNavigationTarget {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return BrowserNavigationTarget.InvalidInput("Masukkan port server atau URL localhost.")
        }

        val lower = trimmed.lowercase()
        if (FORBIDDEN_SCHEMES.any { lower.startsWith(it) }) {
            return BrowserNavigationTarget.InvalidInput("Skema URL tersebut tidak diizinkan.")
        }

        val portShortcut = PORT_SHORTCUT_REGEX.matchEntire(trimmed)
        if (portShortcut != null) {
            val port = portShortcut.groupValues[1].toIntOrNull()
            if (port == null || port !in 1..65535) {
                return BrowserNavigationTarget.InvalidInput("Port harus di antara 1 sampai 65535.")
            }
            val rawPath = portShortcut.groupValues[2]
            return BrowserNavigationTarget.LocalTarget(
                remotePort = port,
                pathAndQuery = normalizePath(rawPath),
                useHttps = false
            )
        }

        val loopbackMatch = LOOPBACK_INPUT_REGEX.matchEntire(trimmed)
        if (loopbackMatch != null) {
            val scheme = loopbackMatch.groupValues[1].lowercase()
            val useHttps = scheme == "https://"
            val explicitPortText = loopbackMatch.groupValues[3]
            val port = if (explicitPortText.isEmpty()) {
                if (useHttps) 443 else 80
            } else {
                explicitPortText.toIntOrNull()
            }
            if (port == null || port !in 1..65535) {
                return BrowserNavigationTarget.InvalidInput("Port harus di antara 1 sampai 65535.")
            }
            val rawPath = loopbackMatch.groupValues[4]
            return BrowserNavigationTarget.LocalTarget(
                remotePort = port,
                pathAndQuery = normalizePath(rawPath),
                useHttps = useHttps
            )
        }

        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return BrowserNavigationTarget.ExternalUrl(trimmed)
        }

        if ('.' in trimmed && ' ' !in trimmed) {
            return BrowserNavigationTarget.ExternalUrl("https://$trimmed")
        }

        return BrowserNavigationTarget.InvalidInput(
            "Format tidak dikenali. Contoh: 3000, :5173/app, atau localhost:8080"
        )
    }

    /**
     * Mengembalikan `true` bila [url] secara ketat menunjuk ke host loopback (`localhost`, `127.0.0.1`, atau `[::1]`)
     * dengan skema `http` atau `https`.
     */
    fun isLoopbackUrl(url: String): Boolean {
        return extractLocalTarget(url) != null
    }

    /**
     * Mengekstrak port dan path dari URL `http(s)://localhost...` / `127.0.0.1` / `[::1]`,
     * atau mengembalikan `null` bila URL mengarah ke host eksternal.
     */
    fun extractLocalTarget(url: String): BrowserNavigationTarget.LocalTarget? {
        val match = LOOPBACK_URL_REGEX.matchEntire(url.trim()) ?: return null
        val useHttps = match.groupValues[1].equals("https", ignoreCase = true)
        val portText = match.groupValues[3]
        val port = if (portText.isEmpty()) {
            if (useHttps) 443 else 80
        } else {
            portText.toIntOrNull() ?: return null
        }
        if (port !in 1..65535) return null
        return BrowserNavigationTarget.LocalTarget(
            remotePort = port,
            pathAndQuery = normalizePath(match.groupValues[4]),
            useHttps = useHttps
        )
    }

    /**
     * Membentuk URL loopback lengkap untuk dimuat di `WebView` (`http://localhost:<localPort>/...`).
     */
    fun buildLocalUrl(
        localPort: Int,
        pathAndQuery: String = "/",
        useHttps: Boolean = false
    ): String {
        val scheme = if (useHttps) "https" else "http"
        val cleanPath = normalizePath(pathAndQuery)
        return "$scheme://localhost:$localPort$cleanPath"
    }

    /**
     * Menampilkan URL di address bar dengan nomor [remotePort] agar tetap akrab bagi pengguna
     * meskipun port lokal harus memakai fallback port berbeda.
     */
    fun formatDisplayAddress(
        actualUrl: String,
        localPort: Int?,
        remotePort: Int
    ): String {
        val target = extractLocalTarget(actualUrl) ?: return actualUrl
        if (localPort == null || target.remotePort != localPort || localPort == remotePort) {
            return actualUrl
        }
        return buildLocalUrl(
            localPort = remotePort,
            pathAndQuery = target.pathAndQuery,
            useHttps = target.useHttps
        )
    }

    private fun normalizePath(rawPath: String): String {
        if (rawPath.isEmpty()) return "/"
        return when {
            rawPath.startsWith("/") -> rawPath
            rawPath.startsWith("?") || rawPath.startsWith("#") -> "/$rawPath"
            else -> "/$rawPath"
        }
    }
}
