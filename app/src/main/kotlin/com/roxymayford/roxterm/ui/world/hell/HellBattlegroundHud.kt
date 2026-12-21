package com.roxymayford.roxterm.ui.world.hell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.world.hud.DrivePixelIcon
import com.roxymayford.roxterm.ui.world.hud.DriveUiIconAtlas
import com.roxymayford.roxterm.ui.world.hud.drawDriveUiIcon
import com.roxymayford.roxterm.ui.world.hud.rememberDriveUiIconAtlas
import com.roxymayford.roxterm.ui.world.render.LoadedHellActorSheet
import com.roxymayford.roxterm.ui.world.render.LoadedHellActorsBundle
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * HUD minimalis ARPG untuk **Hell Battleground** 5-seksi:
 * - **Kiri Atas:** Avatar portrait + nama + badge meta + combo counter + bar HP (dengan overlay Sanctuary Shield) & SP.
 * - **Tengah Atas:** Bar HP Boss di **SEC 4 (Demon Lord)** maupun **SEC 5 (Undead Executioner)**, atau header seksi & hitungan mob.
 * - **Kiri Atas (bawah bar):** Strip pill hitung mundur buff Wizard (`AEGIS`/`REGEN`/`WARD`/`BLESS`) yang tetap tampil walau hero lain aktif.
 * - **Kanan Atas:** Tombol bulat Pause (`||`) + **Quick Switcher 4 Hero** (`KNT` `SHD` / `WIZ` `ADV`, grid 2×2 tepat di bawah Pause).
 * - **Kiri Bawah:** Grup kapsul tombol `<` dan `>` khusus gerak horizontal.
 * - **Kanan Bawah:** Klaster 6 tombol tanpa overlap (`ATK`/`HOLD`, `JUMP`, `DASH`, `SKILL`, `MAGIC`, `ULT`)
 *   dengan celah antar-lingkaran minimal 16 dp dan sapuan cooldown radial; pill `CLIMB` menempel di JUMP.
 */
