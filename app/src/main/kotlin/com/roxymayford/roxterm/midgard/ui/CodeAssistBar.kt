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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.MidgardForestDeep
import com.roxymayford.roxterm.ui.theme.MidgardLeafBright
import com.roxymayford.roxterm.ui.theme.RoxBorderSubtle
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary

/**
 * Panel melayang gaya Google Colab / Jupyter di atas keyboard:
 * 1) Panduan signature & parameter aktif saat kursor di dalam `func(...)` beserta chip `param=`.
 * 2) Baris saran autocomplete untuk import (`from sklearn import ...`), atribut (`sns.`), dan kolom DataFrame.
 */
@Composable
fun CodeAssistBar(
    assistState: CodeAssistState,
    onSelectSuggestion: (CodeAssistSuggestion) -> Unit,
    onSelectParamChip: (paramName: String, replaceStart: Int, replaceEnd: Int) -> Unit,
    onDismissAssist: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sig = assistState.signature
    val suggestions = assistState.suggestions
    if (sig == null && suggestions.isEmpty()) {
        return
    }

    var expandDoc by remember(sig?.callableName) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF0D1119))
            .border(1.dp, RoxBorderSubtle)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (sig != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF131A26), RoundedCornerShape(6.dp))
                    .border(1.dp, GrowtopiaTealTrim.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = buildAnnotatedSignature(sig),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        maxLines = if (expandDoc) 5 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { expandDoc = !expandDoc }
                    )
                    Text(
                        text = "✕",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { onDismissAssist() }
                            .padding(start = 8.dp, top = 2.dp, bottom = 2.dp)
                    )
                }

                if (sig.summary.isNotBlank()) {
                    Text(
                        text = sig.summary,
                        color = RoxTextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        maxLines = if (expandDoc) 4 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { expandDoc = !expandDoc }
                    )
                }

                val insertableParams = sig.parameters.filter { !it.name.startsWith("*") }
                if (insertableParams.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (param in insertableParams) {
                            val isAct = param.isActive
                            Surface(
                                onClick = {
                                    onSelectParamChip(param.name, sig.replaceStart, sig.replaceEnd)
                                },
                                color = if (isAct) MidgardForestDeep else Color(0xFF1B2333),
                                shape = RoundedCornerShape(5.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isAct) MidgardLeafBright else RoxBorderSubtle
                                )
                            ) {
                                Text(
                                    text = buildString {
                                        append(param.name)
                                        append('=')
                                        param.defaultValue?.let { def ->
                                            if (def.length <= 10) append(def)
                                        }
                                    },
                                    color = if (isAct) MidgardLeafBright else RoxTextPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = if (isAct) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (suggestions.isNotEmpty()) {
            val primaryGhost = assistState.ghostSuggestion
            val hasGhost = assistState.ghostText.isNotEmpty() && primaryGhost != null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                suggestions.forEachIndexed { idx, item ->
                    val isGhostChip = hasGhost && idx == 0 && item == primaryGhost
                    SuggestionChip(
                        item = item,
                        isPrimaryGhost = isGhostChip,
                        onClick = { onSelectSuggestion(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SuggestionChip(
    item: CodeAssistSuggestion,
    isPrimaryGhost: Boolean = false,
    onClick: () -> Unit
) {
    val (tagText, tagColor) = when (item.kind) {
        "mod" -> "MOD" to GrowtopiaGoldBorder
        "fn" -> "FN" to GrowtopiaTealTrim
        "cls" -> "CLS" to RoxStatusApproval
        "col" -> "COL" to MidgardLeafBright
        "file" -> "FILE" to GrowtopiaGoldBorder
        "param" -> "ARG" to MidgardLeafBright
        "kw" -> "KW" to RoxTextSecondary
        else -> "VAR" to RoxTextPrimary
    }

    val chipBg = if (isPrimaryGhost) MidgardForestDeep.copy(alpha = 0.72f) else Color(0xFF1A202E)
    val chipBorder = if (isPrimaryGhost) MidgardLeafBright else tagColor.copy(alpha = 0.5f)

    Surface(
        onClick = onClick,
        color = chipBg,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, chipBorder)
    ) {
        Row(
            modifier = Modifier.padding(PaddingValues(horizontal = 8.dp, vertical = 5.dp)),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = tagText,
                color = tagColor,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = item.label,
                color = RoxTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            if (item.detail.isNotBlank()) {
                val maxLen = if (item.kind == "col" || item.kind == "file") 34 else 26
                val shortDetail = if (item.detail.length > maxLen) {
                    item.detail.take(maxLen - 3) + "..."
                } else {
                    item.detail
                }
                Text(
                    text = shortDetail,
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 10.sp,
                    maxLines = 1
                )
            }
            if (isPrimaryGhost) {
                Text(
                    text = "↵",
                    color = MidgardLeafBright,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private fun buildAnnotatedSignature(sig: SignatureGuide) = buildAnnotatedString {
    withStyle(SpanStyle(color = GrowtopiaTealTrim, fontWeight = FontWeight.Bold)) {
        append(sig.callableName)
    }
    append("(")
    if (sig.parameters.isEmpty()) {
        withStyle(SpanStyle(color = RoxTextSecondary)) {
            val inner = sig.signature.removePrefix("(").removeSuffix(")")
            append(inner)
        }
    } else {
        sig.parameters.forEachIndexed { idx, param ->
            if (idx > 0) {
                withStyle(SpanStyle(color = RoxTextSecondary)) {
                    append(", ")
                }
            }
            val paramStyle = if (param.isActive) {
                SpanStyle(color = GrowtopiaGoldBorder, fontWeight = FontWeight.Bold)
            } else {
                SpanStyle(color = RoxTextPrimary)
            }
            withStyle(paramStyle) {
                append(param.name)
                if (param.defaultValue != null) {
                    append("=")
                    append(param.defaultValue)
                }
            }
        }
    }
    append(")")
}
