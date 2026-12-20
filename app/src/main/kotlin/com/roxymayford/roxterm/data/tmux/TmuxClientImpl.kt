package com.roxymayford.roxterm.data.tmux

import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.AgentStatusClassifier
import com.roxymayford.roxterm.core.text.AnsiSanitizer
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.AgentSession
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ProjectDirectory
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.domain.repository.TmuxRepository
import java.util.concurrent.ConcurrentHashMap

/**
 * Implementasi klien control-plane `tmux` di atas `SshRepository.execCommand`.
 */
class TmuxClientImpl(
    private val sshRepository: SshRepository
) : TmuxRepository {

    private data class CachedPaneObservation(
        val outputHash: Int,
        val status: AgentStatus,
        val snippet: String,
        val missedCaptures: Int = 0
    )

    private val paneObservations = ConcurrentHashMap<String, CachedPaneObservation>()

    override suspend fun listAgentSessions(): SshResult<List<AgentSession>> {
        val format = listOf(
            "#{session_name}",
            "#{session_windows}",
            "#{session_attached}",
            "#{session_activity}",
            "#{pane_current_command}",
            "#{pane_dead}",
            "#{pane_dead_status}",
            "#{pane_active}",
            "#{window_active}",
            "#{pane_current_path}"
        ).joinToString("\t")

        val cmd = "tmux list-panes -a -F ${ShellQuoteEscaper.escapeSingleQuotes(format)}"
        val rawResult = sshRepository.execCommand(cmd, timeoutSeconds = 8L)

        val paneRows = when (rawResult) {
            is SshResult.Success -> TmuxParser.parsePaneRows(rawResult.data)
            is SshResult.Failure.CommandRejected -> {
                if (TmuxParser.isNoSessionsMessage(rawResult.message)) {
                    paneObservations.clear()
                    return SshResult.Success(emptyList())
                }
                return rawResult
            }
            is SshResult.Failure -> return rawResult
        }

        val activeRowBySession = paneRows
            .groupBy { it.sessionName }
            .mapValues { (_, rows) -> TmuxParser.selectRepresentativePane(rows) }

        val grouped = TmuxParser.groupToSessions(paneRows).take(MAX_SESSIONS_ENRICHED)
        val liveNames = HashSet<String>(grouped.size)
        for (i in grouped.indices) {
            liveNames.add(grouped[i].sessionName)
        }
        paneObservations.keys.retainAll(liveNames)

        val sessions = grouped.map { session ->
            val row = activeRowBySession[session.sessionName]
            val previous = paneObservations[session.sessionName]
            when (val paneResult = capturePane(session.sessionName, lines = STATUS_TAIL_LINES)) {
                is SshResult.Success -> {
                    val sanitized = paneResult.data
                    val outputHash = sanitized.hashCode()
                    val isOutputChanging = previous != null && previous.outputHash != outputHash
                    val status = AgentStatusClassifier.classify(
                        sanitizedOutput = sanitized,
                        isPaneDead = row?.isPaneDead ?: false,
                        paneExitCode = row?.paneDeadStatus,
                        currentCommand = session.currentCommand,
                        isOutputChanging = isOutputChanging
                    )
                    val snippet = AnsiSanitizer.extractLastSnippet(sanitized)
                    paneObservations[session.sessionName] = CachedPaneObservation(
                        outputHash = outputHash,
                        status = status,
                        snippet = snippet,
                        missedCaptures = 0
                    )
                    session.copy(status = status, lastLineSnippet = snippet)
                }
                is SshResult.Failure -> {
                    SafeLogger.d(TAG, "Skipped pane inspect for ${session.sessionName}: ${paneResult.message}")
                    if (previous != null && previous.missedCaptures < MAX_TRANSIENT_CAPTURE_MISSES) {
                        paneObservations[session.sessionName] = previous.copy(
                            missedCaptures = previous.missedCaptures + 1
                        )
                        session.copy(
                            status = previous.status,
                            lastLineSnippet = previous.snippet
                        )
                    } else {
                        paneObservations.remove(session.sessionName)
                        session
                    }
                }
            }
        }

        return SshResult.Success(sessions)
    }

    override suspend fun discoverProjectDirectories(): SshResult<List<ProjectDirectory>> {
        val cmd = ProjectDirectoryParser.buildDiscoveryCommand()
        return when (val result = sshRepository.execCommand(cmd, timeoutSeconds = 8L)) {
            is SshResult.Success -> SshResult.Success(ProjectDirectoryParser.parseDiscoveryOutput(result.data))
            is SshResult.Failure -> result
        }
    }

    override suspend fun createAgentSession(sessionName: String, workdir: String): SshResult<Unit> {
        val validSession = try {
            ShellQuoteEscaper.validateSessionName(sessionName)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Nama sesi tidak valid.")
        }
        val validWorkdir = try {
            ShellQuoteEscaper.validateWorkdir(workdir)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Direktori kerja tidak valid.")
        }

        val cmd = buildString {
            append("tmux new-session -d -s ")
            append(ShellQuoteEscaper.escapeSingleQuotes(validSession))
            append(" -c ")
            append(formatShellWorkdirArg(validWorkdir))
        }
        return sshRepository.execCommand(cmd, timeoutSeconds = 8L).let { result ->
            when (result) {
                is SshResult.Success -> SshResult.Success(Unit)
                is SshResult.Failure -> result
            }
        }
    }

    private fun formatShellWorkdirArg(validWorkdir: String): String {
        return when {
            validWorkdir == "~" -> "\"\$HOME\""
            validWorkdir.startsWith("~/") -> {
                val relative = validWorkdir.removePrefix("~/").trimEnd('/')
                if (relative.isEmpty()) {
                    "\"\$HOME\""
                } else {
                    "\"\$HOME\"/" + ShellQuoteEscaper.escapeSingleQuotes(relative)
                }
            }
            else -> ShellQuoteEscaper.escapeSingleQuotes(validWorkdir)
        }
    }

    override suspend fun sendKeys(
        sessionName: String,
        text: String,
        pressEnter: Boolean
    ): SshResult<Unit> {
        val validSession = try {
            ShellQuoteEscaper.validateSessionName(sessionName)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Nama sesi tidak valid.")
        }

        val escapedTarget = ShellQuoteEscaper.escapeSingleQuotes("=$validSession:")
        val cmd = if (text.isEmpty() && pressEnter) {
            "tmux send-keys -t $escapedTarget Enter"
        } else {
            val escapedText = try {
                ShellQuoteEscaper.escapeSingleQuotes(text)
            } catch (e: IllegalArgumentException) {
                return SshResult.Failure.CommandRejected(e.message ?: "Teks input tidak valid.")
            }
            val sendLiteral = "tmux send-keys -t $escapedTarget -l -- $escapedText"
            if (pressEnter) "$sendLiteral && tmux send-keys -t $escapedTarget Enter" else sendLiteral
        }

        return sshRepository.execCommand(cmd, timeoutSeconds = 8L).let { result ->
            when (result) {
                is SshResult.Success -> SshResult.Success(Unit)
                is SshResult.Failure -> result
            }
        }
    }

    override suspend fun capturePane(sessionName: String, lines: Int): SshResult<String> {
        val validSession = try {
            ShellQuoteEscaper.validateSessionName(sessionName)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Nama sesi tidak valid.")
        }
        val safeLines = lines.coerceIn(1, 1000)
        val cmd = "tmux capture-pane -p -J -t ${ShellQuoteEscaper.escapeSingleQuotes("=$validSession:")} -S -$safeLines"

        return when (val result = sshRepository.execCommand(cmd, timeoutSeconds = 8L)) {
            is SshResult.Success -> SshResult.Success(AnsiSanitizer.sanitize(result.data))
            is SshResult.Failure -> result
        }
    }

    override suspend fun killSession(sessionName: String): SshResult<Unit> {
        val validSession = try {
            ShellQuoteEscaper.validateSessionName(sessionName)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Nama sesi tidak valid.")
        }
        val cmd = "tmux kill-session -t ${ShellQuoteEscaper.escapeSingleQuotes("=$validSession")}"
        return sshRepository.execCommand(cmd, timeoutSeconds = 8L).let { result ->
            when (result) {
                is SshResult.Success -> {
                    paneObservations.remove(validSession)
                    SshResult.Success(Unit)
                }
                is SshResult.Failure -> result
            }
        }
    }

    private companion object {
        const val TAG = "TmuxClientImpl"
        const val MAX_SESSIONS_ENRICHED = 12
        const val STATUS_TAIL_LINES = 50
        const val MAX_TRANSIENT_CAPTURE_MISSES = 2
    }
}
