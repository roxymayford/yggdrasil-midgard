package com.roxymayford.roxterm.data.git

import com.roxymayford.roxterm.core.text.ShellQuoteEscaper

/**
 * Pembangun perintah POSIX `sh` yang aman dan **ketat *read-only*** untuk memindai seluruh
 * repositori Git pada direktori proyek server SSH serta mengambil graf branch & commit.
 * Seluruh eksekusi memakai `GIT_OPTIONAL_LOCKS=0 git --no-optional-locks` agar tidak pernah
 * mengubah isi `.git` ataupun mengunci indeks repo saat agen bekerja.
 */
object GitCommandBuilder {

    const val MARKER_GIT_MISSING = "GIT_MISSING"
    const val MAX_GRAPH_COMMITS_CAP = 500
    const val MAX_DIFF_LINES_CAP = 600
    private const val MAX_REPO_ROOT_LENGTH = 256
    private const val MAX_CLONE_URL_LENGTH = 300
    private val commitHashRegex = Regex("""^[0-9a-fA-F]{7,64}$""")

    private val httpsCloneUrlRegex =
        Regex("""^https://[A-Za-z0-9._-]+(?::[0-9]{1,5})?/[A-Za-z0-9._/~+-]+$""")
    private val sshCloneUrlRegex =
        Regex("""^ssh://(?:[A-Za-z0-9._-]+@)?[A-Za-z0-9._-]+(?::[0-9]{1,5})?/[A-Za-z0-9._/~+-]+$""")
    private val scpCloneUrlRegex =
        Regex("""^[A-Za-z0-9._-]+@[A-Za-z0-9._-]+:[A-Za-z0-9._/~+-]+$""")
    private val safeCloneFolderPattern = Regex("""^[A-Za-z0-9._-]{1,64}$""")
    private val forbiddenCloneUrlChars = setOf(
        ';', '|', '&', '$', '`', '<', '>', '(', ')', '\'', '"', '\\', '*', '?', '[', ']', '!', '#'
    )

