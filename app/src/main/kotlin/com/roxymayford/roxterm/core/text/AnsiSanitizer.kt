package com.roxymayford.roxterm.core.text

/**
 * Membersihkan kode pelarian ANSI/VT100, OSC, dan karakter kontrol dari output `tmux capture-pane`
 * agar aman dibaca oleh klasifikator status maupun teks gelembung dialog UI.
 */
object AnsiSanitizer {

    // Urutan OSC (mis. judul jendela xterm ESC ] ... BEL/ST)
    private val oscPattern = Regex("""\u001B\][^\u0007\u001B]*(?:\u0007|\u001B\\)""")

    // Urutan CSI (mis. warna SGR, posisi kursor ESC [ ... letter)
    private val csiPattern = Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]""")

    // Urutan ESC 2-byte sederhana (mis. ESC M, ESC =, ESC >)
    private val singleEscPattern = Regex("""\u001B[@-Z\\-_]""")

    // Karakter kontrol ASCII selain newline (\n) dan tab (\t)
    private val controlCharsPattern = Regex("""[\u0000-\u0008\u000B-\u000C\u000E-\u001F\u007F]""")

    /**
     * Menghapus seluruh escape sequence terminal dan merapikan spasi ujung tiap baris.
     */
    fun sanitize(raw: String): String {
        if (raw.isEmpty()) return ""
        val normalizedNewlines = raw.replace("\r\n", "\n").replace("\r", "\n")
        val stripped = normalizedNewlines
            .let { oscPattern.replace(it, "") }
            .let { csiPattern.replace(it, "") }
            .let { singleEscPattern.replace(it, "") }
            .let { controlCharsPattern.replace(it, "") }
            .replace('\t', ' ')

        return stripped
            .lineSequence()
            .map { it.trimEnd() }
            .joinToString("\n")
            .trimEnd('\n')
    }

    /**
     * Mengambil satu baris ringkasan pendek yang aman ditampilkan di HUD atau gelembung status,
     * melewati baris bingkai TUI/prompt kosong di bagian paling bawah bila ada baris konten bermakna di atasnya.
     */
    fun extractLastSnippet(sanitizedText: String, maxChars: Int = 80): String {
        val nonEmptyLines = sanitizedText
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (nonEmptyLines.isEmpty()) return ""

        val meaningfulLine = nonEmptyLines
            .lastOrNull { !AgentStatusClassifier.isTuiChromeLine(it) }
            ?: nonEmptyLines.last()

        return if (meaningfulLine.length <= maxChars) {
            meaningfulLine
        } else {
            meaningfulLine.take((maxChars - 3).coerceAtLeast(1)) + "..."
        }
    }
}
