package com.roxymayford.roxterm.service

import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ButlerTaskStatus
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.domain.model.ButlerTodoLogic
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.repository.ButlerRepository
import com.roxymayford.roxterm.domain.repository.TmuxRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Hasil pengiriman atau pengantrean tugas To-Do Butler ke sesi agen `tmux`.
 */
sealed interface ButlerDispatchResult {
    data class Dispatched(val agent: String) : ButlerDispatchResult
    data class Queued(val agent: String, val queuePosition: Int) : ButlerDispatchResult
    data class Failed(val message: String) : ButlerDispatchResult
}

/**
 * Kejadian orkestrasi satu-kali yang dipancarkan oleh [ButlerAgentOrchestrator] untuk UI dan efek suara.
 */
sealed interface ButlerOrchestratorEvent {
    data class AgentTaskFinished(val item: ButlerTodoItem) : ButlerOrchestratorEvent
    data class AgentWaitingApproval(val item: ButlerTodoItem) : ButlerOrchestratorEvent
    data class QueuedTaskDispatched(val item: ButlerTodoItem) : ButlerOrchestratorEvent
}

/**
 * Pengatur otomatis tingkat proses aplikasi yang memantau status agen `tmux` setelah tugas dikirim
 * (`WORKING -> IDLE` memicu konfirmasi selesai, `WAITING_APPROVAL` memicu peringatan) sekaligus
 * mengantrekan dan mengirim otomatis tugas berikutnya saat agen kembali `IDLE`.
 */
