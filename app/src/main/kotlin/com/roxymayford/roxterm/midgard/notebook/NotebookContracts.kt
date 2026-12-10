package com.roxymayford.roxterm.midgard.notebook

import com.roxymayford.roxterm.midgard.notebook.model.CellType
import com.roxymayford.roxterm.midgard.notebook.model.NotebookCell
import com.roxymayford.roxterm.midgard.notebook.model.NotebookDocument
import com.roxymayford.roxterm.midgard.notebook.model.NotebookSummary
import java.io.InputStream
import java.util.UUID

/**
 * Kontrak penyimpanan notebook `.ipynb` lokal.
 */
interface NotebookStore {
    suspend fun listNotebooks(): List<NotebookSummary>
    suspend fun loadNotebook(id: String): NotebookDocument?
    suspend fun saveNotebook(document: NotebookDocument): Result<NotebookDocument>
    suspend fun createNotebook(title: String): Result<NotebookDocument>
    suspend fun renameNotebook(id: String, newTitle: String): Result<NotebookSummary>
    suspend fun duplicateNotebook(id: String): Result<NotebookSummary>
    suspend fun deleteNotebook(id: String): Result<Unit>
    suspend fun importIpynb(rawJson: String, suggestedTitle: String): Result<NotebookDocument>
    fun exportIpynbJson(document: NotebookDocument): String
}

/**
 * Ringkasan nama kolom beserta contoh nilai awal untuk foreshadowing kode di Midgard.
 */
data class DatasetColumnPreview(
    val name: String,
    val sampleValues: List<String> = emptyList()
)

/**
 * Skema ringan dataset lokal (CSV / Excel) yang diekstrak di Android tanpa memuat seluruh isi berkas.
 */
data class LocalDatasetSchema(
    val fileName: String,
    val columns: List<DatasetColumnPreview> = emptyList()
) {
    val stem: String
        get() = fileName.substringBeforeLast('.')

    val extension: String
        get() = fileName.substringAfterLast('.', "").lowercase()
}

/**
 * Kontrak pengelolaan folder dataset lokal offline (`filesDir/midgard/data/`).
 */
interface DatasetStore {
    suspend fun ensureBundledDatasetsCopied()
    suspend fun listLocalCsvFiles(): List<String>
    suspend fun importCsvFromStream(displayName: String, input: InputStream): Result<String>
    suspend fun listLocalDatasetSchemas(): List<LocalDatasetSchema> = emptyList()
}

/**
 * Implementasi sementara di memori untuk fase M3 sebelum diganti penyimpanan berkas `.ipynb` pada M4.
 */
class InMemoryNotebookStore : NotebookStore {
    private val docs = linkedMapOf<String, NotebookDocument>()

    init {
        val sample = NotebookDocument(
            id = "getting_started",
            title = "Getting Started",
            cells = listOf(
                NotebookCell(
                    id = "md_intro",
                    type = CellType.MARKDOWN,
                    source = "# Midgard Notebook\nJalankan sel Python secara offline di HP."
                ),
                NotebookCell(
                    id = "code_hello",
                    type = CellType.CODE,
                    source = "import numpy as np\nnp.arange(5) * 2"
                )
            ),
            updatedAtEpochMs = System.currentTimeMillis()
        )
        docs[sample.id] = sample
    }

    override suspend fun listNotebooks(): List<NotebookSummary> {
        return docs.values
            .sortedByDescending { it.updatedAtEpochMs }
            .map { NotebookSummary(it.id, it.title, it.cells.size, it.updatedAtEpochMs) }
    }

    override suspend fun loadNotebook(id: String): NotebookDocument? = docs[id]

    override suspend fun saveNotebook(document: NotebookDocument): Result<NotebookDocument> {
        val updated = document.copy(updatedAtEpochMs = System.currentTimeMillis())
        docs[updated.id] = updated
        return Result.success(updated)
    }

    override suspend fun createNotebook(title: String): Result<NotebookDocument> {
        val id = "nb_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val doc = NotebookDocument(
            id = id,
            title = title.ifBlank { "Notebook Baru" },
            cells = listOf(
                NotebookCell(id = "cell_${UUID.randomUUID().toString().take(8)}", type = CellType.CODE, source = "")
            ),
            updatedAtEpochMs = System.currentTimeMillis()
        )
        docs[id] = doc
        return Result.success(doc)
    }

    override suspend fun renameNotebook(id: String, newTitle: String): Result<NotebookSummary> {
        val existing = docs[id] ?: return Result.failure(IllegalArgumentException("Notebook tidak ditemukan"))
        val updated = existing.copy(
            title = newTitle.trim().ifEmpty { existing.title },
            updatedAtEpochMs = System.currentTimeMillis()
        )
        docs[id] = updated
        return Result.success(NotebookSummary(updated.id, updated.title, updated.cells.size, updated.updatedAtEpochMs))
    }

    override suspend fun duplicateNotebook(id: String): Result<NotebookSummary> {
        val existing = docs[id] ?: return Result.failure(IllegalArgumentException("Notebook tidak ditemukan"))
        val newId = "nb_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val copy = existing.copy(
            id = newId,
            title = "${existing.title} (Salinan)",
            updatedAtEpochMs = System.currentTimeMillis()
        )
        docs[newId] = copy
        return Result.success(NotebookSummary(copy.id, copy.title, copy.cells.size, copy.updatedAtEpochMs))
    }

    override suspend fun deleteNotebook(id: String): Result<Unit> {
        docs.remove(id)
        return Result.success(Unit)
    }

    override suspend fun importIpynb(rawJson: String, suggestedTitle: String): Result<NotebookDocument> {
        return Result.failure(UnsupportedOperationException("IpynbCodec tersedia pada M4"))
    }

    override fun exportIpynbJson(document: NotebookDocument): String = "{}"
}

class NoOpDatasetStore : DatasetStore {
    override suspend fun ensureBundledDatasetsCopied() = Unit
    override suspend fun listLocalCsvFiles(): List<String> = emptyList()
    override suspend fun importCsvFromStream(displayName: String, input: InputStream): Result<String> {
        return Result.failure(UnsupportedOperationException("DatasetStore tersedia pada M4"))
    }
}
