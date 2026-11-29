package com.roxymayford.roxterm.domain.model

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.local.RosterDataStore
import com.roxymayford.roxterm.domain.repository.TmuxRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AgentReconcilerTest {

    private class FakeTmuxRepository(
        private val createHandler: suspend (String, String) -> SshResult<Unit> = { _, _ -> SshResult.Success(Unit) },
        private val killHandler: suspend (String) -> SshResult<Unit> = { _ -> SshResult.Success(Unit) },
        private val discoverHandler: suspend () -> SshResult<List<ProjectDirectory>> = { SshResult.Success(emptyList()) }
    ) : TmuxRepository {
        val createdSessions = mutableListOf<Pair<String, String>>()
        val killedSessions = mutableListOf<String>()

        override suspend fun listAgentSessions(): SshResult<List<AgentSession>> = SshResult.Success(emptyList())

        override suspend fun discoverProjectDirectories(): SshResult<List<ProjectDirectory>> = discoverHandler()

        override suspend fun createAgentSession(sessionName: String, workdir: String): SshResult<Unit> {
            createdSessions.add(sessionName to workdir)
            return createHandler(sessionName, workdir)
        }

        override suspend fun sendKeys(
            sessionName: String,
            text: String,
            pressEnter: Boolean
        ): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun capturePane(sessionName: String, lines: Int): SshResult<String> = SshResult.Success("")

        override suspend fun killSession(sessionName: String): SshResult<Unit> {
            killedSessions.add(sessionName)
            return killHandler(sessionName)
        }
    }

    private fun TestScope.testDispatchers(): AppDispatchers {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return object : AppDispatchers {
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val main: CoroutineDispatcher = dispatcher
        }
    }

    private fun liveSession(
        name: String,
        status: AgentStatus = AgentStatus.IDLE,
        activityEpochSeconds: Long = 1_700_000_100L,
        skin: CharacterSkin = CharacterSkin.DEVIL
    ): AgentSession = AgentSession(
        sessionName = name,
        windowCount = 1,
        attachedClients = 0,
        lastActivityEpochSeconds = activityEpochSeconds,
        currentCommand = "agy",
        status = status,
        lastLineSnippet = "Ready.",
        assignedSkin = skin
    )

    @Test
    fun `discovers new tmux sessions with unique skins and palette variants`() {
        val live = listOf(
            liveSession("sloth", status = AgentStatus.WORKING, skin = CharacterSkin.DEVIL),
            liveSession("greed", status = AgentStatus.IDLE, skin = CharacterSkin.ENGINEER),
            liveSession("sys", status = AgentStatus.IDLE, skin = CharacterSkin.CYBORG),
            liveSession("extra", status = AgentStatus.WAITING_APPROVAL, skin = CharacterSkin.COMMANDER)
        )

        val result = AgentReconciler.reconcile(
            persistedRoster = emptyList(),
            liveSessions = live,
            nowEpochSeconds = 1_700_000_500L
        )

        assertEquals(listOf("sloth", "greed", "sys", "extra"), result.newlyDiscoveredSessionNames)
        assertTrue(result.missingSessions.isEmpty())
        assertTrue(result.revivedSessionNames.isEmpty())

        val roster = result.updatedRoster
        assertEquals(4, roster.size)
        assertEquals(CharacterSkin.ENGINEER, roster[0].assignedSkin)
        assertEquals(PaletteVariant.DEFAULT, roster[0].paletteVariant)
        assertEquals(CharacterSkin.CYBORG, roster[1].assignedSkin)
        assertEquals(PaletteVariant.DEFAULT, roster[1].paletteVariant)
        assertEquals(CharacterSkin.COMMANDER, roster[2].assignedSkin)
        assertEquals(PaletteVariant.CYBER_ENVY, roster[2].paletteVariant)
        assertEquals(PaletteVariant.CRIMSON_WRATH, roster[3].paletteVariant)
        assertTrue(roster.all { !it.isSessionMissing && it.isVisibleInRoom })
        assertEquals(1_700_000_500L, roster[0].lastSeenEpochSeconds)
    }

    @Test
    fun `preserves persisted skin paletteVariant and room visibility on live sessions`() {
        val persisted = listOf(
            AgentRosterEntry(
                sessionName = "sloth",
                assignedSkin = CharacterSkin.COMMANDER,
                paletteVariant = PaletteVariant.CRIMSON_WRATH,
                isVisibleInRoom = false,
                isSessionMissing = false,
                lastSeenEpochSeconds = 1_700_000_000L
            )
        )
        val live = listOf(
            liveSession(
                name = "sloth",
                status = AgentStatus.WORKING,
                activityEpochSeconds = 1_700_000_200L,
                skin = CharacterSkin.DEVIL
            )
        )

        val result = AgentReconciler.reconcile(
            persistedRoster = persisted,
            liveSessions = live,
            nowEpochSeconds = 1_700_000_300L
        )

        assertTrue(result.newlyDiscoveredSessionNames.isEmpty())
        assertEquals(1, result.updatedRoster.size)
        val entry = result.updatedRoster[0]
        assertEquals(CharacterSkin.COMMANDER, entry.assignedSkin)
        assertEquals(PaletteVariant.CRIMSON_WRATH, entry.paletteVariant)
        assertFalse(entry.isVisibleInRoom)
        assertFalse(entry.isSessionMissing)
        assertEquals(1_700_000_300L, entry.lastSeenEpochSeconds)

        assertEquals(1, result.reconciledSessions.size)
        assertEquals(CharacterSkin.COMMANDER, result.reconciledSessions[0].assignedSkin)
        assertTrue(result.visibleWorldSessions.isEmpty())
    }

    @Test
    fun `marks missing sessions as isSessionMissing and AgentStatus OFFLINE without deleting them`() {
        val persisted = listOf(
            AgentRosterEntry(
                sessionName = "sloth",
                assignedSkin = CharacterSkin.ENGINEER,
                paletteVariant = PaletteVariant.DEFAULT,
                isVisibleInRoom = true,
                isSessionMissing = false,
                lastSeenEpochSeconds = 1_700_000_100L
            ),
            AgentRosterEntry(
                sessionName = "greed",
                assignedSkin = CharacterSkin.CYBORG,
                paletteVariant = PaletteVariant.CRIMSON_WRATH,
                isVisibleInRoom = true,
                isSessionMissing = false,
                lastSeenEpochSeconds = 1_700_000_150L
            )
        )
        val live = listOf(liveSession("sloth", status = AgentStatus.WORKING))

        val result = AgentReconciler.reconcile(
            persistedRoster = persisted,
            liveSessions = live,
            nowEpochSeconds = 1_700_000_400L
        )

        assertEquals(2, result.updatedRoster.size)
        assertEquals(1, result.missingSessions.size)
        val missing = result.missingSessions[0]
        assertEquals("greed", missing.sessionName)
        assertTrue(missing.isSessionMissing)
        assertEquals(CharacterSkin.CYBORG, missing.assignedSkin)
        assertEquals(PaletteVariant.CRIMSON_WRATH, missing.paletteVariant)
        assertEquals(1_700_000_150L, missing.lastSeenEpochSeconds)

        val offlineSession = result.reconciledSessions.first { it.sessionName == "greed" }
        assertEquals(AgentStatus.OFFLINE, offlineSession.status)
        assertEquals(CharacterSkin.CYBORG, offlineSession.assignedSkin)
        assertEquals(AgentReconciler.MISSING_SESSION_SNIPPET, offlineSession.lastLineSnippet)
    }

    @Test
    fun `revives missing session automatically on reappear and via tmux revive helper`() = runTest {
        val persistedMissing = listOf(
            AgentRosterEntry(
                sessionName = "greed",
                assignedSkin = CharacterSkin.CYBORG,
                paletteVariant = PaletteVariant.DEFAULT,
                isVisibleInRoom = true,
                isSessionMissing = true,
                lastSeenEpochSeconds = 1_700_000_100L
            )
        )

        val autoReconciled = AgentReconciler.reconcile(
            persistedRoster = persistedMissing,
            liveSessions = listOf(liveSession("greed", status = AgentStatus.IDLE)),
            nowEpochSeconds = 1_700_000_800L
        )
        assertEquals(listOf("greed"), autoReconciled.revivedSessionNames)
        assertFalse(autoReconciled.updatedRoster[0].isSessionMissing)
        assertTrue(autoReconciled.missingSessions.isEmpty())

        val fakeTmux = FakeTmuxRepository()
        val reviveResult = AgentReconciler.reviveMissingSession(
            sessionName = "greed",
            persistedRoster = persistedMissing,
            tmuxRepository = fakeTmux,
            workdir = "~/workspace",
            nowEpochSeconds = 1_700_000_900L
        )
        assertTrue(reviveResult is SshResult.Success)
        val revivedRoster = (reviveResult as SshResult.Success).data
        assertFalse(revivedRoster[0].isSessionMissing)
        assertEquals(1_700_000_900L, revivedRoster[0].lastSeenEpochSeconds)
        assertEquals(listOf("greed" to "~/workspace"), fakeTmux.createdSessions)

        val rejected = AgentReconciler.reviveMissingSession(
            sessionName = "greed;rm -rf /",
            persistedRoster = persistedMissing,
            tmuxRepository = fakeTmux
        )
        assertTrue(rejected is SshResult.Failure.CommandRejected)

        val afterExplicitRemove = AgentReconciler.removeSession(persistedMissing, "greed")
        assertTrue(afterExplicitRemove.isEmpty())
    }

    @Test
    fun `serializes AgentRosterEntry cleanly and tolerates legacy skin aliases`() {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }
        val entry = AgentRosterEntry(
            sessionName = "sloth",
            assignedSkin = CharacterSkin.ENGINEER,
            paletteVariant = PaletteVariant.CYBER_ENVY,
            isVisibleInRoom = false,
            isSessionMissing = true,
            lastSeenEpochSeconds = 1_700_000_777L
        )

        val encoded = json.encodeToString(AgentRosterEntry.serializer(), entry)
        val decoded = json.decodeFromString(AgentRosterEntry.serializer(), encoded)
        assertEquals(entry, decoded)

        val legacyPayload = """
            {
              "sessionName": "greed",
              "assignedSkin": "GREED_BOT",
              "paletteVariant": "UNKNOWN_FUTURE_VARIANT",
              "isVisibleInRoom": true,
              "isSessionMissing": false,
              "lastSeenEpochSeconds": 12345
            }
        """.trimIndent()
        val legacyDecoded = json.decodeFromString(AgentRosterEntry.serializer(), legacyPayload)
        assertEquals("greed", legacyDecoded.sessionName)
        assertEquals(CharacterSkin.CYBORG, legacyDecoded.assignedSkin)
        assertEquals(PaletteVariant.DEFAULT, legacyDecoded.paletteVariant)
    }

    @Test
    fun `RosterDataStore persists reconciled roster across restarts and recovers from corruption`(@TempDir tempDir: File) = runTest {
        val storeFile = File(tempDir, "roster_test.preferences_pb")
        val dispatchers = testDispatchers()

        val firstJob = SupervisorJob()
        val firstScope = CoroutineScope(firstJob + dispatchers.io)
        val firstStore = RosterDataStore.create(
            produceFile = { storeFile },
            dispatchers = dispatchers,
            scope = firstScope
        )
        val initialResult = firstStore.reconcileAndSave(
            liveSessions = listOf(liveSession("sloth"), liveSession("greed")),
            nowEpochSeconds = 1_700_001_000L
        )
        assertEquals(2, initialResult.updatedRoster.size)

        firstStore.updateEntryPreferences(
            sessionName = "greed",
            assignedSkin = CharacterSkin.COMMANDER,
            paletteVariant = PaletteVariant.CRIMSON_WRATH,
            isVisibleInRoom = false
        )

        val missingResult = firstStore.reconcileAndSave(
            liveSessions = listOf(liveSession("sloth")),
            nowEpochSeconds = 1_700_001_200L
        )
        assertEquals(1, missingResult.missingSessions.size)
        assertEquals("greed", missingResult.missingSessions[0].sessionName)

        // Tutup instance pertama agar file lock DataStore dilepas, lalu buka ulang dari disk
        firstJob.cancel()
        firstJob.join()

        val reopenedStore = RosterDataStore.create(
            produceFile = { storeFile },
            dispatchers = dispatchers,
            scope = backgroundScope
        )
        val loaded = reopenedStore.loadRoster()
        assertEquals(2, loaded.size)
        val greedEntry = loaded.first { it.sessionName == "greed" }
        assertTrue(greedEntry.isSessionMissing)
        assertEquals(CharacterSkin.COMMANDER, greedEntry.assignedSkin)
        assertEquals(PaletteVariant.CRIMSON_WRATH, greedEntry.paletteVariant)
        assertFalse(greedEntry.isVisibleInRoom)

        reopenedStore.markSessionRevived("greed", nowEpochSeconds = 1_700_001_300L)
        val revivedLoaded = reopenedStore.loadRoster().first { it.sessionName == "greed" }
        assertFalse(revivedLoaded.isSessionMissing)
        assertEquals(1_700_001_300L, revivedLoaded.lastSeenEpochSeconds)

        reopenedStore.removeSession("greed")
        assertEquals(listOf("sloth"), reopenedStore.loadRoster().map { it.sessionName })

        // Uji ketahanan file DataStore rusak -> fallback aman ke daftar kosong tanpa crash
        val corruptFile = File(tempDir, "corrupt_roster.preferences_pb")
        corruptFile.writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x7F))
        val corruptStore = RosterDataStore.create(
            produceFile = { corruptFile },
            dispatchers = dispatchers,
            scope = backgroundScope
        )
        assertTrue(corruptStore.loadRoster().isEmpty())
    }

    @Test
    fun `deleteAgentSession kills active tmux session when connected and removes entry cleanly`() = runTest {
        val initial = listOf(
            AgentRosterEntry(
                sessionName = "sloth",
                assignedSkin = CharacterSkin.ENGINEER,
                paletteVariant = PaletteVariant.DEFAULT,
                isVisibleInRoom = true,
                isSessionMissing = false,
                lastSeenEpochSeconds = 1_700_000_000L
            ),
            AgentRosterEntry(
                sessionName = "greed",
                assignedSkin = CharacterSkin.CYBORG,
                paletteVariant = PaletteVariant.DEFAULT,
                isVisibleInRoom = true,
                isSessionMissing = true,
                lastSeenEpochSeconds = 1_700_000_000L
            )
        )

        val okTmux = FakeTmuxRepository()
        val afterKill = AgentReconciler.deleteAgentSession(
            sessionName = "sloth",
            persistedRoster = initial,
            tmuxRepository = okTmux,
            isConnected = true,
            isSessionMissing = false
        )
        assertTrue(afterKill is SshResult.Success)
        assertEquals(listOf("sloth"), okTmux.killedSessions)
        assertEquals(listOf("greed"), (afterKill as SshResult.Success).data.map { it.sessionName })

        // Jika sesi sudah tidak ditemukan di server, tetap hapus dari roster tanpa gagal.
        val missingOnServerTmux = FakeTmuxRepository(
            killHandler = { SshResult.Failure.CommandRejected("can't find session: sloth") }
        )
        val afterAbsentKill = AgentReconciler.deleteAgentSession(
            sessionName = "sloth",
            persistedRoster = initial,
            tmuxRepository = missingOnServerTmux,
            isConnected = true,
            isSessionMissing = false
        )
        assertTrue(afterAbsentKill is SshResult.Success)
        assertEquals(listOf("greed"), (afterAbsentKill as SshResult.Success).data.map { it.sessionName })

        // Jika jaringan gagal, pertahankan roster dan kembalikan Failure.
        val offlineErrorTmux = FakeTmuxRepository(
            killHandler = { SshResult.Failure.NetworkUnreachable("timeout") }
        )
        val failedKill = AgentReconciler.deleteAgentSession(
            sessionName = "sloth",
            persistedRoster = initial,
            tmuxRepository = offlineErrorTmux,
            isConnected = true,
            isSessionMissing = false
        )
        assertTrue(failedKill is SshResult.Failure.NetworkUnreachable)

        // Sesi yang sudah missing tidak perlu memanggil killSession di server.
        val skipKillTmux = FakeTmuxRepository()
        val afterMissingRemove = AgentReconciler.deleteAgentSession(
            sessionName = "greed",
            persistedRoster = initial,
            tmuxRepository = skipKillTmux,
            isConnected = true,
            isSessionMissing = true
        )
        assertTrue(afterMissingRemove is SshResult.Success)
        assertTrue(skipKillTmux.killedSessions.isEmpty())
        assertEquals(listOf("sloth"), (afterMissingRemove as SshResult.Success).data.map { it.sessionName })
    }

    @Test
    fun `upsertEntryPreferences creates missing roster entry with chosen skin palette and slot`() {
        val updated = AgentReconciler.upsertEntryPreferences(
            persistedRoster = emptyList(),
            sessionName = "forge-bot",
            assignedSkin = CharacterSkin.CYBORG,
            paletteVariant = PaletteVariant.CRIMSON_WRATH,
            isVisibleInRoom = true,
            preferredSlotIndex = 3,
            nowEpochSeconds = 1_700_002_000L
        )
        assertEquals(1, updated.size)
        assertEquals("forge-bot", updated[0].sessionName)
        assertEquals(CharacterSkin.CYBORG, updated[0].assignedSkin)
        assertEquals(PaletteVariant.CRIMSON_WRATH, updated[0].paletteVariant)
        assertEquals(3, updated[0].preferredSlotIndex)

        val reconciled = AgentReconciler.reconcile(
            persistedRoster = updated,
            liveSessions = listOf(liveSession("forge-bot", status = AgentStatus.WORKING)),
            nowEpochSeconds = 1_700_002_050L
        )
        assertEquals(CharacterSkin.CYBORG, reconciled.updatedRoster[0].assignedSkin)
        assertEquals(PaletteVariant.CRIMSON_WRATH, reconciled.updatedRoster[0].paletteVariant)
        assertEquals(3, reconciled.updatedRoster[0].preferredSlotIndex)
    }

    @Test
    fun `persists and preserves workdir across reconcile and missing-session revive`() = runTest {
        val liveWithPath = liveSession("anelinda-prod").copy(currentPath = "/opt/anelinda/deploy")
        val initial = AgentReconciler.reconcile(
            persistedRoster = emptyList(),
            liveSessions = listOf(liveWithPath),
            nowEpochSeconds = 1_700_003_000L
        )
        assertEquals("/opt/anelinda/deploy", initial.updatedRoster[0].workdir)

        // Saat sesi hilang, direktori kerja terakhir tetap tersimpan.
        val missing = AgentReconciler.reconcile(
            persistedRoster = initial.updatedRoster,
            liveSessions = emptyList(),
            nowEpochSeconds = 1_700_003_100L
        )
        assertTrue(missing.updatedRoster[0].isSessionMissing)
        assertEquals("/opt/anelinda/deploy", missing.updatedRoster[0].workdir)

        // Saat dihidupkan kembali ke direktori baru, workdir diperbarui.
        val fakeTmux = FakeTmuxRepository()
        val revived = AgentReconciler.reviveMissingSession(
            sessionName = "anelinda-prod",
            persistedRoster = missing.updatedRoster,
            tmuxRepository = fakeTmux,
            workdir = "/home/ubuntu/Anelinda",
            nowEpochSeconds = 1_700_003_200L
        )
        assertTrue(revived is SshResult.Success)
        assertEquals("/home/ubuntu/Anelinda", (revived as SshResult.Success).data[0].workdir)
    }
}
