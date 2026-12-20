package com.roxymayford.roxterm.ui.navigation

import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.PaletteVariant
import com.roxymayford.roxterm.service.RoxTermConnectionService
import com.roxymayford.roxterm.ui.world.WorldFeedbackCue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit deterministik untuk validasi rute navigasi, pengamanan nama sesi,
 * pengendali haptik, matriks varian palet, dan konstanta Foreground Service RoxTerm.
 */
class RoxTermNavigationLogicTest {

    @Test
    fun `terminalRoute builds and round-trips safe session names`() {
        val route = RoxRoutes.terminalRoute("claude-agent_1.main")
        assertEquals("terminal/claude-agent_1.main", route)

        val arg = route.removePrefix("terminal/")
        assertEquals("claude-agent_1.main", RoxRoutes.parseTerminalSessionName(arg))
    }

    @Test
    fun `terminalRoute rejects shell metacharacters and path traversal`() {
        assertThrows(IllegalArgumentException::class.java) {
            RoxRoutes.terminalRoute("claude;rm -rf /")
        }
        assertThrows(IllegalArgumentException::class.java) {
            RoxRoutes.terminalRoute("../etc/passwd")
        }
        assertThrows(IllegalArgumentException::class.java) {
            RoxRoutes.terminalRoute("")
        }
        assertNull(RoxRoutes.parseTerminalSessionName("bad%3Bls"))
        assertNull(RoxRoutes.parseTerminalSessionName("   "))
        assertNull(RoxRoutes.parseTerminalSessionName(null))
    }

    @Test
    fun `resolveStartDestination always opens Bifrost Gate first`() {
        assertEquals(RoxRoutes.GATE, RoxRoutes.resolveStartDestination(hasConfiguredSshProfile = true))
        assertEquals(RoxRoutes.GATE, RoxRoutes.resolveStartDestination(hasConfiguredSshProfile = false))
        assertEquals("gate", RoxRoutes.GATE)
        assertEquals("settings_hub", RoxRoutes.SETTINGS_HUB)
        assertEquals("midgard_home", RoxRoutes.MIDGARD_HOME)
        assertEquals("midgard_notebook/nb_1", RoxRoutes.midgardNotebookRoute("nb_1"))
        assertEquals("nb_1", RoxRoutes.parseMidgardNotebookId("nb_1"))
        assertNull(RoxRoutes.parseMidgardNotebookId("../bad"))
        assertThrows(IllegalArgumentException::class.java) {
            RoxRoutes.midgardNotebookRoute("../evil")
        }
        assertTrue(RoxRoutes.TRANSITION_DURATION_MS < 250)
    }

    @Test
    fun `haptics controller persists toggle state and gates all haptic events when disabled`() {
        val storage = InMemoryUiPreferencesStorage()
        var clockMs = 1_000L
        val controller = RoxHapticsController(storage = storage, clockMs = { clockMs })

        assertTrue(controller.hapticsEnabled.value)
        assertTrue(controller.shouldPerformExtraKeyTick())
        assertTrue(controller.shouldPerformProximityBump("claude"))

        controller.setHapticsEnabled(false)
        assertFalse(controller.hapticsEnabled.value)
        assertFalse(storage.readBoolean(RoxHapticsController.KEY_HAPTICS_ENABLED, true))
        assertFalse(controller.shouldPerformExtraKeyTick())
        assertFalse(controller.shouldPerformProximityBump("codex"))
        assertFalse(controller.shouldPerformStatusAlert("claude", AgentStatus.ERROR))

        // Instans baru membaca nilai toggle persisten dari storage yang sama
        val reloaded = RoxHapticsController(storage = storage, clockMs = { clockMs })
        assertFalse(reloaded.hapticsEnabled.value)
    }

    @Test
    fun `haptics proximity bump debounces repeated triggers for same target and allows after cooldown`() {
        val storage = InMemoryUiPreferencesStorage()
        var clockMs = 5_000L
        val controller = RoxHapticsController(storage = storage, clockMs = { clockMs })

        assertTrue(controller.shouldPerformProximityBump("claude"))
        clockMs += 100L
        assertFalse(controller.shouldPerformProximityBump("claude"))

        clockMs += 300L
        assertTrue(controller.shouldPerformProximityBump("codex"))
        assertFalse(controller.shouldPerformProximityBump("codex"))

        clockMs += RoxHapticsController.PROXIMITY_COOLDOWN_MS + 50L
        assertTrue(controller.shouldPerformProximityBump("codex"))
    }

    @Test
    fun `status alert triggers only for waiting approval or error with transition and cooldown`() {
        val storage = InMemoryUiPreferencesStorage()
        var clockMs = 10_000L
        val controller = RoxHapticsController(storage = storage, clockMs = { clockMs })

        assertFalse(controller.shouldPerformStatusAlert("claude", AgentStatus.IDLE))
        assertFalse(controller.shouldPerformStatusAlert("claude", AgentStatus.WORKING))
        assertFalse(controller.shouldPerformStatusAlert("claude", AgentStatus.OFFLINE))

        assertTrue(controller.shouldPerformStatusAlert("claude", AgentStatus.WAITING_APPROVAL))
        clockMs += 500L
        assertFalse(controller.shouldPerformStatusAlert("claude", AgentStatus.WAITING_APPROVAL))

        // Transisi ke ERROR memicu segera meski cooldown belum habis
        assertTrue(controller.shouldPerformStatusAlert("claude", AgentStatus.ERROR))
        clockMs += RoxHapticsController.ALERT_COOLDOWN_MS + 10L
        assertTrue(controller.shouldPerformStatusAlert("claude", AgentStatus.ERROR))
    }

