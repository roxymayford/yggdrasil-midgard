package com.roxymayford.roxterm.core.text

import com.roxymayford.roxterm.domain.model.AgentStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AgentStatusClassifierTest {

    @Test
    fun `classifies interactive approval prompts as WAITING_APPROVAL`() {
        val output = """
            Running file edit preview...
            Allow tool write_file? [y/n]
        """.trimIndent()
        assertEquals(AgentStatus.WAITING_APPROVAL, AgentStatusClassifier.classify(output))
    }

    @Test
    fun `prioritizes bottom approval prompt over older error lines above`() {
        val output = """
            error: previous step timed out
            Attempting fallback
            Proceed? [y/n]
        """.trimIndent()
        assertEquals(AgentStatus.WAITING_APPROVAL, AgentStatusClassifier.classify(output))
    }

    @Test
    fun `classifies fatal errors and tracebacks as ERROR`() {
        val output = """
            Starting task
            Traceback (most recent call last):
              File "main.py", line 10
            fatal: permission denied
        """.trimIndent()
        assertEquals(AgentStatus.ERROR, AgentStatusClassifier.classify(output))
    }

    @Test
    fun `classifies active thinking and spinners as WORKING`() {
        val output = """
            Reading repository tree...
            ⠋ Thinking about architecture
        """.trimIndent()
        assertEquals(AgentStatus.WORKING, AgentStatusClassifier.classify(output))
    }

    @Test
    fun `classifies idle shell prompt as IDLE`() {
        val output = """
            Tests complete.
            ubuntu@vps:~/workspace$
        """.trimIndent()
        assertEquals(AgentStatus.IDLE, AgentStatusClassifier.classify(output))
    }

    @Test
    fun `classifies dead pane with non-zero exit code as ERROR`() {
        assertEquals(
            AgentStatus.ERROR,
            AgentStatusClassifier.classify(sanitizedOutput = "", isPaneDead = true, paneExitCode = 1)
        )
        assertEquals(
            AgentStatus.IDLE,
            AgentStatusClassifier.classify(sanitizedOutput = "", isPaneDead = true, paneExitCode = 0)
        )
    }

    @Test
    fun `classifies live agy TUI working spinner with cancel footer and stale error mentions as WORKING`() {
        val output = """
            ● Explored 32 files (AgentStatusClassifier.kt, Agen...)
            … 12 more actions (9 reads, 3 commands: 1 failed) …
            ○ Running (echo "=== agy ==="...) (ctrl+o to expand)
            error: non-fatal probe note from earlier step
            ⣻  Running command...
            └ Tip: Press shift+tab to cycle modes (default, accept-edits)
            ────────────────────────────────────────────────────────
            >
            ────────────────────────────────────────────────────────
            esc to cancel                  Gemini 4 Hydrogen · xhigh
        """.trimIndent()

        assertEquals(AgentStatus.WORKING, AgentStatusClassifier.classify(output, currentCommand = "agy"))
    }

    @Test
    fun `classifies TUI ask_question and interactive selection prompts as WAITING_APPROVAL`() {
        val askQuestionOutput = """
            ▸ Thought for 12s
            ? Lelucon 1 dari 4: Kenapa zombie kalau nyerang selalu rame-rame?
              ❯ 1. Karena takut sendirian
                2. Biar kelihatan kompak
                3. Type something.
            Enter to select · ↑/↓ to navigate · Esc to cancel
        """.trimIndent()
        assertEquals(AgentStatus.WAITING_APPROVAL, AgentStatusClassifier.classify(askQuestionOutput))

        val permissionOutput = """
            Tool execution requires approval:
            Allow for this session
            Yes, allow
        """.trimIndent()
        assertEquals(AgentStatus.WAITING_APPROVAL, AgentStatusClassifier.classify(permissionOutput))
    }

    @Test
    fun `classifies idle TUI prompt even after interrupted question as IDLE`() {
        val output = """
            ? Lelucon 1 dari 4: Kenapa zombie kalau nyerang selalu rame-rame?
            (skipped)

              ⎿  Interrupted · What should Antigravity CLI do instead?
            ────────────────────────────────────────────────────────
            >
            ────────────────────────────────────────────────────────
            ? for shortcuts                Gemini 4 Hydrogen · xhigh
        """.trimIndent()

        assertEquals(AgentStatus.IDLE, AgentStatusClassifier.classify(output, currentCommand = "agy"))
    }

    @Test
    fun `detects WORKING when pane output is changing or worker command runs without prompt`() {
        val streamingOutput = """
            Compiling module app:compileDebugKotlin
            Task :app:processDebugResources
        """.trimIndent()
        assertEquals(
            AgentStatus.WORKING,
            AgentStatusClassifier.classify(streamingOutput, currentCommand = "gradle", isOutputChanging = true)
        )
        assertEquals(
            AgentStatus.WORKING,
            AgentStatusClassifier.classify(streamingOutput, currentCommand = "cargo", isOutputChanging = false)
        )
    }
}
