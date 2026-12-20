package com.roxymayford.roxterm.ui.world.input

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.ui.theme.RoxAccentCrimson
import com.roxymayford.roxterm.ui.theme.RoxBorderSubtle
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxStatusWorking
import com.roxymayford.roxterm.ui.theme.RoxSurface
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.world.FishingPhase
import com.roxymayford.roxterm.ui.world.WorldAgentNode
import com.roxymayford.roxterm.ui.world.render.AtlasRect
import com.roxymayford.roxterm.ui.world.render.LoadedUiAtlas
import com.roxymayford.roxterm.ui.world.tile.BoothSlot
import kotlin.math.roundToInt

/**
 * Konteks visual tombol `ACT` yang menentukan label singkat serta warna sorotan kontekstual.
 */
@Immutable
private data class ActTargetVisual(
    val label: String,
    val subtitle: String,
    val highlighted: Boolean,
    val borderColor: Color,
    val containerColor: Color
)

/**
 * Overlay kontrol sentuh multitouch bergaya *Growtopia* untuk platformer samping:
 * gugus kiri (`◀`, `▼`, `▶`) dan gugus kanan (`JUMP`, `ACT`) dipisah ke dalam dua `pointerInput`
 * independen sehingga pemain dapat menahan jalan sambil melompat atau menekan `ACT` bersamaan.
 */
@Composable
fun GrowtopiaControlsOverlay(
    inputController: PlatformerInputController,
    nearbyBot: WorldAgentNode?,
    nearbyEmptyBooth: BoothSlot?,
    isPlayerAtDoor: Boolean,
    activeDoorSessionName: String?,
    leftHandedDpad: Boolean,
    isLandscape: Boolean,
    uiAtlas: LoadedUiAtlas? = null,
    onActionTriggered: () -> Unit,
    onHapticTick: () -> Unit = {},
    modifier: Modifier = Modifier,
    isNearButler: Boolean = false,
    isNearYggdrasil: Boolean = false,
    isNearErebus: Boolean = false,
    isPlayerGrabbed: Boolean = false,
    fishingPhase: FishingPhase = FishingPhase.IDLE,
    isFishSurging: Boolean = false,
    isNearFishingRack: Boolean = false,
    hasFishingRod: Boolean = false,
    isHoldingFishingRod: Boolean = false,
    heldFishName: String? = null,
    isNearDining: Boolean = false,
    isNearLakeShore: Boolean = false,
    isLakeFrozen: Boolean = false
) {
    val actVisual = remember(
        nearbyBot,
        nearbyEmptyBooth,
        isPlayerAtDoor,
        activeDoorSessionName,
        isNearButler,
        isNearYggdrasil,
        isNearErebus,
        isPlayerGrabbed,
        fishingPhase,
        isFishSurging,
        isNearFishingRack,
        hasFishingRod,
        isHoldingFishingRod,
        heldFishName,
        isNearDining,
        isNearLakeShore,
        isLakeFrozen
    ) {
        resolveActTargetVisual(
            nearbyBot = nearbyBot,
            nearbyEmptyBooth = nearbyEmptyBooth,
            isPlayerAtDoor = isPlayerAtDoor,
            activeDoorSessionName = activeDoorSessionName,
            isNearButler = isNearButler,
            isNearYggdrasil = isNearYggdrasil,
            isNearErebus = isNearErebus,
            isPlayerGrabbed = isPlayerGrabbed,
            fishingPhase = fishingPhase,
            isFishSurging = isFishSurging,
            isNearFishingRack = isNearFishingRack,
            hasFishingRod = hasFishingRod,
            isHoldingFishingRod = isHoldingFishingRod,
            heldFishName = heldFishName,
            isNearDining = isNearDining,
            isNearLakeShore = isNearLakeShore,
            isLakeFrozen = isLakeFrozen
        )
    }

    val containerBg = if (isLandscape) Color.Transparent else Color(0xDC0B0D14)
    val borderColor = if (isLandscape) Color.Transparent else RoxBorderSubtle

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = containerBg,
        border = if (isLandscape) null else androidx.compose.foundation.BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = if (isLandscape) 10.dp else 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            if (!leftHandedDpad) {
                DirectionCluster(
                    inputController = inputController,
                    uiAtlas = uiAtlas,
                    onHapticTick = onHapticTick
                )
                ActionCluster(
                    inputController = inputController,
                    actVisual = actVisual,
                    uiAtlas = uiAtlas,
                    onActionTriggered = onActionTriggered,
                    onHapticTick = onHapticTick
                )
            } else {
                ActionCluster(
                    inputController = inputController,
                    actVisual = actVisual,
                    uiAtlas = uiAtlas,
                    onActionTriggered = onActionTriggered,
                    onHapticTick = onHapticTick
                )
                DirectionCluster(
                    inputController = inputController,
                    uiAtlas = uiAtlas,
                    onHapticTick = onHapticTick
                )
            }
        }
    }
}

