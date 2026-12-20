package com.roxymayford.roxterm.ui.terminal

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.data.ssh.PtyBridgeState
import com.roxymayford.roxterm.data.ssh.SshPtyBridge
import com.roxymayford.roxterm.data.ssh.TerminalOutputSink
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * State tampilan untuk layar terminal penuh [TerminalScreen].
 */
@Immutable
data class TerminalUiState(
    val sessionName: String,
    val fontSizeSp: Int = TerminalViewModel.DEFAULT_FONT_SIZE_SP,
    val cols: Int = 0,
    val rows: Int = 0,
    val terminalTitle: String = "",
    val modifierState: ExtraKeysModifierState = ExtraKeysModifierState(),
    val bridgeState: PtyBridgeState = PtyBridgeState.Idle,
    val isCursorApplicationMode: Boolean = false,
    val isCopyModeActive: Boolean = false,
    val isDetaching: Boolean = false,
    val userMessage: String? = null
)

/**
 * Kejadian satu kali (*one-shot effect*) untuk interaksi platform pada layar terminal.
 */
sealed interface TerminalUiEffect {
    data object RequestCopySelection : TerminalUiEffect

    data object RequestPasteClipboard : TerminalUiEffect

    data object NavigateBack : TerminalUiEffect
}

/**
 * Mengelola siklus sesi PTY SSH, dimensi jendela, ukuran huruf *pinch-to-zoom*,
 * status tombol modifier *sticky*, serta pelepasan (*detach*) sesi secara aman.
 */