@Composable
fun HellBattlegroundHudOverlay(
    hud: HellBattleHudSnapshot,
    hellActors: LoadedHellActorsBundle?,
    onMoveLeftChanged: (Boolean) -> Unit,
    onMoveRightChanged: (Boolean) -> Unit,
    onJumpHeldChanged: (Boolean) -> Unit,
    onAttackPressed: () -> Unit,
    onDashPressed: () -> Unit,
    onSkillPressed: () -> Unit,
    onMagicPressed: () -> Unit = {},
    onUltPressed: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onSwapFormPressed: () -> Unit = {},
    onTogglePause: () -> Unit,
    onSelectDifficulty: (HellDifficulty) -> Unit,
    onExitHellToEarth: () -> Unit,
    onAttackHeldChanged: ((Boolean) -> Unit)? = null,
    onEnergySurgePressed: () -> Unit = {},
    onSelectHeroForm: (HellHeroForm) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val form = hud.activeForm
    val accent = form.hudAccent()
    val iconAtlas = rememberDriveUiIconAtlas()
    val isFallenThrone = hud.currentSection == HellSection.SEC_8_FALLEN_THRONE
    val inBossArena =
        hud.currentSection == HellSection.SEC_4_BOSS_SANCTUM ||
            hud.currentSection == HellSection.SEC_5_REAPER_CITADEL ||
            hud.currentSection == HellSection.SEC_7_FROST_CITADEL ||
            isFallenThrone
    val isReaperCitadel = hud.currentSection == HellSection.SEC_5_REAPER_CITADEL
    val isFrostCitadel = hud.currentSection == HellSection.SEC_7_FROST_CITADEL
    val isBossInvulnerable = inBossArena && hud.activeBossAlive && hud.activeBossInvulnerableSec > 0.05f

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        // Skala klaster tempur agar tidak pernah menabrak Pause + Quick Switcher di layar pendek.
        val k = ((maxHeight.value - HELL_TOP_RIGHT_RESERVED_DP) / HellCluster.HEIGHT).coerceIn(0.72f, 1f)
        val bossW = (maxWidth.value - HELL_BOSS_COLUMN_START_DP - HELL_BOSS_COLUMN_END_RESERVED_DP)
            .coerceIn(168f, HELL_BOSS_COLUMN_MAX_DP).dp
        // ── 1. KIRI ATAS: Portrait Medallion + Nama + Pill Meta + Combo + Bar HP (Shield) & SP ──
        Row(
            modifier = Modifier.align(Alignment.TopStart),
            verticalAlignment = Alignment.Top
        ) {
            HeroPortraitBox(
                sheet = hellActors?.get(form.actorId),
                form = form,
                accent = accent
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = form.displayName,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = Color(0xFFFFF8EE)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(0xCC180E26))
                            .border(1.5.dp, accent, RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = form.metaTag,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = accent
                        )
                    }
                    if (hud.heroComboStep > 0) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0xCC2A1A0E))
                                .border(1.dp, Color(0xFFFFD65A), RoundedCornerShape(5.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "${hud.heroComboStep}/3",
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                color = Color(0xFFFFE072)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(5.dp))
                val hpRatio = (hud.heroHp.toFloat() / hud.heroMaxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
                val shieldRatio = if (hud.heroShieldHp > 0) {
                    (hud.heroShieldHp.toFloat() / hud.heroMaxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val hpLabel = if (hud.heroShieldHp > 0) {
                    "HP ${hud.heroHp} +${hud.heroShieldHp} / ${hud.heroMaxHp}"
                } else {
                    "HP ${hud.heroHp} / ${hud.heroMaxHp}"
                }
                FlatGradientBar(
                    ratio = hpRatio,
                    leftColor = Color(0xFFD82A3E),
                    rightColor = Color(0xFFF65C6E),
                    bgColor = Color(0xFF38101A),
                    label = hpLabel,
                    width = 186.dp,
                    height = 17.dp,
                    shieldRatio = shieldRatio
                )
                Spacer(modifier = Modifier.height(4.dp))
                FlatGradientBar(
                    ratio = (hud.heroSp.toFloat() / hud.heroMaxSp.coerceAtLeast(1)).coerceIn(0f, 1f),
                    leftColor = Color(0xFF3A86E8),
                    rightColor = Color(0xFF6CC2FF),
                    bgColor = Color(0xFF121E36),
                    label = "SP ${hud.heroSp} / ${hud.heroMaxSp}",
                    width = 186.dp,
                    height = 15.dp
                )
                Spacer(modifier = Modifier.height(4.dp))
                val energyRatio = (hud.heroEnergy.toFloat() / hud.heroEnergyMax.coerceAtLeast(1)).coerceIn(0f, 1f)
                val energyFull = !hud.isOverdriveActive && hud.heroEnergy >= hud.heroEnergyMax
                val energyLabel = when {
                    hud.isOverdriveActive -> "OVERDRIVE ${ceil(hud.heroOverdriveSec).toInt()}s"
                    energyFull -> "SOUL 100% · TAP SURGE!"
                    else -> "SOUL ${hud.heroEnergy} / ${hud.heroEnergyMax}"
                }
                FlatGradientBar(
                    ratio = energyRatio,
                    leftColor = when {
                        hud.isOverdriveActive -> Color(0xFFFFA838)
                        energyFull -> Color(0xFFFFCE38)
                        else -> Color(0xFF32B8D8)
                    },
                    rightColor = when {
                        hud.isOverdriveActive -> Color(0xFFD06EFF)
                        energyFull -> Color(0xFFFFF08A)
                        else -> Color(0xFF9C72FF)
                    },
                    bgColor = Color(0xFF121426),
                    label = energyLabel,
                    width = 186.dp,
                    height = 14.dp,
                    borderOverride = when {
                        hud.isOverdriveActive -> Color(0xFFFFE066)
                        energyFull -> Color(0xFFFFD644)
                        else -> null
                    },
                    onClick = if (energyFull) onEnergySurgePressed else null
                )
                val hasHeroStatus = hud.isOverdriveActive ||
                    hud.heroBuffAegisSec > 0.05f ||
                    hud.heroBuffHasteSec > 0.05f ||
                    hud.heroDebuffBurnSec > 0.05f ||
                    hud.heroDebuffPoisonSec > 0.05f ||
                    hud.heroDebuffCurseSec > 0.05f ||
                    hud.heroDebuffSlowSec > 0.05f
                if (hasHeroStatus) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hud.isOverdriveActive) {
                            HeroStatusPill("OVR ${ceil(hud.heroOverdriveSec).toInt()}s", Color(0xFFFFD644))
                        }
                        if (hud.heroBuffAegisSec > 0.05f) {
                            HeroStatusPill("AEGIS ${ceil(hud.heroBuffAegisSec).toInt()}s", Color(0xFF7CE8FF))
                        }
                        if (hud.heroBuffHasteSec > 0.05f) {
                            HeroStatusPill("HASTE ${ceil(hud.heroBuffHasteSec).toInt()}s", Color(0xFF70F5C8))
                        }
                        if (hud.heroDebuffBurnSec > 0.05f) {
                            HeroStatusPill("BURN ${ceil(hud.heroDebuffBurnSec).toInt()}s", Color(0xFFFF9A44))
                        }
                        if (hud.heroDebuffPoisonSec > 0.05f) {
                            HeroStatusPill("PSN ${ceil(hud.heroDebuffPoisonSec).toInt()}s", Color(0xFF9DF06A))
                        }
                        if (hud.heroDebuffCurseSec > 0.05f) {
                            HeroStatusPill("CURSE ${ceil(hud.heroDebuffCurseSec).toInt()}s", Color(0xFFC87CFF))
                        }
                        if (hud.heroDebuffSlowSec > 0.05f) {
                            HeroStatusPill("SLOW ${ceil(hud.heroDebuffSlowSec).toInt()}s", Color(0xFF80D4FF))
                        }
                    }
                }
                WizardBuffStrip(
                    hud = hud,
                    iconAtlas = iconAtlas
                )
                AnimatedVisibility(
                    visible = hud.rpgComboCount >= 2,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    val rankLabel: String
                    val rankColor: Color
                    when {
                        hud.rpgComboCount >= 25 -> {
                            rankLabel = "GODLIKE"
                            rankColor = Color(0xFFFFD644)
                        }
                        hud.rpgComboCount >= 10 -> {
                            rankLabel = "SAVAGE"
                            rankColor = Color(0xFFFF7A42)
                        }
                        else -> {
                            rankLabel = "FIERCE"
                            rankColor = Color(0xFF7CE8FF)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xD8140C22))
                            .border(1.5.dp, rankColor, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${hud.rpgComboCount} HIT",
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = Color.White
                        )
                        Text(
                            text = rankLabel,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = rankColor
                        )
                        Text(
                            text = "+${hud.rpgComboBonusPercent}% DMG",
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            color = Color(0xFFA8F5A2)
                        )
                    }
                }
            }
        }

        // ── 2. TENGAH ATAS: Header Seksi (SEC 1..3/6) atau Boss HP / Phase / Kebal / Summon di SEC 4, 5, 7, 8 ──
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = HELL_BOSS_COLUMN_START_DP.dp)
                .width(bossW),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val title = when {
                    inBossArena && hud.activeBossAlive && isFallenThrone -> "PHASE 4 · ${hud.activeBossName}"
                    inBossArena && hud.activeBossAlive -> hud.activeBossName
                    inBossArena && !hud.activeBossAlive -> {
                        "BOSS RESPAWN: ${formatMmSs(hud.activeBossRespawnRemainingSec)}"
                    }
                    else -> hud.currentSection.title
                }
                val titleCol = when {
                    inBossArena && hud.activeBossAlive -> when {
                        isFallenThrone -> Color(0xFFFFD24C)
                        isFrostCitadel -> Color(0xFF70D8FF)
                        isReaperCitadel -> Color(0xFF7CE8FF)
                        else -> Color(0xFFFFCC74)
                    }
                    inBossArena -> Color(0xFF9AE6B4)
                    else -> Color(hud.currentSection.accentColorArgb)
                }
                Row(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (inBossArena && hud.activeBossAlive) {
                        DrivePixelIcon(
                            atlas = iconAtlas,
                            name = if (isBossInvulnerable) "lock_gold" else "exclaim_gold",
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Text(
                        text = title,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = titleCol,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (hud.isFallenThroneSealed) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xE6380B18))
                                .border(1.dp, Color(0xFFFF4658), RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "1v1 TERSEGEL",
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 7.5.sp,
                                color = Color(0xFFFFD24C),
                                maxLines = 1
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = hud.difficulty.label,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = Color(hud.difficulty.accentColorArgb),
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xBB160E24))
                            .border(1.dp, Color(hud.difficulty.accentColorArgb), RoundedCornerShape(4.dp))
                            .clickable(onClick = onTogglePause)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                    if (inBossArena && hud.activeBossAlive) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${(hud.activeBossHpFraction * 100f).toInt()}%",
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = when {
                                isFallenThrone -> Color(0xFFFFD24C)
                                isFrostCitadel -> Color(0xFF70D8FF)
                                isReaperCitadel -> Color(0xFF7CE8FF)
                                else -> Color(0xFFFFCC74)
                            }
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            if (inBossArena && hud.activeBossAlive) {
                val invulnTintColor = when {
                    isFrostCitadel -> Color(0xFF70E8FF)
                    isReaperCitadel -> Color(0xFF38D8FF)
                    else -> Color(0xFFFFD24C)
                }
                val invulnPulseAlpha = if (isBossInvulnerable) {
                    val pulseTransition = rememberInfiniteTransition(label = "bossInvulnPulse")
                    val animated by pulseTransition.animateFloat(
                        initialValue = 0.62f,
                        targetValue = 1.0f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 520, easing = LinearEasing),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "bossInvulnAlpha"
                    )
                    animated
                } else {
                    1f
                }
                FlatGradientBar(
                    ratio = hud.activeBossHpFraction,
                    leftColor = when {
                        isFallenThrone -> Color(0xFFC81E38)
                        isFrostCitadel -> Color(0xFF2B88E6)
                        isReaperCitadel -> Color(0xFF3E68FF)
                        else -> Color(0xFFE2362A)
                    },
                    rightColor = when {
                        isFallenThrone -> Color(0xFFFFD24C)
                        isFrostCitadel -> Color(0xFF70D8FF)
                        isReaperCitadel -> Color(0xFF7CE8FF)
                        else -> Color(0xFFFF8838)
                    },
                    bgColor = when {
                        isFallenThrone -> Color(0xFF2A0C1C)
                        isFrostCitadel -> Color(0xFF0E1D34)
                        isReaperCitadel -> Color(0xFF101830)
                        else -> Color(0xFF361216)
                    },
                    label = "",
                    width = bossW,
                    height = 14.dp,
                    borderOverride = if (isBossInvulnerable) invulnTintColor.copy(alpha = invulnPulseAlpha) else null
                )
                Spacer(modifier = Modifier.height(3.dp))
                // Baris Pill Phase + Perisai KEBAL berkedip + alert Summon
                val phaseLabel: String
                val phaseColor: Color
                when {
                    hud.activeBossPhaseThree || hud.activeBossSummonedAllyName.isNotEmpty() -> {
                        phaseLabel = if (isFallenThrone) {
                            "PHASE 3 · ROYAL DECREE"
                        } else {
                            "PHASE 3 · OVERDRIVE"
                        }
                        phaseColor = if (isFallenThrone) Color(0xFFFFD24C) else Color(0xFF70E8FF)
                    }
                    hud.activeBossPhaseTwo -> {
                        phaseLabel = "PHASE 2 · ENRAGED"
                        phaseColor = Color(0xFFFF7A42)
                    }
                    else -> {
                        phaseLabel = "PHASE 1"
                        phaseColor = Color(0xFFC8BCE0)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xDC160C24))
                            .border(1.dp, phaseColor, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = phaseLabel,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 8.sp,
                            color = phaseColor,
                            maxLines = 1
                        )
                    }
                    if (isBossInvulnerable) {
                        val kebalSec = ceil(hud.activeBossInvulnerableSec.toDouble()).toInt().coerceAtLeast(1)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(invulnTintColor.copy(alpha = 0.24f * invulnPulseAlpha))
                                .border(1.5.dp, invulnTintColor.copy(alpha = invulnPulseAlpha), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            DrivePixelIcon(
                                atlas = iconAtlas,
                                name = "lock_gold",
                                modifier = Modifier.size(9.dp)
                            )
                            Text(
                                text = "KEBAL ${kebalSec}s",
                                fontFamily = RoxPixelDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 8.sp,
                                color = invulnTintColor.copy(alpha = invulnPulseAlpha),
                                maxLines = 1
                            )
                        }
                    }
                }
                if (hud.activeBossSummonedAllyName.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xE6340C1C))
                            .border(1.dp, Color(0xFFFFD24C), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        DrivePixelIcon(
                            atlas = iconAtlas,
                            name = "exclaim_gold",
                            modifier = Modifier.size(9.dp)
                        )
                        Text(
                            text = "+ SUMMON: ${hud.activeBossSummonedAllyName}",
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 8.sp,
                            color = Color(0xFFFFD866),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else if (inBossArena && !hud.activeBossAlive) {
                val totalRespawn = hud.difficulty.bossRespawnSec.coerceAtLeast(1f)
                val progress = 1f - (hud.activeBossRespawnRemainingSec / totalRespawn).coerceIn(0f, 1f)
                FlatGradientBar(
                    ratio = progress,
                    leftColor = Color(0xFF2FA866),
                    rightColor = Color(0xFF8EF5AE),
                    bgColor = Color(0xFF14241C),
                    label = "MENUNGGU ${hud.activeBossName}...",
                    width = bossW,
                    height = 15.dp
                )
            } else {
                val hint = when (hud.currentSection) {
                    HellSection.SEC_3_THRESHOLD -> "← MASUK KE KIRI: DEMON LORD & REAPER CITADEL!"
                    HellSection.SEC_6_SKY_BASTION -> "← KE KIRI: FROST CITADEL  •  SKY MOBS ${hud.aliveSkyMobs}"
                    HellSection.SEC_8_FALLEN_THRONE -> "RUANG TAHTA 1v1 · FALLEN KING"
                    else -> "← KE KIRI KE BOSS  •  SKEL ${hud.aliveSkeletons} · WORM ${hud.aliveFireWorms} · MIMIC ${hud.aliveMimics} · WIZ ${hud.aliveWizards}"
                }
                val showBossAlertIcon =
                    hud.currentSection == HellSection.SEC_3_THRESHOLD ||
                        hud.currentSection == HellSection.SEC_6_SKY_BASTION ||
                        hud.currentSection == HellSection.SEC_8_FALLEN_THRONE
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xB8140C22))
                        .border(1.dp, Color(hud.currentSection.accentColorArgb).copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (showBossAlertIcon) {
                            DrivePixelIcon(
                                atlas = iconAtlas,
                                name = "exclaim_gold",
                                modifier = Modifier.size(11.dp)
                            )
                        }
                        Text(
                            text = hint,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            color = Color(0xFFF0E6FF),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // ── 3. KANAN ATAS: Tombol Bulat Pause (||) ──
        CircleActionButton(
            modifier = Modifier.align(Alignment.TopEnd),
            size = 44.dp,
            ringColor = Color(0xFFD2C6EC),
            fillColor = Color(0xE0160E24),
            iconKind = HellBtnIcon.PAUSE,
            iconAtlas = iconAtlas,
            driveIconName = "btn_pause",
            onTap = onTogglePause
        )
        HeroQuickSwitcher(
            hud = hud,
            iconAtlas = iconAtlas,
            onSelectHeroForm = onSelectHeroForm,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 50.dp)
        )

        // ── 4. KIRI BAWAH: Grup Kapsul Tombol < dan > ──
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 4.dp, bottom = 6.dp)
                .clip(RoundedCornerShape(40.dp))
                .background(Color(0x1EFFFFFF))
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HoldCircleMoveButton(
                size = 62.dp,
                iconKind = HellBtnIcon.LEFT,
                iconAtlas = iconAtlas,
                driveIconName = "arrow_left",
                onHeldChanged = onMoveLeftChanged
            )
            HoldCircleMoveButton(
                size = 62.dp,
                iconKind = HellBtnIcon.RIGHT,
                iconAtlas = iconAtlas,
                driveIconName = "arrow_right",
                onHeldChanged = onMoveRightChanged
            )
        }

        // ── 5. KANAN BAWAH: Klaster 6 tombol tempur tanpa overlap (ATK + JUMP + DASH + SKILL + MAGIC + ULT) ──
        // Geometri (dp, pusat dari tepi kanan/bawah klaster; celah antar-lingkaran minimal 16 dp):
        //   ATK r40 (48,48) · JUMP r31 (136,38) · SKILL r27 (112,108) · DASH r27 (190,98)
        //   MAGIC r27 (246,44) · ULT r29 (40,150). Seluruh badge dihitung ≥ 4 dp dari lingkaran lain.
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(
                    width = (HellCluster.WIDTH * k).dp,
                    height = (HellCluster.HEIGHT * k).dp
                )
        ) {
            // ATK besar (Hold-to-Charge + Charge Gauge arc)
            val atkLabel = when {
                hud.isChargingAttack && hud.heroChargeRatio >= 0.98f -> "MAX!"
                hud.isChargingAttack -> "CHARGE"
                onAttackHeldChanged != null -> "HOLD"
                else -> "ATK"
            }
            val atkBadge = if (onAttackHeldChanged != null && !hud.isChargingAttack) "ATK" else ""
            val atkChargeColor = if (hud.heroChargeRatio >= 0.98f) Color(0xFFFFF8D6) else form.hudChargeColor()
            val atkRing = form.hudAttackRing()
            CircleActionButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .clusterSlot(HellCluster.ATK_CX, HellCluster.ATK_CY, HellCluster.ATK_R, k),
                size = (HellCluster.ATK_R * 2f * k).dp,
                ringColor = if (hud.isChargingAttack) atkChargeColor else atkRing,
                fillColor = form.hudAttackFill(),
                iconKind = HellBtnIcon.SWORD,
                iconAtlas = iconAtlas,
                driveIconName = form.hudAttackDriveIcon(),
                label = atkLabel,
                glow = true,
                badge = atkBadge,
                badgeBg = Color(0xE628121E),
                badgeBorder = atkRing,
                chargeProgress = if (hud.isChargingAttack) hud.heroChargeRatio else 0f,
                chargeColor = atkChargeColor,
                onHeldChanged = onAttackHeldChanged,
                onTap = onAttackPressed
            )

            // JUMP (tepat di kiri ATK) + pill "CLIMB" tepat di tepi atas tombol JUMP (Knight saja)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .clusterSlot(HellCluster.JUMP_CX, HellCluster.JUMP_CY, HellCluster.JUMP_R, k)
                    .size((HellCluster.JUMP_R * 2f * k).dp)
            ) {
                HoldCircleActionButton(
                    size = (HellCluster.JUMP_R * 2f * k).dp,
                    ringColor = if (hud.isWallClimbing) Color(0xFFFFD644) else Color(0xFFE2D8F4),
                    fillColor = if (hud.isWallClimbing) Color(0xEB2A1E0E) else Color(0xE0160E24),
                    iconKind = HellBtnIcon.UP,
                    iconAtlas = iconAtlas,
                    driveIconName = "arrow_up",
                    label = "JUMP",
                    onHeldChanged = onJumpHeldChanged
                )
                AnimatedVisibility(
                    visible = hud.isWallClimbing,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = (-6).dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(0xE0261A0C))
                            .border(1.5.dp, Color(0xFFFFD644), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "CLIMB",
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            color = Color(0xFFFFE270),
                            maxLines = 1
                        )
                    }
                }
            }

            // SKILL utama (LANCE / VOLLEY / ARCANE BOLT / BLADE STORM) + badge SP + radial cooldown
            CircleActionButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .clusterSlot(HellCluster.SKILL_CX, HellCluster.SKILL_CY, HellCluster.SKILL_R, k),
                size = (HellCluster.SKILL_R * 2f * k).dp,
                ringColor = accent,
                fillColor = Color(0xEB180E24),
                iconKind = form.hudSkillIcon(),
                iconAtlas = iconAtlas,
                driveIconName = form.hudSkillDriveIcon(),
                label = form.skillName,
                badge = "${form.skillSpCost.toInt()}",
                badgeBg = Color(0xF0143056),
                badgeBorder = Color(0xFF5CB8FF),
                cdRemainingSec = hud.skillCdRemainingSec,
                cdTotalSec = hud.skillCdTotalSec,
                onTap = onSkillPressed
            )

            // DASH (biru cyan) + radial cooldown
            CircleActionButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .clusterSlot(HellCluster.DASH_CX, HellCluster.DASH_CY, HellCluster.DASH_R, k),
                size = (HellCluster.DASH_R * 2f * k).dp,
                ringColor = Color(0xFF5CC4FF),
                fillColor = Color(0xE6121628),
                iconKind = HellBtnIcon.DASH,
                iconAtlas = iconAtlas,
                driveIconName = "spear_arrow",
                label = "DASH",
                cdRemainingSec = hud.dashCdRemainingSec,
                cdTotalSec = hud.dashCdTotalSec,
                onTap = onDashPressed
            )

            // MAGIC (SANCTUARY / HEX / dst.) — badge SP + radial cooldown
            val magicRing = form.hudMagicRing()
            CircleActionButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .clusterSlot(HellCluster.MAGIC_CX, HellCluster.MAGIC_CY, HellCluster.MAGIC_R, k),
                size = (HellCluster.MAGIC_R * 2f * k).dp,
                ringColor = magicRing,
                fillColor = Color(0xEB141A20),
                iconKind = form.hudMagicIcon(),
                iconAtlas = iconAtlas,
                driveIconName = form.hudMagicDriveIcon(),
                label = form.magicName,
                badge = "${form.magicSpCost.toInt()}",
                badgeBg = Color(0xF0143056),
                badgeBorder = magicRing,
                cdRemainingSec = hud.magicCdRemainingSec,
                cdTotalSec = hud.magicCdTotalSec,
                onTap = onMagicPressed
            )

            // ULT (glow emas + badge MAX) + radial cooldown
            val ultReady = hud.ultCdRemainingSec <= 0f && hud.heroSp >= form.ultSpCost.toInt()
            CircleActionButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .clusterSlot(HellCluster.ULT_CX, HellCluster.ULT_CY, HellCluster.ULT_R, k),
                size = (HellCluster.ULT_R * 2f * k).dp,
                ringColor = Color(0xFFFFD644),
                fillColor = Color(0xEB1C1420),
                iconKind = HellBtnIcon.ULT,
                iconAtlas = iconAtlas,
                driveIconName = form.hudUltDriveIcon(),
                label = "ULT",
                glow = ultReady,
                badge = if (ultReady) "MAX" else "${form.ultSpCost.toInt()}",
                badgeBg = Color(0xF030240C),
                badgeBorder = Color(0xFFFFD644),
                cdRemainingSec = hud.ultCdRemainingSec,
                cdTotalSec = hud.ultCdTotalSec,
                onTap = onUltPressed
            )
        }
    }

    // ── 6. OVERLAY PAUSE + PILIHAN DIFFICULTY (EASY / NORMAL / HARD) + KELUAR HELL ──
    if (hud.isPaused) {
        HellPauseOverlay(
            hud = hud,
            onSelectDifficulty = onSelectDifficulty,
            onResume = onTogglePause,
            onExitHellToEarth = onExitHellToEarth
        )
    }
}

