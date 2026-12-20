#!/usr/bin/env python3
"""Production pixel-art generator for the Earth Sanctuary Bait Shop (`bait_shop`, 112x80)
and Fisherman NPC (`fisherman_npc`, 48x52).

Exports directly into `app/src/main/assets/`:
1. `props/bait_shop/`:
   - `sheet.png` (448x160, 4x2 frames of 112x80):
     * Row 0 (`open`, frames 0..3): Back wall, shelves, striped coastal awning, rooftop BAIT sign,
       left water barrel with wagging fish tail, leaning rods, swaying fish plaque, right coiled rope
       and flickering hanging brass lantern.
     * Row 1 (`closed`, frames 4..7): Heavy timber wooden shutters rolled down across window,
       wooden `CLOSED` plaque hung over the shutter, lantern extinguished, quiet cozy night stall
       for closing hours `00:00 - 03:00`!
   - `front_sheet.png` (448x80, 4x1 frames of 112x80):
     * Front wooden counter + bait wares (worm box, glowing magic bait jar, red/white bobber tray)
       rendered in front of Fisherman NPC's waist when open for genuine 2.5D depth occlusion!
   - `bait_shop.json` (schemaVersion 1, anchor 56,76, clips: `open`, `closed`).
2. `characters/fisherman_npc/`:
   - `sheet.png` (192x156, 4x3 frames of 48x52): `idle` [0..3], `greet` [4..7], `offer_bait` [8..11]
   - `icon.png` (48x48 headshot/bust portrait for Bait Shop modal header)
   - `fisherman_npc.json` (schemaVersion 1, anchor 24,50).
3. Review showcase board (`art/out/bait_shop_open_closed_showcase.png`) comparing Open vs Closed.
"""

from __future__ import annotations

import json
import math
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
PALETTE_PATH = ROOT / "art" / "palette.json"
ASSETS_DIR = ROOT / "app" / "src" / "main" / "assets"
SHOP_DIR = ASSETS_DIR / "props" / "bait_shop"
FISH_NPC_DIR = ASSETS_DIR / "characters" / "fisherman_npc"
PREVIEW_DIR = ROOT / "art" / "out"

Rgba = tuple[int, int, int, int]
Canvas = list[list[str | None]]

SHOP_W = 112
SHOP_H = 80
FISH_W = 48
FISH_H = 52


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
    pal = {key: hex_to_rgba(val) for key, val in raw.items()}
    pal["W"] = hex_to_rgba("#1A1220")  # deep interior shadow wall
    pal["P"] = hex_to_rgba("#F2889B")  # rosy bait worm highlight
    return pal


def create_canvas(w: int, h: int) -> Canvas:
    return [[None for _ in range(w)] for _ in range(h)]


def set_px(canvas: Canvas, x: int, y: int, key: str | None) -> None:
    if key is None:
        return
    h = len(canvas)
    w = len(canvas[0])
    if 1 <= x < w - 1 and 1 <= y < h - 1:
        canvas[y][x] = key


def fill_rect(canvas: Canvas, x0: int, y0: int, x1: int, y1: int, key: str) -> None:
    for y in range(min(y0, y1), max(y0, y1) + 1):
        for x in range(min(x0, x1), max(x0, x1) + 1):
            set_px(canvas, x, y, key)


def fill_ellipse(canvas: Canvas, cx: float, cy: float, rx: float, ry: float, key: str) -> None:
    if rx <= 0 or ry <= 0:
        return
    for y in range(int(math.floor(cy - ry)), int(math.ceil(cy + ry)) + 1):
        ny = (y - cy) / ry
        for x in range(int(math.floor(cx - rx)), int(math.ceil(cx + rx)) + 1):
            nx = (x - cx) / rx
            if nx * nx + ny * ny <= 1.0:
                set_px(canvas, x, y, key)


def draw_line(canvas: Canvas, x0: int, y0: int, x1: int, y1: int, key: str) -> None:
    dx = abs(x1 - x0)
    sx = 1 if x0 < x1 else -1
    dy = -abs(y1 - y0)
    sy = 1 if y0 < y1 else -1
    err = dx + dy
    cx, cy = x0, y0
    while True:
        set_px(canvas, cx, cy, key)
        if cx == x1 and cy == y1:
            break
        e2 = 2 * err
        if e2 >= dy:
            err += dy
            cx += sx
        if e2 <= dx:
            err += dx
            cy += sy


def put_grid(canvas: Canvas, rows: list[str], ox: int, oy: int) -> None:
    for dy, line in enumerate(rows):
        for dx, ch in enumerate(line):
            if ch in (".", " "):
                continue
            set_px(canvas, ox + dx, oy + dy, ch)


def apply_outline(canvas: Canvas, outline_key: str = "k") -> None:
    h = len(canvas)
    w = len(canvas[0])
    marks: list[tuple[int, int]] = []
    for y in range(h):
        for x in range(w):
            if canvas[y][x] is not None:
                continue
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < w and 0 <= ny < h and canvas[ny][nx] is not None:
                    marks.append((x, y))
                    break
    for x, y in marks:
        canvas[y][x] = outline_key


def canvas_to_image(canvas: Canvas, palette: dict[str, Rgba]) -> Image.Image:
    h = len(canvas)
    w = len(canvas[0])
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = img.load()
    for y in range(h):
        for x in range(w):
            key = canvas[y][x]
            if key is not None:
                px[x, y] = palette[key]
    return img


