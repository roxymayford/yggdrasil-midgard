package com.roxymayford.roxterm.domain.model

import com.roxymayford.roxterm.core.text.OutboxSanitizer
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper

/**
 * Pembentuk teks instruksi Outbox yang disisipkan ke prompt `tmux` agen tanpa mengeksekusi Enter otomatis.
 * Mengganti placeholder `{outbox_dir}` dan `{agent}` secara ketat sambil menyaring karakter kontrol/newline/BiDi.
 */
object OutboxInstructionBuilder {

    const val DEFAULT_TEMPLATE: String =
        "Simpan berkas hasil kerja yang perlu saya unduh ke {outbox_dir} (khusus agen {agent})."

    const val MAX_TEMPLATE_LENGTH: Int = 500

    /**
     * Menghasilkan direktori Outbox khusus agen (`~/roxterm-outbox/<agent>/`) dengan validasi nama sesi ketat.
     */
    fun resolveOutboxDirForAgent(agentSession: String): String {
        val validAgent = ShellQuoteEscaper.validateSafeInboxAgentName(agentSession)
        return "~/${OutboxPolicy.OUTBOX_DIR_NAME}/$validAgent/"
    }

    /**
     * Membersihkan template instruksi Outbox dari karakter kontrol ASCII/BiDi dan `\r`/`\n`
     * agar penyisipan ke prompt `tmux` tidak pernah memecah baris atau memicu eksekusi tak terduga.
     */
    fun sanitizeTemplate(rawTemplate: String?): String {
        val source = rawTemplate?.takeIf { it.isNotBlank() } ?: DEFAULT_TEMPLATE
        val noBidi = stripBidiChars(source.take(MAX_TEMPLATE_LENGTH))
        return ShellQuoteEscaper.sanitizeTmuxLiteralPayload(
            noBidi,
            maxLength = MAX_TEMPLATE_LENGTH
        ).ifBlank { DEFAULT_TEMPLATE }
    }

    /**
     * Merender payload literal siap sisip untuk agen [agentSession] dengan mengganti
     * `{outbox_dir}` dan `{agent}`, lalu membersihkan seluruh karakter kontrol dan BiDi.
     */
    fun buildInstructionPayload(
        agentSession: String,
        customTemplate: String? = null
    ): String {
        val validAgent = ShellQuoteEscaper.validateSafeInboxAgentName(agentSession)
        val outboxDir = resolveOutboxDirForAgent(validAgent)
        val cleanTemplate = sanitizeTemplate(customTemplate)
        val rendered = cleanTemplate
            .replace("{outbox_dir}", outboxDir)
            .replace("{agent}", validAgent)
        return ShellQuoteEscaper.sanitizeTmuxLiteralPayload(stripBidiChars(rendered))
    }

    private fun stripBidiChars(raw: String): String {
        return buildString(raw.length) {
            for (ch in raw) {
                if (!OutboxSanitizer.isBidiControlChar(ch)) {
                    append(ch)
                }
            }
        }
    }
}
