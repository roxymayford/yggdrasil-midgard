package com.roxymayford.roxterm.midgard.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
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
import com.roxymayford.roxterm.midgard.kernel.MidgardKernelGateway
import com.roxymayford.roxterm.midgard.kernel.MidgardRuntimeProbe
import com.roxymayford.roxterm.midgard.notebook.DatasetStore
import com.roxymayford.roxterm.midgard.notebook.NotebookStore
import com.roxymayford.roxterm.midgard.notebook.model.NotebookSummary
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
import com.roxymayford.roxterm.ui.theme.RoxSurface
import com.roxymayford.roxterm.ui.theme.RoxTermTheme
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaStatusShapeIcon
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import com.roxymayford.roxterm.ui.world.hud.HudShapeKind
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CORE_PACKAGES_ORDER = listOf(
    "numpy",
    "pandas",
    "scipy",
    "scikit-learn",
    "matplotlib",
    "seaborn"
)

/**
 * Rute stateful beranda **Midgard** yang menampilkan daftar notebook `.ipynb`, dataset lokal,
 * aksi SAF Import `.ipynb` / CSV, serta diagnostik runtime Python `:midgard_kernel`.
 */
@Composable
fun MidgardHomeRoute(
    kernelClient: MidgardKernelGateway,
    notebookStore: NotebookStore,
    datasetStore: DatasetStore,
    dispatchers: AppDispatchers = DefaultAppDispatchers,
    onOpenNotebook: (String) -> Unit,
    onBackToGate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val factory = remember(notebookStore, datasetStore, dispatchers) {
        MidgardHomeViewModel.provideFactory(
            notebookStore = notebookStore,
            datasetStore = datasetStore,
            dispatchers = dispatchers
        )
    }
    val homeViewModel: MidgardHomeViewModel = viewModel(factory = factory)
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val kernelStatus by kernelClient.status.collectAsStateWithLifecycle()
    val probeResult by kernelClient.probeResult.collectAsStateWithLifecycle()
    val lastError by kernelClient.lastError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, homeViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                homeViewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(homeViewModel) {
        homeViewModel.refresh()
    }

    LaunchedEffect(kernelClient) {
        val currentStatus = kernelClient.status.value
        val hasProbe = kernelClient.probeResult.value != null
        if (!hasProbe && currentStatus != KernelStatus.STARTING && currentStatus != KernelStatus.BUSY) {
            kernelClient.probeRuntime()
        }
    }

    val importIpynbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val displayName = resolveDocumentDisplayName(context, uri) ?: "imported.ipynb"
        val suggestedTitle = displayName.removeSuffix(".ipynb").ifBlank { "Notebook Import" }
        scope.launch {
            val readResult = withContext(dispatchers.io) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.bufferedReader(Charsets.UTF_8).readText()
                    } ?: error("Tidak dapat membaca berkas .ipynb.")
                }
            }
            readResult.onSuccess { rawJson ->
                homeViewModel.importIpynb(rawJson, suggestedTitle, onOpenNotebook)
            }.onFailure { err ->
                homeViewModel.showFeedback("Gagal membuka .ipynb: ${err.message ?: err.javaClass.simpleName}")
            }
        }
    }

    val importCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val displayName = resolveDocumentDisplayName(context, uri) ?: "dataset.csv"
        scope.launch {
            val readResult = withContext(dispatchers.io) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes()
                    } ?: error("Tidak dapat membaca berkas CSV.")
                }
            }
            readResult.onSuccess { bytes ->
                homeViewModel.importCsv(displayName, bytes.inputStream())
            }.onFailure { err ->
                homeViewModel.showFeedback("Gagal membaca CSV: ${err.message ?: err.javaClass.simpleName}")
            }
        }
    }

    MidgardHomeScreen(
        homeState = homeState,
        kernelStatus = kernelStatus,
        probe = probeResult,
        errorMessage = lastError,
        onBackToGate = onBackToGate,
        onOpenNotebook = onOpenNotebook,
        onCreateNotebook = { title -> homeViewModel.createNotebook(title, onOpenNotebook) },
        onRenameNotebook = homeViewModel::renameNotebook,
        onDuplicateNotebook = homeViewModel::duplicateNotebook,
        onDeleteNotebook = homeViewModel::deleteNotebook,
        onImportIpynb = { importIpynbLauncher.launch(arrayOf("*/*")) },
        onImportCsv = {
            importCsvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "application/csv", "*/*"))
        },
        onRetestRuntime = kernelClient::probeRuntime,
        onShutdownKernel = kernelClient::shutdownKernel,
        onConsumeFeedback = homeViewModel::consumeFeedback,
        modifier = modifier
    )
}

