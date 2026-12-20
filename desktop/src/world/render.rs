//! Renderer dunia: port `ParallaxBackgroundRenderer`, `TileMapRenderer`, `CharacterRenderer`,
//! serta gelembung komik putih Growtopia (`AgentSpeechBubbleOverlay`) yang bisa diklik langsung.

use eframe::egui::{Color32, FontId, Painter, Pos2, Rect, Stroke, Vec2, pos2, vec2};

use super::{GROUND_SURFACE_ROW, RealmWorld, TILE_SIZE, TileType, Zone};
use crate::assets::{CharacterAtlas, Sheet, WorldAssets, ZoneBackground};
use crate::ssh::tmux::AgentStatus;
use crate::theme;

const BG_WORLD_TOP_Y: f32 = (GROUND_SURFACE_ROW * TILE_SIZE) as f32 - 264.0;
const HELL_ZENITH: Color32 = Color32::from_rgb(0x12, 0x0D, 0x18);
const EARTH_ZENITH: Color32 = Color32::from_rgb(0x26, 0x5B, 0xB8);
const HEAVEN_ZENITH: Color32 = Color32::from_rgb(0x54, 0xA8, 0xFF);
const BEDROCK_BOTTOM: Color32 = Color32::from_rgb(0x12, 0x0D, 0x18);
const SHADOW: Color32 = Color32::from_rgba_premultiplied(0x03, 0x03, 0x06, 0x78);
const SECONDS_PER_DAY: f32 = 86_400.0;
const VISIBLE_ELEVATION_CUTOFF: f32 = -0.22;

/// Menghitung sudut orbit 24 jam `(sun_angle_rad, moon_angle_rad)` dari detik lokal hari berjalan.
pub fn celestial_angles(seconds_of_day: f32) -> (f32, f32) {
    let wrapped = seconds_of_day.rem_euclid(SECONDS_PER_DAY);
    let frac = wrapped / SECONDS_PER_DAY;
    let sun_angle = (0.75 - frac) * std::f32::consts::TAU;
    let moon_angle = sun_angle + std::f32::consts::PI;
    (sun_angle, moon_angle)
}

const HORIZON_WORLD_Y: f32 = BG_WORLD_TOP_Y + 96.0;
const ZENITH_WORLD_Y: f32 = BG_WORLD_TOP_Y - 120.0;
const ORBIT_RADIUS_WORLD_Y: f32 = HORIZON_WORLD_Y - ZENITH_WORLD_Y;

/// Menghitung posisi dunia `(world_x, world_y)` benda langit agar menyatu di langit dunia
/// tanpa mengikuti pergerakan kamera/karakter.
pub fn celestial_world_pos(angle_rad: f32, hell_end_world_x: f32, heaven_start_world_x: f32) -> (f32, f32) {
    let earth_center_x = (hell_end_world_x + heaven_start_world_x) * 0.5;
    let radius_x = ((heaven_start_world_x - hell_end_world_x) * 0.5 * 0.80).max(160.0);
    let wx = earth_center_x + angle_rad.cos() * radius_x;
    let wy = HORIZON_WORLD_Y - angle_rad.sin() * ORBIT_RADIUS_WORLD_Y;
    (wx, wy)
}

/// Faktor malam penuh zona Bumi (`0.0` = siang cerah, `1.0` = tengah malam).
pub fn earth_night_factor(sun_elevation: f32) -> f32 {
    ((0.18 - sun_elevation) / 0.40).clamp(0.0, 1.0)
}

/// Faktor fajar/senja zona Bumi (`1.0` saat matahari terbit/terbenam, `0.0` saat siang/tengah malam).
pub fn earth_twilight_factor(sun_elevation: f32) -> f32 {
    (1.0 - sun_elevation.abs() / 0.28).clamp(0.0, 1.0)
}

/// Menghitung opasitas nuansa malam dan senja `(night_alpha, twilight_alpha)` pada langit Bumi.
pub fn earth_sky_tints(sun_elevation: f32) -> (f32, f32) {
    let night_alpha = earth_night_factor(sun_elevation) * 0.88;
    let twilight_alpha = earth_twilight_factor(sun_elevation) * 0.34;
    (night_alpha, twilight_alpha)
}

/// Menentukan apakah satu obor pada indeks `torch_idx` sedang menyala berdasarkan jadwal 24 jam:
/// - Neraka & Surga selalu menyala.
/// - Bumi padam pada pagi-siang (`06:00..17:00`), menyala bergantian satu per satu pada sore
///   (`17:00..18:00`), dan menyala penuh pada malam hingga subuh (`18:00..06:00`).
pub fn is_torch_lit(world: &RealmWorld, torch_idx: usize, day_seconds: f32) -> bool {
    let Some(torch) = world.torches.get(torch_idx) else {
        return true;
    };
    if torch.zone != Zone::Earth {
        return true;
    }
    let wrapped = day_seconds.rem_euclid(SECONDS_PER_DAY);
    let morning_sec = 6.0 * 3600.0;
    let evening_start_sec = 17.0 * 3600.0;
    let evening_end_sec = 18.0 * 3600.0;
    if wrapped >= evening_end_sec || wrapped < morning_sec {
        return true;
    }
    if wrapped < evening_start_sec {
        return false;
    }
    let mut total_earth = 0usize;
    let mut order_opt = None;
    for (i, t) in world.torches.iter().enumerate() {
        if t.zone == Zone::Earth {
            if i == torch_idx {
                order_opt = Some(total_earth);
            }
            total_earth += 1;
        }
    }
    if total_earth == 0 {
        return true;
    }
    let Some(order) = order_opt else {
        return true;
    };
    let slot_dur = (evening_end_sec - evening_start_sec) / total_earth as f32;
    wrapped >= evening_start_sec + order as f32 * slot_dur
}

/// Intensitas cahaya obor/lentera (`0.0..1.0`) berdasarkan zona, elevasi matahari, dan status nyala.
pub fn torch_light_intensity_lit(zone: Zone, sun_elevation: f32, is_lit: bool) -> f32 {
    if !is_lit {
        return 0.0;
    }
    match zone {
        Zone::Earth => {
            let nf = earth_night_factor(sun_elevation);
            let tf = earth_twilight_factor(sun_elevation) * 0.65;
            0.55 + 0.45 * nf.max(tf)
        }
        Zone::Hell => 0.58,
        Zone::Heaven => 0.42,
    }
}

/// Intensitas cahaya obor/lentera (`0.0..1.0`) berdasarkan zona dan elevasi matahari.
#[cfg(test)]
pub fn torch_light_intensity(zone: Zone, sun_elevation: f32) -> f32 {
    if zone == Zone::Earth {
        let nf = earth_night_factor(sun_elevation);
        let tf = earth_twilight_factor(sun_elevation);
        if nf.max(tf) <= 0.001 {
            return 0.0;
        }
    }
    torch_light_intensity_lit(zone, sun_elevation, true)
}

