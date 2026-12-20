package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.render.AtlasAnimation
import com.roxymayford.roxterm.ui.world.render.CharacterRenderer
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/**
 * Unit test JUnit 5 untuk parser atlas murni Kotlin [SpriteAtlasParser]:
 * memvalidasi skema karakter + 5 wearables terurut `zOrder`, autotile cardinal 4-bit tileset,
 * UI 9-slice + state tombol, FX, resolusi frame durasi variabel, serta penolakan input cacat.
 */
class SpriteAtlasTest {

    @Test
    fun `parses character atlas with 5 wearables sorted by zOrder and resolves animation frames`() {
        val raw = """
            {
              "schemaVersion": 1,
              "id": "devil",
              "image": "body_sheet.png",
              "compositeImage": "composite_sheet.png",
              "frameWidth": 48,
              "frameHeight": 48,
              "columns": 8,
              "anchor": { "x": 24, "y": 46 },
              "animations": {
                "idle": { "frames": [0, 1, 2, 3], "durationsMs": [240, 220, 240, 200], "fps": 4.5, "loop": true },
                "walk": { "frames": [4, 5, 6, 7, 8, 9], "durationsMs": [110, 110, 110, 110, 110, 110], "fps": 9.0, "loop": true },
                "jump_up": { "frames": [10, 11], "durationsMs": [90, 140], "fps": 8.7, "loop": false }
              },
              "wearables": [
                { "id": "sword_excalibur", "slot": "hand_right", "zOrder": 30, "sheet": "wearable_sword_excalibur_sheet.png" },
                { "id": "wing_feather_left", "slot": "back_wing_left", "zOrder": -20, "sheet": "wearable_wing_feather_left_sheet.png" },
                { "id": "crown", "slot": "headgear", "zOrder": 10, "sheet": "wearable_crown_sheet.png" },
                { "id": "wing_bat_right", "slot": "back_wing_right", "zOrder": -10, "sheet": "wearable_wing_bat_right_sheet.png" },
                { "id": "sword_flame", "slot": "hand_left", "zOrder": 20, "sheet": "wearable_sword_flame_sheet.png" }
              ]
            }
        """.trimIndent()

        val atlas = SpriteAtlasParser.parseCharacterAtlas(raw, expectedId = "devil")
        assertEquals("devil", atlas.id)
        assertEquals(48, atlas.frameWidth)
        assertEquals(48, atlas.frameHeight)
        assertEquals(24, atlas.anchor.x)
        assertEquals(46, atlas.anchor.y)
        assertEquals(5, atlas.wearables.size)
        assertEquals(
            listOf("wing_feather_left", "wing_bat_right", "crown", "sword_flame", "sword_excalibur"),
            atlas.wearables.map { it.id }
        )

        val idle = atlas.animations.getValue("idle")
        assertEquals(0, SpriteAtlasParser.resolveAnimationFrame(idle, 0L))
        assertEquals(1, SpriteAtlasParser.resolveAnimationFrame(idle, 250L))
        assertEquals(2, SpriteAtlasParser.resolveAnimationFrame(idle, 500L))
        assertEquals(0, SpriteAtlasParser.resolveAnimationFrame(idle, 900L))

        val jump = atlas.animations.getValue("jump_up")
        assertEquals(10, SpriteAtlasParser.resolveAnimationFrame(jump, 0L))
        assertEquals(11, SpriteAtlasParser.resolveAnimationFrame(jump, 100L))
        assertEquals(11, SpriteAtlasParser.resolveAnimationFrame(jump, 5_000L))
    }

    @Test
    fun `parses tileset atlas and resolves 16-variant cardinal autotile masks`() {
        val maskEntries = (0..15).joinToString(",") { m -> "\"$m\": ${10 + m}" }
        val raw = """
            {
              "schemaVersion": 1,
              "tileSize": 32,
              "columns": 8,
              "tilesSheet": "realm_tiles_sheet.png",
              "propsSheet": "props_sheet.png",
              "tiles": {
                "bedrock": { "index": 0, "collision": "SOLID", "alpha": false },
                "obsidian_top": { "index": 1, "collision": "SOLID", "alpha": false },
                "obsidian_brick": { "index": 2, "collision": "SOLID", "alpha": false },
                "lava": { "frames": [3, 4], "durationsMs": [220, 220], "loop": true, "collision": "DECOR_OR_HAZARD", "alpha": true },
                "platform_oneway": { "index": 5, "collision": "ONE_WAY", "alpha": true, "topSurfaceY": 0 },
                "bg_wall": { "index": 6, "collision": "NONE", "alpha": false }
              },
              "autotile": {
                "obsidian": {
                  "mode": "cardinal_4bit",
                  "bitWeights": { "N": 1, "E": 2, "S": 4, "W": 8 },
                  "maskToIndex": { $maskEntries }
                }
              },
              "props": {
                "door": { "frames": [0], "w": 32, "h": 48, "anchor": { "x": 16, "y": 48 }, "interactive": true },
                "torch": { "frames": [1, 2], "durationsMs": [140, 140], "w": 32, "h": 32, "anchor": { "x": 16, "y": 28 }, "light": true }
              }
            }
        """.trimIndent()

        val tileset = SpriteAtlasParser.parseTilesetAtlas(raw)
        assertEquals(32, tileset.tileSize)
        for (mask in 0..15) {
            assertEquals(10 + mask, tileset.resolveObsidianTileIndex(mask))
        }
        val door = tileset.props["door"]
        assertNotNull(door)
        assertEquals(32, door?.w)
        assertEquals(48, door?.h)
        assertTrue(door?.interactive == true)
    }

    @Test
    fun `parses ui 9-slice and fx json cleanly`() {
        val uiJson = """
            {
              "schemaVersion": 1,
              "image": "ui_sheet.png",
              "nineSlices": {
                "hud_bar": {
                  "frame": { "x": 0, "y": 0, "w": 24, "h": 24 },
                  "margins": { "left": 4, "top": 4, "right": 4, "bottom": 4 }
                }
              },
              "buttons": {
                "btn_jump": {
                  "normal": { "x": 0, "y": 48, "w": 36, "h": 20 },
                  "pressed": { "x": 36, "y": 48, "w": 36, "h": 20 }
                }
              }
            }
        """.trimIndent()
        val ui = SpriteAtlasParser.parseUiAtlas(uiJson)
        assertEquals(4, ui.nineSlices.getValue("hud_bar").margins.left)
        assertEquals(36, ui.buttons.getValue("btn_jump").pressed.x)

        val fxJson = """
            {
              "schemaVersion": 1,
              "image": "fx_sheet.png",
              "frameWidth": 16,
              "frameHeight": 16,
              "columns": 4,
              "animations": {
                "dust": { "frames": [0, 1, 2], "durationsMs": [80, 80, 80], "loop": false }
              }
            }
        """.trimIndent()
        val fx = SpriteAtlasParser.parseFxAtlas(fxJson)
        assertEquals(16, fx.frameWidth)
        assertEquals(3, fx.animations.getValue("dust").frames.size)
    }

