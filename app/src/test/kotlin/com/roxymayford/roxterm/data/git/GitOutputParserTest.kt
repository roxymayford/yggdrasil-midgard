package com.roxymayford.roxterm.data.git

import com.roxymayford.roxterm.domain.model.GitActionKind
import com.roxymayford.roxterm.domain.model.GitDiffLineKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian parser output pemindaian repositori Git server dan graf commit `git log --all`.
 */
class GitOutputParserTest {

    @Test
    fun `parses scan output with clean dirty ahead-behind detached initial and deduplicated repos`() {
        val raw = listOf(
            "HOME\t/home/ubuntu",
            "TMUX\t/home/ubuntu/RoxTerm",
            "REPO_BEGIN\t/home/ubuntu/Anelinda",
            "DEFHEAD\torigin/main",
            "LAST_CT\t1795321713",
            "STATUS_BEGIN",
            "# branch.oid 85cdfa40513148c0ea4bb8717b022ee209c2abb6",
            "# branch.head main",
            "# branch.upstream origin/main",
            "# branch.ab +2 -1",
            "1 .M N... 100644 100644 100644 aaa bbb tests/e2e/r10-responsive.spec.ts",
            "? tests/e2e/new-file.spec.ts",
            "STATUS_END",
            "REFS_BEGIN",
            "refs/heads/main\t85cdfa4\t*",
            "refs/remotes/origin/HEAD\t85cdfa4\t ",
            "refs/remotes/origin/main\t85cdfa4\t ",
            "refs/remotes/origin/feat/full-stack\t6076688\t ",
            "REFS_END",
            "REPO_END",
            "REPO_BEGIN\t/home/ubuntu/RoxTerm",
            "DEFHEAD\torigin/main",
            "LAST_CT\t1795336086",
            "STATUS_BEGIN",
            "# branch.oid c80b4bf20312c13db3709f712e1a5b8c640319bf",
            "# branch.head main",
            "# branch.upstream origin/main",
            "# branch.ab +0 -0",
            "STATUS_END",
            "REFS_BEGIN",
            "refs/heads/main\tc80b4bf\t*",
            "refs/remotes/origin/HEAD\tc80b4bf\t ",
            "refs/remotes/origin/feature/upload\t1f18311\t ",
            "REFS_END",
            "REPO_END",
            "REPO_BEGIN\t/home/ubuntu/RoxTerm",
            "DEFHEAD\torigin/main",
            "LAST_CT\t1795336086",
            "STATUS_BEGIN",
            "# branch.oid c80b4bf20312c13db3709f712e1a5b8c640319bf",
            "# branch.head main",
            "STATUS_END",
            "REFS_BEGIN",
            "refs/heads/main\tc80b4bf\t*",
            "REFS_END",
            "REPO_END",
            "REPO_BEGIN\t/opt/detached-repo",
            "DEFHEAD\t",
            "LAST_CT\t1700000000",
            "STATUS_BEGIN",
            "# branch.oid deadbeef00000000000000000000000000000000",
            "# branch.head (detached)",
            "STATUS_END",
            "REFS_BEGIN",
            "refs/heads/master\tdeadbee\t ",
            "REFS_END",
            "REPO_END",
            "REPO_BEGIN\t/home/ubuntu/fresh-init",
            "DEFHEAD\t",
            "LAST_CT\t0",
            "STATUS_BEGIN",
            "# branch.oid (initial)",
            "# branch.head main",
            "? README.md",
            "STATUS_END",
            "REFS_BEGIN",
            "REFS_END",
            "REPO_END"
        ).joinToString("\n")

        val repos = GitOutputParser.parseScanOutput(raw)
        assertEquals(4, repos.size, "Duplikat rootPath /home/ubuntu/RoxTerm harus ter-dedupe")

        // Repo tmux aktif berada di urutan pertama.
        val roxterm = repos.first()
        assertEquals("/home/ubuntu/RoxTerm", roxterm.rootPath)
        assertEquals("~/RoxTerm", roxterm.displayPath)
        assertTrue(roxterm.isActiveTmuxRepo)
        assertTrue(roxterm.isClean)
        assertEquals("main", roxterm.defaultBranch)
        assertEquals("main", roxterm.headBranch)
        assertEquals(1, roxterm.localBranchCount)
        assertEquals(1, roxterm.remoteBranchCount)

        val anelinda = repos.first { it.rootPath == "/home/ubuntu/Anelinda" }
        assertFalse(anelinda.isActiveTmuxRepo)
        assertEquals(2, anelinda.ahead)
        assertEquals(1, anelinda.behind)
        assertEquals(1, anelinda.dirtyCount)
        assertEquals(1, anelinda.untrackedCount)
        assertFalse(anelinda.isClean)
        assertEquals(2, anelinda.remoteBranchCount)

        val detached = repos.first { it.rootPath == "/opt/detached-repo" }
        assertNull(detached.headBranch)
        assertEquals("deadbee", detached.headCommitShort)
        assertEquals("master", detached.defaultBranch)

        val fresh = repos.first { it.rootPath == "/home/ubuntu/fresh-init" }
        assertEquals("initial", fresh.headCommitShort)
        assertEquals(0, fresh.dirtyCount)
        assertEquals(1, fresh.untrackedCount)
    }

