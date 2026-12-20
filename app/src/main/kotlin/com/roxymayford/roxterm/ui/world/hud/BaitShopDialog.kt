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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roxymayford.roxterm.domain.model.DailyBaitResetSchedule
import com.roxymayford.roxterm.domain.model.FishRarity
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.domain.model.FishingBaitType
import com.roxymayford.roxterm.domain.model.FishingRodTier
import com.roxymayford.roxterm.domain.model.WorldInventoryCodec
import com.roxymayford.roxterm.domain.model.WorldInventoryState
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphireLight
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.world.render.LoadedInventoryItemsAtlas
import kotlin.math.roundToInt

private val BaitShopBg = Color(0xFF141120)
private val BaitShopCardBg = Color(0xFF1D1930)
private val BaitShopCardOwnedBg = Color(0xFF182A2B)
private val BaitShopTeal = Color(0xFF2E666B)
private val BaitShopTealLight = Color(0xFF52999B)
private val BaitShopGoldText = Color(0xFFFFE066)
private val BaitShopMintText = Color(0xFF7BF08C)
private val BaitShopSubText = Color(0xFFAAB6C8)

/**
 * Dialog **Toko Umpan & Pancingan (Bait Shop)** yang terbuka HANYA saat pemain mengetuk
 * kios secara langsung ketika jam buka (`03:00–24:00`). Menyediakan 3 tab:
 * 1. **Jual Ikan**: menjual ikan hasil pancingan untuk mendapatkan Koin Emas.
 * 2. **Beli Bait**: klaim `10x Normal Bait` gratis tiap reset jam `07:00` + beli & pilih 5 jenis bait (`+100%..+130%` rate).
 * 3. **Beli Rod**: membeli & memakai 7 tier joran meta (`+100%` sampai `+200%` kemudahan lawan ikan).
 */
