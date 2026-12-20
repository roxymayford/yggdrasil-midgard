#!/usr/bin/env python3
"""Design prototype generator for the Earth Sanctuary Bait Shop (`bait_shop`, 112x80, 4f)
and Fisherman NPC (`fisherman_npc`, 48x52, 12f: idle/greet/offer_bait).

Follows canonical Yggdrasil pixel-art rules:
- Uses official `art/palette.json` ramps (<= 32 colors per sprite)
- 1 px exterior outline `#120D18` (`k`), 225 deg top-left lighting, zero anti-aliasing, binary alpha 0/255
- Outputs design-only assets & showcase mockups to `art/out/bait_shop_design/`
  (does NOT modify `app/src/` until user approves design).
"""

from __future__ import annotations

import json
import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
PALETTE_PATH = ROOT / "art" / "palette.json"
OUT_DIR = ROOT / "art" / "out" / "bait_shop_design"
ASSETS_DIR = ROOT / "app" / "src" / "main" / "assets"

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
    # Subtle coastal brass/dark-wood shade helpers derived strictly from existing ramps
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


def apply_outline(canvas: Canvas, outline_key: str = "k", skip_keys: set[str] | None = None) -> None:
    h = len(canvas)
    w = len(canvas[0])
    skip = skip_keys or set()
    marks: list[tuple[int, int]] = []
    for y in range(h):
        for x in range(w):
            if canvas[y][x] is not None:
                continue
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < w and 0 <= ny < h:
                    nb = canvas[ny][nx]
                    if nb is not None and nb not in skip:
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
# 1. FISHERMAN NPC (48x52, 12 frames: idle [0..3], greet [4..7], offer_bait [8..11])
# ---------------------------------------------------------------------------

