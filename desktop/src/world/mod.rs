//! Port 1:1 dari `ui/world/tile/*.kt` dan `AmbientAnimalNpcController.kt`
//! (TileType, TileMap, RealmLayout, WorldZone, dan jadwal harian hewan NPC).

pub mod physics;
pub mod render;

pub const TILE_SIZE: i32 = 32;
pub const EARTH_RADIUS_TILES: i32 = 23;
pub const EARTH_WIDTH_TILES: i32 = EARTH_RADIUS_TILES * 2 + 1;
pub const EARTH_BASE_BOOTH_COUNT: usize = 2;
pub const BASE_HEIGHT_TILES: i32 = 24;
pub const BASE_BOOTH_CAPACITY: usize = 12;
pub const GROUND_SURFACE_ROW: i32 = 20;
pub const SUBSURFACE_ROW: i32 = 21;
pub const BEDROCK_START_ROW: i32 = 22;
pub const LOWER_BOOTH_ROW: i32 = 18;
pub const UPPER_BOOTH_ROW: i32 = 16;
pub const BOOTH_BAY_PITCH_TILES: i32 = 8;
pub const BOOTH_FLOOR_WIDTH_TILES: i32 = 7;
pub const SIDE_OUTER_MARGIN_TILES: i32 = 2;
pub const SIDE_INNER_MARGIN_TILES: i32 = 5;
pub const LAVA_PIT_WIDTH_TILES: i32 = 2;
const BASE_SIDE_BOOTHS: i32 = 5;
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
    OneWayPlatform,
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
            OneWayPlatform | OneWayHell | OneWayCloud => Collision::OneWay,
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
            OneWayPlatform => "platform_oneway",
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
    pub nest_x: f32,
    pub dining_x: f32,
    pub lava_tiles: Vec<(i32, i32)>,
}

fn booth_title(i: usize) -> String {
    match i {
        0 => "SLOTH BOOTH".into(),
        1 => "GREED BOOTH".into(),
        2 => "SYSTEM BOOTH".into(),
        3 => "FORGE BOOTH".into(),
        4 => "HELL BOOTH".into(),
        5 => "HEAVEN BOOTH".into(),
        _ => format!("BOOTH #{}", i + 1),
    }
}

