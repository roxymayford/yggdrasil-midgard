package com.roxymayford.roxterm.ui.world.hell

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.ui.world.render.LoadedBossVfxBundle
import com.roxymayford.roxterm.ui.world.render.LoadedBossVfxStrip
import com.roxymayford.roxterm.ui.world.render.LoadedHellActorSheet
import com.roxymayford.roxterm.ui.world.render.LoadedHellActorsBundle
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Perender 60 Hz bebas alokasi heap untuk **Hell Battleground**:
 * - Wujud tempur 4 hero (**Hell Knight**, **NightBorne**, **Arcane Wizard**, **Adventurer**) + aura buff persisten Wizard + **Pixel Explode Morph**,
 * - Seluruh 23 jenis entitas musuh (grand **240×32** Stringstar & Sky-Island Arena + Boss Phase 3 Frost Guardian)
 *   beserta cincin **Hex Slow** & mini HP bar,
 * - Seluruh efek & telegraph **PVFX Foundry**,
 * - Segel merah gerbang Neraka saat timeout kematian `180s`,
 * - Aura pemulihan hijau-emas saat Devil berdiri di dekat **Pohon Yggdrasil** di Bumi!
 */
object HellBattlegroundRenderer {

    private val textStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = 0xEE080510.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private val textFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private val hpBgColor = Color(0xCC120A1E)
    private val hpFillColor = Color(0xFFE63946)
    private val hpBorderColor = Color(0xFF0A0612)
    private val yggHealEmerald = Color(0xFF66F298)
    private val yggHealGold = Color(0xFFFFDE6B)
    private val barrierCrimson = Color(0xFFFF4658)
    private val barrierDark = Color(0xFF3A0A16)
    private val sanctuaryGoldFill = Color(0x28FFD85C)
    private val sanctuaryGoldRing = Color(0xCCFFE378)
    private val sanctuaryGoldInner = Color(0x88FFF2B2)
    private val hexSlowFill = Color(0x2EB66EFF)
    private val hexSlowRing = Color(0xD6C87CFF)
    private val hexPoisonRing = Color(0xB88CE858)
    private val auraStrokeThin = Stroke(width = 2.5f)
    private val auraStrokeThick = Stroke(width = 4.0f)
    private val chargeGoldOuter = Color(0x55FFD24A)
    private val chargeGoldInner = Color(0xCCFFE878)
    private val chargeGoldSpark = Color(0xFFFFF0A0)
    private val chargeVioletOuter = Color(0x55B86EFF)
    private val chargeVioletInner = Color(0xDDD094FF)
    private val chargeVioletSpark = Color(0xFFE6BEFF)
    private val chargeMaxFlash = Color(0xEEFFF8D8)
    private val knockbackStreakColor = Color(0xCCFFE8C4)
    private val knockbackRingColor = Color(0x99FFA866)
    private val hitFlashColorFilter = ColorFilter.tint(Color(0x90FFF6E0), BlendMode.SrcAtop)
    private val chargeStrokeThin = Stroke(width = 2.2f)
    private val chargeStrokeThick = Stroke(width = 3.6f)
    private val statusBurnEmber = Color(0xFFFF8838)
    private val statusBurnCore = Color(0xFFFFDF6A)
    private val statusPoisonBubble = Color(0xFF8EF55A)
    private val statusCurseDiamond = Color(0xFFC87CFF)
    private val statusCurseCyan = Color(0xFF7CE8FF)
    private val statusSlowFrost = Color(0xFF80D4FF)
    private val statusStunStar = Color(0xFFFFE45C)
    private val statusFortifyRing = Color(0xCC7CE8FF)
    private val statusFortifyFill = Color(0x287CE8FF)
    private val statusEnrageRing = Color(0xD8FF4858)
    private val statusEnrageFill = Color(0x2AFF3B4E)
    private val statusOverdriveGold = Color(0xEEFFE066)
    private val statusOverdriveViolet = Color(0xDDD08AFF)
    private val statusHasteSpark = Color(0xCC70F5C8)
    private val wizAegisCyanFill = Color(0x2468E8FF)
    private val wizAegisCyanRing = Color(0xCC68E8FF)
    private val wizRegenEmeraldRing = Color(0xC866F298)
    private val wizManaWardIceRing = Color(0xC8A8F0FF)
    private val wizSovereignGoldFill = Color(0x24FFE066)
    private val wizSovereignGoldRing = Color(0xEEFFE066)
    private val statusTagBgPaint = Paint().apply {
        style = Paint.Style.FILL
        color = 0xDE120A1E.toInt()
    }
    private val statusTagBorderPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val statusTagTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    /** Menggambar wujud tempur hero (`NightBorne` atau `Hell Knight`) dan aura golden Sanctuary Shield bila aktif. */
    fun drawHellBattleHero(
        drawScope: DrawScope,
        controller: HellBattlegroundController,
        hellActors: LoadedHellActorsBundle?,
        playerX: Float,
        playerY: Float,
        facingRight: Boolean,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        if (!controller.isBattleModeActive) return
        val sheet = hellActors?.get(controller.activeForm.actorId) ?: return
        val scale = controller.activeForm.drawScale

        // Jejak knockback & cincin benturan di belakang hero saat terpental
        if (controller.heroKnockbackTimeSec > 0f) {
            drawKnockbackTrail(
                drawScope = drawScope,
                worldX = playerX,
                worldCenterY = playerY - 26f,
                knockbackVx = controller.heroKnockbackVx,
                actorHalfWidth = 18f,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale
            )
        }

        // Cincin buff persisten Arcane Wizard (tampil di bawah/sekitar SEMUA hero aktif!)
        if (controller.hasActiveWizardBuff) {
            drawWizardPersistentBuffRing(
                drawScope = drawScope,
                controller = controller,
                worldX = playerX,
                worldFootY = playerY,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale
            )
        }

        // Aura Charge Attack berdenyut + percikan naik di sekitar hero saat menahan tombol ATK
        if (controller.isChargingAttack && controller.heroChargeRatio > 0.08f) {
            drawChargeAura(
                drawScope = drawScope,
                worldX = playerX,
                worldFootY = playerY,
                chargeRatio = controller.heroChargeRatio,
                activeForm = controller.activeForm,
                elapsedMs = controller.heroAnimElapsedMs,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale
            )
        }

        val blinkAlpha = if (controller.heroHurtFlashSec > 0f) {
            0.55f
        } else if (controller.heroInvulnSec > 0f && ((controller.heroAnimElapsedMs / 65L) % 2L == 0L)) {
            0.72f
        } else {
            1f
        }
        drawActorFrame(
            drawScope = drawScope,
            sheet = sheet,
            clipName = controller.heroAnimClip,
            elapsedMs = controller.heroAnimElapsedMs,
            worldX = playerX,
            worldFootY = playerY,
            drawScale = scale,
            facingRight = facingRight,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            worldScale = worldScale,
            alpha = blinkAlpha
        )

        // Aura golden Sanctuary Shield saat heroShieldHp aktif
        if (controller.heroShieldHp > 0f && controller.heroShieldRemainingSec > 0f) {
            val tSec = controller.heroAnimElapsedMs * 0.001f
            val pulse = 1f + 0.08f * sin((tSec * 6.5f).toDouble()).toFloat()
            val cx = (playerX - cameraOriginX) * worldScale
            val cy = (playerY - 26f - cameraOriginY) * worldScale
            val radius = 25f * pulse * worldScale
            drawScope.drawCircle(
                color = sanctuaryGoldFill,
                radius = radius,
                center = Offset(cx, cy)
            )
            drawScope.drawCircle(
                color = sanctuaryGoldRing,
                radius = radius,
                center = Offset(cx, cy),
                style = auraStrokeThick
            )
            drawScope.drawCircle(
                color = sanctuaryGoldInner,
                radius = radius * 0.82f,
                center = Offset(cx, cy),
                style = auraStrokeThin
            )
        }

        // Efek piksel buff/debuff kontinyu pada Hero (Overdrive / Aegis / Haste / Burn / Poison / Curse / Slow)
        drawEntityStatusAuras(
            drawScope = drawScope,
            worldX = playerX,
            worldFootY = playerY,
            halfWidth = 18f,
            heightPx = 54f,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            worldScale = worldScale,
            elapsedMs = controller.heroAnimElapsedMs,
            isOverdrive = controller.heroOverdriveSec > 0f,
            isHaste = controller.heroBuffHasteSec > 0f,
            isFortify = controller.heroBuffAegisSec > 0f,
            isEnrage = false,
            isBurn = controller.heroDebuffBurnSec > 0f,
            isPoison = controller.heroDebuffPoisonSec > 0f,
            isCurse = controller.heroDebuffCurseSec > 0f,
            isSlow = controller.heroDebuffSlowSec > 0f,
            isStun = false
        )
    }

