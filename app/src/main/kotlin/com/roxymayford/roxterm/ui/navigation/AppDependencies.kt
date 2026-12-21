package com.roxymayford.roxterm.ui.navigation

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.audio.ConnectionSoundPolicy
import com.roxymayford.roxterm.audio.BossBgmPlayer
import com.roxymayford.roxterm.audio.MediaPlayerBossBgmPlayer
import com.roxymayford.roxterm.audio.RoxSoundController
import com.roxymayford.roxterm.audio.SfxPlayer
import com.roxymayford.roxterm.audio.SoundPoolSfxPlayer
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.power.DevicePowerMonitor
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.data.export.DownloadManager
import com.roxymayford.roxterm.data.export.DownloadQueueProcessor
import com.roxymayford.roxterm.data.export.ExportLruCache
import com.roxymayford.roxterm.data.export.FileSaver
import com.roxymayford.roxterm.data.export.HomeDirectoryBrowser
import com.roxymayford.roxterm.data.export.OutboxBrowser
import com.roxymayford.roxterm.data.export.PreviewService
import com.roxymayford.roxterm.data.export.RecursiveFolderCollector
import com.roxymayford.roxterm.data.export.ServerExportHashClient
import com.roxymayford.roxterm.data.export.ServerExportScriptManager
import com.roxymayford.roxterm.data.export.SingleDownloadRunner
import com.roxymayford.roxterm.data.git.GitClientImpl
import com.roxymayford.roxterm.data.local.ButlerServerSyncClient
import com.roxymayford.roxterm.data.local.ButlerTodoDataStore
import com.roxymayford.roxterm.data.local.DownloadQueueDataStore
import com.roxymayford.roxterm.data.local.ExportPreferencesDataStore
import com.roxymayford.roxterm.data.local.RoomButlerRepository
import com.roxymayford.roxterm.data.local.RosterDataStore
import com.roxymayford.roxterm.data.local.room.ButlerDatabase
import com.roxymayford.roxterm.data.local.UploadPreferencesDataStore
import com.roxymayford.roxterm.data.local.UploadQueueDataStore
import com.roxymayford.roxterm.data.local.WorldPreferencesDataStore
import com.roxymayford.roxterm.data.monitor.ServerMonitorScriptManager
import com.roxymayford.roxterm.midgard.kernel.KernelClient
import com.roxymayford.roxterm.midgard.kernel.KernelStatus
import com.roxymayford.roxterm.midgard.kernel.MidgardMemoryGuard
import com.roxymayford.roxterm.midgard.kernel.MidgardMemoryStatus
import com.roxymayford.roxterm.midgard.notebook.DatasetStore
import com.roxymayford.roxterm.midgard.notebook.FileDatasetRepository
import com.roxymayford.roxterm.midgard.notebook.FileNotebookRepository
import com.roxymayford.roxterm.midgard.notebook.NotebookStore
import com.roxymayford.roxterm.ui.gate.GatePreferencesDataStore
import java.io.File
import com.roxymayford.roxterm.data.security.AndroidKeystoreVault
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.data.ssh.ListeningPortScanner
import com.roxymayford.roxterm.data.ssh.NetworkMonitor
import com.roxymayford.roxterm.data.ssh.PortForwardManager
import com.roxymayford.roxterm.data.ssh.SshConnectionManager
import com.roxymayford.roxterm.data.tmux.TmuxClientImpl
import com.roxymayford.roxterm.data.upload.ImagePreprocessor
import com.roxymayford.roxterm.data.upload.InboxRepository
import com.roxymayford.roxterm.data.upload.LocalFileStager
import com.roxymayford.roxterm.data.upload.LocalStagingResult
import com.roxymayford.roxterm.data.upload.ServerInboxClient
import com.roxymayford.roxterm.data.upload.SingleUploadRunner
import com.roxymayford.roxterm.data.upload.TmuxSender
import com.roxymayford.roxterm.data.upload.UploadManager
import com.roxymayford.roxterm.data.upload.UploadQueueProcessor
import com.roxymayford.roxterm.data.upload.VideoInboxExtractor
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ButlerTodoLogic
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.PendingShareBatch
import com.roxymayford.roxterm.domain.model.PendingShareItem
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadSourceKind
import com.roxymayford.roxterm.domain.repository.ButlerRepository
import com.roxymayford.roxterm.domain.repository.GitRepository
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.domain.repository.TmuxRepository
import com.roxymayford.roxterm.domain.repository.VaultRepository
import com.roxymayford.roxterm.service.AndroidSystemLockBackend
import com.roxymayford.roxterm.service.ButlerAgentOrchestrator
import com.roxymayford.roxterm.service.ButlerReminderNotificationHelper
import com.roxymayford.roxterm.service.ButlerReminderScheduler
import com.roxymayford.roxterm.service.PowerLockController
import com.roxymayford.roxterm.service.RoxTermConnectionService
import com.roxymayford.roxterm.ui.world.PlayerNamePolicy
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasLoader
import com.roxymayford.roxterm.widget.RatatoskrWidgetStore
import com.roxymayford.roxterm.widget.RatatoskrWidgetUpdater
import com.roxymayford.roxterm.widget.SharedPreferencesScreenTimeStorage
import com.roxymayford.roxterm.widget.YggScreenTimeTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pengaturan preferensi pengalaman pengguna tingkat aplikasi.
 */
