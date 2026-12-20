package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable

/**
 * Representasi satu agen/sesi `tmux` aktif atau terdaftar pada server target.
 */
@Immutable
data class AgentSession(
    val sessionName: String,
    val windowCount: Int,
    val attachedClients: Int,
    val lastActivityEpochSeconds: Long,
    val currentCommand: String,
    val status: AgentStatus,
    val lastLineSnippet: String,
    val assignedSkin: CharacterSkin = CharacterSkin.DEVIL,
    val currentPath: String = ""
)
