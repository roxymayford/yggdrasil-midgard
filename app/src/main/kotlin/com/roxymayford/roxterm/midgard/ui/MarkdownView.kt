package com.roxymayford.roxterm.midgard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.RoxBorderSubtle
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
    data class BulletList(val items: List<String>) : MarkdownBlock
    data class OrderedList(val items: List<Pair<Int, String>>) : MarkdownBlock
}

/**
 * Parser & renderer markdown in-house aman tanpa WebView atau akses jaringan.
 */
object MarkdownParser {

    private val ORDERED_ITEM_REGEX = Regex("""^\s*(\d+)\.\s+(.*)$""")
    private val BULLET_ITEM_REGEX = Regex("""^\s*[-*+]\s+(.*)$""")
    private val HEADING_REGEX = Regex("""^\s*(#{1,6})\s+(.*)$""")

    private val INLINE_REGEX = Regex(
        pattern = """(\*\*[^*\n]+\*\*)|(\*[^*\n]+\*)|(`[^`\n]+`)|(\[[^\]\n]+\]\([^\)\n]+\))"""
    )

    fun parseBlocks(markdown: String): List<MarkdownBlock> {
        if (markdown.isBlank()) return emptyList()
        val lines = markdown.lines()
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                i++
                continue
            }

            if (trimmed.startsWith("```")) {
                val lang = trimmed.removePrefix("```").trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines.add(lines[i])
                    i++
                }
                if (i < lines.size) i++
                blocks.add(MarkdownBlock.CodeBlock(language = lang, code = codeLines.joinToString("\n")))
                continue
            }

            val headingMatch = HEADING_REGEX.matchEntire(line)
            if (headingMatch != null) {
                blocks.add(
                    MarkdownBlock.Heading(
                        level = headingMatch.groupValues[1].length.coerceIn(1, 3),
                        text = headingMatch.groupValues[2].trim()
                    )
                )
                i++
                continue
            }

            if (BULLET_ITEM_REGEX.matches(line)) {
                val items = mutableListOf<String>()
                while (i < lines.size) {
                    val m = BULLET_ITEM_REGEX.matchEntire(lines[i]) ?: break
                    items.add(m.groupValues[1].trim())
                    i++
                }
                blocks.add(MarkdownBlock.BulletList(items))
                continue
            }

            if (ORDERED_ITEM_REGEX.matches(line)) {
                val items = mutableListOf<Pair<Int, String>>()
                while (i < lines.size) {
                    val m = ORDERED_ITEM_REGEX.matchEntire(lines[i]) ?: break
                    val num = m.groupValues[1].toIntOrNull() ?: (items.size + 1)
                    items.add(num to m.groupValues[2].trim())
                    i++
                }
                blocks.add(MarkdownBlock.OrderedList(items))
                continue
            }

            val paraLines = mutableListOf<String>()
            while (i < lines.size) {
                val cur = lines[i]
                if (cur.isBlank() ||
                    cur.trim().startsWith("```") ||
                    HEADING_REGEX.matches(cur) ||
                    BULLET_ITEM_REGEX.matches(cur) ||
                    ORDERED_ITEM_REGEX.matches(cur)
                ) {
                    break
                }
                paraLines.add(cur.trim())
                i++
            }
            if (paraLines.isNotEmpty()) {
                blocks.add(MarkdownBlock.Paragraph(paraLines.joinToString(" ")))
            }
        }
        return blocks
    }

    fun formatInline(
        text: String,
        codeBackground: Color,
        codeForeground: Color,
        linkForeground: Color
    ): AnnotatedString {
        val builder = AnnotatedString.Builder()
        var lastIndex = 0
        for (match in INLINE_REGEX.findAll(text)) {
            if (match.range.first > lastIndex) {
                builder.append(text.substring(lastIndex, match.range.first))
            }
            val token = match.value
            when {
                match.groups[1] != null -> {
                    val start = builder.length
                    builder.append(token.substring(2, token.length - 2))
                    builder.addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, builder.length)
                }
                match.groups[2] != null -> {
                    val start = builder.length
                    builder.append(token.substring(1, token.length - 1))
                    builder.addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, builder.length)
                }
                match.groups[3] != null -> {
                    val start = builder.length
                    builder.append(token.substring(1, token.length - 1))
                    builder.addStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBackground,
                            color = codeForeground
                        ),
                        start,
                        builder.length
                    )
                }
                match.groups[4] != null -> {
                    val closeBracket = token.indexOf("](")
                    val label = if (closeBracket > 1) token.substring(1, closeBracket) else token
                    val start = builder.length
                    builder.append(label)
                    builder.addStyle(
                        SpanStyle(
                            color = linkForeground,
                            textDecoration = TextDecoration.Underline
                        ),
                        start,
                        builder.length
                    )
                }
            }
            lastIndex = match.range.last + 1
        }
        if (lastIndex < text.length) {
            builder.append(text.substring(lastIndex))
        }
        return builder.toAnnotatedString()
    }
}

@Composable
fun MarkdownView(
    markdown: String,
    modifier: Modifier = Modifier
) {
    val blocks = remember(markdown) { MarkdownParser.parseBlocks(markdown) }
    val codeBg = Color(0xFF1A1A28)

    if (blocks.isEmpty()) {
        Text(
            text = "(Sel markdown kosong — ketuk untuk mengedit)",
            color = RoxTextSecondary.copy(alpha = 0.6f),
            fontSize = 12.sp,
            fontStyle = FontStyle.Italic,
            modifier = modifier.padding(vertical = 4.dp)
        )
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (block in blocks) {
            when (block) {
                is MarkdownBlock.Heading -> {
                    val sizeSp = when (block.level) {
                        1 -> 18.sp
                        2 -> 16.sp
                        else -> 14.sp
                    }
                    Text(
                        text = MarkdownParser.formatInline(
                            text = block.text,
                            codeBackground = codeBg,
                            codeForeground = GrowtopiaEmeraldOnline,
                            linkForeground = GrowtopiaTealTrim
                        ),
                        color = GrowtopiaGoldTrim,
                        fontSize = sizeSp,
                        fontWeight = FontWeight.Bold
                    )
                }
                is MarkdownBlock.Paragraph -> {
                    Text(
                        text = MarkdownParser.formatInline(
                            text = block.text,
                            codeBackground = codeBg,
                            codeForeground = GrowtopiaEmeraldOnline,
                            linkForeground = GrowtopiaTealTrim
                        ),
                        color = RoxTextPrimary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
                is MarkdownBlock.CodeBlock -> {
                    Text(
                        text = block.code,
                        color = GrowtopiaEmeraldOnline,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0E0E16))
                            .border(1.dp, RoxBorderSubtle)
                            .padding(8.dp)
                    )
                }
                is MarkdownBlock.BulletList -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (item in block.items) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(text = "•", color = GrowtopiaTealTrim, fontSize = 13.sp)
                                Text(
                                    text = MarkdownParser.formatInline(
                                        text = item,
                                        codeBackground = codeBg,
                                        codeForeground = GrowtopiaEmeraldOnline,
                                        linkForeground = GrowtopiaTealTrim
                                    ),
                                    color = RoxTextPrimary,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }
                is MarkdownBlock.OrderedList -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for ((num, item) in block.items) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "$num.",
                                    color = GrowtopiaTealTrim,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = MarkdownParser.formatInline(
                                        text = item,
                                        codeBackground = codeBg,
                                        codeForeground = GrowtopiaEmeraldOnline,
                                        linkForeground = GrowtopiaTealTrim
                                    ),
                                    color = RoxTextPrimary,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
