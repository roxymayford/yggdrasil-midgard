package com.roxymayford.roxterm.midgard.notebook

import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.midgard.notebook.model.CellOutput
import com.roxymayford.roxterm.midgard.notebook.model.CellType
import com.roxymayford.roxterm.midgard.notebook.model.NotebookCell
import com.roxymayford.roxterm.midgard.notebook.model.NotebookDocument
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.util.Base64

/**
 * Encoder/decoder standar Jupyter **nbformat 4.5** (`.ipynb`) dengan jaminan round-trip aman
 * yang mempertahankan metadata dan field tambahan dari Jupyter laptop.
 */
object IpynbCodec {

    private const val TAG = "IpynbCodec"
    private const val NBFORMAT_MAJOR = 4
    private const val NBFORMAT_MINOR = 5

    private val SAFE_CELL_ID_REGEX = Regex("""^[A-Za-z0-9_-]{1,64}$""")
    private val KNOWN_ROOT_KEYS = setOf("cells", "metadata", "nbformat", "nbformat_minor")
    private val KNOWN_CELL_KEYS = setOf("id", "cell_type", "metadata", "source", "execution_count", "outputs")

    private val jsonCodec = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Mengubah [NotebookDocument] menjadi string JSON `.ipynb` kompatibel nbformat 4.5.
     */
    fun encode(document: NotebookDocument): String {
        val unknownRoot = parseJsonObjectOrNull(document.unknownRootFieldsJson)
        val existingRootMeta = parseJsonObjectOrNull(document.metadataJson)

        val mergedMetadata = buildJsonObject {
            existingRootMeta?.forEach { (k, v) ->
                if (k != "midgard") {
                    put(k, v)
                }
            }
            if (existingRootMeta?.containsKey("kernelspec") != true) {
                put(
                    "kernelspec",
                    buildJsonObject {
                        put("display_name", JsonPrimitive("Midgard Python 3.10"))
                        put("language", JsonPrimitive("python"))
                        put("name", JsonPrimitive("python3"))
                    }
                )
            }
            if (existingRootMeta?.containsKey("language_info") != true) {
                put(
                    "language_info",
                    buildJsonObject {
                        put("name", JsonPrimitive("python"))
                        put("version", JsonPrimitive("3.10.22"))
                        put("mimetype", JsonPrimitive("text/x-python"))
                        put("file_extension", JsonPrimitive(".py"))
                    }
                )
            }
            put(
                "midgard",
                buildJsonObject {
                    put("title", JsonPrimitive(document.title))
                    put("updated_at_ms", JsonPrimitive(document.updatedAtEpochMs))
                }
            )
        }

        val root = buildJsonObject {
            unknownRoot?.forEach { (k, v) ->
                if (k !in KNOWN_ROOT_KEYS) {
                    put(k, v)
                }
            }
            put(
                "cells",
                buildJsonArray {
                    document.cells.forEachIndexed { idx, cell ->
                        add(encodeCell(cell, idx))
                    }
                }
            )
            put("metadata", mergedMetadata)
            put("nbformat", JsonPrimitive(NBFORMAT_MAJOR))
            put("nbformat_minor", JsonPrimitive(NBFORMAT_MINOR))
        }

        return jsonCodec.encodeToString(JsonObject.serializer(), root) + "\n"
    }

    /**
     * Menguraikan string JSON `.ipynb` menjadi [NotebookDocument], mengekstrak gambar base64 PNG ke [plotDir].
     */
    fun decode(
        rawJson: String,
        fallbackId: String,
        fallbackTitle: String,
        plotDir: File
    ): NotebookDocument {
        val root = jsonCodec.parseToJsonElement(rawJson).jsonObject
        val rootMeta = root["metadata"] as? JsonObject

        val midgardMeta = rootMeta?.get("midgard") as? JsonObject
        val title = midgardMeta?.get("title")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackTitle
        val updatedAtMs = midgardMeta?.get("updated_at_ms")?.jsonPrimitive?.longOrNull
            ?: System.currentTimeMillis()

        val unknownRoot = buildJsonObject {
            root.forEach { (k, v) ->
                if (k !in KNOWN_ROOT_KEYS) put(k, v)
            }
        }
        val unknownRootJson = if (unknownRoot.isEmpty()) {
            null
        } else {
            jsonCodec.encodeToString(JsonObject.serializer(), unknownRoot)
        }
        val metaJson = rootMeta?.let { jsonCodec.encodeToString(JsonObject.serializer(), it) }

        val rawCells = root["cells"]?.jsonArray ?: JsonArray(emptyList())
        val decodedCells = rawCells.mapIndexedNotNull { idx, elem ->
            val cellObj = elem as? JsonObject ?: return@mapIndexedNotNull null
            decodeCell(cellObj = cellObj, index = idx, plotDir = plotDir)
        }

        return NotebookDocument(
            id = fallbackId,
            title = title,
            cells = decodedCells,
            updatedAtEpochMs = updatedAtMs,
            metadataJson = metaJson,
            unknownRootFieldsJson = unknownRootJson
        )
    }

