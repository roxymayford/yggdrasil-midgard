package com.roxymayford.roxterm.ui.world.hell

import com.roxymayford.roxterm.ui.world.physics.PlayerBody
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.TileType
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Mesin simulasi 60 Hz untuk **Hell Battleground 8-Seksi (`240×32`)** (*Stringstar & Sky-Island Arena*):
 * - **4 Playable Heroes:** `HELL_KNIGHT` (wall-climb), `NIGHTBORNE`, `ARCANE_WIZARD` (persistent buff/heal), `ADVENTURER`.
 * - **23 Enemies & 4 Phased Bosses:** Demon Lord, Undead Executioner, Frost Guardian, & Fallen King (1v1 Throne).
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
    var heroPassThroughSec: Float = 0f
        private set
    var heroShieldHp: Float = 0f
        private set
    var heroShieldRemainingSec: Float = 0f
        private set
    var heroComboStep: Int = 0
        private set
    var heroComboWindowSec: Float = 0f
        private set
    var heroGuaranteedCrit: Boolean = false
        internal set
    var heroHurtFlashSec: Float = 0f
        private set
    var heroDashVelocityX: Float = 0f
        private set
    var heroDashTimeSec: Float = 0f
        private set
    var hitStopRemainingSec: Float = 0f
        private set
    val isHitStopActive: Boolean
        get() = hitStopRemainingSec > 0f
    var heroKnockbackVx: Float = 0f
        private set
    var heroKnockbackTimeSec: Float = 0f
        private set
    var isChargingAttack: Boolean = false
        private set
    var heroChargeSec: Float = 0f
        private set
    val heroChargeRatio: Float
        get() = if (!isChargingAttack) 0f else (heroChargeSec / CHARGE_MAX_SEC).coerceIn(0f, 1f)
    var rpgComboCount: Int = 0
        private set
    val rpgComboBonusPercent: Int
        get() = (rpgComboCount * 2).coerceAtMost(30)
    var heroEnergy: Float = 0f
        private set
    var heroOverdriveSec: Float = 0f
        private set
    val isEnergyFull: Boolean
        get() = heroEnergy >= HERO_ENERGY_MAX - 0.01f
    var heroBuffAegisSec: Float = 0f
        private set
    var heroBuffHasteSec: Float = 0f
        private set
    var heroDebuffBurnSec: Float = 0f
        private set
    var heroDebuffPoisonSec: Float = 0f
        private set
    var heroDebuffCurseSec: Float = 0f
        private set
    var heroDebuffSlowSec: Float = 0f
        private set
    // Buff persisten Arcane Wizard — TIDAK PERNAH dihapus saat selectHeroForm / swapHeroForm!
    var wizAegisBuffSec: Float = 0f
        private set
    var wizRegenBuffSec: Float = 0f
        private set
    var wizManaWardSec: Float = 0f
        private set
    var wizSovereignBlessSec: Float = 0f
        private set
    private var wizHotTickAccumSec: Float = 0f
    val hasActiveWizardBuff: Boolean
        get() = wizAegisBuffSec > 0f ||
            wizRegenBuffSec > 0f ||
            wizManaWardSec > 0f ||
            wizSovereignBlessSec > 0f
    val activeWizardBuffCount: Int
        get() = (if (wizAegisBuffSec > 0f) 1 else 0) +
            (if (wizRegenBuffSec > 0f) 1 else 0) +
            (if (wizManaWardSec > 0f) 1 else 0) +
            (if (wizSovereignBlessSec > 0f) 1 else 0)
    val heroMoveSpeedMultiplier: Float
        get() = activeForm.moveSpeedMult *
            (if (heroOverdriveSec > 0f) 1.18f else 1f) *
            (if (heroBuffHasteSec > 0f) 1.18f else 1f) *
            (if (wizAegisBuffSec > 0f) 1.20f else 1f) *
            (if (heroDebuffSlowSec > 0f) 0.72f else 1f)
    private var rpgComboDecaySec: Float = 0f
    private var heroBurnTickAccumSec: Float = 0f
    private var heroPoisonTickAccumSec: Float = 0f
    private var pendingHeroLaunchVy: Float = 0f
    private var lastKnownPlayerX: Float = 0f
    private var lastKnownPlayerY: Float = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
    private var lastKnownPlayerVx: Float = 0f
    private var lastKnownPlayerGrounded: Boolean = true

    /** Sisa waktu Hell Knight memegang pedang sebelum menyarungkannya saat diam 4–7 detik (`5.5s`). */
    var knightWeaponArmedSec: Float = KNIGHT_ARMED_IDLE_SHEATHE_SEC
        private set
    private var knightCombatStanceSec: Float = 0f
    private var knightDashUseRoll: Boolean = false
    private var knightSlideSec: Float = 0f
    private var knightTurnAroundSec: Float = 0f
    private var knightWasDashing: Boolean = false
    // State animasi penuh Adventurer (29 clip)
    private var advSwordDrawSec: Float = 0f
    private var advSwordSheatheSec: Float = 0f
    private var advIdleCalmSec: Float = 0f
    private var advCombatStanceSec: Float = 0f
    private var advSomersaultSec: Float = 0f
    private var advStandSec: Float = 0f
    private var advItemsAnimSec: Float = 0f
    private var advAirFinisherSec: Float = 0f
    private var advCastLoopSec: Float = 0f

    // Cooldown seluruh aksi tempur, magic, & swap form
    var basicAtkCdSec: Float = 0f
        private set
    var dashCdSec: Float = 0f
        private set
    var skillCdSec: Float = 0f
        private set
    var magicCdSec: Float = 0f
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
        private set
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

    // Permintaan teleportasi satu-kali untuk NightBorne Phantom Blink
    private var pendingHeroTeleportX: Float? = null
    private var pendingHeroBlinkFacing: Boolean? = null

    // Status wall-climb Knight untuk partikel percikan & cooldown pesan petunjuk
    private var wallSparkAccumSec: Float = 0f
    private var climbHintCdSec: Float = 0f
    private var isPlayerWallClimbingNow: Boolean = false

    // Daftar musuh, platform per seksi, & kolam VFX/floating-text (zero-allocation!)
    val enemies: MutableList<HellEnemyEntity> = ArrayList(56)
    val platforms: MutableList<HellPlatformLedge> = ArrayList(28)
    private val pendingDynamicSpawns: MutableList<HellEnemyEntity> = ArrayList(8)
    private var pendingCleanupDynamicSummons: Boolean = false
    val activeVfx: Array<HellActiveVfx> = Array(MAX_VFX_SLOTS) { HellActiveVfx() }
    val floatingTexts: Array<HellFloatingText> = Array(MAX_FLOATING_TEXTS) { HellFloatingText() }

    /** Benar saat pemain berada di Ruang Tahta 1v1 Fallen King dan duel boss sedang aktif (tersegel). */
    val isFallenThroneDuelActive: Boolean
        get() {
            if (!isBattleModeActive || currentSection != HellSection.SEC_8_FALLEN_THRONE) return false
            for (i in enemies.indices) {
                val e = enemies[i]
                if (e.kind == HellEnemyKind.FALLEN_KING && !e.isSummonedBossAlly) {
                    return e.isAlive && e.bossAwakened
                }
            }
            return false
        }

    /**
     * Mengembalikan tujuan teleportasi portal Tahta 1v1 Fallen King jika pemain berada dalam radius `44 px`.
     * Portal keluar di Sec 8 terkunci selama [isFallenThroneDuelActive] bernilai `true`.
     */
    fun findThronePortalTarget(playerX: Float, playerY: Float, world: RealmWorld): Pair<Float, Float>? {
        val entryDist = hypot(playerX - world.fallenThronePortalEntryX, playerY - world.fallenThronePortalEntryY)
        if (entryDist <= THRONE_PORTAL_RADIUS_PX) {
            return world.fallenThronePortalExitX to world.fallenThronePortalExitY
        }
        val exitDist = hypot(playerX - world.fallenThronePortalExitX, playerY - world.fallenThronePortalExitY)
        if (exitDist <= THRONE_PORTAL_RADIUS_PX && !isFallenThroneDuelActive) {
            return world.fallenThronePortalEntryX to world.fallenThronePortalEntryY
        }
        return null
    }

    private var currentWorld: RealmWorld? = null
    private var arenaLeftX: Float = RealmLayout.TILE_SIZE * 1.5f
    private var lastBossRightX: Float = RealmLayout.HELL_LAST_BOSS_WIDTH_TILES * RealmLayout.TILE_SIZE.toFloat()
    private var bossSanctumRightX: Float =
        (RealmLayout.HELL_LAST_BOSS_WIDTH_TILES + RealmLayout.HELL_BOSS_SANCTUM_WIDTH_TILES) *
            RealmLayout.TILE_SIZE.toFloat()
    private var thresholdRightX: Float =
        (RealmLayout.HELL_LAST_BOSS_WIDTH_TILES +
            RealmLayout.HELL_BOSS_SANCTUM_WIDTH_TILES +
            RealmLayout.HELL_THRESHOLD_WIDTH_TILES) * RealmLayout.TILE_SIZE.toFloat()
    private var arcaneHallsRightX: Float =
        (RealmLayout.HELL_LAST_BOSS_WIDTH_TILES +
            RealmLayout.HELL_BOSS_SANCTUM_WIDTH_TILES +
            RealmLayout.HELL_THRESHOLD_WIDTH_TILES +
            RealmLayout.HELL_ARCANE_HALLS_WIDTH_TILES) * RealmLayout.TILE_SIZE.toFloat()
    private var arenaRightX: Float =
        (RealmLayout.HELL_TOTAL_WIDTH_TILES - RealmLayout.LAVA_PIT_WIDTH_TILES - 2) *
            RealmLayout.TILE_SIZE.toFloat()
    private var floorY: Float = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
    private var arenaInitializedForWidth: Float = -1f
    private var initializedLastBossRightX: Float = -1f
    private var rngSeed: Long = 0x5EED_CAFE_1337L

    // Flag audio internal untuk 1 tick simulasi
    private var tickBossRoar: Boolean = false
    private var tickBossSlam: Boolean = false
    private var tickBossDefeated: Boolean = false
    private var tickHeroHurt: Boolean = false
    private var tickMorphBurst: Boolean = false
    private var tickBuffApplied: Boolean = false
    private var tickDebuffApplied: Boolean = false
    private var tickEnergySurge: Boolean = false

    private fun floorSurfaceYAt(x: Float): Float =
        currentWorld?.hellGroundSurfaceYAt(x) ?: floorY

    private fun isReedPitAt(worldX: Float): Boolean {
        val world = currentWorld ?: return false
        val tx = (worldX / RealmLayout.TILE_SIZE).toInt().coerceIn(0, world.tileMap.width - 1)
        if (tx in RealmLayout.TWILIGHT_REED_START_TX..RealmLayout.TWILIGHT_REED_END_TX) return true
        if (tx >= world.lavaStartTileX && world.zoneBounds.zoneAtTile(tx) == WorldZone.HELL) {
            return true
        }
        return world.tileMap.tileAt(tx, RealmLayout.GROUND_SURFACE_ROW) == TileType.LAVA
    }

    private fun safeCoerceIn(value: Float, boundA: Float, boundB: Float): Float {
        val lo = minOf(boundA, boundB)
        val hi = maxOf(boundA, boundB)
        return value.coerceIn(lo, hi)
    }

    private fun safePlatMinX(enemy: HellEnemyEntity, plat: HellPlatformLedge?): Float {
        if (plat == null) return minOf(enemy.minZoneX, enemy.maxZoneX)
        val platMin = plat.leftX + 12f
        val platMax = maxOf(platMin, plat.rightX - 12f)
        val cMin = maxOf(enemy.minZoneX, platMin)
        val cMax = minOf(enemy.maxZoneX, platMax)
        return if (cMax >= cMin) cMin else platMin
    }

    private fun safePlatMaxX(enemy: HellEnemyEntity, plat: HellPlatformLedge?): Float {
        if (plat == null) return maxOf(enemy.minZoneX, enemy.maxZoneX)
        val platMin = plat.leftX + 12f
        val platMax = maxOf(platMin, plat.rightX - 12f)
        val cMin = maxOf(enemy.minZoneX, platMin)
        val cMax = minOf(enemy.maxZoneX, platMax)
        return if (cMax >= cMin) cMax else platMax
    }

    private fun safeGroundSpawnX(rawX: Float, minX: Float, maxX: Float): Float {
        val clamped = safeCoerceIn(rawX, minX, maxX)
        if (!isReedPitAt(clamped)) return clamped
        val tilePx = RealmLayout.TILE_SIZE.toFloat()
        for (step in 1..12) {
            val left = safeCoerceIn(clamped - step * tilePx, minX, maxX)
            if (!isReedPitAt(left)) return left
            val right = safeCoerceIn(clamped + step * tilePx, minX, maxX)
            if (!isReedPitAt(right)) return right
        }
        return clamped
    }

    /** Menentukan seksi Hell berdasarkan koordinat (X, Y) pemain (8 seksi termasuk Sky-Island & Fallen King Throne). */
    fun resolveSectionAt(worldX: Float, worldY: Float = floorY): HellSection {
        val tilePx = RealmLayout.TILE_SIZE.toFloat()
        if (worldY <= 13f * tilePx + 24f && worldX <= 40.5f * tilePx) {
            return HellSection.SEC_8_FALLEN_THRONE
        }
        if (worldY <= (RealmLayout.SKY_ISLAND_ROW + 3) * RealmLayout.TILE_SIZE) {
            return if (worldX < RealmLayout.SKY_FROST_DIVIDER_TX * RealmLayout.TILE_SIZE) {
                HellSection.SEC_7_FROST_CITADEL
            } else {
                HellSection.SEC_6_SKY_BASTION
            }
        }
        return when {
            worldX <= lastBossRightX -> HellSection.SEC_5_REAPER_CITADEL
            worldX <= bossSanctumRightX -> HellSection.SEC_4_BOSS_SANCTUM
            worldX <= thresholdRightX -> HellSection.SEC_3_THRESHOLD
            worldX <= arcaneHallsRightX -> HellSection.SEC_2_ARCANE_HALLS
            else -> HellSection.SEC_1_OUTSKIRTS
        }
    }

    /** Menyetel ulang arena 5-seksi Hell berdasarkan geometri [world] dan [difficulty] aktif. */
    fun ensureArenaInitialized(world: RealmWorld, forceReset: Boolean = false) {
        currentWorld = world
        val left = RealmLayout.TILE_SIZE * 1.5f
        val right = (world.lavaStartTileX - 1) * RealmLayout.TILE_SIZE.toFloat()
        val fY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val span = right - left
        if (!forceReset &&
            abs(arenaInitializedForWidth - span) < 1f &&
            abs(initializedLastBossRightX - world.hellLastBossRightX) < 1f &&
            enemies.isNotEmpty()
        ) {
            return
        }
        arenaLeftX = left
        arenaRightX = right.coerceAtLeast(left + 1600f)
        lastBossRightX = safeCoerceIn(world.hellLastBossRightX, left + 320f, arenaRightX - 960f)
        bossSanctumRightX = safeCoerceIn(world.hellBossSanctumRightX, lastBossRightX + 320f, arenaRightX - 480f)
        thresholdRightX = safeCoerceIn(world.hellThresholdRightX, bossSanctumRightX + 160f, arenaRightX - 320f)
        arcaneHallsRightX = safeCoerceIn(world.hellArcaneHallsRightX, thresholdRightX + 240f, arenaRightX - 160f)
        floorY = fY
        arenaInitializedForWidth = span
        initializedLastBossRightX = world.hellLastBossRightX

        platforms.clear()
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
            val mid = (lastBossRightX + bossSanctumRightX) * 0.5f
            platforms.add(HellPlatformLedge(4, mid - 96f, mid + 96f, floorY - 128f))
        }
        if (platforms.none { it.sectionIndex == 5 }) {
            val mid = (arenaLeftX + lastBossRightX) * 0.5f
            platforms.add(HellPlatformLedge(5, mid - 80f, mid + 80f, floorY - 128f))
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

    /**
     * Mengganti hero aktif secara langsung (`HELL_KNIGHT`, `NIGHTBORNE`, `ARCANE_WIZARD`, `ADVENTURER`).
     * Mempertahankan rasio HP, rasio SP, Soul Energy, dan **100% buff persisten Arcane Wizard**.
     */
    fun selectHeroForm(target: HellHeroForm): Boolean {
        if (activeForm == target || heroHp <= 0f || isPaused) return false
        val hpRatio = (heroHp / activeForm.maxHp).coerceIn(0.05f, 1f)
        val spRatio = (heroSp / activeForm.maxSp).coerceIn(0f, 1f)
        activeForm = target
        heroHp = (activeForm.maxHp * hpRatio).coerceIn(1f, activeForm.maxHp)
        heroSp = (activeForm.maxSp * spRatio).coerceIn(0f, activeForm.maxSp)
        heroComboStep = 0
        heroComboWindowSec = 0f
        isChargingAttack = false
        heroChargeSec = 0f
        knightSlideSec = 0f
        advAirFinisherSec = 0f
        advCastLoopSec = 0f
        advStandSec = 0f
        advIdleCalmSec = 0f
        when (target) {
            HellHeroForm.HELL_KNIGHT -> {
                knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
                knightCombatStanceSec = 0f
            }
            HellHeroForm.ADVENTURER -> {
                advSwordDrawSec = 0.36f
                advCombatStanceSec = 4.0f
                heroAnimClip = "swrd_drw"
                heroAnimElapsedMs = 0L
            }
            HellHeroForm.ARCANE_WIZARD,
            HellHeroForm.NIGHTBORNE -> {
                heroAnimClip = "idle"
                heroAnimElapsedMs = 0L
            }
        }
        if (isBattleModeActive && morphAnimRemainingSec <= 0f) {
            heroInvulnSec = maxOf(heroInvulnSec, 0.25f)
            triggerMorphBurst(lastKnownPlayerX, lastKnownPlayerY, toBattle = true)
            spawnFloatingText(
                text = "${activeForm.metaTag} FORM!",
                x = lastKnownPlayerX,
                y = lastKnownPlayerY - 64f,
                colorArgb = activeForm.accentColorArgb,
                isCrit = true
            )
        }
        return true
    }

    /** Memutar hero aktif mengikuti siklus `HELL_KNIGHT -> NIGHTBORNE -> ARCANE_WIZARD -> ADVENTURER`. */
    fun swapHeroForm(): Boolean = selectHeroForm(activeForm.other())

    /** Mengatur wujud tempur pilihan sebelum atau saat bertarung (wrapper kompatibilitas). */
    fun selectForm(form: HellHeroForm) {
        selectHeroForm(form)
    }

    /** Memicu perpindahan wujud tempur dengan cooldown `6.0s` + Pixel Explode! */
    fun requestSwapForm(playerX: Float, playerY: Float): Boolean {
        if (!isBattleModeActive || isPaused || morphCdSec > 0f || heroHp <= 0f) return false
        lastKnownPlayerX = playerX
        lastKnownPlayerY = playerY
        val changed = selectHeroForm(activeForm.other())
        if (!changed) return false
        morphCdSec = MORPH_SWAP_COOLDOWN_SEC
        heroInvulnSec = maxOf(heroInvulnSec, 0.45f)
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
        currentSection = resolveSectionAt(playerX, playerY)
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
        heroKnockbackVx = 0f
        heroKnockbackTimeSec = 0f
        pendingHeroLaunchVy = 0f
        isChargingAttack = false
        heroChargeSec = 0f
        rpgComboCount = 0
        rpgComboDecaySec = 0f
        hitStopRemainingSec = 0f
        heroOverdriveSec = 0f
        heroBuffAegisSec = 0f
        heroBuffHasteSec = 0f
        heroDebuffBurnSec = 0f
        heroDebuffPoisonSec = 0f
        heroDebuffCurseSec = 0f
        heroDebuffSlowSec = 0f
        heroBurnTickAccumSec = 0f
        heroPoisonTickAccumSec = 0f
        clearWizardBuffs()
        knightCombatStanceSec = 0f
        knightSlideSec = 0f
        knightTurnAroundSec = 0f
        knightWasDashing = false
        advSwordDrawSec = 0f
        advSwordSheatheSec = 0f
        advIdleCalmSec = 0f
        advCombatStanceSec = 0f
        advSomersaultSec = 0f
        advStandSec = 0f
        advItemsAnimSec = 0f
        advAirFinisherSec = 0f
        advCastLoopSec = 0f
        heroPassThroughSec = 0f
        heroShieldHp = 0f
        heroShieldRemainingSec = 0f
        heroComboStep = 0
        heroComboWindowSec = 0f
        pendingHeroTeleportX = null
        pendingHeroBlinkFacing = null
        wallSparkAccumSec = 0f
        climbHintCdSec = 0f
        isPlayerWallClimbingNow = false
        clearDynamicSummonsAndResetThrone()
        triggerMorphBurst(playerX, playerY, toBattle = false)
        switchBannerRemainingSec = SWITCH_BANNER_DURATION_SEC * 0.75f
        isSwitchingToBattle = false
        clearTransientVfx()
    }

    /** Mengambil dan menghapus koordinat teleportasi satu-kali dari NightBorne Phantom Blink. */
    fun consumePendingHeroTeleportX(): Float? {
        val x = pendingHeroTeleportX
        pendingHeroTeleportX = null
        return x
    }

    /** Mengambil dan menghapus arah hadap pasca-Phantom Blink menuju punggung musuh. */
    fun consumePendingHeroBlinkFacing(): Boolean? {
        val f = pendingHeroBlinkFacing
        pendingHeroBlinkFacing = null
        return f
    }

    /**
     * Kolisi badan-ke-badan padat sehingga pemain tidak dapat berjalan menembus musuh yang hidup,
     * kecuali saat sedang Dash / Phantom Blink (`heroDashTimeSec > 0` atau `heroPassThroughSec > 0`).
     */
    fun resolvePlayerBodyCollision(body: PlayerBody, prevX: Float) {
        if (!isBattleModeActive || heroDashTimeSec > 0f || heroPassThroughSec > 0f) return
        for (i in enemies.indices) {
            val e = enemies[i]
            if (!e.isAlive ||
                e.isDisguisedChest ||
                e.aiState == HellEnemyAiState.BLINK ||
                isFlyingKind(e.kind)
            ) {
                continue
            }
            val verticalOverlap = body.posY > (e.y - e.kind.heightPx + 8f) && (body.posY - 32f) < (e.y - 4f)
            if (!verticalOverlap) continue
            val minDist = e.kind.halfWidth + 10f
            if (abs(body.posX - e.x) < minDist) {
                if (prevX <= e.x) {
                    body.posX = e.x - minDist
                    if (body.vx > 0f) body.vx = 0f
                } else {
                    body.posX = e.x + minDist
                    if (body.vx < 0f) body.vx = 0f
                }
            }
        }
    }

    /**
     * Menerapkan fisika terpental (*knockback*) pada tubuh pemain di loop fixed-step `60 Hz`:
     * meluncurkan vertikal `pendingHeroLaunchVy` sekali dan mendorong horizontal `heroKnockbackVx`.
     */
    fun applyHeroKnockbackToBody(body: PlayerBody, dt: Float) {
        if (!isBattleModeActive || isPaused) return
        if (pendingHeroLaunchVy < 0f) {
            body.vy = pendingHeroLaunchVy
            body.grounded = false
            pendingHeroLaunchVy = 0f
        }
        if (heroKnockbackTimeSec > 0f && abs(heroKnockbackVx) > 0.5f) {
            val candX = safeCoerceIn(body.posX + heroKnockbackVx * dt, RealmLayout.TILE_SIZE * 1.5f, arenaRightX + 48f)
            val tileMap = currentWorld?.tileMap
            val tx = (candX / RealmLayout.TILE_SIZE).toInt().coerceIn(0, (tileMap?.width ?: 1) - 1)
            val midTy = ((body.posY - 16f) / RealmLayout.TILE_SIZE).toInt().coerceIn(0, (tileMap?.height ?: 1) - 1)
            if (tileMap != null && tileMap.isSolid(tx, midTy)) {
                heroKnockbackVx = 0f
            } else {
                body.vx = heroKnockbackVx
                body.posX = candX
            }
        }
    }

    /** Menerapkan gaya terpental fisik ke musuh (Boss memiliki ketahanan `0.35x` agar tetap di arena). */
    fun applyEnemyKnockback(
        enemy: HellEnemyEntity,
        fromX: Float,
        forceX: Float,
        launchUpVy: Float
    ) {
        if (!enemy.isAlive || enemy.isDisguisedChest) return
        val mult = if (isBossKind(enemy.kind)) 0.35f else 1.0f
        val dir = if (enemy.x >= fromX) 1f else -1f
        enemy.knockbackVx = dir * forceX * mult
        enemy.knockbackTimeSec = if (isBossKind(enemy.kind)) 0.16f else 0.24f
        if (launchUpVy < 0f && !isFlyingKind(enemy.kind)) {
            enemy.vy = minOf(enemy.vy, launchUpVy * mult)
        }
    }

    /** Mengaktifkan hit-stop singkat tanpa memendekkan freeze yang sudah aktif. */
    private fun triggerHitStop(durationSec: Float) {
        if (durationSec <= 0f) return
        hitStopRemainingSec = max(hitStopRemainingSec, durationSec.coerceAtMost(0.12f))
    }

    /**
     * Mengaktifkan **SOUL OVERDRIVE** ketika `heroEnergy >= 100f`:
     * membersihkan seluruh debuff Hero, memulihkan `+35 SP` & `+15% HP`, melepaskan gelombang kejut radial,
     * serta memberikan `+30% ATK`, `+20% CRIT`, dan `+18% Speed` selama `10.0s`.
     */
    fun triggerEnergyOverdrive(playerX: Float, playerY: Float, facingRight: Boolean): HellActionFeedback {
        if (!isBattleModeActive || isPaused || heroHp <= 0f || heroEnergy < HERO_ENERGY_MAX - 0.01f) {
            return HellActionFeedback()
        }
        heroOverdriveSec = OVERDRIVE_DURATION_SEC
        heroEnergy = HERO_ENERGY_MAX
        heroDebuffBurnSec = 0f
        heroDebuffPoisonSec = 0f
        heroDebuffCurseSec = 0f
        heroDebuffSlowSec = 0f
        heroBurnTickAccumSec = 0f
        heroPoisonTickAccumSec = 0f
        heroSp = (heroSp + 35f).coerceAtMost(activeForm.maxSp)
        heroHp = (heroHp + activeForm.maxHp * 0.15f).coerceAtMost(activeForm.maxHp)
        heroInvulnSec = maxOf(heroInvulnSec, 0.45f)
        val dir = if (facingRight) 1f else -1f
        val res = applyPlayerDamageCircle(
            cx = playerX,
            cy = playerY - 28f,
            radius = 180f,
            baseDmg = 1.5f * activeForm.basicAtkDamage,
            forceCrit = false,
            applyBurn = false,
            applyArmorShredSec = 0f,
            stunSec = 0.45f,
            knockbackDir = dir,
            knockbackForceX = 320f,
            knockbackLaunchUpVy = -180f,
            attackerX = playerX
        )
        spawnVfx("status_overdrive_surge", playerX, playerY - 32f, 1.85f, facingRight, 0.85f, friendly = true)
        spawnFloatingText("SOUL OVERDRIVE!", playerX, playerY - 76f, 0xFFFFD644L, isCrit = true)
        triggerHitStop(0.060f)
        tickEnergySurge = true
        tickBuffApplied = true
        return HellActionFeedback(
            triggered = true,
            cameraTrauma = 0.34f,
            landedCrit = res.anyCrit
        )
    }

    private fun addHeroEnergy(amount: Float, textX: Float, textY: Float) {
        if (heroOverdriveSec > 0f || amount <= 0f) return
        val prevFull = isEnergyFull
        heroEnergy = (heroEnergy + amount).coerceAtMost(HERO_ENERGY_MAX)
        spawnFloatingText("+${amount.roundToInt()} SOUL", textX, textY, 0xFF7CE8FFL)
        if (!prevFull && isEnergyFull) {
            tickEnergySurge = true
            spawnFloatingText("SOUL FULL!", textX, textY - 18f, 0xFFFFD644L, isCrit = true)
        }
    }

    private fun clearWizardBuffs() {
        wizAegisBuffSec = 0f
        wizRegenBuffSec = 0f
        wizManaWardSec = 0f
        wizSovereignBlessSec = 0f
        wizHotTickAccumSec = 0f
    }

    private fun effectiveBasicAtkCooldown(): Float =
        if (wizAegisBuffSec > 0f) activeForm.basicAtkCooldownSec / 1.20f else activeForm.basicAtkCooldownSec

    private fun cleanseHeroDebuffs() {
        heroDebuffBurnSec = 0f
        heroDebuffPoisonSec = 0f
        heroDebuffCurseSec = 0f
        heroDebuffSlowSec = 0f
        heroBurnTickAccumSec = 0f
        heroPoisonTickAccumSec = 0f
    }

    /**
     * Menangani tombol `ATK` tahan-lepas:
     * - Menahan `< 0.45s` -> serangan dasar normal,
     * - Menahan `>= 0.45s` -> **HOLY BREAKER** (Knight) atau **ECLIPSE PIERCE** (NightBorne).
     */
    fun setAttackHeld(held: Boolean, playerX: Float, playerY: Float, facingRight: Boolean): HellActionFeedback {
        if (held) {
            if (!isBattleModeActive || isPaused || heroHp <= 0f) {
                isChargingAttack = false
                heroChargeSec = 0f
                return HellActionFeedback()
            }
            if (!isChargingAttack) {
                isChargingAttack = true
                heroChargeSec = 0f
                if (activeForm == HellHeroForm.HELL_KNIGHT) {
                    knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
                }
            }
            return HellActionFeedback()
        }
        if (!isChargingAttack) return HellActionFeedback()
        val heldSec = heroChargeSec
        isChargingAttack = false
        heroChargeSec = 0f
        if (!isBattleModeActive || isPaused || heroHp <= 0f) return HellActionFeedback()
        if (heldSec < CHARGE_THRESHOLD_SEC) {
            if (activeForm == HellHeroForm.ADVENTURER && heldSec >= 0.12f) {
                advStandSec = 0.20f
            }
            return triggerBasicAttack(playerX, playerY, facingRight)
        }

        val chargeNorm = ((heldSec - CHARGE_THRESHOLD_SEC) / (CHARGE_MAX_SEC - CHARGE_THRESHOLD_SEC)).coerceIn(0f, 1f)
        basicAtkCdSec = effectiveBasicAtkCooldown()
        heroAnimElapsedMs = 0L
        val dir = if (facingRight) 1f else -1f

        return when (activeForm) {
            HellHeroForm.HELL_KNIGHT -> {
                knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
                knightCombatStanceSec = 3.5f
                heroActionLockSec = 0.36f
                heroSuperArmorSec = maxOf(heroSuperArmorSec, 0.45f)
                heroAnimClip = "crouch_attack"
                heroComboStep = 0
                heroComboWindowSec = 0f
                val hitX = playerX + dir * 78f
                val hitY = playerY - 30f
                spawnVfx("knt_crouch_slam", playerX + dir * 56f, playerY - 20f, 1.55f, facingRight, 0.52f, friendly = true)
                spawnVfx("knt_combo_finisher", hitX, hitY, 1.50f, facingRight, 0.50f, friendly = true)
                spawnVfx("slash_arc_gold", hitX, hitY, 1.35f, facingRight, 0.44f, friendly = true)
                spawnVfx("warrior_vfx_5", playerX + dir * 48f, hitY, 1.35f, facingRight, 0.46f, friendly = true)
                spawnVfx(
                    stripId = "holy_vfx_01_beam",
                    x = playerX + dir * 36f,
                    y = hitY,
                    scale = 2.05f,
                    facingRight = facingRight,
                    durationSec = 0.55f,
                    friendly = true,
                    vx = dir * 280f
                )
                val dmg = activeForm.basicAtkDamage * (2.4f + 0.8f * chargeNorm)
                val hitRes = applyPlayerDamageCircle(
                    cx = hitX,
                    cy = hitY,
                    radius = 78f,
                    baseDmg = dmg,
                    forceCrit = heroGuaranteedCrit,
                    applyBurn = true,
                    applyArmorShredSec = 5.0f,
                    stunSec = 1.1f,
                    knockbackDir = dir,
                    knockbackForceX = 460f,
                    knockbackLaunchUpVy = -240f,
                    attackerX = playerX
                )
                if (hitRes.hitCount > 0) {
                    heroGuaranteedCrit = false
                    heroSp = (heroSp + 10f).coerceAtMost(activeForm.maxSp)
                    addHeroEnergy(3f, playerX, playerY - 78f)
                }
                triggerHitStop(0.065f)
                spawnFloatingText("HOLY BREAKER!", hitX, hitY - 48f, 0xFFFFE066L, isCrit = true)
                HellActionFeedback(
                    triggered = true,
                    cameraTrauma = 0.36f,
                    landedCrit = hitRes.anyCrit,
                    wasChargedAttack = true
                )
            }

            HellHeroForm.NIGHTBORNE -> {
                heroActionLockSec = 0.34f
                heroAnimClip = "attack"
                heroComboStep = 0
                heroComboWindowSec = 0f
                heroInvulnSec = maxOf(heroInvulnSec, 0.35f)
                heroPassThroughSec = maxOf(heroPassThroughSec, 0.35f)
                val lungeX = safeCoerceIn(playerX + dir * 115f, arenaLeftX + 16f, arenaRightX - 16f)
                pendingHeroTeleportX = lungeX
                pendingHeroBlinkFacing = facingRight
                spawnVfx("hell_shadow_step", playerX + dir * 22f, playerY - 28f, 1.45f, facingRight, 0.38f, friendly = true)
                spawnVfx("slash_arc_violet", lungeX, playerY - 30f, 1.38f, facingRight, 0.44f, friendly = true)
                spawnVfx("slash_crescent_violet", lungeX, playerY - 30f, 1.45f, facingRight, 0.46f, friendly = true)
                spawnVfx("dark_vfx_01_impact", lungeX, playerY - 30f, 2.0f, facingRight, 0.48f, friendly = true)

                val minPathX = minOf(playerX, lungeX) - 24f
                val maxPathX = maxOf(playerX, lungeX) + 46f
                val dmg = activeForm.basicAtkDamage * (2.5f + 0.9f * chargeNorm)
                var hitCount = 0
                var anyCrit = false
                for (i in enemies.indices) {
                    val e = enemies[i]
                    if (!e.isAlive) continue
                    val ey = e.y - e.kind.heightPx * 0.5f
                    if (e.x + e.kind.halfWidth >= minPathX &&
                        e.x - e.kind.halfWidth <= maxPathX &&
                        abs(ey - (playerY - 30f)) <= 64f + e.kind.heightPx * 0.5f
                    ) {
                        hitCount++
                        val single = applySingleEnemyHit(
                            e = e,
                            baseDmg = dmg,
                            forceCrit = true,
                            applyBurn = false,
                            applyArmorShredSec = 4.5f,
                            stunSec = 0f,
                            knockbackDir = dir,
                            applyPoisonSec = 5.0f,
                            knockbackForceX = 360f,
                            knockbackLaunchUpVy = -210f,
                            attackerX = playerX,
                            backstabAttackerX = playerX
                        )
                        if (single.crit) anyCrit = true
                    }
                }
                if (hitCount > 0) {
                    heroGuaranteedCrit = false
                    heroSp = (heroSp + 10f).coerceAtMost(activeForm.maxSp)
                    addHeroEnergy(3f, lungeX, playerY - 82f)
                }
                triggerHitStop(0.065f)
                spawnFloatingText("ECLIPSE PIERCE!", lungeX, playerY - 68f, 0xFFD08AFFL, isCrit = true)
                HellActionFeedback(
                    triggered = true,
                    cameraTrauma = 0.38f,
                    landedCrit = anyCrit,
                    wasChargedAttack = true
                )
            }

            HellHeroForm.ARCANE_WIZARD -> {
                heroActionLockSec = 0.42f
                heroAnimClip = "attack2"
                heroComboStep = 0
                heroComboWindowSec = 0f
                val heal = activeForm.maxHp * 0.12f
                heroHp = (heroHp + heal).coerceAtMost(activeForm.maxHp)
                if (wizAegisBuffSec > 0f) wizAegisBuffSec += 5.0f
                if (wizRegenBuffSec > 0f) wizRegenBuffSec += 5.0f
                if (wizManaWardSec > 0f) wizManaWardSec += 5.0f
                if (wizSovereignBlessSec > 0f) wizSovereignBlessSec += 5.0f
                tickBuffApplied = true
                spawnVfx("wiz_cleanse_wave", playerX, playerY - 26f, 1.45f, facingRight, 0.78f, friendly = true)
                spawnVfx("wiz_astral_heal", playerX, playerY - 30f, 1.35f, facingRight, 0.85f, friendly = true)
                val waveRes = applyPlayerDamageCircle(
                    cx = playerX,
                    cy = playerY - 28f,
                    radius = 128f,
                    baseDmg = activeForm.basicAtkDamage * 1.15f,
                    forceCrit = false,
                    applyBurn = false,
                    applyArmorShredSec = 0f,
                    stunSec = 0.35f,
                    knockbackDir = dir,
                    knockbackForceX = 320f,
                    knockbackLaunchUpVy = -140f,
                    attackerX = playerX
                )
                spawnFloatingText(
                    "ASTRAL INFUSION +${heal.roundToInt()} HP!",
                    playerX,
                    playerY - 74f,
                    0xFF68E8FFL,
                    isCrit = true
                )
                HellActionFeedback(
                    triggered = true,
                    cameraTrauma = 0.18f,
                    landedCrit = waveRes.anyCrit,
                    wasChargedAttack = true
                )
            }

            HellHeroForm.ADVENTURER -> {
                advCombatStanceSec = 4.0f
                heroActionLockSec = 0.32f
                heroAnimClip = "attack3"
                heroComboStep = 0
                heroComboWindowSec = 0f
                val lungeX = safeCoerceIn(playerX + dir * 72f, arenaLeftX + 16f, arenaRightX - 16f)
                pendingHeroTeleportX = lungeX
                pendingHeroBlinkFacing = facingRight
                spawnVfx("adv_quickdraw", playerX + dir * 40f, playerY - 28f, 1.50f, facingRight, 0.50f, friendly = true)
                spawnVfx("slash_wave_emerald", lungeX, playerY - 28f, 1.35f, facingRight, 0.45f, friendly = true)
                val hitRes = applyPlayerDamageCircle(
                    cx = lungeX + dir * 24f,
                    cy = playerY - 28f,
                    radius = 84f,
                    baseDmg = activeForm.basicAtkDamage * (2.2f + 0.7f * chargeNorm),
                    forceCrit = heroGuaranteedCrit,
                    applyBurn = false,
                    applyArmorShredSec = 4.5f,
                    stunSec = 0.4f,
                    knockbackDir = dir,
                    knockbackForceX = 340f,
                    knockbackLaunchUpVy = -180f,
                    attackerX = playerX
                )
                if (hitRes.hitCount > 0) {
                    heroGuaranteedCrit = false
                    heroSp = (heroSp + 10f).coerceAtMost(activeForm.maxSp)
                    addHeroEnergy(3f, lungeX, playerY - 78f)
                }
                triggerHitStop(0.058f)
                spawnFloatingText("WIND BREAKER!", lungeX, playerY - 68f, 0xFF5CE68AL, isCrit = true)
                HellActionFeedback(
                    triggered = true,
                    cameraTrauma = 0.32f,
                    landedCrit = hitRes.anyCrit,
                    wasChargedAttack = true
                )
            }
        }
    }

    /** Menjalankan serangan dasar (`ATK`) sesuai meta keempat hero (`HELL_KNIGHT`, `NIGHTBORNE`, `ARCANE_WIZARD`, `ADVENTURER`). */
    fun triggerBasicAttack(playerX: Float, playerY: Float, facingRight: Boolean): HellActionFeedback {
        if (!isBattleModeActive || isPaused || basicAtkCdSec > 0f || heroHp <= 0f) return HellActionFeedback()
        basicAtkCdSec = effectiveBasicAtkCooldown()
        heroActionLockSec = 0.24f
        heroAnimElapsedMs = 0L
        val dir = if (facingRight) 1f else -1f
        val isMoving = abs(lastKnownPlayerVx) > 12f

        return when (activeForm) {
            HellHeroForm.HELL_KNIGHT -> {
                knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
                knightCombatStanceSec = 3.5f
                heroComboStep = if (heroComboWindowSec > 0f) (heroComboStep % 3) + 1 else 1
                heroComboWindowSec = 1.1f
                val isHolySlam = heroComboStep == 3
                heroAnimClip = when (heroComboStep) {
                    1 -> if (isMoving) "attack" else "attack_nomove"
                    2 -> if (isMoving) "attack2" else "attack2_nomove"
                    else -> if (isMoving) "attack_combo_2hit" else "attack_combo_nomove"
                }
                val hitX = playerX + dir * (if (isHolySlam) 60f else 54f)
                val hitY = playerY - 30f
                val slashStrip = when (heroComboStep) {
                    1 -> "slash_arc_gold"
                    2 -> "slash_wave_gold"
                    else -> "slash_crescent_gold"
                }
                val warriorStrip = when (heroComboStep) {
                    1 -> "warrior_vfx_1"
                    2 -> "warrior_vfx_2"
                    else -> "warrior_vfx_3"
                }
                spawnVfx(slashStrip, hitX, hitY, if (isHolySlam) 1.35f else 1.12f, facingRight, 0.36f, friendly = true)
                spawnVfx(warriorStrip, hitX, hitY, if (isHolySlam) 1.28f else 1.05f, facingRight, 0.38f, friendly = true)
                if (isHolySlam) {
                    spawnVfx("knt_combo_finisher", hitX, hitY, 1.40f, facingRight, 0.44f, friendly = true)
                }
                val hitRes = applyPlayerDamageCircle(
                    cx = hitX,
                    cy = hitY,
                    radius = if (isHolySlam) 80f else 68f,
                    baseDmg = activeForm.basicAtkDamage * (if (isHolySlam) 1.45f else 1.0f),
                    forceCrit = heroGuaranteedCrit,
                    applyBurn = isHolySlam,
                    applyArmorShredSec = 0f,
                    stunSec = if (isHolySlam) 0.45f else 0f,
                    knockbackDir = dir,
                    knockbackForceX = if (isHolySlam) 280f else 95f,
                    knockbackLaunchUpVy = if (isHolySlam) -155f else 0f,
                    attackerX = playerX
                )
                if (isHolySlam && hitRes.hitCount > 0) {
                    spawnFloatingText("HOLY SLAM!", hitX, hitY - 40f, 0xFFFFD64AL, isCrit = true)
                }
                if (hitRes.hitCount > 0) {
                    heroGuaranteedCrit = false
                    heroSp = (heroSp + 4.5f * hitRes.hitCount.coerceAtMost(2)).coerceAtMost(activeForm.maxSp)
                    val trauma = when {
                        isHolySlam -> 0.24f
                        hitRes.anyCrit -> 0.16f
                        else -> 0.09f
                    }
                    HellActionFeedback(triggered = true, cameraTrauma = trauma, landedCrit = hitRes.anyCrit)
                } else {
                    HellActionFeedback(triggered = true, cameraTrauma = if (isHolySlam) 0.07f else 0.03f, landedCrit = false)
                }
            }

            HellHeroForm.NIGHTBORNE -> {
                heroComboStep = 0
                heroComboWindowSec = 0f
                heroAnimClip = "attack"
                val hitX = playerX + dir * 48f
                val hitY = playerY - 30f
                spawnVfx("slash_arc_violet", hitX, hitY, 1.18f, facingRight, 0.34f, friendly = true)
                spawnVfx("hell_x_slash", hitX, hitY, 1.24f, facingRight, 0.34f, friendly = true)
                val hitRes = applyPlayerDamageCircle(
                    cx = hitX,
                    cy = hitY,
                    radius = 64f,
                    baseDmg = activeForm.basicAtkDamage,
                    forceCrit = heroGuaranteedCrit,
                    applyBurn = false,
                    applyArmorShredSec = 0f,
                    stunSec = 0f,
                    knockbackDir = dir,
                    knockbackForceX = 95f,
                    knockbackLaunchUpVy = 0f,
                    attackerX = playerX,
                    backstabAttackerX = playerX
                )
                if (hitRes.hitCount > 0) {
                    if (hitRes.anyCrit || hitRes.anyBackstab) {
                        spawnVfx("slash_crescent_violet", hitX, hitY, 1.32f, facingRight, 0.42f, friendly = true)
                        spawnVfx("dark_vfx_01_impact", hitX, hitY, 1.5f, facingRight, 0.44f, friendly = true)
                    }
                    heroGuaranteedCrit = false
                    heroSp = (heroSp + 4.5f * hitRes.hitCount.coerceAtMost(2)).coerceAtMost(activeForm.maxSp)
                    val trauma = when {
                        hitRes.anyCrit -> 0.18f
                        hitRes.anyBackstab -> 0.14f
                        else -> 0.09f
                    }
                    HellActionFeedback(triggered = true, cameraTrauma = trauma, landedCrit = hitRes.anyCrit)
                } else {
                    HellActionFeedback(triggered = true, cameraTrauma = 0.03f, landedCrit = false)
                }
            }

            HellHeroForm.ARCANE_WIZARD -> {
                heroComboStep = 0
                heroComboWindowSec = 0f
                heroAnimClip = "attack1"
                val muzzleX = safeCoerceIn(playerX + dir * 26f, arenaLeftX + 16f, arenaRightX - 16f)
                val muzzleY = playerY - 30f
                spawnVfx("wiz_arcane_cast", muzzleX, muzzleY, 1.12f, facingRight, 0.44f, friendly = true)
                spawnVfx(
                    stripId = "wiz_arcane_bolt",
                    x = muzzleX,
                    y = muzzleY,
                    scale = 1.05f,
                    facingRight = facingRight,
                    durationSec = 1.05f,
                    friendly = true,
                    vx = dir * 320f,
                    damage = activeForm.basicAtkDamage,
                    hitRadius = 26f,
                    spRestoreOnHit = 4f
                )
                heroGuaranteedCrit = false
                HellActionFeedback(triggered = true, cameraTrauma = 0.05f, landedCrit = false)
            }

            HellHeroForm.ADVENTURER -> {
                advCombatStanceSec = 4.0f
                advIdleCalmSec = 0f
                heroComboStep = if (heroComboWindowSec > 0f) (heroComboStep % 3) + 1 else 1
                heroComboWindowSec = 1.05f
                val isAir = !lastKnownPlayerGrounded
                val isFinisher = heroComboStep == 3
                val hitX = playerX + dir * (if (isFinisher) 56f else 48f)
                val hitY = playerY - 28f
                if (isAir) {
                    when (heroComboStep) {
                        1 -> {
                            heroAnimClip = "air_attack1"
                            spawnVfx("slash_crescent_ice", hitX, hitY, 1.15f, facingRight, 0.34f, friendly = true)
                        }
                        2 -> {
                            heroAnimClip = "air_attack2"
                            spawnVfx("slash_arc_cyan", hitX, hitY, 1.18f, facingRight, 0.36f, friendly = true)
                        }
                        else -> {
                            advAirFinisherSec = 0.42f
                            heroActionLockSec = 0.40f
                            heroAnimClip = "air_attack3_rdy"
                            spawnVfx("slash_crescent_gold", hitX, hitY, 1.32f, facingRight, 0.42f, friendly = true)
                        }
                    }
                } else {
                    heroAnimClip = when (heroComboStep) {
                        1 -> "attack1"
                        2 -> "attack2"
                        else -> "attack3"
                    }
                    val strip = when (heroComboStep) {
                        1 -> "slash_arc_emerald"
                        2 -> "slash_wave_emerald"
                        else -> "slash_crescent_emerald"
                    }
                    spawnVfx(strip, hitX, hitY, if (isFinisher) 1.30f else 1.12f, facingRight, 0.36f, friendly = true)
                }
                val hitRes = applyPlayerDamageCircle(
                    cx = hitX,
                    cy = hitY,
                    radius = if (isFinisher) 74f else 62f,
                    baseDmg = activeForm.basicAtkDamage * (if (isFinisher) 1.40f else 1.0f),
                    forceCrit = heroGuaranteedCrit,
                    applyBurn = false,
                    applyArmorShredSec = if (isFinisher) 2.5f else 0f,
                    stunSec = if (isFinisher) 0.25f else 0f,
                    knockbackDir = dir,
                    knockbackForceX = if (isFinisher) 230f else 90f,
                    knockbackLaunchUpVy = if (isFinisher) -135f else 0f,
                    attackerX = playerX
                )
                if (hitRes.hitCount > 0) {
                    heroGuaranteedCrit = false
                    heroSp = (heroSp + 4f * hitRes.hitCount.coerceAtMost(2)).coerceAtMost(activeForm.maxSp)
                    val trauma = when {
                        isFinisher -> 0.19f
                        hitRes.anyCrit -> 0.14f
                        else -> 0.07f
                    }
                    HellActionFeedback(triggered = true, cameraTrauma = trauma, landedCrit = hitRes.anyCrit)
                } else {
                    HellActionFeedback(triggered = true, cameraTrauma = 0.03f, landedCrit = false)
                }
            }
        }
    }

    /** Menjalankan `DASH` (`Phantom Blink` behind-enemy NightBorne vs `Aegis Shield Bash` Knight) + Perfect Dodge! */
    fun triggerDash(playerX: Float, playerY: Float, facingRight: Boolean): HellActionFeedback {
        if (!isBattleModeActive || isPaused || dashCdSec > 0f || heroHp <= 0f) return HellActionFeedback()
        var isPerfectDodge = false
        for (i in enemies.indices) {
            val e = enemies[i]
            if (e.isAlive &&
                (e.aiState == HellEnemyAiState.ATTACK || e.aiState == HellEnemyAiState.TELEGRAPH) &&
                hypot(e.x - playerX, e.y - playerY) <= 120f
            ) {
                isPerfectDodge = true
                break
            }
        }
        if (!isPerfectDodge) {
            for (i in activeVfx.indices) {
                val v = activeVfx[i]
                if (v.active && !v.friendly && (v.damage > 0f || v.spawnsOnExpireDamage > 0f)) {
                    if (hypot(v.x - playerX, v.y - (playerY - 24f)) <= 95f) {
                        isPerfectDodge = true
                        break
                    }
                }
            }
        }

        dashCdSec = activeForm.dashCooldownSec
        val dir = if (facingRight) 1f else -1f
        heroAnimElapsedMs = 0L

        val feedback = when (activeForm) {
            HellHeroForm.NIGHTBORNE -> {
                heroGuaranteedCrit = true
                heroInvulnSec = maxOf(heroInvulnSec, 0.45f)
                heroPassThroughSec = maxOf(heroPassThroughSec, 0.35f)
                spawnVfx(
                    stripId = "hell_shadow_step",
                    x = playerX,
                    y = playerY - 28f,
                    scale = 1.35f,
                    facingRight = facingRight,
                    durationSec = 0.42f,
                    friendly = true,
                    damage = 52f,
                    hitRadius = 56f,
                    delayBeforeHitSec = 0.14f,
                    applyArmorShred = true
                )
                val blinkTarget = findPhantomBlinkTarget(playerX, playerY, facingRight)
                if (blinkTarget != null) {
                    val behindX = safeCoerceIn(
                        if (blinkTarget.facingRight) blinkTarget.x - 38f else blinkTarget.x + 38f,
                        arenaLeftX + 16f,
                        arenaRightX - 16f
                    )
                    pendingHeroTeleportX = behindX
                    pendingHeroBlinkFacing = blinkTarget.facingRight
                    heroDashTimeSec = 0f
                    heroDashVelocityX = 0f
                    spawnVfx("hell_teleport_in", behindX, playerY - 30f, 1.35f, blinkTarget.facingRight, 0.40f, friendly = true)
                    spawnFloatingText("PHANTOM BLINK!", behindX, playerY - 64f, 0xFFE0B4FFL, isCrit = true)
                } else {
                    heroDashTimeSec = 0.18f
                    heroDashVelocityX = dir * 560f
                    if (!isPerfectDodge) {
                        spawnFloatingText("CRIT READY!", playerX, playerY - 62f, 0xFFE0B4FFL)
                    }
                }
                HellActionFeedback(triggered = true, cameraTrauma = 0.10f, landedCrit = false)
            }

            HellHeroForm.HELL_KNIGHT -> {
                knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
                knightCombatStanceSec = 3.5f
                heroDashTimeSec = 0.22f
                heroDashVelocityX = dir * 430f
                heroInvulnSec = maxOf(heroInvulnSec, 0.28f)
                heroSuperArmorSec = maxOf(heroSuperArmorSec, 0.55f)
                heroPassThroughSec = maxOf(heroPassThroughSec, 0.25f)
                val useRoll = knightDashUseRoll
                knightDashUseRoll = !knightDashUseRoll
                knightWasDashing = true
                heroAnimClip = if (useRoll) "roll" else "dash"
                if (useRoll) {
                    spawnVfx("knt_roll_whoosh", playerX + dir * 18f, playerY - 22f, 1.35f, facingRight, 0.44f, friendly = true)
                } else {
                    spawnVfx("knt_dash_trail", playerX + dir * 18f, playerY - 24f, 1.40f, facingRight, 0.46f, friendly = true)
                    spawnVfx("warrior_vfx_4", playerX + dir * 24f, playerY - 26f, 1.15f, facingRight, 0.38f, friendly = true)
                }
                val res = applyPlayerDamageCircle(
                    cx = playerX + dir * 42f,
                    cy = playerY - 28f,
                    radius = 60f,
                    baseDmg = 68f,
                    forceCrit = false,
                    applyBurn = true,
                    applyArmorShredSec = 0f,
                    stunSec = 0.75f,
                    knockbackDir = dir,
                    knockbackForceX = 320f,
                    knockbackLaunchUpVy = -175f,
                    attackerX = playerX
                )
                if (res.hitCount > 0) {
                    spawnFloatingText("SHIELD BASH!", playerX + dir * 42f, playerY - 62f, 0xFFFFB454L)
                }
                HellActionFeedback(triggered = true, cameraTrauma = 0.14f, landedCrit = res.anyCrit)
            }

            HellHeroForm.ARCANE_WIZARD -> {
                heroDashTimeSec = 0.19f
                heroDashVelocityX = dir * 460f
                heroInvulnSec = maxOf(heroInvulnSec, 0.36f)
                heroPassThroughSec = maxOf(heroPassThroughSec, 0.30f)
                heroAnimClip = "run"
                wizManaWardSec = 3.5f
                tickBuffApplied = true
                spawnVfx("wiz_mana_ward", playerX, playerY - 28f, 1.35f, facingRight, 0.72f, friendly = true)
                spawnFloatingText("PHASE WARD 3.5s!", playerX, playerY - 66f, 0xFF68E8FFL, isCrit = true)
                HellActionFeedback(triggered = true, cameraTrauma = 0.08f, landedCrit = false)
            }

            HellHeroForm.ADVENTURER -> {
                advCombatStanceSec = 4.0f
                heroDashTimeSec = 0.22f
                heroDashVelocityX = dir * 540f
                heroInvulnSec = maxOf(heroInvulnSec, 0.34f)
                heroPassThroughSec = maxOf(heroPassThroughSec, 0.32f)
                heroAnimClip = "slide"
                spawnVfx("knt_dash_trail", playerX + dir * 16f, playerY - 20f, 1.35f, facingRight, 0.42f, friendly = true)
                spawnVfx("adv_wind_vault", playerX + dir * 14f, playerY - 24f, 1.15f, facingRight, 0.42f, friendly = true)
                HellActionFeedback(triggered = true, cameraTrauma = 0.09f, landedCrit = false)
            }
        }

        if (isPerfectDodge) {
            heroSp = (heroSp + 16f).coerceAtMost(activeForm.maxSp)
            heroInvulnSec = maxOf(heroInvulnSec, 0.55f)
            heroGuaranteedCrit = true
            heroBuffHasteSec = maxOf(heroBuffHasteSec, 5.0f)
            tickBuffApplied = true
            spawnVfx("status_buff_aura", playerX, playerY - 28f, 1.35f, facingRight, 0.65f, friendly = true)
            triggerHitStop(0.045f)
            spawnFloatingText("PERFECT DODGE! +16 SP", playerX, playerY - 82f, 0xFF7CE8FFL, isCrit = true)
            return feedback.copy(
                cameraTrauma = maxOf(feedback.cameraTrauma, 0.22f),
                wasPerfectDodge = true
            )
        }
        return feedback
    }

    /** Menjalankan Skill utama (`LANCE` piercing beam Knight vs `VOLLEY` triple Armor Shred bolts NightBorne). */
    fun triggerSkill(playerX: Float, playerY: Float, facingRight: Boolean): HellActionFeedback {
        if (!isBattleModeActive || isPaused || skillCdSec > 0f || heroHp <= 0f) return HellActionFeedback()
        if (heroSp < activeForm.skillSpCost) {
            spawnFloatingText("SP KURANG!", playerX, playerY - 60f, 0xFF84C6FFL)
            return HellActionFeedback()
        }
        heroSp = (heroSp - activeForm.skillSpCost).coerceAtLeast(0f)
        skillCdSec = activeForm.skillCooldownSec
        heroActionLockSec = 0.30f
        heroAnimElapsedMs = 0L
        val dir = if (facingRight) 1f else -1f

        return when (activeForm) {
            HellHeroForm.NIGHTBORNE -> {
                heroAnimClip = "attack"
                val muzzleX = safeCoerceIn(playerX + dir * 24f, arenaLeftX + 16f, arenaRightX - 16f)
                val muzzleY = playerY - 28f
                spawnVfx("hell_void_implosion", muzzleX, muzzleY, 1.15f, facingRight, 0.34f, friendly = true)
                spawnVfx("slash_wave_violet", muzzleX + dir * 18f, muzzleY, 1.25f, facingRight, 0.42f, friendly = true)
                for (vyOffset in floatArrayOf(-45f, 0f, 45f)) {
                    spawnVfx(
                        stripId = "dark_vfx_01_bolt",
                        x = muzzleX,
                        y = muzzleY,
                        scale = 1.45f,
                        facingRight = facingRight,
                        durationSec = 1.05f,
                        friendly = true,
                        vx = dir * 330f,
                        vy = vyOffset,
                        damage = 84f,
                        hitRadius = 26f,
                        applyArmorShred = true,
                        spawnsOnExpireStripId = "dark_vfx_01_impact",
                        spawnsOnExpireDamage = 0f
                    )
                }
                HellActionFeedback(triggered = true, cameraTrauma = 0.16f, landedCrit = false)
            }

            HellHeroForm.HELL_KNIGHT -> {
                knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
                knightCombatStanceSec = 3.5f
                heroAnimClip = "attack_combo_2hit"
                heroSuperArmorSec = maxOf(heroSuperArmorSec, 0.55f)
                val launchX = safeCoerceIn(playerX + dir * 24f, arenaLeftX + 16f, arenaRightX - 16f)
                val launchY = playerY - 28f
                spawnVfx("slash_wave_gold", launchX + dir * 14f, launchY, 1.32f, facingRight, 0.42f, friendly = true)
                spawnVfx("holy_vfx_01_impact", launchX, launchY, 1.40f, facingRight, 0.34f, friendly = true)
                spawnVfx(
                    stripId = "holy_vfx_01_beam",
                    x = launchX,
                    y = launchY,
                    scale = 2.15f,
                    facingRight = facingRight,
                    durationSec = 0.95f,
                    friendly = true,
                    vx = dir * 360f,
                    vy = 0f,
                    damage = 210f,
                    hitRadius = 38f,
                    isPiercing = true,
                    applyBurn = true
                )
                HellActionFeedback(triggered = true, cameraTrauma = 0.18f, landedCrit = false)
            }

            HellHeroForm.ARCANE_WIZARD -> {
                heroAnimClip = "attack2"
                wizAegisBuffSec = 22.0f
                tickBuffApplied = true
                spawnVfx("wiz_aegis_aura", playerX, playerY - 30f, 1.65f, facingRight, 1.10f, friendly = true)
                spawnFloatingText("AEGIS +30% ATK · 22s!", playerX, playerY - 72f, 0xFF68E8FFL, isCrit = true)
                HellActionFeedback(triggered = true, cameraTrauma = 0.14f, landedCrit = false)
            }

            HellHeroForm.ADVENTURER -> {
                advCombatStanceSec = 4.0f
                heroAnimClip = "attack3"
                val lungeX = safeCoerceIn(playerX + dir * 88f, arenaLeftX + 16f, arenaRightX - 16f)
                pendingHeroTeleportX = lungeX
                pendingHeroBlinkFacing = facingRight
                spawnVfx("adv_quickdraw", playerX + dir * 32f, playerY - 28f, 1.48f, facingRight, 0.56f, friendly = true)
                spawnVfx(
                    stripId = "slash_wave_cyan",
                    x = playerX + dir * 24f,
                    y = playerY - 28f,
                    scale = 1.42f,
                    facingRight = facingRight,
                    durationSec = 0.72f,
                    friendly = true,
                    vx = dir * 310f,
                    damage = 148f,
                    hitRadius = 40f,
                    isPiercing = true,
                    applyArmorShred = true
                )
                val res = applyPlayerDamageCircle(
                    cx = lungeX,
                    cy = playerY - 28f,
                    radius = 78f,
                    baseDmg = 104f,
                    forceCrit = heroGuaranteedCrit,
                    applyBurn = false,
                    applyArmorShredSec = 3.5f,
                    stunSec = 0.30f,
                    knockbackDir = dir,
                    knockbackForceX = 210f,
                    attackerX = playerX
                )
                if (res.hitCount > 0) heroGuaranteedCrit = false
                spawnFloatingText("TEMPEST!", lungeX, playerY - 68f, 0xFF5CE68AL, isCrit = true)
                HellActionFeedback(triggered = true, cameraTrauma = 0.22f, landedCrit = res.anyCrit)
            }
        }
    }

    /** Menjalankan Magic Spell (`SANCTUARY` heal + shield + pulsing holy zone vs `HEX` slow + poison + SP steal). */
    fun triggerMagicSpell(playerX: Float, playerY: Float, facingRight: Boolean): HellActionFeedback {
        if (!isBattleModeActive || isPaused || magicCdSec > 0f || heroHp <= 0f) return HellActionFeedback()
        if (heroSp < activeForm.magicSpCost) {
            spawnFloatingText("SP KURANG!", playerX, playerY - 60f, 0xFF84C6FFL)
            return HellActionFeedback()
        }
        heroSp = (heroSp - activeForm.magicSpCost).coerceAtLeast(0f)
        magicCdSec = activeForm.magicCooldownSec
        heroActionLockSec = 0.28f
        heroAnimElapsedMs = 0L
        val dir = if (facingRight) 1f else -1f

        return when (activeForm) {
            HellHeroForm.HELL_KNIGHT -> {
                knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
                knightCombatStanceSec = 3.5f
                heroAnimClip = "combo"
                heroSuperArmorSec = maxOf(heroSuperArmorSec, 0.65f)
                val heal = activeForm.maxHp * 0.14f
                heroHp = (heroHp + heal).coerceAtMost(activeForm.maxHp)
                heroShieldHp = 260f
                heroShieldRemainingSec = 4.0f
                heroBuffAegisSec = maxOf(heroBuffAegisSec, 7.0f)
                tickBuffApplied = true
                spawnFloatingText("+${heal.roundToInt()} HP · AEGIS!", playerX, playerY - 68f, 0xFF7BF08CL, isCrit = true)
                spawnVfx("status_buff_aura", playerX, playerY - 28f, 1.45f, facingRight, 0.72f, friendly = true)
                spawnVfx(
                    stripId = "holy_vfx_02_pillar",
                    x = playerX,
                    y = playerY - 58f,
                    scale = 2.80f,
                    facingRight = facingRight,
                    durationSec = 3.20f,
                    friendly = true,
                    damage = 58f,
                    hitRadius = 92f,
                    delayBeforeHitSec = 0f,
                    isPiercing = true,
                    hitPulseAccumSec = 0.45f,
                    applyBurn = true,
                    stunSec = 0.30f
                )
                HellActionFeedback(triggered = true, cameraTrauma = 0.20f, landedCrit = false)
            }

            HellHeroForm.NIGHTBORNE -> {
                heroAnimClip = "attack"
                val locked = findNearestAliveEnemyWithin(playerX, playerY, 320f)
                val targetX = locked?.x ?: safeCoerceIn(playerX + dir * 90f, arenaLeftX + 20f, arenaRightX - 20f)
                val targetY = locked?.y ?: playerY
                spawnVfx("dark_vfx_02_phantom", targetX, targetY - 42f, 2.0f, facingRight, 0.90f, friendly = true)
                spawnVfx("acid_vfx_01_burst", targetX, targetY - 26f, 2.2f, facingRight, 0.78f, friendly = true)
                spawnVfx("slash_arc_violet", targetX, targetY - 28f, 1.42f, facingRight, 0.46f, friendly = true)

                val hitRes = applyPlayerDamageCircle(
                    cx = targetX,
                    cy = targetY - 28f,
                    radius = 86f,
                    baseDmg = 96f,
                    forceCrit = heroGuaranteedCrit,
                    applyBurn = false,
                    applyArmorShredSec = 0f,
                    stunSec = 0f,
                    knockbackDir = dir,
                    applySlowSec = 4.0f,
                    applyPoisonSec = 4.5f,
                    knockbackForceX = 0f,
                    attackerX = playerX
                )
                if (hitRes.hitCount > 0) {
                    heroGuaranteedCrit = false
                    heroSp = (heroSp + 8f).coerceAtMost(activeForm.maxSp)
                    heroBuffHasteSec = maxOf(heroBuffHasteSec, 5.0f)
                    tickBuffApplied = true
                    spawnVfx("status_buff_aura", playerX, playerY - 28f, 1.35f, facingRight, 0.65f, friendly = true)
                    spawnFloatingText("HEX +8 SP!", targetX, targetY - 68f, 0xFF9DF06AL, isCrit = true)
                }
                HellActionFeedback(triggered = true, cameraTrauma = 0.22f, landedCrit = hitRes.anyCrit)
            }

            HellHeroForm.ARCANE_WIZARD -> {
                heroAnimClip = "attack2"
                val heal = activeForm.maxHp * 0.28f
                heroHp = (heroHp + heal).coerceAtMost(activeForm.maxHp)
                cleanseHeroDebuffs()
                wizRegenBuffSec = 12.0f
                wizHotTickAccumSec = 0f
                tickBuffApplied = true
                spawnVfx("wiz_astral_heal", playerX, playerY - 30f, 1.55f, facingRight, 1.15f, friendly = true)
                spawnVfx("wiz_holy_heal", playerX, playerY - 40f, 1.55f, facingRight, 1.25f, friendly = true)
                spawnVfx("wiz_cleanse_wave", playerX, playerY - 24f, 1.55f, facingRight, 0.90f, friendly = true)
                spawnVfx("wiz_regen_aura", playerX, playerY - 28f, 1.55f, facingRight, 1.10f, friendly = true)
                spawnFloatingText("RESTORE +${heal.roundToInt()} HP!", playerX, playerY - 72f, 0xFF66F298L, isCrit = true)
                HellActionFeedback(triggered = true, cameraTrauma = 0.14f, landedCrit = false)
            }

            HellHeroForm.ADVENTURER -> {
                advCombatStanceSec = 4.0f
                advCastLoopSec = 0.34f
                heroAnimClip = "cast"
                heroInvulnSec = maxOf(heroInvulnSec, 0.32f)
                pendingHeroLaunchVy = -260f
                spawnVfx("adv_wind_vault", playerX, playerY - 26f, 1.55f, facingRight, 0.65f, friendly = true)
                val hitRes = applyPlayerDamageCircle(
                    cx = playerX + dir * 26f,
                    cy = playerY - 28f,
                    radius = 96f,
                    baseDmg = 108f,
                    forceCrit = heroGuaranteedCrit,
                    applyBurn = false,
                    applyArmorShredSec = 5.0f,
                    stunSec = 0.35f,
                    knockbackDir = dir,
                    knockbackForceX = 240f,
                    knockbackLaunchUpVy = -165f,
                    attackerX = playerX
                )
                if (hitRes.hitCount > 0) heroGuaranteedCrit = false
                heroBuffHasteSec = maxOf(heroBuffHasteSec, 4.5f)
                tickBuffApplied = true
                spawnFloatingText("VAULT · SHRED!", playerX, playerY - 68f, 0xFF5CE68AL, isCrit = true)
                HellActionFeedback(triggered = true, cameraTrauma = 0.18f, landedCrit = hitRes.anyCrit)
            }
        }
    }

    /** Menjalankan Ultimate (`Eclipse` Void Rift Shadow Explosion vs `Judgment Fall` 3-wave Holy Pillars). */
    fun triggerUltimate(playerX: Float, playerY: Float, facingRight: Boolean): HellActionFeedback {
        if (!isBattleModeActive || isPaused || ultCdSec > 0f || heroHp <= 0f) return HellActionFeedback()
        if (heroSp < activeForm.ultSpCost) {
            spawnFloatingText("BUTUH ${activeForm.ultSpCost.toInt()} SP!", playerX, playerY - 60f, 0xFFFFD65AL)
            return HellActionFeedback()
        }
        heroSp = (heroSp - activeForm.ultSpCost).coerceAtLeast(0f)
        if (isEnergyFull) {
            triggerEnergyOverdrive(playerX, playerY, facingRight)
        }
        ultCdSec = activeForm.ultCooldownSec
        heroActionLockSec = 0.44f
        heroInvulnSec = maxOf(heroInvulnSec, 0.55f)
        heroAnimElapsedMs = 0L
        val dir = if (facingRight) 1f else -1f
        val targetX = safeCoerceIn(playerX + dir * 88f, arenaLeftX + 24f, arenaRightX - 24f)

        return when (activeForm) {
            HellHeroForm.NIGHTBORNE -> {
                heroAnimClip = "attack"
                spawnVfx("hell_void_rift", targetX, playerY - 48f, 1.75f, facingRight, 0.82f, friendly = true)
                spawnVfx("hell_shadow_explosion", targetX, playerY - 34f, 1.50f, facingRight, 0.58f, friendly = true)
                spawnVfx("dark_vfx_02_phantom", targetX, playerY - 46f, 2.05f, facingRight, 0.88f, friendly = true)
                spawnVfx("slash_crescent_violet", targetX, playerY - 36f, 1.65f, facingRight, 0.55f, friendly = true)
                val res = applyPlayerDamageCircle(
                    cx = targetX,
                    cy = playerY - 40f,
                    radius = 132f,
                    baseDmg = 360f,
                    forceCrit = true,
                    applyBurn = false,
                    applyArmorShredSec = 4.5f,
                    stunSec = 0.65f,
                    knockbackDir = dir,
                    knockbackForceX = 420f,
                    knockbackLaunchUpVy = -230f,
                    attackerX = playerX,
                    backstabAttackerX = playerX
                )
                heroGuaranteedCrit = false
                triggerHitStop(0.065f)
                HellActionFeedback(triggered = true, cameraTrauma = 0.44f, landedCrit = res.anyCrit)
            }

            HellHeroForm.HELL_KNIGHT -> {
                knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
                knightCombatStanceSec = 3.5f
                heroAnimClip = "attack_combo_2hit"
                heroSuperArmorSec = maxOf(heroSuperArmorSec, 1.15f)
                spawnVfx("hell_holy_sword_fall", targetX, playerY - 58f, 1.70f, facingRight, 0.84f, friendly = true)
                spawnVfx("knt_combo_finisher", targetX, playerY - 36f, 1.85f, facingRight, 0.62f, friendly = true)
                spawnVfx("holy_vfx_01_impact", targetX, playerY - 36f, 2.2f, facingRight, 0.54f, friendly = true)
                val waveOffsets = floatArrayOf(-64f, 0f, 64f)
                for (idx in waveOffsets.indices) {
                    val wx = safeCoerceIn(targetX + waveOffsets[idx], arenaLeftX + 16f, arenaRightX - 16f)
                    spawnVfx(
                        stripId = "holy_vfx_02_pillar",
                        x = wx,
                        y = playerY - 58f,
                        scale = 2.6f,
                        facingRight = facingRight,
                        durationSec = 0.90f,
                        friendly = true,
                        damage = 90f,
                        hitRadius = 72f,
                        delayBeforeHitSec = idx * 0.14f,
                        isPiercing = true,
                        applyBurn = true,
                        stunSec = 0.55f
                    )
                }
                val res = applyPlayerDamageCircle(
                    cx = targetX,
                    cy = playerY - 36f,
                    radius = 140f,
                    baseDmg = 280f,
                    forceCrit = false,
                    applyBurn = true,
                    applyArmorShredSec = 0f,
                    stunSec = 1.40f,
                    knockbackDir = dir,
                    knockbackForceX = 420f,
                    knockbackLaunchUpVy = -230f,
                    attackerX = playerX
                )
                triggerHitStop(0.065f)
                HellActionFeedback(triggered = true, cameraTrauma = 0.48f, landedCrit = res.anyCrit)
            }

            HellHeroForm.ARCANE_WIZARD -> {
                heroAnimClip = "attack2"
                val heal = activeForm.maxHp * 0.45f
                heroHp = (heroHp + heal).coerceAtMost(activeForm.maxHp)
                cleanseHeroDebuffs()
                wizSovereignBlessSec = 25.0f
                tickBuffApplied = true
                spawnVfx("wiz_sovereign_bless", playerX, playerY - 46f, 1.65f, facingRight, 1.45f, friendly = true)
                spawnVfx("wiz_cleanse_wave", playerX, playerY - 26f, 1.75f, facingRight, 0.95f, friendly = true)
                spawnFloatingText(
                    "SOVEREIGN BLESS +${heal.roundToInt()} HP!",
                    playerX,
                    playerY - 80f,
                    0xFFFFE066L,
                    isCrit = true
                )
                triggerHitStop(0.055f)
                HellActionFeedback(triggered = true, cameraTrauma = 0.30f, landedCrit = false)
            }

            HellHeroForm.ADVENTURER -> {
                advCombatStanceSec = 4.0f
                heroAnimClip = "air_attack3_loop"
                heroActionLockSec = 0.65f
                heroInvulnSec = maxOf(heroInvulnSec, 0.65f)
                spawnVfx("adv_blade_storm", targetX, playerY - 34f, 1.95f, facingRight, 0.85f, friendly = true)
                spawnVfx("slash_crescent_gold", targetX, playerY - 34f, 1.55f, facingRight, 0.56f, friendly = true)
                spawnVfx("slash_arc_crimson", targetX, playerY - 34f, 1.60f, !facingRight, 0.56f, friendly = true)
                spawnVfx(
                    stripId = "adv_blade_storm",
                    x = targetX,
                    y = playerY - 34f,
                    scale = 1.75f,
                    facingRight = !facingRight,
                    durationSec = 0.72f,
                    friendly = true,
                    damage = 76f,
                    hitRadius = 118f,
                    delayBeforeHitSec = 0f,
                    isPiercing = true,
                    hitPulseAccumSec = 0.14f,
                    applyArmorShred = true,
                    stunSec = 0.25f
                )
                val res = applyPlayerDamageCircle(
                    cx = targetX,
                    cy = playerY - 34f,
                    radius = 122f,
                    baseDmg = 92f,
                    forceCrit = true,
                    applyBurn = false,
                    applyArmorShredSec = 4.5f,
                    stunSec = 0.45f,
                    knockbackDir = dir,
                    knockbackForceX = 340f,
                    knockbackLaunchUpVy = -200f,
                    attackerX = playerX
                )
                heroGuaranteedCrit = false
                triggerHitStop(0.065f)
                spawnFloatingText("BLADE STORM!", targetX, playerY - 76f, 0xFF5CE68AL, isCrit = true)
                HellActionFeedback(triggered = true, cameraTrauma = 0.42f, landedCrit = res.anyCrit)
            }
        }
    }

    /** Satu langkah simulasi 60 Hz untuk seluruh 7 seksi Hell & Sky-Island Battleground + audio cues! */
    fun step(
        dtSec: Float,
        world: RealmWorld,
        playerX: Float,
        playerY: Float,
        playerVx: Float,
        playerVy: Float,
        playerGrounded: Boolean,
        isNearYggdrasil: Boolean,
        playerWallClinging: Boolean = false,
        playerWallClimbing: Boolean = false,
        playerWallDir: Int = 0,
        playerJustWallJumped: Boolean = false,
        playerBlockedClimbWall: Boolean = false,
        playerJustAirJumped: Boolean = false,
        playerJustTurnedAround: Boolean = false
    ): HellStepEvents {
        currentWorld = world
        ensureArenaInitialized(world)
        lastKnownPlayerX = playerX
        lastKnownPlayerY = playerY
        lastKnownPlayerVx = playerVx
        lastKnownPlayerGrounded = playerGrounded
        val dt = dtSec.coerceIn(0f, 0.05f)
        if (dt <= 0f) return HellStepEvents()

        tickBossRoar = false
        tickBossSlam = false
        tickBossDefeated = false
        tickHeroHurt = false
        tickMorphBurst = false
        tickBuffApplied = false
        tickDebuffApplied = false
        tickEnergySurge = false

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
        currentSection = resolveSectionAt(playerX, playerY)

        if (isPaused) {
            isPlayerWallClimbingNow = false
            return HellStepEvents(
                enteredBattleModeNow = enteredBattleNow,
                exitedBattleModeNow = exitedBattleNow,
                audioCues = HellCombatAudioCues(bossBgmActive = false)
            )
        }

        if (hitStopRemainingSec > 0f) {
            hitStopRemainingSec = (hitStopRemainingSec - dt).coerceAtLeast(0f)
            return HellStepEvents(
                enteredBattleModeNow = enteredBattleNow,
                exitedBattleModeNow = exitedBattleNow,
                audioCues = HellCombatAudioCues(bossBgmActive = isBossBgmActiveNow())
            )
        }

        // Cooldown, durasi shield, combo window, charge attack, knockback, & regenerasi pasif SP
        basicAtkCdSec = (basicAtkCdSec - dt).coerceAtLeast(0f)
        dashCdSec = (dashCdSec - dt).coerceAtLeast(0f)
        skillCdSec = (skillCdSec - dt).coerceAtLeast(0f)
        magicCdSec = (magicCdSec - dt).coerceAtLeast(0f)
        ultCdSec = (ultCdSec - dt).coerceAtLeast(0f)
        morphCdSec = (morphCdSec - dt).coerceAtLeast(0f)
        climbHintCdSec = (climbHintCdSec - dt).coerceAtLeast(0f)
        heroActionLockSec = (heroActionLockSec - dt).coerceAtLeast(0f)
        heroInvulnSec = (heroInvulnSec - dt).coerceAtLeast(0f)
        heroSuperArmorSec = (heroSuperArmorSec - dt).coerceAtLeast(0f)
        heroPassThroughSec = (heroPassThroughSec - dt).coerceAtLeast(0f)
        heroHurtFlashSec = (heroHurtFlashSec - dt).coerceAtLeast(0f)
        if (isChargingAttack) {
            heroChargeSec = (heroChargeSec + dt).coerceAtMost(CHARGE_MAX_SEC)
            if (activeForm == HellHeroForm.HELL_KNIGHT) {
                knightWeaponArmedSec = KNIGHT_ARMED_IDLE_SHEATHE_SEC
            }
        }
        if (heroKnockbackTimeSec > 0f) {
            heroKnockbackTimeSec = (heroKnockbackTimeSec - dt).coerceAtLeast(0f)
            heroKnockbackVx *= (1f - 2.6f * dt).coerceIn(0.45f, 1f)
            if (heroKnockbackTimeSec <= 0f) heroKnockbackVx = 0f
        }
        if (rpgComboDecaySec > 0f) {
            rpgComboDecaySec = (rpgComboDecaySec - dt).coerceAtLeast(0f)
            if (rpgComboDecaySec <= 0f) rpgComboCount = 0
        }
        if (heroOverdriveSec > 0f) {
            heroOverdriveSec = (heroOverdriveSec - dt).coerceAtLeast(0f)
            heroEnergy = ((heroOverdriveSec / OVERDRIVE_DURATION_SEC) * HERO_ENERGY_MAX).coerceIn(0f, HERO_ENERGY_MAX)
        }
        heroBuffAegisSec = (heroBuffAegisSec - dt).coerceAtLeast(0f)
        heroBuffHasteSec = (heroBuffHasteSec - dt).coerceAtLeast(0f)
        heroDebuffCurseSec = (heroDebuffCurseSec - dt).coerceAtLeast(0f)
        heroDebuffSlowSec = (heroDebuffSlowSec - dt).coerceAtLeast(0f)
        if (heroDebuffBurnSec > 0f) {
            heroDebuffBurnSec = (heroDebuffBurnSec - dt).coerceAtLeast(0f)
            heroBurnTickAccumSec += dt
            if (heroBurnTickAccumSec >= 0.5f) {
                heroBurnTickAccumSec = 0f
                heroHp = (heroHp - 12f).coerceAtLeast(0f)
                spawnFloatingText("-12 BURN", playerX, playerY - 62f, 0xFFFF9A44L)
            }
        } else {
            heroBurnTickAccumSec = 0f
        }
        if (heroDebuffPoisonSec > 0f) {
            heroDebuffPoisonSec = (heroDebuffPoisonSec - dt).coerceAtLeast(0f)
            heroPoisonTickAccumSec += dt
            if (heroPoisonTickAccumSec >= 0.5f) {
                heroPoisonTickAccumSec = 0f
                heroHp = (heroHp - 10f).coerceAtLeast(0f)
                spawnFloatingText("-10 POISON", playerX, playerY - 64f, 0xFF9DF06AL)
            }
        } else {
            heroPoisonTickAccumSec = 0f
        }
        if (heroShieldRemainingSec > 0f) {
            heroShieldRemainingSec = (heroShieldRemainingSec - dt).coerceAtLeast(0f)
            if (heroShieldRemainingSec <= 0f) heroShieldHp = 0f
        }
        if (heroComboWindowSec > 0f) {
            heroComboWindowSec = (heroComboWindowSec - dt).coerceAtLeast(0f)
            if (heroComboWindowSec <= 0f) heroComboStep = 0
        }
        if (heroDashTimeSec > 0f) {
            heroDashTimeSec = (heroDashTimeSec - dt).coerceAtLeast(0f)
            if (heroDashTimeSec <= 0f) {
                heroDashVelocityX = 0f
                if (activeForm == HellHeroForm.HELL_KNIGHT && knightWasDashing && playerGrounded) {
                    knightSlideSec = 0.28f
                }
                knightWasDashing = false
            }
        }
        // Tick buff persisten Arcane Wizard (berlaku pada SEMUA hero aktif!)
        wizAegisBuffSec = (wizAegisBuffSec - dt).coerceAtLeast(0f)
        wizManaWardSec = (wizManaWardSec - dt).coerceAtLeast(0f)
        wizSovereignBlessSec = (wizSovereignBlessSec - dt).coerceAtLeast(0f)
        if (wizRegenBuffSec > 0f) {
            wizRegenBuffSec = (wizRegenBuffSec - dt).coerceAtLeast(0f)
            wizHotTickAccumSec += dt
            if (wizHotTickAccumSec >= 0.5f) {
                wizHotTickAccumSec = 0f
                val hotHeal = activeForm.maxHp * 0.0125f
                if (heroHp < activeForm.maxHp) {
                    heroHp = (heroHp + hotHeal).coerceAtMost(activeForm.maxHp)
                    spawnFloatingText("+${hotHeal.roundToInt()} HoT", playerX, playerY - 68f, 0xFF66F298L)
                    if (activeForm == HellHeroForm.ADVENTURER && heroActionLockSec <= 0f && abs(playerVx) <= 12f) {
                        advItemsAnimSec = 0.26f
                    }
                }
            }
        } else {
            wizHotTickAccumSec = 0f
        }
        val passiveSpRate =
            (if (heroDebuffCurseSec > 0f) 0.9f else 1.8f) +
                (if (wizSovereignBlessSec > 0f) 5.0f else 0f)
        heroSp = (heroSp + passiveSpRate * dt).coerceAtMost(activeForm.maxSp)

        heroAnimElapsedMs += (dt * 1_000f).toLong().coerceAtLeast(1L)
        val isWallActive = activeForm == HellHeroForm.HELL_KNIGHT && (playerWallClimbing || playerWallClinging)
        isPlayerWallClimbingNow = isWallActive
        if (isWallActive) {
            wallSparkAccumSec += dt
            if (wallSparkAccumSec >= WALL_SPARK_INTERVAL_SEC) {
                wallSparkAccumSec = 0f
                val sparkX = playerX + playerWallDir * 14f
                spawnVfx(
                    stripId = "wall_slide_sparks",
                    x = sparkX,
                    y = playerY - 22f,
                    scale = 1.15f,
                    facingRight = playerWallDir > 0,
                    durationSec = 0.34f,
                    friendly = true
                )
            }
        } else {
            wallSparkAccumSec = 0f
        }
        if (playerJustWallJumped && activeForm == HellHeroForm.HELL_KNIGHT) {
            spawnVfx(
                stripId = "wall_jump_kick",
                x = playerX + playerWallDir * 10f,
                y = playerY - 14f,
                scale = 1.25f,
                facingRight = playerWallDir < 0,
                durationSec = 0.38f,
                friendly = true
            )
        }
        if (playerBlockedClimbWall && climbHintCdSec <= 0f) {
            spawnFloatingText(
                text = "GANTI KE KNIGHT UNTUK MANJAT!",
                x = playerX,
                y = playerY - 72f,
                colorArgb = 0xFFFFD644L,
                isCrit = true
            )
            climbHintCdSec = CLIMB_HINT_COOLDOWN_SEC
        }

        if (knightCombatStanceSec > 0f) knightCombatStanceSec = (knightCombatStanceSec - dt).coerceAtLeast(0f)
        if (knightSlideSec > 0f) knightSlideSec = (knightSlideSec - dt).coerceAtLeast(0f)
        if (knightTurnAroundSec > 0f) knightTurnAroundSec = (knightTurnAroundSec - dt).coerceAtLeast(0f)
        if (playerJustTurnedAround && activeForm == HellHeroForm.HELL_KNIGHT && playerGrounded && heroActionLockSec <= 0f) {
            knightTurnAroundSec = 0.16f
            heroAnimElapsedMs = 0L
        }
        if (advSwordDrawSec > 0f) advSwordDrawSec = (advSwordDrawSec - dt).coerceAtLeast(0f)
        if (advSwordSheatheSec > 0f) advSwordSheatheSec = (advSwordSheatheSec - dt).coerceAtLeast(0f)
        if (advSomersaultSec > 0f) advSomersaultSec = (advSomersaultSec - dt).coerceAtLeast(0f)
        if (advStandSec > 0f) advStandSec = (advStandSec - dt).coerceAtLeast(0f)
        if (advItemsAnimSec > 0f) advItemsAnimSec = (advItemsAnimSec - dt).coerceAtLeast(0f)
        if (advAirFinisherSec > 0f) {
            advAirFinisherSec = (advAirFinisherSec - dt).coerceAtLeast(0f)
            if (heroActionLockSec > 0f && activeForm == HellHeroForm.ADVENTURER) {
                heroAnimClip = when {
                    advAirFinisherSec > 0.30f -> "air_attack3_rdy"
                    advAirFinisherSec > 0.10f -> "air_attack3_loop"
                    else -> "air_attack3_end"
                }
            }
        }
        if (advCastLoopSec > 0f) {
            advCastLoopSec = (advCastLoopSec - dt).coerceAtLeast(0f)
            if (heroActionLockSec > 0f && activeForm == HellHeroForm.ADVENTURER && advCastLoopSec < 0.20f) {
                heroAnimClip = "cast_loop"
            }
        }
        if (playerJustAirJumped && activeForm == HellHeroForm.ADVENTURER) {
            advSomersaultSec = 0.34f
            heroAnimElapsedMs = 0L
        }

        val isStandingIdle =
            playerGrounded && !isWallActive && abs(playerVx) <= 12f && heroActionLockSec <= 0f && heroDashTimeSec <= 0f
        if (activeForm == HellHeroForm.HELL_KNIGHT && isStandingIdle && knightWeaponArmedSec > 0f) {
            knightWeaponArmedSec = (knightWeaponArmedSec - dt).coerceAtLeast(0f)
        }
        if (activeForm == HellHeroForm.ADVENTURER) {
            if (advCombatStanceSec > 0f && isStandingIdle) {
                advCombatStanceSec = (advCombatStanceSec - dt).coerceAtLeast(0f)
                if (advCombatStanceSec <= 0f) {
                    advSwordSheatheSec = 0.34f
                    heroAnimElapsedMs = 0L
                }
            }
            if (isStandingIdle) {
                advIdleCalmSec += dt
            } else {
                advIdleCalmSec = 0f
            }
        }
        if (heroActionLockSec <= 0f) {
            heroAnimClip = when (activeForm) {
                HellHeroForm.HELL_KNIGHT -> when {
                    playerWallClimbing -> if (abs(playerVy) > 8f) "wall_climb" else "wall_climb_nomove"
                    playerWallClinging -> if (playerVy > 10f) "wall_slide" else "wall_hang"
                    heroDashTimeSec > 0f -> if (heroAnimClip == "roll") "roll" else "dash"
                    isChargingAttack -> when {
                        heroChargeSec < 0.14f -> "crouch_transition"
                        abs(playerVx) > 12f -> "crouch_walk"
                        heroChargeSec >= CHARGE_THRESHOLD_SEC -> "crouch_full"
                        else -> "crouch"
                    }
                    knightSlideSec > 0f -> when {
                        knightSlideSec > 0.21f -> "slide_start"
                        knightSlideSec > 0.13f -> "slide"
                        knightSlideSec > 0.06f -> "slide_full"
                        else -> "slide_end"
                    }
                    !playerGrounded -> when {
                        playerVy < -90f -> "jump"
                        abs(playerVy) <= 90f -> "jump_fall_between"
                        else -> "fall"
                    }
                    knightTurnAroundSec > 0f -> "turn_around"
                    abs(playerVx) > 12f -> "run"
                    else -> if (knightWeaponArmedSec > 0f) "idle_armed" else "idle"
                }

                HellHeroForm.NIGHTBORNE -> when {
                    abs(playerVx) > 12f -> "run"
                    else -> "idle"
                }

                HellHeroForm.ARCANE_WIZARD -> when {
                    !playerGrounded -> if (playerVy < 0f) "jump" else "fall"
                    abs(playerVx) > 12f -> "run"
                    else -> "idle"
                }

                HellHeroForm.ADVENTURER -> when {
                    advSwordDrawSec > 0f -> "swrd_drw"
                    heroDashTimeSec > 0f -> "slide"
                    !playerGrounded && advSomersaultSec > 0f -> "smrslt"
                    playerWallClinging && !playerGrounded -> "wall_slide"
                    !playerGrounded -> if (playerVy < 0f) "jump" else "fall"
                    isChargingAttack -> "crouch"
                    advStandSec > 0f -> "stand"
                    advItemsAnimSec > 0f -> "items"
                    advSwordSheatheSec > 0f -> "swrd_shte"
                    abs(playerVx) > 12f -> "run"
                    advIdleCalmSec >= 4.0f -> "idle2"
                    else -> "idle"
                }
            }
        }

        // Simulasi per seksi: hanya musuh di seksi yang sama dengan pemain yang agresif mengejar!
        var totalGold = 0
        var lastDefeatedName: String? = null
        var trauma = 0f

        for (i in enemies.indices) {
            val enemy = enemies[i]
            val result = stepEnemy(enemy, dt, playerX, playerY, playerVx, currentSection.index)
            if (result.gold > 0) {
                totalGold += result.gold
                lastDefeatedName = enemy.kind.displayName
            }
            if (result.trauma > trauma) trauma = result.trauma
        }
        flushDynamicSummons()

        val vfxTrauma = stepActiveVfx(dt, playerX, playerY)
        if (vfxTrauma > trauma) trauma = vfxTrauma

        var diedNow = false
        if (heroHp <= 0f) {
            diedNow = true
            heroAnimClip = when (activeForm) {
                HellHeroForm.ADVENTURER -> "die"
                HellHeroForm.HELL_KNIGHT -> if (abs(playerVx) > 12f) "death" else "death_nomove"
                HellHeroForm.ARCANE_WIZARD,
                HellHeroForm.NIGHTBORNE -> "death"
            }
            deathTimeoutRemainingSec = DEATH_TIMEOUT_SECONDS
            heroEnergy = 0f
            heroHp = (activeForm.maxHp * 0.25f).coerceAtLeast(120f)
            heroSp = activeForm.maxSp * 0.30f
            exitBattleMode(playerX, playerY)
            exitedBattleNow = true
            trauma = 0.55f
        }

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
                bossBgmActive = isBossBgmActiveNow(),
                buffApplied = tickBuffApplied,
                debuffApplied = tickDebuffApplied,
                energySurge = tickEnergySurge
            )
        )
    }

    /** Menghasilkan snapshot immutable ringkas untuk Compose HUD. */
    fun buildHudSnapshot(): HellBattleHudSnapshot {
        var demonLord: HellEnemyEntity? = null
        var executioner: HellEnemyEntity? = null
        var frostGuardian: HellEnemyEntity? = null
        var fallenKing: HellEnemyEntity? = null
        var summonedBossAlly: HellEnemyEntity? = null
        var aliveSkels = 0
        var aliveFireWorms = 0
        var aliveMimics = 0
        var aliveWizards = 0
        var aliveSkyMobs = 0
        for (i in enemies.indices) {
            val e = enemies[i]
            if (e.isSummonedBossAlly) {
                if (e.isAlive) summonedBossAlly = e
                continue
            }
            if (e.isAlive && e.sectionIndex == 6 && !isBossKind(e.kind)) {
                aliveSkyMobs++
            }
            when (e.kind) {
                HellEnemyKind.DEMON_LORD -> demonLord = e
                HellEnemyKind.UNDEAD_EXECUTIONER -> executioner = e
                HellEnemyKind.FROST_GUARDIAN -> frostGuardian = e
                HellEnemyKind.FALLEN_KING -> fallenKing = e
                HellEnemyKind.SKELETON -> if (e.isAlive) aliveSkels++
                HellEnemyKind.FIRE_WORM -> if (e.isAlive) aliveFireWorms++
                HellEnemyKind.MIMIC -> if (e.isAlive) aliveMimics++
                HellEnemyKind.EVIL_WIZARD -> if (e.isAlive) aliveWizards++
                HellEnemyKind.REAPER_WRAITH,
                HellEnemyKind.NECROMANCER,
                HellEnemyKind.GOBLIN,
                HellEnemyKind.MUSHROOM,
                HellEnemyKind.FLYING_EYE,
                HellEnemyKind.MINOTAUR,
                HellEnemyKind.GORGON,
                HellEnemyKind.KITSUNE,
                HellEnemyKind.SLIME,
                HellEnemyKind.BAT,
                HellEnemyKind.RAT,
                HellEnemyKind.KARASU_TENGU,
                HellEnemyKind.YAMABUSHI_TENGU,
                HellEnemyKind.MINOTAUR_WARLORD,
                HellEnemyKind.GORGON_QUEEN -> Unit
            }
        }
        val bossAlive = demonLord?.isAlive == true
        val bossFrac = if (demonLord != null && demonLord.maxHp > 0f && bossAlive) {
            (demonLord.hp / demonLord.maxHp).coerceIn(0f, 1f)
        } else {
            0f
        }
        val bossRespawn = if (demonLord != null && !bossAlive) {
            demonLord.respawnRemainingSec.roundToInt().coerceAtLeast(0)
        } else {
            0
        }

        val activeBoss = when (currentSection) {
            HellSection.SEC_5_REAPER_CITADEL -> executioner
            HellSection.SEC_7_FROST_CITADEL -> frostGuardian
            HellSection.SEC_8_FALLEN_THRONE -> fallenKing
            else -> demonLord
        }
        val activeBossAlive = activeBoss?.isAlive == true
        val activeBossFrac = if (activeBoss != null && activeBoss.maxHp > 0f && activeBossAlive) {
            (activeBoss.hp / activeBoss.maxHp).coerceIn(0f, 1f)
        } else {
            0f
        }
        val activeBossRespawn = if (activeBoss != null && !activeBossAlive) {
            activeBoss.respawnRemainingSec.roundToInt().coerceAtLeast(0)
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
            magicCdRemainingSec = magicCdSec,
            magicCdTotalSec = activeForm.magicCooldownSec,
            ultCdRemainingSec = ultCdSec,
            ultCdTotalSec = activeForm.ultCooldownSec,
            morphCdRemainingSec = morphCdSec,
            morphCdTotalSec = MORPH_SWAP_COOLDOWN_SEC,
            heroShieldHp = if (heroShieldRemainingSec > 0f) heroShieldHp.roundToInt().coerceAtLeast(0) else 0,
            heroComboStep = heroComboStep,
            bossAlive = bossAlive,
            bossName = demonLord?.kind?.displayName ?: "DEMON LORD",
            bossPhaseTwo = demonLord?.phaseTwoTriggered == true,
            bossHpFraction = bossFrac,
            bossRespawnRemainingSec = bossRespawn,
            activeBossName = activeBoss?.kind?.displayName ?: "DEMON LORD",
            activeBossAlive = activeBossAlive,
            activeBossPhaseTwo = activeBoss?.phaseTwoTriggered == true,
            activeBossPhaseThree = activeBoss?.phaseThreeTriggered == true,
            activeBossHpFraction = activeBossFrac,
            activeBossRespawnRemainingSec = activeBossRespawn,
            deathTimeoutRemainingSec = deathTimeoutRemainingSec.roundToInt().coerceAtLeast(0),
            isHealingAtYggdrasil = isHealingAtYggdrasil,
            switchAnimProgress = switchProgress,
            isSwitchingToBattle = isSwitchingToBattle,
            isPaused = isPaused,
            aliveSkeletons = aliveSkels,
            aliveFireWorms = aliveFireWorms,
            aliveMimics = aliveMimics,
            aliveWizards = aliveWizards,
            aliveSkyMobs = aliveSkyMobs,
            isWallClimbing = isPlayerWallClimbingNow,
            isChargingAttack = isChargingAttack,
            heroChargeRatio = heroChargeRatio,
            rpgComboCount = rpgComboCount,
            rpgComboBonusPercent = rpgComboBonusPercent,
            heroKnockbackActive = heroKnockbackTimeSec > 0f,
            heroEnergy = heroEnergy.roundToInt().coerceIn(0, HERO_ENERGY_MAX.roundToInt()),
            heroEnergyMax = HERO_ENERGY_MAX.roundToInt(),
            isOverdriveActive = heroOverdriveSec > 0f,
            heroOverdriveSec = heroOverdriveSec,
            heroBuffAegisSec = heroBuffAegisSec,
            heroBuffHasteSec = heroBuffHasteSec,
            heroDebuffBurnSec = heroDebuffBurnSec,
            heroDebuffPoisonSec = heroDebuffPoisonSec,
            heroDebuffCurseSec = heroDebuffCurseSec,
            heroDebuffSlowSec = heroDebuffSlowSec,
            wizAegisRemainingSec = wizAegisBuffSec,
            wizRegenRemainingSec = wizRegenBuffSec,
            wizManaWardRemainingSec = wizManaWardSec,
            wizSovereignRemainingSec = wizSovereignBlessSec,
            activeBuffSummaryCount = (if (heroOverdriveSec > 0f) 1 else 0) +
                (if (heroBuffAegisSec > 0f) 1 else 0) +
                (if (heroBuffHasteSec > 0f) 1 else 0) +
                activeWizardBuffCount,
            activeBossInvulnerableSec = if (activeBossAlive) (activeBoss?.invulnerableSec ?: 0f) else 0f,
            activeBossSummonedAllyName = summonedBossAlly?.kind?.displayName.orEmpty(),
            isFallenThroneSealed = isFallenThroneDuelActive
        )
    }

    private fun isBossBgmActiveNow(): Boolean {
        if (!isBattleModeActive) return false
        for (i in enemies.indices) {
            val e = enemies[i]
            if (!e.isAlive || !e.bossAwakened || e.isSummonedBossAlly) continue
            if (currentSection == HellSection.SEC_4_BOSS_SANCTUM && e.kind == HellEnemyKind.DEMON_LORD) {
                return true
            }
            if (currentSection == HellSection.SEC_5_REAPER_CITADEL && e.kind == HellEnemyKind.UNDEAD_EXECUTIONER) {
                return true
            }
            if (currentSection == HellSection.SEC_7_FROST_CITADEL && e.kind == HellEnemyKind.FROST_GUARDIAN) {
                return true
            }
            if (currentSection == HellSection.SEC_8_FALLEN_THRONE && e.kind == HellEnemyKind.FALLEN_KING) {
                return true
            }
        }
        return false
    }

    /** Mengembalikan durasi respawn sesuai tier musuh dan difficulty aktif (Mob 2–10 mnt, Boss 30–60 mnt). */
    fun respawnDurationFor(kind: HellEnemyKind): Float = when (kind) {
        HellEnemyKind.DEMON_LORD,
        HellEnemyKind.UNDEAD_EXECUTIONER,
        HellEnemyKind.FROST_GUARDIAN,
        HellEnemyKind.FALLEN_KING -> difficulty.bossRespawnSec
        HellEnemyKind.SKELETON,
        HellEnemyKind.GOBLIN,
        HellEnemyKind.FLYING_EYE,
        HellEnemyKind.SLIME,
        HellEnemyKind.BAT,
        HellEnemyKind.RAT -> difficulty.skeletonRespawnSec
        HellEnemyKind.FIRE_WORM,
        HellEnemyKind.MUSHROOM -> difficulty.fireWormRespawnSec
        HellEnemyKind.MIMIC,
        HellEnemyKind.KITSUNE,
        HellEnemyKind.GORGON,
        HellEnemyKind.KARASU_TENGU,
        HellEnemyKind.YAMABUSHI_TENGU,
        HellEnemyKind.GORGON_QUEEN -> difficulty.mimicRespawnSec
        HellEnemyKind.EVIL_WIZARD,
        HellEnemyKind.NECROMANCER,
        HellEnemyKind.MINOTAUR,
        HellEnemyKind.MINOTAUR_WARLORD -> difficulty.wizardRespawnSec
        HellEnemyKind.REAPER_WRAITH -> 99_999f
    }

    /** Memeriksa nilai reward Gold untuk setiap tier musuh (terjamin dalam rentang `10..400`). */
    fun goldRewardFor(kind: HellEnemyKind, diff: HellDifficulty = difficulty): Int = when (kind) {
        HellEnemyKind.SKELETON,
        HellEnemyKind.GOBLIN,
        HellEnemyKind.SLIME,
        HellEnemyKind.RAT -> diff.skeletonGold
        HellEnemyKind.BAT -> (diff.skeletonGold + 2).coerceIn(10, 400)
        HellEnemyKind.FLYING_EYE -> (diff.skeletonGold + 4).coerceIn(10, 400)
        HellEnemyKind.FIRE_WORM,
        HellEnemyKind.MUSHROOM -> diff.fireWormGold
        HellEnemyKind.MIMIC,
        HellEnemyKind.KITSUNE,
        HellEnemyKind.GORGON -> diff.mimicGold
        HellEnemyKind.EVIL_WIZARD,
        HellEnemyKind.NECROMANCER -> diff.wizardGold
        HellEnemyKind.KARASU_TENGU,
        HellEnemyKind.YAMABUSHI_TENGU -> (diff.wizardGold + 10).coerceIn(10, 400)
        HellEnemyKind.MINOTAUR -> (diff.wizardGold + 18).coerceIn(10, 400)
        HellEnemyKind.GORGON_QUEEN -> (diff.mimicGold + 35).coerceIn(10, 400)
        HellEnemyKind.MINOTAUR_WARLORD -> (diff.wizardGold + 80).coerceIn(10, 400)
        HellEnemyKind.FALLEN_KING -> 400
        HellEnemyKind.DEMON_LORD -> diff.bossGold
        HellEnemyKind.UNDEAD_EXECUTIONER -> diff.lastBossGold
        HellEnemyKind.FROST_GUARDIAN -> 400
        HellEnemyKind.REAPER_WRAITH -> 12
    }

    private fun spawnEnemyRoster() {
        enemies.clear()
        pendingDynamicSpawns.clear()
        pendingCleanupDynamicSummons = false
        var slot = 0

        val sec1Left = arcaneHallsRightX + 16f
        val sec1Right = arenaRightX - 64f
        val sec2Left = thresholdRightX + 12f
        val sec2Right = arcaneHallsRightX - 12f
        val sec4Left = lastBossRightX + 48f
        val sec4Right = bossSanctumRightX - 48f
        val sec5Left = arenaLeftX + 48f
        val sec5Right = lastBossRightX - 48f

        val sec2FloatingIslands = currentWorld?.hellBattlePlatforms
            ?.filter { it.sectionIndex == 2 && it.isFloatingIsland }
            .orEmpty()
        val sec2Plats = platforms.filter { it.sectionIndex == 2 }
        val mobHp = HellEnemyKind.SKELETON.baseMaxHp * difficulty.mobHpMult
        val fwHp = HellEnemyKind.FIRE_WORM.baseMaxHp * difficulty.mobHpMult
        val mimicHp = HellEnemyKind.MIMIC.baseMaxHp * difficulty.mobHpMult

        // ── SECTION 1 (Starlit Meadow): Skeleton & Fire Worm dekat perbatasan Bumi + Skeleton sisa tersebar ──
        val sec1Skels = (difficulty.skeletonCount + 1) / 2
        val sec2Skels = difficulty.skeletonCount - sec1Skels
        for (i in 0 until sec1Skels) {
            val rawSx = if (i == 0) {
                sec1Right - 44f
            } else {
                val rem = (sec1Skels - 1).coerceAtLeast(1)
                val spanEnd = (sec1Right - 210f).coerceAtLeast(sec1Left + 24f)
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

        // ── CHEST MIMIC: menyamar sebagai peti di Sec 1 (`sec1Right - 195f`) dan Sec 2 ──
        for (i in 0 until difficulty.mimicCount) {
            val inSec1 = (i == 0)
            val minZ = if (inSec1) sec1Left else sec2Left
            val maxZ = if (inSec1) sec1Right else sec2Right
            val rawMx = if (inSec1) sec1Right - 195f else sec2Left + (sec2Right - sec2Left) * 0.35f
            val mx = safeGroundSpawnX(rawMx, minZ, maxZ)
            val my = floorSurfaceYAt(mx)
            enemies.add(
                HellEnemyEntity(
                    slotId = slot++,
                    kind = HellEnemyKind.MIMIC,
                    sectionIndex = if (inSec1) 1 else 2,
                    minZoneX = minZ,
                    maxZoneX = maxZ,
                    homeX = mx,
                    homeY = my,
                    facingRight = false,
                    maxHp = mimicHp,
                    hp = mimicHp,
                    aiState = HellEnemyAiState.IDLE,
                    isDisguisedChest = true,
                    attackCooldownSec = 0.8f
                )
            )
        }

        // ── SECTION 2 (Floating Canopy): Skeleton lantai + 1–3 Evil Wizard 3 (platform atas, spawn rate dinamis!) ──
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

        // ── SECTION 1 EXTRAS (Starlit Meadow, tx 188..239): Slime & Dire Rat ──
        val tilePx = RealmLayout.TILE_SIZE.toFloat()
        val slimeHp = HellEnemyKind.SLIME.baseMaxHp * difficulty.mobHpMult
        for (slimeTx in floatArrayOf(222f, 202f)) {
            val sx = safeGroundSpawnX(slimeTx * tilePx + 16f, sec1Left, sec1Right)
            enemies.add(
                HellEnemyEntity(
                    slotId = slot++,
                    kind = HellEnemyKind.SLIME,
                    sectionIndex = 1,
                    minZoneX = sec1Left,
                    maxZoneX = sec1Right,
                    homeX = sx,
                    homeY = floorSurfaceYAt(sx),
                    maxHp = slimeHp,
                    hp = slimeHp,
                    attackCooldownSec = 1.4f,
                    patrolDir = if (slimeTx > 210f) -1f else 1f
                )
            )
        }
        val ratHp = HellEnemyKind.RAT.baseMaxHp * difficulty.mobHpMult
        for (ratTx in floatArrayOf(228f, 215f)) {
            val rx = safeGroundSpawnX(ratTx * tilePx + 16f, sec1Left, sec1Right)
            enemies.add(
                HellEnemyEntity(
                    slotId = slot++,
                    kind = HellEnemyKind.RAT,
                    sectionIndex = 1,
                    minZoneX = sec1Left,
                    maxZoneX = sec1Right,
                    homeX = rx,
                    homeY = floorSurfaceYAt(rx),
                    maxHp = ratHp,
                    hp = ratHp,
                    attackCooldownSec = 1.1f,
                    patrolDir = if (ratTx > 220f) -1f else 1f
                )
            )
        }

        // ── SECTION 2 EXTRAS (Floating Canopy, tx 126..187): Bat, Karasu Tengu, Yamabushi Tengu ──
        val batHp = HellEnemyKind.BAT.baseMaxHp * difficulty.mobHpMult
        for (pair in listOf(170f to (floorY - 96f), 139f to (floorY - 110f))) {
            val bx = safeCoerceIn(pair.first * tilePx + 16f, sec2Left, sec2Right)
            enemies.add(
                HellEnemyEntity(
                    slotId = slot++,
                    kind = HellEnemyKind.BAT,
                    sectionIndex = 2,
                    minZoneX = sec2Left,
                    maxZoneX = sec2Right,
                    homeX = bx,
                    homeY = pair.second,
                    maxHp = batHp,
                    hp = batHp,
                    attackCooldownSec = 1.5f,
                    patrolDir = if (pair.first > 155f) -1f else 1f
                )
            )
        }
        val karasuHp = HellEnemyKind.KARASU_TENGU.baseMaxHp * difficulty.mobHpMult
        val karasuX = safeGroundSpawnX(162f * tilePx + 16f, sec2Left, sec2Right)
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.KARASU_TENGU,
                sectionIndex = 2,
                minZoneX = sec2Left,
                maxZoneX = sec2Right,
                homeX = karasuX,
                homeY = floorSurfaceYAt(karasuX),
                maxHp = karasuHp,
                hp = karasuHp,
                attackCooldownSec = 1.4f,
                specialCooldownSec = 4.2f,
                patrolDir = 1f
            )
        )
        val yamaHp = HellEnemyKind.YAMABUSHI_TENGU.baseMaxHp * difficulty.mobHpMult
        val yamaX = safeGroundSpawnX(143f * tilePx + 16f, sec2Left, sec2Right)
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.YAMABUSHI_TENGU,
                sectionIndex = 2,
                minZoneX = sec2Left,
                maxZoneX = sec2Right,
                homeX = yamaX,
                homeY = floorSurfaceYAt(yamaX),
                maxHp = yamaHp,
                hp = yamaHp,
                attackCooldownSec = 1.7f,
                specialCooldownSec = 4.6f,
                patrolDir = -1f
            )
        )

        // ── SECTION 3 (Twilight Bridge, tx 104..125): BEBAS MOB untuk persiapan sebelum masuk Ruang Boss! ──

        // ── SECTION 4 (Demon Lord's Sanctum): RUANG KHUSUS BOSS DEMON LORD ──
        val bossX = (sec4Left + sec4Right) * 0.46f
        val bossY = floorSurfaceYAt(bossX)
        val bossMaxHp = HellEnemyKind.DEMON_LORD.baseMaxHp * difficulty.bossHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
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

        // Elite Guard Sec 4: Minotaur Warlord (tx 88)
        val warlordHp = HellEnemyKind.MINOTAUR_WARLORD.baseMaxHp * difficulty.mobHpMult
        val warlordX = safeGroundSpawnX(88f * tilePx + 16f, sec4Left, sec4Right)
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.MINOTAUR_WARLORD,
                sectionIndex = 4,
                minZoneX = sec4Left,
                maxZoneX = sec4Right,
                homeX = warlordX,
                homeY = floorSurfaceYAt(warlordX),
                maxHp = warlordHp,
                hp = warlordHp,
                attackCooldownSec = 1.8f,
                specialCooldownSec = 4.8f,
                patrolDir = -1f
            )
        )

        // ── SECTION 5 (Reaper's Citadel): LAST BOSS UNDEAD EXECUTIONER + 2 REAPER WRAITH SUMMON SLOTS ──
        val lastBossX = (sec5Left + sec5Right) * 0.45f
        val lastBossY = floorSurfaceYAt(lastBossX)
        val lastBossMaxHp = HellEnemyKind.UNDEAD_EXECUTIONER.baseMaxHp * difficulty.bossHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.UNDEAD_EXECUTIONER,
                sectionIndex = 5,
                minZoneX = sec5Left,
                maxZoneX = sec5Right,
                homeX = lastBossX,
                homeY = lastBossY,
                maxHp = lastBossMaxHp,
                hp = lastBossMaxHp,
                attackCooldownSec = 1.4f,
                specialCooldownSec = 3.8f,
                leapCooldownSec = 4.2f
            )
        )

        val wraithHp = HellEnemyKind.REAPER_WRAITH.baseMaxHp * difficulty.mobHpMult
        for (w in 0 until MAX_REAPER_WRAITHS) {
            enemies.add(
                HellEnemyEntity(
                    slotId = slot++,
                    kind = HellEnemyKind.REAPER_WRAITH,
                    sectionIndex = 5,
                    minZoneX = sec5Left,
                    maxZoneX = sec5Right,
                    homeX = lastBossX,
                    homeY = lastBossY - 56f,
                    maxHp = wraithHp,
                    hp = 0f,
                    aiState = HellEnemyAiState.DEAD,
                    respawnRemainingSec = 99_999f,
                    animElapsedMs = 5_000L,
                    isSummonedMinion = true
                )
            )
        }

        // ── SECTION 6 & 7 (Sky-Island Battleground, SKY_ISLAND_ROW = 11): Deck A, Deck B, & Frost Citadel Deck C ──
        val t = RealmLayout.TILE_SIZE.toFloat()
        val skyY = RealmLayout.SKY_ISLAND_ROW * t

        // Deck A (tx 152..195, sectionIndex = 6): Necromancer first near climb arrival (tx 187), Goblin (175), Mushroom (164)
        val deckALeft = 152f * t + 20f
        val deckARight = 195f * t - 20f
        val necroX = 187f * t + 16f
        val necroHp = HellEnemyKind.NECROMANCER.baseMaxHp * difficulty.mobHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.NECROMANCER,
                sectionIndex = 6,
                minZoneX = deckALeft,
                maxZoneX = deckARight,
                homeX = necroX,
                homeY = skyY,
                facingRight = true,
                maxHp = necroHp,
                hp = necroHp,
                attackCooldownSec = 1.6f,
                specialCooldownSec = 4.6f,
                patrolDir = -1f
            )
        )
        val goblinHp = HellEnemyKind.GOBLIN.baseMaxHp * difficulty.mobHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.GOBLIN,
                sectionIndex = 6,
                minZoneX = deckALeft,
                maxZoneX = deckARight,
                homeX = 175f * t + 16f,
                homeY = skyY,
                facingRight = true,
                maxHp = goblinHp,
                hp = goblinHp,
                attackCooldownSec = 1.2f,
                specialCooldownSec = 4.0f,
                patrolDir = 1f
            )
        )
        val mushHp = HellEnemyKind.MUSHROOM.baseMaxHp * difficulty.mobHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.MUSHROOM,
                sectionIndex = 6,
                minZoneX = deckALeft,
                maxZoneX = deckARight,
                homeX = 164f * t + 16f,
                homeY = skyY,
                facingRight = true,
                maxHp = mushHp,
                hp = mushHp,
                attackCooldownSec = 1.5f,
                specialCooldownSec = 4.5f,
                patrolDir = 1f
            )
        )
        // Slot 1 Skeleton minion panggilan Necromancer (tx 183, mulai DEAD hingga summon)
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.SKELETON,
                sectionIndex = 6,
                minZoneX = deckALeft,
                maxZoneX = deckARight,
                homeX = 183f * t + 16f,
                homeY = skyY,
                facingRight = true,
                maxHp = mobHp,
                hp = 0f,
                aiState = HellEnemyAiState.DEAD,
                respawnRemainingSec = 99_999f,
                animElapsedMs = 5_000L,
                isSummonedMinion = true
            )
        )

        // Deck B (tx 106..144, sectionIndex = 6): Minotaur (136), Gorgon (127), Gorgon Queen (119), Kitsune (112), Flying Eye (129)
        val deckBLeft = 106f * t + 20f
        val deckBRight = 144f * t - 20f
        val minoHp = HellEnemyKind.MINOTAUR.baseMaxHp * difficulty.mobHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.MINOTAUR,
                sectionIndex = 6,
                minZoneX = deckBLeft,
                maxZoneX = deckBRight,
                homeX = 136f * t + 16f,
                homeY = skyY,
                facingRight = true,
                maxHp = minoHp,
                hp = minoHp,
                attackCooldownSec = 1.5f,
                specialCooldownSec = 4.2f,
                patrolDir = -1f
            )
        )
        val gorgonHp = HellEnemyKind.GORGON.baseMaxHp * difficulty.mobHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.GORGON,
                sectionIndex = 6,
                minZoneX = deckBLeft,
                maxZoneX = deckBRight,
                homeX = 127f * t + 16f,
                homeY = skyY,
                facingRight = true,
                maxHp = gorgonHp,
                hp = gorgonHp,
                attackCooldownSec = 1.4f,
                specialCooldownSec = 4.4f,
                patrolDir = 1f
            )
        )
        val gorgonQueenHp = HellEnemyKind.GORGON_QUEEN.baseMaxHp * difficulty.mobHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.GORGON_QUEEN,
                sectionIndex = 6,
                minZoneX = deckBLeft,
                maxZoneX = deckBRight,
                homeX = 119f * t + 16f,
                homeY = skyY,
                facingRight = true,
                maxHp = gorgonQueenHp,
                hp = gorgonQueenHp,
                attackCooldownSec = 1.5f,
                specialCooldownSec = 4.0f,
                patrolDir = -1f
            )
        )
        val kitsuneHp = HellEnemyKind.KITSUNE.baseMaxHp * difficulty.mobHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.KITSUNE,
                sectionIndex = 6,
                minZoneX = deckBLeft,
                maxZoneX = deckBRight,
                homeX = 112f * t + 16f,
                homeY = skyY,
                facingRight = true,
                maxHp = kitsuneHp,
                hp = kitsuneHp,
                attackCooldownSec = 1.3f,
                specialCooldownSec = 4.0f,
                leapCooldownSec = 3.5f,
                patrolDir = 1f
            )
        )
        val eyeHp = HellEnemyKind.FLYING_EYE.baseMaxHp * difficulty.mobHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.FLYING_EYE,
                sectionIndex = 6,
                minZoneX = deckBLeft,
                maxZoneX = deckBRight,
                homeX = 129f * t + 16f,
                homeY = skyY - 58f,
                facingRight = true,
                maxHp = eyeHp,
                hp = eyeHp,
                attackCooldownSec = 1.6f,
                specialCooldownSec = 4.8f,
                patrolDir = -1f
            )
        )

        // Deck C — Frost Citadel (tx 42..97, zone 44..94, sectionIndex = 7): Boss Phase 3 FROST GUARDIAN (tx 64)
        val deckCLeft = 44f * t
        val deckCRight = 94f * t + t
        val frostHp = HellEnemyKind.FROST_GUARDIAN.baseMaxHp * difficulty.bossHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.FROST_GUARDIAN,
                sectionIndex = 7,
                minZoneX = deckCLeft,
                maxZoneX = deckCRight,
                homeX = 64f * t + 16f,
                homeY = skyY,
                facingRight = true,
                maxHp = frostHp,
                hp = frostHp,
                attackCooldownSec = 1.5f,
                specialCooldownSec = 3.8f,
                leapCooldownSec = 4.2f
            )
        )

        // Section 8 — Fallen King 1v1 Throne Chamber (tx 2..36, bounds tx 3..35, row 11): Boss Phase 4 FALLEN KING
        val throneMinX = (currentWorld?.fallenThroneLeftX ?: (2f * t)) + t
        val throneMaxX = (currentWorld?.fallenThroneRightX ?: (37f * t)) - t
        val throneY = currentWorld?.fallenThroneFloorY ?: skyY
        val kingMaxHp = HellEnemyKind.FALLEN_KING.baseMaxHp * difficulty.bossHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot++,
                kind = HellEnemyKind.FALLEN_KING,
                sectionIndex = 8,
                minZoneX = throneMinX,
                maxZoneX = throneMaxX,
                homeX = 18f * t + 16f,
                homeY = throneY,
                facingRight = true,
                maxHp = kingMaxHp,
                hp = kingMaxHp,
                attackCooldownSec = 1.4f,
                specialCooldownSec = 3.6f,
                leapCooldownSec = 4.2f
            )
        )
    }

    private data class EnemyTickOut(val gold: Int = 0, val trauma: Float = 0f)
    private data class PlayerHitResult(
        val hitCount: Int = 0,
        val anyCrit: Boolean = false,
        val anyBackstab: Boolean = false
    )

    /** Patroli & animasi ringan saat pemain berada di luar arena tempur (terlihat dari Bumi). */
    private fun stepAmbientPatrol(dt: Float) {
        for (i in enemies.indices) {
            val enemy = enemies[i]
            enemy.animElapsedMs += (dt * 1_000f).toLong().coerceAtLeast(1L)
            enemy.hurtFlashSec = (enemy.hurtFlashSec - dt).coerceAtLeast(0f)
            enemy.buffEnrageSec = (enemy.buffEnrageSec - dt).coerceAtLeast(0f)
            enemy.buffFortifySec = (enemy.buffFortifySec - dt).coerceAtLeast(0f)
            enemy.burnRemainingSec = (enemy.burnRemainingSec - dt).coerceAtLeast(0f)
            enemy.poisonRemainingSec = (enemy.poisonRemainingSec - dt).coerceAtLeast(0f)
            enemy.armorShredRemainingSec = (enemy.armorShredRemainingSec - dt).coerceAtLeast(0f)
            enemy.slowRemainingSec = (enemy.slowRemainingSec - dt).coerceAtLeast(0f)
            enemy.invulnerableSec = (enemy.invulnerableSec - dt).coerceAtLeast(0f)
            enemy.invulnTextCooldownSec = (enemy.invulnTextCooldownSec - dt).coerceAtLeast(0f)
            if (enemy.aiState == HellEnemyAiState.DEAD) {
                if (enemy.isSummonedMinion) continue
                enemy.respawnRemainingSec -= dt
                if (enemy.respawnRemainingSec <= 0f) {
                    if (enemy.kind == HellEnemyKind.EVIL_WIZARD && nextUnitFloat() > difficulty.wizardSpawnChance) {
                        enemy.respawnRemainingSec = difficulty.wizardRespawnSec * 0.5f
                    } else {
                        val hpMult = if (isBossKind(enemy.kind)) difficulty.bossHpMult else difficulty.mobHpMult
                        enemy.maxHp = enemy.kind.baseMaxHp * hpMult
                        enemy.hp = enemy.maxHp
                        enemy.x = enemy.homeX
                        enemy.y = enemy.homeY
                        enemy.vx = 0f
                        enemy.vy = 0f
                        enemy.isDisguisedChest = enemy.kind == HellEnemyKind.MIMIC
                        enemy.aiState = if (enemy.isDisguisedChest) HellEnemyAiState.IDLE else HellEnemyAiState.PATROL
                        enemy.phaseTwoTriggered = false
                        enemy.phaseThreeTriggered = false
                        enemy.summonedBossTriggered = false
                        enemy.invulnerableSec = 0f
                        enemy.invulnTextCooldownSec = 0f
                        enemy.bossAwakened = false
                        enemy.isProvoked = false
                        enemy.animElapsedMs = 0L
                    }
                }
                continue
            }
            // Pemulihan HP bertahap saat pemain kembali ke Bumi (tidak pernah instan penuh!)
            if (enemy.hp < enemy.maxHp) {
                val healPct = if (isBossKind(enemy.kind)) {
                    EARTH_RETURN_BOSS_HEAL_PCT_PER_SEC
                } else {
                    EARTH_RETURN_MOB_HEAL_PCT_PER_SEC
                }
                enemy.hp = (enemy.hp + enemy.maxHp * healPct * dt).coerceAtMost(enemy.maxHp)
                if (isBossKind(enemy.kind) && enemy.hp > 0.75f * enemy.maxHp) {
                    enemy.phaseTwoTriggered = false
                    enemy.phaseThreeTriggered = false
                    enemy.summonedBossTriggered = false
                    enemy.invulnerableSec = 0f
                }
            }
            enemy.isProvoked = false
            if (isBossKind(enemy.kind)) {
                enemy.bossAwakened = false
                enemy.aiState = HellEnemyAiState.IDLE
            } else if (enemy.kind == HellEnemyKind.MIMIC && enemy.isDisguisedChest) {
                enemy.aiState = HellEnemyAiState.IDLE
            } else {
                stepEnemyPatrol(enemy, dt)
                if (isFlyingKind(enemy.kind)) {
                    enemy.y = enemy.homeY + sin(enemy.animElapsedMs * 0.004).toFloat() * 10f
                    enemy.vy = 0f
                } else {
                    applyEnemyGravityAndSupport(enemy, dt)
                }
            }
        }
    }

    private fun stepEnemyPatrol(enemy: HellEnemyEntity, dt: Float) {
        enemy.aiState = HellEnemyAiState.PATROL
        val currentPlat = findSupportingPlatform(enemy.x, enemy.y)
        val patrolMinX = safePlatMinX(enemy, currentPlat)
        val patrolMaxX = safePlatMaxX(enemy, currentPlat)
        val stepX = enemy.patrolDir * (enemy.kind.moveSpeed * 0.42f) * dt
        if (currentPlat != null) {
            val left = patrolMinX + 4f
            val right = patrolMaxX - 4f
            if (right - left < 10f) {
                enemy.facingRight = enemy.patrolDir > 0f
                return
            }
            val candidateX = safeCoerceIn(enemy.x + stepX, patrolMinX, patrolMaxX)
            enemy.x = candidateX
            if (candidateX <= left) {
                enemy.patrolDir = 1f
            } else if (candidateX >= right) {
                enemy.patrolDir = -1f
            }
        } else {
            val leftBound = maxOf(patrolMinX + 4f, enemy.homeX - 90f)
            val rightBound = minOf(patrolMaxX - 4f, enemy.homeX + 90f)
            if (rightBound - leftBound < 10f) {
                enemy.facingRight = enemy.patrolDir > 0f
                return
            }
            val candidateX = safeCoerceIn(enemy.x + stepX, patrolMinX, patrolMaxX)
            if (enemy.sectionIndex < 6 && isReedPitAt(candidateX)) {
                enemy.patrolDir = if (enemy.patrolDir > 0f) -1f else 1f
            } else {
                enemy.x = candidateX
                if (enemy.x >= rightBound) {
                    enemy.patrolDir = -1f
                } else if (enemy.x <= leftBound) {
                    enemy.patrolDir = 1f
                }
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
        enemy.slowRemainingSec = (enemy.slowRemainingSec - dt).coerceAtLeast(0f)
        enemy.buffEnrageSec = (enemy.buffEnrageSec - dt).coerceAtLeast(0f)
        enemy.buffFortifySec = (enemy.buffFortifySec - dt).coerceAtLeast(0f)
        enemy.fortifyCooldownSec = (enemy.fortifyCooldownSec - dt).coerceAtLeast(0f)
        enemy.invulnTextCooldownSec = (enemy.invulnTextCooldownSec - dt).coerceAtLeast(0f)
        var invulnTrauma = 0f
        if (enemy.invulnerableSec > 0f) {
            enemy.invulnerableSec = (enemy.invulnerableSec - dt).coerceAtLeast(0f)
            if (enemy.invulnerableSec <= 0f && enemy.isAlive) {
                spawnFloatingText(
                    text = "SHIELD PECAH!",
                    x = enemy.x,
                    y = enemy.y - enemy.kind.heightPx - 18f,
                    colorArgb = 0xFFFFE066L,
                    isCrit = true
                )
                spawnVfx(
                    stripId = "hell_attack_glint",
                    x = enemy.x,
                    y = enemy.y - enemy.kind.heightPx * 0.5f,
                    scale = 1.90f,
                    facingRight = enemy.facingRight,
                    durationSec = 0.42f,
                    friendly = true
                )
                invulnTrauma = 0.18f
            }
        }

        if (enemy.aiState == HellEnemyAiState.DEAD) {
            if (enemy.isSummonedMinion) return EnemyTickOut()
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

        // Burn DoT (Hell Knight)
        if (enemy.burnRemainingSec > 0f) {
            enemy.burnRemainingSec = (enemy.burnRemainingSec - dt).coerceAtLeast(0f)
            enemy.burnTickAccumSec += dt
            if (enemy.burnTickAccumSec >= 0.75f) {
                enemy.burnTickAccumSec = 0f
                if (!blockDamageIfInvulnerable(enemy)) {
                    val burnDmg = 28f * (if (enemy.armorShredRemainingSec > 0f) 1.25f else 1f)
                    enemy.hp -= burnDmg
                    spawnFloatingText(
                        "-${burnDmg.roundToInt()} BURN",
                        enemy.x,
                        enemy.y - enemy.kind.heightPx,
                        0xFFFF9A44L
                    )
                    if (enemy.hp <= 0f) {
                        return handleEnemyDeath(enemy)
                    }
                }
            }
        }

        // Poison DoT (NightBorne Hex)
        if (enemy.poisonRemainingSec > 0f) {
            enemy.poisonRemainingSec = (enemy.poisonRemainingSec - dt).coerceAtLeast(0f)
            enemy.poisonTickAccumSec += dt
            if (enemy.poisonTickAccumSec >= 0.65f) {
                enemy.poisonTickAccumSec = 0f
                if (!blockDamageIfInvulnerable(enemy)) {
                    val poisonDmg = (26f + enemy.maxHp * 0.015f).coerceAtMost(75f) *
                        (if (enemy.armorShredRemainingSec > 0f) 1.25f else 1f)
                    enemy.hp -= poisonDmg
                    spawnFloatingText(
                        "-${poisonDmg.roundToInt()} HEX",
                        enemy.x,
                        enemy.y - enemy.kind.heightPx + 4f,
                        0xFF9DF06AL
                    )
                    if (enemy.hp <= 0f) {
                        return handleEnemyDeath(enemy)
                    }
                }
            }
        }

        if (enemy.knockbackTimeSec > 0f) {
            enemy.knockbackTimeSec = (enemy.knockbackTimeSec - dt).coerceAtLeast(0f)
            val nextX = safeCoerceIn(enemy.x + enemy.knockbackVx * dt, enemy.minZoneX, enemy.maxZoneX)
            val groundedOnFloor = abs(enemy.y - enemyFloorSurfaceYAt(enemy, enemy.x)) <= 3f && enemy.vy >= 0f
            if (groundedOnFloor && enemy.sectionIndex < 6 && isReedPitAt(nextX)) {
                enemy.knockbackVx = 0f
            } else {
                enemy.x = nextX
            }
            enemy.knockbackVx *= (1f - 3.6f * dt).coerceIn(0.45f, 1f)
            if (enemy.knockbackTimeSec <= 0f) enemy.knockbackVx = 0f
        }

        if (enemy.stunRemainingSec > 0f) {
            enemy.stunRemainingSec = (enemy.stunRemainingSec - dt).coerceAtLeast(0f)
            enemy.aiState = HellEnemyAiState.HURT
            if (!isFlyingKind(enemy.kind) &&
                enemy.aiState != HellEnemyAiState.JUMPING &&
                enemy.aiState != HellEnemyAiState.BLINK
            ) {
                applyEnemyGravityAndSupport(enemy, dt)
            }
            return EnemyTickOut()
        }

        enemy.attackCooldownSec = (enemy.attackCooldownSec - dt).coerceAtLeast(0f)
        enemy.specialCooldownSec = (enemy.specialCooldownSec - dt).coerceAtLeast(0f)
        enemy.leapCooldownSec = (enemy.leapCooldownSec - dt).coerceAtLeast(0f)

        var trauma = invulnTrauma
        val sameSection = (playerSectionIndex == enemy.sectionIndex)
        val dx = playerX - enemy.x
        val dy = playerY - enemy.y
        val dist = hypot(dx, dy)

        // Mimic menyamar sebagai peti harta karun hingga pemain mendekat < 96 px atau menyerangnya!
        if (enemy.kind == HellEnemyKind.MIMIC && enemy.isDisguisedChest) {
            if (sameSection && dist < MIMIC_WAKE_DIST_PX) {
                wakeDisguisedMimic(enemy, dx)
                trauma = 0.14f
            } else {
                enemy.aiState = HellEnemyAiState.IDLE
                applyEnemyGravityAndSupport(enemy, dt)
                return EnemyTickOut()
            }
        }

        val engageDist = when (enemy.kind) {
            HellEnemyKind.SKELETON -> SKELETON_ENGAGE_DIST_PX
            HellEnemyKind.FIRE_WORM -> FIRE_WORM_ENGAGE_DIST_PX
            HellEnemyKind.MIMIC -> MIMIC_WAKE_DIST_PX
            HellEnemyKind.EVIL_WIZARD -> WIZARD_ENGAGE_DIST_PX
            HellEnemyKind.DEMON_LORD -> BOSS_ENGAGE_DIST_PX
            HellEnemyKind.UNDEAD_EXECUTIONER -> LAST_BOSS_ENGAGE_DIST_PX
            HellEnemyKind.REAPER_WRAITH -> 520f
            HellEnemyKind.NECROMANCER -> NECROMANCER_ENGAGE_DIST_PX
            HellEnemyKind.GOBLIN -> GOBLIN_ENGAGE_DIST_PX
            HellEnemyKind.MUSHROOM -> MUSHROOM_ENGAGE_DIST_PX
            HellEnemyKind.FLYING_EYE -> FLYING_EYE_ENGAGE_DIST_PX
            HellEnemyKind.MINOTAUR -> MINOTAUR_ENGAGE_DIST_PX
            HellEnemyKind.GORGON -> GORGON_ENGAGE_DIST_PX
            HellEnemyKind.KITSUNE -> KITSUNE_ENGAGE_DIST_PX
            HellEnemyKind.FROST_GUARDIAN -> FROST_GUARDIAN_ENGAGE_DIST_PX
            HellEnemyKind.SLIME -> SLIME_ENGAGE_DIST_PX
            HellEnemyKind.BAT -> BAT_ENGAGE_DIST_PX
            HellEnemyKind.RAT -> RAT_ENGAGE_DIST_PX
            HellEnemyKind.KARASU_TENGU -> TENGU_ENGAGE_DIST_PX
            HellEnemyKind.YAMABUSHI_TENGU -> TENGU_ENGAGE_DIST_PX
            HellEnemyKind.FALLEN_KING -> FALLEN_KING_ENGAGE_DIST_PX
            HellEnemyKind.MINOTAUR_WARLORD -> MINOTAUR_WARLORD_ENGAGE_DIST_PX
            HellEnemyKind.GORGON_QUEEN -> GORGON_QUEEN_ENGAGE_DIST_PX
        }
        val disengageDist = when (enemy.kind) {
            HellEnemyKind.SKELETON, HellEnemyKind.GOBLIN, HellEnemyKind.MUSHROOM, HellEnemyKind.SLIME, HellEnemyKind.RAT -> 310f
            HellEnemyKind.FIRE_WORM, HellEnemyKind.NECROMANCER -> FIRE_WORM_DISENGAGE_DIST_PX
            HellEnemyKind.MIMIC, HellEnemyKind.MINOTAUR, HellEnemyKind.GORGON, HellEnemyKind.KITSUNE,
            HellEnemyKind.KARASU_TENGU, HellEnemyKind.YAMABUSHI_TENGU, HellEnemyKind.GORGON_QUEEN -> 400f
            HellEnemyKind.EVIL_WIZARD, HellEnemyKind.FLYING_EYE, HellEnemyKind.BAT -> 420f
            HellEnemyKind.DEMON_LORD,
            HellEnemyKind.UNDEAD_EXECUTIONER,
            HellEnemyKind.FROST_GUARDIAN,
            HellEnemyKind.FALLEN_KING -> 760f
            HellEnemyKind.MINOTAUR_WARLORD -> 520f
            HellEnemyKind.REAPER_WRAITH -> 760f
        }

        if (isBossKind(enemy.kind)) {
            if (!sameSection) {
                enemy.bossAwakened = false
                enemy.isProvoked = false
                enemy.closePressureSec = 0f
            } else if (!enemy.bossAwakened && (dist <= engageDist || enemy.isProvoked)) {
                enemy.bossAwakened = true
                enemy.isProvoked = true
                tickBossRoar = true
                spawnVfx("hell_boss_roar_wave", enemy.x, enemy.y - 68f, 1.90f, enemy.facingRight, 0.78f, friendly = false)
                val awakenMsg = when (enemy.kind) {
                    HellEnemyKind.UNDEAD_EXECUTIONER -> "THE EXECUTIONER RISES!"
                    HellEnemyKind.FROST_GUARDIAN -> "FROST GUARDIAN AWAKENS!"
                    HellEnemyKind.FALLEN_KING -> "FALLEN KING · 1v1 DUEL TERSEGEL!"
                    else -> "DEMON LORD AWAKENS!"
                }
                val awakenCol = when (enemy.kind) {
                    HellEnemyKind.UNDEAD_EXECUTIONER -> 0xFF7CE8FFL
                    HellEnemyKind.FROST_GUARDIAN -> 0xFF70D8FFL
                    HellEnemyKind.FALLEN_KING -> 0xFFFFD24CL
                    else -> 0xFFFF7A42L
                }
                if (enemy.kind == HellEnemyKind.FROST_GUARDIAN) {
                    spawnVfx("frost_ice_wall", enemy.x, enemy.y - 24f, 1.55f, enemy.facingRight, 0.75f, friendly = false)
                } else if (enemy.kind == HellEnemyKind.FALLEN_KING) {
                    spawnVfx(
                        "holy_vfx_02_pillar",
                        enemy.x,
                        enemy.y - 46f,
                        1.75f,
                        enemy.facingRight,
                        0.80f,
                        friendly = false
                    )
                }
                spawnFloatingText(awakenMsg, enemy.x, enemy.y - 134f, awakenCol, isCrit = true)
                trauma = 0.38f
            }
        } else {
            if (!sameSection || dist > disengageDist) {
                enemy.isProvoked = false
            } else if (dist <= engageDist || enemy.isSummonedMinion) {
                enemy.isProvoked = true
            }
        }

        if (isBossKind(enemy.kind) && enemy.bossAwakened && dist < 118f) {
            enemy.closePressureSec += dt
        } else {
            enemy.closePressureSec = (enemy.closePressureSec - dt * 1.4f).coerceAtLeast(0f)
        }

        // Phase 2 Universal (ALL 4 Main Bosses @ <= 50% HP): Invulnerable Shield (12-20s) + Summon + Enrage + Nova
        if (isBossKind(enemy.kind) &&
            !enemy.isSummonedBossAlly &&
            enemy.bossAwakened &&
            !enemy.phaseTwoTriggered &&
            enemy.hp > 0f &&
            enemy.hp <= enemy.maxHp * 0.50f
        ) {
            trauma = maxOf(trauma, triggerBossPhaseTwo(enemy, playerX))
        }

        // Phase III Blizzard Burst Frost Guardian (<= 30% HP)
        if (enemy.kind == HellEnemyKind.FROST_GUARDIAN &&
            !enemy.isSummonedBossAlly &&
            enemy.bossAwakened &&
            !enemy.phaseThreeTriggered &&
            enemy.hp > 0f &&
            enemy.hp <= enemy.maxHp * 0.30f
        ) {
            enemy.phaseTwoTriggered = true
            enemy.phaseThreeTriggered = true
            enemy.enrageTriggered = true
            enemy.buffEnrageSec = 999f
            enemy.comboFollowUpCharges = 3
            enemy.attackCooldownSec = minOf(enemy.attackCooldownSec, 0.25f)
            tickBossRoar = true
            tickBossSlam = true
            tickBuffApplied = true
            spawnVfx("status_monster_enrage", enemy.x, enemy.y - enemy.kind.heightPx * 0.5f, 2.05f, enemy.facingRight, 1.0f, friendly = false)
            spawnVfx("jorm_storm_field", enemy.x, enemy.y - 54f, 1.95f, enemy.facingRight, 1.15f, friendly = false)
            for (offset in floatArrayOf(-110f, 0f, 110f)) {
                val bx = safeCoerceIn(playerX + offset, enemy.minZoneX, enemy.maxZoneX)
                spawnVfx(
                    stripId = "frost_ice_wall",
                    x = bx,
                    y = enemy.y - 24f,
                    scale = 1.68f,
                    facingRight = offset >= 0f,
                    durationSec = 1.10f,
                    friendly = false,
                    damage = enemy.kind.baseContactDmg * 0.65f * difficulty.enemyDmgMult,
                    hitRadius = 52f,
                    delayBeforeHitSec = 0.26f,
                    knockbackForceX = 360f,
                    knockbackForceY = -225f,
                    inflictHeroDebuffMask = HERO_DEBUFF_SLOW or HERO_DEBUFF_CURSE
                )
            }
            spawnFloatingText("FROST PHASE III!", enemy.x, enemy.y - 148f, 0xFFA6F2FFL, isCrit = true)
            trauma = maxOf(trauma, 0.52f)
        }

        // Fallen King 30% HP Royal Decree: memanggil 1 Boss sebelumnya sebagai sekutu di Ruang Tahta 1v1!
        if (enemy.kind == HellEnemyKind.FALLEN_KING &&
            !enemy.isSummonedBossAlly &&
            enemy.bossAwakened &&
            !enemy.summonedBossTriggered &&
            enemy.hp > 0f &&
            enemy.hp <= enemy.maxHp * 0.30f
        ) {
            trauma = maxOf(trauma, triggerFallenKingRoyalDecree(enemy))
        }

        // Mob / Elite ENRAGED (< 45% HP sekali)
        if (!isBossKind(enemy.kind) &&
            !isFlyingKind(enemy.kind) &&
            !enemy.enrageTriggered &&
            enemy.hp > 0f &&
            enemy.hp < enemy.maxHp * 0.45f
        ) {
            enemy.enrageTriggered = true
            enemy.buffEnrageSec = 8.0f
            tickBuffApplied = true
            spawnVfx("status_monster_enrage", enemy.x, enemy.y - enemy.kind.heightPx * 0.5f, 1.35f, enemy.facingRight, 0.72f, friendly = false)
            spawnFloatingText("ENRAGED!", enemy.x, enemy.y - enemy.kind.heightPx - 14f, 0xFFFF5260L, isCrit = true)
        }

        // Monster FORTIFY (Evil Wizard / Mimic / Undead Executioner / Necromancer / Minotaur) saat engaged
        val canFortify = enemy.kind == HellEnemyKind.EVIL_WIZARD ||
            enemy.kind == HellEnemyKind.MIMIC ||
            enemy.kind == HellEnemyKind.UNDEAD_EXECUTIONER ||
            enemy.kind == HellEnemyKind.NECROMANCER ||
            enemy.kind == HellEnemyKind.MINOTAUR ||
            enemy.kind == HellEnemyKind.FALLEN_KING ||
            enemy.kind == HellEnemyKind.MINOTAUR_WARLORD ||
            enemy.kind == HellEnemyKind.GORGON_QUEEN
        if (canFortify &&
            sameSection &&
            (enemy.isProvoked || enemy.bossAwakened) &&
            enemy.invulnerableSec <= 0f &&
            enemy.buffFortifySec <= 0f &&
            enemy.armorShredRemainingSec <= 0f &&
            enemy.fortifyCooldownSec <= 0f
        ) {
            enemy.buffFortifySec = 5.0f
            enemy.fortifyCooldownSec = 13.0f
            tickBuffApplied = true
            spawnVfx(
                stripId = "status_buff_aura",
                x = enemy.x,
                y = enemy.y - enemy.kind.heightPx * 0.5f,
                scale = if (isBossKind(enemy.kind)) 1.75f else 1.25f,
                facingRight = enemy.facingRight,
                durationSec = 0.68f,
                friendly = false
            )
            spawnFloatingText("FORTIFY!", enemy.x, enemy.y - enemy.kind.heightPx - 14f, 0xFF7CE8FFL, isCrit = true)
        }

        when (enemy.aiState) {
            HellEnemyAiState.OPENING -> {
                enemy.stateTimerSec -= dt
                if (enemy.stateTimerSec <= 0f) {
                    enemy.aiState = HellEnemyAiState.TRANSFORM
                    enemy.stateTimerSec = 0.52f
                    enemy.animElapsedMs = 0L
                }
            }

            HellEnemyAiState.TRANSFORM -> {
                enemy.stateTimerSec -= dt
                if (enemy.stateTimerSec <= 0f) {
                    enemy.aiState = HellEnemyAiState.CHASE
                    enemy.animElapsedMs = 0L
                    enemy.attackCooldownSec = 0.35f
                }
            }

            HellEnemyAiState.SUMMON -> {
                enemy.stateTimerSec -= dt
                if (!enemy.hasDealtAttackHit && enemy.stateTimerSec <= 0.25f) {
                    enemy.hasDealtAttackHit = true
                    if (enemy.kind == HellEnemyKind.NECROMANCER) {
                        summonNecroMinion(enemy)
                    } else {
                        summonReaperWraiths(enemy, maxToSpawn = 2)
                    }
                    trauma = maxOf(trauma, 0.24f)
                }
                if (enemy.stateTimerSec <= 0f) {
                    enemy.aiState = HellEnemyAiState.CHASE
                    enemy.animElapsedMs = 0L
                }
            }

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
                val arcHeight = if (isBossKind(enemy.kind)) 118f else 66f
                enemy.x = enemy.leapStartX + (enemy.leapTargetX - enemy.leapStartX) * u
                enemy.y = enemy.leapStartY + (enemy.leapTargetY - enemy.leapStartY) * u - sin(u * PI).toFloat() * arcHeight
                enemy.vy = if (u < 0.5f) -220f else 220f
                if (u >= 1f) {
                    enemy.x = enemy.leapTargetX
                    enemy.y = enemy.leapTargetY
                    enemy.vy = 0f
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
                            damage = enemy.kind.baseContactDmg * 0.55f * difficulty.enemyDmgMult,
                            hitRadius = 102f,
                            knockbackForceX = 390f,
                            knockbackForceY = -240f,
                            inflictHeroDebuffMask = HERO_DEBUFF_BURN or HERO_DEBUFF_SLOW
                        )
                        if (enemy.phaseTwoTriggered && hypot(playerX - enemy.x, playerY - enemy.y) < 175f) {
                            enemy.attackCooldownSec = 0.25f
                            enemy.comboFollowUpCharges = 1
                        }
                        trauma = maxOf(trauma, 0.38f)
                    } else if (enemy.kind == HellEnemyKind.FALLEN_KING) {
                        // Crownbreaker Leap Slam landing shockwaves!
                        val dmgMult = difficulty.enemyDmgMult * (if (enemy.buffEnrageSec > 0f) 1.25f else 1.0f)
                        tickBossSlam = true
                        spawnVfx(
                            stripId = "king_heavy_cleave",
                            x = enemy.x,
                            y = enemy.y - 36f,
                            scale = 1.95f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.64f,
                            friendly = false,
                            damage = enemy.kind.baseContactDmg * 0.85f * dmgMult,
                            hitRadius = 112f,
                            knockbackForceX = 410f,
                            knockbackForceY = -255f,
                            inflictHeroDebuffMask = HERO_DEBUFF_CURSE or HERO_DEBUFF_SLOW
                        )
                        for (waveDir in floatArrayOf(-1f, 1f)) {
                            spawnVfx(
                                stripId = "slash_wave_gold",
                                x = enemy.x + waveDir * 28f,
                                y = enemy.y - 26f,
                                scale = 1.40f,
                                facingRight = waveDir > 0f,
                                durationSec = 1.15f,
                                friendly = false,
                                vx = waveDir * 265f,
                                damage = enemy.kind.baseContactDmg * 0.62f * dmgMult,
                                hitRadius = 42f,
                                knockbackForceX = 320f,
                                knockbackForceY = -205f,
                                inflictHeroDebuffMask = HERO_DEBUFF_CURSE
                            )
                        }
                        spawnFloatingText("CROWNBREAKER!", enemy.x, enemy.y - 122f, 0xFFFFD24CL, isCrit = true)
                        trauma = maxOf(trauma, 0.44f)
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
                    enemy.facingRight = playerX >= enemy.x
                    enemy.animElapsedMs = 0L
                    enemy.attackCooldownSec = if (enemy.kind == HellEnemyKind.UNDEAD_EXECUTIONER) 0.12f else minOf(enemy.attackCooldownSec, 0.55f)
                    if (enemy.kind == HellEnemyKind.UNDEAD_EXECUTIONER && enemy.phaseTwoTriggered) {
                        enemy.comboFollowUpCharges = maxOf(enemy.comboFollowUpCharges, 1)
                    }
                }
            }

            HellEnemyAiState.TELEGRAPH -> {
                enemy.facingRight = dx >= 0f
                enemy.stateTimerSec -= dt
                if (enemy.stateTimerSec <= 0f) {
                    when (enemy.activeSkillIndex) {
                        99 -> {
                            enemy.aiState = HellEnemyAiState.JUMPING
                            enemy.stateTimerSec = 0f
                            enemy.leapStartX = enemy.x
                            enemy.leapStartY = enemy.y
                            enemy.leapDurationSec = if (isBossKind(enemy.kind)) 0.66f else 0.50f
                        }
                        98 -> {
                            enemy.aiState = HellEnemyAiState.SUMMON
                            enemy.animElapsedMs = 0L
                            enemy.hasDealtAttackHit = false
                            enemy.stateTimerSec = 0.46f
                        }
                        else -> {
                            enemy.aiState = HellEnemyAiState.ATTACK
                            if (enemy.kind != HellEnemyKind.FALLEN_KING || enemy.activeSkillIndex != 0) {
                                enemy.attackVariant = (enemy.attackVariant + 1) % 3
                            }
                            enemy.animElapsedMs = 0L
                            enemy.hasDealtAttackHit = false
                            enemy.stateTimerSec = when (enemy.kind) {
                                HellEnemyKind.SKELETON, HellEnemyKind.FIRE_WORM -> 0.85f
                                HellEnemyKind.MIMIC -> 0.78f
                                HellEnemyKind.EVIL_WIZARD, HellEnemyKind.NECROMANCER -> 0.72f
                                HellEnemyKind.DEMON_LORD -> 1.00f
                                HellEnemyKind.UNDEAD_EXECUTIONER -> 0.86f
                                HellEnemyKind.FROST_GUARDIAN -> 0.94f
                                HellEnemyKind.REAPER_WRAITH -> 0.45f
                                HellEnemyKind.GOBLIN -> 0.62f
                                HellEnemyKind.MUSHROOM -> 0.78f
                                HellEnemyKind.FLYING_EYE -> 0.64f
                                HellEnemyKind.MINOTAUR -> 0.76f
                                HellEnemyKind.GORGON, HellEnemyKind.GORGON_QUEEN -> 0.80f
                                HellEnemyKind.KITSUNE -> 0.68f
                                HellEnemyKind.SLIME -> 0.82f
                                HellEnemyKind.BAT -> 0.62f
                                HellEnemyKind.RAT -> 0.58f
                                HellEnemyKind.KARASU_TENGU -> 0.64f
                                HellEnemyKind.YAMABUSHI_TENGU -> 0.74f
                                HellEnemyKind.FALLEN_KING -> 0.76f
                                HellEnemyKind.MINOTAUR_WARLORD -> 0.82f
                            }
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
                val engaged = if (isBossKind(enemy.kind)) {
                    sameSection && enemy.bossAwakened
                } else {
                    sameSection && enemy.isProvoked
                }
                if (!engaged) {
                    if (isBossKind(enemy.kind)) {
                        enemy.aiState = HellEnemyAiState.IDLE
                        enemy.facingRight = dx >= 0f
                    } else if (enemy.kind == HellEnemyKind.REAPER_WRAITH) {
                        enemy.aiState = HellEnemyAiState.IDLE
                    } else {
                        stepEnemyPatrol(enemy, dt)
                        if (isFlyingKind(enemy.kind) && enemy.kind != HellEnemyKind.REAPER_WRAITH) {
                            enemy.y = enemy.homeY + sin(enemy.animElapsedMs * 0.004).toFloat() * 10f
                        }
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

        // Gravitasi nyata & cek pijakan platform (kecuali entitas melayang & JUMPING/BLINK)
        if (!isFlyingKind(enemy.kind) &&
            enemy.aiState != HellEnemyAiState.JUMPING &&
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

    private fun wakeDisguisedMimic(enemy: HellEnemyEntity, dx: Float) {
        enemy.isDisguisedChest = false
        enemy.isProvoked = true
        enemy.facingRight = dx >= 0f
        enemy.aiState = HellEnemyAiState.OPENING
        enemy.stateTimerSec = 0.46f
        enemy.animElapsedMs = 0L
        spawnFloatingText("IT'S A MIMIC!", enemy.x, enemy.y - 64f, 0xFFFF7A42L, isCrit = true)
    }

    private fun summonReaperWraiths(boss: HellEnemyEntity, maxToSpawn: Int) {
        var spawned = 0
        val wraithHp = HellEnemyKind.REAPER_WRAITH.baseMaxHp * difficulty.mobHpMult
        for (i in enemies.indices) {
            val w = enemies[i]
            if (w.kind != HellEnemyKind.REAPER_WRAITH || w.sectionIndex != boss.sectionIndex || w.isAlive) continue
            val sideOffset = if (spawned % 2 == 0) -64f else 64f
            w.maxHp = wraithHp
            w.hp = wraithHp
            w.x = safeCoerceIn(boss.x + sideOffset, boss.minZoneX, boss.maxZoneX)
            w.y = boss.y - 54f
            w.vx = 0f
            w.vy = 0f
            w.aiState = HellEnemyAiState.REACT
            w.stateTimerSec = 0.50f
            w.animElapsedMs = 0L
            w.isProvoked = true
            w.attackCooldownSec = 1.2f
            spawnVfx("dark_vfx_02_phantom", w.x, w.y - 16f, 1.3f, true, 0.55f, friendly = false)
            spawned++
            if (spawned >= maxToSpawn) break
        }
        if (spawned > 0) {
            spawnFloatingText("SUMMON WRAITHS!", boss.x, boss.y - 128f, 0xFF7CE8FFL, isCrit = true)
        }
    }

    private fun blockDamageIfInvulnerable(enemy: HellEnemyEntity): Boolean {
        if (enemy.invulnerableSec <= 0f) return false
        if (enemy.invulnTextCooldownSec <= 0f) {
            enemy.invulnTextCooldownSec = 0.45f
            spawnFloatingText(
                text = "KEBAL!",
                x = enemy.x,
                y = enemy.y - enemy.kind.heightPx - 12f,
                colorArgb = 0xFFFFD24CL,
                isCrit = true
            )
            spawnVfx(
                stripId = "hell_attack_glint",
                x = enemy.x,
                y = enemy.y - enemy.kind.heightPx * 0.5f,
                scale = 1.25f,
                facingRight = enemy.facingRight,
                durationSec = 0.25f,
                friendly = true
            )
        }
        return true
    }

    private fun allocateDynamicSlotId(): Int {
        for (candidate in DYNAMIC_SUMMON_SLOT_BASE..63) {
            var used = false
            for (i in enemies.indices) {
                if (enemies[i].slotId == candidate) {
                    used = true
                    break
                }
            }
            if (used) continue
            for (i in pendingDynamicSpawns.indices) {
                if (pendingDynamicSpawns[i].slotId == candidate) {
                    used = true
                    break
                }
            }
            if (!used) return candidate
        }
        return -1
    }

    private fun queuePhaseSummon(
        boss: HellEnemyEntity,
        kind: HellEnemyKind,
        offsetX: Float,
        offsetY: Float = 0f,
        isBossAlly: Boolean = false
    ) {
        val slotId = allocateDynamicSlotId()
        if (slotId < 0) return
        val spawnX = safeCoerceIn(boss.x + offsetX, boss.minZoneX, boss.maxZoneX)
        val spawnY = if (isFlyingKind(kind)) boss.homeY - 56f + offsetY else boss.homeY + offsetY
        val maxHp = if (isBossAlly) {
            kind.baseMaxHp * difficulty.bossHpMult * 0.45f
        } else {
            kind.baseMaxHp * difficulty.mobHpMult
        }
        pendingDynamicSpawns.add(
            HellEnemyEntity(
                slotId = slotId,
                kind = kind,
                sectionIndex = boss.sectionIndex,
                minZoneX = boss.minZoneX,
                maxZoneX = boss.maxZoneX,
                homeX = spawnX,
                homeY = spawnY,
                x = spawnX,
                y = spawnY,
                facingRight = boss.facingRight,
                maxHp = maxHp,
                hp = maxHp,
                aiState = if (isBossAlly) HellEnemyAiState.CHASE else HellEnemyAiState.REACT,
                stateTimerSec = 0.45f,
                attackCooldownSec = 1.2f,
                specialCooldownSec = 3.8f,
                leapCooldownSec = 4.0f,
                isSummonedMinion = true,
                isSummonedBossAlly = isBossAlly,
                phaseTwoTriggered = isBossAlly,
                phaseThreeTriggered = isBossAlly,
                bossAwakened = isBossAlly,
                isProvoked = true
            )
        )
        spawnVfx(
            stripId = if (isBossAlly) "hell_void_rift" else "dark_vfx_02_phantom",
            x = spawnX,
            y = spawnY - (if (isBossAlly) 56f else 28f),
            scale = if (isBossAlly) 2.0f else 1.40f,
            facingRight = boss.facingRight,
            durationSec = if (isBossAlly) 0.90f else 0.56f,
            friendly = false
        )
    }

    private fun flushDynamicSummons() {
        if (pendingCleanupDynamicSummons) {
            pendingCleanupDynamicSummons = false
            for (i in enemies.size - 1 downTo 0) {
                val e = enemies[i]
                if (e.slotId >= DYNAMIC_SUMMON_SLOT_BASE && !e.isAlive) {
                    enemies.removeAt(i)
                }
            }
        }
        if (pendingDynamicSpawns.isNotEmpty()) {
            for (i in pendingDynamicSpawns.indices) {
                enemies.add(pendingDynamicSpawns[i])
            }
            pendingDynamicSpawns.clear()
        }
    }

    private fun markDynamicSummonsDeadInSection(sectionIndex: Int) {
        for (i in enemies.indices) {
            val e = enemies[i]
            if (e.slotId >= DYNAMIC_SUMMON_SLOT_BASE &&
                (e.sectionIndex == sectionIndex || (sectionIndex == 8 && e.isSummonedBossAlly))
            ) {
                e.hp = 0f
                e.aiState = HellEnemyAiState.DEAD
                e.animElapsedMs = 0L
                e.respawnRemainingSec = 99_999f
                pendingCleanupDynamicSummons = true
            }
        }
    }

    private fun clearDynamicSummonsAndResetThrone() {
        pendingDynamicSpawns.clear()
        pendingCleanupDynamicSummons = false
        for (i in enemies.size - 1 downTo 0) {
            val e = enemies[i]
            if (e.slotId >= DYNAMIC_SUMMON_SLOT_BASE) {
                enemies.removeAt(i)
            } else if (e.kind == HellEnemyKind.FALLEN_KING && e.isAlive) {
                e.invulnerableSec = 0f
                e.invulnTextCooldownSec = 0f
                e.summonedBossTriggered = false
                e.phaseThreeTriggered = false
            } else if (isBossKind(e.kind)) {
                e.invulnerableSec = 0f
                e.invulnTextCooldownSec = 0f
            }
        }
    }

    private fun triggerBossPhaseTwo(enemy: HellEnemyEntity, playerX: Float): Float {
        enemy.phaseTwoTriggered = true
        enemy.enrageTriggered = true
        enemy.buffEnrageSec = 999f
        enemy.comboFollowUpCharges = 2
        enemy.attackCooldownSec = minOf(enemy.attackCooldownSec, 0.35f)
        enemy.invulnTextCooldownSec = 0f
        tickBossRoar = true
        tickBossSlam = true
        tickBuffApplied = true
        val dmgMult = difficulty.enemyDmgMult
        spawnVfx(
            stripId = "status_monster_enrage",
            x = enemy.x,
            y = enemy.y - enemy.kind.heightPx * 0.5f,
            scale = 1.95f,
            facingRight = enemy.facingRight,
            durationSec = 0.95f,
            friendly = false
        )
        spawnVfx(
            stripId = "hell_boss_roar_wave",
            x = enemy.x,
            y = enemy.y - 68f,
            scale = 2.05f,
            facingRight = enemy.facingRight,
            durationSec = 0.85f,
            friendly = false
        )
        return when (enemy.kind) {
            HellEnemyKind.DEMON_LORD -> {
                enemy.invulnerableSec = 12f
                spawnFloatingText("DEMON LORD · PHASE 2 — KEBAL 12s!", enemy.x, enemy.y - 140f, 0xFFFF5260L, true)
                queuePhaseSummon(enemy, HellEnemyKind.FIRE_WORM, -76f)
                queuePhaseSummon(enemy, HellEnemyKind.SKELETON, 76f)
                spawnVfx(
                    stripId = "levi_fire_nova",
                    x = enemy.x,
                    y = enemy.y - 10f,
                    scale = 2.25f,
                    facingRight = enemy.facingRight,
                    durationSec = 0.78f,
                    friendly = false,
                    damage = enemy.kind.baseContactDmg * 0.72f * dmgMult,
                    hitRadius = 124f,
                    knockbackForceX = 410f,
                    knockbackForceY = -250f,
                    inflictHeroDebuffMask = HERO_DEBUFF_BURN or HERO_DEBUFF_SLOW
                )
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
                        damage = enemy.kind.baseContactDmg * 0.40f * dmgMult,
                        hitRadius = 42f,
                        inflictHeroDebuffMask = HERO_DEBUFF_BURN
                    )
                }
                0.48f
            }

            HellEnemyKind.UNDEAD_EXECUTIONER -> {
                enemy.invulnerableSec = 15f
                spawnFloatingText("EXECUTIONER · PHASE 2 — KEBAL 15s!", enemy.x, enemy.y - 140f, 0xFF7CE8FFL, true)
                summonReaperWraiths(enemy, maxToSpawn = 2)
                spawnVfx(
                    stripId = "hell_void_implosion",
                    x = enemy.x,
                    y = enemy.y - 46f,
                    scale = 2.20f,
                    facingRight = enemy.facingRight,
                    durationSec = 0.80f,
                    friendly = false,
                    damage = enemy.kind.baseContactDmg * 0.68f * dmgMult,
                    hitRadius = 120f,
                    knockbackForceX = 390f,
                    knockbackForceY = -235f,
                    inflictHeroDebuffMask = HERO_DEBUFF_CURSE or HERO_DEBUFF_SLOW
                )
                for (vxDir in floatArrayOf(-1f, 1f)) {
                    for (vySpread in floatArrayOf(-46f, 0f)) {
                        spawnVfx(
                            stripId = "hell_shadow_bolt",
                            x = enemy.x + vxDir * 24f,
                            y = enemy.y - 52f,
                            scale = 1.45f,
                            facingRight = vxDir > 0f,
                            durationSec = 1.6f,
                            friendly = false,
                            vx = vxDir * 225f,
                            vy = vySpread,
                            damage = enemy.kind.baseContactDmg * 0.52f * dmgMult,
                            hitRadius = 30f,
                            spawnsOnExpireStripId = "dark_vfx_01_impact",
                            inflictHeroDebuffMask = HERO_DEBUFF_CURSE
                        )
                    }
                }
                0.48f
            }

            HellEnemyKind.FROST_GUARDIAN -> {
                enemy.invulnerableSec = 18f
                spawnFloatingText("FROST GUARDIAN · PHASE 2 — KEBAL 18s!", enemy.x, enemy.y - 140f, 0xFF70D8FFL, true)
                queuePhaseSummon(enemy, HellEnemyKind.FLYING_EYE, -72f)
                queuePhaseSummon(enemy, HellEnemyKind.GOBLIN, 72f)
                spawnVfx(
                    stripId = "jorm_storm_field",
                    x = enemy.x,
                    y = enemy.y - 50f,
                    scale = 2.05f,
                    facingRight = enemy.facingRight,
                    durationSec = 0.96f,
                    friendly = false,
                    damage = enemy.kind.baseContactDmg * 0.70f * dmgMult,
                    hitRadius = 126f,
                    knockbackForceX = 410f,
                    knockbackForceY = -245f,
                    inflictHeroDebuffMask = HERO_DEBUFF_SLOW or HERO_DEBUFF_CURSE
                )
                for (side in floatArrayOf(-92f, 92f)) {
                    val ix = safeCoerceIn(enemy.x + side, enemy.minZoneX, enemy.maxZoneX)
                    spawnVfx(
                        stripId = "frost_ice_wall",
                        x = ix,
                        y = enemy.y - 24f,
                        scale = 1.55f,
                        facingRight = side > 0f,
                        durationSec = 0.92f,
                        friendly = false,
                        damage = enemy.kind.baseContactDmg * 0.50f * dmgMult,
                        hitRadius = 46f,
                        delayBeforeHitSec = 0.18f,
                        knockbackForceX = 320f,
                        knockbackForceY = -205f,
                        inflictHeroDebuffMask = HERO_DEBUFF_SLOW
                    )
                }
                0.48f
            }

            HellEnemyKind.FALLEN_KING -> {
                enemy.invulnerableSec = 20f
                spawnFloatingText("FALLEN KING · PHASE 2 — KEBAL 20s!", enemy.x, enemy.y - 140f, 0xFFFFD24CL, true)
                queuePhaseSummon(enemy, HellEnemyKind.REAPER_WRAITH, -80f)
                queuePhaseSummon(enemy, HellEnemyKind.REAPER_WRAITH, 80f)
                spawnJudgmentPillars(enemy, pillarCount = 5, dmgMult = dmgMult * 1.15f)
                0.50f
            }

            else -> 0.35f
        }
    }

    private fun spawnJudgmentPillars(enemy: HellEnemyEntity, pillarCount: Int, dmgMult: Float) {
        val span = enemy.maxZoneX - enemy.minZoneX
        for (p in 0 until pillarCount) {
            val frac = (p + 0.5f) / pillarCount
            val px = safeCoerceIn(enemy.minZoneX + span * frac, enemy.minZoneX + 16f, enemy.maxZoneX - 16f)
            spawnVfx(
                stripId = "hell_meteor_shadow",
                x = px,
                y = enemy.homeY - 2f,
                scale = 1.48f,
                facingRight = px >= enemy.x,
                durationSec = 0.52f + p * 0.08f + difficulty.telegraphBonusSec,
                friendly = false,
                spawnsOnExpireStripId = if (p % 2 == 0) "holy_vfx_02_pillar" else "levi_fire_pillar",
                spawnsOnExpireDamage = enemy.kind.baseContactDmg * 0.72f * dmgMult,
                spawnsOnExpireRadius = 56f,
                knockbackForceX = 360f,
                knockbackForceY = -230f,
                inflictHeroDebuffMask = HERO_DEBUFF_CURSE or HERO_DEBUFF_BURN
            )
        }
    }

    private fun triggerFallenKingRoyalDecree(king: HellEnemyEntity): Float {
        king.summonedBossTriggered = true
        king.phaseThreeTriggered = true
        king.comboFollowUpCharges = 3
        king.attackCooldownSec = minOf(king.attackCooldownSec, 0.28f)
        val idx = (nextUnitFloat() * ROYAL_DECREE_CANDIDATES.size)
            .toInt()
            .coerceIn(0, ROYAL_DECREE_CANDIDATES.lastIndex)
        val picked = ROYAL_DECREE_CANDIDATES[idx]
        val offsetX = if (king.facingRight) -96f else 96f
        queuePhaseSummon(king, picked, offsetX = offsetX, isBossAlly = true)
        spawnVfx(
            stripId = "holy_vfx_02_pillar",
            x = safeCoerceIn(king.x + offsetX, king.minZoneX, king.maxZoneX),
            y = king.homeY - 56f,
            scale = 2.0f,
            facingRight = true,
            durationSec = 0.85f,
            friendly = false
        )
        spawnVfx(
            stripId = "hell_boss_roar_wave",
            x = king.x,
            y = king.y - 68f,
            scale = 2.2f,
            facingRight = king.facingRight,
            durationSec = 0.88f,
            friendly = false
        )
        spawnFloatingText(
            text = "FALLEN KING MEMANGGIL ${picked.displayName}!",
            x = king.x,
            y = king.y - 148f,
            colorArgb = 0xFFFFD24CL,
            isCrit = true
        )
        tickBossRoar = true
        tickBossSlam = true
        tickBuffApplied = true
        return 0.58f
    }

    private fun summonNecroMinion(boss: HellEnemyEntity) {
        val mobHp = HellEnemyKind.SKELETON.baseMaxHp * difficulty.mobHpMult
        var spawned = 0
        for (i in enemies.indices) {
            val m = enemies[i]
            if (m.kind != HellEnemyKind.SKELETON || !m.isSummonedMinion || m.sectionIndex != 6 || m.isAlive) continue
            m.maxHp = mobHp
            m.hp = mobHp
            m.x = safeCoerceIn(boss.x + (if (boss.facingRight) 44f else -44f), boss.minZoneX, boss.maxZoneX)
            m.y = boss.y
            m.vx = 0f
            m.vy = 0f
            m.aiState = HellEnemyAiState.REACT
            m.stateTimerSec = 0.35f
            m.animElapsedMs = 0L
            m.isProvoked = true
            m.attackCooldownSec = 1.0f
            spawnVfx("dark_vfx_02_phantom", m.x, m.y - 26f, 1.35f, boss.facingRight, 0.56f, friendly = false)
            spawned++
            if (spawned >= MAX_NECRO_MINIONS) break
        }
        if (spawned > 0) {
            spawnFloatingText("RISE, SERVANT!", boss.x, boss.y - 82f, 0xFFC87CFFL, isCrit = true)
        }
    }

    private fun countAliveNecroMinions(): Int {
        var count = 0
        for (i in enemies.indices) {
            val e = enemies[i]
            if (e.kind == HellEnemyKind.SKELETON && e.isSummonedMinion && e.sectionIndex == 6 && e.isAlive) count++
        }
        return count
    }

    private fun despawnNecroMinions() {
        for (i in enemies.indices) {
            val m = enemies[i]
            if (m.kind == HellEnemyKind.SKELETON && m.isSummonedMinion && m.sectionIndex == 6 && m.isAlive) {
                m.hp = 0f
                m.aiState = HellEnemyAiState.DEAD
                m.animElapsedMs = 0L
                m.respawnRemainingSec = 99_999f
            }
        }
    }

    private fun clampEnemyMoveAgainstPlayer(
        enemy: HellEnemyEntity,
        candidateX: Float,
        playerX: Float,
        playerY: Float
    ): Float {
        if (heroDashTimeSec > 0f || heroPassThroughSec > 0f || enemy.isDisguisedChest || isFlyingKind(enemy.kind)) {
            return safeCoerceIn(candidateX, enemy.minZoneX, enemy.maxZoneX)
        }
        val verticalOverlap = playerY > (enemy.y - enemy.kind.heightPx + 8f) && (playerY - 32f) < (enemy.y - 4f)
        if (!verticalOverlap) return safeCoerceIn(candidateX, enemy.minZoneX, enemy.maxZoneX)
        val minDist = enemy.kind.halfWidth + 10f
        if (abs(candidateX - playerX) < minDist) {
            val clamped = if (enemy.x <= playerX) {
                minOf(candidateX, playerX - minDist)
            } else {
                maxOf(candidateX, playerX + minDist)
            }
            return safeCoerceIn(clamped, enemy.minZoneX, enemy.maxZoneX)
        }
        return safeCoerceIn(candidateX, enemy.minZoneX, enemy.maxZoneX)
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
        val speedBuffMult = if (enemy.buffEnrageSec > 0f) 1.20f else 1.0f
        val slowMult = (if (enemy.slowRemainingSec > 0f) 0.55f else 1.0f) * speedBuffMult
        when (enemy.kind) {
            HellEnemyKind.SKELETON -> {
                val flankOffset = if (enemy.slotId % 2 == 0) -46f else 46f
                val desiredX = safeCoerceIn(playerX + flankOffset, enemy.minZoneX, enemy.maxZoneX)
                if (dy < -36f && enemy.leapCooldownSec <= 0f && abs(dx) < 125f) {
                    val plat = findPlatformNearInSection(enemy.sectionIndex, playerX, playerY)
                    if (plat != null) {
                        enemy.leapTargetX = safeCoerceIn(playerX, plat.leftX + 12f, plat.rightX - 12f)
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
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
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
                val absDx = abs(dx)
                val plat = findSupportingPlatform(enemy.x, enemy.y)
                val minX = safePlatMinX(enemy, plat)
                val maxX = safePlatMaxX(enemy, plat)
                if (absDx < 75f) {
                    val retreatDir = if (dx >= 0f) -1f else 1f
                    val cand = safeCoerceIn(enemy.x + retreatDir * enemy.kind.moveSpeed * 0.90f * slowMult * dt, minX, maxX)
                    enemy.x = safeCoerceIn(clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY), minX, maxX)
                } else if (absDx < 110f) {
                    val retreatDir = if (dx >= 0f) -1f else 1f
                    val cand = safeCoerceIn(enemy.x + retreatDir * enemy.kind.moveSpeed * 0.55f * slowMult * dt, minX, maxX)
                    enemy.x = safeCoerceIn(clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY), minX, maxX)
                } else if (absDx > 230f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = safeCoerceIn(enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt, minX, maxX)
                    enemy.x = safeCoerceIn(clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY), minX, maxX)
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

            HellEnemyKind.MIMIC -> {
                if (dy < -36f && enemy.leapCooldownSec <= 0f && abs(dx) < 140f) {
                    val plat = findPlatformNearInSection(enemy.sectionIndex, playerX, playerY)
                    if (plat != null) {
                        enemy.leapTargetX = safeCoerceIn(playerX, plat.leftX + 16f, plat.rightX - 16f)
                        enemy.leapTargetY = plat.surfaceY
                        enemy.leapCooldownSec = 3.8f
                        enemy.activeSkillIndex = 99
                        enemy.aiState = HellEnemyAiState.TELEGRAPH
                        enemy.stateTimerSec = 0.24f
                        return
                    }
                }
                if (abs(dx) > enemy.kind.halfWidth + 14f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 86f) {
                    enemy.activeSkillIndex = if (enemy.specialCooldownSec <= 0f) 1 else 0
                    enemy.attackCooldownSec = 1.65f + difficulty.telegraphBonusSec
                    if (enemy.activeSkillIndex == 1) enemy.specialCooldownSec = 4.2f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.30f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x + (if (enemy.facingRight) 20f else -20f), enemy.y - 30f, 1.15f, enemy.facingRight, 0.30f, friendly = false)
                }
            }

            HellEnemyKind.EVIL_WIZARD -> {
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
                val plat = findSupportingPlatform(enemy.x, enemy.y)
                val minX = safePlatMinX(enemy, plat)
                val maxX = safePlatMaxX(enemy, plat)
                if (abs(dx) < 120f) {
                    val retreatDir = if (dx >= 0f) -1f else 1f
                    val cand = safeCoerceIn(enemy.x + retreatDir * enemy.kind.moveSpeed * 0.72f * slowMult * dt, minX, maxX)
                    enemy.x = safeCoerceIn(clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY), minX, maxX)
                } else if (abs(dx) > 250f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = safeCoerceIn(enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt, minX, maxX)
                    enemy.x = safeCoerceIn(clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY), minX, maxX)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 340f) {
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
                val speedMult = (if (enemy.phaseTwoTriggered) 1.36f else 1.10f) * slowMult
                val predictedPlayerX = safeCoerceIn(playerX + playerVx * 0.42f, enemy.minZoneX, enemy.maxZoneX)

                val heightDiff = abs(playerY - enemy.y)
                if (heightDiff > 34f && enemy.leapCooldownSec <= 0f && dist < 480f) {
                    val groundAtTarget = floorSurfaceYAt(predictedPlayerX)
                    val targetPlat = if (playerY < groundAtTarget - 24f) {
                        findPlatformNearInSection(enemy.sectionIndex, predictedPlayerX, playerY)
                    } else {
                        null
                    }
                    enemy.leapTargetX = if (targetPlat != null) {
                        safeCoerceIn(predictedPlayerX, targetPlat.leftX + 24f, targetPlat.rightX - 24f)
                    } else {
                        predictedPlayerX
                    }
                    enemy.leapTargetY = targetPlat?.surfaceY ?: floorSurfaceYAt(enemy.leapTargetX)
                    enemy.leapCooldownSec = if (enemy.phaseTwoTriggered) 2.8f else 3.8f
                    enemy.activeSkillIndex = 99
                    enemy.lastUsedSkillIndex = 99
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.40f + difficulty.telegraphBonusSec
                    spawnVfx("hell_ground_crack_warn", enemy.x, enemy.y - 4f, 1.65f, enemy.facingRight, 0.44f, friendly = false)
                    return
                }

                val pressureThreshold = if (enemy.phaseTwoTriggered) 0.95f else 1.15f
                if (enemy.closePressureSec >= pressureThreshold && enemy.attackCooldownSec <= 0.35f) {
                    enemy.closePressureSec = 0f
                    enemy.activeSkillIndex = 3
                    enemy.lastUsedSkillIndex = 3
                    enemy.attackCooldownSec = 1.60f + difficulty.telegraphBonusSec
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.38f + difficulty.telegraphBonusSec
                    spawnVfx("hell_ground_crack_warn", enemy.x, enemy.y - 6f, 1.75f, enemy.facingRight, 0.40f, friendly = false)
                    return
                }

                if (dist > 270f && enemy.leapCooldownSec <= 0f) {
                    enemy.leapTargetX = predictedPlayerX
                    enemy.leapTargetY = floorSurfaceYAt(enemy.leapTargetX)
                    enemy.leapCooldownSec = if (enemy.phaseTwoTriggered) 3.1f else 4.1f
                    enemy.activeSkillIndex = 99
                    enemy.lastUsedSkillIndex = 99
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.42f + difficulty.telegraphBonusSec
                    spawnVfx("hell_ground_crack_warn", enemy.x, enemy.y - 4f, 1.65f, enemy.facingRight, 0.44f, friendly = false)
                    return
                }

                if (abs(dx) > 74f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * speedMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }

                if (enemy.specialCooldownSec <= 0f && dist in 120f..520f) {
                    val chosen = when {
                        enemy.phaseTwoTriggered && difficulty.enableFireTornado && enemy.lastUsedSkillIndex != 2 && dist > 180f -> 2
                        enemy.lastUsedSkillIndex != 4 && dist in 135f..480f -> 4
                        enemy.lastUsedSkillIndex != 1 -> 1
                        else -> 4
                    }
                    enemy.activeSkillIndex = chosen
                    enemy.lastUsedSkillIndex = chosen
                    enemy.specialCooldownSec = if (enemy.phaseTwoTriggered) 3.1f else 4.1f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.44f + difficulty.telegraphBonusSec
                    tickBossRoar = true
                    spawnVfx("hell_boss_roar_wave", enemy.x, enemy.y - 68f, 1.65f, enemy.facingRight, 0.48f, friendly = false)
                } else if (enemy.attackCooldownSec <= 0f && dist < 176f) {
                    enemy.activeSkillIndex = 0
                    enemy.lastUsedSkillIndex = 0
                    val isComboChain = enemy.comboFollowUpCharges > 0
                    if (isComboChain) {
                        enemy.comboFollowUpCharges--
                    } else if (enemy.phaseTwoTriggered) {
                        enemy.comboFollowUpCharges = 1
                    }
                    enemy.attackCooldownSec = when {
                        isComboChain && enemy.comboFollowUpCharges > 0 -> 1.28f + difficulty.telegraphBonusSec
                        isComboChain -> 1.80f + difficulty.telegraphBonusSec
                        enemy.phaseTwoTriggered -> 1.28f + difficulty.telegraphBonusSec
                        else -> 1.68f + difficulty.telegraphBonusSec
                    }
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = (if (isComboChain) 0.28f else 0.42f) + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x + (if (enemy.facingRight) 36f else -36f), enemy.y - 74f, 1.55f, enemy.facingRight, 0.42f, friendly = false)
                }
            }

            HellEnemyKind.UNDEAD_EXECUTIONER -> {
                val speedMult = (if (enemy.phaseTwoTriggered) 1.36f else 1.08f) * slowMult
                val liveWraiths = countAliveReaperWraiths(enemy.sectionIndex)

                // 1. Spirit Summon jika Reaper Wraith < 2 (non-ally only)
                if (!enemy.isSummonedBossAlly &&
                    liveWraiths < MAX_REAPER_WRAITHS &&
                    enemy.specialCooldownSec <= 0f &&
                    enemy.lastUsedSkillIndex != 98
                ) {
                    enemy.activeSkillIndex = 98
                    enemy.lastUsedSkillIndex = 98
                    enemy.specialCooldownSec = if (enemy.phaseTwoTriggered) 5.3f else 7.8f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.42f + difficulty.telegraphBonusSec
                    tickBossRoar = true
                    spawnVfx("dark_vfx_02_phantom", enemy.x, enemy.y - 62f, 1.90f, enemy.facingRight, 0.55f, friendly = false)
                    return
                }

                // 2. Blink Backstab ketika pemain kabur jauh (> 200 px) atau terlalu lama nempel (> 0.95s/1.15s)
                val pressureThreshold = if (enemy.phaseTwoTriggered) 0.95f else 1.15f
                if ((dist > 200f || enemy.closePressureSec >= pressureThreshold) && enemy.leapCooldownSec <= 0f) {
                    enemy.closePressureSec = 0f
                    val behindPlayerX = safeCoerceIn(
                        if (playerX >= enemy.x) playerX + 56f else playerX - 56f,
                        enemy.minZoneX,
                        enemy.maxZoneX
                    )
                    enemy.leapTargetX = behindPlayerX
                    enemy.leapTargetY = enemyFloorSurfaceYAt(enemy, behindPlayerX)
                    enemy.leapCooldownSec = if (enemy.phaseTwoTriggered) 3.1f else 4.3f
                    spawnVfx("hell_blink_out", enemy.x, enemy.y - 54f, 1.75f, enemy.facingRight, 0.36f, friendly = false)
                    enemy.aiState = HellEnemyAiState.BLINK
                    enemy.stateTimerSec = 0.28f
                    return
                }

                if (abs(dx) > 68f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * speedMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }

                // 3. Crescent Wave (1), Soul Guillotine (2), Abyssal Vortex (3), & Scythe Cleave (0)
                if (enemy.specialCooldownSec <= 0f && dist in 90f..480f) {
                    val chosen = when (enemy.lastUsedSkillIndex) {
                        1 -> if (dist < 220f) 2 else 3
                        2 -> 3
                        else -> 1
                    }
                    enemy.activeSkillIndex = chosen
                    enemy.lastUsedSkillIndex = chosen
                    enemy.specialCooldownSec = if (enemy.phaseTwoTriggered) 3.2f else 4.4f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = (if (chosen == 2) 0.50f else 0.44f) + difficulty.telegraphBonusSec
                    if (chosen == 2) {
                        spawnVfx(
                            "hell_ground_crack_warn",
                            playerX,
                            playerY - 4f,
                            1.55f,
                            enemy.facingRight,
                            0.52f,
                            friendly = false
                        )
                    } else if (chosen == 3) {
                        spawnVfx(
                            "hell_boss_roar_wave",
                            enemy.x,
                            enemy.y - 60f,
                            1.75f,
                            enemy.facingRight,
                            0.46f,
                            friendly = false
                        )
                    } else {
                        spawnVfx(
                            "hell_attack_glint",
                            enemy.x + (if (enemy.facingRight) 32f else -32f),
                            enemy.y - 68f,
                            1.55f,
                            enemy.facingRight,
                            0.44f,
                            friendly = false
                        )
                    }
                } else if (enemy.attackCooldownSec <= 0f && dist < 170f) {
                    enemy.activeSkillIndex = 0
                    enemy.lastUsedSkillIndex = 0
                    val isComboChain = enemy.comboFollowUpCharges > 0
                    if (isComboChain) {
                        enemy.comboFollowUpCharges--
                    } else if (enemy.phaseTwoTriggered) {
                        enemy.comboFollowUpCharges = 1
                    }
                    enemy.attackCooldownSec = when {
                        isComboChain && enemy.comboFollowUpCharges > 0 -> 1.20f + difficulty.telegraphBonusSec
                        isComboChain -> 1.65f + difficulty.telegraphBonusSec
                        enemy.phaseTwoTriggered -> 1.20f + difficulty.telegraphBonusSec
                        else -> 1.60f + difficulty.telegraphBonusSec
                    }
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = (if (isComboChain) 0.28f else 0.38f) + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x + (if (enemy.facingRight) 34f else -34f), enemy.y - 62f, 1.50f, enemy.facingRight, 0.38f, friendly = false)
                }
            }

            HellEnemyKind.REAPER_WRAITH -> {
                // Melayang mengejar dalam 2D langsung ke arah pemain!
                val targetY = playerY - 18f
                val tdx = playerX - enemy.x
                val tdy = targetY - enemy.y
                val tDist = hypot(tdx, tdy).coerceAtLeast(1f)
                if (tDist > 26f) {
                    val spd = enemy.kind.moveSpeed * slowMult
                    enemy.x = safeCoerceIn(enemy.x + (tdx / tDist) * spd * dt, enemy.minZoneX, enemy.maxZoneX)
                    enemy.y += (tdy / tDist) * spd * dt
                }
                if (enemy.attackCooldownSec <= 0f && tDist < 44f) {
                    enemy.activeSkillIndex = 0
                    enemy.attackCooldownSec = 1.65f + difficulty.telegraphBonusSec
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.24f
                }
            }

            HellEnemyKind.NECROMANCER -> {
                if (countAliveNecroMinions() < MAX_NECRO_MINIONS &&
                    enemy.specialCooldownSec <= 0f &&
                    enemy.lastUsedSkillIndex != 98
                ) {
                    enemy.activeSkillIndex = 98
                    enemy.lastUsedSkillIndex = 98
                    enemy.specialCooldownSec = 10.5f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.42f + difficulty.telegraphBonusSec
                    spawnVfx("dark_vfx_02_phantom", enemy.x, enemy.y - 46f, 1.55f, enemy.facingRight, 0.50f, friendly = false)
                    return
                }
                if (abs(dx) < 120f) {
                    val retreatDir = if (dx >= 0f) -1f else 1f
                    val cand = enemy.x + retreatDir * enemy.kind.moveSpeed * 0.72f * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                } else if (abs(dx) > 250f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 340f) {
                    val useCurse = enemy.specialCooldownSec <= 0f && nextUnitFloat() < 0.48f
                    enemy.activeSkillIndex = if (useCurse) 1 else 0
                    enemy.lastUsedSkillIndex = enemy.activeSkillIndex
                    enemy.attackCooldownSec = 2.2f + difficulty.telegraphBonusSec
                    if (useCurse) enemy.specialCooldownSec = 5.4f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.38f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x, enemy.y - 52f, 1.15f, enemy.facingRight, 0.38f, friendly = false)
                }
            }

            HellEnemyKind.GOBLIN -> {
                if (abs(dx) > 28f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 96f) {
                    val useLunge = enemy.specialCooldownSec <= 0f && dist in 42f..96f
                    enemy.activeSkillIndex = if (useLunge) 1 else 0
                    enemy.attackCooldownSec = 1.45f + difficulty.telegraphBonusSec
                    if (useLunge) enemy.specialCooldownSec = 4.2f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.28f + difficulty.telegraphBonusSec
                    spawnVfx(
                        "hell_attack_glint",
                        enemy.x + (if (enemy.facingRight) 16f else -16f),
                        enemy.y - 30f,
                        1.0f,
                        enemy.facingRight,
                        0.28f,
                        friendly = false
                    )
                }
            }

            HellEnemyKind.MUSHROOM -> {
                if (abs(dx) > 34f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 108f) {
                    val useSpores = enemy.specialCooldownSec <= 0f
                    enemy.activeSkillIndex = if (useSpores) 1 else 0
                    enemy.attackCooldownSec = 1.95f + difficulty.telegraphBonusSec
                    if (useSpores) enemy.specialCooldownSec = 5.0f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.36f + difficulty.telegraphBonusSec
                    spawnVfx(
                        "hell_attack_glint",
                        enemy.x,
                        enemy.y - 38f,
                        1.1f,
                        enemy.facingRight,
                        0.34f,
                        friendly = false
                    )
                }
            }

            HellEnemyKind.FLYING_EYE -> {
                val targetY = playerY - 46f
                val tdx = playerX - enemy.x
                val tdy = targetY - enemy.y
                val tDist = hypot(tdx, tdy).coerceAtLeast(1f)
                if (tDist > 125f) {
                    val spd = enemy.kind.moveSpeed * slowMult
                    enemy.x = safeCoerceIn(enemy.x + (tdx / tDist) * spd * dt, enemy.minZoneX, enemy.maxZoneX)
                    enemy.y = (enemy.y + (tdy / tDist) * spd * dt).coerceIn(enemy.homeY - 72f, enemy.homeY + 72f)
                } else {
                    enemy.y = enemy.homeY + sin(enemy.animElapsedMs * 0.005).toFloat() * 14f
                }
                if (enemy.attackCooldownSec <= 0f && tDist < 290f) {
                    enemy.activeSkillIndex = if (tDist > 78f) 1 else 0
                    enemy.attackCooldownSec = 2.0f + difficulty.telegraphBonusSec
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.30f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x, enemy.y - 20f, 1.0f, enemy.facingRight, 0.28f, friendly = false)
                }
            }

            HellEnemyKind.MINOTAUR -> {
                if (abs(dx) > 42f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                val wantsCharge = enemy.specialCooldownSec <= 0f && dist in 75f..220f
                if (enemy.attackCooldownSec <= 0f && (dist < 88f || wantsCharge)) {
                    enemy.activeSkillIndex = if (wantsCharge) 1 else 0
                    enemy.attackCooldownSec = 1.80f + difficulty.telegraphBonusSec
                    if (wantsCharge) {
                        enemy.specialCooldownSec = 4.6f
                        spawnVfx("hell_ground_crack_warn", enemy.x, enemy.y - 6f, 1.4f, enemy.facingRight, 0.38f, friendly = false)
                    } else {
                        spawnVfx(
                            "hell_attack_glint",
                            enemy.x + (if (enemy.facingRight) 28f else -28f),
                            enemy.y - 46f,
                            1.25f,
                            enemy.facingRight,
                            0.34f,
                            friendly = false
                        )
                    }
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.38f + difficulty.telegraphBonusSec
                }
            }

            HellEnemyKind.GORGON -> {
                if (abs(dx) > 140f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                } else if (abs(dx) < 62f && enemy.specialCooldownSec <= 0f) {
                    val retreatDir = if (dx >= 0f) -1f else 1f
                    val cand = enemy.x + retreatDir * enemy.kind.moveSpeed * 0.6f * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 260f) {
                    val useGaze = enemy.specialCooldownSec <= 0f && dist >= 72f
                    enemy.activeSkillIndex = if (useGaze) 1 else 0
                    enemy.attackCooldownSec = 1.85f + difficulty.telegraphBonusSec
                    if (useGaze) enemy.specialCooldownSec = 4.8f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.34f + difficulty.telegraphBonusSec
                    spawnVfx(
                        "hell_attack_glint",
                        enemy.x + (if (enemy.facingRight) 22f else -22f),
                        enemy.y - 48f,
                        1.15f,
                        enemy.facingRight,
                        0.32f,
                        friendly = false
                    )
                }
            }

            HellEnemyKind.KITSUNE -> {
                if (dist < 80f && enemy.leapCooldownSec <= 0f) {
                    val evadeDir = if (dx >= 0f) -1f else 1f
                    val destX = safeCoerceIn(enemy.x + evadeDir * 128f, enemy.minZoneX, enemy.maxZoneX)
                    if (abs(destX - enemy.x) > 36f) {
                        enemy.leapTargetX = destX
                        enemy.leapTargetY = enemy.homeY
                        enemy.leapCooldownSec = 4.2f
                        spawnVfx("hell_blink_out", enemy.x, enemy.y - 34f, 1.25f, enemy.facingRight, 0.34f, friendly = false)
                        enemy.aiState = HellEnemyAiState.BLINK
                        enemy.stateTimerSec = 0.28f
                        return
                    }
                }
                if (abs(dx) > 165f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 290f) {
                    val useSlash = dist < 84f && enemy.specialCooldownSec <= 0f
                    enemy.activeSkillIndex = if (useSlash) 1 else 0
                    enemy.attackCooldownSec = 1.75f + difficulty.telegraphBonusSec
                    if (useSlash) enemy.specialCooldownSec = 4.2f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.32f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x, enemy.y - 42f, 1.10f, enemy.facingRight, 0.30f, friendly = false)
                }
            }

            HellEnemyKind.FROST_GUARDIAN -> {
                val phaseSpeedMult = when {
                    enemy.phaseThreeTriggered -> 1.44f
                    enemy.phaseTwoTriggered -> 1.24f
                    else -> 1.04f
                } * slowMult

                // Close pressure -> Frost Nova radial shockwave!
                val pressureThreshold = if (enemy.phaseThreeTriggered) 0.85f else 1.10f
                if (enemy.closePressureSec >= pressureThreshold && enemy.attackCooldownSec <= 0.35f) {
                    enemy.closePressureSec = 0f
                    enemy.activeSkillIndex = 2
                    enemy.lastUsedSkillIndex = 2
                    enemy.attackCooldownSec = 1.55f + difficulty.telegraphBonusSec
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.38f + difficulty.telegraphBonusSec
                    spawnVfx("hell_ground_crack_warn", enemy.x, enemy.y - 6f, 1.85f, enemy.facingRight, 0.40f, friendly = false)
                    return
                }

                if (abs(dx) > 76f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * phaseSpeedMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }

                if (enemy.specialCooldownSec <= 0f && dist in 110f..560f) {
                    enemy.activeSkillIndex = when (enemy.lastUsedSkillIndex) {
                        1 -> 3
                        3 -> if (dist < 190f) 2 else 1
                        else -> 1
                    }
                    enemy.lastUsedSkillIndex = enemy.activeSkillIndex
                    enemy.specialCooldownSec = when {
                        enemy.phaseThreeTriggered -> 2.8f
                        enemy.phaseTwoTriggered -> 3.4f
                        else -> 4.3f
                    }
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.42f + difficulty.telegraphBonusSec
                    tickBossRoar = true
                    spawnVfx("hell_boss_roar_wave", enemy.x, enemy.y - 68f, 1.70f, enemy.facingRight, 0.48f, friendly = false)
                } else if (enemy.attackCooldownSec <= 0f && dist < 180f) {
                    enemy.activeSkillIndex = 0
                    enemy.lastUsedSkillIndex = 0
                    val isComboChain = enemy.comboFollowUpCharges > 0
                    if (isComboChain) {
                        enemy.comboFollowUpCharges--
                    } else if (enemy.phaseThreeTriggered) {
                        enemy.comboFollowUpCharges = 2
                    } else if (enemy.phaseTwoTriggered) {
                        enemy.comboFollowUpCharges = 1
                    }
                    enemy.attackCooldownSec = when {
                        enemy.phaseThreeTriggered -> 1.12f + difficulty.telegraphBonusSec
                        enemy.phaseTwoTriggered -> 1.32f + difficulty.telegraphBonusSec
                        else -> 1.66f + difficulty.telegraphBonusSec
                    }
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = (if (isComboChain) 0.28f else 0.40f) + difficulty.telegraphBonusSec
                    spawnVfx(
                        "hell_attack_glint",
                        enemy.x + (if (enemy.facingRight) 36f else -36f),
                        enemy.y - 72f,
                        1.55f,
                        enemy.facingRight,
                        0.40f,
                        friendly = false
                    )
                }
            }

            HellEnemyKind.SLIME -> {
                if (abs(dx) > 26f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 84f) {
                    enemy.activeSkillIndex = 0
                    enemy.attackCooldownSec = 1.9f + difficulty.telegraphBonusSec
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.34f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x, enemy.y - 18f, 0.95f, enemy.facingRight, 0.30f, friendly = false)
                }
            }

            HellEnemyKind.BAT -> {
                val targetY = playerY - 36f
                val tdx = playerX - enemy.x
                val tdy = targetY - enemy.y
                val tDist = hypot(tdx, tdy).coerceAtLeast(1f)
                if (tDist > 36f) {
                    val spd = enemy.kind.moveSpeed * slowMult
                    enemy.x = safeCoerceIn(enemy.x + (tdx / tDist) * spd * dt, enemy.minZoneX, enemy.maxZoneX)
                    enemy.y = (enemy.y + (tdy / tDist) * spd * dt).coerceIn(enemy.homeY - 90f, enemy.homeY + 120f)
                } else {
                    enemy.y = (enemy.y + sin(enemy.animElapsedMs * 0.008).toFloat() * 0.6f)
                        .coerceIn(enemy.homeY - 90f, enemy.homeY + 120f)
                }
                if (enemy.attackCooldownSec <= 0f && tDist < 72f) {
                    enemy.activeSkillIndex = 0
                    enemy.attackCooldownSec = 1.65f + difficulty.telegraphBonusSec
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.26f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x, enemy.y - 20f, 0.95f, enemy.facingRight, 0.26f, friendly = false)
                }
            }

            HellEnemyKind.RAT -> {
                if (abs(dx) > 22f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 76f) {
                    enemy.activeSkillIndex = 0
                    enemy.attackCooldownSec = 1.25f + difficulty.telegraphBonusSec
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.24f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x + (if (enemy.facingRight) 14f else -14f), enemy.y - 16f, 0.90f, enemy.facingRight, 0.24f, friendly = false)
                }
            }

            HellEnemyKind.KARASU_TENGU,
            HellEnemyKind.YAMABUSHI_TENGU -> {
                val isKarasu = enemy.kind == HellEnemyKind.KARASU_TENGU
                if (dy < -42f && enemy.leapCooldownSec <= 0f && abs(dx) < 160f) {
                    val plat = findPlatformNearInSection(enemy.sectionIndex, playerX, playerY)
                    if (plat != null) {
                        enemy.leapTargetX = safeCoerceIn(playerX, plat.leftX + 16f, plat.rightX - 16f)
                        enemy.leapTargetY = plat.surfaceY
                        enemy.leapCooldownSec = 4.6f
                        enemy.activeSkillIndex = 99
                        enemy.aiState = HellEnemyAiState.TELEGRAPH
                        enemy.stateTimerSec = 0.24f
                        return
                    }
                }
                if (abs(dx) > 42f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                val wantsGale = enemy.specialCooldownSec <= 0f && dist in 78f..260f
                if (enemy.attackCooldownSec <= 0f && (dist < 88f || wantsGale)) {
                    enemy.activeSkillIndex = if (wantsGale) 1 else 0
                    enemy.attackCooldownSec = (if (isKarasu) 1.50f else 1.85f) + difficulty.telegraphBonusSec
                    if (wantsGale) enemy.specialCooldownSec = 4.4f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.34f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x + (if (enemy.facingRight) 22f else -22f), enemy.y - 44f, 1.15f, enemy.facingRight, 0.32f, friendly = false)
                }
            }

            HellEnemyKind.FALLEN_KING -> {
                val phaseSpeedMult = when {
                    enemy.phaseThreeTriggered -> 1.44f
                    enemy.phaseTwoTriggered -> 1.24f
                    else -> 1.06f
                } * slowMult

                // Crownbreaker Leap Slam (uses jump/fall clips!) when player is elevated or mid-far
                if ((abs(playerY - enemy.y) > 40f || dist > 235f) && enemy.leapCooldownSec <= 0f) {
                    enemy.leapTargetX = safeCoerceIn(playerX + playerVx * 0.28f, enemy.minZoneX, enemy.maxZoneX)
                    enemy.leapTargetY = enemyFloorSurfaceYAt(enemy, enemy.leapTargetX)
                    enemy.leapCooldownSec = if (enemy.phaseTwoTriggered) 3.4f else 4.6f
                    enemy.activeSkillIndex = 99
                    enemy.lastUsedSkillIndex = 2
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.36f + difficulty.telegraphBonusSec
                    spawnVfx(
                        "hell_ground_crack_warn",
                        enemy.x,
                        enemy.y - 4f,
                        1.65f,
                        enemy.facingRight,
                        0.40f,
                        friendly = false
                    )
                    return
                }

                if (abs(dx) > 54f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * phaseSpeedMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }

                // Special rotation: 1 (Royal Dash-Cleave), 3 (Judgment Pillars), 4 (Sovereign Dominion Wave)
                if (enemy.specialCooldownSec <= 0f && dist in 72f..620f) {
                    val chosen = when (enemy.lastUsedSkillIndex) {
                        1 -> 3
                        3 -> 4
                        else -> 1
                    }
                    enemy.activeSkillIndex = chosen
                    enemy.lastUsedSkillIndex = chosen
                    enemy.attackVariant = when (chosen) {
                        1 -> 1
                        3 -> 2
                        else -> 0
                    }
                    enemy.specialCooldownSec = when {
                        enemy.phaseThreeTriggered -> 2.7f
                        enemy.phaseTwoTriggered -> 3.4f
                        else -> 4.2f
                    }
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.38f + difficulty.telegraphBonusSec
                    tickBossRoar = true
                    spawnVfx(
                        stripId = if (chosen == 3) "hell_ground_crack_warn" else "hell_boss_roar_wave",
                        x = enemy.x,
                        y = if (chosen == 3) enemy.y - 6f else enemy.y - 54f,
                        scale = 1.60f,
                        facingRight = enemy.facingRight,
                        durationSec = 0.44f,
                        friendly = false
                    )
                } else if (enemy.attackCooldownSec <= 0f && dist < 138f) {
                    // Sovereign 3-Hit Combo: attack1 (0) -> attack2 (1) -> attack3 (2)
                    enemy.activeSkillIndex = 0
                    enemy.lastUsedSkillIndex = 0
                    if (enemy.comboFollowUpCharges > 0) {
                        enemy.comboFollowUpCharges--
                        enemy.attackVariant = (enemy.attackVariant + 1) % 3
                    } else {
                        enemy.attackVariant = 0
                        enemy.comboFollowUpCharges = 2
                    }
                    enemy.attackCooldownSec = if (enemy.comboFollowUpCharges > 0) {
                        0.72f + difficulty.telegraphBonusSec
                    } else {
                        (if (enemy.phaseTwoTriggered) 1.25f else 1.60f) + difficulty.telegraphBonusSec
                    }
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = (if (enemy.attackVariant > 0) 0.24f else 0.34f) + difficulty.telegraphBonusSec
                    spawnVfx(
                        stripId = "hell_attack_glint",
                        x = enemy.x + (if (enemy.facingRight) 32f else -32f),
                        y = enemy.y - 56f,
                        scale = 1.40f,
                        facingRight = enemy.facingRight,
                        durationSec = 0.30f,
                        friendly = false
                    )
                }
            }

            HellEnemyKind.MINOTAUR_WARLORD -> {
                if (abs(dx) > 46f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                val wantsCharge = enemy.specialCooldownSec <= 0f && dist in 75f..240f
                if (enemy.attackCooldownSec <= 0f && (dist < 96f || wantsCharge)) {
                    enemy.activeSkillIndex = if (wantsCharge) 1 else 0
                    enemy.attackCooldownSec = 1.75f + difficulty.telegraphBonusSec
                    if (wantsCharge) {
                        enemy.specialCooldownSec = 4.6f
                        spawnVfx("hell_ground_crack_warn", enemy.x, enemy.y - 6f, 1.55f, enemy.facingRight, 0.40f, friendly = false)
                    } else {
                        spawnVfx("hell_attack_glint", enemy.x + (if (enemy.facingRight) 30f else -30f), enemy.y - 52f, 1.35f, enemy.facingRight, 0.36f, friendly = false)
                    }
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.40f + difficulty.telegraphBonusSec
                }
            }

            HellEnemyKind.GORGON_QUEEN -> {
                if (abs(dx) > 140f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    val cand = enemy.x + dir * enemy.kind.moveSpeed * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                } else if (abs(dx) < 62f && enemy.specialCooldownSec <= 0f) {
                    val retreatDir = if (dx >= 0f) -1f else 1f
                    val cand = enemy.x + retreatDir * enemy.kind.moveSpeed * 0.6f * slowMult * dt
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, cand, playerX, playerY)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 290f) {
                    val useGaze = enemy.specialCooldownSec <= 0f && dist >= 68f
                    enemy.activeSkillIndex = if (useGaze) 1 else 0
                    enemy.attackCooldownSec = 1.70f + difficulty.telegraphBonusSec
                    if (useGaze) enemy.specialCooldownSec = 4.0f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.34f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x + (if (enemy.facingRight) 22f else -22f), enemy.y - 52f, 1.25f, enemy.facingRight, 0.32f, friendly = false)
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
        val dmgMult = difficulty.enemyDmgMult * (if (enemy.buffEnrageSec > 0f) 1.25f else 1.0f)
        val leadX = safeCoerceIn(playerX + playerVx * 0.36f, enemy.minZoneX, enemy.maxZoneX)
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
                        damage = 64f * dmgMult,
                        hitRadius = 44f,
                        knockbackForceX = 245f,
                        knockbackForceY = -190f
                    )
                } else {
                    damageHeroIfInRange(enemy.x + dir * 34f, enemy.y - 24f, 48f, enemy.kind.baseContactDmg * dmgMult, playerX, playerY)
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
                    damage = enemy.kind.baseContactDmg * 0.85f * dmgMult,
                    hitRadius = 26f,
                    spawnsOnExpireStripId = "fire_worm_explosion",
                    spawnsOnExpireDamage = enemy.kind.baseContactDmg * 0.90f * dmgMult,
                    spawnsOnExpireRadius = 46f,
                    knockbackForceX = 275f,
                    knockbackForceY = -195f,
                    inflictHeroDebuffMask = HERO_DEBUFF_BURN
                )
                0.10f
            }

            HellEnemyKind.MIMIC -> {
                if (enemy.activeSkillIndex == 1) {
                    val lungeX = safeCoerceIn(enemy.x + dir * 30f, enemy.minZoneX, enemy.maxZoneX)
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, lungeX, playerX, playerY)
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 30f,
                        cy = enemy.y - 26f,
                        radius = 54f,
                        rawDmg = enemy.kind.baseContactDmg * 1.15f * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = enemy.x,
                        knockbackForceX = 310f,
                        knockbackLaunchVy = -210f,
                        heroDebuffMask = HERO_DEBUFF_POISON
                    )
                } else {
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 28f,
                        cy = enemy.y - 26f,
                        radius = 48f,
                        rawDmg = enemy.kind.baseContactDmg * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        heroDebuffMask = HERO_DEBUFF_POISON
                    )
                }
                0.12f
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
                        spawnsOnExpireDamage = enemy.kind.baseContactDmg * 1.05f * dmgMult,
                        spawnsOnExpireRadius = 52f,
                        knockbackForceX = 295f,
                        knockbackForceY = -205f,
                        inflictHeroDebuffMask = HERO_DEBUFF_POISON or HERO_DEBUFF_SLOW
                    )
                } else {
                    // Wizard 3: Twin wizard3_proj_move -> wizard3_proj_explode!
                    val spawnX = enemy.x + dir * 26f
                    val spawnY = enemy.y - 40f
                    val targetY = playerY - 28f
                    val len = hypot(leadX - spawnX, targetY - spawnY).coerceAtLeast(1f)
                    val spd = 225f
                    val baseVx = ((leadX - spawnX) / len) * spd
                    val baseVy = ((targetY - spawnY) / len) * spd
                    for (vySpread in floatArrayOf(-26f, 18f)) {
                        spawnVfx(
                            stripId = "wizard3_proj_move",
                            x = spawnX,
                            y = spawnY,
                            scale = 1.38f,
                            facingRight = leadX >= enemy.x,
                            durationSec = 2.1f,
                            friendly = false,
                            vx = baseVx,
                            vy = baseVy + vySpread,
                            damage = enemy.kind.baseContactDmg * 0.68f * dmgMult,
                            hitRadius = 26f,
                            spawnsOnExpireStripId = "wizard3_proj_explode",
                            spawnsOnExpireDamage = enemy.kind.baseContactDmg * 0.45f * dmgMult,
                            spawnsOnExpireRadius = 42f,
                            knockbackForceX = 265f,
                            knockbackForceY = -195f,
                            inflictHeroDebuffMask = HERO_DEBUFF_POISON
                        )
                    }
                }
                0.10f
            }

            HellEnemyKind.DEMON_LORD -> {
                tickBossSlam = true
                when (enemy.activeSkillIndex) {
                    0 -> {
                        val hitHero = damageHeroIfInRange(
                            cx = enemy.x + dir * 84f,
                            cy = enemy.y - 44f,
                            radius = 108f,
                            rawDmg = enemy.kind.baseContactDmg * dmgMult,
                            playerX = playerX,
                            playerY = playerY,
                            sourceX = enemy.x,
                            knockbackForceX = 390f,
                            knockbackLaunchVy = -240f,
                            heroDebuffMask = HERO_DEBUFF_BURN or HERO_DEBUFF_SLOW
                        )
                        if (hitHero) triggerHitStop(0.055f)
                        spawnVfx(
                            stripId = "levi_lava_geyser",
                            x = enemy.x + dir * 96f,
                            y = enemy.y - 30f,
                            scale = 1.65f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.72f,
                            friendly = false,
                            vx = dir * 115f,
                            damage = enemy.kind.baseContactDmg * 0.68f * dmgMult,
                            hitRadius = 54f,
                            knockbackForceX = 320f,
                            knockbackForceY = -215f,
                            inflictHeroDebuffMask = HERO_DEBUFF_BURN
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
                                damage = enemy.kind.baseContactDmg * 0.62f * dmgMult,
                                hitRadius = 48f,
                                knockbackForceX = 310f,
                                knockbackForceY = -210f,
                                inflictHeroDebuffMask = HERO_DEBUFF_BURN
                            )
                        }
                        0.34f
                    }
                    1 -> {
                        val count = if (enemy.phaseTwoTriggered) 4 else 3
                        for (m in 0 until count) {
                            val mx = safeCoerceIn(leadX + (m - (count - 1) * 0.5f) * 92f, enemy.minZoneX, enemy.maxZoneX)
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
                                spawnsOnExpireDamage = enemy.kind.baseContactDmg * 0.85f * dmgMult,
                                spawnsOnExpireRadius = 62f,
                                knockbackForceX = 370f,
                                knockbackForceY = -235f,
                                inflictHeroDebuffMask = HERO_DEBUFF_BURN or HERO_DEBUFF_SLOW
                            )
                        }
                        0.26f
                    }
                    3 -> {
                        spawnVfx(
                            stripId = "levi_fire_nova",
                            x = enemy.x,
                            y = enemy.y - 10f,
                            scale = 2.15f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.65f,
                            friendly = false,
                            damage = enemy.kind.baseContactDmg * 0.80f * dmgMult,
                            hitRadius = 114f,
                            knockbackForceX = 430f,
                            knockbackForceY = -265f,
                            inflictHeroDebuffMask = HERO_DEBUFF_BURN or HERO_DEBUFF_SLOW
                        )
                        0.38f
                    }
                    4 -> {
                        // Magma Meteor Barrage: 4 staggered falling meteors + center lava burst!
                        spawnVfx(
                            stripId = "levi_lava_burst",
                            x = enemy.x + dir * 48f,
                            y = enemy.y - 26f,
                            scale = 1.65f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.65f,
                            friendly = false
                        )
                        for (m in 0 until 4) {
                            val mx = safeCoerceIn(leadX + (m - 1.5f) * 84f, enemy.minZoneX, enemy.maxZoneX)
                            val my = enemyFloorSurfaceYAt(enemy, mx)
                            spawnVfx(
                                stripId = "hell_meteor_shadow",
                                x = mx,
                                y = my - 2f,
                                scale = 1.44f,
                                facingRight = true,
                                durationSec = 0.42f + m * 0.14f + difficulty.telegraphBonusSec,
                                friendly = false,
                                spawnsOnExpireStripId = "hell_meteor_strike",
                                spawnsOnExpireDamage = enemy.kind.baseContactDmg * 0.78f * dmgMult,
                                spawnsOnExpireRadius = 60f,
                                knockbackForceX = 365f,
                                knockbackForceY = -230f,
                                inflictHeroDebuffMask = HERO_DEBUFF_BURN or HERO_DEBUFF_SLOW
                            )
                        }
                        0.32f
                    }
                    else -> {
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
                            damage = enemy.kind.baseContactDmg * 0.65f * dmgMult,
                            hitRadius = 46f,
                            knockbackForceX = 300f,
                            knockbackForceY = -210f,
                            inflictHeroDebuffMask = HERO_DEBUFF_BURN
                        )
                        0.30f
                    }
                }
            }

            HellEnemyKind.UNDEAD_EXECUTIONER -> {
                tickBossSlam = true
                when (enemy.activeSkillIndex) {
                    1 -> {
                        // Scythe Crescent Wave!
                        val spawnX = enemy.x + dir * 36f
                        val spawnY = enemy.y - 52f
                        val aimDir = if (playerX >= enemy.x) 1f else -1f
                        spawnVfx("slash_crescent_crimson", spawnX, spawnY, 1.55f, aimDir > 0f, 0.45f, friendly = false)
                        for (vySpread in floatArrayOf(-44f, 0f, 44f)) {
                            spawnVfx(
                                stripId = "hell_shadow_bolt",
                                x = spawnX,
                                y = spawnY,
                                scale = 1.50f,
                                facingRight = aimDir > 0f,
                                durationSec = 2.0f,
                                friendly = false,
                                vx = aimDir * 240f,
                                vy = vySpread,
                                damage = enemy.kind.baseContactDmg * 0.64f * dmgMult,
                                hitRadius = 32f,
                                spawnsOnExpireStripId = "dark_vfx_01_impact",
                                spawnsOnExpireDamage = 0f,
                                knockbackForceX = 285f,
                                knockbackForceY = -200f,
                                inflictHeroDebuffMask = HERO_DEBUFF_CURSE
                            )
                        }
                        0.28f
                    }
                    2 -> {
                        // Soul Guillotine: high-damage delayed overhead slam!
                        val gx = safeCoerceIn(leadX, enemy.minZoneX + 16f, enemy.maxZoneX - 16f)
                        val gy = enemyFloorSurfaceYAt(enemy, gx)
                        spawnVfx(
                            stripId = "hell_holy_sword_fall",
                            x = gx,
                            y = gy - 54f,
                            scale = 1.85f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.68f,
                            friendly = false,
                            spawnsOnExpireStripId = "hell_void_implosion",
                            spawnsOnExpireDamage = enemy.kind.baseContactDmg * 1.18f * dmgMult,
                            spawnsOnExpireRadius = 78f,
                            knockbackForceX = 430f,
                            knockbackForceY = -255f,
                            inflictHeroDebuffMask = HERO_DEBUFF_CURSE or HERO_DEBUFF_SLOW
                        )
                        spawnFloatingText("SOUL GUILLOTINE!", gx, gy - 118f, 0xFF7CE8FFL, isCrit = true)
                        0.38f
                    }
                    3 -> {
                        // Abyssal Vortex: dark shockwave + 4 radial spectral bolts!
                        spawnVfx(
                            stripId = "hell_void_rift",
                            x = enemy.x,
                            y = enemy.y - 46f,
                            scale = 2.0f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.85f,
                            friendly = false,
                            damage = enemy.kind.baseContactDmg * 0.72f * dmgMult,
                            hitRadius = 104f,
                            knockbackForceX = 360f,
                            knockbackForceY = -220f,
                            inflictHeroDebuffMask = HERO_DEBUFF_CURSE
                        )
                        for (vxDir in floatArrayOf(-1f, 1f)) {
                            for (vyDir in floatArrayOf(-75f, 0f)) {
                                spawnVfx(
                                    stripId = "hell_shadow_bolt",
                                    x = enemy.x + vxDir * 24f,
                                    y = enemy.y - 48f,
                                    scale = 1.40f,
                                    facingRight = vxDir > 0f,
                                    durationSec = 1.8f,
                                    friendly = false,
                                    vx = vxDir * 235f,
                                    vy = vyDir,
                                    damage = enemy.kind.baseContactDmg * 0.56f * dmgMult,
                                    hitRadius = 30f,
                                    spawnsOnExpireStripId = "dark_vfx_01_impact",
                                    knockbackForceX = 270f,
                                    knockbackForceY = -190f,
                                    inflictHeroDebuffMask = HERO_DEBUFF_CURSE
                                )
                            }
                        }
                        0.34f
                    }
                    else -> {
                        // Heavy Scythe Cleave!
                        val cleaveX = enemy.x + dir * 74f
                        val cleaveY = enemy.y - 44f
                        spawnVfx("hell_x_slash", cleaveX, cleaveY, 1.85f, enemy.facingRight, 0.42f, friendly = false)
                        val hitHero = damageHeroIfInRange(
                            cx = cleaveX,
                            cy = cleaveY,
                            radius = 102f,
                            rawDmg = enemy.kind.baseContactDmg * dmgMult,
                            playerX = playerX,
                            playerY = playerY,
                            sourceX = enemy.x,
                            knockbackForceX = 410f,
                            knockbackLaunchVy = -250f,
                            heroDebuffMask = HERO_DEBUFF_CURSE or HERO_DEBUFF_SLOW
                        )
                        if (hitHero) triggerHitStop(0.055f)
                        0.34f
                    }
                }
            }

            HellEnemyKind.REAPER_WRAITH -> {
                damageHeroIfInRange(
                    cx = enemy.x,
                    cy = enemy.y - 12f,
                    radius = 44f,
                    rawDmg = enemy.kind.baseContactDmg * dmgMult,
                    playerX = playerX,
                    playerY = playerY,
                    heroDebuffMask = HERO_DEBUFF_CURSE
                )
                0.08f
            }

            HellEnemyKind.NECROMANCER -> {
                if (enemy.activeSkillIndex == 1) {
                    spawnVfx(
                        stripId = "dark_vfx_02_phantom",
                        x = enemy.x,
                        y = enemy.y - 46f,
                        scale = 1.55f,
                        facingRight = enemy.facingRight,
                        durationSec = 0.80f,
                        friendly = false
                    )
                    spawnVfx(
                        stripId = "hell_meteor_shadow",
                        x = leadX,
                        y = playerY - 2f,
                        scale = 1.25f,
                        facingRight = true,
                        durationSec = 0.44f + difficulty.telegraphBonusSec,
                        friendly = false,
                        spawnsOnExpireStripId = "hell_shadow_spikes",
                        spawnsOnExpireDamage = enemy.kind.baseContactDmg * 1.0f * dmgMult,
                        spawnsOnExpireRadius = 54f,
                        knockbackForceX = 290f,
                        knockbackForceY = -205f,
                        inflictHeroDebuffMask = HERO_DEBUFF_CURSE or HERO_DEBUFF_SLOW
                    )
                } else {
                    val spawnX = enemy.x + dir * 24f
                    val spawnY = enemy.y - 38f
                    val targetY = playerY - 26f
                    val len = hypot(leadX - spawnX, targetY - spawnY).coerceAtLeast(1f)
                    val spd = 235f
                    spawnVfx(
                        stripId = "dark_vfx_01_bolt",
                        x = spawnX,
                        y = spawnY,
                        scale = 1.50f,
                        facingRight = leadX >= enemy.x,
                        durationSec = 2.0f,
                        friendly = false,
                        vx = ((leadX - spawnX) / len) * spd,
                        vy = ((targetY - spawnY) / len) * spd,
                        damage = enemy.kind.baseContactDmg * 0.82f * dmgMult,
                        hitRadius = 26f,
                        spawnsOnExpireStripId = "dark_vfx_01_impact",
                        spawnsOnExpireDamage = 0f,
                        knockbackForceX = 240f,
                        knockbackForceY = -180f,
                        inflictHeroDebuffMask = HERO_DEBUFF_CURSE
                    )
                }
                0.12f
            }

            HellEnemyKind.GOBLIN -> {
                if (enemy.activeSkillIndex == 1) {
                    val lungeX = safeCoerceIn(enemy.x + dir * 28f, enemy.minZoneX, enemy.maxZoneX)
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, lungeX, playerX, playerY)
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 26f,
                        cy = enemy.y - 22f,
                        radius = 48f,
                        rawDmg = enemy.kind.baseContactDmg * 1.15f * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = enemy.x,
                        knockbackForceX = 240f,
                        knockbackLaunchVy = -180f,
                        heroDebuffMask = HERO_DEBUFF_POISON
                    )
                } else {
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 24f,
                        cy = enemy.y - 22f,
                        radius = 42f,
                        rawDmg = enemy.kind.baseContactDmg * dmgMult,
                        playerX = playerX,
                        playerY = playerY
                    )
                }
                0.08f
            }

            HellEnemyKind.MUSHROOM -> {
                if (enemy.activeSkillIndex == 1) {
                    spawnVfx(
                        stripId = "acid_vfx_01_burst",
                        x = enemy.x,
                        y = enemy.y - 28f,
                        scale = 2.0f,
                        facingRight = enemy.facingRight,
                        durationSec = 0.72f,
                        friendly = false,
                        damage = enemy.kind.baseContactDmg * 0.90f * dmgMult,
                        hitRadius = 68f,
                        knockbackForceX = 260f,
                        knockbackForceY = -185f,
                        inflictHeroDebuffMask = HERO_DEBUFF_POISON or HERO_DEBUFF_SLOW
                    )
                } else {
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 28f,
                        cy = enemy.y - 26f,
                        radius = 54f,
                        rawDmg = enemy.kind.baseContactDmg * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = enemy.x,
                        knockbackForceX = 270f,
                        knockbackLaunchVy = -195f
                    )
                }
                0.12f
            }

            HellEnemyKind.FLYING_EYE -> {
                if (enemy.activeSkillIndex == 1) {
                    val spawnX = enemy.x + dir * 16f
                    val spawnY = enemy.y - 16f
                    val targetY = playerY - 24f
                    val len = hypot(leadX - spawnX, targetY - spawnY).coerceAtLeast(1f)
                    val spd = 220f
                    spawnVfx(
                        stripId = "dark_vfx_01_bolt",
                        x = spawnX,
                        y = spawnY,
                        scale = 1.25f,
                        facingRight = leadX >= enemy.x,
                        durationSec = 1.9f,
                        friendly = false,
                        vx = ((leadX - spawnX) / len) * spd,
                        vy = ((targetY - spawnY) / len) * spd,
                        damage = enemy.kind.baseContactDmg * 0.78f * dmgMult,
                        hitRadius = 24f,
                        spawnsOnExpireStripId = "dark_vfx_01_impact",
                        spawnsOnExpireDamage = 0f,
                        inflictHeroDebuffMask = HERO_DEBUFF_CURSE
                    )
                } else {
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 22f,
                        cy = enemy.y - 18f,
                        radius = 48f,
                        rawDmg = enemy.kind.baseContactDmg * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = enemy.x,
                        knockbackForceX = 245f,
                        knockbackLaunchVy = -180f,
                        heroDebuffMask = HERO_DEBUFF_CURSE
                    )
                }
                0.09f
            }

            HellEnemyKind.MINOTAUR -> {
                if (enemy.activeSkillIndex == 1) {
                    val chargeX = safeCoerceIn(enemy.x + dir * 68f, enemy.minZoneX, enemy.maxZoneX)
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, chargeX, playerX, playerY)
                    spawnVfx("hell_fire_dash", enemy.x - dir * 16f, enemy.y - 26f, 1.35f, enemy.facingRight, 0.42f, friendly = false)
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 32f,
                        cy = enemy.y - 36f,
                        radius = 74f,
                        rawDmg = enemy.kind.baseContactDmg * 1.25f * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = enemy.x,
                        knockbackForceX = 380f,
                        knockbackLaunchVy = -220f
                    )
                    0.22f
                } else {
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 42f,
                        cy = enemy.y - 36f,
                        radius = 68f,
                        rawDmg = enemy.kind.baseContactDmg * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = enemy.x,
                        knockbackForceX = 340f,
                        knockbackLaunchVy = -210f
                    )
                    0.16f
                }
            }

            HellEnemyKind.GORGON -> {
                if (enemy.activeSkillIndex == 1) {
                    val spawnX = enemy.x + dir * 24f
                    val spawnY = enemy.y - 38f
                    spawnVfx(
                        stripId = "petrify_gaze",
                        x = spawnX,
                        y = spawnY,
                        scale = 1.55f,
                        facingRight = enemy.facingRight,
                        durationSec = 1.35f,
                        friendly = false,
                        vx = dir * 245f,
                        damage = enemy.kind.baseContactDmg * 0.85f * dmgMult,
                        hitRadius = 32f,
                        spawnsOnExpireStripId = "acid_vfx_02_end",
                        spawnsOnExpireDamage = enemy.kind.baseContactDmg * 0.35f * dmgMult,
                        spawnsOnExpireRadius = 40f,
                        knockbackForceX = 260f,
                        knockbackForceY = -190f,
                        inflictHeroDebuffMask = HERO_DEBUFF_SLOW or HERO_DEBUFF_POISON
                    )
                } else {
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 34f,
                        cy = enemy.y - 34f,
                        radius = 56f,
                        rawDmg = enemy.kind.baseContactDmg * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = enemy.x,
                        knockbackForceX = 250f,
                        knockbackLaunchVy = -185f,
                        heroDebuffMask = HERO_DEBUFF_POISON
                    )
                }
                0.12f
            }

            HellEnemyKind.KITSUNE -> {
                if (enemy.activeSkillIndex == 1) {
                    spawnVfx("hell_x_slash", enemy.x + dir * 32f, enemy.y - 32f, 1.35f, enemy.facingRight, 0.36f, friendly = false)
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 34f,
                        cy = enemy.y - 30f,
                        radius = 58f,
                        rawDmg = enemy.kind.baseContactDmg * 1.15f * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = enemy.x,
                        knockbackForceX = 275f,
                        knockbackLaunchVy = -195f,
                        heroDebuffMask = HERO_DEBUFF_BURN or HERO_DEBUFF_CURSE
                    )
                } else {
                    val spawnX = enemy.x + dir * 20f
                    val spawnY = enemy.y - 34f
                    val targetY = playerY - 26f
                    val len = hypot(leadX - spawnX, targetY - spawnY).coerceAtLeast(1f)
                    val spd = 240f
                    val baseVx = ((leadX - spawnX) / len) * spd
                    val baseVy = ((targetY - spawnY) / len) * spd
                    for (vySpread in floatArrayOf(-24f, 20f)) {
                        spawnVfx(
                            stripId = "kitsune_fox_fire",
                            x = spawnX,
                            y = spawnY,
                            scale = 0.92f,
                            facingRight = leadX >= enemy.x,
                            durationSec = 1.75f,
                            friendly = false,
                            vx = baseVx,
                            vy = baseVy + vySpread,
                            damage = enemy.kind.baseContactDmg * 0.68f * dmgMult,
                            hitRadius = 26f,
                            spawnsOnExpireStripId = "fire_worm_explosion",
                            spawnsOnExpireDamage = enemy.kind.baseContactDmg * 0.40f * dmgMult,
                            spawnsOnExpireRadius = 40f,
                            knockbackForceX = 250f,
                            knockbackForceY = -185f,
                            inflictHeroDebuffMask = HERO_DEBUFF_BURN
                        )
                    }
                }
                0.11f
            }

            HellEnemyKind.FROST_GUARDIAN -> {
                tickBossSlam = true
                when (enemy.activeSkillIndex) {
                    1 -> {
                        val pillarCount = when {
                            enemy.phaseThreeTriggered -> 4
                            enemy.phaseTwoTriggered -> 3
                            else -> 2
                        }
                        for (p in 0 until pillarCount) {
                            val px = safeCoerceIn(
                                leadX + (p - (pillarCount - 1) * 0.5f) * 86f,
                                enemy.minZoneX,
                                enemy.maxZoneX
                            )
                            spawnVfx(
                                stripId = "frost_ice_wall",
                                x = px,
                                y = enemy.y - 24f,
                                scale = 1.62f,
                                facingRight = px >= enemy.x,
                                durationSec = 0.96f,
                                friendly = false,
                                damage = enemy.kind.baseContactDmg * 0.72f * dmgMult,
                                hitRadius = 52f,
                                delayBeforeHitSec = 0.22f,
                                knockbackForceX = 340f,
                                knockbackForceY = -220f,
                                inflictHeroDebuffMask = HERO_DEBUFF_SLOW
                            )
                        }
                        0.32f
                    }
                    2 -> {
                        spawnVfx(
                            stripId = "jorm_storm_field",
                            x = enemy.x,
                            y = enemy.y - 48f,
                            scale = 1.95f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.85f,
                            friendly = false,
                            damage = enemy.kind.baseContactDmg * 0.78f * dmgMult,
                            hitRadius = 118f,
                            knockbackForceX = 430f,
                            knockbackForceY = -265f,
                            inflictHeroDebuffMask = HERO_DEBUFF_SLOW or HERO_DEBUFF_CURSE
                        )
                        spawnVfx("jorm_water_geyser", enemy.x, enemy.y - 36f, 1.85f, enemy.facingRight, 0.72f, friendly = false)
                        0.40f
                    }
                    3 -> {
                        // Cryo Lance Fan: sweeping glacial crescents + mid-range lightning strike!
                        val count = if (enemy.phaseTwoTriggered) 5 else 3
                        val aimDir = if (playerX >= enemy.x) 1f else -1f
                        for (c in 0 until count) {
                            val spreadVy = (c - (count - 1) * 0.5f) * 34f
                            spawnVfx(
                                stripId = "slash_crescent_ice",
                                x = enemy.x + aimDir * 34f,
                                y = enemy.y - 48f,
                                scale = 1.38f,
                                facingRight = aimDir > 0f,
                                durationSec = 1.65f,
                                friendly = false,
                                vx = aimDir * 270f,
                                vy = spreadVy,
                                damage = enemy.kind.baseContactDmg * 0.62f * dmgMult,
                                hitRadius = 34f,
                                knockbackForceX = 310f,
                                knockbackForceY = -195f,
                                inflictHeroDebuffMask = HERO_DEBUFF_SLOW
                            )
                        }
                        spawnVfx(
                            stripId = "jorm_lightning_strike",
                            x = safeCoerceIn(leadX, enemy.minZoneX + 16f, enemy.maxZoneX - 16f),
                            y = enemy.homeY - 62f,
                            scale = 1.55f,
                            facingRight = aimDir > 0f,
                            durationSec = 0.65f,
                            friendly = false,
                            damage = enemy.kind.baseContactDmg * 0.70f * dmgMult,
                            hitRadius = 48f,
                            delayBeforeHitSec = 0.18f,
                            inflictHeroDebuffMask = HERO_DEBUFF_SLOW or HERO_DEBUFF_CURSE
                        )
                        0.30f
                    }
                    else -> {
                        val cleaveX = enemy.x + dir * 84f
                        val cleaveY = enemy.y - 44f
                        val hitHero = damageHeroIfInRange(
                            cx = cleaveX,
                            cy = cleaveY,
                            radius = 114f,
                            rawDmg = enemy.kind.baseContactDmg * dmgMult,
                            playerX = playerX,
                            playerY = playerY,
                            sourceX = enemy.x,
                            knockbackForceX = 410f,
                            knockbackLaunchVy = -245f,
                            heroDebuffMask = HERO_DEBUFF_SLOW
                        )
                        if (hitHero) triggerHitStop(0.055f)
                        spawnVfx(
                            stripId = "frost_ice_wall",
                            x = enemy.x + dir * 92f,
                            y = enemy.y - 24f,
                            scale = 1.55f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.78f,
                            friendly = false,
                            vx = dir * 130f,
                            damage = enemy.kind.baseContactDmg * 0.58f * dmgMult,
                            hitRadius = 48f,
                            knockbackForceX = 330f,
                            knockbackForceY = -210f,
                            inflictHeroDebuffMask = HERO_DEBUFF_SLOW
                        )
                        0.34f
                    }
                }
            }

            HellEnemyKind.SLIME -> {
                spawnVfx(
                    stripId = "slime_splat_fx",
                    x = enemy.x + dir * 24f,
                    y = enemy.y - 14f,
                    scale = 1.25f,
                    facingRight = enemy.facingRight,
                    durationSec = 0.68f,
                    friendly = false,
                    damage = enemy.kind.baseContactDmg * dmgMult,
                    hitRadius = 48f,
                    knockbackForceX = 210f,
                    knockbackForceY = -150f,
                    inflictHeroDebuffMask = HERO_DEBUFF_POISON or HERO_DEBUFF_SLOW
                )
                0.08f
            }

            HellEnemyKind.BAT -> {
                damageHeroIfInRange(
                    cx = enemy.x + dir * 18f,
                    cy = enemy.y - 18f,
                    radius = 44f,
                    rawDmg = enemy.kind.baseContactDmg * dmgMult,
                    playerX = playerX,
                    playerY = playerY,
                    sourceX = enemy.x,
                    knockbackForceX = 200f,
                    knockbackLaunchVy = -140f
                )
                0.07f
            }

            HellEnemyKind.RAT -> {
                damageHeroIfInRange(
                    cx = enemy.x + dir * 20f,
                    cy = enemy.y - 14f,
                    radius = 42f,
                    rawDmg = enemy.kind.baseContactDmg * dmgMult,
                    playerX = playerX,
                    playerY = playerY,
                    sourceX = enemy.x,
                    knockbackForceX = 185f,
                    knockbackLaunchVy = -125f,
                    heroDebuffMask = HERO_DEBUFF_POISON
                )
                0.06f
            }

            HellEnemyKind.KARASU_TENGU,
            HellEnemyKind.YAMABUSHI_TENGU -> {
                if (enemy.activeSkillIndex == 1) {
                    spawnVfx(
                        stripId = "tengu_gale_slash",
                        x = enemy.x + dir * 26f,
                        y = enemy.y - 34f,
                        scale = 1.45f,
                        facingRight = enemy.facingRight,
                        durationSec = 1.15f,
                        friendly = false,
                        vx = dir * 265f,
                        damage = enemy.kind.baseContactDmg * 0.88f * dmgMult,
                        hitRadius = 34f,
                        knockbackForceX = 285f,
                        knockbackForceY = -185f,
                        inflictHeroDebuffMask = HERO_DEBUFF_SLOW
                    )
                } else {
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 34f,
                        cy = enemy.y - 34f,
                        radius = 60f,
                        rawDmg = enemy.kind.baseContactDmg * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = enemy.x,
                        knockbackForceX = 275f,
                        knockbackLaunchVy = -185f
                    )
                }
                0.13f
            }

            HellEnemyKind.FALLEN_KING -> {
                tickBossSlam = true
                when (enemy.activeSkillIndex) {
                    1 -> {
                        // Royal Dash-Cleave: high-speed lunge leaving golden-crimson slash waves!
                        val startX = enemy.x
                        val dashTargetX = safeCoerceIn(
                            enemy.x + dir * 136f,
                            enemy.minZoneX,
                            enemy.maxZoneX
                        )
                        enemy.x = dashTargetX
                        spawnVfx(
                            stripId = "slash_wave_gold",
                            x = (startX + dashTargetX) * 0.5f,
                            y = enemy.y - 42f,
                            scale = 1.55f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.55f,
                            friendly = false
                        )
                        spawnVfx(
                            stripId = "king_heavy_cleave",
                            x = enemy.x + dir * 48f,
                            y = enemy.y - 38f,
                            scale = 1.85f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.70f,
                            friendly = false,
                            damage = enemy.kind.baseContactDmg * 1.15f * dmgMult,
                            hitRadius = 86f,
                            knockbackForceX = 410f,
                            knockbackForceY = -245f,
                            inflictHeroDebuffMask = HERO_DEBUFF_CURSE
                        )
                        spawnFloatingText("ROYAL DASH-CLEAVE!", enemy.x, enemy.y - 122f, 0xFFFFD24CL, isCrit = true)
                        0.30f
                    }
                    3 -> {
                        // Judgment Pillars: 5 delayed golden-crimson pillars across the throne floor!
                        spawnJudgmentPillars(enemy, pillarCount = 5, dmgMult = dmgMult)
                        spawnFloatingText("JUDGMENT PILLARS!", enemy.x, enemy.y - 122f, 0xFFFFD24CL, isCrit = true)
                        0.34f
                    }
                    4 -> {
                        // Sovereign Dominion Wave: triple sweeping crescent blades + royal shockwave!
                        val aimDir = if (playerX >= enemy.x) 1f else -1f
                        spawnVfx(
                            stripId = "hell_boss_roar_wave",
                            x = enemy.x,
                            y = enemy.y - 54f,
                            scale = 1.85f,
                            facingRight = aimDir > 0f,
                            durationSec = 0.60f,
                            friendly = false
                        )
                        val waveStrips = arrayOf(
                            "slash_crescent_gold",
                            "slash_crescent_crimson",
                            "slash_crescent_gold"
                        )
                        val vySpreads = floatArrayOf(-38f, 0f, 38f)
                        for (w in 0 until 3) {
                            spawnVfx(
                                stripId = waveStrips[w],
                                x = enemy.x + aimDir * 36f,
                                y = enemy.y - 46f,
                                scale = 1.48f,
                                facingRight = aimDir > 0f,
                                durationSec = 1.85f,
                                friendly = false,
                                vx = aimDir * 290f,
                                vy = vySpreads[w],
                                damage = enemy.kind.baseContactDmg * 0.72f * dmgMult,
                                hitRadius = 40f,
                                knockbackForceX = 335f,
                                knockbackForceY = -205f,
                                inflictHeroDebuffMask = HERO_DEBUFF_CURSE or HERO_DEBUFF_SLOW
                            )
                        }
                        spawnFloatingText("DOMINION WAVE!", enemy.x, enemy.y - 122f, 0xFFFFD24CL, isCrit = true)
                        0.32f
                    }
                    else -> {
                        // Sovereign 3-Hit Combo: attack1 (0) -> attack2 (1) -> attack3 (2)
                        val advanceX = safeCoerceIn(enemy.x + dir * 28f, enemy.minZoneX, enemy.maxZoneX)
                        enemy.x = clampEnemyMoveAgainstPlayer(enemy, advanceX, playerX, playerY)
                        val slashStrip = when (enemy.attackVariant) {
                            1 -> "slash_arc_crimson"
                            2 -> "king_heavy_cleave"
                            else -> "slash_arc_gold"
                        }
                        val comboMult = when (enemy.attackVariant) {
                            1 -> 1.08f
                            2 -> 1.28f
                            else -> 0.96f
                        }
                        spawnVfx(
                            stripId = slashStrip,
                            x = enemy.x + dir * 48f,
                            y = enemy.y - 42f,
                            scale = if (enemy.attackVariant == 2) 1.75f else 1.48f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.48f,
                            friendly = false
                        )
                        val hitHero = damageHeroIfInRange(
                            cx = enemy.x + dir * 56f,
                            cy = enemy.y - 42f,
                            radius = if (enemy.attackVariant == 2) 96f else 82f,
                            rawDmg = enemy.kind.baseContactDmg * comboMult * dmgMult,
                            playerX = playerX,
                            playerY = playerY,
                            sourceX = enemy.x,
                            knockbackForceX = if (enemy.attackVariant == 2) 410f else 330f,
                            knockbackLaunchVy = if (enemy.attackVariant == 2) -245f else -200f,
                            heroDebuffMask = if (enemy.attackVariant == 2) {
                                HERO_DEBUFF_CURSE or HERO_DEBUFF_SLOW
                            } else {
                                HERO_DEBUFF_CURSE
                            }
                        )
                        if (hitHero) triggerHitStop(0.055f)
                        0.26f
                    }
                }
            }

            HellEnemyKind.MINOTAUR_WARLORD -> {
                if (enemy.activeSkillIndex == 1) {
                    val chargeX = safeCoerceIn(enemy.x + dir * 74f, enemy.minZoneX, enemy.maxZoneX)
                    enemy.x = clampEnemyMoveAgainstPlayer(enemy, chargeX, playerX, playerY)
                    spawnVfx(
                        stripId = "king_heavy_cleave",
                        x = enemy.x + dir * 34f,
                        y = enemy.y - 40f,
                        scale = 1.72f,
                        facingRight = enemy.facingRight,
                        durationSec = 0.74f,
                        friendly = false,
                        damage = enemy.kind.baseContactDmg * 1.20f * dmgMult,
                        hitRadius = 82f,
                        knockbackForceX = 410f,
                        knockbackForceY = -245f,
                        inflictHeroDebuffMask = HERO_DEBUFF_SLOW
                    )
                    0.28f
                } else {
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 44f,
                        cy = enemy.y - 40f,
                        radius = 74f,
                        rawDmg = enemy.kind.baseContactDmg * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = enemy.x,
                        knockbackForceX = 360f,
                        knockbackLaunchVy = -220f
                    )
                    0.18f
                }
            }

            HellEnemyKind.GORGON_QUEEN -> {
                if (enemy.activeSkillIndex == 1) {
                    for (vySpread in floatArrayOf(-24f, 20f)) {
                        spawnVfx(
                            stripId = "petrify_gaze",
                            x = enemy.x + dir * 24f,
                            y = enemy.y - 40f,
                            scale = 1.65f,
                            facingRight = enemy.facingRight,
                            durationSec = 1.40f,
                            friendly = false,
                            vx = dir * 265f,
                            vy = vySpread,
                            damage = enemy.kind.baseContactDmg * 0.78f * dmgMult,
                            hitRadius = 34f,
                            knockbackForceX = 275f,
                            knockbackForceY = -195f,
                            inflictHeroDebuffMask = HERO_DEBUFF_SLOW or HERO_DEBUFF_POISON or HERO_DEBUFF_CURSE
                        )
                    }
                    0.18f
                } else {
                    damageHeroIfInRange(
                        cx = enemy.x + dir * 36f,
                        cy = enemy.y - 36f,
                        radius = 62f,
                        rawDmg = enemy.kind.baseContactDmg * dmgMult,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = enemy.x,
                        knockbackForceX = 265f,
                        knockbackLaunchVy = -190f,
                        heroDebuffMask = HERO_DEBUFF_POISON
                    )
                    0.14f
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
        applyArmorShredSec: Float,
        stunSec: Float,
        knockbackDir: Float,
        applySlowSec: Float = 0f,
        applyPoisonSec: Float = 0f,
        knockbackForceX: Float = 95f,
        knockbackLaunchUpVy: Float = 0f,
        attackerX: Float = cx - knockbackDir * 40f,
        backstabAttackerX: Float? = null
    ): PlayerHitResult {
        var hitCount = 0
        var anyCrit = false
        var anyBackstab = false
        for (i in enemies.indices) {
            val e = enemies[i]
            if (!e.isAlive) continue
            val ex = e.x
            val ey = e.y - e.kind.heightPx * 0.5f
            if (hypot(ex - cx, ey - cy) <= radius + e.kind.halfWidth) {
                hitCount++
                val single = applySingleEnemyHit(
                    e = e,
                    baseDmg = baseDmg,
                    forceCrit = forceCrit,
                    applyBurn = applyBurn,
                    applyArmorShredSec = applyArmorShredSec,
                    stunSec = stunSec,
                    knockbackDir = knockbackDir,
                    applySlowSec = applySlowSec,
                    applyPoisonSec = applyPoisonSec,
                    knockbackForceX = knockbackForceX,
                    knockbackLaunchUpVy = knockbackLaunchUpVy,
                    attackerX = attackerX,
                    backstabAttackerX = backstabAttackerX
                )
                if (single.crit) anyCrit = true
                if (single.backstab) anyBackstab = true
            }
        }
        return PlayerHitResult(hitCount = hitCount, anyCrit = anyCrit, anyBackstab = anyBackstab)
    }

    private data class SingleHitOut(val crit: Boolean, val backstab: Boolean)

    private fun applySingleEnemyHit(
        e: HellEnemyEntity,
        baseDmg: Float,
        forceCrit: Boolean,
        applyBurn: Boolean,
        applyArmorShredSec: Float,
        stunSec: Float,
        knockbackDir: Float,
        applySlowSec: Float = 0f,
        applyPoisonSec: Float = 0f,
        knockbackForceX: Float = 95f,
        knockbackLaunchUpVy: Float = 0f,
        attackerX: Float = e.x - knockbackDir * 40f,
        backstabAttackerX: Float? = null
    ): SingleHitOut {
        if (blockDamageIfInvulnerable(e)) return SingleHitOut(crit = false, backstab = false)
        if (e.kind == HellEnemyKind.MIMIC && e.isDisguisedChest) {
            wakeDisguisedMimic(e, (backstabAttackerX ?: e.x) - e.x)
        }
        val effectiveCritChance = activeForm.critChance +
            (if (heroOverdriveSec > 0f) 0.20f else 0f) +
            (if (heroBuffHasteSec > 0f) 0.15f else 0f) +
            (if (wizAegisBuffSec > 0f) 0.15f else 0f) +
            (if (wizSovereignBlessSec > 0f) 0.25f else 0f)
        val isCrit = forceCrit || (nextUnitFloat() < effectiveCritChance)
        val isBackstab = backstabAttackerX != null &&
            !e.isDisguisedChest &&
            ((backstabAttackerX < e.x && e.facingRight) || (backstabAttackerX > e.x && !e.facingRight))
        val comboMult = 1f + rpgComboBonusPercent * 0.01f
        var dmg = baseDmg * comboMult * (if (isCrit) activeForm.critMultiplier else 1f)
        if (heroOverdriveSec > 0f) dmg *= 1.30f
        if (wizAegisBuffSec > 0f) dmg *= 1.30f
        if (wizSovereignBlessSec > 0f) dmg *= 1.40f
        if (heroDebuffCurseSec > 0f) dmg *= 0.75f
        if (isBackstab) dmg *= 1.45f
        if (applyArmorShredSec > 0f && e.buffFortifySec > 0f) {
            e.buffFortifySec = 0f
            spawnFloatingText("SHATTERED!", e.x, e.y - e.kind.heightPx - 18f, 0xFFFFD644L, isCrit = true)
        }
        if (e.buffFortifySec > 0f) dmg *= 0.70f
        if (e.armorShredRemainingSec > 0f) dmg *= 1.25f

        e.hp -= dmg
        e.hurtFlashSec = 0.18f
        e.isProvoked = true
        rpgComboCount = (rpgComboCount + 1).coerceAtMost(99)
        rpgComboDecaySec = RPG_COMBO_DECAY_SEC
        if (isCrit) {
            triggerHitStop(0.042f)
        }
        val vfxY = e.y - e.kind.heightPx * 0.5f
        if (applyBurn) {
            val fresh = e.burnRemainingSec <= 0.25f
            e.burnRemainingSec = 4.0f
            e.burnTickAccumSec = 0f
            if (fresh) {
                spawnVfx("status_debuff_burn_break", e.x, vfxY, 1.20f, true, 0.58f, friendly = true)
                tickDebuffApplied = true
            }
        }
        if (applyArmorShredSec > 0f) {
            val fresh = e.armorShredRemainingSec <= 0.25f
            e.armorShredRemainingSec = maxOf(e.armorShredRemainingSec, applyArmorShredSec)
            if (fresh) {
                spawnVfx("status_debuff_burn_break", e.x, vfxY, 1.20f, true, 0.58f, friendly = true)
                tickDebuffApplied = true
            }
        }
        if (applySlowSec > 0f) {
            val fresh = e.slowRemainingSec <= 0.25f
            e.slowRemainingSec = maxOf(e.slowRemainingSec, applySlowSec)
            if (fresh) {
                spawnVfx("status_debuff_curse", e.x, vfxY, 1.20f, true, 0.58f, friendly = true)
                tickDebuffApplied = true
            }
        }
        if (applyPoisonSec > 0f) {
            val fresh = e.poisonRemainingSec <= 0.25f
            e.poisonRemainingSec = maxOf(e.poisonRemainingSec, applyPoisonSec)
            e.poisonTickAccumSec = 0f
            if (fresh) {
                spawnVfx("status_debuff_poison", e.x, vfxY, 1.20f, true, 0.58f, friendly = true)
                tickDebuffApplied = true
            }
        }
        if (stunSec > 0f) {
            e.stunRemainingSec = maxOf(e.stunRemainingSec, if (isBossKind(e.kind)) stunSec * 0.45f else stunSec)
        }
        val kbForce = if (isCrit) maxOf(knockbackForceX, 190f) else knockbackForceX
        val kbLaunch = if (isCrit) minOf(knockbackLaunchUpVy, -110f) else knockbackLaunchUpVy
        if (kbForce > 0f && e.aiState != HellEnemyAiState.OPENING && e.aiState != HellEnemyAiState.TRANSFORM) {
            applyEnemyKnockback(e, attackerX, kbForce, kbLaunch)
            if (!isBossKind(e.kind) && e.aiState != HellEnemyAiState.ATTACK && e.aiState != HellEnemyAiState.JUMPING) {
                e.aiState = HellEnemyAiState.HURT
                e.stateTimerSec = 0.22f
            }
        }
        val txt = when {
            isCrit && isBackstab -> "-${dmg.roundToInt()} BACKSTAB CRIT!"
            isBackstab -> "-${dmg.roundToInt()} BACKSTAB!"
            isCrit -> "-${dmg.roundToInt()} CRIT!"
            else -> "-${dmg.roundToInt()}"
        }
        val col = when {
            isBackstab -> 0xFFE08AFFL
            isCrit -> activeForm.accentColorArgb
            applyBurn -> 0xFFFFAA44L
            else -> 0xFFFFF2D0L
        }
        spawnFloatingText(txt, e.x, e.y - e.kind.heightPx - 6f, col, isCrit = isCrit || isBackstab)
        return SingleHitOut(crit = isCrit, backstab = isBackstab)
    }

    private fun triggerHeroKnockback(sourceX: Float, forceX: Float, launchUpVy: Float) {
        if (forceX <= 0f) return
        val dir = if (heroKnockbackTargetDir(sourceX) >= 0f) 1f else -1f
        val hasGuard = heroSuperArmorSec > 0f || heroShieldHp > 0f
        if (hasGuard) {
            heroKnockbackVx = dir * (forceX * 0.15f)
            pendingHeroLaunchVy = 0f
            heroKnockbackTimeSec = 0.09f
            spawnFloatingText("GUARD!", lastKnownPlayerX, lastKnownPlayerY - 76f, 0xFFFFE072L, isCrit = true)
        } else {
            val clampedForce = forceX.coerceIn(240f, 430f)
            val duration = (0.24f + ((clampedForce - 240f) / 190f) * 0.10f).coerceIn(0.24f, 0.34f)
            heroKnockbackVx = dir * clampedForce
            pendingHeroLaunchVy = launchUpVy.coerceIn(-265f, -190f)
            heroKnockbackTimeSec = duration
            rpgComboCount = 0
            rpgComboDecaySec = 0f
            if (clampedForce >= 280f) {
                spawnFloatingText("KNOCKBACK!", lastKnownPlayerX, lastKnownPlayerY - 76f, 0xFFFF7A54L, isCrit = true)
            }
        }
    }

    private fun heroKnockbackTargetDir(sourceX: Float): Float {
        val dx = lastKnownPlayerX - sourceX
        return if (abs(dx) >= 1f) {
            if (dx >= 0f) 1f else -1f
        } else {
            1f
        }
    }

    private fun applyHeroDebuffsFromHit(mask: Int, playerX: Float, playerY: Float) {
        if (mask == 0 || heroShieldHp > 0f || heroOverdriveSec > 0f) return
        val vfxY = playerY - 28f
        if ((mask and HERO_DEBUFF_BURN) != 0) {
            heroDebuffBurnSec = maxOf(heroDebuffBurnSec, 4.0f)
            heroBurnTickAccumSec = 0f
            spawnVfx("status_debuff_burn_break", playerX, vfxY, 1.30f, true, 0.58f, friendly = false)
            spawnFloatingText("BURNED!", playerX, playerY - 76f, 0xFFFF9A44L, isCrit = true)
            tickDebuffApplied = true
        }
        if ((mask and HERO_DEBUFF_POISON) != 0) {
            heroDebuffPoisonSec = maxOf(heroDebuffPoisonSec, 4.5f)
            heroPoisonTickAccumSec = 0f
            spawnVfx("status_debuff_poison", playerX, vfxY, 1.30f, true, 0.58f, friendly = false)
            spawnFloatingText("POISONED!", playerX, playerY - 82f, 0xFF9DF06AL, isCrit = true)
            tickDebuffApplied = true
        }
        if ((mask and HERO_DEBUFF_CURSE) != 0) {
            heroDebuffCurseSec = maxOf(heroDebuffCurseSec, 4.5f)
            spawnVfx("status_debuff_curse", playerX, vfxY, 1.30f, true, 0.58f, friendly = false)
            spawnFloatingText("CURSED!", playerX, playerY - 88f, 0xFFC87CFFL, isCrit = true)
            tickDebuffApplied = true
        }
        if ((mask and HERO_DEBUFF_SLOW) != 0) {
            heroDebuffSlowSec = maxOf(heroDebuffSlowSec, 3.5f)
            spawnVfx("status_debuff_curse", playerX, vfxY, 1.25f, true, 0.55f, friendly = false)
            spawnFloatingText("SLOWED!", playerX, playerY - 94f, 0xFF7CE8FFL, isCrit = true)
            tickDebuffApplied = true
        }
    }

    private fun damageHeroIfInRange(
        cx: Float,
        cy: Float,
        radius: Float,
        rawDmg: Float,
        playerX: Float,
        playerY: Float,
        sourceX: Float = cx,
        knockbackForceX: Float = 0f,
        knockbackLaunchVy: Float = 0f,
        heroDebuffMask: Int = 0
    ): Boolean {
        if (heroInvulnSec > 0f || heroHp <= 0f) return false
        val py = playerY - 28f
        if (hypot(playerX - cx, py - cy) > radius + 18f) return false
        lastKnownPlayerX = playerX
        lastKnownPlayerY = playerY
        val effectiveDr = (
            activeForm.damageReduction +
                (if (heroBuffAegisSec > 0f) 0.25f else 0f) +
                (if (wizManaWardSec > 0f) 0.35f else 0f) +
                (if (wizSovereignBlessSec > 0f) 0.30f else 0f)
            ).coerceAtMost(0.72f)
        val mitigated = (rawDmg * (1f - effectiveDr)).coerceAtLeast(6f)
        var remaining = mitigated
        if (heroShieldHp > 0f && heroShieldRemainingSec > 0f) {
            val absorbed = minOf(heroShieldHp, remaining)
            heroShieldHp -= absorbed
            remaining -= absorbed
            if (heroShieldHp <= 0.5f) {
                heroShieldHp = 0f
                heroShieldRemainingSec = 0f
            }
            if (absorbed >= 1f) {
                spawnFloatingText("SHIELD -${absorbed.roundToInt()}", playerX, playerY - 72f, 0xFFFFE072L)
            }
        }
        if (remaining > 0f) {
            heroHp = (heroHp - remaining).coerceAtLeast(0f)
            heroSp = (heroSp + 2.5f).coerceAtMost(activeForm.maxSp)
            heroHurtFlashSec = 0.22f
            tickHeroHurt = true
            if (heroSuperArmorSec <= 0f) {
                heroAnimClip = "hurt"
                heroActionLockSec = 0.18f
                heroAnimElapsedMs = 0L
            }
            spawnFloatingText("-${remaining.roundToInt()}", playerX, playerY - 58f, 0xFFFF5260L)
            applyHeroDebuffsFromHit(heroDebuffMask, playerX, playerY)
        }
        if (knockbackForceX > 0f) {
            triggerHeroKnockback(sourceX, knockbackForceX, knockbackLaunchVy)
        }
        heroInvulnSec = 0.42f
        return true
    }

    private fun handleEnemyDeath(enemy: HellEnemyEntity): EnemyTickOut {
        enemy.hp = 0f
        enemy.aiState = HellEnemyAiState.DEAD
        enemy.animElapsedMs = 0L
        enemy.burnRemainingSec = 0f
        enemy.poisonRemainingSec = 0f
        enemy.slowRemainingSec = 0f
        enemy.armorShredRemainingSec = 0f
        enemy.stunRemainingSec = 0f
        enemy.buffEnrageSec = 0f
        enemy.buffFortifySec = 0f
        enemy.enrageTriggered = false
        enemy.bossAwakened = false
        enemy.phaseThreeTriggered = false
        enemy.summonedBossTriggered = false
        enemy.invulnerableSec = 0f
        enemy.invulnTextCooldownSec = 0f
        enemy.isDisguisedChest = false
        if (enemy.slotId >= DYNAMIC_SUMMON_SLOT_BASE) {
            pendingCleanupDynamicSummons = true
        }
        enemy.respawnRemainingSec = if (enemy.isSummonedMinion) 99_999f else respawnDurationFor(enemy.kind)
        if (isBossKind(enemy.kind) && !enemy.isSummonedBossAlly) {
            tickBossDefeated = true
            when (enemy.kind) {
                HellEnemyKind.UNDEAD_EXECUTIONER -> despawnSummonedWraiths(enemy.sectionIndex)
                HellEnemyKind.DEMON_LORD -> markDynamicSummonsDeadInSection(4)
                HellEnemyKind.FROST_GUARDIAN -> markDynamicSummonsDeadInSection(7)
                HellEnemyKind.FALLEN_KING -> markDynamicSummonsDeadInSection(8)
                else -> Unit
            }
        } else if (enemy.kind == HellEnemyKind.NECROMANCER) {
            despawnNecroMinions()
        }
        heroSp = (heroSp + 4f).coerceAtMost(activeForm.maxSp)
        val soulGain = when (enemy.kind) {
            HellEnemyKind.SKELETON, HellEnemyKind.GOBLIN, HellEnemyKind.FLYING_EYE -> 14f
            HellEnemyKind.REAPER_WRAITH -> 12f
            HellEnemyKind.FIRE_WORM, HellEnemyKind.MUSHROOM -> 20f
            HellEnemyKind.MIMIC, HellEnemyKind.KITSUNE, HellEnemyKind.GORGON -> 25f
            HellEnemyKind.EVIL_WIZARD -> 28f
            HellEnemyKind.NECROMANCER, HellEnemyKind.MINOTAUR -> 30f
            HellEnemyKind.DEMON_LORD, HellEnemyKind.UNDEAD_EXECUTIONER -> 65f
            HellEnemyKind.FROST_GUARDIAN -> 75f
            HellEnemyKind.FALLEN_KING -> 90f
            HellEnemyKind.SLIME, HellEnemyKind.RAT, HellEnemyKind.BAT -> 12f
            HellEnemyKind.KARASU_TENGU, HellEnemyKind.YAMABUSHI_TENGU -> 26f
            HellEnemyKind.GORGON_QUEEN -> 34f
            HellEnemyKind.MINOTAUR_WARLORD -> 42f
        }
        addHeroEnergy(soulGain, enemy.x, enemy.y - enemy.kind.heightPx - 26f)
        val gold = if (enemy.isSummonedBossAlly) 0 else goldRewardFor(enemy.kind, difficulty)
        if (gold > 0) {
            spawnFloatingText("+$gold GOLD!", enemy.x, enemy.y - enemy.kind.heightPx - 12f, 0xFFFFD64AL, isCrit = true)
        }
        spawnVfx(
            stripId = if (isBossKind(enemy.kind)) "levi_fire_nova" else "hell_shadow_explosion",
            x = enemy.x,
            y = enemy.y - 28f,
            scale = if (isBossKind(enemy.kind)) 2.15f else 1.15f,
            facingRight = true,
            durationSec = 0.62f,
            friendly = true
        )
        return EnemyTickOut(
            gold = gold,
            trauma = if (isBossKind(enemy.kind)) 0.50f else 0.14f
        )
    }

    private fun despawnSummonedWraiths(sectionIndex: Int = 5) {
        for (i in enemies.indices) {
            val w = enemies[i]
            if (w.kind == HellEnemyKind.REAPER_WRAITH && w.sectionIndex == sectionIndex && w.isAlive) {
                w.hp = 0f
                w.aiState = HellEnemyAiState.DEAD
                w.animElapsedMs = 0L
                w.respawnRemainingSec = 99_999f
                if (w.slotId >= DYNAMIC_SUMMON_SLOT_BASE) {
                    pendingCleanupDynamicSummons = true
                }
            }
        }
    }

    private fun respawnEnemy(enemy: HellEnemyEntity) {
        val hpMult = if (isBossKind(enemy.kind)) difficulty.bossHpMult else difficulty.mobHpMult
        enemy.maxHp = enemy.kind.baseMaxHp * hpMult
        enemy.hp = enemy.maxHp
        enemy.x = enemy.homeX
        enemy.y = enemy.homeY
        enemy.vx = 0f
        enemy.vy = 0f
        enemy.isDisguisedChest = enemy.kind == HellEnemyKind.MIMIC
        enemy.aiState = if (enemy.isDisguisedChest) HellEnemyAiState.IDLE else HellEnemyAiState.PATROL
        enemy.phaseTwoTriggered = false
        enemy.phaseThreeTriggered = false
        enemy.summonedBossTriggered = false
        enemy.invulnerableSec = 0f
        enemy.invulnTextCooldownSec = 0f
        enemy.bossAwakened = false
        enemy.isProvoked = false
        enemy.slowRemainingSec = 0f
        enemy.poisonRemainingSec = 0f
        enemy.burnRemainingSec = 0f
        enemy.buffEnrageSec = 0f
        enemy.buffFortifySec = 0f
        enemy.enrageTriggered = false
        enemy.fortifyCooldownSec = 7.5f
        enemy.closePressureSec = 0f
        enemy.comboFollowUpCharges = 0
        enemy.lastUsedSkillIndex = -1
        enemy.animElapsedMs = 0L
        enemy.attackCooldownSec = 1.6f
        enemy.specialCooldownSec = 4.5f
        enemy.leapCooldownSec = 4.0f
        spawnVfx("hell_teleport_in", enemy.x, enemy.y - 32f, 1.45f, true, 0.48f, friendly = true)
        if (isBossKind(enemy.kind)) {
            spawnFloatingText("${enemy.kind.displayName} RESPAWNED!", enemy.x, enemy.y - 132f, 0xFFFF9244L, isCrit = true)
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

            if (v.friendly && v.damage > 0f) {
                trauma = maxOf(trauma, stepFriendlyVfxHit(v))
            } else if (!v.friendly && v.damage > 0f && !v.hasHit && v.elapsedSec >= v.delayBeforeHitSec) {
                if (damageHeroIfInRange(
                        cx = v.x,
                        cy = v.y,
                        radius = v.hitRadius,
                        rawDmg = v.damage,
                        playerX = playerX,
                        playerY = playerY,
                        sourceX = v.x - v.vx * 0.1f,
                        knockbackForceX = v.knockbackForceX,
                        knockbackLaunchVy = v.knockbackForceY,
                        heroDebuffMask = v.inflictHeroDebuffMask
                    )
                ) {
                    v.hasHit = true
                    if (v.knockbackForceX >= 360f) {
                        triggerHitStop(0.055f)
                    }
                    trauma = maxOf(trauma, 0.22f)
                    if (v.stripId == "fire_worm_fireball" ||
                        v.stripId == "dark_vfx_01_bolt" ||
                        v.stripId == "wizard3_proj_move" ||
                        v.stripId == "hell_shadow_bolt" ||
                        v.stripId == "acid_vfx_02_stream" ||
                        v.stripId == "kitsune_fox_fire" ||
                        v.stripId == "petrify_gaze" ||
                        v.stripId == "tengu_gale_slash"
                    ) {
                        val nextStrip = v.spawnsOnExpireStripId
                        val nextDmg = v.spawnsOnExpireDamage
                        val nextRad = v.spawnsOnExpireRadius
                        val nx = v.x
                        val ny = v.y
                        val nextKbX = v.knockbackForceX
                        val nextKbY = v.knockbackForceY
                        val nextDebuffMask = v.inflictHeroDebuffMask
                        val nextScale = if (v.stripId == "fire_worm_fireball" || v.stripId == "wizard3_proj_move") 1.45f else 1.50f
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
                                hitRadius = nextRad,
                                knockbackForceX = nextKbX,
                                knockbackForceY = nextKbY,
                                inflictHeroDebuffMask = nextDebuffMask
                            )
                        }
                        continue
                    }
                }
            }

            if (v.active && v.elapsedSec >= v.durationSec) {
                val srcStrip = v.stripId
                val nextStrip = v.spawnsOnExpireStripId
                val nextDmg = v.spawnsOnExpireDamage
                val nextRad = v.spawnsOnExpireRadius
                val nx = v.x
                val ny = v.y
                val nextKbX = v.knockbackForceX
                val nextKbY = v.knockbackForceY
                val nextDebuffMask = v.inflictHeroDebuffMask
                val nextFacing = v.facingRight
                val wasFriendly = v.friendly
                v.active = false
                if (nextStrip.isNotEmpty()) {
                    if (nextStrip == "hell_meteor_strike") {
                        tickBossSlam = true
                        if (hypot(nx - playerX, ny - playerY) <= 180f) {
                            triggerHitStop(0.055f)
                        }
                    }
                    val spawnY = if (srcStrip == "hell_meteor_shadow") ny - 32f else ny
                    val spawnScale = if (srcStrip == "hell_meteor_shadow") 1.58f else 1.45f
                    spawnVfx(
                        stripId = nextStrip,
                        x = nx,
                        y = spawnY,
                        scale = spawnScale,
                        facingRight = nextFacing,
                        durationSec = 0.65f,
                        friendly = wasFriendly,
                        damage = nextDmg,
                        hitRadius = nextRad,
                        knockbackForceX = nextKbX,
                        knockbackForceY = nextKbY,
                        inflictHeroDebuffMask = nextDebuffMask
                    )
                    trauma = maxOf(trauma, 0.28f)
                }
            }
        }
        return trauma
    }

    private fun stepFriendlyVfxHit(v: HellActiveVfx): Float {
        if (v.elapsedSec < v.delayBeforeHitSec) return 0f
        // Pulsing AoE zone (e.g. Hell Knight Sanctuary)
        if (v.hitPulseAccumSec > 0f) {
            v.delayBeforeHitSec += v.hitPulseAccumSec
            val res = applyPlayerDamageCircle(
                cx = v.x,
                cy = v.y + 30f,
                radius = v.hitRadius,
                baseDmg = v.damage,
                forceCrit = false,
                applyBurn = v.applyBurn,
                applyArmorShredSec = if (v.applyArmorShred) 4.5f else 0f,
                stunSec = v.stunSec,
                knockbackDir = if (v.facingRight) 1f else -1f,
                knockbackForceX = 0f,
                attackerX = v.x
            )
            return if (res.hitCount > 0) 0.08f else 0f
        }

        // Piercing projectile or multi-target wave (e.g. Hell Knight Lance)
        if (v.isPiercing) {
            var trauma = 0f
            val dir = if (v.facingRight) 1f else -1f
            for (i in enemies.indices) {
                val e = enemies[i]
                if (!e.isAlive) continue
                val bit = 1L shl (e.slotId and 63)
                if ((v.hitEnemyBitmask and bit) != 0L) continue
                val ey = e.y - e.kind.heightPx * 0.5f
                if (hypot(e.x - v.x, ey - v.y) <= v.hitRadius + e.kind.halfWidth) {
                    v.hitEnemyBitmask = v.hitEnemyBitmask or bit
                    applySingleEnemyHit(
                        e = e,
                        baseDmg = v.damage,
                        forceCrit = false,
                        applyBurn = v.applyBurn,
                        applyArmorShredSec = if (v.applyArmorShred) 4.5f else 0f,
                        stunSec = v.stunSec,
                        knockbackDir = dir,
                        knockbackForceX = 140f,
                        knockbackLaunchUpVy = 0f,
                        attackerX = v.x
                    )
                    spawnVfx("holy_vfx_01_impact", e.x, ey, 1.45f, v.facingRight, 0.36f, friendly = true)
                    heroSp = (heroSp + 8f).coerceAtMost(activeForm.maxSp)
                    trauma = maxOf(trauma, 0.14f)
                }
            }
            return trauma
        }

        // Single-impact friendly projectile or delayed decoy burst (e.g. NightBorne Volley / Shadow Step decoy)
        if (v.hasHit) return 0f
        val dir = if (v.facingRight) 1f else -1f
        if (v.vx == 0f && v.vy == 0f) {
            // Stationary delayed AoE (Shadow Step decoy)
            v.hasHit = true
            val res = applyPlayerDamageCircle(
                cx = v.x,
                cy = v.y,
                radius = v.hitRadius,
                baseDmg = v.damage,
                forceCrit = false,
                applyBurn = v.applyBurn,
                applyArmorShredSec = if (v.applyArmorShred) 4.5f else 0f,
                stunSec = v.stunSec,
                knockbackDir = dir,
                knockbackForceX = 120f,
                attackerX = v.x
            )
            return if (res.hitCount > 0) 0.12f else 0f
        }

        for (i in enemies.indices) {
            val e = enemies[i]
            if (!e.isAlive) continue
            val ey = e.y - e.kind.heightPx * 0.5f
            if (hypot(e.x - v.x, ey - v.y) <= v.hitRadius + e.kind.halfWidth) {
                v.hasHit = true
                applySingleEnemyHit(
                    e = e,
                    baseDmg = v.damage,
                    forceCrit = false,
                    applyBurn = v.applyBurn,
                    applyArmorShredSec = if (v.applyArmorShred) 4.5f else 0f,
                    stunSec = v.stunSec,
                    knockbackDir = dir,
                    knockbackForceX = 110f,
                    attackerX = v.x
                )
                val nextStrip = v.spawnsOnExpireStripId
                val nx = v.x
                val ny = v.y
                val nextFacing = v.facingRight
                v.active = false
                if (nextStrip.isNotEmpty()) {
                    spawnVfx(nextStrip, nx, ny, 1.45f, nextFacing, 0.40f, friendly = true)
                }
                val spGain = if (v.spRestoreOnHit >= 0f) v.spRestoreOnHit else 6f
                heroSp = (heroSp + spGain).coerceAtMost(activeForm.maxSp)
                return 0.10f
            }
        }
        return 0f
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
        val strip = if (!toBattle) {
            "hell_shadow_explosion"
        } else {
            when (activeForm) {
                HellHeroForm.HELL_KNIGHT -> "levi_fire_nova"
                HellHeroForm.NIGHTBORNE -> "hell_shadow_explosion"
                HellHeroForm.ARCANE_WIZARD -> "wiz_cleanse_wave"
                HellHeroForm.ADVENTURER -> "adv_wind_vault"
            }
        }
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
        isPiercing: Boolean = false,
        hitPulseAccumSec: Float = 0f,
        applyBurn: Boolean = false,
        applyArmorShred: Boolean = false,
        stunSec: Float = 0f,
        spawnsOnExpireStripId: String = "",
        spawnsOnExpireDamage: Float = 0f,
        spawnsOnExpireRadius: Float = 44f,
        knockbackForceX: Float = 0f,
        knockbackForceY: Float = 0f,
        inflictHeroDebuffMask: Int = 0,
        spRestoreOnHit: Float = -1f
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
        slot.isPiercing = isPiercing
        slot.hitEnemyBitmask = 0L
        slot.hitPulseAccumSec = hitPulseAccumSec
        slot.applyBurn = applyBurn
        slot.applyArmorShred = applyArmorShred
        slot.stunSec = stunSec
        slot.spawnsOnExpireStripId = spawnsOnExpireStripId
        slot.spawnsOnExpireDamage = spawnsOnExpireDamage
        slot.spawnsOnExpireRadius = spawnsOnExpireRadius
        slot.knockbackForceX = knockbackForceX
        slot.knockbackForceY = knockbackForceY
        slot.inflictHeroDebuffMask = inflictHeroDebuffMask
        slot.spRestoreOnHit = spRestoreOnHit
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

    private fun findPhantomBlinkTarget(playerX: Float, playerY: Float, facingRight: Boolean): HellEnemyEntity? {
        var bestForward: HellEnemyEntity? = null
        var bestForwardDist = Float.MAX_VALUE
        var bestFallback: HellEnemyEntity? = null
        var bestFallbackDist = Float.MAX_VALUE

        for (i in enemies.indices) {
            val e = enemies[i]
            if (!e.isAlive || e.isDisguisedChest || e.aiState == HellEnemyAiState.BLINK) continue
            val dx = e.x - playerX
            val dy = abs(e.y - playerY)
            val d = hypot(dx, dy)
            val inFacing = (facingRight && dx >= -12f) || (!facingRight && dx <= 12f)
            if (inFacing && abs(dx) <= 210f && dy <= 110f && d < bestForwardDist) {
                bestForwardDist = d
                bestForward = e
            }
            if (d <= 160f && d < bestFallbackDist) {
                bestFallbackDist = d
                bestFallback = e
            }
        }
        return bestForward ?: bestFallback
    }

    private fun findNearestAliveEnemyWithin(playerX: Float, playerY: Float, maxDist: Float): HellEnemyEntity? {
        var best: HellEnemyEntity? = null
        var bestDist = maxDist
        for (i in enemies.indices) {
            val e = enemies[i]
            if (!e.isAlive) continue
            val d = hypot(e.x - playerX, e.y - playerY)
            if (d <= bestDist) {
                bestDist = d
                best = e
            }
        }
        return best
    }

    private fun countAliveReaperWraiths(sectionIndex: Int = 5): Int {
        var count = 0
        for (i in enemies.indices) {
            val e = enemies[i]
            if (e.kind == HellEnemyKind.REAPER_WRAITH && e.sectionIndex == sectionIndex && e.isAlive) count++
        }
        return count
    }

    private fun isBossKind(kind: HellEnemyKind): Boolean =
        kind == HellEnemyKind.DEMON_LORD ||
            kind == HellEnemyKind.UNDEAD_EXECUTIONER ||
            kind == HellEnemyKind.FROST_GUARDIAN ||
            kind == HellEnemyKind.FALLEN_KING

    private fun isFlyingKind(kind: HellEnemyKind): Boolean =
        kind == HellEnemyKind.REAPER_WRAITH || kind == HellEnemyKind.FLYING_EYE || kind == HellEnemyKind.BAT

    private fun enemyFloorSurfaceYAt(enemy: HellEnemyEntity, x: Float): Float =
        when {
            enemy.sectionIndex == 8 && !isFlyingKind(enemy.kind) ->
                currentWorld?.fallenThroneFloorY ?: (RealmLayout.SKY_ISLAND_ROW * RealmLayout.TILE_SIZE.toFloat())
            enemy.sectionIndex >= 6 && !isFlyingKind(enemy.kind) ->
                RealmLayout.SKY_ISLAND_ROW * RealmLayout.TILE_SIZE.toFloat()
            else -> floorSurfaceYAt(x)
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
        val groundYHere = enemyFloorSurfaceYAt(enemy, enemy.x)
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
        const val CHARGE_THRESHOLD_SEC = 0.45f
        const val CHARGE_MAX_SEC = 1.15f
        const val RPG_COMBO_DECAY_SEC = 4.2f
        const val HERO_ENERGY_MAX = 100f
        const val OVERDRIVE_DURATION_SEC = 10.0f
        private const val HERO_DEBUFF_BURN = 1 shl 0
        private const val HERO_DEBUFF_POISON = 1 shl 1
        private const val HERO_DEBUFF_CURSE = 1 shl 2
        private const val HERO_DEBUFF_SLOW = 1 shl 3
        const val SKELETON_ENGAGE_DIST_PX = 168f
        const val FIRE_WORM_ENGAGE_DIST_PX = 290f
        const val FIRE_WORM_DISENGAGE_DIST_PX = 420f
        const val MIMIC_WAKE_DIST_PX = 96f
        const val WIZARD_ENGAGE_DIST_PX = 235f
        const val BOSS_ENGAGE_DIST_PX = 275f
        const val LAST_BOSS_ENGAGE_DIST_PX = 300f
        const val NECROMANCER_ENGAGE_DIST_PX = 285f
        const val GOBLIN_ENGAGE_DIST_PX = 185f
        const val MUSHROOM_ENGAGE_DIST_PX = 165f
        const val FLYING_EYE_ENGAGE_DIST_PX = 265f
        const val MINOTAUR_ENGAGE_DIST_PX = 215f
        const val GORGON_ENGAGE_DIST_PX = 210f
        const val KITSUNE_ENGAGE_DIST_PX = 230f
        const val FROST_GUARDIAN_ENGAGE_DIST_PX = 310f
        const val SLIME_ENGAGE_DIST_PX = 165f
        const val BAT_ENGAGE_DIST_PX = 250f
        const val RAT_ENGAGE_DIST_PX = 185f
        const val TENGU_ENGAGE_DIST_PX = 255f
        const val FALLEN_KING_ENGAGE_DIST_PX = 280f
        const val MINOTAUR_WARLORD_ENGAGE_DIST_PX = 260f
        const val GORGON_QUEEN_ENGAGE_DIST_PX = 250f
        const val EARTH_RETURN_MOB_HEAL_PCT_PER_SEC = 0.015f
        const val EARTH_RETURN_BOSS_HEAL_PCT_PER_SEC = 0.008f
        const val THRONE_PORTAL_RADIUS_PX = 44f
        private const val DYNAMIC_SUMMON_SLOT_BASE = 44
        private val ROYAL_DECREE_CANDIDATES = listOf(
            HellEnemyKind.DEMON_LORD,
            HellEnemyKind.UNDEAD_EXECUTIONER,
            HellEnemyKind.FROST_GUARDIAN
        )
        private const val MAX_REAPER_WRAITHS = 2
        private const val MAX_NECRO_MINIONS = 1
        private const val WALL_SPARK_INTERVAL_SEC = 0.22f
        private const val CLIMB_HINT_COOLDOWN_SEC = 3.2f
        private const val ENEMY_GRAVITY_PX_PER_SEC2 = 860f
        private const val ENEMY_MAX_FALL_SPEED = 520f
        private const val MAX_VFX_SLOTS = 64
        private const val MAX_FLOATING_TEXTS = 28
    }
}
