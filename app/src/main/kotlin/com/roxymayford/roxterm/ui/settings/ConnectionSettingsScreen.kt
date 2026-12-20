package com.roxymayford.roxterm.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.roxymayford.roxterm.BuildConfig
import com.roxymayford.roxterm.audio.PanelSfxEffect
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.AgentSession
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.HostKeyMismatchInfo
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.PaletteVariant
import com.roxymayford.roxterm.domain.model.ProjectDirectory
import com.roxymayford.roxterm.domain.model.ProjectDirectoryResolver
import com.roxymayford.roxterm.domain.model.SshKeyIdentity
import com.roxymayford.roxterm.ui.theme.GrowtopiaAmberAction
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimson
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldDeep
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaHudScrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphire
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphireLight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodLight
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodMid
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxStatusIdle
import com.roxymayford.roxterm.ui.theme.RoxStatusWorking
import com.roxymayford.roxterm.ui.theme.RoxTermTheme
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.WorldMovementMath
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaStatusShapeIcon
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import com.roxymayford.roxterm.ui.world.hud.HudShapeKind
import com.roxymayford.roxterm.ui.world.hud.ProjectDirectoryPickerSection
import com.roxymayford.roxterm.ui.world.render.CharacterRenderer
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasLoader
import com.roxymayford.roxterm.ui.world.render.WorldSpriteBundle
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CancellationException

private const val LOGIN_SCREEN_TAG = "GrowtopiaLoginScreen"

private val LOGIN_SKY_BANDS = arrayOf(
    Color(0xFF120D18),
    Color(0xFF1B1224),
    Color(0xFF261728),
    Color(0xFF331D34),
    Color(0xFF42233C)
)
private val LOGIN_TOWER_POSITIONS = floatArrayOf(0.08f, 0.30f, 0.56f, 0.80f)
private val LOGIN_TOWER_WIDTHS = floatArrayOf(46f, 34f, 52f, 40f)
private val LOGIN_TOWER_HEIGHTS = floatArrayOf(118f, 88f, 128f, 102f)

/**
 * Rute stateful layar Login & Pengaturan SSH bergaya Growtopia *Hell Kingdom* yang langsung
 * tampil tanpa intro, mengisi otomatis profil terakhir dari Vault, serta otomatis masuk ke
 * Dunia 2D ketika koneksi SSH berhasil.
 */
@Composable
fun ConnectionSettingsRoute(
    viewModel: Stage1ViewModel,
    onEnterWorld: () -> Unit = {},
    onOpenSandbox: () -> Unit = {},
    onOpenSettingsHub: () -> Unit = {},
    onBackToGate: () -> Unit = {},
    reducedMotionEnabled: Boolean = false,
    spriteAtlasLoader: SpriteAtlasLoader? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val currentOnEnterWorld by rememberUpdatedState(onEnterWorld)
    var spriteBundle by remember { mutableStateOf<WorldSpriteBundle?>(null) }

    LaunchedEffect(context, spriteAtlasLoader) {
        try {
            val loader = spriteAtlasLoader ?: SpriteAtlasLoader(DefaultAppDispatchers)
            spriteBundle = loader.loadWorldBundle(context)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(LOGIN_SCREEN_TAG, "Gagal memuat sprite dekorasi layar login: ${ex.message}")
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                LoginUiEffect.EnterWorld -> currentOnEnterWorld()
            }
        }
    }

    ConnectionSettingsScreen(
        uiState = uiState,
        spriteBundle = spriteBundle,
        reducedMotionEnabled = reducedMotionEnabled,
        onHostChanged = viewModel::onHostChanged,
        onPortChanged = viewModel::onPortChanged,
        onUsernameChanged = viewModel::onUsernameChanged,
        onGenerateOrLoadKey = viewModel::onGenerateOrLoadKey,
        onCopyPublicKey = { publicKey ->
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("YGG SSH Public Key", publicKey))
            viewModel.onNotifyPublicKeyCopied()
        },
        onImportPrivateKey = viewModel::onImportPrivateKey,
        onConnectClicked = viewModel::onConnectClicked,
        onDisconnectClicked = viewModel::onDisconnectClicked,
        onEnterWorld = onEnterWorld,
        onOpenSandbox = onOpenSandbox,
        onOpenSettingsHub = onOpenSettingsHub,
        onBackToGate = onBackToGate,
        onTrustHostKey = viewModel::onTrustPendingHostKeyAndConnect,
        onDismissHostKeyDialog = viewModel::onDismissHostKeyDialog,
        onResetHostKeyPin = viewModel::onResetHostKeyPinAndDisconnect,
        onRefreshSessions = viewModel::onRefreshSessions,
        onRefreshProjectDirectories = viewModel::onRefreshProjectDirectories,
        onCreateSession = viewModel::onCreateSession,
        onSendInput = viewModel::onSendInputToSession,
        onCaptureSession = viewModel::onCaptureSession,
        onKillSession = viewModel::onKillSession,
        onDismissCapturePreview = viewModel::onDismissCapturePreview,
        onDismissBanner = viewModel::onClearMessages
    )
}

/**
 * Layar Login *stateless* & preview-friendly bergaya Growtopia *Hell Kingdom* dengan latar kastil
 * piksel obsidian-api, logo mahkota piksel, panel login kayu/obsidian berbingkai paku keling emas,
 * vault SSH Key ringkas, serta dialog TOFU dan pengelola sesi `tmux` bergaya Growtopia.
 */
