package com.roxymayford.roxterm.ui.butler

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.local.ButlerServerSyncClient
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ButlerBackupBundle
import com.roxymayford.roxterm.domain.model.ButlerBackupCodec
import com.roxymayford.roxterm.domain.model.ButlerDailyBriefingSettings
import com.roxymayford.roxterm.domain.model.ButlerGamificationStats
import com.roxymayford.roxterm.domain.model.ButlerImportMode
import com.roxymayford.roxterm.domain.model.ButlerLevelProgress
import com.roxymayford.roxterm.domain.model.ButlerSummary
import com.roxymayford.roxterm.domain.model.ButlerTaskStatus
import com.roxymayford.roxterm.domain.model.ButlerTodoFilter
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.domain.model.ButlerTodoLogic
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.DailyBriefingPayload
import com.roxymayford.roxterm.domain.model.TodoPriority
import com.roxymayford.roxterm.domain.repository.ButlerRepository
import com.roxymayford.roxterm.service.ButlerAgentOrchestrator
import com.roxymayford.roxterm.service.ButlerDispatchResult
import com.roxymayford.roxterm.service.ButlerOrchestratorEvent
import com.roxymayford.roxterm.service.ButlerReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * State tampilan untuk modal asisten Royal Butler (daftar To-Do, antrean agent, gamifikasi,
 * ringkasan harian, alat backup/sync, & editor tugas).
 */
@Immutable
data class ButlerUiState(
    val isDialogOpen: Boolean = false,
    val isToolsOpen: Boolean = false,
    val selectedFilter: ButlerTodoFilter = ButlerTodoFilter.ALL,
    val allItems: List<ButlerTodoItem> = emptyList(),
    val visibleItems: List<ButlerTodoItem> = emptyList(),
    val summary: ButlerSummary = ButlerSummary(),
    val stats: ButlerGamificationStats = ButlerGamificationStats(),
    val levelProgress: ButlerLevelProgress = ButlerTodoLogic.computeLevelProgress(0),
    val briefingSettings: ButlerDailyBriefingSettings = ButlerDailyBriefingSettings(),
    val lastServerSyncEpochMs: Long? = null,
    val availableAgents: List<String> = emptyList(),
    val agentStatuses: Map<String, AgentStatus> = emptyMap(),
    val isSshConnected: Boolean = false,
    val nowEpochMs: Long = 0L,
    val isEditorOpen: Boolean = false,
    val editingId: String? = null,
    val draftTitle: String = "",
    val draftNotes: String = "",
    val draftPriority: TodoPriority = TodoPriority.NORMAL,
    val draftDueAtEpochMs: Long? = null,
    val draftLinkedAgent: String? = null,
    val isBusy: Boolean = false,
    val isSyncingServer: Boolean = false,
    val errorBanner: String? = null,
    val lastRewardBanner: String? = null
)

/**
 * Efek satu-kali yang dipancarkan oleh [ButlerViewModel] ke lapisan navigasi/UI.
 */
sealed interface ButlerUiEffect {
    data class ToastMessage(val message: String) : ButlerUiEffect
    data class PlaySfx(val sfxId: SfxId) : ButlerUiEffect
}

private data class ButlerRepoSnapshot(
    val items: List<ButlerTodoItem>,
    val stats: ButlerGamificationStats,
    val briefingSettings: ButlerDailyBriefingSettings
)

private data class ButlerRuntimeSnapshot(
    val lastSyncEpochMs: Long?,
    val isConnected: Boolean,
    val nowEpochMs: Long
)

/**
 * ViewModel pengelola papan To-Do, antrean agen otomatis, gamifikasi XP/Gems/Streak,
 * ringkasan harian, serta cadangan JSON & sinkronisasi SSH milik NPC Royal Butler.
 */
