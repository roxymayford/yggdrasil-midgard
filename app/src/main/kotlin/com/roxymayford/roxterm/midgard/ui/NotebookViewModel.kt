package com.roxymayford.roxterm.midgard.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.midgard.kernel.KernelEvent
import com.roxymayford.roxterm.midgard.kernel.KernelExecuteResponse
import com.roxymayford.roxterm.midgard.kernel.KernelRichPayload
import com.roxymayford.roxterm.midgard.kernel.KernelStatus
import com.roxymayford.roxterm.midgard.kernel.MidgardKernelGateway
import com.roxymayford.roxterm.midgard.notebook.DatasetStore
import com.roxymayford.roxterm.midgard.notebook.LocalDatasetSchema
import com.roxymayford.roxterm.midgard.notebook.NotebookStore
import com.roxymayford.roxterm.midgard.notebook.model.CellOutput
import com.roxymayford.roxterm.midgard.notebook.model.CellType
import com.roxymayford.roxterm.midgard.notebook.model.NotebookCell
import com.roxymayford.roxterm.midgard.notebook.model.NotebookDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.UUID

/**
 * Snapshot state reaktif untuk layar editor notebook Midgard.
 */
@Immutable
data class NotebookUiState(
    val notebook: NotebookDocument? = null,
    val selectedCellId: String? = null,
    val editingMarkdownCellIds: Set<String> = emptySet(),
    val kernelStatus: KernelStatus = KernelStatus.STOPPED,
    val runningCellId: String? = null,
    val queuedCellIds: Set<String> = emptySet(),
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val hasUnsavedChanges: Boolean = false,
    val lastSavedAtEpochMs: Long? = null,
    val snackbarMessage: String? = null,
    val canUndoDelete: Boolean = false,
    val availableDatasets: List<String> = emptyList(),
    val localDatasetSchemas: List<LocalDatasetSchema> = emptyList(),
    val codeAssist: CodeAssistState = CodeAssistState(),
    val idleSleepBanner: String? = null,
    val isAssistDismissedForCursor: Boolean = false
)

private data class AssistCursorSnapshot(
    val cellId: String,
    val code: String,
    val cursor: Int
)

private data class DeletedCellBackup(
    val cell: NotebookCell,
    val index: Int
)

/**
 * ViewModel pemilik state notebook aktif, antrean eksekusi kernel, undo hapus sel, dan autosave.
 */