@Immutable
data class RoxUserPreferencesSnapshot(
    val hapticsEnabled: Boolean = true,
    val sfxEnabled: Boolean = true,
    val sfxVolumePercent: Int = RoxSoundController.DEFAULT_VOLUME_PERCENT,
    val wakeLockEnabled: Boolean = false,
    val reducedMotionEnabled: Boolean = false
)

/**
 * Graf dependensi singleton tingkat proses aplikasi agar [com.roxymayford.roxterm.ui.MainActivity],
 * seluruh rute navigasi, dan [com.roxymayford.roxterm.service.RoxTermConnectionService] berbagi satu instans
 * `SSHClient`, vault kunci, state machine, tunnel port forwarding, serta store roster secara aman.
 */
class AppDependencies private constructor(
    val appContext: Context,
    val dispatchers: AppDispatchers = DefaultAppDispatchers
) {

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatchers.io)

    val vaultRepository: VaultRepository = AndroidKeystoreVault(appContext, dispatchers)
    val sshRepository: SshRepository = SshConnectionManager(vaultRepository, dispatchers)
    val tmuxRepository: TmuxRepository = TmuxClientImpl(sshRepository)
    val gitRepository: GitRepository = GitClientImpl(sshRepository, dispatchers)
    val connectionStateMachine: ConnectionStateMachine = ConnectionStateMachine(
        sshRepository = sshRepository,
        scope = appScope,
        dispatchers = dispatchers
    )
    val networkMonitor: NetworkMonitor = NetworkMonitor(appContext, dispatchers)
    val portForwardManager: PortForwardManager = PortForwardManager(
        sshRepository = sshRepository,
        scope = appScope,
        dispatchers = dispatchers
    )
    val listeningPortScanner: ListeningPortScanner = ListeningPortScanner(
        sshRepository = sshRepository,
        dispatchers = dispatchers
    )
    val rosterDataStore: RosterDataStore = RosterDataStore(appContext, dispatchers)
    val gatePreferencesDataStore: GatePreferencesDataStore = GatePreferencesDataStore(appContext, dispatchers)
    val midgardPlotDir: File = File(appContext.cacheDir, "midgard/plots")
    val midgardNotebooksDir: File = File(appContext.filesDir, "midgard/notebooks")
    val midgardDatasetStore: DatasetStore = FileDatasetRepository(
        context = appContext,
        dispatchers = dispatchers
    )
    val midgardNotebookStore: NotebookStore = FileNotebookRepository(
        notebooksDir = midgardNotebooksDir,
        plotDir = midgardPlotDir,
        dispatchers = dispatchers
    )
    val midgardKernelClient: KernelClient = KernelClient(
        context = appContext,
        plotDir = midgardPlotDir,
        dataDir = File(appContext.filesDir, "midgard/data"),
        mplConfigDir = File(appContext.filesDir, "midgard/mplconfig"),
        dispatchers = dispatchers,
        onKernelBecomingActive = { realmExclusivityCoordinator.onMidgardKernelBecomingActive() }
    )
    val realmExclusivityCoordinator: RealmExclusivityCoordinator = RealmExclusivityCoordinator(
        onShutdownMidgard = { midgardKernelClient.shutdownKernel() },
        onDisconnectSsh = { disconnectNow() }
    )
    val activeRealm: StateFlow<ActiveRealm> = realmExclusivityCoordinator.activeRealm
    val butlerTodoDataStore: ButlerTodoDataStore = ButlerTodoDataStore(appContext, dispatchers)
    val worldPreferencesDataStore: WorldPreferencesDataStore = WorldPreferencesDataStore(appContext, dispatchers)
    val devicePowerMonitor: DevicePowerMonitor = DevicePowerMonitor(appContext)
    val uploadPreferencesDataStore: UploadPreferencesDataStore = UploadPreferencesDataStore(appContext, dispatchers)
    val uploadQueueDataStore: UploadQueueDataStore = UploadQueueDataStore(appContext, dispatchers)
    val exportPreferencesDataStore: ExportPreferencesDataStore = ExportPreferencesDataStore(appContext, dispatchers)
    val downloadQueueDataStore: DownloadQueueDataStore = DownloadQueueDataStore(appContext, dispatchers)
    val outboxBrowser: OutboxBrowser = OutboxBrowser(sshRepository, dispatchers)
    val homeDirectoryBrowser: HomeDirectoryBrowser = HomeDirectoryBrowser(sshRepository, dispatchers)
    val exportLruCache: ExportLruCache = ExportLruCache(appContext, dispatchers = dispatchers)
    val serverExportScriptManager: ServerExportScriptManager = ServerExportScriptManager(
        context = appContext,
        sshRepository = sshRepository,
        dispatchers = dispatchers
    )
    val serverMonitorScriptManager: ServerMonitorScriptManager = ServerMonitorScriptManager(
        context = appContext,
        sshRepository = sshRepository,
        dispatchers = dispatchers
    )
    val previewService: PreviewService = PreviewService(
        sshRepository = sshRepository,
        scriptManager = serverExportScriptManager,
        lruCache = exportLruCache,
        dispatchers = dispatchers
    )
    val recursiveFolderCollector: RecursiveFolderCollector = RecursiveFolderCollector(
        sshRepository = sshRepository,
        dispatchers = dispatchers
    )
    val sharedTransferMutex: Mutex = Mutex()
    val serverExportHashClient: ServerExportHashClient = ServerExportHashClient(sshRepository)
    val fileSaver: FileSaver = FileSaver(appContext, dispatchers)
    val singleDownloadRunner: SingleDownloadRunner = SingleDownloadRunner(
        sshRepository = sshRepository,
        fileSaver = fileSaver,
        serverHashClient = serverExportHashClient,
        dispatchers = dispatchers
    )
    val spriteAtlasLoader: SpriteAtlasLoader = SpriteAtlasLoader(dispatchers)
    val localFileStager: LocalFileStager = LocalFileStager(appContext, dispatchers)
    val imagePreprocessor: ImagePreprocessor = ImagePreprocessor(appContext, dispatchers)
    val serverInboxClient: ServerInboxClient = ServerInboxClient(sshRepository)
    val videoInboxExtractor: VideoInboxExtractor = VideoInboxExtractor(sshRepository)
    val tmuxSender: TmuxSender = TmuxSender(tmuxRepository)
    val singleUploadRunner: SingleUploadRunner = SingleUploadRunner(
        sshRepository = sshRepository,
        serverInboxClient = serverInboxClient,
        videoInboxExtractor = videoInboxExtractor,
        dispatchers = dispatchers
    )

    private val _latestAgentStatuses = MutableStateFlow<Map<String, AgentStatus>>(emptyMap())
    val latestAgentStatuses: StateFlow<Map<String, AgentStatus>> = _latestAgentStatuses.asStateFlow()

    private val _knownAgents = MutableStateFlow<List<String>>(emptyList())
    val knownAgents: StateFlow<List<String>> = _knownAgents.asStateFlow()

    val butlerDatabase: ButlerDatabase = ButlerDatabase.create(appContext)
    val butlerRepository: ButlerRepository = RoomButlerRepository(
        database = butlerDatabase,
        legacyDataStore = butlerTodoDataStore,
        dispatchers = dispatchers
    )
    val butlerReminderScheduler: ButlerReminderScheduler = ButlerReminderScheduler(
        context = appContext,
        repository = butlerRepository
    )
    val butlerServerSyncClient: ButlerServerSyncClient = ButlerServerSyncClient(
        sshRepository = sshRepository,
        repository = butlerRepository
    )
    val butlerAgentOrchestrator: ButlerAgentOrchestrator = ButlerAgentOrchestrator(
        repository = butlerRepository,
        tmuxRepository = tmuxRepository,
        connectionStateMachine = connectionStateMachine,
        agentStatusesFlow = latestAgentStatuses,
        onNotifyAgentFinished = { item ->
            ButlerReminderNotificationHelper.showAgentTaskFinished(appContext, item)
        },
        onNotifyAgentWaitingApproval = { item ->
            ButlerReminderNotificationHelper.showAgentApprovalNeeded(appContext, item)
        }
    )

    private val _pendingShareBatch = MutableStateFlow<PendingShareBatch?>(null)
    val pendingShareBatch: StateFlow<PendingShareBatch?> = _pendingShareBatch.asStateFlow()

    private val _pendingOpenButler = MutableStateFlow(false)
    val pendingOpenButler: StateFlow<Boolean> = _pendingOpenButler.asStateFlow()

    private val isAppForeground = AtomicBoolean(false)
    private val activeTransferLeaseCount = AtomicInteger(0)

    val uploadQueueProcessor: UploadQueueProcessor = UploadQueueProcessor(
        queueDataStore = uploadQueueDataStore,
        preferencesDataStore = uploadPreferencesDataStore,
        localFileStager = localFileStager,
        singleUploadRunner = singleUploadRunner,
        tmuxSender = tmuxSender,
        sshRepository = sshRepository,
        vaultRepository = vaultRepository,
        connectionStateMachine = connectionStateMachine,
        agentStatusProvider = { _latestAgentStatuses.value },
        leaseAcquire = ::acquireTransferLease,
        leaseRelease = ::releaseTransferLease,
        dispatchers = dispatchers,
        transferMutex = sharedTransferMutex
    )

    val downloadQueueProcessor: DownloadQueueProcessor = DownloadQueueProcessor(
        queueDataStore = downloadQueueDataStore,
        preferencesDataStore = exportPreferencesDataStore,
        singleDownloadRunner = singleDownloadRunner,
        sshRepository = sshRepository,
        vaultRepository = vaultRepository,
        connectionStateMachine = connectionStateMachine,
        leaseAcquire = ::acquireTransferLease,
        leaseRelease = ::releaseTransferLease,
        dispatchers = dispatchers,
        transferMutex = sharedTransferMutex,
        remoteZipCleaner = { remoteZipPath ->
            serverExportScriptManager.cleanupTempZip(remoteZipPath)
        }
    )

    val downloadManager: DownloadManager = DownloadManager(
        context = appContext,
        queueDataStore = downloadQueueDataStore,
        preferencesDataStore = exportPreferencesDataStore,
        queueProcessor = downloadQueueProcessor,
        dispatchers = dispatchers,
        scriptManager = serverExportScriptManager,
        folderCollector = recursiveFolderCollector
    )

    val uploadManager: UploadManager = UploadManager(
        context = appContext,
        queueDataStore = uploadQueueDataStore,
        preferencesDataStore = uploadPreferencesDataStore,
        localFileStager = localFileStager,
        queueProcessor = uploadQueueProcessor,
        tmuxSender = tmuxSender,
        imagePreprocessor = imagePreprocessor,
        agentStatusProvider = { _latestAgentStatuses.value },
        dispatchers = dispatchers
    )
    val inboxRepository: InboxRepository = InboxRepository(
        sshRepository = sshRepository,
        queueDataStore = uploadQueueDataStore,
        preferencesDataStore = uploadPreferencesDataStore,
        tmuxSender = tmuxSender,
        imagePreprocessor = imagePreprocessor,
        agentStatusProvider = { _latestAgentStatuses.value },
        dispatchers = dispatchers
    )

    val preferencesStorage: UiPreferencesStorage = SharedPreferencesUiStorage(appContext)
    val powerLockController: PowerLockController = PowerLockController(
        backend = AndroidSystemLockBackend(appContext),
        storage = preferencesStorage
    )
    val hapticsController: RoxHapticsController = RoxHapticsController(preferencesStorage)
    val sfxPlayer: SfxPlayer by lazy { SoundPoolSfxPlayer(appContext) }
    val bossBgmPlayer: BossBgmPlayer by lazy { MediaPlayerBossBgmPlayer(appContext) }
    val soundController: RoxSoundController by lazy {
        RoxSoundController(
            storage = preferencesStorage,
            player = sfxPlayer,
            initialForeground = isAppForeground.get(),
            bossBgmPlayer = bossBgmPlayer
        )
    }

    private val _isIgnoringBatteryOptimizations = MutableStateFlow(queryIgnoringBatteryOptimizations())
    val isIgnoringBatteryOptimizations: StateFlow<Boolean> = _isIgnoringBatteryOptimizations.asStateFlow()

    private val _batteryOptPromptShown = MutableStateFlow(
        preferencesStorage.readBoolean(RoxHapticsController.KEY_BATTERY_OPT_PROMPT_SHOWN, false)
    )
    val batteryOptPromptShown: StateFlow<Boolean> = _batteryOptPromptShown.asStateFlow()

    private val _midgardMiuiGuideShown = MutableStateFlow(
        preferencesStorage.readBoolean(RoxHapticsController.KEY_MIDGARD_MIUI_GUIDE_SHOWN, false)
    )
    val midgardMiuiGuideShown: StateFlow<Boolean> = _midgardMiuiGuideShown.asStateFlow()

    private val _midgardMemoryStatus = MutableStateFlow(MidgardMemoryStatus())
    val midgardMemoryStatus: StateFlow<MidgardMemoryStatus> = _midgardMemoryStatus.asStateFlow()

    private val _reducedMotionEnabled = MutableStateFlow(
        preferencesStorage.readBoolean(RoxHapticsController.KEY_REDUCED_MOTION_ENABLED, false)
    )
    val reducedMotionEnabled: StateFlow<Boolean> = _reducedMotionEnabled.asStateFlow()

    private val _customPlayerName = MutableStateFlow(
        PlayerNamePolicy.sanitizeCustomName(
            preferencesStorage.readString(RoxHapticsController.KEY_PLAYER_DISPLAY_NAME, "")
        )
    )
    val customPlayerName: StateFlow<String> = _customPlayerName.asStateFlow()

    val ratatoskrWidgetStore: RatatoskrWidgetStore = RatatoskrWidgetStore(appContext)
    val yggScreenTimeTracker: YggScreenTimeTracker = YggScreenTimeTracker(
        storage = SharedPreferencesScreenTimeStorage(appContext),
        elapsedClockMs = { SystemClock.elapsedRealtime() }
    )

    private val observersStarted = AtomicBoolean(false)

    /**
     * Memulai pengamat tingkat proses satu kali sepanjang hidup aplikasi:
     * deteksi putus koneksi, pemantauan transisi jaringan ([NetworkMonitor]) agar reconnect bekerja
     * di latar belakang, peluncuran otomatis [RoxTermConnectionService] persisten, serta pemulihan
     * seluruh tunnel port forwarding setelah reconnect.
     */
    fun ensureCoreObserversStarted() {
        if (!observersStarted.compareAndSet(false, true)) {
            return
        }
        butlerAgentOrchestrator.observeIn(appScope)
        appScope.launch {
            try {
                connectionStateMachine.observeRepositoryDisconnects(sshRepository.connectionState)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Disconnect observer terminated", e)
            }
        }
        appScope.launch {
            try {
                networkMonitor.bindToStateMachine(connectionStateMachine)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Network monitor observer terminated", e)
            }
        }
        appScope.launch {
            var prevState: ConnectionState? = null
            try {
                connectionStateMachine.state.collect { nextState ->
                    val sfxId = ConnectionSoundPolicy.detect(prevState, nextState)
                    val previous = prevState
                    prevState = nextState
                    if (sfxId != null && isAppForeground.get()) {
                        soundController.play(sfxId)
                    }
                    when {
                        nextState is ConnectionState.Connecting ||
                            nextState is ConnectionState.Reconnecting -> {
                            realmExclusivityCoordinator.onSshBecomingActive()
                        }
                        nextState is ConnectionState.Connected -> {
                            realmExclusivityCoordinator.onSshBecomingActive()
                            setShouldPersistSession(true)
                            if (!RoxTermConnectionService.isRunning.value) {
                                RoxTermConnectionService.startService(appContext)
                            }
                            if (previous !is ConnectionState.Connected) {
                                appScope.launch {
                                    portForwardManager.restoreAll()
                                }
                            }
                        }
                        previous != null && nextState is ConnectionState.Disconnected -> {
                            setShouldPersistSession(false)
                            powerLockController.setSessionActive(false)
                            appScope.launch {
                                portForwardManager.closeAll()
                            }
                            RoxTermConnectionService.stop(appContext)
                        }
                    }
                    val isConnectedNow = nextState is ConnectionState.Connected
                    val resolvedName = PlayerNamePolicy.resolveDisplayName(
                        customName = _customPlayerName.value,
                        connectionState = nextState
                    )
                    val nameChanged = ratatoskrWidgetStore.updateUserName(resolvedName)
                    val statuses = _latestAgentStatuses.value
                    val activeCount = if (isConnectedNow) {
                        statuses.values.count { it != AgentStatus.OFFLINE }
                    } else {
                        0
                    }
                    val workingCount = if (isConnectedNow) {
                        statuses.values.count { it == AgentStatus.WORKING }
                    } else {
                        0
                    }
                    val agentChanged = ratatoskrWidgetStore.updateAgentStats(
                        activeCount = activeCount,
                        workingCount = workingCount,
                        isConnected = isConnectedNow,
                        nowEpochMs = System.currentTimeMillis()
                    )
                    if (nameChanged || agentChanged) {
                        pushRatatoskrWidgetUpdateIfActive()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Connection lifecycle observer terminated", e)
            }
        }
        appScope.launch {
            try {
                combine(butlerRepository.todosFlow, butlerRepository.statsFlow) { items, stats ->
                    ButlerTodoLogic.summarize(items, System.currentTimeMillis(), stats)
                }.collect { summary ->
                    val changed = ratatoskrWidgetStore.updateTaskStats(
                        pendingCount = summary.pendingCount,
                        overdueCount = summary.overdueCount,
                        butlerLevel = summary.level,
                        nowEpochMs = System.currentTimeMillis()
                    )
                    if (changed) {
                        pushRatatoskrWidgetUpdateIfActive()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Ratatoskr widget todo observer terminated", e)
            }
        }
        appScope.launch {
            try {
                midgardKernelClient.status.collect { kernelStatus ->
                    if (kernelStatus == KernelStatus.STARTING ||
                        kernelStatus == KernelStatus.IDLE ||
                        kernelStatus == KernelStatus.BUSY
                    ) {
                        realmExclusivityCoordinator.onMidgardKernelBecomingActive()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Midgard kernel exclusivity observer terminated", e)
            }
        }
    }

    /**
     * Memperbarui pembacaan status pengecualian optimasi baterai Android.
     */
    fun refreshBatteryOptimizationState() {
        _isIgnoringBatteryOptimizations.value = queryIgnoringBatteryOptimizations()
    }

    /**
     * Menandai bahwa dialog ajakan pengecualian optimasi baterai sudah pernah ditampilkan kepada pengguna.
     */
    fun markBatteryOptPromptShown() {
        preferencesStorage.writeBoolean(
            RoxHapticsController.KEY_BATTERY_OPT_PROMPT_SHOWN,
            true
        )
        _batteryOptPromptShown.value = true
    }

    /**
     * Menandai bahwa panduan baterai/autostart MIUI Midgard sudah pernah ditampilkan.
     */
    fun markMidgardMiuiGuideShown() {
        preferencesStorage.writeBoolean(
            RoxHapticsController.KEY_MIDGARD_MIUI_GUIDE_SHOWN,
            true
        )
        _midgardMiuiGuideShown.value = true
    }

    /**
     * Memeriksa sisa RAM perangkat dan memublikasikan peringatan tekanan memori bila rendah.
     */
    fun refreshMidgardMemoryStatus(trimLevel: Int = 0) {
        val am = appContext.getSystemService(ActivityManager::class.java)
        if (am == null) {
            _midgardMemoryStatus.value = MidgardMemoryStatus()
            return
        }
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        _midgardMemoryStatus.value = MidgardMemoryGuard.evaluate(
            availMemBytes = info.availMem,
            totalMemBytes = info.totalMem,
            isLowMemoryFlag = info.lowMemory,
            trimLevel = trimLevel
        )
    }

    /**
     * Menyembunyikan sementara banner peringatan memori rendah saat pengguna memilih menutupnya.
     */
    fun dismissMemoryWarning() {
        _midgardMemoryStatus.value = _midgardMemoryStatus.value.copy(warningMessage = null)
    }

    /**
     * Mengaktifkan dunia Yggdrasil (SSH) dan memastikan `:midgard_kernel` langsung dimatikan.
     */
    fun activateYggdrasilRealm() {
        ensureCoreObserversStarted()
        realmExclusivityCoordinator.activateYggdrasil()
    }

    /**
     * Mengaktifkan dunia Midgard (Notebook Offline) dan memastikan sesi SSH langsung dimatikan.
     */
    fun activateMidgardRealm() {
        ensureCoreObserversStarted()
        realmExclusivityCoordinator.activateMidgard()
        refreshMidgardMemoryStatus()
    }

    /**
     * Menunjukkan apakah sesi terakhir harus dipertahankan setelah restart layanan `START_STICKY`.
     */
    fun shouldPersistSession(): Boolean {
        return preferencesStorage.readBoolean(RoxHapticsController.KEY_SESSION_SHOULD_PERSIST, false)
    }

    private fun setShouldPersistSession(persist: Boolean) {
        preferencesStorage.writeBoolean(
            RoxHapticsController.KEY_SESSION_SHOULD_PERSIST,
            persist
        )
    }

    /**
     * Menyambungkan ulang profil tersimpan bila layanan [RoxTermConnectionService] dihidupkan kembali
     * oleh sistem melalui `START_STICKY` saat pengguna belum menekan Exit.
     */
    suspend fun autoReconnectSavedProfileIfNeeded() {
        if (!shouldPersistSession()) {
            return
        }
        if (connectionStateMachine.state.value !is ConnectionState.Disconnected) {
            return
        }
        val profile = vaultRepository.loadDefaultProfile() ?: return
        SafeLogger.i(TAG, "Auto-reconnecting saved SSH profile after sticky service restart")
        connectionStateMachine.connect(profile)
    }

    /**
     * Mengubah preferensi pengurangan animasi (*reduced motion*) untuk aksesibilitas.
     */
    fun setReducedMotionEnabled(enabled: Boolean) {
        preferencesStorage.writeBoolean(
            RoxHapticsController.KEY_REDUCED_MOTION_ENABLED,
            enabled
        )
        _reducedMotionEnabled.value = enabled
    }

    /**
     * Mengubah nama tampilan kustom player; string kosong mengembalikan mode otomatis.
     */
    fun setCustomPlayerName(rawName: String) {
        val clean = PlayerNamePolicy.sanitizeCustomName(rawName)
        preferencesStorage.writeString(
            RoxHapticsController.KEY_PLAYER_DISPLAY_NAME,
            clean
        )
        _customPlayerName.value = clean
        val resolvedName = PlayerNamePolicy.resolveDisplayName(
            customName = clean,
            connectionState = connectionStateMachine.state.value
        )
        if (ratatoskrWidgetStore.updateUserName(resolvedName)) {
            pushRatatoskrWidgetUpdateIfActive()
        }
    }

    /**
     * Dipanggil saat `MainActivity` memasuki foreground (`ON_START`) untuk mengaktifkan audio,
     * menyegarkan status izin baterai, dan menjadwalkan upload tertunda.
     */
    fun onAppForeground() {
        isAppForeground.set(true)
        soundController.setAppForeground(true)
        yggScreenTimeTracker.onForeground()
        ensureCoreObserversStarted()
        refreshBatteryOptimizationState()
        refreshMidgardMemoryStatus()
        midgardKernelClient.setAppBackground(false)
        val resolvedName = PlayerNamePolicy.resolveDisplayName(
            customName = _customPlayerName.value,
            connectionState = connectionStateMachine.state.value
        )
        ratatoskrWidgetStore.updateUserName(resolvedName)
        pushRatatoskrWidgetUpdateIfActive()
        appScope.launch {
            if (realmExclusivityCoordinator.shouldScheduleSshBackgroundWork()) {
                runCatching { uploadManager.schedulePendingWork() }
                runCatching { downloadManager.schedulePendingWork() }
            }
            runCatching { butlerReminderScheduler.syncScheduleAndDeliverDue() }
            runCatching { butlerReminderScheduler.syncDailyBriefingSchedule() }
        }
    }

    /**
     * Meminta host navigasi membuka dialog To-Do Butler ketika pengguna mengetuk notifikasi pengingat.
     */
    fun requestOpenButler() {
        _pendingOpenButler.value = true
    }

    /**
     * Menandai permintaan pembukaan dialog Butler sudah ditangani.
     */
    fun consumePendingOpenButler() {
        _pendingOpenButler.value = false
    }

    /**
     * Memeriksa apakah jaringan aktif saat ini merupakan koneksi Wi-Fi / unmetered.
     */
    fun isCurrentNetworkUnmeteredWifi(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /**
     * Memperbarui snapshot agen dan status terkini dari Dunia/Roster agar selalu tersedia saat Share Sheet tiba.
     */
    fun updateWorldAgentSnapshot(agents: List<String>, statuses: Map<String, AgentStatus>) {
        _knownAgents.value = agents
        _latestAgentStatuses.value = statuses
        val isConnected = connectionStateMachine.state.value is ConnectionState.Connected
        val activeCount = statuses.values.count { it != AgentStatus.OFFLINE }
        val workingCount = statuses.values.count { it == AgentStatus.WORKING }
        val changed = ratatoskrWidgetStore.updateAgentStats(
            activeCount = activeCount,
            workingCount = workingCount,
            isConnected = isConnected,
            nowEpochMs = System.currentTimeMillis()
        )
        if (changed) {
            pushRatatoskrWidgetUpdateIfActive()
        }
    }

    /**
     * Menyegarkan widget home screen 2x2 Ratatoskr bila terpasang di launcher pengguna.
     * Bila [forceUpdate] bernilai `false`, hanya memicu redraw bila menit screen time berubah.
     */
    fun pushRatatoskrWidgetUpdateIfActive(forceUpdate: Boolean = true) {
        if (!RatatoskrWidgetUpdater.hasActiveWidgets(appContext)) {
            return
        }
        val nowMs = System.currentTimeMillis()
        val prevMinute = ratatoskrWidgetStore.readSnapshot().todayScreenTimeMs / 60_000L
        val todayMs = yggScreenTimeTracker.flushAndReadTodayMs()
        val nextMinute = todayMs / 60_000L
        ratatoskrWidgetStore.updateScreenTime(todayMs, nowMs)
        if (forceUpdate || nextMinute != prevMinute) {
            RatatoskrWidgetUpdater.updateAllWidgets(appContext, ratatoskrWidgetStore.readSnapshot())
        }
    }

    /**
     * Segera menyalin URI dari Share Sheet Android ke cache privat `filesDir/upload_staging/` di IO dispatcher
     * sebelum izin baca sementara OS kedaluwarsa, lalu menyimpannya sebagai batch siap-kirim.
     */
    fun ingestIncomingShareUris(uris: List<Uri>, suggestedCaption: String = "") {
        val uniqueUris = uris.distinct()
        if (uniqueUris.isEmpty()) return

        appScope.launch {
            val existing = _pendingShareBatch.value?.items.orEmpty()
            val remainingSlots = (UploadQuotaPolicy.MAX_BATCH_FILES - existing.size).coerceAtLeast(0)
            val rejectedNotes = mutableListOf<String>()
            if (uniqueUris.size > remainingSlots) {
                rejectedNotes.add(
                    "Maksimal ${UploadQuotaPolicy.MAX_BATCH_FILES} file per kiriman; hanya $remainingSlots berkas baru dimuat."
                )
            }
            val selectedUris = uniqueUris.take(remainingSlots)
            val stagedItems = mutableListOf<PendingShareItem>()

            for (uri in selectedUris) {
                when (val result = localFileStager.stageFromUri(uri, UploadSourceKind.SHARE_SHEET)) {
                    is LocalStagingResult.Ready -> {
                        val thumbPath = if (
                            result.category == UploadFileCategory.IMAGE ||
                            result.category == UploadFileCategory.VIDEO
                        ) {
                            imagePreprocessor.createThumbnail(
                                taskId = result.taskId,
                                sourceFile = result.stagingFile,
                                isVideo = result.category == UploadFileCategory.VIDEO
                            )
                        } else {
                            null
                        }
                        stagedItems.add(
                            PendingShareItem(
                                taskId = result.taskId,
                                stagingPath = result.stagingFile.absolutePath,
                                originalName = result.originalName,
                                safeName = result.safeName,
                                dateFolder = result.dateFolder,
                                mimeType = result.mimeType,
                                category = result.category,
                                sizeBytes = result.sizeBytes,
                                sha256 = result.sha256,
                                sourceKind = result.sourceKind,
                                thumbnailPath = thumbPath
                            )
                        )
                    }
                    is LocalStagingResult.Rejected -> {
                        rejectedNotes.add(result.message)
                    }
                }
            }

            if (stagedItems.isNotEmpty() || rejectedNotes.isNotEmpty()) {
                val mergedItems = (existing + stagedItems).take(UploadQuotaPolicy.MAX_BATCH_FILES)
                val cleanCaption = ShellQuoteEscaper.sanitizeCaptionText(suggestedCaption)
                _pendingShareBatch.value = PendingShareBatch(
                    shareId = UUID.randomUUID().toString(),
                    items = mergedItems,
                    rejectedNotes = rejectedNotes,
                    suggestedCaption = cleanCaption
                )
            }
        }
    }

    /**
     * Mengonsumsi batch Share Sheet setelah dimuat ke antarmuka Composer.
     */
    fun consumePendingShareBatch(shareId: String) {
        val current = _pendingShareBatch.value ?: return
        if (current.shareId == shareId) {
            _pendingShareBatch.value = null
        }
    }

    /**
     * Menahan penghitung lease transfer SFTP bersama selama Worker upload/download aktif berjalan.
     */
    fun acquireTransferLease() {
        val count = activeTransferLeaseCount.incrementAndGet()
        SafeLogger.d(TAG, "Acquired SFTP transfer lease count=$count")
    }

    /**
     * Melepas penghitung lease transfer SFTP bersama.
     */
    fun releaseTransferLease() {
        val remaining = activeTransferLeaseCount.updateAndGet { cur -> (cur - 1).coerceAtLeast(0) }
        SafeLogger.d(TAG, "Released SFTP transfer lease remaining=$remaining")
    }

    fun acquireUploadLease() {
        acquireTransferLease()
    }

    fun releaseUploadLease() {
        releaseTransferLease()
    }

    /**
     * Dipanggil saat `MainActivity` menuju background (`ON_STOP`). Sesuai perilaku persisten ala Termux,
     * UI dan game loop berhenti menggambar, namun koneksi SSH & tunnel tetap hidup di dalam
     * [RoxTermConnectionService] sampai pengguna menekan Exit/Disconnect.
     */
    fun onAppBackground(isChangingConfigurations: Boolean) {
        if (isChangingConfigurations) {
            return
        }
        isAppForeground.set(false)
        soundController.setAppForeground(false)
        midgardKernelClient.setAppBackground(true)
        val todayMs = yggScreenTimeTracker.onBackground()
        ratatoskrWidgetStore.updateScreenTime(todayMs, System.currentTimeMillis())
        pushRatatoskrWidgetUpdateIfActive()
    }

    /**
     * Memutus seluruh koneksi SSH, tunnel port forwarding, dan layanan latar belakang secara eksplisit
     * (misalnya dari tombol `Exit` notifikasi).
     */
    fun disconnectNow() {
        setShouldPersistSession(false)
        powerLockController.setSessionActive(false)
        appScope.launch {
            portForwardManager.closeAll()
            connectionStateMachine.disconnect()
        }
        RoxTermConnectionService.stop(appContext)
    }

    private fun queryIgnoringBatteryOptimizations(): Boolean {
        val pm = appContext.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(appContext.packageName)
    }

    companion object {
        private const val TAG = "AppDependencies"
        const val ALWAYS_ON_KEEPALIVE = true

        @Volatile
        private var instance: AppDependencies? = null

        fun getInstance(context: Context): AppDependencies {
            return instance ?: synchronized(this) {
                instance ?: AppDependencies(context.applicationContext).also { instance = it }
            }
        }
    }
}
