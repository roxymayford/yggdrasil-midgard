package com.roxymayford.roxterm.ui.world.hell

import androidx.compose.runtime.Immutable

/**
 * Empat seksi berurutan pada Stringstar Arena (dari gerbang kanan menuju ruang Boss paling kiri):
 * - **SEC 1 — STARLIT MEADOW:** Padang rumput awal dengan Skeleton & Fire Worm longgar.
 * - **SEC 2 — FLOATING CANOPY:** Aula platform tempat Fire Worm & Evil Wizard melompat & blink (spawn rate dinamis).
 * - **SEC 3 — TWILIGHT BRIDGE:** Jembatan tenang bebas mob sebelum masuk gerbang ruang Boss.
 * - **SEC 4 — DEMON LORD'S SANCTUM:** Ruangan khusus Boss Overlord dengan 3 platform tempur simetris!
 */
enum class HellSection(
    val index: Int,
    val title: String,
    val accentColorArgb: Long
) {
    SEC_1_OUTSKIRTS(1, "SEC 1 · STARLIT MEADOW", 0xFFFFC8A2L),
    SEC_2_ARCANE_HALLS(2, "SEC 2 · FLOATING CANOPY", 0xFFB8A2FFL),
    SEC_3_THRESHOLD(3, "SEC 3 · TWILIGHT BRIDGE", 0xFFFFD88CL),
    SEC_4_BOSS_SANCTUM(4, "BOSS SANCTUM · DEMON LORD", 0xFFFF6644L)
}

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
    val ultCooldownSec: Float,
    val drawScale: Float
) {
    /** Meta Bruiser / Tanky Burn & Stagger: HP tebal, pengurangan damage, Burn DoT, & Heal saat skill kena. */
    HELL_KNIGHT(
        actorId = "hell_knight",
        displayName = "HELL KNIGHT",
        metaTag = "HOLY KNIGHT",
        accentColorArgb = 0xFFFF9244L,
        maxHp = 750f,
        maxSp = 200f,
        moveSpeedMult = 1.06f,
        damageReduction = 0.25f,
        critChance = 0.12f,
        critMultiplier = 1.45f,
        basicAtkDamage = 64f,
        basicAtkCooldownSec = 0.42f,
        dashCooldownSec = 3.0f,
        skillName = "HOLY",
        skillSpCost = 30f,
        skillCooldownSec = 5.5f,
        ultSpCost = 80f,
        ultCooldownSec = 18.0f,
        drawScale = 1.48f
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
        basicAtkDamage = 52f,
        basicAtkCooldownSec = 0.33f,
        dashCooldownSec = 2.0f,
        skillName = "VOID",
        skillSpCost = 30f,
        skillCooldownSec = 5.0f,
        ultSpCost = 80f,
        ultCooldownSec = 16.0f,
        drawScale = 1.56f
    );

    /** Mengembalikan wujud tempur alternatif untuk tombol Swap Form (`SHADOW` <-> `KNIGHT`). */
    fun other(): HellHeroForm = when (this) {
        HELL_KNIGHT -> NIGHTBORNE
        NIGHTBORNE -> HELL_KNIGHT
    }
}

/**
 * Tingkat kesulitan Hell Battleground:
 * - Mengatur komposisi musuh non-ramai per seksi (`Skeleton` terbanyak, `Wizard 1–3` dengan spawn rate dinamis, `Boss = 1`),
 * - Boss Demon Lord tetap **menantang bahkan di `EASY` mode** (HP tebal, platform leap, meteor rain, & Phase II Fire Tornado!),
 * - Hadiah Gold ketat dalam rentang **10–400 Gold**.
 */