# ---------------------------------------------------------------------------
# 1. FISHERMAN NPC (48x52, 12 frames: idle / greet / offer_bait)
# ---------------------------------------------------------------------------

def draw_fisherman_frame(clip: str, fidx: int) -> Canvas:
    c = create_canvas(FISH_W, FISH_H)
    cx = 24
    bob = 0
    if clip == "idle":
        bob = 1 if fidx in (1, 2) else 0
    elif clip == "greet":
        bob = -1 if fidx in (1, 2) else 0
    elif clip == "offer_bait":
        bob = -1 if fidx == 1 else (1 if fidx == 3 else 0)

    blink = (clip == "idle" and fidx == 2)
    head_y = 14 + bob
    torso_y = 27 + bob
    foot_y = 48

    # Boots & Trousers
    fill_rect(c, cx - 6, torso_y + 11, cx - 2, foot_y - 4, "n")
    fill_rect(c, cx - 5, torso_y + 11, cx - 3, foot_y - 5, "u")
    fill_rect(c, cx + 2, torso_y + 11, cx + 6, foot_y - 4, "n")
    fill_rect(c, cx + 3, torso_y + 11, cx + 5, foot_y - 5, "u")
    fill_rect(c, cx - 7, foot_y - 4, cx - 2, foot_y, "h")
    fill_rect(c, cx - 6, foot_y - 4, cx - 3, foot_y - 2, "d")
    set_px(c, cx - 6, foot_y - 3, "D")
    fill_rect(c, cx + 2, foot_y - 4, cx + 7, foot_y, "h")
    fill_rect(c, cx + 3, foot_y - 4, cx + 6, foot_y - 2, "d")
    set_px(c, cx + 3, foot_y - 3, "D")

    # Striped Sailor Shirt + Weathered Teal Angler Vest
    fill_rect(c, cx - 7, torso_y, cx + 7, torso_y + 11, "i")
    for sy in (torso_y + 2, torso_y + 5, torso_y + 8):
        fill_rect(c, cx - 6, sy, cx + 6, sy, "z")
        fill_rect(c, cx - 4, sy, cx + 2, sy, "Z")
    fill_rect(c, cx - 8, torso_y, cx - 3, torso_y + 11, "T")
    fill_rect(c, cx - 8, torso_y, cx - 5, torso_y + 5, "c")
    fill_rect(c, cx - 8, torso_y + 8, cx - 3, torso_y + 11, "t")
    fill_rect(c, cx + 3, torso_y, cx + 8, torso_y + 11, "T")
    fill_rect(c, cx + 3, torso_y, cx + 5, torso_y + 4, "c")
    fill_rect(c, cx + 3, torso_y + 8, cx + 8, torso_y + 11, "t")
    fill_rect(c, cx - 4, torso_y, cx - 3, torso_y + 2, "k")
    fill_rect(c, cx + 3, torso_y, cx + 4, torso_y + 2, "k")
    fill_rect(c, cx - 7, torso_y + 6, cx - 4, torso_y + 9, "d")
    set_px(c, cx - 6, torso_y + 6, "y")
    fill_rect(c, cx + 4, torso_y + 6, cx + 7, torso_y + 9, "d")
    set_px(c, cx + 5, torso_y + 6, "y")
    fill_rect(c, cx - 7, torso_y + 10, cx + 7, torso_y + 11, "h")
    fill_rect(c, cx - 2, torso_y + 10, cx + 2, torso_y + 11, "y")
    set_px(c, cx - 1, torso_y + 10, "Y")

    # Left Arm
    if clip == "offer_bait":
        fill_rect(c, cx - 10, torso_y + 2, cx - 7, torso_y + 7, "T")
        fill_rect(c, cx - 10, torso_y + 2, cx - 8, torso_y + 4, "c")
        fill_rect(c, cx - 9, torso_y + 6, cx - 6, torso_y + 8, "S")
    else:
        arm_dy = 1 if (clip == "idle" and fidx in (1, 2)) else 0
        fill_rect(c, cx - 11, torso_y + 1 + arm_dy, cx - 8, torso_y + 6 + arm_dy, "T")
        fill_rect(c, cx - 11, torso_y + 1 + arm_dy, cx - 9, torso_y + 3 + arm_dy, "c")
        fill_rect(c, cx - 11, torso_y + 6 + arm_dy, cx - 8, torso_y + 9 + arm_dy, "S")
        set_px(c, cx - 10, torso_y + 6 + arm_dy, "H")
        if clip == "idle":
            rod_sway = 1 if fidx in (1, 2) else 0
            draw_line(c, cx - 11, torso_y + 8 + arm_dy, cx - 17 + rod_sway, torso_y - 12, "D")
            draw_line(c, cx - 12, torso_y + 8 + arm_dy, cx - 18 + rod_sway, torso_y - 12, "p")
            draw_line(c, cx - 17 + rod_sway, torso_y - 12, cx - 17 + rod_sway, torso_y - 4, "l")
            set_px(c, cx - 17 + rod_sway, torso_y - 3, "e")
            set_px(c, cx - 17 + rod_sway, torso_y - 2, "w")

    # Right Arm
    if clip == "greet":
        wave_dx = [-1, 1, 2, 0][fidx]
        wave_dy = [0, -2, -1, 1][fidx]
        fill_rect(c, cx + 8, torso_y + 1, cx + 11, torso_y + 5, "T")
        fill_rect(c, cx + 8, torso_y + 1, cx + 10, torso_y + 2, "c")
        draw_line(c, cx + 10, torso_y + 2, cx + 13 + wave_dx, torso_y - 5 + wave_dy, "S")
        draw_line(c, cx + 11, torso_y + 2, cx + 14 + wave_dx, torso_y - 5 + wave_dy, "H")
        fill_rect(c, cx + 12 + wave_dx, torso_y - 8 + wave_dy, cx + 15 + wave_dx, torso_y - 5 + wave_dy, "H")
        set_px(c, cx + 15 + wave_dx, torso_y - 5 + wave_dy, "S")
    elif clip == "offer_bait":
        jar_dy = [0, -1, -1, 0][fidx]
        fill_rect(c, cx + 7, torso_y + 1, cx + 11, torso_y + 5, "T")
        fill_rect(c, cx + 9, torso_y + 4, cx + 13, torso_y + 7, "S")
        jx, jy = cx + 12, torso_y - 4 + jar_dy
        fill_rect(c, jx - 2, jy, jx + 3, jy + 1, "D")
        set_px(c, jx - 1, jy, "p")
        fill_rect(c, jx - 3, jy + 2, jx + 4, jy + 8, "X")
        fill_rect(c, jx - 2, jy + 3, jx + 3, jy + 7, "T")
        glow_col = "G" if fidx in (0, 2) else "Y"
        fill_rect(c, jx - 1, jy + 4, jx + 2, jy + 6, glow_col)
        set_px(c, jx, jy + 4, "w")
        if fidx in (1, 2):
            set_px(c, jx + 1, jy - 2, "Y")
            set_px(c, jx - 3, jy - 1, "G")
    else:
        arm_dy = 1 if fidx in (2, 3) else 0
        fill_rect(c, cx + 8, torso_y + 1 + arm_dy, cx + 11, torso_y + 6 + arm_dy, "T")
        fill_rect(c, cx + 8, torso_y + 6 + arm_dy, cx + 11, torso_y + 9 + arm_dy, "S")
        set_px(c, cx + 9, torso_y + 6 + arm_dy, "H")

    # Head & Fluffy Beard
    fill_ellipse(c, cx, head_y + 5, 8.2, 6.8, "S")
    fill_ellipse(c, cx - 1.5, head_y + 3.5, 6.0, 4.8, "H")
    fill_rect(c, cx - 6, head_y + 6, cx - 5, head_y + 7, "s")
    fill_rect(c, cx + 5, head_y + 6, cx + 6, head_y + 7, "s")
    fill_rect(c, cx - 9, head_y + 4, cx - 8, head_y + 6, "S")
    fill_rect(c, cx + 8, head_y + 4, cx + 9, head_y + 6, "S")

    beard_dy = 1 if (clip == "greet" and fidx in (1, 2)) else 0
    fill_ellipse(c, cx, head_y + 11 + beard_dy, 7.6, 4.2, "l")
    fill_ellipse(c, cx - 1, head_y + 10 + beard_dy, 6.4, 3.2, "w")
    fill_rect(c, cx - 5, head_y + 13 + beard_dy, cx + 5, head_y + 14 + beard_dy, "l")
    fill_rect(c, cx - 3, head_y + 14 + beard_dy, cx + 3, head_y + 15 + beard_dy, "w")
    fill_rect(c, cx - 5, head_y + 8, cx + 5, head_y + 9, "w")
    set_px(c, cx - 6, head_y + 9, "l")
    set_px(c, cx + 6, head_y + 9, "l")
    if clip in ("greet", "offer_bait"):
        fill_rect(c, cx - 2, head_y + 10, cx + 2, head_y + 10, "s")
        fill_rect(c, cx - 1, head_y + 10, cx + 1, head_y + 10, "w")
        set_px(c, cx, head_y + 11, "R")
    else:
        fill_rect(c, cx - 1, head_y + 10, cx + 1, head_y + 10, "s")

    fill_rect(c, cx - 1, head_y + 6, cx + 1, head_y + 7, "S")
    set_px(c, cx, head_y + 6, "H")
    set_px(c, cx + 1, head_y + 7, "s")

    if blink:
        fill_rect(c, cx - 5, head_y + 5, cx - 3, head_y + 5, "k")
        fill_rect(c, cx + 3, head_y + 5, cx + 5, head_y + 5, "k")
    else:
        fill_rect(c, cx - 5, head_y + 4, cx - 3, head_y + 6, "k")
        set_px(c, cx - 5, head_y + 4, "w")
        fill_rect(c, cx + 3, head_y + 4, cx + 5, head_y + 6, "k")
        set_px(c, cx + 3, head_y + 4, "w")
    fill_rect(c, cx - 6, head_y + 2, cx - 3, head_y + 3, "w")
    fill_rect(c, cx + 3, head_y + 2, cx + 6, head_y + 3, "w")

    # Wide-Brim Straw Fisherman Hat + Teal Band + Red-White Lure
    hat_tilt = -1 if (clip == "greet" and fidx in (1, 2)) else 0
    hy = head_y + hat_tilt
    fill_rect(c, cx - 12, hy + 1, cx + 12, hy + 2, "d")
    fill_rect(c, cx - 13, hy + 2, cx + 13, hy + 2, "h")
    fill_rect(c, cx - 11, hy, cx + 11, hy + 1, "p")
    fill_rect(c, cx - 10, hy, cx + 6, hy, "i")
    fill_rect(c, cx - 8, hy - 6, cx + 8, hy - 1, "D")
    fill_rect(c, cx - 7, hy - 7, cx + 7, hy - 2, "p")
    fill_rect(c, cx - 6, hy - 8, cx + 5, hy - 4, "y")
    fill_rect(c, cx - 5, hy - 8, cx + 1, hy - 6, "Y")
    for sx in range(cx - 5, cx + 6, 3):
        set_px(c, sx, hy - 5, "D")
    fill_rect(c, cx - 8, hy - 2, cx + 8, hy - 1, "t")
    fill_rect(c, cx - 7, hy - 2, cx + 4, hy - 2, "T")
    set_px(c, cx - 5, hy - 2, "c")
    fill_rect(c, cx + 5, hy - 4, cx + 7, hy - 3, "e")
    set_px(c, cx + 5, hy - 4, "o")
    fill_rect(c, cx + 5, hy - 2, cx + 7, hy - 2, "w")
    set_px(c, cx + 8, hy - 1, "l")

    apply_outline(c, "k")
    return c


