package com.roxymayford.roxterm.ui.terminal

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.roxymayford.roxterm.audio.LocalRoxSfx
import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Logika murni tanpa dependensi Android untuk gestur tarik-sembunyi/tarik-tampil dan pemilihan
 * klip animasi popup Erebus di atas bilah tombol tambahan (`ExtraKeysBar`).
 */
internal object TerminalErebusPeekLogic {

    /**
     * Membatasi perpindahan seret vertikal `translationY` agar hanya bergeser sedikit ke atas
     * ([maxUpOvershootPx] negatif) dan tidak melampaui jarak sembunyi penuh ([hiddenOffsetPx]).
     */
    fun clampDragOffsetPx(
        rawOffsetPx: Float,
        maxUpOvershootPx: Float,
        hiddenOffsetPx: Float
    ): Float {
        val safeMin = minOf(maxUpOvershootPx, hiddenOffsetPx)
        val safeMax = maxOf(maxUpOvershootPx, hiddenOffsetPx)
        return rawOffsetPx.coerceIn(safeMin, safeMax)
    }

    /**
     * Menentukan apakah gestur seret/lempar ke bawah cukup jauh atau cepat untuk menyembunyikan
     * popup Erebus ke balik `ExtraKeysBar`.
     */
    fun shouldHideAfterDrag(
        dragOffsetPx: Float,
        velocityYPxPerSec: Float,
        hideThresholdPx: Float,
        flingHideVelocityPxPerSec: Float = 450f,
        minFlingOffsetPx: Float = 8f
    ): Boolean {
        return dragOffsetPx >= hideThresholdPx ||
            (velocityYPxPerSec >= flingHideVelocityPxPerSec && dragOffsetPx >= minFlingOffsetPx)
    }

    /**
     * Menentukan apakah gestur ketuk/tarik ke atas pada tab penanda harus memunculkan kembali
     * popup Erebus dari balik `ExtraKeysBar`.
     */
    fun shouldRevealAfterDrag(
        dragDeltaPx: Float,
        velocityYPxPerSec: Float,
        revealThresholdPx: Float,
        flingRevealVelocityPxPerSec: Float = -380f
    ): Boolean {
        return dragDeltaPx <= -revealThresholdPx ||
            (velocityYPxPerSec <= flingRevealVelocityPxPerSec && dragDeltaPx <= -4f)
    }

    /**
     * Memilih klip animasi `erebus_npc` berdasarkan prioritas transfer aktif, sapaan interaksi,
     * notifikasi Outbox, dan status koneksi PTY.
     */
    fun resolveErebusAnimationName(
        activeTransferCount: Int,
        hasOutboxNotification: Boolean,
        isGreeting: Boolean,
        isOffline: Boolean
    ): String = when {
        activeTransferCount > 0 -> "working"
        isGreeting -> "greet"
        hasOutboxNotification -> "ready"
        isOffline -> "offline"
        else -> "idle"
    }
}

/**
 * Popup karakter pixel-art **Erebus** (Penjaga Brankas Outbox) yang muncul mengintip dari balik
 * bilah keyboard keycaps (`ExtraKeysBar`) di pojok kanan bawah area terminal.
 *
 * - Ketuk Erebus untuk langsung membuka Brankas Outbox.
 * - Geser (*swipe*) ke bawah untuk menyembunyikan Erebus kembali ke balik bilah keycaps.
 * - Saat tersembunyi, tab ungu mungil tetap tersedia di sudut kanan bawah untuk mengetuk atau
 *   menggeser ke atas agar Erebus muncul kembali.
 */
