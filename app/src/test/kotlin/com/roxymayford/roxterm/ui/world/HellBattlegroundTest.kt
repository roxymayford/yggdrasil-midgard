package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.ui.world.hell.HellBattlegroundController
import com.roxymayford.roxterm.ui.world.hell.HellDifficulty
import com.roxymayford.roxterm.ui.world.hell.HellEnemyAiState
import com.roxymayford.roxterm.ui.world.hell.HellEnemyKind
import com.roxymayford.roxterm.ui.world.hell.HellHeroForm
import com.roxymayford.roxterm.ui.world.hell.HellSection
import com.roxymayford.roxterm.ui.world.physics.PlayerBody
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import java.io.File
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit JUnit 5 untuk:
 * 1. Kelengkapan manifest & seluruh aset PVFX Foundry (Jörmungandr, Leviathan, & Hell Battleground) + 5 aktor Hell.
 * 2. Komposisi musuh (`4–6` Skeleton paling banyak, `1–3` Evil Wizard, tepat `1` Demon Lord Boss) & hadiah Gold `10–400`.
 * 3. Meta ganda (`HELL_KNIGHT` vs `NIGHTBORNE`), cooldown skill & swap form (`6.0s`), serta AI Boss melompat naik platform.
 * 4. Timeout kematian `180 detik` + pemulihan otomatis di dekat Pohon Yggdrasil saat keluar Battleground.
 */
class HellBattlegroundTest {