# ---------------------------------------------------------------------------
# 2. BAIT SHOP STALL (112x80): OPEN (back+front) and CLOSED (shutters down!)
# ---------------------------------------------------------------------------

PIXEL_FONT_3X5: dict[str, list[str]] = {
    "B": ["110", "101", "110", "101", "110"],
    "A": ["010", "101", "111", "101", "101"],
    "I": ["111", "010", "010", "010", "111"],
    "T": ["111", "010", "010", "010", "010"],
    "C": ["011", "100", "100", "100", "011"],
    "L": ["100", "100", "100", "100", "111"],
    "O": ["010", "101", "101", "101", "010"],
    "S": ["011", "100", "010", "001", "110"],
    "E": ["111", "100", "110", "100", "111"],
    "D": ["110", "101", "101", "101", "110"],
    "U": ["101", "101", "101", "101", "111"],
    "P": ["110", "101", "110", "100", "100"],
    "M": ["10001", "11011", "10101", "10001", "10001"],
    "R": ["110", "101", "110", "101", "101"],
}


def draw_word_3x5(canvas: Canvas, word: str, x0: int, y0: int, top_key: str, bot_key: str, pitch: int = 4) -> None:
    cx = x0
    for ch in word:
        glyph = PIXEL_FONT_3X5[ch]
        gw = len(glyph[0])
        for gy, row in enumerate(glyph):
            for gx, bit in enumerate(row):
                if bit == "1":
                    set_px(canvas, cx + gx, y0 + gy, top_key if gy <= 1 else bot_key)
        cx += max(pitch, gw + 1)