/// Kamera + konversi koordinat. Semua hitungan dilakukan dalam piksel FISIK (bukan `points`)
/// agar skala integer tetap tajam walau Windows display scaling 125%/150%.
pub struct View {
    pub origin: Pos2, // pojok kiri atas viewport (points)
    pub ppp: f32,     // pixels per point
    pub scale: f32,   // piksel fisik per piksel dunia (integer)
    pub cam_x: f32,   // kiri-atas kamera (piksel dunia)
    pub cam_y: f32,
    pub vw_px: f32, // lebar viewport (piksel fisik)
    pub vh_px: f32,
}

impl View {
    /// Port `computeIntegerWorldScale` (landscape → target lebar 640 px dunia).
    pub fn integer_scale(vw_px: f32, vh_px: f32, world_h: f32) -> f32 {
        let by_width = (vw_px / 640.0).floor().max(1.0);
        let min_for_height = (vh_px / world_h).ceil().max(1.0);
        by_width.max(min_for_height)
    }

    pub fn visible_w(&self) -> f32 {
        self.vw_px / self.scale
    }
    pub fn visible_h(&self) -> f32 {
        self.vh_px / self.scale
    }

    /// Piksel fisik (relatif viewport) → posisi egui (points).
    pub fn p(&self, x_px: f32, y_px: f32) -> Pos2 {
        pos2(self.origin.x + x_px / self.ppp, self.origin.y + y_px / self.ppp)
    }

    /// Koordinat dunia → piksel fisik (dibulatkan, setara `roundToInt()` di Android).
    pub fn w2px(&self, wx: f32, wy: f32) -> (f32, f32) {
        (((wx - self.cam_x) * self.scale).round(), ((wy - self.cam_y) * self.scale).round())
    }

    /// Mengonversi hitbox objek dunia (berjangkar di kaki-tengah) menjadi `Rect` egui (points) untuk klik langsung.
    pub fn world_hit_rect(&self, wx: f32, wy: f32, half_w_world: f32, height_world: f32) -> Rect {
        let (x0, y0) = self.w2px(wx - half_w_world, wy - height_world);
        let (x1, y1) = self.w2px(wx + half_w_world, wy);
        Rect::from_min_max(self.p(x0, y0), self.p(x1, y1))
    }

    fn rect_px(&self, x: f32, y: f32, w: f32, h: f32) -> Rect {
        Rect::from_min_max(self.p(x, y), self.p(x + w, y + h))
    }
}

fn blit(painter: &Painter, view: &View, sheet: &Sheet, src: Rect, dst_px: Rect, flip_x: bool) {
    let mut uv = Rect::from_min_max(
        pos2(src.min.x / sheet.w, src.min.y / sheet.h),
        pos2(src.max.x / sheet.w, src.max.y / sheet.h),
    );
    if flip_x {
        std::mem::swap(&mut uv.min.x, &mut uv.max.x);
    }
    let dst = view.rect_px(dst_px.min.x, dst_px.min.y, dst_px.width(), dst_px.height());
    painter.image(sheet.tex.id(), dst, uv, Color32::WHITE);
}

fn blit_cell(
    painter: &Painter,
    view: &View,
    sheet: &Sheet,
    index: u32,
    grid: (u32, f32, f32),
    dst_px: Rect,
    flip: bool,
) {
    let (cols, cw, ch) = grid;
    let col = (index % cols) as f32;
    let row = (index / cols) as f32;
    let src = Rect::from_min_size(pos2(col * cw, row * ch), vec2(cw, ch));
    blit(painter, view, sheet, src, dst_px, flip);
}

// ---------------------------------------------------------------- background

pub fn draw_background(
    painter: &Painter,
    view: &View,
    world: &RealmWorld,
    assets: &WorldAssets,
    day_seconds: f32,
    elapsed_ms: u64,
) {
    painter.rect_filled(view.rect_px(0.0, 0.0, view.vw_px, view.vh_px), 0.0, BEDROCK_BOTTOM);
    let hell_seam =
        ((world.zones.hell_end_world_x() - view.cam_x) * view.scale).round().clamp(0.0, view.vw_px);
    let heaven_seam = ((world.zones.heaven_start_world_x() - view.cam_x) * view.scale)
        .round()
        .clamp(hell_seam, view.vw_px);
    let bg = &assets.backgrounds;
    let earth_world_x = (world.zones.hell_end_world_x(), world.zones.heaven_start_world_x());
    draw_zone_span(painter, view, &bg.hell, HELL_ZENITH, false, earth_world_x, 0.0, hell_seam, assets, day_seconds, elapsed_ms);
    draw_zone_span(painter, view, &bg.earth, EARTH_ZENITH, true, earth_world_x, hell_seam, heaven_seam, assets, day_seconds, elapsed_ms);
    draw_zone_span(painter, view, &bg.heaven, HEAVEN_ZENITH, false, earth_world_x, heaven_seam, view.vw_px, assets, day_seconds, elapsed_ms);
}

