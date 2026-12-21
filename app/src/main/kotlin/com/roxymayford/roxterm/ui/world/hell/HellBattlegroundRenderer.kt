package com.roxymayford.roxterm.ui.world.hell

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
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
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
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

    // Reusable buffers & paints untuk Ruang Tahta 1v1 Fallen King, Portal, & Perisai Kebal Boss (nol alokasi 60 Hz)
    private val reusablePath = Path()
    private val reusableHexPath = Path()
    private val kebalLabels = Array(61) { "KEBAL ${it}s" }
    private val plaqueBgPaint = Paint().apply {
        style = Paint.Style.FILL
        color = 0xE8100718.toInt()
    }
    private val plaqueBorderPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
    }
    private val plaqueTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val strokeThin15 = Stroke(width = 1.6f)
    private val strokeMed22 = Stroke(width = 2.4f)
    private val strokeThick36 = Stroke(width = 3.8f)
    private var cachedPortalStrokeWidth = 7f
    private var cachedPortalStroke = Stroke(width = 7f)

    // Palet Katedral Obsidian-Emas Ruang Tahta 1v1 Fallen King
    private val throneVaultDeep = Color(0xFF0A0614)
    private val throneVaultUpper = Color(0xFF130B24)
    private val throneVaultMid = Color(0xFF1C0F2E)
    private val throneVaultCrimsonWash = Color(0xFF2B0E20)
    private val throneWallStone = Color(0xFF171022)
    private val throneColumnFace = Color(0xFF241A34)
    private val throneColumnHighlight = Color(0xFF392B4F)
    private val throneColumnShadow = Color(0xFF0E0918)
    private val throneGold = Color(0xFFD9A83B)
    private val throneGoldBright = Color(0xFFFFD866)
    private val throneGoldDim = Color(0xFF8C6822)
    private val throneCrimson = Color(0xFFB8223A)
    private val throneCrimsonBright = Color(0xFFFF4658)
    private val throneCrimsonVelvet = Color(0xFF7D1428)
    private val throneCrimsonDark = Color(0xFF3B0916)
    private val throneGlassTop = Color(0xFF3E2258)
    private val throneGlassMid = Color(0xFF7A2848)
    private val throneGlassCore = Color(0xFFD48844)
    private val throneCandleGlow = Color(0xFFFFBE55)
    private val throneCandleCore = Color(0xFFFFF4C8)

    // Palet Portal Tahta & Dinding Segel 1v1
    private val portalGoldOuter = Color(0xFFFFD24C)
    private val portalCrimsonInner = Color(0xFFE62E48)
    private val portalCoreWarm = Color(0xFFFFF0A8)
    private val portalEmeraldOuter = Color(0xFF42E892)
    private val portalEmeraldInner = Color(0xFF1FA674)
    private val portalEmeraldCore = Color(0xFFC8FFE0)
    private val sealedWallDark = Color(0xFF260510)
    private val sealedWallCrimson = Color(0xFFFF3652)
    private val sealedWallGold = Color(0xFFFFC852)

    // Palet Perisai Kebal Boss (color-matched), Aura Phase 2, & Lingkaran Summon 30%
    private val shieldDemonOuter = Color(0xFFFF7A24)
    private val shieldDemonInner = Color(0xFFFFD066)
    private val shieldExecOuter = Color(0xFF38D8FF)
    private val shieldExecInner = Color(0xFFA8F6FF)
    private val shieldFrostOuter = Color(0xFF5CE0FF)
    private val shieldFrostInner = Color(0xFFE6FAFF)
    private val shieldKingOuter = Color(0xFFFFD24C)
    private val shieldKingInner = Color(0xFFFF4658)
    private val phaseTwoAuraCrimson = Color(0xFFFF4658)
    private val summonAllyCrimson = Color(0xFFE82E4C)
    private val summonAllyGold = Color(0xFFFFD24C)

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
                // (FALLEN_KING utama memakai Top Boss HP Bar; ally summon 30% tetap menampilkan mini HP bar)
                val showMiniHp = e.isAlive &&
                    !e.isDisguisedChest &&
                    e.kind != HellEnemyKind.DEMON_LORD &&
                    e.kind != HellEnemyKind.UNDEAD_EXECUTIONER &&
                    e.kind != HellEnemyKind.FROST_GUARDIAN &&
                    (e.kind != HellEnemyKind.FALLEN_KING || e.isSummonedBossAlly) &&
                    e.hp < e.maxHp
                if (showMiniHp) {
                    drawMiniHpBar(
                        drawScope = drawScope,
                        worldX = e.x,
                        worldTopY = e.y - e.kind.heightPx - 8f,
                        ratio = (e.hp / e.maxHp).coerceIn(0f, 1f),
                        widthWorld = when (e.kind) {
                            HellEnemyKind.DEMON_LORD,
                            HellEnemyKind.UNDEAD_EXECUTIONER,
                            HellEnemyKind.FROST_GUARDIAN,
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

                // Aura Phase 2 Enraged di bawah kaki boss yang memasuki fase 2!
                if (e.isAlive && e.phaseTwoTriggered && isMajorBossKind(e.kind)) {
                    drawBossPhaseTwoAura(
                        drawScope = drawScope,
                        enemy = e,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        worldScale = worldScale,
                        elapsedMs = elapsedMs,
                        reduceFlashing = reduceFlashing
                    )
                }

                // Lingkaran sihir crimson-gold di bawah boss sekutu hasil Summon Royal Decree 30% Fallen King!
                if (e.isAlive && e.isSummonedBossAlly) {
                    drawSummonedBossAllyCircle(
                        drawScope = drawScope,
                        enemy = e,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        worldScale = worldScale,
                        elapsedMs = elapsedMs,
                        reduceFlashing = reduceFlashing
                    )
                }

                // Perisai energi heksagonal + dome + badge "KEBAL Xs" saat boss sedang kebal!
                if (e.isAlive && e.invulnerableSec > 0f) {
                    drawBossInvulnerabilityShield(
                        drawScope = drawScope,
                        enemy = e,
                        showMiniHp = showMiniHp,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        worldScale = worldScale,
                        elapsedMs = elapsedMs,
                        reduceFlashing = reduceFlashing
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
     * Menggambar latar interior katedral obsidian-emas **Ruang Tahta 1v1 Fallen King**
     * hanya di dalam rentang `fallenThroneLeftX..fallenThroneRightX`, `row 1..11` (nol alokasi 60 Hz).
     */
    fun drawFallenThroneBackdrop(
        drawScope: DrawScope,
        controller: HellBattlegroundController,
        world: RealmWorld,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val leftX = world.fallenThroneLeftX
        val rightX = world.fallenThroneRightX
        val floorY = world.fallenThroneFloorY
        val topY = RealmLayout.TILE_SIZE.toFloat()

        val sxLeft = (leftX - cameraOriginX) * worldScale
        val sxRight = (rightX - cameraOriginX) * worldScale
        val syTop = (topY - cameraOriginY) * worldScale
        val syFloor = (floorY - cameraOriginY) * worldScale
        if (sxRight < -64f || sxLeft > drawScope.size.width + 64f) return
        if (syFloor < -64f || syTop > drawScope.size.height + 64f) return

        val chamberW = sxRight - sxLeft
        val chamberH = syFloor - syTop
        val tilePx = RealmLayout.TILE_SIZE * worldScale
        val tSec = elapsedMs * 0.001f
        val duelActive = controller.isFallenThroneDuelActive
        val animSpeed = if (reduceFlashing) 0.45f else 1f

        // 1. Lapisan dinding katedral obsidian-senja bertingkat (tanpa alokasi Brush per frame!)
        drawScope.drawRect(
            color = throneVaultDeep,
            topLeft = Offset(sxLeft, syTop),
            size = Size(chamberW, chamberH)
        )
        drawScope.drawRect(
            color = throneVaultUpper.copy(alpha = 0.72f),
            topLeft = Offset(sxLeft, syTop + chamberH * 0.14f),
            size = Size(chamberW, chamberH * 0.86f)
        )
        drawScope.drawRect(
            color = throneVaultMid.copy(alpha = 0.56f),
            topLeft = Offset(sxLeft, syTop + chamberH * 0.42f),
            size = Size(chamberW, chamberH * 0.58f)
        )
        val washAlpha = if (duelActive) 0.46f else 0.28f
        drawScope.drawRect(
            color = throneVaultCrimsonWash.copy(alpha = washAlpha),
            topLeft = Offset(sxLeft, syTop + chamberH * 0.68f),
            size = Size(chamberW, chamberH * 0.32f)
        )

        // 2. Kubah lengkung gotik obsidian-emas (6 bay melintang tx 2..36)
        val bayCount = 6
        val bayW = chamberW / bayCount
        for (i in 0 until bayCount) {
            val bayX0 = sxLeft + i * bayW
            val bayX1 = bayX0 + bayW
            val bayCx = (bayX0 + bayX1) * 0.5f
            val archSpringY = syTop + chamberH * 0.34f
            val archApexY = syTop + chamberH * 0.06f

            // Jendela kaca patri gotik tinggi di tengah tiap bay (lebih redup di bay tengah belakang tahta)
            val winW = bayW * 0.40f
            val winH = chamberH * 0.48f
            val winTop = syTop + chamberH * 0.18f
            val winLeft = bayCx - winW * 0.5f
            val winAlpha = if (i == 2 || i == 3) 0.38f else 0.52f
            drawScope.drawRect(
                color = throneGlassTop.copy(alpha = winAlpha),
                topLeft = Offset(winLeft, winTop),
                size = Size(winW, winH)
            )
            drawScope.drawRect(
                color = throneGlassMid.copy(alpha = winAlpha * 0.85f),
                topLeft = Offset(winLeft + winW * 0.08f, winTop + winH * 0.26f),
                size = Size(winW * 0.84f, winH * 0.72f)
            )
            drawScope.drawRect(
                color = throneGlassCore.copy(alpha = winAlpha * 0.45f),
                topLeft = Offset(winLeft + winW * 0.24f, winTop + winH * 0.56f),
                size = Size(winW * 0.52f, winH * 0.36f)
            )
            // Bingkai & mullion kaca patri
            drawScope.drawRect(
                color = throneGoldDim,
                topLeft = Offset(winLeft, winTop),
                size = Size(winW, winH),
                style = strokeThin15
            )
            drawScope.drawLine(
                color = throneColumnShadow,
                start = Offset(bayCx, winTop),
                end = Offset(bayCx, winTop + winH),
                strokeWidth = maxOf(1.5f, 2f * worldScale)
            )
            drawScope.drawLine(
                color = throneColumnShadow,
                start = Offset(winLeft, winTop + winH * 0.45f),
                end = Offset(winLeft + winW, winTop + winH * 0.45f),
                strokeWidth = maxOf(1.5f, 2f * worldScale)
            )

            // Lengkung kubah gotik berujung runcing
            reusablePath.rewind()
            reusablePath.moveTo(bayX0, archSpringY)
            reusablePath.quadraticTo(bayX0 + bayW * 0.16f, archApexY + chamberH * 0.04f, bayCx, archApexY)
            reusablePath.quadraticTo(bayX1 - bayW * 0.16f, archApexY + chamberH * 0.04f, bayX1, archSpringY)
            drawScope.drawPath(reusablePath, throneColumnHighlight, style = strokeThick36)
            drawScope.drawPath(reusablePath, throneGold.copy(alpha = 0.78f), style = strokeThin15)

            // Keystone emas di puncak lengkung
            val ks = maxOf(3f, 4.5f * worldScale)
            drawScope.drawRect(
                color = throneGoldBright.copy(alpha = 0.85f),
                topLeft = Offset(bayCx - ks * 0.5f, archApexY - ks * 0.5f),
                size = Size(ks, ks)
            )
        }

        // 3. Balok atap architrave & dinding batu pengapit kiri/kanan (tx 2 & tx 36)
        val beamH = maxOf(10f, 16f * worldScale)
        drawScope.drawRect(
            color = throneWallStone,
            topLeft = Offset(sxLeft, syTop),
            size = Size(chamberW, beamH)
        )
        drawScope.drawRect(
            color = throneGold.copy(alpha = 0.85f),
            topLeft = Offset(sxLeft, syTop + beamH - maxOf(2f, 3f * worldScale)),
            size = Size(chamberW, maxOf(2f, 3f * worldScale))
        )
        val outerWallW = maxOf(8f, 14f * worldScale)
        drawScope.drawRect(
            color = throneColumnShadow,
            topLeft = Offset(sxLeft, syTop),
            size = Size(outerWallW, chamberH)
        )
        drawScope.drawRect(
            color = throneGoldDim,
            topLeft = Offset(sxLeft + outerWallW - 2f, syTop),
            size = Size(2.5f, chamberH)
        )
        drawScope.drawRect(
            color = throneColumnShadow,
            topLeft = Offset(sxRight - outerWallW, syTop),
            size = Size(outerWallW, chamberH)
        )
        drawScope.drawRect(
            color = throneGoldDim,
            topLeft = Offset(sxRight - outerWallW, syTop),
            size = Size(2.5f, chamberH)
        )

        // 4. Pilar batu berukir simetris (mengapit ruang tengah tahta tx 15..23 agar lapang)
        drawThroneColumn(drawScope, sxLeft + 4f * tilePx, syTop, syFloor, worldScale)
        drawThroneColumn(drawScope, sxLeft + 8f * tilePx, syTop, syFloor, worldScale)
        drawThroneColumn(drawScope, sxLeft + 12f * tilePx, syTop, syFloor, worldScale)
        drawThroneColumn(drawScope, sxLeft + 22f * tilePx, syTop, syFloor, worldScale)
        drawThroneColumn(drawScope, sxLeft + 26f * tilePx, syTop, syFloor, worldScale)
        drawThroneColumn(drawScope, sxLeft + 30f * tilePx, syTop, syFloor, worldScale)

        // 5. Panji kerajaan merah-emas robek yang bergoyang pelan
        drawRoyalBanner(drawScope, sxLeft + 6f * tilePx, syTop + beamH, 108f * worldScale, worldScale, tSec * animSpeed, 0.2f)
        drawRoyalBanner(drawScope, sxLeft + 10f * tilePx, syTop + beamH, 98f * worldScale, worldScale, tSec * animSpeed, 1.4f)
        drawRoyalBanner(drawScope, sxLeft + 14.5f * tilePx, syTop + beamH, 122f * worldScale, worldScale, tSec * animSpeed, 2.3f)
        drawRoyalBanner(drawScope, sxLeft + 19.5f * tilePx, syTop + beamH, 122f * worldScale, worldScale, tSec * animSpeed, 3.1f)
        drawRoyalBanner(drawScope, sxLeft + 24f * tilePx, syTop + beamH, 98f * worldScale, worldScale, tSec * animSpeed, 4.2f)
        drawRoyalBanner(drawScope, sxLeft + 28f * tilePx, syTop + beamH, 108f * worldScale, worldScale, tSec * animSpeed, 5.0f)

        // 6. 3 Lampu gantung kristal-emas kerajaan dengan pendaran hangat
        drawRoyalChandelier(drawScope, sxLeft + 9f * tilePx, syTop + beamH, 52f * worldScale, worldScale, tSec * animSpeed, false, reduceFlashing)
        drawRoyalChandelier(drawScope, (19.5f * RealmLayout.TILE_SIZE - cameraOriginX) * worldScale, syTop + beamH, 74f * worldScale, worldScale, tSec * animSpeed, true, reduceFlashing)
        drawRoyalChandelier(drawScope, sxLeft + 26f * tilePx, syTop + beamH, 52f * worldScale, worldScale, tSec * animSpeed, false, reduceFlashing)

        // 7. Singgasana Agung Sovereign Throne di tengah (tx 19 -> x = 19.5 * 32)
        val throneCx = (19.5f * RealmLayout.TILE_SIZE - cameraOriginX) * worldScale
        drawSovereignThrone(
            drawScope = drawScope,
            centerX = throneCx,
            floorSy = syFloor,
            worldScale = worldScale,
            tSec = tSec * animSpeed,
            duelActive = duelActive,
            reduceFlashing = reduceFlashing
        )

        // 8. Karpet merah kerajaan & lingkaran sihir duel crimson di lantai arena
        val carpetW = 11f * tilePx
        val carpetH = maxOf(6f, 8f * worldScale)
        drawScope.drawRect(
            color = throneCrimsonVelvet,
            topLeft = Offset(throneCx - carpetW * 0.5f, syFloor - carpetH),
            size = Size(carpetW, carpetH)
        )
        drawScope.drawRect(
            color = throneGold,
            topLeft = Offset(throneCx - carpetW * 0.5f, syFloor - carpetH),
            size = Size(carpetW, maxOf(1.5f, 2f * worldScale))
        )

        val duelPulse = if (reduceFlashing) 0.55f else 0.55f + 0.30f * sin((tSec * (if (duelActive) 5.0f else 2.2f)).toDouble()).toFloat()
        val circleW = (if (duelActive) 340f else 290f) * worldScale
        val circleH = (if (duelActive) 22f else 17f) * worldScale
        val circleTop = syFloor - circleH * 0.48f
        drawScope.drawOval(
            color = throneCrimsonBright.copy(alpha = if (duelActive) 0.20f else 0.10f),
            topLeft = Offset(throneCx - circleW * 0.5f, circleTop),
            size = Size(circleW, circleH)
        )
        drawScope.drawOval(
            color = throneCrimsonBright.copy(alpha = duelPulse),
            topLeft = Offset(throneCx - circleW * 0.5f, circleTop),
            size = Size(circleW, circleH),
            style = strokeMed22
        )
        val innerCircleW = circleW * 0.72f
        val innerCircleH = circleH * 0.68f
        drawScope.drawOval(
            color = throneGoldBright.copy(alpha = duelPulse * 0.9f),
            topLeft = Offset(throneCx - innerCircleW * 0.5f, syFloor - innerCircleH * 0.48f),
            size = Size(innerCircleW, innerCircleH),
            style = strokeThin15
        )
        // 8 titik rune mengorbit lingkaran duel
        val runePx = maxOf(2f, 2.8f * worldScale)
        for (i in 0 until 8) {
            val ang = tSec * (if (duelActive) 1.4f else 0.45f) * animSpeed + i * (PI.toFloat() * 0.25f)
            val rx = cos(ang.toDouble()).toFloat() * circleW * 0.44f
            val ry = sin(ang.toDouble()).toFloat() * circleH * 0.42f
            drawScope.drawRect(
                color = if (i % 2 == 0) throneGoldBright.copy(alpha = duelPulse) else throneCrimsonBright.copy(alpha = duelPulse),
                topLeft = Offset(throneCx + rx - runePx * 0.5f, syFloor + ry - runePx * 0.5f),
                size = Size(runePx, runePx)
            )
        }
    }

    /**
     * Menggambar kedua **Portal Tahta Kerajaan** (Entry di Reaper Citadel `tx 5, row 28` &
     * Exit di Ruang Tahta `tx 33, row 11`) beserta **Dinding Energi Segel 1v1** di `tx 36`
     * ketika duel Fallen King sedang aktif!
     */
    fun drawFallenThronePortalsAndSeal(
        drawScope: DrawScope,
        controller: HellBattlegroundController,
        world: RealmWorld,
        playerX: Float,
        playerY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val tSec = elapsedMs * 0.001f * (if (reduceFlashing) 0.4f else 1f)
        val duelActive = controller.isFallenThroneDuelActive

        // 1. Entry Portal di Reaper's Citadel (tx 5, row 28)
        val nearEntry = abs(playerX - world.fallenThronePortalEntryX) <= 44f &&
            abs(playerY - world.fallenThronePortalEntryY) <= 52f
        drawRoyalPortalArch(
            drawScope = drawScope,
            worldX = world.fallenThronePortalEntryX,
            worldFloorY = world.fallenThronePortalEntryY,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            worldScale = worldScale,
            tSec = tSec,
            isSealed = false,
            isEntry = true,
            isPlayerNear = nearEntry,
            plaqueText = "TAHTA 1v1",
            reduceFlashing = reduceFlashing
        )

        // 2. Exit Portal di Ruang Tahta 1v1 (tx 33, row 11)
        val nearExit = abs(playerX - world.fallenThronePortalExitX) <= 44f &&
            abs(playerY - world.fallenThronePortalExitY) <= 52f
        drawRoyalPortalArch(
            drawScope = drawScope,
            worldX = world.fallenThronePortalExitX,
            worldFloorY = world.fallenThronePortalExitY,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            worldScale = worldScale,
            tSec = tSec,
            isSealed = duelActive,
            isEntry = false,
            isPlayerNear = nearExit && !duelActive,
            plaqueText = if (duelActive) "TERSEGEL 1v1" else "REAPER CITADEL",
            reduceFlashing = reduceFlashing
        )

        // 3. Dinding Energi Segel 1v1 tinggi di batas timur tx 36 (dan aksen segel tipis di barat tx 2)
        if (duelActive) {
            drawSealedEnergyWall(
                drawScope = drawScope,
                worldX = world.fallenThroneRightX - 8f,
                topWorldY = RealmLayout.TILE_SIZE.toFloat(),
                floorWorldY = world.fallenThroneFloorY,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale,
                tSec = tSec,
                reduceFlashing = reduceFlashing
            )
            drawSealedEnergyWall(
                drawScope = drawScope,
                worldX = world.fallenThroneLeftX + 6f,
                topWorldY = RealmLayout.TILE_SIZE.toFloat(),
                floorWorldY = world.fallenThroneFloorY,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale,
                tSec = tSec,
                reduceFlashing = reduceFlashing
            )
        }
    }

    private fun drawThroneColumn(
        drawScope: DrawScope,
        centerX: Float,
        syTop: Float,
        syFloor: Float,
        worldScale: Float
    ) {
        val colW = maxOf(14f, 24f * worldScale)
        val colH = syFloor - syTop
        val left = centerX - colW * 0.5f
        drawScope.drawRect(throneColumnShadow, Offset(left - 2f, syTop), Size(colW + 4f, colH))
        drawScope.drawRect(throneColumnFace, Offset(left, syTop), Size(colW, colH))
        // Garis alur vertikal kolom
        drawScope.drawRect(throneColumnHighlight, Offset(left + colW * 0.16f, syTop), Size(colW * 0.18f, colH))
        drawScope.drawRect(throneColumnHighlight.copy(alpha = 0.55f), Offset(left + colW * 0.60f, syTop), Size(colW * 0.14f, colH))
        // Kapital emas atas & dasar plinth berundak
        val capH = maxOf(6f, 11f * worldScale)
        drawScope.drawRect(throneGold, Offset(left - colW * 0.22f, syTop + capH * 0.6f), Size(colW * 1.44f, capH * 0.55f))
        drawScope.drawRect(throneGoldBright.copy(alpha = 0.8f), Offset(left - colW * 0.14f, syTop + capH * 1.15f), Size(colW * 1.28f, maxOf(2f, 2.5f * worldScale)))
        val baseH = maxOf(10f, 18f * worldScale)
        drawScope.drawRect(throneColumnHighlight, Offset(left - colW * 0.26f, syFloor - baseH), Size(colW * 1.52f, baseH))
        drawScope.drawRect(throneGoldDim, Offset(left - colW * 0.26f, syFloor - baseH), Size(colW * 1.52f, maxOf(2f, 3f * worldScale)))
    }

    private fun drawRoyalBanner(
        drawScope: DrawScope,
        centerX: Float,
        topY: Float,
        lengthPx: Float,
        worldScale: Float,
        tSec: Float,
        phaseOffset: Float
    ) {
        val bw = maxOf(12f, 20f * worldScale)
        val sway = sin((tSec * 1.45f + phaseOffset).toDouble()).toFloat() * 4.5f * worldScale
        // Palang emas gantungan
        drawScope.drawRect(
            color = throneGold,
            topLeft = Offset(centerX - bw * 0.72f, topY),
            size = Size(bw * 1.44f, maxOf(2.5f, 3.8f * worldScale))
        )
        // Kain panji merah robek (swallowtail)
        val startY = topY + maxOf(2.5f, 3.8f * worldScale)
        val endY = startY + lengthPx
        val notchY = endY - lengthPx * 0.24f
        reusablePath.rewind()
        reusablePath.moveTo(centerX - bw * 0.5f, startY)
        reusablePath.lineTo(centerX + bw * 0.5f, startY)
        reusablePath.lineTo(centerX + bw * 0.5f + sway, endY)
        reusablePath.lineTo(centerX + bw * 0.14f + sway * 0.85f, notchY)
        reusablePath.lineTo(centerX - bw * 0.12f + sway * 0.90f, endY - lengthPx * 0.08f)
        reusablePath.lineTo(centerX - bw * 0.28f + sway * 0.82f, notchY + lengthPx * 0.06f)
        reusablePath.lineTo(centerX - bw * 0.5f + sway, endY - lengthPx * 0.04f)
        reusablePath.close()
        drawScope.drawPath(reusablePath, throneCrimson)
        drawScope.drawPath(reusablePath, throneGold, style = strokeThin15)
        // Lambang mahkota/belah ketupat emas di tengah panji
        val embY = startY + lengthPx * 0.36f
        val embX = centerX + sway * 0.35f
        val er = bw * 0.22f
        reusablePath.rewind()
        reusablePath.moveTo(embX, embY - er)
        reusablePath.lineTo(embX + er, embY)
        reusablePath.lineTo(embX, embY + er)
        reusablePath.lineTo(embX - er, embY)
        reusablePath.close()
        drawScope.drawPath(reusablePath, throneGoldBright)
    }

    private fun drawRoyalChandelier(
        drawScope: DrawScope,
        centerX: Float,
        topY: Float,
        dropPx: Float,
        worldScale: Float,
        tSec: Float,
        isGrand: Boolean,
        reduceFlashing: Boolean
    ) {
        val cy = topY + dropPx
        val span = (if (isGrand) 68f else 44f) * worldScale
        val pulse = if (reduceFlashing) 1f else 0.92f + 0.10f * sin((tSec * 4.5f + centerX * 0.02f).toDouble()).toFloat()

        // Rantai besi
        drawScope.drawLine(
            color = throneGoldDim,
            start = Offset(centerX, topY),
            end = Offset(centerX, cy),
            strokeWidth = maxOf(1.5f, 2.5f * worldScale)
        )
        // Pendaran hangat berlapis
        drawScope.drawCircle(
            color = throneCandleGlow.copy(alpha = 0.09f * pulse),
            radius = span * 1.45f,
            center = Offset(centerX, cy)
        )
        drawScope.drawCircle(
            color = throneCandleGlow.copy(alpha = 0.16f * pulse),
            radius = span * 0.85f,
            center = Offset(centerX, cy)
        )
        // Lingkaran besi-emas chandelier
        val ringH = maxOf(4f, 6f * worldScale)
        drawScope.drawRect(
            color = throneGold,
            topLeft = Offset(centerX - span * 0.5f, cy - ringH * 0.5f),
            size = Size(span, ringH)
        )
        drawScope.drawRect(
            color = throneGoldBright,
            topLeft = Offset(centerX - span * 0.30f, cy + ringH * 1.1f),
            size = Size(span * 0.60f, ringH * 0.72f)
        )
        // Lilin-lilin menyala
        val candleCount = if (isGrand) 5 else 3
        val cw = maxOf(2f, 3.2f * worldScale)
        val ch = maxOf(5f, 8f * worldScale)
        for (i in 0 until candleCount) {
            val frac = if (candleCount == 1) 0f else (i / (candleCount - 1f)) - 0.5f
            val cx = centerX + frac * span * 0.88f
            drawScope.drawRect(
                color = throneCandleCore.copy(alpha = 0.85f),
                topLeft = Offset(cx - cw * 0.5f, cy - ringH * 0.5f - ch),
                size = Size(cw, ch)
            )
            val fSize = cw * 1.15f * pulse
            drawScope.drawCircle(
                color = throneCandleGlow,
                radius = fSize * 0.9f,
                center = Offset(cx, cy - ringH * 0.5f - ch - fSize * 0.5f)
            )
            drawScope.drawCircle(
                color = throneCandleCore,
                radius = fSize * 0.45f,
                center = Offset(cx, cy - ringH * 0.5f - ch - fSize * 0.5f)
            )
        }
    }

    private fun drawSovereignThrone(
        drawScope: DrawScope,
        centerX: Float,
        floorSy: Float,
        worldScale: Float,
        tSec: Float,
        duelActive: Boolean,
        reduceFlashing: Boolean
    ) {
        val daisW = 148f * worldScale
        val daisStepH = 9f * worldScale
        // 3 undakan dais obsidian-emas
        for (step in 0 until 3) {
            val sw = daisW * (1f - step * 0.14f)
            val top = floorSy - daisStepH * (step + 1)
            drawScope.drawRect(throneColumnShadow, Offset(centerX - sw * 0.5f, top), Size(sw, daisStepH))
            drawScope.drawRect(throneGoldDim, Offset(centerX - sw * 0.5f, top), Size(sw, maxOf(1.5f, 2f * worldScale)))
            // Karpet beludru merah di tengah tangga
            val rw = sw * 0.48f
            drawScope.drawRect(throneCrimsonVelvet, Offset(centerX - rw * 0.5f, top), Size(rw, daisStepH))
        }
        val throneBaseY = floorSy - daisStepH * 3f
        val backW = 66f * worldScale
        val backH = 112f * worldScale
        val backTop = throneBaseY - backH

        // Tirai merah-emas megah di belakang singgasana
        drawScope.drawRect(
            color = throneCrimsonDark.copy(alpha = 0.88f),
            topLeft = Offset(centerX - backW * 1.15f, backTop - 16f * worldScale),
            size = Size(backW * 2.30f, backH + 16f * worldScale)
        )
        drawScope.drawRect(
            color = throneGoldDim,
            topLeft = Offset(centerX - backW * 1.15f, backTop - 16f * worldScale),
            size = Size(backW * 2.30f, maxOf(2f, 3f * worldScale))
        )

        // Sandaran gotik runcing + menara samping emas
        reusablePath.rewind()
        reusablePath.moveTo(centerX - backW * 0.5f, throneBaseY)
        reusablePath.lineTo(centerX - backW * 0.54f, backTop + backH * 0.22f)
        reusablePath.lineTo(centerX - backW * 0.34f, backTop + backH * 0.06f)
        reusablePath.lineTo(centerX, backTop - backH * 0.14f)
        reusablePath.lineTo(centerX + backW * 0.34f, backTop + backH * 0.06f)
        reusablePath.lineTo(centerX + backW * 0.54f, backTop + backH * 0.22f)
        reusablePath.lineTo(centerX + backW * 0.5f, throneBaseY)
        reusablePath.close()
        drawScope.drawPath(reusablePath, throneColumnShadow)
        drawScope.drawPath(reusablePath, throneGold, style = strokeMed22)

        // Beludru merah kerajaan di sandaran & dudukan tahta
        val velvetW = backW * 0.68f
        val velvetH = backH * 0.72f
        drawScope.drawRect(
            color = throneCrimsonVelvet,
            topLeft = Offset(centerX - velvetW * 0.5f, throneBaseY - velvetH - 8f * worldScale),
            size = Size(velvetW, velvetH)
        )
        drawScope.drawRect(
            color = throneCrimson.copy(alpha = 0.85f),
            topLeft = Offset(centerX - velvetW * 0.36f, throneBaseY - velvetH),
            size = Size(velvetW * 0.72f, velvetH * 0.78f)
        )
        // Dudukan & sandaran tangan emas
        val seatW = backW * 1.18f
        val seatH = 18f * worldScale
        drawScope.drawRect(throneColumnFace, Offset(centerX - seatW * 0.5f, throneBaseY - seatH), Size(seatW, seatH))
        drawScope.drawRect(throneCrimson, Offset(centerX - seatW * 0.38f, throneBaseY - seatH - 4f * worldScale), Size(seatW * 0.76f, 8f * worldScale))
        drawScope.drawRect(throneGoldBright, Offset(centerX - seatW * 0.52f, throneBaseY - seatH - 12f * worldScale), Size(10f * worldScale, 14f * worldScale))
        drawScope.drawRect(throneGoldBright, Offset(centerX + seatW * 0.52f - 10f * worldScale, throneBaseY - seatH - 12f * worldScale), Size(10f * worldScale, 14f * worldScale))

        // Emblem Mahkota Kerajaan melayang di atas singgasana
        val bob = sin((tSec * 2.1f).toDouble()).toFloat() * 4.5f * worldScale
        val crownCy = backTop - 38f * worldScale + bob
        val crownHaloR = (if (duelActive) 34f else 26f) * worldScale
        val haloPulse = if (reduceFlashing) 0.24f else 0.18f + 0.10f * sin((tSec * 3.8f).toDouble()).toFloat()
        drawScope.drawCircle(
            color = (if (duelActive) throneCrimsonBright else throneGoldBright).copy(alpha = haloPulse),
            radius = crownHaloR,
            center = Offset(centerX, crownCy)
        )
        val cw = 32f * worldScale
        val ch = 18f * worldScale
        reusablePath.rewind()
        reusablePath.moveTo(centerX - cw * 0.5f, crownCy + ch * 0.5f)
        reusablePath.lineTo(centerX - cw * 0.58f, crownCy - ch * 0.45f)
        reusablePath.lineTo(centerX - cw * 0.20f, crownCy)
        reusablePath.lineTo(centerX, crownCy - ch * 0.75f)
        reusablePath.lineTo(centerX + cw * 0.20f, crownCy)
        reusablePath.lineTo(centerX + cw * 0.58f, crownCy - ch * 0.45f)
        reusablePath.lineTo(centerX + cw * 0.5f, crownCy + ch * 0.5f)
        reusablePath.close()
        drawScope.drawPath(reusablePath, throneGoldBright)
        drawScope.drawPath(reusablePath, throneGoldDim, style = strokeThin15)
        drawScope.drawCircle(
            color = throneCrimsonBright,
            radius = maxOf(2.5f, 3.6f * worldScale),
            center = Offset(centerX, crownCy + ch * 0.14f)
        )
    }

    private fun drawRoyalPortalArch(
        drawScope: DrawScope,
        worldX: Float,
        worldFloorY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        tSec: Float,
        isSealed: Boolean,
        isEntry: Boolean,
        isPlayerNear: Boolean,
        plaqueText: String,
        reduceFlashing: Boolean
    ) {
        val sx = (worldX - cameraOriginX) * worldScale
        val syFloor = (worldFloorY - cameraOriginY) * worldScale
        if (sx < -120f || sx > drawScope.size.width + 120f) return

        val archW = 52f * worldScale
        val archH = 74f * worldScale
        val cy = syFloor - archH * 0.46f
        val pulse = if (reduceFlashing) 1f else 0.90f + 0.12f * sin((tSec * 4.4f).toDouble()).toFloat()

        val outerCol = when {
            isSealed -> sealedWallCrimson
            isEntry -> portalGoldOuter
            else -> portalEmeraldOuter
        }
        val innerCol = when {
            isSealed -> sealedWallDark
            isEntry -> portalCrimsonInner
            else -> portalEmeraldInner
        }
        val coreCol = when {
            isSealed -> sealedWallCrimson
            isEntry -> portalCoreWarm
            else -> portalEmeraldCore
        }

        // Glow latar portal
        drawScope.drawOval(
            color = outerCol.copy(alpha = (if (isPlayerNear) 0.28f else 0.18f) * pulse),
            topLeft = Offset(sx - archW * 0.72f, syFloor - archH * 1.10f),
            size = Size(archW * 1.44f, archH * 1.12f)
        )

        // Vortex berputar di dalam lengkung portal
        val vw = archW * 0.76f
        val vh = archH * 0.80f
        drawScope.drawOval(
            color = innerCol.copy(alpha = if (isSealed) 0.86f else 0.72f),
            topLeft = Offset(sx - vw * 0.5f, cy - vh * 0.5f),
            size = Size(vw, vh)
        )
        drawScope.drawOval(
            color = outerCol.copy(alpha = 0.88f),
            topLeft = Offset(sx - vw * 0.44f * pulse, cy - vh * 0.44f * pulse),
            size = Size(vw * 0.88f * pulse, vh * 0.88f * pulse),
            style = strokeMed22
        )
        drawScope.drawOval(
            color = coreCol.copy(alpha = 0.65f * pulse),
            topLeft = Offset(sx - vw * 0.24f, cy - vh * 0.24f),
            size = Size(vw * 0.48f, vh * 0.48f)
        )

        // Partikel/rune mengorbit vortex (atau palang segel merah bila terkunci!)
        if (isSealed) {
            val bw = maxOf(2.5f, 3.8f * worldScale)
            drawScope.drawLine(
                color = sealedWallCrimson,
                start = Offset(sx - vw * 0.36f, cy - vh * 0.28f),
                end = Offset(sx + vw * 0.36f, cy + vh * 0.28f),
                strokeWidth = bw,
                cap = StrokeCap.Round
            )
            drawScope.drawLine(
                color = sealedWallCrimson,
                start = Offset(sx + vw * 0.36f, cy - vh * 0.28f),
                end = Offset(sx - vw * 0.36f, cy + vh * 0.28f),
                strokeWidth = bw,
                cap = StrokeCap.Round
            )
        } else {
            val motePx = maxOf(2f, 2.8f * worldScale)
            for (i in 0 until 6) {
                val ang = tSec * (if (isEntry) 2.9f else -2.5f) + i * (PI.toFloat() / 3f)
                val mx = sx + cos(ang.toDouble()).toFloat() * vw * 0.34f
                val my = cy + sin(ang.toDouble()).toFloat() * vh * 0.36f
                drawScope.drawRect(
                    color = if (i % 2 == 0) coreCol else outerCol,
                    topLeft = Offset(mx - motePx * 0.5f, my - motePx * 0.5f),
                    size = Size(motePx, motePx)
                )
            }
        }

        // Bingkai lengkung batu obsidian-emas
        reusablePath.rewind()
        reusablePath.moveTo(sx - archW * 0.52f, syFloor)
        reusablePath.lineTo(sx - archW * 0.52f, syFloor - archH * 0.62f)
        reusablePath.quadraticTo(sx - archW * 0.44f, syFloor - archH * 0.98f, sx, syFloor - archH * 1.06f)
        reusablePath.quadraticTo(sx + archW * 0.44f, syFloor - archH * 0.98f, sx + archW * 0.52f, syFloor - archH * 0.62f)
        reusablePath.lineTo(sx + archW * 0.52f, syFloor)
        val portalStrokeW = maxOf(5f, 7f * worldScale)
        if (abs(portalStrokeW - cachedPortalStrokeWidth) > 0.25f) {
            cachedPortalStrokeWidth = portalStrokeW
            cachedPortalStroke = Stroke(width = portalStrokeW)
        }
        drawScope.drawPath(reusablePath, throneColumnFace, style = cachedPortalStroke)
        drawScope.drawPath(reusablePath, if (isSealed) sealedWallCrimson else throneGoldBright, style = strokeThin15)
        drawScope.drawRect(
            color = throneColumnShadow,
            topLeft = Offset(sx - archW * 0.62f, syFloor - maxOf(4f, 6f * worldScale)),
            size = Size(archW * 1.24f, maxOf(4f, 6f * worldScale))
        )
        // Permata puncak lengkung
        drawScope.drawCircle(
            color = if (isSealed) sealedWallCrimson else outerCol,
            radius = maxOf(3f, 4.5f * worldScale),
            center = Offset(sx, syFloor - archH * 1.04f)
        )

        // Plakat piksel tegas di atas portal
        val plaqueY = syFloor - archH * 1.06f - 10f * worldScale
        val uiScale = worldScale.coerceIn(1.1f, 2.3f)
        val borderInt = when {
            isSealed -> 0xFFFF4658.toInt()
            isEntry -> 0xFFFFD24C.toInt()
            else -> 0xFF42E892.toInt()
        }
        drawNativePlaque(drawScope, sx, plaqueY, plaqueText, borderInt, uiScale)
        if (isPlayerNear) {
            drawNativePlaque(drawScope, sx, plaqueY - 17f * uiScale, "TAP / E", 0xFFFFF0A8.toInt(), uiScale * 0.88f)
        }
    }

    private fun drawSealedEnergyWall(
        drawScope: DrawScope,
        worldX: Float,
        topWorldY: Float,
        floorWorldY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        tSec: Float,
        reduceFlashing: Boolean
    ) {
        val sx = (worldX - cameraOriginX) * worldScale
        if (sx < -48f || sx > drawScope.size.width + 48f) return
        val syTop = (topWorldY - cameraOriginY) * worldScale
        val syFloor = (floorWorldY - cameraOriginY) * worldScale
        val wallH = syFloor - syTop
        val pulse = if (reduceFlashing) 0.72f else 0.56f + 0.30f * sin((tSec * 6.0f).toDouble()).toFloat()
        val w = maxOf(10f, 14f * worldScale)

        drawScope.drawRect(
            color = sealedWallDark.copy(alpha = 0.62f),
            topLeft = Offset(sx - w * 1.1f, syTop),
            size = Size(w * 2.2f, wallH)
        )
        drawScope.drawRect(
            color = sealedWallCrimson.copy(alpha = pulse * 0.75f),
            topLeft = Offset(sx - w * 0.42f, syTop),
            size = Size(w * 0.84f, wallH)
        )
        drawScope.drawRect(
            color = sealedWallGold.copy(alpha = pulse),
            topLeft = Offset(sx - maxOf(1.5f, 2f * worldScale), syTop),
            size = Size(maxOf(3f, 4f * worldScale), wallH)
        )
        // Rune belah ketupat melayang naik di sepanjang dinding segel 1v1
        val runeR = maxOf(3.5f, 5.5f * worldScale)
        for (i in 0 until 7) {
            val phase = (tSec * 0.45f + i / 7f) % 1f
            val ry = syFloor - phase * wallH
            reusablePath.rewind()
            reusablePath.moveTo(sx, ry - runeR)
            reusablePath.lineTo(sx + runeR * 0.72f, ry)
            reusablePath.lineTo(sx, ry + runeR)
            reusablePath.lineTo(sx - runeR * 0.72f, ry)
            reusablePath.close()
            drawScope.drawPath(reusablePath, if (i % 2 == 0) sealedWallGold.copy(alpha = pulse) else sealedWallCrimson)
        }
    }

    private fun drawBossPhaseTwoAura(
        drawScope: DrawScope,
        enemy: HellEnemyEntity,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val sx = (enemy.x - cameraOriginX) * worldScale
        if (sx < -140f || sx > drawScope.size.width + 140f) return
        val footSy = (enemy.y - cameraOriginY) * worldScale
        val tSec = elapsedMs * 0.001f
        val pulse = if (reduceFlashing) 0.55f else 0.42f + 0.24f * sin((tSec * 6.5f).toDouble()).toFloat()
        val auraCol = resolveBossShieldOuterColor(enemy.kind)
        val w = maxOf(68f, enemy.kind.halfWidth * 3.1f) * worldScale
        val h = maxOf(14f, 18f * worldScale)
        drawScope.drawOval(
            color = phaseTwoAuraCrimson.copy(alpha = pulse * 0.30f),
            topLeft = Offset(sx - w * 0.5f, footSy - h * 0.5f),
            size = Size(w, h)
        )
        drawScope.drawOval(
            color = auraCol.copy(alpha = pulse),
            topLeft = Offset(sx - w * 0.5f, footSy - h * 0.5f),
            size = Size(w, h),
            style = strokeMed22
        )
        // Percikan api/energi naik halus
        val px = maxOf(2f, 2.5f * worldScale)
        for (i in 0 until 4) {
            val phase = (tSec * 1.15f + i * 0.25f) % 1f
            val rx = cos((i * 1.57f + tSec * 2.1f).toDouble()).toFloat() * w * 0.42f
            val ry = phase * enemy.kind.heightPx * 0.55f * worldScale
            drawScope.drawRect(
                color = auraCol.copy(alpha = (1f - phase) * pulse),
                topLeft = Offset(sx + rx - px * 0.5f, footSy - ry - px),
                size = Size(px, px)
            )
        }
    }

    private fun drawSummonedBossAllyCircle(
        drawScope: DrawScope,
        enemy: HellEnemyEntity,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val sx = (enemy.x - cameraOriginX) * worldScale
        if (sx < -160f || sx > drawScope.size.width + 160f) return
        val footSy = (enemy.y - cameraOriginY) * worldScale
        val tSec = elapsedMs * 0.001f * (if (reduceFlashing) 0.4f else 1f)
        val pulse = if (reduceFlashing) 0.72f else 0.62f + 0.28f * sin((tSec * 4.8f).toDouble()).toFloat()
        val w = maxOf(74f, enemy.kind.halfWidth * 3.4f) * worldScale
        val h = maxOf(16f, 20f * worldScale)
        drawScope.drawOval(
            color = summonAllyCrimson.copy(alpha = 0.26f),
            topLeft = Offset(sx - w * 0.5f, footSy - h * 0.5f),
            size = Size(w, h)
        )
        drawScope.drawOval(
            color = summonAllyGold.copy(alpha = pulse),
            topLeft = Offset(sx - w * 0.5f, footSy - h * 0.5f),
            size = Size(w, h),
            style = strokeMed22
        )
        drawScope.drawOval(
            color = summonAllyCrimson.copy(alpha = pulse),
            topLeft = Offset(sx - w * 0.36f, footSy - h * 0.36f),
            size = Size(w * 0.72f, h * 0.72f),
            style = strokeThin15
        )
        val runePx = maxOf(2.2f, 3f * worldScale)
        for (i in 0 until 6) {
            val ang = tSec * 2.2f + i * (PI.toFloat() / 3f)
            val rx = cos(ang.toDouble()).toFloat() * w * 0.44f
            val ry = sin(ang.toDouble()).toFloat() * h * 0.42f
            drawScope.drawRect(
                color = if (i % 2 == 0) summonAllyGold else summonAllyCrimson,
                topLeft = Offset(sx + rx - runePx * 0.5f, footSy + ry - runePx * 0.5f),
                size = Size(runePx, runePx)
            )
        }
        val tagUiScale = worldScale.coerceIn(1.0f, 2.0f)
        val tagTopY = (enemy.y - enemy.kind.heightPx - 18f - cameraOriginY) * worldScale
        if (enemy.invulnerableSec <= 0f) {
            drawNativePlaque(drawScope, sx, tagTopY, "SUMMON", 0xFFFFD24C.toInt(), tagUiScale * 0.85f)
        }
    }

    private fun drawBossInvulnerabilityShield(
        drawScope: DrawScope,
        enemy: HellEnemyEntity,
        showMiniHp: Boolean,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val sx = (enemy.x - cameraOriginX) * worldScale
        if (sx < -180f || sx > drawScope.size.width + 180f) return
        val centerSy = (enemy.y - enemy.kind.heightPx * 0.48f - cameraOriginY) * worldScale
        val tSec = elapsedMs * 0.001f * (if (reduceFlashing) 0.4f else 1f)
        val pulse = if (reduceFlashing) 1f else 0.94f + 0.08f * sin((tSec * 7.2f).toDouble()).toFloat()
        val outerCol = resolveBossShieldOuterColor(enemy.kind)
        val innerCol = resolveBossShieldInnerColor(enemy.kind)
        val baseR = maxOf(enemy.kind.halfWidth + 18f, enemy.kind.heightPx * 0.62f) * pulse * worldScale

        // Kubah perisai berkilau
        drawScope.drawCircle(
            color = outerCol.copy(alpha = 0.20f),
            radius = baseR,
            center = Offset(sx, centerSy)
        )
        drawScope.drawCircle(
            color = innerCol.copy(alpha = 0.72f),
            radius = baseR * 0.92f,
            center = Offset(sx, centerSy),
            style = strokeThin15
        )

        // Segienam luar berputar (reuse reusableHexPath.rewind() -> nol alokasi!)
        val outerAngleOffset = tSec * 1.15f
        reusableHexPath.rewind()
        for (i in 0 until 6) {
            val ang = outerAngleOffset + i * (PI.toFloat() / 3f)
            val vx = sx + cos(ang.toDouble()).toFloat() * baseR
            val vy = centerSy + sin(ang.toDouble()).toFloat() * baseR
            if (i == 0) reusableHexPath.moveTo(vx, vy) else reusableHexPath.lineTo(vx, vy)
        }
        reusableHexPath.close()
        drawScope.drawPath(reusableHexPath, outerCol.copy(alpha = 0.95f), style = strokeThick36)

        // Segienam dalam berputar berlawanan arah
        val innerR = baseR * 0.76f
        val innerAngleOffset = -tSec * 1.45f + 0.52f
        reusableHexPath.rewind()
        for (i in 0 until 6) {
            val ang = innerAngleOffset + i * (PI.toFloat() / 3f)
            val vx = sx + cos(ang.toDouble()).toFloat() * innerR
            val vy = centerSy + sin(ang.toDouble()).toFloat() * innerR
            if (i == 0) reusableHexPath.moveTo(vx, vy) else reusableHexPath.lineTo(vx, vy)
        }
        reusableHexPath.close()
        drawScope.drawPath(reusableHexPath, innerCol.copy(alpha = 0.85f), style = strokeMed22)

        // Titik percikan energi di 6 sudut segienam luar
        val sparkPx = maxOf(2.5f, 3.6f * worldScale)
        for (i in 0 until 6) {
            val ang = outerAngleOffset + i * (PI.toFloat() / 3f)
            val vx = sx + cos(ang.toDouble()).toFloat() * baseR
            val vy = centerSy + sin(ang.toDouble()).toFloat() * baseR
            drawScope.drawRect(
                color = innerCol,
                topLeft = Offset(vx - sparkPx * 0.5f, vy - sparkPx * 0.5f),
                size = Size(sparkPx, sparkPx)
            )
        }

        // Badge "KEBAL Xs" tegas melayang di atas perisai (pakai array cache kebalLabels -> nol alokasi!)
        val secInt = ceil(enemy.invulnerableSec.toDouble()).toInt().coerceIn(1, kebalLabels.lastIndex)
        val badgeText = kebalLabels[secInt]
        val badgeY = (enemy.y - enemy.kind.heightPx - (if (showMiniHp) 28f else 20f) - cameraOriginY) * worldScale
        val uiScale = worldScale.coerceIn(1.1f, 2.2f)
        val borderArgb = when (enemy.kind) {
            HellEnemyKind.DEMON_LORD -> 0xFFFF7A24.toInt()
            HellEnemyKind.UNDEAD_EXECUTIONER -> 0xFF38D8FF.toInt()
            HellEnemyKind.FROST_GUARDIAN -> 0xFF70D8FF.toInt()
            else -> 0xFFFFD24C.toInt()
        }
        drawNativePlaque(drawScope, sx, badgeY, badgeText, borderArgb, uiScale)
    }

    private fun drawNativePlaque(
        drawScope: DrawScope,
        centerX: Float,
        bottomY: Float,
        text: String,
        borderColorInt: Int,
        uiScale: Float
    ) {
        val textPx = 9.5f * uiScale
        plaqueTextPaint.textSize = textPx
        val textW = plaqueTextPaint.measureText(text)
        val padX = 6f * uiScale
        val pillW = textW + padX * 2f
        val pillH = 14f * uiScale
        val left = centerX - pillW * 0.5f
        val top = bottomY - pillH
        drawScope.drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.drawRect(left, top, left + pillW, bottomY, plaqueBgPaint)
            plaqueBorderPaint.color = borderColorInt
            native.drawRect(left, top, left + pillW, bottomY, plaqueBorderPaint)
            plaqueTextPaint.color = borderColorInt
            native.drawText(text, centerX, bottomY - (pillH - textPx) * 0.45f, plaqueTextPaint)
        }
    }

    private fun isMajorBossKind(kind: HellEnemyKind): Boolean =
        kind == HellEnemyKind.DEMON_LORD ||
            kind == HellEnemyKind.UNDEAD_EXECUTIONER ||
            kind == HellEnemyKind.FROST_GUARDIAN ||
            kind == HellEnemyKind.FALLEN_KING

    private fun resolveBossShieldOuterColor(kind: HellEnemyKind): Color = when (kind) {
        HellEnemyKind.DEMON_LORD -> shieldDemonOuter
        HellEnemyKind.UNDEAD_EXECUTIONER -> shieldExecOuter
        HellEnemyKind.FROST_GUARDIAN -> shieldFrostOuter
        else -> shieldKingOuter
    }

    private fun resolveBossShieldInnerColor(kind: HellEnemyKind): Color = when (kind) {
        HellEnemyKind.DEMON_LORD -> shieldDemonInner
        HellEnemyKind.UNDEAD_EXECUTIONER -> shieldExecInner
        HellEnemyKind.FROST_GUARDIAN -> shieldFrostInner
        else -> shieldKingInner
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
