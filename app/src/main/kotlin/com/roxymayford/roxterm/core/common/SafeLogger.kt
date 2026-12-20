package com.roxymayford.roxterm.core.common

import android.util.Log

/**
 * Logger aman yang menyensor blok private key, passphrase, password, dan token sebelum dicatat.
 * Semua kelas lain dilarang memanggil `android.util.Log` secara langsung.
 */
object SafeLogger {

    fun interface Sink {
        fun log(priority: Int, tag: String, message: String)
    }

    private var customSink: Sink? = null

    private val pemBlockPattern = Regex(
        """-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----""",
        RegexOption.IGNORE_CASE
    )
    private val keyValueSecretPattern = Regex(
        """(?i)\b(password|passphrase|secret|token|privateKey|private_key)\s*[:=]\s*("[^"]*"|'[^']*'|\S+)"""
    )

    internal fun setSinkForTesting(sink: Sink?) {
        customSink = sink
    }

    /**
     * Menghapus materi rahasia dari string log agar tidak pernah tertulis ke logcat.
     */
    fun redact(rawMessage: String): String {
        val withoutPem = pemBlockPattern.replace(rawMessage, "[REDACTED_PRIVATE_KEY]")
        return keyValueSecretPattern.replace(withoutPem) { match ->
            "${match.groupValues[1]}=[REDACTED]"
        }
    }

    fun d(tag: String, message: String) {
        emit(Log.DEBUG, tag, message)
    }

    fun i(tag: String, message: String) {
        emit(Log.INFO, tag, message)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        val suffix = throwable?.let { " (${it.javaClass.simpleName}: ${it.message.orEmpty()})" }.orEmpty()
        emit(Log.WARN, tag, message + suffix)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        val suffix = throwable?.let { " (${it.javaClass.simpleName}: ${it.message.orEmpty()})" }.orEmpty()
        emit(Log.ERROR, tag, message + suffix)
    }

    private fun emit(priority: Int, tag: String, message: String) {
        val safeMessage = redact(message)
        val sink = customSink
        if (sink != null) {
            sink.log(priority, tag, safeMessage)
        } else {
            Log.println(priority, tag, safeMessage)
        }
    }
}
