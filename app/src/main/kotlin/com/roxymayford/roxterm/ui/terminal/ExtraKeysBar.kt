package com.roxymayford.roxterm.ui.terminal

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.ui.theme.RoxStatusWorking
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary

/**
 * Status modifier *sticky* pada bilah tombol tambahan (`ExtraKeysBar`).
 * Saat aktif, modifier berlaku untuk satu penekanan tombol atau karakter berikutnya lalu otomatis padam.
 */
@Immutable
data class ExtraKeysModifierState(
    val ctrlActive: Boolean = false,
    val altActive: Boolean = false
)

/**
 * Definisi tombol pada bilah `ExtraKeysBar` ringkas ala Termux.
 */
sealed interface ExtraKeySpec {
    val id: String
    val label: String
    val accessibilityLabel: String

    /** Tombol modifier *sticky* (`CTRL` atau `ALT`). */
    enum class ModifierToggle(
        override val id: String,
        override val label: String,
        override val accessibilityLabel: String
    ) : ExtraKeySpec {
        CTRL(id = "ctrl", label = "CTRL", accessibilityLabel = "Control sticky modifier"),
        ALT(id = "alt", label = "ALT", accessibilityLabel = "Alt sticky modifier")
    }

    /** Tombol kontrol atau navigasi terminal khusus. */
    enum class SpecialKey(
        override val id: String,
        override val label: String,
        override val accessibilityLabel: String
    ) : ExtraKeySpec {
        ESCAPE(id = "esc", label = "ESC", accessibilityLabel = "Escape"),
        TAB(id = "tab", label = "TAB", accessibilityLabel = "Tab"),
        ARROW_UP(id = "up", label = "↑", accessibilityLabel = "Panah atas"),
        ARROW_DOWN(id = "down", label = "↓", accessibilityLabel = "Panah bawah"),
        ARROW_LEFT(id = "left", label = "←", accessibilityLabel = "Panah kiri"),
        ARROW_RIGHT(id = "right", label = "→", accessibilityLabel = "Panah kanan"),
        HOME(id = "home", label = "HOME", accessibilityLabel = "Home"),
        END(id = "end", label = "END", accessibilityLabel = "End"),
        PAGE_UP(id = "pgup", label = "PgUp", accessibilityLabel = "Page Up"),
        PAGE_DOWN(id = "pgdn", label = "PgDn", accessibilityLabel = "Page Down")
    }

    /** Tombol simbol ASCII cepat untuk navigasi CLI, vim, atau shell. */
    data class CharKey(
        val char: Char,
        override val accessibilityLabel: String = "Karakter $char"
    ) : ExtraKeySpec {
        override val id: String = "char_${char.code}"
        override val label: String = char.toString()
    }

    /** Tombol aksi papan klip (*clipboard*). */
    enum class ClipboardAction(
        override val id: String,
        override val label: String,
        override val accessibilityLabel: String
    ) : ExtraKeySpec {
        COPY(id = "copy", label = "Copy", accessibilityLabel = "Salin teks terminal terpilih"),
        PASTE(id = "paste", label = "Paste", accessibilityLabel = "Tempel teks dari papan klip")
    }
}

/**
 * Aksi lanjutan UI selain pengiriman byte mentah ke PTY.
 */
enum class ExtraKeyUiEffect {
    NONE,
    COPY_SELECTION,
    PASTE_CLIPBOARD
}

/**
 * Hasil pemrosesan penekanan tombol atau *code point* beserta pembaruan status modifier *sticky*.
 */
data class ExtraKeyDispatchResult(
    val nextModifiers: ExtraKeysModifierState,
    val bytesToSend: ByteArray?,
    val uiEffect: ExtraKeyUiEffect = ExtraKeyUiEffect.NONE
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExtraKeyDispatchResult) return false
        if (nextModifiers != other.nextModifiers) return false
        if (!bytesToSend.contentEquals(other.bytesToSend)) return false
        return uiEffect == other.uiEffect
    }

    override fun hashCode(): Int {
        var result = nextModifiers.hashCode()
        result = 31 * result + (bytesToSend?.contentHashCode() ?: 0)
        result = 31 * result + uiEffect.hashCode()
        return result
    }
}

