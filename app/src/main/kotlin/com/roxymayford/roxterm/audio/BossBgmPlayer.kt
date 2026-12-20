package com.roxymayford.roxterm.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.roxymayford.roxterm.R
import com.roxymayford.roxterm.core.common.SafeLogger

/**
 * Abstraksi pemutar musik latar pertarungan Boss (`res/raw/bgm_boss_fight.mp3`)
 * dengan dukungan *ducking* volume dinamis agar auman & SFX Boss selalu dominan.
 */
interface BossBgmPlayer {
    fun start(volume: Float)
    fun setVolume(volume: Float)
    fun pause()
    fun resume(volume: Float)
    fun stop()
    fun release()

    companion object {
        val NoOp: BossBgmPlayer = object : BossBgmPlayer {
            override fun start(volume: Float) = Unit
            override fun setVolume(volume: Float) = Unit
            override fun pause() = Unit
            override fun resume(volume: Float) = Unit
            override fun stop() = Unit
            override fun release() = Unit
        }
    }
}

/**
 * Implementasi [BossBgmPlayer] berbasis `android.media.MediaPlayer` yang aman terhadap lifecycle
 * dan tidak memakai buffer `SoundPool` 1 MB.
 */
class MediaPlayerBossBgmPlayer(
    context: Context
) : BossBgmPlayer {

    private val appContext = context.applicationContext
    private var mediaPlayer: MediaPlayer? = null
    private var isPaused: Boolean = false
    private val lock = Any()

    override fun start(volume: Float) {
        val safeVol = volume.coerceIn(0f, 1f)
        synchronized(lock) {
            try {
                val existing = mediaPlayer
                if (existing != null) {
                    existing.setVolume(safeVol, safeVol)
                    if (!existing.isPlaying) {
                        if (!isPaused) {
                            existing.seekTo(0)
                        }
                        existing.start()
                    }
                    isPaused = false
                    return
                }
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val created = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    val afd = appContext.resources.openRawResourceFd(R.raw.bgm_boss_fight)
                    try {
                        setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    } finally {
                        afd.close()
                    }
                    isLooping = true
                    prepare()
                    setVolume(safeVol, safeVol)
                    start()
                }
                mediaPlayer = created
                isPaused = false
            } catch (ex: Exception) {
                SafeLogger.w(TAG, "Gagal memulai BGM Boss: ${ex.message.orEmpty()}")
                releaseLocked()
            }
        }
    }

    override fun setVolume(volume: Float) {
        val safeVol = volume.coerceIn(0f, 1f)
        synchronized(lock) {
            try {
                mediaPlayer?.setVolume(safeVol, safeVol)
            } catch (ex: Exception) {
                SafeLogger.d(TAG, "Ignored Boss BGM setVolume error: ${ex.message.orEmpty()}")
            }
        }
    }

    override fun pause() {
        synchronized(lock) {
            try {
                val mp = mediaPlayer ?: return
                if (mp.isPlaying) {
                    mp.pause()
                    isPaused = true
                }
            } catch (ex: Exception) {
                SafeLogger.d(TAG, "Ignored Boss BGM pause error: ${ex.message.orEmpty()}")
            }
        }
    }

    override fun resume(volume: Float) {
        val safeVol = volume.coerceIn(0f, 1f)
        synchronized(lock) {
            try {
                val mp = mediaPlayer ?: return
                mp.setVolume(safeVol, safeVol)
                if (isPaused && !mp.isPlaying) {
                    mp.start()
                    isPaused = false
                }
            } catch (ex: Exception) {
                SafeLogger.d(TAG, "Ignored Boss BGM resume error: ${ex.message.orEmpty()}")
            }
        }
    }

    override fun stop() {
        synchronized(lock) {
            releaseLocked()
        }
    }

    override fun release() {
        synchronized(lock) {
            releaseLocked()
        }
    }

    private fun releaseLocked() {
        val mp = mediaPlayer ?: return
        mediaPlayer = null
        isPaused = false
        try {
            if (mp.isPlaying) {
                mp.stop()
            }
        } catch (_: Exception) {
            // Abaikan status ilegal saat berhenti
        }
        try {
            mp.release()
        } catch (_: Exception) {
            // Abaikan kegagalan pelepasan native
        }
    }

    companion object {
        private const val TAG = "BossBgmPlayer"
    }
}
