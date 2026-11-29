package com.roxymayford.roxterm.ui.settings

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.security.AndroidKeystoreVault
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.data.ssh.SshConnectionManager
import com.roxymayford.roxterm.data.tmux.TmuxClientImpl
import com.roxymayford.roxterm.domain.model.AgentSession
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.ProjectDirectory
import com.roxymayford.roxterm.domain.model.ProjectDirectoryResolver
import com.roxymayford.roxterm.domain.model.SshKeyIdentity
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.domain.repository.TmuxRepository
import com.roxymayford.roxterm.domain.repository.VaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Keadaan UI Tahap 1 untuk layar pengaturan koneksi SSH, manajemen kunci, TOFU, dan uji sesi tmux.
 */
@Immutable
data class Stage1UiState(
    val hostInput: String = "",
    val portInput: String = "22",
    val usernameInput: String = "ubuntu",
    val keyAlias: String = DEFAULT_KEY_ALIAS,
    val keyIdentity: SshKeyIdentity? = null,
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val sessions: List<AgentSession> = emptyList(),
    val capturedPreview: String? = null,
    val capturedSessionName: String? = null,
    val isBusy: Boolean = false,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
    val projectDirectories: List<ProjectDirectory> = emptyList(),
    val isLoadingProjectDirectories: Boolean = false,
    val projectDirectoriesError: String? = null
) {
    companion object {
        const val DEFAULT_KEY_ALIAS = "roxterm_ed25519"
    }
}

private data class DraftFormState(
    val hostInput: String = "",
    val portInput: String = "22",
    val usernameInput: String = "ubuntu",
    val keyAlias: String = Stage1UiState.DEFAULT_KEY_ALIAS,
    val keyIdentity: SshKeyIdentity? = null,
    val sessions: List<AgentSession> = emptyList(),
    val capturedPreview: String? = null,
    val capturedSessionName: String? = null,
    val isBusy: Boolean = false,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
    val projectDirectories: List<ProjectDirectory> = emptyList(),
    val isLoadingProjectDirectories: Boolean = false,
    val projectDirectoriesError: String? = null
)

/**
 * Kejadian satu kali (*one-shot effect*) dari layar Login / Pengaturan SSH.
 */
sealed interface LoginUiEffect {
    data object EnterWorld : LoginUiEffect
}

/**
 * ViewModel layar Login & Pengaturan SSH yang mengoordinasikan vault terenkripsi,
 * koneksi SSH TOFU, handoff ke [ConnectionStateMachine], serta kontrol dasar tmux.
 */