/**
 * Mesin logika murni untuk `ExtraKeysBar` (tata letak klasik 2×7 ala Termux, sticky `CTRL`/`ALT`,
 * pemetaan sequence ANSI/VT, dan pengkodean *code point* kompatibel Termux).
 */
object ExtraKeysLogic {

    private const val SURROGATE_START = 0xD800
    private const val SURROGATE_END = 0xDFFF

    /** Baris pertama klasik Termux (7 tombol): `ESC / - HOME ↑ END PgUp`. */
    val rowOneKeys: List<ExtraKeySpec> = listOf(
        ExtraKeySpec.SpecialKey.ESCAPE,
        ExtraKeySpec.CharKey('/', "Garis miring"),
        ExtraKeySpec.CharKey('-', "Tanda hubung"),
        ExtraKeySpec.SpecialKey.HOME,
        ExtraKeySpec.SpecialKey.ARROW_UP,
        ExtraKeySpec.SpecialKey.END,
        ExtraKeySpec.SpecialKey.PAGE_UP
    )

    /** Baris kedua klasik Termux (7 tombol): `TAB CTRL ALT ← ↓ → PgDn`. */
    val rowTwoKeys: List<ExtraKeySpec> = listOf(
        ExtraKeySpec.SpecialKey.TAB,
        ExtraKeySpec.ModifierToggle.CTRL,
        ExtraKeySpec.ModifierToggle.ALT,
        ExtraKeySpec.SpecialKey.ARROW_LEFT,
        ExtraKeySpec.SpecialKey.ARROW_DOWN,
        ExtraKeySpec.SpecialKey.ARROW_RIGHT,
        ExtraKeySpec.SpecialKey.PAGE_DOWN
    )

    /** Susunan satu baris ringkas untuk orientasi lanskap / ruang tinggi sempit. */
    val singleRowKeys: List<ExtraKeySpec> = listOf(
        ExtraKeySpec.SpecialKey.ESCAPE,
        ExtraKeySpec.SpecialKey.TAB,
        ExtraKeySpec.ModifierToggle.CTRL,
        ExtraKeySpec.ModifierToggle.ALT,
        ExtraKeySpec.CharKey('-', "Tanda hubung"),
        ExtraKeySpec.CharKey('/', "Garis miring"),
        ExtraKeySpec.SpecialKey.ARROW_LEFT,
        ExtraKeySpec.SpecialKey.ARROW_DOWN,
        ExtraKeySpec.SpecialKey.ARROW_UP,
        ExtraKeySpec.SpecialKey.ARROW_RIGHT,
        ExtraKeySpec.SpecialKey.HOME,
        ExtraKeySpec.SpecialKey.END,
        ExtraKeySpec.SpecialKey.PAGE_UP,
        ExtraKeySpec.SpecialKey.PAGE_DOWN
    )

