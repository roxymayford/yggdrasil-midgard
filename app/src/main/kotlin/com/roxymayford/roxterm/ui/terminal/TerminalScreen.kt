package com.roxymayford.roxterm.ui.terminal

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.util.TypedValue
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Scroller
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.roxymayford.roxterm.audio.LocalRoxSfx
import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.data.ssh.PtyBridgeState
import com.roxymayford.roxterm.data.ssh.TerminalOutputSink
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodDark
import com.roxymayford.roxterm.ui.theme.RoxAccentCrimson
import com.roxymayford.roxterm.ui.theme.RoxBgVoid
import com.roxymayford.roxterm.ui.theme.RoxBorderSubtle
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxStatusIdle
import com.roxymayford.roxterm.ui.theme.RoxStatusWorking
import com.roxymayford.roxterm.ui.theme.RoxSurface
import com.roxymayford.roxterm.ui.theme.RoxSurfaceElevated
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasLoader
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.terminal.TextStyle
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

/**
 * Rute Compose berstatus (*stateful*) yang menghubungkan [TerminalViewModel] ke [TerminalScreen]
 * beserta siklus hidup Termux `TerminalView` dan `AndroidView`.
 */
@Composable
fun TerminalRoute(
    sessionName: String,
    sshRepository: SshRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onAttachFileClick: (() -> Unit)? = null,
    onOpenBrowserClick: (() -> Unit)? = null,
    activeTunnelCount: Int = 0,
    onOpenOutboxClick: (() -> Unit)? = null,
    spriteAtlasLoader: SpriteAtlasLoader? = null,
    activeTransferCount: Int = 0,
    hasOutboxNotification: Boolean = false,
    reducedMotion: Boolean = false
) {
    val viewModel: TerminalViewModel = viewModel(
        key = "terminal_$sessionName",
        factory = TerminalViewModel.factory(
            sessionName = sessionName,
            sshRepository = sshRepository
        )
    )
    TerminalRoute(
        viewModel = viewModel,
        onNavigateBack = onNavigateBack,
        modifier = modifier,
        onAttachFileClick = onAttachFileClick,
        onOpenBrowserClick = onOpenBrowserClick,
        activeTunnelCount = activeTunnelCount,
        onOpenOutboxClick = onOpenOutboxClick,
        spriteAtlasLoader = spriteAtlasLoader,
        activeTransferCount = activeTransferCount,
        hasOutboxNotification = hasOutboxNotification,
        reducedMotion = reducedMotion
    )
}

/**
 * Rute Compose berstatus (*stateful*) dengan [TerminalViewModel] yang sudah disediakan pemanggil.
 */
@Composable
fun TerminalRoute(
    viewModel: TerminalViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onAttachFileClick: (() -> Unit)? = null,
    onOpenBrowserClick: (() -> Unit)? = null,
    activeTunnelCount: Int = 0,
    onOpenOutboxClick: (() -> Unit)? = null,
    spriteAtlasLoader: SpriteAtlasLoader? = null,
    activeTransferCount: Int = 0,
    hasOutboxNotification: Boolean = false,
    reducedMotion: Boolean = false
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val isImeVisible by remember(imeInsets, density) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }
    val currentOnNavigateBack by rememberUpdatedState(onNavigateBack)
    val playSfx = LocalRoxSfx.current
    val focusRequester = remember { FocusRequester() }

    var terminalViewRef by remember { mutableStateOf<TerminalView?>(null) }
    var terminalSessionRef by remember { mutableStateOf<TerminalSession?>(null) }
    var erebusAtlas by remember { mutableStateOf<LoadedCharacterAtlas?>(null) }

    LaunchedEffect(context, spriteAtlasLoader) {
        try {
            val loader = spriteAtlasLoader ?: SpriteAtlasLoader(DefaultAppDispatchers)
            erebusAtlas = loader.loadCharacter(context, "erebus_npc")
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w("TerminalRoute", "Gagal memuat sprite popup Erebus: ${ex.message}")
        }
    }

    val latestPlaySfx by rememberUpdatedState(playSfx)

    val controller = remember(viewModel, context) {
        TermuxBridgeController(
            context = context.applicationContext,
            viewModel = viewModel,
            terminalViewProvider = { terminalViewRef },
            terminalSessionProvider = { terminalSessionRef },
            onRequestComposeFocus = {
                if (terminalViewRef?.isAttachedToWindow == true) {
                    focusRequester.requestFocus()
                }
            },
            onPlaySfx = { sfxId -> latestPlaySfx(sfxId) }
        )
    }

    val ensureTerminalFocus = {
        val view = terminalViewRef
        if (view != null && view.isAttachedToWindow) {
            focusRequester.requestFocus()
            if (!view.hasFocus()) {
                view.requestFocus()
            }
        }
    }

    LaunchedEffect(terminalViewRef, isLandscape) {
        val view = terminalViewRef ?: return@LaunchedEffect
        focusTerminalAndShowKeyboard(
            view = view,
            showKeyboard = false,
            onRequestComposeFocus = { focusRequester.requestFocus() }
        )
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                TerminalUiEffect.RequestCopySelection -> {
                    val view = terminalViewRef
                    val selectedText = view?.selectedText
                    if (view != null && view.isSelectingText && !selectedText.isNullOrEmpty()) {
                        copyTextToClipboard(context, selectedText)
                        view.stopTextSelectionMode()
                        viewModel.postUserMessage("Teks terpilih disalin ke papan klip.")
                    } else if (view != null) {
                        view.startTextSelectionMode(null)
                        viewModel.postUserMessage("Mode pilih aktif: seret teks lalu tekan Copy.")
                    }
                }
                TerminalUiEffect.RequestPasteClipboard -> {
                    val clipboardText = readClipboardText(context)
                    if (!clipboardText.isNullOrEmpty()) {
                        viewModel.pasteClipboardText(clipboardText, bracketedPaste = false)
                    } else {
                        viewModel.postUserMessage("Papan klip kosong.")
                    }
                }
                TerminalUiEffect.NavigateBack -> currentOnNavigateBack()
            }
        }
    }

    BackHandler(enabled = !state.isDetaching) {
        val view = terminalViewRef
        if (view != null && view.isSelectingText) {
            view.stopTextSelectionMode()
        } else {
            viewModel.detachAndNavigateBack()
        }
    }

    DisposableEffect(controller) {
        onDispose {
            viewModel.clearOutputSink(controller)
            terminalViewRef?.setTerminalCursorBlinkerState(false, false)
            terminalSessionRef?.finishIfRunning()
            terminalViewRef = null
            terminalSessionRef = null
        }
    }

    TerminalScreen(
        state = state,
        onDetachClick = {
            playSfx(SfxId.PANEL_CLOSE)
            viewModel.detachAndNavigateBack()
        },
        onRetryClick = {
            playSfx(SfxId.INTERACT)
            val view = terminalViewRef
            val emulator = view?.mEmulator
            if (view != null && emulator != null) {
                viewModel.retryAttach(
                    cols = emulator.mColumns,
                    rows = emulator.mRows,
                    widthPx = view.width,
                    heightPx = view.height,
                    sink = controller
                )
            } else {
                viewModel.retryAttach(
                    cols = state.cols.coerceAtLeast(DEFAULT_RETRY_COLS),
                    rows = state.rows.coerceAtLeast(DEFAULT_RETRY_ROWS),
                    widthPx = view?.width ?: 0,
                    heightPx = view?.height ?: 0,
                    sink = controller
                )
            }
            ensureTerminalFocus()
        },
        onExtraKeyPress = { key ->
            playSfx(SfxId.KEY_TICK)
            viewModel.onExtraKeyPressed(key)
            ensureTerminalFocus()
        },
        onCopyClick = {
            playSfx(SfxId.KEY_TICK)
            viewModel.onExtraKeyPressed(ExtraKeySpec.ClipboardAction.COPY)
            ensureTerminalFocus()
        },
        onPasteClick = {
            playSfx(SfxId.KEY_TICK)
            viewModel.onExtraKeyPressed(ExtraKeySpec.ClipboardAction.PASTE)
            ensureTerminalFocus()
        },
        onZoomStep = { delta ->
            playSfx(SfxId.KEY_TICK)
            viewModel.setFontSizeSp((state.fontSizeSp + delta).toFloat())
            ensureTerminalFocus()
        },
        onDismissMessage = viewModel::clearUserMessage,
        terminalCanvas = { canvasModifier ->
            TermuxAndroidViewHost(
                fontSizeSp = state.fontSizeSp,
                controller = controller,
                focusRequester = focusRequester,
                onViewReady = { view, session ->
                    terminalViewRef = view
                    terminalSessionRef = session
                },
                onNativeLibraryError = viewModel::postUserMessage,
                onBackClick = {
                    playSfx(SfxId.PANEL_CLOSE)
                    viewModel.detachAndNavigateBack()
                },
                modifier = canvasModifier
            )
        },
        modifier = modifier,
        onKeyboardClick = {
            playSfx(SfxId.KEY_TICK)
            val view = terminalViewRef
            if (view != null && view.isAttachedToWindow) {
                val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                if (isImeVisible && imm?.isActive(view) == true) {
                    imm.hideSoftInputFromWindow(view.windowToken, 0)
                } else {
                    focusTerminalAndShowKeyboard(
                        view = view,
                        showKeyboard = true,
                        onRequestComposeFocus = { focusRequester.requestFocus() }
                    )
                }
            }
        },
        onAttachFileClick = onAttachFileClick,
        onOpenBrowserClick = onOpenBrowserClick,
        activeTunnelCount = activeTunnelCount,
        onOpenOutboxClick = onOpenOutboxClick,
        erebusAtlas = erebusAtlas,
        activeTransferCount = activeTransferCount,
        hasOutboxNotification = hasOutboxNotification,
        reducedMotion = reducedMotion
    )
}