    private fun encodeCell(cell: NotebookCell, index: Int): JsonObject {
        val safeId = sanitizeCellId(cell.id, index)
        val unknownCell = parseJsonObjectOrNull(cell.unknownFieldsJson)
        val cellMeta = parseJsonObjectOrNull(cell.metadataJson) ?: JsonObject(emptyMap())

        return buildJsonObject {
            unknownCell?.forEach { (k, v) ->
                if (k !in KNOWN_CELL_KEYS) put(k, v)
            }
            put("id", JsonPrimitive(safeId))
            put("cell_type", JsonPrimitive(if (cell.type == CellType.CODE) "code" else "markdown"))
            put("metadata", cellMeta)
            put("source", stringToLinesJsonArray(cell.source))
            if (cell.type == CellType.CODE) {
                put(
                    "execution_count",
                    cell.executionCount?.let { JsonPrimitive(it) } ?: JsonNull
                )
                put(
                    "outputs",
                    buildJsonArray {
                        for (output in cell.outputs) {
                            add(encodeOutput(output, cell.executionCount))
                        }
                    }
                )
            }
        }
    }

    private fun encodeOutput(output: CellOutput, cellExecCount: Int?): JsonObject {
        return when (output) {
            is CellOutput.StreamOutput -> buildJsonObject {
                put("output_type", JsonPrimitive("stream"))
                put("name", JsonPrimitive(output.name))
                put("text", stringToLinesJsonArray(output.text))
            }
            is CellOutput.ErrorOutput -> buildJsonObject {
                put("output_type", JsonPrimitive("error"))
                put("ename", JsonPrimitive(output.ename))
                put("evalue", JsonPrimitive(output.evalue))
                put(
                    "traceback",
                    buildJsonArray {
                        for (line in output.traceback) {
                            add(JsonPrimitive(line))
                        }
                    }
                )
            }
            is CellOutput.ImageOutput -> {
                val pngBase64 = runCatching {
                    val file = File(output.imagePath)
                    if (file.exists() && file.isFile) {
                        Base64.getEncoder().encodeToString(file.readBytes())
                    } else {
                        null
                    }
                }.getOrNull()

                buildJsonObject {
                    put("output_type", JsonPrimitive("display_data"))
                    put(
                        "data",
                        buildJsonObject {
                            if (pngBase64 != null) {
                                put("image/png", JsonPrimitive(pngBase64))
                            }
                            put(
                                "text/plain",
                                stringToLinesJsonArray(
                                    output.textPlain.ifBlank { "<Figure size Midgard>" }
                                )
                            )
                        }
                    )
                    put("metadata", JsonObject(emptyMap()))
                }
            }
            is CellOutput.TableOutput -> {
                val execCount = output.executionCount ?: cellExecCount
                val isExecResult = !output.isDisplayData && execCount != null
                buildJsonObject {
                    put("output_type", JsonPrimitive(if (isExecResult) "execute_result" else "display_data"))
                    if (!output.isDisplayData && execCount != null) {
                        put("execution_count", JsonPrimitive(execCount))
                    }
                    put(
                        "data",
                        buildJsonObject {
                            put("text/plain", stringToLinesJsonArray(output.textPlain))
                            if (!output.textHtml.isNullOrBlank()) {
                                put("text/html", stringToLinesJsonArray(output.textHtml))
                            }
                        }
                    )
                    put(
                        "metadata",
                        buildJsonObject {
                            put(
                                "midgard_table",
                                buildJsonObject {
                                    put(
                                        "columns",
                                        buildJsonArray { output.columns.forEach { add(JsonPrimitive(it)) } }
                                    )
                                    put(
                                        "rows",
                                        buildJsonArray {
                                            output.rows.forEach { row ->
                                                add(buildJsonArray { row.forEach { add(JsonPrimitive(it)) } })
                                            }
                                        }
                                    )
                                    put("total_rows", JsonPrimitive(output.totalRows))
                                    put("total_cols", JsonPrimitive(output.totalCols))
                                    put("truncated", JsonPrimitive(output.truncated))
                                }
                            )
                        }
                    )
                }
            }
            is CellOutput.TextResultOutput -> {
                val execCount = output.executionCount ?: cellExecCount
                val isExecResult = !output.isDisplayData && execCount != null
                buildJsonObject {
                    put("output_type", JsonPrimitive(if (isExecResult) "execute_result" else "display_data"))
                    if (!output.isDisplayData && execCount != null) {
                        put("execution_count", JsonPrimitive(execCount))
                    }
                    put(
                        "data",
                        buildJsonObject {
                            put("text/plain", stringToLinesJsonArray(output.textPlain))
                            if (!output.textHtml.isNullOrBlank()) {
                                put("text/html", stringToLinesJsonArray(output.textHtml))
                            }
                        }
                    )
                    put("metadata", JsonObject(emptyMap()))
                }
            }
        }
    }

