package com.roxymayford.roxterm.midgard.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.MidgardForestDeep
import com.roxymayford.roxterm.ui.theme.MidgardLeafBright
import com.roxymayford.roxterm.ui.theme.RoxBorderSubtle
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary

private sealed interface MidgardExtraKeyAction {
    val label: String
    val accessibility: String

    data class Snippet(
        override val label: String,
        val text: String,
        val cursorBack: Int = 0,
        override val accessibility: String = label
    ) : MidgardExtraKeyAction

    data class Unindent(
        override val label: String = "⇤",
        override val accessibility: String = "Kurangi indentasi"
    ) : MidgardExtraKeyAction

    data class MoveCursor(
        override val label: String,
        val dCol: Int,
        val dLine: Int,
        override val accessibility: String
    ) : MidgardExtraKeyAction
}

private val MIDGARD_EXTRA_KEYS: List<MidgardExtraKeyAction> = listOf(
    MidgardExtraKeyAction.Snippet(label = "TAB", text = "    ", accessibility = "Indent 4 spasi"),
    MidgardExtraKeyAction.Unindent(),
    MidgardExtraKeyAction.Snippet(label = "()", text = "()", cursorBack = 1, accessibility = "Kurung bulat"),
    MidgardExtraKeyAction.Snippet(label = "[]", text = "[]", cursorBack = 1, accessibility = "Kurung siku"),
    MidgardExtraKeyAction.Snippet(label = "{}", text = "{}", cursorBack = 1, accessibility = "Kurung kurawal"),
    MidgardExtraKeyAction.Snippet(label = ":", text = ":", accessibility = "Titik dua"),
    MidgardExtraKeyAction.Snippet(label = "=", text = "=", accessibility = "Sama dengan"),
    MidgardExtraKeyAction.Snippet(label = "\"", text = "\"\"", cursorBack = 1, accessibility = "Tanda kutip ganda"),
    MidgardExtraKeyAction.Snippet(label = "'", text = "''", cursorBack = 1, accessibility = "Tanda kutip tunggal"),
    MidgardExtraKeyAction.Snippet(label = "#", text = "#", accessibility = "Komentar pagar"),
    MidgardExtraKeyAction.Snippet(label = ".", text = ".", accessibility = "Titik"),
    MidgardExtraKeyAction.Snippet(label = "_", text = "_", accessibility = "Garis bawah"),
    MidgardExtraKeyAction.MoveCursor(label = "←", dCol = -1, dLine = 0, accessibility = "Kursor kiri"),
    MidgardExtraKeyAction.MoveCursor(label = "→", dCol = 1, dLine = 0, accessibility = "Kursor kanan"),
    MidgardExtraKeyAction.MoveCursor(label = "↑", dCol = 0, dLine = -1, accessibility = "Kursor atas"),
    MidgardExtraKeyAction.MoveCursor(label = "↓", dCol = 0, dLine = 1, accessibility = "Kursor bawah")
)

/**
 * Bilah tombol cepat Python di atas keyboard IME untuk menulis kode di HP tanpa pindah mode simbol.
 */
@Composable
fun MidgardExtraKeysBar(
    enabled: Boolean,
    onInsertSnippet: (snippet: String, cursorBack: Int) -> Unit,
    onUnindent: () -> Unit,
    onMoveCursor: (dCol: Int, dLine: Int) -> Unit,
    modifier: Modifier = Modifier,
    hasGhostCompletion: Boolean = false,
    onAcceptGhostCompletion: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF151520))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (item in MIDGARD_EXTRA_KEYS) {
            val isGhostTab = item.label == "TAB" && hasGhostCompletion && onAcceptGhostCompletion != null
            val displayLabel = if (isGhostTab) "TAB ↵" else item.label
            val accessLabel = if (isGhostTab) "Terima saran foreshadow" else item.accessibility
            val keyBg = if (isGhostTab) MidgardForestDeep else Color(0xFF212132)
            val keyBorder = when {
                !enabled -> RoxBorderSubtle
                isGhostTab -> MidgardLeafBright
                else -> GrowtopiaTealTrim.copy(alpha = 0.55f)
            }
            val keyTextColor = if (isGhostTab) MidgardLeafBright else RoxTextPrimary

            Surface(
                onClick = {
                    if (isGhostTab) {
                        onAcceptGhostCompletion?.invoke()
                    } else {
                        when (item) {
                            is MidgardExtraKeyAction.Snippet -> onInsertSnippet(item.text, item.cursorBack)
                            is MidgardExtraKeyAction.Unindent -> onUnindent()
                            is MidgardExtraKeyAction.MoveCursor -> onMoveCursor(item.dCol, item.dLine)
                        }
                    }
                },
                enabled = enabled,
                color = keyBg,
                contentColor = keyTextColor,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, keyBorder),
                modifier = Modifier
                    .defaultMinSize(minWidth = 40.dp)
                    .height(40.dp)
                    .semantics {
                        role = Role.Button
                        contentDescription = accessLabel
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = displayLabel,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
