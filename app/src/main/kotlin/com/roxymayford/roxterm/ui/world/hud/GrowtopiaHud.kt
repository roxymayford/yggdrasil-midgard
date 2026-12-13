package com.roxymayford.roxterm.ui.world.hud

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roxymayford.roxterm.audio.LocalRoxSfx
import com.roxymayford.roxterm.audio.PanelSfxEffect
import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.audio.rememberPanelSfxHandle
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ButlerSummary
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.HdShaderFeatureResolver
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.PaletteVariant
import com.roxymayford.roxterm.domain.model.SeasonOverrideMode
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.theme.GrowtopiaAmberAction
import com.roxymayford.roxterm.ui.theme.GrowtopiaArcanaPurple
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
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.PlayerNamePolicy
import com.roxymayford.roxterm.ui.world.WorldAgentNode
import com.roxymayford.roxterm.ui.world.WorldUiState
import com.roxymayford.roxterm.ui.world.tile.WorldZone

/**
 * Ringkasan jumlah agen pada bilah HUD permata Growtopia.
 */
@Immutable
data class HudGemSummary(
    val totalCount: Int,
    val onlineCount: Int,
    val attentionCount: Int,
    val errorCount: Int,
    val offlineCount: Int
)

/**
 * Deskripsi visual multi-isyarat (*warna + ikon + teks*) untuk lencana koneksi SSH di HUD atas.
 */
@Immutable
data class HudConnectionBadge(
    val label: String,
    val symbol: String,
    val shape: HudShapeKind,
    val accentColor: Color,
    val isUrgent: Boolean
)

/**
 * Spesifikasi tampilan status agen dengan pengkodean ganda serta warna kontras tinggi di atas gelembung putih.
 */
@Immutable
data class StatusCueSpec(
    val symbol: String,
    val shortBadge: String,
    val semanticLabel: String,
    val shape: HudShapeKind,
    val accentColor: Color,
    val headerColorOnWhite: Color
)

/**
 * Label tampilan ramah pengguna untuk setiap pilihan [CharacterSkin].
 */
@Immutable
data class CharacterSkinUiMeta(
    val displayName: String,
    val shortName: String
)

/**
 * Tata letak adaptif bilah HUD atas agar konten utama tidak saling menghimpit pada orientasi potret.
 */
@Immutable
data class HudHeaderLayoutMode(
    val useTwoRowLayout: Boolean,
    val compactTitleBadge: Boolean
)

/**
 * Kumpulan fungsi logika murni bebas-Android untuk agregasi status HUD, lencana koneksi, dan grid roster.
 * Seluruh fungsi dapat diuji langsung di JVM oleh unit test.
 */
object GrowtopiaHudLogic {

    /**
     * Menghitung ringkasan jumlah agen daring, butuh persetujuan, error, dan luring.
     */
    fun summarizeAgentCounts(nodes: List<WorldAgentNode>): HudGemSummary {
        var online = 0
        var attention = 0
        var errors = 0
        var offline = 0
        for (i in nodes.indices) {
            val node = nodes[i]
            if (node.isSessionMissing || node.status == AgentStatus.OFFLINE) {
                offline++
            } else {
                online++
                when (node.status) {
                    AgentStatus.WAITING_APPROVAL -> attention++
                    AgentStatus.ERROR -> errors++
                    AgentStatus.IDLE,
                    AgentStatus.WORKING,
                    AgentStatus.OFFLINE -> Unit
                }
            }
        }
        return HudGemSummary(
            totalCount = nodes.size,
            onlineCount = online,
            attentionCount = attention,
            errorCount = errors,
            offlineCount = offline
        )
    }

    /**
     * Memetakan [ConnectionState] ke lencana HUD multi-isyarat (*bentuk + simbol + label + warna*).
     */
    fun resolveConnectionBadge(
        connectionState: ConnectionState,
        hasConfiguredProfile: Boolean
    ): HudConnectionBadge {
        return when (connectionState) {
            is ConnectionState.Connected -> {
                val latency = connectionState.serverLatencyMs?.let { " ${it}ms" }.orEmpty()
                HudConnectionBadge(
                    label = "ONLINE • ${connectionState.hostLabel}$latency",
                    symbol = ">",
                    shape = HudShapeKind.DIAMOND,
                    accentColor = GrowtopiaEmeraldOnline,
                    isUrgent = false
                )
            }
            is ConnectionState.Connecting -> HudConnectionBadge(
                label = "SAMBUNG • ${connectionState.hostLabel}",
                symbol = "~",
                shape = HudShapeKind.TRIANGLE,
                accentColor = GrowtopiaGoldBorder,
                isUrgent = false
            )
            is ConnectionState.Reconnecting -> HudConnectionBadge(
                label = "ULANG #${connectionState.attempt}",
                symbol = "~",
                shape = HudShapeKind.TRIANGLE,
                accentColor = GrowtopiaGoldBorder,
                isUrgent = true
            )
            is ConnectionState.AwaitingHostKeyTrust -> HudConnectionBadge(
                label = "CEK HOST KEY",
                symbol = "!",
                shape = HudShapeKind.TRIANGLE,
                accentColor = GrowtopiaGoldBorder,
                isUrgent = true
            )
            is ConnectionState.HostKeyMismatch -> HudConnectionBadge(
                label = "KEY BERUBAH!",
                symbol = "x",
                shape = HudShapeKind.CROSS,
                accentColor = GrowtopiaCrimson,
                isUrgent = true
            )
            is ConnectionState.Failed -> HudConnectionBadge(
                label = "GAGAL • COBA",
                symbol = "x",
                shape = HudShapeKind.CROSS,
                accentColor = GrowtopiaCrimson,
                isUrgent = true
            )
            ConnectionState.Disconnected -> if (hasConfiguredProfile) {
                HudConnectionBadge(
                    label = "PUTUS • SAMBUNG",
                    symbol = "o",
                    shape = HudShapeKind.SQUARE,
                    accentColor = RoxStatusIdle,
                    isUrgent = false
                )
            } else {
                HudConnectionBadge(
                    label = "ATUR SSH",
                    symbol = "!",
                    shape = HudShapeKind.TRIANGLE,
                    accentColor = GrowtopiaGoldBorder,
                    isUrgent = true
                )
            }
        }
    }