def draw_bait_shop_base(c: Canvas, fidx: int, is_open: bool) -> None:
    stall_l = 23
    stall_r = 87
    roof_top = 14
    roof_bot = 30
    counter_top = 56
    ground_y = 75

    lantern_bright = is_open and (fidx in (0, 2))
    sign_sway = [0, 1, 0, -1][fidx] if is_open else 0
    fish_wag = [0, 1, 0, -1][fidx] if is_open else 0
    glow_pulse = is_open and (fidx in (1, 2))

    # 1. Back wall or Closed Timber Shutters!
    if is_open:
        fill_rect(c, stall_l + 2, roof_bot - 1, stall_r - 2, ground_y - 1, "W")
        for py in range(roof_bot + 3, counter_top, 5):
            fill_rect(c, stall_l + 3, py, stall_r - 3, py, "b")
        fill_rect(c, stall_l + 4, roof_bot, stall_l + 5, counter_top, "h")
        fill_rect(c, stall_r - 5, roof_bot, stall_r - 4, counter_top, "h")

        # Back wall shelves (left & right)
        fill_rect(c, 27, 41, 41, 42, "d")
        fill_rect(c, 27, 41, 41, 41, "D")
        fill_rect(c, 29, 36, 31, 40, "X")
        fill_rect(c, 29, 38, 31, 40, "e")
        set_px(c, 30, 35, "p")
        fill_rect(c, 33, 37, 35, 40, "G" if glow_pulse else "c")
        set_px(c, 34, 36, "p")
        fill_rect(c, 37, 36, 39, 40, "Z")
        set_px(c, 38, 35, "p")

        fill_rect(c, 69, 41, 83, 42, "d")
        fill_rect(c, 69, 41, 83, 41, "D")
        fill_rect(c, 70, 37, 74, 40, "R")
        fill_rect(c, 70, 37, 74, 38, "e")
        set_px(c, 72, 38, "y")
        fill_rect(c, 76, 36, 78, 40, "y")
        set_px(c, 77, 37, "Y")
        fill_rect(c, 80, 37, 82, 40, "i")
        set_px(c, 81, 38, "D")
    else:
        # CLOSED: Heavy rolled-down timber shutter panels across window + iron lock bar!
        fill_rect(c, stall_l + 2, roof_bot - 1, stall_r - 2, counter_top, "d")
        for sy in range(roof_bot + 1, counter_top, 4):
            fill_rect(c, stall_l + 3, sy, stall_r - 3, sy, "h")
            fill_rect(c, stall_l + 3, sy + 1, stall_r - 3, sy + 1, "D")
        # Vertical shutter frame battens
        fill_rect(c, 54, roof_bot + 1, 56, counter_top - 1, "h")
        # Iron padlock latch at bottom center of shutter
        fill_rect(c, 53, counter_top - 4, 57, counter_top - 1, "g")
        set_px(c, 55, counter_top - 3, "l")
        # Crisp wooden hanging "TUTUP" / "CLOSED" plaque right in center of closed shutter!
        pl_l, pl_r, pl_t, pl_b = 39, 71, 38, 49
        set_px(c, 45, 36, "g")
        set_px(c, 45, 37, "g")
        set_px(c, 65, 36, "g")
        set_px(c, 65, 37, "g")
        fill_rect(c, pl_l, pl_t, pl_r, pl_b, "k")
        fill_rect(c, pl_l + 1, pl_t + 1, pl_r - 1, pl_b - 1, "r")
        fill_rect(c, pl_l + 1, pl_t + 1, pl_r - 1, pl_t + 1, "R")
        draw_word_3x5(c, "CLOSED", pl_l + 4, pl_t + 3, "Y", "i", pitch=4)

        # Also include the bare counter front directly in the closed sprite (no bait wares left outside at night!)
        fill_rect(c, stall_l - 1, counter_top, stall_r + 1, counter_top + 3, "d")
        fill_rect(c, stall_l - 1, counter_top, stall_r + 1, counter_top + 1, "D")
        fill_rect(c, stall_l, counter_top + 3, stall_r, counter_top + 3, "h")
        fill_rect(c, stall_l + 2, counter_top + 4, stall_r - 2, ground_y, "h")
        for bx in range(stall_l + 7, stall_r - 3, 6):
            fill_rect(c, bx, counter_top + 5, bx, ground_y - 1, "b")
            fill_rect(c, bx + 1, counter_top + 6, bx + 1, ground_y - 2, "d")
        fill_rect(c, stall_l + 1, ground_y - 2, stall_r - 1, ground_y, "b")

    # 2. Main Cedar Timber Corner Posts
    for px0 in (stall_l, stall_r - 4):
        fill_rect(c, px0, roof_bot - 1, px0 + 4, ground_y, "d")
        fill_rect(c, px0, roof_bot - 1, px0 + 1, ground_y - 1, "D")
        set_px(c, px0, roof_bot + 1, "p")
        fill_rect(c, px0 + 3, roof_bot - 1, px0 + 4, ground_y, "h")
        fill_rect(c, px0 - 1, ground_y - 2, px0 + 5, ground_y, "h")
        fill_rect(c, px0 - 1, ground_y - 2, px0 + 3, ground_y - 2, "D")

    fill_rect(c, stall_l - 3, roof_bot - 1, stall_r + 3, roof_bot + 1, "d")
    fill_rect(c, stall_l - 3, roof_bot - 1, stall_r + 3, roof_bot - 1, "D")
    fill_rect(c, stall_l - 2, roof_bot + 1, stall_r + 2, roof_bot + 1, "h")

    # 3. Left Side Props: Leaning Rods + Water Barrel
    draw_line(c, 19, 73, 24, 34, "D")
    draw_line(c, 18, 73, 23, 34, "p")
    set_px(c, 23, 33, "y")
    draw_line(c, 15, 73, 21, 38, "d")
    draw_line(c, 14, 73, 20, 38, "D")

    fill_rect(c, 8, 59, 19, 75, "d")
    fill_rect(c, 8, 59, 13, 74, "D")
    fill_rect(c, 9, 60, 11, 72, "p")
    fill_rect(c, 16, 59, 19, 75, "h")
    fill_rect(c, 7, 63, 20, 64, "g")
    fill_rect(c, 8, 63, 14, 63, "l")
    fill_rect(c, 7, 71, 20, 72, "g")
    fill_rect(c, 8, 71, 14, 71, "l")
    if is_open:
        fill_ellipse(c, 13.5, 59.5, 5.5, 2.0, "z")
        fill_ellipse(c, 12.5, 59.2, 4.0, 1.3, "Z")
        set_px(c, 11 + (fidx % 2), 59, "X")
        tx = 14 + fish_wag
        fill_rect(c, tx - 1, 55, tx + 1, 58, "l")
        set_px(c, tx - 2, 54, "w")
        set_px(c, tx + 2, 54, "l")
        set_px(c, tx - 1, 55, "w")
        set_px(c, tx, 56, "X")
    else:
        # Wooden lid covering the barrel while closed at night
        fill_ellipse(c, 13.5, 59.0, 6.0, 2.1, "d")
        fill_ellipse(c, 12.5, 58.6, 4.5, 1.3, "D")

    # 4. Right Side Props: Crate + Coiled Rope + Hanging Lantern
    fill_rect(c, 89, 63, 102, 75, "d")
    fill_rect(c, 89, 63, 97, 67, "D")
    fill_rect(c, 89, 63, 102, 64, "p")
    fill_rect(c, 99, 64, 102, 75, "h")
    fill_rect(c, 90, 68, 101, 68, "h")
    draw_line(c, 91, 65, 100, 73, "h")

    fill_rect(c, 88, 48, 91, 49, "D")
    fill_ellipse(c, 91.5, 53.5, 3.6, 4.2, "p")
    fill_ellipse(c, 91.5, 53.5, 2.5, 3.1, "i")
    fill_ellipse(c, 91.5, 53.5, 1.3, 1.8, "h")
    fill_rect(c, 93, 57, 94, 60, "p")
    set_px(c, 93, 61, "e")
    set_px(c, 94, 61, "w")

    fill_rect(c, 88, 32, 99, 33, "d")
    fill_rect(c, 88, 32, 99, 32, "D")
    draw_line(c, 88, 37, 93, 33, "h")
    lx = 97 + (1 if (is_open and fidx == 1) else (-1 if (is_open and fidx == 3) else 0))
    fill_rect(c, lx, 34, lx, 36, "g")
    fill_rect(c, lx - 2, 37, lx + 2, 38, "h")
    fill_rect(c, lx - 1, 37, lx + 1, 37, "y" if is_open else "g")
    if is_open:
        fill_rect(c, lx - 2, 39, lx + 2, 44, "o")
        fill_rect(c, lx - 1, 40, lx + 1, 43, "Y" if lantern_bright else "y")
        if lantern_bright:
            set_px(c, lx, 41, "w")
            set_px(c, lx + 3, 41, "Y")
    else:
        # Unlit dark glass lantern while closed
        fill_rect(c, lx - 2, 39, lx + 2, 44, "u")
        fill_rect(c, lx - 1, 40, lx + 1, 43, "n")
        set_px(c, lx - 1, 40, "g")
    fill_rect(c, lx - 2, 45, lx + 2, 46, "h")

    # Left eave dangling fish plaque
    fill_rect(c, 12, 32, 22, 33, "d")
    fill_rect(c, 12, 32, 22, 32, "D")
    sx = 15 + sign_sway
    set_px(c, sx, 34, "g")
    set_px(c, sx, 35, "g")
    fill_rect(c, sx - 4, 36, sx + 4, 42, "d")
    fill_rect(c, sx - 3, 37, sx + 3, 41, "D")
    fill_rect(c, sx - 2, 38, sx + 1, 40, "X" if is_open else "g")
    set_px(c, sx - 1, 38, "q" if is_open else "l")
    set_px(c, sx + 2, 38, "Z" if is_open else "u")
    set_px(c, sx + 2, 40, "Z" if is_open else "u")
    set_px(c, sx - 2, 39, "k")

    # 5. Striped Coastal Canvas Awning Roof
    for y in range(roof_top, roof_bot - 1):
        t = (y - roof_top) / max(1, (roof_bot - 2 - roof_top))
        x_l = int(round(stall_l - 1 - t * 6))
        x_r = int(round(stall_r + 1 + t * 6))
        for x in range(x_l, x_r + 1):
            stripe_idx = int((x - x_l) * 9 / max(1, (x_r - x_l + 1)))
            is_teal = (stripe_idx % 2 == 0)
            if y <= roof_top + 3:
                col = "c" if is_teal else "w"
            elif y <= roof_top + 10:
                col = "T" if is_teal else "I"
            else:
                col = "t" if is_teal else "i"
            set_px(c, x, y, col)

    val_l = stall_l - 7
    val_r = stall_r + 7
    for x in range(val_l, val_r + 1):
        stripe_idx = int((x - val_l) * 9 / max(1, (val_r - val_l + 1)))
        is_teal = (stripe_idx % 2 == 0)
        phase = (x - val_l) % 8
        dip = 2 if phase in (2, 3, 4, 5) else (1 if phase in (1, 6) else 0)
        base_col = "T" if is_teal else "I"
        edge_col = "t" if is_teal else "i"
        for dy in range(0, dip + 1):
            set_px(c, x, roof_bot - 1 + dy, edge_col if dy == dip else base_col)

    fill_rect(c, stall_l - 2, roof_top - 1, stall_r + 2, roof_top + 1, "d")
    fill_rect(c, stall_l - 2, roof_top - 1, stall_r + 2, roof_top, "D")
    fill_rect(c, stall_l - 1, roof_top - 1, stall_r - 10, roof_top - 1, "p")

    # 6. Rooftop MIMIR Signboard
    sign_l, sign_r, sign_t, sign_b = 33, 77, 3, 15
    fill_rect(c, sign_l + 4, sign_b, sign_l + 5, roof_top + 1, "h")
    fill_rect(c, sign_r - 5, sign_b, sign_r - 4, roof_top + 1, "h")
    fill_rect(c, sign_l, sign_t, sign_r, sign_b, "D")
    fill_rect(c, sign_l + 1, sign_t, sign_r - 1, sign_t, "p")
    fill_rect(c, sign_l, sign_b, sign_r, sign_b, "h")
    fill_rect(c, sign_l + 2, sign_t + 2, sign_r - 2, sign_b - 2, "h")
    for nx, ny in ((sign_l + 1, sign_t + 1), (sign_r - 1, sign_t + 1),
                   (sign_l + 1, sign_b - 1), (sign_r - 1, sign_b - 1)):
        set_px(c, nx, ny, "y")

    fish_icon = [
        "..XXqX..Z.",
        ".XqqXXZZZ.",
        "XqkXXXXZ..",
        ".XXXXXZZZ.",
        "..XXX...Z.",
    ]
    put_grid(c, fish_icon, sign_l + 4, sign_t + 4)
    draw_word_3x5(c, "MIMIR", sign_l + 16, sign_t + 4, "Y", "y", pitch=4)

    # Grounded grass tufts hugging barrel, counter posts, and crate so stall sits firmly on Earth grass!
    for gx, gy in ((6, 75), (21, 75), (88, 75), (103, 75)):
        fill_rect(c, gx, gy - 1, gx + 2, gy + 1, "f")
        fill_rect(c, gx, gy - 1, gx + 1, gy, "F")
        set_px(c, gx + 1, gy - 2, "j")

    apply_outline(c, "k")


