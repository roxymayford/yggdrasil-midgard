package com.roxymayford.roxterm.ui.git

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.domain.model.GitCommitNode
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.domain.model.YggdrasilLayout
import com.roxymayford.roxterm.domain.model.YggdrasilLayoutEngine
import com.roxymayford.roxterm.domain.model.YggdrasilPlacedEdge
import com.roxymayford.roxterm.domain.model.YggdrasilPlacedNode
import com.roxymayford.roxterm.domain.model.YggdrasilTreeConnector
import com.roxymayford.roxterm.ui.theme.GrowtopiaAmberAction
import com.roxymayford.roxterm.ui.theme.GrowtopiaArcanaPurple
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphireLight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import com.roxymayford.roxterm.ui.world.render.CharacterRenderer
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasLoader
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

// Palet langit senja kosmik & bukit cakrawala di atas permukaan tanah (selaras art/palette.json).
private val SkyTwilight0 = Color(0xFF0E1526)
private val SkyTwilight1 = Color(0xFF15233B)
private val SkyTwilight2 = Color(0xFF1E3452)
private val SkyTwilight3 = Color(0xFF284763)
private val HorizonHillFar = Color(0xFF17293D)
private val HorizonHillNear = Color(0xFF1D3548)

// Palet rumput & lapisan tanah bawah tanah (kontras terkontrol agar jaringan akar tetap dominan).
private val GrassBright = Color(0xFF9AE04B)
private val GrassMid = Color(0xFF499E3D)
private val GrassShadow = Color(0xFF265C3B)
private val SoilRimWarm = Color(0xFF543321)
private val SoilLoam = Color(0xFF392318)
private val SoilClay = Color(0xFF2C1A13)
private val SoilDeep = Color(0xFF201417)
private val SoilBedrock = Color(0xFF150F1A)
private val SoilClodDark = Color(0xFF27170F)
private val SoilClodWarm = Color(0xFF4A2C1D)
private val SoilBedrockBlock = Color(0xFF1D1528)

// Palet kayu kuno, akar, tajuk pohon dunia Yggdrasil & energi ley-line.
private val BarkHighlight = Color(0xFFC99D6F)
private val BarkMid = Color(0xFF966246)
private val BarkShadow = Color(0xFF6A4131)
private val BarkCrevice = Color(0xFF442818)
private val CanopyBright = Color(0xFF9AE04B)
private val CanopyMid = Color(0xFF499E3D)
private val CanopyShadow = Color(0xFF265C3B)
private val CanopyDeepTeal = Color(0xFF2E666B)
private val CanopyUnderShadow = Color(0xFF1C3D42)
private val LeyLineCyan = Color(0xFF6AC0EE)
private val TruncationNoticeColor = Color(0xFFFFC82E)

private val BranchLimbColors = arrayOf(
    Color(0xFF52999B),
    Color(0xFF7BF08C),
    Color(0xFF8F5CE6),
    Color(0xFF54A8FF),
    Color(0xFFEEAC82)
)

private val CanopyRuneColors = arrayOf(
    LeyLineCyan,
    GrowtopiaGoldTrim,
    GrowtopiaEmeraldOnline,
    GrowtopiaArcanaPurple
)

private val NineRealmsGemColors = arrayOf(
    GrowtopiaGoldTrim,
    LeyLineCyan,
    GrowtopiaEmeraldOnline,
    GrowtopiaArcanaPurple,
    GrowtopiaSapphireLight,
    GrowtopiaAmberAction,
    GrowtopiaGoldBorder,
    LeyLineCyan,
    GrowtopiaEmeraldOnline
)

private class RootRibbonScratch(capacity: Int = 160) {
    val px = FloatArray(capacity)
    val py = FloatArray(capacity)
    val nx = FloatArray(capacity)
    val ny = FloatArray(capacity)
    val hw = FloatArray(capacity)
}

private data class YggdrasilRootPalette(
    val barkHighlight: Color,
    val barkMid: Color,
    val barkShadow: Color,
    val barkCrevice: Color,
    val sapCore: Color,
    val sapGlow: Color,
    val turfBright: Color,
    val turfMid: Color,
    val turfShadow: Color,
    val haloPrimary: Color,
    val haloSecondary: Color
)

private val SpringRootPalette = YggdrasilRootPalette(
    barkHighlight = Color(0xFFE6D4C9),
    barkMid = Color(0xFFB59F98),
    barkShadow = Color(0xFF7D6B68),
    barkCrevice = Color(0xFF473A3B),
    sapCore = Color(0xFFFFB2D8),
    sapGlow = Color(0xFF76EED8),
    turfBright = Color(0xFF9AE04B),
    turfMid = Color(0xFF5C9D43),
    turfShadow = Color(0xFF2D5E38),
    haloPrimary = Color(0xFFFFA8D6),
    haloSecondary = Color(0xFF7AECE0)
)

private val SummerRootPalette = YggdrasilRootPalette(
    barkHighlight = Color(0xFFDDA86E),
    barkMid = Color(0xFFA76E3E),
    barkShadow = Color(0xFF6E4325),
    barkCrevice = Color(0xFF3E2414),
    sapCore = Color(0xFF6AC0EE),
    sapGlow = Color(0xFFA0F478),
    turfBright = Color(0xFF90E04B),
    turfMid = Color(0xFF499E3D),
    turfShadow = Color(0xFF265C3B),
    haloPrimary = Color(0xFF6AC0EE),
    haloSecondary = Color(0xFF9AE04B)
)

private val AutumnRootPalette = YggdrasilRootPalette(
    barkHighlight = Color(0xFFE6B676),
    barkMid = Color(0xFFB37B3E),
    barkShadow = Color(0xFF754B22),
    barkCrevice = Color(0xFF422712),
    sapCore = Color(0xFFFFCF5C),
    sapGlow = Color(0xFF76DAFF),
    turfBright = Color(0xFFC8B24B),
    turfMid = Color(0xFF8A7A34),
    turfShadow = Color(0xFF514620),
    haloPrimary = Color(0xFFFFD566),
    haloSecondary = Color(0xFFEE8E36)
)

private val WinterRootPalette = YggdrasilRootPalette(
    barkHighlight = Color(0xFFE0ECFA),
    barkMid = Color(0xFFA8B6CC),
    barkShadow = Color(0xFF6D7A92),
    barkCrevice = Color(0xFF3E4558),
    sapCore = Color(0xFF8CEBFF),
    sapGlow = Color(0xFFE8F7FF),
    turfBright = Color(0xFFF2FAFF),
    turfMid = Color(0xFFC2DEF2),
    turfShadow = Color(0xFF7CA0C0),
    haloPrimary = Color(0xFF8CEBFF),
    haloSecondary = Color(0xFFE0F4FF)
)

private fun yggdrasilRootPaletteFor(season: WorldSeason): YggdrasilRootPalette = when (season) {
    WorldSeason.SPRING -> SpringRootPalette
    WorldSeason.SUMMER -> SummerRootPalette
    WorldSeason.AUTUMN -> AutumnRootPalette
    WorldSeason.WINTER -> WinterRootPalette
}

/**
 * Kanvas interaktif **World Tree Yggdrasil** bergaya HD-2D 4-musim dengan latar langit Bifrost dan
 * jaringan akar Git bawah tanah: menampilkan sprite Yggdrasil 4 musim beranimasi daun tertanam
 * di gundukan tanah serta akar berpilin organik bercahaya untuk setiap branch dan riwayat commit.
 */
@Composable
fun YggdrasilTreeCanvas(
    layout: YggdrasilLayout,
    selectedCommitHash: String?,
    onCommitTapped: (GitCommitNode) -> Unit,
    modifier: Modifier = Modifier,
    activeSeason: WorldSeason = WorldSeason.DEFAULT
) {
    val context = LocalContext.current
    val yggAtlas by produceState<LoadedCharacterAtlas?>(initialValue = null, context) {
        value = SpriteAtlasLoader().loadYggdrasilAtlas(context)
    }
    val seasonPalette = yggdrasilRootPaletteFor(activeSeason)
    val density = LocalDensity.current
    val densityScale = density.density.coerceAtLeast(1f)
    val maxFitZoom = maxOf(1.25f, densityScale * 0.85f).coerceAtMost(2.6f)

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember(layout) { mutableFloatStateOf(1f) }
    var panOffset by remember(layout) { mutableStateOf(Offset.Zero) }
    var cameraInitialized by remember(layout) { mutableStateOf(false) }

    val cameraScope = rememberCoroutineScope()
    var cameraAnimJob by remember(layout) { mutableStateOf<Job?>(null) }

    fun computeFitScale(viewport: IntSize): Float {
        if (viewport.width <= 0) return 1f
        return ((viewport.width * 0.92f) / layout.canvasWidth.coerceAtLeast(1f))
            .coerceIn(MIN_ZOOM, maxFitZoom)
    }

    fun animateCameraTo(targetZoom: Float, targetPan: Offset) {
        cameraAnimJob?.cancel()
        val startZoom = zoom
        val startPan = panOffset
        cameraAnimJob = cameraScope.launch {
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
            ) { frac, _ ->
                zoom = YggdrasilTreeMotion.lerpFloat(startZoom, targetZoom, frac)
                panOffset = Offset(
                    x = YggdrasilTreeMotion.lerpFloat(startPan.x, targetPan.x, frac),
                    y = YggdrasilTreeMotion.lerpFloat(startPan.y, targetPan.y, frac)
                )
            }
        }
    }

    LaunchedEffect(layout, viewportSize) {
        if (!cameraInitialized && viewportSize.width > 0 && viewportSize.height > 0) {
            val fitScale = computeFitScale(viewportSize)
            zoom = fitScale
            panOffset = Offset(
                x = viewportSize.width * 0.5f - layout.centerX * fitScale,
                y = 14f
            )
            cameraInitialized = true
        }
    }

    val depthBounds = remember(layout) {
        if (layout.nodes.isEmpty()) {
            layout.surfaceY to (layout.surfaceY + 1f)
        } else {
            var maxY = layout.surfaceY + 1f
            for (i in layout.nodes.indices) {
                val n = layout.nodes[i]
                if (n.y > maxY) maxY = n.y
            }
            layout.surfaceY to maxY
        }
    }

    val growAnim = remember(layout) { Animatable(0f) }
    LaunchedEffect(layout) {
        growAnim.snapTo(0f)
        growAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 860, easing = FastOutSlowInEasing)
        )
    }

    val ambientTransition = rememberInfiniteTransition(label = "yggTreeAmbient")
    val leyFlowState = ambientTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "yggLeyFlow"
    )
    val pulseState = ambientTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "yggPulse"
    )
    val spriteLoopState = ambientTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "yggSpriteLoop"
    )

    val textMeasurer = rememberTextMeasurer()
    val branchLabelStyle = remember(densityScale) {
        TextStyle(
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (13.5f / densityScale).sp
        )
    }
    val hashLabelStyle = remember(densityScale) {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            fontSize = (10.5f / densityScale).sp
        )
    }

    val branchTagLayouts = remember(layout, textMeasurer, branchLabelStyle) {
        val map = HashMap<String, TextLayoutResult>()
        for (i in layout.nodes.indices) {
            val node = layout.nodes[i]
            if (node.branchLabels.isNotEmpty()) {
                val raw = node.branchLabels.joinToString(", ").take(30)
                map[node.commit.hash] = textMeasurer.measure(
                    text = raw,
                    style = branchLabelStyle,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        map
    }

    val hashLayouts = remember(layout, textMeasurer, hashLabelStyle) {
        val map = HashMap<String, TextLayoutResult>()
        for (i in layout.nodes.indices) {
            val node = layout.nodes[i]
            if (node.isTrunk || node.isBranchTip || node.isHead) {
                map[node.commit.hash] = textMeasurer.measure(
                    text = node.commit.shortHash,
                    style = hashLabelStyle,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        map
    }

    val truncatedNoteLayout = remember(layout.truncated, textMeasurer, hashLabelStyle) {
        if (layout.truncated) {
            textMeasurer.measure(
                text = "...akar lebih dalam (riwayat dipotong 200 commit)",
                style = hashLabelStyle,
                maxLines = 1,
                softWrap = false
            )
        } else {
            null
        }
    }

    val reusablePath = remember { Path() }
    val scratch = remember { RootRibbonScratch() }
    val latestLayout by rememberUpdatedState(layout)
    val latestOnCommitTapped by rememberUpdatedState(onCommitTapped)
    val minTouchRadiusPx = with(density) { 26.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SoilBedrock)
            .onSizeChanged { viewportSize = it }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(layout) {
                    detectTransformGestures { centroid, pan, gestureZoom, _ ->
                        cameraAnimJob?.cancel()
                        val prevZoom = zoom
                        val nextZoom = (prevZoom * gestureZoom).coerceIn(MIN_ZOOM, MAX_ZOOM)
                        val factor = if (prevZoom > 0f) nextZoom / prevZoom else 1f
                        val newOffset = centroid - (centroid - panOffset) * factor + pan
                        zoom = nextZoom
                        panOffset = clampPan(newOffset, nextZoom, latestLayout, size)
                    }
                }
                .pointerInput(layout) {
                    detectTapGestures { tapOffset ->
                        val activeZoom = zoom.coerceAtLeast(MIN_ZOOM)
                        val worldX = (tapOffset.x - panOffset.x) / activeZoom
                        val worldY = (tapOffset.y - panOffset.y) / activeZoom
                        val hitRadius = maxOf(26f, minTouchRadiusPx / activeZoom)
                        var nearestNode: YggdrasilPlacedNode? = null
                        var bestDist = Float.MAX_VALUE
                        val nodes = latestLayout.nodes
                        for (i in nodes.indices) {
                            val node = nodes[i]
                            val d = hypot(worldX - node.x, worldY - node.y)
                            if (d <= hitRadius && d < bestDist) {
                                bestDist = d
                                nearestNode = node
                            }
                        }
                        if (nearestNode != null) {
                            latestOnCommitTapped(nearestNode.commit)
                        }
                    }
                }
        ) {
            val growProgress = growAnim.value
            val leyFlow = leyFlowState.value
            val pulse = pulseState.value
            val animElapsedMs = (spriteLoopState.value * 1_200f).roundToInt().toLong()
            val surfaceY = depthBounds.first
            val maxY = depthBounds.second

            drawEarthAndSkyBackdrop(
                layout = layout,
                panOffset = panOffset,
                zoom = zoom,
                pulse = pulse,
                palette = seasonPalette,
                path = reusablePath
            )

            withTransform({
                translate(left = panOffset.x, top = panOffset.y)
                scale(scaleX = zoom, scaleY = zoom, pivot = Offset.Zero)
            }) {
                // 1. Mahkota & akar penahan permukaan yang menjalar lebar menembus gundukan tanah atas.
                drawSurfaceLateralRoots(
                    centerX = layout.centerX,
                    surfaceY = surfaceY,
                    maxY = maxY,
                    growProgress = growProgress,
                    palette = seasonPalette,
                    path = reusablePath,
                    scratch = scratch
                )

                // 2. Ujung akar primordial paling dalam (di bawah commit awal).
                drawDeepAnchorRootTips(
                    layout = layout,
                    growProgress = growProgress,
                    surfaceY = surfaceY,
                    maxY = maxY,
                    palette = seasonPalette,
                    path = reusablePath,
                    scratch = scratch
                )

                // 3. Jaringan akar antar-commit yang berkelok halus di dalam tanah.
                for (edgeIndex in layout.edges.indices) {
                    drawUndergroundRootEdge(
                        layout = layout,
                        edge = layout.edges[edgeIndex],
                        edgeIndex = edgeIndex,
                        growProgress = growProgress,
                        leyFlow = leyFlow,
                        surfaceY = surfaceY,
                        maxY = maxY,
                        palette = seasonPalette,
                        path = reusablePath,
                        scratch = scratch
                    )
                }

                // 4. Akar penghubung berkelok dari ujung setiap branch & main ke pangkal pohon Yggdrasil.
                for (connIndex in layout.treeConnectors.indices) {
                    drawTreeRootConnector(
                        layout = layout,
                        connector = layout.treeConnectors[connIndex],
                        connectorIndex = connIndex,
                        growProgress = growProgress,
                        leyFlow = leyFlow,
                        surfaceY = surfaceY,
                        maxY = maxY,
                        palette = seasonPalette,
                        path = reusablePath,
                        scratch = scratch
                    )
                }

                // 5. Sprite Pohon Dunia Yggdrasil 4-musim HD-2D teranimasi berdiri tertanam di permukaan tanah.
                val loadedTree = yggAtlas
                if (loadedTree != null) {
                    drawSurfaceYggdrasilSprite(
                        loaded = loadedTree,
                        season = activeSeason,
                        palette = seasonPalette,
                        centerX = layout.centerX,
                        surfaceY = layout.surfaceY,
                        growProgress = growProgress,
                        leyFlow = leyFlow,
                        pulse = pulse,
                        animElapsedMs = animElapsedMs,
                        path = reusablePath
                    )
                } else {
                    drawSurfaceYggdrasilTree(
                        centerX = layout.centerX,
                        surfaceY = layout.surfaceY,
                        growProgress = growProgress,
                        leyFlow = leyFlow,
                        pulse = pulse,
                        path = reusablePath,
                        scratch = scratch
                    )
                    drawCanopyRuneMotes(
                        centerX = layout.centerX,
                        surfaceY = layout.surfaceY,
                        growProgress = growProgress,
                        leyFlow = leyFlow
                    )
                }

                // 6. Simpul commit (permata rune berbingkai bonggol kayu akar) & lencana nama branch.
                for (i in layout.nodes.indices) {
                    val node = layout.nodes[i]
                    val nodeDepth = YggdrasilTreeMotion.depthFractionFromSurface(node.y, surfaceY, maxY)
                    val nodeReveal = YggdrasilTreeMotion.nodeRevealProgress(growProgress, nodeDepth)
                    val isSelected = node.commit.hash == selectedCommitHash
                    drawFacetedCommitNode(
                        node = node,
                        isSelected = isSelected,
                        nodeReveal = nodeReveal,
                        pulse = pulse,
                        palette = seasonPalette,
                        path = reusablePath
                    )
                }

                for (i in layout.nodes.indices) {
                    val node = layout.nodes[i]
                    val nodeDepth = YggdrasilTreeMotion.depthFractionFromSurface(node.y, surfaceY, maxY)
                    val nodeReveal = YggdrasilTreeMotion.nodeRevealProgress(growProgress, nodeDepth)
                    drawNodeLabels(
                        node = node,
                        branchTagLayout = branchTagLayouts[node.commit.hash],
                        hashLayout = hashLayouts[node.commit.hash],
                        nodeReveal = nodeReveal
                    )
                }

                if (truncatedNoteLayout != null) {
                    val noteAlpha = ((growProgress - 0.40f) / 0.60f).coerceIn(0f, 1f)
                    if (noteAlpha > 0.02f) {
                        val noteX = snap2(layout.centerX - truncatedNoteLayout.size.width * 0.5f)
                        val noteY = snap2(layout.canvasHeight - 30f)
                        drawText(
                            textLayoutResult = truncatedNoteLayout,
                            color = TruncationNoticeColor.copy(alpha = noteAlpha),
                            topLeft = Offset(noteX, noteY)
                        )
                    }
                }
            }
        }

        // Kontrol Zoom & Reset ramah jari (>= 48dp) di kanan bawah.
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GrowtopiaWoodButton(
                onClick = {
                    val prevZoom = zoom
                    val nextZoom = (prevZoom / 1.25f).coerceIn(MIN_ZOOM, MAX_ZOOM)
                    val factor = if (prevZoom > 0f) nextZoom / prevZoom else 1f
                    val center = Offset(viewportSize.width * 0.5f, viewportSize.height * 0.5f)
                    val nextPan = clampPan(center - (center - panOffset) * factor, nextZoom, layout, viewportSize)
                    animateCameraTo(nextZoom, nextPan)
                },
                containerColor = GrowtopiaPanelBg,
                topHighlightColor = GrowtopiaPanelHighlight,
                bottomShadowColor = GrowtopiaPanelBevel,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                accessibilityLabel = "Perkecil tampilan akar Yggdrasil"
            ) {
                GrowtopiaOutlinedPixelText(text = "-", color = GrowtopiaBubbleWhite, fontSize = 15.sp)
            }
            GrowtopiaWoodButton(
                onClick = {
                    val fitScale = computeFitScale(viewportSize)
                    val targetPan = Offset(
                        x = viewportSize.width * 0.5f - layout.centerX * fitScale,
                        y = 14f
                    )
                    animateCameraTo(fitScale, targetPan)
                },
                containerColor = GrowtopiaTealDark,
                topHighlightColor = GrowtopiaTealTrim,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = GrowtopiaGoldBorder,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                accessibilityLabel = "Pusatkan ulang kamera ke Pohon Yggdrasil"
            ) {
                GrowtopiaOutlinedPixelText(text = "FIT", color = GrowtopiaGoldTrim, fontSize = 11.sp)
            }
            GrowtopiaWoodButton(
                onClick = {
                    val prevZoom = zoom
                    val nextZoom = (prevZoom * 1.25f).coerceIn(MIN_ZOOM, MAX_ZOOM)
                    val factor = if (prevZoom > 0f) nextZoom / prevZoom else 1f
                    val center = Offset(viewportSize.width * 0.5f, viewportSize.height * 0.5f)
                    val nextPan = clampPan(center - (center - panOffset) * factor, nextZoom, layout, viewportSize)
                    animateCameraTo(nextZoom, nextPan)
                },
                containerColor = GrowtopiaPanelBg,
                topHighlightColor = GrowtopiaPanelHighlight,
                bottomShadowColor = GrowtopiaPanelBevel,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                accessibilityLabel = "Perbesar tampilan akar Yggdrasil"
            ) {
                GrowtopiaOutlinedPixelText(text = "+", color = GrowtopiaBubbleWhite, fontSize = 15.sp)
            }
        }

        // Legenda ringkas di kiri bawah.
        GrowtopiaFramePanel(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp),
            containerColor = GrowtopiaSlotBg.copy(alpha = 0.88f),
            bevelColor = GrowtopiaPanelBevel,
            highlightColor = GrowtopiaPanelHighlight,
            borderColor = GrowtopiaOutline,
            rivetColor = null,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "Pohon=Ujung Branch/Main • Akar=Riwayat",
                    color = RoxTextSecondary,
                    fontSize = 9.sp
                )
                GrowtopiaOutlinedPixelText(
                    text = "Ketuk simpul akar untuk detail commit",
                    color = GrowtopiaGoldTrim,
                    fontSize = 9.sp
                )
            }
        }
    }
}

