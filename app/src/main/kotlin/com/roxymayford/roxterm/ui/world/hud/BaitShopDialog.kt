package com.roxymayford.roxterm.ui.world.hud

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import com.roxymayford.roxterm.domain.model.WorldInventoryState
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.world.render.LoadedInventoryItemsAtlas
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Palet piksel kayu retro Mimir Shop sesuai ilustrasi resmi pengguna.
private val MimirOutline = Color(0xFF140B06)
private val MimirSkyNight = Color(0xFF1A1845)
private val MimirSkyStar = Color(0xFFF5E4B2)
private val MimirCounterTop = Color(0xFF7D542E)
private val MimirCounterMid = Color(0xFF5C3B1E)
private val MimirCounterBot = Color(0xFF382210)
private val MimirWoodFrame = Color(0xFF4A301A)
private val MimirWoodFrameHi = Color(0xFF664428)
private val MimirWoodRecess = Color(0xFF2B1B10)
private val MimirWoodSlot = Color(0xFF3F2D20)
private val MimirWoodSlotHi = Color(0xFF563F2E)
private val MimirWoodSlotShadow = Color(0xFF241810)
private val MimirWoodTabIdle = Color(0xFF3A2313)
private val MimirWoodTabIdleHi = Color(0xFF563721)
private val MimirWoodTabIdleShadow = Color(0xFF1E1108)
private val MimirGold = Color(0xFFF2B732)
private val MimirGoldHi = Color(0xFFFFD86E)
private val MimirGoldShadow = Color(0xFFB57C14)
private val MimirGoldDisabled = Color(0xFF634A22)
private val MimirGreen = Color(0xFF2B7A42)
private val MimirGreenHi = Color(0xFF419E5B)
private val MimirGreenShadow = Color(0xFF194E28)
private val MimirGreenActiveBorder = Color(0xFF359B4E)
private val MimirGreenStripBg = Color(0xFF163F24)
private val MimirGreenStripHi = Color(0xFF27693D)
private val MimirRedBtn = Color(0xFFB2322D)
private val MimirRedBtnHi = Color(0xFFD4534B)
private val MimirRedBtnShadow = Color(0xFF6B1B18)
private val MimirBlueSelected = Color(0xFF2D6FE8)
private val MimirBlueSelectedHi = Color(0xFF5A93FF)
private val MimirBlueSelectedShadow = Color(0xFF1947A3)
private val MimirBubbleCream = Color(0xFFF5E4B2)
private val MimirBubbleCreamHi = Color(0xFFFFF3CC)
private val MimirBubbleCreamShadow = Color(0xFFB8A068)
private val MimirInkDark = Color(0xFF1A1008)
private val MimirTextLight = Color(0xFFF7F2E6)
private val MimirTextSub = Color(0xFFCBB696)

