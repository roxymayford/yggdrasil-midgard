package com.roxymayford.roxterm.ui.git

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.roxymayford.roxterm.data.git.GitCommandBuilder
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.GitActionKind
import com.roxymayford.roxterm.domain.model.GitActionResult
import com.roxymayford.roxterm.domain.model.GitBranchRef
import com.roxymayford.roxterm.domain.model.GitCommitDiff
import com.roxymayford.roxterm.domain.model.GitCommitNode
import com.roxymayford.roxterm.domain.model.GitDiffLine
import com.roxymayford.roxterm.domain.model.GitDiffLineKind
import com.roxymayford.roxterm.domain.model.GitRepoSummary
import com.roxymayford.roxterm.domain.model.WorldSeason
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
import com.roxymayford.roxterm.ui.theme.RoxBgVoid
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaStatusShapeIcon
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import com.roxymayford.roxterm.ui.world.hud.HudShapeKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val YggCyanAccent = Color(0xFF6AC0EE)
private val CommitTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

/**
 * Rute Compose berstatus untuk layar **Yggdrasil** (daftar repo Git server + pohon branch).
 */
@Composable
fun YggdrasilRoute(
    viewModel: YggdrasilViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    activeSeason: WorldSeason = WorldSeason.DEFAULT
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(uiState.connectionState) {
        if (uiState.connectionState is ConnectionState.Connected) {
            viewModel.scanRepositories(force = false)
        }
    }

    val hasModalOpen = uiState.selectedCommit != null ||
        uiState.pendingConfirmAction != null ||
        uiState.isCloneDialogOpen ||
        uiState.isActionLogDialogOpen

    BackHandler(enabled = hasModalOpen) {
        when {
            uiState.selectedCommit != null -> viewModel.dismissCommitDetail()
            uiState.pendingConfirmAction != null -> viewModel.dismissPendingAction()
            uiState.isCloneDialogOpen -> viewModel.dismissCloneDialog()
            uiState.isActionLogDialogOpen -> viewModel.dismissActionLogDialog()
        }
    }

    YggdrasilScreen(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onRefresh = viewModel::refreshActiveView,
        onOpenCloneDialog = viewModel::openCloneDialog,
        onDismissCloneDialog = viewModel::dismissCloneDialog,
        onCloneUrlChanged = viewModel::updateCloneUrl,
        onCloneParentDirChanged = viewModel::updateCloneParentDir,
        onCloneFolderChanged = viewModel::updateCloneFolder,
        onCloneShallowToggled = viewModel::toggleCloneShallow,
        onSubmitClone = viewModel::submitClone,
        onSelectTab = viewModel::selectTab,
        onSelectRepo = viewModel::selectRepository,
        onFetchRepo = viewModel::runFetch,
        onRequestPullRepo = viewModel::requestPullConfirmation,
        onRequestPushRepo = viewModel::requestPushConfirmation,
        onTogglePendingUpstream = viewModel::setPendingUpstreamOption,
        onConfirmPendingAction = viewModel::confirmPendingAction,
        onDismissPendingAction = viewModel::dismissPendingAction,
        onOpenActionLog = viewModel::openActionLogDialog,
        onDismissActionLog = viewModel::dismissActionLogDialog,
        onDismissActionResult = viewModel::dismissActionResult,
        onSelectTreeViewMode = viewModel::setTreeViewMode,
        onCommitSelected = viewModel::selectCommit,
        onRetryCommitDiff = viewModel::reloadSelectedCommitDiff,
        onDismissCommitDetail = viewModel::dismissCommitDetail,
        onCopyCommitHash = { fullHash ->
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("YGG Commit Hash", fullHash))
            Toast.makeText(context, "Hash commit disalin: ${fullHash.take(7)}", Toast.LENGTH_SHORT).show()
        },
        onDismissError = viewModel::dismissError,
        modifier = modifier,
        activeSeason = activeSeason
    )
}

/**
 * Layar stateless & preview-friendly **Yggdrasil** berisi tab *Nine Realms*, *World Tree*,
 * serta aksi aman `Fetch`, `Pull --ff-only`, `Push`, dan `Clone`.
 */
