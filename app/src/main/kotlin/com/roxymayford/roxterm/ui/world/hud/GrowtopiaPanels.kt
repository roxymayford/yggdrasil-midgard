package com.roxymayford.roxterm.ui.world.hud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.ui.theme.GrowtopiaAmberAction
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimson
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodLight
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodMid
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import kotlin.math.roundToInt

/**
 * Margin non-regang 9-slice dalam piksel sumber `1x` sesuai kontrak `ATLAS_CONTRACT.md`.
 */
@Immutable
data class NineSliceMarginsPx(
    val left: Int = 4,
    val top: Int = 4,
    val right: Int = 4,
    val bottom: Int = 4
)

/**
 * Pasangan persegi panjang sumber dan tujuan untuk menggambar satu petak dari panel 9-slice.
 */
@Immutable
data class NineSlicePatch(
    val srcOffset: IntOffset,
    val srcSize: IntSize,
    val dstOffset: IntOffset,
    val dstSize: IntSize
)

/**
 * Bentuk ikon geometris untuk pengkodean ganda (*color + shape + text*) pada lencana status.
 */
enum class HudShapeKind {
    DIAMOND,
    TRIANGLE,
    CROSS,
    SQUARE
}

/**
 * Menghitung daftar petak 9-slice agar sudut piksel tetap tajam tanpa peregangan pada ukuran kanvas berapa pun.
 */
fun computeNineSliceDrawRects(
    srcOffset: IntOffset,
    srcSize: IntSize,
    margins: NineSliceMarginsPx,
    dstWidthPx: Int,
    dstHeightPx: Int,
    pixelScale: Int = 2
): List<NineSlicePatch> {
    if (srcSize.width <= 0 || srcSize.height <= 0 || dstWidthPx <= 0 || dstHeightPx <= 0) {
        return emptyList()
    }
    val safeScale = pixelScale.coerceAtLeast(1)
    val srcLeft = margins.left.coerceIn(0, srcSize.width / 2)
    val srcRight = margins.right.coerceIn(0, srcSize.width - srcLeft)
    val srcTop = margins.top.coerceIn(0, srcSize.height / 2)
    val srcBottom = margins.bottom.coerceIn(0, srcSize.height - srcTop)

    val srcCenterW = (srcSize.width - srcLeft - srcRight).coerceAtLeast(0)
    val srcCenterH = (srcSize.height - srcTop - srcBottom).coerceAtLeast(0)

    val rawDstLeft = srcLeft * safeScale
    val rawDstRight = srcRight * safeScale
    val horizontalTotal = rawDstLeft + rawDstRight
    val dstLeft = if (horizontalTotal > dstWidthPx && horizontalTotal > 0) {
        (dstWidthPx * rawDstLeft) / horizontalTotal
    } else {
        rawDstLeft
    }
    val dstRight = if (horizontalTotal > dstWidthPx && horizontalTotal > 0) {
        dstWidthPx - dstLeft
    } else {
        rawDstRight
    }
    val dstCenterW = (dstWidthPx - dstLeft - dstRight).coerceAtLeast(0)

    val rawDstTop = srcTop * safeScale
    val rawDstBottom = srcBottom * safeScale
    val verticalTotal = rawDstTop + rawDstBottom
    val dstTop = if (verticalTotal > dstHeightPx && verticalTotal > 0) {
        (dstHeightPx * rawDstTop) / verticalTotal
    } else {
        rawDstTop
    }
    val dstBottom = if (verticalTotal > dstHeightPx && verticalTotal > 0) {
        dstHeightPx - dstTop
    } else {
        rawDstBottom
    }
    val dstCenterH = (dstHeightPx - dstTop - dstBottom).coerceAtLeast(0)

    val srcX = intArrayOf(srcOffset.x, srcOffset.x + srcLeft, srcOffset.x + srcLeft + srcCenterW)
    val srcW = intArrayOf(srcLeft, srcCenterW, srcRight)
    val srcY = intArrayOf(srcOffset.y, srcOffset.y + srcTop, srcOffset.y + srcTop + srcCenterH)
    val srcH = intArrayOf(srcTop, srcCenterH, srcBottom)

    val dstX = intArrayOf(0, dstLeft, dstLeft + dstCenterW)
    val dstW = intArrayOf(dstLeft, dstCenterW, dstRight)
    val dstY = intArrayOf(0, dstTop, dstTop + dstCenterH)
    val dstH = intArrayOf(dstTop, dstCenterH, dstBottom)

    val patches = ArrayList<NineSlicePatch>(9)
    for (row in 0 until 3) {
        if (srcH[row] <= 0 || dstH[row] <= 0) continue
        for (col in 0 until 3) {
            if (srcW[col] <= 0 || dstW[col] <= 0) continue
            patches.add(
                NineSlicePatch(
                    srcOffset = IntOffset(srcX[col], srcY[row]),
                    srcSize = IntSize(srcW[col], srcH[row]),
                    dstOffset = IntOffset(dstX[col], dstY[row]),
                    dstSize = IntSize(dstW[col], dstH[row])
                )
            )
        }
    }
    return patches
}

