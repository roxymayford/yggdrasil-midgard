package com.roxymayford.roxterm.ui.world.hell

import androidx.compose.runtime.Immutable

/**
 * Delapan seksi berurutan pada grand **240×32** Stringstar & Sky-Island Arena:
 * - **SEC 1 — STARLIT MEADOW:** Padang awal dengan Skeleton, Slime, Rat, Fire Worm, & Mimic penyergap.
 * - **SEC 2 — FLOATING CANOPY:** Aula pulau terapung dengan Skeleton, Fire Worm, Mimic, Evil Wizard, Bat, Karasu & Yamabushi Tengu.
 * - **SEC 3 — TWILIGHT BRIDGE:** Jembatan tenang bebas mob sebelum masuk gerbang ruang Boss.
 * - **SEC 4 — DEMON LORD'S SANCTUM:** Ruang Boss Phase 1 Overlord + Minotaur Warlord elite guard.
 * - **SEC 5 — REAPER'S CITADEL:** Benteng Boss Phase 2 **Undead Executioner** & Reaper Wraith.
 * - **SEC 6 — SKY ISLAND:** Deck A (Necromancer, Goblin, Mushroom) & Deck B (Minotaur, Gorgon, Gorgon Queen, Kitsune, Sky Eye).
 * - **SEC 7 — FROST CITADEL:** Deck C Boss Phase 3 **Frost Guardian**.
 * - **SEC 8 — FALLEN KING THRONE:** Ruang duel 1v1 khusus Boss Phase 4 **Fallen King**.
 */
enum class HellSection(
    val index: Int,
    val title: String,
    val accentColorArgb: Long
) {
    SEC_1_OUTSKIRTS(1, "SEC 1 · STARLIT MEADOW", 0xFFFFC8A2L),
    SEC_2_ARCANE_HALLS(2, "SEC 2 · FLOATING CANOPY", 0xFFB8A2FFL),
    SEC_3_THRESHOLD(3, "SEC 3 · TWILIGHT BRIDGE", 0xFFFFD88CL),
    SEC_4_BOSS_SANCTUM(4, "BOSS SANCTUM · DEMON LORD", 0xFFFF6644L),
    SEC_5_REAPER_CITADEL(5, "LAST BOSS · REAPER CITADEL", 0xFF7CE8FFL),
    SEC_6_SKY_BASTION(6, "SKY ISLAND · NECRO BASTION", 0xFFA6E8FFL),
    SEC_7_FROST_CITADEL(7, "BOSS PHASE 3 · FROST GUARDIAN", 0xFF70D8FFL),
    SEC_8_FALLEN_THRONE(8, "BOSS PHASE 4 · FALLEN KING THRONE", 0xFFFFD24CL)
}