class ButlerViewModel(
    private val repository: ButlerRepository,
    private val reminderScheduler: ButlerReminderScheduler,
    private val agentOrchestrator: ButlerAgentOrchestrator,
    private val serverSyncClient: ButlerServerSyncClient,
    private val connectionStateMachine: ConnectionStateMachine,
    private val cancelReminderNotification: (String) -> Unit = {},
    private val onShowTestBriefing: (DailyBriefingPayload) -> Unit = {},
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val tickerFlow = MutableStateFlow(clockMs())

    private val _uiState = MutableStateFlow(
        ButlerUiState(nowEpochMs = tickerFlow.value)
    )
    val uiState: StateFlow<ButlerUiState> = _uiState.asStateFlow()

    private val _effects = Channel<ButlerUiEffect>(Channel.BUFFERED)
    val effects: Flow<ButlerUiEffect> = _effects.receiveAsFlow()

    init {
        observeTodosAndConnection()
        observeOrchestratorEvents()
        runDueClockTicker()
    }

    private fun observeTodosAndConnection() {
        viewModelScope.launch(dispatchers.main) {
            val repoFlow = combine(
                repository.todosFlow,
                repository.statsFlow,
                repository.briefingSettingsFlow
            ) { items, stats, briefing ->
                ButlerRepoSnapshot(items = items, stats = stats, briefingSettings = briefing)
            }
            val runtimeFlow = combine(
                repository.lastServerSyncEpochMsFlow,
                connectionStateMachine.state,
                tickerFlow
            ) { lastSync, connState, now ->
                ButlerRuntimeSnapshot(
                    lastSyncEpochMs = lastSync,
                    isConnected = connState is ConnectionState.Connected,
                    nowEpochMs = now
                )
            }
            combine(repoFlow, runtimeFlow) { repo, runtime ->
                repo to runtime
            }.collect { (repo, runtime) ->
                _uiState.update { state ->
                    val sorted = ButlerTodoLogic.sortTodos(repo.items, runtime.nowEpochMs)
                    val filtered = ButlerTodoLogic.filterTodos(sorted, state.selectedFilter)
                    val summary = ButlerTodoLogic.summarize(sorted, runtime.nowEpochMs, repo.stats)
                    val levelProgress = ButlerTodoLogic.computeLevelProgress(repo.stats.totalXp)
                    state.copy(
                        allItems = sorted,
                        visibleItems = filtered,
                        summary = summary,
                        stats = repo.stats,
                        levelProgress = levelProgress,
                        briefingSettings = repo.briefingSettings,
                        lastServerSyncEpochMs = runtime.lastSyncEpochMs,
                        isSshConnected = runtime.isConnected,
                        nowEpochMs = runtime.nowEpochMs
                    )
                }
            }
        }
    }

    private fun observeOrchestratorEvents() {
        viewModelScope.launch(dispatchers.main) {
            agentOrchestrator.events.collect { event ->
                tickerFlow.value = clockMs()
                when (event) {
                    is ButlerOrchestratorEvent.AgentTaskFinished -> {
                        val agent = event.item.linkedAgent ?: "agen"
                        _effects.trySend(ButlerUiEffect.PlaySfx(SfxId.AGENT_DONE))
                        _effects.trySend(
                            ButlerUiEffect.ToastMessage("@$agent selesai: \"${event.item.title}\"")
                        )
                    }
                    is ButlerOrchestratorEvent.AgentWaitingApproval -> {
                        val agent = event.item.linkedAgent ?: "agen"
                        _effects.trySend(ButlerUiEffect.PlaySfx(SfxId.ALERT_APPROVAL))
                        _effects.trySend(
                            ButlerUiEffect.ToastMessage("@$agent butuh izin untuk \"${event.item.title}\"")
                        )
                    }
                    is ButlerOrchestratorEvent.QueuedTaskDispatched -> {
                        val agent = event.item.linkedAgent ?: "agen"
                        _effects.trySend(ButlerUiEffect.PlaySfx(SfxId.SEND))
                        _effects.trySend(
                            ButlerUiEffect.ToastMessage("Antrean otomatis dikirim ke @$agent: ${event.item.title}")
                        )
                    }
                }
            }
        }
    }

    private fun runDueClockTicker() {
        viewModelScope.launch(dispatchers.default) {
            while (isActive) {
                delay(CLOCK_TICK_INTERVAL_MS)
                val state = _uiState.value
                val hasActiveReminders = state.allItems.any { !it.completed && it.dueAtEpochMs != null }
                val inCelebration = state.stats.lastCelebrationEpochMs > 0L &&
                    (clockMs() - state.stats.lastCelebrationEpochMs) <= ButlerTodoLogic.CELEBRATION_WINDOW_MS + CLOCK_TICK_INTERVAL_MS
                if (state.isDialogOpen || hasActiveReminders || inCelebration) {
                    tickerFlow.value = clockMs()
                }
            }
        }
    }

    /**
     * Memperbarui daftar agen dan status terkini dari layar Dunia agar opsi tautan agen tetap segar.
     */
    fun updateWorldSnapshot(agents: List<String>, statuses: Map<String, AgentStatus>) {
        _uiState.update { state ->
            state.copy(
                availableAgents = agents,
                agentStatuses = statuses
            )
        }
    }

    /**
     * Membuka dialog papan To-Do Butler serta menyegarkan penanda waktu pengingat.
     */
    fun openDialog(
        availableAgents: List<String> = _uiState.value.availableAgents,
        agentStatuses: Map<String, AgentStatus> = _uiState.value.agentStatuses
    ) {
        val now = clockMs()
        tickerFlow.value = now
        _uiState.update { state ->
            val sorted = ButlerTodoLogic.sortTodos(state.allItems, now)
            state.copy(
                isDialogOpen = true,
                isEditorOpen = false,
                isToolsOpen = false,
                errorBanner = null,
                lastRewardBanner = null,
                nowEpochMs = now,
                allItems = sorted,
                visibleItems = ButlerTodoLogic.filterTodos(sorted, state.selectedFilter),
                summary = ButlerTodoLogic.summarize(sorted, now, state.stats),
                availableAgents = availableAgents.ifEmpty { state.availableAgents },
                agentStatuses = agentStatuses.ifEmpty { state.agentStatuses }
            )
        }
    }

    /**
     * Menutup dialog Butler dan mereset editor/alat yang sedang terbuka.
     */
    fun closeDialog() {
        _uiState.update { state ->
            state.copy(
                isDialogOpen = false,
                isEditorOpen = false,
                isToolsOpen = false,
                errorBanner = null,
                lastRewardBanner = null
            )
        }
    }

    /**
     * Membuka atau menutup panel alat Butler (Daily Briefing, Sync SSH, Export/Import JSON).
     */
    fun toggleToolsPanel() {
        _uiState.update { state ->
            state.copy(
                isToolsOpen = !state.isToolsOpen,
                isEditorOpen = false,
                errorBanner = null
            )
        }
    }

    /**
     * Menutup panel alat dan kembali ke daftar tugas.
     */
    fun closeToolsPanel() {
        _uiState.update { state ->
            state.copy(isToolsOpen = false, errorBanner = null)
        }
    }

    /**
     * Mengubah tab filter daftar To-Do yang ditampilkan pada dialog.
     */
    fun selectFilter(filter: ButlerTodoFilter) {
        _uiState.update { state ->
            state.copy(
                selectedFilter = filter,
                visibleItems = ButlerTodoLogic.filterTodos(state.allItems, filter)
            )
        }
    }

    /**
     * Membuka formulir penambahan tugas To-Do / pengingat baru.
     */
    fun startNewDraft(defaultAgent: String? = null) {
        _uiState.update { state ->
            state.copy(
                isEditorOpen = true,
                isToolsOpen = false,
                editingId = null,
                draftTitle = "",
                draftNotes = "",
                draftPriority = TodoPriority.NORMAL,
                draftDueAtEpochMs = null,
                draftLinkedAgent = ButlerTodoLogic.sanitizeLinkedAgent(defaultAgent),
                errorBanner = null
            )
        }
    }

    /**
     * Membuka formulir sunting untuk item [item] yang sudah ada.
     */
    fun startEditDraft(item: ButlerTodoItem) {
        _uiState.update { state ->
            state.copy(
                isEditorOpen = true,
                isToolsOpen = false,
                editingId = item.id,
                draftTitle = item.title,
                draftNotes = item.notes,
                draftPriority = item.priority,
                draftDueAtEpochMs = item.dueAtEpochMs,
                draftLinkedAgent = item.linkedAgent,
                errorBanner = null
            )
        }
    }

    /**
     * Menutup formulir editor tanpa menyimpan perubahan draf.
     */
    fun closeEditor() {
        _uiState.update { state ->
            state.copy(
                isEditorOpen = false,
                errorBanner = null
            )
        }
    }

    fun updateDraftTitle(raw: String) {
        if (raw.length <= ButlerTodoLogic.MAX_TITLE_LENGTH + 20) {
            _uiState.update { it.copy(draftTitle = raw, errorBanner = null) }
        }
    }

    fun updateDraftNotes(raw: String) {
        if (raw.length <= ButlerTodoLogic.MAX_NOTES_LENGTH + 40) {
            _uiState.update { it.copy(draftNotes = raw) }
        }
    }

    fun updateDraftPriority(priority: TodoPriority) {
        _uiState.update { it.copy(draftPriority = priority) }
    }

    fun updateDraftDueAt(dueAtEpochMs: Long?) {
        _uiState.update { it.copy(draftDueAtEpochMs = dueAtEpochMs) }
    }

    fun applyQuickDueOffset(offsetMs: Long) {
        val now = clockMs()
        tickerFlow.value = now
        _uiState.update { it.copy(draftDueAtEpochMs = now + offsetMs) }
    }

    fun applyTomorrowMorningDue() {
        val now = clockMs()
        tickerFlow.value = now
        _uiState.update {
            it.copy(draftDueAtEpochMs = ButlerTodoLogic.computeTomorrowMorningEpochMs(now))
        }
    }

    fun updateDraftLinkedAgent(agent: String?) {
        _uiState.update { it.copy(draftLinkedAgent = ButlerTodoLogic.sanitizeLinkedAgent(agent)) }
    }

    /**
     * Memvalidasi lalu menyimpan agenda To-Do / pengingat ke Room dan menyinkronkan WorkManager.
     */
    fun saveDraft() {
        val snapshot = _uiState.value
        val cleanTitle = ButlerTodoLogic.sanitizeTitle(snapshot.draftTitle)
        if (cleanTitle.isEmpty()) {
            _uiState.update { it.copy(errorBanner = "Judul agenda tidak boleh kosong.") }
            return
        }

        val existing = snapshot.editingId?.let { id ->
            snapshot.allItems.firstOrNull { it.id == id }
        }
        val now = clockMs()
        val dueChanged = existing?.dueAtEpochMs != snapshot.draftDueAtEpochMs
        val cleanAgent = ButlerTodoLogic.sanitizeLinkedAgent(snapshot.draftLinkedAgent)
        val agentChanged = existing != null && existing.linkedAgent != cleanAgent
        val targetItem = ButlerTodoItem(
            id = existing?.id ?: UUID.randomUUID().toString(),
            title = cleanTitle,
            notes = ButlerTodoLogic.sanitizeNotes(snapshot.draftNotes),
            priority = snapshot.draftPriority,
            dueAtEpochMs = snapshot.draftDueAtEpochMs,
            completed = existing?.completed ?: false,
            completedAtEpochMs = existing?.completedAtEpochMs,
            createdAtEpochMs = existing?.createdAtEpochMs ?: now,
            linkedAgent = cleanAgent,
            lastNotifiedDueAtMs = if (dueChanged) null else existing?.lastNotifiedDueAtMs,
            taskStatus = if (agentChanged) ButlerTaskStatus.TODO else (existing?.taskStatus ?: ButlerTaskStatus.TODO),
            dispatchedAtEpochMs = if (agentChanged) null else existing?.dispatchedAtEpochMs,
            queuePosition = if (agentChanged) null else existing?.queuePosition,
            agentObservedWorking = if (agentChanged) false else (existing?.agentObservedWorking ?: false),
            rewardClaimed = existing?.rewardClaimed ?: false,
            updatedAtEpochMs = now
        )

        viewModelScope.launch(dispatchers.main) {
            _uiState.update { it.copy(isBusy = true, errorBanner = null) }
            try {
                repository.upsertTodo(targetItem)
                cancelReminderNotification(targetItem.id)
                reminderScheduler.syncScheduleAndDeliverDue()
                tickerFlow.value = clockMs()
                _uiState.update { it.copy(isBusy = false, isEditorOpen = false) }
                _effects.trySend(
                    ButlerUiEffect.ToastMessage(
                        if (existing == null) "Agenda baru dicatat Ratatoskr" else "Agenda diperbarui Ratatoskr"
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed saving Butler todo draft", e)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorBanner = e.message ?: "Gagal menyimpan agenda."
                    )
                }
            }
        }
    }

    /**
     * Mengubah status selesai/aktif suatu item tugas beserta pemberian hadiah XP/Gems/Streak
     * saat tugas diselesaikan untuk pertama kali.
     */
    fun toggleCompleted(item: ButlerTodoItem) {
        val now = clockMs()
        val nextCompleted = !item.completed
        viewModelScope.launch(dispatchers.main) {
            try {
                val outcome = repository.setCompletedWithReward(
                    id = item.id,
                    completed = nextCompleted,
                    nowEpochMs = now
                )
                if (nextCompleted) {
                    cancelReminderNotification(item.id)
                    _effects.trySend(ButlerUiEffect.PlaySfx(SfxId.AGENT_DONE))
                    val reward = outcome?.reward
                    if (reward != null && reward.xpGained > 0) {
                        val streakNote = if (reward.streakDays >= 2) " · Streak ${reward.streakDays}h" else ""
                        val levelNote = if (reward.leveledUp) {
                            " · LEVEL UP Lv.${reward.newLevel} (${reward.newRankTitle})!"
                        } else {
                            ""
                        }
                        val banner = "+${reward.xpGained} XP · +${reward.gemsGained} Gems$streakNote$levelNote"
                        _uiState.update { it.copy(lastRewardBanner = banner) }
                        _effects.trySend(ButlerUiEffect.ToastMessage(banner))
                    }
                }
                reminderScheduler.syncScheduleAndDeliverDue()
                tickerFlow.value = clockMs()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed toggling Butler todo id=${item.id}", e)
                _uiState.update { it.copy(errorBanner = "Gagal memperbarui status tugas.") }
            }
        }
    }

    /**
     * Mengonfirmasi bahwa tugas yang dipantau Butler dari agen benar-benar telah selesai.
     */
    fun confirmAgentTaskDone(item: ButlerTodoItem) {
        if (!item.completed) {
            toggleCompleted(item)
        }
    }

    /**
     * Menolak penanda selesai otomatis agen sehingga tugas kembali ke status siap aktif.
     */
    fun dismissAgentTaskDone(item: ButlerTodoItem) {
        val now = clockMs()
        viewModelScope.launch(dispatchers.main) {
            try {
                cancelReminderNotification(item.id)
                repository.updateTaskExecutionState(
                    id = item.id,
                    taskStatus = ButlerTaskStatus.TODO,
                    queuePosition = null,
                    agentObservedWorking = false,
                    updatedAtEpochMs = now
                )
                tickerFlow.value = clockMs()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed resetting Butler task status id=${item.id}", e)
                _uiState.update { it.copy(errorBanner = "Gagal mereset status pantauan agen.") }
            }
        }
    }

    /**
     * Menunda jadwal pengingat tugas selama 15 menit dari sekarang.
     */
    fun snooze15Minutes(item: ButlerTodoItem) {
        val now = clockMs()
        viewModelScope.launch(dispatchers.main) {
            try {
                repository.snoozeTodo(
                    id = item.id,
                    newDueAtEpochMs = now + ButlerTodoLogic.SNOOZE_15_MIN_MS,
                    nowEpochMs = now
                )
                cancelReminderNotification(item.id)
                reminderScheduler.syncScheduleAndDeliverDue()
                tickerFlow.value = clockMs()
                _effects.trySend(ButlerUiEffect.ToastMessage("Pengingat ditunda +15 menit"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed snoozing Butler todo id=${item.id}", e)
                _uiState.update { it.copy(errorBanner = "Gagal menunda pengingat.") }
            }
        }
    }

    /**
     * Menghapus satu tugas dari daftar Butler.
     */
    fun deleteTodo(item: ButlerTodoItem) {
        viewModelScope.launch(dispatchers.main) {
            try {
                repository.deleteTodo(item.id)
                cancelReminderNotification(item.id)
                reminderScheduler.syncScheduleAndDeliverDue()
                tickerFlow.value = clockMs()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed deleting Butler todo id=${item.id}", e)
                _uiState.update { it.copy(errorBanner = "Gagal menghapus tugas.") }
            }
        }
    }

    /**
     * Menghapus seluruh tugas yang sudah selesai.
     */
    fun clearCompleted() {
        viewModelScope.launch(dispatchers.main) {
            try {
                val cleared = repository.clearCompleted()
                reminderScheduler.syncScheduleAndDeliverDue()
                tickerFlow.value = clockMs()
                if (cleared > 0) {
                    _effects.trySend(ButlerUiEffect.ToastMessage("$cleared tugas selesai dibersihkan"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed clearing completed Butler todos", e)
                _uiState.update { it.copy(errorBanner = "Gagal membersihkan tugas selesai.") }
            }
        }
    }

    /**
     * Mengirim isi tugas ke sesi `tmux` agen jika sedang siap/IDLE, atau otomatis memasukkan ke antrean
     * agen bila agen sibuk.
     */
    fun sendOrQueueTaskToLinkedAgent(item: ButlerTodoItem) {
        viewModelScope.launch(dispatchers.main) {
            _uiState.update { it.copy(isBusy = true, errorBanner = null) }
            when (val result = agentOrchestrator.dispatchOrQueueTask(item)) {
                is ButlerDispatchResult.Dispatched -> {
                    _uiState.update { it.copy(isBusy = false) }
                    _effects.trySend(ButlerUiEffect.PlaySfx(SfxId.SEND))
                    _effects.trySend(
                        ButlerUiEffect.ToastMessage("Dikirim ke @${result.agent} (dipantau Ratatoskr)")
                    )
                }
                is ButlerDispatchResult.Queued -> {
                    _uiState.update { it.copy(isBusy = false) }
                    _effects.trySend(ButlerUiEffect.PlaySfx(SfxId.TOGGLE_ON))
                    _effects.trySend(
                        ButlerUiEffect.ToastMessage(
                            "@${result.agent} sibuk, masuk antrean #${result.queuePosition}"
                        )
                    )
                }
                is ButlerDispatchResult.Failed -> {
                    _uiState.update { it.copy(isBusy = false, errorBanner = result.message) }
                }
            }
        }
    }

    /**
     * Memasukkan tugas secara eksplisit ke antrean eksekusi otomatis per-agent.
     */
    fun enqueueTaskForAgent(item: ButlerTodoItem) {
        viewModelScope.launch(dispatchers.main) {
            _uiState.update { it.copy(isBusy = true, errorBanner = null) }
            when (val result = agentOrchestrator.enqueueTaskExplicitly(item)) {
                is ButlerDispatchResult.Queued -> {
                    _uiState.update { it.copy(isBusy = false) }
                    _effects.trySend(ButlerUiEffect.PlaySfx(SfxId.TOGGLE_ON))
                    _effects.trySend(
                        ButlerUiEffect.ToastMessage("Masuk antrean #${result.queuePosition} @${result.agent}")
                    )
                }
                is ButlerDispatchResult.Dispatched -> {
                    _uiState.update { it.copy(isBusy = false) }
                }
                is ButlerDispatchResult.Failed -> {
                    _uiState.update { it.copy(isBusy = false, errorBanner = result.message) }
                }
            }
        }
    }

    /**
     * Mengeluarkan tugas dari antrean agen tanpa menghapus tugas tersebut.
     */
    fun cancelTaskQueue(item: ButlerTodoItem) {
        val now = clockMs()
        viewModelScope.launch(dispatchers.main) {
            try {
                repository.cancelQueue(item.id, now)
                tickerFlow.value = clockMs()
                _effects.trySend(ButlerUiEffect.ToastMessage("Antrean untuk \"${item.title}\" dibatalkan"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed cancelling queue for id=${item.id}", e)
                _uiState.update { it.copy(errorBanner = "Gagal membatalkan antrean tugas.") }
            }
        }
    }

    /**
     * Mengaktifkan/menonaktifkan notifikasi ringkasan harian pagi oleh Butler.
     */
    fun setDailyBriefingEnabled(enabled: Boolean) {
        val current = _uiState.value.briefingSettings
        val updated = current.copy(enabled = enabled)
        viewModelScope.launch(dispatchers.main) {
            try {
                repository.updateBriefingSettings(updated)
                reminderScheduler.syncDailyBriefingSchedule(updated)
                _effects.trySend(
                    ButlerUiEffect.ToastMessage(
                        if (enabled) "Ringkasan harian diaktifkan" else "Ringkasan harian dimatikan"
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed updating daily briefing enabled flag", e)
                _uiState.update { it.copy(errorBanner = "Gagal memperbarui ringkasan harian.") }
            }
        }
    }

    /**
     * Mengubah jam jadwal ringkasan harian pagi (`HH:mm`).
     */
    fun setDailyBriefingTime(hour: Int, minute: Int) {
        val current = _uiState.value.briefingSettings
        val updated = current.copy(
            enabled = true,
            hour = hour.coerceIn(0, 23),
            minute = minute.coerceIn(0, 59)
        )
        viewModelScope.launch(dispatchers.main) {
            try {
                repository.updateBriefingSettings(updated)
                reminderScheduler.syncDailyBriefingSchedule(updated)
                val label = String.format(java.util.Locale.ROOT, "%02d:%02d", updated.hour, updated.minute)
                _effects.trySend(ButlerUiEffect.ToastMessage("Briefing harian dijadwalkan pukul $label"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed updating daily briefing time", e)
                _uiState.update { it.copy(errorBanner = "Gagal mengatur jam ringkasan harian.") }
            }
        }
    }

    /**
     * Menguji pengiriman notifikasi ringkasan harian saat ini juga.
     */
    fun triggerTestDailyBriefing() {
        val snapshot = _uiState.value
        val now = clockMs()
        val payload = ButlerTodoLogic.buildDailyBriefing(
            items = snapshot.allItems,
            stats = snapshot.stats,
            nowEpochMs = now
        )
        onShowTestBriefing(payload)
        _effects.trySend(ButlerUiEffect.ToastMessage("Notifikasi ringkasan harian dikirim"))
    }

    /**
     * Menyusun teks JSON cadangan v2 terbaru untuk disimpan ke penyimpanan lokal Android.
     */
    suspend fun buildExportJson(): String {
        val items = repository.getTodosSnapshot()
        val stats = repository.getStatsSnapshot()
        val briefing = repository.getBriefingSettingsSnapshot()
        return ButlerBackupCodec.encode(
            ButlerBackupBundle(
                schemaVersion = ButlerBackupCodec.CURRENT_SCHEMA_VERSION,
                exportedAtEpochMs = clockMs(),
                items = items,
                stats = stats,
                briefingSettings = briefing
            )
        )
    }

    /**
     * Mengimpor dan menggabungkan cadangan JSON (v1 atau v2) ke basis data Room Butler.
     */
    fun importFromJson(rawJson: String, mode: ButlerImportMode = ButlerImportMode.MERGE) {
        viewModelScope.launch(dispatchers.main) {
            _uiState.update { it.copy(isBusy = true, errorBanner = null) }
            try {
                val bundle = ButlerBackupCodec.decode(rawJson)
                val summary = repository.replaceOrMergeImport(
                    bundle = bundle,
                    mode = mode,
                    nowEpochMs = clockMs()
                )
                reminderScheduler.syncScheduleAndDeliverDue()
                reminderScheduler.syncDailyBriefingSchedule()
                tickerFlow.value = clockMs()
                _uiState.update { it.copy(isBusy = false) }
                _effects.trySend(
                    ButlerUiEffect.ToastMessage(
                        "Impor JSON OK: +${summary.addedCount} baru, ${summary.updatedCount} diperbarui"
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed importing Butler backup JSON", e)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorBanner = e.message ?: "Gagal mengimpor cadangan JSON Ratatoskr."
                    )
                }
            }
        }
    }

    /**
     * Menampilkan pesan umpan balik singkat melalui efek UI terpusat.
     */
    fun notifyUiMessage(message: String) {
        _effects.trySend(ButlerUiEffect.ToastMessage(message))
    }

    /**
     * Menjalankan sinkronisasi dua arah dengan server SSH (`~/roxterm-butler/todos.json` & `TODO.md`).
     */
    fun syncWithServer() {
        if (!_uiState.value.isSshConnected) {
            _uiState.update { it.copy(errorBanner = "Hubungkan SSH terlebih dahulu untuk sync dengan server.") }
            return
        }
        if (_uiState.value.isSyncingServer) return
        viewModelScope.launch(dispatchers.main) {
            _uiState.update { it.copy(isSyncingServer = true, errorBanner = null) }
            when (val res = serverSyncClient.syncTwoWay()) {
                is SshResult.Success -> {
                    reminderScheduler.syncScheduleAndDeliverDue()
                    reminderScheduler.syncDailyBriefingSchedule()
                    tickerFlow.value = clockMs()
                    val report = res.data
                    _uiState.update { it.copy(isSyncingServer = false) }
                    _effects.trySend(
                        ButlerUiEffect.ToastMessage(
                            "Sync server OK (${report.pushedTotalCount} tugas · ${report.mergedFromServerCount} baru/update)"
                        )
                    )
                }
                is SshResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isSyncingServer = false,
                            errorBanner = res.message.ifBlank { "Gagal sinkronisasi dengan server." }
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "ButlerViewModel"
        private const val CLOCK_TICK_INTERVAL_MS = 15_000L

        /**
         * Membuat factory [ViewModelProvider.Factory] untuk cakupan `RoxTermNavHost`.
         */
        fun provideFactory(
            repository: ButlerRepository,
            reminderScheduler: ButlerReminderScheduler,
            agentOrchestrator: ButlerAgentOrchestrator,
            serverSyncClient: ButlerServerSyncClient,
            connectionStateMachine: ConnectionStateMachine,
            cancelReminderNotification: (String) -> Unit,
            onShowTestBriefing: (DailyBriefingPayload) -> Unit = {},
            dispatchers: AppDispatchers = DefaultAppDispatchers
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ButlerViewModel(
                    repository = repository,
                    reminderScheduler = reminderScheduler,
                    agentOrchestrator = agentOrchestrator,
                    serverSyncClient = serverSyncClient,
                    connectionStateMachine = connectionStateMachine,
                    cancelReminderNotification = cancelReminderNotification,
                    onShowTestBriefing = onShowTestBriefing,
                    dispatchers = dispatchers
                ) as T
            }
        }
    }
}
