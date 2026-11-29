package com.roxymayford.roxterm.data.git

import com.roxymayford.roxterm.domain.model.GitActionKind
import com.roxymayford.roxterm.domain.model.GitBranchRef
import com.roxymayford.roxterm.domain.model.GitCommitDiff
import com.roxymayford.roxterm.domain.model.GitCommitNode
import com.roxymayford.roxterm.domain.model.GitDiffLine
import com.roxymayford.roxterm.domain.model.GitDiffLineKind
import com.roxymayford.roxterm.domain.model.GitRepoGraph
import com.roxymayford.roxterm.domain.model.GitRepoSummary

/**
 * Parser deterministik murni Kotlin untuk hasil pemindaian repo dan graf `git log --all`
 * yang dikeluarkan oleh skrip [GitCommandBuilder], sekaligus pembersih output aksi Git.
 */
object GitOutputParser {

    private const val MAX_DISPLAY_TEXT_LEN = 120
    private const val MAX_AUTHOR_LEN = 48
    private const val MAX_REFS_PER_NODE = 12
    private const val MAX_DIFF_LINE_LEN = 400
    private val ansiEscapeRegex =
        Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]|\u001B\][^\u0007\u001B]*(\u0007|\u001B\\)""")
    private val embeddedCredentialRegex =
        Regex("""(https?://)([^/\s:@]+:[^/\s@]+@)""", RegexOption.IGNORE_CASE)
    private val exitPrefixRegex = Regex("""^Exit\s+\d+:\s*""")

    private enum class DiffSection {
        NONE,
        STAT,
        DIFF
    }

    private enum class RepoSection {
        NONE,
        STATUS,
        REFS
    }

    private enum class GraphSection {
        NONE,
        REFS,
        LOG
    }

    private data class RawRefEntry(
        val fullRefName: String,
        val hash: String,
        val isHead: Boolean
    )

    private class MutableRepoAccumulator(val rootPath: String) {
        var defaultHeadRaw: String = ""
        var lastCommitEpochSec: Long = 0L
        var headCommitShort: String = "initial"
        var headBranch: String? = null
        var upstream: String? = null
        var ahead: Int = 0
        var behind: Int = 0
        var dirtyCount: Int = 0
        var untrackedCount: Int = 0
        val refs = mutableListOf<RawRefEntry>()
    }

    /**
     * Memeriksa apakah output server menandakan biner `git` belum terpasang.
     */
    fun isGitMissing(rawOutput: String): Boolean {
        return rawOutput.lineSequence().any { it.trim() == GitCommandBuilder.MARKER_GIT_MISSING }
    }

    /**
     * Mem-parse output skrip scan menjadi daftar [GitRepoSummary] yang unik berdasarkan `rootPath`
     * dan diurutkan: repo `tmux` aktif -> commit terbaru -> nama alfabetis.
     */
    fun parseScanOutput(rawOutput: String): List<GitRepoSummary> {
        var resolvedHome = ""
        val activeTmuxPaths = LinkedHashSet<String>()
        val reposByRoot = LinkedHashMap<String, MutableRepoAccumulator>()

        var currentRepo: MutableRepoAccumulator? = null
        var section = RepoSection.NONE
        var ignoringRepo = false

        rawOutput.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd('\r')
            if (line.isBlank()) return@forEach

            if (ignoringRepo) {
                if (line == "REPO_END") {
                    ignoringRepo = false
                    return@forEach
                }
                if (!line.startsWith("REPO_BEGIN\t")) {
                    return@forEach
                }
                ignoringRepo = false
            }

            if (currentRepo != null && section == RepoSection.STATUS) {
                if (line == "STATUS_END") {
                    section = RepoSection.NONE
                } else {
                    parsePorcelainV2Line(line, currentRepo)
                }
                return@forEach
            }

            if (currentRepo != null && section == RepoSection.REFS) {
                if (line == "REFS_END") {
                    section = RepoSection.NONE
                } else {
                    parseRefLine(line)?.let { currentRepo?.refs?.add(it) }
                }
                return@forEach
            }

            val tabIdx = line.indexOf('\t')
            val tag = if (tabIdx >= 0) line.substring(0, tabIdx).trim() else line.trim()
            val payload = if (tabIdx >= 0) line.substring(tabIdx + 1) else ""

            when (tag) {
                "HOME" -> {
                    val clean = normalizeValidAbsPath(payload)
                    if (clean != null) resolvedHome = clean
                }
                "TMUX" -> {
                    val clean = normalizeValidAbsPath(payload)
                    if (clean != null) activeTmuxPaths.add(clean)
                }
                "REPO_BEGIN" -> {
                    val cleanRoot = normalizeValidAbsPath(payload)
                    if (cleanRoot != null && cleanRoot !in reposByRoot) {
                        val fresh = MutableRepoAccumulator(cleanRoot)
                        reposByRoot[cleanRoot] = fresh
                        currentRepo = fresh
                        section = RepoSection.NONE
                        ignoringRepo = false
                    } else {
                        currentRepo = null
                        section = RepoSection.NONE
                        ignoringRepo = true
                    }
                }
                "DEFHEAD" -> {
                    currentRepo?.defaultHeadRaw = sanitizeLabel(payload, MAX_DISPLAY_TEXT_LEN)
                }
                "LAST_CT" -> {
                    currentRepo?.lastCommitEpochSec = payload.trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                }
                "STATUS_BEGIN" -> {
                    if (currentRepo != null) section = RepoSection.STATUS
                }
                "REFS_BEGIN" -> {
                    if (currentRepo != null) section = RepoSection.REFS
                }
                "REPO_END" -> {
                    currentRepo = null
                    section = RepoSection.NONE
                    ignoringRepo = false
                }
            }
        }

        val summaries = ArrayList<GitRepoSummary>(reposByRoot.size)
        for (acc in reposByRoot.values) {
            summaries.add(buildRepoSummary(acc, resolvedHome, activeTmuxPaths))
        }

        return summaries.sortedWith(
            compareByDescending<GitRepoSummary> { it.isActiveTmuxRepo }
                .thenByDescending { it.lastCommitEpochSec }
                .thenBy { it.displayName.lowercase() }
                .thenBy { it.rootPath.lowercase() }
        )
    }

    /**
     * Mem-parse output `buildLoadGraphCommand` menjadi [GitRepoGraph] lengkap dengan
     * status pemotongan riwayat apabila commit melebihi [maxCommits].
     */
    fun parseGraphOutput(
        repo: GitRepoSummary,
        rawOutput: String,
        maxCommits: Int = 200
    ): GitRepoGraph {
        val rawRefs = mutableListOf<RawRefEntry>()
        val rawCommits = mutableListOf<GitCommitNode>()
        var defaultHeadRaw = ""
        var section = GraphSection.NONE

        rawOutput.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd('\r')
            if (line.isBlank()) return@forEach

            when (section) {
                GraphSection.REFS -> {
                    if (line == "REFS_END") {
                        section = GraphSection.NONE
                    } else {
                        parseRefLine(line)?.let { rawRefs.add(it) }
                    }
                    return@forEach
                }
                GraphSection.LOG -> {
                    if (line == "LOG_END") {
                        section = GraphSection.NONE
                    } else if (line.startsWith("COMMIT\t")) {
                        parseCommitLine(line)?.let { rawCommits.add(it) }
                    }
                    return@forEach
                }
                GraphSection.NONE -> Unit
            }

            when {
                line == "REFS_BEGIN" -> section = GraphSection.REFS
                line == "LOG_BEGIN" -> section = GraphSection.LOG
                line.startsWith("DEFHEAD\t") -> {
                    defaultHeadRaw = sanitizeLabel(line.removePrefix("DEFHEAD\t"), MAX_DISPLAY_TEXT_LEN)
                }
            }
        }

        val defaultBranchName = resolveDefaultBranchName(
            defaultHeadRaw = defaultHeadRaw,
            refs = rawRefs,
            fallbackHeadBranch = repo.defaultBranch ?: repo.headBranch
        )

        val branches = buildBranchRefs(
            rawRefs = rawRefs,
            headBranch = repo.headBranch,
            defaultBranch = defaultBranchName
        )

        val clampedLimit = maxCommits.coerceIn(1, GitCommandBuilder.MAX_GRAPH_COMMITS_CAP)
        val truncated = rawCommits.size > clampedLimit
        val commits = if (truncated) rawCommits.take(clampedLimit) else rawCommits

        return GitRepoGraph(
            repo = repo,
            branches = branches,
            commits = commits,
            truncated = truncated
        )
    }

    private fun parsePorcelainV2Line(line: String, acc: MutableRepoAccumulator) {
        when {
            line.startsWith("# branch.oid ") -> {
                val rawOid = line.removePrefix("# branch.oid ").trim()
                acc.headCommitShort = when {
                    rawOid == "(initial)" || rawOid.isEmpty() -> "initial"
                    else -> sanitizeLabel(rawOid.take(7), 12)
                }
            }
            line.startsWith("# branch.head ") -> {
                val rawHead = line.removePrefix("# branch.head ").trim()
                acc.headBranch = if (rawHead == "(detached)" || rawHead.isEmpty()) {
                    null
                } else {
                    sanitizeLabel(rawHead, MAX_DISPLAY_TEXT_LEN)
                }
            }
            line.startsWith("# branch.upstream ") -> {
                val rawUpstream = line.removePrefix("# branch.upstream ").trim()
                acc.upstream = rawUpstream.takeIf { it.isNotEmpty() }
                    ?.let { sanitizeLabel(it, MAX_DISPLAY_TEXT_LEN) }
            }
            line.startsWith("# branch.ab ") -> {
                val rawAb = line.removePrefix("# branch.ab ").trim()
                val parts = rawAb.split(' ')
                for (token in parts) {
                    if (token.startsWith("+")) {
                        acc.ahead = token.drop(1).toIntOrNull()?.coerceAtLeast(0) ?: 0
                    } else if (token.startsWith("-")) {
                        acc.behind = token.drop(1).toIntOrNull()?.coerceAtLeast(0) ?: 0
                    }
                }
            }
            line.startsWith("? ") -> {
                acc.untrackedCount++
            }
            line.startsWith("1 ") || line.startsWith("2 ") || line.startsWith("u ") -> {
                acc.dirtyCount++
            }
        }
    }

    private fun parseRefLine(line: String): RawRefEntry? {
        val parts = line.split('\t')
        val fullRef = sanitizeLabel(parts.getOrNull(0).orEmpty(), 160)
        val hash = sanitizeLabel(parts.getOrNull(1).orEmpty(), 64)
        if (fullRef.isEmpty() || hash.isEmpty()) return null
        val headMarker = parts.getOrNull(2)?.trim() == "*"
        return RawRefEntry(
            fullRefName = fullRef,
            hash = hash,
            isHead = headMarker
        )
    }

    private fun parseCommitLine(line: String): GitCommitNode? {
        val parts = line.split('\t')
        if (parts.size < 7) return null
        val hash = sanitizeLabel(parts[1], 64)
        if (hash.isEmpty()) return null

        val parentsRaw = parts[2].trim()
        val parents = if (parentsRaw.isEmpty()) {
            emptyList()
        } else {
            parentsRaw.split(' ')
                .asSequence()
                .map { sanitizeLabel(it, 64) }
                .filter { it.isNotEmpty() }
                .toList()
        }

        val refsRaw = parts[3].trim()
        val refs = if (refsRaw.isEmpty()) {
            emptyList()
        } else {
            refsRaw.split(',')
                .asSequence()
                .map { sanitizeLabel(it, MAX_DISPLAY_TEXT_LEN) }
                .filter { it.isNotEmpty() }
                .take(MAX_REFS_PER_NODE)
                .toList()
        }

        val author = sanitizeLabel(parts[4], MAX_AUTHOR_LEN).ifEmpty { "unknown" }
        val epochSec = parts[5].trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        val subject = sanitizeLabel(parts.drop(6).joinToString(" "), MAX_DISPLAY_TEXT_LEN)
            .ifEmpty { "(tanpa pesan commit)" }

        return GitCommitNode(
            hash = hash,
            shortHash = hash.take(7),
            parents = parents,
            refs = refs,
            author = author,
            epochSec = epochSec,
            subject = subject
        )
    }

    private fun buildRepoSummary(
        acc: MutableRepoAccumulator,
        resolvedHome: String,
        activeTmuxPaths: Set<String>
    ): GitRepoSummary {
        val root = acc.rootPath
        val displayPath = if (resolvedHome.isNotEmpty() && root == resolvedHome) {
            "~"
        } else if (resolvedHome.isNotEmpty() && root.startsWith("$resolvedHome/")) {
            "~/${root.removePrefix("$resolvedHome/")}"
        } else {
            root
        }
        val displayName = root.substringAfterLast('/').ifEmpty { root }

        val localCount = acc.refs.count { it.fullRefName.startsWith("refs/heads/") }
        val remoteCount = acc.refs.count {
            it.fullRefName.startsWith("refs/remotes/") && !it.fullRefName.endsWith("/HEAD")
        }
        val defaultBranch = resolveDefaultBranchName(
            defaultHeadRaw = acc.defaultHeadRaw,
            refs = acc.refs,
            fallbackHeadBranch = acc.headBranch
        )
        val isActiveTmux = activeTmuxPaths.any { tmuxPath ->
            tmuxPath == root || tmuxPath.startsWith("$root/")
        }

        return GitRepoSummary(
            rootPath = root,
            displayPath = displayPath,
            displayName = displayName,
            headBranch = acc.headBranch,
            headCommitShort = acc.headCommitShort,
            defaultBranch = defaultBranch,
            upstream = acc.upstream,
            ahead = acc.ahead,
            behind = acc.behind,
            dirtyCount = acc.dirtyCount,
            untrackedCount = acc.untrackedCount,
            localBranchCount = localCount,
            remoteBranchCount = remoteCount,
            lastCommitEpochSec = acc.lastCommitEpochSec,
            isActiveTmuxRepo = isActiveTmux
        )
    }

    private fun resolveDefaultBranchName(
        defaultHeadRaw: String,
        refs: List<RawRefEntry>,
        fallbackHeadBranch: String?
    ): String? {
        if (defaultHeadRaw.isNotEmpty()) {
            val stripped = defaultHeadRaw.substringAfter('/', defaultHeadRaw).trim()
            if (stripped.isNotEmpty() && stripped != "HEAD") {
                return stripped
            }
        }
        val shortNames = refs
            .asSequence()
            .filter { !it.fullRefName.endsWith("/HEAD") }
            .map { entry ->
                when {
                    entry.fullRefName.startsWith("refs/heads/") -> entry.fullRefName.removePrefix("refs/heads/")
                    entry.fullRefName.startsWith("refs/remotes/") -> {
                        val afterRemotes = entry.fullRefName.removePrefix("refs/remotes/")
                        afterRemotes.substringAfter('/', afterRemotes)
                    }
                    else -> entry.fullRefName
                }
            }
            .toSet()

        return when {
            "main" in shortNames -> "main"
            "master" in shortNames -> "master"
            else -> fallbackHeadBranch
        }
    }

    private fun buildBranchRefs(
        rawRefs: List<RawRefEntry>,
        headBranch: String?,
        defaultBranch: String?
    ): List<GitBranchRef> {
        val result = ArrayList<GitBranchRef>(rawRefs.size)
        for (entry in rawRefs) {
            if (entry.fullRefName.endsWith("/HEAD")) continue
            val isRemote = entry.fullRefName.startsWith("refs/remotes/")
            val displayName = when {
                entry.fullRefName.startsWith("refs/heads/") -> entry.fullRefName.removePrefix("refs/heads/")
                isRemote -> entry.fullRefName.removePrefix("refs/remotes/")
                else -> entry.fullRefName
            }
            if (displayName.isEmpty()) continue
            val shortRemote = if (isRemote) displayName.substringAfter('/', displayName) else displayName
            val isDefault = defaultBranch != null && (
                (!isRemote && displayName == defaultBranch) ||
                    (isRemote && shortRemote == defaultBranch)
                )
            val isHead = entry.isHead || (!isRemote && headBranch != null && displayName == headBranch)
            result.add(
                GitBranchRef(
                    name = displayName,
                    isRemote = isRemote,
                    tipHash = entry.hash,
                    isHead = isHead,
                    isDefault = isDefault
                )
            )
        }
        return result.sortedWith(
            compareByDescending<GitBranchRef> { it.isDefault && !it.isRemote }
                .thenByDescending { it.isHead }
                .thenBy { it.isRemote }
                .thenBy { it.name.lowercase() }
        )
    }

    private fun normalizeValidAbsPath(raw: String): String? {
        val cleaned = sanitizeLabel(raw, 256).let { p -> if (p.length > 1) p.trimEnd('/') else p }
        if (!cleaned.startsWith("/") || cleaned.length < 2 || cleaned.contains("..") || cleaned.contains('\\')) {
            return null
        }
        return cleaned
    }

    private fun sanitizeLabel(raw: String, maxLen: Int): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(minOf(raw.length, maxLen))
        for (ch in raw) {
            if (ch.isISOControl() || ch == '\u0000' || ch == '\u007F') continue
            sb.append(ch)
            if (sb.length >= maxLen) break
        }
        return sb.toString().trim()
    }

    /**
     * Mengekstrak path absolut root repositori hasil `git clone` dari baris marker `CLONE_ROOT`.
     */
    fun parseCloneRootPath(rawOutput: String): String? {
        return rawOutput.lineSequence()
            .map { it.trimEnd('\r') }
            .firstOrNull { it.startsWith("CLONE_ROOT\t") }
            ?.let { normalizeValidAbsPath(it.removePrefix("CLONE_ROOT\t")) }
    }

    /**
     * Membersihkan output aksi `fetch`/`pull`/`push`/`clone` dari kode ANSI, progress `\r`,
     * karakter kontrol, dan potensi kredensial URL HTTPS sebelum ditampilkan di UI.
     */
    fun sanitizeActionOutput(
        rawOutput: String,
        maxLines: Int = 24,
        maxChars: Int = 1_800
    ): String {
        if (rawOutput.isBlank()) return ""
        val cleanedLines = ArrayList<String>()
        for (rawLine in rawOutput.split('\n')) {
            val noCrEdge = rawLine.trimEnd('\r')
            if (noCrEdge.startsWith("CLONE_ROOT\t") || noCrEdge.trim() == GitCommandBuilder.MARKER_GIT_MISSING) {
                continue
            }
            val noAnsi = ansiEscapeRegex.replace(noCrEdge, "")
            val finalSegment = noAnsi.split('\r')
                .lastOrNull { it.isNotBlank() }
                .orEmpty()
            val noControl = buildString(finalSegment.length) {
                for (ch in finalSegment) {
                    if (ch.isISOControl() || ch == '\u0000' || ch == '\u007F') continue
                    append(ch)
                }
            }.trim()
            if (noControl.isEmpty()) continue
            val redacted = embeddedCredentialRegex.replace(noControl) { match ->
                "${match.groupValues[1]}[REDACTED]@"
            }
            cleanedLines.add(redacted)
        }
        if (cleanedLines.isEmpty()) return ""
        val tailLines = if (cleanedLines.size > maxLines) {
            cleanedLines.takeLast(maxLines)
        } else {
            cleanedLines
        }
        val joined = tailLines.joinToString("\n")
        return if (joined.length <= maxChars) {
            joined
        } else {
            "..." + joined.takeLast((maxChars - 3).coerceAtLeast(1))
        }
    }

    /**
     * Mengubah error eksekusi aksi Git menjadi pesan Bahasa Indonesia yang jelas dan bebas tanda dash.
     */
    fun formatActionError(
        action: GitActionKind,
        rawMessage: String
    ): String {
        if (isGitMissing(rawMessage) || rawMessage.contains(GitCommandBuilder.MARKER_GIT_MISSING)) {
            return "Perintah 'git' belum terpasang di server SSH."
        }
        val withoutExitPrefix = exitPrefixRegex.replace(rawMessage.trim(), "")
        val cleanDetail = sanitizeActionOutput(withoutExitPrefix, maxLines = 8, maxChars = 600)
        val label = when (action) {
            GitActionKind.FETCH -> "Fetch"
            GitActionKind.PULL_FF_ONLY -> "Pull"
            GitActionKind.PUSH -> "Push"
            GitActionKind.CLONE -> "Clone"
        }
        val lower = cleanDetail.lowercase()
        val hint = when {
            lower.contains("permission denied (publickey)") ||
                lower.contains("authentication failed") ||
                lower.contains("could not read username") ||
                lower.contains("terminal prompts disabled") ->
                "$label ditolak autentikasi remote. Pastikan kunci SSH atau kredensial Git server aktif."
            lower.contains("not possible to fast-forward") ||
                lower.contains("diverging branches") ||
                lower.contains("reconcile divergent") ->
                "Pull dibatalkan karena branch berbeda riwayat (bukan fast forward). Selesaikan lewat Terminal."
            lower.contains("non-fast-forward") || lower.contains("failed to push some refs") ->
                "Push ditolak remote karena commit di server lebih baru. Lakukan Fetch atau Pull dulu."
            lower.contains("habis waktu") ->
                "$label melebihi batas waktu SSH 60 detik. Untuk repo besar coba opsi Clone cepat (depth 1) atau jalankan di Terminal."
            else -> null
        }
        return when {
            hint != null && cleanDetail.isNotEmpty() -> "$hint\n$cleanDetail"
            hint != null -> hint
            cleanDetail.isNotEmpty() -> cleanDetail
            else -> "Aksi $label gagal dijalankan."
        }
    }

    /**
     * Mem-parsing output terstruktur `STAT_BEGIN..STAT_END` & `DIFF_BEGIN..DIFF_END` dari
     * [GitCommandBuilder.buildLoadCommitDiffCommand], menyanitasi ANSI/kredensial, serta membatasi [maxLines].
     */
    fun parseCommitDiffOutput(
        commitHash: String,
        rawOutput: String,
        maxLines: Int = 350
    ): GitCommitDiff {
        var section = DiffSection.NONE
        val statLines = ArrayList<String>()
        val diffLines = ArrayList<GitDiffLine>()

        rawOutput.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd('\r')
            when (line) {
                "STAT_BEGIN" -> {
                    section = DiffSection.STAT
                    return@forEach
                }
                "STAT_END", "DIFF_END" -> {
                    section = DiffSection.NONE
                    return@forEach
                }
                "DIFF_BEGIN" -> {
                    section = DiffSection.DIFF
                    return@forEach
                }
            }
            when (section) {
                DiffSection.NONE -> Unit
                DiffSection.STAT -> {
                    val cleaned = sanitizeDiffLine(line).trim()
                    if (cleaned.isNotEmpty() && statLines.size < 40) {
                        statLines.add(cleaned)
                    }
                }
                DiffSection.DIFF -> {
                    val cleaned = sanitizeDiffLine(line)
                    diffLines.add(
                        GitDiffLine(
                            kind = classifyDiffLine(cleaned),
                            text = cleaned
                        )
                    )
                }
            }
        }

        val clampedMax = maxLines.coerceIn(1, GitCommandBuilder.MAX_DIFF_LINES_CAP)
        val truncated = diffLines.size > clampedMax
        val boundedLines = if (truncated) diffLines.take(clampedMax) else diffLines
        return GitCommitDiff(
            commitHash = commitHash,
            statSummary = statLines.joinToString("\n"),
            lines = boundedLines,
            truncated = truncated
        )
    }

    private fun sanitizeDiffLine(rawLine: String): String {
        val noCr = rawLine.trimEnd('\r')
        val noAnsi = ansiEscapeRegex.replace(noCr, "")
        val sb = StringBuilder(minOf(noAnsi.length, MAX_DIFF_LINE_LEN * 2))
        for (ch in noAnsi) {
            if (ch == '\t') {
                sb.append("    ")
            } else if (!ch.isISOControl() && ch != '\u0000' && ch != '\u007F') {
                sb.append(ch)
            }
            if (sb.length >= MAX_DIFF_LINE_LEN * 2) break
        }
        val redacted = embeddedCredentialRegex.replace(sb.toString()) { match ->
            "${match.groupValues[1]}[REDACTED]@"
        }
        return if (redacted.length > MAX_DIFF_LINE_LEN) {
            redacted.take(MAX_DIFF_LINE_LEN - 3) + "..."
        } else {
            redacted
        }
    }

    private fun classifyDiffLine(line: String): GitDiffLineKind {
        return when {
            line.startsWith("diff --git ") || line.startsWith("--- ") || line.startsWith("+++ ") ->
                GitDiffLineKind.FILE_HEADER
            line.startsWith("@@ ") -> GitDiffLineKind.HUNK_HEADER
            line.startsWith("index ") ||
                line.startsWith("new file mode ") ||
                line.startsWith("deleted file mode ") ||
                line.startsWith("old mode ") ||
                line.startsWith("new mode ") ||
                line.startsWith("rename from ") ||
                line.startsWith("rename to ") ||
                line.startsWith("similarity index ") ||
                line.startsWith("Binary files ") -> GitDiffLineKind.META
            line.startsWith("+") -> GitDiffLineKind.ADDED
            line.startsWith("-") -> GitDiffLineKind.REMOVED
            else -> GitDiffLineKind.CONTEXT
        }
    }
}