/**
 * Animasi transisi **Switch Mode** sinematik saat berpindah antara Overworld (Devil) <-> Battle Mode (Landscape).
 */
@Composable
fun HellSwitchModeTransitionOverlay(
    hud: HellBattleHudSnapshot,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = hud.switchAnimProgress > 0.02f,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize()
    ) {
        val accent = if (hud.isSwitchingToBattle) hud.activeForm.hudAccent() else Color(0xFF7BF08C)
        val title = if (hud.isSwitchingToBattle) {
            "BATTLE MODE · ${hud.activeForm.displayName}"
        } else {
            "OVERWORLD · DEVIL FORM"
        }
        val subtitle = if (hud.isSwitchingToBattle) {
            "${hud.activeForm.metaTag} META  •  ${hud.difficulty.label} ARENA"
        } else {
            "Dekati Pohon Yggdrasil untuk memulihkan HP & SP"
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x88080410)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xEE180C26), Color(0xEE2B1230), Color(0xEE180C26))
                        )
                    )
                    .border(2.dp, accent, RoundedCornerShape(14.dp))
                    .padding(horizontal = 28.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = title,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    color = accent
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    fontFamily = RoxPixelDisplayFamily,
                    fontSize = 12.sp,
                    color = Color(0xFFF2EAF8)
                )
            }
        }
    }
}

