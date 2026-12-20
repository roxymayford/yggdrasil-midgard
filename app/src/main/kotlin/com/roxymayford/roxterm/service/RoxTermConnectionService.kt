package com.roxymayford.roxterm.service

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
import android.os.IBinder
import android.os.PowerManager
import com.roxymayford.roxterm.R
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.TunnelStatus
import com.roxymayford.roxterm.ui.MainActivity
import com.roxymayford.roxterm.ui.navigation.AppDependencies
import com.roxymayford.roxterm.widget.RatatoskrWidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground Service persisten ala Termux (`specialUse`) yang otomatis aktif selama koneksi SSH
 * berlangsung: mempertahankan sesi SSH, heartbeat 20 detik, tunnel port forwarding, `WifiLock` otomatis,
 * serta `Partial WakeLock` yang dapat di-toggle dari notifikasi. Hanya berhenti jika user menekan Exit/Disconnect.
 */
class RoxTermConnectionService : Service() {

    private lateinit var deps: AppDependencies
    private var serviceScope: CoroutineScope? = null
    private var stateObserverJob: Job? = null
    private var heartbeatJob: Job? = null
    private var widgetCycleTickCount: Int = 0

    override fun onCreate() {
        super.onCreate()
        deps = AppDependencies.getInstance(applicationContext)
        deps.ensureCoreObserversStarted()
        ensureNotificationChannel()
        serviceScope = CoroutineScope(SupervisorJob() + deps.dispatchers.io)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_EXIT,
            ACTION_DISCONNECT -> {
                SafeLogger.i(TAG, "Exit/disconnect requested from persistent notification")
                deps.powerLockController.setSessionActive(false)
                deps.disconnectNow()
                stopServiceCleanly(startId)
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                SafeLogger.i(TAG, "Persistent SSH service stop requested")
                deps.powerLockController.setSessionActive(false)
                stopServiceCleanly(startId)
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_WAKELOCK -> {
                startForegroundWithNotification()
                val enabled = deps.powerLockController.toggleWakeLock()
                SafeLogger.i(TAG, "WakeLock toggled from notification enabled=$enabled")
                ensureBackgroundWorkersRunning()
                _isRunning.value = true
                refreshNotificationNow()
                return START_STICKY
            }
            else -> {
                startForegroundWithNotification()
                if (intent == null && !deps.shouldPersistSession()) {
                    SafeLogger.i(TAG, "Sticky restart skipped because user previously exited session")
                    stopServiceCleanly(startId)
                    return START_NOT_STICKY
                }
                ensureBackgroundWorkersRunning()
                _isRunning.value = true
                SafeLogger.i(
                    TAG,
                    "Persistent specialUse foreground service started (heartbeat=${HEARTBEAT_INTERVAL_MS}ms)"
                )
                if (intent == null) {
                    serviceScope?.launch {
                        deps.autoReconnectSavedProfileIfNeeded()
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        SafeLogger.i(TAG, "App swiped from Recents; keeping persistent SSH service running")
        super.onTaskRemoved(rootIntent)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        SafeLogger.w(TAG, "Unexpected FGS timeout reached (fgsType=$fgsType); stopping gracefully")
        deps.powerLockController.setSessionActive(false)
        stopServiceCleanly(startId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        stateObserverJob?.cancel()
        stateObserverJob = null
        serviceScope?.cancel()
        serviceScope = null
        deps.powerLockController.releaseAll()
        _isRunning.value = false
        SafeLogger.i(TAG, "Persistent foreground service destroyed")
        super.onDestroy()
    }

    private fun startForegroundWithNotification() {
        val initialState = resolveDisplayState(
            repoState = deps.sshRepository.connectionState.value,
            machineState = deps.connectionStateMachine.state.value
        )
        val activeTunnels = deps.portForwardManager.tunnels.value.count { it.status == TunnelStatus.ACTIVE }
        val wakeLockEnabled = deps.powerLockController.isWakeLockEnabled.value
        val notification = buildNotification(
            state = initialState,
            activeTunnelCount = activeTunnels,
            wakeLockEnabled = wakeLockEnabled
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureBackgroundWorkersRunning() {
        val scope = serviceScope ?: return
        if (stateObserverJob?.isActive != true) {
            stateObserverJob = scope.launch {
                combine(
                    deps.sshRepository.connectionState,
                    deps.connectionStateMachine.state,
                    deps.portForwardManager.tunnels,
                    deps.powerLockController.isWakeLockEnabled
                ) { repoState, machineState, tunnels, wakeLockEnabled ->
                    val effectiveState = resolveDisplayState(repoState = repoState, machineState = machineState)
                    val activeTunnels = tunnels.count { it.status == TunnelStatus.ACTIVE }
                    Triple(effectiveState, activeTunnels, wakeLockEnabled)
                }.collect { (effectiveState, activeTunnels, wakeLockEnabled) ->
                    val sessionAlive = effectiveState is ConnectionState.Connected ||
                        effectiveState is ConnectionState.Connecting ||
                        effectiveState is ConnectionState.Reconnecting
                    deps.powerLockController.setSessionActive(sessionAlive)
                    updateNotification(
                        state = effectiveState,
                        activeTunnelCount = activeTunnels,
                        wakeLockEnabled = wakeLockEnabled
                    )
                }
            }
        }
        if (heartbeatJob?.isActive != true) {
            heartbeatJob = scope.launch {
                while (isActive) {
                    delay(HEARTBEAT_INTERVAL_MS)
                    performHeartbeatCheck()
                }
            }
        }
    }

    private suspend fun performHeartbeatCheck() {
        try {
            deps.butlerReminderScheduler.checkAndNotifyDueOnly()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLogger.w(TAG, "Butler reminder heartbeat check failed", e)
        }
        widgetCycleTickCount = (widgetCycleTickCount + 1) % 3
        if (widgetCycleTickCount == 0 && RatatoskrWidgetUpdater.hasActiveWidgets(this)) {
            val isScreenInteractive = getSystemService(PowerManager::class.java)?.isInteractive ?: false
            if (isScreenInteractive) {
                deps.pushRatatoskrWidgetUpdateIfActive(forceUpdate = false)
            }
        }
        val currentState = deps.sshRepository.connectionState.value
        if (currentState !is ConnectionState.Connected) {
            return
        }
        try {
            when (val result = deps.sshRepository.execCommand("true", timeoutSeconds = HEARTBEAT_TIMEOUT_SECONDS)) {
                is SshResult.Success -> {
                    SafeLogger.d(TAG, "Background keepalive heartbeat OK")
                    deps.portForwardManager.ensureHealthy()
                    try {
                        deps.butlerAgentOrchestrator.pollTrackedAgentsIfNeeded()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        SafeLogger.w(TAG, "Butler agent heartbeat poll failed", e)
                    }
                }
                is SshResult.Failure -> {
                    SafeLogger.w(TAG, "Background keepalive heartbeat failed: ${result.message}")
                    deps.connectionStateMachine.onConnectionLost(result.message)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLogger.w(TAG, "Background keepalive heartbeat threw unexpected exception", e)
            deps.connectionStateMachine.onConnectionLost(e.message)
        }
    }

    private fun refreshNotificationNow() {
        val state = resolveDisplayState(
            repoState = deps.sshRepository.connectionState.value,
            machineState = deps.connectionStateMachine.state.value
        )
        val activeTunnels = deps.portForwardManager.tunnels.value.count { it.status == TunnelStatus.ACTIVE }
        val wakeLockEnabled = deps.powerLockController.isWakeLockEnabled.value
        updateNotification(state, activeTunnels, wakeLockEnabled)
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) {
            return
        }
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_keepalive_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_keepalive_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(
        state: ConnectionState,
        activeTunnelCount: Int,
        wakeLockEnabled: Boolean
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.notify(NOTIFICATION_ID, buildNotification(state, activeTunnelCount, wakeLockEnabled))
        } catch (e: SecurityException) {
            SafeLogger.w(TAG, "Notification permission unavailable while updating status", e)
        }
    }

    private fun buildNotification(
        state: ConnectionState,
        activeTunnelCount: Int,
        wakeLockEnabled: Boolean
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val wakeLockIntent = Intent(this, RoxTermConnectionService::class.java).apply {
            action = ACTION_TOGGLE_WAKELOCK
        }
        val wakeLockPendingIntent = PendingIntent.getService(
            this,
            REQUEST_TOGGLE_WAKELOCK,
            wakeLockIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val wakeLockLabel = getString(
            if (wakeLockEnabled) {
                R.string.notification_action_release_wakelock
            } else {
                R.string.notification_action_acquire_wakelock
            }
        )
        val wakeLockAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_stat_roxterm),
            wakeLockLabel,
            wakeLockPendingIntent
        ).build()

        val exitIntent = Intent(this, RoxTermConnectionService::class.java).apply {
            action = ACTION_EXIT
        }
        val exitPendingIntent = PendingIntent.getService(
            this,
            REQUEST_DISCONNECT,
            exitIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val exitAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_stat_roxterm),
            getString(R.string.notification_action_exit),
            exitPendingIntent
        ).build()

        val title = when (state) {
            is ConnectionState.Connected -> getString(R.string.notification_title_connected, state.hostLabel)
            is ConnectionState.Reconnecting -> getString(R.string.notification_title_reconnecting)
            else -> getString(R.string.notification_keepalive_title)
        }
        val bodyText = if (state is ConnectionState.Connected) {
            val wakeStateLabel = if (wakeLockEnabled) "ON" else "OFF"
            getString(R.string.notification_subtext_connected, activeTunnelCount, wakeStateLabel)
        } else {
            formatStatusText(state)
        }

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_roxterm)
            .setContentTitle(title)
            .setContentText(bodyText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(openPendingIntent)
            .addAction(wakeLockAction)
            .addAction(exitAction)
            .build()
    }

    private fun resolveDisplayState(
        repoState: ConnectionState,
        machineState: ConnectionState
    ): ConnectionState {
        return when {
            repoState is ConnectionState.Connected -> repoState
            machineState !is ConnectionState.Disconnected -> machineState
            else -> repoState
        }
    }

    private fun formatStatusText(state: ConnectionState): String {
        return when (state) {
            is ConnectionState.Connected -> {
                getString(R.string.notification_status_connected, state.hostLabel)
            }
            is ConnectionState.Connecting -> {
                getString(R.string.notification_status_connecting, state.hostLabel)
            }
            is ConnectionState.Reconnecting -> {
                getString(R.string.notification_status_reconnecting, state.hostLabel, state.attempt)
            }
            is ConnectionState.AwaitingHostKeyTrust -> {
                getString(R.string.notification_status_awaiting_trust)
            }
            is ConnectionState.HostKeyMismatch -> {
                getString(R.string.notification_status_mismatch)
            }
            is ConnectionState.Failed -> {
                getString(R.string.notification_status_failed, state.reason)
            }
            ConnectionState.Disconnected -> {
                getString(R.string.notification_status_disconnected)
            }
        }
    }

    private fun stopServiceCleanly(startId: Int? = null) {
        heartbeatJob?.cancel()
        stateObserverJob?.cancel()
        deps.powerLockController.releaseAll()
        _isRunning.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (startId != null) {
            stopSelf(startId)
        } else {
            stopSelf()
        }
    }

    companion object {
        private const val TAG = "RoxTermConnectionService"

        const val CHANNEL_ID = "roxterm_ssh_keepalive"
        const val NOTIFICATION_ID = 7001

        const val ACTION_START = "com.roxymayford.roxterm.service.action.START"
        const val ACTION_STOP = "com.roxymayford.roxterm.service.action.STOP"
        const val ACTION_DISCONNECT = "com.roxymayford.roxterm.service.action.DISCONNECT"
        const val ACTION_EXIT = "com.roxymayford.roxterm.service.action.EXIT"
        const val ACTION_TOGGLE_WAKELOCK = "com.roxymayford.roxterm.service.action.TOGGLE_WAKELOCK"

        const val HEARTBEAT_INTERVAL_MS = 20_000L
        const val HEARTBEAT_TIMEOUT_SECONDS = 5L
        const val GRAPHICS_RENDERING_ENABLED = false

        private const val REQUEST_OPEN_APP = 101
        private const val REQUEST_DISCONNECT = 102
        private const val REQUEST_TOGGLE_WAKELOCK = 103

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        /**
         * Memeriksa apakah izin notifikasi runtime (`POST_NOTIFICATIONS` pada Android 13+) sudah diberikan.
         */
        fun hasNotificationPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                return true
            }
            return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }

        /**
         * Memulai [RoxTermConnectionService] sebagai Foreground Service persisten (`specialUse`).
         * Tetap dijalankan meski izin notifikasi belum diberikan agar sesi SSH tidak dihentikan OS.
         */
        fun startService(context: Context): Boolean {
            if (!hasNotificationPermission(context)) {
                SafeLogger.w(
                    TAG,
                    "Starting persistent FGS without POST_NOTIFICATIONS; notification hidden until granted"
                )
            }
            val intent = Intent(context, RoxTermConnectionService::class.java).apply {
                action = ACTION_START
            }
            return try {
                context.startForegroundService(intent)
                true
            } catch (e: IllegalStateException) {
                SafeLogger.w(TAG, "Deferred starting persistent service due to background restriction", e)
                false
            } catch (e: SecurityException) {
                SafeLogger.w(TAG, "SecurityException starting persistent service", e)
                false
            }
        }

        /**
         * Alias kompatibilitas untuk memulai layanan persisten latar belakang.
         */
        fun startIfPermitted(context: Context): Boolean = startService(context)

        /**
         * Menghentikan [RoxTermConnectionService] yang sedang berjalan tanpa memutus socket SSH secara paksa.
         */
        fun stop(context: Context) {
            val intent = Intent(context, RoxTermConnectionService::class.java).apply {
                action = ACTION_STOP
            }
            context.stopService(intent)
        }
    }
}
