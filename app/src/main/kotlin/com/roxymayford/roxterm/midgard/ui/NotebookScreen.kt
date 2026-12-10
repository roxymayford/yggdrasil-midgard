package com.roxymayford.roxterm.midgard.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.midgard.kernel.KernelStatus
import com.roxymayford.roxterm.midgard.kernel.MemoryPressureLevel
import com.roxymayford.roxterm.midgard.kernel.MidgardKernelGateway
import com.roxymayford.roxterm.midgard.kernel.MidgardMemoryStatus
import com.roxymayford.roxterm.midgard.notebook.DatasetStore
import com.roxymayford.roxterm.midgard.notebook.LocalDatasetSchema
import com.roxymayford.roxterm.midgard.notebook.NotebookStore
import com.roxymayford.roxterm.midgard.notebook.model.CellType
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldDeep
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.MidgardEarthBark
import com.roxymayford.roxterm.ui.theme.MidgardForestDeep
import com.roxymayford.roxterm.ui.theme.MidgardLeafBright
import com.roxymayford.roxterm.ui.theme.RoxBgVoid
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxStatusIdle
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaStatusShapeIcon
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import com.roxymayford.roxterm.ui.world.hud.HudShapeKind
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Rute stateful layar editor notebook Midgard dengan lifecycle autosave dan SAF Export/Import CSV.
 */
@Composable
fun NotebookRoute(
    notebookId: String,
    notebookStore: NotebookStore,
    datasetStore: DatasetStore,
    kernelGateway: MidgardKernelGateway,
    dispatchers: AppDispatchers = DefaultAppDispatchers,
    memoryStatus: MidgardMemoryStatus = MidgardMemoryStatus(),
    onDismissMemoryWarning: () -> Unit = {},
    onOpenMiuiGuide: () -> Unit = {},
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val factory = remember(notebookStore, datasetStore, kernelGateway, dispatchers) {
        NotebookViewModel.provideFactory(
            notebookStore = notebookStore,
            datasetStore = datasetStore,
            kernelGateway = kernelGateway,
            dispatchers = dispatchers
        )
    }
    val viewModel: NotebookViewModel = viewModel(factory = factory)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(notebookId) {
        viewModel.loadNotebook(notebookId)
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.flushAutosave()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.flushAutosave()
        }
    }

    val exportIpynbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-ipynb+json")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val jsonContent = viewModel.buildExportIpynbJson() ?: return@rememberLauncherForActivityResult
        scope.launch {
            val writeResult = withContext(dispatchers.io) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(jsonContent.toByteArray(Charsets.UTF_8))
                    } ?: error("Tidak dapat membuka file tujuan export.")
                }
            }
            writeResult.onSuccess {
                viewModel.showMessage("Notebook berhasil diekspor (.ipynb)")
            }.onFailure { err ->
                viewModel.showMessage("Gagal export .ipynb: ${err.message ?: err.javaClass.simpleName}")
            }
        }
    }

    val importCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val displayName = resolveDocumentDisplayName(context, uri) ?: "imported.csv"
        scope.launch {
            val openResult = withContext(dispatchers.io) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes()
                    } ?: error("Tidak dapat membaca berkas dataset.")
                }
            }
            openResult.onSuccess { bytes ->
                viewModel.importCsvFromStream(displayName, bytes.inputStream())
            }.onFailure { err ->
                viewModel.showMessage("Gagal membaca dataset: ${err.message ?: err.javaClass.simpleName}")
            }
        }
    }

    NotebookScreen(
        uiState = uiState,
        memoryStatus = memoryStatus,
        onDismissMemoryWarning = onDismissMemoryWarning,
        onDismissIdleBanner = viewModel::dismissIdleSleepBanner,
        onOpenMiuiGuide = onOpenMiuiGuide,
        onNavigateBack = {
            viewModel.flushAutosave()
            onNavigateBack()
        },
        onSelectCell = viewModel::selectCell,
        onUpdateCellSource = viewModel::updateCellSource,
        onEditorCursorOrTextChanged = viewModel::onEditorCursorOrTextChanged,
        onDismissCodeAssist = viewModel::dismissCodeAssist,
        onToggleMarkdownEdit = viewModel::toggleMarkdownEditMode,
        onRenameTitle = viewModel::renameNotebookTitle,
        onRunCell = viewModel::runCell,
        onStopExecution = viewModel::stopExecution,
        onRunAllCells = viewModel::runAllCells,
        onRestartKernel = viewModel::restartKernel,
        onSaveNow = viewModel::saveNow,
        onAddCellBelow = viewModel::addCellBelow,
        onMoveCellUp = viewModel::moveCellUp,
        onMoveCellDown = viewModel::moveCellDown,
        onToggleCellType = viewModel::toggleCellType,
        onClearCellOutput = viewModel::clearCellOutput,
        onClearAllOutputs = viewModel::clearAllOutputs,
        onDeleteCell = viewModel::deleteCell,
        onUndoDelete = viewModel::undoDeleteCell,
        onConsumeSnackbar = viewModel::consumeSnackbar,
        onExportIpynb = {
            val safeTitle = (uiState.notebook?.title ?: "midgard_notebook")
                .replace(Regex("""[^A-Za-z0-9._-]+"""), "_")
                .trim('_')
                .ifEmpty { "midgard_notebook" }
            exportIpynbLauncher.launch("$safeTitle.ipynb")
        },
        onImportCsv = {
            importCsvLauncher.launch(
                arrayOf(
                    "text/csv",
                    "text/comma-separated-values",
                    "application/csv",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/vnd.ms-excel",
                    "*/*"
                )
            )
        },
        modifier = modifier
    )
}