@Composable
fun YggdrasilScreen(
    uiState: YggdrasilUiState,
    onNavigateBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenCloneDialog: () -> Unit,
    onDismissCloneDialog: () -> Unit,
    onCloneUrlChanged: (String) -> Unit,
    onCloneParentDirChanged: (String) -> Unit,
    onCloneFolderChanged: (String) -> Unit,
    onCloneShallowToggled: (Boolean) -> Unit,
    onSubmitClone: () -> Unit,
    onSelectTab: (YggdrasilTab) -> Unit,
    onSelectRepo: (String) -> Unit,
    onFetchRepo: (GitRepoSummary) -> Unit,
    onRequestPullRepo: (GitRepoSummary) -> Unit,
    onRequestPushRepo: (GitRepoSummary) -> Unit,
    onTogglePendingUpstream: (Boolean) -> Unit,
    onConfirmPendingAction: () -> Unit,
    onDismissPendingAction: () -> Unit,
    onOpenActionLog: () -> Unit,
    onDismissActionLog: () -> Unit,
    onDismissActionResult: () -> Unit,
    onSelectTreeViewMode: (YggdrasilTreeViewMode) -> Unit,
    onCommitSelected: (GitCommitNode) -> Unit,
    onRetryCommitDiff: () -> Unit,
    onDismissCommitDetail: () -> Unit,
    onCopyCommitHash: (String) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    activeSeason: WorldSeason = WorldSeason.DEFAULT
) {
    val isConnected = uiState.connectionState is ConnectionState.Connected
    val isBusy = uiState.isScanning || uiState.isLoadingGraph || uiState.runningAction != null
    val actionResult = uiState.lastActionResult

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RoxBgVoid)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        YggdrasilTopBar(
            repoCount = uiState.repos.size,
            isConnected = isConnected,
            isBusy = isBusy,
            onNavigateBack = onNavigateBack,
            onOpenCloneDialog = onOpenCloneDialog,
            onRefresh = onRefresh
        )

        YggdrasilTabRow(
            activeTab = uiState.activeTab,
            repoCount = uiState.repos.size,
            selectedRepoName = uiState.repos.firstOrNull { it.rootPath == uiState.selectedRepoPath }?.displayName,
            onSelectTab = onSelectTab
        )

        if (isBusy) {
            AnimatedYggdrasilLoadingStrip(uiState = uiState)
        }

        val errorMsg = uiState.errorMessage
        if (errorMsg != null) {
            YggdrasilErrorStrip(
                message = errorMsg,
                canRetry = isConnected && !isBusy,
                onRetry = onRefresh,
                onDismiss = onDismissError
            )
        }

        if (actionResult != null) {
            YggdrasilActionResultStrip(
                result = actionResult,
                onOpenLog = onOpenActionLog,
                onDismiss = onDismissActionResult
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (uiState.activeTab) {
                YggdrasilTab.REALMS -> {
                    NineRealmsTabContent(
                        uiState = uiState,
                        isConnected = isConnected,
                        isBusy = isBusy,
                        onSelectRepo = onSelectRepo,
                        onFetchRepo = onFetchRepo,
                        onRequestPullRepo = onRequestPullRepo,
                        onRequestPushRepo = onRequestPushRepo,
                        onOpenCloneDialog = onOpenCloneDialog
                    )
                }
                YggdrasilTab.WORLD_TREE -> {
                    WorldTreeTabContent(
                        uiState = uiState,
                        isConnected = isConnected,
                        isBusy = isBusy,
                        onSelectRepo = onSelectRepo,
                        onFetchRepo = onFetchRepo,
                        onRequestPullRepo = onRequestPullRepo,
                        onRequestPushRepo = onRequestPushRepo,
                        onSelectTreeViewMode = onSelectTreeViewMode,
                        onCommitSelected = onCommitSelected,
                        onBackToRealms = { onSelectTab(YggdrasilTab.REALMS) },
                        activeSeason = activeSeason
                    )
                }
            }
        }
    }

    val selectedCommit = uiState.selectedCommit
    if (selectedCommit != null) {
        CommitDetailDialog(
            commit = selectedCommit,
            isLoadingDiff = uiState.isLoadingCommitDiff,
            commitDiff = uiState.selectedCommitDiff,
            diffError = uiState.commitDiffError,
            onRetryDiff = onRetryCommitDiff,
            onCopyHash = { onCopyCommitHash(selectedCommit.hash) },
            onDismiss = onDismissCommitDetail
        )
    }

    val pendingConfirm = uiState.pendingConfirmAction
    if (pendingConfirm != null) {
        GitActionConfirmDialog(
            pending = pendingConfirm,
            onToggleUpstream = onTogglePendingUpstream,
            onConfirm = onConfirmPendingAction,
            onDismiss = onDismissPendingAction
        )
    }

    if (uiState.isCloneDialogOpen) {
        CloneRepoDialog(
            urlDraft = uiState.cloneUrlDraft,
            parentDirDraft = uiState.cloneParentDirDraft,
            folderDraft = uiState.cloneFolderDraft,
            shallow = uiState.cloneShallow,
            onUrlChanged = onCloneUrlChanged,
            onParentDirChanged = onCloneParentDirChanged,
            onFolderChanged = onCloneFolderChanged,
            onShallowToggled = onCloneShallowToggled,
            onSubmit = onSubmitClone,
            onDismiss = onDismissCloneDialog
        )
    }

    if (uiState.isActionLogDialogOpen && actionResult != null) {
        GitActionLogDialog(
            result = actionResult,
            onDismiss = onDismissActionLog
        )
    }
}

