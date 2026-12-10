//! Port 1:1 dari `ui/world/physics/PlatformerPhysics.kt` (fixed-step 60 Hz).

use super::TileMap;

pub const FIXED_DT: f32 = 1.0 / 60.0;
const EPS: f32 = 0.001;
const ONE_WAY_SNAP_TOLERANCE_PX: f32 = 2.0;
const LAND_ANIM_TICKS: i32 = 13;
const NEVER_TICK: i32 = -1_000_000;

pub struct Tuning {
    pub rise_gravity: f32,
    pub fall_gravity: f32,
    pub jump_velocity: f32,
    pub max_fall_speed: f32,
    pub run_speed: f32,
    pub ground_accel: f32,
    pub ground_decel: f32,
    pub air_accel: f32,
    pub air_decel: f32,
    pub jump_cut_multiplier: f32,
    pub apex_hang_gravity_mult: f32,
    pub apex_threshold: f32,
    pub coyote_ticks: i32,
    pub jump_buffer_ticks: i32,
    pub corner_correction_px: f32,
    pub body_width: f32,
    pub body_height: f32,
    pub drop_through_ticks: i32,
    pub max_air_jumps: i32,
    pub double_jump_velocity: f32,
}

impl Default for Tuning {
    fn default() -> Self {
        Self {
            rise_gravity: 1462.86,
            fall_gravity: 2633.14,
            jump_velocity: -512.0,
            max_fall_speed: 480.0,
            run_speed: 152.0,
            ground_accel: 1800.0,
            ground_decel: 2000.0,
            air_accel: 1170.0,
            air_decel: 900.0,
            jump_cut_multiplier: 0.5,
            apex_hang_gravity_mult: 0.5,
            apex_threshold: 200.0,
            coyote_ticks: 6,
            jump_buffer_ticks: 7,
            corner_correction_px: 8.0,
            body_width: 20.0,
            body_height: 32.0,
            drop_through_ticks: 10,
            max_air_jumps: 1,
            double_jump_velocity: -480.0,
        }
    }
}

#[derive(Default, Clone, Copy)]
pub struct Input {
    pub left: bool,
    pub right: bool,
    pub down: bool,
    pub jump_held: bool,
    pub jump_pressed: bool,
}

pub struct Body {
    pub x: f32,
    pub y: f32,
    pub vx: f32,
    pub vy: f32,
    pub facing_right: bool,
    pub grounded: bool,
    tick: i32,
    last_ground_tick: i32,
    last_press_tick: i32,
    prev_jump_held: bool,
    drop_through_left: i32,
    land_timer: i32,
    air_jumps: i32,
    pub just_landed: bool,
    pub just_jumped: bool,
    pub anim: &'static str,
}

impl Body {
    pub fn new(x: f32, y: f32) -> Self {
        Self {
            x,
            y,
            vx: 0.0,
            vy: 0.0,
            facing_right: true,
            grounded: false,
            tick: 0,
            last_ground_tick: NEVER_TICK,
            last_press_tick: NEVER_TICK,
            prev_jump_held: false,
            drop_through_left: 0,
            land_timer: 0,
            air_jumps: 1,
            just_landed: false,
            just_jumped: false,
            anim: "idle",
        }
    }
}

fn floor_i(v: f32) -> i32 {
    v.floor() as i32
}

fn move_toward(cur: f32, target: f32, max_delta: f32) -> f32 {
    let d = target - cur;
    if d.abs() <= max_delta { target } else { cur + max_delta.copysign(d) }
}

fn solid_v(m: &TileMap, col: i32, r0: i32, r1: i32) -> bool {
    (r0..=r1).any(|r| m.is_solid(col, r))
}
fn solid_h(m: &TileMap, c0: i32, c1: i32, row: i32) -> bool {
    (c0..=c1).any(|c| m.is_solid(c, row))
}
fn oneway_h(m: &TileMap, c0: i32, c1: i32, row: i32) -> bool {
    (c0..=c1).any(|c| m.is_one_way(c, row))
}

