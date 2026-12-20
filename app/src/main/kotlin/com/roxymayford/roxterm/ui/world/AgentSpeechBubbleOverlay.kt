package com.roxymayford.roxterm.ui.world

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.ButlerMood
import com.roxymayford.roxterm.domain.model.ButlerSummary
import com.roxymayford.roxterm.ui.theme.GrowtopiaAmberAction
import com.roxymayford.roxterm.ui.theme.GrowtopiaAmberDeep
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleShadow
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimson
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldDeep
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphire
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxStatusIdle
import com.roxymayford.roxterm.ui.theme.RoxStatusWorking
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaHudLogic
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaStatusShapeIcon
import com.roxymayford.roxterm.ui.world.hud.StatusCueSpec
import com.roxymayford.roxterm.ui.world.tile.BoothSlot
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Snapshot transformasi kamera dunia yang dibaca secara tertunda pada fase Layout (`Modifier.offset`)
 * agar pergerakan kamera 60 fps tidak memicu rekomposisi pohon UI gelembung.
 */
class WorldCameraSnapshot {
    var cameraOriginX: Float = 0f
    var cameraOriginY: Float = 0f
    var worldScale: Float = 1f
    var zoomFactor: Float = 1f
    var viewportWidthPx: Float = 360f
    var viewportHeightPx: Float = 320f
    var shakeOffsetX: Float = 0f
    var shakeOffsetY: Float = 0f
}

/**
 * Mengembalikan pasangan warna bingkai dan simbol multi-isyarat aksesibilitas berdasarkan status agen.
 */
internal fun statusVisualCue(status: AgentStatus, isMissing: Boolean): Pair<Color, String> {
    if (isMissing || status == AgentStatus.OFFLINE) {
        return Pair(Color(0xFF687082), "OFF")
    }
    return when (status) {
        AgentStatus.IDLE -> Pair(RoxStatusIdle, "IDLE")
        AgentStatus.WORKING -> Pair(RoxStatusWorking, "WORK")
        AgentStatus.WAITING_APPROVAL -> Pair(RoxStatusApproval, "WAIT !")
        AgentStatus.ERROR -> Pair(RoxStatusError, "ERR x")
        AgentStatus.OFFLINE -> Pair(Color(0xFF687082), "OFF")
    }
}

/**
 * Lapisan gelembung percakapan komik/piksel putih ala Growtopia (`#F7F8FC`, tepi `#120D18`)
 * yang mengambang di atas booth masing-masing agen tanpa rekomposisi per frame 60 Hz.
 */