/**
 * Pill status ringan di **Overworld Bumi** (TIDAK ada tombol attack/skill!):
 * - Menampilkan hitung mundur **Timeout Kematian 180 detik** bila baru mati di Hell,
 * - Menampilkan bar **Pemulihan Yggdrasil** bila sedang berdiri dekat Pohon Yggdrasil untuk heal!
 */
@Composable
fun HellOverworldStatusOverlay(
    hud: HellBattleHudSnapshot,
    modifier: Modifier = Modifier
) {
    if (hud.isBattleModeActive) return
    val showTimeout = hud.deathTimeoutRemainingSec > 0
    val showHeal = hud.isHealingAtYggdrasil || (hud.heroHp < hud.heroMaxHp)
    if (!showTimeout && !showHeal) return

    Column(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(top = 56.dp, start = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (showTimeout) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xDD280A14))
                    .border(1.5.dp, Color(0xFFFF5260), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "STRINGSTAR LOCKED · ${formatMmSs(hud.deathTimeoutRemainingSec)}",
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = Color(0xFFFF8692)
                )
            }
        }
        if (showHeal) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xDD101C18))
                    .border(
                        1.5.dp,
                        if (hud.isHealingAtYggdrasil) Color(0xFF66F298) else Color(0xFFFFB86C),
                        RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (hud.isHealingAtYggdrasil) {
                        "YGGDRASIL HEALING..."
                    } else {
                        "TERLUKA — Dekati Pohon Yggdrasil untuk Heal"
                    },
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    color = if (hud.isHealingAtYggdrasil) Color(0xFF8EF5AE) else Color(0xFFFFD08A)
                )
                Spacer(modifier = Modifier.height(3.dp))
                FlatGradientBar(
                    ratio = (hud.heroHp.toFloat() / hud.heroMaxHp.coerceAtLeast(1)).coerceIn(0f, 1f),
                    leftColor = if (hud.isHealingAtYggdrasil) Color(0xFF34C76E) else Color(0xFFD82A3E),
                    rightColor = if (hud.isHealingAtYggdrasil) Color(0xFF8EF5AE) else Color(0xFFF65C6E),
                    bgColor = Color(0xFF1A1424),
                    label = "HP ${hud.heroHp} / ${hud.heroMaxHp}",
                    width = 164.dp,
                    height = 13.dp
                )
            }
        }
    }
}