@Composable
fun TerminalErebusPeekPopup(
    erebusAtlas: LoadedCharacterAtlas?,
    isHidden: Boolean,
    onHiddenChanged: (Boolean) -> Unit,
    onOpenOutbox: () -> Unit,
    isLandscape: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    activeTransferCount: Int = 0,
    hasOutboxNotification: Boolean = false,
    isOffline: Boolean = false
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val playSfx = LocalRoxSfx.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val latestOnHiddenChanged by rememberUpdatedState(onHiddenChanged)
    val latestOnOpenOutbox by rememberUpdatedState(onOpenOutbox)

    val spriteSize = if (isLandscape) 56.dp else 72.dp
    val tuckBehindBar = if (isLandscape) 12.dp else 16.dp
    val peekVisibleHeight = spriteSize - tuckBehindBar
    val tuckPx = with(density) { tuckBehindBar.toPx() }
    val hiddenOffsetPx = with(density) { (peekVisibleHeight + 10.dp).toPx() }
    val hideThresholdPx = with(density) { (peekVisibleHeight * 0.42f).toPx() }
    val revealThresholdPx = with(density) { 14.dp.toPx() }
    val maxUpOvershootPx = with(density) { -8.dp.toPx() }

    val initialOffset = remember { if (!isHidden && reducedMotion) 0f else hiddenOffsetPx }
    val offsetY = remember { Animatable(initialOffset) }
    var lastTargetHidden by remember { mutableStateOf<Boolean?>(if (isHidden) true else null) }
    var isGreeting by remember { mutableStateOf(false) }
    val animElapsedMs = remember { mutableLongStateOf(0L) }

    var isLifecycleStarted by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isLifecycleStarted = true
                Lifecycle.Event.ON_STOP -> isLifecycleStarted = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(isHidden, hiddenOffsetPx, reducedMotion) {
        val target = if (isHidden) hiddenOffsetPx else 0f
        val transitionChanged = lastTargetHidden != isHidden
        lastTargetHidden = isHidden
        if (reducedMotion || (!transitionChanged && isHidden)) {
            offsetY.snapTo(target)
        } else if (isHidden) {
            offsetY.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = HIDE_ANIM_MS, easing = FastOutLinearInEasing)
            )
        } else {
            offsetY.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.68f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    LaunchedEffect(isGreeting) {
        if (isGreeting) {
            delay(GREET_DURATION_MS)
            isGreeting = false
        }
    }

    val animName = TerminalErebusPeekLogic.resolveErebusAnimationName(
        activeTransferCount = activeTransferCount,
        hasOutboxNotification = hasOutboxNotification,
        isGreeting = isGreeting,
        isOffline = isOffline
    )

    LaunchedEffect(erebusAtlas, animName, isHidden, reducedMotion, isLifecycleStarted) {
        animElapsedMs.longValue = 0L
        if (reducedMotion || isHidden || !isLifecycleStarted) return@LaunchedEffect
        val clip = erebusAtlas?.atlas?.animations?.get(animName)
            ?: erebusAtlas?.atlas?.animations?.get("idle")
            ?: return@LaunchedEffect
        if (clip.frames.size <= 1) return@LaunchedEffect
        val durations = clip.durationsMs
        val fallbackMs = (1000f / clip.fps.coerceAtLeast(1f)).roundToInt().coerceAtLeast(32)
        var stepIdx = 0
        while (true) {
            val stepMs = if (stepIdx < durations.size && durations[stepIdx] > 0) {
                durations[stepIdx].toLong()
            } else {
                fallbackMs.toLong()
            }
            delay(stepMs)
            animElapsedMs.longValue += stepMs
            stepIdx = (stepIdx + 1) % clip.frames.size
        }
    }

    val revealErebus: () -> Unit = {
        playSfx(SfxId.KEY_TICK)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        isGreeting = true
        latestOnHiddenChanged(false)
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.BottomEnd
    ) {
        val visibleInteractModifier = if (!isHidden) {
            Modifier
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            playSfx(SfxId.KEY_TICK)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            isGreeting = true
                            latestOnOpenOutbox()
                        }
                    )
                }
                .pointerInput(hiddenOffsetPx, hideThresholdPx, maxUpOvershootPx, reducedMotion) {
                    val velocityTracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            velocityTracker.resetTracking()
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val clamped = TerminalErebusPeekLogic.clampDragOffsetPx(
                                rawOffsetPx = offsetY.value + dragAmount,
                                maxUpOvershootPx = maxUpOvershootPx,
                                hiddenOffsetPx = hiddenOffsetPx
                            )
                            coroutineScope.launch {
                                offsetY.snapTo(clamped)
                            }
                        },
                        onDragEnd = {
                            val velocityY = velocityTracker.calculateVelocity().y
                            val hide = TerminalErebusPeekLogic.shouldHideAfterDrag(
                                dragOffsetPx = offsetY.value,
                                velocityYPxPerSec = velocityY,
                                hideThresholdPx = hideThresholdPx
                            )
                            if (hide) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestOnHiddenChanged(true)
                            } else {
                                coroutineScope.launch {
                                    if (reducedMotion) {
                                        offsetY.snapTo(0f)
                                    } else {
                                        offsetY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.65f,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        )
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            coroutineScope.launch {
                                if (reducedMotion) {
                                    offsetY.snapTo(0f)
                                } else {
                                    offsetY.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = 0.65f,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                }
                            }
                        }
                    )
                }
                .semantics {
                    role = Role.Button
                    contentDescription = "Erebus Outbox. Ketuk untuk membuka file, geser ke bawah untuk menyembunyikan."
                }
        } else {
            Modifier
        }

        Box(
            modifier = Modifier
                .padding(end = 8.dp)
                .size(spriteSize)
                .then(visibleInteractModifier)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = offsetY.value + tuckPx
                    }
            ) {
                val glowOuter = when {
                    hasOutboxNotification -> GlowOutboxOuter
                    activeTransferCount > 0 -> GlowTransferOuter
                    else -> GlowVoidOuter
                }
                val glowInner = when {
                    hasOutboxNotification -> GlowOutboxInner
                    activeTransferCount > 0 -> GlowTransferInner
                    else -> GlowVoidInner
                }
                val glowCenter = Offset(size.width * 0.5f, size.height * 0.52f)
                drawCircle(color = glowOuter, radius = size.minDimension * 0.44f, center = glowCenter)
                drawCircle(color = glowInner, radius = size.minDimension * 0.30f, center = glowCenter)

                if (erebusAtlas != null) {
                    val atlas = erebusAtlas.atlas
                    val clip = atlas.animations[animName] ?: atlas.animations["idle"]
                    val frameIndex = if (clip != null) {
                        SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs.longValue)
                    } else {
                        0
                    }
                    val col = frameIndex % atlas.columns
                    val row = frameIndex / atlas.columns
                    drawImage(
                        image = erebusAtlas.bodySheet,
                        srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight),
                        srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(
                            size.width.roundToInt().coerceAtLeast(1),
                            size.height.roundToInt().coerceAtLeast(1)
                        ),
                        filterQuality = FilterQuality.None
                    )
                } else {
                    drawErebusProceduralFallback(this)
                }
            }
        }

        AnimatedVisibility(
            visible = isHidden,
            enter = fadeIn(tween(durationMillis = if (reducedMotion) 0 else 180)),
            exit = fadeOut(tween(durationMillis = if (reducedMotion) 0 else 120)),
            modifier = Modifier.align(Alignment.BottomEnd)
        ) {
            ErebusRestorePeekHandle(
                hasOutboxNotification = hasOutboxNotification,
                revealThresholdPx = revealThresholdPx,
                onReveal = revealErebus
            )
        }
    }
}