    private fun decodeCell(
        cellObj: JsonObject,
        index: Int,
        plotDir: File
    ): NotebookCell? {
        val rawType = cellObj["cell_type"]?.jsonPrimitive?.contentOrNull ?: return null
        val cellType = when (rawType) {
            "code" -> CellType.CODE
            "markdown", "raw" -> CellType.MARKDOWN
            else -> return null
        }

        val rawId = cellObj["id"]?.jsonPrimitive?.contentOrNull
        val cellId = sanitizeCellId(rawId, index)
        val source = extractTextOrLines(cellObj["source"])
        val execCount = if (cellType == CellType.CODE) {
            cellObj["execution_count"]?.let { elem ->
                if (elem is JsonNull) null else elem.jsonPrimitive.intOrNull
            }
        } else {
            null
        }

        val cellMetaObj = cellObj["metadata"] as? JsonObject
        val cellMetaJson = cellMetaObj?.let { jsonCodec.encodeToString(JsonObject.serializer(), it) }
        val unknownCell = buildJsonObject {
            cellObj.forEach { (k, v) ->
                if (k !in KNOWN_CELL_KEYS) put(k, v)
            }
        }
        val unknownCellJson = if (unknownCell.isEmpty()) {
            null
        } else {
            jsonCodec.encodeToString(JsonObject.serializer(), unknownCell)
        }

        val outputs = if (cellType == CellType.CODE) {
            val rawOutputs = cellObj["outputs"] as? JsonArray ?: JsonArray(emptyList())
            rawOutputs.mapIndexedNotNull { outIdx, outElem ->
                val outObj = outElem as? JsonObject ?: return@mapIndexedNotNull null
                decodeOutput(outObj = outObj, cellId = cellId, outIdx = outIdx, plotDir = plotDir)
            }
        } else {
            emptyList()
        }

        return NotebookCell(
            id = cellId,
            type = cellType,
            source = source,
            outputs = outputs,
            executionCount = execCount,
            isRunning = false,
            metadataJson = cellMetaJson,
            unknownFieldsJson = unknownCellJson
        )
    }

