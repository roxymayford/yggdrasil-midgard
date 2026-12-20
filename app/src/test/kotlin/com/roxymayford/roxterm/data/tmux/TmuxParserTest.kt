package com.roxymayford.roxterm.data.tmux

import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.CharacterSkin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TmuxParserTest {

    @Test
    fun `parses valid multi-session pane output and groups active panes`() {
        val raw = listOf(
            "agy-1\t2\t1\t1700000100\tzsh\t0\t0\t0",
            "agy-1\t2\t1\t1700000105\tclaude\t0\t0\t1",
            "agy-2\t1\t0\t1700000050\tpython3\t0\t0\t1"
        ).joinToString("\n")

        val rows = TmuxParser.parsePaneRows(raw)
        assertEquals(3, rows.size)

        val sessions = TmuxParser.groupToSessions(rows)
        assertEquals(2, sessions.size)

        assertEquals("agy-1", sessions[0].sessionName)
        assertEquals(2, sessions[0].windowCount)
        assertEquals(1, sessions[0].attachedClients)
        assertEquals("claude", sessions[0].currentCommand)
        assertEquals(CharacterSkin.DEVIL, sessions[0].assignedSkin)

        assertEquals("agy-2", sessions[1].sessionName)
        assertEquals("python3", sessions[1].currentCommand)
        assertEquals(CharacterSkin.ENGINEER, sessions[1].assignedSkin)
    }

    @Test
    fun `handles blank lines, CRLF, and malformed rows without throwing`() {
        val raw = "\r\n\r\nmalformed-short-row\t1\r\n  \t2\t0\t10\tbash\r\nagy-3\t1\t0\t1700000200\tclaude\t1\t137\t1\r\n"

        val rows = TmuxParser.parsePaneRows(raw)
        assertEquals(1, rows.size)

        val sessions = TmuxParser.groupToSessions(rows)
        assertEquals(1, sessions.size)
        assertEquals("agy-3", sessions[0].sessionName)
        assertEquals(AgentStatus.ERROR, sessions[0].status)
    }

    @Test
    fun `detects no-server messages cleanly`() {
        assertTrue(TmuxParser.isNoSessionsMessage("Exit 1: no server running on /tmp/tmux-1000/default"))
        assertTrue(TmuxParser.isNoSessionsMessage("failed to connect to server: Connection refused"))
        assertFalse(TmuxParser.isNoSessionsMessage("Exit 127: tmux: command not found"))
    }

    @Test
    fun `prefers active pane inside active window when session has multiple windows`() {
        val raw = listOf(
            "agy-1\t2\t1\t1700000100\tbash\t0\t0\t1\t0",
            "agy-1\t2\t1\t1700000105\tagy\t0\t0\t1\t1"
        ).joinToString("\n")

        val rows = TmuxParser.parsePaneRows(raw)
        assertEquals(2, rows.size)
        val sessions = TmuxParser.groupToSessions(rows)
        assertEquals(1, sessions.size)
        assertEquals("agy", sessions[0].currentCommand)
    }

    @Test
    fun `parses 10th column pane_current_path cleanly when present`() {
        val raw = "anelinda-prod\t1\t0\t1700000300\tbash\t0\t0\t1\t1\t/opt/anelinda/deploy"
        val rows = TmuxParser.parsePaneRows(raw)
        assertEquals(1, rows.size)
        assertEquals("/opt/anelinda/deploy", rows[0].currentPath)

        val sessions = TmuxParser.groupToSessions(rows)
        assertEquals(1, sessions.size)
        assertEquals("/opt/anelinda/deploy", sessions[0].currentPath)
    }
}