/**
 * Empat wujud tempur yang dapat dipilih & ditukar oleh pemain saat memasuki Hell Battleground
 * (`HELL_KNIGHT` -> `NIGHTBORNE` -> `ARCANE_WIZARD` -> `ADVENTURER`).
 * Masing-masing memiliki **meta**, statistik, combo/backstab, skill, magic spell, dan ritme bertarung tersendiri.
 * `ARCANE_WIZARD` adalah hero **self-buff & heal** yang buff-nya tetap aktif lintas pergantian hero.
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
    val magicName: String,
    val magicSpCost: Float,
    val magicCooldownSec: Float,
    val ultSpCost: Float,
    val ultCooldownSec: Float,
    val drawScale: Float,
    val shortTag: String = ""
) {
    /** Meta Bruiser / Tanky Paladin: HP tebal, 3-step Holy Slam, Aegis Shield Bash, Lance, & Sanctuary. */
    HELL_KNIGHT(
        actorId = "hell_knight",
        displayName = "HELL KNIGHT",
        metaTag = "HOLY KNIGHT",
        accentColorArgb = 0xFFFF9244L,
        maxHp = 2400f,
        maxSp = 160f,
        moveSpeedMult = 1.06f,
        damageReduction = 0.28f,
        critChance = 0.12f,
        critMultiplier = 1.45f,
        basicAtkDamage = 78f,
        basicAtkCooldownSec = 0.42f,
        dashCooldownSec = 3.0f,
        skillName = "LANCE",
        skillSpCost = 36f,
        skillCooldownSec = 5.0f,
        magicName = "SANCTUARY",
        magicSpCost = 32f,
        magicCooldownSec = 9.0f,
        ultSpCost = 95f,
        ultCooldownSec = 18.0f,
        drawScale = 1.56f,
        shortTag = "KNT"
    ),

    /** Meta Assassin / Shadow Burst: gerak lincah, Backstab +45%, Phantom Blink, Volley, & Hex. */
    NIGHTBORNE(
        actorId = "nightborne",
        displayName = "NIGHTBORNE",
        metaTag = "SHADOW",
        accentColorArgb = 0xFFB676FFL,
        maxHp = 1650f,
        maxSp = 150f,
        moveSpeedMult = 1.28f,
        damageReduction = 0.05f,
        critChance = 0.35f,
        critMultiplier = 1.80f,
        basicAtkDamage = 64f,
        basicAtkCooldownSec = 0.33f,
        dashCooldownSec = 2.0f,
        skillName = "VOLLEY",
        skillSpCost = 36f,
        skillCooldownSec = 4.5f,
        magicName = "HEX",
        magicSpCost = 32f,
        magicCooldownSec = 8.0f,
        ultSpCost = 95f,
        ultCooldownSec = 16.0f,
        drawScale = 1.64f,
        shortTag = "SHD"
    ),

    /**
     * Meta Support Buffer / Healer: Arcane Staff Bolt, `AEGIS` (+30% ATK), `RESTORE` (heal + HoT),
     * `PHASE WARD` dash, & `SOVEREIGN BLESS`. Seluruh buff-nya **tetap aktif** setelah berganti hero!
     * Tinggi piksel tubuh `86 px` x `0.70` = `60 px` (setara tinggi Knight `38 px` x `1.56`).
     */
    ARCANE_WIZARD(
        actorId = "arcane_wizard",
        displayName = "ARCANE WIZARD",
        metaTag = "BUFF · HEAL",
        accentColorArgb = 0xFF68E8FFL,
        maxHp = 1950f,
        maxSp = 220f,
        moveSpeedMult = 1.12f,
        damageReduction = 0.14f,
        critChance = 0.18f,
        critMultiplier = 1.55f,
        basicAtkDamage = 52f,
        basicAtkCooldownSec = 0.38f,
        dashCooldownSec = 2.4f,
        skillName = "AEGIS",
        skillSpCost = 36f,
        skillCooldownSec = 10.0f,
        magicName = "RESTORE",
        magicSpCost = 40f,
        magicCooldownSec = 12.0f,
        ultSpCost = 90f,
        ultCooldownSec = 20.0f,
        drawScale = 0.70f,
        shortTag = "WIZ"
    ),

    /**
     * Meta Acrobat / Skirmisher: gesit, combo 3-hit darat & udara, somersault lompat ganda,
     * `TEMPEST`, `VAULT`, & `BLADE STORM`. Tidak bisa memanjat tebing Knight-only.
     * Tinggi piksel tubuh `30 px` x `1.90` = `57 px` (setara Knight).
     */
    ADVENTURER(
        actorId = "adventurer",
        displayName = "ADVENTURER",
        metaTag = "ACROBAT",
        accentColorArgb = 0xFF5CE68AL,
        maxHp = 1850f,
        maxSp = 170f,
        moveSpeedMult = 1.32f,
        damageReduction = 0.10f,
        critChance = 0.30f,
        critMultiplier = 1.72f,
        basicAtkDamage = 62f,
        basicAtkCooldownSec = 0.30f,
        dashCooldownSec = 1.8f,
        skillName = "TEMPEST",
        skillSpCost = 34f,
        skillCooldownSec = 4.5f,
        magicName = "VAULT",
        magicSpCost = 30f,
        magicCooldownSec = 7.0f,
        ultSpCost = 95f,
        ultCooldownSec = 16.0f,
        drawScale = 1.90f,
        shortTag = "ADV"
    );

    /** Hanya Hell Knight yang dapat memanjat tebing Sky-Island (wall-climb Knight-only). */
    val canWallClimb: Boolean get() = this == HELL_KNIGHT

    /** Mengembalikan wujud tempur berikutnya untuk tombol Swap Form (siklus 4 hero). */
    fun other(): HellHeroForm = when (this) {
        HELL_KNIGHT -> NIGHTBORNE
        NIGHTBORNE -> ARCANE_WIZARD
        ARCANE_WIZARD -> ADVENTURER
        ADVENTURER -> HELL_KNIGHT
    }
}

/**
 * Tingkat kesulitan Hell Battleground:
 * - Mengatur komposisi musuh non-ramai per seksi (`Skeleton`, `Fire Worm`, `Mimic`, `Evil Wizard`, & 2 Boss),
 * - Boss Demon Lord & Last Boss Undead Executioner tetap menantang bahkan di `EASY` mode,
 * - Hadiah Gold ketat dalam rentang **10–400 Gold**.
 */
