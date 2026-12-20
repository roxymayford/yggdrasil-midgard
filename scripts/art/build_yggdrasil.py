#!/usr/bin/env python3
"""Generator sprite Pohon Dunia Yggdrasil raksasa (yggdrasil) 192x224, 8 frame (768x448, 4x2).

Mengadaptasi desain ikonik `drawSurfaceYggdrasilTree` dari layar Git Branch Yggdrasil ke dalam
sprite pixel-art deterministik beresolusi tinggi untuk dunia 2D Seven Sins Realm:
- Kanopi kubah agung 4 tingkat berdaun rimbun, notch dedaunan alami, 9 permata konstelasi Nine Realms,
  serta cincin astrolabe kosmik Bifrost halus di belakang mahkota.
- Dahan lengkung berpola kurva Bézier kubik dengan sulur cahaya yang berayun lembut.
- Batang purba lebar berpilin + akar penopang menyebar jauh diapit prasasti runestone & lumut zamrud.
- Relung Inti Benih Dunia (Heart-Seed Crystal) dengan aliran sungai energi Bifrost menyala di batang.
- Pencahayaan 225 deg kiri-atas, outline luar 1 px #120D18 ('k'), alpha biner 0/255, <= 32 warna.
- Frame 0..3: animasi `idle` (ayunan halus daun, sulur, &denyut tenang Inti Benih).
- Frame 4..7: animasi `glow` (saat player dekat: aliran Bifrost menyala terang + partikel kosmik).

Output ke app/src/main/assets/props/yggdrasil/:
- sheet.png (768x448, 4 kolom x 2 baris)
- icon.png (192x224)
- yggdrasil.json (skema atlas karakter/prop v1, anchor 96,220)
"""

from __future__ import annotations

import json
import math
import struct
import zlib
from pathlib import Path

try:
    from PIL import Image  # type: ignore

    HAS_PIL = True
except ImportError:
    Image = None
    HAS_PIL = False

ROOT = Path(__file__).resolve().parents[2]
PALETTE_PATH = ROOT / "art" / "palette.json"
OUT_DIR = ROOT / "app" / "src" / "main" / "assets" / "props" / "yggdrasil"
PREVIEW_PATH = ROOT / "art" / "out" / "yggdrasil_preview.png"

FRAME_W = 192
FRAME_H = 224
COLS = 4
ROWS = 2
TOTAL_FRAMES = COLS * ROWS
SHEET_W = FRAME_W * COLS
SHEET_H = FRAME_H * ROWS

ANCHOR_X = 96
ANCHOR_Y = 220

Point = tuple[int, int]
FPoint = tuple[float, float]
Rgba = tuple[int, int, int, int]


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


def create_canvas(w: int = FRAME_W, h: int = FRAME_H) -> list[list[str | None]]:
    return [[None for _ in range(w)] for _ in range(h)]


def set_px(canvas: list[list[str | None]], x: int, y: int, key: str) -> None:
    if 1 <= x < FRAME_W - 1 and 1 <= y < FRAME_H - 1:
        canvas[y][x] = key


def set_px_unclipped(canvas: list[list[str | None]], x: int, y: int, key: str) -> None:
    if 0 <= x < FRAME_W and 0 <= y < FRAME_H:
        canvas[y][x] = key


def edge_fn(a: Point, b: Point, px: float, py: float) -> float:
    return (px - a[0]) * (b[1] - a[1]) - (py - a[1]) * (b[0] - a[0])


def fill_triangle(
    canvas: list[list[str | None]],
    p0: Point,
    p1: Point,
    p2: Point,
    color_key: str,
) -> None:
    """Meraster segitiga flat-shaded ke grid piksel integer tanpa anti-aliasing."""
    min_x = max(1, min(p0[0], p1[0], p2[0]))
    max_x = min(FRAME_W - 2, max(p0[0], p1[0], p2[0]))
    min_y = max(1, min(p0[1], p1[1], p2[1]))
    max_y = min(FRAME_H - 2, max(p0[1], p1[1], p2[1]))

    area = edge_fn(p0, p1, p2[0], p2[1])
    if area == 0:
        return
    if area < 0:
        p1, p2 = p2, p1

    for y in range(min_y, max_y + 1):
        py = y + 0.5
        for x in range(min_x, max_x + 1):
            px = x + 0.5
            w0 = edge_fn(p1, p2, px, py)
            w1 = edge_fn(p2, p0, px, py)
            w2 = edge_fn(p0, p1, px, py)
            if w0 >= -0.01 and w1 >= -0.01 and w2 >= -0.01:
                canvas[y][x] = color_key


def fill_polygon(
    canvas: list[list[str | None]],
    pts: list[Point],
    color_key: str,
) -> None:
    """Meraster poligon konveks dengan kipas segitiga."""
    if len(pts) < 3:
        return
    anchor = pts[0]
    for i in range(1, len(pts) - 1):
        fill_triangle(canvas, anchor, pts[i], pts[i + 1], color_key)


def fill_disc(
    canvas: list[list[str | None]],
    cx: int,
    cy: int,
    r: float,
    key: str,
) -> None:
    r_ceil = int(math.ceil(r))
    r2 = r * r
    for dy in range(-r_ceil, r_ceil + 1):
        for dx in range(-r_ceil, r_ceil + 1):
            if dx * dx + dy * dy <= r2:
                set_px(canvas, cx + dx, cy + dy, key)