    @Test
    fun `palette variant matrices match spec and apply offline alpha without shifting alpha when active`() {
        val defaultActive = RoxPaletteVariants.matrixValues(PaletteVariant.DEFAULT, isOffline = false)
        assertEquals(20, defaultActive.size)
        assertEquals(1f, defaultActive[0], 0.0001f)
        assertEquals(1f, defaultActive[18], 0.0001f)

        val defaultOffline = RoxPaletteVariants.matrixValues(PaletteVariant.DEFAULT, isOffline = true)
        assertEquals(RoxPaletteVariants.OFFLINE_ALPHA, defaultOffline[18], 0.0001f)

        val cyberActive = RoxPaletteVariants.matrixValues(PaletteVariant.CYBER_ENVY, isOffline = false)
        assertTrue(cyberActive[12] > cyberActive[0])
        assertEquals(1f, cyberActive[18], 0.0001f)

        val crimsonActive = RoxPaletteVariants.matrixValues(PaletteVariant.CRIMSON_WRATH, isOffline = false)
        assertTrue(crimsonActive[0] > crimsonActive[12])
        assertEquals(1f, crimsonActive[18], 0.0001f)

        assertEquals(PaletteVariant.CYBER_ENVY, RoxPaletteVariants.nextVariant(PaletteVariant.DEFAULT))
        assertEquals(PaletteVariant.CRIMSON_WRATH, RoxPaletteVariants.nextVariant(PaletteVariant.CYBER_ENVY))
        assertEquals(PaletteVariant.DEFAULT, RoxPaletteVariants.nextVariant(PaletteVariant.CRIMSON_WRATH))
    }

    @Test
    fun `foreground service heartbeat stays within background battery interval bounds and disables graphics`() {
        assertEquals(20_000L, RoxTermConnectionService.HEARTBEAT_INTERVAL_MS)
        assertTrue(RoxTermConnectionService.HEARTBEAT_INTERVAL_MS in 15_000L..30_000L)
        assertFalse(RoxTermConnectionService.GRAPHICS_RENDERING_ENABLED)
        assertTrue(AppDependencies.ALWAYS_ON_KEEPALIVE)
        assertEquals("browser", RoxRoutes.BROWSER)
        assertTrue(RoxTermConnectionService.ACTION_DISCONNECT.endsWith(".DISCONNECT"))
        assertTrue(RoxTermConnectionService.ACTION_EXIT.endsWith(".EXIT"))
        assertTrue(RoxTermConnectionService.ACTION_TOGGLE_WAKELOCK.endsWith(".TOGGLE_WAKELOCK"))
        assertTrue(RoxTermConnectionService.ACTION_START.endsWith(".START"))
    }

    @Test
    fun `preferences storage persists and clears custom player display name`() {
        val storage = InMemoryUiPreferencesStorage()
        assertEquals("", storage.readString(RoxHapticsController.KEY_PLAYER_DISPLAY_NAME, ""))

        storage.writeString(RoxHapticsController.KEY_PLAYER_DISPLAY_NAME, "LordDevil")
        assertEquals(
            "LordDevil",
            storage.readString(RoxHapticsController.KEY_PLAYER_DISPLAY_NAME, "")
        )

        storage.writeString(RoxHapticsController.KEY_PLAYER_DISPLAY_NAME, "")
        assertEquals("", storage.readString(RoxHapticsController.KEY_PLAYER_DISPLAY_NAME, "roxterm"))
    }

    @Test
    fun `preferences storage persists integer volume and feedback cue sound mapping omits control ticks`() {
        val storage = InMemoryUiPreferencesStorage()
        assertEquals(80, storage.readInt(RoxHapticsController.KEY_SFX_VOLUME, 80))
        storage.writeInt(RoxHapticsController.KEY_SFX_VOLUME, 45)
        assertEquals(45, storage.readInt(RoxHapticsController.KEY_SFX_VOLUME, 80))

        assertEquals(SfxId.PROXIMITY, soundForWorldCue(WorldFeedbackCue.PROXIMITY_ENTER))
        assertEquals(SfxId.INTERACT, soundForWorldCue(WorldFeedbackCue.INTERACT_TRIGGERED))
        assertEquals(SfxId.DOOR_ENTER, soundForWorldCue(WorldFeedbackCue.DOOR_ENTERED))
        assertEquals(SfxId.SEND, soundForWorldCue(WorldFeedbackCue.QUICK_REPLY_SENT))
        assertNull(soundForWorldCue(WorldFeedbackCue.CONTROL_TICK))
        assertEquals(SfxId.ALERT_APPROVAL, soundForWorldCue(WorldFeedbackCue.AGENT_ATTENTION_ALERT))
        assertEquals(SfxId.ALERT_ERROR, soundForWorldCue(WorldFeedbackCue.AGENT_ERROR_ALERT))
        assertEquals(SfxId.AGENT_DONE, soundForWorldCue(WorldFeedbackCue.AGENT_TASK_DONE))
    }
}