    /**
     * Memproses ketukan pada [key] terhadap status [modifiers] saat ini.
     * Menekan `CTRL` atau `ALT` akan melakukan *toggle*; menekan tombol non-modifier apa pun
     * menghasilkan urutan byte terminal dan langsung me-reset kedua modifier *sticky*.
     */
    fun onKeyPressed(
        key: ExtraKeySpec,
        modifiers: ExtraKeysModifierState,
        cursorApplicationMode: Boolean = false
    ): ExtraKeyDispatchResult {
        return when (key) {
            ExtraKeySpec.ModifierToggle.CTRL -> ExtraKeyDispatchResult(
                nextModifiers = modifiers.copy(ctrlActive = !modifiers.ctrlActive),
                bytesToSend = null
            )
            ExtraKeySpec.ModifierToggle.ALT -> ExtraKeyDispatchResult(
                nextModifiers = modifiers.copy(altActive = !modifiers.altActive),
                bytesToSend = null
            )
            ExtraKeySpec.ClipboardAction.COPY -> ExtraKeyDispatchResult(
                nextModifiers = modifiers,
                bytesToSend = null,
                uiEffect = ExtraKeyUiEffect.COPY_SELECTION
            )
            ExtraKeySpec.ClipboardAction.PASTE -> ExtraKeyDispatchResult(
                nextModifiers = modifiers,
                bytesToSend = null,
                uiEffect = ExtraKeyUiEffect.PASTE_CLIPBOARD
            )
            is ExtraKeySpec.SpecialKey -> {
                val sequence = resolveSpecialKeySequence(
                    key = key,
                    ctrl = modifiers.ctrlActive,
                    alt = modifiers.altActive,
                    cursorApplicationMode = cursorApplicationMode
                )
                ExtraKeyDispatchResult(
                    nextModifiers = ExtraKeysModifierState(),
                    bytesToSend = sequence.toByteArray(Charsets.UTF_8)
                )
            }
            is ExtraKeySpec.CharKey -> {
                val bytes = encodeCodePointBytes(
                    codePoint = key.char.code,
                    ctrlDown = modifiers.ctrlActive,
                    altDown = modifiers.altActive
                )
                ExtraKeyDispatchResult(
                    nextModifiers = ExtraKeysModifierState(),
                    bytesToSend = bytes
                )
            }
        }
    }

    /**
     * Menghabiskan modifier *sticky* ketika input karakter datang dari papan ketik lunak (IME)
     * atau papan ketik fisik, lalu mengembalikan byte UTF-8 hasil pengkodean Termux.
     */
    fun onCodePointInput(
        codePoint: Int,
        modifiers: ExtraKeysModifierState,
        hardwareCtrlDown: Boolean = false,
        hardwareAltDown: Boolean = false
    ): ExtraKeyDispatchResult {
        val effectiveCtrl = hardwareCtrlDown || modifiers.ctrlActive
        val effectiveAlt = hardwareAltDown || modifiers.altActive
        val bytes = encodeCodePointBytes(
            codePoint = codePoint,
            ctrlDown = effectiveCtrl,
            altDown = effectiveAlt
        )
        return ExtraKeyDispatchResult(
            nextModifiers = ExtraKeysModifierState(),
            bytesToSend = bytes
        )
    }

    /**
     * Mengubah *code point* Unicode dengan modifier `CTRL`/`ALT` menjadi byte terminal sesuai logika Termux.
     */
    fun encodeCodePointBytes(
        codePoint: Int,
        ctrlDown: Boolean,
        altDown: Boolean
    ): ByteArray {
        require(codePoint in 0..Character.MAX_CODE_POINT && codePoint !in SURROGATE_START..SURROGATE_END) {
            "Invalid code point: $codePoint"
        }

        var resultingCodePoint = codePoint
        if (ctrlDown) {
            resultingCodePoint = when (codePoint) {
                in 'a'.code..'z'.code -> codePoint - 'a'.code + 1
                in 'A'.code..'Z'.code -> codePoint - 'A'.code + 1
                ' '.code, '2'.code -> 0
                '['.code, '3'.code -> 27
                '\\'.code, '4'.code -> 28
                ']'.code, '5'.code -> 29
                '^'.code, '6'.code -> 30
                '_'.code, '7'.code, '/'.code -> 31
                '8'.code -> 127
                else -> codePoint
            }
        }

        val charBytes = when {
            resultingCodePoint <= 0x7F -> byteArrayOf(resultingCodePoint.toByte())
            else -> String(Character.toChars(resultingCodePoint)).toByteArray(Charsets.UTF_8)
        }

        return if (altDown) {
            byteArrayOf(0x1B.toByte()) + charBytes
        } else {
            charBytes
        }
    }