class NotebookViewModel(
    private val notebookStore: NotebookStore,
    private val datasetStore: DatasetStore,
    private val kernelGateway: MidgardKernelGateway,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val autosaveDebounceMs: Long = DEFAULT_AUTOSAVE_DEBOUNCE_MS
) : ViewModel() {

    private val _uiState = MutableStateFlow(NotebookUiState())
    val uiState: StateFlow<NotebookUiState> = _uiState.asStateFlow()

    private val saveMutex = Mutex()
    private var autosaveJob: Job? = null
    private var deletedBackup: DeletedCellBackup? = null
    private var assistRequestSeq: Int = 0
    private var assistJob: Job? = null
    private var latestStaticAssist: CodeAssistState = CodeAssistState()
    private var latestAssistSnapshot: AssistCursorSnapshot? = null
    private var cachedDatasetSchemas: List<LocalDatasetSchema> = emptyList()

    init {
        viewModelScope.launch {
            kernelGateway.status.collect { status ->
                _uiState.update { it.copy(kernelStatus = status) }
            }
        }
        viewModelScope.launch {
            kernelGateway.events.collect(::handleKernelEvent)
        }
        viewModelScope.launch {
            kernelGateway.assistResults.collect { kernelResponse ->
                val snapshot = latestAssistSnapshot ?: return@collect
                if (kernelResponse.requestId != assistRequestSeq) return@collect
                val merged = PythonCodeAssistEngine.mergeWithKernelResponse(
                    staticState = latestStaticAssist,
                    kernelResponse = kernelResponse,
                    code = snapshot.code,
                    cursor = snapshot.cursor
                )
                _uiState.update { state ->
                    if (state.isAssistDismissedForCursor || state.selectedCellId != snapshot.cellId) {
                        state
                    } else {
                        state.copy(codeAssist = merged)
                    }
                }
            }
        }
    }

    fun loadNotebook(notebookId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            withContext(dispatchers.io) {
                runCatching { datasetStore.ensureBundledDatasetsCopied() }
            }
            val (datasets, schemas) = withContext(dispatchers.io) {
                val names = runCatching { datasetStore.listLocalCsvFiles() }.getOrDefault(emptyList())
                val parsedSchemas = runCatching { datasetStore.listLocalDatasetSchemas() }.getOrDefault(emptyList())
                names to parsedSchemas
            }
            cachedDatasetSchemas = schemas
            val loaded = withContext(dispatchers.io) {
                notebookStore.loadNotebook(notebookId)
            }
            _uiState.update { state ->
                val firstCodeId = loaded?.cells?.firstOrNull { it.type == CellType.CODE }?.id
                    ?: loaded?.cells?.firstOrNull()?.id
                state.copy(
                    notebook = loaded,
                    selectedCellId = firstCodeId,
                    isLoading = false,
                    hasUnsavedChanges = false,
                    lastSavedAtEpochMs = loaded?.updatedAtEpochMs,
                    availableDatasets = datasets,
                    localDatasetSchemas = schemas,
                    snackbarMessage = if (loaded == null) "Notebook tidak ditemukan." else null
                )
            }
        }
    }

    fun refreshDatasets() {
        viewModelScope.launch {
            val (datasets, schemas) = withContext(dispatchers.io) {
                val names = runCatching { datasetStore.listLocalCsvFiles() }.getOrDefault(emptyList())
                val parsedSchemas = runCatching { datasetStore.listLocalDatasetSchemas() }.getOrDefault(emptyList())
                names to parsedSchemas
            }
            cachedDatasetSchemas = schemas
            _uiState.update {
                it.copy(
                    availableDatasets = datasets,
                    localDatasetSchemas = schemas
                )
            }
        }
    }

    fun selectCell(cellId: String) {
        val changed = _uiState.value.selectedCellId != cellId
        if (changed) {
            assistJob?.cancel()
            latestAssistSnapshot = null
        }
        _uiState.update { state ->
            if (changed) {
                state.copy(
                    selectedCellId = cellId,
                    codeAssist = CodeAssistState(),
                    isAssistDismissedForCursor = false
                )
            } else {
                state.copy(selectedCellId = cellId)
            }
        }
    }

    fun onEditorCursorOrTextChanged(cellId: String, code: String, cursor: Int) {
        val nextSnapshot = AssistCursorSnapshot(cellId = cellId, code = code, cursor = cursor)
        if (nextSnapshot == latestAssistSnapshot && _uiState.value.isAssistDismissedForCursor) {
            return
        }
        latestAssistSnapshot = nextSnapshot
        val otherCells = _uiState.value.notebook?.cells
            ?.filter { it.id != cellId && it.type == CellType.CODE }
            ?.map { it.source }
            .orEmpty()
        val staticAssist = PythonCodeAssistEngine.analyze(
            code = code,
            cursor = cursor,
            notebookCellsCode = otherCells,
            datasetSchemas = cachedDatasetSchemas
        )
        latestStaticAssist = staticAssist
        _uiState.update { state ->
            state.copy(
                codeAssist = staticAssist,
                isAssistDismissedForCursor = false
            )
        }

        assistJob?.cancel()
        val reqId = ++assistRequestSeq
        if (_uiState.value.kernelStatus == KernelStatus.IDLE) {
            assistJob = viewModelScope.launch {
                delay(ASSIST_DEBOUNCE_MS)
                kernelGateway.requestCodeAssist(requestId = reqId, code = code, cursor = cursor)
            }
        }
    }

    fun dismissCodeAssist() {
        assistJob?.cancel()
        _uiState.update {
            it.copy(
                codeAssist = CodeAssistState(),
                isAssistDismissedForCursor = true
            )
        }
    }

    fun dismissIdleSleepBanner() {
        _uiState.update { it.copy(idleSleepBanner = null) }
    }

    fun toggleMarkdownEditMode(cellId: String) {
        _uiState.update { state ->
            val nextSet = if (cellId in state.editingMarkdownCellIds) {
                state.editingMarkdownCellIds - cellId
            } else {
                state.editingMarkdownCellIds + cellId
            }
            state.copy(editingMarkdownCellIds = nextSet, selectedCellId = cellId)
        }
    }

    fun renameNotebookTitle(newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        mutateNotebook(scheduleAutosave = true) { doc ->
            doc.copy(title = clean)
        }
    }

    fun updateCellSource(cellId: String, newSource: String) {
        mutateNotebook(scheduleAutosave = true) { doc ->
            doc.copy(
                cells = doc.cells.map { cell ->
                    if (cell.id == cellId && cell.source != newSource) {
                        cell.copy(source = newSource)
                    } else {
                        cell
                    }
                }
            )
        }
    }

    fun addCellAbove(anchorCellId: String, type: CellType) {
        addCellRelative(anchorCellId = anchorCellId, type = type, after = false)
    }

    fun addCellBelow(anchorCellId: String?, type: CellType) {
        addCellRelative(anchorCellId = anchorCellId, type = type, after = true)
    }

    private fun addCellRelative(anchorCellId: String?, type: CellType, after: Boolean) {
        val newCell = NotebookCell(
            id = "cell_${UUID.randomUUID().toString().replace("-", "").take(10)}",
            type = type,
            source = ""
        )
        mutateNotebook(scheduleAutosave = true) { doc ->
            val current = doc.cells.toMutableList()
            val idx = if (anchorCellId == null) {
                -1
            } else {
                current.indexOfFirst { it.id == anchorCellId }
            }
            val insertAt = when {
                idx < 0 -> current.size
                after -> idx + 1
                else -> idx
            }
            current.add(insertAt.coerceIn(0, current.size), newCell)
            doc.copy(cells = current)
        }
        _uiState.update { state ->
            val nextEditing = if (type == CellType.MARKDOWN) {
                state.editingMarkdownCellIds + newCell.id
            } else {
                state.editingMarkdownCellIds
            }
            state.copy(
                selectedCellId = newCell.id,
                editingMarkdownCellIds = nextEditing
            )
        }
    }

    fun deleteCell(cellId: String) {
        val doc = _uiState.value.notebook ?: return
        val idx = doc.cells.indexOfFirst { it.id == cellId }
        if (idx < 0) return
        val target = doc.cells[idx]
        if (target.isRunning) {
            _uiState.update { it.copy(snackbarMessage = "Hentikan sel terlebih dahulu sebelum menghapus.") }
            return
        }

        deletedBackup = DeletedCellBackup(cell = target, index = idx)
        val remaining = doc.cells.toMutableList().apply { removeAt(idx) }
        val ensured = if (remaining.isEmpty()) {
            listOf(
                NotebookCell(
                    id = "cell_${UUID.randomUUID().toString().replace("-", "").take(10)}",
                    type = CellType.CODE,
                    source = ""
                )
            )
        } else {
            remaining
        }
        val nextSelected = ensured[idx.coerceIn(0, ensured.lastIndex)].id

        _uiState.update { state ->
            state.copy(
                notebook = doc.copy(cells = ensured),
                selectedCellId = nextSelected,
                hasUnsavedChanges = true,
                canUndoDelete = true,
                snackbarMessage = "Sel dihapus"
            )
        }
        scheduleDebouncedAutosave()
    }

    fun undoDeleteCell() {
        val backup = deletedBackup ?: return
        val doc = _uiState.value.notebook ?: return
        deletedBackup = null
        val list = doc.cells.toMutableList()
        val insertIndex = backup.index.coerceIn(0, list.size)
        list.add(insertIndex, backup.cell)
        _uiState.update { state ->
            state.copy(
                notebook = doc.copy(cells = list),
                selectedCellId = backup.cell.id,
                hasUnsavedChanges = true,
                canUndoDelete = false,
                snackbarMessage = null
            )
        }
        scheduleDebouncedAutosave()
    }

    fun moveCellUp(cellId: String) {
        moveCell(cellId = cellId, delta = -1)
    }

    fun moveCellDown(cellId: String) {
        moveCell(cellId = cellId, delta = 1)
    }

    private fun moveCell(cellId: String, delta: Int) {
        mutateNotebook(scheduleAutosave = true) { doc ->
            val idx = doc.cells.indexOfFirst { it.id == cellId }
            val targetIdx = idx + delta
            if (idx < 0 || targetIdx !in doc.cells.indices) {
                return@mutateNotebook doc
            }
            val mutable = doc.cells.toMutableList()
            val item = mutable.removeAt(idx)
            mutable.add(targetIdx, item)
            doc.copy(cells = mutable)
        }
    }

    fun toggleCellType(cellId: String) {
        var newType: CellType? = null
        mutateNotebook(scheduleAutosave = true) { doc ->
            doc.copy(
                cells = doc.cells.map { cell ->
                    if (cell.id != cellId || cell.isRunning) {
                        cell
                    } else {
                        val toggled = if (cell.type == CellType.CODE) CellType.MARKDOWN else CellType.CODE
                        newType = toggled
                        cell.copy(
                            type = toggled,
                            outputs = if (toggled == CellType.MARKDOWN) emptyList() else cell.outputs,
                            executionCount = if (toggled == CellType.MARKDOWN) null else cell.executionCount
                        )
                    }
                }
            )
        }
        val resolvedType = newType ?: return
        _uiState.update { state ->
            val nextEditing = if (resolvedType == CellType.MARKDOWN) {
                state.editingMarkdownCellIds + cellId
            } else {
                state.editingMarkdownCellIds - cellId
            }
            state.copy(editingMarkdownCellIds = nextEditing)
        }
    }

    fun clearCellOutput(cellId: String) {
        mutateNotebook(scheduleAutosave = true) { doc ->
            doc.copy(
                cells = doc.cells.map { cell ->
                    if (cell.id == cellId) cell.copy(outputs = emptyList()) else cell
                }
            )
        }
    }

    fun clearAllOutputs() {
        mutateNotebook(scheduleAutosave = true) { doc ->
            doc.copy(
                cells = doc.cells.map { cell ->
                    cell.copy(outputs = emptyList(), executionCount = null)
                }
            )
        }
    }

    fun runCell(cellId: String) {
        val doc = _uiState.value.notebook ?: return
        val target = doc.cells.firstOrNull { it.id == cellId } ?: return
        if (target.type != CellType.CODE) return

        val alreadyActive = _uiState.value.runningCellId != null
        _uiState.update { state ->
            val current = state.notebook ?: return@update state
            val updatedCells = current.cells.map { cell ->
                if (cell.id == cellId) {
                    cell.copy(
                        outputs = emptyList(),
                        isRunning = !alreadyActive
                    )
                } else {
                    cell
                }
            }
            state.copy(
                notebook = current.copy(cells = updatedCells),
                selectedCellId = cellId,
                runningCellId = if (!alreadyActive) cellId else state.runningCellId,
                queuedCellIds = if (alreadyActive) state.queuedCellIds + cellId else state.queuedCellIds,
                idleSleepBanner = null
            )
        }
        kernelGateway.enqueueExecute(cellId, target.source)
    }

    fun runAllCells() {
        val doc = _uiState.value.notebook ?: return
        val codeCells = doc.cells.filter { it.type == CellType.CODE }
        if (codeCells.isEmpty()) return

        val firstId = codeCells.first().id
        val codeIds = codeCells.map { it.id }.toSet()
        val hasCurrentRunning = _uiState.value.runningCellId != null
        val nextQueued = if (hasCurrentRunning) {
            _uiState.value.queuedCellIds + codeIds
        } else {
            codeIds - firstId
        }

        _uiState.update { state ->
            val current = state.notebook ?: return@update state
            val updatedCells = current.cells.map { cell ->
                if (cell.id in codeIds) {
                    cell.copy(
                        outputs = emptyList(),
                        isRunning = !hasCurrentRunning && cell.id == firstId
                    )
                } else {
                    cell
                }
            }
            state.copy(
                notebook = current.copy(cells = updatedCells),
                runningCellId = if (!hasCurrentRunning) firstId else state.runningCellId,
                queuedCellIds = nextQueued,
                idleSleepBanner = null
            )
        }
        for (cell in codeCells) {
            kernelGateway.enqueueExecute(cell.id, cell.source)
        }
    }

    fun stopExecution() {
        _uiState.update { state ->
            val updatedCells = state.notebook?.cells?.map { it.copy(isRunning = false) }
            state.copy(
                notebook = state.notebook?.copy(cells = updatedCells.orEmpty()),
                queuedCellIds = emptySet()
            )
        }
        kernelGateway.interruptExecution()
    }

    fun restartKernel() {
        _uiState.update { state ->
            val updatedCells = state.notebook?.cells?.map { it.copy(isRunning = false) }
            state.copy(
                notebook = state.notebook?.copy(cells = updatedCells.orEmpty()),
                runningCellId = null,
                queuedCellIds = emptySet()
            )
        }
        kernelGateway.restartKernel()
    }

    fun saveNow() {
        autosaveJob?.cancel()
        viewModelScope.launch {
            saveCurrentNotebookInternal(showFeedback = true)
        }
    }

    fun flushAutosave() {
        if (!_uiState.value.hasUnsavedChanges) return
        autosaveJob?.cancel()
        viewModelScope.launch {
            withContext(NonCancellable) {
                saveCurrentNotebookInternal(showFeedback = false)
            }
        }
    }

    fun buildExportIpynbJson(): String? {
        val doc = _uiState.value.notebook ?: return null
        return notebookStore.exportIpynbJson(doc)
    }

    fun importCsvFromStream(displayName: String, inputStream: InputStream) {
        viewModelScope.launch {
            val result = withContext(dispatchers.io) {
                datasetStore.importCsvFromStream(displayName, inputStream)
            }
            result.onSuccess { fileName ->
                val (refreshed, refreshedSchemas) = withContext(dispatchers.io) {
                    val names = runCatching { datasetStore.listLocalCsvFiles() }.getOrDefault(emptyList())
                    val schemas = runCatching { datasetStore.listLocalDatasetSchemas() }.getOrDefault(emptyList())
                    names to schemas
                }
                cachedDatasetSchemas = refreshedSchemas
                val importedCols = refreshedSchemas.firstOrNull { it.fileName == fileName }?.columns?.size ?: 0
                val readyMsg = if (importedCols > 0) {
                    "Dataset '$fileName' diimport ($importedCols kolom siap foreshadow)."
                } else {
                    "Dataset '$fileName' diimport ke folder lokal."
                }
                _uiState.update {
                    it.copy(
                        availableDatasets = refreshed,
                        localDatasetSchemas = refreshedSchemas,
                        snackbarMessage = readyMsg
                    )
                }
                val activeSnap = latestAssistSnapshot
                if (activeSnap != null && activeSnap.cellId == _uiState.value.selectedCellId) {
                    onEditorCursorOrTextChanged(activeSnap.cellId, activeSnap.code, activeSnap.cursor)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(snackbarMessage = "Gagal import dataset: ${err.message ?: err.javaClass.simpleName}")
                }
            }
        }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null, canUndoDelete = false) }
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    private fun handleKernelEvent(event: KernelEvent) {
        when (event) {
            is KernelEvent.Stream -> {
                _uiState.update { state ->
                    val doc = state.notebook ?: return@update state
                    val updated = doc.cells.map { cell ->
                        if (cell.id != event.cellId) {
                            cell
                        } else {
                            cell.copy(
                                isRunning = true,
                                outputs = appendStreamOutput(cell.outputs, event.streamName, event.text)
                            )
                        }
                    }
                    state.copy(
                        notebook = doc.copy(cells = updated),
                        runningCellId = event.cellId
                    )
                }
            }
            is KernelEvent.Display -> {
                val mapped = mapRichPayload(event.payload, executionCount = null, isDisplayData = true) ?: return
                _uiState.update { state ->
                    val doc = state.notebook ?: return@update state
                    val updated = doc.cells.map { cell ->
                        if (cell.id != event.cellId) {
                            cell
                        } else {
                            cell.copy(
                                isRunning = true,
                                outputs = appendDedupOutput(cell.outputs, mapped)
                            )
                        }
                    }
                    state.copy(
                        notebook = doc.copy(cells = updated),
                        runningCellId = event.cellId
                    )
                }
            }
            is KernelEvent.ExecuteFinished -> {
                applyExecuteFinished(event.response)
                autosaveJob?.cancel()
                viewModelScope.launch {
                    saveCurrentNotebookInternal(showFeedback = false)
                }
            }
            is KernelEvent.KernelReset -> {
                _uiState.update { state ->
                    val updated = state.notebook?.cells?.map { it.copy(isRunning = false) }
                    state.copy(
                        notebook = state.notebook?.copy(cells = updated.orEmpty()),
                        runningCellId = null,
                        queuedCellIds = emptySet(),
                        snackbarMessage = if (event.ok) {
                            "Kernel di-restart; namespace variabel dikosongkan."
                        } else {
                            "Gagal mereset namespace kernel."
                        }
                    )
                }
            }
            is KernelEvent.KernelRestartedAfterKill -> {
                _uiState.update { state ->
                    val updated = state.notebook?.cells?.map { it.copy(isRunning = false) }
                    state.copy(
                        notebook = state.notebook?.copy(cells = updated.orEmpty()),
                        runningCellId = null,
                        queuedCellIds = emptySet(),
                        snackbarMessage = event.reason
                    )
                }
            }
            is KernelEvent.KernelSleptForIdle -> {
                _uiState.update { state ->
                    val updated = state.notebook?.cells?.map { it.copy(isRunning = false) }
                    state.copy(
                        notebook = state.notebook?.copy(cells = updated.orEmpty()),
                        runningCellId = null,
                        queuedCellIds = emptySet(),
                        idleSleepBanner = event.reason
                    )
                }
            }
        }
    }

    private fun applyExecuteFinished(response: KernelExecuteResponse) {
        _uiState.update { state ->
            val doc = state.notebook ?: return@update state
            val remainingQueued = state.queuedCellIds - response.cellId
            val nextQueuedId = doc.cells.firstOrNull { it.id in remainingQueued }?.id

            val updatedCells = doc.cells.map { cell ->
                when (cell.id) {
                    response.cellId -> {
                        var nextOutputs = cell.outputs
                        response.displays.forEach { disp ->
                            mapRichPayload(disp, executionCount = null, isDisplayData = true)?.let { mapped ->
                                nextOutputs = appendDedupOutput(nextOutputs, mapped)
                            }
                        }
                        response.plots.forEach { plotPath ->
                            val imgOut = CellOutput.ImageOutput(imagePath = plotPath)
                            nextOutputs = appendDedupOutput(nextOutputs, imgOut)
                        }
                        response.result?.let { resPayload ->
                            mapRichPayload(
                                resPayload,
                                executionCount = if (response.executionCount > 0) response.executionCount else null,
                                isDisplayData = false
                            )?.let { mapped ->
                                nextOutputs = appendDedupOutput(nextOutputs, mapped)
                            }
                        }
                        response.error?.let { err ->
                            nextOutputs = nextOutputs + CellOutput.ErrorOutput(
                                ename = err.ename,
                                evalue = err.evalue,
                                traceback = err.traceback
                            )
                        }
                        cell.copy(
                            outputs = nextOutputs,
                            executionCount = if (response.executionCount > 0) {
                                response.executionCount
                            } else {
                                cell.executionCount
                            },
                            isRunning = false
                        )
                    }
                    nextQueuedId -> cell.copy(isRunning = true)
                    else -> cell
                }
            }

            state.copy(
                notebook = doc.copy(cells = updatedCells),
                runningCellId = nextQueuedId,
                queuedCellIds = remainingQueued - setOfNotNull(nextQueuedId),
                hasUnsavedChanges = true
            )
        }
    }

    private fun appendStreamOutput(
        existing: List<CellOutput>,
        streamName: String,
        chunk: String
    ): List<CellOutput> {
        val last = existing.lastOrNull()
        if (last is CellOutput.StreamOutput && last.name == streamName) {
            val combined = (last.text + chunk).takeLast(MAX_UI_STREAM_CHARS)
            return existing.dropLast(1) + last.copy(text = combined)
        }
        return existing + CellOutput.StreamOutput(name = streamName, text = chunk)
    }

    private fun appendDedupOutput(existing: List<CellOutput>, candidate: CellOutput): List<CellOutput> {
        if (candidate is CellOutput.ImageOutput) {
            val alreadyPresent = existing.any {
                it is CellOutput.ImageOutput && it.imagePath == candidate.imagePath
            }
            if (alreadyPresent) return existing
        }
        return existing + candidate
    }

    private fun mapRichPayload(
        payload: KernelRichPayload,
        executionCount: Int?,
        isDisplayData: Boolean
    ): CellOutput? {
        return when (payload.kind) {
            "image" -> {
                val path = payload.imagePath ?: return null
                CellOutput.ImageOutput(
                    imagePath = path,
                    textPlain = payload.textPlain,
                    executionCount = executionCount
                )
            }
            "table" -> {
                CellOutput.TableOutput(
                    columns = payload.columns,
                    rows = payload.rows,
                    totalRows = payload.totalRows,
                    totalCols = payload.totalCols,
                    truncated = payload.truncated,
                    textPlain = payload.textPlain,
                    textHtml = payload.textHtml,
                    executionCount = executionCount,
                    isDisplayData = isDisplayData
                )
            }
            else -> {
                if (payload.textPlain.isEmpty() && payload.textHtml.isNullOrEmpty()) {
                    null
                } else {
                    CellOutput.TextResultOutput(
                        textPlain = payload.textPlain,
                        textHtml = payload.textHtml,
                        executionCount = executionCount,
                        isDisplayData = isDisplayData
                    )
                }
            }
        }
    }

    private inline fun mutateNotebook(
        scheduleAutosave: Boolean,
        crossinline transform: (NotebookDocument) -> NotebookDocument
    ) {
        var mutated = false
        _uiState.update { state ->
            val current = state.notebook ?: return@update state
            val next = transform(current)
            if (next == current) {
                state
            } else {
                mutated = true
                state.copy(
                    notebook = next,
                    hasUnsavedChanges = true
                )
            }
        }
        if (mutated && scheduleAutosave) {
            scheduleDebouncedAutosave()
        }
    }

    private fun scheduleDebouncedAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(autosaveDebounceMs)
            saveCurrentNotebookInternal(showFeedback = false)
        }
    }

    private suspend fun saveCurrentNotebookInternal(showFeedback: Boolean) {
        saveMutex.withLock {
            val snapshot = _uiState.value.notebook ?: return
            _uiState.update { it.copy(isSaving = true) }
            try {
                val res = withContext(dispatchers.io) {
                    notebookStore.saveNotebook(snapshot)
                }
                res.onSuccess { saved ->
                    _uiState.update { state ->
                        val current = state.notebook
                        val sameStructure = current != null &&
                            current.cells == snapshot.cells &&
                            current.title == snapshot.title
                        state.copy(
                            isSaving = false,
                            hasUnsavedChanges = if (sameStructure) false else state.hasUnsavedChanges,
                            lastSavedAtEpochMs = saved.updatedAtEpochMs,
                            snackbarMessage = if (showFeedback) "Notebook tersimpan (.ipynb)" else state.snackbarMessage
                        )
                    }
                }.onFailure { err ->
                    SafeLogger.w(TAG, "Failed saving notebook", err)
                    _uiState.update { state ->
                        state.copy(
                            isSaving = false,
                            snackbarMessage = "Gagal menyimpan: ${err.message ?: err.javaClass.simpleName}"
                        )
                    }
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isSaving = false) }
                throw ce
            }
        }
    }

    companion object {
        private const val TAG = "NotebookViewModel"
        const val DEFAULT_AUTOSAVE_DEBOUNCE_MS = 2_000L
        private const val ASSIST_DEBOUNCE_MS = 120L
        private const val MAX_UI_STREAM_CHARS = 1_048_576

        fun provideFactory(
            notebookStore: NotebookStore,
            datasetStore: DatasetStore,
            kernelGateway: MidgardKernelGateway,
            dispatchers: AppDispatchers = DefaultAppDispatchers
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return NotebookViewModel(
                        notebookStore = notebookStore,
                        datasetStore = datasetStore,
                        kernelGateway = kernelGateway,
                        dispatchers = dispatchers
                    ) as T
                }
            }
        }
    }
}