#[allow(clippy::too_many_arguments)]
fn draw_zone_span(
    painter: &Painter,
    view: &View,
    zone: &ZoneBackground,
    zenith: Color32,
    is_earth: bool,
    earth_world_x: (f32, f32),
    left: f32,
    right: f32,
    assets: &WorldAssets,
    day_seconds: f32,
    elapsed_ms: u64,
) {
    if right <= left {
        return;
    }
    let spec = &assets.backgrounds.spec;
    let clipped = painter.with_clip_rect(view.rect_px(left, 0.0, right - left, view.vh_px));
    let top = ((BG_WORLD_TOP_Y - view.cam_y) * view.scale).round();
    if top > 0.0 {
        clipped.rect_filled(view.rect_px(left, 0.0, right - left, top), 0.0, zenith);
    }
    let sw = (spec.width * view.scale).round().max(1.0);
    let sh = (spec.height * view.scale).round().max(1.0);

    // 1. Layer langit dasar (0x parallax)
    draw_bg_tiled_layer(&clipped, view, &zone.sky, spec.parallax_speeds.sky, left, right, top, sw, sh);

    // 2. Nuansa langit real-time + bintang dunia (Bumi) + orbit dunia Matahari & Bulan Robotik
    let (sun_angle, moon_angle) = celestial_angles(day_seconds);
    let sun_elev = sun_angle.sin();
    let night_factor = earth_night_factor(sun_elev);
    let twilight_factor = earth_twilight_factor(sun_elev);
    if is_earth {
        let (night_alpha, twilight_alpha) = earth_sky_tints(sun_elev);
        if night_alpha > 0.005 {
            let a = (night_alpha * 255.0).round().clamp(0.0, 255.0) as u8;
            clipped.rect_filled(
                view.rect_px(left, 0.0, right - left, view.vh_px),
                0.0,
                Color32::from_rgba_unmultiplied(0x06, 0x0A, 0x1C, a),
            );
        }
        if twilight_alpha > 0.005 {
            let a = (twilight_alpha * 255.0).round().clamp(0.0, 255.0) as u8;
            clipped.rect_filled(
                view.rect_px(left, 0.0, right - left, view.vh_px),
                0.0,
                Color32::from_rgba_unmultiplied(0xFF, 0x8A, 0x30, a),
            );
        }
        if night_factor > 0.05 {
            draw_earth_night_stars(&clipped, view, earth_world_x, left, right, night_factor, elapsed_ms);
        }
    }

    let cull_margin = 96.0 * view.scale;
    if sun_angle.sin() >= VISIBLE_ELEVATION_CUTOFF {
        let (wx, wy) = celestial_world_pos(sun_angle, earth_world_x.0, earth_world_x.1);
        let (cx, cy) = view.w2px(wx, wy);
        if cx >= left - cull_margin && cx <= right + cull_margin {
            draw_celestial_body(&clipped, view, &assets.celestial_sun, (0xFF, 0xD8, 0x4D), cx, cy, elapsed_ms);
        }
    }
    if moon_angle.sin() >= VISIBLE_ELEVATION_CUTOFF {
        let (wx, wy) = celestial_world_pos(moon_angle, earth_world_x.0, earth_world_x.1);
        let (cx, cy) = view.w2px(wx, wy);
        if cx >= left - cull_margin && cx <= right + cull_margin {
            draw_celestial_body(&clipped, view, &assets.celestial_moon, (0x7F, 0xD9, 0xFF), cx, cy, elapsed_ms);
        }
    }

    // 3. Layer gunung/pulau jauh (0.2x) dan pepohonan/tebing dekat (0.5x)
    for (layer, speed) in [
        (&zone.far, spec.parallax_speeds.far),
        (&zone.near, spec.parallax_speeds.near),
    ] {
        draw_bg_tiled_layer(&clipped, view, layer, speed, left, right, top, sw, sh);
    }

    if is_earth {
        if night_factor > 0.01 {
            let a = (night_factor * 0.64 * 255.0).round().clamp(0.0, 255.0) as u8;
            clipped.rect_filled(
                view.rect_px(left, 0.0, right - left, view.vh_px),
                0.0,
                Color32::from_rgba_unmultiplied(0x04, 0x07, 0x16, a),
            );
        }
        if twilight_factor > 0.01 {
            let a = (twilight_factor * 0.12 * 255.0).round().clamp(0.0, 255.0) as u8;
            clipped.rect_filled(
                view.rect_px(left, 0.0, right - left, view.vh_px),
                0.0,
                Color32::from_rgba_unmultiplied(0xFF, 0x7A, 0x26, a),
            );
        }
    }
}

fn draw_earth_night_stars(
    painter: &Painter,
    view: &View,
    earth_world_x: (f32, f32),
    left: f32,
    right: f32,
    night_factor: f32,
    elapsed_ms: u64,
) {
    let earth_start = earth_world_x.0;
    let earth_span_w = (earth_world_x.1 - earth_start).max(320.0);
    let min_wy = BG_WORLD_TOP_Y - 220.0;
    let span_wh = (HORIZON_WORLD_Y - 24.0 - min_wy).max(120.0);
    let time_s = elapsed_ms as f32 * 0.004;
    for idx in 0..48u32 {
        let wx = earth_start + ((idx * 137 + 41) % 997) as f32 / 997.0 * earth_span_w;
        let wy = min_wy + ((idx * 251 + 19) % 887) as f32 / 887.0 * span_wh;
        let (sx, sy) = view.w2px(wx, wy);
        if sx < left - 4.0 || sx > right + 4.0 || sy < -4.0 || sy > view.vh_px + 4.0 {
            continue;
        }
        let twinkle = 0.45 + 0.55 * (0.5 + 0.5 * (time_s + idx as f32 * 1.37).sin());
        let alpha = (night_factor * twinkle * 0.88).clamp(0.0, 1.0);
        if alpha <= 0.02 {
            continue;
        }
        let a = (alpha * 255.0).round().clamp(0.0, 255.0) as u8;
        let col = if idx.is_multiple_of(3) {
            Color32::from_rgba_unmultiplied(0xC8, 0xEF, 0xFF, a)
        } else {
            Color32::from_rgba_unmultiplied(0xF7, 0xF8, 0xFC, a)
        };
        let sz = if idx.is_multiple_of(5) { 2.0 } else { 1.0 } * view.scale;
        painter.rect_filled(view.rect_px(sx.round(), sy.round(), sz, sz), 0.0, col);
    }
}