def fill_ellipse(
    canvas: list[list[str | None]],
    cx: int,
    cy: int,
    rx: int,
    ry: int,
    key: str,
) -> None:
    if rx <= 0 or ry <= 0:
        return
    for dy in range(-ry, ry + 1):
        ny = dy / float(ry)
        for dx in range(-rx, rx + 1):
            nx = dx / float(rx)
            if nx * nx + ny * ny <= 1.0:
                set_px(canvas, cx + dx, cy + dy, key)


def draw_pixel_line(
    canvas: list[list[str | None]],
    x0: int,
    y0: int,
    x1: int,
    y1: int,
    key: str,
    thickness: int = 1,
) -> None:
    """Menggambar garis Bresenham deterministik tanpa anti-aliasing."""
    dx = abs(x1 - x0)
    sx = 1 if x0 < x1 else -1
    dy = -abs(y1 - y0)
    sy = 1 if y0 < y1 else -1
    err = dx + dy
    cx, cy = x0, y0
    while True:
        set_px(canvas, cx, cy, key)
        if thickness >= 2:
            set_px(canvas, cx + 1, cy, key)
        if cx == x1 and cy == y1:
            break
        e2 = 2 * err
        if e2 >= dy:
            err += dy
            cx += sx
        if e2 <= dx:
            err += dx
            cy += sy


