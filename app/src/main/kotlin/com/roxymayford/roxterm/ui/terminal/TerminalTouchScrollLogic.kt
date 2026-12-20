package com.roxymayford.roxterm.ui.terminal

import kotlin.math.abs

/**
 * Hasil akumulasi jarak usapan vertikal dalam piksel menjadi jumlah baris gulir diskret
 * beserta sisa piksel yang diteruskan ke kejadian usapan berikutnya.
 */
internal data class ScrollStepResult(
    val rowsDelta: Int,
    val remainingPx: Float
)

/**
 * Pelacak mode mouse SGR (`DECSET 1006`, `\e[?1006h` / `\e[?1006l`) dari aliran keluaran PTY
 * agar pengkodean roda gulir layar sentuh selaras dengan protokol mouse yang aktif di `tmux`/TUI.
 */
internal class TerminalSgrMouseTracker {

    private enum class ParseState {
        IDLE,
        ESC,
        CSI,
        CSI_PRIVATE
    }

    private var state: ParseState = ParseState.IDLE
    private var currentParam: Int = 0
    private var hasDigit: Boolean = false
    private var sawSgrParamInSequence: Boolean = false

    @Volatile
    var isSgrMouseModeEnabled: Boolean = false
        private set

    /**
     * Mengosongkan state parser dan status mode mouse saat sesi PTY baru disambungkan.
     */
    @Synchronized
    fun reset() {
        state = ParseState.IDLE
        currentParam = 0
        hasDigit = false
        sawSgrParamInSequence = false
        isSgrMouseModeEnabled = false
    }

    /**
     * Memindai potongan byte keluaran PTY untuk mendeteksi pengaktifan/penonaktifan `?1006h`/`?1006l`
     * maupun reset terminal penuh (`ESC c`), aman terhadap pemecahan paket di tengah urutan escape.
     */
    @Synchronized
    fun consume(bytes: ByteArray, length: Int) {
        val safeLength = length.coerceIn(0, bytes.size)
        for (index in 0 until safeLength) {
            val byteValue = bytes[index].toInt() and 0xFF
            if (byteValue == ESC_BYTE) {
                resetSequenceParams()
                state = ParseState.ESC
                continue
            }
            when (state) {
                ParseState.IDLE -> Unit
                ParseState.ESC -> {
                    when (byteValue) {
                        '['.code -> state = ParseState.CSI
                        'c'.code -> {
                            isSgrMouseModeEnabled = false
                            state = ParseState.IDLE
                        }
                        else -> state = ParseState.IDLE
                    }
                }
                ParseState.CSI -> {
                    if (byteValue == '?'.code) {
                        resetSequenceParams()
                        state = ParseState.CSI_PRIVATE
                    } else {
                        state = ParseState.IDLE
                    }
                }
                ParseState.CSI_PRIVATE -> {
                    when (byteValue) {
                        in '0'.code..'9'.code -> {
                            currentParam = (currentParam * 10 + (byteValue - '0'.code))
                                .coerceAtMost(MAX_CSI_PARAM)
                            hasDigit = true
                        }
                        ';'.code -> {
                            if (hasDigit && currentParam == DECSET_SGR_MOUSE_MODE) {
                                sawSgrParamInSequence = true
                            }
                            currentParam = 0
                            hasDigit = false
                        }
                        'h'.code, 'l'.code -> {
                            val targetsSgr = sawSgrParamInSequence ||
                                (hasDigit && currentParam == DECSET_SGR_MOUSE_MODE)
                            if (targetsSgr) {
                                isSgrMouseModeEnabled = (byteValue == 'h'.code)
                            }
                            resetSequenceParams()
                            state = ParseState.IDLE
                        }
                        else -> {
                            resetSequenceParams()
                            state = ParseState.IDLE
                        }
                    }
                }
            }
        }
    }

    private fun resetSequenceParams() {
        currentParam = 0
        hasDigit = false
        sawSgrParamInSequence = false
    }

    private companion object {
        const val ESC_BYTE = 0x1B
        const val DECSET_SGR_MOUSE_MODE = 1006
        const val MAX_CSI_PARAM = 999_999
    }
}

/**
 * Utilitas murni untuk menghitung langkah gulir layar sentuh dan menyusun urutan byte
 * roda mouse (`64`/`65`) atau tombol panah buffer alternatif menuju PTY SSH.
 */
internal object TerminalTouchScrollLogic {

