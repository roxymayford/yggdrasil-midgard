package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.abs
import kotlin.math.sin

/**
 * Jenis interaksi acak dunia hidup antara hewan NPC dengan karakter pemain [devil].
 */
enum class NpcInteractionKind(val isMischief: Boolean) {
    DRAGON_WING_BITE(true),
    CAT_PEE_PRANK(true),
    DOG_PLAYFUL_NUDGE(true),
    BAT_SWOOP_STARTLE(true),
    CAT_LEG_RUB(false),
    DOG_HAPPY_LICK(false),
    BAT_CROWN_PERCH(false),
    DRAGON_WARM_NUZZLE(false)
}

/**
 * Ekspresi reaksi sementara karakter pemain (`devil`) saat digoda atau disapa hewan NPC.
 */
enum class PlayerReactionKind(val clipName: String) {
    NONE(""),
    SHOCKED("shocked"),
    ANGRY("angry"),
    GROSSED("grossed"),
    HAPPY("happy")
}

/**
 * Hasil satu langkah simulasi interaksi hidup untuk menggerakkan tubuh Devil, partikel, trauma kamera, dan SFX.
 */
data class LivingInteractionStepResult(
    val overridePlayerX: Float? = null,
    val overridePlayerY: Float? = null,
    val overridePlayerFacingRight: Boolean? = null,
    val impulsePlayerVx: Float? = null,
    val impulsePlayerVy: Float? = null,
    val isGrabLocked: Boolean = false,
    val activeClipOverride: String? = null,
    val escapeProgress: Float = 0f,
    val cameraTrauma: Float = 0f,
    val emitPeeDroplet: Boolean = false,
    val emitHeartParticle: Boolean = false,
    val emitStruggleFeathers: Boolean = false,
    val emitEscapeBurst: Boolean = false,
    val soundCue: LivingInteractionSfx? = null
)

/** Isyarat audio ringan untuk interaksi dunia hidup. */
enum class LivingInteractionSfx {
    PRANK_START,
    FRIENDLY_CHIRP,
    ESCAPE_FREE
}

/**
 * Pengelola interaksi acak hewan NPC dengan pemain yang seimbang (*rate-limited*, non-intrusif, dan bebas-alokasi)
 * serta mendukung mekanik gigit-tarik sayap naga (*tap-tap* atau *hold* untuk melepaskan diri) dan jahil kucing saat diam.
 */
