package com.roxymayford.roxterm.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TextPreviewDecoderTest {

    @Test
    fun `strips ansi sequences bidi overrides and keeps readable multiline structure`() {
        val raw = "\u001B[31mERROR:\u001B[0m Build\tfailed \u202Etxt.exe\nLine 2\r\nLine 3"
        val outcome = TextPreviewDecoder.decodeSlice(
            rawSlice = raw.toByteArray(Charsets.UTF_8),
            offsetBytes = 0L,
            totalBytes = raw.length.toLong()
        )

        assertTrue(outcome is TextDecodeOutcome.Decoded)
        val chunk = (outcome as TextDecodeOutcome.Decoded).chunk
        assertEquals("ERROR: Build    failed txt.exe\nLine 2\nLine 3", chunk.text)
        assertFalse(chunk.hasMore)
        assertEquals(0, chunk.truncatedLongLinesCount)
    }

    @Test
    fun `detects binary nul bytes and invalid non utf8 sequences`() {
        val withNul = byteArrayOf(0x41, 0x42, 0x00, 0x43, 0x44)
        val nulOutcome = TextPreviewDecoder.decodeSlice(
            rawSlice = withNul,
            offsetBytes = 0L,
            totalBytes = withNul.size.toLong()
        )
        assertTrue(nulOutcome is TextDecodeOutcome.BinaryDetected)

        val nonUtf8 = ByteArray(1024) { idx -> (0x80 + (idx % 60)).toByte() }
        val nonUtf8Outcome = TextPreviewDecoder.decodeSlice(
            rawSlice = nonUtf8,
            offsetBytes = 0L,
            totalBytes = nonUtf8.size.toLong()
        )
        assertTrue(nonUtf8Outcome is TextDecodeOutcome.BinaryDetected)
    }

    @Test
    fun `preserves multibyte utf8 boundary across pagination slices`() {
        val emojiBytes = "🔥".toByteArray(Charsets.UTF_8) // 4 bytes
        val sliceLimit = 10
        val prefix = ByteArray(8) { 'A'.code.toByte() } // ends at byte 8
        val firstSlice = prefix + emojiBytes.copyOfRange(0, 2) // total 10 bytes, splits 4-byte emoji
        val fullPayload = prefix + emojiBytes + "OK".toByteArray(Charsets.UTF_8)

        val firstOutcome = TextPreviewDecoder.decodeSlice(
            rawSlice = firstSlice,
            offsetBytes = 0L,
            totalBytes = fullPayload.size.toLong(),
            requestedMaxBytes = sliceLimit
        )
        assertTrue(firstOutcome is TextDecodeOutcome.Decoded)
        val chunk1 = (firstOutcome as TextDecodeOutcome.Decoded).chunk
        assertEquals("AAAAAAAA", chunk1.text)
        assertEquals(8L, chunk1.nextOffsetBytes)
        assertTrue(chunk1.hasMore)

        val secondSlice = fullPayload.copyOfRange(chunk1.nextOffsetBytes.toInt(), fullPayload.size)
        val secondOutcome = TextPreviewDecoder.decodeSlice(
            rawSlice = secondSlice,
            offsetBytes = chunk1.nextOffsetBytes,
            totalBytes = fullPayload.size.toLong(),
            requestedMaxBytes = sliceLimit
        )
        assertTrue(secondOutcome is TextDecodeOutcome.Decoded)
        val chunk2 = (secondOutcome as TextDecodeOutcome.Decoded).chunk
        assertEquals("🔥OK", chunk2.text)
        assertEquals(fullPayload.size.toLong(), chunk2.nextOffsetBytes)
        assertFalse(chunk2.hasMore)
    }

    @Test
    fun `truncates extremely long single lines above 2000 characters`() {
        val longLine = "x".repeat(2500) + "\nshort-line"
        val outcome = TextPreviewDecoder.decodeSlice(
            rawSlice = longLine.toByteArray(Charsets.UTF_8),
            offsetBytes = 0L,
            totalBytes = longLine.length.toLong(),
            maxLineLength = 2000
        )

        assertTrue(outcome is TextDecodeOutcome.Decoded)
        val chunk = (outcome as TextDecodeOutcome.Decoded).chunk
        assertEquals(1, chunk.truncatedLongLinesCount)
        val lines = chunk.text.lines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("[... dipangkas 500 karakter]"))
        assertEquals("short-line", lines[1])
    }
}