@Composable
fun BaitShopDialog(
    inventoryState: WorldInventoryState,
    inventoryItems: LoadedInventoryItemsAtlas?,
    fishermanPortrait: ImageBitmap?,
    onSellFish: (FishSpecies, Int) -> Unit,
    onSellCommonRareFish: () -> Unit,
    onBuyBait: (FishingBaitType, Boolean) -> Unit,
    onSelectBait: (FishingBaitType) -> Unit,
    onClaimDailyFreeBait: () -> Unit,
    onBuyRod: (FishingRodTier) -> Unit,
    onEquipRod: (FishingRodTier) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val currentBaitCycleKey = remember { DailyBaitResetSchedule.cycleKeyFor(System.currentTimeMillis()) }
    val canClaimFreeDailyBait = DailyBaitResetSchedule.canClaimFreeDailyBait(
        lastClaimedCycleKey = inventoryState.lastFreeBaitResetKey,
        currentCycleKey = currentBaitCycleKey
    )
    val ownedFishEntries = remember(inventoryState.fishCounts) {
        FishSpecies.entries.mapNotNull { sp ->
            val qty = inventoryState.fishCounts[sp] ?: 0
            if (qty > 0) sp to qty else null
        }
    }
    val hasCommonOrRareFish = remember(ownedFishEntries) {
        ownedFishEntries.any { (sp, _) -> sp.rarity.ordinal < FishRarity.EPIC.ordinal }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .fillMaxHeight(0.84f)
                .clip(RoundedCornerShape(10.dp))
                .background(BaitShopBg)
                .border(2.dp, GrowtopiaOutline, RoundedCornerShape(10.dp))
                .padding(2.dp)
                .border(1.5.dp, GrowtopiaGoldBorder, RoundedCornerShape(8.dp))
                .padding(12.dp)
        ) {
            // Header: Potret Pak Nelayan + Judul + Saldo Koin + Tombol Tutup
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (fishermanPortrait != null) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(BaitShopTeal.copy(alpha = 0.45f))
                            .border(1.5.dp, GrowtopiaGoldBorder, RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.size(40.dp)) {
                            drawImage(
                                image = fishermanPortrait,
                                dstOffset = IntOffset.Zero,
                                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                filterQuality = FilterQuality.None
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "BAIT SHOP",
                        color = BaitShopGoldText,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1
                    )
                    Text(
                        text = "Pak Nelayan • Buka 03:00–24:00",
                        color = BaitShopSubText,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                CoinBalanceBadge(
                    coins = inventoryState.coins,
                    inventoryItems = inventoryItems
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF3A1A28))
                        .border(1.5.dp, Color(0xFFE6253A), RoundedCornerShape(6.dp))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "X",
                        color = Color(0xFFFFE5E8),
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Switcher 3 Tab: Jual Ikan, Beli Bait, & Beli Rod
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BaitShopTabButton(
                    label = "IKAN (${inventoryState.totalFishCount})",
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    modifier = Modifier.weight(1f)
                )
                BaitShopTabButton(
                    label = if (canClaimFreeDailyBait) "BAIT (${inventoryState.totalBaitCount})!" else "BAIT (${inventoryState.totalBaitCount})",
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    modifier = Modifier.weight(1f)
                )
                BaitShopTabButton(
                    label = "ROD (7)",
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (selectedTab == 0) {
                // TAB 1: JUAL IKAN
                if (ownedFishEntries.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(BaitShopCardBg)
                            .border(1.dp, BaitShopTeal.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Tas ikan masih kosong!",
                                color = BaitShopGoldText,
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Pancing ikan di Danau Bumi sebelah kiri, lalu jual di sini untuk membeli 7 Rod spesial.",
                                color = BaitShopSubText,
                                fontSize = 12.sp
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 8.dp)
                    ) {
                        items(ownedFishEntries, key = { it.first.itemId }) { (species, qty) ->
                            SellFishRowCard(
                                species = species,
                                quantity = qty,
                                inventoryItems = inventoryItems,
                                onSellOne = { onSellFish(species, 1) },
                                onSellAll = { onSellFish(species, qty) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1A2233))
                            .border(1.dp, GrowtopiaSapphireLight.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Total nilai tas: ${formatCoins(inventoryState.totalFishSellValue)} koin",
                                color = BaitShopGoldText,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "Epik & Mitos tetap aman bila pakai jual cepat",
                                color = BaitShopSubText,
                                fontSize = 10.sp
                            )
                        }
                        if (hasCommonOrRareFish) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF285938))
                                    .border(1.dp, BaitShopMintText, RoundedCornerShape(6.dp))
                                    .clickable(onClick = onSellCommonRareFish)
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "JUAL BIASA–LANGKA",
                                    color = Color(0xFFE8FFF0),
                                    fontFamily = RoxPixelDisplayFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }
            } else if (selectedTab == 1) {
                // TAB 2: KLAIM 10 NORMAL BAIT GRATIS (RESET 07:00) + BELI & PILIH 5 BOOST BAIT (+100%..+130%)
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp)
                ) {
                    item(key = "daily_free_bait_banner") {
                        DailyFreeBaitClaimCard(
                            canClaim = canClaimFreeDailyBait,
                            normalBaitStock = inventoryState.baitCount(FishingBaitType.NORMAL),
                            inventoryItems = inventoryItems,
                            onClaim = onClaimDailyFreeBait
                        )
                    }
                    items(FishingBaitType.entries, key = { it.itemId }) { bait ->
                        val stock = inventoryState.baitCount(bait)
                        val isActive = inventoryState.activeBait == bait
                        BaitShopItemCard(
                            bait = bait,
                            stock = stock,
                            isActive = isActive,
                            coins = inventoryState.coins,
                            inventoryItems = inventoryItems,
                            onSelect = { onSelectBait(bait) },
                            onBuyOne = { onBuyBait(bait, false) },
                            onBuyFive = { onBuyBait(bait, true) }
                        )
                    }
                }
            } else {
                // TAB 3: BELI & PAKAI 7 TIER ROD META (+100%..+200%)
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp)
                ) {
                    items(FishingRodTier.SHOP_RODS, key = { it.itemId }) { tier ->
                        val owned = inventoryState.ownsRod(tier)
                        val equipped = inventoryState.equippedRodTier == tier
                        val canAfford = inventoryState.coins >= tier.priceCoins
                        RodShopCard(
                            tier = tier,
                            isOwned = owned,
                            isEquipped = equipped,
                            canAfford = canAfford,
                            inventoryItems = inventoryItems,
                            onBuy = { onBuyRod(tier) },
                            onEquip = { onEquipRod(tier) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BaitShopTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) BaitShopTeal else BaitShopCardBg)
            .border(
                width = 1.5.dp,
                color = if (selected) GrowtopiaGoldBorder else Color(0xFF3E3558),
                shape = RoundedCornerShape(6.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color(0xFFFFF8DC) else BaitShopSubText,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun CoinBalanceBadge(
    coins: Int,
    inventoryItems: LoadedInventoryItemsAtlas?
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF2B2214))
            .border(1.5.dp, GrowtopiaGoldBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        PixelItemIcon(
            itemId = WorldInventoryCodec.ITEM_GOLD_COIN,
            inventoryItems = inventoryItems,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = formatCoins(coins),
            color = BaitShopGoldText,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun SellFishRowCard(
    species: FishSpecies,
    quantity: Int,
    inventoryItems: LoadedInventoryItemsAtlas?,
    onSellOne: () -> Unit,
    onSellAll: () -> Unit
) {
    val borderColor = Color(species.rarity.borderColorArgb)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(BaitShopCardBg)
            .border(1.5.dp, borderColor.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(species.rarity.badgeBgArgb))
                .border(1.dp, borderColor, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center
        ) {
            PixelItemIcon(
                itemId = species.itemId,
                inventoryItems = inventoryItems,
                modifier = Modifier.size(34.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${species.displayName} x$quantity",
                    color = Color(0xFFF7F8FC),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = species.rarity.label,
                    color = borderColor,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp
                )
            }
            Text(
                text = "${formatCoins(species.sellPriceCoins)} koin/ekor • Total ${formatCoins(species.sellPriceCoins * quantity)}",
                color = BaitShopGoldText,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ShopSmallActionButton(
                text = "Jual 1",
                bg = BaitShopTeal,
                border = BaitShopTealLight,
                textColor = Color(0xFFF7F8FC),
                onClick = onSellOne
            )
            if (quantity > 1) {
                ShopSmallActionButton(
                    text = "Semua",
                    bg = Color(0xFF4A3516),
                    border = GrowtopiaGoldBorder,
                    textColor = BaitShopGoldText,
                    onClick = onSellAll
                )
            }
        }
    }
}

@Composable
private fun DailyFreeBaitClaimCard(
    canClaim: Boolean,
    normalBaitStock: Int,
    inventoryItems: LoadedInventoryItemsAtlas?,
    onClaim: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (canClaim) Color(0xFF1A3429) else Color(0xFF1B192C))
            .border(
                width = 1.5.dp,
                color = if (canClaim) BaitShopMintText else Color(0xFF443C5E),
                shape = RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF1F2A3A))
                .border(1.dp, if (canClaim) BaitShopMintText else GrowtopiaGoldBorder, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center
        ) {
            PixelItemIcon(
                itemId = FishingBaitType.NORMAL.itemId,
                inventoryItems = inventoryItems,
                modifier = Modifier.size(32.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (canClaim) "Umpan Gratis Pak Nelayan Siap!" else "Jatah Gratis Hari Ini Sudah Diambil",
                color = if (canClaim) BaitShopMintText else BaitShopGoldText,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1
            )
            Text(
                text = "Reset tiap 07:00 pagi (+10 Normal Bait) • Stok normal: $normalBaitStock",
                color = BaitShopSubText,
                fontSize = 10.sp,
                maxLines = 2
            )
        }
        ShopSmallActionButton(
            text = if (canClaim) "KLAIM +10" else "07:00",
            bg = if (canClaim) Color(0xFF285E3B) else Color(0xFF282338),
            border = if (canClaim) BaitShopMintText else Color(0xFF4D4464),
            textColor = if (canClaim) Color(0xFFE8FFF0) else BaitShopSubText,
            onClick = onClaim
        )
    }
}

@Composable
private fun BaitShopItemCard(
    bait: FishingBaitType,
    stock: Int,
    isActive: Boolean,
    coins: Int,
    inventoryItems: LoadedInventoryItemsAtlas?,
    onSelect: () -> Unit,
    onBuyOne: () -> Unit,
    onBuyFive: () -> Unit
) {
    val borderColor = Color(bait.rarity.borderColorArgb)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isActive) BaitShopCardOwnedBg else BaitShopCardBg)
            .border(
                width = if (isActive) 2.dp else 1.5.dp,
                color = if (isActive) BaitShopMintText else borderColor.copy(alpha = 0.72f),
                shape = RoundedCornerShape(8.dp)
            )
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(bait.rarity.badgeBgArgb))
                    .border(1.5.dp, borderColor, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center
            ) {
                PixelItemIcon(
                    itemId = bait.itemId,
                    inventoryItems = inventoryItems,
                    modifier = Modifier.size(36.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = bait.displayName,
                        color = Color(0xFFF7F8FC),
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (bait.isBoostBait) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF1F3B2E))
                                .border(1.dp, BaitShopMintText, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "+${bait.rateBonusPct}% RATE",
                                color = BaitShopMintText,
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp
                            )
                        }
                    }
                }
                Text(
                    text = "Stok: $stock • 1 lemparan = -1 umpan",
                    color = if (stock > 0) BaitShopGoldText else BaitShopSubText,
                    fontSize = 11.sp
                )
            }
            if (isActive) {
                ShopSmallActionButton(
                    text = "AKTIF",
                    bg = Color(0xFF1C472F),
                    border = BaitShopMintText,
                    textColor = BaitShopMintText,
                    onClick = {}
                )
            } else if (stock > 0) {
                ShopSmallActionButton(
                    text = "PAKAI",
                    bg = BaitShopTeal,
                    border = BaitShopTealLight,
                    textColor = Color(0xFFF7F8FC),
                    onClick = onSelect
                )
            }
        }
        Text(
            text = bait.description,
            color = Color(0xFFD5DDF0),
            fontSize = 11.sp,
            lineHeight = 14.sp
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val can1 = coins >= bait.priceSingleCoins
            val can5 = coins >= bait.pricePack5Coins
            Box(modifier = Modifier.weight(1f)) {
                ShopSmallActionButton(
                    text = "BELI 1 • ${formatCoins(bait.priceSingleCoins)}g",
                    bg = if (can1) Color(0xFF4F3814) else Color(0xFF242034),
                    border = if (can1) GrowtopiaGoldBorder else Color(0xFF4D4464),
                    textColor = if (can1) BaitShopGoldText else BaitShopSubText,
                    onClick = onBuyOne
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                ShopSmallActionButton(
                    text = "BELI 5 • ${formatCoins(bait.pricePack5Coins)}g",
                    bg = if (can5) Color(0xFF2C4D2A) else Color(0xFF242034),
                    border = if (can5) BaitShopMintText else Color(0xFF4D4464),
                    textColor = if (can5) Color(0xFFE8FFF0) else BaitShopSubText,
                    onClick = onBuyFive
                )
            }
        }
    }
}