    /**
     * Mengembalikan spesifikasi visual status agen untuk HUD gelap maupun gelembung putih `#F7F8FC`.
     */
    fun resolveAgentStatusCue(status: AgentStatus, isMissing: Boolean): StatusCueSpec {
        if (isMissing || status == AgentStatus.OFFLINE) {
            return StatusCueSpec(
                symbol = "o",
                shortBadge = "OFF",
                semanticLabel = if (isMissing) "Hilang" else "Luring",
                shape = HudShapeKind.SQUARE,
                accentColor = Color(0xFF8A93A6),
                headerColorOnWhite = Color(0xFF383244)
            )
        }
        return when (status) {
            AgentStatus.IDLE -> StatusCueSpec(
                symbol = "•",
                shortBadge = "IDLE",
                semanticLabel = "Siaga",
                shape = HudShapeKind.SQUARE,
                accentColor = RoxStatusIdle,
                headerColorOnWhite = Color(0xFF383244)
            )
            AgentStatus.WORKING -> StatusCueSpec(
                symbol = ">",
                shortBadge = "WORK",
                semanticLabel = "Bekerja",
                shape = HudShapeKind.DIAMOND,
                accentColor = RoxStatusWorking,
                headerColorOnWhite = GrowtopiaEmeraldDeep
            )
            AgentStatus.WAITING_APPROVAL -> StatusCueSpec(
                symbol = "!",
                shortBadge = "WAIT !",
                semanticLabel = "Butuh Persetujuan",
                shape = HudShapeKind.TRIANGLE,
                accentColor = RoxStatusApproval,
                headerColorOnWhite = GrowtopiaCrimsonDark
            )
            AgentStatus.ERROR -> StatusCueSpec(
                symbol = "x",
                shortBadge = "ERR x",
                semanticLabel = "Error",
                shape = HudShapeKind.CROSS,
                accentColor = RoxStatusError,
                headerColorOnWhite = GrowtopiaCrimsonDark
            )
            AgentStatus.OFFLINE -> StatusCueSpec(
                symbol = "o",
                shortBadge = "OFF",
                semanticLabel = "Luring",
                shape = HudShapeKind.SQUARE,
                accentColor = Color(0xFF8A93A6),
                headerColorOnWhite = Color(0xFF383244)
            )
        }
    }

    /**
     * Menentukan mode tata letak bilah HUD atas (`2` baris tersusun pada potret, `1` baris ringkas pada lanskap).
     */
    fun resolveHeaderLayoutMode(isLandscape: Boolean): HudHeaderLayoutMode = HudHeaderLayoutMode(
        useTwoRowLayout = !isLandscape,
        compactTitleBadge = !isLandscape
    )

    /**
     * Menentukan jumlah kolom grid ransel inventaris (`2` pada ponsel potret sempit, `3` pada lebar >= 520dp).
     */
    fun computeResponsiveRosterColumns(screenWidthDp: Int): Int =
        if (screenWidthDp >= 520) 3 else 2

    /**
     * Memutar pilihan skin karakter ke opsi berikutnya saat slot ransel diketuk ulang.
     */
    fun nextSkinInCycle(current: CharacterSkin): CharacterSkin {
        val all = CharacterSkin.entries
        val nextIndex = (all.indexOf(current) + 1) % all.size
        return all[nextIndex]
    }

    /**
     * Memberikan nama lengkap dan label ringkas untuk tiap [CharacterSkin].
     */
    fun describeSkin(skin: CharacterSkin): CharacterSkinUiMeta = when (skin) {
        CharacterSkin.DEVIL -> CharacterSkinUiMeta(displayName = "Devil", shortName = "Devil")
        CharacterSkin.ENGINEER -> CharacterSkinUiMeta(displayName = "Sloth Bot", shortName = "Sloth")
        CharacterSkin.CYBORG -> CharacterSkinUiMeta(displayName = "Greed Bot", shortName = "Greed")
        CharacterSkin.COMMANDER -> CharacterSkinUiMeta(displayName = "Commander", shortName = "Cmdr")
        CharacterSkin.GLUTTONY -> CharacterSkinUiMeta(displayName = "Gluttony Bot", shortName = "Gluttony")
        CharacterSkin.WRATH -> CharacterSkinUiMeta(displayName = "Wrath Bot", shortName = "Wrath")
        CharacterSkin.ENVY -> CharacterSkinUiMeta(displayName = "Envy Bot", shortName = "Envy")
        CharacterSkin.LUST -> CharacterSkinUiMeta(displayName = "Lust Bot", shortName = "Lust")
        CharacterSkin.PRIDE -> CharacterSkinUiMeta(displayName = "Pride Bot", shortName = "Pride")
    }

    /**
     * Memberikan warna aksen HUD berdasarkan zona dunia aktif ([WorldZone]).
     */
    fun resolveZoneAccentColor(zone: WorldZone): Color = Color(zone.accentColorArgb)

    /**
     * Membentuk teks judul HUD dinamis *Seven Sins Realm* sesuai zona tempat pemain berdiri.
     */
    fun formatZoneTitle(zone: WorldZone, compact: Boolean): String =
        if (compact) {
            "REALM • ${zone.hudLabel}"
        } else {
            "SEVEN SINS REALM • ${zone.hudLabel}"
        }