    private fun decodeOutput(
        outObj: JsonObject,
        cellId: String,
        outIdx: Int,
        plotDir: File
    ): CellOutput? {
        val outputType = outObj["output_type"]?.jsonPrimitive?.contentOrNull ?: return null
        return when (outputType) {
            "stream" -> {
                val name = outObj["name"]?.jsonPrimitive?.contentOrNull ?: "stdout"
                val text = extractTextOrLines(outObj["text"])
                CellOutput.StreamOutput(name = name, text = text)
            }
            "error" -> {
                val ename = outObj["ename"]?.jsonPrimitive?.contentOrNull ?: "Error"
                val evalue = outObj["evalue"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val tb = (outObj["traceback"] as? JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    .orEmpty()
                CellOutput.ErrorOutput(ename = ename, evalue = evalue, traceback = tb)
            }
            "display_data", "execute_result" -> {
                val dataObj = outObj["data"] as? JsonObject ?: return null
                val outMeta = outObj["metadata"] as? JsonObject
                val execCount = outObj["execution_count"]?.let { elem ->
                    if (elem is JsonNull) null else elem.jsonPrimitive.intOrNull
                }
                val isDisplay = outputType == "display_data"

                val pngElem = dataObj["image/png"]
                if (pngElem != null) {
                    val b64 = extractTextOrLines(pngElem).replace(Regex("""\s+"""), "")
                    val pngFile = writeBase64PngToCache(
                        base64 = b64,
                        plotDir = plotDir,
                        cellId = cellId,
                        outIdx = outIdx
                    )
                    if (pngFile != null) {
                        return CellOutput.ImageOutput(
                            imagePath = pngFile.absolutePath,
                            textPlain = extractTextOrLines(dataObj["text/plain"]),
                            executionCount = execCount
                        )
                    }
                }

                val midgardTable = outMeta?.get("midgard_table") as? JsonObject
                if (midgardTable != null) {
                    val cols = (midgardTable["columns"] as? JsonArray)
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                        .orEmpty()
                    val rows = (midgardTable["rows"] as? JsonArray)?.map { rowElem ->
                        (rowElem as? JsonArray)
                            ?.map { it.jsonPrimitive.contentOrNull.orEmpty() }
                            .orEmpty()
                    }.orEmpty()
                    val totalRows = midgardTable["total_rows"]?.jsonPrimitive?.intOrNull ?: rows.size
                    val totalCols = midgardTable["total_cols"]?.jsonPrimitive?.intOrNull ?: cols.size
                    val truncated = midgardTable["truncated"]?.jsonPrimitive?.contentOrNull == "true"
                    return CellOutput.TableOutput(
                        columns = cols,
                        rows = rows,
                        totalRows = totalRows,
                        totalCols = totalCols,
                        truncated = truncated,
                        textPlain = extractTextOrLines(dataObj["text/plain"]),
                        textHtml = dataObj["text/html"]?.let { extractTextOrLines(it) },
                        executionCount = execCount,
                        isDisplayData = isDisplay
                    )
                }

                val textPlain = extractTextOrLines(dataObj["text/plain"])
                val textHtml = dataObj["text/html"]?.let { extractTextOrLines(it) }
                if (textPlain.isEmpty() && textHtml.isNullOrEmpty()) {
                    null
                } else {
                    CellOutput.TextResultOutput(
                        textPlain = textPlain,
                        textHtml = textHtml,
                        executionCount = execCount,
                        isDisplayData = isDisplay
                    )
                }
            }
            else -> null
        }
    }

    private fun writeBase64PngToCache(
        base64: String,
        plotDir: File,
        cellId: String,
        outIdx: Int
    ): File? {
        if (base64.isEmpty()) return null
        return runCatching {
            val bytes = Base64.getDecoder().decode(base64)
            if (!plotDir.exists()) {
                plotDir.mkdirs()
            }
            val safeId = sanitizeCellId(cellId, outIdx)
            val file = File(plotDir, "${safeId}_ipynb_$outIdx.png")
            file.writeBytes(bytes)
            file
        }.onFailure { err ->
            SafeLogger.w(TAG, "Failed decoding image/png base64 output", err)
        }.getOrNull()
    }

    internal fun splitSourceToIpynbLines(source: String): List<String> {
        if (source.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var start = 0
        for (i in source.indices) {
            if (source[i] == '\n') {
                lines.add(source.substring(start, i + 1))
                start = i + 1
            }
        }
        if (start < source.length) {
            lines.add(source.substring(start))
        }
        return lines
    }

    private fun stringToLinesJsonArray(source: String): JsonArray {
        val lines = splitSourceToIpynbLines(source)
        return buildJsonArray {
            for (line in lines) {
                add(JsonPrimitive(line))
            }
        }
    }

    private fun extractTextOrLines(element: JsonElement?): String {
        if (element == null || element is JsonNull) return ""
        return when (element) {
            is JsonPrimitive -> element.contentOrNull.orEmpty()
            is JsonArray -> element.joinToString("") { item ->
                (item as? JsonPrimitive)?.contentOrNull.orEmpty()
            }
            else -> ""
        }
    }

    private fun parseJsonObjectOrNull(raw: String?): JsonObject? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            jsonCodec.parseToJsonElement(raw).jsonObject
        }.getOrNull()
    }

    private fun sanitizeCellId(raw: String?, fallbackIndex: Int): String {
        val candidate = raw?.trim().orEmpty()
        if (SAFE_CELL_ID_REGEX.matches(candidate)) {
            return candidate
        }
        val cleaned = candidate.replace(Regex("""[^A-Za-z0-9_-]"""), "_").take(64)
        return cleaned.ifEmpty { "cell_${fallbackIndex + 1}" }
    }
}
