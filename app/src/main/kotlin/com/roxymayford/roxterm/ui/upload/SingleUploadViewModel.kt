package com.roxymayford.roxterm.ui.upload

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.data.export.DownloadManager
import com.roxymayford.roxterm.data.export.FileSaver
import com.roxymayford.roxterm.data.local.ExportPreferencesDataStore
import com.roxymayford.roxterm.data.local.RosterDataStore
import com.roxymayford.roxterm.data.local.UploadPreferencesDataStore
import com.roxymayford.roxterm.data.upload.ImagePreprocessor
import com.roxymayford.roxterm.data.upload.InboxRepository
import com.roxymayford.roxterm.data.upload.InboxSyncState
import com.roxymayford.roxterm.data.upload.LocalFileStager
import com.roxymayford.roxterm.data.upload.LocalStagingResult
import com.roxymayford.roxterm.data.upload.ServerInboxEntry
import com.roxymayford.roxterm.data.upload.TmuxSender
import com.roxymayford.roxterm.data.upload.UploadManager
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.AgentUploadConfig
import com.roxymayford.roxterm.domain.model.AgentUploadPreset
import com.roxymayford.roxterm.domain.model.ChatDeliveryStatus
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.DownloadNetworkPolicy
import com.roxymayford.roxterm.domain.model.DownloadState
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import com.roxymayford.roxterm.domain.model.PendingShareBatch
import com.roxymayford.roxterm.domain.model.PendingShareItem
import com.roxymayford.roxterm.domain.model.UploadErrorCatalog
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadNetworkPolicy
import com.roxymayford.roxterm.domain.model.UploadPreferencesState
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadQuotaValidation
import com.roxymayford.roxterm.domain.model.UploadSourceKind
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.domain.repository.TmuxRepository
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tab aktif pada modal Upload Composer, Antrean Latar Belakang, & Riwayat Server.
 */
enum class UploadSheetTab {
    COMPOSER,
    QUEUE,
    HISTORY,
    DOWNLOADS
}

/**
 * Event sekali-tembak UI untuk memberi umpan balik ringkas saat antrean atau penyisipan chat berjalan.
 */
@Immutable
sealed interface UploadUiEvent {
    data class QueueStatusToast(val message: String) : UploadUiEvent
}

/**
 * Penggabung deterministik daftar sesi agen yang tersedia untuk dropdown tujuan upload
 * (`live tmux` -> `world` -> `roster lokal` -> `riwayat`).
 */
internal object UploadAgentListMerger {
    fun mergeAgents(
        liveAgents: List<String>,
        worldAgents: List<String>,
        rosterAgents: List<String>,
        historyAgents: List<String> = emptyList()
    ): List<String> {
        val result = LinkedHashSet<String>()
        for (source in listOf(liveAgents, worldAgents, rosterAgents, historyAgents)) {
            for (raw in source) {
                val clean = raw.trim()
                if (clean.isNotEmpty()) {
                    result.add(clean)
                }
            }
        }
        return result.toList()
    }
}

/**
 * State tampilan untuk modal upload multi-file (`1..10`), pengaturan per agent, serta lembar antrean `WorkManager`.
 */
@Immutable
data class SingleUploadUiState(
    val isDialogOpen: Boolean = false,
    val activeTab: UploadSheetTab = UploadSheetTab.COMPOSER,
    val isSshConnected: Boolean = false,
    val availableAgents: List<String> = emptyList(),
    val selectedTargetAgent: String = "",
    val agentStatuses: Map<String, AgentStatus> = emptyMap(),
    val selectedAgentStatus: AgentStatus? = null,
    val isRefreshingAgents: Boolean = false,
    val liveSessionNames: Set<String> = emptySet(),
    val caption: String = "",
    val preferencesState: UploadPreferencesState = UploadPreferencesState(),
    val activeAgentConfig: AgentUploadConfig = AgentUploadConfig(),
    val promptPreviewText: String = "",
    val stagedBatch: List<PendingShareItem> = emptyList(),
    val queueTasks: List<UploadTaskItem> = emptyList(),
    val activeUploadCount: Int = 0,
    val downloadQueueTasks: List<DownloadTaskItem> = emptyList(),
    val savedDownloadHistory: List<DownloadTaskItem> = emptyList(),
    val missingSavedDownloadIds: Set<String> = emptySet(),
    val activeDownloadCount: Int = 0,
    val downloadNetworkPolicy: DownloadNetworkPolicy = DownloadNetworkPolicy.CONFIRM_CELLULAR_OVER_100MB,
    val inboxSyncState: InboxSyncState = InboxSyncState(),
    val pendingDeleteServerEntry: ServerInboxEntry? = null,
    val resizeImagesOverride: Boolean = false,
    val stripExifOverride: Boolean = true,
    val hasCustomMediaOverrides: Boolean = false,
    val pendingRiskyConfirmation: List<PendingShareItem> = emptyList(),
    val isStaging: Boolean = false,
    val isEnqueuing: Boolean = false,
    val statusMessage: String? = null,
    val isError: Boolean = false
) {
    val totalActiveTransferCount: Int
        get() = activeUploadCount + activeDownloadCount
}

/**
 * ViewModel pengelola seleksi multi-file (`Photo Picker` / `SAF` / `Share Sheet`), penyimpanan template
 * & kebijakan Wi-Fi, prapemrosesan media, pengantrean tugas latar belakang ke [UploadManager] / `WorkManager`,
 * serta sinkronisasi & pengelolaan riwayat server melalui [InboxRepository].
 */