@Composable
private fun HellPauseOverlay(
    hud: HellBattleHudSnapshot,
    onSelectDifficulty: (HellDifficulty) -> Unit,
    onResume: () -> Unit,
    onExitHellToEarth: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xBB080410))
            .clickable(onClick = onResume),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(376.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xF5180E26))
                .border(2.dp, Color(0xFFFF9244), RoundedCornerShape(14.dp))
                .clickable(enabled = false, onClick = {})
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "STRINGSTAR ARENA · MENU",
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = Color(0xFFFFCC74)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "PILIH DIFFICULTY (REWARD 10–400 GOLD)",
                fontFamily = RoxPixelDisplayFamily,
                fontSize = 11.sp,
                color = Color(0xFFD8CCE6)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (diff in HellDifficulty.entries) {
                    val selected = diff == hud.difficulty
                    val col = Color(diff.accentColorArgb)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) col.copy(alpha = 0.22f) else Color(0xFF221434))
                            .border(if (selected) 2.dp else 1.dp, if (selected) col else Color(0xFF5A4A70), RoundedCornerShape(8.dp))
                            .clickable { onSelectDifficulty(diff) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = diff.label,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = col
                        )
                        Text(
                            text = "${diff.skeletonCount}S·${diff.fireWormCount}F·${diff.mimicCount}M·${diff.wizardCount}W·3B+SKY",
                            fontFamily = RoxPixelDisplayFamily,
                            fontSize = 8.sp,
                            color = Color(0xFFE8E0F4)
                        )
                        Text(
                            text = "${diff.skeletonGold}-${diff.lastBossGold}G",
                            fontFamily = RoxPixelDisplayFamily,
                            fontSize = 9.sp,
                            color = Color(0xFFFFDE6B)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "4 HERO · 3B+SKY",
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                color = Color(0xFFFFCC74)
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "KNT Lance+Sanctuary · SHD Volley+Hex · WIZ Aegis/Regen/Ward/Bless · ADV Blade Storm",
                fontFamily = RoxPixelDisplayFamily,
                fontSize = 8.sp,
                color = Color(0xFFC8BCE0)
            )
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF2A1C40))
                        .border(1.5.dp, Color(0xFF7BF08C), RoundedCornerShape(8.dp))
                        .clickable(onClick = onResume)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "LANJUTKAN",
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = Color(0xFF7BF08C)
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF3A1420))
                        .border(1.5.dp, Color(0xFFFF6E5C), RoundedCornerShape(8.dp))
                        .clickable(onClick = onExitHellToEarth)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "KELUAR KE BUMI",
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = Color(0xFFFF9888)
                    )
                }
            }
        }
    }
}

/** Geometri klaster tombol tempur kanan-bawah (dp; pusat diukur dari tepi kanan & bawah klaster). */
private object HellCluster {
    const val WIDTH = 284f
    const val HEIGHT = 190f

    const val ATK_CX = 48f
    const val ATK_CY = 48f
    const val ATK_R = 40f

    const val JUMP_CX = 136f
    const val JUMP_CY = 38f
    const val JUMP_R = 31f

    const val SKILL_CX = 112f
    const val SKILL_CY = 108f
    const val SKILL_R = 27f

    const val DASH_CX = 190f
    const val DASH_CY = 98f
    const val DASH_R = 27f

    const val MAGIC_CX = 246f
    const val MAGIC_CY = 44f
    const val MAGIC_R = 27f

    const val ULT_CX = 40f
    const val ULT_CY = 150f
    const val ULT_R = 29f
}

/** Tinggi blok atas kanan (Pause 44 + celah 6 + Quick Switcher 90 + celah 10) yang harus bebas dari klaster tempur. */
private const val HELL_TOP_RIGHT_RESERVED_DP = 150f

/** Lebar kolom Boss/Header tengah-atas maksimum (dp). */
private const val HELL_BOSS_COLUMN_MAX_DP = 284f

/** Jarak mulai kolom Boss dari tepi kiri (portrait 54 + gap 10 + bar 186 + celah 12). */
private const val HELL_BOSS_COLUMN_START_DP = 262f

/** Ruang kanan yang dicadangkan untuk tombol Pause + Quick Switcher. */
private const val HELL_BOSS_COLUMN_END_RESERVED_DP = 104f

private val HERO_SWITCH_ROWS: List<List<HellHeroForm>> = listOf(
    listOf(HellHeroForm.HELL_KNIGHT, HellHeroForm.NIGHTBORNE),
    listOf(HellHeroForm.ARCANE_WIZARD, HellHeroForm.ADVENTURER)
)

private val WIZ_AEGIS_COLOR = Color(0xFF68E8FF)
private val WIZ_REGEN_COLOR = Color(0xFF5CE68A)
private val WIZ_WARD_COLOR = Color(0xFF9AB8FF)
private val WIZ_BLESS_COLOR = Color(0xFFFFD868)

private const val WIZ_BUFF_MIN_SEC = 0.05f

private fun Modifier.clusterSlot(cx: Float, cy: Float, r: Float, k: Float): Modifier =
    this.offset(x = (-(cx - r) * k).dp, y = (-(cy - r) * k).dp)

private fun HellHeroForm.hudAccent(): Color = when (this) {
    HellHeroForm.HELL_KNIGHT -> Color(0xFFFF9244)
    HellHeroForm.NIGHTBORNE -> Color(0xFFB676FF)
    HellHeroForm.ARCANE_WIZARD -> Color(0xFF68E8FF)
    HellHeroForm.ADVENTURER -> Color(0xFF5CE68A)
}

private fun HellHeroForm.hudShortLabel(): String = when (this) {
    HellHeroForm.HELL_KNIGHT -> "KNT"
    HellHeroForm.NIGHTBORNE -> "SHD"
    HellHeroForm.ARCANE_WIZARD -> "WIZ"
    HellHeroForm.ADVENTURER -> "ADV"
}

private fun HellHeroForm.hudPortraitLetter(): String = when (this) {
    HellHeroForm.HELL_KNIGHT -> "K"
    HellHeroForm.NIGHTBORNE -> "N"
    HellHeroForm.ARCANE_WIZARD -> "W"
    HellHeroForm.ADVENTURER -> "A"
}

private fun HellHeroForm.hudChargeColor(): Color = when (this) {
    HellHeroForm.HELL_KNIGHT -> Color(0xFFFFE066)
    HellHeroForm.NIGHTBORNE -> Color(0xFFD08AFF)
    HellHeroForm.ARCANE_WIZARD -> Color(0xFF9AF2FF)
    HellHeroForm.ADVENTURER -> Color(0xFF9CF5BC)
}

private fun HellHeroForm.hudAttackRing(): Color = when (this) {
    HellHeroForm.HELL_KNIGHT -> Color(0xFFFFC692)
    HellHeroForm.NIGHTBORNE -> Color(0xFFD8B0FF)
    HellHeroForm.ARCANE_WIZARD -> Color(0xFFA8F4FF)
    HellHeroForm.ADVENTURER -> Color(0xFFA8F5C4)
}

private fun HellHeroForm.hudAttackFill(): Color = when (this) {
    HellHeroForm.HELL_KNIGHT -> Color(0xF0EC6C34)
    HellHeroForm.NIGHTBORNE -> Color(0xF07A3CC8)
    HellHeroForm.ARCANE_WIZARD -> Color(0xF02A98B8)
    HellHeroForm.ADVENTURER -> Color(0xF02FA862)
}

private fun HellHeroForm.hudMagicRing(): Color = when (this) {
    HellHeroForm.HELL_KNIGHT -> Color(0xFFFFE066)
    HellHeroForm.NIGHTBORNE -> Color(0xFFA0FF72)
    HellHeroForm.ARCANE_WIZARD -> Color(0xFF68E8FF)
    HellHeroForm.ADVENTURER -> Color(0xFF5CE68A)
}

private fun HellHeroForm.hudSkillIcon(): HellBtnIcon = when (this) {
    HellHeroForm.HELL_KNIGHT -> HellBtnIcon.FLAME
    HellHeroForm.NIGHTBORNE -> HellBtnIcon.VOID
    HellHeroForm.ARCANE_WIZARD -> HellBtnIcon.MAGIC
    HellHeroForm.ADVENTURER -> HellBtnIcon.FLAME
}

private fun HellHeroForm.hudMagicIcon(): HellBtnIcon = when (this) {
    HellHeroForm.HELL_KNIGHT -> HellBtnIcon.MAGIC
    HellHeroForm.NIGHTBORNE -> HellBtnIcon.MAGIC
    HellHeroForm.ARCANE_WIZARD -> HellBtnIcon.VOID
    HellHeroForm.ADVENTURER -> HellBtnIcon.MAGIC
}

