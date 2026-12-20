package com.roxymayford.roxterm.data.ssh

import app.cash.turbine.test
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.HostKeyMismatchInfo
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.SshProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionStateMachineTest {

    private class FakeConnectionTransport(
        private val onConnect: suspend (attemptNumber: Int, profile: SshProfile) -> SshResult<Unit>
    ) : ConnectionTransport {
        var connectCalls: Int = 0
            private set
        var disconnectCalls: Int = 0
            private set

        override suspend fun connect(profile: SshProfile): SshResult<Unit> {
            connectCalls += 1
            return onConnect(connectCalls, profile)
        }

        override suspend fun disconnect() {
            disconnectCalls += 1
        }
    }

    private fun TestScope.testDispatchers(): AppDispatchers {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return object : AppDispatchers {
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val main: CoroutineDispatcher = dispatcher
        }
    }

    private val sampleProfile = SshProfile(
        host = "100.64.0.10",
        port = 22,
        username = "ubuntu"
    )
    private val expectedHostLabel = "ubuntu@100.64.0.10:22"

    @Test
    fun `transitions cleanly from Disconnected to Connecting to Connected and back on disconnect`() = runTest {
        val transport = FakeConnectionTransport { _, _ -> SshResult.Success(Unit) }
        val machine = ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = testDispatchers(),
            jitterProvider = { 0L }
        )

        machine.state.test {
            assertEquals(ConnectionState.Disconnected, awaitItem())

            machine.connect(sampleProfile)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Connected(expectedHostLabel), awaitItem())

            machine.disconnect()
            assertEquals(ConnectionState.Disconnected, awaitItem())
            assertEquals(1, transport.connectCalls)
            assertEquals(1, transport.disconnectCalls)
        }
    }

    @Test
    fun `exponential backoff waits 1s 2s 4s 8s 16s and caps at 30s`() = runTest {
        val transport = FakeConnectionTransport { attempt, _ ->
            if (attempt <= 6) {
                SshResult.Failure.NetworkUnreachable("timeout #$attempt")
            } else {
                SshResult.Success(Unit)
            }
        }
        val machine = ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = testDispatchers(),
            jitterProvider = { 0L }
        )

        val expectedBackoffMs = listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L)

        machine.state.test {
            assertEquals(ConnectionState.Disconnected, awaitItem())

            machine.connect(sampleProfile)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Reconnecting(expectedHostLabel, attempt = 1), awaitItem())

            expectedBackoffMs.forEachIndexed { index, delayMs ->
                val nextAttempt = index + 2
                advanceTimeBy(delayMs - 1L)
                runCurrent()
                expectNoEvents()

                advanceTimeBy(1L)
                runCurrent()
                assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
                if (nextAttempt <= 6) {
                    assertEquals(
                        ConnectionState.Reconnecting(expectedHostLabel, attempt = nextAttempt),
                        awaitItem()
                    )
                } else {
                    assertEquals(ConnectionState.Connected(expectedHostLabel), awaitItem())
                }
            }

            assertEquals(7, transport.connectCalls)
        }
    }

    @Test
    fun `bounded jitter adds positive delay while staying within 1s to 30s`() = runTest {
        var failCount = 0
        val transport = FakeConnectionTransport { _, _ ->
            failCount += 1
            if (failCount <= 6) {
                SshResult.Failure.NetworkUnreachable("network down")
            } else {
                SshResult.Success(Unit)
            }
        }
        val machine = ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = testDispatchers(),
            jitterProvider = { 350L }
        )

        assertEquals(1_350L, machine.computeBackoffDelayMs(1))
        assertEquals(2_350L, machine.computeBackoffDelayMs(2))
        assertEquals(30_000L, machine.computeBackoffDelayMs(6))

        machine.state.test {
            assertEquals(ConnectionState.Disconnected, awaitItem())
            machine.connect(sampleProfile)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Reconnecting(expectedHostLabel, attempt = 1), awaitItem())

            advanceTimeBy(1_349L)
            runCurrent()
            expectNoEvents()

            advanceTimeBy(1L)
            runCurrent()
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Reconnecting(expectedHostLabel, attempt = 2), awaitItem())
        }
    }

    @Test
    fun `onNetworkAvailable cancels pending backoff timer and reconnects immediately`() = runTest {
        var shouldSucceed = false
        val transport = FakeConnectionTransport { _, _ ->
            if (shouldSucceed) SshResult.Success(Unit)
            else SshResult.Failure.NetworkUnreachable("airplane mode")
        }
        val machine = ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = testDispatchers(),
            jitterProvider = { 0L }
        )

        machine.state.test {
            assertEquals(ConnectionState.Disconnected, awaitItem())
            machine.connect(sampleProfile)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Reconnecting(expectedHostLabel, attempt = 1), awaitItem())

            advanceTimeBy(200L)
            runCurrent()
            expectNoEvents()

            shouldSucceed = true
            machine.onNetworkAvailable(isInterfaceSwitch = false)
            runCurrent()

            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Connected(expectedHostLabel), awaitItem())
            assertEquals(2, transport.connectCalls)
        }
    }

    @Test
    fun `onNetworkAvailable with interface switch while Connected tears down stale socket and reconnects`() = runTest {
        val transport = FakeConnectionTransport { _, _ -> SshResult.Success(Unit) }
        val machine = ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = testDispatchers(),
            jitterProvider = { 0L }
        )

        machine.state.test {
            assertEquals(ConnectionState.Disconnected, awaitItem())
            machine.connect(sampleProfile)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Connected(expectedHostLabel), awaitItem())

            machine.onNetworkAvailable(isInterfaceSwitch = true)
            runCurrent()

            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Connected(expectedHostLabel), awaitItem())
            assertEquals(1, transport.disconnectCalls)
            assertEquals(2, transport.connectCalls)
        }
    }

    @Test
    fun `triggerRetryNow and simultaneous timer expiration do not launch duplicate attempts`() = runTest {
        val gate = CompletableDeferred<SshResult<Unit>>()
        val transport = FakeConnectionTransport { attempt, _ ->
            if (attempt == 1) {
                SshResult.Failure.NetworkUnreachable("first fail")
            } else {
                gate.await()
            }
        }
        val machine = ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = testDispatchers(),
            jitterProvider = { 0L }
        )

        machine.state.test {
            assertEquals(ConnectionState.Disconnected, awaitItem())
            machine.connect(sampleProfile)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Reconnecting(expectedHostLabel, attempt = 1), awaitItem())

            // Memicu timer backoff tepat pada 1000 ms sekaligus memanggil triggerRetryNow()
            advanceTimeBy(1_000L)
            val retryJob = launch { machine.triggerRetryNow() }
            runCurrent()
            retryJob.join()

            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(2, transport.connectCalls)

            gate.complete(SshResult.Success(Unit))
            runCurrent()
            assertEquals(ConnectionState.Connected(expectedHostLabel), awaitItem())
            assertEquals(2, transport.connectCalls)
        }
    }

    @Test
    fun `HostKeyMismatch halts auto-retry immediately and ignores triggerRetryNow and network events`() = runTest {
        val mismatchInfo = HostKeyMismatchInfo(
            host = sampleProfile.host,
            port = sampleProfile.port,
            expectedFingerprint = "SHA256:expected",
            actualFingerprint = "SHA256:attacker",
            actualAlgorithm = "ssh-ed25519"
        )
        val transport = FakeConnectionTransport { _, _ ->
            SshResult.Failure.HostKeyMismatch(mismatchInfo)
        }
        val machine = ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = testDispatchers(),
            jitterProvider = { 0L }
        )

        machine.state.test {
            assertEquals(ConnectionState.Disconnected, awaitItem())
            machine.connect(sampleProfile)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.HostKeyMismatch(mismatchInfo), awaitItem())

            advanceTimeBy(60_000L)
            runCurrent()
            machine.onNetworkAvailable(isInterfaceSwitch = true)
            machine.triggerRetryNow()
            runCurrent()

            expectNoEvents()
            assertEquals(1, transport.connectCalls)
        }
    }

    @Test
    fun `AwaitingHostKeyTrust and AuthenticationFailed stop backoff timer`() = runTest {
        val pendingPin = HostKeyPin(
            host = sampleProfile.host,
            port = sampleProfile.port,
            algorithm = "ssh-ed25519",
            sha256Fingerprint = "SHA256:new",
            publicKeyBlobBase64 = "AAAA",
            firstSeenEpochMs = 1_700_000_000_000L
        )
        var returnUntrusted = true
        val transport = FakeConnectionTransport { _, _ ->
            if (returnUntrusted) {
                SshResult.Failure.HostKeyUntrusted(pendingPin)
            } else {
                SshResult.Failure.AuthenticationFailed("Public key rejected")
            }
        }
        val machine = ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = testDispatchers(),
            jitterProvider = { 0L }
        )

        machine.state.test {
            assertEquals(ConnectionState.Disconnected, awaitItem())
            machine.connect(sampleProfile)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.AwaitingHostKeyTrust(pendingPin), awaitItem())

            advanceTimeBy(60_000L)
            runCurrent()
            expectNoEvents()

            returnUntrusted = false
            machine.connect(sampleProfile)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Failed("Public key rejected"), awaitItem())

            machine.onNetworkAvailable()
            advanceTimeBy(60_000L)
            runCurrent()
            expectNoEvents()
            assertEquals(2, transport.connectCalls)
        }
    }

    @Test
    fun `disconnect cancels scheduled backoff and onConnectionLost triggers reconnect`() = runTest {
        var failNext = false
        val transport = FakeConnectionTransport { _, _ ->
            if (failNext) SshResult.Failure.NetworkUnreachable("dropped")
            else SshResult.Success(Unit)
        }
        val machine = ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = testDispatchers(),
            jitterProvider = { 0L }
        )

        machine.state.test {
            assertEquals(ConnectionState.Disconnected, awaitItem())
            machine.connect(sampleProfile)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Connected(expectedHostLabel), awaitItem())

            failNext = true
            machine.onConnectionLost("keepalive timeout")
            assertEquals(ConnectionState.Reconnecting(expectedHostLabel, attempt = 1), awaitItem())

            machine.disconnect()
            assertEquals(ConnectionState.Disconnected, awaitItem())

            advanceTimeBy(60_000L)
            runCurrent()
            expectNoEvents()
            assertEquals(1, transport.connectCalls)
            assertEquals(1, transport.disconnectCalls)
        }
    }

    @Test
    fun `NetworkMonitor event derivation detects recovery, loss, and interface switches`() = runTest {
        val statusFlow = MutableStateFlow(NetworkStatus(isConnected = false))
        val events = mutableListOf<NetworkEvent>()
        val collectJob = launch {
            NetworkMonitor.networkEventsFrom(statusFlow).toList(events)
        }
        runCurrent()

        val wifi = NetworkStatus(
            isConnected = true,
            networkHandle = 101L,
            transports = setOf(NetworkTransportType.WIFI),
            interfaceName = "wlan0"
        )
        val cellular = NetworkStatus(
            isConnected = true,
            networkHandle = 202L,
            transports = setOf(NetworkTransportType.CELLULAR),
            interfaceName = "rmnet0"
        )

        statusFlow.value = wifi
        runCurrent()
        statusFlow.value = cellular
        runCurrent()
        statusFlow.value = NetworkStatus(isConnected = false)
        runCurrent()

        collectJob.cancel()

        assertEquals(3, events.size)
        assertEquals(NetworkEvent.Available(wifi, isInterfaceSwitch = false), events[0])
        assertEquals(NetworkEvent.Available(cellular, isInterfaceSwitch = true), events[1])
        assertTrue(events[2] is NetworkEvent.Lost)
    }

    @Test
    fun `adoptConnectedSession marks machine connected without reconnecting transport`() = runTest {
        val transport = FakeConnectionTransport { _, _ -> SshResult.Success(Unit) }
        val machine = ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = testDispatchers(),
            jitterProvider = { 0L }
        )

        machine.state.test {
            assertEquals(ConnectionState.Disconnected, awaitItem())
            machine.adoptConnectedSession(sampleProfile, latencyMs = 24L)
            assertEquals(ConnectionState.Connected(expectedHostLabel, serverLatencyMs = 24L), awaitItem())
            assertEquals(0, transport.connectCalls)
        }
    }

    @Test
    fun `reconnect and interface switch transition through non-Connected states back to Connected`() = runTest {
        var failNext = false
        val transport = FakeConnectionTransport { _, _ ->
            if (failNext) SshResult.Failure.NetworkUnreachable("transient drop")
            else SshResult.Success(Unit)
        }
        val machine = ConnectionStateMachine(
            transport = transport,
            scope = backgroundScope,
            dispatchers = testDispatchers(),
            jitterProvider = { 0L }
        )

        machine.state.test {
            assertEquals(ConnectionState.Disconnected, awaitItem())
            machine.connect(sampleProfile)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Connected(expectedHostLabel), awaitItem())

            // Simulasikan interface switch saat Connected -> Connecting -> Connected
            machine.onNetworkAvailable(isInterfaceSwitch = true)
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Connected(expectedHostLabel), awaitItem())

            // Simulasikan koneksi putus lalu pulih setelah 1s backoff
            failNext = true
            machine.onConnectionLost("eof")
            assertEquals(ConnectionState.Reconnecting(expectedHostLabel, attempt = 1), awaitItem())

            failNext = false
            advanceTimeBy(1_000L)
            runCurrent()
            assertEquals(ConnectionState.Connecting(expectedHostLabel), awaitItem())
            assertEquals(ConnectionState.Connected(expectedHostLabel), awaitItem())
        }
    }
}