enum class HellDifficulty(
    val label: String,
    val accentColorArgb: Long,
    val skeletonCount: Int,
    val fireWormCount: Int,
    val mimicCount: Int,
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
    val mimicGold: Int,
    val wizardGold: Int,
    val bossGold: Int,
    val lastBossGold: Int,
    val skeletonRespawnSec: Float,
    val fireWormRespawnSec: Float,
    val mimicRespawnSec: Float,
    val wizardRespawnSec: Float,
    val bossRespawnSec: Float
) {
    EASY(
        label = "EASY",
        accentColorArgb = 0xFF5CE68AL,
        skeletonCount = 4,
        fireWormCount = 2,
        mimicCount = 1,
        wizardCount = 1,
        wizardSpawnChance = 0.55f,
        bossCount = 1,
        mobHpMult = 0.85f,
        bossHpMult = 0.95f,
        enemyDmgMult = 0.95f,
        telegraphBonusSec = 0.14f,
        enableFireTornado = true,
        skeletonGold = 10,
        fireWormGold = 25,
        mimicGold = 45,
        wizardGold = 45,
        bossGold = 180,
        lastBossGold = 300,
        skeletonRespawnSec = 120f,
        fireWormRespawnSec = 180f,
        mimicRespawnSec = 240f,
        wizardRespawnSec = 300f,
        bossRespawnSec = 1800f
    ),
    NORMAL(
        label = "NORMAL",
        accentColorArgb = 0xFFFFCC4DL,
        skeletonCount = 4,
        fireWormCount = 2,
        mimicCount = 2,
        wizardCount = 2,
        wizardSpawnChance = 0.75f,
        bossCount = 1,
        mobHpMult = 1.0f,
        bossHpMult = 1.35f,
        enemyDmgMult = 1.22f,
        telegraphBonusSec = 0.04f,
        enableFireTornado = true,
        skeletonGold = 16,
        fireWormGold = 42,
        mimicGold = 70,
        wizardGold = 70,
        bossGold = 280,
        lastBossGold = 350,
        skeletonRespawnSec = 180f,
        fireWormRespawnSec = 300f,
        mimicRespawnSec = 360f,
        wizardRespawnSec = 420f,
        bossRespawnSec = 2700f
    ),
    HARD(
        label = "HARD",
        accentColorArgb = 0xFFFF5260L,
        skeletonCount = 5,
        fireWormCount = 3,
        mimicCount = 2,
        wizardCount = 3,
        wizardSpawnChance = 0.95f,
        bossCount = 1,
        mobHpMult = 1.25f,
        bossHpMult = 1.80f,
        enemyDmgMult = 1.55f,
        telegraphBonusSec = 0.0f,
        enableFireTornado = true,
        skeletonGold = 25,
        fireWormGold = 65,
        mimicGold = 95,
        wizardGold = 95,
        bossGold = 400,
        lastBossGold = 400,
        skeletonRespawnSec = 240f,
        fireWormRespawnSec = 420f,
        mimicRespawnSec = 480f,
        wizardRespawnSec = 600f,
        bossRespawnSec = 3600f
    )
}

