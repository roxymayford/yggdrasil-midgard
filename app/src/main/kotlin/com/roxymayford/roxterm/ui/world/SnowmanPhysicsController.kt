package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.physics.SnowPhysicsController
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.abs
import kotlin.math.sin

/** Variasi visual pixel-art Snowman buatan para NPC roaming. */
enum class SnowmanVariant {
    TOP_HAT,
    SCARF_CARROT,
    BUCKET_HAT
}

/** Fase siklus hidup & konstruksi kolaboratif sebuah Snowman. */
enum class SnowmanBuildPhase {
    IDLE,
    GATHERING_SNOW,
    STACKING_BASE,
    STACKING_TORSO,
    FINISHING_HEAD,
    CELEBRATING,
    COMPLETE,
    MELTING
}

/**
 * State fisika & progres konstruksi satu entitas Snowman (dimutasi *in-place*, nol alokasi pada 60 Hz).
 */
class SnowmanEntity {
    var active: Boolean = false
    var x: Float = 0f
    var groundY: Float = 0f
    var buildProgress: Float = 0f
    var meltProgress: Float = 0f
    var variant: SnowmanVariant = SnowmanVariant.TOP_HAT
    var phase: SnowmanBuildPhase = SnowmanBuildPhase.IDLE
    var facingRight: Boolean = true

    // Fisika pegas sudut (damped harmonic oscillator) saat tersenggol pemain atau tertiup badai.
    var tiltAngleRad: Float = 0f
    var angularVel: Float = 0f
    var squashAmount: Float = 0f
    var squashVel: Float = 0f
    var bumpCooldownSec: Float = 0f

    fun reset() {
        active = false
        x = 0f
        groundY = 0f
        buildProgress = 0f
        meltProgress = 0f
        variant = SnowmanVariant.TOP_HAT
        phase = SnowmanBuildPhase.IDLE
        facingRight = true
        tiltAngleRad = 0f
        angularVel = 0f
        squashAmount = 0f
        squashVel = 0f
        bumpCooldownSec = 0f
    }

    /** Menerapkan impuls sudut & kompresi pegas ketika tersenggol pemain atau loncatan. */
    fun applyBumpImpulse(impulseRadPerSec: Float, squashImpulse: Float = -1.8f) {
        angularVel = (angularVel + impulseRadPerSec).coerceIn(-MAX_ANGULAR_VEL, MAX_ANGULAR_VEL)
        squashVel = (squashVel + squashImpulse).coerceIn(-4.5f, 4.5f)
        bumpCooldownSec = BUMP_COOLDOWN_SEC
    }

    companion object {
        private const val MAX_ANGULAR_VEL = 5.5f
        private const val BUMP_COOLDOWN_SEC = 0.42f
    }
}

/** Bola salju yang sedang digulung oleh NPC roaming menuju lokasi pembangunan Snowman. */
class RollingSnowballState {
    var active: Boolean = false
    var npcIndex: Int = -1
    var worldX: Float = 0f
    var worldY: Float = 0f
    var radiusPx: Float = 3f
    var rollAngleRad: Float = 0f
    var gatherOriginX: Float = 0f
    var reachedGatherPoint: Boolean = false
    var delivered: Boolean = false

    fun reset() {
        active = false
        npcIndex = -1
        worldX = 0f
        worldY = 0f
        radiusPx = 3f
        rollAngleRad = 0f
        gatherOriginX = 0f
        reachedGatherPoint = false
        delivered = false
    }
}

/** Hasil ringan 1 langkah simulasi Snowman (mutable scratchpad agar nol alokasi di loop 60 Hz). */
class SnowmanStepFeedback {
    var emitPuff: Boolean = false
    var puffX: Float = 0f
    var puffY: Float = 0f
    var puffCelebration: Boolean = false

    fun clear() {
        emitPuff = false
        puffX = 0f
        puffY = 0f
        puffCelebration = false
    }
}

/**
 * Pengontrol kolaboratif **Pembuatan Snowman oleh Beberapa NPC Roaming** beserta fisika pegas & pelelehan
 * (nol alokasi di jalur 60 Hz, murni Kotlin tanpa dependensi Android).
 *
 * Aturan utama:
 * - Snowman **tidak pernah muncul mendadak**; selalu dibangun bertahap oleh **2–3 NPC roaming Bumi**
 *   yang menggulung bola salju (sambil mengeruk salju nyata dari [SnowPhysicsController]) lalu menumpuk
 *   bagian bawah -> badan -> kepala & aksesori.
 * - Lokasi dipilih **acak** di dataran salju Bumi yang aman (jauh dari Danau, Gubuk Sarang, Meja Makan,
 *   White Door, Yggdrasil, pintu bilik bot, & Snowman lain).
 * - Rate pembuatan dibatasi secara probabilistik dengan jeda *cooldown* panjang & batas maksimum [MAX_SNOWMEN]
 *   agar dunia tetap alami dan tidak penuh/nyampah.
 */
