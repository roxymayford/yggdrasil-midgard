package com.roxymayford.roxterm.midgard.kernel

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Siklus hidup proses kernel Python `:midgard_kernel`.
 */
enum class KernelStatus {
    STOPPED,
    STARTING,
    IDLE,
    BUSY,
    DEAD;

    companion object {
        fun fromName(raw: String?): KernelStatus? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.name == raw }
        }
    }
}

/**
 * Hasil verifikasi runtime Python dan keenam paket inti Midgard secara offline.
 */
@Immutable
@Serializable
data class MidgardRuntimeProbe(
    @SerialName("python_version")
    val pythonVersion: String,
    @SerialName("python_implementation")
    val pythonImplementation: String,
    val machine: String,
    val packages: Map<String, String>,
    val ok: Boolean,
    @SerialName("error_message")
    val errorMessage: String? = null
)

/**
 * Payload output kaya (`text`, `table`, `image`) hasil evaluasi ekspresi atau `display()` di Python.
 */
@Immutable
@Serializable
data class KernelRichPayload(
    val kind: String,
    @SerialName("text_plain")
    val textPlain: String = "",
    @SerialName("text_html")
    val textHtml: String? = null,
    val columns: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
    @SerialName("total_rows")
    val totalRows: Int = 0,
    @SerialName("total_cols")
    val totalCols: Int = 0,
    val truncated: Boolean = false,
    @SerialName("image_path")
    val imagePath: String? = null
)

/**
 * Detail kesalahan eksekusi Python dengan traceback yang telah dibersihkan dari frame internal.
 */
@Immutable
@Serializable
data class KernelErrorPayload(
    val ename: String,
    val evalue: String,
    val traceback: List<String> = emptyList()
)

/**
 * Ringkasan akhir eksekusi satu sel dari `midgard_kernel.kernel.run_cell`.
 */
@Immutable
@Serializable
data class KernelExecuteResponse(
    @SerialName("cell_id")
    val cellId: String,
    @SerialName("execution_count")
    val executionCount: Int,
    val ok: Boolean,
    val result: KernelRichPayload? = null,
    val displays: List<KernelRichPayload> = emptyList(),
    val plots: List<String> = emptyList(),
    val error: KernelErrorPayload? = null,
    val truncated: Boolean = false
)

/**
 * Event aliran eksekusi kernel menuju UI notebook.
 */
sealed interface KernelEvent {
    data class Stream(
        val cellId: String,
        val streamName: String,
        val text: String
    ) : KernelEvent

    data class Display(
        val cellId: String,
        val payload: KernelRichPayload
    ) : KernelEvent

    data class ExecuteFinished(
        val response: KernelExecuteResponse
    ) : KernelEvent

    data class KernelReset(
        val ok: Boolean
    ) : KernelEvent

    data class KernelRestartedAfterKill(
        val reason: String
    ) : KernelEvent

    data class KernelSleptForIdle(
        val reason: String
    ) : KernelEvent
}

/**
 * Satu kandidat autocomplete dari introspeksi live Python atau katalog statis Midgard.
 */
@Immutable
@Serializable
data class KernelAssistItem(
    val label: String,
    @SerialName("insert_text")
    val insertText: String,
    val kind: String,
    val detail: String = "",
    @SerialName("cursor_back")
    val cursorBack: Int = 0
)

/**
 * Metadata signature & docstring callable Python aktif untuk panduan parameter inline.
 */
@Immutable
@Serializable
data class KernelSignatureInfo(
    @SerialName("callable_name")
    val callableName: String,
    val signature: String,
    val summary: String = "",
    val parameters: List<String> = emptyList(),
    @SerialName("param_defaults")
    val paramDefaults: Map<String, String> = emptyMap(),
    @SerialName("active_index")
    val activeIndex: Int = 0,
    @SerialName("active_param_name")
    val activeParamName: String? = null
)

/**
 * Respons JSON dari `midgard_kernel.assist.complete_and_inspect`.
 */
@Immutable
@Serializable
data class KernelAssistResponse(
    @SerialName("request_id")
    val requestId: Int = 0,
    @SerialName("replace_start")
    val replaceStart: Int = 0,
    @SerialName("replace_end")
    val replaceEnd: Int = 0,
    val items: List<KernelAssistItem> = emptyList(),
    val signature: KernelSignatureInfo? = null
)
