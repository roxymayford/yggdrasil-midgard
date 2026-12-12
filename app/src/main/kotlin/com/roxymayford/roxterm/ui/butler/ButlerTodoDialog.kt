package com.roxymayford.roxterm.ui.butler

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roxymayford.roxterm.audio.PanelSfxEffect
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ButlerBackupCodec
import com.roxymayford.roxterm.domain.model.ButlerMood
import com.roxymayford.roxterm.domain.model.ButlerTaskStatus
import com.roxymayford.roxterm.domain.model.ButlerTodoFilter
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.domain.model.ButlerTodoLogic
import com.roxymayford.roxterm.domain.model.TodoPriority
import com.roxymayford.roxterm.ui.theme.GrowtopiaAmberAction
import com.roxymayford.roxterm.ui.theme.GrowtopiaAmberDeep
import com.roxymayford.roxterm.ui.theme.GrowtopiaArcanaPurple
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimson
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldDeep
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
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
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodMid
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Dialog papan To-Do, pengingat, antrean agen otomatis, gamifikasi, ringkasan harian,
 * serta cadangan/sync milik NPC Royal Butler bergaya panel Growtopia kerajaan.
 */
@Composable
fun ButlerTodoDialog(
    uiState: ButlerUiState,
    onDismiss: () -> Unit,
    onToggleTools: () -> Unit,
    onCloseTools: () -> Unit,
    onSelectFilter: (ButlerTodoFilter) -> Unit,
    onStartNewDraft: () -> Unit,
    onStartEditDraft: (ButlerTodoItem) -> Unit,
    onCloseEditor: () -> Unit,
    onDraftTitleChanged: (String) -> Unit,
    onDraftNotesChanged: (String) -> Unit,
    onDraftPriorityChanged: (TodoPriority) -> Unit,
    onDraftDueAtChanged: (Long?) -> Unit,
    onApplyQuickDueOffset: (Long) -> Unit,
    onApplyTomorrowMorningDue: () -> Unit,
    onDraftLinkedAgentChanged: (String?) -> Unit,
    onSaveDraft: () -> Unit,
    onToggleCompleted: (ButlerTodoItem) -> Unit,
    onConfirmAgentTaskDone: (ButlerTodoItem) -> Unit,
    onDismissAgentTaskDone: (ButlerTodoItem) -> Unit,
    onSnooze15Minutes: (ButlerTodoItem) -> Unit,
    onSendToLinkedAgent: (ButlerTodoItem) -> Unit,
    onEnqueueToAgent: (ButlerTodoItem) -> Unit,
    onCancelQueue: (ButlerTodoItem) -> Unit,
    onDeleteTodo: (ButlerTodoItem) -> Unit,
    onClearCompleted: () -> Unit,
    onToggleBriefingEnabled: (Boolean) -> Unit,
    onBriefingTimeChanged: (Int, Int) -> Unit,
    onTriggerTestBriefing: () -> Unit,
    onSyncWithServer: () -> Unit,
    onBuildExportJson: suspend () -> String,
    onImportJson: (String) -> Unit,
    onNotifyMessage: (String) -> Unit,
    isBubbleHidden: Boolean = false,
    onToggleBubbleHidden: (Boolean) -> Unit = {}
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PanelSfxEffect()
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp)
                .widthIn(max = 540.dp)
                .heightIn(max = 700.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ButlerDialogHeader(
                    uiState = uiState,
                    onToggleTools = onToggleTools,
                    onStartNewDraft = onStartNewDraft,
                    onDismiss = onDismiss
                )

                ButlerGamificationBar(uiState = uiState)

                if (!uiState.isEditorOpen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GrowtopiaSlotBg)
                            .border(1.dp, if (isBubbleHidden) GrowtopiaGoldBorder else GrowtopiaWoodDark)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isBubbleHidden) {
                                "Bubble Ratatoskr: Tersembunyi"
                            } else {
                                "Bubble Ratatoskr: Tampil (geser kiri/kanan)"
                            },
                            color = if (isBubbleHidden) GrowtopiaGoldTrim else RoxTextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        GrowtopiaWoodButton(
                            onClick = { onToggleBubbleHidden(!isBubbleHidden) },
                            containerColor = if (isBubbleHidden) GrowtopiaEmeraldDeep else GrowtopiaWoodMid,
                            topHighlightColor = if (isBubbleHidden) GrowtopiaEmeraldOnline else GrowtopiaPanelHighlight,
                            bottomShadowColor = if (isBubbleHidden) GrowtopiaTealDark else GrowtopiaOutline,
                            rivetColor = if (isBubbleHidden) GrowtopiaGoldTrim else null,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            accessibilityLabel = if (isBubbleHidden) {
                                "Tampilkan kembali bubble chat Ratatoskr"
                            } else {
                                "Sembunyikan bubble chat Ratatoskr"
                            }
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = if (isBubbleHidden) "Tampilkan" else "Sembunyikan",
                                color = GrowtopiaBubbleWhite,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                uiState.lastRewardBanner?.let { rewardMsg ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GrowtopiaEmeraldDeep)
                            .border(1.dp, GrowtopiaGoldBorder)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = rewardMsg,
                            color = GrowtopiaGoldTrim,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }
                }

                uiState.errorBanner?.let { banner ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GrowtopiaCrimsonDark)
                            .border(1.dp, GrowtopiaCrimson)
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = banner,
                            color = GrowtopiaBubbleWhite,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                }

                when {
                    uiState.isEditorOpen -> {
                        ButlerTodoEditorContent(
                            uiState = uiState,
                            onCloseEditor = onCloseEditor,
                            onDraftTitleChanged = onDraftTitleChanged,
                            onDraftNotesChanged = onDraftNotesChanged,
                            onDraftPriorityChanged = onDraftPriorityChanged,
                            onDraftDueAtChanged = onDraftDueAtChanged,
                            onApplyQuickDueOffset = onApplyQuickDueOffset,
                            onApplyTomorrowMorningDue = onApplyTomorrowMorningDue,
                            onDraftLinkedAgentChanged = onDraftLinkedAgentChanged,
                            onSaveDraft = onSaveDraft,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    uiState.isToolsOpen -> {
                        ButlerToolsContent(
                            uiState = uiState,
                            onCloseTools = onCloseTools,
                            onToggleBriefingEnabled = onToggleBriefingEnabled,
                            onBriefingTimeChanged = onBriefingTimeChanged,
                            onTriggerTestBriefing = onTriggerTestBriefing,
                            onSyncWithServer = onSyncWithServer,
                            onBuildExportJson = onBuildExportJson,
                            onImportJson = onImportJson,
                            onNotifyMessage = onNotifyMessage,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    else -> {
                        ButlerFilterTabsRow(
                            uiState = uiState,
                            onSelectFilter = onSelectFilter
                        )

                        HorizontalDivider(color = GrowtopiaWoodDark)

                        ButlerTodoListContent(
                            uiState = uiState,
                            onStartEditDraft = onStartEditDraft,
                            onToggleCompleted = onToggleCompleted,
                            onConfirmAgentTaskDone = onConfirmAgentTaskDone,
                            onDismissAgentTaskDone = onDismissAgentTaskDone,
                            onSnooze15Minutes = onSnooze15Minutes,
                            onSendToLinkedAgent = onSendToLinkedAgent,
                            onEnqueueToAgent = onEnqueueToAgent,
                            onCancelQueue = onCancelQueue,
                            onDeleteTodo = onDeleteTodo,
                            onClearCompleted = onClearCompleted,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ButlerDialogHeader(
    uiState: ButlerUiState,
    onToggleTools: () -> Unit,
    onStartNewDraft: () -> Unit,
    onDismiss: () -> Unit
) {
    val statusColor = when {
        uiState.summary.overdueCount > 0 || uiState.summary.agentAttentionCount > 0 -> GrowtopiaCrimson
        uiState.summary.pendingCount > 0 -> GrowtopiaGoldTrim
        else -> GrowtopiaEmeraldOnline
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            GrowtopiaOutlinedPixelText(
                text = "RATATOSKR TO-DO",
                color = GrowtopiaGoldTrim,
                fontSize = 15.sp
            )
            Text(
                text = uiState.summary.headlineText,
                color = statusColor,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!uiState.isEditorOpen) {
                GrowtopiaWoodButton(
                    onClick = onToggleTools,
                    containerColor = if (uiState.isToolsOpen) GrowtopiaSlotBg else GrowtopiaTealDark,
                    topHighlightColor = if (uiState.isToolsOpen) GrowtopiaGoldBorder else GrowtopiaTealTrim,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = if (uiState.isToolsOpen) GrowtopiaGoldTrim else null,
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 8.dp),
                    accessibilityLabel = "Alat Ratatoskr: briefing, sync server, dan cadangan JSON"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = if (uiState.isToolsOpen) "Daftar" else "Alat",
                        color = GrowtopiaGoldTrim,
                        fontSize = 11.sp
                    )
                }
                GrowtopiaWoodButton(
                    onClick = onStartNewDraft,
                    containerColor = GrowtopiaEmeraldDeep,
                    topHighlightColor = GrowtopiaEmeraldOnline,
                    bottomShadowColor = GrowtopiaTealDark,
                    rivetColor = GrowtopiaGoldTrim,
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 8.dp),
                    accessibilityLabel = "Tambah tugas To-Do baru ke Ratatoskr"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "+ Tugas",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp
                    )
                }
            }
            GrowtopiaWoodButton(
                onClick = onDismiss,
                containerColor = GrowtopiaPanelBevel,
                topHighlightColor = GrowtopiaPanelHighlight,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 8.dp),
                accessibilityLabel = "Tutup dialog Ratatoskr"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Tutup",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun ButlerGamificationBar(uiState: ButlerUiState) {
    val lp = uiState.levelProgress
    val mood = uiState.summary.mood
    val moodBg = when (mood) {
        ButlerMood.PROUD -> GrowtopiaEmeraldDeep
        ButlerMood.ALERT -> GrowtopiaAmberDeep
        ButlerMood.DISAPPOINTED -> GrowtopiaCrimsonDark
        ButlerMood.BUSY -> GrowtopiaSapphire
        ButlerMood.CALM -> GrowtopiaSlotBg
    }
    val moodBorder = when (mood) {
        ButlerMood.PROUD -> GrowtopiaEmeraldOnline
        ButlerMood.ALERT -> GrowtopiaGoldBorder
        ButlerMood.DISAPPOINTED -> GrowtopiaCrimson
        ButlerMood.BUSY -> GrowtopiaSapphireLight
        ButlerMood.CALM -> GrowtopiaPanelHighlight
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(GrowtopiaOutline)
            .border(1.dp, GrowtopiaWoodMid)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Lv.${lp.level} · ${lp.rankTitle}",
                color = GrowtopiaGoldTrim,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Streak ${uiState.stats.currentStreakDays}h",
                    color = if (uiState.stats.currentStreakDays > 0) GrowtopiaAmberAction else RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
                Text(
                    text = "${uiState.stats.totalGems} Gems",
                    color = GrowtopiaEmeraldOnline,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
                Box(
                    modifier = Modifier
                        .background(moodBg)
                        .border(1.dp, moodBorder)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = mood.badgeText,
                        color = GrowtopiaBubbleWhite,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(8.dp)
                    .background(GrowtopiaPanelBg)
                    .border(1.dp, GrowtopiaPanelHighlight)
            ) {
                if (lp.progressFraction > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(lp.progressFraction.coerceIn(0.02f, 1f))
                            .background(GrowtopiaEmeraldOnline)
                    )
                }
            }
            Text(
                text = "${lp.xpInCurrentLevel}/${lp.xpForNextLevel} XP",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp
            )
        }
    }
}

@Composable
private fun ButlerFilterTabsRow(
    uiState: ButlerUiState,
    onSelectFilter: (ButlerTodoFilter) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (filter in ButlerTodoFilter.entries) {
            val count = when (filter) {
                ButlerTodoFilter.ALL -> uiState.allItems.size
                ButlerTodoFilter.PENDING -> uiState.summary.pendingCount
                ButlerTodoFilter.REMINDERS -> uiState.allItems.count { !it.completed && it.dueAtEpochMs != null }
                ButlerTodoFilter.QUEUE -> uiState.allItems.count {
                    !it.completed && (
                        it.taskStatus == ButlerTaskStatus.QUEUED ||
                            it.taskStatus == ButlerTaskStatus.IN_PROGRESS ||
                            it.taskStatus == ButlerTaskStatus.WAITING_APPROVAL ||
                            it.taskStatus == ButlerTaskStatus.AWAITING_CONFIRM
                        )
                }
                ButlerTodoFilter.DONE -> uiState.summary.completedCount
            }
            val selected = uiState.selectedFilter == filter
            GrowtopiaWoodButton(
                onClick = { onSelectFilter(filter) },
                containerColor = if (selected) GrowtopiaSlotBg else GrowtopiaPanelBevel,
                topHighlightColor = if (selected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = if (selected) GrowtopiaGoldBorder else null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                accessibilityLabel = "Filter ${filter.label}, $count item"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "${filter.label} ($count)",
                    color = if (selected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun ButlerTodoListContent(
    uiState: ButlerUiState,
    onStartEditDraft: (ButlerTodoItem) -> Unit,
    onToggleCompleted: (ButlerTodoItem) -> Unit,
    onConfirmAgentTaskDone: (ButlerTodoItem) -> Unit,
    onDismissAgentTaskDone: (ButlerTodoItem) -> Unit,
    onSnooze15Minutes: (ButlerTodoItem) -> Unit,
    onSendToLinkedAgent: (ButlerTodoItem) -> Unit,
    onEnqueueToAgent: (ButlerTodoItem) -> Unit,
    onCancelQueue: (ButlerTodoItem) -> Unit,
    onDeleteTodo: (ButlerTodoItem) -> Unit,
    onClearCompleted: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (uiState.visibleItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GrowtopiaPanelBevel)
                    .border(1.dp, GrowtopiaPanelHighlight)
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (uiState.allItems.isEmpty()) {
                        "Semua titah telah beres, Tuan.\nKetuk '+ Tugas' untuk mencatat To-Do atau jadwal pengingat."
                    } else {
                        "Tidak ada agenda pada filter ${uiState.selectedFilter.label}."
                    },
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        } else {
            for (item in uiState.visibleItems) {
                val agentName = item.linkedAgent
                val agentBusyInQueue = !agentName.isNullOrBlank() && uiState.allItems.any { other ->
                    other.id != item.id &&
                        !other.completed &&
                        other.linkedAgent == agentName &&
                        (
                            other.taskStatus == ButlerTaskStatus.IN_PROGRESS ||
                                other.taskStatus == ButlerTaskStatus.WAITING_APPROVAL
                            )
                }
                val liveStatus = agentName?.let { uiState.agentStatuses[it] }
                val shouldSuggestQueue = agentBusyInQueue ||
                    liveStatus == AgentStatus.WORKING ||
                    liveStatus == AgentStatus.WAITING_APPROVAL

                ButlerTodoCard(
                    item = item,
                    nowEpochMs = uiState.nowEpochMs,
                    isSshConnected = uiState.isSshConnected,
                    shouldSuggestQueue = shouldSuggestQueue,
                    onToggleCompleted = { onToggleCompleted(item) },
                    onConfirmAgentDone = { onConfirmAgentTaskDone(item) },
                    onDismissAgentDone = { onDismissAgentTaskDone(item) },
                    onEdit = { onStartEditDraft(item) },
                    onSnooze15Minutes = { onSnooze15Minutes(item) },
                    onSendToLinkedAgent = { onSendToLinkedAgent(item) },
                    onEnqueueToAgent = { onEnqueueToAgent(item) },
                    onCancelQueue = { onCancelQueue(item) },
                    onDelete = { onDeleteTodo(item) }
                )
            }
        }

        if (uiState.summary.completedCount > 0) {
            Spacer(modifier = Modifier.size(2.dp))
            GrowtopiaWoodButton(
                onClick = onClearCompleted,
                containerColor = GrowtopiaWoodDark,
                topHighlightColor = GrowtopiaWoodMid,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = null,
                modifier = Modifier.fillMaxWidth(),
                accessibilityLabel = "Hapus semua tugas yang sudah selesai"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Bersihkan Selesai (${uiState.summary.completedCount})",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun ButlerTodoCard(
    item: ButlerTodoItem,
    nowEpochMs: Long,
    isSshConnected: Boolean,
    shouldSuggestQueue: Boolean,
    onToggleCompleted: () -> Unit,
    onConfirmAgentDone: () -> Unit,
    onDismissAgentDone: () -> Unit,
    onEdit: () -> Unit,
    onSnooze15Minutes: () -> Unit,
    onSendToLinkedAgent: () -> Unit,
    onEnqueueToAgent: () -> Unit,
    onCancelQueue: () -> Unit,
    onDelete: () -> Unit
) {
    val overdue = ButlerTodoLogic.isOverdue(item, nowEpochMs)
    val cardBorder = when {
        item.completed -> GrowtopiaPanelHighlight
        item.taskStatus == ButlerTaskStatus.WAITING_APPROVAL -> GrowtopiaAmberAction
        item.taskStatus == ButlerTaskStatus.AWAITING_CONFIRM -> GrowtopiaEmeraldOnline
        overdue -> GrowtopiaCrimson
        item.taskStatus == ButlerTaskStatus.IN_PROGRESS -> GrowtopiaTealTrim
        item.taskStatus == ButlerTaskStatus.QUEUED -> GrowtopiaArcanaPurple
        item.priority == TodoPriority.HIGH -> GrowtopiaAmberAction
        else -> GrowtopiaWoodMid
    }
    val cardBg = if (item.completed) GrowtopiaPanelBg else GrowtopiaPanelBevel
    val checkColor = when {
        item.completed -> GrowtopiaEmeraldOnline
        overdue -> GrowtopiaCrimson
        else -> GrowtopiaGoldBorder
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(cardBg)
            .border(1.5.dp, cardBorder)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 36.dp, minHeight = 36.dp)
                    .background(if (item.completed) GrowtopiaEmeraldDeep else GrowtopiaOutline)
                    .border(1.5.dp, checkColor)
                    .clickable(role = Role.Checkbox, onClick = onToggleCompleted)
                    .semantics {
                        contentDescription = if (item.completed) {
                            "Tandai ${item.title} belum selesai"
                        } else {
                            "Tandai ${item.title} selesai"
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (item.completed) "v" else " ",
                    color = checkColor,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PriorityBadge(priority = item.priority)
                    if (!item.completed && item.taskStatus != ButlerTaskStatus.TODO) {
                        TaskStatusBadge(item = item)
                    }
                    if (!item.linkedAgent.isNullOrBlank()) {
                        Text(
                            text = "@${item.linkedAgent}",
                            color = GrowtopiaSapphireLight,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = item.title,
                    color = if (item.completed) RoxTextSecondary else GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    textDecoration = if (item.completed) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (item.notes.isNotBlank()) {
            Text(
                text = item.notes,
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (!item.completed) {
            when (item.taskStatus) {
                ButlerTaskStatus.AWAITING_CONFIRM -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GrowtopiaEmeraldDeep)
                            .border(1.dp, GrowtopiaEmeraldOnline)
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "@${item.linkedAgent ?: "agen"} selesai bekerja! Tandai tugas selesai?",
                            color = GrowtopiaGoldTrim,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GrowtopiaWoodButton(
                                onClick = onConfirmAgentDone,
                                containerColor = GrowtopiaEmeraldDeep,
                                topHighlightColor = GrowtopiaEmeraldOnline,
                                bottomShadowColor = GrowtopiaTealDark,
                                rivetColor = GrowtopiaGoldTrim,
                                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 6.dp),
                                accessibilityLabel = "Konfirmasi tugas selesai dan klaim XP"
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = "Selesai (+XP)",
                                    color = GrowtopiaGoldTrim,
                                    fontSize = 10.sp
                                )
                            }
                            GrowtopiaWoodButton(
                                onClick = onDismissAgentDone,
                                containerColor = GrowtopiaPanelBevel,
                                topHighlightColor = GrowtopiaPanelHighlight,
                                bottomShadowColor = GrowtopiaPanelBg,
                                rivetColor = null,
                                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 6.dp),
                                accessibilityLabel = "Tugas belum selesai"
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = "Belum",
                                    color = GrowtopiaBubbleWhite,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }
                ButlerTaskStatus.WAITING_APPROVAL -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GrowtopiaAmberDeep)
                            .border(1.dp, GrowtopiaGoldBorder)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "@${item.linkedAgent ?: "agen"} menunggu persetujuan di terminal!",
                            color = GrowtopiaGoldTrim,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                }
                ButlerTaskStatus.QUEUED -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GrowtopiaSlotBg)
                            .border(1.dp, GrowtopiaArcanaPurple)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Antrean #${item.queuePosition ?: 1} · kirim otomatis saat @${item.linkedAgent ?: "agen"} IDLE",
                            color = GrowtopiaBubbleWhite,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                }
                ButlerTaskStatus.IN_PROGRESS -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GrowtopiaTealDark)
                            .border(1.dp, GrowtopiaTealTrim)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Dipantau Ratatoskr di @${item.linkedAgent ?: "agen"}...",
                            color = GrowtopiaEmeraldOnline,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                }
                ButlerTaskStatus.TODO,
                ButlerTaskStatus.DONE -> Unit
            }
        }

        item.dueAtEpochMs?.let { dueMs ->
            val dueColor = when {
                item.completed -> RoxTextSecondary
                overdue -> GrowtopiaCrimson
                else -> GrowtopiaGoldTrim
            }
            Text(
                text = if (item.completed) {
                    "Jadwal: ${ButlerTodoLogic.formatDueLabel(dueMs, nowEpochMs)}"
                } else {
                    "Reminder: ${ButlerTodoLogic.formatDueLabel(dueMs, nowEpochMs)}"
                },
                color = dueColor,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (overdue) FontWeight.Bold else FontWeight.Normal,
                fontSize = 10.sp
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GrowtopiaWoodButton(
                onClick = onEdit,
                containerColor = GrowtopiaSlotBg,
                topHighlightColor = GrowtopiaArcanaPurple,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                accessibilityLabel = "Edit tugas ${item.title}"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Edit",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 10.sp
                )
            }

            if (!item.completed && item.dueAtEpochMs != null) {
                GrowtopiaWoodButton(
                    onClick = onSnooze15Minutes,
                    containerColor = GrowtopiaAmberDeep,
                    topHighlightColor = GrowtopiaGoldBorder,
                    bottomShadowColor = GrowtopiaWoodDark,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    accessibilityLabel = "Tunda pengingat 15 menit untuk ${item.title}"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "+15m",
                        color = GrowtopiaGoldTrim,
                        fontSize = 10.sp
                    )
                }
            }

            if (!item.completed && !item.linkedAgent.isNullOrBlank()) {
                if (item.taskStatus == ButlerTaskStatus.QUEUED) {
                    GrowtopiaWoodButton(
                        onClick = onCancelQueue,
                        containerColor = GrowtopiaWoodDark,
                        topHighlightColor = GrowtopiaWoodMid,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        accessibilityLabel = "Batalkan antrean ${item.title}"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Batal Antre",
                            color = GrowtopiaGoldTrim,
                            fontSize = 10.sp
                        )
                    }
                } else if (isSshConnected && item.taskStatus == ButlerTaskStatus.TODO) {
                    GrowtopiaWoodButton(
                        onClick = onSendToLinkedAgent,
                        containerColor = if (shouldSuggestQueue) GrowtopiaSlotBg else GrowtopiaSapphire,
                        topHighlightColor = if (shouldSuggestQueue) GrowtopiaArcanaPurple else GrowtopiaSapphireLight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        accessibilityLabel = "Kirim atau antrekan tugas ${item.title} ke agen ${item.linkedAgent}"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (shouldSuggestQueue) {
                                "Antre @${item.linkedAgent}"
                            } else {
                                "Kirim @${item.linkedAgent}"
                            },
                            color = GrowtopiaBubbleWhite,
                            fontSize = 10.sp
                        )
                    }
                    if (!shouldSuggestQueue) {
                        GrowtopiaWoodButton(
                            onClick = onEnqueueToAgent,
                            containerColor = GrowtopiaSlotBg,
                            topHighlightColor = GrowtopiaArcanaPurple,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = null,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            accessibilityLabel = "Masukkan ${item.title} ke antrean @${item.linkedAgent}"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "+Antre",
                                color = GrowtopiaGoldTrim,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }

            GrowtopiaWoodButton(
                onClick = onDelete,
                containerColor = GrowtopiaCrimsonDark,
                topHighlightColor = GrowtopiaCrimson,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                accessibilityLabel = "Hapus tugas ${item.title}"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Hapus",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun PriorityBadge(priority: TodoPriority) {
    val (bg, fg) = when (priority) {
        TodoPriority.HIGH -> GrowtopiaCrimsonDark to GrowtopiaGoldTrim
        TodoPriority.NORMAL -> GrowtopiaWoodDark to GrowtopiaGoldBorder
        TodoPriority.LOW -> GrowtopiaPanelBg to RoxTextSecondary
    }
    Box(
        modifier = Modifier
            .background(bg)
            .border(1.dp, fg)
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = priority.shortBadge,
            color = fg,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp
        )
    }
}

@Composable
private fun TaskStatusBadge(item: ButlerTodoItem) {
    val (bg, border) = when (item.taskStatus) {
        ButlerTaskStatus.QUEUED -> GrowtopiaSlotBg to GrowtopiaArcanaPurple
        ButlerTaskStatus.IN_PROGRESS -> GrowtopiaTealDark to GrowtopiaTealTrim
        ButlerTaskStatus.WAITING_APPROVAL -> GrowtopiaAmberDeep to GrowtopiaGoldBorder
        ButlerTaskStatus.AWAITING_CONFIRM -> GrowtopiaEmeraldDeep to GrowtopiaEmeraldOnline
        ButlerTaskStatus.DONE,
        ButlerTaskStatus.TODO -> GrowtopiaPanelBg to GrowtopiaPanelHighlight
    }
    val text = if (item.taskStatus == ButlerTaskStatus.QUEUED && item.queuePosition != null) {
        "Q#${item.queuePosition}"
    } else {
        item.taskStatus.shortBadge
    }
    Box(
        modifier = Modifier
            .background(bg)
            .border(1.dp, border)
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = text,
            color = GrowtopiaBubbleWhite,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp
        )
    }
}

@Composable
private fun ButlerToolsContent(
    uiState: ButlerUiState,
    onCloseTools: () -> Unit,
    onToggleBriefingEnabled: (Boolean) -> Unit,
    onBriefingTimeChanged: (Int, Int) -> Unit,
    onTriggerTestBriefing: () -> Unit,
    onSyncWithServer: () -> Unit,
    onBuildExportJson: suspend () -> String,
    onImportJson: (String) -> Unit,
    onNotifyMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val payload = onBuildExportJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(payload.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Tidak dapat membuka tujuan berkas ekspor.")
                }
                onNotifyMessage("Cadangan JSON Ratatoskr berhasil diekspor")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onNotifyMessage(e.message ?: "Gagal mengekspor cadangan JSON.")
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val buffer = ByteArray(4096)
                        val out = ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > ButlerBackupCodec.MAX_BACKUP_BYTES) {
                                throw IllegalArgumentException("Ukuran berkas cadangan melebihi 1 MB.")
                            }
                            out.write(buffer, 0, read)
                        }
                        out.toString(Charsets.UTF_8.name())
                    } ?: throw IllegalStateException("Tidak dapat membaca berkas cadangan.")
                }
                onImportJson(raw)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onNotifyMessage(e.message ?: "Gagal membaca berkas impor JSON.")
            }
        }
    }

    val briefingTimeLabel = String.format(
        Locale.ROOT,
        "%02d:%02d",
        uiState.briefingSettings.hour,
        uiState.briefingSettings.minute
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Seksi 1: Ringkasan Harian (#10)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(GrowtopiaPanelBevel)
                .border(1.dp, GrowtopiaGoldBorder)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GrowtopiaOutlinedPixelText(
                text = "RINGKASAN HARIAN (BRIEFING)",
                color = GrowtopiaGoldTrim,
                fontSize = 11.sp
            )
            Text(
                text = if (uiState.briefingSettings.enabled) {
                    "Aktif setiap hari pukul $briefingTimeLabel"
                } else {
                    "Dimatikan (tidak ada notif ringkasan pagi)"
                },
                color = if (uiState.briefingSettings.enabled) GrowtopiaEmeraldOnline else RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GrowtopiaWoodButton(
                    onClick = { onToggleBriefingEnabled(!uiState.briefingSettings.enabled) },
                    containerColor = if (uiState.briefingSettings.enabled) {
                        GrowtopiaEmeraldDeep
                    } else {
                        GrowtopiaPanelBg
                    },
                    topHighlightColor = if (uiState.briefingSettings.enabled) {
                        GrowtopiaEmeraldOnline
                    } else {
                        GrowtopiaPanelHighlight
                    },
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 7.dp),
                    accessibilityLabel = "Aktifkan atau matikan ringkasan harian"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = if (uiState.briefingSettings.enabled) "Status: ON" else "Status: OFF",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 10.sp
                    )
                }
                GrowtopiaWoodButton(
                    onClick = {
                        TimePickerDialog(
                            context,
                            { _, hourOfDay, minute -> onBriefingTimeChanged(hourOfDay, minute) },
                            uiState.briefingSettings.hour,
                            uiState.briefingSettings.minute,
                            true
                        ).show()
                    },
                    containerColor = GrowtopiaTealDark,
                    topHighlightColor = GrowtopiaTealTrim,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 7.dp),
                    accessibilityLabel = "Ubah jam ringkasan harian"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Jam $briefingTimeLabel",
                        color = GrowtopiaGoldTrim,
                        fontSize = 10.sp
                    )
                }
                GrowtopiaWoodButton(
                    onClick = onTriggerTestBriefing,
                    containerColor = GrowtopiaSlotBg,
                    topHighlightColor = GrowtopiaArcanaPurple,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 7.dp),
                    accessibilityLabel = "Tes kirim notifikasi ringkasan harian sekarang"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Tes Notif",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 10.sp
                    )
                }
            }
        }

        // Seksi 2: Sinkronisasi Server SSH (Teknis)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(GrowtopiaPanelBevel)
                .border(1.dp, GrowtopiaSapphireLight)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GrowtopiaOutlinedPixelText(
                text = "SYNC SERVER SSH (AGENT-READABLE)",
                color = GrowtopiaGoldTrim,
                fontSize = 11.sp
            )
            Text(
                text = "Menyimpan ~/roxterm-butler/todos.json & TODO.md agar agent terminal bisa membaca prioritas Anda.",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
            val lastSyncLabel = uiState.lastServerSyncEpochMs?.let { ts ->
                "Terakhir sync: ${formatSyncTimestamp(ts)}"
            } ?: "Belum pernah sync dengan server"
            Text(
                text = lastSyncLabel,
                color = RoxTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
            GrowtopiaWoodButton(
                onClick = onSyncWithServer,
                enabled = uiState.isSshConnected && !uiState.isSyncingServer,
                containerColor = GrowtopiaSapphire,
                topHighlightColor = GrowtopiaSapphireLight,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = GrowtopiaGoldBorder,
                modifier = Modifier.fillMaxWidth(),
                accessibilityLabel = "Sinkronisasi dua arah dengan server SSH"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = when {
                        uiState.isSyncingServer -> "Menyinkronkan..."
                        !uiState.isSshConnected -> "Sync Server (Butuh SSH Online)"
                        else -> "Sync Server Sekarang"
                    },
                    color = GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }
        }

        // Seksi 3: Backup JSON Lokal (Export / Import)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(GrowtopiaPanelBevel)
                .border(1.dp, GrowtopiaWoodMid)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GrowtopiaOutlinedPixelText(
                text = "CADANGAN JSON LOKAL",
                color = GrowtopiaGoldTrim,
                fontSize = 11.sp
            )
            Text(
                text = "Ekspor daftar tugas, XP/Gems, dan jadwal atau gabungkan (merge) dari file cadangan JSON.",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GrowtopiaWoodButton(
                    onClick = { exportLauncher.launch("roxterm-butler-backup.json") },
                    containerColor = GrowtopiaEmeraldDeep,
                    topHighlightColor = GrowtopiaEmeraldOnline,
                    bottomShadowColor = GrowtopiaTealDark,
                    rivetColor = null,
                    modifier = Modifier.weight(1f),
                    accessibilityLabel = "Ekspor cadangan JSON Ratatoskr"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Export JSON",
                        color = GrowtopiaGoldTrim,
                        fontSize = 11.sp
                    )
                }
                GrowtopiaWoodButton(
                    onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    containerColor = GrowtopiaSlotBg,
                    topHighlightColor = GrowtopiaArcanaPurple,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    modifier = Modifier.weight(1f),
                    accessibilityLabel = "Impor dan gabung cadangan JSON Ratatoskr"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Import JSON",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Seksi 4: Statistik Kerajaan
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(GrowtopiaOutline)
                .border(1.dp, GrowtopiaPanelHighlight)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            GrowtopiaOutlinedPixelText(
                text = "STATISTIK KERAJAAN",
                color = GrowtopiaGoldBorder,
                fontSize = 11.sp
            )
            Text(
                text = "Total Selesai: ${uiState.stats.totalCompletedEver} · Total XP: ${uiState.stats.totalXp} · Gems: ${uiState.stats.totalGems}",
                color = RoxTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
            Text(
                text = "Streak Aktif: ${uiState.stats.currentStreakDays} hari · Rekor Streak: ${uiState.stats.bestStreakDays} hari",
                color = GrowtopiaGoldTrim,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        GrowtopiaWoodButton(
            onClick = onCloseTools,
            containerColor = GrowtopiaPanelBevel,
            topHighlightColor = GrowtopiaPanelHighlight,
            bottomShadowColor = GrowtopiaPanelBg,
            rivetColor = null,
            modifier = Modifier.fillMaxWidth(),
            accessibilityLabel = "Kembali ke daftar tugas Ratatoskr"
        ) {
            GrowtopiaOutlinedPixelText(
                text = "Kembali ke Daftar Tugas",
                color = GrowtopiaBubbleWhite,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun ButlerTodoEditorContent(
    uiState: ButlerUiState,
    onCloseEditor: () -> Unit,
    onDraftTitleChanged: (String) -> Unit,
    onDraftNotesChanged: (String) -> Unit,
    onDraftPriorityChanged: (TodoPriority) -> Unit,
    onDraftDueAtChanged: (Long?) -> Unit,
    onApplyQuickDueOffset: (Long) -> Unit,
    onApplyTomorrowMorningDue: () -> Unit,
    onDraftLinkedAgentChanged: (String?) -> Unit,
    onSaveDraft: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GrowtopiaOutlinedPixelText(
                text = if (uiState.editingId == null) "AGENDA BARU" else "UBAH AGENDA",
                color = GrowtopiaGoldBorder,
                fontSize = 13.sp
            )
            Text(
                text = "${uiState.draftTitle.trim().length}/${ButlerTodoLogic.MAX_TITLE_LENGTH}",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 46.dp)
                .background(GrowtopiaOutline)
                .border(1.5.dp, GrowtopiaPanelHighlight)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (uiState.draftTitle.isEmpty()) {
                Text(
                    text = "Contoh: Cek log deploy / review PR...",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = uiState.draftTitle,
                onValueChange = onDraftTitleChanged,
                singleLine = true,
                textStyle = TextStyle(
                    color = GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                ),
                cursorBrush = SolidColor(GrowtopiaEmeraldOnline),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSaveDraft() }),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 64.dp)
                .background(GrowtopiaOutline)
                .border(1.dp, GrowtopiaPanelHighlight)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            if (uiState.draftNotes.isEmpty()) {
                Text(
                    text = "Catatan opsional / detail perintah agent...",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
            BasicTextField(
                value = uiState.draftNotes,
                onValueChange = onDraftNotesChanged,
                textStyle = TextStyle(
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                ),
                cursorBrush = SolidColor(GrowtopiaEmeraldOnline),
                modifier = Modifier.fillMaxWidth()
            )
        }

        GrowtopiaOutlinedPixelText(
            text = "PRIORITAS",
            color = GrowtopiaGoldTrim,
            fontSize = 11.sp
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (priority in TodoPriority.entries) {
                val selected = uiState.draftPriority == priority
                GrowtopiaWoodButton(
                    onClick = { onDraftPriorityChanged(priority) },
                    containerColor = if (selected) GrowtopiaSlotBg else GrowtopiaPanelBevel,
                    topHighlightColor = if (selected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = if (selected) GrowtopiaGoldBorder else null,
                    modifier = Modifier.weight(1f),
                    accessibilityLabel = "Pilih prioritas ${priority.label}"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = priority.label,
                        color = if (selected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                        fontSize = 11.sp
                    )
                }
            }
        }

        GrowtopiaOutlinedPixelText(
            text = "PENGINGAT (REMINDER)",
            color = GrowtopiaGoldTrim,
            fontSize = 11.sp
        )
        Text(
            text = uiState.draftDueAtEpochMs?.let { due ->
                "Aktif: ${ButlerTodoLogic.formatDueLabel(due, uiState.nowEpochMs)}"
            } ?: "Tanpa pengingat terjadwal",
            color = if (uiState.draftDueAtEpochMs != null) GrowtopiaEmeraldOnline else RoxTextSecondary,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QuickPresetButton("+15m") { onApplyQuickDueOffset(ButlerTodoLogic.SNOOZE_15_MIN_MS) }
            QuickPresetButton("+30m") { onApplyQuickDueOffset(ButlerTodoLogic.QUICK_30_MIN_MS) }
            QuickPresetButton("+1j") { onApplyQuickDueOffset(ButlerTodoLogic.QUICK_1_HOUR_MS) }
            QuickPresetButton("+3j") { onApplyQuickDueOffset(ButlerTodoLogic.QUICK_3_HOURS_MS) }
            QuickPresetButton("Besok 09:00") { onApplyTomorrowMorningDue() }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GrowtopiaWoodButton(
                onClick = {
                    val defaultSeed = uiState.nowEpochMs + ButlerTodoLogic.QUICK_30_MIN_MS
                    showDateTimePicker(
                        context = context,
                        initialEpochMs = uiState.draftDueAtEpochMs ?: defaultSeed,
                        onPicked = onDraftDueAtChanged
                    )
                },
                containerColor = GrowtopiaTealDark,
                topHighlightColor = GrowtopiaTealTrim,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = GrowtopiaGoldBorder,
                modifier = Modifier.weight(1f),
                accessibilityLabel = "Pilih tanggal dan jam reminder kustom"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Pilih Tanggal & Jam",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }
            if (uiState.draftDueAtEpochMs != null) {
                GrowtopiaWoodButton(
                    onClick = { onDraftDueAtChanged(null) },
                    containerColor = GrowtopiaCrimsonDark,
                    topHighlightColor = GrowtopiaCrimson,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    accessibilityLabel = "Hapus jadwal pengingat"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Matikan",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp
                    )
                }
            }
        }

        if (uiState.availableAgents.isNotEmpty()) {
            GrowtopiaOutlinedPixelText(
                text = "TAUTKAN KE AGENT (OPSIONAL)",
                color = GrowtopiaGoldTrim,
                fontSize = 11.sp
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val noneSelected = uiState.draftLinkedAgent == null
                GrowtopiaWoodButton(
                    onClick = { onDraftLinkedAgentChanged(null) },
                    containerColor = if (noneSelected) GrowtopiaSlotBg else GrowtopiaPanelBevel,
                    topHighlightColor = if (noneSelected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                    accessibilityLabel = "Tanpa tautan agent"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Umum",
                        color = if (noneSelected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                        fontSize = 10.sp
                    )
                }
                for (agent in uiState.availableAgents) {
                    val selected = uiState.draftLinkedAgent == agent
                    GrowtopiaWoodButton(
                        onClick = { onDraftLinkedAgentChanged(agent) },
                        containerColor = if (selected) GrowtopiaSapphire else GrowtopiaPanelBevel,
                        topHighlightColor = if (selected) GrowtopiaSapphireLight else GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = if (selected) GrowtopiaGoldTrim else null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                        accessibilityLabel = "Tautkan tugas ke agen $agent"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "@$agent",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = GrowtopiaWoodDark)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GrowtopiaWoodButton(
                onClick = onCloseEditor,
                containerColor = GrowtopiaPanelBevel,
                topHighlightColor = GrowtopiaPanelHighlight,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = null,
                modifier = Modifier.weight(1f),
                accessibilityLabel = "Batal menyunting agenda"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Batal",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 12.sp
                )
            }
            GrowtopiaWoodButton(
                onClick = onSaveDraft,
                enabled = !uiState.isBusy,
                containerColor = GrowtopiaEmeraldDeep,
                topHighlightColor = GrowtopiaEmeraldOnline,
                bottomShadowColor = GrowtopiaTealDark,
                rivetColor = GrowtopiaGoldTrim,
                modifier = Modifier.weight(1.4f),
                accessibilityLabel = "Simpan agenda To-Do ke Ratatoskr"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Simpan Agenda",
                    color = GrowtopiaGoldTrim,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun QuickPresetButton(label: String, onClick: () -> Unit) {
    GrowtopiaWoodButton(
        onClick = onClick,
        containerColor = GrowtopiaSlotBg,
        topHighlightColor = GrowtopiaArcanaPurple,
        bottomShadowColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 7.dp),
        accessibilityLabel = "Atur pengingat $label"
    ) {
        GrowtopiaOutlinedPixelText(
            text = label,
            color = GrowtopiaGoldTrim,
            fontSize = 10.sp
        )
    }
}

private fun formatSyncTimestamp(epochMs: Long): String {
    val formatter = DateTimeFormatter.ofPattern("dd MMM HH:mm", Locale.forLanguageTag("id-ID"))
    return formatter.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))
}

private fun showDateTimePicker(
    context: Context,
    initialEpochMs: Long,
    onPicked: (Long) -> Unit
) {
    val zone = ZoneId.systemDefault()
    val seed = Instant.ofEpochMilli(initialEpochMs).atZone(zone)
    DatePickerDialog(
        context,
        { _, year, monthZeroBased, dayOfMonth ->
            TimePickerDialog(
                context,
                { _, hourOfDay, minute ->
                    val chosen = ZonedDateTime.of(
                        year,
                        monthZeroBased + 1,
                        dayOfMonth,
                        hourOfDay,
                        minute,
                        0,
                        0,
                        zone
                    )
                    onPicked(chosen.toInstant().toEpochMilli())
                },
                seed.hour,
                seed.minute,
                true
            ).show()
        },
        seed.year,
        seed.monthValue - 1,
        seed.dayOfMonth
    ).show()
}