    private const val MOUSE_WHEEL_UP_BUTTON = 64
    private const val MOUSE_WHEEL_DOWN_BUTTON = 65
    private const val X10_OFFSET = 32
    private const val X10_MAX_COORDINATE = 223
    private const val MAX_SCROLL_STEPS_PER_DISPATCH = 32

    /**
     * Mengakumulasi jarak usapan (`distanceY` dari Android `onScroll`) terhadap tinggi baris piksel
     * sehingga guliran negatif berarti ke atas (riwayat lama) dan positif berarti ke bawah.
     */
    fun accumulateScrollRows(
        accumulatedPx: Float,
        distanceY: Float,
        lineSpacingPx: Float
    ): ScrollStepResult {
        if (!lineSpacingPx.isFinite() || lineSpacingPx <= 0f) {
            return ScrollStepResult(rowsDelta = 0, remainingPx = 0f)
        }
        val safeAccumulated = if (accumulatedPx.isFinite()) accumulatedPx else 0f
        val safeDistance = if (distanceY.isFinite()) distanceY else 0f
        val totalPx = safeAccumulated + safeDistance
        val rowsDelta = (totalPx / lineSpacingPx).toInt()
        val remainingPx = totalPx - (rowsDelta * lineSpacingPx)
        return ScrollStepResult(rowsDelta = rowsDelta, remainingPx = remainingPx)
    }

    /**
     * Mengonversi indeks kolom/baris 0-berbasis dari `TerminalView.getColumnAndRow` menjadi koordinat
     * terminal 1-berbasis yang terjepit pada dimensi emulator aktif.
     */
    fun toOneBasedCoordinates(
        col0Based: Int,
        row0Based: Int,
        cols: Int,
        rows: Int
    ): Pair<Int, Int> {
        val maxCol = cols.coerceAtLeast(1)
        val maxRow = rows.coerceAtLeast(1)
        val col1 = (col0Based + 1).coerceIn(1, maxCol)
        val row1 = (row0Based + 1).coerceIn(1, maxRow)
        return col1 to row1
    }

    /**
     * Menyusun payload byte PTY untuk aksi gulir sentuh ketika emulator berada dalam mode
     * pelacakan mouse (`tmux` `mouse on` / TUI) atau buffer layar alternatif. Mengembalikan `null`
     * pada buffer normal agar `TerminalView` menangani *scrollback* lokal secara bawaan.
     */
    fun buildScrollBytes(
        rowsDelta: Int,
        isMouseTrackingActive: Boolean,
        isAlternateBufferActive: Boolean,
        isSgrMouseMode: Boolean,
        isCursorKeysApplicationMode: Boolean,
        col1Based: Int,
        row1Based: Int,
        cols: Int,
        rows: Int
    ): ByteArray? {
        if (rowsDelta == 0) return null
        if (!isMouseTrackingActive && !isAlternateBufferActive) return null

        val scrollUp = rowsDelta < 0
        val steps = abs(rowsDelta).coerceAtMost(MAX_SCROLL_STEPS_PER_DISPATCH)

        if (isMouseTrackingActive) {
            val button = if (scrollUp) MOUSE_WHEEL_UP_BUTTON else MOUSE_WHEEL_DOWN_BUTTON
            val safeCol = col1Based.coerceIn(1, cols.coerceAtLeast(1))
            val safeRow = row1Based.coerceIn(1, rows.coerceAtLeast(1))
            return if (isSgrMouseMode) {
                val singlePacket = "\u001b[<$button;$safeCol;${safeRow}M"
                singlePacket.repeat(steps).toByteArray(Charsets.UTF_8)
            } else {
                if (safeCol > X10_MAX_COORDINATE || safeRow > X10_MAX_COORDINATE) {
                    return null
                }
                val packet = byteArrayOf(
                    0x1B.toByte(),
                    '['.code.toByte(),
                    'M'.code.toByte(),
                    (X10_OFFSET + button).toByte(),
                    (X10_OFFSET + safeCol).toByte(),
                    (X10_OFFSET + safeRow).toByte()
                )
                ByteArray(packet.size * steps) { idx -> packet[idx % packet.size] }
            }
        }

        val prefix = if (isCursorKeysApplicationMode) "\u001bO" else "\u001b["
        val directionChar = if (scrollUp) 'A' else 'B'
        val singleArrow = "$prefix$directionChar"
        return singleArrow.repeat(steps).toByteArray(Charsets.UTF_8)
    }
}
