package com.roxymayford.roxterm.data.ssh

import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.domain.repository.VaultRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Hasil kesiapan sesi SSH latar belakang sebelum antrean upload atau download menjalankan SFTP.
 */
sealed interface SshTransferReadyResult {
    data object Connected : SshTransferReadyResult
    data class TransientFailure(val reason: String) : SshTransferReadyResult
    data class PermanentFailure(val reason: String) : SshTransferReadyResult
}

/**
 * Helper terpadu untuk memastikan koneksi SSH aktif sebelum worker transfer SFTP berjalan,
 * sekaligus membedakan penolakan permanen (profil hilang, host-key/auth) vs gangguan jaringan sementara.
 */
class SshTransferReadyHelper(
    private val sshRepository: SshRepository,
    private val vaultRepository: VaultRepository,
    private val connectionStateMachine: ConnectionStateMachine,
    private val logTag: String = "SshTransferReady"
) {

    suspend fun ensureReady(): SshTransferReadyResult {
        if (sshRepository.connectionState.value is ConnectionState.Connected) {
            return SshTransferReadyResult.Connected
        }

        val profile: SshProfile = vaultRepository.loadDefaultProfile()
            ?: return SshTransferReadyResult.PermanentFailure("Profil SSH belum dikonfigurasi di aplikasi.")

        return when (val currentSm = connectionStateMachine.state.value) {
            is ConnectionState.AwaitingHostKeyTrust,
            is ConnectionState.HostKeyMismatch -> SshTransferReadyResult.PermanentFailure(
                "Verifikasi host key SSH diperlukan sebelum transfer dapat dilanjutkan."
            )
            else -> {
                SafeLogger.i(logTag, "Attempting SSH reconnect from background transfer processor")
                if (currentSm !is ConnectionState.Connecting) {
                    connectionStateMachine.connect(profile)
                }
                when (val outcomeState = awaitTerminalConnectState()) {
                    is ConnectionState.Connected -> SshTransferReadyResult.Connected
                    is ConnectionState.AwaitingHostKeyTrust,
                    is ConnectionState.HostKeyMismatch -> SshTransferReadyResult.PermanentFailure(
                        "Perubahan atau verifikasi host key SSH membutuhkan konfirmasi pengguna."
                    )
                    is ConnectionState.Failed -> {
                        val isPermanentAuth = outcomeState.reason.contains("autentikasi", ignoreCase = true) ||
                            outcomeState.reason.contains("kunci", ignoreCase = true) ||
                            outcomeState.reason.contains("Auth", ignoreCase = true)
                        if (isPermanentAuth) {
                            SshTransferReadyResult.PermanentFailure(outcomeState.reason)
                        } else {
                            SshTransferReadyResult.TransientFailure(outcomeState.reason)
                        }
                    }
                    else -> {
                        when (val direct = sshRepository.connect(profile)) {
                            is SshResult.Success -> {
                                connectionStateMachine.adoptConnectedSession(profile)
                                SshTransferReadyResult.Connected
                            }
                            is SshResult.Failure.HostKeyUntrusted,
                            is SshResult.Failure.HostKeyMismatch,
                            is SshResult.Failure.AuthenticationFailed -> {
                                SshTransferReadyResult.PermanentFailure(direct.message)
                            }
                            is SshResult.Failure -> SshTransferReadyResult.TransientFailure(direct.message)
                        }
                    }
                }
            }
        }
    }

    private suspend fun awaitTerminalConnectState(): ConnectionState? {
        return withTimeoutOrNull(SSH_CONNECT_WAIT_TIMEOUT_MS) {
            connectionStateMachine.state.first { state ->
                state is ConnectionState.Connected ||
                    state is ConnectionState.AwaitingHostKeyTrust ||
                    state is ConnectionState.HostKeyMismatch ||
                    state is ConnectionState.Failed
            }
        }
    }

    private companion object {
        const val SSH_CONNECT_WAIT_TIMEOUT_MS = 20_000L
    }
}
