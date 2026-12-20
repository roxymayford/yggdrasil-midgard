package com.roxymayford.roxterm.ui.world.hud

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.HostKeyMismatchInfo
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.PaletteVariant
import com.roxymayford.roxterm.ui.world.WorldAgentNode
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit JUnit 5 untuk logika murni HUD Growtopia: agregasi penghitung permata,
 * lencana status multi-isyarat, resolusi kolom grid ransel, siklus skin, dan geometri 9-slice.
 */
class GrowtopiaHudLogicTest {

    @Test
    fun `summarizeAgentCounts aggregates online, waiting attention, error, and offline counts accurately`() {
        val empty = GrowtopiaHudLogic.summarizeAgentCounts(emptyList())
        assertEquals(HudGemSummary(0, 0, 0, 0, 0), empty)

        val nodes = listOf(
            sampleNode("sloth-1", AgentStatus.WAITING_APPROVAL, isMissing = false),
            sampleNode("greed-2", AgentStatus.WORKING, isMissing = false),
            sampleNode("cmd-3", AgentStatus.IDLE, isMissing = false),
            sampleNode("err-4", AgentStatus.ERROR, isMissing = false),
            sampleNode("off-5", AgentStatus.OFFLINE, isMissing = false),
            sampleNode("lost-6", AgentStatus.WORKING, isMissing = true)
        )

        val summary = GrowtopiaHudLogic.summarizeAgentCounts(nodes)
        assertEquals(6, summary.totalCount)
        assertEquals(4, summary.onlineCount)
        assertEquals(1, summary.attentionCount)
        assertEquals(1, summary.errorCount)
        assertEquals(2, summary.offlineCount)
    }

    @Test
    fun `resolveAgentStatusCue provides non-color symbol, shape, and high-contrast label for all statuses`() {
        val seenBadges = HashSet<String>()
        for (status in AgentStatus.entries) {
            val cue = GrowtopiaHudLogic.resolveAgentStatusCue(status, isMissing = false)
            assertTrue(cue.symbol.isNotBlank())
            assertNotEquals("-", cue.symbol)
            assertTrue(cue.shortBadge.isNotBlank())
            assertTrue(cue.semanticLabel.isNotBlank())
            seenBadges.add(cue.shortBadge)

            // Warna teks header di atas gelembung putih #F7F8FC tidak boleh terlalu terang.
            val luma = (0.2126f * cue.headerColorOnWhite.red) +
                (0.7152f * cue.headerColorOnWhite.green) +
                (0.0722f * cue.headerColorOnWhite.blue)
            assertTrue(luma < 0.25f, "Header color for $status should stay dark on white bubble (luma=$luma)")
        }
        assertEquals(AgentStatus.entries.size, seenBadges.size)

        val missingCue = GrowtopiaHudLogic.resolveAgentStatusCue(AgentStatus.WORKING, isMissing = true)
        assertEquals("OFF", missingCue.shortBadge)
        assertEquals("Hilang", missingCue.semanticLabel)
        assertEquals(HudShapeKind.SQUARE, missingCue.shape)
        assertNotEquals("-", missingCue.symbol)
    }

