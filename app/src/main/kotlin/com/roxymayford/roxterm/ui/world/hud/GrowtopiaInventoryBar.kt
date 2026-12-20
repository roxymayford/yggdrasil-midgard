package com.roxymayford.roxterm.ui.world.hud

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.domain.model.GrowtopiaInventorySlot
import com.roxymayford.roxterm.domain.model.WorldInventoryState
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldDeep
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphire
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphireLight
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.world.render.LoadedInventoryItemsAtlas
import kotlin.math.roundToInt

/**
 * Mode tampilan kotak Inventory bergaya Growtopia:
 * - [HIDDEN]: Tersembunyi penuh dengan hanya menyisakan tab panah kecil (`▲`) seperti Erebus di Terminal.
 * - [HOTBAR]: Bilah slot cepat satu baris dengan panah naik (`▲` buka grid) & panah turun (`▼` sembunyikan).
 * - [EXPANDED]: Laci grid tas penuh bergaya Growtopia tanpa teks penjelasan berlebih.
 */
enum class InventoryBarMode {
    HIDDEN,
    HOTBAR,
    EXPANDED;

    /** Naik satu tingkat: `HIDDEN -> HOTBAR -> EXPANDED`. */
    fun stepUp(): InventoryBarMode = when (this) {
        HIDDEN -> HOTBAR
        HOTBAR -> EXPANDED
        EXPANDED -> EXPANDED
    }

    /** Turun satu tingkat: `EXPANDED -> HOTBAR -> HIDDEN`. */
    fun stepDown(): InventoryBarMode = when (this) {
        EXPANDED -> HOTBAR
        HOTBAR -> HIDDEN
        HIDDEN -> HIDDEN
    }

    companion object {
        fun fromStoredName(raw: String?): InventoryBarMode =
            entries.firstOrNull { it.name == raw } ?: HIDDEN
    }
}

private val GrowtopiaInvBg = Color(0xE6142338)
private val GrowtopiaInvDrawerBg = Color(0xF0111E31)
private val GrowtopiaInvCellBg = Color(0xFF1A2D46)
private val GrowtopiaInvCellEmptyBg = Color(0xFF101C2E)
private val GrowtopiaInvCellBorder = Color(0xFF3E6899)
private val GrowtopiaInvSelectedBg = Color(0xFF284369)
private val InventoryPeekHandleBg = Color(0xEB142338)

/**
 * Kotak Inventory bergaya klasik **Growtopia** yang ringkas, bebas teks penjelasan, dan dapat
 * disembunyikan penuh menyisakan tab panah kecil (`▲`) di tepi bawah layaknya Erebus di Terminal:
 * - Ketuk atau geser ke atas pada panah mungil (`▲`) untuk memunculkan hotbar.
 * - Ketuk panah turun (`▼`) atau geser ke bawah pada bilah atas untuk menyembunyikan kembali.
 * - Ketuk panah naik (`▲`) atau geser ke atas pada bilah atas untuk membuka grid tas penuh.
 */
