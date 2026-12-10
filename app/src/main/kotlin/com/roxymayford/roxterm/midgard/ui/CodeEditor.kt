package com.roxymayford.roxterm.midgard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.RoxBorderSubtle
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary

/**
 * Logika murni untuk auto-indent Python (`:` + 4 spasi), penyisipan cuplikan, unindent, dan navigasi kursor.
 */
object CodeEditorLogic {

    private const val INDENT_UNIT = "    "

    /**
     * Menerapkan auto-indent ketika pengguna menekan Enter pada [TextFieldValue].
     * Mempertahankan indentasi baris sebelumnya dan menambah 4 spasi bila berakhir dengan `:`.
     */
    fun applyPythonAutoIndent(
        previous: TextFieldValue,
        incoming: TextFieldValue
    ): TextFieldValue {
        if (!previous.selection.collapsed || !incoming.selection.collapsed) {
            return incoming
        }
        val prevCursor = previous.selection.start
        val nextCursor = incoming.selection.start
        if (incoming.text.length != previous.text.length + 1 || nextCursor != prevCursor + 1) {
            return incoming
        }
        if (prevCursor < 0 || prevCursor >= incoming.text.length || incoming.text[prevCursor] != '\n') {
            return incoming
        }

        val lineStart = previous.text.lastIndexOf('\n', startIndex = (prevCursor - 1).coerceAtLeast(0))
            .let { idx -> if (idx < 0) 0 else idx + 1 }
        val prevLine = if (lineStart <= prevCursor) {
            previous.text.substring(lineStart, prevCursor)
        } else {
            ""
        }

        val baseIndent = buildString {
            for (ch in prevLine) {
                if (ch == ' ' || ch == '\t') append(ch) else break
            }
        }
        val extraIndent = if (prevLine.trimEnd().endsWith(":")) INDENT_UNIT else ""
        val indent = baseIndent + extraIndent
        if (indent.isEmpty()) {
            return incoming
        }

        val updatedText = incoming.text.substring(0, nextCursor) +
            indent +
            incoming.text.substring(nextCursor)
        return TextFieldValue(
            text = updatedText,
            selection = TextRange(nextCursor + indent.length)
        )
    }

    /**
     * Menyisipkan [snippet] pada posisi seleksi saat ini, menggeser kursor mundur [cursorOffsetFromEnd] karakter.
     */
    fun insertSnippetAtCursor(
        value: TextFieldValue,
        snippet: String,
        cursorOffsetFromEnd: Int = 0
    ): TextFieldValue {
        val start = value.selection.min.coerceIn(0, value.text.length)
        val end = value.selection.max.coerceIn(start, value.text.length)
        val newText = value.text.substring(0, start) + snippet + value.text.substring(end)
        val newCursor = (start + snippet.length - cursorOffsetFromEnd).coerceIn(0, newText.length)
        return TextFieldValue(
            text = newText,
            selection = TextRange(newCursor)
        )
    }

    /**
     * Menghapus hingga 4 spasi awalan (atau 1 tab) pada baris kursor aktif.
     */
    fun unindentCurrentLine(value: TextFieldValue): TextFieldValue {
        val cursor = value.selection.start.coerceIn(0, value.text.length)
        val lineStart = value.text.lastIndexOf('\n', startIndex = (cursor - 1).coerceAtLeast(0))
            .let { idx -> if (idx < 0) 0 else idx + 1 }
        if (lineStart >= value.text.length) return value

        var removeCount = 0
        if (value.text[lineStart] == '\t') {
            removeCount = 1
        } else {
            while (removeCount < 4 &&
                lineStart + removeCount < value.text.length &&
                value.text[lineStart + removeCount] == ' '
            ) {
                removeCount++
            }
        }
        if (removeCount == 0) return value

        val newText = value.text.removeRange(lineStart, lineStart + removeCount)
        val newCursor = (cursor - removeCount).coerceAtLeast(lineStart).coerceIn(0, newText.length)
        return TextFieldValue(text = newText, selection = TextRange(newCursor))
    }

    /**
     * Menggeser posisi kursor satu langkah ke kiri/kanan atau atas/bawah.
     */
    fun moveCursor(
        value: TextFieldValue,
        deltaCols: Int = 0,
        deltaLines: Int = 0
    ): TextFieldValue {
        val text = value.text
        val cur = value.selection.start.coerceIn(0, text.length)
        if (deltaCols != 0) {
            val target = (cur + deltaCols).coerceIn(0, text.length)
            return value.copy(selection = TextRange(target))
        }
        if (deltaLines != 0) {
            val lines = text.split('\n')
            var offset = 0
            var curLine = 0
            var curCol = 0
            for (i in lines.indices) {
                val len = lines[i].length
                if (cur <= offset + len) {
                    curLine = i
                    curCol = cur - offset
                    break
                }
                offset += len + 1
            }
            val targetLine = (curLine + deltaLines).coerceIn(0, lines.lastIndex)
            var targetStart = 0
            for (i in 0 until targetLine) {
                targetStart += lines[i].length + 1
            }
            val targetCol = curCol.coerceAtMost(lines[targetLine].length)
            val targetPos = (targetStart + targetCol).coerceIn(0, text.length)
            return value.copy(selection = TextRange(targetPos))
        }
        return value
    }
}

/**
 * Editor kode Python monospace dengan gutter nomor baris dan syntax highlighting.
 */
@Composable
fun CodeEditor(
    value: TextFieldValue,
    isSelected: Boolean,
    enabled: Boolean,
    onValueChange: (TextFieldValue) -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    ghostText: String = "",
    ghostOffset: Int = -1
) {
    val lineCount = remember(value.text) {
        value.text.count { it == '\n' } + 1
    }
    val showGhost = isSelected &&
        enabled &&
        ghostText.isNotEmpty() &&
        value.selection.collapsed &&
        ghostOffset == value.selection.start &&
        ghostOffset in 0..value.text.length
    val activeGhostText = if (showGhost) ghostText else ""
    val activeGhostOffset = if (showGhost) ghostOffset else -1
    val highlighter = remember(activeGhostText, activeGhostOffset) {
        PythonSyntaxVisualTransformation(
            ghostText = activeGhostText,
            ghostOffset = activeGhostOffset
        )
    }
    val borderColor = if (isSelected) GrowtopiaTealTrim else RoxBorderSubtle

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(Color(0xFF0E0E16))
            .border(1.dp, borderColor)
            .padding(vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .width(34.dp)
                .fillMaxHeight()
                .background(Color(0xFF141420))
                .padding(horizontal = 4.dp)
        ) {
            for (line in 1..lineCount) {
                Text(
                    text = line.toString(),
                    color = RoxTextSecondary.copy(alpha = 0.65f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 19.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
        ) {
            if (value.text.isEmpty()) {
                Text(
                    text = "# tulis kode Python...",
                    color = RoxTextSecondary.copy(alpha = 0.45f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            }
            BasicTextField(
                value = value,
                onValueChange = { incoming ->
                    val resolved = CodeEditorLogic.applyPythonAutoIndent(
                        previous = value,
                        incoming = incoming
                    )
                    onValueChange(resolved)
                },
                enabled = enabled,
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = RoxTextPrimary
                ),
                cursorBrush = SolidColor(GrowtopiaEmeraldOnline),
                visualTransformation = highlighter,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            onFocused()
                        }
                    }
            )
        }
    }
}
