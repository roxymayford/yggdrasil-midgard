#!/usr/bin/env python3
"""Deterministic 2.5D pixel-art generator for Robotic Sun & Robotic Moon.

Outputs runtime atlas assets into app/src/main/assets/props/:
  - celestial_sun/{celestial_sun.json, sheet.png, icon.png}   (256x64, 4x 64x64)
  - celestial_moon/{celestial_moon.json, sheet.png, icon.png} (256x64, 4x 64x64)

Outputs preview & design showcase sheets into art/out/ and
/home/ubuntu/roxterm-outbox/yggdrasil/:
  - robotic-sun-closeup.png (256x256)
  - robotic-moon-closeup.png (256x256)
  - robotic-celestial-design-sheet.png (592x456 RGBA)
"""

from __future__ import annotations

import json
import math
import os
import pathlib
from typing import Any

from PIL import Image

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
PALETTE_PATH = REPO_ROOT / "art" / "palette.json"
PROPS_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "props"
ART_OUT_DIR = REPO_ROOT / "art" / "out"
OUTBOX_DIR = pathlib.Path("/home/ubuntu/roxterm-outbox/yggdrasil")

FRAME_W = 64
FRAME_H = 64
NUM_FRAMES = 4
GRID_COLS = 4

Canvas = list[list[str | None]]
Rgba = tuple[int, int, int, int]


def load_palette() -> dict[str, Rgba]:
    raw = json.loads(PALETTE_PATH.read_text(encoding="utf-8"))["palette"]
    pal: dict[str, Rgba] = {}
    for sym, hex_str in raw.items():
        h = hex_str.lstrip("#")
        pal[sym] = (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255)
    return pal


def create_canvas(w: int = FRAME_W, h: int = FRAME_H) -> Canvas:
    return [[None for _ in range(w)] for _ in range(h)]


def set_px(canvas: Canvas, x: int, y: int, key: str | None) -> None:
    if key is None:
        return
    h = len(canvas)
    w = len(canvas[0])
    if 1 <= x < w - 1 and 1 <= y < h - 1:
        canvas[y][x] = key


def get_px(canvas: Canvas, x: int, y: int) -> str | None:
    h = len(canvas)
    w = len(canvas[0])
    if 0 <= x < w and 0 <= y < h:
        return canvas[y][x]
    return None


def fill_ellipse(canvas: Canvas, cx: int, cy: int, rx: int, ry: int, key: str) -> None:
    if rx <= 0 or ry <= 0:
        set_px(canvas, cx, cy, key)
        return
    for dy in range(-ry, ry + 1):
        for dx in range(-rx, rx + 1):
            if (dx * dx) / (rx * rx + 0.15) + (dy * dy) / (ry * ry + 0.15) <= 1.0:
                set_px(canvas, cx + dx, cy + dy, key)


def fill_shaded_sphere(
    canvas: Canvas,
    cx: float,
    cy: float,
    rx: float,
    ry: float,
    dark: str,
    shadow: str,
    mid: str,
    lit: str,
    spec: str | None = None,
    rim: str | None = None,
    light_dx: float = -0.46,
    light_dy: float = -0.46,
) -> None:
    """Fills a 3D volumetrically shaded sphere/ellipsoid lit from upper-left (225 deg)."""
    irx = int(math.ceil(rx)) + 1
    iry = int(math.ceil(ry)) + 1
    icx = int(round(cx))
    icy = int(round(cy))
    for dy in range(-iry, iry + 1):
        for dx in range(-irx, irx + 1):
            px_x = icx + dx
            px_y = icy + dy
            ux = dx / rx
            uy = dy / ry
            d2 = ux * ux + uy * uy
            if d2 > 1.02:
                continue
            ld = (ux - light_dx) ** 2 + (uy - light_dy) ** 2
            # Subtle cool/warm rim bounce on bottom-right terminator edge
            if rim is not None and d2 > 0.72 and ux > 0.25 and uy > 0.20:
                col = rim
            elif spec is not None and ld < 0.10:
                col = spec
            elif ld < 0.36:
                col = lit
            elif ld < 0.98:
                col = mid
            elif ld < 1.68:
                col = shadow
            else:
                col = dark
            set_px(canvas, px_x, px_y, col)