    private val SCAN_REPOSITORIES_SHELL_SCRIPT: String = """
        _tab="$(printf "\t")"
        printf "HOME\t%s\n" "${'$'}HOME"
        if ! command -v git >/dev/null 2>&1; then
          printf "GIT_MISSING\n"
          exit 0
        fi
        _tmux_paths="$(tmux list-panes -a -F "#{pane_current_path}" 2>/dev/null || true)"
        if [ -n "${'$'}_tmux_paths" ]; then
          printf "%s\n" "${'$'}_tmux_paths" | while IFS= read -r _tp; do
            [ -n "${'$'}_tp" ] && printf "TMUX\t%s\n" "${'$'}_tp"
          done
        fi
        _seen=""
        rox_skip_name() {
          case "${'$'}1" in
            .*|node_modules|vendor|dist|build|target|out|bin|lib|tmp|temp|cache|logs|log|snap|lost+found|__pycache__|venv|Pods|containerd|test-results|playwright-report|screenshots|backup|caddy|Sdk|sdk|miniconda3|anaconda3|anaconda|mambaforge|conda|Desktop|Documents|Downloads|Music|Pictures|Public|Templates|Videos)
              return 0 ;;
          esac
          return 1
        }
        rox_emit_repo() {
          _cand="${'$'}1"
          _top="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_cand" rev-parse --show-toplevel 2>/dev/null || true)"
          [ -n "${'$'}_top" ] || return 0
          case "${'$'}_seen" in
            *"|${'$'}{_top}|"*) return 0 ;;
          esac
          _seen="${'$'}_seen|${'$'}{_top}|"
          printf "REPO_BEGIN\t%s\n" "${'$'}_top"
          _def="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" symbolic-ref -q --short refs/remotes/origin/HEAD 2>/dev/null || true)"
          printf "DEFHEAD\t%s\n" "${'$'}_def"
          _lct="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" log -1 --format=%ct 2>/dev/null || printf "0")"
          printf "LAST_CT\t%s\n" "${'$'}_lct"
          printf "STATUS_BEGIN\n"
          GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" status --porcelain=v2 --branch 2>/dev/null | head -n 400 || true
          printf "STATUS_END\n"
          printf "REFS_BEGIN\n"
          GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" for-each-ref --format="%(refname)${'$'}{_tab}%(objectname:short)${'$'}{_tab}%(HEAD)" refs/heads refs/remotes 2>/dev/null | head -n 200 || true
          printf "REFS_END\n"
          printf "REPO_END\n"
        }
        rox_scan_tree() {
          _base="${'$'}1"
          [ -d "${'$'}_base" ] && [ -r "${'$'}_base" ] && [ -x "${'$'}_base" ] || return 0
          if [ -e "${'$'}_base/.git" ]; then
            rox_emit_repo "${'$'}_base"
          fi
          for _p1 in "${'$'}_base"/*; do
            [ -d "${'$'}_p1" ] && [ -r "${'$'}_p1" ] && [ -x "${'$'}_p1" ] || continue
            rox_skip_name "${'$'}{_p1##*/}" && continue
            if [ -e "${'$'}_p1/.git" ]; then
              rox_emit_repo "${'$'}_p1"
              continue
            fi
            for _p2 in "${'$'}_p1"/*; do
              [ -d "${'$'}_p2" ] && [ ! -L "${'$'}_p2" ] && [ -r "${'$'}_p2" ] && [ -x "${'$'}_p2" ] || continue
              rox_skip_name "${'$'}{_p2##*/}" && continue
              if [ -e "${'$'}_p2/.git" ]; then
                rox_emit_repo "${'$'}_p2"
                continue
              fi
              for _p3 in "${'$'}_p2"/*; do
                [ -d "${'$'}_p3" ] && [ ! -L "${'$'}_p3" ] && [ -r "${'$'}_p3" ] && [ -x "${'$'}_p3" ] || continue
                rox_skip_name "${'$'}{_p3##*/}" && continue
                [ -e "${'$'}_p3/.git" ] && rox_emit_repo "${'$'}_p3"
              done
            done
          done
        }
        rox_scan_tree "${'$'}HOME"
        for _root in /opt /srv /var/www /projects /workspace /app; do
          rox_scan_tree "${'$'}_root"
        done
        if [ -n "${'$'}_tmux_paths" ]; then
          _old_ifs="${'$'}IFS"
          IFS="
"
          for _tp in ${'$'}_tmux_paths; do
            [ -d "${'$'}_tp" ] && [ -r "${'$'}_tp" ] && [ -x "${'$'}_tp" ] && rox_emit_repo "${'$'}_tp"
          done
          IFS="${'$'}_old_ifs"
        fi
    """.trimIndent()

    /**
     * Membungkus skrip deteksi & ringkasan repositori ke dalam `sh -c '...'`.
     */
    fun buildScanRepositoriesCommand(): String =
        "sh -c ${ShellQuoteEscaper.escapeSingleQuotes(SCAN_REPOSITORIES_SHELL_SCRIPT)}"

    /**
     * Memvalidasi ketat path absolut root repositori agar bebas traversal, karakter kontrol,
     * dan metakarakter shell sebelum disisipkan ke `git -C`.
     */
    fun validateRepoRootPath(rawPath: String): String {
        val trimmed = rawPath.trim().let { p -> if (p.length > 1) p.trimEnd('/') else p }
        require(trimmed.startsWith("/") && trimmed.length in 2..MAX_REPO_ROOT_LENGTH) {
            "Path root repositori Git harus absolut (2..$MAX_REPO_ROOT_LENGTH karakter)."
        }
        require(!trimmed.contains('\\')) {
            "Path root repositori Git tidak boleh mengandung backslash."
        }
        return ShellQuoteEscaper.validateWorkdir(trimmed)
    }

