package com.roxymayford.roxterm.midgard.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.midgard.notebook.model.CellType
import com.roxymayford.roxterm.midgard.notebook.model.NotebookCell
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldDeep
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.RoxBorderSubtle
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxSurface
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary

/**
 * Kartu satu sel notebook (Code atau Markdown) pada tampilan hybrid Midgard.
 */
@Composable
fun CellItem(
    cell: NotebookCell,
    editorValue: TextFieldValue,
    isSelected: Boolean,
    isQueued: Boolean,
    isEditingMarkdown: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onSelectCell: () -> Unit,
    onCodeValueChange: (TextFieldValue) -> Unit,
    onMarkdownSourceChange: (String) -> Unit,
    onToggleMarkdownEdit: () -> Unit,
    onRunCell: () -> Unit,
    onStopCell: () -> Unit,
    onAddCodeBelow: () -> Unit,
    onAddMarkdownBelow: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleType: () -> Unit,
    onClearOutput: () -> Unit,
    onDeleteCell: () -> Unit,
    modifier: Modifier = Modifier,
    ghostText: String = "",
    ghostOffset: Int = -1
) {
    val borderColor = when {
        cell.isRunning -> RoxStatusApproval
        isSelected -> GrowtopiaTealTrim
        else -> RoxBorderSubtle
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(RoxSurface)
            .border(1.dp, borderColor)
            .clickable { onSelectCell() }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CellHeaderBar(
            cell = cell,
            isQueued = isQueued,
            isEditingMarkdown = isEditingMarkdown,
            canMoveUp = canMoveUp,
            canMoveDown = canMoveDown,
            onToggleMarkdownEdit = onToggleMarkdownEdit,
            onRunCell = onRunCell,
            onStopCell = onStopCell,
            onAddCodeBelow = onAddCodeBelow,
            onAddMarkdownBelow = onAddMarkdownBelow,
            onMoveUp = onMoveUp,
            onMoveDown = onMoveDown,
            onToggleType = onToggleType,
            onClearOutput = onClearOutput,
            onDeleteCell = onDeleteCell
        )

        if (cell.type == CellType.CODE) {
            CodeEditor(
                value = editorValue,
                isSelected = isSelected,
                enabled = !cell.isRunning,
                onValueChange = onCodeValueChange,
                onFocused = onSelectCell,
                ghostText = ghostText,
                ghostOffset = ghostOffset
            )
            CellOutputList(outputs = cell.outputs)
        } else {
            if (isEditingMarkdown) {
                BasicTextField(
                    value = cell.source,
                    onValueChange = onMarkdownSourceChange,
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = RoxTextPrimary
                    ),
                    cursorBrush = SolidColor(GrowtopiaGoldBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF10101A))
                        .border(1.dp, GrowtopiaGoldBorder.copy(alpha = 0.5f))
                        .padding(10.dp)
                        .onFocusChanged { if (it.isFocused) onSelectCell() }
                )
            } else {
                MarkdownView(
                    markdown = cell.source,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelectCell()
                            onToggleMarkdownEdit()
                        }
                        .padding(vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun CellHeaderBar(
    cell: NotebookCell,
    isQueued: Boolean,
    isEditingMarkdown: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggleMarkdownEdit: () -> Unit,
    onRunCell: () -> Unit,
    onStopCell: () -> Unit,
    onAddCodeBelow: () -> Unit,
    onAddMarkdownBelow: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleType: () -> Unit,
    onClearOutput: () -> Unit,
    onDeleteCell: () -> Unit
) {
    val badgeText = when {
        cell.type == CellType.MARKDOWN -> "MD"
        cell.isRunning -> "In [*]"
        isQueued -> "In […]"
        cell.executionCount != null -> "In [${cell.executionCount}]"
        else -> "In [ ]"
    }
    val badgeColor = when {
        cell.isRunning -> RoxStatusApproval
        cell.type == CellType.MARKDOWN -> GrowtopiaGoldBorder
        else -> GrowtopiaTealTrim
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = badgeText,
            color = badgeColor,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )

        if (cell.type == CellType.CODE) {
            CellActionChip(
                label = if (cell.isRunning) "■ STOP" else "▶ RUN",
                accessibility = if (cell.isRunning) "Hentikan sel" else "Jalankan sel Python",
                background = if (cell.isRunning) GrowtopiaCrimsonDark else GrowtopiaEmeraldDeep,
                border = if (cell.isRunning) RoxStatusError else GrowtopiaEmeraldOnline,
                onClick = if (cell.isRunning) onStopCell else onRunCell
            )
        } else {
            CellActionChip(
                label = if (isEditingMarkdown) "PREVIEW" else "EDIT MD",
                accessibility = if (isEditingMarkdown) "Pratinjau markdown" else "Edit markdown",
                background = GrowtopiaTealDark,
                border = GrowtopiaTealTrim,
                onClick = onToggleMarkdownEdit
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CellActionChip(
                label = "+Code",
                accessibility = "Tambah sel kode di bawah",
                onClick = onAddCodeBelow
            )
            CellActionChip(
                label = "+Md",
                accessibility = "Tambah sel markdown di bawah",
                onClick = onAddMarkdownBelow
            )
            if (canMoveUp) {
                CellActionChip(label = "↑", accessibility = "Pindah sel ke atas", onClick = onMoveUp)
            }
            if (canMoveDown) {
                CellActionChip(label = "↓", accessibility = "Pindah sel ke bawah", onClick = onMoveDown)
            }
            CellActionChip(
                label = if (cell.type == CellType.CODE) "→MD" else "→PY",
                accessibility = "Ubah tipe sel",
                onClick = onToggleType
            )
            if (cell.type == CellType.CODE && cell.outputs.isNotEmpty()) {
                CellActionChip(
                    label = "Clear",
                    accessibility = "Bersihkan output sel",
                    onClick = onClearOutput
                )
            }
            CellActionChip(
                label = "Hapus",
                accessibility = "Hapus sel",
                border = RoxStatusError.copy(alpha = 0.7f),
                textColor = RoxStatusError,
                onClick = onDeleteCell
            )
        }
    }
}

@Composable
private fun CellActionChip(
    label: String,
    accessibility: String,
    onClick: () -> Unit,
    background: Color = GrowtopiaPanelBevel,
    border: Color = GrowtopiaOutline,
    textColor: Color = GrowtopiaBubbleWhite
) {
    Surface(
        onClick = onClick,
        color = background,
        contentColor = textColor,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .defaultMinSize(minWidth = 36.dp, minHeight = 36.dp)
            .semantics {
                role = Role.Button
                contentDescription = accessibility
            }
    ) {
        Row(
            modifier = Modifier.padding(PaddingValues(horizontal = 8.dp, vertical = 6.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                fontFamily = RoxPixelDisplayFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = textColor
            )
        }
    }
}
