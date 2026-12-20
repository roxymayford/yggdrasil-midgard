#!/usr/bin/env python3
"""Generator deterministik sprite pixel-art 2.5D (perspektif 3/4) untuk 4 hewan bot NPC murni
yang berkeliaran bebas di dunia Yggdrasil (bukan bot sesi SSH/tmux):
  - bat_bot    (Cyber-Bat: idle, walk/cruise, swoop-jump, turbo-fly, sonar special, cocoon sleep, berry eat, mischief, affection, build_snowman)
  - cat_bot    (Cyber-Cat: idle, walk, pounce-jump, zoomie sprint/fly, hologram-heart special, loaf sleep, fish eat, mischief, affection, build_snowman)
  - dog_bot    (Cyber-Dog: idle, walk, hop-jump, turbo-sprint/fly, cyber-bark special, sploot sleep, bone eat, mischief, affection, build_snowman)
  - dragon_bot (Cyber-Dragon: idle, walk, takeoff-jump, mid-air soaring fly, fire-breath special, coiled sleep, roast eat, mischief, affection, build_snowman)

Format keluaran (100% kompatibel CharacterAtlas Android & Desktop):
  app/src/main/assets/characters/<id>/
    - body_sheet.png (384x240, 40 frame aktif pada grid 8x5, anchor 24,46)
        Baris 0: 0..3 idle,      4..7 walk
        Baris 1: 8..11 jump,     12..15 fly
        Baris 2: 16..19 special, 20..23 sleep
        Baris 3: 24..27 eat,     28..31 mischief
        Baris 4: 32..35 affection, 36..39 build_snowman
    - icon.png       (48x48, frame 0)
    - <id>.json      (spesifikasi CharacterAtlas)

Menggunakan palet kanonik art/palette.json (<= 32 warna per bot), outline 1 px #120D18 ('k'),
alpha biner (0/255), serta pemisahan kedalaman 2.5D (composite_layer, staggered limbs, cast shadow).
"""

from __future__ import annotations

import json
import math
import struct
import zlib
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
PALETTE_PATH = ROOT / "art" / "palette.json"
ASSETS_CHAR_DIR = ROOT / "app" / "src" / "main" / "assets" / "characters"
OUT_ART_DIR = ROOT / "art" / "out"

FRAME_W = 48
FRAME_H = 48
COLS = 8
ROWS = 5
ACTIVE_FRAMES = 40
SHEET_W = FRAME_W * COLS
SHEET_H = FRAME_H * ROWS
ANCHOR_X = 24
ANCHOR_Y = 46

Rgba = tuple[int, int, int, int]
Canvas = list[list[str | None]]


def hex_to_rgba(hex_str: str) -> Rgba:
    cleaned = hex_str.lstrip("#")
    return (
        int(cleaned[0:2], 16),
        int(cleaned[2:4], 16),
        int(cleaned[4:6], 16),
        255,
    )


def load_palette() -> dict[str, Rgba]:
    raw = json.loads(PALETTE_PATH.read_text(encoding="utf-8"))["palette"]
    return {key: hex_to_rgba(val) for key, val in raw.items()}


def create_canvas() -> Canvas:
    return [[None for _ in range(FRAME_W)] for _ in range(FRAME_H)]


def set_px(canvas: Canvas, x: int, y: int, key: str | None) -> None:
    if key is None:
        return
    if 1 <= x < FRAME_W - 1 and 1 <= y < FRAME_H - 1:
        canvas[y][x] = key


def fill_rect(canvas: Canvas, x0: int, y0: int, x1: int, y1: int, key: str) -> None:
    if x1 < x0:
        x0, x1 = x1, x0
    if y1 < y0:
        y0, y1 = y1, y0
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            set_px(canvas, x, y, key)


def fill_ellipse(canvas: Canvas, cx: int, cy: int, rx: int, ry: int, key: str) -> None:
    if rx <= 0 or ry <= 0:
        return
    for dy in range(-ry, ry + 1):
        ny = dy / float(ry)
        for dx in range(-rx, rx + 1):
            nx = dx / float(rx)
            if nx * nx + ny * ny <= 1.0:
                set_px(canvas, cx + dx, cy + dy, key)


def fill_polygon(canvas: Canvas, pts: list[tuple[int, int]], key: str) -> None:
    if len(pts) < 3:
        return
    min_y = max(1, min(p[1] for p in pts))
    max_y = min(FRAME_H - 2, max(p[1] for p in pts))
    n = len(pts)
    for y in range(min_y, max_y + 1):
        xs: list[float] = []
        for i in range(n):
            x1, y1 = pts[i]
            x2, y2 = pts[(i + 1) % n]
            if y1 == y2:
                continue
            if min(y1, y2) <= y < max(y1, y2):
                t = (y - y1) / float(y2 - y1)
                xs.append(x1 + t * (x2 - x1))
        xs.sort()
        for i in range(0, len(xs) - 1, 2):
            sx = int(round(xs[i]))
            ex = int(round(xs[i + 1]))
            for x in range(sx, ex + 1):
                set_px(canvas, x, y, key)


def draw_pixel_line(
    canvas: Canvas, x0: int, y0: int, x1: int, y1: int, key: str, thick: int = 1
) -> None:
    dx = abs(x1 - x0)
    sx = 1 if x0 < x1 else -1
    dy = -abs(y1 - y0)
    sy = 1 if y0 < y1 else -1
    err = dx + dy
    cx, cy = x0, y0
    while True:
        set_px(canvas, cx, cy, key)
        if thick >= 2:
            set_px(canvas, cx + 1, cy, key)
            set_px(canvas, cx, cy + 1, key)
        if cx == x1 and cy == y1:
            break
        e2 = 2 * err
        if e2 >= dy:
            err += dy
            cx += sx
        if e2 <= dx:
            err += dx
            cy += sy


def draw_tiny_z(canvas: Canvas, x: int, y: int, key: str) -> None:
    """Menggambar ikon pixel kecil huruf 'z' untuk animasi tidur."""
    fill_rect(canvas, x, y, x + 2, y, key)
    set_px(canvas, x + 1, y + 1, key)
    fill_rect(canvas, x, y + 2, x + 2, y + 2, key)


def draw_tiny_heart(canvas: Canvas, cx: int, cy: int, main_key: str, hi_key: str) -> None:
    """Menggambar hologram hati pixel kecil di atas kepala."""
    pts = [
        (-2, -1), (-1, -1), (1, -1), (2, -1),
        (-2, 0), (-1, 0), (0, 0), (1, 0), (2, 0),
        (-1, 1), (0, 1), (1, 1),
        (0, 2),
    ]
    for dx, dy in pts:
        set_px(canvas, cx + dx, cy + dy, main_key)
    set_px(canvas, cx - 1, cy - 1, hi_key)


def draw_snow_clump(canvas: Canvas, cx: int, cy: int, rx: int = 3, ry: int = 3) -> None:
    """Menggambar gumpalan bola salju 2.5D bulat empuk dengan shading biru es & highlight putih tajam."""
    fill_shaded_sphere(canvas, cx, cy, rx, ry, shadow="O", mid="X", lit="q", spec="w")


def draw_reaching_paw(
    canvas: Canvas,
    sx: int,
    sy: int,
    px: int,
    py: int,
    shadow: str,
    mid: str,
    lit: str,
    paw_dark: str,
    paw_lit: str,
) -> None:
    """Menggambar lengan/kaki depan yang menjulur miring dari bahu (sx, sy) ke telapak (px, py)."""
    # Lapisan bayangan bawah & isi utama agar menyatu mulus dengan bahu torso
    draw_pixel_line(canvas, sx, sy + 2, px, py + 1, shadow, thick=2)
    draw_pixel_line(canvas, sx, sy + 1, px, py, mid, thick=2)
    draw_pixel_line(canvas, sx, sy, px - 1, py - 1, lit, thick=1)
    # Telapak cakar depan yang menepuk bola salju
    fill_rect(canvas, px - 1, py - 1, px + 2, py + 1, paw_dark)
    set_px(canvas, px, py - 1, paw_lit)
    set_px(canvas, px + 1, py - 1, paw_lit)


def draw_snow_sparkles(canvas: Canvas, pts: list[tuple[int, int, str]]) -> None:
    """Menggambar butiran salju & kristal es ringan yang beterbangan saat membentuk snowman."""
    for x, y, col in pts:
        set_px(canvas, x, y, col)


def apply_exterior_outline(canvas: Canvas, outline_key: str = "k") -> None:
    to_outline: list[tuple[int, int]] = []
    for y in range(FRAME_H):
        for x in range(FRAME_W):
            if canvas[y][x] is not None:
                continue
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < FRAME_W and 0 <= ny < FRAME_H:
                    val = canvas[ny][nx]
                    if val is not None and val != outline_key:
                        to_outline.append((x, y))
                        break
    for x, y in to_outline:
        canvas[y][x] = outline_key


def composite_layer(dst: Canvas, part: Canvas, outline_key: str | None = "k") -> None:
    if outline_key is not None:
        apply_exterior_outline(part, outline_key)
    for y in range(FRAME_H):
        src_row = part[y]
        dst_row = dst[y]
        for x in range(FRAME_W):
            val = src_row[x]
            if val is not None:
                dst_row[x] = val


def apply_cast_shadow(
    dst: Canvas,
    occluder: Canvas,
    dx: int,
    dy: int,
    shadow_map: dict[str, str],
) -> None:
    for y in range(FRAME_H):
        ty = y + dy
        if not (0 <= ty < FRAME_H):
            continue
        src_row = occluder[y]
        dst_row = dst[ty]
        for x in range(FRAME_W):
            val = src_row[x]
            if val is None or val == "k":
                continue
            tx = x + dx
            if 0 <= tx < FRAME_W:
                cur = dst_row[tx]
                if cur in shadow_map:
                    dst_row[tx] = shadow_map[cur]


def fill_shaded_sphere(
    canvas: Canvas,
    cx: int,
    cy: int,
    rx: int,
    ry: int,
    shadow: str,
    mid: str,
    lit: str,
    spec: str | None = None,
    rim: str | None = None,
) -> None:
    if rx <= 0 or ry <= 0:
        return
    lx, ly, lz = -0.48, -0.48, 0.73
    norm = math.sqrt(lx * lx + ly * ly + lz * lz)
    lx, ly, lz = lx / norm, ly / norm, lz / norm
    for dy in range(-ry, ry + 1):
        ny = dy / float(ry)
        for dx in range(-rx, rx + 1):
            nx = dx / float(rx)
            r2 = nx * nx + ny * ny
            if r2 > 1.0:
                continue
            nz = math.sqrt(max(0.0, 1.0 - r2))
            ndotl = nx * lx + ny * ly + nz * lz
            if spec is not None and ndotl > 0.93 and nx < 0.08 and ny < 0.08:
                key = spec
            elif ndotl > 0.70:
                key = lit
            elif ndotl > 0.34:
                key = mid
            elif rim is not None and nz < 0.42 and nx > 0.40 and ny > -0.1:
                key = rim
            else:
                key = shadow
            set_px(canvas, cx + dx, cy + dy, key)


def fill_shaded_cylinder(
    canvas: Canvas,
    x0: int,
    y0: int,
    x1: int,
    y1: int,
    shadow: str,
    mid: str,
    lit: str,
    spec: str | None = None,
    vertical: bool = True,
) -> None:
    if x1 < x0:
        x0, x1 = x1, x0
    if y1 < y0:
        y0, y1 = y1, y0
    span_x = max(1, x1 - x0)
    span_y = max(1, y1 - y0)
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            if vertical:
                u = (x - x0) / float(span_x)
                if spec is not None and u <= 0.25 and y <= y0 + 1:
                    key = spec
                elif u <= 0.36:
                    key = lit
                elif u <= 0.72 and y < y1:
                    key = mid
                else:
                    key = shadow
            else:
                v = (y - y0) / float(span_y)
                if spec is not None and v <= 0.25 and x <= x0 + 2:
                    key = spec
                elif v <= 0.38:
                    key = lit
                elif v <= 0.72 and x < x1:
                    key = mid
                else:
                    key = shadow
            set_px(canvas, x, y, key)


# ============================================================================
# 1. BAT BOT — 24 Frames (idle, walk, swoop-jump, turbo-fly, sonar, cocoon-sleep)
# ============================================================================

