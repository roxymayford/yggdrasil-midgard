package com.roxymayford.roxterm.data.git

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.GitActionKind
import com.roxymayford.roxterm.domain.model.GitActionResult
import com.roxymayford.roxterm.domain.model.GitCommitDiff
import com.roxymayford.roxterm.domain.model.GitRepoGraph
import com.roxymayford.roxterm.domain.model.GitRepoSummary
import com.roxymayford.roxterm.domain.repository.GitRepository
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.withContext

/**
 * Implementasi [GitRepository] di atas saluran `exec` [SshRepository].
 * Menolak eksekusi bila tidak ada koneksi aktif, input tidak lolos validasi, atau biner `git`
 * belum terpasang di server.
 */
class GitClientImpl(
    private val sshRepository: SshRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) : GitRepository {

    override suspend fun scanRepositories(): SshResult<List<GitRepoSummary>> {
        return withContext(dispatchers.io) {
            val cmd = GitCommandBuilder.buildScanRepositoriesCommand()
            when (val res = sshRepository.execCommand(cmd, timeoutSeconds = SCAN_TIMEOUT_SECONDS)) {
                is SshResult.Failure -> {
                    SafeLogger.w(TAG, "Pemindaian repositori Git gagal: ${res.message}")
                    res
                }
                is SshResult.Success -> {
                    if (GitOutputParser.isGitMissing(res.data)) {
                        SshResult.Failure.CommandRejected(
                            "Perintah 'git' belum terpasang di server SSH."
                        )
                    } else {
                        SshResult.Success(GitOutputParser.parseScanOutput(res.data))
                    }
                }
            }
        }
    }

    override suspend fun loadGraph(
        repo: GitRepoSummary,
        maxCommits: Int
    ): SshResult<GitRepoGraph> {
        return withContext(dispatchers.io) {
            val cmd = try {
                GitCommandBuilder.buildLoadGraphCommand(
                    rootPath = repo.rootPath,
                    maxCommits = maxCommits
                )
            } catch (ex: IllegalArgumentException) {
                return@withContext SshResult.Failure.CommandRejected(
                    ex.message ?: "Path repositori Git tidak valid."
                )
            }

            when (val res = sshRepository.execCommand(cmd, timeoutSeconds = GRAPH_TIMEOUT_SECONDS)) {
                is SshResult.Failure -> {
                    SafeLogger.w(TAG, "Pemuatan graf Git gagal: ${res.message}")
                    res
                }
                is SshResult.Success -> {
                    if (GitOutputParser.isGitMissing(res.data)) {
                        SshResult.Failure.CommandRejected(
                            "Perintah 'git' belum terpasang di server SSH."
                        )
                    } else {
                        SshResult.Success(
                            GitOutputParser.parseGraphOutput(
                                repo = repo,
                                rawOutput = res.data,
                                maxCommits = maxCommits
                            )
                        )
                    }
                }
            }
        }
    }

    override suspend fun loadCommitDiff(
        rootPath: String,
        commitHash: String,
        maxLines: Int
    ): SshResult<GitCommitDiff> {
        return withContext(dispatchers.io) {
            val cmd = try {
                GitCommandBuilder.buildLoadCommitDiffCommand(
                    rootPath = rootPath,
                    commitHash = commitHash,
                    maxLines = maxLines
                )
            } catch (ex: IllegalArgumentException) {
                return@withContext SshResult.Failure.CommandRejected(
                    ex.message ?: "Parameter commit diff tidak valid."
                )
            }

            when (val res = sshRepository.execCommand(cmd, timeoutSeconds = GRAPH_TIMEOUT_SECONDS)) {
                is SshResult.Failure -> {
                    SafeLogger.w(TAG, "Pemuatan commit diff gagal: ${res.message}")
                    res
                }
                is SshResult.Success -> {
                    if (GitOutputParser.isGitMissing(res.data)) {
                        SshResult.Failure.CommandRejected(
                            "Perintah 'git' belum terpasang di server SSH."
                        )
                    } else {
                        SshResult.Success(
                            GitOutputParser.parseCommitDiffOutput(
                                commitHash = commitHash,
                                rawOutput = res.data,
                                maxLines = maxLines
                            )
                        )
                    }
                }
            }
        }
    }

    override suspend fun fetch(rootPath: String): SshResult<GitActionResult> {
        return executeRepoAction(
            action = GitActionKind.FETCH,
            rootPath = rootPath,
            buildCommand = { GitCommandBuilder.buildFetchCommand(rootPath) },
            successSummary = { cleanLog ->
                if (cleanLog.isEmpty()) "Fetch selesai: semua remote sudah mutakhir." else "Fetch remote selesai."
            }
        )
    }

    override suspend fun pullFastForwardOnly(rootPath: String): SshResult<GitActionResult> {
        return executeRepoAction(
            action = GitActionKind.PULL_FF_ONLY,
            rootPath = rootPath,
            buildCommand = { GitCommandBuilder.buildPullFastForwardCommand(rootPath) },
            successSummary = { cleanLog ->
                if (cleanLog.contains("Already up to date", ignoreCase = true)) {
                    "Pull selesai: branch sudah mutakhir."
                } else {
                    "Pull fast forward berhasil."
                }
            }
        )
    }

    override suspend fun push(
        rootPath: String,
        setUpstreamIfNeeded: Boolean
    ): SshResult<GitActionResult> {
        return executeRepoAction(
            action = GitActionKind.PUSH,
            rootPath = rootPath,
            buildCommand = {
                GitCommandBuilder.buildPushCommand(
                    rootPath = rootPath,
                    setUpstreamIfNeeded = setUpstreamIfNeeded
                )
            },
            successSummary = { cleanLog ->
                if (cleanLog.contains("Everything up-to-date", ignoreCase = true)) {
                    "Push selesai: remote sudah sama dengan lokal."
                } else {
                    "Push ke remote berhasil."
                }
            }
        )
    }

    override suspend fun cloneRepository(
        repoUrl: String,
        parentDir: String,
        targetFolderName: String?,
        shallow: Boolean
    ): SshResult<GitActionResult> {
        return withContext(dispatchers.io) {
            val cmd = try {
                GitCommandBuilder.buildCloneCommand(
                    repoUrl = repoUrl,
                    parentDir = parentDir,
                    targetFolderName = targetFolderName,
                    shallow = shallow
                )
            } catch (ex: IllegalArgumentException) {
                return@withContext SshResult.Failure.CommandRejected(
                    ex.message ?: "Parameter clone Git tidak valid."
                )
            }

            when (val res = sshRepository.execCommand(cmd, timeoutSeconds = ACTION_TIMEOUT_SECONDS)) {
                is SshResult.Failure -> {
                    val formatted = GitOutputParser.formatActionError(GitActionKind.CLONE, res.message)
                    SafeLogger.w(TAG, "Git clone gagal (${res.javaClass.simpleName})")
                    mapFailureWithFormattedMessage(res, formatted)
                }
                is SshResult.Success -> {
                    if (GitOutputParser.isGitMissing(res.data)) {
                        SshResult.Failure.CommandRejected("Perintah 'git' belum terpasang di server SSH.")
                    } else {
                        val clonedRoot = GitOutputParser.parseCloneRootPath(res.data)
                            ?: GitCommandBuilder.suggestFolderNameFromUrl(repoUrl)
                        val cleanLog = GitOutputParser.sanitizeActionOutput(res.data)
                        val folderLabel = clonedRoot.substringAfterLast('/').ifEmpty { clonedRoot }
                        SshResult.Success(
                            GitActionResult(
                                action = GitActionKind.CLONE,
                                repoRootPath = clonedRoot,
                                summary = "Clone $folderLabel selesai.",
                                outputLog = cleanLog
                            )
                        )
                    }
                }
            }
        }
    }

    private suspend fun executeRepoAction(
        action: GitActionKind,
        rootPath: String,
        buildCommand: () -> String,
        successSummary: (cleanLog: String) -> String
    ): SshResult<GitActionResult> {
        return withContext(dispatchers.io) {
            val cmd = try {
                buildCommand()
            } catch (ex: IllegalArgumentException) {
                return@withContext SshResult.Failure.CommandRejected(
                    ex.message ?: "Path repositori Git tidak valid."
                )
            }

            when (val res = sshRepository.execCommand(cmd, timeoutSeconds = ACTION_TIMEOUT_SECONDS)) {
                is SshResult.Failure -> {
                    val formatted = GitOutputParser.formatActionError(action, res.message)
                    SafeLogger.w(TAG, "Aksi Git ${action.name} gagal: $formatted")
                    mapFailureWithFormattedMessage(res, formatted)
                }
                is SshResult.Success -> {
                    if (GitOutputParser.isGitMissing(res.data)) {
                        SshResult.Failure.CommandRejected("Perintah 'git' belum terpasang di server SSH.")
                    } else {
                        val cleanLog = GitOutputParser.sanitizeActionOutput(res.data)
                        SshResult.Success(
                            GitActionResult(
                                action = action,
                                repoRootPath = rootPath,
                                summary = successSummary(cleanLog),
                                outputLog = cleanLog
                            )
                        )
                    }
                }
            }
        }
    }

    private fun mapFailureWithFormattedMessage(
        original: SshResult.Failure,
        formattedMessage: String
    ): SshResult.Failure {
        return when (original) {
            is SshResult.Failure.NetworkUnreachable -> SshResult.Failure.NetworkUnreachable(formattedMessage)
            is SshResult.Failure.AuthenticationFailed -> SshResult.Failure.AuthenticationFailed(formattedMessage)
            is SshResult.Failure.HostKeyUntrusted -> original
            is SshResult.Failure.HostKeyMismatch -> original
            is SshResult.Failure.CommandRejected -> SshResult.Failure.CommandRejected(formattedMessage)
            is SshResult.Failure.UnknownError -> SshResult.Failure.UnknownError(formattedMessage)
        }
    }

    companion object {
        private const val TAG = "GitClientImpl"
        private const val SCAN_TIMEOUT_SECONDS = 30L
        private const val GRAPH_TIMEOUT_SECONDS = 20L
        private const val ACTION_TIMEOUT_SECONDS = 60L
    }
}