/**
 * Panel berbingkai piksel bergaya Growtopia *Hell Kingdom* dengan sudut terpotong rapi,
 * sorotan bevel kiri-atas, paku keling sudut opsional, serta dukungan atlas 9-slice `FilterQuality.None`.
 */
@Composable
fun GrowtopiaFramePanel(
    modifier: Modifier = Modifier,
    containerColor: Color = GrowtopiaPanelBg,
    bevelColor: Color = GrowtopiaPanelBevel,
    highlightColor: Color = GrowtopiaPanelHighlight,
    shadowColor: Color = GrowtopiaOutline,
    borderColor: Color = GrowtopiaOutline,
    rivetColor: Color? = GrowtopiaGoldBorder,
    accentRimColor: Color? = null,
    nineSliceBitmap: ImageBitmap? = null,
    nineSliceSrcOffset: IntOffset = IntOffset.Zero,
    nineSliceSrcSize: IntSize? = null,
    nineSliceMargins: NineSliceMarginsPx = NineSliceMarginsPx(),
    contentPadding: PaddingValues = PaddingValues(10.dp),
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .drawBehind {
                if (nineSliceBitmap != null) {
                    val resolvedSrcSize = nineSliceSrcSize ?: IntSize(
                        nineSliceBitmap.width,
                        nineSliceBitmap.height
                    )
                    val stepScale = (2.dp.toPx()).roundToInt().coerceAtLeast(1)
                    val patches = computeNineSliceDrawRects(
                        srcOffset = nineSliceSrcOffset,
                        srcSize = resolvedSrcSize,
                        margins = nineSliceMargins,
                        dstWidthPx = size.width.roundToInt(),
                        dstHeightPx = size.height.roundToInt(),
                        pixelScale = stepScale
                    )
                    for (i in patches.indices) {
                        val p = patches[i]
                        drawImage(
                            image = nineSliceBitmap,
                            srcOffset = p.srcOffset,
                            srcSize = p.srcSize,
                            dstOffset = p.dstOffset,
                            dstSize = p.dstSize,
                            filterQuality = FilterQuality.None
                        )
                    }
                    if (accentRimColor != null) {
                        val rimPx = stepScale.toFloat()
                        drawRect(
                            color = accentRimColor,
                            topLeft = Offset(rimPx, rimPx),
                            size = Size(
                                (size.width - rimPx * 2f).coerceAtLeast(0f),
                                rimPx
                            )
                        )
                    }
                } else {
                    drawGrowtopiaPixelBevelFrame(
                        containerColor = containerColor,
                        bevelColor = bevelColor,
                        highlightColor = highlightColor,
                        shadowColor = shadowColor,
                        borderColor = borderColor,
                        rivetColor = rivetColor,
                        accentRimColor = accentRimColor
                    )
                }
            }
            .padding(contentPadding),
        content = content
    )
}

/**
 * Tombol taktil kayu/emas/obsidian ala Growtopia dengan target sentuh minimal `48.dp`,
 * efek tekan fisik `2.dp` pada fase Layout, pembalikan sorotan bevel saat ditekan, dan fokus D-Pad.
 */
