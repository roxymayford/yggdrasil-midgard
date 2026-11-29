package com.roxymayford.roxterm.ui.git

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.git.GitCommandBuilder
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.GitActionKind
import com.roxymayford.roxterm.domain.model.GitActionResult
import com.roxymayford.roxterm.domain.model.GitCommitDiff
import com.roxymayford.roxterm.domain.model.GitCommitNode
import com.roxymayford.roxterm.domain.model.GitRepoGraph
import com.roxymayford.roxterm.domain.model.GitRepoSummary
import com.roxymayford.roxterm.domain.model.YggdrasilLayout
import com.roxymayford.roxterm.domain.model.YggdrasilLayoutEngine
import com.roxymayford.roxterm.domain.repository.GitRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tab utama pada layar visualisasi repositori Git Yggdrasil.
 */
@Immutable
enum class YggdrasilTab {
    REALMS,
    WORLD_TREE
}

/**
 * Mode tampilan pada tab **World Tree** (kanvas interaktif low-poly atau daftar aksesibel).
 */
@Immutable
enum class YggdrasilTreeViewMode {
    CANVAS,
    LIST
}

/**
 * Permintaan konfirmasi aksi remote Git (`pull --ff-only` atau `push`) sebelum dieksekusi di server.
 */
@Immutable
data class PendingGitAction(
    val action: GitActionKind,
    val repo: GitRepoSummary,
    val setUpstreamIfNeeded: Boolean = false
)

/**
 * State UI terpadu layar **Yggdrasil** (*Nine Realms* + *World Tree* Git Visualizer & Actions).
 */
@Immutable
data class YggdrasilUiState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val activeTab: YggdrasilTab = YggdrasilTab.REALMS,
    val treeViewMode: YggdrasilTreeViewMode = YggdrasilTreeViewMode.CANVAS,
    val repos: List<GitRepoSummary> = emptyList(),
    val isScanning: Boolean = false,
    val selectedRepoPath: String? = null,
    val isLoadingGraph: Boolean = false,
    val graph: GitRepoGraph? = null,
    val layout: YggdrasilLayout? = null,
    val selectedCommit: GitCommitNode? = null,
    val isLoadingCommitDiff: Boolean = false,
    val selectedCommitDiff: GitCommitDiff? = null,
    val commitDiffError: String? = null,
    val runningAction: GitActionKind? = null,
    val runningActionTarget: String? = null,
    val lastActionResult: GitActionResult? = null,
    val isActionLogDialogOpen: Boolean = false,
    val pendingConfirmAction: PendingGitAction? = null,
    val isCloneDialogOpen: Boolean = false,
    val cloneUrlDraft: String = "",
    val cloneParentDirDraft: String = "~",
    val cloneFolderDraft: String = "",
    val cloneShallow: Boolean = false,
    val errorMessage: String? = null,
    val lastScanEpochMs: Long = 0L
)

/**
 * ViewModel pemilik state & siklus hidup pemindaian serta aksi Git (`fetch`, `pull --ff-only`,
 * `push`, `clone`) di server SSH. Menggunakan cache scan `60` detik, pembatalan job eksplisit saat
 * koneksi terputus, serta menjaga satu aksi Git berjalan pada satu waktu.
 */