    @Test
    fun `rejects malformed json, negative dimensions, bad paths, and invalid margins`() {
        assertThrows<IllegalArgumentException> {
            SpriteAtlasParser.parseCharacterAtlas("{not-json}")
        }
        assertThrows<IllegalArgumentException> {
            SpriteAtlasParser.parseCharacterAtlas(
                """
                {
                  "id": "devil",
                  "image": "body_sheet.png",
                  "frameWidth": -48,
                  "frameHeight": 48,
                  "columns": 8,
                  "anchor": { "x": 24, "y": 46 },
                  "animations": { "idle": { "frames": [0] } }
                }
                """.trimIndent()
            )
        }
        assertThrows<IllegalArgumentException> {
            SpriteAtlasParser.parseCharacterAtlas(
                """
                {
                  "id": "devil",
                  "image": "../escape.png",
                  "frameWidth": 48,
                  "frameHeight": 48,
                  "columns": 8,
                  "anchor": { "x": 24, "y": 46 },
                  "animations": { "idle": { "frames": [0] } }
                }
                """.trimIndent()
            )
        }
        assertThrows<IllegalArgumentException> {
            SpriteAtlasParser.parseTilesetAtlas(
                """
                {
                  "tileSize": 0,
                  "tiles": { "bedrock": { "index": 0 } }
                }
                """.trimIndent()
            )
        }
        assertThrows<IllegalArgumentException> {
            SpriteAtlasParser.parseUiAtlas(
                """
                {
                  "image": "ui_sheet.png",
                  "nineSlices": {
                    "bad": {
                      "frame": { "x": 0, "y": 0, "w": 10, "h": 10 },
                      "margins": { "left": 6, "top": 2, "right": 6, "bottom": 2 }
                    }
                  }
                }
                """.trimIndent()
            )
        }
        assertEquals(0, SpriteAtlasParser.resolveAnimationFrame(AtlasAnimation(frames = emptyList()), 100L))
    }

    @Test
    fun `upgraded 128x128 devil atlas contract validates 51 frames, reactions, anchor 64x118, and 0 wearables`() {
        val devilAssetFile = listOf(
            File("src/main/assets/characters/devil/devil.json"),
            File("app/src/main/assets/characters/devil/devil.json")
        ).firstOrNull { it.isFile }
        val raw = devilAssetFile?.readText(Charsets.UTF_8) ?: """
            {
              "schemaVersion": 1,
              "id": "devil",
              "image": "body_sheet.png",
              "compositeImage": "composite_sheet.png",
              "frameWidth": 128,
              "frameHeight": 128,
              "columns": 8,
              "anchor": { "x": 64, "y": 118 },
              "animations": {
                "idle": { "frames": [0, 1, 2, 3, 4, 5], "durationsMs": [165, 170, 160, 150, 170, 155], "fps": 6.19, "loop": true },
                "walk": { "frames": [6, 7, 8, 9, 10, 11, 12, 13], "durationsMs": [90, 90, 90, 90, 90, 90, 90, 90], "fps": 11.11, "loop": true },
                "jump_up": { "frames": [14, 15, 16, 17], "durationsMs": [60, 80, 80, 85], "fps": 13.11, "loop": false },
                "fall": { "frames": [18, 19, 20, 21, 22, 23], "durationsMs": [75, 75, 95, 90, 80, 80], "fps": 12.12, "loop": true },
                "land": { "frames": [24, 25, 26], "durationsMs": [60, 70, 80], "fps": 14.29, "loop": false },
                "action": { "frames": [27, 28, 29, 30, 31, 32, 33, 34], "durationsMs": [70, 60, 45, 55, 70, 70, 70, 80], "fps": 15.38, "loop": false },
                "shocked": { "frames": [35, 36, 37, 38], "durationsMs": [105, 105, 105, 105], "fps": 9.52, "loop": true },
                "angry": { "frames": [39, 40, 41, 42], "durationsMs": [115, 115, 115, 115], "fps": 8.70, "loop": true },
                "grossed": { "frames": [43, 44, 45, 46], "durationsMs": [125, 125, 125, 125], "fps": 8.0, "loop": true },
                "happy": { "frames": [47, 48, 49, 50], "durationsMs": [140, 140, 140, 140], "fps": 7.14, "loop": true }
              },
              "wearables": []
            }
        """.trimIndent()

        val atlas = SpriteAtlasParser.parseCharacterAtlas(raw, expectedId = "devil")
        assertEquals(128, atlas.frameWidth)
        assertEquals(128, atlas.frameHeight)
        assertEquals(64, atlas.anchor.x)
        assertEquals(118, atlas.anchor.y)
        assertEquals(8, atlas.columns)
        assertEquals(6, atlas.animations.getValue("idle").frames.size)
        assertEquals(8, atlas.animations.getValue("walk").frames.size)
        assertEquals(4, atlas.animations.getValue("jump_up").frames.size)
        assertEquals(6, atlas.animations.getValue("fall").frames.size)
        assertEquals(3, atlas.animations.getValue("land").frames.size)
        assertEquals(8, atlas.animations.getValue("action").frames.size)
        for (clip in listOf("shocked", "angry", "grossed", "happy")) {
            val anim = atlas.animations.getValue(clip)
            assertEquals(4, anim.frames.size, "$clip harus memiliki 4 frame")
            assertTrue(anim.loop, "$clip harus loop")
        }
        assertEquals(listOf(35, 36, 37, 38), atlas.animations.getValue("shocked").frames)
        assertEquals(listOf(39, 40, 41, 42), atlas.animations.getValue("angry").frames)
        assertEquals(listOf(43, 44, 45, 46), atlas.animations.getValue("grossed").frames)
        assertEquals(listOf(47, 48, 49, 50), atlas.animations.getValue("happy").frames)
        assertEquals(0, atlas.wearables.size)
        assertEquals(30, SpriteAtlasParser.resolveAnimationFrame(atlas.animations.getValue("action"), 180L))
    }

