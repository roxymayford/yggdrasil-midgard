package com.roxymayford.roxterm.data.ssh

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/**
 * Kontrak transport minimal yang digunakan [ConnectionStateMachine] untuk menyambung dan memutus sesi SSH.
 */
interface ConnectionTransport {
    suspend fun connect(profile: SshProfile): SshResult<Unit>

    suspend fun disconnect()
}

private class SshRepositoryConnectionTransport(
    private val sshRepository: SshRepository
) : ConnectionTransport {
    override suspend fun connect(profile: SshProfile): SshResult<Unit> = sshRepository.connect(profile)

    override suspend fun disconnect() {
        sshRepository.disconnect()
    }
}

/**
 * Mesin status koneksi SSH berbasis [Mutex] serial dengan exponential backoff (`1s..30s`) ber-jitter,
 * pembatalan aman terhadap coroutine, serta dukungan `triggerRetryNow()` dan `onNetworkAvailable()`.
 */
class ConnectionStateMachine(
    private val transport: ConnectionTransport,
    private val scope: CoroutineScope,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val baseDelayMs: Long = DEFAULT_BASE_DELAY_MS,
    private val maxDelayMs: Long = DEFAULT_MAX_DELAY_MS,
    private val maxJitterMs: Long = DEFAULT_MAX_JITTER_MS,
    private val staleDisconnectTimeoutMs: Long = DEFAULT_STALE_DISCONNECT_TIMEOUT_MS,
    private val jitterProvider: (attempt: Int) -> Long = {
        Random.nextLong(0L, maxJitterMs.coerceAtLeast(1L))
    }
) {

    constructor(
        sshRepository: SshRepository,
        scope: CoroutineScope,
        dispatchers: AppDispatchers = DefaultAppDispatchers,
        baseDelayMs: Long = DEFAULT_BASE_DELAY_MS,
        maxDelayMs: Long = DEFAULT_MAX_DELAY_MS,
        maxJitterMs: Long = DEFAULT_MAX_JITTER_MS,
        staleDisconnectTimeoutMs: Long = DEFAULT_STALE_DISCONNECT_TIMEOUT_MS,
        jitterProvider: (attempt: Int) -> Long = {
            Random.nextLong(0L, maxJitterMs.coerceAtLeast(1L))
        }
    ) : this(
        transport = SshRepositoryConnectionTransport(sshRepository),
        scope = scope,
        dispatchers = dispatchers,
        baseDelayMs = baseDelayMs,
        maxDelayMs = maxDelayMs,
        maxJitterMs = maxJitterMs,
        staleDisconnectTimeoutMs = staleDisconnectTimeoutMs,
        jitterProvider = jitterProvider
    )

    init {
        require(baseDelayMs in 1L..maxDelayMs) {
            "baseDelayMs ($baseDelayMs) harus berada di rentang 1..maxDelayMs ($maxDelayMs)."
        }
        require(maxJitterMs >= 0L) {
            "maxJitterMs tidak boleh negatif."
        }
    }

    private val stateMutex = Mutex()
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private var generation: Long = 0L
    private var activeProfile: SshProfile? = null
    private var reconnectAttempt: Int = 0
    private var backoffJob: Job? = null
    private var attemptJob: Job? = null

    /**
     * Memulai koneksi baru ke [profile], membatalkan timer/upaya reconnect sebelumnya secara aman.
     */
    suspend fun connect(profile: SshProfile) {
        stateMutex.withLock {
            if (activeProfile == profile && _state.value is ConnectionState.Connecting && attemptJob?.isActive == true) {
                return@withLock
            }
            generation += 1L
            val attemptGeneration = generation
            activeProfile = profile
            reconnectAttempt = 0
            cancelJobsLocked()
            launchAttemptLocked(attemptGeneration = attemptGeneration, profile = profile, closeStaleFirst = false)
        }
    }

    /**
     * Mengadopsi sesi SSH yang baru saja berhasil tersambung dari layar Login tanpa memutus
     * atau mengulang handshake socket yang sudah aktif.
     */
    suspend fun adoptConnectedSession(profile: SshProfile, latencyMs: Long? = null) {
        stateMutex.withLock {
            generation += 1L
            activeProfile = profile
            reconnectAttempt = 0
            cancelJobsLocked()
            _state.value = ConnectionState.Connected(
                hostLabel = profile.hostLabel(),
                serverLatencyMs = latencyMs
            )
            SafeLogger.i(TAG, "Adopted connected SSH session (${profile.hostLabel()})")
        }
    }

    /**
     * Memutus koneksi aktif dan menghentikan seluruh timer backoff secara permanen sampai [connect] dipanggil lagi.
     */
    suspend fun disconnect() {
        stateMutex.withLock {
            generation += 1L
            activeProfile = null
            reconnectAttempt = 0
            cancelJobsLocked()
            _state.value = ConnectionState.Disconnected
            withTimeoutOrNull(staleDisconnectTimeoutMs) {
                try {
                    withContext(dispatchers.io) {
                        transport.disconnect()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    SafeLogger.d(TAG, "Ignored disconnect error: ${e.message.orEmpty()}")
                }
            }
            SafeLogger.i(TAG, "Connection state machine disconnected cleanly")
        }
    }

    /**
     * Dipanggil ketika koneksi aktif terputus (keepalive gagal, EOF, atau socket error) untuk memulai backoff.
     */
    suspend fun onConnectionLost(reason: String? = null) {
        stateMutex.withLock {
            val profile = activeProfile ?: return@withLock
            if (_state.value !is ConnectionState.Connected) return@withLock
            generation += 1L
            val gen = generation
            reconnectAttempt = 0
            cancelJobsLocked()
            SafeLogger.w(TAG, "Active SSH connection lost (${reason.orEmpty()}); scheduling reconnect")
            scheduleReconnectLocked(expectedGeneration = gen, profile = profile)
        }
    }

    /**
     * Memicu percobaan ulang seketika saat pengguna menekan tombol *Retry Now*,
     * disinkronkan oleh [stateMutex] agar tidak berpacu dengan timer backoff yang kedaluwarsa bersamaan.
     */
    suspend fun triggerRetryNow() {
        stateMutex.withLock {
            val profile = activeProfile ?: return@withLock
            val current = _state.value
            if (current !is ConnectionState.Reconnecting && current !is ConnectionState.Failed) {
                return@withLock
            }
            if (attemptJob?.isActive == true) {
                return@withLock
            }
            generation += 1L
            val retryGeneration = generation
            cancelJobsLocked()
            SafeLogger.i(TAG, "Manual retry triggered for ${profile.hostLabel()}")
            launchAttemptLocked(attemptGeneration = retryGeneration, profile = profile, closeStaleFirst = false)
        }
    }

    /**
     * Dipanggil ketika [NetworkMonitor] mendeteksi jaringan kembali tersedia atau interface berpindah.
     * Pada state [ConnectionState.Reconnecting], timer backoff dibatalkan seketika; pada perpindahan interface
     * saat [ConnectionState.Connected] atau [ConnectionState.Connecting], socket lama ditutup paksa lalu disambung ulang.
     */
    suspend fun onNetworkAvailable(isInterfaceSwitch: Boolean = false) {
        stateMutex.withLock {
            val profile = activeProfile ?: return@withLock
            when (_state.value) {
                is ConnectionState.Reconnecting -> {
                    if (attemptJob?.isActive == true) {
                        return@withLock
                    }
                    generation += 1L
                    val retryGeneration = generation
                    cancelJobsLocked()
                    SafeLogger.i(TAG, "Network available during RECONNECTING; retrying immediately")
                    launchAttemptLocked(
                        attemptGeneration = retryGeneration,
                        profile = profile,
                        closeStaleFirst = false
                    )
                }
                is ConnectionState.Connected -> {
                    if (!isInterfaceSwitch) return@withLock
                    generation += 1L
                    val switchGeneration = generation
                    reconnectAttempt = 0
                    cancelJobsLocked()
                    SafeLogger.i(TAG, "Network interface switched while CONNECTED; forcing clean reconnect")
                    launchAttemptLocked(
                        attemptGeneration = switchGeneration,
                        profile = profile,
                        closeStaleFirst = true
                    )
                }
                is ConnectionState.Connecting -> {
                    if (!isInterfaceSwitch) return@withLock
                    generation += 1L
                    val switchGeneration = generation
                    cancelJobsLocked()
                    SafeLogger.i(TAG, "Network interface switched mid-CONNECTING; restarting handshake")
                    launchAttemptLocked(
                        attemptGeneration = switchGeneration,
                        profile = profile,
                        closeStaleFirst = true
                    )
                }
                ConnectionState.Disconnected,
                is ConnectionState.AwaitingHostKeyTrust,
                is ConnectionState.HostKeyMismatch,
                is ConnectionState.Failed -> Unit
            }
        }
    }

    /**
     * Memantau aliran status dari [SshRepository] dan memicu [onConnectionLost] bila koneksi aktif tiba-tiba putus.
     */
    suspend fun observeRepositoryDisconnects(repositoryState: Flow<ConnectionState>) {
        repositoryState.collect { repoState ->
            when (repoState) {
                is ConnectionState.Failed -> onConnectionLost(repoState.reason)
                ConnectionState.Disconnected -> onConnectionLost("repository disconnected")
                is ConnectionState.HostKeyMismatch -> {
                    stateMutex.withLock {
                        if (activeProfile != null && _state.value is ConnectionState.Connected) {
                            generation += 1L
                            reconnectAttempt = 0
                            cancelJobsLocked()
                            _state.value = repoState
                        }
                    }
                }
                is ConnectionState.AwaitingHostKeyTrust,
                is ConnectionState.Connecting,
                is ConnectionState.Connected,
                is ConnectionState.Reconnecting -> Unit
            }
        }
    }

    /**
     * Menghitung jeda exponential backoff (`1s..30s`) ditambah jitter terbatas untuk percobaan ke-[attempt].
     */
    internal fun computeBackoffDelayMs(attempt: Int): Long {
        val safeAttempt = attempt.coerceAtLeast(1)
        val exponent = (safeAttempt - 1).coerceAtMost(MAX_BACKOFF_EXPONENT)
        val exponentialMs = baseDelayMs * (1L shl exponent)
        val clampedBaseMs = exponentialMs.coerceAtMost(maxDelayMs)
        val jitterBound = maxJitterMs.coerceAtLeast(0L)
        val boundedJitter = if (jitterBound == 0L) {
            0L
        } else {
            jitterProvider(safeAttempt).coerceIn(0L, jitterBound - 1L)
        }
        return (clampedBaseMs + boundedJitter).coerceIn(baseDelayMs, maxDelayMs)
    }

    private fun launchAttemptLocked(
        attemptGeneration: Long,
        profile: SshProfile,
        closeStaleFirst: Boolean
    ) {
        _state.value = ConnectionState.Connecting(profile.hostLabel())
        attemptJob = scope.launch {
            executeAttempt(
                attemptGeneration = attemptGeneration,
                profile = profile,
                closeStaleFirst = closeStaleFirst
            )
        }
    }

    private suspend fun executeAttempt(
        attemptGeneration: Long,
        profile: SshProfile,
        closeStaleFirst: Boolean
    ) {
        if (closeStaleFirst) {
            withTimeoutOrNull(staleDisconnectTimeoutMs) {
                try {
                    withContext(dispatchers.io) {
                        transport.disconnect()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    SafeLogger.d(TAG, "Ignored stale socket close failure: ${e.message.orEmpty()}")
                }
            }
        }

        val result: SshResult<Unit> = try {
            withContext(dispatchers.io) {
                transport.connect(profile)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLogger.w(TAG, "Unexpected exception during SSH connect attempt", e)
            SshResult.Failure.NetworkUnreachable(e.message ?: "Koneksi SSH gagal.")
        }

        stateMutex.withLock {
            if (generation != attemptGeneration || activeProfile != profile) {
                return@withLock
            }
            attemptJob = null
            when (result) {
                is SshResult.Success -> {
                    reconnectAttempt = 0
                    _state.value = ConnectionState.Connected(hostLabel = profile.hostLabel())
                    SafeLogger.i(TAG, "State transition -> CONNECTED (${profile.hostLabel()})")
                }
                is SshResult.Failure.HostKeyUntrusted -> {
                    reconnectAttempt = 0
                    _state.value = ConnectionState.AwaitingHostKeyTrust(result.pendingPin)
                    SafeLogger.i(TAG, "Auto-retry halted: awaiting TOFU host key confirmation")
                }
                is SshResult.Failure.HostKeyMismatch -> {
                    reconnectAttempt = 0
                    _state.value = ConnectionState.HostKeyMismatch(result.info)
                    SafeLogger.w(TAG, "Auto-retry halted: strict host key mismatch detected")
                }
                is SshResult.Failure.AuthenticationFailed,
                is SshResult.Failure.CommandRejected -> {
                    reconnectAttempt = 0
                    _state.value = ConnectionState.Failed(result.message)
                    SafeLogger.w(TAG, "Auto-retry halted: non-transient failure (${result.message})")
                }
                is SshResult.Failure.NetworkUnreachable,
                is SshResult.Failure.UnknownError -> {
                    scheduleReconnectLocked(expectedGeneration = attemptGeneration, profile = profile)
                }
            }
        }
    }

    private fun scheduleReconnectLocked(expectedGeneration: Long, profile: SshProfile) {
        reconnectAttempt += 1
        val nextAttempt = reconnectAttempt
        val delayMs = computeBackoffDelayMs(nextAttempt)
        _state.value = ConnectionState.Reconnecting(
            hostLabel = profile.hostLabel(),
            attempt = nextAttempt
        )
        SafeLogger.i(TAG, "Scheduling reconnect attempt=$nextAttempt in ${delayMs}ms")

        backoffJob?.cancel()
        backoffJob = scope.launch {
            delay(delayMs)
            stateMutex.withLock {
                if (generation != expectedGeneration || activeProfile != profile) {
                    return@withLock
                }
                if (_state.value !is ConnectionState.Reconnecting || attemptJob?.isActive == true) {
                    return@withLock
                }
                generation += 1L
                val nextGeneration = generation
                backoffJob = null
                launchAttemptLocked(
                    attemptGeneration = nextGeneration,
                    profile = profile,
                    closeStaleFirst = false
                )
            }
        }
    }

    private fun cancelJobsLocked() {
        backoffJob?.cancel()
        backoffJob = null
        attemptJob?.cancel()
        attemptJob = null
    }

    private fun SshProfile.hostLabel(): String = "$username@$host:$port"

    companion object {
        private const val TAG = "ConnectionStateMachine"
        const val DEFAULT_BASE_DELAY_MS = 1_000L
        const val DEFAULT_MAX_DELAY_MS = 30_000L
        const val DEFAULT_MAX_JITTER_MS = 500L
        const val DEFAULT_STALE_DISCONNECT_TIMEOUT_MS = 1_500L
        private const val MAX_BACKOFF_EXPONENT = 5
    }
}
