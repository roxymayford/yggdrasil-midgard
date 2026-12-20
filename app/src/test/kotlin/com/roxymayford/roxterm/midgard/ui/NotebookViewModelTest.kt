package com.roxymayford.roxterm.midgard.ui

import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.midgard.kernel.KernelAssistItem
import com.roxymayford.roxterm.midgard.kernel.KernelAssistResponse
import com.roxymayford.roxterm.midgard.kernel.KernelErrorPayload
import com.roxymayford.roxterm.midgard.kernel.KernelEvent
import com.roxymayford.roxterm.midgard.kernel.KernelExecuteResponse
import com.roxymayford.roxterm.midgard.kernel.KernelRichPayload
import com.roxymayford.roxterm.midgard.kernel.KernelSignatureInfo
import com.roxymayford.roxterm.midgard.kernel.KernelStatus
import com.roxymayford.roxterm.midgard.kernel.MidgardKernelGateway
import com.roxymayford.roxterm.midgard.kernel.MidgardRuntimeProbe
import com.roxymayford.roxterm.midgard.notebook.DatasetColumnPreview
import com.roxymayford.roxterm.midgard.notebook.DatasetStore
import com.roxymayford.roxterm.midgard.notebook.InMemoryNotebookStore
import com.roxymayford.roxterm.midgard.notebook.LocalDatasetSchema
import com.roxymayford.roxterm.midgard.notebook.NoOpDatasetStore
import java.io.InputStream
import com.roxymayford.roxterm.midgard.notebook.model.CellOutput
import com.roxymayford.roxterm.midgard.notebook.model.CellType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotebookViewModelTest {

    private class FakeKernelGateway : MidgardKernelGateway {
        private val _status = MutableStateFlow(KernelStatus.IDLE)
        override val status: StateFlow<KernelStatus> = _status.asStateFlow()

        private val _probeResult = MutableStateFlow<MidgardRuntimeProbe?>(null)
        override val probeResult: StateFlow<MidgardRuntimeProbe?> = _probeResult.asStateFlow()

        private val _lastError = MutableStateFlow<String?>(null)
        override val lastError: StateFlow<String?> = _lastError.asStateFlow()

        private val _events = MutableSharedFlow<KernelEvent>(extraBufferCapacity = 64)
        override val events: Flow<KernelEvent> = _events.asSharedFlow()

        private val _assistResults = MutableSharedFlow<KernelAssistResponse>(extraBufferCapacity = 32)
        override val assistResults: Flow<KernelAssistResponse> = _assistResults.asSharedFlow()

        val executedRequests = mutableListOf<Pair<String, String>>()
        val assistRequests = mutableListOf<Triple<Int, String, Int>>()
        var interruptedCount = 0
        var restartCount = 0

        override fun probeRuntime() = Unit

        override fun enqueueExecute(cellId: String, code: String) {
            executedRequests.add(cellId to code)
            _status.value = KernelStatus.BUSY
        }

        override fun requestCodeAssist(requestId: Int, code: String, cursor: Int) {
            assistRequests.add(Triple(requestId, code, cursor))
        }

        override fun interruptExecution() {
            interruptedCount++
            _status.value = KernelStatus.IDLE
        }

        override fun restartKernel() {
            restartCount++
            _status.value = KernelStatus.IDLE
            _events.tryEmit(KernelEvent.KernelReset(ok = true))
        }

        override fun shutdownKernel() {
            _status.value = KernelStatus.STOPPED
        }

        suspend fun emitEvent(event: KernelEvent) {
            if (event is KernelEvent.ExecuteFinished) {
                _status.value = KernelStatus.IDLE
            }
            _events.emit(event)
        }

        suspend fun emitAssist(response: KernelAssistResponse) {
            _assistResults.emit(response)
        }
    }

    private val testDispatcher = UnconfinedTestDispatcher()
    private val dispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
        override val main: CoroutineDispatcher = testDispatcher
    }

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `add delete undo move and toggle cell type maintain deterministic state`() = runTest {
        val store = InMemoryNotebookStore()
        val fakeKernel = FakeKernelGateway()
        val vm = NotebookViewModel(
            notebookStore = store,
            datasetStore = NoOpDatasetStore(),
            kernelGateway = fakeKernel,
            dispatchers = dispatchers,
            autosaveDebounceMs = 50L
        )
        try {
            vm.loadNotebook("getting_started")
            val initialCells = vm.uiState.value.notebook?.cells.orEmpty()
            assertEquals(2, initialCells.size)
            val firstId = initialCells[0].id
            val secondId = initialCells[1].id

            vm.addCellBelow(secondId, CellType.CODE)
            val afterAdd = vm.uiState.value.notebook?.cells.orEmpty()
            assertEquals(3, afterAdd.size)
            val thirdId = afterAdd[2].id

            vm.moveCellUp(thirdId)
            val afterMove = vm.uiState.value.notebook?.cells.orEmpty()
            assertEquals(thirdId, afterMove[1].id)

            vm.toggleCellType(thirdId)
            assertEquals(CellType.MARKDOWN, vm.uiState.value.notebook?.cells?.get(1)?.type)

            vm.deleteCell(thirdId)
            assertEquals(2, vm.uiState.value.notebook?.cells?.size)
            assertTrue(vm.uiState.value.canUndoDelete)

            vm.undoDeleteCell()
            val afterUndo = vm.uiState.value.notebook?.cells.orEmpty()
            assertEquals(3, afterUndo.size)
            assertEquals(thirdId, afterUndo[1].id)
            assertEquals(firstId, afterUndo[0].id)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `running cell collects stream deduplicates plot PNG and applies error or restart`() = runTest {
        val store = InMemoryNotebookStore()
        val fakeKernel = FakeKernelGateway()
        val vm = NotebookViewModel(
            notebookStore = store,
            datasetStore = NoOpDatasetStore(),
            kernelGateway = fakeKernel,
            dispatchers = dispatchers,
            autosaveDebounceMs = 50L
        )
        try {
            vm.loadNotebook("getting_started")
            val codeCellId = vm.uiState.value.notebook?.cells?.get(1)?.id ?: ""

            vm.runCell(codeCellId)
            assertEquals(1, fakeKernel.executedRequests.size)
            assertTrue(vm.uiState.value.notebook?.cells?.get(1)?.isRunning == true)

            fakeKernel.emitEvent(KernelEvent.Stream(codeCellId, "stdout", "baris 1\n"))
            fakeKernel.emitEvent(KernelEvent.Stream(codeCellId, "stdout", "baris 2\n"))
            fakeKernel.emitEvent(
                KernelEvent.Display(
                    codeCellId,
                    KernelRichPayload(kind = "image", imagePath = "/cache/plots/p1.png")
                )
            )
            fakeKernel.emitEvent(
                KernelEvent.ExecuteFinished(
                    KernelExecuteResponse(
                        cellId = codeCellId,
                        executionCount = 1,
                        ok = true,
                        result = KernelRichPayload(kind = "text", textPlain = "[0 2 4 6 8]"),
                        plots = listOf("/cache/plots/p1.png")
                    )
                )
            )

            val finishedCell = vm.uiState.value.notebook?.cells?.get(1)
            assertFalse(finishedCell?.isRunning ?: true)
            assertEquals(1, finishedCell?.executionCount)
            assertEquals(3, finishedCell?.outputs?.size)
            assertEquals(
                CellOutput.StreamOutput("stdout", "baris 1\nbaris 2\n"),
                finishedCell?.outputs?.get(0)
            )
            assertEquals(
                CellOutput.ImageOutput("/cache/plots/p1.png"),
                finishedCell?.outputs?.get(1)
            )
            assertEquals(
                CellOutput.TextResultOutput(textPlain = "[0 2 4 6 8]", executionCount = 1),
                finishedCell?.outputs?.get(2)
            )

            vm.runCell(codeCellId)
            fakeKernel.emitEvent(
                KernelEvent.ExecuteFinished(
                    KernelExecuteResponse(
                        cellId = codeCellId,
                        executionCount = 2,
                        ok = false,
                        error = KernelErrorPayload("ZeroDivisionError", "division by zero")
                    )
                )
            )
            assertTrue(vm.uiState.value.notebook?.cells?.get(1)?.outputs?.last() is CellOutput.ErrorOutput)

            vm.restartKernel()
            assertEquals(1, fakeKernel.restartCount)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `code assist updates immediately, merges kernel response, and idle sleep sets banner`() = runTest {
        val store = InMemoryNotebookStore()
        val fakeKernel = FakeKernelGateway()
        val vm = NotebookViewModel(
            notebookStore = store,
            datasetStore = NoOpDatasetStore(),
            kernelGateway = fakeKernel,
            dispatchers = dispatchers,
            autosaveDebounceMs = 50L
        )
        try {
            vm.loadNotebook("getting_started")
            val codeCellId = vm.uiState.value.notebook?.cells?.get(1)?.id ?: ""
            vm.selectCell(codeCellId)

            val code = "sns.scatterplot(data=df, "
            vm.onEditorCursorOrTextChanged(codeCellId, code, code.length)

            assertEquals("sns.scatterplot", vm.uiState.value.codeAssist.signature?.callableName)
            assertEquals("x", vm.uiState.value.codeAssist.signature?.activeParamName)

            testScheduler.advanceTimeBy(150L)
            testScheduler.runCurrent()
            assertEquals(1, fakeKernel.assistRequests.size)
            val reqId = fakeKernel.assistRequests.single().first

            fakeKernel.emitAssist(
                KernelAssistResponse(
                    requestId = reqId,
                    replaceStart = code.length,
                    replaceEnd = code.length,
                    items = listOf(KernelAssistItem("sepal_length", "sepal_length", "col", "kolom df")),
                    signature = KernelSignatureInfo(
                        callableName = "sns.scatterplot",
                        signature = "(data=None, x=None, y=None, hue=None)",
                        summary = "Kernel scatterplot doc.",
                        parameters = listOf("data", "x", "y", "hue"),
                        activeParamName = "x"
                    )
                )
            )
            assertEquals("kernel+static", vm.uiState.value.codeAssist.source)
            assertEquals("Kernel scatterplot doc.", vm.uiState.value.codeAssist.signature?.summary)

            fakeKernel.emitEvent(
                KernelEvent.KernelSleptForIdle("Kernel ditidurkan setelah 10 menit idle.")
            )
            assertEquals(
                "Kernel ditidurkan setelah 10 menit idle.",
                vm.uiState.value.idleSleepBanner
            )

            vm.runCell(codeCellId)
            assertEquals(null, vm.uiState.value.idleSleepBanner)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `dataset import refreshes schemas and column foreshadowing in active cell`() = runTest {
        val store = InMemoryNotebookStore()
        val fakeKernel = FakeKernelGateway()
        val schemas = mutableListOf(
            LocalDatasetSchema(
                fileName = "iris.csv",
                columns = listOf(DatasetColumnPreview("sepal_length", listOf("5.1")))
            )
        )
        val fakeDatasetStore = object : DatasetStore {
            override suspend fun ensureBundledDatasetsCopied() = Unit
            override suspend fun listLocalCsvFiles(): List<String> = schemas.map { it.stem }
            override suspend fun listLocalDatasetSchemas(): List<LocalDatasetSchema> = schemas.toList()
            override suspend fun importCsvFromStream(displayName: String, input: InputStream): Result<String> {
                schemas.add(
                    LocalDatasetSchema(
                        fileName = displayName,
                        columns = listOf(
                            DatasetColumnPreview("Produk", listOf("Kopi")),
                            DatasetColumnPreview("Qty", listOf("3"))
                        )
                    )
                )
                return Result.success(displayName)
            }
        }
        val vm = NotebookViewModel(
            notebookStore = store,
            datasetStore = fakeDatasetStore,
            kernelGateway = fakeKernel,
            dispatchers = dispatchers,
            autosaveDebounceMs = 50L
        )
        try {
            vm.loadNotebook("getting_started")
            val codeCellId = vm.uiState.value.notebook?.cells?.get(1)?.id ?: ""
            vm.selectCell(codeCellId)

            val excelCode = "df = pd.read_excel('pen"
            vm.onEditorCursorOrTextChanged(codeCellId, excelCode, excelCode.length)
            assertTrue(vm.uiState.value.codeAssist.suggestions.none { it.label == "penjualan.xlsx" })

            vm.importCsvFromStream("penjualan.xlsx", "dummy".byteInputStream())
            assertEquals(2, vm.uiState.value.localDatasetSchemas.size)
            assertEquals("penjualan.xlsx", vm.uiState.value.codeAssist.suggestions.first().label)
            assertEquals("jualan.xlsx'", vm.uiState.value.codeAssist.ghostText)

            val colCode = "df = pd.read_excel('penjualan.xlsx')\ndf['Pr"
            vm.onEditorCursorOrTextChanged(codeCellId, colCode, colCode.length)
            assertEquals("Produk", vm.uiState.value.codeAssist.suggestions.first().label)
            assertEquals("oduk'", vm.uiState.value.codeAssist.ghostText)
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