@Composable
private fun YggdrasilTopBar(
    repoCount: Int,
    isConnected: Boolean,
    isBusy: Boolean,
    onNavigateBack: () -> Unit,
    onOpenCloneDialog: () -> Unit,
    onRefresh: () -> Unit
) {
    GrowtopiaFramePanel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        containerColor = GrowtopiaPanelBg,
        bevelColor = GrowtopiaWoodDark,
        highlightColor = GrowtopiaGoldBorder,
        borderColor = GrowtopiaOutline,
        rivetColor = GrowtopiaGoldBorder,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GrowtopiaWoodButton(
                onClick = onNavigateBack,
                containerColor = GrowtopiaPanelBevel,
                topHighlightColor = GrowtopiaPanelHighlight,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                accessibilityLabel = "Kembali ke dunia game"
            ) {
                GrowtopiaOutlinedPixelText(text = "<", color = GrowtopiaBubbleWhite, fontSize = 15.sp)
            }

            Column(modifier = Modifier.weight(1f)) {
                GrowtopiaOutlinedPixelText(
                    text = "YGGDRASIL",
                    color = GrowtopiaGoldTrim,
                    fontSize = 16.sp
                )
                Text(
                    text = if (isConnected) {
                        "$repoCount Realm Git terdeteksi"
                    } else {
                        "SSH terputus • Hubungkan untuk memindai"
                    },
                    color = if (isConnected) GrowtopiaEmeraldOnline else RoxStatusApproval,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            GrowtopiaWoodButton(
                onClick = onOpenCloneDialog,
                enabled = isConnected && !isBusy,
                containerColor = GrowtopiaSapphire,
                topHighlightColor = GrowtopiaSapphireLight,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                accessibilityLabel = "Clone repositori Git baru ke server"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "+ Clone",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }

            GrowtopiaWoodButton(
                onClick = onRefresh,
                enabled = isConnected && !isBusy,
                containerColor = GrowtopiaEmeraldDeep,
                topHighlightColor = GrowtopiaEmeraldOnline,
                bottomShadowColor = GrowtopiaTealDark,
                rivetColor = GrowtopiaGoldBorder,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                accessibilityLabel = "Segarkan daftar repositori Git dan graf branch"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = if (isBusy) "Sync..." else "Sync",
                    color = GrowtopiaGoldTrim,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun YggdrasilTabRow(
    activeTab: YggdrasilTab,
    repoCount: Int,
    selectedRepoName: String?,
    onSelectTab: (YggdrasilTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val realmsActive = activeTab == YggdrasilTab.REALMS
        GrowtopiaWoodButton(
            onClick = { onSelectTab(YggdrasilTab.REALMS) },
            containerColor = if (realmsActive) GrowtopiaSlotBg else GrowtopiaPanelBg,
            topHighlightColor = if (realmsActive) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
            bottomShadowColor = GrowtopiaPanelBevel,
            rivetColor = if (realmsActive) GrowtopiaGoldTrim else null,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            accessibilityLabel = "Tab Nine Realms daftar direktori repo"
        ) {
            GrowtopiaStatusShapeIcon(
                shape = HudShapeKind.SQUARE,
                color = if (realmsActive) GrowtopiaGoldTrim else RoxTextSecondary,
                size = 9.dp
            )
            GrowtopiaOutlinedPixelText(
                text = "Nine Realms ($repoCount)",
                color = if (realmsActive) GrowtopiaGoldTrim else RoxTextSecondary,
                fontSize = 12.sp
            )
        }

        val treeActive = activeTab == YggdrasilTab.WORLD_TREE
        val treeLabel = if (selectedRepoName != null) "Tree: $selectedRepoName" else "World Tree"
        GrowtopiaWoodButton(
            onClick = { onSelectTab(YggdrasilTab.WORLD_TREE) },
            containerColor = if (treeActive) GrowtopiaTealDark else GrowtopiaPanelBg,
            topHighlightColor = if (treeActive) GrowtopiaEmeraldOnline else GrowtopiaPanelHighlight,
            bottomShadowColor = GrowtopiaPanelBevel,
            rivetColor = if (treeActive) GrowtopiaEmeraldOnline else null,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            accessibilityLabel = "Tab World Tree visualisasi branch"
        ) {
            GrowtopiaStatusShapeIcon(
                shape = HudShapeKind.DIAMOND,
                color = if (treeActive) GrowtopiaEmeraldOnline else RoxTextSecondary,
                size = 9.dp
            )
            GrowtopiaOutlinedPixelText(
                text = treeLabel,
                color = if (treeActive) GrowtopiaBubbleWhite else RoxTextSecondary,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun YggdrasilErrorStrip(
    message: String,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = GrowtopiaCrimsonDark.copy(alpha = 0.45f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, GrowtopiaCrimson)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = message,
                color = GrowtopiaBubbleWhite,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (canRetry) {
                Text(
                    text = "[Ulangi]",
                    color = GrowtopiaGoldTrim,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 32.dp)
                        .clickable(role = Role.Button, onClick = onRetry)
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                )
            }
            Text(
                text = "[X]",
                color = RoxTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier
                    .defaultMinSize(minWidth = 36.dp, minHeight = 32.dp)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun AnimatedYggdrasilLoadingStrip(uiState: YggdrasilUiState) {
    val label = when {
        uiState.runningAction == GitActionKind.CLONE ->
            "Clone ${uiState.runningActionTarget.orEmpty()} ke server..."
        uiState.runningAction == GitActionKind.FETCH ->
            "Fetching remote ${uiState.runningActionTarget.orEmpty()}..."
        uiState.runningAction == GitActionKind.PULL_FF_ONLY ->
            "Pull fast forward ${uiState.runningActionTarget.orEmpty()}..."
        uiState.runningAction == GitActionKind.PUSH ->
            "Pushing ${uiState.runningActionTarget.orEmpty()} ke remote..."
        uiState.isScanning -> "Memindai direktori Git server..."
        else -> "Memuat graf pohon Yggdrasil..."
    }
    YggdrasilPixelLoadingPanel(
        label = label,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun YggdrasilPixelLoadingPanel(
    label: String,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "yggBusyStrip")
    val phaseState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "yggBusyPhase"
    )
    Surface(
        modifier = modifier,
        color = GrowtopiaSlotBg,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, GrowtopiaGoldBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = label,
                color = GrowtopiaGoldTrim,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(GrowtopiaPanelBg)
                    .border(1.dp, GrowtopiaPanelHighlight)
            ) {
                val w = size.width
                val h = size.height
                if (w > 2f && h > 1f) {
                    val phase = phaseState.value
                    val blockW = (w * 0.30f).coerceAtLeast(16f)
                    val travelW = w + blockW
                    val rawLeft = -blockW + phase * travelW
                    val left = rawLeft.coerceIn(0f, w)
                    val right = (rawLeft + blockW).coerceIn(0f, w)
                    val drawW = right - left
                    if (drawW > 0f) {
                        drawRect(
                            color = YggCyanAccent,
                            topLeft = Offset(left, 0f),
                            size = Size(drawW, h)
                        )
                        val capW = minOf(5f, drawW)
                        drawRect(
                            color = GrowtopiaGoldTrim,
                            topLeft = Offset(right - capW, 0f),
                            size = Size(capW, h)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YggdrasilActionResultStrip(
    result: GitActionResult,
    onOpenLog: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = GrowtopiaEmeraldDeep.copy(alpha = 0.45f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, GrowtopiaEmeraldOnline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = result.summary,
                color = GrowtopiaBubbleWhite,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "[Log]",
                color = YggCyanAccent,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 32.dp)
                    .clickable(role = Role.Button, onClick = onOpenLog)
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            )
            Text(
                text = "[OK]",
                color = GrowtopiaGoldTrim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier
                    .defaultMinSize(minWidth = 36.dp, minHeight = 32.dp)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun NineRealmsTabContent(
    uiState: YggdrasilUiState,
    isConnected: Boolean,
    isBusy: Boolean,
    onSelectRepo: (String) -> Unit,
    onFetchRepo: (GitRepoSummary) -> Unit,
    onRequestPullRepo: (GitRepoSummary) -> Unit,
    onRequestPushRepo: (GitRepoSummary) -> Unit,
    onOpenCloneDialog: () -> Unit
) {
    if (!isConnected && uiState.repos.isEmpty()) {
        YggdrasilCenterStateCard(
            title = "BELUM TERHUBUNG KE SERVER",
            body = "Hubungkan koneksi SSH di Pengaturan terlebih dahulu agar Yggdrasil dapat memindai seluruh direktori Git di server Anda.",
            actionLabel = null,
            onAction = null
        )
        return
    }

    if (uiState.isScanning && uiState.repos.isEmpty()) {
        YggdrasilCenterStateCard(
            title = "MEMINDAI REALM GIT...",
            body = "Menelusuri ~/ dan direktori proyek server (kedalaman maks 3) serta sesi tmux aktif...",
            actionLabel = null,
            onAction = null
        )
        return
    }

    if (uiState.repos.isEmpty()) {
        YggdrasilCenterStateCard(
            title = "TIDAK ADA REPO GIT TERDETEKSI",
            body = "Belum ditemukan direktori dengan .git di \$HOME (kedalaman <= 3), /opt, /srv, /var/www, atau sesi tmux aktif.",
            actionLabel = if (isConnected) "Clone Repo" else null,
            onAction = if (isConnected) onOpenCloneDialog else null
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(
            items = uiState.repos,
            key = { it.rootPath }
        ) { repo ->
            RealmRepoCard(
                repo = repo,
                isSelected = repo.rootPath == uiState.selectedRepoPath,
                actionsEnabled = isConnected && !isBusy,
                onClick = { onSelectRepo(repo.rootPath) },
                onFetch = { onFetchRepo(repo) },
                onPull = { onRequestPullRepo(repo) },
                onPush = { onRequestPushRepo(repo) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RealmRepoCard(
    repo: GitRepoSummary,
    isSelected: Boolean,
    actionsEnabled: Boolean,
    onClick: () -> Unit,
    onFetch: () -> Unit,
    onPull: () -> Unit,
    onPush: () -> Unit
) {
    GrowtopiaFramePanel(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Repositori ${repo.displayName}, branch ${repo.headBranch ?: "detached"}, ketuk untuk membuka pohon branch"
            },
        containerColor = if (isSelected) GrowtopiaSlotBg else GrowtopiaPanelBg,
        bevelColor = if (isSelected) GrowtopiaTealDark else GrowtopiaPanelBevel,
        highlightColor = if (isSelected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
        borderColor = GrowtopiaOutline,
        rivetColor = if (isSelected) GrowtopiaGoldTrim else GrowtopiaGoldBorder,
        contentPadding = PaddingValues(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    GrowtopiaStatusShapeIcon(
                        shape = if (repo.isActiveTmuxRepo) HudShapeKind.DIAMOND else HudShapeKind.SQUARE,
                        color = if (repo.isActiveTmuxRepo) GrowtopiaEmeraldOnline else GrowtopiaGoldBorder,
                        size = 10.dp
                    )
                    GrowtopiaOutlinedPixelText(
                        text = repo.displayName,
                        color = GrowtopiaGoldTrim,
                        fontSize = 15.sp
                    )
                }

                if (repo.isActiveTmuxRepo) {
                    DualCodedChip(
                        text = "ACTIVE TMUX",
                        shape = HudShapeKind.DIAMOND,
                        accentColor = GrowtopiaEmeraldOnline
                    )
                }
            }

            Text(
                text = repo.displayPath,
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (repo.defaultBranch != null) {
                    DualCodedChip(
                        text = "ROOT: ${repo.defaultBranch}",
                        shape = HudShapeKind.DIAMOND,
                        accentColor = GrowtopiaGoldBorder
                    )
                }

                val headLabel = repo.headBranch?.let { "HEAD: $it" }
                    ?: "DETACHED @${repo.headCommitShort}"
                DualCodedChip(
                    text = headLabel,
                    shape = HudShapeKind.TRIANGLE,
                    accentColor = if (repo.headBranch != null) YggCyanAccent else RoxStatusApproval
                )

                if (repo.ahead > 0 || repo.behind > 0) {
                    DualCodedChip(
                        text = "AHEAD +${repo.ahead} / -${repo.behind}",
                        shape = HudShapeKind.TRIANGLE,
                        accentColor = if (repo.behind > 0) RoxStatusApproval else GrowtopiaEmeraldOnline
                    )
                }

                if (repo.isClean) {
                    DualCodedChip(
                        text = "CLEAN",
                        shape = HudShapeKind.DIAMOND,
                        accentColor = GrowtopiaEmeraldOnline
                    )
                } else {
                    DualCodedChip(
                        text = "DIRTY ${repo.dirtyCount} • NEW ${repo.untrackedCount}",
                        shape = HudShapeKind.CROSS,
                        accentColor = RoxStatusApproval
                    )
                }

                DualCodedChip(
                    text = "L:${repo.localBranchCount} R:${repo.remoteBranchCount}",
                    shape = HudShapeKind.SQUARE,
                    accentColor = RoxTextSecondary
                )
            }

            val timeText = if (repo.lastCommitEpochSec > 0L) {
                CommitTimeFormatter.format(Instant.ofEpochSecond(repo.lastCommitEpochSec))
            } else {
                "belum ada commit"
            }
            Text(
                text = "Commit terakhir: $timeText",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RepoRemoteActionButtons(
                    repo = repo,
                    enabled = actionsEnabled,
                    onFetch = onFetch,
                    onPull = onPull,
                    onPush = onPush
                )
                GrowtopiaWoodButton(
                    onClick = onClick,
                    containerColor = GrowtopiaSlotBg,
                    topHighlightColor = GrowtopiaGoldBorder,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    accessibilityLabel = "Buka pohon branch ${repo.displayName}"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Pohon >",
                        color = GrowtopiaGoldTrim,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun RepoRemoteActionButtons(
    repo: GitRepoSummary,
    enabled: Boolean,
    onFetch: () -> Unit,
    onPull: () -> Unit,
    onPush: () -> Unit
) {
    val canBranchTransfer = enabled && repo.headBranch != null
    GrowtopiaWoodButton(
        onClick = onFetch,
        enabled = enabled,
        containerColor = GrowtopiaTealDark,
        topHighlightColor = GrowtopiaTealTrim,
        bottomShadowColor = GrowtopiaPanelBg,
        rivetColor = null,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        accessibilityLabel = "Fetch remote ${repo.displayName}"
    ) {
        GrowtopiaOutlinedPixelText(
            text = "Fetch",
            color = GrowtopiaBubbleWhite,
            fontSize = 11.sp
        )
    }

    GrowtopiaWoodButton(
        onClick = onPull,
        enabled = canBranchTransfer,
        containerColor = GrowtopiaEmeraldDeep,
        topHighlightColor = GrowtopiaEmeraldOnline,
        bottomShadowColor = GrowtopiaTealDark,
        rivetColor = if (repo.behind > 0) GrowtopiaGoldTrim else null,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        accessibilityLabel = "Pull fast forward ${repo.displayName}"
    ) {
        val pullText = if (repo.behind > 0) "Pull (${repo.behind})" else "Pull"
        GrowtopiaOutlinedPixelText(
            text = pullText,
            color = GrowtopiaBubbleWhite,
            fontSize = 11.sp
        )
    }

    GrowtopiaWoodButton(
        onClick = onPush,
        enabled = canBranchTransfer,
        containerColor = if (repo.ahead > 0) GrowtopiaAmberAction else GrowtopiaSapphire,
        topHighlightColor = if (repo.ahead > 0) GrowtopiaGoldBorder else GrowtopiaSapphireLight,
        bottomShadowColor = GrowtopiaPanelBg,
        rivetColor = if (repo.ahead > 0) GrowtopiaGoldTrim else null,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        accessibilityLabel = "Push branch ${repo.displayName}"
    ) {
        val pushText = if (repo.ahead > 0) "Push (+${repo.ahead})" else "Push"
        GrowtopiaOutlinedPixelText(
            text = pushText,
            color = GrowtopiaBubbleWhite,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun DualCodedChip(
    text: String,
    shape: HudShapeKind,
    accentColor: Color
) {
    Row(
        modifier = Modifier
            .background(GrowtopiaOutline.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
            .border(1.dp, accentColor.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        GrowtopiaStatusShapeIcon(shape = shape, color = accentColor, size = 8.dp)
        Text(
            text = text,
            color = accentColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun WorldTreeTabContent(
    uiState: YggdrasilUiState,
    isConnected: Boolean,
    isBusy: Boolean,
    onSelectRepo: (String) -> Unit,
    onFetchRepo: (GitRepoSummary) -> Unit,
    onRequestPullRepo: (GitRepoSummary) -> Unit,
    onRequestPushRepo: (GitRepoSummary) -> Unit,
    onSelectTreeViewMode: (YggdrasilTreeViewMode) -> Unit,
    onCommitSelected: (GitCommitNode) -> Unit,
    onBackToRealms: () -> Unit,
    activeSeason: WorldSeason = WorldSeason.DEFAULT
) {
    if (uiState.repos.isEmpty()) {
        YggdrasilCenterStateCard(
            title = "PILIH REALM TERLEBIH DAHULU",
            body = "Buka tab Nine Realms untuk memindai atau meng-clone direktori repositori Git server.",
            actionLabel = "Ke Nine Realms",
            onAction = onBackToRealms
        )
        return
    }

    val activeRepo = uiState.repos.firstOrNull { it.rootPath == uiState.selectedRepoPath }
        ?: uiState.graph?.repo

    Column(modifier = Modifier.fillMaxSize()) {
        // Bar pilihan cepat repo + toggle mode Pohon/Daftar aksesibel.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (repo in uiState.repos) {
                    val active = repo.rootPath == uiState.selectedRepoPath
                    Surface(
                        color = if (active) GrowtopiaTealDark else GrowtopiaPanelBg,
                        shape = RoundedCornerShape(4.dp),
                        border = BorderStroke(
                            1.dp,
                            if (active) GrowtopiaGoldBorder else GrowtopiaPanelHighlight
                        ),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clickable(role = Role.Button) { onSelectRepo(repo.rootPath) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            GrowtopiaStatusShapeIcon(
                                shape = HudShapeKind.DIAMOND,
                                color = if (active) GrowtopiaGoldTrim else RoxTextSecondary,
                                size = 8.dp
                            )
                            Text(
                                text = repo.displayName,
                                color = if (active) GrowtopiaGoldTrim else RoxTextPrimary,
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            val nextMode = if (uiState.treeViewMode == YggdrasilTreeViewMode.CANVAS) {
                YggdrasilTreeViewMode.LIST
            } else {
                YggdrasilTreeViewMode.CANVAS
            }
            GrowtopiaWoodButton(
                onClick = { onSelectTreeViewMode(nextMode) },
                containerColor = GrowtopiaSlotBg,
                topHighlightColor = GrowtopiaGoldBorder,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                accessibilityLabel = "Ganti tampilan antara kanvas pohon dan daftar branch"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = if (uiState.treeViewMode == YggdrasilTreeViewMode.CANVAS) "Daftar" else "Pohon",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }
        }

        if (activeRepo != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RepoRemoteActionButtons(
                    repo = activeRepo,
                    enabled = isConnected && !isBusy,
                    onFetch = { onFetchRepo(activeRepo) },
                    onPull = { onRequestPullRepo(activeRepo) },
                    onPush = { onRequestPushRepo(activeRepo) }
                )
                DualCodedChip(
                    text = activeRepo.headBranch?.let { "HEAD: $it" } ?: "DETACHED",
                    shape = HudShapeKind.TRIANGLE,
                    accentColor = if (activeRepo.headBranch != null) YggCyanAccent else RoxStatusApproval
                )
            }
        }

        val graph = uiState.graph
        val layout = uiState.layout
        when {
            uiState.isLoadingGraph -> {
                YggdrasilCenterStateCard(
                    title = "MENUMBUHKAN YGGDRASIL...",
                    body = "Memuat seluruh branch & hingga 200 commit terbaru dari server...",
                    actionLabel = null,
                    onAction = null
                )
            }
            graph == null || layout == null -> {
                YggdrasilCenterStateCard(
                    title = if (isConnected) "PILIH REPOSITORI" else "SSH TERPUTUS",
                    body = if (isConnected) {
                        "Ketuk salah satu Realm di atas untuk melihat cabang & riwayat commit."
                    } else {
                        "Sambungkan SSH terlebih dahulu untuk memuat graf repositori."
                    },
                    actionLabel = null,
                    onAction = null
                )
            }
            layout.nodes.isEmpty() -> {
                YggdrasilCenterStateCard(
                    title = "REPOSITORI MASIH KOSONG",
                    body = "Repositori ${graph.repo.displayName} belum memiliki commit (unborn HEAD).",
                    actionLabel = null,
                    onAction = null
                )
            }
            uiState.treeViewMode == YggdrasilTreeViewMode.CANVAS -> {
                YggdrasilTreeCanvas(
                    layout = layout,
                    selectedCommitHash = uiState.selectedCommit?.hash,
                    onCommitTapped = onCommitSelected,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    activeSeason = activeSeason
                )
            }
            else -> {
                AccessibleBranchAndCommitList(
                    branches = graph.branches,
                    commits = graph.commits,
                    truncated = graph.truncated,
                    onCommitSelected = onCommitSelected,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccessibleBranchAndCommitList(
    branches: List<GitBranchRef>,
    commits: List<GitCommitNode>,
    truncated: Boolean,
    onCommitSelected: (GitCommitNode) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "header_branches") {
            GrowtopiaOutlinedPixelText(
                text = "CABANG / BRANCH (${branches.size})",
                color = GrowtopiaGoldTrim,
                fontSize = 13.sp
            )
        }
        items(
            items = branches,
            key = { "${if (it.isRemote) "r" else "l"}:${it.name}:${it.tipHash}" }
        ) { branch ->
            GrowtopiaFramePanel(
                containerColor = GrowtopiaPanelBg,
                bevelColor = GrowtopiaPanelBevel,
                highlightColor = if (branch.isDefault) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        GrowtopiaStatusShapeIcon(
                            shape = if (branch.isDefault) HudShapeKind.DIAMOND else HudShapeKind.TRIANGLE,
                            color = when {
                                branch.isHead -> YggCyanAccent
                                branch.isDefault -> GrowtopiaGoldBorder
                                branch.isRemote -> RoxTextSecondary
                                else -> GrowtopiaEmeraldOnline
                            },
                            size = 9.dp
                        )
                        Text(
                            text = branch.name,
                            color = RoxTextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (branch.isDefault) {
                            DualCodedChip("MAIN", HudShapeKind.DIAMOND, GrowtopiaGoldBorder)
                        }
                        if (branch.isHead) {
                            DualCodedChip("HEAD", HudShapeKind.TRIANGLE, YggCyanAccent)
                        }
                        if (branch.isRemote) {
                            DualCodedChip("REMOTE", HudShapeKind.SQUARE, RoxTextSecondary)
                        }
                    }
                }
            }
        }

        item(key = "header_commits") {
            HorizontalDivider(color = GrowtopiaWoodDark, modifier = Modifier.padding(vertical = 4.dp))
            GrowtopiaOutlinedPixelText(
                text = "RIWAYAT COMMIT (${commits.size}${if (truncated) "+" else ""})",
                color = GrowtopiaEmeraldOnline,
                fontSize = 13.sp
            )
        }
        items(
            items = commits,
            key = { it.hash }
        ) { commit ->
            GrowtopiaFramePanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onCommitSelected(commit) },
                containerColor = GrowtopiaSlotBg,
                bevelColor = GrowtopiaPanelBevel,
                highlightColor = GrowtopiaPanelHighlight,
                rivetColor = null,
                contentPadding = PaddingValues(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = commit.shortHash,
                            color = YggCyanAccent,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "${commit.author} • ${CommitTimeFormatter.format(Instant.ofEpochSecond(commit.epochSec))}",
                            color = RoxTextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                    Text(
                        text = commit.subject,
                        color = RoxTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (commit.refs.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (ref in commit.refs) {
                                DualCodedChip(ref, HudShapeKind.DIAMOND, GrowtopiaGoldTrim)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YggdrasilCenterStateCard(
    title: String,
    body: String,
    actionLabel: String?,
    onAction: (() -> Unit)?
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GrowtopiaOutlinedPixelText(
                    text = title,
                    color = GrowtopiaGoldTrim,
                    fontSize = 14.sp
                )
                Text(
                    text = body,
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                if (actionLabel != null && onAction != null) {
                    GrowtopiaWoodButton(
                        onClick = onAction,
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        rivetColor = GrowtopiaGoldBorder
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = actionLabel,
                            color = GrowtopiaGoldTrim,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommitDetailDialog(
    commit: GitCommitNode,
    isLoadingDiff: Boolean,
    commitDiff: GitCommitDiff?,
    diffError: String?,
    onRetryDiff: () -> Unit,
    onCopyHash: () -> Unit,
    onDismiss: () -> Unit
) {
    val hScroll = rememberScrollState()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .padding(horizontal = 12.dp)
                .widthIn(max = 520.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item(key = "commit_meta") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = "RUNE COMMIT ${commit.shortHash}",
                                    color = GrowtopiaGoldTrim,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = CommitTimeFormatter.format(Instant.ofEpochSecond(commit.epochSec)),
                                    color = YggCyanAccent,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                )
                            }

                            Text(
                                text = commit.subject,
                                color = GrowtopiaBubbleWhite,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )

                            Text(
                                text = "Author: ${commit.author}",
                                color = GrowtopiaEmeraldOnline,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )

                            Text(
                                text = "SHA: ${commit.hash}",
                                color = RoxTextSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            )

                            if (commit.parents.isNotEmpty()) {
                                Text(
                                    text = "Parent: ${commit.parents.joinToString(", ") { it.take(7) }}",
                                    color = RoxTextSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                )
                            }

                            if (commit.refs.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    for (ref in commit.refs) {
                                        DualCodedChip(ref, HudShapeKind.DIAMOND, GrowtopiaGoldBorder)
                                    }
                                }
                            }
                        }
                    }

                    item(key = "diff_header") {
                        HorizontalDivider(color = GrowtopiaPanelHighlight)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "GIT DIFF",
                                color = YggCyanAccent,
                                fontSize = 12.sp
                            )
                            if (commitDiff != null) {
                                Text(
                                    text = "${commitDiff.lines.size} baris",
                                    color = RoxTextSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }

                    when {
                        isLoadingDiff -> {
                            item(key = "diff_loading") {
                                YggdrasilPixelLoadingPanel(
                                    label = "Memuat git diff commit...",
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        diffError != null -> {
                            item(key = "diff_error") {
                                Surface(
                                    color = GrowtopiaCrimsonDark.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(4.dp),
                                    border = BorderStroke(1.dp, RoxStatusError),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = diffError,
                                            color = GrowtopiaBubbleWhite,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp
                                        )
                                        GrowtopiaWoodButton(
                                            onClick = onRetryDiff,
                                            containerColor = GrowtopiaPanelBg,
                                            topHighlightColor = GrowtopiaPanelHighlight,
                                            bottomShadowColor = GrowtopiaOutline,
                                            rivetColor = null,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            accessibilityLabel = "Muat ulang git diff commit"
                                        ) {
                                            GrowtopiaOutlinedPixelText(
                                                text = "Muat Ulang",
                                                color = GrowtopiaGoldTrim,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        commitDiff != null -> {
                            if (commitDiff.statSummary.isNotBlank()) {
                                item(key = "diff_stat") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(GrowtopiaSlotBg, RoundedCornerShape(4.dp))
                                            .border(1.dp, GrowtopiaPanelHighlight, RoundedCornerShape(4.dp))
                                            .padding(8.dp)
                                    ) {
                                        Text(
                                            text = commitDiff.statSummary,
                                            color = GrowtopiaBubbleWhite,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }
                            if (commitDiff.lines.isEmpty()) {
                                item(key = "diff_empty") {
                                    Text(
                                        text = "(tidak ada perubahan patch teks pada commit ini)",
                                        color = RoxTextSecondary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp
                                    )
                                }
                            } else {
                                itemsIndexed(
                                    items = commitDiff.lines,
                                    key = { idx, _ -> "diff_$idx" }
                                ) { _, diffLine ->
                                    CommitDiffLineRow(
                                        diffLine = diffLine,
                                        horizontalScrollState = hScroll
                                    )
                                }
                            }
                            if (commitDiff.truncated) {
                                item(key = "diff_trunc") {
                                    Text(
                                        text = "Diff dipotong pada ${commitDiff.lines.size} baris pertama agar tetap ringan.",
                                        color = GrowtopiaGoldTrim,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onCopyHash,
                        containerColor = GrowtopiaSapphire,
                        topHighlightColor = GrowtopiaSapphireLight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Salin SHA commit penuh ke clipboard"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Salin SHA",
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
                        accessibilityLabel = "Tutup detail commit"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Tutup",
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
private fun CommitDiffLineRow(
    diffLine: GitDiffLine,
    horizontalScrollState: ScrollState
) {
    val (bgColor, textColor, weight) = when (diffLine.kind) {
        GitDiffLineKind.FILE_HEADER -> Triple(Color(0xFF231C36), GrowtopiaGoldTrim, FontWeight.Bold)
        GitDiffLineKind.HUNK_HEADER -> Triple(Color(0xFF142838), YggCyanAccent, FontWeight.SemiBold)
        GitDiffLineKind.ADDED -> Triple(Color(0xFF102E1E), GrowtopiaEmeraldOnline, FontWeight.Normal)
        GitDiffLineKind.REMOVED -> Triple(Color(0xFF33151C), RoxStatusError, FontWeight.Normal)
        GitDiffLineKind.META -> Triple(GrowtopiaOutline, RoxTextSecondary, FontWeight.Normal)
        GitDiffLineKind.CONTEXT -> Triple(GrowtopiaOutline, RoxTextPrimary, FontWeight.Normal)
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgColor)
            .horizontalScroll(horizontalScrollState)
            .padding(horizontal = 8.dp, vertical = 1.dp)
    ) {
        Text(
            text = diffLine.text.ifEmpty { " " },
            color = textColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = weight,
            fontSize = 10.sp,
            softWrap = false,
            maxLines = 1
        )
    }
}

@Composable
private fun GitActionConfirmDialog(
    pending: PendingGitAction,
    onToggleUpstream: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val repo = pending.repo
    val isPull = pending.action == GitActionKind.PULL_FF_ONLY
    val isDetached = repo.headBranch == null
    val hasTrackedDirty = isPull && repo.dirtyCount > 0
    val needsUpstream = !isPull && repo.upstream == null && !isDetached
    val canConfirm = if (isPull) {
        !isDetached && !hasTrackedDirty
    } else {
        !isDetached && (repo.upstream != null || pending.setUpstreamIfNeeded)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 440.dp)
                .imePadding(),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GrowtopiaOutlinedPixelText(
                    text = if (isPull) "KONFIRMASI GIT PULL" else "KONFIRMASI GIT PUSH",
                    color = GrowtopiaGoldTrim,
                    fontSize = 15.sp
                )
                Text(
                    text = "Repo: ${repo.displayName} (${repo.displayPath})",
                    color = GrowtopiaBubbleWhite,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
                Text(
                    text = "Branch HEAD: ${repo.headBranch ?: "DETACHED @${repo.headCommitShort}"}",
                    color = YggCyanAccent,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )

                if (isPull) {
                    Text(
                        text = "Ketertinggalan upstream: ${repo.behind} commit. Mode eksekusi: git pull --ff-only.",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    when {
                        isDetached -> Text(
                            text = "HEAD sedang detached. Checkout branch lokal terlebih dahulu lewat Terminal.",
                            color = RoxStatusError,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                        hasTrackedDirty -> Text(
                            text = "Ada ${repo.dirtyCount} berkas termodifikasi yang belum di commit. Pull diblokir agar pekerjaan agen tidak bentrok.",
                            color = RoxStatusApproval,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                        repo.untrackedCount > 0 -> Text(
                            text = "Ada ${repo.untrackedCount} berkas baru untracked. Pull fast forward akan berjalan selama tidak menimpa berkas tersebut.",
                            color = RoxStatusApproval,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                        else -> Text(
                            text = "Working tree bersih. Aman menjalankan pull fast forward.",
                            color = GrowtopiaEmeraldOnline,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                } else {
                    Text(
                        text = "Upstream: ${repo.upstream ?: "belum tertaut"} • Ahead lokal: +${repo.ahead} commit.",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "Mode aman: push standar tanpa --force.",
                        color = GrowtopiaEmeraldOnline,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    if (isDetached) {
                        Text(
                            text = "HEAD sedang detached. Checkout branch lokal dulu di Terminal sebelum push.",
                            color = RoxStatusError,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    } else if (needsUpstream) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Switch) {
                                    onToggleUpstream(!pending.setUpstreamIfNeeded)
                                }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Set upstream ke origin/${repo.headBranch}",
                                color = GrowtopiaGoldTrim,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = pending.setUpstreamIfNeeded,
                                onCheckedChange = onToggleUpstream,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = GrowtopiaBubbleWhite,
                                    checkedTrackColor = GrowtopiaEmeraldDeep,
                                    uncheckedThumbColor = RoxTextSecondary,
                                    uncheckedTrackColor = GrowtopiaSlotBg
                                )
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Batalkan aksi Git"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Batal",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onConfirm,
                        enabled = canConfirm,
                        containerColor = if (isPull) GrowtopiaEmeraldDeep else GrowtopiaSapphire,
                        topHighlightColor = if (isPull) GrowtopiaEmeraldOnline else GrowtopiaSapphireLight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = GrowtopiaGoldBorder,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = if (isPull) "Konfirmasi jalankan git pull" else "Konfirmasi jalankan git push"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (isPull) "Ya, Pull" else "Ya, Push",
                            color = GrowtopiaGoldTrim,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CloneRepoDialog(
    urlDraft: String,
    parentDirDraft: String,
    folderDraft: String,
    shallow: Boolean,
    onUrlChanged: (String) -> Unit,
    onParentDirChanged: (String) -> Unit,
    onFolderChanged: (String) -> Unit,
    onShallowToggled: (Boolean) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit
) {
    val urlError = remember(urlDraft) {
        if (urlDraft.isBlank()) {
            null
        } else {
            runCatching { GitCommandBuilder.validateCloneUrl(urlDraft) }.exceptionOrNull()?.message
        }
    }
    val parentError = remember(parentDirDraft) {
        runCatching { GitCommandBuilder.validateCloneParentDir(parentDirDraft) }.exceptionOrNull()?.message
    }
    val folderError = remember(folderDraft) {
        if (folderDraft.isBlank()) {
            null
        } else {
            runCatching { GitCommandBuilder.validateCloneFolderName(folderDraft) }.exceptionOrNull()?.message
        }
    }
    val suggestedFolder = remember(urlDraft) {
        GitCommandBuilder.suggestFolderNameFromUrl(urlDraft)
    }
    val canSubmit = urlDraft.isNotBlank() && urlError == null && parentError == null && folderError == null

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 460.dp)
                .imePadding(),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "CLONE REPOSITORI KE SERVER",
                    color = GrowtopiaGoldTrim,
                    fontSize = 14.sp
                )
                Text(
                    text = "Menggunakan https:// atau ssh:// / git@host:repo.git (memakai kunci SSH server, nice -n 19).",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )

                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = RoxTextPrimary,
                    unfocusedTextColor = RoxTextPrimary,
                    focusedBorderColor = GrowtopiaGoldBorder,
                    unfocusedBorderColor = GrowtopiaPanelHighlight,
                    errorBorderColor = RoxStatusError
                )

                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = onUrlChanged,
                    label = { Text("URL Repositori") },
                    placeholder = { Text("https://github.com/user/repo.git") },
                    isError = urlError != null,
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                if (urlError != null) {
                    Text(
                        text = urlError,
                        color = RoxStatusError,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }

                OutlinedTextField(
                    value = parentDirDraft,
                    onValueChange = onParentDirChanged,
                    label = { Text("Direktori Induk Server") },
                    placeholder = { Text("~ atau /home/ubuntu") },
                    isError = parentError != null,
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                if (parentError != null) {
                    Text(
                        text = parentError,
                        color = RoxStatusError,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }

                OutlinedTextField(
                    value = folderDraft,
                    onValueChange = onFolderChanged,
                    label = { Text("Nama Folder Tujuan (Opsional)") },
                    placeholder = { Text("otomatis: $suggestedFolder") },
                    isError = folderError != null,
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                if (folderError != null) {
                    Text(
                        text = folderError,
                        color = RoxStatusError,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Switch) { onShallowToggled(!shallow) }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Clone cepat (depth 1)",
                        color = GrowtopiaBubbleWhite,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = shallow,
                        onCheckedChange = onShallowToggled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = GrowtopiaBubbleWhite,
                            checkedTrackColor = GrowtopiaEmeraldDeep,
                            uncheckedThumbColor = RoxTextSecondary,
                            uncheckedTrackColor = GrowtopiaSlotBg
                        )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Batalkan clone repositori"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Batal",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 12.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onSubmit,
                        enabled = canSubmit,
                        containerColor = GrowtopiaSapphire,
                        topHighlightColor = GrowtopiaSapphireLight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = GrowtopiaGoldBorder,
                        modifier = Modifier.weight(1f),
                        accessibilityLabel = "Mulai clone repositori"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Mulai Clone",
                            color = GrowtopiaGoldTrim,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GitActionLogDialog(
    result: GitActionResult,
    onDismiss: () -> Unit
) {
    val actionTitle = when (result.action) {
        GitActionKind.FETCH -> "LOG GIT FETCH"
        GitActionKind.PULL_FF_ONLY -> "LOG GIT PULL"
        GitActionKind.PUSH -> "LOG GIT PUSH"
        GitActionKind.CLONE -> "LOG GIT CLONE"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 460.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = actionTitle,
                    color = GrowtopiaGoldTrim,
                    fontSize = 15.sp
                )
                Text(
                    text = result.repoRootPath,
                    color = YggCyanAccent,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = result.summary,
                    color = GrowtopiaEmeraldOnline,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp, max = 260.dp)
                        .background(GrowtopiaOutline)
                        .border(1.dp, GrowtopiaPanelHighlight)
                        .padding(8.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = result.outputLog.ifBlank { "(tidak ada output tambahan dari remote)" },
                        color = RoxTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }
                GrowtopiaWoodButton(
                    onClick = onDismiss,
                    containerColor = GrowtopiaPanelBevel,
                    topHighlightColor = GrowtopiaPanelHighlight,
                    bottomShadowColor = GrowtopiaPanelBg,
                    rivetColor = null,
                    modifier = Modifier.fillMaxWidth(),
                    accessibilityLabel = "Tutup log aksi Git"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "Tutup",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}