class SnowmanPhysicsController(
    initialSeed: Int = DEFAULT_SEED
) {
    val snowmen: List<SnowmanEntity> = List(MAX_SNOWMEN) { SnowmanEntity() }
    val rollingSnowballs: List<RollingSnowballState> = List(MAX_BUILDERS) { RollingSnowballState() }
    val stepFeedback: SnowmanStepFeedback = SnowmanStepFeedback()

    private val builderNpcIndices = IntArray(MAX_BUILDERS) { -1 }
    private val builderStandOffsetX = FloatArray(MAX_BUILDERS)
    private var activeBuilderCount: Int = 0
    private var activeProjectSlot: Int = -1
    private var projectElapsedSec: Float = 0f
    private var celebrationRemainingSec: Float = 0f
    private var puffAccumSec: Float = 0f
    private var scoopAccumSec: Float = 0f

    private var buildCooldownSec: Float = INITIAL_GRACE_SEC
    private var rollAccumSec: Float = 0f
    private var rngState: Int = if (initialSeed != 0) initialSeed else DEFAULT_SEED

    /** Jumlah Snowman aktif (baik yang sedang dibangun maupun sudah jadi). */
    fun activeSnowmanCount(): Int {
        var count = 0
        for (i in snowmen.indices) {
            if (snowmen[i].active) count++
        }
        return count
    }

    /** Jumlah Snowman yang sudah selesai dibangun penuh (`COMPLETE`). */
    fun completedSnowmanCount(): Int {
        var count = 0
        for (i in snowmen.indices) {
            val sm = snowmen[i]
            if (sm.active && sm.phase == SnowmanBuildPhase.COMPLETE) count++
        }
        return count
    }

    /** Jumlah NPC roaming yang saat ini sedang aktif bekerja membangun Snowman. */
    fun currentBuilderCount(): Int = activeBuilderCount

    /** Bernilai `true` bila proyek pembangunan Snowman sedang berlangsung. */
    val isBuildInProgress: Boolean
        get() = activeProjectSlot in snowmen.indices && activeBuilderCount > 0

    /** Mengosongkan seluruh Snowman dan membebaskan semua NPC pembangun. */
    fun clear(npcs: List<AmbientAnimalNpc> = emptyList()) {
        releaseBuilders(npcs)
        for (i in snowmen.indices) {
            snowmen[i].reset()
        }
        activeProjectSlot = -1
        projectElapsedSec = 0f
        celebrationRemainingSec = 0f
        buildCooldownSec = INITIAL_GRACE_SEC
        rollAccumSec = 0f
        stepFeedback.clear()
    }

    /** Membebaskan seluruh NPC pembangun seketika (mis. saat masuk Terminal atau respawn). */
    fun releaseBuildersOnly(npcs: List<AmbientAnimalNpc>) {
        releaseBuilders(npcs)
        if (activeProjectSlot in snowmen.indices) {
            val sm = snowmen[activeProjectSlot]
            if (sm.active && sm.buildProgress < MIN_PARTIAL_KEEP_PROGRESS) {
                sm.reset()
            } else if (sm.active && sm.phase != SnowmanBuildPhase.COMPLETE) {
                sm.phase = SnowmanBuildPhase.IDLE
            }
        }
        activeProjectSlot = -1
    }

    /** Memicu proyek pembangunan secara deterministik (khusus unit test). */
    internal fun triggerBuildProjectForTest(
        world: RealmWorld,
        npcs: List<AmbientAnimalNpc>,
        forcedX: Float? = null
    ): Boolean {
        return tryStartOrResumeProject(world = world, npcs = npcs, forcedX = forcedX)
    }

    /**
     * Memajukan simulasi Snowman (penjadwalan acak ber-rate, AI kolaboratif NPC pembangun,
     * fisika pegas goyang saat tersenggol pemain, dan pelelehan pasca musim dingin).
     */
    fun step(
        dtSec: Float,
        world: RealmWorld,
        activeSeason: WorldSeason,
        schedulePhase: AmbientSchedulePhase,
        snowstormIntensity: Float,
        snowPhysics: SnowPhysicsController,
        npcs: List<AmbientAnimalNpc>,
        playerX: Float,
        playerY: Float,
        playerVx: Float,
        playerJustLanded: Boolean,
        playerLandedSpeed: Float
    ): SnowmanStepFeedback {
        stepFeedback.clear()
        if (dtSec <= 0f) return stepFeedback
        val clampedDt = dtSec.coerceAtMost(0.1f)

        val canBuildNow = activeSeason == WorldSeason.WINTER &&
            schedulePhase == AmbientSchedulePhase.FREE_ROAM &&
            snowstormIntensity < 0.25f

        // 1. Jika tidak lagi musim dingin atau NPC harus tidur/makan/berteduh badai, bebaskan NPC pembangun seketika!
        if (!canBuildNow && activeBuilderCount > 0) {
            releaseBuildersOnly(npcs)
        }

        // 2. Perbarui fisika pegas & pelelehan untuk seluruh Snowman aktif.
        updateSnowmanPhysicsAndMelting(
            dtSec = clampedDt,
            activeSeason = activeSeason,
            snowstormIntensity = snowstormIntensity,
            playerX = playerX,
            playerY = playerY,
            playerVx = playerVx,
            playerJustLanded = playerJustLanded,
            playerLandedSpeed = playerLandedSpeed
        )

        if (!canBuildNow) {
            return stepFeedback
        }

        // 3. Jika sedang ada proyek konstruksi aktif, jalankan kolaborasi NPC pembangun.
        if (activeProjectSlot in snowmen.indices && activeBuilderCount > 0) {
            stepActiveBuildProject(
                dtSec = clampedDt,
                snowPhysics = snowPhysics,
                npcs = npcs
            )
            return stepFeedback
        }

        // 4. Belum ada proyek aktif -> hitung cooldown & undian acak dengan rate terkontrol agar tidak nyampah!
        if (buildCooldownSec > 0f) {
            buildCooldownSec = (buildCooldownSec - clampedDt).coerceAtLeast(0f)
            return stepFeedback
        }

        if (snowPhysics.averageValidSnowDepthPx() < MIN_SNOW_DEPTH_FOR_BUILD_PX) {
            return stepFeedback
        }

        val hasPartial = findIncompleteSnowmanSlot() >= 0
        val currentTotal = activeSnowmanCount()
        if (!hasPartial && currentTotal >= MAX_SNOWMEN) {
            return stepFeedback
        }

        rollAccumSec += clampedDt
        if (rollAccumSec >= ROLL_INTERVAL_SEC) {
            rollAccumSec = 0f
            val chance = when {
                hasPartial -> 0.55f
                currentTotal == 0 -> CHANCE_AT_ZERO_SNOWMEN
                currentTotal == 1 -> CHANCE_AT_ONE_SNOWMAN
                else -> CHANCE_AT_TWO_SNOWMEN
            }
            if (nextUnitFloat() <= chance) {
                val started = tryStartOrResumeProject(world = world, npcs = npcs, forcedX = null)
                if (started) {
                    buildCooldownSec = nextCooldownSec()
                }
            }
        }

        return stepFeedback
    }

    private fun updateSnowmanPhysicsAndMelting(
        dtSec: Float,
        activeSeason: WorldSeason,
        snowstormIntensity: Float,
        playerX: Float,
        playerY: Float,
        playerVx: Float,
        playerJustLanded: Boolean,
        playerLandedSpeed: Float
    ) {
        val windTorque = if (activeSeason == WorldSeason.WINTER && snowstormIntensity > 0.35f) {
            -snowstormIntensity * 0.48f
        } else {
            0f
        }

        for (i in snowmen.indices) {
            val sm = snowmen[i]
            if (!sm.active) continue

            if (sm.bumpCooldownSec > 0f) {
                sm.bumpCooldownSec = (sm.bumpCooldownSec - dtSec).coerceAtLeast(0f)
            }

            // Pelelehan alami saat musim berubah keluar dari Winter.
            if (activeSeason != WorldSeason.WINTER) {
                sm.phase = SnowmanBuildPhase.MELTING
                sm.meltProgress = (sm.meltProgress + MELT_RATE_PER_SEC * dtSec).coerceAtMost(1f)
                if (sm.meltProgress >= 1f) {
                    sm.reset()
                    continue
                }
            } else if (sm.meltProgress > 0f) {
                sm.meltProgress = (sm.meltProgress - 0.15f * dtSec).coerceAtLeast(0f)
            }

            // Interaksi tumbukan fisik saat pemain berlari melewati atau mendarat di dekat Snowman.
            if (sm.buildProgress >= 0.25f && sm.bumpCooldownSec <= 0f) {
                val dx = playerX - sm.x
                val dy = abs(playerY - sm.groundY)
                if (abs(dx) < 22f && dy < 34f && abs(playerVx) > 45f) {
                    val pushDir = if (playerVx >= 0f) 1f else -1f
                    val speedScale = (abs(playerVx) / 155f).coerceIn(0.45f, 1.25f)
                    sm.applyBumpImpulse(
                        impulseRadPerSec = pushDir * (2.6f * speedScale),
                        squashImpulse = -1.6f * speedScale
                    )
                    emitPuff(sm.x, sm.groundY - 22f * sm.buildProgress, celebration = false)
                } else if (playerJustLanded && abs(dx) < 42f && dy < 16f && playerLandedSpeed > 120f) {
                    val awayDir = if (sm.x >= playerX) 1f else -1f
                    val impactScale = (playerLandedSpeed / 360f).coerceIn(0.4f, 1.1f)
                    sm.applyBumpImpulse(
                        impulseRadPerSec = awayDir * 2.2f * impactScale,
                        squashImpulse = -2.2f * impactScale
                    )
                    emitPuff(sm.x, sm.groundY - 14f, celebration = false)
                }
            }

            // Integrasi pegas sudut teredam (angular spring-damper) & squash-stretch elastis.
            val angularAcc = -WOBBLE_STIFFNESS * sm.tiltAngleRad - WOBBLE_DAMPING * sm.angularVel + windTorque
            sm.angularVel += angularAcc * dtSec
            sm.tiltAngleRad = (sm.tiltAngleRad + sm.angularVel * dtSec).coerceIn(-MAX_TILT_RAD, MAX_TILT_RAD)

            val squashAcc = -SQUASH_STIFFNESS * sm.squashAmount - SQUASH_DAMPING * sm.squashVel
            sm.squashVel += squashAcc * dtSec
            sm.squashAmount = (sm.squashAmount + sm.squashVel * dtSec).coerceIn(-0.24f, 0.24f)

            if (abs(sm.tiltAngleRad) < 0.002f && abs(sm.angularVel) < 0.005f && windTorque == 0f) {
                sm.tiltAngleRad = 0f
                sm.angularVel = 0f
            }
            if (abs(sm.squashAmount) < 0.002f && abs(sm.squashVel) < 0.005f) {
                sm.squashAmount = 0f
                sm.squashVel = 0f
            }
        }
    }

    private fun tryStartOrResumeProject(
        world: RealmWorld,
        npcs: List<AmbientAnimalNpc>,
        forcedX: Float?
    ): Boolean {
        val existingPartialSlot = findIncompleteSnowmanSlot()
        val slot = if (existingPartialSlot >= 0) existingPartialSlot else findFreeSnowmanSlot()
        if (slot < 0) return false

        val targetX: Float
        val targetY = world.spawnY
        val isResume = existingPartialSlot >= 0
        if (isResume) {
            targetX = snowmen[slot].x
        } else {
            val pickedX = forcedX ?: pickRandomValidLocationX(world) ?: return false
            targetX = pickedX
        }

        // Rekrut 2..3 NPC roaming Bumi yang sedang bebas (wajib minimal 2 agar benar-benar kolaboratif!).
        val recruited = recruitEarthBuilders(npcs, targetX)
        if (recruited < MIN_BUILDERS) {
            releaseBuilders(npcs)
            return false
        }

        val sm = snowmen[slot]
        if (!isResume) {
            sm.reset()
            sm.active = true
            sm.x = targetX
            sm.groundY = targetY
            sm.buildProgress = 0f
            sm.variant = SnowmanVariant.entries[nextPositiveInt() % SnowmanVariant.entries.size]
            sm.facingRight = (nextPositiveInt() and 1) == 0
        }
        sm.phase = if (sm.buildProgress < 0.05f) {
            SnowmanBuildPhase.GATHERING_SNOW
        } else {
            phaseForProgress(sm.buildProgress)
        }

        activeProjectSlot = slot
        projectElapsedSec = 0f
        celebrationRemainingSec = 0f
        puffAccumSec = 0f
        scoopAccumSec = 0f

        // Siapkan titik keruk bola salju kiri/kanan bagi setiap NPC pembangun darat.
        val earthMinSafeX = (world.lakeStartTileX + world.lakeWidthTiles + 2) * RealmLayout.TILE_SIZE.toFloat()
        val earthMaxSafeX = (world.zoneBounds.heavenStartTileX - 3) * RealmLayout.TILE_SIZE.toFloat()
        for (b in 0 until activeBuilderCount) {
            val npcIdx = builderNpcIndices[b]
            val npc = npcs[npcIdx]
            val ball = rollingSnowballs[b]
            ball.reset()
            val sideSign = if (b % 2 == 0) -1f else 1f
            builderStandOffsetX[b] = if (npc.isFlying) {
                sideSign * 14f
            } else {
                sideSign * (22f + (b / 2) * 12f)
            }
            if (!npc.isFlying && sm.phase == SnowmanBuildPhase.GATHERING_SNOW) {
                val gatherDist = 48f + nextUnitFloat() * 34f
                val gatherX = (targetX + sideSign * gatherDist).coerceIn(earthMinSafeX, earthMaxSafeX)
                ball.active = true
                ball.npcIndex = npcIdx
                ball.gatherOriginX = gatherX
                ball.worldX = npc.x
                ball.worldY = targetY
                ball.radiusPx = 2.6f
                ball.reachedGatherPoint = abs(npc.x - gatherX) < 14f
                ball.delivered = false
            }
        }
        return true
    }

    private fun recruitEarthBuilders(npcs: List<AmbientAnimalNpc>, targetX: Float): Int {
        activeBuilderCount = 0
        for (i in builderNpcIndices.indices) {
            builderNpcIndices[i] = -1
        }
        val desiredCount = if (nextUnitFloat() < 0.55f) MAX_BUILDERS else MIN_BUILDERS

        // Utamakan NPC darat Bumi terdekat dulu, baru tambahkan kelelawar terbang sebagai penghias bila perlu.
        for (pass in 0..1) {
            val wantFlying = pass == 1
            while (activeBuilderCount < desiredCount) {
                var bestIdx = -1
                var bestDist = Float.MAX_VALUE
                for (i in npcs.indices) {
                    val npc = npcs[i]
                    if (!npc.isEarthResident) continue
                    if (npc.isFlying != wantFlying) continue
                    if (npc.controlledByInteraction || npc.controlledBySnowmanBuild) continue
                    if (npc.activeSchedulePhase != AmbientSchedulePhase.FREE_ROAM) continue
                    if (npc.behavior == AmbientAnimalState.SLEEP) continue
                    val dist = abs(npc.x - targetX)
                    if (dist < bestDist) {
                        bestDist = dist
                        bestIdx = i
                    }
                }
                if (bestIdx < 0) break
                val chosen = npcs[bestIdx]
                chosen.controlledBySnowmanBuild = true
                builderNpcIndices[activeBuilderCount] = bestIdx
                activeBuilderCount++
            }
        }
        return activeBuilderCount
    }

    private fun stepActiveBuildProject(
        dtSec: Float,
        snowPhysics: SnowPhysicsController,
        npcs: List<AmbientAnimalNpc>
    ) {
        val slot = activeProjectSlot
        if (slot !in snowmen.indices) {
            releaseBuilders(npcs)
            activeProjectSlot = -1
            return
        }
        val sm = snowmen[slot]
        if (!sm.active) {
            releaseBuilders(npcs)
            activeProjectSlot = -1
            return
        }

        projectElapsedSec += dtSec
        puffAccumSec += dtSec
        scoopAccumSec += dtSec

        when (sm.phase) {
            SnowmanBuildPhase.GATHERING_SNOW -> {
                var allDelivered = true
                for (b in 0 until activeBuilderCount) {
                    val npcIdx = builderNpcIndices[b]
                    if (npcIdx !in npcs.indices) continue
                    val npc = npcs[npcIdx]
                    val ball = rollingSnowballs[b]
                    if (npc.isFlying) {
                        val hoverX = sm.x + sin((projectElapsedSec * 2.4f + b).toDouble()).toFloat() * 22f
                        val hoverY = sm.groundY - 46f + sin((projectElapsedSec * 3.8f).toDouble()).toFloat() * 6f
                        moveBuilderNpc(npc, hoverX, hoverY, sm.x, dtSec, AmbientAnimalState.FLY)
                        continue
                    }

                    if (!ball.reachedGatherPoint) {
                        allDelivered = false
                        val arrived = moveBuilderNpc(
                            npc = npc,
                            targetX = ball.gatherOriginX,
                            targetY = sm.groundY,
                            faceTargetX = ball.gatherOriginX,
                            dtSec = dtSec,
                            moveClip = AmbientAnimalState.RUN
                        )
                        ball.worldX = npc.x + (if (npc.facingRight) 10f else -10f)
                        ball.worldY = sm.groundY
                        ball.radiusPx = 2.4f
                        if (arrived) {
                            ball.reachedGatherPoint = true
                        }
                    } else if (!ball.delivered) {
                        val deliverX = sm.x + builderStandOffsetX[b] * 0.72f
                        val prevX = npc.x
                        val arrived = moveBuilderNpc(
                            npc = npc,
                            targetX = deliverX,
                            targetY = sm.groundY,
                            faceTargetX = sm.x,
                            dtSec = dtSec,
                            moveClip = AmbientAnimalState.WALK
                        )
                        val moved = abs(npc.x - prevX)
                        val pushSign = if (sm.x >= npc.x) 1f else -1f
                        ball.worldX = npc.x + pushSign * (11f + ball.radiusPx * 0.5f)
                        ball.worldY = sm.groundY
                        ball.radiusPx = (ball.radiusPx + moved * 0.065f).coerceAtMost(7.2f)
                        ball.rollAngleRad = (ball.rollAngleRad + pushSign * moved * 0.14f) % 6.283f
                        if (scoopAccumSec >= 0.12f && moved > 0.2f) {
                            snowPhysics.scoopSnowForSnowball(ball.worldX, radiusWorld = 7f, amount = 1.15f)
                        }
                        if (arrived) {
                            ball.delivered = true
                            ball.active = false
                            emitPuff(sm.x, sm.groundY - 6f, celebration = false)
                        } else {
                            allDelivered = false
                        }
                    }
                }
                if (scoopAccumSec >= 0.12f) {
                    scoopAccumSec = 0f
                }

                // Transisi ke penumpukan dasar setelah semua bola salju tiba (atau batas waktu 7.5s).
                if (allDelivered || projectElapsedSec >= MAX_GATHER_TIME_SEC) {
                    for (b in 0 until activeBuilderCount) {
                        rollingSnowballs[b].active = false
                    }
                    sm.phase = SnowmanBuildPhase.STACKING_BASE
                    sm.buildProgress = maxOf(sm.buildProgress, 0.08f)
                    sm.squashVel = -1.8f
                    snowPhysics.applyFootprintCompression(
                        worldX = sm.x,
                        worldY = sm.groundY,
                        groundSurfaceWorldY = sm.groundY,
                        footHalfWidthWorld = 13f,
                        velocityX = 0f,
                        pressure = 0.75f
                    )
                    emitPuff(sm.x, sm.groundY - 8f, celebration = false)
                }
            }

            SnowmanBuildPhase.STACKING_BASE,
            SnowmanBuildPhase.STACKING_TORSO,
            SnowmanBuildPhase.FINISHING_HEAD -> {
                var buildersAtSite = 0
                for (b in 0 until activeBuilderCount) {
                    val npcIdx = builderNpcIndices[b]
                    if (npcIdx !in npcs.indices) continue
                    val npc = npcs[npcIdx]
                    val standX = sm.x + builderStandOffsetX[b]
                    val standY = if (npc.isFlying) {
                        sm.groundY - (26f + sm.buildProgress * 24f) + sin((projectElapsedSec * 4.5f + b).toDouble()).toFloat() * 4f
                    } else {
                        sm.groundY
                    }
                    val arrived = moveBuilderNpc(
                        npc = npc,
                        targetX = standX,
                        targetY = standY,
                        faceTargetX = sm.x,
                        dtSec = dtSec,
                        moveClip = if (npc.isFlying) AmbientAnimalState.FLY else AmbientAnimalState.WALK
                    )
                    if (arrived || npc.isFlying) {
                        buildersAtSite++
                        npc.facingRight = sm.x >= npc.x
                        npc.behavior = when {
                            npc.isFlying -> AmbientAnimalState.FLY
                            ((projectElapsedSec * 2.2f + b).toInt() % 3) == 0 -> AmbientAnimalState.SPECIAL
                            else -> AmbientAnimalState.JUMP
                        }
                        // Gerak menepuk & melompat kecil saat menumpuk badan/kepala Snowman.
                        if (!npc.isFlying) {
                            val hop = abs(sin((projectElapsedSec * 5.2f + b * 1.4f).toDouble()).toFloat()) * 4.5f
                            npc.y = sm.groundY - hop
                        }
                    }
                }

                val effectiveWorkers = maxOf(1, buildersAtSite)
                val buildRate = BASE_BUILD_PROGRESS_PER_SEC + WORKER_BUILD_BONUS_PER_SEC * effectiveWorkers
                val prevPhase = sm.phase
                sm.buildProgress = (sm.buildProgress + buildRate * dtSec).coerceIn(0f, 1f)
                val nextPhase = phaseForProgress(sm.buildProgress)
                if (nextPhase != prevPhase) {
                    sm.phase = nextPhase
                    sm.squashVel = -2.4f
                    emitPuff(sm.x, sm.groundY - 12f - sm.buildProgress * 22f, celebration = false)
                }

                if (puffAccumSec >= 0.45f) {
                    puffAccumSec = 0f
                    emitPuff(
                        x = sm.x + (nextUnitFloat() - 0.5f) * 14f,
                        y = sm.groundY - 8f - sm.buildProgress * 26f,
                        celebration = false
                    )
                }

                if (sm.buildProgress >= 1f) {
                    sm.phase = SnowmanBuildPhase.CELEBRATING
                    sm.squashVel = -3.6f
                    sm.angularVel = 1.6f
                    celebrationRemainingSec = CELEBRATION_DURATION_SEC
                    emitPuff(sm.x, sm.groundY - 34f, celebration = true)
                }
            }

            SnowmanBuildPhase.CELEBRATING -> {
                celebrationRemainingSec -= dtSec
                for (b in 0 until activeBuilderCount) {
                    val npcIdx = builderNpcIndices[b]
                    if (npcIdx !in npcs.indices) continue
                    val npc = npcs[npcIdx]
                    npc.facingRight = sm.x >= npc.x
                    npc.behavior = if (npc.isFlying) AmbientAnimalState.FLY else AmbientAnimalState.AFFECTION
                    if (!npc.isFlying) {
                        val happyHop = abs(sin((celebrationRemainingSec * 7.5f + b).toDouble()).toFloat()) * 6f
                        npc.y = sm.groundY - happyHop
                    }
                }
                if (celebrationRemainingSec <= 0f) {
                    sm.phase = SnowmanBuildPhase.COMPLETE
                    releaseBuilders(npcs)
                    activeProjectSlot = -1
                    buildCooldownSec = nextCooldownSec()
                }
            }

            SnowmanBuildPhase.IDLE,
            SnowmanBuildPhase.COMPLETE,
            SnowmanBuildPhase.MELTING -> {
                releaseBuilders(npcs)
                activeProjectSlot = -1
            }
        }
    }

    private fun moveBuilderNpc(
        npc: AmbientAnimalNpc,
        targetX: Float,
        targetY: Float,
        faceTargetX: Float,
        dtSec: Float,
        moveClip: AmbientAnimalState
    ): Boolean {
        val dx = targetX - npc.x
        val dy = targetY - npc.y
        val speed = maxOf(npc.moveSpeedPxPerSec * 1.35f, 38f)
        val step = speed * dtSec
        val arrivedX: Boolean
        if (abs(dx) <= step + 2f) {
            npc.x = targetX
            arrivedX = true
        } else {
            npc.x += if (dx > 0f) step else -step
            arrivedX = false
        }
        val arrivedY: Boolean
        if (abs(dy) <= step + 2f) {
            npc.y = targetY
            arrivedY = true
        } else {
            npc.y += if (dy > 0f) step else -step
            arrivedY = false
        }
        npc.facingRight = if (abs(dx) > 2f) dx >= 0f else faceTargetX >= npc.x
        npc.behavior = moveClip
        return arrivedX && arrivedY
    }

    private fun releaseBuilders(npcs: List<AmbientAnimalNpc>) {
        for (b in 0 until activeBuilderCount) {
            val idx = builderNpcIndices[b]
            if (idx in npcs.indices) {
                val npc = npcs[idx]
                npc.controlledBySnowmanBuild = false
                if (!npc.isFlying) {
                    npc.y = npc.baseY
                }
                npc.behavior = AmbientAnimalState.WALK
            }
            builderNpcIndices[b] = -1
            rollingSnowballs[b].reset()
        }
        activeBuilderCount = 0
    }

    private fun pickRandomValidLocationX(world: RealmWorld): Float? {
        val tileSize = RealmLayout.TILE_SIZE.toFloat()
        val minX = (world.lakeStartTileX + world.lakeWidthTiles + 3) * tileSize
        val maxX = (world.zoneBounds.heavenStartTileX - 4) * tileSize
        if (maxX <= minX + 32f) return null

        for (attempt in 0 until LOCATION_PICK_ATTEMPTS) {
            val candidateX = minX + nextUnitFloat() * (maxX - minX)
            if (isLocationClear(candidateX, world)) {
                return candidateX
            }
        }
        return null
    }

    /** Memeriksa apakah koordinat [worldX] bebas dari Danau, Gubuk, Meja Makan, Pintu, Yggdrasil, NPC statis, & Snowman lain. */
    fun isLocationClear(worldX: Float, world: RealmWorld): Boolean {
        val tileSize = RealmLayout.TILE_SIZE.toFloat()
        val earthMin = (world.zoneBounds.hellEndTileX + 2) * tileSize
        val earthMax = (world.zoneBounds.heavenStartTileX - 2) * tileSize
        if (worldX < earthMin || worldX > earthMax) return false
        if (worldX in (world.lakeLeftWorldX - 44f)..(world.lakeRightWorldX + 44f)) return false
        if (worldX in (world.nestShelter.leftWallX - 30f)..(world.nestShelter.rightWallX + 30f)) return false
        if (abs(worldX - world.diningX) < 88f) return false
        if (abs(worldX - world.whiteDoorX) < 52f) return false
        if (abs(worldX - world.yggdrasilX) < 64f) return false
        if (abs(worldX - world.butlerX) < 36f) return false
        if (abs(worldX - world.erebusX) < 36f) return false

        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (abs(worldX - booth.doorX) < 40f) return false
        }
        for (i in snowmen.indices) {
            val sm = snowmen[i]
            if (sm.active && abs(worldX - sm.x) < MIN_SNOWMAN_SPACING_PX) return false
        }
        return true
    }

    private fun phaseForProgress(progress: Float): SnowmanBuildPhase = when {
        progress < 0.36f -> SnowmanBuildPhase.STACKING_BASE
        progress < 0.72f -> SnowmanBuildPhase.STACKING_TORSO
        else -> SnowmanBuildPhase.FINISHING_HEAD
    }

    private fun findIncompleteSnowmanSlot(): Int {
        for (i in snowmen.indices) {
            val sm = snowmen[i]
            if (sm.active && sm.buildProgress < 1f && sm.phase != SnowmanBuildPhase.MELTING) {
                return i
            }
        }
        return -1
    }

    private fun findFreeSnowmanSlot(): Int {
        for (i in snowmen.indices) {
            if (!snowmen[i].active) return i
        }
        return -1
    }

    private fun emitPuff(x: Float, y: Float, celebration: Boolean) {
        stepFeedback.emitPuff = true
        stepFeedback.puffX = x
        stepFeedback.puffY = y
        stepFeedback.puffCelebration = celebration
    }

    private fun nextCooldownSec(): Float =
        MIN_POST_BUILD_COOLDOWN_SEC + nextUnitFloat() * (MAX_POST_BUILD_COOLDOWN_SEC - MIN_POST_BUILD_COOLDOWN_SEC)

    private fun nextPositiveInt(): Int {
        var s = rngState
        s = s xor (s shl 13)
        s = s xor (s ushr 17)
        s = s xor (s shl 5)
        rngState = s
        return s and 0x7FFFFFFF
    }

    private fun nextUnitFloat(): Float = (nextPositiveInt() % 10_000) / 10_000f

    companion object {
        const val MAX_SNOWMEN = 3
        const val MIN_BUILDERS = 2
        const val MAX_BUILDERS = 3
        const val MIN_SNOWMAN_SPACING_PX = 112f
        private const val DEFAULT_SEED = 0x51A09C3D
        private const val INITIAL_GRACE_SEC = 10f
        private const val ROLL_INTERVAL_SEC = 10f
        private const val MIN_POST_BUILD_COOLDOWN_SEC = 48f
        private const val MAX_POST_BUILD_COOLDOWN_SEC = 74f
        private const val CHANCE_AT_ZERO_SNOWMEN = 0.38f
        private const val CHANCE_AT_ONE_SNOWMAN = 0.24f
        private const val CHANCE_AT_TWO_SNOWMEN = 0.13f
        private const val MIN_SNOW_DEPTH_FOR_BUILD_PX = 2.0f
        private const val MIN_PARTIAL_KEEP_PROGRESS = 0.18f
        private const val MAX_GATHER_TIME_SEC = 7.5f
        private const val BASE_BUILD_PROGRESS_PER_SEC = 0.058f
        private const val WORKER_BUILD_BONUS_PER_SEC = 0.022f
        private const val CELEBRATION_DURATION_SEC = 1.35f
        private const val MELT_RATE_PER_SEC = 0.062f
        private const val LOCATION_PICK_ATTEMPTS = 24
        private const val WOBBLE_STIFFNESS = 52f
        private const val WOBBLE_DAMPING = 5.4f
        private const val MAX_TILT_RAD = 0.34f
        private const val SQUASH_STIFFNESS = 70f
        private const val SQUASH_DAMPING = 8.0f
    }
}