    @Test
    fun `resolveConnectionBadge covers every ConnectionState and profile configuration flag`() {
        val noProfile = GrowtopiaHudLogic.resolveConnectionBadge(
            connectionState = ConnectionState.Disconnected,
            hasConfiguredProfile = false
        )
        assertTrue(noProfile.isUrgent)
        assertEquals("ATUR SSH", noProfile.label)
        assertEquals(HudShapeKind.TRIANGLE, noProfile.shape)
        assertNotEquals("-", noProfile.symbol)

        val hasProfileDisconnected = GrowtopiaHudLogic.resolveConnectionBadge(
            connectionState = ConnectionState.Disconnected,
            hasConfiguredProfile = true
        )
        assertFalse(hasProfileDisconnected.isUrgent)
        assertEquals(HudShapeKind.SQUARE, hasProfileDisconnected.shape)
        assertNotEquals("-", hasProfileDisconnected.symbol)

        val connected = GrowtopiaHudLogic.resolveConnectionBadge(
            connectionState = ConnectionState.Connected("ubuntu@100.64.0.10:22", serverLatencyMs = 18L),
            hasConfiguredProfile = true
        )
        assertFalse(connected.isUrgent)
        assertTrue(connected.label.contains("18ms"))
        assertEquals(HudShapeKind.DIAMOND, connected.shape)

        val connecting = GrowtopiaHudLogic.resolveConnectionBadge(
            connectionState = ConnectionState.Connecting("ubuntu@100.64.0.10:22"),
            hasConfiguredProfile = true
        )
        assertFalse(connecting.isUrgent)

        val reconnecting = GrowtopiaHudLogic.resolveConnectionBadge(
            connectionState = ConnectionState.Reconnecting("ubuntu@100.64.0.10:22", attempt = 3),
            hasConfiguredProfile = true
        )
        assertTrue(reconnecting.isUrgent)
        assertTrue(reconnecting.label.contains("#3"))

        val awaitingTofu = GrowtopiaHudLogic.resolveConnectionBadge(
            connectionState = ConnectionState.AwaitingHostKeyTrust(
                HostKeyPin(
                    host = "100.64.0.10",
                    port = 22,
                    algorithm = "ssh-ed25519",
                    sha256Fingerprint = "SHA256:abc",
                    publicKeyBlobBase64 = "AAAA",
                    firstSeenEpochMs = 1L
                )
            ),
            hasConfiguredProfile = true
        )
        assertTrue(awaitingTofu.isUrgent)
        assertEquals(HudShapeKind.TRIANGLE, awaitingTofu.shape)

        val mismatch = GrowtopiaHudLogic.resolveConnectionBadge(
            connectionState = ConnectionState.HostKeyMismatch(
                HostKeyMismatchInfo(
                    host = "100.64.0.10",
                    port = 22,
                    expectedFingerprint = "SHA256:old",
                    actualFingerprint = "SHA256:new",
                    actualAlgorithm = "ssh-ed25519"
                )
            ),
            hasConfiguredProfile = true
        )
        assertTrue(mismatch.isUrgent)
        assertEquals(HudShapeKind.CROSS, mismatch.shape)

        val failed = GrowtopiaHudLogic.resolveConnectionBadge(
            connectionState = ConnectionState.Failed("timeout"),
            hasConfiguredProfile = true
        )
        assertTrue(failed.isUrgent)
        assertEquals(HudShapeKind.CROSS, failed.shape)
    }

    @Test
    fun `responsive roster columns and skin cycle helpers behave deterministically`() {
        assertEquals(2, GrowtopiaHudLogic.computeResponsiveRosterColumns(360))
        assertEquals(2, GrowtopiaHudLogic.computeResponsiveRosterColumns(412))
        assertEquals(2, GrowtopiaHudLogic.computeResponsiveRosterColumns(519))
        assertEquals(3, GrowtopiaHudLogic.computeResponsiveRosterColumns(520))
        assertEquals(3, GrowtopiaHudLogic.computeResponsiveRosterColumns(840))

        var skin = CharacterSkin.entries.first()
        val visited = mutableListOf<CharacterSkin>()
        repeat(CharacterSkin.entries.size) {
            visited += skin
            val meta = GrowtopiaHudLogic.describeSkin(skin)
            assertTrue(meta.displayName.isNotBlank())
            assertTrue(meta.shortName.isNotBlank())
            skin = GrowtopiaHudLogic.nextSkinInCycle(skin)
        }
        assertEquals(CharacterSkin.entries.size, visited.toSet().size)
        assertEquals(CharacterSkin.entries.first(), skin)

        for (variant in PaletteVariant.entries) {
            assertTrue(GrowtopiaHudLogic.describePaletteVariant(variant).isNotBlank())
        }
    }

