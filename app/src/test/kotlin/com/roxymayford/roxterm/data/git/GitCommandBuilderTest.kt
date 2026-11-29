package com.roxymayford.roxterm.data.git

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/**
 * Pengujian keamanan dan keabsahan pembangun perintah Git *read-only* [GitCommandBuilder].
 */
class GitCommandBuilderTest {

    @Test
    fun `scan command wraps posix script and enforces strictly read-only git flags`() {
        val cmd = GitCommandBuilder.buildScanRepositoriesCommand()
        assertTrue(cmd.startsWith("sh -c '"))
        assertTrue(cmd.endsWith("'"))
        assertTrue(cmd.contains("--no-optional-locks"))
        assertTrue(cmd.contains("GIT_OPTIONAL_LOCKS=0"))
        assertTrue(cmd.contains("status --porcelain=v2 --branch"))

        // Tidak boleh memuat subcommand git yang memodifikasi repo atau melakukan transfer tulis.
        val forbiddenWriteOps = listOf(
            "git push",
            "git pull",
            "git fetch",
            "git clone",
            "git checkout",
            "git reset",
            "git commit",
            "git clean",
            "git merge",
            "git rebase"
        )
        for (op in forbiddenWriteOps) {
            assertFalse(cmd.contains(op), "Scan command tidak boleh memuat '$op'")
        }
    }

    @Test
    fun `loadGraph command rejects dangerous or relative paths and escapes spaces safely`() {
        val valid = GitCommandBuilder.buildLoadGraphCommand("/home/ubuntu/My Repo", maxCommits = 200)
        assertTrue(valid.startsWith("sh -c '"))
        assertTrue(valid.contains("My Repo"))
        assertTrue(valid.contains("--max-count=201"))
        assertTrue(valid.contains("--no-optional-locks"))
        assertFalse(valid.contains("git push"))
        assertFalse(valid.contains("git pull"))
        assertFalse(valid.contains("git fetch"))

        val invalidPaths = listOf(
            "",
            "relative/path",
            "/home/ubuntu/../etc",
            "/home/ubuntu/repo; rm -rf /",
            "/home/ubuntu/\$(whoami)",
            "/home/ubuntu/repo`id`",
            "/home/ubuntu/repo\nrm -rf /",
            "/home/ubuntu\\repo",
            "/home/ubuntu/repo'bad"
        )
        for (bad in invalidPaths) {
            assertThrows<IllegalArgumentException> {
                GitCommandBuilder.buildLoadGraphCommand(bad)
            }
        }
    }

    @Test
    fun `fetch, pull, and push commands enforce safe guards and never allow force flags`() {
        val fetchCmd = GitCommandBuilder.buildFetchCommand("/home/ubuntu/RoxTerm")
        assertTrue(fetchCmd.startsWith("sh -c '"))
        assertTrue(fetchCmd.contains("fetch --all --prune"))
        assertTrue(fetchCmd.contains("GIT_TERMINAL_PROMPT=0"))
        assertFalse(fetchCmd.contains("--force"))

        val pullCmd = GitCommandBuilder.buildPullFastForwardCommand("/home/ubuntu/RoxTerm")
        assertTrue(pullCmd.contains("pull --ff-only"))
        assertTrue(pullCmd.contains("symbolic-ref -q HEAD"))
        assertTrue(pullCmd.contains("status --porcelain --untracked-files=no"))

        val pushDefault = GitCommandBuilder.buildPushCommand("/home/ubuntu/RoxTerm", setUpstreamIfNeeded = false)
        assertTrue(pushDefault.contains("push </dev/null"))
        assertFalse(pushDefault.contains("push -u origin"))
        assertFalse(pushDefault.contains("--force"))
        assertFalse(pushDefault.contains(" -f"))

        val pushUpstream = GitCommandBuilder.buildPushCommand("/home/ubuntu/RoxTerm", setUpstreamIfNeeded = true)
        assertTrue(pushUpstream.contains("push -u origin --"))
        assertFalse(pushUpstream.contains("--force"))
        assertFalse(pushUpstream.contains(" -f"))

        assertThrows<IllegalArgumentException> {
            GitCommandBuilder.buildFetchCommand("/home/ubuntu/../etc")
        }
        assertThrows<IllegalArgumentException> {
            GitCommandBuilder.buildPushCommand("relative/repo")
        }
    }

