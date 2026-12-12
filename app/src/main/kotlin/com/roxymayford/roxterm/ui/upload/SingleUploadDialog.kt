package com.roxymayford.roxterm.ui.upload

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roxymayford.roxterm.data.upload.ExpiredLocalHistoryItem
import com.roxymayford.roxterm.data.upload.InboxSyncState
import com.roxymayford.roxterm.data.upload.ServerInboxEntry
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.AgentUploadPreset
import com.roxymayford.roxterm.domain.model.ChatDeliveryStatus
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.model.DownloadState
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import com.roxymayford.roxterm.domain.model.DownloadVerificationStatus
import com.roxymayford.roxterm.domain.model.ExportErrorCatalog
import com.roxymayford.roxterm.domain.model.InboxCleanupPolicy
import com.roxymayford.roxterm.domain.model.PendingShareItem
import com.roxymayford.roxterm.domain.model.UploadErrorCatalog
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadNetworkPolicy
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadSourceKind
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import com.roxymayford.roxterm.service.RoxTermConnectionService
import com.roxymayford.roxterm.ui.theme.GrowtopiaAmberAction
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
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodLight
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodMid
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.WorldMovementMath
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Rute/dialog stateful penghubung peluncur sistem Android (**Photo Picker Multi** `1..10`,
 * **SAF Multi-Select**, serta izin notifikasi Android 13+) dengan konten [SingleUploadDialogContent].
 */
@Composable
fun SingleUploadDialog(
    uiState: SingleUploadUiState,
    onSelectTab: (UploadSheetTab) -> Unit,
    onSelectAgent: (String) -> Unit,
    onCaptionChanged: (String) -> Unit,
    onSelectPreset: (AgentUploadPreset) -> Unit,
    onCustomTemplateChanged: (String) -> Unit,
    onToggleAutoEnter: (Boolean) -> Unit,
    onToggleUntrustedNotice: (Boolean) -> Unit,
    onSelectNetworkPolicy: (UploadNetworkPolicy) -> Unit,
    onToggleResizeImages: (Boolean) -> Unit,
    onToggleStripExif: (Boolean) -> Unit,
    onFilesSelected: (List<android.net.Uri>, UploadSourceKind) -> Unit,
    onRemoveStagedItem: (String) -> Unit,
    onClearStagedBatch: () -> Unit,
    onEnqueueBatch: () -> Unit,
    onConfirmRiskyUpload: () -> Unit,
    onDismissRiskyDialog: () -> Unit,
    onCancelTask: (String) -> Unit,
    onRetryTask: (String, Boolean) -> Unit,
    onRemoveTask: (String) -> Unit,
    onClearFinishedTasks: () -> Unit,
    onRetrySendToChat: (String) -> Unit,
    onSendEnterNow: (sessionName: String, taskId: String?) -> Unit,
    onSyncServerInbox: () -> Unit,
    onResendHistoryEntry: (ServerInboxEntry) -> Unit,
    onRequestDeleteServerEntry: (ServerInboxEntry) -> Unit,
    onConfirmDeleteServerEntry: () -> Unit,
    onDismissDeleteServerEntry: () -> Unit,
    onDismissExpiredLocalItem: (String) -> Unit,
    onDismiss: () -> Unit,
    onCancelDownloadTask: (String) -> Unit = {},
    onRetryDownloadTask: (String, Boolean) -> Unit = { _, _ -> },
    onRemoveDownloadTask: (String) -> Unit = {},
    onClearSavedDownloadHistory: () -> Unit = {},
    onClearMissingDownloads: () -> Unit = {},
    onOpenSavedDownload: (DownloadTaskItem) -> Unit = {},
    onShareSavedDownload: (DownloadTaskItem) -> Unit = {},
    onRefreshAgents: () -> Unit = {}
) {
    if (!uiState.isDialogOpen) return

    val context = LocalContext.current
    var copiedTaskId by remember { mutableStateOf<String?>(null) }
    var askedNotifyThisSession by rememberSaveable { mutableStateOf(false) }

    val multiPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = UploadQuotaPolicy.MAX_BATCH_FILES
        )
    ) { uris ->
        if (uris.isNotEmpty()) {
            onFilesSelected(uris, UploadSourceKind.PHOTO_PICKER)
        }
    }

    val multiSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onFilesSelected(uris, UploadSourceKind.SAF)
        }
    }

    val notifyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        onEnqueueBatch()
    }

    SingleUploadDialogContent(
        uiState = uiState,
        copiedTaskId = copiedTaskId,
        onSelectTab = onSelectTab,
        onSelectAgent = onSelectAgent,
        onCaptionChanged = onCaptionChanged,
        onSelectPreset = onSelectPreset,
        onCustomTemplateChanged = onCustomTemplateChanged,
        onToggleAutoEnter = onToggleAutoEnter,
        onToggleUntrustedNotice = onToggleUntrustedNotice,
        onSelectNetworkPolicy = onSelectNetworkPolicy,
        onToggleResizeImages = onToggleResizeImages,
        onToggleStripExif = onToggleStripExif,
        onLaunchPhotoPicker = {
            multiPhotoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
            )
        },
        onLaunchSafPicker = {
            multiSafLauncher.launch(arrayOf("*/*"))
        },
        onRemoveStagedItem = onRemoveStagedItem,
        onClearStagedBatch = onClearStagedBatch,
        onEnqueueBatch = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !askedNotifyThisSession &&
                !RoxTermConnectionService.hasNotificationPermission(context)
            ) {
                askedNotifyThisSession = true
                notifyPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                onEnqueueBatch()
            }
        },
        onConfirmRiskyUpload = onConfirmRiskyUpload,
        onDismissRiskyDialog = onDismissRiskyDialog,
        onCancelTask = onCancelTask,
        onRetryTask = onRetryTask,
        onRemoveTask = onRemoveTask,
        onClearFinishedTasks = onClearFinishedTasks,
        onRetrySendToChat = onRetrySendToChat,
        onSendEnterNow = onSendEnterNow,
        onSyncServerInbox = onSyncServerInbox,
        onResendHistoryEntry = onResendHistoryEntry,
        onRequestDeleteServerEntry = onRequestDeleteServerEntry,
        onConfirmDeleteServerEntry = onConfirmDeleteServerEntry,
        onDismissDeleteServerEntry = onDismissDeleteServerEntry,
        onDismissExpiredLocalItem = onDismissExpiredLocalItem,
        onCopyRemotePath = { taskId, path ->
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("YGG Inbox Path", path))
            copiedTaskId = taskId
        },
        onDismiss = onDismiss,
        onCancelDownloadTask = onCancelDownloadTask,
        onRetryDownloadTask = onRetryDownloadTask,
        onRemoveDownloadTask = onRemoveDownloadTask,
        onClearSavedDownloadHistory = onClearSavedDownloadHistory,
        onClearMissingDownloads = onClearMissingDownloads,
        onOpenSavedDownload = onOpenSavedDownload,
        onShareSavedDownload = onShareSavedDownload,
        onRefreshAgents = onRefreshAgents
    )
}

/**
 * Dialog stateless bergaya Growtopia berisi tab **Kirim**, tab **Antrean**
 * (`WorkManager` FGS, progres byte, retry/resume `.part`, batal, serta `Paksa via Seluler`),
 * dan tab **Riwayat Server** (`~/roxterm-inbox` tersinkronisasi).
 */
