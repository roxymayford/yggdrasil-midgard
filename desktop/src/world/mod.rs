//! Port 1:1 dari `ui/world/tile/*.kt` (TileType, TileMap, RealmLayout, WorldZone).

pub mod physics;
pub mod render;

pub const TILE_SIZE: i32 = 32;
pub const EARTH_RADIUS_TILES: i32 = 4;
pub const EARTH_WIDTH_TILES: i32 = EARTH_RADIUS_TILES * 2 + 1;
pub const BASE_HEIGHT_TILES: i32 = 24;
pub const BASE_BOOTH_CAPACITY: usize = 5;
pub const GROUND_SURFACE_ROW: i32 = 20;
pub const SUBSURFACE_ROW: i32 = 21;
pub const BEDROCK_START_ROW: i32 = 22;
pub const LOWER_BOOTH_ROW: i32 = 18;
pub const UPPER_BOOTH_ROW: i32 = 16;
pub const BOOTH_BAY_PITCH_TILES: i32 = 10;
pub const BOOTH_FLOOR_WIDTH_TILES: i32 = 9;
pub const SIDE_OUTER_MARGIN_TILES: i32 = 3;
pub const LAVA_PIT_WIDTH_TILES: i32 = 2;
const BASE_SIDE_BOOTHS: i32 = 3;
pub const PROXIMITY_RADIUS_PX: f32 = 56.0;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Collision {
    Solid,
    OneWay,
    None,
    HazardVisual,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum AutotileGroup {
    None,
    Obsidian,
    Earth,
    Cloud,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
#[repr(u8)]
pub enum TileType {
    Air,
    Bedrock,
    ObsidianTop,
    ObsidianBrick,
    Lava,
    BgWall,
    Sign,
    BoothTrim,
    GrassTop,
    Dirt,
    CloudTop,
    MarbleBrick,
    WorldLock,
    OneWayHell,
    OneWayCloud,
    Bush,
    Flower,
    SignHeaven,
    BoothTrimHeaven,
}

impl TileType {
    pub fn collision(self) -> Collision {
        use TileType::*;
        match self {
            Bedrock | ObsidianTop | ObsidianBrick | GrassTop | Dirt | CloudTop | MarbleBrick
            | WorldLock => Collision::Solid,
            OneWayHell | OneWayCloud => Collision::OneWay,
            Lava => Collision::HazardVisual,
            _ => Collision::None,
        }
    }

    pub fn autotile_group(self) -> AutotileGroup {
        use TileType::*;
        match self {
            ObsidianTop | ObsidianBrick => AutotileGroup::Obsidian,
            GrassTop | Dirt => AutotileGroup::Earth,
            CloudTop | MarbleBrick => AutotileGroup::Cloud,
            _ => AutotileGroup::None,
        }
    }

    /// Nama entri di `tiles.json` (mapping `TileMapRenderer.tileKeyFor`).
    pub fn atlas_key(self) -> Option<&'static str> {
        use TileType::*;
        Some(match self {
            Bedrock => "bedrock",
            ObsidianTop => "obsidian_top",
            ObsidianBrick => "obsidian_brick",
            Dirt => "dirt",
            GrassTop => "grass_top",
            CloudTop => "cloud_top",
            MarbleBrick => "marble_brick",
            WorldLock => "world_lock",
            OneWayHell => "oneway_hell",
            OneWayCloud => "oneway_cloud",
            BgWall => "bg_wall",
            Sign => "sign",
            SignHeaven => "sign_heaven",
            BoothTrim => "booth_trim",
            BoothTrimHeaven => "booth_trim_heaven",
            Bush => "earth_bush",
            Flower => "earth_flower",
            Lava => "lava",
            Air => return None,
        })
    }
}

pub const MASK_N: u32 = 1;
pub const MASK_E: u32 = 2;
pub const MASK_S: u32 = 4;
pub const MASK_W: u32 = 8;

pub struct TileMap {
    pub width: i32,
    pub height: i32,
    pub tile_size: i32,
    fg: Vec<TileType>,
    bg: Vec<TileType>,
}

impl TileMap {
    fn new(width: i32, height: i32) -> Self {
        let n = (width * height) as usize;
        Self { width, height, tile_size: TILE_SIZE, fg: vec![TileType::Air; n], bg: vec![TileType::Air; n] }
    }

    pub fn world_w(&self) -> f32 {
        (self.width * self.tile_size) as f32
    }
    pub fn world_h(&self) -> f32 {
        (self.height * self.tile_size) as f32
    }
    pub fn in_bounds(&self, x: i32, y: i32) -> bool {
        x >= 0 && y >= 0 && x < self.width && y < self.height
    }
    pub fn tile_at(&self, x: i32, y: i32) -> TileType {
        if self.in_bounds(x, y) { self.fg[(y * self.width + x) as usize] } else { TileType::Air }
    }
    pub fn bg_at(&self, x: i32, y: i32) -> TileType {
        if self.in_bounds(x, y) { self.bg[(y * self.width + x) as usize] } else { TileType::Air }
    }
    pub fn is_solid(&self, x: i32, y: i32) -> bool {
        self.tile_at(x, y).collision() == Collision::Solid
    }
    pub fn is_one_way(&self, x: i32, y: i32) -> bool {
        self.tile_at(x, y).collision() == Collision::OneWay
    }

    pub fn cardinal_mask(&self, x: i32, y: i32) -> u32 {
        let group = self.tile_at(x, y).autotile_group();
        if group == AutotileGroup::None {
            return 0;
        }
        let same = |nx: i32, ny: i32| {
            if !self.in_bounds(nx, ny) {
                return false;
            }
            let n = self.tile_at(nx, ny);
            n.autotile_group() == group || (group != AutotileGroup::Cloud && n == TileType::Bedrock)
        };
        let mut m = 0;
        if same(x, y - 1) { m |= MASK_N; }
        if same(x + 1, y) { m |= MASK_E; }
        if same(x, y + 1) { m |= MASK_S; }
        if same(x - 1, y) { m |= MASK_W; }
        m
    }

    fn set(&mut self, x: i32, y: i32, t: TileType) {
        if self.in_bounds(x, y) {
            let i = (y * self.width + x) as usize;
            self.fg[i] = t;
        }
    }

    fn fill(&mut self, x0: i32, y0: i32, x1: i32, y1: i32, t: TileType) {
        let (sx, ex) = (x0.clamp(0, self.width - 1), x1.clamp(0, self.width - 1));
        let (sy, ey) = (y0.clamp(0, self.height - 1), y1.clamp(0, self.height - 1));
        for y in sy..=ey {
            for x in sx..=ex {
                self.fg[(y * self.width + x) as usize] = t;
            }
        }
    }

    fn fill_bg(&mut self, x0: i32, y0: i32, x1: i32, y1: i32, t: TileType) {
        let (sx, ex) = (x0.clamp(0, self.width - 1), x1.clamp(0, self.width - 1));
        let (sy, ey) = (y0.clamp(0, self.height - 1), y1.clamp(0, self.height - 1));
        for y in sy..=ey {
            for x in sx..=ex {
                self.bg[(y * self.width + x) as usize] = t;
            }
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Zone {
    Hell,
    Earth,
    Heaven,
}

impl Zone {
    pub fn hud_label(self) -> &'static str {
        match self {
            Zone::Hell => "HELL · NERAKA",
            Zone::Earth => "EARTH · BUMI",
            Zone::Heaven => "HEAVEN · SURGA",
        }
    }
    pub fn accent(self) -> eframe::egui::Color32 {
        use eframe::egui::Color32;
        match self {
            Zone::Hell => Color32::from_rgb(0xFF, 0x6A, 0x1A),
            Zone::Earth => Color32::from_rgb(0x7B, 0xF0, 0x8C),
            Zone::Heaven => Color32::from_rgb(0xFF, 0xC8, 0x2E),
        }
    }
}

#[derive(Clone, Copy)]
pub struct ZoneBounds {
    pub hell_end_tile_x: i32,
    pub heaven_start_tile_x: i32,
}

impl ZoneBounds {
    pub fn hell_end_world_x(&self) -> f32 {
        ((self.hell_end_tile_x + 1) * TILE_SIZE) as f32
    }
    pub fn heaven_start_world_x(&self) -> f32 {
        (self.heaven_start_tile_x * TILE_SIZE) as f32
    }
    pub fn zone_at_world_x(&self, wx: f32) -> Zone {
        let tx = (wx / TILE_SIZE as f32).floor() as i32;
        if tx <= self.hell_end_tile_x {
            Zone::Hell
        } else if tx >= self.heaven_start_tile_x {
            Zone::Heaven
        } else {
            Zone::Earth
        }
    }
}

pub struct BoothSlot {
    pub x: f32,
    pub y: f32,
    pub door_x: f32,
    pub door_y: f32,
    pub title: String,
    pub zone: Zone,
}

pub struct TorchAnchor {
    pub x: f32,
    pub y: f32,
    pub zone: Zone,
}

pub struct RealmWorld {
    pub map: TileMap,
    pub zones: ZoneBounds,
    pub booths: Vec<BoothSlot>,
    pub torches: Vec<TorchAnchor>,
    pub spawn_x: f32,
    pub spawn_y: f32,
    pub butler_x: f32,
    pub yggdrasil_x: f32,
    pub lava_tiles: Vec<(i32, i32)>,
}

fn booth_title(i: usize) -> String {
    match i {
        0 => "SLOTH BOOTH".into(),
        1 => "GREED BOOTH".into(),
        2 => "SYSTEM BOOTH".into(),
        3 => "FORGE BOOTH".into(),
        4 => "VAULT BOOTH".into(),
        _ => format!("BOOTH #{}", i + 1),
    }
}

impl RealmWorld {
    /// Port `RealmLayout.build(agentCount)`.
    pub fn build(agent_count: usize) -> Self {
        use TileType::*;
        let booth_count = BASE_BOOTH_CAPACITY.max(agent_count);
        let hell_booths = booth_count.div_ceil(2) as i32;
        let heaven_booths = (booth_count / 2) as i32;
        let side_booths = BASE_SIDE_BOOTHS.max(hell_booths).max(heaven_booths);

        let side_width = SIDE_OUTER_MARGIN_TILES + side_booths * BOOTH_BAY_PITCH_TILES;
        let width = side_width * 2 + EARTH_WIDTH_TILES;
        let height = BASE_HEIGHT_TILES;
        let center = side_width + EARTH_RADIUS_TILES;
        let hell_end = center - EARTH_RADIUS_TILES - 1;
        let heaven_start = center + EARTH_RADIUS_TILES + 1;

        let mut m = TileMap::new(width, height);
        m.fill(0, 0, 0, GROUND_SURFACE_ROW, ObsidianBrick);
        m.fill(width - 1, 0, width - 1, GROUND_SURFACE_ROW, MarbleBrick);
        m.fill(0, BEDROCK_START_ROW, width - 1, height - 1, Bedrock);

        // Neraka
        m.fill(1, GROUND_SURFACE_ROW, hell_end, GROUND_SURFACE_ROW, ObsidianTop);
        m.fill(0, SUBSURFACE_ROW, hell_end, SUBSURFACE_ROW, ObsidianBrick);
        let lava_start = hell_end - 2;
        m.fill(lava_start, GROUND_SURFACE_ROW, lava_start + LAVA_PIT_WIDTH_TILES - 1, GROUND_SURFACE_ROW, Lava);

        // Bumi
        let earth_start = center - EARTH_RADIUS_TILES;
        let earth_end = center + EARTH_RADIUS_TILES;
        m.fill(earth_start, GROUND_SURFACE_ROW, earth_end, GROUND_SURFACE_ROW, GrassTop);
        m.fill(earth_start, SUBSURFACE_ROW, earth_end, SUBSURFACE_ROW, Dirt);
        m.set(center, GROUND_SURFACE_ROW, Bedrock);
        m.set(center, GROUND_SURFACE_ROW - 2, WorldLock);
        m.set(center - 1, GROUND_SURFACE_ROW - 1, Flower);
        m.set(earth_end - 1, GROUND_SURFACE_ROW - 1, Flower);
        m.set(earth_end, GROUND_SURFACE_ROW - 1, Bush);

        // Surga
        m.fill(heaven_start, GROUND_SURFACE_ROW, width - 2, GROUND_SURFACE_ROW, CloudTop);
        m.fill(heaven_start, SUBSURFACE_ROW, width - 1, SUBSURFACE_ROW, MarbleBrick);

        let ts = TILE_SIZE as f32;
        let mut torches = vec![
            TorchAnchor { x: (lava_start - 1) as f32 * ts + 16.0, y: (GROUND_SURFACE_ROW - 1) as f32 * ts + 12.0, zone: Zone::Hell },
            TorchAnchor { x: (heaven_start + 1) as f32 * ts + 16.0, y: (GROUND_SURFACE_ROW - 1) as f32 * ts + 12.0, zone: Zone::Heaven },
        ];

        let mut booths = Vec::with_capacity(booth_count);
        let (mut hell_idx, mut heaven_idx) = (0i32, 0i32);
        for index in 0..booth_count {
            let is_hell = index % 2 == 0;
            let side_idx = if is_hell { hell_idx += 1; hell_idx - 1 } else { heaven_idx += 1; heaven_idx - 1 };
            let zone = if is_hell { Zone::Hell } else { Zone::Heaven };
            let floor_row = if side_idx % 2 == 0 { LOWER_BOOTH_ROW } else { UPPER_BOOTH_ROW };
            let bay_left = if is_hell {
                (hell_end - 3) - side_idx * BOOTH_BAY_PITCH_TILES - (BOOTH_BAY_PITCH_TILES - 1)
            } else {
                (heaven_start + 2) + side_idx * BOOTH_BAY_PITCH_TILES
            };
            let p0 = bay_left + 1;
            let p1 = p0 + BOOTH_FLOOR_WIDTH_TILES - 1;
            let (plat, trim, sign) = if is_hell { (OneWayHell, BoothTrim, Sign) } else { (OneWayCloud, BoothTrimHeaven, SignHeaven) };
            m.fill(p0, floor_row, p1, floor_row, plat);
            m.set(p0, floor_row - 1, trim);
            m.set(p1, floor_row - 1, trim);
            if is_hell {
                m.fill_bg(p0 + 1, floor_row - 3, p1 - 1, floor_row - 1, BgWall);
            }
            let door_tx = bay_left + 2;
            let sign_tx = bay_left + 3;
            let bot_tx = bay_left + 5;
            m.set(sign_tx, floor_row - 1, sign);
            let floor_y = floor_row as f32 * ts;
            torches.push(TorchAnchor { x: (p1 - 1) as f32 * ts + 16.0, y: (floor_row - 2) as f32 * ts + 16.0, zone });
            booths.push(BoothSlot {
                x: bot_tx as f32 * ts + 16.0,
                y: floor_y,
                door_x: door_tx as f32 * ts + 16.0,
                door_y: floor_y,
                title: booth_title(index),
                zone,
            });
        }

        let mut lava_tiles = Vec::new();
        for y in 0..height {
            for x in 0..width {
                if m.tile_at(x, y) == Lava {
                    lava_tiles.push((x, y));
                }
            }
        }

        let spawn_x = center as f32 * ts + 16.0;
        Self {
            map: m,
            zones: ZoneBounds { hell_end_tile_x: hell_end, heaven_start_tile_x: heaven_start },
            booths,
            torches,
            spawn_x,
            spawn_y: GROUND_SURFACE_ROW as f32 * ts,
            butler_x: (center + 2) as f32 * ts + 16.0,
            yggdrasil_x: (center - 3) as f32 * ts + 16.0,
            lava_tiles,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn default_world_matches_android_spawn() {
        let w = RealmWorld::build(5);
        // DEFAULT_SPAWN_X = (3 + 3*10 + 4) * 32 + 16
        assert_eq!(w.spawn_x, 37.0 * 32.0 + 16.0);
        assert_eq!(w.spawn_y, 640.0);
        assert_eq!(w.booths.len(), 5);
        assert_eq!(w.map.width, 75);
        assert!(w.map.is_solid(37, GROUND_SURFACE_ROW));
    }
}
