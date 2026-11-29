package com.roxymayford.roxterm.ui.export

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.data.export.ArchivePreviewFetchOutcome
import com.roxymayford.roxterm.data.export.DownloadManager
import com.roxymayford.roxterm.data.export.E4PreviewRoute
import com.roxymayford.roxterm.data.export.FolderExpansionOutcome
import com.roxymayford.roxterm.data.export.ImagePreviewFetchOutcome
import com.roxymayford.roxterm.data.export.MediaPreviewPolicy
import com.roxymayford.roxterm.data.export.OutboxBrowseRequest
import com.roxymayford.roxterm.data.export.OutboxBrowser
import com.roxymayford.roxterm.data.export.PdfPreviewFetchOutcome
import com.roxymayford.roxterm.data.export.PreviewService
import com.roxymayford.roxterm.data.export.ServerZipEnqueueOutcome
import com.roxymayford.roxterm.data.export.TextPreviewFetchOutcome
import com.roxymayford.roxterm.data.export.VideoPreviewFetchOutcome
import com.roxymayford.roxterm.data.local.ExportPreferencesDataStore
import com.roxymayford.roxterm.data.upload.TmuxSender
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ChatDeliveryStatus
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.model.DownloadState
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import com.roxymayford.roxterm.domain.model.ExportErrorCatalog
import com.roxymayford.roxterm.domain.model.ExportPreferencesState
import com.roxymayford.roxterm.domain.model.ExportRetentionBannerPolicy
import com.roxymayford.roxterm.domain.model.ExportRetentionBannerState
import com.roxymayford.roxterm.domain.model.OutboxEntry
import com.roxymayford.roxterm.domain.model.OutboxInstructionBuilder
import com.roxymayford.roxterm.domain.model.OutboxListingPage
import com.roxymayford.roxterm.domain.model.OutboxPreviewState
import com.roxymayford.roxterm.domain.model.OutboxRootKind
import com.roxymayford.roxterm.domain.model.OutboxSortOrder
import com.roxymayford.roxterm.domain.model.OutboxTypeFilter
import com.roxymayford.roxterm.domain.model.PreviewQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.ZipOptionPolicy
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Tab sumber direktori yang dapat dibuka dari layar Outbox.
 */
@Immutable
sealed interface OutboxSourceTab {
    val tabKey: String
    val label: String
    val rootKind: OutboxRootKind

    data class AgentOutbox(val sessionName: String) : OutboxSourceTab {
        override val tabKey: String = "agent:$sessionName"
        override val label: String = sessionName
        override val rootKind: OutboxRootKind = OutboxRootKind.AGENT_OUTBOX
    }

    data object AllOutbox : OutboxSourceTab {
        override val tabKey: String = "all_outbox"
        override val label: String = "Semua"
        override val rootKind: OutboxRootKind = OutboxRootKind.ALL_OUTBOX
    }

    data class AllowlistProject(val rootPath: String) : OutboxSourceTab {
        override val tabKey: String = "allowlist:$rootPath"
        override val label: String = rootPath.substringAfterLast('/').ifBlank { rootPath }
        override val rootKind: OutboxRootKind = OutboxRootKind.ALLOWLIST_PROJECT
    }
}

/**
 * Permintaan konfirmasi eksplisit sebelum mengunduh berkas berisiko/sensitif atau file `> 100 MB` via seluler.
 */
@Immutable
data class PendingDownloadConfirm(
    val entry: OutboxEntry,
    val allowedRootPath: String,
    val needsRiskConfirm: Boolean,
    val needsCellularConfirm: Boolean
)

/**
 * Konfirmasi unduhan multi-file atau ekspansi rekursif folder (`> 100 MB` via seluler dan/atau berisi file berisiko).
 */
@Immutable
data class PendingBatchDownloadConfirm(
    val files: List<OutboxEntry>,
    val allowedRootPath: String,
    val totalBytes: Long,
    val skippedSymlinks: Int = 0,
    val skippedOversizedNames: List<String> = emptyList(),
    val needsRiskConfirm: Boolean = false,
    val needsCellularConfirm: Boolean = false
)

@Immutable
data class OutboxInstructionDialogState(
    val targetAgent: String,
    val availableAgents: List<String>,
    val customTemplate: String = OutboxInstructionBuilder.DEFAULT_TEMPLATE,
    val previewText: String = "",
    val isSending: Boolean = false
)

/**
 * State tampilan untuk layar penjelajahan Outbox (`~/roxterm-outbox/<agent>/`, tab Semua,
 * dan folder proyek allowlist read-only).
 */
@Immutable
data class OutboxUiState(
    val isDialogOpen: Boolean = false,
    val isSshConnected: Boolean = false,
    val isLoading: Boolean = false,
    val isAutoCheckingMtime: Boolean = false,
    val isPreparingBatchDownload: Boolean = false,
    val isSelectionMode: Boolean = false,
    val selectedEntriesById: Map<String, OutboxEntry> = emptyMap(),
    val knownAgents: List<String> = emptyList(),
    val tabs: List<OutboxSourceTab> = listOf(OutboxSourceTab.AllOutbox),
    val selectedTab: OutboxSourceTab = OutboxSourceTab.AllOutbox,
    val currentPath: String? = null,
    val listingPage: OutboxListingPage? = null,
    val searchQuery: String = "",
    val typeFilter: OutboxTypeFilter = OutboxTypeFilter.ALL,
    val sortOrder: OutboxSortOrder = OutboxSortOrder.NEWEST,
    val pageIndex: Int = 0,
    val preferences: ExportPreferencesState = ExportPreferencesState(),
    val selectedEntryDetail: OutboxEntry? = null,
    val previewState: OutboxPreviewState = OutboxPreviewState.Closed,
    val serverFreeBytes: Long? = null,
    val serverLowDiskBytes: Long? = null,
    val retentionBanner: ExportRetentionBannerState = ExportRetentionBannerState(),
    val sensitiveConfirmEntry: OutboxEntry? = null,
    val pendingDownloadConfirm: PendingDownloadConfirm? = null,
    val pendingFolderDownloadChoice: OutboxEntry? = null,
    val pendingBatchDownloadConfirm: PendingBatchDownloadConfirm? = null,
    val pendingDeleteEntry: OutboxEntry? = null,
    val isDeletingRemoteEntry: Boolean = false,
    val instructionDialogState: OutboxInstructionDialogState? = null,
    val lastOutboxDetectionPulse: Pair<String, Long>? = null,
    val activeDownloadCount: Int = 0,
    val savedDownloadsByRemotePath: Map<String, DownloadTaskItem> = emptyMap(),
    val errorMessage: String? = null,
    val statusBanner: String? = null
)

/**
 * Pengelola state & alur penjelajahan Outbox di atas [OutboxBrowser] serta [ExportPreferencesDataStore].
 */
