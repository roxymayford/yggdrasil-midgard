package com.roxymayford.roxterm.ui.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.data.export.HomeBrowseRequest
import com.roxymayford.roxterm.data.export.HomeDirectoryBrowser
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.CreatedHomeDirectory
import com.roxymayford.roxterm.domain.model.ExportErrorCatalog
import com.roxymayford.roxterm.domain.model.HomeDirectoryEntry
import com.roxymayford.roxterm.domain.model.HomeDirectoryListingPage
import com.roxymayford.roxterm.domain.model.OutboxSortOrder
import com.roxymayford.roxterm.domain.model.OutboxTypeFilter
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.ui.world.WorldMovementMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * State tampilan penjelajah direktori `$HOME` (`~`) yang diakses lewat menu Home.
 * Hanya menyediakan penjelajahan dan pembuatan folder baru (`mkdir`), tanpa operasi hapus.
 */
@Immutable
data class HomeDirectoryUiState(
    val isDialogOpen: Boolean = false,
    val isSshConnected: Boolean = false,
    val isLoading: Boolean = false,
    val isCreatingDirectory: Boolean = false,
    val currentPath: String? = null,
    val listingPage: HomeDirectoryListingPage? = null,
    val searchQuery: String = "",
    val typeFilter: OutboxTypeFilter = OutboxTypeFilter.ALL,
    val sortOrder: OutboxSortOrder = OutboxSortOrder.NAME_ASC,
    val showHiddenFiles: Boolean = false,
    val pageIndex: Int = 0,
    val showCreateFolderModal: Boolean = false,
    val createFolderDraft: String = "",
    val createFolderError: String? = null,
    val selectedFileInfo: HomeDirectoryEntry? = null,
    val errorMessage: String? = null,
    val statusBanner: String? = null
)

/**
 * Pengelola state untuk melihat dan membuat direktori di dalam `$HOME` (`~`) melalui
 * [HomeDirectoryBrowser], sekaligus menyinkronkan folder baru dengan dialog `+ Agen Baru`.
 */
