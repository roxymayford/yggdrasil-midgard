package com.roxymayford.roxterm.audio

/**
 * Abstraksi pemutar efek suara agar [RoxSoundController] dapat diuji secara murni pada unit test JVM
 * tanpa ketergantungan Android `SoundPool` maupun `@Preview` Compose.
 */
interface SfxPlayer {
    fun play(id: SfxId, volume: Float, rate: Float = 1f)

    fun pauseAll()

    fun resumeAll()
}

/**
 * Implementasi [SfxPlayer] tanpa suara untuk preview statis dan lingkungan non-Android.
 */
object NoOpSfxPlayer : SfxPlayer {
    override fun play(id: SfxId, volume: Float, rate: Float) = Unit

    override fun pauseAll() = Unit

    override fun resumeAll() = Unit
}