/**
 * Layar editor notebook *stateless* bergaya hybrid: toolbar Growtopia pixel + sel editor & output monospace.
 */
@Composable
fun NotebookScreen(
    uiState: NotebookUiState,
    onNavigateBack: () -> Unit,
    onSelectCell: (String) -> Unit,
    onUpdateCellSource: (String, String) -> Unit,
    onToggleMarkdownEdit: (String) -> Unit,
    onRenameTitle: (String) -> Unit,
    onRunCell: (String) -> Unit,
    onStopExecution: () -> Unit,
    onRunAllCells: () -> Unit,
    onRestartKernel: () -> Unit,
    onSaveNow: () -> Unit,
    onAddCellBelow: (String?, CellType) -> Unit,
    onMoveCellUp: (String) -> Unit,
    onMoveCellDown: (String) -> Unit,
    onToggleCellType: (String) -> Unit,
    onClearCellOutput: (String) -> Unit,
    onClearAllOutputs: () -> Unit,
    onDeleteCell: (String) -> Unit,
    onUndoDelete: () -> Unit,
    onConsumeSnackbar: () -> Unit,
    onExportIpynb: () -> Unit,
    onImportCsv: () -> Unit,
    modifier: Modifier = Modifier,
    memoryStatus: MidgardMemoryStatus = MidgardMemoryStatus(),
    onDismissMemoryWarning: () -> Unit = {},
    onDismissIdleBanner: () -> Unit = {},
    onOpenMiuiGuide: () -> Unit = {},
    onEditorCursorOrTextChanged: (String, String, Int) -> Unit = { _, _, _ -> },
    onDismissCodeAssist: () -> Unit = {}
) {
    val notebook = uiState.notebook
    val snackbarHostState = remember { SnackbarHostState() }
    val editorValues = remember(notebook?.id) { mutableStateMapOf<String, TextFieldValue>() }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDatasetsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.snackbarMessage, uiState.canUndoDelete) {
        val msg = uiState.snackbarMessage ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = msg,
            actionLabel = if (uiState.canUndoDelete) "BATALKAN" else null,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed && uiState.canUndoDelete) {
            onUndoDelete()
        } else {
            onConsumeSnackbar()
        }
    }

    val selectedCodeCell = notebook?.cells?.firstOrNull {
        it.id == uiState.selectedCellId && it.type == CellType.CODE
    }

    LaunchedEffect(selectedCodeCell?.id) {
        val sel = selectedCodeCell ?: return@LaunchedEffect
        val curVal = editorValues[sel.id]?.takeIf { it.text == sel.source } ?: TextFieldValue(
            text = sel.source,
            selection = TextRange(sel.source.length)
        )
        onEditorCursorOrTextChanged(sel.id, curVal.text, curVal.selection.start)
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(RoxBgVoid)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
        containerColor = RoxBgVoid,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (selectedCodeCell != null) {
                val applyCodeAssistSuggestion: (CodeAssistSuggestion) -> Unit = { suggestion ->
                    val currentVal = editorValues[selectedCodeCell.id]?.takeIf {
                        it.text == selectedCodeCell.source
                    } ?: TextFieldValue(
                        text = selectedCodeCell.source,
                        selection = TextRange(selectedCodeCell.source.length)
                    )
                    val updated = PythonCodeAssistEngine.applySuggestion(currentVal, suggestion)
                    editorValues[selectedCodeCell.id] = updated
                    if (updated.text != selectedCodeCell.source) {
                        onUpdateCellSource(selectedCodeCell.id, updated.text)
                    }
                    onEditorCursorOrTextChanged(
                        selectedCodeCell.id,
                        updated.text,
                        updated.selection.start
                    )
                }
                val activeEditorVal = editorValues[selectedCodeCell.id]?.takeIf {
                    it.text == selectedCodeCell.source
                } ?: TextFieldValue(
                    text = selectedCodeCell.source,
                    selection = TextRange(selectedCodeCell.source.length)
                )
                val canAcceptGhost = activeEditorVal.selection.collapsed &&
                    uiState.codeAssist.ghostText.isNotEmpty() &&
                    uiState.codeAssist.ghostSuggestion != null

                Column(modifier = Modifier.fillMaxWidth()) {
                    CodeAssistBar(
                        assistState = uiState.codeAssist,
                        onSelectSuggestion = applyCodeAssistSuggestion,
                        onSelectParamChip = { paramName, rStart, rEnd ->
                            val currentVal = editorValues[selectedCodeCell.id]?.takeIf {
                                it.text == selectedCodeCell.source
                            } ?: TextFieldValue(
                                text = selectedCodeCell.source,
                                selection = TextRange(selectedCodeCell.source.length)
                            )
                            val updated = PythonCodeAssistEngine.applyParameterChip(
                                currentVal,
                                paramName,
                                rStart,
                                rEnd
                            )
                            editorValues[selectedCodeCell.id] = updated
                            if (updated.text != selectedCodeCell.source) {
                                onUpdateCellSource(selectedCodeCell.id, updated.text)
                            }
                            onEditorCursorOrTextChanged(
                                selectedCodeCell.id,
                                updated.text,
                                updated.selection.start
                            )
                        },
                        onDismissAssist = onDismissCodeAssist
                    )
                    MidgardExtraKeysBar(
                        enabled = !selectedCodeCell.isRunning,
                        hasGhostCompletion = canAcceptGhost,
                        onAcceptGhostCompletion = {
                            uiState.codeAssist.ghostSuggestion?.let(applyCodeAssistSuggestion)
                        },
                        onInsertSnippet = { snippet, cursorBack ->
                            val currentVal = editorValues[selectedCodeCell.id]?.takeIf {
                                it.text == selectedCodeCell.source
                            } ?: TextFieldValue(
                                text = selectedCodeCell.source,
                                selection = TextRange(selectedCodeCell.source.length)
                            )
                            val updated = CodeEditorLogic.insertSnippetAtCursor(
                                value = currentVal,
                                snippet = snippet,
                                cursorOffsetFromEnd = cursorBack
                            )
                            editorValues[selectedCodeCell.id] = updated
                            if (updated.text != selectedCodeCell.source) {
                                onUpdateCellSource(selectedCodeCell.id, updated.text)
                            }
                            onEditorCursorOrTextChanged(
                                selectedCodeCell.id,
                                updated.text,
                                updated.selection.start
                            )
                        },
                        onUnindent = {
                            val currentVal = editorValues[selectedCodeCell.id]?.takeIf {
                                it.text == selectedCodeCell.source
                            } ?: TextFieldValue(
                                text = selectedCodeCell.source,
                                selection = TextRange(selectedCodeCell.source.length)
                            )
                            val updated = CodeEditorLogic.unindentCurrentLine(currentVal)
                            editorValues[selectedCodeCell.id] = updated
                            if (updated.text != selectedCodeCell.source) {
                                onUpdateCellSource(selectedCodeCell.id, updated.text)
                            }
                            onEditorCursorOrTextChanged(
                                selectedCodeCell.id,
                                updated.text,
                                updated.selection.start
                            )
                        },
                        onMoveCursor = { dCol, dLine ->
                            val currentVal = editorValues[selectedCodeCell.id]?.takeIf {
                                it.text == selectedCodeCell.source
                            } ?: TextFieldValue(
                                text = selectedCodeCell.source,
                                selection = TextRange(selectedCodeCell.source.length)
                            )
                            val updated = CodeEditorLogic.moveCursor(
                                value = currentVal,
                                deltaCols = dCol,
                                deltaLines = dLine
                            )
                            editorValues[selectedCodeCell.id] = updated
                            onEditorCursorOrTextChanged(
                                selectedCodeCell.id,
                                updated.text,
                                updated.selection.start
                            )
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NotebookToolbar(
                title = notebook?.title ?: "Memuat...",
                kernelStatus = uiState.kernelStatus,
                isBusy = uiState.runningCellId != null || uiState.queuedCellIds.isNotEmpty(),
                hasUnsavedChanges = uiState.hasUnsavedChanges,
                isSaving = uiState.isSaving,
                onBack = onNavigateBack,
                onTitleClick = { if (notebook != null) showRenameDialog = true },
                onRunAll = onRunAllCells,
                onStop = onStopExecution,
                onRestart = onRestartKernel,
                onSave = onSaveNow,
                onClearAllOutputs = onClearAllOutputs,
                onExportIpynb = onExportIpynb,
                onImportCsv = onImportCsv,
                onShowDatasets = { showDatasetsDialog = true },
                onOpenMiuiGuide = onOpenMiuiGuide
            )

            uiState.idleSleepBanner?.let { idleReason ->
                MidgardNoticeBanner(
                    message = idleReason,
                    isCritical = false,
                    actionLabel = null,
                    onAction = null,
                    onDismiss = onDismissIdleBanner
                )
            }

            memoryStatus.warningMessage?.let { memWarning ->
                MidgardNoticeBanner(
                    message = memWarning,
                    isCritical = memoryStatus.level == MemoryPressureLevel.CRITICAL,
                    actionLabel = "Restart Kernel",
                    onAction = onRestartKernel,
                    onDismiss = onDismissMemoryWarning
                )
            }

            if (notebook == null) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (uiState.isLoading) "Membuka notebook..." else "Notebook tidak tersedia.",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(
                        items = notebook.cells,
                        key = { _, cell -> cell.id }
                    ) { index, cell ->
                        val tracked = editorValues[cell.id]
                        val editorValue = if (tracked != null && tracked.text == cell.source) {
                            tracked
                        } else {
                            TextFieldValue(
                                text = cell.source,
                                selection = TextRange(cell.source.length)
                            )
                        }

                        val activeGhost = if (cell.id == uiState.selectedCellId && editorValue.selection.collapsed) {
                            uiState.codeAssist.ghostText
                        } else {
                            ""
                        }
                        val activeGhostOffset = if (activeGhost.isNotEmpty()) {
                            uiState.codeAssist.ghostSuggestion?.replaceEnd ?: -1
                        } else {
                            -1
                        }

                        CellItem(
                            cell = cell,
                            editorValue = editorValue,
                            isSelected = cell.id == uiState.selectedCellId,
                            isQueued = cell.id in uiState.queuedCellIds,
                            isEditingMarkdown = cell.id in uiState.editingMarkdownCellIds,
                            canMoveUp = index > 0,
                            canMoveDown = index < notebook.cells.lastIndex,
                            onSelectCell = { onSelectCell(cell.id) },
                            onCodeValueChange = { next ->
                                editorValues[cell.id] = next
                                if (next.text != cell.source) {
                                    onUpdateCellSource(cell.id, next.text)
                                }
                                onEditorCursorOrTextChanged(cell.id, next.text, next.selection.start)
                            },
                            onMarkdownSourceChange = { newText ->
                                onUpdateCellSource(cell.id, newText)
                            },
                            onToggleMarkdownEdit = { onToggleMarkdownEdit(cell.id) },
                            onRunCell = { onRunCell(cell.id) },
                            onStopCell = onStopExecution,
                            onAddCodeBelow = { onAddCellBelow(cell.id, CellType.CODE) },
                            onAddMarkdownBelow = { onAddCellBelow(cell.id, CellType.MARKDOWN) },
                            onMoveUp = { onMoveCellUp(cell.id) },
                            onMoveDown = { onMoveCellDown(cell.id) },
                            onToggleType = { onToggleCellType(cell.id) },
                            onClearOutput = { onClearCellOutput(cell.id) },
                            onDeleteCell = { onDeleteCell(cell.id) },
                            ghostText = activeGhost,
                            ghostOffset = activeGhostOffset
                        )
                    }

                    item(key = "footer_add_cells") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GrowtopiaWoodButton(
                                onClick = { onAddCellBelow(notebook.cells.lastOrNull()?.id, CellType.CODE) },
                                modifier = Modifier.weight(1f),
                                containerColor = GrowtopiaTealDark,
                                topHighlightColor = GrowtopiaTealTrim,
                                bottomShadowColor = GrowtopiaOutline,
                                rivetColor = null
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = "+ SEL CODE",
                                    color = GrowtopiaBubbleWhite,
                                    fontSize = 11.sp
                                )
                            }
                            GrowtopiaWoodButton(
                                onClick = { onAddCellBelow(notebook.cells.lastOrNull()?.id, CellType.MARKDOWN) },
                                modifier = Modifier.weight(1f),
                                containerColor = GrowtopiaPanelBevel,
                                topHighlightColor = GrowtopiaPanelHighlight,
                                bottomShadowColor = GrowtopiaOutline,
                                rivetColor = null
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = "+ SEL MARKDOWN",
                                    color = GrowtopiaBubbleWhite,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRenameDialog && notebook != null) {
        RenameNotebookDialog(
            initialTitle = notebook.title,
            onConfirm = { next ->
                showRenameDialog = false
                onRenameTitle(next)
            },
            onDismiss = { showRenameDialog = false }
        )
    }

    if (showDatasetsDialog) {
        LocalDatasetsDialog(
            datasets = uiState.availableDatasets,
            schemas = uiState.localDatasetSchemas,
            onImportCsv = {
                showDatasetsDialog = false
                onImportCsv()
            },
            onDismiss = { showDatasetsDialog = false }
        )
    }
}

@Composable
private fun NotebookToolbar(
    title: String,
    kernelStatus: KernelStatus,
    isBusy: Boolean,
    hasUnsavedChanges: Boolean,
    isSaving: Boolean,
    onBack: () -> Unit,
    onTitleClick: () -> Unit,
    onRunAll: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onSave: () -> Unit,
    onClearAllOutputs: () -> Unit,
    onExportIpynb: () -> Unit,
    onImportCsv: () -> Unit,
    onShowDatasets: () -> Unit,
    onOpenMiuiGuide: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }

    val (statusLabel, statusShape, statusColor) = when (kernelStatus) {
        KernelStatus.STARTING -> Triple("START", HudShapeKind.TRIANGLE, GrowtopiaGoldBorder)
        KernelStatus.BUSY -> Triple("BUSY", HudShapeKind.TRIANGLE, RoxStatusApproval)
        KernelStatus.IDLE -> Triple("IDLE", HudShapeKind.DIAMOND, GrowtopiaEmeraldOnline)
        KernelStatus.DEAD -> Triple("DEAD", HudShapeKind.CROSS, RoxStatusError)
        KernelStatus.STOPPED -> Triple("OFF", HudShapeKind.SQUARE, RoxStatusIdle)
    }

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MidgardForestDeep,
        bevelColor = MidgardEarthBark,
        highlightColor = MidgardLeafBright,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GrowtopiaWoodButton(
                    onClick = onBack,
                    containerColor = GrowtopiaPanelBevel,
                    topHighlightColor = GrowtopiaPanelHighlight,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    accessibilityLabel = "Kembali ke daftar notebook"
                ) {
                    GrowtopiaOutlinedPixelText(text = "←", fontSize = 13.sp)
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onTitleClick() }
                ) {
                    Text(
                        text = title,
                        color = GrowtopiaBubbleWhite,
                        fontFamily = RoxPixelDisplayFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            isSaving -> "Menyimpan..."
                            hasUnsavedChanges -> "Belum disimpan (autosave)"
                            else -> "Tersimpan (.ipynb)"
                        },
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }

                GrowtopiaFramePanel(
                    containerColor = GrowtopiaSlotBg,
                    bevelColor = GrowtopiaOutline,
                    highlightColor = statusColor,
                    borderColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GrowtopiaStatusShapeIcon(shape = statusShape, color = statusColor, size = 8.dp)
                        Text(
                            text = statusLabel,
                            color = RoxTextPrimary,
                            fontFamily = RoxPixelDisplayFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToolbarPill(
                    label = "▶ RUN ALL",
                    bg = GrowtopiaEmeraldDeep,
                    border = GrowtopiaEmeraldOnline,
                    onClick = onRunAll
                )
                if (isBusy) {
                    ToolbarPill(
                        label = "■ STOP",
                        bg = GrowtopiaCrimsonDark,
                        border = RoxStatusError,
                        onClick = onStop
                    )
                }
                ToolbarPill(
                    label = "↻ RESTART",
                    bg = GrowtopiaPanelBevel,
                    border = GrowtopiaGoldBorder,
                    onClick = onRestart
                )
                ToolbarPill(
                    label = "SAVE",
                    bg = GrowtopiaPanelBevel,
                    border = GrowtopiaTealTrim,
                    onClick = onSave
                )
                Box {
                    ToolbarPill(
                        label = "MENU ▾",
                        bg = GrowtopiaPanelBevel,
                        border = GrowtopiaPanelHighlight,
                        onClick = { showMenu = true }
                    )
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Export .ipynb (SAF)") },
                            onClick = {
                                showMenu = false
                                onExportIpynb()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Import CSV / Excel") },
                            onClick = {
                                showMenu = false
                                onImportCsv()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Lihat Dataset Lokal") },
                            onClick = {
                                showMenu = false
                                onShowDatasets()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Bersihkan Semua Output") },
                            onClick = {
                                showMenu = false
                                onClearAllOutputs()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Panduan Baterai MIUI") },
                            onClick = {
                                showMenu = false
                                onOpenMiuiGuide()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolbarPill(
    label: String,
    bg: Color,
    border: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = bg,
        contentColor = GrowtopiaBubbleWhite,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, border)
    ) {
        Text(
            text = label,
            color = GrowtopiaBubbleWhite,
            fontFamily = RoxPixelDisplayFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun RenameNotebookDialog(
    initialTitle: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var titleInput by remember(initialTitle) { mutableStateOf(initialTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ganti Nama Notebook", fontFamily = RoxPixelDisplayFamily) },
        text = {
            OutlinedTextField(
                value = titleInput,
                onValueChange = { titleInput = it },
                singleLine = true,
                label = { Text("Judul") }
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(titleInput) }) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

@Composable
private fun LocalDatasetsDialog(
    datasets: List<String>,
    schemas: List<LocalDatasetSchema> = emptyList(),
    onImportCsv: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dataset Lokal (Offline)", fontFamily = RoxPixelDisplayFamily) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Gunakan pd.read_csv(\"nama.csv\"), pd.read_excel(\"nama.xlsx\"), atau midgard.load_dataset(\"nama\"):",
                    fontSize = 12.sp
                )
                if (schemas.isNotEmpty()) {
                    for (schema in schemas) {
                        val colsPreview = if (schema.columns.isNotEmpty()) {
                            val head = schema.columns.take(4).joinToString(", ") { it.name }
                            val extra = if (schema.columns.size > 4) " (+${schema.columns.size - 4})" else ""
                            " — $head$extra"
                        } else {
                            ""
                        }
                        Text(
                            text = "• ${schema.fileName}$colsPreview",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                } else if (datasets.isEmpty()) {
                    Text("Belum ada dataset lokal (CSV/Excel).", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                } else {
                    for (ds in datasets) {
                        Text("• $ds", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onImportCsv) {
                Text("Import CSV/Excel")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup")
            }
        }
    )
}

@Composable
private fun MidgardNoticeBanner(
    message: String,
    isCritical: Boolean,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val bg = if (isCritical) GrowtopiaCrimsonDark.copy(alpha = 0.75f) else Color(0xFF282012)
    val border = if (isCritical) RoxStatusError else GrowtopiaGoldBorder

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = bg,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                color = RoxTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                modifier = Modifier.weight(1f)
            )
            if (actionLabel != null && onAction != null) {
                TextButton(
                    onClick = onAction,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = actionLabel,
                        color = GrowtopiaGoldBorder,
                        fontFamily = RoxPixelDisplayFamily,
                        fontSize = 11.sp
                    )
                }
            }
            TextButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "Tutup",
                    color = RoxTextSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }
}

internal fun resolveDocumentDisplayName(context: android.content.Context, uri: Uri): String? {
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')
}
