package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable

/**
 * Ringkasan status satu repositori Git yang terdeteksi di server SSH (*Nine Realms*).
 */
@Immutable
data class GitRepoSummary(
    val rootPath: String,
    val displayPath: String,
    val displayName: String,
    val headBranch: String?,
    val headCommitShort: String,
    val defaultBranch: String?,
    val upstream: String?,
    val ahead: Int,
    val behind: Int,
    val dirtyCount: Int,
    val untrackedCount: Int,
    val localBranchCount: Int,
    val remoteBranchCount: Int,
    val lastCommitEpochSec: Long,
    val isActiveTmuxRepo: Boolean = false
) {
    /** Total perubahan lokal yang belum di-commit (modified/staged + untracked). */
    val totalChangedCount: Int
        get() = dirtyCount + untrackedCount

    /** Menunjukkan apakah working tree bersih tanpa modifikasi lokal. */
    val isClean: Boolean
        get() = dirtyCount == 0 && untrackedCount == 0
}

/**
 * Referensi branch lokal atau remote di dalam satu repositori Git.
 */
@Immutable
data class GitBranchRef(
    val name: String,
    val isRemote: Boolean,
    val tipHash: String,
    val isHead: Boolean,
    val isDefault: Boolean
)

/**
 * Node satu commit dalam graf riwayat Git yang sudah disanitasi.
 */
@Immutable
data class GitCommitNode(
    val hash: String,
    val shortHash: String,
    val parents: List<String>,
    val refs: List<String>,
    val author: String,
    val epochSec: Long,
    val subject: String
)

/**
 * Paket lengkap graf branch dan riwayat commit untuk satu repositori Git.
 */
@Immutable
data class GitRepoGraph(
    val repo: GitRepoSummary,
    val branches: List<GitBranchRef>,
    val commits: List<GitCommitNode>,
    val truncated: Boolean
)

/**
 * Jenis aksi tulis / sinkronisasi Git pada server SSH (Fase 2).
 */
@Immutable
enum class GitActionKind {
    FETCH,
    PULL_FF_ONLY,
    PUSH,
    CLONE
}

/**
 * Hasil terstruktur eksekusi aksi Git jarak jauh (Fetch, Pull, Push, atau Clone).
 */
@Immutable
data class GitActionResult(
    val action: GitActionKind,
    val repoRootPath: String,
    val summary: String,
    val outputLog: String
)

/**
 * Klasifikasi baris `git show --patch` untuk pewarnaan diff di dialog detail commit.
 */
@Immutable
enum class GitDiffLineKind {
    FILE_HEADER,
    HUNK_HEADER,
    ADDED,
    REMOVED,
    CONTEXT,
    META
}

/**
 * Satu baris terklasifikasi dari hasil `git diff` / `git show` commit.
 */
@Immutable
data class GitDiffLine(
    val kind: GitDiffLineKind,
    val text: String
)

/**
 * Ringkasan statistik dan potongan patch terurut untuk satu commit Git (*read-only*).
 */
@Immutable
data class GitCommitDiff(
    val commitHash: String,
    val statSummary: String,
    val lines: List<GitDiffLine>,
    val truncated: Boolean
)