class Stage1ViewModel(
    private val vaultRepository: VaultRepository,
    private val sshRepository: SshRepository,
    private val tmuxRepository: TmuxRepository,
    private val connectionStateMachine: ConnectionStateMachine? = null
) : ViewModel() {

    private val draftState = MutableStateFlow(DraftFormState())
    private val _effects = Channel<LoginUiEffect>(Channel.BUFFERED)
    val effects: Flow<LoginUiEffect> = _effects.receiveAsFlow()

    @Volatile
    private var hasUserEditedForm = false
    private var directoryScanJob: Job? = null

    val uiState: StateFlow<Stage1UiState> = combine(
        draftState,
        sshRepository.connectionState
    ) { draft, connState ->
        Stage1UiState(
            hostInput = draft.hostInput,
            portInput = draft.portInput,
            usernameInput = draft.usernameInput,
            keyAlias = draft.keyAlias,
            keyIdentity = draft.keyIdentity,
            connectionState = connState,
            sessions = draft.sessions,
            capturedPreview = draft.capturedPreview,
            capturedSessionName = draft.capturedSessionName,
            isBusy = draft.isBusy,
            infoMessage = draft.infoMessage,
            errorMessage = draft.errorMessage,
            projectDirectories = draft.projectDirectories,
            isLoadingProjectDirectories = draft.isLoadingProjectDirectories,
            projectDirectoriesError = draft.projectDirectoriesError
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = Stage1UiState()
    )

    init {
        loadInitialVaultState()
    }

    private fun loadInitialVaultState() {
        viewModelScope.launch {
            runSafeAction(showSpinner = false) {
                val savedProfile = vaultRepository.loadDefaultProfile()
                val alias = savedProfile?.keyAlias ?: Stage1UiState.DEFAULT_KEY_ALIAS
                val keyIdentity = vaultRepository.getKeyIdentity(alias)
                draftState.update { state ->
                    if (hasUserEditedForm) {
                        state.copy(
                            keyAlias = alias,
                            keyIdentity = keyIdentity
                        )
                    } else {
                        state.copy(
                            hostInput = savedProfile?.host.orEmpty(),
                            portInput = (savedProfile?.port ?: 22).toString(),
                            usernameInput = savedProfile?.username ?: "ubuntu",
                            keyAlias = alias,
                            keyIdentity = keyIdentity
                        )
                    }
                }
                if (sshRepository.connectionState.value is ConnectionState.Connected) {
                    refreshSessionsInternal()
                    onRefreshProjectDirectories()
                }
            }
        }
    }

    fun onHostChanged(value: String) {
        hasUserEditedForm = true
        draftState.update { it.copy(hostInput = value, errorMessage = null) }
    }

    fun onPortChanged(value: String) {
        hasUserEditedForm = true
        val digitsOnly = value.filter { it.isDigit() }.take(5)
        draftState.update { it.copy(portInput = digitsOnly, errorMessage = null) }
    }

    fun onUsernameChanged(value: String) {
        hasUserEditedForm = true
        draftState.update { it.copy(usernameInput = value, errorMessage = null) }
    }

    fun onClearMessages() {
        draftState.update { it.copy(infoMessage = null, errorMessage = null) }
    }

    fun onNotifyPublicKeyCopied() {
        draftState.update { it.copy(infoMessage = "Public key disalin ke clipboard.", errorMessage = null) }
    }

    fun onGenerateOrLoadKey() {
        viewModelScope.launch {
            runSafeAction {
                val alias = draftState.value.keyAlias
                val identity = vaultRepository.generateOrLoadEd25519Key(alias = alias)
                draftState.update {
                    it.copy(
                        keyIdentity = identity,
                        infoMessage = "Kunci Ed25519 siap (${identity.sha256Fingerprint}).",
                        errorMessage = null
                    )
                }
            }
        }
    }

    fun onImportPrivateKey(privateKeyText: String, passphrase: String?) {
        viewModelScope.launch {
            runSafeAction {
                val alias = draftState.value.keyAlias
                val identity = vaultRepository.importPrivateKeyPem(
                    alias = alias,
                    privateKeyText = privateKeyText,
                    passphrase = passphrase?.ifEmpty { null }
                )
                draftState.update {
                    it.copy(
                        keyIdentity = identity,
                        infoMessage = "Private key diimpor ke vault terenkripsi.",
                        errorMessage = null
                    )
                }
            }
        }
    }

    fun onConnectClicked() {
        val profile = buildValidatedProfile() ?: return
        viewModelScope.launch {
            runSafeAction {
                if (vaultRepository.getKeyIdentity(profile.keyAlias) == null) {
                    val generated = vaultRepository.generateOrLoadEd25519Key(profile.keyAlias)
                    draftState.update { it.copy(keyIdentity = generated) }
                }
                vaultRepository.saveDefaultProfile(profile)
                when (val result = sshRepository.connect(profile)) {
                    is SshResult.Success -> {
                        val latencyMs =
                            (sshRepository.connectionState.value as? ConnectionState.Connected)?.serverLatencyMs
                        connectionStateMachine?.adoptConnectedSession(profile, latencyMs)
                        draftState.update {
                            it.copy(
                                infoMessage = "Terhubung ke ${profile.host}:${profile.port}",
                                errorMessage = null
                            )
                        }
                        _effects.trySend(LoginUiEffect.EnterWorld)
                    }
                    is SshResult.Failure.HostKeyUntrusted -> Unit
                    is SshResult.Failure.HostKeyMismatch -> Unit
                    is SshResult.Failure -> {
                        draftState.update { it.copy(errorMessage = result.message, infoMessage = null) }
                    }
                }
            }
        }
    }

    fun onTrustPendingHostKeyAndConnect(pin: HostKeyPin) {
        viewModelScope.launch {
            runSafeAction {
                vaultRepository.saveHostKeyPin(pin)
                val profile = buildValidatedProfile() ?: return@runSafeAction
                when (val result = sshRepository.connect(profile)) {
                    is SshResult.Success -> {
                        val latencyMs =
                            (sshRepository.connectionState.value as? ConnectionState.Connected)?.serverLatencyMs
                        connectionStateMachine?.adoptConnectedSession(profile, latencyMs)
                        draftState.update {
                            it.copy(
                                infoMessage = "Host key dipercaya & terhubung ke ${profile.host}:${profile.port}",
                                errorMessage = null
                            )
                        }
                        _effects.trySend(LoginUiEffect.EnterWorld)
                    }
                    is SshResult.Failure -> {
                        draftState.update { it.copy(errorMessage = result.message, infoMessage = null) }
                    }
                }
            }
        }
    }

    fun onDismissHostKeyDialog() {
        viewModelScope.launch {
            if (connectionStateMachine != null) {
                connectionStateMachine.disconnect()
            } else {
                sshRepository.disconnect()
            }
        }
    }

    fun onResetHostKeyPinAndDisconnect(host: String, port: Int) {
        viewModelScope.launch {
            runSafeAction {
                vaultRepository.deleteHostKeyPin(host, port)
                if (connectionStateMachine != null) {
                    connectionStateMachine.disconnect()
                } else {
                    sshRepository.disconnect()
                }
                draftState.update {
                    it.copy(
                        infoMessage = "Pin host key lama untuk $host:$port dihapus. Silakan hubungkan ulang untuk verifikasi TOFU baru.",
                        errorMessage = null
                    )
                }
            }
        }
    }

    fun onDisconnectClicked() {
        directoryScanJob?.cancel()
        directoryScanJob = null
        viewModelScope.launch {
            if (connectionStateMachine != null) {
                connectionStateMachine.disconnect()
            } else {
                sshRepository.disconnect()
            }
            draftState.update {
                it.copy(
                    sessions = emptyList(),
                    capturedPreview = null,
                    capturedSessionName = null,
                    projectDirectories = emptyList(),
                    isLoadingProjectDirectories = false,
                    projectDirectoriesError = null,
                    infoMessage = "Koneksi SSH diputuskan.",
                    errorMessage = null
                )
            }
        }
    }

    fun onRefreshSessions() {
        viewModelScope.launch {
            runSafeAction {
                refreshSessionsInternal()
            }
        }
    }

    fun onRefreshProjectDirectories() {
        if (sshRepository.connectionState.value !is ConnectionState.Connected) {
            draftState.update { state ->
                state.copy(
                    projectDirectories = ProjectDirectoryResolver.mergeWithFallback(state.projectDirectories),
                    isLoadingProjectDirectories = false,
                    projectDirectoriesError = null
                )
            }
            return
        }
        if (directoryScanJob?.isActive == true) return
        directoryScanJob = viewModelScope.launch {
            draftState.update {
                it.copy(
                    isLoadingProjectDirectories = true,
                    projectDirectoriesError = null,
                    projectDirectories = ProjectDirectoryResolver.mergeWithFallback(it.projectDirectories)
                )
            }
            try {
                when (val res = tmuxRepository.discoverProjectDirectories()) {
                    is SshResult.Success -> {
                        draftState.update {
                            it.copy(
                                projectDirectories = ProjectDirectoryResolver.mergeWithFallback(res.data),
                                isLoadingProjectDirectories = false,
                                projectDirectoriesError = null
                            )
                        }
                    }
                    is SshResult.Failure -> {
                        draftState.update {
                            it.copy(
                                projectDirectories = ProjectDirectoryResolver.mergeWithFallback(it.projectDirectories),
                                isLoadingProjectDirectories = false,
                                projectDirectoriesError = res.message
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                draftState.update {
                    it.copy(
                        projectDirectories = ProjectDirectoryResolver.mergeWithFallback(it.projectDirectories),
                        isLoadingProjectDirectories = false,
                        projectDirectoriesError = e.message ?: "Gagal memindai direktori server."
                    )
                }
            } finally {
                draftState.update { it.copy(isLoadingProjectDirectories = false) }
            }
        }
    }

    fun onCreateSession(sessionName: String, workdir: String) {
        viewModelScope.launch {
            runSafeAction {
                when (val res = tmuxRepository.createAgentSession(sessionName.trim(), workdir.trim().ifEmpty { "~" })) {
                    is SshResult.Success -> {
                        draftState.update { it.copy(infoMessage = "Sesi '$sessionName' dibuat.", errorMessage = null) }
                        refreshSessionsInternal()
                    }
                    is SshResult.Failure -> {
                        draftState.update { it.copy(errorMessage = res.message) }
                    }
                }
            }
        }
    }

    fun onSendInputToSession(sessionName: String, text: String) {
        viewModelScope.launch {
            runSafeAction {
                when (val res = tmuxRepository.sendKeys(sessionName, text, pressEnter = true)) {
                    is SshResult.Success -> {
                        draftState.update { it.copy(infoMessage = "Perintah dikirim ke '$sessionName'.", errorMessage = null) }
                        captureSessionInternal(sessionName)
                        refreshSessionsInternal()
                    }
                    is SshResult.Failure -> {
                        draftState.update { it.copy(errorMessage = res.message) }
                    }
                }
            }
        }
    }

    fun onCaptureSession(sessionName: String) {
        viewModelScope.launch {
            runSafeAction {
                captureSessionInternal(sessionName)
            }
        }
    }

    fun onKillSession(sessionName: String) {
        viewModelScope.launch {
            runSafeAction {
                when (val res = tmuxRepository.killSession(sessionName)) {
                    is SshResult.Success -> {
                        draftState.update {
                            it.copy(
                                infoMessage = "Sesi '$sessionName' dihentikan.",
                                capturedPreview = if (it.capturedSessionName == sessionName) null else it.capturedPreview,
                                capturedSessionName = if (it.capturedSessionName == sessionName) null else it.capturedSessionName
                            )
                        }
                        refreshSessionsInternal()
                    }
                    is SshResult.Failure -> {
                        draftState.update { it.copy(errorMessage = res.message) }
                    }
                }
            }
        }
    }

    fun onDismissCapturePreview() {
        draftState.update { it.copy(capturedPreview = null, capturedSessionName = null) }
    }

    override fun onCleared() {
        directoryScanJob?.cancel()
        directoryScanJob = null
        super.onCleared()
    }

    private suspend fun refreshSessionsInternal() {
        when (val result = tmuxRepository.listAgentSessions()) {
            is SshResult.Success -> {
                draftState.update { it.copy(sessions = result.data, errorMessage = null) }
            }
            is SshResult.Failure -> {
                draftState.update { it.copy(errorMessage = result.message) }
            }
        }
    }

    private suspend fun captureSessionInternal(sessionName: String) {
        when (val res = tmuxRepository.capturePane(sessionName, lines = 40)) {
            is SshResult.Success -> {
                draftState.update {
                    it.copy(
                        capturedSessionName = sessionName,
                        capturedPreview = res.data.ifBlank { "(pane kosong)" },
                        errorMessage = null
                    )
                }
            }
            is SshResult.Failure -> {
                draftState.update { it.copy(errorMessage = res.message) }
            }
        }
    }

    private fun buildValidatedProfile(): SshProfile? {
        val state = draftState.value
        val host = state.hostInput.trim()
        val username = state.usernameInput.trim()
        val port = state.portInput.trim().toIntOrNull()

        if (host.isEmpty()) {
            draftState.update { it.copy(errorMessage = "Host / Tailscale IP wajib diisi.") }
            return null
        }
        if (username.isEmpty()) {
            draftState.update { it.copy(errorMessage = "Username SSH wajib diisi.") }
            return null
        }
        if (port == null || port !in 1..65535) {
            draftState.update { it.copy(errorMessage = "Port SSH harus di antara 1 sampai 65535.") }
            return null
        }

        return SshProfile(
            host = host,
            port = port,
            username = username,
            keyAlias = state.keyAlias
        )
    }

    private suspend fun runSafeAction(
        showSpinner: Boolean = true,
        block: suspend () -> Unit
    ) {
        if (showSpinner) {
            draftState.update { it.copy(isBusy = true) }
        }
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            draftState.update {
                it.copy(errorMessage = e.message ?: "Terjadi kesalahan operasi.")
            }
        } finally {
            if (showSpinner) {
                draftState.update { it.copy(isBusy = false) }
            }
        }
    }

    companion object {
        fun provideFactory(applicationContext: Context): ViewModelProvider.Factory {
            val appCtx = applicationContext.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val dispatchers = DefaultAppDispatchers
                    val vault = AndroidKeystoreVault(appCtx, dispatchers)
                    val ssh = SshConnectionManager(vault, dispatchers)
                    val tmux = TmuxClientImpl(ssh)
                    return Stage1ViewModel(
                        vaultRepository = vault,
                        sshRepository = ssh,
                        tmuxRepository = tmux
                    ) as T
                }
            }
        }
    }
}
