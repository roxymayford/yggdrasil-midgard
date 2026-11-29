package com.roxymayford.roxterm.ui.navigation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RealmExclusivityCoordinatorTest {

    @Test
    fun `activating yggdrasil shuts down midgard and allows background work`() {
        var midgardShutdowns = 0
        var sshDisconnects = 0
        val coordinator = RealmExclusivityCoordinator(
            onShutdownMidgard = { midgardShutdowns++ },
            onDisconnectSsh = { sshDisconnects++ }
        )

        coordinator.activateMidgard()
        assertEquals(ActiveRealm.MIDGARD_KERNEL, coordinator.activeRealm.value)
        assertEquals(1, sshDisconnects)
        assertFalse(coordinator.shouldScheduleSshBackgroundWork())

        coordinator.activateYggdrasil()
        assertEquals(ActiveRealm.YGGDRASIL_SSH, coordinator.activeRealm.value)
        assertEquals(1, midgardShutdowns)
        assertTrue(coordinator.shouldScheduleSshBackgroundWork())
    }

    @Test
    fun `ssh becoming active kills midgard and midgard kernel becoming active kills ssh`() {
        var midgardShutdowns = 0
        var sshDisconnects = 0
        val coordinator = RealmExclusivityCoordinator(
            onShutdownMidgard = { midgardShutdowns++ },
            onDisconnectSsh = { sshDisconnects++ }
        )

        coordinator.onSshBecomingActive()
        assertEquals(ActiveRealm.YGGDRASIL_SSH, coordinator.activeRealm.value)
        assertEquals(1, midgardShutdowns)
        assertEquals(0, sshDisconnects)

        // Memanggil ulang ketika sudah di Yggdrasil tidak memicu shutdown berulang
        coordinator.onSshBecomingActive()
        assertEquals(1, midgardShutdowns)

        coordinator.onMidgardKernelBecomingActive()
        assertEquals(ActiveRealm.MIDGARD_KERNEL, coordinator.activeRealm.value)
        assertEquals(1, sshDisconnects)
        assertFalse(coordinator.shouldScheduleSshBackgroundWork())

        coordinator.onSshBecomingActive()
        assertEquals(ActiveRealm.YGGDRASIL_SSH, coordinator.activeRealm.value)
        assertEquals(2, midgardShutdowns)

        coordinator.clearActiveRealm()
        assertEquals(ActiveRealm.NONE, coordinator.activeRealm.value)
        assertTrue(coordinator.shouldScheduleSshBackgroundWork())
    }
}