def apply_exterior_outline(
    canvas: Canvas,
    outline_key: str = "k",
    protected: set[tuple[int, int]] | None = None,
) -> None:
    skip = protected or set()
    h = len(canvas)
    w = len(canvas[0])
    to_mark: list[tuple[int, int]] = []
    for y in range(h):
        for x in range(w):
            if canvas[y][x] is not None:
                continue
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < w and 0 <= ny < h:
                    nb = canvas[ny][nx]
                    if nb is not None and (nx, ny) not in skip:
                        to_mark.append((x, y))
                        break
    for x, y in to_mark:
        canvas[y][x] = outline_key


def composite_layer(
    dst: Canvas,
    part: Canvas,
    outline_key: str | None = "k",
    protected: set[tuple[int, int]] | None = None,
) -> None:
    if outline_key is not None:
        apply_exterior_outline(part, outline_key, protected=protected)
    h = len(dst)
    w = len(dst[0])
    for y in range(h):
        src_row = part[y]
        dst_row = dst[y]
        for x in range(w):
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
    h = len(dst)
    w = len(dst[0])
    for y in range(h):
        src_row = occluder[y]
        ty = y + dy
        if not (0 <= ty < h):
            continue
        dst_row = dst[ty]
        for x in range(w):
            val = src_row[x]
            if val is None or val == "k":
                continue
            tx = x + dx
            if 0 <= tx < w:
                cur = dst_row[tx]
                if cur in shadow_map:
                    dst_row[tx] = shadow_map[cur]


def fill_polygon_2d(
    canvas: Canvas,
    pts: list[tuple[float, float]],
    color_fn,
) -> None:
    """Scanline rasterizer for small crisp pixel polygons."""
    xs = [p[0] for p in pts]
    ys = [p[1] for p in pts]
    min_x = max(1, int(math.floor(min(xs))) - 1)
    max_x = min(FRAME_W - 2, int(math.ceil(max(xs))) + 1)
    min_y = max(1, int(math.floor(min(ys))) - 1)
    max_y = min(FRAME_H - 2, int(math.ceil(max(ys))) + 1)
    n = len(pts)
    for py in range(min_y, max_y + 1):
        cy = py + 0.5
        for px_x in range(min_x, max_x + 1):
            cx = px_x + 0.5
            inside = False
            j = n - 1
            for i in range(n):
                xi, yi = pts[i]
                xj, yj = pts[j]
                if ((yi > cy) != (yj > cy)) and (cx < (xj - xi) * (cy - yi) / (yj - yi + 1e-12) + xi):
                    inside = not inside
                j = i
            if inside:
                set_px(canvas, px_x, py, color_fn(px_x, py))


# ============================================================================
# 1. ROBOTIC SUN (Clockwork Brass-Gold Sphere + Rotating Gear Ring & Blades)
# ============================================================================