    /** Menggambar seluruh musuh, cincin Hex Slow, efek PVFX, Pixel Explode, & angka damage! */
    fun drawHellEnemiesAndVfx(
        drawScope: DrawScope,
        controller: HellBattlegroundController,
        hellActors: LoadedHellActorsBundle?,
        pvfx: LoadedBossVfxBundle?,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        if (hellActors != null) {
            for (i in controller.enemies.indices) {
                val e = controller.enemies[i]
                if (e.aiState == HellEnemyAiState.DEAD && e.animElapsedMs > 1_250L) continue
                if (e.aiState == HellEnemyAiState.BLINK) continue

                val sheet = hellActors[e.kind.actorId] ?: continue
                val clip = resolveEnemyClipName(e)
                val alpha = if (e.aiState == HellEnemyAiState.DEAD) {
                    (1f - (e.animElapsedMs / 1_250f)).coerceIn(0.15f, 1f)
                } else if (e.hurtFlashSec > 0f && reduceFlashing) {
                    0.78f
                } else {
                    1f
                }
                val flashFilter = if (e.isAlive && e.hurtFlashSec > 0f && !reduceFlashing) {
                    hitFlashColorFilter
                } else {
                    null
                }

                // Jejak kecepatan & cincin benturan di belakang musuh yang terpental
                if (e.isAlive && e.knockbackTimeSec > 0f) {
                    drawKnockbackTrail(
                        drawScope = drawScope,
                        worldX = e.x,
                        worldCenterY = e.y - e.kind.heightPx * 0.45f,
                        knockbackVx = e.knockbackVx,
                        actorHalfWidth = e.kind.halfWidth,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        worldScale = worldScale
                    )
                }

                // Cincin ungu Hex Slow (dan aksen racun hijau bila aktif) di bawah kaki musuh yang terkena Hex!
                if (e.isAlive && e.slowRemainingSec > 0f) {
                    drawHexSlowRing(
                        drawScope = drawScope,
                        worldX = e.x,
                        worldFootY = e.y,
                        halfWidth = e.kind.halfWidth,
                        hasPoison = e.poisonRemainingSec > 0f,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        worldScale = worldScale,
                        elapsedMs = elapsedMs
                    )
                }

                // Demon Lord & Frost Guardian native sprite menghadap KIRI;
                // seluruh aktor lainnya menghadap KANAN.
                val flipVisual = if (
                    e.kind == HellEnemyKind.DEMON_LORD || e.kind == HellEnemyKind.FROST_GUARDIAN
                ) {
                    !e.facingRight
                } else {
                    e.facingRight
                }

                drawActorFrame(
                    drawScope = drawScope,
                    sheet = sheet,
                    clipName = clip,
                    elapsedMs = e.animElapsedMs,
                    worldX = e.x,
                    worldFootY = e.y,
                    drawScale = e.kind.drawScale,
                    facingRight = flipVisual,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    worldScale = worldScale,
                    alpha = alpha,
                    colorFilter = flashFilter
                )

                // Mini HP bar di atas mob non-boss yang sudah terbuka dan terluka
                val showMiniHp = e.isAlive &&
                    !e.isDisguisedChest &&
                    e.kind != HellEnemyKind.DEMON_LORD &&
                    e.kind != HellEnemyKind.UNDEAD_EXECUTIONER &&
                    e.kind != HellEnemyKind.FROST_GUARDIAN &&
                    e.hp < e.maxHp
                if (showMiniHp) {
                    drawMiniHpBar(
                        drawScope = drawScope,
                        worldX = e.x,
                        worldTopY = e.y - e.kind.heightPx - 8f,
                        ratio = (e.hp / e.maxHp).coerceIn(0f, 1f),
                        widthWorld = when (e.kind) {
                            HellEnemyKind.MINOTAUR_WARLORD,
                            HellEnemyKind.FALLEN_KING -> 56f
                            HellEnemyKind.MINOTAUR,
                            HellEnemyKind.GORGON_QUEEN -> 48f
                            HellEnemyKind.EVIL_WIZARD,
                            HellEnemyKind.NECROMANCER,
                            HellEnemyKind.GORGON,
                            HellEnemyKind.KITSUNE,
                            HellEnemyKind.KARASU_TENGU,
                            HellEnemyKind.YAMABUSHI_TENGU,
                            HellEnemyKind.MIMIC -> 40f
                            HellEnemyKind.FIRE_WORM,
                            HellEnemyKind.MUSHROOM -> 36f
                            HellEnemyKind.SLIME,
                            HellEnemyKind.BAT,
                            HellEnemyKind.RAT,
                            HellEnemyKind.REAPER_WRAITH,
                            HellEnemyKind.FLYING_EYE,
                            HellEnemyKind.GOBLIN -> 30f
                            else -> 30f
                        },
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        worldScale = worldScale
                    )
                }

                // Aura piksel status kontinyu & tag pill ringkas di atas musuh
                if (e.isAlive && !e.isDisguisedChest) {
                    drawEntityStatusAuras(
                        drawScope = drawScope,
                        worldX = e.x,
                        worldFootY = e.y,
                        halfWidth = e.kind.halfWidth,
                        heightPx = e.kind.heightPx,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        worldScale = worldScale,
                        elapsedMs = elapsedMs,
                        isOverdrive = false,
                        isHaste = false,
                        isFortify = e.buffFortifySec > 0f,
                        isEnrage = e.buffEnrageSec > 0f,
                        isBurn = e.burnRemainingSec > 0f,
                        isPoison = e.poisonRemainingSec > 0f,
                        isCurse = e.armorShredRemainingSec > 0f,
                        isSlow = e.slowRemainingSec > 0f,
                        isStun = e.stunRemainingSec > 0f
                    )
                    drawEnemyStatusTags(
                        drawScope = drawScope,
                        enemy = e,
                        worldTopY = e.y - e.kind.heightPx - (if (showMiniHp) 16f else 10f),
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        worldScale = worldScale
                    )
                }
            }
        }

        // Efek ledakan partikel Pixel Explode saat masuk/keluar Hell atau Swap Form!
        if (controller.morphAnimRemainingSec > 0f) {
            drawPixelExplodeScatter(
                drawScope = drawScope,
                controller = controller,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale
            )
        }

        // Seluruh VFX aktif & telegraph PVFX Foundry
        if (pvfx != null) {
            for (i in controller.activeVfx.indices) {
                val v = controller.activeVfx[i]
                if (!v.active) continue
                val strip = pvfx[v.stripId] ?: continue
                drawVfxStrip(
                    drawScope = drawScope,
                    strip = strip,
                    worldX = v.x,
                    worldY = v.y,
                    scale = v.scale,
                    facingRight = v.facingRight,
                    elapsedSec = v.elapsedSec,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    worldScale = worldScale,
                    reduceFlashing = reduceFlashing
                )
            }
        }

        // Angka damage / CRIT / BURN / HEX / +GOLD / +HP melayang
        drawFloatingTexts(
            drawScope = drawScope,
            controller = controller,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            worldScale = worldScale,
            elapsedMs = elapsedMs
        )
    }