@Composable
private fun DirectionCluster(
    inputController: PlatformerInputController,
    uiAtlas: LoadedUiAtlas?,
    onHapticTick: () -> Unit
) {
    val density = LocalDensity.current
    val moveBtnW = 56.dp
    val downBtnW = 48.dp
    val btnH = 56.dp
    val gap = 4.dp

    val moveWpx = with(density) { moveBtnW.toPx() }
    val downWpx = with(density) { downBtnW.toPx() }
    val btnHpx = with(density) { btnH.toPx() }
    val gapPx = with(density) { gap.toPx() }

    val leftPressed = remember { mutableStateOf(false) }
    val downPressed = remember { mutableStateOf(false) }
    val rightPressed = remember { mutableStateOf(false) }
    val latestHaptic = rememberUpdatedState(onHapticTick)

    val downStart = moveWpx + gapPx
    val downEnd = downStart + downWpx
    val rightStart = downEnd + gapPx
    val rightEnd = rightStart + moveWpx

    Row(
        modifier = Modifier
            .pointerInput(inputController) {
                try {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            var nextLeft = false
                            var nextDown = false
                            var nextRight = false
                            val changes = event.changes
                            for (i in changes.indices) {
                                val change = changes[i]
                                if (!change.pressed) continue
                                val px = change.position.x
                                val py = change.position.y
                                if (py in 0f..btnHpx) {
                                    when {
                                        px in 0f..moveWpx -> {
                                            nextLeft = true
                                            change.consume()
                                        }
                                        px in downStart..downEnd -> {
                                            nextDown = true
                                            change.consume()
                                        }
                                        px in rightStart..rightEnd -> {
                                            nextRight = true
                                            change.consume()
                                        }
                                    }
                                }
                            }
                            if (leftPressed.value != nextLeft) {
                                leftPressed.value = nextLeft
                                inputController.setActionHeld(GameAction.MOVE_LEFT, nextLeft)
                                if (nextLeft) latestHaptic.value()
                            }
                            if (downPressed.value != nextDown) {
                                downPressed.value = nextDown
                                inputController.setActionHeld(GameAction.MOVE_DOWN, nextDown)
                                if (nextDown) latestHaptic.value()
                            }
                            if (rightPressed.value != nextRight) {
                                rightPressed.value = nextRight
                                inputController.setActionHeld(GameAction.MOVE_RIGHT, nextRight)
                                if (nextRight) latestHaptic.value()
                            }
                        }
                    }
                } finally {
                    leftPressed.value = false
                    downPressed.value = false
                    rightPressed.value = false
                    inputController.setActionHeld(GameAction.MOVE_LEFT, false)
                    inputController.setActionHeld(GameAction.MOVE_DOWN, false)
                    inputController.setActionHeld(GameAction.MOVE_RIGHT, false)
                }
            },
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PixelControlButton(
            label = "◀",
            description = "Jalan ke kiri",
            width = moveBtnW,
            height = btnH,
            isPressed = leftPressed.value,
            accentBorder = RoxBorderSubtle,
            normalFill = Color(0xFF1A2030),
            pressedFill = Color(0xFF333F5E),
            uiAtlas = uiAtlas,
            atlasButtonKey = "dpad_left"
        )
        PixelControlButton(
            label = "▼",
            description = "Turun melewati platform",
            width = downBtnW,
            height = btnH,
            isPressed = downPressed.value,
            accentBorder = RoxBorderSubtle,
            normalFill = Color(0xFF171B28),
            pressedFill = Color(0xFF2D354C),
            uiAtlas = null,
            atlasButtonKey = null
        )
        PixelControlButton(
            label = "▶",
            description = "Jalan ke kanan",
            width = moveBtnW,
            height = btnH,
            isPressed = rightPressed.value,
            accentBorder = RoxBorderSubtle,
            normalFill = Color(0xFF1A2030),
            pressedFill = Color(0xFF333F5E),
            uiAtlas = uiAtlas,
            atlasButtonKey = "dpad_right"
        )
    }
}