@Composable
fun AgentSpeechBubblesOverlay(
    nodes: List<WorldAgentNode>,
    activeBotSessionName: String?,
    focusedEmptyBooth: BoothSlot?,
    cameraSnapshot: WorldCameraSnapshot,
    frameTickProvider: () -> Long,
    reduceFlashing: Boolean,
    onBotTapped: (String) -> Unit,
    onEmptyBoothTapped: (BoothSlot) -> Unit,
    modifier: Modifier = Modifier,
    butlerSummary: ButlerSummary = ButlerSummary(),
    butlerX: Float? = null,
    butlerY: Float? = null,
    butlerXProvider: (() -> Float)? = null,
    butlerYProvider: (() -> Float)? = null,
    isButlerBubbleHidden: Boolean = false,
    onButlerTapped: () -> Unit = {},
    onHideButlerBubble: () -> Unit = {},
    outboxActiveAgents: Set<String> = emptySet()
) {
    val density = LocalDensity.current
    val maxBubbleWidthPx = with(density) { 164.dp.toPx() }
    val estimatedBubbleHeightPx = with(density) { 64.dp.toPx() }
    val bounceAmplitudePx = with(density) { 3.dp.toPx() }
    val headClearanceWorldPx = 56f

    val hasWaitingApproval = !reduceFlashing && (
        butlerSummary.overdueCount > 0 ||
            butlerSummary.agentAttentionCount > 0 ||
            nodes.any { !it.isSessionMissing && it.status == AgentStatus.WAITING_APPROVAL }
        )
    val waitingPulseState: State<Float>? = if (hasWaitingApproval) {
        val transition = rememberInfiniteTransition(label = "waitingBubblePulse")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "waitingBubblePulseValue"
        )
    } else {
        null
    }

    Box(modifier = modifier) {
        for (i in nodes.indices) {
            val node = nodes[i]
            val isFocused = node.sessionName == activeBotSessionName
            val isWaiting = !node.isSessionMissing && node.status == AgentStatus.WAITING_APPROVAL
            val cue = remember(node.status, node.isSessionMissing) {
                GrowtopiaHudLogic.resolveAgentStatusCue(node.status, node.isSessionMissing)
            }
            val lines = remember(node.lastLineSnippet, node.status, node.isSessionMissing) {
                WorldMovementMath.formatBubbleSnippetLines(
                    rawSnippet = node.lastLineSnippet,
                    fallbackStatus = node.status,
                    isMissing = node.isSessionMissing
                )
            }

            AgentSpeechBubbleCard(
                sessionName = node.sessionName,
                cue = cue,
                lines = lines,
                isFocused = isFocused,
                isWaiting = isWaiting,
                hasOutboxMarker = node.sessionName in outboxActiveAgents,
                reduceFlashing = reduceFlashing,
                waitingPulseState = if (isWaiting && !reduceFlashing) waitingPulseState else null,
                onClick = { onBotTapped(node.sessionName) },
                modifier = Modifier
                    .offset {
                        // Membaca frameTickProvider, cameraSnapshot, dan pulse di fase Layout (0 rekomposisi 60 Hz).
                        frameTickProvider()
                        val scale = cameraSnapshot.worldScale
                        val bounceOffsetY = if (isWaiting && !reduceFlashing) {
                            -((waitingPulseState?.value ?: 0f) * bounceAmplitudePx)
                        } else {
                            0f
                        }
                        val rawX = (node.pedestalX - cameraSnapshot.cameraOriginX) * scale +
                            cameraSnapshot.shakeOffsetX - (maxBubbleWidthPx * 0.5f)
                        val rawY = (node.pedestalY - headClearanceWorldPx - cameraSnapshot.cameraOriginY) * scale +
                            cameraSnapshot.shakeOffsetY - estimatedBubbleHeightPx + bounceOffsetY
                        if (cameraSnapshot.zoomFactor > 1.45f) {
                            // Saat zoom-in ke karakter, biarkan bubble bot di luar layar keluar viewport agar tidak menutupi Devil/mencuri tap.
                            IntOffset(x = rawX.roundToInt(), y = rawY.roundToInt())
                        } else {
                            val maxX = (cameraSnapshot.viewportWidthPx - maxBubbleWidthPx - 8f).coerceAtLeast(4f)
                            val maxY = (cameraSnapshot.viewportHeightPx - estimatedBubbleHeightPx - 8f).coerceAtLeast(4f)
                            IntOffset(
                                x = rawX.coerceIn(4f, maxX).roundToInt(),
                                y = rawY.coerceIn(4f, maxY).roundToInt()
                            )
                        }
                    }
                    .graphicsLayer {
                        if (cameraSnapshot.zoomFactor > 1.45f) {
                            frameTickProvider()
                            val sx = (node.pedestalX - cameraSnapshot.cameraOriginX) * cameraSnapshot.worldScale
                            val sy = (node.pedestalY - headClearanceWorldPx - cameraSnapshot.cameraOriginY) * cameraSnapshot.worldScale
                            val visible = sx in -48f..(cameraSnapshot.viewportWidthPx + 48f) &&
                                sy in -64f..(cameraSnapshot.viewportHeightPx + 64f)
                            alpha = if (visible) 1f else 0f
                        } else {
                            alpha = 1f
                        }
                    }
            )
        }

        if (focusedEmptyBooth != null) {
            EmptyBoothBubbleCard(
                booth = focusedEmptyBooth,
                onClick = { onEmptyBoothTapped(focusedEmptyBooth) },
                modifier = Modifier.offset {
                    frameTickProvider()
                    val scale = cameraSnapshot.worldScale
                    val rawX = (focusedEmptyBooth.x - cameraSnapshot.cameraOriginX) * scale - (maxBubbleWidthPx * 0.45f)
                    val rawY = (focusedEmptyBooth.y - 48f - cameraSnapshot.cameraOriginY) * scale - estimatedBubbleHeightPx
                    if (cameraSnapshot.zoomFactor > 1.45f) {
                        IntOffset(x = rawX.roundToInt(), y = rawY.roundToInt())
                    } else {
                        val maxX = (cameraSnapshot.viewportWidthPx - maxBubbleWidthPx - 8f).coerceAtLeast(4f)
                        val maxY = (cameraSnapshot.viewportHeightPx - estimatedBubbleHeightPx - 8f).coerceAtLeast(4f)
                        IntOffset(
                            x = rawX.coerceIn(4f, maxX).roundToInt(),
                            y = rawY.coerceIn(4f, maxY).roundToInt()
                        )
                    }
                }
            )
        }

        if (butlerX != null && butlerY != null && !isButlerBubbleHidden) {
            val butlerOverdue = butlerSummary.overdueCount > 0 || butlerSummary.agentAttentionCount > 0
            ButlerSpeechBubbleCard(
                summary = butlerSummary,
                reduceFlashing = reduceFlashing,
                pulseState = if (butlerOverdue && !reduceFlashing) waitingPulseState else null,
                onClick = onButlerTapped,
                onSwipeHide = onHideButlerBubble,
                modifier = Modifier
                    .offset {
                        frameTickProvider()
                        val scale = cameraSnapshot.worldScale
                        val bounceOffsetY = if (butlerOverdue && !reduceFlashing) {
                            -((waitingPulseState?.value ?: 0f) * bounceAmplitudePx)
                        } else {
                            0f
                        }
                        val liveButlerX = butlerXProvider?.invoke() ?: butlerX
                        val liveButlerY = butlerYProvider?.invoke() ?: butlerY
                        val rawX = (liveButlerX - cameraSnapshot.cameraOriginX) * scale +
                            cameraSnapshot.shakeOffsetX - (maxBubbleWidthPx * 0.5f)
                        val rawY = (liveButlerY - headClearanceWorldPx - cameraSnapshot.cameraOriginY) * scale +
                            cameraSnapshot.shakeOffsetY - estimatedBubbleHeightPx + bounceOffsetY
                        if (cameraSnapshot.zoomFactor > 1.45f) {
                            IntOffset(x = rawX.roundToInt(), y = rawY.roundToInt())
                        } else {
                            val maxX = (cameraSnapshot.viewportWidthPx - maxBubbleWidthPx - 8f).coerceAtLeast(4f)
                            val maxY = (cameraSnapshot.viewportHeightPx - estimatedBubbleHeightPx - 8f).coerceAtLeast(4f)
                            IntOffset(
                                x = rawX.coerceIn(4f, maxX).roundToInt(),
                                y = rawY.coerceIn(4f, maxY).roundToInt()
                            )
                        }
                    }
                    .graphicsLayer {
                        if (cameraSnapshot.zoomFactor > 1.45f) {
                            frameTickProvider()
                            val liveButlerX = butlerXProvider?.invoke() ?: butlerX
                            val liveButlerY = butlerYProvider?.invoke() ?: butlerY
                            val sx = (liveButlerX - cameraSnapshot.cameraOriginX) * cameraSnapshot.worldScale
                            val sy = (liveButlerY - headClearanceWorldPx - cameraSnapshot.cameraOriginY) * cameraSnapshot.worldScale
                            val visible = sx in -48f..(cameraSnapshot.viewportWidthPx + 48f) &&
                                sy in -64f..(cameraSnapshot.viewportHeightPx + 64f)
                            alpha = if (visible) 1f else 0f
                        } else {
                            alpha = 1f
                        }
                    }
            )
        }
    }
}