    private fun resolveSpecialKeySequence(
        key: ExtraKeySpec.SpecialKey,
        ctrl: Boolean,
        alt: Boolean,
        cursorApplicationMode: Boolean
    ): String {
        val xtermModifier = computeXtermModifier(ctrl = ctrl, alt = alt, shift = false)
        return when (key) {
            ExtraKeySpec.SpecialKey.ESCAPE -> "\u001b"
            ExtraKeySpec.SpecialKey.TAB -> if (alt) "\u001b\t" else "\t"
            ExtraKeySpec.SpecialKey.ARROW_UP -> formatCursorKey('A', xtermModifier, cursorApplicationMode)
            ExtraKeySpec.SpecialKey.ARROW_DOWN -> formatCursorKey('B', xtermModifier, cursorApplicationMode)
            ExtraKeySpec.SpecialKey.ARROW_RIGHT -> formatCursorKey('C', xtermModifier, cursorApplicationMode)
            ExtraKeySpec.SpecialKey.ARROW_LEFT -> formatCursorKey('D', xtermModifier, cursorApplicationMode)
            ExtraKeySpec.SpecialKey.HOME -> formatCursorKey('H', xtermModifier, cursorApplicationMode)
            ExtraKeySpec.SpecialKey.END -> formatCursorKey('F', xtermModifier, cursorApplicationMode)
            ExtraKeySpec.SpecialKey.PAGE_UP -> formatTildeKey(5, xtermModifier)
            ExtraKeySpec.SpecialKey.PAGE_DOWN -> formatTildeKey(6, xtermModifier)
        }
    }

    private fun computeXtermModifier(ctrl: Boolean, alt: Boolean, shift: Boolean): Int {
        var mod = 1
        if (shift) mod += 1
        if (alt) mod += 2
        if (ctrl) mod += 4
        return mod
    }

    private fun formatCursorKey(finalChar: Char, xtermModifier: Int, applicationMode: Boolean): String {
        return if (xtermModifier > 1) {
            "\u001b[1;$xtermModifier$finalChar"
        } else if (applicationMode) {
            "\u001bO$finalChar"
        } else {
            "\u001b[$finalChar"
        }
    }

    private fun formatTildeKey(code: Int, xtermModifier: Int): String {
        return if (xtermModifier > 1) {
            "\u001b[$code;$xtermModifier~"
        } else {
            "\u001b[$code~"
        }
    }
}

/**
 * Bilah tombol tambahan minimalis ala Termux (kisi 2×7 simetris di potret, 1 baris ringkas di lanskap)
 * di atas keyboard IME dengan tombol sejajar tanpa geser horizontal pada lebar layar ponsel standar.
 */
@Composable
fun ExtraKeysBar(
    modifiers: ExtraKeysModifierState,
    onKeyPress: (ExtraKeySpec) -> Unit,
    modifier: Modifier = Modifier,
    compactSingleRow: Boolean = false
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(TermuxBarBg)
            .padding(
                horizontal = 4.dp,
                vertical = if (compactSingleRow) 3.dp else 4.dp
            ),
        verticalArrangement = Arrangement.spacedBy(if (compactSingleRow) 3.dp else 4.dp)
    ) {
        if (compactSingleRow) {
            ExtraKeysRow(
                keys = ExtraKeysLogic.singleRowKeys,
                modifiers = modifiers,
                compact = true,
                onKeyPress = onKeyPress
            )
        } else {
            ExtraKeysRow(
                keys = ExtraKeysLogic.rowOneKeys,
                modifiers = modifiers,
                compact = false,
                onKeyPress = onKeyPress
            )
            ExtraKeysRow(
                keys = ExtraKeysLogic.rowTwoKeys,
                modifiers = modifiers,
                compact = false,
                onKeyPress = onKeyPress
            )
        }
    }
}