def draw_fisherman_frame(clip: str, fidx: int) -> Canvas:
    c = create_canvas(FISH_W, FISH_H)
    cx = 24
    # Subtle breathing / animation vertical bob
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
    foot_y = 48  # grounded anchor at y=49

    # --- 1. Boots & Trousers (bottom, grounded) ---
    # Dark slate angler trousers + dark brown waterproof rubber boots
    fill_rect(c, cx - 6, torso_y + 11, cx - 2, foot_y - 4, "n")
    fill_rect(c, cx - 5, torso_y + 11, cx - 3, foot_y - 5, "u")
    fill_rect(c, cx + 2, torso_y + 11, cx + 6, foot_y - 4, "n")
    fill_rect(c, cx + 3, torso_y + 11, cx + 5, foot_y - 5, "u")
    # Boots (2.5D top-left highlight)
    fill_rect(c, cx - 7, foot_y - 4, cx - 2, foot_y, "h")
    fill_rect(c, cx - 6, foot_y - 4, cx - 3, foot_y - 2, "d")
    set_px(c, cx - 6, foot_y - 3, "D")
    fill_rect(c, cx + 2, foot_y - 4, cx + 7, foot_y, "h")
    fill_rect(c, cx + 3, foot_y - 4, cx + 6, foot_y - 2, "d")
    set_px(c, cx + 3, foot_y - 3, "D")

    # --- 2. Torso: Striped Sailor Shirt + Weathered Teal Fisherman Vest ---
    # Shirt base (cream & ocean blue stripes)
    fill_rect(c, cx - 7, torso_y, cx + 7, torso_y + 11, "i")
    for sy in (torso_y + 2, torso_y + 5, torso_y + 8):
        fill_rect(c, cx - 6, sy, cx + 6, sy, "z")
        fill_rect(c, cx - 4, sy, cx + 2, sy, "Z")
    # Fisherman teal-green utility vest (left & right lapels open over center)
    fill_rect(c, cx - 8, torso_y, cx - 3, torso_y + 11, "T")
    fill_rect(c, cx - 8, torso_y, cx - 5, torso_y + 5, "c")
    fill_rect(c, cx - 8, torso_y + 8, cx - 3, torso_y + 11, "t")
    fill_rect(c, cx + 3, torso_y, cx + 8, torso_y + 11, "T")
    fill_rect(c, cx + 3, torso_y, cx + 5, torso_y + 4, "c")
    fill_rect(c, cx + 3, torso_y + 8, cx + 8, torso_y + 11, "t")
    # Vest collar & brass pocket buttons
    fill_rect(c, cx - 4, torso_y, cx - 3, torso_y + 2, "k")
    fill_rect(c, cx + 3, torso_y, cx + 4, torso_y + 2, "k")
    # Little tackle pockets on vest
    fill_rect(c, cx - 7, torso_y + 6, cx - 4, torso_y + 9, "d")
    set_px(c, cx - 6, torso_y + 6, "y")
    fill_rect(c, cx + 4, torso_y + 6, cx + 7, torso_y + 9, "d")
    set_px(c, cx + 5, torso_y + 6, "y")
    # Belt + brass buckle
    fill_rect(c, cx - 7, torso_y + 10, cx + 7, torso_y + 11, "h")
    fill_rect(c, cx - 2, torso_y + 10, cx + 2, torso_y + 11, "y")
    set_px(c, cx - 1, torso_y + 10, "Y")

    # --- 3. Left Arm (viewer's left) ---
    if clip == "offer_bait":
        # Both hands forward holding glowing bait jar!
        fill_rect(c, cx - 10, torso_y + 2, cx - 7, torso_y + 7, "T")
        fill_rect(c, cx - 10, torso_y + 2, cx - 8, torso_y + 4, "c")
        fill_rect(c, cx - 9, torso_y + 6, cx - 6, torso_y + 8, "S")
    else:
        # Relaxed arm resting on counter/hip with rolled sleeve
        arm_dy = 1 if (clip == "idle" and fidx in (1, 2)) else 0
        fill_rect(c, cx - 11, torso_y + 1 + arm_dy, cx - 8, torso_y + 6 + arm_dy, "T")
        fill_rect(c, cx - 11, torso_y + 1 + arm_dy, cx - 9, torso_y + 3 + arm_dy, "c")
        fill_rect(c, cx - 11, torso_y + 6 + arm_dy, cx - 8, torso_y + 9 + arm_dy, "S")
        set_px(c, cx - 10, torso_y + 6 + arm_dy, "H")
        # Small bamboo fishing rod held casually in idle!
        if clip == "idle":
            rod_sway = 1 if fidx in (1, 2) else 0
            draw_line(c, cx - 11, torso_y + 8 + arm_dy, cx - 17 + rod_sway, torso_y - 12, "D")
            draw_line(c, cx - 12, torso_y + 8 + arm_dy, cx - 18 + rod_sway, torso_y - 12, "p")
            # Line + tiny red/white bobber dangling
            draw_line(c, cx - 17 + rod_sway, torso_y - 12, cx - 17 + rod_sway, torso_y - 4, "l")
            set_px(c, cx - 17 + rod_sway, torso_y - 3, "e")
            set_px(c, cx - 17 + rod_sway, torso_y - 2, "w")

    # --- 4. Right Arm (viewer's right) ---
    if clip == "greet":
        # Cheerful waving hand raised up!
        wave_dx = [-1, 1, 2, 0][fidx]
        wave_dy = [0, -2, -1, 1][fidx]
        fill_rect(c, cx + 8, torso_y + 1, cx + 11, torso_y + 5, "T")
        fill_rect(c, cx + 8, torso_y + 1, cx + 10, torso_y + 2, "c")
        draw_line(c, cx + 10, torso_y + 2, cx + 13 + wave_dx, torso_y - 5 + wave_dy, "S")
        draw_line(c, cx + 11, torso_y + 2, cx + 14 + wave_dx, torso_y - 5 + wave_dy, "H")
        # Open waving hand
        fill_rect(c, cx + 12 + wave_dx, torso_y - 8 + wave_dy, cx + 15 + wave_dx, torso_y - 5 + wave_dy, "H")
        set_px(c, cx + 15 + wave_dx, torso_y - 5 + wave_dy, "S")
    elif clip == "offer_bait":
        # Holding up a glowing green-cyan Magic Bait Jar!
        jar_dy = [0, -1, -1, 0][fidx]
        fill_rect(c, cx + 7, torso_y + 1, cx + 11, torso_y + 5, "T")
        fill_rect(c, cx + 9, torso_y + 4, cx + 13, torso_y + 7, "S")
        # Jar body (glass + glowing emerald/gold bait inside)
        jx, jy = cx + 12, torso_y - 4 + jar_dy
        fill_rect(c, jx - 2, jy, jx + 3, jy + 1, "D")       # cork lid
        set_px(c, jx - 1, jy, "p")
        fill_rect(c, jx - 3, jy + 2, jx + 4, jy + 8, "X")   # glass outline tint
        fill_rect(c, jx - 2, jy + 3, jx + 3, jy + 7, "T")   # jar liquid
        glow_col = "G" if fidx in (0, 2) else "Y"
        fill_rect(c, jx - 1, jy + 4, jx + 2, jy + 6, glow_col)
        set_px(c, jx, jy + 4, "w")                          # specular sparkle
        # Tiny floating sparkle above jar
        if fidx in (1, 2):
            set_px(c, jx + 1, jy - 2, "Y")
            set_px(c, jx - 3, jy - 1, "G")
    else:
        arm_dy = 1 if fidx in (2, 3) else 0
        fill_rect(c, cx + 8, torso_y + 1 + arm_dy, cx + 11, torso_y + 6 + arm_dy, "T")
        fill_rect(c, cx + 8, torso_y + 6 + arm_dy, cx + 11, torso_y + 9 + arm_dy, "S")
        set_px(c, cx + 9, torso_y + 6 + arm_dy, "H")

    # --- 5. Chibi Head (warm weathered skin + fluffy white fisherman beard!) ---
    # Head base
    fill_ellipse(c, cx, head_y + 5, 8.2, 6.8, "S")
    fill_ellipse(c, cx - 1.5, head_y + 3.5, 6.0, 4.8, "H")
    # Warm shaded chin / cheeks
    fill_rect(c, cx - 6, head_y + 6, cx - 5, head_y + 7, "s")
    fill_rect(c, cx + 5, head_y + 6, cx + 6, head_y + 7, "s")
    # Ears
    fill_rect(c, cx - 9, head_y + 4, cx - 8, head_y + 6, "S")
    fill_rect(c, cx + 8, head_y + 4, cx + 9, head_y + 6, "S")

    # Fluffy White/Silver Fisherman Beard & Mustache!
    beard_dy = 1 if (clip == "greet" and fidx in (1, 2)) else 0
    fill_ellipse(c, cx, head_y + 11 + beard_dy, 7.6, 4.2, "l")
    fill_ellipse(c, cx - 1, head_y + 10 + beard_dy, 6.4, 3.2, "w")
    fill_rect(c, cx - 5, head_y + 13 + beard_dy, cx + 5, head_y + 14 + beard_dy, "l")
    fill_rect(c, cx - 3, head_y + 14 + beard_dy, cx + 3, head_y + 15 + beard_dy, "w")
    # Mustache arch
    fill_rect(c, cx - 5, head_y + 8, cx + 5, head_y + 9, "w")
    set_px(c, cx - 6, head_y + 9, "l")
    set_px(c, cx + 6, head_y + 9, "l")
    # Cheerful warm grin peeking neatly under mustache
    if clip in ("greet", "offer_bait"):
        fill_rect(c, cx - 2, head_y + 10, cx + 2, head_y + 10, "s")
        fill_rect(c, cx - 1, head_y + 10, cx + 1, head_y + 10, "w")
        set_px(c, cx, head_y + 11, "R")
    else:
        fill_rect(c, cx - 1, head_y + 10, cx + 1, head_y + 10, "s")

    # Nose (friendly button nose)
    fill_rect(c, cx - 1, head_y + 6, cx + 1, head_y + 7, "S")
    set_px(c, cx, head_y + 6, "H")
    set_px(c, cx + 1, head_y + 7, "s")

    # Eyes (friendly bright eyes with 1px white sparkle, or happy blink)
    if blink:
        fill_rect(c, cx - 5, head_y + 5, cx - 3, head_y + 5, "k")
        fill_rect(c, cx + 3, head_y + 5, cx + 5, head_y + 5, "k")
    else:
        fill_rect(c, cx - 5, head_y + 4, cx - 3, head_y + 6, "k")
        set_px(c, cx - 5, head_y + 4, "w")
        fill_rect(c, cx + 3, head_y + 4, cx + 5, head_y + 6, "k")
        set_px(c, cx + 3, head_y + 4, "w")
    # Bushy white eyebrows
    fill_rect(c, cx - 6, head_y + 2, cx - 3, head_y + 3, "w")
    fill_rect(c, cx + 3, head_y + 2, cx + 6, head_y + 3, "w")

    # --- 6. Iconic Wide-Brim Fisherman Hat (Straw-Gold + Teal Ribbon + Red-White Lure!) ---
    hat_tilt = -1 if (clip == "greet" and fidx in (1, 2)) else 0
    hy = head_y + hat_tilt
    # Wide curving brim (casts a crisp dark shadow line onto forehead)
    fill_rect(c, cx - 12, hy + 1, cx + 12, hy + 2, "d")
    fill_rect(c, cx - 13, hy + 2, cx + 13, hy + 2, "h")
    fill_rect(c, cx - 11, hy, cx + 11, hy + 1, "p")
    fill_rect(c, cx - 10, hy, cx + 6, hy, "i")
    # Hat crown (rounded fisherman bucket/straw dome)
    fill_rect(c, cx - 8, hy - 6, cx + 8, hy - 1, "D")
    fill_rect(c, cx - 7, hy - 7, cx + 7, hy - 2, "p")
    fill_rect(c, cx - 6, hy - 8, cx + 5, hy - 4, "y")
    fill_rect(c, cx - 5, hy - 8, cx + 1, hy - 6, "Y")
    # Woven straw texture ticks
    for sx in range(cx - 5, cx + 6, 3):
        set_px(c, sx, hy - 5, "D")
    # Teal ribbon hatband
    fill_rect(c, cx - 8, hy - 2, cx + 8, hy - 1, "t")
    fill_rect(c, cx - 7, hy - 2, cx + 4, hy - 2, "T")
    set_px(c, cx - 5, hy - 2, "c")
    # Iconic tiny Red & White fishing bobber/lure tucked into the right side of the hatband!
    fill_rect(c, cx + 5, hy - 4, cx + 7, hy - 3, "e")
    set_px(c, cx + 5, hy - 4, "o")
    fill_rect(c, cx + 5, hy - 2, cx + 7, hy - 2, "w")
    set_px(c, cx + 8, hy - 1, "l")  # silver hook glint

    apply_outline(c, "k")
    return c