/**
 * Layar beranda Midgard *stateless* bergaya Hybrid Growtopia + monospace gelap bersih.
 */
@Composable
fun MidgardHomeScreen(
    homeState: MidgardHomeUiState,
    kernelStatus: KernelStatus,
    probe: MidgardRuntimeProbe?,
    errorMessage: String?,
    onBackToGate: () -> Unit,
    onOpenNotebook: (String) -> Unit,
    onCreateNotebook: (String) -> Unit,
    onRenameNotebook: (String, String) -> Unit,
    onDuplicateNotebook: (String) -> Unit,
    onDeleteNotebook: (String) -> Unit,
    onImportIpynb: () -> Unit,
    onImportCsv: () -> Unit,
    onRetestRuntime: () -> Unit,
    onShutdownKernel: () -> Unit,
    onConsumeFeedback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showDiagnostics by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<NotebookSummary?>(null) }
    var deleteTarget by remember { mutableStateOf<NotebookSummary?>(null) }

    LaunchedEffect(homeState.feedbackMessage) {
        val msg = homeState.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onConsumeFeedback()
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(RoxBgVoid)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        containerColor = RoxBgVoid,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MidgardHeaderBar(
                    kernelStatus = kernelStatus,
                    onBackToGate = onBackToGate
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = { showCreateDialog = true },
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = GrowtopiaEmeraldOnline,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "+ NOTEBOOK",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onImportIpynb,
                        containerColor = GrowtopiaTealDark,
                        topHighlightColor = GrowtopiaTealTrim,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "IMPORT .IPYNB",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onImportCsv,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "IMPORT CSV",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (homeState.notebooks.isEmpty()) {
                        item(key = "empty_notebooks") {
                            GrowtopiaFramePanel(
                                modifier = Modifier.fillMaxWidth(),
                                containerColor = RoxSurface,
                                bevelColor = GrowtopiaPanelBevel,
                                highlightColor = GrowtopiaPanelHighlight,
                                borderColor = GrowtopiaOutline,
                                rivetColor = null,
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                Text(
                                    text = if (homeState.isLoading) {
                                        "Memuat daftar notebook..."
                                    } else {
                                        "Belum ada notebook. Tekan + NOTEBOOK untuk mulai."
                                    },
                                    color = RoxTextSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    } else {
                        items(
                            items = homeState.notebooks,
                            key = { it.id }
                        ) { summary ->
                            NotebookSummaryCard(
                                summary = summary,
                                onOpen = { onOpenNotebook(summary.id) },
                                onRename = { renameTarget = summary },
                                onDuplicate = { onDuplicateNotebook(summary.id) },
                                onDelete = { deleteTarget = summary }
                            )
                        }
                    }

                    item(key = "local_datasets_summary") {
                        LocalDatasetsSummaryCard(datasets = homeState.localDatasets)
                    }

                    item(key = "runtime_diagnostics_section") {
                        CollapsibleRuntimeDiagnosticsCard(
                            expanded = showDiagnostics,
                            onToggleExpand = { showDiagnostics = !showDiagnostics },
                            kernelStatus = kernelStatus,
                            probe = probe,
                            errorMessage = errorMessage,
                            onRetestRuntime = onRetestRuntime,
                            onShutdownKernel = onShutdownKernel
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        NotebookTitlePromptDialog(
            dialogTitle = "Buat Notebook Baru",
            initialValue = "",
            confirmLabel = "Buat",
            onConfirm = { title ->
                showCreateDialog = false
                onCreateNotebook(title)
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    val currentRename = renameTarget
    if (currentRename != null) {
        NotebookTitlePromptDialog(
            dialogTitle = "Ganti Nama Notebook",
            initialValue = currentRename.title,
            confirmLabel = "Simpan",
            onConfirm = { title ->
                renameTarget = null
                onRenameNotebook(currentRename.id, title)
            },
            onDismiss = { renameTarget = null }
        )
    }

    val currentDelete = deleteTarget
    if (currentDelete != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Hapus Notebook?", fontFamily = RoxPixelDisplayFamily) },
            text = { Text("Hapus permanen '${currentDelete.title}' dari penyimpanan lokal?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        onDeleteNotebook(currentDelete.id)
                    }
                ) {
                    Text("Hapus", color = RoxStatusError)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun NotebookSummaryCard(
    summary: NotebookSummary,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val formattedDate = remember(summary.updatedAtEpochMs) {
        SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(summary.updatedAtEpochMs))
    }

    GrowtopiaFramePanel(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() },
        containerColor = RoxSurface,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = GrowtopiaTealTrim,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = summary.title,
                        color = GrowtopiaBubbleWhite,
                        fontFamily = RoxPixelDisplayFamily,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${summary.cellCount} sel • diubah $formattedDate",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }

                SmallNotebookActionChip(
                    label = "BUKA",
                    bg = GrowtopiaEmeraldDeep,
                    border = GrowtopiaEmeraldOnline,
                    onClick = onOpen
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallNotebookActionChip(
                    label = "Ganti Nama",
                    bg = GrowtopiaPanelBevel,
                    border = GrowtopiaPanelHighlight,
                    onClick = onRename
                )
                SmallNotebookActionChip(
                    label = "Duplikat",
                    bg = GrowtopiaPanelBevel,
                    border = GrowtopiaPanelHighlight,
                    onClick = onDuplicate
                )
                SmallNotebookActionChip(
                    label = "Hapus",
                    bg = GrowtopiaPanelBevel,
                    border = RoxStatusError.copy(alpha = 0.7f),
                    textColor = RoxStatusError,
                    onClick = onDelete
                )
            }
        }
    }
}

@Composable
private fun SmallNotebookActionChip(
    label: String,
    bg: androidx.compose.ui.graphics.Color,
    border: androidx.compose.ui.graphics.Color,
    textColor: androidx.compose.ui.graphics.Color = GrowtopiaBubbleWhite,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = bg,
        contentColor = textColor,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, border)
    ) {
        Text(
            text = label,
            fontFamily = RoxPixelDisplayFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun LocalDatasetsSummaryCard(datasets: List<String>) {
    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = RoxSurface,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = GrowtopiaPanelHighlight,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "DATASET CSV LOKAL (100% OFFLINE)",
                color = GrowtopiaGoldBorder,
                fontFamily = RoxPixelDisplayFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            val dsLine = if (datasets.isEmpty()) {
                "Belum ada file CSV tersalin."
            } else {
                datasets.joinToString("  •  ") { "$it.csv" }
            }
            Text(
                text = dsLine,
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun CollapsibleRuntimeDiagnosticsCard(
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    kernelStatus: KernelStatus,
    probe: MidgardRuntimeProbe?,
    errorMessage: String?,
    onRetestRuntime: () -> Unit,
    onShutdownKernel: () -> Unit
) {
    val isBusy = kernelStatus == KernelStatus.STARTING || kernelStatus == KernelStatus.BUSY
    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = RoxSurface,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = GrowtopiaTealTrim,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleExpand() },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val summary = if (probe != null) {
                    "RUNTIME PYTHON ${probe.pythonVersion} (${if (probe.ok) "SIAP" else "CEK ERROR"})"
                } else {
                    "DIAGNOSTIK RUNTIME :midgard_kernel"
                }
                Text(
                    text = summary,
                    color = GrowtopiaTealTrim,
                    fontFamily = RoxPixelDisplayFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (expanded) "TUTUP ▲" else "LIHAT ▼",
                    color = GrowtopiaGoldBorder,
                    fontFamily = RoxPixelDisplayFamily,
                    fontSize = 11.sp
                )
            }

            if (expanded) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (probe == null) {
                            Text(
                                text = "Status: $kernelStatus. Tekan UJI RUNTIME untuk memverifikasi library.",
                                color = RoxTextSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        } else {
                            MonospaceKeyValueRow(
                                label = "platform.python_version()",
                                value = "${probe.pythonVersion} (${probe.pythonImplementation})",
                                valueColor = GrowtopiaEmeraldOnline
                            )
                            MonospaceKeyValueRow(
                                label = "platform.machine()",
                                value = probe.machine,
                                valueColor = RoxTextPrimary
                            )
                            val keys = (CORE_PACKAGES_ORDER + probe.packages.keys).distinct()
                            for (pkg in keys) {
                                val ver = probe.packages[pkg] ?: "TIDAK ADA"
                                val isErr = ver == "ERROR" || ver == "TIDAK ADA"
                                MonospaceKeyValueRow(
                                    label = pkg,
                                    value = ver,
                                    valueColor = if (isErr) RoxStatusError else GrowtopiaEmeraldOnline
                                )
                            }
                        }

                        val resolvedErr = errorMessage ?: probe?.errorMessage
                        if (!resolvedErr.isNullOrBlank()) {
                            Text(
                                text = resolvedErr,
                                color = RoxStatusError,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallNotebookActionChip(
                        label = if (isBusy) "MENGUJI..." else "UJI RUNTIME",
                        bg = GrowtopiaEmeraldDeep,
                        border = GrowtopiaEmeraldOnline,
                        onClick = { if (!isBusy) onRetestRuntime() }
                    )
                    if (kernelStatus != KernelStatus.STOPPED) {
                        SmallNotebookActionChip(
                            label = "STOP KERNEL",
                            bg = GrowtopiaCrimsonDark,
                            border = RoxStatusError,
                            onClick = onShutdownKernel
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MidgardHeaderBar(
    kernelStatus: KernelStatus,
    onBackToGate: () -> Unit
) {
    val (statusText, statusShape, statusColor) = when (kernelStatus) {
        KernelStatus.STARTING -> Triple("STARTING", HudShapeKind.TRIANGLE, GrowtopiaGoldBorder)
        KernelStatus.BUSY -> Triple("BUSY", HudShapeKind.TRIANGLE, RoxStatusApproval)
        KernelStatus.IDLE -> Triple("IDLE", HudShapeKind.DIAMOND, GrowtopiaEmeraldOnline)
        KernelStatus.DEAD -> Triple("DEAD", HudShapeKind.CROSS, RoxStatusError)
        KernelStatus.STOPPED -> Triple("STOPPED", HudShapeKind.SQUARE, RoxStatusIdle)
    }

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MidgardForestDeep,
        bevelColor = MidgardEarthBark,
        highlightColor = MidgardLeafBright,
        borderColor = GrowtopiaOutline,
        rivetColor = GrowtopiaEmeraldOnline,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GrowtopiaWoodButton(
                onClick = onBackToGate,
                containerColor = GrowtopiaPanelBevel,
                topHighlightColor = GrowtopiaPanelHighlight,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                accessibilityLabel = "Kembali ke Bifröst Gate"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "← GATE",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GrowtopiaOutlinedPixelText(
                    text = "MIDGARD",
                    color = GrowtopiaEmeraldOnline,
                    fontSize = 16.sp
                )
                Text(
                    text = "OFFLINE PYTHON NOTEBOOK",
                    color = GrowtopiaBubbleWhite.copy(alpha = 0.8f),
                    fontFamily = RoxPixelDisplayFamily,
                    fontSize = 9.sp
                )
            }

            GrowtopiaFramePanel(
                containerColor = GrowtopiaSlotBg,
                bevelColor = GrowtopiaOutline,
                highlightColor = statusColor,
                borderColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GrowtopiaStatusShapeIcon(shape = statusShape, color = statusColor, size = 9.dp)
                    Text(
                        text = statusText,
                        color = RoxTextPrimary,
                        fontFamily = RoxPixelDisplayFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun MonospaceKeyValueRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = RoxTextSecondary,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp
        )
        Text(
            text = value,
            color = valueColor,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun NotebookTitlePromptDialog(
    dialogTitle: String,
    initialValue: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dialogTitle, fontFamily = RoxPixelDisplayFamily) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                label = { Text("Nama Notebook") }
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(input) }) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 760)
@Composable
private fun MidgardHomeScreenPreview() {
    RoxTermTheme {
        MidgardHomeScreen(
            homeState = MidgardHomeUiState(
                notebooks = listOf(
                    NotebookSummary(
                        id = "getting_started",
                        title = "Getting Started Midgard",
                        cellCount = 5,
                        updatedAtEpochMs = 1_700_000_000_000L
                    )
                ),
                localDatasets = listOf("iris", "tips", "penguins"),
                isLoading = false
            ),
            kernelStatus = KernelStatus.IDLE,
            probe = MidgardRuntimeProbe(
                pythonVersion = "3.10.22",
                pythonImplementation = "CPython",
                machine = "aarch64",
                packages = mapOf(
                    "numpy" to "1.23.3",
                    "pandas" to "2.1.3",
                    "scipy" to "1.8.1",
                    "scikit-learn" to "1.3.2",
                    "matplotlib" to "3.6.0",
                    "seaborn" to "0.13.2"
                ),
                ok = true
            ),
            errorMessage = null,
            onBackToGate = {},
            onOpenNotebook = {},
            onCreateNotebook = {},
            onRenameNotebook = { _, _ -> },
            onDuplicateNotebook = {},
            onDeleteNotebook = {},
            onImportIpynb = {},
            onImportCsv = {},
            onRetestRuntime = {},
            onShutdownKernel = {},
            onConsumeFeedback = {}
        )
    }
}