    @Test
    fun `parses graph output, sanitizes subject, excludes remote HEAD, and detects truncation`() {
        val repoRaw = listOf(
            "HOME\t/home/ubuntu",
            "REPO_BEGIN\t/home/ubuntu/RoxTerm",
            "DEFHEAD\torigin/main",
            "LAST_CT\t1795336086",
            "STATUS_BEGIN",
            "# branch.oid c80b4bf20312c13db3709f712e1a5b8c640319bf",
            "# branch.head main",
            "STATUS_END",
            "REFS_BEGIN",
            "refs/heads/main\tc80b4bf\t*",
            "REFS_END",
            "REPO_END"
        ).joinToString("\n")
        val repo = GitOutputParser.parseScanOutput(repoRaw).first()

        val longSubject = "A".repeat(160)
        val rawGraph = listOf(
            "ROOT\t/home/ubuntu/RoxTerm",
            "DEFHEAD\torigin/main",
            "REFS_BEGIN",
            "refs/heads/main\tc80b4bf20312c13db3709f712e1a5b8c640319bf\t*",
            "refs/heads/feature/ygg\tbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb\t ",
            "refs/remotes/origin/HEAD\tc80b4bf20312c13db3709f712e1a5b8c640319bf\t ",
            "REFS_END",
            "LOG_BEGIN",
            "COMMIT\tc80b4bf20312c13db3709f712e1a5b8c640319bf\t1111111111111111111111111111111111111111 bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb\tHEAD -> main, origin/main\tRoxy\u0007\t1795336086\t$longSubject",
            "COMMIT\tbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb\t1111111111111111111111111111111111111111\tfeature/ygg\tAlice\t1795335000\tfeat: yggdrasil tree",
            "COMMIT\t1111111111111111111111111111111111111111\t\ttag: v0.1\tRootAuthor\t1795000000\tinitial commit",
            "LOG_END"
        ).joinToString("\n")

        // Dengan maxCommits = 2 dan 3 commit tersedia -> truncated = true dan hanya 2 diambil.
        val truncatedGraph = GitOutputParser.parseGraphOutput(repo, rawGraph, maxCommits = 2)
        assertTrue(truncatedGraph.truncated)
        assertEquals(2, truncatedGraph.commits.size)
        assertEquals(2, truncatedGraph.branches.size, "refs/remotes/origin/HEAD harus disaring")
        assertTrue(truncatedGraph.branches.first { it.name == "main" }.isDefault)
        assertTrue(truncatedGraph.commits[0].subject.length <= 120)
        assertFalse(truncatedGraph.commits[0].author.contains('\u0007'))
        assertEquals(2, truncatedGraph.commits[0].parents.size)

        // Dengan maxCommits = 10 -> seluruh 3 commit utuh tanpa pemotongan.
        val fullGraph = GitOutputParser.parseGraphOutput(repo, rawGraph, maxCommits = 10)
        assertFalse(fullGraph.truncated)
        assertEquals(3, fullGraph.commits.size)
    }

    @Test
    fun `detects GIT_MISSING marker cleanly`() {
        assertTrue(GitOutputParser.isGitMissing("HOME\t/home/ubuntu\nGIT_MISSING\n"))
        assertFalse(GitOutputParser.isGitMissing("HOME\t/home/ubuntu\nREPO_BEGIN\t/home/ubuntu/App\n"))
    }