private fun DrawScope.drawEarthAndSkyBackdrop(
    layout: YggdrasilLayout,
    panOffset: Offset,
    zoom: Float,
    pulse: Float,
    palette: YggdrasilRootPalette,
    path: Path
) {
    val w = size.width
    val h = size.height
    val screenSurfaceY = panOffset.y + layout.surfaceY * zoom
    val pxUnit = maxOf(1.5f, zoom)

    // --- 1. LANGIT SENJA KOSMIK & AURORA BIFROST DI ATAS PERMUKAAN TANAH ---
    if (screenSurfaceY > 0f) {
        val skyBottom = screenSurfaceY.coerceAtMost(h)
        val band3Top = (screenSurfaceY - 58f * zoom).coerceIn(0f, skyBottom)
        val band2Top = (screenSurfaceY - 132f * zoom).coerceIn(0f, band3Top)
        val band1Top = (screenSurfaceY - 212f * zoom).coerceIn(0f, band2Top)

        if (band1Top > 0f) {
            drawRect(SkyTwilight0, Offset.Zero, Size(w, band1Top))
        }
        if (band2Top > band1Top) {
            drawRect(SkyTwilight1, Offset(0f, band1Top), Size(w, band2Top - band1Top))
        }
        if (band3Top > band2Top) {
            drawRect(SkyTwilight2, Offset(0f, band2Top), Size(w, band3Top - band2Top))
        }
        if (skyBottom > band3Top) {
            drawRect(SkyTwilight3, Offset(0f, band3Top), Size(w, skyBottom - band3Top))
        }

        // Pita aurora Bifrost lembut melengkung di langit atas belakang tajuk pohon.
        if (screenSurfaceY > 96f * zoom) {
            val auroraDrift = sin(pulse * PI).toFloat() * 6f * zoom
            val aTopY = (screenSurfaceY - 228f * zoom).coerceAtLeast(0f)
            val aMidY = (screenSurfaceY - 156f * zoom).coerceAtLeast(0f)
            fillQuad(
                path = path,
                x0 = 0f,
                y0 = aTopY + 18f * zoom,
                x1 = w,
                y1 = aTopY + auroraDrift,
                x2 = w,
                y2 = aTopY + 34f * zoom + auroraDrift,
                x3 = 0f,
                y3 = aTopY + 52f * zoom,
                color = CanopyDeepTeal,
                alpha = 0.14f
            )
            fillQuad(
                path = path,
                x0 = 0f,
                y0 = aMidY + 8f * zoom,
                x1 = w,
                y1 = aMidY - 14f * zoom - auroraDrift * 0.6f,
                x2 = w,
                y2 = aMidY + 12f * zoom - auroraDrift * 0.6f,
                x3 = 0f,
                y3 = aMidY + 34f * zoom,
                color = GrowtopiaArcanaPurple,
                alpha = 0.10f
            )
            fillQuad(
                path = path,
                x0 = w * 0.12f,
                y0 = aTopY + 26f * zoom,
                x1 = w * 0.88f,
                y1 = aTopY + 14f * zoom + auroraDrift * 0.5f,
                x2 = w * 0.88f,
                y2 = aTopY + 28f * zoom + auroraDrift * 0.5f,
                x3 = w * 0.12f,
                y3 = aTopY + 40f * zoom,
                color = LeyLineCyan,
                alpha = 0.08f
            )
        }

        // Bintang piksel berkedip lembut di langit atas.
        val starMaxY = (screenSurfaceY - 52f * zoom).coerceAtMost(h)
        if (starMaxY > 4f) {
            val starSize = (2.5f * zoom).coerceIn(2f, 4.5f)
            var idx = 0
            while (idx < 34) {
                val sx = ((idx * 173 + 41) % 997) / 997f * w
                val sy = ((idx * 251 + 17) % 613) / 613f * starMaxY
                val starColor = when (idx % 4) {
                    0 -> LeyLineCyan
                    1 -> GrowtopiaGoldTrim
                    else -> GrowtopiaBubbleWhite
                }
                val alpha = YggdrasilTreeMotion.starTwinkleAlpha(pulse, idx)
                drawRect(starColor, Offset(snap2(sx), snap2(sy)), Size(starSize, starSize), alpha = alpha)
                idx++
            }
        }

        // Siluet bukit & pegunungan jauh berparalaks halus di garis cakrawala.
        if (screenSurfaceY > 8f && screenSurfaceY <= h + 40f * zoom) {
            val hillTileW = (118f * zoom).coerceAtLeast(52f)
            val parallaxX = panOffset.x * 0.35f
            val firstHill = floor(-parallaxX / hillTileW).toInt() - 1
            val lastHill = ceil((w - parallaxX) / hillTileW).toInt() + 1
            for (hc in firstHill..lastHill) {
                val hx = parallaxX + hc * hillTileW
                val hPeak = (16f + ((abs(hc * 37 + 11) % 5) * 4f)) * zoom
                val hillColor = if (hc % 2 == 0) HorizonHillFar else HorizonHillNear
                path.rewind()
                path.moveTo(hx - hillTileW * 0.12f, screenSurfaceY)
                path.lineTo(hx + hillTileW * 0.5f, screenSurfaceY - hPeak)
                path.lineTo(hx + hillTileW * 1.12f, screenSurfaceY)
                path.close()
                drawPath(path, hillColor, alpha = 0.72f)
            }
        }
    }

    // --- 2. LAPISAN TANAH BAWAH TANAH ---
    if (screenSurfaceY < h) {
        val soilStart = screenSurfaceY.coerceAtLeast(0f)
        val subsoilY = panOffset.y + (layout.surfaceY + 125f) * zoom
        val deepSoilY = panOffset.y + (layout.surfaceY + 310f) * zoom
        val bedrockMinWorldY = maxOf(layout.canvasHeight - 72f, layout.surfaceY + 460f)
        val bedrockY = panOffset.y + bedrockMinWorldY * zoom

        drawSoilBand(soilStart, subsoilY, w, h, SoilLoam)
        drawSoilBand(subsoilY, deepSoilY, w, h, SoilClay)
        drawSoilBand(deepSoilY, bedrockY, w, h, SoilDeep)
        drawSoilBand(bedrockY, h, w, h, SoilBedrock)

        // Garis transisi berundak antar lapisan tanah (gaya piksel).
        val safeZoom = zoom.coerceAtLeast(MIN_ZOOM)
        val tileStepPx = 32f * safeZoom
        val colStart = floor(-panOffset.x / tileStepPx).toInt() - 1
        val colEnd = ceil((w - panOffset.x) / tileStepPx).toInt() + 1

        drawSteppedStratumSeam(subsoilY, panOffset.x, zoom, colStart, colEnd, tileStepPx, SoilClay, h)
        drawSteppedStratumSeam(deepSoilY, panOffset.x, zoom, colStart, colEnd, tileStepPx, SoilDeep, h)
        drawSteppedStratumSeam(bedrockY, panOffset.x, zoom, colStart, colEnd, tileStepPx, SoilBedrock, h)

        // Tekstur gumpalan tanah, kerikil & mineral redup terkunci pada koordinat dunia.
        val cellWorld = 64f
        val cellPx = cellWorld * safeZoom
        val cStart = floor(-panOffset.x / cellPx).toInt() - 1
        val cEnd = ceil((w - panOffset.x) / cellPx).toInt() + 1
        val minWorldY = maxOf(layout.surfaceY + 14f, (soilStart - panOffset.y) / zoom)
        val maxWorldY = (h - panOffset.y) / zoom
        val rStart = floor((minWorldY - layout.surfaceY) / cellWorld).toInt().coerceAtLeast(0)
        val rEnd = ceil((maxWorldY - layout.surfaceY) / cellWorld).toInt()

        for (r in rStart..rEnd) {
            val wyBase = layout.surfaceY + r * cellWorld
            val syBase = panOffset.y + wyBase * zoom
            if (syBase > h || syBase + cellPx < soilStart) continue
            for (c in cStart..cEnd) {
                val seed = ((c * 73856093) xor (r * 19349663)) and 0x7FFFFFFF
                val sxBase = panOffset.x + c * cellPx
                val ox1 = ((seed % 47) / 47f) * (cellPx * 0.72f)
                val oy1 = (((seed / 47) % 43) / 43f) * (cellPx * 0.68f)
                val speckW = (4f + (seed % 4) * 2f) * zoom
                val speckH = (2.5f + ((seed shr 3) % 3) * 1.5f) * zoom

                val isDeep = wyBase >= layout.surfaceY + 290f
                val clodCol = when {
                    wyBase >= bedrockMinWorldY -> SoilBedrockBlock
                    isDeep -> SoilClodDark
                    seed % 3 == 0 -> SoilClodWarm
                    else -> SoilClodDark
                }
                val clodAlpha = if (isDeep) 0.22f else 0.28f
                val drawY1 = syBase + oy1
                if (drawY1 >= screenSurfaceY + 6f * zoom) {
                    drawRect(
                        color = clodCol,
                        topLeft = Offset(sxBase + ox1, drawY1),
                        size = Size(speckW, speckH),
                        alpha = clodAlpha
                    )
                }

                // Kilau mineral kecil & batu purba di lapisan tanah dalam.
                if (seed % 5 == 0) {
                    val ox2 = (((seed shr 5) % 41) / 41f) * (cellPx * 0.76f)
                    val oy2 = (((seed shr 9) % 37) / 37f) * (cellPx * 0.72f)
                    val drawY2 = syBase + oy2
                    if (drawY2 >= screenSurfaceY + 12f * zoom) {
                        val mineralCol = when {
                            wyBase >= bedrockMinWorldY -> LeyLineCyan
                            isDeep -> GrowtopiaPanelHighlight
                            else -> BarkShadow
                        }
                        drawRect(
                            color = mineralCol,
                            topLeft = Offset(sxBase + ox2, drawY2),
                            size = Size(pxUnit * 1.6f, pxUnit * 1.6f),
                            alpha = if (wyBase >= bedrockMinWorldY) 0.14f else 0.18f
                        )
                    }
                }
            }
        }

        // --- 3. PERMUKAAN RUMPUT / SALJU MUSIMAN & KERAK TANAH ATAS ---
        if (screenSurfaceY >= -24f * zoom && screenSurfaceY <= h + 24f * zoom) {
            val turfTop = screenSurfaceY - 4f * zoom
            drawRect(GrowtopiaOutline, Offset(0f, turfTop - 1.5f * zoom), Size(w, 11.5f * zoom))
            drawRect(palette.turfMid, Offset(0f, turfTop), Size(w, 6f * zoom))
            drawRect(palette.turfBright, Offset(0f, turfTop), Size(w, 2.2f * zoom))
            drawRect(palette.turfShadow, Offset(0f, turfTop + 5f * zoom), Size(w, 3f * zoom))
            drawRect(SoilRimWarm, Offset(0f, turfTop + 8f * zoom), Size(w, 5f * zoom))

            // Rumput kecil & aksen bunga musiman di luar area pangkal akar lebar Yggdrasil.
            for (c in colStart..colEnd) {
                val wx = c * 32f
                val sx = panOffset.x + wx * zoom
                val seed = abs(c * 97 + 13)
                val toothH = (2.5f + (seed % 3) * 1.5f) * zoom
                drawRect(
                    color = palette.turfShadow,
                    topLeft = Offset(sx + 6f * zoom, turfTop + 6f * zoom),
                    size = Size(12f * zoom, toothH)
                )
                drawRect(
                    color = SoilRimWarm,
                    topLeft = Offset(sx + 18f * zoom, turfTop + 10f * zoom),
                    size = Size(10f * zoom, 3f * zoom)
                )

                val distFromTree = abs((wx + 16f) - layout.centerX)
                if (distFromTree > 106f) {
                    if (seed % 2 == 0) {
                        val tuftX = sx + (6f + (seed % 14)) * zoom
                        drawRect(
                            color = palette.turfBright,
                            topLeft = Offset(tuftX, turfTop - 3f * zoom),
                            size = Size(3.5f * zoom, 3f * zoom)
                        )
                    }
                    if (seed % 5 == 0) {
                        val flowerX = sx + (14f + (seed % 10)) * zoom
                        val flowerColor = if (seed % 10 == 0) palette.sapCore else palette.sapGlow
                        drawRect(
                            color = palette.turfShadow,
                            topLeft = Offset(flowerX + 1f * zoom, turfTop - 4f * zoom),
                            size = Size(2f * zoom, 4f * zoom)
                        )
                        drawRect(
                            color = flowerColor,
                            topLeft = Offset(flowerX, turfTop - 6.5f * zoom),
                            size = Size(4f * zoom, 3f * zoom)
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawSoilBand(
    topY: Float,
    bottomY: Float,
    width: Float,
    viewportH: Float,
    color: Color
) {
    val clampedTop = topY.coerceIn(0f, viewportH)
    val clampedBottom = bottomY.coerceIn(0f, viewportH)
    if (clampedBottom > clampedTop) {
        drawRect(color, Offset(0f, clampedTop), Size(width, clampedBottom - clampedTop))
    }
}

private fun DrawScope.drawSteppedStratumSeam(
    seamY: Float,
    panX: Float,
    zoom: Float,
    colStart: Int,
    colEnd: Int,
    tileStepPx: Float,
    lowerColor: Color,
    viewportH: Float
) {
    if (seamY < -12f * zoom || seamY > viewportH + 12f * zoom) return
    val stepH = 4f * zoom
    for (c in colStart..colEnd) {
        if ((c and 1) == 0) {
            val sx = panX + c * tileStepPx
            drawRect(
                color = lowerColor,
                topLeft = Offset(sx, seamY - stepH),
                size = Size(tileStepPx * 0.62f, stepH)
            )
        }
    }
}

private fun DrawScope.drawSurfaceYggdrasilSprite(
    loaded: LoadedCharacterAtlas,
    season: WorldSeason,
    palette: YggdrasilRootPalette,
    centerX: Float,
    surfaceY: Float,
    growProgress: Float,
    leyFlow: Float,
    pulse: Float,
    animElapsedMs: Long,
    path: Path
) {
    val treeReveal = (growProgress / 0.35f).coerceIn(0f, 1f)
    if (treeReveal <= 0.02f) return

    val cx = snap2(centerX)
    val sy = snap2(surfaceY)

    // 1. Cincin astrolabe kosmik selaras musim di langit belakang tajuk pohon.
    drawWorldTreeCosmicHalo(
        cx = cx,
        cy = sy - 138f,
        outerRadius = 132f,
        innerRadius = 108f,
        pulse = pulse,
        leyFlow = leyFlow,
        alpha = treeReveal * 0.85f,
        path = path,
        outerColor = palette.haloPrimary,
        innerColor = palette.haloSecondary
    )

    // 2. Bayangan lembut penambat akar ke tanah permukaan.
    drawOval(
        color = GrowtopiaOutline,
        topLeft = Offset(cx - 114f, sy - 4f),
        size = Size(228f, 12f),
        alpha = 0.28f * treeReveal
    )

    // 3. Gambar langsung sprite HD-2D Yggdrasil musiman 8-frame gerak daun natural.
    val atlas = loaded.atlas
    val clipKey = CharacterRenderer.resolveYggdrasilAnimName(
        season = season,
        isHighlighted = false,
        availableAnimations = atlas.animations
    )
    val clip = atlas.animations[clipKey] ?: atlas.animations["idle"] ?: atlas.animations.values.firstOrNull()
    val frameIndex = if (clip != null) {
        SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs)
    } else {
        0
    }
    val cols = atlas.columns.coerceAtLeast(1)
    val col = frameIndex % cols
    val row = frameIndex / cols
    val spriteScale = 1.22f
    val dstLeft = (cx - atlas.anchor.x * spriteScale).roundToInt()
    val dstTop = (sy + 2f - atlas.anchor.y * spriteScale).roundToInt()
    val dstW = (atlas.frameWidth * spriteScale).roundToInt().coerceAtLeast(1)
    val dstH = (atlas.frameHeight * spriteScale).roundToInt().coerceAtLeast(1)

    drawImage(
        image = loaded.bodySheet,
        srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight),
        srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
        dstOffset = IntOffset(dstLeft, dstTop),
        dstSize = IntSize(dstW, dstH),
        alpha = treeReveal,
        filterQuality = FilterQuality.None
    )
}

private fun DrawScope.drawSurfaceYggdrasilTree(
    centerX: Float,
    surfaceY: Float,
    growProgress: Float,
    leyFlow: Float,
    pulse: Float,
    path: Path,
    scratch: RootRibbonScratch
) {
    val treeReveal = (growProgress / 0.35f).coerceIn(0f, 1f)
    if (treeReveal <= 0.02f) return

    val cx = snap2(centerX)
    val sy = snap2(surfaceY)
    val swayX = sin(pulse * 2.0 * PI).toFloat() * 1.6f

    // --- 1. LINGKARAN ASTROLAB KOSMIK HALUS DI BELAKANG TAJUK POHON DUNIA ---
    drawWorldTreeCosmicHalo(
        cx = cx,
        cy = sy - 144f,
        outerRadius = 126f,
        innerRadius = 102f,
        pulse = pulse,
        leyFlow = leyFlow,
        alpha = treeReveal,
        path = path
    )

    // --- 2. BAYANGAN PANGKAL POHON & PRASASTI RUNE PENJAGA DI KIRI/KANAN ---
    drawOval(
        color = GrowtopiaOutline,
        topLeft = Offset(cx - 118f, sy - 6f),
        size = Size(236f, 12f),
        alpha = 0.26f * treeReveal
    )
    drawFlankingRunestone(cx - 134f, sy + 2f, isLeft = true, pulse = pulse, alpha = treeReveal, path = path)
    drawFlankingRunestone(cx + 136f, sy + 2f, isLeft = false, pulse = pulse, alpha = treeReveal, path = path)

    // --- 3. SILUET KANOPI BELAKANG YANG LUAS UNTUK KEDALAMAN 3D ---
    drawBackCanopyMass(path, cx - 102f + swayX * 0.4f, sy - 128f, 68f, 34f, CanopyUnderShadow, treeReveal)
    drawBackCanopyMass(path, cx + 102f + swayX * 0.4f, sy - 128f, 68f, 34f, CanopyUnderShadow, treeReveal)
    drawBackCanopyMass(path, cx + swayX * 0.5f, sy - 156f, 96f, 44f, CanopyDeepTeal, treeReveal)

    // --- 4. DAHAN-DAHAN RAKSASA TERBUKA YANG MELENGKUNG ELEGAN ---
    // Dahan sayap bawah kiri & sub-cabang atasnya
    drawCurvedBough(
        path = path,
        scratch = scratch,
        x0 = cx - 18f,
        y0 = sy - 66f,
        c1x = cx - 72f,
        c1y = sy - 76f,
        c2x = cx - 116f,
        c2y = sy - 90f,
        x1 = cx - 150f + swayX * 0.4f,
        y1 = sy - 102f,
        startHalfW = 11.0f,
        endHalfW = 3.5f,
        veinColor = LeyLineCyan,
        alpha = treeReveal
    )
    drawCurvedBough(
        path = path,
        scratch = scratch,
        x0 = cx - 92f,
        y0 = sy - 86f,
        c1x = cx - 104f,
        c1y = sy - 104f,
        c2x = cx - 114f,
        c2y = sy - 116f,
        x1 = cx - 122f + swayX * 0.5f,
        y1 = sy - 126f,
        startHalfW = 5.4f,
        endHalfW = 2.4f,
        veinColor = GrowtopiaEmeraldOnline,
        alpha = treeReveal
    )

    // Dahan sayap bawah kanan & sub-cabang atasnya
    drawCurvedBough(
        path = path,
        scratch = scratch,
        x0 = cx + 18f,
        y0 = sy - 68f,
        c1x = cx + 74f,
        c1y = sy - 78f,
        c2x = cx + 118f,
        c2y = sy - 92f,
        x1 = cx + 152f + swayX * 0.4f,
        y1 = sy - 106f,
        startHalfW = 11.0f,
        endHalfW = 3.5f,
        veinColor = LeyLineCyan,
        alpha = treeReveal
    )
    drawCurvedBough(
        path = path,
        scratch = scratch,
        x0 = cx + 94f,
        y0 = sy - 88f,
        c1x = cx + 106f,
        c1y = sy - 106f,
        c2x = cx + 116f,
        c2y = sy - 118f,
        x1 = cx + 124f + swayX * 0.5f,
        y1 = sy - 130f,
        startHalfW = 5.4f,
        endHalfW = 2.4f,
        veinColor = GrowtopiaEmeraldOnline,
        alpha = treeReveal
    )

    // Dahan lengkung tengah kiri & kanan
    drawCurvedBough(
        path = path,
        scratch = scratch,
        x0 = cx - 14f,
        y0 = sy - 92f,
        c1x = cx - 50f,
        c1y = sy - 114f,
        c2x = cx - 84f,
        c2y = sy - 140f,
        x1 = cx - 108f + swayX * 0.6f,
        y1 = sy - 164f,
        startHalfW = 8.4f,
        endHalfW = 3.0f,
        veinColor = LeyLineCyan,
        alpha = treeReveal
    )
    drawCurvedBough(
        path = path,
        scratch = scratch,
        x0 = cx + 14f,
        y0 = sy - 94f,
        c1x = cx + 52f,
        c1y = sy - 116f,
        c2x = cx + 86f,
        c2y = sy - 138f,
        x1 = cx + 110f + swayX * 0.6f,
        y1 = sy - 160f,
        startHalfW = 8.4f,
        endHalfW = 3.0f,
        veinColor = LeyLineCyan,
        alpha = treeReveal
    )

    // Dahan puncak mahkota kiri, kanan & puncak tengah
    drawCurvedBough(
        path = path,
        scratch = scratch,
        x0 = cx - 6f,
        y0 = sy - 110f,
        c1x = cx - 22f,
        c1y = sy - 138f,
        c2x = cx - 36f,
        c2y = sy - 160f,
        x1 = cx - 46f + swayX * 0.7f,
        y1 = sy - 178f,
        startHalfW = 6.2f,
        endHalfW = 2.6f,
        veinColor = GrowtopiaGoldTrim,
        alpha = treeReveal
    )
    drawCurvedBough(
        path = path,
        scratch = scratch,
        x0 = cx + 6f,
        y0 = sy - 110f,
        c1x = cx + 22f,
        c1y = sy - 138f,
        c2x = cx + 36f,
        c2y = sy - 158f,
        x1 = cx + 48f + swayX * 0.7f,
        y1 = sy - 176f,
        startHalfW = 6.2f,
        endHalfW = 2.6f,
        veinColor = GrowtopiaGoldTrim,
        alpha = treeReveal
    )
    drawCurvedBough(
        path = path,
        scratch = scratch,
        x0 = cx,
        y0 = sy - 108f,
        c1x = cx - 5f,
        c1y = sy - 140f,
        c2x = cx + 4f,
        c2y = sy - 170f,
        x1 = cx + swayX * 0.8f,
        y1 = sy - 196f,
        startHalfW = 6.5f,
        endHalfW = 2.8f,
        veinColor = LeyLineCyan,
        alpha = treeReveal
    )

    // --- 5. BATANG RAKSASA BERPILIN & BAHU AKAR PENOPANG LEBAR (ROOT BUTTRESS) ---
    path.rewind()
    path.moveTo(cx - 42f, sy - 112f)
    path.lineTo(cx + 42f, sy - 112f)
    path.lineTo(cx + 33f, sy - 64f)
    path.lineTo(cx + 33f, sy - 38f)
    path.lineTo(cx + 52f, sy - 12f)
    path.lineTo(cx + 110f, sy + 7f)
    path.lineTo(cx + 88f, sy + 11f)
    path.lineTo(cx + 58f, sy + 6f)
    path.lineTo(cx + 42f, sy + 11f)
    path.lineTo(cx + 20f, sy + 6f)
    path.lineTo(cx + 12f, sy + 10f)
    path.lineTo(cx - 12f, sy + 10f)
    path.lineTo(cx - 20f, sy + 6f)
    path.lineTo(cx - 42f, sy + 11f)
    path.lineTo(cx - 58f, sy + 6f)
    path.lineTo(cx - 88f, sy + 11f)
    path.lineTo(cx - 110f, sy + 7f)
    path.lineTo(cx - 52f, sy - 12f)
    path.lineTo(cx - 33f, sy - 38f)
    path.lineTo(cx - 33f, sy - 64f)
    path.close()
    drawPath(path, GrowtopiaOutline, alpha = treeReveal)

    // Lapisan dasar faset kulit kayu batang utama (arah cahaya kiri-atas 225 deg).
    fillQuad(path, cx - 32f, sy - 110f, cx - 12f, sy - 110f, cx - 14f, sy + 6f, cx - 32f, sy + 3f, BarkHighlight, treeReveal)
    fillQuad(path, cx - 12f, sy - 110f, cx + 10f, sy - 110f, cx + 11f, sy + 7f, cx - 14f, sy + 7f, BarkMid, treeReveal)
    fillQuad(path, cx + 10f, sy - 110f, cx + 32f, sy - 110f, cx + 32f, sy + 3f, cx + 11f, sy + 7f, BarkShadow, treeReveal)

    // Bahu flare atas menuju cabang kiri/kanan agar menyatu ke balik kanopi tanpa garis potong datar.
    fillTriangle(path, cx - 40f, sy - 110f, cx - 22f, sy - 84f, cx - 30f, sy - 60f, BarkHighlight, treeReveal)
    fillTriangle(path, cx + 40f, sy - 110f, cx + 30f, sy - 60f, cx + 22f, sy - 84f, BarkCrevice, treeReveal)

    // Urat kayu berpilin diagonal khas pohon purba ribuan tahun.
    fillQuad(path, cx - 30f, sy - 76f, cx - 18f, sy - 82f, cx + 6f, sy - 20f, cx - 8f, sy - 16f, BarkHighlight, treeReveal * 0.9f)
    fillQuad(path, cx - 8f, sy - 82f, cx + 8f, sy - 76f, cx - 16f, sy - 14f, cx - 28f, sy - 20f, BarkMid, treeReveal * 0.95f)
    fillQuad(path, cx + 12f, sy - 82f, cx + 28f, sy - 74f, cx + 8f, sy - 10f, cx - 6f, sy - 16f, BarkCrevice, treeReveal * 0.92f)
    fillTriangle(path, cx - 28f, sy - 42f, cx - 16f, sy - 28f, cx - 30f, sy - 10f, BarkShadow, treeReveal * 0.78f)
    fillTriangle(path, cx + 16f, sy - 54f, cx + 30f, sy - 38f, cx + 18f, sy - 16f, BarkCrevice, treeReveal * 0.85f)

    // Akar penopang bahu kiri jauh & dekat (mencengkeram permukaan rumput & konektor branch).
    fillTriangle(path, cx - 32f, sy - 30f, cx - 32f, sy + 3f, cx - 105f, sy + 6f, BarkHighlight, treeReveal)
    fillTriangle(path, cx - 32f, sy - 10f, cx - 105f, sy + 6f, cx - 86f, sy + 9f, BarkMid, treeReveal)
    fillTriangle(path, cx - 32f, sy - 16f, cx - 58f, sy + 5f, cx - 38f, sy + 9f, BarkShadow, treeReveal)
    fillTriangle(path, cx - 22f, sy - 12f, cx - 38f, sy + 9f, cx - 18f, sy + 6f, BarkShadow, treeReveal)

    // Akar penopang bahu kanan jauh & dekat.
    fillTriangle(path, cx + 32f, sy - 30f, cx + 105f, sy + 6f, cx + 32f, sy + 3f, BarkShadow, treeReveal)
    fillTriangle(path, cx + 32f, sy - 10f, cx + 86f, sy + 9f, cx + 105f, sy + 6f, BarkCrevice, treeReveal)
    fillTriangle(path, cx + 32f, sy - 16f, cx + 38f, sy + 9f, cx + 58f, sy + 5f, BarkCrevice, treeReveal)
    fillTriangle(path, cx + 22f, sy - 12f, cx + 18f, sy + 6f, cx + 38f, sy + 9f, BarkMid, treeReveal)

    // Akar tunggang tengah pangkal batang menyatu mulus ke konektor `main`.
    fillTriangle(path, cx - 12f, sy - 18f, cx + 12f, sy - 18f, cx + 11f, sy + 9f, BarkShadow, treeReveal)
    fillTriangle(path, cx - 12f, sy - 18f, cx + 3f, sy + 9f, cx - 11f, sy + 9f, BarkMid, treeReveal)

    // Rumpun lumut zamrud di atas pangkal bahu akar kiri & kanan.
    drawMossTuft(cx - 78f, sy + 1f, 20f, 5f, treeReveal)
    drawMossTuft(cx - 46f, sy - 6f, 16f, 5f, treeReveal)
    drawMossTuft(cx + 50f, sy - 6f, 16f, 5f, treeReveal)
    drawMossTuft(cx + 76f, sy + 1f, 20f, 5f, treeReveal)

    // --- 6. RELUNG JANTUNG POHON DUNIA & URAT ENERGI BIFROST ---
    path.rewind()
    path.moveTo(cx, sy - 62f)
    path.lineTo(cx + 9f, sy - 50f)
    path.lineTo(cx + 10f, sy - 20f)
    path.lineTo(cx - 10f, sy - 20f)
    path.lineTo(cx - 9f, sy - 50f)
    path.close()
    drawPath(path, GrowtopiaOutline, alpha = treeReveal)

    path.rewind()
    path.moveTo(cx, sy - 59f)
    path.lineTo(cx + 6.5f, sy - 49f)
    path.lineTo(cx + 7.5f, sy - 22f)
    path.lineTo(cx - 7.5f, sy - 22f)
    path.lineTo(cx - 6.5f, sy - 49f)
    path.close()
    drawPath(path, CanopyUnderShadow, alpha = treeReveal)

    // Aliran sungai energi dari akar naik menuju cabang tajuk.
    drawRect(
        color = CanopyUnderShadow,
        topLeft = Offset(cx - 2.6f, sy - 86f),
        size = Size(5.2f, 94f),
        alpha = treeReveal
    )
    drawRect(
        color = LeyLineCyan,
        topLeft = Offset(cx - 1.4f, sy - 84f),
        size = Size(2.8f, 92f),
        alpha = (0.76f + 0.24f * pulse) * treeReveal
    )
    // Urat sap bercabang dari jantung pohon ke kiri & kanan dahan.
    drawRect(LeyLineCyan, Offset(cx - 16f, sy - 76f), Size(14f, 2f), alpha = 0.65f * treeReveal)
    drawRect(LeyLineCyan, Offset(cx + 2f, sy - 76f), Size(14f, 2f), alpha = 0.65f * treeReveal)

    val trunkPulseY = YggdrasilTreeMotion.lerpFloat(sy + 6f, sy - 84f, leyFlow)
    drawRect(
        color = GrowtopiaEmeraldOnline,
        topLeft = Offset(cx - 2.2f, trunkPulseY - 6f),
        size = Size(4.4f, 12f),
        alpha = 0.94f * treeReveal
    )

    // Kristal Inti Benih Dunia di dalam relung batang.
    drawDiamondPath(cx, sy - 40f, 8.2f, GrowtopiaOutline, path, alpha = treeReveal)
    drawDiamondPath(cx, sy - 40f, 6.2f, LeyLineCyan, path, alpha = treeReveal)
    drawDiamondPath(cx, sy - 40f, 3.6f, GrowtopiaGoldTrim, path, alpha = (0.78f + 0.22f * pulse) * treeReveal)
    drawDiamondPath(cx, sy - 40f, 1.8f, GrowtopiaBubbleWhite, path, alpha = treeReveal)

    // --- 7. SULUR CAHAYA MENGGANTUNG DARI DAHAN-DAHAN LEBAR ---
    drawHangingLightVines(cx = cx, sy = sy, swayX = swayX, pulse = pulse, alpha = treeReveal)

    // --- 8. KANOPI KUBAH POHON DUNIA BERLAPIS (MENYATU LUAS & ORGANIK) ---
    // Siluet dasar kanopi terpadu berbingkai luar #120D18 (menghilangkan garis potong hitam antar-lapisan)
    drawUnifiedWorldCanopyBase(path = path, cx = cx, sy = sy, swayX = swayX, alpha = treeReveal)

    // Tingkat 1: Sayap tajuk kiri & kanan luas + bahu sayap dalam
    drawSculptedCanopyCloud(
        path = path,
        cx = cx - 140f + swayX * 0.45f,
        cy = sy - 114f,
        rx = 50f,
        ry = 26f,
        alpha = treeReveal,
        includeHeavyOutline = false
    )
    drawSculptedCanopyCloud(
        path = path,
        cx = cx + 140f + swayX * 0.45f,
        cy = sy - 116f,
        rx = 50f,
        ry = 26f,
        alpha = treeReveal,
        includeHeavyOutline = false
    )
    drawSculptedCanopyCloud(
        path = path,
        cx = cx - 86f + swayX * 0.55f,
        cy = sy - 122f,
        rx = 46f,
        ry = 25f,
        alpha = treeReveal,
        includeHeavyOutline = false
    )
    drawSculptedCanopyCloud(
        path = path,
        cx = cx + 88f + swayX * 0.55f,
        cy = sy - 124f,
        rx = 46f,
        ry = 25f,
        alpha = treeReveal,
        includeHeavyOutline = false
    )

    // Tingkat 2: Teras tajuk tengah yang megah & lebar
    drawSculptedCanopyCloud(
        path = path,
        cx = cx - 102f + swayX * 0.65f,
        cy = sy - 156f,
        rx = 52f,
        ry = 28f,
        alpha = treeReveal,
        includeHeavyOutline = false
    )
    drawSculptedCanopyCloud(
        path = path,
        cx = cx + 104f + swayX * 0.65f,
        cy = sy - 154f,
        rx = 52f,
        ry = 28f,
        alpha = treeReveal,
        includeHeavyOutline = false
    )
    drawSculptedCanopyCloud(
        path = path,
        cx = cx + swayX * 0.70f,
        cy = sy - 150f,
        rx = 66f,
        ry = 32f,
        alpha = treeReveal,
        includeHeavyOutline = false
    )

    // Tingkat 3: Bahu mahkota atas
    drawSculptedCanopyCloud(
        path = path,
        cx = cx - 56f + swayX * 0.85f,
        cy = sy - 188f,
        rx = 48f,
        ry = 26f,
        alpha = treeReveal,
        includeHeavyOutline = false
    )
    drawSculptedCanopyCloud(
        path = path,
        cx = cx + 58f + swayX * 0.85f,
        cy = sy - 186f,
        rx = 48f,
        ry = 26f,
        alpha = treeReveal,
        includeHeavyOutline = false
    )

    // Tingkat 4: Kubah agung puncak mahkota Yggdrasil (memanjang melingkar, bukan kerucut lancip)
    drawSculptedCanopyCloud(
        path = path,
        cx = cx + swayX,
        cy = sy - 210f,
        rx = 64f,
        ry = 30f,
        alpha = treeReveal,
        isCrownApex = true,
        includeHeavyOutline = false
    )

    // Aksen ranting gelap halus yang masih mengintip di antara lapisan daun
    drawRect(BarkCrevice, Offset(cx - 64f + swayX * 0.6f, sy - 148f), Size(14f, 3f), alpha = 0.7f * treeReveal)
    drawRect(BarkCrevice, Offset(cx + 48f + swayX * 0.6f, sy - 146f), Size(14f, 3f), alpha = 0.7f * treeReveal)

    // --- 9. 9 PERMATA KONSTELASI NINE REALMS DI TAJUK YGGDRASIL ---
    val gemSwayMid = swayX * 0.65f
    val gemSwayWing = swayX * 0.45f
    drawCanopyRuneGem(cx + swayX, sy - 214f, 5.4f, NineRealmsGemColors[0], (0.78f + 0.22f * pulse) * treeReveal, path)
    drawCanopyRuneGem(cx - 56f + swayX * 0.85f, sy - 188f, 4.4f, NineRealmsGemColors[1], (0.72f + 0.25f * pulse) * treeReveal, path)
    drawCanopyRuneGem(cx + 58f + swayX * 0.85f, sy - 186f, 4.4f, NineRealmsGemColors[2], (0.72f + 0.25f * (1f - pulse)) * treeReveal, path)
    drawCanopyRuneGem(cx - 102f + gemSwayMid, sy - 156f, 4.5f, NineRealmsGemColors[3], (0.74f + 0.24f * pulse) * treeReveal, path)
    drawCanopyRuneGem(cx + gemSwayMid, sy - 150f, 4.8f, NineRealmsGemColors[4], (0.76f + 0.22f * (1f - pulse)) * treeReveal, path)
    drawCanopyRuneGem(cx + 104f + gemSwayMid, sy - 154f, 4.5f, NineRealmsGemColors[5], (0.74f + 0.24f * pulse) * treeReveal, path)
    drawCanopyRuneGem(cx - 142f + gemSwayWing, sy - 114f, 4.2f, NineRealmsGemColors[6], (0.72f + 0.25f * (1f - pulse)) * treeReveal, path)
    drawCanopyRuneGem(cx - 86f + gemSwayWing, sy - 122f, 4.0f, NineRealmsGemColors[7], (0.72f + 0.25f * pulse) * treeReveal, path)
    drawCanopyRuneGem(cx + 142f + gemSwayWing, sy - 116f, 4.2f, NineRealmsGemColors[8], (0.72f + 0.25f * (1f - pulse)) * treeReveal, path)
}

private fun DrawScope.drawWorldTreeCosmicHalo(
    cx: Float,
    cy: Float,
    outerRadius: Float,
    innerRadius: Float,
    pulse: Float,
    leyFlow: Float,
    alpha: Float,
    path: Path,
    outerColor: Color = LeyLineCyan,
    innerColor: Color = GrowtopiaGoldTrim
) {
    val ringAlpha = (0.20f + 0.12f * pulse) * alpha
    val segments = 16
    val rotOffset = leyFlow * (2.0 * PI / segments).toFloat()

    // Cincin astrolabe luar putus-putus
    for (i in 0 until segments) {
        if ((i and 1) == 1) continue
        val a0 = rotOffset + (i.toFloat() / segments) * (2f * PI).toFloat()
        val a1 = rotOffset + ((i + 0.72f) / segments) * (2f * PI).toFloat()
        val x0 = cx + cos(a0) * outerRadius
        val y0 = cy + sin(a0) * outerRadius
        val x1 = cx + cos(a1) * outerRadius
        val y1 = cy + sin(a1) * outerRadius
        val x2 = cx + cos(a1) * (outerRadius - 2.4f)
        val y2 = cy + sin(a1) * (outerRadius - 2.4f)
        val x3 = cx + cos(a0) * (outerRadius - 2.4f)
        val y3 = cy + sin(a0) * (outerRadius - 2.4f)
        fillQuad(path, x0, y0, x1, y1, x2, y2, x3, y3, outerColor, ringAlpha)
    }

    // Cincin dalam selaras musim
    for (i in 0 until 12) {
        val a0 = -rotOffset * 0.7f + (i.toFloat() / 12f) * (2f * PI).toFloat()
        val a1 = a0 + 0.24f
        val x0 = cx + cos(a0) * innerRadius
        val y0 = cy + sin(a0) * innerRadius
        val x1 = cx + cos(a1) * innerRadius
        val y1 = cy + sin(a1) * innerRadius
        val x2 = cx + cos(a1) * (innerRadius - 2f)
        val y2 = cy + sin(a1) * (innerRadius - 2f)
        val x3 = cx + cos(a0) * (innerRadius - 2f)
        val y3 = cy + sin(a0) * (innerRadius - 2f)
        fillQuad(path, x0, y0, x1, y1, x2, y2, x3, y3, innerColor, ringAlpha * 0.72f)
    }

    // 8 bintang kompas kecil pada orbit cincin luar
    for (i in 0 until 8) {
        val angle = (i * PI / 4.0).toFloat()
        val sx = snap2(cx + cos(angle) * (outerRadius + 5f))
        val sy = snap2(cy + sin(angle) * (outerRadius + 5f))
        val pipColor = if (i % 2 == 0) innerColor else outerColor
        drawRect(pipColor, Offset(sx - 1.5f, sy - 1.5f), Size(3f, 3f), alpha = (0.34f + 0.18f * pulse) * alpha)
    }
}

private fun DrawScope.drawFlankingRunestone(
    cx: Float,
    groundY: Float,
    isLeft: Boolean,
    pulse: Float,
    alpha: Float,
    path: Path
) {
    val lean = if (isLeft) -1.5f else 1.5f
    path.rewind()
    path.moveTo(cx - 8f, groundY)
    path.lineTo(cx - 7f + lean, groundY - 19f)
    path.lineTo(cx + lean, groundY - 25f)
    path.lineTo(cx + 7f + lean, groundY - 19f)
    path.lineTo(cx + 8f, groundY)
    path.close()
    drawPath(path, GrowtopiaOutline, alpha = alpha)

    fillQuad(path, cx - 6f, groundY - 1f, cx - 5f + lean, groundY - 18f, cx + lean, groundY - 22f, cx, groundY - 1f, GrowtopiaPanelHighlight, alpha)
    fillQuad(path, cx, groundY - 1f, cx + lean, groundY - 22f, cx + 5f + lean, groundY - 18f, cx + 6f, groundY - 1f, GrowtopiaPanelBevel, alpha)

    // Ukir rune menyala tipis di tengah batu prasasti
    val glowAlpha = (0.65f + 0.30f * pulse) * alpha
    drawRect(LeyLineCyan, Offset(cx - 1f + lean * 0.5f, groundY - 16f), Size(2f, 10f), alpha = glowAlpha)
    drawRect(GrowtopiaGoldTrim, Offset(cx - 3f + lean * 0.5f, groundY - 13f), Size(6f, 2f), alpha = glowAlpha)
}

private fun DrawScope.drawBackCanopyMass(
    path: Path,
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    color: Color,
    alpha: Float
) {
    path.rewind()
    path.moveTo(cx - rx, cy + ry * 0.25f)
    path.lineTo(cx - rx * 0.78f, cy - ry * 0.55f)
    path.lineTo(cx - rx * 0.28f, cy - ry)
    path.lineTo(cx + rx * 0.28f, cy - ry)
    path.lineTo(cx + rx * 0.78f, cy - ry * 0.55f)
    path.lineTo(cx + rx, cy + ry * 0.25f)
    path.lineTo(cx + rx * 0.52f, cy + ry * 0.62f)
    path.lineTo(cx - rx * 0.52f, cy + ry * 0.62f)
    path.close()
    drawPath(path, color, alpha = alpha)
}

private fun DrawScope.drawCurvedBough(
    path: Path,
    scratch: RootRibbonScratch,
    x0: Float,
    y0: Float,
    c1x: Float,
    c1y: Float,
    c2x: Float,
    c2y: Float,
    x1: Float,
    y1: Float,
    startHalfW: Float,
    endHalfW: Float,
    veinColor: Color,
    alpha: Float
) {
    val steps = 8
    val count = steps + 1
    for (i in 0 until count) {
        val u = i.toFloat() / steps.toFloat()
        scratch.px[i] = YggdrasilTreeMotion.cubicBezier(x0, c1x, c2x, x1, u)
        scratch.py[i] = YggdrasilTreeMotion.cubicBezier(y0, c1y, c2y, y1, u)
        scratch.hw[i] = YggdrasilTreeMotion.lerpFloat(startHalfW, endHalfW, u)
    }
    computeRibbonNormals(scratch, count)

    buildRibbonBandPath(path, scratch, count, -1f, 1f, -2.0f, 2.0f)
    drawPath(path, GrowtopiaOutline, alpha = alpha)

    buildRibbonBandPath(path, scratch, count, -1f, 1f, 0f, 0f)
    drawPath(path, BarkMid, alpha = alpha)

    // Cahaya 225 deg dari kiri-atas menerangi sisi atas dahan
    buildRibbonBandPath(path, scratch, count, -1f, -0.05f, 0f, 0f)
    drawPath(path, BarkHighlight, alpha = alpha)

    buildRibbonBandPath(path, scratch, count, 0.28f, 1f, 0f, 0f)
    drawPath(path, BarkCrevice, alpha = alpha)

    buildRibbonBandPath(path, scratch, count, -0.14f, 0.14f, 0f, 0f)
    drawPath(path, veinColor, alpha = 0.42f * alpha)
}

private fun DrawScope.drawMossTuft(
    cx: Float,
    cy: Float,
    width: Float,
    height: Float,
    alpha: Float
) {
    drawRect(GrowtopiaOutline, Offset(cx - width * 0.5f - 1f, cy - 1f), Size(width + 2f, height + 2f), alpha = alpha)
    drawRect(GrassShadow, Offset(cx - width * 0.5f, cy), Size(width, height), alpha = alpha)
    drawRect(GrassMid, Offset(cx - width * 0.45f, cy), Size(width * 0.78f, height * 0.65f), alpha = alpha)
    drawRect(GrassBright, Offset(cx - width * 0.35f, cy), Size(width * 0.45f, height * 0.35f), alpha = alpha)
}

private fun DrawScope.drawHangingLightVines(
    cx: Float,
    sy: Float,
    swayX: Float,
    pulse: Float,
    alpha: Float
) {
    // Pasangan (offsetX dari cx, anchorY dari sy, panjang sulur)
    for (i in 0 until 11) {
        val offX = when (i) {
            0 -> -156f
            1 -> -128f
            2 -> -102f
            3 -> -74f
            4 -> -48f
            5 -> 0f
            6 -> 48f
            7 -> 76f
            8 -> 104f
            9 -> 130f
            else -> 158f
        }
        val anchorOffY = when (i) {
            0, 10 -> -100f
            1, 9 -> -108f
            2, 8 -> -112f
            3, 7 -> -102f
            4, 6 -> -118f
            else -> -126f
        }
        val length = 22f + (i % 4) * 9f
        val vx = cx + offX + swayX * 0.6f
        val vy = sy + anchorOffY
        val segs = 4
        val stepH = length / segs
        val vineColor = if (i % 2 == 0) CanopyDeepTeal else CanopyShadow
        for (s in 0 until segs) {
            val sx = snap2(vx + sin(pulse * PI + i + s * 0.7).toFloat() * 1.4f)
            val segY = snap2(vy + s * stepH)
            drawRect(vineColor, Offset(sx - 1f, segY), Size(2f, stepH + 0.5f), alpha = 0.85f * alpha)
        }
        val tipX = snap2(vx + sin(pulse * PI + i + segs * 0.7).toFloat() * 1.4f)
        val tipY = snap2(vy + length)
        val dewCol = when (i % 3) {
            0 -> GrowtopiaGoldTrim
            1 -> LeyLineCyan
            else -> GrowtopiaEmeraldOnline
        }
        val dewAlpha = (0.55f + 0.40f * sin((pulse * PI) + i * 0.9).toFloat().let { 0.5f + 0.5f * it }) * alpha
        drawRect(GrowtopiaOutline, Offset(tipX - 2.5f, tipY - 1.5f), Size(5f, 5f), alpha = dewAlpha * 0.8f)
        drawRect(dewCol, Offset(tipX - 1.5f, tipY - 0.5f), Size(3f, 3f), alpha = dewAlpha)
    }
}

private fun DrawScope.drawUnifiedWorldCanopyBase(
    path: Path,
    cx: Float,
    sy: Float,
    swayX: Float,
    alpha: Float
) {
    val cloudSpecs = arrayOf(
        floatArrayOf(-140f, -114f, 50f, 26f, 0.45f),
        floatArrayOf(140f, -116f, 50f, 26f, 0.45f),
        floatArrayOf(-86f, -122f, 46f, 25f, 0.55f),
        floatArrayOf(88f, -124f, 46f, 25f, 0.55f),
        floatArrayOf(-102f, -156f, 52f, 28f, 0.65f),
        floatArrayOf(104f, -154f, 52f, 28f, 0.65f),
        floatArrayOf(0f, -150f, 66f, 32f, 0.70f),
        floatArrayOf(-56f, -188f, 48f, 26f, 0.85f),
        floatArrayOf(58f, -186f, 48f, 26f, 0.85f),
        floatArrayOf(0f, -210f, 64f, 30f, 1.00f)
    )
    val pad = 3.2f
    for (i in cloudSpecs.indices) {
        val spec = cloudSpecs[i]
        val bx = cx + spec[0] + swayX * spec[4]
        val by = sy + spec[1]
        val rx = spec[2] + pad
        val ry = spec[3] + pad
        drawCloudPolygon(path, bx, by, rx, ry, GrowtopiaOutline, alpha)
    }
    for (i in cloudSpecs.indices) {
        val spec = cloudSpecs[i]
        val bx = cx + spec[0] + swayX * spec[4]
        val by = sy + spec[1]
        drawCloudPolygon(path, bx, by, spec[2], spec[3], CanopyUnderShadow, alpha)
    }
}

private fun DrawScope.drawCloudPolygon(
    path: Path,
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    color: Color,
    alpha: Float
) {
    path.rewind()
    path.moveTo(cx - rx, cy + ry * 0.16f)
    path.lineTo(cx - rx * 0.84f, cy - ry * 0.50f)
    path.lineTo(cx - rx * 0.42f, cy - ry * 0.90f)
    path.lineTo(cx, cy - ry)
    path.lineTo(cx + rx * 0.44f, cy - ry * 0.88f)
    path.lineTo(cx + rx * 0.84f, cy - ry * 0.48f)
    path.lineTo(cx + rx, cy + ry * 0.18f)
    path.lineTo(cx + rx * 0.62f, cy + ry * 0.58f)
    path.lineTo(cx - rx * 0.62f, cy + ry * 0.58f)
    path.close()
    drawPath(path, color, alpha = alpha)
}

private fun DrawScope.drawSculptedCanopyCloud(
    path: Path,
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    alpha: Float,
    isCrownApex: Boolean = false,
    includeHeavyOutline: Boolean = true
) {
    // 9 simpul poligon kubah daun melebar dengan bagian bawah rata dan puncak membulat.
    val p0x = cx - rx
    val p0y = cy + ry * 0.16f
    val p1x = cx - rx * 0.84f
    val p1y = cy - ry * 0.50f
    val p2x = cx - rx * 0.42f
    val p2y = cy - ry * 0.90f
    val p3x = cx
    val p3y = cy - ry
    val p4x = cx + rx * 0.44f
    val p4y = cy - ry * 0.88f
    val p5x = cx + rx * 0.84f
    val p5y = cy - ry * 0.48f
    val p6x = cx + rx
    val p6y = cy + ry * 0.18f
    val p7x = cx + rx * 0.62f
    val p7y = cy + ry * 0.58f
    val p8x = cx - rx * 0.62f
    val p8y = cy + ry * 0.58f

    if (includeHeavyOutline) {
        val pad = 2.6f
        drawCloudPolygon(path, cx, cy, rx + pad, ry + pad, GrowtopiaOutline, alpha)
    } else {
        // Bayangan tipis lembut untuk memisahkan tingkat teras daun tanpa kotak garis hitam kaku.
        val rimPad = 1.6f
        drawCloudPolygon(path, cx, cy + 1.5f, rx + rimPad, ry + rimPad, CanopyUnderShadow, alpha * 0.88f)
    }

    // Badan dasar bayangan daun dalam
    drawCloudPolygon(path, cx, cy, rx, ry, CanopyShadow, alpha)

    // Pita bayangan bawah kubah (kedalaman dedaunan bagian bawah & kanan)
    fillQuad(path, p0x, p0y, cx - rx * 0.12f, cy + ry * 0.08f, p7x, p7y, p8x, p8y, CanopyUnderShadow, alpha)
    fillQuad(path, cx - rx * 0.12f, cy + ry * 0.08f, p6x, p6y, p7x, p7y, cx + rx * 0.12f, cy + ry * 0.42f, CanopyDeepTeal, alpha)

    // Faset dedaunan tengah-kanan (cahaya sedang)
    fillQuad(path, cx - rx * 0.14f, cy - ry * 0.36f, p4x, p4y, p5x, p5y, p6x, p6y, CanopyMid, alpha)
    fillTriangle(path, cx - rx * 0.14f, cy - ry * 0.36f, p6x, p6y, cx - rx * 0.08f, cy + ry * 0.12f, CanopyMid, alpha)

    // Teras dedaunan tersinari matahari dari kiri-atas (225 deg)
    fillQuad(path, p0x, p0y, p1x, p1y, p2x, p2y, cx - rx * 0.12f, cy + ry * 0.02f, CanopyBright, alpha)
    fillTriangle(path, p2x, p2y, p3x, p3y, cx - rx * 0.12f, cy + ry * 0.02f, CanopyBright, alpha)
    fillTriangle(path, p3x, p3y, p4x, p4y, cx + rx * 0.10f, cy - ry * 0.24f, CanopyMid, alpha)

    // Sorotan mahkota daun teratas (bernuansa emas-limau halus di puncak Yggdrasil)
    val crestColor = if (isCrownApex) GrowtopiaEmeraldOnline else CanopyBright
    fillTriangle(
        path,
        cx - rx * 0.58f,
        cy - ry * 0.56f,
        cx - rx * 0.16f,
        cy - ry * 0.92f,
        cx + rx * 0.08f,
        cy - ry * 0.46f,
        crestColor,
        alpha = if (isCrownApex) 0.72f * alpha else 0.92f * alpha
    )
    if (isCrownApex) {
        drawRect(GrowtopiaGoldTrim, Offset(snap2(cx - rx * 0.22f), snap2(cy - ry * 0.88f)), Size(10f, 2.5f), alpha = 0.75f * alpha)
        drawRect(GrowtopiaGoldTrim, Offset(snap2(cx + 2f), snap2(cy - ry * 0.94f)), Size(8f, 2.5f), alpha = 0.65f * alpha)
    }
}

private fun DrawScope.drawCanopyRuneGem(
    cx: Float,
    cy: Float,
    r: Float,
    gemColor: Color,
    alpha: Float,
    path: Path
) {
    drawDiamondPath(cx, cy, r + 1.6f, GrowtopiaOutline, path, alpha = alpha)
    drawDiamondPath(cx, cy, r, gemColor, path, alpha = alpha)
    drawDiamondPath(cx, cy, r * 0.46f, GrowtopiaBubbleWhite, path, alpha = alpha)
}

private fun DrawScope.drawCanopyRuneMotes(
    centerX: Float,
    surfaceY: Float,
    growProgress: Float,
    leyFlow: Float
) {
    if (growProgress <= 0.35f) return
    val revealAlpha = ((growProgress - 0.35f) / 0.65f).coerceIn(0f, 1f)
    for (i in 0 until 16) {
        val phase = YggdrasilTreeMotion.leyLinePulsePosition(leyFlow * 0.65f, i * 3 + 1)
        val mx = centerX - 175f + (((i * 197 + 53) % 350))
        val my = surfaceY - 54f - phase * 192f
        val fade = sin(phase * PI).toFloat().coerceIn(0f, 1f)
        val alpha = (0.18f + 0.58f * fade) * revealAlpha
        val col = CanopyRuneColors[i % CanopyRuneColors.size]
        drawRect(
            color = col,
            topLeft = Offset(snap2(mx), snap2(my)),
            size = Size(3f, 3f),
            alpha = alpha
        )
    }
}

private fun DrawScope.drawSurfaceLateralRoots(
    centerX: Float,
    surfaceY: Float,
    maxY: Float,
    growProgress: Float,
    palette: YggdrasilRootPalette,
    path: Path,
    scratch: RootRibbonScratch
) {
    val startDepth = 0f
    val endDepth = YggdrasilTreeMotion.depthFractionFromSurface(surfaceY + 128f, surfaceY, maxY)
    val reveal = YggdrasilTreeMotion.segmentGrowProgress(growProgress, startDepth, endDepth)
    if (reveal <= 0.04f) return

    // Mahkota pangkal akar lebar beranyam tepat di bawah gundukan tanah agar menyambung mulus dengan sprite pohon.
    path.rewind()
    path.moveTo(centerX - 96f, surfaceY + 2f)
    path.quadraticTo(centerX - 48f, surfaceY + 16f, centerX - 24f, surfaceY + 34f)
    path.quadraticTo(centerX, surfaceY + 46f, centerX + 24f, surfaceY + 34f)
    path.quadraticTo(centerX + 48f, surfaceY + 16f, centerX + 96f, surfaceY + 2f)
    path.close()
    drawPath(path, GrowtopiaOutline, alpha = 0.88f * reveal)

    path.rewind()
    path.moveTo(centerX - 88f, surfaceY + 3f)
    path.quadraticTo(centerX - 44f, surfaceY + 14f, centerX - 20f, surfaceY + 30f)
    path.quadraticTo(centerX, surfaceY + 41f, centerX + 20f, surfaceY + 30f)
    path.quadraticTo(centerX + 44f, surfaceY + 14f, centerX + 88f, surfaceY + 3f)
    path.close()
    drawPath(path, palette.barkShadow, alpha = reveal)

    path.rewind()
    path.moveTo(centerX - 72f, surfaceY + 3f)
    path.quadraticTo(centerX - 30f, surfaceY + 11f, centerX - 8f, surfaceY + 28f)
    path.lineTo(centerX + 6f, surfaceY + 22f)
    path.quadraticTo(centerX - 18f, surfaceY + 8f, centerX - 58f, surfaceY + 3f)
    path.close()
    drawPath(path, palette.barkMid, alpha = 0.90f * reveal)

    // 6 akar penyangga melengkung organik menyebar ke kiri & kanan menembus lapisan loam atas.
    drawShallowSpreadingRoot(
        path = path,
        scratch = scratch,
        x0 = centerX - 82f,
        y0 = surfaceY + 5f,
        c1x = centerX - 138f,
        c1y = surfaceY + 14f,
        c2x = centerX - 182f,
        c2y = surfaceY + 38f,
        x1 = centerX - 228f,
        y1 = surfaceY + 54f,
        startHalfW = 7.6f,
        endHalfW = 1.4f,
        revealFraction = reveal,
        phase = 0.7f,
        veinColor = palette.sapGlow,
        palette = palette
    )
    drawShallowSpreadingRoot(
        path = path,
        scratch = scratch,
        x0 = centerX - 54f,
        y0 = surfaceY + 7f,
        c1x = centerX - 104f,
        c1y = surfaceY + 32f,
        c2x = centerX - 132f,
        c2y = surfaceY + 78f,
        x1 = centerX - 166f,
        y1 = surfaceY + 112f,
        startHalfW = 8.4f,
        endHalfW = 1.6f,
        revealFraction = reveal,
        phase = 1.9f,
        veinColor = palette.sapCore,
        palette = palette
    )
    drawShallowSpreadingRoot(
        path = path,
        scratch = scratch,
        x0 = centerX - 24f,
        y0 = surfaceY + 10f,
        c1x = centerX - 54f,
        c1y = surfaceY + 46f,
        c2x = centerX - 66f,
        c2y = surfaceY + 96f,
        x1 = centerX - 88f,
        y1 = surfaceY + 132f,
        startHalfW = 6.2f,
        endHalfW = 1.3f,
        revealFraction = reveal,
        phase = 2.6f,
        veinColor = palette.sapGlow,
        palette = palette
    )
    drawShallowSpreadingRoot(
        path = path,
        scratch = scratch,
        x0 = centerX + 82f,
        y0 = surfaceY + 5f,
        c1x = centerX + 138f,
        c1y = surfaceY + 16f,
        c2x = centerX + 184f,
        c2y = surfaceY + 40f,
        x1 = centerX + 228f,
        y1 = surfaceY + 56f,
        startHalfW = 7.6f,
        endHalfW = 1.4f,
        revealFraction = reveal,
        phase = 3.1f,
        veinColor = palette.sapGlow,
        palette = palette
    )
    drawShallowSpreadingRoot(
        path = path,
        scratch = scratch,
        x0 = centerX + 54f,
        y0 = surfaceY + 7f,
        c1x = centerX + 104f,
        c1y = surfaceY + 34f,
        c2x = centerX + 134f,
        c2y = surfaceY + 80f,
        x1 = centerX + 164f,
        y1 = surfaceY + 114f,
        startHalfW = 8.4f,
        endHalfW = 1.6f,
        revealFraction = reveal,
        phase = 4.3f,
        veinColor = palette.sapCore,
        palette = palette
    )
    drawShallowSpreadingRoot(
        path = path,
        scratch = scratch,
        x0 = centerX + 24f,
        y0 = surfaceY + 10f,
        c1x = centerX + 54f,
        c1y = surfaceY + 48f,
        c2x = centerX + 68f,
        c2y = surfaceY + 98f,
        x1 = centerX + 90f,
        y1 = surfaceY + 134f,
        startHalfW = 6.2f,
        endHalfW = 1.3f,
        revealFraction = reveal,
        phase = 5.0f,
        veinColor = palette.sapGlow,
        palette = palette
    )
}

private fun DrawScope.drawShallowSpreadingRoot(
    path: Path,
    scratch: RootRibbonScratch,
    x0: Float,
    y0: Float,
    c1x: Float,
    c1y: Float,
    c2x: Float,
    c2y: Float,
    x1: Float,
    y1: Float,
    startHalfW: Float,
    endHalfW: Float,
    revealFraction: Float,
    phase: Float,
    veinColor: Color,
    palette: YggdrasilRootPalette
) {
    val steps = 16
    val count = steps + 1
    for (i in 0 until count) {
        val rawT = i.toFloat() / steps.toFloat()
        val u = rawT * revealFraction
        val bx = YggdrasilTreeMotion.cubicBezier(x0, c1x, c2x, x1, u)
        val by = YggdrasilTreeMotion.cubicBezier(y0, c1y, c2y, y1, u)
        val env = sin(u * PI).toFloat()
        scratch.px[i] = bx
        scratch.py[i] = by + sin(u * PI * 2.5 + phase).toFloat() * 4.2f * env
        scratch.hw[i] = YggdrasilTreeMotion.lerpFloat(startHalfW, endHalfW, u) *
            YggdrasilTreeMotion.rootBurlRadiusMultiplier(by, phase)
    }
    drawPopulatedWoodyRootRibbon(
        path = path,
        scratch = scratch,
        count = count,
        isMainTaproot = false,
        veinColor = veinColor,
        startHalfW = startHalfW,
        palette = palette
    )

    if (revealFraction > 0.50f) {
        val tendrilAlpha = ((revealFraction - 0.50f) / 0.50f).coerceIn(0f, 1f) * 0.88f
        val midIdx = count / 2
        val dir = if (x1 < x0) -1f else 1f
        drawCurvedForkedRootlet(
            path = path,
            x0 = scratch.px[midIdx],
            y0 = scratch.py[midIdx],
            dirX = dir,
            length = 26f,
            dropY = 20f,
            baseHalfW = 2.1f,
            curveSign = 1f,
            alpha = tendrilAlpha,
            palette = palette
        )
    }
}

private fun DrawScope.drawTreeRootConnector(
    layout: YggdrasilLayout,
    connector: YggdrasilTreeConnector,
    connectorIndex: Int,
    growProgress: Float,
    leyFlow: Float,
    surfaceY: Float,
    maxY: Float,
    palette: YggdrasilRootPalette,
    path: Path,
    scratch: RootRibbonScratch
) {
    val startDepth = YggdrasilTreeMotion.depthFractionFromSurface(connector.treeAnchorY, surfaceY, maxY)
    val endDepth = YggdrasilTreeMotion.depthFractionFromSurface(connector.nodeY, surfaceY, maxY)
    val segProgress = YggdrasilTreeMotion.segmentGrowProgress(growProgress, startDepth, endDepth)
    if (segProgress <= 0.01f) return

    val x0 = connector.treeAnchorX
    val y0 = connector.treeAnchorY
    val x1 = connector.nodeX
    val y1 = connector.nodeY
    val dy = (y1 - y0).coerceAtLeast(12f)
    val spanDist = hypot(x1 - x0, dy)
    val steps = (spanDist / 9f).roundToInt().coerceIn(if (connector.isTrunkConnector) 12 else 14, 140)
    val count = steps + 1

    val startHalfW = if (connector.isTrunkConnector) 13.6f else 8.4f
    val endHalfW = if (connector.isTrunkConnector) {
        YggdrasilTreeMotion.rootRadiusAtDepth(11.8f, 6.4f, endDepth)
    } else {
        YggdrasilTreeMotion.rootRadiusAtDepth(6.6f, 4.3f, endDepth)
    }
    val burlPhase = connectorIndex * 1.17f

    for (i in 0 until count) {
        val rawT = i.toFloat() / steps.toFloat()
        val u = rawT * segProgress
        val by = YggdrasilTreeMotion.lerpFloat(y0, y1, u)
        val corridorX = YggdrasilLayoutEngine.rootCorridorX(
            centerX = layout.centerX,
            y = by,
            surfaceY = surfaceY,
            lane = connector.lane,
            laneSpacing = layout.laneSpacing
        )
        val bx = YggdrasilTreeMotion.connectorBlendX(x0, corridorX, by - y0, dy)
        scratch.px[i] = bx
        scratch.py[i] = by
        scratch.hw[i] = YggdrasilTreeMotion.lerpFloat(startHalfW, endHalfW, u) *
            YggdrasilTreeMotion.rootBurlRadiusMultiplier(by, burlPhase)
    }

    val veinColor = if (connector.isTrunkConnector) {
        palette.sapCore
    } else {
        BranchLimbColors[abs(connector.lane) % BranchLimbColors.size]
    }

    drawPopulatedWoodyRootRibbon(
        path = path,
        scratch = scratch,
        count = count,
        isMainTaproot = connector.isTrunkConnector,
        veinColor = veinColor,
        startHalfW = startHalfW,
        palette = palette
    )

    // Akar serabut melengkung & bercabang sepanjang konektor panjang maupun dekat pangkal pohon.
    if (segProgress > 0.42f) {
        val tendrilAlpha = ((segProgress - 0.42f) / 0.58f).coerceIn(0f, 1f) * 0.90f
        val rootletCount = (dy / 96f).toInt().coerceIn(2, 6)
        for (rIdx in 0 until rootletCount) {
            val frac = (rIdx + 0.45f) / (rootletCount + 0.30f)
            if (frac > segProgress * 0.94f) continue
            val sampleIdx = (frac * steps).roundToInt().coerceIn(1, count - 2)
            val dir = when {
                connector.lane < 0 -> if (rIdx % 2 == 0) -1f else 1f
                connector.lane > 0 -> if (rIdx % 2 == 0) 1f else -1f
                else -> if ((rIdx + connectorIndex) % 2 == 0) -1f else 1f
            }
            drawCurvedForkedRootlet(
                path = path,
                x0 = scratch.px[sampleIdx],
                y0 = scratch.py[sampleIdx],
                dirX = dir,
                length = if (connector.isTrunkConnector) 30f else 24f,
                dropY = 20f,
                baseHalfW = if (connector.isTrunkConnector) 2.7f else 2.1f,
                curveSign = if (rIdx % 2 == 0) 1f else -1f,
                alpha = tendrilAlpha,
                palette = palette
            )
        }
    }

    // Pulsa energi berlian akar mengalir NAIK tepat mengikuti garis tengah akar yang melengkung halus.
    if (segProgress >= 0.98f) {
        val upCycle = 1f - YggdrasilTreeMotion.leyLinePulsePosition(leyFlow, connectorIndex + 17)
        val sx = sampleScratchCoord(scratch.px, count, upCycle)
        val sy = sampleScratchCoord(scratch.py, count, upCycle)
        val sparkColor = if (connector.isTrunkConnector) palette.sapGlow else veinColor
        drawDiamondPath(sx, sy, 5.2f, sparkColor, path, alpha = 0.34f)
        drawDiamondPath(sx, sy, 3.0f, GrowtopiaOutline, path, alpha = 0.80f)
        drawDiamondPath(sx, sy, 2.2f, GrowtopiaBubbleWhite, path, alpha = 0.96f)
    }
}

private fun DrawScope.drawUndergroundRootEdge(
    layout: YggdrasilLayout,
    edge: YggdrasilPlacedEdge,
    edgeIndex: Int,
    growProgress: Float,
    leyFlow: Float,
    surfaceY: Float,
    maxY: Float,
    palette: YggdrasilRootPalette,
    path: Path,
    scratch: RootRibbonScratch
) {
    val startDepth = YggdrasilTreeMotion.depthFractionFromSurface(edge.fromY, surfaceY, maxY)
    val endDepth = YggdrasilTreeMotion.depthFractionFromSurface(edge.toY, surfaceY, maxY)
    val edgeProgress = YggdrasilTreeMotion.segmentGrowProgress(growProgress, startDepth, endDepth)
    if (edgeProgress <= 0.01f) return

    val x0 = edge.fromX
    val y0 = edge.fromY
    val x1 = edge.toX
    val y1 = edge.toY
    val isSameLane = edge.fromLane == edge.toLane
    val spanDist = hypot(x1 - x0, y1 - y0).coerceAtLeast(10f)
    val steps = if (isSameLane) {
        (abs(y1 - y0) / 9f).roundToInt().coerceIn(10, 140)
    } else {
        (spanDist / 9f).roundToInt().coerceIn(14, 72)
    }
    val count = steps + 1

    val startHalfW = if (edge.isTrunkEdge) {
        YggdrasilTreeMotion.rootRadiusAtDepth(11.0f, 6.4f, startDepth)
    } else if (edge.isMergeEdge) {
        4.4f
    } else {
        YggdrasilTreeMotion.rootRadiusAtDepth(6.0f, 4.0f, startDepth)
    }
    val endHalfW = if (edge.isTrunkEdge) {
        YggdrasilTreeMotion.rootRadiusAtDepth(11.0f, 6.0f, endDepth)
    } else if (edge.isMergeEdge) {
        3.8f
    } else {
        YggdrasilTreeMotion.rootRadiusAtDepth(6.0f, 3.6f, endDepth)
    }

    val seedPhase = edgeIndex * 0.93f
    for (i in 0 until count) {
        val rawT = i.toFloat() / steps.toFloat()
        val u = rawT * edgeProgress
        val by = YggdrasilTreeMotion.lerpFloat(y0, y1, u)
        val bx = if (isSameLane) {
            YggdrasilLayoutEngine.rootCorridorX(
                centerX = layout.centerX,
                y = by,
                surfaceY = surfaceY,
                lane = edge.fromLane,
                laneSpacing = layout.laneSpacing
            )
        } else {
            YggdrasilTreeMotion.crossLaneOrganicX(x0, x1, u, seedPhase)
        }
        scratch.px[i] = bx
        scratch.py[i] = by
        scratch.hw[i] = YggdrasilTreeMotion.lerpFloat(startHalfW, endHalfW, u) *
            YggdrasilTreeMotion.rootBurlRadiusMultiplier(by, seedPhase)
    }

    val branchLane = if (edge.fromLane != 0) edge.fromLane else edge.toLane
    val veinColor = when {
        edge.isTrunkEdge -> palette.sapCore
        edge.isMergeEdge -> palette.sapGlow
        else -> BranchLimbColors[abs(branchLane) % BranchLimbColors.size]
    }

    drawPopulatedWoodyRootRibbon(
        path = path,
        scratch = scratch,
        count = count,
        isMainTaproot = edge.isTrunkEdge,
        veinColor = veinColor,
        startHalfW = startHalfW,
        palette = palette
    )

    // Akar serabut melengkung & bercabang menempel persis pada tubuh akar yang berkelok.
    if (edgeProgress > 0.55f && !edge.isMergeEdge && edgeIndex % 2 == 0) {
        val tendrilAlpha = ((edgeProgress - 0.55f) / 0.45f).coerceIn(0f, 1f) * 0.88f
        val dir = if ((edgeIndex / 2) % 2 == 0) -1f else 1f
        val midIdx = ((count - 1) * 0.5f).roundToInt().coerceIn(1, count - 1)
        drawCurvedForkedRootlet(
            path = path,
            x0 = scratch.px[midIdx],
            y0 = scratch.py[midIdx],
            dirX = dir,
            length = if (edge.isTrunkEdge) 26f else 22f,
            dropY = 18f,
            baseHalfW = if (edge.isTrunkEdge) 2.3f else 1.9f,
            curveSign = if ((edgeIndex + 1) % 2 == 0) 1f else -1f,
            alpha = tendrilAlpha,
            palette = palette
        )
    }

    // Pulsa energi berlian mengalir naik tepat di dalam urat akar yang melengkung.
    if (edgeProgress >= 0.98f) {
        val upCycle = 1f - YggdrasilTreeMotion.leyLinePulsePosition(leyFlow, edgeIndex)
        val sx = sampleScratchCoord(scratch.px, count, upCycle)
        val sy = sampleScratchCoord(scratch.py, count, upCycle)
        val pulseCol = if (edge.isTrunkEdge) palette.sapGlow else veinColor
        drawDiamondPath(sx, sy, 4.6f, pulseCol, path, alpha = 0.30f)
        drawDiamondPath(sx, sy, 2.7f, GrowtopiaOutline, path, alpha = 0.76f)
        drawDiamondPath(sx, sy, 1.9f, GrowtopiaBubbleWhite, path, alpha = 0.92f)
    }
}

private fun DrawScope.drawDeepAnchorRootTips(
    layout: YggdrasilLayout,
    growProgress: Float,
    surfaceY: Float,
    maxY: Float,
    palette: YggdrasilRootPalette,
    path: Path,
    scratch: RootRibbonScratch
) {
    for (idx in layout.nodes.indices) {
        val node = layout.nodes[idx]
        if (!node.isRoot) continue
        val depth = YggdrasilTreeMotion.depthFractionFromSurface(node.y, surfaceY, maxY)
        val reveal = YggdrasilTreeMotion.nodeRevealProgress(growProgress, depth)
        if (reveal <= 0.05f) continue

        val x = node.x
        val y = node.y
        val tipDepth = if (node.isTrunk) 78f else 56f
        val startW = if (node.isTrunk) 6.6f else 4.4f
        val veinColor = if (node.isTrunk) palette.sapCore else BranchLimbColors[abs(node.lane) % BranchLimbColors.size]
        val sideDir = if (node.lane < 0) -1f else if (node.lane > 0) 1f else if (idx % 2 == 0) -1f else 1f

        val steps = 14
        val count = steps + 1
        val endY = y + tipDepth
        val c1x = x + sideDir * 14f
        val c1y = y + tipDepth * 0.34f
        val c2x = x - sideDir * 12f
        val c2y = y + tipDepth * 0.72f
        val endX = x + sideDir * 18f

        for (i in 0 until count) {
            val rawT = i.toFloat() / steps.toFloat()
            val u = rawT * reveal
            val bx = YggdrasilTreeMotion.cubicBezier(x, c1x, c2x, endX, u)
            val by = YggdrasilTreeMotion.cubicBezier(y, c1y, c2y, endY, u)
            scratch.px[i] = bx
            scratch.py[i] = by
            scratch.hw[i] = YggdrasilTreeMotion.lerpFloat(startW, 1.0f, u) *
                YggdrasilTreeMotion.rootBurlRadiusMultiplier(by, idx * 0.8f)
        }

        drawPopulatedWoodyRootRibbon(
            path = path,
            scratch = scratch,
            count = count,
            isMainTaproot = node.isTrunk,
            veinColor = veinColor,
            startHalfW = startW,
            palette = palette
        )

        // Jaring akar sekunder bercabang yang menyebar ke batuan dasar terdalam.
        if (reveal > 0.38f) {
            val subAlpha = ((reveal - 0.38f) / 0.62f).coerceIn(0f, 1f) * 0.92f
            drawCurvedForkedRootlet(
                path = path,
                x0 = x,
                y0 = y + 6f,
                dirX = -1f,
                length = if (node.isTrunk) 38f else 26f,
                dropY = if (node.isTrunk) 36f else 26f,
                baseHalfW = if (node.isTrunk) 2.8f else 2.2f,
                curveSign = 1f,
                alpha = subAlpha,
                palette = palette
            )
            drawCurvedForkedRootlet(
                path = path,
                x0 = x,
                y0 = y + 10f,
                dirX = 1f,
                length = if (node.isTrunk) 40f else 28f,
                dropY = if (node.isTrunk) 38f else 28f,
                baseHalfW = if (node.isTrunk) 2.8f else 2.2f,
                curveSign = -1f,
                alpha = subAlpha,
                palette = palette
            )
            if (node.isTrunk) {
                drawCurvedForkedRootlet(
                    path = path,
                    x0 = scratch.px[7],
                    y0 = scratch.py[7],
                    dirX = -sideDir,
                    length = 30f,
                    dropY = 26f,
                    baseHalfW = 2.2f,
                    curveSign = 1f,
                    alpha = subAlpha * 0.92f,
                    palette = palette
                )
            }
        }
    }
}

private fun computeRibbonNormals(
    scratch: RootRibbonScratch,
    count: Int
) {
    for (i in 0 until count) {
        val prev = (i - 1).coerceAtLeast(0)
        val next = (i + 1).coerceAtMost(count - 1)
        val tx = scratch.px[next] - scratch.px[prev]
        val ty = scratch.py[next] - scratch.py[prev]
        val len = hypot(tx, ty)
        if (len < 0.01f) {
            scratch.nx[i] = 1f
            scratch.ny[i] = 0f
        } else {
            // Normal kanan saat arah ke bawah (0, +1): nx = +1, ny = 0; kiri = -nx.
            scratch.nx[i] = ty / len
            scratch.ny[i] = -tx / len
        }
    }
}

private fun DrawScope.drawPopulatedWoodyRootRibbon(
    path: Path,
    scratch: RootRibbonScratch,
    count: Int,
    isMainTaproot: Boolean,
    veinColor: Color,
    startHalfW: Float,
    palette: YggdrasilRootPalette = SummerRootPalette
) {
    if (count < 2) return
    computeRibbonNormals(scratch, count)

    // 1. Bayangan ambien tanah di sekitar akar agar akar tampak tertanam di dalam tanah.
    buildRibbonBandPath(path, scratch, count, -1f, 1f, -4.2f, 4.2f)
    drawPath(path, SoilBedrock, alpha = 0.34f)

    // 2. Outline gelap #120D18
    buildRibbonBandPath(path, scratch, count, -1f, 1f, -1.7f, 1.7f)
    drawPath(path, GrowtopiaOutline)

    // 3. Badan kayu akar dasar
    buildRibbonBandPath(path, scratch, count, -1f, 1f, 0f, 0f)
    drawPath(path, if (isMainTaproot) palette.barkMid else palette.barkShadow)

    // 4. Faset sorotan kulit kayu kiri-atas (225 deg)
    buildRibbonBandPath(path, scratch, count, -0.92f, -0.24f, 0f, 0f)
    drawPath(path, if (isMainTaproot) palette.barkHighlight else palette.barkMid)

    // 5. Bayangan dalam sisi kanan akar
    buildRibbonBandPath(path, scratch, count, 0.28f, 1f, 0f, 0f)
    drawPath(path, if (isMainTaproot) palette.barkShadow else palette.barkCrevice)

    // 6. Alur urat celah kulit kayu yang berpilin alami.
    if (startHalfW >= 5.5f) {
        buildRibbonBandPath(path, scratch, count, -0.32f, -0.16f, 0f, 0f)
        drawPath(path, palette.barkCrevice, alpha = 0.56f)
    }

    // 7. Urat sap energi ley-line berlapis bercahaya (bloom lembut + inti terang, bukan garis kotak datar).
    buildRibbonBandPath(path, scratch, count, -0.28f, 0.28f, 0f, 0f)
    drawPath(path, veinColor, alpha = 0.22f)

    val coreSpan = if (isMainTaproot) 0.13f else 0.12f
    buildRibbonBandPath(path, scratch, count, -coreSpan, coreSpan, 0f, 0f)
    drawPath(path, veinColor, alpha = if (isMainTaproot) 0.72f else 0.78f)

    buildRibbonBandPath(path, scratch, count, -0.045f, 0.045f, 0f, 0f)
    drawPath(path, GrowtopiaBubbleWhite, alpha = if (isMainTaproot) 0.44f else 0.34f)
}

private fun sampleScratchCoord(
    arr: FloatArray,
    count: Int,
    fraction: Float
): Float {
    if (count <= 1) return arr[0]
    val scaled = fraction.coerceIn(0f, 1f) * (count - 1)
    val lo = floor(scaled).toInt().coerceIn(0, count - 1)
    val hi = (lo + 1).coerceAtMost(count - 1)
    return YggdrasilTreeMotion.lerpFloat(arr[lo], arr[hi], scaled - lo)
}

private fun buildRibbonBandPath(
    path: Path,
    scratch: RootRibbonScratch,
    count: Int,
    leftFactor: Float,
    rightFactor: Float,
    leftPad: Float,
    rightPad: Float
) {
    path.rewind()
    val startLeftOff = scratch.hw[0] * leftFactor + leftPad
    path.moveTo(scratch.px[0] + scratch.nx[0] * startLeftOff, scratch.py[0] + scratch.ny[0] * startLeftOff)
    for (i in 1 until count - 1) {
        val off = scratch.hw[i] * leftFactor + leftPad
        val cx = scratch.px[i] + scratch.nx[i] * off
        val cy = scratch.py[i] + scratch.ny[i] * off
        val nOff = scratch.hw[i + 1] * leftFactor + leftPad
        val nx = scratch.px[i + 1] + scratch.nx[i + 1] * nOff
        val ny = scratch.py[i + 1] + scratch.ny[i + 1] * nOff
        path.quadraticTo(cx, cy, (cx + nx) * 0.5f, (cy + ny) * 0.5f)
    }
    val endLeftOff = scratch.hw[count - 1] * leftFactor + leftPad
    path.lineTo(
        scratch.px[count - 1] + scratch.nx[count - 1] * endLeftOff,
        scratch.py[count - 1] + scratch.ny[count - 1] * endLeftOff
    )

    val endRightOff = scratch.hw[count - 1] * rightFactor + rightPad
    path.lineTo(
        scratch.px[count - 1] + scratch.nx[count - 1] * endRightOff,
        scratch.py[count - 1] + scratch.ny[count - 1] * endRightOff
    )
    for (i in count - 2 downTo 1) {
        val off = scratch.hw[i] * rightFactor + rightPad
        val cx = scratch.px[i] + scratch.nx[i] * off
        val cy = scratch.py[i] + scratch.ny[i] * off
        val pOff = scratch.hw[i - 1] * rightFactor + rightPad
        val px = scratch.px[i - 1] + scratch.nx[i - 1] * pOff
        val py = scratch.py[i - 1] + scratch.ny[i - 1] * pOff
        path.quadraticTo(cx, cy, (cx + px) * 0.5f, (cy + py) * 0.5f)
    }
    val startRightOff = scratch.hw[0] * rightFactor + rightPad
    path.lineTo(scratch.px[0] + scratch.nx[0] * startRightOff, scratch.py[0] + scratch.ny[0] * startRightOff)
    path.close()
}

private fun DrawScope.drawCurvedForkedRootlet(
    path: Path,
    x0: Float,
    y0: Float,
    dirX: Float,
    length: Float,
    dropY: Float,
    baseHalfW: Float,
    curveSign: Float,
    alpha: Float,
    palette: YggdrasilRootPalette = SummerRootPalette
) {
    val c1x = x0 + dirX * length * 0.38f
    val c1y = y0 + dropY * 0.14f - curveSign * 6.5f
    val c2x = x0 + dirX * length * 0.76f
    val c2y = y0 + dropY * 0.72f + curveSign * 7.0f
    val p3x = x0 + dirX * length
    val p3y = y0 + dropY

    drawSmoothRootletSpline(
        path = path,
        x0 = x0,
        y0 = y0,
        c1x = c1x,
        c1y = c1y,
        c2x = c2x,
        c2y = c2y,
        x1 = p3x,
        y1 = p3y,
        baseHalfW = baseHalfW,
        alpha = alpha,
        palette = palette
    )

    // Anak cabang serabut halus melengkung dari tengah lengkungan utama.
    val forkX = YggdrasilTreeMotion.cubicBezier(x0, c1x, c2x, p3x, 0.46f)
    val forkY = YggdrasilTreeMotion.cubicBezier(y0, c1y, c2y, p3y, 0.46f)
    val forkEndX = forkX + dirX * length * 0.44f
    val forkEndY = forkY + dropY * 0.56f + curveSign * 5f
    drawSmoothRootletSpline(
        path = path,
        x0 = forkX,
        y0 = forkY,
        c1x = forkX + dirX * length * 0.16f,
        c1y = forkY + dropY * 0.10f,
        c2x = forkX + dirX * length * 0.30f,
        c2y = forkY + dropY * 0.42f + curveSign * 4f,
        x1 = forkEndX,
        y1 = forkEndY,
        baseHalfW = baseHalfW * 0.62f,
        alpha = alpha * 0.92f,
        palette = palette
    )
}

private fun DrawScope.drawSmoothRootletSpline(
    path: Path,
    x0: Float,
    y0: Float,
    c1x: Float,
    c1y: Float,
    c2x: Float,
    c2y: Float,
    x1: Float,
    y1: Float,
    baseHalfW: Float,
    alpha: Float,
    palette: YggdrasilRootPalette = SummerRootPalette
) {
    val segs = 8
    val dx = x1 - x0
    val dy = y1 - y0
    val len = hypot(dx, dy).coerceAtLeast(1f)
    val nx = dy / len
    val ny = -dx / len
    val outPad = 1.15f

    // Outline gelap halus sepanjang kurva Bezier
    path.rewind()
    for (i in 0..segs) {
        val u = i.toFloat() / segs.toFloat()
        val px = YggdrasilTreeMotion.cubicBezier(x0, c1x, c2x, x1, u)
        val py = YggdrasilTreeMotion.cubicBezier(y0, c1y, c2y, y1, u)
        val hw = baseHalfW * (1f - u) + if (i == segs) 0f else outPad
        val vx = px - nx * hw
        val vy = py - ny * hw
        if (i == 0) path.moveTo(vx, vy) else path.lineTo(vx, vy)
    }
    for (i in segs - 1 downTo 0) {
        val u = i.toFloat() / segs.toFloat()
        val px = YggdrasilTreeMotion.cubicBezier(x0, c1x, c2x, x1, u)
        val py = YggdrasilTreeMotion.cubicBezier(y0, c1y, c2y, y1, u)
        val hw = baseHalfW * (1f - u) + outPad
        path.lineTo(px + nx * hw, py + ny * hw)
    }
    path.close()
    drawPath(path, GrowtopiaOutline, alpha = alpha)

    // Badan kayu serabut
    path.rewind()
    for (i in 0..segs) {
        val u = i.toFloat() / segs.toFloat()
        val px = YggdrasilTreeMotion.cubicBezier(x0, c1x, c2x, x1, u)
        val py = YggdrasilTreeMotion.cubicBezier(y0, c1y, c2y, y1, u)
        val hw = baseHalfW * (1f - u)
        val vx = px - nx * hw
        val vy = py - ny * hw
        if (i == 0) path.moveTo(vx, vy) else path.lineTo(vx, vy)
    }
    for (i in segs - 1 downTo 0) {
        val u = i.toFloat() / segs.toFloat()
        val px = YggdrasilTreeMotion.cubicBezier(x0, c1x, c2x, x1, u)
        val py = YggdrasilTreeMotion.cubicBezier(y0, c1y, c2y, y1, u)
        val hw = baseHalfW * (1f - u)
        path.lineTo(px + nx * hw, py + ny * hw)
    }
    path.close()
    drawPath(path, palette.barkShadow, alpha = alpha)

    // Sorotan tepi atas tipis (225 deg)
    path.rewind()
    for (i in 0..segs) {
        val u = i.toFloat() / segs.toFloat()
        val px = YggdrasilTreeMotion.cubicBezier(x0, c1x, c2x, x1, u)
        val py = YggdrasilTreeMotion.cubicBezier(y0, c1y, c2y, y1, u)
        val hw = baseHalfW * (1f - u)
        val vx = px - nx * hw
        val vy = py - ny * hw
        if (i == 0) path.moveTo(vx, vy) else path.lineTo(vx, vy)
    }
    for (i in segs - 1 downTo 0) {
        val u = i.toFloat() / segs.toFloat()
        val px = YggdrasilTreeMotion.cubicBezier(x0, c1x, c2x, x1, u)
        val py = YggdrasilTreeMotion.cubicBezier(y0, c1y, c2y, y1, u)
        path.lineTo(px, py)
    }
    path.close()
    drawPath(path, palette.barkMid, alpha = alpha * 0.85f)
}

private fun DrawScope.drawFacetedCommitNode(
    node: YggdrasilPlacedNode,
    isSelected: Boolean,
    nodeReveal: Float,
    pulse: Float,
    palette: YggdrasilRootPalette,
    path: Path
) {
    if (nodeReveal <= 0.01f) return
    val cx = snap2(node.x)
    val cy = snap2(node.y)
    val baseRadius = when {
        node.isHead -> 13f
        node.isBranchTip -> 10.5f
        node.isTrunk -> 8.5f
        else -> 7.5f
    }
    val radius = baseRadius * (0.35f + 0.65f * nodeReveal)

    // Bonggol kayu akar alami (*root knot collar*) yang memeluk simpul permata commit.
    val knotRx = radius + 4.4f
    val knotRy = radius + 2.6f
    path.rewind()
    path.moveTo(cx - knotRx, cy)
    path.lineTo(cx - knotRx * 0.56f, cy - knotRy)
    path.lineTo(cx + knotRx * 0.56f, cy - knotRy)
    path.lineTo(cx + knotRx, cy)
    path.lineTo(cx + knotRx * 0.56f, cy + knotRy)
    path.lineTo(cx - knotRx * 0.56f, cy + knotRy)
    path.close()
    drawPath(path, GrowtopiaOutline, alpha = nodeReveal)

    path.rewind()
    path.moveTo(cx - knotRx + 1.5f, cy)
    path.lineTo(cx - knotRx * 0.52f, cy - knotRy + 1.5f)
    path.lineTo(cx + knotRx * 0.52f, cy - knotRy + 1.5f)
    path.lineTo(cx + knotRx - 1.5f, cy)
    path.lineTo(cx + knotRx * 0.52f, cy + knotRy - 1.5f)
    path.lineTo(cx - knotRx * 0.52f, cy + knotRy - 1.5f)
    path.close()
    drawPath(path, palette.barkShadow, alpha = nodeReveal)

    fillTriangle(
        path,
        cx - knotRx + 1.5f,
        cy,
        cx - knotRx * 0.52f,
        cy - knotRy + 1.5f,
        cx + knotRx * 0.40f,
        cy - knotRy + 1.5f,
        palette.barkMid,
        alpha = nodeReveal * 0.88f
    )

    val primaryColor = when {
        node.isHead -> palette.sapCore
        node.isBranchTip -> GrowtopiaGoldBorder
        node.isTrunk -> palette.barkHighlight
        else -> BranchLimbColors[abs(node.lane) % BranchLimbColors.size]
    }
    val highlightColor = when {
        node.isHead -> GrowtopiaBubbleWhite
        node.isBranchTip -> GrowtopiaGoldTrim
        else -> palette.sapGlow
    }

    if (node.isHead) {
        val outerPulseR = radius + 4.5f + pulse * 5f
        val outerAlpha = (0.52f - pulse * 0.28f) * nodeReveal
        drawDiamondPath(cx, cy, outerPulseR, palette.sapCore, path, alpha = outerAlpha)
        drawDiamondPath(
            cx = cx,
            cy = cy,
            r = radius + 3.5f,
            color = palette.sapGlow,
            path = path,
            alpha = (0.34f + 0.30f * pulse) * nodeReveal
        )
    }

    if (isSelected) {
        drawDiamondPath(
            cx = cx,
            cy = cy,
            r = radius + 4.5f + pulse * 2.5f,
            color = GrowtopiaGoldTrim,
            path = path,
            alpha = (0.78f + 0.22f * pulse) * nodeReveal
        )
    }
    drawDiamondPath(cx, cy, radius + 2f, GrowtopiaOutline, path, alpha = nodeReveal)
    drawDiamondPath(cx, cy, radius, primaryColor, path, alpha = nodeReveal)

    // Faset sorotan kiri-atas ala shading 225 derajat N64 low-poly.
    val facetAlpha = if (node.isBranchTip) {
        (0.72f + 0.24f * pulse) * nodeReveal
    } else {
        0.86f * nodeReveal
    }
    path.rewind()
    path.moveTo(cx, cy - radius + 1f)
    path.lineTo(cx - radius + 1f, cy)
    path.lineTo(cx, cy)
    path.close()
    drawPath(path, highlightColor, alpha = facetAlpha)

    if (node.isHead) {
        drawDiamondPath(
            cx = cx,
            cy = cy,
            r = 4f * (0.4f + 0.6f * nodeReveal),
            color = GrowtopiaGoldTrim,
            path = path,
            alpha = nodeReveal
        )
    }
}

private fun DrawScope.drawDiamondPath(
    cx: Float,
    cy: Float,
    r: Float,
    color: Color,
    path: Path,
    alpha: Float = 1f
) {
    path.rewind()
    path.moveTo(cx, cy - r)
    path.lineTo(cx + r, cy)
    path.lineTo(cx, cy + r)
    path.lineTo(cx - r, cy)
    path.close()
    drawPath(path, color, alpha = alpha)
}

private fun DrawScope.fillTriangle(
    path: Path,
    x0: Float,
    y0: Float,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    color: Color,
    alpha: Float = 1f
) {
    path.rewind()
    path.moveTo(x0, y0)
    path.lineTo(x1, y1)
    path.lineTo(x2, y2)
    path.close()
    drawPath(path, color, alpha = alpha)
}

private fun DrawScope.fillQuad(
    path: Path,
    x0: Float,
    y0: Float,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    x3: Float,
    y3: Float,
    color: Color,
    alpha: Float = 1f
) {
    path.rewind()
    path.moveTo(x0, y0)
    path.lineTo(x1, y1)
    path.lineTo(x2, y2)
    path.lineTo(x3, y3)
    path.close()
    drawPath(path, color, alpha = alpha)
}

private fun DrawScope.drawNodeLabels(
    node: YggdrasilPlacedNode,
    branchTagLayout: TextLayoutResult?,
    hashLayout: TextLayoutResult?,
    nodeReveal: Float
) {
    val labelAlpha = ((nodeReveal - 0.30f) / 0.70f).coerceIn(0f, 1f)
    if (labelAlpha <= 0.02f) return
    val cx = snap2(node.x)
    val cy = snap2(node.y)
    val placeOnLeft = node.lane < 0

    if (branchTagLayout != null) {
        val tagW = branchTagLayout.size.width.toFloat() + 10f
        val tagH = branchTagLayout.size.height.toFloat() + 6f
        val boxX = if (placeOnLeft) {
            snap2(cx - 20f - tagW)
        } else {
            snap2(cx + 20f)
        }
        val boxY = snap2(cy - tagH * 0.5f)
        val borderCol = if (node.isHead) LeyLineCyan else GrowtopiaGoldBorder
        val fillCol = if (node.isHead) GrowtopiaTealDark else GrowtopiaSlotBg
        val textCol = if (node.isHead) GrowtopiaGoldTrim else GrowtopiaBubbleWhite

        drawRect(GrowtopiaOutline, Offset(boxX - 2f, boxY - 2f), Size(tagW + 4f, tagH + 4f), alpha = labelAlpha)
        drawRect(borderCol, Offset(boxX, boxY), Size(tagW, tagH), alpha = labelAlpha)
        drawRect(fillCol, Offset(boxX + 1.5f, boxY + 1.5f), Size(tagW - 3f, tagH - 3f), alpha = labelAlpha)
        drawText(
            textLayoutResult = branchTagLayout,
            color = textCol.copy(alpha = labelAlpha),
            topLeft = Offset(boxX + 5f, boxY + 3f)
        )
    } else if (hashLayout != null) {
        val hashW = hashLayout.size.width.toFloat() + 6f
        val hashH = hashLayout.size.height.toFloat() + 4f
        val hx = if (placeOnLeft) snap2(cx - 16f - hashW) else snap2(cx + 16f)
        val hy = snap2(cy - hashH * 0.5f)
        drawRect(GrowtopiaOutline, Offset(hx, hy), Size(hashW, hashH), alpha = 0.85f * labelAlpha)
        drawText(
            textLayoutResult = hashLayout,
            color = RoxTextSecondary.copy(alpha = labelAlpha),
            topLeft = Offset(hx + 3f, hy + 2f)
        )
    }
}

private fun clampPan(
    offset: Offset,
    zoom: Float,
    layout: YggdrasilLayout,
    viewport: IntSize
): Offset {
    if (viewport.width <= 0 || viewport.height <= 0) return offset
    val scaledW = layout.canvasWidth * zoom
    val scaledH = layout.canvasHeight * zoom
    val marginX = viewport.width * 0.45f
    val marginY = viewport.height * 0.35f
    val minX = (viewport.width - scaledW - marginX).coerceAtMost(marginX)
    val maxX = marginX.coerceAtLeast(viewport.width - scaledW)
    val minY = (viewport.height - scaledH - marginY).coerceAtMost(marginY)
    val maxY = marginY
    return Offset(
        x = offset.x.coerceIn(minX, maxX),
        y = offset.y.coerceIn(minY, maxY)
    )
}

private fun snap2(v: Float): Float = (v * 0.5f).roundToInt() * 2f

private const val MIN_ZOOM = 0.45f
private const val MAX_ZOOM = 3.8f
