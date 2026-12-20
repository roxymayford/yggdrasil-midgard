package com.roxymayford.roxterm.core.text

import com.roxymayford.roxterm.domain.model.AgentStatus

/**
 * Mengklasifikasikan status agen berbasis teks output pane `tmux` yang telah dibersihkan oleh [AnsiSanitizer],
 * termasuk dukungan penuh untuk antarmuka TUI AI CLI modern (`agy`, Claude Code, Gemini CLI, Codex) serta shell POSIX.
 */
object AgentStatusClassifier {

    private val approvalPatterns = listOf(
        Regex("""\[y/n]""", RegexOption.IGNORE_CASE),
        Regex("""\(y/n\)""", RegexOption.IGNORE_CASE),
        Regex("""\(yes/no\)""", RegexOption.IGNORE_CASE),
        Regex("""\[yes/no]""", RegexOption.IGNORE_CASE),
        Regex("""[({\[]y/n/[a-z][)}\]]""", RegexOption.IGNORE_CASE),
        Regex("""\ballow once\b""", RegexOption.IGNORE_CASE),
        Regex("""\ballow for this session\b""", RegexOption.IGNORE_CASE),
        Regex("""\balways allow\b""", RegexOption.IGNORE_CASE),
        Regex("""\byes,\s*allow\b""", RegexOption.IGNORE_CASE),
        Regex("""\bdo you want to (?:proceed|continue|allow|run|execute|overwrite|delete|install)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bwould you like to\b""", RegexOption.IGNORE_CASE),
        Regex("""\bwaiting for (?:your )?(?:approval|confirmation|input|response|answer)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:select|choose) an option\b""", RegexOption.IGNORE_CASE),
        Regex("""\bpermission required\b""", RegexOption.IGNORE_CASE),
        Regex("""\bpress enter\b""", RegexOption.IGNORE_CASE),
        Regex("""\benter to confirm\b""", RegexOption.IGNORE_CASE),
        Regex("""\bproceed\?""", RegexOption.IGNORE_CASE),
        Regex("""\bcontinue\?""", RegexOption.IGNORE_CASE),
        Regex("""\boverwrite\?""", RegexOption.IGNORE_CASE),
        Regex("""\byes\s*/\s*no\b""", RegexOption.IGNORE_CASE),
        Regex("""\bpress\s+(?:y|enter|space)\s+to\b""", RegexOption.IGNORE_CASE),
        Regex("""(?:password|passphrase|verification code)\s*:""", RegexOption.IGNORE_CASE)
    )

    private val softApprovalVerbPatterns = listOf(
        Regex("""\bapprove\b""", RegexOption.IGNORE_CASE),
        Regex("""\bconfirm\b""", RegexOption.IGNORE_CASE)
    )

    private val interactiveSelectionFooterPatterns = listOf(
        Regex("""\benter to select\b""", RegexOption.IGNORE_CASE),
        Regex("""\bspace to select\b""", RegexOption.IGNORE_CASE),
        Regex("""(?:↑/↓|up/down|arrow keys?)\s+to\s+navigate\b""", RegexOption.IGNORE_CASE),
        Regex("""\btype your answer\b""", RegexOption.IGNORE_CASE)
    )

    private val activeCancelFooterPatterns = listOf(
        Regex("""\besc(?:ape)? to cancel\b""", RegexOption.IGNORE_CASE),
        Regex("""\bctrl[+-]c to (?:interrupt|cancel)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bpress esc to cancel\b""", RegexOption.IGNORE_CASE),
        Regex("""\binterrupting\b""", RegexOption.IGNORE_CASE)
    )

    private val idleTuiFooterPatterns = listOf(
        Regex("""^\s*\?\s+for shortcuts\b""", RegexOption.IGNORE_CASE),
        Regex("""^\s*\?\s+for help\b""", RegexOption.IGNORE_CASE),
        Regex("""\bshift\+tab to cycle\b""", RegexOption.IGNORE_CASE)
    )