    @Test
    fun `parses realm tileset with earth and cloud autotiles and validates three-zone backgrounds json`() {
        val tilesAssetFile = listOf(
            File("src/main/assets/tiles/tiles.json"),
            File("app/src/main/assets/tiles/tiles.json")
        ).firstOrNull { it.isFile }
        if (tilesAssetFile != null) {
            val tileset = SpriteAtlasParser.parseTilesetAtlas(tilesAssetFile.readText(Charsets.UTF_8))
            assertEquals("realm_tiles_sheet.png", tileset.tilesSheet)
            assertEquals("props_sheet.png", tileset.propsSheet)
            assertTrue(tileset.autotile.containsKey("obsidian"))
            assertTrue(tileset.autotile.containsKey("earth"))
            assertTrue(tileset.autotile.containsKey("cloud"))
            assertNotNull(tileset.tiles["world_lock"])
            assertNotNull(tileset.tiles["holy_lantern"])
            assertNotNull(tileset.tiles["torch"])
            assertEquals(77, tileset.tiles["torch_unlit"]?.firstFrameIndex())
            assertNotNull(tileset.props["white_door"])
            assertNotNull(tileset.props["pearly_door"])
            for (mask in 0..15) {
                assertTrue(tileset.resolveAutotileIndex("earth", mask, "grass_top") >= 33)
                assertTrue(tileset.resolveAutotileIndex("cloud", mask, "cloud_top") >= 49)
            }
        }

        val bgAssetFile = listOf(
            File("src/main/assets/backgrounds/backgrounds.json"),
            File("app/src/main/assets/backgrounds/backgrounds.json")
        ).firstOrNull { it.isFile }
        val rawBg = bgAssetFile?.readText(Charsets.UTF_8) ?: """
            {
              "schemaVersion": 1,
              "width": 640,
              "height": 360,
              "transitionWidthPx": 48,
              "parallaxSpeeds": { "sky": 0.0, "far": 0.2, "near": 0.5 },
              "zones": {
                "hell": { "sky": "hell_sky.png", "far": "hell_far.png", "near": "hell_near.png" },
                "earth": { "sky": "earth_sky.png", "far": "earth_far.png", "near": "earth_near.png" },
                "heaven": { "sky": "heaven_sky.png", "far": "heaven_far.png", "near": "heaven_near.png" }
              }
            }
        """.trimIndent()
        val backgrounds = SpriteAtlasParser.parseBackgroundAtlas(rawBg)
        assertEquals(640, backgrounds.width)
        assertEquals(360, backgrounds.height)
        assertEquals(48, backgrounds.transitionWidthPx)
        assertEquals(setOf("hell", "earth", "heaven"), backgrounds.zones.keys)
        if (bgAssetFile != null) {
            assertEquals(setOf("spring", "summer", "autumn", "winter"), backgrounds.earthSeasons.keys)
        }

        assertThrows<IllegalArgumentException> {
            SpriteAtlasParser.parseBackgroundAtlas(
                """
                {
                  "width": 640,
                  "height": 360,
                  "zones": {
                    "hell": { "sky": "../bad.png", "far": "hell_far.png", "near": "hell_near.png" }
                  }
                }
                """.trimIndent()
            )
        }
    }