def draw_bait_shop_front(fidx: int) -> Canvas:
    front = create_canvas(SHOP_W, SHOP_H)
    stall_l = 23
    stall_r = 87
    counter_top = 56
    ground_y = 75
    glow_pulse = fidx in (1, 2)

    fill_rect(front, stall_l - 1, counter_top, stall_r + 1, counter_top + 3, "D")
    fill_rect(front, stall_l - 1, counter_top, stall_r + 1, counter_top + 1, "p")
    fill_rect(front, stall_l, counter_top, stall_r - 12, counter_top, "i")
    fill_rect(front, stall_l, counter_top + 3, stall_r, counter_top + 3, "h")

    fill_rect(front, stall_l + 2, counter_top + 4, stall_r - 2, ground_y, "d")
    fill_rect(front, stall_l + 2, counter_top + 4, stall_r - 2, counter_top + 5, "h")
    for bx in range(stall_l + 7, stall_r - 3, 6):
        fill_rect(front, bx, counter_top + 5, bx, ground_y - 1, "h")
        fill_rect(front, bx + 1, counter_top + 6, bx + 1, ground_y - 2, "D")
    fill_rect(front, stall_l + 1, ground_y - 2, stall_r - 1, ground_y, "h")
    fill_rect(front, stall_l + 2, ground_y - 2, stall_r - 2, ground_y - 2, "D")

    fill_rect(front, 47, counter_top + 8, 63, counter_top + 15, "k")
    fill_rect(front, 48, counter_top + 9, 62, counter_top + 14, "n")
    fill_rect(front, 50, counter_top + 11, 53, counter_top + 12, "X")
    set_px(front, 54, counter_top + 11, "Z")
    set_px(front, 54, counter_top + 12, "Z")
    set_px(front, 57, counter_top + 11, "y")
    set_px(front, 59, counter_top + 11, "Y")
    set_px(front, 60, counter_top + 12, "y")

    # Worm box
    fill_rect(front, 29, 52, 39, 56, "d")
    fill_rect(front, 30, 53, 38, 55, "D")
    fill_rect(front, 30, 51, 38, 52, "h")
    w_shift = 1 if fidx in (1, 2) else 0
    set_px(front, 31, 51, "P")
    set_px(front, 32, 50, "P")
    set_px(front, 33, 51, "e")
    set_px(front, 35 + w_shift, 50, "P")
    set_px(front, 36 + w_shift, 51, "P")

    # Glowing magic bait jar
    fill_rect(front, 68, 49, 71, 50, "D")
    fill_rect(front, 67, 51, 72, 56, "X")
    fill_rect(front, 68, 52, 71, 55, "G" if glow_pulse else "c")
    set_px(front, 69, 52, "w" if glow_pulse else "Y")
    if glow_pulse:
        set_px(front, 70, 48, "Y")

    # Bobber tray
    fill_rect(front, 75, 54, 83, 56, "h")
    fill_rect(front, 76, 54, 82, 55, "d")
    set_px(front, 77, 53, "e")
    set_px(front, 77, 54, "w")
    set_px(front, 80, 53, "e")
    set_px(front, 80, 54, "w")

    # Matching grounded grass tufts at both corners of front counter!
    for gx in (22, 85):
        fill_rect(front, gx, ground_y - 1, gx + 3, ground_y + 1, "f")
        fill_rect(front, gx + 1, ground_y - 1, gx + 2, ground_y, "F")
        set_px(front, gx + 1, ground_y - 2, "j")

    apply_outline(front, "k")
    return front