    private val errorPatterns = listOf(
        Regex("""\btraceback\b""", RegexOption.IGNORE_CASE),
        Regex("""\bfatal:""", RegexOption.IGNORE_CASE),
        Regex("""\bpanic:""", RegexOption.IGNORE_CASE),
        Regex("""(?:^|[\s\[])error:""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)),
        Regex("""\bapi error\b""", RegexOption.IGNORE_CASE),
        Regex("""\bexception\b""", RegexOption.IGNORE_CASE),
        Regex("""\bcommand failed\b""", RegexOption.IGNORE_CASE),
        Regex("""\bcommand not found\b""", RegexOption.IGNORE_CASE),
        Regex("""\bsegmentation fault\b""", RegexOption.IGNORE_CASE),
        Regex("""\bpermission denied\b""", RegexOption.IGNORE_CASE),
        Regex("""\bexit (?:code|status) [1-9]\d*\b""", RegexOption.IGNORE_CASE)
    )

    private val workingKeywordPattern = Regex(
        """\b(thinking|thought for \d+|working|running|executing|analyzing|analysing|compiling|building|searching|reading|writing|editing|generating|planning|streaming|fetching|installing|testing|checking|indexing|loading|processing|exploring|waiting for)\b""",
        RegexOption.IGNORE_CASE
    )

    // Mencakup seluruh karakter spinner Braille non-kosong (U+2801..U+28FF, mis. ⠋..⠏ dan ⣾..⣷ termasuk ⣻)
    // serta indikator spinner Unicode umum (◐◓◑◒◴◷◶◵⏳⌛).
    private val spinnerPattern = Regex("""[\u2801-\u28FF◐◓◑◒◴◷◶◵⏳⌛]""")

    private val shellPromptPattern = Regex("""^.*[@:~/%a-zA-Z0-9_.\-\]]\s*[$#❯]\s*$""")
    private val barePromptLinePattern = Regex("""^\s*[>❯›]\s*(?:_|\|)?\s*$""")
    private val dividerLinePattern = Regex("""^\s*[─━═\-_]{4,}\s*$""")
    private val activeQuestionHeaderPattern = Regex("""^\s*\?\s+\S.*$""")
    private val numberedOptionFirstPattern = Regex("""^\s*[❯>*•]?\s*1[.)]\s+\S.*$""")
    private val numberedOptionSecondPattern = Regex("""^\s*[❯>*•]?\s*2[.)]\s+\S.*$""")
    private val skippedOrInterruptedPattern = Regex(
        """^\s*(?:\(skipped\)|[└⎿]?\s*interrupted\b)""",
        RegexOption.IGNORE_CASE
    )

    private val passiveOrInteractiveCommands = setOf(
        "sh", "bash", "zsh", "fish", "dash", "ash", "ksh", "tcsh", "csh",
        "tmux", "vim", "nvim", "vi", "nano", "less", "more", "man", "top", "htop",
        "agy", "claude", "codex", "gemini", "aider", "opencode", "python", "python3", "node", "irb"
    )

    private val activeWorkerCommands = setOf(
        "make", "cmake", "ninja", "cargo", "rustc", "npm", "pnpm", "yarn", "bun",
        "gradle", "gradlew", "./gradlew", "mvn", "pytest", "go", "gcc", "clang",
        "docker", "docker-compose", "apt", "apt-get", "pip", "pip3", "uv",
        "curl", "wget", "rsync", "tar", "unzip", "gzip", "sleep", "ssh", "scp"
    )

    /**
     * Memeriksa apakah sebuah baris merupakan bingkai/petunjuk footer TUI non-konten (garis pembatas,
     * kotak input `>`, atau bilah pintasan bawah).
     */
    internal fun isTuiChromeLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return true
        if (dividerLinePattern.matches(trimmed)) return true
        if (barePromptLinePattern.matches(trimmed)) return true
        if (idleTuiFooterPatterns.any { it.containsMatchIn(trimmed) }) return true
        if (activeCancelFooterPatterns.any { it.containsMatchIn(trimmed) }) return true
        if (interactiveSelectionFooterPatterns.any { it.containsMatchIn(trimmed) }) return true
        if (trimmed.contains("Tip: Press shift+tab", ignoreCase = true)) return true
        return false
    }

    /**
     * Menentukan [AgentStatus] dari output pane bersih dan metadata proses tmux.
     */
    fun classify(
        sanitizedOutput: String,
        isPaneDead: Boolean = false,
        paneExitCode: Int? = null,
        currentCommand: String = "",
        isOutputChanging: Boolean = false
    ): AgentStatus {
        if (isPaneDead) {
            return if (paneExitCode != null && paneExitCode != 0) {
                AgentStatus.ERROR
            } else {
                AgentStatus.IDLE
            }
        }

        val nonEmptyLines = sanitizedOutput
            .lineSequence()
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }
            .toList()

        if (nonEmptyLines.isEmpty()) {
            return if (isOutputChanging) AgentStatus.WORKING else AgentStatus.IDLE
        }

        val rawTail6 = nonEmptyLines.takeLast(6)
        val rawTail4 = nonEmptyLines.takeLast(4)
        val rawTail6Text = rawTail6.joinToString("\n")
        val rawTail4Text = rawTail4.joinToString("\n")

        val hasActiveCancelFooter = activeCancelFooterPatterns.any { it.containsMatchIn(rawTail4Text) }
        val hasInteractiveSelectionFooter = interactiveSelectionFooterPatterns.any { it.containsMatchIn(rawTail6Text) }
        val hasIdleTuiFooter = !hasActiveCancelFooter &&
            !hasInteractiveSelectionFooter &&
            idleTuiFooterPatterns.any { it.containsMatchIn(rawTail4Text) }

        val contentLines = stripTrailingTuiChrome(nonEmptyLines)
        val lastContentLine = contentLines.last()
        val isAtShellPrompt = shellPromptPattern.matches(lastContentLine) &&
            !hasActiveCancelFooter &&
            !hasInteractiveSelectionFooter
        val isAtIdlePrompt = isAtShellPrompt || hasIdleTuiFooter
        val lastTurnWasCancelled = skippedOrInterruptedPattern.containsMatchIn(lastContentLine)

        // 1. Deteksi status WAITING_APPROVAL (bertanya kepada pengguna / konfirmasi izin / menu pilihan).
        if (!lastTurnWasCancelled &&
            isWaitingApproval(
                contentLines = contentLines,
                rawTailText = rawTail6Text,
                hasInteractiveSelectionFooter = hasInteractiveSelectionFooter,
                hasActiveCancelFooter = hasActiveCancelFooter,
                isAtIdlePrompt = isAtIdlePrompt
            )
        ) {
            return AgentStatus.WAITING_APPROVAL
        }

        // 2. Deteksi sinyal WORKING aktif tepat di bagian bawah saat ini (spinner Braille penuh,
        //    bilah `esc to cancel`, atau kata kerja proses aktif), agar kata `error:` lama di log
        //    tidak menimpa agen yang sedang aktif bekerja saat ini.
        val bottom2Content = contentLines.takeLast(2).joinToString("\n")
        val bottom3Content = contentLines.takeLast(3).joinToString("\n")
        val hasImmediateSpinner = spinnerPattern.containsMatchIn(bottom3Content)
        val hasImmediateWorkingLine = !isAtIdlePrompt &&
            (workingKeywordPattern.containsMatchIn(bottom2Content) ||
                lastContentLine.endsWith("...") ||
                lastContentLine.endsWith("…"))

        if (hasActiveCancelFooter || hasImmediateSpinner || hasImmediateWorkingLine) {
            return AgentStatus.WORKING
        }

        // 3. Deteksi ERROR. Jika sedang berada di prompt idle, hanya anggap ERROR bila pesan galat
        //    muncul tepat di akhir giliran terakhir (<= 3 baris konten terbawah).
        val errorWindow = if (isAtIdlePrompt) {
            contentLines.takeLast(3).joinToString("\n")
        } else {
            contentLines.takeLast(12).joinToString("\n")
        }
        if (errorPatterns.any { it.containsMatchIn(errorWindow) }) {
            return AgentStatus.ERROR
        }

        // 4. Jika jelas berada di prompt shell atau prompt input TUI idle, status adalah IDLE.
        if (isAtIdlePrompt) {
            return AgentStatus.IDLE
        }

        // 5. Sinyal WORKING yang lebih luas atau perubahan output terus-menerus.
        val workingWindow = contentLines.takeLast(6).joinToString("\n")
        if (workingKeywordPattern.containsMatchIn(workingWindow) || isOutputChanging) {
            return AgentStatus.WORKING
        }

        val cmdBase = currentCommand.trim().substringAfterLast('/').lowercase()
        if (cmdBase.isNotEmpty() &&
            cmdBase !in passiveOrInteractiveCommands &&
            cmdBase in activeWorkerCommands
        ) {
            return AgentStatus.WORKING
        }

        return AgentStatus.IDLE
    }