    @Test
    fun `parses butler_npc character sheet json with 48x48 frames and expected animations`() {
        val butlerFile = listOf(
            File("src/main/assets/characters/butler_npc/butler_npc.json"),
            File("app/src/main/assets/characters/butler_npc/butler_npc.json")
        ).firstOrNull { it.isFile }
        assertNotNull(butlerFile, "butler_npc.json harus tersedia di direktori assets")

        val resolvedButlerFile = requireNotNull(butlerFile) { "butler_npc.json harus tersedia" }
        val atlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedButlerFile.readText(Charsets.UTF_8)
        )
        assertEquals("butler_npc", atlas.id)
        assertEquals("sheet.png", atlas.image)
        assertTrue(File(resolvedButlerFile.parentFile, atlas.image).isFile)
        assertTrue(File(resolvedButlerFile.parentFile, "icon.png").isFile)
        assertEquals(48, atlas.frameWidth)
        assertEquals(48, atlas.frameHeight)
        assertEquals(8, atlas.columns)
        assertEquals(24, atlas.anchor.x)
        assertEquals(46, atlas.anchor.y)
        assertEquals(2, atlas.animations.getValue("idle").frames.size)
        assertEquals(4, atlas.animations.getValue("working").frames.size)
        assertEquals(4, atlas.animations.getValue("waiting_input").frames.size)
        assertEquals(3, atlas.animations.getValue("celebrate").frames.size)
        assertEquals(3, atlas.animations.getValue("disappointed").frames.size)
        assertEquals(listOf(16, 17, 18, 19), atlas.animations.getValue("walk").frames)
        assertEquals(listOf(20, 21, 22, 23), atlas.animations.getValue("light_torch").frames)
        assertEquals(0, atlas.wearables.size)
    }

    @Test
    fun `parses erebus_npc character sheet json with 48x48 frames and 6 animations`() {
        val erebusFile = listOf(
            File("src/main/assets/characters/erebus_npc/erebus_npc.json"),
            File("app/src/main/assets/characters/erebus_npc/erebus_npc.json")
        ).firstOrNull { it.isFile }
        assertNotNull(erebusFile, "erebus_npc.json harus tersedia di direktori assets")

        val resolvedErebusFile = requireNotNull(erebusFile) { "erebus_npc.json harus tersedia" }
        val atlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedErebusFile.readText(Charsets.UTF_8),
            expectedId = "erebus_npc"
        )
        assertEquals("erebus_npc", atlas.id)
        assertEquals("sheet.png", atlas.image)
        assertTrue(File(resolvedErebusFile.parentFile, atlas.image).isFile)
        assertTrue(File(resolvedErebusFile.parentFile, "icon.png").isFile)
        assertEquals(48, atlas.frameWidth)
        assertEquals(48, atlas.frameHeight)
        assertEquals(8, atlas.columns)
        assertEquals(24, atlas.anchor.x)
        assertEquals(46, atlas.anchor.y)
        assertEquals(6, atlas.animations.getValue("idle").frames.size)
        assertEquals(4, atlas.animations.getValue("greet").frames.size)
        assertEquals(4, atlas.animations.getValue("working").frames.size)
        assertEquals(4, atlas.animations.getValue("ready").frames.size)
        assertEquals(4, atlas.animations.getValue("alert").frames.size)
        assertEquals(2, atlas.animations.getValue("offline").frames.size)
        assertEquals(0, atlas.wearables.size)
    }

    @Test
    fun `parses yggdrasil prop sprite json with 192x224 frames and idle plus glow animations`() {
        val yggFile = listOf(
            File("src/main/assets/props/yggdrasil/yggdrasil.json"),
            File("app/src/main/assets/props/yggdrasil/yggdrasil.json")
        ).firstOrNull { it.isFile }
        assertNotNull(yggFile, "yggdrasil.json harus tersedia di direktori assets/props/yggdrasil")

        val resolvedYggFile = requireNotNull(yggFile) { "yggdrasil.json harus tersedia" }
        val atlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedYggFile.readText(Charsets.UTF_8),
            expectedId = "yggdrasil"
        )
        assertEquals("yggdrasil", atlas.id)
        assertEquals("sheet.png", atlas.image)
        assertTrue(File(resolvedYggFile.parentFile, atlas.image).isFile)
        assertTrue(File(resolvedYggFile.parentFile, "icon.png").isFile)
        assertEquals(192, atlas.frameWidth)
        assertEquals(224, atlas.frameHeight)
        assertEquals(8, atlas.columns)
        assertEquals(96, atlas.anchor.x)
        assertEquals(220, atlas.anchor.y)
        assertEquals(8, atlas.animations.getValue("idle").frames.size)
        assertEquals(8, atlas.animations.getValue("glow").frames.size)
        assertEquals(0, atlas.wearables.size)
    }

    @Test
    fun `parses seasonal yggdrasil animations and resolves seasonal clip selection with fallback`() {
        val yggFile = listOf(
            File("src/main/assets/props/yggdrasil/yggdrasil.json"),
            File("app/src/main/assets/props/yggdrasil/yggdrasil.json")
        ).firstOrNull { it.isFile }
        val resolvedYggFile = requireNotNull(yggFile) { "yggdrasil.json harus tersedia" }
        val atlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedYggFile.readText(Charsets.UTF_8),
            expectedId = "yggdrasil"
        )
        for (clip in listOf(
            "idle",
            "glow",
            "spring_idle",
            "spring_glow",
            "autumn_idle",
            "autumn_glow",
            "winter_idle",
            "winter_glow"
        )) {
            assertEquals(8, atlas.animations[clip]?.frames?.size, "Klip '$clip' harus memiliki 8 frame")
        }

        assertEquals(
            "spring_idle",
            CharacterRenderer.resolveYggdrasilAnimName(WorldSeason.SPRING, false, atlas.animations)
        )
        assertEquals(
            "spring_glow",
            CharacterRenderer.resolveYggdrasilAnimName(WorldSeason.SPRING, true, atlas.animations)
        )
        assertEquals(
            "idle",
            CharacterRenderer.resolveYggdrasilAnimName(WorldSeason.SUMMER, false, atlas.animations)
        )
        assertEquals(
            "glow",
            CharacterRenderer.resolveYggdrasilAnimName(WorldSeason.SUMMER, true, atlas.animations)
        )
        assertEquals(
            "autumn_idle",
            CharacterRenderer.resolveYggdrasilAnimName(WorldSeason.AUTUMN, false, atlas.animations)
        )
        assertEquals(
            "autumn_glow",
            CharacterRenderer.resolveYggdrasilAnimName(WorldSeason.AUTUMN, true, atlas.animations)
        )
        assertEquals(
            "winter_idle",
            CharacterRenderer.resolveYggdrasilAnimName(WorldSeason.WINTER, false, atlas.animations)
        )
        assertEquals(
            "winter_glow",
            CharacterRenderer.resolveYggdrasilAnimName(WorldSeason.WINTER, true, atlas.animations)
        )

        val legacyOnly = mapOf(
            "idle" to atlas.animations.getValue("idle"),
            "glow" to atlas.animations.getValue("glow")
        )
        assertEquals("idle", CharacterRenderer.resolveYggdrasilAnimName(WorldSeason.WINTER, false, legacyOnly))
        assertEquals("glow", CharacterRenderer.resolveYggdrasilAnimName(WorldSeason.SPRING, true, legacyOnly))
    }

    @Test
    fun `parses gluttony_bot character sheet json with 48x48 frames and all 5 bot animations`() {
        val jsonFile = listOf(
            File("src/main/assets/characters/gluttony_bot/gluttony_bot.json"),
            File("app/src/main/assets/characters/gluttony_bot/gluttony_bot.json")
        ).firstOrNull { it.isFile }
        assertNotNull(jsonFile, "gluttony_bot.json harus tersedia di direktori assets/characters")

        val resolved = requireNotNull(jsonFile) { "gluttony_bot.json harus tersedia" }
        val atlas = SpriteAtlasParser.parseCharacterAtlas(
            resolved.readText(Charsets.UTF_8),
            expectedId = "gluttony_bot"
        )
        assertEquals("gluttony_bot", atlas.id)
        assertEquals("sheet.png", atlas.image)
        assertTrue(File(resolved.parentFile, atlas.image).isFile)
        assertTrue(File(resolved.parentFile, "icon.png").isFile)
        assertEquals(48, atlas.frameWidth)
        assertEquals(48, atlas.frameHeight)
        assertEquals(8, atlas.columns)
        assertEquals(24, atlas.anchor.x)
        assertEquals(46, atlas.anchor.y)
        assertEquals(2, atlas.animations.getValue("idle").frames.size)
        assertEquals(4, atlas.animations.getValue("working").frames.size)
        assertEquals(2, atlas.animations.getValue("waiting_input").frames.size)
        assertEquals(3, atlas.animations.getValue("error").frames.size)
        assertEquals(1, atlas.animations.getValue("disconnected").frames.size)
        assertEquals(0, atlas.wearables.size)
    }

    @Test
    fun `parses wrath_bot character sheet json with 48x48 frames and all 5 bot animations`() {
        val jsonFile = listOf(
            File("src/main/assets/characters/wrath_bot/wrath_bot.json"),
            File("app/src/main/assets/characters/wrath_bot/wrath_bot.json")
        ).firstOrNull { it.isFile }
        assertNotNull(jsonFile, "wrath_bot.json harus tersedia di direktori assets/characters")

        val resolved = requireNotNull(jsonFile) { "wrath_bot.json harus tersedia" }
        val atlas = SpriteAtlasParser.parseCharacterAtlas(
            resolved.readText(Charsets.UTF_8),
            expectedId = "wrath_bot"
        )
        assertEquals("wrath_bot", atlas.id)
        assertEquals("sheet.png", atlas.image)
        assertTrue(File(resolved.parentFile, atlas.image).isFile)
        assertTrue(File(resolved.parentFile, "icon.png").isFile)
        assertEquals(48, atlas.frameWidth)
        assertEquals(48, atlas.frameHeight)
        assertEquals(8, atlas.columns)
        assertEquals(24, atlas.anchor.x)
        assertEquals(46, atlas.anchor.y)
        assertEquals(2, atlas.animations.getValue("idle").frames.size)
        assertEquals(4, atlas.animations.getValue("working").frames.size)
        assertEquals(2, atlas.animations.getValue("waiting_input").frames.size)
        assertEquals(3, atlas.animations.getValue("error").frames.size)
        assertEquals(1, atlas.animations.getValue("disconnected").frames.size)
        assertEquals(0, atlas.wearables.size)
    }

    @Test
    fun `parses envy_bot lust_bot and pride_bot character sheet jsons with 48x48 frames and all 5 bot animations`() {
        for (botId in listOf("envy_bot", "lust_bot", "pride_bot")) {
            val jsonFile = listOf(
                File("src/main/assets/characters/$botId/$botId.json"),
                File("app/src/main/assets/characters/$botId/$botId.json")
            ).firstOrNull { it.isFile }
            assertNotNull(jsonFile, "$botId.json harus tersedia di direktori assets/characters")

            val resolved = requireNotNull(jsonFile) { "$botId.json harus tersedia" }
            val atlas = SpriteAtlasParser.parseCharacterAtlas(
                resolved.readText(Charsets.UTF_8),
                expectedId = botId
            )
            assertEquals(botId, atlas.id)
            assertEquals("sheet.png", atlas.image)
            assertTrue(File(resolved.parentFile, atlas.image).isFile)
            assertTrue(File(resolved.parentFile, "icon.png").isFile)
            assertEquals(48, atlas.frameWidth)
            assertEquals(48, atlas.frameHeight)
            assertEquals(8, atlas.columns)
            assertEquals(24, atlas.anchor.x)
            assertEquals(46, atlas.anchor.y)
            assertEquals(2, atlas.animations.getValue("idle").frames.size)
            assertEquals(4, atlas.animations.getValue("working").frames.size)
            assertEquals(2, atlas.animations.getValue("waiting_input").frames.size)
            assertEquals(3, atlas.animations.getValue("error").frames.size)
            assertEquals(1, atlas.animations.getValue("disconnected").frames.size)
            assertEquals(0, atlas.wearables.size)
        }
    }

    @Test
    fun `parses celestial_sun and celestial_moon prop jsons with 64x64 frames and 4 idle frames`() {
        for (propId in listOf("celestial_sun", "celestial_moon")) {
            val jsonFile = listOf(
                File("src/main/assets/props/$propId/$propId.json"),
                File("app/src/main/assets/props/$propId/$propId.json")
            ).firstOrNull { it.isFile }
            assertNotNull(jsonFile, "$propId.json harus tersedia di direktori assets/props")

            val resolved = requireNotNull(jsonFile) { "$propId.json harus tersedia" }
            val atlas = SpriteAtlasParser.parseCharacterAtlas(
                resolved.readText(Charsets.UTF_8),
                expectedId = propId
            )
            assertEquals(propId, atlas.id)
            assertEquals("sheet.png", atlas.image)
            assertTrue(File(resolved.parentFile, atlas.image).isFile)
            assertTrue(File(resolved.parentFile, "icon.png").isFile)
            assertEquals(64, atlas.frameWidth)
            assertEquals(64, atlas.frameHeight)
            assertEquals(4, atlas.columns)
            assertEquals(32, atlas.anchor.x)
            assertEquals(32, atlas.anchor.y)
            assertEquals(listOf(0, 1, 2, 3), atlas.animations.getValue("idle").frames)
            assertEquals(0, atlas.wearables.size)
        }
    }

    @Test
    fun `tiles json registers earth_door prop with wooden-mossy closed and open frames`() {
        val tilesFile = listOf(
            File("src/main/assets/tiles/tiles.json"),
            File("app/src/main/assets/tiles/tiles.json")
        ).firstOrNull { it.isFile }
        val resolved = requireNotNull(tilesFile) { "tiles.json harus tersedia di assets/tiles" }
        val tileset = SpriteAtlasParser.parseTilesetAtlas(resolved.readText(Charsets.UTF_8))
        val earthDoor = requireNotNull(tileset.props["earth_door"]) { "earth_door harus terdaftar" }
        assertEquals(listOf(6, 7), earthDoor.frames)
        assertEquals(32, earthDoor.w)
        assertEquals(48, earthDoor.h)
        assertEquals(16, earthDoor.anchor.x)
        assertEquals(48, earthDoor.anchor.y)
        assertTrue(earthDoor.interactive)
    }

    @Test
    fun `parses npc_nest and npc_dining sanctuary prop jsons with expected dimensions and clips`() {
        val nestFile = listOf(
            File("src/main/assets/props/npc_nest/npc_nest.json"),
            File("app/src/main/assets/props/npc_nest/npc_nest.json")
        ).firstOrNull { it.isFile }
        val resolvedNest = requireNotNull(nestFile) { "npc_nest.json harus tersedia di assets/props/npc_nest" }
        val nestAtlas = SpriteAtlasParser.parseCharacterAtlas(resolvedNest.readText(Charsets.UTF_8), expectedId = "npc_nest")
        assertEquals("npc_nest", nestAtlas.id)
        assertTrue(File(resolvedNest.parentFile, nestAtlas.image).isFile)
        assertTrue(File(resolvedNest.parentFile, "icon.png").isFile)
        assertEquals(192, nestAtlas.frameWidth)
        assertEquals(72, nestAtlas.frameHeight)
        assertEquals(4, nestAtlas.columns)
        assertEquals(96, nestAtlas.anchor.x)
        assertEquals(68, nestAtlas.anchor.y)
        assertEquals(listOf(0, 1, 2, 3), nestAtlas.animations.getValue("idle").frames)
        assertEquals(listOf(4, 5, 6, 7), nestAtlas.animations.getValue("night").frames)

        val diningFile = listOf(
            File("src/main/assets/props/npc_dining/npc_dining.json"),
            File("app/src/main/assets/props/npc_dining/npc_dining.json")
        ).firstOrNull { it.isFile }
        val resolvedDining = requireNotNull(diningFile) { "npc_dining.json harus tersedia di assets/props/npc_dining" }
        val diningAtlas = SpriteAtlasParser.parseCharacterAtlas(resolvedDining.readText(Charsets.UTF_8), expectedId = "npc_dining")
        assertEquals("npc_dining", diningAtlas.id)
        assertTrue(File(resolvedDining.parentFile, diningAtlas.image).isFile)
        assertTrue(File(resolvedDining.parentFile, "icon.png").isFile)
        assertEquals(160, diningAtlas.frameWidth)
        assertEquals(64, diningAtlas.frameHeight)
        assertEquals(4, diningAtlas.columns)
        assertEquals(80, diningAtlas.anchor.x)
        assertEquals(60, diningAtlas.anchor.y)
        assertEquals(listOf(0, 1, 2, 3), diningAtlas.animations.getValue("idle").frames)
        assertEquals(listOf(4, 5, 6, 7), diningAtlas.animations.getValue("meal").frames)
    }

    @Test
    fun `parses all 5 roaming animal atlases with 40 frames including build_snowman`() {
        for (animalId in listOf("bat_bot", "cat_bot", "dog_bot", "dragon_bot", "wild_dragon")) {
            val jsonFile = listOf(
                File("src/main/assets/characters/$animalId/$animalId.json"),
                File("app/src/main/assets/characters/$animalId/$animalId.json")
            ).firstOrNull { it.isFile }
            val resolved = requireNotNull(jsonFile) { "$animalId.json harus tersedia di assets/characters/$animalId" }
            val atlas = SpriteAtlasParser.parseCharacterAtlas(
                resolved.readText(Charsets.UTF_8),
                expectedId = animalId
            )
            assertEquals(animalId, atlas.id)
            assertTrue(File(resolved.parentFile, atlas.image).isFile)
            assertTrue(File(resolved.parentFile, "icon.png").isFile)
            assertEquals(8, atlas.columns)
            val eat = atlas.animations.getValue("eat")
            assertEquals(listOf(24, 25, 26, 27), eat.frames)
            assertTrue(eat.loop)
            val mischief = atlas.animations.getValue("mischief")
            assertEquals(listOf(28, 29, 30, 31), mischief.frames)
            assertTrue(mischief.loop)
            val affection = atlas.animations.getValue("affection")
            assertEquals(listOf(32, 33, 34, 35), affection.frames)
            assertTrue(affection.loop)
            val buildSnowman = atlas.animations.getValue("build_snowman")
            assertEquals(listOf(36, 37, 38, 39), buildSnowman.frames)
            assertTrue(buildSnowman.loop)
            assertEquals(listOf(20, 21, 22, 23), atlas.animations.getValue("sleep").frames)
            assertEquals(4, atlas.animations.getValue("run").frames.size)
        }
    }

    @Test
    fun `parses hearth_bot and npc_nest_shelter winter sanctuary assets with valid clips and images`() {
        val hearthFile = listOf(
            File("src/main/assets/characters/hearth_bot/hearth_bot.json"),
            File("app/src/main/assets/characters/hearth_bot/hearth_bot.json")
        ).firstOrNull { it.isFile }
        val resolvedHearth = requireNotNull(hearthFile) {
            "hearth_bot.json harus tersedia di assets/characters/hearth_bot"
        }
        val hearthAtlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedHearth.readText(Charsets.UTF_8),
            expectedId = "hearth_bot"
        )
        assertEquals("hearth_bot", hearthAtlas.id)
        assertEquals("sheet.png", hearthAtlas.image)
        assertTrue(File(resolvedHearth.parentFile, hearthAtlas.image).isFile)
        assertTrue(File(resolvedHearth.parentFile, "icon.png").isFile)
        assertEquals(48, hearthAtlas.frameWidth)
        assertEquals(48, hearthAtlas.frameHeight)
        assertEquals(8, hearthAtlas.columns)
        assertEquals(24, hearthAtlas.anchor.x)
        assertEquals(46, hearthAtlas.anchor.y)
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7), hearthAtlas.animations.getValue("idle").frames)
        assertEquals(listOf(8, 9, 10, 11, 12, 13, 14, 15), hearthAtlas.animations.getValue("warming").frames)
        assertEquals(0, hearthAtlas.wearables.size)

        val shelterFile = listOf(
            File("src/main/assets/props/npc_nest_shelter/npc_nest_shelter.json"),
            File("app/src/main/assets/props/npc_nest_shelter/npc_nest_shelter.json")
        ).firstOrNull { it.isFile }
        val resolvedShelter = requireNotNull(shelterFile) {
            "npc_nest_shelter.json harus tersedia di assets/props/npc_nest_shelter"
        }
        val shelterAtlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedShelter.readText(Charsets.UTF_8),
            expectedId = "npc_nest_shelter"
        )
        assertEquals("npc_nest_shelter", shelterAtlas.id)
        assertEquals("sheet.png", shelterAtlas.image)
        assertTrue(File(resolvedShelter.parentFile, shelterAtlas.image).isFile)
        assertTrue(File(resolvedShelter.parentFile, "icon.png").isFile)
        assertEquals(240, shelterAtlas.frameWidth)
        assertEquals(120, shelterAtlas.frameHeight)
        assertEquals(4, shelterAtlas.columns)
        assertEquals(120, shelterAtlas.anchor.x)
        assertEquals(116, shelterAtlas.anchor.y)
        assertEquals(listOf(0, 1, 2, 3), shelterAtlas.animations.getValue("back_normal").frames)
        assertEquals(listOf(4, 5, 6, 7), shelterAtlas.animations.getValue("back_snow").frames)
        assertEquals(listOf(8, 9, 10, 11), shelterAtlas.animations.getValue("roof_normal").frames)
        assertEquals(listOf(12, 13, 14, 15), shelterAtlas.animations.getValue("roof_snow").frames)
        assertEquals(0, shelterAtlas.wearables.size)
    }

    @Test
    fun `parses devil_unarmed, fishing_rack, lake_dock, and inventory_items assets cleanly`() {
        val unarmedFile = listOf(
            File("src/main/assets/characters/devil_unarmed/devil_unarmed.json"),
            File("app/src/main/assets/characters/devil_unarmed/devil_unarmed.json")
        ).firstOrNull { it.isFile }
        val resolvedUnarmed = requireNotNull(unarmedFile) { "devil_unarmed.json harus tersedia di assets/characters/devil_unarmed" }
        val unarmedAtlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedUnarmed.readText(Charsets.UTF_8),
            expectedId = "devil_unarmed"
        )
        assertEquals(128, unarmedAtlas.frameWidth)
        assertEquals(128, unarmedAtlas.frameHeight)
        assertEquals(64, unarmedAtlas.anchor.x)
        assertEquals(118, unarmedAtlas.anchor.y)
        assertTrue(File(resolvedUnarmed.parentFile, unarmedAtlas.image).isFile)
        for (clipName in listOf(
            "fish_cast",
            "fish_wait",
            "fish_bite",
            "fish_fight",
            "fish_catch",
            "fish_fail",
            "rod_idle",
            "hold_small_idle",
            "hold_medium_idle",
            "hold_giant_idle",
            "hold_kraken_idle"
        )) {
            val clip = unarmedAtlas.animations[clipName]
            assertNotNull(clip, "devil_unarmed wajib punya animasi memancing/rod/hold '$clipName'")
            assertEquals(4, clip?.frames?.size, "Klip '$clipName' wajib berisi 4 frame")
        }
        for (walkClip in listOf("rod_walk", "hold_small_walk", "hold_medium_walk", "hold_giant_walk", "hold_kraken_walk")) {
            assertEquals(6, unarmedAtlas.animations[walkClip]?.frames?.size, "Klip '$walkClip' wajib berisi 6 frame")
        }
        assertEquals(2, unarmedAtlas.animations["rod_jump"]?.frames?.size, "Klip 'rod_jump' wajib berisi 2 frame")

        val baitShopFile = listOf(
            File("src/main/assets/props/bait_shop/bait_shop.json"),
            File("app/src/main/assets/props/bait_shop/bait_shop.json")
        ).firstOrNull { it.isFile }
        val resolvedBaitShop = requireNotNull(baitShopFile) { "bait_shop.json harus tersedia di assets/props/bait_shop" }
        val baitShopAtlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedBaitShop.readText(Charsets.UTF_8),
            expectedId = "bait_shop"
        )
        assertEquals(112, baitShopAtlas.frameWidth)
        assertEquals(80, baitShopAtlas.frameHeight)
        assertTrue(baitShopAtlas.animations.containsKey("open"))
        assertTrue(baitShopAtlas.animations.containsKey("closed"))
        assertTrue(File(resolvedBaitShop.parentFile, baitShopAtlas.image).isFile)
        assertTrue(File(resolvedBaitShop.parentFile, "front_sheet.png").isFile)

        val fishermanFile = listOf(
            File("src/main/assets/characters/fisherman_npc/fisherman_npc.json"),
            File("app/src/main/assets/characters/fisherman_npc/fisherman_npc.json")
        ).firstOrNull { it.isFile }
        val resolvedFisherman = requireNotNull(fishermanFile) { "fisherman_npc.json harus tersedia di assets/characters/fisherman_npc" }
        val fishermanAtlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedFisherman.readText(Charsets.UTF_8),
            expectedId = "fisherman_npc"
        )
        assertEquals(48, fishermanAtlas.frameWidth)
        assertEquals(52, fishermanAtlas.frameHeight)
        for (clip in listOf("idle", "greet", "offer_bait")) {
            assertEquals(4, fishermanAtlas.animations.getValue(clip).frames.size)
        }
        assertTrue(File(resolvedFisherman.parentFile, fishermanAtlas.image).isFile)
        assertTrue(File(resolvedFisherman.parentFile, "icon.png").isFile)

        val rackFile = listOf(
            File("src/main/assets/props/fishing_rack/fishing_rack.json"),
            File("app/src/main/assets/props/fishing_rack/fishing_rack.json")
        ).firstOrNull { it.isFile }
        val resolvedRack = requireNotNull(rackFile) { "fishing_rack.json harus tersedia di assets/props/fishing_rack" }
        val rackAtlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedRack.readText(Charsets.UTF_8),
            expectedId = "fishing_rack"
        )
        assertEquals(80, rackAtlas.frameWidth)
        assertEquals(64, rackAtlas.frameHeight)
        assertTrue(rackAtlas.animations.containsKey("with_rod"))
        assertTrue(rackAtlas.animations.containsKey("empty"))
        assertTrue(File(resolvedRack.parentFile, rackAtlas.image).isFile)

        val dockFile = listOf(
            File("src/main/assets/props/lake_dock/lake_dock.json"),
            File("app/src/main/assets/props/lake_dock/lake_dock.json")
        ).firstOrNull { it.isFile }
        val resolvedDock = requireNotNull(dockFile) { "lake_dock.json harus tersedia di assets/props/lake_dock" }
        val dockAtlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedDock.readText(Charsets.UTF_8),
            expectedId = "lake_dock"
        )
        assertEquals(64, dockAtlas.frameWidth)
        assertEquals(48, dockAtlas.frameHeight)
        assertTrue(dockAtlas.animations.containsKey("idle"))
        assertTrue(File(resolvedDock.parentFile, dockAtlas.image).isFile)

        val itemsFile = listOf(
            File("src/main/assets/items/inventory_items.json"),
            File("app/src/main/assets/items/inventory_items.json")
        ).firstOrNull { it.isFile }
        val resolvedItems = requireNotNull(itemsFile) { "inventory_items.json harus tersedia di assets/items" }
        val itemsSpec = SpriteAtlasParser.parseInventoryItemsAtlas(resolvedItems.readText(Charsets.UTF_8))
        assertEquals(32, itemsSpec.iconSize)
        assertEquals(4, itemsSpec.columns)
        assertTrue(File(resolvedItems.parentFile, itemsSpec.image).isFile)
        assertTrue(File(resolvedItems.parentFile, itemsSpec.heldRodImage).isFile)
        assertTrue(File(resolvedItems.parentFile, "shark_world.png").isFile)
        assertTrue(File(resolvedItems.parentFile, "tuna_world.png").isFile)
        assertTrue(File(resolvedItems.parentFile, "megalodon_world.png").isFile)
        assertTrue(File(resolvedItems.parentFile, "mosasaurus_world.png").isFile)
        assertTrue(File(resolvedItems.parentFile, "moby_dick_world.png").isFile)

        val krakenFile = listOf(
            File("src/main/assets/props/kraken_boss/kraken_boss.json"),
            File("app/src/main/assets/props/kraken_boss/kraken_boss.json")
        ).firstOrNull { it.isFile }
        val resolvedKraken = requireNotNull(krakenFile) {
            "kraken_boss.json harus tersedia di assets/props/kraken_boss"
        }
        val krakenAtlas = SpriteAtlasParser.parseCharacterAtlas(
            resolvedKraken.readText(Charsets.UTF_8),
            expectedId = "kraken_boss"
        )
        assertEquals(288, krakenAtlas.frameWidth)
        assertEquals(144, krakenAtlas.frameHeight)
        assertEquals(144, krakenAtlas.anchor.x)
        assertEquals(128, krakenAtlas.anchor.y)
        assertTrue(krakenAtlas.animations.containsKey("emerge"))
        assertTrue(krakenAtlas.animations.containsKey("thrash"))
        assertTrue(File(resolvedKraken.parentFile, krakenAtlas.image).isFile)

        for ((bossId, dims) in listOf(
            "umibozu_boss" to Triple(320, 176, 158),
            "hydra_boss" to Triple(320, 160, 144),
            "leviathan_boss" to Triple(320, 144, 128),
            "aspidochelone_boss" to Triple(160, 92, 83)
        )) {
            val bossFile = listOf(
                File("src/main/assets/props/$bossId/$bossId.json"),
                File("app/src/main/assets/props/$bossId/$bossId.json")
            ).firstOrNull { it.isFile }
            val resolvedBoss = requireNotNull(bossFile) {
                "$bossId.json harus tersedia di assets/props/$bossId"
            }
            val bossAtlas = SpriteAtlasParser.parseCharacterAtlas(
                resolvedBoss.readText(Charsets.UTF_8),
                expectedId = bossId
            )
            assertEquals(dims.first, bossAtlas.frameWidth)
            assertEquals(dims.second, bossAtlas.frameHeight)
            assertEquals(dims.first / 2, bossAtlas.anchor.x)
            assertEquals(dims.third, bossAtlas.anchor.y)
            assertTrue(bossAtlas.animations.containsKey("emerge"))
            assertTrue(bossAtlas.animations.containsKey("thrash"))
            assertTrue(File(resolvedBoss.parentFile, bossAtlas.image).isFile)
        }

        // Verifikasi 3 sprite full-body (4 frame idle) & 3 sprite intro memakan bait (16 frame intro_bite)!
        for ((fullId, dims) in listOf(
            "umibozu_full" to Pair(288, 208),
            "hydra_full" to Pair(304, 192),
            "leviathan_full" to Pair(320, 176),
            "aspidochelone_full" to Pair(160, 112)
        )) {
            val fullFile = listOf(
                File("src/main/assets/props/$fullId/$fullId.json"),
                File("app/src/main/assets/props/$fullId/$fullId.json")
            ).firstOrNull { it.isFile }
            val resolvedFull = requireNotNull(fullFile) { "$fullId.json harus tersedia" }
            val fullAtlas = SpriteAtlasParser.parseCharacterAtlas(resolvedFull.readText(Charsets.UTF_8), expectedId = fullId)
            assertEquals(dims.first, fullAtlas.frameWidth)
            assertEquals(dims.second, fullAtlas.frameHeight)
            assertEquals(listOf(0, 1, 2, 3), fullAtlas.animations.getValue("idle").frames)
            assertTrue(File(resolvedFull.parentFile, fullAtlas.image).isFile)
        }
        for ((introId, dims) in listOf(
            "umibozu_intro" to Pair(320, 176),
            "hydra_intro" to Pair(320, 160),
            "leviathan_intro" to Pair(320, 144),
            "aspidochelone_intro" to Pair(160, 92)
        )) {
            val introFile = listOf(
                File("src/main/assets/props/$introId/$introId.json"),
                File("app/src/main/assets/props/$introId/$introId.json")
            ).firstOrNull { it.isFile }
            val resolvedIntro = requireNotNull(introFile) { "$introId.json harus tersedia" }
            val introAtlas = SpriteAtlasParser.parseCharacterAtlas(resolvedIntro.readText(Charsets.UTF_8), expectedId = introId)
            assertEquals(dims.first, introAtlas.frameWidth)
            assertEquals(dims.second, introAtlas.frameHeight)
            assertEquals(4, introAtlas.columns)
            val introClip = introAtlas.animations.getValue("intro_bite")
            assertEquals((0..15).toList(), introClip.frames)
            assertEquals(false, introClip.loop)
            assertTrue(File(resolvedIntro.parentFile, introAtlas.image).isFile)
        }

        for (fishId in listOf(
            "fish_minnow",
            "fish_sardine",
            "fish_catfish",
            "fish_carp",
            "fish_goldfish",
            "fish_tuna",
            "fish_shark",
            "fish_mosasaurus",
            "fish_megalodon",
            "fish_moby_dick",
            "fish_jormungandr"
        )) {
            val fishJson = listOf(
                File("src/main/assets/fish/$fishId/$fishId.json"),
                File("app/src/main/assets/fish/$fishId/$fishId.json")
            ).firstOrNull { it.isFile }
            val resolvedFish = requireNotNull(fishJson) { "$fishId.json harus tersedia di assets/fish/$fishId" }
            val fishAtlas = SpriteAtlasParser.parseCharacterAtlas(
                resolvedFish.readText(Charsets.UTF_8),
                expectedId = fishId
            )
            assertEquals(4, fishAtlas.columns)
            assertTrue(File(resolvedFish.parentFile, fishAtlas.image).isFile)
            val swim = fishAtlas.animations.getValue("swim")
            val bite = fishAtlas.animations.getValue("bite")
            val struggle = fishAtlas.animations.getValue("struggle")
            assertEquals(listOf(0, 1, 2, 3), swim.frames)
            assertEquals(listOf(4, 5, 6, 7), bite.frames)
            assertEquals(listOf(8, 9, 10, 11), struggle.frames)
            assertTrue(swim.loop && bite.loop && struggle.loop)
        }
        for (key in listOf(
            "default_swords",
            "fishing_rod",
            "fish_minnow",
            "fish_sardine",
            "fish_catfish",
            "fish_carp",
            "fish_goldfish",
            "fish_tuna",
            "fish_shark",
            "fish_kraken",
            "fish_mosasaurus",
            "fish_megalodon",
            "fish_moby_dick",
            "fish_jormungandr",
            "fish_umibozu",
            "fish_hydra",
            "fish_leviathan",
            "fish_aspidochelone",
            "rod_steel",
            "rod_diamond",
            "rod_zombie",
            "rod_golden",
            "rod_heavenly",
            "rod_hell",
            "rod_yggdrasil",
            "rod_god",
            "gold_coin",
            "bait_normal",
            "bait_worm",
            "bait_shrimp",
            "bait_squid",
            "bait_blood",
            "bait_royal",
            "bait_god"
        )) {
            assertTrue(itemsSpec.icons.containsKey(key), "Ikon '$key' wajib terdaftar di inventory_items.json")
        }
        for (rodId in listOf(
            "rod_steel",
            "rod_diamond",
            "rod_zombie",
            "rod_golden",
            "rod_heavenly",
            "rod_hell",
            "rod_yggdrasil",
            "rod_god"
        )) {
            assertTrue(File(resolvedItems.parentFile, "held_$rodId.png").isFile, "held_$rodId.png wajib tersedia")
        }
    }

    @Test
    fun `parses all 8 mythic and saga 32-frame chibi pet atlases with full clip coverage`() {
        val petIds = listOf(
            "pet_aspidochelone",
            "pet_umibozu",
            "pet_hydra",
            "pet_jormungandr",
            "pet_leviathan",
            "pet_kraken",
            "pet_moby_dick",
            "pet_megalodon"
        )
        val requiredClips = listOf(
            "idle",
            "walk",
            "run",
            "jump",
            "fly",
            "affection",
            "sleep",
            "eat",
            "special",
            "mischief",
            "build_snowman"
        )
        for (petId in petIds) {
            val petFile = listOf(
                File("src/main/assets/characters/$petId/$petId.json"),
                File("app/src/main/assets/characters/$petId/$petId.json")
            ).firstOrNull { it.isFile }
            assertNotNull(petFile, "$petId.json wajib tersedia di assets/characters/$petId/")

            val resolved = requireNotNull(petFile)
            val atlas = SpriteAtlasParser.parseCharacterAtlas(
                resolved.readText(Charsets.UTF_8),
                expectedId = petId
            )
            assertEquals(petId, atlas.id)
            assertEquals("sheet.png", atlas.image)
            assertEquals(32, atlas.frameWidth)
            assertEquals(32, atlas.frameHeight)
            assertEquals(8, atlas.columns)
            assertEquals(16, atlas.anchor.x)
            assertEquals(29, atlas.anchor.y)
            assertTrue(File(resolved.parentFile, atlas.image).isFile, "$petId/sheet.png wajib tersedia")
            assertTrue(File(resolved.parentFile, "icon.png").isFile, "$petId/icon.png wajib tersedia")
            for (clip in requiredClips) {
                assertTrue(atlas.animations.containsKey(clip), "$petId wajib punya klip '$clip'")
            }
            val uniqueFrames = atlas.animations.values.flatMap { it.frames }.toSet()
            assertEquals((0..31).toSet(), uniqueFrames, "$petId wajib memakai tepat 32 frame unik 0..31")
        }
    }
}
