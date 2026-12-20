package com.roxymayford.roxterm.midgard.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.roxymayford.roxterm.midgard.kernel.KernelAssistItem
import com.roxymayford.roxterm.midgard.kernel.KernelAssistResponse
import com.roxymayford.roxterm.midgard.kernel.KernelSignatureInfo
import com.roxymayford.roxterm.midgard.notebook.DatasetColumnPreview
import com.roxymayford.roxterm.midgard.notebook.DatasetSchemaParser
import com.roxymayford.roxterm.midgard.notebook.FileDatasetRepository
import com.roxymayford.roxterm.midgard.notebook.LocalDatasetSchema
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PythonCodeAssistTest {

    @Test
    fun `from sklearn import suggests submodules and classes without call parentheses`() {
        val code1 = "from sklearn import "
        val res1 = PythonCodeAssistEngine.analyze(code1, code1.length)
        val labels1 = res1.suggestions.map { it.label }
        assertTrue("preprocessing" in labels1)
        assertTrue("model_selection" in labels1)
        assertTrue("metrics" in labels1)
        val pre = res1.suggestions.first { it.label == "preprocessing" }
        assertEquals("preprocessing", pre.insertText)
        assertEquals(0, pre.cursorBack)

        val code2 = "from sklearn.preprocessing import Stan"
        val res2 = PythonCodeAssistEngine.analyze(code2, code2.length)
        val scaler = res2.suggestions.first { it.label == "StandardScaler" }
        assertEquals("StandardScaler", scaler.insertText)
        assertEquals(0, scaler.cursorBack)

        val applied = PythonCodeAssistEngine.applySuggestion(
            TextFieldValue(code2, TextRange(code2.length)),
            scaler
        )
        assertEquals("from sklearn.preprocessing import StandardScaler", applied.text)
    }

    @Test
    fun `dot completion on sns suggests scatterplot with parens and places cursor inside`() {
        val code = "import seaborn as sns\nsns.scat"
        val res = PythonCodeAssistEngine.analyze(code, code.length)
        val scatter = res.suggestions.first { it.label == "scatterplot" }
        assertEquals("scatterplot()", scatter.insertText)
        assertEquals(1, scatter.cursorBack)

        val updated = PythonCodeAssistEngine.applySuggestion(
            TextFieldValue(code, TextRange(code.length)),
            scatter
        )
        assertEquals("import seaborn as sns\nsns.scatterplot()", updated.text)
        assertEquals(updated.text.length - 1, updated.selection.start)

        // Memastikan guide parameter langsung aktif begitu kursor berada di dalam ()
        val insideParens = PythonCodeAssistEngine.analyze(updated.text, updated.selection.start)
        assertNotNull(insideParens.signature)
        assertEquals("sns.scatterplot", insideParens.signature?.callableName)
    }

    @Test
    fun `signature tracks positional index keyword overrides and inserts parameter chips`() {
        val code = "sns.scatterplot(data=df, x='sepal_length', hue="
        val res = PythonCodeAssistEngine.analyze(code, code.length)
        val sig = res.signature
        assertNotNull(sig)
        assertEquals("hue", sig?.activeParamName)

        val code2 = "sns.scatterplot(data=df, "
        val res2 = PythonCodeAssistEngine.analyze(code2, code2.length)
        val sig2 = res2.signature
        assertNotNull(sig2)
        assertEquals("x", sig2?.activeParamName)

        val updated = PythonCodeAssistEngine.applyParameterChip(
            value = TextFieldValue(code2, TextRange(code2.length)),
            paramName = "hue",
            replaceStart = sig2?.replaceStart ?: code2.length,
            replaceEnd = sig2?.replaceEnd ?: code2.length
        )
        assertEquals("sns.scatterplot(data=df, hue=", updated.text)
    }

    @Test
    fun `mergeWithKernelResponse prioritizes live dataframe columns and kernel signature`() {
        val code = "sns.scatterplot(data=iris."
        val staticState = PythonCodeAssistEngine.analyze(code, code.length)
        val kernelResp = KernelAssistResponse(
            requestId = 4,
            replaceStart = code.length,
            replaceEnd = code.length,
            items = listOf(
                KernelAssistItem(
                    label = "petal_length",
                    insertText = "petal_length",
                    kind = "col",
                    detail = "kolom iris",
                    cursorBack = 0
                )
            ),
            signature = KernelSignatureInfo(
                callableName = "sns.scatterplot",
                signature = "(data=None, x=None, y=None, hue=None)",
                summary = "Live docstring.",
                parameters = listOf("data", "x", "y", "hue"),
                paramDefaults = mapOf("data" to "None", "hue" to "None"),
                activeIndex = 0,
                activeParamName = "data"
            )
        )

        val merged = PythonCodeAssistEngine.mergeWithKernelResponse(
            staticState = staticState,
            kernelResponse = kernelResp,
            code = code,
            cursor = code.length
        )
        assertEquals("kernel+static", merged.source)
        assertEquals("petal_length", merged.suggestions.first().label)
        assertEquals("col", merged.suggestions.first().kind)
        assertEquals("Live docstring.", merged.signature?.summary)
        assertTrue(merged.signature?.parameters?.any { it.name == "data" && it.isActive } == true)
    }

    @Test
    fun `read_csv and read_excel foreshadow local files without duplicating closing quote`() {
        val schemas = listOf(
            LocalDatasetSchema(
                fileName = "iris.csv",
                columns = listOf(
                    DatasetColumnPreview("sepal_length", listOf("5.1", "4.9")),
                    DatasetColumnPreview("species", listOf("setosa"))
                )
            ),
            LocalDatasetSchema(
                fileName = "penjualan.xlsx",
                columns = listOf(
                    DatasetColumnPreview("Produk", listOf("Kopi", "Teh")),
                    DatasetColumnPreview("Total_Harga", listOf("45000", "50000"))
                )
            )
        )

        val csvEmpty = "pd.read_csv("
        val resCsvEmpty = PythonCodeAssistEngine.analyze(csvEmpty, csvEmpty.length, datasetSchemas = schemas)
        assertEquals("iris.csv", resCsvEmpty.suggestions.first().label)
        assertEquals("'iris.csv'", resCsvEmpty.suggestions.first().insertText)
        assertEquals("'iris.csv'", resCsvEmpty.ghostText)

        // Simulasi tombol quote Midgard (`''`) sehingga closing quote sudah ada di kanan kursor
        val csvQuoted = "pd.read_csv('ir')"
        val csvCursor = "pd.read_csv('ir".length
        val resCsvQuoted = PythonCodeAssistEngine.analyze(csvQuoted, csvCursor, datasetSchemas = schemas)
        val topCsv = resCsvQuoted.suggestions.first()
        assertEquals("iris.csv", topCsv.label)
        assertEquals("iris.csv", topCsv.insertText)
        assertEquals("is.csv", resCsvQuoted.ghostText)
        val appliedCsv = PythonCodeAssistEngine.applySuggestion(
            TextFieldValue(csvQuoted, TextRange(csvCursor)),
            topCsv
        )
        assertEquals("pd.read_csv('iris.csv')", appliedCsv.text)
        assertEquals("pd.read_csv('iris.csv'".length, appliedCsv.selection.start)

        val excelQuoted = "pd.read_excel(\"pen"
        val resExcel = PythonCodeAssistEngine.analyze(excelQuoted, excelQuoted.length, datasetSchemas = schemas)
        assertEquals("pd.read_excel", resExcel.signature?.callableName)
        val topExcel = resExcel.suggestions.first()
        assertEquals("penjualan.xlsx", topExcel.label)
        assertEquals("penjualan.xlsx\"", topExcel.insertText)
        assertEquals("jualan.xlsx\"", resExcel.ghostText)
    }

    @Test
    fun `dataframe columns are foreshadowed in bracket access, kwargs, usecols, and dot access`() {
        val schemas = listOf(
            LocalDatasetSchema(
                fileName = "penjualan.xlsx",
                columns = listOf(
                    DatasetColumnPreview("Tanggal", listOf("2026-01-01", "2026-01-02")),
                    DatasetColumnPreview("Produk", listOf("Kopi", "Teh")),
                    DatasetColumnPreview("Total Harga", listOf("45000", "50000")),
                    DatasetColumnPreview("Qty", listOf("3", "5"))
                )
            ),
            LocalDatasetSchema(
                fileName = "iris.csv",
                columns = listOf(
                    DatasetColumnPreview("sepal_length", listOf("5.1", "4.9")),
                    DatasetColumnPreview("species", listOf("setosa"))
                )
            )
        )

        val prevCell = listOf("sales = pd.read_excel('penjualan.xlsx')")
        val bracketCode = "sales['Pr']"
        val bracketCursor = "sales['Pr".length
        val resBracket = PythonCodeAssistEngine.analyze(
            code = bracketCode,
            cursor = bracketCursor,
            notebookCellsCode = prevCell,
            datasetSchemas = schemas
        )
        val colTop = resBracket.suggestions.first()
        assertEquals("Produk", colTop.label)
        assertEquals("col", colTop.kind)
        assertTrue(colTop.detail.contains("Kopi"))
        assertEquals("oduk", resBracket.ghostText)

        // Menguji multi-kolom & usecols langsung dari argumen nama file read_csv
        val usecolsCode = "pd.read_csv('iris.csv', usecols=['sep"
        val resUsecols = PythonCodeAssistEngine.analyze(
            code = usecolsCode,
            cursor = usecolsCode.length,
            datasetSchemas = schemas
        )
        assertEquals("sepal_length", resUsecols.suggestions.first().label)
        assertEquals("al_length'", resUsecols.ghostText)

        // Menguji parameter seaborn & groupby
        val snsCode = "sns.scatterplot(data=sales, x='Ta"
        val resSns = PythonCodeAssistEngine.analyze(
            code = snsCode,
            cursor = snsCode.length,
            notebookCellsCode = prevCell,
            datasetSchemas = schemas
        )
        assertEquals("Tanggal", resSns.suggestions.first().label)
        assertEquals("sns.scatterplot", resSns.signature?.callableName)

        // Menguji akses dot memfilter kolom ber-spasi namun tetap menampilkan identifier valid
        val dotCode = "sales."
        val resDot = PythonCodeAssistEngine.analyze(
            code = dotCode,
            cursor = dotCode.length,
            notebookCellsCode = prevCell,
            datasetSchemas = schemas
        )
        val dotColLabels = resDot.suggestions.filter { it.kind == "col" }.map { it.label }
        assertTrue("Produk" in dotColLabels)
        assertTrue("Qty" in dotColLabels)
        assertTrue("Total Harga" !in dotColLabels)
    }

    @Test
    fun `dataset schema parser extracts csv and xlsx column names with sample previews`() {
        val csvInput = ("\uFEFFProduk;Harga;Stok\n\"Kopi, Arabika\";25000;10\nTeh;15000;20\n")
            .toByteArray(StandardCharsets.UTF_8)
        val parsedCsv = DatasetSchemaParser.parseCsvSchema("stok.csv", ByteArrayInputStream(csvInput))
        assertEquals(listOf("Produk", "Harga", "Stok"), parsedCsv.columns.map { it.name })
        assertEquals(listOf("Kopi, Arabika", "Teh"), parsedCsv.columns[0].sampleValues)
        assertEquals(listOf("25000", "15000"), parsedCsv.columns[1].sampleValues)

        val xlsxBytes = buildMinimalXlsx(
            sharedStrings = listOf("Tanggal", "Wilayah", "Omzet", "Jakarta", "Bandung"),
            sheetRowsXml = """
                <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1" t="s"><v>2</v></c><c r="D1" t="inlineStr"><is><t>Catatan</t></is></c></row>
                <row r="2"><c r="A2"><v>20260101</v></c><c r="B2" t="s"><v>3</v></c><c r="C2"><v>120000</v></c><c r="D2" t="inlineStr"><is><t>Promo</t></is></c></row>
                <row r="3"><c r="A3"><v>20260102</v></c><c r="B3" t="s"><v>4</v></c><c r="C3"><v>95000</v></c></row>
            """.trimIndent()
        )
        val parsedXlsx = DatasetSchemaParser.parseXlsxSchema("laporan.xlsx", ByteArrayInputStream(xlsxBytes))
        assertEquals(listOf("Tanggal", "Wilayah", "Omzet", "Catatan"), parsedXlsx.columns.map { it.name })
        assertEquals(listOf("Jakarta", "Bandung"), parsedXlsx.columns[1].sampleValues)
        assertEquals(listOf("120000", "95000"), parsedXlsx.columns[2].sampleValues)
        assertEquals(listOf("Promo"), parsedXlsx.columns[3].sampleValues)

        assertEquals("laporan.xlsx", FileDatasetRepository.sanitizeDatasetFileName("/sdcard/Download/laporan.xlsx"))
        assertEquals("arsip.xls", FileDatasetRepository.sanitizeDatasetFileName("arsip.xls"))
    }

    private fun buildMinimalXlsx(sharedStrings: List<String>, sheetRowsXml: String): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            val ssBody = sharedStrings.joinToString("") { "<si><t>$it</t></si>" }
            zip.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            zip.write(
                """<?xml version="1.0" encoding="UTF-8"?><sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">$ssBody</sst>"""
                    .toByteArray(StandardCharsets.UTF_8)
            )
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zip.write(
                """<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$sheetRowsXml</sheetData></worksheet>"""
                    .toByteArray(StandardCharsets.UTF_8)
            )
            zip.closeEntry()
        }
        return baos.toByteArray()
    }
}