    private fun stripTrailingTuiChrome(lines: List<String>): List<String> {
        var endExclusive = lines.size
        while (endExclusive > 1 && isTuiChromeLine(lines[endExclusive - 1])) {
            endExclusive--
        }
        return lines.subList(0, endExclusive)
    }

    private fun isWaitingApproval(
        contentLines: List<String>,
        rawTailText: String,
        hasInteractiveSelectionFooter: Boolean,
        hasActiveCancelFooter: Boolean,
        isAtIdlePrompt: Boolean
    ): Boolean {
        if (hasInteractiveSelectionFooter) {
            return true
        }

        val promptWindowLines = contentLines.takeLast(8)
        val promptWindowText = promptWindowLines.joinToString("\n")
        if (approvalPatterns.any { it.containsMatchIn(promptWindowText) } ||
            approvalPatterns.any { it.containsMatchIn(rawTailText) }
        ) {
            return true
        }

        val recent4Lines = contentLines.takeLast(4)
        val recent4Text = recent4Lines.joinToString("\n")
        if (!isAtIdlePrompt && softApprovalVerbPatterns.any { it.containsMatchIn(recent4Text) }) {
            return true
        }

        // Deteksi pertanyaan interaktif / ask_question pada TUI (mis. `? Pertanyaan...` beserta daftar opsi 1., 2.)
        if (!isAtIdlePrompt) {
            val recent8 = contentLines.takeLast(8)
            val questionIdx = recent8.indexOfLast { line ->
                activeQuestionHeaderPattern.matches(line) &&
                    idleTuiFooterPatterns.none { it.containsMatchIn(line) }
            }
            if (questionIdx >= 0) {
                val linesAfterQuestion = recent8.subList(questionIdx + 1, recent8.size)
                val wasSkippedOrInterrupted = linesAfterQuestion.any { skippedOrInterruptedPattern.containsMatchIn(it) }
                val hasChoiceAfterQuestion = linesAfterQuestion.any { line ->
                    numberedOptionFirstPattern.matches(line) ||
                        numberedOptionSecondPattern.matches(line) ||
                        line.trimStart().startsWith("❯")
                }
                if (!wasSkippedOrInterrupted && (!hasActiveCancelFooter || hasChoiceAfterQuestion)) {
                    return true
                }
            }

            if (!hasActiveCancelFooter) {
                val recent6 = contentLines.takeLast(6)
                val hasOption1 = recent6.any { numberedOptionFirstPattern.matches(it) }
                val hasOption2 = recent6.any { numberedOptionSecondPattern.matches(it) }
                if (hasOption1 && hasOption2) {
                    return true
                }
            }
        }

        return false
    }
}