    @Test
    fun `parses CLONE_ROOT, sanitizes ANSI CR progress and credentials, and formats dash-free errors`() {
        val rawSuccess = listOf(
            "Cloning into '/home/ubuntu/Yggdrasil'...",
            "\u001b[32mReceiving objects:  10% (10/100)\u001b[0m\rReceiving objects: 100% (100/100), done.",
            "remote: https://alice:supersecret@github.com/org/repo.git",
            "CLONE_ROOT\t/home/ubuntu/Yggdrasil"
        ).joinToString("\n")

        assertEquals("/home/ubuntu/Yggdrasil", GitOutputParser.parseCloneRootPath(rawSuccess))
        assertNull(GitOutputParser.parseCloneRootPath("Cloning...\nCLONE_ROOT\t../bad"))

        val cleaned = GitOutputParser.sanitizeActionOutput(rawSuccess)
        assertTrue(cleaned.contains("Receiving objects: 100% (100/100), done."))
        assertFalse(cleaned.contains("10%"))
        assertFalse(cleaned.contains("\u001b"))
        assertFalse(cleaned.contains("supersecret"))
        assertTrue(cleaned.contains("https://[REDACTED]@github.com/org/repo.git"))
        assertFalse(cleaned.contains("CLONE_ROOT"))

        val ffErr = GitOutputParser.formatActionError(
            GitActionKind.PULL_FF_ONLY,
            "Exit 128: fatal: Not possible to fast-forward, aborting."
        )
        assertTrue(ffErr.contains("fast forward"))
        assertFalse(ffErr.contains("—"))
        assertFalse(ffErr.contains(" - "))

        val pushErr = GitOutputParser.formatActionError(
            GitActionKind.PUSH,
            "Exit 1: ! [rejected] main -> main (non-fast-forward)"
        )
        assertTrue(pushErr.contains("Fetch atau Pull"))
        assertFalse(pushErr.contains("—"))

        val missingErr = GitOutputParser.formatActionError(GitActionKind.FETCH, "Exit 127: GIT_MISSING")
        assertTrue(missingErr.contains("'git'"))
    }

    @Test
    fun `parses commit diff output, classifies lines, redacts credentials, and detects truncation`() {
        val raw = listOf(
            "STAT_BEGIN",
            " app/Foo.kt | 3 ++-",
            " 1 file changed, 2 insertions(+), 1 deletion(-)",
            "STAT_END",
            "DIFF_BEGIN",
            "diff --git a/app/Foo.kt b/app/Foo.kt",
            "index 1111111..2222222 100644",
            "--- a/app/Foo.kt",
            "+++ b/app/Foo.kt",
            "@@ -10,3 +10,4 @@",
            " val keep = \"https://bob:secret123@example.com/repo.git\"",
            "-val old = 1",
            "+val added = 2",
            "DIFF_END"
        ).joinToString("\n")

        val full = GitOutputParser.parseCommitDiffOutput("c6aa327", raw, maxLines = 50)
        assertFalse(full.truncated)
        assertTrue(full.statSummary.contains("app/Foo.kt | 3 ++-"))
        assertEquals(8, full.lines.size)
        assertEquals(GitDiffLineKind.FILE_HEADER, full.lines[0].kind)
        assertEquals(GitDiffLineKind.META, full.lines[1].kind)
        assertEquals(GitDiffLineKind.FILE_HEADER, full.lines[2].kind)
        assertEquals(GitDiffLineKind.FILE_HEADER, full.lines[3].kind)
        assertEquals(GitDiffLineKind.HUNK_HEADER, full.lines[4].kind)
        assertEquals(GitDiffLineKind.CONTEXT, full.lines[5].kind)
        assertTrue(full.lines[5].text.startsWith(" val keep"))
        assertFalse(full.lines[5].text.contains("secret123"))
        assertTrue(full.lines[5].text.contains("[REDACTED]@example.com"))
        assertEquals(GitDiffLineKind.REMOVED, full.lines[6].kind)
        assertEquals(GitDiffLineKind.ADDED, full.lines[7].kind)

        val cut = GitOutputParser.parseCommitDiffOutput("c6aa327", raw, maxLines = 5)
        assertTrue(cut.truncated)
        assertEquals(5, cut.lines.size)
    }
}
