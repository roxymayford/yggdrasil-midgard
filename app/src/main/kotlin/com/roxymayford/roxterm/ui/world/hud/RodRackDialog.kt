package com.roxymayford.roxterm.ui.world.hud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roxymayford.roxterm.domain.model.FishingRodTier
import com.roxymayford.roxterm.domain.model.WorldInventoryState
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.world.render.LoadedInventoryItemsAtlas
import kotlin.math.roundToInt

private val RackOutline = Color(0xFF140B06)
private val RackWoodFrame = Color(0xFF4A301A)
private val RackWoodFrameHi = Color(0xFF664428)
private val RackWoodRecess = Color(0xFF2B1B10)
private val RackWoodBtn = Color(0xFF3A2313)
private val RackWoodBtnHi = Color(0xFF563721)
private val RackWoodBtnShadow = Color(0xFF1E1108)
private val RackGold = Color(0xFFF2B732)
private val RackGoldHi = Color(0xFFFFD86E)
private val RackGoldShadow = Color(0xFFB57C14)
private val RackGreen = Color(0xFF2B7A42)
private val RackGreenHi = Color(0xFF419E5B)
private val RackGreenShadow = Color(0xFF194E28)
private val RackGreenBorder = Color(0xFF359B4E)
private val RackRedBtn = Color(0xFFB2322D)
private val RackRedBtnHi = Color(0xFFD4534B)
private val RackRedBtnShadow = Color(0xFF6B1B18)
private val RackInkDark = Color(0xFF1A1008)
private val RackTextLight = Color(0xFFF7F2E6)
private val RackTextSub = Color(0xFFCBB696)

/**
 * Dialog **Rak Joran Sarang** bergaya piksel kayu ringkas (tanpa teks deskriptif) untuk memilih
 * joran mana saja yang ingin diambil dari rak atau disimpan kembali ke rak Sarang.
 */
@Composable
fun RodRackDialog(
    inventoryState: WorldInventoryState,
    inventoryItems: LoadedInventoryItemsAtlas?,
    onTakeRod: (FishingRodTier) -> Unit,
    onStowRod: (FishingRodTier) -> Unit,
    onDismiss: () -> Unit
) {
    val rackRods = remember(inventoryState.ownedShopRods) { inventoryState.rackAvailableRods }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .widthIn(max = 420.dp)
                .background(RackWoodFrame)
                .border(2.5.dp, RackOutline)
                .padding(2.dp)
                .border(1.5.dp, RackWoodFrameHi)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "RAK JORAN · ${rackRods.size}",
                    color = RackGold,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                RackBevelBox(
                    fill = RackRedBtn,
                    hi = RackRedBtnHi,
                    shadow = RackRedBtnShadow,
                    modifier = Modifier
                        .size(32.dp)
                        .clickable(onClick = onDismiss)
                ) {
                    Text(
                        text = "X",
                        color = Color.White,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 2.dp)
            ) {
                items(rackRods, key = { it.itemId }) { rod ->
                    val onRack = inventoryState.isRodOnRack(rod)
                    val equipped = inventoryState.equippedRodTier == rod
                    val boxColor = rackRodColor(rod)
                    val statTag = if (rod.isShopRod) "+${rod.easeBonusPct}%" else "STARTER"

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(RackWoodRecess)
                            .border(
                                width = if (equipped) 2.5.dp else 2.dp,
                                color = if (equipped) RackGreenBorder else RackOutline
                            )
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        RackBevelBox(
                            fill = boxColor,
                            hi = RackWoodFrameHi,
                            shadow = RackWoodBtnShadow,
                            modifier = Modifier.size(42.dp)
                        ) {
                            val iconOffset = remember(inventoryItems, rod.itemId) {
                                inventoryItems?.iconSrcOffset(rod.itemId)
                            }
                            if (inventoryItems != null && iconOffset != null) {
                                Canvas(modifier = Modifier.size(32.dp)) {
                                    drawImage(
                                        image = inventoryItems.itemsSheet,
                                        srcOffset = iconOffset,
                                        srcSize = inventoryItems.iconSrcSize(),
                                        dstOffset = IntOffset.Zero,
                                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                        filterQuality = FilterQuality.None
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = rod.displayName,
                                    color = RackTextLight,
                                    fontFamily = RoxPixelDisplayFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (equipped) {
                                    Box(
                                        modifier = Modifier
                                            .background(RackGreen)
                                            .border(1.dp, RackOutline)
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = "DIPAKAI",
                                            color = Color.White,
                                            fontFamily = RoxPixelDisplayFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 7.sp
                                        )
                                    }
                                }
                            }
                            Text(
                                text = statTag,
                                color = if (rod.isShopRod) RackGold else RackTextSub,
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                        }

                        if (onRack) {
                            RackBevelBox(
                                fill = RackGreen,
                                hi = RackGreenHi,
                                shadow = RackGreenShadow,
                                modifier = Modifier
                                    .widthIn(min = 68.dp)
                                    .height(34.dp)
                                    .clickable { onTakeRod(rod) }
                            ) {
                                Text(
                                    text = "AMBIL",
                                    color = Color.White,
                                    fontFamily = RoxPixelDisplayFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                )
                            }
                        } else {
                            RackBevelBox(
                                fill = if (equipped) RackGold else RackWoodBtn,
                                hi = if (equipped) RackGoldHi else RackWoodBtnHi,
                                shadow = if (equipped) RackGoldShadow else RackWoodBtnShadow,
                                modifier = Modifier
                                    .widthIn(min = 68.dp)
                                    .height(34.dp)
                                    .clickable { onStowRod(rod) }
                            ) {
                                Text(
                                    text = "SIMPAN",
                                    color = if (equipped) RackInkDark else RackTextLight,
                                    fontFamily = RoxPixelDisplayFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RackBevelBox(
    fill: Color,
    hi: Color,
    shadow: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .background(fill)
            .border(2.dp, RackOutline)
            .drawBehind {
                val b = 2.dp.toPx()
                drawRect(hi, Offset(b, b), Size(size.width - b * 2f, b))
                drawRect(hi, Offset(b, b), Size(b, size.height - b * 2f))
                drawRect(shadow, Offset(b, size.height - b * 2f), Size(size.width - b * 2f, b))
                drawRect(shadow, Offset(size.width - b * 2f, b), Size(b, size.height - b * 2f))
            },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

private fun rackRodColor(rod: FishingRodTier): Color = when (rod) {
    FishingRodTier.BAMBOO -> Color(0xFF4E3B2B)
    FishingRodTier.STEEL -> Color(0xFF4F5E73)
    FishingRodTier.DIAMOND -> Color(0xFF2D6FE8)
    FishingRodTier.ZOMBIE -> Color(0xFF286E43)
    FishingRodTier.GOLDEN -> Color(0xFF7A5B14)
    FishingRodTier.HEAVENLY -> Color(0xFF3982BD)
    FishingRodTier.HELL -> Color(0xFF942030)
    FishingRodTier.YGGDRASIL -> Color(0xFF6B39B8)
    FishingRodTier.GOD -> Color(0xFF9E7412)
}