@Composable
fun ConnectionSettingsScreen(
    uiState: Stage1UiState,
    onHostChanged: (String) -> Unit,
    onPortChanged: (String) -> Unit,
    onUsernameChanged: (String) -> Unit,
    onGenerateOrLoadKey: () -> Unit,
    onCopyPublicKey: (String) -> Unit,
    onImportPrivateKey: (String, String?) -> Unit,
    onConnectClicked: () -> Unit,
    onDisconnectClicked: () -> Unit,
    onTrustHostKey: (HostKeyPin) -> Unit,
    onDismissHostKeyDialog: () -> Unit,
    onResetHostKeyPin: (String, Int) -> Unit,
    onRefreshSessions: () -> Unit,
    onCreateSession: (String, String) -> Unit,
    onSendInput: (String, String) -> Unit,
    onCaptureSession: (String) -> Unit,
    onKillSession: (String) -> Unit,
    onDismissCapturePreview: () -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier,
    spriteBundle: WorldSpriteBundle? = null,
    reducedMotionEnabled: Boolean = false,
    onEnterWorld: () -> Unit = {},
    onOpenSandbox: () -> Unit = {},
    onOpenSettingsHub: () -> Unit = {},
    onBackToGate: () -> Unit = {},
    onRefreshProjectDirectories: () -> Unit = {}
) {
    var showImportDialog by remember { mutableStateOf(false) }
    var showTmuxManagerDialog by remember { mutableStateOf(false) }
    var showNewSessionDialog by remember { mutableStateOf(false) }
    var quickCommandTarget by remember { mutableStateOf<String?>(null) }

    val focusManager = LocalFocusManager.current
    val isConnected = uiState.connectionState is ConnectionState.Connected

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(GrowtopiaOutline)
    ) {
        SevenSinsRealmLoginBackdrop(
            spriteBundle = spriteBundle,
            reducedMotion = reducedMotionEnabled,
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 430.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start
                ) {
                    GrowtopiaWoodButton(
                        onClick = onBackToGate,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        accessibilityLabel = "Kembali ke Bifröst Gate"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "← GATE",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                }

                GrowtopiaHellTitleHeader()

                GrowtopiaFramePanel(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = GrowtopiaHudScrim,
                    bevelColor = GrowtopiaWoodDark,
                    highlightColor = GrowtopiaWoodLight,
                    borderColor = GrowtopiaOutline,
                    rivetColor = GrowtopiaGoldBorder,
                    accentRimColor = if (isConnected) GrowtopiaEmeraldOnline.copy(alpha = 0.7f) else null,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LoginStatusStrip(
                            connectionState = uiState.connectionState,
                            isBusy = uiState.isBusy,
                            onDisconnectClicked = onDisconnectClicked,
                            onOpenOptions = onOpenSettingsHub
                        )

                        if (uiState.errorMessage != null || uiState.infoMessage != null) {
                            LoginNoticeBanner(
                                infoMessage = uiState.infoMessage,
                                errorMessage = uiState.errorMessage,
                                onDismiss = onDismissBanner
                            )
                        }

                        GrowtopiaPixelInputField(
                            label = "SERVER / HOST IP",
                            value = uiState.hostInput,
                            placeholder = "100.x.x.x atau server.ts.net",
                            onValueChange = onHostChanged,
                            enabled = !uiState.isBusy,
                            imeAction = ImeAction.Next,
                            onImeAction = { focusManager.moveFocus(FocusDirection.Next) }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GrowtopiaPixelInputField(
                                label = "USERNAME",
                                value = uiState.usernameInput,
                                placeholder = "ubuntu",
                                onValueChange = onUsernameChanged,
                                enabled = !uiState.isBusy,
                                imeAction = ImeAction.Next,
                                onImeAction = { focusManager.moveFocus(FocusDirection.Next) },
                                modifier = Modifier.weight(1f)
                            )
                            GrowtopiaPixelInputField(
                                label = "PORT",
                                value = uiState.portInput,
                                placeholder = "22",
                                onValueChange = onPortChanged,
                                enabled = !uiState.isBusy,
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done,
                                onImeAction = {
                                    focusManager.clearFocus()
                                    if (!isConnected) onConnectClicked() else onEnterWorld()
                                },
                                modifier = Modifier.width(96.dp)
                            )
                        }

                        SshKeyCompactStrip(
                            keyAlias = uiState.keyAlias,
                            keyIdentity = uiState.keyIdentity,
                            isBusy = uiState.isBusy,
                            onGenerateOrLoadKey = onGenerateOrLoadKey,
                            onCopyPublicKey = onCopyPublicKey,
                            onOpenImportDialog = { showImportDialog = true }
                        )

                        if (isConnected) {
                            GrowtopiaWoodButton(
                                onClick = onEnterWorld,
                                containerColor = GrowtopiaEmeraldDeep,
                                topHighlightColor = GrowtopiaEmeraldOnline,
                                bottomShadowColor = GrowtopiaTealDark,
                                rivetColor = GrowtopiaGoldTrim,
                                modifier = Modifier.fillMaxWidth(),
                                accessibilityLabel = "Masuk ke dunia 2D Hell Kingdom"
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = "MASUK KE DUNIA",
                                    color = GrowtopiaBubbleWhite,
                                    fontSize = 15.sp
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GrowtopiaWoodButton(
                                    onClick = onConnectClicked,
                                    enabled = !uiState.isBusy,
                                    containerColor = GrowtopiaAmberAction,
                                    topHighlightColor = GrowtopiaGoldBorder,
                                    bottomShadowColor = GrowtopiaCrimsonDark,
                                    rivetColor = null,
                                    modifier = Modifier.weight(1f),
                                    accessibilityLabel = "Sambung ulang SSH dengan profil saat ini"
                                ) {
                                    GrowtopiaOutlinedPixelText(
                                        text = if (uiState.isBusy) "MENGHUBUNGKAN..." else "Sambung Ulang",
                                        color = GrowtopiaBubbleWhite,
                                        fontSize = 12.sp
                                    )
                                }

                                GrowtopiaWoodButton(
                                    onClick = {
                                        onRefreshSessions()
                                        showTmuxManagerDialog = true
                                    },
                                    enabled = !uiState.isBusy,
                                    containerColor = GrowtopiaSapphire,
                                    topHighlightColor = GrowtopiaSapphireLight,
                                    bottomShadowColor = GrowtopiaPanelBg,
                                    rivetColor = null,
                                    modifier = Modifier.weight(1f),
                                    accessibilityLabel = "Buka daftar sesi tmux"
                                ) {
                                    GrowtopiaOutlinedPixelText(
                                        text = "Sesi tmux (${uiState.sessions.size})",
                                        color = GrowtopiaBubbleWhite,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        } else {
                            GrowtopiaWoodButton(
                                onClick = {
                                    focusManager.clearFocus()
                                    onConnectClicked()
                                },
                                enabled = !uiState.isBusy,
                                containerColor = GrowtopiaAmberAction,
                                topHighlightColor = GrowtopiaGoldBorder,
                                bottomShadowColor = GrowtopiaCrimsonDark,
                                rivetColor = GrowtopiaGoldTrim,
                                modifier = Modifier.fillMaxWidth(),
                                accessibilityLabel = "Hubungkan SSH dan masuk ke dunia 2D"
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = if (uiState.isBusy) "MENGHUBUNGKAN..." else "HUBUNGKAN & PLAY",
                                    color = GrowtopiaBubbleWhite,
                                    fontSize = 15.sp
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GrowtopiaWoodButton(
                                    onClick = onEnterWorld,
                                    containerColor = GrowtopiaWoodMid,
                                    topHighlightColor = GrowtopiaWoodLight,
                                    bottomShadowColor = GrowtopiaWoodDark,
                                    rivetColor = GrowtopiaGoldBorder,
                                    modifier = Modifier.weight(1f),
                                    accessibilityLabel = "Masuk ke dunia 2D tanpa koneksi SSH"
                                ) {
                                    GrowtopiaOutlinedPixelText(
                                        text = "Masuk Offline",
                                        color = GrowtopiaBubbleWhite,
                                        fontSize = 12.sp
                                    )
                                }

                                GrowtopiaWoodButton(
                                    onClick = onOpenSandbox,
                                    containerColor = GrowtopiaSapphire,
                                    topHighlightColor = GrowtopiaSapphireLight,
                                    bottomShadowColor = GrowtopiaPanelBg,
                                    rivetColor = null,
                                    modifier = Modifier.weight(1f),
                                    accessibilityLabel = "Buka sandbox animasi sprite"
                                ) {
                                    GrowtopiaOutlinedPixelText(
                                        text = "Sandbox",
                                        color = GrowtopiaBubbleWhite,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    when (val conn = uiState.connectionState) {
        is ConnectionState.AwaitingHostKeyTrust -> {
            TofuTrustDialog(
                pin = conn.pendingPin,
                onTrust = { onTrustHostKey(conn.pendingPin) },
                onReject = onDismissHostKeyDialog
            )
        }
        is ConnectionState.HostKeyMismatch -> {
            HostKeyMismatchDialog(
                info = conn.info,
                onResetPin = { onResetHostKeyPin(conn.info.host, conn.info.port) },
                onDismiss = onDismissHostKeyDialog
            )
        }
        else -> Unit
    }

    if (showImportDialog) {
        ImportPrivateKeyDialog(
            onImport = { pem, pass ->
                showImportDialog = false
                onImportPrivateKey(pem, pass)
            },
            onDismiss = { showImportDialog = false }
        )
    }

    if (showTmuxManagerDialog && isConnected) {
        TmuxManagerDialog(
            sessions = uiState.sessions,
            isBusy = uiState.isBusy,
            onRefresh = onRefreshSessions,
            onOpenNewSession = {
                onRefreshProjectDirectories()
                showNewSessionDialog = true
            },
            onCapture = onCaptureSession,
            onOpenSend = { name -> quickCommandTarget = name },
            onKill = onKillSession,
            onDismiss = { showTmuxManagerDialog = false }
        )
    }

    if (showNewSessionDialog) {
        NewSessionDialog(
            projectDirectories = uiState.projectDirectories,
            isLoadingProjectDirectories = uiState.isLoadingProjectDirectories,
            projectDirectoriesError = uiState.projectDirectoriesError,
            isConnected = isConnected,
            existingSessionNames = uiState.sessions.map { it.sessionName },
            onRefreshProjectDirectories = onRefreshProjectDirectories,
            onCreate = { name, workdir ->
                showNewSessionDialog = false
                onCreateSession(name, workdir)
            },
            onDismiss = { showNewSessionDialog = false }
        )
    }

    val target = quickCommandTarget
    if (target != null) {
        QuickSendDialog(
            sessionName = target,
            onSend = { cmd ->
                quickCommandTarget = null
                onSendInput(target, cmd)
            },
            onDismiss = { quickCommandTarget = null }
        )
    }

    val captured = uiState.capturedPreview
    val capturedName = uiState.capturedSessionName
    if (captured != null && capturedName != null) {
        CapturePreviewDialog(
            sessionName = capturedName,
            output = captured,
            onDismiss = onDismissCapturePreview
        )
    }
}

@Composable
private fun SevenSinsRealmLoginBackdrop(
    spriteBundle: WorldSpriteBundle?,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val elapsedMsTick = remember { mutableLongStateOf(0L) }
    var isStarted by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isStarted = true
                Lifecycle.Event.ON_STOP -> isStarted = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isStarted, reducedMotion) {
        if (!isStarted || reducedMotion) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                    return@withFrameNanos
                }
                val dtMs = ((frameNanos - lastNanos) / 1_000_000L).coerceIn(1L, 66L)
                lastNanos = frameNanos
                elapsedMsTick.longValue = elapsedMsTick.longValue + dtMs
            }
        }
    }

    Canvas(modifier = modifier) {
        val elapsedMs = elapsedMsTick.longValue
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        // Skala piksel bulat agar latar kastil obsidian & sprite tetap tajam seperti game Growtopia.
        val scale = floor(w / 320f).toInt().coerceIn(2, 5).toFloat()
        val logicalW = w / scale
        val logicalH = h / scale

        // Langit malam obsidian-ungu bertingkat (stepped pixel bands tanpa gradasi kabur).
        val skyBottomY = h * 0.78f
        val bandH = skyBottomY / LOGIN_SKY_BANDS.size
        for (i in LOGIN_SKY_BANDS.indices) {
            drawRect(
                color = LOGIN_SKY_BANDS[i],
                topLeft = Offset(0f, i * bandH),
                size = Size(w, bandH + 2f)
            )
        }

        // Siluet benteng kastil obsidian & menara jauh di cakrawala.
        val floorWorldY = logicalH - 38f
        val castleSilhouette = Color(0xFF1A1120)
        val castleHighlight = Color(0xFF352C47)
        for (i in LOGIN_TOWER_POSITIONS.indices) {
            val tx = (logicalW * LOGIN_TOWER_POSITIONS[i]).roundToInt() * scale
            val tw = LOGIN_TOWER_WIDTHS[i] * scale
            val th = LOGIN_TOWER_HEIGHTS[i] * scale
            val topY = (floorWorldY * scale) - th
            drawRect(castleSilhouette, Offset(tx, topY), Size(tw, th))
            drawRect(castleSilhouette, Offset(tx, topY - 8f * scale), Size(10f * scale, 8f * scale))
            drawRect(castleSilhouette, Offset(tx + tw - 10f * scale, topY - 8f * scale), Size(10f * scale, 8f * scale))
            drawRect(castleHighlight, Offset(tx, topY), Size(tw, 2f * scale))
        }

        // Awan bara piksel bergerak lambat.
        val driftPx = if (reducedMotion) 0f else ((elapsedMs * 0.008f) % (logicalW + 80f))
        drawPixelCloud(
            x = ((driftPx - 40f) % (logicalW + 80f)) * scale,
            y = (logicalH * 0.14f).roundToInt() * scale,
            scale = scale,
            baseColor = Color(0xFF38223A),
            rimColor = Color(0xFF584E6E)
        )
        drawPixelCloud(
            x = (((driftPx + logicalW * 0.55f) - 40f) % (logicalW + 80f)) * scale,
            y = (logicalH * 0.24f).roundToInt() * scale,
            scale = scale,
            baseColor = Color(0xFF2B1D42),
            rimColor = Color(0xFF5E3696)
        )

        // Lantai obsidian & kolam lava di kaki layar (di bawah kartu login).
        val floorScreenY = (floorWorldY * scale).roundToInt().toFloat()
        drawRect(
            color = Color(0xFF120D18),
            topLeft = Offset(0f, floorScreenY - 2f * scale),
            size = Size(w, h - floorScreenY + 2f * scale)
        )
        drawRect(
            color = Color(0xFF5E3696),
            topLeft = Offset(0f, floorScreenY),
            size = Size(w, 4f * scale)
        )
        drawRect(
            color = Color(0xFF2B1D42),
            topLeft = Offset(0f, floorScreenY + 4f * scale),
            size = Size(w, h - floorScreenY)
        )

        // Pola bata bedrock piksel sederhana di lantai bawah.
        val brickW = 24f * scale
        val brickCols = (w / brickW).toInt() + 2
        for (c in 0 until brickCols) {
            val bx = c * brickW
            drawRect(
                color = Color(0xFF120D18),
                topLeft = Offset(bx, floorScreenY + 4f * scale),
                size = Size(scale, 18f * scale)
            )
            drawRect(
                color = Color(0xFF352C47),
                topLeft = Offset(bx + 2f * scale, floorScreenY + 8f * scale),
                size = Size(brickW - 6f * scale, 2f * scale)
            )
        }

        // Kolam lava kecil beranimasi di tengah lantai bawah.
        val lavaW = 64f * scale
        val lavaX = ((w - lavaW) * 0.5f).roundToInt().toFloat()
        val lavaFlicker = if (reducedMotion) 0f else sin(elapsedMs * 0.005).toFloat()
        drawRect(Color(0xFF9E1638), Offset(lavaX, floorScreenY), Size(lavaW, 10f * scale))
        drawRect(
            Color(0xFFFF6A1A),
            Offset(lavaX + 4f * scale, floorScreenY),
            Size(lavaW - 8f * scale, (5f + lavaFlicker) * scale)
        )
        drawRect(
            Color(0xFFFFC82E),
            Offset(lavaX + 10f * scale, floorScreenY),
            Size(lavaW - 20f * scale, 2f * scale)
        )

        // Obor piksel di sisi kiri & kanan lantai.
        drawBackdropTorch(
            x = 24f * scale,
            floorY = floorScreenY,
            scale = scale,
            elapsedMs = elapsedMs,
            reducedMotion = reducedMotion
        )
        drawBackdropTorch(
            x = w - 28f * scale,
            floorY = floorScreenY,
            scale = scale,
            elapsedMs = elapsedMs + 400L,
            reducedMotion = reducedMotion
        )

        // Karakter Devil & Bot berdiri di panggung lantai Hell Kingdom apabila atlas sudah termuat.
        if (spriteBundle != null) {
            CharacterRenderer.drawWorldLockProp(
                drawScope = this,
                tileset = spriteBundle.tileset,
                lockX = logicalW * 0.14f,
                lockY = floorWorldY,
                cameraOriginX = 0f,
                cameraOriginY = 0f,
                worldScale = scale
            )

            val devil = spriteBundle.characters["devil"]
            if (devil != null) {
                CharacterRenderer.drawCharacter(
                    drawScope = this,
                    loaded = devil,
                    worldX = logicalW * 0.28f,
                    worldY = floorWorldY,
                    cameraOriginX = 0f,
                    cameraOriginY = 0f,
                    worldScale = scale,
                    facingRight = true,
                    animName = "idle",
                    animElapsedMs = elapsedMs,
                    status = AgentStatus.IDLE,
                    skin = CharacterSkin.DEVIL,
                    paletteVariant = PaletteVariant.DEFAULT,
                    isHighlighted = false,
                    reduceFlashing = reducedMotion
                )
            }

            val sloth = spriteBundle.characterForSkin(CharacterSkin.ENGINEER)
            if (sloth != null) {
                CharacterRenderer.drawCharacter(
                    drawScope = this,
                    loaded = sloth,
                    worldX = logicalW * 0.74f,
                    worldY = floorWorldY,
                    cameraOriginX = 0f,
                    cameraOriginY = 0f,
                    worldScale = scale,
                    facingRight = false,
                    animName = "idle",
                    animElapsedMs = elapsedMs,
                    status = AgentStatus.WORKING,
                    skin = CharacterSkin.ENGINEER,
                    paletteVariant = PaletteVariant.DEFAULT,
                    isHighlighted = false,
                    reduceFlashing = reducedMotion
                )
            }
        }
    }
}

private fun DrawScope.drawPixelCloud(
    x: Float,
    y: Float,
    scale: Float,
    baseColor: Color,
    rimColor: Color
) {
    drawRect(baseColor, Offset(x + 8f * scale, y), Size(32f * scale, 10f * scale))
    drawRect(baseColor, Offset(x, y + 4f * scale), Size(48f * scale, 8f * scale))
    drawRect(rimColor, Offset(x + 10f * scale, y), Size(28f * scale, 2f * scale))
}

private fun DrawScope.drawBackdropTorch(
    x: Float,
    floorY: Float,
    scale: Float,
    elapsedMs: Long,
    reducedMotion: Boolean
) {
    val flicker = if (reducedMotion) 0f else sin(elapsedMs * 0.011).toFloat()
    val poleH = 26f * scale
    drawRect(Color(0xFF120D18), Offset(x - scale, floorY - poleH), Size(6f * scale, poleH))
    drawRect(Color(0xFF6A4131), Offset(x, floorY - poleH + scale), Size(4f * scale, poleH - scale))
    drawRect(
        Color(0xFFE6253A),
        Offset(x - 2f * scale, floorY - poleH - (8f + flicker * 2f) * scale),
        Size(8f * scale, (8f + flicker * 2f) * scale)
    )
    drawRect(
        Color(0xFFFF6A1A),
        Offset(x - scale, floorY - poleH - (6f + flicker) * scale),
        Size(6f * scale, (6f + flicker) * scale)
    )
    drawRect(
        Color(0xFFFFF394),
        Offset(x + scale, floorY - poleH - 3f * scale),
        Size(2f * scale, 3f * scale)
    )
}

@Composable
private fun GrowtopiaHellTitleHeader() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Canvas(modifier = Modifier.size(22.dp)) {
                val u = (size.minDimension / 5f).coerceAtLeast(2f)
                drawRect(GrowtopiaOutline, Offset(0f, u), Size(5f * u, 4f * u))
                drawRect(GrowtopiaGoldBorder, Offset(0f, u), Size(u, 3f * u))
                drawRect(GrowtopiaGoldBorder, Offset(2f * u, 0f), Size(u, 4f * u))
                drawRect(GrowtopiaGoldBorder, Offset(4f * u, u), Size(u, 3f * u))
                drawRect(GrowtopiaGoldBorder, Offset(0f, 3f * u), Size(5f * u, u))
                drawRect(GrowtopiaCrimson, Offset(2f * u, 3f * u), Size(u, u))
            }
            GrowtopiaOutlinedPixelText(
                text = "YGG",
                color = GrowtopiaGoldTrim,
                outlineColor = GrowtopiaOutline,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                outlineOffset = 2.dp
            )
        }
        GrowtopiaFramePanel(
            containerColor = GrowtopiaSlotBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = null,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
        ) {
            GrowtopiaOutlinedPixelText(
                text = "YGGDRASIL • SEVEN SINS REALM • v${BuildConfig.VERSION_NAME.removeSuffix("-debug")}",
                color = GrowtopiaGoldBorder,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun LoginStatusStrip(
    connectionState: ConnectionState,
    isBusy: Boolean,
    onDisconnectClicked: () -> Unit,
    onOpenOptions: () -> Unit
) {
    val (label, shape, accentColor) = when (connectionState) {
        ConnectionState.Disconnected -> Triple("SIAP HUBUNGKAN", HudShapeKind.SQUARE, RoxStatusIdle)
        is ConnectionState.Connecting -> Triple("MENGHUBUNGKAN...", HudShapeKind.TRIANGLE, GrowtopiaGoldBorder)
        is ConnectionState.AwaitingHostKeyTrust -> Triple("VERIFIKASI HOST KEY", HudShapeKind.TRIANGLE, GrowtopiaGoldBorder)
        is ConnectionState.HostKeyMismatch -> Triple("HOST KEY BERUBAH!", HudShapeKind.CROSS, RoxStatusError)
        is ConnectionState.Connected -> {
            val lat = connectionState.serverLatencyMs?.let { " (${it}ms)" }.orEmpty()
            Triple("ONLINE • ${connectionState.hostLabel}$lat", HudShapeKind.DIAMOND, GrowtopiaEmeraldOnline)
        }
        is ConnectionState.Reconnecting -> Triple("ULANG #${connectionState.attempt}...", HudShapeKind.TRIANGLE, RoxStatusApproval)
        is ConnectionState.Failed -> Triple("GAGAL: ${connectionState.reason}", HudShapeKind.CROSS, RoxStatusError)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier.weight(1f),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaPanelBevel,
            highlightColor = accentColor.copy(alpha = 0.8f),
            borderColor = GrowtopiaOutline,
            rivetColor = null,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GrowtopiaStatusShapeIcon(
                    shape = shape,
                    color = accentColor,
                    size = 10.dp
                )
                Text(
                    text = if (isBusy && connectionState is ConnectionState.Disconnected) "MEMPROSES..." else label,
                    color = RoxTextPrimary,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (connectionState is ConnectionState.Connected) {
            GrowtopiaWoodButton(
                onClick = onDisconnectClicked,
                containerColor = GrowtopiaCrimsonDark,
                topHighlightColor = GrowtopiaCrimson,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                accessibilityLabel = "Putuskan koneksi SSH"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Putus",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 12.sp
                )
            }
        }

        GrowtopiaWoodButton(
            onClick = onOpenOptions,
            containerColor = GrowtopiaPanelBevel,
            topHighlightColor = GrowtopiaPanelHighlight,
            bottomShadowColor = GrowtopiaPanelBg,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            accessibilityLabel = "Buka opsi keepalive dan aksesibilitas"
        ) {
            GrowtopiaOutlinedPixelText(
                text = "Opsi",
                color = GrowtopiaGoldTrim,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun LoginNoticeBanner(
    infoMessage: String?,
    errorMessage: String?,
    onDismiss: () -> Unit
) {
    val isError = errorMessage != null
    val accent = if (isError) GrowtopiaCrimson else GrowtopiaEmeraldOnline
    val bg = if (isError) Color(0xFF381220) else Color(0xFF152D2B)

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = bg,
        bevelColor = if (isError) GrowtopiaCrimsonDark else GrowtopiaTealDark,
        highlightColor = accent,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        accentRimColor = accent,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GrowtopiaStatusShapeIcon(
                shape = if (isError) HudShapeKind.CROSS else HudShapeKind.DIAMOND,
                color = accent,
                size = 11.dp
            )
            Text(
                text = errorMessage ?: infoMessage.orEmpty(),
                color = GrowtopiaBubbleWhite,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            GrowtopiaWoodButton(
                onClick = onDismiss,
                containerColor = GrowtopiaPanelBevel,
                topHighlightColor = GrowtopiaPanelHighlight,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                accessibilityLabel = "Tutup pemberitahuan"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "OK",
                    color = GrowtopiaGoldTrim,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
internal fun GrowtopiaPixelInputField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    maxLines: Int = 1,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: () -> Unit = {},
    visualTransformation: VisualTransformation = VisualTransformation.None
) {
    var isFocused by remember { mutableStateOf(false) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        GrowtopiaOutlinedPixelText(
            text = label,
            color = GrowtopiaGoldTrim,
            fontSize = 11.sp
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .background(GrowtopiaOutline)
                .border(
                    width = 2.dp,
                    color = if (isFocused) GrowtopiaGoldBorder else GrowtopiaPanelHighlight
                )
                .padding(horizontal = 10.dp, vertical = 12.dp),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = singleLine,
                maxLines = maxLines,
                textStyle = TextStyle(
                    color = GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp
                ),
                cursorBrush = SolidColor(GrowtopiaGoldBorder),
                visualTransformation = visualTransformation,
                keyboardOptions = KeyboardOptions(
                    keyboardType = keyboardType,
                    imeAction = imeAction
                ),
                keyboardActions = KeyboardActions(
                    onNext = { onImeAction() },
                    onDone = { onImeAction() },
                    onGo = { onImeAction() }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { isFocused = it.isFocused }
            )
        }
    }
}

@Composable
private fun SshKeyCompactStrip(
    keyAlias: String,
    keyIdentity: SshKeyIdentity?,
    isBusy: Boolean,
    onGenerateOrLoadKey: () -> Unit,
    onCopyPublicKey: (String) -> Unit,
    onOpenImportDialog: () -> Unit
) {
    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = GrowtopiaSlotBg,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = GrowtopiaPanelHighlight,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "VAULT KEY ($keyAlias)",
                    color = GrowtopiaGoldTrim,
                    fontSize = 11.sp
                )
                Text(
                    text = if (keyIdentity != null) keyIdentity.algorithm else "Belum ada kunci",
                    color = if (keyIdentity != null) GrowtopiaEmeraldOnline else RoxStatusApproval,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }

            if (keyIdentity != null) {
                Text(
                    text = keyIdentity.sha256Fingerprint,
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = "Buat Ed25519 otomatis atau impor PEM sebelum login.",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 2
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GrowtopiaWoodButton(
                    onClick = onGenerateOrLoadKey,
                    enabled = !isBusy,
                    containerColor = GrowtopiaSapphire,
                    topHighlightColor = GrowtopiaSapphireLight,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                    accessibilityLabel = if (keyIdentity == null) "Buat kunci SSH Ed25519" else "Periksa kunci SSH"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = if (keyIdentity == null) "Buat Key" else "Cek Key",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp
                    )
                }

                if (keyIdentity != null) {
                    GrowtopiaWoodButton(
                        onClick = { onCopyPublicKey(keyIdentity.openSshPublicKey) },
                        containerColor = GrowtopiaTealDark,
                        topHighlightColor = GrowtopiaTealTrim,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Salin kunci publik SSH"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Salin Pub",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                }

                GrowtopiaWoodButton(
                    onClick = onOpenImportDialog,
                    enabled = !isBusy,
                    containerColor = GrowtopiaWoodMid,
                    topHighlightColor = GrowtopiaWoodLight,
                    bottomShadowColor = GrowtopiaWoodDark,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                    accessibilityLabel = "Impor private key PEM atau OpenSSH"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Impor",
                        color = GrowtopiaGoldTrim,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun TmuxManagerDialog(
    sessions: List<AgentSession>,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onOpenNewSession: () -> Unit,
    onCapture: (String) -> Unit,
    onOpenSend: (String) -> Unit,
    onKill: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PanelSfxEffect()
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .widthIn(max = 460.dp)
                .heightIn(max = 540.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "SESI TMUX (${sessions.size})",
                        color = GrowtopiaGoldTrim,
                        fontSize = 15.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GrowtopiaWoodButton(
                            onClick = onRefresh,
                            enabled = !isBusy,
                            containerColor = GrowtopiaPanelBevel,
                            topHighlightColor = GrowtopiaPanelHighlight,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = null,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            accessibilityLabel = "Muat ulang sesi tmux"
                        ) {
                            GrowtopiaOutlinedPixelText(text = "Refresh", fontSize = 11.sp)
                        }
                        GrowtopiaWoodButton(
                            onClick = onOpenNewSession,
                            enabled = !isBusy,
                            containerColor = GrowtopiaAmberAction,
                            topHighlightColor = GrowtopiaGoldBorder,
                            bottomShadowColor = GrowtopiaCrimsonDark,
                            rivetColor = null,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            accessibilityLabel = "Buat sesi tmux baru"
                        ) {
                            GrowtopiaOutlinedPixelText(text = "+ Baru", fontSize = 11.sp)
                        }
                    }
                }

                if (sessions.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GrowtopiaSlotBg)
                            .border(1.dp, GrowtopiaPanelHighlight)
                            .padding(14.dp)
                    ) {
                        Text(
                            text = "Belum ada sesi tmux aktif. Ketuk '+ Baru' untuk membuat sesi (mis. agy-1).",
                            color = RoxTextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(items = sessions, key = { it.sessionName }) { session ->
                            TmuxSessionCard(
                                session = session,
                                onCapture = { onCapture(session.sessionName) },
                                onOpenSend = { onOpenSend(session.sessionName) },
                                onKill = { onKill(session.sessionName) }
                            )
                        }
                    }
                }

                GrowtopiaWoodButton(
                    onClick = onDismiss,
                    containerColor = GrowtopiaWoodMid,
                    topHighlightColor = GrowtopiaWoodLight,
                    bottomShadowColor = GrowtopiaWoodDark,
                    rivetColor = GrowtopiaGoldBorder,
                    modifier = Modifier.fillMaxWidth(),
                    accessibilityLabel = "Tutup daftar sesi tmux"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Tutup",
                        color = GrowtopiaGoldTrim,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun TmuxSessionCard(
    session: AgentSession,
    onCapture: () -> Unit,
    onOpenSend: () -> Unit,
    onKill: () -> Unit
) {
    val statusColor = when (session.status) {
        AgentStatus.IDLE -> RoxStatusIdle
        AgentStatus.WORKING -> RoxStatusWorking
        AgentStatus.WAITING_APPROVAL -> RoxStatusApproval
        AgentStatus.ERROR -> RoxStatusError
        AgentStatus.OFFLINE -> RoxStatusIdle
    }
    val shape = when (session.status) {
        AgentStatus.WORKING -> HudShapeKind.DIAMOND
        AgentStatus.WAITING_APPROVAL -> HudShapeKind.TRIANGLE
        AgentStatus.ERROR -> HudShapeKind.CROSS
        AgentStatus.IDLE, AgentStatus.OFFLINE -> HudShapeKind.SQUARE
    }

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = GrowtopiaSlotBg,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = statusColor.copy(alpha = 0.7f),
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GrowtopiaStatusShapeIcon(shape = shape, color = statusColor, size = 10.dp)
                    GrowtopiaOutlinedPixelText(
                        text = session.sessionName,
                        color = GrowtopiaBubbleWhite,
                        fontSize = 13.sp
                    )
                }
                Text(
                    text = "${session.status.name} • ${session.currentCommand}",
                    color = statusColor,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }

            if (session.lastLineSnippet.isNotBlank()) {
                Text(
                    text = session.lastLineSnippet,
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GrowtopiaWoodButton(
                    onClick = onCapture,
                    containerColor = GrowtopiaPanelBevel,
                    topHighlightColor = GrowtopiaPanelHighlight,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    GrowtopiaOutlinedPixelText(text = "Capture", fontSize = 11.sp)
                }
                GrowtopiaWoodButton(
                    onClick = onOpenSend,
                    containerColor = GrowtopiaSapphire,
                    topHighlightColor = GrowtopiaSapphireLight,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    GrowtopiaOutlinedPixelText(text = "Kirim", fontSize = 11.sp)
                }
                GrowtopiaWoodButton(
                    onClick = onKill,
                    containerColor = GrowtopiaCrimsonDark,
                    topHighlightColor = GrowtopiaCrimson,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    GrowtopiaOutlinedPixelText(text = "Kill", fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun TofuTrustDialog(
    pin: HostKeyPin,
    onTrust: () -> Unit,
    onReject: () -> Unit
) {
    Dialog(
        onDismissRequest = onReject,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PanelSfxEffect()
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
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
                    text = "VERIFIKASI HOST KEY (TOFU)",
                    color = GrowtopiaGoldTrim,
                    fontSize = 15.sp
                )
                Text(
                    text = "Server ${pin.host}:${pin.port} belum tersimpan di Vault. Pastikan sidik jari cocok:",
                    color = GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GrowtopiaOutline)
                        .border(1.dp, GrowtopiaPanelHighlight)
                        .padding(10.dp)
                ) {
                    Text(
                        text = "${pin.algorithm}\n${pin.sha256Fingerprint}",
                        color = GrowtopiaEmeraldOnline,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onReject,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Tolak", fontSize = 12.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = onTrust,
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        rivetColor = GrowtopiaGoldTrim,
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Percayai & Masuk", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun HostKeyMismatchDialog(
    info: HostKeyMismatchInfo,
    onResetPin: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PanelSfxEffect()
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 420.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaCrimsonDark,
            highlightColor = GrowtopiaCrimson,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            accentRimColor = GrowtopiaCrimson,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "PERINGATAN: HOST KEY BERUBAH",
                    color = GrowtopiaCrimson,
                    fontSize = 15.sp
                )
                Text(
                    text = "Kunci ${info.host}:${info.port} berbeda dari pin tersimpan! Waspadai serangan MITM.",
                    color = GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GrowtopiaOutline)
                        .border(1.dp, GrowtopiaCrimson)
                        .padding(10.dp)
                ) {
                    Text(
                        text = "Pin lama:\n${info.expectedFingerprint}\n\nKunci baru (${info.actualAlgorithm}):\n${info.actualFingerprint}",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batalkan", fontSize = 12.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = onResetPin,
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Reset Pin", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportPrivateKeyDialog(
    onImport: (String, String?) -> Unit,
    onDismiss: () -> Unit
) {
    var pemText by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PanelSfxEffect()
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 440.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "IMPOR PRIVATE KEY SSH",
                    color = GrowtopiaGoldTrim,
                    fontSize = 15.sp
                )
                Text(
                    text = "Tempel isi private key (PEM / OpenSSH). Dienkripsi langsung via Tink + Android Keystore.",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                GrowtopiaPixelInputField(
                    label = "PRIVATE KEY PEM",
                    value = pemText,
                    placeholder = "-----BEGIN OPENSSH PRIVATE KEY-----",
                    onValueChange = { pemText = it },
                    singleLine = false,
                    maxLines = 5,
                    imeAction = ImeAction.Next
                )
                GrowtopiaPixelInputField(
                    label = "PASSPHRASE (OPSIONAL)",
                    value = passphrase,
                    placeholder = "(kosongkan jika tidak ada)",
                    onValueChange = { passphrase = it },
                    visualTransformation = PasswordVisualTransformation(),
                    imeAction = ImeAction.Done
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = {
                            pemText = ""
                            passphrase = ""
                            onDismiss()
                        },
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 12.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = {
                            val key = pemText
                            val pass = passphrase.ifEmpty { null }
                            pemText = ""
                            passphrase = ""
                            onImport(key, pass)
                        },
                        enabled = pemText.isNotBlank(),
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        rivetColor = GrowtopiaGoldTrim,
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Simpan Key", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun NewSessionDialog(
    projectDirectories: List<ProjectDirectory>,
    isLoadingProjectDirectories: Boolean,
    projectDirectoriesError: String?,
    isConnected: Boolean,
    existingSessionNames: List<String>,
    onRefreshProjectDirectories: () -> Unit,
    onCreate: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var sessionName by remember { mutableStateOf("agy-1") }
    var hasManualSessionName by remember { mutableStateOf(false) }
    var workdir by remember { mutableStateOf("~") }
    val availableDirectories = remember(projectDirectories) {
        ProjectDirectoryResolver.mergeWithFallback(projectDirectories)
    }
    val nameValid = WorldMovementMath.isValidSessionName(sessionName)
    val workdirValid = WorldMovementMath.isValidWorkdir(workdir)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PanelSfxEffect()
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 460.dp)
                .heightIn(max = 620.dp)
                .imePadding(),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "BUAT SESI TMUX BARU",
                    color = GrowtopiaGoldTrim,
                    fontSize = 15.sp
                )
                ProjectDirectoryPickerSection(
                    directories = availableDirectories,
                    selectedWorkdir = workdir,
                    isLoading = isLoadingProjectDirectories,
                    errorMessage = projectDirectoriesError,
                    isConnected = isConnected,
                    onSelectDirectory = { dir ->
                        workdir = dir.path
                        if (!hasManualSessionName) {
                            val autoName = ProjectDirectoryResolver.suggestSessionName(
                                directory = dir,
                                existingSessionNames = existingSessionNames,
                                allDirectories = availableDirectories
                            )
                            sessionName = autoName.ifEmpty { "agy-1" }
                        }
                    },
                    onRefresh = onRefreshProjectDirectories,
                    title = "Session mau ditambahkan di direktori mana?"
                )
                GrowtopiaPixelInputField(
                    label = "DIREKTORI KERJA",
                    value = workdir,
                    placeholder = "~",
                    onValueChange = { workdir = it },
                    imeAction = ImeAction.Next
                )
                GrowtopiaPixelInputField(
                    label = "NAMA SESI",
                    value = sessionName,
                    placeholder = "agy-1",
                    onValueChange = {
                        hasManualSessionName = true
                        sessionName = it
                    },
                    imeAction = ImeAction.Done
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 12.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = { onCreate(sessionName, workdir) },
                        enabled = nameValid && workdirValid,
                        containerColor = GrowtopiaAmberAction,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaCrimsonDark,
                        rivetColor = GrowtopiaGoldTrim,
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Buat", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickSendDialog(
    sessionName: String,
    onSend: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var commandText by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PanelSfxEffect()
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 400.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "KIRIM KE $sessionName",
                    color = GrowtopiaGoldTrim,
                    fontSize = 15.sp
                )
                GrowtopiaPixelInputField(
                    label = "TEKS / PERINTAH",
                    value = commandText,
                    placeholder = "Ketik perintah...",
                    onValueChange = { commandText = it },
                    imeAction = ImeAction.Done,
                    onImeAction = { onSend(commandText) }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 12.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = { onSend(commandText) },
                        containerColor = GrowtopiaAmberAction,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaCrimsonDark,
                        rivetColor = GrowtopiaGoldTrim,
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Kirim + Enter", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun CapturePreviewDialog(
    sessionName: String,
    output: String,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PanelSfxEffect()
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 460.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "OUTPUT PANE: $sessionName",
                    color = GrowtopiaGoldTrim,
                    fontSize = 14.sp
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(GrowtopiaOutline)
                        .border(1.dp, GrowtopiaPanelHighlight)
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    Text(
                        text = output,
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
                GrowtopiaWoodButton(
                    onClick = onDismiss,
                    containerColor = GrowtopiaWoodMid,
                    topHighlightColor = GrowtopiaWoodLight,
                    bottomShadowColor = GrowtopiaWoodDark,
                    rivetColor = GrowtopiaGoldBorder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    GrowtopiaOutlinedPixelText(text = "Tutup", color = GrowtopiaGoldTrim, fontSize = 12.sp)
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ConnectionSettingsScreenPreview() {
    RoxTermTheme {
        ConnectionSettingsScreen(
            uiState = Stage1UiState(
                hostInput = "100.64.0.12",
                usernameInput = "ubuntu",
                keyIdentity = SshKeyIdentity(
                    alias = "roxterm_ed25519",
                    algorithm = "ssh-ed25519",
                    openSshPublicKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPreviewKey roxterm@android",
                    sha256Fingerprint = "SHA256:PreviewFingerprint123",
                    createdAtEpochMs = 0L
                ),
                connectionState = ConnectionState.Disconnected
            ),
            onHostChanged = {},
            onPortChanged = {},
            onUsernameChanged = {},
            onGenerateOrLoadKey = {},
            onCopyPublicKey = {},
            onImportPrivateKey = { _, _ -> },
            onConnectClicked = {},
            onDisconnectClicked = {},
            onTrustHostKey = {},
            onDismissHostKeyDialog = {},
            onResetHostKeyPin = { _, _ -> },
            onRefreshSessions = {},
            onCreateSession = { _, _ -> },
            onSendInput = { _, _ -> },
            onCaptureSession = {},
            onKillSession = {},
            onDismissCapturePreview = {},
            onDismissBanner = {}
        )
    }
}