enum class HellDifficulty(
    val label: String,
    val accentColorArgb: Long,
    val skeletonCount: Int,
    val fireWormCount: Int,
    val wizardCount: Int,
    val wizardSpawnChance: Float,
    val bossCount: Int,
    val mobHpMult: Float,
    val bossHpMult: Float,
    val enemyDmgMult: Float,
    val telegraphBonusSec: Float,
    val enableFireTornado: Boolean,
    val skeletonGold: Int,
    val fireWormGold: Int,
    val wizardGold: Int,
    val bossGold: Int,
    val skeletonRespawnSec: Float,
    val fireWormRespawnSec: Float,
    val wizardRespawnSec: Float,
    val bossRespawnSec: Float
) {
    EASY(
        label = "EASY",
        accentColorArgb = 0xFF5CE68AL,
        skeletonCount = 4,
        fireWormCount = 2,
        wizardCount = 1,
        wizardSpawnChance = 0.55f,
        bossCount = 1,
        mobHpMult = 0.85f,
        bossHpMult = 0.82f,
        enemyDmgMult = 0.85f,
        telegraphBonusSec = 0.20f,
        enableFireTornado = true,
        skeletonGold = 10,
        fireWormGold = 25,
        wizardGold = 45,
        bossGold = 180,
        skeletonRespawnSec = 16f,
        fireWormRespawnSec = 20f,
        wizardRespawnSec = 24f,
        bossRespawnSec = 30f
    ),
    NORMAL(
        label = "NORMAL",
        accentColorArgb = 0xFFFFCC4DL,
        skeletonCount = 4,
        fireWormCount = 2,
        wizardCount = 2,
        wizardSpawnChance = 0.75f,
        bossCount = 1,
        mobHpMult = 1.0f,
        bossHpMult = 1.12f,
        enemyDmgMult = 1.05f,
        telegraphBonusSec = 0.08f,
        enableFireTornado = true,
        skeletonGold = 16,
        fireWormGold = 42,
        wizardGold = 70,
        bossGold = 280,
        skeletonRespawnSec = 18f,
        fireWormRespawnSec = 24f,
        wizardRespawnSec = 32f,
        bossRespawnSec = 45f
    ),
    HARD(
        label = "HARD",
        accentColorArgb = 0xFFFF5260L,
        skeletonCount = 5,
        fireWormCount = 3,
        wizardCount = 3,
        wizardSpawnChance = 0.95f,
        bossCount = 1,
        mobHpMult = 1.25f,
        bossHpMult = 1.48f,
        enemyDmgMult = 1.38f,
        telegraphBonusSec = 0.0f,
        enableFireTornado = true,
        skeletonGold = 25,
        fireWormGold = 65,
        wizardGold = 95,
        bossGold = 400,
        skeletonRespawnSec = 20f,
        fireWormRespawnSec = 28f,
        wizardRespawnSec = 38f,
        bossRespawnSec = 60f
    )
}

/** Empat tier musuh Stringstar Arena dengan skala piksel proporsional terhadap Hero (`~53 world px`). */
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
        baseMaxHp = 185f,
        baseContactDmg = 28f,
        moveSpeed = 74f,
        halfWidth = 14f,
        heightPx = 44f,
        drawScale = 1.35f
    ),
    FIRE_WORM(
        actorId = "fire_worm",
        displayName = "Fire Worm",
        baseMaxHp = 240f,
        baseContactDmg = 34f,
        moveSpeed = 68f,
        halfWidth = 22f,
        heightPx = 46f,
        drawScale = 1.25f
    ),
    EVIL_WIZARD(
        actorId = "evil_wizard",
        displayName = "Evil Wizard",
        baseMaxHp = 340f,
        baseContactDmg = 42f,
        moveSpeed = 90f,
        halfWidth = 18f,
        heightPx = 62f,
        drawScale = 0.92f
    ),
    DEMON_LORD(
        actorId = "demon_lord",
        displayName = "DEMON LORD",
        baseMaxHp = 1950f,
        baseContactDmg = 78f,
        moveSpeed = 86f,
        halfWidth = 48f,
        heightPx = 128f,
        drawScale = 1.32f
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
    val sectionIndex: Int,
    val leftX: Float,
    val rightX: Float,
    val surfaceY: Float
) {
    val centerX: Float get() = (leftX + rightX) * 0.5f
}

/** Satu entitas musuh aktif yang terikat pada seksi Hell masing-masing (zero-allocation 60 Hz). */
class HellEnemyEntity(
    val slotId: Int,
    val kind: HellEnemyKind,
    val sectionIndex: Int,
    val minZoneX: Float,
    val maxZoneX: Float,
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
    var bossAwakened: Boolean = false,
    var isProvoked: Boolean = false,
    var closePressureSec: Float = 0f,
    var comboFollowUpCharges: Int = 0,
    var lastUsedSkillIndex: Int = -1,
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
    val currentSection: HellSection = HellSection.SEC_1_OUTSKIRTS,
    val inBossSanctum: Boolean = false,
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
    val aliveFireWorms: Int = 0,
    val aliveWizards: Int = 0
)

/** Sinyal audio combat & boss per tick simulasi agar pertarungan terasa hidup dan menggelegar! */
data class HellCombatAudioCues(
    val critHit: Boolean = false,
    val bossRoar: Boolean = false,
    val bossSlam: Boolean = false,
    val bossDefeated: Boolean = false,
    val heroHurt: Boolean = false,
    val morphBurst: Boolean = false,
    val bossBgmActive: Boolean = false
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
    val yggdrasilHealedFullNow: Boolean = false,
    val audioCues: HellCombatAudioCues = HellCombatAudioCues()
)

/** Hasil instan satu tombol aksi tempur (ATK / DASH / SKILL / ULT) untuk kamera & SFX langsung. */
data class HellActionFeedback(
    val triggered: Boolean = false,
    val cameraTrauma: Float = 0f,
    val landedCrit: Boolean = false
)
