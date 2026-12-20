package com.roxymayford.roxterm.midgard.kernel

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import androidx.core.content.ContextCompat
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import java.io.File

/**
 * Kontrak klien kernel Midgard agar ViewModel dapat diuji deterministik tanpa Binder Android.
 */
interface MidgardKernelGateway {
    val status: StateFlow<KernelStatus>
    val probeResult: StateFlow<MidgardRuntimeProbe?>
    val lastError: StateFlow<String?>
    val events: Flow<KernelEvent>
    val assistResults: Flow<KernelAssistResponse>
        get() = emptyFlow()

    fun probeRuntime()
    fun enqueueExecute(cellId: String, code: String)
    fun interruptExecution()
    fun restartKernel()
    fun shutdownKernel()
    fun requestCodeAssist(requestId: Int, code: String, cursor: Int) {}
    fun setAppBackground(isBackground: Boolean) {}
}

/**
 * Klien IPC sisi proses UI untuk berkomunikasi dengan [MidgardKernelService] (`:midgard_kernel`).
 */
class KernelClient(
    context: Context,
    private val plotDir: File = File(context.applicationContext.cacheDir, "midgard/plots"),
    private val dataDir: File = File(context.applicationContext.filesDir, "midgard/data"),
    private val mplConfigDir: File = File(context.applicationContext.filesDir, "midgard/mplconfig"),
    @Suppress("unused")
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val onKernelBecomingActive: (() -> Unit)? = null
) : MidgardKernelGateway {

    private data class PendingExecution(
        val cellId: String,
        val code: String
    )

    private val appContext: Context = context.applicationContext
    private val stateLock = Any()

    private val _status = MutableStateFlow(KernelStatus.STOPPED)
    override val status: StateFlow<KernelStatus> = _status.asStateFlow()

    private val _probeResult = MutableStateFlow<MidgardRuntimeProbe?>(null)
    override val probeResult: StateFlow<MidgardRuntimeProbe?> = _probeResult.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _events = MutableSharedFlow<KernelEvent>(
        replay = 0,
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.SUSPEND
    )
    override val events: Flow<KernelEvent> = _events.asSharedFlow()

    private val _assistResults = MutableSharedFlow<KernelAssistResponse>(
        replay = 0,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val assistResults: Flow<KernelAssistResponse> = _assistResults.asSharedFlow()

    private val replyMessenger = Messenger(ReplyHandler(::handleServiceReply))

    private var serviceMessenger: Messenger? = null
    private var isBound: Boolean = false
    private var isBinding: Boolean = false
    private var initSent: Boolean = false
    private var pendingProbeOnConnect: Boolean = false
    private var activeExecution: PendingExecution? = null
    private val executionQueue = ArrayDeque<PendingExecution>()
    private var interruptRequested: Boolean = false
    private var expectedShutdown: Boolean = false
    private var isAppBackground: Boolean = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            synchronized(stateLock) {
                isBinding = false
                isBound = true
                expectedShutdown = false
                if (service == null) {
                    serviceMessenger = null
                    pendingProbeOnConnect = false
                    _status.value = KernelStatus.DEAD
                    _lastError.value = "Binder :midgard_kernel kosong."
                    return
                }
                serviceMessenger = Messenger(service)
                initSent = false
                sendInitLocked()
                sendAppStateLocked()

                if (pendingProbeOnConnect) {
                    pendingProbeOnConnect = false
                    sendProbeLocked()
                }
                if (activeExecution == null && executionQueue.isNotEmpty()) {
                    dispatchNextLocked()
                } else if (activeExecution == null && _status.value == KernelStatus.STARTING) {
                    _status.value = KernelStatus.IDLE
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            handleProcessDeathLocked("Proses :midgard_kernel terputus.")
        }

        override fun onBindingDied(name: ComponentName?) {
            handleProcessDeathLocked("Binding :midgard_kernel mati.")
        }

        override fun onNullBinding(name: ComponentName?) {
            synchronized(stateLock) {
                serviceMessenger = null
                isBound = false
                isBinding = false
                initSent = false
                pendingProbeOnConnect = false
                executionQueue.clear()
                activeExecution = null
                _status.value = KernelStatus.DEAD
                _lastError.value = "Service :midgard_kernel menolak binding."
            }
            SafeLogger.w(TAG, "Null binding returned from :midgard_kernel")
        }
    }

    /**
     * Mengikat [MidgardKernelService] bila belum aktif lalu meminta probe versi Python dan 6 paket inti.
     */
    override fun probeRuntime() {
        val startedBinding = synchronized(stateLock) {
            _lastError.value = null
            expectedShutdown = false
            if (serviceMessenger != null && isBound) {
                sendProbeLocked()
                false
            } else {
                pendingProbeOnConnect = true
                ensureBindingLocked()
            }
        }
        if (startedBinding) {
            onKernelBecomingActive?.invoke()
        }
    }

    override fun enqueueExecute(cellId: String, code: String) {
        val startedBinding = synchronized(stateLock) {
            _lastError.value = null
            expectedShutdown = false
            executionQueue.addLast(PendingExecution(cellId = cellId, code = code))
            if (serviceMessenger != null && isBound) {
                if (!initSent) {
                    sendInitLocked()
                }
                if (activeExecution == null) {
                    dispatchNextLocked()
                }
                false
            } else {
                ensureBindingLocked()
            }
        }
        if (startedBinding) {
            onKernelBecomingActive?.invoke()
        }
    }

    override fun interruptExecution() {
        synchronized(stateLock) {
            executionQueue.clear()
            val messenger = serviceMessenger ?: return
            if (activeExecution == null) {
                return
            }
            interruptRequested = true
            val msg = Message.obtain(null, KernelProtocol.MSG_INTERRUPT).apply {
                replyTo = replyMessenger
            }
            try {
                messenger.send(msg)
            } catch (re: RemoteException) {
                handleProcessDeathLocked("Gagal mengirim interrupt IPC (${re.javaClass.simpleName}).")
            }
        }
    }

    override fun restartKernel() {
        val shouldHardRestart = synchronized(stateLock) {
            executionQueue.clear()
            activeExecution != null || _status.value == KernelStatus.DEAD || serviceMessenger == null
        }
        if (shouldHardRestart) {
            shutdownKernel()
            val startedBinding = synchronized(stateLock) {
                _lastError.value = null
                expectedShutdown = false
                ensureBindingLocked()
            }
            if (startedBinding) {
                onKernelBecomingActive?.invoke()
            }
            _events.tryEmit(KernelEvent.KernelReset(ok = true))
            return
        }

        synchronized(stateLock) {
            val messenger = serviceMessenger ?: return
            val msg = Message.obtain(null, KernelProtocol.MSG_RESET).apply {
                replyTo = replyMessenger
            }
            _status.value = KernelStatus.STARTING
            try {
                messenger.send(msg)
            } catch (re: RemoteException) {
                handleProcessDeathLocked("Gagal mereset namespace kernel (${re.javaClass.simpleName}).")
            }
        }
    }

    override fun requestCodeAssist(requestId: Int, code: String, cursor: Int) {
        synchronized(stateLock) {
            val messenger = serviceMessenger ?: return
            if (!isBound || _status.value != KernelStatus.IDLE || activeExecution != null) {
                return
            }
            val msg = Message.obtain(null, KernelProtocol.MSG_ASSIST).apply {
                replyTo = replyMessenger
                data = Bundle().apply {
                    putInt(KernelProtocol.KEY_REQUEST_ID, requestId)
                    putString(KernelProtocol.KEY_CODE, code)
                    putInt(KernelProtocol.KEY_CURSOR, cursor)
                }
            }
            runCatching {
                messenger.send(msg)
            }
        }
    }

    override fun setAppBackground(isBackground: Boolean) {
        val shouldPromoteFgs = synchronized(stateLock) {
            isAppBackground = isBackground
            isBackground &&
                isBound &&
                serviceMessenger != null &&
                (_status.value == KernelStatus.BUSY || activeExecution != null)
        }
        if (shouldPromoteFgs) {
            runCatching {
                ContextCompat.startForegroundService(appContext, MidgardKernelService.promoteFgsIntent(appContext))
            }.onFailure { err ->
                SafeLogger.w(TAG, "Failed requesting foreground promotion for :midgard_kernel", err)
            }
        }
        synchronized(stateLock) {
            sendAppStateLocked()
        }
    }

    /**
     * Memutus ikatan ke service kernel tanpa mematikan proses utama UI maupun SSH.
     */
    fun unbind() {
        synchronized(stateLock) {
            if (isBound || isBinding) {
                runCatching { appContext.unbindService(serviceConnection) }
                    .onFailure { err ->
                        SafeLogger.w(TAG, "Error unbinding :midgard_kernel", err)
                    }
            }
            serviceMessenger = null
            isBound = false
            isBinding = false
            initSent = false
            pendingProbeOnConnect = false
            executionQueue.clear()
            activeExecution = null
            interruptRequested = false
            _status.value = KernelStatus.STOPPED
        }
    }

    /**
     * Meminta proses `:midgard_kernel` berhenti total dan melepaskan binding lokal.
     */
    override fun shutdownKernel() {
        synchronized(stateLock) {
            expectedShutdown = true
            val messenger = serviceMessenger
            if (messenger != null) {
                runCatching {
                    messenger.send(Message.obtain(null, KernelProtocol.MSG_SHUTDOWN))
                }
            }
        }
        unbind()
        runCatching {
            appContext.stopService(Intent(appContext, MidgardKernelService::class.java))
        }
    }

    private fun ensureBindingLocked(): Boolean {
        if (isBinding || (isBound && serviceMessenger != null)) {
            return false
        }
        _status.value = KernelStatus.STARTING
        isBinding = true
        val intent = Intent(appContext, MidgardKernelService::class.java)
        val bound = try {
            appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        } catch (se: SecurityException) {
            SafeLogger.e(TAG, "SecurityException binding :midgard_kernel", se)
            false
        }
        if (!bound) {
            isBinding = false
            isBound = false
            pendingProbeOnConnect = false
            executionQueue.clear()
            activeExecution = null
            _status.value = KernelStatus.DEAD
            _lastError.value = "Gagal mengikat service :midgard_kernel."
            return false
        }
        return true
    }

    private fun sendInitLocked() {
        val messenger = serviceMessenger ?: return
        val msg = Message.obtain(null, KernelProtocol.MSG_INIT).apply {
            replyTo = replyMessenger
            data = Bundle().apply {
                putString(KernelProtocol.KEY_PLOT_DIR, plotDir.absolutePath)
                putString(KernelProtocol.KEY_DATA_DIR, dataDir.absolutePath)
                putString(KernelProtocol.KEY_MPL_CONFIG_DIR, mplConfigDir.absolutePath)
            }
        }
        try {
            messenger.send(msg)
            initSent = true
        } catch (re: RemoteException) {
            handleProcessDeathLocked("Gagal mengirim inisialisasi :midgard_kernel (${re.javaClass.simpleName}).")
        }
    }

    private fun sendAppStateLocked() {
        val messenger = serviceMessenger ?: return
        if (!isBound) return
        val msg = Message.obtain(null, KernelProtocol.MSG_APP_STATE).apply {
            replyTo = replyMessenger
            data = Bundle().apply {
                putBoolean(KernelProtocol.KEY_IS_BACKGROUND, isAppBackground)
            }
        }
        runCatching {
            messenger.send(msg)
        }
    }

    private fun sendProbeLocked(): Boolean {
        val messenger = serviceMessenger ?: return false
        val request = Message.obtain(null, KernelProtocol.MSG_PROBE).apply {
            replyTo = replyMessenger
        }
        _status.value = KernelStatus.BUSY
        return try {
            messenger.send(request)
            true
        } catch (re: RemoteException) {
            handleProcessDeathLocked("IPC ke :midgard_kernel gagal (${re.javaClass.simpleName}).")
            false
        }
    }

    private fun dispatchNextLocked() {
        val messenger = serviceMessenger ?: return
        if (activeExecution != null) return
        val next = executionQueue.removeFirstOrNull() ?: return
        activeExecution = next
        interruptRequested = false
        _status.value = KernelStatus.BUSY
        val msg = Message.obtain(null, KernelProtocol.MSG_EXECUTE).apply {
            replyTo = replyMessenger
            data = Bundle().apply {
                putString(KernelProtocol.KEY_CELL_ID, next.cellId)
                putString(KernelProtocol.KEY_CODE, next.code)
            }
        }
        try {
            messenger.send(msg)
        } catch (re: RemoteException) {
            handleProcessDeathLocked("Gagal mengirim eksekusi sel ke :midgard_kernel.")
        }
    }

    private fun handleProcessDeathLocked(reason: String) {
        val runningCell: PendingExecution?
        val wasInterrupted: Boolean
        val wasExpectedShutdown: Boolean
        synchronized(stateLock) {
            runningCell = activeExecution
            wasInterrupted = interruptRequested
            wasExpectedShutdown = expectedShutdown
            expectedShutdown = false
            serviceMessenger = null
            isBound = false
            isBinding = false
            initSent = false
            pendingProbeOnConnect = false
            executionQueue.clear()
            activeExecution = null
            interruptRequested = false
            _status.value = if (wasExpectedShutdown) KernelStatus.STOPPED else KernelStatus.DEAD
            if (!wasExpectedShutdown) {
                _lastError.value = reason
            }
        }
        if (wasExpectedShutdown) {
            SafeLogger.i(TAG, ":midgard_kernel stopped as requested")
            return
        }
        SafeLogger.w(TAG, reason)
        if (runningCell != null) {
            val errorMsg = if (wasInterrupted) {
                "Eksekusi dihentikan paksa; proses kernel dimulai ulang (state variabel direset)."
            } else {
                reason
            }
            _events.tryEmit(
                KernelEvent.ExecuteFinished(
                    KernelExecuteResponse(
                        cellId = runningCell.cellId,
                        executionCount = 0,
                        ok = false,
                        error = KernelErrorPayload(
                            ename = "KernelProcessKilled",
                            evalue = errorMsg,
                            traceback = emptyList()
                        )
                    )
                )
            )
            _events.tryEmit(KernelEvent.KernelRestartedAfterKill(errorMsg))
        }
        if (wasInterrupted) {
            val startedBinding = synchronized(stateLock) {
                ensureBindingLocked()
            }
            if (startedBinding) {
                onKernelBecomingActive?.invoke()
            }
        }
    }

    private fun handleServiceReply(msg: Message) {
        val bundle = msg.data
        when (msg.what) {
            KernelProtocol.MSG_PROBE_RESULT -> {
                val rawJson = bundle.getString(KernelProtocol.KEY_PAYLOAD_JSON)
                val ipcError = bundle.getString(KernelProtocol.KEY_ERROR)
                val decoded = KernelProtocol.decodeProbePayload(rawJson)
                synchronized(stateLock) {
                    if (decoded != null) {
                        _probeResult.value = decoded
                        _lastError.value = ipcError ?: decoded.errorMessage
                        _status.value = KernelStatus.IDLE
                    } else {
                        _lastError.value = ipcError ?: "Respons probe :midgard_kernel tidak valid."
                        _status.value = KernelStatus.DEAD
                    }
                }
            }
            KernelProtocol.MSG_STREAM -> {
                val cellId = bundle.getString(KernelProtocol.KEY_CELL_ID).orEmpty()
                val streamName = bundle.getString(KernelProtocol.KEY_STREAM_NAME) ?: "stdout"
                val text = bundle.getString(KernelProtocol.KEY_TEXT).orEmpty()
                if (cellId.isNotEmpty() && text.isNotEmpty()) {
                    _events.tryEmit(KernelEvent.Stream(cellId, streamName, text))
                }
            }
            KernelProtocol.MSG_DISPLAY -> {
                val cellId = bundle.getString(KernelProtocol.KEY_CELL_ID).orEmpty()
                val payload = KernelProtocol.decodeRichPayload(
                    bundle.getString(KernelProtocol.KEY_PAYLOAD_JSON)
                )
                if (cellId.isNotEmpty() && payload != null) {
                    _events.tryEmit(KernelEvent.Display(cellId, payload))
                }
            }
            KernelProtocol.MSG_RESULT -> {
                val rawJson = bundle.getString(KernelProtocol.KEY_PAYLOAD_JSON)
                val cellId = bundle.getString(KernelProtocol.KEY_CELL_ID).orEmpty()
                val decoded = KernelProtocol.decodeExecuteResponse(rawJson) ?: KernelExecuteResponse(
                    cellId = cellId,
                    executionCount = 0,
                    ok = false,
                    error = KernelErrorPayload("DecodeError", "Gagal membaca hasil eksekusi kernel.")
                )
                synchronized(stateLock) {
                    activeExecution = null
                    interruptRequested = false
                    if (executionQueue.isNotEmpty()) {
                        dispatchNextLocked()
                    } else {
                        _status.value = KernelStatus.IDLE
                    }
                }
                _events.tryEmit(KernelEvent.ExecuteFinished(decoded))
            }
            KernelProtocol.MSG_ERROR -> {
                val cellId = bundle.getString(KernelProtocol.KEY_CELL_ID).orEmpty()
                val errText = bundle.getString(KernelProtocol.KEY_ERROR) ?: "Kernel execution failure"
                synchronized(stateLock) {
                    activeExecution = null
                    interruptRequested = false
                    _lastError.value = errText
                    if (executionQueue.isNotEmpty()) {
                        dispatchNextLocked()
                    } else {
                        _status.value = KernelStatus.IDLE
                    }
                }
                _events.tryEmit(
                    KernelEvent.ExecuteFinished(
                        KernelExecuteResponse(
                            cellId = cellId,
                            executionCount = 0,
                            ok = false,
                            error = KernelErrorPayload("KernelServiceError", errText)
                        )
                    )
                )
            }
            KernelProtocol.MSG_STATUS -> {
                val nextStatus = KernelStatus.fromName(bundle.getString(KernelProtocol.KEY_STATUS))
                val msgText = bundle.getString(KernelProtocol.KEY_MESSAGE)
                if (nextStatus != null) {
                    synchronized(stateLock) {
                        if (activeExecution == null || nextStatus == KernelStatus.DEAD) {
                            _status.value = nextStatus
                        }
                        if (!msgText.isNullOrBlank()) {
                            _lastError.value = msgText
                        }
                    }
                }
            }
            KernelProtocol.MSG_RESET_RESULT -> {
                val ok = bundle.getBoolean(KernelProtocol.KEY_OK, false)
                synchronized(stateLock) {
                    _status.value = if (ok) KernelStatus.IDLE else KernelStatus.DEAD
                }
                _events.tryEmit(KernelEvent.KernelReset(ok))
            }
            KernelProtocol.MSG_IDLE_SHUTDOWN -> {
                val msgText = bundle.getString(KernelProtocol.KEY_MESSAGE)
                    ?: "Kernel ditidurkan karena idle di latar belakang; jalankan ulang sel."
                synchronized(stateLock) {
                    expectedShutdown = true
                }
                _events.tryEmit(KernelEvent.KernelSleptForIdle(msgText))
                unbind()
            }
            KernelProtocol.MSG_ASSIST_RESULT -> {
                val decoded = KernelProtocol.decodeAssistResponse(
                    bundle.getString(KernelProtocol.KEY_PAYLOAD_JSON)
                )
                if (decoded != null) {
                    _assistResults.tryEmit(decoded)
                }
            }
        }
    }

    private class ReplyHandler(
        private val onMessage: (Message) -> Unit
    ) : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            onMessage(msg)
        }
    }

    companion object {
        private const val TAG = "KernelClient"
    }
}