@Composable
private fun ActionCluster(
    inputController: PlatformerInputController,
    actVisual: ActTargetVisual,
    uiAtlas: LoadedUiAtlas?,
    onActionTriggered: () -> Unit,
    onHapticTick: () -> Unit
) {
    val density = LocalDensity.current
    val btnW = 68.dp
    val btnH = 56.dp
    val gap = 6.dp

    val btnWpx = with(density) { btnW.toPx() }
    val btnHpx = with(density) { btnH.toPx() }
    val gapPx = with(density) { gap.toPx() }

    val jumpPressed = remember { mutableStateOf(false) }
    val actPressed = remember { mutableStateOf(false) }
    val latestActionCallback = rememberUpdatedState(onActionTriggered)
    val latestHaptic = rememberUpdatedState(onHapticTick)

    val actStart = btnWpx + gapPx
    val actEnd = actStart + btnWpx

    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (actVisual.highlighted) {
            Text(
                text = actVisual.subtitle,
                color = actVisual.borderColor,
                fontFamily = RoxPixelDisplayFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            modifier = Modifier
                .pointerInput(inputController) {
                    try {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                var nextJump = false
                                var nextAct = false
                                val changes = event.changes
                                for (i in changes.indices) {
                                    val change = changes[i]
                                    if (!change.pressed) continue
                                    val px = change.position.x
                                    val py = change.position.y
                                    if (py in 0f..btnHpx) {
                                        when {
                                            px in 0f..btnWpx -> {
                                                nextJump = true
                                                change.consume()
                                            }
                                            px in actStart..actEnd -> {
                                                nextAct = true
                                                change.consume()
                                            }
                                        }
                                    }
                                }
                                if (jumpPressed.value != nextJump) {
                                    jumpPressed.value = nextJump
                                    inputController.setActionHeld(GameAction.JUMP, nextJump)
                                    if (nextJump) latestHaptic.value()
                                }
                                if (actPressed.value != nextAct) {
                                    actPressed.value = nextAct
                                    inputController.setActionHeld(GameAction.ACTION, nextAct)
                                    if (nextAct) {
                                        latestActionCallback.value()
                                    }
                                }
                            }
                        }
                    } finally {
                        jumpPressed.value = false
                        actPressed.value = false
                        inputController.setActionHeld(GameAction.JUMP, false)
                        inputController.setActionHeld(GameAction.ACTION, false)
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PixelControlButton(
                label = "JUMP",
                description = "Lompat",
                width = btnW,
                height = btnH,
                isPressed = jumpPressed.value,
                accentBorder = Color(0xFF54A8FF),
                normalFill = Color(0xFF1F3868),
                pressedFill = Color(0xFF3360AE),
                uiAtlas = uiAtlas,
                atlasButtonKey = "btn_jump"
            )
            PixelControlButton(
                label = actVisual.label,
                description = "Aksi kontekstual terhadap Bot, Pintu, atau Bilik",
                width = btnW,
                height = btnH,
                isPressed = actPressed.value,
                accentBorder = actVisual.borderColor,
                normalFill = actVisual.containerColor,
                pressedFill = actVisual.borderColor.copy(alpha = 0.42f),
                uiAtlas = if (actVisual.highlighted) null else uiAtlas,
                atlasButtonKey = "btn_act"
            )
        }
    }
}

