package com.roxymayford.roxterm.ui.world.hud

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roxymayford.roxterm.audio.LocalRoxSfx
import com.roxymayford.roxterm.audio.PanelSfxEffect
import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.audio.rememberPanelSfxHandle
import com.roxymayford.roxterm.domain.model.AgentRosterEntry
import com.roxymayford.roxterm.domain.model.BotAppearanceRandomizer
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.domain.model.HdShaderFeatureResolver
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.HostKeyMismatchInfo
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.PaletteVariant
import com.roxymayford.roxterm.domain.model.PowerDowngradeReason
import com.roxymayford.roxterm.domain.model.ProjectDirectory
import com.roxymayford.roxterm.domain.model.ProjectDirectoryResolver
import com.roxymayford.roxterm.domain.model.ProjectEnvironmentTag
import com.roxymayford.roxterm.domain.model.SeasonOverrideMode
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.home.CreateHomeFolderDialog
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
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.WorldAgentNode
import com.roxymayford.roxterm.ui.world.WorldMovementMath

/**
 * Bilah balasan cepat bergaya panel kayu/emas Growtopia di atas kontrol jempol untuk agen yang sedang disorot.
 * Menyediakan tombol taktil besar `Y`, `N`, `Enter`, `Ctrl+C`, dan kolom input perintah 1 baris.
 */
@Composable
fun QuickReplyOverlayBar(
    agent: WorldAgentNode,
    draftText: String,
    isSending: Boolean,
    onDraftChanged: (String) -> Unit,
    onSendQuickReply: (sessionName: String, text: String, pressEnter: Boolean) -> Unit,
    onOpenModal: (String) -> Unit,
    modifier: Modifier = Modifier,
    onAttachFile: ((String) -> Unit)? = null,
    onOpenOutbox: ((String) -> Unit)? = null
) {
    val cue = remember(agent.status, agent.isSessionMissing) {
        GrowtopiaHudLogic.resolveAgentStatusCue(agent.status, agent.isSessionMissing)
    }

    GrowtopiaFramePanel(
        modifier = modifier.fillMaxWidth(),
        containerColor = GrowtopiaHudScrim,
        bevelColor = GrowtopiaWoodDark,
        highlightColor = GrowtopiaWoodLight,
        borderColor = GrowtopiaOutline,
        rivetColor = GrowtopiaGoldBorder,
        accentRimColor = cue.accentColor,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GrowtopiaStatusShapeIcon(
                    shape = cue.shape,
                    color = cue.accentColor,
                    size = 11.dp
                )
                GrowtopiaOutlinedPixelText(
                    text = "${agent.sessionName} [${cue.shortBadge}] • ${agent.currentCommand}",
                    color = GrowtopiaGoldTrim,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                if (onAttachFile != null && !agent.isSessionMissing) {
                    GrowtopiaWoodButton(
                        onClick = { onAttachFile(agent.sessionName) },
                        containerColor = GrowtopiaTealDark,
                        topHighlightColor = GrowtopiaTealTrim,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Lampirkan file ke ${agent.sessionName}"
                    ) {
                        PixelClipGlyph(size = 15.dp)
                    }
                }
                if (onOpenOutbox != null) {
                    GrowtopiaWoodButton(
                        onClick = { onOpenOutbox(agent.sessionName) },
                        containerColor = GrowtopiaWoodMid,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaWoodDark,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Buka Outbox file kerja ${agent.sessionName}"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "OUT",
                            color = GrowtopiaGoldTrim,
                            fontSize = 11.sp
                        )
                    }
                }
                GrowtopiaWoodButton(
                    onClick = { onOpenModal(agent.sessionName) },
                    containerColor = GrowtopiaSapphire,
                    topHighlightColor = GrowtopiaSapphireLight,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = GrowtopiaGoldBorder,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    accessibilityLabel = "Buka menu aksi lengkap ${agent.sessionName}"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "AKSI",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 12.sp
                    )
                }
            }

            if (agent.isSessionMissing) {
                Text(
                    text = "Sesi hilang di server. Ketuk AKSI / ACT untuk menghidupkan ulang.",
                    color = GrowtopiaGoldBorder,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                )
            } else {
                QuickReplyActionTileRow(
                    enabled = !isSending,
                    onSendYes = {
                        onSendQuickReply(agent.sessionName, "y", true)
                    },
                    onSendNo = {
                        onSendQuickReply(agent.sessionName, "n", true)
                    },
                    onSendEnter = {
                        onSendQuickReply(agent.sessionName, "", true)
                    },
                    onSendCtrlC = {
                        onSendQuickReply(agent.sessionName, "\u0003", false)
                    }
                )

                GrowtopiaCommandInputRow(
                    placeholder = "Ketik perintah ke ${agent.sessionName}...",
                    draftText = draftText,
                    isSending = isSending,
                    onDraftChanged = onDraftChanged,
                    onSend = {
                        onSendQuickReply(agent.sessionName, draftText, true)
                    }
                )
            }
        }
    }
}

/**
 * Dialog modal interaksi terfokus bergaya 9-slice Growtopia saat pengguna mengetuk Bot atau menekan `ACT`.
 * Menyediakan tombol taktil `Y`, `N`, `Enter`, `Ctrl+C`, input perintah 1 baris,
 * tombol `"Masuk Door / Buka Terminal"`, serta pengatur skin & varian palet.
 */