    /**
     * Memberikan nama tampilan ramah pengguna untuk varian palet [PaletteVariant].
     */
    fun describePaletteVariant(variant: PaletteVariant): String = when (variant) {
        PaletteVariant.DEFAULT -> "Bawaan"
        PaletteVariant.CYBER_ENVY -> "Cyber Envy"
        PaletteVariant.CRIMSON_WRATH -> "Crimson Wrath"
    }
}

/**
 * Bilah HUD utama bergaya Growtopia *Seven Sins Realm* dengan tata letak responsif (`2` baris di potret
 * agar judul zona, penghitung permata, tombol sembunyi/menu, dan lencana koneksi tetap utuh terbaca;
 * `1` baris ringkas di lanskap) serta tombol cepat untuk menyembunyikan header atau membuka menu.
 */
@Composable
fun GrowtopiaTopHudBar(
    uiState: WorldUiState,
    isLandscape: Boolean,
    isMenuOpen: Boolean,
    onToggleMenu: () -> Unit,
    onHideHeader: () -> Unit,
    onRetryNow: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val gemSummary = remember(uiState.agentNodes) {
        GrowtopiaHudLogic.summarizeAgentCounts(uiState.agentNodes)
    }
    val connectionBadge = remember(uiState.connectionState, uiState.hasConfiguredProfile) {
        GrowtopiaHudLogic.resolveConnectionBadge(
            connectionState = uiState.connectionState,
            hasConfiguredProfile = uiState.hasConfiguredProfile
        )
    }
    val headerMode = remember(isLandscape) {
        GrowtopiaHudLogic.resolveHeaderLayoutMode(isLandscape)
    }
    val hasAttention = gemSummary.attentionCount > 0 || gemSummary.errorCount > 0

    GrowtopiaFramePanel(
        modifier = modifier.fillMaxWidth(),
        containerColor = GrowtopiaHudScrim,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = GrowtopiaPanelHighlight,
        borderColor = GrowtopiaOutline,
        rivetColor = GrowtopiaGoldBorder,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
    ) {
        if (headerMode.useTwoRowLayout) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        RealmTitleBadge(
                            currentZone = uiState.currentZone,
                            compact = headerMode.compactTitleBadge
                        )
                    }
                    GrowtopiaGemCounterBadge(
                        onlineCount = gemSummary.onlineCount,
                        totalCount = gemSummary.totalCount,
                        attentionCount = gemSummary.attentionCount,
                        errorCount = gemSummary.errorCount
                    )
                    GrowtopiaHideHeaderButton(onClick = onHideHeader)
                    GrowtopiaMenuBurgerButton(
                        isMenuOpen = isMenuOpen,
                        hasAttention = hasAttention,
                        onClick = onToggleMenu
                    )
                }

                GrowtopiaConnectionPill(
                    badge = connectionBadge,
                    hasConfiguredProfile = uiState.hasConfiguredProfile,
                    compact = true,
                    onOpenSettings = onOpenSettings,
                    onRetryNow = onRetryNow,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RealmTitleBadge(
                    currentZone = uiState.currentZone,
                    compact = headerMode.compactTitleBadge
                )
                GrowtopiaConnectionPill(
                    badge = connectionBadge,
                    hasConfiguredProfile = uiState.hasConfiguredProfile,
                    compact = false,
                    onOpenSettings = onOpenSettings,
                    onRetryNow = onRetryNow,
                    modifier = Modifier.weight(1f)
                )
                GrowtopiaGemCounterBadge(
                    onlineCount = gemSummary.onlineCount,
                    totalCount = gemSummary.totalCount,
                    attentionCount = gemSummary.attentionCount,
                    errorCount = gemSummary.errorCount
                )
                GrowtopiaHideHeaderButton(onClick = onHideHeader)
                GrowtopiaMenuBurgerButton(
                    isMenuOpen = isMenuOpen,
                    hasAttention = hasAttention,
                    onClick = onToggleMenu
                )
            }
        }
    }
}

/**
 * Bilah mini mengambang di pojok kanan atas saat header utama disembunyikan,
 * memungkinkan pengguna memunculkan kembali header atau membuka pop-up menu kerajaan dengan cepat.
 */
@Composable
fun GrowtopiaCollapsedHeaderBar(
    uiState: WorldUiState,
    isMenuOpen: Boolean,
    onShowHeader: () -> Unit,
    onToggleMenu: () -> Unit,
    modifier: Modifier = Modifier,
    butlerSummary: ButlerSummary = ButlerSummary()
) {
    val gemSummary = remember(uiState.agentNodes) {
        GrowtopiaHudLogic.summarizeAgentCounts(uiState.agentNodes)
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GrowtopiaWoodButton(
            onClick = onShowHeader,
            containerColor = GrowtopiaPanelBevel,
            topHighlightColor = GrowtopiaPanelHighlight,
            bottomShadowColor = GrowtopiaPanelBg,
            rivetColor = null,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            accessibilityLabel = "Tampilkan kembali header HUD"
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Canvas(modifier = Modifier.size(12.dp)) {
                    drawPixelChevron(
                        pointingUp = false,
                        color = GrowtopiaGoldTrim,
                        outlineColor = GrowtopiaOutline
                    )
                }
                GrowtopiaOutlinedPixelText(
                    text = "HUD",
                    color = GrowtopiaGoldTrim,
                    fontSize = 11.sp
                )
            }
        }
        GrowtopiaMenuBurgerButton(
            isMenuOpen = isMenuOpen,
            hasAttention = gemSummary.attentionCount > 0 ||
                gemSummary.errorCount > 0 ||
                butlerSummary.overdueCount > 0,
            onClick = onToggleMenu
        )
    }
}

/**
 * Bilah notifikasi banner bergaya Growtopia di bawah HUD atas untuk pesan sukses, error,
 * atau pengingat konfigurasi profil SSH awal.
 */
