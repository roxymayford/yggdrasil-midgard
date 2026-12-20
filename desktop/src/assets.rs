//! Loader aset game. Sumber aset SAMA dengan versi Android (`app/src/main/assets/`),
//! di-embed ke dalam `.exe` saat build release sehingga visual identik di kedua platform.

use std::collections::HashMap;

use eframe::egui::{self, ColorImage, TextureHandle, TextureOptions};
use rust_embed::RustEmbed;
use serde::Deserialize;

#[derive(RustEmbed)]
#[folder = "../app/src/main/assets/"]
#[include = "backgrounds/*"]
#[include = "characters/**/*"]
#[include = "props/**/*"]
#[include = "tiles/*"]
#[include = "ui/*"]
#[include = "fx/*"]
struct GameAssets;

fn read_bytes(path: &str) -> Result<Vec<u8>, String> {
    GameAssets::get(path)
        .map(|f| f.data.into_owned())
        .ok_or_else(|| format!("aset tidak ditemukan: {path}"))
}

fn read_json<T: for<'de> Deserialize<'de>>(path: &str) -> Result<T, String> {
    let bytes = read_bytes(path)?;
    serde_json::from_slice(&bytes).map_err(|e| format!("JSON {path} tidak valid: {e}"))
}

/// Tekstur pixel-art (nearest filtering = setara `FilterQuality.None` di Android).
pub struct Sheet {
    pub tex: TextureHandle,
    pub w: f32,
    pub h: f32,
}

fn load_sheet(ctx: &egui::Context, path: &str) -> Result<Sheet, String> {
    let bytes = read_bytes(path)?;
    let img = image::load_from_memory(&bytes)
        .map_err(|e| format!("PNG {path} gagal di-decode: {e}"))?
        .to_rgba8();
    let (w, h) = img.dimensions();
    let color = ColorImage::from_rgba_unmultiplied([w as usize, h as usize], img.as_raw());
    let tex = ctx.load_texture(path, color, TextureOptions::NEAREST);
    Ok(Sheet { tex, w: w as f32, h: h as f32 })
}

// ---------------------------------------------------------------- JSON schema

#[derive(Deserialize, Clone, Copy, Default)]
pub struct Point {
    pub x: f32,
    pub y: f32,
}

#[derive(Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct AnimClip {
    pub frames: Vec<u32>,
    #[serde(default)]
    pub durations_ms: Vec<u32>,
    #[serde(default = "default_true", rename = "loop")]
    pub looping: bool,
}

fn default_true() -> bool {
    true
}

