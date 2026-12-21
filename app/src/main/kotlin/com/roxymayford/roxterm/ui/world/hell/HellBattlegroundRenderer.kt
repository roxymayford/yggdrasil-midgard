package com.roxymayford.roxterm.ui.world.hell

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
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
 * - Wujud tempur hero (**NightBorne** / **Hell Knight** + aura **Sanctuary Shield**) + **Pixel Explode Morph**,
 * - Seluruh 7 jenis entitas musuh (**Skeleton**, **Fire Worm**, **Mimic**, **Evil Wizard 3**, **Demon Lord**,
 *   **Undead Executioner**, & **Reaper Wraith**) beserta cincin **Hex Slow** & mini HP bar,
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
                } else if (e.hurtFlashSec > 0f) {
                    0.70f
                } else {
                    1f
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

                // Demon Lord native sprite menghadap KIRI; Skeleton, Fire Worm, Mimic, Wizard 3,
                // Undead Executioner, & Reaper Wraith menghadap KANAN.
                val flipVisual = if (e.kind == HellEnemyKind.DEMON_LORD) !e.facingRight else e.facingRight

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
                    alpha = alpha
                )

                // Mini HP bar di atas mob non-boss yang sudah terbuka dan terluka
                if (e.isAlive &&
                    !e.isDisguisedChest &&
                    e.kind != HellEnemyKind.DEMON_LORD &&
                    e.kind != HellEnemyKind.UNDEAD_EXECUTIONER &&
                    e.hp < e.maxHp
                ) {
                    drawMiniHpBar(
                        drawScope = drawScope,
                        worldX = e.x,
                        worldTopY = e.y - e.kind.heightPx - 8f,
                        ratio = (e.hp / e.maxHp).coerceIn(0f, 1f),
                        widthWorld = when (e.kind) {
                            HellEnemyKind.EVIL_WIZARD -> 42f
                            HellEnemyKind.MIMIC -> 40f
                            HellEnemyKind.FIRE_WORM -> 38f
                            HellEnemyKind.REAPER_WRAITH -> 28f
                            else -> 30f
                        },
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
        alpha: Float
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