@Composable
fun GrowtopiaBannerStrip(
    message: String?,
    isError: Boolean,
    hasConfiguredProfile: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(tween(durationMillis = 150)) + expandVertically(tween(durationMillis = 150)),
        exit = fadeOut(tween(durationMillis = 200)) + shrinkVertically(tween(durationMillis = 200)),
        modifier = modifier
    ) {
        val currentMessage = message ?: return@AnimatedVisibility
        val accentColor = if (isError) GrowtopiaCrimson else GrowtopiaEmeraldOnline
        val bgColor = if (isError) Color(0xF0381220) else Color(0xF0152D2B)
        val shapeKind = if (isError) HudShapeKind.CROSS else HudShapeKind.DIAMOND

        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            containerColor = bgColor,
            bevelColor = if (isError) GrowtopiaCrimsonDark else GrowtopiaTealDark,
            highlightColor = accentColor,
            borderColor = GrowtopiaOutline,
            rivetColor = null,
            accentRimColor = accentColor,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GrowtopiaStatusShapeIcon(
                    shape = shapeKind,
                    color = accentColor,
                    size = 12.dp
                )
                Text(
                    text = currentMessage,
                    color = GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!hasConfiguredProfile) {
                    GrowtopiaWoodButton(
                        onClick = onOpenSettings,
                        containerColor = GrowtopiaAmberAction,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaCrimsonDark,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Buka pengaturan SSH"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Settings",
                            fontSize = 12.sp,
                            color = GrowtopiaBubbleWhite
                        )
                    }
                }
                GrowtopiaWoodButton(
                    onClick = onDismiss,
                    containerColor = GrowtopiaPanelBevel,
                    topHighlightColor = GrowtopiaPanelHighlight,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    accessibilityLabel = "Tutup pemberitahuan"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "OK",
                        fontSize = 12.sp,
                        color = GrowtopiaGoldTrim
                    )
                }
            }
        }
    }
}

/**
 * Banner transisi zona sementara saat pemain berpindah di antara zona **Neraka**, **Bumi**, dan **Surga**.
 */
