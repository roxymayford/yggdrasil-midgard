package com.roxymayford.roxterm.midgard.kernel

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.roxymayford.roxterm.R
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Service kernel Python offline Midgard yang berjalan pada proses terpisah `:midgard_kernel`.
 * Tidak boleh mengakses graf dependensi tunggal proses utama agar koneksi SSH dan database
 * tidak terduplikasi maupun terdampak crash/OOM di runtime Python.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MidgardKernelService : Service() {

    private val execScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default.limitedParallelism(1)
    )
    private val controlScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pythonMutex = Mutex()
    private val stateLock = Any()

    private val incomingMessenger = Messenger(IncomingHandler(::handleClientMessage))

    private var plotDirPath: String? = null
    private var dataDirPath: String? = null
    private var mplConfigDirPath: String? = null
    private var kernelInitialized: Boolean = false
    private var activeCellId: String? = null
    private var activeExecutionDone: CompletableDeferred<Unit>? = null
    private var latestReplyTo: Messenger? = null
    private var isAppBackground: Boolean = false
    private var isForegroundPromoted: Boolean = false
    private var explicitShutdownRequested: Boolean = false
    private var idleShutdownJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PROMOTE_FGS -> {
                startForegroundWithNotification()
                val executing = synchronized(stateLock) {
                    val done = activeExecutionDone
                    done != null && !done.isCompleted && !explicitShutdownRequested
                }
                if (!executing) {
                    demoteForeground()
                    stopSelf(startId)
                }
            }
            ACTION_STOP_CELL -> {
                SafeLogger.i(TAG, "Stop requested from Midgard foreground notification")
                val replyTarget = synchronized(stateLock) { latestReplyTo }
                runInterruptAsync(replyTarget)
                val promoted = synchronized(stateLock) { isForegroundPromoted }
                if (!promoted) {
                    stopSelf(startId)
                }
            }
            ACTION_FORCE_SHUTDOWN -> {
                performHardShutdown(notifyIdleReason = null)
                stopSelf(startId)
            }
            else -> {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder {
        return incomingMessenger.binder
    }

    override fun onDestroy() {
        idleShutdownJob?.cancel()
        idleShutdownJob = null
        demoteForeground()
        controlScope.cancel()
        execScope.cancel()
        super.onDestroy()
    }

    private fun handleClientMessage(msg: Message) {
        msg.replyTo?.let { reply ->
            synchronized(stateLock) {
                latestReplyTo = reply
            }
        }
        when (msg.what) {
            KernelProtocol.MSG_INIT -> {
                val data = msg.data
                val plotDir = data.getString(KernelProtocol.KEY_PLOT_DIR)
                val dataDir = data.getString(KernelProtocol.KEY_DATA_DIR)
                val mplDir = data.getString(KernelProtocol.KEY_MPL_CONFIG_DIR)
                runInitAsync(
                    replyTo = msg.replyTo,
                    plotDir = plotDir,
                    dataDir = dataDir,
                    mplConfigDir = mplDir
                )
            }
            KernelProtocol.MSG_PROBE -> {
                runRuntimeProbeAsync(msg.replyTo)
            }
            KernelProtocol.MSG_EXECUTE -> {
                val data = msg.data
                val cellId = data.getString(KernelProtocol.KEY_CELL_ID).orEmpty()
                val code = data.getString(KernelProtocol.KEY_CODE).orEmpty()
                runExecuteAsync(cellId = cellId, code = code, replyTo = msg.replyTo)
            }
            KernelProtocol.MSG_INTERRUPT -> {
                runInterruptAsync(msg.replyTo)
            }
            KernelProtocol.MSG_RESET -> {
                runResetAsync(msg.replyTo)
            }
            KernelProtocol.MSG_SHUTDOWN -> {
                SafeLogger.i(TAG, "Shutdown requested for :midgard_kernel")
                performHardShutdown(notifyIdleReason = null)
            }
            KernelProtocol.MSG_APP_STATE -> {
                val nextBackground = msg.data.getBoolean(KernelProtocol.KEY_IS_BACKGROUND, false)
                synchronized(stateLock) {
                    isAppBackground = nextBackground
                }
                reconcileForegroundAndIdleTimers()
            }
            KernelProtocol.MSG_ASSIST -> {
                val data = msg.data
                val requestId = data.getInt(KernelProtocol.KEY_REQUEST_ID, 0)
                val code = data.getString(KernelProtocol.KEY_CODE).orEmpty()
                val cursor = data.getInt(KernelProtocol.KEY_CURSOR, code.length)
                runCodeAssistAsync(
                    requestId = requestId,
                    code = code,
                    cursor = cursor,
                    replyTo = msg.replyTo
                )
            }
            else -> {
                SafeLogger.w(TAG, "Ignoring unknown IPC message what=${msg.what}")
            }
        }
    }

    private fun runInitAsync(
        replyTo: Messenger?,
        plotDir: String?,
        dataDir: String?,
        mplConfigDir: String?
    ) {
        synchronized(stateLock) {
            if (!plotDir.isNullOrBlank()) plotDirPath = plotDir
            if (!dataDir.isNullOrBlank()) dataDirPath = dataDir
            if (!mplConfigDir.isNullOrBlank()) mplConfigDirPath = mplConfigDir
        }
        execScope.launch {
            sendStatus(replyTo, KernelStatus.STARTING, "Menginisialisasi runtime Python...")
            try {
                pythonMutex.withLock {
                    ensureKernelStartedAndInitialized()
                }
                sendStatus(replyTo, KernelStatus.IDLE, null)
                reconcileForegroundAndIdleTimers()
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                SafeLogger.e(TAG, "Failed initializing Midgard Python kernel", ex)
                sendStatus(
                    replyTo,
                    KernelStatus.DEAD,
                    "Gagal memulai kernel Python: ${ex.message ?: ex.javaClass.simpleName}"
                )
            }
        }
    }

    private fun runRuntimeProbeAsync(replyTo: Messenger?) {
        execScope.launch {
            val resultBundle = Bundle()
            try {
                val jsonPayload = pythonMutex.withLock {
                    ensurePythonStarted()
                    Python.getInstance()
                        .getModule(PROBE_MODULE)
                        .callAttr(PROBE_FUNCTION)
                        ?.toString()
                        .orEmpty()
                }
                resultBundle.putString(KernelProtocol.KEY_PAYLOAD_JSON, jsonPayload)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                SafeLogger.e(TAG, "Failed to probe Python runtime in :midgard_kernel", ex)
                resultBundle.putString(
                    KernelProtocol.KEY_ERROR,
                    "${ex.javaClass.simpleName}: ${ex.message ?: "Python runtime probe failed"}"
                )
            }

            replyTo?.let { target ->
                val reply = Message.obtain(null, KernelProtocol.MSG_PROBE_RESULT).apply {
                    data = resultBundle
                }
                sendSafely(target, reply)
            }
        }
    }

    private fun runExecuteAsync(cellId: String, code: String, replyTo: Messenger?) {
        val doneSignal = CompletableDeferred<Unit>()
        synchronized(stateLock) {
            activeCellId = cellId
            activeExecutionDone = doneSignal
            idleShutdownJob?.cancel()
            idleShutdownJob = null
        }

        execScope.launch {
            sendStatus(replyTo, KernelStatus.BUSY, null)
            reconcileForegroundAndIdleTimers()
            val resultBundle = Bundle().apply {
                putString(KernelProtocol.KEY_CELL_ID, cellId)
            }
            var responseWhat = KernelProtocol.MSG_RESULT
            try {
                val emitter = KernelEventEmitter(cellId = cellId, replyTo = replyTo)
                val responseJson = pythonMutex.withLock {
                    ensureKernelStartedAndInitialized()
                    Python.getInstance()
                        .getModule(KERNEL_MODULE)
                        .callAttr(KERNEL_RUN_CELL_FN, cellId, code, emitter)
                        ?.toString()
                        .orEmpty()
                }
                resultBundle.putString(KernelProtocol.KEY_PAYLOAD_JSON, responseJson)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                SafeLogger.e(TAG, "Unhandled error executing cell $cellId", ex)
                responseWhat = KernelProtocol.MSG_ERROR
                resultBundle.putString(
                    KernelProtocol.KEY_ERROR,
                    "${ex.javaClass.simpleName}: ${ex.message ?: "Kernel execution error"}"
                )
            } finally {
                synchronized(stateLock) {
                    if (activeExecutionDone === doneSignal) {
                        activeCellId = null
                        activeExecutionDone = null
                    }
                }
                doneSignal.complete(Unit)
                reconcileForegroundAndIdleTimers()
            }

            replyTo?.let { target ->
                val reply = Message.obtain(null, responseWhat).apply {
                    data = resultBundle
                }
                sendSafely(target, reply)
            }
            sendStatus(replyTo, KernelStatus.IDLE, null)
        }
    }

    private fun runCodeAssistAsync(
        requestId: Int,
        code: String,
        cursor: Int,
        replyTo: Messenger?
    ) {
        val target = replyTo ?: return
        controlScope.launch {
            val emptyJson = KernelProtocol.encodeAssistResponse(
                KernelAssistResponse(requestId = requestId)
            )
            val initialized = synchronized(stateLock) { kernelInitialized && !explicitShutdownRequested }
            val payloadJson = if (!initialized || !Python.isStarted() || pythonMutex.isLocked) {
                emptyJson
            } else if (pythonMutex.tryLock()) {
                try {
                    runCatching {
                        Python.getInstance()
                            .getModule(KERNEL_MODULE)
                            .callAttr(KERNEL_ASSIST_FN, code, cursor, requestId)
                            ?.toString()
                            .orEmpty()
                            .ifBlank { emptyJson }
                    }.getOrElse { emptyJson }
                } finally {
                    pythonMutex.unlock()
                }
            } else {
                emptyJson
            }

            val reply = Message.obtain(null, KernelProtocol.MSG_ASSIST_RESULT).apply {
                data = Bundle().apply {
                    putString(KernelProtocol.KEY_PAYLOAD_JSON, payloadJson)
                }
            }
            sendSafely(target, reply)
        }
    }

    private fun runInterruptAsync(replyTo: Messenger?) {
        controlScope.launch {
            val doneSignal = synchronized(stateLock) { activeExecutionDone }
            if (doneSignal == null || doneSignal.isCompleted) {
                sendStatus(replyTo, KernelStatus.IDLE, null)
                reconcileForegroundAndIdleTimers()
                return@launch
            }

            runCatching {
                if (Python.isStarted()) {
                    Python.getInstance()
                        .getModule(KERNEL_MODULE)
                        .callAttr(KERNEL_INTERRUPT_FN)
                }
            }.onFailure { err ->
                SafeLogger.w(TAG, "Async interrupt call raised error", err)
            }

            val finishedGracefully = withTimeoutOrNull(INTERRUPT_GRACE_MS) {
                doneSignal.await()
            } != null

            if (!finishedGracefully) {
                SafeLogger.w(TAG, "Kernel did not stop within ${INTERRUPT_GRACE_MS}ms; killing :midgard_kernel")
                demoteForeground()
                sendStatus(
                    replyTo,
                    KernelStatus.DEAD,
                    "Eksekusi dihentikan paksa; proses :midgard_kernel dimatikan untuk memulihkan sistem."
                )
                stopSelf()
                Process.killProcess(Process.myPid())
            }
        }
    }

    private fun runResetAsync(replyTo: Messenger?) {
        val hasActive = synchronized(stateLock) {
            val done = activeExecutionDone
            done != null && !done.isCompleted
        }
        if (hasActive) {
            runInterruptAsync(replyTo)
            return
        }

        execScope.launch {
            sendStatus(replyTo, KernelStatus.STARTING, "Mereset namespace kernel...")
            var ok = false
            try {
                pythonMutex.withLock {
                    if (Python.isStarted()) {
                        Python.getInstance()
                            .getModule(KERNEL_MODULE)
                            .callAttr(KERNEL_RESET_FN)
                    }
                    ensureKernelStartedAndInitialized()
                    ok = true
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                SafeLogger.e(TAG, "Failed resetting Python namespace", ex)
            }

            replyTo?.let { target ->
                val reply = Message.obtain(null, KernelProtocol.MSG_RESET_RESULT).apply {
                    data = Bundle().apply {
                        putBoolean(KernelProtocol.KEY_OK, ok)
                    }
                }
                sendSafely(target, reply)
            }
            sendStatus(replyTo, if (ok) KernelStatus.IDLE else KernelStatus.DEAD, null)
            reconcileForegroundAndIdleTimers()
        }
    }

    private fun reconcileForegroundAndIdleTimers() {
        val (bg, executing, initialized, promoted, shutdown) = synchronized(stateLock) {
            val isExec = activeExecutionDone?.let { !it.isCompleted } == true
            ServiceLifecycleSnapshot(
                isAppBackground = isAppBackground,
                isExecutingCell = isExec,
                isKernelInitialized = kernelInitialized,
                isForegroundPromoted = isForegroundPromoted,
                explicitShutdown = explicitShutdownRequested
            )
        }
        if (shutdown) return

        val shouldPromote = MidgardLifecyclePolicy.shouldPromoteForeground(
            isAppBackground = bg,
            isExecutingCell = executing
        )
        if (shouldPromote) {
            synchronized(stateLock) {
                idleShutdownJob?.cancel()
                idleShutdownJob = null
            }
            if (!promoted) {
                try {
                    startForegroundWithNotification()
                } catch (ex: Exception) {
                    SafeLogger.w(TAG, "Unable to promote :midgard_kernel to FGS from background", ex)
                }
            } else {
                refreshNotificationIfPermitted()
            }
        } else if (promoted) {
            demoteForeground()
            stopSelf()
        }

        val shouldScheduleIdle = MidgardLifecyclePolicy.shouldScheduleIdleShutdown(
            isAppBackground = bg,
            isExecutingCell = executing,
            isKernelInitialized = initialized
        )
        synchronized(stateLock) {
            if (shouldScheduleIdle) {
                if (idleShutdownJob?.isActive != true) {
                    idleShutdownJob = controlScope.launch {
                        delay(MidgardLifecyclePolicy.IDLE_SHUTDOWN_TIMEOUT_MS)
                        performHardShutdown(
                            notifyIdleReason = "Kernel ditidurkan setelah 10 menit idle di latar belakang, jalankan ulang sel."
                        )
                    }
                }
            } else {
                idleShutdownJob?.cancel()
                idleShutdownJob = null
            }
        }
    }

    private fun performHardShutdown(notifyIdleReason: String?) {
        val replyTarget = synchronized(stateLock) {
            explicitShutdownRequested = true
            idleShutdownJob?.cancel()
            idleShutdownJob = null
            latestReplyTo
        }
        demoteForeground()
        if (notifyIdleReason != null && replyTarget != null) {
            val msg = Message.obtain(null, KernelProtocol.MSG_IDLE_SHUTDOWN).apply {
                data = Bundle().apply {
                    putString(KernelProtocol.KEY_MESSAGE, notifyIdleReason)
                }
            }
            sendSafely(replyTarget, msg)
        }
        stopSelf()
        controlScope.launch {
            delay(SHUTDOWN_PROCESS_EXIT_DELAY_MS)
            Process.killProcess(Process.myPid())
        }
    }

    private fun startForegroundWithNotification() {
        ensureNotificationChannel()
        val notification = buildRunningNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        synchronized(stateLock) {
            isForegroundPromoted = true
        }
    }

    private fun demoteForeground() {
        val wasPromoted = synchronized(stateLock) {
            val cur = isForegroundPromoted
            isForegroundPromoted = false
            cur
        }
        if (wasPromoted) {
            runCatching {
                stopForeground(STOP_FOREGROUND_REMOVE)
            }.onFailure { err ->
                SafeLogger.w(TAG, "Error stopping Midgard FGS notification", err)
            }
        }
    }

    private fun refreshNotificationIfPermitted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            manager.notify(NOTIFICATION_ID, buildRunningNotification())
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) {
            return
        }
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_midgard_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_midgard_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildRunningNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_MIDGARD,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPendingIntent = PendingIntent.getService(
            this,
            REQUEST_STOP_CELL,
            stopCellIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_stat_roxterm),
            getString(R.string.notification_action_midgard_stop),
            stopPendingIntent
        ).build()

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_roxterm)
            .setContentTitle(getString(R.string.notification_midgard_running_title))
            .setContentText(getString(R.string.notification_midgard_running_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(openPendingIntent)
            .addAction(stopAction)
            .build()
    }

    private fun ensurePythonStarted() {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(applicationContext))
        }
    }

    private fun ensureKernelStartedAndInitialized() {
        ensurePythonStarted()
        val (plotDir, dataDir, mplDir, alreadyInit) = synchronized(stateLock) {
            KernelDirs(
                plotDir = plotDirPath ?: File(cacheDir, "midgard/plots").absolutePath,
                dataDir = dataDirPath ?: File(filesDir, "midgard/data").absolutePath,
                mplDir = mplConfigDirPath ?: File(filesDir, "midgard/mplconfig").absolutePath,
                initialized = kernelInitialized
            )
        }
        if (!alreadyInit) {
            Python.getInstance()
                .getModule(KERNEL_MODULE)
                .callAttr(KERNEL_INIT_FN, plotDir, dataDir, mplDir, true)
            synchronized(stateLock) {
                kernelInitialized = true
            }
        }
    }

    private fun sendStatus(replyTo: Messenger?, status: KernelStatus, message: String?) {
        val target = replyTo ?: return
        val msg = Message.obtain(null, KernelProtocol.MSG_STATUS).apply {
            data = Bundle().apply {
                putString(KernelProtocol.KEY_STATUS, status.name)
                if (message != null) {
                    putString(KernelProtocol.KEY_MESSAGE, message)
                }
            }
        }
        sendSafely(target, msg)
    }

    private fun sendSafely(target: Messenger, msg: Message) {
        try {
            target.send(msg)
        } catch (re: RemoteException) {
            SafeLogger.w(TAG, "Client reply Messenger unavailable", re)
        }
    }

    private data class KernelDirs(
        val plotDir: String,
        val dataDir: String,
        val mplDir: String,
        val initialized: Boolean
    )

    private data class ServiceLifecycleSnapshot(
        val isAppBackground: Boolean,
        val isExecutingCell: Boolean,
        val isKernelInitialized: Boolean,
        val isForegroundPromoted: Boolean,
        val explicitShutdown: Boolean
    )

    private class IncomingHandler(
        private val onMessage: (Message) -> Unit
    ) : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            onMessage(msg)
        }
    }

    companion object {
        private const val TAG = "MidgardKernelService"
        private const val CHANNEL_ID = "midgard_kernel_exec"
        private const val NOTIFICATION_ID = 4102
        private const val REQUEST_OPEN_MIDGARD = 4103
        private const val REQUEST_STOP_CELL = 4104

        private const val ACTION_PROMOTE_FGS = "com.roxymayford.roxterm.midgard.ACTION_PROMOTE_FGS"
        private const val ACTION_STOP_CELL = "com.roxymayford.roxterm.midgard.ACTION_STOP_CELL"
        private const val ACTION_FORCE_SHUTDOWN = "com.roxymayford.roxterm.midgard.ACTION_FORCE_SHUTDOWN"

        private const val PROBE_MODULE = "midgard_kernel.probe"
        private const val PROBE_FUNCTION = "collect_runtime_info"
        private const val KERNEL_MODULE = "midgard_kernel.kernel"
        private const val KERNEL_INIT_FN = "init"
        private const val KERNEL_RUN_CELL_FN = "run_cell"
        private const val KERNEL_INTERRUPT_FN = "interrupt_execution"
        private const val KERNEL_RESET_FN = "reset"
        private const val KERNEL_ASSIST_FN = "assist"
        private const val INTERRUPT_GRACE_MS = 3_000L
        private const val SHUTDOWN_PROCESS_EXIT_DELAY_MS = 120L

        fun promoteFgsIntent(context: Context): Intent {
            return Intent(context.applicationContext, MidgardKernelService::class.java).apply {
                action = ACTION_PROMOTE_FGS
            }
        }

        fun stopCellIntent(context: Context): Intent {
            return Intent(context.applicationContext, MidgardKernelService::class.java).apply {
                action = ACTION_STOP_CELL
            }
        }
    }
}