@Composable
fun GrowtopiaWoodButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = GrowtopiaWoodMid,
    topHighlightColor: Color = GrowtopiaWoodLight,
    bottomShadowColor: Color = GrowtopiaWoodDark,
    borderColor: Color = GrowtopiaOutline,
    rivetColor: Color? = GrowtopiaGoldBorder,
    contentColor: Color = GrowtopiaBubbleWhite,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    accessibilityLabel: String? = null,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var isFocused by remember { mutableStateOf(false) }

    val resolvedContainer = if (enabled) containerColor else containerColor.copy(alpha = 0.45f)
    val resolvedTop = when {
        !enabled -> topHighlightColor.copy(alpha = 0.28f)
        isPressed -> bottomShadowColor
        else -> topHighlightColor
    }
    val resolvedBottom = when {
        !enabled -> bottomShadowColor.copy(alpha = 0.35f)
        isPressed -> topHighlightColor.copy(alpha = 0.45f)
        else -> bottomShadowColor
    }
    val resolvedContentColor = if (enabled) contentColor else contentColor.copy(alpha = 0.55f)
    val focusRim = if (isFocused) GrowtopiaGoldTrim else null

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .onFocusChanged { focusState -> isFocused = focusState.isFocused }
            .focusable(enabled = enabled, interactionSource = interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .semantics {
                if (accessibilityLabel != null) {
                    contentDescription = accessibilityLabel
                }
            }
            .offset {
                val pressShiftPx = if (enabled && isPressed) 2.dp.roundToPx() else 0
                IntOffset(0, pressShiftPx)
            }
            .drawBehind {
                drawGrowtopiaPixelBevelFrame(
                    containerColor = resolvedContainer,
                    bevelColor = if (enabled) bottomShadowColor else GrowtopiaPanelBg,
                    highlightColor = resolvedTop,
                    shadowColor = resolvedBottom,
                    borderColor = borderColor,
                    rivetColor = if (enabled) rivetColor else rivetColor?.copy(alpha = 0.35f),
                    accentRimColor = focusRim
                )
            }
            .padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides resolvedContentColor) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                content = content
            )
        }
    }
}

/**
 * Lencana penghitung bergaya permata (*gem counter*) Growtopia yang menampilkan jumlah agen daring,
 * total sesi, serta lencana perhatian/error dengan pengkodean ganda ikon + warna + teks.
 */
