package com.roxymayford.roxterm.midgard.notebook.model

import androidx.compose.runtime.Immutable

/**
 * Tipe sel pada notebook Midgard.
 */
enum class CellType {
    CODE,
    MARKDOWN
}

/**
 * Output hasil eksekusi sel Python pada Midgard.
 */
@Immutable
sealed interface CellOutput {

    @Immutable
    data class StreamOutput(
        val name: String,
        val text: String
    ) : CellOutput

    @Immutable
    data class TextResultOutput(
        val textPlain: String,
        val textHtml: String? = null,
        val executionCount: Int? = null,
        val isDisplayData: Boolean = false
    ) : CellOutput

    @Immutable
    data class TableOutput(
        val columns: List<String>,
        val rows: List<List<String>>,
        val totalRows: Int,
        val totalCols: Int,
        val truncated: Boolean,
        val textPlain: String = "",
        val textHtml: String? = null,
        val executionCount: Int? = null,
        val isDisplayData: Boolean = false
    ) : CellOutput

    @Immutable
    data class ImageOutput(
        val imagePath: String,
        val textPlain: String = "",
        val executionCount: Int? = null
    ) : CellOutput

    @Immutable
    data class ErrorOutput(
        val ename: String,
        val evalue: String,
        val traceback: List<String> = emptyList()
    ) : CellOutput
}

/**
 * Representasi satu sel kode atau markdown dalam notebook.
 */
@Immutable
data class NotebookCell(
    val id: String,
    val type: CellType,
    val source: String,
    val outputs: List<CellOutput> = emptyList(),
    val executionCount: Int? = null,
    val isRunning: Boolean = false,
    val metadataJson: String? = null,
    val unknownFieldsJson: String? = null
)

/**
 * Dokumen notebook utuh di memori/UI beserta metadata `.ipynb` yang dipertahankan saat round-trip.
 */
@Immutable
data class NotebookDocument(
    val id: String,
    val title: String,
    val cells: List<NotebookCell>,
    val updatedAtEpochMs: Long,
    val metadataJson: String? = null,
    val unknownRootFieldsJson: String? = null
)

/**
 * Ringkasan notebook untuk daftar layar awal Midgard.
 */
@Immutable
data class NotebookSummary(
    val id: String,
    val title: String,
    val cellCount: Int,
    val updatedAtEpochMs: Long
)