    @Test
    fun `computeNineSliceDrawRects preserves corner margins without negative or overlapping tiles`() {
        val patches = computeNineSliceDrawRects(
            srcOffset = IntOffset(0, 0),
            srcSize = IntSize(36, 24),
            margins = NineSliceMarginsPx(left = 4, top = 4, right = 4, bottom = 4),
            dstWidthPx = 200,
            dstHeightPx = 100,
            pixelScale = 2
        )
        assertEquals(9, patches.size)
        // Sudut kiri-atas (8x8) tidak ikut melar meskipun panel berukuran 200x100.
        assertEquals(IntSize(4, 4), patches[0].srcSize)
        assertEquals(IntSize(8, 8), patches[0].dstSize)
        assertEquals(IntOffset(0, 0), patches[0].dstOffset)

        // Sudut kanan-bawah tepat menempel ke batas (200, 100).
        val bottomRight = patches.last()
        assertEquals(IntOffset(192, 92), bottomRight.dstOffset)
        assertEquals(IntSize(8, 8), bottomRight.dstSize)

        // Jika ukuran target terlalu sempit, margin dirapatkan proporsional tanpa nilai negatif.
        val tinyPatches = computeNineSliceDrawRects(
            srcOffset = IntOffset(0, 0),
            srcSize = IntSize(36, 24),
            margins = NineSliceMarginsPx(left = 4, top = 4, right = 4, bottom = 4),
            dstWidthPx = 10,
            dstHeightPx = 10,
            pixelScale = 3
        )
        assertTrue(tinyPatches.isNotEmpty())
        for (patch in tinyPatches) {
            assertTrue(patch.dstSize.width > 0)
            assertTrue(patch.dstSize.height > 0)
            assertNotEquals(0, patch.srcSize.width)
        }

        assertTrue(
            computeNineSliceDrawRects(
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(36, 24),
                margins = NineSliceMarginsPx(),
                dstWidthPx = 0,
                dstHeightPx = 48
            ).isEmpty()
        )
    }

    @Test
    fun `resolveHeaderLayoutMode stacks portrait HUD into two rows and keeps landscape single row`() {
        val portrait = GrowtopiaHudLogic.resolveHeaderLayoutMode(isLandscape = false)
        assertTrue(portrait.useTwoRowLayout)
        assertTrue(portrait.compactTitleBadge)

        val landscape = GrowtopiaHudLogic.resolveHeaderLayoutMode(isLandscape = true)
        assertFalse(landscape.useTwoRowLayout)
        assertFalse(landscape.compactTitleBadge)
    }

    @Test
    fun `formatZoneTitle and resolveZoneAccentColor distinguish HELL EARTH and HEAVEN cleanly`() {
        assertEquals("SEVEN SINS REALM • STRINGSTAR", GrowtopiaHudLogic.formatZoneTitle(WorldZone.HELL, compact = false))
        assertEquals("SEVEN SINS REALM • EARTH", GrowtopiaHudLogic.formatZoneTitle(WorldZone.EARTH, compact = false))
        assertEquals("SEVEN SINS REALM • HEAVEN", GrowtopiaHudLogic.formatZoneTitle(WorldZone.HEAVEN, compact = false))

        assertEquals("REALM • STRINGSTAR", GrowtopiaHudLogic.formatZoneTitle(WorldZone.HELL, compact = true))
        assertEquals("REALM • EARTH", GrowtopiaHudLogic.formatZoneTitle(WorldZone.EARTH, compact = true))
        assertEquals("REALM • HEAVEN", GrowtopiaHudLogic.formatZoneTitle(WorldZone.HEAVEN, compact = true))

        assertEquals(Color(0xFFFFA872L), GrowtopiaHudLogic.resolveZoneAccentColor(WorldZone.HELL))
        assertEquals(Color(0xFF7BF08CL), GrowtopiaHudLogic.resolveZoneAccentColor(WorldZone.EARTH))
        assertEquals(Color(0xFFFFC82EL), GrowtopiaHudLogic.resolveZoneAccentColor(WorldZone.HEAVEN))
    }

    private fun sampleNode(
        sessionName: String,
        status: AgentStatus,
        isMissing: Boolean
    ): WorldAgentNode = WorldAgentNode(
        sessionName = sessionName,
        slotIndex = 0,
        pedestalX = 88f,
        pedestalY = 130f,
        assignedSkin = CharacterSkin.ENGINEER,
        paletteVariant = PaletteVariant.DEFAULT,
        status = status,
        currentCommand = "claude",
        lastLineSnippet = "Ready",
        isSessionMissing = isMissing,
        windowCount = 1,
        attachedClients = 0,
        lastActivityEpochSeconds = 1_700_000_000L
    )
}