def render_sun_frame(frame_idx: int) -> Canvas:
    canvas = create_canvas()
    phase = frame_idx % NUM_FRAMES
    rot_rad = phase * (math.pi / 8.0)  # 0, 22.5, 45, 67.5 deg -> 90 deg seamless cycle!

    cx, cy = 31.5, 31.5

    # Layer 1: Extruded 2.5D Clockwork Back Gear Ring + 8 Rotating Beveled Solar Blades
    back = create_canvas()
    back_prot: set[tuple[int, int]] = set()

    # Back thickness / depth bevel (shifted +1.5px toward bottom-right for 2.5D extrusion)
    for idx in range(8):
        ang = rot_rad + idx * (math.pi / 4.0)
        is_primary = (idx % 2 == 0)
        r_in = 14.0
        r_out = 29.0 if is_primary else 22.8
        half_base = 0.20 if is_primary else 0.22
        perp_x = -math.sin(ang)
        perp_y = math.cos(ang)
        cos_a = math.cos(ang)
        sin_a = math.sin(ang)

        # Tilted slightly in 3/4 (y compressed slightly 0.95x)
        def proj(rx: float, ry: float, off_x: float = 0.0, off_y: float = 0.0) -> tuple[float, float]:
            return (cx - 0.5 + rx + off_x, cy + ry * 0.95 + off_y)

        tip = proj(r_out * cos_a, r_out * sin_a)
        base_l = proj(r_in * math.cos(ang - half_base), r_in * math.sin(ang - half_base))
        base_r = proj(r_in * math.cos(ang + half_base), r_in * math.sin(ang + half_base))
        mid_r = r_in + (r_out - r_in) * 0.48
        mid_w = 2.1 if is_primary else 1.8
        flank_l = proj(mid_r * cos_a - perp_x * mid_w, mid_r * sin_a - perp_y * mid_w)
        flank_r = proj(mid_r * cos_a + perp_x * mid_w, mid_r * sin_a + perp_y * mid_w)

        # Extruded dark bronze underside (+1px X, +1.3px Y)
        depth_poly = [
            (tip[0] + 1.0, tip[1] + 1.3),
            (flank_l[0] + 1.0, flank_l[1] + 1.3),
            (base_l[0] + 1.0, base_l[1] + 1.3),
            (base_r[0] + 1.0, base_r[1] + 1.3),
            (flank_r[0] + 1.0, flank_r[1] + 1.3),
        ]
        fill_polygon_2d(back, depth_poly, lambda _x, _y: "d")

        # Main beveled solar blade: upper-left stays solar gold/white, shadowed side warm amber-gold
        def blade_col(px_x: int, py_y: int, a=ang, pri=is_primary) -> str:
            vx = px_x + 0.5 - cx
            vy = py_y + 0.5 - cy
            side = vx * (-math.sin(a)) + vy * math.cos(a)
            light_dot = (vx * (-0.707) + vy * (-0.707)) / max(1.0, math.hypot(vx, vy))
            dist = math.hypot(vx, vy)
            if pri:
                if dist > 25.0 and light_dot > -0.25:
                    return "w"
                if (side * (-math.sin(a + 0.78)) > 0) or light_dot > 0.05:
                    return "Y" if dist > 18.5 else "y"
                return "y" if light_dot > -0.45 else "o"
            else:
                if light_dot > 0.1:
                    return "y"
                return "o" if dist > 18.0 else "D"

        blade_poly = [tip, flank_l, base_l, base_r, flank_r]
        fill_polygon_2d(back, blade_poly, blade_col)

    # Outer notched brass gear ring (16 teeth rotating smoothly with phase!)
    gear_spin = phase * (math.pi / 8.0)
    for py in range(10, 54):
        for px_x in range(10, 54):
            dx = px_x + 0.5 - (cx - 0.5)
            dy = (py + 0.5 - cy) / 0.95
            dist = math.hypot(dx, dy)
            ang = math.atan2(dy, dx)
            tooth = math.cos((ang - gear_spin) * 8.0) > 0.25
            r_outer = 20.4 if tooth else 18.5
            if 14.5 <= dist <= r_outer:
                ld = (dx * (-0.707) + dy * (-0.707)) / max(1.0, dist)
                if dist > r_outer - 1.3 and ld > 0.15:
                    col = "Y"
                elif ld > 0.0:
                    col = "y"
                elif ld > -0.48:
                    col = "o" if dist > 18.8 else "D"
                else:
                    col = "D" if dist > 18.8 else "d"
                set_px(back, px_x, py, col)

    composite_layer(canvas, back, "k", protected=back_prot)

    # Layer 2: 2.5D Shaded Mechanical Brass-Gold Sun Sphere + 3/4 Armor Seams & Vents
    sphere = create_canvas()
    fill_shaded_sphere(
        sphere,
        cx=31.0,
        cy=31.5,
        rx=14.6,
        ry=13.8,
        dark="h",
        shadow="d",
        mid="D",
        lit="y",
        spec="Y",
        rim="o",
    )

    # Specular white glint on top-left armor plate
    for gx, gy in ((23, 21), (24, 21), (22, 22), (23, 22)):
        set_px(sphere, gx, gy, "w")

    # 3/4 Vertical Armor Meridian Seam shifted +2px right (x ~ 33) + Horizontal Belt Seam
    for sy in range(19, 45):
        curve_x = int(round(33 + 1.5 * math.sin((sy - 19) * math.pi / 26.0)))
        if (sy - 31) ** 2 / 180.0 + (curve_x - 31) ** 2 / 200.0 < 0.88:
            set_px(sphere, curve_x, sy, "d")
            set_px(sphere, curve_x - 1, sy, "p")

    for sx in range(18, 45):
        curve_y = int(round(33 + 1.4 * math.cos((sx - 18) * math.pi / 26.0)))
        if (sx - 31) ** 2 / 195.0 + (curve_y - 31) ** 2 / 185.0 < 0.90:
            set_px(sphere, sx, curve_y, "h" if sx > 33 else "d")
            set_px(sphere, sx, curve_y - 1, "Y" if sx < 32 else "p")

    # 4 Brass dome rivets near armor corners
    for rx, ry, rc in ((24, 26, "w"), (39, 25, "p"), (24, 38, "p"), (38, 38, "D")):
        set_px(sphere, rx, ry, rc)

    # Dual mechanical side cooling vents (left-cheek bright magma glow, right-cheek recessed shadow)
    for vy in (29, 31, 33):
        set_px(sphere, 20, vy, "k")
        set_px(sphere, 21, vy, "o" if (vy + phase * 2) % 4 == 1 else "R")
        set_px(sphere, 22, vy, "y")
        set_px(sphere, 42, vy, "k")
        set_px(sphere, 43, vy, "R" if phase % 2 == 0 else "r")

    # Mechanical upper brow crown vent / solar crest
    for bx in range(28, 37):
        set_px(sphere, bx, 19, "g" if bx < 33 else "u")
        set_px(sphere, bx, 20, "l" if bx < 32 else "g")

    apply_cast_shadow(canvas, sphere, 2, 2, {"y": "D", "Y": "y", "D": "d", "d": "h"})
    composite_layer(canvas, sphere, "k")

    # Layer 3: Protruding 3/4 Plasma Furnace Optic Lens & Stepped Steel Bezel (cx=33)
    optic = create_canvas()
    ocx, ocy = 33, 31
    # Outer metallic gunmetal bezel ring (bevel shaded)
    fill_shaded_sphere(
        optic,
        cx=ocx,
        cy=ocy,
        rx=6.8,
        ry=6.4,
        dark="n",
        shadow="u",
        mid="g",
        lit="l",
        spec="w",
    )
    # 4 bezel bolts
    for bx, by, bc in ((28, 27, "w"), (38, 27, "l"), (28, 35, "g"), (38, 35, "n")):
        set_px(optic, bx, by, bc)

    # Recessed dark lens socket
    fill_ellipse(optic, ocx + 1, ocy, 4, 4, "k")
    # Glowing solar plasma eye inside cavity, pulsing across frames 0..3
    for dy in range(-3, 4):
        for dx in range(-3, 4):
            d2 = dx * dx + dy * dy
            if d2 <= 10:
                if d2 <= 2:
                    c = "w" if (phase in (1, 2) or (dx <= 0 and dy <= 0)) else "Y"
                elif d2 <= 5:
                    c = "Y" if phase % 2 == 0 else "y"
                else:
                    c = "o" if dy < 2 else "e"
                set_px(optic, ocx + 1 + dx, ocy + dy, c)
    # Specular glass catchlight & vertical cybernetic slit
    set_px(optic, ocx, ocy - 2, "w")
    set_px(optic, ocx + 1, ocy - 2, "w")
    if phase % 2 == 0:
        set_px(optic, ocx + 1, ocy, "Y")
        set_px(optic, ocx + 2, ocy, "w")

    apply_cast_shadow(canvas, optic, 1, 2, {"y": "D", "Y": "y", "D": "d", "p": "D", "l": "g"})
    composite_layer(canvas, optic, "k")
    return canvas


