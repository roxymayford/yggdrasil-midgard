package com.roxymayford.roxterm.ui.sandbox

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.domain.model.PaletteVariant
import com.roxymayford.roxterm.ui.theme.RoxAccentCrimson
import com.roxymayford.roxterm.ui.theme.RoxBgVoid
import com.roxymayford.roxterm.ui.theme.RoxBorderSubtle
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxStatusWorking
import com.roxymayford.roxterm.ui.theme.RoxSurface
import com.roxymayford.roxterm.ui.theme.RoxSurfaceElevated
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.render.CharacterRenderer
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasLoader
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

private const val SANDBOX_TAG = "SpriteSandboxScreen"
private val SANDBOX_CHARACTER_IDS = listOf(
    "devil",
    "sloth_bot",
    "greed_bot",
    "commander_bot",
    "gluttony_bot",
    "wrath_bot",
    "envy_bot",
    "lust_bot",
    "pride_bot",
    "butler_npc",
    "erebus_npc"
)

/**
 * Layar uji animasi sprite atlas (`devil`, `sloth_bot`, `greed_bot`, `commander_bot`,
 * `gluttony_bot`, `wrath_bot`, `envy_bot`, `lust_bot`, `pride_bot`, `butler_npc`, `erebus_npc`)
 * dengan pratinjau seluruh klip animasi, *horizontal flip*, varian palet untuk Bot,
 * serta verifikasi jangkar & hitbox `20 × 32 px` menggunakan `FilterQuality.None`.
 */
