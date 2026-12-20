package com.roxymayford.roxterm.ui.world.hell

import androidx.compose.runtime.Immutable

/**
 * Dua wujud tempur yang dapat dipilih & ditukar oleh pemain saat memasuki Hell Battleground.
 * Masing-masing memiliki **meta**, statistik, skill, dan ritme bertarung tersendiri.
 */
enum class HellHeroForm(
    val actorId: String,
    val displayName: String,
    val metaTag: String,
    val accentColorArgb: Long,
    val maxHp: Float,
    val maxSp: Float,
    val moveSpeedMult: Float,
    val damageReduction: Float,
    val critChance: Float,
    val critMultiplier: Float,
    val basicAtkDamage: Float,
    val basicAtkCooldownSec: Float,
    val dashCooldownSec: Float,
    val skillName: String,
    val skillSpCost: Float,
    val skillCooldownSec: Float,
    val ultSpCost: Float,
    val ultCooldownSec: Float
) {
    /** Meta Bruiser / Tanky Burn & Stagger: HP tebal, pengurangan damage, Burn DoT, & Heal saat skill kena. */
    HELL_KNIGHT(
        actorId = "hell_knight",
        displayName = "HELL KNIGHT",
        metaTag = "INFERNO",
        accentColorArgb = 0xFFFF9244L,
        maxHp = 750f,
        maxSp = 200f,
        moveSpeedMult = 1.05f,
        damageReduction = 0.25f,
        critChance = 0.12f,
        critMultiplier = 1.45f,
        basicAtkDamage = 64f,
        basicAtkCooldownSec = 0.42f,
        dashCooldownSec = 3.0f,
        skillName = "FLAME",
        skillSpCost = 30f,
        skillCooldownSec = 5.5f,
        ultSpCost = 80f,
        ultCooldownSec = 18.0f
    ),

    /** Meta Assassin / High-Speed Burst & Crit: gerak lincah, i-frame blink, Crit tinggi, & Armor Shred. */
    NIGHTBORNE(
        actorId = "nightborne",
        displayName = "NIGHTBORNE",
        metaTag = "SHADOW",
        accentColorArgb = 0xFFB676FFL,
        maxHp = 500f,
        maxSp = 200f,
        moveSpeedMult = 1.28f,
        damageReduction = 0.0f,
        critChance = 0.35f,
        critMultiplier = 1.80f,
        basicAtkDamage = 50f,
        basicAtkCooldownSec = 0.33f,
        dashCooldownSec = 2.0f,
        skillName = "VOID",
        skillSpCost = 30f,
        skillCooldownSec = 5.0f,
        ultSpCost = 80f,
        ultCooldownSec = 16.0f
    );

    /** Mengembalikan wujud tempur alternatif untuk tombol Swap Form (`SHADOW` <-> `KNIGHT`). */
    fun other(): HellHeroForm = when (this) {
        HELL_KNIGHT -> NIGHTBORNE
        NIGHTBORNE -> HELL_KNIGHT
    }
}

/**
 * Tingkat kesulitan Hell Battleground yang mengatur jumlah musuh, skala HP/DMG,
 * jeda telegraph, waktu respawn, dan hadiah Gold dalam rentang **10–400 Gold**.
 */
