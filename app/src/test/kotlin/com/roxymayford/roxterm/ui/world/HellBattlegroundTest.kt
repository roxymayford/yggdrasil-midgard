package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.ui.world.hell.HellBattlegroundController
import com.roxymayford.roxterm.ui.world.hell.HellDifficulty
import com.roxymayford.roxterm.ui.world.hell.HellEnemyAiState
import com.roxymayford.roxterm.ui.world.hell.HellEnemyKind
import com.roxymayford.roxterm.ui.world.hell.HellEnemyEntity
import com.roxymayford.roxterm.ui.world.hell.HellHeroForm
import com.roxymayford.roxterm.ui.world.hell.HellSection
import com.roxymayford.roxterm.ui.world.physics.PlayerBody
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.TileType
import java.io.File
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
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
        assertEquals(51, effects.size, "Expected 51 PVFX strips (including wall & frost strips)")
        val requiredStatusStrips = listOf(
            "status_buff_aura",
            "status_overdrive_surge",
            "status_monster_enrage",
            "status_debuff_poison",
            "status_debuff_curse",
            "status_debuff_burn_break",
            "wall_slide_sparks",
            "wall_jump_kick",
            "frost_ice_wall"
        )
        for (statusId in requiredStatusStrips) {
            assertTrue(effects.containsKey(statusId), "Missing status PVFX strip: $statusId")
        }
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
        assertEquals(17, actors.size, "Expected 17 actors in hell_actors.json")
        val requiredActors = listOf(
            "nightborne",
            "hell_knight",
            "skeleton",
            "fire_worm",
            "evil_wizard",
            "demon_lord",
            "undead_executioner",
            "reaper_wraith",
            "mimic",
            "frost_guardian",
            "necromancer",
            "minotaur",
            "gorgon",
            "kitsune",
            "goblin",
            "mushroom",
            "flying_eye"
        )
        for (req in requiredActors) {
            val obj = actors[req]?.jsonObject ?: error("Missing actor $req")
            val img = obj["image"]?.jsonPrimitive?.content.orEmpty()
            assertTrue(File(actorsDir, img).isFile, "Missing sheet PNG for $req: $img")
        }
        val knightAnims = actors["hell_knight"]?.jsonObject?.get("animations")?.jsonObject
            ?: error("hell_knight animations missing")
        for (wallClip in listOf("wall_hang", "wall_slide", "wall_climb")) {
            assertTrue(knightAnims.containsKey(wallClip), "hell_knight missing animation: $wallClip")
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

        // Pastikan seluruh 14 SFX combat, magic, status, & boss Hell tersedia di res/raw/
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
            "sfx_hell_magic_spell.wav",
            "sfx_hell_buff.wav",
            "sfx_hell_debuff.wav",
            "sfx_hell_energy_surge.wav"
        )
        assertEquals(14, requiredSfx.size)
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
        assertEquals(160f, HellHeroForm.HELL_KNIGHT.maxSp)
        assertEquals(150f, HellHeroForm.NIGHTBORNE.maxSp)
        for (form in HellHeroForm.entries) {
            assertEquals(36f, form.skillSpCost)
            assertEquals(32f, form.magicSpCost)
            assertEquals(95f, form.ultSpCost)
        }
        assertEquals(38 * 32f, world.hellLastBossRightX)
        assertEquals(74 * 32f, world.hellBossSanctumRightX)
        assertEquals(88 * 32f, world.hellThresholdRightX)
        assertEquals(122 * 32f, world.hellArcaneHallsRightX)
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

        // Demon Lord di Section 4 (tx 38..73), Undead Executioner di Section 5 (tx 1..37), Section 3 bebas mob!
        val boss = ctrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        val exec = ctrl.enemies.first { it.kind == HellEnemyKind.UNDEAD_EXECUTIONER }
        assertEquals(4, boss.sectionIndex, "Demon Lord must inhabit Section 4 Boss Sanctum")
        assertTrue(
            boss.homeX in world.hellLastBossRightX..world.hellBossSanctumRightX,
            "Demon Lord must spawn within Section 4 bounds"
        )
        assertEquals(5, exec.sectionIndex, "Undead Executioner must inhabit Section 5 Reaper's Citadel")
        assertTrue(exec.homeX < world.hellLastBossRightX, "Undead Executioner must spawn within Section 5 bounds")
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
            assertEquals(4, sec2Islands.size, "Section 2 Floating Canopy must have 4 Sky-Islands")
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
        assertEquals(23, ctrl.platforms.size)

        val patrollingMobs = ctrl.enemies.filter {
            it.kind != HellEnemyKind.DEMON_LORD &&
                it.kind != HellEnemyKind.UNDEAD_EXECUTIONER &&
                it.kind != HellEnemyKind.FROST_GUARDIAN &&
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
        val frost = ctrl.enemies.first { it.kind == HellEnemyKind.FROST_GUARDIAN }
        assertEquals(HellEnemyAiState.IDLE, boss.aiState)
        assertFalse(boss.bossAwakened)
        assertEquals(HellEnemyAiState.IDLE, exec.aiState)
        assertFalse(exec.bossAwakened)
        assertEquals(HellEnemyAiState.IDLE, frost.aiState)
        assertFalse(frost.bossAwakened)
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

        // Skill VOLLEY mengurangi 36 SP dan memicu cooldown 4.5s
        val spBefore = ctrl.heroSp
        ctrl.triggerSkill(hellX, floorY, facingRight = true)
        assertEquals(spBefore - HellHeroForm.NIGHTBORNE.skillSpCost, ctrl.heroSp, 0.5f)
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

        // 1. Mob berjalan dari padang rumput row 20 (tx 140) menuju bukit berundak Starlit Meadow row 19 (tx 128..139)
        //    selama ambient patrol harus melangkah naik mulus ke 19 * 32f tanpa clipping.
        val sec1Skel = ctrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.sectionIndex == 1 }
        val row19Y = 19f * RealmLayout.TILE_SIZE
        val row20Y = 20f * RealmLayout.TILE_SIZE
        sec1Skel.homeX = 139.5f * RealmLayout.TILE_SIZE
        sec1Skel.x = 140f * RealmLayout.TILE_SIZE + 6f
        sec1Skel.y = row20Y
        sec1Skel.vy = 0f
        sec1Skel.patrolDir = -1f
        var steppedOntoHill = false
        repeat(20) {
            ctrl.step(0.05f, world, world.spawnX, world.spawnY, 0f, 0f, true, false)
            if (sec1Skel.x <= 140f * RealmLayout.TILE_SIZE - 2f &&
                abs(sec1Skel.y - row19Y) < 0.5f &&
                sec1Skel.vy == 0f
            ) {
                steppedOntoHill = true
            }
        }
        assertTrue(steppedOntoHill, "Enemy must smoothly step up onto row 19 Starlit Meadow hill")

        // 2. Mob berjalan keluar tepi Pulau Langit High Starlight Spire Section 2 (tx 100..105, row 12) ke celah tx 98..99
        //    harus jatuh dengan gravitasi nyata ke dasar row 20 (640 px) tanpa clipping atau melayang!
        val sec2Island = world.hellBattlePlatforms.first {
            it.sectionIndex == 2 && it.isFloatingIsland && abs(it.surfaceY - 12f * RealmLayout.TILE_SIZE) < 0.5f
        }
        val sec2Skel = ctrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.sectionIndex == 2 }
        sec2Skel.x = sec2Island.leftX + 10f
        sec2Skel.y = sec2Island.surfaceY
        sec2Skel.vy = 0f
        sec2Skel.isProvoked = true

        val playerBaitX = sec2Island.leftX - 40f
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

        // 2. Swap ke NightBorne dan verifikasi DASH (Phantom Blink), VOLLEY (3 bolt), & HEX (debuff + +8 SP)
        assertTrue(ctrl.requestSwapForm(heroX, heroY))
        assertEquals(HellHeroForm.NIGHTBORNE, ctrl.activeForm)

        val shadowCtrl = HellBattlegroundController()
        shadowCtrl.selectForm(HellHeroForm.NIGHTBORNE)
        shadowCtrl.ensureArenaInitialized(world, forceReset = true)
        val shadowTarget = shadowCtrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.sectionIndex == 1 }
        shadowTarget.facingRight = true
        val shadowHeroX = shadowTarget.x - 64f
        val shadowHeroY = shadowTarget.y
        assertTrue(shadowCtrl.tryEnterBattleMode(shadowHeroX, shadowHeroY, world))

        val dashRes = shadowCtrl.triggerDash(shadowHeroX, shadowHeroY, facingRight = true)
        assertTrue(dashRes.triggered)
        val blinkX = shadowCtrl.consumePendingHeroTeleportX()
        val blinkFacing = shadowCtrl.consumePendingHeroBlinkFacing()
        assertTrue(
            blinkX != null && blinkX < shadowTarget.x,
            "NightBorne Phantom Blink must teleport behind target facing right"
        )
        assertEquals(true, blinkFacing)

        val volleyRes = shadowCtrl.triggerSkill(shadowHeroX, shadowHeroY, facingRight = true)
        assertTrue(volleyRes.triggered)
        val volleyBolts = shadowCtrl.activeVfx.count { it.active && it.stripId == "dark_vfx_01_bolt" }
        assertEquals(3, volleyBolts, "NightBorne VOLLEY must spawn 3 dark_vfx_01_bolt projectiles")

        // HEX harus mengunci target hidup terdekat, memberi slow + poison, & memulihkan +8 SP!
        val hexCastX = shadowTarget.x - 16f
        val spBeforeHex = shadowCtrl.heroSp
        val hexRes = shadowCtrl.triggerMagicSpell(hexCastX, shadowTarget.y, facingRight = true)
        assertTrue(hexRes.triggered)
        assertTrue(shadowTarget.slowRemainingSec > 0f, "NightBorne HEX must apply slowRemainingSec > 0f")
        assertTrue(shadowTarget.poisonRemainingSec > 0f, "NightBorne HEX must apply poisonRemainingSec > 0f")
        assertEquals(
            spBeforeHex - HellHeroForm.NIGHTBORNE.magicSpCost + 8f,
            shadowCtrl.heroSp,
            1.0f,
            "NightBorne HEX must spend 32 SP and restore +8 SP on hit"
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

    @Test
    fun `empty range coerceIn crash regression passes across every hellBattlePlatform including narrow wings`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.ensureArenaInitialized(world, forceReset = true)
        assertEquals(23, world.hellBattlePlatforms.size)

        val worm = ctrl.enemies.first { it.kind == HellEnemyKind.FIRE_WORM }
        val wizard = ctrl.enemies.first { it.kind == HellEnemyKind.EVIL_WIZARD }

        fun sectionBoundsFor(secIdx: Int): Pair<Float, Float> = when (secIdx) {
            7 -> 34f * RealmLayout.TILE_SIZE to 69f * RealmLayout.TILE_SIZE
            6 -> 70f * RealmLayout.TILE_SIZE to 129f * RealmLayout.TILE_SIZE
            5 -> RealmLayout.TILE_SIZE * 1.5f to world.hellLastBossRightX - 16f
            4 -> world.hellLastBossRightX + 16f to world.hellBossSanctumRightX - 16f
            3 -> world.hellBossSanctumRightX + 16f to world.hellThresholdRightX - 16f
            2 -> world.hellThresholdRightX + 12f to world.hellArcaneHallsRightX - 12f
            else -> world.hellArcaneHallsRightX + 16f to (world.lavaStartTileX - 1) * RealmLayout.TILE_SIZE.toFloat() - 32f
        }

        for (plat in world.hellBattlePlatforms) {
            val (secMin, secMax) = sectionBoundsFor(plat.sectionIndex)
            val platMid = (plat.leftX + plat.rightX) * 0.5f

            for (mob in listOf(worm, wizard)) {
                mob.hp = mob.maxHp
                mob.stunRemainingSec = 0f
                mob.knockbackTimeSec = 0f
                mob.x = platMid
                mob.y = plat.surfaceY
                mob.homeX = platMid
                mob.homeY = plat.surfaceY
                mob.vy = 0f

                // 1. PATROL (dari Bumi, di luar battle mode)
                mob.aiState = HellEnemyAiState.PATROL
                mob.isProvoked = false
                repeat(4) {
                    ctrl.step(0.03f, world, world.spawnX, world.spawnY, 0f, 0f, true, false)
                    assertTrue(mob.x.isFinite() && mob.y.isFinite())
                }

                // 2. CHASE pada jarak dekat (<75f), sedang (~95f), dan jauh (>250f) di dalam seksi platform
                assertTrue(ctrl.tryEnterBattleMode(platMid, plat.surfaceY, world))
                val farCandidate = if (platMid + 260f <= secMax) platMid + 260f else (platMid - 260f).coerceAtLeast(secMin)
                val probeXs = floatArrayOf(
                    (platMid + 24f).coerceIn(secMin, secMax),
                    (platMid + 95f).coerceIn(secMin, secMax),
                    farCandidate
                )
                for (px in probeXs) {
                    mob.hp = mob.maxHp
                    mob.x = platMid
                    mob.y = plat.surfaceY
                    mob.isProvoked = true
                    mob.aiState = HellEnemyAiState.CHASE
                    mob.leapCooldownSec = 0f
                    mob.attackCooldownSec = 5f
                    repeat(5) {
                        ctrl.step(0.03f, world, px, plat.surfaceY, 0f, 0f, true, false)
                        assertTrue(mob.x.isFinite() && mob.y.isFinite())
                        assertTrue(mob.x in 0f..world.zoneBounds.hellEndWorldX)
                        if (plat.sectionIndex == mob.sectionIndex) {
                            assertTrue(mob.x in minOf(mob.minZoneX, plat.leftX)..maxOf(mob.maxZoneX, plat.rightX))
                        }
                    }
                }

                // 3. BLINK recovery di atas platform sempit
                mob.hp = mob.maxHp
                mob.aiState = HellEnemyAiState.BLINK
                mob.stateTimerSec = 0.01f
                mob.leapTargetX = platMid
                mob.leapTargetY = plat.surfaceY
                ctrl.step(0.03f, world, platMid + 48f, plat.surfaceY, 0f, 0f, true, false)
                assertTrue(mob.x.isFinite() && mob.y.isFinite())
                ctrl.exitBattleMode(world.spawnX, world.spawnY)
            }
        }
    }

    @Test
    fun `hero and enemy knockback physics launch body cleanly while knight guard and boss resist`() {
        val world = RealmLayout.build()

        // 1. Hero tanpa shield/super-armor terkena Demon Lord cleave -> terpental & memicu applyHeroKnockbackToBody
        val unshieldedCtrl = HellBattlegroundController()
        unshieldedCtrl.selectForm(HellHeroForm.NIGHTBORNE)
        unshieldedCtrl.ensureArenaInitialized(world, forceReset = true)
        val boss = unshieldedCtrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        val heroX = boss.x - 64f
        val heroY = boss.y
        assertTrue(unshieldedCtrl.tryEnterBattleMode(heroX, heroY, world))
        boss.bossAwakened = true
        boss.facingRight = false
        boss.aiState = HellEnemyAiState.ATTACK
        boss.activeSkillIndex = 0
        boss.hasDealtAttackHit = false
        boss.stateTimerSec = 0.44f
        // Turunkan invuln awal pasca-masuk battle mode di zona aman Sec 3 sebelum boss memukul
        repeat(15) {
            unshieldedCtrl.step(0.05f, world, world.hellThresholdRightX - 160f, 18f * 32f, 0f, 0f, true, false)
        }
        boss.bossAwakened = true
        boss.facingRight = false
        boss.aiState = HellEnemyAiState.ATTACK
        boss.activeSkillIndex = 0
        boss.hasDealtAttackHit = false
        boss.stateTimerSec = 0.44f
        unshieldedCtrl.step(0.03f, world, heroX, heroY, 0f, 0f, true, false)

        assertTrue(unshieldedCtrl.heroKnockbackTimeSec > 0f, "Heavy boss hit must knock unshielded hero back")
        assertTrue(unshieldedCtrl.heroKnockbackVx < -200f, "Hero must be knocked left away from boss")
        val body = PlayerBody(posX = heroX, posY = heroY, grounded = true)
        unshieldedCtrl.applyHeroKnockbackToBody(body, 1f / 60f)
        assertTrue(body.posX < heroX, "applyHeroKnockbackToBody must push body.posX backward")
        assertTrue(body.vy < 0f, "Unshielded knockback must launch hero slightly upward (vy < 0)")
        assertFalse(body.grounded, "Airborne knockback must set grounded = false")

        // 2. Knight dengan Shield/Super-Armor SANCTUARY menahan 85% knockback
        val guardCtrl = HellBattlegroundController()
        guardCtrl.selectForm(HellHeroForm.HELL_KNIGHT)
        guardCtrl.ensureArenaInitialized(world, forceReset = true)
        val guardBoss = guardCtrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        val gHeroX = guardBoss.x - 64f
        val gHeroY = guardBoss.y
        assertTrue(guardCtrl.tryEnterBattleMode(gHeroX, gHeroY, world))
        repeat(15) {
            guardCtrl.step(0.05f, world, world.hellThresholdRightX - 160f, 18f * 32f, 0f, 0f, true, false)
        }
        assertTrue(guardCtrl.triggerMagicSpell(gHeroX, gHeroY, facingRight = true).triggered)
        assertTrue(guardCtrl.heroShieldHp > 0f && guardCtrl.heroSuperArmorSec > 0f)
        guardBoss.bossAwakened = true
        guardBoss.facingRight = false
        guardBoss.aiState = HellEnemyAiState.ATTACK
        guardBoss.activeSkillIndex = 0
        guardBoss.hasDealtAttackHit = false
        guardBoss.stateTimerSec = 0.44f
        guardCtrl.step(0.03f, world, gHeroX, gHeroY, 0f, 0f, true, false)
        assertTrue(abs(guardCtrl.heroKnockbackVx) < 75f, "Knight Guard must resist 85% of knockback force")
        val guardBody = PlayerBody(posX = gHeroX, posY = gHeroY, grounded = true)
        guardCtrl.applyHeroKnockbackToBody(guardBody, 1f / 60f)
        assertEquals(0f, guardBody.vy, 0.01f, "Guarded knockback must not pop hero into the air")

        // 3. Charged Attack / Shield Bash mendorong mob biasa jauh, sedangkan Boss menahan 65%
        val atkCtrl = HellBattlegroundController()
        atkCtrl.selectForm(HellHeroForm.HELL_KNIGHT)
        atkCtrl.ensureArenaInitialized(world, forceReset = true)
        val skel = atkCtrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.sectionIndex == 1 }
        skel.x = (skel.minZoneX + skel.maxZoneX) * 0.5f
        skel.y = world.hellGroundSurfaceYAt(skel.x)
        val skelBeforeX = skel.x
        assertTrue(atkCtrl.tryEnterBattleMode(skel.x - 42f, skel.y, world))
        val bashRes = atkCtrl.triggerDash(skel.x - 42f, skel.y, facingRight = true)
        assertTrue(bashRes.triggered)
        assertTrue(skel.knockbackTimeSec > 0f, "Shield Bash must knock Skeleton back")
        assertTrue(skel.knockbackVx > 250f, "Skeleton knockback velocity must be full force")
        assertTrue(skel.vy < 0f, "Shield Bash must launch Skeleton upward")
        repeat(4) { atkCtrl.step(0.05f, world, skelBeforeX - 42f, skel.y, 0f, 0f, true, false) }
        assertTrue(skel.x > skelBeforeX, "Knocked back Skeleton must move backward")

        val atkBoss = atkCtrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        atkBoss.hp = atkBoss.maxHp
        atkCtrl.setAttackHeld(true, atkBoss.x - 60f, atkBoss.y, facingRight = true)
        repeat(12) {
            atkCtrl.step(0.05f, world, world.hellThresholdRightX - 160f, 18f * 32f, 0f, 0f, true, false)
        }
        val chargedBossRes = atkCtrl.setAttackHeld(false, atkBoss.x - 60f, atkBoss.y, facingRight = true)
        assertTrue(chargedBossRes.wasChargedAttack)
        assertTrue(atkBoss.knockbackTimeSec in 0.01f..0.16f, "Boss knockback duration must be capped at 0.16s")
        assertTrue(atkBoss.knockbackVx in 100f..170f, "Boss must resist 65% of 460f knockback (${atkBoss.knockbackVx})")
    }

    @Test
    fun `hold to charge attack distinguishes quick tap from holy breaker and eclipse pierce`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.ensureArenaInitialized(world, forceReset = true)
        val skel = ctrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.sectionIndex == 1 }
        skel.maxHp = 5000f
        skel.hp = 5000f
        val heroX = skel.x - 56f
        val heroY = skel.y
        assertTrue(ctrl.tryEnterBattleMode(heroX, heroY, world))

        // 1. Tahan singkat (< 0.45s) -> Basic Attack normal
        ctrl.setAttackHeld(true, heroX, heroY, facingRight = true)
        repeat(4) {
            ctrl.step(0.05f, world, heroX, heroY, 0f, 0f, true, false)
        }
        assertTrue(ctrl.isChargingAttack)
        assertTrue(ctrl.heroChargeSec < HellBattlegroundController.CHARGE_THRESHOLD_SEC)
        val quickTap = ctrl.setAttackHeld(false, heroX, heroY, facingRight = true)
        assertTrue(quickTap.triggered)
        assertFalse(quickTap.wasChargedAttack, "Holding < 0.45s must fire normal basic attack")

        // 2. Tahan >= 0.45s sebagai HELL_KNIGHT -> HOLY BREAKER (Armor Break + Stun + Knockback + Hit-Stop)
        repeat(10) { ctrl.step(0.05f, world, heroX, heroY, 0f, 0f, true, false) }
        ctrl.setAttackHeld(true, heroX, heroY, facingRight = true)
        repeat(11) {
            ctrl.step(0.05f, world, heroX, heroY, 0f, 0f, true, false)
        }
        assertTrue(ctrl.heroChargeSec >= HellBattlegroundController.CHARGE_THRESHOLD_SEC)
        val holyBreaker = ctrl.setAttackHeld(false, heroX, heroY, facingRight = true)
        assertTrue(holyBreaker.triggered)
        assertTrue(holyBreaker.wasChargedAttack, "Holding >= 0.45s must trigger HOLY BREAKER")
        assertTrue(ctrl.isHitStopActive, "HOLY BREAKER must trigger hit-stop")
        assertTrue(skel.armorShredRemainingSec > 0f, "HOLY BREAKER must apply Armor Break")
        assertTrue(skel.stunRemainingSec > 0f, "HOLY BREAKER must stun target")
        assertTrue(skel.knockbackTimeSec > 0f, "HOLY BREAKER must knock target back")

        // 3. Tahan >= 0.45s sebagai NIGHTBORNE -> ECLIPSE PIERCE (lunge + guaranteed crit + poison + knockback)
        repeat(4) { ctrl.step(0.05f, world, heroX, heroY, 0f, 0f, true, false) }
        assertTrue(ctrl.requestSwapForm(heroX, heroY))
        assertEquals(HellHeroForm.NIGHTBORNE, ctrl.activeForm)
        skel.knockbackTimeSec = 0f
        skel.poisonRemainingSec = 0f
        ctrl.setAttackHeld(true, skel.x - 56f, skel.y, facingRight = true)
        repeat(11) {
            ctrl.step(0.05f, world, skel.x - 56f, skel.y, 0f, 0f, true, false)
        }
        val eclipsePierce = ctrl.setAttackHeld(false, skel.x - 56f, skel.y, facingRight = true)
        assertTrue(eclipsePierce.triggered)
        assertTrue(eclipsePierce.wasChargedAttack, "Holding >= 0.45s as NightBorne must trigger ECLIPSE PIERCE")
        assertTrue(eclipsePierce.landedCrit, "ECLIPSE PIERCE must deal guaranteed crit")
        val lungeX = ctrl.consumePendingHeroTeleportX()
        assertNotNull(lungeX, "ECLIPSE PIERCE must schedule forward lunge")
        assertTrue((lungeX ?: 0f) > skel.x - 56f)
        assertTrue(skel.poisonRemainingSec > 0f, "ECLIPSE PIERCE must apply Poison")
        assertTrue(skel.knockbackTimeSec > 0f, "ECLIPSE PIERCE must apply Knockback")
    }

    @Test
    fun `hit stop rpg combo counter and perfect dodge scale combat rewards cleanly`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.selectForm(HellHeroForm.NIGHTBORNE)
        ctrl.ensureArenaInitialized(world, forceReset = true)
        val boss = ctrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        val heroX = boss.x - 42f
        val heroY = boss.y
        assertTrue(ctrl.tryEnterBattleMode(heroX, heroY, world))

        // 1. Combo counter naik setiap pukulan dan hit-stop aktif saat crit
        boss.attackCooldownSec = 10f
        boss.specialCooldownSec = 10f
        boss.leapCooldownSec = 10f
        assertEquals(0, ctrl.rpgComboCount)
        assertEquals(0, ctrl.rpgComboBonusPercent)
        // Gunakan Dash di Twilight Bridge agar hanya mengisi heroGuaranteedCrit tanpa menjatuhkan decoy di atas Boss
        ctrl.triggerDash(world.hellThresholdRightX - 160f, 18f * 32f, facingRight = true)
        ctrl.consumePendingHeroTeleportX()
        ctrl.consumePendingHeroBlinkFacing()
        val critHit = ctrl.triggerBasicAttack(boss.x - 40f, boss.y, facingRight = true)
        assertTrue(critHit.triggered && critHit.landedCrit)
        assertTrue(ctrl.isHitStopActive, "Landing crit must activate hit-stop freeze")
        assertEquals(1, ctrl.rpgComboCount)
        assertEquals(2, ctrl.rpgComboBonusPercent)

        repeat(10) { ctrl.step(0.05f, world, world.hellThresholdRightX - 160f, 18f * 32f, 0f, 0f, true, false) }
        ctrl.triggerBasicAttack(boss.x - 40f, boss.y, facingRight = true)
        repeat(10) { ctrl.step(0.05f, world, world.hellThresholdRightX - 160f, 18f * 32f, 0f, 0f, true, false) }
        ctrl.triggerBasicAttack(boss.x - 40f, boss.y, facingRight = true)
        assertEquals(3, ctrl.rpgComboCount)
        assertEquals(6, ctrl.rpgComboBonusPercent)

        // 2. Perfect Dodge saat musuh berada di state TELEGRAPH/ATTACK dalam radius 120f
        repeat(50) { ctrl.step(0.05f, world, world.hellThresholdRightX - 160f, 18f * 32f, 0f, 0f, true, false) }
        assertTrue(ctrl.triggerSkill(boss.x - 40f, boss.y, facingRight = true).triggered) // kurangi SP agar +16 SP terlihat
        val spBeforeDodge = ctrl.heroSp
        boss.aiState = HellEnemyAiState.ATTACK
        boss.stateTimerSec = 0.5f
        val dodgeRes = ctrl.triggerDash(boss.x - 60f, boss.y, facingRight = false)
        assertTrue(dodgeRes.triggered)
        assertTrue(dodgeRes.wasPerfectDodge, "Dashing near active enemy attack must trigger Perfect Dodge")
        assertTrue(ctrl.heroGuaranteedCrit, "Perfect Dodge must grant Guaranteed Crit")
        assertTrue(ctrl.heroBuffHasteSec > 0f, "Perfect Dodge must grant Haste buff")
        assertEquals(spBeforeDodge + 16f, ctrl.heroSp, 0.5f, "Perfect Dodge must restore +16 SP")
    }

    @Test
    fun `passive battle sp regen is nerfed to 1_8 per sec and halved under curse debuff`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.selectForm(HellHeroForm.HELL_KNIGHT)
        val safeBridgeX = world.hellThresholdRightX - 160f
        val safeBridgeY = 18f * 32f
        assertTrue(ctrl.tryEnterBattleMode(safeBridgeX, safeBridgeY, world))

        assertTrue(ctrl.triggerSkill(safeBridgeX, safeBridgeY, facingRight = true).triggered)
        val spAfterSkill = ctrl.heroSp
        repeat(20) {
            ctrl.step(0.05f, world, safeBridgeX, safeBridgeY, 0f, 0f, true, false)
        }
        val normalGain = ctrl.heroSp - spAfterSkill
        assertTrue(normalGain in 1.5f..2.2f, "1.0s passive battle SP regen must be ~1.8f (<= 2.2f), got $normalGain")

        // Terapkan CURSE dari hit Reaper Wraith di Section 5 -> regen pasif terpotong separuh (<= 1.1f/s)
        val wraith = ctrl.enemies.first { it.kind == HellEnemyKind.REAPER_WRAITH }
        val sec5X = wraith.homeX
        val sec5Y = world.hellGroundSurfaceYAt(sec5X)
        wraith.hp = wraith.maxHp
        wraith.x = sec5X
        wraith.y = sec5Y
        wraith.aiState = HellEnemyAiState.ATTACK
        wraith.hasDealtAttackHit = false
        wraith.stateTimerSec = 0.25f
        repeat(15) { ctrl.step(0.05f, world, safeBridgeX, safeBridgeY, 0f, 0f, true, false) } // clear invuln
        wraith.aiState = HellEnemyAiState.ATTACK
        wraith.hasDealtAttackHit = false
        wraith.stateTimerSec = 0.25f
        ctrl.step(0.05f, world, sec5X, sec5Y, 0f, 0f, true, false)
        assertTrue(ctrl.heroDebuffCurseSec > 0f, "Reaper Wraith attack must inflict CURSE debuff")

        // Pindah ke Sec 3 aman supaya tidak terkena hit lagi selama 1 detik pengukuran SP
        val spCurseStart = ctrl.heroSp
        repeat(20) {
            ctrl.step(0.05f, world, safeBridgeX, safeBridgeY, 0f, 0f, true, false)
        }
        val cursedGain = ctrl.heroSp - spCurseStart
        assertTrue(cursedGain in 0.7f..1.1f, "Cursed 1.0s passive SP regen must be halved (<= 1.1f), got $cursedGain")
    }

    @Test
    fun `kill charged soul energy triggers overdrive cleansing debuffs healing hero and boosting damage`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.selectForm(HellHeroForm.HELL_KNIGHT)
        ctrl.ensureArenaInitialized(world, forceReset = true)
        val boss = ctrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        val sec1Skel = ctrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.sectionIndex == 1 }
        assertTrue(ctrl.tryEnterBattleMode(sec1Skel.x, sec1Skel.y, world))

        // Bunuh cukup banyak mob via Burn DoT inside step() agar Soul Energy mencapai 100f dan emit energySurge!
        val targetsToKill = ctrl.enemies.filter {
            it.isAlive &&
                !it.isDisguisedChest &&
                it.kind != HellEnemyKind.DEMON_LORD &&
                it.kind != HellEnemyKind.UNDEAD_EXECUTIONER &&
                it.kind != HellEnemyKind.FROST_GUARDIAN
        }
        var sawEnergySurgeCue = false
        for (mob in targetsToKill) {
            mob.hp = 10f
            mob.burnRemainingSec = 2.0f
            mob.burnTickAccumSec = 0.74f
            val ev = ctrl.step(0.05f, world, mob.x, mob.y, 0f, 0f, true, false)
            if (ev.audioCues.energySurge) sawEnergySurgeCue = true
            if (ctrl.isEnergyFull) break
        }
        // Tambahkan kill boss jika masih belum 100
        if (!ctrl.isEnergyFull) {
            boss.hp = 10f
            boss.burnRemainingSec = 2.0f
            boss.burnTickAccumSec = 0.74f
            val ev = ctrl.step(0.05f, world, boss.x, boss.y, 0f, 0f, true, false)
            if (ev.audioCues.energySurge) sawEnergySurgeCue = true
        }
        assertTrue(ctrl.isEnergyFull, "Defeating enemies must fill heroEnergy to 100f (got ${ctrl.heroEnergy})")
        assertEquals(100f, ctrl.heroEnergy, 0.01f)
        assertTrue(sawEnergySurgeCue, "Reaching 100% Soul Energy must emit audioCues.energySurge")

        // Beri luka, kurangi SP, dan timpakan debuff CURSE ke Hero
        ctrl.applyDirectHeroDamageForTest(800f)
        assertTrue(ctrl.triggerSkill(boss.x, boss.y, facingRight = true).triggered)
        val wraith = ctrl.enemies.first { it.kind == HellEnemyKind.REAPER_WRAITH }
        wraith.hp = wraith.maxHp
        wraith.x = boss.x
        wraith.y = boss.y
        repeat(15) { ctrl.step(0.05f, world, world.hellThresholdRightX - 160f, 18f * 32f, 0f, 0f, true, false) }
        wraith.aiState = HellEnemyAiState.ATTACK
        wraith.hasDealtAttackHit = false
        wraith.stateTimerSec = 0.25f
        ctrl.step(0.05f, world, boss.x, boss.y, 0f, 0f, true, false)
        assertTrue(ctrl.heroDebuffCurseSec > 0f)

        val hpBeforeOverdrive = ctrl.heroHp
        val spBeforeOverdrive = ctrl.heroSp
        val exec = ctrl.enemies.first { it.kind == HellEnemyKind.UNDEAD_EXECUTIONER }
        exec.hp = exec.maxHp
        val overdriveRes = ctrl.triggerEnergyOverdrive(exec.x - 40f, exec.y, facingRight = true)
        assertTrue(overdriveRes.triggered, "triggerEnergyOverdrive must activate when heroEnergy == 100")
        assertTrue(ctrl.heroOverdriveSec > 0f)
        assertEquals(0f, ctrl.heroDebuffBurnSec)
        assertEquals(0f, ctrl.heroDebuffPoisonSec)
        assertEquals(0f, ctrl.heroDebuffCurseSec)
        assertEquals(0f, ctrl.heroDebuffSlowSec)
        assertTrue(ctrl.heroHp > hpBeforeOverdrive, "SOUL OVERDRIVE must heal +15% HP")
        assertTrue(ctrl.heroSp > spBeforeOverdrive, "SOUL OVERDRIVE must restore +35 SP")
        assertTrue(ctrl.activeVfx.any { it.active && it.stripId == "status_overdrive_surge" })

        // Bandingkan damage serangan dasar guaranteed crit sebagai NightBorne saat Overdrive vs tanpa Overdrive
        val safeBridgeX = world.hellThresholdRightX - 160f
        val safeBridgeY = 18f * 32f
        val baseCtrl = HellBattlegroundController()
        baseCtrl.selectForm(HellHeroForm.NIGHTBORNE)
        baseCtrl.ensureArenaInitialized(world, forceReset = true)
        val baseExec = baseCtrl.enemies.first { it.kind == HellEnemyKind.UNDEAD_EXECUTIONER }
        baseCtrl.tryEnterBattleMode(safeBridgeX, safeBridgeY, world)
        assertTrue(baseCtrl.triggerDash(safeBridgeX, safeBridgeY, facingRight = true).triggered) // sets heroGuaranteedCrit
        val beforeBaseHp = baseExec.hp
        baseCtrl.triggerBasicAttack(baseExec.x - 40f, baseExec.y, facingRight = true)
        val baseDmg = beforeBaseHp - baseExec.hp

        // Tukar ke NightBorne atau gunakan guaranteed crit saat Overdrive (+30% ATK)
        repeat(130) { ctrl.step(0.05f, world, safeBridgeX, safeBridgeY, 0f, 0f, true, false) }
        ctrl.requestSwapForm(safeBridgeX, safeBridgeY)
        assertTrue(ctrl.heroOverdriveSec > 0f)
        assertTrue(ctrl.triggerDash(safeBridgeX, safeBridgeY, facingRight = true).triggered) // sets heroGuaranteedCrit
        exec.hp = exec.maxHp
        val beforeOdHp = exec.hp
        ctrl.triggerBasicAttack(exec.x - 40f, exec.y, facingRight = true)
        val odDmg = beforeOdHp - exec.hp
        assertTrue(odDmg > baseDmg * 1.15f, "SOUL OVERDRIVE must boost attack damage (od=$odDmg vs base=$baseDmg)")
    }

    @Test
    fun `hero and monster buffs and debuffs apply slow enrage fortify and armor break shatter`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.selectForm(HellHeroForm.NIGHTBORNE)
        ctrl.ensureArenaInitialized(world, forceReset = true)

        // 1. Monster menimpakan BURN/POISON/CURSE/SLOW -> debuffApplied = true & SLOW menurunkan heroMoveSpeedMultiplier
        val boss = ctrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        val heroX = boss.x - 56f
        val heroY = boss.y
        assertTrue(ctrl.tryEnterBattleMode(heroX, heroY, world))
        repeat(15) { ctrl.step(0.05f, world, heroX, heroY, 0f, 0f, true, false) }

        val normalSpeedMult = ctrl.heroMoveSpeedMultiplier
        boss.bossAwakened = true
        boss.facingRight = false
        boss.aiState = HellEnemyAiState.ATTACK
        boss.activeSkillIndex = 0
        boss.hasDealtAttackHit = false
        boss.stateTimerSec = 0.44f
        val debuffEv = ctrl.step(0.03f, world, heroX, heroY, 0f, 0f, true, false)
        assertTrue(debuffEv.audioCues.debuffApplied, "Boss burn+slow hit must emit audioCues.debuffApplied")
        assertTrue(ctrl.heroDebuffBurnSec > 0f, "Demon Lord cleave must inflict BURN")
        assertTrue(ctrl.heroDebuffSlowSec > 0f, "Demon Lord cleave must inflict SLOW")
        assertTrue(
            ctrl.heroMoveSpeedMultiplier < normalSpeedMult,
            "SLOW debuff must drop heroMoveSpeedMultiplier (${ctrl.heroMoveSpeedMultiplier} < $normalSpeedMult)"
        )

        // Mimic -> POISON, Reaper Wraith -> CURSE
        val mimic = ctrl.enemies.first { it.kind == HellEnemyKind.MIMIC && it.sectionIndex == 1 }
        mimic.isDisguisedChest = false
        mimic.isProvoked = true
        mimic.facingRight = true
        repeat(15) { ctrl.step(0.05f, world, world.hellThresholdRightX - 160f, 18f * 32f, 0f, 0f, true, false) }
        mimic.aiState = HellEnemyAiState.ATTACK
        mimic.activeSkillIndex = 0
        mimic.hasDealtAttackHit = false
        mimic.stateTimerSec = 0.44f
        val poisonEv = ctrl.step(0.03f, world, mimic.x + 24f, mimic.y, 0f, 0f, true, false)
        assertTrue(poisonEv.audioCues.debuffApplied)
        assertTrue(ctrl.heroDebuffPoisonSec > 0f, "Mimic attack must inflict POISON")

        val wraith = ctrl.enemies.first { it.kind == HellEnemyKind.REAPER_WRAITH }
        wraith.hp = wraith.maxHp
        wraith.x = mimic.x
        wraith.y = mimic.y
        repeat(15) { ctrl.step(0.05f, world, world.hellThresholdRightX - 160f, 18f * 32f, 0f, 0f, true, false) }
        wraith.aiState = HellEnemyAiState.ATTACK
        wraith.hasDealtAttackHit = false
        wraith.stateTimerSec = 0.25f
        val curseEv = ctrl.step(0.03f, world, wraith.x, wraith.y, 0f, 0f, true, false)
        assertTrue(curseEv.audioCues.debuffApplied)
        assertTrue(ctrl.heroDebuffCurseSec > 0f, "Reaper Wraith attack must inflict CURSE")

        // 2. Monster HP < 45% memicu ENRAGED (`buffEnrageSec > 0f`, `buffApplied = true`)
        val skel = ctrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.sectionIndex == 1 }
        skel.hp = skel.maxHp * 0.40f
        skel.enrageTriggered = false
        val enrageEv = ctrl.step(0.03f, world, skel.x - 40f, skel.y, 0f, 0f, true, false)
        assertTrue(skel.buffEnrageSec > 0f, "Low-HP monster (<45%) must trigger ENRAGED buff")
        assertTrue(enrageEv.audioCues.buffApplied, "Monster ENRAGED must emit audioCues.buffApplied")

        // 3. Evil Wizard FORTIFY aktif saat engaged, lalu hancur oleh ARMOR BREAK (`HOLY BREAKER` / `ECLIPSE PIERCE`)
        val wizard = ctrl.enemies.first { it.kind == HellEnemyKind.EVIL_WIZARD }
        wizard.hp = wizard.maxHp
        wizard.aiState = HellEnemyAiState.CHASE
        wizard.isProvoked = true
        wizard.fortifyCooldownSec = 0f
        wizard.buffFortifySec = 0f
        wizard.armorShredRemainingSec = 0f
        val sec2ProbeX = (wizard.x + 160f).coerceIn(world.hellThresholdRightX + 24f, world.hellArcaneHallsRightX - 24f)
        val fortifyEv = ctrl.step(0.03f, world, sec2ProbeX, wizard.y, 0f, 0f, true, false)
        assertTrue(wizard.buffFortifySec > 0f, "Engaged Evil Wizard must activate FORTIFY buff")
        assertTrue(fortifyEv.audioCues.buffApplied, "Monster FORTIFY must emit audioCues.buffApplied")

        // Tahan ATK >= 0.45s untuk ECLIPSE PIERCE (ARMOR BREAK) dan hancurkan FORTIFY Wizard!
        ctrl.setAttackHeld(true, wizard.x - 40f, wizard.y, facingRight = true)
        repeat(12) {
            ctrl.step(0.05f, world, world.hellThresholdRightX - 160f, 18f * 32f, 0f, 0f, true, false)
        }
        val breakRes = ctrl.setAttackHeld(false, wizard.x - 40f, wizard.y, facingRight = true)
        assertTrue(breakRes.wasChargedAttack)
        assertEquals(0f, wizard.buffFortifySec, 0.01f, "ARMOR BREAK must shatter monster FORTIFY")
        assertTrue(wizard.armorShredRemainingSec > 0f)
    }

    /** Hasil uji patroli ambient 60 tick: jumlah balik arah, total jarak tempuh, langkah maksimum, drift Y. */
    private class PatrolTrial(
        val flips: Int,
        val pathLengthPx: Float,
        val maxStepPx: Float,
        val maxYDriftPx: Float,
        val stillPatrolling: Boolean
    )

    private fun runAmbientPatrolTrial(
        ctrl: HellBattlegroundController,
        world: RealmWorld,
        mob: HellEnemyEntity,
        ticks: Int = 60
    ): PatrolTrial {
        val dt = 1f / 60f
        mob.hp = mob.maxHp
        mob.aiState = HellEnemyAiState.PATROL
        mob.isDisguisedChest = false
        mob.isProvoked = false
        mob.stunRemainingSec = 0f
        mob.knockbackTimeSec = 0f
        mob.vx = 0f
        mob.vy = 0f
        mob.facingRight = true
        mob.patrolDir = 1f
        val startY = mob.y

        var flips = 0
        var pathLength = 0f
        var maxStep = 0f
        var maxYDrift = 0f
        var lastFacing = mob.facingRight
        repeat(ticks) {
            val beforeX = mob.x
            ctrl.step(dt, world, world.spawnX, world.spawnY, 0f, 0f, true, false)
            val stepPx = abs(mob.x - beforeX)
            pathLength += stepPx
            if (stepPx > maxStep) maxStep = stepPx
            val drift = abs(mob.y - startY)
            if (drift > maxYDrift) maxYDrift = drift
            if (mob.facingRight != lastFacing) {
                flips += 1
                lastFacing = mob.facingRight
            }
        }
        return PatrolTrial(
            flips = flips,
            pathLengthPx = pathLength,
            maxStepPx = maxStep,
            maxYDriftPx = maxYDrift,
            stillPatrolling = mob.aiState == HellEnemyAiState.PATROL && mob.isAlive
        )
    }

    private fun assertSmoothPatrol(label: String, mob: HellEnemyEntity, trial: PatrolTrial) {
        val maxLegalStepPx = mob.kind.moveSpeed * 0.42f / 60f + 0.05f
        assertTrue(trial.flips <= 2, "$label: facingRight flips ${trial.flips}x dalam 60 tick (maks 2, bukan getar)")
        assertTrue(
            trial.maxStepPx <= maxLegalStepPx,
            "$label: langkah ${trial.maxStepPx}px melebihi $maxLegalStepPx px/tick"
        )
        assertTrue(trial.pathLengthPx >= 8f, "$label: mob harus bergerak mulus (jarak ${trial.pathLengthPx}px)")
        assertTrue(trial.maxYDriftPx <= 1.5f, "$label: posisi Y harus stabil (drift ${trial.maxYDriftPx}px)")
        assertTrue(trial.stillPatrolling, "$label: harus tetap PATROL & hidup")
    }

    @Test
    fun `zero mob patrol jitter for skeleton mimic and fire worm far from home on ground and narrow ledges`() {
        val world = RealmLayout.build()
        val map = world.tileMap
        val tile = RealmLayout.TILE_SIZE
        val kinds = listOf(HellEnemyKind.SKELETON, HellEnemyKind.MIMIC, HellEnemyKind.FIRE_WORM)

        for (kind in kinds) {
            val ctrl = HellBattlegroundController()
            ctrl.ensureArenaInitialized(world, forceReset = true)
            // Abaikan slot Skeleton minion panggilan Necromancer di Sky-Island (sectionIndex = 6, mulai DEAD).
            val mobs = ctrl.enemies.filter { it.kind == kind && it.sectionIndex < 6 && !it.isSummonedMinion }
            assertTrue(mobs.isNotEmpty(), "Roster harus memuat $kind")
            var trials = 0

            // A. Tanah datar: mob > 120 px dari homeX (home dipindah 130 px ke kanan) -> dulu bergetar tiap tick.
            for (mob in mobs) {
                var xi = mob.minZoneX + 64f
                var picked = Float.NaN
                while (xi <= mob.maxZoneX - 64f) {
                    val tx = (xi / tile).toInt()
                    val y0 = world.hellGroundSurfaceYAt(xi)
                    val rowY = (y0 / tile).toInt()
                    val flat = tx + 3 < world.lavaStartTileX && (-2..2).all { k ->
                        val cx = tx + k
                        world.hellGroundSurfaceYAt(cx * tile + 16f) == y0 &&
                            map.tileAt(cx, rowY) == TileType.OBSIDIAN_TOP &&
                            (14..19).none { r -> map.isOneWay(cx, r) }
                    }
                    if (flat) {
                        picked = xi
                        break
                    }
                    xi += 16f
                }
                if (picked.isNaN()) continue
                mob.x = picked
                mob.y = world.hellGroundSurfaceYAt(picked)
                mob.homeX = picked + 130f
                mob.homeY = mob.y
                val trial = runAmbientPatrolTrial(ctrl, world, mob)
                assertSmoothPatrol("$kind slot=${mob.slotId} tanah homeX+130", mob, trial)
                trials += 1
            }

            // B. Ledge sempit (<= 170 px) di seksi mob yang sama, dengan homeX 140 px dari tengah ledge.
            for (mob in mobs) {
                val ledges = ctrl.platforms.filter {
                    it.sectionIndex == mob.sectionIndex &&
                        it.rightX - it.leftX <= 170f &&
                        it.centerX in mob.minZoneX..mob.maxZoneX
                }
                for (ledge in ledges) {
                    mob.x = ledge.centerX
                    mob.y = ledge.surfaceY
                    mob.homeX = ledge.centerX + 140f
                    mob.homeY = ledge.surfaceY
                    val trial = runAmbientPatrolTrial(ctrl, world, mob)
                    assertSmoothPatrol(
                        "$kind slot=${mob.slotId} ledge sec${ledge.sectionIndex} y=${ledge.surfaceY}",
                        mob,
                        trial
                    )
                    trials += 1
                }
            }
            assertTrue(trials >= 1, "Uji patroli tanpa getar harus berjalan minimal sekali untuk $kind")
        }
    }

    @Test
    fun `boss difficulty multipliers and non skeleton mob damage buff stay tuned`() {
        assertEquals(62f, HellEnemyKind.SKELETON.baseContactDmg, "Skeleton damage tidak boleh berubah")
        assertTrue(HellEnemyKind.FIRE_WORM.baseContactDmg >= 100f)
        assertTrue(HellEnemyKind.MIMIC.baseContactDmg >= 120f)
        assertTrue(HellEnemyKind.EVIL_WIZARD.baseContactDmg >= 125f)
        assertTrue(HellEnemyKind.REAPER_WRAITH.baseContactDmg >= 85f)
        assertTrue(HellEnemyKind.DEMON_LORD.baseContactDmg >= 180f)
        assertTrue(HellEnemyKind.DEMON_LORD.baseMaxHp >= 5600f)
        assertTrue(HellEnemyKind.UNDEAD_EXECUTIONER.baseContactDmg >= 215f)
        assertTrue(HellEnemyKind.UNDEAD_EXECUTIONER.baseMaxHp >= 7400f)
        assertEquals(108f, HellEnemyKind.FIRE_WORM.baseContactDmg)
        assertEquals(124f, HellEnemyKind.MIMIC.baseContactDmg)
        assertEquals(132f, HellEnemyKind.EVIL_WIZARD.baseContactDmg)
        assertEquals(88f, HellEnemyKind.REAPER_WRAITH.baseContactDmg)
        assertEquals(185f, HellEnemyKind.DEMON_LORD.baseContactDmg)
        assertEquals(220f, HellEnemyKind.UNDEAD_EXECUTIONER.baseContactDmg)

        assertEquals(0.95f, HellDifficulty.EASY.bossHpMult)
        assertEquals(1.35f, HellDifficulty.NORMAL.bossHpMult)
        assertEquals(1.80f, HellDifficulty.HARD.bossHpMult)
        assertEquals(0.95f, HellDifficulty.EASY.enemyDmgMult)
        assertEquals(1.22f, HellDifficulty.NORMAL.enemyDmgMult)
        assertEquals(1.55f, HellDifficulty.HARD.enemyDmgMult)
        assertTrue(HellDifficulty.NORMAL.bossHpMult >= 1.30f)
        assertTrue(HellDifficulty.EASY.bossHpMult < HellDifficulty.NORMAL.bossHpMult)
        assertTrue(HellDifficulty.NORMAL.bossHpMult < HellDifficulty.HARD.bossHpMult)
        assertTrue(HellDifficulty.EASY.enemyDmgMult < HellDifficulty.NORMAL.enemyDmgMult)
        assertTrue(HellDifficulty.NORMAL.enemyDmgMult < HellDifficulty.HARD.enemyDmgMult)

        // HP boss yang benar-benar di-spawn mengikuti baseMaxHp x bossHpMult tiap kesulitan.
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        for (diff in HellDifficulty.entries) {
            ctrl.setDifficulty(diff, world)
            ctrl.ensureArenaInitialized(world, forceReset = true)
            val boss = ctrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
            val exec = ctrl.enemies.first { it.kind == HellEnemyKind.UNDEAD_EXECUTIONER }
            assertEquals(HellEnemyKind.DEMON_LORD.baseMaxHp * diff.bossHpMult, boss.maxHp, 0.5f)
            assertEquals(HellEnemyKind.UNDEAD_EXECUTIONER.baseMaxHp * diff.bossHpMult, exec.maxHp, 0.5f)
            assertTrue(boss.maxHp >= 5600f * 0.95f)
            assertTrue(exec.maxHp >= 7400f * 0.95f)
        }
    }

    @Test
    fun `boss respawn is 30 to 60 minutes and mob respawn is 2 to 10 minutes across difficulties`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        val bossKinds = setOf(
            HellEnemyKind.DEMON_LORD,
            HellEnemyKind.UNDEAD_EXECUTIONER,
            HellEnemyKind.FROST_GUARDIAN
        )
        val expectedBossSec = mapOf(
            HellDifficulty.EASY to 1800f,
            HellDifficulty.NORMAL to 2700f,
            HellDifficulty.HARD to 3600f
        )
        val expectedSkelSec = mapOf(
            HellDifficulty.EASY to 120f,
            HellDifficulty.NORMAL to 180f,
            HellDifficulty.HARD to 240f
        )
        for (diff in HellDifficulty.entries) {
            ctrl.setDifficulty(diff, world)
            for (kind in HellEnemyKind.entries) {
                val dur = ctrl.respawnDurationFor(kind)
                if (kind in bossKinds) {
                    assertEquals(expectedBossSec[diff], dur, "Boss respawn mismatch for $kind on $diff")
                    assertTrue(dur in 1800f..3600f)
                } else if (kind == HellEnemyKind.REAPER_WRAITH) {
                    assertTrue(dur >= 99_000f)
                } else {
                    assertTrue(dur in 120f..600f, "Mob respawn for $kind on $diff ($dur) must be 120..600s")
                }
            }
            assertEquals(expectedSkelSec[diff], ctrl.respawnDurationFor(HellEnemyKind.SKELETON))
        }
    }

    @Test
    fun `sky island roster places necromancer first hovering flying eye and frost guardian phase 3 boss`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.ensureArenaInitialized(world, forceReset = true)
        val tile = RealmLayout.TILE_SIZE.toFloat()

        val sec6Alive = ctrl.enemies.filter { it.sectionIndex == 6 && it.isAlive }
        assertEquals(HellEnemyKind.NECROMANCER, sec6Alive.first().kind, "Necromancer must spawn first on Deck A")
        val necro = sec6Alive.first()
        assertEquals(121f * tile + 16f, necro.homeX, 0.01f)
        assertTrue(sec6Alive.all { it.slotId == necro.slotId || it.homeX < necro.homeX })
        val sec6Kinds = sec6Alive.map { it.kind }.toSet()
        for (expected in listOf(
            HellEnemyKind.NECROMANCER,
            HellEnemyKind.GOBLIN,
            HellEnemyKind.MUSHROOM,
            HellEnemyKind.MINOTAUR,
            HellEnemyKind.GORGON,
            HellEnemyKind.KITSUNE,
            HellEnemyKind.FLYING_EYE
        )) {
            assertTrue(expected in sec6Kinds, "Missing Sky-Island mob $expected in section 6")
        }

        val eye = ctrl.enemies.first { it.kind == HellEnemyKind.FLYING_EYE }
        val eyeStartHomeY = eye.homeY
        assertTrue(eyeStartHomeY < RealmLayout.SKY_ISLAND_ROW * tile - 32f)
        repeat(20) {
            ctrl.step(0.05f, world, world.spawnX, world.spawnY, 0f, 0f, true, false)
            assertTrue(abs(eye.y - eyeStartHomeY) <= 15f, "Flying Eye must hover without falling (y=${eye.y})")
        }

        val frost = ctrl.enemies.first { it.kind == HellEnemyKind.FROST_GUARDIAN }
        assertEquals(7, frost.sectionIndex)
        assertTrue(ctrl.tryEnterBattleMode(frost.x + 120f, frost.y, world))
        val awakeEv = ctrl.step(0.05f, world, frost.x + 120f, frost.y, 0f, 0f, true, false)
        assertEquals(HellSection.SEC_7_FROST_CITADEL, ctrl.currentSection)
        assertTrue(frost.bossAwakened)
        assertTrue(awakeEv.audioCues.bossBgmActive)

        frost.hp = frost.maxHp * 0.58f
        ctrl.step(0.05f, world, frost.x + 120f, frost.y, 0f, 0f, true, false)
        assertTrue(frost.phaseTwoTriggered)
        assertTrue(ctrl.buildHudSnapshot().activeBossPhaseTwo)
        assertFalse(ctrl.buildHudSnapshot().activeBossPhaseThree)

        frost.hp = frost.maxHp * 0.28f
        ctrl.step(0.05f, world, frost.x + 120f, frost.y, 0f, 0f, true, false)
        assertTrue(frost.phaseThreeTriggered)
        assertTrue(ctrl.buildHudSnapshot().activeBossPhaseThree)
        assertTrue(ctrl.activeVfx.any { it.active && it.stripId == "frost_ice_wall" })
    }

    @Test
    fun `knight wall climb triggers wall clips and pvfx while shadow shows blocked climb hint`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        val wallX = 129f * RealmLayout.TILE_SIZE + 10f
        val wallY = 12f * RealmLayout.TILE_SIZE
        assertTrue(ctrl.tryEnterBattleMode(wallX, wallY, world))

        repeat(6) {
            ctrl.step(
                dtSec = 0.05f,
                world = world,
                playerX = wallX,
                playerY = wallY,
                playerVx = 0f,
                playerVy = -132f,
                playerGrounded = false,
                isNearYggdrasil = false,
                playerWallClinging = true,
                playerWallClimbing = true,
                playerWallDir = -1
            )
        }
        assertEquals("wall_climb", ctrl.heroAnimClip)
        assertTrue(ctrl.activeVfx.any { it.active && it.stripId == "wall_slide_sparks" })

        ctrl.step(
            dtSec = 0.05f,
            world = world,
            playerX = wallX,
            playerY = wallY,
            playerVx = 0f,
            playerVy = 48f,
            playerGrounded = false,
            isNearYggdrasil = false,
            playerWallClinging = true,
            playerWallClimbing = false,
            playerWallDir = -1
        )
        assertEquals("wall_slide", ctrl.heroAnimClip)

        ctrl.step(
            dtSec = 0.05f,
            world = world,
            playerX = wallX,
            playerY = wallY,
            playerVx = 0f,
            playerVy = 0f,
            playerGrounded = false,
            isNearYggdrasil = false,
            playerWallClinging = true,
            playerWallClimbing = false,
            playerWallDir = -1,
            playerJustWallJumped = true
        )
        assertEquals("wall_hang", ctrl.heroAnimClip)
        assertTrue(ctrl.activeVfx.any { it.active && it.stripId == "wall_jump_kick" })

        // NightBorne mendorong dinding panjat memicu petunjuk ganti ke Knight.
        ctrl.selectForm(HellHeroForm.NIGHTBORNE)
        ctrl.step(
            dtSec = 0.05f,
            world = world,
            playerX = wallX,
            playerY = wallY,
            playerVx = 0f,
            playerVy = 0f,
            playerGrounded = false,
            isNearYggdrasil = false,
            playerBlockedClimbWall = true
        )
        assertTrue(ctrl.floatingTexts.any { it.active && it.text == "GANTI KE KNIGHT UNTUK MANJAT!" })
    }

    @Test
    fun `returning to earth heals wounded bosses and mobs gradually and resets phases above 75 percent`() {
        val world = RealmLayout.build()
        val ctrl = HellBattlegroundController()
        ctrl.ensureArenaInitialized(world, forceReset = true)
        val demonLord = ctrl.enemies.first { it.kind == HellEnemyKind.DEMON_LORD }
        val frost = ctrl.enemies.first { it.kind == HellEnemyKind.FROST_GUARDIAN }
        val skel = ctrl.enemies.first { it.kind == HellEnemyKind.SKELETON && it.isAlive }

        assertTrue(ctrl.tryEnterBattleMode(demonLord.x, demonLord.y, world))
        demonLord.hp = demonLord.maxHp * 0.20f
        demonLord.phaseTwoTriggered = true
        frost.hp = frost.maxHp * 0.20f
        frost.phaseTwoTriggered = true
        frost.phaseThreeTriggered = true
        skel.hp = skel.maxHp * 0.20f

        // Keluar ke Bumi selama 10 detik (200 tick @ 0.05s): pemulihan bertahap, TIDAK langsung penuh!
        repeat(200) {
            ctrl.step(0.05f, world, world.spawnX, world.spawnY, 0f, 0f, true, false)
        }
        assertFalse(ctrl.isBattleModeActive)
        for (entity in listOf(demonLord, frost, skel)) {
            val frac = entity.hp / entity.maxHp
            assertTrue(frac > 0.20f, "${entity.kind} must heal gradually on return to Earth, got $frac")
            assertTrue(frac < 0.95f, "${entity.kind} must NOT instant-full-heal after 10s, got $frac")
        }

        // Lanjutkan 65 detik di Bumi agar kedua boss melewati > 75% HP dan fase ter-reset.
        repeat(1300) {
            ctrl.step(0.05f, world, world.spawnX, world.spawnY, 0f, 0f, true, false)
        }
        assertTrue(demonLord.hp > 0.75f * demonLord.maxHp)
        assertTrue(frost.hp > 0.75f * frost.maxHp)
        assertFalse(demonLord.phaseTwoTriggered, "Demon Lord phaseTwoTriggered must reset above 75% HP")
        assertFalse(frost.phaseTwoTriggered, "Frost Guardian phaseTwoTriggered must reset above 75% HP")
        assertFalse(frost.phaseThreeTriggered, "Frost Guardian phaseThreeTriggered must reset above 75% HP")
    }
}