@Composable
fun GrowtopiaInventoryBar(
    inventoryState: WorldInventoryState,
    inventoryItems: LoadedInventoryItemsAtlas?,
    mode: InventoryBarMode,
    isLandscape: Boolean,
    isNearDining: Boolean,
    onModeChanged: (InventoryBarMode) -> Unit,
    onSelectItem: (String) -> Unit,
    onPlaceHeldFishAtDining: (FishSpecies) -> Unit,
    modifier: Modifier = Modifier
) {
    val slots = remember(inventoryState) { inventoryState.buildGrowtopiaSlots() }
    val equipped = inventoryState.equippedItem
    val heldFish = inventoryState.heldFishSpecies
    val slotSize = if (isLandscape) 40.dp else 46.dp
    val gridColumns = if (isLandscape) 6 else 5
    val totalGridCells = maxOf(gridColumns * 2, ((slots.size + gridColumns - 1) / gridColumns) * gridColumns)
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 16.dp.toPx() }
    val latestMode by rememberUpdatedState(mode)
    val latestOnModeChanged by rememberUpdatedState(onModeChanged)

    Box(
        modifier = modifier,
        contentAlignment = Alignment.BottomCenter
    ) {
        // Tab panah mungil saat tersembunyi penuh (identik dengan tab Erebus di Terminal).
        AnimatedVisibility(
            visible = mode == InventoryBarMode.HIDDEN,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(110))
        ) {
            InventoryRestorePeekHandle(
                hasHighlight = heldFish != null && isNearDining,
                revealThresholdPx = swipeThresholdPx,
                onReveal = { latestOnModeChanged(InventoryBarMode.HOTBAR) }
            )
        }

        // Bilah Hotbar / Grid Backpack Growtopia saat ditampilkan.
        AnimatedVisibility(
            visible = mode != InventoryBarMode.HIDDEN,
            enter = fadeIn(tween(140)) + expandVertically(tween(160), expandFrom = Alignment.Bottom),
            exit = fadeOut(tween(110)) + shrinkVertically(tween(140), shrinkTowards = Alignment.Bottom)
        ) {
            val isExpanded = mode == InventoryBarMode.EXPANDED
            Column(
                modifier = Modifier.widthIn(max = if (isLandscape) 296.dp else 440.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Bar kontrol atas ultra-ringkas: panah naik/turun + nama item + aksi TARUH (tanpa teks penjelasan).
                Row(
                    modifier = Modifier
                        .background(GrowtopiaInvBg)
                        .border(1.5.dp, GrowtopiaOutline)
                        .padding(1.5.dp)
                        .border(1.dp, if (isExpanded) GrowtopiaGoldBorder else GrowtopiaSapphireLight)
                        .pointerInput(swipeThresholdPx) {
                            val velocityTracker = VelocityTracker()
                            var cumulativeDragY = 0f
                            var handled = false
                            detectVerticalDragGestures(
                                onDragStart = {
                                    velocityTracker.resetTracking()
                                    cumulativeDragY = 0f
                                    handled = false
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    cumulativeDragY += dragAmount
                                    if (!handled && cumulativeDragY >= swipeThresholdPx) {
                                        handled = true
                                        latestOnModeChanged(latestMode.stepDown())
                                    } else if (!handled && cumulativeDragY <= -swipeThresholdPx) {
                                        handled = true
                                        latestOnModeChanged(latestMode.stepUp())
                                    }
                                },
                                onDragEnd = {
                                    if (!handled) {
                                        val vy = velocityTracker.calculateVelocity().y
                                        if (vy >= 380f && cumulativeDragY >= 4f) {
                                            latestOnModeChanged(latestMode.stepDown())
                                        } else if (vy <= -380f && cumulativeDragY <= -4f) {
                                            latestOnModeChanged(latestMode.stepUp())
                                        }
                                    }
                                }
                            )
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!isExpanded) {
                        InventoryControlButton(
                            icon = InventoryBarIcon.UP,
                            tint = GrowtopiaSapphireLight,
                            description = "Perluas kotak inventory",
                            onClick = { latestOnModeChanged(InventoryBarMode.EXPANDED) }
                        )
                    } else {
                        InventoryControlButton(
                            icon = InventoryBarIcon.COLLAPSE_DASH,
                            tint = GrowtopiaGoldBorder,
                            description = "Ringkas ke hotbar",
                            onClick = { latestOnModeChanged(InventoryBarMode.HOTBAR) }
                        )
                    }

                    Text(
                        text = equipped.displayName,
                        color = RoxTextPrimary,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (inventoryState.isHoldingFishingRod) {
                        val baitNow = inventoryState.activeBait
                        val baitLabel = if (baitNow != null) {
                            "Umpan:${inventoryState.baitCount(baitNow)}"
                        } else {
                            "Umpan:0"
                        }
                        Text(
                            text = baitLabel,
                            color = if (baitNow != null) Color(0xFF7BF08C) else Color(0xFFFF6A6A),
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            maxLines = 1
                        )
                    }

                    if (inventoryState.coins > 0) {
                        Text(
                            text = "${inventoryState.coins}g",
                            color = GrowtopiaGoldBorder,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            maxLines = 1
                        )
                    }

                    if (isExpanded && heldFish != null) {
                        Text(
                            text = heldFish.dropRateLabel,
                            color = Color(heldFish.rarity.borderColorArgb),
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            maxLines = 1
                        )
                    }

                    if (heldFish != null && isNearDining) {
                        Box(
                            modifier = Modifier
                                .background(GrowtopiaEmeraldDeep)
                                .border(1.dp, GrowtopiaEmeraldOnline)
                                .clickable(role = Role.Button) { onPlaceHeldFishAtDining(heldFish) }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "TARUH",
                                color = Color.White,
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                        }
                    }

                    InventoryControlButton(
                        icon = InventoryBarIcon.DOWN,
                        tint = GrowtopiaGoldTrim,
                        description = "Sembunyikan inventory",
                        onClick = { latestOnModeChanged(InventoryBarMode.HIDDEN) }
                    )
                }

                // Grid Backpack Growtopia penuh saat diperluas (tanpa header teks penjelasan).
                AnimatedVisibility(
                    visible = isExpanded,
                    enter = fadeIn(tween(130)) + expandVertically(tween(150), expandFrom = Alignment.Bottom),
                    exit = fadeOut(tween(110)) + shrinkVertically(tween(130), shrinkTowards = Alignment.Bottom)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GrowtopiaInvDrawerBg)
                            .border(2.dp, GrowtopiaOutline)
                            .padding(2.dp)
                            .border(1.5.dp, GrowtopiaSapphire)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val rows = (totalGridCells + gridColumns - 1) / gridColumns
                        for (r in 0 until rows) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                            ) {
                                for (c in 0 until gridColumns) {
                                    val cellIndex = r * gridColumns + c
                                    val slot = slots.getOrNull(cellIndex)
                                    GrowtopiaSlotCell(
                                        slot = slot,
                                        inventoryItems = inventoryItems,
                                        size = slotSize,
                                        onClick = {
                                            if (slot != null) {
                                                onSelectItem(slot.itemId)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Bilah Hotbar cepat saat mode HOTBAR.
                if (!isExpanded) {
                    Row(
                        modifier = Modifier
                            .background(GrowtopiaInvBg)
                            .border(2.dp, GrowtopiaOutline)
                            .padding(2.dp)
                            .border(1.dp, GrowtopiaTealTrim)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val hotbarSlotsCount = maxOf(4, slots.size)
                        for (idx in 0 until hotbarSlotsCount) {
                            val slot = slots.getOrNull(idx)
                            GrowtopiaSlotCell(
                                slot = slot,
                                inventoryItems = inventoryItems,
                                size = slotSize,
                                onClick = {
                                    if (slot != null) {
                                        onSelectItem(slot.itemId)
                                    } else {
                                        latestOnModeChanged(InventoryBarMode.EXPANDED)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tab panah kecil (`38×11 dp` di dalam area sentuh `48×28 dp`) untuk memunculkan kembali kotak
 * Inventory saat disembunyikan — serasi dengan gaya tab Erebus di layar Terminal.
 */
@Composable
private fun InventoryRestorePeekHandle(
    hasHighlight: Boolean,
    revealThresholdPx: Float,
    onReveal: () -> Unit
) {
    val latestOnReveal by rememberUpdatedState(onReveal)
    val tabShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
    val borderColor = if (hasHighlight) GrowtopiaGoldTrim else GrowtopiaSapphireLight
    val chevronColor = if (hasHighlight) GrowtopiaGoldTrim else Color(0xFFF7F8FC)

    Box(
        modifier = Modifier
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
                            val vy = velocityTracker.calculateVelocity().y
                            if (vy <= -380f && cumulativeDragY <= -4f) {
                                triggered = true
                                latestOnReveal()
                            }
                        }
                    }
                )
            }
            .semantics {
                role = Role.Button
                contentDescription = "Tampilkan kembali kotak inventory"
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 11.dp)
                .clip(tabShape)
                .background(InventoryPeekHandleBg)
                .border(width = 1.dp, color = borderColor, shape = tabShape),
            contentAlignment = Alignment.Center
        ) {
            PixelChevronCanvas(
                pointingUp = true,
                color = chevronColor,
                modifier = Modifier.size(width = 10.dp, height = 6.dp)
            )
        }
    }
}

private enum class InventoryBarIcon {
    UP,
    DOWN,
    COLLAPSE_DASH
}

@Composable
private fun InventoryControlButton(
    icon: InventoryBarIcon,
    tint: Color,
    description: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width = 28.dp, height = 22.dp)
            .background(GrowtopiaInvCellBg)
            .border(1.dp, GrowtopiaInvCellBorder)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        when (icon) {
            InventoryBarIcon.UP -> PixelChevronCanvas(
                pointingUp = true,
                color = tint,
                modifier = Modifier.size(width = 10.dp, height = 6.dp)
            )
            InventoryBarIcon.DOWN -> PixelChevronCanvas(
                pointingUp = false,
                color = tint,
                modifier = Modifier.size(width = 10.dp, height = 6.dp)
            )
            InventoryBarIcon.COLLAPSE_DASH -> Canvas(
                modifier = Modifier.size(width = 10.dp, height = 6.dp)
            ) {
                val uy = (size.height / 3f).coerceAtLeast(1.5f)
                drawRect(tint, Offset(0f, uy), Size(size.width, uy))
            }
        }
    }
}

@Composable
private fun PixelChevronCanvas(
    pointingUp: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val ux = (size.width / 5f).coerceAtLeast(1f)
        val uy = (size.height / 3f).coerceAtLeast(1f)
        if (pointingUp) {
            drawRect(color, Offset(2f * ux, 0f), Size(ux, uy))
            drawRect(color, Offset(ux, uy), Size(3f * ux, uy))
            drawRect(color, Offset(0f, 2f * uy), Size(ux, uy))
            drawRect(color, Offset(4f * ux, 2f * uy), Size(ux, uy))
        } else {
            drawRect(color, Offset(0f, 0f), Size(ux, uy))
            drawRect(color, Offset(4f * ux, 0f), Size(ux, uy))
            drawRect(color, Offset(ux, uy), Size(3f * ux, uy))
            drawRect(color, Offset(2f * ux, 2f * uy), Size(ux, uy))
        }
    }
}

@Composable
private fun GrowtopiaSlotCell(
    slot: GrowtopiaInventorySlot?,
    inventoryItems: LoadedInventoryItemsAtlas?,
    size: Dp,
    onClick: () -> Unit
) {
    val isEquipped = slot?.isEquipped == true
    val rarityColor = slot?.rarity?.let { Color(it.borderColorArgb) }
    val borderColor = when {
        isEquipped -> GrowtopiaGoldBorder
        rarityColor != null -> rarityColor.copy(alpha = 0.85f)
        slot != null -> GrowtopiaInvCellBorder
        else -> Color(0xFF233958)
    }
    val cellBg = when {
        isEquipped -> GrowtopiaInvSelectedBg
        slot != null -> GrowtopiaInvCellBg
        else -> GrowtopiaInvCellEmptyBg
    }
    val semanticsDesc = if (slot != null) {
        "${slot.displayName} jumlah ${slot.count}${if (isEquipped) ", sedang dipegang" else ""}"
    } else {
        "Slot tas kosong"
    }

    Box(
        modifier = Modifier
            .size(size)
            .semantics {
                contentDescription = semanticsDesc
                role = Role.Button
            }
            .background(GrowtopiaOutline)
            .padding(1.dp)
            .background(cellBg)
            .border(if (isEquipped) 2.dp else 1.dp, borderColor)
            .clickable(enabled = slot != null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (slot != null) {
            val srcOffset = remember(inventoryItems, slot.itemId) {
                inventoryItems?.iconSrcOffset(slot.itemId)
            }
            if (inventoryItems != null && srcOffset != null) {
                val srcSize = inventoryItems.iconSrcSize()
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                ) {
                    val side = minOf(this.size.width, this.size.height).roundToInt().coerceAtLeast(1)
                    val left = ((this.size.width - side) * 0.5f).roundToInt()
                    val top = ((this.size.height - side) * 0.5f).roundToInt()
                    drawImage(
                        image = inventoryItems.itemsSheet,
                        srcOffset = srcOffset,
                        srcSize = srcSize,
                        dstOffset = IntOffset(left, top),
                        dstSize = IntSize(side, side),
                        filterQuality = FilterQuality.None
                    )
                }
            } else {
                Text(
                    text = slot.displayName.take(3).uppercase(),
                    color = RoxTextPrimary,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    maxLines = 1
                )
            }

            if (rarityColor != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(rarityColor)
                )
            }

            if (slot.isStackable && slot.count > 0) {
                Text(
                    text = slot.count.toString(),
                    color = Color.White,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .background(Color(0xB80A111D))
                        .padding(horizontal = 3.dp)
                )
            }

            if (isEquipped) {
                Text(
                    text = "E",
                    color = GrowtopiaOutline,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 8.sp,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .background(GrowtopiaGoldBorder)
                        .padding(horizontal = 2.dp)
                )
            }
        }
    }
}