pub fn step(b: &mut Body, input: &Input, m: &TileMap, t: &Tuning) {
    let dt = FIXED_DT;
    b.tick += 1;
    b.just_landed = false;
    b.just_jumped = false;
    if b.land_timer > 0 { b.land_timer -= 1; }
    if b.drop_through_left > 0 { b.drop_through_left -= 1; }

    if b.grounded && b.vy >= 0.0 {
        b.last_ground_tick = b.tick;
        b.air_jumps = t.max_air_jumps;
    } else if b.air_jumps > t.max_air_jumps {
        b.air_jumps = t.max_air_jumps;
    }

    let pressed = input.jump_pressed || (!b.prev_jump_held && input.jump_held);
    let released = b.prev_jump_held && !input.jump_held;
    b.prev_jump_held = input.jump_held;

    let mut dropped = false;
    if input.down && b.grounded && standing_only_on_one_way(b, m, t) {
        b.drop_through_left = t.drop_through_ticks;
        b.grounded = false;
        b.last_ground_tick = NEVER_TICK;
        b.y += ONE_WAY_SNAP_TOLERANCE_PX + 0.5;
        b.vy = b.vy.max(32.0);
        dropped = true;
    }
    if pressed && !dropped {
        b.last_press_tick = b.tick;
    }

    let within_buffer = (b.tick - b.last_press_tick) <= t.jump_buffer_ticks;
    let within_coyote = (b.tick - b.last_ground_tick) <= t.coyote_ticks;
    if !dropped && within_buffer && within_coyote {
        do_jump(b, input, t, t.jump_velocity);
    } else if !dropped && pressed && !b.grounded && !within_coyote && b.air_jumps > 0 {
        b.air_jumps -= 1;
        do_jump(b, input, t, t.double_jump_velocity);
    }
    if released && b.vy < 0.0 {
        b.vy *= t.jump_cut_multiplier;
    }

    let target_vx = match (input.left, input.right) {
        (true, false) => -t.run_speed,
        (false, true) => t.run_speed,
        _ => 0.0,
    };
    if target_vx > 0.0 { b.facing_right = true; } else if target_vx < 0.0 { b.facing_right = false; }
    let accel = match (target_vx != 0.0, b.grounded) {
        (true, true) => t.ground_accel,
        (true, false) => t.air_accel,
        (false, true) => t.ground_decel,
        (false, false) => t.air_decel,
    };
    b.vx = move_toward(b.vx, target_vx, accel * dt);

    let mut gravity = if b.vy > 0.0 { t.fall_gravity } else { t.rise_gravity };
    if !b.grounded && input.jump_held && b.vy.abs() < t.apex_threshold {
        gravity *= t.apex_hang_gravity_mult;
    }
    b.vy = (b.vy + 0.5 * gravity * dt).min(t.max_fall_speed);
    move_x(b, m, dt, t);
    let stopped = move_y(b, m, dt, t);
    if !stopped {
        b.vy = (b.vy + 0.5 * gravity * dt).min(t.max_fall_speed);
    }

    if b.just_landed && !dropped && (b.tick - b.last_press_tick) <= t.jump_buffer_ticks {
        do_jump(b, input, t, t.jump_velocity);
    }

    b.anim = if !b.grounded {
        if b.vy < 0.0 { "jump_up" } else { "fall" }
    } else if b.land_timer > 0 && b.vx.abs() < 20.0 {
        "land"
    } else if b.vx.abs() >= 12.0 {
        "walk"
    } else {
        "idle"
    };
}

fn do_jump(b: &mut Body, input: &Input, t: &Tuning, v: f32) {
    b.vy = v;
    b.grounded = false;
    b.just_jumped = true;
    b.last_press_tick = NEVER_TICK;
    b.last_ground_tick = NEVER_TICK;
    b.land_timer = 0;
    if !input.jump_held {
        b.vy *= t.jump_cut_multiplier;
    }
}

fn move_x(b: &mut Body, m: &TileMap, dt: f32, t: &Tuning) {
    let total = b.vx * dt;
    if total.abs() <= EPS { return; }
    let ts = m.tile_size as f32;
    let half = t.body_width * 0.5;
    let subs = ((total.abs() / (ts * 0.4)).ceil() as i32).max(1);
    let step = total / subs as f32;
    let r0 = floor_i((b.y - t.body_height + EPS) / ts);
    let r1 = floor_i((b.y - EPS) / ts);
    let min_x = half;
    let max_x = half.max(m.world_w() - half);
    for _ in 0..subs {
        let cand = b.x + step;
        if cand <= min_x { b.x = min_x; b.vx = 0.0; return; }
        if cand >= max_x { b.x = max_x; b.vx = 0.0; return; }
        if step > 0.0 {
            let col = floor_i((cand + half - EPS) / ts);
            if solid_v(m, col, r0, r1) { b.x = col as f32 * ts - half; b.vx = 0.0; return; }
        } else {
            let col = floor_i((cand - half + EPS) / ts);
            if solid_v(m, col, r0, r1) { b.x = (col + 1) as f32 * ts + half; b.vx = 0.0; return; }
        }
        b.x = cand;
    }
}

fn land(b: &mut Body, y: f32, was_grounded: bool, t: &Tuning) -> bool {
    b.y = y;
    b.vy = 0.0;
    b.grounded = true;
    b.air_jumps = t.max_air_jumps;
    if !was_grounded {
        b.just_landed = true;
        b.land_timer = LAND_ANIM_TICKS;
    }
    true
}