# ============================================================================
# 2. ROBOTIC MOON (3/4 Silver-Indigo Sphere + Craters + Tilted Astrolabe Ring)
# ============================================================================

def _moon_ring_pos(theta: float, cx: float = 31.5, cy: float = 31.5) -> tuple[float, float, float]:
    """Tilted (-26 deg) 3/4 elliptical orbital astrolabe ring position & depth z."""
    rx = 26.5
    ry = 9.8
    tilt = -0.45  # -25.8 deg
    lx = rx * math.cos(theta)
    ly = ry * math.sin(theta)
    cos_t = math.cos(tilt)
    sin_t = math.sin(tilt)
    px = cx + lx * cos_t - ly * sin_t
    py = cy + lx * sin_t + ly * cos_t
    depth = math.sin(theta)  # >0 = front arc (in front of moon), <0 = back arc
    return px, py, depth


def render_moon_frame(frame_idx: int) -> Canvas:
    canvas = create_canvas()
    phase = frame_idx % NUM_FRAMES
    rot_dial = phase * (math.pi / 8.0)  # +22.5 deg per frame -> 90 deg seamless cycle
    sat_base = 0.42 + phase * (math.pi / 4.0)  # 45 deg/step -> 2 symmetric sats swap cleanly!

    cx, cy = 31.5, 31.5

    # Layer 1: Back Notched Astrolabe Gear Rim + Back Half of Tilted Gyro Ring + Back Micro-Satellite
    back = create_canvas()
    back_prot: set[tuple[int, int]] = set()

    # Subtle rotating outer clockwork astrolabe dial collar behind moon (r = 16.5..19.2)
    for py in range(11, 53):
        for px_x in range(11, 53):
            dx = px_x + 0.5 - (cx - 0.5)
            dy = (py + 0.5 - cy) / 0.94
            dist = math.hypot(dx, dy)
            ang = math.atan2(dy, dx)
            notch = math.cos((ang - rot_dial) * 8.0) > 0.32
            r_out = 19.3 if notch else 17.3
            if 14.2 <= dist <= r_out:
                ld = (dx * (-0.707) + dy * (-0.707)) / max(1.0, dist)
                if notch and dist > 17.8:
                    col = "q" if ld > 0.1 else ("Z" if ld > -0.35 else "a")
                elif ld > 0.1:
                    col = "l"
                elif ld > -0.4:
                    col = "g"
                else:
                    col = "u"
                set_px(back, px_x, py, col)

    # Back half of tilted elliptical orbital ring (depth <= 0)
    steps = 160
    for i in range(steps):
        theta = (i / steps) * 2.0 * math.pi
        rx, ry, depth = _moon_ring_pos(theta, cx, cy)
        if depth <= 0.08:
            ix, iy = int(round(rx)), int(round(ry))
            is_tick = (i % 10 == 0)
            col = "X" if is_tick else ("u" if depth < -0.4 else "g")
            set_px(back, ix, iy, col)
            set_px(back, ix, iy + 1, "n")

    # Micro-satellites orbiting behind moon when depth < 0
    for s_off in (0.0, math.pi):
        mx, my, mdepth = _moon_ring_pos(sat_base + s_off, cx, cy)
        if mdepth < 0.0:
            sx, sy = int(round(mx)), int(round(my))
            fill_shaded_sphere(back, sx, sy, 2.6, 2.6, "n", "u", "g", lit="l", spec="q")
            set_px(back, sx, sy, "X")

    composite_layer(canvas, back, "k", protected=back_prot)

    # Layer 2: 2.5D Shaded Mechanical Silver-Indigo Moon Sphere + Armor Craters + Sensor Optic
    sphere = create_canvas()
    fill_shaded_sphere(
        sphere,
        cx=31.0,
        cy=31.5,
        rx=14.4,
        ry=13.6,
        dark="C",
        shadow="n",
        mid="u",
        lit="g",
        spec="l",
        rim="a",
    )

    # Crescent armored plating highlight on lit upper-left face (2.5D moon crescent sheen)
    for dy in range(-13, 14):
        for dx in range(-14, 15):
            px_x = 31 + dx
            py_y = 31 + dy
            if get_px(sphere, px_x, py_y) is None:
                continue
            ux = dx / 14.4
            uy = dy / 13.6
            # Stepped crescent illumination mask shifted top-left
            crescent_val = ux * (-0.72) + uy * (-0.52)
            if crescent_val > 0.36:
                set_px(sphere, px_x, py_y, "w" if (crescent_val > 0.65 and dx < -5) else "l")
            elif crescent_val > 0.05:
                set_px(sphere, px_x, py_y, "l" if uy < 0.1 else "g")
            elif crescent_val < -0.58:
                set_px(sphere, px_x, py_y, "C" if uy > 0.1 else "n")

    # 3/4 Shifted Armored Meridian Seam & Telemetry Band (cx = 33)
    for sy in range(19, 44):
        cx_s = int(round(33 + 1.8 * math.sin((sy - 19) * math.pi / 25.0)))
        if (sy - 31) ** 2 / 170.0 + (cx_s - 31) ** 2 / 195.0 < 0.88:
            set_px(sphere, cx_s, sy, "n")
            set_px(sphere, cx_s - 1, sy, "l" if sy < 30 else "g")

    # 3 Recessed Mechanical Riveted Craters (bevel dish + lit rim, bukan blok hitam padat)
    # Kawah kiri atas (lit face)
    fill_ellipse(sphere, 24, 24, 3, 3, "g")
    fill_ellipse(sphere, 24, 24, 2, 2, "u")
    fill_ellipse(sphere, 23, 23, 1, 1, "n")
    set_px(sphere, 25, 25, "l")
    set_px(sphere, 26, 25, "w")
    set_px(sphere, 24, 24, "X" if phase % 2 == 0 else "Z")

    # Kawah kiri bawah (mid terminator)
    fill_ellipse(sphere, 26, 38, 3, 3, "u")
    fill_ellipse(sphere, 26, 38, 2, 2, "n")
    set_px(sphere, 25, 37, "k")
    set_px(sphere, 27, 39, "g")
    set_px(sphere, 28, 39, "l")
    set_px(sphere, 26, 38, "Z" if phase % 2 == 1 else "c")

    # Kawah kanan redup (shadow face, foreshortened)
    fill_ellipse(sphere, 39, 36, 2, 2, "n")
    set_px(sphere, 38, 35, "k")
    set_px(sphere, 40, 37, "g")
    set_px(sphere, 39, 36, "z")

    # Telemetry indicator LEDs along upper-left & equator rim
    set_px(sphere, 21, 31, "X" if phase in (0, 1) else "c")
    set_px(sphere, 22, 31, "w" if phase == 0 else "Z")
    set_px(sphere, 39, 24, "x" if phase in (2, 3) else "z")

    apply_cast_shadow(canvas, sphere, 2, 2, {"w": "l", "l": "g", "g": "u", "u": "n"})
    composite_layer(canvas, sphere, "k")

    # Layer 2b: Protruding 3/4 Robotic Crescent/Astrolabe Sensor Optic (dipisah outline 1px!)
    optic = create_canvas()
    ocx, ocy = 33, 30
    fill_shaded_sphere(optic, ocx, ocy, 5.2, 5.0, "n", "u", "g", "l", spec="w")
    fill_ellipse(optic, ocx + 1, ocy, 3, 3, "k")
    for dy in range(-2, 3):
        for dx in range(-2, 3):
            if dx * dx + dy * dy <= 5:
                if dx == 0 and dy == 0:
                    c = "w" if phase % 2 == 0 else "q"
                elif dy == (phase - 1 if phase < 3 else 0):
                    c = "q"
                elif dy <= 0:
                    c = "X"
                else:
                    c = "Z"
                set_px(optic, ocx + 1 + dx, ocy + dy, c)
    set_px(optic, ocx, ocy - 1, "w")
    apply_cast_shadow(canvas, optic, 1, 2, {"w": "l", "l": "g", "g": "u", "u": "n"})
    composite_layer(canvas, optic, "k")

    # Layer 3: Foreground Half of Tilted Astrolabe Ring + Front Orbiting Micro-Satellite
    front = create_canvas()
    front_prot: set[tuple[int, int]] = set()
    for i in range(steps):
        theta = (i / steps) * 2.0 * math.pi
        rx, ry, depth = _moon_ring_pos(theta, cx, cy)
        if depth > -0.02:
            ix, iy = int(round(rx)), int(round(ry))
            is_tick = ((i + phase * 5) % 15 == 0)
            if is_tick:
                set_px(front, ix, iy, "q")
                set_px(front, ix, iy + 1, "Z")
            else:
                set_px(front, ix, iy, "w" if rx < cx else "l")
                set_px(front, ix, iy + 1, "g" if rx < cx else "u")

    # Orbiting foreground micro-satellite + subtle cyan thruster spark
    for s_off in (0.0, math.pi):
        mx, my, mdepth = _moon_ring_pos(sat_base + s_off, cx, cy)
        if mdepth >= 0.0:
            sx, sy = int(round(mx)), int(round(my))
            fill_shaded_sphere(front, sx, sy, 3.0, 3.0, "n", "u", "l", lit="w", spec="w")
            set_px(front, sx, sy, "q" if phase % 2 == 0 else "X")
            # Tiny trailing glow dot behind orbiting satellite along ring direction
            tx, ty, _ = _moon_ring_pos(sat_base + s_off - 0.19, cx, cy)
            txi, tyi = int(round(tx)), int(round(ty))
            if 2 <= txi < FRAME_W - 2 and 2 <= tyi < FRAME_H - 2:
                set_px(front, txi, tyi, "X")
                front_prot.add((txi, tyi))

    apply_cast_shadow(canvas, front, 1, 2, {"w": "l", "l": "g", "g": "u", "u": "n"})
    composite_layer(canvas, front, "k", protected=front_prot)
    return canvas


