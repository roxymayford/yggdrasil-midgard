package com.roxymayford.roxterm.audio

import com.roxymayford.roxterm.ui.navigation.InMemoryUiPreferencesStorage
import com.roxymayford.roxterm.ui.navigation.RoxHapticsController
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

/**
 * Pengujian unit deterministik untuk [RoxSoundController]: persistensi toggle & volume,
 * clamping `0..100`, pembisuan di latar belakang, cooldown per [SfxId],
 * perhitungan volume akhir, serta pergantian langkah kaki A/B.
 */
class RoxSoundControllerTest {

    private data class PlayCall(val id: SfxId, val volume: Float, val rate: Float)

    private class FakeSfxPlayer : SfxPlayer {
        val calls = mutableListOf<PlayCall>()
        var pauseCalls = 0
        var resumeCalls = 0

        override fun play(id: SfxId, volume: Float, rate: Float) {
            calls.add(PlayCall(id, volume, rate))
        }

        override fun pauseAll() {
            pauseCalls += 1
        }

        override fun resumeAll() {
            resumeCalls += 1
        }
    }

    @Test
    fun `sound controller defaults to enabled at 80 percent and persists toggle and clamped volume`() {
        val storage = InMemoryUiPreferencesStorage()
        val player = FakeSfxPlayer()
        val controller = RoxSoundController(storage = storage, player = player, clockMs = { 1_000L })

        assertTrue(controller.sfxEnabled.value)
        assertEquals(RoxSoundController.DEFAULT_VOLUME_PERCENT, controller.sfxVolumePercent.value)

        controller.setSfxVolume(150)
        assertEquals(100, controller.sfxVolumePercent.value)
        assertEquals(100, storage.readInt(RoxHapticsController.KEY_SFX_VOLUME, -1))

        controller.setSfxVolume(-20)
        assertEquals(0, controller.sfxVolumePercent.value)
        assertTrue(player.pauseCalls >= 1)
        assertFalse(controller.play(SfxId.INTERACT))

        controller.setSfxVolume(50)
        controller.setSfxEnabled(false)
        assertFalse(controller.sfxEnabled.value)
        assertFalse(storage.readBoolean(RoxHapticsController.KEY_SFX_ENABLED, true))
        assertFalse(controller.play(SfxId.JUMP))
        assertTrue(player.calls.isEmpty())

        val reloaded = RoxSoundController(storage = storage, player = player, clockMs = { 1_000L })
        assertFalse(reloaded.sfxEnabled.value)
        assertEquals(50, reloaded.sfxVolumePercent.value)
    }

    @Test
    fun `background state mutes playback pauses active streams and resumes on foreground`() {
        val storage = InMemoryUiPreferencesStorage()
        val player = FakeSfxPlayer()
        val controller = RoxSoundController(
            storage = storage,
            player = player,
            clockMs = { 2_000L },
            initialForeground = false
        )

        assertFalse(controller.play(SfxId.ALERT_APPROVAL))
        assertTrue(player.calls.isEmpty())

        controller.setAppForeground(true)
        assertEquals(1, player.resumeCalls)
        assertTrue(controller.play(SfxId.ALERT_APPROVAL))
        assertEquals(1, player.calls.size)

        controller.setAppForeground(false)
        assertEquals(1, player.pauseCalls)
        assertFalse(controller.play(SfxId.JUMP))
        assertEquals(1, player.calls.size)
    }

    @Test
    fun `play applies master volume baseVolume gain and enforces independent cooldown per SfxId`() {
        val storage = InMemoryUiPreferencesStorage()
        val player = FakeSfxPlayer()
        var nowMs = 10_000L
        val controller = RoxSoundController(
            storage = storage,
            player = player,
            clockMs = { nowMs }
        )

        controller.setSfxVolume(50)
        assertTrue(controller.play(SfxId.LAND, gain = 0.5f))
        assertEquals(1, player.calls.size)
        val expectedVol = SfxId.LAND.baseVolume * 0.5f * 0.5f
        assertEquals(expectedVol, player.calls[0].volume, 0.0001f)

        // Dalam masa cooldown LAND (80ms) ditolak, namun SfxId lain (JUMP) tetap lolos.
        nowMs += 40L
        assertFalse(controller.play(SfxId.LAND))
        assertTrue(controller.play(SfxId.JUMP))
        assertEquals(2, player.calls.size)

        // Setelah cooldown LAND berlalu, LAND diizinkan lagi.
        nowMs += 50L
        assertTrue(controller.play(SfxId.LAND))
        assertEquals(3, player.calls.size)
    }