def draw_bat_frame(frame_idx: int) -> Canvas:
    clip = frame_idx // 4  # 0=idle, 1=walk, 2=jump, 3=fly, 4=special, 5=sleep, 6=eat, 7=mischief, 8=affection, 9=build_snowman
    phase = frame_idx % 4
    canvas = create_canvas()
    shadow_map = {"w": "l", "l": "g", "g": "u", "u": "n", "v": "a", "a": "C"}

    if clip == 8:
        # AFFECTION: Cute crown-perch resting upright with tucked wings & floating heart
        bob = [0, -1, 0, -1][phase]
        flap_wiggle = [0, 1, 0, 1][phase]
        cx, cy = 24, 34 + bob
        perch = create_canvas()
        # Perched little feet grounded on anchor row (y=44..45)
        draw_pixel_line(perch, cx - 3, cy + 6, cx - 4, 45, "g")
        draw_pixel_line(perch, cx + 2, cy + 6, cx + 3, 45, "g")
        fill_rect(perch, cx - 5, 44, cx - 2, 45, "l")
        fill_rect(perch, cx + 2, 44, cx + 5, 45, "l")
        # Cute tucked wings along sides so it perches cleanly atop Devil's crown
        fill_polygon(perch, [(cx - 4, cy - 1), (cx - 10 - flap_wiggle, cy + 3), (cx - 6, cy + 8), (cx - 2, cy + 5)], "a")
        fill_polygon(perch, [(cx + 4, cy - 1), (cx + 10 + flap_wiggle, cy + 3), (cx + 6, cy + 8), (cx + 2, cy + 5)], "C")
        fill_shaded_sphere(perch, cx, cy + 1, 5, 5, shadow="n", mid="u", lit="g", spec="l", rim="a")
        set_px(perch, cx, cy + 2, "Y")
        composite_layer(canvas, perch)

        head = create_canvas()
        hx, hy = cx + 1, cy - 6
        fill_polygon(head, [(hx + 2, hy - 3), (hx + 5, hy - 9), (hx + 6, hy - 2)], "u")
        fill_polygon(head, [(hx - 5, hy - 3), (hx - 6, hy - 9), (hx - 1, hy - 4)], "g")
        set_px(head, hx - 5, hy - 8, "Y")
        fill_shaded_sphere(head, hx, hy, 5, 4, shadow="n", mid="u", lit="g", spec="l")
        fill_rect(head, hx - 2, hy - 1, hx + 4, hy + 2, "n")
        # Happy ^ ^ visor eyes
        set_px(head, hx - 1, hy + 1, "q")
        set_px(head, hx, hy, "q")
        set_px(head, hx + 1, hy + 1, "q")
        set_px(head, hx + 2, hy + 1, "q")
        set_px(head, hx + 3, hy, "q")
        set_px(head, hx + 4, hy + 1, "q")
        composite_layer(canvas, head)

        fx = create_canvas()
        draw_tiny_heart(fx, hx + 7, hy - 8 - (phase % 2), "e", "Y")
        composite_layer(canvas, fx)
        return canvas

    if clip == 5:
        # SLEEP: Cocoon wing-wrapped hover nap + floating cyan z
        bob = [0, 1, 1, 0][phase]
        cx, cy = 24, 26 + bob
        cocoon = create_canvas()
        fill_shaded_sphere(cocoon, cx, cy + 2, 7, 8, shadow="C", mid="a", lit="v", spec="l", rim="u")
        # Wing fold seam lines
        draw_pixel_line(cocoon, cx - 3, cy - 3, cx + 1, cy + 9, "n")
        draw_pixel_line(cocoon, cx + 3, cy - 3, cx + 1, cy + 9, "k")
        set_px(cocoon, cx - 4, cy + 1, "g")
        set_px(cocoon, cx + 4, cy + 1, "u")
        composite_layer(canvas, cocoon)

        head = create_canvas()
        hx, hy = cx, cy - 6
        fill_polygon(head, [(hx + 2, hy - 3), (hx + 5, hy - 9), (hx + 5, hy - 2)], "u")
        fill_polygon(head, [(hx - 5, hy - 3), (hx - 5, hy - 9), (hx - 1, hy - 4)], "g")
        set_px(head, hx - 4, hy - 8, "y")
        fill_shaded_sphere(head, hx, hy, 5, 4, shadow="n", mid="u", lit="g", spec="l")
        # Closed peaceful sleepy visor
        fill_rect(head, hx - 2, hy - 1, hx + 4, hy + 1, "n")
        fill_rect(head, hx - 1, hy, hx, hy, "Z")
        fill_rect(head, hx + 2, hy, hx + 3, hy, "Z")
        composite_layer(canvas, head)

        z_layer = create_canvas()
        draw_tiny_z(z_layer, cx + 9 + (phase // 2), cy - 12 - phase, "q" if phase < 3 else "Z")
        composite_layer(canvas, z_layer)
        return canvas

    # Wing & motion parameters per clip
    if clip == 0:  # idle
        wing_dy = [-4, -1, 3, 0][phase]
        bob = [-1, 0, 1, 0][phase]
        dx_lean = 0
        flame_len = 3
        blink = phase == 2
    elif clip == 1:  # walk/cruise
        wing_dy = [-6, -1, 5, 0][phase]
        bob = [-2, 0, 2, 0][phase]
        dx_lean = 1
        flame_len = 5 if phase in (1, 2) else 3
        blink = False
    elif clip == 2:  # jump / acrobatic swoop-burst
        wing_dy = [6, -7, -4, 1][phase]
        bob = [4, -4, -3, 0][phase]
        dx_lean = [0, 2, 1, 0][phase]
        flame_len = [2, 7, 6, 4][phase]
        blink = False
    elif clip == 3:  # turbo fly / high-speed glide
        wing_dy = [-7, 2, 6, -2][phase]
        bob = [-2, 1, 2, -1][phase]
        dx_lean = 2
        flame_len = [6, 7, 5, 6][phase]
        blink = False
    elif clip == 4:  # sonar ping special
        wing_dy = [-3, -5, -2, 0][phase]
        bob = [0, -2, -1, 0][phase]
        dx_lean = 0
        flame_len = 4
        blink = False
    elif clip == 7:  # mischief swoop startle
        wing_dy = [-7, 6, -6, 5][phase]
        bob = [-4, 3, -3, 2][phase]
        dx_lean = [2, -1, 3, 0][phase]
        flame_len = 6
        blink = False
    elif clip == 9:  # build_snowman: hover-pat snow clump & dust icy sparkles forward
        wing_dy = [-5, 3, -6, 1][phase]
        bob = [-1, 2, -2, 0][phase]
        dx_lean = [1, 3, 2, 1][phase]
        flame_len = [4, 5, 4, 3][phase]
        blink = False
    else:  # clip == 6: hover & munch dangling berry
        wing_dy = [-3, 1, -2, 2][phase]
        bob = [0, 1, 0, -1][phase]
        dx_lean = 1
        flame_len = 2
        blink = False

    cx = 23 + dx_lean
    cy = 24 + bob

    # Layer 1: Far Wing
    far_wing = create_canvas()
    fw_tip_x = cx + 16 - (2 if wing_dy > 2 else 0)
    fw_tip_y = cy - 4 + wing_dy
    fw_mid_x = cx + 9
    fw_mid_y = cy - 5 + (wing_dy // 2)
    fill_polygon(
        far_wing,
        [
            (cx + 3, cy - 1),
            (fw_mid_x, fw_mid_y),
            (fw_tip_x, fw_tip_y),
            (fw_tip_x - 3, fw_tip_y + 7),
            (cx + 9, cy + 5 + (wing_dy // 3)),
            (cx + 4, cy + 4),
        ],
        "C",
    )
    fill_polygon(
        far_wing,
        [
            (cx + 5, cy),
            (fw_mid_x, fw_mid_y + 1),
            (fw_tip_x - 2, fw_tip_y + 2),
            (cx + 10, cy + 3 + (wing_dy // 3)),
        ],
        "a",
    )
    draw_pixel_line(far_wing, cx + 3, cy - 1, fw_mid_x, fw_mid_y, "u")
    draw_pixel_line(far_wing, fw_mid_x, fw_mid_y, fw_tip_x, fw_tip_y, "g")
    composite_layer(canvas, far_wing)

    # Layer 2: Thruster + Claws + Turbo plasma trails
    thruster = create_canvas()
    if clip == 9:
        # Both mechanical claws reach forward-down to carry & pat snow onto the snowman
        reach_x = [4, 6, 5, 4][phase]
        reach_y = [7, 8, 5, 6][phase]
        draw_pixel_line(thruster, cx - 1, cy + 6, cx + reach_x - 2, cy + reach_y, "u")
        draw_pixel_line(thruster, cx + 2, cy + 6, cx + reach_x + 1, cy + reach_y, "g")
        set_px(thruster, cx + reach_x - 2, cy + reach_y, "l")
        set_px(thruster, cx + reach_x + 1, cy + reach_y, "w")
    else:
        draw_pixel_line(thruster, cx - 2, cy + 7, cx - 3, cy + 10, "u")
        draw_pixel_line(thruster, cx + 2, cy + 7, cx + 3, cy + 10, "g")
        set_px(thruster, cx - 3, cy + 10, "l")
        set_px(thruster, cx + 3, cy + 10, "l")
    fill_rect(thruster, cx - 1, cy + 8, cx + 1, cy + 8 + flame_len, "a")
    set_px(thruster, cx, cy + 8, "q")
    set_px(thruster, cx, cy + 9, "Z")
    if flame_len >= 5:
        set_px(thruster, cx, cy + 11, "v")
        set_px(thruster, cx - 1, cy + 12, "Z")
    if clip == 3:
        # Speed streak behind wings
        draw_pixel_line(thruster, cx - 15, cy + 2, cx - 20, cy + 2, "v")
        draw_pixel_line(thruster, cx - 13, cy + 5, cx - 18, cy + 5, "Z")
    composite_layer(canvas, thruster)

    # Layer 3: Armored Body
    body = create_canvas()
    fill_shaded_sphere(body, cx, cy + 2, 6, 6, shadow="n", mid="u", lit="g", spec="l", rim="a")
    fill_rect(body, cx - 2, cy + 1, cx + 3, cy + 5, "u")
    fill_rect(body, cx - 1, cy + 2, cx + 2, cy + 4, "g")
    set_px(body, cx + 1, cy + 3, "Z")
    set_px(body, cx + 2, cy + 3, "q")
    set_px(body, cx, cy + 2, "Y" if clip in (2, 4) else "y")
    composite_layer(canvas, body)

    # Layer 4: 3/4 Head + Radar Ears + Visor
    head = create_canvas()
    hx, hy = cx + 1 + (1 if clip == 6 else 0), cy - 5 + (1 if (clip == 6 and phase == 1) else 0)
    ear_glow = "w" if (clip == 4 and phase in (1, 2)) else "Y"
    fill_polygon(head, [(hx + 2, hy - 3), (hx + 6, hy - 10), (hx + 6, hy - 2)], "u")
    set_px(head, hx + 5, hy - 8, ear_glow)
    fill_polygon(head, [(hx - 5, hy - 3), (hx - 6, hy - 11), (hx - 1, hy - 4)], "g")
    draw_pixel_line(head, hx - 5, hy - 5, hx - 5, hy - 9, "l")
    set_px(head, hx - 5, hy - 10, ear_glow)
    set_px(head, hx - 4, hy - 6, "v")
    fill_shaded_sphere(head, hx, hy, 6, 5, shadow="n", mid="u", lit="g", spec="l", rim="v")
    fill_rect(head, hx - 2, hy - 1, hx + 5, hy + 2, "n")
    fill_rect(head, hx - 1, hy - 2, hx + 4, hy - 2, "k")
    if (clip == 6 and phase in (1, 2, 3)) or clip == 9:
        # Happy ^ ^ chewing or snowman-sculpting eyes
        set_px(head, hx - 1, hy + 1, "q")
        set_px(head, hx, hy, "q")
        set_px(head, hx + 1, hy + 1, "q")
        set_px(head, hx + 3, hy + 1, "q")
        set_px(head, hx + 4, hy, "q")
        set_px(head, hx + 5, hy + 1, "q")
    elif blink:
        fill_rect(head, hx - 1, hy + 1, hx + 1, hy + 1, "Z")
        fill_rect(head, hx + 3, hy + 1, hx + 5, hy + 1, "Z")
    else:
        eye_hi = "Y" if clip == 4 else "q"
        fill_rect(head, hx - 1, hy, hx, hy + 1, "Z")
        set_px(head, hx - 1, hy, eye_hi)
        fill_rect(head, hx + 3, hy, hx + 4, hy + 1, "x")
        set_px(head, hx + 3, hy, "w")
    if clip == 6 and phase == 0:
        set_px(head, hx + 2, hy + 4, "r")
        set_px(head, hx + 1, hy + 3, "w")
        set_px(head, hx + 3, hy + 3, "w")
    else:
        set_px(head, hx, hy + 3, "w")
        set_px(head, hx + 3, hy + 3, "l")
    apply_cast_shadow(canvas, head, dx=1, dy=2, shadow_map=shadow_map)
    composite_layer(canvas, head)

    # Layer 5: Near Wing
    near_wing = create_canvas()
    nw_mid_x = cx - 9
    nw_mid_y = cy - 4 + (wing_dy // 2)
    nw_tip_x = cx - 18 + (2 if wing_dy > 2 else 0)
    nw_tip_y = cy - 5 + wing_dy
    fill_polygon(
        near_wing,
        [
            (cx - 3, cy),
            (nw_mid_x, nw_mid_y),
            (nw_tip_x, nw_tip_y),
            (nw_tip_x + 3, nw_tip_y + 8),
            (cx - 10, cy + 5 + (wing_dy // 3)),
            (cx - 4, cy + 5),
        ],
        "a",
    )
    fill_polygon(
        near_wing,
        [
            (cx - 5, cy + 1),
            (nw_mid_x, nw_mid_y + 1),
            (nw_tip_x + 2, nw_tip_y + 2),
            (cx - 10, cy + 3 + (wing_dy // 3)),
        ],
        "v",
    )
    draw_pixel_line(near_wing, cx - 3, cy, nw_mid_x, nw_mid_y, "g", thick=2)
    draw_pixel_line(near_wing, nw_mid_x, nw_mid_y, nw_tip_x, nw_tip_y, "l")
    draw_pixel_line(near_wing, nw_mid_x, nw_mid_y, cx - 11, cy + 5 + (wing_dy // 3), "u")
    set_px(near_wing, nw_mid_x, nw_mid_y, "Y")
    set_px(near_wing, nw_tip_x + 1, nw_tip_y + 1, "q")
    apply_cast_shadow(canvas, near_wing, dx=1, dy=1, shadow_map=shadow_map)
    composite_layer(canvas, near_wing)

    # Layer 6: Special Sonar Ping rings (clip 4) or Swoop sonic burst (clip 2, phase 1-2)
    if clip == 4 and phase >= 1:
        fx = create_canvas()
        rx = hx + 6 + phase * 3
        span = 2 + phase * 2
        for dy in range(-span, span + 1):
            curve = (dy * dy) // max(2, span)
            set_px(fx, rx - curve, hy + dy, "q" if phase < 3 else "Z")
            if phase == 2:
                set_px(fx, rx - curve - 3, hy + dy, "Z")
        composite_layer(canvas, fx, outline_key=None)
    elif clip == 2 and phase in (1, 2):
        fx = create_canvas()
        draw_pixel_line(fx, cx - 8, cy + 11, cx + 8, cy + 11, "q")
        set_px(fx, cx - 10, cy + 10, "Z")
        set_px(fx, cx + 10, cy + 10, "Z")
        composite_layer(canvas, fx, outline_key=None)
    elif clip == 6:
        # Tasty dangling berry bite & chewing crumbs
        fx = create_canvas()
        bx, by = hx + 7, hy + 3
        if phase == 0:
            set_px(fx, bx, by - 3, "f")
            fill_ellipse(fx, bx, by, 2, 2, "e")
            set_px(fx, bx - 1, by - 1, "o")
        elif phase == 1:
            fill_rect(fx, bx - 1, by, bx + 1, by + 1, "e")
            set_px(fx, bx - 2, by + 2, "Y")
        elif phase == 2:
            set_px(fx, bx - 1, by + 1, "o")
            set_px(fx, bx + 1, by + 2, "y")
        else:
            set_px(fx, hx + 4, hy - 9, "Y")
            set_px(fx, hx + 5, hy - 10, "q")
        composite_layer(canvas, fx, outline_key="k" if phase in (0, 1) else None)
    elif clip == 7:
        # Mischief swoop streaks & startle sparks
        fx = create_canvas()
        draw_pixel_line(fx, cx - 12, cy - 8, cx - 18, cy - 4, "Z")
        set_px(fx, cx + 11, cy - 11 + phase, "Y")
        set_px(fx, cx + 12, cy - 13 + phase, "w")
        set_px(fx, hx + 4, hy - 9, "Y")
        composite_layer(canvas, fx, outline_key=None)
    elif clip == 9:
        # Subtle natural snow specks on ear/head + round sculpted snowball held by claws + icy sparkles
        snow_cap = create_canvas()
        set_px(snow_cap, hx - 5, hy - 10, "w")
        set_px(snow_cap, hx - 4, hy - 9, "q")
        set_px(snow_cap, hx + 1, hy - 5, "w")
        set_px(snow_cap, hx + 2, hy - 5, "q")
        composite_layer(canvas, snow_cap, outline_key=None)

        clump = create_canvas()
        sx = min(41, cx + [8, 10, 9, 8][phase])
        sy = min(41, cy + [9, 10, 6, 8][phase])
        if phase in (0, 2):
            draw_snow_clump(clump, sx, sy, rx=3, ry=3)
        else:
            draw_snow_clump(clump, sx, sy, rx=4, ry=3)
        # Highlight rim on upper-left of snowball so it pops cleanly at 1x
        set_px(clump, sx - 1, sy - 1, "w")
        composite_layer(canvas, clump, outline_key="k")

        fx = create_canvas()
        burst = [
            [(sx + 5, sy - 3, "w"), (sx + 6, sy + 1, "q"), (hx + 8, hy - 4, "q")],
            [(sx + 6, sy - 4, "w"), (sx + 7, sy - 1, "q"), (sx + 5, sy + 3, "X"), (sx + 7, sy - 3, "w")],
            [(sx + 5, sy - 5, "w"), (sx + 6, sy - 2, "q"), (sx + 3, sy + 4, "X")],
            [(sx + 5, sy - 3, "q"), (sx + 7, sy, "w"), (hx + 7, hy - 5, "w")],
        ][phase]
        draw_snow_sparkles(fx, burst)
        composite_layer(canvas, fx, outline_key=None)

    return canvas


# ============================================================================
# 2. CAT BOT — 24 Frames (idle, walk, pounce-jump, zoomie, hologram-heart, loaf-sleep)
# ============================================================================

def draw_cat_frame(frame_idx: int) -> Canvas:
    clip = frame_idx // 4  # 0=idle, 1=walk, 2=jump, 3=fly, 4=special, 5=sleep, 6=eat, 7=mischief, 8=affection, 9=build_snowman
    phase = frame_idx % 4
    canvas = create_canvas()
    shadow_map = {"I": "i", "i": "p", "p": "D", "D": "d", "l": "g", "g": "u", "u": "n"}

    if clip == 5:
        # SLEEP: Cozy curled-up cyber-cat loaf on the ground + floating emerald 'z'
        breath = 1 if phase in (1, 2) else 0
        cx, cy = 23, 39 + (1 if phase == 2 else 0)
        loaf = create_canvas()
        fill_shaded_sphere(loaf, cx, cy, 11, 6 + breath, shadow="d", mid="D", lit="p", spec="i", rim="I")
        # Tucked paws underneath
        fill_rect(loaf, cx + 3, 43, cx + 10, 45, "g")
        set_px(loaf, cx + 5, 43, "l")
        # Curled tail wrapping around left flank with glowing emerald bulb
        draw_pixel_line(loaf, cx - 10, 42, cx - 5, 44, "D", thick=2)
        set_px(loaf, cx - 4, 44, "G")
        composite_layer(canvas, loaf)

        head = create_canvas()
        hx, hy = cx + 6, cy - 4
        fill_polygon(head, [(hx + 2, hy - 4), (hx + 5, hy - 9), (hx + 6, hy - 3)], "D")
        fill_polygon(head, [(hx - 5, hy - 3), (hx - 6, hy - 9), (hx - 1, hy - 4)], "p")
        set_px(head, hx - 5, hy - 7, "G")
        fill_shaded_sphere(head, hx, hy, 7, 5, shadow="d", mid="D", lit="p", spec="I")
        fill_rect(head, hx - 2, hy - 1, hx + 5, hy + 2, "n")
        fill_rect(head, hx - 1, hy + 1, hx + 1, hy + 1, "G")
        fill_rect(head, hx + 3, hy + 1, hx + 5, hy + 1, "G")
        composite_layer(canvas, head)

        z_layer = create_canvas()
        draw_tiny_z(z_layer, hx + 6, hy - 9 - phase, "G" if phase < 3 else "c")
        composite_layer(canvas, z_layer)
        return canvas

    # Motion parameters per clip
    ground_y = 45
    if clip == 0:  # idle
        bob = [0, 0, -1, 0][phase]
        lift_y = 0
        nf_dx = nf_dy = nb_dx = nb_dy = ff_dx = fb_dx = 0
        tail_sway = [-2, 0, 2, 0][phase]
        happy_eyes = phase == 2
    elif clip == 1:  # walk
        bob = [0, -1, 0, -1][phase]
        lift_y = 0
        nf_dx = [3, 0, -3, 0][phase]
        nf_dy = [0, -2, 0, 0][phase]
        nb_dx = [-3, 0, 3, 0][phase]
        nb_dy = [0, 0, 0, -2][phase]
        ff_dx = [-2, 0, 2, 0][phase]
        fb_dx = [2, 0, -2, 0][phase]
        tail_sway = [-2, 0, 2, 0][phase]
        happy_eyes = False
    elif clip == 2:  # jump / pounce arc
        bob = [2, -2, -1, 1][phase]
        lift_y = [0, -7, -6, 0][phase]
        nf_dx = [-1, 5, 3, 0][phase]
        nf_dy = [0, -5, -4, 0][phase]
        nb_dx = [-1, -5, -3, 0][phase]
        nb_dy = [0, -3, -4, 0][phase]
        ff_dx = [0, 4, 2, 0][phase]
        fb_dx = [0, -4, -2, 0][phase]
        tail_sway = [-3, -4, -2, 1][phase]
        happy_eyes = phase in (1, 2)
    elif clip == 3:  # zoomie sprint (fast bounding gallop!)
        bob = [-1, -3, 0, -2][phase]
        lift_y = [0, -4, 0, -3][phase]
        nf_dx = [5, 4, -4, -2][phase]
        nf_dy = [-1, -3, 0, -2][phase]
        nb_dx = [-5, -4, 4, 2][phase]
        nb_dy = [-2, -3, -1, 0][phase]
        ff_dx = [4, 2, -3, 0][phase]
        fb_dx = [-4, -2, 3, 0][phase]
        tail_sway = [-4, -5, -3, -4][phase]
        happy_eyes = phase in (1, 3)
    elif clip == 4:  # hologram heart special
        bob = [0, -2, -1, 0][phase]
        lift_y = 0
        nf_dx = [0, 3, 4, 1][phase]
        nf_dy = [0, -4, -5, -1][phase]  # Cute front paw wave!
        nb_dx = nb_dy = ff_dx = fb_dx = 0
        tail_sway = [-3, 2, 3, -1][phase]
        happy_eyes = True
    elif clip == 7:  # mischief: cheeky lifted hind leg pee prank!
        bob = [1, 1, 2, 1][phase]
        lift_y = 0
        nf_dx = nf_dy = ff_dx = fb_dx = 0
        nb_dx = [-3, -4, -4, -2][phase]
        nb_dy = [-5, -7, -6, -4][phase]  # Raised hind leg!
        tail_sway = [1, 3, 2, 3][phase]
        happy_eyes = False
    elif clip == 8:  # affection: gentle arched purr & leg-rub
        bob = [0, -2, -2, -1][phase]
        lift_y = 0
        nf_dx = [1, 2, 1, 0][phase]
        nf_dy = 0
        nb_dx = nb_dy = ff_dx = fb_dx = 0
        tail_sway = [-4, 3, -3, 4][phase]
        happy_eyes = True
    elif clip == 9:  # build_snowman: eager alternating front-paw pat-pat & snow sculpting!
        bob = [1, 0, 1, -1][phase]
        lift_y = 0
        nf_dx = [5, 8, 6, 5][phase]
        nf_dy = [-6, -2, -8, -4][phase]
        nb_dx = [-1, -1, -2, -1][phase]
        nb_dy = 0
        ff_dx = [4, 2, 5, 3][phase]
        fb_dx = -1
        tail_sway = [-3, 1, 3, -1][phase]
        happy_eyes = True
    else:  # clip == 6: lean down & munch blue fish snack
        bob = [1, 2, 1, 0][phase]
        lift_y = 0
        nf_dx = nf_dy = nb_dx = nb_dy = ff_dx = fb_dx = 0
        tail_sway = [-3, 2, -2, 3][phase]
        happy_eyes = phase in (1, 2, 3)

    cx = 23 + (1 if clip == 8 and phase in (1, 2) else (-2 if clip == 9 else 0))
    torso_y = 33 + bob + lift_y
    eff_ground = ground_y + lift_y
    head_dip_x = 1 if clip == 6 else (2 if clip in (8, 9) else 0)
    head_dip_y = [4, 5, 3, 2][phase] if clip == 6 else (2 if clip == 8 else ([2, 3, 0, 1][phase] if clip == 9 else 0))

    # Layer 1: Antenna Tail
    tail = create_canvas()
    tx0, ty0 = cx - 8, torso_y - 1
    tx1, ty1 = cx - 13 + (tail_sway // 2), torso_y - 6
    tx2, ty2 = cx - 11 + tail_sway, torso_y - 12
    draw_pixel_line(tail, tx0, ty0, tx1, ty1, "D", thick=2)
    draw_pixel_line(tail, tx1, ty1, tx2, ty2, "p", thick=2)
    set_px(tail, tx1, ty1, "g")
    fill_rect(tail, tx2 - 1, ty2 - 1, tx2 + 1, ty2, "c")
    set_px(tail, tx2, ty2 - 1, "G")
    if clip == 3:
        draw_pixel_line(tail, cx - 15, torso_y + 2, cx - 20, torso_y + 2, "G")
        draw_pixel_line(tail, cx - 14, torso_y + 5, cx - 18, torso_y + 5, "c")
    composite_layer(canvas, tail)

    # Layer 2: Far Legs
    far_legs = create_canvas()
    fg = min(45, eff_ground - 2)
    fill_shaded_cylinder(
        far_legs, cx - 4 + fb_dx, torso_y + 3, cx - 1 + fb_dx, fg, shadow="h", mid="d", lit="D"
    )
    fill_rect(far_legs, cx - 4 + fb_dx, fg - 1, cx + fb_dx, fg, "u")
    if clip == 9:
        # Far front paw reaches forward-outward to brace/pat the opposite side of the snowball
        fp_x = cx + 11 + [2, 1, 3, 2][phase]
        fp_y = torso_y + [2, 5, 1, 4][phase]
        draw_reaching_paw(far_legs, cx + 6, torso_y + 2, fp_x, fp_y, "h", "d", "D", "u", "g")
    else:
        fill_shaded_cylinder(
            far_legs, cx + 6 + ff_dx, torso_y + 3, cx + 9 + ff_dx, fg, shadow="h", mid="d", lit="D"
        )
        fill_rect(far_legs, cx + 6 + ff_dx, fg - 1, cx + 10 + ff_dx, fg, "u")
    composite_layer(canvas, far_legs)

    # Layer 3: Torso + Bell Collar
    body = create_canvas()
    fill_shaded_sphere(body, cx, torso_y, 9, 6, shadow="d", mid="D", lit="p", spec="i", rim="I")
    fill_rect(body, cx - 5, torso_y - 4, cx + 3, torso_y - 2, "u")
    fill_rect(body, cx - 4, torso_y - 4, cx + 2, torso_y - 3, "g")
    set_px(body, cx - 2, torso_y - 3, "c")
    set_px(body, cx + 1, torso_y - 3, "G")
    draw_pixel_line(body, cx + 4, torso_y - 3, cx + 8, torso_y + 1, "R", thick=2)
    set_px(body, cx + 8, torso_y + 1, "y")
    set_px(body, cx + 8, torso_y, "Y")
    composite_layer(canvas, body)

    # Layer 4: Near Legs
    near_legs = create_canvas()
    nbx = cx - 6 + nb_dx
    nby = min(45, eff_ground + nb_dy)
    fill_shaded_cylinder(
        near_legs, nbx, torso_y + 2, nbx + 3, nby, shadow="d", mid="D", lit="p", spec="i"
    )
    fill_rect(near_legs, nbx, nby - 2, nbx + 4, nby, "g")
    set_px(near_legs, nbx + 1, nby - 2, "l")

    nfx = cx + 3 + nf_dx
    nfy = min(45, eff_ground + nf_dy)
    if clip == 9:
        # Near front paw angled cleanly from shoulder to pat & pack the round snowball!
        paw_x = cx + 11 + [1, 3, 2, 1][phase]
        paw_y = torso_y + [5, 2, 0, 4][phase]
        draw_reaching_paw(near_legs, cx + 4, torso_y + 3, paw_x, paw_y, "d", "D", "p", "g", "l")
    else:
        fill_shaded_cylinder(
            near_legs, nfx, torso_y + 2, nfx + 3, nfy, shadow="d", mid="D", lit="p", spec="i"
        )
        fill_rect(near_legs, nfx, nfy - 2, nfx + 4, nfy, "g")
        set_px(near_legs, nfx + 1, nfy - 2, "l")
    apply_cast_shadow(canvas, near_legs, dx=1, dy=1, shadow_map=shadow_map)
    composite_layer(canvas, near_legs)

    # Layer 5: 3/4 Robo-Cat Head
    head = create_canvas()
    hx, hy = cx + 6 + head_dip_x, torso_y - 9 + head_dip_y
    fill_polygon(head, [(hx + 2, hy - 5), (hx + 6, hy - 12), (hx + 7, hy - 4)], "D")
    set_px(head, hx + 5, hy - 8, "T")
    fill_polygon(head, [(hx - 6, hy - 4), (hx - 7, hy - 12), (hx - 1, hy - 5)], "p")
    fill_polygon(head, [(hx - 5, hy - 5), (hx - 6, hy - 10), (hx - 3, hy - 6)], "c")
    set_px(head, hx - 5, hy - 9, "G")
    fill_shaded_sphere(head, hx, hy, 8, 6, shadow="d", mid="D", lit="p", spec="I", rim="i")
    fill_rect(head, hx - 1, hy - 5, hx + 1, hy - 5, "u")
    set_px(head, hx, hy - 5, "l")
    set_px(head, hx - 6, hy + 1, "g")
    set_px(head, hx - 5, hy + 2, "l")
    fill_rect(head, hx - 3, hy - 2, hx + 6, hy + 3, "n")
    fill_rect(head, hx - 2, hy - 3, hx + 5, hy - 3, "u")
    if happy_eyes:
        set_px(head, hx - 1, hy, "G")
        set_px(head, hx, hy - 1, "G")
        set_px(head, hx + 1, hy, "G")
        set_px(head, hx + 3, hy, "G")
        set_px(head, hx + 4, hy - 1, "G")
        set_px(head, hx + 5, hy, "G")
    else:
        fill_rect(head, hx - 2, hy - 1, hx, hy + 1, "c")
        fill_rect(head, hx - 1, hy - 1, hx, hy, "G")
        set_px(head, hx - 1, hy - 1, "w")
        fill_rect(head, hx + 3, hy - 1, hx + 5, hy + 1, "c")
        fill_rect(head, hx + 4, hy - 1, hx + 5, hy, "G")
        set_px(head, hx + 4, hy - 1, "w")
    set_px(head, hx + 2, hy + 1, "y")
    if clip == 6 and phase == 0:
        fill_rect(head, hx + 1, hy + 2, hx + 4, hy + 3, "e")
        set_px(head, hx + 2, hy + 2, "w")
    else:
        set_px(head, hx + 1, hy + 2, "c")
        set_px(head, hx + 3, hy + 2, "c")
    apply_cast_shadow(canvas, head, dx=0, dy=2, shadow_map=shadow_map)
    composite_layer(canvas, head)

    # Layer 6: Special hologram heart (clip 4), eat fish/crumbs (clip 6), or landing dust (clip 2)
    if clip == 4 and phase >= 1:
        fx = create_canvas()
        draw_tiny_heart(fx, hx + 2, hy - 10 - phase * 2, "e", "Y")
        if phase == 2:
            set_px(fx, hx + 7, hy - 12, "G")
            set_px(fx, hx - 4, hy - 11, "G")
        composite_layer(canvas, fx)
    elif clip == 6:
        fx = create_canvas()
        mx, my = hx + 7, ground_y - 1
        if phase == 0:
            fill_ellipse(fx, mx, my, 3, 2, "Z")
            set_px(fx, mx - 1, my - 1, "X")
            set_px(fx, mx + 3, my, "z")
        elif phase == 1:
            fill_rect(fx, mx - 1, my - 1, mx + 1, my, "Z")
            set_px(fx, mx - 2, my - 2, "X")
            set_px(fx, mx + 2, my - 1, "i")
        elif phase == 2:
            set_px(fx, mx - 1, my - 1, "i")
            set_px(fx, mx + 1, my, "p")
            set_px(fx, mx, my - 2, "X")
        else:
            set_px(fx, hx + 4, hy - 9, "G")
            set_px(fx, hx + 6, hy - 11, "Y")
        composite_layer(canvas, fx, outline_key="k" if phase in (0, 1) else None)
    elif clip == 2 and phase == 3:
        fx = create_canvas()
        set_px(fx, cx - 10, 45, "i")
        set_px(fx, cx + 11, 45, "i")
        composite_layer(canvas, fx, outline_key=None)
    elif clip == 7:
        # Cartoon golden stream from lifted hind leg + floor splash puddle behind cat
        fx = create_canvas()
        sx = cx - 9
        draw_pixel_line(fx, sx, torso_y + 5, sx - 5, 42, "y")
        if phase % 2 == 0:
            set_px(fx, sx - 2, torso_y + 7, "Y")
            fill_ellipse(fx, sx - 6, 44, 3, 1, "y")
            set_px(fx, sx - 6, 44, "Y")
            set_px(fx, sx - 8, 42, "Y")
        else:
            set_px(fx, sx - 3, torso_y + 8, "Y")
            fill_ellipse(fx, sx - 6, 44, 4, 1, "y")
            set_px(fx, sx - 5, 44, "w")
            set_px(fx, sx - 4, 42, "Y")
        composite_layer(canvas, fx, outline_key=None)
    elif clip == 8:
        # Warm purr heart above cat while rubbing Devil's boots
        fx = create_canvas()
        draw_tiny_heart(fx, hx + 3, hy - 11 - (phase % 2), "e", "Y")
        composite_layer(canvas, fx)
    elif clip == 9:
        # Subtle winter snow flecks + plump round snowball sculpted between both reaching front paws
        dust = create_canvas()
        set_px(dust, hx - 5, hy - 11, "w")
        set_px(dust, hx - 4, hy - 10, "q")
        set_px(dust, cx - 3, torso_y - 5, "w")
        set_px(dust, cx - 2, torso_y - 5, "q")
        composite_layer(canvas, dust, outline_key=None)

        clump = create_canvas()
        sx = min(41, cx + [17, 19, 18, 17][phase])
        sy = min(41, torso_y + [5, 4, 2, 5][phase])
        if phase in (0, 2):
            draw_snow_clump(clump, sx, sy, rx=3, ry=3)
        else:
            draw_snow_clump(clump, sx, sy, rx=4, ry=3)
        set_px(clump, sx - 1, sy - 1, "w")
        composite_layer(canvas, clump, outline_key="k")

        fx = create_canvas()
        burst = [
            [(sx + 5, sy - 3, "w"), (sx + 4, sy - 5, "q"), (sx + 5, sy + 2, "X")],
            [(sx + 6, sy - 4, "w"), (sx + 7, sy - 1, "q"), (sx + 5, sy + 3, "X"), (sx + 3, sy - 6, "w")],
            [(sx + 5, sy - 6, "w"), (sx + 6, sy - 3, "q"), (hx + 8, hy - 2, "q")],
            [(sx + 5, sy - 2, "q"), (sx + 6, sy - 5, "w"), (sx + 4, sy + 3, "X")],
        ][phase]
        draw_snow_sparkles(fx, burst)
        composite_layer(canvas, fx, outline_key=None)

    return canvas


# ============================================================================
# 3. DOG BOT — 24 Frames (idle, walk, hop-jump, turbo-run, cyber-bark, sploot-sleep)
# ============================================================================

def draw_dog_frame(frame_idx: int) -> Canvas:
    clip = frame_idx // 4  # 0=idle, 1=walk, 2=jump, 3=fly, 4=special, 5=sleep, 6=eat, 7=mischief, 8=affection, 9=build_snowman
    phase = frame_idx % 4
    canvas = create_canvas()
    shadow_map = {"I": "i", "i": "H", "H": "S", "S": "s", "l": "g", "g": "u", "u": "n"}

    if clip == 5:
        # SLEEP: Cozy sphinx/sploot rest on outstretched paws + floating sapphire 'z'
        breath = 1 if phase in (1, 2) else 0
        cx, cy = 22, 39 + (1 if phase == 2 else 0)
        body = create_canvas()
        fill_shaded_sphere(body, cx, cy, 11, 5 + breath, shadow="s", mid="S", lit="H", spec="I")
        fill_rect(body, cx - 5, cy - 4, cx + 2, cy - 2, "u")
        set_px(body, cx - 2, cy - 3, "Z")
        # Outstretched paws resting on ground
        fill_rect(body, cx - 12, 43, cx - 7, 45, "l")
        fill_rect(body, cx + 6, 43, cx + 14, 45, "l")
        set_px(body, cx + 12, 43, "w")
        composite_layer(canvas, body)

        head = create_canvas()
        hx, hy = cx + 7, cy - 4
        fill_shaded_sphere(head, hx, hy, 6, 5, shadow="s", mid="S", lit="H", spec="I")
        fill_rect(head, hx + 4, hy, hx + 10, hy + 4, "i")
        fill_rect(head, hx + 8, hy, hx + 10, hy + 1, "n")
        fill_rect(head, hx - 2, hy - 2, hx + 5, hy, "n")
        fill_rect(head, hx - 1, hy - 1, hx + 1, hy - 1, "Z")
        fill_rect(head, hx + 3, hy - 1, hx + 4, hy - 1, "Z")
        fill_polygon(head, [(hx - 5, hy - 4), (hx - 8, hy + 2), (hx - 3, hy + 2), (hx - 2, hy - 3)], "S")
        draw_pixel_line(head, hx - 2, hy - 2, hx - 3, hy + 2, "k")
        composite_layer(canvas, head)

        z_layer = create_canvas()
        draw_tiny_z(z_layer, hx + 6, hy - 8 - phase, "q" if phase < 3 else "Z")
        composite_layer(canvas, z_layer)
        return canvas

    ground_y = 45
    if clip == 0:  # idle
        bob = [0, 0, -1, 0][phase]
        lift_y = 0
        wag = [-2, 1, 2, -1][phase]
        nf_dx = nf_dy = nb_dx = nb_dy = ff_dx = fb_dx = 0
        head_tilt_y = 0
        tongue = phase in (1, 3)
    elif clip == 1:  # walk
        bob = [0, -1, 0, -2][phase]
        lift_y = 0
        wag = [-2, 1, 2, -1][phase]
        nf_dx = [3, 0, -3, 0][phase]
        nf_dy = [0, -2, 0, 0][phase]
        nb_dx = [-3, 0, 3, 0][phase]
        nb_dy = [0, 0, 0, -2][phase]
        ff_dx = [-2, 0, 2, 0][phase]
        fb_dx = [2, 0, -2, 0][phase]
        head_tilt_y = 0
        tongue = phase in (1, 3)
    elif clip == 2:  # jump / playful hop
        bob = [2, -2, -1, 1][phase]
        lift_y = [0, -7, -6, 0][phase]
        wag = [-3, 3, -3, 2][phase]
        nf_dx = [-1, 5, 3, 0][phase]
        nf_dy = [0, -5, -4, 0][phase]
        nb_dx = [-1, -5, -3, 0][phase]
        nb_dy = [0, -3, -4, 0][phase]
        ff_dx = [0, 4, 2, 0][phase]
        fb_dx = [0, -4, -2, 0][phase]
        head_tilt_y = [1, -2, -1, 0][phase]
        tongue = phase in (1, 2)
    elif clip == 3:  # turbo sprint
        bob = [-1, -3, 0, -2][phase]
        lift_y = [0, -4, 0, -3][phase]
        wag = [-4, 3, -4, 3][phase]
        nf_dx = [5, 4, -4, -2][phase]
        nf_dy = [-1, -3, 0, -2][phase]
        nb_dx = [-5, -4, 4, 2][phase]
        nb_dy = [-2, -3, -1, 0][phase]
        ff_dx = [4, 2, -3, 0][phase]
        fb_dx = [-4, -2, 3, 0][phase]
        head_tilt_y = -1
        tongue = True
    elif clip == 4:  # happy cyber-bark!
        bob = [1, -2, -1, 0][phase]
        lift_y = 0
        wag = [-4, 4, -4, 4][phase]
        nf_dx = [0, 2, 1, 0][phase]
        nf_dy = [0, -2, -1, 0][phase]
        nb_dx = nb_dy = ff_dx = fb_dx = 0
        head_tilt_y = [0, -3, -2, 0][phase]
        tongue = phase in (1, 2)
    elif clip == 7:  # mischief: playful play-bow pounce & bump!
        bob = [2, 3, -1, 1][phase]
        lift_y = [0, 0, -4, 0][phase]
        wag = [-4, 4, -4, 4][phase]
        nf_dx = [2, 4, 5, 1][phase]
        nf_dy = [0, 0, -4, 0][phase]
        nb_dx = [-2, -2, -3, 0][phase]
        nb_dy = [0, 0, -2, 0][phase]
        ff_dx = [2, 3, 4, 0][phase]
        fb_dx = [-1, -1, -2, 0][phase]
        head_tilt_y = [2, 4, -1, 1][phase]
        tongue = True
    elif clip == 8:  # affection: joyful hop & happy face-lick!
        bob = [0, -2, -1, 0][phase]
        lift_y = [0, -4, -5, 0][phase]
        wag = [-4, 4, -4, 4][phase]
        nf_dx = [1, 4, 3, 1][phase]
        nf_dy = [0, -4, -3, 0][phase]
        nb_dx = [0, -2, -2, 0][phase]
        nb_dy = [0, -2, -3, 0][phase]
        ff_dx = 2
        fb_dx = 0
        head_tilt_y = [0, -3, -2, 0][phase]
        tongue = True
    elif clip == 9:  # build_snowman: energetic snow scooping, snout-nudge & paw patting!
        bob = [1, 2, -1, 0][phase]
        lift_y = 0
        wag = [-4, 4, -4, 4][phase]
        nf_dx = [4, 7, 5, 4][phase]
        nf_dy = [-5, -2, -7, -3][phase]
        nb_dx = [-1, -2, -1, -1][phase]
        nb_dy = 0
        ff_dx = [3, 5, 4, 2][phase]
        fb_dx = -1
        head_tilt_y = [2, 3, -1, 1][phase]
        tongue = True
    else:  # clip == 6: happy dip & chomp roast/bone snack!
        bob = [1, 2, 1, 0][phase]
        lift_y = 0
        wag = [-4, 4, -4, 4][phase]
        nf_dx = nf_dy = nb_dx = nb_dy = ff_dx = fb_dx = 0
        head_tilt_y = [4, 5, 3, 2][phase]
        tongue = phase in (0, 3)

    cx = 22 + (2 if clip == 7 and phase == 2 else (-3 if clip == 9 else 0))
    torso_y = 32 + bob + lift_y
    eff_ground = ground_y + lift_y

    # Layer 1: Wagging Tail
    tail = create_canvas()
    tx0, ty0 = cx - 9, torso_y - 1
    tx1, ty1 = cx - 13 + (wag // 2), torso_y - 6
    tx2, ty2 = cx - 10 + wag, torso_y - 10
    draw_pixel_line(tail, tx0, ty0, tx1, ty1, "S", thick=2)
    draw_pixel_line(tail, tx1, ty1, tx2, ty2, "H", thick=2)
    set_px(tail, tx2, ty2, "I")
    set_px(tail, tx1, ty1, "u")
    if clip == 3:
        draw_pixel_line(tail, cx - 15, torso_y + 2, cx - 20, torso_y + 2, "q")
        draw_pixel_line(tail, cx - 14, torso_y + 5, cx - 18, torso_y + 5, "Z")
    composite_layer(canvas, tail)

    # Layer 2: Far Legs
    far_legs = create_canvas()
    fg = min(45, eff_ground - 2)
    fill_shaded_cylinder(
        far_legs, cx - 5 + fb_dx, torso_y + 3, cx - 2 + fb_dx, fg, shadow="h", mid="s", lit="S"
    )
    fill_rect(far_legs, cx - 5 + fb_dx, fg - 1, cx - 1 + fb_dx, fg, "u")
    if clip == 9:
        fp_x = cx + 11 + [2, 1, 3, 2][phase]
        fp_y = torso_y + [2, 5, 1, 4][phase]
        draw_reaching_paw(far_legs, cx + 6, torso_y + 2, fp_x, fp_y, "h", "s", "S", "u", "g")
    else:
        fill_shaded_cylinder(
            far_legs, cx + 6 + ff_dx, torso_y + 3, cx + 9 + ff_dx, fg, shadow="h", mid="s", lit="S"
        )
        fill_rect(far_legs, cx + 6 + ff_dx, fg - 1, cx + 10 + ff_dx, fg, "u")
    composite_layer(canvas, far_legs)

    # Layer 3: Torso + Harness + Collar
    body = create_canvas()
    fill_shaded_sphere(body, cx, torso_y, 10, 6, shadow="s", mid="S", lit="H", spec="I", rim="i")
    fill_ellipse(body, cx + 3, torso_y + 3, 6, 3, "i")
    fill_rect(body, cx + 2, torso_y + 2, cx + 7, torso_y + 3, "I")
    fill_rect(body, cx - 6, torso_y - 5, cx + 2, torso_y - 1, "u")
    fill_rect(body, cx - 5, torso_y - 5, cx + 1, torso_y - 3, "g")
    set_px(body, cx - 3, torso_y - 4, "Z")
    set_px(body, cx - 2, torso_y - 4, "q")
    draw_pixel_line(body, cx + 4, torso_y - 3, cx + 9, torso_y + 1, "z", thick=2)
    set_px(body, cx + 7, torso_y - 1, "Z")
    fill_rect(body, cx + 8, torso_y + 1, cx + 9, torso_y + 2, "y")
    set_px(body, cx + 8, torso_y + 1, "Y")
    composite_layer(canvas, body)

    # Layer 4: Near Legs
    near_legs = create_canvas()
    nbx = cx - 7 + nb_dx
    nby = min(45, eff_ground + nb_dy)
    fill_shaded_cylinder(
        near_legs, nbx, torso_y + 2, nbx + 3, nby, shadow="s", mid="S", lit="H", spec="i"
    )
    fill_rect(near_legs, nbx, nby - 2, nbx + 4, nby, "l")
    set_px(near_legs, nbx + 1, nby - 1, "w")

    nfx = cx + 3 + nf_dx
    nfy = min(45, eff_ground + nf_dy)
    if clip == 9:
        paw_x = cx + 11 + [1, 3, 2, 1][phase]
        paw_y = torso_y + [5, 2, 0, 4][phase]
        draw_reaching_paw(near_legs, cx + 4, torso_y + 3, paw_x, paw_y, "s", "S", "H", "l", "w")
    else:
        fill_shaded_cylinder(
            near_legs, nfx, torso_y + 2, nfx + 3, nfy, shadow="s", mid="S", lit="H", spec="i"
        )
        fill_rect(near_legs, nfx, nfy - 2, nfx + 4, nfy, "l")
        set_px(near_legs, nfx + 1, nfy - 1, "w")
    apply_cast_shadow(canvas, near_legs, dx=1, dy=1, shadow_map=shadow_map)
    composite_layer(canvas, near_legs)

    # Layer 5: 3/4 Robo-Dog Head
    head = create_canvas()
    hx, hy = cx + 7, torso_y - 9 + head_tilt_y
    fill_polygon(head, [(hx + 2, hy - 5), (hx + 6, hy - 11), (hx + 7, hy - 4)], "s")
    fill_shaded_sphere(head, hx, hy, 7, 6, shadow="s", mid="S", lit="H", spec="I", rim="i")
    fill_rect(head, hx + 4, hy - 1, hx + 11, hy + 4, "i")
    fill_rect(head, hx + 5, hy - 1, hx + 10, hy + 1, "I")
    fill_rect(head, hx + 4, hy + 3, hx + 10, hy + 4, "p")
    fill_rect(head, hx + 9, hy - 1, hx + 11, hy + 1, "n")
    set_px(head, hx + 10, hy - 1, "l")
    if tongue:
        fill_rect(head, hx + 7, hy + 4, hx + 8, hy + 5, "e")
        set_px(head, hx + 7, hy + 4, "o")
    fill_rect(head, hx - 2, hy - 3, hx + 6, hy, "n")
    if (clip == 6 and phase in (1, 2)) or clip in (8, 9):
        # Happy ^ ^ chewing/affection/snowman-building visor
        set_px(head, hx - 1, hy - 1, "q")
        set_px(head, hx, hy - 2, "q")
        set_px(head, hx + 1, hy - 1, "q")
        set_px(head, hx + 3, hy - 1, "q")
        set_px(head, hx + 4, hy - 2, "q")
        set_px(head, hx + 5, hy - 1, "q")
    else:
        fill_rect(head, hx - 1, hy - 2, hx + 1, hy - 1, "Z")
        set_px(head, hx - 1, hy - 2, "q")
        fill_rect(head, hx + 3, hy - 2, hx + 5, hy - 1, "Z")
        set_px(head, hx + 3, hy - 2, "w")
    # Floppy mechanical ear (sweeps back on sprint/jump!)
    ear_back = -3 if clip in (2, 3) else 0
    fill_polygon(
        head,
        [(hx - 6, hy - 5), (hx - 9 + ear_back, hy + 1), (hx - 4 + ear_back, hy + 2), (hx - 3, hy - 4)],
        "S",
    )
    draw_pixel_line(head, hx - 6, hy - 4, hx - 8 + ear_back, hy, "H")
    draw_pixel_line(head, hx - 3, hy - 3, hx - 4 + ear_back, hy + 2, "k")
    set_px(head, hx - 5, hy - 3, "l")
    apply_cast_shadow(canvas, head, dx=0, dy=2, shadow_map=shadow_map)
    composite_layer(canvas, head)

    # Layer 6: Special cyber-bark sound arcs (clip 4) or roast/bone snack (clip 6)
    if clip == 4 and phase in (1, 2):
        fx = create_canvas()
        bx = hx + 13
        draw_pixel_line(fx, bx, hy - 2, bx + 2, hy - 4, "q")
        draw_pixel_line(fx, bx + 1, hy + 1, bx + 3, hy + 1, "Y")
        draw_pixel_line(fx, bx, hy + 3, bx + 2, hy + 5, "Z")
        if phase == 2:
            set_px(fx, bx + 4, hy - 5, "w")
            set_px(fx, bx + 4, hy + 1, "q")
        composite_layer(canvas, fx, outline_key=None)
    elif clip == 6:
        fx = create_canvas()
        mx, my = min(44, hx + 10), ground_y - 1
        if phase == 0:
            fill_ellipse(fx, mx, my, 3, 2, "S")
            set_px(fx, mx - 1, my - 1, "H")
            set_px(fx, mx + 3, my, "w")
        elif phase == 1:
            fill_rect(fx, mx - 1, my - 1, mx + 1, my, "S")
            set_px(fx, mx + 2, my - 1, "w")
            set_px(fx, mx - 2, my - 2, "I")
        elif phase == 2:
            set_px(fx, mx, my, "w")
            set_px(fx, mx - 2, my - 2, "I")
            set_px(fx, mx + 1, my - 2, "H")
        else:
            set_px(fx, hx + 4, hy - 10, "q")
            set_px(fx, hx + 6, hy - 12, "Y")
        composite_layer(canvas, fx, outline_key="k" if phase in (0, 1) else None)
    elif clip == 7 and phase >= 1:
        # Playful pounce impact/motion sparks
        fx = create_canvas()
        set_px(fx, hx + 12, hy + 2, "Y")
        set_px(fx, hx + 14, hy + 4, "w")
        set_px(fx, cx - 14, torso_y + 2, "q")
        composite_layer(canvas, fx, outline_key=None)
    elif clip == 8:
        # Happy licking tongue droplet + floating love heart
        fx = create_canvas()
        draw_tiny_heart(fx, hx + 4, hy - 11 - (phase % 2), "e", "Y")
        if phase in (1, 2):
            set_px(fx, hx + 11, hy + 4, "e")
            set_px(fx, hx + 12, hy + 3, "o")
        composite_layer(canvas, fx)
    elif clip == 9:
        # Playful snow dab atop snout + plump round snowball sculpted by reaching front paws!
        dab = create_canvas()
        set_px(dab, hx + 9, hy - 2, "w")
        set_px(dab, hx + 10, hy - 2, "q")
        set_px(dab, hx + 9, hy - 3, "w")
        composite_layer(canvas, dab, outline_key=None)

        clump = create_canvas()
        sx = min(41, cx + [17, 19, 18, 17][phase])
        sy = min(41, torso_y + [6, 4, 2, 5][phase])
        if phase in (0, 2):
            draw_snow_clump(clump, sx, sy, rx=3, ry=3)
        else:
            draw_snow_clump(clump, sx, sy, rx=4, ry=3)
        set_px(clump, sx - 1, sy - 1, "w")
        composite_layer(canvas, clump, outline_key="k")

        fx = create_canvas()
        burst = [
            [(sx + 5, sy - 3, "w"), (sx + 6, sy, "q"), (hx + 12, hy - 2, "w")],
            [(sx + 6, sy - 4, "w"), (sx + 7, sy - 1, "q"), (sx + 5, sy + 2, "X"), (hx + 13, hy, "q")],
            [(sx + 5, sy - 5, "w"), (sx + 6, sy - 2, "q"), (hx + 12, hy - 4, "w")],
            [(sx + 5, sy - 3, "q"), (sx + 7, sy, "w"), (sx + 4, sy + 3, "X")],
        ][phase]
        draw_snow_sparkles(fx, burst)
        composite_layer(canvas, fx, outline_key=None)

    return canvas


# ============================================================================
# 4. DRAGON BOT — 24 Frames (idle, walk, takeoff-jump, SOARING FLY, fire-breath, sleep)
# ============================================================================

def draw_dragon_frame(frame_idx: int) -> Canvas:
    clip = frame_idx // 4  # 0=idle, 1=walk, 2=jump, 3=fly, 4=special, 5=sleep, 6=eat, 7=mischief, 8=affection, 9=build_snowman
    phase = frame_idx % 4
    canvas = create_canvas()
    shadow_map = {"Y": "y", "y": "o", "o": "e", "e": "R", "R": "r", "l": "g", "g": "u", "u": "n"}

    if clip == 5:
        # SLEEP: Coiled cyber-dragon rest with folded crimson wings + golden 'z'
        breath = 1 if phase in (1, 2) else 0
        cx, cy = 23, 38 + (1 if phase == 2 else 0)
        coil = create_canvas()
        # Tail curled snugly behind
        draw_pixel_line(coil, cx - 8, 43, cx - 14, 41, "r", thick=2)
        fill_ellipse(coil, cx - 15, 40, 2, 2, "o")
        set_px(coil, cx - 15, 40, "Y" if phase in (0, 2) else "y")
        # Coiled body & folded crimson wing cape
        fill_shaded_sphere(coil, cx, cy, 10, 6 + breath, shadow="r", mid="R", lit="e", spec="o")
        fill_ellipse(coil, cx + 3, cy + 2, 5, 3, "y")
        # Folded wing ridge across back
        fill_polygon(coil, [(cx - 7, cy - 3), (cx + 1, cy - 5), (cx + 2, cy + 4), (cx - 8, cy + 4)], "R")
        draw_pixel_line(coil, cx - 7, cy - 3, cx + 1, cy - 5, "g")
        fill_rect(coil, cx - 4, 43, cx + 6, 45, "g")
        composite_layer(canvas, coil)

        head = create_canvas()
        hx, hy = cx + 6, cy - 5
        draw_pixel_line(head, hx + 1, hy - 4, hx - 2, hy - 9, "y")
        fill_shaded_sphere(head, hx, hy, 6, 5, shadow="r", mid="R", lit="e", spec="o")
        fill_rect(head, hx + 4, hy - 1, hx + 11, hy + 3, "R")
        fill_rect(head, hx + 5, hy + 2, hx + 10, hy + 3, "y")
        fill_rect(head, hx, hy - 2, hx + 5, hy, "n")
        fill_rect(head, hx + 1, hy - 1, hx + 4, hy - 1, "y")
        draw_pixel_line(head, hx - 3, hy - 4, hx - 7, hy - 8, "Y")
        composite_layer(canvas, head)

        z_layer = create_canvas()
        draw_tiny_z(z_layer, hx + 6, hy - 9 - phase, "Y" if phase < 3 else "o")
        composite_layer(canvas, z_layer)
        return canvas

    # Motion parameters per clip
    is_flying_pose = clip == 3 or (clip == 2 and phase in (1, 2))
    ground_y = 45

    if clip == 0:  # idle
        bob = [0, -1, 0, 1][phase]
        lift_y = 0
        wing_dy = [-2, 0, 2, 0][phase]
        tail_dy = [-2, 0, 2, 0][phase]
        stride = 0
        ember_puff = phase in (1, 2)
    elif clip == 1:  # walk
        bob = [0, -1, -2, -1][phase]
        lift_y = 0
        wing_dy = [-5, -1, 3, -1][phase]
        tail_dy = [-2, 0, 2, 0][phase]
        stride = [3, 0, -3, 0][phase]
        ember_puff = phase in (1, 2)
    elif clip == 2:  # jump / explosive wing takeoff
        bob = [2, -2, -1, 1][phase]
        lift_y = [0, -8, -7, -1][phase]
        wing_dy = [-7, 5, 1, -3][phase]
        tail_dy = [2, 3, 1, 0][phase]
        stride = 0
        ember_puff = phase in (1, 2)
    elif clip == 3:  # FULL MID-AIR SOARING FLY!!
        bob = [-2, 0, 2, 0][phase]
        lift_y = -7
        wing_dy = [-8, -1, 7, 0][phase]
        tail_dy = [-3, 0, 3, 0][phase]
        stride = 0
        ember_puff = phase in (1, 2)
    elif clip == 4:  # FIRE BREATH ROAR!!
        bob = [1, -1, -1, 0][phase]
        lift_y = 0
        wing_dy = [-6, -7, -4, -1][phase]
        tail_dy = [-1, 2, 3, 0][phase]
        stride = 0
        ember_puff = True
    elif clip == 7:  # mischief: wing-bite clamp & pull back!
        bob = [0, 1, 0, 1][phase]
        lift_y = 0
        wing_dy = [-6, -2, -5, -1][phase]
        tail_dy = [-1, 2, -1, 2][phase]
        stride = [2, -2, 2, -2][phase]
        ember_puff = False
    elif clip == 8:  # affection: gentle warm head-rub nuzzle
        bob = [0, 1, 1, 0][phase]
        lift_y = 0
        wing_dy = [1, 2, 1, 0][phase]
        tail_dy = [-2, 2, -1, 2][phase]
        stride = 0
        ember_puff = False
    elif clip == 9:  # build_snowman: dual-claw snow sculpting & patting!
        bob = [1, 0, -1, 0][phase]
        lift_y = 0
        wing_dy = [-3, 1, -4, 0][phase]
        tail_dy = [-1, 2, -2, 1][phase]
        stride = [1, 2, 1, 0][phase]
        ember_puff = False
    else:  # clip == 6: relaxed wings & munch roast drumstick!
        bob = [1, 2, 1, 0][phase]
        lift_y = 0
        wing_dy = [2, 3, 2, 1][phase]
        tail_dy = [-2, 2, -1, 2][phase]
        stride = 0
        ember_puff = False

    cx = 21 if clip == 4 else (21 + stride if clip == 7 else (20 if clip == 9 else 23))
    torso_y = 30 + bob + lift_y

    # Layer 1: Spiked Mechanical Dragon Tail + Flame Tip + Far Wing
    tail_wing = create_canvas()
    draw_pixel_line(tail_wing, cx - 7, torso_y + 4, cx - 13, torso_y + 5 + (tail_dy // 2), "r", thick=2)
    draw_pixel_line(tail_wing, cx - 13, torso_y + 5 + (tail_dy // 2), cx - 16, torso_y + 1 + tail_dy, "R", thick=2)
    set_px(tail_wing, cx - 10, torso_y + 3, "y")
    set_px(tail_wing, cx - 14, torso_y + 2 + (tail_dy // 2), "y")
    fx, fy = cx - 17, torso_y + tail_dy
    fill_ellipse(tail_wing, fx, fy, 2, 2, "o")
    set_px(tail_wing, fx, fy, "Y")
    set_px(tail_wing, fx - 1, fy - 1, "y")

    # Far Wing (extra wide when soaring!)
    wing_reach = 17 if is_flying_pose else 15
    fw_tip_x = min(45, cx + wing_reach)
    fw_tip_y = max(3, torso_y - 14 + wing_dy)
    fill_polygon(
        tail_wing,
        [
            (cx + 2, torso_y - 4),
            (cx + 9, torso_y - 12 + (wing_dy // 2)),
            (fw_tip_x, fw_tip_y),
            (fw_tip_x - 2, fw_tip_y + 9),
            (cx + 8, torso_y + 1),
        ],
        "r",
    )
    fill_polygon(
        tail_wing,
        [
            (cx + 4, torso_y - 4),
            (cx + 9, torso_y - 10 + (wing_dy // 2)),
            (fw_tip_x - 2, fw_tip_y + 3),
            (cx + 8, torso_y - 1),
        ],
        "R",
    )
    draw_pixel_line(tail_wing, cx + 2, torso_y - 4, fw_tip_x, fw_tip_y, "u")
    composite_layer(canvas, tail_wing)

    # Layer 2: Far Clawed Leg (tucked sleekly beneath belly when soaring!)
    far_leg = create_canvas()
    if is_flying_pose:
        fl_x = cx + 1
        fl_y = torso_y + 10
        fill_rect(far_leg, fl_x, torso_y + 5, fl_x + 4, fl_y, "r")
        fill_rect(far_leg, fl_x - 1, fl_y - 1, fl_x + 3, fl_y + 1, "u")
        set_px(far_leg, fl_x + 3, fl_y + 1, "l")
    else:
        fg = ground_y - 2
        fl_x = cx + 4 - stride
        fill_shaded_cylinder(far_leg, fl_x, torso_y + 4, fl_x + 4, fg, shadow="n", mid="r", lit="R")
        fill_rect(far_leg, fl_x, fg - 1, fl_x + 5, fg, "u")
        set_px(far_leg, fl_x + 5, fg, "l")
    composite_layer(canvas, far_leg)

    # Layer 3: Armored 3/4 Body + Segmented Gold Belly (+ Underside Flight Jet when flying/takeoff!)
    body = create_canvas()
    fill_shaded_sphere(body, cx, torso_y, 9, 8, shadow="r", mid="R", lit="e", spec="o", rim="y")
    fill_ellipse(body, cx + 3, torso_y + 2, 5, 6, "o")
    fill_ellipse(body, cx + 4, torso_y + 1, 4, 5, "y")
    fill_rect(body, cx + 3, torso_y - 2, cx + 6, torso_y - 2, "Y")
    if clip == 4 and phase in (0, 1):
        # Chest charges up blazing bright gold before fire breath!
        fill_rect(body, cx + 3, torso_y, cx + 6, torso_y + 2, "Y")
    draw_pixel_line(body, cx + 1, torso_y, cx + 7, torso_y, "d")
    draw_pixel_line(body, cx + 1, torso_y + 3, cx + 7, torso_y + 3, "d")
    draw_pixel_line(body, cx + 2, torso_y + 6, cx + 6, torso_y + 6, "d")
    set_px(body, cx - 5, torso_y - 6, "g")
    set_px(body, cx - 7, torso_y - 3, "l")
    if is_flying_pose:
        # Glowing hover jet flame under belly while airborne!
        jet_h = 5 if phase in (1, 2) else 3
        fill_rect(body, cx - 2, torso_y + 9, cx + 1, torso_y + 9 + jet_h, "o")
        fill_rect(body, cx - 1, torso_y + 9, cx, torso_y + 9 + max(1, jet_h - 2), "Y")
    composite_layer(canvas, body)

    # Layer 4: Near Clawed Leg (tucked when soaring!) + Foreground Cyber-Arm
    near_leg = create_canvas()
    if is_flying_pose:
        nl_x = cx - 5
        nl_y = torso_y + 10
        fill_rect(near_leg, nl_x, torso_y + 5, nl_x + 4, nl_y, "R")
        fill_rect(near_leg, nl_x - 1, nl_y - 1, nl_x + 4, nl_y + 1, "g")
        set_px(near_leg, nl_x + 4, nl_y + 1, "w")
    else:
        nl_x = cx - 4 + stride
        nl_y = ground_y - (2 if (clip == 1 and phase == 1) else 0)
        fill_shaded_cylinder(near_leg, nl_x, torso_y + 4, nl_x + 4, nl_y, shadow="r", mid="R", lit="e", spec="o")
        fill_rect(near_leg, nl_x, nl_y - 2, nl_x + 6, nl_y, "g")
        set_px(near_leg, nl_x + 5, nl_y, "w")
        set_px(near_leg, nl_x + 6, nl_y, "l")
        set_px(near_leg, nl_x + 1, nl_y - 2, "l")

    if clip == 9:
        # Both cyber-arms reach forward dynamically to scoop, stack & pat snow!
        arm_dx = [2, 4, 3, 2][phase]
        arm_dy = [2, 0, -3, 1][phase]
        far_arm_dy = [-1, 2, 0, -2][phase]
        # Far sculpting claw
        fill_rect(near_leg, cx + 6, torso_y - 2 + far_arm_dy, cx + 11 + (arm_dx // 2), torso_y + far_arm_dy, "r")
        set_px(near_leg, cx + 11 + (arm_dx // 2), torso_y - 1 + far_arm_dy, "l")
        # Near sculpting claw
        fill_rect(near_leg, cx + 6, torso_y + arm_dy, cx + 11 + arm_dx, torso_y + 2 + arm_dy, "R")
        set_px(near_leg, cx + 8, torso_y + arm_dy, "e")
        set_px(near_leg, cx + 11 + arm_dx, torso_y + arm_dy, "l")
        set_px(near_leg, cx + 11 + arm_dx, torso_y + 2 + arm_dy, "w")
    else:
        fill_rect(near_leg, cx + 6, torso_y, cx + 10, torso_y + 2, "R")
        set_px(near_leg, cx + 7, torso_y, "e")
        set_px(near_leg, cx + 10, torso_y + 1, "l")
        set_px(near_leg, cx + 10, torso_y + 2, "w")
    apply_cast_shadow(canvas, near_leg, dx=1, dy=1, shadow_map=shadow_map)
    composite_layer(canvas, near_leg)

    # Layer 5: Fierce 2.5D Cyber-Dragon Head + Horns + Armored Snout
    head = create_canvas()
    hx = cx + 6 + (1 if (clip == 4 and phase in (1, 2)) else (2 if clip in (6, 8, 9) else (3 if clip == 7 and phase in (0, 2) else 0)))
    hy = torso_y - 11 + (-1 if (clip == 4 and phase == 0) else ([5, 7, 4, 2][phase] if clip == 6 else (3 if clip == 8 else ([2, 1, 0, 2][phase] if clip == 9 else 0))))
    draw_pixel_line(head, hx + 1, hy - 4, hx - 3, hy - 11, "d", thick=2)
    draw_pixel_line(head, hx + 1, hy - 5, hx - 2, hy - 11, "y")
    fill_shaded_sphere(head, hx, hy, 7, 6, shadow="r", mid="R", lit="e", spec="o", rim="y")

    jaw_open = 2 if ((clip == 4 and phase in (1, 2)) or (clip == 6 and phase in (0, 2))) else 0
    fill_rect(head, hx + 4, hy - 2, hx + 12, hy + 2, "R")
    fill_rect(head, hx + 5, hy - 2, hx + 11, hy, "e")
    fill_rect(head, hx + 5, hy + 2 + jaw_open, hx + 11, hy + 3 + jaw_open, "y")
    if jaw_open > 0:
        fill_rect(head, hx + 6, hy + 2, hx + 11, hy + 3, "o")
        set_px(head, hx + 9, hy + 2, "Y")
    set_px(head, hx + 10, hy - 1, "Y")
    set_px(head, hx + 7, hy + 2, "w")
    set_px(head, hx + 10, hy + 2, "w")
    if ember_puff and clip != 4:
        set_px(head, hx + 13, hy, "o")
        set_px(head, hx + 14, hy - 1, "Y")
    fill_rect(head, hx - 1, hy - 3, hx + 6, hy, "n")
    if (clip == 6 and phase in (1, 2, 3)) or clip in (8, 9):
        # Happy ^ visor eye while chewing, nuzzling, or building a snowman!
        set_px(head, hx + 1, hy - 1, "Y")
        set_px(head, hx + 2, hy - 2, "Y")
        set_px(head, hx + 3, hy - 2, "w")
        set_px(head, hx + 4, hy - 1, "Y")
    else:
        fill_rect(head, hx + 1, hy - 2, hx + 5, hy - 1, "o")
        fill_rect(head, hx + 2, hy - 2, hx + 4, hy - 1, "Y")
        set_px(head, hx + 3, hy - 2, "w")
    draw_pixel_line(head, hx - 3, hy - 4, hx - 9, hy - 10, "o", thick=2)
    draw_pixel_line(head, hx - 3, hy - 5, hx - 8, hy - 10, "Y")
    set_px(head, hx - 9, hy - 10, "w")
    apply_cast_shadow(canvas, head, dx=0, dy=2, shadow_map=shadow_map)
    composite_layer(canvas, head)

    # Layer 6: Near Articulated Cyber-Dragon Wing (extra sweeping during fly!)
    near_wing = create_canvas()
    nw_mid_x = cx - 9
    nw_mid_y = torso_y - 9 + (wing_dy // 2)
    nw_tip_x = max(3, cx - (20 if is_flying_pose else 18))
    nw_tip_y = max(3, torso_y - 13 + wing_dy)
    fill_polygon(
        near_wing,
        [
            (cx - 2, torso_y - 2),
            (nw_mid_x, nw_mid_y),
            (nw_tip_x, nw_tip_y),
            (nw_tip_x + 3, nw_tip_y + 10),
            (cx - 10, torso_y + 3 + (wing_dy // 3)),
            (cx - 3, torso_y + 3),
        ],
        "R",
    )
    fill_polygon(
        near_wing,
        [
            (cx - 4, torso_y - 1),
            (nw_mid_x, nw_mid_y + 1),
            (nw_tip_x + 2, nw_tip_y + 3),
            (cx - 9, torso_y + 1 + (wing_dy // 3)),
        ],
        "e",
    )
    draw_pixel_line(near_wing, nw_mid_x, nw_mid_y + 1, cx - 12, torso_y + 2 + (wing_dy // 3), "o")
    draw_pixel_line(near_wing, cx - 2, torso_y - 2, nw_mid_x, nw_mid_y, "g", thick=2)
    draw_pixel_line(near_wing, nw_mid_x, nw_mid_y, nw_tip_x, nw_tip_y, "l")
    set_px(near_wing, nw_mid_x, nw_mid_y, "Y")
    set_px(near_wing, nw_tip_x + 1, nw_tip_y + 1, "y")
    apply_cast_shadow(canvas, near_wing, dx=1, dy=1, shadow_map=shadow_map)
    composite_layer(canvas, near_wing)

    # Layer 7: Blazing Fire Breath cone (clip 4, phases 1..3)!
    if clip == 4 and phase >= 1:
        flame = create_canvas()
        mx, my = hx + 12, hy + 2
        if phase == 1:
            fill_ellipse(flame, mx + 2, my, 3, 2, "o")
            fill_ellipse(flame, mx + 1, my, 2, 1, "Y")
        elif phase == 2:
            fill_polygon(
                flame,
                [(mx, my - 1), (mx + 6, my - 5), (mx + 12, my - 4), (mx + 13, my + 2), (mx + 7, my + 5), (mx, my + 2)],
                "e",
            )
            fill_polygon(
                flame,
                [(mx, my), (mx + 6, my - 3), (mx + 10, my - 2), (mx + 10, my + 2), (mx + 6, my + 3)],
                "o",
            )
            fill_ellipse(flame, mx + 4, my, 4, 2, "y")
            fill_rect(flame, mx + 1, my, mx + 4, my + 1, "Y")
            set_px(flame, mx + 2, my, "w")
        else:
            # Phase 3: lingering rising flame embers
            fill_ellipse(flame, mx + 5, my - 2, 2, 2, "o")
            set_px(flame, mx + 5, my - 2, "Y")
            set_px(flame, mx + 9, my - 4, "y")
            set_px(flame, mx + 8, my + 2, "e")
        composite_layer(canvas, flame)
    elif clip == 6:
        # Layer 7: Roast meat drumstick & bite crumbs while dining
        snack = create_canvas()
        mx = min(43, hx + 12)
        my = min(44, hy + 4)
        if phase == 0:
            fill_ellipse(snack, mx, my, 3, 2, "S")
            set_px(snack, mx - 1, my - 1, "H")
            set_px(snack, mx + 3, my, "w")
        elif phase == 1:
            fill_rect(snack, mx - 1, my - 1, mx + 1, my, "S")
            set_px(snack, mx + 2, my, "w")
            set_px(snack, mx - 1, my - 2, "I")
        elif phase == 2:
            set_px(snack, mx - 1, my, "H")
            set_px(snack, mx + 1, my - 1, "I")
        else:
            set_px(snack, hx + 5, hy - 11, "Y")
            set_px(snack, hx + 7, hy - 13, "w")
        composite_layer(canvas, snack, outline_key="k" if phase in (0, 1) else None)
    elif clip == 7:
        # Tug/bite clamp sparks right around the clamped snout
        fx = create_canvas()
        sx = min(44, hx + 12)
        sy = hy + 1
        set_px(fx, sx, sy - 2, "Y")
        set_px(fx, sx + 1, sy, "w")
        set_px(fx, sx, sy + 2, "o")
        composite_layer(canvas, fx, outline_key=None)
    elif clip == 8:
        # Warm ember heart above nuzzling dragon_bot
        fx = create_canvas()
        draw_tiny_heart(fx, hx + 5, hy - 11 - (phase % 2), "e", "Y")
        composite_layer(canvas, fx)
    elif clip == 9:
        # Subtle snow fleck on snout + plump round snowball held & sculpted between claws + frost sparkles
        dab = create_canvas()
        set_px(dab, hx + 8, hy - 3, "w")
        set_px(dab, hx + 9, hy - 3, "q")
        composite_layer(canvas, dab, outline_key=None)

        clump = create_canvas()
        sx = min(41, cx + [16, 18, 17, 16][phase])
        sy = min(41, torso_y + [2, 0, -2, 1][phase])
        if phase in (0, 2):
            draw_snow_clump(clump, sx, sy, rx=3, ry=3)
        else:
            draw_snow_clump(clump, sx, sy, rx=4, ry=3)
        set_px(clump, sx - 1, sy - 1, "w")
        composite_layer(canvas, clump, outline_key="k")

        fx = create_canvas()
        burst = [
            [(sx + 5, sy - 3, "w"), (sx + 6, sy + 1, "q"), (hx + 12, hy + 1, "q")],
            [(sx + 6, sy - 4, "w"), (sx + 7, sy - 1, "q"), (sx + 5, sy + 3, "X"), (sx + 3, sy - 5, "w")],
            [(sx + 5, sy - 5, "w"), (sx + 6, sy - 2, "q"), (hx + 13, hy - 3, "w")],
            [(sx + 5, sy - 3, "q"), (sx + 7, sy, "w"), (sx + 4, sy + 4, "X")],
        ][phase]
        draw_snow_sparkles(fx, burst)
        composite_layer(canvas, fx, outline_key=None)

    return canvas


# ============================================================================
# PNG Encoder & Exporter
# ============================================================================

def write_png(path: Path, width: int, height: int, rgba_rows: list[bytes]) -> None:
    raw = bytearray()
    for row in rgba_rows:
        raw.append(0)
        raw.extend(row)

    def chunk(tag: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    png = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", ihdr)
        + chunk(b"IDAT", zlib.compress(bytes(raw), level=9))
        + chunk(b"IEND", b"")
    )
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(png)


def canvas_to_rgba_rows(canvas: Canvas, palette: dict[str, Rgba]) -> list[bytes]:
    rows: list[bytes] = []
    for y in range(FRAME_H):
        buf = bytearray(FRAME_W * 4)
        for x in range(FRAME_W):
            key = canvas[y][x]
            if key is not None:
                r, g, b, a = palette[key]
                off = x * 4
                buf[off] = r
                buf[off + 1] = g
                buf[off + 2] = b
                buf[off + 3] = a
        rows.append(bytes(buf))
    return rows


def export_animal_bot(
    bot_id: str,
    draw_fn,
    palette: dict[str, Rgba],
    idle_fps: int,
    walk_fps: int,
    jump_fps: int,
    fly_fps: int,
    special_fps: int,
    sleep_fps: int,
    eat_fps: int,
    mischief_fps: float,
    affection_fps: float,
    build_snowman_fps: float,
    run_start: int,
    run_fps: float,
) -> tuple[Path, Path, int, list[Canvas]]:
    frames = [draw_fn(i) for i in range(ACTIVE_FRAMES)]
    used_colors: set[str] = set()
    for fr in frames:
        for row in fr:
            for key in row:
                if key is not None:
                    used_colors.add(key)

    # Assemble 384x192 sheet (8 columns x 4 rows; slots 28..31 stay transparent)
    sheet_rows: list[bytes] = []
    for r_idx in range(ROWS):
        for y in range(FRAME_H):
            buf = bytearray(SHEET_W * 4)
            for c_idx in range(COLS):
                frame_idx = r_idx * COLS + c_idx
                if frame_idx >= ACTIVE_FRAMES:
                    continue
                fr = frames[frame_idx]
                base_x = c_idx * FRAME_W
                for x in range(FRAME_W):
                    key = fr[y][x]
                    if key is not None:
                        r, g, b, a = palette[key]
                        off = (base_x + x) * 4
                        buf[off] = r
                        buf[off + 1] = g
                        buf[off + 2] = b
                        buf[off + 3] = a
            sheet_rows.append(bytes(buf))

    out_dir = ASSETS_CHAR_DIR / bot_id
    sheet_path = out_dir / "body_sheet.png"
    icon_path = out_dir / "icon.png"
    json_path = out_dir / f"{bot_id}.json"

    write_png(sheet_path, SHEET_W, SHEET_H, sheet_rows)
    write_png(icon_path, FRAME_W, FRAME_H, canvas_to_rgba_rows(frames[0], palette))

    def make_clip(start: int, fps: float, loop: bool) -> dict:
        dur = max(60, int(round(1000.0 / float(fps))))
        return {
            "frames": [start, start + 1, start + 2, start + 3],
            "durationsMs": [dur, dur, dur, dur],
            "fps": float(fps),
            "loop": loop,
        }

    atlas = {
        "schemaVersion": 1,
        "id": bot_id,
        "image": "body_sheet.png",
        "frameWidth": FRAME_W,
        "frameHeight": FRAME_H,
        "columns": COLS,
        "anchor": {"x": ANCHOR_X, "y": ANCHOR_Y},
        "animations": {
            "idle": make_clip(0, idle_fps, True),
            "walk": make_clip(4, walk_fps, True),
            "jump": make_clip(8, jump_fps, False),
            "fly": make_clip(12, fly_fps, True),
            "special": make_clip(16, special_fps, False),
            "sleep": make_clip(20, sleep_fps, True),
            "run": make_clip(run_start, run_fps, True),
            "eat": make_clip(24, eat_fps, True),
            "mischief": make_clip(28, mischief_fps, True),
            "affection": make_clip(32, affection_fps, True),
            "build_snowman": make_clip(36, build_snowman_fps, True),
        },
        "wearables": [],
    }
    json_path.write_text(json.dumps(atlas, indent=2) + "\n", encoding="utf-8")
    return sheet_path, icon_path, len(used_colors), frames


def write_eat_preview(
    bot_frames: list[tuple[str, list[Canvas]]],
    palette: dict[str, Rgba],
) -> Path:
    OUT_ART_DIR.mkdir(parents=True, exist_ok=True)
    scale = 3
    pad = 8
    label_h = 16
    cell = FRAME_W * scale
    w = pad + 4 * (cell + pad)
    h = pad + len(bot_frames) * (label_h + cell + pad)
    preview = Image.new("RGBA", (w, h), (24, 20, 34, 255))
    draw = ImageDraw.Draw(preview)

    for row_idx, (bot_id, frames) in enumerate(bot_frames):
        ry = pad + row_idx * (label_h + cell + pad)
        draw.text((pad, ry + 1), f"{bot_id.upper()} - EAT (frames 24..27)", fill=(235, 205, 130, 255))
        for fi in range(4):
            rx = pad + fi * (cell + pad)
            draw.rectangle(
                [rx, ry + label_h, rx + cell - 1, ry + label_h + cell - 1],
                fill=(38, 34, 52, 255),
                outline=(66, 58, 92, 255),
            )
            gy = ry + label_h + ANCHOR_Y * scale
            draw.line([(rx + 1, gy), (rx + cell - 2, gy)], fill=(74, 118, 86, 140))
            fr = frames[24 + fi]
            fim = Image.new("RGBA", (FRAME_W, FRAME_H), (0, 0, 0, 0))
            px = fim.load()
            for y in range(FRAME_H):
                for x in range(FRAME_W):
                    key = fr[y][x]
                    if key is not None:
                        px[x, y] = palette[key]
            up = fim.resize((cell, cell), Image.Resampling.NEAREST)
            preview.alpha_composite(up, (rx, ry + label_h))

    out_path = OUT_ART_DIR / "animal_bots_eat_preview.png"
    preview.save(out_path, optimize=True)
    return out_path


def write_living_preview(
    bot_frames: list[tuple[str, list[Canvas]]],
    palette: dict[str, Rgba],
) -> Path:
    OUT_ART_DIR.mkdir(parents=True, exist_ok=True)
    scale = 3
    pad = 8
    label_h = 16
    cell = FRAME_W * scale
    cols_count = 8  # 4 mischief + 4 affection side by side
    w = pad + cols_count * (cell + pad)
    h = pad + len(bot_frames) * (label_h + cell + pad)
    preview = Image.new("RGBA", (w, h), (24, 20, 34, 255))
    draw = ImageDraw.Draw(preview)

    for row_idx, (bot_id, frames) in enumerate(bot_frames):
        ry = pad + row_idx * (label_h + cell + pad)
        draw.text(
            (pad, ry + 1),
            f"{bot_id.upper()} - MISCHIEF (28..31) | AFFECTION (32..35)",
            fill=(235, 205, 130, 255),
        )
        for fi in range(cols_count):
            rx = pad + fi * (cell + pad)
            border_col = (210, 120, 72, 255) if fi < 4 else (120, 210, 150, 255)
            draw.rectangle(
                [rx, ry + label_h, rx + cell - 1, ry + label_h + cell - 1],
                fill=(38, 34, 52, 255),
                outline=border_col,
            )
            gy = ry + label_h + ANCHOR_Y * scale
            draw.line([(rx + 1, gy), (rx + cell - 2, gy)], fill=(74, 118, 86, 140))
            fr = frames[28 + fi]
            fim = Image.new("RGBA", (FRAME_W, FRAME_H), (0, 0, 0, 0))
            px = fim.load()
            for y in range(FRAME_H):
                for x in range(FRAME_W):
                    key = fr[y][x]
                    if key is not None:
                        px[x, y] = palette[key]
            up = fim.resize((cell, cell), Image.Resampling.NEAREST)
            preview.alpha_composite(up, (rx, ry + label_h))

    out_path = OUT_ART_DIR / "animal_bots_living_preview.png"
    preview.save(out_path, optimize=True)
    return out_path


def write_snowman_preview(
    bot_frames: list[tuple[str, list[Canvas]]],
    palette: dict[str, Rgba],
) -> Path:
    OUT_ART_DIR.mkdir(parents=True, exist_ok=True)
    scale = 4
    pad = 10
    label_h = 18
    cell = FRAME_W * scale
    w = pad + 4 * (cell + pad)
    h = pad + len(bot_frames) * (label_h + cell + pad)
    preview = Image.new("RGBA", (w, h), (18, 24, 40, 255))
    draw = ImageDraw.Draw(preview)

    for row_idx, (bot_id, frames) in enumerate(bot_frames):
        ry = pad + row_idx * (label_h + cell + pad)
        draw.text(
            (pad, ry + 2),
            f"{bot_id.upper()} - BUILD SNOWMAN (frames 36..39)",
            fill=(192, 232, 255, 255),
        )
        for fi in range(4):
            rx = pad + fi * (cell + pad)
            draw.rectangle(
                [rx, ry + label_h, rx + cell - 1, ry + label_h + cell - 1],
                fill=(30, 40, 62, 255),
                outline=(116, 178, 224, 255),
            )
            gy = ry + label_h + ANCHOR_Y * scale
            draw.line([(rx + 1, gy), (rx + cell - 2, gy)], fill=(214, 238, 255, 160))
            fr = frames[36 + fi]
            fim = Image.new("RGBA", (FRAME_W, FRAME_H), (0, 0, 0, 0))
            px = fim.load()
            for y in range(FRAME_H):
                for x in range(FRAME_W):
                    key = fr[y][x]
                    if key is not None:
                        px[x, y] = palette[key]
            up = fim.resize((cell, cell), Image.Resampling.NEAREST)
            preview.alpha_composite(up, (rx, ry + label_h))

    out_path = OUT_ART_DIR / "animal_bots_snowman_preview.png"
    preview.save(out_path, optimize=True)
    return out_path


def main() -> None:
    palette = load_palette()
    specs = [
        ("bat_bot", draw_bat_frame, 6, 9, 10, 11, 7, 3, 6, 10.0, 5.0, 7.5, 12, 12.0),
        ("cat_bot", draw_cat_frame, 5, 8, 9, 11, 6, 3, 6, 7.0, 6.0, 7.5, 12, 11.0),
        ("dog_bot", draw_dog_frame, 6, 9, 9, 11, 7, 3, 6, 9.0, 8.0, 7.5, 12, 11.0),
        ("dragon_bot", draw_dragon_frame, 5, 8, 9, 10, 7, 3, 6, 9.0, 6.0, 7.0, 4, 12.5),
    ]
    collected: list[tuple[str, list[Canvas]]] = []
    for (
        bot_id,
        fn,
        idle_f,
        walk_f,
        jump_f,
        fly_f,
        spec_f,
        sleep_f,
        eat_f,
        mis_f,
        aff_f,
        snow_f,
        run_start,
        run_fps,
    ) in specs:
        sheet, icon, n_colors, frames = export_animal_bot(
            bot_id,
            fn,
            palette,
            idle_f,
            walk_f,
            jump_f,
            fly_f,
            spec_f,
            sleep_f,
            eat_f,
            mis_f,
            aff_f,
            snow_f,
            run_start,
            run_fps,
        )
        collected.append((bot_id, frames))
        print(
            f"OK {bot_id}: sheet={sheet.relative_to(ROOT)} ({SHEET_W}x{SHEET_H}, {ACTIVE_FRAMES} frames) "
            f"icon={icon.relative_to(ROOT)} colors={n_colors}"
        )
    preview_path = write_eat_preview(collected, palette)
    living_path = write_living_preview(collected, palette)
    snowman_path = write_snowman_preview(collected, palette)
    print(f"OK eat preview: {preview_path.relative_to(ROOT)}")
    print(f"OK living preview: {living_path.relative_to(ROOT)}")
    print(f"OK snowman preview: {snowman_path.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