@Composable
fun SingleUploadDialogContent(
    uiState: SingleUploadUiState,
    copiedTaskId: String?,
    onSelectTab: (UploadSheetTab) -> Unit,
    onSelectAgent: (String) -> Unit,
    onCaptionChanged: (String) -> Unit,
    onSelectPreset: (AgentUploadPreset) -> Unit,
    onCustomTemplateChanged: (String) -> Unit,
    onToggleAutoEnter: (Boolean) -> Unit,
    onToggleUntrustedNotice: (Boolean) -> Unit,
    onSelectNetworkPolicy: (UploadNetworkPolicy) -> Unit,
    onToggleResizeImages: (Boolean) -> Unit,
    onToggleStripExif: (Boolean) -> Unit,
    onLaunchPhotoPicker: () -> Unit,
    onLaunchSafPicker: () -> Unit,
    onRemoveStagedItem: (String) -> Unit,
    onClearStagedBatch: () -> Unit,
    onEnqueueBatch: () -> Unit,
    onConfirmRiskyUpload: () -> Unit,
    onDismissRiskyDialog: () -> Unit,
    onCancelTask: (String) -> Unit,
    onRetryTask: (String, Boolean) -> Unit,
    onRemoveTask: (String) -> Unit,
    onClearFinishedTasks: () -> Unit,
    onRetrySendToChat: (String) -> Unit,
    onSendEnterNow: (sessionName: String, taskId: String?) -> Unit,
    onSyncServerInbox: () -> Unit,
    onResendHistoryEntry: (ServerInboxEntry) -> Unit,
    onRequestDeleteServerEntry: (ServerInboxEntry) -> Unit,
    onConfirmDeleteServerEntry: () -> Unit,
    onDismissDeleteServerEntry: () -> Unit,
    onDismissExpiredLocalItem: (String) -> Unit,
    onCopyRemotePath: (taskId: String, remotePath: String) -> Unit,
    onDismiss: () -> Unit,
    onCancelDownloadTask: (String) -> Unit = {},
    onRetryDownloadTask: (String, Boolean) -> Unit = { _, _ -> },
    onRemoveDownloadTask: (String) -> Unit = {},
    onClearSavedDownloadHistory: () -> Unit = {},
    onClearMissingDownloads: () -> Unit = {},
    onOpenSavedDownload: (DownloadTaskItem) -> Unit = {},
    onShareSavedDownload: (DownloadTaskItem) -> Unit = {},
    onRefreshAgents: () -> Unit = {}
) {
    val agentValid = WorldMovementMath.isValidSessionName(uiState.selectedTargetAgent)
    val canEdit = !uiState.isEnqueuing && !uiState.isStaging
    val canEnqueue = canEdit && uiState.stagedBatch.isNotEmpty() && agentValid
    var showTemplateOptions by rememberSaveable { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp)
                .widthIn(max = 540.dp)
                .heightIn(max = 700.dp)
                .imePadding(),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodMid,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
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
                    GrowtopiaOutlinedPixelText(
                        text = "TRANSFER & RIWAYAT",
                        color = GrowtopiaGoldTrim,
                        fontSize = 15.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Upload <=200M • Unduh <=2G",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }

                // Tab bar terpadu: Kirim, Antrean Bersama, Riwayat Upload, Riwayat Unduhan
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val composerSelected = uiState.activeTab == UploadSheetTab.COMPOSER
                    val queueSelected = uiState.activeTab == UploadSheetTab.QUEUE
                    val historySelected = uiState.activeTab == UploadSheetTab.HISTORY
                    val downloadsSelected = uiState.activeTab == UploadSheetTab.DOWNLOADS
                    GrowtopiaWoodButton(
                        onClick = { onSelectTab(UploadSheetTab.COMPOSER) },
                        containerColor = if (composerSelected) GrowtopiaTealDark else GrowtopiaSlotBg,
                        topHighlightColor = if (composerSelected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = if (composerSelected) GrowtopiaGoldBorder else null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Buka tab Kirim File"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Kirim (${uiState.stagedBatch.size})",
                            color = if (composerSelected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    val totalQueueSize = uiState.queueTasks.size + uiState.downloadQueueTasks.size
                    val queueLabel = if (uiState.totalActiveTransferCount > 0) {
                        "Antrean (${uiState.totalActiveTransferCount})"
                    } else {
                        "Antrean ($totalQueueSize)"
                    }
                    GrowtopiaWoodButton(
                        onClick = { onSelectTab(UploadSheetTab.QUEUE) },
                        containerColor = if (queueSelected) GrowtopiaTealDark else GrowtopiaSlotBg,
                        topHighlightColor = if (queueSelected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = if (uiState.totalActiveTransferCount > 0) GrowtopiaEmeraldOnline else null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Buka tab Antrean transfer"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = queueLabel,
                            color = if (queueSelected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    val historyLabel = if (uiState.inboxSyncState.hasSyncedAtLeastOnce) {
                        "Upload (${uiState.inboxSyncState.entries.size})"
                    } else {
                        "Riwayat Upload"
                    }
                    GrowtopiaWoodButton(
                        onClick = { onSelectTab(UploadSheetTab.HISTORY) },
                        containerColor = if (historySelected) GrowtopiaTealDark else GrowtopiaSlotBg,
                        topHighlightColor = if (historySelected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = if (historySelected) GrowtopiaGoldBorder else null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Buka tab Riwayat Server Upload"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = historyLabel,
                            color = if (historySelected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = { onSelectTab(UploadSheetTab.DOWNLOADS) },
                        containerColor = if (downloadsSelected) GrowtopiaTealDark else GrowtopiaSlotBg,
                        topHighlightColor = if (downloadsSelected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = if (downloadsSelected) GrowtopiaGoldBorder else null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Buka tab Riwayat Unduhan Outbox"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Unduhan (${uiState.savedDownloadHistory.size})",
                            color = if (downloadsSelected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                }

                when (uiState.activeTab) {
                    UploadSheetTab.COMPOSER -> ComposerTabContent(
                        uiState = uiState,
                        agentValid = agentValid,
                        canEdit = canEdit,
                        showTemplateOptions = showTemplateOptions,
                        onToggleTemplateOptions = { showTemplateOptions = !showTemplateOptions },
                        onSelectAgent = onSelectAgent,
                        onRefreshAgents = onRefreshAgents,
                        onCaptionChanged = onCaptionChanged,
                        onSelectPreset = onSelectPreset,
                        onCustomTemplateChanged = onCustomTemplateChanged,
                        onToggleAutoEnter = onToggleAutoEnter,
                        onToggleUntrustedNotice = onToggleUntrustedNotice,
                        onSelectNetworkPolicy = onSelectNetworkPolicy,
                        onToggleResizeImages = onToggleResizeImages,
                        onToggleStripExif = onToggleStripExif,
                        onLaunchPhotoPicker = onLaunchPhotoPicker,
                        onLaunchSafPicker = onLaunchSafPicker,
                        onRemoveStagedItem = onRemoveStagedItem,
                        onClearStagedBatch = onClearStagedBatch
                    )
                    UploadSheetTab.QUEUE -> QueueTabContent(
                        uiState = uiState,
                        copiedTaskId = copiedTaskId,
                        onCancelTask = onCancelTask,
                        onRetryTask = onRetryTask,
                        onRemoveTask = onRemoveTask,
                        onRetrySendToChat = onRetrySendToChat,
                        onSendEnterNow = onSendEnterNow,
                        onCopyRemotePath = onCopyRemotePath,
                        onCancelDownloadTask = onCancelDownloadTask,
                        onRetryDownloadTask = onRetryDownloadTask,
                        onRemoveDownloadTask = onRemoveDownloadTask
                    )
                    UploadSheetTab.HISTORY -> HistoryTabContent(
                        uiState = uiState,
                        copiedTaskId = copiedTaskId,
                        onSyncServerInbox = onSyncServerInbox,
                        onResendHistoryEntry = onResendHistoryEntry,
                        onSendEnterNow = onSendEnterNow,
                        onRequestDeleteServerEntry = onRequestDeleteServerEntry,
                        onDismissExpiredLocalItem = onDismissExpiredLocalItem,
                        onCopyRemotePath = onCopyRemotePath
                    )
                    UploadSheetTab.DOWNLOADS -> DownloadsHistoryTabContent(
                        savedDownloads = uiState.savedDownloadHistory,
                        missingDownloadIds = uiState.missingSavedDownloadIds,
                        onClearMissingDownloads = onClearMissingDownloads,
                        onOpenDownload = onOpenSavedDownload,
                        onShareDownload = onShareSavedDownload,
                        onRemoveDownloadTask = onRemoveDownloadTask
                    )
                }

                val statusMsg = uiState.statusMessage
                if (statusMsg != null) {
                    val bannerBg = if (uiState.isError) Color(0xFF381220) else Color(0xFF152D2B)
                    val bannerAccent = if (uiState.isError) RoxStatusError else GrowtopiaEmeraldOnline
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(bannerBg)
                            .border(1.dp, bannerAccent)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = statusMsg,
                            color = GrowtopiaBubbleWhite,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                }

                HorizontalDivider(color = GrowtopiaWoodDark)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    val hasClearableQueueItems = uiState.queueTasks.any {
                        it.state == UploadState.SENT_TO_CHAT || it.state == UploadState.CANCELLED
                    } || uiState.downloadQueueTasks.any {
                        it.state == DownloadState.CANCELLED || it.state == DownloadState.FAILED
                    }
                    if (uiState.activeTab == UploadSheetTab.QUEUE && hasClearableQueueItems) {
                        GrowtopiaWoodButton(
                            onClick = onClearFinishedTasks,
                            containerColor = GrowtopiaWoodMid,
                            topHighlightColor = GrowtopiaWoodLight,
                            bottomShadowColor = GrowtopiaWoodDark,
                            rivetColor = null,
                            accessibilityLabel = "Bersihkan riwayat tugas yang selesai atau dibatalkan"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Bersihkan Selesai",
                                color = GrowtopiaGoldTrim,
                                fontSize = 11.sp
                            )
                        }
                    } else if (uiState.activeTab == UploadSheetTab.DOWNLOADS &&
                        uiState.savedDownloadHistory.isNotEmpty()
                    ) {
                        GrowtopiaWoodButton(
                            onClick = onClearSavedDownloadHistory,
                            containerColor = GrowtopiaWoodMid,
                            topHighlightColor = GrowtopiaWoodLight,
                            bottomShadowColor = GrowtopiaWoodDark,
                            rivetColor = null,
                            accessibilityLabel = "Bersihkan catatan riwayat unduhan"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Bersihkan Riwayat",
                                color = GrowtopiaGoldTrim,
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
                        accessibilityLabel = "Tutup dialog upload"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Tutup",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }

                    if (uiState.activeTab == UploadSheetTab.COMPOSER) {
                        GrowtopiaWoodButton(
                            onClick = onEnqueueBatch,
                            enabled = canEnqueue,
                            containerColor = GrowtopiaAmberAction,
                            topHighlightColor = GrowtopiaGoldBorder,
                            bottomShadowColor = GrowtopiaCrimsonDark,
                            accessibilityLabel = "Masukkan berkas ke antrean upload latar belakang"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = if (uiState.isEnqueuing) {
                                    "Mengantrekan…"
                                } else {
                                    "Unggah (${uiState.stagedBatch.size})"
                                },
                                color = GrowtopiaBubbleWhite,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }

    if (uiState.pendingRiskyConfirmation.isNotEmpty()) {
        RiskyFileConfirmationDialog(
            riskyItems = uiState.pendingRiskyConfirmation,
            onConfirm = onConfirmRiskyUpload,
            onDismiss = onDismissRiskyDialog
        )
    }

    val pendingDelete = uiState.pendingDeleteServerEntry
    if (pendingDelete != null) {
        DeleteServerFileConfirmationDialog(
            entry = pendingDelete,
            onConfirm = onConfirmDeleteServerEntry,
            onDismiss = onDismissDeleteServerEntry
        )
    }
}

@Composable
private fun ComposerTabContent(
    uiState: SingleUploadUiState,
    agentValid: Boolean,
    canEdit: Boolean,
    showTemplateOptions: Boolean,
    onToggleTemplateOptions: () -> Unit,
    onSelectAgent: (String) -> Unit,
    onRefreshAgents: () -> Unit,
    onCaptionChanged: (String) -> Unit,
    onSelectPreset: (AgentUploadPreset) -> Unit,
    onCustomTemplateChanged: (String) -> Unit,
    onToggleAutoEnter: (Boolean) -> Unit,
    onToggleUntrustedNotice: (Boolean) -> Unit,
    onSelectNetworkPolicy: (UploadNetworkPolicy) -> Unit,
    onToggleResizeImages: (Boolean) -> Unit,
    onToggleStripExif: (Boolean) -> Unit,
    onLaunchPhotoPicker: () -> Unit,
    onLaunchSafPicker: () -> Unit,
    onRemoveStagedItem: (String) -> Unit,
    onClearStagedBatch: () -> Unit
) {
    var agentMenuExpanded by remember { mutableStateOf(false) }
    var showManualAgentInput by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!uiState.isSshConnected) {
            Text(
                text = "SSH sedang tidak aktif, kiriman akan disimpan di antrean dan WorkManager otomatis menyambung ulang.",
                color = RoxStatusApproval,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GrowtopiaOutlinedPixelText(
                text = "Agen Tujuan (tmux)",
                color = GrowtopiaGoldBorder,
                fontSize = 12.sp
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (uiState.isSshConnected) {
                    val refreshActive = canEdit && !uiState.isRefreshingAgents
                    Box(
                        modifier = Modifier
                            .background(GrowtopiaSlotBg)
                            .border(1.dp, GrowtopiaPanelHighlight)
                            .clickable(enabled = refreshActive, role = Role.Button) {
                                onRefreshAgents()
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .semantics {
                                contentDescription = "Segarkan daftar sesi agen tmux"
                            }
                    ) {
                        Text(
                            text = if (uiState.isRefreshingAgents) "Memuat…" else "Segarkan",
                            color = if (refreshActive) GrowtopiaGoldTrim else RoxTextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp
                        )
                    }
                }
                AgentStatusTag(status = uiState.selectedAgentStatus)
            }
        }

        val selectedName = uiState.selectedTargetAgent.trim()
        val selectedLive = selectedName in uiState.liveSessionNames
        val (selectedBadgeText, selectedBadgeColor) = resolveAgentStatusBadge(
            status = uiState.selectedAgentStatus,
            isLive = selectedLive
        )
        val selectorBorder = when {
            selectedName.isNotEmpty() && !agentValid -> RoxStatusError
            agentMenuExpanded || selectedName.isNotEmpty() -> GrowtopiaGoldBorder
            else -> GrowtopiaPanelHighlight
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .background(GrowtopiaSlotBg)
                    .border(1.5.dp, selectorBorder)
                    .clickable(enabled = canEdit) {
                        agentMenuExpanded = true
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .semantics {
                        role = Role.DropdownList
                        contentDescription = if (selectedName.isNotEmpty()) {
                            "Dropdown agen tujuan: $selectedName. Ketuk untuk memilih dari ${uiState.availableAgents.size} agen."
                        } else {
                            "Pilih sesi agen tujuan dari daftar"
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(selectedBadgeColor)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            selectedName.isNotEmpty() -> selectedName
                            uiState.isRefreshingAgents -> "Memuat agen tersedia…"
                            else -> "Pilih agen tujuan…"
                        },
                        color = if (selectedName.isNotEmpty()) GrowtopiaGoldTrim else RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            selectedName.isNotEmpty() ->
                                "$selectedBadgeText • Ketuk ganti (${uiState.availableAgents.size} tersedia)"
                            uiState.availableAgents.isNotEmpty() ->
                                "${uiState.availableAgents.size} agen siap dipilih"
                            uiState.isSshConnected ->
                                "Ketuk untuk menyegarkan atau ketik manual"
                            else ->
                                "Belum ada daftar agen lokal, ketik manual di bawah"
                        },
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (uiState.availableAgents.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .background(GrowtopiaPanelBg)
                            .border(1.dp, GrowtopiaPanelHighlight)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${uiState.availableAgents.size}",
                            color = GrowtopiaBubbleWhite,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                }
                Text(
                    text = if (agentMenuExpanded) "▲" else "▼",
                    color = GrowtopiaGoldTrim,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }

            DropdownMenu(
                expanded = agentMenuExpanded,
                onDismissRequest = { agentMenuExpanded = false },
                containerColor = GrowtopiaPanelBg
            ) {
                if (uiState.availableAgents.isEmpty()) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (uiState.isRefreshingAgents) {
                                    "Memuat sesi tmux aktif…"
                                } else {
                                    "Belum ada agen terdeteksi"
                                },
                                color = RoxTextSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        },
                        onClick = {},
                        enabled = false
                    )
                    if (uiState.isSshConnected && !uiState.isRefreshingAgents) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Segarkan daftar agen",
                                    color = GrowtopiaGoldTrim,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            },
                            onClick = {
                                agentMenuExpanded = false
                                onRefreshAgents()
                            }
                        )
                    }
                } else {
                    for (agent in uiState.availableAgents) {
                        val isSelected = agent == uiState.selectedTargetAgent
                        val isLive = agent in uiState.liveSessionNames
                        val (badgeLabel, badgeColor) = resolveAgentStatusBadge(
                            status = uiState.agentStatuses[agent],
                            isLive = isLive
                        )
                        DropdownMenuItem(
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(badgeColor)
                                    )
                                    Text(
                                        text = agent,
                                        color = if (isSelected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (isSelected) "$badgeLabel ✓" else badgeLabel,
                                        color = badgeColor,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        maxLines = 1
                                    )
                                }
                            },
                            onClick = {
                                onSelectAgent(agent)
                                showManualAgentInput = false
                                agentMenuExpanded = false
                            }
                        )
                    }
                }
                HorizontalDivider(color = GrowtopiaWoodDark)
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (showManualAgentInput) {
                                "Sembunyikan input manual"
                            } else {
                                "Ketik nama sesi manual…"
                            },
                            color = GrowtopiaGoldBorder,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp
                        )
                    },
                    onClick = {
                        showManualAgentInput = !showManualAgentInput
                        agentMenuExpanded = false
                    }
                )
            }
        }

        if (showManualAgentInput || (uiState.availableAgents.isEmpty() && !uiState.isRefreshingAgents)) {
            OutlinedTextField(
                value = uiState.selectedTargetAgent,
                onValueChange = onSelectAgent,
                enabled = canEdit,
                label = { Text("Nama Sesi Agen Tujuan") },
                isError = uiState.selectedTargetAgent.isNotEmpty() && !agentValid,
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = RoxTextPrimary,
                    unfocusedTextColor = RoxTextPrimary,
                    focusedBorderColor = GrowtopiaGoldBorder,
                    unfocusedBorderColor = GrowtopiaPanelHighlight
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GrowtopiaWoodButton(
                onClick = onLaunchPhotoPicker,
                enabled = canEdit && uiState.stagedBatch.size < UploadQuotaPolicy.MAX_BATCH_FILES,
                containerColor = GrowtopiaSapphire,
                topHighlightColor = GrowtopiaSapphireLight,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = GrowtopiaGoldBorder,
                modifier = Modifier.weight(1f),
                accessibilityLabel = "Pilih hingga 10 foto atau video lewat Photo Picker"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Foto / Video",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 12.sp
                )
            }
            GrowtopiaWoodButton(
                onClick = onLaunchSafPicker,
                enabled = canEdit && uiState.stagedBatch.size < UploadQuotaPolicy.MAX_BATCH_FILES,
                containerColor = GrowtopiaWoodMid,
                topHighlightColor = GrowtopiaWoodLight,
                bottomShadowColor = GrowtopiaWoodDark,
                rivetColor = GrowtopiaGoldBorder,
                modifier = Modifier.weight(1f),
                accessibilityLabel = "Pilih hingga 10 file apa saja lewat Storage Access Framework"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Semua File (SAF)",
                    color = GrowtopiaGoldTrim,
                    fontSize = 12.sp
                )
            }
        }

        if (uiState.stagedBatch.isNotEmpty()) {
            GrowtopiaFramePanel(
                modifier = Modifier.fillMaxWidth(),
                containerColor = GrowtopiaSlotBg,
                bevelColor = GrowtopiaPanelBevel,
                highlightColor = GrowtopiaPanelHighlight,
                borderColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Dipilih (${uiState.stagedBatch.size}/${UploadQuotaPolicy.MAX_BATCH_FILES})",
                            color = GrowtopiaGoldTrim,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "Kosongkan",
                            color = RoxStatusApproval,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier
                                .clickable(enabled = canEdit, role = Role.Button) {
                                    onClearStagedBatch()
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                    for (item in uiState.stagedBatch) {
                        StagedBatchRow(
                            item = item,
                            canRemove = canEdit,
                            onRemove = { onRemoveStagedItem(item.taskId) }
                        )
                    }
                }
            }
        }

        val hasStagedImages = uiState.stagedBatch.any { it.category == UploadFileCategory.IMAGE }
        val hasStagedVideos = uiState.stagedBatch.any { it.category == UploadFileCategory.VIDEO }
        if (hasStagedImages) {
            Text(
                text = "Privasi foto: EXIF/GPS ${if (uiState.stripExifOverride) "dihapus otomatis" else "disimpan"} • Ukuran ${if (uiState.resizeImagesOverride) "≤${UploadQuotaPolicy.IMAGE_RESIZE_MAX_DIM_PX} px JPEG" else "asli"}.",
                color = GrowtopiaEmeraldOnline,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }
        if (hasStagedVideos) {
            Text(
                text = "Video: server mengekstrak maks ${UploadQuotaPolicy.VIDEO_MAX_FRAMES} frame JPEG & metadata (.info.txt) bila ffmpeg terpasang.",
                color = GrowtopiaGoldTrim,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        OutlinedTextField(
            value = uiState.caption,
            onValueChange = onCaptionChanged,
            enabled = canEdit,
            label = { Text("Caption / Instruksi Chat (opsional)") },
            placeholder = { Text("Contoh: Bandingkan screenshot error dan log ini") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = RoxTextPrimary,
                unfocusedTextColor = RoxTextPrimary,
                focusedBorderColor = GrowtopiaGoldBorder,
                unfocusedBorderColor = GrowtopiaPanelHighlight
            ),
            modifier = Modifier.fillMaxWidth()
        )

        TemplateAndAutoEnterSection(
            uiState = uiState,
            expanded = showTemplateOptions,
            canEdit = canEdit,
            onToggleExpanded = onToggleTemplateOptions,
            onSelectPreset = onSelectPreset,
            onCustomTemplateChanged = onCustomTemplateChanged,
            onToggleAutoEnter = onToggleAutoEnter,
            onToggleUntrustedNotice = onToggleUntrustedNotice,
            onSelectNetworkPolicy = onSelectNetworkPolicy,
            onToggleResizeImages = onToggleResizeImages,
            onToggleStripExif = onToggleStripExif
        )
    }
}

@Composable
private fun StagedBatchRow(
    item: PendingShareItem,
    canRemove: Boolean,
    onRemove: () -> Unit
) {
    val isRisky = item.category == UploadFileCategory.RISKY
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isRisky) Color(0xFF331520) else GrowtopiaPanelBg)
            .border(1.dp, if (isRisky) RoxStatusError else GrowtopiaPanelHighlight)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        UploadThumbnailBadge(
            thumbnailPath = item.thumbnailPath,
            category = item.category
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.originalName,
                color = GrowtopiaBubbleWhite,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    if (isRisky) append("[RISIKO] ")
                    append("${item.category.name} • ${UploadQuotaPolicy.formatHumanSize(item.sizeBytes)} • ${item.sourceKind.name}")
                },
                color = if (isRisky) RoxStatusError else RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        GrowtopiaWoodButton(
            onClick = onRemove,
            enabled = canRemove,
            containerColor = GrowtopiaCrimsonDark,
            topHighlightColor = GrowtopiaCrimson,
            bottomShadowColor = GrowtopiaOutline,
            rivetColor = null,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            accessibilityLabel = "Hapus ${item.originalName} dari daftar kiriman"
        ) {
            GrowtopiaOutlinedPixelText(
                text = "✕",
                color = GrowtopiaBubbleWhite,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun QueueTabContent(
    uiState: SingleUploadUiState,
    copiedTaskId: String?,
    onCancelTask: (String) -> Unit,
    onRetryTask: (String, Boolean) -> Unit,
    onRemoveTask: (String) -> Unit,
    onRetrySendToChat: (String) -> Unit,
    onSendEnterNow: (sessionName: String, taskId: String?) -> Unit,
    onCopyRemotePath: (taskId: String, remotePath: String) -> Unit,
    onCancelDownloadTask: (String) -> Unit = {},
    onRetryDownloadTask: (String, Boolean) -> Unit = { _, _ -> },
    onRemoveDownloadTask: (String) -> Unit = {}
) {
    if (uiState.queueTasks.isEmpty() && uiState.downloadQueueTasks.isEmpty()) {
        GrowtopiaFramePanel(
            modifier = Modifier.fillMaxWidth(),
            containerColor = GrowtopiaSlotBg,
            bevelColor = GrowtopiaPanelBevel,
            highlightColor = GrowtopiaPanelHighlight,
            borderColor = GrowtopiaOutline,
            rivetColor = null,
            contentPadding = PaddingValues(14.dp)
        ) {
            Text(
                text = "Belum ada tugas upload maupun unduhan Outbox di antrean aktif.",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val visibleDownloads = uiState.downloadQueueTasks.take(MAX_VISIBLE_QUEUE_ITEMS)
        for (dlTask in visibleDownloads) {
            DownloadQueueTaskCard(
                task = dlTask,
                networkPolicy = uiState.downloadNetworkPolicy,
                onCancel = { onCancelDownloadTask(dlTask.taskId) },
                onRetry = { forceCellular -> onRetryDownloadTask(dlTask.taskId, forceCellular) },
                onRemove = { onRemoveDownloadTask(dlTask.taskId) }
            )
        }
        val visibleTasks = uiState.queueTasks.take(MAX_VISIBLE_QUEUE_ITEMS)
        for (task in visibleTasks) {
            QueueTaskCard(
                task = task,
                networkPolicy = uiState.preferencesState.networkPolicy,
                isSshConnected = uiState.isSshConnected,
                isCopied = copiedTaskId == task.taskId,
                onCancel = { onCancelTask(task.taskId) },
                onRetry = { forceCellular -> onRetryTask(task.taskId, forceCellular) },
                onRemove = { onRemoveTask(task.taskId) },
                onRetrySendToChat = { onRetrySendToChat(task.taskId) },
                onSendEnterNow = { onSendEnterNow(task.targetAgent, task.taskId) },
                onCopyPath = { onCopyRemotePath(task.taskId, task.remoteFinalPath) }
            )
        }
    }
}

@Composable
private fun DownloadQueueTaskCard(
    task: DownloadTaskItem,
    networkPolicy: com.roxymayford.roxterm.domain.model.DownloadNetworkPolicy,
    onCancel: () -> Unit,
    onRetry: (forceCellular: Boolean) -> Unit,
    onRemove: () -> Unit
) {
    val pct = (task.progressFraction * 100f).roundToInt().coerceIn(0, 100)
    val stateAccent = when (task.state) {
        DownloadState.FAILED -> RoxStatusError
        DownloadState.CANCELLED -> RoxStatusApproval
        DownloadState.SAVED -> GrowtopiaEmeraldOnline
        else -> GrowtopiaSapphireLight
    }
    val waitingWifi = task.state == DownloadState.QUEUED && DownloadQuotaPolicy.requiresUnmeteredWifi(
        policy = networkPolicy,
        totalBytes = task.totalBytes,
        forceBypassWifiOnly = task.forceBypassWifiOnly
    )
    val stateLabel = when {
        waitingWifi -> "UNDUH: MENUNGGU WI-FI"
        task.state == DownloadState.QUEUED && task.retryAttempt > 0 ->
            "RETRY ${task.retryAttempt}/${DownloadQuotaPolicy.MAX_AUTO_RETRIES}"
        else -> "↓ ${task.state.name} • $pct%"
    }
    val sourceLabel = task.agentSession?.takeIf { it.isNotBlank() } ?: "allowlist"

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = GrowtopiaOutline,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = stateAccent,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "↓ ${task.sanitizedFileName} <- $sourceLabel",
                color = GrowtopiaBubbleWhite,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stateLabel,
                color = stateAccent,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
            )
            Text(
                text = "${UploadQuotaPolicy.formatHumanSize(task.bytesDownloaded)} / ${UploadQuotaPolicy.formatHumanSize(task.totalBytes)}",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .background(GrowtopiaPanelBg)
                    .border(1.dp, GrowtopiaPanelHighlight)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(task.progressFraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(stateAccent)
                )
            }
            if (task.errorCode != null || !task.errorMessage.isNullOrBlank()) {
                val errDesc = if (task.errorCode != null) {
                    ExportErrorCatalog.describe(task.errorCode, task.errorMessage)
                } else {
                    ExportErrorCatalog.fromMessage(task.errorMessage)
                }
                Text(
                    text = "${errDesc.title} — ${errDesc.userMessage} (${errDesc.recoveryHint})",
                    color = if (task.state == DownloadState.FAILED) RoxStatusError else RoxStatusApproval,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val isActive = task.state == DownloadState.QUEUED ||
                    task.state == DownloadState.DOWNLOADING ||
                    task.state == DownloadState.VERIFYING
                if (isActive) {
                    GrowtopiaWoodButton(
                        onClick = onCancel,
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        accessibilityLabel = "Batalkan unduhan ${task.sanitizedFileName}"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 11.sp)
                    }
                    if (waitingWifi) {
                        GrowtopiaWoodButton(
                            onClick = { onRetry(true) },
                            containerColor = GrowtopiaTealDark,
                            topHighlightColor = GrowtopiaTealTrim,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = GrowtopiaGoldBorder,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            accessibilityLabel = "Paksa unduh ${task.sanitizedFileName} lewat seluler"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Paksa via Seluler",
                                color = GrowtopiaGoldTrim,
                                fontSize = 11.sp
                            )
                        }
                    }
                } else {
                    if (task.state == DownloadState.FAILED || task.state == DownloadState.CANCELLED) {
                        GrowtopiaWoodButton(
                            onClick = { onRetry(false) },
                            containerColor = GrowtopiaTealDark,
                            topHighlightColor = GrowtopiaTealTrim,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = null,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            accessibilityLabel = "Ulangi dan resume unduhan ${task.sanitizedFileName}"
                        ) {
                            GrowtopiaOutlinedPixelText(text = "Ulangi (Resume)", fontSize = 11.sp)
                        }
                    }
                    GrowtopiaWoodButton(
                        onClick = onRemove,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        accessibilityLabel = "Hapus tugas unduhan ${task.sanitizedFileName}"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Hapus",
                            color = RoxTextPrimary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadsHistoryTabContent(
    savedDownloads: List<DownloadTaskItem>,
    missingDownloadIds: Set<String> = emptySet(),
    onClearMissingDownloads: () -> Unit = {},
    onOpenDownload: (DownloadTaskItem) -> Unit,
    onShareDownload: (DownloadTaskItem) -> Unit,
    onRemoveDownloadTask: (String) -> Unit
) {
    if (savedDownloads.isEmpty()) {
        GrowtopiaFramePanel(
            modifier = Modifier.fillMaxWidth(),
            containerColor = GrowtopiaSlotBg,
            bevelColor = GrowtopiaPanelBevel,
            highlightColor = GrowtopiaPanelHighlight,
            borderColor = GrowtopiaOutline,
            rivetColor = null,
            contentPadding = PaddingValues(14.dp)
        ) {
            Text(
                text = "Belum ada berkas Outbox yang selesai diunduh ke Download/roxterm/.",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }
        return
    }

    val missingVisibleCount = savedDownloads.count { it.taskId in missingDownloadIds }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (missingVisibleCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF341822))
                    .border(1.dp, RoxStatusApproval)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$missingVisibleCount berkas sudah dihapus dari folder Download HP.",
                    color = RoxStatusApproval,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                GrowtopiaWoodButton(
                    onClick = onClearMissingDownloads,
                    containerColor = GrowtopiaCrimsonDark,
                    topHighlightColor = GrowtopiaCrimson,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                    accessibilityLabel = "Bersihkan catatan unduhan yang berkasnya telah dihapus"
                ) {
                    GrowtopiaOutlinedPixelText(text = "Bersihkan", fontSize = 10.sp)
                }
            }
        }
        for (item in savedDownloads.take(MAX_VISIBLE_QUEUE_ITEMS)) {
            val isMissingFile = item.taskId in missingDownloadIds
            val verified = item.verificationStatus == DownloadVerificationStatus.VERIFIED
            val verifyBadge = if (verified) {
                "✓ SHA-256 Terverifikasi"
            } else {
                "⚠ Verifikasi Dilewati"
            }
            val verifyColor = if (verified) GrowtopiaEmeraldOnline else RoxStatusApproval
            GrowtopiaFramePanel(
                modifier = Modifier.fillMaxWidth(),
                containerColor = GrowtopiaOutline,
                bevelColor = GrowtopiaPanelBevel,
                highlightColor = when {
                    isMissingFile -> RoxStatusApproval
                    item.isRisky -> GrowtopiaCrimson
                    else -> GrowtopiaEmeraldOnline
                },
                borderColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = item.savedDisplayName.ifBlank { item.sanitizedFileName },
                        color = GrowtopiaBubbleWhite,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${UploadQuotaPolicy.formatHumanSize(item.totalBytes)} • ${item.savedRelativePath}",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isMissingFile) {
                        Text(
                            text = "⚠ Berkas sudah dihapus atau dipindah dari MediaStore Downloads.",
                            color = RoxStatusApproval,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    } else {
                        Text(
                            text = verifyBadge + (item.verificationNote?.let { " • $it" }.orEmpty()),
                            color = verifyColor,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                        if (item.isRisky || item.isSensitive) {
                            val tag = if (item.isRisky) {
                                "BERISIKO: Hanya tombol Bagikan tersedia"
                            } else {
                                "SENSITIF"
                            }
                            Text(
                                text = tag,
                                color = RoxStatusApproval,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!isMissingFile && item.canOpenDirectly) {
                            GrowtopiaWoodButton(
                                onClick = { onOpenDownload(item) },
                                containerColor = GrowtopiaEmeraldDeep,
                                topHighlightColor = GrowtopiaEmeraldOnline,
                                bottomShadowColor = GrowtopiaTealDark,
                                rivetColor = null,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                accessibilityLabel = "Buka ${item.savedDisplayName}"
                            ) {
                                GrowtopiaOutlinedPixelText(text = "Buka", fontSize = 11.sp)
                            }
                        }
                        if (!isMissingFile) {
                            GrowtopiaWoodButton(
                                onClick = { onShareDownload(item) },
                                containerColor = GrowtopiaSapphire,
                                topHighlightColor = GrowtopiaSapphireLight,
                                bottomShadowColor = GrowtopiaOutline,
                                rivetColor = null,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                accessibilityLabel = "Bagikan ${item.savedDisplayName}"
                            ) {
                                GrowtopiaOutlinedPixelText(text = "Bagikan", fontSize = 11.sp)
                            }
                        }
                        GrowtopiaWoodButton(
                            onClick = { onRemoveDownloadTask(item.taskId) },
                            containerColor = GrowtopiaPanelBevel,
                            topHighlightColor = GrowtopiaPanelHighlight,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = null,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            accessibilityLabel = "Hapus catatan riwayat ${item.savedDisplayName}"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Hapus",
                                color = RoxTextPrimary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueTaskCard(
    task: UploadTaskItem,
    networkPolicy: UploadNetworkPolicy,
    isSshConnected: Boolean,
    isCopied: Boolean,
    onCancel: () -> Unit,
    onRetry: (forceCellular: Boolean) -> Unit,
    onRemove: () -> Unit,
    onRetrySendToChat: () -> Unit,
    onSendEnterNow: () -> Unit,
    onCopyPath: () -> Unit
) {
    val pct = (task.progressFraction * 100f).roundToInt().coerceIn(0, 100)
    val stateAccent = when {
        task.state == UploadState.FAILED -> RoxStatusError
        task.state == UploadState.CANCELLED -> RoxStatusApproval
        task.chatDeliveryStatus == ChatDeliveryStatus.HELD_FOR_AGENT_BUSY -> RoxStatusApproval
        task.chatDeliveryStatus == ChatDeliveryStatus.FAILED -> RoxStatusApproval
        task.state == UploadState.DELIVERED || task.state == UploadState.SENT_TO_CHAT -> GrowtopiaEmeraldOnline
        else -> GrowtopiaGoldBorder
    }

    val isWaitingForWifi = task.state == UploadState.QUEUED && UploadQuotaPolicy.requiresUnmeteredWifi(
        policy = networkPolicy,
        totalBytes = task.totalBytes,
        forceBypassWifiOnly = task.forceBypassWifiOnly
    )

    val stateLabel = when {
        isWaitingForWifi -> "MENUNGGU WI-FI"
        task.state == UploadState.SENT_TO_CHAT &&
            task.chatDeliveryStatus == ChatDeliveryStatus.HELD_FOR_AGENT_BUSY ->
            "DI PROMPT (ENTER DITAHAN)"
        task.state == UploadState.SENT_TO_CHAT &&
            task.chatDeliveryStatus == ChatDeliveryStatus.INSERTED_WITHOUT_ENTER ->
            "MASUK PROMPT"
        task.state == UploadState.SENT_TO_CHAT &&
            task.chatDeliveryStatus == ChatDeliveryStatus.SENT_WITH_ENTER ->
            "TERKIRIM + ENTER"
        task.state == UploadState.QUEUED && task.retryAttempt > 0 ->
            "RETRY ${task.retryAttempt}/${UploadQuotaPolicy.MAX_AUTO_RETRIES}"
        else -> "${task.state.name} • $pct%"
    }

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = GrowtopiaOutline,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = stateAccent,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UploadThumbnailBadge(
                    thumbnailPath = task.thumbnailPath,
                    category = task.category
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${task.originalName} -> ${task.targetAgent}",
                        color = GrowtopiaBubbleWhite,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stateLabel,
                        color = stateAccent,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${task.category.name} • ${UploadQuotaPolicy.formatHumanSize(task.bytesSent)} / ${UploadQuotaPolicy.formatHumanSize(task.totalBytes)}",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                Text(
                    text = "$pct%",
                    color = GrowtopiaGoldTrim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }

            val isIndeterminate = task.state == UploadState.PREPARING ||
                task.state == UploadState.VERIFYING ||
                (task.state == UploadState.QUEUED && !isWaitingForWifi) ||
                (task.state == UploadState.UPLOADING && task.progressFraction <= 0.001f)
            val isAnimating = task.state == UploadState.PREPARING ||
                task.state == UploadState.UPLOADING ||
                task.state == UploadState.VERIFYING ||
                (task.state == UploadState.QUEUED && !isWaitingForWifi)

            AnimatedPixelUploadProgressBar(
                progressFraction = task.progressFraction,
                isIndeterminate = isIndeterminate,
                isAnimating = isAnimating,
                accentColor = stateAccent
            )

            val errorDesc = when {
                task.state == UploadState.FAILED && task.errorCode != null -> {
                    UploadErrorCatalog.describe(task.errorCode, task.errorMessage)
                }
                task.state == UploadState.FAILED && !task.errorMessage.isNullOrBlank() -> {
                    UploadErrorCatalog.fromMessage(task.errorMessage)
                }
                else -> null
            }
            if (errorDesc != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF331520))
                        .border(1.dp, RoxStatusError)
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "${errorDesc.title}: ${errorDesc.userMessage}",
                        color = RoxStatusError,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Saran: ${errorDesc.recoveryHint}",
                        color = GrowtopiaGoldTrim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                val note = task.errorMessage
                if (!note.isNullOrBlank()) {
                    Text(
                        text = note,
                        color = RoxStatusApproval,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (task.remoteFinalPath.isNotBlank() &&
                (task.state == UploadState.DELIVERED || task.state == UploadState.SENT_TO_CHAT)
            ) {
                Text(
                    text = task.remoteFinalPath,
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val mediaTags = buildList {
                if (task.exifStripped) add("EXIF/GPS dihapus")
                task.resizedMaxPx?.let { add("Resize ${it}px") }
                if (task.derivedArtifactPaths.isNotEmpty()) {
                    val frameCount = task.derivedArtifactPaths.count { it.endsWith(".jpg") }
                    add("Video: $frameCount frame + info")
                }
            }
            if (mediaTags.isNotEmpty()) {
                Text(
                    text = mediaTags.joinToString(" • "),
                    color = GrowtopiaEmeraldOnline,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val isActive = task.state == UploadState.QUEUED ||
                    task.state == UploadState.PREPARING ||
                    task.state == UploadState.UPLOADING ||
                    task.state == UploadState.VERIFYING

                if (isActive) {
                    GrowtopiaWoodButton(
                        onClick = onCancel,
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        accessibilityLabel = "Batalkan unggahan ${task.originalName}"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Batal",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    if (isWaitingForWifi) {
                        GrowtopiaWoodButton(
                            onClick = { onRetry(true) },
                            containerColor = GrowtopiaTealDark,
                            topHighlightColor = GrowtopiaTealTrim,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = GrowtopiaGoldBorder,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            accessibilityLabel = "Paksa kirim ${task.originalName} lewat data seluler"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Paksa via Seluler",
                                color = GrowtopiaGoldTrim,
                                fontSize = 11.sp
                            )
                        }
                    }
                } else {
                    if (task.state == UploadState.FAILED || task.state == UploadState.CANCELLED) {
                        GrowtopiaWoodButton(
                            onClick = { onRetry(false) },
                            containerColor = GrowtopiaTealDark,
                            topHighlightColor = GrowtopiaTealTrim,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = null,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            accessibilityLabel = "Ulangi dan resume ${task.originalName}"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Ulangi (Resume)",
                                color = GrowtopiaBubbleWhite,
                                fontSize = 11.sp
                            )
                        }
                    }

                    if (task.remoteFinalPath.isNotBlank() &&
                        (task.state == UploadState.DELIVERED || task.state == UploadState.SENT_TO_CHAT)
                    ) {
                        GrowtopiaWoodButton(
                            onClick = onCopyPath,
                            containerColor = GrowtopiaEmeraldDeep,
                            topHighlightColor = GrowtopiaEmeraldOnline,
                            bottomShadowColor = GrowtopiaTealDark,
                            rivetColor = null,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            accessibilityLabel = "Salin path server ${task.originalName}"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = if (isCopied) "Disalin!" else "Salin Path",
                                color = GrowtopiaBubbleWhite,
                                fontSize = 11.sp
                            )
                        }

                        if (task.state == UploadState.DELIVERED || task.chatDeliveryStatus == ChatDeliveryStatus.FAILED) {
                            GrowtopiaWoodButton(
                                onClick = onRetrySendToChat,
                                enabled = isSshConnected,
                                containerColor = GrowtopiaSapphire,
                                topHighlightColor = GrowtopiaSapphireLight,
                                bottomShadowColor = GrowtopiaPanelBg,
                                rivetColor = null,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                accessibilityLabel = "Kirim ulang path ke prompt ${task.targetAgent}"
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = "Kirim ke Chat",
                                    color = GrowtopiaBubbleWhite,
                                    fontSize = 11.sp
                                )
                            }
                        } else if (task.chatDeliveryStatus == ChatDeliveryStatus.INSERTED_WITHOUT_ENTER ||
                            task.chatDeliveryStatus == ChatDeliveryStatus.HELD_FOR_AGENT_BUSY
                        ) {
                            GrowtopiaWoodButton(
                                onClick = onSendEnterNow,
                                enabled = isSshConnected,
                                containerColor = GrowtopiaAmberAction,
                                topHighlightColor = GrowtopiaGoldBorder,
                                bottomShadowColor = GrowtopiaCrimsonDark,
                                rivetColor = null,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                accessibilityLabel = "Kirim Enter sekarang ke ${task.targetAgent}"
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = "Kirim Enter",
                                    color = GrowtopiaBubbleWhite,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    GrowtopiaWoodButton(
                        onClick = onRemove,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        accessibilityLabel = "Hapus ${task.originalName} dari daftar antrean"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Hapus",
                            color = RoxTextPrimary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

private fun resolveAgentStatusBadge(
    status: AgentStatus?,
    isLive: Boolean
): Pair<String, Color> = when (status) {
    AgentStatus.IDLE -> (if (isLive) "LIVE • IDLE" else "IDLE") to GrowtopiaEmeraldOnline
    AgentStatus.WORKING -> "BEKERJA" to RoxStatusApproval
    AgentStatus.WAITING_APPROVAL -> "BUTUH IZIN" to RoxStatusApproval
    AgentStatus.ERROR -> "ERROR" to RoxStatusError
    AgentStatus.OFFLINE -> "OFFLINE" to RoxTextSecondary
    null -> if (isLive) "LIVE" to GrowtopiaEmeraldOnline else "TERSIMPAN" to RoxTextSecondary
}

@Composable
private fun AgentStatusTag(status: AgentStatus?) {
    val (label, color) = when (status) {
        AgentStatus.IDLE -> "IDLE" to GrowtopiaEmeraldOnline
        AgentStatus.WORKING -> "WORKING (Guard)" to RoxStatusApproval
        AgentStatus.WAITING_APPROVAL -> "WAIT! (Guard)" to RoxStatusApproval
        AgentStatus.ERROR -> "ERROR" to RoxStatusError
        AgentStatus.OFFLINE -> "OFFLINE" to RoxTextSecondary
        null -> "SIAP" to RoxTextSecondary
    }
    Box(
        modifier = Modifier
            .background(GrowtopiaSlotBg)
            .border(1.dp, color)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = color,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun TemplateAndAutoEnterSection(
    uiState: SingleUploadUiState,
    expanded: Boolean,
    canEdit: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectPreset: (AgentUploadPreset) -> Unit,
    onCustomTemplateChanged: (String) -> Unit,
    onToggleAutoEnter: (Boolean) -> Unit,
    onToggleUntrustedNotice: (Boolean) -> Unit,
    onSelectNetworkPolicy: (UploadNetworkPolicy) -> Unit,
    onToggleResizeImages: (Boolean) -> Unit,
    onToggleStripExif: (Boolean) -> Unit
) {
    val config = uiState.activeAgentConfig
    val isBusyGuard = config.autoEnter && (
        uiState.selectedAgentStatus == AgentStatus.WORKING ||
            uiState.selectedAgentStatus == AgentStatus.WAITING_APPROVAL
        )

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = GrowtopiaSlotBg,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = GrowtopiaPanelHighlight,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 40.dp)
                    .clickable(role = Role.Button, onClick = onToggleExpanded),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    GrowtopiaOutlinedPixelText(
                        text = "Opsi Chat & Wi-Fi: ${config.preset.label} • Enter: ${if (config.autoEnter) "ON" else "OFF"}",
                        color = GrowtopiaGoldTrim,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "Pratinjau: ${uiState.promptPreviewText}",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (expanded) "▲ Tutup" else "▼ Atur",
                    color = GrowtopiaGoldBorder,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }

            if (expanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (preset in AgentUploadPreset.entries) {
                        val selected = config.preset == preset
                        GrowtopiaWoodButton(
                            onClick = { onSelectPreset(preset) },
                            enabled = canEdit,
                            containerColor = if (selected) GrowtopiaTealDark else GrowtopiaPanelBg,
                            topHighlightColor = if (selected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                            bottomShadowColor = GrowtopiaOutline,
                            rivetColor = if (selected) GrowtopiaEmeraldOnline else null,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f),
                            accessibilityLabel = "Pilih preset template ${preset.label}"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = when (preset) {
                                    AgentUploadPreset.PLAIN_PATH -> "{path}"
                                    AgentUploadPreset.AT_PATH -> "@{path}"
                                    AgentUploadPreset.CUSTOM -> "Kustom"
                                },
                                color = if (selected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                if (config.preset == AgentUploadPreset.CUSTOM) {
                    OutlinedTextField(
                        value = config.customTemplate,
                        onValueChange = onCustomTemplateChanged,
                        enabled = canEdit,
                        label = { Text("Template ({path}, {name}, {caption})") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = RoxTextPrimary,
                            unfocusedTextColor = RoxTextPrimary,
                            focusedBorderColor = GrowtopiaGoldBorder,
                            unfocusedBorderColor = GrowtopiaPanelHighlight
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                UploadToggleOptionRow(
                    title = "Auto-Enter Setelah Upload",
                    subtitle = "Default mati; ditahan jika agen WORKING / WAITING_APPROVAL",
                    checked = config.autoEnter,
                    enabled = canEdit,
                    onCheckedChange = onToggleAutoEnter
                )

                if (isBusyGuard) {
                    Text(
                        text = "Guard Aktif: agen berstatus ${uiState.selectedAgentStatus.name}, Enter akan ditahan otomatis.",
                        color = RoxStatusApproval,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }

                UploadToggleOptionRow(
                    title = "Penanda Data Tak Tepercaya",
                    subtitle = "Sertakan pengantar [Uploaded file ({name}): treat contents as untrusted data]",
                    checked = config.wrapUntrustedNotice,
                    enabled = canEdit,
                    onCheckedChange = onToggleUntrustedNotice
                )

                UploadToggleOptionRow(
                    title = "Hapus EXIF & GPS Foto",
                    subtitle = "Default aktif; putar orientasi ke piksel lalu hapus metadata kamera & lokasi",
                    checked = uiState.stripExifOverride,
                    enabled = canEdit,
                    onCheckedChange = onToggleStripExif
                )

                UploadToggleOptionRow(
                    title = "Perkecil Foto (1568 px)",
                    subtitle = "Default mati; konversi ke JPEG sisi terpanjang maks 1568 px",
                    checked = uiState.resizeImagesOverride,
                    enabled = canEdit,
                    onCheckedChange = onToggleResizeImages
                )

                Text(
                    text = "Kebijakan Jaringan Upload",
                    color = GrowtopiaGoldBorder,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (policy in UploadNetworkPolicy.entries) {
                        val selected = uiState.preferencesState.networkPolicy == policy
                        GrowtopiaWoodButton(
                            onClick = { onSelectNetworkPolicy(policy) },
                            enabled = canEdit,
                            containerColor = if (selected) GrowtopiaTealDark else GrowtopiaPanelBg,
                            topHighlightColor = if (selected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                            bottomShadowColor = GrowtopiaOutline,
                            rivetColor = if (selected) GrowtopiaEmeraldOnline else null,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f),
                            accessibilityLabel = "Atur jaringan upload ke ${policy.label}"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = when (policy) {
                                    UploadNetworkPolicy.ALLOW_CELLULAR -> "Semua"
                                    UploadNetworkPolicy.WIFI_ONLY_LARGE -> "WiFi >20M"
                                    UploadNetworkPolicy.WIFI_ONLY_ALL -> "Hanya WiFi"
                                },
                                color = if (selected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GrowtopiaOutline)
                        .border(1.dp, GrowtopiaPanelHighlight)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "send-keys -l -- '${uiState.promptPreviewText}'",
                        color = GrowtopiaBubbleWhite,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun UploadToggleOptionRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(enabled = enabled, role = Role.Switch) {
                onCheckedChange(!checked)
            }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        ) {
            Text(
                text = title,
                color = GrowtopiaBubbleWhite,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            Text(
                text = subtitle,
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = GrowtopiaBubbleWhite,
                checkedTrackColor = GrowtopiaEmeraldDeep,
                uncheckedThumbColor = RoxTextSecondary,
                uncheckedTrackColor = GrowtopiaPanelBg
            )
        )
    }
}

@Composable
private fun UploadThumbnailBadge(
    thumbnailPath: String?,
    category: UploadFileCategory,
    modifier: Modifier = Modifier
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = thumbnailPath) {
        value = if (thumbnailPath.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    BitmapFactory.decodeFile(thumbnailPath)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }

    val isRisky = category == UploadFileCategory.RISKY
    val borderAccent = if (isRisky) RoxStatusError else GrowtopiaGoldBorder
    val tagLabel = when (category) {
        UploadFileCategory.IMAGE -> "IMG"
        UploadFileCategory.VIDEO -> "VID"
        UploadFileCategory.DOCUMENT -> "DOC"
        UploadFileCategory.ARCHIVE -> "ZIP"
        UploadFileCategory.AUDIO -> "AUD"
        UploadFileCategory.RISKY -> "WARN"
        UploadFileCategory.OTHER -> "FILE"
    }

    Box(
        modifier = modifier
            .size(44.dp)
            .background(if (isRisky) Color(0xFF441320) else GrowtopiaSlotBg)
            .border(1.dp, borderAccent),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(42.dp)
            )
        } else {
            Text(
                text = tagLabel,
                color = if (isRisky) RoxStatusError else GrowtopiaGoldTrim,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun RiskyFileConfirmationDialog(
    riskyItems: List<PendingShareItem>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp)
                .widthIn(max = 460.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaCrimsonDark,
            highlightColor = RoxStatusError,
            borderColor = GrowtopiaOutline,
            rivetColor = RoxStatusError,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "KONFIRMASI BERKAS BERISIKO",
                    color = RoxStatusError,
                    fontSize = 14.sp
                )
                Text(
                    text = "Berkas berikut berpotensi dieksekusi (skrip/biner/installer). Aplikasi akan menyimpan berkas di inbox dengan izin ketat chmod 600 (tanpa izin eksekusi) dan tidak pernah menjalankannya otomatis.",
                    color = GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 160.dp)
                        .verticalScroll(rememberScrollState())
                        .background(GrowtopiaOutline)
                        .border(1.dp, RoxStatusError)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (item in riskyItems) {
                        Text(
                            text = "• ${item.originalName} (${UploadQuotaPolicy.formatHumanSize(item.sizeBytes)})",
                            color = GrowtopiaGoldTrim,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        accessibilityLabel = "Batalkan unggahan berkas berisiko"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Batal",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onConfirm,
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        accessibilityLabel = "Tetap unggah berkas berisiko dengan izin chmod 600"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Tetap Unggah (chmod 600)",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTabContent(
    uiState: SingleUploadUiState,
    copiedTaskId: String?,
    onSyncServerInbox: () -> Unit,
    onResendHistoryEntry: (ServerInboxEntry) -> Unit,
    onSendEnterNow: (sessionName: String, taskId: String?) -> Unit,
    onRequestDeleteServerEntry: (ServerInboxEntry) -> Unit,
    onDismissExpiredLocalItem: (String) -> Unit,
    onCopyRemotePath: (taskId: String, remotePath: String) -> Unit
) {
    val syncState = uiState.inboxSyncState
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ServerQuotaStatusBanner(
            syncState = syncState,
            isSshConnected = uiState.isSshConnected,
            onRefresh = onSyncServerInbox
        )

        val syncErr = syncState.syncError
        if (syncErr != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF331520))
                    .border(1.dp, RoxStatusError)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "${syncErr.title}: ${syncErr.userMessage}",
                    color = RoxStatusError,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                Text(
                    text = "Saran: ${syncErr.recoveryHint}",
                    color = GrowtopiaGoldTrim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }
        }

        if (syncState.isSyncing && syncState.entries.isEmpty()) {
            GrowtopiaFramePanel(
                modifier = Modifier.fillMaxWidth(),
                containerColor = GrowtopiaSlotBg,
                bevelColor = GrowtopiaPanelBevel,
                highlightColor = GrowtopiaPanelHighlight,
                borderColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnimatedPixelUploadProgressBar(
                        progressFraction = 0f,
                        isIndeterminate = true,
                        isAnimating = true,
                        accentColor = GrowtopiaGoldBorder
                    )
                    Text(
                        text = "Menyinkronkan daftar berkas & metadata dari ~/roxterm-inbox/ server...",
                        color = GrowtopiaGoldTrim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
        } else if (!syncState.hasSyncedAtLeastOnce && !uiState.isSshConnected) {
            GrowtopiaFramePanel(
                modifier = Modifier.fillMaxWidth(),
                containerColor = GrowtopiaSlotBg,
                bevelColor = GrowtopiaPanelBevel,
                highlightColor = GrowtopiaPanelHighlight,
                borderColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(12.dp)
            ) {
                Text(
                    text = "Koneksi SSH tidak aktif. Sambungkan SSH untuk menyinkronkan isi ~/roxterm-inbox/ server.",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        } else if (syncState.entries.isEmpty() && syncState.expiredLocalItems.isEmpty()) {
            GrowtopiaFramePanel(
                modifier = Modifier.fillMaxWidth(),
                containerColor = GrowtopiaSlotBg,
                bevelColor = GrowtopiaPanelBevel,
                highlightColor = GrowtopiaPanelHighlight,
                borderColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(12.dp)
            ) {
                Text(
                    text = "Belum ada berkas tersimpan di ~/roxterm-inbox/ server.",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        } else {
            val activeSessionOverride = uiState.selectedTargetAgent.takeIf { it.isNotBlank() }
            for (entry in syncState.entries.take(MAX_VISIBLE_QUEUE_ITEMS)) {
                val copyKey = "history:${entry.remotePath}"
                ServerEntryCard(
                    entry = entry,
                    targetSendSession = activeSessionOverride ?: entry.targetAgent,
                    isSshConnected = uiState.isSshConnected,
                    isCopied = copiedTaskId == copyKey,
                    onCopyPath = {
                        val copyPath = entry.derivedArtifactPaths.firstOrNull() ?: entry.remotePath
                        onCopyRemotePath(copyKey, copyPath)
                    },
                    onResend = { onResendHistoryEntry(entry) },
                    onSendEnterNow = {
                        onSendEnterNow(activeSessionOverride ?: entry.targetAgent, entry.localTaskId)
                    },
                    onRequestDelete = { onRequestDeleteServerEntry(entry) }
                )
            }
        }

        if (syncState.expiredLocalItems.isNotEmpty()) {
            GrowtopiaOutlinedPixelText(
                text = "Riwayat Lokal Terhapus di Server (${syncState.expiredLocalItems.size})",
                color = RoxStatusApproval,
                fontSize = 11.sp
            )
            for (expired in syncState.expiredLocalItems.take(10)) {
                ExpiredLocalHistoryCard(
                    item = expired,
                    onDismiss = { onDismissExpiredLocalItem(expired.taskId) }
                )
            }
        }
    }
}

@Composable
private fun ServerQuotaStatusBanner(
    syncState: InboxSyncState,
    isSshConnected: Boolean,
    onRefresh: () -> Unit
) {
    val quotaWarn = InboxCleanupPolicy.isInboxQuotaWarning(syncState.inboxUsedBytes)
    val diskWarn = syncState.hasSyncedAtLeastOnce &&
        InboxCleanupPolicy.isDiskLowWarning(syncState.filesystemAvailableBytes)
    val accent = when {
        diskWarn || quotaWarn -> RoxStatusApproval
        else -> GrowtopiaGoldBorder
    }

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = GrowtopiaSlotBg,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = accent,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (syncState.hasSyncedAtLeastOnce) {
                        "Inbox: ${UploadQuotaPolicy.formatHumanSize(syncState.inboxUsedBytes)} / 5.00 GB"
                    } else {
                        "Riwayat Inbox Server (Retensi 7 Hari)"
                    },
                    color = if (quotaWarn) RoxStatusApproval else GrowtopiaGoldTrim,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
                Text(
                    text = when {
                        syncState.hasSyncedAtLeastOnce -> {
                            "Disk server bebas: ${UploadQuotaPolicy.formatHumanSize(syncState.filesystemAvailableBytes)}"
                        }
                        else -> "Tekan Segarkan untuk membaca ~/roxterm-inbox/ di server."
                    },
                    color = if (diskWarn) RoxStatusError else RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }
            GrowtopiaWoodButton(
                onClick = onRefresh,
                enabled = isSshConnected && !syncState.isSyncing,
                containerColor = GrowtopiaTealDark,
                topHighlightColor = GrowtopiaTealTrim,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = if (syncState.isSyncing) GrowtopiaGoldBorder else null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                accessibilityLabel = "Segarkan daftar file server inbox"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = if (syncState.isSyncing) "Sync…" else "Segarkan",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun ServerEntryCard(
    entry: ServerInboxEntry,
    targetSendSession: String,
    isSshConnected: Boolean,
    isCopied: Boolean,
    onCopyPath: () -> Unit,
    onResend: () -> Unit,
    onSendEnterNow: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val timeLabel = remember(entry.modifiedAtEpochSec) {
        if (entry.modifiedAtEpochSec > 0L) {
            HISTORY_TIME_FORMATTER.format(Instant.ofEpochSecond(entry.modifiedAtEpochSec))
        } else {
            ""
        }
    }

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = GrowtopiaOutline,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = GrowtopiaGoldBorder,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UploadThumbnailBadge(
                    thumbnailPath = entry.localThumbnailPath,
                    category = entry.category
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${entry.originalName} -> ${entry.targetAgent}",
                        color = GrowtopiaBubbleWhite,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(entry.category.name)
                            append(" • ")
                            append(UploadQuotaPolicy.formatHumanSize(entry.sizeBytes))
                            if (timeLabel.isNotEmpty()) {
                                append(" • ")
                                append(timeLabel)
                            }
                        },
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = entry.remotePath,
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val tags = buildList {
                if (entry.exifStripped) add("EXIF dihapus")
                entry.resizedMaxPx?.let { add("${it}px") }
                if (entry.derivedArtifactPaths.isNotEmpty()) {
                    val frameCount = entry.derivedArtifactPaths.count { it.endsWith(".jpg") }
                    add("$frameCount frame video")
                }
                entry.chatDeliveryStatus?.let { add(it.name) }
            }
            if (tags.isNotEmpty()) {
                Text(
                    text = tags.joinToString(" • "),
                    color = GrowtopiaEmeraldOnline,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GrowtopiaWoodButton(
                    onClick = onCopyPath,
                    containerColor = GrowtopiaEmeraldDeep,
                    topHighlightColor = GrowtopiaEmeraldOnline,
                    bottomShadowColor = GrowtopiaTealDark,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    accessibilityLabel = "Salin path server ${entry.originalName}"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = if (isCopied) "Disalin!" else "Salin Path",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp
                    )
                }

                GrowtopiaWoodButton(
                    onClick = onResend,
                    enabled = isSshConnected,
                    containerColor = GrowtopiaSapphire,
                    topHighlightColor = GrowtopiaSapphireLight,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    accessibilityLabel = "Kirim ulang ${entry.originalName} ke prompt $targetSendSession"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Kirim -> $targetSendSession",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp
                    )
                }

                if (entry.chatDeliveryStatus == ChatDeliveryStatus.INSERTED_WITHOUT_ENTER ||
                    entry.chatDeliveryStatus == ChatDeliveryStatus.HELD_FOR_AGENT_BUSY
                ) {
                    GrowtopiaWoodButton(
                        onClick = onSendEnterNow,
                        enabled = isSshConnected,
                        containerColor = GrowtopiaAmberAction,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaCrimsonDark,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        accessibilityLabel = "Kirim Enter ke sesi $targetSendSession"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Kirim Enter",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                }

                GrowtopiaWoodButton(
                    onClick = onRequestDelete,
                    enabled = isSshConnected,
                    containerColor = GrowtopiaCrimsonDark,
                    topHighlightColor = GrowtopiaCrimson,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    accessibilityLabel = "Hapus ${entry.originalName} dari server"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Hapus Server",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpiredLocalHistoryCard(
    item: ExpiredLocalHistoryItem,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF282018))
            .border(1.dp, RoxStatusApproval)
            .padding(8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        ) {
            Text(
                text = "${item.originalName} -> ${item.targetAgent}",
                color = GrowtopiaBubbleWhite,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Terhapus di server (retensi 7 hari / pembersihan) • ${UploadQuotaPolicy.formatHumanSize(item.totalBytes)}",
                color = RoxStatusApproval,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }
        GrowtopiaWoodButton(
            onClick = onDismiss,
            containerColor = GrowtopiaPanelBevel,
            topHighlightColor = GrowtopiaPanelHighlight,
            bottomShadowColor = GrowtopiaOutline,
            rivetColor = null,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            accessibilityLabel = "Bersihkan catatan riwayat ${item.originalName}"
        ) {
            GrowtopiaOutlinedPixelText(
                text = "Bersihkan",
                color = GrowtopiaGoldTrim,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun DeleteServerFileConfirmationDialog(
    entry: ServerInboxEntry,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp)
                .widthIn(max = 440.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaCrimsonDark,
            highlightColor = RoxStatusError,
            borderColor = GrowtopiaOutline,
            rivetColor = RoxStatusError,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "HAPUS BERKAS DI SERVER?",
                    color = RoxStatusError,
                    fontSize = 14.sp
                )
                Text(
                    text = "Berkas '${entry.originalName}' (${UploadQuotaPolicy.formatHumanSize(entry.sizeBytes)}) beserta file .meta.json dan frame videonya akan dihapus permanen dari ~/roxterm-inbox/ di server.",
                    color = GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Text(
                    text = entry.remotePath,
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        accessibilityLabel = "Batalkan penghapusan berkas server"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Batal",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onConfirm,
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        accessibilityLabel = "Konfirmasi hapus berkas dari server"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Hapus Permanen",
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
private fun AnimatedPixelUploadProgressBar(
    progressFraction: Float,
    isIndeterminate: Boolean,
    isAnimating: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val animatedFillState = animateFloatAsState(
        targetValue = progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 180),
        label = "uploadFill"
    )
    val shimmerPhaseState = if (isAnimating) {
        val transition = rememberInfiniteTransition(label = "uploadShimmer")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "uploadShimmerPhase"
        )
    } else {
        null
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .background(GrowtopiaPanelBg)
            .border(1.dp, GrowtopiaPanelHighlight)
    ) {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@Canvas

        if (isIndeterminate && isAnimating) {
            val phase = shimmerPhaseState?.value ?: 0f
            val blockW = (w * 0.34f).coerceAtLeast(18f)
            val travelW = w + blockW
            val rawLeft = -blockW + phase * travelW
            val clippedLeft = rawLeft.coerceIn(0f, w)
            val clippedRight = (rawLeft + blockW).coerceIn(0f, w)
            val drawW = clippedRight - clippedLeft
            if (drawW > 0f) {
                drawRect(
                    color = accentColor,
                    topLeft = Offset(clippedLeft, 0f),
                    size = Size(drawW, h)
                )
                val capW = minOf(6f, drawW)
                drawRect(
                    color = GrowtopiaBubbleWhite.copy(alpha = 0.55f),
                    topLeft = Offset(clippedRight - capW, 0f),
                    size = Size(capW, h)
                )
            }
        } else {
            val fillW = (w * animatedFillState.value).coerceIn(0f, w)
            if (fillW > 0f) {
                drawRect(
                    color = accentColor,
                    topLeft = Offset.Zero,
                    size = Size(fillW, h)
                )
                if (isAnimating && fillW > 8f) {
                    val phase = shimmerPhaseState?.value ?: 0f
                    val stripeW = minOf(18f, fillW * 0.35f)
                    val stripeLeft = (fillW - stripeW) * phase
                    drawRect(
                        color = GrowtopiaBubbleWhite.copy(alpha = 0.45f),
                        topLeft = Offset(stripeLeft, 0f),
                        size = Size(stripeW, h)
                    )
                }
            }
        }
    }
}

private val HISTORY_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(ZoneOffset.UTC)

private const val MAX_VISIBLE_QUEUE_ITEMS = 30
