package com.roxymayford.roxterm.midgard.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.roxymayford.roxterm.midgard.kernel.KernelAssistItem
import com.roxymayford.roxterm.midgard.kernel.KernelAssistResponse
import com.roxymayford.roxterm.midgard.kernel.KernelSignatureInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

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
}