# ============================================================================
# EXPORT & SHOWCASE BUILDER
# ============================================================================

def canvas_to_image(canvas: Canvas, pal: dict[str, Rgba]) -> Image.Image:
    h = len(canvas)
    w = len(canvas[0])
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = img.load()
    for y in range(h):
        for x in range(w):
            sym = canvas[y][x]
            if sym is not None:
                px[x, y] = pal[sym]
    return img


def make_checkerboard(w: int, h: int, cell: int = 8) -> Image.Image:
    img = Image.new("RGBA", (w, h), (18, 13, 24, 255))
    px = img.load()
    c1 = (24, 19, 36, 255)
    c2 = (34, 27, 50, 255)
    for y in range(h):
        for x in range(w):
            px[x, y] = c1 if ((x // cell + y // cell) % 2 == 0) else c2
    return img


def export_celestial_prop(
    prop_id: str,
    renderer,
    pal: dict[str, Rgba],
) -> tuple[Image.Image, Image.Image, Image.Image]:
    frames = [canvas_to_image(renderer(i), pal) for i in range(NUM_FRAMES)]
    sheet = Image.new("RGBA", (FRAME_W * GRID_COLS, FRAME_H), (0, 0, 0, 0))
    for i, f in enumerate(frames):
        sheet.paste(f, (i * FRAME_W, 0))
    icon = frames[0].copy()

    # Validate binary alpha & color budget <= 32
    colors: set[Rgba] = set()
    px = sheet.load()
    for y in range(sheet.height):
        for x in range(sheet.width):
            rgba = px[x, y]
            if rgba[3] not in (0, 255):
                raise AssertionError(f"{prop_id}: non-binary alpha {rgba[3]} at ({x},{y})")
            if rgba[3] == 255:
                colors.add(rgba)
    if len(colors) > 32:
        raise AssertionError(f"{prop_id}: too many opaque colors ({len(colors)} > 32)")

    prop_dir = PROPS_DIR / prop_id
    prop_dir.mkdir(parents=True, exist_ok=True)
    sheet.save(prop_dir / "sheet.png", format="PNG")
    icon.save(prop_dir / "icon.png", format="PNG")

    manifest = {
        "schemaVersion": 1,
        "id": prop_id,
        "image": "sheet.png",
        "frameWidth": FRAME_W,
        "frameHeight": FRAME_H,
        "columns": GRID_COLS,
        "anchor": {"x": FRAME_W // 2, "y": FRAME_H // 2},
        "animations": {
            "idle": {
                "frames": [0, 1, 2, 3],
                "durationsMs": [240, 240, 240, 240],
                "fps": 4.2,
                "loop": True,
            }
        },
        "wearables": [],
    }
    (prop_dir / f"{prop_id}.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8"
    )

    ART_OUT_DIR.mkdir(parents=True, exist_ok=True)
    preview_bg = make_checkerboard(sheet.width * 2, sheet.height * 2, cell=12)
    preview_sheet = sheet.resize((sheet.width * 2, sheet.height * 2), Image.Resampling.NEAREST)
    preview_bg.alpha_composite(preview_sheet)
    preview_bg.save(ART_OUT_DIR / f"preview_{prop_id}.png", format="PNG")

    print(
        f"Generated {prop_id} ({sheet.width}x{sheet.height}, {NUM_FRAMES} frames, "
        f"{len(colors)} opaque colors, binary_alpha=True)"
    )
    return icon, sheet, preview_bg


def build_design_showcase(
    sun_icon: Image.Image,
    sun_sheet: Image.Image,
    moon_icon: Image.Image,
    moon_sheet: Image.Image,
) -> Image.Image:
    """Combines 4x closeups + 2x 4-frame strips for both celestial bots cleanly."""
    pad = 16
    closeup_sz = 256
    strip_w = sun_sheet.width * 2  # 512
    strip_h = sun_sheet.height * 2  # 128
    # Layout: top row = 2 closeups side-by-side (256 + 16 + 256 = 528)
    #         row 2 = Sun 4-frame strip (512x128)
    #         row 3 = Moon 4-frame strip (512x128)
    total_w = strip_w + pad * 2  # 544
    total_h = pad + closeup_sz + pad + strip_h + pad + strip_h + pad  # 576
    bg = make_checkerboard(total_w, total_h, cell=16)

    sun_4x = sun_icon.resize((closeup_sz, closeup_sz), Image.Resampling.NEAREST)
    moon_4x = moon_icon.resize((closeup_sz, closeup_sz), Image.Resampling.NEAREST)
    bg.alpha_composite(sun_4x, (pad, pad))
    bg.alpha_composite(moon_4x, (pad + closeup_sz, pad))

    sun_2x = sun_sheet.resize((strip_w, strip_h), Image.Resampling.NEAREST)
    moon_2x = moon_sheet.resize((strip_w, strip_h), Image.Resampling.NEAREST)
    bg.alpha_composite(sun_2x, (pad, pad + closeup_sz + pad))
    bg.alpha_composite(moon_2x, (pad, pad + closeup_sz + pad + strip_h + pad))
    return bg


def main() -> int:
    pal = load_palette()
    sun_icon, sun_sheet, _ = export_celestial_prop("celestial_sun", render_sun_frame, pal)
    moon_icon, moon_sheet, _ = export_celestial_prop("celestial_moon", render_moon_frame, pal)

    OUTBOX_DIR.mkdir(parents=True, exist_ok=True)
    os.chmod(OUTBOX_DIR, 0o700)

    sun_closeup = sun_icon.resize((256, 256), Image.Resampling.NEAREST)
    moon_closeup = moon_icon.resize((256, 256), Image.Resampling.NEAREST)
    showcase = build_design_showcase(sun_icon, sun_sheet, moon_icon, moon_sheet)

    out_files = {
        OUTBOX_DIR / "robotic-sun-closeup.png": sun_closeup,
        OUTBOX_DIR / "robotic-moon-closeup.png": moon_closeup,
        OUTBOX_DIR / "robotic-celestial-design-sheet.png": showcase,
    }
    for path, img in out_files.items():
        img.save(path, format="PNG")
        os.chmod(path, 0o600)
        print(f"Exported {path} ({img.width}x{img.height}, mode={img.mode}, perms=0600)")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