private fun HellHeroForm.hudAttackDriveIcon(): String = when (this) {
    HellHeroForm.HELL_KNIGHT -> "sword_gold"
    HellHeroForm.NIGHTBORNE -> "sword_crimson"
    HellHeroForm.ARCANE_WIZARD -> "sword_gold"
    HellHeroForm.ADVENTURER -> "sword_gold"
}

private fun HellHeroForm.hudSkillDriveIcon(): String = when (this) {
    HellHeroForm.HELL_KNIGHT -> "spear_arrow"
    HellHeroForm.NIGHTBORNE -> "mask_shadow"
    HellHeroForm.ARCANE_WIZARD -> "lock_gold"
    HellHeroForm.ADVENTURER -> "axe_iron"
}

private fun HellHeroForm.hudMagicDriveIcon(): String = when (this) {
    HellHeroForm.HELL_KNIGHT -> "lock_gold"
    HellHeroForm.NIGHTBORNE -> "reticle_cyan"
    HellHeroForm.ARCANE_WIZARD -> "btn_plus"
    HellHeroForm.ADVENTURER -> "reticle_emerald"
}

private fun HellHeroForm.hudUltDriveIcon(): String = when (this) {
    HellHeroForm.HELL_KNIGHT -> "reticle_gold"
    HellHeroForm.NIGHTBORNE -> "reticle_crimson"
    HellHeroForm.ARCANE_WIZARD -> "reticle_cyan"
    HellHeroForm.ADVENTURER -> "sword_crimson"
}

private fun HellHeroForm.hudSwitchDriveIcon(): String = when (this) {
    HellHeroForm.HELL_KNIGHT -> "sword_gold"
    HellHeroForm.NIGHTBORNE -> "mask_shadow"
    HellHeroForm.ARCANE_WIZARD -> "reticle_cyan"
    HellHeroForm.ADVENTURER -> "axe_iron"
}

private fun HellBattleHudSnapshot.hasWizardBuffs(): Boolean =
    wizAegisRemainingSec > WIZ_BUFF_MIN_SEC ||
        wizRegenRemainingSec > WIZ_BUFF_MIN_SEC ||
        wizManaWardRemainingSec > WIZ_BUFF_MIN_SEC ||
        wizSovereignRemainingSec > WIZ_BUFF_MIN_SEC

/**
 * Strip hitung mundur buff Wizard yang tetap terlihat walau pemain sedang memakai Knight, Shadow, atau Adventurer.
 * Maksimal 4 pill, disusun 2 per baris agar tidak melebar ke kolom Boss.
 */
@Composable
private fun WizardBuffStrip(
    hud: HellBattleHudSnapshot,
    iconAtlas: DriveUiIconAtlas?
) {
    if (!hud.hasWizardBuffs()) return
    Column(
        modifier = Modifier.padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hud.wizAegisRemainingSec > WIZ_BUFF_MIN_SEC) {
                WizardBuffPill("AEGIS ${ceil(hud.wizAegisRemainingSec).toInt()}s", WIZ_AEGIS_COLOR, iconAtlas, "lock_gold")
            }
            if (hud.wizRegenRemainingSec > WIZ_BUFF_MIN_SEC) {
                WizardBuffPill("REGEN ${ceil(hud.wizRegenRemainingSec).toInt()}s", WIZ_REGEN_COLOR, iconAtlas, "btn_plus")
            }
        }
        val hasSecondRow =
            hud.wizManaWardRemainingSec > WIZ_BUFF_MIN_SEC || hud.wizSovereignRemainingSec > WIZ_BUFF_MIN_SEC
        if (hasSecondRow) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hud.wizManaWardRemainingSec > WIZ_BUFF_MIN_SEC) {
                    WizardBuffPill("WARD ${ceil(hud.wizManaWardRemainingSec).toInt()}s", WIZ_WARD_COLOR, iconAtlas, "reticle_cyan")
                }
                if (hud.wizSovereignRemainingSec > WIZ_BUFF_MIN_SEC) {
                    WizardBuffPill("BLESS ${ceil(hud.wizSovereignRemainingSec).toInt()}s", WIZ_BLESS_COLOR, iconAtlas, "reticle_gold")
                }
            }
        }
    }
}

@Composable
private fun WizardBuffPill(
    text: String,
    accent: Color,
    iconAtlas: DriveUiIconAtlas?,
    iconName: String
) {
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(accent.copy(alpha = 0.20f))
            .border(1.dp, accent, shape)
            .padding(horizontal = 4.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        DrivePixelIcon(
            atlas = iconAtlas,
            name = iconName,
            modifier = Modifier.size(10.dp)
        )
        Text(
            text = text,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 8.sp,
            color = accent,
            maxLines = 1
        )
    }
}

/**
 * Quick Switcher 4 hero (grid 2×2 di bawah tombol Pause): `KNT` `SHD` / `WIZ` `ADV`.
 * Tiap pill 46×44 dp (target sentuh ≥ 44 dp); hero aktif menyala dengan warna aksennya.
 */
@Composable
private fun HeroQuickSwitcher(
    hud: HellBattleHudSnapshot,
    iconAtlas: DriveUiIconAtlas?,
    onSelectHeroForm: (HellHeroForm) -> Unit,
    modifier: Modifier = Modifier
) {
    val cdFraction = if (hud.morphCdRemainingSec > 0.04f && hud.morphCdTotalSec > 0f) {
        (hud.morphCdRemainingSec / hud.morphCdTotalSec).coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.End
    ) {
        for (rowForms in HERO_SWITCH_ROWS) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (target in rowForms) {
                    val dotLive = when (target) {
                        HellHeroForm.HELL_KNIGHT -> hud.isWallClimbing
                        HellHeroForm.ARCANE_WIZARD -> hud.hasWizardBuffs()
                        HellHeroForm.NIGHTBORNE -> false
                        HellHeroForm.ADVENTURER -> false
                    }
                    val hasDot = target == HellHeroForm.HELL_KNIGHT || target == HellHeroForm.ARCANE_WIZARD
                    HeroSwitchPill(
                        form = target,
                        selected = target == hud.activeForm,
                        hasMicroDot = hasDot,
                        microDotLive = dotLive,
                        cdFraction = cdFraction,
                        iconAtlas = iconAtlas,
                        onSelect = onSelectHeroForm
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroSwitchPill(
    form: HellHeroForm,
    selected: Boolean,
    hasMicroDot: Boolean,
    microDotLive: Boolean,
    cdFraction: Float,
    iconAtlas: DriveUiIconAtlas?,
    onSelect: (HellHeroForm) -> Unit
) {
    val accent = form.hudAccent()
    val switchIcon = form.hudSwitchDriveIcon()
    val hasIcon = iconAtlas != null && iconAtlas.has(switchIcon)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val haloShape = RoundedCornerShape(10.dp)
    val pillShape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .size(width = 46.dp, height = 44.dp)
            .clip(haloShape)
            .background(if (selected) accent.copy(alpha = 0.22f) else Color.Transparent)
            .pointerInput(form) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    latestOnSelect(form)
                    waitForUpOrCancellation()
                }
            }
            .padding(2.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(pillShape)
                .background(if (selected) accent.copy(alpha = 0.34f) else Color(0xDD140C22))
                .border(
                    width = if (selected) 2.5.dp else 1.5.dp,
                    color = if (selected) accent else accent.copy(alpha = 0.50f),
                    shape = pillShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (hasIcon) {
                    DrivePixelIcon(
                        atlas = iconAtlas,
                        name = switchIcon,
                        modifier = Modifier.size(12.dp)
                    )
                }
                Text(
                    text = form.hudShortLabel(),
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (hasIcon) 9.sp else 11.sp,
                    color = if (selected) Color.White else accent,
                    maxLines = 1
                )
            }
            if (hasMicroDot) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 3.dp, end = 3.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (microDotLive) Color(0xFFFFE066) else accent.copy(alpha = 0.40f))
                )
            }
            if (!selected && cdFraction > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(cdFraction)
                        .height(3.dp)
                        .background(accent.copy(alpha = 0.85f))
                )
            }
        }
    }
}

