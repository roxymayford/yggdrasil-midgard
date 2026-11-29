package com.roxymayford.roxterm.data.ssh

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Jenis transport jaringan aktif pada perangkat Android.
 */
enum class NetworkTransportType {
    WIFI,
    CELLULAR,
    ETHERNET,
    VPN,
    OTHER
}

/**
 * Potret kondisi jaringan default perangkat saat ini.
 */
@Immutable
data class NetworkStatus(
    val isConnected: Boolean = false,
    val networkHandle: Long? = null,
    val transports: Set<NetworkTransportType> = emptySet(),
    val interfaceName: String? = null
)

/**
 * Peristiwa perubahan konektivitas atau perpindahan interface jaringan (mis. Wi-Fi <-> Seluler).
 */
@Immutable
sealed interface NetworkEvent {
    data class Available(
        val status: NetworkStatus,
        val isInterfaceSwitch: Boolean
    ) : NetworkEvent

    data class Lost(
        val status: NetworkStatus
    ) : NetworkEvent
}

/**
 * Pemantau jaringan Android berbasis [ConnectivityManager.NetworkCallback] yang memancarkan status dan
 * perpindahan interface jaringan secara aman lewat [Flow] / [StateFlow] serta menjamin pelepasan callback bersih.
 */
class NetworkMonitor(
    context: Context,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) {

    private val appContext: Context = context.applicationContext
    private val connectivityManager: ConnectivityManager? =
        appContext.getSystemService(ConnectivityManager::class.java)

    /**
     * Mengembalikan kondisi jaringan aktif saat pemanggilan dilakukan secara sinkron.
     */
    fun currentStatusSnapshot(): NetworkStatus {
        val manager = connectivityManager ?: return NetworkStatus()
        return try {
            val activeNetwork = manager.activeNetwork ?: return NetworkStatus()
            val caps = manager.getNetworkCapabilities(activeNetwork)
            val linkProps = manager.getLinkProperties(activeNetwork)
            buildStatus(activeNetwork, caps, linkProps)
        } catch (e: SecurityException) {
            SafeLogger.w(TAG, "Missing network state permission while reading snapshot", e)
            NetworkStatus()
        } catch (e: RuntimeException) {
            SafeLogger.w(TAG, "Failed to read current network snapshot", e)
            NetworkStatus()
        }
    }

    /**
     * Aliran dingin [NetworkStatus] yang mendaftarkan [ConnectivityManager.NetworkCallback] saat dikoleksi
     * dan otomatis memanggil `unregisterNetworkCallback` saat collector dibatalkan.
     */
    val networkStatus: Flow<NetworkStatus> = callbackFlow {
        val manager = connectivityManager
        if (manager == null) {
            SafeLogger.w(TAG, "ConnectivityManager unavailable on device")
            trySend(NetworkStatus())
            awaitClose {}
            return@callbackFlow
        }

        val initial = currentStatusSnapshot()
        trySend(initial)

        val isRegistered = AtomicBoolean(false)

        val callback = object : ConnectivityManager.NetworkCallback() {
            @Volatile
            private var trackedHandle: Long? = initial.networkHandle

            override fun onAvailable(network: Network) {
                trackedHandle = network.networkHandle
                val status = readStatusForNetwork(manager, network, fallbackConnected = true)
                trySend(status)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                trackedHandle = network.networkHandle
                val linkProps = safeGetLinkProperties(manager, network)
                trySend(buildStatus(network, networkCapabilities, linkProps))
            }

            override fun onLinkPropertiesChanged(
                network: Network,
                linkProperties: LinkProperties
            ) {
                trackedHandle = network.networkHandle
                val caps = safeGetCapabilities(manager, network)
                trySend(buildStatus(network, caps, linkProperties))
            }

            override fun onLost(network: Network) {
                val lostHandle = network.networkHandle
                val replacement = safeGetActiveNetwork(manager)
                if (replacement != null && replacement.networkHandle != lostHandle) {
                    trackedHandle = replacement.networkHandle
                    trySend(readStatusForNetwork(manager, replacement, fallbackConnected = true))
                } else if (trackedHandle == lostHandle || replacement == null) {
                    trackedHandle = null
                    trySend(NetworkStatus(isConnected = false))
                }
            }

            override fun onUnavailable() {
                trackedHandle = null
                trySend(NetworkStatus(isConnected = false))
            }
        }

        try {
            manager.registerDefaultNetworkCallback(callback)
            isRegistered.set(true)
            SafeLogger.d(TAG, "Registered default NetworkCallback")
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            SafeLogger.w(TAG, "Failed to register default NetworkCallback", e)
            trySend(NetworkStatus(isConnected = false))
        }

        awaitClose {
            if (isRegistered.compareAndSet(true, false)) {
                try {
                    manager.unregisterNetworkCallback(callback)
                    SafeLogger.d(TAG, "Unregistered default NetworkCallback")
                } catch (e: IllegalArgumentException) {
                    SafeLogger.d(TAG, "NetworkCallback already unregistered: ${e.message.orEmpty()}")
                } catch (e: RuntimeException) {
                    SafeLogger.w(TAG, "Error unregistering NetworkCallback", e)
                }
            }
        }
    }
        .distinctUntilChanged()
        .flowOn(dispatchers.io)

    /**
     * Aliran kejadian transisi jaringan ([NetworkEvent.Available] dan [NetworkEvent.Lost]) yang mendeteksi
     * baik pemulihan dari offline maupun perpindahan interface saat tetap online.
     */
    val networkEvents: Flow<NetworkEvent> = networkEventsFrom(networkStatus)

    /**
     * Mengonversi [networkStatus] menjadi [StateFlow] terbagi pada [scope] dengan pembersihan otomatis
     * saat tidak ada observer aktif.
     */
    fun asStateFlow(
        scope: CoroutineScope,
        started: SharingStarted = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS)
    ): StateFlow<NetworkStatus> {
        return networkStatus.stateIn(
            scope = scope,
            started = started,
            initialValue = currentStatusSnapshot()
        )
    }

    /**
     * Menghubungkan aliran [networkEvents] ke [stateMachine] sampai coroutine pemanggil dibatalkan.
     */
    suspend fun bindToStateMachine(stateMachine: ConnectionStateMachine) {
        networkEvents.collect { event ->
            when (event) {
                is NetworkEvent.Available -> {
                    stateMachine.onNetworkAvailable(isInterfaceSwitch = event.isInterfaceSwitch)
                }
                is NetworkEvent.Lost -> {
                    SafeLogger.d(TAG, "Network connectivity lost")
                }
            }
        }
    }

    private fun readStatusForNetwork(
        manager: ConnectivityManager,
        network: Network,
        fallbackConnected: Boolean
    ): NetworkStatus {
        val caps = safeGetCapabilities(manager, network)
        val linkProps = safeGetLinkProperties(manager, network)
        return buildStatus(network, caps, linkProps, fallbackConnected)
    }

    private fun buildStatus(
        network: Network,
        capabilities: NetworkCapabilities?,
        linkProperties: LinkProperties?,
        fallbackConnected: Boolean = false
    ): NetworkStatus {
        val transports = extractTransports(capabilities)
        val isConnected = if (capabilities != null) {
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } else {
            fallbackConnected
        }
        return NetworkStatus(
            isConnected = isConnected,
            networkHandle = if (isConnected) network.networkHandle else null,
            transports = transports,
            interfaceName = linkProperties?.interfaceName
        )
    }

    private fun extractTransports(capabilities: NetworkCapabilities?): Set<NetworkTransportType> {
        if (capabilities == null) return emptySet()
        val result = LinkedHashSet<NetworkTransportType>()
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            result.add(NetworkTransportType.WIFI)
        }
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            result.add(NetworkTransportType.CELLULAR)
        }
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            result.add(NetworkTransportType.ETHERNET)
        }
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            result.add(NetworkTransportType.VPN)
        }
        if (result.isEmpty()) {
            result.add(NetworkTransportType.OTHER)
        }
        return result
    }

    private fun safeGetActiveNetwork(manager: ConnectivityManager): Network? {
        return try {
            manager.activeNetwork
        } catch (e: RuntimeException) {
            SafeLogger.d(TAG, "Unable to query activeNetwork: ${e.message.orEmpty()}")
            null
        }
    }

    private fun safeGetCapabilities(
        manager: ConnectivityManager,
        network: Network
    ): NetworkCapabilities? {
        return try {
            manager.getNetworkCapabilities(network)
        } catch (e: RuntimeException) {
            SafeLogger.d(TAG, "Unable to query NetworkCapabilities: ${e.message.orEmpty()}")
            null
        }
    }

    private fun safeGetLinkProperties(
        manager: ConnectivityManager,
        network: Network
    ): LinkProperties? {
        return try {
            manager.getLinkProperties(network)
        } catch (e: RuntimeException) {
            SafeLogger.d(TAG, "Unable to query LinkProperties: ${e.message.orEmpty()}")
            null
        }
    }

    companion object {
        private const val TAG = "NetworkMonitor"
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /**
         * Mengubah aliran [NetworkStatus] menjadi [NetworkEvent] untuk pemulihan dan perpindahan interface.
         */
        internal fun networkEventsFrom(statusFlow: Flow<NetworkStatus>): Flow<NetworkEvent> = flow {
            var previous: NetworkStatus? = null
            statusFlow.distinctUntilChanged().collect { current ->
                val prev = previous
                previous = current
                if (prev == null) {
                    if (current.isConnected) {
                        emit(NetworkEvent.Available(status = current, isInterfaceSwitch = false))
                    }
                    return@collect
                }

                when {
                    !prev.isConnected && current.isConnected -> {
                        emit(NetworkEvent.Available(status = current, isInterfaceSwitch = false))
                    }
                    prev.isConnected && !current.isConnected -> {
                        emit(NetworkEvent.Lost(status = current))
                    }
                    prev.isConnected && current.isConnected && hasInterfaceChanged(prev, current) -> {
                        emit(NetworkEvent.Available(status = current, isInterfaceSwitch = true))
                    }
                }
            }
        }

        private fun hasInterfaceChanged(previous: NetworkStatus, current: NetworkStatus): Boolean {
            if (previous.networkHandle != null && current.networkHandle != null &&
                previous.networkHandle != current.networkHandle
            ) {
                return true
            }
            if (previous.transports.isNotEmpty() && current.transports.isNotEmpty() &&
                previous.transports != current.transports
            ) {
                return true
            }
            if (previous.interfaceName != null && current.interfaceName != null &&
                previous.interfaceName != current.interfaceName
            ) {
                return true
            }
            return false
        }
    }
}