@Composable
fun RealmZoneTransitionBanner(
    zone: WorldZone,
    visible: Boolean,
    reduceFlashing: Boolean,
    modifier: Modifier = Modifier
) {
    val duration = if (reduceFlashing) 0 else 180
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(durationMillis = duration)),
        exit = fadeOut(tween(durationMillis = duration)),
        modifier = modifier
    ) {
        val accentColor = remember(zone) { GrowtopiaHudLogic.resolveZoneAccentColor(zone) }
        val subtitle = when (zone) {
            WorldZone.HELL -> "OBSIDIAN & LAVA • SAYAP NERAKA"
            WorldZone.EARTH -> "LOBBY UTAMA • BILIK BOT & DIRT LOCK"
            WorldZone.HEAVEN -> "PEARLY GATE & AWAN • SAYAP SURGA"
        }
        GrowtopiaFramePanel(
            containerColor = Color(0xE8161020),
            bevelColor = GrowtopiaWoodDark,
            highlightColor = accentColor,
            borderColor = GrowtopiaOutline,
            rivetColor = accentColor,
            accentRimColor = accentColor,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "SEVEN SINS REALM • ${zone.hudLabel} (${zone.displayTitle})",
                    color = accentColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RealmTitleBadge(
    currentZone: WorldZone,
    compact: Boolean
) {
    val accentColor = remember(currentZone) {
        GrowtopiaHudLogic.resolveZoneAccentColor(currentZone)
    }
    val titleText = remember(currentZone, compact) {
        GrowtopiaHudLogic.formatZoneTitle(currentZone, compact)
    }
    GrowtopiaFramePanel(
        containerColor = GrowtopiaSlotBg,
        bevelColor = GrowtopiaWoodDark,
        highlightColor = accentColor,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        accentRimColor = accentColor,
        contentPadding = PaddingValues(horizontal = if (compact) 6.dp else 8.dp, vertical = 5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Canvas(modifier = Modifier.size(12.dp)) {
                drawMiniPixelCrown()
            }
            GrowtopiaOutlinedPixelText(
                text = titleText,
                color = accentColor,
                fontSize = if (compact) 10.sp else 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GrowtopiaHideHeaderButton(onClick: () -> Unit) {
    GrowtopiaWoodButton(
        onClick = onClick,
        containerColor = GrowtopiaPanelBevel,
        topHighlightColor = GrowtopiaPanelHighlight,
        bottomShadowColor = GrowtopiaPanelBg,
        rivetColor = null,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        accessibilityLabel = "Sembunyikan header HUD"
    ) {
        Canvas(modifier = Modifier.size(16.dp)) {
            drawPixelChevron(
                pointingUp = true,
                color = GrowtopiaGoldTrim,
                outlineColor = GrowtopiaOutline
            )
        }
    }
}

@Composable
private fun GrowtopiaMenuBurgerButton(
    isMenuOpen: Boolean,
    hasAttention: Boolean,
    onClick: () -> Unit
) {
    GrowtopiaWoodButton(
        onClick = onClick,
        containerColor = if (isMenuOpen) GrowtopiaSlotBg else GrowtopiaWoodMid,
        topHighlightColor = if (isMenuOpen) GrowtopiaGoldBorder else GrowtopiaWoodLight,
        bottomShadowColor = GrowtopiaWoodDark,
        rivetColor = null,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        accessibilityLabel = if (isMenuOpen) "Tutup pop-up menu header" else "Buka pop-up menu header"
    ) {
        Canvas(modifier = Modifier.size(18.dp)) {
            val u = (size.minDimension / 9f).coerceAtLeast(1.5f)
            val barColor = if (isMenuOpen) GrowtopiaGoldTrim else GrowtopiaBubbleWhite
            // 3 garis horizontal piksel (strip 3) beserta outline gelap agar kontras di atas panel kayu.
            drawRect(GrowtopiaOutline, Offset(0f, 1f * u), Size(9f * u, 2f * u))
            drawRect(barColor, Offset(1f * u, 1.3f * u), Size(7f * u, 1.2f * u))

            drawRect(GrowtopiaOutline, Offset(0f, 3.8f * u), Size(9f * u, 2f * u))
            drawRect(barColor, Offset(1f * u, 4.1f * u), Size(7f * u, 1.2f * u))

            drawRect(GrowtopiaOutline, Offset(0f, 6.6f * u), Size(9f * u, 2f * u))
            drawRect(barColor, Offset(1f * u, 6.9f * u), Size(7f * u, 1.2f * u))

            if (hasAttention) {
                drawRect(GrowtopiaOutline, Offset(6.5f * u, 0f), Size(2.5f * u, 2.5f * u))
                drawRect(GrowtopiaAmberAction, Offset(7f * u, 0.3f * u), Size(1.6f * u, 1.6f * u))
            }
        }
    }
}

/**
 * Pop-up menu kerajaan Growtopia untuk akses cepat ke agen aktif, buat sesi baru,
 * ransel roster, sandbox, pengaturan SSH, serta sembunyi/tampilkan header HUD.
 */
@Composable
fun GrowtopiaHeaderPopupMenu(
    uiState: WorldUiState,
    isLandscape: Boolean,
    isHeaderHidden: Boolean,
    onToggleHeaderHidden: () -> Unit,
    onDismiss: () -> Unit,
    onRetryNow: () -> Unit,
    onSelectAgentQuickly: (String) -> Unit,
    onOpenCreateSession: () -> Unit,
    onOpenRoster: () -> Unit,
    onOpenSandbox: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlayerName: () -> Unit = {},
    onRespawnToHome: () -> Unit = {},
    onOpenSingleUpload: () -> Unit = {},
    activeUploadCount: Int = 0,
    onOpenBrowser: () -> Unit = {},
    activeTunnelCount: Int = 0,
    onOpenButler: () -> Unit = {},
    butlerSummary: ButlerSummary = ButlerSummary(),
    onOpenYggdrasil: () -> Unit = {},
    onOpenOutbox: () -> Unit = {},
    onOpenHomeDirectory: () -> Unit = {},
    onCycleHdShaderLevel: () -> Unit = {},
    onCycleWeatherOverrideMode: () -> Unit = {},
    onToggleCinematicPostFx: () -> Unit = {},
    onCycleSeasonOverrideMode: () -> Unit = {}
) {
    val connectionBadge = remember(uiState.connectionState, uiState.hasConfiguredProfile) {
        GrowtopiaHudLogic.resolveConnectionBadge(
            connectionState = uiState.connectionState,
            hasConfiguredProfile = uiState.hasConfiguredProfile
        )
    }
    val isConnected = uiState.connectionState is ConnectionState.Connected
    val hasConfiguredProfile = uiState.hasConfiguredProfile
    val nodes = uiState.agentNodes
    val activeBotSessionName = uiState.activeBotSessionName
    val rosterCount = maxOf(uiState.allRosterEntries.size, uiState.agentNodes.size)
    val popupTopPadding = if (isHeaderHidden || isLandscape) 56.dp else 108.dp
    val scrimInteraction = remember { MutableInteractionSource() }
    val panelInteraction = remember { MutableInteractionSource() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val panelSfx = rememberPanelSfxHandle()
        val playSfx = LocalRoxSfx.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null,
                    onClick = onDismiss
                )
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            GrowtopiaFramePanel(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = popupTopPadding)
                    .widthIn(min = 248.dp, max = 320.dp)
                    .heightIn(max = 520.dp)
                    .clickable(
                        interactionSource = panelInteraction,
                        indication = null,
                        onClick = {}
                    ),
                containerColor = GrowtopiaHudScrim,
                bevelColor = GrowtopiaWoodDark,
                highlightColor = GrowtopiaGoldBorder,
                borderColor = GrowtopiaOutline,
                rivetColor = GrowtopiaGoldBorder,
                contentPadding = PaddingValues(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "MENU KERAJAAN",
                            color = GrowtopiaGoldTrim,
                            fontSize = 15.sp
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            GrowtopiaStatusShapeIcon(
                                shape = connectionBadge.shape,
                                color = connectionBadge.accentColor,
                                size = 9.dp
                            )
                            Text(
                                text = if (isConnected) "ONLINE" else "OFF",
                                color = connectionBadge.accentColor,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                        }
                    }

                    Text(
                        text = connectionBadge.label,
                        color = RoxTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (nodes.isNotEmpty()) {
                        HorizontalDivider(color = GrowtopiaWoodDark)
                        GrowtopiaOutlinedPixelText(
                            text = "PINTASAN AGEN (${nodes.size})",
                            color = GrowtopiaGoldBorder,
                            fontSize = 11.sp
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (i in nodes.indices) {
                                val node = nodes[i]
                                val cue = GrowtopiaHudLogic.resolveAgentStatusCue(
                                    node.status,
                                    node.isSessionMissing
                                )
                                val isFocusedAgent = node.sessionName == activeBotSessionName
                                GrowtopiaWoodButton(
                                    onClick = {
                                        panelSfx.suppressNextClose = true
                                        onSelectAgentQuickly(node.sessionName)
                                    },
                                    containerColor = if (isFocusedAgent) GrowtopiaSlotBg else GrowtopiaPanelBg,
                                    topHighlightColor = if (isFocusedAgent) GrowtopiaGoldBorder else cue.accentColor,
                                    bottomShadowColor = GrowtopiaPanelBevel,
                                    rivetColor = if (isFocusedAgent) GrowtopiaGoldBorder else null,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                    accessibilityLabel = "Pilih agen ${node.sessionName}, status ${cue.semanticLabel}"
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            GrowtopiaStatusShapeIcon(
                                                shape = cue.shape,
                                                color = cue.accentColor,
                                                size = 9.dp
                                            )
                                            GrowtopiaOutlinedPixelText(
                                                text = "[${cue.symbol}] ${node.sessionName}",
                                                color = if (isFocusedAgent) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                                                fontSize = 12.sp
                                            )
                                        }
                                        Text(
                                            text = cue.shortBadge,
                                            color = cue.accentColor,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = GrowtopiaWoodDark)

                    // Pintasan 1-ketuk Grafik / HD Shader langsung di Menu Utama Atas.
                    val shaderLevel = uiState.hdShaderLevel
                    val effectiveShader = uiState.effectiveHdShaderLevel
                    val shaderActive = shaderLevel != HdShaderLevel.OFF
                    GrowtopiaWoodButton(
                        onClick = {
                            val nextLevel = shaderLevel.next()
                            playSfx(if (nextLevel == HdShaderLevel.OFF) SfxId.TOGGLE_OFF else SfxId.TOGGLE_ON)
                            onCycleHdShaderLevel()
                        },
                        containerColor = when (shaderLevel) {
                            HdShaderLevel.OFF -> GrowtopiaPanelBevel
                            HdShaderLevel.BALANCED -> GrowtopiaWoodMid
                            HdShaderLevel.ULTRA -> GrowtopiaArcanaPurple
                            HdShaderLevel.EXTREME -> GrowtopiaAmberAction
                            HdShaderLevel.MAX -> GrowtopiaCrimsonDark
                        },
                        topHighlightColor = if (shaderActive) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = if (shaderActive) GrowtopiaGoldTrim else null,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Ubah grafik HD Shader, saat ini ${shaderLevel.displayLabel}"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Grafik Shader: ${shaderLevel.displayLabel}",
                            color = if (shaderActive) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                            fontSize = 13.sp
                        )
                    }

                    // Tombol Musim (berlaku di SEMUA tingkat grafik: Off/Balanced/Ultra/Max, siklus 1 minggu realtime).
                    val seasonLabel = if (uiState.seasonOverrideMode == SeasonOverrideMode.AUTO) {
                        "Musim: ${uiState.activeSeason.displayLabel} (Auto • ${uiState.seasonRemainingDays}h)"
                    } else {
                        "Musim: ${uiState.activeSeason.displayLabel} (Kunci)"
                    }
                    GrowtopiaWoodButton(
                        onClick = {
                            playSfx(SfxId.TOGGLE_ON)
                            onCycleSeasonOverrideMode()
                        },
                        containerColor = when (uiState.activeSeason) {
                            WorldSeason.SPRING -> GrowtopiaEmeraldDeep
                            WorldSeason.SUMMER -> GrowtopiaAmberAction
                            WorldSeason.AUTUMN -> GrowtopiaWoodMid
                            WorldSeason.WINTER -> GrowtopiaSapphire
                        },
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = GrowtopiaGoldTrim,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Ubah mode musim, saat ini $seasonLabel"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = seasonLabel,
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }

                    // Cuaca aktif di ULTRA/EXTREME/MAX serta saat musim Salju (badai salju instan); Post-FX untuk EXTREME & MAX.
                    val showWeatherButton = shaderLevel.isUltraOrHigher || uiState.activeSeason == WorldSeason.WINTER
                    val showPostFxButton = shaderLevel.isExtremeOrMax
                    if (showWeatherButton || showPostFxButton) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (showWeatherButton) {
                                val weatherLabel = if (
                                    uiState.activeSeason == WorldSeason.WINTER &&
                                    uiState.weatherOverrideMode == WeatherOverrideMode.RAIN
                                ) {
                                    "Badai"
                                } else {
                                    uiState.weatherOverrideMode.displayLabel
                                }
                                GrowtopiaWoodButton(
                                    onClick = {
                                        playSfx(SfxId.TOGGLE_ON)
                                        onCycleWeatherOverrideMode()
                                    },
                                    containerColor = GrowtopiaTealDark,
                                    topHighlightColor = GrowtopiaTealTrim,
                                    bottomShadowColor = GrowtopiaPanelBg,
                                    rivetColor = GrowtopiaGoldBorder,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier.weight(1f),
                                    accessibilityLabel = "Ubah cuaca dinamis, saat ini $weatherLabel"
                                ) {
                                    GrowtopiaOutlinedPixelText(
                                        text = "Cuaca: $weatherLabel",
                                        color = GrowtopiaBubbleWhite,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            if (showPostFxButton) {
                                val postFxActive = uiState.cinematicPostFxEnabled && !uiState.reduceFlashing
                                GrowtopiaWoodButton(
                                    onClick = {
                                        playSfx(if (!uiState.cinematicPostFxEnabled) SfxId.TOGGLE_ON else SfxId.TOGGLE_OFF)
                                        onToggleCinematicPostFx()
                                    },
                                    containerColor = if (postFxActive) GrowtopiaWoodMid else GrowtopiaPanelBevel,
                                    topHighlightColor = if (postFxActive) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                                    bottomShadowColor = GrowtopiaPanelBg,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier.weight(1f),
                                    accessibilityLabel = "Ubah efek sinematik grain dan chromatic aberration"
                                ) {
                                    GrowtopiaOutlinedPixelText(
                                        text = if (postFxActive) "Post-FX: On" else "Post-FX: Off",
                                        color = if (postFxActive) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }

                    val menuNeedsAndroid13Note = shaderLevel.isUltraOrHigher &&
                        Build.VERSION.SDK_INT < HdShaderFeatureResolver.AGSL_MIN_API_LEVEL
                    val menuDowngradeReason = uiState.powerDowngradeReason?.takeIf { effectiveShader != shaderLevel }
                    if (menuNeedsAndroid13Note || menuDowngradeReason != null) {
                        val note = buildString {
                            if (menuDowngradeReason != null) {
                                append("Aktif: ${effectiveShader.displayLabel} (${menuDowngradeReason.shortLabel})")
                            }
                            if (menuNeedsAndroid13Note) {
                                if (isNotEmpty()) append(" • ")
                                append(
                                    if (shaderLevel.isExtremeOrMax) {
                                        "Efek ${shaderLevel.displayLabel} GPU butuh Android 13+"
                                    } else {
                                        "Shimmer & rim-light butuh Android 13+"
                                    }
                                )
                            }
                        }
                        Text(
                            text = note,
                            color = GrowtopiaGoldTrim,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onRespawnToHome()
                        },
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        rivetColor = GrowtopiaGoldTrim,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Teleport pulang ke White Door di pusat Bumi"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Home (White Door)",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 13.sp
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenHomeDirectory()
                        },
                        containerColor = GrowtopiaTealDark,
                        topHighlightColor = GrowtopiaTealTrim,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = GrowtopiaGoldBorder,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Lihat dan buat direktori di folder Home server"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Direktori Home (~)",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 13.sp
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenCreateSession()
                        },
                        containerColor = GrowtopiaAmberAction,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaCrimsonDark,
                        rivetColor = GrowtopiaGoldTrim,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Buat sesi agen baru"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "+ Agen Baru",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 13.sp
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenRoster()
                        },
                        containerColor = GrowtopiaTealDark,
                        topHighlightColor = GrowtopiaTealTrim,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = GrowtopiaGoldBorder,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Buka ransel roster agen, total $rosterCount"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Ransel Roster ($rosterCount)",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 13.sp
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenSingleUpload()
                        },
                        containerColor = GrowtopiaWoodMid,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaWoodDark,
                        rivetColor = if (activeUploadCount > 0) GrowtopiaEmeraldOnline else GrowtopiaGoldBorder,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Unggah file ke inbox agent server"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (activeUploadCount > 0) {
                                "Antrean & Riwayat ($activeUploadCount)"
                            } else {
                                "Antrean & Riwayat Upload"
                            },
                            color = GrowtopiaGoldTrim,
                            fontSize = 13.sp
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenOutbox()
                        },
                        containerColor = GrowtopiaTealDark,
                        topHighlightColor = GrowtopiaTealTrim,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = GrowtopiaGoldBorder,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Buka Outbox file hasil kerja agent"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Outbox File Agent",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 13.sp
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenButler()
                        },
                        containerColor = if (butlerSummary.overdueCount > 0) {
                            GrowtopiaCrimsonDark
                        } else {
                            GrowtopiaSlotBg
                        },
                        topHighlightColor = if (butlerSummary.overdueCount > 0) {
                            GrowtopiaCrimson
                        } else {
                            GrowtopiaGoldBorder
                        },
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = if (butlerSummary.overdueCount > 0) GrowtopiaGoldTrim else GrowtopiaGoldBorder,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Buka papan To-Do dan pengingat Ratatoskr"
                    ) {
                        val butlerLabel = when {
                            butlerSummary.overdueCount > 0 -> "To-Do Ratatoskr (${butlerSummary.overdueCount} telat!)"
                            butlerSummary.pendingCount > 0 -> "To-Do Ratatoskr (${butlerSummary.pendingCount})"
                            else -> "To-Do Ratatoskr"
                        }
                        GrowtopiaOutlinedPixelText(
                            text = butlerLabel,
                            color = GrowtopiaGoldTrim,
                            fontSize = 13.sp
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenBrowser()
                        },
                        containerColor = GrowtopiaTealDark,
                        topHighlightColor = GrowtopiaTealTrim,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = if (activeTunnelCount > 0) GrowtopiaEmeraldOnline else GrowtopiaGoldBorder,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Buka browser localhost lewat SSH tunnel"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (activeTunnelCount > 0) {
                                "Browser Localhost ($activeTunnelCount)"
                            } else {
                                "Browser Localhost"
                            },
                            color = GrowtopiaGoldTrim,
                            fontSize = 13.sp
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenYggdrasil()
                        },
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        rivetColor = GrowtopiaGoldBorder,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Buka Pohon Yggdrasil untuk visualisasi repo dan branch Git"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Pohon Yggdrasil (Git)",
                            color = GrowtopiaGoldTrim,
                            fontSize = 13.sp
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenSandbox()
                        },
                        containerColor = GrowtopiaSapphire,
                        topHighlightColor = GrowtopiaSapphireLight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Buka sandbox animasi karakter"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Sandbox Sprite",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 13.sp
                        )
                    }

                    if (!isConnected && hasConfiguredProfile) {
                        GrowtopiaWoodButton(
                            onClick = onRetryNow,
                            containerColor = GrowtopiaEmeraldDeep,
                            topHighlightColor = GrowtopiaEmeraldOnline,
                            bottomShadowColor = GrowtopiaTealDark,
                            rivetColor = null,
                            modifier = Modifier.fillMaxWidth(),
                            accessibilityLabel = "Sambung ulang koneksi SSH"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Sambung Ulang SSH",
                                color = GrowtopiaBubbleWhite,
                                fontSize = 13.sp
                            )
                        }
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenPlayerName()
                        },
                        containerColor = GrowtopiaSlotBg,
                        topHighlightColor = GrowtopiaArcanaPurple,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = GrowtopiaGoldBorder,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Ubah nama tampilan player, saat ini ${uiState.playerDisplayName}"
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Nama Player",
                                color = GrowtopiaBubbleWhite,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = uiState.playerDisplayName,
                                color = GrowtopiaGoldTrim,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 124.dp)
                            )
                        }
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenSettings()
                        },
                        containerColor = GrowtopiaWoodMid,
                        topHighlightColor = GrowtopiaWoodLight,
                        bottomShadowColor = GrowtopiaWoodDark,
                        rivetColor = GrowtopiaGoldBorder,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Keluar ke halaman login dan pengaturan SSH"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Login / Settings SSH",
                            color = GrowtopiaGoldTrim,
                            fontSize = 13.sp
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            playSfx(if (isHeaderHidden) SfxId.TOGGLE_ON else SfxId.TOGGLE_OFF)
                            onDismiss()
                            onToggleHeaderHidden()
                        },
                        containerColor = GrowtopiaWoodDark,
                        topHighlightColor = GrowtopiaWoodMid,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = if (isHeaderHidden) {
                            "Tampilkan kembali bilah header HUD"
                        } else {
                            "Sembunyikan bilah header HUD agar area dunia lebih luas"
                        }
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (isHeaderHidden) "Tampilkan Header" else "Sembunyikan Header",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }

                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Tutup pop-up menu"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Tutup Menu",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dialog Growtopia bersama untuk mengatur nama tampilan di atas kepala player (*Devil*)
 * atau mereset ke mode otomatis (username SSH aktif / `"ygg"`).
 */