@Composable
fun BotInteractModalDialog(
    agent: WorldAgentNode,
    draftText: String,
    isSending: Boolean,
    onDraftChanged: (String) -> Unit,
    onDismiss: () -> Unit,
    onOpenTerminal: (String) -> Unit,
    onQuickReply: (sessionName: String, text: String, pressEnter: Boolean) -> Unit,
    onReviveSession: (sessionName: String, workdir: String) -> Unit,
    onRemoveMissingSession: (String) -> Unit,
    onChangeAppearance: (sessionName: String, skin: CharacterSkin?, variant: PaletteVariant?, visible: Boolean?) -> Unit,
    onDeleteAgent: (String) -> Unit = onRemoveMissingSession,
    projectDirectories: List<ProjectDirectory> = emptyList(),
    isLoadingProjectDirectories: Boolean = false,
    projectDirectoriesError: String? = null,
    isConnected: Boolean = true,
    onRefreshProjectDirectories: () -> Unit = {},
    onAttachFile: ((String) -> Unit)? = null,
    onOpenOutbox: ((String) -> Unit)? = null
) {
    var reviveWorkdir by remember(agent.sessionName, agent.workdir) {
        mutableStateOf(agent.workdir.ifBlank { "~" })
    }
    var confirmDelete by remember(agent.sessionName) { mutableStateOf(false) }
    val reviveWorkdirValid = WorldMovementMath.isValidWorkdir(reviveWorkdir)
    val cue = remember(agent.status, agent.isSessionMissing) {
        GrowtopiaHudLogic.resolveAgentStatusCue(agent.status, agent.isSessionMissing)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val panelSfx = rememberPanelSfxHandle()
        val playSfx = LocalRoxSfx.current
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 480.dp)
                .imePadding(),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodMid,
            highlightColor = GrowtopiaWoodLight,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            accentRimColor = cue.accentColor,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaStatusShapeIcon(
                            shape = cue.shape,
                            color = cue.accentColor,
                            size = 13.dp
                        )
                        GrowtopiaOutlinedPixelText(
                            text = agent.sessionName,
                            color = GrowtopiaGoldTrim,
                            fontSize = 18.sp
                        )
                    }
                    Row(
                        modifier = Modifier
                            .background(GrowtopiaSlotBg)
                            .border(1.dp, cue.accentColor)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = cue.shortBadge,
                            color = cue.accentColor,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }

                val dirMeta = agent.workdir.trim().takeIf { it.isNotEmpty() && it != "~" }
                    ?.let { " • Dir: $it" }
                    .orEmpty()
                Text(
                    text = "Cmd: ${agent.currentCommand} • Win: ${agent.windowCount} • Client: ${agent.attachedClients}$dirMeta",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                )

                val snippetLines = remember(agent.lastLineSnippet, agent.status, agent.isSessionMissing) {
                    WorldMovementMath.formatBubbleSnippetLines(
                        agent.lastLineSnippet,
                        agent.status,
                        agent.isSessionMissing
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GrowtopiaOutline)
                        .border(1.5.dp, GrowtopiaPanelHighlight)
                        .padding(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (i in snippetLines.indices) {
                            Text(
                                text = snippetLines[i],
                                color = GrowtopiaBubbleWhite,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                if (agent.isSessionMissing) {
                    Text(
                        text = "Sesi tmux tidak lagi aktif di server (SESSION_MISSING). Hidupkan kembali dengan skin & palet yang sama atau hapus dari ransel.",
                        color = RoxStatusApproval,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                    ProjectDirectoryPickerSection(
                        directories = projectDirectories,
                        selectedWorkdir = reviveWorkdir,
                        isLoading = isLoadingProjectDirectories,
                        errorMessage = projectDirectoriesError,
                        isConnected = isConnected,
                        onSelectDirectory = { dir -> reviveWorkdir = dir.path },
                        onRefresh = onRefreshProjectDirectories,
                        title = "Pilih Direktori Kerja",
                        compactMode = true
                    )
                    OutlinedTextField(
                        value = reviveWorkdir,
                        onValueChange = { reviveWorkdir = it },
                        label = { Text("Path direktori kerja") },
                        isError = !reviveWorkdirValid,
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = RoxTextPrimary,
                            unfocusedTextColor = RoxTextPrimary,
                            focusedBorderColor = GrowtopiaGoldBorder,
                            unfocusedBorderColor = GrowtopiaPanelHighlight
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onReviveSession(agent.sessionName, reviveWorkdir)
                        },
                        enabled = reviveWorkdirValid,
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Hidupkan ulang sesi ${agent.sessionName}"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Hidupkan Ulang (${agent.sessionName})",
                            fontSize = 13.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = { onRemoveMissingSession(agent.sessionName) },
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Hapus ${agent.sessionName} dari roster"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Hapus dari Roster",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onOpenTerminal(agent.sessionName)
                        },
                        containerColor = GrowtopiaSapphire,
                        topHighlightColor = GrowtopiaSapphireLight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = GrowtopiaGoldBorder,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Masuk door dan buka terminal penuh ${agent.sessionName}"
                    ) {
                        PixelDoorGlyph(size = 16.dp)
                        GrowtopiaOutlinedPixelText(
                            text = "Masuk Door / Buka Terminal",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 14.sp
                        )
                    }

                    if (onAttachFile != null) {
                        GrowtopiaWoodButton(
                            onClick = {
                                panelSfx.suppressNextClose = true
                                onDismiss()
                                onAttachFile(agent.sessionName)
                            },
                            containerColor = GrowtopiaTealDark,
                            topHighlightColor = GrowtopiaTealTrim,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = GrowtopiaGoldBorder,
                            modifier = Modifier.fillMaxWidth(),
                            accessibilityLabel = "Lampirkan dan kirim file ke chat ${agent.sessionName}"
                        ) {
                            PixelClipGlyph(size = 16.dp)
                            GrowtopiaOutlinedPixelText(
                                text = "Lampirkan File ke Chat",
                                color = GrowtopiaBubbleWhite,
                                fontSize = 13.sp
                            )
                        }
                    }

                    if (onOpenOutbox != null) {
                        GrowtopiaWoodButton(
                            onClick = {
                                panelSfx.suppressNextClose = true
                                onDismiss()
                                onOpenOutbox(agent.sessionName)
                            },
                            containerColor = GrowtopiaWoodMid,
                            topHighlightColor = GrowtopiaGoldBorder,
                            bottomShadowColor = GrowtopiaWoodDark,
                            rivetColor = GrowtopiaGoldBorder,
                            modifier = Modifier.fillMaxWidth(),
                            accessibilityLabel = "Buka Outbox file hasil kerja ${agent.sessionName}"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Outbox Hasil Agent",
                                color = GrowtopiaGoldTrim,
                                fontSize = 13.sp
                            )
                        }
                    }

                    QuickReplyActionTileRow(
                        enabled = !isSending,
                        onSendYes = {
                            panelSfx.suppressNextClose = true
                            onQuickReply(agent.sessionName, "y", true)
                            onDismiss()
                        },
                        onSendNo = {
                            panelSfx.suppressNextClose = true
                            onQuickReply(agent.sessionName, "n", true)
                            onDismiss()
                        },
                        onSendEnter = {
                            panelSfx.suppressNextClose = true
                            onQuickReply(agent.sessionName, "", true)
                            onDismiss()
                        },
                        onSendCtrlC = {
                            panelSfx.suppressNextClose = true
                            onQuickReply(agent.sessionName, "\u0003", false)
                            onDismiss()
                        }
                    )

                    GrowtopiaCommandInputRow(
                        placeholder = "Kirim perintah cepat ke ${agent.sessionName}...",
                        draftText = draftText,
                        isSending = isSending,
                        onDraftChanged = onDraftChanged,
                        onSend = {
                            onQuickReply(agent.sessionName, draftText, true)
                        }
                    )
                }

                HorizontalDivider(color = GrowtopiaWoodDark)
                GrowtopiaOutlinedPixelText(
                    text = "Skin Karakter & Varian Palet",
                    color = GrowtopiaGoldBorder,
                    fontSize = 12.sp
                )
                SkinAndVariantPickerTiles(
                    selectedSkin = agent.assignedSkin,
                    selectedVariant = agent.paletteVariant,
                    onSkinSelected = { skin ->
                        playSfx(SfxId.KEY_TICK)
                        onChangeAppearance(agent.sessionName, skin, null, null)
                    },
                    onVariantSelected = { variant ->
                        playSfx(SfxId.KEY_TICK)
                        onChangeAppearance(agent.sessionName, null, variant, null)
                    }
                )

                if (!agent.isSessionMissing && confirmDelete) {
                    GrowtopiaFramePanel(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = Color(0xFF381220),
                        bevelColor = GrowtopiaCrimsonDark,
                        highlightColor = GrowtopiaCrimson,
                        borderColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Hapus agen '${agent.sessionName}'? Sesi tmux di server akan dihentikan.",
                                color = GrowtopiaBubbleWhite,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GrowtopiaWoodButton(
                                    onClick = { confirmDelete = false },
                                    containerColor = GrowtopiaPanelBevel,
                                    topHighlightColor = GrowtopiaPanelHighlight,
                                    bottomShadowColor = GrowtopiaPanelBg,
                                    rivetColor = null,
                                    modifier = Modifier.weight(1f),
                                    accessibilityLabel = "Batal menghapus agen"
                                ) {
                                    GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 12.sp)
                                }
                                GrowtopiaWoodButton(
                                    onClick = {
                                        panelSfx.suppressNextClose = true
                                        confirmDelete = false
                                        onDeleteAgent(agent.sessionName)
                                    },
                                    containerColor = GrowtopiaCrimsonDark,
                                    topHighlightColor = GrowtopiaCrimson,
                                    bottomShadowColor = GrowtopiaOutline,
                                    rivetColor = null,
                                    modifier = Modifier.weight(1f),
                                    accessibilityLabel = "Konfirmasi hapus agen ${agent.sessionName}"
                                ) {
                                    GrowtopiaOutlinedPixelText(
                                        text = "Ya, Hapus",
                                        color = GrowtopiaBubbleWhite,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (agent.isSessionMissing) {
                            Arrangement.End
                        } else {
                            Arrangement.SpaceBetween
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!agent.isSessionMissing) {
                            GrowtopiaWoodButton(
                                onClick = { confirmDelete = true },
                                containerColor = GrowtopiaCrimsonDark,
                                topHighlightColor = GrowtopiaCrimson,
                                bottomShadowColor = GrowtopiaOutline,
                                rivetColor = null,
                                accessibilityLabel = "Hapus agen ${agent.sessionName}"
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = "Hapus Agen",
                                    color = GrowtopiaBubbleWhite,
                                    fontSize = 12.sp
                                )
                            }
                        }
                        GrowtopiaWoodButton(
                            onClick = onDismiss,
                            containerColor = GrowtopiaPanelBevel,
                            topHighlightColor = GrowtopiaPanelHighlight,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = null,
                            accessibilityLabel = "Tutup dialog"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Tutup",
                                color = GrowtopiaBubbleWhite,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dialog pembuatan sesi agen `tmux` baru sekaligus pemilih direktori proyek terdeteksi otomatis,
 * saran nama sesi, skin, dan varian palet.
 */
@Composable
fun CreateAgentSessionDialog(
    suggestedName: String,
    onDismiss: () -> Unit,
    onCreateSession: (name: String, workdir: String, skin: CharacterSkin, variant: PaletteVariant) -> Unit,
    suggestedSkin: CharacterSkin = CharacterSkin.ENGINEER,
    suggestedVariant: PaletteVariant = PaletteVariant.DEFAULT,
    dialogNonce: Long = 0L,
    initialWorkdir: String = "~",
    projectDirectories: List<ProjectDirectory> = emptyList(),
    isLoadingProjectDirectories: Boolean = false,
    projectDirectoriesError: String? = null,
    isConnected: Boolean = true,
    existingSessionNames: List<String> = emptyList(),
    onRefreshProjectDirectories: () -> Unit = {},
    isCreatingDirectory: Boolean = false,
    createDirectoryError: String? = null,
    onCreateDirectory: ((parentPath: String, folderName: String, onSuccess: (String) -> Unit) -> Unit)? = null,
    onClearCreateDirectoryError: () -> Unit = {}
) {
    val availableDirectories = remember(projectDirectories) {
        ProjectDirectoryResolver.mergeWithFallback(projectDirectories)
    }
    val initialNormalizedWorkdir = remember(initialWorkdir) {
        initialWorkdir.trim().ifEmpty { "~" }
    }
    val initialSuggestedName = remember(suggestedName, initialNormalizedWorkdir, availableDirectories, existingSessionNames) {
        if (initialNormalizedWorkdir == "~") {
            suggestedName
        } else {
            val matched = availableDirectories.firstOrNull { it.path == initialNormalizedWorkdir }
                ?: ProjectDirectoryResolver.buildEntry(rawPath = initialNormalizedWorkdir, homeDir = "")
            val auto = ProjectDirectoryResolver.suggestSessionName(
                directory = matched,
                existingSessionNames = existingSessionNames,
                allDirectories = availableDirectories
            )
            auto.ifEmpty { suggestedName }
        }
    }
    var sessionName by remember(dialogNonce, suggestedName, initialNormalizedWorkdir) {
        mutableStateOf(initialSuggestedName)
    }
    var hasManualSessionName by remember(dialogNonce, suggestedName, initialNormalizedWorkdir) {
        mutableStateOf(false)
    }
    var workdir by remember(dialogNonce, initialNormalizedWorkdir) { mutableStateOf(initialNormalizedWorkdir) }
    var selectedSkin by remember(dialogNonce, suggestedSkin) { mutableStateOf(suggestedSkin) }
    var selectedVariant by remember(dialogNonce, suggestedVariant) { mutableStateOf(suggestedVariant) }
    var showCreateFolderModal by remember { mutableStateOf(false) }
    var newFolderDraft by remember { mutableStateOf("") }
    val nameValid = WorldMovementMath.isValidSessionName(sessionName)
    val workdirValid = WorldMovementMath.isValidWorkdir(workdir)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val panelSfx = rememberPanelSfxHandle()
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 500.dp)
                .heightIn(max = 640.dp)
                .imePadding(),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodMid,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Tambah Bot / Sesi Tmux",
                    color = GrowtopiaGoldTrim,
                    fontSize = 18.sp
                )
                ProjectDirectoryPickerSection(
                    directories = availableDirectories,
                    selectedWorkdir = workdir,
                    isLoading = isLoadingProjectDirectories,
                    errorMessage = projectDirectoriesError,
                    isConnected = isConnected,
                    onSelectDirectory = { dir ->
                        workdir = dir.path
                        if (!hasManualSessionName) {
                            val autoName = ProjectDirectoryResolver.suggestSessionName(
                                directory = dir,
                                existingSessionNames = existingSessionNames,
                                allDirectories = availableDirectories
                            )
                            sessionName = autoName.ifEmpty { suggestedName }
                        }
                    },
                    onRefresh = onRefreshProjectDirectories,
                    onCreateFolderClick = if (onCreateDirectory != null) {
                        {
                            newFolderDraft = ""
                            onClearCreateDirectoryError()
                            showCreateFolderModal = true
                        }
                    } else {
                        null
                    },
                    title = "Session mau ditambahkan di direktori mana?"
                )
                OutlinedTextField(
                    value = workdir,
                    onValueChange = { workdir = it },
                    label = { Text("Path Direktori Kerja (auto / manual)") },
                    isError = !workdirValid,
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = RoxTextPrimary,
                        unfocusedTextColor = RoxTextPrimary,
                        focusedBorderColor = GrowtopiaGoldBorder,
                        unfocusedBorderColor = GrowtopiaPanelHighlight
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = sessionName,
                    onValueChange = {
                        hasManualSessionName = true
                        sessionName = it
                    },
                    label = { Text("Nama Sesi (huruf/angka/._-)") },
                    isError = !nameValid,
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = RoxTextPrimary,
                        unfocusedTextColor = RoxTextPrimary,
                        focusedBorderColor = GrowtopiaGoldBorder,
                        unfocusedBorderColor = GrowtopiaPanelHighlight
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Pilih Karakter & Varian",
                        color = GrowtopiaGoldBorder,
                        fontSize = 12.sp
                    )
                    GrowtopiaWoodButton(
                        onClick = {
                            val rolled = BotAppearanceRandomizer.pickRandomAppearance(
                                existingRoster = emptyList(),
                                previousSkin = selectedSkin
                            )
                            selectedSkin = rolled.skin
                            selectedVariant = rolled.paletteVariant
                        },
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        accessibilityLabel = "Acak karakter dan varian bot"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Acak",
                            color = GrowtopiaGoldTrim,
                            fontSize = 11.sp
                        )
                    }
                }
                SkinAndVariantPickerTiles(
                    selectedSkin = selectedSkin,
                    selectedVariant = selectedVariant,
                    onSkinSelected = { selectedSkin = it },
                    onVariantSelected = { selectedVariant = it }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        accessibilityLabel = "Batal membuat sesi"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 13.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onCreateSession(sessionName, workdir, selectedSkin, selectedVariant)
                        },
                        enabled = nameValid && workdirValid,
                        containerColor = GrowtopiaAmberAction,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaCrimsonDark,
                        accessibilityLabel = "Buat dan tempatkan agen baru"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Buat & Tempatkan", fontSize = 13.sp)
                    }
                }
            }
        }
    }

    if (showCreateFolderModal && onCreateDirectory != null) {
        val homeReal = availableDirectories.firstOrNull { it.environmentTag == ProjectEnvironmentTag.HOME }?.path
        val cleanSelected = workdir.trim()
        val effectiveParent = when {
            cleanSelected.isEmpty() || cleanSelected == "~" || cleanSelected.startsWith("~/") ->
                cleanSelected.ifEmpty { "~" }
            !homeReal.isNullOrBlank() &&
                (cleanSelected == homeReal || cleanSelected.startsWith("$homeReal/")) -> cleanSelected
            else -> "~"
        }
        val parentLabel = if (!homeReal.isNullOrBlank() && effectiveParent.startsWith("$homeReal/")) {
            "~/${effectiveParent.removePrefix("$homeReal/")}"
        } else if (effectiveParent == homeReal) {
            "~"
        } else {
            effectiveParent
        }
        CreateHomeFolderDialog(
            parentDisplayPath = parentLabel,
            folderNameDraft = newFolderDraft,
            isCreating = isCreatingDirectory,
            errorMessage = createDirectoryError,
            onDraftChanged = {
                newFolderDraft = it
                onClearCreateDirectoryError()
            },
            onConfirm = {
                onCreateDirectory(effectiveParent, newFolderDraft) { createdPath ->
                    showCreateFolderModal = false
                    newFolderDraft = ""
                    workdir = createdPath
                    if (!hasManualSessionName) {
                        val createdEntry = ProjectDirectoryResolver.buildEntry(
                            rawPath = createdPath,
                            homeDir = homeReal.orEmpty()
                        )
                        val autoName = ProjectDirectoryResolver.suggestSessionName(
                            directory = createdEntry,
                            existingSessionNames = existingSessionNames,
                            allDirectories = availableDirectories + createdEntry
                        )
                        if (autoName.isNotEmpty()) {
                            sessionName = autoName
                        }
                    }
                }
            },
            onDismiss = {
                showCreateFolderModal = false
                onClearCreateDirectoryError()
            }
        )
    }
}