impl AnimClip {
    /// Port `SpriteAtlasParser.resolveAnimationFrame`.
    pub fn frame_at(&self, elapsed_ms: u64) -> u32 {
        if self.frames.is_empty() {
            return 0;
        }
        let durs: Vec<u64> = (0..self.frames.len())
            .map(|i| *self.durations_ms.get(i).unwrap_or(&150) as u64)
            .map(|d| d.max(1))
            .collect();
        let total: u64 = durs.iter().sum();
        let mut t = if self.looping { elapsed_ms % total } else { elapsed_ms.min(total - 1) };
        for (i, d) in durs.iter().enumerate() {
            if t < *d {
                return self.frames[i];
            }
            t -= d;
        }
        *self.frames.last().unwrap()
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CharacterSpec {
    pub sheet: Option<String>,
    pub image: Option<String>,
    pub frame_width: f32,
    pub frame_height: f32,
    pub columns: u32,
    pub anchor: Point,
    pub animations: HashMap<String, AnimClip>,
}

pub struct CharacterAtlas {
    pub spec: CharacterSpec,
    pub sheet: Sheet,
    pub icon: Option<Sheet>,
}

impl CharacterAtlas {
    /// Pilih animasi dengan fallback ke `idle` lalu animasi pertama (seperti `selectAnimation`).
    pub fn clip(&self, name: &str) -> Option<&AnimClip> {
        self.spec
            .animations
            .get(name)
            .or_else(|| self.spec.animations.get("idle"))
            .or_else(|| self.spec.animations.values().next())
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TileEntry {
    pub index: Option<u32>,
    #[serde(default)]
    pub frames: Vec<u32>,
}

impl TileEntry {
    pub fn first_frame(&self) -> u32 {
        self.index.or_else(|| self.frames.first().copied()).unwrap_or(0)
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AutotileRule {
    pub mask_to_index: HashMap<String, u32>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PropEntry {
    pub frames: Vec<u32>,
    pub w: f32,
    pub h: f32,
    pub anchor: Point,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TilesSpec {
    pub tile_size: f32,
    pub columns: u32,
    pub tiles_sheet: String,
    pub props_sheet: String,
    pub tiles: HashMap<String, TileEntry>,
    #[serde(default)]
    pub autotile: HashMap<String, AutotileRule>,
    #[serde(default)]
    pub props: HashMap<String, PropEntry>,
}

impl TilesSpec {
    pub fn tile_index(&self, key: &str) -> u32 {
        self.tiles.get(key).map(|t| t.first_frame()).unwrap_or(0)
    }

    /// Port `resolveAutotileIndex`.
    pub fn autotile_index(&self, rule: &str, mask: u32, fallback_key: &str) -> u32 {
        self.autotile
            .get(rule)
            .and_then(|r| r.mask_to_index.get(&mask.to_string()).copied())
            .unwrap_or_else(|| self.tile_index(fallback_key))
    }
}

#[derive(Deserialize)]
pub struct ParallaxSpeeds {
    pub sky: f32,
    pub far: f32,
    pub near: f32,
}

#[derive(Deserialize)]
pub struct ZoneLayerFiles {
    pub sky: String,
    pub far: String,
    pub near: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BackgroundSpec {
    pub width: f32,
    pub height: f32,
    pub parallax_speeds: ParallaxSpeeds,
    pub zones: HashMap<String, ZoneLayerFiles>,
}

pub struct ZoneBackground {
    pub sky: Sheet,
    pub far: Sheet,
    pub near: Sheet,
}

pub struct Backgrounds {
    pub spec: BackgroundSpec,
    pub hell: ZoneBackground,
    pub earth: ZoneBackground,
    pub heaven: ZoneBackground,
}

pub struct Tileset {
    pub spec: TilesSpec,
    pub tiles: Sheet,
    pub props: Sheet,
}

/// Bundel seluruh aset dunia yang dimuat satu kali saat startup.
pub struct WorldAssets {
    pub backgrounds: Backgrounds,
    pub tileset: Tileset,
    #[allow(dead_code)]
    pub ui: UiAtlas,
    pub characters: HashMap<String, CharacterAtlas>,
    pub yggdrasil: CharacterAtlas,
    pub npc_nest: CharacterAtlas,
    pub npc_dining: CharacterAtlas,
    pub celestial_sun: CharacterAtlas,
    pub celestial_moon: CharacterAtlas,
}

#[derive(Deserialize, Clone, Copy, Debug)]
#[allow(dead_code)]
pub struct UiRect {
    pub x: f32,
    pub y: f32,
    pub w: f32,
    pub h: f32,
}

#[derive(Deserialize, Clone, Debug)]
#[allow(dead_code)]
pub struct UiButtonSpec {
    pub normal: UiRect,
    pub pressed: UiRect,
}

#[derive(Deserialize, Clone, Debug)]
#[allow(dead_code)]
pub struct UiSpec {
    pub image: String,
    #[serde(default)]
    pub buttons: HashMap<String, UiButtonSpec>,
}

#[allow(dead_code)]
pub struct UiAtlas {
    pub spec: UiSpec,
    pub sheet: Sheet,
}

fn load_character(ctx: &egui::Context, dir: &str, id: &str) -> Result<CharacterAtlas, String> {
    let spec: CharacterSpec = read_json(&format!("{dir}/{id}.json"))?;
    let file = spec
        .image
        .clone()
        .or_else(|| spec.sheet.clone())
        .unwrap_or_else(|| "sheet.png".into());
    let sheet = load_sheet(ctx, &format!("{dir}/{file}"))?;
    let icon = load_sheet(ctx, &format!("{dir}/icon.png")).ok();
    Ok(CharacterAtlas { spec, sheet, icon })
}

impl WorldAssets {
    pub fn load(ctx: &egui::Context) -> Result<Self, String> {
        let bg_spec: BackgroundSpec = read_json("backgrounds/backgrounds.json")?;
        let zone = |name: &str| -> Result<ZoneBackground, String> {
            let files = bg_spec
                .zones
                .get(name)
                .ok_or_else(|| format!("zona background {name} hilang"))?;
            Ok(ZoneBackground {
                sky: load_sheet(ctx, &format!("backgrounds/{}", files.sky))?,
                far: load_sheet(ctx, &format!("backgrounds/{}", files.far))?,
                near: load_sheet(ctx, &format!("backgrounds/{}", files.near))?,
            })
        };
        let hell = zone("hell")?;
        let earth = zone("earth")?;
        let heaven = zone("heaven")?;

        let tiles_spec: TilesSpec = read_json("tiles/tiles.json")?;
        let tiles = load_sheet(ctx, &format!("tiles/{}", tiles_spec.tiles_sheet))?;
        let props = load_sheet(ctx, &format!("tiles/{}", tiles_spec.props_sheet))?;
        let ui_spec: UiSpec = read_json("ui/ui.json")?;
        let ui_sheet = load_sheet(ctx, &format!("ui/{}", ui_spec.image))?;

        let mut characters = HashMap::new();
        for id in [
            "devil",
            "butler_npc",
            "sloth_bot",
            "greed_bot",
            "commander_bot",
            "gluttony_bot",
            "wrath_bot",
            "envy_bot",
            "lust_bot",
            "pride_bot",
            "bat_bot",
            "cat_bot",
            "dog_bot",
            "dragon_bot",
            "wild_dragon",
        ] {
            characters.insert(id.to_string(), load_character(ctx, &format!("characters/{id}"), id)?);
        }
        let yggdrasil = load_character(ctx, "props/yggdrasil", "yggdrasil")?;
        let npc_nest = load_character(ctx, "props/npc_nest", "npc_nest")?;
        let npc_dining = load_character(ctx, "props/npc_dining", "npc_dining")?;
        let celestial_sun = load_character(ctx, "props/celestial_sun", "celestial_sun")?;
        let celestial_moon = load_character(ctx, "props/celestial_moon", "celestial_moon")?;

        Ok(Self {
            backgrounds: Backgrounds { spec: bg_spec, hell, earth, heaven },
            tileset: Tileset { spec: tiles_spec, tiles, props },
            ui: UiAtlas { spec: ui_spec, sheet: ui_sheet },
            characters,
            yggdrasil,
            npc_nest,
            npc_dining,
            celestial_sun,
            celestial_moon,
        })
    }
}

/// Byte mentah PNG ikon launcher resmi aplikasi (`192x192`).
pub fn launcher_icon_png_bytes() -> &'static [u8] {
    include_bytes!("../../app/src/main/res/mipmap-xxxhdpi/ic_launcher.png")
}

/// Byte mentah font piksel *Pixelify Sans* dari aset resmi Android.
#[allow(dead_code)]
pub fn pixel_font_bytes() -> &'static [u8] {
    include_bytes!("../../app/src/main/res/font/pixelify_sans.ttf")
}

/// Byte mentah font UI *Plus Jakarta Sans Regular*.
pub fn jakarta_regular_bytes() -> &'static [u8] {
    include_bytes!("../assets/fonts/PlusJakartaSans-Regular.ttf")
}

/// Byte mentah font UI *Plus Jakarta Sans Medium*.
pub fn jakarta_medium_bytes() -> &'static [u8] {
    include_bytes!("../assets/fonts/PlusJakartaSans-Medium.ttf")
}

/// Byte mentah font UI *Plus Jakarta Sans SemiBold*.
pub fn jakarta_semibold_bytes() -> &'static [u8] {
    include_bytes!("../assets/fonts/PlusJakartaSans-SemiBold.ttf")
}

/// Byte mentah font UI *Plus Jakarta Sans Bold*.
pub fn jakarta_bold_bytes() -> &'static [u8] {
    include_bytes!("../assets/fonts/PlusJakartaSans-Bold.ttf")
}

/// Byte mentah font fallback *DejaVu Sans* (glik Unicode/panah lengkap).
pub fn dejavu_sans_bytes() -> &'static [u8] {
    include_bytes!("../assets/fonts/DejaVuSans.ttf")
}

/// Byte mentah font fallback monospace *DejaVu Sans Mono*.
pub fn dejavu_mono_bytes() -> &'static [u8] {
    include_bytes!("../assets/fonts/DejaVuSansMono.ttf")
}

/// Byte mentah font terminal & monospace *JetBrains Mono Regular*.
pub fn jetbrains_mono_bytes() -> &'static [u8] {
    include_bytes!("../assets/fonts/JetBrainsMono-Regular.ttf")
}