@Composable
fun GrowtopiaGemCounterBadge(
    onlineCount: Int,
    totalCount: Int,
    attentionCount: Int,
    modifier: Modifier = Modifier,
    errorCount: Int = 0
) {
    val gemFill = when {
        errorCount > 0 -> GrowtopiaCrimson
        attentionCount > 0 && onlineCount == 0 -> GrowtopiaGoldBorder
        onlineCount > 0 -> GrowtopiaEmeraldOnline
        else -> RoxTextSecondary
    }
    val gemRim = when {
        errorCount > 0 -> GrowtopiaAmberAction
        onlineCount > 0 -> GrowtopiaTealDark
        else -> GrowtopiaPanelBevel
    }
    val desc = buildString {
        append("$onlineCount dari $totalCount agen aktif")
        if (attentionCount > 0) append(", $attentionCount menunggu persetujuan")
        if (errorCount > 0) append(", $errorCount error")
    }

    GrowtopiaFramePanel(
        modifier = modifier.semantics { contentDescription = desc },
        containerColor = GrowtopiaSlotBg,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = GrowtopiaPanelHighlight,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        accentRimColor = if (attentionCount > 0) GrowtopiaGoldBorder.copy(alpha = 0.7f) else null,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Canvas(modifier = Modifier.size(14.dp)) {
                drawPixelGemIcon(fillColor = gemFill, shadowColor = gemRim)
            }
            GrowtopiaOutlinedPixelText(
                text = "$onlineCount/$totalCount",
                color = GrowtopiaBubbleWhite,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            if (attentionCount > 0) {
                GrowtopiaOutlinedPixelText(
                    text = "+$attentionCount",
                    color = GrowtopiaGoldBorder,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            if (errorCount > 0) {
                GrowtopiaOutlinedPixelText(
                    text = "!$errorCount",
                    color = GrowtopiaCrimson,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * Teks piksel berbingkai outline gelap `#120D18` yang tetap tajam dan terbaca di atas latar mana pun.
 * Salinan bayangan outline disembunyikan dari layanan aksesibilitas agar pembaca layar membaca teks satu kali.
 */
@Composable
fun GrowtopiaOutlinedPixelText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = GrowtopiaBubbleWhite,
    outlineColor: Color = GrowtopiaOutline,
    fontFamily: FontFamily = RoxPixelDisplayFamily,
    fontSize: TextUnit = 13.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    textAlign: TextAlign? = null,
    outlineOffset: Dp = 1.dp
) {
    Box(modifier = modifier) {
        if (outlineOffset > 0.dp) {
            val offsets = remember(outlineOffset) {
                listOf(
                    -outlineOffset to 0.dp,
                    outlineOffset to 0.dp,
                    0.dp to -outlineOffset,
                    0.dp to outlineOffset,
                    outlineOffset to outlineOffset
                )
            }
            for (i in offsets.indices) {
                val (dx, dy) = offsets[i]
                Text(
                    text = text,
                    color = outlineColor,
                    fontFamily = fontFamily,
                    fontSize = fontSize,
                    fontWeight = fontWeight,
                    maxLines = maxLines,
                    overflow = overflow,
                    textAlign = textAlign,
                    modifier = Modifier
                        .offset(x = dx, y = dy)
                        .clearAndSetSemantics {}
                )
            }
        }
        Text(
            text = text,
            color = color,
            fontFamily = fontFamily,
            fontSize = fontSize,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = overflow,
            textAlign = textAlign
        )
    }
}

/**
 * Ikon geometris piksel untuk mendampingi teks dan warna status agar ramah buta warna.
 */
@Composable
fun GrowtopiaStatusShapeIcon(
    shape: HudShapeKind,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 10.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val unit = (this.size.minDimension / 5f).coerceAtLeast(1f)
        when (shape) {
            HudShapeKind.DIAMOND -> {
                drawRect(color, Offset(2f * unit, 0f), Size(unit, unit))
                drawRect(color, Offset(1f * unit, 1f * unit), Size(3f * unit, unit))
                drawRect(color, Offset(0f, 2f * unit), Size(5f * unit, unit))
                drawRect(color, Offset(1f * unit, 3f * unit), Size(3f * unit, unit))
                drawRect(color, Offset(2f * unit, 4f * unit), Size(unit, unit))
            }
            HudShapeKind.TRIANGLE -> {
                drawRect(color, Offset(2f * unit, 0f), Size(unit, unit))
                drawRect(color, Offset(1f * unit, 1f * unit), Size(3f * unit, unit))
                drawRect(color, Offset(1f * unit, 2f * unit), Size(3f * unit, unit))
                drawRect(color, Offset(0f, 3f * unit), Size(5f * unit, unit * 1.5f))
            }
            HudShapeKind.CROSS -> {
                drawRect(color, Offset(0f, 0f), Size(unit * 1.5f, unit * 1.5f))
                drawRect(color, Offset(3.5f * unit, 0f), Size(unit * 1.5f, unit * 1.5f))
                drawRect(color, Offset(1.5f * unit, 1.5f * unit), Size(2f * unit, 2f * unit))
                drawRect(color, Offset(0f, 3.5f * unit), Size(unit * 1.5f, unit * 1.5f))
                drawRect(color, Offset(3.5f * unit, 3.5f * unit), Size(unit * 1.5f, unit * 1.5f))
            }
            HudShapeKind.SQUARE -> {
                drawRect(color, Offset(0.5f * unit, 0.5f * unit), Size(4f * unit, 4f * unit))
            }
        }
    }
}

private fun DrawScope.drawGrowtopiaPixelBevelFrame(
    containerColor: Color,
    bevelColor: Color,
    highlightColor: Color,
    shadowColor: Color,
    borderColor: Color,
    rivetColor: Color?,
    accentRimColor: Color?
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val step = (2.dp.toPx()).roundToInt().coerceAtLeast(2).toFloat()
    if (w <= step * 4f || h <= step * 4f) {
        drawRect(color = borderColor, topLeft = Offset.Zero, size = Size(w, h))
        return
    }

    // Garis tepi luar #120D18 berpotongan sudut 1 langkah piksel (tanpa lengkungan buram).
    drawRect(color = borderColor, topLeft = Offset(step, 0f), size = Size(w - step * 2f, h))
    drawRect(color = borderColor, topLeft = Offset(0f, step), size = Size(w, h - step * 2f))

    // Lapisan bevel dasar di dalam outline.
    val innerX = step
    val innerY = step
    val innerW = w - step * 2f
    val innerH = h - step * 2f
    drawRect(color = bevelColor, topLeft = Offset(innerX, innerY), size = Size(innerW, innerH))

    // Sorotan kiri-atas (cahaya global 225 derajat) dan bayangan kanan-bawah.
    drawRect(color = highlightColor, topLeft = Offset(innerX, innerY), size = Size(innerW, step))
    drawRect(color = highlightColor, topLeft = Offset(innerX, innerY), size = Size(step, innerH))
    drawRect(color = shadowColor, topLeft = Offset(innerX, h - step * 2f), size = Size(innerW, step))
    drawRect(color = shadowColor, topLeft = Offset(w - step * 2f, innerY), size = Size(step, innerH))

    if (accentRimColor != null) {
        drawRect(color = accentRimColor, topLeft = Offset(innerX, innerY), size = Size(innerW, step))
        drawRect(color = accentRimColor, topLeft = Offset(innerX, h - step * 2f), size = Size(innerW, step))
        drawRect(color = accentRimColor, topLeft = Offset(innerX, innerY), size = Size(step, innerH))
        drawRect(color = accentRimColor, topLeft = Offset(w - step * 2f, innerY), size = Size(step, innerH))
    }

    // Bidang isi utama panel.
    val bodyInset = step * 2f
    val bodyW = (w - bodyInset * 2f).coerceAtLeast(0f)
    val bodyH = (h - bodyInset * 2f).coerceAtLeast(0f)
    if (bodyW > 0f && bodyH > 0f) {
        drawRect(
            color = containerColor,
            topLeft = Offset(bodyInset, bodyInset),
            size = Size(bodyW, bodyH)
        )
    }

    // 4 paku keling sudut piksel emas/kayu sesuai art/out/ui_preview/look.png.
    if (rivetColor != null && bodyW >= step * 4f && bodyH >= step * 4f) {
        val rivetSize = (step * 1.5f).roundToInt().toFloat()
        val pad = bodyInset + step * 0.5f
        drawRect(color = rivetColor, topLeft = Offset(pad, pad), size = Size(rivetSize, rivetSize))
        drawRect(
            color = rivetColor,
            topLeft = Offset(w - pad - rivetSize, pad),
            size = Size(rivetSize, rivetSize)
        )
        drawRect(
            color = rivetColor,
            topLeft = Offset(pad, h - pad - rivetSize),
            size = Size(rivetSize, rivetSize)
        )
        drawRect(
            color = rivetColor,
            topLeft = Offset(w - pad - rivetSize, h - pad - rivetSize),
            size = Size(rivetSize, rivetSize)
        )
    }
}

private fun DrawScope.drawPixelGemIcon(fillColor: Color, shadowColor: Color) {
    val u = (size.minDimension / 7f).coerceAtLeast(1f)
    // Outline berlian gelap.
    drawRect(GrowtopiaOutline, Offset(2f * u, 0f), Size(3f * u, u))
    drawRect(GrowtopiaOutline, Offset(1f * u, 1f * u), Size(5f * u, u))
    drawRect(GrowtopiaOutline, Offset(0f, 2f * u), Size(7f * u, 2f * u))
    drawRect(GrowtopiaOutline, Offset(1f * u, 4f * u), Size(5f * u, u))
    drawRect(GrowtopiaOutline, Offset(2f * u, 5f * u), Size(3f * u, u))
    drawRect(GrowtopiaOutline, Offset(3f * u, 6f * u), Size(1f * u, u))

    // Isi permata + bayangan bawah + kilau putih kiri-atas.
    drawRect(fillColor, Offset(2f * u, 1f * u), Size(3f * u, u))
    drawRect(fillColor, Offset(1f * u, 2f * u), Size(5f * u, 2f * u))
    drawRect(shadowColor, Offset(2f * u, 4f * u), Size(3f * u, u))
    drawRect(shadowColor, Offset(3f * u, 5f * u), Size(1f * u, u))
    drawRect(GrowtopiaBubbleWhite, Offset(2f * u, 2f * u), Size(1f * u, 1f * u))
}