    @Test
    fun `playFootstep alternates between STEP_A and STEP_B with bounded pitch jitter`() {
        val storage = InMemoryUiPreferencesStorage()
        val player = FakeSfxPlayer()
        val controller = RoxSoundController(
            storage = storage,
            player = player,
            clockMs = { 1_000L },
            stepRateRandom = Random(42)
        )

        assertTrue(controller.playFootstep())
        assertTrue(controller.playFootstep())
        assertTrue(controller.playFootstep())
        assertTrue(controller.playFootstep())

        assertEquals(
            listOf(SfxId.STEP_A, SfxId.STEP_B, SfxId.STEP_A, SfxId.STEP_B),
            player.calls.map { it.id }
        )
        for (call in player.calls) {
            assertTrue(call.rate in 0.96f..1.04f, "Unexpected step rate: ${call.rate}")
        }
    }

    @Test
    fun `all SfxId entries have unique resources and valid bounds`() {
        val resIds = SfxId.entries.map { it.resId }.toSet()
        assertEquals(40, SfxId.entries.size)
        assertEquals(SfxId.entries.size, resIds.size)
        assertTrue(SfxId.HELL_BUFF in SfxId.entries)
        assertTrue(SfxId.HELL_DEBUFF in SfxId.entries)
        assertTrue(SfxId.HELL_ENERGY_SURGE in SfxId.entries)
        assertEquals(700L, SfxId.HELL_ENERGY_SURGE.bossDuckDurationMs)
        for (sfx in SfxId.entries) {
            assertTrue(sfx.baseVolume in 0.01f..1.0f, "Invalid baseVolume on ${sfx.name}")
            assertTrue(sfx.cooldownMs >= 0L, "Negative cooldown on ${sfx.name}")
        }
    }

    @Test
    fun `boss battle music starts at balanced ratio, ducks loudly under boss roar, and restores cleanly`() {
        val storage = InMemoryUiPreferencesStorage()
        val player = FakeSfxPlayer()
        var nowMs = 1_000L
        var bgmStarted = false
        var bgmVolume = 0f
        var bgmPaused = false
        val fakeBgm = object : BossBgmPlayer {
            override fun start(volume: Float) {
                bgmStarted = true
                bgmPaused = false
                bgmVolume = volume
            }

            override fun setVolume(volume: Float) {
                bgmVolume = volume
            }

            override fun pause() {
                bgmPaused = true
            }

            override fun resume(volume: Float) {
                bgmPaused = false
                bgmVolume = volume
            }

            override fun stop() {
                bgmStarted = false
                bgmVolume = 0f
            }

            override fun release() = stop()
        }
        val controller = RoxSoundController(
            storage = storage,
            player = player,
            clockMs = { nowMs },
            initialForeground = true,
            bossBgmPlayer = fakeBgm
        )
        controller.setSfxVolume(100)
        controller.setBossFightMusicActive(true)
        assertTrue(bgmStarted)
        assertEquals(RoxSoundController.BOSS_BGM_NORMAL_RATIO, bgmVolume, 0.001f)

        // Saat Boss SAGA Roar berbunyi -> roar 1.0 penuh, BGM otomatis duck ke BOSS_BGM_DUCKED_RATIO agar tetap lantang & epik!
        assertTrue(controller.play(SfxId.BOSS_SAGA_ROAR, gain = 1.45f))
        assertEquals(1.0f, player.calls.last().volume, 0.001f)
        assertEquals(RoxSoundController.BOSS_BGM_DUCKED_RATIO, bgmVolume, 0.001f)

        // Setelah durasi ducking selesai -> BGM kembali ke level normal BOSS_BGM_NORMAL_RATIO
        nowMs += SfxId.BOSS_SAGA_ROAR.bossDuckDurationMs + 50L
        controller.syncBossFightMusicDucking()
        assertEquals(RoxSoundController.BOSS_BGM_NORMAL_RATIO, bgmVolume, 0.001f)

        // Background pause & stop bersih
        controller.setAppForeground(false)
        assertTrue(bgmPaused)
        controller.setBossFightMusicActive(false)
        assertFalse(bgmStarted)
    }
}