@Composable
private fun ExtraKeysRow(
    keys: List<ExtraKeySpec>,
    modifiers: ExtraKeysModifierState,
    compact: Boolean,
    onKeyPress: (ExtraKeySpec) -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val gap = 4.dp
        val minKeyWidth = if (compact) 40.dp else 44.dp
        val requiredWidth = (minKeyWidth * keys.size) + (gap * (keys.size - 1).coerceAtLeast(0))
        val fitsInRow = maxWidth >= requiredWidth

        val rowModifier = if (fitsInRow) {
            Modifier.fillMaxWidth()
        } else {
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        }

        Row(
            modifier = rowModifier,
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            keys.forEach { key ->
                val isToggleActive = when (key) {
                    ExtraKeySpec.ModifierToggle.CTRL -> modifiers.ctrlActive
                    ExtraKeySpec.ModifierToggle.ALT -> modifiers.altActive
                    else -> false
                }
                val itemModifier = if (fitsInRow) {
                    Modifier.weight(1f)
                } else {
                    Modifier.defaultMinSize(minWidth = minKeyWidth)
                }
                ExtraKeyChip(
                    key = key,
                    isActive = isToggleActive,
                    compact = compact,
                    tightHorizontalPadding = fitsInRow,
                    onClick = { onKeyPress(key) },
                    modifier = itemModifier
                )
            }
        }
    }
}

@Composable
private fun ExtraKeyChip(
    key: ExtraKeySpec,
    isActive: Boolean,
    compact: Boolean,
    tightHorizontalPadding: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isModifier = key is ExtraKeySpec.ModifierToggle
    val isArrow = key == ExtraKeySpec.SpecialKey.ARROW_UP ||
        key == ExtraKeySpec.SpecialKey.ARROW_DOWN ||
        key == ExtraKeySpec.SpecialKey.ARROW_LEFT ||
        key == ExtraKeySpec.SpecialKey.ARROW_RIGHT
    val isChar = key is ExtraKeySpec.CharKey

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val targetContainer = when {
        isActive && isPressed -> TermuxKeyActivePressedBg
        isActive -> TermuxKeyActiveBg
        isPressed -> TermuxKeyPressedBg
        else -> TermuxKeyBg
    }
    val targetBorder = when {
        isActive -> RoxStatusWorking
        isPressed -> TermuxKeyPressedBorder
        else -> TermuxKeyBorder
    }
    val targetContent = when {
        isActive -> RoxStatusWorking
        isArrow || isChar -> RoxTextPrimary
        else -> TermuxWordText
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = tween(durationMillis = PRESS_ANIM_MS),
        label = "extra_key_container"
    )
    val borderColor by animateColorAsState(
        targetValue = targetBorder,
        animationSpec = tween(durationMillis = PRESS_ANIM_MS),
        label = "extra_key_border"
    )

    val fontSizeSp = when {
        isArrow -> if (compact) 14.sp else 15.sp
        isChar -> if (compact) 13.sp else 15.sp
        else -> if (compact) 10.sp else 11.sp
    }

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        contentColor = targetContent,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .height(if (compact) 34.dp else 40.dp)
            .semantics {
                role = Role.Button
                contentDescription = if (isActive) {
                    "${key.accessibilityLabel} aktif"
                } else {
                    key.accessibilityLabel
                }
                if (isModifier) {
                    selected = isActive
                }
            }
    ) {
        Box(
            modifier = Modifier
                .then(if (tightHorizontalPadding) Modifier.fillMaxWidth() else Modifier)
                .fillMaxHeight()
                .padding(horizontal = if (tightHorizontalPadding) 2.dp else 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = key.label,
                fontFamily = FontFamily.Monospace,
                fontSize = fontSizeSp,
                fontWeight = if (isActive || isModifier) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
            if (isModifier) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 3.dp)
                        .width(14.dp)
                        .height(2.dp)
                        .background(
                            color = if (isActive) RoxStatusWorking else Color.Transparent,
                            shape = RoundedCornerShape(1.dp)
                        )
                )
            }
        }
    }
}

private const val PRESS_ANIM_MS = 80
private val TermuxBarBg = Color(0xFF101318)
private val TermuxKeyBg = Color(0xFF191D24)
private val TermuxKeyPressedBg = Color(0xFF2B3240)
private val TermuxKeyBorder = Color(0xFF262C37)
private val TermuxKeyPressedBorder = Color(0xFF535E73)
private val TermuxKeyActiveBg = Color(0xFF16332D)
private val TermuxKeyActivePressedBg = Color(0xFF1D433B)
private val TermuxWordText = Color(0xFFD5DCE6)
