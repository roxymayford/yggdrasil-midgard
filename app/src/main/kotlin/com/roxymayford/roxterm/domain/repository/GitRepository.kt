package com.roxymayford.roxterm.domain.repository

import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.GitActionResult
import com.roxymayford.roxterm.domain.model.GitCommitDiff
import com.roxymayford.roxterm.domain.model.GitRepoGraph
import com.roxymayford.roxterm.domain.model.GitRepoSummary

/**
 * Kontrak akses repositori Git pada server melalui saluran `exec` SSH:
 * - Fase 1 (*read-only*): pemindaian direktori & graf commit/branch.
 * - Fase 2 (aksi aman tervalidasi): `fetch --all --prune`, `pull --ff-only`, `push` tanpa `--force`,
 *   dan `clone` ke direktori server memakai `nice -n 19` tanpa menyimpan kredensial di perangkat.
 */
interface GitRepository {

    /**
     * Memindai seluruh direktori proyek & sesi `tmux` aktif di server untuk mendeteksi
     * root repositori Git beserta ringkasan branch, status *dirty*, dan *ahead/behind*.
     */
    suspend fun scanRepositories(): SshResult<List<GitRepoSummary>>

    /**
     * Memuat graf seluruh branch & commit (hingga [maxCommits] node) untuk repositori [repo].
     */
    suspend fun loadGraph(
        repo: GitRepoSummary,
        maxCommits: Int = DEFAULT_MAX_COMMITS
    ): SshResult<GitRepoGraph>

    /**
     * Memuat ringkasan stat & baris patch `git show` (*read-only*) untuk [commitHash] di [rootPath].
     */
    suspend fun loadCommitDiff(
        rootPath: String,
        commitHash: String,
        maxLines: Int = DEFAULT_MAX_DIFF_LINES
    ): SshResult<GitCommitDiff>

    /**
     * Menjalankan `git fetch --all --prune` aman pada repositori [rootPath].
     */
    suspend fun fetch(rootPath: String): SshResult<GitActionResult>

    /**
     * Menjalankan `git pull --ff-only` pada repositori [rootPath] dengan guard branch aktif
     * dan working tree bersih.
     */
    suspend fun pullFastForwardOnly(rootPath: String): SshResult<GitActionResult>

    /**
     * Menjalankan `git push` (tanpa `--force`) pada repositori [rootPath].
     */
    suspend fun push(
        rootPath: String,
        setUpstreamIfNeeded: Boolean = false
    ): SshResult<GitActionResult>

    /**
     * Menjalankan `git clone` URL repositori [repoUrl] ke direktori induk [parentDir]
     * pada server SSH dengan nama folder opsional [targetFolderName].
     */
    suspend fun cloneRepository(
        repoUrl: String,
        parentDir: String = "~",
        targetFolderName: String? = null,
        shallow: Boolean = false
    ): SshResult<GitActionResult>

    companion object {
        const val DEFAULT_MAX_COMMITS = 200
        const val DEFAULT_MAX_DIFF_LINES = 350
    }
}