private fun portraitSourceOffset(form: HellHeroForm): IntOffset = when (form) {
    HellHeroForm.HELL_KNIGHT -> IntOffset(38, 34)
    HellHeroForm.NIGHTBORNE -> IntOffset(18, 24)
    HellHeroForm.ARCANE_WIZARD -> IntOffset(78, 52)
    HellHeroForm.ADVENTURER -> IntOffset(10, 6)
}

private fun portraitSourceSize(form: HellHeroForm): IntSize = when (form) {
    HellHeroForm.HELL_KNIGHT -> IntSize(42, 42)
    HellHeroForm.NIGHTBORNE -> IntSize(42, 40)
    HellHeroForm.ARCANE_WIZARD -> IntSize(64, 64)
    HellHeroForm.ADVENTURER -> IntSize(26, 26)
}

@Composable
private fun HeroPortraitBox(
    sheet: LoadedHellActorSheet?,
    form: HellHeroForm,
    accent: Color
) {
    Box(
        modifier = Modifier
            .size(54.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xEB120C1E))
            .border(2.5.dp, accent, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (sheet != null) {
            Canvas(modifier = Modifier.size(44.dp)) {
                // Potongan potret dijepit ke batas frame aktor (arcane_wizard 231x190, adventurer 50x37)
                // lalu diskalakan "fit" tanpa terpotong dan terpusat, tetap piksel tajam.
                val wantOffset = portraitSourceOffset(form)
                val wantSize = portraitSourceSize(form)
                val srcX = wantOffset.x.coerceIn(0, (sheet.frameWidth - 1).coerceAtLeast(0))
                val srcY = wantOffset.y.coerceIn(0, (sheet.frameHeight - 1).coerceAtLeast(0))
                val srcW = wantSize.width.coerceAtMost(sheet.frameWidth - srcX).coerceAtLeast(1)
                val srcH = wantSize.height.coerceAtMost(sheet.frameHeight - srcY).coerceAtLeast(1)
                val fit = minOf(size.width / srcW, size.height / srcH)
                val dstW = (srcW * fit).toInt().coerceAtLeast(1)
                val dstH = (srcH * fit).toInt().coerceAtLeast(1)
                drawImage(
                    image = sheet.sheet,
                    srcOffset = IntOffset(srcX, srcY),
                    srcSize = IntSize(srcW, srcH),
                    dstOffset = IntOffset(
                        ((size.width - dstW) * 0.5f).toInt(),
                        ((size.height - dstH) * 0.5f).toInt()
                    ),
                    dstSize = IntSize(dstW, dstH),
                    filterQuality = FilterQuality.None
                )
            }
        } else {
            Text(
                text = form.hudPortraitLetter(),
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                color = accent
            )
        }
    }
}

@Composable
private fun HeroStatusPill(
    text: String,
    accent: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xDD120A1E))
            .border(1.dp, accent, RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp)
    ) {
        Text(
            text = text,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 8.sp,
            color = accent,
            maxLines = 1
        )
    }
}

@Composable
private fun FlatGradientBar(
    ratio: Float,
    leftColor: Color,
    rightColor: Color,
    bgColor: Color,
    label: String,
    width: Dp,
    height: Dp,
    shieldRatio: Float = 0f,
    borderOverride: Color? = null,
    onClick: (() -> Unit)? = null
) {
    val borderColor = borderOverride ?: if (shieldRatio > 0.005f) Color(0xFFFFE066) else Color(0xFF08050E)
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .background(bgColor)
            .border(1.5.dp, borderColor)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.CenterStart
    ) {
        if (ratio > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio)
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(leftColor, rightColor)))
            )
        }
        if (shieldRatio > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(shieldRatio.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0x99FFE066), Color(0xCCFFF2A6))
                        )
                    )
            )
        }
        if (label.isNotEmpty()) {
            Text(
                text = label,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = if (height >= 16.dp) 10.sp else 9.sp,
                color = Color.White,
                maxLines = 1,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
    }
}

private enum class HellBtnIcon {
    PAUSE, LEFT, RIGHT, UP, SWORD, DASH, FLAME, VOID, MAGIC, ULT
}

@Composable
private fun HoldCircleMoveButton(
    size: Dp,
    iconKind: HellBtnIcon,
    iconAtlas: DriveUiIconAtlas? = null,
    driveIconName: String? = null,
    onHeldChanged: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0xD2160E24))
            .border(2.5.dp, Color(0xEBC6BAE8), CircleShape)
            .pointerInput(iconKind) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onHeldChanged(true)
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        onHeldChanged(false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.45f)) {
            val side = this.size.minDimension.roundToInt().coerceAtLeast(1)
            val drawn = iconAtlas != null &&
                driveIconName != null &&
                drawDriveUiIcon(
                    atlas = iconAtlas,
                    name = driveIconName,
                    dstOffset = IntOffset(
                        ((this.size.width - side) * 0.5f).roundToInt(),
                        ((this.size.height - side) * 0.5f).roundToInt()
                    ),
                    dstSize = IntSize(side, side)
                )
            if (!drawn) {
                drawMinimalIcon(iconKind, Color.White)
            }
        }
    }
}

@Composable
private fun HoldCircleActionButton(
    size: Dp,
    ringColor: Color,
    fillColor: Color,
    iconKind: HellBtnIcon,
    label: String,
    onHeldChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    iconAtlas: DriveUiIconAtlas? = null,
    driveIconName: String? = null
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(fillColor)
            .border(2.5.dp, ringColor, CircleShape)
            .pointerInput(iconKind) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onHeldChanged(true)
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        onHeldChanged(false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width * 0.5f
            val cy = this.size.height * 0.41f
            val scale = this.size.minDimension * 0.22f
            val iconSide = (scale * 1.9f).roundToInt().coerceAtLeast(1)
            val drawn = iconAtlas != null &&
                driveIconName != null &&
                drawDriveUiIcon(
                    atlas = iconAtlas,
                    name = driveIconName,
                    dstOffset = IntOffset(
                        (cx - iconSide * 0.5f).roundToInt(),
                        (cy - iconSide * 0.5f).roundToInt()
                    ),
                    dstSize = IntSize(iconSide, iconSide)
                )
            if (!drawn) {
                drawMinimalIcon(
                    kind = iconKind,
                    color = Color.White,
                    centerOverride = Offset(cx, cy),
                    scale = scale
                )
            }
        }
        Text(
            text = label,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            color = Color(0xFFF6F2FF),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 5.dp)
        )
    }
}

