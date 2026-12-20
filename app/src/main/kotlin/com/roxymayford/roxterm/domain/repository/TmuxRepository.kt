package com.roxymayford.roxterm.domain.repository

import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.AgentSession
import com.roxymayford.roxterm.domain.model.ProjectDirectory

/**
 * Kontrak klien kontrol `tmux` jarak jauh di atas saluran `exec` SSH.
 */
interface TmuxRepository {
    suspend fun listAgentSessions(): SshResult<List<AgentSession>>

    suspend fun discoverProjectDirectories(): SshResult<List<ProjectDirectory>>

    suspend fun createAgentSession(sessionName: String, workdir: String): SshResult<Unit>

    suspend fun sendKeys(sessionName: String, text: String, pressEnter: Boolean = true): SshResult<Unit>

    suspend fun capturePane(sessionName: String, lines: Int = 80): SshResult<String>

    suspend fun killSession(sessionName: String): SshResult<Unit>
}