/**
 * Layar terminal penuh (*stateless*) berisi bilah sesi atas kompak, kanvas terminal Termux,
 * dan bilah `ExtraKeysBar` responsif yang menyesuaikan orientasi potret/lanskap agar area
 * terminal tetap terlihat dan bisa diketik di atas keyboard IME.
 */
@Composable
fun TerminalScreen(
    state: TerminalUiState,
    onDetachClick: () -> Unit,
    onRetryClick: () -> Unit,
    onExtraKeyPress: (ExtraKeySpec) -> Unit,
    onCopyClick: () -> Unit,
    onPasteClick: () -> Unit,
    onZoomStep: (Int) -> Unit,
    onDismissMessage: () -> Unit,
    terminalCanvas: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    onKeyboardClick: () -> Unit = {},
    onAttachFileClick: (() -> Unit)? = null,
    onOpenBrowserClick: (() -> Unit)? = null,
    activeTunnelCount: Int = 0,
    onOpenOutboxClick: (() -> Unit)? = null,
    erebusAtlas: LoadedCharacterAtlas? = null,
    activeTransferCount: Int = 0,
    hasOutboxNotification: Boolean = false,
    reducedMotion: Boolean = false
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val playSfx = LocalRoxSfx.current
    var extraKeysOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var isHeaderHidden by rememberSaveable { mutableStateOf(DEFAULT_TERMINAL_HEADER_HIDDEN) }
    var isErebusHidden by rememberSaveable { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(RoxBgVoid)
            .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime))
    ) {
        val layoutMode = computeTerminalLayoutMode(
            isLandscape = isLandscape,
            availableHeightDp = maxHeight.value,
            userExtraKeysOverride = extraKeysOverride,
            isHeaderHidden = isHeaderHidden
        )

        Column(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = !isHeaderHidden,
                enter = fadeIn(tween(durationMillis = 150)) + expandVertically(tween(durationMillis = 150)),
                exit = fadeOut(tween(durationMillis = 150)) + shrinkVertically(tween(durationMillis = 150))
            ) {
                TerminalTopBar(
                    state = state,
                    compact = layoutMode.isCompactTopBar,
                    showExtraKeysToggle = layoutMode.isCompactTopBar,
                    showKeyboardButton = true,
                    isExtraKeysVisible = layoutMode.shouldShowExtraKeys,
                    onToggleExtraKeys = {
                        val nextVisible = !layoutMode.shouldShowExtraKeys
                        playSfx(if (nextVisible) SfxId.TOGGLE_ON else SfxId.TOGGLE_OFF)
                        extraKeysOverride = nextVisible
                    },
                    onKeyboardClick = onKeyboardClick,
                    onHideHeader = {
                        playSfx(SfxId.TOGGLE_OFF)
                        isHeaderHidden = true
                    },
                    onDetachClick = onDetachClick,
                    onCopyClick = onCopyClick,
                    onPasteClick = onPasteClick,
                    onZoomStep = onZoomStep,
                    onAttachFileClick = onAttachFileClick,
                    onOpenBrowserClick = onOpenBrowserClick,
                    activeTunnelCount = activeTunnelCount,
                    onOpenOutboxClick = onOpenOutboxClick
                )
            }

            TerminalStatusStrip(
                bridgeState = state.bridgeState,
                userMessage = state.userMessage,
                compact = layoutMode.isCompactTopBar,
                onRetryClick = onRetryClick,
                onDismissMessage = onDismissMessage
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(RoxBgVoid)
                    .clipToBounds()
            ) {
                terminalCanvas(Modifier.fillMaxSize())

                if (isHeaderHidden) {
                    TerminalShowHeaderPill(
                        onClick = {
                            playSfx(SfxId.TOGGLE_ON)
                            isHeaderHidden = false
                        },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 6.dp)
                    )
                }

                if (layoutMode.shouldShowExtraKeys && onOpenOutboxClick != null) {
                    TerminalErebusPeekPopup(
                        erebusAtlas = erebusAtlas,
                        isHidden = isErebusHidden,
                        onHiddenChanged = { isErebusHidden = it },
                        onOpenOutbox = onOpenOutboxClick,
                        isLandscape = isLandscape,
                        reducedMotion = reducedMotion,
                        activeTransferCount = activeTransferCount,
                        hasOutboxNotification = hasOutboxNotification,
                        isOffline = state.bridgeState is PtyBridgeState.Error ||
                            state.bridgeState is PtyBridgeState.Detached,
                        modifier = Modifier.align(Alignment.BottomEnd)
                    )
                }
            }

            if (layoutMode.shouldShowExtraKeys) {
                HorizontalDivider(color = RoxBorderSubtle.copy(alpha = 0.6f), thickness = 1.dp)

                ExtraKeysBar(
                    modifiers = state.modifierState,
                    onKeyPress = onExtraKeyPress,
                    compactSingleRow = layoutMode.isSingleRowExtraKeys
                )
            }
        }
    }
}