@Composable
fun PlayerNameDialog(
    currentCustomName: String,
    effectiveDisplayName: String,
    onSaveCustomName: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(currentCustomName) { mutableStateOf(currentCustomName) }
    val cleanPreview = remember(draft) { PlayerNamePolicy.sanitizeCustomName(draft) }
    val modeSummary = if (currentCustomName.isBlank()) {
        "Saat ini: \"$effectiveDisplayName\" (Otomatis: SSH / ygg)"
    } else {
        "Saat ini: \"$currentCustomName\" (Nama kustom aktif)"
    }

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
                        text = "NAMA PLAYER",
                        color = GrowtopiaGoldTrim,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "${cleanPreview.length}/${PlayerNamePolicy.MAX_NAME_LENGTH}",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }

                Text(
                    text = modeSummary,
                    color = GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .background(GrowtopiaOutline)
                        .border(1.5.dp, GrowtopiaPanelHighlight)
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (draft.isEmpty()) {
                        Text(
                            text = "Kosong = otomatis ($effectiveDisplayName)",
                            color = RoxTextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = draft,
                        onValueChange = { updated ->
                            if (updated.length <= PlayerNamePolicy.MAX_NAME_LENGTH + 8) {
                                draft = updated
                            }
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = GrowtopiaBubbleWhite,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        ),
                        cursorBrush = SolidColor(GrowtopiaEmeraldOnline),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                onSaveCustomName(draft)
                                onDismiss()
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text(
                    text = "Kosongkan atau tekan Otomatis untuk memakai username SSH aktif (\"ygg\" saat offline).",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = {
                            onSaveCustomName("")
                            onDismiss()
                        },
                        containerColor = GrowtopiaTealDark,
                        topHighlightColor = GrowtopiaTealTrim,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Reset ke nama otomatis dari SSH atau default ygg"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Otomatis",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Batal mengubah nama player"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Batal",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = {
                            onSaveCustomName(draft)
                            onDismiss()
                        },
                        containerColor = GrowtopiaAmberAction,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaCrimsonDark,
                        rivetColor = GrowtopiaGoldTrim,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Simpan nama tampilan player"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Simpan",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GrowtopiaConnectionPill(
    badge: HudConnectionBadge,
    hasConfiguredProfile: Boolean,
    compact: Boolean,
    onOpenSettings: () -> Unit,
    onRetryNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val actionLabel = if (!hasConfiguredProfile) {
        "${badge.label}. Ketuk untuk membuka pengaturan SSH."
    } else {
        "${badge.label}. Ketuk untuk menyambung ulang."
    }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = if (compact) 40.dp else 44.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable(role = Role.Button) {
                if (!hasConfiguredProfile) onOpenSettings() else onRetryNow()
            }
            .semantics { contentDescription = actionLabel },
        contentAlignment = Alignment.CenterStart
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier.fillMaxWidth(),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaPanelBevel,
            highlightColor = badge.accentColor.copy(alpha = 0.85f),
            borderColor = GrowtopiaOutline,
            rivetColor = null,
            accentRimColor = if (isFocused) GrowtopiaGoldTrim else if (badge.isUrgent) badge.accentColor else null,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = if (compact) 6.dp else 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GrowtopiaStatusShapeIcon(
                    shape = badge.shape,
                    color = badge.accentColor,
                    size = 10.dp
                )
                Text(
                    text = badge.label,
                    color = RoxTextPrimary,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMiniPixelCrown() {
    val u = (size.minDimension / 5f).coerceAtLeast(1f)
    drawRect(GrowtopiaOutline, Offset(0f, u), Size(5f * u, 4f * u))
    drawRect(GrowtopiaGoldBorder, Offset(0f, u), Size(u, 3f * u))
    drawRect(GrowtopiaGoldBorder, Offset(2f * u, 0f), Size(u, 4f * u))
    drawRect(GrowtopiaGoldBorder, Offset(4f * u, u), Size(u, 3f * u))
    drawRect(GrowtopiaGoldBorder, Offset(0f, 3f * u), Size(5f * u, u))
    drawRect(GrowtopiaCrimson, Offset(2f * u, 3f * u), Size(u, u))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPixelChevron(
    pointingUp: Boolean,
    color: Color,
    outlineColor: Color
) {
    val u = (size.minDimension / 7f).coerceAtLeast(1f)
    val outlinePad = (u * 0.45f).coerceAtLeast(1f)
    val cells = arrayOf(
        0 to 4,
        1 to 3,
        2 to 2,
        3 to 1,
        4 to 2,
        5 to 3,
        6 to 4
    )
    for (pass in 0..1) {
        val drawOutline = pass == 0
        for ((col, upTopRow) in cells) {
            val row = if (pointingUp) upTopRow.toFloat() else (5 - upTopRow).toFloat()
            val left = col * u
            val top = row * u
            if (drawOutline) {
                drawRect(
                    color = outlineColor,
                    topLeft = Offset(left - outlinePad, top - outlinePad),
                    size = Size(u + outlinePad * 2f, 2f * u + outlinePad * 2f)
                )
            } else {
                drawRect(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(u, 2f * u)
                )
            }
        }
    }
}