    private fun resolveProjectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return when {
            File(cwd, "app/src/main/assets/fx/pvfx").isDirectory -> cwd
            cwd.parentFile != null &&
                File(cwd.parentFile, "app/src/main/assets/fx/pvfx").isDirectory -> cwd.parentFile
            else -> cwd
        }
    }

    @Test
    fun `pvfx foundry pack and hell actors manifests exist with all png sheets`() {
        val root = resolveProjectRoot()
        val pvfxDir = File(root, "app/src/main/assets/fx/pvfx")
        val pvfxManifest = File(pvfxDir, "pvfx_pack.json")
        assertTrue(pvfxManifest.isFile, "pvfx_pack.json must exist")
        val pvfxJson = Json.parseToJsonElement(pvfxManifest.readText()).jsonObject
        val effects = pvfxJson["effects"]?.jsonObject ?: error("effects missing")
        assertEquals(42, effects.size, "Expected 42 PVFX strips (Jormungandr + Leviathan + Hell + Stringstar + Wizard3)")
        for ((id, elem) in effects) {
            val obj = elem.jsonObject
            val img = obj["image"]?.jsonPrimitive?.content.orEmpty()
            val frames = obj["frameCount"]?.jsonPrimitive?.int ?: 0
            assertTrue(File(pvfxDir, img).isFile, "Missing PVFX strip for $id: $img")
            assertTrue(frames >= 4, "PVFX strip $id should have >= 4 frames")
        }

        val actorsDir = File(root, "app/src/main/assets/hell/actors")
        val actorsManifest = File(actorsDir, "hell_actors.json")
        assertTrue(actorsManifest.isFile, "hell_actors.json must exist")
        val actorsJson = Json.parseToJsonElement(actorsManifest.readText()).jsonObject
        val actors = actorsJson["actors"]?.jsonObject ?: error("actors missing")
        assertEquals(9, actors.size, "Expected 9 actors in hell_actors.json")
        val requiredActors = listOf(
            "nightborne",
            "hell_knight",
            "skeleton",
            "fire_worm",
            "evil_wizard",
            "demon_lord",
            "undead_executioner",
            "reaper_wraith",
            "mimic"
        )
        for (req in requiredActors) {
            val obj = actors[req]?.jsonObject ?: error("Missing actor $req")
            val img = obj["image"]?.jsonPrimitive?.content.orEmpty()
            assertTrue(File(actorsDir, img).isFile, "Missing sheet PNG for $req: $img")
        }

        val propsDir = File(root, "app/src/main/assets/props/stringstar")
        val propsManifest = File(propsDir, "stringstar_props.json")
        assertTrue(propsManifest.isFile, "stringstar_props.json must exist")
        val propsJson = Json.parseToJsonElement(propsManifest.readText()).jsonObject
        val props = propsJson["props"]?.jsonObject ?: error("props missing")
        assertEquals(6, props.size, "Expected 6 Stringstar props in stringstar_props.json")
        val requiredProps = listOf(
            "tree_big",
            "tree_small",
            "hanging_stars",
            "moss_rock",
            "moss_bush",
            "flying_obelisk"
        )
        for (reqProp in requiredProps) {
            val obj = props[reqProp]?.jsonObject ?: error("Missing Stringstar prop $reqProp")
            val img = obj["image"]?.jsonPrimitive?.content.orEmpty()
            assertTrue(File(propsDir, img).isFile, "Missing Stringstar prop PNG for $reqProp: $img")
        }

        // Pastikan seluruh 11 SFX combat, magic, & boss Hell tersedia di res/raw/
        val rawDir = File(root, "app/src/main/res/raw")
        val requiredSfx = listOf(
            "sfx_hell_sword_slash.wav",
            "sfx_hell_shadow_slash.wav",
            "sfx_hell_crit_hit.wav",
            "sfx_hell_dash.wav",
            "sfx_hell_flame_skill.wav",
            "sfx_hell_void_skill.wav",
            "sfx_hell_ult_impact.wav",
            "sfx_hell_morph.wav",
            "sfx_hell_boss_slam.wav",
            "sfx_hell_hero_hurt.wav",
            "sfx_hell_magic_spell.wav"
        )
        assertEquals(11, requiredSfx.size)
        for (wav in requiredSfx) {
            assertTrue(File(rawDir, wav).isFile, "Missing Hell combat SFX: $wav")
        }
    }

    @Test
    fun `hero and boss scales are heroic and five hell sections isolate boss sanctums`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.ensureArenaInitialized(world, forceReset = true)

        assertTrue(HellHeroForm.HELL_KNIGHT.drawScale >= 1.4f, "Hell Knight must be heroic scale (not tiny)")
        assertTrue(HellHeroForm.NIGHTBORNE.drawScale >= 1.4f, "NightBorne must be heroic scale (not tiny)")
        assertTrue(HellHeroForm.HELL_KNIGHT.maxHp >= 1600f, "Hero Knight must have thick HP")
        assertTrue(HellHeroForm.NIGHTBORNE.maxHp >= 1600f, "Hero NightBorne must have thick HP")
        assertTrue(HellEnemyKind.SKELETON.baseMaxHp >= 600f, "Skeleton must have thick HP")
        assertTrue(HellEnemyKind.DEMON_LORD.baseMaxHp >= 4500f, "Demon Lord must have thick boss HP")
        assertTrue(HellEnemyKind.UNDEAD_EXECUTIONER.baseMaxHp >= 5000f, "Undead Executioner must have >= 5000 HP")
        assertTrue(HellEnemyKind.DEMON_LORD.drawScale >= 1.25f, "Demon Lord boss must tower over hero")
        assertTrue(HellEnemyKind.UNDEAD_EXECUTIONER.drawScale >= 1.6f, "Undead Executioner must tower as Last Boss")
        assertTrue(
            HellDifficulty.EASY.wizardSpawnChance < HellDifficulty.NORMAL.wizardSpawnChance &&
                HellDifficulty.NORMAL.wizardSpawnChance < HellDifficulty.HARD.wizardSpawnChance,
            "Wizard spawn chance should scale with difficulty"
        )

        // Demon Lord di Section 4 (tx 32..61), Undead Executioner di Section 5 (tx 1..31), Section 3 bebas mob!
        val boss = ctrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        val exec = ctrl.enemies.first { it.kind == HellEnemyKind.UNDEAD_EXECUTIONER }
        assertEquals(4, boss.sectionIndex, "Demon Lord must inhabit Section 4 Boss Sanctum")
        assertTrue(
            boss.homeX in world.hellLastBossRightX..world.hellBossSanctumRightX,
            "Demon Lord must spawn within tx 32..61"
        )
        assertEquals(5, exec.sectionIndex, "Undead Executioner must inhabit Section 5 Reaper's Citadel")
        assertTrue(exec.homeX < world.hellLastBossRightX, "Undead Executioner must spawn within tx 1..31")
        assertTrue(ctrl.enemies.none { it.sectionIndex == 3 }, "Section 3 Threshold must stay mob-free")

        // Saat pemain baru masuk pintu Sanctum tapi masih jauh (> 275 px), Boss menunggu tenang (tidak langsung nyerang)!
        val farDoorX = world.hellBossSanctumRightX - 24f
        assertTrue(ctrl.tryEnterBattleMode(farDoorX, world.spawnY, world))
        val farEvents = ctrl.step(0.05f, world, farDoorX, world.spawnY, 0f, 0f, true, false)
        assertEquals(HellSection.SEC_4_BOSS_SANCTUM, ctrl.currentSection)
        if (kotlin.math.abs(farDoorX - boss.x) > HellBattlegroundController.BOSS_ENGAGE_DIST_PX) {
            assertFalse(boss.bossAwakened, "Boss must wait until player closes within engagement distance")
            assertFalse(farEvents.audioCues.bossBgmActive)
        }

        // Begitu pemain mendekat dalam 275 px, Boss langsung bangun mengaum & BGM Boss menyala!
        val sec4Events = ctrl.step(0.05f, world, boss.x + 120f, world.spawnY, 0f, 0f, true, false)
        assertEquals(HellSection.SEC_4_BOSS_SANCTUM, ctrl.currentSection)
        assertTrue(boss.bossAwakened)
        assertTrue(sec4Events.audioCues.bossRoar)
        assertTrue(sec4Events.audioCues.bossBgmActive)
    }

    @Test
    fun `tactical boss punishes close melee greed on easy mode without relying on bloated hp`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.setDifficulty(HellDifficulty.EASY, world)
        ctrl.ensureArenaInitialized(world, forceReset = true)
        val boss = ctrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        assertTrue(ctrl.tryEnterBattleMode(boss.x + 70f, world.spawnY, world))

        var triggeredAntiGreedNova = false
        repeat(45) {
            ctrl.step(0.05f, world, boss.x + 70f, world.spawnY, 0f, 0f, true, false)
            if (boss.activeSkillIndex == 3) {
                triggeredAntiGreedNova = true
            }
        }
        assertTrue(triggeredAntiGreedNova, "Even on EASY, Demon Lord tactical AI must punish prolonged melee greed with Fire Nova Repel")
    }

    @Test
    fun `enemy roster counts and gold rewards stay strictly within user specification`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()

        for (diff in HellDifficulty.entries) {
            ctrl.setDifficulty(diff, world)
            ctrl.ensureArenaInitialized(world, forceReset = true)
            val skels = ctrl.enemies.filter { it.kind == HellEnemyKind.SKELETON }
            val fireWorms = ctrl.enemies.filter { it.kind == HellEnemyKind.FIRE_WORM }
            val mimics = ctrl.enemies.filter { it.kind == HellEnemyKind.MIMIC }
            val wizards = ctrl.enemies.filter { it.kind == HellEnemyKind.EVIL_WIZARD }
            val bosses = ctrl.enemies.filter { it.kind == HellEnemyKind.DEMON_LORD }
            val execs = ctrl.enemies.filter { it.kind == HellEnemyKind.UNDEAD_EXECUTIONER }

            assertTrue(skels.size > wizards.size, "Skeletons (${skels.size}) must outnumber Wizards (${wizards.size}) on $diff")
            assertEquals(diff.mimicCount, mimics.size, "Mimic count mismatch on $diff")
            val firstSec1Skel = skels.first { it.sectionIndex == 1 }
            assertEquals(world.hellGroundSurfaceYAt(firstSec1Skel.homeX), firstSec1Skel.homeY, 0.01f)
            assertTrue(
                firstSec1Skel.homeX > world.hellArcaneHallsRightX &&
                    world.zoneBounds.hellEndWorldX - firstSec1Skel.homeX < 280f,
                "First Skeleton must spawn in Section 1 near Earth border on hellGroundSurfaceYAt"
            )
            assertEquals(diff.fireWormCount, fireWorms.size, "Fire Worm count mismatch on $diff")
            assertEquals(1, fireWorms.first().sectionIndex, "First Fire Worm must spawn in Section 1 near Earth border")
            assertEquals(world.hellGroundSurfaceYAt(fireWorms.first().homeX), fireWorms.first().homeY, 0.01f)
            assertTrue(
                fireWorms.first().homeX > world.hellArcaneHallsRightX &&
                    world.zoneBounds.hellEndWorldX - fireWorms.first().homeX < 360f,
                "First Fire Worm must spawn near Earth border in Section 1"
            )
            assertTrue(
                fireWorms.drop(1).all { it.sectionIndex == 2 && abs(it.homeY - world.hellGroundSurfaceYAt(it.homeX)) < 0.01f },
                "Additional Fire Worms must spawn in Section 2 on hellGroundSurfaceYAt"
            )
            assertTrue(wizards.size in 1..3, "Wizards (${wizards.size}) must be 1..3 on $diff")
            val sec2Islands = world.hellBattlePlatforms.filter { it.sectionIndex == 2 && it.isFloatingIsland }
            assertTrue(
                wizards.all { wiz ->
                    wiz.sectionIndex == 2 && sec2Islands.any { island ->
                        wiz.homeX in island.leftX..island.rightX && abs(wiz.homeY - island.surfaceY) < 0.01f
                    }
                },
                "Evil Wizards must spawn atop Section 2 floating Sky-Islands"
            )
            assertEquals(1, bosses.size, "Boss count must always be exactly 1 on $diff")
            assertEquals(4, bosses.first().sectionIndex, "Demon Lord must spawn in Section 4")
            assertTrue(bosses.first().homeX in world.hellLastBossRightX..world.hellBossSanctumRightX)
            assertEquals(world.hellGroundSurfaceYAt(bosses.first().homeX), bosses.first().homeY, 0.01f)
            assertEquals(1, execs.size, "Last Boss Undead Executioner count must be 1 on $diff")
            assertEquals(5, execs.first().sectionIndex, "Undead Executioner must spawn in Section 5")
            assertTrue(execs.first().homeX < world.hellLastBossRightX)
            assertEquals(world.hellGroundSurfaceYAt(execs.first().homeX), execs.first().homeY, 0.01f)

            for (kind in HellEnemyKind.entries) {
                val gold = ctrl.goldRewardFor(kind, diff)
                assertTrue(gold in 10..400, "Gold reward for $kind on $diff ($gold) must be within 10..400")
            }
            assertTrue(
                ctrl.goldRewardFor(HellEnemyKind.FIRE_WORM, diff) in 10..400,
                "FIRE_WORM Gold reward on $diff must stay in 10..400"
            )
        }
    }

    @Test
    fun `ambient patrol initializes arena and moves hell mobs even outside battle mode`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()

        val initEvents = ctrl.step(
            dtSec = 0.05f,
            world = world,
            playerX = world.spawnX,
            playerY = world.spawnY,
            playerVx = 0f,
            playerVy = 0f,
            playerGrounded = true,
            isNearYggdrasil = false
        )
        assertFalse(ctrl.isBattleModeActive)
        assertFalse(initEvents.enteredBattleModeNow)
        assertTrue(ctrl.enemies.isNotEmpty(), "ensureArenaInitialized must populate enemies from Earth")
        assertEquals(16, ctrl.platforms.size)

        val patrollingMobs = ctrl.enemies.filter {
            it.kind != HellEnemyKind.DEMON_LORD &&
                it.kind != HellEnemyKind.UNDEAD_EXECUTIONER &&
                it.kind != HellEnemyKind.MIMIC &&
                it.isAlive
        }
        assertTrue(patrollingMobs.isNotEmpty())
        val initialPositions = patrollingMobs.associate { it.slotId to it.x }

        repeat(20) {
            ctrl.step(
                dtSec = 0.05f,
                world = world,
                playerX = world.spawnX,
                playerY = world.spawnY,
                playerVx = 0f,
                playerVy = 0f,
                playerGrounded = true,
                isNearYggdrasil = false
            )
        }
        assertTrue(
            patrollingMobs.all { mob ->
                mob.aiState == HellEnemyAiState.PATROL && abs(mob.x - (initialPositions[mob.slotId] ?: mob.x)) > 1f
            },
            "Non-boss mobs must run ambient patrol for Earth-side visibility even when !isBattleModeActive"
        )
        val boss = ctrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        val exec = ctrl.enemies.first { it.kind == HellEnemyKind.UNDEAD_EXECUTIONER }
        assertEquals(HellEnemyAiState.IDLE, boss.aiState)
        assertFalse(boss.bossAwakened)
        assertEquals(HellEnemyAiState.IDLE, exec.aiState)
        assertFalse(exec.bossAwakened)
    }

    @Test
    fun `dual hero meta forms and skill plus morph cooldowns work cleanly`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        val hellX = world.zoneBounds.hellEndWorldX - 180f
        val floorY = world.spawnY

        assertTrue(ctrl.tryEnterBattleMode(hellX, floorY, world))
        assertTrue(ctrl.isBattleModeActive)
        assertEquals(HellHeroForm.HELL_KNIGHT, ctrl.activeForm)
        assertEquals("LANCE", HellHeroForm.HELL_KNIGHT.skillName)
        assertEquals("SANCTUARY", HellHeroForm.HELL_KNIGHT.magicName)
        assertEquals("VOLLEY", HellHeroForm.NIGHTBORNE.skillName)
        assertEquals("HEX", HellHeroForm.NIGHTBORNE.magicName)
        assertTrue(HellHeroForm.HELL_KNIGHT.maxHp > HellHeroForm.NIGHTBORNE.maxHp)
        assertTrue(HellHeroForm.NIGHTBORNE.moveSpeedMult > HellHeroForm.HELL_KNIGHT.moveSpeedMult)
        assertTrue(HellHeroForm.NIGHTBORNE.critChance > HellHeroForm.HELL_KNIGHT.critChance)

        // Skill LANCE & Magic SANCTUARY milik HELL_KNIGHT memicu holy_vfx_01_beam & holy_vfx_02_pillar.
        val holyCtrl = HellBattlegroundController()
        assertTrue(holyCtrl.tryEnterBattleMode(hellX, floorY, world))
        val lanceFeedback = holyCtrl.triggerSkill(hellX, floorY, facingRight = true)
        assertTrue(lanceFeedback.triggered)
        assertTrue(holyCtrl.activeVfx.any { it.active && it.stripId == "holy_vfx_01_beam" })
        assertTrue(holyCtrl.activeVfx.any { it.active && it.stripId == "holy_vfx_01_impact" })
        val sanctuaryFeedback = holyCtrl.triggerMagicSpell(hellX, floorY, facingRight = true)
        assertTrue(sanctuaryFeedback.triggered)
        assertTrue(holyCtrl.heroShieldHp > 0f)
        assertTrue(holyCtrl.activeVfx.any { it.active && it.stripId == "holy_vfx_02_pillar" })

        // Swap form -> NIGHTBORNE memicu cooldown 6 detik dan menolak spam swap langsung!
        assertTrue(ctrl.requestSwapForm(hellX, floorY))
        assertEquals(HellHeroForm.NIGHTBORNE, ctrl.activeForm)
        assertTrue(ctrl.morphCdSec >= 5.9f)
        assertFalse(ctrl.requestSwapForm(hellX, floorY), "Swap form must respect 6.0s cooldown")

        // Dash NightBorne memberi Guaranteed Crit & cooldown 2.0s
        ctrl.triggerDash(hellX, floorY, facingRight = true)
        assertTrue(ctrl.heroGuaranteedCrit)
        assertTrue(ctrl.dashCdSec >= 1.9f)

        // Skill VOLLEY mengurangi 30 SP dan memicu cooldown 4.5s
        val spBefore = ctrl.heroSp
        ctrl.triggerSkill(hellX, floorY, facingRight = true)
        assertEquals(spBefore - 30f, ctrl.heroSp, 0.5f)
        assertTrue(ctrl.skillCdSec >= 4.4f)
    }

    @Test
    fun `hero death triggers 180s hell timeout and yggdrasil heals outside battleground`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        val hellX = world.zoneBounds.hellEndWorldX - 180f
        val floorY = world.spawnY

        assertTrue(ctrl.tryEnterBattleMode(hellX, floorY, world))
        ctrl.applyDirectHeroDamageForTest(10_000f)

        val deathEvents = ctrl.step(
            dtSec = 0.016f,
            world = world,
            playerX = hellX,
            playerY = floorY,
            playerVx = 0f,
            playerVy = 0f,
            playerGrounded = true,
            isNearYggdrasil = false
        )
        assertTrue(deathEvents.heroDiedNow, "Hero death must emit heroDiedNow")
        assertFalse(ctrl.isBattleModeActive, "Battle mode must auto-exit on hero death")
        assertEquals(180f, ctrl.deathTimeoutRemainingSec, 0.5f, "Death timeout must be 180 seconds")
        assertFalse(ctrl.tryEnterBattleMode(hellX, floorY, world), "Re-entry into Hell must be blocked during 180s timeout")

        // Hero bangun di Bumi dalam kondisi terluka (< maxHp), lalu berdiri dekat Pohon Yggdrasil untuk Heal!
        assertTrue(ctrl.heroHp < ctrl.activeForm.maxHp)
        var healedFull = false
        repeat(400) {
            val ev = ctrl.step(
                dtSec = 0.05f,
                world = world,
                playerX = world.yggdrasilX,
                playerY = world.yggdrasilY,
                playerVx = 0f,
                playerVy = 0f,
                playerGrounded = true,
                isNearYggdrasil = true
            )
            if (ev.yggdrasilHealedFullNow) healedFull = true
        }
        assertTrue(healedFull, "Standing near Yggdrasil outside Battleground must heal hero to 100%")
        assertEquals(ctrl.activeForm.maxHp, ctrl.heroHp, 0.5f)
        assertNotEquals(180f, ctrl.deathTimeoutRemainingSec, "Death timeout must count down over time")
    }

    @Test
    fun `demon lord boss leaps onto elevated platform when player camps above`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        val boss = run {
            ctrl.ensureArenaInitialized(world, forceReset = true)
            ctrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        }
        assertTrue(ctrl.tryEnterBattleMode(boss.x, boss.y, world))
        boss.leapCooldownSec = 0f
        val highPlat = ctrl.platforms.first { it.sectionIndex == 4 }
        boss.x = highPlat.centerX + 40f

        var sawJumpOrTelegraph = false
        repeat(60) {
            ctrl.step(
                dtSec = 0.05f,
                world = world,
                playerX = highPlat.centerX,
                playerY = highPlat.surfaceY,
                playerVx = 0f,
                playerVy = 0f,
                playerGrounded = true,
                isNearYggdrasil = false
            )
            if (boss.aiState == HellEnemyAiState.JUMPING) {
                sawJumpOrTelegraph = true
            }
        }
        assertTrue(sawJumpOrTelegraph, "Demon Lord boss must leap up onto elevated platforms to pursue camping players")
    }

    @Test
    fun `enemies walking off platform fall with gravity and never float in mid air`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.ensureArenaInitialized(world, forceReset = true)
        val skel = ctrl.enemies.first { it.kind == HellEnemyKind.SKELETON }
        assertTrue(ctrl.tryEnterBattleMode(skel.x, world.spawnY, world))

        // Paksa Skeleton berada di udara tanpa platform di bawahnya (simulasi terpental dari tepi platform)
        skel.y = world.spawnY - 128f
        skel.x = world.hellArcaneHallsRightX + 12f // celah kosong tanpa platform
        repeat(40) {
            ctrl.step(0.05f, world, skel.x, world.spawnY, 0f, 0f, true, false)
        }
        assertEquals(world.spawnY, skel.y, 1.5f, "Enemy off platform must fall smoothly to floor and never float")
    }

    @Test
    fun `enemies step smoothly onto row 19 hills and fall with gravity when walking off floating sky islands`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.ensureArenaInitialized(world, forceReset = true)

        // 1. Mob berjalan dari padang rumput row 20 (tx 116) menuju bukit berundak Starlit Meadow row 19 (tx 115)
        //    selama ambient patrol harus melangkah naik mulus ke 19 * 32f tanpa clipping.
        val sec1Skel = ctrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.sectionIndex == 1 }
        val row19Y = 19f * RealmLayout.TILE_SIZE
        val row20Y = 20f * RealmLayout.TILE_SIZE
        sec1Skel.homeX = 115.5f * RealmLayout.TILE_SIZE
        sec1Skel.x = 116f * RealmLayout.TILE_SIZE + 6f
        sec1Skel.y = row20Y
        sec1Skel.vy = 0f
        sec1Skel.patrolDir = -1f
        var steppedOntoHill = false
        repeat(20) {
            ctrl.step(0.05f, world, world.spawnX, world.spawnY, 0f, 0f, true, false)
            if (sec1Skel.x <= 116f * RealmLayout.TILE_SIZE - 2f &&
                abs(sec1Skel.y - row19Y) < 0.5f &&
                sec1Skel.vy == 0f
            ) {
                steppedOntoHill = true
            }
        }
        assertTrue(steppedOntoHill, "Enemy must smoothly step up onto row 19 Starlit Meadow hill")

        // 2. Mob berjalan keluar tepi Pulau Langit Section 2 (tx 92..96, row 15 => y = 480 px) ke celah tx 91
        //    harus jatuh dengan gravitasi nyata ke dasar row 20 (640 px) tanpa clipping atau melayang!
        val sec2Island = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && it.isFloatingIsland && abs(it.surfaceY - 15f * RealmLayout.TILE_SIZE) < 0.5f &&
                it.leftX >= 92f * RealmLayout.TILE_SIZE
        }
        val sec2Skel = ctrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.sectionIndex == 2 }
        sec2Skel.x = sec2Island.leftX + 10f
        sec2Skel.y = sec2Island.surfaceY
        sec2Skel.vy = 0f
        sec2Skel.isProvoked = true

        val playerBaitX = sec2Island.leftX - 48f
        val playerBaitY = row20Y - 40f
        assertTrue(ctrl.tryEnterBattleMode(playerBaitX, playerBaitY, world))

        var sawMidAirFall = false
        repeat(50) {
            ctrl.step(0.04f, world, playerBaitX, playerBaitY, 0f, 0f, false, false)
            if (sec2Skel.x < sec2Island.leftX &&
                sec2Skel.y > sec2Island.surfaceY + 4f &&
                sec2Skel.y < row20Y - 4f &&
                sec2Skel.vy > 0f
            ) {
                sawMidAirFall = true
            }
            assertTrue(sec2Skel.y <= row20Y + 0.5f, "Enemy must never clip below row 20 ground")
        }
        assertTrue(sawMidAirFall, "Enemy walking off row 15 floating Sky-Island must experience real gravity fall")
        assertEquals(row20Y, sec2Skel.y, 1.0f, "Enemy must land cleanly on row 20 ground after falling off Sky-Island")
    }

    @Test
    fun `hell knight holds sword during combat and sheathes after 5_5s idle`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        val safeBridgeX = world.hellThresholdRightX - 160f
        val safeBridgeY = 18f * 32f
        assertTrue(ctrl.tryEnterBattleMode(safeBridgeX, safeBridgeY, world))
        assertEquals(HellSection.SEC_3_THRESHOLD, ctrl.currentSection)
        assertEquals(HellHeroForm.HELL_KNIGHT, ctrl.activeForm)

        // Baru masuk / baru menyerang -> lari memakai sprite run normal, diam memegang pedang (idle_armed)!
        ctrl.step(0.05f, world, safeBridgeX, safeBridgeY, 80f, 0f, true, false)
        assertEquals("run", ctrl.heroAnimClip)
        ctrl.step(0.05f, world, safeBridgeX, safeBridgeY, 0f, 0f, true, false)
        assertEquals("idle_armed", ctrl.heroAnimClip)

        // Setelah diam ~6 detik (rentang 4-7 detik) tanpa menyerang -> sarungkan pedang balik ke idle biasa!
        repeat(125) {
            ctrl.step(0.05f, world, safeBridgeX, safeBridgeY, 0f, 0f, true, false)
        }
        assertEquals("idle", ctrl.heroAnimClip, "Knight should sheathe sword back to unarmed idle after 4-7s idle")
        ctrl.step(0.05f, world, safeBridgeX, safeBridgeY, 80f, 0f, true, false)
        assertEquals("run", ctrl.heroAnimClip, "Knight stays unarmed when running until next attack/skill")

        // Begitu menyerang lagi -> langsung cabut pedang!
        ctrl.triggerBasicAttack(safeBridgeX, safeBridgeY, facingRight = true)
        assertTrue(ctrl.knightWeaponArmedSec >= 5.0f)
    }

    @Test
    fun `solid body collision blocks walking through awake enemy while dash passes through cleanly`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.ensureArenaInitialized(world, forceReset = true)
        val skel = ctrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.sectionIndex == 1 }
        assertTrue(ctrl.tryEnterBattleMode(skel.x - 40f, skel.y, world))
        skel.isProvoked = true

        // 1. Berjalan biasa mencoba menembus langsung melewati posisi musuh -> tertahan di jarak >= halfWidth + 10f!
        val prevX = skel.x - (skel.kind.halfWidth + 24f)
        val walkBody = PlayerBody(posX = skel.x, posY = skel.y, vx = 152f, grounded = true)
        ctrl.resolvePlayerBodyCollision(walkBody, prevX)
        assertTrue(
            abs(walkBody.posX - skel.x) >= skel.kind.halfWidth + 10f - 0.01f,
            "Player walking normally must be blocked by awake enemy solid body"
        )
        assertEquals(0f, walkBody.vx, 0.01f)

        // 2. Saat Dash aktif (`heroDashTimeSec > 0f`) -> bebas menembus musuh tanpa tertahan!
        val dashFeedback = ctrl.triggerDash(prevX, skel.y, facingRight = true)
        assertTrue(dashFeedback.triggered)
        assertTrue(ctrl.heroDashTimeSec > 0f)
        val dashTargetX = skel.x
        val dashBody = PlayerBody(posX = dashTargetX, posY = skel.y, vx = ctrl.heroDashVelocityX, grounded = true)
        ctrl.resolvePlayerBodyCollision(dashBody, prevX)
        assertEquals(dashTargetX, dashBody.posX, 0.01f, "Dashing hero must pass cleanly through enemy body")
    }

    @Test
    fun `distinct knight lance sanctuary and nightborne blink volley hex kits work end to end`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.ensureArenaInitialized(world, forceReset = true)
        val target = ctrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.sectionIndex == 1 }
        target.facingRight = true
        val heroX = target.x - 64f
        val heroY = target.y
        assertTrue(ctrl.tryEnterBattleMode(heroX, heroY, world))

        // 1. Hell Knight: LANCE memicu piercing holy_vfx_01_beam; SANCTUARY memulihkan HP & memberi heroShieldHp > 0f.
        ctrl.applyDirectHeroDamageForTest(600f)
        val woundedHp = ctrl.heroHp
        val lanceRes = ctrl.triggerSkill(heroX, heroY, facingRight = true)
        assertTrue(lanceRes.triggered)
        assertTrue(ctrl.activeVfx.any { it.active && it.stripId == "holy_vfx_01_beam" && it.isPiercing })

        val sanctuaryRes = ctrl.triggerMagicSpell(heroX, heroY, facingRight = true)
        assertTrue(sanctuaryRes.triggered)
        assertTrue(ctrl.heroHp > woundedHp, "Knight SANCTUARY must heal wounded hero")
        assertTrue(ctrl.heroShieldHp > 0f, "Knight SANCTUARY must grant heroShieldHp > 0f")
        assertTrue(ctrl.activeVfx.any { it.active && it.stripId == "holy_vfx_02_pillar" })

        // 2. Swap ke NightBorne: DASH (Phantom Blink) menetapkan teleport ke belakang target, VOLLEY menembak 3 bolt, HEX debuff + +20 SP!
        assertTrue(ctrl.requestSwapForm(heroX, heroY))
        assertEquals(HellHeroForm.NIGHTBORNE, ctrl.activeForm)
        val dashRes = ctrl.triggerDash(heroX, heroY, facingRight = true)
        assertTrue(dashRes.triggered)
        val blinkX = ctrl.consumePendingHeroTeleportX()
        val blinkFacing = ctrl.consumePendingHeroBlinkFacing()
        assertTrue(blinkX != null && blinkX < target.x, "NightBorne Phantom Blink must teleport behind target facing right")
        assertEquals(true, blinkFacing)

        val volleyRes = ctrl.triggerSkill(heroX, heroY, facingRight = true)
        assertTrue(volleyRes.triggered)
        val volleyBolts = ctrl.activeVfx.count { it.active && it.stripId == "dark_vfx_01_bolt" }
        assertEquals(3, volleyBolts, "NightBorne VOLLEY must spawn 3 dark_vfx_01_bolt projectiles")

        // HEX harus mengunci target hidup terdekat, memberi slow + poison, & memulihkan +20 SP!
        val hexCastX = target.x - 16f
        val spBeforeHex = ctrl.heroSp
        val hexRes = ctrl.triggerMagicSpell(hexCastX, target.y, facingRight = true)
        assertTrue(hexRes.triggered)
        assertTrue(target.slowRemainingSec > 0f, "NightBorne HEX must apply slowRemainingSec > 0f")
        assertTrue(target.poisonRemainingSec > 0f, "NightBorne HEX must apply poisonRemainingSec > 0f")
        assertEquals(
            spBeforeHex - HellHeroForm.NIGHTBORNE.magicSpCost + 20f,
            ctrl.heroSp,
            1.0f,
            "NightBorne HEX must spend 25 SP and restore +20 SP on hit"
        )
    }

    @Test
    fun `undead executioner in section 5 awakens within 300px summons reaper wraiths and enables boss bgm`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.ensureArenaInitialized(world, forceReset = true)
        val exec = ctrl.enemies.first { it.kind == HellEnemyKind.UNDEAD_EXECUTIONER }
        assertEquals(5, exec.sectionIndex)
        assertTrue(exec.maxHp >= 5000f * HellDifficulty.EASY.bossHpMult)

        // Masuk Sec 5 masih jauh (> 300 px) -> Undead Executioner belum bangun dan bossBgmActive masih false
        val farSec5X = world.hellLastBossRightX - 24f
        assertTrue(ctrl.tryEnterBattleMode(farSec5X, world.spawnY, world))
        val farEv = ctrl.step(0.05f, world, farSec5X, world.spawnY, 0f, 0f, true, false)
        assertEquals(HellSection.SEC_5_REAPER_CITADEL, ctrl.currentSection)
        if (abs(farSec5X - exec.x) > HellBattlegroundController.LAST_BOSS_ENGAGE_DIST_PX) {
            assertFalse(exec.bossAwakened)
            assertFalse(farEv.audioCues.bossBgmActive)
        }

        // Mendekat <= 300 px -> langsung bangun + bossBgmActive menyala!
        val closeEv = ctrl.step(0.05f, world, exec.x + 140f, exec.y, 0f, 0f, true, false)
        assertTrue(exec.bossAwakened)
        assertTrue(closeEv.audioCues.bossBgmActive)
        assertEquals("UNDEAD EXECUTIONER", ctrl.buildHudSnapshot().activeBossName)

        // Pastikan ia memanggil Reaper Wraith (`isSummonedMinion == true`)!
        exec.specialCooldownSec = 0f
        repeat(45) {
            ctrl.step(0.05f, world, exec.x + 140f, exec.y, 0f, 0f, true, false)
        }
        val aliveWraiths = ctrl.enemies.filter {
            it.kind == HellEnemyKind.REAPER_WRAITH && it.isAlive && it.isSummonedMinion
        }
        assertTrue(aliveWraiths.isNotEmpty(), "Undead Executioner must summon live Reaper Wraith minions")
    }

    @Test
    fun `mimic starts as disguised chest and opens to transform when approached within 96px`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.ensureArenaInitialized(world, forceReset = true)
        val mimic = ctrl.enemies.first { it.kind == HellEnemyKind.MIMIC && it.sectionIndex == 1 }
        assertTrue(mimic.isDisguisedChest, "Mimic must start disguised as chest")
        assertEquals(HellEnemyAiState.IDLE, mimic.aiState)

        // Jauh dari Mimic (> 96 px) -> tetap menyamar IDLE
        assertTrue(ctrl.tryEnterBattleMode(mimic.x + 150f, mimic.y, world))
        ctrl.step(0.05f, world, mimic.x + 150f, mimic.y, 0f, 0f, true, false)
        assertTrue(mimic.isDisguisedChest, "Mimic must stay disguised when player is > 96 px away")

        // Mendekat < 96 px -> langsung OPENING lalu TRANSFORM menjadi petarung CHASE!
        ctrl.step(0.05f, world, mimic.x + 70f, mimic.y, 0f, 0f, true, false)
        assertFalse(mimic.isDisguisedChest, "Mimic must reveal itself when player approaches < 96 px")
        assertEquals(HellEnemyAiState.OPENING, mimic.aiState)

        var sawTransform = false
        var sawChase = false
        repeat(35) {
            ctrl.step(0.05f, world, mimic.x + 70f, mimic.y, 0f, 0f, true, false)
            if (mimic.aiState == HellEnemyAiState.TRANSFORM) sawTransform = true
            if (mimic.aiState == HellEnemyAiState.CHASE) sawChase = true
        }
        assertTrue(sawTransform, "Mimic must transition through TRANSFORM state")
        assertTrue(sawChase, "Mimic must enter CHASE combat state after transforming")
    }
}