impl RealmWorld {
    /// Port 1:1 `RealmLayout.build(agentCount)` dengan zona Bumi 47 ubin berisi 2 bilik kanan + Sanctuary Nest & Dining.
    pub fn build(agent_count: usize) -> Self {
        use TileType::*;
        let booth_count = BASE_BOOTH_CAPACITY.max(agent_count);
        let overflow = booth_count.saturating_sub(EARTH_BASE_BOOTH_COUNT);
        let hell_booths = overflow.div_ceil(2) as i32;
        let heaven_booths = (overflow / 2) as i32;
        let side_booths = BASE_SIDE_BOOTHS.max(hell_booths).max(heaven_booths);

        let side_width = SIDE_OUTER_MARGIN_TILES + SIDE_INNER_MARGIN_TILES + side_booths * BOOTH_BAY_PITCH_TILES;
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
        m.set(earth_start, GROUND_SURFACE_ROW - 1, Bush);
        m.set(earth_start + 1, GROUND_SURFACE_ROW - 1, Flower);
        m.set(earth_end - 1, GROUND_SURFACE_ROW - 1, Flower);
        m.set(earth_end, GROUND_SURFACE_ROW - 1, Bush);

        // Surga
        m.fill(heaven_start, GROUND_SURFACE_ROW, width - 2, GROUND_SURFACE_ROW, CloudTop);
        m.fill(heaven_start, SUBSURFACE_ROW, width - 1, SUBSURFACE_ROW, MarbleBrick);

        let ts = TILE_SIZE as f32;
        let mut torches = vec![
            TorchAnchor { x: (lava_start - 1) as f32 * ts + 16.0, y: (GROUND_SURFACE_ROW - 1) as f32 * ts + 12.0, zone: Zone::Hell },
            TorchAnchor { x: (heaven_start + 1) as f32 * ts + 16.0, y: (GROUND_SURFACE_ROW - 1) as f32 * ts + 12.0, zone: Zone::Heaven },
            TorchAnchor { x: (center - 15) as f32 * ts + 16.0, y: (GROUND_SURFACE_ROW - 1) as f32 * ts + 12.0, zone: Zone::Earth },
            TorchAnchor { x: (center - 8) as f32 * ts + 16.0, y: (GROUND_SURFACE_ROW - 1) as f32 * ts + 12.0, zone: Zone::Earth },
            TorchAnchor { x: (center - 2) as f32 * ts + 16.0, y: (GROUND_SURFACE_ROW - 1) as f32 * ts + 12.0, zone: Zone::Earth },
            TorchAnchor { x: (center + 3) as f32 * ts + 16.0, y: (GROUND_SURFACE_ROW - 1) as f32 * ts + 12.0, zone: Zone::Earth },
        ];

        let mut booths = Vec::with_capacity(booth_count);
        let (mut hell_idx, mut heaven_idx) = (0i32, 0i32);
        for index in 0..booth_count {
            let (zone, floor_row, bay_left) = if index < EARTH_BASE_BOOTH_COUNT {
                let row = if index == 0 { LOWER_BOOTH_ROW } else { UPPER_BOOTH_ROW };
                let left = if index == 0 { center + 4 } else { center + 12 };
                (Zone::Earth, row, left)
            } else {
                let overflow_idx = index - EARTH_BASE_BOOTH_COUNT;
                let is_hell = overflow_idx.is_multiple_of(2);
                let side_idx = if is_hell {
                    hell_idx += 1;
                    hell_idx - 1
                } else {
                    heaven_idx += 1;
                    heaven_idx - 1
                };
                let z = if is_hell { Zone::Hell } else { Zone::Heaven };
                let row = if side_idx % 2 == 0 { LOWER_BOOTH_ROW } else { UPPER_BOOTH_ROW };
                let left = if is_hell {
                    (hell_end - SIDE_INNER_MARGIN_TILES) - side_idx * BOOTH_BAY_PITCH_TILES - (BOOTH_BAY_PITCH_TILES - 1)
                } else {
                    (heaven_start + SIDE_INNER_MARGIN_TILES - 1) + side_idx * BOOTH_BAY_PITCH_TILES
                };
                (z, row, left)
            };

            let p0 = bay_left + 1;
            let p1 = p0 + BOOTH_FLOOR_WIDTH_TILES - 1;
            let (plat, left_trim, right_trim, sign) = match zone {
                Zone::Earth => (OneWayPlatform, Flower, Bush, Sign),
                Zone::Hell => (OneWayHell, BoothTrim, BoothTrim, Sign),
                Zone::Heaven => (OneWayCloud, BoothTrimHeaven, BoothTrimHeaven, SignHeaven),
            };
            m.fill(p0, floor_row, p1, floor_row, plat);
            m.set(p0, floor_row - 1, left_trim);
            m.set(p1, floor_row - 1, right_trim);
            if zone == Zone::Hell {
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
            butler_x: spawn_x - 48.0,
            yggdrasil_x: (center - 4) as f32 * ts + 16.0,
            nest_x: (center - 11) as f32 * ts + 16.0,
            dining_x: (center - 18) as f32 * ts + 16.0,
            lava_tiles,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub enum AmbientAnimalState {
    Idle,
    Walk,
    Run,
    Jump,
    Fly,
    Special,
    Sleep,
    Eat,
    Mischief,
    Affection,
    #[allow(dead_code)]
    BuildSnowman,
}

impl AmbientAnimalState {
    pub const fn clip_name(self) -> &'static str {
        match self {
            Self::Idle => "idle",
            Self::Walk => "walk",
            Self::Run => "run",
            Self::Jump => "jump",
            Self::Fly => "fly",
            Self::Special => "special",
            Self::Sleep => "sleep",
            Self::Eat => "eat",
            Self::Mischief => "mischief",
            Self::Affection => "affection",
            Self::BuildSnowman => "build_snowman",
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum AmbientSchedulePhase {
    FreeRoam,
    NestSleep,
    MorningMeal,
}

pub const SECONDS_PER_DAY: f32 = 86_400.0;
pub const NEST_SLEEP_START_SEC: f32 = 23.0 * 3_600.0;
pub const MORNING_MEAL_START_SEC: f32 = 6.0 * 3_600.0;
pub const MORNING_MEAL_END_SEC: f32 = 6.5 * 3_600.0;
#[cfg(test)]
pub const DEFAULT_DAYTIME_SECONDS: f32 = 12.0 * 3_600.0;

pub fn schedule_phase_for(day_seconds: f32) -> AmbientSchedulePhase {
    let wrapped = day_seconds.rem_euclid(SECONDS_PER_DAY);
    if wrapped >= NEST_SLEEP_START_SEC || wrapped < MORNING_MEAL_START_SEC {
        AmbientSchedulePhase::NestSleep
    } else if wrapped < MORNING_MEAL_END_SEC {
        AmbientSchedulePhase::MorningMeal
    } else {
        AmbientSchedulePhase::FreeRoam
    }
}

const DRAGON_ROUTINE: &[AmbientAnimalState] = &[
    AmbientAnimalState::Walk,
    AmbientAnimalState::Idle,
    AmbientAnimalState::Run,
    AmbientAnimalState::Jump,
    AmbientAnimalState::Fly,
    AmbientAnimalState::Special,
    AmbientAnimalState::Walk,
    AmbientAnimalState::Sleep,
];

const GROUND_PET_ROUTINE: &[AmbientAnimalState] = &[
    AmbientAnimalState::Walk,
    AmbientAnimalState::Idle,
    AmbientAnimalState::Run,
    AmbientAnimalState::Special,
    AmbientAnimalState::Walk,
    AmbientAnimalState::Sleep,
];

const BAT_ROUTINE: &[AmbientAnimalState] = &[
    AmbientAnimalState::Walk,
    AmbientAnimalState::Fly,
    AmbientAnimalState::Idle,
    AmbientAnimalState::Special,
    AmbientAnimalState::Sleep,
];

#[derive(Clone, Debug)]
pub struct AmbientAnimalNpc {
    pub sprite_id: &'static str,
    pub is_flying: bool,
    pub can_soar: bool,
    pub x: f32,
    pub y: f32,
    pub base_y: f32,
    pub min_x: f32,
    pub max_x: f32,
    pub move_speed: f32,
    pub bob_amp: f32,
    pub bob_freq: f32,
    pub phase: f32,
    pub facing_right: bool,
    pub behavior: AmbientAnimalState,
    pub state_duration_sec: f32,
    pub state_remaining_sec: f32,
    pub nest_spot_x: f32,
    pub nest_spot_y: f32,
    pub nest_facing_right: bool,
    pub dining_spot_x: f32,
    pub dining_spot_y: f32,
    pub dining_facing_right: bool,
    pub lava_left_x: f32,
    pub lava_right_x: f32,
    pub anim_elapsed_ms: u64,
    routine_step: usize,
    routine_cycle: u32,
    slot_seed: u32,
    pub active_schedule_phase: AmbientSchedulePhase,
    pub settled_in_schedule_spot: bool,
    returning_to_free_roam: bool,
    pub can_climb_platforms: bool,
    pub surface_y: f32,
    pub vy: f32,
    pub controlled_by_interaction: bool,
    platform_jump_cooldown_sec: f32,
    platform_stay_remaining_sec: f32,
    dropping_from_platform: bool,
    drop_ignore_platform_y: f32,
}

const PET_PLATFORM_JUMP_VELOCITY: f32 = -410.0;
const PET_PLATFORM_GRAVITY: f32 = 1040.0;
const PET_MAX_FALL_SPEED: f32 = 420.0;
const PET_PLATFORM_JUMP_HORIZ_MULT: f32 = 1.65;

fn step_scalar(current: f32, target: f32, max_delta: f32) -> f32 {
    let diff = target - current;
    if diff.abs() <= max_delta {
        target
    } else if diff > 0.0 {
        current + max_delta
    } else {
        current - max_delta
    }
}

fn has_one_way_tile_at_world(tile_map: &TileMap, world_x: f32, platform_top_y: f32) -> bool {
    let tile_size = tile_map.tile_size as f32;
    let tx = ((world_x / tile_size) as i32).clamp(0, tile_map.width - 1);
    let row = (platform_top_y / tile_size) as i32;
    tile_map.is_one_way(tx, row)
}

fn find_landing_one_way_y(tile_map: &TileMap, world_x: f32, prev_y: f32, next_y: f32) -> Option<f32> {
    let tile_size = tile_map.tile_size as f32;
    let tx = ((world_x / tile_size) as i32).clamp(0, tile_map.width - 1);
    let start_row = (((prev_y - 4.0) / tile_size) as i32).clamp(0, tile_map.height - 1);
    let end_row = (((next_y + 2.0) / tile_size) as i32).clamp(0, tile_map.height - 1);
    for row in start_row..=end_row {
        if !tile_map.is_one_way(tx, row) {
            continue;
        }
        let plat_top = row as f32 * tile_size;
        if prev_y <= plat_top + 6.0 && next_y >= plat_top {
            return Some(plat_top);
        }
    }
    None
}

impl AmbientAnimalNpc {
    pub fn anim_name(&self) -> &'static str {
        self.behavior.clip_name()
    }

    pub fn is_airborne(&self) -> bool {
        if self.settled_in_schedule_spot && self.behavior == AmbientAnimalState::Sleep {
            false
        } else if self.controlled_by_interaction || self.is_flying {
            self.is_flying
        } else if self.can_climb_platforms {
            self.y < self.surface_y - 2.5
        } else {
            self.y < self.base_y - 2.5
        }
    }

    #[cfg(test)]
    pub fn step(&mut self, dt_sec: f32, elapsed_sec: f32) {
        self.step_with_schedule_and_map(dt_sec, elapsed_sec, AmbientSchedulePhase::FreeRoam, None);
    }

    #[cfg(test)]
    pub fn step_with_schedule(
        &mut self,
        dt_sec: f32,
        elapsed_sec: f32,
        schedule_phase: AmbientSchedulePhase,
    ) {
        self.step_with_schedule_and_map(dt_sec, elapsed_sec, schedule_phase, None);
    }

    pub fn step_with_schedule_and_map(
        &mut self,
        dt_sec: f32,
        elapsed_sec: f32,
        schedule_phase: AmbientSchedulePhase,
        tile_map: Option<&TileMap>,
    ) {
        if dt_sec <= 0.0 {
            return;
        }
        let dt = dt_sec.min(0.1);
        self.anim_elapsed_ms = self.anim_elapsed_ms.saturating_add(((dt * 1000.0) as u64).max(1));

        if self.controlled_by_interaction {
            return;
        }

        if schedule_phase != self.active_schedule_phase {
            let prev_phase = self.active_schedule_phase;
            self.active_schedule_phase = schedule_phase;
            self.settled_in_schedule_spot = false;
            self.returning_to_free_roam =
                schedule_phase == AmbientSchedulePhase::FreeRoam && prev_phase != AmbientSchedulePhase::FreeRoam;
            if schedule_phase != AmbientSchedulePhase::FreeRoam && self.can_climb_platforms {
                self.surface_y = self.base_y;
                self.dropping_from_platform = self.y < self.base_y - 2.0;
                self.drop_ignore_platform_y = -1.0;
            }
        }

        match schedule_phase {
            AmbientSchedulePhase::NestSleep => {
                self.step_commute_or_settle(
                    dt,
                    elapsed_sec,
                    self.nest_spot_x,
                    self.nest_spot_y,
                    self.nest_facing_right,
                    AmbientAnimalState::Sleep,
                    false,
                );
            }
            AmbientSchedulePhase::MorningMeal => {
                self.step_commute_or_settle(
                    dt,
                    elapsed_sec,
                    self.dining_spot_x,
                    self.dining_spot_y,
                    self.dining_facing_right,
                    AmbientAnimalState::Eat,
                    true,
                );
            }
            AmbientSchedulePhase::FreeRoam => {
                if self.returning_to_free_roam {
                    self.step_free_roam_return(dt);
                } else {
                    self.step_daytime_routine(dt, elapsed_sec, tile_map);
                }
            }
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn step_commute_or_settle(
        &mut self,
        dt: f32,
        elapsed_sec: f32,
        target_x: f32,
        target_y: f32,
        target_facing_right: bool,
        settled_state: AmbientAnimalState,
        eat_bob: bool,
    ) {
        let dx = target_x - self.x;
        let dist_x = dx.abs();
        let dist_y = (target_y - self.y).abs();

        if self.settled_in_schedule_spot || (dist_x <= 2.5 && dist_y <= 2.5) {
            self.x = target_x;
            self.facing_right = target_facing_right;
            self.settled_in_schedule_spot = true;
            self.switch_clip_if_needed(settled_state);
            self.y = if eat_bob {
                self.compute_eat_bob_y(target_y, elapsed_sec)
            } else {
                target_y
            };
            return;
        }

        self.settled_in_schedule_spot = false;
        if dist_x > 0.5 {
            self.facing_right = dx >= 0.0;
        }
        self.move_towards_target(dt, target_x, target_y);
    }

    fn step_free_roam_return(&mut self, dt: f32) {
        let mid = (self.min_x + self.max_x) * 0.5;
        let safe_left = (self.min_x + 24.0).min(mid);
        let safe_right = (self.max_x - 24.0).max(mid);
        let target_home_x = self.x.clamp(safe_left, safe_right);
        let dx = target_home_x - self.x;
        let dist_x = dx.abs();
        let dist_y = (self.base_y - self.y).abs();

        let arrived = dist_x <= 2.5 && (dist_y <= 2.5 || (self.is_flying && dist_y <= self.bob_amp + 2.0));
        if arrived {
            self.x = self.x.clamp(self.min_x, self.max_x);
            self.y = self.base_y;
            self.surface_y = self.base_y;
            self.vy = 0.0;
            self.dropping_from_platform = false;
            self.returning_to_free_roam = false;
            self.settled_in_schedule_spot = false;
            self.routine_step = 0;
            self.ensure_clear_direction();
            let dur = self.duration_for(AmbientAnimalState::Walk);
            self.enter_state(AmbientAnimalState::Walk, dur);
            return;
        }

        if dist_x > 0.5 {
            self.facing_right = dx >= 0.0;
        }
        self.move_towards_target(dt, target_home_x, self.base_y);
    }

    fn move_towards_target(&mut self, dt: f32, target_x: f32, target_y: f32) {
        let dist_x = (target_x - self.x).abs();
        let near_or_crossing_lava = self.crosses_lava_range(self.x, target_x);
        let awaiting_lava_ascent = !self.is_flying
            && self.can_soar
            && near_or_crossing_lava
            && self.is_close_to_lava(self.x)
            && self.y > self.base_y - 36.0;

        if self.is_flying {
            self.switch_clip_if_needed(AmbientAnimalState::Fly);
            let speed = (self.move_speed * 1.85).max(72.0);
            if !awaiting_lava_ascent {
                self.x = step_scalar(self.x, target_x, speed * dt);
            }
            let desired_y = if dist_x > 120.0 { self.base_y } else { target_y };
            self.y = step_scalar(self.y, desired_y, 95.0 * dt);
        } else if self.can_soar {
            let must_stay_airborne = near_or_crossing_lava && self.is_close_to_lava(self.x);
            let should_fly = must_stay_airborne
                || ((dist_x > 270.0 || near_or_crossing_lava) && dist_x > 72.0)
                || (self.y < self.base_y - 10.0 && dist_x > 72.0);
            if should_fly {
                self.switch_clip_if_needed(AmbientAnimalState::Fly);
                let speed = (self.move_speed * 2.45).max(84.0);
                if !awaiting_lava_ascent {
                    self.x = step_scalar(self.x, target_x, speed * dt);
                }
                self.y = step_scalar(self.y, self.base_y - 56.0, 110.0 * dt);
            } else {
                self.switch_clip_if_needed(AmbientAnimalState::Walk);
                let speed = (self.move_speed * 1.65).max(52.0);
                if !awaiting_lava_ascent {
                    self.x = step_scalar(self.x, target_x, speed * dt);
                }
                self.y = step_scalar(self.y, target_y, 110.0 * dt);
            }
        } else {
            let clip = if self.y < target_y - 3.0 {
                AmbientAnimalState::Jump
            } else if dist_x > 150.0 {
                AmbientAnimalState::Run
            } else {
                AmbientAnimalState::Walk
            };
            self.switch_clip_if_needed(clip);
            let speed = (self.move_speed * 1.80).max(54.0);
            self.x = step_scalar(self.x, target_x, speed * dt);
            if self.dropping_from_platform || self.y < target_y - 1.0 {
                self.vy += PET_PLATFORM_GRAVITY * dt;
                self.y += self.vy * dt;
                if self.y >= target_y {
                    self.y = target_y;
                    self.surface_y = target_y;
                    self.vy = 0.0;
                    self.dropping_from_platform = false;
                }
            } else {
                self.y = step_scalar(self.y, target_y, 95.0 * dt);
                self.surface_y = self.y;
            }
        }
    }

    fn crosses_lava_range(&self, from_x: f32, to_x: f32) -> bool {
        if self.lava_right_x <= self.lava_left_x {
            return false;
        }
        let low = from_x.min(to_x);
        let high = from_x.max(to_x);
        high >= self.lava_left_x - 32.0 && low <= self.lava_right_x + 32.0
    }

    fn is_close_to_lava(&self, pos_x: f32) -> bool {
        if self.lava_right_x <= self.lava_left_x {
            return false;
        }
        pos_x >= self.lava_left_x - 36.0 && pos_x <= self.lava_right_x + 36.0
    }

    fn compute_eat_bob_y(&self, target_y: f32, elapsed_sec: f32) -> f32 {
        if self.is_flying {
            target_y + (elapsed_sec * 3.2 + self.phase).sin() * 2.5
        } else {
            target_y
        }
    }

    fn switch_clip_if_needed(&mut self, target: AmbientAnimalState) {
        if self.behavior != target {
            self.behavior = target;
            self.anim_elapsed_ms = 0;
        }
    }

    pub fn sync_surface_after_interaction(&mut self) {
        self.vy = 0.0;
        self.dropping_from_platform = false;
        self.drop_ignore_platform_y = -1.0;
        if self.is_flying && self.y > self.base_y - 24.0 {
            self.y = self.base_y;
        } else if !self.is_flying && !self.can_soar && self.y > self.base_y {
            self.y = self.base_y;
            self.surface_y = self.base_y;
        }
    }

    #[cfg(test)]
    pub fn trigger_platform_jump_for_test(&mut self, dir_right: bool) -> bool {
        if !self.can_climb_platforms {
            return false;
        }
        self.facing_right = dir_right;
        self.vy = PET_PLATFORM_JUMP_VELOCITY;
        self.dropping_from_platform = false;
        self.drop_ignore_platform_y = -1.0;
        self.platform_jump_cooldown_sec = 6.0;
        self.switch_clip_if_needed(AmbientAnimalState::Jump);
        true
    }

    fn step_platform_climbing(&mut self, dt: f32, tile_map: &TileMap) -> bool {
        let tile_size = tile_map.tile_size as f32;
        if self.y < self.surface_y - 0.5 || self.vy.abs() > 0.5 || self.dropping_from_platform {
            let prev_y = self.y;
            self.vy = (self.vy + PET_PLATFORM_GRAVITY * dt).min(PET_MAX_FALL_SPEED);
            self.y += self.vy * dt;
            let dir = if self.facing_right { 1.0 } else { -1.0 };
            let jump_speed = (self.move_speed * PET_PLATFORM_JUMP_HORIZ_MULT).max(46.0);
            self.advance_horizontal(dir * jump_speed * dt);
            self.switch_clip_if_needed(AmbientAnimalState::Jump);

            if self.vy >= 0.0 {
                if let Some(landed_plat_y) = find_landing_one_way_y(tile_map, self.x, prev_y, self.y)
                    && landed_plat_y < self.base_y - 4.0
                    && (!self.dropping_from_platform || (landed_plat_y - self.drop_ignore_platform_y).abs() > 4.0)
                {
                    self.y = landed_plat_y;
                    self.surface_y = landed_plat_y;
                    self.vy = 0.0;
                    self.dropping_from_platform = false;
                    self.drop_ignore_platform_y = -1.0;
                    self.platform_stay_remaining_sec =
                        8.0 + ((self.slot_seed.wrapping_add(self.routine_cycle)) % 4) as f32 * 3.0;
                    self.platform_jump_cooldown_sec = 3.2;
                    let dur = self.duration_for(AmbientAnimalState::Walk);
                    self.enter_state(AmbientAnimalState::Walk, dur);
                    return true;
                }
                if self.y >= self.base_y {
                    self.y = self.base_y;
                    self.surface_y = self.base_y;
                    self.vy = 0.0;
                    self.dropping_from_platform = false;
                    self.drop_ignore_platform_y = -1.0;
                    self.platform_jump_cooldown_sec = 4.5;
                    let dur = self.duration_for(AmbientAnimalState::Walk);
                    self.enter_state(AmbientAnimalState::Walk, dur);
                    return true;
                }
            }
            return true;
        }

        if self.platform_jump_cooldown_sec > 0.0 {
            self.platform_jump_cooldown_sec = (self.platform_jump_cooldown_sec - dt).max(0.0);
        }
        let on_elevated_platform = self.surface_y < self.base_y - 1.0;
        if on_elevated_platform {
            if !has_one_way_tile_at_world(tile_map, self.x, self.surface_y) {
                self.dropping_from_platform = true;
                self.drop_ignore_platform_y = self.surface_y;
                self.surface_y = self.base_y;
                self.vy = 10.0;
                self.switch_clip_if_needed(AmbientAnimalState::Jump);
                return true;
            }
            if self.platform_stay_remaining_sec > 0.0 {
                self.platform_stay_remaining_sec = (self.platform_stay_remaining_sec - dt).max(0.0);
            }
            if self.platform_stay_remaining_sec <= 0.0
                && matches!(self.behavior, AmbientAnimalState::Walk | AmbientAnimalState::Run)
            {
                self.dropping_from_platform = true;
                self.drop_ignore_platform_y = self.surface_y;
                self.surface_y = self.base_y;
                self.vy = -120.0;
                self.switch_clip_if_needed(AmbientAnimalState::Jump);
                return true;
            }
        }

        let can_probe_jump = self.platform_jump_cooldown_sec <= 0.0
            && matches!(self.behavior, AmbientAnimalState::Walk | AmbientAnimalState::Run);
        if can_probe_jump {
            let dir_int = if self.facing_right { 1 } else { -1 };
            let current_tx = ((self.x / tile_size) as i32).clamp(0, tile_map.width - 1);
            let surface_row = (self.surface_y / tile_size) as i32;
            for ahead in 1..=2 {
                let probe_tx = current_tx + dir_int * ahead;
                if probe_tx < 0 || probe_tx >= tile_map.width {
                    continue;
                }
                let probe_world_x = probe_tx as f32 * tile_size + tile_size * 0.5;
                if probe_world_x < self.min_x || probe_world_x > self.max_x || self.is_close_to_lava(probe_world_x) {
                    continue;
                }
                for row_offset in 2..=3 {
                    let target_row = surface_row - row_offset;
                    if target_row >= 1 && tile_map.is_one_way(probe_tx, target_row) {
                        self.vy = PET_PLATFORM_JUMP_VELOCITY;
                        self.dropping_from_platform = false;
                        self.drop_ignore_platform_y = -1.0;
                        self.platform_jump_cooldown_sec = 6.5;
                        self.switch_clip_if_needed(AmbientAnimalState::Jump);
                        return true;
                    }
                }
            }
        }

        false
    }

    fn advance_horizontal_on_surface(&mut self, dx: f32, tile_map: Option<&TileMap>) {
        if let Some(map) = tile_map
            && self.can_climb_platforms
            && self.surface_y < self.base_y - 1.0
        {
            let next_x = (self.x + dx).clamp(self.min_x, self.max_x);
            if !has_one_way_tile_at_world(map, next_x, self.surface_y) {
                if self.platform_stay_remaining_sec <= 1.5 {
                    self.dropping_from_platform = true;
                    self.drop_ignore_platform_y = self.surface_y;
                    self.surface_y = self.base_y;
                    self.vy = -110.0;
                    self.switch_clip_if_needed(AmbientAnimalState::Jump);
                    self.x = next_x;
                } else {
                    self.facing_right = !self.facing_right;
                }
                return;
            }
        }
        self.advance_horizontal(dx);
    }

    fn step_daytime_routine(&mut self, dt: f32, elapsed_sec: f32, tile_map: Option<&TileMap>) {
        if self.can_climb_platforms
            && let Some(map) = tile_map
            && self.step_platform_climbing(dt, map)
        {
            return;
        }
        self.state_remaining_sec -= dt;
        let progress = (1.0 - (self.state_remaining_sec / self.state_duration_sec.max(0.05)))
            .clamp(0.0, 1.0);
        let dir = if self.facing_right { 1.0 } else { -1.0 };

        match self.behavior {
            AmbientAnimalState::Walk => {
                self.advance_horizontal_on_surface(dir * self.move_speed * dt, tile_map);
                self.y = self.base_or_hover_y(elapsed_sec, 1.0);
            }
            AmbientAnimalState::Run => {
                let speed_mult = if self.can_soar {
                    1.85
                } else if self.is_flying {
                    1.55
                } else {
                    1.75
                };
                self.advance_horizontal_on_surface(dir * self.move_speed * speed_mult * dt, tile_map);
                self.y = if self.is_flying {
                    self.base_or_hover_y(elapsed_sec, 1.15)
                } else {
                    self.surface_y
                };
            }
            AmbientAnimalState::Jump => {
                let speed_mult = if self.is_flying { 1.45 } else { 1.25 };
                self.advance_horizontal(dir * self.move_speed * speed_mult * dt);
                self.y = if self.can_soar {
                    self.base_y - progress * 68.0
                } else if self.is_flying {
                    self.base_y + (progress * std::f32::consts::TAU).sin() * 18.0
                } else {
                    self.surface_y - (4.0 * progress * (1.0 - progress)) * 28.0
                };
            }
            AmbientAnimalState::Fly => {
                let speed_mult = if self.can_soar || self.is_flying {
                    1.55
                } else {
                    1.75
                };
                self.advance_horizontal(dir * self.move_speed * speed_mult * dt);
                self.y = if self.can_soar {
                    let hover = (elapsed_sec * 2.8 + self.phase).sin() * 9.0;
                    let landing = if self.state_remaining_sec < 0.80 {
                        (self.state_remaining_sec / 0.80).clamp(0.0, 1.0)
                    } else {
                        1.0
                    };
                    self.base_y - (68.0 + hover) * landing
                } else if self.is_flying {
                    self.base_or_hover_y(elapsed_sec, 1.25)
                } else {
                    self.surface_y - (elapsed_sec * 12.0 + self.phase).sin().abs() * 5.0
                };
            }
            AmbientAnimalState::Idle => {
                self.y = self.base_or_hover_y(elapsed_sec, 0.7);
            }
            AmbientAnimalState::Special => {
                self.y = self.base_or_hover_y(elapsed_sec, 0.5);
            }
            AmbientAnimalState::Sleep => {
                self.y = self.base_or_hover_y(elapsed_sec, 0.35);
            }
            AmbientAnimalState::Eat
            | AmbientAnimalState::Mischief
            | AmbientAnimalState::Affection
            | AmbientAnimalState::BuildSnowman => {
                self.y = self.base_or_hover_y(elapsed_sec, 0.6);
            }
        }

        if self.state_remaining_sec <= 0.0 {
            self.transition_next_state();
        }
    }

    fn base_or_hover_y(&self, elapsed_sec: f32, hover_scale: f32) -> f32 {
        if !self.is_flying {
            return self.surface_y;
        }
        self.base_y + (elapsed_sec * self.bob_freq + self.phase).sin() * self.bob_amp * hover_scale
    }

    fn advance_horizontal(&mut self, dx: f32) {
        self.x += dx;
        if self.x <= self.min_x {
            self.x = self.min_x;
            self.facing_right = true;
        } else if self.x >= self.max_x {
            self.x = self.max_x;
            self.facing_right = false;
        }
    }

    fn transition_next_state(&mut self) {
        let schedule = if self.can_soar {
            DRAGON_ROUTINE
        } else if self.is_flying {
            BAT_ROUTINE
        } else {
            GROUND_PET_ROUTINE
        };
        self.routine_step = (self.routine_step + 1) % schedule.len();
        if self.routine_step == 0 {
            self.routine_cycle = self.routine_cycle.wrapping_add(1);
        }
        let next = schedule[self.routine_step];
        if matches!(next, AmbientAnimalState::Walk | AmbientAnimalState::Run) {
            self.ensure_clear_direction();
        }
        let dur = self.duration_for(next);
        self.enter_state(next, dur);
    }

    fn duration_for(&self, state: AmbientAnimalState) -> f32 {
        let hash = self
            .routine_cycle
            .wrapping_mul(7)
            .wrapping_add(self.slot_seed.wrapping_mul(3))
            .wrapping_add(self.routine_step as u32);
        let frac = (hash % 5) as f32 / 4.0;
        match state {
            AmbientAnimalState::Walk => 180.0 + frac * 240.0,
            AmbientAnimalState::Run => 55.0 + frac * 65.0,
            AmbientAnimalState::Idle
            | AmbientAnimalState::Eat
            | AmbientAnimalState::Mischief
            | AmbientAnimalState::Affection
            | AmbientAnimalState::BuildSnowman => 45.0 + frac * 75.0,
            AmbientAnimalState::Jump => 0.68,
            AmbientAnimalState::Fly => 150.0 + frac * 180.0,
            AmbientAnimalState::Special => 2.1,
            AmbientAnimalState::Sleep => {
                // Tidur tenang 10 menit s/d 60 menit (kelipatan rapi 5 menit: 600s..3600s)
                let step_idx = (self.routine_cycle.wrapping_mul(3).wrapping_add(self.slot_seed.wrapping_mul(2))) % 11;
                600.0 + step_idx as f32 * 300.0
            }
        }
    }

    fn ensure_clear_direction(&mut self) {
        let span = (self.max_x - self.min_x).max(1.0);
        let near_left = (self.x - self.min_x) < span * 0.14;
        let near_right = (self.max_x - self.x) < span * 0.14;
        if near_left {
            self.facing_right = true;
        } else if near_right {
            self.facing_right = false;
        }
    }

    fn enter_state(&mut self, next: AmbientAnimalState, duration_sec: f32) {
        self.behavior = next;
        self.state_duration_sec = duration_sec.max(0.1);
        self.state_remaining_sec = self.state_duration_sec;
        self.anim_elapsed_ms = 0;
    }
}

struct SanctuarySpotSpec {
    nest_dx: f32,
    nest_dy: f32,
    nest_facing_right: bool,
    dining_dx: f32,
    dining_dy: f32,
    dining_facing_right: bool,
}

const SPOT_SPECS: [SanctuarySpotSpec; 9] = [
    SanctuarySpotSpec { nest_dx: -18.0, nest_dy: -3.0, nest_facing_right: true, dining_dx: -34.0, dining_dy: 0.0, dining_facing_right: true },
    SanctuarySpotSpec { nest_dx: 6.0, nest_dy: -2.0, nest_facing_right: false, dining_dx: -10.0, dining_dy: 0.0, dining_facing_right: true },
    SanctuarySpotSpec { nest_dx: -44.0, nest_dy: -22.0, nest_facing_right: true, dining_dx: -28.0, dining_dy: -32.0, dining_facing_right: true },
    SanctuarySpotSpec { nest_dx: -40.0, nest_dy: -4.0, nest_facing_right: true, dining_dx: -54.0, dining_dy: 0.0, dining_facing_right: true },
    SanctuarySpotSpec { nest_dx: 44.0, nest_dy: -22.0, nest_facing_right: false, dining_dx: 28.0, dining_dy: -32.0, dining_facing_right: false },
    SanctuarySpotSpec { nest_dx: 40.0, nest_dy: -4.0, nest_facing_right: false, dining_dx: 54.0, dining_dy: 0.0, dining_facing_right: false },
    SanctuarySpotSpec { nest_dx: 22.0, nest_dy: -3.0, nest_facing_right: false, dining_dx: 14.0, dining_dy: 0.0, dining_facing_right: false },
    SanctuarySpotSpec { nest_dx: -62.0, nest_dy: -1.0, nest_facing_right: true, dining_dx: -74.0, dining_dy: 0.0, dining_facing_right: true },
    SanctuarySpotSpec { nest_dx: 62.0, nest_dy: -1.0, nest_facing_right: false, dining_dx: 74.0, dining_dy: 0.0, dining_facing_right: false },
];

#[allow(clippy::too_many_arguments)]
fn make_npc(
    slot_idx: usize,
    world: &RealmWorld,
    initial_phase: AmbientSchedulePhase,
    sprite_id: &'static str,
    is_flying: bool,
    can_soar: bool,
    home_x: f32,
    base_y: f32,
    min_x: f32,
    max_x: f32,
    move_speed: f32,
    bob_amp: f32,
    bob_freq: f32,
    phase: f32,
    home_facing_right: bool,
    home_behavior: AmbientAnimalState,
    home_duration_sec: f32,
    anim_elapsed_ms: u64,
    routine_step: usize,
    slot_seed: u32,
) -> AmbientAnimalNpc {
    let ts = TILE_SIZE as f32;
    let spot = &SPOT_SPECS[slot_idx];
    let nest_spot_x = world.nest_x + spot.nest_dx;
    let nest_spot_y = world.spawn_y + spot.nest_dy;
    let dining_spot_x = world.dining_x + spot.dining_dx;
    let dining_spot_y = world.spawn_y + spot.dining_dy;
    let lava_left_x = world
        .lava_tiles
        .iter()
        .map(|(x, _)| *x as f32 * ts)
        .fold(f32::INFINITY, f32::min);
    let lava_right_x = world
        .lava_tiles
        .iter()
        .map(|(x, _)| (*x + 1) as f32 * ts)
        .fold(f32::NEG_INFINITY, f32::max);

    let (x, y, facing_right, behavior, settled) = match initial_phase {
        AmbientSchedulePhase::NestSleep => (
            nest_spot_x,
            nest_spot_y,
            spot.nest_facing_right,
            AmbientAnimalState::Sleep,
            true,
        ),
        AmbientSchedulePhase::MorningMeal => (
            dining_spot_x,
            dining_spot_y,
            spot.dining_facing_right,
            AmbientAnimalState::Eat,
            true,
        ),
        AmbientSchedulePhase::FreeRoam => (home_x, base_y, home_facing_right, home_behavior, false),
    };

    AmbientAnimalNpc {
        sprite_id,
        is_flying,
        can_soar,
        x,
        y,
        base_y,
        min_x,
        max_x,
        move_speed,
        bob_amp,
        bob_freq,
        phase,
        facing_right,
        behavior,
        state_duration_sec: home_duration_sec,
        state_remaining_sec: home_duration_sec,
        nest_spot_x,
        nest_spot_y,
        nest_facing_right: spot.nest_facing_right,
        dining_spot_x,
        dining_spot_y,
        dining_facing_right: spot.dining_facing_right,
        lava_left_x,
        lava_right_x,
        anim_elapsed_ms,
        routine_step,
        routine_cycle: 0,
        slot_seed,
        active_schedule_phase: initial_phase,
        settled_in_schedule_spot: settled,
        returning_to_free_roam: false,
        can_climb_platforms: matches!(sprite_id, "cat_bot" | "dog_bot"),
        surface_y: base_y,
        vy: 0.0,
        controlled_by_interaction: false,
        platform_jump_cooldown_sec: 2.0 + (slot_seed % 4) as f32 * 1.1,
        platform_stay_remaining_sec: 0.0,
        dropping_from_platform: false,
        drop_ignore_platform_y: -1.0,
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum NpcInteractionKind {
    DragonWingBite,
    CatPeePrank,
    DogPlayfulNudge,
    BatSwoopStartle,
    CatLegRub,
    DogHappyLick,
    BatCrownPerch,
    DragonWarmNuzzle,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum PlayerReactionKind {
    None,
    Shocked,
    Angry,
    Grossed,
    Happy,
}

impl PlayerReactionKind {
    pub const fn clip_name(self) -> Option<&'static str> {
        match self {
            Self::None => None,
            Self::Shocked => Some("shocked"),
            Self::Angry => Some("angry"),
            Self::Grossed => Some("grossed"),
            Self::Happy => Some("happy"),
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum LivingInteractionSfx {
    PrankStart,
    FriendlyChirp,
    EscapeFree,
}

#[derive(Clone, Copy, Debug, Default)]
pub struct LivingInteractionStep {
    pub override_player_x: Option<f32>,
    pub override_player_y: Option<f32>,
    pub override_player_facing_right: Option<bool>,
    pub impulse_player_vx: Option<f32>,
    pub impulse_player_vy: Option<f32>,
    pub is_grab_locked: bool,
    pub active_clip_override: Option<&'static str>,
    pub sound_cue: Option<LivingInteractionSfx>,
}

const LIVING_MAX_NPCS: usize = 16;
const LIVING_INITIAL_GRACE_SEC: f32 = 10.0;
const LIVING_ROLL_INTERVAL_SEC: f32 = 1.5;
const LIVING_TRIGGER_CHANCE: f32 = 0.30;
const LIVING_CAT_PEE_MIN_IDLE_SEC: f32 = 3.8;
const LIVING_DRAGON_DRAG_SPEED: f32 = 48.0;
const LIVING_DRAGON_TAP_STEP: f32 = 0.22;
const LIVING_DRAGON_HOLD_RATE: f32 = 0.72;
const LIVING_DRAGON_MAX_GRAB_SEC: f32 = 6.5;
const LIVING_BOT_DRAGON_OFFSET: f32 = 22.0;
const LIVING_WILD_DRAGON_OFFSET: f32 = 44.0;
const LIVING_BAT_CROWN_OFFSET_Y: f32 = 68.0;
const LIVING_FRIENDLY_CD_BASE: f32 = 26.0;
const LIVING_FRIENDLY_CD_SPAN: f32 = 22.0;
const LIVING_PRANK_CD_BASE: f32 = 50.0;
const LIVING_PRANK_CD_SPAN: f32 = 35.0;
const LIVING_NPC_CD_BASE: f32 = 60.0;
const LIVING_NPC_CD_SPAN: f32 = 40.0;

pub struct LivingWorldInteraction {
    rng_state: u32,
    global_cooldown_sec: f32,
    roll_accum_sec: f32,
    per_npc_cooldown_sec: [f32; LIVING_MAX_NPCS],
    pub active_npc_index: Option<usize>,
    pub active_kind: Option<NpcInteractionKind>,
    active_elapsed_sec: f32,
    active_duration_sec: f32,
    pub escape_progress: f32,
    pub player_reaction: PlayerReactionKind,
    reaction_remaining_sec: f32,
    reaction_min_lock_sec: f32,
    follow_up_reaction: PlayerReactionKind,
    follow_up_duration_sec: f32,
    drag_dir: f32,
    drag_pos_x: f32,
    drag_pos_y: f32,
    nudge_impulse_applied: bool,
    prev_left_held: bool,
    prev_right_held: bool,
    prev_jump_held: bool,
    prev_action_held: bool,
    pending_tap_boosts: u32,
}

impl Default for LivingWorldInteraction {
    fn default() -> Self {
        Self::with_seed(0x51C3_9E47)
    }
}

impl LivingWorldInteraction {
    pub fn with_seed(seed: u32) -> Self {
        Self {
            rng_state: if seed != 0 { seed } else { 0x51C3_9E47 },
            global_cooldown_sec: LIVING_INITIAL_GRACE_SEC,
            roll_accum_sec: 0.0,
            per_npc_cooldown_sec: [0.0; LIVING_MAX_NPCS],
            active_npc_index: None,
            active_kind: None,
            active_elapsed_sec: 0.0,
            active_duration_sec: 0.0,
            escape_progress: 0.0,
            player_reaction: PlayerReactionKind::None,
            reaction_remaining_sec: 0.0,
            reaction_min_lock_sec: 0.0,
            follow_up_reaction: PlayerReactionKind::None,
            follow_up_duration_sec: 0.0,
            drag_dir: -1.0,
            drag_pos_x: 0.0,
            drag_pos_y: 0.0,
            nudge_impulse_applied: false,
            prev_left_held: false,
            prev_right_held: false,
            prev_jump_held: false,
            prev_action_held: false,
            pending_tap_boosts: 0,
        }
    }

    pub fn is_player_grabbed(&self) -> bool {
        self.active_kind == Some(NpcInteractionKind::DragonWingBite) && self.active_npc_index.is_some()
    }

    pub fn perched_bat_index(&self) -> Option<usize> {
        if self.active_kind == Some(NpcInteractionKind::BatCrownPerch) {
            self.active_npc_index
        } else {
            None
        }
    }

    pub fn register_escape_tap(&mut self) {
        if self.is_player_grabbed() {
            self.pending_tap_boosts = self.pending_tap_boosts.saturating_add(1);
        }
    }

    pub fn clear(&mut self, npcs: &mut [AmbientAnimalNpc]) {
        if let Some(idx) = self.active_npc_index
            && let Some(npc) = npcs.get_mut(idx)
        {
            release_npc_control(npc);
        }
        self.active_npc_index = None;
        self.active_kind = None;
        self.active_elapsed_sec = 0.0;
        self.active_duration_sec = 0.0;
        self.escape_progress = 0.0;
        self.player_reaction = PlayerReactionKind::None;
        self.reaction_remaining_sec = 0.0;
        self.reaction_min_lock_sec = 0.0;
        self.follow_up_reaction = PlayerReactionKind::None;
        self.follow_up_duration_sec = 0.0;
        self.pending_tap_boosts = 0;
        self.nudge_impulse_applied = false;
    }

    #[cfg(test)]
    pub fn trigger_for_test(
        &mut self,
        npc_idx: usize,
        npcs: &mut [AmbientAnimalNpc],
        kind: NpcInteractionKind,
        player_x: f32,
        player_y: f32,
        world: &RealmWorld,
    ) -> LivingInteractionStep {
        self.start_interaction(npc_idx, &mut npcs[npc_idx], kind, player_x, player_y, world)
    }

    #[allow(clippy::too_many_arguments)]
    pub fn step(
        &mut self,
        dt_sec: f32,
        player_x: f32,
        player_y: f32,
        player_grounded: bool,
        player_idle_sec: f32,
        left_held: bool,
        right_held: bool,
        jump_held: bool,
        action_held: bool,
        jump_pressed_edge: bool,
        action_pressed_edge: bool,
        player_has_move_input: bool,
        schedule_phase: AmbientSchedulePhase,
        world: &RealmWorld,
        npcs: &mut [AmbientAnimalNpc],
    ) -> LivingInteractionStep {
        if dt_sec <= 0.0 {
            return LivingInteractionStep::default();
        }
        for cd in &mut self.per_npc_cooldown_sec {
            if *cd > 0.0 {
                *cd = (*cd - dt_sec).max(0.0);
            }
        }
        if self.global_cooldown_sec > 0.0 {
            self.global_cooldown_sec = (self.global_cooldown_sec - dt_sec).max(0.0);
        }

        let left_edge = left_held && !self.prev_left_held;
        let right_edge = right_held && !self.prev_right_held;
        let jump_edge = jump_pressed_edge || (jump_held && !self.prev_jump_held);
        let act_edge = action_pressed_edge || (action_held && !self.prev_action_held);
        self.prev_left_held = left_held;
        self.prev_right_held = right_held;
        self.prev_jump_held = jump_held;
        self.prev_action_held = action_held;

        if schedule_phase != AmbientSchedulePhase::FreeRoam {
            if self.active_npc_index.is_some() || self.player_reaction != PlayerReactionKind::None {
                self.clear(npcs);
            }
            return LivingInteractionStep::default();
        }

        if self.reaction_remaining_sec > 0.0 {
            self.reaction_remaining_sec = (self.reaction_remaining_sec - dt_sec).max(0.0);
            if self.reaction_min_lock_sec > 0.0 {
                self.reaction_min_lock_sec = (self.reaction_min_lock_sec - dt_sec).max(0.0);
            }
            if !self.is_player_grabbed() && self.reaction_min_lock_sec <= 0.0 && player_has_move_input {
                self.player_reaction = PlayerReactionKind::None;
                self.follow_up_reaction = PlayerReactionKind::None;
                self.reaction_remaining_sec = 0.0;
            } else if self.reaction_remaining_sec <= 0.0 {
                if self.follow_up_reaction != PlayerReactionKind::None {
                    self.player_reaction = self.follow_up_reaction;
                    self.reaction_remaining_sec = self.follow_up_duration_sec;
                    self.follow_up_reaction = PlayerReactionKind::None;
                    self.follow_up_duration_sec = 0.0;
                } else {
                    self.player_reaction = PlayerReactionKind::None;
                }
            }
        }

        let (Some(npc_idx), Some(kind)) = (self.active_npc_index, self.active_kind) else {
            self.active_npc_index = None;
            self.active_kind = None;
            if self.global_cooldown_sec <= 0.0 && player_grounded {
                self.roll_accum_sec += dt_sec;
                if self.roll_accum_sec >= LIVING_ROLL_INTERVAL_SEC {
                    self.roll_accum_sec = 0.0;
                    if let Some(started) = self.try_trigger_nearby(player_x, player_y, player_idle_sec, world, npcs) {
                        return started;
                    }
                }
            }
            self.pending_tap_boosts = 0;
            return LivingInteractionStep {
                active_clip_override: if player_has_move_input {
                    None
                } else {
                    self.player_reaction.clip_name()
                },
                ..Default::default()
            };
        };

        if npc_idx >= npcs.len() {
            self.active_npc_index = None;
            self.active_kind = None;
            return LivingInteractionStep::default();
        }
        self.active_elapsed_sec += dt_sec;

        match kind {
            NpcInteractionKind::DragonWingBite => self.step_dragon_wing_bite(
                dt_sec,
                &mut npcs[npc_idx],
                npc_idx,
                world,
                jump_held,
                action_held,
                left_held,
                right_held,
                jump_edge || act_edge || left_edge || right_edge,
            ),
            NpcInteractionKind::CatPeePrank => {
                if player_has_move_input || self.active_elapsed_sec >= self.active_duration_sec {
                    self.finish_interaction(&mut npcs[npc_idx], npc_idx, true);
                    LivingInteractionStep {
                        active_clip_override: if player_has_move_input {
                            None
                        } else {
                            PlayerReactionKind::Angry.clip_name()
                        },
                        ..Default::default()
                    }
                } else {
                    let npc = &mut npcs[npc_idx];
                    let offset_dir = if npc.x >= player_x { 1.0 } else { -1.0 };
                    npc.behavior = AmbientAnimalState::Mischief;
                    npc.x = player_x + offset_dir * 20.0;
                    npc.y = player_y;
                    npc.facing_right = offset_dir > 0.0;
                    LivingInteractionStep {
                        active_clip_override: self.player_reaction.clip_name(),
                        ..Default::default()
                    }
                }
            }
            NpcInteractionKind::DogPlayfulNudge => {
                if player_has_move_input || self.active_elapsed_sec >= self.active_duration_sec {
                    self.finish_interaction(&mut npcs[npc_idx], npc_idx, true);
                    LivingInteractionStep::default()
                } else {
                    let npc = &mut npcs[npc_idx];
                    let offset_dir = if npc.x >= player_x { 1.0 } else { -1.0 };
                    npc.behavior = AmbientAnimalState::Mischief;
                    npc.x = player_x + offset_dir * 22.0;
                    npc.y = player_y;
                    npc.facing_right = offset_dir < 0.0;
                    let mut impulse_vx = None;
                    if !self.nudge_impulse_applied && self.active_elapsed_sec >= 0.35 {
                        self.nudge_impulse_applied = true;
                        let dir = -offset_dir;
                        let test_x = player_x + dir * 28.0;
                        if !is_close_to_lava_world(test_x, world, 32.0) {
                            impulse_vx = Some(dir * 125.0);
                        }
                    }
                    LivingInteractionStep {
                        impulse_player_vx: impulse_vx,
                        active_clip_override: self.player_reaction.clip_name(),
                        ..Default::default()
                    }
                }
            }
            NpcInteractionKind::BatSwoopStartle => {
                if player_has_move_input || self.active_elapsed_sec >= self.active_duration_sec {
                    self.finish_interaction(&mut npcs[npc_idx], npc_idx, true);
                    LivingInteractionStep::default()
                } else {
                    let t = (self.active_elapsed_sec / self.active_duration_sec).clamp(0.0, 1.0);
                    let angle = t * std::f32::consts::TAU;
                    let npc = &mut npcs[npc_idx];
                    npc.behavior = AmbientAnimalState::Mischief;
                    npc.x = player_x + angle.sin() * 34.0;
                    npc.y = player_y - 56.0 - (angle * 1.5).sin().abs() * 14.0;
                    npc.facing_right = (angle + 0.5).sin() >= 0.0;
                    LivingInteractionStep {
                        active_clip_override: self.player_reaction.clip_name(),
                        ..Default::default()
                    }
                }
            }
            NpcInteractionKind::BatCrownPerch => {
                if !player_grounded || jump_edge || self.active_elapsed_sec >= self.active_duration_sec {
                    self.finish_interaction(&mut npcs[npc_idx], npc_idx, false);
                    LivingInteractionStep::default()
                } else {
                    let npc = &mut npcs[npc_idx];
                    npc.behavior = AmbientAnimalState::Affection;
                    npc.x = player_x;
                    npc.y = player_y - LIVING_BAT_CROWN_OFFSET_Y;
                    LivingInteractionStep {
                        active_clip_override: self.player_reaction.clip_name(),
                        ..Default::default()
                    }
                }
            }
            NpcInteractionKind::CatLegRub
            | NpcInteractionKind::DogHappyLick
            | NpcInteractionKind::DragonWarmNuzzle => {
                if player_has_move_input || self.active_elapsed_sec >= self.active_duration_sec {
                    self.finish_interaction(&mut npcs[npc_idx], npc_idx, false);
                    LivingInteractionStep::default()
                } else {
                    let npc = &mut npcs[npc_idx];
                    let offset_dir = if npc.x >= player_x { 1.0 } else { -1.0 };
                    let dist = if npc.sprite_id == "wild_dragon" { 46.0 } else { 22.0 };
                    npc.behavior = AmbientAnimalState::Affection;
                    npc.x = player_x + offset_dir * dist;
                    npc.y = player_y;
                    npc.facing_right = offset_dir < 0.0;
                    LivingInteractionStep {
                        active_clip_override: self.player_reaction.clip_name(),
                        ..Default::default()
                    }
                }
            }
        }
    }

    fn try_trigger_nearby(
        &mut self,
        player_x: f32,
        player_y: f32,
        player_idle_sec: f32,
        world: &RealmWorld,
        npcs: &mut [AmbientAnimalNpc],
    ) -> Option<LivingInteractionStep> {
        if is_close_to_lava_world(player_x, world, 44.0) {
            return None;
        }
        let mut best_idx = None;
        let mut best_dist = f32::MAX;
        for (i, npc) in npcs.iter().enumerate() {
            if i >= self.per_npc_cooldown_sec.len() || self.per_npc_cooldown_sec[i] > 0.0 {
                continue;
            }
            if npc.active_schedule_phase != AmbientSchedulePhase::FreeRoam
                || npc.behavior == AmbientAnimalState::Sleep
            {
                continue;
            }
            let dx = (npc.x - player_x).abs();
            let dy = (npc.y - player_y).abs();
            let max_dx = if npc.is_flying { 150.0 } else { 118.0 };
            let max_dy = if npc.is_flying { 140.0 } else { 68.0 };
            if dx <= max_dx && dy <= max_dy && dx < best_dist {
                best_dist = dx;
                best_idx = Some(i);
            }
        }
        let npc_idx = best_idx?;
        if self.next_unit_f32() > LIVING_TRIGGER_CHANCE {
            return None;
        }
        let sprite_id = npcs[npc_idx].sprite_id;
        let r = self.next_unit_f32();
        let kind = match sprite_id {
            "dragon_bot" | "wild_dragon" => {
                if r < 0.38 {
                    NpcInteractionKind::DragonWingBite
                } else {
                    NpcInteractionKind::DragonWarmNuzzle
                }
            }
            "cat_bot" => {
                if player_idle_sec >= LIVING_CAT_PEE_MIN_IDLE_SEC && r < 0.42 {
                    NpcInteractionKind::CatPeePrank
                } else {
                    NpcInteractionKind::CatLegRub
                }
            }
            "dog_bot" => {
                if r < 0.36 {
                    NpcInteractionKind::DogPlayfulNudge
                } else {
                    NpcInteractionKind::DogHappyLick
                }
            }
            "bat_bot" => {
                if r < 0.34 {
                    NpcInteractionKind::BatSwoopStartle
                } else {
                    NpcInteractionKind::BatCrownPerch
                }
            }
            _ => return None,
        };
        Some(self.start_interaction(npc_idx, &mut npcs[npc_idx], kind, player_x, player_y, world))
    }

    fn start_interaction(
        &mut self,
        npc_idx: usize,
        npc: &mut AmbientAnimalNpc,
        kind: NpcInteractionKind,
        player_x: f32,
        player_y: f32,
        world: &RealmWorld,
    ) -> LivingInteractionStep {
        self.active_npc_index = Some(npc_idx);
        self.active_kind = Some(kind);
        self.active_elapsed_sec = 0.0;
        self.escape_progress = 0.0;
        self.pending_tap_boosts = 0;
        self.nudge_impulse_applied = false;
        npc.controlled_by_interaction = true;
        npc.anim_elapsed_ms = 0;
        let offset_dir = if npc.x >= player_x { 1.0 } else { -1.0 };

        match kind {
            NpcInteractionKind::DragonWingBite => {
                self.active_duration_sec = LIVING_DRAGON_MAX_GRAB_SEC;
                let (lava_left, lava_right) = lava_bounds_world(world);
                let dist_left = player_x - 80.0;
                let dist_right = (world.map.world_w() - 80.0) - player_x;
                let r = self.next_unit_f32();
                self.drag_dir = if player_x < lava_left && (lava_left - player_x) < 130.0 {
                    -1.0
                } else if (player_x > lava_right && (player_x - lava_right) < 130.0) || dist_left < 120.0 {
                    1.0
                } else if dist_right < 120.0 || r < 0.5 {
                    -1.0
                } else {
                    1.0
                };
                self.drag_pos_x = player_x;
                self.drag_pos_y = player_y;
                npc.behavior = AmbientAnimalState::Mischief;
                let bite_offset = if npc.sprite_id == "wild_dragon" {
                    LIVING_WILD_DRAGON_OFFSET
                } else {
                    LIVING_BOT_DRAGON_OFFSET
                };
                npc.x = self.drag_pos_x + self.drag_dir * bite_offset;
                npc.y = self.drag_pos_y;
                npc.facing_right = self.drag_dir < 0.0;
                self.player_reaction = PlayerReactionKind::Shocked;
                self.reaction_remaining_sec = LIVING_DRAGON_MAX_GRAB_SEC;
                self.reaction_min_lock_sec = 0.5;
                self.follow_up_reaction = PlayerReactionKind::None;
                LivingInteractionStep {
                    override_player_x: Some(self.drag_pos_x),
                    override_player_y: Some(self.drag_pos_y),
                    override_player_facing_right: Some(self.drag_dir < 0.0),
                    is_grab_locked: true,
                    active_clip_override: PlayerReactionKind::Shocked.clip_name(),
                    sound_cue: Some(LivingInteractionSfx::PrankStart),
                    ..Default::default()
                }
            }
            NpcInteractionKind::CatPeePrank => {
                self.active_duration_sec = 2.5;
                npc.behavior = AmbientAnimalState::Mischief;
                npc.x = player_x + offset_dir * 20.0;
                npc.y = player_y;
                npc.facing_right = offset_dir > 0.0;
                self.player_reaction = PlayerReactionKind::Grossed;
                self.reaction_remaining_sec = 1.35;
                self.reaction_min_lock_sec = 0.3;
                self.follow_up_reaction = PlayerReactionKind::Angry;
                self.follow_up_duration_sec = 1.25;
                LivingInteractionStep {
                    override_player_facing_right: Some(offset_dir > 0.0),
                    active_clip_override: PlayerReactionKind::Grossed.clip_name(),
                    sound_cue: Some(LivingInteractionSfx::PrankStart),
                    ..Default::default()
                }
            }
            NpcInteractionKind::DogPlayfulNudge => {
                self.active_duration_sec = 1.9;
                npc.behavior = AmbientAnimalState::Mischief;
                npc.x = player_x + offset_dir * 24.0;
                npc.y = player_y;
                npc.facing_right = offset_dir < 0.0;
                self.player_reaction = PlayerReactionKind::Shocked;
                self.reaction_remaining_sec = 0.75;
                self.reaction_min_lock_sec = 0.25;
                self.follow_up_reaction = PlayerReactionKind::Happy;
                self.follow_up_duration_sec = 1.0;
                LivingInteractionStep {
                    override_player_facing_right: Some(offset_dir > 0.0),
                    active_clip_override: PlayerReactionKind::Shocked.clip_name(),
                    sound_cue: Some(LivingInteractionSfx::PrankStart),
                    ..Default::default()
                }
            }
            NpcInteractionKind::BatSwoopStartle => {
                self.active_duration_sec = 1.75;
                npc.behavior = AmbientAnimalState::Mischief;
                npc.facing_right = offset_dir < 0.0;
                npc.x = player_x + offset_dir * 26.0;
                npc.y = player_y - 62.0;
                self.player_reaction = PlayerReactionKind::Shocked;
                self.reaction_remaining_sec = 1.05;
                self.reaction_min_lock_sec = 0.2;
                self.follow_up_reaction = PlayerReactionKind::None;
                LivingInteractionStep {
                    active_clip_override: PlayerReactionKind::Shocked.clip_name(),
                    sound_cue: Some(LivingInteractionSfx::PrankStart),
                    ..Default::default()
                }
            }
            NpcInteractionKind::BatCrownPerch => {
                self.active_duration_sec = 3.8;
                npc.behavior = AmbientAnimalState::Affection;
                npc.x = player_x;
                npc.y = player_y - LIVING_BAT_CROWN_OFFSET_Y;
                self.player_reaction = PlayerReactionKind::Happy;
                self.reaction_remaining_sec = 1.8;
                self.reaction_min_lock_sec = 0.0;
                self.follow_up_reaction = PlayerReactionKind::None;
                LivingInteractionStep {
                    active_clip_override: PlayerReactionKind::Happy.clip_name(),
                    sound_cue: Some(LivingInteractionSfx::FriendlyChirp),
                    ..Default::default()
                }
            }
            NpcInteractionKind::CatLegRub
            | NpcInteractionKind::DogHappyLick
            | NpcInteractionKind::DragonWarmNuzzle => {
                self.active_duration_sec = 2.5;
                npc.behavior = AmbientAnimalState::Affection;
                let dist = if npc.sprite_id == "wild_dragon" { 46.0 } else { 22.0 };
                npc.x = player_x + offset_dir * dist;
                npc.y = player_y;
                npc.facing_right = offset_dir < 0.0;
                self.player_reaction = PlayerReactionKind::Happy;
                self.reaction_remaining_sec = 2.4;
                self.reaction_min_lock_sec = 0.0;
                self.follow_up_reaction = PlayerReactionKind::None;
                LivingInteractionStep {
                    override_player_facing_right: Some(offset_dir > 0.0),
                    active_clip_override: PlayerReactionKind::Happy.clip_name(),
                    sound_cue: Some(LivingInteractionSfx::FriendlyChirp),
                    ..Default::default()
                }
            }
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn step_dragon_wing_bite(
        &mut self,
        dt_sec: f32,
        npc: &mut AmbientAnimalNpc,
        npc_idx: usize,
        world: &RealmWorld,
        jump_held: bool,
        action_held: bool,
        left_held: bool,
        right_held: bool,
        tap_edge: bool,
    ) -> LivingInteractionStep {
        let held_boost = if jump_held || action_held || left_held || right_held {
            LIVING_DRAGON_HOLD_RATE * dt_sec
        } else {
            0.0
        };
        let tap_boost = u32::from(tap_edge) + self.pending_tap_boosts;
        self.pending_tap_boosts = 0;
        self.escape_progress =
            (self.escape_progress + tap_boost as f32 * LIVING_DRAGON_TAP_STEP + held_boost).clamp(0.0, 1.0);

        if self.escape_progress >= 1.0 || self.active_elapsed_sec >= self.active_duration_sec {
            self.finish_interaction(npc, npc_idx, true);
            self.player_reaction = PlayerReactionKind::Angry;
            self.reaction_remaining_sec = 1.7;
            self.reaction_min_lock_sec = 0.35;
            self.follow_up_reaction = PlayerReactionKind::None;
            return LivingInteractionStep {
                impulse_player_vx: Some(-self.drag_dir * 85.0),
                impulse_player_vy: Some(-195.0),
                is_grab_locked: false,
                active_clip_override: PlayerReactionKind::Angry.clip_name(),
                sound_cue: Some(LivingInteractionSfx::EscapeFree),
                ..Default::default()
            };
        }

        let next_x = self.drag_pos_x + self.drag_dir * LIVING_DRAGON_DRAG_SPEED * dt_sec;
        let (lava_left, lava_right) = lava_bounds_world(world);
        let lava_min = lava_left - 28.0;
        let lava_max = lava_right + 28.0;
        if next_x <= 80.0
            || next_x >= world.map.world_w() - 80.0
            || (next_x >= lava_min && next_x <= lava_max)
        {
            self.drag_dir = -self.drag_dir;
        } else {
            self.drag_pos_x = next_x;
        }

        let bite_offset = if npc.sprite_id == "wild_dragon" {
            LIVING_WILD_DRAGON_OFFSET
        } else {
            LIVING_BOT_DRAGON_OFFSET
        };
        npc.behavior = AmbientAnimalState::Mischief;
        npc.x = self.drag_pos_x + self.drag_dir * bite_offset;
        npc.y = self.drag_pos_y;
        npc.facing_right = self.drag_dir < 0.0;
        LivingInteractionStep {
            override_player_x: Some(self.drag_pos_x),
            override_player_y: Some(self.drag_pos_y),
            override_player_facing_right: Some(self.drag_dir < 0.0),
            is_grab_locked: true,
            active_clip_override: PlayerReactionKind::Shocked.clip_name(),
            ..Default::default()
        }
    }

    fn finish_interaction(&mut self, npc: &mut AmbientAnimalNpc, npc_idx: usize, was_mischief: bool) {
        release_npc_control(npc);
        if npc_idx < self.per_npc_cooldown_sec.len() {
            self.per_npc_cooldown_sec[npc_idx] = LIVING_NPC_CD_BASE + self.next_unit_f32() * LIVING_NPC_CD_SPAN;
        }
        self.global_cooldown_sec = if was_mischief {
            LIVING_PRANK_CD_BASE + self.next_unit_f32() * LIVING_PRANK_CD_SPAN
        } else {
            LIVING_FRIENDLY_CD_BASE + self.next_unit_f32() * LIVING_FRIENDLY_CD_SPAN
        };
        self.active_npc_index = None;
        self.active_kind = None;
        self.active_elapsed_sec = 0.0;
        self.active_duration_sec = 0.0;
        self.escape_progress = 0.0;
        self.pending_tap_boosts = 0;
    }

    fn next_unit_f32(&mut self) -> f32 {
        let mut x = self.rng_state;
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        if x == 0 {
            x = 0x51C3_9E47;
        }
        self.rng_state = x;
        ((x >> 8) & 0xFFFF) as f32 / 65_536.0
    }
}

fn release_npc_control(npc: &mut AmbientAnimalNpc) {
    npc.controlled_by_interaction = false;
    npc.behavior = if npc.is_flying {
        AmbientAnimalState::Fly
    } else {
        AmbientAnimalState::Walk
    };
    npc.state_remaining_sec = 45.0;
    npc.state_duration_sec = 45.0;
    npc.anim_elapsed_ms = 0;
    npc.sync_surface_after_interaction();
}

fn lava_bounds_world(world: &RealmWorld) -> (f32, f32) {
    let ts = TILE_SIZE as f32;
    let left = world
        .lava_tiles
        .iter()
        .map(|(x, _)| *x as f32 * ts)
        .fold(f32::INFINITY, f32::min);
    let right = world
        .lava_tiles
        .iter()
        .map(|(x, _)| (*x + 1) as f32 * ts)
        .fold(f32::NEG_INFINITY, f32::max);
    (left, right)
}

fn is_close_to_lava_world(pos_x: f32, world: &RealmWorld, extra_margin: f32) -> bool {
    let (left, right) = lava_bounds_world(world);
    if right <= left {
        return false;
    }
    pos_x >= left - extra_margin && pos_x <= right + extra_margin
}

/// Membangun roster hewan NPC 2.5D dengan fase siang baku (`12:00`).
#[cfg(test)]
pub fn build_ambient_animals(world: &RealmWorld) -> Vec<AmbientAnimalNpc> {
    build_ambient_animals_for_time(world, DEFAULT_DAYTIME_SECONDS)
}

/// Membangun roster hewan NPC 2.5D (`bat_bot`, `cat_bot`, `dog_bot`, `dragon_bot`, `wild_dragon`)
/// yang langsung menyesuaikan posisi awal jika aplikasi dibuka pada jam tidur (23:00–06:00)
/// atau jam makan pagi (06:00–06:30).
pub fn build_ambient_animals_for_time(world: &RealmWorld, day_seconds: f32) -> Vec<AmbientAnimalNpc> {
    let initial_phase = schedule_phase_for(day_seconds);
    let ts = TILE_SIZE as f32;
    let tc = |tx: i32| tx as f32 * ts + 16.0;
    let ground_y = world.spawn_y;
    let earth_start = world.zones.hell_end_tile_x + 1;
    let earth_end = world.zones.heaven_start_tile_x - 1;
    let center = (earth_start + earth_end) / 2;
    let lava_start = world
        .lava_tiles
        .iter()
        .map(|(x, _)| *x)
        .min()
        .unwrap_or(world.zones.hell_end_tile_x - 2);
    let hell_bat_max = (world.zones.hell_end_tile_x - 4).max(6);
    let hell_dragon_max = (lava_start - 2).max(8);
    let heaven_start = world.zones.heaven_start_tile_x;
    let heaven_cat_max = (world.map.width - 5).max(heaven_start + 8);
    let heaven_wyrm_max = (world.map.width - 4).max(heaven_start + 8);

    vec![
        make_npc(
            0,
            world,
            initial_phase,
            "cat_bot",
            false,
            false,
            tc(center - 6),
            ground_y,
            tc(earth_start + 5),
            tc(center + 14),
            26.0,
            0.0,
            0.0,
            0.0,
            true,
            AmbientAnimalState::Walk,
            240.0,
            0,
            0,
            1,
        ),
        make_npc(
            1,
            world,
            initial_phase,
            "dog_bot",
            false,
            false,
            tc(center + 6),
            ground_y,
            tc(center - 4),
            tc(earth_end - 4),
            32.0,
            0.0,
            0.0,
            0.4,
            false,
            AmbientAnimalState::Idle,
            65.0,
            320,
            1,
            2,
        ),
        make_npc(
            2,
            world,
            initial_phase,
            "bat_bot",
            true,
            false,
            tc(center - 2),
            ground_y - 94.0,
            tc(earth_start + 3),
            tc(center + 11),
            40.0,
            14.0,
            2.4,
            0.7,
            true,
            AmbientAnimalState::Walk,
            210.0,
            150,
            0,
            3,
        ),
        make_npc(
            3,
            world,
            initial_phase,
            "dragon_bot",
            false,
            true,
            tc(center + 12),
            ground_y,
            tc(center - 12),
            tc(earth_end - 3),
            29.0,
            0.0,
            0.0,
            1.1,
            false,
            AmbientAnimalState::Walk,
            300.0,
            480,
            0,
            4,
        ),
        make_npc(
            4,
            world,
            initial_phase,
            "bat_bot",
            true,
            false,
            (tc(3) + tc(hell_bat_max)) * 0.5,
            ground_y - 104.0,
            tc(3),
            tc(hell_bat_max),
            44.0,
            16.0,
            2.7,
            2.1,
            false,
            AmbientAnimalState::Fly,
            220.0,
            210,
            1,
            5,
        ),
        make_npc(
            5,
            world,
            initial_phase,
            "dragon_bot",
            false,
            true,
            tc(4) + (tc(hell_dragon_max) - tc(4)) * 0.55,
            ground_y,
            tc(4),
            tc(hell_dragon_max),
            31.0,
            0.0,
            0.0,
            1.7,
            true,
            AmbientAnimalState::Run,
            75.0,
            640,
            2,
            6,
        ),
        make_npc(
            6,
            world,
            initial_phase,
            "cat_bot",
            false,
            false,
            tc(heaven_start + 3) + (tc(heaven_cat_max) - tc(heaven_start + 3)) * 0.4,
            ground_y,
            tc(heaven_start + 3),
            tc(heaven_cat_max),
            27.0,
            0.0,
            0.0,
            2.5,
            true,
            AmbientAnimalState::Sleep,
            1_500.0,
            90,
            5,
            7,
        ),
        make_npc(
            7,
            world,
            initial_phase,
            "wild_dragon",
            false,
            true,
            tc(center - 10),
            ground_y,
            tc(earth_start + 3),
            tc(center + 10),
            34.0,
            0.0,
            0.0,
            0.35,
            true,
            AmbientAnimalState::Run,
            85.0,
            120,
            2,
            8,
        ),
        make_npc(
            8,
            world,
            initial_phase,
            "wild_dragon",
            false,
            true,
            tc(heaven_start + 2) + (tc(heaven_wyrm_max) - tc(heaven_start + 2)) * 0.65,
            ground_y,
            tc(heaven_start + 2),
            tc(heaven_wyrm_max),
            36.0,
            0.0,
            0.0,
            1.9,
            false,
            AmbientAnimalState::Walk,
            260.0,
            420,
            0,
            9,
        ),
    ]
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn default_world_matches_android_spawn_with_sanctuary_and_two_right_earth_booths() {
        let w = RealmWorld::build(5);
        // centerTileX = 2 + 5 + 5*8 + 23 = 70
        assert_eq!(w.spawn_x, 70.0 * 32.0 + 16.0);
        assert_eq!(w.spawn_y, 640.0);
        assert_eq!(w.booths.len(), 12);
        assert_eq!(w.map.width, 141);
        assert!(w.map.is_solid(70, GROUND_SURFACE_ROW));

        let earth_booths: Vec<&BoothSlot> = w.booths.iter().filter(|b| b.zone == Zone::Earth).collect();
        assert_eq!(earth_booths.len(), 2);
        for b in &earth_booths {
            assert!(b.x > w.spawn_x);
        }

        // Area kiri Yggdrasil bersih dari platform bot mengambang untuk Nest & Dining
        for row in 16..=19 {
            for tx in (70 - 21)..=(70 - 7) {
                assert_eq!(w.map.tile_at(tx, row), TileType::Air);
            }
        }
        assert!(w.dining_x < w.nest_x);
        assert!(w.nest_x < w.yggdrasil_x);
        assert!(w.yggdrasil_x < w.butler_x);
        assert!(w.butler_x < w.spawn_x);
        assert_eq!(w.zones.zone_at_world_x(w.nest_x), Zone::Earth);
        assert_eq!(w.zones.zone_at_world_x(w.dining_x), Zone::Earth);
    }

    #[test]
    fn ambient_animal_npcs_spawn_all_species_and_patrol_safely() {
        let w = RealmWorld::build(5);
        let mut animals = build_ambient_animals(&w);
        let species: std::collections::BTreeSet<&str> =
            animals.iter().map(|a| a.sprite_id).collect();
        assert!(species.contains("bat_bot"));
        assert!(species.contains("cat_bot"));
        assert!(species.contains("dog_bot"));
        assert!(species.contains("dragon_bot"));
        assert!(species.contains("wild_dragon"));

        let lava_min_x = w
            .lava_tiles
            .iter()
            .map(|(x, _)| *x as f32 * TILE_SIZE as f32)
            .fold(f32::INFINITY, f32::min);
        let lava_max_x = w
            .lava_tiles
            .iter()
            .map(|(x, _)| (*x + 1) as f32 * TILE_SIZE as f32)
            .fold(f32::NEG_INFINITY, f32::max);

        for a in &animals {
            assert!(a.min_x < a.max_x);
            assert!(a.x >= a.min_x && a.x <= a.max_x);
            if !a.is_flying {
                let overlaps_lava = a.max_x >= lava_min_x && a.min_x <= lava_max_x;
                assert!(!overlaps_lava, "{} must not overlap lava", a.sprite_id);
            }
        }

        let start_xs: Vec<f32> = animals.iter().map(|a| a.x).collect();
        for step in 0..600 {
            let elapsed = step as f32 * 0.016;
            for a in &mut animals {
                a.step(0.016, elapsed);
                assert!(a.x >= a.min_x && a.x <= a.max_x);
            }
        }
        let moved = animals
            .iter()
            .zip(start_xs.iter())
            .filter(|(a, sx)| (a.x - *sx).abs() > 1.0)
            .count();
        assert!(moved >= 5, "active animals should walk/run smoothly");

        let mut seen = std::collections::BTreeSet::new();
        let mut dragon_ran = false;
        let mut wild_dragon_ran = false;
        let mut dragon_soared = false;
        let mut wild_dragon_soared = false;
        let mut sleep_count = 0usize;
        for cycle in 0..24 {
            let elapsed = 20.0 + cycle as f32 * 200.0;
            for a in &mut animals {
                a.state_remaining_sec = 0.02;
                a.step(0.05, elapsed);
                seen.insert(a.behavior);
                assert!(a.x >= a.min_x && a.x <= a.max_x);
                match a.behavior {
                    AmbientAnimalState::Walk => assert!(a.state_duration_sec >= 180.0),
                    AmbientAnimalState::Run => {
                        assert!(a.state_duration_sec >= 55.0);
                        if a.sprite_id == "dragon_bot" {
                            dragon_ran = true;
                        }
                        if a.sprite_id == "wild_dragon" {
                            wild_dragon_ran = true;
                        }
                    }
                    AmbientAnimalState::Sleep => {
                        assert!(
                            (600.0..=3600.0).contains(&a.state_duration_sec),
                            "sleep must be 10..60 minutes, got {}",
                            a.state_duration_sec
                        );
                        sleep_count += 1;
                    }
                    AmbientAnimalState::Fly => {
                        a.step(0.05, elapsed + 1.0);
                        if a.sprite_id == "dragon_bot" && a.y < a.base_y - 30.0 {
                            dragon_soared = true;
                        }
                        if a.sprite_id == "wild_dragon" && a.y < a.base_y - 30.0 {
                            wild_dragon_soared = true;
                        }
                    }
                    _ => {}
                }
            }
        }
        assert!(dragon_ran, "dragon_bot should run");
        assert!(wild_dragon_ran, "wild_dragon should run");
        assert!(dragon_soared, "dragon_bot should take off and soar");
        assert!(wild_dragon_soared, "wild_dragon should take off and soar");
        assert_eq!(AmbientAnimalState::BuildSnowman.clip_name(), "build_snowman");
        assert!(seen.contains(&AmbientAnimalState::Special));
        assert!(sleep_count > 0, "animals should enter 10-60 min sleep");
    }

    #[test]
    fn ambient_npcs_follow_nest_sleep_and_morning_meal_schedule_safely() {
        assert_eq!(schedule_phase_for(22.0 * 3600.0 + 59.0 * 60.0), AmbientSchedulePhase::FreeRoam);
        assert_eq!(schedule_phase_for(23.0 * 3600.0), AmbientSchedulePhase::NestSleep);
        assert_eq!(schedule_phase_for(2.0 * 3600.0), AmbientSchedulePhase::NestSleep);
        assert_eq!(schedule_phase_for(6.0 * 3600.0), AmbientSchedulePhase::MorningMeal);
        assert_eq!(schedule_phase_for(6.0 * 3600.0 + 29.0 * 60.0), AmbientSchedulePhase::MorningMeal);
        assert_eq!(schedule_phase_for(6.5 * 3600.0), AmbientSchedulePhase::FreeRoam);

        let w = RealmWorld::build(12);
        let sleep_spawn = build_ambient_animals_for_time(&w, 23.5 * 3600.0);
        assert_eq!(sleep_spawn.len(), 9);
        for a in &sleep_spawn {
            assert_eq!(a.behavior, AmbientAnimalState::Sleep);
            assert!(a.settled_in_schedule_spot);
            assert!((a.x - a.nest_spot_x).abs() <= 0.1);
            assert!((a.y - a.nest_spot_y).abs() <= 0.1);
        }

        let meal_spawn = build_ambient_animals_for_time(&w, 6.25 * 3600.0);
        for a in &meal_spawn {
            assert_eq!(a.behavior, AmbientAnimalState::Eat);
            assert_eq!(a.anim_name(), "eat");
            assert!(a.settled_in_schedule_spot);
            assert!((a.x - a.dining_spot_x).abs() <= 0.1);
        }

        let lava_min_x = w
            .lava_tiles
            .iter()
            .map(|(x, _)| *x as f32 * TILE_SIZE as f32)
            .fold(f32::INFINITY, f32::min);
        let lava_max_x = w
            .lava_tiles
            .iter()
            .map(|(x, _)| (*x + 1) as f32 * TILE_SIZE as f32)
            .fold(f32::NEG_INFINITY, f32::max);

        // Simulasi transisi penuh: 22:59 -> 23:00 (tidur di sarang) -> 06:00 (makan) -> 06:30 (pulang)
        let mut animals = build_ambient_animals(&w);
        let mut elapsed = 0.0f32;
        for _ in 0..3600 {
            elapsed += 0.05;
            for a in &mut animals {
                a.step_with_schedule(0.05, elapsed, AmbientSchedulePhase::NestSleep);
                if a.x >= lava_min_x && a.x <= lava_max_x {
                    assert!(a.y < w.spawn_y - 20.0, "{} touched lava on commute to nest", a.sprite_id);
                }
            }
        }
        for a in &animals {
            assert_eq!(a.behavior, AmbientAnimalState::Sleep);
            assert!(a.settled_in_schedule_spot);
            assert!((a.x - a.nest_spot_x).abs() <= 0.5);
        }

        for _ in 0..1200 {
            elapsed += 0.05;
            for a in &mut animals {
                a.step_with_schedule(0.05, elapsed, AmbientSchedulePhase::MorningMeal);
            }
        }
        for a in &animals {
            assert_eq!(a.behavior, AmbientAnimalState::Eat);
            assert_eq!(a.anim_name(), "eat");
            assert!(a.settled_in_schedule_spot);
            assert!((a.x - a.dining_spot_x).abs() <= 0.5);
        }

        for _ in 0..3600 {
            elapsed += 0.05;
            for a in &mut animals {
                a.step_with_schedule(0.05, elapsed, AmbientSchedulePhase::FreeRoam);
                if a.x >= lava_min_x && a.x <= lava_max_x {
                    assert!(a.y < w.spawn_y - 20.0, "{} touched lava returning home", a.sprite_id);
                }
            }
        }
        for a in &animals {
            assert!(a.x >= a.min_x && a.x <= a.max_x, "{} failed to return home", a.sprite_id);
        }
    }

    #[test]
    fn cat_and_dog_climb_platforms_and_living_interactions_work_safely() {
        let w = RealmWorld::build(12);
        let mut animals = build_ambient_animals(&w);
        let lower_plat_y = (LOWER_BOOTH_ROW * TILE_SIZE) as f32;
        let center_tx = (w.zones.hell_end_tile_x + 1 + w.zones.heaven_start_tile_x - 1) / 2;
        let booth_edge_x = (center_tx + 4) as f32 * TILE_SIZE as f32 + 16.0;

        let cat_idx = animals.iter().position(|a| a.sprite_id == "cat_bot").unwrap();
        let dog_idx = animals.iter().position(|a| a.sprite_id == "dog_bot").unwrap();
        let wyrm_idx = animals.iter().position(|a| a.sprite_id == "wild_dragon").unwrap();
        let bat_idx = animals.iter().position(|a| a.sprite_id == "bat_bot").unwrap();

        assert!(animals[cat_idx].can_climb_platforms);
        assert!(animals[dog_idx].can_climb_platforms);
        animals[cat_idx].x = booth_edge_x;
        animals[cat_idx].y = w.spawn_y;
        assert!(animals[cat_idx].trigger_platform_jump_for_test(true));
        let mut t = 0.0f32;
        for _ in 0..90 {
            t += 0.016;
            animals[cat_idx].step_with_schedule_and_map(
                0.016,
                t,
                AmbientSchedulePhase::FreeRoam,
                Some(&w.map),
            );
        }
        assert!((animals[cat_idx].surface_y - lower_plat_y).abs() <= 0.5);
        assert!((animals[cat_idx].y - lower_plat_y).abs() <= 0.5);
        assert!(!animals[cat_idx].is_airborne());

        // Test Dragon Wing Bite drag + tap/hold escape
        let mut engine = LivingWorldInteraction::with_seed(42);
        let mut px = w.spawn_x + 96.0;
        let py = w.spawn_y;
        engine.trigger_for_test(wyrm_idx, &mut animals, NpcInteractionKind::DragonWingBite, px, py, &w);
        assert!(engine.is_player_grabbed());
        assert_eq!(animals[wyrm_idx].behavior, AmbientAnimalState::Mischief);

        let mut broke_free = false;
        for _ in 0..12 {
            engine.register_escape_tap();
            let step = engine.step(
                0.05,
                px,
                py,
                true,
                0.0,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                AmbientSchedulePhase::FreeRoam,
                &w,
                &mut animals,
            );
            if let Some(nx) = step.override_player_x {
                px = nx;
            }
            if !engine.is_player_grabbed() {
                broke_free = true;
                assert_eq!(engine.player_reaction, PlayerReactionKind::Angry);
                break;
            }
        }
        assert!(broke_free, "tap-tap escape should break free from dragon wing bite");

        // Test Bat Crown Perch
        engine.clear(&mut animals);
        engine.trigger_for_test(bat_idx, &mut animals, NpcInteractionKind::BatCrownPerch, px, py, &w);
        assert_eq!(engine.perched_bat_index(), Some(bat_idx));
        assert!((animals[bat_idx].x - px).abs() <= 0.5);
        assert!(animals[bat_idx].y < py - 50.0);
        engine.step(
            0.05,
            px,
            py,
            true,
            0.0,
            false,
            false,
            false,
            false,
            false,
            false,
            false,
            AmbientSchedulePhase::NestSleep,
            &w,
            &mut animals,
        );
        assert!(engine.perched_bat_index().is_none());
    }
}