    /**
     * Menggambar aura pemulihan hijau-emas **Pohon Yggdrasil** saat Devil keluar Battleground
     * dan berdiri dekat Yggdrasil untuk memulihkan HP & SP!
     */
    fun drawYggdrasilHealingAura(
        drawScope: DrawScope,
        controller: HellBattlegroundController,
        playerX: Float,
        playerY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long
    ) {
        if (!controller.isHealingAtYggdrasil || controller.isBattleModeActive) return
        val tSec = elapsedMs * 0.001f
        val cx = (playerX - cameraOriginX) * worldScale
        val footSy = (playerY - cameraOriginY) * worldScale
        val px = maxOf(2f, 2f * worldScale)

        val ringW = (34f + sin((tSec * 5f).toDouble()).toFloat() * 4f) * worldScale
        val ringH = 8f * worldScale
        drawScope.drawOval(
            color = yggHealEmerald.copy(alpha = 0.42f),
            topLeft = Offset(cx - ringW * 0.5f, footSy - ringH * 0.5f),
            size = Size(ringW, ringH)
        )
        for (i in 0 until 8) {
            val phase = ((tSec * 0.9f + i * 0.125f) % 1f)
            val angle = i * (PI.toFloat() * 0.25f) + tSec * 2.2f
            val rx = cos(angle.toDouble()).toFloat() * 18f * worldScale
            val ry = phase * 48f * worldScale
            val alpha = (1f - phase) * 0.88f
            val col = if (i % 2 == 0) yggHealEmerald else yggHealGold
            drawScope.drawRect(
                color = col.copy(alpha = alpha),
                topLeft = Offset(cx + rx - px * 0.5f, footSy - ry - px),
                size = Size(px * 1.4f, px * 1.4f)
            )
        }
    }

    /**
     * Menggambar segel batas merah di perbatasan Neraka bila pemain masih dalam **Timeout Kematian 180 detik**.
     */
    fun drawHellDeathBarrier(
        drawScope: DrawScope,
        controller: HellBattlegroundController,
        world: RealmWorld,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long
    ) {
        if (controller.deathTimeoutRemainingSec <= 0f) return
        val barrierX = (world.zoneBounds.hellEndWorldX - cameraOriginX) * worldScale
        if (barrierX < -40f || barrierX > drawScope.size.width + 40f) return
        val floorSy = (world.spawnY - cameraOriginY) * worldScale
        val barH = 148f * worldScale
        val pulse = 0.45f + 0.25f * sin((elapsedMs * 0.008)).toFloat()
        val w = 10f * worldScale
        drawScope.drawRect(
            color = barrierDark.copy(alpha = 0.55f),
            topLeft = Offset(barrierX - w, floorSy - barH),
            size = Size(w * 2f, barH)
        )
        drawScope.drawRect(
            color = barrierCrimson.copy(alpha = pulse),
            topLeft = Offset(barrierX - w * 0.35f, floorSy - barH),
            size = Size(w * 0.7f, barH)
        )
    }

