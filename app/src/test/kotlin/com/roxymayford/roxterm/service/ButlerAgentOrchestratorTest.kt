package com.roxymayford.roxterm.service

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.local.RoomButlerRepository
import com.roxymayford.roxterm.data.local.room.ButlerProfileDao
import com.roxymayford.roxterm.data.local.room.ButlerProfileEntity
import com.roxymayford.roxterm.data.local.room.ButlerTodoDao
import com.roxymayford.roxterm.data.local.room.ButlerTodoEntity
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.data.ssh.ConnectionTransport
import com.roxymayford.roxterm.domain.model.AgentSession
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ButlerTaskStatus
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.domain.model.ProjectDirectory
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.TmuxRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ButlerAgentOrchestratorTest {

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `dispatches idle agent task, tracks WORKING to IDLE transition, and notifies once`() = runTest {
        val repo = createRepo()
        val tmux = FakeOrchestratorTmuxRepository()
        val stateMachine = createConnectedStateMachine(backgroundScope)
        val statusesFlow = MutableStateFlow(mapOf("sloth" to AgentStatus.IDLE))
        val finishedNotifs = mutableListOf<String>()
        val approvalNotifs = mutableListOf<String>()
        var nowMs = 10_000L

        val orchestrator = ButlerAgentOrchestrator(
            repository = repo,
            tmuxRepository = tmux,
            connectionStateMachine = stateMachine,
            agentStatusesFlow = statusesFlow,
            onNotifyAgentFinished = { finishedNotifs.add(it.id) },
            onNotifyAgentWaitingApproval = { approvalNotifs.add(it.id) },
            clockMs = { nowMs }
        )

        val item = ButlerTodoItem(id = "task-1", title = "Run unit tests", linkedAgent = "sloth")
        repo.upsertTodo(item)

        val result = orchestrator.dispatchOrQueueTask(item)
        assertTrue(result is ButlerDispatchResult.Dispatched)
        assertEquals(1, tmux.sentKeys.size)
        assertEquals(ButlerTaskStatus.IN_PROGRESS, repo.getTodosSnapshot().single().taskStatus)

        // Tetap IDLE sesaat setelah dikirim tidak boleh langsung dianggap selesai.
        nowMs += 1_000L
        orchestrator.onAgentStatusesChanged(mapOf("sloth" to AgentStatus.IDLE))
        assertEquals(ButlerTaskStatus.IN_PROGRESS, repo.getTodosSnapshot().single().taskStatus)
        assertTrue(finishedNotifs.isEmpty())

        // Agen mulai WORKING lalu butuh izin WAITING_APPROVAL.
        nowMs += 2_000L
        orchestrator.onAgentStatusesChanged(mapOf("sloth" to AgentStatus.WORKING))
        assertTrue(repo.getTodosSnapshot().single().agentObservedWorking)

        nowMs += 2_000L
        orchestrator.onAgentStatusesChanged(mapOf("sloth" to AgentStatus.WAITING_APPROVAL))
        assertEquals(ButlerTaskStatus.WAITING_APPROVAL, repo.getTodosSnapshot().single().taskStatus)
        assertEquals(listOf("task-1"), approvalNotifs)

        // Agen kembali IDLE -> menjadi AWAITING_CONFIRM dan notifikasi selesai hanya 1x.
        nowMs += 3_000L
        orchestrator.onAgentStatusesChanged(mapOf("sloth" to AgentStatus.IDLE))
        assertEquals(ButlerTaskStatus.AWAITING_CONFIRM, repo.getTodosSnapshot().single().taskStatus)
        assertEquals(listOf("task-1"), finishedNotifs)

        nowMs += 3_000L
        orchestrator.onAgentStatusesChanged(mapOf("sloth" to AgentStatus.IDLE))
        assertEquals(listOf("task-1"), finishedNotifs)
    }

    @Test
    fun `queues tasks when agent is busy and auto-dispatches in FIFO order on IDLE`() = runTest {
        val repo = createRepo()
        val tmux = FakeOrchestratorTmuxRepository()
        val stateMachine = createConnectedStateMachine(backgroundScope)
        val statusesFlow = MutableStateFlow(mapOf("claude" to AgentStatus.WORKING))
        var nowMs = 50_000L

        val orchestrator = ButlerAgentOrchestrator(
            repository = repo,
            tmuxRepository = tmux,
            connectionStateMachine = stateMachine,
            agentStatusesFlow = statusesFlow,
            clockMs = { nowMs }
        )

        val t1 = ButlerTodoItem(id = "t1", title = "Pertama", linkedAgent = "claude", createdAtEpochMs = 1L)
        val t2 = ButlerTodoItem(id = "t2", title = "Kedua", linkedAgent = "claude", createdAtEpochMs = 2L)
        repo.upsertTodo(t1)
        repo.upsertTodo(t2)

        val r1 = orchestrator.dispatchOrQueueTask(t1)
        val r2 = orchestrator.dispatchOrQueueTask(t2)
        assertEquals(ButlerDispatchResult.Queued("claude", 1), r1)
        assertEquals(ButlerDispatchResult.Queued("claude", 2), r2)
        assertTrue(tmux.sentKeys.isEmpty())

        // Agen selesai dan kembali IDLE -> kirim t1 lebih dulu.
        nowMs += 5_000L
        orchestrator.onAgentStatusesChanged(mapOf("claude" to AgentStatus.IDLE))
        assertEquals(listOf("Pertama"), tmux.sentKeys.map { it.second })

        val afterFirstDispatch = repo.getTodosSnapshot().associateBy { it.id }
        assertEquals(ButlerTaskStatus.IN_PROGRESS, afterFirstDispatch.getValue("t1").taskStatus)
        assertEquals(ButlerTaskStatus.QUEUED, afterFirstDispatch.getValue("t2").taskStatus)

        // Tidak boleh mengirim t2 sementara t1 masih berjalan, bahkan saat poll latar belakang.
        tmux.sessions = listOf(
            AgentSession(
                sessionName = "claude",
                windowCount = 1,
                attachedClients = 0,
                lastActivityEpochSeconds = 100L,
                currentCommand = "claude",
                status = AgentStatus.WORKING,
                lastLineSnippet = "Thinking..."
            )
        )
        nowMs += 5_000L
        orchestrator.pollTrackedAgentsIfNeeded()
        assertEquals(1, tmux.sentKeys.size)

        // Selesaikan t1 -> saat agen kembali IDLE setelah cooldown, t2 terkirim otomatis!
        repo.setCompletedWithReward("t1", completed = true, nowEpochMs = nowMs)
        nowMs += ButlerAgentOrchestrator.AUTO_DISPATCH_COOLDOWN_MS + 1_000L
        orchestrator.onAgentStatusesChanged(mapOf("claude" to AgentStatus.IDLE))
        assertEquals(listOf("Pertama", "Kedua"), tmux.sentKeys.map { it.second })
        assertEquals(
            ButlerTaskStatus.IN_PROGRESS,
            repo.getTodosSnapshot().first { it.id == "t2" }.taskStatus
        )
    }

    private suspend fun createConnectedStateMachine(scope: kotlinx.coroutines.CoroutineScope): ConnectionStateMachine {
        val sm = ConnectionStateMachine(
            transport = object : ConnectionTransport {
                override suspend fun connect(profile: SshProfile) = SshResult.Success(Unit)
                override suspend fun disconnect() = Unit
            },
            scope = scope,
            dispatchers = testDispatchers
        )
        sm.adoptConnectedSession(SshProfile(host = "127.0.0.1", port = 22, username = "roxy"))
        return sm
    }

    private fun createRepo(): RoomButlerRepository {
        val todoFlow = MutableStateFlow<List<ButlerTodoEntity>>(emptyList())
        val profileFlow = MutableStateFlow<ButlerProfileEntity?>(ButlerProfileEntity(legacyMigrationDone = true))
        val todoDao = object : ButlerTodoDao {
            override fun observeAll(): Flow<List<ButlerTodoEntity>> = todoFlow
            override suspend fun getAllSnapshot(): List<ButlerTodoEntity> = todoFlow.value
            override suspend fun getById(id: String) = todoFlow.value.firstOrNull { it.id == id }
            override suspend fun upsert(entity: ButlerTodoEntity) {
                val m = todoFlow.value.toMutableList()
                val idx = m.indexOfFirst { it.id == entity.id }
                if (idx >= 0) m[idx] = entity else m.add(entity)
                todoFlow.value = m
            }
            override suspend fun upsertAll(entities: List<ButlerTodoEntity>) {
                entities.forEach { upsert(it) }
            }
            override suspend fun deleteById(id: String) {
                todoFlow.value = todoFlow.value.filterNot { it.id == id }
            }
            override suspend fun deleteCompleted(): Int {
                val kept = todoFlow.value.filterNot { it.completed }
                val diff = todoFlow.value.size - kept.size
                todoFlow.value = kept
                return diff
            }
            override suspend fun deleteAll() {
                todoFlow.value = emptyList()
            }
            override suspend fun maxQueuePositionForAgent(agent: String): Int? =
                todoFlow.value
                    .filter { it.linkedAgent == agent && it.taskStatus == "QUEUED" && !it.completed }
                    .mapNotNull { it.queuePosition }
                    .maxOrNull()
        }
        val profileDao = object : ButlerProfileDao {
            override fun observeProfile(): Flow<ButlerProfileEntity?> = profileFlow
            override suspend fun getProfile(): ButlerProfileEntity? = profileFlow.value
            override suspend fun upsert(profile: ButlerProfileEntity) {
                profileFlow.value = profile
            }
        }
        return RoomButlerRepository(todoDao = todoDao, profileDao = profileDao, dispatchers = testDispatchers)
    }

    private class FakeOrchestratorTmuxRepository : TmuxRepository {
        val sentKeys = mutableListOf<Triple<String, String, Boolean>>()
        var sessions: List<AgentSession> = emptyList()

        override suspend fun listAgentSessions(): SshResult<List<AgentSession>> = SshResult.Success(sessions)
        override suspend fun discoverProjectDirectories(): SshResult<List<ProjectDirectory>> =
            SshResult.Success(emptyList())
        override suspend fun createAgentSession(sessionName: String, workdir: String): SshResult<Unit> =
            SshResult.Success(Unit)
        override suspend fun sendKeys(sessionName: String, text: String, pressEnter: Boolean): SshResult<Unit> {
            sentKeys.add(Triple(sessionName, text, pressEnter))
            return SshResult.Success(Unit)
        }
        override suspend fun capturePane(sessionName: String, lines: Int): SshResult<String> = SshResult.Success("")
        override suspend fun killSession(sessionName: String): SshResult<Unit> = SshResult.Success(Unit)
    }
}