@Composable
private fun AgentSpeechBubbleCard(
    sessionName: String,
    cue: StatusCueSpec,
    lines: List<String>,
    isFocused: Boolean,
    isWaiting: Boolean,
    hasOutboxMarker: Boolean,
    reduceFlashing: Boolean,
    waitingPulseState: State<Float>?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val staticRimColor: Color? = when {
        isWaiting -> GrowtopiaAmberAction
        hasOutboxMarker -> GrowtopiaGoldBorder
        cue.shortBadge == "ERR x" -> GrowtopiaCrimsonDark
        cue.shortBadge == "WORK" -> RoxStatusWorking
        isFocused -> GrowtopiaSapphire
        else -> null
    }
    val outboxDescription = if (hasOutboxMarker) ", outbox siap" else ""
    val bubbleDescription = "$sessionName, status ${cue.semanticLabel}$outboxDescription: ${lines.joinToString(" ")}"

    Box(
        modifier = modifier
            .widthIn(min = 118.dp, max = 164.dp)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = bubbleDescription }
            .drawBehind {
                val tailHeightPx = 6.dp.toPx()
                val pulseFraction = waitingPulseState?.value ?: 0f
                val activeRim = when {
                    isWaiting && !reduceFlashing ->
                        GrowtopiaGoldBorder.copy(alpha = 0.55f + 0.45f * pulseFraction)
                    else -> staticRimColor
                }
                drawGrowtopiaWhiteBubbleWithTail(
                    tailHeightPx = tailHeightPx,
                    rimColor = activeRim
                )
            }
            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 12.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = sessionName,
                    color = cue.headerColorOnWhite,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.size(4.dp))
                Row(
                    modifier = Modifier
                        .background(cue.headerColorOnWhite.copy(alpha = 0.12f))
                        .border(1.dp, cue.headerColorOnWhite)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    GrowtopiaStatusShapeIcon(
                        shape = cue.shape,
                        color = cue.headerColorOnWhite,
                        size = 7.dp
                    )
                    Text(
                        text = cue.shortBadge,
                        color = cue.headerColorOnWhite,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        maxLines = 1
                    )
                }
            }
            if (hasOutboxMarker) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "[OUTBOX]",
                    color = GrowtopiaGoldTrim,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    maxLines = 1,
                    modifier = Modifier
                        .background(GrowtopiaAmberDeep)
                        .border(1.dp, GrowtopiaGoldBorder)
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
            Spacer(modifier = Modifier.height(3.dp))
            val visibleLines = lines.take(2)
            for (i in visibleLines.indices) {
                Text(
                    text = visibleLines[i],
                    color = GrowtopiaOutline,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = if (i == visibleLines.lastIndex) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EmptyBoothBubbleCard(
    booth: BoothSlot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .widthIn(min = 124.dp, max = 164.dp)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Pos kosong ${booth.title}. Ketuk untuk membuat agen baru."
            }
            .drawBehind {
                drawGrowtopiaWhiteBubbleWithTail(
                    tailHeightPx = 6.dp.toPx(),
                    rimColor = GrowtopiaGoldBorder
                )
            }
            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 12.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "[+] ${booth.title}",
                color = GrowtopiaAmberDeep,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Ketuk / ACT buat agen",
                color = GrowtopiaOutline,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ButlerSpeechBubbleCard(
    summary: ButlerSummary,
    reduceFlashing: Boolean,
    pulseState: State<Float>?,
    onClick: () -> Unit,
    onSwipeHide: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dismissThresholdPx = with(LocalDensity.current) { 56.dp.toPx() }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    val latestOnSwipeHide by rememberUpdatedState(onSwipeHide)
    val isAlerting = summary.overdueCount > 0 || summary.agentAttentionCount > 0
    val titleColor = when (summary.mood) {
        ButlerMood.DISAPPOINTED,
        ButlerMood.ALERT -> GrowtopiaCrimsonDark
        ButlerMood.BUSY -> GrowtopiaAmberDeep
        ButlerMood.PROUD,
        ButlerMood.CALM -> GrowtopiaEmeraldDeep
    }
    val staticRim = when (summary.mood) {
        ButlerMood.DISAPPOINTED,
        ButlerMood.ALERT -> GrowtopiaCrimson
        ButlerMood.PROUD -> GrowtopiaEmeraldDeep
        ButlerMood.BUSY,
        ButlerMood.CALM -> GrowtopiaGoldBorder
    }
    val headerTitle = when (summary.mood) {
        ButlerMood.DISAPPOINTED -> "[x] RATATOSKR Lv.${summary.level}"
        ButlerMood.ALERT -> "[!] RATATOSKR Lv.${summary.level}"
        ButlerMood.PROUD -> "[*] RATATOSKR Lv.${summary.level}"
        ButlerMood.BUSY,
        ButlerMood.CALM -> "RATATOSKR Lv.${summary.level}"
    }

    Box(
        modifier = modifier
            .widthIn(min = 124.dp, max = 164.dp)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .graphicsLayer {
                translationX = dragOffsetX
                alpha = (1f - (abs(dragOffsetX) / dismissThresholdPx) * 0.65f).coerceIn(0.25f, 1f)
            }
            .pointerInput(dismissThresholdPx) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragOffsetX += dragAmount
                    },
                    onDragEnd = {
                        if (abs(dragOffsetX) >= dismissThresholdPx) {
                            latestOnSwipeHide()
                        }
                        dragOffsetX = 0f
                    },
                    onDragCancel = {
                        dragOffsetX = 0f
                    }
                )
            }
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Butler Ratatoskr Level ${summary.level}: ${summary.headlineText}. Ketuk untuk membuka daftar tugas."
            }
            .drawBehind {
                val tailHeightPx = 6.dp.toPx()
                val pulseFraction = pulseState?.value ?: 0f
                val activeRim = if (isAlerting && !reduceFlashing) {
                    GrowtopiaCrimson.copy(alpha = 0.55f + 0.45f * pulseFraction)
                } else {
                    staticRim
                }
                drawGrowtopiaWhiteBubbleWithTail(
                    tailHeightPx = tailHeightPx,
                    rimColor = activeRim
                )
            }
            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 12.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = headerTitle,
                color = titleColor,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = summary.headlineText,
                color = GrowtopiaOutline,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun DrawScope.drawGrowtopiaWhiteBubbleWithTail(
    tailHeightPx: Float,
    rimColor: Color?
) {
    val w = size.width
    val bodyH = (size.height - tailHeightPx).coerceAtLeast(12f)
    if (w <= 0f || bodyH <= 0f) return

    val step = (2.dp.toPx()).roundToInt().coerceAtLeast(2).toFloat()

    // Bingkai luar gelap #120D18 bersudut terpotong piksel.
    drawRect(color = GrowtopiaOutline, topLeft = Offset(step, 0f), size = Size(w - step * 2f, bodyH))
    drawRect(color = GrowtopiaOutline, topLeft = Offset(0f, step), size = Size(w, bodyH - step * 2f))

    // Lapisan bevel putih & bayangan abu-biru (#AAB6C8) di tepi bawah-kanan sesuai look.png.
    val innerX = step
    val innerY = step
    val innerW = (w - step * 2f).coerceAtLeast(2f)
    val innerH = (bodyH - step * 2f).coerceAtLeast(2f)
    drawRect(color = GrowtopiaBubbleShadow, topLeft = Offset(innerX, innerY), size = Size(innerW, innerH))
    drawRect(
        color = GrowtopiaBubbleWhite,
        topLeft = Offset(innerX, innerY),
        size = Size((innerW - step).coerceAtLeast(2f), (innerH - step).coerceAtLeast(2f))
    )

    // Opsional garis penekanan status / fokus tanpa mengurangi kontras isi putih.
    if (rimColor != null && innerW > step * 4f && innerH > step * 4f) {
        drawRect(color = rimColor, topLeft = Offset(innerX, innerY), size = Size(innerW, step))
        drawRect(
            color = rimColor,
            topLeft = Offset(innerX, bodyH - step * 2f),
            size = Size(innerW, step)
        )
    }

    // Ekor penunjuk piksel putih ber-outline #120D18 mengarah ke kepala bot di tengah bawah.
    val tailCenterX = (w * 0.5f).roundToInt().toFloat()
    val stemHalfW = (step * 1.5f).roundToInt().toFloat()
    val tipHalfW = (step * 0.8f).roundToInt().coerceAtLeast(2).toFloat()
    val tailTop = bodyH - step
    val tailMidH = (tailHeightPx * 0.65f).coerceAtLeast(step)

    drawRect(
        color = GrowtopiaOutline,
        topLeft = Offset(tailCenterX - stemHalfW - step, tailTop),
        size = Size((stemHalfW + step) * 2f, tailMidH + step)
    )
    drawRect(
        color = GrowtopiaOutline,
        topLeft = Offset(tailCenterX - tipHalfW - step, tailTop + tailMidH),
        size = Size((tipHalfW + step) * 2f, (tailHeightPx + step - tailMidH).coerceAtLeast(step))
    )
    drawRect(
        color = GrowtopiaBubbleWhite,
        topLeft = Offset(tailCenterX - stemHalfW, tailTop - step),
        size = Size(stemHalfW * 2f, tailMidH + step)
    )
    drawRect(
        color = GrowtopiaBubbleWhite,
        topLeft = Offset(tailCenterX - tipHalfW, tailTop + tailMidH - step * 0.5f),
        size = Size(tipHalfW * 2f, step * 1.5f)
    )
}