/** Dua puluh tiga jenis entitas musuh Stringstar & Sky-Island Arena dengan skala piksel & bobot HP berat. */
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
        baseMaxHp = 680f,
        baseContactDmg = 62f,
        moveSpeed = 74f,
        halfWidth = 14f,
        heightPx = 44f,
        drawScale = 1.44f
    ),
    FIRE_WORM(
        actorId = "fire_worm",
        displayName = "Fire Worm",
        baseMaxHp = 820f,
        baseContactDmg = 108f,
        moveSpeed = 68f,
        halfWidth = 22f,
        heightPx = 46f,
        drawScale = 1.38f
    ),
    MIMIC(
        actorId = "mimic",
        displayName = "Chest Mimic",
        baseMaxHp = 950f,
        baseContactDmg = 124f,
        moveSpeed = 104f,
        halfWidth = 24f,
        heightPx = 56f,
        drawScale = 1.38f
    ),
    EVIL_WIZARD(
        actorId = "evil_wizard",
        displayName = "Evil Wizard",
        baseMaxHp = 1150f,
        baseContactDmg = 132f,
        moveSpeed = 90f,
        halfWidth = 20f,
        heightPx = 64f,
        drawScale = 1.38f
    ),
    DEMON_LORD(
        actorId = "demon_lord",
        displayName = "DEMON LORD",
        baseMaxHp = 5600f,
        baseContactDmg = 185f,
        moveSpeed = 86f,
        halfWidth = 48f,
        heightPx = 128f,
        drawScale = 1.44f
    ),
    UNDEAD_EXECUTIONER(
        actorId = "undead_executioner",
        displayName = "UNDEAD EXECUTIONER",
        baseMaxHp = 7400f,
        baseContactDmg = 220f,
        moveSpeed = 98f,
        halfWidth = 44f,
        heightPx = 118f,
        drawScale = 2.10f
    ),
    REAPER_WRAITH(
        actorId = "reaper_wraith",
        displayName = "Reaper Wraith",
        baseMaxHp = 360f,
        baseContactDmg = 88f,
        moveSpeed = 112f,
        halfWidth = 14f,
        heightPx = 38f,
        drawScale = 1.24f
    ),
    NECROMANCER("necromancer", "Necromancer", 1450f, 138f, 84f, 20f, 68f, 1.18f),
    GOBLIN("goblin", "Goblin Raider", 780f, 92f, 114f, 16f, 44f, 1.18f),
    MUSHROOM("mushroom", "Spore Brute", 980f, 102f, 74f, 18f, 48f, 1.18f),
    FLYING_EYE("flying_eye", "Sky Eye", 720f, 96f, 106f, 16f, 40f, 1.15f),
    MINOTAUR("minotaur", "Minotaur", 1680f, 148f, 92f, 26f, 76f, 1.22f),
    GORGON("gorgon", "Gorgon", 1380f, 136f, 96f, 20f, 70f, 1.18f),
    KITSUNE("kitsune", "Kitsune", 1320f, 130f, 118f, 20f, 66f, 1.18f),
    FROST_GUARDIAN("frost_guardian", "FROST GUARDIAN", 9200f, 248f, 94f, 48f, 124f, 1.55f),
    SLIME("slime", "Starlit Slime", 560f, 72f, 56f, 22f, 30f, 1.30f),
    BAT("bat", "Cave Bat", 480f, 76f, 122f, 18f, 36f, 0.80f),
    RAT("rat", "Dire Rat", 520f, 74f, 152f, 18f, 28f, 1.35f),
    KARASU_TENGU("karasu_tengu", "Karasu Tengu", 1250f, 135f, 108f, 22f, 64f, 0.80f),
    YAMABUSHI_TENGU("yamabushi_tengu", "Yamabushi Tengu", 1380f, 142f, 88f, 24f, 68f, 0.78f),
    FALLEN_KING("fallen_king", "FALLEN KING", 11_800f, 270f, 104f, 34f, 92f, 1.88f),
    MINOTAUR_WARLORD("minotaur_warlord", "MINOTAUR WARLORD", 2900f, 168f, 88f, 28f, 82f, 1.18f),
    GORGON_QUEEN("gorgon_queen", "GORGON QUEEN", 2100f, 150f, 94f, 22f, 74f, 1.20f)
}