@Composable
fun SpriteSandboxScreen(
    modifier: Modifier = Modifier,
    atlasLoader: SpriteAtlasLoader = remember { SpriteAtlasLoader() },
    dispatchers: AppDispatchers = DefaultAppDispatchers,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val effectiveLoader = remember(atlasLoader, dispatchers) { atlasLoader }

    var selectedCharacterId by remember { mutableStateOf("devil") }
    var selectedAnimation by remember { mutableStateOf("idle") }
    var selectedVariant by remember { mutableStateOf(PaletteVariant.DEFAULT) }
    var facingRight by remember { mutableStateOf(true) }
    var showDebugOverlay by remember { mutableStateOf(true) }
    var loadedAtlas by remember { mutableStateOf<LoadedCharacterAtlas?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var isLifecycleStarted by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) isLifecycleStarted = true
            if (event == Lifecycle.Event.ON_STOP) isLifecycleStarted = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(selectedCharacterId, effectiveLoader) {
        loadError = null
        try {
            val loaded = effectiveLoader.loadCharacter(context, selectedCharacterId)
            loadedAtlas = loaded
            if (!loaded.atlas.animations.containsKey(selectedAnimation)) {
                selectedAnimation = loaded.atlas.animations.keys.firstOrNull() ?: "idle"
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(SANDBOX_TAG, "Gagal memuat atlas $selectedCharacterId: ${ex.message}", ex)
            loadError = "Gagal memuat atlas $selectedCharacterId: ${ex.message}"
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = RoxBgVoid
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SandboxHeader(onBack = onBack)

            CharacterSelectorRow(
                selectedCharacterId = selectedCharacterId,
                onSelect = {
                    selectedCharacterId = it
                    if (it == "devil") {
                        selectedVariant = PaletteVariant.DEFAULT
                    }
                }
            )

            val atlas = loadedAtlas
            val errorMsg = loadError
            if (errorMsg != null) {
                Surface(
                    color = RoxSurface,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, RoxStatusError)
                ) {
                    Text(
                        text = errorMsg,
                        color = RoxStatusError,
                        modifier = Modifier.padding(12.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }
            } else if (atlas != null) {
                val animationNames = remember(atlas) { atlas.atlas.animations.keys.toList() }
                AnimationSelectorRow(
                    animationNames = animationNames,
                    selectedAnimation = selectedAnimation,
                    onSelect = { selectedAnimation = it }
                )

                val allowVariants = selectedCharacterId != "devil"
                val effectiveVariant = if (allowVariants) selectedVariant else PaletteVariant.DEFAULT

                PaletteAndFlipControls(
                    allowVariants = allowVariants,
                    selectedVariant = effectiveVariant,
                    onSelectVariant = { selectedVariant = it },
                    facingRight = facingRight,
                    onToggleFacing = { facingRight = !facingRight },
                    showDebugOverlay = showDebugOverlay,
                    onToggleDebugOverlay = { showDebugOverlay = !showDebugOverlay },
                    frameWidth = atlas.atlas.frameWidth,
                    frameHeight = atlas.atlas.frameHeight
                )

                SandboxAtlasStage(
                    loaded = atlas,
                    characterId = selectedCharacterId,
                    animationName = selectedAnimation,
                    paletteVariant = effectiveVariant,
                    facingRight = facingRight,
                    showDebugOverlay = showDebugOverlay,
                    isLifecycleStarted = isLifecycleStarted
                )

                SandboxAtlasMetaCard(
                    loaded = atlas,
                    selectedAnimation = selectedAnimation
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .background(RoxSurface, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Memuat atlas sprite $selectedCharacterId...",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
private fun SandboxHeader(onBack: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text(
                text = "SPRITE SANDBOX // ATLAS QA",
                color = RoxTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            Text(
                text = "SpriteSheet Atlas • FilterQuality.None",
                color = RoxTextSecondary,
                fontSize = 11.sp
            )
        }
        if (onBack != null) {
            Button(
                onClick = onBack,
                colors = ButtonDefaults.buttonColors(containerColor = RoxSurfaceElevated)
            ) {
                Text("Kembali", color = RoxTextPrimary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun CharacterSelectorRow(
    selectedCharacterId: String,
    onSelect: (String) -> Unit
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SANDBOX_CHARACTER_IDS.forEach { charId ->
            val selected = charId == selectedCharacterId
            FilterChip(
                selected = selected,
                onClick = { onSelect(charId) },
                label = {
                    Text(
                        text = charId.uppercase(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = RoxSurface,
                    labelColor = RoxTextSecondary,
                    selectedContainerColor = RoxAccentCrimson,
                    selectedLabelColor = RoxTextPrimary
                )
            )
        }
    }
}

@Composable
private fun AnimationSelectorRow(
    animationNames: List<String>,
    selectedAnimation: String,
    onSelect: (String) -> Unit
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        animationNames.forEach { anim ->
            val selected = anim == selectedAnimation
            FilterChip(
                selected = selected,
                onClick = { onSelect(anim) },
                label = {
                    Text(
                        text = anim.uppercase(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = RoxSurface,
                    labelColor = RoxTextSecondary,
                    selectedContainerColor = RoxStatusWorking.copy(alpha = 0.25f),
                    selectedLabelColor = RoxTextPrimary
                )
            )
        }
    }
}

@Composable
private fun PaletteAndFlipControls(
    allowVariants: Boolean,
    selectedVariant: PaletteVariant,
    onSelectVariant: (PaletteVariant) -> Unit,
    facingRight: Boolean,
    onToggleFacing: () -> Unit,
    showDebugOverlay: Boolean,
    onToggleDebugOverlay: () -> Unit,
    frameWidth: Int = 128,
    frameHeight: Int = 128
) {
    Surface(
        color = RoxSurface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RoxBorderSubtle)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (allowVariants) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PaletteVariant.entries.forEach { variant ->
                        FilterChip(
                            selected = variant == selectedVariant,
                            onClick = { onSelectVariant(variant) },
                            label = {
                                Text(
                                    text = variant.name,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = RoxSurfaceElevated,
                                labelColor = RoxTextSecondary,
                                selectedContainerColor = RoxStatusApproval.copy(alpha = 0.24f),
                                selectedLabelColor = RoxTextPrimary
                            )
                        )
                    }
                }
            } else {
                Text(
                    text = "DESAIN PLAYER TUNGGAL (${frameWidth}×${frameHeight} • TANPA VARIAN)",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (facingRight) "Hadap: Kanan" else "Hadap: Kiri (FlipX)",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    Switch(checked = !facingRight, onCheckedChange = { onToggleFacing() })
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Anchor & Hitbox",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    Switch(checked = showDebugOverlay, onCheckedChange = { onToggleDebugOverlay() })
                }
            }
        }
    }
}

@Composable
private fun SandboxAtlasStage(
    loaded: LoadedCharacterAtlas,
    characterId: String,
    animationName: String,
    paletteVariant: PaletteVariant,
    facingRight: Boolean,
    showDebugOverlay: Boolean,
    isLifecycleStarted: Boolean
) {
    val elapsedMsState = remember(characterId, animationName) { mutableLongStateOf(0L) }

    LaunchedEffect(characterId, animationName, isLifecycleStarted) {
        if (!isLifecycleStarted) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nowNanos ->
                if (lastNanos == 0L) {
                    lastNanos = nowNanos
                    return@withFrameNanos
                }
                val dtMs = ((nowNanos - lastNanos) / 1_000_000f).coerceIn(1f, 50f)
                lastNanos = nowNanos
                elapsedMsState.longValue = elapsedMsState.longValue + dtMs.roundToInt()
            }
        }
    }

    val skin = when (characterId) {
        "devil" -> CharacterSkin.DEVIL
        "sloth_bot" -> CharacterSkin.ENGINEER
        "greed_bot" -> CharacterSkin.CYBORG
        "gluttony_bot" -> CharacterSkin.GLUTTONY
        "wrath_bot" -> CharacterSkin.WRATH
        "envy_bot" -> CharacterSkin.ENVY
        "lust_bot" -> CharacterSkin.LUST
        "pride_bot" -> CharacterSkin.PRIDE
        "butler_npc", "erebus_npc" -> CharacterSkin.DEVIL
        else -> CharacterSkin.COMMANDER
    }
    val status = when (animationName) {
        "working" -> AgentStatus.WORKING
        "waiting_input" -> AgentStatus.WAITING_APPROVAL
        "error", "alert" -> AgentStatus.ERROR
        "disconnected", "offline" -> AgentStatus.OFFLINE
        else -> AgentStatus.IDLE
    }

    Surface(
        color = Color(0xFF120D18),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (status == AgentStatus.ERROR) RoxStatusError else RoxBorderSubtle
        )
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .padding(8.dp)
        ) {
            val animElapsed = elapsedMsState.longValue
            val atlas = loaded.atlas
            val pixelScale = maxOf(
                1f,
                floor(minOf(size.width / atlas.frameWidth, size.height / atlas.frameHeight))
            )
            val worldWidth = size.width / pixelScale
            val worldHeight = size.height / pixelScale
            val anchorWorldX = worldWidth * 0.5f
            val anchorWorldY = (worldHeight * 0.5f) + (atlas.anchor.y - atlas.frameHeight * 0.5f)

            val floorScreenY = anchorWorldY * pixelScale
            drawLine(
                color = Color(0xFF5E3696),
                start = Offset(0f, floorScreenY),
                end = Offset(size.width, floorScreenY),
                strokeWidth = 2f
            )

            CharacterRenderer.drawCharacter(
                drawScope = this,
                loaded = loaded,
                worldX = anchorWorldX,
                worldY = anchorWorldY,
                cameraOriginX = 0f,
                cameraOriginY = 0f,
                worldScale = pixelScale,
                facingRight = facingRight,
                animName = animationName,
                animElapsedMs = animElapsed,
                status = status,
                skin = skin,
                paletteVariant = paletteVariant,
                isHighlighted = false
            )

            if (showDebugOverlay) {
                val anchorScreenX = anchorWorldX * pixelScale
                val anchorScreenY = anchorWorldY * pixelScale
                val boxW = 20f * pixelScale
                val boxH = 32f * pixelScale
                drawRect(
                    color = Color(0xFF7BF08C),
                    topLeft = Offset(anchorScreenX - boxW * 0.5f, anchorScreenY - boxH),
                    size = Size(boxW, boxH),
                    style = Stroke(width = 2f)
                )
                drawLine(
                    color = Color(0xFFFFC82E),
                    start = Offset(anchorScreenX - 10f, anchorScreenY),
                    end = Offset(anchorScreenX + 10f, anchorScreenY),
                    strokeWidth = 2f
                )
                drawLine(
                    color = Color(0xFFFFC82E),
                    start = Offset(anchorScreenX, anchorScreenY - 10f),
                    end = Offset(anchorScreenX, anchorScreenY + 10f),
                    strokeWidth = 2f
                )
            }
        }
    }
}

@Composable
private fun SandboxAtlasMetaCard(
    loaded: LoadedCharacterAtlas,
    selectedAnimation: String
) {
    val atlas = loaded.atlas
    val activeClip = atlas.animations[selectedAnimation]
    Surface(
        color = RoxSurface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, RoxBorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val icon = loaded.iconBitmap
            if (icon != null) {
                val iconPainter = remember(icon) {
                    BitmapPainter(image = icon, filterQuality = FilterQuality.None)
                }
                Image(
                    painter = iconPainter,
                    contentDescription = "${atlas.id} icon",
                    modifier = Modifier
                        .size(56.dp)
                        .border(1.dp, RoxBorderSubtle, RoundedCornerShape(6.dp))
                        .padding(4.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "${atlas.id} (${atlas.frameWidth}x${atlas.frameHeight}, cols=${atlas.columns})",
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                Text(
                    text = "Anchor: (${atlas.anchor.x}, ${atlas.anchor.y}) • Wearables: ${atlas.wearables.size}",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                if (activeClip != null) {
                    Text(
                        text = "Clip '$selectedAnimation': ${activeClip.frames.size} frame(s), loop=${activeClip.loop}",
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