@Composable
private fun RodShopCard(
    tier: FishingRodTier,
    isOwned: Boolean,
    isEquipped: Boolean,
    canAfford: Boolean,
    inventoryItems: LoadedInventoryItemsAtlas?,
    onBuy: () -> Unit,
    onEquip: () -> Unit
) {
    val borderColor = Color(tier.rarity.borderColorArgb)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isOwned) BaitShopCardOwnedBg else BaitShopCardBg)
            .border(
                width = if (isEquipped) 2.dp else 1.5.dp,
                color = if (isEquipped) BaitShopMintText else borderColor.copy(alpha = 0.78f),
                shape = RoundedCornerShape(8.dp)
            )
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(tier.rarity.badgeBgArgb))
                    .border(1.5.dp, borderColor, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center
            ) {
                PixelItemIcon(
                    itemId = tier.itemId,
                    inventoryItems = inventoryItems,
                    modifier = Modifier.size(38.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = tier.displayName,
                        color = Color(0xFFF7F8FC),
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF1F3B2E))
                            .border(1.dp, BaitShopMintText, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "+${tier.easeBonusPct}%",
                            color = BaitShopMintText,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp
                        )
                    }
                }
                Text(
                    text = "${tier.rarity.label} • Meta: ${tier.metaRole}",
                    color = borderColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            when {
                isEquipped -> {
                    ShopSmallActionButton(
                        text = "DIPAKAI",
                        bg = Color(0xFF1C472F),
                        border = BaitShopMintText,
                        textColor = BaitShopMintText,
                        onClick = {}
                    )
                }
                isOwned -> {
                    ShopSmallActionButton(
                        text = "PAKAI",
                        bg = BaitShopTeal,
                        border = BaitShopTealLight,
                        textColor = Color(0xFFF7F8FC),
                        onClick = onEquip
                    )
                }
                canAfford -> {
                    ShopSmallActionButton(
                        text = "BELI ${formatCoins(tier.priceCoins)}",
                        bg = Color(0xFF4F3814),
                        border = GrowtopiaGoldBorder,
                        textColor = BaitShopGoldText,
                        onClick = onBuy
                    )
                }
                else -> {
                    ShopSmallActionButton(
                        text = "${formatCoins(tier.priceCoins)} koin",
                        bg = Color(0xFF242034),
                        border = Color(0xFF4D4464),
                        textColor = BaitShopSubText,
                        onClick = onBuy
                    )
                }
            }
        }
        Text(
            text = tier.bonusDescription,
            color = Color(0xFFD5DDF0),
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
    }
}

@Composable
private fun ShopSmallActionButton(
    text: String,
    bg: Color,
    border: Color,
    textColor: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun PixelItemIcon(
    itemId: String,
    inventoryItems: LoadedInventoryItemsAtlas?,
    modifier: Modifier = Modifier
) {
    if (inventoryItems == null) {
        Spacer(modifier = modifier)
        return
    }
    val srcOffset = inventoryItems.iconSrcOffset(itemId) ?: return
    val srcSize = inventoryItems.iconSrcSize()
    Canvas(modifier = modifier) {
        drawImage(
            image = inventoryItems.itemsSheet,
            srcOffset = srcOffset,
            srcSize = srcSize,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            filterQuality = FilterQuality.None
        )
    }
}

private fun formatCoins(value: Int): String {
    val s = value.toString()
    if (s.length <= 3) return s
    val sb = StringBuilder(s.length + 3)
    var count = 0
    for (i in s.lastIndex downTo 0) {
        if (count > 0 && count % 3 == 0) sb.append('.')
        sb.append(s[i])
        count++
    }
    return sb.reverse().toString()
}
