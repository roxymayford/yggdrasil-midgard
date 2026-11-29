package com.roxymayford.roxterm.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ShellQuoteEscaperTest {

    @Test
    fun `accepts valid tmux session identifiers`() {
        assertEquals("agy-1", ShellQuoteEscaper.validateSessionName("agy-1"))
        assertEquals("rox.agent_09", ShellQuoteEscaper.validateSessionName("rox.agent_09"))
    }

    @Test
    fun `rejects invalid or injection tmux session names`() {
        val badNames = listOf(
            "",
            "agy 1",
            "agy;rm -rf /",
            "agy\$(whoami)",
            "agy`id`",
            "../etc/passwd",
            "a".repeat(65)
        )
        badNames.forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) {
                ShellQuoteEscaper.validateSessionName(bad)
            }
        }
    }

    @Test
    fun `escapes embedded single quotes safely for POSIX shell`() {
        val raw = "echo 'hello' && $(whoami); `id`"
        val escaped = ShellQuoteEscaper.escapeSingleQuotes(raw)
        assertEquals("'echo '\\''hello'\\'' && \$(whoami); `id`'", escaped)
    }

    @Test
    fun `rejects NUL byte and path traversal in workdir`() {
        assertThrows(IllegalArgumentException::class.java) {
            ShellQuoteEscaper.escapeSingleQuotes("abc\u0000def")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ShellQuoteEscaper.validateWorkdir("~/projects/../../etc")
        }
        assertEquals("~/workspace/roxterm", ShellQuoteEscaper.validateWorkdir("~/workspace/roxterm"))
    }
}