@Composable
private fun PixelControlButton(
    label: String,
    description: String,
    width: Dp,
    height: Dp,
    isPressed: Boolean,
    accentBorder: Color,
    normalFill: Color,
    pressedFill: Color,
    uiAtlas: LoadedUiAtlas?,
    atlasButtonKey: String?
) {
    val buttonSpec = if (atlasButtonKey != null) uiAtlas?.spec?.buttons?.get(atlasButtonKey) else null
    val sheetBitmap = uiAtlas?.sheetBitmap
    val frameRect: AtlasRect? = if (buttonSpec != null && sheetBitmap != null) {
        if (isPressed) buttonSpec.pressed else buttonSpec.normal
    } else {
        null
    }

    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .semantics {
                contentDescription = description
                role = Role.Button
            }
            .then(
                if (frameRect != null && sheetBitmap != null) {
                    Modifier.drawBehind {
                        drawImage(
                            image = sheetBitmap,
                            srcOffset = IntOffset(frameRect.x, frameRect.y),
                            srcSize = IntSize(frameRect.w, frameRect.h),
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            filterQuality = FilterQuality.None
                        )
                    }
                } else {
                    Modifier
                        .background(if (isPressed) pressedFill else normalFill, shape)
                        .border(if (isPressed) 2.dp else 1.5.dp, accentBorder, shape)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (frameRect == null) {
            val usePixelFont = label.all { it.code < 128 }
            Text(
                text = label,
                color = if (isPressed) Color.White else RoxTextPrimary,
                fontFamily = if (usePixelFont) RoxPixelDisplayFamily else FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = if (label.length <= 2) 18.sp else 13.sp,
                maxLines = 1
            )
        }
    }
}

private fun resolveActTargetVisual(
    nearbyBot: WorldAgentNode?,
    nearbyEmptyBooth: BoothSlot?,
    isPlayerAtDoor: Boolean,
    activeDoorSessionName: String?,
    isNearButler: Boolean = false,
    isNearYggdrasil: Boolean = false,
    isNearErebus: Boolean = false,
    isPlayerGrabbed: Boolean = false,
    fishingPhase: FishingPhase = FishingPhase.IDLE,
    isFishSurging: Boolean = false,
    isNearFishingRack: Boolean = false,
    hasFishingRod: Boolean = false,
    isHoldingFishingRod: Boolean = false,
    heldFishName: String? = null,
    isNearDining: Boolean = false,
    isNearLakeShore: Boolean = false,
    isLakeFrozen: Boolean = false
): ActTargetVisual {
    if (isPlayerGrabbed) {
        return ActTargetVisual(
            label = "LEPAS!",
            subtitle = "TAP / TAHAN!",
            highlighted = true,
            borderColor = RoxStatusError,
            containerColor = Color(0xFF6B1424)
        )
    }
    if (fishingPhase == FishingPhase.FIGHTING) {
        return if (isFishSurging) {
            ActTargetVisual(
                label = "ULUR!",
                subtitle = "Lepas! Ikan Mengamuk!",
                highlighted = true,
                borderColor = RoxStatusError,
                containerColor = Color(0xFF7D1420)
            )
        } else {
            ActTargetVisual(
                label = "TAHAN",
                subtitle = "Tahan/Lepas Jaga Zona",
                highlighted = true,
                borderColor = Color(0xFF7BF08C),
                containerColor = Color(0xFF17452B)
            )
        }
    }
    if (fishingPhase == FishingPhase.BITE) {
        return ActTargetVisual(
            label = "TARIK!",
            subtitle = "Ikan Menyambar!",
            highlighted = true,
            borderColor = Color(0xFFFFC82E),
            containerColor = Color(0xFF8C1D2C)
        )
    }
    if (fishingPhase == FishingPhase.CASTING || fishingPhase == FishingPhase.WAITING) {
        return ActTargetVisual(
            label = "BATAL",
            subtitle = "Menunggu Ikan...",
            highlighted = true,
            borderColor = Color(0xFF54A8FF),
            containerColor = Color(0xFF173654)
        )
    }
    if (isPlayerAtDoor && activeDoorSessionName != null) {
        val isMissing = nearbyBot?.sessionName == activeDoorSessionName && nearbyBot.isSessionMissing
        return ActTargetVisual(
            label = if (isMissing) "REVIVE" else "DOOR",
            subtitle = if (isMissing) "Hidupkan $activeDoorSessionName" else "Masuk PTY: $activeDoorSessionName",
            highlighted = true,
            borderColor = if (isMissing) RoxStatusApproval else Color(0xFFFFC82E),
            containerColor = if (isMissing) Color(0xFF3A2910) else Color(0xFF4A1B28)
        )
    }
    if (nearbyBot != null) {
        val borderColor = when {
            nearbyBot.isSessionMissing -> RoxStatusApproval
            nearbyBot.status == AgentStatus.WAITING_APPROVAL -> RoxStatusApproval
            nearbyBot.status == AgentStatus.ERROR -> RoxStatusError
            else -> RoxStatusWorking
        }
        return ActTargetVisual(
            label = if (nearbyBot.isSessionMissing) "FIX" else "ACT",
            subtitle = nearbyBot.sessionName,
            highlighted = true,
            borderColor = borderColor,
            containerColor = RoxAccentCrimson.copy(alpha = 0.78f)
        )
    }
    if (nearbyEmptyBooth != null) {
        return ActTargetVisual(
            label = "+NEW",
            subtitle = nearbyEmptyBooth.title,
            highlighted = true,
            borderColor = Color(0xFFFFC82E),
            containerColor = Color(0xFF352814)
        )
    }
    if (isNearButler) {
        return ActTargetVisual(
            label = "TODO",
            subtitle = "Ratatoskr",
            highlighted = true,
            borderColor = Color(0xFFFFC82E),
            containerColor = Color(0xFF2B1D42)
        )
    }
    if (isNearYggdrasil) {
        return ActTargetVisual(
            label = "TREE",
            subtitle = "Yggdrasil",
            highlighted = true,
            borderColor = Color(0xFF7BF08C),
            containerColor = Color(0xFF1C3D42)
        )
    }
    if (isNearErebus) {
        return ActTargetVisual(
            label = "VAULT",
            subtitle = "Erebus",
            highlighted = true,
            borderColor = Color(0xFF8F5CE6),
            containerColor = Color(0xFF2B1D42)
        )
    }
    if (isNearFishingRack && (!hasFishingRod || isHoldingFishingRod)) {
        return ActTargetVisual(
            label = if (!hasFishingRod) "AMBIL" else "TARUH",
            subtitle = "Rak Pancingan",
            highlighted = true,
            borderColor = Color(0xFFFFC82E),
            containerColor = Color(0xFF3E2916)
        )
    }
    if (isNearDining && heldFishName != null) {
        return ActTargetVisual(
            label = "BERI",
            subtitle = "Taruh $heldFishName",
            highlighted = true,
            borderColor = Color(0xFF7BF08C),
            containerColor = Color(0xFF173B28)
        )
    }
    if (isNearLakeShore && isHoldingFishingRod) {
        return if (isLakeFrozen) {
            ActTargetVisual(
                label = "BEKU",
                subtitle = "Danau Beku",
                highlighted = true,
                borderColor = Color(0xFFA8E2FF),
                containerColor = Color(0xFF1A344D)
            )
        } else {
            ActTargetVisual(
                label = "MANCING",
                subtitle = "Lempar Kail",
                highlighted = true,
                borderColor = Color(0xFF54A8FF),
                containerColor = Color(0xFF15365C)
            )
        }
    }
    return ActTargetVisual(
        label = "ACT",
        subtitle = "",
        highlighted = false,
        borderColor = RoxBorderSubtle,
        containerColor = RoxSurface
    )
}
