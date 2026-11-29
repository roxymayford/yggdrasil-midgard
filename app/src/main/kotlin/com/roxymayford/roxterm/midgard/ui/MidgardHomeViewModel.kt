package com.roxymayford.roxterm.midgard.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.midgard.notebook.DatasetStore
import com.roxymayford.roxterm.midgard.notebook.NotebookStore
import com.roxymayford.roxterm.midgard.notebook.model.NotebookSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream

@Immutable
data class MidgardHomeUiState(
    val notebooks: List<NotebookSummary> = emptyList(),
    val localDatasets: List<String> = emptyList(),
    val isLoading: Boolean = true,
    val feedbackMessage: String? = null
)

/**
 * ViewModel daftar notebook dan dataset lokal untuk layar beranda Midgard.
 */
class MidgardHomeViewModel(
    private val notebookStore: NotebookStore,
    private val datasetStore: DatasetStore,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) : ViewModel() {

    private val _uiState = MutableStateFlow(MidgardHomeUiState())
    val uiState: StateFlow<MidgardHomeUiState> = _uiState.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val (notebooks, datasets) = withContext(dispatchers.io) {
                runCatching { datasetStore.ensureBundledDatasetsCopied() }
                val nbs = notebookStore.listNotebooks()
                val csvs = runCatching { datasetStore.listLocalCsvFiles() }.getOrDefault(emptyList())
                nbs to csvs
            }
            _uiState.update {
                it.copy(
                    notebooks = notebooks,
                    localDatasets = datasets,
                    isLoading = false
                )
            }
        }
    }

    fun createNotebook(title: String, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val res = withContext(dispatchers.io) {
                notebookStore.createNotebook(title)
            }
            res.onSuccess { created ->
                refresh()
                onCreated(created.id)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(feedbackMessage = "Gagal membuat notebook: ${err.message ?: err.javaClass.simpleName}")
                }
            }
        }
    }

    fun renameNotebook(id: String, newTitle: String) {
        viewModelScope.launch {
            val res = withContext(dispatchers.io) {
                notebookStore.renameNotebook(id, newTitle)
            }
            res.onSuccess {
                refresh()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(feedbackMessage = "Gagal mengganti nama: ${err.message ?: err.javaClass.simpleName}")
                }
            }
        }
    }

    fun duplicateNotebook(id: String) {
        viewModelScope.launch {
            val res = withContext(dispatchers.io) {
                notebookStore.duplicateNotebook(id)
            }
            res.onSuccess { summary ->
                refresh()
                _uiState.update { it.copy(feedbackMessage = "Didupikasi: ${summary.title}") }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(feedbackMessage = "Gagal duplikasi: ${err.message ?: err.javaClass.simpleName}")
                }
            }
        }
    }

    fun deleteNotebook(id: String) {
        viewModelScope.launch {
            val res = withContext(dispatchers.io) {
                notebookStore.deleteNotebook(id)
            }
            res.onSuccess {
                refresh()
                _uiState.update { it.copy(feedbackMessage = "Notebook dihapus") }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(feedbackMessage = "Gagal menghapus: ${err.message ?: err.javaClass.simpleName}")
                }
            }
        }
    }

    fun importIpynb(rawJson: String, suggestedTitle: String, onImported: (String) -> Unit) {
        viewModelScope.launch {
            val res = withContext(dispatchers.io) {
                notebookStore.importIpynb(rawJson, suggestedTitle)
            }
            res.onSuccess { doc ->
                refresh()
                _uiState.update { it.copy(feedbackMessage = "Berhasil import '${doc.title}'") }
                onImported(doc.id)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(feedbackMessage = "Gagal import .ipynb: ${err.message ?: err.javaClass.simpleName}")
                }
            }
        }
    }

    fun importCsv(displayName: String, inputStream: InputStream) {
        viewModelScope.launch {
            val res = withContext(dispatchers.io) {
                datasetStore.importCsvFromStream(displayName, inputStream)
            }
            res.onSuccess { name ->
                refresh()
                _uiState.update { it.copy(feedbackMessage = "CSV '$name' tersimpan ke folder data Midgard") }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(feedbackMessage = "Gagal import CSV: ${err.message ?: err.javaClass.simpleName}")
                }
            }
        }
    }

    fun showFeedback(message: String) {
        _uiState.update { it.copy(feedbackMessage = message) }
    }

    fun consumeFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    companion object {
        fun provideFactory(
            notebookStore: NotebookStore,
            datasetStore: DatasetStore,
            dispatchers: AppDispatchers = DefaultAppDispatchers
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MidgardHomeViewModel(
                        notebookStore = notebookStore,
                        datasetStore = datasetStore,
                        dispatchers = dispatchers
                    ) as T
                }
            }
        }
    }
}