    /**
     * Membangun perintah `sh -c '...'` *read-only* untuk memuat daftar branch & graf commit
     * (maksimal [maxCommits] node) dari repositori [rootPath].
     */
    fun buildLoadGraphCommand(
        rootPath: String,
        maxCommits: Int = 200
    ): String {
        val safeRoot = validateRepoRootPath(rootPath)
        val clampedCount = maxCommits.coerceIn(1, MAX_GRAPH_COMMITS_CAP)
        val fetchLimit = clampedCount + 1
        val quotedRoot = ShellQuoteEscaper.escapeSingleQuotes(safeRoot)
        val script = """
            _tab="$(printf "\t")"
            if ! command -v git >/dev/null 2>&1; then
              printf "GIT_MISSING\n"
              exit 0
            fi
            _top="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C $quotedRoot rev-parse --show-toplevel 2>/dev/null || true)"
            if [ -z "${'$'}_top" ]; then
              printf "NOT_A_REPO\n"
              exit 1
            fi
            printf "ROOT\t%s\n" "${'$'}_top"
            _def="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" symbolic-ref -q --short refs/remotes/origin/HEAD 2>/dev/null || true)"
            printf "DEFHEAD\t%s\n" "${'$'}_def"
            printf "REFS_BEGIN\n"
            GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" for-each-ref --format="%(refname)${'$'}{_tab}%(objectname)${'$'}{_tab}%(HEAD)" refs/heads refs/remotes 2>/dev/null | head -n 300 || true
            printf "REFS_END\n"
            printf "LOG_BEGIN\n"
            GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" log --all --topo-order --max-count=$fetchLimit --format="COMMIT%x09%H%x09%P%x09%D%x09%an%x09%ct%x09%s" 2>/dev/null || true
            printf "LOG_END\n"
        """.trimIndent()
        return "sh -c ${ShellQuoteEscaper.escapeSingleQuotes(script)}"
    }

    /**
     * Memvalidasi ketat hash commit heksadesimal (`7..64` digit hex).
     */
    fun validateCommitHash(rawHash: String): String {
        val trimmed = rawHash.trim()
        require(trimmed.matches(commitHashRegex)) {
            "Hash commit Git tidak valid."
        }
        return trimmed
    }

    /**
     * Membangun perintah `sh -c '...'` *read-only* untuk memuat stat & patch `git show`
     * dari [commitHash] pada [rootPath] hingga batas [maxLines] baris.
     */
    fun buildLoadCommitDiffCommand(
        rootPath: String,
        commitHash: String,
        maxLines: Int = 350
    ): String {
        val safeRoot = validateRepoRootPath(rootPath)
        val safeHash = validateCommitHash(commitHash)
        val clampedLines = maxLines.coerceIn(1, MAX_DIFF_LINES_CAP)
        val fetchLimit = clampedLines + 1
        val quotedRoot = ShellQuoteEscaper.escapeSingleQuotes(safeRoot)
        val quotedHash = ShellQuoteEscaper.escapeSingleQuotes(safeHash)
        val script = """
            if ! command -v git >/dev/null 2>&1; then
              printf "GIT_MISSING\n"
              exit 0
            fi
            _top="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C $quotedRoot rev-parse --show-toplevel 2>/dev/null || true)"
            if [ -z "${'$'}_top" ]; then
              printf "NOT_A_REPO\n"
              exit 1
            fi
            printf "STAT_BEGIN\n"
            GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" show --no-color --stat --format="" --first-parent $quotedHash 2>/dev/null | head -n 60 || true
            printf "STAT_END\n"
            printf "DIFF_BEGIN\n"
            GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" show --no-color --patch --format="" --first-parent --unified=3 $quotedHash 2>/dev/null | head -n $fetchLimit || true
            printf "DIFF_END\n"
        """.trimIndent()
        return "sh -c ${ShellQuoteEscaper.escapeSingleQuotes(script)}"
    }