enum class HellDifficulty(
    val label: String,
    val accentColorArgb: Long,
    val skeletonCount: Int,
    val wizardCount: Int,
    val bossCount: Int,
    val enemyHpMult: Float,
    val enemyDmgMult: Float,
    val telegraphBonusSec: Float,
    val enableFireTornado: Boolean,
    val skeletonGold: Int,
    val wizardGold: Int,
    val bossGold: Int,
    val skeletonRespawnSec: Float,
    val wizardRespawnSec: Float,
    val bossRespawnSec: Float
) {
    EASY(
        label = "EASY",
        accentColorArgb = 0xFF5CE68AL,
        skeletonCount = 4,
        wizardCount = 1,
        bossCount = 1,
        enemyHpMult = 0.70f,
        enemyDmgMult = 0.65f,
        telegraphBonusSec = 0.35f,
        enableFireTornado = false,
        skeletonGold = 10,
        wizardGold = 45,
        bossGold = 180,
        skeletonRespawnSec = 12f,
        wizardRespawnSec = 20f,
        bossRespawnSec = 25f
    ),
    NORMAL(
        label = "NORMAL",
        accentColorArgb = 0xFFFFCC4DL,
        skeletonCount = 5,
        wizardCount = 2,
        bossCount = 1,
        enemyHpMult = 1.0f,
        enemyDmgMult = 1.0f,
        telegraphBonusSec = 0.12f,
        enableFireTornado = true,
        skeletonGold = 16,
        wizardGold = 70,
        bossGold = 280,
        skeletonRespawnSec = 15f,
        wizardRespawnSec = 30f,
        bossRespawnSec = 45f
    ),
    HARD(
        label = "HARD",
        accentColorArgb = 0xFFFF5260L,
        skeletonCount = 6,
        wizardCount = 3,
        bossCount = 1,
        enemyHpMult = 1.50f,
        enemyDmgMult = 1.45f,
        telegraphBonusSec = 0.0f,
        enableFireTornado = true,
        skeletonGold = 25,
        wizardGold = 95,
        bossGold = 400,
        skeletonRespawnSec = 18f,
        wizardRespawnSec = 40f,
        bossRespawnSec = 60f
    )
}

/** Tiga tier musuh Hell Battleground. */
enum class HellEnemyKind(
    val actorId: String,
    val displayName: String,
    val baseMaxHp: Float,
    val baseContactDmg: Float,
    val moveSpeed: Float,
    val halfWidth: Float,
    val heightPx: Float,
    val drawScale: Float
) {
    SKELETON(
        actorId = "skeleton",
        displayName = "Skeleton",
        baseMaxHp = 180f,
        baseContactDmg = 28f,
        moveSpeed = 76f,
        halfWidth = 14f,
        heightPx = 38f,
        drawScale = 1.42f
    ),
    EVIL_WIZARD(
        actorId = "evil_wizard",
        displayName = "Evil Wizard",
        baseMaxHp = 340f,
        baseContactDmg = 40f,
        moveSpeed = 92f,
        halfWidth = 18f,
        heightPx = 56f,
        drawScale = 0.68f
    ),
    DEMON_LORD(
        actorId = "demon_lord",
        displayName = "DEMON LORD",
        baseMaxHp = 1850f,
        baseContactDmg = 68f,
        moveSpeed = 72f,
        halfWidth = 36f,
        heightPx = 86f,
        drawScale = 0.86f
    )
}

/** Fase AI musuh Hell agar animasi & telegraph terlihat hidup. */
enum class HellEnemyAiState {
    IDLE,
    PATROL,
    REACT,
    CHASE,
    JUMPING,
    TELEGRAPH,
    ATTACK,
    BLINK,
    HURT,
    DEAD
}

/** Platform satu arah di dalam arena Neraka yang bisa dipijak & dilompati musuh dan Boss. */
@Immutable
data class HellPlatformLedge(
    val leftX: Float,
    val rightX: Float,
    val surfaceY: Float
) {
    val centerX: Float get() = (leftX + rightX) * 0.5f
}

/** Satu entitas musuh aktif (dimutasi in-place di loop 60 Hz untuk menghindari GC spike). */
class HellEnemyEntity(
    val slotId: Int,
    val kind: HellEnemyKind,
    var homeX: Float,
    var homeY: Float,
    var x: Float = homeX,
    var y: Float = homeY,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var facingRight: Boolean = true,
    var maxHp: Float = kind.baseMaxHp,
    var hp: Float = kind.baseMaxHp,
    var aiState: HellEnemyAiState = HellEnemyAiState.PATROL,
    var stateTimerSec: Float = 0f,
    var attackCooldownSec: Float = 1.5f,
    var specialCooldownSec: Float = 4.0f,
    var leapCooldownSec: Float = 5.0f,
    var animElapsedMs: Long = 0L,
    var respawnRemainingSec: Float = 0f,
    var burnRemainingSec: Float = 0f,
    var burnTickAccumSec: Float = 0f,
    var armorShredRemainingSec: Float = 0f,
    var stunRemainingSec: Float = 0f,
    var phaseTwoTriggered: Boolean = false,
    var hasDealtAttackHit: Boolean = false,
    var activeSkillIndex: Int = 0,
    var leapStartX: Float = homeX,
    var leapStartY: Float = homeY,
    var leapTargetX: Float = homeX,
    var leapTargetY: Float = homeY,
    var leapDurationSec: Float = 0.72f,
    var hurtFlashSec: Float = 0f,
    var patrolDir: Float = 1f
) {
    val isAlive: Boolean get() = aiState != HellEnemyAiState.DEAD && hp > 0f
}