# ---------------------------------------------------------------------------
# 2. BAIT SHOP STALL (112x80, 4 frames, split into back_layer + front_counter)
# ---------------------------------------------------------------------------

# Crisp 3x5 pixel letters for "BAIT" on the wooden roof signboard
PIXEL_FONT_3X5: dict[str, list[str]] = {
    "B": [
        "110",
        "101",
        "110",
        "101",
        "110",
    ],
    "A": [
        "010",
        "101",
        "111",
        "101",
        "101",
    ],
    "I": [
        "111",
        "010",
        "010",
        "010",
        "111",
    ],
    "T": [
        "111",
        "010",
        "010",
        "010",
        "010",
    ],
}


def draw_bait_shop_layers(fidx: int) -> tuple[Canvas, Canvas]:
    """Returns (back_and_roof_canvas, front_counter_canvas) for crisp 2.5D depth layering
    so the Fisherman NPC stands naturally BEHIND the front wooden counter!"""
    back = create_canvas(SHOP_W, SHOP_H)
    front = create_canvas(SHOP_W, SHOP_H)

    # Frame animation phase
    lantern_bright = fidx in (0, 2)
    sign_sway = [0, 1, 0, -1][fidx]
    fish_wag = [0, 1, 0, -1][fidx]
    glow_pulse = fidx in (1, 2)

    # Geometry constants
    # Stall core spans x = 22 .. 88 (width 66), side props extend to x = 6 .. 104
    stall_l = 23
    stall_r = 87
    roof_top = 14
    roof_bot = 30
    counter_top = 56
    ground_y = 75

    # ==================== BACK LAYER (Interior, Shelves, Posts, Roof, Side Props) ====================

    # 1. Ground wood sill & dark interior back wall
    fill_rect(back, stall_l + 2, roof_bot - 1, stall_r - 2, ground_y - 1, "W")
    # Horizontal timber plank lines on shaded back wall
    for py in range(roof_bot + 3, counter_top, 5):
        fill_rect(back, stall_l + 3, py, stall_r - 3, py, "b")
    # Vertical dark wall studs
    fill_rect(back, stall_l + 4, roof_bot, stall_l + 5, counter_top, "h")
    fill_rect(back, stall_r - 5, roof_bot, stall_r - 4, counter_top, "h")

    # 2. Back wall shelves stocked with tiny colorful bait jars & lures (leaving center clear for Fisherman!)
    # Left back shelf (x = 28..42)
    fill_rect(back, 27, 41, 41, 42, "d")
    fill_rect(back, 27, 41, 41, 41, "D")
    # Jars on left shelf: red-bobber jar, green glow-worm jar, blue shrimp bottle
    fill_rect(back, 29, 36, 31, 40, "X")
    fill_rect(back, 29, 38, 31, 40, "e")
    set_px(back, 30, 35, "p")
    fill_rect(back, 33, 37, 35, 40, "G" if glow_pulse else "c")
    set_px(back, 34, 36, "p")
    fill_rect(back, 37, 36, 39, 40, "Z")
    set_px(back, 38, 35, "p")

    # Right back shelf (x = 69..83)
    fill_rect(back, 69, 41, 83, 42, "d")
    fill_rect(back, 69, 41, 83, 41, "D")
    # Tackle box, coiled rope/line, golden lure jar
    fill_rect(back, 70, 37, 74, 40, "R")
    fill_rect(back, 70, 37, 74, 38, "e")
    set_px(back, 72, 38, "y")
    fill_rect(back, 76, 36, 78, 40, "y")
    set_px(back, 77, 37, "Y")
    fill_rect(back, 80, 37, 82, 40, "i")
    set_px(back, 81, 38, "D")

    # 3. Main Cedar Timber Corner Posts (matching npc_dining & lake_dock wood!)
    for px0 in (stall_l, stall_r - 4):
        fill_rect(back, px0, roof_bot - 1, px0 + 4, ground_y, "d")
        fill_rect(back, px0, roof_bot - 1, px0 + 1, ground_y - 1, "D")
        set_px(back, px0, roof_bot + 1, "p")
        fill_rect(back, px0 + 3, roof_bot - 1, px0 + 4, ground_y, "h")
        # Footing block
        fill_rect(back, px0 - 1, ground_y - 2, px0 + 5, ground_y, "h")
        fill_rect(back, px0 - 1, ground_y - 2, px0 + 3, ground_y - 2, "D")

    # Upper horizontal timber beam under eaves
    fill_rect(back, stall_l - 3, roof_bot - 1, stall_r + 3, roof_bot + 1, "d")
    fill_rect(back, stall_l - 3, roof_bot - 1, stall_r + 3, roof_bot - 1, "D")
    fill_rect(back, stall_l - 2, roof_bot + 1, stall_r + 2, roof_bot + 1, "h")

    # 4. Left Side Props: Leaning Spare Fishing Rods + Live-Bait Water Barrel with Fish Tail!
    # Leaning bamboo rod resting on left post
    draw_line(back, 19, 73, 24, 34, "D")
    draw_line(back, 18, 73, 23, 34, "p")
    set_px(back, 23, 33, "y")
    # Second rod slightly angled
    draw_line(back, 15, 73, 21, 38, "d")
    draw_line(back, 14, 73, 20, 38, "D")

    # Wooden Live-Bait Barrel / Bucket (x = 7..20, y = 58..75)
    fill_rect(back, 8, 59, 19, 75, "d")
    fill_rect(back, 8, 59, 13, 74, "D")
    fill_rect(back, 9, 60, 11, 72, "p")
    fill_rect(back, 16, 59, 19, 75, "h")
    # Iron barrel hoops
    fill_rect(back, 7, 63, 20, 64, "g")
    fill_rect(back, 8, 63, 14, 63, "l")
    fill_rect(back, 7, 71, 20, 72, "g")
    fill_rect(back, 8, 71, 14, 71, "l")
    # Water top inside barrel (2.5D ellipse)
    fill_ellipse(back, 13.5, 59.5, 5.5, 2.0, "z")
    fill_ellipse(back, 12.5, 59.2, 4.0, 1.3, "Z")
    set_px(back, 11 + (fidx % 2), 59, "X")
    # Cute silver-cyan fish tail sticking out & wiggling!
    tx = 14 + fish_wag
    fill_rect(back, tx - 1, 55, tx + 1, 58, "l")
    set_px(back, tx - 2, 54, "w")
    set_px(back, tx + 2, 54, "l")
    set_px(back, tx - 1, 55, "w")
    set_px(back, tx, 56, "X")

    # 5. Right Side Props: Draped Fishing Net + Wooden Hanging Brass Lantern + Wooden Crate!
    # Small bait crate on the ground right of right post (x = 89..102, y = 62..75)
    fill_rect(back, 89, 63, 102, 75, "d")
    fill_rect(back, 89, 63, 97, 67, "D")
    fill_rect(back, 89, 63, 102, 64, "p")
    fill_rect(back, 99, 64, 102, 75, "h")
    # Crate cross-slats
    fill_rect(back, 90, 68, 101, 68, "h")
    draw_line(back, 91, 65, 100, 73, "h")
    # Coiled coastal rope & wooden peg hanging neatly on the right post (clean connected clusters, zero stray dots!)
    fill_rect(back, 88, 48, 91, 49, "D")  # wooden peg
    # Clean coiled hemp rope ring hanging from peg
    fill_ellipse(back, 91.5, 53.5, 3.6, 4.2, "p")
    fill_ellipse(back, 91.5, 53.5, 2.5, 3.1, "i")
    fill_ellipse(back, 91.5, 53.5, 1.3, 1.8, "h")
    # Rope tail knot + tiny red/white float hanging neatly beside crate
    fill_rect(back, 93, 57, 94, 60, "p")
    set_px(back, 93, 61, "e")
    set_px(back, 94, 61, "w")

    # Wooden lantern arm bracket extending from right eave (x = 89..99, y = 32..34)
    fill_rect(back, 88, 32, 99, 33, "d")
    fill_rect(back, 88, 32, 99, 32, "D")
    draw_line(back, 88, 37, 93, 33, "h")
    # Swaying Brass Lantern hanging from bracket!
    lx = 97 + (1 if fidx == 1 else (-1 if fidx == 3 else 0))
    fill_rect(back, lx, 34, lx, 36, "g")               # chain
    fill_rect(back, lx - 2, 37, lx + 2, 38, "h")       # lantern cap
    fill_rect(back, lx - 1, 37, lx + 1, 37, "y")
    fill_rect(back, lx - 2, 39, lx + 2, 44, "o")       # glass glow
    fill_rect(back, lx - 1, 40, lx + 1, 43, "Y" if lantern_bright else "y")
    if lantern_bright:
        set_px(back, lx, 41, "w")
    fill_rect(back, lx - 2, 45, lx + 2, 46, "h")       # lantern base
    # Subtle warm ember pixel near lantern on bright frames
    if lantern_bright:
        set_px(back, lx + 3, 41, "Y")

    # Hanging mini wooden fish sign dangling from left eave bracket (x = 11..21, y = 32..44)
    fill_rect(back, 12, 32, 22, 33, "d")
    fill_rect(back, 12, 32, 22, 32, "D")
    sx = 15 + sign_sway
    set_px(back, sx, 34, "g")
    set_px(back, sx, 35, "g")
    # Tiny dangling fish plaque
    fill_rect(back, sx - 4, 36, sx + 4, 42, "d")
    fill_rect(back, sx - 3, 37, sx + 3, 41, "D")
    # Mini cyan fish icon on dangling plaque
    fill_rect(back, sx - 2, 38, sx + 1, 40, "X")
    set_px(back, sx - 1, 38, "q")
    set_px(back, sx + 2, 38, "Z")
    set_px(back, sx + 2, 40, "Z")
    set_px(back, sx - 2, 39, "k")

    # 6. 2.5D Striped Coastal Canvas Awning Roof (Teal & Cream stripes + scalloped valance!)
    # Trapezoid roof widening slightly downward for 3/4 depth
    for y in range(roof_top, roof_bot - 1):
        t = (y - roof_top) / max(1, (roof_bot - 2 - roof_top))
        x_l = int(round(stall_l - 1 - t * 6))
        x_r = int(round(stall_r + 1 + t * 6))
        for x in range(x_l, x_r + 1):
            # 9 alternating canvas stripes across roof width
            stripe_idx = int((x - x_l) * 9 / max(1, (x_r - x_l + 1)))
            is_teal = (stripe_idx % 2 == 0)
            if y <= roof_top + 3:
                col = "c" if is_teal else "w"
            elif y <= roof_top + 10:
                col = "T" if is_teal else "I"
            else:
                col = "t" if is_teal else "i"
            set_px(back, x, y, col)

    # Scalloped wavy cloth valance hanging at bottom edge of awning (y = roof_bot-1 .. roof_bot+2)
    val_l = stall_l - 7
    val_r = stall_r + 7
    for x in range(val_l, val_r + 1):
        stripe_idx = int((x - val_l) * 9 / max(1, (val_r - val_l + 1)))
        is_teal = (stripe_idx % 2 == 0)
        # Wave dip every ~8 pixels
        phase = (x - val_l) % 8
        dip = 2 if phase in (2, 3, 4, 5) else (1 if phase in (1, 6) else 0)
        base_col = "T" if is_teal else "I"
        edge_col = "t" if is_teal else "i"
        for dy in range(0, dip + 1):
            set_px(back, x, roof_bot - 1 + dy, edge_col if dy == dip else base_col)

    # Top cedar roof ridge beam
    fill_rect(back, stall_l - 2, roof_top - 1, stall_r + 2, roof_top + 1, "d")
    fill_rect(back, stall_l - 2, roof_top - 1, stall_r + 2, roof_top, "D")
    fill_rect(back, stall_l - 1, roof_top - 1, stall_r - 10, roof_top - 1, "p")

    # 7. Rooftop Signboard ("BAIT" + Golden Fish Emblem!) — super readable at 1x!
    sign_l = 35
    sign_r = 75
    sign_t = 3
    sign_b = 15
    # Two short wooden sign struts
    fill_rect(back, sign_l + 4, sign_b, sign_l + 5, roof_top + 1, "h")
    fill_rect(back, sign_r - 5, sign_b, sign_r - 4, roof_top + 1, "h")
    # Plank signboard frame
    fill_rect(back, sign_l, sign_t, sign_r, sign_b, "D")
    fill_rect(back, sign_l + 1, sign_t, sign_r - 1, sign_t, "p")
    fill_rect(back, sign_l, sign_b, sign_r, sign_b, "h")
    fill_rect(back, sign_l + 2, sign_t + 2, sign_r - 2, sign_b - 2, "h")
    # Corner brass nails
    for nx, ny in ((sign_l + 1, sign_t + 1), (sign_r - 1, sign_t + 1),
                   (sign_l + 1, sign_b - 1), (sign_r - 1, sign_b - 1)):
        set_px(back, nx, ny, "y")

    # Cute Golden/Cyan Fish icon on left side of signboard (x = 39..48, y = 6..12)
    fish_icon = [
        "..XXqX..Z.",
        ".XqqXXZZZ.",
        "XqkXXXXZ..",
        ".XXXXXZZZ.",
        "..XXX...Z.",
    ]
    put_grid(back, fish_icon, sign_l + 4, sign_t + 4)

    # Crisp 3x5 pixel lettering "BAIT" (x = 52..71, y = 7..11) in bright warm cream/gold
    word = "BAIT"
    lx_cursor = sign_l + 17
    for ch in word:
        glyph = PIXEL_FONT_3X5[ch]
        for gy, row in enumerate(glyph):
            for gx, bit in enumerate(row):
                if bit == "1":
                    set_px(back, lx_cursor + gx, sign_t + 4 + gy, "Y" if gy <= 1 else "y")
        lx_cursor += 5

    apply_outline(back, "k")

    # ==================== FRONT LAYER (Wooden Counter + Bait Wares in front of Fisherman) ====================
    # Counter spans cleanly between left and right stall posts (x = stall_l+1 .. stall_r-1, y = 56..75)
    # 1. Countertop slab (2.5D overhanging plank)
    fill_rect(front, stall_l - 1, counter_top, stall_r + 1, counter_top + 3, "D")
    fill_rect(front, stall_l - 1, counter_top, stall_r + 1, counter_top + 1, "p")
    fill_rect(front, stall_l, counter_top, stall_r - 12, counter_top, "i")
    fill_rect(front, stall_l, counter_top + 3, stall_r, counter_top + 3, "h")

    # 2. Front counter body (vertical cedar boards + decorative cross brace)
    fill_rect(front, stall_l + 2, counter_top + 4, stall_r - 2, ground_y, "d")
    fill_rect(front, stall_l + 2, counter_top + 4, stall_r - 2, counter_top + 5, "h")  # lip shadow
    for bx in range(stall_l + 7, stall_r - 3, 6):
        fill_rect(front, bx, counter_top + 5, bx, ground_y - 1, "h")
        fill_rect(front, bx + 1, counter_top + 6, bx + 1, ground_y - 2, "D")
    # Bottom baseboard trim
    fill_rect(front, stall_l + 1, ground_y - 2, stall_r - 1, ground_y, "h")
    fill_rect(front, stall_l + 2, ground_y - 2, stall_r - 2, ground_y - 2, "D")
    # Small recessed chalkboard / price plaque centered on counter front
    fill_rect(front, 47, counter_top + 8, 63, counter_top + 15, "k")
    fill_rect(front, 48, counter_top + 9, 62, counter_top + 14, "n")
    # Little fish doodle + coin dots on counter front plaque
    fill_rect(front, 50, counter_top + 11, 53, counter_top + 12, "X")
    set_px(front, 54, counter_top + 11, "Z")
    set_px(front, 54, counter_top + 12, "Z")
    set_px(front, 57, counter_top + 11, "y")
    set_px(front, 59, counter_top + 11, "Y")
    set_px(front, 60, counter_top + 12, "y")

    # 3. Bait Wares displayed ON TOP of the front counter!
    # (a) Left: Open Wooden Worm Bait Box (x = 29..39, y = 51..56)
    fill_rect(front, 29, 52, 39, 56, "d")
    fill_rect(front, 30, 53, 38, 55, "D")
    fill_rect(front, 30, 51, 38, 52, "h")  # soil inside box
    # Little pink squirming worms peeking out!
    w_shift = 1 if fidx in (1, 2) else 0
    set_px(front, 31, 51, "P")
    set_px(front, 32, 50, "P")
    set_px(front, 33, 51, "e")
    set_px(front, 35 + w_shift, 50, "P")
    set_px(front, 36 + w_shift, 51, "P")

    # (b) Right-center: Glowing Firefly / Magic Bait Jar (x = 67..72, y = 49..56)
    fill_rect(front, 68, 49, 71, 50, "D")  # cork
    fill_rect(front, 67, 51, 72, 56, "X")  # glass
    fill_rect(front, 68, 52, 71, 55, "G" if glow_pulse else "c")
    set_px(front, 69, 52, "w" if glow_pulse else "Y")
    if glow_pulse:
        set_px(front, 70, 48, "Y")

    # (c) Far-right of counter: Red & White Bobber Tray + Coin Pouch (x = 75..83, y = 52..56)
    fill_rect(front, 75, 54, 83, 56, "h")
    fill_rect(front, 76, 54, 82, 55, "d")
    # 2 tiny red/white bobbers
    set_px(front, 77, 53, "e")
    set_px(front, 77, 54, "w")
    set_px(front, 80, 53, "e")
    set_px(front, 80, 54, "w")

    apply_outline(front, "k")
    return back, front