class HomeDirectoryViewModel(
    private val homeDirectoryBrowser: HomeDirectoryBrowser,
    private val sshRepository: SshRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HomeDirectoryUiState(
            isSshConnected = sshRepository.connectionState.value is ConnectionState.Connected
        )
    )
    val uiState: StateFlow<HomeDirectoryUiState> = _uiState.asStateFlow()

    private val _createdDirectoryEvents = MutableSharedFlow<CreatedHomeDirectory>(extraBufferCapacity = 8)
    val createdDirectoryEvents: Flow<CreatedHomeDirectory> = _createdDirectoryEvents.asSharedFlow()

    private val _openCreateSessionAtPathEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val openCreateSessionAtPathEvents: Flow<String> = _openCreateSessionAtPathEvents.asSharedFlow()

    private var loadDirectoryJob: Job? = null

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
    }

    fun openDialog(initialPath: String? = null) {
        _uiState.update {
            it.copy(
                isDialogOpen = true,
                currentPath = initialPath?.trim()?.takeIf { path -> path.isNotEmpty() },
                pageIndex = 0,
                showCreateFolderModal = false,
                createFolderDraft = "",
                createFolderError = null,
                selectedFileInfo = null,
                errorMessage = null,
                statusBanner = null
            )
        }
        refreshListing(resetPage = true)
    }

    fun dismissDialog() {
        loadDirectoryJob?.cancel()
        _uiState.update {
            it.copy(
                isDialogOpen = false,
                isLoading = false,
                isCreatingDirectory = false,
                showCreateFolderModal = false,
                createFolderDraft = "",
                createFolderError = null,
                selectedFileInfo = null
            )
        }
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
        _uiState.update { it.copy(showHiddenFiles = !it.showHiddenFiles, pageIndex = 0) }
        refreshListing(resetPage = true)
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
        if (current == page.homeRealPath || !current.startsWith("${page.homeRealPath}/")) {
            return
        }
        val parent = current.substringBeforeLast('/')
        val safeParent = runCatching {
            OutboxPathValidator.validateHomeDirectoryTarget(parent, page.homeRealPath)
        }.getOrNull() ?: page.homeRealPath
        _uiState.update {
            it.copy(
                currentPath = if (safeParent == page.homeRealPath) null else safeParent,
                pageIndex = 0,
                errorMessage = null,
                statusBanner = null
            )
        }
        refreshListing(resetPage = true)
    }

    fun onEntryClicked(entry: HomeDirectoryEntry) {
        if (entry.isBlockedSymlink) {
            _uiState.update {
                it.copy(statusBanner = "Symlink '${entry.displayName}' diblokir demi keamanan.")
            }
            return
        }
        if (entry.isDirectory) {
            val homeRoot = _uiState.value.listingPage?.homeRealPath ?: return
            val validated = runCatching {
                OutboxPathValidator.validateHomeDirectoryTarget(entry.remotePath, homeRoot)
            }.getOrElse { error ->
                _uiState.update {
                    it.copy(errorMessage = error.message ?: "Direktori ditolak.")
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
        _uiState.update { it.copy(selectedFileInfo = entry) }
    }

    fun dismissFileInfo() {
        _uiState.update { it.copy(selectedFileInfo = null) }
    }

    fun openCreateFolderModal() {
        if (!_uiState.value.isSshConnected) {
            _uiState.update {
                it.copy(errorMessage = "Hubungkan SSH terlebih dahulu untuk membuat folder di \$HOME.")
            }
            return
        }
        _uiState.update {
            it.copy(
                showCreateFolderModal = true,
                createFolderDraft = "",
                createFolderError = null,
                errorMessage = null
            )
        }
    }

    fun dismissCreateFolderModal() {
        if (_uiState.value.isCreatingDirectory) return
        _uiState.update {
            it.copy(
                showCreateFolderModal = false,
                createFolderDraft = "",
                createFolderError = null
            )
        }
    }

    fun onCreateFolderDraftChanged(draft: String) {
        _uiState.update {
            it.copy(
                createFolderDraft = draft,
                createFolderError = null
            )
        }
    }

    fun confirmCreateFolder() {
        val state = _uiState.value
        if (state.isCreatingDirectory) return
        if (!state.isSshConnected) {
            _uiState.update {
                it.copy(createFolderError = "Koneksi SSH terputus. Sambungkan ulang sebelum membuat folder.")
            }
            return
        }

        val validName = try {
            OutboxPathValidator.validateNewFolderName(state.createFolderDraft)
        } catch (e: IllegalArgumentException) {
            _uiState.update {
                it.copy(createFolderError = e.message ?: "Nama folder tidak valid.")
            }
            return
        }

        val parentPath = state.listingPage?.currentPath ?: state.currentPath
        _uiState.update {
            it.copy(
                isCreatingDirectory = true,
                createFolderError = null,
                errorMessage = null
            )
        }

        viewModelScope.launch(dispatchers.main) {
            try {
                when (val result = homeDirectoryBrowser.createDirectory(parentPath, validName)) {
                    is SshResult.Success -> {
                        val created = result.data
                        val displayCreated = if (created.createdPath.startsWith("${created.homeRealPath}/")) {
                            "~/${created.createdPath.removePrefix("${created.homeRealPath}/")}"
                        } else {
                            created.createdPath
                        }
                        val banner = "Folder '${created.folderName}' dibuat di $displayCreated."
                        _uiState.update {
                            it.copy(
                                isCreatingDirectory = false,
                                showCreateFolderModal = false,
                                createFolderDraft = "",
                                createFolderError = null,
                                statusBanner = banner,
                                errorMessage = null
                            )
                        }
                        _createdDirectoryEvents.tryEmit(created)
                        refreshListing(resetPage = false, preserveBanner = banner)
                    }
                    is SshResult.Failure -> {
                        _uiState.update {
                            it.copy(
                                isCreatingDirectory = false,
                                createFolderError = result.message
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isCreatingDirectory = false) }
                throw ce
            }
        }
    }

    fun requestCreateAgentInCurrentDirectory() {
        val state = _uiState.value
        val page = state.listingPage
        val targetPath = page?.currentPath ?: state.currentPath ?: "~"
        val friendlyTarget = if (page != null && targetPath == page.homeRealPath) {
            "~"
        } else {
            targetPath
        }
        if (!WorldMovementMath.isValidWorkdir(friendlyTarget)) {
            _uiState.update {
                it.copy(
                    errorMessage = "Path folder ini mengandung karakter yang belum didukung oleh workdir sesi tmux."
                )
            }
            return
        }
        dismissDialog()
        _openCreateSessionAtPathEvents.tryEmit(friendlyTarget)
    }

    fun clearBanner() {
        _uiState.update { it.copy(errorMessage = null, statusBanner = null) }
    }

    fun refreshListing(
        resetPage: Boolean = false,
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

        val state = _uiState.value
        val request = HomeBrowseRequest(
            currentPath = state.currentPath,
            showHiddenFiles = state.showHiddenFiles,
            typeFilter = state.typeFilter,
            sortOrder = state.sortOrder,
            searchQuery = state.searchQuery,
            pageIndex = state.pageIndex
        )

        loadDirectoryJob?.cancel()
        loadDirectoryJob = viewModelScope.launch(dispatchers.main) {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                when (val result = homeDirectoryBrowser.listHomeDirectoryPage(request)) {
                    is SshResult.Success -> {
                        val page = result.data
                        val banner = if (page.blockedSymlinkCount > 0) {
                            "${page.blockedSymlinkCount} symlink ditemukan dan diblokir demi keamanan."
                        } else {
                            preserveBanner
                        }
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                listingPage = page,
                                pageIndex = page.pageIndex,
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

    companion object {
        fun provideFactory(
            homeDirectoryBrowser: HomeDirectoryBrowser,
            sshRepository: SshRepository,
            dispatchers: AppDispatchers = DefaultAppDispatchers
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return HomeDirectoryViewModel(
                        homeDirectoryBrowser = homeDirectoryBrowser,
                        sshRepository = sshRepository,
                        dispatchers = dispatchers
                    ) as T
                }
            }
        }
    }
}