/// Byte mentah font terminal & monospace tebal *JetBrains Mono Bold*.
pub fn jetbrains_mono_bold_bytes() -> &'static [u8] {
    include_bytes!("../assets/fonts/JetBrainsMono-Bold.ttf")
}

/// Data RGBA ikon resmi aplikasi dari aset Android (`192x192`).
pub fn window_icon_rgba() -> Option<(Vec<u8>, u32, u32)> {
    let img = image::load_from_memory(launcher_icon_png_bytes()).ok()?.to_rgba8();
    let (w, h) = img.dimensions();
    Some((img.into_raw(), w, h))
}

/// Ikon window dari ikon resmi aplikasi.
pub fn window_icon() -> Option<egui::IconData> {
    let (rgba, width, height) = window_icon_rgba()?;
    Some(egui::IconData { rgba, width, height })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn assert_png_decodes(path: &str) {
        let bytes = read_bytes(path).unwrap_or_else(|e| panic!("{e}"));
        let img = image::load_from_memory(&bytes)
            .unwrap_or_else(|e| panic!("PNG {path} gagal decode: {e}"));
        assert!(img.width() > 0 && img.height() > 0);
    }

    #[test]
    fn embedded_android_assets_parse_and_decode() {
        let bg: BackgroundSpec = read_json("backgrounds/backgrounds.json").unwrap();
        for zone in ["hell", "earth", "heaven"] {
            let z = bg.zones.get(zone).expect("zone ada");
            assert_png_decodes(&format!("backgrounds/{}", z.sky));
            assert_png_decodes(&format!("backgrounds/{}", z.far));
            assert_png_decodes(&format!("backgrounds/{}", z.near));
        }

        let tiles: TilesSpec = read_json("tiles/tiles.json").unwrap();
        assert_png_decodes(&format!("tiles/{}", tiles.tiles_sheet));
        assert_png_decodes(&format!("tiles/{}", tiles.props_sheet));
        assert!(tiles.props.contains_key("white_door"));
        assert!(tiles.props.contains_key("earth_door"));
        assert!(tiles.props.contains_key("door"));
        assert!(tiles.props.contains_key("pearly_door"));

        let ui: UiSpec = read_json("ui/ui.json").unwrap();
        assert_png_decodes(&format!("ui/{}", ui.image));
        for btn in ["dpad_left", "dpad_right", "btn_jump", "btn_act"] {
            assert!(ui.buttons.contains_key(btn), "missing ui button {btn}");
        }
        assert!(!pixel_font_bytes().is_empty());
        assert!(!jakarta_regular_bytes().is_empty());
        assert!(!jakarta_medium_bytes().is_empty());
        assert!(!jakarta_semibold_bytes().is_empty());
        assert!(!jakarta_bold_bytes().is_empty());
        assert!(!jetbrains_mono_bytes().is_empty());
        assert!(!jetbrains_mono_bold_bytes().is_empty());
        assert!(!dejavu_sans_bytes().is_empty());
        assert!(!dejavu_mono_bytes().is_empty());
        assert!(!launcher_icon_png_bytes().is_empty());

        for (dir, id) in [
            ("characters/devil", "devil"),
            ("characters/butler_npc", "butler_npc"),
            ("characters/sloth_bot", "sloth_bot"),
            ("characters/greed_bot", "greed_bot"),
            ("characters/commander_bot", "commander_bot"),
            ("characters/gluttony_bot", "gluttony_bot"),
            ("characters/wrath_bot", "wrath_bot"),
            ("characters/envy_bot", "envy_bot"),
            ("characters/lust_bot", "lust_bot"),
            ("characters/pride_bot", "pride_bot"),
            ("characters/bat_bot", "bat_bot"),
            ("characters/cat_bot", "cat_bot"),
            ("characters/dog_bot", "dog_bot"),
            ("characters/dragon_bot", "dragon_bot"),
            ("characters/wild_dragon", "wild_dragon"),
            ("characters/fisherman_npc", "fisherman_npc"),
            ("props/yggdrasil", "yggdrasil"),
            ("props/npc_nest", "npc_nest"),
            ("props/npc_dining", "npc_dining"),
            ("props/bait_shop", "bait_shop"),
            ("props/celestial_sun", "celestial_sun"),
            ("props/celestial_moon", "celestial_moon"),
        ] {
            let spec: CharacterSpec = read_json(&format!("{dir}/{id}.json")).unwrap();
            let file = spec.image.clone().or(spec.sheet.clone()).unwrap_or_else(|| "sheet.png".into());
            assert_png_decodes(&format!("{dir}/{file}"));
            if dir.starts_with("characters/") {
                assert_png_decodes(&format!("{dir}/icon.png"));
            }
            if id == "devil" {
                for clip in ["shocked", "angry", "grossed", "happy"] {
                    let c = spec
                        .animations
                        .get(clip)
                        .unwrap_or_else(|| panic!("devil missing reaction clip {clip}"));
                    assert_eq!(c.frames.len(), 4, "devil {clip} must have 4 frames");
                    assert!(c.looping, "devil {clip} must loop");
                }
            }
            if matches!(id, "bat_bot" | "cat_bot" | "dog_bot" | "dragon_bot" | "wild_dragon") {
                let eat = spec.animations.get("eat").unwrap_or_else(|| panic!("{id} missing eat clip"));
                assert_eq!(eat.frames, vec![24, 25, 26, 27], "{id} eat frames mismatch");
                assert!(eat.looping, "{id} eat clip must loop");
                let mischief = spec
                    .animations
                    .get("mischief")
                    .unwrap_or_else(|| panic!("{id} missing mischief clip"));
                assert_eq!(mischief.frames, vec![28, 29, 30, 31], "{id} mischief frames mismatch");
                assert!(mischief.looping, "{id} mischief clip must loop");
                let affection = spec
                    .animations
                    .get("affection")
                    .unwrap_or_else(|| panic!("{id} missing affection clip"));
                assert_eq!(affection.frames, vec![32, 33, 34, 35], "{id} affection frames mismatch");
                assert!(affection.looping, "{id} affection clip must loop");
                let build_snowman = spec
                    .animations
                    .get("build_snowman")
                    .unwrap_or_else(|| panic!("{id} missing build_snowman clip"));
                assert_eq!(
                    build_snowman.frames,
                    vec![36, 37, 38, 39],
                    "{id} build_snowman frames mismatch"
                );
                assert!(build_snowman.looping, "{id} build_snowman clip must loop");
                assert!(spec.animations.contains_key("run"), "{id} missing run clip");
            }
        }
        assert!(window_icon().is_some());
    }
}
