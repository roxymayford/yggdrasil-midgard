package com.roxymayford.roxterm.audio

import com.roxymayford.roxterm.ui.navigation.RoxHapticsController
import com.roxymayford.roxterm.ui.navigation.UiPreferencesStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.EnumMap
import kotlin.random.Random

/**
 * Pengendali efek suara terpusat untuk RoxTerm dengan toggle persisten, volume master (`0..100%`),
 * pembatas laju (*cooldown*) per [SfxId], pembisuan otomatis saat di latar belakang,
 * serta pergantian langkah kaki A/B dengan variasi pitch halus.
 */
class RoxSoundController(
    private val storage: UiPreferencesStorage,
    private val player: SfxPlayer,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val stepRateRandom: Random = Random(DEFAULT_STEP_RANDOM_SEED),
    initialForeground: Boolean = true
) {

    private val _sfxEnabled = MutableStateFlow(
        storage.readBoolean(RoxHapticsController.KEY_SFX_ENABLED, true)
    )
    val sfxEnabled: StateFlow<Boolean> = _sfxEnabled.asStateFlow()

    private val _sfxVolumePercent = MutableStateFlow(
        storage.readInt(RoxHapticsController.KEY_SFX_VOLUME, DEFAULT_VOLUME_PERCENT).coerceIn(0, 100)
    )
    val sfxVolumePercent: StateFlow<Int> = _sfxVolumePercent.asStateFlow()

    @Volatile
    private var appForeground: Boolean = initialForeground

    private val lastPlayedMs = EnumMap<SfxId, Long>(SfxId::class.java)
    private var nextFootstepUseB = false
    private val playLock = Any()

    /**
     * Mengaktifkan atau menonaktifkan seluruh efek suara dan menyimpannya ke preferensi.
     */
    fun setSfxEnabled(enabled: Boolean) {
        storage.writeBoolean(RoxHapticsController.KEY_SFX_ENABLED, enabled)
        _sfxEnabled.value = enabled
        if (!enabled) {
            player.pauseAll()
        }
    }

    /**
     * Mengatur volume master efek suara dalam persen (`0..100`) dan menyimpannya ke preferensi.
     */
    fun setSfxVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        if (clamped == _sfxVolumePercent.value) return
        storage.writeInt(RoxHapticsController.KEY_SFX_VOLUME, clamped)
        _sfxVolumePercent.value = clamped
        if (clamped == 0) {
            player.pauseAll()
        }
    }

    /**
     * Memperbarui status foreground aplikasi; saat berpindah ke background seluruh SFX aktif dijeda.
     */
    fun setAppForeground(foreground: Boolean) {
        if (appForeground == foreground) return
        appForeground = foreground
        if (foreground) {
            if (_sfxEnabled.value && _sfxVolumePercent.value > 0) {
                player.resumeAll()
            }
        } else {
            player.pauseAll()
        }
    }

    /**
     * Memutar [id] dengan pengali [gain] dan [rate] bila toggle aktif, aplikasi di foreground,
     * volume `> 0`, serta masa *cooldown* untuk [id] telah berlalu.
     * Mengembalikan `true` bila pemutaran diteruskan ke [player].
     */
    fun play(id: SfxId, gain: Float = 1f, rate: Float = 1f): Boolean {
        if (!appForeground || !_sfxEnabled.value) {
            return false
        }
        val volumePercent = _sfxVolumePercent.value
        if (volumePercent <= 0) {
            return false
        }
        val finalGain = gain.coerceIn(0f, 1.5f)
        val master = volumePercent / 100f
        val effectiveVolume = (id.baseVolume * finalGain * master).coerceIn(0f, 1f)
        if (effectiveVolume <= 0f) {
            return false
        }

        val now = clockMs()
        synchronized(playLock) {
            if (id.cooldownMs > 0L) {
                val prev = lastPlayedMs[id]
                if (prev != null && (now - prev) < id.cooldownMs) {
                    return false
                }
            }
            lastPlayedMs[id] = now
        }

        player.play(id = id, volume = effectiveVolume, rate = rate)
        return true
    }

    /**
     * Memutar langkah kaki secara bergantian antara [SfxId.STEP_A] dan [SfxId.STEP_B]
     * dengan variasi pitch ±4% agar tidak terdengar mekanis saat berlari.
     */
    fun playFootstep(): Boolean {
        val chosenId: SfxId
        val jitterRate: Float
        synchronized(playLock) {
            chosenId = if (nextFootstepUseB) SfxId.STEP_B else SfxId.STEP_A
            nextFootstepUseB = !nextFootstepUseB
            jitterRate = 1f + (stepRateRandom.nextFloat() * 2f - 1f) * FOOTSTEP_PITCH_JITTER
        }
        return play(id = chosenId, gain = 1f, rate = jitterRate)
    }

    companion object {
        const val DEFAULT_VOLUME_PERCENT = 80
        private const val FOOTSTEP_PITCH_JITTER = 0.04f
        private const val DEFAULT_STEP_RANDOM_SEED = 707
    }
}
