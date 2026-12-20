package com.roxymayford.roxterm.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.roxymayford.roxterm.core.common.SafeLogger
import java.util.concurrent.ConcurrentHashMap

/**
 * Implementasi [SfxPlayer] berbasis `android.media.SoundPool` latensi rendah (`maxStreams = 6`)
 * dengan `USAGE_GAME` + `CONTENT_TYPE_SONIFICATION` sehingga mengikuti volume media perangkat.
 * Seluruh aset dimuat sekali secara asinkron dan aman dipanggil sebelum proses muat selesai.
 */
class SoundPoolSfxPlayer(
    context: Context
) : SfxPlayer {

    private val appContext = context.applicationContext
    private val sampleIds = ConcurrentHashMap<SfxId, Int>(SfxId.entries.size)
    private val loadedSamples = ConcurrentHashMap.newKeySet<Int>()

    private val soundPool: SoundPool? = try {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        SoundPool.Builder()
            .setMaxStreams(MAX_STREAMS)
            .setAudioAttributes(attrs)
            .build().apply {
                setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0) {
                        loadedSamples.add(sampleId)
                    } else {
                        SafeLogger.w(TAG, "SoundPool failed to load sampleId=$sampleId (status=$status)")
                    }
                }
            }
    } catch (ex: Exception) {
        SafeLogger.w(TAG, "SoundPool unavailable; audio effects disabled", ex)
        null
    }

    init {
        val pool = soundPool
        if (pool != null) {
            for (sfx in SfxId.entries) {
                try {
                    val sampleId = pool.load(appContext, sfx.resId, 1)
                    if (sampleId > 0) {
                        sampleIds[sfx] = sampleId
                    }
                } catch (ex: Exception) {
                    SafeLogger.w(TAG, "Failed to queue SoundPool load for ${sfx.name}", ex)
                }
            }
        }
    }

    override fun play(id: SfxId, volume: Float, rate: Float) {
        val pool = soundPool ?: return
        val sampleId = sampleIds[id] ?: return
        if (!loadedSamples.contains(sampleId)) return
        val safeVol = volume.coerceIn(0f, 1f)
        if (safeVol <= 0f) return
        val safeRate = rate.coerceIn(MIN_RATE, MAX_RATE)
        try {
            pool.play(sampleId, safeVol, safeVol, 1, 0, safeRate)
        } catch (ex: Exception) {
            SafeLogger.d(TAG, "Ignored SoundPool play error for ${id.name}: ${ex.message.orEmpty()}")
        }
    }

    override fun pauseAll() {
        try {
            soundPool?.autoPause()
        } catch (ex: Exception) {
            SafeLogger.d(TAG, "Ignored SoundPool autoPause error: ${ex.message.orEmpty()}")
        }
    }

    override fun resumeAll() {
        try {
            soundPool?.autoResume()
        } catch (ex: Exception) {
            SafeLogger.d(TAG, "Ignored SoundPool autoResume error: ${ex.message.orEmpty()}")
        }
    }

    /** Membebaskan seluruh sumber daya native `SoundPool` bila tidak lagi digunakan. */
    fun release() {
        try {
            loadedSamples.clear()
            sampleIds.clear()
            soundPool?.release()
        } catch (ex: Exception) {
            SafeLogger.d(TAG, "Ignored SoundPool release error: ${ex.message.orEmpty()}")
        }
    }

    companion object {
        private const val TAG = "SoundPoolSfxPlayer"
        private const val MAX_STREAMS = 6
        private const val MIN_RATE = 0.5f
        private const val MAX_RATE = 2.0f
    }
}
