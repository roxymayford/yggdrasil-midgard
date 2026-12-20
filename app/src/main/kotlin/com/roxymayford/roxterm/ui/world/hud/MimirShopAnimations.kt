package com.roxymayford.roxterm.ui.world.hud

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.domain.model.FishRarity
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.world.render.LoadedInventoryItemsAtlas
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val WaveDeepSea = Color(0xFF0C2E4E)
private val WaveMidSea = Color(0xFF1A6FA3)
private val WaveBrightSurf = Color(0xFF49D2F5)
private val WaveFoam = Color(0xFFEEFAFF)
private val WaveInk = Color(0xFF0A1624)

private val RitualBgDark = Color(0xFF090714)
private val RitualSagaPrimary = Color(0xFF3BF5C8)
private val RitualSagaGlow = Color(0xFF139E8A)
private val RitualMythicPrimary = Color(0xFFFFD046)
private val RitualMythicGlow = Color(0xFFB56BF5)
private val RitualHeartPink = Color(0xFFFF5C8A)

/**
 * Tirai ombak laut pixel-art 3 lapis (`60 fps`, nol alokasi di fase Draw) untuk animasi
 * masuk & keluar **Mimir Shop**:
 * - `progress: 0f..0.48f` -> ombak pasang menyapu naik dari bawah ke puncak layar;
 * - `progress: 0.48f..1.0f` -> ombak surut kembali ke bawah dengan buih putih & gelembung air!
 */
@Composable
internal fun MimirOceanWaveCurtain(
    progress: Float,
    modifier: Modifier = Modifier
) {
    if (progress <= 0.002f || progress >= 0.998f) return
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        // Kurva ketinggian pasang-surut mulus: 0 -> naik penuh (0.46) -> turun kembali (1.0)
        val crestCoverage = if (progress <= 0.46f) {
            val t = (progress / 0.46f).coerceIn(0f, 1f)
            // Ease-out cepat saat ombak menghantam naik
            1f - (1f - t) * (1f - t)
        } else {
            val t = ((progress - 0.46f) / 0.54f).coerceIn(0f, 1f)
            // Ease-in-out mulus saat air surut ke bawah
            1f - (t * t * (3f - 2f * t))
        }
        val baseTopY = h * (1.08f - crestCoverage * 1.24f)
        val px = (w / 72f).coerceIn(4f, 10f)
        val cols = (w / px).toInt() + 2
        val wavePhase = progress * 11.5f

        for (ci in 0 until cols) {
            val x = ci * px
            val nx = ci.toFloat() / cols.coerceAtLeast(1).toFloat()

            // Lapisan 1 (belakang): ombak laut dalam lebih tinggi sedikit
            val crest1 = sin(nx * 2f * PI + wavePhase * 1.15f).toFloat() * px * 2.4f +
                cos(nx * 5f * PI - wavePhase * 0.8f).toFloat() * px * 1.1f
            val top1 = ((baseTopY - px * 2.5f + crest1) / px).roundToInt() * px
            if (top1 < h) {
                drawRect(
                    color = WaveDeepSea.copy(alpha = 0.94f),
                    topLeft = Offset(x, top1.coerceAtLeast(0f)),
                    size = Size(px + 0.5f, (h - top1.coerceAtLeast(0f)).coerceAtLeast(0f))
                )
            }

            // Lapisan 2 (tengah): ombak biru-turqoise cerah
            val crest2 = sin(nx * 3f * PI - wavePhase * 1.45f + 1.2f).toFloat() * px * 2.0f
            val top2 = ((baseTopY + crest2) / px).roundToInt() * px
            if (top2 < h) {
                drawRect(
                    color = WaveMidSea.copy(alpha = 0.96f),
                    topLeft = Offset(x, top2.coerceAtLeast(0f)),
                    size = Size(px + 0.5f, (h - top2.coerceAtLeast(0f)).coerceAtLeast(0f))
                )
                // Bibir ombak cyan cerah + buih piksel putih tajam
                drawRect(
                    color = WaveBrightSurf,
                    topLeft = Offset(x, top2),
                    size = Size(px + 0.5f, px * 2.2f)
                )
                drawRect(
                    color = WaveFoam,
                    topLeft = Offset(x, top2 - px * 0.6f),
                    size = Size(px + 0.5f, px * 1.1f)
                )
                drawRect(
                    color = WaveInk.copy(alpha = 0.55f),
                    topLeft = Offset(x, top2 - px * 1.1f),
                    size = Size(px + 0.5f, px * 0.5f)
                )
            }
        }

        // Gelembung & cipratan air piksel mengapung di sekitar puncak ombak
        for (bi in 0 until 18) {
            val seed = (bi * 37 + 13) % 100
            val bx = ((seed / 100f) * w / px).roundToInt() * px
            val rise = ((progress * 1.9f + (bi * 0.17f)) % 1f)
            val by = ((baseTopY + (bi % 5 - 1.5f) * px * 4.5f - rise * px * 9f) / px).roundToInt() * px
            if (by in 0f..h) {
                val bSize = if (bi % 3 == 0) px * 1.5f else px
                val bColor = if (bi % 2 == 0) WaveFoam else WaveBrightSurf
                drawRect(
                    color = bColor.copy(alpha = (0.85f * (1f - rise * 0.6f)).coerceIn(0.2f, 0.9f)),
                    topLeft = Offset(bx, by),
                    size = Size(bSize, bSize)
                )
            }
        }
    }
}