class SingleUploadViewModel(
    private val localFileStager: LocalFileStager,
    private val imagePreprocessor: ImagePreprocessor,
    private val uploadManager: UploadManager,
    private val inboxRepository: InboxRepository,
    private val tmuxSender: TmuxSender,
    private val uploadPreferencesDataStore: UploadPreferencesDataStore,
    private val sshRepository: SshRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val downloadManager: DownloadManager? = null,
    private val exportPreferencesDataStore: ExportPreferencesDataStore? = null,
    private val fileSaver: FileSaver? = null,
    private val tmuxRepository: TmuxRepository? = null,
    private val rosterDataStore: RosterDataStore? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SingleUploadUiState(
            isSshConnected = sshRepository.connectionState.value is ConnectionState.Connected
        )
    )
    val uiState: StateFlow<SingleUploadUiState> = _uiState.asStateFlow()

    private val _events = Channel<UploadUiEvent>(Channel.BUFFERED)
    val events: Flow<UploadUiEvent> = _events.receiveAsFlow()

    private var stagingJob: Job? = null
    private var saveTemplateDebounceJob: Job? = null
    private var syncInboxJob: Job? = null
    private var refreshAgentsJob: Job? = null

    private var latestRosterAgents: List<String> = emptyList()
    private var latestWorldAgents: List<String> = emptyList()
    private var latestLiveAgents: List<String> = emptyList()
    private var latestWorldStatuses: Map<String, AgentStatus> = emptyMap()
    private var latestLiveStatuses: Map<String, AgentStatus> = emptyMap()

    init {
        viewModelScope.launch(dispatchers.main) {
            sshRepository.connectionState.collect { conn ->
                val connected = conn is ConnectionState.Connected
                _uiState.update { it.copy(isSshConnected = connected) }
                if (connected && _uiState.value.isDialogOpen) {
                    refreshAvailableAgents()
                }
            }
        }
        if (rosterDataStore != null) {
            viewModelScope.launch(dispatchers.main) {
                rosterDataStore.entriesFlow.collect { entries ->
                    val active = entries.filter { !it.isSessionMissing }.map { it.sessionName }
                    val missing = entries.filter { it.isSessionMissing }.map { it.sessionName }
                    latestRosterAgents = active + missing
                    recomputeAvailableAgents()
                }
            }
        }
        viewModelScope.launch(dispatchers.main) {
            uploadPreferencesDataStore.preferencesFlow.collect { prefs ->
                _uiState.update { state ->
                    val cleanSelected = state.selectedTargetAgent.trim()
                    val resolvedConfig = if (cleanSelected.isNotEmpty()) {
                        val saved = prefs.perAgentConfigs[cleanSelected]
                        if (saved != null) {
                            saved.copy(
                                customTemplate = if (
                                    saveTemplateDebounceJob?.isActive == true &&
                                    state.activeAgentConfig.sessionName == cleanSelected
                                ) {
                                    state.activeAgentConfig.customTemplate
                                } else {
                                    saved.customTemplate
                                }
                            )
                        } else {
                            prefs.resolveForAgent(cleanSelected)
                        }
                    } else {
                        prefs.resolveForAgent("")
                    }
                    state.withMergedAgents(
                        state.copy(
                            preferencesState = prefs,
                            activeAgentConfig = resolvedConfig,
                            resizeImagesOverride = if (state.hasCustomMediaOverrides) {
                                state.resizeImagesOverride
                            } else {
                                prefs.resizeImages1568
                            },
                            stripExifOverride = if (state.hasCustomMediaOverrides) {
                                state.stripExifOverride
                            } else {
                                prefs.stripExifAndGps
                            }
                        ),
                        autoSelectIfEmpty = false
                    )
                }
            }
        }
        viewModelScope.launch(dispatchers.main) {
            uploadManager.tasksFlow.collect { storedTasks ->
                val ordered = storedTasks.asReversed()
                val activeCount = storedTasks.count { item ->
                    item.state == UploadState.QUEUED ||
                        item.state == UploadState.PREPARING ||
                        item.state == UploadState.UPLOADING ||
                        item.state == UploadState.VERIFYING
                }
                _uiState.update { state ->
                    state.withMergedAgents(
                        state.copy(
                            queueTasks = ordered,
                            activeUploadCount = activeCount
                        ),
                        autoSelectIfEmpty = false
                    )
                }
                inboxRepository.refreshLocalReconciliation()
            }
        }
        viewModelScope.launch(dispatchers.main) {
            inboxRepository.syncState.collect { sync ->
                _uiState.update { state ->
                    state.withMergedAgents(
                        state.copy(inboxSyncState = sync),
                        autoSelectIfEmpty = false
                    )
                }
            }
        }
        if (downloadManager != null) {
            viewModelScope.launch(dispatchers.main) {
                downloadManager.tasksFlow.collect { storedDownloads ->
                    val reversed = storedDownloads.asReversed()
                    val queueItems = reversed.filter { it.state != DownloadState.SAVED }
                    val savedItems = reversed.filter { it.state == DownloadState.SAVED }
                    val activeDlCount = queueItems.count { item ->
                        item.state == DownloadState.QUEUED ||
                            item.state == DownloadState.DOWNLOADING ||
                            item.state == DownloadState.VERIFYING
                    }
                    _uiState.update { state ->
                        val knownIds = savedItems.map { it.taskId }.toSet()
                        state.copy(
                            downloadQueueTasks = queueItems,
                            savedDownloadHistory = savedItems,
                            missingSavedDownloadIds = state.missingSavedDownloadIds.intersect(knownIds),
                            activeDownloadCount = activeDlCount
                        )
                    }
                    if (_uiState.value.isDialogOpen && _uiState.value.activeTab == UploadSheetTab.DOWNLOADS) {
                        syncSavedDownloadsAvailability()
                    }
                }
            }
        }
        if (exportPreferencesDataStore != null) {
            viewModelScope.launch(dispatchers.main) {
                exportPreferencesDataStore.preferencesFlow.collect { exportPrefs ->
                    _uiState.update { state ->
                        state.copy(downloadNetworkPolicy = exportPrefs.networkPolicy)
                    }
                }
            }
        }
    }

    /**
     * Memperbarui daftar sesi & status terkini dari dunia 2D agar dropdown dan guard `Auto-Enter` selalu akurat.
     */
    fun updateKnownAgentSnapshot(
        availableAgents: List<String>,
        statuses: Map<String, AgentStatus>
    ) {
        val cleanWorld = availableAgents.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanWorld.isNotEmpty()) {
            latestWorldAgents = cleanWorld
        }
        if (statuses.isNotEmpty()) {
            latestWorldStatuses = statuses
        }
        recomputeAvailableAgents()
    }

    /**
     * Memperbarui peta status terkini seluruh sesi agent agar guard `Auto-Enter` selalu akurat.
     */
    fun updateKnownAgentStatuses(statuses: Map<String, AgentStatus>) {
        if (statuses.isNotEmpty()) {
            latestWorldStatuses = statuses
        }
        recomputeAvailableAgents()
    }

    /**
     * Menyegarkan daftar sesi `tmux` aktif langsung dari server via SSH agar dropdown tujuan selalu mutakhir.
     */
    fun refreshAvailableAgents() {
        val repo = tmuxRepository ?: return
        if (!_uiState.value.isSshConnected) return
        refreshAgentsJob?.cancel()
        refreshAgentsJob = viewModelScope.launch(dispatchers.main) {
            _uiState.update { it.copy(isRefreshingAgents = true) }
            try {
                when (val result = withContext(dispatchers.io) { repo.listAgentSessions() }) {
                    is SshResult.Success -> {
                        latestLiveAgents = result.data
                            .map { it.sessionName.trim() }
                            .filter { it.isNotEmpty() }
                            .distinct()
                        latestLiveStatuses = result.data.associate { it.sessionName.trim() to it.status }
                        _uiState.update { state ->
                            state.withMergedAgents(state.copy(isRefreshingAgents = false))
                        }
                    }
                    is SshResult.Failure -> {
                        _uiState.update { it.copy(isRefreshingAgents = false) }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _uiState.update { it.copy(isRefreshingAgents = false) }
            }
        }
    }

    /**
     * Membuka dialog Composer/Antrean & mengisi daftar sesi agent beserta status terkininya.
     */
    fun openDialog(
        preferredAgent: String?,
        availableAgents: List<String>,
        agentStatuses: Map<String, AgentStatus> = _uiState.value.agentStatuses,
        initialTab: UploadSheetTab = UploadSheetTab.COMPOSER
    ) {
        val cleanArgAgents = availableAgents
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (cleanArgAgents.isNotEmpty()) {
            latestWorldAgents = cleanArgAgents
        }
        if (agentStatuses.isNotEmpty()) {
            latestWorldStatuses = agentStatuses
        }
        _uiState.update { state ->
            val resetMedia = state.stagedBatch.isEmpty()
            state.withMergedAgents(
                state.copy(
                    isDialogOpen = true,
                    activeTab = initialTab,
                    resizeImagesOverride = if (resetMedia) state.preferencesState.resizeImages1568 else state.resizeImagesOverride,
                    stripExifOverride = if (resetMedia) state.preferencesState.stripExifAndGps else state.stripExifOverride,
                    hasCustomMediaOverrides = if (resetMedia) false else state.hasCustomMediaOverrides,
                    pendingRiskyConfirmation = emptyList()
                ),
                preferredAgent = preferredAgent
            )
        }
        if (_uiState.value.isSshConnected) {
            refreshAvailableAgents()
        }
        if (initialTab == UploadSheetTab.HISTORY && _uiState.value.isSshConnected) {
            syncServerInboxInternal(force = false)
        } else if (initialTab == UploadSheetTab.DOWNLOADS) {
            syncSavedDownloadsAvailability()
        }
    }

    /**
     * Mengimpor batch file yang baru dibagikan lewat Android Share Sheet langsung ke tab Composer.
     */
    fun importPendingShareBatch(
        batch: PendingShareBatch,
        availableAgents: List<String>,
        agentStatuses: Map<String, AgentStatus>
    ) {
        val cleanArgAgents = availableAgents
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (cleanArgAgents.isNotEmpty()) {
            latestWorldAgents = cleanArgAgents
        }
        if (agentStatuses.isNotEmpty()) {
            latestWorldStatuses = agentStatuses
        }

        _uiState.update { state ->
            val remainingSlots = (UploadQuotaPolicy.MAX_BATCH_FILES - state.stagedBatch.size).coerceAtLeast(0)
            val appended = batch.items.take(remainingSlots)
            val overflowCount = (batch.items.size - appended.size).coerceAtLeast(0)
            val merged = (state.stagedBatch + appended).distinctBy { it.taskId }
            val nextCaption = if (state.caption.isBlank() && batch.suggestedCaption.isNotBlank()) {
                batch.suggestedCaption
            } else {
                state.caption
            }
            val notes = buildList {
                addAll(batch.rejectedNotes)
                if (overflowCount > 0) {
                    add("$overflowCount berkas Share Sheet dilewati karena batas maksimal ${UploadQuotaPolicy.MAX_BATCH_FILES} file.")
                }
            }
            val statusMsg = when {
                notes.isNotEmpty() -> notes.joinToString(" • ")
                merged.isNotEmpty() -> "${appended.size} berkas dari Share Sheet siap dikirim. Pilih agen tujuan."
                else -> state.statusMessage
            }
            state.withMergedAgents(
                state.copy(
                    isDialogOpen = true,
                    activeTab = UploadSheetTab.COMPOSER,
                    stagedBatch = merged,
                    caption = nextCaption,
                    statusMessage = statusMsg,
                    isError = notes.isNotEmpty() && merged.isEmpty()
                )
            )
        }
        if (_uiState.value.isSshConnected) {
            refreshAvailableAgents()
        }
    }

    /**
     * Berpindah antara tab Composer (`Kirim`), `Antrean`, dan `Riwayat` Server.
     */
    fun selectTab(tab: UploadSheetTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == UploadSheetTab.HISTORY && _uiState.value.isSshConnected) {
            syncServerInboxInternal(force = false)
        } else if (tab == UploadSheetTab.DOWNLOADS) {
            syncSavedDownloadsAvailability()
        }
    }

    /**
     * Menutup dialog tanpa menghentikan Worker atau antrean unggahan yang sedang berjalan.
     */
    fun dismissDialog() {
        _uiState.update { it.copy(isDialogOpen = false) }
    }

    /**
     * Memilih sesi agen tujuan di server inbox (`~/roxterm-inbox/<agent>/`) dan memuat konfigurasi template-nya.
     */
    fun selectTargetAgent(agentName: String) {
        val clean = agentName.trim()
        saveTemplateDebounceJob?.cancel()
        _uiState.update { state ->
            val nextConfig = state.preferencesState.resolveForAgent(clean)
            state.withPreviewRecomputed(
                state.copy(
                    selectedTargetAgent = clean,
                    selectedAgentStatus = state.agentStatuses[clean],
                    activeAgentConfig = nextConfig,
                    statusMessage = null,
                    isError = false
                )
            )
        }
    }

    /**
     * Memperbarui caption yang akan dikirim bersama daftar path ke prompt agent.
     */
    fun onCaptionChanged(rawCaption: String) {
        val cleanedInput = rawCaption
            .replace('\n', ' ')
            .replace('\r', ' ')
            .take(MAX_CAPTION_INPUT_LENGTH)
        _uiState.update { state ->
            state.withPreviewRecomputed(state.copy(caption = cleanedInput))
        }
    }

    /**
     * Mengubah preset format template (`PLAIN_PATH`, `AT_PATH`, atau `CUSTOM`) untuk agent aktif.
     */
    fun updateActiveAgentPreset(preset: AgentUploadPreset) {
        updateActiveConfigAndPersist(debounce = false) { cfg ->
            cfg.copy(preset = preset)
        }
    }

    /**
     * Mengubah template pesan kustom untuk agent aktif dengan penyimpanan debounced ke DataStore.
     */
    fun updateActiveAgentCustomTemplate(rawTemplate: String) {
        val cleanInput = rawTemplate.replace('\n', ' ').replace('\r', ' ').take(MAX_TEMPLATE_INPUT_LENGTH)
        updateActiveConfigAndPersist(debounce = true) { cfg ->
            cfg.copy(preset = AgentUploadPreset.CUSTOM, customTemplate = cleanInput)
        }
    }

    /**
     * Mengubah pengaturan `Auto-Enter` untuk agent aktif (tetap dijaga oleh status guard `TmuxSender`).
     */
    fun updateActiveAgentAutoEnter(enabled: Boolean) {
        updateActiveConfigAndPersist(debounce = false) { cfg ->
            cfg.copy(autoEnter = enabled)
        }
    }

    /**
     * Mengaktifkan atau menonaktifkan penanda konten berkas tak tepercaya pada pesan `tmux`.
     */
    fun updateActiveAgentUntrustedNotice(enabled: Boolean) {
        updateActiveConfigAndPersist(debounce = false) { cfg ->
            cfg.copy(wrapUntrustedNotice = enabled)
        }
    }

    /**
     * Mengubah kebijakan jaringan Wi-Fi secara global dari Composer maupun Pengaturan.
     */
    fun updateNetworkPolicy(policy: UploadNetworkPolicy) {
        viewModelScope.launch(dispatchers.io) {
            uploadPreferencesDataStore.updateGlobalDefaults(networkPolicy = policy)
            uploadManager.schedulePendingWork()
        }
    }

    /**
     * Mengubah opsi pengecilan foto (`<= 1568 px` JPEG) khusus untuk kiriman Composer saat ini.
     */
    fun toggleResizeImagesOverride(enabled: Boolean) {
        _uiState.update {
            it.copy(
                resizeImagesOverride = enabled,
                hasCustomMediaOverrides = true
            )
        }
    }

    /**
     * Mengubah opsi penghapusan metadata EXIF & koordinat GPS pada foto untuk kiriman saat ini.
     */
    fun toggleStripExifOverride(enabled: Boolean) {
        _uiState.update {
            it.copy(
                stripExifOverride = enabled,
                hasCustomMediaOverrides = true
            )
        }
    }

    /**
     * Men-stage 1 hingga 10 URI berkas dari Photo Picker / SAF ke cache privat & menghitung SHA-256.
     */
    fun onFileUrisSelected(
        uris: List<Uri>,
        sourceKind: UploadSourceKind
    ) {
        if (uris.isEmpty() || _uiState.value.isEnqueuing) return
        stagingJob?.cancel()

        val existingCount = _uiState.value.stagedBatch.size
        val remainingSlots = (UploadQuotaPolicy.MAX_BATCH_FILES - existingCount).coerceAtLeast(0)
        if (remainingSlots == 0) {
            _uiState.update {
                it.copy(
                    statusMessage = "Maksimal ${UploadQuotaPolicy.MAX_BATCH_FILES} file per kiriman sudah penuh.",
                    isError = true
                )
            }
            return
        }

        val acceptedUris = uris.take(remainingSlots)
        val overflowCount = (uris.size - acceptedUris.size).coerceAtLeast(0)

        _uiState.update {
            it.copy(
                isStaging = true,
                statusMessage = "Menyiapkan ${acceptedUris.size} berkas & menghitung SHA-256...",
                isError = false
            )
        }

        stagingJob = viewModelScope.launch(dispatchers.io) {
            val newlyStaged = mutableListOf<PendingShareItem>()
            val rejectedMessages = mutableListOf<String>()
            if (overflowCount > 0) {
                rejectedMessages.add("Hanya ${UploadQuotaPolicy.MAX_BATCH_FILES} file pertama per kiriman yang dimuat.")
            }

            try {
                for (uri in acceptedUris) {
                    when (val res = localFileStager.stageFromUri(uri, sourceKind)) {
                        is LocalStagingResult.Ready -> {
                            val thumbPath = if (
                                res.category == UploadFileCategory.IMAGE ||
                                    res.category == UploadFileCategory.VIDEO
                            ) {
                                imagePreprocessor.createThumbnail(
                                    taskId = res.taskId,
                                    sourceFile = res.stagingFile,
                                    isVideo = res.category == UploadFileCategory.VIDEO
                                )
                            } else {
                                null
                            }
                            newlyStaged.add(
                                PendingShareItem(
                                    taskId = res.taskId,
                                    stagingPath = res.stagingFile.absolutePath,
                                    originalName = res.originalName,
                                    safeName = res.safeName,
                                    dateFolder = res.dateFolder,
                                    mimeType = res.mimeType,
                                    category = res.category,
                                    sizeBytes = res.sizeBytes,
                                    sha256 = res.sha256,
                                    sourceKind = res.sourceKind,
                                    thumbnailPath = thumbPath
                                )
                            )
                        }
                        is LocalStagingResult.Rejected -> {
                            rejectedMessages.add(res.message)
                        }
                    }
                }
            } catch (ce: CancellationException) {
                for (item in newlyStaged) {
                    localFileStager.deleteStagingFile(item.stagingPath)
                    imagePreprocessor.deleteThumbnail(item.thumbnailPath)
                }
                _uiState.update {
                    it.copy(
                        isStaging = false,
                        statusMessage = "Persiapan berkas dibatalkan.",
                        isError = false
                    )
                }
                throw ce
            }

            _uiState.update { state ->
                val combined = (state.stagedBatch + newlyStaged).take(UploadQuotaPolicy.MAX_BATCH_FILES)
                val summary = when {
                    rejectedMessages.isNotEmpty() && newlyStaged.isEmpty() -> rejectedMessages.joinToString(" • ")
                    rejectedMessages.isNotEmpty() -> "${newlyStaged.size} berkas ditambahkan. ${rejectedMessages.joinToString(" • ")}"
                    else -> "${newlyStaged.size} berkas siap diantrekan."
                }
                state.withPreviewRecomputed(
                    state.copy(
                        isStaging = false,
                        stagedBatch = combined,
                        statusMessage = summary,
                        isError = rejectedMessages.isNotEmpty() && newlyStaged.isEmpty()
                    )
                )
            }
        }
    }

    /**
     * Menghapus satu file draft dari daftar Composer dan membersihkan berkas staging lokalnya.
     */
    fun removeStagedItem(taskId: String) {
        var removedPath: String? = null
        var removedThumb: String? = null
        _uiState.update { state ->
            val target = state.stagedBatch.firstOrNull { it.taskId == taskId }
            removedPath = target?.stagingPath
            removedThumb = target?.thumbnailPath
            state.withPreviewRecomputed(
                state.copy(
                    stagedBatch = state.stagedBatch.filterNot { it.taskId == taskId },
                    pendingRiskyConfirmation = state.pendingRiskyConfirmation.filterNot { it.taskId == taskId }
                )
            )
        }
        removedPath?.let(localFileStager::deleteStagingFile)
        removedThumb?.let(imagePreprocessor::deleteThumbnail)
    }

    /**
     * Mengosongkan seluruh draft di Composer dan membersihkan file staging lokal yang belum diantrekan.
     */
    fun clearStagedBatch() {
        stagingJob?.cancel()
        val oldPaths = _uiState.value.stagedBatch.map { it.stagingPath }
        val oldThumbs = _uiState.value.stagedBatch.mapNotNull { it.thumbnailPath }
        _uiState.update { state ->
            state.withPreviewRecomputed(
                state.copy(
                    isStaging = false,
                    stagedBatch = emptyList(),
                    pendingRiskyConfirmation = emptyList(),
                    hasCustomMediaOverrides = false,
                    resizeImagesOverride = state.preferencesState.resizeImages1568,
                    stripExifOverride = state.preferencesState.stripExifAndGps,
                    statusMessage = null,
                    isError = false
                )
            )
        }
        for (path in oldPaths) {
            localFileStager.deleteStagingFile(path)
        }
        for (thumb in oldThumbs) {
            imagePreprocessor.deleteThumbnail(thumb)
        }
    }

    /**
     * Memasukkan seluruh berkas terpilih ke antrean persisten `UploadQueueDataStore` & menjadwalkan `UploadWorker`.
     * Apabila batch memuat berkas berisiko tinggi (`.apk`, `.sh`, `.exe`, dll.), meminta konfirmasi eksplisit terlebih dahulu.
     */
    fun enqueueUploadBatch() {
        enqueueUploadBatchInternal(confirmedRisky = false)
    }

    /**
     * Melanjutkan pengantrean batch setelah pengguna menyetujui dialog konfirmasi berkas berisiko.
     */
    fun confirmRiskyAndEnqueue() {
        _uiState.update { it.copy(pendingRiskyConfirmation = emptyList()) }
        enqueueUploadBatchInternal(confirmedRisky = true)
    }

    /**
     * Menutup dialog konfirmasi berkas berisiko tanpa mengantrekan batch.
     */
    fun dismissRiskyConfirmation() {
        _uiState.update { it.copy(pendingRiskyConfirmation = emptyList()) }
    }

    private fun enqueueUploadBatchInternal(confirmedRisky: Boolean) {
        val current = _uiState.value
        if (current.isStaging || current.isEnqueuing) return

        val items = current.stagedBatch
        val batchCheck = UploadQuotaPolicy.validateBatchCount(items.size)
        if (batchCheck is UploadQuotaValidation.Rejected) {
            _uiState.update {
                it.copy(statusMessage = batchCheck.message, isError = true)
            }
            return
        }

        val riskyItems = items.filter { it.category == UploadFileCategory.RISKY }
        if (!confirmedRisky && riskyItems.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    pendingRiskyConfirmation = riskyItems,
                    statusMessage = null,
                    isError = false
                )
            }
            return
        }

        val validAgent = try {
            ShellQuoteEscaper.validateSafeInboxAgentName(current.selectedTargetAgent.trim())
        } catch (e: IllegalArgumentException) {
            _uiState.update {
                it.copy(
                    statusMessage = e.message ?: "Pilih agen tujuan yang valid terlebih dahulu.",
                    isError = true
                )
            }
            return
        }

        val cleanCaption = ShellQuoteEscaper.sanitizeCaptionText(current.caption)
        val effectiveConfig = current.activeAgentConfig.copy(sessionName = validAgent)
        val applyStripExif = current.stripExifOverride
        val applyResize1568 = current.resizeImagesOverride
        val hasImages = items.any { it.category == UploadFileCategory.IMAGE }

        _uiState.update {
            it.copy(
                isEnqueuing = true,
                statusMessage = if (hasImages && (applyStripExif || applyResize1568)) {
                    "Membersihkan EXIF/rotasi foto & memasukkan ${items.size} berkas ke antrean..."
                } else {
                    "Memasukkan ${items.size} berkas ke antrean latar belakang..."
                },
                isError = false
            )
        }

        viewModelScope.launch(dispatchers.io) {
            saveTemplateDebounceJob?.cancel()
            uploadPreferencesDataStore.updateAgentConfig(effectiveConfig)

            try {
                val preparedItems = items.map { item ->
                    if (item.category != UploadFileCategory.IMAGE) {
                        item
                    } else {
                        val processed = imagePreprocessor.preprocessImageForUpload(
                            stagingFile = File(item.stagingPath),
                            currentSafeName = item.safeName,
                            currentMimeType = item.mimeType,
                            stripExifAndGps = applyStripExif,
                            resize1568 = applyResize1568
                        )
                        item.copy(
                            stagingPath = processed.updatedStagingFile.absolutePath,
                            safeName = processed.updatedSafeName,
                            mimeType = processed.updatedMimeType,
                            sizeBytes = processed.updatedSizeBytes,
                            sha256 = processed.updatedSha256,
                            exifStripped = processed.exifStripped,
                            resizedMaxPx = processed.resizedMaxPx
                        )
                    }
                }
                val enqueued = uploadManager.enqueueBatch(
                    items = preparedItems,
                    targetAgent = validAgent,
                    caption = cleanCaption,
                    autoEnterOverride = effectiveConfig.autoEnter,
                    wrapUntrustedNoticeOverride = effectiveConfig.wrapUntrustedNotice
                )
                val waitingWifi = enqueued.count { task ->
                    UploadQuotaPolicy.requiresUnmeteredWifi(
                        policy = _uiState.value.preferencesState.networkPolicy,
                        totalBytes = task.totalBytes,
                        forceBypassWifiOnly = false
                    )
                }
                val note = when {
                    waitingWifi == enqueued.size ->
                        "${enqueued.size} berkas diantrekan; menunggu koneksi Wi-Fi sesuai kebijakan."
                    waitingWifi > 0 ->
                        "${enqueued.size} berkas diantrekan ($waitingWifi menunggu Wi-Fi)."
                    !_uiState.value.isSshConnected ->
                        "${enqueued.size} berkas diantrekan; Worker akan menyambung SSH & mengunggah otomatis."
                    else ->
                        "${enqueued.size} berkas mulai diunggah ke $validAgent di latar belakang."
                }
                _uiState.update { state ->
                    state.withPreviewRecomputed(
                        state.copy(
                            isEnqueuing = false,
                            activeTab = UploadSheetTab.QUEUE,
                            stagedBatch = emptyList(),
                            pendingRiskyConfirmation = emptyList(),
                            hasCustomMediaOverrides = false,
                            resizeImagesOverride = state.preferencesState.resizeImages1568,
                            stripExifOverride = state.preferencesState.stripExifAndGps,
                            statusMessage = note,
                            isError = false
                        )
                    )
                }
                _events.trySend(UploadUiEvent.QueueStatusToast(note))
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isEnqueuing = false,
                        statusMessage = e.message ?: "Gagal menambahkan berkas ke antrean.",
                        isError = true
                    )
                }
            }
        }
    }

    /**
     * Membatalkan satu tugas di antrean atau yang sedang berlangsung.
     */
    fun cancelTask(taskId: String) {
        viewModelScope.launch(dispatchers.io) {
            uploadManager.cancelTask(taskId)
        }
    }

    /**
     * Mengulang tugas gagal/dibatalkan atau memaksa tugas menunggu Wi-Fi berjalan via data seluler.
     */
    fun retryTask(taskId: String, forceBypassWifi: Boolean = false) {
        viewModelScope.launch(dispatchers.io) {
            uploadManager.retryTask(taskId, forceBypassWifiOnly = forceBypassWifi)
        }
    }

    /**
     * Menghapus satu entri tugas dari tampilan antrean.
     */
    fun removeTask(taskId: String) {
        viewModelScope.launch(dispatchers.io) {
            uploadManager.removeTask(taskId)
        }
    }

    /**
     * Membersihkan seluruh item yang sudah selesai atau dibatalkan dari tab Antrean.
     */
    fun clearFinishedTasks() {
        viewModelScope.launch(dispatchers.io) {
            uploadManager.clearFinishedTasks()
            downloadManager?.clearFinishedQueueTasks()
        }
    }

    fun cancelDownloadTask(taskId: String) {
        viewModelScope.launch(dispatchers.io) {
            downloadManager?.cancelTask(taskId)
        }
    }

    fun retryDownloadTask(taskId: String, forceBypassWifi: Boolean = false) {
        viewModelScope.launch(dispatchers.io) {
            downloadManager?.retryTask(taskId, forceBypassWifiOnly = forceBypassWifi)
        }
    }

    fun removeDownloadTask(taskId: String) {
        viewModelScope.launch(dispatchers.io) {
            downloadManager?.removeTask(taskId)
        }
    }

    fun clearSavedDownloadHistory() {
        viewModelScope.launch(dispatchers.io) {
            downloadManager?.clearSavedHistory()
        }
    }

    /**
     * Memeriksa keberadaan berkas `MediaStore.Downloads` untuk seluruh riwayat unduhan tersimpan
     * agar berkas yang sudah dihapus/dipindah pengguna di luar aplikasi tertandai dengan jelas.
     */
    fun syncSavedDownloadsAvailability() {
        val saver = fileSaver ?: return
        val savedItems = _uiState.value.savedDownloadHistory
        if (savedItems.isEmpty()) {
            _uiState.update { it.copy(missingSavedDownloadIds = emptySet()) }
            return
        }
        viewModelScope.launch(dispatchers.io) {
            val missingIds = HashSet<String>()
            for (item in savedItems) {
                val uri = item.savedMediaUri
                if (uri.isNullOrBlank() || !saver.isSavedFileAccessible(uri)) {
                    missingIds.add(item.taskId)
                }
            }
            _uiState.update { it.copy(missingSavedDownloadIds = missingIds) }
        }
    }

    /**
     * Menghapus seluruh catatan riwayat unduhan yang berkas fisiknya sudah tidak ada di perangkat.
     */
    fun clearMissingSavedDownloadRecords() {
        val missingIds = _uiState.value.missingSavedDownloadIds.toList()
        if (missingIds.isEmpty()) return
        viewModelScope.launch(dispatchers.io) {
            for (id in missingIds) {
                downloadManager?.removeTask(id)
            }
            _uiState.update {
                it.copy(
                    missingSavedDownloadIds = emptySet(),
                    statusMessage = "${missingIds.size} catatan unduhan yang berkasnya telah dihapus dibersihkan.",
                    isError = false
                )
            }
        }
    }

    fun reportDownloadShareFeedback(message: String, isError: Boolean) {
        _uiState.update { it.copy(statusMessage = message, isError = isError) }
    }

    /**
     * Mengirim ulang referensi path ke prompt `tmux` tanpa mengunggah ulang berkas di server.
     */
    fun retrySendToChat(taskId: String) {
        viewModelScope.launch(dispatchers.io) {
            val delivery = uploadManager.retrySendToChat(taskId)
            val ok = delivery.status != ChatDeliveryStatus.FAILED
            _uiState.update {
                it.copy(
                    statusMessage = if (ok) {
                        "Path berhasil dikirim ke prompt sesi target."
                    } else {
                        delivery.errorMessage ?: "Gagal mengirim ke prompt tmux."
                    },
                    isError = !ok
                )
            }
        }
    }

    /**
     * Mengirim tombol `Enter` saja ke sesi target apabila status pengiriman sebelumnya belum menekan Enter.
     */
    fun sendEnterToSession(sessionName: String, taskId: String?) {
        viewModelScope.launch(dispatchers.io) {
            when (val res = uploadManager.sendEnterToSession(sessionName, taskId)) {
                is SshResult.Success -> {
                    _uiState.update {
                        it.copy(statusMessage = "Enter dikirim ke sesi $sessionName.", isError = false)
                    }
                }
                is SshResult.Failure -> {
                    val desc = UploadErrorCatalog.fromSshFailure(res)
                    _uiState.update {
                        it.copy(statusMessage = "${desc.title}: ${desc.userMessage}", isError = true)
                    }
                }
            }
        }
    }

    /**
     * Menyegarkan isi tab Riwayat langsung dari folder `~/roxterm-inbox/` di server.
     */
    fun syncServerInbox() {
        syncServerInboxInternal(force = true)
    }

    private fun syncServerInboxInternal(force: Boolean) {
        val current = _uiState.value.inboxSyncState
        if (!force && (current.hasSyncedAtLeastOnce || syncInboxJob?.isActive == true)) return
        if (syncInboxJob?.isActive == true) return
        syncInboxJob = viewModelScope.launch(dispatchers.io) {
            inboxRepository.syncServerInbox()
        }
    }

    /**
     * Mengirim ulang referensi berkas dari Riwayat Server ke prompt sesi `tmux` agen terkait.
     */
    fun resendHistoryEntryToChat(entry: ServerInboxEntry) {
        viewModelScope.launch(dispatchers.io) {
            val targetSession = _uiState.value.selectedTargetAgent.takeIf { it.isNotBlank() }
                ?: entry.targetAgent
            val delivery = inboxRepository.resendEntryToChat(
                entry = entry,
                targetSessionOverride = targetSession
            )
            val ok = delivery.status != ChatDeliveryStatus.FAILED
            _uiState.update {
                it.copy(
                    statusMessage = if (ok) {
                        "Referensi '${entry.originalName}' dikirim ke prompt sesi $targetSession."
                    } else {
                        val desc = UploadErrorCatalog.fromMessage(delivery.errorMessage)
                        "${desc.title}: ${desc.recoveryHint}"
                    },
                    isError = !ok
                )
            }
        }
    }

    /**
     * Membuka dialog konfirmasi sebelum menghapus permanen berkas + metadata + frame di server.
     */
    fun requestDeleteServerEntry(entry: ServerInboxEntry) {
        _uiState.update { it.copy(pendingDeleteServerEntry = entry) }
    }

    /**
     * Menutup dialog konfirmasi penghapusan berkas server tanpa menghapus apa pun.
     */
    fun dismissDeleteServerEntry() {
        _uiState.update { it.copy(pendingDeleteServerEntry = null) }
    }

    /**
     * Menjalankan penghapusan berkas di server setelah dikonfirmasi oleh pengguna.
     */
    fun confirmDeleteServerEntry() {
        val target = _uiState.value.pendingDeleteServerEntry ?: return
        _uiState.update { it.copy(pendingDeleteServerEntry = null) }
        viewModelScope.launch(dispatchers.io) {
            when (val res = inboxRepository.deleteServerEntry(target)) {
                is SshResult.Success -> {
                    _uiState.update {
                        it.copy(
                            statusMessage = "Berkas '${target.originalName}' & metadata dihapus dari server.",
                            isError = false
                        )
                    }
                }
                is SshResult.Failure -> {
                    val desc = UploadErrorCatalog.fromSshFailure(res)
                    _uiState.update {
                        it.copy(
                            statusMessage = "${desc.title}: ${desc.recoveryHint}",
                            isError = true
                        )
                    }
                }
            }
        }
    }

    /**
     * Menghapus satu entri riwayat lokal yang berkas servernya sudah terhapus oleh retensi/cleanup.
     */
    fun dismissExpiredHistoryItem(taskId: String) {
        viewModelScope.launch(dispatchers.io) {
            inboxRepository.dismissExpiredLocalItem(taskId)
        }
    }

    private fun updateActiveConfigAndPersist(
        debounce: Boolean,
        transform: (AgentUploadConfig) -> AgentUploadConfig
    ) {
        var nextConfig: AgentUploadConfig? = null
        _uiState.update { state ->
            val session = state.selectedTargetAgent.trim()
            val updated = transform(state.activeAgentConfig.copy(sessionName = session))
            nextConfig = updated
            state.withPreviewRecomputed(state.copy(activeAgentConfig = updated))
        }
        val toPersist = nextConfig ?: return
        if (toPersist.sessionName.isBlank()) return

        saveTemplateDebounceJob?.cancel()
        saveTemplateDebounceJob = viewModelScope.launch(dispatchers.io) {
            if (debounce) {
                delay(TEMPLATE_DEBOUNCE_MS)
            }
            uploadPreferencesDataStore.updateAgentConfig(toPersist)
        }
    }

    private fun recomputeAvailableAgents() {
        _uiState.update { state -> state.withMergedAgents(state) }
    }

    private fun buildHistoryAgents(state: SingleUploadUiState): List<String> {
        val result = ArrayList<String>()
        for (task in state.queueTasks) {
            result.add(task.targetAgent)
        }
        result.addAll(state.preferencesState.perAgentConfigs.keys)
        for (entry in state.inboxSyncState.entries) {
            result.add(entry.targetAgent)
        }
        return result
    }

    private fun SingleUploadUiState.withMergedAgents(
        updated: SingleUploadUiState,
        preferredAgent: String? = null,
        autoSelectIfEmpty: Boolean = true
    ): SingleUploadUiState {
        val mergedAgents = UploadAgentListMerger.mergeAgents(
            liveAgents = latestLiveAgents,
            worldAgents = latestWorldAgents,
            rosterAgents = latestRosterAgents,
            historyAgents = buildHistoryAgents(updated)
        )
        val mergedStatuses = latestWorldStatuses + latestLiveStatuses
        val currentClean = updated.selectedTargetAgent.trim()
        val preferredClean = preferredAgent?.trim().orEmpty()
        val resolvedTarget = when {
            preferredClean.isNotEmpty() -> preferredClean
            currentClean.isNotEmpty() -> currentClean
            autoSelectIfEmpty && mergedAgents.isNotEmpty() -> mergedAgents.first()
            else -> currentClean
        }
        val resolvedConfig = if (resolvedTarget != currentClean || updated.activeAgentConfig.sessionName != resolvedTarget) {
            updated.preferencesState.resolveForAgent(resolvedTarget)
        } else {
            updated.activeAgentConfig
        }
        return withPreviewRecomputed(
            updated.copy(
                availableAgents = mergedAgents,
                selectedTargetAgent = resolvedTarget,
                agentStatuses = mergedStatuses,
                selectedAgentStatus = mergedStatuses[resolvedTarget],
                liveSessionNames = latestLiveAgents.toSet(),
                activeAgentConfig = resolvedConfig
            )
        )
    }

    private fun SingleUploadUiState.withPreviewRecomputed(updated: SingleUploadUiState): SingleUploadUiState {
        val previewAgent = updated.selectedTargetAgent.trim().ifEmpty { "agent" }
        val safeAgent = runCatching { ShellQuoteEscaper.validateSafeInboxAgentName(previewAgent) }
            .getOrDefault("agent")
        val first = updated.stagedBatch.firstOrNull()
        val samplePaths = if (updated.stagedBatch.isNotEmpty()) {
            updated.stagedBatch.map { item ->
                "/home/ubuntu/roxterm-inbox/$safeAgent/${item.dateFolder}/${item.safeName}"
            }
        } else {
            listOf("/home/ubuntu/roxterm-inbox/$safeAgent/2026-11-16/20261116-120000_a9f3.png")
        }
        val origName = first?.originalName ?: "screenshot.png"
        val preview = runCatching {
            tmuxSender.formatChatPayload(
                remotePaths = samplePaths,
                originalName = origName,
                caption = updated.caption,
                config = updated.activeAgentConfig
            )
        }.getOrDefault(samplePaths.joinToString(" "))

        return updated.copy(promptPreviewText = preview)
    }

    override fun onCleared() {
        saveTemplateDebounceJob?.cancel()
        stagingJob?.cancel()
        syncInboxJob?.cancel()
        refreshAgentsJob?.cancel()
        for (draft in _uiState.value.stagedBatch) {
            localFileStager.deleteStagingFile(draft.stagingPath)
            imagePreprocessor.deleteThumbnail(draft.thumbnailPath)
        }
        super.onCleared()
    }

    companion object {
        private const val MAX_CAPTION_INPUT_LENGTH = 1_000
        private const val MAX_TEMPLATE_INPUT_LENGTH = 512
        private const val TEMPLATE_DEBOUNCE_MS = 250L

        /**
         * Membangun [ViewModelProvider.Factory] untuk [SingleUploadViewModel].
         */
        fun provideFactory(
            localFileStager: LocalFileStager,
            imagePreprocessor: ImagePreprocessor,
            uploadManager: UploadManager,
            inboxRepository: InboxRepository,
            tmuxSender: TmuxSender,
            uploadPreferencesDataStore: UploadPreferencesDataStore,
            sshRepository: SshRepository,
            dispatchers: AppDispatchers = DefaultAppDispatchers,
            downloadManager: DownloadManager? = null,
            exportPreferencesDataStore: ExportPreferencesDataStore? = null,
            fileSaver: FileSaver? = null,
            tmuxRepository: TmuxRepository? = null,
            rosterDataStore: RosterDataStore? = null
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SingleUploadViewModel::class.java)) {
                        "Kelas ViewModel tidak didukung: ${modelClass.name}"
                    }
                    return SingleUploadViewModel(
                        localFileStager = localFileStager,
                        imagePreprocessor = imagePreprocessor,
                        uploadManager = uploadManager,
                        inboxRepository = inboxRepository,
                        tmuxSender = tmuxSender,
                        uploadPreferencesDataStore = uploadPreferencesDataStore,
                        sshRepository = sshRepository,
                        dispatchers = dispatchers,
                        downloadManager = downloadManager,
                        exportPreferencesDataStore = exportPreferencesDataStore,
                        fileSaver = fileSaver,
                        tmuxRepository = tmuxRepository,
                        rosterDataStore = rosterDataStore
                    ) as T
                }
            }
        }
    }
}
