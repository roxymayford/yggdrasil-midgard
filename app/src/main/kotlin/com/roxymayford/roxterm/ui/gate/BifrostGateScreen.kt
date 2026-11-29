package com.roxymayford.roxterm.ui.gate

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.roxymayford.roxterm.BuildConfig
import com.roxymayford.roxterm.audio.LocalRoxSfx
import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.midgard.kernel.KernelStatus
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimson
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaHudScrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodLight
import com.roxymayford.roxterm.ui.theme.MidgardEarthBark
import com.roxymayford.roxterm.ui.theme.MidgardForestDeep
import com.roxymayford.roxterm.ui.theme.MidgardLeafBright
import com.roxymayford.roxterm.ui.theme.MidgardMossGreen
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxStatusIdle
import com.roxymayford.roxterm.ui.theme.RoxTermTheme
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaStatusShapeIcon
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import com.roxymayford.roxterm.ui.world.hud.HudShapeKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Rute stateful untuk gerbang awal **Bifröst Gate** yang memberi pilihan masuk ke
 * **Yggdrasil (SSH)** atau **Midgard (Notebook Offline)**.
 */
@Composable
fun BifrostGateRoute(
    gatePreferencesDataStore: GatePreferencesDataStore,
    connectionState: ConnectionState,
    kernelStatus: KernelStatus = KernelStatus.STOPPED,
    reducedMotionEnabled: Boolean = false,
    hapticsEnabled: Boolean = true,
    allowAutoEnter: Boolean,
    onConsumeAutoEnter: () -> Unit,
    onNavigateToYggdrasil: () -> Unit,
    onNavigateToMidgard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val loadedPreferences by gatePreferencesDataStore.preferencesFlow
        .collectAsStateWithLifecycle(initialValue = null)
    var evaluatedInitialAutoEnter by remember { mutableStateOf(false) }

    val latestOnConsume by rememberUpdatedState(onConsumeAutoEnter)
    val latestOnYggdrasil by rememberUpdatedState(onNavigateToYggdrasil)
    val latestOnMidgard by rememberUpdatedState(onNavigateToMidgard)

    LaunchedEffect(loadedPreferences, allowAutoEnter) {
        val prefs = loadedPreferences ?: return@LaunchedEffect
        if (evaluatedInitialAutoEnter || !allowAutoEnter) {
            return@LaunchedEffect
        }
        evaluatedInitialAutoEnter = true
        when (resolveInitialGateAutoNavigation(prefs)) {
            GateRealm.YGGDRASIL.route -> {
                latestOnConsume()
                latestOnYggdrasil()
            }
            GateRealm.MIDGARD.route -> {
                latestOnConsume()
                latestOnMidgard()
            }
            else -> Unit
        }
    }

    BifrostGateScreen(
        preferences = loadedPreferences ?: GatePreferencesState(),
        connectionState = connectionState,
        kernelStatus = kernelStatus,
        reducedMotionEnabled = reducedMotionEnabled,
        hapticsEnabled = hapticsEnabled,
        onEnterYggdrasil = {
            scope.launch {
                gatePreferencesDataStore.setLastRealm(GateRealm.YGGDRASIL)
            }
            onNavigateToYggdrasil()
        },
        onEnterMidgard = {
            scope.launch {
                gatePreferencesDataStore.setLastRealm(GateRealm.MIDGARD)
            }
            onNavigateToMidgard()
        },
        onToggleAutoEnter = { enabled ->
            scope.launch {
                gatePreferencesDataStore.setAutoEnterLastRealm(enabled)
            }
        },
        modifier = modifier
    )
}

/**
 * Layar **Bifröst Gate** *stateless* bergaya Growtopia pixel art untuk memilih dunia tujuan.
 */
