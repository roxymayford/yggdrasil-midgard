package com.roxymayford.roxterm.ui.navigation

import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Definisi rute navigasi Compose Navigation untuk seluruh layar RoxTerm
 * sesuai `ARCHITECTURE.md` dan `DESIGN.md`.
 */
object RoxRoutes {
    const val GATE = "gate"
    const val MIDGARD_HOME = "midgard_home"
    const val MIDGARD_NOTEBOOK_ARG_ID = "notebookId"
    const val MIDGARD_NOTEBOOK_PATTERN = "midgard_notebook/{$MIDGARD_NOTEBOOK_ARG_ID}"
    const val WORLD = "world"
    const val TERMINAL_ARG_SESSION = "sessionName"
    const val TERMINAL_PATTERN = "terminal/{$TERMINAL_ARG_SESSION}"
    const val SETTINGS = "settings"
    const val SETTINGS_HUB = "settings_hub"
    const val SANDBOX = "sandbox"
    const val BROWSER = "browser"
    const val YGGDRASIL = "yggdrasil"

    const val TRANSITION_DURATION_MS = 200

    /**
     * Membangun rute layar terminal setelah memvalidasi ketat nama sesi agar bebas metakarakter shell
     * dan aman disisipkan ke path Navigation.
     */
    fun terminalRoute(sessionName: String): String {
        val validated = ShellQuoteEscaper.validateSessionName(sessionName)
        val encoded = URLEncoder.encode(validated, StandardCharsets.UTF_8.name())
        return "terminal/$encoded"
    }

    /**
     * Menguraikan dan memvalidasi kembali argumen `sessionName` dari rute terminal.
     * Mengembalikan `null` bila nilai kosong, rusak, atau tidak lolos aturan [ShellQuoteEscaper].
     */
    fun parseTerminalSessionName(rawSessionArg: String?): String? {
        if (rawSessionArg.isNullOrBlank()) {
            return null
        }
        val decoded = try {
            URLDecoder.decode(rawSessionArg, StandardCharsets.UTF_8.name())
        } catch (_: IllegalArgumentException) {
            return null
        }
        return try {
            ShellQuoteEscaper.validateSessionName(decoded)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private val NOTEBOOK_ID_REGEX = Regex("""^[A-Za-z0-9_-]{1,64}$""")

    /**
     * Membangun rute editor notebook Midgard setelah memvalidasi ID agar bebas traversal path.
     */
    fun midgardNotebookRoute(notebookId: String): String {
        val trimmed = notebookId.trim()
        require(NOTEBOOK_ID_REGEX.matches(trimmed)) {
            "Unsafe Midgard notebook id"
        }
        return "midgard_notebook/$trimmed"
    }

    /**
     * Memvalidasi argumen ID notebook Midgard dari Navigation back stack.
     */
    fun parseMidgardNotebookId(rawArg: String?): String? {
        if (rawArg.isNullOrBlank()) return null
        val trimmed = rawArg.trim()
        return if (NOTEBOOK_ID_REGEX.matches(trimmed)) trimmed else null
    }

    /**
     * Menentukan rute awal saat aplikasi dibuka: selalu masuk ke layar **Bifröst Gate** (`GATE`)
     * agar pengguna memilih masuk ke dunia SSH **Yggdrasil** (`SETTINGS`) atau notebook offline
     * **Midgard** (`MIDGARD_HOME`).
     */
    @Suppress("UNUSED_PARAMETER")
    fun resolveStartDestination(hasConfiguredSshProfile: Boolean): String {
        return GATE
    }
}
