package com.roxymayford.roxterm.midgard.ui

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MarkdownParserTest {

    @Test
    fun `parseBlocks parses headings paragraphs code blocks bullet and ordered lists`() {
        val md = """
            # Judul Utama
            Ini paragraf **tebal** dan `kode`.

            ```python
            x = 1
            ```

            - item satu
            - item dua

            1. langkah satu
            2. langkah dua
        """.trimIndent()

        val blocks = MarkdownParser.parseBlocks(md)
        assertEquals(5, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, "Judul Utama"), blocks[0])
        assertTrue(blocks[1] is MarkdownBlock.Paragraph)
        assertEquals(MarkdownBlock.CodeBlock("python", "x = 1"), blocks[2])
        assertEquals(MarkdownBlock.BulletList(listOf("item satu", "item dua")), blocks[3])
        assertEquals(MarkdownBlock.OrderedList(listOf(1 to "langkah satu", 2 to "langkah dua")), blocks[4])
    }

    @Test
    fun `formatInline strips markdown delimiters safely`() {
        val formatted = MarkdownParser.formatInline(
            text = "Baca **penting**, *miring*, `x=1`, dan [tautan](https://example.com).",
            codeBackground = Color.Black,
            codeForeground = Color.Green,
            linkForeground = Color.Cyan
        )
        assertEquals("Baca penting, miring, x=1, dan tautan.", formatted.text)
    }
}
