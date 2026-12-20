package com.roxymayford.roxterm.midgard.notebook

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Ekstraktor ringan nama kolom dan contoh nilai awal dari berkas `.csv` dan `.xlsx` lokal
 * tanpa bergantung pada runtime Python maupun pustaka pihak ketiga eksternal.
 */
object DatasetSchemaParser {

    private const val MAX_CSV_HEADER_BYTES = 64 * 1024
    private const val MAX_XLSX_ENTRY_BYTES = 2 * 1024 * 1024
    private const val MAX_SAMPLE_CHARS = 18
    private const val MAX_SAMPLES_PER_COL = 2

    fun parseFile(
        file: File,
        maxSampleRows: Int = 3
    ): LocalDatasetSchema {
        if (!file.isFile || file.length() <= 0L) {
            return LocalDatasetSchema(fileName = file.name)
        }
        val lower = file.name.lowercase()
        return when {
            lower.endsWith(".csv") -> file.inputStream().use {
                parseCsvSchema(fileName = file.name, input = it, maxSampleRows = maxSampleRows)
            }
            lower.endsWith(".xlsx") -> file.inputStream().use {
                parseXlsxSchema(fileName = file.name, input = it, maxSampleRows = maxSampleRows)
            }
            else -> LocalDatasetSchema(fileName = file.name)
        }
    }

    fun parseCsvSchema(
        fileName: String,
        input: InputStream,
        maxSampleRows: Int = 3
    ): LocalDatasetSchema {
        val rawBytes = readBoundedBytes(input, MAX_CSV_HEADER_BYTES)
        if (rawBytes.isEmpty()) {
            return LocalDatasetSchema(fileName = fileName)
        }
        val text = rawBytes
            .toString(StandardCharsets.UTF_8)
            .removePrefix("\uFEFF")
        val delimiter = detectCsvDelimiter(text)
        val rows = parseCsvRows(text = text, delimiter = delimiter, maxRows = 1 + maxSampleRows)
        return buildSchemaFromRows(fileName = fileName, rows = rows)
    }