def main() -> None:
    pal = load_palette()
    SHOP_DIR.mkdir(parents=True, exist_ok=True)
    FISH_NPC_DIR.mkdir(parents=True, exist_ok=True)
    PREVIEW_DIR.mkdir(parents=True, exist_ok=True)

    # 1. Build Fisherman NPC production sheet + icon + json
    fish_sheet = Image.new("RGBA", (FISH_W * 4, FISH_H * 3), (0, 0, 0, 0))
    fish_frames: list[Image.Image] = []
    for row, clip in enumerate(("idle", "greet", "offer_bait")):
        for col in range(4):
            img = canvas_to_image(draw_fisherman_frame(clip, col), pal)
            fish_frames.append(img)
            fish_sheet.alpha_composite(img, (col * FISH_W, row * FISH_H))
    fish_sheet.save(FISH_NPC_DIR / "sheet.png")

    # 48x48 portrait icon (crop top 48x48 of greet frame 4 cleanly)
    icon_im = Image.new("RGBA", (48, 48), (0, 0, 0, 0))
    icon_im.alpha_composite(fish_frames[4].crop((0, 0, 48, 48)), (0, 0))
    icon_im.save(FISH_NPC_DIR / "icon.png")

    fish_json = {
        "schemaVersion": 1,
        "id": "fisherman_npc",
        "image": "sheet.png",
        "frameWidth": FISH_W,
        "frameHeight": FISH_H,
        "columns": 4,
        "anchor": {"x": 24, "y": 50},
        "animations": {
            "idle": {"frames": [0, 1, 2, 3], "durationsMs": [240, 240, 200, 240], "fps": 4.3, "loop": True},
            "greet": {"frames": [4, 5, 6, 7], "durationsMs": [170, 170, 170, 170], "fps": 5.9, "loop": True},
            "offer_bait": {"frames": [8, 9, 10, 11], "durationsMs": [190, 190, 190, 190], "fps": 5.3, "loop": True},
        },
        "wearables": [],
    }
    (FISH_NPC_DIR / "fisherman_npc.json").write_text(json.dumps(fish_json, indent=2) + "\n", encoding="utf-8")

    # 2. Build Bait Shop production sheets (sheet.png = open+closed 4x2, front_sheet.png = counter 4x1) + json
    shop_sheet = Image.new("RGBA", (SHOP_W * 4, SHOP_H * 2), (0, 0, 0, 0))
    front_sheet = Image.new("RGBA", (SHOP_W * 4, SHOP_H), (0, 0, 0, 0))
    open_backs: list[Image.Image] = []
    closed_imgs: list[Image.Image] = []
    front_imgs: list[Image.Image] = []
    for col in range(4):
        c_open = create_canvas(SHOP_W, SHOP_H)
        draw_bait_shop_base(c_open, col, is_open=True)
        im_open = canvas_to_image(c_open, pal)
        open_backs.append(im_open)
        shop_sheet.alpha_composite(im_open, (col * SHOP_W, 0))

        c_closed = create_canvas(SHOP_W, SHOP_H)
        draw_bait_shop_base(c_closed, col, is_open=False)
        im_closed = canvas_to_image(c_closed, pal)
        closed_imgs.append(im_closed)
        shop_sheet.alpha_composite(im_closed, (col * SHOP_W, SHOP_H))

        im_front = canvas_to_image(draw_bait_shop_front(col), pal)
        front_imgs.append(im_front)
        front_sheet.alpha_composite(im_front, (col * SHOP_W, 0))

    shop_sheet.save(SHOP_DIR / "sheet.png")
    front_sheet.save(SHOP_DIR / "front_sheet.png")

    shop_json = {
        "schemaVersion": 1,
        "id": "bait_shop",
        "image": "sheet.png",
        "frameWidth": SHOP_W,
        "frameHeight": SHOP_H,
        "columns": 4,
        "anchor": {"x": 56, "y": 74},
        "animations": {
            "open": {"frames": [0, 1, 2, 3], "durationsMs": [230, 230, 230, 230], "fps": 4.35, "loop": True},
            "closed": {"frames": [4, 5, 6, 7], "durationsMs": [450, 450, 450, 450], "fps": 2.2, "loop": True},
        },
        "wearables": [],
    }
    (SHOP_DIR / "bait_shop.json").write_text(json.dumps(shop_json, indent=2) + "\n", encoding="utf-8")

    # 3. Showcase comparing OPEN (03:00-24:00) vs CLOSED (00:00-03:00) at 4x!
    open_comp = Image.new("RGBA", (SHOP_W, SHOP_H), (0, 0, 0, 0))
    open_comp.alpha_composite(open_backs[0], (0, 0))
    open_comp.alpha_composite(fish_frames[4].crop((0, 0, FISH_W, 48)), (32, 26))
    open_comp.alpha_composite(front_imgs[0], (0, 0))

    board = Image.new("RGBA", (980, 430), (20, 16, 30, 255))
    bd = ImageDraw.Draw(board)
    bd.text((24, 14), "BAIT SHOP PRODUCTION ASSETS | OPEN (03:00..24:00) vs CLOSED (00:00..03:00)", fill=(255, 242, 206, 255))
    bd.rectangle([20, 44, 480, 408], fill=(38, 62, 82, 255), outline=(88, 78, 110, 255), width=2)
    bd.text((34, 54), "BUKA (03:00 - 24:00) | TAP TOKO UNTUK JUAL IKAN & BELI ROD", fill=(123, 240, 140, 255))
    board.alpha_composite(open_comp.resize((SHOP_W * 4, SHOP_H * 4), Image.NEAREST), (26, 76))

    bd.rectangle([500, 44, 960, 408], fill=(18, 22, 40, 255), outline=(88, 78, 110, 255), width=2)
    bd.text((514, 54), "TUTUP (00:00 - 03:00) | SHUTTER KAYU + PAPAN CLOSED + GELAP", fill=(255, 168, 130, 255))
    board.alpha_composite(closed_imgs[0].resize((SHOP_W * 4, SHOP_H * 4), Image.NEAREST), (506, 76))

    board.save(PREVIEW_DIR / "bait_shop_open_closed_showcase.png")
    print("Exported production Bait Shop + Fisherman NPC assets successfully!")


if __name__ == "__main__":
    main()
