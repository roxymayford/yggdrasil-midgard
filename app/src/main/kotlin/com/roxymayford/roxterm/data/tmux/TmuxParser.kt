package com.roxymayford.roxterm.data.tmux

import com.roxymayford.roxterm.domain.model.AgentSession
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.CharacterSkin

/**
 * Representasi mentah satu baris pane dari perintah `tmux list-panes -a -F ...`.
 */
data class ParsedTmuxPaneRow(
    val sessionName: String,
    val windowCount: Int,
    val attachedClients: Int,
    val lastActivityEpochSeconds: Long,
    val currentCommand: String,
    val isPaneDead: Boolean,
    val paneDeadStatus: Int?,
    val isPaneActive: Boolean,
    val isWindowActive: Boolean = true,
    val currentPath: String = ""
)

/**
 * Parser deterministik output terstruktur `tmux` tanpa bergantung pada format teks bebas.
 */
object TmuxParser {

    /**
     * Mem-parse output tab-separated dari `tmux list-panes -a`.
     * Format kolom: session_name \t session_windows \t session_attached \t session_activity \t pane_current_command \t pane_dead \t pane_dead_status \t pane_active
     */
    fun parsePaneRows(rawOutput: String): List<ParsedTmuxPaneRow> {
        if (rawOutput.isBlank()) return emptyList()
        val rows = mutableListOf<ParsedTmuxPaneRow>()

        rawOutput.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd('\r')
            if (line.isBlank()) return@forEach

            val parts = line.split('\t')
            if (parts.size < 5) return@forEach

            val sessionName = parts[0].trim()
            if (sessionName.isEmpty()) return@forEach

            val windowCount = parts[1].trim().toIntOrNull()?.coerceAtLeast(1) ?: 1
            val attachedClients = parts[2].trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
            val activitySeconds = parts[3].trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val currentCommand = parts[4].trim().ifEmpty { "sh" }
            val isPaneDead = parts.getOrNull(5)?.trim() == "1"
            val deadStatus = parts.getOrNull(6)?.trim()?.toIntOrNull()
            val isPaneActive = parts.getOrNull(7)?.trim() == "1"
            val isWindowActive = parts.getOrNull(8)?.trim()?.let { it == "1" } ?: true
            val currentPath = parts.getOrNull(9)?.trim().orEmpty()

            rows += ParsedTmuxPaneRow(
                sessionName = sessionName,
                windowCount = windowCount,
                attachedClients = attachedClients,
                lastActivityEpochSeconds = activitySeconds,
                currentCommand = currentCommand,
                isPaneDead = isPaneDead,
                paneDeadStatus = deadStatus,
                isPaneActive = isPaneActive,
                isWindowActive = isWindowActive,
                currentPath = currentPath
            )
        }
        return rows
    }

    /**
     * Mengelompokkan baris pane menjadi satu daftar [AgentSession] unik per sesi tmux.
     */
    fun groupToSessions(paneRows: List<ParsedTmuxPaneRow>): List<AgentSession> {
        if (paneRows.isEmpty()) return emptyList()

        return paneRows
            .groupBy { it.sessionName }
            .entries
            .mapIndexed { index, (sessionName, sessionPanes) ->
                val representative = selectRepresentativePane(sessionPanes)
                val initialStatus = if (representative.isPaneDead && (representative.paneDeadStatus ?: 0) != 0) {
                    AgentStatus.ERROR
                } else {
                    AgentStatus.IDLE
                }
                AgentSession(
                    sessionName = sessionName,
                    windowCount = representative.windowCount,
                    attachedClients = representative.attachedClients,
                    lastActivityEpochSeconds = representative.lastActivityEpochSeconds,
                    currentCommand = representative.currentCommand,
                    status = initialStatus,
                    lastLineSnippet = "",
                    assignedSkin = assignSkinForIndex(index),
                    currentPath = representative.currentPath
                )
            }
    }

    /**
     * Memilih pane aktif pada jendela aktif untuk merepresentasikan satu sesi tmux.
     */
    fun selectRepresentativePane(sessionPanes: List<ParsedTmuxPaneRow>): ParsedTmuxPaneRow {
        return sessionPanes.firstOrNull { it.isWindowActive && it.isPaneActive }
            ?: sessionPanes.firstOrNull { it.isWindowActive }
            ?: sessionPanes.firstOrNull { it.isPaneActive }
            ?: sessionPanes.first()
    }

    /**
     * Memeriksa apakah output stderr/stdout dari `tmux` berarti server tmux memang belum memiliki sesi aktif.
     */
    fun isNoSessionsMessage(message: String): Boolean {
        val lower = message.lowercase()
        return lower.contains("no server running") ||
            lower.contains("no sessions") ||
            lower.contains("failed to connect to server") ||
            lower.contains("no current target")
    }

    private fun assignSkinForIndex(index: Int): CharacterSkin {
        val skins = CharacterSkin.entries
        return skins[index % skins.size]
    }
}