/**
 * Komponen pemilih direktori proyek terdeteksi otomatis bergaya Growtopia dengan pengelompokan
 * lencana lingkungan (`PROD`, `LOCAL`, `HOME`, `AKTIF`), penanda stack, pencarian cepat, dan tombol pindai ulang.
 */
@Composable
fun ProjectDirectoryPickerSection(
    directories: List<ProjectDirectory>,
    selectedWorkdir: String,
    isLoading: Boolean,
    errorMessage: String?,
    isConnected: Boolean,
    onSelectDirectory: (ProjectDirectory) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Session mau ditambahkan di direktori mana?",
    compactMode: Boolean = false,
    onCreateFolderClick: (() -> Unit)? = null
) {
    var filterQuery by remember { mutableStateOf("") }
    val resolvedDirectories = remember(directories) {
        ProjectDirectoryResolver.mergeWithFallback(directories)
    }
    val filteredDirectories = remember(resolvedDirectories, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) {
            resolvedDirectories
        } else {
            resolvedDirectories.filter { dir ->
                dir.displayName.lowercase().contains(q) ||
                    dir.displayPath.lowercase().contains(q) ||
                    dir.path.lowercase().contains(q) ||
                    dir.environmentTag.name.lowercase().contains(q) ||
                    dir.markers.any { it.lowercase().contains(q) }
            }
        }
    }
    val listScrollState = rememberScrollState()
    val useInnerScroll = compactMode || filteredDirectories.size > 5

    GrowtopiaFramePanel(
        modifier = modifier.fillMaxWidth(),
        containerColor = GrowtopiaOutline,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = GrowtopiaPanelHighlight,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GrowtopiaOutlinedPixelText(
                    text = title,
                    color = GrowtopiaGoldBorder,
                    fontSize = 12.sp,
                    maxLines = 2,
                    modifier = Modifier.weight(1f)
                )
                if (onCreateFolderClick != null) {
                    GrowtopiaWoodButton(
                        onClick = onCreateFolderClick,
                        enabled = isConnected && !isLoading,
                        containerColor = GrowtopiaAmberAction,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaCrimsonDark,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        accessibilityLabel = "Buat folder baru di \$HOME"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "+Folder",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                }
                GrowtopiaWoodButton(
                    onClick = onRefresh,
                    enabled = isConnected && !isLoading,
                    containerColor = GrowtopiaTealDark,
                    topHighlightColor = GrowtopiaTealTrim,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    accessibilityLabel = "Pindai ulang folder proyek di server"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = if (isLoading) "Scan..." else "Scan",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp
                    )
                }
            }

            if (!isConnected) {
                Text(
                    text = "SSH belum terhubung, menampilkan direktori bawaan/tersimpan. Hubungkan SSH untuk auto-detect folder project.",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            } else if (isLoading && directories.isEmpty()) {
                Text(
                    text = "Mendeteksi folder project di server...",
                    color = GrowtopiaGoldTrim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }

            if (errorMessage != null) {
                Text(
                    text = "Pindai direktori gagal: $errorMessage (ketik path manual di bawah)",
                    color = RoxStatusApproval,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }

            if (!compactMode && resolvedDirectories.size > 6) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 42.dp)
                        .background(GrowtopiaPanelBg)
                        .border(1.dp, GrowtopiaPanelHighlight)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (filterQuery.isEmpty()) {
                        Text(
                            text = "Cari folder project (mis. anelinda, yggdrasil)...",
                            color = RoxTextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = GrowtopiaBubbleWhite,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        ),
                        cursorBrush = SolidColor(GrowtopiaEmeraldOnline),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (filteredDirectories.isEmpty()) {
                Text(
                    text = "Tidak ada folder cocok dengan \"$filterQuery\".",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            } else {
                Column(
                    modifier = if (useInnerScroll) {
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = if (compactMode) 168.dp else 232.dp)
                            .verticalScroll(listScrollState)
                    } else {
                        Modifier.fillMaxWidth()
                    },
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (i in filteredDirectories.indices) {
                        val dir = filteredDirectories[i]
                        val cleanSelected = selectedWorkdir.trim().let {
                            if (it.length > 1) it.trimEnd('/') else it
                        }
                        val isSelected = cleanSelected == dir.path ||
                            (dir.environmentTag == ProjectEnvironmentTag.HOME && cleanSelected == "~")
                        ProjectDirectoryCard(
                            directory = dir,
                            isSelected = isSelected,
                            onClick = { onSelectDirectory(dir) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectDirectoryCard(
    directory: ProjectDirectory,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val borderColor = when {
        isSelected -> GrowtopiaGoldBorder
        isFocused -> GrowtopiaGoldTrim
        else -> GrowtopiaPanelHighlight
    }
    val containerColor = if (isSelected) Color(0xFF362552) else GrowtopiaSlotBg
    val stackSummary = directory.markers
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" • ")
        ?.let { " • $it" }
        .orEmpty()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .background(containerColor)
            .border(if (isSelected) 1.5.dp else 1.dp, borderColor)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Direktori ${directory.displayName}, ${directory.environmentTag.name}, path ${directory.displayPath}"
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            GrowtopiaOutlinedPixelText(
                text = if (isSelected) "> ${directory.displayName}" else directory.displayName,
                color = if (isSelected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                fontSize = 13.sp,
                maxLines = 1
            )
            Text(
                text = "${directory.displayPath}$stackSummary",
                color = if (isSelected) GrowtopiaGoldBorder else RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (directory.isActiveTmuxWorkdir && directory.environmentTag != ProjectEnvironmentTag.ACTIVE) {
                ProjectEnvironmentPill(
                    label = "* AKTIF",
                    accentColor = GrowtopiaSapphireLight,
                    bgColor = Color(0xFF14243D)
                )
            }
            val (badgeLabel, badgeAccent, badgeBg) = when (directory.environmentTag) {
                ProjectEnvironmentTag.PROD -> Triple("! PROD", GrowtopiaAmberAction, Color(0xFF381220))
                ProjectEnvironmentTag.LOCAL -> Triple("> LOCAL", GrowtopiaEmeraldOnline, Color(0xFF152D2B))
                ProjectEnvironmentTag.HOME -> Triple("~ HOME", GrowtopiaGoldTrim, GrowtopiaPanelBg)
                ProjectEnvironmentTag.ACTIVE -> Triple("* AKTIF", GrowtopiaSapphireLight, Color(0xFF14243D))
                ProjectEnvironmentTag.SERVER -> Triple("# SRV", GrowtopiaGoldBorder, GrowtopiaPanelBg)
            }
            ProjectEnvironmentPill(
                label = badgeLabel,
                accentColor = badgeAccent,
                bgColor = badgeBg
            )
        }
    }
}

@Composable
private fun ProjectEnvironmentPill(
    label: String,
    accentColor: Color,
    bgColor: Color
) {
    Box(
        modifier = Modifier
            .background(bgColor)
            .border(1.dp, accentColor)
            .padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = accentColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            maxLines = 1
        )
    }
}

/**
 * Dialog Ransel / Grid Inventaris Growtopia (`2–3` kolom) untuk menelusuri seluruh agen,
 * memutar skin/palet, mengatur visibilitas di aula, menghidupkan sesi hilang, dan opsi aksesibilitas.
 */
@Composable
fun AgentRosterDialog(
    entries: List<AgentRosterEntry>,
    reduceFlashing: Boolean,
    reduceCameraShake: Boolean,
    onToggleReduceFlashing: () -> Unit,
    onToggleReduceCameraShake: () -> Unit,
    onDismiss: () -> Unit,
    onOpenTerminal: (String) -> Unit,
    onCreateNewClicked: () -> Unit,
    onReviveMissing: (String) -> Unit,
    onRemoveEntry: (String) -> Unit,
    onChangeAppearance: (sessionName: String, skin: CharacterSkin?, variant: PaletteVariant?, visible: Boolean?) -> Unit,
    characterIcons: Map<CharacterSkin, ImageBitmap> = emptyMap(),
    onDeleteAgent: (String) -> Unit = onRemoveEntry,
    hdShaderLevel: HdShaderLevel = HdShaderLevel.DEFAULT,
    effectiveHdShaderLevel: HdShaderLevel = hdShaderLevel,
    powerDowngradeReason: PowerDowngradeReason? = null,
    onCycleHdShaderLevel: () -> Unit = {},
    weatherOverrideMode: WeatherOverrideMode = WeatherOverrideMode.DEFAULT,
    cinematicPostFxEnabled: Boolean = true,
    onCycleWeatherOverrideMode: () -> Unit = {},
    onToggleCinematicPostFx: () -> Unit = {},
    seasonOverrideMode: SeasonOverrideMode = SeasonOverrideMode.DEFAULT,
    activeSeason: WorldSeason = WorldSeason.DEFAULT,
    seasonRemainingDays: Int = 7,
    onCycleSeasonOverrideMode: () -> Unit = {}
) {
    val configuration = LocalConfiguration.current
    val columnCount = GrowtopiaHudLogic.computeResponsiveRosterColumns(configuration.screenWidthDp)
    var selectedSessionName by remember { mutableStateOf(entries.firstOrNull()?.sessionName) }
    val selectedEntry = remember(entries, selectedSessionName) {
        entries.firstOrNull { it.sessionName == selectedSessionName } ?: entries.firstOrNull()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val panelSfx = rememberPanelSfxHandle()
        val playSfx = LocalRoxSfx.current
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .widthIn(max = 540.dp)
                .heightIn(max = 600.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaWoodLight,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "RANSEL AGEN (${entries.size})",
                        color = GrowtopiaGoldTrim,
                        fontSize = 18.sp,
                        modifier = Modifier.weight(1f)
                    )
                    GrowtopiaWoodButton(
                        onClick = {
                            panelSfx.suppressNextClose = true
                            onDismiss()
                            onCreateNewClicked()
                        },
                        containerColor = GrowtopiaAmberAction,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaCrimsonDark,
                        accessibilityLabel = "Tambah agen baru"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "+ Agen", fontSize = 13.sp)
                    }
                }

                if (entries.isEmpty()) {
                    GrowtopiaFramePanel(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = GrowtopiaSlotBg,
                        bevelColor = GrowtopiaPanelBevel,
                        highlightColor = GrowtopiaPanelHighlight,
                        rivetColor = null,
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Ransel masih kosong. Hubungkan SSH atau ketuk '+ Agen' untuk menempatkan bot baru.",
                                color = RoxTextSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            )
                            GrowtopiaWoodButton(
                                onClick = {
                                    panelSfx.suppressNextClose = true
                                    onDismiss()
                                    onCreateNewClicked()
                                },
                                containerColor = GrowtopiaAmberAction,
                                topHighlightColor = GrowtopiaGoldBorder,
                                bottomShadowColor = GrowtopiaCrimsonDark,
                                modifier = Modifier.fillMaxWidth(),
                                accessibilityLabel = "Buat agen pertama"
                            ) {
                                GrowtopiaOutlinedPixelText(text = "+ Buat Agen Pertama", fontSize = 13.sp)
                            }
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columnCount),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                    ) {
                        items(items = entries, key = { it.sessionName }) { entry ->
                            val isSelected = selectedEntry?.sessionName == entry.sessionName
                            BackpackInventorySlotCard(
                                entry = entry,
                                iconBitmap = characterIcons[entry.assignedSkin],
                                isSelected = isSelected,
                                onClick = {
                                    if (isSelected) {
                                        val nextSkin = GrowtopiaHudLogic.nextSkinInCycle(entry.assignedSkin)
                                        onChangeAppearance(entry.sessionName, nextSkin, null, null)
                                    } else {
                                        selectedSessionName = entry.sessionName
                                    }
                                }
                            )
                        }
                        item(key = "__create_slot__") {
                            CreateSlotTile(
                                onClick = {
                                    panelSfx.suppressNextClose = true
                                    onDismiss()
                                    onCreateNewClicked()
                                }
                            )
                        }
                    }

                    if (selectedEntry != null) {
                        SelectedRosterInspectorPanel(
                            entry = selectedEntry,
                            onCycleSkin = {
                                val nextSkin = GrowtopiaHudLogic.nextSkinInCycle(selectedEntry.assignedSkin)
                                onChangeAppearance(selectedEntry.sessionName, nextSkin, null, null)
                            },
                            onCyclePalette = {
                                val variants = PaletteVariant.entries
                                val nextVar = variants[(variants.indexOf(selectedEntry.paletteVariant) + 1) % variants.size]
                                onChangeAppearance(selectedEntry.sessionName, null, nextVar, null)
                            },
                            onToggleVisibility = {
                                onChangeAppearance(
                                    selectedEntry.sessionName,
                                    null,
                                    null,
                                    !selectedEntry.isVisibleInRoom
                                )
                            },
                            onOpenTerminal = {
                                panelSfx.suppressNextClose = true
                                onDismiss()
                                onOpenTerminal(selectedEntry.sessionName)
                            },
                            onReviveMissing = { onReviveMissing(selectedEntry.sessionName) },
                            onRemoveEntry = { onRemoveEntry(selectedEntry.sessionName) },
                            onDeleteAgent = { onDeleteAgent(selectedEntry.sessionName) }
                        )
                    }
                }

                HorizontalDivider(color = GrowtopiaWoodDark)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GrowtopiaWoodButton(
                        onClick = {
                            playSfx(if (!reduceFlashing) SfxId.TOGGLE_ON else SfxId.TOGGLE_OFF)
                            onToggleReduceFlashing()
                        },
                        containerColor = if (reduceFlashing) GrowtopiaWoodMid else GrowtopiaPanelBevel,
                        topHighlightColor = if (reduceFlashing) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = if (reduceFlashing) GrowtopiaGoldBorder else null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Ubah mode pengurangan kedipan"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (reduceFlashing) "Kedipan: Redup" else "Kedipan: Penuh",
                            color = if (reduceFlashing) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = {
                            playSfx(if (!reduceCameraShake) SfxId.TOGGLE_ON else SfxId.TOGGLE_OFF)
                            onToggleReduceCameraShake()
                        },
                        containerColor = if (reduceCameraShake) GrowtopiaWoodMid else GrowtopiaPanelBevel,
                        topHighlightColor = if (reduceCameraShake) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = if (reduceCameraShake) GrowtopiaGoldBorder else null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Ubah mode getaran kamera"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (reduceCameraShake) "Getaran: Mati" else "Getaran: Aktif",
                            color = if (reduceCameraShake) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                    val shaderNext = hdShaderLevel.next()
                    val isShaderActive = hdShaderLevel != HdShaderLevel.OFF
                    GrowtopiaWoodButton(
                        onClick = {
                            playSfx(if (shaderNext == HdShaderLevel.OFF) SfxId.TOGGLE_OFF else SfxId.TOGGLE_ON)
                            onCycleHdShaderLevel()
                        },
                        containerColor = when (hdShaderLevel) {
                            HdShaderLevel.OFF -> GrowtopiaPanelBevel
                            HdShaderLevel.BALANCED -> GrowtopiaWoodMid
                            HdShaderLevel.ULTRA -> GrowtopiaArcanaPurple
                            HdShaderLevel.EXTREME -> GrowtopiaAmberAction
                            HdShaderLevel.MAX -> GrowtopiaCrimsonDark
                        },
                        topHighlightColor = if (isShaderActive) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = if (isShaderActive) GrowtopiaGoldBorder else null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Ubah tingkat HD Shader, saat ini ${hdShaderLevel.displayLabel}"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Shader: ${hdShaderLevel.displayLabel}",
                            color = if (isShaderActive) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                    // Tombol Musim tersedia di semua tingkat grafik (Off/Balanced/Ultra/Max).
                    val rosterSeasonText = if (seasonOverrideMode == SeasonOverrideMode.AUTO) {
                        "Musim: ${activeSeason.displayLabel} (${seasonRemainingDays}h)"
                    } else {
                        "Musim: ${activeSeason.displayLabel}"
                    }
                    GrowtopiaWoodButton(
                        onClick = {
                            playSfx(SfxId.TOGGLE_ON)
                            onCycleSeasonOverrideMode()
                        },
                        containerColor = when (activeSeason) {
                            WorldSeason.SPRING -> GrowtopiaEmeraldDeep
                            WorldSeason.SUMMER -> GrowtopiaAmberAction
                            WorldSeason.AUTUMN -> GrowtopiaWoodMid
                            WorldSeason.WINTER -> GrowtopiaSapphire
                        },
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = GrowtopiaGoldBorder,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Ubah mode musim, saat ini $rosterSeasonText"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = rosterSeasonText,
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                    if (hdShaderLevel.isUltraOrHigher || activeSeason == WorldSeason.WINTER) {
                        val weatherLabel = if (
                            activeSeason == WorldSeason.WINTER &&
                            weatherOverrideMode == WeatherOverrideMode.RAIN
                        ) {
                            "Badai"
                        } else {
                            weatherOverrideMode.displayLabel
                        }
                        GrowtopiaWoodButton(
                            onClick = {
                                playSfx(SfxId.TOGGLE_ON)
                                onCycleWeatherOverrideMode()
                            },
                            containerColor = GrowtopiaTealDark,
                            topHighlightColor = GrowtopiaGoldBorder,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = GrowtopiaGoldBorder,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            accessibilityLabel = "Ubah mode cuaca, saat ini $weatherLabel"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Cuaca: $weatherLabel",
                                color = GrowtopiaBubbleWhite,
                                fontSize = 12.sp
                            )
                        }
                    }
                    if (hdShaderLevel.isExtremeOrMax) {
                        val postFxEffective = cinematicPostFxEnabled && !reduceFlashing
                        GrowtopiaWoodButton(
                            onClick = {
                                playSfx(if (!cinematicPostFxEnabled) SfxId.TOGGLE_ON else SfxId.TOGGLE_OFF)
                                onToggleCinematicPostFx()
                            },
                            containerColor = if (postFxEffective) GrowtopiaWoodMid else GrowtopiaPanelBevel,
                            topHighlightColor = if (postFxEffective) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                            bottomShadowColor = GrowtopiaPanelBg,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            accessibilityLabel = "Ubah Post-FX sinematik"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = if (postFxEffective) "Post-FX: On" else "Post-FX: Off",
                                color = if (postFxEffective) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
                val needsAndroid13Note = hdShaderLevel.isUltraOrHigher &&
                    Build.VERSION.SDK_INT < HdShaderFeatureResolver.AGSL_MIN_API_LEVEL
                val activeDowngradeReason = powerDowngradeReason?.takeIf {
                    effectiveHdShaderLevel != hdShaderLevel
                }
                if (needsAndroid13Note || activeDowngradeReason != null) {
                    val captionText = buildString {
                        if (activeDowngradeReason != null) {
                            append("Shader aktif: ${effectiveHdShaderLevel.displayLabel} (${activeDowngradeReason.shortLabel})")
                        }
                        if (needsAndroid13Note) {
                            if (isNotEmpty()) append(" • ")
                            append(
                                if (hdShaderLevel.isExtremeOrMax) {
                                    "Distorsi UV, HDR bloom & normal map butuh Android 13+"
                                } else {
                                    "Shimmer & rim-light butuh Android 13+"
                                }
                            )
                        }
                    }
                    Text(
                        text = captionText,
                        color = GrowtopiaGoldTrim,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        accessibilityLabel = "Tutup ransel agen"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Tutup", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

/**
 * Dialog verifikasi Trust-On-First-Use (TOFU) dan peringatan perubahan kunci host (potensi MITM) di layar Dunia.
 */
@Composable
fun WorldHostKeyDialogs(
    pendingPin: HostKeyPin?,
    mismatchInfo: HostKeyMismatchInfo?,
    onTrustPin: (HostKeyPin) -> Unit,
    onResetMismatchPin: (host: String, port: Int) -> Unit,
    onDismiss: () -> Unit
) {
    if (pendingPin != null) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            PanelSfxEffect()
            GrowtopiaFramePanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .widthIn(max = 460.dp),
                containerColor = GrowtopiaPanelBg,
                bevelColor = GrowtopiaWoodMid,
                highlightColor = GrowtopiaGoldBorder,
                borderColor = GrowtopiaOutline,
                rivetColor = GrowtopiaGoldBorder,
                accentRimColor = GrowtopiaGoldBorder,
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GrowtopiaOutlinedPixelText(
                        text = "Verifikasi Kunci Host SSH (TOFU)",
                        color = GrowtopiaGoldTrim,
                        fontSize = 16.sp,
                        maxLines = 2
                    )
                    Text(
                        text = "Host: ${pendingPin.host}:${pendingPin.port}\nAlgoritma: ${pendingPin.algorithm}\nSHA-256: ${pendingPin.sha256Fingerprint}",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        GrowtopiaWoodButton(
                            onClick = onDismiss,
                            containerColor = GrowtopiaPanelBevel,
                            topHighlightColor = GrowtopiaPanelHighlight,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = null,
                            accessibilityLabel = "Tolak kunci host"
                        ) {
                            GrowtopiaOutlinedPixelText(text = "Tolak", fontSize = 13.sp)
                        }
                        GrowtopiaWoodButton(
                            onClick = { onTrustPin(pendingPin) },
                            containerColor = GrowtopiaEmeraldDeep,
                            topHighlightColor = GrowtopiaEmeraldOnline,
                            bottomShadowColor = GrowtopiaTealDark,
                            accessibilityLabel = "Percayai dan sambung"
                        ) {
                            GrowtopiaOutlinedPixelText(text = "Percayai & Sambung", fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    } else if (mismatchInfo != null) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            PanelSfxEffect()
            GrowtopiaFramePanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .widthIn(max = 460.dp),
                containerColor = GrowtopiaPanelBg,
                bevelColor = GrowtopiaCrimsonDark,
                highlightColor = GrowtopiaCrimson,
                borderColor = GrowtopiaOutline,
                rivetColor = GrowtopiaGoldBorder,
                accentRimColor = RoxStatusError,
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GrowtopiaOutlinedPixelText(
                        text = "PERINGATAN: Kunci Host Berubah!",
                        color = GrowtopiaCrimson,
                        fontSize = 16.sp,
                        maxLines = 2
                    )
                    Text(
                        text = "Host: ${mismatchInfo.host}:${mismatchInfo.port}\nPin tersimpan: ${mismatchInfo.expectedFingerprint}\nKunci baru (${mismatchInfo.actualAlgorithm}): ${mismatchInfo.actualFingerprint}\n\nPotensi serangan MITM atau server dipasang ulang.",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        GrowtopiaWoodButton(
                            onClick = onDismiss,
                            containerColor = GrowtopiaPanelBevel,
                            topHighlightColor = GrowtopiaPanelHighlight,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = null,
                            accessibilityLabel = "Putuskan koneksi"
                        ) {
                            GrowtopiaOutlinedPixelText(text = "Putuskan", fontSize = 13.sp)
                        }
                        GrowtopiaWoodButton(
                            onClick = { onResetMismatchPin(mismatchInfo.host, mismatchInfo.port) },
                            containerColor = GrowtopiaCrimsonDark,
                            topHighlightColor = GrowtopiaCrimson,
                            bottomShadowColor = GrowtopiaOutline,
                            rivetColor = null,
                            accessibilityLabel = "Reset pin kunci host"
                        ) {
                            GrowtopiaOutlinedPixelText(text = "Reset Pin", fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickReplyActionTileRow(
    enabled: Boolean,
    onSendYes: () -> Unit,
    onSendNo: () -> Unit,
    onSendEnter: () -> Unit,
    onSendCtrlC: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GrowtopiaWoodButton(
            onClick = onSendYes,
            enabled = enabled,
            containerColor = GrowtopiaEmeraldDeep,
            topHighlightColor = GrowtopiaEmeraldOnline,
            bottomShadowColor = GrowtopiaTealDark,
            rivetColor = null,
            modifier = Modifier.defaultMinSize(minWidth = 60.dp, minHeight = 48.dp),
            accessibilityLabel = "Kirim jawaban Yes (y)"
        ) {
            GrowtopiaOutlinedPixelText(text = "Y", color = GrowtopiaBubbleWhite, fontSize = 14.sp)
        }
        GrowtopiaWoodButton(
            onClick = onSendNo,
            enabled = enabled,
            containerColor = GrowtopiaAmberAction,
            topHighlightColor = GrowtopiaGoldBorder,
            bottomShadowColor = GrowtopiaWoodDark,
            rivetColor = null,
            modifier = Modifier.defaultMinSize(minWidth = 60.dp, minHeight = 48.dp),
            accessibilityLabel = "Kirim jawaban No (n)"
        ) {
            GrowtopiaOutlinedPixelText(text = "N", color = GrowtopiaBubbleWhite, fontSize = 14.sp)
        }
        GrowtopiaWoodButton(
            onClick = onSendEnter,
            enabled = enabled,
            containerColor = GrowtopiaSapphire,
            topHighlightColor = GrowtopiaSapphireLight,
            bottomShadowColor = GrowtopiaPanelBg,
            rivetColor = null,
            modifier = Modifier.defaultMinSize(minWidth = 72.dp, minHeight = 48.dp),
            accessibilityLabel = "Kirim tombol Enter"
        ) {
            GrowtopiaOutlinedPixelText(text = "Enter", color = GrowtopiaBubbleWhite, fontSize = 13.sp)
        }
        GrowtopiaWoodButton(
            onClick = onSendCtrlC,
            enabled = enabled,
            containerColor = GrowtopiaCrimsonDark,
            topHighlightColor = GrowtopiaCrimson,
            bottomShadowColor = GrowtopiaOutline,
            rivetColor = null,
            modifier = Modifier.defaultMinSize(minWidth = 76.dp, minHeight = 48.dp),
            accessibilityLabel = "Kirim sinyal interupsi Ctrl+C"
        ) {
            GrowtopiaOutlinedPixelText(text = "Ctrl+C", color = GrowtopiaBubbleWhite, fontSize = 13.sp)
        }
    }
}

@Composable
private fun GrowtopiaCommandInputRow(
    placeholder: String,
    draftText: String,
    isSending: Boolean,
    onDraftChanged: (String) -> Unit,
    onSend: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .background(GrowtopiaOutline)
                .border(1.5.dp, GrowtopiaPanelHighlight)
                .padding(horizontal = 10.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (draftText.isEmpty()) {
                Text(
                    text = placeholder,
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = draftText,
                onValueChange = onDraftChanged,
                singleLine = true,
                enabled = !isSending,
                textStyle = TextStyle(
                    color = GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp
                ),
                cursorBrush = SolidColor(GrowtopiaEmeraldOnline),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (draftText.isNotBlank() && !isSending) {
                            onSend()
                        }
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
        GrowtopiaWoodButton(
            onClick = {
                if (draftText.isNotBlank()) {
                    onSend()
                }
            },
            enabled = !isSending && draftText.isNotBlank(),
            containerColor = GrowtopiaAmberAction,
            topHighlightColor = GrowtopiaGoldBorder,
            bottomShadowColor = GrowtopiaCrimsonDark,
            rivetColor = GrowtopiaGoldTrim,
            modifier = Modifier.defaultMinSize(minWidth = 76.dp, minHeight = 48.dp),
            accessibilityLabel = "Kirim perintah ke sesi"
        ) {
            GrowtopiaOutlinedPixelText(
                text = if (isSending) "..." else "Kirim",
                color = GrowtopiaBubbleWhite,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun SkinAndVariantPickerTiles(
    selectedSkin: CharacterSkin,
    selectedVariant: PaletteVariant,
    onSkinSelected: (CharacterSkin) -> Unit,
    onVariantSelected: (PaletteVariant) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (skin in CharacterSkin.entries) {
                val active = skin == selectedSkin
                val meta = GrowtopiaHudLogic.describeSkin(skin)
                GrowtopiaWoodButton(
                    onClick = { onSkinSelected(skin) },
                    containerColor = if (active) GrowtopiaWoodMid else GrowtopiaSlotBg,
                    topHighlightColor = if (active) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                    bottomShadowColor = if (active) GrowtopiaWoodDark else GrowtopiaPanelBg,
                    rivetColor = if (active) GrowtopiaGoldBorder else null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    accessibilityLabel = "Skin ${meta.displayName}"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = meta.displayName,
                        color = if (active) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                        fontSize = 12.sp
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (variant in PaletteVariant.entries) {
                val active = variant == selectedVariant
                val label = GrowtopiaHudLogic.describePaletteVariant(variant)
                GrowtopiaWoodButton(
                    onClick = { onVariantSelected(variant) },
                    containerColor = if (active) GrowtopiaTealDark else GrowtopiaSlotBg,
                    topHighlightColor = if (active) GrowtopiaTealTrim else GrowtopiaPanelHighlight,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = if (active) GrowtopiaEmeraldOnline else null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    accessibilityLabel = "Palet $label"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = label,
                        color = if (active) GrowtopiaEmeraldOnline else GrowtopiaBubbleWhite,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun BackpackInventorySlotCard(
    entry: AgentRosterEntry,
    iconBitmap: ImageBitmap?,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val skinMeta = GrowtopiaHudLogic.describeSkin(entry.assignedSkin)
    val statusBadge = when {
        entry.isSessionMissing -> "HILANG"
        entry.isVisibleInRoom -> "DI AULA"
        else -> "SEMBUNYI"
    }
    val badgeColor = when {
        entry.isSessionMissing -> RoxStatusApproval
        entry.isVisibleInRoom -> GrowtopiaEmeraldOnline
        else -> RoxTextSecondary
    }
    val rimColor = when {
        isFocused -> GrowtopiaGoldTrim
        isSelected -> GrowtopiaGoldBorder
        entry.isSessionMissing -> RoxStatusApproval
        else -> null
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minWidth = 88.dp, minHeight = 108.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "${entry.sessionName}, skin ${skinMeta.displayName}, status $statusBadge"
            }
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier.fillMaxWidth(),
            containerColor = if (isSelected) Color(0xFF362552) else GrowtopiaSlotBg,
            bevelColor = if (isSelected) GrowtopiaWoodMid else GrowtopiaPanelBevel,
            highlightColor = if (isSelected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
            borderColor = GrowtopiaOutline,
            rivetColor = if (isSelected) GrowtopiaGoldBorder else null,
            accentRimColor = rimColor,
            contentPadding = PaddingValues(8.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (iconBitmap != null) {
                    Image(
                        bitmap = iconBitmap,
                        contentDescription = null,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.size(44.dp)
                    )
                } else {
                    CharacterPixelEmblem(
                        skin = entry.assignedSkin,
                        variant = entry.paletteVariant,
                        modifier = Modifier.size(44.dp)
                    )
                }
                GrowtopiaOutlinedPixelText(
                    text = entry.sessionName,
                    color = if (entry.isSessionMissing) RoxStatusApproval else GrowtopiaBubbleWhite,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "${skinMeta.shortName} • $statusBadge",
                    color = badgeColor,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun CreateSlotTile(onClick: () -> Unit) {
    var isFocused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minWidth = 88.dp, minHeight = 108.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Tambah sesi agen baru" }
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 108.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            accentRimColor = if (isFocused) GrowtopiaGoldTrim else null,
            contentPadding = PaddingValues(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "+",
                    color = GrowtopiaGoldBorder,
                    fontSize = 24.sp
                )
                GrowtopiaOutlinedPixelText(
                    text = "Agen Baru",
                    color = GrowtopiaGoldTrim,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun SelectedRosterInspectorPanel(
    entry: AgentRosterEntry,
    onCycleSkin: () -> Unit,
    onCyclePalette: () -> Unit,
    onToggleVisibility: () -> Unit,
    onOpenTerminal: () -> Unit,
    onReviveMissing: () -> Unit,
    onRemoveEntry: () -> Unit,
    onDeleteAgent: () -> Unit
) {
    val skinMeta = GrowtopiaHudLogic.describeSkin(entry.assignedSkin)
    val paletteLabel = GrowtopiaHudLogic.describePaletteVariant(entry.paletteVariant)
    var confirmDelete by remember(entry.sessionName) { mutableStateOf(false) }

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = GrowtopiaSlotBg,
        bevelColor = GrowtopiaWoodDark,
        highlightColor = GrowtopiaWoodLight,
        borderColor = GrowtopiaOutline,
        rivetColor = GrowtopiaGoldBorder,
        contentPadding = PaddingValues(10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Slot: ${entry.sessionName}",
                    color = GrowtopiaGoldTrim,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${skinMeta.displayName} • $paletteLabel",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GrowtopiaWoodButton(
                    onClick = onCycleSkin,
                    containerColor = GrowtopiaWoodMid,
                    topHighlightColor = GrowtopiaWoodLight,
                    bottomShadowColor = GrowtopiaWoodDark,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    accessibilityLabel = "Ganti skin ${entry.sessionName}"
                ) {
                    GrowtopiaOutlinedPixelText(text = "Skin: ${skinMeta.shortName}", fontSize = 12.sp)
                }
                GrowtopiaWoodButton(
                    onClick = onCyclePalette,
                    containerColor = GrowtopiaArcanaPurple.copy(alpha = 0.72f),
                    topHighlightColor = GrowtopiaArcanaPurple,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    accessibilityLabel = "Ganti palet ${entry.sessionName}"
                ) {
                    GrowtopiaOutlinedPixelText(text = "Palet", fontSize = 12.sp)
                }
                GrowtopiaWoodButton(
                    onClick = onToggleVisibility,
                    containerColor = if (entry.isVisibleInRoom) GrowtopiaTealDark else GrowtopiaPanelBevel,
                    topHighlightColor = if (entry.isVisibleInRoom) GrowtopiaTealTrim else GrowtopiaPanelHighlight,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    accessibilityLabel = "Tampilkan atau sembunyikan di aula"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = if (entry.isVisibleInRoom) "Di Aula" else "Sembunyi",
                        color = if (entry.isVisibleInRoom) GrowtopiaEmeraldOnline else GrowtopiaBubbleWhite,
                        fontSize = 12.sp
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (entry.isSessionMissing) {
                    GrowtopiaWoodButton(
                        onClick = onReviveMissing,
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Hidupkan ulang sesi ${entry.sessionName}"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Hidupkan", fontSize = 12.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = onRemoveEntry,
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Hapus ${entry.sessionName}"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Hapus", fontSize = 12.sp)
                    }
                } else if (confirmDelete) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Hapus & hentikan '${entry.sessionName}' di server?",
                            color = GrowtopiaBubbleWhite,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GrowtopiaWoodButton(
                                onClick = { confirmDelete = false },
                                containerColor = GrowtopiaPanelBevel,
                                topHighlightColor = GrowtopiaPanelHighlight,
                                bottomShadowColor = GrowtopiaPanelBg,
                                rivetColor = null,
                                modifier = Modifier.weight(1f),
                                accessibilityLabel = "Batal menghapus ${entry.sessionName}"
                            ) {
                                GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 12.sp)
                            }
                            GrowtopiaWoodButton(
                                onClick = {
                                    confirmDelete = false
                                    onDeleteAgent()
                                },
                                containerColor = GrowtopiaCrimsonDark,
                                topHighlightColor = GrowtopiaCrimson,
                                bottomShadowColor = GrowtopiaOutline,
                                rivetColor = null,
                                modifier = Modifier.weight(1f),
                                accessibilityLabel = "Konfirmasi hapus ${entry.sessionName}"
                            ) {
                                GrowtopiaOutlinedPixelText(text = "Ya, Hapus", fontSize = 12.sp)
                            }
                        }
                    }
                } else {
                    GrowtopiaWoodButton(
                        onClick = onOpenTerminal,
                        containerColor = GrowtopiaSapphire,
                        topHighlightColor = GrowtopiaSapphireLight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Buka terminal penuh ${entry.sessionName}"
                    ) {
                        PixelDoorGlyph(size = 14.dp)
                        GrowtopiaOutlinedPixelText(text = "Buka Terminal", fontSize = 13.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = { confirmDelete = true },
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        accessibilityLabel = "Hapus agen ${entry.sessionName}"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Hapus", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PixelDoorGlyph(size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val u = (this.size.minDimension / 6f).coerceAtLeast(1f)
        drawRect(GrowtopiaOutline, Offset(u, 0f), Size(4f * u, 6f * u))
        drawRect(GrowtopiaGoldBorder, Offset(u, 0f), Size(4f * u, u))
        drawRect(GrowtopiaGoldBorder, Offset(u, 0f), Size(u, 6f * u))
        drawRect(GrowtopiaGoldBorder, Offset(4f * u, 0f), Size(u, 6f * u))
        drawRect(GrowtopiaSlotBg, Offset(2f * u, u), Size(2f * u, 5f * u))
        drawRect(GrowtopiaAmberAction, Offset(3f * u, 3f * u), Size(u, u))
    }
}

@Composable
private fun PixelClipGlyph(size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val u = (this.size.minDimension / 6f).coerceAtLeast(1f)
        drawRect(GrowtopiaGoldBorder, Offset(2f * u, 0f), Size(2f * u, u))
        drawRect(GrowtopiaGoldBorder, Offset(u, u), Size(u, 4f * u))
        drawRect(GrowtopiaGoldBorder, Offset(4f * u, u), Size(u, 3f * u))
        drawRect(GrowtopiaGoldTrim, Offset(2f * u, 5f * u), Size(2f * u, u))
        drawRect(GrowtopiaBubbleWhite, Offset(2.5f * u, 2f * u), Size(u, 2f * u))
    }
}

@Composable
private fun CharacterPixelEmblem(
    skin: CharacterSkin,
    variant: PaletteVariant,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val u = (size.minDimension / 8f).coerceAtLeast(2f)
        val accentTint = when (variant) {
            PaletteVariant.DEFAULT -> null
            PaletteVariant.CYBER_ENVY -> GrowtopiaSapphireLight
            PaletteVariant.CRIMSON_WRATH -> GrowtopiaAmberAction
        }
        when (skin) {
            CharacterSkin.DEVIL -> {
                drawRect(GrowtopiaOutline, Offset(1f * u, 1f * u), Size(6f * u, 6f * u))
                drawRect(GrowtopiaCrimson, Offset(1f * u, 0f), Size(1.5f * u, 2f * u))
                drawRect(GrowtopiaCrimson, Offset(5.5f * u, 0f), Size(1.5f * u, 2f * u))
                drawRect(GrowtopiaGoldBorder, Offset(2.5f * u, 0.5f * u), Size(3f * u, u))
                drawRect(Color(0xFFC87958), Offset(2f * u, 2f * u), Size(4f * u, 3f * u))
                drawRect(GrowtopiaCrimson, Offset(2.5f * u, 3f * u), Size(u, u))
                drawRect(GrowtopiaBubbleWhite, Offset(4.5f * u, 3f * u), Size(u, u))
                drawRect(GrowtopiaPanelBg, Offset(2f * u, 5f * u), Size(4f * u, 2f * u))
            }
            CharacterSkin.ENGINEER -> {
                val shell = accentTint ?: GrowtopiaTealTrim
                drawRect(GrowtopiaOutline, Offset(1f * u, 1.5f * u), Size(6f * u, 5f * u))
                drawRect(GrowtopiaGoldBorder, Offset(3.5f * u, 0.5f * u), Size(2f * u, u))
                drawRect(shell, Offset(1.5f * u, 2f * u), Size(5f * u, 3.5f * u))
                drawRect(GrowtopiaTealDark, Offset(2f * u, 2.5f * u), Size(4f * u, 2.5f * u))
                drawRect(GrowtopiaEmeraldOnline, Offset(2.5f * u, 3.2f * u), Size(u, 0.8f * u))
                drawRect(GrowtopiaEmeraldOnline, Offset(4.5f * u, 3.2f * u), Size(u, 0.8f * u))
                drawRect(GrowtopiaPanelBevel, Offset(1.5f * u, 6f * u), Size(5f * u, u))
            }
            CharacterSkin.CYBORG -> {
                val shell = accentTint ?: GrowtopiaGoldBorder
                drawRect(GrowtopiaOutline, Offset(1f * u, 1.5f * u), Size(6f * u, 5f * u))
                drawRect(GrowtopiaCrimson, Offset(2f * u, 0.5f * u), Size(4f * u, u))
                drawRect(shell, Offset(1.5f * u, 2f * u), Size(5f * u, 3.5f * u))
                drawRect(GrowtopiaOutline, Offset(2f * u, 2.5f * u), Size(4f * u, 2.5f * u))
                drawRect(GrowtopiaGoldTrim, Offset(2.5f * u, 3f * u), Size(u, u))
                drawRect(GrowtopiaGoldTrim, Offset(4.5f * u, 3f * u), Size(u, u))
                drawRect(GrowtopiaEmeraldOnline, Offset(2.5f * u, 4.2f * u), Size(3f * u, 0.6f * u))
                drawRect(GrowtopiaWoodMid, Offset(1.5f * u, 6f * u), Size(5f * u, u))
            }
            CharacterSkin.COMMANDER -> {
                val shell = accentTint ?: GrowtopiaSapphireLight
                drawRect(GrowtopiaOutline, Offset(1f * u, 1.5f * u), Size(6f * u, 5f * u))
                drawRect(shell, Offset(1.5f * u, 2f * u), Size(5f * u, 3.5f * u))
                drawRect(GrowtopiaPanelBg, Offset(2f * u, 2.5f * u), Size(4f * u, 2.5f * u))
                drawRect(GrowtopiaSapphireLight, Offset(2.5f * u, 3.3f * u), Size(3f * u, 0.8f * u))
                drawRect(GrowtopiaGoldBorder, Offset(2f * u, 6f * u), Size(4f * u, u))
            }
            CharacterSkin.GLUTTONY -> {
                val shell = accentTint ?: GrowtopiaTealTrim
                drawRect(GrowtopiaOutline, Offset(1f * u, 1.5f * u), Size(6f * u, 5f * u))
                drawRect(shell, Offset(2.2f * u, 0.4f * u), Size(3.6f * u, 1.6f * u))
                drawRect(GrowtopiaGoldTrim, Offset(3.4f * u, 0.8f * u), Size(1.2f * u, 1.1f * u))
                drawRect(shell, Offset(1.5f * u, 2f * u), Size(5f * u, 3.8f * u))
                drawRect(GrowtopiaOutline, Offset(2f * u, 3.2f * u), Size(4f * u, 2.3f * u))
                drawRect(GrowtopiaBubbleWhite, Offset(2.3f * u, 3.2f * u), Size(0.8f * u, 0.7f * u))
                drawRect(GrowtopiaBubbleWhite, Offset(4.9f * u, 3.2f * u), Size(0.8f * u, 0.7f * u))
                drawRect(GrowtopiaAmberAction, Offset(2.5f * u, 3.9f * u), Size(3f * u, 1.3f * u))
                drawRect(GrowtopiaPanelBevel, Offset(1.5f * u, 6f * u), Size(5f * u, u))
            }
            CharacterSkin.WRATH -> {
                val shell = accentTint ?: GrowtopiaCrimson
                drawRect(GrowtopiaOutline, Offset(1f * u, 1.5f * u), Size(6f * u, 5f * u))
                drawRect(GrowtopiaBubbleWhite, Offset(1.4f * u, 0.2f * u), Size(u, 1.6f * u))
                drawRect(GrowtopiaBubbleWhite, Offset(5.6f * u, 0.2f * u), Size(u, 1.6f * u))
                drawRect(shell, Offset(1.5f * u, 2f * u), Size(5f * u, 3.8f * u))
                drawRect(GrowtopiaPanelBevel, Offset(2.4f * u, 3.3f * u), Size(3.2f * u, 2.2f * u))
                drawRect(GrowtopiaAmberAction, Offset(2.9f * u, 3.7f * u), Size(2.2f * u, 1.4f * u))
                drawRect(GrowtopiaGoldTrim, Offset(3.6f * u, 3.9f * u), Size(0.8f * u, u))
                drawRect(GrowtopiaPanelBevel, Offset(1.5f * u, 6f * u), Size(5f * u, u))
            }
            CharacterSkin.ENVY -> {
                val shell = accentTint ?: Color(0xFF499E3D)
                val toxicGlow = Color(0xFF9AE04B)
                drawRect(GrowtopiaOutline, Offset(1f * u, 1.5f * u), Size(6f * u, 5f * u))
                drawRect(toxicGlow, Offset(1.5f * u, 0.3f * u), Size(u, 1.2f * u))
                drawRect(toxicGlow, Offset(3.5f * u, 0.1f * u), Size(u, 1.4f * u))
                drawRect(toxicGlow, Offset(5.5f * u, 0.3f * u), Size(u, 1.2f * u))
                drawRect(shell, Offset(1.5f * u, 2f * u), Size(5f * u, 3.8f * u))
                drawRect(GrowtopiaGoldBorder, Offset(2.7f * u, 2.3f * u), Size(2.6f * u, 1.8f * u))
                drawRect(toxicGlow, Offset(3.1f * u, 2.7f * u), Size(1.8f * u, u))
                drawRect(GrowtopiaOutline, Offset(2.2f * u, 4.4f * u), Size(3.6f * u, 1.1f * u))
                drawRect(GrowtopiaBubbleWhite, Offset(2.5f * u, 4.4f * u), Size(0.7f * u, 0.6f * u))
                drawRect(GrowtopiaBubbleWhite, Offset(4.8f * u, 4.4f * u), Size(0.7f * u, 0.6f * u))
                drawRect(GrowtopiaPanelBevel, Offset(1.5f * u, 6f * u), Size(5f * u, u))
            }
            CharacterSkin.LUST -> {
                val shell = accentTint ?: GrowtopiaBubbleWhite
                val pinkMid = Color(0xFFC82A78)
                val pinkGlow = Color(0xFFFF5CA8)
                drawRect(GrowtopiaOutline, Offset(1.2f * u, 1.4f * u), Size(5.6f * u, 5f * u))
                drawRect(pinkGlow, Offset(0.5f * u, 1.6f * u), Size(1.2f * u, 3.2f * u))
                drawRect(shell, Offset(1.8f * u, 0.2f * u), Size(u, 1.4f * u))
                drawRect(shell, Offset(5.2f * u, 0.2f * u), Size(u, 1.4f * u))
                drawRect(shell, Offset(1.7f * u, 1.8f * u), Size(4.6f * u, 3.2f * u))
                drawRect(pinkGlow, Offset(2.3f * u, 2.8f * u), Size(u, 0.9f * u))
                drawRect(pinkGlow, Offset(4.7f * u, 2.8f * u), Size(u, 0.9f * u))
                drawRect(pinkMid, Offset(2.8f * u, 5.2f * u), Size(2.4f * u, 1.4f * u))
            }
            CharacterSkin.PRIDE -> {
                val shell = accentTint ?: GrowtopiaBubbleWhite
                drawRect(GrowtopiaOutline, Offset(1f * u, 1.5f * u), Size(6f * u, 5f * u))
                drawRect(GrowtopiaGoldTrim, Offset(2.2f * u, 0.1f * u), Size(3.6f * u, 1.5f * u))
                drawRect(shell, Offset(1.5f * u, 1.8f * u), Size(5f * u, 3.8f * u))
                drawRect(GrowtopiaGoldBorder, Offset(1.7f * u, 2.1f * u), Size(4.6f * u, 0.8f * u))
                drawRect(GrowtopiaOutline, Offset(1.8f * u, 2.9f * u), Size(4.4f * u, 1.3f * u))
                drawRect(GrowtopiaGoldTrim, Offset(2.2f * u, 3.1f * u), Size(u, 0.9f * u))
                drawRect(GrowtopiaGoldTrim, Offset(4.8f * u, 3.1f * u), Size(u, 0.9f * u))
                drawRect(GrowtopiaPanelHighlight, Offset(2.2f * u, 4.4f * u), Size(3.6f * u, 1.1f * u))
                drawRect(GrowtopiaGoldBorder, Offset(1.5f * u, 6f * u), Size(5f * u, u))
            }
        }
    }
}