@Composable
private fun TerminalTopBar(
    state: TerminalUiState,
    compact: Boolean,
    showExtraKeysToggle: Boolean,
    showKeyboardButton: Boolean,
    isExtraKeysVisible: Boolean,
    onToggleExtraKeys: () -> Unit,
    onKeyboardClick: () -> Unit,
    onHideHeader: () -> Unit,
    onDetachClick: () -> Unit,
    onCopyClick: () -> Unit,
    onPasteClick: () -> Unit,
    onZoomStep: (Int) -> Unit,
    onAttachFileClick: (() -> Unit)? = null,
    onOpenBrowserClick: (() -> Unit)? = null,
    activeTunnelCount: Int = 0,
    onOpenOutboxClick: (() -> Unit)? = null
) {
    val dimsText = if (state.cols > 0 && state.rows > 0) {
        "${state.cols}x${state.rows} • ${state.fontSizeSp}sp"
    } else {
        "${state.fontSizeSp}sp"
    }
    val subtitle = if (state.terminalTitle.isNotEmpty()) {
        "$dimsText • ${state.terminalTitle}"
    } else {
        dimsText
    }

    Surface(
        color = GrowtopiaPanelBg,
        contentColor = RoxTextPrimary
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (compact) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 34.dp)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TerminalDetachButton(
                        isDetaching = state.isDetaching,
                        compact = true,
                        onClick = onDetachClick
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    StatusDot(bridgeState = state.bridgeState)

                    Spacer(modifier = Modifier.width(6.dp))

                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = state.sessionName,
                            color = GrowtopiaGoldTrim,
                            fontFamily = RoxPixelDisplayFamily,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            color = RoxTextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    TerminalHeaderActionButtons(
                        state = state,
                        compact = true,
                        showExtraKeysToggle = showExtraKeysToggle,
                        showKeyboardButton = showKeyboardButton,
                        isExtraKeysVisible = isExtraKeysVisible,
                        onToggleExtraKeys = onToggleExtraKeys,
                        onKeyboardClick = onKeyboardClick,
                        onCopyClick = onCopyClick,
                        onPasteClick = onPasteClick,
                        onZoomStep = onZoomStep,
                        onAttachFileClick = onAttachFileClick,
                        onOpenBrowserClick = onOpenBrowserClick,
                        activeTunnelCount = activeTunnelCount,
                        onOpenOutboxClick = onOpenOutboxClick,
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    )

                    Spacer(modifier = Modifier.width(4.dp))

                    HeaderMiniButton(
                        label = "Hide",
                        description = "Sembunyikan header terminal",
                        enabled = true,
                        compact = true,
                        onClick = onHideHeader
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TerminalDetachButton(
                        isDetaching = state.isDetaching,
                        compact = false,
                        onClick = onDetachClick
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    StatusDot(bridgeState = state.bridgeState)

                    Spacer(modifier = Modifier.width(6.dp))

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = state.sessionName,
                            color = GrowtopiaGoldTrim,
                            fontFamily = RoxPixelDisplayFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            color = RoxTextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    HeaderMiniButton(
                        label = "Hide",
                        description = "Sembunyikan header terminal",
                        enabled = true,
                        compact = false,
                        onClick = onHideHeader
                    )
                }

                TerminalHeaderActionButtons(
                    state = state,
                    compact = false,
                    showExtraKeysToggle = showExtraKeysToggle,
                    showKeyboardButton = showKeyboardButton,
                    isExtraKeysVisible = isExtraKeysVisible,
                    onToggleExtraKeys = onToggleExtraKeys,
                    onKeyboardClick = onKeyboardClick,
                    onCopyClick = onCopyClick,
                    onPasteClick = onPasteClick,
                    onZoomStep = onZoomStep,
                    onAttachFileClick = onAttachFileClick,
                    onOpenBrowserClick = onOpenBrowserClick,
                    activeTunnelCount = activeTunnelCount,
                    onOpenOutboxClick = onOpenOutboxClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 8.dp, end = 8.dp, bottom = 5.dp)
                )
            }
            HorizontalDivider(color = GrowtopiaGoldBorder.copy(alpha = 0.5f), thickness = 1.dp)
        }
    }
}