class TerminalViewModel(
    rawSessionName: String,
    private val sshRepository: SshRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val ptyBridge: SshPtyBridge = SshPtyBridge(sshRepository, dispatchers)
) : ViewModel() {

    private val validatedNameResult: Result<String> = runCatching {
        ShellQuoteEscaper.validateSessionName(rawSessionName)
    }

    private val resolvedSessionName: String =
        validatedNameResult.getOrElse { rawSessionName.trim().ifEmpty { "agent" } }

    private val initialBridgeState: PtyBridgeState = validatedNameResult.exceptionOrNull()?.let { err ->
        PtyBridgeState.Error(err.message ?: "Nama sesi tmux tidak valid.")
    } ?: PtyBridgeState.Idle

    private val _uiState = MutableStateFlow(
        TerminalUiState(
            sessionName = resolvedSessionName,
            bridgeState = initialBridgeState
        )
    )
    val uiState: StateFlow<TerminalUiState> = _uiState.asStateFlow()

    private val _effects = Channel<TerminalUiEffect>(Channel.BUFFERED)
    val effects: Flow<TerminalUiEffect> = _effects.receiveAsFlow()

    private var hasStartedPty = false
    private var resizeDebounceJob: Job? = null
    private val sgrMouseTracker = TerminalSgrMouseTracker()
    @Volatile
    private var lastSubmittedDimensions: DimensionsSnapshot? = null
    @Volatile
    private var activeSinkIdentity: TerminalOutputSink? = null
    private val delegatingSink = object : TerminalOutputSink {
        override fun appendBytes(bytes: ByteArray, length: Int) {
            sgrMouseTracker.consume(bytes, length)
            activeSinkIdentity?.appendBytes(bytes, length)
        }

        override fun onSessionClosed(reason: String?) {
            activeSinkIdentity?.onSessionClosed(reason)
        }
    }

    init {
        viewModelScope.launch {
            ptyBridge.state.collect { bridgeState ->
                if (validatedNameResult.isFailure && bridgeState == PtyBridgeState.Idle) {
                    return@collect
                }
                _uiState.update { current ->
                    current.copy(bridgeState = bridgeState)
                }
            }
        }
    }

    /**
     * Dipanggil saat `TerminalView` selesai tata letak atau berubah ukuran (IME / zoom / rotasi).
     * Membuka saluran PTY pada dimensi valid pertama, dan mengirim `window-change` pada perubahan berikutnya.
     */
    fun onTerminalDimensionsChanged(
        cols: Int,
        rows: Int,
        widthPx: Int,
        heightPx: Int,
        sink: TerminalOutputSink
    ) {
        if (validatedNameResult.isFailure) return
        if (cols <= 0 || rows <= 0 || widthPx <= 0 || heightPx <= 0) return

        val snapshot = DimensionsSnapshot(cols, rows, widthPx, heightPx)
        _uiState.update { it.copy(cols = cols, rows = rows) }

        val previousSink = activeSinkIdentity
        activeSinkIdentity = sink

        if (!hasStartedPty) {
            hasStartedPty = true
            lastSubmittedDimensions = snapshot
            launchAttachPty(snapshot, delegatingSink)
            return
        }

        if (previousSink !== sink) {
            lastSubmittedDimensions = snapshot
            resizeDebounceJob?.cancel()
            if (ptyBridge.state.value !is PtyBridgeState.Connecting) {
                launchAttachPty(snapshot, delegatingSink)
            }
            return
        }

        if (lastSubmittedDimensions == snapshot) return
        lastSubmittedDimensions = snapshot

        resizeDebounceJob?.cancel()
        resizeDebounceJob = viewModelScope.launch {
            delay(RESIZE_DEBOUNCE_MS)
            ptyBridge.resize(cols, rows, widthPx, heightPx)
        }
    }

    /**
     * Melepaskan referensi penerima output UI saat `TerminalRoute` di-dispose tanpa memutus PTY.
     */
    fun clearOutputSink(sink: TerminalOutputSink) {
        if (activeSinkIdentity === sink) {
            activeSinkIdentity = null
        }
    }

    /**
     * Mencoba menyambung ulang ke sesi PTY `tmux` yang sama setelah kegagalan atau putus koneksi.
     */
    fun retryAttach(
        cols: Int,
        rows: Int,
        widthPx: Int,
        heightPx: Int,
        sink: TerminalOutputSink
    ) {
        if (validatedNameResult.isFailure) return
        val safeCols = cols.coerceAtLeast(DEFAULT_FALLBACK_COLS)
        val safeRows = rows.coerceAtLeast(DEFAULT_FALLBACK_ROWS)
        val snapshot = DimensionsSnapshot(safeCols, safeRows, widthPx.coerceAtLeast(0), heightPx.coerceAtLeast(0))
        activeSinkIdentity = sink
        hasStartedPty = true
        lastSubmittedDimensions = snapshot
        launchAttachPty(snapshot, delegatingSink)
    }

    /**
     * Memproses gestur *pinch-to-zoom* dari Termux `TerminalViewClient.onScale`
     * dan menjepit ukuran huruf pada rentang `10..22 sp`.
     */
    fun onScaleGesture(accumulatedScale: Float): Float {
        if (accumulatedScale <= 0f) return 1.0f
        val currentSp = _uiState.value.fontSizeSp
        val nextSp = when {
            accumulatedScale >= SCALE_STEP_UP_THRESHOLD ->
                (currentSp + 1).coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)
            accumulatedScale <= SCALE_STEP_DOWN_THRESHOLD ->
                (currentSp - 1).coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)
            else -> return accumulatedScale
        }
        if (nextSp != currentSp) {
            _uiState.update { it.copy(fontSizeSp = nextSp) }
        }
        return 1.0f
    }

    /**
     * Mengubah ukuran huruf terminal secara eksplisit dalam rentang `10..22 sp`.
     */
    fun setFontSizeSp(targetSp: Float) {
        val clamped = targetSp.roundToInt().coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)
        _uiState.update { it.copy(fontSizeSp = clamped) }
    }

    /**
     * Memproses penekanan tombol pada `ExtraKeysBar` (termasuk reset otomatis modifier *sticky*).
     */
    fun onExtraKeyPressed(key: ExtraKeySpec) {
        val current = _uiState.value
        val result = ExtraKeysLogic.onKeyPressed(
            key = key,
            modifiers = current.modifierState,
            cursorApplicationMode = current.isCursorApplicationMode
        )
        _uiState.update { it.copy(modifierState = result.nextModifiers) }
        result.bytesToSend?.let { bytes ->
            ptyBridge.sendBytes(bytes)
        }
        when (result.uiEffect) {
            ExtraKeyUiEffect.COPY_SELECTION -> _effects.trySend(TerminalUiEffect.RequestCopySelection)
            ExtraKeyUiEffect.PASTE_CLIPBOARD -> _effects.trySend(TerminalUiEffect.RequestPasteClipboard)
            ExtraKeyUiEffect.NONE -> Unit
        }
    }

    /**
     * Mengirim urutan escape kunci khusus dari papan ketik fisik dan me-reset modifier *sticky*.
     */
    fun onTerminalKeyCodeSequence(sequence: String) {
        if (sequence.isEmpty()) return
        ptyBridge.sendText(sequence)
        resetStickyModifiersIfNeeded()
    }

    /**
     * Mengirim input teks utuh (misalnya kejadian multi-karakter IME/perangkat keras) ke PTY.
     */
    fun onTerminalMultipleCharacters(characters: String) {
        if (characters.isEmpty()) return
        ptyBridge.sendText(characters)
        resetStickyModifiersIfNeeded()
    }

    /**
     * Mengirim satu *code point* ketikan beserta modifier *sticky* `CTRL`/`ALT` ke PTY.
     */
    fun onTerminalCodePoint(
        codePoint: Int,
        hardwareCtrlDown: Boolean,
        hardwareAltDown: Boolean
    ) {
        val currentModifiers = _uiState.value.modifierState
        val result = ExtraKeysLogic.onCodePointInput(
            codePoint = codePoint,
            modifiers = currentModifiers,
            hardwareCtrlDown = hardwareCtrlDown,
            hardwareAltDown = hardwareAltDown
        )
        _uiState.update { it.copy(modifierState = result.nextModifiers) }
        result.bytesToSend?.let { bytes ->
            ptyBridge.sendBytes(bytes)
        }
    }

    /**
     * Mengirim urutan gulir sentuh (roda mouse SGR/X10 atau tombol panah buffer alternatif) ke PTY SSH
     * saat `TerminalView` berada dalam mode pelacakan mouse atau layar alternatif seperti `tmux`.
     */
    fun onTouchScrollSteps(
        rowsDelta: Int,
        isMouseTrackingActive: Boolean,
        isAlternateBufferActive: Boolean,
        isCursorKeysApplicationMode: Boolean,
        col1Based: Int,
        row1Based: Int,
        cols: Int,
        rows: Int
    ): Boolean {
        val payload = TerminalTouchScrollLogic.buildScrollBytes(
            rowsDelta = rowsDelta,
            isMouseTrackingActive = isMouseTrackingActive,
            isAlternateBufferActive = isAlternateBufferActive,
            isSgrMouseMode = sgrMouseTracker.isSgrMouseModeEnabled,
            isCursorKeysApplicationMode = isCursorKeysApplicationMode,
            col1Based = col1Based,
            row1Based = row1Based,
            cols = cols,
            rows = rows
        ) ?: return false
        return ptyBridge.sendBytes(payload)
    }

    /**
     * Mengirim teks tempel papan klip ke PTY setelah sanitasi urutan kontrol.
     */
    fun pasteClipboardText(text: String, bracketedPaste: Boolean = false) {
        if (text.isEmpty()) return
        ptyBridge.sendPaste(text, bracketedPaste)
    }

    fun onTerminalTitleChanged(title: String) {
        val normalized = title.trim()
        _uiState.update { current ->
            if (current.terminalTitle == normalized) current else current.copy(terminalTitle = normalized)
        }
    }

    fun onCursorApplicationModeChanged(enabled: Boolean) {
        _uiState.update { current ->
            if (current.isCursorApplicationMode == enabled) {
                current
            } else {
                current.copy(isCursorApplicationMode = enabled)
            }
        }
    }

    fun onCopyModeChanged(active: Boolean) {
        _uiState.update { current ->
            if (current.isCopyModeActive == active) current else current.copy(isCopyModeActive = active)
        }
    }

    fun postUserMessage(message: String) {
        _uiState.update { it.copy(userMessage = message) }
    }

    fun clearUserMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    /**
     * Melepas koneksi PTY secara bersih tanpa membunuh sesi `tmux` di server, lalu kembali.
     */
    fun detachAndNavigateBack() {
        if (_uiState.value.isDetaching) return
        _uiState.update { it.copy(isDetaching = true) }
        resizeDebounceJob?.cancel()
        viewModelScope.launch {
            withTimeoutOrNull(DETACH_WAIT_MS) {
                ptyBridge.detach()
            }
            _effects.send(TerminalUiEffect.NavigateBack)
        }
    }

    override fun onCleared() {
        resizeDebounceJob?.cancel()
        activeSinkIdentity = null
        sgrMouseTracker.reset()
        ptyBridge.detachAsync()
        super.onCleared()
    }

    private fun launchAttachPty(snapshot: DimensionsSnapshot, sink: TerminalOutputSink) {
        sgrMouseTracker.reset()
        viewModelScope.launch {
            val result = ptyBridge.attach(
                scope = viewModelScope,
                sessionName = resolvedSessionName,
                cols = snapshot.cols,
                rows = snapshot.rows,
                widthPx = snapshot.widthPx,
                heightPx = snapshot.heightPx,
                sink = sink
            )
            if (result is SshResult.Failure) {
                hasStartedPty = false
            } else {
                val latest = lastSubmittedDimensions
                if (latest != null && latest != snapshot) {
                    ptyBridge.resize(latest.cols, latest.rows, latest.widthPx, latest.heightPx)
                }
            }
        }
    }

    private fun resetStickyModifiersIfNeeded() {
        _uiState.update { current ->
            if (current.modifierState.ctrlActive || current.modifierState.altActive) {
                current.copy(modifierState = ExtraKeysModifierState())
            } else {
                current
            }
        }
    }

    private data class DimensionsSnapshot(
        val cols: Int,
        val rows: Int,
        val widthPx: Int,
        val heightPx: Int
    )

    companion object {
        const val MIN_FONT_SIZE_SP = 10
        const val MAX_FONT_SIZE_SP = 22
        const val DEFAULT_FONT_SIZE_SP = 14

        private const val SCALE_STEP_UP_THRESHOLD = 1.08f
        private const val SCALE_STEP_DOWN_THRESHOLD = 0.92f
        private const val RESIZE_DEBOUNCE_MS = 60L
        private const val DETACH_WAIT_MS = 1_500L
        private const val DEFAULT_FALLBACK_COLS = 80
        private const val DEFAULT_FALLBACK_ROWS = 24

        /**
         * Factory sederhana untuk membuat [TerminalViewModel] per sesi agen.
         */
        fun factory(
            sessionName: String,
            sshRepository: SshRepository,
            dispatchers: AppDispatchers = DefaultAppDispatchers
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    if (modelClass.isAssignableFrom(TerminalViewModel::class.java)) {
                        return TerminalViewModel(
                            rawSessionName = sessionName,
                            sshRepository = sshRepository,
                            dispatchers = dispatchers
                        ) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
        }
    }
}