/** Fase AI musuh Hell agar animasi, ambush Mimic, summon, & telegraph terlihat hidup. */
enum class HellEnemyAiState {
    IDLE,
    PATROL,
    REACT,
    OPENING,
    TRANSFORM,
    CHASE,
    JUMPING,
    TELEGRAPH,
    ATTACK,
    SUMMON,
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
    var slowRemainingSec: Float = 0f,
    var poisonRemainingSec: Float = 0f,
    var poisonTickAccumSec: Float = 0f,
    var isDisguisedChest: Boolean = false,
    var isSummonedMinion: Boolean = false,
    var phaseTwoTriggered: Boolean = false,
    var phaseThreeTriggered: Boolean = false,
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
    var patrolDir: Float = 1f,
    var knockbackVx: Float = 0f,
    var knockbackTimeSec: Float = 0f,
    var buffEnrageSec: Float = 0f,
    var buffFortifySec: Float = 0f,
    var enrageTriggered: Boolean = false,
    var fortifyCooldownSec: Float = 7.5f,
    var attackVariant: Int = 0,
    var invulnerableSec: Float = 0f,
    var summonedBossTriggered: Boolean = false,
    var isSummonedBossAlly: Boolean = false,
    var invulnTextCooldownSec: Float = 0f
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
    var isPiercing: Boolean = false,
    var hitEnemyBitmask: Long = 0L,
    var hitPulseAccumSec: Float = 0f,
    var applyBurn: Boolean = false,
    var applyArmorShred: Boolean = false,
    var stunSec: Float = 0f,
    var spawnsOnExpireStripId: String = "",
    var spawnsOnExpireDamage: Float = 0f,
    var spawnsOnExpireRadius: Float = 44f,
    var knockbackForceX: Float = 0f,
    var knockbackForceY: Float = 0f,
    var inflictHeroDebuffMask: Int = 0,
    var spRestoreOnHit: Float = -1f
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
    val heroHp: Int = 2400,
    val heroMaxHp: Int = 2400,
    val heroSp: Int = 160,
    val heroMaxSp: Int = 160,
    val dashCdRemainingSec: Float = 0f,
    val dashCdTotalSec: Float = 3.0f,
    val skillCdRemainingSec: Float = 0f,
    val skillCdTotalSec: Float = 5.0f,
    val magicCdRemainingSec: Float = 0f,
    val magicCdTotalSec: Float = 9.0f,
    val ultCdRemainingSec: Float = 0f,
    val ultCdTotalSec: Float = 18.0f,
    val morphCdRemainingSec: Float = 0f,
    val morphCdTotalSec: Float = 6.0f,
    val heroShieldHp: Int = 0,
    val heroComboStep: Int = 0,
    val bossAlive: Boolean = true,
    val bossName: String = "DEMON LORD",
    val bossPhaseTwo: Boolean = false,
    val bossHpFraction: Float = 1f,
    val bossRespawnRemainingSec: Int = 0,
    val activeBossName: String = "DEMON LORD",
    val activeBossAlive: Boolean = true,
    val activeBossPhaseTwo: Boolean = false,
    val activeBossPhaseThree: Boolean = false,
    val activeBossHpFraction: Float = 1f,
    val activeBossRespawnRemainingSec: Int = 0,
    val deathTimeoutRemainingSec: Int = 0,
    val isHealingAtYggdrasil: Boolean = false,
    val switchAnimProgress: Float = 0f,
    val isSwitchingToBattle: Boolean = false,
    val isPaused: Boolean = false,
    val aliveSkeletons: Int = 0,
    val aliveFireWorms: Int = 0,
    val aliveMimics: Int = 0,
    val aliveWizards: Int = 0,
    val aliveSkyMobs: Int = 0,
    val isWallClimbing: Boolean = false,
    val isChargingAttack: Boolean = false,
    val heroChargeRatio: Float = 0f,
    val rpgComboCount: Int = 0,
    val rpgComboBonusPercent: Int = 0,
    val heroKnockbackActive: Boolean = false,
    val heroEnergy: Int = 0,
    val heroEnergyMax: Int = 100,
    val isOverdriveActive: Boolean = false,
    val heroOverdriveSec: Float = 0f,
    val heroBuffAegisSec: Float = 0f,
    val heroBuffHasteSec: Float = 0f,
    val heroDebuffBurnSec: Float = 0f,
    val heroDebuffPoisonSec: Float = 0f,
    val heroDebuffCurseSec: Float = 0f,
    val heroDebuffSlowSec: Float = 0f,
    val wizAegisRemainingSec: Float = 0f,
    val wizRegenRemainingSec: Float = 0f,
    val wizManaWardRemainingSec: Float = 0f,
    val wizSovereignRemainingSec: Float = 0f,
    val activeBuffSummaryCount: Int = 0,
    val activeBossInvulnerableSec: Float = 0f,
    val activeBossSummonedAllyName: String = "",
    val isFallenThroneSealed: Boolean = false
)

/** Sinyal audio combat & boss per tick simulasi agar pertarungan terasa hidup dan menggelegar! */
data class HellCombatAudioCues(
    val critHit: Boolean = false,
    val bossRoar: Boolean = false,
    val bossSlam: Boolean = false,
    val bossDefeated: Boolean = false,
    val heroHurt: Boolean = false,
    val morphBurst: Boolean = false,
    val bossBgmActive: Boolean = false,
    val buffApplied: Boolean = false,
    val debuffApplied: Boolean = false,
    val energySurge: Boolean = false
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

/** Hasil instan satu tombol aksi tempur (ATK / DASH / SKILL / MAGIC / ULT) untuk kamera & SFX langsung. */
data class HellActionFeedback(
    val triggered: Boolean = false,
    val cameraTrauma: Float = 0f,
    val landedCrit: Boolean = false,
    val wasChargedAttack: Boolean = false,
    val wasPerfectDodge: Boolean = false
)