/** Proyektil, telegraph, atau efek skill PVFX aktif di ruang dunia Hell Battleground. */
class HellActiveVfx(
    var active: Boolean = false,
    var stripId: String = "",
    var x: Float = 0f,
    var y: Float = 0f,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var scale: Float = 1f,
    var facingRight: Boolean = true,
    var elapsedSec: Float = 0f,
    var durationSec: Float = 0.6f,
    var friendly: Boolean = true,
    var damage: Float = 0f,
    var hitRadius: Float = 36f,
    var delayBeforeHitSec: Float = 0f,
    var hasHit: Boolean = false,
    var spawnsOnExpireStripId: String = "",
    var spawnsOnExpireDamage: Float = 0f,
    var spawnsOnExpireRadius: Float = 44f
)

/** Angka damage / heal / gold melayang ringan di arena Hell & dekat Pohon Yggdrasil. */
class HellFloatingText(
    var active: Boolean = false,
    var text: String = "",
    var x: Float = 0f,
    var y: Float = 0f,
    var vy: Float = -38f,
    var colorArgb: Long = 0xFFFFFFFFL,
    var elapsedSec: Float = 0f,
    var durationSec: Float = 0.85f,
    var isCrit: Boolean = false
)

/** Ringkasan immutable untuk lapisan Compose HUD (diperbarui hemat tanpa alokasi berlebih). */
@Immutable
data class HellBattleHudSnapshot(
    val isBattleModeActive: Boolean = false,
    val activeForm: HellHeroForm = HellHeroForm.HELL_KNIGHT,
    val difficulty: HellDifficulty = HellDifficulty.NORMAL,
    val heroHp: Int = 750,
    val heroMaxHp: Int = 750,
    val heroSp: Int = 200,
    val heroMaxSp: Int = 200,
    val dashCdRemainingSec: Float = 0f,
    val dashCdTotalSec: Float = 3.0f,
    val skillCdRemainingSec: Float = 0f,
    val skillCdTotalSec: Float = 5.5f,
    val ultCdRemainingSec: Float = 0f,
    val ultCdTotalSec: Float = 18.0f,
    val morphCdRemainingSec: Float = 0f,
    val morphCdTotalSec: Float = 6.0f,
    val bossAlive: Boolean = true,
    val bossName: String = "DEMON LORD",
    val bossPhaseTwo: Boolean = false,
    val bossHpFraction: Float = 1f,
    val bossRespawnRemainingSec: Int = 0,
    val deathTimeoutRemainingSec: Int = 0,
    val isHealingAtYggdrasil: Boolean = false,
    val switchAnimProgress: Float = 0f,
    val isSwitchingToBattle: Boolean = false,
    val isPaused: Boolean = false,
    val aliveSkeletons: Int = 0,
    val aliveWizards: Int = 0
)

/** Output satu tick simulasi Hell Battleground yang dikonsumsi `WorldScreen` / `WorldViewModel`. */
data class HellStepEvents(
    val goldAwarded: Int = 0,
    val defeatedEnemyLabel: String? = null,
    val heroDiedNow: Boolean = false,
    val enteredBattleModeNow: Boolean = false,
    val exitedBattleModeNow: Boolean = false,
    val blockedByDeathTimeoutSec: Int = 0,
    val cameraTrauma: Float = 0f,
    val yggdrasilHealedFullNow: Boolean = false
)
