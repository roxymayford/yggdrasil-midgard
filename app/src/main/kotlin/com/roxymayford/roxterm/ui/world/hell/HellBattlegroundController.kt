package com.roxymayford.roxterm.ui.world.hell

import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Mesin simulasi 60 Hz untuk **Hell Battleground** (bebas alokasi heap di hot-path):
 * - **Dual Meta Form** (`HellHeroForm.HELL_KNIGHT` Bruiser/Burn vs `HellHeroForm.NIGHTBORNE` Assassin/Crit),
 * - **Cooldown** pada semua skill (`ATK`, `DASH`, `FLAME`/`VOID`, `ULT`) serta **Morph Swap (`6.0s`)**,
 * - **Switch Mode Animation** + **Pixel Explode Morph** saat masuk & keluar Neraka (auto-landscape),
 * - **3 Tier Musuh** (`4–6` Skeleton, `1–3` Evil Wizard, `1` Demon Lord Overlord) dengan AI hidup
 *   naik/turun platform, skill PVFX + telegraph, respawn timer, opsi `EASY`/`NORMAL`/`HARD`, & reward `10–400` Gold,
 * - **Timeout Kematian `180 detik`** jika hero mati + **Healing otomatis di dekat Pohon Yggdrasil** saat keluar arena.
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

    // Animasi Switch Mode & Pixel Explode Morph (0 -> 1 saat masuk/keluar Hell atau swap form)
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

    // Daftar musuh & kolam VFX/floating-text yang dipakai ulang (zero-allocation!)
    val enemies: MutableList<HellEnemyEntity> = ArrayList(12)
    val platforms: MutableList<HellPlatformLedge> = ArrayList(10)
    val activeVfx: Array<HellActiveVfx> = Array(MAX_VFX_SLOTS) { HellActiveVfx() }
    val floatingTexts: Array<HellFloatingText> = Array(MAX_FLOATING_TEXTS) { HellFloatingText() }

    private var arenaLeftX: Float = 64f
    private var arenaRightX: Float = 1400f
    private var floorY: Float = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
    private var arenaInitializedForWidth: Float = -1f
    private var rngSeed: Long = 0x5EED_CAFE_1337L
    private var attackComboToggle: Boolean = false

    /** Menyetel ulang arena Hell berdasarkan geometri [world] dan [difficulty] aktif. */
    fun ensureArenaInitialized(world: RealmWorld, forceReset: Boolean = false) {
        val left = RealmLayout.TILE_SIZE * 2f
        val right = (world.lavaStartTileX - 1) * RealmLayout.TILE_SIZE.toFloat()
        val fY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        if (!forceReset && abs(arenaInitializedForWidth - (right - left)) < 1f && enemies.isNotEmpty()) {
            return
        }
        arenaLeftX = left
        arenaRightX = right.coerceAtLeast(left + 480f)
        floorY = fY
        arenaInitializedForWidth = arenaRightX - arenaLeftX

        platforms.clear()
        val halfW = (RealmLayout.BOOTH_FLOOR_WIDTH_TILES * RealmLayout.TILE_SIZE) * 0.5f
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (booth.zone == WorldZone.HELL) {
                platforms.add(
                    HellPlatformLedge(
                        leftX = (booth.signX - halfW + 16f).coerceAtLeast(arenaLeftX + 16f),
                        rightX = (booth.signX + halfW + 16f).coerceAtMost(arenaRightX - 16f),
                        surfaceY = booth.y
                    )
                )
            }
        }
        // Fallback minimal 3 platform jika booth Hell kosong
        if (platforms.isEmpty()) {
            val span = arenaRightX - arenaLeftX
            platforms.add(HellPlatformLedge(arenaLeftX + span * 0.10f, arenaLeftX + span * 0.30f, floorY - 64f))
            platforms.add(HellPlatformLedge(arenaLeftX + span * 0.38f, arenaLeftX + span * 0.62f, floorY - 128f))
            platforms.add(HellPlatformLedge(arenaLeftX + span * 0.70f, arenaLeftX + span * 0.90f, floorY - 64f))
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
        triggerMorphBurst(playerX, playerY, toBattle = true)
        spawnFloatingText(
            text = "${activeForm.metaTag} FORM!",
            x = playerX,
            y = playerY - 56f,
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
        heroInvulnSec = 0.65f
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
    fun triggerBasicAttack(playerX: Float, playerY: Float, facingRight: Boolean): Float {
        if (!isBattleModeActive || isPaused || basicAtkCdSec > 0f || heroHp <= 0f) return 0f
        basicAtkCdSec = activeForm.basicAtkCooldownSec
        heroActionLockSec = 0.24f
        heroAnimElapsedMs = 0L
        attackComboToggle = !attackComboToggle
        heroAnimClip = when (activeForm) {
            HellHeroForm.NIGHTBORNE -> "attack"
            HellHeroForm.HELL_KNIGHT -> if (attackComboToggle) "combo" else "attack"
        }
        val dir = if (facingRight) 1f else -1f
        val hitX = playerX + dir * (if (activeForm == HellHeroForm.NIGHTBORNE) 44f else 48f)
        val hitY = playerY - 26f
        val vfxId = if (activeForm == HellHeroForm.NIGHTBORNE) "hell_x_slash" else "hell_greatsword_sweep"
        spawnVfx(
            stripId = vfxId,
            x = hitX,
            y = hitY,
            scale = if (activeForm == HellHeroForm.NIGHTBORNE) 1.05f else 1.15f,
            facingRight = facingRight,
            durationSec = 0.34f,
            friendly = true
        )
        val hits = applyPlayerDamageCircle(
            cx = hitX,
            cy = hitY,
            radius = if (activeForm == HellHeroForm.NIGHTBORNE) 58f else 62f,
            baseDmg = activeForm.basicAtkDamage,
            forceCrit = heroGuaranteedCrit,
            applyBurn = false,
            applyArmorShred = false,
            stunSec = 0f,
            knockbackDir = dir
        )
        if (hits > 0) {
            heroGuaranteedCrit = false
            val spGain = if (activeForm == HellHeroForm.NIGHTBORNE) 14f else 16f
            heroSp = (heroSp + spGain * hits.coerceAtMost(2)).coerceAtMost(activeForm.maxSp)
            return 0.10f
        }
        return 0.03f
    }

    /** Menjalankan `DASH` (`Shadow Blink` i-frame + 100% Crit vs `Fire Dash` Super-Armor + cleave). */
    fun triggerDash(playerX: Float, playerY: Float, facingRight: Boolean): Float {
        if (!isBattleModeActive || isPaused || dashCdSec > 0f || heroHp <= 0f) return 0f
        dashCdSec = activeForm.dashCooldownSec
        val dir = if (facingRight) 1f else -1f
        heroDashTimeSec = if (activeForm == HellHeroForm.NIGHTBORNE) 0.18f else 0.22f
        heroDashVelocityX = dir * (if (activeForm == HellHeroForm.NIGHTBORNE) 520f else 420f)
        heroInvulnSec = maxOf(heroInvulnSec, if (activeForm == HellHeroForm.NIGHTBORNE) 0.36f else 0.28f)
        heroAnimElapsedMs = 0L
        if (activeForm == HellHeroForm.NIGHTBORNE) {
            heroGuaranteedCrit = true
            spawnVfx("hell_shadow_step", playerX, playerY - 24f, 1.15f, facingRight, 0.36f, friendly = true)
            spawnFloatingText("CRIT READY!", playerX, playerY - 52f, 0xFFE0B4FFL)
        } else {
            heroSuperArmorSec = maxOf(heroSuperArmorSec, 0.45f)
            heroAnimClip = "dash"
            spawnVfx("hell_fire_dash", playerX + dir * 20f, playerY - 22f, 1.15f, facingRight, 0.38f, friendly = true)
            applyPlayerDamageCircle(
                cx = playerX + dir * 34f,
                cy = playerY - 24f,
                radius = 52f,
                baseDmg = 45f,
                forceCrit = false,
                applyBurn = true,
                applyArmorShred = false,
                stunSec = 0f,
                knockbackDir = dir
            )
        }
        return 0.08f
    }

    /** Menjalankan Skill utama (`VOID` Armor Shred Burst vs `FLAME` Pillar Burn + Heal 6% HP). */
    fun triggerSkill(playerX: Float, playerY: Float, facingRight: Boolean): Float {
        if (!isBattleModeActive || isPaused || skillCdSec > 0f || heroHp <= 0f) return 0f
        if (heroSp < activeForm.skillSpCost) {
            spawnFloatingText("SP KURANG!", playerX, playerY - 54f, 0xFF84C6FFL)
            return 0f
        }
        heroSp = (heroSp - activeForm.skillSpCost).coerceAtLeast(0f)
        skillCdSec = activeForm.skillCooldownSec
        heroActionLockSec = 0.32f
        heroAnimElapsedMs = 0L
        val dir = if (facingRight) 1f else -1f
        val targetX = (playerX + dir * 64f).coerceIn(arenaLeftX + 20f, arenaRightX - 20f)

        return if (activeForm == HellHeroForm.NIGHTBORNE) {
            heroAnimClip = "attack"
            spawnVfx("hell_void_implosion", targetX, playerY - 28f, 1.35f, facingRight, 0.56f, friendly = true)
            val hits = applyPlayerDamageCircle(
                cx = targetX,
                cy = playerY - 28f,
                radius = 86f,
                baseDmg = 128f,
                forceCrit = heroGuaranteedCrit,
                applyBurn = false,
                applyArmorShred = true,
                stunSec = 0.25f,
                knockbackDir = dir
            )
            if (hits > 0) heroGuaranteedCrit = false
            0.22f
        } else {
            heroAnimClip = "combo"
            heroSuperArmorSec = maxOf(heroSuperArmorSec, 0.70f)
            spawnVfx("levi_fire_pillar", targetX, playerY - 46f, 1.35f, facingRight, 0.62f, friendly = true)
            val hits = applyPlayerDamageCircle(
                cx = targetX,
                cy = playerY - 34f,
                radius = 84f,
                baseDmg = 118f,
                forceCrit = false,
                applyBurn = true,
                applyArmorShred = false,
                stunSec = 0.35f,
                knockbackDir = dir
            )
            if (hits > 0) {
                val heal = activeForm.maxHp * 0.06f
                heroHp = (heroHp + heal).coerceAtMost(activeForm.maxHp)
                spawnFloatingText("+${heal.roundToInt()} HP", playerX, playerY - 56f, 0xFF7BF08CL)
            }
            0.24f
        }
    }

    /** Menjalankan Ultimate (`Void Rift` Crit Barrage vs `Holy Inferno Sword` Stagger Nova). */
    fun triggerUltimate(playerX: Float, playerY: Float, facingRight: Boolean): Float {
        if (!isBattleModeActive || isPaused || ultCdSec > 0f || heroHp <= 0f) return 0f
        if (heroSp < activeForm.ultSpCost) {
            spawnFloatingText("BUTUH 80 SP!", playerX, playerY - 54f, 0xFFFFD65AL)
            return 0f
        }
        heroSp = (heroSp - activeForm.ultSpCost).coerceAtLeast(0f)
        ultCdSec = activeForm.ultCooldownSec
        heroActionLockSec = 0.44f
        heroInvulnSec = maxOf(heroInvulnSec, 0.55f)
        heroAnimElapsedMs = 0L
        val dir = if (facingRight) 1f else -1f
        val targetX = (playerX + dir * 78f).coerceIn(arenaLeftX + 24f, arenaRightX - 24f)

        return if (activeForm == HellHeroForm.NIGHTBORNE) {
            heroAnimClip = "attack"
            spawnVfx("hell_void_rift", targetX, playerY - 44f, 1.55f, facingRight, 0.78f, friendly = true)
            spawnVfx("hell_shadow_explosion", targetX, playerY - 30f, 1.30f, facingRight, 0.55f, friendly = true)
            applyPlayerDamageCircle(
                cx = targetX,
                cy = playerY - 36f,
                radius = 118f,
                baseDmg = 260f,
                forceCrit = true,
                applyBurn = false,
                applyArmorShred = true,
                stunSec = 0.65f,
                knockbackDir = dir
            )
            heroGuaranteedCrit = false
            0.42f
        } else {
            heroAnimClip = "combo"
            heroSuperArmorSec = maxOf(heroSuperArmorSec, 1.10f)
            spawnVfx("hell_holy_sword_fall", targetX, playerY - 54f, 1.50f, facingRight, 0.80f, friendly = true)
            spawnVfx("levi_fire_nova", targetX, playerY - 12f, 1.65f, facingRight, 0.65f, friendly = true)
            applyPlayerDamageCircle(
                cx = targetX,
                cy = playerY - 32f,
                radius = 128f,
                baseDmg = 245f,
                forceCrit = false,
                applyBurn = true,
                applyArmorShred = false,
                stunSec = 1.25f,
                knockbackDir = dir
            )
            0.48f
        }
    }

    /**
     * Satu langkah simulasi 60 Hz — menangani:
     * 1. Hitung mundur timeout kematian (`180s`),
     * 2. Pemulihan otomatis di dekat Pohon Yggdrasil saat keluar Battleground,
     * 3. Deteksi masuk/keluar zona Neraka (`WorldZone.HELL`),
     * 4. Cooldown, animasi hero, AI hidup seluruh Skeleton/Wizard/Demon Lord, proyektil VFX, & reward Gold.
     */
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
        val dt = dtSec.coerceIn(0f, 0.05f)
        if (dt <= 0f) return HellStepEvents()

        // 1. Timer timeout kematian 180 detik selalu berjalan bahkan saat di Earth!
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

        // 2. Deteksi otomatis masuk/keluar Hell Battleground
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

        // 3. Pemulihan otomatis saat keluar battleground dan berada di dekat Pohon Yggdrasil!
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
            stepActiveVfx(dt, playerX, playerY)
            return HellStepEvents(
                enteredBattleModeNow = enteredBattleNow,
                exitedBattleModeNow = exitedBattleNow,
                blockedByDeathTimeoutSec = blockedByDeathSec,
                yggdrasilHealedFullNow = healedFullNow
            )
        }

        isHealingAtYggdrasil = false
        if (isPaused) {
            return HellStepEvents(
                enteredBattleModeNow = enteredBattleNow,
                exitedBattleModeNow = exitedBattleNow
            )
        }

        // 4. Cooldown & regenerasi pasif SP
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

        // Update klip animasi hero
        heroAnimElapsedMs += (dt * 1_000f).toLong().coerceAtLeast(1L)
        if (heroActionLockSec <= 0f) {
            heroAnimClip = when {
                heroDashTimeSec > 0f && activeForm == HellHeroForm.HELL_KNIGHT -> "dash"
                !playerGrounded && activeForm == HellHeroForm.HELL_KNIGHT -> if (playerVy < 0f) "jump" else "fall"
                abs(playerVx) > 12f -> "run"
                else -> "idle"
            }
        }

        // 5. Simulasi AI seluruh Skeleton, Evil Wizard, & Demon Lord
        var totalGold = 0
        var lastDefeatedName: String? = null
        var trauma = 0f

        for (i in enemies.indices) {
            val enemy = enemies[i]
            val result = stepEnemy(enemy, dt, playerX, playerY)
            if (result.gold > 0) {
                totalGold += result.gold
                lastDefeatedName = enemy.kind.displayName
            }
            if (result.trauma > trauma) trauma = result.trauma
        }

        // 6. Simulasi VFX aktif & hit detection proyektil/telegraph musuh
        val vfxTrauma = stepActiveVfx(dt, playerX, playerY)
        if (vfxTrauma > trauma) trauma = vfxTrauma

        // 7. Cek apakah hero mati -> Timeout 180 detik & keluar Hell otomatis!
        var diedNow = false
        if (heroHp <= 0f) {
            diedNow = true
            deathTimeoutRemainingSec = DEATH_TIMEOUT_SECONDS
            // Bangun kembali di Bumi dalam kondisi terluka (25% HP) agar penyembuhan di Pohon Yggdrasil terasa nyata!
            heroHp = (activeForm.maxHp * 0.25f).coerceAtLeast(60f)
            heroSp = (activeForm.maxSp * 0.30f)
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
            cameraTrauma = trauma
        )
    }

    /** Menghasilkan snapshot immutable ringkas untuk Compose HUD. */
    fun buildHudSnapshot(): HellBattleHudSnapshot {
        var boss: HellEnemyEntity? = null
        var aliveSkels = 0
        var aliveWizards = 0
        for (i in enemies.indices) {
            val e = enemies[i]
            when (e.kind) {
                HellEnemyKind.DEMON_LORD -> boss = e
                HellEnemyKind.SKELETON -> if (e.isAlive) aliveSkels++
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
            aliveWizards = aliveWizards
        )
    }

    /** Memeriksa nilai reward Gold untuk setiap tier musuh (terjamin dalam rentang `10..400`). */
    fun goldRewardFor(kind: HellEnemyKind, diff: HellDifficulty = difficulty): Int = when (kind) {
        HellEnemyKind.SKELETON -> diff.skeletonGold
        HellEnemyKind.EVIL_WIZARD -> diff.wizardGold
        HellEnemyKind.DEMON_LORD -> diff.bossGold
    }

    private fun spawnEnemyRoster() {
        enemies.clear()
        val span = (arenaRightX - arenaLeftX).coerceAtLeast(480f)
        var slot = 0

        // 1. Skeleton (Paling banyak: 4 / 5 / 6) tersebar di lantai & platform rendah
        val skCount = difficulty.skeletonCount
        for (i in 0 until skCount) {
            val frac = (i + 0.8f) / (skCount + 0.6f)
            val sx = arenaLeftX + span * frac
            val onPlatform = (i % 2 == 1) && platforms.isNotEmpty()
            val sy = if (onPlatform) {
                val p = platforms[i % platforms.size]
                p.surfaceY
            } else {
                floorY
            }
            val startX = if (onPlatform) platforms[i % platforms.size].centerX else sx
            val maxHp = HellEnemyKind.SKELETON.baseMaxHp * difficulty.enemyHpMult
            enemies.add(
                HellEnemyEntity(
                    slotId = slot++,
                    kind = HellEnemyKind.SKELETON,
                    homeX = startX,
                    homeY = sy,
                    maxHp = maxHp,
                    hp = maxHp,
                    attackCooldownSec = 1.0f + (i % 3) * 0.4f,
                    patrolDir = if (i % 2 == 0) 1f else -1f
                )
            )
        }

        // 2. Evil Wizard 2 (Elite: 1 / 2 / 3) langsung bertengger di platform atas!
        val wzCount = difficulty.wizardCount
        for (i in 0 until wzCount) {
            val plat = platforms[(i * 2) % platforms.size]
            val maxHp = HellEnemyKind.EVIL_WIZARD.baseMaxHp * difficulty.enemyHpMult
            enemies.add(
                HellEnemyEntity(
                    slotId = slot++,
                    kind = HellEnemyKind.EVIL_WIZARD,
                    homeX = plat.centerX,
                    homeY = plat.surfaceY,
                    maxHp = maxHp,
                    hp = maxHp,
                    attackCooldownSec = 1.8f + i * 0.6f,
                    specialCooldownSec = 4.2f + i * 0.9f
                )
            )
        }

        // 3. Demon Lord (Overlord Main Boss — HANYA 1!) di jantung arena Neraka!
        val bossX = arenaLeftX + span * 0.36f
        val bossMaxHp = HellEnemyKind.DEMON_LORD.baseMaxHp * difficulty.enemyHpMult
        enemies.add(
            HellEnemyEntity(
                slotId = slot,
                kind = HellEnemyKind.DEMON_LORD,
                homeX = bossX,
                homeY = floorY,
                maxHp = bossMaxHp,
                hp = bossMaxHp,
                attackCooldownSec = 2.0f,
                specialCooldownSec = 5.5f,
                leapCooldownSec = 4.5f
            )
        )
    }

    private data class EnemyTickOut(val gold: Int = 0, val trauma: Float = 0f)

    private fun stepEnemy(enemy: HellEnemyEntity, dt: Float, playerX: Float, playerY: Float): EnemyTickOut {
        enemy.animElapsedMs += (dt * 1_000f).toLong().coerceAtLeast(1L)
        enemy.hurtFlashSec = (enemy.hurtFlashSec - dt).coerceAtLeast(0f)
        enemy.armorShredRemainingSec = (enemy.armorShredRemainingSec - dt).coerceAtLeast(0f)

        // Jika sudah mati: jalankan Respawn Timer!
        if (enemy.aiState == HellEnemyAiState.DEAD) {
            enemy.respawnRemainingSec -= dt
            if (enemy.respawnRemainingSec <= 0f) {
                respawnEnemy(enemy)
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

        // Stun / Stagger (misal dari Holy Inferno Sword)
        if (enemy.stunRemainingSec > 0f) {
            enemy.stunRemainingSec = (enemy.stunRemainingSec - dt).coerceAtLeast(0f)
            enemy.aiState = HellEnemyAiState.HURT
            return EnemyTickOut()
        }

        enemy.attackCooldownSec = (enemy.attackCooldownSec - dt).coerceAtLeast(0f)
        enemy.specialCooldownSec = (enemy.specialCooldownSec - dt).coerceAtLeast(0f)
        enemy.leapCooldownSec = (enemy.leapCooldownSec - dt).coerceAtLeast(0f)

        // Phase II Enrage Demon Lord (< 50% HP)!
        var trauma = 0f
        if (enemy.kind == HellEnemyKind.DEMON_LORD && !enemy.phaseTwoTriggered && enemy.hp <= enemy.maxHp * 0.50f) {
            enemy.phaseTwoTriggered = true
            spawnVfx("hell_boss_roar_wave", enemy.x, enemy.y - 46f, 1.75f, enemy.facingRight, 0.75f, friendly = false)
            spawnFloatingText("PHASE II: ENRAGE!", enemy.x, enemy.y - 98f, 0xFFFF5260L, isCrit = true)
            if (difficulty.enableFireTornado) {
                val tDir = if (playerX >= enemy.x) 1f else -1f
                spawnVfx(
                    stripId = "hell_fire_tornado",
                    x = enemy.x + tDir * 36f,
                    y = floorY - 34f,
                    scale = 1.45f,
                    facingRight = tDir > 0f,
                    durationSec = 3.6f,
                    friendly = false,
                    vx = tDir * 95f,
                    damage = 32f * difficulty.enemyDmgMult,
                    hitRadius = 38f
                )
            }
            trauma = 0.40f
        }

        val dx = playerX - enemy.x
        val dy = playerY - enemy.y
        val dist = hypot(dx, dy)

        when (enemy.aiState) {
            HellEnemyAiState.HURT -> {
                enemy.stateTimerSec -= dt
                if (enemy.stateTimerSec <= 0f) {
                    enemy.aiState = HellEnemyAiState.CHASE
                }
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
                val arcHeight = if (enemy.kind == HellEnemyKind.DEMON_LORD) 104f else 62f
                enemy.x = enemy.leapStartX + (enemy.leapTargetX - enemy.leapStartX) * u
                enemy.y = enemy.leapStartY + (enemy.leapTargetY - enemy.leapStartY) * u - sin(u * PI).toFloat() * arcHeight
                if (u >= 1f) {
                    enemy.x = enemy.leapTargetX
                    enemy.y = enemy.leapTargetY
                    enemy.aiState = HellEnemyAiState.CHASE
                    enemy.animElapsedMs = 0L
                    if (enemy.kind == HellEnemyKind.DEMON_LORD) {
                        // Landing Fire Nova Slam saat Boss mendarat di platform / lantai!
                        spawnVfx(
                            stripId = "levi_fire_nova",
                            x = enemy.x,
                            y = enemy.y - 8f,
                            scale = 1.75f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.65f,
                            friendly = false,
                            damage = 44f * difficulty.enemyDmgMult,
                            hitRadius = 86f
                        )
                        trauma = maxOf(trauma, 0.34f)
                    }
                }
            }

            HellEnemyAiState.BLINK -> {
                enemy.stateTimerSec -= dt
                if (enemy.stateTimerSec <= 0f) {
                    enemy.x = enemy.leapTargetX
                    enemy.y = enemy.leapTargetY
                    spawnVfx("hell_teleport_in", enemy.x, enemy.y - 34f, 1.25f, enemy.facingRight, 0.42f, friendly = false)
                    enemy.aiState = HellEnemyAiState.CHASE
                    enemy.animElapsedMs = 0L
                }
            }

            HellEnemyAiState.TELEGRAPH -> {
                enemy.facingRight = dx >= 0f
                enemy.stateTimerSec -= dt
                if (enemy.stateTimerSec <= 0f) {
                    if (enemy.activeSkillIndex == 99) {
                        // Mulai lompat naik/turun platform!
                        enemy.aiState = HellEnemyAiState.JUMPING
                        enemy.stateTimerSec = 0f
                        enemy.leapStartX = enemy.x
                        enemy.leapStartY = enemy.y
                        enemy.leapDurationSec = if (enemy.kind == HellEnemyKind.DEMON_LORD) 0.72f else 0.52f
                    } else {
                        enemy.aiState = HellEnemyAiState.ATTACK
                        enemy.animElapsedMs = 0L
                        enemy.hasDealtAttackHit = false
                        enemy.stateTimerSec = when (enemy.kind) {
                            HellEnemyKind.SKELETON -> 0.85f
                            HellEnemyKind.EVIL_WIZARD -> 0.62f
                            HellEnemyKind.DEMON_LORD -> 1.05f
                        }
                    }
                }
            }

            HellEnemyAiState.ATTACK -> {
                enemy.stateTimerSec -= dt
                if (!enemy.hasDealtAttackHit && enemy.stateTimerSec <= 0.45f) {
                    enemy.hasDealtAttackHit = true
                    trauma = maxOf(trauma, executeEnemySkillImpact(enemy, playerX, playerY))
                }
                if (enemy.stateTimerSec <= 0f) {
                    enemy.aiState = HellEnemyAiState.CHASE
                    enemy.animElapsedMs = 0L
                }
            }

            HellEnemyAiState.IDLE,
            HellEnemyAiState.PATROL,
            HellEnemyAiState.CHASE -> {
                val aggroRange = when (enemy.kind) {
                    HellEnemyKind.SKELETON -> 260f
                    HellEnemyKind.EVIL_WIZARD -> 380f
                    HellEnemyKind.DEMON_LORD -> 540f
                }
                if (dist > aggroRange) {
                    enemy.aiState = HellEnemyAiState.PATROL
                    val stepX = enemy.patrolDir * (enemy.kind.moveSpeed * 0.45f) * dt
                    enemy.x = (enemy.x + stepX).coerceIn(arenaLeftX + 24f, arenaRightX - 24f)
                    if (abs(enemy.x - enemy.homeX) > 95f) enemy.patrolDir *= -1f
                    enemy.facingRight = enemy.patrolDir > 0f
                } else {
                    if (enemy.aiState == HellEnemyAiState.PATROL && enemy.kind == HellEnemyKind.SKELETON) {
                        enemy.aiState = HellEnemyAiState.REACT
                        enemy.stateTimerSec = 0.35f
                        enemy.animElapsedMs = 0L
                        return EnemyTickOut(trauma = trauma)
                    }
                    enemy.aiState = HellEnemyAiState.CHASE
                    enemy.facingRight = dx >= 0f
                    stepEnemyChaseAndDecisions(enemy, dt, playerX, playerY, dx, dy, dist)
                }
            }

            HellEnemyAiState.DEAD -> Unit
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
        dx: Float,
        dy: Float,
        dist: Float
    ) {
        when (enemy.kind) {
            HellEnemyKind.SKELETON -> {
                // Jika player ada di platform rendah terdekat, Skeleton bisa ikut melompat naik!
                if (dy < -36f && enemy.leapCooldownSec <= 0f && abs(dx) < 120f) {
                    val plat = findPlatformNear(playerX, playerY)
                    if (plat != null) {
                        enemy.leapTargetX = playerX.coerceIn(plat.leftX + 12f, plat.rightX - 12f)
                        enemy.leapTargetY = plat.surfaceY
                        enemy.leapCooldownSec = 4.2f
                        enemy.activeSkillIndex = 99
                        enemy.aiState = HellEnemyAiState.TELEGRAPH
                        enemy.stateTimerSec = 0.22f
                        return
                    }
                }
                if (abs(dx) > 38f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    enemy.x = (enemy.x + dir * enemy.kind.moveSpeed * dt).coerceIn(arenaLeftX + 20f, arenaRightX - 20f)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 84f) {
                    enemy.activeSkillIndex = if (enemy.specialCooldownSec <= 0f) 1 else 0
                    enemy.attackCooldownSec = 2.0f + difficulty.telegraphBonusSec
                    if (enemy.activeSkillIndex == 1) enemy.specialCooldownSec = 5.5f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.36f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x + (if (enemy.facingRight) 16f else -16f), enemy.y - 34f, 1.0f, enemy.facingRight, 0.36f, friendly = false)
                }
            }

            HellEnemyKind.EVIL_WIZARD -> {
                // Jika pemain terlalu dekat (< 78 px), Evil Wizard BLINK / JUMP ke platform lain yang lebih aman!
                if (dist < 78f && enemy.leapCooldownSec <= 0f && platforms.isNotEmpty()) {
                    val targetPlat = findFarthestPlatformFrom(playerX)
                    enemy.leapTargetX = targetPlat.centerX
                    enemy.leapTargetY = targetPlat.surfaceY
                    enemy.leapCooldownSec = 5.0f
                    if (nextUnitFloat() < 0.55f) {
                        spawnVfx("hell_blink_out", enemy.x, enemy.y - 34f, 1.25f, enemy.facingRight, 0.38f, friendly = false)
                        enemy.aiState = HellEnemyAiState.BLINK
                        enemy.stateTimerSec = 0.34f
                    } else {
                        enemy.activeSkillIndex = 99
                        enemy.aiState = HellEnemyAiState.TELEGRAPH
                        enemy.stateTimerSec = 0.16f
                    }
                    return
                }
                if (abs(dx) > 175f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    enemy.x = (enemy.x + dir * enemy.kind.moveSpeed * dt).coerceIn(arenaLeftX + 24f, arenaRightX - 24f)
                }
                if (enemy.attackCooldownSec <= 0f && dist < 340f) {
                    enemy.activeSkillIndex = if (enemy.specialCooldownSec <= 0f) 1 else 0
                    enemy.attackCooldownSec = 2.5f + difficulty.telegraphBonusSec
                    if (enemy.activeSkillIndex == 1) enemy.specialCooldownSec = 5.8f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.42f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x, enemy.y - 46f, 1.1f, enemy.facingRight, 0.40f, friendly = false)
                }
            }

            HellEnemyKind.DEMON_LORD -> {
                val speedMult = if (enemy.phaseTwoTriggered) 1.25f else 1.0f
                // ANTI-CAMPING ALIVE AI: jika pemain naik ke platform atau turun jauh dari Boss -> LOMPAT MENGEJAR!
                val heightDiff = abs(playerY - enemy.y)
                if (heightDiff > 34f && enemy.leapCooldownSec <= 0f && dist < 360f) {
                    val targetPlat = if (playerY < floorY - 24f) findPlatformNear(playerX, playerY) else null
                    enemy.leapTargetX = if (targetPlat != null) {
                        playerX.coerceIn(targetPlat.leftX + 24f, targetPlat.rightX - 24f)
                    } else {
                        playerX.coerceIn(arenaLeftX + 48f, arenaRightX - 48f)
                    }
                    enemy.leapTargetY = targetPlat?.surfaceY ?: floorY
                    enemy.leapCooldownSec = if (enemy.phaseTwoTriggered) 4.2f else 5.8f
                    enemy.activeSkillIndex = 99
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.48f + difficulty.telegraphBonusSec
                    spawnVfx("hell_ground_crack_warn", enemy.x, enemy.y - 4f, 1.45f, enemy.facingRight, 0.50f, friendly = false)
                    return
                }

                if (abs(dx) > 64f) {
                    val dir = if (dx >= 0f) 1f else -1f
                    enemy.x = (enemy.x + dir * enemy.kind.moveSpeed * speedMult * dt).coerceIn(arenaLeftX + 44f, arenaRightX - 44f)
                }

                // Pilihan skill Boss: 0 = Inferno Cleave Wave, 1 = Abyssal Meteor Rain, 2 = Hellfire Tornado
                if (enemy.specialCooldownSec <= 0f && dist < 440f) {
                    enemy.activeSkillIndex = if (enemy.phaseTwoTriggered && difficulty.enableFireTornado && nextUnitFloat() < 0.42f) 2 else 1
                    enemy.specialCooldownSec = if (enemy.phaseTwoTriggered) 5.2f else 6.8f
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.55f + difficulty.telegraphBonusSec
                    spawnVfx("hell_boss_roar_wave", enemy.x, enemy.y - 48f, 1.35f, enemy.facingRight, 0.52f, friendly = false)
                } else if (enemy.attackCooldownSec <= 0f && dist < 138f) {
                    enemy.activeSkillIndex = 0
                    enemy.attackCooldownSec = (if (enemy.phaseTwoTriggered) 1.9f else 2.5f) + difficulty.telegraphBonusSec
                    enemy.aiState = HellEnemyAiState.TELEGRAPH
                    enemy.stateTimerSec = 0.46f + difficulty.telegraphBonusSec
                    spawnVfx("hell_attack_glint", enemy.x + (if (enemy.facingRight) 28f else -28f), enemy.y - 54f, 1.35f, enemy.facingRight, 0.45f, friendly = false)
                }
            }
        }
    }

    private fun executeEnemySkillImpact(enemy: HellEnemyEntity, playerX: Float, playerY: Float): Float {
        val dir = if (enemy.facingRight) 1f else -1f
        val dmgMult = difficulty.enemyDmgMult
        return when (enemy.kind) {
            HellEnemyKind.SKELETON -> {
                if (enemy.activeSkillIndex == 1) {
                    spawnVfx(
                        stripId = "hell_bone_spike_erupt",
                        x = enemy.x + dir * 48f,
                        y = enemy.y - 16f,
                        scale = 1.20f,
                        facingRight = enemy.facingRight,
                        durationSec = 0.58f,
                        friendly = false,
                        damage = 34f * dmgMult,
                        hitRadius = 42f
                    )
                } else {
                    damageHeroIfInRange(enemy.x + dir * 32f, enemy.y - 22f, 46f, 26f * dmgMult, playerX, playerY)
                }
                0.08f
            }

            HellEnemyKind.EVIL_WIZARD -> {
                if (enemy.activeSkillIndex == 1) {
                    // Shadow Spikes langsung muncul di bawah kaki pemain setelah delay singkat!
                    spawnVfx(
                        stripId = "hell_meteor_shadow",
                        x = playerX,
                        y = playerY - 2f,
                        scale = 1.10f,
                        facingRight = true,
                        durationSec = 0.48f + difficulty.telegraphBonusSec,
                        friendly = false,
                        spawnsOnExpireStripId = "hell_shadow_spikes",
                        spawnsOnExpireDamage = 44f * dmgMult,
                        spawnsOnExpireRadius = 48f
                    )
                } else {
                    // Shadow Bolt proyektil meluncur ke arah pemain!
                    val len = hypot(playerX - enemy.x, (playerY - 24f) - (enemy.y - 36f)).coerceAtLeast(1f)
                    val spd = 195f
                    spawnVfx(
                        stripId = "hell_shadow_bolt",
                        x = enemy.x + dir * 24f,
                        y = enemy.y - 36f,
                        scale = 1.20f,
                        facingRight = dir > 0f,
                        durationSec = 2.1f,
                        friendly = false,
                        vx = ((playerX - enemy.x) / len) * spd,
                        vy = (((playerY - 24f) - (enemy.y - 36f)) / len) * spd,
                        damage = 36f * dmgMult,
                        hitRadius = 28f
                    )
                }
                0.10f
            }

            HellEnemyKind.DEMON_LORD -> {
                when (enemy.activeSkillIndex) {
                    0 -> {
                        // Inferno Cleave Wave!
                        damageHeroIfInRange(enemy.x + dir * 68f, enemy.y - 34f, 88f, 64f * dmgMult, playerX, playerY)
                        spawnVfx(
                            stripId = "levi_lava_geyser",
                            x = enemy.x + dir * 82f,
                            y = enemy.y - 26f,
                            scale = 1.45f,
                            facingRight = enemy.facingRight,
                            durationSec = 0.65f,
                            friendly = false,
                            vx = dir * 80f,
                            damage = 48f * dmgMult,
                            hitRadius = 48f
                        )
                        0.28f
                    }
                    1 -> {
                        // Abyssal Meteor Rain (2–3 meteor dengan shadow warning reticle!)
                        val count = if (enemy.phaseTwoTriggered) 3 else 2
                        for (m in 0 until count) {
                            val mx = (playerX + (m - (count - 1) * 0.5f) * 86f).coerceIn(arenaLeftX + 28f, arenaRightX - 28f)
                            val my = if (m == 0) playerY else floorY
                            spawnVfx(
                                stripId = "hell_meteor_shadow",
                                x = mx,
                                y = my - 2f,
                                scale = 1.35f,
                                facingRight = true,
                                durationSec = 0.62f + difficulty.telegraphBonusSec,
                                friendly = false,
                                spawnsOnExpireStripId = "hell_meteor_strike",
                                spawnsOnExpireDamage = 58f * dmgMult,
                                spawnsOnExpireRadius = 56f
                            )
                        }
                        0.22f
                    }
                    else -> {
                        // Hellfire Tornado menyapu lantai!
                        spawnVfx(
                            stripId = "hell_fire_tornado",
                            x = enemy.x + dir * 40f,
                            y = floorY - 34f,
                            scale = 1.50f,
                            facingRight = dir > 0f,
                            durationSec = 3.2f,
                            friendly = false,
                            vx = dir * 110f,
                            damage = 42f * dmgMult,
                            hitRadius = 42f
                        )
                        0.26f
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
    ): Int {
        var hitCount = 0
        for (i in enemies.indices) {
            val e = enemies[i]
            if (!e.isAlive) continue
            val ex = e.x
            val ey = e.y - e.kind.heightPx * 0.5f
            if (hypot(ex - cx, ey - cy) <= radius + e.kind.halfWidth) {
                hitCount++
                val isCrit = forceCrit || (nextUnitFloat() < activeForm.critChance)
                var dmg = baseDmg * (if (isCrit) activeForm.critMultiplier else 1f)
                if (e.armorShredRemainingSec > 0f) dmg *= 1.25f
                e.hp -= dmg
                e.hurtFlashSec = 0.18f
                if (applyBurn) {
                    e.burnRemainingSec = 4.0f
                    e.burnTickAccumSec = 0f
                }
                if (applyArmorShred) {
                    e.armorShredRemainingSec = 4.0f
                }
                if (stunSec > 0f) {
                    e.stunRemainingSec = maxOf(e.stunRemainingSec, if (e.kind == HellEnemyKind.DEMON_LORD) stunSec * 0.5f else stunSec)
                }
                if (e.kind != HellEnemyKind.DEMON_LORD) {
                    e.x = (e.x + knockbackDir * 16f).coerceIn(arenaLeftX + 16f, arenaRightX - 16f)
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
        return hitCount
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
        val py = playerY - 24f
        if (hypot(playerX - cx, py - cy) > radius + 16f) return false
        val mitigated = (rawDmg * (1f - activeForm.damageReduction)).coerceAtLeast(4f)
        heroHp = (heroHp - mitigated).coerceAtLeast(0f)
        heroHurtFlashSec = 0.22f
        heroInvulnSec = 0.42f
        if (heroSuperArmorSec <= 0f) {
            heroAnimClip = "hurt"
            heroActionLockSec = 0.18f
            heroAnimElapsedMs = 0L
        }
        spawnFloatingText("-${mitigated.roundToInt()}", playerX, playerY - 52f, 0xFFFF5260L)
        return true
    }

    private fun handleEnemyDeath(enemy: HellEnemyEntity): EnemyTickOut {
        enemy.hp = 0f
        enemy.aiState = HellEnemyAiState.DEAD
        enemy.animElapsedMs = 0L
        enemy.burnRemainingSec = 0f
        enemy.armorShredRemainingSec = 0f
        enemy.stunRemainingSec = 0f
        enemy.respawnRemainingSec = when (enemy.kind) {
            HellEnemyKind.SKELETON -> difficulty.skeletonRespawnSec
            HellEnemyKind.EVIL_WIZARD -> difficulty.wizardRespawnSec
            HellEnemyKind.DEMON_LORD -> difficulty.bossRespawnSec
        }
        val gold = goldRewardFor(enemy.kind, difficulty)
        spawnFloatingText("+$gold GOLD!", enemy.x, enemy.y - enemy.kind.heightPx - 12f, 0xFFFFD64AL, isCrit = true)
        spawnVfx(
            stripId = if (enemy.kind == HellEnemyKind.DEMON_LORD) "levi_fire_nova" else "hell_shadow_explosion",
            x = enemy.x,
            y = enemy.y - 24f,
            scale = if (enemy.kind == HellEnemyKind.DEMON_LORD) 1.85f else 1.05f,
            facingRight = true,
            durationSec = 0.58f,
            friendly = true
        )
        return EnemyTickOut(
            gold = gold,
            trauma = if (enemy.kind == HellEnemyKind.DEMON_LORD) 0.46f else 0.14f
        )
    }

    private fun respawnEnemy(enemy: HellEnemyEntity) {
        enemy.maxHp = enemy.kind.baseMaxHp * difficulty.enemyHpMult
        enemy.hp = enemy.maxHp
        enemy.x = enemy.homeX
        enemy.y = enemy.homeY
        enemy.aiState = HellEnemyAiState.PATROL
        enemy.phaseTwoTriggered = false
        enemy.animElapsedMs = 0L
        enemy.attackCooldownSec = 1.6f
        enemy.specialCooldownSec = 4.5f
        enemy.leapCooldownSec = 4.0f
        spawnVfx("hell_teleport_in", enemy.x, enemy.y - 28f, 1.35f, true, 0.48f, friendly = true)
        if (enemy.kind == HellEnemyKind.DEMON_LORD) {
            spawnFloatingText("DEMON LORD RESPAWNED!", enemy.x, enemy.y - 96f, 0xFFFF9244L, isCrit = true)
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
            if (!v.friendly && v.damage > 0f && !v.hasHit && v.elapsedSec >= v.delayBeforeHitSec) {
                if (damageHeroIfInRange(v.x, v.y, v.hitRadius, v.damage, playerX, playerY)) {
                    v.hasHit = true
                    trauma = maxOf(trauma, 0.22f)
                }
            }
            if (v.elapsedSec >= v.durationSec) {
                val nextStrip = v.spawnsOnExpireStripId
                val nextDmg = v.spawnsOnExpireDamage
                val nextRad = v.spawnsOnExpireRadius
                val nx = v.x
                val ny = v.y
                v.active = false
                if (nextStrip.isNotEmpty()) {
                    spawnVfx(
                        stripId = nextStrip,
                        x = nx,
                        y = ny - 28f,
                        scale = 1.45f,
                        facingRight = true,
                        durationSec = 0.65f,
                        friendly = false,
                        damage = nextDmg,
                        hitRadius = nextRad
                    )
                    trauma = maxOf(trauma, 0.26f)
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
            if (t.elapsedSec >= t.durationSec) {
                t.active = false
            }
        }
    }

    private fun triggerMorphBurst(x: Float, y: Float, toBattle: Boolean) {
        morphAnimRemainingSec = MORPH_ANIM_DURATION_SEC
        morphAnimTotalSec = MORPH_ANIM_DURATION_SEC
        morphBurstX = x
        morphBurstY = y
        val strip = if (toBattle && activeForm == HellHeroForm.HELL_KNIGHT) "levi_fire_nova" else "hell_shadow_explosion"
        spawnVfx(strip, x, y - 28f, 1.45f, true, 0.56f, friendly = true)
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

    private fun findPlatformNear(targetX: Float, targetY: Float): HellPlatformLedge? {
        var best: HellPlatformLedge? = null
        var bestScore = Float.MAX_VALUE
        for (i in platforms.indices) {
            val p = platforms[i]
            val score = abs(p.centerX - targetX) + abs(p.surfaceY - targetY) * 1.4f
            if (score < bestScore) {
                bestScore = score
                best = p
            }
        }
        return best
    }

    private fun findFarthestPlatformFrom(playerX: Float): HellPlatformLedge {
        var best = platforms[0]
        var bestDist = -1f
        for (i in platforms.indices) {
            val p = platforms[i]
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

    /** Membantu unit test atau simulasi memicu kematian hero secara deterministik. */
    internal fun applyDirectHeroDamageForTest(rawDamage: Float) {
        val mitigated = (rawDamage * (1f - activeForm.damageReduction)).coerceAtLeast(1f)
        heroHp = (heroHp - mitigated).coerceAtLeast(0f)
    }

    companion object {
        const val DEATH_TIMEOUT_SECONDS = 180f
        const val MORPH_SWAP_COOLDOWN_SEC = 6.0f
        const val MORPH_ANIM_DURATION_SEC = 0.58f
        const val SWITCH_BANNER_DURATION_SEC = 0.85f
        private const val MAX_VFX_SLOTS = 32
        private const val MAX_FLOATING_TEXTS = 24
    }
}
