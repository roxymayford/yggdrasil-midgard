package com.roxymayford.roxterm.midgard.kernel

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KernelProtocolTest {

    @Test
    fun `encode and decode probe payload round-trips all 6 core packages`() {
        val original = MidgardRuntimeProbe(
            pythonVersion = "3.10.22",
            pythonImplementation = "CPython",
            machine = "aarch64",
            packages = linkedMapOf(
                "numpy" to "1.23.3",
                "pandas" to "2.1.3",
                "scipy" to "1.8.1",
                "scikit-learn" to "1.3.2",
                "matplotlib" to "3.6.0",
                "seaborn" to "0.13.2"
            ),
            ok = true,
            errorMessage = null
        )

        val encoded = KernelProtocol.encodeProbePayload(original)
        val decoded = KernelProtocol.decodeProbePayload(encoded)

        assertEquals(original, decoded)
        assertTrue(encoded.contains("\"python_version\""))
        assertTrue(encoded.contains("\"3.10.22\""))
    }

    @Test
    fun `decodeProbePayload parses Python snake_case error payload`() {
        val rawPythonJson = """
            {
              "python_version": "3.10.22",
              "python_implementation": "CPython",
              "machine": "aarch64",
              "packages": {
                "numpy": "1.23.3",
                "scipy": "ERROR"
              },
              "ok": false,
              "error_message": "scipy: ImportError",
              "extra_future_field": 42
            }
        """.trimIndent()

        val decoded = KernelProtocol.decodeProbePayload(rawPythonJson)
        assertEquals("3.10.22", decoded?.pythonVersion)
        assertEquals("CPython", decoded?.pythonImplementation)
        assertEquals("aarch64", decoded?.machine)
        assertEquals("ERROR", decoded?.packages?.get("scipy"))
        assertFalse(decoded?.ok ?: true)
        assertEquals("scipy: ImportError", decoded?.errorMessage)
    }

    @Test
    fun `decodeProbePayload returns null for null, blank, or malformed JSON`() {
        assertNull(KernelProtocol.decodeProbePayload(null))
        assertNull(KernelProtocol.decodeProbePayload("   "))
        assertNull(KernelProtocol.decodeProbePayload("{not-valid-json"))
    }

    @Test
    fun `decodeExecuteResponse parses DataFrame table result and plots`() {
        val rawResponse = """
            {
              "cell_id": "cell_1",
              "execution_count": 3,
              "ok": true,
              "result": {
                "kind": "table",
                "columns": ["species", "sepal_length"],
                "rows": [["setosa", "5.1"], ["versicolor", "7.0"]],
                "total_rows": 150,
                "total_cols": 5,
                "truncated": true,
                "text_plain": "DataFrame(150, 5)",
                "text_html": "<table>...</table>"
              },
              "displays": [],
              "plots": ["/cache/midgard/plots/cell_1_3_0.png"],
              "error": null,
              "truncated": false
            }
        """.trimIndent()

        val decoded = KernelProtocol.decodeExecuteResponse(rawResponse)
        assertEquals("cell_1", decoded?.cellId)
        assertEquals(3, decoded?.executionCount)
        assertTrue(decoded?.ok == true)
        assertEquals("table", decoded?.result?.kind)
        assertEquals(listOf("species", "sepal_length"), decoded?.result?.columns)
        assertEquals(150, decoded?.result?.totalRows)
        assertTrue(decoded?.result?.truncated == true)
        assertEquals(listOf("/cache/midgard/plots/cell_1_3_0.png"), decoded?.plots)
    }

    @Test
    fun `decodeExecuteResponse and decodeRichPayload handle errors and invalid JSON`() {
        val rawError = """
            {
              "cell_id": "cell_2",
              "execution_count": 4,
              "ok": false,
              "result": null,
              "displays": [],
              "plots": [],
              "error": {
                "ename": "ZeroDivisionError",
                "evalue": "division by zero",
                "traceback": ["  File \"<cell:cell_2>\", line 1", "ZeroDivisionError: division by zero"]
              },
              "truncated": true
            }
        """.trimIndent()

        val decoded = KernelProtocol.decodeExecuteResponse(rawError)
        assertFalse(decoded?.ok ?: true)
        assertEquals("ZeroDivisionError", decoded?.error?.ename)
        assertEquals(2, decoded?.error?.traceback?.size)
        assertTrue(decoded?.truncated == true)

        assertNull(KernelProtocol.decodeExecuteResponse("{bad"))
        assertNull(KernelProtocol.decodeRichPayload(""))
    }

    @Test
    fun `encode and decode assist response preserve signature and suggestions`() {
        val original = KernelAssistResponse(
            requestId = 19,
            replaceStart = 20,
            replaceEnd = 24,
            items = listOf(
                KernelAssistItem(
                    label = "scatterplot",
                    insertText = "scatterplot()",
                    kind = "fn",
                    detail = "Draw a scatter plot",
                    cursorBack = 1
                )
            ),
            signature = KernelSignatureInfo(
                callableName = "sns.scatterplot",
                signature = "(data=None, x=None, y=None, hue=None)",
                summary = "Scatter plot.",
                parameters = listOf("data", "x", "y", "hue"),
                paramDefaults = mapOf("data" to "None", "hue" to "None"),
                activeIndex = 3,
                activeParamName = "hue"
            )
        )

        val encoded = KernelProtocol.encodeAssistResponse(original)
        val decoded = KernelProtocol.decodeAssistResponse(encoded)

        assertEquals(original, decoded)
        assertNull(KernelProtocol.decodeAssistResponse(null))
        assertNull(KernelProtocol.decodeAssistResponse("{bad-assist"))
    }
}