    private fun drawWizardPersistentBuffRing(
        drawScope: DrawScope,
        controller: HellBattlegroundController,
        worldX: Float,
        worldFootY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val sx = (worldX - cameraOriginX) * worldScale
        if (sx < -80f || sx > drawScope.size.width + 80f) return
        val footSy = (worldFootY - cameraOriginY) * worldScale
        val centerSy = (worldFootY - 26f - cameraOriginY) * worldScale
        val tSec = controller.heroAnimElapsedMs * 0.001f
        val pulse = 1f + 0.06f * sin((tSec * 4.5f).toDouble()).toFloat()

        val hasSovereign = controller.wizSovereignBlessSec > 0f
        val hasAegis = controller.wizAegisBuffSec > 0f
        val hasRegen = controller.wizRegenBuffSec > 0f
        val hasWard = controller.wizManaWardSec > 0f

        val ringW = 42f * pulse * worldScale
        val ringH = 12f * pulse * worldScale
        val baseFill = if (hasSovereign) wizSovereignGoldFill else wizAegisCyanFill
        val baseStroke = if (hasSovereign) wizSovereignGoldRing else if (hasAegis) wizAegisCyanRing else if (hasRegen) wizRegenEmeraldRing else wizManaWardIceRing

        // Subtle glowing oval directly under the hero's feet
        drawScope.drawOval(
            color = baseFill,
            topLeft = Offset(sx - ringW * 0.5f, footSy - ringH * 0.5f),
            size = Size(ringW, ringH)
        )
        drawScope.drawOval(
            color = baseStroke,
            topLeft = Offset(sx - ringW * 0.5f, footSy - ringH * 0.5f),
            size = Size(ringW, ringH),
            style = auraStrokeThin
        )

        // Inner body ward / sovereign halo
        if (hasWard || hasSovereign) {
            val haloR = (if (hasSovereign) 30f else 24f) * pulse * worldScale
            drawScope.drawCircle(
                color = if (hasSovereign) wizSovereignGoldRing else wizManaWardIceRing,
                radius = haloR,
                center = Offset(sx, centerSy),
                style = auraStrokeThin
            )
        }

        // Rotating arcane/gold pixel motes around hero (zero allocation)
        val px = maxOf(2f, 2.5f * worldScale)
        val moteCount = 4 + (if (hasSovereign) 2 else 0)
        for (i in 0 until moteCount) {
            val ang = tSec * 2.4f + i * (PI.toFloat() * 2f / moteCount)
            val rx = cos(ang.toDouble()).toFloat() * 24f * worldScale
            val ry = sin(ang.toDouble()).toFloat() * 7f * worldScale
            val col = when {
                hasSovereign && i % 2 == 0 -> wizSovereignGoldRing
                hasRegen && i % 3 == 1 -> wizRegenEmeraldRing
                hasAegis -> wizAegisCyanRing
                else -> wizManaWardIceRing
            }
            drawScope.drawRect(
                color = col,
                topLeft = Offset(sx + rx - px * 0.5f, footSy - 6f * worldScale + ry - px * 0.5f),
                size = Size(px, px)
            )
        }
    }

    private fun drawChargeAura(
        drawScope: DrawScope,
        worldX: Float,
        worldFootY: Float,
        chargeRatio: Float,
        activeForm: HellHeroForm,
        elapsedMs: Long,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val tSec = elapsedMs * 0.001f
        val cx = (worldX - cameraOriginX) * worldScale
        val cy = (worldFootY - 26f - cameraOriginY) * worldScale
        val pulse = 1f + 0.09f * sin((tSec * 14f).toDouble()).toFloat()
        val isMax = chargeRatio >= 0.98f
        val flashOn = isMax && ((elapsedMs / 80L) % 2L == 0L)
        val outerColor = when {
            flashOn -> chargeMaxFlash
            activeForm == HellHeroForm.HELL_KNIGHT -> chargeGoldOuter
            activeForm == HellHeroForm.ARCANE_WIZARD -> wizAegisCyanFill
            activeForm == HellHeroForm.ADVENTURER -> wizRegenEmeraldRing.copy(alpha = 0.30f)
            else -> chargeVioletOuter
        }
        val innerColor = when {
            flashOn -> chargeMaxFlash
            activeForm == HellHeroForm.HELL_KNIGHT -> chargeGoldInner
            activeForm == HellHeroForm.ARCANE_WIZARD -> wizAegisCyanRing
            activeForm == HellHeroForm.ADVENTURER -> wizRegenEmeraldRing
            else -> chargeVioletInner
        }
        val sparkColor = when {
            isMax -> chargeMaxFlash
            activeForm == HellHeroForm.HELL_KNIGHT -> chargeGoldSpark
            activeForm == HellHeroForm.ARCANE_WIZARD -> wizManaWardIceRing
            activeForm == HellHeroForm.ADVENTURER -> wizRegenEmeraldRing
            else -> chargeVioletSpark
        }

        val outerR = (18f + chargeRatio * 18f) * pulse * worldScale
        val innerR = (12f + chargeRatio * 11f) * pulse * worldScale
        drawScope.drawCircle(color = outerColor, radius = outerR, center = Offset(cx, cy))
        drawScope.drawCircle(color = innerColor, radius = outerR, center = Offset(cx, cy), style = chargeStrokeThin)
        drawScope.drawCircle(color = innerColor, radius = innerR, center = Offset(cx, cy), style = chargeStrokeThick)

        val px = maxOf(2.2f, 2.6f * worldScale)
        val footSy = (worldFootY - cameraOriginY) * worldScale
        for (i in 0 until 6) {
            val phase = (tSec * 1.6f + i * 0.167f) % 1f
            val angle = i * (PI.toFloat() / 3f) + tSec * 3.4f
            val rx = cos(angle.toDouble()).toFloat() * (14f + chargeRatio * 12f) * worldScale
            val ry = phase * (38f + chargeRatio * 20f) * worldScale
            val sparkAlpha = (1f - phase) * (0.55f + 0.45f * chargeRatio)
            drawScope.drawRect(
                color = sparkColor.copy(alpha = sparkAlpha),
                topLeft = Offset(cx + rx - px * 0.5f, footSy - ry - px),
                size = Size(px, px)
            )
        }
    }