class ButlerAgentOrchestrator(
    private val repository: ButlerRepository,
    private val tmuxRepository: TmuxRepository,
    private val connectionStateMachine: ConnectionStateMachine,
    private val agentStatusesFlow: StateFlow<Map<String, AgentStatus>>,
    private val onNotifyAgentFinished: (ButlerTodoItem) -> Unit = {},
    private val onNotifyAgentWaitingApproval: (ButlerTodoItem) -> Unit = {},
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {

    private val orchestratorMutex = Mutex()
    private val _events = MutableSharedFlow<ButlerOrchestratorEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<ButlerOrchestratorEvent> = _events.asSharedFlow()

    private val lastObservedStatuses = ConcurrentHashMap<String, AgentStatus>()
    private val lastDispatchAtByAgent = ConcurrentHashMap<String, Long>()
    private val lastFailedDispatchAtByAgent = ConcurrentHashMap<String, Long>()
    private val notifiedFinishedKeys = HashSet<Pair<String, Long>>()
    private val notifiedApprovalKeys = HashSet<Pair<String, Long>>()

    @Volatile
    private var latestStatuses: Map<String, AgentStatus> = emptyMap()
    private var observerJobsStarted = false
    private var statusObserverJob: Job? = null
    private var connectionObserverJob: Job? = null

    /**
     * Memulai pengamatan reaktif terhadap perubahan status agen dan pemulihan koneksi SSH.
     */
    fun observeIn(scope: CoroutineScope) {
        if (observerJobsStarted) return
        observerJobsStarted = true
        statusObserverJob = scope.launch {
            agentStatusesFlow.collect { statuses ->
                try {
                    onAgentStatusesChanged(statuses)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    SafeLogger.w(TAG, "Failed handling agent status update in Butler orchestrator", e)
                }
            }
        }
        connectionObserverJob = scope.launch {
            var wasConnected = false
            connectionStateMachine.state.collect { state ->
                val isConnected = state is ConnectionState.Connected
                if (isConnected && !wasConnected && latestStatuses.isNotEmpty()) {
                    try {
                        onAgentStatusesChanged(latestStatuses)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        SafeLogger.w(TAG, "Failed reconciling Butler agent queue on reconnect", e)
                    }
                }
                wasConnected = isConnected
            }
        }
    }

    /**
     * Mengirim tugas ke agen tertaut sekarang bila agen siap/idle, atau memasukkannya ke antrean
     * otomatis per-agent jika agen tersebut sedang sibuk atau menjalankan tugas lain.
     */
    suspend fun dispatchOrQueueTask(item: ButlerTodoItem): ButlerDispatchResult {
        val rawAgent = item.linkedAgent
            ?: return ButlerDispatchResult.Failed("Tugas belum ditautkan ke agen mana pun.")
        if (connectionStateMachine.state.value !is ConnectionState.Connected) {
            return ButlerDispatchResult.Failed("Hubungkan SSH terlebih dahulu untuk mengirim ke agen.")
        }

        val validSession = try {
            ShellQuoteEscaper.validateSessionName(rawAgent)
        } catch (e: IllegalArgumentException) {
            return ButlerDispatchResult.Failed(e.message ?: "Nama sesi agen tidak valid.")
        }

        val safePayload = try {
            ShellQuoteEscaper.sanitizeTmuxLiteralPayload(ButlerTodoLogic.resolveAgentPrompt(item))
        } catch (e: IllegalArgumentException) {
            return ButlerDispatchResult.Failed(e.message ?: "Teks tugas gagal sanitasi keamanan.")
        }
        if (safePayload.isEmpty()) {
            return ButlerDispatchResult.Failed("Isi instruksi tugas kosong.")
        }

        return orchestratorMutex.withLock {
            val allTodos = repository.getTodosSnapshot()
            val currentStatus = latestStatuses[validSession] ?: agentStatusesFlow.value[validSession]
            val hasOtherActiveTask = allTodos.any { other ->
                other.id != item.id &&
                    !other.completed &&
                    other.linkedAgent == validSession &&
                    (
                        other.taskStatus == ButlerTaskStatus.IN_PROGRESS ||
                            other.taskStatus == ButlerTaskStatus.WAITING_APPROVAL
                        )
            }
            val agentBusy = currentStatus == AgentStatus.WORKING ||
                currentStatus == AgentStatus.WAITING_APPROVAL ||
                hasOtherActiveTask

            val now = clockMs()
            if (agentBusy) {
                val queued = repository.enqueueForAgent(item.id, validSession, now)
                return@withLock ButlerDispatchResult.Queued(
                    agent = validSession,
                    queuePosition = queued?.queuePosition ?: 1
                )
            }

            when (val res = tmuxRepository.sendKeys(validSession, safePayload, pressEnter = true)) {
                is SshResult.Success -> {
                    repository.updateTaskExecutionState(
                        id = item.id,
                        taskStatus = ButlerTaskStatus.IN_PROGRESS,
                        dispatchedAtEpochMs = now,
                        queuePosition = null,
                        agentObservedWorking = false,
                        updatedAtEpochMs = now
                    )
                    lastDispatchAtByAgent[validSession] = now
                    lastFailedDispatchAtByAgent.remove(validSession)
                    ButlerDispatchResult.Dispatched(validSession)
                }
                is SshResult.Failure -> {
                    ButlerDispatchResult.Failed(res.message.ifBlank { "Gagal mengirim ke @$validSession" })
                }
            }
        }
    }

    /**
     * Memasukkan tugas secara eksplisit ke bagian akhir antrean milik agen tertaut.
     */
    suspend fun enqueueTaskExplicitly(item: ButlerTodoItem): ButlerDispatchResult {
        val rawAgent = item.linkedAgent
            ?: return ButlerDispatchResult.Failed("Tugas belum ditautkan ke agen mana pun.")
        val validSession = try {
            ShellQuoteEscaper.validateSessionName(rawAgent)
        } catch (e: IllegalArgumentException) {
            return ButlerDispatchResult.Failed(e.message ?: "Nama sesi agen tidak valid.")
        }
        val safePayload = try {
            ShellQuoteEscaper.sanitizeTmuxLiteralPayload(ButlerTodoLogic.resolveAgentPrompt(item))
        } catch (e: IllegalArgumentException) {
            return ButlerDispatchResult.Failed(e.message ?: "Teks tugas gagal sanitasi keamanan.")
        }
        if (safePayload.isEmpty()) {
            return ButlerDispatchResult.Failed("Isi instruksi tugas kosong.")
        }

        return orchestratorMutex.withLock {
            val queued = repository.enqueueForAgent(item.id, validSession, clockMs())
            ButlerDispatchResult.Queued(
                agent = validSession,
                queuePosition = queued?.queuePosition ?: 1
            )
        }
    }

    /**
     * Mengevaluasi perubahan status seluruh sesi agen untuk mendeteksi tugas selesai / butuh izin,
     * serta mengirim tugas antrean berikutnya secara otomatis bila agen sudah `IDLE`.
     */
    suspend fun onAgentStatusesChanged(statuses: Map<String, AgentStatus>) {
        latestStatuses = statuses
        orchestratorMutex.withLock {
            val now = clockMs()
            val allTodos = repository.getTodosSnapshot()

            // Fase 1: Pantau tugas yang sedang aktif dijalankan agen.
            for (item in allTodos) {
                if (item.completed) continue
                val agent = item.linkedAgent ?: continue
                if (item.taskStatus != ButlerTaskStatus.IN_PROGRESS &&
                    item.taskStatus != ButlerTaskStatus.WAITING_APPROVAL
                ) {
                    continue
                }

                val currentStatus = statuses[agent] ?: continue
                val prevStatus = lastObservedStatuses[agent]
                val dispatchStamp = item.dispatchedAtEpochMs ?: item.updatedAtEpochMs

                when (currentStatus) {
                    AgentStatus.WORKING -> {
                        if (!item.agentObservedWorking || item.taskStatus != ButlerTaskStatus.IN_PROGRESS) {
                            repository.updateTaskExecutionState(
                                id = item.id,
                                taskStatus = ButlerTaskStatus.IN_PROGRESS,
                                queuePosition = null,
                                agentObservedWorking = true,
                                updatedAtEpochMs = now
                            )
                        }
                    }
                    AgentStatus.WAITING_APPROVAL -> {
                        if (item.taskStatus != ButlerTaskStatus.WAITING_APPROVAL || !item.agentObservedWorking) {
                            val updated = repository.updateTaskExecutionState(
                                id = item.id,
                                taskStatus = ButlerTaskStatus.WAITING_APPROVAL,
                                queuePosition = null,
                                agentObservedWorking = true,
                                updatedAtEpochMs = now
                            ) ?: item.copy(
                                taskStatus = ButlerTaskStatus.WAITING_APPROVAL,
                                agentObservedWorking = true
                            )
                            val dedupKey = item.id to dispatchStamp
                            if (notifiedApprovalKeys.add(dedupKey)) {
                                onNotifyAgentWaitingApproval(updated)
                                _events.tryEmit(ButlerOrchestratorEvent.AgentWaitingApproval(updated))
                            }
                        }
                    }
                    AgentStatus.IDLE -> {
                        val wasWorking = item.agentObservedWorking ||
                            prevStatus == AgentStatus.WORKING ||
                            prevStatus == AgentStatus.WAITING_APPROVAL
                        if (wasWorking) {
                            val updated = repository.updateTaskExecutionState(
                                id = item.id,
                                taskStatus = ButlerTaskStatus.AWAITING_CONFIRM,
                                queuePosition = null,
                                agentObservedWorking = false,
                                updatedAtEpochMs = now
                            ) ?: item.copy(
                                taskStatus = ButlerTaskStatus.AWAITING_CONFIRM,
                                agentObservedWorking = false
                            )
                            val dedupKey = item.id to dispatchStamp
                            if (notifiedFinishedKeys.add(dedupKey)) {
                                onNotifyAgentFinished(updated)
                                _events.tryEmit(ButlerOrchestratorEvent.AgentTaskFinished(updated))
                            }
                        }
                    }
                    AgentStatus.ERROR,
                    AgentStatus.OFFLINE -> Unit
                }
            }

            // Fase 2: Kirim otomatis item paling depan di antrean bila agen IDLE dan bebas tugas aktif.
            if (connectionStateMachine.state.value is ConnectionState.Connected) {
                val freshTodos = repository.getTodosSnapshot()
                val queuedByAgent = freshTodos
                    .filter { !it.completed && it.taskStatus == ButlerTaskStatus.QUEUED && !it.linkedAgent.isNullOrBlank() }
                    .groupBy { it.linkedAgent.orEmpty() }

                for ((agent, queuedItems) in queuedByAgent) {
                    if (agent.isEmpty() || queuedItems.isEmpty()) continue
                    if (statuses[agent] != AgentStatus.IDLE) continue

                    val hasRunning = freshTodos.any { other ->
                        !other.completed &&
                            other.linkedAgent == agent &&
                            (
                                other.taskStatus == ButlerTaskStatus.IN_PROGRESS ||
                                    other.taskStatus == ButlerTaskStatus.WAITING_APPROVAL
                                )
                    }
                    if (hasRunning) continue

                    val lastDispatch = lastDispatchAtByAgent[agent] ?: 0L
                    if ((now - lastDispatch) < AUTO_DISPATCH_COOLDOWN_MS) continue

                    val lastFailure = lastFailedDispatchAtByAgent[agent] ?: 0L
                    if ((now - lastFailure) < FAILURE_BACKOFF_MS) continue

                    val headItem = queuedItems.sortedWith(
                        compareBy<ButlerTodoItem>(
                            { it.queuePosition ?: Int.MAX_VALUE },
                            { it.createdAtEpochMs }
                        )
                    ).firstOrNull() ?: continue

                    val validSession = runCatching { ShellQuoteEscaper.validateSessionName(agent) }.getOrNull()
                        ?: continue
                    val safePayload = runCatching {
                        ShellQuoteEscaper.sanitizeTmuxLiteralPayload(ButlerTodoLogic.resolveAgentPrompt(headItem))
                    }.getOrNull().orEmpty()
                    if (safePayload.isEmpty()) continue

                    when (val sendRes = tmuxRepository.sendKeys(validSession, safePayload, pressEnter = true)) {
                        is SshResult.Success -> {
                            val dispatched = repository.updateTaskExecutionState(
                                id = headItem.id,
                                taskStatus = ButlerTaskStatus.IN_PROGRESS,
                                dispatchedAtEpochMs = now,
                                queuePosition = null,
                                agentObservedWorking = false,
                                updatedAtEpochMs = now
                            ) ?: headItem.copy(
                                taskStatus = ButlerTaskStatus.IN_PROGRESS,
                                dispatchedAtEpochMs = now,
                                queuePosition = null
                            )
                            lastDispatchAtByAgent[agent] = now
                            lastFailedDispatchAtByAgent.remove(agent)
                            _events.tryEmit(ButlerOrchestratorEvent.QueuedTaskDispatched(dispatched))
                        }
                        is SshResult.Failure -> {
                            lastFailedDispatchAtByAgent[agent] = now
                            SafeLogger.w(
                                TAG,
                                "Auto-dispatch queued Butler task failed for @$agent: ${sendRes.message}"
                            )
                        }
                    }
                }
            }

            lastObservedStatuses.clear()
            lastObservedStatuses.putAll(statuses)
        }
    }

    /**
     * Pemeriksaan latar belakang ringan dari [RoxTermConnectionService]: hanya memanggil `tmux list-sessions`
     * apabila ada tugas aktif/antrean yang ditautkan ke agen.
     */
    suspend fun pollTrackedAgentsIfNeeded() {
        if (connectionStateMachine.state.value !is ConnectionState.Connected) return
        val hasTrackedTasks = repository.getTodosSnapshot().any { item ->
            !item.completed &&
                !item.linkedAgent.isNullOrBlank() &&
                (
                    item.taskStatus == ButlerTaskStatus.IN_PROGRESS ||
                        item.taskStatus == ButlerTaskStatus.WAITING_APPROVAL ||
                        item.taskStatus == ButlerTaskStatus.QUEUED
                    )
        }
        if (!hasTrackedTasks) return

        when (val res = tmuxRepository.listAgentSessions()) {
            is SshResult.Success -> {
                val statusMap = res.data.associate { it.sessionName to it.status }
                onAgentStatusesChanged(statusMap)
            }
            is SshResult.Failure -> {
                SafeLogger.d(TAG, "Skipped Butler background agent poll: ${res.message}")
            }
        }
    }

    companion object {
        private const val TAG = "ButlerAgentOrchestrator"
        const val AUTO_DISPATCH_COOLDOWN_MS = 2_000L
        const val FAILURE_BACKOFF_MS = 15_000L
    }
}