/**
 * Dialog **Mimir Shop** bergaya RPG piksel kayu retro (terbuka HANYA saat pemain mengetuk kios
 * secara langsung ketika jam buka `03:00–24:00`):
 * - Bagian atas menampilkan langit malam, kotak koin emas, tombol tutup `X`, NPC Mimir berdiri
 *   di balik meja kayu, serta gelembung dialog kontekstual.
 * - Bagian bawah menyajikan 3 tab kayu/emas: **IKAN** (grid 4×3 + kotak detail + jual cepat),
 *   **BAIT** (status jatah gratis 07:00 + daftar 6 umpan + beli `+1`/`+5`), dan **ROD** (7 joran meta + starter).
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
    onDismiss: () -> Unit,
    chibiPetIcons: Map<FishSpecies, ImageBitmap> = emptyMap(),
    onConvertFishToChibiPet: (FishSpecies) -> Unit = {},
    onToggleChibiPetActive: (FishSpecies) -> Unit = {},
    reduceFlashing: Boolean = false,
    onEvolutionRitualCue: (isReveal: Boolean, isSaga: Boolean) -> Unit = { _, _ -> }
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var evolvingSpecies by remember { mutableStateOf<FishSpecies?>(null) }
    var isExiting by remember { mutableStateOf(false) }
    val waveAnim = remember { Animatable(0f) }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        waveAnim.snapTo(0f)
        waveAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 540, easing = LinearEasing)
        )
    }

    val requestWaveDismiss: () -> Unit = {
        if (!isExiting && evolvingSpecies == null) {
            isExiting = true
            coroutineScope.launch {
                waveAnim.snapTo(0f)
                waveAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 440, easing = LinearEasing)
                )
                onDismiss()
            }
        }
    }
    val ownedFishList = remember(inventoryState.fishCounts) {
        FishSpecies.entries.filter { (inventoryState.fishCounts[it] ?: 0) > 0 }
    }
    var selectedFishState by remember { mutableStateOf<FishSpecies?>(null) }
    val activeSelectedFish = remember(ownedFishList, selectedFishState) {
        val current = selectedFishState
        if (current != null && current in ownedFishList) current else ownedFishList.firstOrNull()
    }
    val currentBaitCycleKey = remember { DailyBaitResetSchedule.cycleKeyFor(System.currentTimeMillis()) }
    val canClaimFreeDailyBait = DailyBaitResetSchedule.canClaimFreeDailyBait(
        lastClaimedCycleKey = inventoryState.lastFreeBaitResetKey,
        currentCycleKey = currentBaitCycleKey
    )
    val speechText = remember(selectedTab, activeSelectedFish, canClaimFreeDailyBait) {
        when (selectedTab) {
            0 -> when (activeSelectedFish) {
                null -> "Kosong."
                FishSpecies.ASPIDOCHELONE -> "Aspidochelone?! PULAU SAGA!!"
                FishSpecies.UMIBOZU -> "Umibozu?! SAGA!!"
                FishSpecies.HYDRA -> "Hydra?! SAGA!!"
                FishSpecies.JORMUNGANDR -> "Jörmungandr?! SAGA!!"
                FishSpecies.LEVIATHAN -> "Leviathan?! MITOS!!"
                FishSpecies.TUNA -> "Tuna ya? Harganya lumayan!"
                else -> "${activeSelectedFish.displayName} · ${activeSelectedFish.sellPriceCoins}g"
            }
            1 -> if (canClaimFreeDailyBait) {
                "+10 Normal Bait gratis!"
            } else {
                "Umpan apa hari ini?"
            }
            2 -> "Cari joran baru?"
            else -> "Convert Mitos/Saga!"
        }
    }

    Dialog(
        onDismissRequest = requestWaveDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val waveP = waveAnim.value
        val shopContentAlpha = if (!isExiting) {
            ((waveP - 0.30f) / 0.22f).coerceIn(0f, 1f)
        } else {
            (1f - ((waveP - 0.34f) / 0.16f)).coerceIn(0f, 1f)
        }
        val shopFloatOffsetY = if (!isExiting) {
            (1f - shopContentAlpha) * 34f
        } else {
            (1f - shopContentAlpha) * 28f
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.96f)
                    .fillMaxHeight(0.94f)
                    .widthIn(max = 500.dp)
                    .graphicsLayer {
                        alpha = shopContentAlpha
                        translationY = shopFloatOffsetY
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MimirWoodFrame)
                        .border(2.5.dp, MimirOutline)
                ) {
                    // 1. PANGGUNG ATAS: Langit malam + Koin + Nama Mimir Shop + Tombol X + NPC Mimir + Gelembung Dialog
                    MimirShopTopStage(
                        coins = inventoryState.coins,
                        speechText = speechText,
                        inventoryItems = inventoryItems,
                        fishermanPortrait = fishermanPortrait,
                        onDismiss = requestWaveDismiss
                    )

                    // 2. PAPAN MEJA KAYU TEBAL PEMBATAS PANGGUNG & PANEL TOKO
                    MimirCounterPlank()

                    // 3. PANEL KAYU UTAMA (Tab + Konten)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(MimirWoodFrame)
                            .border(2.dp, MimirWoodFrameHi)
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // 4 Tab Sejajar Kayu/Emas: IKAN | BAIT | ROD | PET
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            MimirTabButton(
                                label = "IKAN ${inventoryState.totalFishCount}",
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                modifier = Modifier.weight(1f)
                            )
                            MimirTabButton(
                                label = if (canClaimFreeDailyBait) {
                                    "BAIT ${inventoryState.totalBaitCount}!"
                                } else {
                                    "BAIT ${inventoryState.totalBaitCount}"
                                },
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                modifier = Modifier.weight(1f)
                            )
                            MimirTabButton(
                                label = "ROD ${FishingRodTier.SHOP_RODS.size}",
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                modifier = Modifier.weight(1f)
                            )
                            MimirTabButton(
                                label = "PET ${inventoryState.unlockedChibiPets.size}",
                                selected = selectedTab == 3,
                                onClick = { selectedTab = 3 },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        when (selectedTab) {
                            0 -> MimirFishSellTab(
                                inventoryState = inventoryState,
                                ownedFishList = ownedFishList,
                                selectedFish = activeSelectedFish,
                                inventoryItems = inventoryItems,
                                onSelectFish = { selectedFishState = it },
                                onSellFish = onSellFish,
                                onSellCommonRareFish = onSellCommonRareFish,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                            1 -> MimirBaitShopTab(
                                inventoryState = inventoryState,
                                inventoryItems = inventoryItems,
                                canClaimFreeDailyBait = canClaimFreeDailyBait,
                                onClaimDailyFreeBait = onClaimDailyFreeBait,
                                onBuyBait = onBuyBait,
                                onSelectBait = onSelectBait,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                            2 -> MimirRodShopTab(
                                inventoryState = inventoryState,
                                inventoryItems = inventoryItems,
                                onBuyRod = onBuyRod,
                                onEquipRod = onEquipRod,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                            else -> MimirChibiPetTab(
                                inventoryState = inventoryState,
                                inventoryItems = inventoryItems,
                                chibiPetIcons = chibiPetIcons,
                                onConvertFishToChibiPet = { species ->
                                    if (evolvingSpecies == null) {
                                        onConvertFishToChibiPet(species)
                                        evolvingSpecies = species
                                        onEvolutionRitualCue(false, species.rarity == FishRarity.SAGA)
                                    }
                                },
                                onToggleChibiPetActive = onToggleChibiPetActive,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        }
                    }
                }

                // Overlay Ritual Evolusi ala Pokémon di atas panel Mimir Shop saat convert ikan MITOS/SAGA!
                val activeEvolve = evolvingSpecies
                if (activeEvolve != null) {
                    ChibiPetEvolutionRitualOverlay(
                        species = activeEvolve,
                        inventoryItems = inventoryItems,
                        chibiPetIcon = chibiPetIcons[activeEvolve],
                        reduceFlashing = reduceFlashing,
                        onRevealCue = {
                            onEvolutionRitualCue(true, activeEvolve.rarity == FishRarity.SAGA)
                        },
                        onFinished = {
                            evolvingSpecies = null
                        }
                    )
                }
            }

            // Tirai Ombak Laut Pixel-Art menyapu masuk & keluar Mimir Shop!
            MimirOceanWaveCurtain(progress = waveP)
        }
    }
}

@Composable
private fun MimirShopTopStage(
    coins: Int,
    speechText: String,
    inventoryItems: LoadedInventoryItemsAtlas?,
    fishermanPortrait: ImageBitmap?,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(168.dp)
            .background(MimirSkyNight)
            .drawBehind {
                // Bintang piksel halus di langit malam Mimir Shop.
                val px = (size.width / 110f).coerceIn(2f, 4f)
                val starCoords = arrayOf(
                    0.64f to 0.14f,
                    0.38f to 0.22f,
                    0.78f to 0.30f,
                    0.22f to 0.18f,
                    0.52f to 0.34f
                )
                for ((sx, sy) in starCoords) {
                    drawRect(
                        color = MimirSkyStar.copy(alpha = 0.78f),
                        topLeft = Offset(size.width * sx, size.height * sy),
                        size = Size(px, px)
                    )
                }
            }
    ) {
        // Baris atas: Koin Emas (kiri), Plakat Nama MIMIR SHOP (tengah), Tombol X Merah (kanan)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Kotak Koin Emas (kiri atas)
            PixelBevelBox(
                fill = MimirWoodRecess,
                hi = MimirWoodTabIdleHi,
                shadow = MimirWoodTabIdleShadow,
                modifier = Modifier.height(34.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ItemPixelIcon(
                        itemId = "gold_coin",
                        inventoryItems = inventoryItems,
                        sizeDp = 18.dp
                    )
                    Text(
                        text = "$coins",
                        color = MimirGold,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                }
            }

            // Plakat kayu ringkas nama "MIMIR SHOP"
            PixelBevelBox(
                fill = MimirWoodTabIdle,
                hi = MimirWoodTabIdleHi,
                shadow = MimirWoodTabIdleShadow,
                modifier = Modifier.height(28.dp)
            ) {
                Text(
                    text = "MIMIR SHOP",
                    color = MimirBubbleCream,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            // Tombol Tutup X Merah (kanan atas)
            PixelBevelBox(
                fill = MimirRedBtn,
                hi = MimirRedBtnHi,
                shadow = MimirRedBtnShadow,
                modifier = Modifier
                    .size(36.dp)
                    .clickable(onClick = onDismiss)
            ) {
                Text(
                    text = "X",
                    color = Color.White,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
        }

        // NPC Mimir berdiri di sisi kiri meja + Gelembung Dialog krem di sisi kanan
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, end = 12.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // NPC Mimir (pakai sprite pixel art asli fishermanPortrait dengan FilterQuality.None)
            Box(
                modifier = Modifier.size(92.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                if (fishermanPortrait != null) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawImage(
                            image = fishermanPortrait,
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            filterQuality = FilterQuality.None
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .background(Color(0xFF2E7C78))
                            .border(2.dp, MimirOutline)
                    )
                }
            }

            // Gelembung Dialog Krem Parchment
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = 34.dp)
            ) {
                PixelBevelBox(
                    fill = MimirBubbleCream,
                    hi = MimirBubbleCreamHi,
                    shadow = MimirBubbleCreamShadow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = speechText,
                        color = MimirInkDark,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 9.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MimirCounterPlank() {
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(MimirOutline))
        Box(modifier = Modifier.fillMaxWidth().height(3.dp).background(MimirCounterTop))
        Box(modifier = Modifier.fillMaxWidth().height(12.dp).background(MimirCounterMid))
        Box(modifier = Modifier.fillMaxWidth().height(3.dp).background(MimirCounterBot))
        Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(MimirOutline))
    }
}

@Composable
private fun MimirTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    PixelBevelBox(
        fill = if (selected) MimirGold else MimirWoodTabIdle,
        hi = if (selected) MimirGoldHi else MimirWoodTabIdleHi,
        shadow = if (selected) MimirGoldShadow else MimirWoodTabIdleShadow,
        modifier = modifier
            .height(38.dp)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (selected) MimirInkDark else MimirTextLight,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun MimirFishSellTab(
    inventoryState: WorldInventoryState,
    ownedFishList: List<FishSpecies>,
    selectedFish: FishSpecies?,
    inventoryItems: LoadedInventoryItemsAtlas?,
    onSelectFish: (FishSpecies) -> Unit,
    onSellFish: (FishSpecies, Int) -> Unit,
    onSellCommonRareFish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeSellValue = remember(inventoryState.fishCounts) {
        inventoryState.fishCounts.entries
            .filter { (sp, qty) -> qty > 0 && sp.rarity.ordinal <= FishRarity.RARE.ordinal }
            .sumOf { (sp, qty) -> sp.sellPriceCoins * qty }
    }
    val totalGridCells = maxOf(12, ((ownedFishList.size + 3) / 4) * 4)
    val rowIndices = remember(totalGridCells) { (0 until totalGridCells step 4).toList() }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Grid 4x3 Slot Ikan Kayu Persis Ilustrasi 1
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(MimirWoodRecess)
                .border(2.dp, MimirOutline)
                .padding(2.dp)
                .border(1.5.dp, MimirWoodFrameHi)
                .padding(6.dp)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 2.dp)
            ) {
                items(rowIndices) { startIdx ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (col in 0 until 4) {
                            val idx = startIdx + col
                            val fish = ownedFishList.getOrNull(idx)
                            val qty = if (fish != null) (inventoryState.fishCounts[fish] ?: 0) else 0
                            val isSelected = fish != null && fish == selectedFish
                            MimirFishGridCell(
                                fish = fish,
                                count = qty,
                                isSelected = isSelected,
                                inventoryItems = inventoryItems,
                                onClick = { if (fish != null) onSelectFish(fish) },
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                            )
                        }
                    }
                }
            }
        }

        // 2. Kotak Detail Ikan Terpilih + Tombol JUAL 1 (Hijau) & JUAL SEMUA (Emas)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MimirWoodRecess)
                .border(2.dp, MimirOutline)
                .padding(2.dp)
                .border(1.5.dp, MimirWoodFrameHi)
                .padding(10.dp)
        ) {
            if (selectedFish == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "KOSONG",
                        color = MimirTextSub,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            } else {
                val qty = (inventoryState.fishCounts[selectedFish] ?: 0).coerceAtLeast(0)
                val totalVal = selectedFish.sellPriceCoins * qty
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PixelBevelBox(
                            fill = fishIconBoxColor(selectedFish.rarity),
                            hi = fishIconBoxColor(selectedFish.rarity).lighten(0.18f),
                            shadow = fishIconBoxColor(selectedFish.rarity).darken(0.32f),
                            modifier = Modifier.size(52.dp)
                        ) {
                            ItemPixelIcon(
                                itemId = selectedFish.itemId,
                                inventoryItems = inventoryItems,
                                sizeDp = 40.dp
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = selectedFish.displayName,
                                    color = MimirTextLight,
                                    fontFamily = RoxPixelDisplayFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Box(
                                    modifier = Modifier
                                        .background(fishRarityPillColor(selectedFish.rarity))
                                        .border(1.dp, MimirOutline)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = selectedFish.rarity.label.uppercase(),
                                        color = Color.White,
                                        fontFamily = RoxPixelDisplayFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 8.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                            Text(
                                text = "${selectedFish.sellPriceCoins}g · x$qty",
                                color = MimirTextSub,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "TOTAL",
                                color = MimirTextSub,
                                fontFamily = RoxPixelDisplayFamily,
                                fontSize = 8.sp
                            )
                            Text(
                                text = "$totalVal",
                                color = MimirGold,
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PixelBevelBox(
                            fill = MimirGreen,
                            hi = MimirGreenHi,
                            shadow = MimirGreenShadow,
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clickable(enabled = qty > 0) { onSellFish(selectedFish, 1) }
                        ) {
                            Text(
                                text = "JUAL 1",
                                color = Color.White,
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                        PixelBevelBox(
                            fill = MimirGold,
                            hi = MimirGoldHi,
                            shadow = MimirGoldShadow,
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clickable(enabled = qty > 0) { onSellFish(selectedFish, qty) }
                        ) {
                            Text(
                                text = "JUAL SEMUA",
                                color = MimirInkDark,
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        // 3. Tombol Hijau Penuh Bawah: JUAL BIASA + LANGKA · <total>
        val quickEnabled = safeSellValue > 0
        PixelBevelBox(
            fill = if (quickEnabled) MimirGreen else MimirWoodTabIdle,
            hi = if (quickEnabled) MimirGreenHi else MimirWoodTabIdleHi,
            shadow = if (quickEnabled) MimirGreenShadow else MimirWoodTabIdleShadow,
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clickable(enabled = quickEnabled, onClick = onSellCommonRareFish)
        ) {
            Text(
                text = "JUAL BIASA + LANGKA · $safeSellValue",
                color = if (quickEnabled) Color.White else MimirTextSub,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MimirFishGridCell(
    fish: FishSpecies?,
    count: Int,
    isSelected: Boolean,
    inventoryItems: LoadedInventoryItemsAtlas?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fill = when {
        isSelected -> MimirBlueSelected
        else -> MimirWoodSlot
    }
    val hi = if (isSelected) MimirBlueSelectedHi else MimirWoodSlotHi
    val shadow = if (isSelected) MimirBlueSelectedShadow else MimirWoodSlotShadow
    val outerBorder = if (isSelected) MimirGold else MimirOutline

    Box(
        modifier = modifier
            .background(fill)
            .border(if (isSelected) 2.5.dp else 1.5.dp, outerBorder)
            .drawBehind {
                val b = 2.dp.toPx()
                drawRect(hi, Offset(b, b), Size(size.width - b * 2f, b))
                drawRect(hi, Offset(b, b), Size(b, size.height - b * 2f))
                drawRect(shadow, Offset(b, size.height - b * 2f), Size(size.width - b * 2f, b))
                drawRect(shadow, Offset(size.width - b * 2f, b), Size(b, size.height - b * 2f))
            }
            .clickable(enabled = fish != null, onClick = onClick)
    ) {
        if (fish != null) {
            ItemPixelIcon(
                itemId = fish.itemId,
                inventoryItems = inventoryItems,
                sizeDp = 42.dp,
                modifier = Modifier.align(Alignment.Center)
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(MimirOutline.copy(alpha = 0.88f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "$count",
                    color = Color.White,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun MimirBaitShopTab(
    inventoryState: WorldInventoryState,
    inventoryItems: LoadedInventoryItemsAtlas?,
    canClaimFreeDailyBait: Boolean,
    onClaimDailyFreeBait: () -> Unit,
    onBuyBait: (FishingBaitType, Boolean) -> Unit,
    onSelectBait: (FishingBaitType) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBait = inventoryState.activeBait
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Strip Hijau Gelap Reset 07:00 Persis Ilustrasi 2
        val stripFill = if (canClaimFreeDailyBait) MimirGreen else MimirGreenStripBg
        val stripHi = if (canClaimFreeDailyBait) MimirGreenHi else MimirGreenStripHi
        val stripBorder = if (canClaimFreeDailyBait) MimirGold else MimirOutline
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(stripFill)
                .border(2.dp, stripBorder)
                .drawBehind {
                    val b = 2.dp.toPx()
                    drawRect(stripHi, Offset(b, b), Size(size.width - b * 2f, b))
                }
                .clickable(enabled = canClaimFreeDailyBait, onClick = onClaimDailyFreeBait)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "GRATIS +10",
                color = if (canClaimFreeDailyBait) Color.White else Color(0xFFC9EED4),
                fontFamily = RoxPixelDisplayFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            if (canClaimFreeDailyBait) {
                Box(
                    modifier = Modifier
                        .background(MimirGold)
                        .border(1.dp, MimirOutline)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "KLAIM",
                        color = MimirInkDark,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp
                    )
                }
            } else {
                Text(
                    text = "07.00",
                    color = Color.White,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }
        }

        // Daftar Vertikal 6 Umpan (Normal Bait + 5 Boost Bait +100%..+130%)
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            contentPadding = PaddingValues(bottom = 4.dp)
        ) {
            items(FishingBaitType.entries, key = { it.itemId }) { bait ->
                val stock = inventoryState.baitCount(bait)
                val isSelected = activeBait == bait && stock > 0
                val canBuy1 = inventoryState.coins >= bait.priceSingleCoins
                val canBuy5 = inventoryState.coins >= bait.pricePack5Coins
                val boxColor = baitIconBoxColor(bait)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MimirWoodRecess)
                        .border(
                            width = if (isSelected) 2.5.dp else 2.dp,
                            color = if (isSelected) MimirGreenActiveBorder else MimirOutline
                        )
                        .padding(2.dp)
                        .border(1.dp, MimirWoodFrameHi.copy(alpha = 0.65f))
                        .clickable(enabled = stock > 0) { onSelectBait(bait) }
                        .padding(horizontal = 9.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    PixelBevelBox(
                        fill = boxColor,
                        hi = boxColor.lighten(0.18f),
                        shadow = boxColor.darken(0.32f),
                        modifier = Modifier.size(46.dp)
                    ) {
                        ItemPixelIcon(
                            itemId = bait.itemId,
                            inventoryItems = inventoryItems,
                            sizeDp = 34.dp
                        )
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
                                text = shortBaitName(bait),
                                color = MimirTextLight,
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .background(MimirGreen)
                                        .border(1.dp, MimirOutline)
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = "AKTIF",
                                        color = Color.White,
                                        fontFamily = RoxPixelDisplayFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 8.sp
                                    )
                                }
                            }
                        }
                        Text(
                            text = when {
                                bait == FishingBaitType.GOD_BAIT -> "x$stock · 7x · SPD +${bait.biteSpeedBonusPct}%"
                                bait.isBoostBait -> "x$stock · +${bait.rateBonusPct}% · SPD +${bait.biteSpeedBonusPct}%"
                                else -> "x$stock"
                            },
                            color = if (bait == FishingBaitType.GOD_BAIT) MimirGold else MimirTextSub,
                            fontFamily = RoxPixelDisplayFamily,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        MimirGoldPriceButton(
                            label = "+1 · ${bait.priceSingleCoins}g",
                            enabled = canBuy1,
                            onClick = { onBuyBait(bait, false) }
                        )
                        MimirGoldPriceButton(
                            label = "+5 · ${bait.pricePack5Coins}g",
                            enabled = canBuy5,
                            onClick = { onBuyBait(bait, true) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MimirRodShopTab(
    inventoryState: WorldInventoryState,
    inventoryItems: LoadedInventoryItemsAtlas?,
    onBuyRod: (FishingRodTier) -> Unit,
    onEquipRod: (FishingRodTier) -> Unit,
    modifier: Modifier = Modifier
) {
    val displayedRods = remember(inventoryState.hasFishingRod) {
        buildList {
            if (inventoryState.hasFishingRod) {
                add(FishingRodTier.BAMBOO)
            }
            addAll(FishingRodTier.SHOP_RODS)
        }
    }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(7.dp),
        contentPadding = PaddingValues(bottom = 4.dp)
    ) {
        items(displayedRods, key = { it.itemId }) { rod ->
            val owned = inventoryState.ownsRod(rod)
            val equipped = inventoryState.equippedRodTier == rod
            val canAfford = inventoryState.coins >= rod.priceCoins
            val boxColor = rodIconBoxColor(rod)
            val statLine = when {
                rod == FishingRodTier.GOD -> "+200% · 7x · SPD +${rod.biteSpeedBonusPct}%"
                rod.isShopRod -> "+${rod.easeBonusPct}% · SPD +${rod.biteSpeedBonusPct}%"
                else -> "STARTER"
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MimirWoodRecess)
                    .border(
                        width = if (equipped) 2.5.dp else 2.dp,
                        color = if (equipped) MimirGreenActiveBorder else MimirOutline
                    )
                    .padding(2.dp)
                    .border(1.dp, MimirWoodFrameHi.copy(alpha = 0.65f))
                    .padding(horizontal = 9.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                PixelBevelBox(
                    fill = boxColor,
                    hi = boxColor.lighten(0.18f),
                    shadow = boxColor.darken(0.32f),
                    modifier = Modifier.size(46.dp)
                ) {
                    ItemPixelIcon(
                        itemId = rod.itemId,
                        inventoryItems = inventoryItems,
                        sizeDp = 34.dp
                    )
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
                            color = MimirTextLight,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (equipped) {
                            Box(
                                modifier = Modifier
                                    .background(MimirGreen)
                                    .border(1.dp, MimirOutline)
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "DIPAKAI",
                                    color = Color.White,
                                    fontFamily = RoxPixelDisplayFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 8.sp
                                )
                            }
                        }
                    }
                    Text(
                        text = statLine,
                        color = if (rod.isShopRod) MimirGold else MimirTextSub,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                when {
                    equipped -> PixelBevelBox(
                        fill = MimirWoodTabIdle,
                        hi = MimirWoodTabIdleHi,
                        shadow = MimirWoodTabIdleShadow,
                        modifier = Modifier
                            .widthIn(min = 66.dp)
                            .height(36.dp)
                    ) {
                        Text(
                            text = "AKTIF",
                            color = MimirTextSub,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                    }
                    owned -> PixelBevelBox(
                        fill = MimirGreen,
                        hi = MimirGreenHi,
                        shadow = MimirGreenShadow,
                        modifier = Modifier
                            .widthIn(min = 66.dp)
                            .height(36.dp)
                            .clickable { onEquipRod(rod) }
                    ) {
                        Text(
                            text = "PAKAI",
                            color = Color.White,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                    }
                    else -> PixelBevelBox(
                        fill = if (canAfford) MimirGold else MimirGoldDisabled,
                        hi = if (canAfford) MimirGoldHi else MimirWoodTabIdleHi,
                        shadow = if (canAfford) MimirGoldShadow else MimirWoodTabIdleShadow,
                        modifier = Modifier
                            .widthIn(min = 84.dp)
                            .height(36.dp)
                            .clickable { onBuyRod(rod) }
                    ) {
                        Text(
                            text = "BELI ${rod.priceCoins}g",
                            color = if (canAfford) MimirInkDark else MimirTextSub,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 9.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MimirChibiPetTab(
    inventoryState: WorldInventoryState,
    inventoryItems: LoadedInventoryItemsAtlas?,
    chibiPetIcons: Map<FishSpecies, ImageBitmap>,
    onConvertFishToChibiPet: (FishSpecies) -> Unit,
    onToggleChibiPetActive: (FishSpecies) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(7.dp),
        contentPadding = PaddingValues(bottom = 4.dp)
    ) {
        items(FishSpecies.CHIBI_PET_SPECIES, key = { it.itemId }) { species ->
            val unlocked = inventoryState.hasChibiPet(species)
            val active = inventoryState.isChibiPetActive(species)
            val fishStock = inventoryState.fishCount(species)
            val canConvert = !unlocked && fishStock >= 1
            val boxColor = fishIconBoxColor(species.rarity)
            val petIcon = chibiPetIcons[species]

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MimirWoodRecess)
                    .border(
                        width = if (active) 2.5.dp else 2.dp,
                        color = if (active) MimirGreenActiveBorder else MimirOutline
                    )
                    .padding(2.dp)
                    .border(1.dp, MimirWoodFrameHi.copy(alpha = 0.65f))
                    .padding(horizontal = 9.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                PixelBevelBox(
                    fill = boxColor,
                    hi = boxColor.lighten(0.18f),
                    shadow = boxColor.darken(0.32f),
                    modifier = Modifier.size(46.dp)
                ) {
                    if (petIcon != null) {
                        Canvas(modifier = Modifier.size(38.dp)) {
                            drawImage(
                                image = petIcon,
                                dstOffset = IntOffset.Zero,
                                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                filterQuality = FilterQuality.None
                            )
                        }
                    } else {
                        ItemPixelIcon(
                            itemId = species.itemId,
                            inventoryItems = inventoryItems,
                            sizeDp = 34.dp
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = species.displayName,
                            color = MimirTextLight,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box(
                            modifier = Modifier
                                .background(fishRarityPillColor(species.rarity))
                                .border(1.dp, MimirOutline)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = species.rarity.label,
                                color = Color.White,
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 8.sp,
                                maxLines = 1
                            )
                        }
                    }
                    Text(
                        text = when {
                            active -> "CHIBI · AKTIF"
                            unlocked -> "CHIBI · SIMPAN"
                            else -> "x$fishStock / 1"
                        },
                        color = when {
                            active -> Color(0xFF7BF08C)
                            unlocked -> MimirTextSub
                            canConvert -> MimirGold
                            else -> MimirTextSub
                        },
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                when {
                    active -> PixelBevelBox(
                        fill = MimirGreen,
                        hi = MimirGreenHi,
                        shadow = MimirGreenShadow,
                        modifier = Modifier
                            .widthIn(min = 78.dp)
                            .height(36.dp)
                            .clickable { onToggleChibiPetActive(species) }
                    ) {
                        Text(
                            text = "AKTIF",
                            color = Color.White,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                    }
                    unlocked -> PixelBevelBox(
                        fill = MimirWoodTabIdle,
                        hi = MimirWoodTabIdleHi,
                        shadow = MimirWoodTabIdleShadow,
                        modifier = Modifier
                            .widthIn(min = 78.dp)
                            .height(36.dp)
                            .clickable { onToggleChibiPetActive(species) }
                    ) {
                        Text(
                            text = "SIMPAN",
                            color = MimirTextLight,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                    }
                    else -> PixelBevelBox(
                        fill = if (canConvert) MimirGold else MimirGoldDisabled,
                        hi = if (canConvert) MimirGoldHi else MimirWoodTabIdleHi,
                        shadow = if (canConvert) MimirGoldShadow else MimirWoodTabIdleShadow,
                        modifier = Modifier
                            .widthIn(min = 84.dp)
                            .height(36.dp)
                            .clickable(enabled = canConvert) { onConvertFishToChibiPet(species) }
                    ) {
                        Text(
                            text = if (canConvert) "CONVERT" else "0/1",
                            color = if (canConvert) MimirInkDark else MimirTextSub,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 9.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MimirGoldPriceButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    PixelBevelBox(
        fill = if (enabled) MimirGold else MimirGoldDisabled,
        hi = if (enabled) MimirGoldHi else MimirWoodTabIdleHi,
        shadow = if (enabled) MimirGoldShadow else MimirWoodTabIdleShadow,
        modifier = Modifier
            .height(36.dp)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (enabled) MimirInkDark else MimirTextSub,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp)
        )
    }
}

@Composable
private fun PixelBevelBox(
    fill: Color,
    hi: Color,
    shadow: Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .background(fill)
            .border(2.dp, MimirOutline)
            .drawBehind {
                val b = 2.dp.toPx()
                drawRect(hi, Offset(b, b), Size(size.width - b * 2f, b))
                drawRect(hi, Offset(b, b), Size(b, size.height - b * 2f))
                drawRect(shadow, Offset(b, size.height - b * 2f), Size(size.width - b * 2f, b))
                drawRect(shadow, Offset(size.width - b * 2f, b), Size(b, size.height - b * 2f))
            },
        contentAlignment = Alignment.Center,
        content = content
    )
}

@Composable
private fun ItemPixelIcon(
    itemId: String,
    inventoryItems: LoadedInventoryItemsAtlas?,
    sizeDp: Dp,
    modifier: Modifier = Modifier
) {
    val srcOffset = remember(inventoryItems, itemId) { inventoryItems?.iconSrcOffset(itemId) }
    if (inventoryItems != null && srcOffset != null) {
        Canvas(modifier = modifier.size(sizeDp)) {
            drawImage(
                image = inventoryItems.itemsSheet,
                srcOffset = srcOffset,
                srcSize = inventoryItems.iconSrcSize(),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                filterQuality = FilterQuality.None
            )
        }
    } else {
        Box(
            modifier = modifier
                .size(sizeDp * 0.65f)
                .background(MimirGold)
                .border(1.dp, MimirOutline)
        )
    }
}

private fun shortBaitName(bait: FishingBaitType): String = when (bait) {
    FishingBaitType.NORMAL -> "Normal Bait"
    FishingBaitType.GOLDEN_WORM -> "Golden Worm"
    FishingBaitType.GLOWING_SHRIMP -> "Glowing Shrimp"
    FishingBaitType.DEEP_SQUID -> "Deep Squid"
    FishingBaitType.ABYSSAL_MEAT -> "Abyssal Meat"
    FishingBaitType.LEVIATHAN_RUNE -> "Leviathan Rune"
    FishingBaitType.GOD_BAIT -> "God Bait"
}

private fun fishIconBoxColor(rarity: FishRarity): Color = when (rarity) {
    FishRarity.COMMON -> Color(0xFF4A3728)
    FishRarity.UNCOMMON -> Color(0xFF28693E)
    FishRarity.RARE -> MimirBlueSelected
    FishRarity.EPIC -> Color(0xFF6B39B8)
    FishRarity.MYTHIC -> Color(0xFF9C6D14)
    FishRarity.SAGA -> Color(0xFF0E6B5C)
}

private fun fishRarityPillColor(rarity: FishRarity): Color = when (rarity) {
    FishRarity.COMMON -> Color(0xFF5A4E44)
    FishRarity.UNCOMMON -> MimirGreen
    FishRarity.RARE -> MimirBlueSelected
    FishRarity.EPIC -> Color(0xFF7B42D1)
    FishRarity.MYTHIC -> Color(0xFFC28212)
    FishRarity.SAGA -> Color(0xFF14A388)
}

private fun baitIconBoxColor(bait: FishingBaitType): Color = when (bait) {
    FishingBaitType.NORMAL -> Color(0xFF4E3B2B)
    FishingBaitType.GOLDEN_WORM -> Color(0xFF614D17)
    FishingBaitType.GLOWING_SHRIMP -> MimirBlueSelected
    FishingBaitType.DEEP_SQUID -> Color(0xFF6B39B8)
    FishingBaitType.ABYSSAL_MEAT -> Color(0xFF992434)
    FishingBaitType.LEVIATHAN_RUNE -> Color(0xFF1E6E46)
    FishingBaitType.GOD_BAIT -> Color(0xFF148BA3)
}

private fun rodIconBoxColor(rod: FishingRodTier): Color = when (rod) {
    FishingRodTier.BAMBOO -> Color(0xFF4E3B2B)
    FishingRodTier.STEEL -> Color(0xFF4F5E73)
    FishingRodTier.DIAMOND -> MimirBlueSelected
    FishingRodTier.ZOMBIE -> Color(0xFF286E43)
    FishingRodTier.GOLDEN -> Color(0xFF7A5B14)
    FishingRodTier.HEAVENLY -> Color(0xFF3982BD)
    FishingRodTier.HELL -> Color(0xFF942030)
    FishingRodTier.YGGDRASIL -> Color(0xFF6B39B8)
    FishingRodTier.GOD -> Color(0xFF9E7412)
}

private fun Color.lighten(amount: Float): Color = Color(
    red = (red + (1f - red) * amount).coerceIn(0f, 1f),
    green = (green + (1f - green) * amount).coerceIn(0f, 1f),
    blue = (blue + (1f - blue) * amount).coerceIn(0f, 1f),
    alpha = alpha
)

private fun Color.darken(amount: Float): Color = Color(
    red = (red * (1f - amount)).coerceIn(0f, 1f),
    green = (green * (1f - amount)).coerceIn(0f, 1f),
    blue = (blue * (1f - amount)).coerceIn(0f, 1f),
    alpha = alpha
)