def composite_shop_and_fisherman(
    shop_back: Image.Image,
    fisherman: Image.Image,
    shop_front: Image.Image,
    fisherman_offset: tuple[int, int] = (32, 26),
) -> Image.Image:
    """Composites Fisherman naturally behind the front wooden counter & inside the stall."""
    comp = Image.new("RGBA", (SHOP_W, SHOP_H), (0, 0, 0, 0))
    comp.alpha_composite(shop_back, (0, 0))
    # Clip Fisherman below the counter bottom edge so his boots stay cleanly behind the counter
    f_clipped = fisherman.copy()
    fx, fy = fisherman_offset
    max_h = max(0, 74 - fy)
    if max_h < f_clipped.height:
        f_clipped = f_clipped.crop((0, 0, f_clipped.width, max_h))
    comp.alpha_composite(f_clipped, (fx, fy))
    comp.alpha_composite(shop_front, (0, 0))
    return comp


def build_in_world_mockup(
    shop_comp: Image.Image,
    palette: dict[str, Rgba],
) -> Image.Image:
    """Builds a 1:1 pixel-accurate in-world preview showing the exact Earth Sanctuary scene:
    Earth Lake + Lake Dock + Obor (Torch) -> NEW BAIT SHOP + FISHERMAN -> Devil Player -> Tempat Makan (npc_dining)!
    Scaled 3x nearest-neighbor for crisp viewing on phone Outbox.
    """
    # Native 1x world strip: 410 x 196 world px (tall enough to show sky, clouds, trees, and hills!)
    W, H = 410, 196
    ground_y = 156

    scene = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    draw = ImageDraw.Draw(scene)

    # 1. Load real Earth Spring parallax sky + hills aligned like live gameplay
    sky_p = ASSETS_DIR / "backgrounds" / "earth_sky.png"
    far_p = ASSETS_DIR / "backgrounds" / "earth_far.png"
    near_p = ASSETS_DIR / "backgrounds" / "earth_near.png"
    if sky_p.exists():
        sky = Image.open(sky_p).convert("RGBA")
        # Crop bottom portion of sky + hills so clouds & trees frame nicely above ground_y
        sy = ground_y - sky.height + 16
        for x in range(0, W, sky.width):
            scene.alpha_composite(sky, (x, sy))
        if far_p.exists():
            far = Image.open(far_p).convert("RGBA")
            for x in range(-40, W, far.width):
                scene.alpha_composite(far, (x, ground_y - far.height + 64))
        if near_p.exists():
            near = Image.open(near_p).convert("RGBA")
            for x in range(-28, W, near.width):
                scene.alpha_composite(near, (x, ground_y - near.height + 72))
    else:
        draw.rectangle([0, 0, W, ground_y], fill=(118, 184, 232, 255))

    # 2. Earth Lake water on far left (x = 0..56, y = ground_y..H)
    for y in range(ground_y, H):
        frac = (y - ground_y) / max(1, H - ground_y)
        r = int(42 * (1 - frac) + 18 * frac)
        g = int(128 * (1 - frac) + 56 * frac)
        b = int(190 * (1 - frac) + 104 * frac)
        draw.line([(0, y), (56, y)], fill=(r, g, b, 255))
    draw.line([(0, ground_y), (56, ground_y)], fill=(154, 219, 248, 255))
    draw.line([(4, ground_y + 3), (22, ground_y + 3)], fill=(200, 239, 255, 190))
    draw.line([(28, ground_y + 6), (48, ground_y + 6)], fill=(154, 219, 248, 170))

    # 3. Grass + Dirt ground (x = 56..W, y = ground_y..H)
    draw.rectangle([56, ground_y, W, H], fill=(122, 78, 48, 255))
    for dy in range(ground_y + 6, H, 5):
        for dx in range(58, W, 7):
            if (dx * 13 + dy * 7) % 5 == 0:
                scene.putpixel((dx, dy), (154, 108, 72, 255))
            elif (dx * 11 + dy * 3) % 7 == 0:
                scene.putpixel((dx, dy), (88, 52, 32, 255))
    draw.rectangle([56, ground_y, W, ground_y + 4], fill=(73, 158, 61, 255))
    draw.rectangle([56, ground_y, W, ground_y + 1], fill=(154, 224, 75, 255))
    draw.line([(56, ground_y + 5), (W, ground_y + 5)], fill=(38, 92, 59, 255))

    # 4. Real Lake Dock (`lake_dock`, 64x48, anchor 48,34) at right bank x = 56 + 12 = 68
    dock_p = ASSETS_DIR / "props" / "lake_dock" / "sheet.png"
    if dock_p.exists():
        dock = Image.open(dock_p).convert("RGBA").crop((0, 0, 64, 48))
        scene.alpha_composite(dock, (68 - 48, ground_y - 34))

    # 5. Obor / Torch at x = 92 (just right of dock!)
    torch_x = 92
    torch_y = ground_y - 16
    draw.rectangle([torch_x - 3, torch_y - 4, torch_x + 3, torch_y + 8], fill=(18, 13, 24, 255))
    draw.rectangle([torch_x - 2, torch_y - 3, torch_x + 2, torch_y + 7], fill=(106, 65, 49, 255))
    draw.rectangle([torch_x - 1, torch_y - 2, torch_x + 1, torch_y + 5], fill=(150, 98, 70, 255))
    draw.rectangle([torch_x - 2, torch_y - 8, torch_x + 2, torch_y - 4], fill=(255, 106, 26, 255))
    draw.rectangle([torch_x - 1, torch_y - 9, torch_x + 1, torch_y - 5], fill=(255, 200, 46, 255))
    scene.putpixel((torch_x, torch_y - 7), (255, 243, 148, 255))

    # 6. NEW BAIT SHOP + FISHERMAN centered at x = 166 (between Obor x=92 and Tempat Makan x=330!)
    scene.alpha_composite(shop_comp, (166 - 56, ground_y - 76))

    # 7. Real Tempat Makan (`npc_dining`, 160x64, anchor 80,60) at x = 330
    dining_p = ASSETS_DIR / "props" / "npc_dining" / "sheet.png"
    if dining_p.exists():
        dining = Image.open(dining_p).convert("RGBA").crop((0, 0, 160, 64))
        scene.alpha_composite(dining, (330 - 80, ground_y - 60))

    # 8. Real Devil player standing cleanly just right of Bait Shop, facing left toward Fisherman!
    devil_p = ASSETS_DIR / "characters" / "devil" / "composite_sheet.png"
    if devil_p.exists():
        devil_raw = Image.open(devil_p).convert("RGBA").crop((0, 0, 128, 128))
        devil_world = devil_raw.resize((88, 88), Image.NEAREST).transpose(Image.FLIP_LEFT_RIGHT)
        # Anchor of 128 is (64, 118) -> at 88x88 anchor is (44, 81)
        scene.alpha_composite(devil_world, (236 - 44, ground_y - 81))

    # Upscale 3x crisp nearest neighbor + clean annotation header bar
    scale = 3
    up = scene.resize((W * scale, H * scale), Image.NEAREST)

    pad = 24
    header_h = 68
    footer_h = 54
    board = Image.new("RGBA", (up.width + pad * 2, up.height + header_h + footer_h + pad), (18, 13, 24, 255))
    bdraw = ImageDraw.Draw(board)
    bdraw.rectangle([pad - 2, header_h - 2, pad + up.width + 1, header_h + up.height + 1], outline=(88, 78, 110, 255), width=2)
    board.alpha_composite(up, (pad, header_h))

    bdraw.text((pad, 14), "BAIT SHOP & FISHERMAN NPC | IN WORLD PLACEMENT MOCKUP (3x NEAREST)", fill=(255, 242, 206, 255))
    bdraw.text((pad, 36), "Urutan Bumi (kiri ke kanan): Danau & Dermaga  >  Obor  >  [BAIT SHOP + FISHERMAN]  >  Devil  >  Tempat Makan", fill=(154, 219, 248, 255))

    labels = [
        (36, "DANAU & DERMAGA", (106, 192, 238, 255)),
        (92, "OBOR", (255, 200, 46, 255)),
        (166, "BAIT SHOP + FISHERMAN", (123, 240, 140, 255)),
        (236, "DEVIL", (230, 130, 150, 255)),
        (330, "TEMPAT MAKAN", (238, 172, 130, 255)),
    ]
    foot_y = header_h + up.height + 14
    for wx, text, col in labels:
        sx = pad + wx * scale
        bdraw.line([(sx, header_h + up.height + 2), (sx, foot_y - 2)], fill=col, width=2)
        tw = len(text) * 6
        tx = max(pad, min(board.width - pad - tw, sx - tw // 2))
        bdraw.text((tx, foot_y + 4), text, fill=col)

    return board


def build_design_sheet(
    shop_backs: list[Image.Image],
    shop_fronts: list[Image.Image],
    fisherman_frames: list[Image.Image],
    shop_comps: list[Image.Image],
) -> Image.Image:
    """Builds a high-clarity sprite & design showcase sheet at 4x + 1x native scale."""
    W, H = 1040, 760
    board = Image.new("RGBA", (W, H), (22, 18, 32, 255))
    d = ImageDraw.Draw(board)

    # Subtle header
    d.rectangle([0, 0, W, 56], fill=(33, 26, 46, 255))
    d.line([(0, 56), (W, 56)], fill=(88, 78, 110, 255), width=2)
    d.text((24, 12), "YGGDRASIL EARTH SANCTUARY | BAIT SHOP & FISHERMAN NPC DESIGN SHEET", fill=(255, 242, 206, 255))
    d.text((24, 32), "Palette: art/palette.json | 1px #120D18 outline | 225 deg lighting | 2.5D layered depth (Back + Fisherman + Front Counter)", fill=(170, 182, 200, 255))

    # Panel 1 (Top Left): Main Composite 4x Hero View
    p1 = (24, 74, 520, 444)
    d.rectangle(p1, fill=(32, 46, 58, 255), outline=(88, 78, 110, 255), width=2)
    d.text((38, 84), "1. BAIT SHOP + FISHERMAN (4x ZOOM, 112x80 NATIVE)", fill=(255, 243, 148, 255))
    hero4x = shop_comps[0].resize((SHOP_W * 4, SHOP_H * 4), Image.NEAREST)
    board.alpha_composite(hero4x, (48, 108))

    # Panel 2 (Top Right): 1x Native Readability + Modular Layer Breakdown (2x)
    p2 = (540, 74, 1016, 444)
    d.rectangle(p2, fill=(32, 46, 58, 255), outline=(88, 78, 110, 255), width=2)
    d.text((554, 84), "2. LAYER BREAKDOWN (2x) & 1x NATIVE SCALE CHECK", fill=(255, 243, 148, 255))

    # Back + Roof 2x
    d.text((554, 108), "Layer A: Back Wall, Roof & Side Props", fill=(170, 182, 200, 255))
    board.alpha_composite(shop_backs[0].resize((SHOP_W * 2, SHOP_H * 2), Image.NEAREST), (554, 124))

    # Front Counter 2x
    d.text((786, 108), "Layer C: Front Counter & Wares", fill=(170, 182, 200, 255))
    board.alpha_composite(shop_fronts[0].resize((SHOP_W * 2, SHOP_H * 2), Image.NEAREST), (786, 124))

    # 1x Native check box
    d.rectangle([554, 300, 1000, 430], fill=(42, 68, 86, 255), outline=(82, 153, 155, 255), width=1)
    d.text((566, 310), "1x NATIVE GAME SCALE (Siluet & teks BAIT tetap terbaca tajam!)", fill=(200, 239, 255, 255))
    board.alpha_composite(shop_comps[0], (584, 336))
    board.alpha_composite(fisherman_frames[4], (730, 358))
    board.alpha_composite(fisherman_frames[9], (800, 358))
    d.text((584, 416), "Shop 112x80", fill=(200, 239, 255, 255))
    d.text((724, 416), "Greet 48x52", fill=(200, 239, 255, 255))
    d.text((796, 416), "Offer Bait", fill=(200, 239, 255, 255))

    # Panel 3 (Bottom Full Width): Fisherman NPC 3 Animations (idle, greet, offer_bait) at 3x
    p3 = (24, 462, 1016, 738)
    d.rectangle(p3, fill=(28, 24, 40, 255), outline=(88, 78, 110, 255), width=2)
    d.text((38, 472), "3. FISHERMAN NPC ANIMATION PREVIEW (3x ZOOM | 48x52 NATIVE, 12 FRAMES)", fill=(255, 243, 148, 255))

    sections = [
        ("IDLE (Hold Rod + Blink)", 0, 36),
        ("GREET (Wave Hand)", 4, 364),
        ("OFFER BAIT (Glow Jar)", 8, 692),
    ]
    for title, start_idx, sx in sections:
        d.text((sx, 496), title, fill=(123, 240, 140, 255))
        # Show 2 key frames large (3x = 144x156) side by side per animation
        f_a = fisherman_frames[start_idx].resize((FISH_W * 3, FISH_H * 3), Image.NEAREST)
        f_b = fisherman_frames[start_idx + 2].resize((FISH_W * 3, FISH_H * 3), Image.NEAREST)
        board.alpha_composite(f_a, (sx, 520))
        board.alpha_composite(f_b, (sx + 150, 520))
        d.text((sx + 48, 686), f"f{start_idx}", fill=(170, 182, 200, 255))
        d.text((sx + 198, 686), f"f{start_idx + 2}", fill=(170, 182, 200, 255))

    d.text((38, 712), "Detail Kios: Atap garis teal & krem + papan kayu BAIT + ember ikan hidup + joran cadangan + tali tambang + lentera gantung + toples cacing & umpan nyala.", fill=(230, 207, 168, 255))
    return board


def build_animated_gif(
    shop_backs: list[Image.Image],
    shop_fronts: list[Image.Image],
    fisherman_frames: list[Image.Image],
) -> list[Image.Image]:
    """Builds a smooth 16-frame 4x GIF cycling Fisherman: idle (8f) -> greet (4f) -> offer_bait (4f) inside Bait Shop."""
    sequence = [0, 1, 2, 3, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11]
    gif_frames: list[Image.Image] = []
    bg_w, bg_h = SHOP_W * 4 + 48, SHOP_H * 4 + 64
    for step, f_idx in enumerate(sequence):
        s_idx = step % 4
        comp = composite_shop_and_fisherman(shop_backs[s_idx], fisherman_frames[f_idx], shop_fronts[s_idx])
        frame = Image.new("RGBA", (bg_w, bg_h), (42, 68, 88, 255))
        fd = ImageDraw.Draw(frame)
        # Cute grass strip beneath the shop
        fd.rectangle([0, bg_h - 32, bg_w, bg_h], fill=(73, 158, 61, 255))
        fd.rectangle([0, bg_h - 32, bg_w, bg_h - 26], fill=(154, 224, 75, 255))
        fd.rectangle([0, bg_h - 14, bg_w, bg_h], fill=(122, 78, 48, 255))
        clip_label = "IDLE" if f_idx < 4 else ("GREET" if f_idx < 8 else "OFFER BAIT")
        fd.text((16, 10), f"BAIT SHOP + FISHERMAN  |  CLIP: {clip_label}", fill=(255, 242, 206, 255))
        frame.alpha_composite(comp.resize((SHOP_W * 4, SHOP_H * 4), Image.NEAREST), (24, 28))
        gif_frames.append(frame)
    return gif_frames


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    pal = load_palette()

    # 1. Generate Fisherman 12 frames (4x3 sheet)
    fisherman_frames: list[Image.Image] = []
    fish_sheet = Image.new("RGBA", (FISH_W * 4, FISH_H * 3), (0, 0, 0, 0))
    for row, clip in enumerate(("idle", "greet", "offer_bait")):
        for col in range(4):
            canvas = draw_fisherman_frame(clip, col)
            img = canvas_to_image(canvas, pal)
            fisherman_frames.append(img)
            fish_sheet.alpha_composite(img, (col * FISH_W, row * FISH_H))
    fish_sheet.save(OUT_DIR / "fisherman_npc_1x_sheet.png")

    # 2. Generate Bait Shop 4 frames (back, front, and composite sheets)
    shop_backs: list[Image.Image] = []
    shop_fronts: list[Image.Image] = []
    shop_comps: list[Image.Image] = []
    shop_sheet = Image.new("RGBA", (SHOP_W * 4, SHOP_H), (0, 0, 0, 0))
    for i in range(4):
        b_cv, f_cv = draw_bait_shop_layers(i)
        b_im = canvas_to_image(b_cv, pal)
        f_im = canvas_to_image(f_cv, pal)
        c_im = composite_shop_and_fisherman(b_im, fisherman_frames[i], f_im)
        shop_backs.append(b_im)
        shop_fronts.append(f_im)
        shop_comps.append(c_im)
        shop_sheet.alpha_composite(c_im, (i * SHOP_W, 0))
    shop_sheet.save(OUT_DIR / "bait_shop_1x_sheet.png")

    # 3. Generate Design Sheet (4x + 2x + 1x breakdown)
    design_sheet = build_design_sheet(shop_backs, shop_fronts, fisherman_frames, shop_comps)
    design_sheet.save(OUT_DIR / "bait_shop_design_sheet.png")

    # 4. Generate In-World Placement Mockup (between Obor and Tempat Makan!)
    in_world = build_in_world_mockup(shop_comps[0], pal)
    in_world.save(OUT_DIR / "bait_shop_in_world_mockup.png")

    # 5. Generate Animated GIF preview (4x nearest)
    gif_frames = build_animated_gif(shop_backs, shop_fronts, fisherman_frames)
    gif_frames[0].save(
        OUT_DIR / "bait_shop_fisherman_anim.gif",
        save_all=True,
        append_images=gif_frames[1:],
        duration=220,
        loop=0,
        disposal=2,
    )

    print("Generated Bait Shop & Fisherman design files in:", OUT_DIR)


if __name__ == "__main__":
    main()