fn move_y(b: &mut Body, m: &TileMap, dt: f32, t: &Tuning) -> bool {
    let total = b.vy * dt;
    let ts = m.tile_size as f32;
    let half = t.body_width * 0.5;
    let was_grounded = b.grounded;
    if total >= 0.0 {
        let subs = ((total / (ts * 0.4)).ceil() as i32).max(1);
        let step = total / subs as f32;
        let c0 = floor_i((b.x - half + EPS) / ts);
        let c1 = floor_i((b.x + half - EPS) / ts);
        for _ in 0..subs {
            let prev = b.y;
            let next = prev + step;
            if next >= m.world_h() {
                return land(b, m.world_h(), was_grounded, t);
            }
            let start_row = floor_i(prev / ts);
            let end_row = floor_i((next - EPS) / ts);
            for row in start_row..=end_row {
                let top = row as f32 * ts;
                if solid_h(m, c0, c1, row) {
                    return land(b, top, was_grounded, t);
                }
                if b.drop_through_left <= 0
                    && oneway_h(m, c0, c1, row)
                    && prev <= top + ONE_WAY_SNAP_TOLERANCE_PX
                    && b.vy >= 0.0
                {
                    return land(b, top, was_grounded, t);
                }
            }
            b.y = next;
        }
        b.grounded = false;
        false
    } else {
        b.grounded = false;
        let subs = ((total.abs() / (ts * 0.4)).ceil() as i32).max(1);
        let step = total / subs as f32;
        for _ in 0..subs {
            let prev_top = b.y - t.body_height;
            let next_top = prev_top + step;
            if next_top <= 0.0 {
                b.y = t.body_height;
                b.vy = 0.0;
                return true;
            }
            let c0 = floor_i((b.x - half + EPS) / ts);
            let c1 = floor_i((b.x + half - EPS) / ts);
            let top_row = floor_i((next_top + EPS) / ts);
            if solid_h(m, c0, c1, top_row) {
                if corner_correct(b, m, next_top, top_row, t) {
                    b.y = next_top + t.body_height;
                } else {
                    b.y = (top_row + 1) as f32 * ts + t.body_height;
                    b.vy = 0.0;
                    return true;
                }
            } else {
                b.y = next_top + t.body_height;
            }
        }
        false
    }
}

fn corner_correct(b: &mut Body, m: &TileMap, next_top: f32, top_row: i32, t: &Tuning) -> bool {
    let max_off = t.corner_correction_px as i32;
    let ts = m.tile_size as f32;
    let half = t.body_width * 0.5;
    let (min_x, max_x) = (half, half.max(m.world_w() - half));
    let next_bottom = next_top + t.body_height;
    for off in 1..=max_off {
        for side in [-1.0f32, 1.0] {
            let cx = (b.x + side * off as f32).clamp(min_x, max_x);
            let c0 = floor_i((cx - half + EPS) / ts);
            let c1 = floor_i((cx + half - EPS) / ts);
            if !solid_h(m, c0, c1, top_row) && !overlaps_solid(m, cx, next_bottom, t) {
                b.x = cx;
                return true;
            }
        }
    }
    false
}

fn overlaps_solid(m: &TileMap, cx: f32, bottom: f32, t: &Tuning) -> bool {
    let ts = m.tile_size as f32;
    let half = t.body_width * 0.5;
    let c0 = floor_i((cx - half + EPS) / ts);
    let c1 = floor_i((cx + half - EPS) / ts);
    let r0 = floor_i((bottom - t.body_height + EPS) / ts);
    let r1 = floor_i((bottom - EPS) / ts);
    (r0..=r1).any(|r| solid_h(m, c0, c1, r))
}

fn standing_only_on_one_way(b: &Body, m: &TileMap, t: &Tuning) -> bool {
    let ts = m.tile_size as f32;
    let half = t.body_width * 0.5;
    let c0 = floor_i((b.x - half + EPS) / ts);
    let c1 = floor_i((b.x + half - EPS) / ts);
    let row = floor_i((b.y + 1.0) / ts);
    let mut found = false;
    for c in c0..=c1 {
        if m.is_solid(c, row) { return false; }
        if m.is_one_way(c, row) { found = true; }
    }
    found
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::world::RealmWorld;

    #[test]
    fn player_settles_on_ground_and_jumps() {
        let w = RealmWorld::build(5);
        let t = Tuning::default();
        let mut b = Body::new(w.spawn_x - 64.0, w.spawn_y - 40.0);
        for _ in 0..120 {
            step(&mut b, &Input::default(), &w.map, &t);
        }
        assert!(b.grounded);
        assert_eq!(b.y, w.spawn_y);
        let mut peak = b.y;
        let held = Input { jump_held: true, jump_pressed: true, ..Default::default() };
        step(&mut b, &held, &w.map, &t);
        assert!(b.just_jumped);
        let held = Input { jump_held: true, ..Default::default() };
        for _ in 0..60 {
            step(&mut b, &held, &w.map, &t);
            peak = peak.min(b.y);
        }
        assert!(b.grounded && b.y == w.spawn_y);
        let apex_tiles = (w.spawn_y - peak) / 32.0;
        assert!(apex_tiles > 2.0 && apex_tiles < 4.0, "apex {apex_tiles}");
    }
}
