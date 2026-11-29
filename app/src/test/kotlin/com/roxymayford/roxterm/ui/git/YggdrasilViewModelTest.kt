package com.roxymayford.roxterm.ui.git

import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.data.ssh.ConnectionTransport
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.GitActionKind
import com.roxymayford.roxterm.domain.model.GitActionResult
import com.roxymayford.roxterm.domain.model.GitBranchRef
import com.roxymayford.roxterm.domain.model.GitCommitDiff
import com.roxymayford.roxterm.domain.model.GitCommitNode
import com.roxymayford.roxterm.domain.model.GitDiffLine
import com.roxymayford.roxterm.domain.model.GitDiffLineKind
import com.roxymayford.roxterm.domain.model.GitRepoGraph
import com.roxymayford.roxterm.domain.model.GitRepoSummary
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.GitRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class YggdrasilViewModelTest {

    private class FakeGitRepository(
        private val onScan: suspend () -> SshResult<List<GitRepoSummary>>,
        private val onLoadGraph: suspend (GitRepoSummary, Int) -> SshResult<GitRepoGraph>,
        private val onFetch: suspend (String) -> SshResult<GitActionResult> = { path ->
            SshResult.Success(GitActionResult(GitActionKind.FETCH, path, "Fetch selesai.", "ok"))
        },
        private val onPull: suspend (String) -> SshResult<GitActionResult> = { path ->
            SshResult.Success(GitActionResult(GitActionKind.PULL_FF_ONLY, path, "Pull berhasil.", "Fast-forward"))
        },
        private val onPush: suspend (String, Boolean) -> SshResult<GitActionResult> = { path, _ ->
            SshResult.Success(GitActionResult(GitActionKind.PUSH, path, "Push berhasil.", "main -> main"))
        },
        private val onClone: suspend (String, String, String?, Boolean) -> SshResult<GitActionResult> = { _, _, _, _ ->
            SshResult.Success(GitActionResult(GitActionKind.CLONE, "/home/ubuntu/cloned", "Clone selesai.", "done"))
        },
        private val onLoadDiff: suspend (String, String, Int) -> SshResult<GitCommitDiff> = { _, hash, _ ->
            SshResult.Success(GitCommitDiff(hash, "1 file changed", emptyList(), false))
        }
    ) : GitRepository {
        var scanCalls = 0
        var loadCalls = 0
        var diffCalls = 0
        var fetchCalls = 0
        var pullCalls = 0
        var pushCalls = 0
        var cloneCalls = 0

        override suspend fun scanRepositories(): SshResult<List<GitRepoSummary>> {
            scanCalls++
            return onScan()
        }

        override suspend fun loadGraph(repo: GitRepoSummary, maxCommits: Int): SshResult<GitRepoGraph> {
            loadCalls++
            return onLoadGraph(repo, maxCommits)
        }

        override suspend fun loadCommitDiff(
            rootPath: String,
            commitHash: String,
            maxLines: Int
        ): SshResult<GitCommitDiff> {
            diffCalls++
            return onLoadDiff(rootPath, commitHash, maxLines)
        }

        override suspend fun fetch(rootPath: String): SshResult<GitActionResult> {
            fetchCalls++
            return onFetch(rootPath)
        }

        override suspend fun pullFastForwardOnly(rootPath: String): SshResult<GitActionResult> {
            pullCalls++
            return onPull(rootPath)
        }

        override suspend fun push(rootPath: String, setUpstreamIfNeeded: Boolean): SshResult<GitActionResult> {
            pushCalls++
            return onPush(rootPath, setUpstreamIfNeeded)
        }

        override suspend fun cloneRepository(
            repoUrl: String,
            parentDir: String,
            targetFolderName: String?,
            shallow: Boolean
        ): SshResult<GitActionResult> {
            cloneCalls++
            return onClone(repoUrl, parentDir, targetFolderName, shallow)
        }
    }

    private fun TestScope.testDispatchers(): AppDispatchers {
        val d = StandardTestDispatcher(testScheduler)
        return object : AppDispatchers {
            override val io: CoroutineDispatcher = d
            override val default: CoroutineDispatcher = d
            override val main: CoroutineDispatcher = d
        }
    }

    private fun TestScope.connectedMachine(dispatchers: AppDispatchers): ConnectionStateMachine {
        val transport = object : ConnectionTransport {
            override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)
            override suspend fun disconnect() = Unit
        }
        return ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = dispatchers,
            jitterProvider = { 0L }
        )
    }

    private fun repo(name: String, path: String) = GitRepoSummary(
        rootPath = path,
        displayPath = path.replace("/home/ubuntu", "~"),
        displayName = name,
        headBranch = "main",
        headCommitShort = "abc1234",
        defaultBranch = "main",
        upstream = "origin/main",
        ahead = 0,
        behind = 0,
        dirtyCount = 0,
        untrackedCount = 0,
        localBranchCount = 1,
        remoteBranchCount = 1,
        lastCommitEpochSec = 1000L
    )

    @Test
    fun `scans repositories with 60s cache and allows forced refresh`() = runTest {
        val dispatchers = testDispatchers()
        Dispatchers.setMain(dispatchers.main)
        val machine = connectedMachine(dispatchers)
        machine.adoptConnectedSession(SshProfile(host = "100.64.0.1", port = 22, username = "ubuntu"))
        assertTrue(machine.state.value is ConnectionState.Connected)

        var fakeNow = 10_000L
        val r1 = repo("Yggdrasil", "/home/ubuntu/RoxTerm")
        val fakeGit = FakeGitRepository(
            onScan = { SshResult.Success(listOf(r1)) },
            onLoadGraph = { r, _ -> SshResult.Success(GitRepoGraph(r, emptyList(), emptyList(), false)) }
        )

        val vm = YggdrasilViewModel(
            gitRepository = fakeGit,
            connectionStateMachine = machine,
            dispatchers = dispatchers,
            clockMs = { fakeNow }
        )
        try {
            advanceUntilIdle()

            vm.scanRepositories(force = false)
            advanceUntilIdle()
            assertEquals(1, fakeGit.scanCalls)
            assertEquals(1, vm.uiState.value.repos.size)
            assertNull(vm.uiState.value.errorMessage)

            // Dalam 60 detik, panggilan non-force memakai cache.
            fakeNow += 30_000L
            vm.scanRepositories(force = false)
            advanceUntilIdle()
            assertEquals(1, fakeGit.scanCalls)

            // force = true tetap memicu pemindaian baru.
            vm.scanRepositories(force = true)
            advanceUntilIdle()
            assertEquals(2, fakeGit.scanCalls)
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `cancels previous graph job when switching repositories quickly`() = runTest {
        val dispatchers = testDispatchers()
        Dispatchers.setMain(dispatchers.main)
        val machine = connectedMachine(dispatchers)
        machine.adoptConnectedSession(SshProfile(host = "100.64.0.1", port = 22, username = "ubuntu"))
        assertTrue(machine.state.value is ConnectionState.Connected)

        val r1 = repo("RepoA", "/home/ubuntu/RepoA")
        val r2 = repo("RepoB", "/home/ubuntu/RepoB")
        val gateA = CompletableDeferred<SshResult<GitRepoGraph>>()

        val fakeGit = FakeGitRepository(
            onScan = { SshResult.Success(listOf(r1, r2)) },
            onLoadGraph = { r, _ ->
                if (r.rootPath == r1.rootPath) {
                    gateA.await()
                } else {
                    SshResult.Success(
                        GitRepoGraph(
                            repo = r,
                            branches = listOf(GitBranchRef("main", false, "b1", isHead = true, isDefault = true)),
                            commits = listOf(GitCommitNode("b1", "b1", emptyList(), listOf("main"), "Roxy", 200L, "repo B")),
                            truncated = false
                        )
                    )
                }
            }
        )

        val vm = YggdrasilViewModel(
            gitRepository = fakeGit,
            connectionStateMachine = machine,
            dispatchers = dispatchers
        )
        try {
            advanceUntilIdle()
            vm.scanRepositories(force = true)
            advanceUntilIdle()

            vm.selectRepository(r1.rootPath)
            vm.selectRepository(r2.rootPath)
            advanceUntilIdle()

            assertEquals(r2.rootPath, vm.uiState.value.selectedRepoPath)
            assertFalse(vm.uiState.value.isLoadingGraph)
            assertNotNull(vm.uiState.value.layout)
            assertEquals(r2.rootPath, vm.uiState.value.graph?.repo?.rootPath)
        } finally {
            gateA.cancel()
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `surfaces error when offline and cancels loading on disconnect`() = runTest {
        val dispatchers = testDispatchers()
        Dispatchers.setMain(dispatchers.main)
        val machine = connectedMachine(dispatchers)
        val r1 = repo("Yggdrasil", "/home/ubuntu/RoxTerm")
        val gate = CompletableDeferred<SshResult<GitRepoGraph>>()
        val fakeGit = FakeGitRepository(
            onScan = { SshResult.Success(listOf(r1)) },
            onLoadGraph = { _, _ -> gate.await() }
        )

        val vm = YggdrasilViewModel(
            gitRepository = fakeGit,
            connectionStateMachine = machine,
            dispatchers = dispatchers
        )
        try {
            advanceUntilIdle()

            vm.scanRepositories(force = false)
            advanceUntilIdle()
            assertFalse(vm.uiState.value.isScanning)
            assertTrue(vm.uiState.value.errorMessage?.contains("SSH") == true)

            machine.adoptConnectedSession(SshProfile(host = "100.64.0.1", port = 22, username = "ubuntu"))
            advanceUntilIdle()

            vm.scanRepositories(force = true)
            advanceUntilIdle()

            vm.selectRepository(r1.rootPath)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.isLoadingGraph)

            machine.disconnect()
            advanceUntilIdle()
            assertFalse(vm.uiState.value.isLoadingGraph)
            assertTrue(vm.uiState.value.connectionState is ConnectionState.Disconnected)
        } finally {
            gate.cancel()
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `executes fetch, confirmed pull and push, refreshes repo and graph, and runs clone flow`() = runTest {
        val dispatchers = testDispatchers()
        Dispatchers.setMain(dispatchers.main)
        val machine = connectedMachine(dispatchers)
        machine.adoptConnectedSession(SshProfile(host = "100.64.0.1", port = 22, username = "ubuntu"))

        val baseRepo = repo("Yggdrasil", "/home/ubuntu/RoxTerm")
        val clonedRepo = repo("Anelinda", "/home/ubuntu/Anelinda")
        var includeCloned = false

        val fakeGit = FakeGitRepository(
            onScan = {
                if (includeCloned) {
                    SshResult.Success(listOf(baseRepo, clonedRepo))
                } else {
                    SshResult.Success(listOf(baseRepo))
                }
            },
            onLoadGraph = { r, _ ->
                SshResult.Success(
                    GitRepoGraph(
                        repo = r,
                        branches = listOf(GitBranchRef("main", false, "c1", isHead = true, isDefault = true)),
                        commits = listOf(GitCommitNode("c1", "c1", emptyList(), listOf("main"), "Roxy", 100L, "sync")),
                        truncated = false
                    )
                )
            },
            onClone = { _, _, _, _ ->
                includeCloned = true
                SshResult.Success(GitActionResult(GitActionKind.CLONE, clonedRepo.rootPath, "Clone Anelinda selesai.", "done"))
            }
        )

        val vm = YggdrasilViewModel(
            gitRepository = fakeGit,
            connectionStateMachine = machine,
            dispatchers = dispatchers
        )
        try {
            advanceUntilIdle()
            vm.scanRepositories(force = true)
            advanceUntilIdle()
            vm.selectRepository(baseRepo.rootPath)
            advanceUntilIdle()
            val scansBefore = fakeGit.scanCalls
            val loadsBefore = fakeGit.loadCalls

            vm.runFetch(baseRepo)
            advanceUntilIdle()
            assertEquals(1, fakeGit.fetchCalls)
            assertEquals(scansBefore + 1, fakeGit.scanCalls)
            assertEquals(loadsBefore + 1, fakeGit.loadCalls)
            assertEquals(GitActionKind.FETCH, vm.uiState.value.lastActionResult?.action)

            vm.requestPullConfirmation(baseRepo)
            assertEquals(GitActionKind.PULL_FF_ONLY, vm.uiState.value.pendingConfirmAction?.action)
            vm.confirmPendingAction()
            advanceUntilIdle()
            assertEquals(1, fakeGit.pullCalls)
            assertNull(vm.uiState.value.pendingConfirmAction)

            vm.requestPushConfirmation(baseRepo.copy(upstream = null))
            assertTrue(vm.uiState.value.pendingConfirmAction?.setUpstreamIfNeeded == true)
            vm.confirmPendingAction()
            advanceUntilIdle()
            assertEquals(1, fakeGit.pushCalls)

            vm.openCloneDialog()
            assertTrue(vm.uiState.value.isCloneDialogOpen)
            vm.updateCloneUrl("https://github.com/roxymayford/Anelinda.git")
            vm.updateCloneParentDir("~")
            vm.toggleCloneShallow(true)
            vm.submitClone()
            advanceUntilIdle()

            assertEquals(1, fakeGit.cloneCalls)
            assertFalse(vm.uiState.value.isCloneDialogOpen)
            assertEquals(clonedRepo.rootPath, vm.uiState.value.selectedRepoPath)
            assertEquals(2, vm.uiState.value.repos.size)
            assertNull(vm.uiState.value.runningAction)
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `cancels in-flight git action when SSH disconnects`() = runTest {
        val dispatchers = testDispatchers()
        Dispatchers.setMain(dispatchers.main)
        val machine = connectedMachine(dispatchers)
        machine.adoptConnectedSession(SshProfile(host = "100.64.0.1", port = 22, username = "ubuntu"))

        val baseRepo = repo("Yggdrasil", "/home/ubuntu/RoxTerm")
        val actionGate = CompletableDeferred<SshResult<GitActionResult>>()
        val fakeGit = FakeGitRepository(
            onScan = { SshResult.Success(listOf(baseRepo)) },
            onLoadGraph = { r, _ -> SshResult.Success(GitRepoGraph(r, emptyList(), emptyList(), false)) },
            onFetch = { _ -> actionGate.await() }
        )

        val vm = YggdrasilViewModel(
            gitRepository = fakeGit,
            connectionStateMachine = machine,
            dispatchers = dispatchers
        )
        try {
            advanceUntilIdle()
            vm.scanRepositories(force = true)
            advanceUntilIdle()

            vm.runFetch(baseRepo)
            advanceUntilIdle()
            assertEquals(GitActionKind.FETCH, vm.uiState.value.runningAction)

            machine.disconnect()
            advanceUntilIdle()
            assertNull(vm.uiState.value.runningAction)
            assertNull(vm.uiState.value.runningActionTarget)
        } finally {
            actionGate.cancel()
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `loads commit diff on selectCommit, clears on dismiss, and cancels on disconnect`() = runTest {
        val dispatchers = testDispatchers()
        Dispatchers.setMain(dispatchers.main)
        val machine = connectedMachine(dispatchers)
        machine.adoptConnectedSession(SshProfile(host = "100.64.0.1", port = 22, username = "ubuntu"))

        val r1 = repo("Yggdrasil", "/home/ubuntu/RoxTerm")
        val commit1 = GitCommitNode("1111111", "1111111", emptyList(), listOf("main"), "Roxy", 100L, "first")
        val commit2 = GitCommitNode("2222222", "2222222", emptyList(), listOf("main"), "Roxy", 200L, "second")
        val slowGate = CompletableDeferred<SshResult<GitCommitDiff>>()

        val fakeGit = FakeGitRepository(
            onScan = { SshResult.Success(listOf(r1)) },
            onLoadGraph = { r, _ -> SshResult.Success(GitRepoGraph(r, emptyList(), listOf(commit1, commit2), false)) },
            onLoadDiff = { _, hash, _ ->
                if (hash == commit2.hash) {
                    slowGate.await()
                } else {
                    SshResult.Success(
                        GitCommitDiff(
                            commitHash = hash,
                            statSummary = "Foo.kt | 2 +-",
                            lines = listOf(GitDiffLine(GitDiffLineKind.ADDED, "+val x = 1")),
                            truncated = false
                        )
                    )
                }
            }
        )

        val vm = YggdrasilViewModel(
            gitRepository = fakeGit,
            connectionStateMachine = machine,
            dispatchers = dispatchers
        )
        try {
            advanceUntilIdle()
            vm.scanRepositories(force = true)
            advanceUntilIdle()
            vm.selectRepository(r1.rootPath)
            advanceUntilIdle()

            vm.selectCommit(commit1)
            advanceUntilIdle()
            assertEquals(1, fakeGit.diffCalls)
            assertFalse(vm.uiState.value.isLoadingCommitDiff)
            assertEquals(commit1.hash, vm.uiState.value.selectedCommitDiff?.commitHash)

            vm.dismissCommitDetail()
            assertNull(vm.uiState.value.selectedCommit)
            assertNull(vm.uiState.value.selectedCommitDiff)

            vm.selectCommit(commit2)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.isLoadingCommitDiff)

            machine.disconnect()
            advanceUntilIdle()
            assertFalse(vm.uiState.value.isLoadingCommitDiff)
        } finally {
            slowGate.cancel()
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }
}