class LivingWorldInteractionController(
    initialSeed: Int = DEFAULT_SEED
) {
    private var rngState: Int = if (initialSeed != 0) initialSeed else DEFAULT_SEED
    private var globalCooldownSec: Float = INITIAL_GRACE_SEC
    private var rollAccumSec: Float = 0f
    private val perNpcCooldownSec = FloatArray(MAX_TRACKED_NPCS)

    var activeNpcIndex: Int = -1
        private set
    var activeKind: NpcInteractionKind? = null
        private set
    var activeElapsedSec: Float = 0f
        private set
    var activeDurationSec: Float = 0f
        private set
    var escapeProgress: Float = 0f
        private set

    var playerReaction: PlayerReactionKind = PlayerReactionKind.NONE
        private set
    var reactionRemainingSec: Float = 0f
        private set
    private var reactionMinLockSec: Float = 0f
    private var followUpReaction: PlayerReactionKind = PlayerReactionKind.NONE
    private var followUpDurationSec: Float = 0f

    private var dragDir: Float = -1f
    private var dragPosX: Float = 0f
    private var dragPosY: Float = 0f
    private var fxAccumSec: Float = 0f
    private var nudgeImpulseApplied: Boolean = false
    private var prevLeftHeld: Boolean = false
    private var prevRightHeld: Boolean = false
    private var prevJumpHeld: Boolean = false
    private var prevActionHeld: Boolean = false
    private var pendingTapBoosts: Int = 0

    /** `true` bila Devil sedang digigit sayapnya dan diseret naga (kontrol berpindah ke tap/tahan lepas). */
    val isPlayerGrabbed: Boolean
        get() = activeKind == NpcInteractionKind.DRAGON_WING_BITE && activeNpcIndex >= 0

    /** `true` bila ada interaksi hidup aktif (agar throttle FPS ditunda saat adegan berlangsung). */
    val isAnyInteractionActive: Boolean
        get() = activeNpcIndex >= 0 || playerReaction != PlayerReactionKind.NONE

    /** Index `bat_bot` yang sedang bertengger di mahkota Devil agar dirender di lapisan depan. */
    val perchedBatIndex: Int
        get() = if (activeKind == NpcInteractionKind.BAT_CROWN_PERCH) activeNpcIndex else -1

    /** Mengatur ulang seluruh state interaksi aktif serta input tertahan (saat respawn/keluar rute). */
    fun clear(npcs: List<AmbientAnimalNpc> = emptyList()) {
        if (activeNpcIndex in npcs.indices) {
            releaseNpcControl(npcs[activeNpcIndex])
        }
        activeNpcIndex = -1
        activeKind = null
        activeElapsedSec = 0f
        activeDurationSec = 0f
        escapeProgress = 0f
        playerReaction = PlayerReactionKind.NONE
        reactionRemainingSec = 0f
        reactionMinLockSec = 0f
        followUpReaction = PlayerReactionKind.NONE
        followUpDurationSec = 0f
        pendingTapBoosts = 0
        fxAccumSec = 0f
        nudgeImpulseApplied = false
    }

    /** Menambahkan progres pelepasan diri instan dari satu ketukan tombol `ACT` atau `JUMP`. */
    fun registerEscapeTap() {
        if (isPlayerGrabbed) {
            pendingTapBoosts++
        }
    }

    /** Memicu interaksi tertentu secara deterministik (digunakan oleh unit test). */
    internal fun triggerForTest(
        npcIndex: Int,
        npc: AmbientAnimalNpc,
        kind: NpcInteractionKind,
        playerX: Float,
        playerY: Float,
        world: RealmWorld
    ) {
        startInteraction(npcIndex, npc, kind, playerX, playerY, world)
    }

    /** Memperbarui simulasi interaksi dunia hidup satu langkah [dtSec]. */
    fun step(
        dtSec: Float,
        playerX: Float,
        playerY: Float,
        playerGrounded: Boolean,
        playerIdleSec: Float,
        leftHeld: Boolean,
        rightHeld: Boolean,
        jumpHeld: Boolean,
        actionHeld: Boolean,
        jumpPressedEdge: Boolean,
        actionPressedEdge: Boolean,
        playerHasMoveInput: Boolean,
        schedulePhase: AmbientSchedulePhase,
        world: RealmWorld,
        npcs: List<AmbientAnimalNpc>,
        isPlayerFishing: Boolean = false,
        isLakeFrozen: Boolean = false
    ): LivingInteractionStepResult {
        if (dtSec <= 0f) return EMPTY_RESULT

        for (i in perNpcCooldownSec.indices) {
            if (perNpcCooldownSec[i] > 0f) {
                perNpcCooldownSec[i] = (perNpcCooldownSec[i] - dtSec).coerceAtLeast(0f)
            }
        }
        if (globalCooldownSec > 0f) {
            globalCooldownSec = (globalCooldownSec - dtSec).coerceAtLeast(0f)
        }

        val leftEdge = leftHeld && !prevLeftHeld
        val rightEdge = rightHeld && !prevRightHeld
        val jumpEdge = jumpPressedEdge || (jumpHeld && !prevJumpHeld)
        val actEdge = actionPressedEdge || (actionHeld && !prevActionHeld)
        prevLeftHeld = leftHeld
        prevRightHeld = rightHeld
        prevJumpHeld = jumpHeld
        prevActionHeld = actionHeld

        if (schedulePhase != AmbientSchedulePhase.FREE_ROAM || isPlayerFishing) {
            if (activeNpcIndex >= 0 || (!isPlayerFishing && playerReaction != PlayerReactionKind.NONE)) {
                clear(npcs)
            }
            return EMPTY_RESULT
        }

        // Update reaksi ekspresi pemain (dapat dibatalkan jika pemain bergerak kecuali saat digigit/lock minimum).
        if (reactionRemainingSec > 0f) {
            reactionRemainingSec = (reactionRemainingSec - dtSec).coerceAtLeast(0f)
            if (reactionMinLockSec > 0f) {
                reactionMinLockSec = (reactionMinLockSec - dtSec).coerceAtLeast(0f)
            }
            if (!isPlayerGrabbed && reactionMinLockSec <= 0f && playerHasMoveInput) {
                playerReaction = PlayerReactionKind.NONE
                followUpReaction = PlayerReactionKind.NONE
                reactionRemainingSec = 0f
            } else if (reactionRemainingSec <= 0f) {
                if (followUpReaction != PlayerReactionKind.NONE) {
                    playerReaction = followUpReaction
                    reactionRemainingSec = followUpDurationSec
                    followUpReaction = PlayerReactionKind.NONE
                    followUpDurationSec = 0f
                } else {
                    playerReaction = PlayerReactionKind.NONE
                }
            }
        }

        // Jika belum ada interaksi aktif, evaluasi pemicu baru dengan rate limiting ketat.
        val kind = activeKind
        if (activeNpcIndex !in npcs.indices || kind == null) {
            activeNpcIndex = -1
            activeKind = null
            if (globalCooldownSec <= 0f && playerGrounded) {
                rollAccumSec += dtSec
                if (rollAccumSec >= ROLL_INTERVAL_SEC) {
                    rollAccumSec = 0f
                    val startedResult = tryTriggerNearbyInteraction(
                        playerX = playerX,
                        playerY = playerY,
                        playerIdleSec = playerIdleSec,
                        world = world,
                        npcs = npcs,
                        isLakeFrozen = isLakeFrozen
                    )
                    if (startedResult != null) {
                        return startedResult
                    }
                }
            }
            pendingTapBoosts = 0
            val clipOverride = if (playerReaction != PlayerReactionKind.NONE && !playerHasMoveInput) {
                playerReaction.clipName
            } else {
                null
            }
            return if (clipOverride == null) {
                EMPTY_RESULT
            } else {
                LivingInteractionStepResult(activeClipOverride = clipOverride)
            }
        }

        val npc = npcs[activeNpcIndex]
        activeElapsedSec += dtSec
        fxAccumSec += dtSec

        return when (kind) {
            NpcInteractionKind.DRAGON_WING_BITE -> stepDragonWingBite(
                dtSec = dtSec,
                npc = npc,
                npcIdx = activeNpcIndex,
                world = world,
                jumpHeld = jumpHeld,
                actionHeld = actionHeld,
                leftHeld = leftHeld,
                rightHeld = rightHeld,
                tapEdgeTriggered = jumpEdge || actEdge || leftEdge || rightEdge,
                isLakeFrozen = isLakeFrozen
            )
            NpcInteractionKind.CAT_PEE_PRANK -> stepCatPeePrank(
                npc = npc,
                npcIdx = activeNpcIndex,
                playerX = playerX,
                playerY = playerY,
                playerHasMoveInput = playerHasMoveInput
            )
            NpcInteractionKind.DOG_PLAYFUL_NUDGE -> stepDogNudge(
                npc = npc,
                npcIdx = activeNpcIndex,
                playerX = playerX,
                playerY = playerY,
                playerHasMoveInput = playerHasMoveInput,
                world = world,
                isLakeFrozen = isLakeFrozen
            )
            NpcInteractionKind.BAT_SWOOP_STARTLE -> stepBatStartle(
                npc = npc,
                npcIdx = activeNpcIndex,
                playerX = playerX,
                playerY = playerY,
                playerHasMoveInput = playerHasMoveInput
            )
            NpcInteractionKind.BAT_CROWN_PERCH -> stepBatCrownPerch(
                npc = npc,
                npcIdx = activeNpcIndex,
                playerX = playerX,
                playerY = playerY,
                playerGrounded = playerGrounded,
                jumpEdge = jumpEdge
            )
            NpcInteractionKind.CAT_LEG_RUB,
            NpcInteractionKind.DOG_HAPPY_LICK,
            NpcInteractionKind.DRAGON_WARM_NUZZLE -> stepFriendlyGroundAffection(
                npc = npc,
                npcIdx = activeNpcIndex,
                playerX = playerX,
                playerY = playerY,
                playerHasMoveInput = playerHasMoveInput
            )
        }
    }

    private fun tryTriggerNearbyInteraction(
        playerX: Float,
        playerY: Float,
        playerIdleSec: Float,
        world: RealmWorld,
        npcs: List<AmbientAnimalNpc>,
        isLakeFrozen: Boolean
    ): LivingInteractionStepResult? {
        if (isCloseToLava(playerX, world, extraMargin = 44f)) return null
        if (isCloseToLiquidLake(playerX, world, extraMargin = 40f, isLakeFrozen = isLakeFrozen)) return null

        var bestNpcIdx = -1
        var bestDist = Float.MAX_VALUE
        for (i in npcs.indices) {
            if (i >= perNpcCooldownSec.size || perNpcCooldownSec[i] > 0f) continue
            val npc = npcs[i]
            if (npc.controlledBySnowmanBuild) continue
            if (npc.activeSchedulePhase != AmbientSchedulePhase.FREE_ROAM) continue
            if (npc.behavior == AmbientAnimalState.SLEEP) continue
            val dx = abs(npc.x - playerX)
            val dy = abs(npc.y - playerY)
            val maxDistX = if (npc.isFlying) 150f else 118f
            val maxDistY = if (npc.isFlying) 140f else 68f
            if (dx <= maxDistX && dy <= maxDistY && dx < bestDist) {
                bestDist = dx
                bestNpcIdx = i
            }
        }
        if (bestNpcIdx < 0) return null

        // Peluang ~30% tiap evaluasi 1.5s agar terasa alami & tidak langsung menyergap setiap lewat
        if (nextUnitFloat() > TRIGGER_CHANCE_PER_ROLL) return null

        val npc = npcs[bestNpcIdx]
        val chosenKind = pickInteractionKindFor(npc.spriteId, playerIdleSec) ?: return null
        return startInteraction(bestNpcIdx, npc, chosenKind, playerX, playerY, world)
    }

    private fun pickInteractionKindFor(spriteId: String, playerIdleSec: Float): NpcInteractionKind? {
        val r = nextUnitFloat()
        return when (spriteId) {
            "dragon_bot", "wild_dragon" -> {
                // 38% jahil gigit sayap & seret, 62% nuzzle hangat bersahabat
                if (r < 0.38f) NpcInteractionKind.DRAGON_WING_BITE else NpcInteractionKind.DRAGON_WARM_NUZZLE
            }
            "cat_bot" -> {
                if (playerIdleSec >= CAT_PEE_MIN_IDLE_SEC) {
                    // Saat Devil berdiri diam: 42% pipisin usil, 58% gesek manja
                    if (r < 0.42f) NpcInteractionKind.CAT_PEE_PRANK else NpcInteractionKind.CAT_LEG_RUB
                } else {
                    NpcInteractionKind.CAT_LEG_RUB
                }
            }
            "dog_bot" -> {
                if (r < 0.36f) NpcInteractionKind.DOG_PLAYFUL_NUDGE else NpcInteractionKind.DOG_HAPPY_LICK
            }
            "bat_bot" -> {
                if (r < 0.34f) NpcInteractionKind.BAT_SWOOP_STARTLE else NpcInteractionKind.BAT_CROWN_PERCH
            }
            else -> if (spriteId.startsWith("pet_")) NpcInteractionKind.CAT_LEG_RUB else null
        }
    }

    private fun startInteraction(
        npcIdx: Int,
        npc: AmbientAnimalNpc,
        kind: NpcInteractionKind,
        playerX: Float,
        playerY: Float,
        world: RealmWorld
    ): LivingInteractionStepResult {
        activeNpcIndex = npcIdx
        activeKind = kind
        activeElapsedSec = 0f
        escapeProgress = 0f
        pendingTapBoosts = 0
        fxAccumSec = 0f
        nudgeImpulseApplied = false

        npc.controlledByInteraction = true
        npc.animElapsedMs = 0L

        val offsetDir = if (npc.x >= playerX) 1f else -1f

        return when (kind) {
            NpcInteractionKind.DRAGON_WING_BITE -> {
                activeDurationSec = DRAGON_MAX_GRAB_SEC
                val distToLeftEdge = playerX - 80f
                val distToRightEdge = (world.tileMap.worldWidthPx - 80f) - playerX
                val lavaLeft = world.lavaStartTileX * RealmLayout.TILE_SIZE.toFloat()
                val lavaRight = (world.lavaStartTileX + world.lavaWidthTiles) * RealmLayout.TILE_SIZE.toFloat()
                // Pilih arah seret yang aman menjauhi kolam lava dan batas peta
                dragDir = when {
                    playerX < lavaLeft && (lavaLeft - playerX) < 130f -> -1f
                    playerX > lavaRight && (playerX - lavaRight) < 130f -> 1f
                    distToLeftEdge < 120f -> 1f
                    distToRightEdge < 120f -> -1f
                    nextUnitFloat() < 0.5f -> -1f
                    else -> 1f
                }
                dragPosX = playerX
                dragPosY = playerY
                npc.behavior = AmbientAnimalState.MISCHIEF
                val biteOffset = if (npc.spriteId == "wild_dragon") WILD_DRAGON_BITE_OFFSET else BOT_DRAGON_BITE_OFFSET
                npc.x = dragPosX + dragDir * biteOffset
                npc.y = dragPosY
                npc.facingRight = dragDir < 0f
                playerReaction = PlayerReactionKind.SHOCKED
                reactionRemainingSec = DRAGON_MAX_GRAB_SEC
                reactionMinLockSec = 0.5f
                followUpReaction = PlayerReactionKind.NONE
                LivingInteractionStepResult(
                    overridePlayerX = dragPosX,
                    overridePlayerY = dragPosY,
                    overridePlayerFacingRight = dragDir < 0f,
                    isGrabLocked = true,
                    activeClipOverride = PlayerReactionKind.SHOCKED.clipName,
                    escapeProgress = 0f,
                    cameraTrauma = 0.24f,
                    emitStruggleFeathers = true,
                    soundCue = LivingInteractionSfx.PRANK_START
                )
            }
            NpcInteractionKind.CAT_PEE_PRANK -> {
                activeDurationSec = 2.5f
                npc.behavior = AmbientAnimalState.MISCHIEF
                // Kucing menghadap menjauh dari sepatu Devil agar aliran menghadap tepat ke sepatu!
                npc.x = playerX + offsetDir * 20f
                npc.y = playerY
                npc.facingRight = offsetDir > 0f
                playerReaction = PlayerReactionKind.GROSSED
                reactionRemainingSec = 1.35f
                reactionMinLockSec = 0.3f
                followUpReaction = PlayerReactionKind.ANGRY
                followUpDurationSec = 1.25f
                LivingInteractionStepResult(
                    overridePlayerFacingRight = offsetDir > 0f,
                    activeClipOverride = PlayerReactionKind.GROSSED.clipName,
                    cameraTrauma = 0.14f,
                    emitPeeDroplet = true,
                    soundCue = LivingInteractionSfx.PRANK_START
                )
            }
            NpcInteractionKind.DOG_PLAYFUL_NUDGE -> {
                activeDurationSec = 1.9f
                npc.behavior = AmbientAnimalState.MISCHIEF
                npc.x = playerX + offsetDir * 24f
                npc.y = playerY
                npc.facingRight = offsetDir < 0f
                playerReaction = PlayerReactionKind.SHOCKED
                reactionRemainingSec = 0.75f
                reactionMinLockSec = 0.25f
                followUpReaction = PlayerReactionKind.HAPPY
                followUpDurationSec = 1.0f
                LivingInteractionStepResult(
                    overridePlayerFacingRight = offsetDir > 0f,
                    activeClipOverride = PlayerReactionKind.SHOCKED.clipName,
                    cameraTrauma = 0.16f,
                    soundCue = LivingInteractionSfx.PRANK_START
                )
            }
            NpcInteractionKind.BAT_SWOOP_STARTLE -> {
                activeDurationSec = 1.75f
                npc.behavior = AmbientAnimalState.MISCHIEF
                npc.facingRight = offsetDir < 0f
                npc.x = playerX + offsetDir * 26f
                npc.y = playerY - 62f
                playerReaction = PlayerReactionKind.SHOCKED
                reactionRemainingSec = 1.05f
                reactionMinLockSec = 0.2f
                followUpReaction = PlayerReactionKind.NONE
                LivingInteractionStepResult(
                    activeClipOverride = PlayerReactionKind.SHOCKED.clipName,
                    cameraTrauma = 0.12f,
                    emitStruggleFeathers = true,
                    soundCue = LivingInteractionSfx.PRANK_START
                )
            }
            NpcInteractionKind.BAT_CROWN_PERCH -> {
                activeDurationSec = 3.8f
                npc.behavior = AmbientAnimalState.AFFECTION
                npc.x = playerX
                npc.y = playerY - BAT_CROWN_OFFSET_Y
                playerReaction = PlayerReactionKind.HAPPY
                reactionRemainingSec = 1.8f
                reactionMinLockSec = 0f
                followUpReaction = PlayerReactionKind.NONE
                LivingInteractionStepResult(
                    activeClipOverride = PlayerReactionKind.HAPPY.clipName,
                    emitHeartParticle = true,
                    soundCue = LivingInteractionSfx.FRIENDLY_CHIRP
                )
            }
            NpcInteractionKind.CAT_LEG_RUB,
            NpcInteractionKind.DOG_HAPPY_LICK,
            NpcInteractionKind.DRAGON_WARM_NUZZLE -> {
                activeDurationSec = 2.5f
                npc.behavior = AmbientAnimalState.AFFECTION
                val dist = if (npc.spriteId == "wild_dragon") 46f else 22f
                npc.x = playerX + offsetDir * dist
                npc.y = playerY
                npc.facingRight = offsetDir < 0f
                playerReaction = PlayerReactionKind.HAPPY
                reactionRemainingSec = 2.4f
                reactionMinLockSec = 0f
                followUpReaction = PlayerReactionKind.NONE
                LivingInteractionStepResult(
                    overridePlayerFacingRight = offsetDir > 0f,
                    activeClipOverride = PlayerReactionKind.HAPPY.clipName,
                    emitHeartParticle = true,
                    soundCue = LivingInteractionSfx.FRIENDLY_CHIRP
                )
            }
        }
    }

    private fun stepDragonWingBite(
        dtSec: Float,
        npc: AmbientAnimalNpc,
        npcIdx: Int,
        world: RealmWorld,
        jumpHeld: Boolean,
        actionHeld: Boolean,
        leftHeld: Boolean,
        rightHeld: Boolean,
        tapEdgeTriggered: Boolean,
        isLakeFrozen: Boolean
    ): LivingInteractionStepResult {
        val prevHeldBoost = if (jumpHeld || actionHeld || leftHeld || rightHeld) DRAGON_HOLD_RATE * dtSec else 0f
        val tapBoost = (if (tapEdgeTriggered) 1 else 0) + pendingTapBoosts
        pendingTapBoosts = 0
        escapeProgress = (escapeProgress + tapBoost * DRAGON_TAP_STEP + prevHeldBoost).coerceIn(0f, 1f)

        val brokenFree = escapeProgress >= 1f || activeElapsedSec >= activeDurationSec
        if (brokenFree) {
            finishInteraction(npc, npcIdx, wasMischief = true)
            playerReaction = PlayerReactionKind.ANGRY
            reactionRemainingSec = 1.7f
            reactionMinLockSec = 0.35f
            followUpReaction = PlayerReactionKind.NONE
            return LivingInteractionStepResult(
                impulsePlayerVx = -dragDir * 85f,
                impulsePlayerVy = -195f,
                isGrabLocked = false,
                activeClipOverride = PlayerReactionKind.ANGRY.clipName,
                escapeProgress = 1f,
                cameraTrauma = 0.30f,
                emitEscapeBurst = true,
                soundCue = LivingInteractionSfx.ESCAPE_FREE
            )
        }

        // Seret pemain perlahan menjauhi kolam lava, danau air cair, dan dinding peta
        val nextX = dragPosX + dragDir * DRAGON_DRAG_SPEED_PX * dtSec
        val lavaLeft = world.lavaStartTileX * RealmLayout.TILE_SIZE.toFloat() - 28f
        val lavaRight = (world.lavaStartTileX + world.lavaWidthTiles) * RealmLayout.TILE_SIZE.toFloat() + 28f
        val inLiquidLake = !isLakeFrozen &&
            nextX in (world.lakeLeftWorldX - 28f)..(world.lakeRightWorldX + 28f)
        val worldLeftLimit = 80f
        val worldRightLimit = world.tileMap.worldWidthPx - 80f
        if (nextX <= worldLeftLimit || nextX >= worldRightLimit || nextX in lavaLeft..lavaRight || inLiquidLake) {
            dragDir = -dragDir
        } else {
            dragPosX = nextX
        }

        val biteOffset = if (npc.spriteId == "wild_dragon") WILD_DRAGON_BITE_OFFSET else BOT_DRAGON_BITE_OFFSET
        npc.behavior = AmbientAnimalState.MISCHIEF
        npc.x = dragPosX + dragDir * biteOffset
        npc.y = dragPosY
        npc.facingRight = dragDir < 0f

        var emitFeather = false
        if (fxAccumSec >= 0.42f) {
            fxAccumSec = 0f
            emitFeather = true
        }
        return LivingInteractionStepResult(
            overridePlayerX = dragPosX,
            overridePlayerY = dragPosY,
            overridePlayerFacingRight = dragDir < 0f,
            isGrabLocked = true,
            activeClipOverride = PlayerReactionKind.SHOCKED.clipName,
            escapeProgress = escapeProgress,
            emitStruggleFeathers = emitFeather
        )
    }

    private fun stepCatPeePrank(
        npc: AmbientAnimalNpc,
        npcIdx: Int,
        playerX: Float,
        playerY: Float,
        playerHasMoveInput: Boolean
    ): LivingInteractionStepResult {
        if (playerHasMoveInput || activeElapsedSec >= activeDurationSec) {
            finishInteraction(npc, npcIdx, wasMischief = true)
            return LivingInteractionStepResult(
                activeClipOverride = if (playerHasMoveInput) null else PlayerReactionKind.ANGRY.clipName
            )
        }
        val offsetDir = if (npc.x >= playerX) 1f else -1f
        npc.behavior = AmbientAnimalState.MISCHIEF
        npc.x = playerX + offsetDir * 20f
        npc.y = playerY
        npc.facingRight = offsetDir > 0f

        var emitPee = false
        if (fxAccumSec >= 0.35f) {
            fxAccumSec = 0f
            emitPee = true
        }
        return LivingInteractionStepResult(
            activeClipOverride = playerReaction.clipName.ifEmpty { null },
            emitPeeDroplet = emitPee
        )
    }

    private fun stepDogNudge(
        npc: AmbientAnimalNpc,
        npcIdx: Int,
        playerX: Float,
        playerY: Float,
        playerHasMoveInput: Boolean,
        world: RealmWorld,
        isLakeFrozen: Boolean
    ): LivingInteractionStepResult {
        if (playerHasMoveInput || activeElapsedSec >= activeDurationSec) {
            finishInteraction(npc, npcIdx, wasMischief = true)
            return LivingInteractionStepResult()
        }
        val offsetDir = if (npc.x >= playerX) 1f else -1f
        npc.behavior = AmbientAnimalState.MISCHIEF
        npc.x = playerX + offsetDir * 22f
        npc.y = playerY
        npc.facingRight = offsetDir < 0f

        var impulseVx: Float? = null
        if (!nudgeImpulseApplied && activeElapsedSec >= 0.35f) {
            nudgeImpulseApplied = true
            val dir = -offsetDir
            val testX = playerX + dir * 28f
            if (!isCloseToLava(testX, world, extraMargin = 32f) &&
                !isCloseToLiquidLake(testX, world, extraMargin = 32f, isLakeFrozen = isLakeFrozen)
            ) {
                impulseVx = dir * 125f
            }
        }
        return LivingInteractionStepResult(
            impulsePlayerVx = impulseVx,
            activeClipOverride = playerReaction.clipName.ifEmpty { null }
        )
    }

    private fun stepBatStartle(
        npc: AmbientAnimalNpc,
        npcIdx: Int,
        playerX: Float,
        playerY: Float,
        playerHasMoveInput: Boolean
    ): LivingInteractionStepResult {
        if (playerHasMoveInput || activeElapsedSec >= activeDurationSec) {
            finishInteraction(npc, npcIdx, wasMischief = true)
            return LivingInteractionStepResult()
        }
        val t = (activeElapsedSec / activeDurationSec).coerceIn(0f, 1f)
        val angle = t * Math.PI.toFloat() * 2f
        npc.behavior = AmbientAnimalState.MISCHIEF
        npc.x = playerX + sin(angle.toDouble()).toFloat() * 34f
        npc.y = playerY - 56f - abs(sin((angle * 1.5f).toDouble())).toFloat() * 14f
        npc.facingRight = sin((angle + 0.5f).toDouble()) >= 0.0
        return LivingInteractionStepResult(
            activeClipOverride = playerReaction.clipName.ifEmpty { null }
        )
    }

    private fun stepBatCrownPerch(
        npc: AmbientAnimalNpc,
        npcIdx: Int,
        playerX: Float,
        playerY: Float,
        playerGrounded: Boolean,
        jumpEdge: Boolean
    ): LivingInteractionStepResult {
        if (!playerGrounded || jumpEdge || activeElapsedSec >= activeDurationSec) {
            finishInteraction(npc, npcIdx, wasMischief = false)
            return LivingInteractionStepResult()
        }
        npc.behavior = AmbientAnimalState.AFFECTION
        npc.x = playerX
        npc.y = playerY - BAT_CROWN_OFFSET_Y
        var emitHeart = false
        if (fxAccumSec >= 0.9f) {
            fxAccumSec = 0f
            emitHeart = true
        }
        val clip = if (playerReaction != PlayerReactionKind.NONE) playerReaction.clipName else null
        return LivingInteractionStepResult(
            activeClipOverride = clip,
            emitHeartParticle = emitHeart
        )
    }

    private fun stepFriendlyGroundAffection(
        npc: AmbientAnimalNpc,
        npcIdx: Int,
        playerX: Float,
        playerY: Float,
        playerHasMoveInput: Boolean
    ): LivingInteractionStepResult {
        if (playerHasMoveInput || activeElapsedSec >= activeDurationSec) {
            finishInteraction(npc, npcIdx, wasMischief = false)
            return LivingInteractionStepResult()
        }
        val offsetDir = if (npc.x >= playerX) 1f else -1f
        val dist = if (npc.spriteId == "wild_dragon") 46f else 22f
        npc.behavior = AmbientAnimalState.AFFECTION
        npc.x = playerX + offsetDir * dist
        npc.y = playerY
        npc.facingRight = offsetDir < 0f
        var emitHeart = false
        if (fxAccumSec >= 0.75f) {
            fxAccumSec = 0f
            emitHeart = true
        }
        return LivingInteractionStepResult(
            activeClipOverride = playerReaction.clipName.ifEmpty { null },
            emitHeartParticle = emitHeart
        )
    }

    private fun finishInteraction(npc: AmbientAnimalNpc, npcIdx: Int, wasMischief: Boolean) {
        releaseNpcControl(npc)
        if (npcIdx in perNpcCooldownSec.indices) {
            perNpcCooldownSec[npcIdx] = NPC_COOLDOWN_BASE_SEC + nextUnitFloat() * NPC_COOLDOWN_SPAN_SEC
        }
        globalCooldownSec = if (wasMischief) {
            PRANK_COOLDOWN_BASE_SEC + nextUnitFloat() * PRANK_COOLDOWN_SPAN_SEC
        } else {
            FRIENDLY_COOLDOWN_BASE_SEC + nextUnitFloat() * FRIENDLY_COOLDOWN_SPAN_SEC
        }
        activeNpcIndex = -1
        activeKind = null
        activeElapsedSec = 0f
        activeDurationSec = 0f
        escapeProgress = 0f
        pendingTapBoosts = 0
        fxAccumSec = 0f
    }

    private fun releaseNpcControl(npc: AmbientAnimalNpc) {
        npc.controlledByInteraction = false
        npc.behavior = if (npc.isFlying) AmbientAnimalState.FLY else AmbientAnimalState.WALK
        npc.stateRemainingSec = 45f
        npc.stateDurationSec = 45f
        npc.animElapsedMs = 0L
        npc.syncSurfaceAfterInteraction()
    }

    private fun isCloseToLava(posX: Float, world: RealmWorld, extraMargin: Float): Boolean {
        val lavaLeft = world.lavaStartTileX * RealmLayout.TILE_SIZE.toFloat() - extraMargin
        val lavaRight = (world.lavaStartTileX + world.lavaWidthTiles) * RealmLayout.TILE_SIZE.toFloat() + extraMargin
        return posX in lavaLeft..lavaRight
    }

    private fun isCloseToLiquidLake(
        posX: Float,
        world: RealmWorld,
        extraMargin: Float,
        isLakeFrozen: Boolean
    ): Boolean {
        if (isLakeFrozen || world.lakeWidthTiles <= 0) return false
        return posX in (world.lakeLeftWorldX - extraMargin)..(world.lakeRightWorldX + extraMargin)
    }

    private fun nextUnitFloat(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        if (x == 0) x = DEFAULT_SEED
        rngState = x
        return ((x ushr 8) and 0xFFFF) / 65536f
    }

    companion object {
        private const val DEFAULT_SEED = 0x51C39E47
        private const val MAX_TRACKED_NPCS = 24
        private const val INITIAL_GRACE_SEC = 10f
        private const val ROLL_INTERVAL_SEC = 1.5f
        private const val TRIGGER_CHANCE_PER_ROLL = 0.30f
        private const val CAT_PEE_MIN_IDLE_SEC = 3.8f
        private const val DRAGON_DRAG_SPEED_PX = 48f
        private const val DRAGON_TAP_STEP = 0.22f
        private const val DRAGON_HOLD_RATE = 0.72f
        private const val DRAGON_MAX_GRAB_SEC = 6.5f
        private const val BOT_DRAGON_BITE_OFFSET = 22f
        private const val WILD_DRAGON_BITE_OFFSET = 44f
        private const val BAT_CROWN_OFFSET_Y = 68f

        internal const val FRIENDLY_COOLDOWN_BASE_SEC = 26f
        private const val FRIENDLY_COOLDOWN_SPAN_SEC = 22f
        internal const val PRANK_COOLDOWN_BASE_SEC = 50f
        private const val PRANK_COOLDOWN_SPAN_SEC = 35f
        private const val NPC_COOLDOWN_BASE_SEC = 60f
        private const val NPC_COOLDOWN_SPAN_SEC = 40f
        private val EMPTY_RESULT = LivingInteractionStepResult()
    }
}