@Composable
fun BifrostGateScreen(
    preferences: GatePreferencesState,
    connectionState: ConnectionState,
    onEnterYggdrasil: () -> Unit,
    onEnterMidgard: () -> Unit,
    onToggleAutoEnter: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    kernelStatus: KernelStatus = KernelStatus.STOPPED,
    reducedMotionEnabled: Boolean = false,
    hapticsEnabled: Boolean = true
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val playSfx = LocalRoxSfx.current
    val portalSheet = remember(context) { loadGatePortalsBitmap(context) }

    var portalFrame by remember { mutableIntStateOf(0) }
    LaunchedEffect(reducedMotionEnabled) {
        if (reducedMotionEnabled) {
            portalFrame = 0
            return@LaunchedEffect
        }
        while (isActive) {
            delay(PORTAL_FRAME_DURATION_MS)
            portalFrame = (portalFrame + 1) % PORTAL_FRAME_COUNT
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(GrowtopiaOutline)
    ) {
        BifrostGatePixelBackdrop(modifier = Modifier.fillMaxSize())

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                BifrostGateTitleHeader()

                YggdrasilPortalCard(
                    connectionState = connectionState,
                    isLastSelected = preferences.lastRealm == GateRealm.YGGDRASIL,
                    portalSheet = portalSheet,
                    portalFrame = portalFrame,
                    onEnter = {
                        if (hapticsEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        playSfx(SfxId.DOOR_ENTER)
                        onEnterYggdrasil()
                    }
                )

                MidgardPortalCard(
                    kernelStatus = kernelStatus,
                    isLastSelected = preferences.lastRealm == GateRealm.MIDGARD,
                    portalSheet = portalSheet,
                    portalFrame = portalFrame,
                    onEnter = {
                        if (hapticsEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        playSfx(SfxId.DOOR_ENTER)
                        onEnterMidgard()
                    }
                )

                GateAutoEnterCard(
                    preferences = preferences,
                    onToggleAutoEnter = { enabled ->
                        if (hapticsEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        playSfx(if (enabled) SfxId.TOGGLE_ON else SfxId.TOGGLE_OFF)
                        onToggleAutoEnter(enabled)
                    }
                )

                Text(
                    text = "Mode tunggal: masuk ke satu dunia otomatis mematikan proses dunia lainnya agar hemat RAM.",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun BifrostGateTitleHeader() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        GrowtopiaOutlinedPixelText(
            text = "BIFRÖST GATE",
            color = GrowtopiaGoldTrim,
            outlineColor = GrowtopiaOutline,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            outlineOffset = 2.dp
        )
        GrowtopiaFramePanel(
            containerColor = GrowtopiaSlotBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = null,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)
        ) {
            GrowtopiaOutlinedPixelText(
                text = "PILIH DUNIA • YGG v${BuildConfig.VERSION_NAME.removeSuffix("-debug")}",
                color = GrowtopiaGoldBorder,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun YggdrasilPortalCard(
    connectionState: ConnectionState,
    isLastSelected: Boolean,
    portalSheet: ImageBitmap?,
    portalFrame: Int,
    onEnter: () -> Unit
) {
    val (statusLabel, statusShape, statusColor) = when (connectionState) {
        is ConnectionState.Connected -> Triple(
            "SSH ONLINE • ${connectionState.hostLabel}",
            HudShapeKind.DIAMOND,
            GrowtopiaEmeraldOnline
        )
        is ConnectionState.Connecting -> Triple(
            "MENGHUBUNGKAN SSH...",
            HudShapeKind.TRIANGLE,
            GrowtopiaGoldBorder
        )
        is ConnectionState.Reconnecting -> Triple(
            "MENYAMBUNG ULANG #${connectionState.attempt}",
            HudShapeKind.TRIANGLE,
            RoxStatusApproval
        )
        is ConnectionState.Failed -> Triple(
            "SSH TERPUTUS",
            HudShapeKind.CROSS,
            RoxStatusError
        )
        else -> Triple(
            "ONLINE VIA SSH • TAILSCALE / VPS",
            HudShapeKind.SQUARE,
            RoxStatusIdle
        )
    }

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = GrowtopiaHudScrim,
        bevelColor = GrowtopiaWoodDark,
        highlightColor = GrowtopiaCrimson,
        borderColor = GrowtopiaOutline,
        rivetColor = GrowtopiaGoldBorder,
        accentRimColor = GrowtopiaCrimson.copy(alpha = 0.7f),
        contentPadding = PaddingValues(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GatePortalSprite(
                        sheetBitmap = portalSheet,
                        portalRow = 0,
                        frameIndex = portalFrame,
                        fallbackPrimaryColor = GrowtopiaCrimson,
                        fallbackCoreColor = GrowtopiaGoldTrim
                    )
                    GrowtopiaOutlinedPixelText(
                        text = "YGGDRASIL (SSH)",
                        color = GrowtopiaGoldTrim,
                        fontSize = 16.sp
                    )
                }
                if (isLastSelected) {
                    LastRealmPill(accentColor = GrowtopiaGoldBorder)
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GrowtopiaStatusShapeIcon(shape = statusShape, color = statusColor, size = 10.dp)
                Text(
                    text = statusLabel,
                    color = RoxTextPrimary,
                    fontFamily = RoxPixelDisplayFamily,
                    fontSize = 11.sp
                )
            }

            Text(
                text = "Masuk ke Login Growtopia, Dunia 2D Agent Control Room, terminal tmux penuh, Browser Localhost, dan Inbox/Outbox SSH.",
                color = RoxTextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )

            GrowtopiaWoodButton(
                onClick = onEnter,
                modifier = Modifier.fillMaxWidth(),
                containerColor = GrowtopiaCrimsonDark,
                topHighlightColor = GrowtopiaCrimson,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = GrowtopiaGoldBorder,
                accessibilityLabel = "Masuk ke Yggdrasil SSH"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "MASUK YGGDRASIL (SSH)",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun MidgardPortalCard(
    kernelStatus: KernelStatus,
    isLastSelected: Boolean,
    portalSheet: ImageBitmap?,
    portalFrame: Int,
    onEnter: () -> Unit
) {
    val (statusLabel, statusShape, statusColor) = when (kernelStatus) {
        KernelStatus.BUSY -> Triple("100% OFFLINE • KERNEL BUSY", HudShapeKind.TRIANGLE, RoxStatusApproval)
        KernelStatus.IDLE -> Triple("100% OFFLINE • KERNEL IDLE", HudShapeKind.DIAMOND, MidgardLeafBright)
        KernelStatus.STARTING -> Triple("100% OFFLINE • MEMUAT PYTHON", HudShapeKind.TRIANGLE, GrowtopiaGoldBorder)
        KernelStatus.DEAD -> Triple("100% OFFLINE • KERNEL PERLU RESTART", HudShapeKind.CROSS, RoxStatusError)
        KernelStatus.STOPPED -> Triple("100% OFFLINE • SIAGA HEMAT RAM", HudShapeKind.SQUARE, GrowtopiaEmeraldOnline)
    }

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = GrowtopiaHudScrim,
        bevelColor = MidgardEarthBark,
        highlightColor = MidgardMossGreen,
        borderColor = GrowtopiaOutline,
        rivetColor = MidgardLeafBright,
        accentRimColor = MidgardLeafBright.copy(alpha = 0.7f),
        contentPadding = PaddingValues(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GatePortalSprite(
                        sheetBitmap = portalSheet,
                        portalRow = 1,
                        frameIndex = portalFrame,
                        fallbackPrimaryColor = MidgardMossGreen,
                        fallbackCoreColor = MidgardLeafBright
                    )
                    GrowtopiaOutlinedPixelText(
                        text = "MIDGARD (NOTEBOOK)",
                        color = MidgardLeafBright,
                        fontSize = 16.sp
                    )
                }
                if (isLastSelected) {
                    LastRealmPill(accentColor = MidgardLeafBright)
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GrowtopiaStatusShapeIcon(
                    shape = statusShape,
                    color = statusColor,
                    size = 10.dp
                )
                Text(
                    text = statusLabel,
                    color = RoxTextPrimary,
                    fontFamily = RoxPixelDisplayFamily,
                    fontSize = 11.sp
                )
            }

            Text(
                text = "Notebook Python 3.10 lokal langsung di HP tanpa internet: numpy, pandas, scipy, scikit-learn, matplotlib, seaborn.",
                color = RoxTextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )

            GrowtopiaWoodButton(
                onClick = onEnter,
                modifier = Modifier.fillMaxWidth(),
                containerColor = MidgardForestDeep,
                topHighlightColor = MidgardLeafBright,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = MidgardLeafBright,
                accessibilityLabel = "Masuk ke Midgard Notebook Offline"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "MASUK MIDGARD (OFFLINE)",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun GateAutoEnterCard(
    preferences: GatePreferencesState,
    onToggleAutoEnter: (Boolean) -> Unit
) {
    val lastLabel = when (preferences.lastRealm) {
        GateRealm.YGGDRASIL -> "Yggdrasil (SSH)"
        GateRealm.MIDGARD -> "Midgard (Notebook)"
        null -> "Belum ada"
    }

    GrowtopiaFramePanel(
        modifier = Modifier.fillMaxWidth(),
        containerColor = GrowtopiaPanelBg,
        bevelColor = GrowtopiaPanelBevel,
        highlightColor = GrowtopiaPanelHighlight,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Langsung masuk ke dunia terakhir",
                    color = RoxTextPrimary,
                    fontFamily = RoxPixelDisplayFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Pilihan terakhir: $lastLabel",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
            Switch(
                checked = preferences.autoEnterLastRealm,
                onCheckedChange = onToggleAutoEnter,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = GrowtopiaOutline,
                    checkedTrackColor = MidgardLeafBright,
                    uncheckedThumbColor = GrowtopiaWoodLight,
                    uncheckedTrackColor = GrowtopiaSlotBg
                )
            )
        }
    }
}

@Composable
private fun LastRealmPill(accentColor: Color) {
    GrowtopiaFramePanel(
        containerColor = GrowtopiaSlotBg,
        bevelColor = GrowtopiaOutline,
        highlightColor = accentColor,
        borderColor = GrowtopiaOutline,
        rivetColor = null,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = "TERAKHIR",
            color = accentColor,
            fontFamily = RoxPixelDisplayFamily,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun GatePortalSprite(
    sheetBitmap: ImageBitmap?,
    portalRow: Int,
    frameIndex: Int,
    fallbackPrimaryColor: Color,
    fallbackCoreColor: Color
) {
    if (sheetBitmap != null) {
        Canvas(modifier = Modifier.size(44.dp)) {
            val dstW = size.width.roundToInt().coerceAtLeast(PORTAL_FRAME_PX)
            val dstH = size.height.roundToInt().coerceAtLeast(PORTAL_FRAME_PX)
            drawImage(
                image = sheetBitmap,
                srcOffset = IntOffset(
                    x = (frameIndex % PORTAL_FRAME_COUNT) * PORTAL_FRAME_PX,
                    y = portalRow * PORTAL_FRAME_PX
                ),
                srcSize = IntSize(width = PORTAL_FRAME_PX, height = PORTAL_FRAME_PX),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(width = dstW, height = dstH),
                filterQuality = FilterQuality.None
            )
        }
    } else {
        PortalGlyphIcon(primaryColor = fallbackPrimaryColor, coreColor = fallbackCoreColor)
    }
}

@Composable
private fun PortalGlyphIcon(primaryColor: Color, coreColor: Color) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val u = (size.minDimension / 6f).coerceAtLeast(2f)
        drawRect(GrowtopiaOutline, Offset(1f * u, 0f), Size(4f * u, 6f * u))
        drawRect(GrowtopiaOutline, Offset(0f, 1f * u), Size(6f * u, 4f * u))
        drawRect(primaryColor, Offset(1f * u, 1f * u), Size(4f * u, 4f * u))
        drawRect(coreColor, Offset(2f * u, 2f * u), Size(2f * u, 2f * u))
    }
}

@Composable
private fun BifrostGatePixelBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val bands = arrayOf(
            Color(0xFF120D18),
            Color(0xFF191326),
            Color(0xFF211A2E),
            Color(0xFF1B2732),
            Color(0xFF132E2D)
        )
        val bandH = h / bands.size
        for (i in bands.indices) {
            drawRect(
                color = bands[i],
                topLeft = Offset(0f, i * bandH),
                size = Size(w, bandH + 2f)
            )
        }
        val stripH = (h * 0.03f).coerceAtLeast(6f)
        val centerY = h * 0.5f
        drawRect(GrowtopiaCrimson.copy(alpha = 0.14f), Offset(0f, centerY - stripH), Size(w, stripH))
        drawRect(GrowtopiaGoldBorder.copy(alpha = 0.12f), Offset(0f, centerY), Size(w, stripH))
        drawRect(MidgardMossGreen.copy(alpha = 0.16f), Offset(0f, centerY + stripH), Size(w, stripH))
        SpacerPixelDots(w = w, h = h)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.SpacerPixelDots(w: Float, h: Float) {
    val dotSize = 4f
    val xs = floatArrayOf(0.12f, 0.28f, 0.44f, 0.67f, 0.84f, 0.91f)
    val ys = floatArrayOf(0.10f, 0.22f, 0.14f, 0.18f, 0.09f, 0.27f)
    for (i in xs.indices) {
        drawRect(
            color = GrowtopiaGoldTrim.copy(alpha = 0.25f),
            topLeft = Offset(w * xs[i], h * ys[i]),
            size = Size(dotSize, dotSize)
        )
    }
}

private fun loadGatePortalsBitmap(context: Context): ImageBitmap? {
    return runCatching {
        context.assets.open(GATE_PORTALS_ASSET_PATH).use { stream ->
            BitmapFactory.decodeStream(stream)?.asImageBitmap()
        }
    }.getOrNull()
}

private const val GATE_PORTALS_ASSET_PATH = "ui/gate_portals_sheet.png"
private const val PORTAL_FRAME_PX = 32
private const val PORTAL_FRAME_COUNT = 4
private const val PORTAL_FRAME_DURATION_MS = 180L

@Preview(showBackground = true, widthDp = 390, heightDp = 780)
@Composable
private fun BifrostGateScreenPreview() {
    RoxTermTheme {
        BifrostGateScreen(
            preferences = GatePreferencesState(
                lastRealm = GateRealm.MIDGARD,
                autoEnterLastRealm = false
            ),
            connectionState = ConnectionState.Disconnected,
            kernelStatus = KernelStatus.STOPPED,
            onEnterYggdrasil = {},
            onEnterMidgard = {},
            onToggleAutoEnter = {}
        )
    }
}
