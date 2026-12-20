package com.roxymayford.roxterm.midgard.kernel

import android.os.Bundle
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.roxymayford.roxterm.core.common.SafeLogger

/**
 * Objek callback ringan yang dilewatkan ke fungsi Python `kernel.run_cell` agar stdout/stderr dan
 * output `display()` dapat dikirim bertahap melalui IPC `Messenger` ke proses UI.
 * Dijaga oleh ProGuard (`app/proguard-rules.pro`) terhadap penyusutan R8.
 */
class KernelEventEmitter(
    private val cellId: String,
    private val replyTo: Messenger?
) {

    fun emitStream(streamName: String, text: String) {
        val target = replyTo ?: return
        if (text.isEmpty()) return
        val msg = Message.obtain(null, KernelProtocol.MSG_STREAM).apply {
            data = Bundle().apply {
                putString(KernelProtocol.KEY_CELL_ID, cellId)
                putString(KernelProtocol.KEY_STREAM_NAME, streamName)
                putString(KernelProtocol.KEY_TEXT, text)
            }
        }
        sendSafely(target, msg)
    }

    fun emitDisplay(outputJson: String) {
        val target = replyTo ?: return
        if (outputJson.isBlank()) return
        val msg = Message.obtain(null, KernelProtocol.MSG_DISPLAY).apply {
            data = Bundle().apply {
                putString(KernelProtocol.KEY_CELL_ID, cellId)
                putString(KernelProtocol.KEY_PAYLOAD_JSON, outputJson)
            }
        }
        sendSafely(target, msg)
    }

    private fun sendSafely(target: Messenger, msg: Message) {
        try {
            target.send(msg)
        } catch (re: RemoteException) {
            SafeLogger.w(TAG, "Failed delivering stream/display event to UI client", re)
        }
    }

    companion object {
        private const val TAG = "KernelEventEmitter"
    }
}