class OutboxViewModel(
    private val outboxBrowser: OutboxBrowser,
    private val preferencesDataStore: ExportPreferencesDataStore,
    private val sshRepository: SshRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val downloadManager: DownloadManager? = null,
    private val isUnmeteredWifiProvider: () -> Boolean = { true },
    private val previewService: PreviewService? = null,
    private val tmuxSender: TmuxSender? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        OutboxUiState(
            isSshConnected = sshRepository.connectionState.value is ConnectionState.Connected
        )
    )
    val uiState: StateFlow<OutboxUiState> = _uiState.asStateFlow()

    private var loadDirectoryJob: Job? = null
    private var mtimeCheckJob: Job? = null
    private var previewJob: Job? = null
    private var batchPrepareJob: Job? = null
    private var previewRootPath: String? = null

    init {
        viewModelScope.launch(dispatchers.main) {
            sshRepository.connectionState.collect { conn ->
                val connected = conn is ConnectionState.Connected
                val wasConnected = _uiState.value.isSshConnected
                _uiState.update { it.copy(isSshConnected = connected) }
                if (connected && !wasConnected && _uiState.value.isDialogOpen) {
                    refreshListing(resetPage = false)
                }
            }
        }
        viewModelScope.launch(dispatchers.main) {
            preferencesDataStore.preferencesFlow.collect { prefs ->
                val prevShowHidden = _uiState.value.preferences.showHiddenFiles
                _uiState.update { state ->
                    val rebuiltTabs = buildSourceTabs(state.knownAgents, prefs.allowedProjectRoots)
                    val preservedTab = rebuiltTabs.firstOrNull { it.tabKey == state.selectedTab.tabKey }
                        ?: rebuiltTabs.firstOrNull()
                        ?: OutboxSourceTab.AllOutbox
                    val resetCurrentPath = preservedTab.tabKey != state.selectedTab.tabKey
                    state.copy(
                        preferences = prefs,
                        tabs = rebuiltTabs,
                        selectedTab = preservedTab,
                        currentPath = if (resetCurrentPath) null else state.currentPath
                    )
                }
                if (_uiState.value.isDialogOpen && prevShowHidden != prefs.showHiddenFiles) {
                    refreshListing(resetPage = true)
                }
            }
        }
        if (downloadManager != null) {
            viewModelScope.launch(dispatchers.main) {
                downloadManager.tasksFlow.collect { tasks ->
                    val activeCount = tasks.count { item ->
                        item.state == DownloadState.QUEUED ||
                            item.state == DownloadState.DOWNLOADING ||
                            item.state == DownloadState.VERIFYING
                    }
                    val savedMap = tasks
                        .filter { it.state == DownloadState.SAVED }
                        .associateBy { it.remotePath }
                    _uiState.update { state ->
                        state.copy(
                            activeDownloadCount = activeCount,
                            savedDownloadsByRemotePath = savedMap
                        )
                    }
                }
            }
        }
    }

    /**
     * Memperbarui daftar sesi agent dari Dunia Game agar tab Outbox per agent selalu sinkron.
     */
    fun updateKnownAgents(agents: List<String>) {
        val clean = agents.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        _uiState.update { state ->
            val tabs = buildSourceTabs(clean, state.preferences.allowedProjectRoots)
            val currentTab = tabs.firstOrNull { it.tabKey == state.selectedTab.tabKey }
                ?: tabs.firstOrNull()
                ?: OutboxSourceTab.AllOutbox
            state.copy(
                knownAgents = clean,
                tabs = tabs,
                selectedTab = currentTab
            )
        }
    }

    /**
     * Membuka layar Outbox, otomatis memilih tab [preferredAgent] bila tersedia.
     */
    fun openDialog(
        preferredAgent: String? = null,
        availableAgents: List<String> = emptyList()
    ) {
        val mergedAgents = (availableAgents + _uiState.value.knownAgents)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val cleanPreferred = preferredAgent?.trim()?.takeIf { it.isNotEmpty() }
        val agentsWithPreferred = if (cleanPreferred != null && cleanPreferred !in mergedAgents) {
            listOf(cleanPreferred) + mergedAgents
        } else {
            mergedAgents
        }

        val tabs = buildSourceTabs(agentsWithPreferred, _uiState.value.preferences.allowedProjectRoots)
        val initialTab = if (cleanPreferred != null) {
            tabs.firstOrNull { it is OutboxSourceTab.AgentOutbox && it.sessionName == cleanPreferred }
                ?: OutboxSourceTab.AllOutbox
        } else {
            OutboxSourceTab.AllOutbox
        }

        _uiState.update { state ->
            state.copy(
                isDialogOpen = true,
                knownAgents = agentsWithPreferred,
                tabs = tabs,
                selectedTab = initialTab,
                currentPath = null,
                pageIndex = 0,
                isSelectionMode = false,
                selectedEntriesById = emptyMap(),
                isPreparingBatchDownload = false,
                selectedEntryDetail = null,
                previewState = OutboxPreviewState.Closed,
                sensitiveConfirmEntry = null,
                pendingDownloadConfirm = null,
                pendingFolderDownloadChoice = null,
                pendingBatchDownloadConfirm = null,
                pendingDeleteEntry = null,
                isDeletingRemoteEntry = false,
                instructionDialogState = null,
                errorMessage = null,
                statusBanner = null
            )
        }
        refreshServerDiskHealth()
        refreshListing(resetPage = true)
    }

    fun dismissDialog() {
        loadDirectoryJob?.cancel()
        mtimeCheckJob?.cancel()
        previewJob?.cancel()
        batchPrepareJob?.cancel()
        previewRootPath = null
        _uiState.update {
            it.copy(
                isDialogOpen = false,
                isLoading = false,
                isAutoCheckingMtime = false,
                isPreparingBatchDownload = false,
                isSelectionMode = false,
                selectedEntriesById = emptyMap(),
                selectedEntryDetail = null,
                previewState = OutboxPreviewState.Closed,
                sensitiveConfirmEntry = null,
                pendingDownloadConfirm = null,
                pendingFolderDownloadChoice = null,
                pendingBatchDownloadConfirm = null,
                pendingDeleteEntry = null,
                isDeletingRemoteEntry = false,
                instructionDialogState = null
            )
        }
    }

    fun selectTab(tab: OutboxSourceTab) {
        if (_uiState.value.selectedTab.tabKey == tab.tabKey && _uiState.value.currentPath == null) {
            return
        }
        _uiState.update {
            it.copy(
                selectedTab = tab,
                currentPath = null,
                pageIndex = 0,
                isSelectionMode = false,
                selectedEntriesById = emptyMap(),
                errorMessage = null,
                statusBanner = null,
                selectedEntryDetail = null,
                sensitiveConfirmEntry = null,
                pendingDownloadConfirm = null,
                pendingFolderDownloadChoice = null,
                pendingBatchDownloadConfirm = null,
                pendingDeleteEntry = null,
                isDeletingRemoteEntry = false
            )
        }
        refreshListing(resetPage = true)
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query, pageIndex = 0) }
        refreshListing(resetPage = true)
    }

    fun selectTypeFilter(filter: OutboxTypeFilter) {
        if (_uiState.value.typeFilter == filter) return
        _uiState.update { it.copy(typeFilter = filter, pageIndex = 0) }
        refreshListing(resetPage = true)
    }

    fun cycleSortOrder() {
        val all = OutboxSortOrder.entries
        val next = all[(_uiState.value.sortOrder.ordinal + 1) % all.size]
        _uiState.update { it.copy(sortOrder = next, pageIndex = 0) }
        refreshListing(resetPage = true)
    }

    fun toggleShowHiddenFiles() {
        val next = !_uiState.value.preferences.showHiddenFiles
        viewModelScope.launch(dispatchers.main) {
            preferencesDataStore.updatePreferences(showHiddenFiles = next)
        }
    }

    fun nextPage() {
        val page = _uiState.value.listingPage ?: return
        if (!page.hasNextPage) return
        _uiState.update { it.copy(pageIndex = page.pageIndex + 1) }
        refreshListing(resetPage = false)
    }

    fun previousPage() {
        val page = _uiState.value.listingPage ?: return
        if (!page.hasPreviousPage) return
        _uiState.update { it.copy(pageIndex = (page.pageIndex - 1).coerceAtLeast(0)) }
        refreshListing(resetPage = false)
    }

    fun navigateUpDirectory() {
        val page = _uiState.value.listingPage ?: return
        val current = page.currentPath
        if (current == page.rootPath || !current.startsWith("${page.rootPath}/")) {
            return
        }
        val parent = current.substringBeforeLast('/')
        val safeParent = runCatching {
            OutboxPathValidator.validateTargetWithinRoot(parent, page.rootPath)
        }.getOrNull() ?: page.rootPath
        _uiState.update {
            it.copy(
                currentPath = if (safeParent == page.rootPath) null else safeParent,
                pageIndex = 0,
                errorMessage = null
            )
        }
        refreshListing(resetPage = true)
    }

    fun onEntryClicked(entry: OutboxEntry) {
        if (entry.isBlockedSymlink) {
            _uiState.update {
                it.copy(statusBanner = "Symlink '${entry.displayName}' diblokir demi keamanan.")
            }
            return
        }
        if (_uiState.value.isSelectionMode) {
            toggleEntrySelection(entry)
            return
        }
        if (entry.isDirectory) {
            val rootPath = _uiState.value.listingPage?.rootPath ?: return
            val validated = runCatching {
                OutboxPathValidator.validateTargetWithinRoot(entry.remotePath, rootPath)
            }.getOrElse { error ->
                _uiState.update {
                    it.copy(errorMessage = error.message ?: "Path direktori ditolak.")
                }
                return
            }
            _uiState.update {
                it.copy(
                    currentPath = validated,
                    pageIndex = 0,
                    errorMessage = null,
                    statusBanner = null
                )
            }
            refreshListing(resetPage = true)
            return
        }

        if ((entry.isSensitive || entry.isRisky) && _uiState.value.preferences.warnSensitiveAndRisky) {
            _uiState.update { it.copy(sensitiveConfirmEntry = entry) }
        } else {
            openEntryPreviewOrDetail(entry)
        }
    }

    fun confirmSensitiveEntryDetail() {
        val entry = _uiState.value.sensitiveConfirmEntry ?: return
        _uiState.update { it.copy(sensitiveConfirmEntry = null) }
        openEntryPreviewOrDetail(entry)
    }

    fun dismissSensitiveConfirm() {
        _uiState.update { it.copy(sensitiveConfirmEntry = null) }
    }

    fun dismissEntryDetail() {
        _uiState.update { it.copy(selectedEntryDetail = null) }
    }

    fun dismissPreview() {
        previewJob?.cancel()
        previewRootPath = null
        _uiState.update { it.copy(previewState = OutboxPreviewState.Closed) }
    }

    fun loadMoreTextPreview() {
        val svc = previewService ?: return
        val current = _uiState.value.previewState as? OutboxPreviewState.TextReady ?: return
        if (current.isLoadingMore || !current.hasMore) return
        val rootPath = previewRootPath ?: _uiState.value.listingPage?.rootPath ?: return
        _uiState.update { it.copy(previewState = current.copy(isLoadingMore = true)) }

        previewJob?.cancel()
        previewJob = viewModelScope.launch(dispatchers.main) {
            try {
                when (val outcome = svc.loadTextChunk(current.entry, rootPath, offsetBytes = current.loadedBytes)) {
                    is TextPreviewFetchOutcome.Ready -> {
                        val merged = buildString {
                            append(current.accumulatedText)
                            append(outcome.chunk.text)
                        }
                        _uiState.update {
                            it.copy(
                                previewState = current.copy(
                                    accumulatedText = merged,
                                    loadedBytes = outcome.chunk.nextOffsetBytes,
                                    totalBytes = outcome.chunk.totalBytes,
                                    hasMore = outcome.chunk.hasMore,
                                    truncatedLongLinesCount =
                                        current.truncatedLongLinesCount + outcome.chunk.truncatedLongLinesCount,
                                    isLoadingMore = false
                                )
                            )
                        }
                    }
                    is TextPreviewFetchOutcome.Binary -> {
                        _uiState.update {
                            it.copy(previewState = OutboxPreviewState.BinaryRejected(current.entry, outcome.reason))
                        }
                    }
                    is TextPreviewFetchOutcome.Failed -> {
                        _uiState.update {
                            it.copy(
                                previewState = current.copy(isLoadingMore = false),
                                errorMessage = outcome.reason
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    fun loadFullResolutionPreview() {
        val svc = previewService ?: return
        val current = _uiState.value.previewState as? OutboxPreviewState.ImageReady ?: return
        if (current.isLoadingFullRes || current.fullResFile != null) return
        val rootPath = previewRootPath ?: _uiState.value.listingPage?.rootPath ?: return
        _uiState.update {
            it.copy(previewState = current.copy(isLoadingFullRes = true, warningMessage = null))
        }

        previewJob?.cancel()
        previewJob = viewModelScope.launch(dispatchers.main) {
            try {
                when (val outcome = svc.loadFullResolutionImage(current.entry, rootPath)) {
                    is ImagePreviewFetchOutcome.Ready -> {
                        _uiState.update {
                            it.copy(
                                previewState = current.copy(
                                    fullResFile = outcome.localFile,
                                    isLoadingFullRes = false,
                                    warningMessage = null
                                )
                            )
                        }
                    }
                    is ImagePreviewFetchOutcome.FallbackMetadata -> {
                        _uiState.update {
                            it.copy(
                                previewState = current.copy(
                                    isLoadingFullRes = false,
                                    warningMessage = outcome.reason
                                )
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    /**
     * Memindahkan halaman PDF pada pratinjau [OutboxPreviewState.PdfReady] menggunakan `PdfRenderer`.
     */
    fun selectPdfPage(targetPageIndex: Int) {
        val svc = previewService ?: return
        val current = _uiState.value.previewState as? OutboxPreviewState.PdfReady ?: return
        if (current.isLoadingPage) return
        val safeTarget = MediaPreviewPolicy.clampPageIndex(targetPageIndex, current.pageCount)
        if (safeTarget == current.pageIndex) return
        val rootPath = previewRootPath ?: _uiState.value.listingPage?.rootPath ?: return

        _uiState.update {
            it.copy(previewState = current.copy(isLoadingPage = true, pageErrorMessage = null))
        }
        previewJob?.cancel()
        previewJob = viewModelScope.launch(dispatchers.main) {
            try {
                when (val outcome = svc.loadPdfPage(current.entry, rootPath, pageIndex = safeTarget)) {
                    is PdfPreviewFetchOutcome.Ready -> {
                        _uiState.update {
                            it.copy(
                                previewState = current.copy(
                                    localPdfFile = outcome.localPdfFile,
                                    pageImageFile = outcome.pageImageFile,
                                    pageIndex = outcome.pageIndex,
                                    pageCount = outcome.pageCount,
                                    isLoadingPage = false,
                                    pageErrorMessage = null
                                )
                            )
                        }
                    }
                    is PdfPreviewFetchOutcome.FallbackMetadata -> {
                        _uiState.update {
                            it.copy(
                                previewState = current.copy(
                                    isLoadingPage = false,
                                    pageErrorMessage = outcome.reason
                                )
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun openEntryPreviewOrDetail(entry: OutboxEntry) {
        val svc = previewService
        val rootPath = _uiState.value.listingPage?.rootPath
        if (svc == null || rootPath == null) {
            _uiState.update { it.copy(selectedEntryDetail = entry) }
            return
        }
        previewJob?.cancel()
        previewRootPath = rootPath

        when {
            PreviewQuotaPolicy.isTextPreviewable(entry.displayName) -> openTextPreview(svc, entry, rootPath)
            PreviewQuotaPolicy.isImagePreviewable(entry.displayName) -> openImageThumbnailPreview(svc, entry, rootPath)
            else -> when (MediaPreviewPolicy.classifyFileRoute(entry.displayName)) {
                E4PreviewRoute.PDF_ON_DEVICE -> openPdfPreview(svc, entry, rootPath)
                E4PreviewRoute.VIDEO_ON_DEVICE -> openVideoPreview(svc, entry, rootPath)
                E4PreviewRoute.ARCHIVE_SERVER_LIST -> openArchivePreview(svc, entry, rootPath)
                E4PreviewRoute.ARCHIVE_UNSUPPORTED_METADATA_ONLY -> {
                    _uiState.update {
                        it.copy(
                            previewState = OutboxPreviewState.MetadataOnly(
                                entry = entry,
                                reason = "Format arsip ini (.7z/.rar) menampilkan metadata saja; gunakan Unduh."
                            )
                        )
                    }
                }
                E4PreviewRoute.OTHER -> {
                    _uiState.update {
                        it.copy(
                            previewState = OutboxPreviewState.MetadataOnly(
                                entry = entry,
                                reason = "Jenis berkas ini menampilkan metadata saja; gunakan tombol Unduh untuk membuka di HP."
                            )
                        )
                    }
                }
            }
        }
    }

    private fun openTextPreview(
        svc: PreviewService,
        entry: OutboxEntry,
        rootPath: String
    ) {
        _uiState.update {
            it.copy(
                previewState = OutboxPreviewState.Loading(
                    entry = entry,
                    message = "Memuat 64 KB pertama via SFTP..."
                )
            )
        }
        previewJob = viewModelScope.launch(dispatchers.main) {
            try {
                val nextState = when (val res = svc.loadTextChunk(entry, rootPath, offsetBytes = 0L)) {
                    is TextPreviewFetchOutcome.Ready -> OutboxPreviewState.TextReady(
                        entry = entry,
                        accumulatedText = res.chunk.text,
                        loadedBytes = res.chunk.nextOffsetBytes,
                        totalBytes = res.chunk.totalBytes,
                        hasMore = res.chunk.hasMore,
                        isPlainTextMarkup = PreviewQuotaPolicy.isPlainMarkupText(entry.displayName),
                        truncatedLongLinesCount = res.chunk.truncatedLongLinesCount
                    )
                    is TextPreviewFetchOutcome.Binary -> OutboxPreviewState.BinaryRejected(entry, res.reason)
                    is TextPreviewFetchOutcome.Failed -> OutboxPreviewState.MetadataOnly(
                        entry = entry,
                        reason = res.reason,
                        isError = true
                    )
                }
                _uiState.update { it.copy(previewState = nextState) }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun openImageThumbnailPreview(
        svc: PreviewService,
        entry: OutboxEntry,
        rootPath: String
    ) {
        _uiState.update {
            it.copy(
                previewState = OutboxPreviewState.Loading(
                    entry = entry,
                    message = "Membuat / memuat thumbnail 512 px..."
                )
            )
        }
        previewJob = viewModelScope.launch(dispatchers.main) {
            try {
                val res = svc.loadImageThumbnail(entry, rootPath)
                val freeBytes = when (res) {
                    is ImagePreviewFetchOutcome.Ready -> res.serverFreeBytes
                    is ImagePreviewFetchOutcome.FallbackMetadata -> res.serverFreeBytes
                }
                val nextState = when (res) {
                    is ImagePreviewFetchOutcome.Ready -> OutboxPreviewState.ImageReady(
                        entry = entry,
                        thumbnailFile = res.localFile,
                        origWidth = res.origWidth,
                        origHeight = res.origHeight
                    )
                    is ImagePreviewFetchOutcome.FallbackMetadata -> OutboxPreviewState.MetadataOnly(
                        entry = entry,
                        reason = res.reason,
                        isBusyExhausted = res.isBusyExhausted,
                        isTooLarge = res.isTooLarge,
                        isError = res.isError
                    )
                }
                _uiState.update { state ->
                    withPreviewAndDiskUpdated(state, nextState, freeBytes)
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun openPdfPreview(
        svc: PreviewService,
        entry: OutboxEntry,
        rootPath: String
    ) {
        MediaPreviewPolicy.validateMediaSizeForDevicePreview(entry.displayName, entry.sizeBytes)?.let { reason ->
            _uiState.update {
                it.copy(
                    previewState = OutboxPreviewState.MetadataOnly(
                        entry = entry,
                        reason = reason,
                        isTooLarge = entry.sizeBytes > PreviewQuotaPolicy.MAX_MEDIA_PREVIEW_BYTES,
                        isError = entry.sizeBytes <= 0L
                    )
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                previewState = OutboxPreviewState.Loading(
                    entry = entry,
                    message = "Mengunduh & merender halaman 1 PDF (<= 25 MB)..."
                )
            )
        }
        previewJob = viewModelScope.launch(dispatchers.main) {
            try {
                val nextState = when (val res = svc.loadPdfPage(entry, rootPath, pageIndex = 0)) {
                    is PdfPreviewFetchOutcome.Ready -> OutboxPreviewState.PdfReady(
                        entry = entry,
                        localPdfFile = res.localPdfFile,
                        pageImageFile = res.pageImageFile,
                        pageIndex = res.pageIndex,
                        pageCount = res.pageCount
                    )
                    is PdfPreviewFetchOutcome.FallbackMetadata -> OutboxPreviewState.MetadataOnly(
                        entry = entry,
                        reason = res.reason,
                        isTooLarge = res.isTooLarge,
                        isError = res.isError
                    )
                }
                _uiState.update { it.copy(previewState = nextState) }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun openVideoPreview(
        svc: PreviewService,
        entry: OutboxEntry,
        rootPath: String
    ) {
        MediaPreviewPolicy.validateMediaSizeForDevicePreview(entry.displayName, entry.sizeBytes)?.let { reason ->
            _uiState.update {
                it.copy(
                    previewState = OutboxPreviewState.MetadataOnly(
                        entry = entry,
                        reason = reason,
                        isTooLarge = entry.sizeBytes > PreviewQuotaPolicy.MAX_MEDIA_PREVIEW_BYTES,
                        isError = entry.sizeBytes <= 0L
                    )
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                previewState = OutboxPreviewState.Loading(
                    entry = entry,
                    message = "Mengunduh & mengekstrak poster video (<= 25 MB)..."
                )
            )
        }
        previewJob = viewModelScope.launch(dispatchers.main) {
            try {
                val nextState = when (val res = svc.loadVideoPreview(entry, rootPath)) {
                    is VideoPreviewFetchOutcome.Ready -> OutboxPreviewState.VideoReady(
                        entry = entry,
                        localVideoFile = res.localVideoFile,
                        posterFile = res.posterFile,
                        durationMs = res.durationMs,
                        widthPx = res.widthPx,
                        heightPx = res.heightPx,
                        hasAudio = res.hasAudio
                    )
                    is VideoPreviewFetchOutcome.FallbackMetadata -> OutboxPreviewState.MetadataOnly(
                        entry = entry,
                        reason = res.reason,
                        isTooLarge = res.isTooLarge,
                        isError = res.isError
                    )
                }
                _uiState.update { it.copy(previewState = nextState) }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun openArchivePreview(
        svc: PreviewService,
        entry: OutboxEntry,
        rootPath: String
    ) {
        _uiState.update {
            it.copy(
                previewState = OutboxPreviewState.Loading(
                    entry = entry,
                    message = "Membaca daftar isi arsip (maks 500 baris, tanpa ekstraksi)..."
                )
            )
        }
        previewJob = viewModelScope.launch(dispatchers.main) {
            try {
                val res = svc.loadArchiveList(entry, rootPath)
                val freeBytes = when (res) {
                    is ArchivePreviewFetchOutcome.Ready -> res.serverFreeBytes
                    is ArchivePreviewFetchOutcome.FallbackMetadata -> res.serverFreeBytes
                }
                val nextState = when (res) {
                    is ArchivePreviewFetchOutcome.Ready -> OutboxPreviewState.ArchiveReady(
                        entry = entry,
                        summary = res.summary
                    )
                    is ArchivePreviewFetchOutcome.FallbackMetadata -> OutboxPreviewState.MetadataOnly(
                        entry = entry,
                        reason = res.reason,
                        isBusyExhausted = res.isBusyExhausted,
                        isTooLarge = res.isZipBomb,
                        isError = res.isError || res.isZipBomb
                    )
                }
                _uiState.update { state ->
                    withPreviewAndDiskUpdated(state, nextState, freeBytes)
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun withPreviewAndDiskUpdated(
        state: OutboxUiState,
        nextPreviewState: OutboxPreviewState,
        reportedFreeBytes: Long?
    ): OutboxUiState {
        val nextFree = reportedFreeBytes ?: state.serverFreeBytes
        val nextLow = computeUpdatedServerLowDisk(state.serverLowDiskBytes, reportedFreeBytes)
        val page = state.listingPage
        return state.copy(
            previewState = nextPreviewState,
            serverFreeBytes = nextFree,
            serverLowDiskBytes = nextLow,
            retentionBanner = ExportRetentionBannerPolicy.evaluate(
                rootKind = page?.rootKind ?: state.selectedTab.rootKind,
                entries = page?.entries.orEmpty(),
                serverFreeBytes = nextFree ?: nextLow
            )
        )
    }

    private fun computeUpdatedServerLowDisk(currentLow: Long?, serverFreeBytes: Long?): Long? {
        return when {
            serverFreeBytes == null -> currentLow
            serverFreeBytes < PreviewQuotaPolicy.SERVER_MIN_FREE_BYTES -> serverFreeBytes
            else -> null
        }
    }

    /**
     * Memulai alur unduhan file tunggal dengan validasi ukuran (`<= 2 GB`), peringatan eksplisit
     * untuk file berisiko/sensitif, serta konfirmasi jaringan seluler bila `> 100 MB`.
     */
    fun requestDownloadEntry(entry: OutboxEntry) {
        val state = _uiState.value
        if (!entry.isRegularFile) {
            _uiState.update {
                it.copy(errorMessage = "Entri '${entry.displayName}' bukan file reguler yang dapat diunduh.")
            }
            return
        }
        if (!state.isSshConnected) {
            _uiState.update {
                it.copy(errorMessage = "Belum terhubung ke SSH. Hubungkan terlebih dahulu sebelum mengunduh.")
            }
            return
        }
        val sizeViolation = DownloadQuotaPolicy.validateDownloadSize(entry.displayName, entry.sizeBytes)
        if (sizeViolation != null) {
            _uiState.update { it.copy(errorMessage = sizeViolation) }
            return
        }
        val allowedRoot = state.listingPage?.rootPath ?: run {
            _uiState.update { it.copy(errorMessage = "Akar Outbox aktif belum termuat.") }
            return
        }

        val needsRisk = entry.isRisky || (entry.isSensitive && state.preferences.warnSensitiveAndRisky)
        val needsCellular = DownloadQuotaPolicy.requiresCellularConfirmation(
            policy = state.preferences.networkPolicy,
            totalBytes = entry.sizeBytes,
            isUnmeteredWifi = isUnmeteredWifiProvider()
        )
        if (needsRisk || needsCellular) {
            _uiState.update {
                it.copy(
                    pendingDownloadConfirm = PendingDownloadConfirm(
                        entry = entry,
                        allowedRootPath = allowedRoot,
                        needsRiskConfirm = needsRisk,
                        needsCellularConfirm = needsCellular
                    )
                )
            }
        } else {
            enqueueDownloadNow(entry, allowedRoot, forceCellularConfirmed = false)
        }
    }

    fun confirmPendingDownload() {
        val pending = _uiState.value.pendingDownloadConfirm ?: return
        _uiState.update { it.copy(pendingDownloadConfirm = null) }
        enqueueDownloadNow(
            entry = pending.entry,
            allowedRootPath = pending.allowedRootPath,
            forceCellularConfirmed = pending.needsCellularConfirm
        )
    }

    fun dismissPendingDownload() {
        _uiState.update { it.copy(pendingDownloadConfirm = null) }
    }

    fun toggleSelectionMode() {
        _uiState.update { state ->
            val next = !state.isSelectionMode
            state.copy(
                isSelectionMode = next,
                selectedEntriesById = if (next) state.selectedEntriesById else emptyMap()
            )
        }
    }

    fun toggleEntrySelection(entry: OutboxEntry) {
        if (entry.isBlockedSymlink || (!entry.isRegularFile && !entry.isDirectory)) {
            _uiState.update {
                it.copy(statusBanner = "Entri '${entry.displayName}' tidak dapat dipilih untuk diunduh.")
            }
            return
        }
        _uiState.update { state ->
            val updated = state.selectedEntriesById.toMutableMap()
            if (updated.containsKey(entry.id)) {
                updated.remove(entry.id)
            } else {
                updated[entry.id] = entry
            }
            state.copy(selectedEntriesById = updated)
        }
    }

    fun selectAllVisibleEntries() {
        val visible = _uiState.value.listingPage?.entries.orEmpty()
        _uiState.update { state ->
            val updated = state.selectedEntriesById.toMutableMap()
            for (item in visible) {
                if (!item.isBlockedSymlink && (item.isRegularFile || item.isDirectory)) {
                    updated[item.id] = item
                }
            }
            state.copy(isSelectionMode = true, selectedEntriesById = updated)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedEntriesById = emptyMap()) }
    }

    fun requestDownloadDirectory(entry: OutboxEntry) {
        val state = _uiState.value
        if (!entry.isDirectory) {
            requestDownloadEntry(entry)
            return
        }
        if (!state.isSshConnected) {
            _uiState.update {
                it.copy(errorMessage = "Belum terhubung ke SSH. Hubungkan terlebih dahulu sebelum mengunduh.")
            }
            return
        }
        _uiState.update { it.copy(pendingFolderDownloadChoice = entry) }
    }

    fun dismissFolderDownloadChoice() {
        _uiState.update { it.copy(pendingFolderDownloadChoice = null) }
    }

    fun confirmFolderDownloadRecursive() {
        val folder = _uiState.value.pendingFolderDownloadChoice ?: return
        _uiState.update { it.copy(pendingFolderDownloadChoice = null) }
        prepareBatchOrFolderDownload(listOf(folder))
    }

    fun confirmFolderDownloadZip() {
        val folder = _uiState.value.pendingFolderDownloadChoice ?: return
        val state = _uiState.value
        val allowedRoot = state.listingPage?.rootPath ?: run {
            _uiState.update { it.copy(errorMessage = "Akar Outbox aktif belum termuat.") }
            return
        }
        val manager = downloadManager ?: run {
            _uiState.update { it.copy(errorMessage = "Pengelola unduhan belum diinisialisasi.") }
            return
        }
        _uiState.update {
            it.copy(
                pendingFolderDownloadChoice = null,
                isPreparingBatchDownload = true,
                errorMessage = null,
                statusBanner = "Mengemas folder '${folder.displayName}' menjadi ZIP_STORED di server..."
            )
        }
        batchPrepareJob?.cancel()
        batchPrepareJob = viewModelScope.launch(dispatchers.main) {
            try {
                when (
                    val res = manager.requestAndEnqueueServerZip(
                        folderEntry = folder,
                        allowedRootPath = allowedRoot,
                        includeHidden = state.preferences.showHiddenFiles,
                        forceCellularConfirmed = !isUnmeteredWifiProvider()
                    )
                ) {
                    is ServerZipEnqueueOutcome.Enqueued -> {
                        val symlinkNote = if (res.skippedSymlinks > 0) {
                            " • ${res.skippedSymlinks} symlink dilewati"
                        } else {
                            ""
                        }
                        _uiState.update {
                            it.copy(
                                isPreparingBatchDownload = false,
                                isSelectionMode = false,
                                selectedEntriesById = emptyMap(),
                                errorMessage = null,
                                statusBanner = "ZIP sementara siap (${res.fileCount} file, " +
                                    "${UploadQuotaPolicy.formatHumanSize(res.task.totalBytes)}$symlinkNote). " +
                                    "Otomatis dihapus dari server sesudah diunduh."
                            )
                        }
                    }
                    is ServerZipEnqueueOutcome.Rejected -> {
                        _uiState.update {
                            it.copy(
                                isPreparingBatchDownload = false,
                                errorMessage = res.reason
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    fun requestDownloadSelected() {
        val state = _uiState.value
        val selected = state.selectedEntriesById.values.toList()
        if (selected.isEmpty()) {
            _uiState.update { it.copy(statusBanner = "Pilih minimal satu file atau folder lebih dulu.") }
            return
        }
        if (!state.isSshConnected) {
            _uiState.update {
                it.copy(errorMessage = "Belum terhubung ke SSH. Hubungkan terlebih dahulu sebelum mengunduh.")
            }
            return
        }
        prepareBatchOrFolderDownload(selected)
    }

    fun confirmPendingBatchDownload() {
        val pending = _uiState.value.pendingBatchDownloadConfirm ?: return
        _uiState.update { it.copy(pendingBatchDownloadConfirm = null) }
        enqueueBatchNow(
            files = pending.files,
            allowedRootPath = pending.allowedRootPath,
            totalBytes = pending.totalBytes,
            skippedSymlinks = pending.skippedSymlinks,
            skippedOversizedNames = pending.skippedOversizedNames,
            forceCellularConfirmed = pending.needsCellularConfirm
        )
    }

    fun dismissPendingBatchDownload() {
        _uiState.update { it.copy(pendingBatchDownloadConfirm = null) }
    }

    private fun prepareBatchOrFolderDownload(selectedEntries: List<OutboxEntry>) {
        val state = _uiState.value
        val allowedRoot = state.listingPage?.rootPath ?: run {
            _uiState.update { it.copy(errorMessage = "Akar Outbox aktif belum termuat.") }
            return
        }
        val manager = downloadManager ?: run {
            _uiState.update { it.copy(errorMessage = "Pengelola unduhan belum diinisialisasi.") }
            return
        }
        _uiState.update {
            it.copy(
                isPreparingBatchDownload = true,
                errorMessage = null,
                statusBanner = "Menelusuri file yang dipilih (maks 2.000 file)..."
            )
        }
        batchPrepareJob?.cancel()
        batchPrepareJob = viewModelScope.launch(dispatchers.main) {
            try {
                val expansion = manager.expandEntriesForDownload(
                    selectedEntries = selectedEntries,
                    allowedRootPath = allowedRoot,
                    showHiddenFiles = state.preferences.showHiddenFiles,
                    isReadOnlyAllowlist = state.selectedTab.rootKind == OutboxRootKind.ALLOWLIST_PROJECT
                )
                _uiState.update { it.copy(isPreparingBatchDownload = false) }
                when (expansion) {
                    is FolderExpansionOutcome.TooManyFiles -> {
                        _uiState.update {
                            it.copy(
                                errorMessage = ZipOptionPolicy.validateRecursiveFileCount(expansion.countSoFar)
                                    ?: "Jumlah file melebihi batas ${expansion.limit} file."
                            )
                        }
                    }
                    is FolderExpansionOutcome.Empty -> {
                        _uiState.update { it.copy(errorMessage = expansion.reason) }
                    }
                    is FolderExpansionOutcome.Failed -> {
                        _uiState.update { it.copy(errorMessage = expansion.message) }
                    }
                    is FolderExpansionOutcome.Ready -> {
                        val needsRisk = expansion.hasSensitiveOrRisky && state.preferences.warnSensitiveAndRisky
                        val needsCellular = DownloadQuotaPolicy.requiresCellularConfirmation(
                            policy = state.preferences.networkPolicy,
                            totalBytes = expansion.totalBytes,
                            isUnmeteredWifi = isUnmeteredWifiProvider()
                        )
                        if (needsRisk || needsCellular || expansion.files.size > 1) {
                            _uiState.update {
                                it.copy(
                                    pendingBatchDownloadConfirm = PendingBatchDownloadConfirm(
                                        files = expansion.files,
                                        allowedRootPath = allowedRoot,
                                        totalBytes = expansion.totalBytes,
                                        skippedSymlinks = expansion.skippedSymlinks,
                                        skippedOversizedNames = expansion.skippedOversizedNames,
                                        needsRiskConfirm = needsRisk,
                                        needsCellularConfirm = needsCellular
                                    )
                                )
                            }
                        } else {
                            enqueueBatchNow(
                                files = expansion.files,
                                allowedRootPath = allowedRoot,
                                totalBytes = expansion.totalBytes,
                                skippedSymlinks = expansion.skippedSymlinks,
                                skippedOversizedNames = expansion.skippedOversizedNames,
                                forceCellularConfirmed = false
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun enqueueBatchNow(
        files: List<OutboxEntry>,
        allowedRootPath: String,
        totalBytes: Long,
        skippedSymlinks: Int,
        skippedOversizedNames: List<String>,
        forceCellularConfirmed: Boolean
    ) {
        val manager = downloadManager ?: return
        viewModelScope.launch(dispatchers.main) {
            try {
                val tasks = manager.enqueueBatchFileDownloads(
                    entries = files,
                    allowedRootPath = allowedRootPath,
                    forceCellularConfirmed = forceCellularConfirmed
                )
                val notes = buildList {
                    if (skippedSymlinks > 0) add("$skippedSymlinks symlink dilewati")
                    if (skippedOversizedNames.isNotEmpty()) {
                        add("${skippedOversizedNames.size} file > 2 GB dilewati")
                    }
                }
                val suffix = if (notes.isNotEmpty()) " (${notes.joinToString(", ")})" else ""
                _uiState.update {
                    it.copy(
                        isSelectionMode = false,
                        selectedEntriesById = emptyMap(),
                        errorMessage = null,
                        statusBanner = "${tasks.size} file (${UploadQuotaPolicy.formatHumanSize(totalBytes)}) " +
                            "masuk antrean unduh ke Download/roxterm/$suffix."
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(errorMessage = e.message ?: "Gagal menambahkan batch unduhan ke antrean.")
                }
            }
        }
    }

    private fun enqueueDownloadNow(
        entry: OutboxEntry,
        allowedRootPath: String,
        forceCellularConfirmed: Boolean
    ) {
        val manager = downloadManager ?: run {
            _uiState.update {
                it.copy(errorMessage = "Pengelola unduhan belum diinisialisasi.")
            }
            return
        }
        viewModelScope.launch(dispatchers.main) {
            try {
                manager.enqueueFileDownload(
                    entry = entry,
                    allowedRootPath = allowedRootPath,
                    forceCellularConfirmed = forceCellularConfirmed
                )
                _uiState.update {
                    it.copy(
                        selectedEntryDetail = null,
                        previewState = OutboxPreviewState.Closed,
                        errorMessage = null,
                        statusBanner = "Masuk antrean unduh: ${entry.displayName} (${UploadQuotaPolicy.formatHumanSize(entry.sizeBytes)})"
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        errorMessage = e.message ?: "Gagal menambahkan unduhan ke antrean."
                    )
                }
            }
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(errorMessage = null, statusBanner = null) }
    }

    fun refreshListing(
        resetPage: Boolean = false,
        fromMtimeChange: Boolean = false,
        preserveBanner: String? = null
    ) {
        if (!_uiState.value.isDialogOpen) return
        if (!_uiState.value.isSshConnected) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = "Belum terhubung ke SSH. Hubungkan terlebih dahulu."
                )
            }
            return
        }

        if (resetPage) {
            _uiState.update { it.copy(pageIndex = 0) }
        }

        loadDirectoryJob?.cancel()
        val request = buildBrowseRequest(_uiState.value)
        loadDirectoryJob = viewModelScope.launch(dispatchers.main) {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                when (val result = outboxBrowser.listDirectoryPage(request)) {
                    is SshResult.Success -> {
                        val page = result.data
                        val banner = if (page.blockedSymlinkCount > 0) {
                            "${page.blockedSymlinkCount} symlink ditemukan dan disembunyikan/diblokir demi keamanan."
                        } else {
                            preserveBanner
                        }
                        _uiState.update { state ->
                            val freeBytes = state.serverFreeBytes ?: state.serverLowDiskBytes
                            val prevPage = state.listingPage
                            val prevPaths = if (
                                fromMtimeChange &&
                                prevPage != null &&
                                prevPage.currentPath == page.currentPath
                            ) {
                                prevPage.entries.map { it.remotePath }.toSet()
                            } else {
                                emptySet()
                            }
                            val newRegularFile = if (fromMtimeChange && prevPaths.isNotEmpty()) {
                                page.entries.firstOrNull {
                                    it.isRegularFile && it.remotePath !in prevPaths
                                }
                            } else {
                                null
                            }
                            val detectedAgent = newRegularFile?.agentSession
                                ?: page.agentSession
                                ?: (state.selectedTab as? OutboxSourceTab.AgentOutbox)?.sessionName
                            val nextPulse = if (newRegularFile != null && !detectedAgent.isNullOrBlank()) {
                                detectedAgent to System.nanoTime()
                            } else {
                                state.lastOutboxDetectionPulse
                            }
                            state.copy(
                                isLoading = false,
                                listingPage = page,
                                pageIndex = page.pageIndex,
                                retentionBanner = ExportRetentionBannerPolicy.evaluate(
                                    rootKind = page.rootKind,
                                    entries = page.entries,
                                    serverFreeBytes = freeBytes
                                ),
                                lastOutboxDetectionPulse = nextPulse,
                                errorMessage = null,
                                statusBanner = banner
                            )
                        }
                    }
                    is SshResult.Failure -> {
                        val desc = ExportErrorCatalog.fromSshFailure(result)
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = "${desc.title}: ${desc.userMessage}"
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    /**
     * Dipanggil berkala tiap `30 dtk` oleh UI saat layar Outbox terlihat di foreground.
     * Mengecek `lstat` `mtime` dahulu dan hanya menjalankan `readdir` penuh bila berubah.
     */
    fun checkAndRefreshIfModified() {
        val state = _uiState.value
        if (!state.isDialogOpen || !state.isSshConnected || !state.preferences.autoRefreshEnabled) {
            return
        }
        if (state.isLoading || state.isAutoCheckingMtime) return
        val currentListing = state.listingPage ?: return
        val request = buildBrowseRequest(state)

        mtimeCheckJob?.cancel()
        mtimeCheckJob = viewModelScope.launch(dispatchers.main) {
            _uiState.update { it.copy(isAutoCheckingMtime = true) }
            try {
                when (val changedRes = outboxBrowser.checkDirectoryChanged(request, currentListing.currentDirMtimeSec)) {
                    is SshResult.Success -> {
                        _uiState.update { it.copy(isAutoCheckingMtime = false) }
                        if (changedRes.data) {
                            refreshListing(resetPage = false, fromMtimeChange = true)
                        }
                    }
                    is SshResult.Failure -> {
                        _uiState.update { it.copy(isAutoCheckingMtime = false) }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun buildBrowseRequest(state: OutboxUiState): OutboxBrowseRequest {
        val tab = state.selectedTab
        return OutboxBrowseRequest(
            rootKind = tab.rootKind,
            agentSession = (tab as? OutboxSourceTab.AgentOutbox)?.sessionName,
            allowlistRootPath = (tab as? OutboxSourceTab.AllowlistProject)?.rootPath,
            currentPath = state.currentPath,
            knownAgents = state.knownAgents,
            showHiddenFiles = state.preferences.showHiddenFiles,
            typeFilter = state.typeFilter,
            sortOrder = state.sortOrder,
            searchQuery = state.searchQuery,
            pageIndex = state.pageIndex
        )
    }

    private fun buildSourceTabs(
        knownAgents: List<String>,
        allowlistRoots: List<String>
    ): List<OutboxSourceTab> {
        val list = mutableListOf<OutboxSourceTab>()
        for (agent in knownAgents) {
            list.add(OutboxSourceTab.AgentOutbox(agent))
        }
        list.add(OutboxSourceTab.AllOutbox)
        for (root in allowlistRoots) {
            list.add(OutboxSourceTab.AllowlistProject(root))
        }
        return list
    }

    fun requestDeleteOutboxEntry(entry: OutboxEntry) {
        if (entry.isReadOnly) {
            _uiState.update {
                it.copy(errorMessage = "Folder Allowlist bersifat Read-Only; penghapusan di server ditolak.")
            }
            return
        }
        if (entry.isBlockedSymlink || (!entry.isRegularFile && !entry.isDirectory)) {
            _uiState.update {
                it.copy(errorMessage = "Hanya berkas reguler atau folder Outbox yang dapat dihapus.")
            }
            return
        }
        _uiState.update {
            it.copy(
                pendingDeleteEntry = entry,
                errorMessage = null
            )
        }
    }

    fun dismissDeleteOutboxConfirmation() {
        if (_uiState.value.isDeletingRemoteEntry) return
        _uiState.update { it.copy(pendingDeleteEntry = null) }
    }

    fun confirmDeleteOutboxEntry() {
        val target = _uiState.value.pendingDeleteEntry ?: return
        if (_uiState.value.isDeletingRemoteEntry) return
        _uiState.update { it.copy(isDeletingRemoteEntry = true, errorMessage = null) }
        viewModelScope.launch(dispatchers.main) {
            try {
                when (val result = outboxBrowser.deleteOutboxEntry(target)) {
                    is SshResult.Success -> {
                        val successBanner = if (target.isDirectory) {
                            "Folder '${target.displayName}' beserta isinya dihapus dari Outbox server."
                        } else {
                            "Berkas '${target.displayName}' dihapus dari Outbox server."
                        }
                        _uiState.update { state ->
                            val activePreviewEntry = when (val p = state.previewState) {
                                is OutboxPreviewState.Loading -> p.entry
                                is OutboxPreviewState.TextReady -> p.entry
                                is OutboxPreviewState.BinaryRejected -> p.entry
                                is OutboxPreviewState.ImageReady -> p.entry
                                is OutboxPreviewState.PdfReady -> p.entry
                                is OutboxPreviewState.VideoReady -> p.entry
                                is OutboxPreviewState.ArchiveReady -> p.entry
                                is OutboxPreviewState.MetadataOnly -> p.entry
                                OutboxPreviewState.Closed -> null
                            }
                            val clearPreview = activePreviewEntry?.let {
                                it.remotePath == target.remotePath ||
                                    (target.isDirectory && it.remotePath.startsWith("${target.remotePath}/"))
                            } == true
                            val clearDetail = state.selectedEntryDetail?.let {
                                it.remotePath == target.remotePath ||
                                    (target.isDirectory && it.remotePath.startsWith("${target.remotePath}/"))
                            } == true
                            val resetCurrentPath = state.currentPath != null && (
                                state.currentPath == target.remotePath ||
                                    (target.isDirectory && state.currentPath.startsWith("${target.remotePath}/"))
                                )
                            state.copy(
                                pendingDeleteEntry = null,
                                isDeletingRemoteEntry = false,
                                currentPath = if (resetCurrentPath) null else state.currentPath,
                                selectedEntryDetail = if (clearDetail) null else state.selectedEntryDetail,
                                previewState = if (clearPreview) OutboxPreviewState.Closed else state.previewState,
                                selectedEntriesById = state.selectedEntriesById - target.id,
                                statusBanner = successBanner,
                                errorMessage = null
                            )
                        }
                        refreshListing(resetPage = false, preserveBanner = successBanner)
                    }
                    is SshResult.Failure -> {
                        val desc = ExportErrorCatalog.fromSshFailure(result)
                        _uiState.update {
                            it.copy(
                                pendingDeleteEntry = null,
                                isDeletingRemoteEntry = false,
                                errorMessage = "${desc.title}: ${desc.userMessage}"
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isDeletingRemoteEntry = false) }
                throw ce
            }
        }
    }

    fun openOutboxInstructionDialog() {
        val state = _uiState.value
        val activeAgentTab = (state.selectedTab as? OutboxSourceTab.AgentOutbox)?.sessionName
        val agents = state.knownAgents
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val chosenAgent = activeAgentTab?.takeIf { it.isNotBlank() } ?: agents.firstOrNull().orEmpty()
        if (chosenAgent.isEmpty()) {
            _uiState.update {
                it.copy(errorMessage = "Belum ada sesi agen tmux aktif untuk dikirimi instruksi Outbox.")
            }
            return
        }
        val preview = runCatching {
            OutboxInstructionBuilder.buildInstructionPayload(
                agentSession = chosenAgent,
                customTemplate = OutboxInstructionBuilder.DEFAULT_TEMPLATE
            )
        }.getOrElse { err ->
            _uiState.update { it.copy(errorMessage = err.message ?: "Nama agen tidak valid.") }
            return
        }
        _uiState.update {
            it.copy(
                instructionDialogState = OutboxInstructionDialogState(
                    targetAgent = chosenAgent,
                    availableAgents = if (chosenAgent in agents) agents else listOf(chosenAgent) + agents,
                    customTemplate = OutboxInstructionBuilder.DEFAULT_TEMPLATE,
                    previewText = preview
                ),
                errorMessage = null
            )
        }
    }

    fun selectInstructionTargetAgent(agentSession: String) {
        val dlg = _uiState.value.instructionDialogState ?: return
        val preview = runCatching {
            OutboxInstructionBuilder.buildInstructionPayload(agentSession, dlg.customTemplate)
        }.getOrNull() ?: return
        _uiState.update {
            it.copy(
                instructionDialogState = dlg.copy(
                    targetAgent = agentSession,
                    previewText = preview
                )
            )
        }
    }

    fun updateInstructionTemplate(rawTemplate: String) {
        val dlg = _uiState.value.instructionDialogState ?: return
        val cleanTemplate = rawTemplate
            .replace('\n', ' ')
            .replace('\r', ' ')
            .take(OutboxInstructionBuilder.MAX_TEMPLATE_LENGTH)
        val preview = runCatching {
            OutboxInstructionBuilder.buildInstructionPayload(dlg.targetAgent, cleanTemplate)
        }.getOrDefault(dlg.previewText)
        _uiState.update {
            it.copy(
                instructionDialogState = dlg.copy(
                    customTemplate = cleanTemplate,
                    previewText = preview
                )
            )
        }
    }

    fun dismissInstructionDialog() {
        _uiState.update { it.copy(instructionDialogState = null) }
    }

    fun confirmSendOutboxInstruction(agentStatuses: Map<String, AgentStatus> = emptyMap()) {
        val dlg = _uiState.value.instructionDialogState ?: return
        val sender = tmuxSender ?: run {
            _uiState.update {
                it.copy(
                    instructionDialogState = null,
                    errorMessage = "Pengirim instruksi tmux belum tersedia."
                )
            }
            return
        }
        _uiState.update { it.copy(instructionDialogState = dlg.copy(isSending = true)) }
        viewModelScope.launch(dispatchers.io) {
            val result = sender.sendOutboxInstruction(
                sessionName = dlg.targetAgent,
                agentStatus = agentStatuses[dlg.targetAgent],
                customTemplate = dlg.customTemplate
            )
            when (result.status) {
                ChatDeliveryStatus.FAILED -> _uiState.update {
                    it.copy(
                        instructionDialogState = null,
                        errorMessage = result.errorMessage ?: "Gagal menyisipkan instruksi Outbox."
                    )
                }
                ChatDeliveryStatus.HELD_FOR_AGENT_BUSY -> _uiState.update {
                    it.copy(
                        instructionDialogState = null,
                        statusBanner = "Instruksi Outbox disisipkan ke prompt ${dlg.targetAgent} (tanpa Enter; agen ${result.heldReasonStatus?.name ?: "sibuk"})."
                    )
                }
                ChatDeliveryStatus.INSERTED_WITHOUT_ENTER,
                ChatDeliveryStatus.SENT_WITH_ENTER -> _uiState.update {
                    it.copy(
                        instructionDialogState = null,
                        statusBanner = "Instruksi Outbox disisipkan ke prompt ${dlg.targetAgent} tanpa menekan Enter."
                    )
                }
            }
        }
    }

    private fun refreshServerDiskHealth() {
        if (!_uiState.value.isSshConnected) return
        viewModelScope.launch(dispatchers.main) {
            try {
                when (val res = outboxBrowser.checkServerFreeDiskBytes()) {
                    is SshResult.Success -> {
                        val freeBytes = res.data
                        val lowBytes = freeBytes.takeIf { it < PreviewQuotaPolicy.SERVER_MIN_FREE_BYTES }
                        _uiState.update { state ->
                            val page = state.listingPage
                            state.copy(
                                serverFreeBytes = freeBytes,
                                serverLowDiskBytes = lowBytes,
                                retentionBanner = if (page != null) {
                                    ExportRetentionBannerPolicy.evaluate(
                                        rootKind = page.rootKind,
                                        entries = page.entries,
                                        serverFreeBytes = freeBytes
                                    )
                                } else {
                                    ExportRetentionBannerPolicy.evaluate(
                                        rootKind = state.selectedTab.rootKind,
                                        entries = emptyList(),
                                        serverFreeBytes = freeBytes
                                    )
                                }
                            )
                        }
                    }
                    is SshResult.Failure -> Unit
                }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    companion object {
        fun provideFactory(
            outboxBrowser: OutboxBrowser,
            preferencesDataStore: ExportPreferencesDataStore,
            sshRepository: SshRepository,
            dispatchers: AppDispatchers = DefaultAppDispatchers,
            downloadManager: DownloadManager? = null,
            isUnmeteredWifiProvider: () -> Boolean = { true },
            previewService: PreviewService? = null,
            tmuxSender: TmuxSender? = null
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return OutboxViewModel(
                        outboxBrowser = outboxBrowser,
                        preferencesDataStore = preferencesDataStore,
                        sshRepository = sshRepository,
                        dispatchers = dispatchers,
                        downloadManager = downloadManager,
                        isUnmeteredWifiProvider = isUnmeteredWifiProvider,
                        previewService = previewService,
                        tmuxSender = tmuxSender
                    ) as T
                }
            }
        }
    }
}
