package com.roxymayford.roxterm.midgard.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CodeEditorLogicTest {

    @Test
    fun `applyPythonAutoIndent preserves indent and adds 4 spaces after colon`() {
        val before = TextFieldValue("  if x > 0:", TextRange(11))
        val afterEnter = TextFieldValue("  if x > 0:\n", TextRange(12))

        val result = CodeEditorLogic.applyPythonAutoIndent(before, afterEnter)
        assertEquals("  if x > 0:\n      ", result.text)
        assertEquals(TextRange(18), result.selection)
    }

    @Test
    fun `applyPythonAutoIndent keeps existing indent without colon`() {
        val before = TextFieldValue("    x = 1", TextRange(9))
        val afterEnter = TextFieldValue("    x = 1\n", TextRange(10))

        val result = CodeEditorLogic.applyPythonAutoIndent(before, afterEnter)
        assertEquals("    x = 1\n    ", result.text)
        assertEquals(TextRange(14), result.selection)
    }

    @Test
    fun `insertSnippetAtCursor places cursor inside paired delimiters and unindent removes spaces`() {
        val start = TextFieldValue("print", TextRange(5))
        val withParens = CodeEditorLogic.insertSnippetAtCursor(start, "()", cursorOffsetFromEnd = 1)
        assertEquals("print()", withParens.text)
        assertEquals(TextRange(6), withParens.selection)

        val indented = TextFieldValue("      return x", TextRange(14))
        val unindented = CodeEditorLogic.unindentCurrentLine(indented)
        assertEquals("  return x", unindented.text)
        assertEquals(TextRange(10), unindented.selection)
    }

    @Test
    fun `moveCursor navigates left right up and down`() {
        val val0 = TextFieldValue("abc\ndefg", TextRange(5)) // line 1 col 1 ('e')
        val up = CodeEditorLogic.moveCursor(val0, deltaLines = -1)
        assertEquals(TextRange(1), up.selection)
        val down = CodeEditorLogic.moveCursor(up, deltaLines = 1)
        assertEquals(TextRange(5), down.selection)
        val left = CodeEditorLogic.moveCursor(down, deltaCols = -1)
        assertEquals(TextRange(4), left.selection)
    }

    @Test
    fun `PythonHighlighterLogic distinguishes comments strings keywords builtins and numbers`() {
        val code = """
            @jit
            def calc(n):
                # keyword 'if' inside comment ignored
                s = "for 123"
                return len(range(n)) + 42
        """.trimIndent()

        val tokens = PythonHighlighterLogic.tokenize(code)
        assertTrue(tokens.any { it.kind == PythonTokenKind.DECORATOR && code.substring(it.start, it.endExclusive) == "@jit" })
        assertTrue(tokens.any { it.kind == PythonTokenKind.KEYWORD && code.substring(it.start, it.endExclusive) == "def" })
        assertTrue(tokens.any { it.kind == PythonTokenKind.COMMENT && code.substring(it.start, it.endExclusive).contains("# keyword") })
        assertTrue(tokens.any { it.kind == PythonTokenKind.STRING && code.substring(it.start, it.endExclusive) == "\"for 123\"" })
        assertTrue(tokens.any { it.kind == PythonTokenKind.BUILTIN && code.substring(it.start, it.endExclusive) == "len" })
        assertTrue(tokens.any { it.kind == PythonTokenKind.NUMBER && code.substring(it.start, it.endExclusive) == "42" })
    }

    @Test
    fun `PythonSyntaxVisualTransformation renders ghost text and preserves monotonic OffsetMapping`() {
        val raw = "df['sep']"
        val ghostText = "al_length"
        val ghostOffset = 7
        val transformed = PythonSyntaxVisualTransformation(
            ghostText = ghostText,
            ghostOffset = ghostOffset
        ).filter(AnnotatedString(raw))

        assertEquals("df['sepal_length']", transformed.text.text)

        var prevTransformed = -1
        for (i in 0..raw.length) {
            val mapped = transformed.offsetMapping.originalToTransformed(i)
            assertTrue(mapped in 0..transformed.text.length)
            assertTrue(mapped >= prevTransformed)
            prevTransformed = mapped
        }
        assertEquals(ghostOffset, transformed.offsetMapping.originalToTransformed(ghostOffset))

        var prevOriginal = -1
        for (j in 0..transformed.text.length) {
            val orig = transformed.offsetMapping.transformedToOriginal(j)
            assertTrue(orig in 0..raw.length)
            assertTrue(orig >= prevOriginal)
            prevOriginal = orig
        }
        assertEquals(ghostOffset, transformed.offsetMapping.transformedToOriginal(ghostOffset + ghostText.length))
    }
}