@Composable
private fun CircleActionButton(
    size: Dp,
    ringColor: Color,
    fillColor: Color,
    iconKind: HellBtnIcon,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    iconAtlas: DriveUiIconAtlas? = null,
    driveIconName: String? = null,
    label: String = "",
    glow: Boolean = false,
    badge: String = "",
    badgeBg: Color = Color(0xF0143056),
    badgeBorder: Color = Color(0xFF5CB8FF),
    cdRemainingSec: Float = 0f,
    cdTotalSec: Float = 1f,
    chargeProgress: Float = 0f,
    chargeColor: Color = Color(0xFFFFE066),
    onHeldChanged: ((Boolean) -> Unit)? = null
) {
    val onCooldown = cdRemainingSec > 0.04f
    val cdFraction = if (onCooldown && cdTotalSec > 0f) (cdRemainingSec / cdTotalSec).coerceIn(0f, 1f) else 0f

    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(if (glow && !onCooldown) ringColor.copy(alpha = 0.22f) else Color.Transparent)
                .padding(if (glow && !onCooldown) 3.dp else 0.dp)
                .clip(CircleShape)
                .background(fillColor)
                .border(2.5.dp, if (onCooldown) ringColor.copy(alpha = 0.55f) else ringColor, CircleShape)
                .pointerInput(onHeldChanged ?: onTap) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        if (onHeldChanged != null) {
                            onHeldChanged(true)
                            try {
                                waitForUpOrCancellation()
                            } finally {
                                onHeldChanged(false)
                            }
                        } else {
                            onTap()
                            waitForUpOrCancellation()
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val icOffsetY = if (label.isNotEmpty()) -this.size.height * 0.09f else 0f
                val cx = this.size.width * 0.5f
                val cy = this.size.height * 0.5f + icOffsetY
                val scale = this.size.minDimension * 0.22f
                val iconSide = if (label.isNotEmpty()) {
                    (scale * 1.85f).roundToInt().coerceAtLeast(1)
                } else {
                    (this.size.minDimension * 0.48f).roundToInt().coerceAtLeast(1)
                }
                val drawn = iconAtlas != null &&
                    driveIconName != null &&
                    drawDriveUiIcon(
                        atlas = iconAtlas,
                        name = driveIconName,
                        dstOffset = IntOffset(
                            (cx - iconSide * 0.5f).roundToInt(),
                            (cy - iconSide * 0.5f).roundToInt()
                        ),
                        dstSize = IntSize(iconSide, iconSide),
                        alpha = if (onCooldown) 0.42f else 1f
                    )
                if (!drawn) {
                    drawMinimalIcon(
                        kind = iconKind,
                        color = if (onCooldown) Color(0x88B4B0C8) else Color.White,
                        centerOverride = Offset(cx, cy),
                        scale = scale
                    )
                }
                if (chargeProgress > 0.01f) {
                    val arcStrokeWidth = 5.dp.toPx()
                    val inset = arcStrokeWidth * 0.5f + 2f
                    drawArc(
                        color = chargeColor,
                        startAngle = -90f,
                        sweepAngle = 360f * chargeProgress.coerceIn(0f, 1f),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = Size(this.size.width - inset * 2f, this.size.height - inset * 2f),
                        style = Stroke(width = arcStrokeWidth, cap = StrokeCap.Round)
                    )
                }
                if (onCooldown) {
                    drawArc(
                        color = Color(0xB8080610),
                        startAngle = -90f,
                        sweepAngle = 360f * cdFraction,
                        useCenter = true,
                        topLeft = Offset(2f, 2f),
                        size = Size(this.size.width - 4f, this.size.height - 4f)
                    )
                }
            }
            if (onCooldown) {
                val cdText = if (cdRemainingSec >= 10f) {
                    "${ceil(cdRemainingSec).toInt()}"
                } else {
                    String.format(java.util.Locale.US, "%.1f", cdRemainingSec)
                }
                Text(
                    text = cdText,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = Color.White,
                    modifier = Modifier.offset(y = if (label.isNotEmpty()) (-5).dp else 0.dp)
                )
            }
            if (label.isNotEmpty()) {
                val labelSize = when {
                    size >= 72.dp -> 11.sp
                    label.length >= 9 -> 6.8.sp
                    label.length >= 7 -> 7.5.sp
                    else -> 9.sp
                }
                Text(
                    text = label,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = labelSize,
                    color = Color(0xFFF6F2FF),
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (size >= 76.dp) 9.dp else 5.dp)
                )
            }
        }

        if (badge.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(badgeBg)
                    .border(1.dp, badgeBorder, RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = badge,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    color = Color(0xFFFFFAE8)
                )
            }
        }
    }
}

private fun DrawScope.drawMinimalIcon(
    kind: HellBtnIcon,
    color: Color,
    centerOverride: Offset? = null,
    scale: Float = size.minDimension * 0.42f
) {
    val c = centerOverride ?: Offset(size.width * 0.5f, size.height * 0.5f)
    val stroke = Stroke(width = (scale * 0.24f).coerceAtLeast(2.2f), cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (kind) {
        HellBtnIcon.PAUSE -> {
            val w = scale * 0.28f
            val h = scale * 1.25f
            drawRect(color, Offset(c.x - w * 1.6f, c.y - h * 0.5f), Size(w, h))
            drawRect(color, Offset(c.x + w * 0.6f, c.y - h * 0.5f), Size(w, h))
        }
        HellBtnIcon.LEFT -> {
            val p = Path().apply {
                moveTo(c.x + scale * 0.35f, c.y - scale * 0.72f)
                lineTo(c.x - scale * 0.40f, c.y)
                lineTo(c.x + scale * 0.35f, c.y + scale * 0.72f)
            }
            drawPath(p, color, style = stroke)
        }
        HellBtnIcon.RIGHT -> {
            val p = Path().apply {
                moveTo(c.x - scale * 0.35f, c.y - scale * 0.72f)
                lineTo(c.x + scale * 0.40f, c.y)
                lineTo(c.x - scale * 0.35f, c.y + scale * 0.72f)
            }
            drawPath(p, color, style = stroke)
        }
        HellBtnIcon.UP -> {
            drawLine(color, Offset(c.x, c.y + scale * 0.65f), Offset(c.x, c.y - scale * 0.65f), stroke.width, StrokeCap.Round)
            val p = Path().apply {
                moveTo(c.x - scale * 0.55f, c.y - scale * 0.10f)
                lineTo(c.x, c.y - scale * 0.65f)
                lineTo(c.x + scale * 0.55f, c.y - scale * 0.10f)
            }
            drawPath(p, color, style = stroke)
        }
        HellBtnIcon.DASH -> {
            val p = Path().apply {
                moveTo(c.x - scale * 0.65f, c.y - scale * 0.50f)
                lineTo(c.x - scale * 0.12f, c.y)
                lineTo(c.x - scale * 0.65f, c.y + scale * 0.50f)
                moveTo(c.x + scale * 0.05f, c.y - scale * 0.50f)
                lineTo(c.x + scale * 0.58f, c.y)
                lineTo(c.x + scale * 0.05f, c.y + scale * 0.50f)
            }
            drawPath(p, color, style = stroke)
        }
        HellBtnIcon.SWORD -> {
            drawLine(color, Offset(c.x - scale * 0.65f, c.y + scale * 0.65f), Offset(c.x + scale * 0.65f, c.y - scale * 0.65f), stroke.width * 1.2f, StrokeCap.Round)
            drawLine(color, Offset(c.x - scale * 0.52f, c.y + scale * 0.06f), Offset(c.x - scale * 0.06f, c.y + scale * 0.52f), stroke.width, StrokeCap.Round)
        }
        HellBtnIcon.FLAME -> {
            val p = Path().apply {
                moveTo(c.x, c.y - scale * 0.85f)
                lineTo(c.x + scale * 0.58f, c.y + scale * 0.12f)
                lineTo(c.x + scale * 0.34f, c.y + scale * 0.72f)
                lineTo(c.x - scale * 0.34f, c.y + scale * 0.72f)
                lineTo(c.x - scale * 0.58f, c.y + scale * 0.12f)
                close()
            }
            drawPath(p, color)
        }
        HellBtnIcon.VOID -> {
            drawCircle(color, radius = scale * 0.68f, center = c, style = stroke)
            drawCircle(color, radius = scale * 0.25f, center = c)
        }
        HellBtnIcon.MAGIC -> {
            val p = Path().apply {
                moveTo(c.x, c.y - scale * 0.82f)
                lineTo(c.x + scale * 0.62f, c.y)
                lineTo(c.x, c.y + scale * 0.82f)
                lineTo(c.x - scale * 0.62f, c.y)
                close()
            }
            drawPath(p, color, style = stroke)
            drawCircle(color, radius = scale * 0.24f, center = c)
        }
        HellBtnIcon.ULT -> {
            val p = Path().apply {
                moveTo(c.x, c.y - scale * 0.88f)
                lineTo(c.x + scale * 0.24f, c.y - scale * 0.24f)
                lineTo(c.x + scale * 0.88f, c.y)
                lineTo(c.x + scale * 0.24f, c.y + scale * 0.24f)
                lineTo(c.x, c.y + scale * 0.88f)
                lineTo(c.x - scale * 0.24f, c.y + scale * 0.24f)
                lineTo(c.x - scale * 0.88f, c.y)
                lineTo(c.x - scale * 0.24f, c.y - scale * 0.24f)
                close()
            }
            drawPath(p, color)
        }
    }
}

private fun formatMmSs(totalSec: Int): String {
    val s = totalSec.coerceAtLeast(0)
    val mins = s / 60
    val secs = s % 60
    return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
}
