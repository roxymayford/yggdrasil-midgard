package com.roxymayford.roxterm.domain.model

import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.upload.TmuxSender
import com.roxymayford.roxterm.domain.repository.TmuxRepository
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OutboxInstructionBuilderTest {

    @Test
    fun `renders {outbox_dir} and {agent} safely and strips newlines or control characters`() {
        val dir = OutboxInstructionBuilder.resolveOutboxDirForAgent("sloth")
        assertEquals("~/roxterm-outbox/sloth/", dir)

        val defaultPayload = OutboxInstructionBuilder.buildInstructionPayload("sloth")
        assertTrue(defaultPayload.contains("~/roxterm-outbox/sloth/"))
        assertTrue(defaultPayload.contains("sloth"))
        assertFalse(defaultPayload.contains('\n'))
        assertFalse(defaultPayload.contains('\r'))

        val dirtyTemplate = "Export ke {outbox_dir}\nrm -rf ~\r\u001B[31m untuk agen {agent}\u202E!"
        val cleanPayload = OutboxInstructionBuilder.buildInstructionPayload("claude", dirtyTemplate)
        assertTrue(cleanPayload.contains("~/roxterm-outbox/claude/"))
        assertTrue(cleanPayload.contains("claude"))
        assertFalse(cleanPayload.contains('\n'))
        assertFalse(cleanPayload.contains('\r'))
        assertFalse(cleanPayload.contains('\u001B'))
        assertFalse(cleanPayload.contains('\u202E'))

        assertThrows(IllegalArgumentException::class.java) {
            OutboxInstructionBuilder.buildInstructionPayload("../evil;rm -rf /")
        }
    }

    @Test
    fun `TmuxSender sendOutboxInstruction strictly inserts literal text without Enter`() = runTest {
        val fakeTmux = RecordingTmuxRepository()
        val sender = TmuxSender(fakeTmux)

        val idleRes = sender.sendOutboxInstruction(
            sessionName = "agy",
            agentStatus = AgentStatus.IDLE,
            customTemplate = "Simpan artefak di {outbox_dir} untuk {agent}"
        )
        assertEquals(ChatDeliveryStatus.INSERTED_WITHOUT_ENTER, idleRes.status)
        assertFalse(idleRes.pressedEnter)
        assertTrue(idleRes.renderedText.contains("~/roxterm-outbox/agy/"))
        assertEquals(1, fakeTmux.calls.size)
        assertFalse(fakeTmux.calls.single().second)

        val busyRes = sender.sendOutboxInstruction(
            sessionName = "agy",
            agentStatus = AgentStatus.WORKING
        )
        assertEquals(ChatDeliveryStatus.HELD_FOR_AGENT_BUSY, busyRes.status)
        assertFalse(busyRes.pressedEnter)
        assertEquals(AgentStatus.WORKING, busyRes.heldReasonStatus)
        assertEquals(2, fakeTmux.calls.size)
        assertFalse(fakeTmux.calls.last().second)

        val invalidRes = sender.sendOutboxInstruction(
            sessionName = "bad;session",
            agentStatus = AgentStatus.IDLE
        )
        assertEquals(ChatDeliveryStatus.FAILED, invalidRes.status)
        assertFalse(invalidRes.pressedEnter)
        assertEquals(2, fakeTmux.calls.size)
    }

    private class RecordingTmuxRepository : TmuxRepository {
        val calls = mutableListOf<Pair<String, Boolean>>()

        override suspend fun listAgentSessions(): SshResult<List<AgentSession>> = SshResult.Success(emptyList())

        override suspend fun discoverProjectDirectories(): SshResult<List<ProjectDirectory>> =
            SshResult.Success(emptyList())

        override suspend fun createAgentSession(sessionName: String, workdir: String): SshResult<Unit> =
            SshResult.Success(Unit)

        override suspend fun sendKeys(
            sessionName: String,
            text: String,
            pressEnter: Boolean
        ): SshResult<Unit> {
            calls.add(text to pressEnter)
            return SshResult.Success(Unit)
        }

        override suspend fun capturePane(sessionName: String, lines: Int): SshResult<String> =
            SshResult.Success("")

        override suspend fun killSession(sessionName: String): SshResult<Unit> = SshResult.Success(Unit)
    }
}