@Composable
private fun ErebusRestorePeekHandle(
    hasOutboxNotification: Boolean,
    revealThresholdPx: Float,
    onReveal: () -> Unit
) {
    val latestOnReveal by rememberUpdatedState(onReveal)
    val tabShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
    val borderColor = if (hasOutboxNotification) GrowtopiaGoldTrim else ErebusEdgeLavender
    val chevronColor = if (hasOutboxNotification) GrowtopiaGoldTrim else ErebusEyeWhite

    Box(
        modifier = Modifier
            .padding(end = 14.dp)
            .size(width = 48.dp, height = 28.dp)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { latestOnReveal() })
            }
            .pointerInput(revealThresholdPx) {
                val velocityTracker = VelocityTracker()
                var cumulativeDragY = 0f
                var triggered = false
                detectVerticalDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                        cumulativeDragY = 0f
                        triggered = false
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        cumulativeDragY += dragAmount
                        if (!triggered && cumulativeDragY <= -revealThresholdPx) {
                            triggered = true
                            latestOnReveal()
                        }
                    },
                    onDragEnd = {
                        if (!triggered) {
                            val velocityY = velocityTracker.calculateVelocity().y
                            if (TerminalErebusPeekLogic.shouldRevealAfterDrag(
                                    dragDeltaPx = cumulativeDragY,
                                    velocityYPxPerSec = velocityY,
                                    revealThresholdPx = revealThresholdPx
                                )
                            ) {
                                triggered = true
                                latestOnReveal()
                            }
                        }
                    }
                )
            }
            .semantics {
                role = Role.Button
                contentDescription = "Tampilkan kembali popup Erebus Outbox"
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 11.dp)
                .clip(tabShape)
                .background(ErebusHandleBg)
                .border(width = 1.dp, color = borderColor, shape = tabShape),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(width = 10.dp, height = 6.dp)) {
                val ux = (size.width / 5f).coerceAtLeast(1f)
                val uy = (size.height / 3f).coerceAtLeast(1f)
                drawRect(chevronColor, Offset(2f * ux, 0f), Size(ux, uy))
                drawRect(chevronColor, Offset(ux, uy), Size(3f * ux, uy))
                drawRect(chevronColor, Offset(0f, 2f * uy), Size(ux, uy))
                drawRect(chevronColor, Offset(4f * ux, 2f * uy), Size(ux, uy))
            }
        }
    }
}

private fun drawErebusProceduralFallback(drawScope: DrawScope) {
    val w = drawScope.size.width
    val h = drawScope.size.height
    drawScope.drawRect(ErebusOutlineDark, Offset(w * 0.30f, h * 0.25f), Size(w * 0.40f, h * 0.72f))
    drawScope.drawRect(ErebusBodyPurple, Offset(w * 0.33f, h * 0.28f), Size(w * 0.34f, h * 0.66f))
    drawScope.drawRect(ErebusEdgeLavender, Offset(w * 0.33f, h * 0.28f), Size(w * 0.06f, h * 0.62f))
    drawScope.drawRect(ErebusEyeWhite, Offset(w * 0.38f, h * 0.38f), Size(w * 0.08f, h * 0.09f))
    drawScope.drawRect(ErebusEyeWhite, Offset(w * 0.54f, h * 0.38f), Size(w * 0.08f, h * 0.09f))
}

private const val HIDE_ANIM_MS = 200
private const val GREET_DURATION_MS = 450L

private val GlowVoidOuter = Color(0x1F8F5CE6)
private val GlowVoidInner = Color(0x368F5CE6)
private val GlowOutboxOuter = Color(0x28FFC82E)
private val GlowOutboxInner = Color(0x47FFC82E)
private val GlowTransferOuter = Color(0x2652999B)
private val GlowTransferInner = Color(0x4252999B)
private val ErebusHandleBg = Color(0xEB2B1D42)
private val ErebusOutlineDark = Color(0xFF120D18)
private val ErebusBodyPurple = Color(0xFF5E3696)
private val ErebusEdgeLavender = Color(0xFF8F5CE6)
private val ErebusEyeWhite = Color(0xFFF7F8FC)