class YggdrasilViewModel(
    private val gitRepository: GitRepository,
    private val connectionStateMachine: ConnectionStateMachine,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        YggdrasilUiState(connectionState = connectionStateMachine.state.value)
    )
    val uiState: StateFlow<YggdrasilUiState> = _uiState.asStateFlow()

    private var scanJob: Job? = null
    private var graphJob: Job? = null
    private var diffJob: Job? = null
    private var actionJob: Job? = null

    init {
        observeConnectionState()
    }

    private fun observeConnectionState() {
        viewModelScope.launch(dispatchers.main) {
            connectionStateMachine.state.collect { connState ->
                if (connState !is ConnectionState.Connected) {
                    scanJob?.cancel()
                    graphJob?.cancel()
                    diffJob?.cancel()
                    actionJob?.cancel()
                }
                _uiState.update { state ->
                    val connected = connState is ConnectionState.Connected
                    state.copy(
                        connectionState = connState,
                        isScanning = if (connected) state.isScanning else false,
                        isLoadingGraph = if (connected) state.isLoadingGraph else false,
                        isLoadingCommitDiff = if (connected) state.isLoadingCommitDiff else false,
                        runningAction = if (connected) state.runningAction else null,
                        runningActionTarget = if (connected) state.runningActionTarget else null
                    )
                }
            }
        }
    }

    /**
     * Memindai seluruh direktori proyek Git di server dengan menghormati cache `60` detik
     * kecuali bila [force] bernilai `true`.
     */
    fun scanRepositories(force: Boolean = false) {
        if (_uiState.value.connectionState !is ConnectionState.Connected) {
            _uiState.update {
                it.copy(
                    isScanning = false,
                    errorMessage = "SSH belum tersambung. Hubungkan SSH untuk memindai repositori server."
                )
            }
            return
        }

        val current = _uiState.value
        val now = clockMs()
        if (!force &&
            current.repos.isNotEmpty() &&
            current.lastScanEpochMs > 0L &&
            (now - current.lastScanEpochMs) < CACHE_TTL_MS
        ) {
            return
        }

        scanJob?.cancel()
        _uiState.update { it.copy(isScanning = true, errorMessage = null) }

        scanJob = viewModelScope.launch(dispatchers.io) {
            when (val res = gitRepository.scanRepositories()) {
                is SshResult.Success -> {
                    val scannedRepos = res.data
                    val capturedAt = clockMs()
                    _uiState.update { state ->
                        val retainedSelection = state.selectedRepoPath
                            ?.takeIf { path -> scannedRepos.any { it.rootPath == path } }
                        state.copy(
                            repos = scannedRepos,
                            isScanning = false,
                            selectedRepoPath = retainedSelection,
                            lastScanEpochMs = capturedAt,
                            errorMessage = null
                        )
                    }
                }
                is SshResult.Failure -> {
                    _uiState.update { state ->
                        state.copy(
                            isScanning = false,
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    /**
     * Memilih repositori dengan [rootPath], beralih ke tab **World Tree**, dan memuat graf commit
     * (membatalkan pemuatan repositori sebelumnya bila belum selesai).
     */
    fun selectRepository(rootPath: String) {
        val repo = _uiState.value.repos.firstOrNull { it.rootPath == rootPath } ?: return
        if (_uiState.value.connectionState !is ConnectionState.Connected) {
            _uiState.update {
                it.copy(
                    selectedRepoPath = rootPath,
                    activeTab = YggdrasilTab.WORLD_TREE,
                    isLoadingGraph = false,
                    errorMessage = "SSH belum tersambung. Hubungkan SSH untuk memuat graf branch."
                )
            }
            return
        }

        graphJob?.cancel()
        diffJob?.cancel()
        _uiState.update { state ->
            val clearOldGraph = state.graph?.repo?.rootPath != rootPath
            state.copy(
                selectedRepoPath = rootPath,
                activeTab = YggdrasilTab.WORLD_TREE,
                isLoadingGraph = true,
                graph = if (clearOldGraph) null else state.graph,
                layout = if (clearOldGraph) null else state.layout,
                selectedCommit = null,
                isLoadingCommitDiff = false,
                selectedCommitDiff = null,
                commitDiffError = null,
                errorMessage = null
            )
        }

        graphJob = viewModelScope.launch(dispatchers.io) {
            when (val res = gitRepository.loadGraph(repo, GitRepository.DEFAULT_MAX_COMMITS)) {
                is SshResult.Success -> {
                    val loadedGraph = res.data
                    val computedLayout = withContext(dispatchers.default) {
                        YggdrasilLayoutEngine.compute(loadedGraph)
                    }
                    _uiState.update { state ->
                        if (state.selectedRepoPath != rootPath) {
                            state
                        } else {
                            state.copy(
                                isLoadingGraph = false,
                                graph = loadedGraph,
                                layout = computedLayout,
                                errorMessage = null
                            )
                        }
                    }
                }
                is SshResult.Failure -> {
                    _uiState.update { state ->
                        if (state.selectedRepoPath != rootPath) {
                            state
                        } else {
                            state.copy(
                                isLoadingGraph = false,
                                errorMessage = res.message
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Mengganti tab aktif (*Nine Realms* vs *World Tree*) dan otomatis memuat graf repo pertama
     * bila pengguna langsung membuka tab pohon saat repositori sudah terdeteksi.
     */
    fun selectTab(tab: YggdrasilTab) {
        val current = _uiState.value
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == YggdrasilTab.WORLD_TREE) {
            val targetPath = current.selectedRepoPath ?: current.repos.firstOrNull()?.rootPath
            if (targetPath != null) {
                val alreadyLoaded = current.graph?.repo?.rootPath == targetPath && !current.isLoadingGraph
                if (!alreadyLoaded) {
                    selectRepository(targetPath)
                }
            }
        }
    }

    /**
     * Menyegarkan daftar repositori atau graf aktif secara paksa dari server.
     */
    fun refreshActiveView() {
        val current = _uiState.value
        scanRepositories(force = true)
        val activeRepoPath = current.selectedRepoPath
        if (current.activeTab == YggdrasilTab.WORLD_TREE && activeRepoPath != null) {
            selectRepository(activeRepoPath)
        }
    }

    /**
     * Mengubah mode tampilan pohon antara kanvas interaktif dan daftar aksesibel.
     */
    fun setTreeViewMode(mode: YggdrasilTreeViewMode) {
        _uiState.update { it.copy(treeViewMode = mode) }
    }

    /**
     * Memilih satu node commit untuk menampilkan modal detail commit beserta `git diff`.
     */
    fun selectCommit(commit: GitCommitNode) {
        _uiState.update {
            it.copy(
                selectedCommit = commit,
                selectedCommitDiff = null,
                commitDiffError = null
            )
        }
        loadCommitDiffFor(commit)
    }

    /**
     * Memuat ulang patch `git diff` untuk commit yang sedang dibuka di modal detail.
     */
    fun reloadSelectedCommitDiff() {
        val commit = _uiState.value.selectedCommit ?: return
        loadCommitDiffFor(commit)
    }

    /**
     * Menutup modal detail commit dan membatalkan pemuatan diff yang sedang berjalan.
     */
    fun dismissCommitDetail() {
        diffJob?.cancel()
        _uiState.update {
            it.copy(
                selectedCommit = null,
                isLoadingCommitDiff = false,
                selectedCommitDiff = null,
                commitDiffError = null
            )
        }
    }

    private fun loadCommitDiffFor(commit: GitCommitNode) {
        val current = _uiState.value
        val repoPath = current.selectedRepoPath ?: current.graph?.repo?.rootPath
        if (current.connectionState !is ConnectionState.Connected) {
            _uiState.update {
                it.copy(
                    isLoadingCommitDiff = false,
                    commitDiffError = "SSH belum tersambung untuk memuat diff commit."
                )
            }
            return
        }
        if (repoPath == null) {
            _uiState.update {
                it.copy(
                    isLoadingCommitDiff = false,
                    commitDiffError = "Repositori aktif belum dipilih."
                )
            }
            return
        }

        diffJob?.cancel()
        _uiState.update {
            it.copy(
                isLoadingCommitDiff = true,
                selectedCommitDiff = null,
                commitDiffError = null
            )
        }

        diffJob = viewModelScope.launch(dispatchers.io) {
            when (
                val res = gitRepository.loadCommitDiff(
                    rootPath = repoPath,
                    commitHash = commit.hash,
                    maxLines = GitRepository.DEFAULT_MAX_DIFF_LINES
                )
            ) {
                is SshResult.Success -> {
                    _uiState.update { state ->
                        if (state.selectedCommit?.hash != commit.hash) {
                            state
                        } else {
                            state.copy(
                                isLoadingCommitDiff = false,
                                selectedCommitDiff = res.data,
                                commitDiffError = null
                            )
                        }
                    }
                }
                is SshResult.Failure -> {
                    _uiState.update { state ->
                        if (state.selectedCommit?.hash != commit.hash) {
                            state
                        } else {
                            state.copy(
                                isLoadingCommitDiff = false,
                                commitDiffError = res.message
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Menghapus banner pesan error aktif.
     */
    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    /**
     * Menjalankan `git fetch --all --prune` non-destruktif untuk [repo] lalu menyegarkan daftar & graf.
     */
    fun runFetch(repo: GitRepoSummary) {
        runRepoAction(action = GitActionKind.FETCH, repo = repo)
    }

    /**
     * Membuka dialog konfirmasi `git pull --ff-only` untuk [repo].
     */
    fun requestPullConfirmation(repo: GitRepoSummary) {
        _uiState.update {
            it.copy(
                pendingConfirmAction = PendingGitAction(
                    action = GitActionKind.PULL_FF_ONLY,
                    repo = repo,
                    setUpstreamIfNeeded = false
                ),
                errorMessage = null
            )
        }
    }

    /**
     * Membuka dialog konfirmasi `git push` (tanpa force) untuk [repo].
     */
    fun requestPushConfirmation(repo: GitRepoSummary) {
        _uiState.update {
            it.copy(
                pendingConfirmAction = PendingGitAction(
                    action = GitActionKind.PUSH,
                    repo = repo,
                    setUpstreamIfNeeded = repo.upstream == null
                ),
                errorMessage = null
            )
        }
    }

    /**
     * Mengatur opsi `set upstream origin` pada dialog konfirmasi Push.
     */
    fun setPendingUpstreamOption(enabled: Boolean) {
        _uiState.update { state ->
            val current = state.pendingConfirmAction ?: return@update state
            state.copy(pendingConfirmAction = current.copy(setUpstreamIfNeeded = enabled))
        }
    }

    /**
     * Membatalkan dialog konfirmasi Pull/Push.
     */
    fun dismissPendingAction() {
        _uiState.update { it.copy(pendingConfirmAction = null) }
    }

    /**
     * Mengeksekusi aksi Pull/Push yang sedang menunggu konfirmasi pengguna.
     */
    fun confirmPendingAction() {
        val pending = _uiState.value.pendingConfirmAction ?: return
        runRepoAction(
            action = pending.action,
            repo = pending.repo,
            setUpstreamIfNeeded = pending.setUpstreamIfNeeded
        )
    }

    /**
     * Membuka dialog form `git clone` ke server SSH.
     */
    fun openCloneDialog() {
        _uiState.update { it.copy(isCloneDialogOpen = true, errorMessage = null) }
    }

    /**
     * Menutup dialog form `git clone`.
     */
    fun dismissCloneDialog() {
        _uiState.update { it.copy(isCloneDialogOpen = false) }
    }

    fun updateCloneUrl(url: String) {
        _uiState.update { it.copy(cloneUrlDraft = url) }
    }

    fun updateCloneParentDir(dir: String) {
        _uiState.update { it.copy(cloneParentDirDraft = dir) }
    }

    fun updateCloneFolder(folder: String) {
        _uiState.update { it.copy(cloneFolderDraft = folder) }
    }

    fun toggleCloneShallow(shallow: Boolean) {
        _uiState.update { it.copy(cloneShallow = shallow) }
    }

    /**
     * Memvalidasi parameter URL/direktori/folder lalu menjalankan `git clone` di server SSH,
     * memindai ulang daftar repo, dan menyorot repositori hasil clone.
     */
    fun submitClone() {
        if (_uiState.value.connectionState !is ConnectionState.Connected) {
            _uiState.update {
                it.copy(
                    errorMessage = "SSH belum tersambung. Hubungkan SSH untuk menjalankan clone."
                )
            }
            return
        }
        if (actionJob?.isActive == true) return

        val snapshot = _uiState.value
        val safeUrl: String
        val safeParent: String
        val safeFolder: String?
        try {
            safeUrl = GitCommandBuilder.validateCloneUrl(snapshot.cloneUrlDraft)
            safeParent = GitCommandBuilder.validateCloneParentDir(snapshot.cloneParentDirDraft)
            safeFolder = snapshot.cloneFolderDraft.trim().takeIf { it.isNotEmpty() }?.let {
                GitCommandBuilder.validateCloneFolderName(it)
            }
        } catch (ex: IllegalArgumentException) {
            _uiState.update {
                it.copy(errorMessage = ex.message ?: "Parameter clone Git tidak valid.")
            }
            return
        }

        val targetLabel = safeFolder ?: GitCommandBuilder.suggestFolderNameFromUrl(safeUrl)
        _uiState.update {
            it.copy(
                isCloneDialogOpen = false,
                runningAction = GitActionKind.CLONE,
                runningActionTarget = targetLabel,
                errorMessage = null
            )
        }

        actionJob = viewModelScope.launch(dispatchers.io) {
            when (
                val res = gitRepository.cloneRepository(
                    repoUrl = safeUrl,
                    parentDir = safeParent,
                    targetFolderName = safeFolder,
                    shallow = snapshot.cloneShallow
                )
            ) {
                is SshResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            runningAction = null,
                            runningActionTarget = null,
                            errorMessage = res.message
                        )
                    }
                }
                is SshResult.Success -> {
                    val actionResult = res.data
                    refreshAfterAction(
                        preferredSelectRoot = actionResult.repoRootPath,
                        reloadGraph = true
                    )
                    _uiState.update { state ->
                        state.copy(
                            runningAction = null,
                            runningActionTarget = null,
                            lastActionResult = actionResult,
                            cloneUrlDraft = "",
                            cloneFolderDraft = "",
                            errorMessage = null
                        )
                    }
                }
            }
        }
    }

    /**
     * Membuka dialog log lengkap hasil aksi Git terakhir.
     */
    fun openActionLogDialog() {
        if (_uiState.value.lastActionResult != null) {
            _uiState.update { it.copy(isActionLogDialogOpen = true) }
        }
    }

    /**
     * Menutup dialog log hasil aksi Git.
     */
    fun dismissActionLogDialog() {
        _uiState.update { it.copy(isActionLogDialogOpen = false) }
    }

    /**
     * Menutup banner hasil aksi Git terakhir.
     */
    fun dismissActionResult() {
        _uiState.update { it.copy(lastActionResult = null, isActionLogDialogOpen = false) }
    }

    private fun runRepoAction(
        action: GitActionKind,
        repo: GitRepoSummary,
        setUpstreamIfNeeded: Boolean = false
    ) {
        if (_uiState.value.connectionState !is ConnectionState.Connected) {
            _uiState.update {
                it.copy(
                    pendingConfirmAction = null,
                    errorMessage = "SSH belum tersambung. Hubungkan SSH untuk menjalankan aksi Git."
                )
            }
            return
        }
        if (actionJob?.isActive == true) return

        _uiState.update {
            it.copy(
                pendingConfirmAction = null,
                runningAction = action,
                runningActionTarget = repo.displayName,
                errorMessage = null
            )
        }

        actionJob = viewModelScope.launch(dispatchers.io) {
            val res = when (action) {
                GitActionKind.FETCH -> gitRepository.fetch(repo.rootPath)
                GitActionKind.PULL_FF_ONLY -> gitRepository.pullFastForwardOnly(repo.rootPath)
                GitActionKind.PUSH -> gitRepository.push(repo.rootPath, setUpstreamIfNeeded)
                GitActionKind.CLONE -> SshResult.Failure.CommandRejected("Gunakan dialog Clone.")
            }

            when (res) {
                is SshResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            runningAction = null,
                            runningActionTarget = null,
                            errorMessage = res.message
                        )
                    }
                }
                is SshResult.Success -> {
                    val shouldReloadGraph = _uiState.value.selectedRepoPath == repo.rootPath ||
                        _uiState.value.graph?.repo?.rootPath == repo.rootPath
                    refreshAfterAction(
                        preferredSelectRoot = repo.rootPath,
                        reloadGraph = shouldReloadGraph,
                        fallbackRepo = repo
                    )
                    _uiState.update {
                        it.copy(
                            runningAction = null,
                            runningActionTarget = null,
                            lastActionResult = res.data,
                            errorMessage = null
                        )
                    }
                }
            }
        }
    }

    private suspend fun refreshAfterAction(
        preferredSelectRoot: String,
        reloadGraph: Boolean,
        fallbackRepo: GitRepoSummary? = null
    ) {
        scanJob?.cancel()
        var targetRepo: GitRepoSummary? = fallbackRepo
        val scanRes = gitRepository.scanRepositories()
        if (scanRes is SshResult.Success) {
            val scannedRepos = scanRes.data
            val capturedAt = clockMs()
            targetRepo = scannedRepos.firstOrNull { it.rootPath == preferredSelectRoot } ?: fallbackRepo
            _uiState.update { state ->
                val resolvedSelection = scannedRepos
                    .firstOrNull { it.rootPath == preferredSelectRoot }
                    ?.rootPath
                    ?: state.selectedRepoPath?.takeIf { path -> scannedRepos.any { it.rootPath == path } }
                state.copy(
                    repos = scannedRepos,
                    selectedRepoPath = resolvedSelection,
                    lastScanEpochMs = capturedAt
                )
            }
        }

        if (reloadGraph && targetRepo != null) {
            graphJob?.cancel()
            val graphRes = gitRepository.loadGraph(targetRepo, GitRepository.DEFAULT_MAX_COMMITS)
            if (graphRes is SshResult.Success) {
                val loadedGraph = graphRes.data
                val computedLayout = withContext(dispatchers.default) {
                    YggdrasilLayoutEngine.compute(loadedGraph)
                }
                _uiState.update { state ->
                    if (state.selectedRepoPath != null && state.selectedRepoPath != targetRepo.rootPath) {
                        state
                    } else {
                        state.copy(
                            selectedRepoPath = targetRepo.rootPath,
                            graph = loadedGraph,
                            layout = computedLayout,
                            isLoadingGraph = false
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val CACHE_TTL_MS = 60_000L

        /**
         * Membangun [ViewModelProvider.Factory] dengan injeksi dependensi tunggal milik aplikasi.
         */
        fun provideFactory(
            gitRepository: GitRepository,
            connectionStateMachine: ConnectionStateMachine,
            dispatchers: AppDispatchers = DefaultAppDispatchers
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(YggdrasilViewModel::class.java)) {
                        "Kelas ViewModel tidak didukung: ${modelClass.name}"
                    }
                    return YggdrasilViewModel(
                        gitRepository = gitRepository,
                        connectionStateMachine = connectionStateMachine,
                        dispatchers = dispatchers
                    ) as T
                }
            }
        }
    }
}