    /**
     * Memvalidasi ketat URL repositori `git clone`: hanya mengizinkan `https://` (tanpa kredensial
     * `user:pass@`), `ssh://`, atau format SCP `user@host:path` tanpa metakarakter shell.
     */
    fun validateCloneUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        require(trimmed.length in 1..MAX_CLONE_URL_LENGTH) {
            "URL repositori wajib diisi (1..$MAX_CLONE_URL_LENGTH karakter)."
        }
        require(!trimmed.startsWith("-")) {
            "URL repositori tidak boleh diawali '-'."
        }
        require(!trimmed.contains("..")) {
            "URL repositori tidak boleh mengandung '..'."
        }
        require(trimmed.none { ch -> ch.isWhitespace() || ch.isISOControl() || ch == '\u0000' || ch == '\u007F' }) {
            "URL repositori tidak boleh mengandung spasi atau karakter kontrol."
        }
        require(trimmed.none { ch -> ch in forbiddenCloneUrlChars }) {
            "URL repositori mengandung karakter shell yang tidak diizinkan."
        }
        val supportedScheme = trimmed.matches(httpsCloneUrlRegex) ||
            trimmed.matches(sshCloneUrlRegex) ||
            trimmed.matches(scpCloneUrlRegex)
        require(supportedScheme) {
            "Gunakan URL https:// (tanpa password/token tertanam), ssh://, atau user@host:repo.git."
        }
        return trimmed
    }

    /**
     * Memvalidasi direktori induk tujuan `git clone` di server (`~`, `~/...`, atau path absolut `/...`).
     */
    fun validateCloneParentDir(rawDir: String): String {
        val trimmed = rawDir.trim().let { p -> if (p.length > 1) p.trimEnd('/') else p }
        val candidate = trimmed.ifEmpty { "~" }
        require(candidate.length in 1..MAX_REPO_ROOT_LENGTH) {
            "Direktori tujuan clone terlalu panjang (maks $MAX_REPO_ROOT_LENGTH karakter)."
        }
        require(candidate == "~" || candidate.startsWith("~/") || candidate.startsWith("/")) {
            "Direktori tujuan clone harus diawali '~' atau '/'."
        }
        require(!candidate.contains('\\')) {
            "Direktori tujuan clone tidak boleh mengandung backslash."
        }
        return ShellQuoteEscaper.validateWorkdir(candidate)
    }

    /**
     * Memvalidasi nama folder tujuan clone agar hanya berupa satu segmen aman `[A-Za-z0-9._-]{1..64}`.
     */
    fun validateCloneFolderName(rawFolder: String): String {
        val trimmed = rawFolder.trim()
        require(trimmed != "." && trimmed != ".." && !trimmed.startsWith("-")) {
            "Nama folder tujuan tidak boleh berupa '.', '..' atau diawali '-'."
        }
        require(trimmed.matches(safeCloneFolderPattern)) {
            "Nama folder tujuan hanya boleh berisi huruf, angka, '.', '_', atau '-' (1..64 karakter)."
        }
        return trimmed
    }

    /**
     * Menyarankan nama folder tujuan yang aman dari URL atau path repositori Git.
     */
    fun suggestFolderNameFromUrl(rawUrl: String): String {
        val cleaned = rawUrl.trim().trimEnd('/')
        val tail = cleaned.substringAfterLast('/').substringAfterLast(':').removeSuffix(".git")
        val filtered = buildString(tail.length) {
            for (ch in tail) {
                if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '.' || ch == '_' || ch == '-') {
                    append(ch)
                } else {
                    append('_')
                }
            }
        }.trimStart('-', '.').take(64)
        return if (filtered.isEmpty() || filtered == "." || filtered == "..") "repo" else filtered
    }

    /**
     * Membangun perintah `sh -c '...'` untuk `git fetch --all --prune` aman pada [rootPath].
     */
    fun buildFetchCommand(rootPath: String): String {
        val quotedRoot = ShellQuoteEscaper.escapeSingleQuotes(validateRepoRootPath(rootPath))
        val script = """
            if ! command -v git >/dev/null 2>&1; then
              printf "GIT_MISSING\n"
              exit 127
            fi
            _top="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C $quotedRoot rev-parse --show-toplevel 2>/dev/null || true)"
            if [ -z "${'$'}_top" ]; then
              printf "Direktori bukan repositori Git yang valid.\n"
              exit 1
            fi
            GIT_TERMINAL_PROMPT=0 git -C "${'$'}_top" fetch --all --prune </dev/null 2>&1
        """.trimIndent()
        return "sh -c ${ShellQuoteEscaper.escapeSingleQuotes(script)}"
    }

    /**
     * Membangun perintah `sh -c '...'` untuk `git pull --ff-only` pada [rootPath] dengan guard
     * status branch aktif (bukan detached HEAD) dan working tree tanpa modifikasi ter-track.
     */
    fun buildPullFastForwardCommand(rootPath: String): String {
        val quotedRoot = ShellQuoteEscaper.escapeSingleQuotes(validateRepoRootPath(rootPath))
        val script = """
            if ! command -v git >/dev/null 2>&1; then
              printf "GIT_MISSING\n"
              exit 127
            fi
            _top="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C $quotedRoot rev-parse --show-toplevel 2>/dev/null || true)"
            if [ -z "${'$'}_top" ]; then
              printf "Direktori bukan repositori Git yang valid.\n"
              exit 1
            fi
            if ! GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" symbolic-ref -q HEAD >/dev/null 2>&1; then
              printf "HEAD dalam status detached. Checkout branch di terminal sebelum pull.\n"
              exit 2
            fi
            _dirty="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" status --porcelain --untracked-files=no 2>/dev/null || true)"
            if [ -n "${'$'}_dirty" ]; then
              printf "Working tree memiliki perubahan yang belum di commit. Commit atau stash dulu sebelum pull.\n"
              exit 2
            fi
            GIT_TERMINAL_PROMPT=0 git -C "${'$'}_top" pull --ff-only </dev/null 2>&1
        """.trimIndent()
        return "sh -c ${ShellQuoteEscaper.escapeSingleQuotes(script)}"
    }

    /**
     * Membangun perintah `sh -c '...'` untuk `git push` (ketat tanpa `--force`) pada [rootPath].
     */
    fun buildPushCommand(
        rootPath: String,
        setUpstreamIfNeeded: Boolean = false
    ): String {
        val quotedRoot = ShellQuoteEscaper.escapeSingleQuotes(validateRepoRootPath(rootPath))
        val pushBranchBlock = if (setUpstreamIfNeeded) {
            """
            if [ -n "${'$'}_up" ]; then
              GIT_TERMINAL_PROMPT=0 git -C "${'$'}_top" push </dev/null 2>&1
            else
              if ! GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" remote get-url origin >/dev/null 2>&1; then
                printf "Remote origin belum dikonfigurasi pada repositori ini.\n"
                exit 3
              fi
              GIT_TERMINAL_PROMPT=0 git -C "${'$'}_top" push -u origin -- "${'$'}_branch" </dev/null 2>&1
            fi
            """.trimIndent()
        } else {
            """
            if [ -n "${'$'}_up" ]; then
              GIT_TERMINAL_PROMPT=0 git -C "${'$'}_top" push </dev/null 2>&1
            else
              printf "Branch %s belum memiliki upstream. Aktifkan opsi set upstream origin saat push.\n" "${'$'}_branch"
              exit 3
            fi
            """.trimIndent()
        }
        val script = """
            if ! command -v git >/dev/null 2>&1; then
              printf "GIT_MISSING\n"
              exit 127
            fi
            _top="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C $quotedRoot rev-parse --show-toplevel 2>/dev/null || true)"
            if [ -z "${'$'}_top" ]; then
              printf "Direktori bukan repositori Git yang valid.\n"
              exit 1
            fi
            _branch="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" symbolic-ref -q --short HEAD 2>/dev/null || true)"
            if [ -z "${'$'}_branch" ]; then
              printf "HEAD dalam status detached. Checkout branch lokal terlebih dahulu sebelum push.\n"
              exit 2
            fi
            _up="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_top" rev-parse --abbrev-ref --symbolic-full-name '@{u}' 2>/dev/null || true)"
        """.trimIndent() + "\n" + pushBranchBlock
        return "sh -c ${ShellQuoteEscaper.escapeSingleQuotes(script)}"
    }

    /**
     * Membangun perintah `sh -c '...'` untuk `git clone` URL tervalidasi ke `[parentDir]/[targetFolderName]`
     * memakai prioritas CPU rendah (`nice -n 19`) dan mengembalikan marker `CLONE_ROOT`.
     */
    fun buildCloneCommand(
        repoUrl: String,
        parentDir: String = "~",
        targetFolderName: String? = null,
        shallow: Boolean = false
    ): String {
        val safeUrl = validateCloneUrl(repoUrl)
        val safeParent = validateCloneParentDir(parentDir)
        val resolvedFolder = targetFolderName?.trim()?.takeIf { it.isNotEmpty() }
            ?: suggestFolderNameFromUrl(safeUrl)
        val safeFolder = validateCloneFolderName(resolvedFolder)

        val quotedUrl = ShellQuoteEscaper.escapeSingleQuotes(safeUrl)
        val quotedFolder = ShellQuoteEscaper.escapeSingleQuotes(safeFolder)
        val parentExpr = when {
            safeParent == "~" -> "\"${'$'}HOME\""
            safeParent.startsWith("~/") -> {
                val rel = ShellQuoteEscaper.escapeSingleQuotes(safeParent.removePrefix("~/"))
                "\"${'$'}HOME\"/$rel"
            }
            else -> ShellQuoteEscaper.escapeSingleQuotes(safeParent)
        }
        val shallowFlag = if (shallow) " --depth 1" else ""

        val script = """
            if ! command -v git >/dev/null 2>&1; then
              printf "GIT_MISSING\n"
              exit 127
            fi
            _parent=$parentExpr
            if [ ! -d "${'$'}_parent" ] || [ ! -w "${'$'}_parent" ]; then
              printf "Direktori tujuan clone tidak tersedia atau tidak dapat ditulisi.\n"
              exit 2
            fi
            _dest="${'$'}_parent"/$quotedFolder
            if [ -e "${'$'}_dest" ]; then
              printf "Folder tujuan %s sudah ada. Gunakan nama folder lain.\n" "${'$'}_dest"
              exit 2
            fi
            if command -v nice >/dev/null 2>&1; then
              nice -n 19 env GIT_TERMINAL_PROMPT=0 git clone$shallowFlag -- $quotedUrl "${'$'}_dest" </dev/null 2>&1
            else
              GIT_TERMINAL_PROMPT=0 git clone$shallowFlag -- $quotedUrl "${'$'}_dest" </dev/null 2>&1
            fi
            _rc=${'$'}?
            if [ "${'$'}_rc" -ne 0 ]; then
              exit "${'$'}_rc"
            fi
            _real="$(GIT_OPTIONAL_LOCKS=0 git --no-optional-locks -C "${'$'}_dest" rev-parse --show-toplevel 2>/dev/null || printf "%s" "${'$'}_dest")"
            printf "\nCLONE_ROOT\t%s\n" "${'$'}_real"
        """.trimIndent()
        return "sh -c ${ShellQuoteEscaper.escapeSingleQuotes(script)}"
    }
}
