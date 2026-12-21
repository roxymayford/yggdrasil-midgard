package com.roxymayford.roxterm.ui.navigation

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.roxymayford.roxterm.audio.LocalRoxSfx
import com.roxymayford.roxterm.audio.RoxSoundController
import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.data.export.ExportIntentLaunchResult
import com.roxymayford.roxterm.data.export.ExportShareHelper
import com.roxymayford.roxterm.data.local.WorldPreferencesSnapshot
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.TunnelStatus
import com.roxymayford.roxterm.domain.model.WorldSeasonCalendar
import com.roxymayford.roxterm.midgard.ui.MidgardHomeRoute
import com.roxymayford.roxterm.midgard.ui.NotebookRoute
import com.roxymayford.roxterm.service.ButlerReminderNotificationHelper
import com.roxymayford.roxterm.ui.browser.BrowserRoute
import com.roxymayford.roxterm.ui.browser.BrowserViewModel
import com.roxymayford.roxterm.ui.butler.ButlerTodoDialog
import com.roxymayford.roxterm.ui.butler.ButlerUiEffect
import com.roxymayford.roxterm.ui.butler.ButlerViewModel
import com.roxymayford.roxterm.ui.export.OutboxBrowserDialog
import com.roxymayford.roxterm.ui.export.OutboxViewModel
import com.roxymayford.roxterm.ui.gate.BifrostGateRoute
import com.roxymayford.roxterm.ui.git.YggdrasilRoute
import com.roxymayford.roxterm.ui.git.YggdrasilViewModel
import com.roxymayford.roxterm.ui.home.HomeDirectoryBrowserDialog
import com.roxymayford.roxterm.ui.home.HomeDirectoryViewModel
import com.roxymayford.roxterm.ui.sandbox.SpriteSandboxScreen
import com.roxymayford.roxterm.ui.settings.ConnectionSettingsRoute
import com.roxymayford.roxterm.ui.settings.Stage1ViewModel
import com.roxymayford.roxterm.ui.settings.hub.SettingsHubRoute
import com.roxymayford.roxterm.ui.settings.hub.SettingsHubViewModel
import com.roxymayford.roxterm.ui.settings.hub.SettingsTab
import com.roxymayford.roxterm.ui.terminal.TerminalRoute
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldDeep
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodDark
import com.roxymayford.roxterm.ui.theme.MidgardEarthBark
import com.roxymayford.roxterm.ui.theme.MidgardForestDeep
import com.roxymayford.roxterm.ui.theme.MidgardLeafBright
import com.roxymayford.roxterm.ui.theme.RoxAccentCrimson
import com.roxymayford.roxterm.ui.theme.RoxBgVoid
import com.roxymayford.roxterm.ui.theme.RoxBorderSubtle
import com.roxymayford.roxterm.ui.theme.RoxSurface
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.upload.SingleUploadDialog
import com.roxymayford.roxterm.ui.upload.SingleUploadViewModel
import com.roxymayford.roxterm.ui.upload.UploadSheetTab
import com.roxymayford.roxterm.ui.upload.UploadUiEvent
import com.roxymayford.roxterm.ui.world.WorldFeedbackCue
import com.roxymayford.roxterm.ui.world.WorldRoute
import com.roxymayford.roxterm.ui.world.WorldSfxSink
import com.roxymayford.roxterm.ui.world.WorldViewModel
import com.roxymayford.roxterm.ui.world.render.hd.ScreenTransitionEffectController
import com.roxymayford.roxterm.ui.world.render.hd.ScreenTransitionMath
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Host navigasi terpusat RoxTerm yang langsung membuka layar Login Growtopia (`settings`) tanpa
 * intro/splash, lalu menghubungkan ke Ruangan Obsidian 2D (`world`), terminal PTY penuh
 * (`terminal/{sessionName}`), Browser Localhost (`browser`), serta sandbox sprite (`sandbox`).
 */