@Composable
private fun TerminalDetachButton(
    isDetaching: Boolean,
    compact: Boolean,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = !isDetaching,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, GrowtopiaGoldBorder.copy(alpha = 0.65f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = GrowtopiaWoodDark.copy(alpha = 0.72f),
            contentColor = GrowtopiaGoldTrim
        ),
        contentPadding = PaddingValues(
            horizontal = if (compact) 8.dp else 10.dp,
            vertical = if (compact) 2.dp else 6.dp
        ),
        modifier = Modifier
            .defaultMinSize(
                minWidth = if (compact) 44.dp else 48.dp,
                minHeight = if (compact) 30.dp else 40.dp
            )
            .semantics {
                role = Role.Button
                contentDescription = "Lepas sesi terminal dan kembali tanpa menghentikan agen"
            }
    ) {
        Text(
            text = if (isDetaching) "Lepas…" else "← Lepas",
            fontFamily = FontFamily.Monospace,
            fontSize = if (compact) 11.sp else 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun TerminalHeaderActionButtons(
    state: TerminalUiState,
    compact: Boolean,
    showExtraKeysToggle: Boolean,
    showKeyboardButton: Boolean,
    isExtraKeysVisible: Boolean,
    onToggleExtraKeys: () -> Unit,
    onKeyboardClick: () -> Unit,
    onCopyClick: () -> Unit,
    onPasteClick: () -> Unit,
    onZoomStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onAttachFileClick: (() -> Unit)? = null,
    onOpenBrowserClick: (() -> Unit)? = null,
    activeTunnelCount: Int = 0,
    onOpenOutboxClick: (() -> Unit)? = null
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HeaderMiniButton(
            label = "A-",
            description = "Perkecil huruf terminal",
            enabled = state.fontSizeSp > TerminalViewModel.MIN_FONT_SIZE_SP,
            compact = compact,
            onClick = { onZoomStep(-1) }
        )

        HeaderMiniButton(
            label = "A+",
            description = "Perbesar huruf terminal",
            enabled = state.fontSizeSp < TerminalViewModel.MAX_FONT_SIZE_SP,
            compact = compact,
            onClick = { onZoomStep(1) }
        )

        HeaderMiniButton(
            label = if (state.isCopyModeActive) "Salin*" else "Salin",
            description = "Salin teks terminal",
            enabled = true,
            highlighted = state.isCopyModeActive,
            compact = compact,
            onClick = onCopyClick
        )

        HeaderMiniButton(
            label = "Tempel",
            description = "Tempel papan klip ke terminal",
            enabled = true,
            compact = compact,
            onClick = onPasteClick
        )

        if (onAttachFileClick != null) {
            HeaderMiniButton(
                label = "Lampir",
                description = "Unggah file dan masukkan path ke prompt sesi ini",
                enabled = true,
                compact = compact,
                onClick = onAttachFileClick
            )
        }

        if (onOpenBrowserClick != null) {
            HeaderMiniButton(
                label = if (activeTunnelCount > 0) "Web($activeTunnelCount)" else "Web",
                description = "Buka browser localhost lewat SSH tunnel",
                enabled = true,
                highlighted = activeTunnelCount > 0,
                compact = compact,
                onClick = onOpenBrowserClick
            )
        }

        if (onOpenOutboxClick != null) {
            HeaderMiniButton(
                label = "Outbox",
                description = "Buka Outbox hasil kerja sesi agen ini",
                enabled = true,
                compact = compact,
                onClick = onOpenOutboxClick
            )
        }

        if (showExtraKeysToggle) {
            HeaderMiniButton(
                label = "Keys",
                description = if (isExtraKeysVisible) {
                    "Sembunyikan tombol tambahan terminal"
                } else {
                    "Tampilkan tombol tambahan terminal"
                },
                enabled = true,
                highlighted = isExtraKeysVisible,
                compact = compact,
                onClick = onToggleExtraKeys
            )
        }

        if (showKeyboardButton) {
            HeaderMiniButton(
                label = "KB",
                description = "Tampilkan atau fokuskan keyboard terminal",
                enabled = true,
                compact = compact,
                onClick = onKeyboardClick
            )
        }
    }
}

@Composable
private fun TerminalShowHeaderPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        color = GrowtopiaPanelBg.copy(alpha = 0.88f),
        contentColor = GrowtopiaGoldTrim,
        border = BorderStroke(1.dp, GrowtopiaGoldBorder.copy(alpha = 0.75f)),
        modifier = modifier
            .defaultMinSize(minHeight = 32.dp)
            .semantics {
                role = Role.Button
                contentDescription = "Tampilkan kembali header terminal"
            }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Canvas(modifier = Modifier.size(10.dp)) {
                val u = (size.minDimension / 5f).coerceAtLeast(1f)
                drawRect(GrowtopiaGoldTrim, Offset(0f, u), Size(5f * u, u))
                drawRect(GrowtopiaGoldTrim, Offset(u, 2f * u), Size(3f * u, u))
                drawRect(GrowtopiaGoldTrim, Offset(2f * u, 3f * u), Size(u, u))
            }
            Text(
                text = "Header",
                fontFamily = RoxPixelDisplayFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HeaderMiniButton(
    label: String,
    description: String,
    enabled: Boolean,
    highlighted: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(4.dp),
        color = if (highlighted) GrowtopiaCrimsonDark else GrowtopiaPanelBevel,
        contentColor = when {
            !enabled -> RoxTextSecondary.copy(alpha = 0.45f)
            highlighted -> GrowtopiaGoldTrim
            else -> RoxTextPrimary
        },
        border = BorderStroke(1.dp, if (highlighted) GrowtopiaGoldBorder else GrowtopiaPanelHighlight),
        modifier = Modifier
            .defaultMinSize(
                minWidth = if (compact) 34.dp else 40.dp,
                minHeight = if (compact) 30.dp else 36.dp
            )
            .semantics {
                role = Role.Button
                contentDescription = description
            }
    ) {
        Box(
            modifier = Modifier.padding(
                horizontal = if (compact) 6.dp else 8.dp,
                vertical = if (compact) 3.dp else 6.dp
            ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontFamily = RoxPixelDisplayFamily,
                fontSize = if (compact) 11.sp else 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun StatusDot(bridgeState: PtyBridgeState) {
    val dotColor = when (bridgeState) {
        is PtyBridgeState.Attached -> RoxStatusWorking
        is PtyBridgeState.Connecting -> RoxStatusApproval
        is PtyBridgeState.Error -> RoxStatusError
        is PtyBridgeState.Detached,
        PtyBridgeState.Idle -> RoxStatusIdle
    }
    Box(
        modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(dotColor)
    )
}

@Composable
private fun TerminalStatusStrip(
    bridgeState: PtyBridgeState,
    userMessage: String?,
    compact: Boolean,
    onRetryClick: () -> Unit,
    onDismissMessage: () -> Unit
) {
    val verticalPad = if (compact) 2.dp else 6.dp
    when {
        bridgeState is PtyBridgeState.Connecting -> {
            Surface(
                color = RoxSurfaceElevated,
                contentColor = RoxStatusApproval,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Menghubungkan PTY xterm-256color ke tmux '${bridgeState.sessionName}'…",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = verticalPad),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        bridgeState is PtyBridgeState.Error -> {
            Surface(
                color = RoxStatusError.copy(alpha = 0.16f),
                contentColor = RoxTextPrimary,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = verticalPad),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = bridgeState.message,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(onClick = onRetryClick) {
                        Text(
                            text = "Coba Lagi",
                            color = RoxAccentCrimson,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        bridgeState is PtyBridgeState.Detached && bridgeState.reason != null -> {
            Surface(
                color = RoxSurfaceElevated,
                contentColor = RoxTextSecondary,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = verticalPad),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = bridgeState.reason,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(onClick = onRetryClick) {
                        Text(
                            text = "Sambung",
                            color = RoxAccentCrimson,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        userMessage != null -> {
            Surface(
                color = RoxSurfaceElevated,
                contentColor = RoxTextPrimary,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = if (compact) 2.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = userMessage,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(onClick = onDismissMessage) {
                        Text(
                            text = "Tutup",
                            color = RoxTextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TermuxAndroidViewHost(
    fontSizeSp: Int,
    controller: TermuxBridgeController,
    focusRequester: FocusRequester,
    onViewReady: (TerminalView, TerminalSession) -> Unit,
    onNativeLibraryError: (String) -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val nativeLoadError = remember { ensureTermuxNativeLibraryLoaded() }
    if (nativeLoadError != null) {
        LaunchedEffect(nativeLoadError) {
            onNativeLibraryError(NATIVE_LIB_ERROR_MESSAGE)
        }
        NativeLibraryUnavailableFallback(
            detail = nativeLoadError.message,
            onBackClick = onBackClick,
            modifier = modifier
        )
        return
    }

    var appliedFontSizeSp by remember { mutableStateOf(-1) }

    AndroidView(
        factory = { viewContext ->
            val stubSpec = buildLocalStubShellSpec(viewContext.filesDir?.absolutePath)
            val session = TerminalSession(
                stubSpec.executablePath,
                stubSpec.cwd,
                stubSpec.args,
                stubSpec.env,
                null,
                controller
            )

            TerminalView(viewContext, null).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(TERMINAL_BG_COLOR)
                // Wajib panggil setTextSize sebelum setTypeface agar mRenderer terbentuk sebelum diakses.
                setTextSize(spToPx(viewContext, fontSizeSp))
                setTypeface(Typeface.MONOSPACE)
                appliedFontSizeSp = fontSizeSp
                setIsTerminalViewKeyLoggingEnabled(false)
                setTerminalViewClient(controller)
                setTerminalCursorBlinkerRate(CURSOR_BLINK_MS)
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                defaultFocusHighlightEnabled = false
                addOnAttachStateChangeListener(
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            focusTerminalAndShowKeyboard(
                                view = this@apply,
                                showKeyboard = false,
                                onRequestComposeFocus = { focusRequester.requestFocus() }
                            )
                        }

                        override fun onViewDetachedFromWindow(v: View) = Unit
                    }
                )
                attachTerminalTouchScrollAndFocusHook(this, controller)
                attachSession(session)
                onViewReady(this, session)
            }
        },
        update = { view ->
            if (appliedFontSizeSp != fontSizeSp) {
                appliedFontSizeSp = fontSizeSp
                view.setTextSize(spToPx(view.context, fontSizeSp))
            }
        },
        modifier = modifier.focusRequester(focusRequester)
    )
}

@Composable
private fun NativeLibraryUnavailableFallback(
    detail: String?,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(RoxBgVoid)
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = RoxSurface,
            contentColor = RoxTextPrimary,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, RoxStatusError.copy(alpha = 0.65f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Engine Terminal Native Tidak Tersedia",
                    color = RoxStatusError,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = NATIVE_LIB_ERROR_MESSAGE,
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                )
                if (!detail.isNullOrBlank()) {
                    Text(
                        text = detail,
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onBackClick,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, RoxBorderSubtle),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = RoxSurfaceElevated,
                        contentColor = RoxTextPrimary
                    ),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics {
                            role = Role.Button
                            contentDescription = "Kembali ke daftar sesi"
                        }
                ) {
                    Text(
                        text = "← Kembali ke Ruangan",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/**
 * Adaptor Termux [TerminalViewClient], [TerminalSessionClient], dan [TerminalOutputSink]
 * untuk menyalurkan input/output PTY SSH tanpa menyentuh shell lokal atau memicu *leak* `OSC 52`.
 */
private class TermuxBridgeController(
    private val context: Context,
    private val viewModel: TerminalViewModel,
    private val terminalViewProvider: () -> TerminalView?,
    private val terminalSessionProvider: () -> TerminalSession?,
    private val onRequestComposeFocus: () -> Unit = {},
    private val onPlaySfx: (SfxId) -> Unit = {}
) : TerminalViewClient, TerminalSessionClient, TerminalOutputSink {

    private var pendingHardwareLeftAlt = false

    override fun appendBytes(bytes: ByteArray, length: Int) {
        val view = terminalViewProvider()
        val emulator = view?.mEmulator ?: terminalSessionProvider()?.emulator ?: return
        emulator.append(bytes, length)
        viewModel.onCursorApplicationModeChanged(emulator.isCursorKeysApplicationMode)
        view?.onScreenUpdated()
    }

    override fun onSessionClosed(reason: String?) {
        if (!reason.isNullOrBlank()) {
            viewModel.postUserMessage(reason)
        }
    }

    override fun onScale(scale: Float): Float = viewModel.onScaleGesture(scale)

    override fun onSingleTapUp(e: MotionEvent?) {
        val view = terminalViewProvider() ?: return
        focusTerminalAndShowKeyboard(
            view = view,
            showKeyboard = true,
            onRequestComposeFocus = onRequestComposeFocus
        )
    }

    override fun shouldBackButtonBeMappedToEscape(): Boolean = false

    override fun shouldEnforceCharBasedInput(): Boolean = false

    override fun shouldUseCtrlSpaceWorkaround(): Boolean = false

    override fun isTerminalViewSelected(): Boolean = true

    override fun copyModeChanged(copyMode: Boolean) {
        viewModel.onCopyModeChanged(copyMode)
    }

    @Suppress("DEPRECATION")
    override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?): Boolean {
        val event = e ?: return false
        if (keyCode == KeyEvent.KEYCODE_BACK || KeyEvent.isModifierKey(keyCode)) {
            return false
        }
        if (event.action == KeyEvent.ACTION_MULTIPLE) {
            val chars = event.characters
            if (!chars.isNullOrEmpty()) {
                viewModel.onTerminalMultipleCharacters(chars)
                return true
            }
        }

        val ctrl = event.isCtrlPressed || readControlKey()
        val alt = event.isAltPressed || readAltKey()
        val shift = event.isShiftPressed
        val keyMod = (if (ctrl) KeyHandler.KEYMOD_CTRL else 0) or
            (if (alt) KeyHandler.KEYMOD_ALT else 0) or
            (if (shift) KeyHandler.KEYMOD_SHIFT else 0) or
            (if (event.isNumLockOn) KeyHandler.KEYMOD_NUM_LOCK else 0)

        val emulator = session?.emulator ?: terminalViewProvider()?.mEmulator
        val mapped = KeyHandler.getCode(
            keyCode,
            keyMod,
            emulator?.isCursorKeysApplicationMode == true,
            emulator?.isKeypadApplicationMode == true
        )
        if (mapped != null) {
            viewModel.onTerminalKeyCodeSequence(mapped)
            return true
        }

        pendingHardwareLeftAlt = event.isAltPressed &&
            ((event.metaState and KeyEvent.META_ALT_LEFT_ON) != 0 || !event.isShiftPressed)
        return false
    }

    override fun onKeyUp(keyCode: Int, e: KeyEvent?): Boolean = false

    override fun onLongPress(event: MotionEvent?): Boolean = false

    override fun readControlKey(): Boolean = viewModel.uiState.value.modifierState.ctrlActive

    override fun readAltKey(): Boolean = viewModel.uiState.value.modifierState.altActive

    override fun readShiftKey(): Boolean = false

    override fun readFnKey(): Boolean = false

    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean {
        val hwAlt = pendingHardwareLeftAlt
        pendingHardwareLeftAlt = false
        viewModel.onTerminalCodePoint(
            codePoint = codePoint,
            hardwareCtrlDown = ctrlDown,
            hardwareAltDown = hwAlt
        )
        // Kembalikan true agar `TerminalView` tidak menulis ke dummy local PTY.
        return true
    }

    override fun onEmulatorSet() {
        val view = terminalViewProvider() ?: return
        val emulator = view.mEmulator ?: terminalSessionProvider()?.emulator ?: return
        applyRoxTermPalette(emulator)
        // Aktifkan kedip kursor hanya setelah mEmulator tersedia.
        view.setTerminalCursorBlinkerState(true, true)
        viewModel.onCursorApplicationModeChanged(emulator.isCursorKeysApplicationMode)
        viewModel.onTerminalDimensionsChanged(
            cols = emulator.mColumns,
            rows = emulator.mRows,
            widthPx = view.width,
            heightPx = view.height,
            sink = this
        )
    }

    override fun onTextChanged(changedSession: TerminalSession?) {
        terminalViewProvider()?.onScreenUpdated()
    }

    override fun onTitleChanged(changedSession: TerminalSession?) {
        viewModel.onTerminalTitleChanged(changedSession?.title.orEmpty())
    }

    override fun onSessionFinished(finishedSession: TerminalSession?) {
        // Sesi lokal hanya wadah emulator; siklus PTY dikendalikan sepenuhnya oleh `SshPtyBridge`.
    }

    override fun onCopyTextToClipboard(session: TerminalSession?, text: String?) {
        val view = terminalViewProvider()
        // Blokir penimpaan clipboard otomatis via OSC 52 dari output agen yang tidak tepercaya.
        if (view?.isSelectingText != true) {
            SafeLogger.w(TAG, "Blocked untrusted OSC 52 clipboard write attempt")
            return
        }
        if (!text.isNullOrEmpty()) {
            copyTextToClipboard(context, text)
        }
    }

    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val clip = readClipboardText(context) ?: return
        if (clip.isNotEmpty()) {
            viewModel.pasteClipboardText(clip, bracketedPaste = false)
        }
    }

    override fun onBell(session: TerminalSession?) {
        onPlaySfx(SfxId.ALERT_APPROVAL)
        terminalViewProvider()?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    override fun onColorsChanged(session: TerminalSession?) {
        val emulator = terminalViewProvider()?.mEmulator ?: session?.emulator
        if (emulator != null) {
            applyRoxTermPalette(emulator)
        }
        terminalViewProvider()?.onScreenUpdated()
    }

    override fun onTerminalCursorStateChange(state: Boolean) {
        terminalViewProvider()?.setTerminalCursorBlinkerState(state, true)
    }

    override fun getTerminalCursorStyle(): Int? = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE

    override fun logError(tag: String?, message: String?) {
        SafeLogger.e(TAG, "Termux error in ${tag.orEmpty()}")
    }

    override fun logWarn(tag: String?, message: String?) {
        SafeLogger.w(TAG, "Termux warn in ${tag.orEmpty()}")
    }

    override fun logInfo(tag: String?, message: String?) {
        // Sengaja tidak mencatat isi terminal ke log untuk kepatuhan Zero-Secret Logging.
    }

    override fun logDebug(tag: String?, message: String?) = Unit

    override fun logVerbose(tag: String?, message: String?) = Unit

    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {
        SafeLogger.e(TAG, "Termux exception in ${tag.orEmpty()}", e)
    }

    override fun logStackTrace(tag: String?, e: Exception?) {
        SafeLogger.e(TAG, "Termux stacktrace in ${tag.orEmpty()}", e)
    }

    fun onTouchScroll(
        rowsDelta: Int,
        emulator: TerminalEmulator,
        col1Based: Int,
        row1Based: Int
    ): Boolean = viewModel.onTouchScrollSteps(
        rowsDelta = rowsDelta,
        isMouseTrackingActive = emulator.isMouseTrackingActive,
        isAlternateBufferActive = emulator.isAlternateBufferActive,
        isCursorKeysApplicationMode = emulator.isCursorKeysApplicationMode,
        col1Based = col1Based,
        row1Based = row1Based,
        cols = emulator.mColumns,
        rows = emulator.mRows
    )

    private fun applyRoxTermPalette(emulator: TerminalEmulator) {
        val palette = emulator.mColors.mCurrentColors
        if (palette.size > TextStyle.COLOR_INDEX_CURSOR) {
            palette[TextStyle.COLOR_INDEX_FOREGROUND] = TERMINAL_FG_COLOR
            palette[TextStyle.COLOR_INDEX_BACKGROUND] = TERMINAL_BG_COLOR
            palette[TextStyle.COLOR_INDEX_CURSOR] = TERMINAL_CURSOR_COLOR
        }
    }
}

/**
 * Mode tata letak adaptif layar terminal berdasarkan orientasi dan sisa tinggi viewport di atas IME.
 */
internal data class TerminalLayoutMode(
    val isCompactTopBar: Boolean,
    val isSingleRowExtraKeys: Boolean,
    val shouldShowExtraKeys: Boolean
)

/**
 * Menentukan mode kompak TopBar, jumlah baris `ExtraKeysBar`, serta visibilitas `ExtraKeysBar`
 * agar area `TerminalView` tidak pernah terhimpit menjadi `0 px` saat keyboard dibuka di lanskap.
 */
internal fun computeTerminalLayoutMode(
    isLandscape: Boolean,
    availableHeightDp: Float,
    userExtraKeysOverride: Boolean? = null,
    isHeaderHidden: Boolean = false
): TerminalLayoutMode {
    val isCompact = isLandscape || availableHeightDp < COMPACT_HEIGHT_THRESHOLD_DP
    val tinyThreshold = if (isHeaderHidden) {
        ULTRA_COMPACT_HEIGHT_HIDDEN_HEADER_THRESHOLD_DP
    } else {
        ULTRA_COMPACT_HEIGHT_THRESHOLD_DP
    }
    val autoHideForTinyViewport = isCompact && availableHeightDp < tinyThreshold
    val shouldShowExtraKeys = userExtraKeysOverride ?: !autoHideForTinyViewport
    return TerminalLayoutMode(
        isCompactTopBar = isCompact,
        isSingleRowExtraKeys = isCompact,
        shouldShowExtraKeys = shouldShowExtraKeys
    )
}

@SuppressLint("ClickableViewAccessibility")
private fun attachTerminalTouchScrollAndFocusHook(
    view: TerminalView,
    controller: TermuxBridgeController
) {
    val scroller = Scroller(view.context)
    var scrollRemainderPx = 0f
    var multiTouchActive = false
    var activeFlingRunnable: Runnable? = null

    fun cancelActiveFling() {
        activeFlingRunnable?.let { view.removeCallbacks(it) }
        activeFlingRunnable = null
        if (!scroller.isFinished) {
            scroller.forceFinished(true)
        }
    }

    fun resolveCoordinates(anchor: MotionEvent, emulator: TerminalEmulator): Pair<Int, Int> {
        val raw = view.getColumnAndRow(anchor, false)
        return TerminalTouchScrollLogic.toOneBasedCoordinates(
            col0Based = raw.getOrNull(0) ?: 0,
            row0Based = raw.getOrNull(1) ?: 0,
            cols = emulator.mColumns,
            rows = emulator.mRows
        )
    }

    val gestureDetector = GestureDetector(
        view.context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                if (multiTouchActive || view.isSelectingText || e2.pointerCount > 1) {
                    return false
                }
                val emulator = view.mEmulator ?: return false
                if (!emulator.isMouseTrackingActive && !emulator.isAlternateBufferActive) {
                    scrollRemainderPx = 0f
                    return false
                }
                if (abs(distanceY) >= abs(distanceX)) {
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                }
                val lineSpacingPx = resolveTerminalLineSpacingPx(view, emulator)
                val step = TerminalTouchScrollLogic.accumulateScrollRows(
                    accumulatedPx = scrollRemainderPx,
                    distanceY = distanceY,
                    lineSpacingPx = lineSpacingPx
                )
                scrollRemainderPx = step.remainingPx
                if (step.rowsDelta != 0) {
                    val (col1, row1) = resolveCoordinates(e1 ?: e2, emulator)
                    controller.onTouchScroll(step.rowsDelta, emulator, col1, row1)
                }
                return true
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (multiTouchActive || view.isSelectingText || e2.pointerCount > 1) {
                    return false
                }
                val emulator = view.mEmulator ?: return false
                if (!emulator.isMouseTrackingActive && !emulator.isAlternateBufferActive) {
                    return false
                }
                cancelActiveFling()
                val maxFlingRows = (emulator.mRows / 2).coerceAtLeast(1)
                val scaledVelocityY = -(velocityY * FLING_VELOCITY_FACTOR).roundToInt()
                scroller.fling(0, 0, 0, scaledVelocityY, 0, 0, -maxFlingRows, maxFlingRows)
                val (flingCol1, flingRow1) = resolveCoordinates(e1 ?: e2, emulator)

                val runnable = object : Runnable {
                    private var lastY = 0

                    override fun run() {
                        val emu = view.mEmulator
                        val canContinue = view.isAttachedToWindow &&
                            !multiTouchActive &&
                            !view.isSelectingText &&
                            emu != null &&
                            (emu.isMouseTrackingActive || emu.isAlternateBufferActive)
                        if (!canContinue) {
                            cancelActiveFling()
                            return
                        }
                        val hasMore = scroller.computeScrollOffset()
                        val currY = scroller.currY
                        val deltaRows = currY - lastY
                        lastY = currY
                        if (deltaRows != 0) {
                            controller.onTouchScroll(deltaRows, emu, flingCol1, flingRow1)
                        }
                        if (hasMore && !scroller.isFinished) {
                            view.postOnAnimation(this)
                        } else {
                            activeFlingRunnable = null
                        }
                    }
                }
                activeFlingRunnable = runnable
                view.postOnAnimation(runnable)
                return true
            }
        }
    )

    view.addOnAttachStateChangeListener(
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) {
                cancelActiveFling()
            }
        }
    )

    view.setOnTouchListener { target, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                multiTouchActive = false
                scrollRemainderPx = 0f
                cancelActiveFling()
                if (!target.hasFocus()) {
                    target.requestFocus()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multiTouchActive = true
                scrollRemainderPx = 0f
                cancelActiveFling()
            }
        }

        if (!event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            if (view.isSelectingText || event.pointerCount > 1) {
                cancelActiveFling()
                scrollRemainderPx = 0f
            } else {
                gestureDetector.onTouchEvent(event)
            }
        }
        false
    }
}

private fun resolveTerminalLineSpacingPx(view: TerminalView, emulator: TerminalEmulator): Float {
    if (emulator.mRows >= 2) {
        val spacing = view.getPointY(1) - view.getPointY(0)
        if (spacing > 0) return spacing.toFloat()
    }
    val rows = emulator.mRows.coerceAtLeast(1)
    return (view.height.toFloat() / rows.toFloat()).coerceAtLeast(1f)
}

private fun focusTerminalAndShowKeyboard(
    view: TerminalView,
    showKeyboard: Boolean,
    onRequestComposeFocus: () -> Unit = {}
) {
    if (!view.isAttachedToWindow) return
    onRequestComposeFocus()
    if (!view.hasFocus()) {
        view.requestFocus()
    }
    view.post {
        if (!view.isAttachedToWindow) return@post
        onRequestComposeFocus()
        if (!view.hasFocus()) {
            view.requestFocus()
        }
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return@post
        if (!imm.isActive(view)) {
            imm.restartInput(view)
        }
        if (!showKeyboard) return@post
        if (!imm.showSoftInput(view, 0)) {
            view.postDelayed({
                if (!view.isAttachedToWindow) return@postDelayed
                onRequestComposeFocus()
                if (!view.hasFocus()) {
                    view.requestFocus()
                }
                if (!imm.isActive(view)) {
                    imm.restartInput(view)
                }
                imm.showSoftInput(view, 0)
            }, IMM_RETRY_DELAY_MS)
        }
    }
}

/**
 * Spesifikasi proses shell lokal minimal sebagai wadah [TerminalEmulator] pada mesin Termux.
 */
internal data class LocalStubShellSpec(
    val executablePath: String,
    val cwd: String,
    val args: Array<String>,
    val env: Array<String>
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LocalStubShellSpec) return false
        return executablePath == other.executablePath &&
            cwd == other.cwd &&
            args.contentEquals(other.args) &&
            env.contentEquals(other.env)
    }

    override fun hashCode(): Int {
        var result = executablePath.hashCode()
        result = 31 * result + cwd.hashCode()
        result = 31 * result + args.contentHashCode()
        result = 31 * result + env.contentHashCode()
        return result
    }
}

/**
 * Menyusun konfigurasi shell lokal dengan `PATH` lengkap dan fallback `filesDir` yang aman.
 */
internal fun buildLocalStubShellSpec(filesDirPath: String?): LocalStubShellSpec {
    val resolvedCwd = filesDirPath?.trim()?.takeIf { it.isNotEmpty() } ?: "/"
    return LocalStubShellSpec(
        executablePath = LOCAL_STUB_SHELL,
        cwd = resolvedCwd,
        args = arrayOf(LOCAL_STUB_SHELL, "-c", LOCAL_STUB_CMD),
        env = arrayOf(
            "TERM=xterm-256color",
            "PATH=/system/bin:/vendor/bin:/product/bin"
        )
    )
}

/**
 * Memastikan pustaka native Termux (`libtermux.so`) dapat dimuat sebelum menyentuh JNI [TerminalSession].
 */
internal fun ensureTermuxNativeLibraryLoaded(
    loader: (String) -> Unit = { libName -> System.loadLibrary(libName) }
): LinkageError? {
    return try {
        loader(TERMUX_NATIVE_LIB)
        null
    } catch (error: LinkageError) {
        SafeLogger.e(TAG, "Gagal memuat pustaka native Termux ($TERMUX_NATIVE_LIB)", error)
        error
    }
}

private fun spToPx(context: Context, fontSizeSp: Int): Int {
    val px = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        fontSizeSp.toFloat(),
        context.resources.displayMetrics
    )
    return px.roundToInt().coerceAtLeast(MIN_FONT_PX)
}

private fun copyTextToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(CLIPBOARD_LABEL, text))
}

private fun readClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount <= 0) return null
    return clip.getItemAt(0)?.coerceToText(context)?.toString()
}

private const val TAG = "TerminalScreen"
private const val CLIPBOARD_LABEL = "YGG Terminal"
private const val TERMUX_NATIVE_LIB = "termux"
private const val NATIVE_LIB_ERROR_MESSAGE =
    "Pustaka native Termux (libtermux.so) tidak kompatibel dengan ABI atau ukuran halaman memori perangkat ini."
private const val LOCAL_STUB_SHELL = "/system/bin/sh"
private const val LOCAL_STUB_CMD =
    "stty raw -echo >/dev/null 2>&1; " +
        "if [ -x /system/bin/sleep ]; then exec /system/bin/sleep 86400; " +
        "elif command -v sleep >/dev/null 2>&1; then exec sleep 86400; " +
        "else while read -r _; do :; done; fi"
private const val CURSOR_BLINK_MS = 500
private const val MIN_FONT_PX = 8
private const val DEFAULT_RETRY_COLS = 80
private const val DEFAULT_RETRY_ROWS = 24
private const val COMPACT_HEIGHT_THRESHOLD_DP = 480f
private const val ULTRA_COMPACT_HEIGHT_THRESHOLD_DP = 112f
private const val ULTRA_COMPACT_HEIGHT_HIDDEN_HEADER_THRESHOLD_DP = 76f
private const val IMM_RETRY_DELAY_MS = 50L
private const val FLING_VELOCITY_FACTOR = 0.25f
private const val TERMINAL_BG_COLOR = 0xFF0B0D10.toInt()
private const val TERMINAL_FG_COLOR = 0xFFE8ECF2.toInt()
private const val TERMINAL_CURSOR_COLOR = 0xFFE11D48.toInt()
internal const val DEFAULT_TERMINAL_HEADER_HIDDEN = true