    private fun drawKnockbackTrail(
        drawScope: DrawScope,
        worldX: Float,
        worldCenterY: Float,
        knockbackVx: Float,
        actorHalfWidth: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val sx = (worldX - cameraOriginX) * worldScale
        val sy = (worldCenterY - cameraOriginY) * worldScale
        if (sx < -64f || sx > drawScope.size.width + 64f) return
        val trailDir = if (knockbackVx >= 0f) -1f else 1f
        val ringR = (actorHalfWidth + 8f) * worldScale
        drawScope.drawCircle(
            color = knockbackRingColor,
            radius = ringR,
            center = Offset(sx, sy),
            style = chargeStrokeThin
        )
        val strokeW = maxOf(2f, 2.4f * worldScale)
        for (i in 0 until 3) {
            val offsetY = (i - 1) * 10f * worldScale
            val startX = sx + trailDir * (actorHalfWidth * 0.6f + i * 4f) * worldScale
            val len = (20f + (2 - i) * 7f) * worldScale
            drawScope.drawLine(
                color = knockbackStreakColor,
                start = Offset(startX, sy + offsetY),
                end = Offset(startX + trailDir * len, sy + offsetY),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }
    }

    private fun drawHexSlowRing(
        drawScope: DrawScope,
        worldX: Float,
        worldFootY: Float,
        halfWidth: Float,
        hasPoison: Boolean,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long
    ) {
        val sx = (worldX - cameraOriginX) * worldScale
        val footSy = (worldFootY - cameraOriginY) * worldScale
        val pulse = 1f + 0.07f * sin((elapsedMs * 0.007)).toFloat()
        val ringW = maxOf(30f, halfWidth * 2.2f) * pulse * worldScale
        val ringH = 10f * pulse * worldScale
        if (sx + ringW < -16f || sx - ringW > drawScope.size.width + 16f) return
        val topLeft = Offset(sx - ringW * 0.5f, footSy - ringH * 0.5f)
        val ringSize = Size(ringW, ringH)
        drawScope.drawOval(color = hexSlowFill, topLeft = topLeft, size = ringSize)
        drawScope.drawOval(color = hexSlowRing, topLeft = topLeft, size = ringSize, style = auraStrokeThin)
        if (hasPoison) {
            val innerW = ringW * 0.70f
            val innerH = ringH * 0.65f
            drawScope.drawOval(
                color = hexPoisonRing,
                topLeft = Offset(sx - innerW * 0.5f, footSy - innerH * 0.5f),
                size = Size(innerW, innerH),
                style = auraStrokeThin
            )
        }
    }

    private fun resolveEnemyClipName(enemy: HellEnemyEntity): String = when (enemy.kind) {
        HellEnemyKind.SKELETON -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.REACT -> "react"
            HellEnemyAiState.ATTACK -> "attack"
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL, HellEnemyAiState.JUMPING -> "walk"
            else -> "idle"
        }
        HellEnemyKind.FIRE_WORM -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> "attack"
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL, HellEnemyAiState.JUMPING -> "walk"
            else -> "idle"
        }
        HellEnemyKind.MIMIC -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.OPENING -> "opening"
            HellEnemyAiState.TRANSFORM -> "transform"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> if (enemy.activeSkillIndex == 1) "attack2" else "attack1"
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL, HellEnemyAiState.JUMPING -> "walk"
            HellEnemyAiState.IDLE -> if (enemy.isDisguisedChest) "idle_closed" else "idle"
            else -> "idle"
        }
        HellEnemyKind.EVIL_WIZARD -> when {
            enemy.aiState == HellEnemyAiState.DEAD -> "death"
            enemy.aiState == HellEnemyAiState.HURT -> "hurt"
            enemy.vy > 20f -> "fall"
            enemy.aiState == HellEnemyAiState.JUMPING -> if (enemy.stateTimerSec < enemy.leapDurationSec * 0.5f) "jump" else "fall"
            enemy.aiState == HellEnemyAiState.ATTACK -> if (enemy.activeSkillIndex == 1) "attack2" else "attack1"
            enemy.aiState == HellEnemyAiState.CHASE || enemy.aiState == HellEnemyAiState.PATROL -> "run"
            else -> "idle"
        }
        HellEnemyKind.DEMON_LORD -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> "cleave"
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL -> "walk"
            else -> "idle"
        }
        HellEnemyKind.UNDEAD_EXECUTIONER -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.SUMMON -> "summon"
            HellEnemyAiState.ATTACK -> if (enemy.activeSkillIndex == 1) "skill" else "attack"
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL, HellEnemyAiState.TELEGRAPH -> "idle2"
            else -> "idle"
        }
        HellEnemyKind.REAPER_WRAITH -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.REACT -> "appear"
            else -> "idle"
        }
        HellEnemyKind.NECROMANCER -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.SUMMON -> "summon"
            HellEnemyAiState.ATTACK -> if (enemy.activeSkillIndex == 1) "attack2" else "attack1"
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL -> "walk"
            else -> "idle"
        }
        HellEnemyKind.GOBLIN -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> when (enemy.attackVariant) {
                1 -> "attack2"
                2 -> "attack3"
                else -> "attack"
            }
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL -> "run"
            else -> "idle"
        }
        HellEnemyKind.MUSHROOM -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> when (enemy.attackVariant) {
                1 -> "attack2"
                2 -> "attack3"
                else -> "attack"
            }
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL -> "run"
            else -> "idle"
        }
        HellEnemyKind.FLYING_EYE -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> when (enemy.attackVariant) {
                1 -> "attack2"
                2 -> "attack3"
                else -> "attack"
            }
            else -> "flight"
        }
        HellEnemyKind.MINOTAUR -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> "attack"
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL -> "walk"
            else -> "idle"
        }
        HellEnemyKind.GORGON -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> if (enemy.activeSkillIndex == 1) {
                "special"
            } else {
                when (enemy.attackVariant) {
                    1 -> "attack2"
                    2 -> "attack3"
                    else -> "attack"
                }
            }
            HellEnemyAiState.CHASE -> "run"
            HellEnemyAiState.PATROL -> "walk"
            else -> if ((enemy.animElapsedMs / 3_500L) % 2L == 1L) "idle2" else "idle"
        }
        HellEnemyKind.KITSUNE -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.JUMPING, HellEnemyAiState.BLINK -> "jump"
            HellEnemyAiState.ATTACK -> when (enemy.attackVariant) {
                1 -> "attack2"
                2 -> "attack3"
                else -> "attack"
            }
            HellEnemyAiState.CHASE -> "run"
            HellEnemyAiState.PATROL -> "walk"
            else -> if ((enemy.animElapsedMs / 3_500L) % 2L == 1L) "idle2" else "idle"
        }
        HellEnemyKind.FROST_GUARDIAN -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> "attack"
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL -> "walk"
            else -> "idle"
        }
        HellEnemyKind.SLIME -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> "attack"
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL -> "walk"
            else -> "idle"
        }
        HellEnemyKind.BAT -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> if (enemy.stunRemainingSec > 0.25f) "fall" else "fly_to_fall"
            HellEnemyAiState.ATTACK -> "attack"
            else -> "fly"
        }
        HellEnemyKind.RAT -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> "attack"
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL -> "run"
            else -> "idle"
        }
        HellEnemyKind.KARASU_TENGU,
        HellEnemyKind.YAMABUSHI_TENGU -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.JUMPING -> "jump"
            HellEnemyAiState.ATTACK -> when (enemy.attackVariant) {
                1 -> "attack2"
                2 -> "attack3"
                else -> "attack1"
            }
            HellEnemyAiState.CHASE -> "run"
            HellEnemyAiState.PATROL -> "walk"
            else -> if ((enemy.animElapsedMs / 3_500L) % 2L == 1L) "idle2" else "idle"
        }
        HellEnemyKind.FALLEN_KING -> when {
            enemy.aiState == HellEnemyAiState.DEAD -> "death"
            enemy.aiState == HellEnemyAiState.HURT -> "hurt"
            enemy.aiState == HellEnemyAiState.JUMPING -> if (enemy.vy <= 0f) "jump" else "fall"
            enemy.aiState == HellEnemyAiState.ATTACK -> when (enemy.attackVariant) {
                1 -> "attack2"
                2 -> "attack3"
                else -> "attack1"
            }
            enemy.aiState == HellEnemyAiState.CHASE || enemy.aiState == HellEnemyAiState.PATROL -> "run"
            else -> "idle"
        }
        HellEnemyKind.MINOTAUR_WARLORD -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> "attack"
            HellEnemyAiState.CHASE, HellEnemyAiState.PATROL -> "walk"
            else -> "idle"
        }
        HellEnemyKind.GORGON_QUEEN -> when (enemy.aiState) {
            HellEnemyAiState.DEAD -> "death"
            HellEnemyAiState.HURT -> "hurt"
            HellEnemyAiState.ATTACK -> if (enemy.activeSkillIndex == 1) {
                "special"
            } else {
                when (enemy.attackVariant) {
                    1 -> "attack2"
                    2 -> "attack3"
                    else -> "attack"
                }
            }
            HellEnemyAiState.CHASE -> "run"
            HellEnemyAiState.PATROL -> "walk"
            else -> if ((enemy.animElapsedMs / 3_500L) % 2L == 1L) "idle2" else "idle"
        }
    }

    private fun drawActorFrame(
        drawScope: DrawScope,
        sheet: LoadedHellActorSheet,
        clipName: String,
        elapsedMs: Long,
        worldX: Float,
        worldFootY: Float,
        drawScale: Float,
        facingRight: Boolean,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        alpha: Float,
        colorFilter: ColorFilter? = null
    ) {
        val clip = sheet[clipName] ?: sheet["idle"] ?: sheet.clips.values.firstOrNull() ?: return
        val rawIdx = ((elapsedMs * clip.fps) / 1_000f).toInt().coerceAtLeast(0)
        val frameIdx = if (clip.loop) rawIdx % clip.frameCount else rawIdx.coerceAtMost(clip.frameCount - 1)

        val dstW = (sheet.frameWidth * drawScale * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (sheet.frameHeight * drawScale * worldScale).roundToInt().coerceAtLeast(1)
        val sx = (worldX - cameraOriginX) * worldScale
        val footSy = (worldFootY - cameraOriginY) * worldScale
        if (sx + dstW < -32f || sx - dstW > drawScope.size.width + 32f) return

        val footRatio = sheet.footY.toFloat() / sheet.frameHeight.toFloat()
        val dstLeft = (sx - dstW * 0.5f).roundToInt()
        val dstTop = (footSy - dstH * footRatio).roundToInt()
        val srcOffset = IntOffset(frameIdx * sheet.frameWidth, clip.row * sheet.frameHeight)
        val srcSize = IntSize(sheet.frameWidth, sheet.frameHeight)

        if (facingRight) {
            drawScope.drawImage(
                image = sheet.sheet,
                srcOffset = srcOffset,
                srcSize = srcSize,
                dstOffset = IntOffset(dstLeft, dstTop),
                dstSize = IntSize(dstW, dstH),
                alpha = alpha,
                colorFilter = colorFilter,
                filterQuality = FilterQuality.None
            )
        } else {
            drawScope.withTransform({
                scale(scaleX = -1f, scaleY = 1f, pivot = Offset(sx, footSy))
            }) {
                drawImage(
                    image = sheet.sheet,
                    srcOffset = srcOffset,
                    srcSize = srcSize,
                    dstOffset = IntOffset(dstLeft, dstTop),
                    dstSize = IntSize(dstW, dstH),
                    alpha = alpha,
                    colorFilter = colorFilter,
                    filterQuality = FilterQuality.None
                )
            }
        }
    }

    private fun drawVfxStrip(
        drawScope: DrawScope,
        strip: LoadedBossVfxStrip,
        worldX: Float,
        worldY: Float,
        scale: Float,
        facingRight: Boolean,
        elapsedSec: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        reduceFlashing: Boolean
    ) {
        val fps = if (reduceFlashing) (strip.fps * 0.65f).coerceAtLeast(5f) else strip.fps
        val frameIdx = ((elapsedSec * fps).toInt().coerceAtLeast(0)) % strip.frameCount
        val dstW = (strip.frameWidth * scale * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (strip.frameHeight * scale * worldScale).roundToInt().coerceAtLeast(1)
        val cx = (worldX - cameraOriginX) * worldScale
        val cy = (worldY - cameraOriginY) * worldScale
        if (cx + dstW * 0.5f < -24f || cx - dstW * 0.5f > drawScope.size.width + 24f) return

        val dstLeft = (cx - dstW * 0.5f).roundToInt()
        val dstTop = (cy - dstH * 0.5f).roundToInt()
        val srcOffset = IntOffset(frameIdx * strip.frameWidth, 0)
        val srcSize = IntSize(strip.frameWidth, strip.frameHeight)
        val alpha = if (reduceFlashing) 0.78f else 0.96f

        if (facingRight) {
            drawScope.drawImage(
                image = strip.sheet,
                srcOffset = srcOffset,
                srcSize = srcSize,
                dstOffset = IntOffset(dstLeft, dstTop),
                dstSize = IntSize(dstW, dstH),
                alpha = alpha,
                filterQuality = FilterQuality.None
            )
        } else {
            drawScope.withTransform({
                scale(scaleX = -1f, scaleY = 1f, pivot = Offset(cx, cy))
            }) {
                drawImage(
                    image = strip.sheet,
                    srcOffset = srcOffset,
                    srcSize = srcSize,
                    dstOffset = IntOffset(dstLeft, dstTop),
                    dstSize = IntSize(dstW, dstH),
                    alpha = alpha,
                    filterQuality = FilterQuality.None
                )
            }
        }
    }

    private fun drawPixelExplodeScatter(
        drawScope: DrawScope,
        controller: HellBattlegroundController,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val norm = 1f - (controller.morphAnimRemainingSec / controller.morphAnimTotalSec.coerceAtLeast(0.1f)).coerceIn(0f, 1f)
        val spread = if (norm < 0.5f) norm * 2f else (1f - norm) * 2f
        val cx = (controller.morphBurstX - cameraOriginX) * worldScale
        val cy = (controller.morphBurstY - 26f - cameraOriginY) * worldScale
        val accent = Color(controller.activeForm.accentColorArgb)
        val px = maxOf(2.5f, 3.2f * worldScale)

        for (i in 0 until 20) {
            val angle = i * (PI.toFloat() * 2f / 20f) + norm * 2.2f
            val radius = (10f + (i % 4) * 11f) * spread * worldScale
            val x = cx + cos(angle.toDouble()).toFloat() * radius
            val y = cy + sin(angle.toDouble()).toFloat() * radius * 0.85f
            val col = when (i % 3) {
                0 -> accent
                1 -> Color.White
                else -> Color(0xFFFF6E40)
            }
            drawScope.drawRect(
                color = col.copy(alpha = (1f - norm * 0.35f).coerceIn(0.25f, 1f)),
                topLeft = Offset(x - px * 0.5f, y - px * 0.5f),
                size = Size(px, px)
            )
        }
    }

    private fun drawEntityStatusAuras(
        drawScope: DrawScope,
        worldX: Float,
        worldFootY: Float,
        halfWidth: Float,
        heightPx: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        isOverdrive: Boolean,
        isHaste: Boolean,
        isFortify: Boolean,
        isEnrage: Boolean,
        isBurn: Boolean,
        isPoison: Boolean,
        isCurse: Boolean,
        isSlow: Boolean,
        isStun: Boolean
    ) {
        if (!isOverdrive && !isHaste && !isFortify && !isEnrage &&
            !isBurn && !isPoison && !isCurse && !isSlow && !isStun
        ) {
            return
        }
        val sx = (worldX - cameraOriginX) * worldScale
        if (sx < -64f || sx > drawScope.size.width + 64f) return
        val footSy = (worldFootY - cameraOriginY) * worldScale
        val centerSy = (worldFootY - heightPx * 0.48f - cameraOriginY) * worldScale
        val tSec = elapsedMs * 0.001f
        val px = maxOf(2f, 2.4f * worldScale)

        // 1. OVERDRIVE / HASTE: aura emas-violet menyala & percikan cepat
        if (isOverdrive || isHaste) {
            val pulse = 1f + 0.09f * sin((tSec * 10f).toDouble()).toFloat()
            val auraR = (halfWidth + (if (isOverdrive) 13f else 8f)) * pulse * worldScale
            if (isOverdrive) {
                drawScope.drawCircle(color = chargeGoldOuter, radius = auraR, center = Offset(sx, centerSy))
                drawScope.drawCircle(color = statusOverdriveGold, radius = auraR, center = Offset(sx, centerSy), style = chargeStrokeThick)
                drawScope.drawCircle(color = statusOverdriveViolet, radius = auraR * 0.78f, center = Offset(sx, centerSy), style = chargeStrokeThin)
            } else {
                drawScope.drawCircle(color = statusHasteSpark, radius = auraR, center = Offset(sx, centerSy), style = chargeStrokeThin)
            }
            val sparkCount = if (isOverdrive) 6 else 4
            for (i in 0 until sparkCount) {
                val phase = (tSec * 1.9f + i / sparkCount.toFloat()) % 1f
                val angle = i * (PI.toFloat() * 2f / sparkCount) + tSec * 4.0f
                val rx = cos(angle.toDouble()).toFloat() * (halfWidth + 8f) * worldScale
                val ry = phase * (heightPx * 0.9f) * worldScale
                val col = if (isOverdrive) {
                    if (i % 2 == 0) statusOverdriveGold else statusOverdriveViolet
                } else {
                    statusHasteSpark
                }
                drawScope.drawRect(
                    color = col.copy(alpha = (1f - phase) * 0.9f),
                    topLeft = Offset(sx + rx - px * 0.5f, footSy - ry - px),
                    size = Size(px, px)
                )
            }
        }

        // 2. ENRAGED: cincin api merah menyala + bara naik
        if (isEnrage) {
            val pulse = 1f + 0.08f * sin((tSec * 9f).toDouble()).toFloat()
            val ringR = (halfWidth + 9f) * pulse * worldScale
            drawScope.drawCircle(color = statusEnrageFill, radius = ringR, center = Offset(sx, centerSy))
            drawScope.drawCircle(color = statusEnrageRing, radius = ringR, center = Offset(sx, centerSy), style = chargeStrokeThick)
            for (i in 0 until 4) {
                val phase = (tSec * 1.5f + i * 0.25f) % 1f
                val rx = cos((i * 1.57f + tSec * 2.5f).toDouble()).toFloat() * halfWidth * worldScale
                val ry = phase * heightPx * 0.75f * worldScale
                drawScope.drawRect(
                    color = statusEnrageRing.copy(alpha = 1f - phase),
                    topLeft = Offset(sx + rx - px * 0.5f, footSy - ry - px),
                    size = Size(px, px)
                )
            }
        }

        // 3. FORTIFY / AEGIS: perisai hex cyan-emas
        if (isFortify) {
            val shieldR = (halfWidth + 7f) * worldScale
            drawScope.drawCircle(color = statusFortifyFill, radius = shieldR, center = Offset(sx, centerSy))
            drawScope.drawCircle(color = statusFortifyRing, radius = shieldR, center = Offset(sx, centerSy), style = chargeStrokeThin)
        }

        // 4. BURN: bara api naik
        if (isBurn) {
            for (i in 0 until 5) {
                val phase = (tSec * 1.45f + i * 0.20f) % 1f
                val rx = sin((tSec * 4.5f + i * 1.7f).toDouble()).toFloat() * (halfWidth * 0.85f) * worldScale
                val ry = phase * (heightPx * 0.82f) * worldScale
                val col = if (i % 2 == 0) statusBurnEmber else statusBurnCore
                drawScope.drawRect(
                    color = col.copy(alpha = (1f - phase) * 0.92f),
                    topLeft = Offset(sx + rx - px * 0.5f, footSy - ry - px),
                    size = Size(px * 1.15f, px * 1.15f)
                )
            }
        }

        // 5. POISON: gelembung racun hijau naik
        if (isPoison) {
            for (i in 0 until 4) {
                val phase = (tSec * 1.15f + i * 0.25f) % 1f
                val rx = cos((tSec * 3.1f + i * 1.6f).toDouble()).toFloat() * (halfWidth * 0.78f) * worldScale
                val ry = phase * (heightPx * 0.75f) * worldScale
                drawScope.drawCircle(
                    color = statusPoisonBubble.copy(alpha = (1f - phase) * 0.88f),
                    radius = px * 0.75f,
                    center = Offset(sx + rx, footSy - ry - px)
                )
            }
        }

        // 6. CURSE / ARMOR BREAK: 4 berlian hex ungu-cyan mengorbit
        if (isCurse) {
            val orbitR = (halfWidth + 7f) * worldScale
            for (i in 0 until 4) {
                val ang = tSec * 3.2f + i * (PI.toFloat() * 0.5f)
                val ox = sx + cos(ang.toDouble()).toFloat() * orbitR
                val oy = centerSy + sin(ang.toDouble()).toFloat() * orbitR * 0.45f
                val col = if (i % 2 == 0) statusCurseDiamond else statusCurseCyan
                drawScope.drawRect(
                    color = col,
                    topLeft = Offset(ox - px * 0.65f, oy - px * 0.65f),
                    size = Size(px * 1.3f, px * 1.3f)
                )
            }
        }

        // 7. SLOW: belenggu frost-violet di kaki
        if (isSlow) {
            val shackleW = maxOf(22f, halfWidth * 1.9f) * worldScale
            val shackleH = 6.5f * worldScale
            drawScope.drawOval(
                color = statusSlowFrost,
                topLeft = Offset(sx - shackleW * 0.5f, footSy - shackleH * 0.5f),
                size = Size(shackleW, shackleH),
                style = chargeStrokeThin
            )
        }

        // 8. STUN: 3 bintang emas mengorbit di atas kepala
        if (isStun) {
            val headSy = (worldFootY - heightPx - 6f - cameraOriginY) * worldScale
            val orbitRx = 11f * worldScale
            val orbitRy = 3.5f * worldScale
            for (i in 0 until 3) {
                val ang = tSec * 6.0f + i * (PI.toFloat() * 2f / 3f)
                val ox = sx + cos(ang.toDouble()).toFloat() * orbitRx
                val oy = headSy + sin(ang.toDouble()).toFloat() * orbitRy
                drawScope.drawRect(
                    color = statusStunStar,
                    topLeft = Offset(ox - px * 0.7f, oy - px * 0.7f),
                    size = Size(px * 1.4f, px * 1.4f)
                )
            }
        }
    }

    private fun drawEnemyStatusTags(
        drawScope: DrawScope,
        enemy: HellEnemyEntity,
        worldTopY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val hasEnr = enemy.buffEnrageSec > 0f
        val hasDef = enemy.buffFortifySec > 0f
        val hasBrn = enemy.burnRemainingSec > 0f
        val hasPsn = enemy.poisonRemainingSec > 0f
        val hasBrk = enemy.armorShredRemainingSec > 0f
        val hasSlw = enemy.slowRemainingSec > 0f
        val hasStn = enemy.stunRemainingSec > 0f
        val tagCount = (if (hasEnr) 1 else 0) +
            (if (hasDef) 1 else 0) +
            (if (hasBrn) 1 else 0) +
            (if (hasPsn) 1 else 0) +
            (if (hasBrk) 1 else 0) +
            (if (hasSlw) 1 else 0) +
            (if (hasStn) 1 else 0)
        if (tagCount == 0) return

        val sx = (enemy.x - cameraOriginX) * worldScale
        if (sx < -64f || sx > drawScope.size.width + 64f) return
        val sy = (worldTopY - cameraOriginY) * worldScale
        val uiScale = worldScale.coerceIn(1.1f, 2.5f)
        val pillW = 22f * uiScale
        val pillH = 11f * uiScale
        val gap = 2.5f * uiScale
        val totalW = tagCount * pillW + (tagCount - 1) * gap
        val textPx = 7.5f * uiScale
        statusTagTextPaint.textSize = textPx

        drawScope.drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            var cursorX = sx - totalW * 0.5f
            val top = sy - pillH
            if (hasEnr) {
                drawNativeStatusPill(native, cursorX, top, pillW, pillH, textPx, "ENR", 0xFFFF5260.toInt())
                cursorX += pillW + gap
            }
            if (hasDef) {
                drawNativeStatusPill(native, cursorX, top, pillW, pillH, textPx, "DEF", 0xFF7CE8FF.toInt())
                cursorX += pillW + gap
            }
            if (hasBrn) {
                drawNativeStatusPill(native, cursorX, top, pillW, pillH, textPx, "BRN", 0xFFFF9A44.toInt())
                cursorX += pillW + gap
            }
            if (hasPsn) {
                drawNativeStatusPill(native, cursorX, top, pillW, pillH, textPx, "PSN", 0xFF9DF06A.toInt())
                cursorX += pillW + gap
            }
            if (hasBrk) {
                drawNativeStatusPill(native, cursorX, top, pillW, pillH, textPx, "BRK", 0xFFFFD644.toInt())
                cursorX += pillW + gap
            }
            if (hasSlw) {
                drawNativeStatusPill(native, cursorX, top, pillW, pillH, textPx, "SLW", 0xFFC87CFF.toInt())
                cursorX += pillW + gap
            }
            if (hasStn) {
                drawNativeStatusPill(native, cursorX, top, pillW, pillH, textPx, "STN", 0xFFFFE45C.toInt())
            }
        }
    }

    private fun drawNativeStatusPill(
        native: android.graphics.Canvas,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        textPx: Float,
        tag: String,
        colorInt: Int
    ) {
        val right = left + width
        val bottom = top + height
        native.drawRect(left, top, right, bottom, statusTagBgPaint)
        statusTagBorderPaint.color = colorInt
        native.drawRect(left, top, right, bottom, statusTagBorderPaint)
        statusTagTextPaint.color = colorInt
        native.drawText(tag, left + width * 0.5f, bottom - (height - textPx) * 0.45f, statusTagTextPaint)
    }

    private fun drawMiniHpBar(
        drawScope: DrawScope,
        worldX: Float,
        worldTopY: Float,
        ratio: Float,
        widthWorld: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val w = widthWorld * worldScale
        val h = maxOf(4f, 4.5f * worldScale)
        val sx = (worldX - cameraOriginX) * worldScale - w * 0.5f
        val sy = (worldTopY - cameraOriginY) * worldScale
        drawScope.drawRect(hpBorderColor, Offset(sx - 1.5f, sy - 1.5f), Size(w + 3f, h + 3f))
        drawScope.drawRect(hpBgColor, Offset(sx, sy), Size(w, h))
        drawScope.drawRect(hpFillColor, Offset(sx, sy), Size(w * ratio, h))
    }

    @Suppress("UNUSED_PARAMETER")
    private fun drawFloatingTexts(
        drawScope: DrawScope,
        controller: HellBattlegroundController,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long
    ) {
        var anyActive = false
        for (i in controller.floatingTexts.indices) {
            if (controller.floatingTexts[i].active) {
                anyActive = true
                break
            }
        }
        if (!anyActive) return

        drawScope.drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            for (i in controller.floatingTexts.indices) {
                val ft = controller.floatingTexts[i]
                if (!ft.active) continue
                val sx = (ft.x - cameraOriginX) * worldScale
                val sy = (ft.y - cameraOriginY) * worldScale
                val alpha = ((1f - (ft.elapsedSec / ft.durationSec).coerceIn(0f, 1f)) * 255f).roundToInt().coerceIn(0, 255)
                val textPx = (if (ft.isCrit) 13.5f else 11f) * worldScale.coerceIn(1.2f, 2.8f)
                textStrokePaint.textSize = textPx
                textStrokePaint.alpha = alpha
                textFillPaint.textSize = textPx
                textFillPaint.color = ft.colorArgb.toInt()
                textFillPaint.alpha = alpha
                native.drawText(ft.text, sx, sy, textStrokePaint)
                native.drawText(ft.text, sx, sy, textFillPaint)
            }
        }
    }
}
