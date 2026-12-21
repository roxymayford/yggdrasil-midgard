package com.roxymayford.roxterm.ui.world.hell

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.world.render.LoadedHellActorSheet
import com.roxymayford.roxterm.ui.world.render.LoadedHellActorsBundle
import kotlin.math.ceil

/**
 * HUD minimalis ARPG untuk **Hell Battleground** 5-seksi:
 * - **Kiri Atas:** Avatar portrait + nama + badge meta + combo counter + bar HP (dengan overlay Sanctuary Shield) & SP.
 * - **Tengah Atas:** Bar HP Boss di **SEC 4 (Demon Lord)** maupun **SEC 5 (Undead Executioner)**, atau header seksi & hitungan mob.
 * - **Kanan Atas:** Tombol bulat Pause (`||`) untuk mengganti mode `EASY`/`NORMAL`/`HARD` atau keluar ke Bumi.
 * - **Kiri Bawah:** Grup kapsul tombol `<` dan `>` khusus gerak horizontal.
 * - **Kanan Bawah:** Tombol besar `ATK`, `JUMP`, serta lengkungan `DASH`, `MAGIC` (`SANCTUARY`/`HEX`), `SKILL` (`LANCE`/`VOLLEY`), `ULT`,
 *   dan tombol swap wujud (`SHADOW`/`KNIGHT`) dengan sapuan cooldown radial!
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
    onSwapFormPressed: () -> Unit,
    onTogglePause: () -> Unit,
    onSelectDifficulty: (HellDifficulty) -> Unit,
    onExitHellToEarth: () -> Unit,
    onAttackHeldChanged: ((Boolean) -> Unit)? = null,
    onEnergySurgePressed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val form = hud.activeForm
    val accent = Color(form.accentColorArgb)
    val otherForm = form.other()
    val otherAccent = Color(otherForm.accentColorArgb)
    val inBossArena =
        hud.currentSection == HellSection.SEC_4_BOSS_SANCTUM ||
            hud.currentSection == HellSection.SEC_5_REAPER_CITADEL ||
            hud.currentSection == HellSection.SEC_7_FROST_CITADEL
    val isReaperCitadel = hud.currentSection == HellSection.SEC_5_REAPER_CITADEL
    val isFrostCitadel = hud.currentSection == HellSection.SEC_7_FROST_CITADEL

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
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

        // ── 2. TENGAH ATAS: Header Seksi (SEC 1..3) atau Boss HP / Respawn di SEC 4 & SEC 5 ──
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .width(284.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val title = when {
                    inBossArena && hud.activeBossAlive -> when {
                        hud.activeBossPhaseThree -> "${hud.activeBossName} · PHASE III"
                        hud.activeBossPhaseTwo -> "${hud.activeBossName} · PHASE II"
                        else -> hud.activeBossName
                    }
                    inBossArena && !hud.activeBossAlive -> {
                        "BOSS RESPAWN: ${formatMmSs(hud.activeBossRespawnRemainingSec)}"
                    }
                    else -> hud.currentSection.title
                }
                val titleCol = when {
                    inBossArena && hud.activeBossAlive -> when {
                        isFrostCitadel -> Color(0xFF70D8FF)
                        isReaperCitadel -> Color(0xFF7CE8FF)
                        else -> Color(0xFFFFCC74)
                    }
                    inBossArena -> Color(0xFF9AE6B4)
                    else -> Color(hud.currentSection.accentColorArgb)
                }
                Text(
                    text = title,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = titleCol
                )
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
                                isFrostCitadel -> Color(0xFF70D8FF)
                                isReaperCitadel -> Color(0xFF7CE8FF)
                                else -> Color(0xFFFFCC74)
                            }
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            if (inBossArena && hud.activeBossAlive) {
                FlatGradientBar(
                    ratio = hud.activeBossHpFraction,
                    leftColor = when {
                        isFrostCitadel -> Color(0xFF2B88E6)
                        isReaperCitadel -> Color(0xFF3E68FF)
                        else -> Color(0xFFE2362A)
                    },
                    rightColor = when {
                        isFrostCitadel -> Color(0xFF70D8FF)
                        isReaperCitadel -> Color(0xFF7CE8FF)
                        else -> Color(0xFFFF8838)
                    },
                    bgColor = when {
                        isFrostCitadel -> Color(0xFF0E1D34)
                        isReaperCitadel -> Color(0xFF101830)
                        else -> Color(0xFF361216)
                    },
                    label = "",
                    width = 284.dp,
                    height = 14.dp
                )
            } else if (inBossArena && !hud.activeBossAlive) {
                val totalRespawn = hud.difficulty.bossRespawnSec.coerceAtLeast(1f)
                val progress = 1f - (hud.activeBossRespawnRemainingSec / totalRespawn).coerceIn(0f, 1f)
                FlatGradientBar(
                    ratio = progress,
                    leftColor = Color(0xFF2FA866),
                    rightColor = Color(0xFF8EF5AE),
                    bgColor = Color(0xFF14241C),
                    label = "MENUNGGU ${hud.activeBossName}...",
                    width = 284.dp,
                    height = 15.dp
                )
            } else {
                val hint = when (hud.currentSection) {
                    HellSection.SEC_3_THRESHOLD -> "← MASUK KE KIRI: DEMON LORD & REAPER CITADEL!"
                    HellSection.SEC_6_SKY_BASTION -> "← KE KIRI: FROST CITADEL  •  SKY MOBS ${hud.aliveSkyMobs}"
                    else -> "← KE KIRI KE BOSS  •  SKEL ${hud.aliveSkeletons} · WORM ${hud.aliveFireWorms} · MIMIC ${hud.aliveMimics} · WIZ ${hud.aliveWizards}"
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xB8140C22))
                        .border(1.dp, Color(hud.currentSection.accentColorArgb).copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = hint,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        color = Color(0xFFF0E6FF)
                    )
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
            onTap = onTogglePause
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
                onHeldChanged = onMoveLeftChanged
            )
            HoldCircleMoveButton(
                size = 62.dp,
                iconKind = HellBtnIcon.RIGHT,
                onHeldChanged = onMoveRightChanged
            )
        }

        // ── 5. KANAN BAWAH: Lengkungan Ergonomis (ATK + JUMP + MAGIC + DASH + SKILL + ULT + MORPH) ──
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(width = 272.dp, height = 240.dp)
        ) {
            // Tombol besar ATK (pojok kanan bawah, mendukung Hold-to-Charge + live Charge Gauge arc!)
            val atkLabel = when {
                hud.isChargingAttack && hud.heroChargeRatio >= 0.98f -> "MAX!"
                hud.isChargingAttack -> "CHARGE"
                onAttackHeldChanged != null -> "HOLD"
                else -> "ATK"
            }
            val atkBadge = if (onAttackHeldChanged != null && !hud.isChargingAttack) "ATK" else ""
            val atkChargeColor = when {
                hud.heroChargeRatio >= 0.98f -> Color(0xFFFFF8D6)
                form == HellHeroForm.HELL_KNIGHT -> Color(0xFFFFE066)
                else -> Color(0xFFD08AFF)
            }
            CircleActionButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-6).dp, y = (-4).dp),
                size = 82.dp,
                ringColor = if (hud.isChargingAttack) atkChargeColor else Color(0xFFFFC692),
                fillColor = Color(0xF0EC6C34),
                iconKind = HellBtnIcon.SWORD,
                label = atkLabel,
                glow = true,
                badge = atkBadge,
                badgeBg = Color(0xE628121E),
                badgeBorder = Color(0xFFFFC692),
                chargeProgress = if (hud.isChargingAttack) hud.heroChargeRatio else 0f,
                chargeColor = atkChargeColor,
                onHeldChanged = onAttackHeldChanged,
                onTap = onAttackPressed
            )

            // Tombol JUMP tepat di sebelah kiri ATK
            HoldCircleActionButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-104).dp, y = (-8).dp),
                size = 60.dp,
                ringColor = if (hud.isWallClimbing) Color(0xFFFFD644) else Color(0xFFE2D8F4),
                fillColor = if (hud.isWallClimbing) Color(0xEB2A1E0E) else Color(0xE0160E24),
                iconKind = HellBtnIcon.UP,
                label = "JUMP",
                onHeldChanged = onJumpHeldChanged
            )
            // Tag halus "CLIMB" tepat di sisi kiri tombol JUMP saat Knight menempel/memanjat dinding
            AnimatedVisibility(
                visible = hud.isWallClimbing,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-170).dp, y = (-26).dp)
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
                        color = Color(0xFFFFE270)
                    )
                }
            }

            // MAGIC (SANCTUARY / HEX) — 25 SP + radial cooldown!
            val magicRing = if (form == HellHeroForm.HELL_KNIGHT) Color(0xFFFFE066) else Color(0xFFA0FF72)
            val magicFill = if (form == HellHeroForm.HELL_KNIGHT) Color(0xEB22180C) else Color(0xEB142014)
            CircleActionButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-166).dp, y = (-68).dp),
                size = 54.dp,
                ringColor = magicRing,
                fillColor = magicFill,
                iconKind = HellBtnIcon.MAGIC,
                label = form.magicName,
                badge = "${form.magicSpCost.toInt()}",
                badgeBg = Color(0xF0143056),
                badgeBorder = magicRing,
                cdRemainingSec = hud.magicCdRemainingSec,
                cdTotalSec = hud.magicCdTotalSec,
                onTap = onMagicPressed
            )

            // DASH (biru cyan) — dengan radial cooldown!
            CircleActionButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-98).dp, y = (-80).dp),
                size = 52.dp,
                ringColor = Color(0xFF5CC4FF),
                fillColor = Color(0xE6121628),
                iconKind = HellBtnIcon.DASH,
                label = "DASH",
                cdRemainingSec = hud.dashCdRemainingSec,
                cdTotalSec = hud.dashCdTotalSec,
                onTap = onDashPressed
            )

            // SKILL UTAMA (LANCE / VOLLEY) — badge 30 SP + radial cooldown!
            CircleActionButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-54).dp, y = (-126).dp),
                size = 52.dp,
                ringColor = accent,
                fillColor = Color(0xEB180E24),
                iconKind = if (form == HellHeroForm.NIGHTBORNE) HellBtnIcon.VOID else HellBtnIcon.FLAME,
                label = form.skillName,
                badge = "${form.skillSpCost.toInt()}",
                badgeBg = Color(0xF0143056),
                badgeBorder = Color(0xFF5CB8FF),
                cdRemainingSec = hud.skillCdRemainingSec,
                cdTotalSec = hud.skillCdTotalSec,
                onTap = onSkillPressed
            )

            // ULT (glow emas + badge MAX) — dengan radial cooldown!
            val ultReady = hud.ultCdRemainingSec <= 0f && hud.heroSp >= form.ultSpCost.toInt()
            CircleActionButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-2).dp, y = (-132).dp),
                size = 58.dp,
                ringColor = Color(0xFFFFD644),
                fillColor = Color(0xEB1C1420),
                iconKind = HellBtnIcon.ULT,
                label = "ULT",
                glow = ultReady,
                badge = if (ultReady) "MAX" else "${form.ultSpCost.toInt()}",
                badgeBg = Color(0xF030240C),
                badgeBorder = Color(0xFFFFD644),
                cdRemainingSec = hud.ultCdRemainingSec,
                cdTotalSec = hud.ultCdTotalSec,
                onTap = onUltPressed
            )

            // MORPH SWAP (SHADOW <-> KNIGHT) di atas kiri lengkungan — dengan CD 6.0s!
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-126).dp, y = (-146).dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircleActionButton(
                    size = 46.dp,
                    ringColor = otherAccent,
                    fillColor = Color(0xE6160E24),
                    iconKind = HellBtnIcon.SWAP,
                    cdRemainingSec = hud.morphCdRemainingSec,
                    cdTotalSec = hud.morphCdTotalSec,
                    onTap = onSwapFormPressed
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (otherForm == HellHeroForm.NIGHTBORNE) "SHADOW" else "KNIGHT",
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    color = otherAccent
                )
            }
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
        val accent = if (hud.isSwitchingToBattle) Color(hud.activeForm.accentColorArgb) else Color(0xFF7BF08C)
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
                text = "KNIGHT: HP 2400 · Lance + Sanctuary  |  SHADOW: HP 1650 · Blink + Volley + Hex",
                fontFamily = RoxPixelDisplayFamily,
                fontSize = 9.sp,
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
                val srcOffset = if (form == HellHeroForm.NIGHTBORNE) IntOffset(18, 24) else IntOffset(38, 34)
                val srcSize = if (form == HellHeroForm.NIGHTBORNE) IntSize(42, 40) else IntSize(42, 42)
                drawImage(
                    image = sheet.sheet,
                    srcOffset = srcOffset,
                    srcSize = srcSize,
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    filterQuality = FilterQuality.None
                )
            }
        } else {
            Text(
                text = if (form == HellHeroForm.NIGHTBORNE) "N" else "K",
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
    PAUSE, LEFT, RIGHT, UP, SWORD, DASH, FLAME, VOID, MAGIC, ULT, SWAP
}

@Composable
private fun HoldCircleMoveButton(
    size: Dp,
    iconKind: HellBtnIcon,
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
            drawMinimalIcon(iconKind, Color.White)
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
    modifier: Modifier = Modifier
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
            drawMinimalIcon(
                kind = iconKind,
                color = Color.White,
                centerOverride = Offset(this.size.width * 0.5f, this.size.height * 0.41f),
                scale = this.size.minDimension * 0.22f
            )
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
                drawMinimalIcon(
                    kind = iconKind,
                    color = if (onCooldown) Color(0x88B4B0C8) else Color.White,
                    centerOverride = Offset(this.size.width * 0.5f, this.size.height * 0.5f + icOffsetY),
                    scale = this.size.minDimension * 0.22f
                )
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
                    size >= 76.dp -> 11.sp
                    label.length >= 8 -> 7.5.sp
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
        HellBtnIcon.SWAP -> {
            val thin = Stroke(width = (scale * 0.20f).coerceAtLeast(2f), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val p = Path().apply {
                moveTo(c.x - scale * 0.65f, c.y - scale * 0.34f)
                lineTo(c.x + scale * 0.55f, c.y - scale * 0.34f)
                moveTo(c.x + scale * 0.22f, c.y - scale * 0.66f)
                lineTo(c.x + scale * 0.55f, c.y - scale * 0.34f)
                lineTo(c.x + scale * 0.22f, c.y - scale * 0.02f)

                moveTo(c.x + scale * 0.65f, c.y + scale * 0.34f)
                lineTo(c.x - scale * 0.55f, c.y + scale * 0.34f)
                moveTo(c.x - scale * 0.22f, c.y + scale * 0.02f)
                lineTo(c.x - scale * 0.55f, c.y + scale * 0.34f)
                lineTo(c.x - scale * 0.22f, c.y + scale * 0.66f)
            }
            drawPath(p, color, style = thin)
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