@Composable
fun RoxTermNavHost(
    deps: AppDependencies,
    onRequestIgnoreBatteryOptimizations: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    onOpenAppDetailsSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController()
) {
    val startDestination = remember {
        RoxRoutes.resolveStartDestination(hasConfiguredSshProfile = false)
    }
    var allowGateAutoEnter by rememberSaveable { mutableStateOf(true) }

    val reducedMotion by deps.reducedMotionEnabled.collectAsStateWithLifecycle()
    val hapticsEnabled by deps.hapticsController.hapticsEnabled.collectAsStateWithLifecycle()
    val isIgnoringBatteryOptimizations by deps.isIgnoringBatteryOptimizations.collectAsStateWithLifecycle()
    val batteryOptPromptShown by deps.batteryOptPromptShown.collectAsStateWithLifecycle()
    val midgardMiuiGuideShown by deps.midgardMiuiGuideShown.collectAsStateWithLifecycle()
    val midgardMemoryStatus by deps.midgardMemoryStatus.collectAsStateWithLifecycle()
    val midgardKernelStatus by deps.midgardKernelClient.status.collectAsStateWithLifecycle()
    val connectionState by deps.connectionStateMachine.state.collectAsStateWithLifecycle()
    val hapticFeedback = LocalHapticFeedback.current

    val worldSfxSink = remember(deps) {
        object : WorldSfxSink {
            override fun onJump() {
                deps.soundController.play(SfxId.JUMP)
            }

            override fun onDoubleJump() {
                deps.soundController.play(SfxId.JUMP, gain = 1.05f, rate = 1.14f)
            }

            override fun onLand(impactSpeed: Float) {
                val gain = (impactSpeed / LAND_MAX_FALL_SPEED).coerceIn(0.35f, 1.0f)
                deps.soundController.play(SfxId.LAND, gain = gain)
            }

            override fun onFootstep() {
                deps.soundController.playFootstep()
            }

            override fun onBossEmerge(isSaga: Boolean) {
                deps.soundController.play(
                    id = if (isSaga) SfxId.BOSS_SAGA_ROAR else SfxId.BOSS_EMERGE,
                    gain = 1.45f,
                    rate = 1.0f
                )
            }

            override fun onBossBite() {
                deps.soundController.play(SfxId.BOSS_BITE, gain = 1.40f, rate = 1.0f)
            }

            override fun onBossSplash() {
                deps.soundController.play(SfxId.BOSS_SPLASH, gain = 1.35f, rate = 1.0f)
            }

            override fun onBossSurge() {
                deps.soundController.play(SfxId.BOSS_SURGE, gain = 1.45f, rate = 1.0f)
            }

            override fun onBossCatch(isSaga: Boolean) {
                deps.soundController.play(
                    id = SfxId.BOSS_CATCH,
                    gain = 1.40f,
                    rate = if (isSaga) 1.04f else 1.0f
                )
                if (isSaga) {
                    deps.soundController.play(SfxId.GOD_CHIME, gain = 1.25f, rate = 1.0f)
                }
            }

            override fun onGodRodCast() {
                deps.soundController.play(SfxId.GOD_CHIME, gain = 1.25f, rate = 1.06f)
            }

            override fun onBossBattleMusicChanged(active: Boolean) {
                deps.soundController.setBossFightMusicActive(active)
            }

            override fun onTickBossMusicDucking() {
                deps.soundController.syncBossFightMusicDucking()
            }

            override fun onHellAttack(isShadow: Boolean) {
                deps.soundController.play(
                    id = if (isShadow) SfxId.HELL_SHADOW_SLASH else SfxId.HELL_SWORD_SLASH,
                    gain = 1.15f
                )
            }

            override fun onHellCritHit() {
                deps.soundController.play(SfxId.HELL_CRIT_HIT, gain = 1.25f)
            }

            override fun onHellDash() {
                deps.soundController.play(SfxId.HELL_DASH, gain = 1.05f)
            }

            override fun onHellSkill(isShadow: Boolean) {
                deps.soundController.play(
                    id = if (isShadow) SfxId.HELL_VOID_SKILL else SfxId.HELL_FLAME_SKILL,
                    gain = 1.25f
                )
            }

            override fun onHellMagicSpell() {
                deps.soundController.play(SfxId.HELL_MAGIC_SPELL, gain = 1.25f)
            }

            override fun onHellUlt() {
                deps.soundController.play(SfxId.HELL_ULT_IMPACT, gain = 1.35f)
            }

            override fun onHellMorph() {
                deps.soundController.play(SfxId.HELL_MORPH, gain = 1.25f)
            }

            override fun onHellBossSlam() {
                deps.soundController.play(SfxId.HELL_BOSS_SLAM, gain = 1.35f)
            }

            override fun onHellHeroHurt() {
                deps.soundController.play(SfxId.HELL_HERO_HURT, gain = 1.20f)
            }

            override fun onHellBuff() {
                deps.soundController.play(SfxId.HELL_BUFF, gain = 1.20f)
            }

            override fun onHellDebuff() {
                deps.soundController.play(SfxId.HELL_DEBUFF, gain = 1.20f)
            }

            override fun onHellEnergySurge() {
                deps.soundController.play(SfxId.HELL_ENERGY_SURGE, gain = 1.35f)
            }
        }
    }

    val transitionDurationMs = if (reducedMotion) 0 else RoxRoutes.TRANSITION_DURATION_MS

    val sharedSettingsFactory = remember(deps) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return Stage1ViewModel(
                    vaultRepository = deps.vaultRepository,
                    sshRepository = deps.sshRepository,
                    tmuxRepository = deps.tmuxRepository,
                    connectionStateMachine = deps.connectionStateMachine
                ) as T
            }
        }
    }

    val sharedWorldFactory = remember(deps) {
        WorldViewModel.provideFactory(
            tmuxRepository = deps.tmuxRepository,
            vaultRepository = deps.vaultRepository,
            connectionStateMachine = deps.connectionStateMachine,
            networkMonitor = deps.networkMonitor,
            rosterDataStore = deps.rosterDataStore,
            dispatchers = deps.dispatchers,
            customPlayerNameFlow = deps.customPlayerName,
            onUpdateCustomPlayerName = deps::setCustomPlayerName,
            homeDirectoryBrowser = deps.homeDirectoryBrowser,
            worldPreferencesDataStore = deps.worldPreferencesDataStore,
            powerConstraintProvider = deps.devicePowerMonitor
        )
    }

    val sharedHomeDirFactory = remember(deps) {
        HomeDirectoryViewModel.provideFactory(
            homeDirectoryBrowser = deps.homeDirectoryBrowser,
            sshRepository = deps.sshRepository,
            dispatchers = deps.dispatchers
        )
    }

    val sharedSingleUploadFactory = remember(deps) {
        SingleUploadViewModel.provideFactory(
            localFileStager = deps.localFileStager,
            imagePreprocessor = deps.imagePreprocessor,
            uploadManager = deps.uploadManager,
            inboxRepository = deps.inboxRepository,
            tmuxSender = deps.tmuxSender,
            uploadPreferencesDataStore = deps.uploadPreferencesDataStore,
            sshRepository = deps.sshRepository,
            dispatchers = deps.dispatchers,
            downloadManager = deps.downloadManager,
            exportPreferencesDataStore = deps.exportPreferencesDataStore,
            fileSaver = deps.fileSaver,
            tmuxRepository = deps.tmuxRepository,
            rosterDataStore = deps.rosterDataStore
        )
    }

    val sharedOutboxFactory = remember(deps) {
        OutboxViewModel.provideFactory(
            outboxBrowser = deps.outboxBrowser,
            preferencesDataStore = deps.exportPreferencesDataStore,
            sshRepository = deps.sshRepository,
            dispatchers = deps.dispatchers,
            downloadManager = deps.downloadManager,
            isUnmeteredWifiProvider = deps::isCurrentNetworkUnmeteredWifi,
            previewService = deps.previewService,
            tmuxSender = deps.tmuxSender
        )
    }

    val sharedBrowserFactory = remember(deps) {
        BrowserViewModel.provideFactory(
            portForwardManager = deps.portForwardManager,
            listeningPortScanner = deps.listeningPortScanner,
            sshRepository = deps.sshRepository,
            connectionStateMachine = deps.connectionStateMachine,
            dispatchers = deps.dispatchers
        )
    }

    val sharedButlerFactory = remember(deps) {
        ButlerViewModel.provideFactory(
            repository = deps.butlerRepository,
            reminderScheduler = deps.butlerReminderScheduler,
            agentOrchestrator = deps.butlerAgentOrchestrator,
            serverSyncClient = deps.butlerServerSyncClient,
            connectionStateMachine = deps.connectionStateMachine,
            cancelReminderNotification = { id ->
                ButlerReminderNotificationHelper.cancelNotification(deps.appContext, id)
            },
            onShowTestBriefing = { payload ->
                ButlerReminderNotificationHelper.showDailyBriefing(
                    context = deps.appContext,
                    title = payload.title,
                    body = payload.body
                )
            },
            dispatchers = deps.dispatchers
        )
    }

    val sharedYggdrasilFactory = remember(deps) {
        YggdrasilViewModel.provideFactory(
            gitRepository = deps.gitRepository,
            connectionStateMachine = deps.connectionStateMachine,
            dispatchers = deps.dispatchers
        )
    }

    val sharedSettingsHubFactory = remember(deps) {
        SettingsHubViewModel.provideFactory(
            worldPreferencesDataStore = deps.worldPreferencesDataStore,
            uploadPreferencesDataStore = deps.uploadPreferencesDataStore,
            exportPreferencesDataStore = deps.exportPreferencesDataStore,
            powerConstraintFlow = deps.devicePowerMonitor.constraintFlow,
            hapticsEnabledFlow = deps.hapticsController.hapticsEnabled,
            sfxEnabledFlow = deps.soundController.sfxEnabled,
            sfxVolumePercentFlow = deps.soundController.sfxVolumePercent,
            reducedMotionEnabledFlow = deps.reducedMotionEnabled,
            wakeLockEnabledFlow = deps.powerLockController.isWakeLockEnabled,
            isIgnoringBatteryOptimizationsFlow = deps.isIgnoringBatteryOptimizations,
            customPlayerNameFlow = deps.customPlayerName,
            connectionStateFlow = deps.connectionStateMachine.state,
            configuredHostLabelProvider = {
                deps.vaultRepository.loadDefaultProfile()?.let { "${it.username}@${it.host}:${it.port}" }
            },
            onSetHaptics = deps.hapticsController::setHapticsEnabled,
            onSetSfx = deps.soundController::setSfxEnabled,
            onSetSfxVolume = deps.soundController::setSfxVolume,
            onSetReducedMotion = deps::setReducedMotionEnabled,
            onSetWakeLock = deps.powerLockController::setWakeLockEnabled,
            onSetCustomPlayerName = deps::setCustomPlayerName,
            onScheduleUploadWork = { deps.uploadManager.schedulePendingWork() },
            onScheduleDownloadWork = { deps.downloadManager.schedulePendingWork() },
            resolveHomeRealPath = deps.outboxBrowser::resolveHomeRealPath,
            dispatchers = deps.dispatchers,
            serverMonitorManager = deps.serverMonitorScriptManager
        )
    }

    val context = LocalContext.current
    val navScope = rememberCoroutineScope()
    val singleUploadViewModel: SingleUploadViewModel = viewModel(factory = sharedSingleUploadFactory)
    val singleUploadState by singleUploadViewModel.uiState.collectAsStateWithLifecycle()
    val browserViewModel: BrowserViewModel = viewModel(factory = sharedBrowserFactory)
    val browserState by browserViewModel.uiState.collectAsStateWithLifecycle()
    val yggdrasilViewModel: YggdrasilViewModel = viewModel(factory = sharedYggdrasilFactory)
    val butlerViewModel: ButlerViewModel = viewModel(factory = sharedButlerFactory)
    val butlerState by butlerViewModel.uiState.collectAsStateWithLifecycle()
    val pendingOpenButler by deps.pendingOpenButler.collectAsStateWithLifecycle()
    val activeTunnelCount = remember(browserState.tabs) {
        browserState.tabs.count { it.tunnelStatus == TunnelStatus.ACTIVE }
    }
    val outboxViewModel: OutboxViewModel = viewModel(factory = sharedOutboxFactory)
    val outboxState by outboxViewModel.uiState.collectAsStateWithLifecycle()
    val homeDirectoryViewModel: HomeDirectoryViewModel = viewModel(factory = sharedHomeDirFactory)
    val homeDirectoryState by homeDirectoryViewModel.uiState.collectAsStateWithLifecycle()
    val isRatatoskrBubbleHidden by deps.rosterDataStore.ratatoskrBubbleHiddenFlow
        .collectAsStateWithLifecycle(initialValue = false)
    val pendingShareBatch by deps.pendingShareBatch.collectAsStateWithLifecycle()
    val currentBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStack?.destination?.route
    var knownAgents by remember { mutableStateOf<List<String>>(emptyList()) }
    var knownAgentStatuses by remember { mutableStateOf<Map<String, AgentStatus>>(emptyMap()) }
    var showBatteryOptDialog by remember { mutableStateOf(false) }
    var showMidgardMiuiGuideDialog by remember { mutableStateOf(false) }

    LaunchedEffect(connectionState, isIgnoringBatteryOptimizations, batteryOptPromptShown) {
        if (connectionState is ConnectionState.Connected) {
            onRequestNotificationPermission()
            if (!isIgnoringBatteryOptimizations && !batteryOptPromptShown) {
                showBatteryOptDialog = true
            }
        }
    }

    LaunchedEffect(currentRoute, isIgnoringBatteryOptimizations, midgardMiuiGuideShown) {
        if (currentRoute == RoxRoutes.MIDGARD_HOME || currentRoute == RoxRoutes.MIDGARD_NOTEBOOK_PATTERN) {
            onRequestNotificationPermission()
            if (!isIgnoringBatteryOptimizations && !midgardMiuiGuideShown) {
                showMidgardMiuiGuideDialog = true
            }
        }
    }

    var initializedSavedIds by remember { mutableStateOf<Set<String>?>(null) }
    var outboxHighlightAgents by remember { mutableStateOf<Set<String>>(emptySet()) }
    var outboxReactionPulse by remember { mutableStateOf<Pair<String, Long>?>(null) }

    LaunchedEffect(singleUploadState.savedDownloadHistory) {
        val currentIds = singleUploadState.savedDownloadHistory.map { it.taskId }.toSet()
        val seen = initializedSavedIds
        if (seen == null) {
            initializedSavedIds = currentIds
            return@LaunchedEffect
        }
        val newlySaved = singleUploadState.savedDownloadHistory.filter { it.taskId !in seen }
        initializedSavedIds = seen + currentIds
        for (item in newlySaved) {
            val agent = item.agentSession?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            outboxHighlightAgents = outboxHighlightAgents + agent
            outboxReactionPulse = agent to System.nanoTime()
            navScope.launch {
                delay(5_000L)
                outboxHighlightAgents = outboxHighlightAgents - agent
            }
        }
    }

    LaunchedEffect(outboxState.lastOutboxDetectionPulse) {
        val pulse = outboxState.lastOutboxDetectionPulse ?: return@LaunchedEffect
        val agent = pulse.first.trim().takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        outboxHighlightAgents = outboxHighlightAgents + agent
        outboxReactionPulse = pulse
        delay(5_000L)
        outboxHighlightAgents = outboxHighlightAgents - agent
    }

    LaunchedEffect(pendingShareBatch, currentRoute, singleUploadState.isSshConnected) {
        val share = pendingShareBatch ?: return@LaunchedEffect
        val readyToComposeShare = currentRoute == RoxRoutes.WORLD ||
            currentRoute == RoxRoutes.TERMINAL_PATTERN ||
            singleUploadState.isSshConnected
        if (readyToComposeShare) {
            singleUploadViewModel.importPendingShareBatch(
                batch = share,
                availableAgents = knownAgents,
                agentStatuses = knownAgentStatuses
            )
            deps.consumePendingShareBatch(share.shareId)
        }
    }

    LaunchedEffect(singleUploadViewModel, context) {
        singleUploadViewModel.events.collect { event ->
            when (event) {
                is UploadUiEvent.QueueStatusToast -> {
                    if (!singleUploadViewModel.uiState.value.isDialogOpen) {
                        Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    LaunchedEffect(pendingOpenButler) {
        if (pendingOpenButler) {
            butlerViewModel.openDialog(
                availableAgents = knownAgents,
                agentStatuses = knownAgentStatuses
            )
            deps.consumePendingOpenButler()
        }
    }

    LaunchedEffect(butlerViewModel, context) {
        butlerViewModel.effects.collect { effect ->
            when (effect) {
                is ButlerUiEffect.ToastMessage -> {
                    Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
                }
                is ButlerUiEffect.PlaySfx -> {
                    deps.soundController.play(effect.sfxId)
                }
            }
        }
    }

    val openBrowserRoute: () -> Unit = {
        navController.navigate(RoxRoutes.BROWSER) {
            launchSingleTop = true
        }
    }

    val openYggdrasilRoute: () -> Unit = {
        navController.navigate(RoxRoutes.YGGDRASIL) {
            launchSingleTop = true
        }
    }

    val openSettingsHubRoute: () -> Unit = {
        navController.navigate(RoxRoutes.SETTINGS_HUB) {
            launchSingleTop = true
        }
    }

    val playSfx: (SfxId) -> Unit = remember(deps) {
        { sfxId -> deps.soundController.play(sfxId) }
    }

    val transitionController = remember { ScreenTransitionEffectController() }
    val transitionProgress = remember { Animatable(0f) }
    var previousRoute by remember { mutableStateOf<String?>(null) }
    var transitionDirection by remember { mutableStateOf(1f) }
    var isWorldTerminalTransitionActive by remember { mutableStateOf(false) }

    LaunchedEffect(currentRoute, reducedMotion) {
        val prev = previousRoute
        if (ScreenTransitionMath.isWorldTerminalTransition(prev, currentRoute) &&
            !ScreenTransitionMath.shouldSkipTransition(reducedMotion)
        ) {
            transitionDirection = ScreenTransitionMath.transitionDirection(prev, currentRoute)
            isWorldTerminalTransitionActive = true
            try {
                transitionProgress.snapTo(0f)
                transitionProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = ScreenTransitionMath.TRANSITION_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                )
            } finally {
                isWorldTerminalTransitionActive = false
                transitionProgress.snapTo(0f)
            }
        }
        previousRoute = currentRoute
    }

    CompositionLocalProvider(
        LocalRoxSfx provides playSfx
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier
                    .fillMaxSize()
                    .background(RoxBgVoid)
                    .graphicsLayer {
                        if (isWorldTerminalTransitionActive && transitionController.supportsGpuPixelate) {
                            clip = true
                            renderEffect = transitionController.buildRenderEffect(
                                width = size.width,
                                height = size.height,
                                progress = transitionProgress.value,
                                direction = transitionDirection
                            )
                        } else {
                            renderEffect = null
                        }
                    },
                enterTransition = {
                if (targetState.destination.route == RoxRoutes.TERMINAL_PATTERN) {
                    scaleIn(
                        initialScale = 0.92f,
                        animationSpec = tween(durationMillis = transitionDurationMs, easing = FastOutSlowInEasing)
                    ) + fadeIn(animationSpec = tween(durationMillis = transitionDurationMs))
                } else {
                    scaleIn(
                        initialScale = 0.97f,
                        animationSpec = tween(durationMillis = transitionDurationMs, easing = FastOutSlowInEasing)
                    ) + fadeIn(animationSpec = tween(durationMillis = transitionDurationMs))
                }
            },
            exitTransition = {
                if (targetState.destination.route == RoxRoutes.TERMINAL_PATTERN) {
                    scaleOut(
                        targetScale = 1.06f,
                        animationSpec = tween(durationMillis = transitionDurationMs, easing = FastOutSlowInEasing)
                    ) + fadeOut(animationSpec = tween(durationMillis = transitionDurationMs))
                } else {
                    fadeOut(animationSpec = tween(durationMillis = transitionDurationMs))
                }
            },
            popEnterTransition = {
                if (initialState.destination.route == RoxRoutes.TERMINAL_PATTERN) {
                    scaleIn(
                        initialScale = 1.05f,
                        animationSpec = tween(durationMillis = transitionDurationMs, easing = FastOutSlowInEasing)
                    ) + fadeIn(animationSpec = tween(durationMillis = transitionDurationMs))
                } else {
                    fadeIn(animationSpec = tween(durationMillis = transitionDurationMs))
                }
            },
            popExitTransition = {
                if (initialState.destination.route == RoxRoutes.TERMINAL_PATTERN) {
                    scaleOut(
                        targetScale = 0.93f,
                        animationSpec = tween(durationMillis = transitionDurationMs, easing = FastOutSlowInEasing)
                    ) + fadeOut(animationSpec = tween(durationMillis = transitionDurationMs))
                } else {
                    fadeOut(animationSpec = tween(durationMillis = transitionDurationMs))
                }
            }
        ) {
            composable(route = RoxRoutes.GATE) {
                BifrostGateRoute(
                    gatePreferencesDataStore = deps.gatePreferencesDataStore,
                    connectionState = connectionState,
                    kernelStatus = midgardKernelStatus,
                    reducedMotionEnabled = reducedMotion,
                    hapticsEnabled = hapticsEnabled,
                    allowAutoEnter = allowGateAutoEnter,
                    onConsumeAutoEnter = { allowGateAutoEnter = false },
                    onNavigateToYggdrasil = {
                        allowGateAutoEnter = false
                        deps.activateYggdrasilRealm()
                        navController.navigate(RoxRoutes.SETTINGS) {
                            launchSingleTop = true
                        }
                    },
                    onNavigateToMidgard = {
                        allowGateAutoEnter = false
                        deps.activateMidgardRealm()
                        navController.navigate(RoxRoutes.MIDGARD_HOME) {
                            launchSingleTop = true
                        }
                    }
                )
            }

            composable(route = RoxRoutes.MIDGARD_HOME) {
                MidgardHomeRoute(
                    kernelClient = deps.midgardKernelClient,
                    notebookStore = deps.midgardNotebookStore,
                    datasetStore = deps.midgardDatasetStore,
                    dispatchers = deps.dispatchers,
                    onOpenNotebook = { notebookId ->
                        runCatching { RoxRoutes.midgardNotebookRoute(notebookId) }
                            .onSuccess { route ->
                                navController.navigate(route) {
                                    launchSingleTop = true
                                }
                            }
                            .onFailure { err ->
                                SafeLogger.w(TAG, "Rejected invalid notebook id navigation", err)
                            }
                    },
                    onBackToGate = {
                        allowGateAutoEnter = false
                        val poppedToGate = navController.popBackStack(RoxRoutes.GATE, inclusive = false)
                        if (!poppedToGate) {
                            navController.navigate(RoxRoutes.GATE) {
                                popUpTo(RoxRoutes.MIDGARD_HOME) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }
                )
            }

            composable(
                route = RoxRoutes.MIDGARD_NOTEBOOK_PATTERN,
                arguments = listOf(
                    navArgument(RoxRoutes.MIDGARD_NOTEBOOK_ARG_ID) {
                        type = NavType.StringType
                    }
                )
            ) { backStackEntry ->
                val rawId = backStackEntry.arguments?.getString(RoxRoutes.MIDGARD_NOTEBOOK_ARG_ID)
                val safeId = RoxRoutes.parseMidgardNotebookId(rawId)
                if (safeId == null) {
                    InvalidTerminalRouteScreen(
                        onBack = { navController.popBackStack() }
                    )
                } else {
                    NotebookRoute(
                        notebookId = safeId,
                        notebookStore = deps.midgardNotebookStore,
                        datasetStore = deps.midgardDatasetStore,
                        kernelGateway = deps.midgardKernelClient,
                        dispatchers = deps.dispatchers,
                        memoryStatus = midgardMemoryStatus,
                        onDismissMemoryWarning = deps::dismissMemoryWarning,
                        onOpenMiuiGuide = { showMidgardMiuiGuideDialog = true },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }

            composable(route = RoxRoutes.WORLD) {
                val worldViewModel: WorldViewModel = viewModel(factory = sharedWorldFactory)
                LaunchedEffect(homeDirectoryViewModel, worldViewModel) {
                    homeDirectoryViewModel.createdDirectoryEvents.collect { created ->
                        worldViewModel.onHomeDirectoryCreated(created)
                    }
                }
                LaunchedEffect(homeDirectoryViewModel, worldViewModel) {
                    homeDirectoryViewModel.openCreateSessionAtPathEvents.collect { targetWorkdir ->
                        worldViewModel.onOpenCreateSessionDialog(initialWorkdir = targetWorkdir)
                    }
                }
                WorldRoute(
                    viewModel = worldViewModel,
                    onOpenTerminal = { rawSessionName ->
                        val routeResult = runCatching { RoxRoutes.terminalRoute(rawSessionName) }
                        routeResult
                            .onSuccess { route ->
                                navController.navigate(route) {
                                    launchSingleTop = true
                                }
                            }
                            .onFailure { error ->
                                SafeLogger.w(TAG, "Rejected unsafe terminal session route navigation", error)
                            }
                    },
                    onOpenSettings = {
                        navController.navigate(RoxRoutes.SETTINGS) {
                            launchSingleTop = true
                        }
                    },
                    onOpenSettingsHub = openSettingsHubRoute,
                    hapticFeedback = { cue ->
                        dispatchWorldFeedbackCue(
                            hapticFeedback = hapticFeedback,
                            hapticsController = deps.hapticsController,
                            soundController = deps.soundController,
                            cue = cue
                        )
                    },
                    worldSfxSink = worldSfxSink,
                    activeUploadCount = singleUploadState.totalActiveTransferCount,
                    outboxHighlightAgents = outboxHighlightAgents,
                    outboxReactionPulse = outboxReactionPulse,
                    onOpenSingleUpload = { preferred, agents, statuses ->
                        val defaultTab = when {
                            preferred == null && singleUploadState.totalActiveTransferCount > 0 ->
                                UploadSheetTab.QUEUE
                            preferred == null &&
                                singleUploadState.stagedBatch.isEmpty() &&
                                singleUploadState.savedDownloadHistory.isNotEmpty() ->
                                UploadSheetTab.DOWNLOADS
                            preferred == null && singleUploadState.stagedBatch.isEmpty() ->
                                UploadSheetTab.HISTORY
                            else -> UploadSheetTab.COMPOSER
                        }
                        singleUploadViewModel.openDialog(
                            preferredAgent = preferred,
                            availableAgents = agents,
                            agentStatuses = statuses,
                            initialTab = defaultTab
                        )
                    },
                    onOpenOutbox = { preferred, agents ->
                        outboxViewModel.openDialog(
                            preferredAgent = preferred,
                            availableAgents = agents
                        )
                    },
                    onAgentSnapshotUpdated = { agents, statuses ->
                        knownAgents = agents
                        knownAgentStatuses = statuses
                        deps.updateWorldAgentSnapshot(agents, statuses)
                        singleUploadViewModel.updateKnownAgentSnapshot(agents, statuses)
                        butlerViewModel.updateWorldSnapshot(agents, statuses)
                        outboxViewModel.updateKnownAgents(agents)
                    },
                    onOpenBrowser = openBrowserRoute,
                    activeTunnelCount = activeTunnelCount,
                    butlerSummary = butlerState.summary,
                    onOpenButler = {
                        butlerViewModel.openDialog(
                            availableAgents = knownAgents,
                            agentStatuses = knownAgentStatuses
                        )
                    },
                    onOpenYggdrasil = openYggdrasilRoute,
                    onOpenHomeDirectory = {
                        homeDirectoryViewModel.openDialog()
                    },
                    isRatatoskrBubbleHidden = isRatatoskrBubbleHidden,
                    onHideRatatoskrBubble = {
                        navScope.launch {
                            deps.rosterDataStore.setRatatoskrBubbleHidden(true)
                        }
                    }
                )
            }

            composable(
                route = RoxRoutes.TERMINAL_PATTERN,
                arguments = listOf(
                    navArgument(RoxRoutes.TERMINAL_ARG_SESSION) {
                        type = NavType.StringType
                    }
                )
            ) { backStackEntry ->
                val rawArg = backStackEntry.arguments?.getString(RoxRoutes.TERMINAL_ARG_SESSION)
                val safeSessionName = RoxRoutes.parseTerminalSessionName(rawArg)
                if (safeSessionName == null) {
                    InvalidTerminalRouteScreen(
                        onBack = { navController.popBackStack() }
                    )
                } else {
                    TerminalRoute(
                        sessionName = safeSessionName,
                        sshRepository = deps.sshRepository,
                        onNavigateBack = { navController.popBackStack() },
                        onAttachFileClick = {
                            val mergedAgents = (knownAgents + safeSessionName).distinct()
                            singleUploadViewModel.openDialog(
                                preferredAgent = safeSessionName,
                                availableAgents = mergedAgents,
                                agentStatuses = knownAgentStatuses
                            )
                        },
                        onOpenBrowserClick = openBrowserRoute,
                        activeTunnelCount = activeTunnelCount,
                        onOpenOutboxClick = {
                            val mergedAgents = (knownAgents + safeSessionName).distinct()
                            outboxViewModel.openDialog(
                                preferredAgent = safeSessionName,
                                availableAgents = mergedAgents
                            )
                        },
                        spriteAtlasLoader = deps.spriteAtlasLoader,
                        activeTransferCount = singleUploadState.totalActiveTransferCount,
                        hasOutboxNotification = safeSessionName in outboxHighlightAgents,
                        reducedMotion = reducedMotion
                    )
                }
            }

            composable(route = RoxRoutes.BROWSER) {
                BrowserRoute(
                    viewModel = browserViewModel,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(route = RoxRoutes.YGGDRASIL) {
                val worldPrefs by deps.worldPreferencesDataStore.preferencesFlow
                    .collectAsStateWithLifecycle(initialValue = WorldPreferencesSnapshot())
                val seasonStatus = remember(
                    worldPrefs.seasonAnchorEpochMs,
                    worldPrefs.seasonOverrideMode
                ) {
                    WorldSeasonCalendar.resolveStatus(
                        nowEpochMs = System.currentTimeMillis(),
                        anchorEpochMs = worldPrefs.seasonAnchorEpochMs,
                        overrideMode = worldPrefs.seasonOverrideMode
                    )
                }
                YggdrasilRoute(
                    viewModel = yggdrasilViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    activeSeason = seasonStatus.activeSeason
                )
            }

            composable(route = RoxRoutes.SETTINGS) {
                val stage1ViewModel: Stage1ViewModel = viewModel(factory = sharedSettingsFactory)
                ConnectionSettingsRoute(
                    viewModel = stage1ViewModel,
                    onEnterWorld = {
                        val activeRoute = navController.currentBackStackEntry?.destination?.route
                        if (activeRoute == RoxRoutes.SETTINGS) {
                            val hasPreviousWorld = navController.previousBackStackEntry?.destination?.route ==
                                RoxRoutes.WORLD
                            if (hasPreviousWorld) {
                                navController.popBackStack()
                            } else {
                                navController.navigate(RoxRoutes.WORLD) {
                                    popUpTo(RoxRoutes.SETTINGS) { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        }
                    },
                    onOpenSandbox = {
                        navController.navigate(RoxRoutes.SANDBOX) {
                            launchSingleTop = true
                        }
                    },
                    onOpenSettingsHub = openSettingsHubRoute,
                    onBackToGate = {
                        allowGateAutoEnter = false
                        val poppedToGate = navController.popBackStack(RoxRoutes.GATE, inclusive = false)
                        if (!poppedToGate) {
                            navController.navigate(RoxRoutes.GATE) {
                                launchSingleTop = true
                            }
                        }
                    },
                    reducedMotionEnabled = reducedMotion,
                    spriteAtlasLoader = deps.spriteAtlasLoader
                )
            }

            composable(route = RoxRoutes.SETTINGS_HUB) {
                val settingsHubViewModel: SettingsHubViewModel = viewModel(factory = sharedSettingsHubFactory)
                SettingsHubRoute(
                    viewModel = settingsHubViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenSandbox = {
                        navController.navigate(RoxRoutes.SANDBOX) {
                            launchSingleTop = true
                        }
                    },
                    onRequestIgnoreBatteryOptimizations = onRequestIgnoreBatteryOptimizations
                )
            }

            composable(route = RoxRoutes.SANDBOX) {
                SpriteSandboxScreen(
                    atlasLoader = deps.spriteAtlasLoader,
                    dispatchers = deps.dispatchers,
                    onBack = { navController.popBackStack() }
                )
            }
        }

            if (isWorldTerminalTransitionActive && !transitionController.supportsGpuPixelate) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    transitionController.drawFallbackPixelDissolveOverlay(
                        drawScope = this,
                        progress = transitionProgress.value,
                        direction = transitionDirection
                    )
                }
            }
        }

        if (showBatteryOptDialog) {
            BatteryOptimizationOnboardingDialog(
                onAllowUnrestricted = {
                    showBatteryOptDialog = false
                    deps.markBatteryOptPromptShown()
                    onRequestIgnoreBatteryOptimizations()
                },
                onLater = {
                    showBatteryOptDialog = false
                    deps.markBatteryOptPromptShown()
                }
            )
        }

        if (showMidgardMiuiGuideDialog) {
            MidgardMiuiBatteryGuideDialog(
                onAllowUnrestricted = {
                    showMidgardMiuiGuideDialog = false
                    deps.markMidgardMiuiGuideShown()
                    onRequestIgnoreBatteryOptimizations()
                },
                onOpenAppDetails = {
                    showMidgardMiuiGuideDialog = false
                    deps.markMidgardMiuiGuideShown()
                    onOpenAppDetailsSettings()
                },
                onLater = {
                    showMidgardMiuiGuideDialog = false
                    deps.markMidgardMiuiGuideShown()
                }
            )
        }

        if (singleUploadState.isDialogOpen) {
            SingleUploadDialog(
                uiState = singleUploadState,
                onSelectTab = singleUploadViewModel::selectTab,
                onSelectAgent = singleUploadViewModel::selectTargetAgent,
                onCaptionChanged = singleUploadViewModel::onCaptionChanged,
                onSelectPreset = singleUploadViewModel::updateActiveAgentPreset,
                onCustomTemplateChanged = singleUploadViewModel::updateActiveAgentCustomTemplate,
                onToggleAutoEnter = singleUploadViewModel::updateActiveAgentAutoEnter,
                onToggleUntrustedNotice = singleUploadViewModel::updateActiveAgentUntrustedNotice,
                onSelectNetworkPolicy = singleUploadViewModel::updateNetworkPolicy,
                onToggleResizeImages = singleUploadViewModel::toggleResizeImagesOverride,
                onToggleStripExif = singleUploadViewModel::toggleStripExifOverride,
                onFilesSelected = singleUploadViewModel::onFileUrisSelected,
                onRemoveStagedItem = singleUploadViewModel::removeStagedItem,
                onClearStagedBatch = singleUploadViewModel::clearStagedBatch,
                onEnqueueBatch = singleUploadViewModel::enqueueUploadBatch,
                onConfirmRiskyUpload = singleUploadViewModel::confirmRiskyAndEnqueue,
                onDismissRiskyDialog = singleUploadViewModel::dismissRiskyConfirmation,
                onCancelTask = singleUploadViewModel::cancelTask,
                onRetryTask = singleUploadViewModel::retryTask,
                onRemoveTask = singleUploadViewModel::removeTask,
                onClearFinishedTasks = singleUploadViewModel::clearFinishedTasks,
                onRetrySendToChat = singleUploadViewModel::retrySendToChat,
                onSendEnterNow = singleUploadViewModel::sendEnterToSession,
                onSyncServerInbox = singleUploadViewModel::syncServerInbox,
                onResendHistoryEntry = singleUploadViewModel::resendHistoryEntryToChat,
                onRequestDeleteServerEntry = singleUploadViewModel::requestDeleteServerEntry,
                onConfirmDeleteServerEntry = singleUploadViewModel::confirmDeleteServerEntry,
                onDismissDeleteServerEntry = singleUploadViewModel::dismissDeleteServerEntry,
                onDismissExpiredLocalItem = singleUploadViewModel::dismissExpiredHistoryItem,
                onDismiss = singleUploadViewModel::dismissDialog,
                onCancelDownloadTask = singleUploadViewModel::cancelDownloadTask,
                onRetryDownloadTask = singleUploadViewModel::retryDownloadTask,
                onRemoveDownloadTask = singleUploadViewModel::removeDownloadTask,
                onClearSavedDownloadHistory = singleUploadViewModel::clearSavedDownloadHistory,
                onClearMissingDownloads = singleUploadViewModel::clearMissingSavedDownloadRecords,
                onOpenSavedDownload = { item ->
                    when (val res = ExportShareHelper.openSavedDownload(context, item)) {
                        ExportIntentLaunchResult.Launched -> Unit
                        is ExportIntentLaunchResult.Blocked ->
                            singleUploadViewModel.reportDownloadShareFeedback(res.reason, isError = true)
                        is ExportIntentLaunchResult.Failed ->
                            singleUploadViewModel.reportDownloadShareFeedback(res.reason, isError = true)
                    }
                },
                onShareSavedDownload = { item ->
                    when (val res = ExportShareHelper.shareSavedDownload(context, item)) {
                        ExportIntentLaunchResult.Launched -> Unit
                        is ExportIntentLaunchResult.Blocked ->
                            singleUploadViewModel.reportDownloadShareFeedback(res.reason, isError = true)
                        is ExportIntentLaunchResult.Failed ->
                            singleUploadViewModel.reportDownloadShareFeedback(res.reason, isError = true)
                    }
                },
                onRefreshAgents = singleUploadViewModel::refreshAvailableAgents
            )
        }

        if (outboxState.isDialogOpen) {
            OutboxBrowserDialog(
                uiState = outboxState,
                onSelectTab = outboxViewModel::selectTab,
                onSearchQueryChanged = outboxViewModel::onSearchQueryChanged,
                onSelectTypeFilter = outboxViewModel::selectTypeFilter,
                onCycleSortOrder = outboxViewModel::cycleSortOrder,
                onToggleShowHidden = outboxViewModel::toggleShowHiddenFiles,
                onRefresh = { outboxViewModel.refreshListing(resetPage = false) },
                onCheckMtimeAutoRefresh = outboxViewModel::checkAndRefreshIfModified,
                onNavigateUp = outboxViewModel::navigateUpDirectory,
                onEntryClick = outboxViewModel::onEntryClicked,
                onPreviousPage = outboxViewModel::previousPage,
                onNextPage = outboxViewModel::nextPage,
                onConfirmSensitiveEntry = outboxViewModel::confirmSensitiveEntryDetail,
                onDismissSensitiveConfirm = outboxViewModel::dismissSensitiveConfirm,
                onDismissEntryDetail = outboxViewModel::dismissEntryDetail,
                onDismissErrorOrBanner = outboxViewModel::clearBanner,
                onOpenSettings = {
                    outboxViewModel.dismissDialog()
                    navScope.launch {
                        deps.worldPreferencesDataStore.setSettingsLastTab(SettingsTab.FILE.storageName)
                        openSettingsHubRoute()
                    }
                },
                onDismiss = outboxViewModel::dismissDialog,
                totalActiveTransferCount = singleUploadState.totalActiveTransferCount,
                onOpenTransferQueue = {
                    outboxViewModel.dismissDialog()
                    val tab = if (singleUploadState.totalActiveTransferCount > 0 ||
                        singleUploadState.downloadQueueTasks.isNotEmpty()
                    ) {
                        UploadSheetTab.QUEUE
                    } else {
                        UploadSheetTab.DOWNLOADS
                    }
                    singleUploadViewModel.openDialog(
                        preferredAgent = null,
                        availableAgents = knownAgents,
                        agentStatuses = knownAgentStatuses,
                        initialTab = tab
                    )
                },
                onRequestDownload = outboxViewModel::requestDownloadEntry,
                onConfirmPendingDownload = outboxViewModel::confirmPendingDownload,
                onDismissPendingDownload = outboxViewModel::dismissPendingDownload,
                onOpenSavedDownload = { item ->
                    when (val res = ExportShareHelper.openSavedDownload(context, item)) {
                        ExportIntentLaunchResult.Launched -> Unit
                        is ExportIntentLaunchResult.Blocked ->
                            Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                        is ExportIntentLaunchResult.Failed ->
                            Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                    }
                },
                onShareSavedDownload = { item ->
                    when (val res = ExportShareHelper.shareSavedDownload(context, item)) {
                        ExportIntentLaunchResult.Launched -> Unit
                        is ExportIntentLaunchResult.Blocked ->
                            Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                        is ExportIntentLaunchResult.Failed ->
                            Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                    }
                },
                onLoadMoreTextPreview = outboxViewModel::loadMoreTextPreview,
                onLoadFullResPreview = outboxViewModel::loadFullResolutionPreview,
                onSelectPdfPagePreview = outboxViewModel::selectPdfPage,
                onDismissPreview = outboxViewModel::dismissPreview,
                onToggleSelectionMode = outboxViewModel::toggleSelectionMode,
                onSelectAllEntries = outboxViewModel::selectAllVisibleEntries,
                onClearSelection = outboxViewModel::clearSelection,
                onDownloadSelected = outboxViewModel::requestDownloadSelected,
                onRequestDownloadDirectory = outboxViewModel::requestDownloadDirectory,
                onConfirmFolderRecursive = outboxViewModel::confirmFolderDownloadRecursive,
                onConfirmFolderZip = outboxViewModel::confirmFolderDownloadZip,
                onDismissFolderChoice = outboxViewModel::dismissFolderDownloadChoice,
                onConfirmPendingBatchDownload = outboxViewModel::confirmPendingBatchDownload,
                onDismissPendingBatchDownload = outboxViewModel::dismissPendingBatchDownload,
                onOpenInstructionDialog = outboxViewModel::openOutboxInstructionDialog,
                onSelectInstructionAgent = outboxViewModel::selectInstructionTargetAgent,
                onUpdateInstructionTemplate = outboxViewModel::updateInstructionTemplate,
                onConfirmSendInstruction = {
                    outboxViewModel.confirmSendOutboxInstruction(knownAgentStatuses)
                },
                onDismissInstructionDialog = outboxViewModel::dismissInstructionDialog,
                onRequestDeleteEntry = outboxViewModel::requestDeleteOutboxEntry,
                onConfirmDeleteEntry = outboxViewModel::confirmDeleteOutboxEntry,
                onDismissDeleteEntry = outboxViewModel::dismissDeleteOutboxConfirmation
            )
        }

        if (homeDirectoryState.isDialogOpen) {
            HomeDirectoryBrowserDialog(
                uiState = homeDirectoryState,
                onSearchQueryChanged = homeDirectoryViewModel::onSearchQueryChanged,
                onSelectTypeFilter = homeDirectoryViewModel::selectTypeFilter,
                onCycleSortOrder = homeDirectoryViewModel::cycleSortOrder,
                onToggleShowHidden = homeDirectoryViewModel::toggleShowHiddenFiles,
                onRefresh = { homeDirectoryViewModel.refreshListing(resetPage = false) },
                onNavigateUp = homeDirectoryViewModel::navigateUpDirectory,
                onEntryClick = homeDirectoryViewModel::onEntryClicked,
                onPreviousPage = homeDirectoryViewModel::previousPage,
                onNextPage = homeDirectoryViewModel::nextPage,
                onOpenCreateFolder = homeDirectoryViewModel::openCreateFolderModal,
                onCreateFolderDraftChanged = homeDirectoryViewModel::onCreateFolderDraftChanged,
                onConfirmCreateFolder = homeDirectoryViewModel::confirmCreateFolder,
                onDismissCreateFolder = homeDirectoryViewModel::dismissCreateFolderModal,
                onDismissFileInfo = homeDirectoryViewModel::dismissFileInfo,
                onCreateAgentHere = homeDirectoryViewModel::requestCreateAgentInCurrentDirectory,
                onDismissBanner = homeDirectoryViewModel::clearBanner,
                onDismiss = homeDirectoryViewModel::dismissDialog
            )
        }

        if (butlerState.isDialogOpen) {
            ButlerTodoDialog(
                uiState = butlerState,
                onDismiss = butlerViewModel::closeDialog,
                onToggleTools = butlerViewModel::toggleToolsPanel,
                onCloseTools = butlerViewModel::closeToolsPanel,
                onSelectFilter = butlerViewModel::selectFilter,
                onStartNewDraft = butlerViewModel::startNewDraft,
                onStartEditDraft = butlerViewModel::startEditDraft,
                onCloseEditor = butlerViewModel::closeEditor,
                onDraftTitleChanged = butlerViewModel::updateDraftTitle,
                onDraftNotesChanged = butlerViewModel::updateDraftNotes,
                onDraftPriorityChanged = butlerViewModel::updateDraftPriority,
                onDraftDueAtChanged = butlerViewModel::updateDraftDueAt,
                onApplyQuickDueOffset = butlerViewModel::applyQuickDueOffset,
                onApplyTomorrowMorningDue = butlerViewModel::applyTomorrowMorningDue,
                onDraftLinkedAgentChanged = butlerViewModel::updateDraftLinkedAgent,
                onSaveDraft = butlerViewModel::saveDraft,
                onToggleCompleted = butlerViewModel::toggleCompleted,
                onConfirmAgentTaskDone = butlerViewModel::confirmAgentTaskDone,
                onDismissAgentTaskDone = butlerViewModel::dismissAgentTaskDone,
                onSnooze15Minutes = butlerViewModel::snooze15Minutes,
                onSendToLinkedAgent = butlerViewModel::sendOrQueueTaskToLinkedAgent,
                onEnqueueToAgent = butlerViewModel::enqueueTaskForAgent,
                onCancelQueue = butlerViewModel::cancelTaskQueue,
                onDeleteTodo = butlerViewModel::deleteTodo,
                onClearCompleted = butlerViewModel::clearCompleted,
                onToggleBriefingEnabled = butlerViewModel::setDailyBriefingEnabled,
                onBriefingTimeChanged = butlerViewModel::setDailyBriefingTime,
                onTriggerTestBriefing = butlerViewModel::triggerTestDailyBriefing,
                onSyncWithServer = butlerViewModel::syncWithServer,
                onBuildExportJson = butlerViewModel::buildExportJson,
                onImportJson = butlerViewModel::importFromJson,
                onNotifyMessage = butlerViewModel::notifyUiMessage,
                isBubbleHidden = isRatatoskrBubbleHidden,
                onToggleBubbleHidden = { hidden ->
                    navScope.launch {
                        deps.rosterDataStore.setRatatoskrBubbleHidden(hidden)
                    }
                }
            )
        }
    }
}

@Composable
private fun BatteryOptimizationOnboardingDialog(
    onAllowUnrestricted: () -> Unit,
    onLater: () -> Unit
) {
    Dialog(
        onDismissRequest = onLater,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .widthIn(max = 420.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "MODE PERSISTEN (TERMUX)",
                    color = GrowtopiaGoldTrim,
                    fontSize = 15.sp
                )
                Text(
                    text = "Agar koneksi SSH, sesi terminal, dan tunnel browser localhost tidak dimatikan Android saat Anda berpindah aplikasi atau layar mati, kecualikan YGG (Yggdrasil) dari optimasi baterai (Unrestricted).",
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onLater,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Lewati pengaturan baterai untuk sekarang"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Nanti",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onAllowUnrestricted,
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        rivetColor = GrowtopiaGoldTrim,
                        modifier = Modifier.weight(1.4f),
                        accessibilityLabel = "Izinkan tanpa batas baterai"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Izinkan",
                            color = GrowtopiaGoldTrim,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MidgardMiuiBatteryGuideDialog(
    onAllowUnrestricted: () -> Unit,
    onOpenAppDetails: () -> Unit,
    onLater: () -> Unit
) {
    Dialog(
        onDismissRequest = onLater,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .widthIn(max = 440.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = MidgardEarthBark,
            highlightColor = MidgardLeafBright,
            borderColor = GrowtopiaOutline,
            rivetColor = MidgardLeafBright,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "PANDUAN BATERAI MIUI (POCO M5)",
                    color = MidgardLeafBright,
                    fontSize = 15.sp
                )
                Text(
                    text = "Agar sel Python berat (:midgard_kernel) tidak dimatikan MIUI saat layar mati atau pindah aplikasi:\n" +
                        "1. Atur Battery saver -> No restrictions.\n" +
                        "2. Aktifkan Autostart di Info Aplikasi (opsional, untuk mencegah kill agresif).\n" +
                        "Kernel yang idle > 10 menit di latar belakang tetap otomatis tidur demi hemat RAM.",
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onLater,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(0.9f),
                        accessibilityLabel = "Tutup panduan baterai MIUI"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Nanti",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onOpenAppDetails,
                        containerColor = GrowtopiaTealDark,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        modifier = Modifier.weight(1.2f),
                        accessibilityLabel = "Buka info aplikasi dan Autostart"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Info App",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onAllowUnrestricted,
                        containerColor = MidgardForestDeep,
                        topHighlightColor = MidgardLeafBright,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = MidgardLeafBright,
                        modifier = Modifier.weight(1.3f),
                        accessibilityLabel = "Izinkan baterai tanpa batas"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "No Restrict",
                            color = MidgardLeafBright,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

/**
 * Memetakan [WorldFeedbackCue] ke [SfxId] pasangannya, atau `null` bila cue hanya bergetar tanpa suara.
 */
internal fun soundForWorldCue(cue: WorldFeedbackCue): SfxId? = when (cue) {
    WorldFeedbackCue.PROXIMITY_ENTER -> SfxId.PROXIMITY
    WorldFeedbackCue.INTERACT_TRIGGERED -> SfxId.INTERACT
    WorldFeedbackCue.DOOR_ENTERED -> SfxId.DOOR_ENTER
    WorldFeedbackCue.QUICK_REPLY_SENT -> SfxId.SEND
    WorldFeedbackCue.CONTROL_TICK -> null
    WorldFeedbackCue.AGENT_ATTENTION_ALERT -> SfxId.ALERT_APPROVAL
    WorldFeedbackCue.AGENT_ERROR_ALERT -> SfxId.ALERT_ERROR
    WorldFeedbackCue.AGENT_TASK_DONE -> SfxId.AGENT_DONE
}

internal fun dispatchWorldFeedbackCue(
    hapticFeedback: HapticFeedback,
    hapticsController: RoxHapticsController,
    soundController: RoxSoundController,
    cue: WorldFeedbackCue
) {
    when (cue) {
        WorldFeedbackCue.PROXIMITY_ENTER -> {
            hapticsController.onProximityEnter(hapticFeedback = hapticFeedback, targetAgentKey = null)
        }
        WorldFeedbackCue.INTERACT_TRIGGERED,
        WorldFeedbackCue.DOOR_ENTERED,
        WorldFeedbackCue.QUICK_REPLY_SENT,
        WorldFeedbackCue.CONTROL_TICK -> {
            hapticsController.onExtraKeyPress(hapticFeedback = hapticFeedback)
        }
        WorldFeedbackCue.AGENT_ATTENTION_ALERT -> {
            hapticsController.onAgentStatusAlert(
                hapticFeedback = hapticFeedback,
                agentKey = "world_attention",
                status = AgentStatus.WAITING_APPROVAL
            )
        }
        WorldFeedbackCue.AGENT_ERROR_ALERT -> {
            hapticsController.onAgentStatusAlert(
                hapticFeedback = hapticFeedback,
                agentKey = "world_attention",
                status = AgentStatus.ERROR
            )
        }
        WorldFeedbackCue.AGENT_TASK_DONE -> Unit
    }
    soundForWorldCue(cue)?.let { sfxId ->
        soundController.play(sfxId)
    }
}

@Composable
private fun InvalidTerminalRouteScreen(onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RoxBgVoid)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = RoxSurface,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, RoxBorderSubtle)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Rute sesi terminal tidak valid",
                    color = RoxAccentCrimson,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Nama sesi tmux ditolak oleh filter keamanan karakter.",
                    color = RoxTextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                Button(
                    onClick = onBack,
                    colors = ButtonDefaults.buttonColors(containerColor = RoxAccentCrimson)
                ) {
                    Text(text = "Kembali ke Ruangan")
                }
            }
        }
    }
}

private const val TAG = "RoxTermNavHost"
private const val LAND_MAX_FALL_SPEED = 480f