    fun parseXlsxSchema(
        fileName: String,
        input: InputStream,
        maxSampleRows: Int = 3
    ): LocalDatasetSchema {
        var sharedStringsBytes: ByteArray? = null
        var preferredSheetName: String? = null
        var preferredSheetBytes: ByteArray? = null

        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val normalized = entry.name.trimStart('/').lowercase()
                when {
                    normalized == "xl/sharedstrings.xml" -> {
                        sharedStringsBytes = readBoundedBytes(zip, MAX_XLSX_ENTRY_BYTES)
                    }
                    normalized.startsWith("xl/worksheets/sheet") && normalized.endsWith(".xml") -> {
                        if (shouldReplaceSelectedSheet(preferredSheetName, normalized)) {
                            preferredSheetName = normalized
                            preferredSheetBytes = readBoundedBytes(zip, MAX_XLSX_ENTRY_BYTES)
                        }
                    }
                }
            }
        }

        val sheetBytes = preferredSheetBytes ?: return LocalDatasetSchema(fileName = fileName)
        val sharedStrings = sharedStringsBytes?.let(::parseSharedStringsXml).orEmpty()
        val rows = parseWorksheetRowsXml(
            sheetBytes = sheetBytes,
            sharedStrings = sharedStrings,
            maxRows = 1 + maxSampleRows
        )
        return buildSchemaFromRows(fileName = fileName, rows = rows)
    }

    private fun shouldReplaceSelectedSheet(currentName: String?, candidateName: String): Boolean {
        if (currentName == null) return true
        if (candidateName == "xl/worksheets/sheet1.xml") return true
        if (currentName == "xl/worksheets/sheet1.xml") return false
        return candidateName < currentName
    }

    private fun buildSchemaFromRows(
        fileName: String,
        rows: List<List<String>>
    ): LocalDatasetSchema {
        if (rows.isEmpty()) {
            return LocalDatasetSchema(fileName = fileName)
        }
        val header = rows.first()
        val sampleRows = rows.drop(1)
        val seenNames = HashSet<String>()
        val previews = mutableListOf<DatasetColumnPreview>()

        header.forEachIndexed { colIndex, rawName ->
            val colName = rawName.trim()
            if (colName.isEmpty() || !seenNames.add(colName)) {
                return@forEachIndexed
            }
            val samples = linkedSetOf<String>()
            for (row in sampleRows) {
                if (colIndex >= row.size) continue
                val value = formatSampleValue(row[colIndex])
                if (value.isNotEmpty()) {
                    samples.add(value)
                    if (samples.size >= MAX_SAMPLES_PER_COL) break
                }
            }
            previews.add(DatasetColumnPreview(name = colName, sampleValues = samples.toList()))
        }

        return LocalDatasetSchema(fileName = fileName, columns = previews)
    }

    private fun formatSampleValue(raw: String): String {
        val collapsed = raw.trim().replace(Regex("""\s+"""), " ")
        if (collapsed.isEmpty()) return ""
        return if (collapsed.length > MAX_SAMPLE_CHARS) {
            collapsed.take(MAX_SAMPLE_CHARS - 3) + "..."
        } else {
            collapsed
        }
    }

    private fun detectCsvDelimiter(text: String): Char {
        var inQuotes = false
        var commaCount = 0
        var semicolonCount = 0
        var tabCount = 0
        var idx = 0
        while (idx < text.length) {
            val ch = text[idx]
            if (ch == '"') {
                if (inQuotes && idx + 1 < text.length && text[idx + 1] == '"') {
                    idx += 2
                    continue
                }
                inQuotes = !inQuotes
            } else if (!inQuotes) {
                when (ch) {
                    ',' -> commaCount++
                    ';' -> semicolonCount++
                    '\t' -> tabCount++
                    '\n', '\r' -> break
                }
            }
            idx++
        }
        return when {
            tabCount > commaCount && tabCount >= semicolonCount -> '\t'
            semicolonCount > commaCount -> ';'
            else -> ','
        }
    }

    private fun parseCsvRows(
        text: String,
        delimiter: Char,
        maxRows: Int
    ): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var idx = 0

        while (idx < text.length && rows.size < maxRows) {
            val ch = text[idx]
            if (inQuotes) {
                if (ch == '"') {
                    if (idx + 1 < text.length && text[idx + 1] == '"') {
                        field.append('"')
                        idx += 2
                        continue
                    }
                    inQuotes = false
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    delimiter -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\r', '\n' -> {
                        if (ch == '\r' && idx + 1 < text.length && text[idx + 1] == '\n') {
                            idx++
                        }
                        currentRow.add(field.toString())
                        field.setLength(0)
                        if (currentRow.any { it.isNotBlank() }) {
                            rows.add(currentRow)
                        }
                        currentRow = mutableListOf()
                    }
                    else -> field.append(ch)
                }
            }
            idx++
        }

        if (rows.size < maxRows && (field.isNotEmpty() || currentRow.isNotEmpty())) {
            currentRow.add(field.toString())
            if (currentRow.any { it.isNotBlank() }) {
                rows.add(currentRow)
            }
        }
        return rows
    }

    private fun parseSharedStringsXml(bytes: ByteArray): List<String> {
        val strings = mutableListOf<String>()
        val parser = createSafeSaxParser()
        val handler = object : DefaultHandler() {
            private var insideSi = false
            private var insideText = false
            private val currentSi = StringBuilder()

            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes?
            ) {
                val tag = normalizeTag(localName, qName)
                when (tag) {
                    "si" -> {
                        insideSi = true
                        currentSi.setLength(0)
                    }
                    "t" -> if (insideSi) {
                        insideText = true
                    }
                }
            }

            override fun characters(ch: CharArray?, start: Int, length: Int) {
                if (ch != null && insideSi && insideText && length > 0) {
                    currentSi.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = normalizeTag(localName, qName)
                when (tag) {
                    "t" -> insideText = false
                    "si" -> {
                        if (insideSi) {
                            strings.add(currentSi.toString())
                            insideSi = false
                        }
                    }
                }
            }
        }
        parser.parse(ByteArrayInputStream(bytes), handler)
        return strings
    }

    private fun parseWorksheetRowsXml(
        sheetBytes: ByteArray,
        sharedStrings: List<String>,
        maxRows: Int
    ): List<List<String>> {
        val parsedRows = mutableListOf<List<String>>()
        val parser = createSafeSaxParser()
        val handler = object : DefaultHandler() {
            private var currentRowCells: MutableMap<Int, String>? = null
            private var inRow = false
            private var inCell = false
            private var captureValue = false
            private var currentColIdx = 0
            private var nextSeqCol = 0
            private var currentCellType = ""
            private val cellBuf = StringBuilder()

            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes?
            ) {
                val tag = normalizeTag(localName, qName)
                when (tag) {
                    "row" -> {
                        if (parsedRows.size < maxRows) {
                            inRow = true
                            currentRowCells = sortedMapOf()
                            nextSeqCol = 0
                        }
                    }
                    "c" -> if (inRow) {
                        inCell = true
                        currentCellType = attributes?.getValue("t").orEmpty()
                        val ref = attributes?.getValue("r")
                        val colFromRef = ref?.let(::parseCellRefColumnIndex) ?: -1
                        currentColIdx = if (colFromRef >= 0) colFromRef else nextSeqCol
                        nextSeqCol = currentColIdx + 1
                        cellBuf.setLength(0)
                    }
                    "v", "t" -> if (inCell) {
                        captureValue = true
                        cellBuf.setLength(0)
                    }
                }
            }

            override fun characters(ch: CharArray?, start: Int, length: Int) {
                if (ch != null && inCell && captureValue && length > 0) {
                    cellBuf.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = normalizeTag(localName, qName)
                when (tag) {
                    "v", "t" -> {
                        if (inCell && captureValue) {
                            val resolved = resolveXlsxCellValue(
                                rawValue = cellBuf.toString(),
                                cellType = currentCellType,
                                sharedStrings = sharedStrings
                            )
                            if (resolved.isNotEmpty()) {
                                currentRowCells?.put(currentColIdx, resolved)
                            }
                            captureValue = false
                        }
                    }
                    "c" -> {
                        inCell = false
                        captureValue = false
                    }
                    "row" -> {
                        val cells = currentRowCells
                        if (inRow && cells != null && cells.isNotEmpty()) {
                            val maxCol = cells.keys.lastOrNull() ?: -1
                            if (maxCol in 0..256) {
                                val rowList = MutableList(maxCol + 1) { "" }
                                for ((idx, textVal) in cells) {
                                    rowList[idx] = textVal
                                }
                                if (rowList.any { it.isNotBlank() }) {
                                    parsedRows.add(rowList)
                                }
                            }
                        }
                        inRow = false
                        currentRowCells = null
                    }
                }
            }
        }
        parser.parse(ByteArrayInputStream(sheetBytes), handler)
        return parsedRows
    }

    private fun resolveXlsxCellValue(
        rawValue: String,
        cellType: String,
        sharedStrings: List<String>
    ): String {
        return when (cellType) {
            "s" -> {
                val idx = rawValue.trim().toIntOrNull()
                if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
            }
            "b" -> if (rawValue.trim() == "1") "TRUE" else "FALSE"
            else -> rawValue
        }
    }

    private fun parseCellRefColumnIndex(cellRef: String): Int {
        var col = 0
        var seenLetter = false
        for (ch in cellRef) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
                seenLetter = true
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
                seenLetter = true
            } else if (seenLetter) {
                break
            }
        }
        return if (seenLetter) col - 1 else -1
    }

    private fun normalizeTag(localName: String?, qName: String?): String {
        val raw = if (!localName.isNullOrEmpty()) localName else qName.orEmpty()
        return raw.substringAfterLast(':')
    }

    private fun createSafeSaxParser() = SAXParserFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    }.newSAXParser()

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var remaining = maxBytes
        while (remaining > 0) {
            val toRead = buf.size.coerceAtMost(remaining)
            val read = input.read(buf, 0, toRead)
            if (read < 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }
}