/**
 * Overlay **Ritual Evolusi ala Pokémon** saat pemain mengonversi ikan **MITOS / SAGA**
 * menjadi **Pet Chibi** di tab `PET` Mimir Shop:
 * - **Fase 1 (`0.00..0.25`):** Lingkaran rune berputar & partikel energi mengalir masuk ke ikan.
 * - **Fase 2 (`0.25..0.66`):** Siluet putih bercahaya ikan <-> Pet Chibi bergantian semakin cepat!
 * - **Fase 3 (`0.66..1.00`):** Ledakan cahaya supernova + bintang/hati + Pet Chibi muncul memantul ceria!
 */
@Composable
internal fun ChibiPetEvolutionRitualOverlay(
    species: FishSpecies,
    inventoryItems: LoadedInventoryItemsAtlas?,
    chibiPetIcon: ImageBitmap?,
    reduceFlashing: Boolean,
    onRevealCue: () -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val progressAnim = remember(species) { Animatable(0f) }
    val isSaga = species.rarity == FishRarity.SAGA
    val primaryCol = if (isSaga) RitualSagaPrimary else RitualMythicPrimary
    val glowCol = if (isSaga) RitualSagaGlow else RitualMythicGlow
    val fishSrcOffset = remember(inventoryItems, species) { inventoryItems?.iconSrcOffset(species.itemId) }
    val fishSrcSize = remember(inventoryItems) { inventoryItems?.iconSrcSize() ?: IntSize(32, 32) }

    LaunchedEffect(species) {
        progressAnim.snapTo(0f)
        // Fase 1 + 2: 0f -> 0.66f (~2.25 detik ritual & evolusi)
        progressAnim.animateTo(
            targetValue = 0.66f,
            animationSpec = tween(durationMillis = 2_250, easing = LinearEasing)
        )
        onRevealCue()
        // Fase 3: 0.66f -> 1.0f (~1.25 detik supernova & selebrasi Pet Chibi)
        progressAnim.animateTo(
            targetValue = 1.0f,
            animationSpec = tween(durationMillis = 1_250, easing = LinearEasing)
        )
        onFinished()
    }

    val p = progressAnim.value
    val isRevealed = p >= 0.66f
    val revealT = ((p - 0.66f) / 0.34f).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (p >= 0.72f) {
                    onFinished()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // 1. Latar belakang mistis, pilar cahaya, lingkaran rune berputar, & partikel bintang (60 fps Canvas)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.45f
            val px = (w / 84f).coerceIn(3f, 7f)

            // Tirai gelap mistis (fade in cepat di awal)
            val bgAlpha = (p / 0.12f).coerceIn(0f, 0.93f)
            drawRect(color = RitualBgDark.copy(alpha = bgAlpha))

            // Pilar cahaya vertikal ilahi selama Fase 2 & puncak Fase 3
            if (p >= 0.22f) {
                val pillarT = if (p < 0.66f) {
                    ((p - 0.22f) / 0.44f).coerceIn(0f, 1f)
                } else {
                    (1f - revealT * 0.75f).coerceIn(0.20f, 1f)
                }
                val pillarW = w * (0.14f + pillarT * 0.34f)
                drawRect(
                    color = glowCol.copy(alpha = (0.28f * pillarT).coerceIn(0f, 0.36f)),
                    topLeft = Offset(cx - pillarW * 0.5f, 0f),
                    size = Size(pillarW, h),
                    blendMode = BlendMode.Plus
                )
                val coreW = pillarW * 0.42f
                drawRect(
                    color = primaryCol.copy(alpha = (0.34f * pillarT).coerceIn(0f, 0.45f)),
                    topLeft = Offset(cx - coreW * 0.5f, 0f),
                    size = Size(coreW, h),
                    blendMode = BlendMode.Plus
                )
            }

            // Lingkaran Rune Ritual Berputar di tengah
            val ringRadius = (minOf(w, h) * 0.26f) * (0.65f + (p / 0.25f).coerceIn(0f, 0.35f))
            val rotRad = p * 9.5f
            drawCircle(
                color = glowCol.copy(alpha = 0.26f),
                radius = ringRadius * 1.12f,
                center = Offset(cx, cy),
                blendMode = BlendMode.Plus
            )
            // 16 titik rune piksel mengorbit lingkaran sihir
            for (k in 0 until 16) {
                val ang = rotRad + (k * 2f * PI / 16f).toFloat()
                val rx = ((cx + cos(ang) * ringRadius) / px).roundToInt() * px
                val ry = ((cy + sin(ang) * ringRadius) / px).roundToInt() * px
                val rCol = if (k % 2 == 0) primaryCol else Color.White
                drawRect(
                    color = rCol.copy(alpha = 0.85f),
                    topLeft = Offset(rx - px * 0.5f, ry - px * 0.5f),
                    size = Size(px * 1.4f, px * 1.4f),
                    blendMode = BlendMode.Plus
                )
            }

            // Fase 1 & 2: Partikel energi tersedot masuk (vortex) ke pusat evolusi!
            if (!isRevealed) {
                val vortexT = (p / 0.66f).coerceIn(0f, 1f)
                for (i in 0 until 18) {
                    val cycle = (vortexT * 2.4f + i / 18f) % 1f
                    val dist = (1f - cycle) * minOf(w, h) * 0.48f
                    val ang = i * 2.1f + cycle * 5.2f
                    val ox = ((cx + cos(ang) * dist) / px).roundToInt() * px
                    val oy = ((cy + sin(ang) * dist) / px).roundToInt() * px
                    val oCol = when (i % 3) {
                        0 -> primaryCol
                        1 -> Color.White
                        else -> glowCol
                    }
                    drawRect(
                        color = oCol.copy(alpha = (0.35f + cycle * 0.65f).coerceIn(0f, 1f)),
                        topLeft = Offset(ox - px * 0.5f, oy - px * 0.5f),
                        size = Size(px * 1.5f, px * 1.5f),
                        blendMode = BlendMode.Plus
                    )
                }
            } else {
                // Fase 3: Ledakan Supernova & hujan bintang/hati piksel selebrasi!
                val burstRingR = ringRadius * (0.8f + revealT * 2.4f)
                val burstAlpha = (1f - revealT).coerceIn(0f, 1f)
                drawCircle(
                    color = primaryCol.copy(alpha = burstAlpha * 0.45f),
                    radius = burstRingR,
                    center = Offset(cx, cy),
                    blendMode = BlendMode.Plus
                )
                for (i in 0 until 22) {
                    val ang = (i * 2f * PI / 22f).toFloat() + 0.3f
                    val speed = 0.55f + (i % 4) * 0.22f
                    val dist = revealT * minOf(w, h) * 0.52f * speed
                    val sx = ((cx + cos(ang) * dist) / px).roundToInt() * px
                    val sy = ((cy + sin(ang) * dist - revealT * 18f) / px).roundToInt() * px
                    val sCol = when (i % 4) {
                        0 -> primaryCol
                        1 -> Color.White
                        2 -> RitualHeartPink
                        else -> glowCol
                    }
                    val sAlpha = (1f - revealT * 0.72f).coerceIn(0f, 1f)
                    drawRect(
                        color = sCol.copy(alpha = sAlpha),
                        topLeft = Offset(sx - px * 0.5f, sy - px * 0.5f),
                        size = Size(px * 1.8f, px * 1.8f),
                        blendMode = BlendMode.Plus
                    )
                }
            }

            // Kilat cahaya puncak (flash lembut aman-mata pada t = 0.64..0.78)
            val flashAlpha = if (reduceFlashing) {
                if (p in 0.62f..0.76f) (1f - abs(p - 0.68f) / 0.08f).coerceIn(0f, 0.35f) else 0f
            } else {
                if (p in 0.62f..0.80f) (1f - abs(p - 0.67f) / 0.13f).coerceIn(0f, 0.88f) else 0f
            }
            if (flashAlpha > 0.01f) {
                drawRect(color = Color.White.copy(alpha = flashAlpha))
            }
        }

        // 2. Sprite Evolusi di tengah: Ikan Raksasa <-> Siluet Putih Berkedip <-> Pet Chibi Memantul!
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 20.dp)
        ) {
            val spriteBoxSize = 132.dp
            val morphT = ((p - 0.25f) / 0.41f).coerceIn(0f, 1f)
            // Frekuensi pergantian siluet ala Pokémon semakin cepat (4 Hz -> 16 Hz)!
            val phaseCycles = morphT * 3.8f + morphT * morphT * 6.5f
            val showChibiNow = when {
                isRevealed -> true
                p < 0.25f -> false
                reduceFlashing -> morphT >= 0.5f
                else -> (phaseCycles.toInt() % 2) == 1
            }
            val useWhiteSilhouette = p in 0.25f..0.66f
            val jitterX = if (p in 0.12f..0.66f && !reduceFlashing) {
                sin(p * 115f) * (2.5f + morphT * 5.5f)
            } else {
                0f
            }
            val bounceScale = when {
                !isRevealed -> {
                    val pulse = sin(p * 34f) * (0.04f + morphT * 0.10f)
                    1.0f + morphT * 0.14f + pulse
                }
                revealT < 0.25f -> {
                    // Pop-in elastis dramatis saat Pet Chibi muncul!
                    val k = revealT / 0.25f
                    0.55f + k * 0.72f
                }
                else -> {
                    // Kembali ke 1.0 + pantulan gembira khas Chibi!
                    val k = ((revealT - 0.25f) / 0.75f).coerceIn(0f, 1f)
                    val settle = 1.27f - k * 0.27f
                    settle + abs(sin(revealT * 10f)) * 0.06f
                }
            }
            val hopOffsetY = if (isRevealed) -abs(sin(revealT * 10f)) * 18f else 0f

            Box(
                modifier = Modifier
                    .size(spriteBoxSize)
                    .graphicsLayer {
                        translationX = jitterX
                        translationY = hopOffsetY
                        scaleX = bounceScale
                        scaleY = bounceScale
                    },
                contentAlignment = Alignment.Center
            ) {
                val whiteTint = if (useWhiteSilhouette) {
                    ColorFilter.tint(Color.White, BlendMode.SrcIn)
                } else {
                    null
                }
                if (showChibiNow && chibiPetIcon != null) {
                    Canvas(modifier = Modifier.size(116.dp)) {
                        drawImage(
                            image = chibiPetIcon,
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            colorFilter = whiteTint,
                            filterQuality = FilterQuality.None
                        )
                    }
                } else if (inventoryItems != null && fishSrcOffset != null) {
                    Canvas(modifier = Modifier.size(104.dp)) {
                        drawImage(
                            image = inventoryItems.itemsSheet,
                            srcOffset = fishSrcOffset,
                            srcSize = fishSrcSize,
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            colorFilter = whiteTint,
                            filterQuality = FilterQuality.None
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // 3. Lencana hasil evolusi ringkas tanpa prosa panjang & tanpa tombol OK!
            val badgeAlpha = if (isRevealed) (revealT / 0.22f).coerceIn(0f, 1f) else (p / 0.20f).coerceIn(0f, 0.9f)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.graphicsLayer { alpha = badgeAlpha }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .background(if (isSaga) Color(0xFF14A388) else Color(0xFFC28212))
                            .border(1.5.dp, Color(0xFF140B06))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = species.rarity.label,
                            color = Color.White,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                    Text(
                        text = if (isRevealed) "${species.displayName.uppercase()} CHIBI!" else "...",
                        color = primaryCol,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}
