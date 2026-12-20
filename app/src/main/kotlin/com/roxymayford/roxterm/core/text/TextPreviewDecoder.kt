package com.roxymayford.roxterm.core.text

import com.roxymayford.roxterm.domain.model.PreviewQuotaPolicy
import com.roxymayford.roxterm.domain.model.TextPreviewChunk
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Hasil dekode potongan byte `<= 64 KB` untuk pratinjau teks polos aman.
 */
sealed interface TextDecodeOutcome {
    data class Decoded(val chunk: TextPreviewChunk) : TextDecodeOutcome
    data class BinaryDetected(val reason: String) : TextDecodeOutcome
}

/**
 * Mendekode potongan UTF-8 hasil pembacaan offset SFTP:
 * 1. Menolak berkas biner (byte NUL `\u0000`, densitas karakter non-UTF-8 atau kontrol tinggi).
 * 2. Menjaga keutuhan batas karakter multi-byte UTF-8 antar potongan `"Muat 64 KB berikutnya"`.
 * 3. Membersihkan escape ANSI ([AnsiSanitizer]), kontrol & BiDi overrides, serta memangkas baris `> 2.000` karakter.
 */
object TextPreviewDecoder {

    private const val MAX_CONTROL_DENSITY = 0.08
    private const val MAX_REPLACEMENT_DENSITY = 0.03

    /**
     * Mendekode [rawSlice] yang dimulai dari [offsetBytes] dengan total ukuran berkas [totalBytes].
     */
    fun decodeSlice(
        rawSlice: ByteArray,
        offsetBytes: Long,
        totalBytes: Long,
        requestedMaxBytes: Int = PreviewQuotaPolicy.TEXT_CHUNK_BYTES,
        maxLineLength: Int = PreviewQuotaPolicy.MAX_TEXT_LINE_LENGTH
    ): TextDecodeOutcome {
        if (rawSlice.isEmpty()) {
            return TextDecodeOutcome.Decoded(
                TextPreviewChunk(
                    text = "",
                    offsetBytes = offsetBytes,
                    nextOffsetBytes = offsetBytes,
                    totalBytes = totalBytes,
                    hasMore = false,
                    truncatedLongLinesCount = 0
                )
            )
        }

        if (rawSlice.any { it.toInt() == 0 }) {
            return TextDecodeOutcome.BinaryDetected("File mengandung byte NUL (biner) dan tidak dapat dipratinjau sebagai teks.")
        }

        val hasMoreRawBytes = (offsetBytes + rawSlice.size) < totalBytes && rawSlice.size >= requestedMaxBytes
        val safeEndIndex = if (hasMoreRawBytes) {
            findCompleteUtf8Boundary(rawSlice)
        } else {
            rawSlice.size
        }

        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val rawText = decoder.decode(ByteBuffer.wrap(rawSlice, 0, safeEndIndex)).toString()

        if (looksLikeBinary(rawText)) {
            return TextDecodeOutcome.BinaryDetected("File terdeteksi sebagai data biner / non-UTF-8. Gunakan Unduh untuk membukanya.")
        }

        val noAnsi = stripAnsiPreservingNewlinesAndTabs(rawText)
        val noBidi = stripBidiAndDangerousControls(noAnsi)
        val (clampedText, truncatedCount) = clampLongLines(noBidi, maxLineLength)
        val nextOffset = offsetBytes + safeEndIndex

        return TextDecodeOutcome.Decoded(
            TextPreviewChunk(
                text = clampedText,
                offsetBytes = offsetBytes,
                nextOffsetBytes = nextOffset,
                totalBytes = totalBytes,
                hasMore = nextOffset < totalBytes,
                truncatedLongLinesCount = truncatedCount
            )
        )
    }

    private fun findCompleteUtf8Boundary(bytes: ByteArray): Int {
        val len = bytes.size
        if (len == 0) return 0
        // Cari maks 3 byte ke belakang bila potongan berakhir tepat di tengah karakter UTF-8 multi-byte.
        var lookBack = 0
        while (lookBack < 3 && lookBack < len) {
            val idx = len - 1 - lookBack
            val unsigned = bytes[idx].toInt() and 0xFF
            if (unsigned < 0x80) {
                return len
            }
            if ((unsigned and 0xC0) == 0xC0) {
                val expectedTotalLen = when {
                    (unsigned and 0xE0) == 0xC0 -> 2
                    (unsigned and 0xF0) == 0xE0 -> 3
                    (unsigned and 0xF8) == 0xF0 -> 4
                    else -> 1
                }
                val availableLen = len - idx
                return if (availableLen < expectedTotalLen && idx > 0) idx else len
            }
            lookBack += 1
        }
        return len
    }

    private fun looksLikeBinary(text: String): Boolean {
        if (text.isEmpty()) return false
        var replacementCount = 0
        var suspiciousControlCount = 0
        val total = text.length
        for (ch in text) {
            if (ch == '\uFFFD') {
                replacementCount += 1
            } else if (ch.code < 0x20 && ch != '\n' && ch != '\r' && ch != '\t' && ch != '\u001B') {
                suspiciousControlCount += 1
            }
        }
        if (replacementCount.toDouble() / total.toDouble() > MAX_REPLACEMENT_DENSITY) return true
        if (suspiciousControlCount.toDouble() / total.toDouble() > MAX_CONTROL_DENSITY) return true
        return false
    }

    private fun stripAnsiPreservingNewlinesAndTabs(raw: String): String {
        val endsWithNewline = raw.endsWith("\n") || raw.endsWith("\r")
        val sanitized = AnsiSanitizer.sanitize(raw.replace("\t", "    "))
        return if (endsWithNewline && sanitized.isNotEmpty() && !sanitized.endsWith("\n")) {
            "$sanitized\n"
        } else {
            sanitized
        }
    }

    private fun stripBidiAndDangerousControls(input: String): String {
        return buildString(input.length) {
            for (ch in input) {
                when {
                    OutboxSanitizer.isBidiControlChar(ch) -> Unit
                    ch == '\u007F' || (ch.isISOControl() && ch != '\n' && ch != '\t') -> Unit
                    else -> append(ch)
                }
            }
        }
    }

    private fun clampLongLines(text: String, maxLineLen: Int): Pair<String, Int> {
        var truncatedCount = 0
        val safeMax = maxLineLen.coerceAtLeast(16)
        val lines = text.split('\n')
        val out = StringBuilder(text.length)
        lines.forEachIndexed { idx, line ->
            if (idx > 0) out.append('\n')
            if (line.length > safeMax) {
                truncatedCount += 1
                val trimmedChars = line.length - safeMax
                out.append(line.take(safeMax))
                    .append(" [... dipangkas ")
                    .append(trimmedChars)
                    .append(" karakter]")
            } else {
                out.append(line)
            }
        }
        return out.toString() to truncatedCount
    }
}
