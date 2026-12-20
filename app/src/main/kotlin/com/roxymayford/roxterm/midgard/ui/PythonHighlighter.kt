package com.roxymayford.roxterm.midgard.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/**
 * Jenis token Python untuk pewarnaan sintaks berbasis regex pada editor sel.
 */
enum class PythonTokenKind {
    COMMENT,
    STRING,
    DECORATOR,
    KEYWORD,
    BUILTIN,
    NUMBER
}

data class PythonHighlightToken(
    val start: Int,
    val endExclusive: Int,
    val kind: PythonTokenKind
)

/**
 * Mesin tokenisasi dan `VisualTransformation` Python ringan tanpa ketergantungan eksternal.
 */
object PythonHighlighterLogic {

    private val KEYWORDS = setOf(
        "False", "None", "True", "and", "as", "assert", "async", "await",
        "break", "class", "continue", "def", "del", "elif", "else",
        "except", "finally", "for", "from", "global", "if", "import",
        "in", "is", "lambda", "nonlocal", "not", "or", "pass",
        "raise", "return", "try", "while", "with", "yield", "match", "case"
    )

    private val BUILTINS = setOf(
        "abs", "all", "any", "bool", "dict", "display", "enumerate", "filter",
        "float", "int", "isinstance", "len", "list", "map", "max", "min",
        "print", "range", "round", "set", "sorted", "str", "sum", "tuple", "type", "zip"
    )

    private val TOKEN_REGEX = Regex(
        pattern = """(#[^\n]*)|(""" +
            """"\"\"[\s\S]*?\"\"\"|'''[\s\S]*?'''|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*')|""" +
            """(@[A-Za-z_][A-Za-z0-9_.]*)|""" +
            """(\b[A-Za-z_][A-Za-z0-9_]*\b)|""" +
            """(\b\d+(?:\.\d+)?(?:[eE][+-]?\d+)?\b)""",
        option = RegexOption.MULTILINE
    )

    fun tokenize(source: String): List<PythonHighlightToken> {
        if (source.isEmpty()) return emptyList()
        val tokens = mutableListOf<PythonHighlightToken>()
        for (match in TOKEN_REGEX.findAll(source)) {
            val range = match.range
            val kind = when {
                match.groups[1] != null -> PythonTokenKind.COMMENT
                match.groups[2] != null -> PythonTokenKind.STRING
                match.groups[3] != null -> PythonTokenKind.DECORATOR
                match.groups[4] != null -> {
                    val word = match.value
                    when {
                        word in KEYWORDS -> PythonTokenKind.KEYWORD
                        word in BUILTINS -> PythonTokenKind.BUILTIN
                        else -> null
                    }
                }
                match.groups[5] != null -> PythonTokenKind.NUMBER
                else -> null
            }
            if (kind != null) {
                tokens.add(
                    PythonHighlightToken(
                        start = range.first,
                        endExclusive = range.last + 1,
                        kind = kind
                    )
                )
            }
        }
        return tokens
    }
}

data class PythonSyntaxVisualTransformation(
    private val ghostText: String = "",
    private val ghostOffset: Int = -1
) : VisualTransformation {

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val tokens = PythonHighlighterLogic.tokenize(raw)
        val hasGhost = ghostText.isNotEmpty() && ghostOffset in 0..raw.length
        if (!hasGhost && tokens.isEmpty()) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        if (!hasGhost) {
            val builder = AnnotatedString.Builder(raw)
            for (token in tokens) {
                builder.addStyle(styleForKind(token.kind), token.start, token.endExclusive)
            }
            return TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
        }

        val ghostLen = ghostText.length
        val transformedText = buildString(raw.length + ghostLen) {
            append(raw, 0, ghostOffset)
            append(ghostText)
            append(raw, ghostOffset, raw.length)
        }
        val builder = AnnotatedString.Builder(transformedText)
        for (token in tokens) {
            val style = styleForKind(token.kind)
            when {
                token.endExclusive <= ghostOffset -> {
                    builder.addStyle(style, token.start, token.endExclusive)
                }
                token.start >= ghostOffset -> {
                    builder.addStyle(style, token.start + ghostLen, token.endExclusive + ghostLen)
                }
                else -> {
                    if (token.start < ghostOffset) {
                        builder.addStyle(style, token.start, ghostOffset)
                    }
                    if (ghostOffset < token.endExclusive) {
                        builder.addStyle(style, ghostOffset + ghostLen, token.endExclusive + ghostLen)
                    }
                }
            }
        }
        builder.addStyle(GHOST_STYLE, ghostOffset, ghostOffset + ghostLen)
        return TransformedText(
            text = builder.toAnnotatedString(),
            offsetMapping = GhostOffsetMapping(
                rawLength = raw.length,
                ghostOffset = ghostOffset,
                ghostLength = ghostLen
            )
        )
    }

    private fun styleForKind(kind: PythonTokenKind): SpanStyle = when (kind) {
        PythonTokenKind.COMMENT -> COMMENT_STYLE
        PythonTokenKind.STRING -> STRING_STYLE
        PythonTokenKind.DECORATOR -> DECORATOR_STYLE
        PythonTokenKind.KEYWORD -> KEYWORD_STYLE
        PythonTokenKind.BUILTIN -> BUILTIN_STYLE
        PythonTokenKind.NUMBER -> NUMBER_STYLE
    }

    private class GhostOffsetMapping(
        private val rawLength: Int,
        private val ghostOffset: Int,
        private val ghostLength: Int
    ) : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int {
            val clamped = offset.coerceIn(0, rawLength)
            return if (clamped <= ghostOffset) clamped else clamped + ghostLength
        }

        override fun transformedToOriginal(offset: Int): Int {
            val clamped = offset.coerceIn(0, rawLength + ghostLength)
            return when {
                clamped <= ghostOffset -> clamped
                clamped <= ghostOffset + ghostLength -> ghostOffset
                else -> clamped - ghostLength
            }
        }
    }

    private companion object {
        val COMMENT_STYLE = SpanStyle(color = Color(0xFF6B7280), fontStyle = FontStyle.Italic)
        val STRING_STYLE = SpanStyle(color = Color(0xFF7BF08C))
        val DECORATOR_STYLE = SpanStyle(color = Color(0xFFF59E0B))
        val KEYWORD_STYLE = SpanStyle(color = Color(0xFFE94560), fontWeight = FontWeight.Bold)
        val BUILTIN_STYLE = SpanStyle(color = Color(0xFF54A8FF))
        val NUMBER_STYLE = SpanStyle(color = Color(0xFFFFC82E))
        val GHOST_STYLE = SpanStyle(color = Color(0xFF7A869A), fontStyle = FontStyle.Italic)
    }
}