    @Test
    fun `clone command validates URLs, parent directories, folder names, and supports depth 1`() {
        val httpsCmd = GitCommandBuilder.buildCloneCommand(
            repoUrl = "https://github.com/roxymayford/Yggdrasil.git",
            parentDir = "~",
            targetFolderName = null,
            shallow = false
        )
        assertTrue(httpsCmd.startsWith("sh -c '"))
        assertTrue(httpsCmd.contains("git clone --"))
        assertTrue(httpsCmd.contains("https://github.com/roxymayford/Yggdrasil.git"))
        assertTrue(httpsCmd.contains("CLONE_ROOT"))
        assertTrue(httpsCmd.contains("nice -n 19"))
        assertFalse(httpsCmd.contains("--depth 1"))

        val scpCmd = GitCommandBuilder.buildCloneCommand(
            repoUrl = "git@github.com:roxymayford/Project-Machine-Learning-.git",
            parentDir = "~/workspace",
            targetFolderName = "ml_repo",
            shallow = true
        )
        assertTrue(scpCmd.contains("git clone --depth 1 --"))
        assertTrue(scpCmd.contains("git@github.com:roxymayford/Project-Machine-Learning-.git"))
        assertTrue(scpCmd.contains("ml_repo"))

        val sshUrlCmd = GitCommandBuilder.buildCloneCommand(
            repoUrl = "ssh://git@github.com:22/roxymayford/Yggdrasil.git",
            parentDir = "/opt/repos",
            targetFolderName = "ygg",
            shallow = false
        )
        assertTrue(sshUrlCmd.contains("ssh://git@github.com:22/roxymayford/Yggdrasil.git"))

        assertEquals("Yggdrasil", GitCommandBuilder.suggestFolderNameFromUrl("https://github.com/roxymayford/Yggdrasil.git"))
        assertEquals("Project-Machine-Learning-", GitCommandBuilder.suggestFolderNameFromUrl("git@github.com:roxymayford/Project-Machine-Learning-.git"))
        assertEquals("repo", GitCommandBuilder.suggestFolderNameFromUrl("https://github.com/org/.git"))

        val badUrls = listOf(
            "",
            "file:///etc/passwd",
            "http://example.com/repo.git",
            "ext::sh -c id",
            "https://user:secret_token@github.com/org/repo.git",
            "--upload-pack=evil",
            "https://github.com/org/repo.git;rm -rf /",
            "https://github.com/org/$(whoami).git",
            "https://github.com/org/a/../b.git"
        )
        for (bad in badUrls) {
            assertThrows<IllegalArgumentException> {
                GitCommandBuilder.validateCloneUrl(bad)
            }
        }

        val badFolders = listOf(".", "..", "-rf", "a/b", "repo;id", "")
        for (badFolder in badFolders) {
            assertThrows<IllegalArgumentException> {
                GitCommandBuilder.validateCloneFolderName(badFolder)
            }
        }

        val badParents = listOf("relative/dir", "~/../etc", "/opt/repo;rm", "~bad/dir")
        for (badParent in badParents) {
            assertThrows<IllegalArgumentException> {
                GitCommandBuilder.validateCloneParentDir(badParent)
            }
        }
    }

    @Test
    fun `loadCommitDiff command validates hash and path and stays strictly read-only`() {
        val cmd = GitCommandBuilder.buildLoadCommitDiffCommand(
            rootPath = "/home/ubuntu/RoxTerm",
            commitHash = "c6aa32701a4a896edd6b074f5eaf128718ea2085",
            maxLines = 250
        )
        assertTrue(cmd.startsWith("sh -c '"))
        assertTrue(cmd.contains("--no-optional-locks"))
        assertTrue(cmd.contains("GIT_OPTIONAL_LOCKS=0"))
        assertTrue(cmd.contains("STAT_BEGIN"))
        assertTrue(cmd.contains("DIFF_BEGIN"))
        assertTrue(cmd.contains("--first-parent"))
        assertTrue(cmd.contains("head -n 251"))
        assertFalse(cmd.contains("git push"))
        assertFalse(cmd.contains("git pull"))
        assertFalse(cmd.contains("git reset"))

        for (badHash in listOf("", "abc", "HEAD;rm -rf /", "c6aa327$(id)", "zzzzzzz")) {
            assertThrows<IllegalArgumentException> {
                GitCommandBuilder.buildLoadCommitDiffCommand("/home/ubuntu/RoxTerm", badHash)
            }
        }
        assertThrows<IllegalArgumentException> {
            GitCommandBuilder.buildLoadCommitDiffCommand("../etc", "c6aa327")
        }
    }
}