/// Menggambar selubung gelap malam Bumi serta pendaran cahaya obor & lentera yang berkedip hangat.
pub fn draw_night_and_torch_lighting(
    painter: &Painter,
    view: &View,
    world: &RealmWorld,
    day_seconds: f32,
    elapsed_ms: u64,
) {
    let (sun_angle, _) = celestial_angles(day_seconds);
    let sun_elev = sun_angle.sin();
    let night_factor = earth_night_factor(sun_elev);
    let twilight_factor = earth_twilight_factor(sun_elev);

    let earth_left =
        ((world.zones.hell_end_world_x() - view.cam_x) * view.scale).round().clamp(0.0, view.vw_px);
    let earth_right = ((world.zones.heaven_start_world_x() - view.cam_x) * view.scale)
        .round()
        .clamp(earth_left, view.vw_px);
    if earth_right > earth_left {
        if night_factor > 0.02 {
            let a = (night_factor * 0.64 * 255.0).round().clamp(0.0, 255.0) as u8;
            painter.rect_filled(
                view.rect_px(earth_left, 0.0, earth_right - earth_left, view.vh_px),
                0.0,
                Color32::from_rgba_unmultiplied(0x03, 0x06, 0x14, a),
            );
        }
        if twilight_factor > 0.04 {
            let a = (twilight_factor * 0.07 * 255.0).round().clamp(0.0, 255.0) as u8;
            painter.rect_filled(
                view.rect_px(earth_left, 0.0, earth_right - earth_left, view.vh_px),
                0.0,
                Color32::from_rgba_unmultiplied(0xFF, 0x7A, 0x26, a),
            );
        }
    }

    if night_factor > 0.05 {
        let (dx, dy) = view.w2px(world.spawn_x, world.spawn_y - 22.0);
        let door_pt = view.p(dx, dy);
        let r_pt = (52.0 * view.scale) / view.ppp;
        let a = (night_factor * 0.14 * 255.0).round().clamp(0.0, 255.0) as u8;
        painter.circle_filled(door_pt, r_pt, Color32::from_rgba_unmultiplied(0xFF, 0xE5, 0x99, a));
    }

    let glow_margin = 120.0 * view.scale;
    for (idx, torch) in world.torches.iter().enumerate() {
        let lit = is_torch_lit(world, idx, day_seconds);
        let intensity = torch_light_intensity_lit(torch.zone, sun_elev, lit);
        if intensity <= 0.05 {
            continue;
        }
        let (cx, cy) = view.w2px(torch.x, torch.y - 10.0);
        if cx < -glow_margin || cx > view.vw_px + glow_margin || cy < -glow_margin || cy > view.vh_px + glow_margin {
            continue;
        }
        let t = elapsed_ms as f32;
        let flicker = 1.0
            + 0.06 * (t * 0.011 + idx as f32 * 1.9).sin()
            + 0.03 * (t * 0.019 + idx as f32 * 0.7).cos();
        let center_pt = view.p(cx, cy);
        let is_heaven = torch.zone == Zone::Heaven;
        let outer = if is_heaven { (0x9A, 0xDB, 0xF8) } else { (0xFF, 0x6A, 0x1A) };
        let mid = if is_heaven { (0xFF, 0xE5, 0x8F) } else { (0xFF, 0xB2, 0x38) };
        let core = if is_heaven { (0xF7, 0xF8, 0xFC) } else { (0xFF, 0xF3, 0x94) };
        for (rgb, rad_world, base_alpha) in [
            (outer, 96.0_f32, 0.16_f32),
            (mid, 58.0_f32, 0.24_f32),
            (core, 26.0_f32, 0.30_f32),
        ] {
            let r_pt = (rad_world * view.scale * flicker) / view.ppp;
            let a = (base_alpha * intensity * 255.0).round().clamp(0.0, 255.0) as u8;
            painter.circle_filled(center_pt, r_pt, Color32::from_rgba_unmultiplied(rgb.0, rgb.1, rgb.2, a));
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn draw_bg_tiled_layer(
    painter: &Painter,
    view: &View,
    layer: &Sheet,
    speed: f32,
    left: f32,
    right: f32,
    top: f32,
    sw: f32,
    sh: f32,
) {
    let scroll = (view.cam_x * speed * view.scale).round();
    let mut x = -(scroll.rem_euclid(sw));
    while x < right {
        if x + sw > left {
            let src = Rect::from_min_size(Pos2::ZERO, vec2(layer.w, layer.h));
            blit(painter, view, layer, src, Rect::from_min_size(pos2(x, top), vec2(sw, sh)), false);
        }
        x += sw;
    }
}

fn draw_celestial_body(
    painter: &Painter,
    view: &View,
    atlas: &CharacterAtlas,
    halo_rgb: (u8, u8, u8),
    cx_px: f32,
    cy_px: f32,
    elapsed_ms: u64,
) {
    let spec = &atlas.spec;
    let frame = atlas.clip("idle").map(|c| c.frame_at(elapsed_ms)).unwrap_or(0);
    let dw = (spec.frame_width * view.scale).round().max(1.0);
    let dh = (spec.frame_height * view.scale).round().max(1.0);
    let ax = (spec.anchor.x * view.scale).round();
    let ay = (spec.anchor.y * view.scale).round();
    let center_pt = view.p(cx_px.round(), cy_px.round());
    let base_r_pt = (dw * 0.42) / view.ppp;
    let (hr, hg, hb) = halo_rgb;
    painter.circle_filled(
        center_pt,
        base_r_pt * 1.35,
        Color32::from_rgba_unmultiplied(hr, hg, hb, 31),
    );
    painter.circle_filled(
        center_pt,
        base_r_pt * 0.92,
        Color32::from_rgba_unmultiplied(hr, hg, hb, 56),
    );
    let dst = Rect::from_min_size(pos2(cx_px.round() - ax, cy_px.round() - ay), vec2(dw, dh));
    blit_cell(
        painter,
        view,
        &atlas.sheet,
        frame,
        (spec.columns.max(1), spec.frame_width, spec.frame_height),
        dst,
        false,
    );
}

// ---------------------------------------------------------------- tiles

pub fn draw_tiles(
    painter: &Painter,
    view: &View,
    world: &RealmWorld,
    assets: &WorldAssets,
    day_seconds: f32,
    elapsed_ms: u64,
) {
    let ts = &assets.tileset;
    let spec = &ts.spec;
    let cell = spec.tile_size;
    let map = &world.map;
    let t = TILE_SIZE as f32;
    let x0 = ((view.cam_x / t).floor() as i32 - 1).max(0);
    let y0 = ((view.cam_y / t).floor() as i32 - 1).max(0);
    let x1 = (((view.cam_x + view.visible_w()) / t).ceil() as i32 + 1).min(map.width - 1);
    let y1 = (((view.cam_y + view.visible_h()) / t).ceil() as i32 + 1).min(map.height - 1);

    let tile_dst = |tx: i32, ty: i32| {
        let (l, tp) = view.w2px(tx as f32 * t, ty as f32 * t);
        let (r, b) = view.w2px((tx + 1) as f32 * t, (ty + 1) as f32 * t);
        Rect::from_min_max(pos2(l, tp), pos2(r.max(l + 1.0), b.max(tp + 1.0)))
    };

    let tile_grid = (spec.columns, cell, cell);
    for ty in y0..=y1 {
        for tx in x0..=x1 {
            let bg = map.bg_at(tx, ty);
            if let Some(key) = bg.atlas_key() {
                blit_cell(painter, view, &ts.tiles, spec.tile_index(key), tile_grid, tile_dst(tx, ty), false);
            }
            let fg = map.tile_at(tx, ty);
            if fg == TileType::Air || fg == TileType::Lava {
                continue;
            }
            let mask = map.cardinal_mask(tx, ty);
            let index = match fg {
                TileType::ObsidianTop | TileType::ObsidianBrick => {
                    let fb = if mask & super::MASK_N == 0 {
                        "obsidian_top"
                    } else {
                        "obsidian_brick"
                    };
                    spec.autotile_index("obsidian", mask, fb)
                }
                TileType::GrassTop => spec.autotile_index("earth", mask, "grass_top"),
                TileType::CloudTop => spec.autotile_index("cloud", mask, "cloud_top"),
                other => spec.tile_index(other.atlas_key().unwrap_or("bedrock")),
            };
            blit_cell(painter, view, &ts.tiles, index, tile_grid, tile_dst(tx, ty), false);
        }
    }

    // Lava animasi (langkah 320 ms seperti Android).
    if let Some(lava) = spec.tiles.get("lava").filter(|l| !l.frames.is_empty()) {
        let idx = lava.frames[((elapsed_ms / 320) as usize) % lava.frames.len()];
        for &(tx, ty) in &world.lava_tiles {
            if tx >= x0 && tx <= x1 && ty >= y0 && ty <= y1 {
                blit_cell(painter, view, &ts.tiles, idx, tile_grid, tile_dst(tx, ty), false);
            }
        }
    }

    // Obor (Neraka & Bumi — padam di pagi/siang, nyala sore/malam) & lentera suci (Surga), langkah 160 ms.
    let step = (elapsed_ms / 160) as usize;
    for (idx_t, torch) in world.torches.iter().enumerate() {
        let lit = is_torch_lit(world, idx_t, day_seconds);
        let idx = if torch.zone == Zone::Heaven {
            let Some(entry) = spec.tiles.get("holy_lantern").filter(|e| !e.frames.is_empty()) else {
                continue;
            };
            entry.frames[step % entry.frames.len()]
        } else if !lit {
            if let Some(unlit) = spec.tiles.get("torch_unlit").and_then(|e| e.index) {
                unlit
            } else {
                continue;
            }
        } else {
            let Some(entry) = spec.tiles.get("torch").filter(|e| !e.frames.is_empty()) else {
                continue;
            };
            entry.frames[step % entry.frames.len()]
        };
        let (x, y) = view.w2px(torch.x - cell * 0.5, torch.y - cell * 0.75);
        let size = (cell * view.scale).round();
        blit_cell(
            painter,
            view,
            &ts.tiles,
            idx,
            tile_grid,
            Rect::from_min_size(pos2(x, y), vec2(size, size)),
            false,
        );
    }
}

// ---------------------------------------------------------------- props & characters

pub fn draw_prop(
    painter: &Painter,
    view: &View,
    assets: &WorldAssets,
    key: &str,
    wx: f32,
    wy: f32,
    open: bool,
) {
    let ts = &assets.tileset;
    let Some(prop) = ts.spec.props.get(key).filter(|p| !p.frames.is_empty()) else {
        return;
    };
    let frame = if open && prop.frames.len() > 1 {
        prop.frames[1]
    } else {
        prop.frames[0]
    };
    let cols = (ts.props.w / prop.w).max(1.0) as u32;
    let (ax, ay) = view.w2px(wx, wy);
    let dst = Rect::from_min_size(
        pos2(ax - (prop.anchor.x * view.scale).round(), ay - (prop.anchor.y * view.scale).round()),
        vec2((prop.w * view.scale).round(), (prop.h * view.scale).round()),
    );
    blit_cell(painter, view, &ts.props, frame, (cols, prop.w, prop.h), dst, false);
}

#[allow(clippy::too_many_arguments)]
pub fn draw_character(
    painter: &Painter,
    view: &View,
    atlas: &CharacterAtlas,
    wx: f32,
    wy: f32,
    facing_right: bool,
    anim: &str,
    elapsed_ms: u64,
    shadow: bool,
    ring_color: Option<Color32>,
) {
    let (ax, ay) = view.w2px(wx, wy);
    if shadow {
        let sw = (24.0 * view.scale).round();
        let shh = (6.0 * view.scale).round();
        let r = view.rect_px(ax - sw * 0.5, ay - shh * 0.4, sw, shh);
        painter.add(eframe::egui::Shape::ellipse_filled(r.center(), r.size() * 0.5, SHADOW));
    }
    if let Some(ring) = ring_color {
        let rw = (30.0 * view.scale).round();
        let r = view.rect_px(ax - rw * 0.5, ay - (5.0 * view.scale).round(), rw, (10.0 * view.scale).round());
        painter.add(eframe::egui::Shape::ellipse_stroke(r.center(), r.size() * 0.5, Stroke::new(2.0, ring)));
    }
    let spec = &atlas.spec;
    let frame = atlas.clip(anim).map(|c| c.frame_at(elapsed_ms)).unwrap_or(0);
    let dst = if facing_right {
        Rect::from_min_size(
            pos2((ax - spec.anchor.x * view.scale).round(), (ay - spec.anchor.y * view.scale).round()),
            vec2((spec.frame_width * view.scale).round(), (spec.frame_height * view.scale).round()),
        )
    } else {
        let right = (ax + spec.anchor.x * view.scale).round();
        let w = (spec.frame_width * view.scale).round();
        Rect::from_min_size(
            pos2(right - w, (ay - spec.anchor.y * view.scale).round()),
            vec2(w, (spec.frame_height * view.scale).round()),
        )
    };
    blit_cell(
        painter,
        view,
        &atlas.sheet,
        frame,
        (spec.columns, spec.frame_width, spec.frame_height),
        dst,
        !facing_right,
    );
}

const EMPTY_SLOT_HITBOX_W: f32 = 36.0;
const EMPTY_SLOT_HITBOX_H: f32 = 44.0;

/// Papan nama player bergaya Android (`drawPlayerNameplate`) dengan mahkota mini di atas kepala Devil.
pub fn draw_player_nametag(
    painter: &Painter,
    view: &View,
    wx: f32,
    wy: f32,
    head_clearance_world_px: f32,
    name: &str,
) {
    let (x, y) = view.w2px(wx, wy - head_clearance_world_px);
    let pos = view.p(x, y);
    let font = theme::pixel_font(12.5);
    let galley = painter.layout_no_wrap(name.to_owned(), font, theme::BUBBLE_WHITE);
    let crown_w = 12.0;
    let inner_gap = 5.0;
    let pad_h = 7.0;
    let pad_v = 3.0;
    let box_w = (pad_h * 2.0 + crown_w + inner_gap + galley.size().x).round();
    let box_h = (pad_v * 2.0 + galley.size().y.max(12.0)).round();
    let box_x = (pos.x - box_w * 0.5).round();
    let box_y = (pos.y - box_h).max(view.origin.y + 4.0).round();
    let rect = Rect::from_min_size(pos2(box_x, box_y), vec2(box_w, box_h));

    painter.rect_filled(rect.expand(2.0), 0.0, theme::OUTLINE);
    painter.rect_filled(rect, 0.0, theme::GOLD_BORDER);
    let inner = rect.shrink(2.0);
    painter.rect_filled(inner, 0.0, Color32::from_rgba_unmultiplied(0x18, 0x11, 0x24, 0xE2));
    painter.rect_filled(
        Rect::from_min_size(inner.min, vec2(inner.width(), 2.0)),
        0.0,
        theme::PANEL_BEVEL,
    );
    theme::draw_mini_crown(
        painter,
        Rect::from_min_size(pos2((rect.min.x + pad_h).round(), (rect.center().y - 5.0).round()), vec2(12.0, 10.0)),
    );
    painter.galley(
        pos2(
            (rect.min.x + pad_h + crown_w + inner_gap).round(),
            (rect.center().y - galley.size().y * 0.5).round(),
        ),
        galley,
        theme::BUBBLE_WHITE,
    );
}

/// Kotak hitbox garis kuning patah-patah (`36 × 44 px`) dengan ikon `+` di tengah pada bilik kosong (parity Android).
pub fn draw_empty_booth_hitbox(
    painter: &Painter,
    view: &View,
    booth_x: f32,
    booth_y: f32,
    is_focused: bool,
    elapsed_ms: u64,
) {
    let box_w = EMPTY_SLOT_HITBOX_W * view.scale;
    let box_h = EMPTY_SLOT_HITBOX_H * view.scale;
    let (left, top) = view.w2px(
        booth_x - EMPTY_SLOT_HITBOX_W * 0.5,
        booth_y - EMPTY_SLOT_HITBOX_H,
    );
    let right = left + box_w;
    let bottom = top + box_h;

    let stroke_px = view.scale.round().max(2.0);
    let dash_px = (4.0 * view.scale).round().max(4.0);
    let gap_px = (3.0 * view.scale).round().max(3.0);
    let pulse = if is_focused {
        0.78 + 0.22 * (0.5 + 0.5 * ((elapsed_ms as f32) * 0.007).sin())
    } else {
        0.68 + 0.20 * (0.5 + 0.5 * ((elapsed_ms as f32) * 0.0035).sin())
    };
    let dash_base = if is_focused { theme::GOLD_TRIM } else { theme::GOLD_BORDER };
    let dash_col = dash_base.gamma_multiply(pulse);
    let fill_col = theme::GOLD_BORDER.gamma_multiply(if is_focused { 0.16 } else { 0.08 });

    painter.rect_filled(view.rect_px(left, top, box_w, box_h), 0.0, fill_col);

    let corner_len = (dash_px + stroke_px).min(box_w * 0.30).min(box_h * 0.30);
    let step = dash_px + gap_px;

    // Siku sudut 4 penjuru
    painter.rect_filled(view.rect_px(left, top, corner_len, stroke_px), 0.0, dash_col);
    painter.rect_filled(view.rect_px(right - corner_len, top, corner_len, stroke_px), 0.0, dash_col);
    painter.rect_filled(view.rect_px(left, bottom - stroke_px, corner_len, stroke_px), 0.0, dash_col);
    painter.rect_filled(view.rect_px(right - corner_len, bottom - stroke_px, corner_len, stroke_px), 0.0, dash_col);

    let vert_start = top + stroke_px;
    let vert_corner_h = (corner_len - stroke_px).max(0.0);
    if vert_corner_h > 0.0 {
        painter.rect_filled(view.rect_px(left, vert_start, stroke_px, vert_corner_h), 0.0, dash_col);
        painter.rect_filled(view.rect_px(right - stroke_px, vert_start, stroke_px, vert_corner_h), 0.0, dash_col);
        painter.rect_filled(view.rect_px(left, bottom - corner_len, stroke_px, vert_corner_h), 0.0, dash_col);
        painter.rect_filled(view.rect_px(right - stroke_px, bottom - corner_len, stroke_px, vert_corner_h), 0.0, dash_col);
    }

    // Garis patah-patah horizontal atas & bawah
    let h_start = left + corner_len + gap_px;
    let h_limit = right - corner_len - gap_px;
    let mut x = h_start;
    while x < h_limit {
        let seg_w = dash_px.min(h_limit - x);
        if seg_w > 0.0 {
            painter.rect_filled(view.rect_px(x, top, seg_w, stroke_px), 0.0, dash_col);
            painter.rect_filled(view.rect_px(x, bottom - stroke_px, seg_w, stroke_px), 0.0, dash_col);
        }
        x += step;
    }

    // Garis patah-patah vertikal kiri & kanan
    let v_start = top + corner_len + gap_px;
    let v_limit = bottom - corner_len - gap_px;
    let mut y = v_start;
    while y < v_limit {
        let seg_h = dash_px.min(v_limit - y);
        if seg_h > 0.0 {
            painter.rect_filled(view.rect_px(left, y, stroke_px, seg_h), 0.0, dash_col);
            painter.rect_filled(view.rect_px(right - stroke_px, y, stroke_px, seg_h), 0.0, dash_col);
        }
        y += step;
    }

    // Simbol '+' piksel di tengah kotak hitbox
    let cx = (left + box_w * 0.5).round();
    let cy = (top + box_h * 0.5).round();
    let arm_len = (5.0 * view.scale).round().max(3.0);
    let thickness = view.scale.round().max(2.0);
    let pad = (0.5 * view.scale).round().max(1.0);

    painter.rect_filled(
        view.rect_px(
            cx - arm_len - pad,
            cy - thickness * 0.5 - pad,
            arm_len * 2.0 + pad * 2.0,
            thickness + pad * 2.0,
        ),
        0.0,
        theme::OUTLINE,
    );
    painter.rect_filled(
        view.rect_px(
            cx - thickness * 0.5 - pad,
            cy - arm_len - pad,
            thickness + pad * 2.0,
            arm_len * 2.0 + pad * 2.0,
        ),
        0.0,
        theme::OUTLINE,
    );
    painter.rect_filled(
        view.rect_px(cx - arm_len, cy - thickness * 0.5, arm_len * 2.0, thickness),
        0.0,
        dash_col,
    );
    painter.rect_filled(
        view.rect_px(cx - thickness * 0.5, cy - arm_len, thickness, arm_len * 2.0),
        0.0,
        dash_col,
    );
}

/// Menempatkan kotak gelembung di viewport dengan pemangkasan off-screen dan pencegahan tumpang tindih.
pub fn place_bubble_rect(
    anchor: Pos2,
    size: Vec2,
    viewport_rect: Rect,
    top_inset: f32,
    placed: &[Rect],
) -> Option<Rect> {
    if anchor.x < viewport_rect.left() - 60.0 || anchor.x > viewport_rect.right() + 60.0 {
        return None;
    }
    let min_x = viewport_rect.left() + 6.0;
    let max_x = (viewport_rect.right() - size.x - 6.0).max(min_x);
    let min_y = viewport_rect.top() + top_inset;
    let max_y = (viewport_rect.bottom() - size.y - 12.0).max(min_y);

    let x = (anchor.x - size.x * 0.5).clamp(min_x, max_x).round();
    let mut y = (anchor.y - size.y).clamp(min_y, max_y).round();
    let mut rect = Rect::from_min_size(pos2(x, y), size);

    for _ in 0..6 {
        let Some(other) = placed.iter().find(|o| rect.intersects(**o)) else {
            break;
        };
        let next_y = (other.min.y - size.y - 6.0).round().max(min_y);
        if (next_y - y).abs() < 0.5 {
            break;
        }
        y = next_y;
        rect = Rect::from_min_size(pos2(x, y), size);
    }

    Some(rect)
}

/// Gelembung komik putih Growtopia (`#F7F8FC`) di atas kepala bot agen. Mengembalikan `Some(Rect)` jika terlihat di layar.
#[allow(clippy::too_many_arguments)]
pub fn draw_agent_speech_bubble(
    painter: &Painter,
    view: &View,
    viewport_rect: Rect,
    top_inset: f32,
    placed: &mut Vec<Rect>,
    wx: f32,
    wy: f32,
    session_name: &str,
    status: AgentStatus,
    raw_snippet: &str,
    is_focused: bool,
    pulse_phase: f32,
) -> Option<Rect> {
    let cue = theme::resolve_agent_status_cue(status);
    let lines = theme::format_bubble_snippet_lines(raw_snippet, status);
    let is_waiting = status == AgentStatus::WaitingApproval;
    let bounce_px = if is_waiting { -pulse_phase * 3.0 } else { 0.0 };

    let title_galley = painter.layout_no_wrap(
        session_name.to_owned(),
        theme::pixel_font(12.5),
        cue.header_on_white,
    );
    let badge_galley = painter.layout_no_wrap(
        cue.short_badge.to_owned(),
        theme::mono_bold_font(10.0),
        cue.header_on_white,
    );
    let line_galleys: Vec<_> = lines
        .iter()
        .map(|line| painter.layout_no_wrap(line.clone(), FontId::monospace(11.0), theme::OUTLINE))
        .collect();

    let badge_w = badge_galley.size().x + 18.0;
    let header_w = title_galley.size().x + 8.0 + badge_w;
    let body_w = line_galleys
        .iter()
        .map(|g| g.size().x)
        .fold(0.0f32, f32::max);
    let content_w = header_w.max(body_w).clamp(122.0, 192.0);
    let pad_x = 9.0;
    let pad_top = 7.0;
    let tail_h = 7.0;
    let header_h = title_galley.size().y.max(16.0);
    let body_h: f32 = line_galleys.iter().map(|g| g.size().y + 1.5).sum();
    let total_w = content_w + pad_x * 2.0;
    let total_h = pad_top + header_h + 4.0 + body_h + 7.0 + tail_h;

    let (px, py) = view.w2px(wx, wy - 56.0);
    let anchor = view.p(px, py);
    let rect = place_bubble_rect(
        pos2(anchor.x, anchor.y + bounce_px),
        vec2(total_w, total_h),
        viewport_rect,
        top_inset,
        placed,
    )?;
    placed.push(rect);

    let rim = if is_waiting {
        Some(theme::GOLD_BORDER.gamma_multiply(0.6 + 0.4 * pulse_phase))
    } else if status == AgentStatus::Error {
        Some(theme::CRIMSON_DARK)
    } else if status == AgentStatus::Working {
        Some(theme::STATUS_WORKING)
    } else if is_focused {
        Some(theme::SAPPHIRE)
    } else {
        None
    };

    theme::draw_white_speech_bubble(painter, rect, tail_h, rim);

    // Header: nama sesi + chip status
    let hx = rect.min.x + pad_x;
    let hy = rect.min.y + pad_top;
    painter.galley(pos2(hx.round(), hy.round()), title_galley, cue.header_on_white);

    let chip_rect = Rect::from_min_size(
        pos2((rect.max.x - pad_x - badge_w).round(), (hy + 1.0).round()),
        vec2(badge_w, 15.0),
    );
    painter.rect_filled(chip_rect, 1.0, cue.header_on_white.gamma_multiply(0.12));
    painter.rect_stroke(
        chip_rect,
        1.0,
        Stroke::new(1.0, cue.header_on_white),
        eframe::egui::StrokeKind::Inside,
    );
    theme::draw_status_shape(
        painter,
        pos2(chip_rect.min.x + 6.5, chip_rect.center().y),
        7.0,
        cue.shape,
        cue.header_on_white,
    );
    painter.galley(
        pos2(
            (chip_rect.min.x + 13.0).round(),
            (chip_rect.center().y - badge_galley.size().y * 0.5).round(),
        ),
        badge_galley,
        cue.header_on_white,
    );

    // Isi output terbaru
    let mut ly = hy + header_h + 4.0;
    for g in line_galleys {
        let lh = g.size().y + 1.5;
        painter.galley(pos2(hx.round(), ly.round()), g, theme::OUTLINE);
        ly += lh;
    }

    Some(rect)
}

/// Gelembung komik putih Growtopia di atas Royal Butler.
#[allow(clippy::too_many_arguments)]
pub fn draw_butler_speech_bubble(
    painter: &Painter,
    view: &View,
    viewport_rect: Rect,
    top_inset: f32,
    placed: &mut Vec<Rect>,
    wx: f32,
    wy: f32,
    header_title: &str,
    headline: &str,
    title_color: Color32,
    rim_color: Color32,
    bounce_px: f32,
) -> Option<Rect> {
    let title_galley = painter.layout_no_wrap(header_title.to_owned(), theme::pixel_font(12.5), title_color);
    let body_galley = painter.layout_no_wrap(
        theme::format_bubble_snippet_lines(headline, AgentStatus::Idle)
            .into_iter()
            .next()
            .unwrap_or_default(),
        FontId::monospace(11.0),
        theme::OUTLINE,
    );
    let content_w = title_galley.size().x.max(body_galley.size().x).clamp(122.0, 190.0);
    let pad_x = 9.0;
    let pad_top = 7.0;
    let tail_h = 7.0;
    let total_w = content_w + pad_x * 2.0;
    let total_h = pad_top + title_galley.size().y + 3.0 + body_galley.size().y + 8.0 + tail_h;

    let (px, py) = view.w2px(wx, wy - 56.0);
    let anchor = view.p(px, py);
    let rect = place_bubble_rect(
        pos2(anchor.x, anchor.y + bounce_px),
        vec2(total_w, total_h),
        viewport_rect,
        top_inset,
        placed,
    )?;
    placed.push(rect);

    theme::draw_white_speech_bubble(painter, rect, tail_h, Some(rim_color));
    let ty = rect.min.y + pad_top;
    let th = title_galley.size().y;
    painter.galley(pos2((rect.min.x + pad_x).round(), ty.round()), title_galley, title_color);
    painter.galley(
        pos2((rect.min.x + pad_x).round(), (ty + th + 3.0).round()),
        body_galley,
        theme::OUTLINE,
    );
    Some(rect)
}

/// Gelembung komik putih untuk bilik kosong saat pemain berada di dekatnya.
#[allow(clippy::too_many_arguments)]
pub fn draw_empty_booth_bubble(
    painter: &Painter,
    view: &View,
    viewport_rect: Rect,
    top_inset: f32,
    placed: &mut Vec<Rect>,
    wx: f32,
    wy: f32,
    booth_title: &str,
) -> Option<Rect> {
    let title_galley = painter.layout_no_wrap(
        format!("[+] {booth_title}"),
        theme::pixel_font(12.5),
        theme::AMBER_DEEP,
    );
    let sub_galley = painter.layout_no_wrap(
        "Klik / [E] buat agen".to_owned(),
        FontId::monospace(11.0),
        theme::OUTLINE,
    );
    let content_w = title_galley.size().x.max(sub_galley.size().x).clamp(126.0, 186.0);
    let pad_x = 9.0;
    let pad_top = 7.0;
    let tail_h = 7.0;
    let total_w = content_w + pad_x * 2.0;
    let total_h = pad_top + title_galley.size().y + 3.0 + sub_galley.size().y + 8.0 + tail_h;

    let (px, py) = view.w2px(wx, wy - 48.0);
    let anchor = view.p(px, py);
    let rect = place_bubble_rect(
        anchor,
        vec2(total_w, total_h),
        viewport_rect,
        top_inset,
        placed,
    )?;
    placed.push(rect);

    theme::draw_white_speech_bubble(painter, rect, tail_h, Some(theme::GOLD_BORDER));
    let ty = rect.min.y + pad_top;
    let th = title_galley.size().y;
    painter.galley(
        pos2((rect.min.x + pad_x).round(), ty.round()),
        title_galley,
        theme::AMBER_DEEP,
    );
    painter.galley(
        pos2((rect.min.x + pad_x).round(), (ty + th + 3.0).round()),
        sub_galley,
        theme::OUTLINE,
    );
    Some(rect)
}

/// Bilah progres pelepasan diri (*tap/hold to break free*) di atas Devil saat digigit naga.
pub fn draw_escape_bar(
    painter: &Painter,
    view: &View,
    wx: f32,
    wy: f32,
    head_clearance: f32,
    progress: f32,
) {
    let clamped = progress.clamp(0.0, 1.0);
    let galley = painter.layout_no_wrap(
        "SAYAP DIGIGIT! TAP / TAHAN [SPACE] / [E]".to_owned(),
        theme::pixel_font(11.0),
        Color32::from_rgb(0xFF, 0xC8, 0x2E),
    );
    let pad_x = 8.0;
    let pad_y = 4.0;
    let bar_h = 6.0;
    let box_w = (galley.size().x + pad_x * 2.0).max(170.0);
    let box_h = pad_y * 2.0 + galley.size().y + 4.0 + bar_h;
    let (sx, sy) = view.w2px(wx, wy - head_clearance);
    let anchor = view.p(sx, sy);
    let left = (anchor.x - box_w * 0.5).round();
    let top = (anchor.y - box_h - 32.0).max(6.0).round();
    let box_rect = Rect::from_min_size(pos2(left, top), vec2(box_w, box_h));

    painter.rect_filled(box_rect.expand(2.0), 0.0, theme::OUTLINE);
    painter.rect_filled(box_rect, 0.0, Color32::from_rgb(0x4A, 0x14, 0x20));
    painter.rect_stroke(
        box_rect,
        0.0,
        Stroke::new(2.0, Color32::from_rgb(0xE6, 0x25, 0x3A)),
        eframe::egui::StrokeKind::Inside,
    );

    let text_x = (left + (box_w - galley.size().x) * 0.5).round();
    let text_y = (top + pad_y).round();
    painter.galley(pos2(text_x, text_y), galley, Color32::from_rgb(0xFF, 0xC8, 0x2E));

    let track_w = box_w - pad_x * 2.0;
    let track_rect = Rect::from_min_size(pos2(left + pad_x, text_y + 13.0), vec2(track_w, bar_h));
    painter.rect_filled(track_rect, 0.0, theme::OUTLINE);
    if clamped > 0.01 {
        let fill_w = ((track_w - 2.0) * clamped).max(2.0);
        let fill_rect = Rect::from_min_size(pos2(track_rect.min.x + 1.0, track_rect.min.y + 1.0), vec2(fill_w, bar_h - 2.0));
        painter.rect_filled(fill_rect, 0.0, Color32::from_rgb(0xFF, 0xC8, 0x2E));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn place_bubble_culls_offscreen_and_stacks_colliding_bubbles() {
        let viewport = Rect::from_min_size(pos2(0.0, 0.0), vec2(600.0, 400.0));
        let size = vec2(150.0, 58.0);

        assert!(place_bubble_rect(pos2(-65.0, 200.0), size, viewport, 62.0, &[]).is_none());
        assert!(place_bubble_rect(pos2(665.0, 200.0), size, viewport, 62.0, &[]).is_none());

        let r1 = place_bubble_rect(pos2(200.0, 260.0), size, viewport, 62.0, &[]).unwrap();
        let r2 = place_bubble_rect(pos2(215.0, 255.0), size, viewport, 62.0, &[r1]).unwrap();
        assert!(!r1.intersects(r2), "r1={r1:?} should not intersect r2={r2:?}");
        assert!(r2.min.y >= 62.0);
    }
}

#[cfg(test)]
mod celestial_tests {
    use super::*;

    #[test]
    fn celestial_angles_match_24h_solar_and_lunar_positions() {
        let (sun_dawn, moon_dawn) = celestial_angles(6.0 * 3600.0);
        assert!((sun_dawn.cos() - (-1.0)).abs() < 1e-4);
        assert!(sun_dawn.sin().abs() < 1e-4);
        assert!((moon_dawn.cos() - 1.0).abs() < 1e-4);
        assert!(moon_dawn.sin().abs() < 1e-4);

        let (sun_noon, moon_noon) = celestial_angles(12.0 * 3600.0);
        assert!(sun_noon.cos().abs() < 1e-4);
        assert!((sun_noon.sin() - 1.0).abs() < 1e-4);
        assert!((moon_noon.sin() - (-1.0)).abs() < 1e-4);

        let (sun_dusk, moon_dusk) = celestial_angles(18.0 * 3600.0);
        assert!((sun_dusk.cos() - 1.0).abs() < 1e-4);
        assert!(sun_dusk.sin().abs() < 1e-4);
        assert!((moon_dusk.cos() - (-1.0)).abs() < 1e-4);

        let (sun_mid, moon_mid) = celestial_angles(0.0);
        assert!((sun_mid.sin() - (-1.0)).abs() < 1e-4);
        assert!((moon_mid.sin() - 1.0).abs() < 1e-4);
    }

    #[test]
    fn earth_sky_tints_and_torch_intensity_respond_to_solar_elevation() {
        let (night_noon, twi_noon) = earth_sky_tints(1.0);
        assert!(night_noon.abs() < 1e-6);
        assert!(twi_noon.abs() < 1e-6);

        let (night_dawn, twi_dawn) = earth_sky_tints(0.0);
        assert!((night_dawn - 0.396).abs() < 1e-3);
        assert!((twi_dawn - 0.34).abs() < 1e-4);

        let (night_mid, twi_mid) = earth_sky_tints(-1.0);
        assert!((night_mid - 0.88).abs() < 1e-4);
        assert!(twi_mid.abs() < 1e-6);

        let day_torch = torch_light_intensity(Zone::Earth, 1.0);
        let dusk_torch = torch_light_intensity(Zone::Earth, 0.0);
        let night_torch = torch_light_intensity(Zone::Earth, -1.0);
        assert!(day_torch.abs() < 1e-5);
        assert!(dusk_torch > day_torch && dusk_torch < night_torch);
        assert!((night_torch - 1.0).abs() < 1e-5);
    }

    #[test]
    fn celestial_world_pos_stays_anchored_in_earth_world_coordinates() {
        let hell_end = 1504.0;
        let heaven_start = 3008.0;
        let earth_center = (hell_end + heaven_start) * 0.5;
        let (sun_noon, _) = celestial_angles(12.0 * 3600.0);
        let (wx, wy) = celestial_world_pos(sun_noon, hell_end, heaven_start);
        assert!((wx - earth_center).abs() < 1e-2);
        assert!((wy - ZENITH_WORLD_Y).abs() < 1e-2);
        assert!(wy < BG_WORLD_TOP_Y);

        let (sun_dawn, _) = celestial_angles(6.0 * 3600.0);
        let (dx, dy) = celestial_world_pos(sun_dawn, hell_end, heaven_start);
        assert!(dx < earth_center);
        assert!((dy - HORIZON_WORLD_Y).abs() < 1e-2);
        assert!(dy <= 480.0);
    }
}