def draw_diamond(
    canvas: list[list[str | None]],
    cx: int,
    cy: int,
    radius: int,
    border_key: str,
    fill_key: str,
    core_key: str,
) -> None:
    """Menggambar permata konstelasi faset berpusat di (cx, cy)."""
    for dy in range(-radius, radius + 1):
        for dx in range(-radius, radius + 1):
            dist = abs(dx) + abs(dy)
            if dist > radius:
                continue
            if dist == radius:
                col = border_key
            elif dist <= max(0, radius // 2 - 1):
                col = core_key
            else:
                col = fill_key
            set_px(canvas, cx + dx, cy + dy, col)
    # Kilau sorotan kiri-atas
    if radius >= 2:
        set_px(canvas, cx - 1, cy - 1, "w")


def eval_cubic_bezier(
    p0: FPoint, p1: FPoint, p2: FPoint, p3: FPoint, t: float
) -> FPoint:
    u = 1.0 - t
    b0 = u * u * u
    b1 = 3.0 * u * u * t
    b2 = 3.0 * u * t * t
    b3 = t * t * t
    return (
        b0 * p0[0] + b1 * p1[0] + b2 * p2[0] + b3 * p3[0],
        b0 * p0[1] + b1 * p1[1] + b2 * p2[1] + b3 * p3[1],
    )


def draw_curved_bough(
    canvas: list[list[str | None]],
    p0: FPoint,
    c1: FPoint,
    c2: FPoint,
    p1: FPoint,
    start_half_w: float,
    end_half_w: float,
    vein_key: str,
    vein_glow_key: str | None = None,
    steps: int = 36,
) -> None:
    """Meraster dahan lengkung kurva Bézier dengan pencahayaan kulit kayu 225 deg & urat Bifrost."""
    samples: list[tuple[float, float, float]] = []
    for i in range(steps + 1):
        t = i / float(steps)
        x, y = eval_cubic_bezier(p0, c1, c2, p3=p1, t=t)
        hw = start_half_w + (end_half_w - start_half_w) * t
        samples.append((x, y, hw))

    # Pass 1: isi badan dahan (bayangan bawah + highlight atas)
    for x, y, hw in samples:
        ix = round(x)
        iy = round(y)
        r_ceil = int(math.ceil(hw))
        r2 = hw * hw
        for dy in range(-r_ceil, r_ceil + 1):
            for dx in range(-r_ceil, r_ceil + 1):
                if dx * dx + dy * dy <= r2:
                    if dy <= -hw * 0.28:
                        key = "p"
                    elif dy <= hw * 0.22:
                        key = "D"
                    elif dy <= hw * 0.65:
                        key = "d"
                    else:
                        key = "h"
                    set_px(canvas, ix + dx, iy + dy, key)

    # Pass 2: urat cahaya Bifrost mengalir di tengah dahan
    for i in range(2, len(samples) - 2):
        x, y, hw = samples[i]
        if hw < 1.8:
            continue
        k = vein_glow_key if (vein_glow_key and i % 3 == 0) else vein_key
        set_px(canvas, round(x), round(y), k)


def apply_exterior_outline(
    canvas: list[list[str | None]],
    outline_key: str = "k",
) -> None:
    to_mark: list[tuple[int, int]] = []
    for y in range(FRAME_H):
        for x in range(FRAME_W):
            if canvas[y][x] is not None:
                continue
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < FRAME_W and 0 <= ny < FRAME_H and canvas[ny][nx] is not None:
                    to_mark.append((x, y))
                    break
    for x, y in to_mark:
        canvas[y][x] = outline_key


def draw_sculpted_canopy_dome(
    canvas: list[list[str | None]],
    cx: int,
    cy: int,
    rx: int,
    ry: int,
    bright_key: str = "j",
    mid_key: str = "F",
    shade_key: str = "f",
    under_key: str = "T",
    is_crown_apex: bool = False,
) -> None:
    """Menggambar kubah tajuk daun Yggdrasil berlapis 225 deg dengan tepian gerigi organik."""
    for dy in range(-ry, ry + 1):
        ny = dy / float(ry)
        # Bagian bawah kubah sedikit lebih datar & lebar seperti World Tree agung
        row_rx_scale = 1.0 if ny <= 0.35 else max(0.45, 1.0 - (ny - 0.35) * 0.72)
        for dx in range(-rx, rx + 1):
            nx = dx / float(rx * row_rx_scale)
            r2 = nx * nx + ny * ny
            if r2 > 1.0:
                continue
            px = cx + dx
            py = cy + dy

            # Notch daun halus di sisi tepi agar tidak terlihat seperti elips rata
            angle = math.atan2(ny, nx)
            scallop = math.sin(angle * 7.0 + cx * 0.13)
            if r2 > 0.87 and scallop < -0.45:
                continue

            if ny > 0.50:
                col = under_key
            elif nx * 0.8 + ny * 0.9 < -0.28 or (is_crown_apex and ny < -0.35 and nx < 0.35):
                col = bright_key
            elif nx * 0.6 + ny * 0.72 < 0.28:
                col = mid_key
            elif ny > 0.26 or nx > 0.65:
                col = shade_key
            else:
                col = shade_key if (r2 > 0.74 and nx > 0.08) else mid_key

            # Gugus daun kecil halus (bukan garis hatch berulang)
            if col == mid_key and ny < 0.02 and ((px // 2 + py // 2) % 5 == 0) and (px % 3 == 0):
                col = bright_key
            elif col == shade_key and ny > 0.12 and ((px // 2 - py // 2) % 6 == 0) and (py % 2 == 0):
                col = under_key

            set_px(canvas, px, py, col)


def draw_flanking_runestone(
    canvas: list[list[str | None]],
    cx: int,
    base_y: int,
    is_left: bool,
    is_glow: bool,
    pulse_phase: int,
) -> None:
    """Prasasti batu berukir rune Bifrost yang menjaga pangkal akar kiri & kanan."""
    # Badan prasasti batu (9x22 px)
    pts = [
        (cx - 5, base_y),
        (cx - 4, base_y - 17),
        (cx - 1, base_y - 22),
        (cx + 2, base_y - 21),
        (cx + 4, base_y - 16),
        (cx + 5, base_y),
    ]
    fill_polygon(canvas, pts, "u")
    # Sisi kiri-atas terkena cahaya 225 deg
    fill_polygon(
        canvas,
        [(cx - 4, base_y - 1), (cx - 4, base_y - 17), (cx - 1, base_y - 22), (cx, base_y - 1)],
        "g",
    )
    set_px(canvas, cx - 2, base_y - 19, "l")
    set_px(canvas, cx - 3, base_y - 16, "l")
    # Sisi kanan bayangan gelap
    fill_polygon(
        canvas,
        [(cx + 2, base_y - 1), (cx + 2, base_y - 19), (cx + 4, base_y - 15), (cx + 5, base_y)],
        "n",
    )
    # Lumut kecil di dasar batu
    for dx in (-4, -3, -2, 3, 4):
        set_px(canvas, cx + dx, base_y - 1, "F" if dx < 0 else "f")

    # Ukiran rune Bifrost di tengah prasasti
    rune_bright = "X" if (is_glow and pulse_phase % 2 == 0) else ("x" if is_glow else "c")
    rune_soft = "c" if is_glow else "T"
    for dy in range(-14, -5):
        set_px(canvas, cx, base_y + dy, rune_bright)
    if is_left:
        draw_pixel_line(canvas, cx, base_y - 13, cx + 2, base_y - 10, rune_soft)
        draw_pixel_line(canvas, cx, base_y - 9, cx - 2, base_y - 7, rune_soft)
    else:
        draw_pixel_line(canvas, cx, base_y - 13, cx - 2, base_y - 10, rune_soft)
        draw_pixel_line(canvas, cx, base_y - 9, cx + 2, base_y - 7, rune_soft)


def draw_moss_tuft(
    canvas: list[list[str | None]],
    cx: int,
    cy: int,
    rx: int,
    ry: int,
) -> None:
    """Rumpun lumut zamrud tebal pada pangkal bahu akar."""
    fill_ellipse(canvas, cx, cy, rx, ry, "f")
    fill_ellipse(canvas, cx - 1, cy - 1, max(2, rx - 2), max(1, ry - 1), "F")
    fill_ellipse(canvas, cx - rx // 3, cy - max(1, ry // 2), max(1, rx // 2), max(1, ry // 2), "j")


def draw_back_canopy_silhouette(
    canvas: list[list[str | None]],
    sway_x: int,
    sway_y: int,
) -> None:
    """Siluet dasar kanopi terpadu di belakang batang & cabang agar siluet solid tanpa lubang aneh."""
    sx = sway_x // 2
    sy = sway_y // 2
    # Sayap bawah belakang
    draw_sculpted_canopy_dome(canvas, 34 + sx, 106 + sy, 28, 17, "T", "t", "t", "t")
    draw_sculpted_canopy_dome(canvas, 158 + sx, 105 + sy, 28, 17, "T", "t", "t", "t")
    draw_sculpted_canopy_dome(canvas, 68 + sx, 100 + sy, 32, 18, "T", "t", "t", "t")
    draw_sculpted_canopy_dome(canvas, 124 + sx, 100 + sy, 32, 18, "T", "t", "t", "t")
    # Inti belakang tengah
    draw_sculpted_canopy_dome(canvas, 96 + sx, 84 + sy, 52, 28, "T", "t", "t", "t")
    draw_sculpted_canopy_dome(canvas, 96 + sx, 56 + sy, 42, 24, "T", "t", "t", "t")


def draw_concave_root(
    canvas: list[list[str | None]],
    p0: FPoint,
    c1: FPoint,
    c2: FPoint,
    p1: FPoint,
    start_hw: float,
    end_hw: float,
    is_left: bool,
    steps: int = 28,
) -> None:
    """Meraster akar penopang melengkung cekung yang mencengkeram tanah secara organik."""
    for i in range(steps + 1):
        t = i / float(steps)
        x, y = eval_cubic_bezier(p0, c1, c2, p1, t)
        hw = start_hw + (end_hw - start_hw) * t
        ix, iy = round(x), round(y)
        r_ceil = int(math.ceil(hw))
        r2 = hw * hw
        for dy in range(-r_ceil, r_ceil + 1):
            for dx in range(-r_ceil, r_ceil + 1):
                if dx * dx + dy * dy <= r2:
                    if is_left:
                        key = "p" if dy < -hw * 0.2 else ("D" if dy < hw * 0.35 else "d")
                    else:
                        key = "D" if dy < -hw * 0.25 else ("d" if dy < hw * 0.35 else "h")
                    set_px(canvas, ix + dx, iy + dy, key)


def draw_trunk_roots_and_boughs(
    canvas: list[list[str | None]],
    is_glow: bool,
    pulse_phase: int,
) -> None:
    """Batang purba lebar berpilin, dahan lengkung Bézier, akar cekung, & Inti Benih Dunia."""
    cx = ANCHOR_X
    sy = ANCHOR_Y

    # 1. Dahan-dahan raksasa melengkung yang memeluk kanopi (ujungnya masuk rapi di balik daun)
    bough_vein = "X" if is_glow else "T"
    bough_pulse = "w" if (is_glow and pulse_phase % 2 == 0) else ("G" if is_glow else None)

    draw_curved_bough(
        canvas, (cx - 14, sy - 74), (cx - 46, sy - 82), (cx - 68, sy - 98), (cx - 80, sy - 112),
        start_half_w=6.8, end_half_w=2.4, vein_key=bough_vein, vein_glow_key=bough_pulse,
    )
    draw_curved_bough(
        canvas, (cx - 50, sy - 92), (cx - 58, sy - 104), (cx - 64, sy - 114), (cx - 68, sy - 122),
        start_half_w=4.0, end_half_w=1.8, vein_key="G" if is_glow else "T",
    )
    draw_curved_bough(
        canvas, (cx + 14, sy - 74), (cx + 46, sy - 82), (cx + 68, sy - 98), (cx + 80, sy - 112),
        start_half_w=6.8, end_half_w=2.4, vein_key=bough_vein, vein_glow_key=bough_pulse,
    )
    draw_curved_bough(
        canvas, (cx + 50, sy - 92), (cx + 58, sy - 104), (cx + 64, sy - 114), (cx + 68, sy - 122),
        start_half_w=4.0, end_half_w=1.8, vein_key="G" if is_glow else "T",
    )
    draw_curved_bough(
        canvas, (cx - 10, sy - 98), (cx - 32, sy - 114), (cx - 50, sy - 130), (cx - 62, sy - 144),
        start_half_w=5.5, end_half_w=2.0, vein_key=bough_vein,
    )
    draw_curved_bough(
        canvas, (cx + 10, sy - 98), (cx + 32, sy - 114), (cx + 50, sy - 130), (cx + 62, sy - 144),
        start_half_w=5.5, end_half_w=2.0, vein_key=bough_vein,
    )
    draw_curved_bough(
        canvas, (cx - 5, sy - 108), (cx - 16, sy - 128), (cx - 24, sy - 144), (cx - 28, sy - 156),
        start_half_w=4.4, end_half_w=1.8, vein_key="Y" if is_glow else "T",
    )
    draw_curved_bough(
        canvas, (cx + 5, sy - 108), (cx + 16, sy - 128), (cx + 24, sy - 144), (cx + 28, sy - 156),
        start_half_w=4.4, end_half_w=1.8, vein_key="Y" if is_glow else "T",
    )

    # 2. Akar penopang melengkung cekung bercabang (siluet pohon kuno sejati, bukan segitiga rata)
    # Akar kiri jauh & akar kiri tengah
    draw_concave_root(
        canvas, (cx - 19, sy - 38), (cx - 24, sy - 16), (cx - 42, sy - 6), (cx - 68, sy),
        start_hw=8.5, end_hw=2.2, is_left=True,
    )
    draw_concave_root(
        canvas, (cx - 14, sy - 24), (cx - 20, sy - 10), (cx - 28, sy - 3), (cx - 42, sy + 1),
        start_hw=6.2, end_hw=2.2, is_left=True,
    )
    # Akar kanan jauh & akar kanan tengah
    draw_concave_root(
        canvas, (cx + 19, sy - 38), (cx + 24, sy - 16), (cx + 42, sy - 6), (cx + 68, sy),
        start_hw=8.5, end_hw=2.2, is_left=False,
    )
    draw_concave_root(
        canvas, (cx + 14, sy - 24), (cx + 20, sy - 10), (cx + 28, sy - 3), (cx + 42, sy + 1),
        start_hw=6.2, end_hw=2.2, is_left=False,
    )
    # Akar tunggang tengah
    fill_polygon(canvas, [(cx - 10, sy - 24), (cx + 10, sy - 24), (cx + 12, sy + 2), (cx - 12, sy + 2)], "d")
    fill_polygon(canvas, [(cx - 10, sy - 24), (cx + 2, sy - 24), (cx + 2, sy + 2), (cx - 11, sy + 2)], "D")

    # 3. Batang utama lebar berpilin (y = sy-116 .. sy-6)
    fill_polygon(canvas, [(cx - 28, sy - 116), (cx - 8, sy - 116), (cx - 10, sy - 6), (cx - 24, sy - 6)], "p")
    fill_polygon(canvas, [(cx - 8, sy - 116), (cx + 8, sy - 116), (cx + 10, sy - 6), (cx - 10, sy - 6)], "D")
    fill_polygon(canvas, [(cx + 8, sy - 116), (cx + 28, sy - 116), (cx + 24, sy - 6), (cx + 10, sy - 6)], "d")
    fill_polygon(canvas, [(cx + 20, sy - 110), (cx + 28, sy - 98), (cx + 26, sy - 6), (cx + 18, sy - 6)], "h")

    # Flare bahu atas menyatu mulus ke cabang kiri/kanan di balik kanopi
    fill_triangle(canvas, (cx - 34, sy - 116), (cx - 18, sy - 96), (cx - 22, sy - 74), "p")
    fill_triangle(canvas, (cx + 34, sy - 116), (cx + 22, sy - 74), (cx + 18, sy - 96), "h")

    # Urat kulit kayu berpilin diagonal khas pohon purba ribuan tahun
    fill_polygon(canvas, [(cx - 22, sy - 102), (cx - 14, sy - 104), (cx + 6, sy - 46), (cx - 4, sy - 44)], "p")
    fill_polygon(canvas, [(cx - 6, sy - 104), (cx + 4, sy - 102), (cx - 14, sy - 42), (cx - 22, sy - 46)], "D")
    fill_polygon(canvas, [(cx + 8, sy - 102), (cx + 20, sy - 98), (cx + 8, sy - 38), (cx - 2, sy - 42)], "h")
    fill_triangle(canvas, (cx - 22, sy - 48), (cx - 12, sy - 34), (cx - 22, sy - 14), "D")
    fill_triangle(canvas, (cx + 12, sy - 58), (cx + 23, sy - 44), (cx + 14, sy - 20), "h")
    draw_pixel_line(canvas, cx - 18, sy - 96, cx - 18, sy - 58, "D")
    draw_pixel_line(canvas, cx + 16, sy - 92, cx + 18, sy - 54, "h")

    # 4. Prasasti runestone penjaga & rumpun lumut zamrud di kiri/kanan akar
    draw_flanking_runestone(canvas, cx - 77, sy + 1, is_left=True, is_glow=is_glow, pulse_phase=pulse_phase)
    draw_flanking_runestone(canvas, cx + 77, sy + 1, is_left=False, is_glow=is_glow, pulse_phase=pulse_phase)
    draw_moss_tuft(canvas, cx - 48, sy - 4, rx=9, ry=4)
    draw_moss_tuft(canvas, cx - 26, sy - 12, rx=7, ry=3)
    draw_moss_tuft(canvas, cx + 26, sy - 12, rx=7, ry=3)
    draw_moss_tuft(canvas, cx + 48, sy - 4, rx=9, ry=4)

    # 5. Relung Jantung Pohon Dunia & Aliran Sungai Energi Bifrost
    niche_top = sy - 74
    niche_bot = sy - 26
    fill_polygon(
        canvas,
        [(cx, niche_top), (cx + 10, niche_top + 13), (cx + 11, niche_bot), (cx - 11, niche_bot), (cx - 10, niche_top + 13)],
        "k",
    )
    fill_polygon(
        canvas,
        [(cx, niche_top + 3), (cx + 7, niche_top + 14), (cx + 8, niche_bot - 2), (cx - 8, niche_bot - 2), (cx - 7, niche_top + 14)],
        "t",
    )

    # Sungai energi vertikal di balik relung & menyusup halus masuk ke dahan atas (y = sy-94 .. sy-2)
    for ry in range(sy - 96, sy - 2):
        set_px(canvas, cx - 2, ry, "t")
        set_px(canvas, cx + 2, ry, "t")
        if is_glow:
            river_c = "q" if ((ry + pulse_phase * 5) % 8 < 2) else ("X" if pulse_phase % 2 == 0 else "G")
        else:
            river_c = "x" if ((ry + pulse_phase * 4) % 10 < 2) else "c"
        set_px(canvas, cx - 1, ry, "T" if not is_glow else "c")
        set_px(canvas, cx, ry, river_c)
        set_px(canvas, cx + 1, ry, "T" if not is_glow else "c")

    # Ujung aliran energi melengkung lembut ke kanan/kiri masuk dahan utama
    vein_c = "X" if is_glow else "c"
    draw_pixel_line(canvas, cx - 2, sy - 92, cx - 16, sy - 86, vein_c)
    draw_pixel_line(canvas, cx + 2, sy - 92, cx + 16, sy - 86, vein_c)

    # Denyut energi naik sepanjang sungai batang
    pulse_y = (sy - 10) - ((pulse_phase * 17) % 68)
    pulse_col = "w" if is_glow else "G"
    for dy in range(-3, 4):
        set_px(canvas, cx, pulse_y + dy, pulse_col)
    set_px(canvas, cx - 1, pulse_y, "X")
    set_px(canvas, cx + 1, pulse_y, "X")

    if is_glow:
        draw_concave_root(
            canvas, (cx - 10, sy - 8), (cx - 24, sy - 4), (cx - 42, sy - 2), (cx - 58, sy - 1),
            start_hw=1.2, end_hw=0.8, is_left=True, steps=18,
        )
        draw_pixel_line(canvas, cx - 6, sy - 8, cx - 54, sy - 1, "X")
        draw_pixel_line(canvas, cx + 6, sy - 8, cx + 54, sy - 1, "G")

    # Kristal Inti Benih Dunia (Heart-Seed Crystal) di dalam relung
    gem_y = sy - 48
    draw_diamond(
        canvas,
        cx,
        gem_y,
        radius=6,
        border_key="k",
        fill_key="X" if is_glow else "x",
        core_key="Y" if (is_glow or pulse_phase % 2 == 0) else "y",
    )
    draw_diamond(
        canvas,
        cx,
        gem_y,
        radius=3,
        border_key="Y" if is_glow else "y",
        fill_key="w" if is_glow else "Y",
        core_key="w",
    )


def draw_canopy_and_vines(
    canvas: list[list[str | None]],
    sway_x: int,
    sway_y: int,
    is_glow: bool,
    pulse_phase: int,
) -> None:
    """Kanopi kubah 4-tingkat agung, sulur cahaya, & 9 Permata Konstelasi Nine Realms."""
    cx = ANCHOR_X
    sy = ANCHOR_Y
    sx = sway_x
    sy_off = sway_y

    # 1. Sulur cahaya menggantung tepat dari bawah dahan lebar (tidak pernah mengambang di udara)
    vine_specs = [
        # (x_offset, top_y, length)
        (-72, sy - 102, 16),
        (-56, sy - 90, 20),
        (-42, sy - 82, 14),
        (42, sy - 82, 14),
        (56, sy - 90, 20),
        (72, sy - 102, 16),
    ]
    for idx, (vx_off, top_y, length) in enumerate(vine_specs):
        vx_base = cx + vx_off
        bend_dir = 1 if (idx % 2 == 0) else -1
        for step in range(length):
            sway_step = (sx * step) // max(1, length) + (bend_dir if step > length * 0.65 and pulse_phase % 2 == 1 else 0)
            col = "c" if (is_glow and step % 4 == 0) else "T"
            set_px(canvas, vx_base + sway_step, top_y + step, col)
        tip_x = vx_base + sx
        tip_y = top_y + length
        dew = ("w" if (pulse_phase + idx) % 2 == 0 else "G") if is_glow else ("Y" if (idx + pulse_phase) % 2 == 0 else "x")
        set_px(canvas, tip_x, tip_y, dew)
        set_px(canvas, tip_x, tip_y + 1, "c" if not is_glow else "X")

    # 2. Tingkat 1: Sayap daun lebar memayungi Bumi kiri & kanan
    wing_sx = sx // 2
    draw_sculpted_canopy_dome(canvas, cx - 64 + wing_sx, sy - 114 + sy_off, 25, 13, "j", "F", "f", "T")
    draw_sculpted_canopy_dome(canvas, cx + 64 + wing_sx, sy - 115 + sy_off, 25, 13, "j", "F", "f", "T")
    draw_sculpted_canopy_dome(canvas, cx - 36 + wing_sx, sy - 120 + sy_off, 25, 14, "j", "F", "f", "T")
    draw_sculpted_canopy_dome(canvas, cx + 36 + wing_sx, sy - 121 + sy_off, 25, 14, "j", "F", "f", "T")
    draw_sculpted_canopy_dome(canvas, cx + wing_sx, sy - 118 + sy_off, 28, 14, "F", "F", "f", "t")

    # 3. Tingkat 2: Teras tajuk tengah megah & rimbun
    mid_sx = sx
    draw_sculpted_canopy_dome(canvas, cx - 44 + mid_sx, sy - 144 + sy_off, 29, 16, "j", "F", "f", "T")
    draw_sculpted_canopy_dome(canvas, cx + 44 + mid_sx, sy - 143 + sy_off, 29, 16, "j", "F", "f", "T")
    draw_sculpted_canopy_dome(canvas, cx + mid_sx, sy - 140 + sy_off, 36, 19, "j", "F", "f", "T")

    # 4. Tingkat 3: Bahu mahkota atas (saling tumpang-tindih mulus)
    hi_sx = sx
    draw_sculpted_canopy_dome(canvas, cx - 23 + hi_sx, sy - 170 + sy_off, 29, 15, "j", "F", "f", "T")
    draw_sculpted_canopy_dome(canvas, cx + 23 + hi_sx, sy - 169 + sy_off, 29, 15, "j", "F", "f", "T")

    # 5. Tingkat 4: Kubah agung puncak mahkota Yggdrasil
    draw_sculpted_canopy_dome(canvas, cx + hi_sx, sy - 190 + sy_off, 35, 18, "j", "F", "f", "T", is_crown_apex=True)

    # Aksen ranting gelap yang mengintip alami di balik lapisan daun tengah
    draw_pixel_line(canvas, cx - 36 + mid_sx, sy - 134 + sy_off, cx - 24 + mid_sx, sy - 136 + sy_off, "h", thickness=2)
    draw_pixel_line(canvas, cx + 24 + mid_sx, sy - 135 + sy_off, cx + 36 + mid_sx, sy - 133 + sy_off, "h", thickness=2)

    # Sorotan emas-limau halus di puncak kiri daun
    for hx, hy in (
        (cx - 18 + hi_sx, sy - 201 + sy_off),
        (cx - 17 + hi_sx, sy - 202 + sy_off),
        (cx - 8 + hi_sx, sy - 205 + sy_off),
        (cx - 50 + mid_sx, sy - 154 + sy_off),
        (cx - 72 + wing_sx, sy - 123 + sy_off),
    ):
        set_px(canvas, hx, hy, "G" if is_glow else "Y")

    # 6. 9 Permata Konstelasi Nine Realms pada tajuk (Asgard emas-putih di puncak + 8 realm)
    gems = [
        (cx + hi_sx, sy - 192 + sy_off, 4, "y", "Y", "w"),         # Asgard (puncak)
        (cx - 26 + hi_sx, sy - 170 + sy_off, 3, "Z", "X", "q"),    # Vanaheim
        (cx + 26 + hi_sx, sy - 169 + sy_off, 3, "T", "G", "w"),    # Alfheim
        (cx - 44 + mid_sx, sy - 144 + sy_off, 3, "a", "v", "w"),   # Jotunheim
        (cx + mid_sx, sy - 140 + sy_off, 3, "z", "x", "Y"),        # Midgard (jantung tajuk)
        (cx + 44 + mid_sx, sy - 143 + sy_off, 3, "R", "o", "Y"),   # Muspelheim
        (cx - 66 + wing_sx, sy - 114 + sy_off, 3, "z", "X", "q"),  # Niflheim
        (cx - 36 + wing_sx, sy - 120 + sy_off, 2, "D", "y", "Y"),  # Svartalfheim
        (cx + 66 + wing_sx, sy - 115 + sy_off, 3, "T", "c", "X"),  # Helheim
    ]
    for idx, (gx, gy, gr, border_k, fill_k, core_k) in enumerate(gems):
        twinkle_core = "w" if (is_glow or (idx + pulse_phase) % 3 == 0) else core_k
        draw_diamond(canvas, gx, gy, gr, "k" if is_glow else border_k, fill_k, twinkle_core)
        # Halo tipis saat glow
        if is_glow and gr >= 3:
            for dx, dy in ((-gr, 0), (gr, 0), (0, -gr), (0, gr)):
                set_px(canvas, gx + dx, gy + dy, "Y" if idx == 0 else fill_k)


def draw_cosmic_halo_and_sparkles(
    canvas: list[list[str | None]],
    is_glow: bool,
    pulse_phase: int,
) -> None:
    """Lingkaran astrolabe Bifrost halus di sekeliling mahkota (digambar setelah outline)."""
    halo_cx = ANCHOR_X
    halo_cy = 72
    rx_outer = 88.0
    ry_outer = 64.0
    segments = 24
    rot_step = pulse_phase * 0.14

    for i in range(segments):
        if i % 2 == 1:
            continue
        a0 = rot_step + (i / float(segments)) * 2.0 * math.pi
        a1 = rot_step + ((i + 0.58) / float(segments)) * 2.0 * math.pi
        substeps = 6
        for s in range(substeps + 1):
            ang = a0 + (a1 - a0) * (s / float(substeps))
            px = round(halo_cx + math.cos(ang) * rx_outer)
            py = round(halo_cy + math.sin(ang) * ry_outer)
            if 2 <= px < FRAME_W - 2 and 2 <= py < FRAME_H - 2 and canvas[py][px] is None:
                canvas[py][px] = "X" if (is_glow or i % 4 == 0) else "x"

    # Cincin dalam emas halus (titik konstelasi)
    for i in range(12):
        ang = -rot_step * 0.7 + (i / 12.0) * 2.0 * math.pi
        px = round(halo_cx + math.cos(ang) * (rx_outer - 8.0))
        py = round(halo_cy + math.sin(ang) * (ry_outer - 6.0))
        if 2 <= px < FRAME_W - 2 and 2 <= py < FRAME_H - 2 and canvas[py][px] is None:
            canvas[py][px] = "Y" if (is_glow or i % 2 == 0) else "y"

    # Partikel kosmik melayang di sekeliling pohon (lebih ramai saat glow)
    idle_sparks = [
        (18, 56 - (pulse_phase % 2), "x"),
        (174, 58 - ((pulse_phase + 1) % 2), "Y"),
        (96, 5 - (pulse_phase % 2), "Y" if pulse_phase % 2 == 0 else "X"),
        (36, 152 + (pulse_phase % 2), "G"),
        (156, 154 + ((pulse_phase + 1) % 2), "x"),
    ]
    glow_sparks = [
        (12, 82 - (pulse_phase % 2), "G"),
        (180, 82 - ((pulse_phase + 1) % 2), "X"),
        (46, 22 + (pulse_phase % 2), "w"),
        (146, 22 + ((pulse_phase + 1) % 2), "Y"),
        (26, 186 - (pulse_phase % 3), "X"),
        (166, 186 - ((pulse_phase + 1) % 3), "G"),
        (82, 134 - (pulse_phase % 4), "w"),
        (110, 140 - ((pulse_phase + 2) % 4), "G"),
    ]
    all_sparks = idle_sparks + (glow_sparks if is_glow else [])
    for sx, sy, key in all_sparks:
        if 1 <= sx < FRAME_W - 1 and 1 <= sy < FRAME_H - 1 and canvas[sy][sx] is None:
            canvas[sy][sx] = key


def render_frame_pixels(frame_idx: int, palette: dict[str, Rgba]) -> list[list[Rgba]]:
    canvas = create_canvas()
    is_glow = frame_idx >= 4
    phase = frame_idx % 4

    sway_x = -1 if phase == 1 else (1 if phase == 3 else 0)
    sway_y = -1 if phase in (1, 2) else 0

    draw_back_canopy_silhouette(canvas, sway_x=sway_x, sway_y=sway_y)
    draw_trunk_roots_and_boughs(canvas, is_glow=is_glow, pulse_phase=phase)
    draw_canopy_and_vines(canvas, sway_x=sway_x, sway_y=sway_y, is_glow=is_glow, pulse_phase=phase)
    apply_exterior_outline(canvas, outline_key="k")
    draw_cosmic_halo_and_sparkles(canvas, is_glow=is_glow, pulse_phase=phase)

    transparent: Rgba = (0, 0, 0, 0)
    return [
        [palette[canvas[y][x]] if canvas[y][x] is not None else transparent for x in range(FRAME_W)]
        for y in range(FRAME_H)
    ]


def write_rgba_png(path: Path, width: int, height: int, rows: list[list[Rgba]]) -> None:
    """Menulis PNG RGBA 8-bit deterministik."""
    if HAS_PIL:
        img = Image.new("RGBA", (width, height), (0, 0, 0, 0))
        px = img.load()
        for y in range(height):
            row = rows[y]
            for x in range(width):
                px[x, y] = row[x]
        img.save(path)
        return

    raw = bytearray()
    for y in range(height):
        raw.append(0)
        for r, g, b, a in rows[y]:
            raw.extend((r, g, b, a))

    def chunk(tag: bytes, data: bytes) -> bytes:
        body = tag + data
        crc = zlib.crc32(body) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + body + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    idat = zlib.compress(bytes(raw), level=9)
    png_bytes = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b"")
    path.write_bytes(png_bytes)


def build_metadata() -> dict:
    return {
        "schemaVersion": 1,
        "id": "yggdrasil",
        "image": "sheet.png",
        "frameWidth": FRAME_W,
        "frameHeight": FRAME_H,
        "columns": COLS,
        "anchor": {"x": ANCHOR_X, "y": ANCHOR_Y},
        "animations": {
            "idle": {
                "frames": [0, 1, 2, 3],
                "durationsMs": [320, 320, 320, 320],
                "fps": 3.1,
                "loop": True,
            },
            "glow": {
                "frames": [4, 5, 6, 7],
                "durationsMs": [170, 170, 170, 170],
                "fps": 5.9,
                "loop": True,
            },
        },
        "wearables": [],
    }


def build_preview_rows(frames: list[list[list[Rgba]]]) -> tuple[int, int, list[list[Rgba]]]:
    scale = 1
    cell_w = FRAME_W * scale
    cell_h = FRAME_H * scale
    out_w = cell_w * COLS
    out_h = cell_h * ROWS
    tile = 16
    c_a: Rgba = (38, 30, 52, 255)
    c_b: Rgba = (28, 22, 40, 255)
    out: list[list[Rgba]] = [
        [c_a if ((x // tile + y // tile) % 2 == 0) else c_b for x in range(out_w)]
        for y in range(out_h)
    ]

    for idx, frame in enumerate(frames):
        col = idx % COLS
        row = idx // COLS
        ox = col * cell_w
        oy = row * cell_h
        for fy in range(FRAME_H):
            for fx in range(FRAME_W):
                rgba = frame[fy][fx]
                if rgba[3] == 0:
                    continue
                out[oy + fy][ox + fx] = rgba
    return out_w, out_h, out


def validate_frames(frames: list[list[list[Rgba]]]) -> tuple[int, bool]:
    unique_opaque: set[Rgba] = set()
    binary_alpha = True
    for frame in frames:
        for row in frame:
            for rgba in row:
                a = rgba[3]
                if a not in (0, 255):
                    binary_alpha = False
                if a == 255:
                    unique_opaque.add(rgba)
    return len(unique_opaque), binary_alpha


def main() -> int:
    palette = load_palette()
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    PREVIEW_PATH.parent.mkdir(parents=True, exist_ok=True)

    frames: list[list[list[Rgba]]] = [render_frame_pixels(idx, palette) for idx in range(TOTAL_FRAMES)]
    color_count, binary_alpha = validate_frames(frames)
    if not binary_alpha:
        raise RuntimeError("Alpha harus biner (0/255)")
    if color_count > 32:
        raise RuntimeError(f"Jumlah warna unik ({color_count}) melebihi batas <= 32 warna")

    sheet_rows: list[list[Rgba]] = [[(0, 0, 0, 0) for _ in range(SHEET_W)] for _ in range(SHEET_H)]
    for idx, frame in enumerate(frames):
        col = idx % COLS
        row = idx // COLS
        ox = col * FRAME_W
        oy = row * FRAME_H
        for fy in range(FRAME_H):
            for fx in range(FRAME_W):
                sheet_rows[oy + fy][ox + fx] = frame[fy][fx]

    write_rgba_png(OUT_DIR / "sheet.png", SHEET_W, SHEET_H, sheet_rows)
    write_rgba_png(OUT_DIR / "icon.png", FRAME_W, FRAME_H, frames[0])
    (OUT_DIR / "yggdrasil.json").write_text(
        json.dumps(build_metadata(), indent=2) + "\n",
        encoding="utf-8",
    )
    pw, ph, preview_rows = build_preview_rows(frames)
    write_rgba_png(PREVIEW_PATH, pw, ph, preview_rows)
    print(
        f"Generated yggdrasil ({SHEET_W}x{SHEET_H}, {TOTAL_FRAMES} frames, "
        f"{color_count} colors, binary_alpha={binary_alpha}) in {OUT_DIR}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
