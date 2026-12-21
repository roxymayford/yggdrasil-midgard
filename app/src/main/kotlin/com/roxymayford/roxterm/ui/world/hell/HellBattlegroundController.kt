package com.roxymayford.roxterm.ui.world.hell

import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.TileType
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Mesin simulasi 60 Hz untuk **Hell Battleground 4-Seksi**:
 * - **SEC 1 (*Ashen Outskirts*):** Koridor masuk dengan 2–3 Skeleton tersebar longgar (tidak ramai).
 * - **SEC 2 (*Arcane Obsidian Halls*):** Aula platform obsidian tempat Evil Wizard melompat & blink (spawn rate dinamis).
 * - **SEC 3 (*Crimson Threshold*):** Jembatan gerbang tenang bebas mob sebelum masuk ruang Boss.
 * - **SEC 4 (*Demon Lord's Sanctum*):** Ruang khusus Boss Overlord dengan 3 platform tempur —
 *   Boss menantang bahkan di `EASY` mode (lompat naik platform, Fire Nova, Meteor Rain, & Phase II Fire Tornado)!
 */
class HellBattlegroundController {

    var isBattleModeActive: Boolean = false
        private set
    var isPaused: Boolean = false
        private set

    var activeForm: HellHeroForm = HellHeroForm.HELL_KNIGHT
        private set
    var difficulty: HellDifficulty = HellDifficulty.NORMAL
        private set
    var currentSection: HellSection = HellSection.SEC_1_OUTSKIRTS
        private set

    var heroHp: Float = activeForm.maxHp
        private set
    var heroSp: Float = activeForm.maxSp
        private set
    var heroAnimClip: String = "idle"
        private set
    var heroAnimElapsedMs: Long = 0L
        private set
    var heroActionLockSec: Float = 0f
        private set
    var heroInvulnSec: Float = 0f
        private set
    var heroSuperArmorSec: Float = 0f
        private set
    var heroGuaranteedCrit: Boolean = false
        private set
    var heroHurtFlashSec: Float = 0f
        private set
    var heroDashVelocityX: Float = 0f
        private set
    var heroDashTimeSec: Float = 0f
        private set
    /** Sisa waktu Hell Knight memegang pedang sebelum menyarungkannya saat diam 4–7 detik (`5.5s`). */
    var knightWeaponArmedSec: Float = KNIGHT_ARMED_IDLE_SHEATHE_SEC
        private set

    // Cooldown seluruh aksi tempur & swap form
    var basicAtkCdSec: Float = 0f
        private set
    var dashCdSec: Float = 0f
        private set
    var skillCdSec: Float = 0f
        private set
    var ultCdSec: Float = 0f
        private set
    var morphCdSec: Float = 0f
        private set

    // Animasi Switch Mode & Pixel Explode Morph
    var morphAnimRemainingSec: Float = 0f
        private set
    var morphAnimTotalSec: Float = MORPH_ANIM_DURATION_SEC
        private set
    var morphBurstX: Float = 0f
        private set
    var morphBurstY: Float = 0f
    var switchBannerRemainingSec: Float = 0f
        private set
    var isSwitchingToBattle: Boolean = false
        private set

    // Timeout kematian 180 detik & status pemulihan Yggdrasil
    var deathTimeoutRemainingSec: Float = 0f
        private set
    var isHealingAtYggdrasil: Boolean = false
        private set
    private var yggdrasilHealTextAccumSec: Float = 0f
    private var deathNoticeCooldownSec: Float = 0f

    // Daftar musuh, platform per seksi, & kolam VFX/floating-text (zero-allocation!)
    val enemies: MutableList<HellEnemyEntity> = ArrayList(12)
    val platforms: MutableList<HellPlatformLedge> = ArrayList(14)
    val activeVfx: Array<HellActiveVfx> = Array(MAX_VFX_SLOTS) { HellActiveVfx() }
    val floatingTexts: Array<HellFloatingText> = Array(MAX_FLOATING_TEXTS) { HellFloatingText() }

    private var currentWorld: RealmWorld? = null
    private var arenaLeftX: Float = 48f
    private var bossSanctumRightX: Float = 928f
    private var thresholdRightX: Float = 1216f
    private var arcaneHallsRightX: Float = 2048f
    private var arenaRightX: Float = 3456f
    private var floorY: Float = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
    private var arenaInitializedForWidth: Float = -1f
    private var rngSeed: Long = 0x5EED_CAFE_1337L
    private var attackComboToggle: Boolean = false

    // Flag audio internal untuk 1 tick simulasi
    private var tickBossRoar: Boolean = false
    private var tickBossSlam: Boolean = false
    private var tickBossDefeated: Boolean = false
    private var tickHeroHurt: Boolean = false
    private var tickMorphBurst: Boolean = false

    private fun floorSurfaceYAt(x: Float): Float =
        currentWorld?.hellGroundSurfaceYAt(x) ?: floorY

    private fun isReedPitAt(worldX: Float): Boolean {
        val world = currentWorld ?: return false
        val tx = (worldX / RealmLayout.TILE_SIZE).toInt().coerceIn(0, world.tileMap.width - 1)
        if (tx in 32..37) return true
        if (tx >= world.lavaStartTileX && world.zoneBounds.zoneAtTile(tx) == WorldZone.HELL) {
            return true
        }
        return world.tileMap.tileAt(tx, RealmLayout.GROUND_SURFACE_ROW) == TileType.LAVA
    }

    private fun safeGroundSpawnX(rawX: Float, minX: Float, maxX: Float): Float {
        val clamped = rawX.coerceIn(minX, maxX)
        if (!isReedPitAt(clamped)) return clamped
        val tilePx = RealmLayout.TILE_SIZE.toFloat()
        for (step in 1..12) {
            val left = (clamped - step * tilePx).coerceIn(minX, maxX)
            if (!isReedPitAt(left)) return left
            val right = (clamped + step * tilePx).coerceIn(minX, maxX)
            if (!isReedPitAt(right)) return right
        }
        return clamped
    }

    /** Menentukan seksi Hell berdasarkan koordinat X pemain. */
    fun resolveSectionAt(worldX: Float): HellSection = when {
        worldX <= bossSanctumRightX -> HellSection.SEC_4_BOSS_SANCTUM
        worldX <= thresholdRightX -> HellSection.SEC_3_THRESHOLD
        worldX <= arcaneHallsRightX -> HellSection.SEC_2_ARCANE_HALLS
        else -> HellSection.SEC_1_OUTSKIRTS
    }

    /** Menyetel ulang arena 4-seksi Hell berdasarkan geometri [world] dan [difficulty] aktif. */
    fun ensureArenaInitialized(world: RealmWorld, forceReset: Boolean = false) {
        currentWorld = world
        val left = RealmLayout.TILE_SIZE * 1.5f
        val right = (world.lavaStartTileX - 1) * RealmLayout.TILE_SIZE.toFloat()
        val fY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        if (!forceReset && abs(arenaInitializedForWidth - (right - left)) < 1f && enemies.isNotEmpty()) {
            return
        }
        arenaLeftX = left
        arenaRightX = right.coerceAtLeast(left + 1200f)
        bossSanctumRightX = world.hellBossSanctumRightX.coerceIn(left + 320f, arenaRightX - 480f)
        thresholdRightX = world.hellThresholdRightX.coerceIn(bossSanctumRightX + 160f, arenaRightX - 320f)
        arcaneHallsRightX = world.hellArcaneHallsRightX.coerceIn(thresholdRightX + 240f, arenaRightX - 160f)
        floorY = fY
        arenaInitializedForWidth = arenaRightX - arenaLeftX

        platforms.clear()
        // Platform khusus tempur Section 1 (Starlit Meadow), Section 2 (Floating Canopy), & Section 4 (Boss Sanctum)
        // dimuat langsung dari world.hellBattlePlatforms (tanpa bergantung pada booth NPC).
        for (i in world.hellBattlePlatforms.indices) {
            val bp = world.hellBattlePlatforms[i]
            platforms.add(
                HellPlatformLedge(
                    sectionIndex = bp.sectionIndex,
                    leftX = bp.leftX,
                    rightX = bp.rightX,
                    surfaceY = bp.surfaceY
                )
            )
        }
        if (platforms.none { it.sectionIndex == 4 }) {
            val mid = (arenaLeftX + bossSanctumRightX) * 0.5f
            platforms.add(HellPlatformLedge(4, mid - 96f, mid + 96f, floorY - 128f))
        }

        spawnEnemyRoster()
        clearTransientVfx()
    }

    /** Mengubah tingkat kesulitan (`EASY` | `NORMAL` | `HARD`) dan menyegarkan komposisi musuh. */
    fun setDifficulty(newDifficulty: HellDifficulty, world: RealmWorld) {
        if (difficulty == newDifficulty) return
        difficulty = newDifficulty
        ensureArenaInitialized(world, forceReset = true)
    }

    fun setPaused(paused: Boolean) {
        isPaused = paused && isBattleModeActive
    }

    /** Mengatur wujud tempur pilihan sebelum atau saat bertarung. */
    fun selectForm(form: HellHeroForm) {
        if (activeForm == form) return
        val hpRatio = (heroHp / activeForm.maxHp).coerceIn(0.05f, 1f)
        activeForm = form
        heroHp = (activeForm.maxHp * hpRatio).coerceIn(1f, activeForm.maxHp)
        heroSp = heroSp.coerceAtMost(activeForm.maxSp)
    }

    /** Memicu perpindahan wujud tempur (`HELL_KNIGHT` <-> `NIGHTBORNE`) dengan cooldown `6.0s` + Pixel Explode! */
    fun requestSwapForm(playerX: Float, playerY: Float): Boolean {
        if (!isBattleModeActive || isPaused || morphCdSec > 0f || heroHp <= 0f) return false
        val nextForm = activeForm.other()
        val hpRatio = (heroHp / activeForm.maxHp).coerceIn(0.05f, 1f)
        activeForm = nextForm
        heroHp = (activeForm.maxHp * hpRatio).coerceIn(1f, activeForm.maxHp)
        heroSp = heroSp.coerceAtMost(activeForm.maxSp)
        morphCdSec = MORPH_SWAP_COOLDOWN_SEC
        heroInvulnSec = maxOf(heroInvulnSec, 0.45f)
        if (activeForm == HellHeroForm.HELL_KNIGHT) {
            knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
        }
        triggerMorphBurst(playerX, playerY, toBattle = true)
        spawnFloatingText(
            text = "${activeForm.metaTag} FORM!",
            x = playerX,
            y = playerY - 64f,
            colorArgb = activeForm.accentColorArgb,
            isCrit = true
        )
        return true
    }

    /** Memasuki Battle Mode saat menyeberang ke Hell (ditolak jika masih dalam timeout kematian 180s). */
    fun tryEnterBattleMode(playerX: Float, playerY: Float, world: RealmWorld): Boolean {
        if (deathTimeoutRemainingSec > 0f) return false
        if (isBattleModeActive) return true
        ensureArenaInitialized(world)
        isBattleModeActive = true
        isPaused = false
        currentSection = resolveSectionAt(playerX)
        heroInvulnSec = 0.65f
        knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
        triggerMorphBurst(playerX, playerY, toBattle = true)
        switchBannerRemainingSec = SWITCH_BANNER_DURATION_SEC
        isSwitchingToBattle = true
        return true
    }

    /** Keluar dari Battle Mode (balik ke wujud Devil biasa + orientasi normal). */
    fun exitBattleMode(playerX: Float, playerY: Float) {
        if (!isBattleModeActive) return
        isBattleModeActive = false
        isPaused = false
        heroDashTimeSec = 0f
        heroDashVelocityX = 0f
        triggerMorphBurst(playerX, playerY, toBattle = false)
        switchBannerRemainingSec = SWITCH_BANNER_DURATION_SEC * 0.75f
        isSwitchingToBattle = false
        clearTransientVfx()
    }

    /** Menjalankan serangan dasar (`ATK`) sesuai meta form aktif. */
    fun triggerBasicAttack(playerX: Float, playerY: Float, facingRight: Boolean): HellActionFeedback {
        if (!isBattleModeActive || isPaused || basicAtkCdSec > 0f || heroHp <= 0f) return HellActionFeedback()
        basicAtkCdSec = activeForm.basicAtkCooldownSec
        heroActionLockSec = 0.24f
        heroAnimElapsedMs = 0L
        if (activeForm == HellHeroForm.HELL_KNIGHT) {
            knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
        }
        attackComboToggle = !attackComboToggle
        heroAnimClip = when (activeForm) {
            HellHeroForm.NIGHTBORNE -> "attack"
            HellHeroForm.HELL_KNIGHT -> if (attackComboToggle) "combo" else "attack"
        }
        val dir = if (facingRight) 1f else -1f
        val hitX = playerX + dir * (if (activeForm == HellHeroForm.NIGHTBORNE) 48f else 54f)
        val hitY = playerY - 30f
        val vfxId = if (activeForm == HellHeroForm.NIGHTBORNE) "hell_x_slash" else "hell_greatsword_sweep"
        spawnVfx(
            stripId = vfxId,
            x = hitX,
            y = hitY,
            scale = if (activeForm == HellHeroForm.NIGHTBORNE) 1.20f else 1.32f,
            facingRight = facingRight,
            durationSec = 0.34f,
            friendly = true
        )
        if (activeForm == HellHeroForm.HELL_KNIGHT) {
            spawnVfx(
                stripId = "holy_vfx_01_impact",
                x = hitX,
                y = hitY,
                scale = 1.35f,
                facingRight = facingRight,
                durationSec = 0.42f,
                friendly = true
            )
        }
        val hitRes = applyPlayerDamageCircle(
            cx = hitX,
            cy = hitY,
            radius = if (activeForm == HellHeroForm.NIGHTBORNE) 64f else 68f,
            baseDmg = activeForm.basicAtkDamage,
            forceCrit = heroGuaranteedCrit,
            applyBurn = false,
            applyArmorShred = false,
            stunSec = 0f,
            knockbackDir = dir
        )
        if (hitRes.hitCount > 0) {
            if (activeForm == HellHeroForm.NIGHTBORNE && hitRes.anyCrit) {
                spawnVfx(
                    stripId = "dark_vfx_01_impact",
                    x = hitX,
                    y = hitY,
                    scale = 1.5f,
                    facingRight = facingRight,
                    durationSec = 0.44f,
                    friendly = true
                )
            }
            heroGuaranteedCrit = false
            val spGain = if (activeForm == HellHeroForm.NIGHTBORNE) 14f else 16f
            heroSp = (heroSp + spGain * hitRes.hitCount.coerceAtMost(2)).coerceAtMost(activeForm.maxSp)
            return HellActionFeedback(triggered = true, cameraTrauma = if (hitRes.anyCrit) 0.16f else 0.09f, landedCrit = hitRes.anyCrit)
        }
        return HellActionFeedback(triggered = true, cameraTrauma = 0.03f, landedCrit = false)
    }

    /** Menjalankan `DASH` (`Shadow Blink` i-frame + 100% Crit vs `Fire Dash` Super-Armor + cleave). */
    fun triggerDash(playerX: Float, playerY: Float, facingRight: Boolean): HellActionFeedback {
        if (!isBattleModeActive || isPaused || dashCdSec > 0f || heroHp <= 0f) return HellActionFeedback()
        dashCdSec = activeForm.dashCooldownSec
        val dir = if (facingRight) 1f else -1f
        if (activeForm == HellHeroForm.HELL_KNIGHT) {
            knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
        }
        heroDashTimeSec = if (activeForm == HellHeroForm.NIGHTBORNE) 0.18f else 0.22f
        heroDashVelocityX = dir * (if (activeForm == HellHeroForm.NIGHTBORNE) 540f else 430f)
        heroInvulnSec = maxOf(heroInvulnSec, if (activeForm == HellHeroForm.NIGHTBORNE) 0.36f else 0.28f)
        heroAnimElapsedMs = 0L
        var landedCrit = false
        if (activeForm == HellHeroForm.NIGHTBORNE) {
            heroGuaranteedCrit = true
            spawnVfx("hell_shadow_step", playerX, playerY - 28f, 1.30f, facingRight, 0.36f, friendly = true)
            spawnFloatingText("CRIT READY!", playerX, playerY - 62f, 0xFFE0B4FFL)
        } else {
            heroSuperArmorSec = maxOf(heroSuperArmorSec, 0.45f)
            heroAnimClip = "dash"
            spawnVfx("hell_fire_dash", playerX + dir * 24f, playerY - 26f, 1.30f, facingRight, 0.38f, friendly = true)
            spawnVfx("holy_vfx_01_beam", playerX + dir * 24f, playerY - 26f, 1.45f, facingRight, 0.45f, friendly = true)
            val res = applyPlayerDamageCircle(
                cx = playerX + dir * 38f,
                cy = playerY - 28f,
                radius = 56f,
                baseDmg = 45f,
                forceCrit = false,
                applyBurn = true,
                applyArmorShred = false,
                stunSec = 0f,
                knockbackDir = dir
            )
            landedCrit = res.anyCrit
        }
        return HellActionFeedback(triggered = true, cameraTrauma = 0.08f, landedCrit = landedCrit)
    }

    /** Menjalankan Skill utama (`VOID` Armor Shred Burst vs `FLAME` Pillar Burn + Heal 6% HP). */
    fun triggerSkill(playerX: Float, playerY: Float, facingRight: Boolean): HellActionFeedback {
        if (!isBattleModeActive || isPaused || skillCdSec > 0f || heroHp <= 0f) return HellActionFeedback()
        if (heroSp < activeForm.skillSpCost) {
            spawnFloatingText("SP KURANG!", playerX, playerY - 60f, 0xFF84C6FFL)
            return HellActionFeedback()
        }
        heroSp = (heroSp - activeForm.skillSpCost).coerceAtLeast(0f)
        skillCdSec = activeForm.skillCooldownSec
        heroActionLockSec = 0.32f
        heroAnimElapsedMs = 0L
        if (activeForm == HellHeroForm.HELL_KNIGHT) {
            knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
        }
        val dir = if (facingRight) 1f else -1f
        val targetX = (playerX + dir * 70f).coerceIn(arenaLeftX + 20f, arenaRightX - 20f)

        return if (activeForm == HellHeroForm.NIGHTBORNE) {
            heroAnimClip = "attack"
            spawnVfx("hell_void_implosion", targetX, playerY - 32f, 1.48f, facingRight, 0.56f, friendly = true)
            spawnVfx("dark_vfx_02_phantom", targetX, playerY - 46f, 1.85f, facingRight, 0.85f, friendly = true)
            val res = applyPlayerDamageCircle(
                cx = targetX,
                cy = playerY - 32f,
                radius = 92f,
                baseDmg = 132f,
                forceCrit = heroGuaranteedCrit,
                applyBurn = false,
                applyArmorShred = true,
                stunSec = 0.25f,
                knockbackDir = dir
            )
            if (res.hitCount > 0) heroGuaranteedCrit = false
            HellActionFeedback(triggered = true, cameraTrauma = 0.22f, landedCrit = res.anyCrit)
        } else {
            heroAnimClip = "combo"
            heroSuperArmorSec = maxOf(heroSuperArmorSec, 0.70f)
            spawnVfx("holy_vfx_02_pillar", targetX, playerY - 62f, 2.65f, facingRight, 0.85f, friendly = true)
            spawnVfx("holy_vfx_01_impact", targetX, playerY - 34f, 1.75f, facingRight, 0.46f, friendly = true)
            val res = applyPlayerDamageCircle(
                cx = targetX,
                cy = playerY - 38f,
                radius = 90f,
                baseDmg = 122f,
                forceCrit = false,
                applyBurn = true,
                applyArmorShred = false,
                stunSec = 0.35f,
                knockbackDir = dir
            )
            if (res.hitCount > 0) {
                val heal = activeForm.maxHp * 0.06f
                heroHp = (heroHp + heal).coerceAtMost(activeForm.maxHp)
                spawnFloatingText("+${heal.roundToInt()} HP", playerX, playerY - 64f, 0xFF7BF08CL)
            }
            HellActionFeedback(triggered = true, cameraTrauma = 0.24f, landedCrit = res.anyCrit)
        }
    }

    /** Menjalankan Ultimate (`Void Rift` Crit Barrage vs `Holy Inferno Sword` Stagger Nova). */
    fun triggerUltimate(playerX: Float, playerY: Float, facingRight: Boolean): HellActionFeedback {
        if (!isBattleModeActive || isPaused || ultCdSec > 0f || heroHp <= 0f) return HellActionFeedback()
        if (heroSp < activeForm.ultSpCost) {
            spawnFloatingText("BUTUH 80 SP!", playerX, playerY - 60f, 0xFFFFD65AL)
            return HellActionFeedback()
        }
        heroSp = (heroSp - activeForm.ultSpCost).coerceAtLeast(0f)
        ultCdSec = activeForm.ultCooldownSec
        heroActionLockSec = 0.44f
        heroInvulnSec = maxOf(heroInvulnSec, 0.55f)
        heroAnimElapsedMs = 0L
        if (activeForm == HellHeroForm.HELL_KNIGHT) {
            knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
        }
        val dir = if (facingRight) 1f else -1f
        val targetX = (playerX + dir * 84f).coerceIn(arenaLeftX + 24f, arenaRightX - 24f)

        return if (activeForm == HellHeroForm.NIGHTBORNE) {
            heroAnimClip = "attack"
            spawnVfx("hell_void_rift", targetX, playerY - 48f, 1.65f, facingRight, 0.78f, friendly = true)
            spawnVfx("hell_shadow_explosion", targetX, playerY - 34f, 1.40f, facingRight, 0.55f, friendly = true)
            val res = applyPlayerDamageCircle(
                cx = targetX,
                cy = playerY - 40f,
                radius = 128f,
                baseDmg = 265f,
                forceCrit = true,
                applyBurn = false,
                applyArmorShred = true,
                stunSec = 0.65f,
                knockbackDir = dir
            )
            heroGuaranteedCrit = false
            HellActionFeedback(triggered = true, cameraTrauma = 0.44f, landedCrit = res.anyCrit)
        } else {
            heroAnimClip = "combo"
            heroSuperArmorSec = maxOf(heroSuperArmorSec, 1.10f)
            spawnVfx("hell_holy_sword_fall", targetX, playerY - 58f, 1.60f, facingRight, 0.80f, friendly = true)
            spawnVfx("holy_vfx_02_pillar", (targetX - 58f).coerceAtLeast(arenaLeftX + 16f), playerY - 58f, 2.5f, facingRight, 0.85f, friendly = true)
            spawnVfx("holy_vfx_02_pillar", (targetX + 58f).coerceAtMost(arenaRightX - 16f), playerY - 58f, 2.5f, facingRight, 0.85f, friendly = true)
            spawnVfx("holy_vfx_01_impact", targetX, playerY - 36f, 2.1f, facingRight, 0.50f, friendly = true)
            val res = applyPlayerDamageCircle(
                cx = targetX,
                cy = playerY - 36f,
                radius = 136f,
                baseDmg = 250f,
                forceCrit = false,
                applyBurn = true,
                applyArmorShred = false,
                stunSec = 1.25f,
                knockbackDir = dir
            )
            HellActionFeedback(triggered = true, cameraTrauma = 0.48f, landedCrit = res.anyCrit)
        }
    }

    /** Satu langkah simulasi 60 Hz untuk seluruh 4 seksi Hell Battleground + audio cues! */
    fun step(
        dtSec: Float,
        world: RealmWorld,
        playerX: Float,
        playerY: Float,
        playerVx: Float,
        playerVy: Float,
        playerGrounded: Boolean,
        isNearYggdrasil: Boolean
    ): HellStepEvents {
        currentWorld = world
        ensureArenaInitialized(world)
        val dt = dtSec.coerceIn(0f, 0.05f)
        if (dt <= 0f) return HellStepEvents()

        tickBossRoar = false
        tickBossSlam = false
        tickBossDefeated = false
        tickHeroHurt = false
        tickMorphBurst = false

        if (deathTimeoutRemainingSec > 0f) {
            deathTimeoutRemainingSec = (deathTimeoutRemainingSec - dt).coerceAtLeast(0f)
        }
        if (deathNoticeCooldownSec > 0f) {
            deathNoticeCooldownSec = (deathNoticeCooldownSec - dt).coerceAtLeast(0f)
        }
        if (morphAnimRemainingSec > 0f) {
            morphAnimRemainingSec = (morphAnimRemainingSec - dt).coerceAtLeast(0f)
        }
        if (switchBannerRemainingSec > 0f) {
            switchBannerRemainingSec = (switchBannerRemainingSec - dt).coerceAtLeast(0f)
        }

        stepFloatingTexts(dt)

        var enteredBattleNow = false
        var exitedBattleNow = false
        var blockedByDeathSec = 0
        var healedFullNow = false

        val inHellZone = world.zoneBounds.zoneAtWorldX(playerX) == WorldZone.HELL

        if (inHellZone && !isBattleModeActive) {
            if (deathTimeoutRemainingSec > 0f) {
                if (deathNoticeCooldownSec <= 0f) {
                    blockedByDeathSec = deathTimeoutRemainingSec.roundToInt().coerceAtLeast(1)
                    deathNoticeCooldownSec = 1.6f
                }
            } else {
                if (tryEnterBattleMode(playerX, playerY, world)) {
                    enteredBattleNow = true
                }
            }
        } else if (!inHellZone && isBattleModeActive) {
            exitBattleMode(playerX, playerY)
            exitedBattleNow = true
        }

        // Di luar Hell Battleground: cek healing Pohon Yggdrasil!
        if (!isBattleModeActive) {
            val needsHeal = heroHp < activeForm.maxHp - 0.5f || heroSp < activeForm.maxSp - 0.5f
            if (isNearYggdrasil && needsHeal) {
                isHealingAtYggdrasil = true
                val hpRate = activeForm.maxHp * 0.22f
                val spRate = activeForm.maxSp * 0.35f
                val prevHp = heroHp
                heroHp = (heroHp + hpRate * dt).coerceAtMost(activeForm.maxHp)
                heroSp = (heroSp + spRate * dt).coerceAtMost(activeForm.maxSp)
                yggdrasilHealTextAccumSec += dt
                if (yggdrasilHealTextAccumSec >= 0.45f) {
                    yggdrasilHealTextAccumSec = 0f
                    val delta = (heroHp - prevHp).coerceAtLeast(12f).roundToInt()
                    spawnFloatingText("+$delta HP", playerX, playerY - 56f, 0xFF7BF08CL)
                }
                if (heroHp >= activeForm.maxHp - 0.5f && heroSp >= activeForm.maxSp - 0.5f) {
                    heroHp = activeForm.maxHp
                    heroSp = activeForm.maxSp
                    healedFullNow = true
                    spawnFloatingText("YGGDRASIL HEAL FULL!", playerX, playerY - 68f, 0xFFFFE072L, isCrit = true)
                }
            } else {
                isHealingAtYggdrasil = false
                yggdrasilHealTextAccumSec = 0f
            }
            stepAmbientPatrol(dt)
            stepActiveVfx(dt, playerX, playerY)
            return HellStepEvents(
                enteredBattleModeNow = enteredBattleNow,
                exitedBattleModeNow = exitedBattleNow,
                blockedByDeathTimeoutSec = blockedByDeathSec,
                yggdrasilHealedFullNow = healedFullNow,
                audioCues = HellCombatAudioCues(morphBurst = tickMorphBurst, bossBgmActive = false)
            )
        }

        isHealingAtYggdrasil = false
        currentSection = resolveSectionAt(playerX)

        if (isPaused) {
            return HellStepEvents(
                enteredBattleModeNow = enteredBattleNow,
                exitedBattleModeNow = exitedBattleNow,
                audioCues = HellCombatAudioCues(bossBgmActive = false)
            )
        }

        // Cooldown & regenerasi pasif SP
        basicAtkCdSec = (basicAtkCdSec - dt).coerceAtLeast(0f)
        dashCdSec = (dashCdSec - dt).coerceAtLeast(0f)
        skillCdSec = (skillCdSec - dt).coerceAtLeast(0f)
        ultCdSec = (ultCdSec - dt).coerceAtLeast(0f)
        morphCdSec = (morphCdSec - dt).coerceAtLeast(0f)
        heroActionLockSec = (heroActionLockSec - dt).coerceAtLeast(0f)
        heroInvulnSec = (heroInvulnSec - dt).coerceAtLeast(0f)
        heroSuperArmorSec = (heroSuperArmorSec - dt).coerceAtLeast(0f)
        heroHurtFlashSec = (heroHurtFlashSec - dt).coerceAtLeast(0f)
        if (heroDashTimeSec > 0f) {
            heroDashTimeSec = (heroDashTimeSec - dt).coerceAtLeast(0f)
            if (heroDashTimeSec <= 0f) heroDashVelocityX = 0f
        }
        heroSp = (heroSp + 6.5f * dt).coerceAtMost(activeForm.maxSp)

        heroAnimElapsedMs += (dt * 1_000f).toLong().coerceAtLeast(1L)
        val isStandingIdle = playerGrounded && abs(playerVx) <= 12f && heroActionLockSec <= 0f && heroDashTimeSec <= 0f
        if (activeForm == HellHeroForm.HELL_KNIGHT && isStandingIdle && knightWeaponArmedSec > 0f) {
            knightWeaponArmedSec = (knightWeaponArmedSec - dt).coerceAtLeast(0f)
        }
        if (heroActionLockSec <= 0f) {
            val knightArmed = activeForm == HellHeroForm.HELL_KNIGHT && knightWeaponArmedSec > 0f
            heroAnimClip = when {
                heroDashTimeSec > 0f && activeForm == HellHeroForm.HELL_KNIGHT -> "dash"
                !playerGrounded && activeForm == HellHeroForm.HELL_KNIGHT -> if (playerVy < 0f) "jump" else "fall"
                abs(playerVx) > 12f -> "run"
                else -> if (knightArmed) "idle_armed" else "idle"
            }
        }

        // Simulasi per seksi: hanya musuh di seksi yang sama dengan pemain yang agresif mengejar!
        var totalGold = 0
        var lastDefeatedName: String? = null
        var trauma = 0f
        var bossAliveNow = false

        for (i in enemies.indices) {
            val enemy = enemies[i]
            val result = stepEnemy(enemy, dt, playerX, playerY, playerVx, currentSection.index)
            if (enemy.kind == HellEnemyKind.DEMON_LORD && enemy.isAlive && enemy.bossAwakened) {
                bossAliveNow = true
            }
            if (result.gold > 0) {
                totalGold += result.gold
                lastDefeatedName = enemy.kind.displayName
            }
            if (result.trauma > trauma) trauma = result.trauma
        }

        val vfxTrauma = stepActiveVfx(dt, playerX, playerY)
        if (vfxTrauma > trauma) trauma = vfxTrauma

        var diedNow = false
        if (heroHp <= 0f) {
            diedNow = true
            deathTimeoutRemainingSec = DEATH_TIMEOUT_SECONDS
            heroHp = (activeForm.maxHp * 0.25f).coerceAtLeast(60f)
            heroSp = activeForm.maxSp * 0.30f
            exitBattleMode(playerX, playerY)
            exitedBattleNow = true
            trauma = 0.55f
        }

        val bossBgmNow = isBattleModeActive && currentSection == HellSection.SEC_4_BOSS_SANCTUM && bossAliveNow

        return HellStepEvents(
            goldAwarded = totalGold,
            defeatedEnemyLabel = lastDefeatedName,
            heroDiedNow = diedNow,
            enteredBattleModeNow = enteredBattleNow,
            exitedBattleModeNow = exitedBattleNow,
            blockedByDeathTimeoutSec = blockedByDeathSec,
            cameraTrauma = trauma,
            audioCues = HellCombatAudioCues(
                bossRoar = tickBossRoar,
                bossSlam = tickBossSlam,
                bossDefeated = tickBossDefeated,
                heroHurt = tickHeroHurt,
                morphBurst = tickMorphBurst,
                bossBgmActive = bossBgmNow
            )
        )
    }

    /** Menghasilkan snapshot immutable ringkas untuk Compose HUD. */
    fun buildHudSnapshot(): HellBattleHudSnapshot {
        var boss: HellEnemyEntity? = null
        var aliveSkels = 0
        var aliveFireWorms = 0
        var aliveWizards = 0
        for (i in enemies.indices) {
            val e = enemies[i]
            when (e.kind) {
                HellEnemyKind.DEMON_LORD -> boss = e
                HellEnemyKind.SKELETON -> if (e.isAlive) aliveSkels++
                HellEnemyKind.FIRE_WORM -> if (e.isAlive) aliveFireWorms++
                HellEnemyKind.EVIL_WIZARD -> if (e.isAlive) aliveWizards++
            }
        }
        val bossAlive = boss?.isAlive == true
        val bossFrac = if (boss != null && boss.maxHp > 0f && bossAlive) {
            (boss.hp / boss.maxHp).coerceIn(0f, 1f)
        } else {
            0f
        }
        val bossRespawn = if (boss != null && !bossAlive) {
            boss.respawnRemainingSec.roundToInt().coerceAtLeast(0)
        } else {
            0
        }
        val switchProgress = if (switchBannerRemainingSec > 0f) {
            (switchBannerRemainingSec / SWITCH_BANNER_DURATION_SEC).coerceIn(0f, 1f)
        } else {
            0f
        }

        return HellBattleHudSnapshot(
            isBattleModeActive = isBattleModeActive,
            activeForm = activeForm,
            difficulty = difficulty,
            currentSection = currentSection,
            inBossSanctum = currentSection == HellSection.SEC_4_BOSS_SANCTUM,
            heroHp = heroHp.roundToInt().coerceAtLeast(0),
            heroMaxHp = activeForm.maxHp.roundToInt(),
            heroSp = heroSp.roundToInt().coerceAtLeast(0),
            heroMaxSp = activeForm.maxSp.roundToInt(),
            dashCdRemainingSec = dashCdSec,
            dashCdTotalSec = activeForm.dashCooldownSec,
            skillCdRemainingSec = skillCdSec,
            skillCdTotalSec = activeForm.skillCooldownSec,
            ultCdRemainingSec = ultCdSec,
            ultCdTotalSec = activeForm.ultCooldownSec,
            morphCdRemainingSec = morphCdSec,
            morphCdTotalSec = MORPH_SWAP_COOLDOWN_SEC,
            bossAlive = bossAlive,
            bossName = boss?.kind?.displayName ?: "DEMON LORD",
            bossPhaseTwo = boss?.phaseTwoTriggered == true,
            bossHpFraction = bossFrac,
            bossRespawnRemainingSec = bossRespawn,
            deathTimeoutRemainingSec = deathTimeoutRemainingSec.roundToInt().coerceAtLeast(0),
            isHealingAtYggdrasil = isHealingAtYggdrasil,
            switchAnimProgress = switchProgress,
            isSwitchingToBattle = isSwitchingToBattle,
            isPaused = isPaused,
            aliveSkeletons = aliveSkels,
            aliveFireWorms = aliveFireWorms,
            aliveWizards = aliveWizards
        )
    }

    /** Memeriksa nilai reward Gold untuk setiap tier musuh (terjamin dalam rentang `10..400`). */
    fun goldRewardFor(kind: HellEnemyKind, diff: HellDifficulty = difficulty): Int = when (kind) {
        HellEnemyKind.SKELETON -> diff.skeletonGold
        HellEnemyKind.FIRE_WORM -> diff.fireWormGold
        HellEnemyKind.EVIL_WIZARD -> diff.wizardGold
        HellEnemyKind.DEMON_LORD -> diff.bossGold
    }

    private fun spawnEnemyRoster() {
        enemies.clear()
        var slot = 0

        val sec1Left = arcaneHallsRightX + 48f
        val sec1Right = arenaRightX - 72f
        val sec2Left = thresholdRightX + 48f
        val sec2Right = arcaneHallsRightX - 48f
        val sec4Left = arenaLeftX + 64f
        val sec4Right = bossSanctumRightX - 64f

        val sec2FloatingIslands = currentWorld?.hellBattlePlatforms
            ?.filter { it.sectionIndex == 2 && it.isFloatingIsland }
            .orEmpty()
        val sec2Plats = platforms.filter { it.sectionIndex == 2 }
        val mobHp = HellEnemyKind.SKELETON.baseMaxHp * difficulty.mobHpMult
        val fwHp = HellEnemyKind.FIRE_WORM.baseMaxHp * difficulty.mobHpMult

        // ── SECTION 1 (Starlit Meadow): 1 Skeleton & 1 Fire Worm dekat perbatasan Bumi + Skeleton sisa tersebar longgar ──
        val sec1Skels = (difficulty.skeletonCount + 1) / 2
        val sec2Skels = difficulty.skeletonCount - sec1Skels
        for (i in 0 until sec1Skels) {
            val rawSx = if (i == 0) {
                sec1Right - 44f
            } else {
                val rem = (sec1Skels - 1).coerceAtLeast(1)
                val spanEnd = (sec1Right - 190f).coerceAtLeast(sec1Left + 24f)
                val frac = (i - 0.3f) / (rem + 0.4f)
                sec1Left + (spanEnd - sec1Left) * frac
            }
            val sx = safeGroundSpawnX(rawSx, sec1Left, sec1Right)
            val sy = floorSurfaceYAt(sx)
            enemies.add(
                HellEnemyEntity(
                    slotId = slot++,
                    kind = HellEnemyKind.SKELETON,
                    sectionIndex = 1,
                    minZoneX = sec1Left,
                    maxZoneX = sec1Right,
                    homeX = sx,
                    homeY = sy,
                    maxHp = mobHp,
                    hp = mobHp,
                    attackCooldownSec = 1.1f + i * 0.4f,
                    patrolDir = if (i == 0) -1f else if (i % 2 == 0) 1f else -1f
                )
            )
        }

        // ── FIRE WORM: 1 di Section 1 dekat perbatasan Bumi, sisanya di lantai dasar Section 2 ──
        for (i in 0 until difficulty.fireWormCount) {
            val inSec1 = (i == 0)
            val minZ = if (inSec1) sec1Left else sec2Left
            val maxZ = if (inSec1) sec1Right else sec2Right
            val rawFx = if (inSec1) {
                sec1Right - 140f
            } else {
                val sec2WormCount = (difficulty.fireWormCount - 1).coerceAtLeast(1)
                val frac = ((i - 1) + 0.5f) / sec2WormCount
                sec2Left + (sec2Right - sec2Left) * frac
            }
            val fx = safeGroundSpawnX(rawFx, minZ, maxZ)
            val fy = floorSurfaceYAt(fx)
            enemies.add(
                HellEnemyEntity(
                    slotId = slot++,
                    kind = HellEnemyKind.FIRE_WORM,
                    sectionIndex = if (inSec1) 1 else 2,
                    minZoneX = minZ,
                    maxZoneX = maxZ,
                    homeX = fx,
                    homeY = fy,
                    maxHp = fwHp,
                    hp = fwHp,
                    attackCooldownSec = 1.4f + i * 0.45f,
                    patrolDir = if (i % 2 == 0) 1f else -1f
                )
            )
        }

        // ── SECTION 2 (Floating Canopy): Skeleton lantai + 1–3 Evil Wizard (platform atas, spawn rate dinamis!) ──
        for (i in 0 until sec2Skels) {
            val frac = (i + 0.6f) / (sec2Skels + 0.2f)
            val sx = safeGroundSpawnX(sec2Left + (sec2Right - sec2Left) * frac, sec2Left, sec2Right)
            val sy = floorSurfaceYAt(sx)
            enemies.add(
                HellEnemyEntity(
                    slotId = slot++,
                    kind = HellEnemyKind.SKELETON,
                    sectionIndex = 2,
                    minZoneX = sec2Left,
                    maxZoneX = sec2Right,
                    homeX = sx,
                    homeY = sy,
                    maxHp = mobHp,
                    hp = mobHp,
                    attackCooldownSec = 1.2f + i * 0.45f,
                    patrolDir = if (i % 2 == 0) -1f else 1f
                )
            )
        }

        val wzHp = HellEnemyKind.EVIL_WIZARD.baseMaxHp * difficulty.mobHpMult
        for (i in 0 until difficulty.wizardCount) {
            val wx: Float
            val wy: Float
            if (sec2FloatingIslands.isNotEmpty()) {
                val island = sec2FloatingIslands[i % sec2FloatingIslands.size]
                wx = (island.leftX + island.rightX) * 0.5f
                wy = island.surfaceY
            } else if (sec2Plats.isNotEmpty()) {
                val plat = sec2Plats[i % sec2Plats.size]
                wx = plat.centerX
                wy = plat.surfaceY
            } else {
                wx = safeGroundSpawnX(
                    sec2Left + (sec2Right - sec2Left) * ((i + 0.5f) / difficulty.wizardCount),
                    sec2Left,
                    sec2Right
                )
                wy = floorSurfaceYAt(wx)
            }
            // Wizard pertama selalu aktif; wizard tambahan bergantung pada spawn chance (kalau tidak spawn awal, masuk antrean respawn!)
            val startsSpawned = (i == 0) || (nextUnitFloat() <= difficulty.wizardSpawnChance)
            enemies.add(
                HellEnemyEntity(
                    slotId = slot++,
                    kind = HellEnemyKind.EVIL_WIZARD,
                    sectionIndex = 2,
                    minZoneX = sec2Left,
                    maxZoneX = sec2Right,
                    homeX = wx,
                    homeY = wy,
                    maxHp = wzHp,
                    hp = if (startsSpawned) wzHp else 0f,
                    aiState = if (startsSpawned) HellEnemyAiState.PATROL else HellEnemyAiState.DEAD,
                    respawnRemainingSec = if (startsSpawned) 0f else difficulty.wizardRespawnSec * 0.6f,
                    animElapsedMs = if (startsSpawned) 0L else 5_000L,
                    attackCooldownSec = 1.9f + i * 0.5f,
                    specialCooldownSec = 4.4f + i * 0.8f
                )
            )
        }

        // ── SECTION 3 (Crimson Threshold): BEBAS MOB untuk persiapan sebelum masuk Ruang Boss! ──

        // ── SECTION 4 (Demon Lord's Sanctum): RUANG KHUSUS 1 BOSS OVERLORD (susah bahkan di EASY!) ──
        val bossX = (sec4Left + sec4Right) * 0.46f
        val bossY = floorSurfaceYAt(bossX)
        val bossMaxHp = HellEnemyKind.DEMON_LORD.baseMaxHp * difficulty.bossHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot,
                kind = HellEnemyKind.DEMON_LORD,
                sectionIndex = 4,
                minZoneX = sec4Left,
                maxZoneX = sec4Right,
                homeX = bossX,
                homeY = bossY,
                maxHp = bossMaxHp,
                hp = bossMaxHp,
                attackCooldownSec = 1.5f,
                specialCooldownSec = 4.2f,
                leapCooldownSec = 3.8f
            )
        )
    }

    private data class EnemyTickOut(val gold: Int = 0, val trauma: Float = 0f)
    private data class PlayerHitResult(val hitCount: Int = 0, val anyCrit: Boolean = false)

    /** Patroli & animasi ringan saat pemain berada di luar arena tempur (terlihat dari Bumi). */
    private fun stepAmbientPatrol(dt: Float) {
        for (i in enemies.indices) {
            val enemy = enemies[i]
            enemy.animElapsedMs += (dt * 1_000f).toLong().coerceAtLeast(1L)
            enemy.hurtFlashSec = (enemy.hurtFlashSec - dt).coerceAtLeast(0f)
            if (enemy.aiState == HellEnemyAiState.DEAD) {
                enemy.respawnRemainingSec -= dt
                if (enemy.respawnRemainingSec <= 0f) {
                    if (enemy.kind == HellEnemyKind.EVIL_WIZARD && nextUnitFloat() > difficulty.wizardSpawnChance) {
                        enemy.respawnRemainingSec = difficulty.wizardRespawnSec * 0.5f
                    } else {
                        val hpMult = if (enemy.kind == HellEnemyKind.DEMON_LORD) difficulty.bossHpMult else difficulty.mobHpMult
                        enemy.maxHp = enemy.kind.baseMaxHp * hpMult
                        enemy.hp = enemy.maxHp
                        enemy.x = enemy.homeX
                        enemy.y = enemy.homeY
                        enemy.vx = 0f
                        enemy.vy = 0f
                        enemy.aiState = HellEnemyAiState.PATROL
                        enemy.phaseTwoTriggered = false
                        enemy.bossAwakened = false
                        enemy.isProvoked = false
                        enemy.animElapsedMs = 0L
                    }
                }
                continue
            }
            enemy.isProvoked = false
            if (enemy.kind == HellEnemyKind.DEMON_LORD) {
                enemy.bossAwakened = false
                enemy.aiState = HellEnemyAiState.IDLE
            } else {
                stepEnemyPatrol(enemy, dt)
                applyEnemyGravityAndSupport(enemy, dt)
            }
        }
    }

    private fun stepEnemyPatrol(enemy: HellEnemyEntity, dt: Float) {
        enemy.aiState = HellEnemyAiState.PATROL
        val currentPlat = findSupportingPlatform(enemy.x, enemy.y)
        val patrolMinX = if (currentPlat != null) maxOf(enemy.minZoneX, currentPlat.leftX + 14f) else enemy.minZoneX
        val patrolMaxX = if (currentPlat != null) minOf(enemy.maxZoneX, currentPlat.rightX - 14f) else enemy.maxZoneX
        val stepX = enemy.patrolDir * (enemy.kind.moveSpeed * 0.42f) * dt
        val candidateX = (enemy.x + stepX).coerceIn(patrolMinX, patrolMaxX)
        if (currentPlat == null && isReedPitAt(candidateX)) {
            enemy.patrolDir *= -1f
        } else {
            enemy.x = candidateX
            if (abs(enemy.x - enemy.homeX) > 90f || enemy.x <= patrolMinX + 2f || enemy.x >= patrolMaxX - 2f) {
                enemy.patrolDir *= -1f
            }
        }
        enemy.facingRight = enemy.patrolDir > 0f
    }

    private fun stepEnemy(
        enemy: HellEnemyEntity,
        dt: Float,
        playerX: Float,
        playerY: Float,
        playerVx: Float,
        playerSectionIndex: Int
    ): EnemyTickOut {
        enemy.animElapsedMs += (dt * 1_000f).toLong().coerceAtLeast(1L)
        enemy.hurtFlashSec = (enemy.hurtFlashSec - dt).coerceAtLeast(0f)
        enemy.armorShredRemainingSec = (enemy.armorShredRemainingSec - dt).coerceAtLeast(0f)

        if (enemy.aiState == HellEnemyAiState.DEAD) {
            enemy.respawnRemainingSec -= dt
            if (enemy.respawnRemainingSec <= 0f) {
                if (enemy.kind == HellEnemyKind.EVIL_WIZARD && nextUnitFloat() > difficulty.wizardSpawnChance) {
                    enemy.respawnRemainingSec = difficulty.wizardRespawnSec * 0.5f
                } else {
                    respawnEnemy(enemy)
                }
            }
            return EnemyTickOut()
        }

        // Burn DoT dari Hell Knight
        if (enemy.burnRemainingSec > 0f) {
            enemy.burnRemainingSec = (enemy.burnRemainingSec - dt).coerceAtLeast(0f)
            enemy.burnTickAccumSec += dt
            if (enemy.burnTickAccumSec >= 0.75f) {
                enemy.burnTickAccumSec = 0f
                val burnDmg = 18f * (if (enemy.armorShredRemainingSec > 0f) 1.25f else 1f)
                enemy.hp -= burnDmg
                spawnFloatingText("-${burnDmg.roundToInt()} BURN", enemy.x, enemy.y - enemy.kind.heightPx, 0xFFFF9A44L)
                if (enemy.hp <= 0f) {
                    return handleEnemyDeath(enemy)
                }
            }
        }

        if (enemy.stunRemainingSec > 0f) {
            enemy.stunRemainingSec = (enemy.stunRemainingSec - dt).coerceAtLeast(0f)
            enemy.aiState = HellEnemyAiState.HURT
            return EnemyTickOut()
        }

        enemy.attackCooldownSec = (enemy.attackCooldownSec - dt).coerceAtLeast(0f)
        enemy.specialCooldownSec = (enemy.specialCooldownSec - dt).coerceAtLeast(0f)
        enemy.leapCooldownSec = (enemy.leapCooldownSec - dt).coerceAtLeast(0f)

        var trauma = 0f
        val sameSection = (playerSectionIndex == enemy.sectionIndex)
        val dx = playerX - enemy.x
        val dy = playerY - enemy.y
        val dist = hypot(dx, dy)

        // Jarak keterlibatan (engagement range): musuh & Boss tidak langsung menyerang dari ujung ruangan!
        val engageDist = when (enemy.kind) {
            HellEnemyKind.SKELETON -> SKELETON_ENGAGE_DIST_PX
            HellEnemyKind.FIRE_WORM -> FIRE_WORM_ENGAGE_DIST_PX
            HellEnemyKind.EVIL_WIZARD -> WIZARD_ENGAGE_DIST_PX
            HellEnemyKind.DEMON_LORD -> BOSS_ENGAGE_DIST_PX
        }
        val disengageDist = when (enemy.kind) {
            HellEnemyKind.SKELETON -> 310f
            HellEnemyKind.FIRE_WORM -> FIRE_WORM_DISENGAGE_DIST_PX
            HellEnemyKind.EVIL_WIZARD -> 400f
            HellEnemyKind.DEMON_LORD -> 760f
        }

        // Demon Lord menunggu tenang sampai pemain mendekat dalam 275 px (atau menyerang lebih dulu)!
        if (enemy.kind == HellEnemyKind.DEMON_LORD) {
            if (!sameSection) {
                enemy.bossAwakened = false
                enemy.isProvoked = false
                enemy.closePressureSec = 0f
            } else if (!enemy.bossAwakened && (dist <= engageDist || enemy.isProvoked)) {
                enemy.bossAwakened = true
                enemy.isProvoked = true
                tickBossRoar = true
                spawnVfx("hell_boss_roar_wave", enemy.x, enemy.y - 68f, 1.90f, enemy.facingRight, 0.78f, friendly = false)
                spawnFloatingText("DEMON LORD AWAKENS!", enemy.x, enemy.y - 134f, 0xFFFF7A42L, isCrit = true)
                trauma = 0.36f
            }
        } else {
            if (!sameSection || dist > disengageDist) {
                enemy.isProvoked = false
            } else if (dist <= engageDist) {
                enemy.isProvoked = true
            }
        }

        // Lacak seberapa lama pemain menempel dekat di depan Boss (anti-greed spam!)
        if (enemy.kind == HellEnemyKind.DEMON_LORD && enemy.bossAwakened && dist < 118f) {
            enemy.closePressureSec += dt
        } else {
            enemy.closePressureSec = (enemy.closePressureSec - dt * 1.4f).coerceAtLeast(0f)
        }

        // Phase II Enrage Demon Lord (< 55% HP — otak taktis aktif di SEMUA mode termasuk EASY!)
        if (enemy.kind == HellEnemyKind.DEMON_LORD && enemy.bossAwakened && !enemy.phaseTwoTriggered && enemy.hp <= enemy.maxHp * 0.55f) {
            enemy.phaseTwoTriggered = true
            enemy.comboFollowUpCharges = 1
            tickBossRoar = true
            spawnVfx("hell_boss_roar_wave", enemy.x, enemy.y - 68f, 2.0f, enemy.facingRight, 0.80f, friendly = false)
            spawnVfx("dark_vfx_02_phantom", enemy.x, enemy.y - 72f, 2.3f, enemy.facingRight, 0.96f, friendly = false)
            spawnFloatingText("PHASE II: TACTICAL ENRAGE!", enemy.x, enemy.y - 140f, 0xFFFF5260L, isCrit = true)
            if (difficulty.enableFireTornado) {
                val tDir = if (playerX >= enemy.x) 1f else -1f
                val tornadoX = enemy.x + tDir * 44f
                spawnVfx(
                    stripId = "hell_fire_tornado",
                    x = tornadoX,
                    y = floorSurfaceYAt(tornadoX) - 38f,
                    scale = 1.60f,
                    facingRight = tDir > 0f,
                    durationSec = 3.8f,
                    friendly = false,
                    vx = tDir * 108f,
                    damage = 38f * difficulty.enemyDmgMult,
                    hitRadius = 42f
                )
            }
            trauma = 0.45f
        }

        when (enemy.aiState) {
            HellEnemyAiState.HURT -> {
                enemy.stateTimerSec -= dt
                if (enemy.stateTimerSec <= 0f) enemy.aiState = HellEnemyAiState.CHASE
            }

            HellEnemyAiState.REACT -> {
                enemy.facingRight = dx >= 0f
                enemy.stateTimerSec -= dt
                if (enemy.stateTimerSec <= 0f) {
                    enemy.aiState = HellEnemyAiState.CHASE
                    enemy.animElapsedMs = 0L
                }
            }

            HellEnemyAiState.JUMPING -> {
                enemy.stateTimerSec += dt
                val u = (enemy.stateTimerSec / enemy.leapDurationSec).coerceIn(0f, 1f)
                val arcHeight = if (enemy.kind == HellEnemyKind.DEMON_LORD) 118f else 66f
                enemy.x = enemy.leapStartX + (enemy.leapTargetX - enemy.leapStartX) * u
                enemy.y = enemy.leapStartY + (enemy.leapTargetY - enemy.leapStartY) * u - sin(u * PI).toFloat() * arcHeight
                if (u >= 1f) {
                    enemy.x = enemy.leapTargetX
                    enemy.y = enemy.leapTargetY
                    enemy.aiState = HellEnemyAiState.CHASE
                    enemy.animElapsedMs = 0L
                    if (enemy.kind == HellEnemyKind.DEMON_LORD) {
                        tickBossSlam = true
                        spawnVfx(
                            stripId = "levi_fire_nova",
                            x = enemy.x,
                            y = enemy.y - 10f,
                            scale = 2.0f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.68f,
                            friendly = false,
                            damage = 50f * difficulty.enemyDmgMult,
                            hitRadius = 102f
                        )
                        // Phase II Combo Chain: setelah Leap Slam, cepat sambung Cleave Wave kalau pemain dekat!
                        if (enemy.phaseTwoTriggered && hypot(playerX - enemy.x, playerY - enemy.y) < 175f) {
                            enemy.attackCooldownSec = 0.25f
                            enemy.comboFollowUpCharges = 1
                        }
                        trauma = maxOf(trauma, 0.38f)
                    }
                }
            }

            HellEnemyAiState.BLINK -> {
                enemy.stateTimerSec -= dt
                if (enemy.stateTimerSec <= 0f) {
                    enemy.x = enemy.leapTargetX
                    enemy.y = enemy.leapTargetY
                    spawnVfx("hell_teleport_in", enemy.x, enemy.y - 38f, 1.35f, enemy.facingRight, 0.42f, friendly = false)
                    enemy.aiState = HellEnemyAiState.CHASE
                    enemy.animElapsedMs = 0L
                    // Setelah blink kabur, Evil Wizard langsung siap counter-shot dari posisi aman!
                    enemy.attackCooldownSec = minOf(enemy.attackCooldownSec, 0.55f)
                }
            }

            HellEnemyAiState.TELEGRAPH -> {
                enemy.facingRight = dx >= 0f
                enemy.stateTimerSec -= dt
                if (enemy.stateTimerSec <= 0f) {
                    if (enemy.activeSkillIndex == 99) {
                        enemy.aiState = HellEnemyAiState.JUMPING
                        enemy.stateTimerSec = 0f
                        enemy.leapStartX = enemy.x
                        enemy.leapStartY = enemy.y
                        enemy.leapDurationSec = if (enemy.kind == HellEnemyKind.DEMON_LORD) 0.66f else 0.50f
                    } else {
                        enemy.aiState = HellEnemyAiState.ATTACK
                        enemy.animElapsedMs = 0L
                        enemy.hasDealtAttackHit = false
                        enemy.stateTimerSec = when (enemy.kind) {
                            HellEnemyKind.SKELETON -> 0.85f
                            HellEnemyKind.FIRE_WORM -> 0.85f
                            HellEnemyKind.EVIL_WIZARD -> 0.62f
                            HellEnemyKind.DEMON_LORD -> 1.00f
                        }
                    }
                }
            }

            HellEnemyAiState.ATTACK -> {
                enemy.stateTimerSec -= dt
                if (!enemy.hasDealtAttackHit && enemy.stateTimerSec <= 0.45f) {
                    enemy.hasDealtAttackHit = true
                    trauma = maxOf(trauma, executeEnemySkillImpact(enemy, playerX, playerY, playerVx))
                }
                if (enemy.stateTimerSec <= 0f) {
                    enemy.aiState = HellEnemyAiState.CHASE
                    enemy.animElapsedMs = 0L
                }
            }

            HellEnemyAiState.IDLE,
            HellEnemyAiState.PATROL,
            HellEnemyAiState.CHASE -> {
                val engaged = if (enemy.kind == HellEnemyKind.DEMON_LORD) {
                    sameSection && enemy.bossAwakened
                } else {
                    sameSection && enemy.isProvoked
                }
                if (!engaged) {
                    if (enemy.kind == HellEnemyKind.DEMON_LORD) {
                        // Boss berdiri gagah mengawasi pintu ruangannya sampai pemain mendekat!
                        enemy.aiState = HellEnemyAiState.IDLE
                        enemy.facingRight = dx >= 0f
                    } else {
                        stepEnemyPatrol(enemy, dt)
                    }
                } else {
                    if (enemy.aiState == HellEnemyAiState.PATROL && enemy.kind == HellEnemyKind.SKELETON) {
                        enemy.aiState = HellEnemyAiState.REACT
                        enemy.stateTimerSec = 0.40f
                        enemy.animElapsedMs = 0L
                        return EnemyTickOut(trauma = trauma)
                    }
                    enemy.aiState = HellEnemyAiState.CHASE
                    enemy.facingRight = dx >= 0f
                    stepEnemyChaseAndDecisions(enemy, dt, playerX, playerY, playerVx, dx, dy, dist)
                }
            }

            HellEnemyAiState.DEAD -> Unit
        }

        // Gravitasi nyata & cek pijakan platform: musuh yang keluar tepi platform langsung jatuh ke lantai (anti-terbang!).
        if (enemy.aiState != HellEnemyAiState.JUMPING &&
            enemy.aiState != HellEnemyAiState.BLINK &&
            enemy.aiState != HellEnemyAiState.DEAD
        ) {
            applyEnemyGravityAndSupport(enemy, dt)
        }

        if (enemy.hp <= 0f) {
            return handleEnemyDeath(enemy)
        }
        return EnemyTickOut(trauma = trauma)
    }

    private fun stepEnemyChaseAndDecisions(
        enemy: HellEnemyEntity,
        dt: Float,
        playerX: Float,
        playerY: Float,
        playerVx: Float,
        dx: Float,
        dy: Float,
        dist: Float
    ) {
        when (enemy.kind) {
            HellEnemyKind.SKELETON -> {
                // Otak Flanking: Skeleton ganjil & genap mengambil sisi kiri/kanan pemain agar mengepung, tidak menumpuk!
                val flankOffset = if (enemy.slotId % 2 == 0) -46f else 46f
                val desiredX = (playerX + flankOffset).coerceIn(enemy.minZoneX, enemy.maxZoneX)
                if (dy < -36f && enemy.leapCooldownSec <= 0f && abs(dx) < 125f) {
                    val plat = findPlatformNearInSection(enemy.sectionIndex, playerX, playerY)
                    if (plat != null) {
                        enemy.leapTargetX = playerX.coerceIn(plat.leftX + 12f, plat.rightX - 12f)
                        enemy.leapTargetY = plat.surfaceY
                        enemy.leapCooldownSec = 4.4f
                        enemy.activeSkillIndex = 99
                        enemy.aiState = HellEnemyAiState.TELEGRAPH
                        enemy.stateTimerSec = 0.22f
                        return
                    }
                }
                val toDesired = desiredX - enemy.x
                if (abs(toDesired) > 16f) {
                    val dir = if (toDesired >= 0f) 1f else -1f
                    enemy.x = (enemy.x + dir * enemy.kind.moveSpeed * dt).coerceIn(enemy.minZoneX, enemy.maxZoneX)
                }
                // Jika pemain menjauh/melompat di jarak sedang -> gunakan Bone Spike Erupt! Jika dekat -> Axe Chop!
                val wantsBoneSpike = enemy.specialCooldownSec <= 0f && dist in 72f..150f
                if (enemy.attackCooldownSec <= 0f && (dist < 76f || wantsBoneSpike)) {
                    enemy.activeSkillIndex = if (wantsBoneSpike) 1 else 0
                    enemy.attackCooldownSec = 1.85f + difficulty.telegraphBonusSec
                    if (enemy.activeSkillIndex == 1) enemy.specialCooldownSec = 5.0f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.34f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x + (if (enemy.facingRight) 18f else -18f), enemy.y - 36f, 1.05f, enemy.facingRight, 0.34f, friendly = false)
                }
            }

            HellEnemyKind.FIRE_WORM -> {
                // Mid-range artillery: jaga jarak 110..230 px, mundur bila terlalu dekat (< 75 px), tembak fireball parabola datar
                val absDx = abs(dx)
                val plat = findSupportingPlatform(enemy.x, enemy.y)
                val minX = if (plat != null) maxOf(enemy.minZoneX, plat.leftX + 14f) else enemy.minZoneX
                val maxX = if (plat != null) minOf(enemy.maxZoneX, plat.rightX - 14f) else enemy.maxZoneX
                if (absDx < 75f) {
                    val retreatDir = if (dx >= 0f) -1f else 1f
                    enemy.x = (enemy.x + retreatDir * enemy.kind.moveSpeed * 0.90f * dt).coerceIn(minX, maxX)
                } else if (absDx < 110f) {
                    val retreatDir = if (dx >= 0f) -1f else 1f
                    enemy.x = (enemy.x + retreatDir * enemy.kind.moveSpeed * 0.55f * dt).coerceIn(minX, maxX)
                } else if (absDx > 230f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    enemy.x = (enemy.x + dir * enemy.kind.moveSpeed * dt).coerceIn(minX, maxX)
                }
                if (enemy.attackCooldownSec <= 0f && dist <= 310f) {
                    enemy.activeSkillIndex = 0
                    enemy.attackCooldownSec = 2.4f + difficulty.telegraphBonusSec
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.36f + difficulty.telegraphBonusSec
                    spawnVfx(
                        stripId = "hell_attack_glint",
                        x = enemy.x + (if (enemy.facingRight) 20f else -20f),
                        y = enemy.y - 26f,
                        scale = 1.05f,
                        facingRight = enemy.facingRight,
                        durationSec = 0.36f,
                        friendly = false
                    )
                }
            }

            HellEnemyKind.EVIL_WIZARD -> {
                // Otak Kiter Taktis: jaga jarak ideal 125..245 px; jika pemain mendekat (< 96 px), Blink/Jump ke platform terjauh!
                if (dist < 96f && enemy.leapCooldownSec <= 0f) {
                    val targetPlat = findFarthestPlatformInSection(enemy.sectionIndex, playerX)
                    if (targetPlat != null) {
                        enemy.leapTargetX = targetPlat.centerX
                        enemy.leapTargetY = targetPlat.surfaceY
                        enemy.leapCooldownSec = 4.5f
                        if (nextUnitFloat() < 0.65f) {
                            spawnVfx("hell_blink_out", enemy.x, enemy.y - 38f, 1.35f, enemy.facingRight, 0.38f, friendly = false)
                            enemy.aiState = HellEnemyAiState.BLINK
                            enemy.stateTimerSec = 0.32f
                        } else {
                            enemy.activeSkillIndex = 99
                            enemy.aiState = HellEnemyAiState.TELEGRAPH
                            enemy.stateTimerSec = 0.16f
                        }
                        return
                    }
                }
                if (abs(dx) < 120f) {
                    // Mundur menjaga jarak tembak (tanpa jatuh dari platform!)
                    val retreatDir = if (dx >= 0f) -1f else 1f
                    val plat = findSupportingPlatform(enemy.x, enemy.y)
                    val minX = if (plat != null) maxOf(enemy.minZoneX, plat.leftX + 14f) else enemy.minZoneX
                    val maxX = if (plat != null) minOf(enemy.maxZoneX, plat.rightX - 14f) else enemy.maxZoneX
                    enemy.x = (enemy.x + retreatDir * enemy.kind.moveSpeed * 0.72f * dt).coerceIn(minX, maxX)
                } else if (abs(dx) > 250f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    enemy.x = (enemy.x + dir * enemy.kind.moveSpeed * dt).coerceIn(enemy.minZoneX, enemy.maxZoneX)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 340f) {
                    // Jika pemain relatif diam / habis mendarat -> jebak dengan Shadow Spikes; kalau berlari -> Lead-Shot Shadow Bolt!
                    val playerSlow = abs(playerVx) < 30f
                    enemy.activeSkillIndex = if (enemy.specialCooldownSec <= 0f && (playerSlow || nextUnitFloat() < 0.45f)) 1 else 0
                    enemy.attackCooldownSec = 2.25f + difficulty.telegraphBonusSec
                    if (enemy.activeSkillIndex == 1) enemy.specialCooldownSec = 5.2f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.40f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x, enemy.y - 52f, 1.15f, enemy.facingRight, 0.38f, friendly = false)
                }
            }

            HellEnemyKind.DEMON_LORD -> {
                // ── OTAK TAKTIS DEMON LORD (Beradaptasi dengan posisi, kecepatan, & kebiasaan pemain — menantang bahkan di EASY!) ──
                val speedMult = if (enemy.phaseTwoTriggered) 1.30f else 1.10f
                val predictedPlayerX = (playerX + playerVx * 0.42f).coerceIn(enemy.minZoneX, enemy.maxZoneX)

                // 1. ANTI-CAMP PLATFORM LEAP: jika pemain di platform atas atau beda ketinggian > 34 px -> kejar dengan lompatan!
                val heightDiff = abs(playerY - enemy.y)
                if (heightDiff > 34f && enemy.leapCooldownSec <= 0f && dist < 480f) {
                    val groundAtTarget = floorSurfaceYAt(predictedPlayerX)
                    val targetPlat = if (playerY < groundAtTarget - 24f) {
                        findPlatformNearInSection(4, predictedPlayerX, playerY)
                    } else {
                        null
                    }
                    enemy.leapTargetX = if (targetPlat != null) {
                        predictedPlayerX.coerceIn(targetPlat.leftX + 24f, targetPlat.rightX - 24f)
                    } else {
                        predictedPlayerX
                    }
                    enemy.leapTargetY = targetPlat?.surfaceY ?: floorSurfaceYAt(enemy.leapTargetX)
                    enemy.leapCooldownSec = if (enemy.phaseTwoTriggered) 3.4f else 4.6f
                    enemy.activeSkillIndex = 99
                    enemy.lastUsedSkillIndex = 99
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.40f + difficulty.telegraphBonusSec
                    spawnVfx("hell_ground_crack_warn", enemy.x, enemy.y - 4f, 1.65f, enemy.facingRight, 0.44f, friendly = false)
                    return
                }

                // 2. ANTI-GREED PUNISH: jika pemain terlalu lama nempel spam serangan di depan muka Boss (> 1.15s) -> Fire Nova Repel!
                if (enemy.closePressureSec >= 1.15f && enemy.attackCooldownSec <= 0.35f) {
                    enemy.closePressureSec = 0f
                    enemy.activeSkillIndex = 3 // Shockwave Repel Nova!
                    enemy.lastUsedSkillIndex = 3
                    enemy.attackCooldownSec = 1.95f + difficulty.telegraphBonusSec
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.38f + difficulty.telegraphBonusSec
                    spawnVfx("hell_ground_crack_warn", enemy.x, enemy.y - 6f, 1.75f, enemy.facingRight, 0.40f, friendly = false)
                    return
                }

                // 3. ANTI-KITE GAP CLOSER: jika pemain kabur terlalu jauh (> 270 px) -> lompat mencegat jalur lari pemain!
                if (dist > 270f && enemy.leapCooldownSec <= 0f) {
                    enemy.leapTargetX = predictedPlayerX
                    enemy.leapTargetY = floorSurfaceYAt(enemy.leapTargetX)
                    enemy.leapCooldownSec = if (enemy.phaseTwoTriggered) 3.8f else 5.0f
                    enemy.activeSkillIndex = 99
                    enemy.lastUsedSkillIndex = 99
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.42f + difficulty.telegraphBonusSec
                    spawnVfx("hell_ground_crack_warn", enemy.x, enemy.y - 4f, 1.65f, enemy.facingRight, 0.44f, friendly = false)
                    return
                }

                // Maju mendekat ke jarak duel optimal
                if (abs(dx) > 74f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    enemy.x = (enemy.x + dir * enemy.kind.moveSpeed * speedMult * dt).coerceIn(enemy.minZoneX, enemy.maxZoneX)
                }

                // 4. PEMILIHAN SKILL TAKTIS (anti-repeat beruntun, membaca jarak & Phase II combo!)
                if (enemy.specialCooldownSec <= 0f && dist in 135f..520f) {
                    val chosen = when {
                        enemy.phaseTwoTriggered && difficulty.enableFireTornado && enemy.lastUsedSkillIndex != 2 && dist > 180f -> 2
                        enemy.lastUsedSkillIndex != 1 -> 1
                        else -> 0
                    }
                    enemy.activeSkillIndex = chosen
                    enemy.lastUsedSkillIndex = chosen
                    enemy.specialCooldownSec = if (enemy.phaseTwoTriggered) 4.0f else 5.2f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.46f + difficulty.telegraphBonusSec
                    tickBossRoar = true
                    spawnVfx("hell_boss_roar_wave", enemy.x, enemy.y - 68f, 1.65f, enemy.facingRight, 0.48f, friendly = false)
                } else if (enemy.attackCooldownSec <= 0f && dist < 176f) {
                    enemy.activeSkillIndex = 0
                    enemy.lastUsedSkillIndex = 0
                    val isComboChain = enemy.comboFollowUpCharges > 0
                    if (isComboChain) enemy.comboFollowUpCharges--
                    enemy.attackCooldownSec = (if (isComboChain) 2.2f else if (enemy.phaseTwoTriggered) 1.55f else 2.05f) + difficulty.telegraphBonusSec
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = (if (isComboChain) 0.34f else 0.42f) + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x + (if (enemy.facingRight) 36f else -36f), enemy.y - 74f, 1.55f, enemy.facingRight, 0.42f, friendly = false)
                }
            }
        }
    }

    private fun executeEnemySkillImpact(
        enemy: HellEnemyEntity,
        playerX: Float,
        playerY: Float,
        playerVx: Float
    ): Float {
        val dir = if (enemy.facingRight) 1f else -1f
        val dmgMult = difficulty.enemyDmgMult
        val leadX = (playerX + playerVx * 0.36f).coerceIn(enemy.minZoneX, enemy.maxZoneX)
        return when (enemy.kind) {
            HellEnemyKind.SKELETON -> {
                if (enemy.activeSkillIndex == 1) {
                    spawnVfx(
                        stripId = "hell_bone_spike_erupt",
                        x = leadX,
                        y = enemy.y - 18f,
                        scale = 1.25f,
                        facingRight = enemy.facingRight,
                        durationSec = 0.58f,
                        friendly = false,
                        damage = 34f * dmgMult,
                        hitRadius = 44f
                    )
                } else {
                    damageHeroIfInRange(enemy.x + dir * 34f, enemy.y - 24f, 48f, 26f * dmgMult, playerX, playerY)
                }
                0.08f
            }

            HellEnemyKind.FIRE_WORM -> {
                val spawnX = enemy.x + dir * 22f
                val spawnY = enemy.y - 24f
                val targetY = playerY - 24f
                val len = hypot(leadX - spawnX, targetY - spawnY).coerceAtLeast(1f)
                val spd = 205f
                spawnVfx(
                    stripId = "fire_worm_fireball",
                    x = spawnX,
                    y = spawnY,
                    scale = 1.35f,
                    facingRight = leadX >= enemy.x,
                    durationSec = 2.1f,
                    friendly = false,
                    vx = ((leadX - spawnX) / len) * spd,
                    vy = ((targetY - spawnY) / len) * spd,
                    damage = 26f * dmgMult,
                    hitRadius = 26f,
                    spawnsOnExpireStripId = "fire_worm_explosion",
                    spawnsOnExpireDamage = 28f * dmgMult,
                    spawnsOnExpireRadius = 46f
                )
                0.10f
            }

            HellEnemyKind.EVIL_WIZARD -> {
                if (enemy.activeSkillIndex == 1) {
                    spawnVfx(
                        stripId = "dark_vfx_02_phantom",
                        x = enemy.x,
                        y = enemy.y - 46f,
                        scale = 1.6f,
                        facingRight = enemy.facingRight,
                        durationSec = 0.82f,
                        friendly = false
                    )
                    spawnVfx(
                        stripId = "hell_meteor_shadow",
                        x = leadX,
                        y = playerY - 2f,
                        scale = 1.15f,
                        facingRight = true,
                        durationSec = 0.44f + difficulty.telegraphBonusSec,
                        friendly = false,
                        spawnsOnExpireStripId = "hell_shadow_spikes",
                        spawnsOnExpireDamage = 46f * dmgMult,
                        spawnsOnExpireRadius = 52f
                    )
                } else {
                    // Lead-Shot Dark Bolt membidik posisi prediksi pemain!
                    val len = hypot(leadX - enemy.x, (playerY - 28f) - (enemy.y - 42f)).coerceAtLeast(1f)
                    val spd = 225f
                    spawnVfx(
                        stripId = "dark_vfx_01_bolt",
                        x = enemy.x + dir * 28f,
                        y = enemy.y - 42f,
                        scale = 1.45f,
                        facingRight = leadX >= enemy.x,
                        durationSec = 2.2f,
                        friendly = false,
                        vx = ((leadX - enemy.x) / len) * spd,
                        vy = (((playerY - 28f) - (enemy.y - 42f)) / len) * spd,
                        damage = 38f * dmgMult,
                        hitRadius = 30f,
                        spawnsOnExpireStripId = "dark_vfx_01_impact",
                        spawnsOnExpireDamage = 0f
                    )
                }
                0.10f
            }

            HellEnemyKind.DEMON_LORD -> {
                tickBossSlam = true
                when (enemy.activeSkillIndex) {
                    0 -> {
                        // Inferno Cleave + Predictive Lava Wave!
                        damageHeroIfInRange(enemy.x + dir * 84f, enemy.y - 44f, 108f, 70f * dmgMult, playerX, playerY)
                        spawnVfx(
                            stripId = "levi_lava_geyser",
                            x = enemy.x + dir * 96f,
                            y = enemy.y - 30f,
                            scale = 1.65f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.72f,
                            friendly = false,
                            vx = dir * 115f,
                            damage = 52f * dmgMult,
                            hitRadius = 54f
                        )
                        if (enemy.phaseTwoTriggered) {
                            spawnVfx(
                                stripId = "levi_lava_geyser",
                                x = enemy.x - dir * 82f,
                                y = enemy.y - 30f,
                                scale = 1.50f,
                                facingRight = !enemy.facingRight,
                                durationSec = 0.68f,
                                friendly = false,
                                vx = -dir * 100f,
                                damage = 46f * dmgMult,
                                hitRadius = 48f
                            )
                        }
                        0.34f
                    }
                    1 -> {
                        // Predictive Meteor Trap Box (membentuk jebakan kiri-tengah-kanan mengikuti arah lari pemain!)
                        val count = if (enemy.phaseTwoTriggered) 4 else 3
                        for (m in 0 until count) {
                            val mx = (leadX + (m - (count - 1) * 0.5f) * 92f).coerceIn(enemy.minZoneX, enemy.maxZoneX)
                            val my = if (m == 1) playerY else floorSurfaceYAt(mx)
                            spawnVfx(
                                stripId = "hell_meteor_shadow",
                                x = mx,
                                y = my - 2f,
                                scale = 1.48f,
                                facingRight = true,
                                durationSec = 0.54f + difficulty.telegraphBonusSec,
                                friendly = false,
                                spawnsOnExpireStripId = "hell_meteor_strike",
                                spawnsOnExpireDamage = 64f * dmgMult,
                                spawnsOnExpireRadius = 62f
                            )
                        }
                        0.26f
                    }
                    3 -> {
                        // Anti-Greed Close-Range Fire Nova Repel!
                        spawnVfx(
                            stripId = "levi_fire_nova",
                            x = enemy.x,
                            y = enemy.y - 10f,
                            scale = 2.15f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.65f,
                            friendly = false,
                            damage = 58f * dmgMult,
                            hitRadius = 114f
                        )
                        0.38f
                    }
                    else -> {
                        // Hellfire Tornado menyapu lantai Sanctum + memaksa pemain naik ke platform!
                        val tornadoX = enemy.x + dir * 48f
                        spawnVfx(
                            stripId = "hell_fire_tornado",
                            x = tornadoX,
                            y = floorSurfaceYAt(tornadoX) - 38f,
                            scale = 1.65f,
                            facingRight = dir > 0f,
                            durationSec = 3.5f,
                            friendly = false,
                            vx = dir * 126f,
                            damage = 46f * dmgMult,
                            hitRadius = 46f
                        )
                        0.30f
                    }
                }
            }
        }
    }

    private fun applyPlayerDamageCircle(
        cx: Float,
        cy: Float,
        radius: Float,
        baseDmg: Float,
        forceCrit: Boolean,
        applyBurn: Boolean,
        applyArmorShred: Boolean,
        stunSec: Float,
        knockbackDir: Float
    ): PlayerHitResult {
        var hitCount = 0
        var anyCrit = false
        for (i in enemies.indices) {
            val e = enemies[i]
            if (!e.isAlive) continue
            val ex = e.x
            val ey = e.y - e.kind.heightPx * 0.5f
            if (hypot(ex - cx, ey - cy) <= radius + e.kind.halfWidth) {
                hitCount++
                val isCrit = forceCrit || (nextUnitFloat() < activeForm.critChance)
                if (isCrit) anyCrit = true
                var dmg = baseDmg * (if (isCrit) activeForm.critMultiplier else 1f)
                if (e.armorShredRemainingSec > 0f) dmg *= 1.25f
                e.hp -= dmg
                e.hurtFlashSec = 0.18f
                e.isProvoked = true
                if (applyBurn) {
                    e.burnRemainingSec = 4.0f
                    e.burnTickAccumSec = 0f
                }
                if (applyArmorShred) {
                    e.armorShredRemainingSec = 4.0f
                }
                if (stunSec > 0f) {
                    e.stunRemainingSec = maxOf(e.stunRemainingSec, if (e.kind == HellEnemyKind.DEMON_LORD) stunSec * 0.45f else stunSec)
                }
                if (e.kind != HellEnemyKind.DEMON_LORD) {
                    e.x = (e.x + knockbackDir * 18f).coerceIn(e.minZoneX, e.maxZoneX)
                    if (e.aiState != HellEnemyAiState.ATTACK && e.aiState != HellEnemyAiState.JUMPING) {
                        e.aiState = HellEnemyAiState.HURT
                        e.stateTimerSec = 0.22f
                    }
                }
                val txt = if (isCrit) "-${dmg.roundToInt()} CRIT!" else "-${dmg.roundToInt()}"
                val col = when {
                    isCrit -> activeForm.accentColorArgb
                    applyBurn -> 0xFFFFAA44L
                    else -> 0xFFFFF2D0L
                }
                spawnFloatingText(txt, e.x, e.y - e.kind.heightPx - 6f, col, isCrit = isCrit)
            }
        }
        return PlayerHitResult(hitCount = hitCount, anyCrit = anyCrit)
    }

    private fun damageHeroIfInRange(
        cx: Float,
        cy: Float,
        radius: Float,
        rawDmg: Float,
        playerX: Float,
        playerY: Float
    ): Boolean {
        if (heroInvulnSec > 0f || heroHp <= 0f) return false
        val py = playerY - 28f
        if (hypot(playerX - cx, py - cy) > radius + 18f) return false
        val mitigated = (rawDmg * (1f - activeForm.damageReduction)).coerceAtLeast(6f)
        heroHp = (heroHp - mitigated).coerceAtLeast(0f)
        heroHurtFlashSec = 0.22f
        heroInvulnSec = 0.42f
        tickHeroHurt = true
        if (heroSuperArmorSec <= 0f) {
            heroAnimClip = "hurt"
            heroActionLockSec = 0.18f
            heroAnimElapsedMs = 0L
        }
        spawnFloatingText("-${mitigated.roundToInt()}", playerX, playerY - 58f, 0xFFFF5260L)
        return true
    }

    private fun handleEnemyDeath(enemy: HellEnemyEntity): EnemyTickOut {
        enemy.hp = 0f
        enemy.aiState = HellEnemyAiState.DEAD
        enemy.animElapsedMs = 0L
        enemy.burnRemainingSec = 0f
        enemy.armorShredRemainingSec = 0f
        enemy.stunRemainingSec = 0f
        enemy.bossAwakened = false
        enemy.respawnRemainingSec = when (enemy.kind) {
            HellEnemyKind.SKELETON -> difficulty.skeletonRespawnSec
            HellEnemyKind.FIRE_WORM -> difficulty.fireWormRespawnSec
            HellEnemyKind.EVIL_WIZARD -> difficulty.wizardRespawnSec
            HellEnemyKind.DEMON_LORD -> difficulty.bossRespawnSec
        }
        if (enemy.kind == HellEnemyKind.DEMON_LORD) {
            tickBossDefeated = true
        }
        val gold = goldRewardFor(enemy.kind, difficulty)
        spawnFloatingText("+$gold GOLD!", enemy.x, enemy.y - enemy.kind.heightPx - 12f, 0xFFFFD64AL, isCrit = true)
        spawnVfx(
            stripId = if (enemy.kind == HellEnemyKind.DEMON_LORD) "levi_fire_nova" else "hell_shadow_explosion",
            x = enemy.x,
            y = enemy.y - 28f,
            scale = if (enemy.kind == HellEnemyKind.DEMON_LORD) 2.15f else 1.15f,
            facingRight = true,
            durationSec = 0.62f,
            friendly = true
        )
        return EnemyTickOut(
            gold = gold,
            trauma = if (enemy.kind == HellEnemyKind.DEMON_LORD) 0.50f else 0.14f
        )
    }

    private fun respawnEnemy(enemy: HellEnemyEntity) {
        val hpMult = if (enemy.kind == HellEnemyKind.DEMON_LORD) difficulty.bossHpMult else difficulty.mobHpMult
        enemy.maxHp = enemy.kind.baseMaxHp * hpMult
        enemy.hp = enemy.maxHp
        enemy.x = enemy.homeX
        enemy.y = enemy.homeY
        enemy.vx = 0f
        enemy.vy = 0f
        enemy.aiState = HellEnemyAiState.PATROL
        enemy.phaseTwoTriggered = false
        enemy.bossAwakened = false
        enemy.isProvoked = false
        enemy.closePressureSec = 0f
        enemy.comboFollowUpCharges = 0
        enemy.lastUsedSkillIndex = -1
        enemy.animElapsedMs = 0L
        enemy.attackCooldownSec = 1.6f
        enemy.specialCooldownSec = 4.5f
        enemy.leapCooldownSec = 4.0f
        spawnVfx("hell_teleport_in", enemy.x, enemy.y - 32f, 1.45f, true, 0.48f, friendly = true)
        if (enemy.kind == HellEnemyKind.DEMON_LORD) {
            spawnFloatingText("DEMON LORD RESPAWNED!", enemy.x, enemy.y - 132f, 0xFFFF9244L, isCrit = true)
        }
    }

    private fun stepActiveVfx(dt: Float, playerX: Float, playerY: Float): Float {
        var trauma = 0f
        for (i in activeVfx.indices) {
            val v = activeVfx[i]
            if (!v.active) continue
            v.elapsedSec += dt
            v.x += v.vx * dt
            v.y += v.vy * dt
            if (v.stripId == "hell_fire_tornado") {
                v.y = floorSurfaceYAt(v.x) - 38f
            }
            if (!v.friendly && v.damage > 0f && !v.hasHit && v.elapsedSec >= v.delayBeforeHitSec) {
                if (damageHeroIfInRange(v.x, v.y, v.hitRadius, v.damage, playerX, playerY)) {
                    v.hasHit = true
                    trauma = maxOf(trauma, 0.22f)
                    if (v.stripId == "fire_worm_fireball" || v.stripId == "dark_vfx_01_bolt") {
                        val nextStrip = v.spawnsOnExpireStripId
                        val nextDmg = v.spawnsOnExpireDamage
                        val nextRad = v.spawnsOnExpireRadius
                        val nx = v.x
                        val ny = v.y
                        val nextScale = if (v.stripId == "fire_worm_fireball") 1.45f else 1.50f
                        val nextFacing = v.facingRight
                        v.active = false
                        if (nextStrip.isNotEmpty()) {
                            spawnVfx(
                                stripId = nextStrip,
                                x = nx,
                                y = ny,
                                scale = nextScale,
                                facingRight = nextFacing,
                                durationSec = 0.52f,
                                friendly = false,
                                damage = nextDmg,
                                hitRadius = nextRad
                            )
                        }
                        continue
                    }
                }
            }
            if (v.elapsedSec >= v.durationSec) {
                val srcStrip = v.stripId
                val nextStrip = v.spawnsOnExpireStripId
                val nextDmg = v.spawnsOnExpireDamage
                val nextRad = v.spawnsOnExpireRadius
                val nx = v.x
                val ny = v.y
                val nextFacing = v.facingRight
                v.active = false
                if (nextStrip.isNotEmpty()) {
                    if (nextStrip == "hell_meteor_strike") tickBossSlam = true
                    val spawnY = if (srcStrip == "hell_meteor_shadow") ny - 32f else ny
                    val spawnScale = if (srcStrip == "hell_meteor_shadow") 1.58f else 1.45f
                    spawnVfx(
                        stripId = nextStrip,
                        x = nx,
                        y = spawnY,
                        scale = spawnScale,
                        facingRight = nextFacing,
                        durationSec = 0.65f,
                        friendly = false,
                        damage = nextDmg,
                        hitRadius = nextRad
                    )
                    trauma = maxOf(trauma, 0.28f)
                }
            }
        }
        return trauma
    }

    private fun stepFloatingTexts(dt: Float) {
        for (i in floatingTexts.indices) {
            val t = floatingTexts[i]
            if (!t.active) continue
            t.elapsedSec += dt
            t.y += t.vy * dt
            if (t.elapsedSec >= t.durationSec) t.active = false
        }
    }

    private fun triggerMorphBurst(x: Float, y: Float, toBattle: Boolean) {
        morphAnimRemainingSec = MORPH_ANIM_DURATION_SEC
        morphAnimTotalSec = MORPH_ANIM_DURATION_SEC
        morphBurstX = x
        morphBurstY = y
        tickMorphBurst = true
        val strip = if (toBattle && activeForm == HellHeroForm.HELL_KNIGHT) "levi_fire_nova" else "hell_shadow_explosion"
        spawnVfx(strip, x, y - 32f, 1.55f, true, 0.56f, friendly = true)
    }

    private fun spawnVfx(
        stripId: String,
        x: Float,
        y: Float,
        scale: Float,
        facingRight: Boolean,
        durationSec: Float,
        friendly: Boolean,
        vx: Float = 0f,
        vy: Float = 0f,
        damage: Float = 0f,
        hitRadius: Float = 36f,
        delayBeforeHitSec: Float = 0f,
        spawnsOnExpireStripId: String = "",
        spawnsOnExpireDamage: Float = 0f,
        spawnsOnExpireRadius: Float = 44f
    ) {
        val slot = activeVfx.firstOrNull { !it.active } ?: activeVfx[0]
        slot.active = true
        slot.stripId = stripId
        slot.x = x
        slot.y = y
        slot.vx = vx
        slot.vy = vy
        slot.scale = scale
        slot.facingRight = facingRight
        slot.elapsedSec = 0f
        slot.durationSec = durationSec
        slot.friendly = friendly
        slot.damage = damage
        slot.hitRadius = hitRadius
        slot.delayBeforeHitSec = delayBeforeHitSec
        slot.hasHit = false
        slot.spawnsOnExpireStripId = spawnsOnExpireStripId
        slot.spawnsOnExpireDamage = spawnsOnExpireDamage
        slot.spawnsOnExpireRadius = spawnsOnExpireRadius
    }

    private fun spawnFloatingText(
        text: String,
        x: Float,
        y: Float,
        colorArgb: Long,
        isCrit: Boolean = false
    ) {
        val slot = floatingTexts.firstOrNull { !it.active } ?: floatingTexts[0]
        slot.active = true
        slot.text = text
        slot.x = x
        slot.y = y
        slot.vy = if (isCrit) -46f else -36f
        slot.colorArgb = colorArgb
        slot.elapsedSec = 0f
        slot.durationSec = if (isCrit) 1.0f else 0.78f
        slot.isCrit = isCrit
    }

    private fun clearTransientVfx() {
        for (i in activeVfx.indices) activeVfx[i].active = false
    }

    private fun findSupportingPlatform(x: Float, y: Float): HellPlatformLedge? {
        for (i in platforms.indices) {
            val p = platforms[i]
            if (x >= p.leftX + 4f && x <= p.rightX - 4f && abs(y - p.surfaceY) <= 4f) {
                return p
            }
        }
        return null
    }

    private fun applyEnemyGravityAndSupport(enemy: HellEnemyEntity, dt: Float) {
        val groundYHere = floorSurfaceYAt(enemy.x)
        // Langkah naik 1 ubin agar mob melangkah mulus ke atas bukit berundak tanpa clipping
        if (groundYHere < enemy.y && enemy.y - groundYHere <= 36f && enemy.vy >= 0f) {
            enemy.y = groundYHere
            enemy.vy = 0f
            return
        }
        if (enemy.y >= groundYHere - 1f && enemy.vy >= 0f) {
            enemy.y = groundYHere
            enemy.vy = 0f
            return
        }
        if (enemy.vy >= 0f) {
            val plat = findSupportingPlatform(enemy.x, enemy.y)
            if (plat != null) {
                enemy.y = plat.surfaceY
                enemy.vy = 0f
                return
            }
        }
        // Tidak ada pijakan di bawah kaki -> jatuh alami dengan gravitasi hingga mendarat di platform bawah atau groundYHere!
        val prevY = enemy.y
        enemy.vy = (enemy.vy + ENEMY_GRAVITY_PX_PER_SEC2 * dt).coerceAtMost(ENEMY_MAX_FALL_SPEED)
        enemy.y += enemy.vy * dt
        for (i in platforms.indices) {
            val p = platforms[i]
            if (enemy.x >= p.leftX + 4f && enemy.x <= p.rightX - 4f &&
                prevY <= p.surfaceY + 2f && enemy.y >= p.surfaceY
            ) {
                enemy.y = p.surfaceY
                enemy.vy = 0f
                return
            }
        }
        if (enemy.y >= groundYHere) {
            enemy.y = groundYHere
            enemy.vy = 0f
        }
    }

    private fun findPlatformNearInSection(sectionIndex: Int, targetX: Float, targetY: Float): HellPlatformLedge? {
        var best: HellPlatformLedge? = null
        var bestScore = Float.MAX_VALUE
        for (i in platforms.indices) {
            val p = platforms[i]
            if (p.sectionIndex != sectionIndex) continue
            val score = abs(p.centerX - targetX) + abs(p.surfaceY - targetY) * 1.4f
            if (score < bestScore) {
                bestScore = score
                best = p
            }
        }
        return best
    }

    private fun findFarthestPlatformInSection(sectionIndex: Int, playerX: Float): HellPlatformLedge? {
        var best: HellPlatformLedge? = null
        var bestDist = -1f
        for (i in platforms.indices) {
            val p = platforms[i]
            if (p.sectionIndex != sectionIndex) continue
            val d = abs(p.centerX - playerX)
            if (d > bestDist) {
                bestDist = d
                best = p
            }
        }
        return best
    }

    private fun nextUnitFloat(): Float {
        rngSeed = rngSeed * 6364136223846793005L + 1442695040888963407L
        val bits = ((rngSeed ushr 40) and 0xFFFFFFL).toInt()
        return bits / 16_777_216f
    }

    /** Membantu unit test memicu kematian hero secara deterministik. */
    internal fun applyDirectHeroDamageForTest(rawDamage: Float) {
        val mitigated = (rawDamage * (1f - activeForm.damageReduction)).coerceAtLeast(1f)
        heroHp = (heroHp - mitigated).coerceAtLeast(0f)
    }

    companion object {
        const val DEATH_TIMEOUT_SECONDS = 180f
        const val MORPH_SWAP_COOLDOWN_SEC = 6.0f
        const val MORPH_ANIM_DURATION_SEC = 0.58f
        const val SWITCH_BANNER_DURATION_SEC = 0.85f
        const val KNIGHT_ARMED_IDLE_SHEATHE_SEC = 5.5f
        const val SKELETON_ENGAGE_DIST_PX = 168f
        const val FIRE_WORM_ENGAGE_DIST_PX = 290f
        const val FIRE_WORM_DISENGAGE_DIST_PX = 420f
        const val WIZARD_ENGAGE_DIST_PX = 235f
        const val BOSS_ENGAGE_DIST_PX = 275f
        private const val ENEMY_GRAVITY_PX_PER_SEC2 = 760f
        private const val ENEMY_MAX_FALL_SPEED = 480f
        private const val MAX_VFX_SLOTS = 36
        private const val MAX_FLOATING_TEXTS = 24
    }
}
