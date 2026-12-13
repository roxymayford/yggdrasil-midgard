#!/usr/bin/env python3
"""Generator deterministik sprite pixel-art 2.5D (perspektif 3/4) untuk Sin Bots
(Gluttony, Wrath, Envy, Lust, Pride) mengikuti lembaran referensi desain pengguna
(48x48, 12 frame, 384x96, anchor 24,46).

Seluruh ke-5 Sin Bot baru digambar dalam perspektif 2.5D 3/4 menghadap depan-kanan:
- Pemisahan kedalaman berlapis (`composite_layer`) dengan garis tinta pemisah internal 1 px ('k')
- Posisi kaki berjenjang (`staggered ground depth`: kaki belakang 1-2 px lebih tinggi & gelap)
- Bayangan jatuh (`apply_cast_shadow`) di bawah kepala, bahu, dan tumpang-tindih lengan
- Shading volumetrik bola/silinder 3D (`fill_shaded_sphere`, `fill_shaded_cylinder`) dengan cahaya 225 deg

Menggunakan palet kanonik art/palette.json (<= 32 warna unik per bot; Lust menambah ramp
hue-shifted rose-pink lokal tanpa mengubah art/palette.json), outline 1 px #120D18 ('k'),
alpha biner (0/255).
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
ASSETS_CHAR_DIR = ROOT / "app" / "src" / "main" / "assets" / "characters"
PREVIEW_DIR = ROOT / "art" / "out"

FRAME_W = 48
FRAME_H = 48
COLS = 8
ROWS = 2
TOTAL_FRAMES = 12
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


def draw_pixel_line(canvas: Canvas, x0: int, y0: int, x1: int, y1: int, key: str, thick: int = 1) -> None:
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
        if cx == x1 and cy == y1:
            break
        e2 = 2 * err
        if e2 >= dy:
            err += dy
            cx += sx
        if e2 <= dx:
            err += dx
            cy += sy


def put_ascii(canvas: Canvas, rows: list[str], ox: int, oy: int) -> None:
    for dy, line in enumerate(rows):
        for dx, ch in enumerate(line):
            if ch in (".", " "):
                continue
            set_px(canvas, ox + dx, oy + dy, ch)


def apply_exterior_outline(canvas: Canvas, outline_key: str = "k", protected: set[tuple[int, int]] | None = None) -> None:
    skip = protected or set()
    to_mark: list[tuple[int, int]] = []
    for y in range(FRAME_H):
        for x in range(FRAME_W):
            if canvas[y][x] is not None:
                continue
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < FRAME_W and 0 <= ny < FRAME_H:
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
    """Menggabungkan layer kedalaman 2.5D ke canvas tujuan dengan outline pemisah 1px antar-bagian."""
    if outline_key is not None:
        apply_exterior_outline(part, outline_key, protected=protected)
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
    """Menerapkan bayangan jatuh terarah (225 deg) dari objek depan ke permukaan layer di belakangnya."""
    for y in range(FRAME_H):
        src_row = occluder[y]
        ty = y + dy
        if not (0 <= ty < FRAME_H):
            continue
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
    light_dx: float = -0.48,
    light_dy: float = -0.48,
) -> None:
    """Mengisi elips dengan shading bola 3D volumetrik dari arah kiri-atas 225 derajat."""
    if rx <= 0 or ry <= 0:
        return
    lz_dir = 0.73
    len_l = math.sqrt(light_dx * light_dx + light_dy * light_dy + lz_dir * lz_dir)
    lx = light_dx / len_l
    ly = light_dy / len_l
    lz = lz_dir / len_l

    for dy in range(-ry, ry + 1):
        ny = dy / float(ry)
        for dx in range(-rx, rx + 1):
            nx = dx / float(rx)
            r2 = nx * nx + ny * ny
            if r2 > 1.0:
                continue
            nz = math.sqrt(max(0.0, 1.0 - r2))
            ndotl = nx * lx + ny * ly + nz * lz
            if spec is not None and ndotl > 0.94 and nx < 0.05 and ny < 0.05:
                key = spec
            elif ndotl > 0.71:
                key = lit
            elif ndotl > 0.34:
                key = mid
            elif rim is not None and nz < 0.42 and nx > 0.42 and ny > -0.1:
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
    """Mengisi bentuk silinder 3D bervolume (lengan, tungkai, pipa, tabung)."""
    span_x = max(1, x1 - x0)
    span_y = max(1, y1 - y0)
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            if vertical:
                u = (x - x0) / float(span_x)
                if spec is not None and u <= 0.25 and y <= y0 + 1:
                    key = spec
                elif u <= 0.35:
                    key = lit
                elif u <= 0.72 and y < y1:
                    key = mid
                else:
                    key = shadow
            else:
                v = (y - y0) / float(span_y)
                if spec is not None and v <= 0.25 and x <= x0 + 2:
                    key = spec
                elif v <= 0.36:
                    key = lit
                elif v <= 0.72 and x < x1:
                    key = mid
                else:
                    key = shadow
            set_px(canvas, x, y, key)


def draw_3d_tread(
    canvas: Canvas,
    x0: int,
    y0: int,
    w: int,
    h: int,
    roll_phase: int,
    is_near: bool,
) -> None:
    """Menggambar roda tank treads 2.5D dengan dinding samping beroda & sisi depan melengkung."""
    x1 = x0 + w - 1
    y1 = y0 + h - 1
    body_c = "u" if is_near else "n"
    dark_c = "n" if is_near else "k"
    bevel_c = "g" if is_near else "u"
    front_c = "D" if is_near else "d"

    # Sabuk rantai utama & sisi depan miring (memperlihatkan kedalaman samping vs depan)
    fill_rect(canvas, x0 + 1, y0, x1 - 1, y1, dark_c)
    fill_rect(canvas, x0, y0 + 1, x1, y1 - 1, body_c)
    # Sorotan rusuk atas rantai
    fill_rect(canvas, x0 + 1, y0, x1 - 2, y0 + 1, bevel_c)
    # Sisi bevel depan-kanan (menunjukkan sisi depan treads dalam 3/4)
    fill_rect(canvas, x1 - 2, y0 + 1, x1, y1 - 1, front_c)
    set_px(canvas, x1 - 1, y0 + 2, "p" if is_near else "D")

    # Roda bogie berputar pada dinding samping kiri-tengah
    shift = roll_phase % 2
    wheel_xs = [x0 + 2 + shift, x0 + 5 + shift]
    if w >= 10:
        wheel_xs.append(x0 + 8)
    for wx in wheel_xs:
        if x0 < wx < x1 - 2:
            set_px(canvas, wx, y0 + 2, "l" if is_near else "g")
            set_px(canvas, wx, y0 + 3, "D" if is_near else "d")
            set_px(canvas, wx, y1 - 1, "g" if is_near else "u")
    # Celah gerigi rantai di dasar
    for tx in range(x0 + 1 + shift, x1, 2):
        set_px(canvas, tx, y1, "d" if is_near else "n")


def draw_popped_gear(canvas: Canvas, cx: int, cy: int) -> None:
    """Roda gigi kecil terlepas saat animasi DAMAGE / HIT."""
    put_ascii(
        canvas,
        [
            ".g.",
            "glg",
            ".g.",
        ],
        cx - 1,
        cy - 1,
    )


def draw_smoke_puff(canvas: Canvas, x: int, y: int, phase: int, flame_mode: bool = False, tilt_dir: int = 0) -> None:
    if flame_mode:
        if tilt_dir < 0:
            rows = [
                "u...",
                ".no.",
                ".oYo" if phase % 2 == 0 else ".ywy",
                "..Ro",
            ]
            put_ascii(canvas, rows, x - 3, y - 3)
        elif tilt_dir > 0:
            rows = [
                "...u",
                ".on.",
                "oYo." if phase % 2 == 0 else "ywy.",
                "oR..",
            ]
            put_ascii(canvas, rows, x, y - 3)
        else:
            put_ascii(canvas, [".u.", "uou" if phase % 2 == 0 else ".y.", "oYo", "Ror"], x - 1, y - 3)
    else:
        put_ascii(
            canvas,
            [
                ".l." if phase % 2 == 0 else "..l",
                "ugl",
                ".u.",
            ],
            x - 1,
            y - 2,
        )


# ============================================================================
# 1. GLUTTONY ROBOT - 2.5D 3/4 (Ref: 20261212-034459_76c0.jpg)
# ============================================================================

def draw_gluttony_fork(canvas: Canvas, hx: int, hy: int, tilted: bool = False) -> None:
    """Garpu raksasa 4-cabang miring 3/4 di tangan belakang Gluttony."""
    if tilted:
        draw_pixel_line(canvas, hx, hy + 6, hx + 3, hy - 8, "d")
        draw_pixel_line(canvas, hx + 1, hy + 6, hx + 4, hy - 8, "D")
        set_px(canvas, hx + 2, hy - 2, "p")
        tx, ty = hx, hy - 13
    else:
        draw_pixel_line(canvas, hx, hy + 7, hx + 1, hy - 7, "d")
        draw_pixel_line(canvas, hx + 1, hy + 7, hx + 2, hy - 7, "D")
        set_px(canvas, hx + 1, hy, "p")
        tx, ty = hx - 1, hy - 12

    fill_rect(canvas, tx, ty + 4, tx + 6, ty + 5, "D")
    fill_rect(canvas, tx + 1, ty + 4, tx + 5, ty + 4, "g")
    for prong_dx in (0, 2, 4, 6):
        set_px(canvas, tx + prong_dx, ty, "l" if prong_dx < 4 else "g")
        set_px(canvas, tx + prong_dx, ty + 1, "l" if prong_dx < 3 else "p")
        set_px(canvas, tx + prong_dx, ty + 2, "g")
        set_px(canvas, tx + prong_dx, ty + 3, "d")


def render_gluttony_frame(frame_idx: int) -> Canvas:
    canvas = create_canvas()
    phase = frame_idx % 4

    # Frame 11: Defeat / Disconnected (2.5D 3/4 duduk lesu di atas roda treads)
    if frame_idx == 11:
        back = create_canvas()
        draw_3d_tread(back, 27, 38, 11, 5, 0, is_near=False)
        fill_shaded_cylinder(back, 29, 34, 33, 39, "t", "T", "c")
        fill_shaded_cylinder(back, 34, 29, 38, 37, "t", "T", "c")
        fill_rect(back, 35, 36, 39, 39, "d")
        # Cerobong belakang dingin + asap tipis
        draw_pixel_line(back, 29, 24, 32, 20, "n", thick=2)
        draw_pixel_line(back, 15, 25, 13, 19, "u", thick=2)
        draw_smoke_puff(back, 13, 16, 0, flame_mode=False)
        composite_layer(canvas, back, "k")

        torso = create_canvas()
        fill_shaded_sphere(torso, 24, 34, 11, 8, "t", "T", "c", spec="l")
        fill_ellipse(torso, 26, 35, 5, 4, "k")
        fill_ellipse(torso, 26, 35, 4, 3, "n")
        for gx in (23, 25, 27, 29):
            fill_rect(torso, gx, 33, gx, 37, "u")
        set_px(torso, 25, 36, "r")
        composite_layer(canvas, torso, "k")

        near_tread = create_canvas()
        draw_3d_tread(near_tread, 10, 39, 12, 6, 0, is_near=True)
        fill_shaded_cylinder(near_tread, 13, 35, 17, 40, "t", "T", "c")
        composite_layer(canvas, near_tread, "k")

        head = create_canvas()
        fill_shaded_sphere(head, 25, 24, 5, 4, "t", "T", "c", spec="l")
        fill_rect(head, 24, 22, 28, 25, "k")
        fill_rect(head, 25, 23, 27, 24, "u")
        set_px(head, 26, 23, "r")
        apply_cast_shadow(canvas, head, 1, 2, {"c": "T", "T": "t"})
        composite_layer(canvas, head, "k")

        near_arm = create_canvas()
        fill_shaded_sphere(near_arm, 14, 27, 3, 2, "t", "T", "c")
        fill_shaded_cylinder(near_arm, 9, 29, 13, 36, "t", "T", "c")
        fill_rect(near_arm, 8, 36, 12, 39, "D")
        apply_cast_shadow(canvas, near_arm, 1, 1, {"c": "T", "T": "t"})
        composite_layer(canvas, near_arm, "k")
        return canvas

    bob_y = 0
    ox = 0
    mouth_mode = "hero_maw"
    chimney_flame = False
    roll_phase = 0

    if frame_idx in (0, 1):
        bob_y = 1 if frame_idx == 1 else 0
        mouth_mode = "hero_maw"
        chimney_flame = (frame_idx == 0)
        roll_phase = frame_idx
    elif frame_idx in (2, 3, 4, 5):
        w = frame_idx - 2
        bob_y = -1 if w in (1, 2) else 0
        mouth_mode = "roar"
        chimney_flame = True
        roll_phase = w
    elif frame_idx in (6, 7):
        bob_y = -1 if frame_idx == 7 else 0
        mouth_mode = "grate"
        chimney_flame = False
    elif frame_idx in (8, 9, 10):
        ox = -1 if frame_idx == 8 else (1 if frame_idx == 10 else 0)
        bob_y = -1
        mouth_mode = "hit"
        chimney_flame = True

    by = bob_y
    fx_protected: set[tuple[int, int]] = set()

    # Layer 1: Back dorsal exhaust stacks + far caterpillar tread (2px lebih tinggi)
    back = create_canvas()
    # Cerobong belakang jauh (kanan, lebih pendek & gelap)
    draw_pixel_line(back, 29 + ox, 18 + by, 33 + ox, 12 + by, "n", thick=2)
    set_px(back, 33 + ox, 11 + by, "g")
    draw_smoke_puff(back, 34 + ox, 9 + by, phase + 1, flame_mode=chimney_flame, tilt_dir=1)
    # Cerobong belakang dekat (kiri, lebih tinggi & terang)
    draw_pixel_line(back, 17 + ox, 17 + by, 12 + ox, 10 + by, "u", thick=2)
    set_px(back, 12 + ox, 9 + by, "l")
    draw_smoke_puff(back, 11 + ox, 7 + by, phase, flame_mode=chimney_flame, tilt_dir=-1)
    # Kaki & treads belakang kanan (y=38..43 -> lebih tinggi dari depan!)
    fill_shaded_cylinder(back, 26 + ox, 34 + by, 30 + ox, 39, "t", "t", "T")
    draw_3d_tread(back, 25 + ox, 38, 10, 5, roll_phase, is_near=False)
    composite_layer(canvas, back, "k")

    # Layer 2: Far right arm (tersembunyi sebagian di belakang sisi kanan ketel) + garpu 4-cabang 3/4
    far_arm = create_canvas()
    r_lift = -4 if mouth_mode == "roar" else (-2 if mouth_mode == "hit" else 0)
    fill_shaded_sphere(far_arm, 33 + ox, 20 + by, 3, 3, "t", "t", "T")
    fill_shaded_cylinder(far_arm, 34 + ox, 22 + by + r_lift, 38 + ox, 26 + by + r_lift, "t", "t", "T")
    fill_rect(far_arm, 34 + ox, 26 + by + r_lift, 38 + ox, 28 + by + r_lift, "y")
    set_px(far_arm, 36 + ox, 27 + by + r_lift, "k")
    fill_rect(far_arm, 34 + ox, 29 + by + r_lift, 39 + ox, 33 + by + r_lift, "n")
    set_px(far_arm, 36 + ox, 30 + by + r_lift, "g")
    if mouth_mode in ("hero_maw", "grate"):
        draw_gluttony_fork(far_arm, 39 + ox, 27 + by + r_lift, tilted=True)
    composite_layer(canvas, far_arm, "k")

    # Layer 3: Midground 3D spherical cauldron torso (belly furnace shifted +2px right!)
    torso = create_canvas()
    fill_shaded_sphere(torso, 23 + ox, 27 + by, 12, 10, "t", "T", "c", spec="l")
    # Karat & baut di bahu dada
    for rx, ry in ((16, 20), (20, 18), (28, 19), (31, 22), (14, 31)):
        set_px(torso, rx + ox, ry + by, "p" if rx < 24 else "d")
    # Lengkung keling armor tembaga di pinggul kiri (rapi tanpa noda acak)
    set_px(torso, 15 + ox, 29 + by, "D")
    set_px(torso, 16 + ox, 30 + by, "p")

    # Mulut tungku perut digeser ke kanan (cx=26) untuk rotasi 3/4 menghadap depan-kanan!
    mcx = 26 + ox
    mcy = 28 + by
    if mouth_mode == "hero_maw":
        fill_ellipse(torso, mcx, mcy, 7, 6, "D")
        set_px(torso, mcx - 5, mcy - 3, "p")
        set_px(torso, mcx + 5, mcy - 2, "p")
        set_px(torso, mcx - 5, mcy + 3, "d")
        set_px(torso, mcx + 4, mcy + 4, "d")
        fill_ellipse(torso, mcx + 1, mcy, 6, 5, "k")
        fill_ellipse(torso, mcx + 1, mcy + 1, 5, 4, "r")
        fill_ellipse(torso, mcx + 1, mcy + 1, 4, 3, "R")
        fill_ellipse(torso, mcx + 1, mcy + 2, 3, 2, "o")
        fill_rect(torso, mcx - 1, mcy + 1, mcx + 3, mcy + 3, "y")
        fill_rect(torso, mcx, mcy + 2, mcx + 2, mcy + 2, "Y" if phase % 2 == 0 else "w")
        # Cahaya pantul oranye (OSL bounce light) di bibir bawah tungku
        for bx_o in (mcx - 2, mcx, mcx + 2):
            set_px(torso, bx_o, mcy + 5, "o")
        for tx in (mcx - 4, mcx - 1, mcx + 2, mcx + 4):
            set_px(torso, tx, mcy - 4, "l")
            set_px(torso, tx, mcy - 3, "w")
        for tx in (mcx - 3, mcx, mcx + 3):
            set_px(torso, tx, mcy + 4, "l")
            set_px(torso, tx, mcy + 3, "p")
    elif mouth_mode == "roar":
        open_ry = 7 if frame_idx in (3, 4) else 6
        fill_ellipse(torso, mcx, mcy - 1, 8, open_ry, "D")
        fill_ellipse(torso, mcx + 1, mcy - 1, 7, open_ry - 1, "k")
        fill_ellipse(torso, mcx + 1, mcy - 1, 6, open_ry - 2, "R")
        fill_ellipse(torso, mcx + 1, mcy, 4, open_ry - 3, "o")
        fill_rect(torso, mcx - 2, mcy - 1, mcx + 4, mcy + 1, "y")
        fill_rect(torso, mcx, mcy, mcx + 3, mcy + 1, "w" if phase % 2 == 1 else "Y")
        for tx in (mcx - 4, mcx - 2, mcx + 1, mcx + 4):
            set_px(torso, tx, mcy - 6, "w")
            set_px(torso, tx, mcy - 5, "l")
        for tx in (mcx - 3, mcx, mcx + 3):
            set_px(torso, tx, mcy + 4, "w")
    elif mouth_mode == "grate":
        fill_ellipse(torso, mcx, mcy, 6, 5, "D")
        fill_ellipse(torso, mcx + 1, mcy, 5, 4, "k")
        for gx in range(mcx - 3, mcx + 5, 2):
            fill_rect(torso, gx, mcy - 2, gx, mcy + 2, "y" if (gx + phase) % 2 == 0 else "o")
        set_px(torso, mcx + 1, mcy, "Y")
    else:
        fill_ellipse(torso, mcx, mcy, 6, 5, "D")
        fill_ellipse(torso, mcx + 1, mcy, 5, 4, "k")
        put_ascii(
            torso,
            [
                "o.Y.o",
                ".YwY.",
                "YwYwY",
                ".oYo.",
            ],
            mcx - 2,
            mcy - 2,
        )
    composite_layer(canvas, torso, "k")

    # Layer 4: Near left caterpillar tread in foreground (2px lebih rendah -> y=45)
    near_tread = create_canvas()
    fill_shaded_cylinder(near_tread, 14 + ox, 34 + by, 19 + ox, 39, "t", "T", "c", spec="l")
    set_px(near_tread, 18 + ox, 36 + by, "D")
    draw_3d_tread(near_tread, 11 + ox, 39, 11, 6, roll_phase, is_near=True)
    composite_layer(canvas, near_tread, "k")

    # Layer 5: 3/4 Boiler Dome Head (casting shadow onto chest)
    head = create_canvas()
    hx = ox
    hy = by + (-1 if mouth_mode == "roar" else 0)
    fill_shaded_sphere(head, 25 + hx, 13 + hy, 6, 5, "t", "T", "c", spec="l")
    # Haluskan puncak kubah agar tidak runcing 1 piksel di ubun-ubun
    set_px(head, 24 + hx, 8 + hy, "c")
    set_px(head, 26 + hx, 8 + hy, "T")
    # Cincin lensa mata menonjol ke kanan-depan (3/4 cyclops eye!)
    fill_ellipse(head, 27 + hx, 13 + hy, 3, 2, "D")
    set_px(head, 25 + hx, 11 + hy, "p")
    fill_rect(head, 25 + hx, 12 + hy, 29 + hx, 14 + hy, "k")
    fill_rect(head, 26 + hx, 12 + hy, 28 + hx, 14 + hy, "o")
    eye_bright = "w" if (frame_idx in (2, 4, 6, 8) or mouth_mode == "hit") else "Y"
    fill_rect(head, 26 + hx, 12 + hy, 27 + hx, 13 + hy, "y")
    set_px(head, 27 + hx, 12 + hy, eye_bright)
    # Rahang besi berpaku di bawah mata
    fill_shaded_cylinder(head, 22 + hx, 16 + hy, 28 + hx, 17 + hy, "n", "u", "g", vertical=False)
    set_px(head, 24 + hx, 16 + hy, "l")
    set_px(head, 27 + hx, 16 + hy, "g")
    apply_cast_shadow(canvas, head, 1, 2, {"c": "T", "T": "t", "D": "d"})
    composite_layer(canvas, head, "k")

    # Layer 6: Foreground Near Left Arm (tumpang-tindih di depan sisi kiri ketel!)
    near_arm = create_canvas()
    l_lift = -4 if mouth_mode == "roar" else (-2 if mouth_mode == "hit" else 0)
    # Bantalan bahu berduri kiri
    fill_shaded_sphere(near_arm, 12 + ox, 20 + by + l_lift, 4, 3, "t", "T", "c", spec="l")
    set_px(near_arm, 8 + ox, 17 + by + l_lift, "w")
    set_px(near_arm, 9 + ox, 18 + by + l_lift, "l")
    set_px(near_arm, 11 + ox, 15 + by + l_lift, "w")
    set_px(near_arm, 11 + ox, 16 + by + l_lift, "l")
    # Lengan silinder 3D + manset hazard kuning-hitam + cakar depan
    fill_shaded_cylinder(near_arm, 7 + ox, 22 + by + l_lift, 12 + ox, 27 + by + l_lift, "t", "T", "c", spec="l")
    fill_rect(near_arm, 7 + ox, 27 + by + l_lift, 12 + ox, 29 + by + l_lift, "y")
    set_px(near_arm, 8 + ox, 28 + by + l_lift, "k")
    set_px(near_arm, 10 + ox, 28 + by + l_lift, "k")
    fill_shaded_cylinder(near_arm, 7 + ox, 30 + by + l_lift, 11 + ox, 34 + by + l_lift, "n", "u", "g")
    set_px(near_arm, 7 + ox, 35 + by + l_lift, "l")
    set_px(near_arm, 9 + ox, 35 + by + l_lift, "l")
    set_px(near_arm, 11 + ox, 35 + by + l_lift, "g")
    apply_cast_shadow(canvas, near_arm, 1, 1, {"c": "T", "T": "t", "p": "D", "D": "d"})
    composite_layer(canvas, near_arm, "k")

    # Layer 7: Semburan api BELCH / Roda gigi lepas
    if mouth_mode == "roar" and frame_idx in (4, 5):
        fx_layer = create_canvas()
        put_ascii(
            fx_layer,
            [
                "...Ror..",
                "oYwYwYo.",
                "RwwYYoY.",
                ".RoooR..",
            ],
            34 + ox,
            24 + by,
        )
        for fy in range(24 + by, 28 + by):
            for fx_x in range(34 + ox, 42 + ox):
                if fx_layer[fy][fx_x] is not None:
                    fx_protected.add((fx_x, fy))
        composite_layer(canvas, fx_layer, "k", protected=fx_protected)

    if mouth_mode == "hit":
        fx_layer = create_canvas()
        draw_popped_gear(fx_layer, 12, 9)
        draw_popped_gear(fx_layer, 35, 11)
        composite_layer(canvas, fx_layer, "k")

    return canvas


# ============================================================================
# 2. WRATH ROBOT - 2.5D 3/4 (Ref: 20261212-034459_ea2e.jpg)
# ============================================================================

def render_wrath_frame(frame_idx: int) -> Canvas:
    canvas = create_canvas()
    phase = frame_idx % 4

    # Frame 11: Defeat / Meltdown (2.5D 3/4 duduk terpuruk, reaktor padam, bilah jatuh)
    if frame_idx == 11:
        back = create_canvas()
        fill_shaded_cylinder(back, 29, 36, 37, 43, "r", "r", "R")
        fill_rect(back, 31, 41, 39, 43, "r")
        fill_shaded_cylinder(back, 35, 31, 39, 39, "r", "r", "u")
        draw_pixel_line(back, 15, 22, 13, 27, "u", thick=2)
        draw_pixel_line(back, 29, 22, 32, 27, "n", thick=2)
        draw_smoke_puff(back, 13, 19, 0, flame_mode=False)
        composite_layer(canvas, back, "k")

        torso = create_canvas()
        fill_shaded_sphere(torso, 24, 34, 10, 7, "r", "R", "e")
        fill_ellipse(torso, 26, 34, 4, 4, "u")
        fill_ellipse(torso, 26, 34, 3, 3, "k")
        set_px(torso, 26, 34, "r")
        composite_layer(canvas, torso, "k")

        near_leg = create_canvas()
        fill_shaded_cylinder(near_leg, 9, 38, 17, 45, "r", "R", "e")
        fill_rect(near_leg, 11, 35, 16, 39, "u")
        composite_layer(canvas, near_leg, "k")

        head = create_canvas()
        fill_shaded_sphere(head, 25, 25, 5, 4, "r", "R", "e")
        fill_rect(head, 22, 24, 28, 27, "k")
        set_px(head, 24, 25, "u")
        set_px(head, 27, 25, "u")
        put_ascii(head, ["l.", ".g"], 18, 20)
        put_ascii(head, [".g", "n."], 29, 21)
        apply_cast_shadow(canvas, head, 1, 2, {"e": "R", "R": "r"})
        composite_layer(canvas, head, "k")

        near_arm = create_canvas()
        fill_shaded_sphere(near_arm, 14, 29, 4, 3, "r", "R", "e")
        fill_shaded_cylinder(near_arm, 7, 32, 11, 41, "r", "R", "e")
        fill_rect(near_arm, 7, 38, 11, 41, "u")
        apply_cast_shadow(canvas, near_arm, 1, 1, {"e": "R", "R": "r"})
        composite_layer(canvas, near_arm, "k")
        return canvas

    bob_y = 0
    ox = 0
    action = "idle"
    blade_bright = True
    flame_boost = 0

    if frame_idx in (0, 1):
        bob_y = 1 if frame_idx == 1 else 0
        action = "idle"
        flame_boost = 1 if frame_idx == 0 else 0
    elif frame_idx in (2, 3, 4, 5):
        w = frame_idx - 2
        bob_y = -1 if w in (0, 1) else 1
        action = "punch"
        flame_boost = 2
    elif frame_idx in (6, 7):
        bob_y = 1 if frame_idx == 7 else 0
        action = "ready"
        flame_boost = 2
    elif frame_idx in (8, 9, 10):
        ox = -1 if frame_idx == 8 else (1 if frame_idx == 10 else 0)
        bob_y = -1
        action = "hit"
        blade_bright = False
        flame_boost = 1

    by = bob_y

    # Layer 1: Back exhaust stacks blasting flames + far right armored leg (y=43)
    back = create_canvas()
    draw_pixel_line(back, 17 + ox, 17 + by, 13 + ox, 10 + by, "u", thick=2)
    set_px(back, 13 + ox, 9 + by, "l")
    draw_pixel_line(back, 30 + ox, 17 + by, 34 + ox, 10 + by, "n", thick=2)
    set_px(back, 34 + ox, 9 + by, "g")
    draw_smoke_puff(back, 12 + ox, 7 + by, phase + flame_boost, flame_mode=True, tilt_dir=-1)
    draw_smoke_puff(back, 35 + ox, 7 + by, phase + flame_boost + 1, flame_mode=True, tilt_dir=1)

    # Kaki belakang kanan (2px lebih tinggi -> y=42..43, warna lebih gelap)
    fill_shaded_cylinder(back, 26 + ox, 32 + by, 31 + ox, 36, "r", "r", "R")
    fill_rect(back, 27 + ox, 35, 30 + ox, 38, "u")
    fill_shaded_cylinder(back, 26 + ox, 38, 32 + ox, 42, "r", "r", "R")
    fill_rect(back, 26 + ox, 41, 33 + ox, 42, "r")
    set_px(back, 27 + ox, 42, "g")
    set_px(back, 32 + ox, 42, "g")
    composite_layer(canvas, back, "k")

    # Layer 2: Far right pauldron & Heavy Flaming Punch Arm (tersembunyi di belakang sisi kanan dada)
    far_arm = create_canvas()
    fill_shaded_sphere(far_arm, 34 + ox, 18 + by, 4, 3, "r", "r", "R")
    for spx, spy in ((39, 16), (37, 13), (34, 13)):
        set_px(far_arm, spx + ox, spy + by, "l")
        set_px(far_arm, spx - 1 + ox, spy + 1 + by, "g")

    if action == "punch":
        w = frame_idx - 2
        if w == 0:
            fill_shaded_cylinder(far_arm, 35 + ox, 20 + by, 41 + ox, 26 + by, "r", "R", "e")
            put_ascii(
                far_arm,
                [
                    ".oY.",
                    "oYwY",
                    "RuoR",
                    ".oo.",
                ],
                39 + ox,
                16 + by,
            )
        elif w in (1, 2):
            fill_shaded_cylinder(far_arm, 32 + ox, 22 + by, 41 + ox, 27 + by, "r", "R", "e", vertical=False)
            put_ascii(
                far_arm,
                [
                    "..eYY.",
                    ".oYwwY",
                    "RuYwoY",
                    ".RooYo",
                    "..eYYo",
                    "...oR.",
                ],
                38 + ox,
                20 + by,
            )
        else:
            fill_shaded_cylinder(far_arm, 35 + ox, 24 + by, 40 + ox, 33 + by, "r", "R", "e")
            put_ascii(
                far_arm,
                [
                    "..YwY.",
                    ".oYwoY",
                    "eRoYwo",
                    ".oYYo.",
                ],
                37 + ox,
                32 + by,
            )
    else:
        rarm_dy = -1 if action == "ready" else 0
        fill_rect(far_arm, 35 + ox, 21 + by + rarm_dy, 39 + ox, 26 + by + rarm_dy, "u")
        fill_shaded_cylinder(far_arm, 35 + ox, 26 + by + rarm_dy, 40 + ox, 31 + by + rarm_dy, "r", "r", "R")
        if action != "hit":
            put_ascii(
                far_arm,
                [
                    ".oY.",
                    "o.wY",
                    ".oYo",
                    "R.o.",
                ],
                39 + ox,
                26 + by + rarm_dy,
            )
    composite_layer(canvas, far_arm, "k")

    # Layer 3: Midground 3D Crimson Torso + Loincloth + 3/4 Chest Reactor (cx=26)
    torso = create_canvas()
    fill_shaded_sphere(torso, 23 + ox, 23 + by, 10, 8, "r", "R", "e")
    # Rantai besi di sisi rusuk
    for cx_r, cy_r in ((33, 24), (32, 26), (32, 28)):
        set_px(torso, cx_r + ox, cy_r + by, "g" if cy_r % 4 == 0 else "n")
    # Sabuk besi & loincloth digeser ke kanan (cx=26) untuk rotasi 3/4!
    fill_shaded_cylinder(torso, 15 + ox, 29 + by, 32 + ox, 31 + by, "n", "u", "g", vertical=False)
    put_ascii(
        torso,
        [
            "gugug",
            ".unu.",
            ".nun.",
            "..n..",
        ],
        23 + ox,
        32 + by,
    )
    # Reaktor tungku dada bercincin baja digeser ke kanan (cx=26)
    rcx = 26 + ox
    rcy = 23 + by
    fill_shaded_sphere(torso, rcx, rcy, 5, 5, "n", "u", "g", spec="l")
    fill_ellipse(torso, rcx + 1, rcy, 3, 3, "k")
    if action == "hit":
        put_ascii(
            torso,
            [
                "o.Y.o",
                ".YwY.",
                "YwYwY",
                ".oYo.",
            ],
            rcx - 2,
            rcy - 2,
        )
    else:
        for gx in (rcx - 1, rcx + 1, rcx + 3):
            fill_rect(torso, gx, rcy - 2, gx, rcy + 2, "o")
            set_px(torso, gx, rcy - 1, "y")
            set_px(torso, gx, rcy, "w" if (gx == rcx + 1 or flame_boost >= 2) else "Y")
        # OSL pantulan cahaya hangat pada pelat bawah reaktor
        set_px(torso, rcx, rcy + 5, "o")
        set_px(torso, rcx + 2, rcy + 5, "o")
    composite_layer(canvas, torso, "k")

    # Layer 4: Near Left Armored Leg in foreground (y=44..45, paling depan!)
    near_leg = create_canvas()
    fill_shaded_cylinder(near_leg, 13 + ox, 31 + by, 19 + ox, 36, "r", "R", "e", spec="w")
    fill_shaded_cylinder(near_leg, 13 + ox, 35, 18 + ox, 38, "n", "u", "l")
    set_px(near_leg, 14 + ox, 35, "w")
    fill_shaded_cylinder(near_leg, 13 + ox, 39, 19 + ox, 43, "r", "R", "e")
    fill_rect(near_leg, 12 + ox, 42, 20 + ox, 44, "R")
    fill_rect(near_leg, 12 + ox, 42, 16 + ox, 43, "e")
    set_px(near_leg, 12 + ox, 44, "w")
    set_px(near_leg, 15 + ox, 44, "w")
    set_px(near_leg, 19 + ox, 44, "l")
    composite_layer(canvas, near_leg, "k")

    # Layer 5: 3/4 Demon-Mech Skull Head + Staggered Curved Silver Horns (terpasang kokoh ke pelipis)
    head = create_canvas()
    hx = ox
    hy = by + (1 if action == "punch" and frame_idx in (3, 4) else 0)
    # Tanduk jauh kanan (tertanam kuat di pelipis kanan-atas helm)
    put_ascii(
        head,
        [
            "..l",
            ".gl",
            "ug.",
            "un.",
        ],
        27 + hx,
        7 + hy,
    )
    fill_shaded_sphere(head, 25 + hx, 13 + hy, 5, 4, "r", "R", "e")
    # Haluskan puncak helm agar bulat kokoh
    set_px(head, 24 + hx, 9 + hy, "e")
    set_px(head, 26 + hx, 9 + hy, "R")
    # Tanduk dekat kiri (lebih tinggi, tertanam langsung di cincin pelipis kiri helm)
    put_ascii(
        head,
        [
            "w..",
            "wl.",
            ".lg",
            ".ug",
            "..u",
        ],
        19 + hx,
        6 + hy,
    )
    # Visor wajah 3/4 digeser ke kanan (x=22..29)
    fill_rect(head, 22 + hx, 12 + hy, 29 + hx, 16 + hy, "k")
    eye_c = "w" if action in ("punch", "ready") else "Y"
    set_px(head, 23 + hx, 12 + hy, "o")
    set_px(head, 24 + hx, 13 + hy, eye_c)
    set_px(head, 28 + hx, 12 + hy, "o")
    set_px(head, 27 + hx, 13 + hy, eye_c)
    for mx in (23, 25, 27, 28):
        set_px(head, mx + hx, 15 + hy, "y" if mx % 2 == 1 else "o")
    set_px(head, 25 + hx, 15 + hy, "Y")
    apply_cast_shadow(canvas, head, 1, 2, {"e": "R", "R": "r", "g": "u"})
    composite_layer(canvas, head, "k")

    # Layer 6: Foreground Near Left Spiked Pauldron + Gauntlet + Diagonal Molten Wrist-Blade!
    near_arm = create_canvas()
    larm_shift = -2 if action == "hit" else (1 if action == "punch" and frame_idx in (4, 5) else 0)
    fill_shaded_sphere(near_arm, 11 + ox, 19 + by + larm_shift, 5, 4, "r", "R", "e")
    fill_rect(near_arm, 8 + ox, 21 + by + larm_shift, 15 + ox, 22 + by + larm_shift, "g")
    # 3 Paku perak di bahu kiri depan
    for spx, spy in ((6, 16), (8, 13), (12, 13)):
        set_px(near_arm, spx + ox, spy + by + larm_shift, "w")
        set_px(near_arm, spx + 1 + ox, spy + 1 + by + larm_shift, "l")
    # Lengan bawah & bilah api miring ke depan-bawah!
    fill_shaded_cylinder(near_arm, 6 + ox, 22 + by + larm_shift, 10 + ox, 26 + by + larm_shift, "n", "u", "g")
    fill_shaded_cylinder(near_arm, 5 + ox, 26 + by + larm_shift, 10 + ox, 31 + by + larm_shift, "r", "R", "e", spec="w")
    set_px(near_arm, 4 + ox, 27 + by + larm_shift, "w")
    set_px(near_arm, 4 + ox, 29 + by + larm_shift, "l")
    if blade_bright:
        put_ascii(
            near_arm,
            [
                "..Re",
                ".eYo",
                "oYwR",
                "Ywo.",
                "oR..",
                "e...",
            ],
            2 + ox,
            31 + by + larm_shift,
        )
    apply_cast_shadow(canvas, near_arm, 1, 1, {"e": "R", "R": "r", "g": "u"})
    composite_layer(canvas, near_arm, "k")

    if action == "hit":
        fx_layer = create_canvas()
        draw_popped_gear(fx_layer, 13, 10)
        draw_popped_gear(fx_layer, 35, 12)
        composite_layer(canvas, fx_layer, "k")

    return canvas


# ============================================================================
# 3. ENVY ROBOT - 2.5D 3/4 (Ref: 20261212-035340_7a30.jpg)
# ============================================================================

def draw_envy_canister_3d(
    canvas: Canvas,
    ox: int,
    by: int,
    phase: int,
    bright: bool = False,
    smoke_protected: set[tuple[int, int]] | None = None,
) -> None:
    """Tabung kaca racun hijau silinder 3D miring di punggung kiri-belakang."""
    tank_pts = [
        (9, 14, "p"), (10, 14, "D"), (11, 14, "d"),
        (8, 15, "w" if bright else "Y"), (9, 15, "G"), (10, 15, "j"), (11, 15, "F"),
        (8, 16, "Y" if bright else "G"), (9, 16, "G"), (10, 16, "F"), (11, 16, "f"),
        (9, 17, "w" if bright else "Y"), (10, 17, "G"), (11, 17, "j"), (12, 17, "f"),
        (9, 18, "G"), (10, 18, "j"), (11, 18, "F"), (12, 18, "f"),
        (10, 19, "G"), (11, 19, "F"), (12, 19, "t"),
        (10, 20, "p"), (11, 20, "D"), (12, 20, "d"),
    ]
    for tx, ty, ch in tank_pts:
        set_px(canvas, tx + ox, ty + by, ch)
    draw_pixel_line(canvas, 11 + ox, 21 + by, 14 + ox, 28 + by, "D")
    set_px(canvas, 12 + ox, 24 + by, "p")

    puff_y = 11 + by - (phase % 2)
    puff_x = 7 + ox
    puff_rows = [
        ".fj." if phase % 2 == 0 else "f.G.",
        "fGj.",
        ".jF.",
    ]
    for dy, line in enumerate(puff_rows):
        for dx, ch in enumerate(line):
            if ch == ".":
                continue
            px_x = puff_x + dx
            px_y = puff_y + dy
            set_px(canvas, px_x, px_y, ch)
            if smoke_protected is not None and (dy == 0 or dx == 0):
                smoke_protected.add((px_x, px_y))


def draw_envy_gadget_3d(canvas: Canvas, gx: int, gy: int, blink: bool) -> None:
    """Perangkat pemindai hijau berbevel 3/4 menghadap depan-kanan."""
    set_px(canvas, gx + 4, gy - 2, "g")
    set_px(canvas, gx + 4, gy - 1, "l")
    # Sisi kiri bodi perangkat (bevel tebal 3D)
    fill_rect(canvas, gx, gy, gx + 1, gy + 5, "u")
    # Muka layar menghadap kanan-depan
    fill_rect(canvas, gx + 1, gy, gx + 5, gy + 5, "n")
    fill_rect(canvas, gx + 2, gy + 1, gx + 4, gy + 3, "G" if not blink else "Y")
    set_px(canvas, gx + 3, gy + 2, "w" if blink else "j")
    set_px(canvas, gx + 2, gy + 4, "D")
    set_px(canvas, gx + 4, gy + 4, "g")


def render_envy_frame(frame_idx: int) -> Canvas:
    canvas = create_canvas()
    phase = frame_idx % 4

    # Frame 11: Defeat / Disconnected (2.5D 3/4 duduk terpuruk di genangan limbah hijau)
    if frame_idx == 11:
        back = create_canvas()
        fill_ellipse(back, 25, 43, 11, 2, "f")
        fill_ellipse(back, 24, 43, 7, 1, "F")
        for gx in (19, 22, 26, 29):
            set_px(back, gx, 43, "j")
        set_px(back, 25, 42, "G")
        fill_shaded_cylinder(back, 30, 38, 37, 43, "t", "f", "F")
        fill_rect(back, 29, 36, 33, 40, "u")
        fill_rect(back, 10, 26, 13, 33, "f")
        set_px(back, 11, 27, "F")
        set_px(back, 11, 25, "D")
        draw_smoke_puff(back, 11, 22, 0, flame_mode=False)
        fill_shaded_cylinder(back, 32, 32, 36, 39, "t", "f", "F")
        composite_layer(canvas, back, "k")

        torso = create_canvas()
        fill_shaded_sphere(torso, 24, 35, 9, 6, "f", "F", "j")
        fill_ellipse(torso, 26, 36, 4, 3, "u")
        fill_ellipse(torso, 26, 36, 3, 2, "k")
        set_px(torso, 25, 36, "j")
        set_px(torso, 26, 38, "G")
        set_px(torso, 26, 40, "G")
        composite_layer(canvas, torso, "k")

        near_leg = create_canvas()
        fill_shaded_cylinder(near_leg, 10, 39, 17, 44, "f", "F", "j")
        fill_rect(near_leg, 14, 36, 17, 40, "u")
        composite_layer(canvas, near_leg, "k")

        head = create_canvas()
        fill_shaded_sphere(head, 25, 24, 7, 6, "f", "F", "j")
        set_px(head, 25, 16, "u")
        set_px(head, 25, 15, "f")
        set_px(head, 19, 17, "u")
        set_px(head, 30, 17, "u")
        fill_ellipse(head, 26, 22, 3, 3, "D")
        fill_ellipse(head, 26, 22, 2, 2, "t")
        for px_x, px_y in ((25, 21), (27, 21), (26, 22), (25, 23), (27, 23)):
            set_px(head, px_x, px_y, "k")
        put_ascii(head, [".kkk.", "k...k"], 23, 26)
        apply_cast_shadow(canvas, head, 1, 2, {"j": "F", "F": "f"})
        composite_layer(canvas, head, "k")

        near_arm = create_canvas()
        fill_shaded_cylinder(near_arm, 11, 31, 15, 39, "f", "F", "j")
        fill_rect(near_arm, 11, 37, 15, 40, "u")
        apply_cast_shadow(canvas, near_arm, 1, 1, {"j": "F", "F": "f"})
        composite_layer(canvas, near_arm, "k")
        return canvas

    ox = 0
    by = 0
    mode = "idle"
    stride = 0

    if frame_idx in (0, 1):
        mode = "idle"
        by = 1 if frame_idx == 1 else 0
    elif frame_idx == 2:
        mode = "windup"
    elif frame_idx == 3:
        mode = "snatch"
        ox = -1
        stride = 1
    elif frame_idx == 4:
        mode = "envy_roar"
        by = -1
    elif frame_idx == 5:
        mode = "retract"
        stride = -1
    elif frame_idx in (6, 7):
        mode = "wait"
        by = 1 if frame_idx == 7 else 0
    elif frame_idx in (8, 9, 10):
        mode = "hit"
        ox = -1 if frame_idx == 8 else (1 if frame_idx == 10 else 0)
        by = -1 if frame_idx == 9 else 0

    canister_bright = mode in ("windup", "snatch", "envy_roar")
    back_protected: set[tuple[int, int]] = set()

    # Layer 1: Tabung kaca punggung 3D + kaki belakang kanan (2px lebih tinggi -> y=43)
    back = create_canvas()
    draw_envy_canister_3d(back, ox, by, phase, bright=canister_bright, smoke_protected=back_protected)
    r_step = -1 if stride > 0 else (1 if stride < 0 else 0)
    fill_shaded_cylinder(back, 26 + ox, 33 + by, 30 + ox, 36 + by, "t", "f", "F")
    fill_rect(back, 26 + ox, 36 + r_step, 30 + ox, 38 + r_step, "u")
    fill_rect(back, 27 + ox, 37 + r_step, 29 + ox, 38 + r_step, "D")
    fill_shaded_cylinder(back, 26 + ox, 39 + r_step, 30 + ox, 42, "t", "f", "F")
    fill_rect(back, 26 + ox, 41, 32 + ox, 42, "t")
    set_px(back, 27 + ox, 42, "D")
    set_px(back, 30 + ox, 42, "g")
    composite_layer(canvas, back, "k", protected=back_protected)

    # Layer 2: Lengan belakang kanan (gadget / snatch claw) sebagian di balik sisi kanan torso
    far_arm = create_canvas()
    far_protected: set[tuple[int, int]] = set()
    fill_shaded_sphere(far_arm, 33 + ox, 24 + by, 3, 3, "t", "f", "F")
    set_px(far_arm, 35 + ox, 24 + by, "D")
    if mode == "idle":
        fill_shaded_cylinder(far_arm, 33 + ox, 26 + by, 37 + ox, 30 + by, "t", "f", "F")
        fill_rect(far_arm, 35 + ox, 25 + by, 38 + ox, 28 + by, "u")
        draw_envy_gadget_3d(far_arm, 37 + ox, 20 + by, blink=(frame_idx == 1))
    elif mode == "wait":
        fill_shaded_cylinder(far_arm, 33 + ox, 24 + by, 36 + ox, 29 + by, "t", "f", "F")
        fill_rect(far_arm, 34 + ox, 22 + by, 37 + ox, 25 + by, "u")
        draw_envy_gadget_3d(far_arm, 35 + ox, 16 + by, blink=(frame_idx == 7))
    elif mode == "windup":
        fill_shaded_cylinder(far_arm, 33 + ox, 25 + by, 38 + ox, 29 + by, "t", "f", "F")
        fill_rect(far_arm, 35 + ox, 28 + by, 39 + ox, 31 + by, "u")
        set_px(far_arm, 39 + ox, 28 + by, "l")
        set_px(far_arm, 39 + ox, 31 + by, "l")
    elif mode == "snatch":
        fill_shaded_cylinder(far_arm, 33 + ox, 24 + by, 42 + ox, 26 + by, "n", "u", "g", vertical=False)
        for seg_x in (35, 37, 39, 41):
            set_px(far_arm, seg_x + ox, 24 + by, "D")
        put_ascii(
            far_arm,
            [
                ".ll.",
                "g..j",
                "g.Y.",
                "g..j",
                ".ll.",
            ],
            42 + ox,
            23 + by,
        )
        far_protected.add((45 + ox, 24 + by))
        far_protected.add((45 + ox, 26 + by))
    elif mode == "envy_roar":
        fill_shaded_cylinder(far_arm, 34 + ox, 20 + by, 38 + ox, 25 + by, "t", "f", "F")
        fill_rect(far_arm, 35 + ox, 18 + by, 39 + ox, 21 + by, "u")
        set_px(far_arm, 36 + ox, 19 + by, "l")
    elif mode == "retract":
        fill_shaded_cylinder(far_arm, 34 + ox, 25 + by, 39 + ox, 28 + by, "t", "f", "F")
        fill_rect(far_arm, 38 + ox, 24 + by, 41 + ox, 28 + by, "u")
        set_px(far_arm, 42 + ox, 25 + by, "G")
        set_px(far_arm, 42 + ox, 26 + by, "Y")
        set_px(far_arm, 43 + ox, 25 + by, "w")
    else:
        if frame_idx == 9:
            fill_shaded_cylinder(far_arm, 34 + ox, 21 + by, 38 + ox, 26 + by, "t", "f", "F")
            fill_rect(far_arm, 35 + ox, 19 + by, 39 + ox, 22 + by, "u")
        else:
            fill_shaded_cylinder(far_arm, 31 + ox, 26 + by, 36 + ox, 30 + by, "t", "f", "F")
            fill_rect(far_arm, 29 + ox, 27 + by, 32 + ox, 30 + by, "u")
    composite_layer(canvas, far_arm, "k", protected=far_protected)

    # Layer 3: Midground 3D Spherical Moss-Green Barrel Torso + 3/4 Ribbed Core (cx=26)
    torso = create_canvas()
    fill_shaded_sphere(torso, 23 + ox, 28 + by, 9, 7, "f", "F", "j")
    for rx, ry in ((18, 26), (30, 27), (19, 32), (28, 33)):
        set_px(torso, rx + ox, ry + by, "D" if rx < 24 else "d")
    for rv_x, rv_y in ((20, 23), (28, 24), (17, 29)):
        set_px(torso, rv_x + ox, rv_y + by, "l" if rv_x < 24 else "g")
    # Sambungan pelat armor hijau rapi di sisi kanan pinggul (tanpa goresan putus-putus)
    set_px(torso, 30 + ox, 29 + by, "t")
    set_px(torso, 31 + ox, 30 + by, "f")

    # Inti dada bergaris hijau beracun digeser ke kanan (cx=26) sesuai sudut 3/4
    ccx = 26 + ox
    ccy = 28 + by
    fill_shaded_sphere(torso, ccx, ccy, 4, 4, "n", "u", "g")
    fill_ellipse(torso, ccx + 1, ccy, 2, 3, "k")
    core_col = "Y" if canister_bright else "G"
    for cx in (ccx - 1, ccx + 1, ccx + 3):
        if cx <= ccx + 3:
            fill_rect(torso, cx, ccy - 2, cx, ccy + 2, "j")
            set_px(torso, cx, ccy - 1, core_col)
            set_px(torso, cx, ccy, "w" if (canister_bright and cx == ccx + 1) else core_col)
    # Pantulan cahaya hijau di sisi bawah inti
    set_px(torso, ccx + 1, ccy + 4, "j")
    composite_layer(canvas, torso, "k")

    # Layer 4: Foreground Near Left Leg (y=44..45, 2px lebih rendah dari kaki belakang!)
    near_leg = create_canvas()
    l_step = 1 if stride > 0 else (-1 if stride < 0 else 0)
    fill_shaded_cylinder(near_leg, 14 + ox, 33 + by, 19 + ox, 36 + by, "f", "F", "j")
    fill_shaded_cylinder(near_leg, 14 + ox, 36 + l_step, 19 + ox, 39 + l_step, "n", "u", "g")
    fill_rect(near_leg, 15 + ox, 37 + l_step, 18 + ox, 38 + l_step, "D")
    set_px(near_leg, 15 + ox, 37 + l_step, "p")
    fill_shaded_cylinder(near_leg, 14 + ox, 39 + l_step, 19 + ox, 43, "f", "F", "j")
    fill_rect(near_leg, 13 + ox, 42, 20 + ox, 44, "F")
    fill_rect(near_leg, 13 + ox, 42, 16 + ox, 43, "j")
    set_px(near_leg, 14 + ox, 44, "D")
    set_px(near_leg, 18 + ox, 44, "l")
    composite_layer(canvas, near_leg, "k")

    # Layer 5: 3/4 Dome Head (cx=25) + 3 Staggered Antennae + Shifted Cyclops Eye (cx=27) + Curved Grin
    head = create_canvas()
    head_protected: set[tuple[int, int]] = set()
    hx = ox
    hy = by + (-1 if mode == "envy_roar" else 0)
    # Antena jauh kanan (lebih pendek & agak ke belakang)
    draw_pixel_line(head, 29 + hx, 9 + hy, 32 + hx, 6 + hy, "n")
    fill_rect(head, 32 + hx, 5 + hy, 33 + hx, 6 + hy, "F" if mode != "hit" else "g")
    set_px(head, 32 + hx, 5 + hy, "Y" if (phase % 2 == 1 or canister_bright) else "j")
    # Antena tengah (dijaga tetap dalam batas y >= 2 agar outline aman)
    fill_rect(head, 24 + hx, 6 + hy, 25 + hx, 8 + hy, "g")
    fill_rect(head, 24 + hx, 4 + hy, 25 + hx, 5 + hy, "G" if mode != "hit" else "l")
    set_px(head, 24 + hx, 4 + hy, "w" if canister_bright else "Y")
    # Antena dekat kiri (lebih menonjol)
    draw_pixel_line(head, 18 + hx, 9 + hy, 15 + hx, 5 + hy, "g")
    fill_rect(head, 14 + hx, 4 + hy, 15 + hx, 5 + hy, "G" if mode != "hit" else "l")
    set_px(head, 14 + hx, 4 + hy, "Y" if (phase % 2 == 0 or canister_bright) else "j")

    fill_shaded_sphere(head, 25 + hx, 14 + hy, 8, 7, "f", "F", "j")
    set_px(head, 18 + hx, 15 + hy, "l")

    # Mata Siklops menonjol digeser ke kanan (cx=27) untuk perspektif 3/4!
    ecx = 27 + hx
    ecy = 13 + hy
    fill_ellipse(head, ecx, ecy, 4, 3, "D")
    set_px(head, ecx - 3, ecy - 2, "p")
    fill_ellipse(head, ecx, ecy, 3, 2, "k")
    if mode == "hit":
        if frame_idx == 8:
            fill_rect(head, ecx - 2, ecy - 1, ecx + 2, ecy + 1, "w")
            set_px(head, ecx, ecy, "G")
        else:
            fill_rect(head, ecx - 2, ecy - 1, ecx + 2, ecy + 1, "k")
            put_ascii(head, ["w..w", ".ww.", "w..w"], ecx - 2, ecy - 1)
    elif mode == "wait" and frame_idx == 7:
        fill_rect(head, ecx - 2, ecy, ecx + 2, ecy, "Y")
        set_px(head, ecx, ecy, "w")
    else:
        fill_rect(head, ecx - 2, ecy - 1, ecx + 2, ecy + 1, "j")
        set_px(head, ecx - 1, ecy - 1, "w")
        set_px(head, ecx, ecy - 1, "Y")
        set_px(head, ecx, ecy, "G")
        set_px(head, ecx + 1, ecy, "k")
        set_px(head, ecx + 2, ecy, "G")

    # Seringai bergigi tajam melengkung ke kanan mengikuti kontur bola kepala 3/4
    if mode == "envy_roar":
        fill_rect(head, 23 + hx, 16 + hy, 31 + hx, 21 + hy, "k")
        for tx in (24, 26, 28, 30):
            set_px(head, tx + hx, 16 + hy, "w")
            set_px(head, tx + hx, 20 + hy, "l")
        fill_rect(head, 25 + hx, 17 + hy, 31 + hx, 19 + hy, "G")
        fill_rect(head, 26 + hx, 18 + hy, 31 + hx, 18 + hy, "w")
        put_ascii(
            head,
            [
                "...jGj..j..j.",
                "GYwwGYjGYwGY.",
                "jYwwwGGGjYww.",
                "..jGj..j..j..",
            ],
            32 + hx,
            16 + hy,
        )
        for sx in range(32, 46):
            head_protected.add((sx + hx, 16 + hy))
            head_protected.add((sx + hx, 19 + hy))
        for ax, ay in ((13, 8), (35, 8), (12, 14), (36, 13)):
            set_px(head, ax + hx, ay + hy, "G")
            head_protected.add((ax + hx, ay + hy))
    elif mode == "hit":
        fill_rect(head, 23 + hx, 17 + hy, 30 + hx, 19 + hy, "k")
        for tx in (24, 26, 28, 30):
            set_px(head, tx + hx, 17 + hy, "w")
            set_px(head, tx + hx, 18 + hy, "l")
    else:
        fill_rect(head, 22 + hx, 17 + hy, 31 + hx, 19 + hy, "k")
        set_px(head, 23 + hx, 16 + hy, "k")
        set_px(head, 30 + hx, 16 + hy, "k")
        for tx in (23, 25, 27, 29, 31):
            set_px(head, tx + hx, 17 + hy, "w")
            if tx in (24, 26, 28, 30):
                set_px(head, tx + hx, 18 + hy, "l")

    apply_cast_shadow(canvas, head, 1, 2, {"j": "F", "F": "f", "c": "T", "D": "d"})
    composite_layer(canvas, head, "k", protected=head_protected)

    # Layer 6: Foreground Near Left Clawed Arm (tumpang-tindih di depan sisi kiri torso!)
    near_arm = create_canvas()
    l_dy = -3 if mode == "envy_roar" else (-2 if mode == "hit" and frame_idx == 9 else 0)
    fill_shaded_sphere(near_arm, 12 + ox, 24 + by + l_dy, 3, 3, "f", "F", "j")
    set_px(near_arm, 11 + ox, 23 + by + l_dy, "l")
    fill_shaded_cylinder(near_arm, 8 + ox, 26 + by + l_dy, 13 + ox, 30 + by + l_dy, "f", "F", "j")
    fill_rect(near_arm, 8 + ox, 29 + by + l_dy, 13 + ox, 31 + by + l_dy, "D")
    fill_shaded_cylinder(near_arm, 7 + ox, 31 + by + l_dy, 12 + ox, 34 + by + l_dy, "n", "u", "g")
    set_px(near_arm, 8 + ox, 35 + by + l_dy, "l")
    set_px(near_arm, 10 + ox, 35 + by + l_dy, "l")
    set_px(near_arm, 12 + ox, 34 + by + l_dy, "g")
    apply_cast_shadow(canvas, near_arm, 1, 1, {"j": "F", "F": "f"})
    composite_layer(canvas, near_arm, "k")

    # Layer 7: FX damage (bintang kuning, uap putih, roda gigi)
    if mode == "hit":
        fx = create_canvas()
        fx_prot: set[tuple[int, int]] = set()
        if frame_idx == 8:
            set_px(fx, 35, 11, "w")
            set_px(fx, 36, 10, "w")
            set_px(fx, 35, 13, "w")
            fx_prot.update({(35, 11), (36, 10), (35, 13)})
        elif frame_idx == 9:
            put_ascii(fx, [".y.", "yYw", ".y."], 11, 6)
            put_ascii(fx, [".y.", "wYy", ".y."], 34, 7)
            put_ascii(fx, [".w.", "wlw"], 29, 3)
            draw_popped_gear(fx, 38, 15)
        else:
            put_ascii(fx, [".w.", "wlw"], 26, 3)
            draw_popped_gear(fx, 11, 13)
        composite_layer(canvas, fx, "k", protected=fx_prot)

    return canvas


# ============================================================================
# 4. LUST ROBOT - 2.5D 3/4 (Ref: 20261212-035340_b044.jpg)
# ============================================================================

LUST_PINK_OVERRIDES: dict[str, str] = {
    "M": "#6E1648",  # Plum-magenta shadow
    "P": "#C82A78",  # Rose-magenta midtone
    "K": "#FF5CA8",  # Luminous hot pink
    "W": "#FFB6DC",  # Pastel pink highlight
}


def draw_lust_hair_3d(canvas: Canvas, hx: int, hy: int, wave: int, mode: str) -> None:
    """Rambut panjang rose-pink bervolume melambai di belakang punggung kiri."""
    if mode in ("charge", "beam"):
        put_ascii(
            canvas,
            [
                ".......WKKP",
                "....WKKKKKP",
                "..WKKKKKPKM",
                "WKKKKKPKPM.",
                ".PKKKPKM...",
                "..MPPM.....",
            ],
            8 + hx,
            7 + hy,
        )
    elif mode == "hit":
        put_ascii(
            canvas,
            [
                ".WK..WKKP.",
                "WKKPKKKPKM",
                ".PKKKPKM..",
                "MPKPM.....",
                ".MM.......",
            ],
            9 + hx,
            6 + hy,
        )
    else:
        dx = -1 if wave % 2 == 1 else 0
        put_ascii(
            canvas,
            [
                "......WKKPP",
                "....WKKKKKP",
                "...WKKKKPKM",
                "..WKKKPKPM.",
                ".WKKPKPM...",
                ".PKKPM.....",
                "PKPM.......",
                "MP.........",
                "M..........",
            ],
            10 + hx + dx,
            7 + hy,
        )


def render_lust_frame(frame_idx: int) -> Canvas:
    canvas = create_canvas()
    phase = frame_idx % 4

    # Frame 11: Defeat / Disconnected (2.5D 3/4 duduk miring)
    if frame_idx == 11:
        back = create_canvas()
        draw_lust_hair_3d(back, 2, 13, 0, "idle")
        fill_shaded_cylinder(back, 26, 38, 34, 42, "g", "l", "w", vertical=False)
        fill_rect(back, 32, 40, 36, 43, "P")
        fill_shaded_cylinder(back, 28, 27, 32, 34, "g", "l", "l")
        draw_pixel_line(back, 34, 42, 40, 43, "M")
        set_px(back, 33, 42, "y")
        draw_smoke_puff(back, 25, 13, 0, flame_mode=False)
        composite_layer(canvas, back, "k")

        torso = create_canvas()
        fill_shaded_cylinder(torso, 20, 26, 27, 32, "g", "l", "w")
        fill_rect(torso, 21, 32, 26, 35, "M")
        put_ascii(torso, ["P.P", "PMP", ".M."], 23, 27)
        fill_ellipse(torso, 23, 37, 8, 3, "l")
        set_px(torso, 17, 38, "P")
        set_px(torso, 29, 38, "P")
        composite_layer(canvas, torso, "k")

        near_leg = create_canvas()
        fill_shaded_cylinder(near_leg, 16, 39, 23, 43, "g", "l", "w", vertical=False)
        fill_rect(near_leg, 14, 41, 18, 44, "M")
        composite_layer(canvas, near_leg, "k")

        head = create_canvas()
        fill_shaded_sphere(head, 24, 21, 5, 4, "g", "l", "w")
        # Telinga rubah/kucing khas Lust + poni pink & mata terpejam
        put_ascii(head, ["w.", "wl", "PM"], 19, 14)
        put_ascii(head, [".l", "lw", "MP"], 27, 14)
        set_px(head, 21, 18, "K")
        set_px(head, 20, 19, "P")
        fill_rect(head, 21, 19, 27, 23, "w")
        set_px(head, 27, 20, "l")
        set_px(head, 27, 21, "l")
        # Mata >< pink gelap
        set_px(head, 22, 20, "M")
        set_px(head, 23, 21, "M")
        set_px(head, 22, 22, "P")
        set_px(head, 27, 20, "M")
        set_px(head, 26, 21, "M")
        set_px(head, 27, 22, "P")
        apply_cast_shadow(canvas, head, 1, 2, {"w": "l", "l": "g"})
        composite_layer(canvas, head, "k")

        near_arm = create_canvas()
        draw_pixel_line(near_arm, 19, 27, 16, 34, "w", thick=2)
        fill_rect(near_arm, 15, 34, 17, 36, "P")
        set_px(near_arm, 16, 35, "W")
        apply_cast_shadow(canvas, near_arm, 1, 1, {"w": "l", "l": "g"})
        composite_layer(canvas, near_arm, "k")
        return canvas

    ox = 0
    by = 0
    mode = "idle"

    if frame_idx in (0, 1):
        mode = "idle"
        by = 1 if frame_idx == 1 else 0
    elif frame_idx == 2:
        mode = "swirl"
    elif frame_idx == 3:
        mode = "charge"
        ox = -1
    elif frame_idx == 4:
        mode = "beam"
        ox = -2
    elif frame_idx == 5:
        mode = "pulse"
        by = -1
    elif frame_idx in (6, 7):
        mode = "wait"
        by = 1 if frame_idx == 7 else 0
    elif frame_idx in (8, 9, 10):
        mode = "hit"
        ox = -1 if frame_idx == 8 else (1 if frame_idx == 10 else 0)
        by = -1 if frame_idx == 9 else 0

    # Layer 1: Rambut mengalir di belakang + Sayap mantel jauh (kanan) + lengkungan belakang cambuk
    back = create_canvas()
    back_prot: set[tuple[int, int]] = set()
    draw_lust_hair_3d(back, ox, by, phase, mode)
    # Sayap mantel belakang kanan (lebih teredup di balik pinggul kanan)
    for dy_s in range(11):
        rx_in = 26 + (dy_s * 4) // 10 + ox
        rx_out = 28 + (dy_s * 6) // 10 + ox
        y_s = 25 + by + dy_s
        fill_rect(back, rx_in, y_s, rx_out, y_s, "g" if dy_s >= 4 else "l")
        if rx_out >= rx_in + 1:
            set_px(back, rx_in, y_s, "P")
        if dy_s == 10:
            set_px(back, rx_in, y_s, "y")
            set_px(back, rx_out, y_s, "y")
    # Kaki jauh kanan (y=42..43 -> 2px lebih tinggi untuk kedalaman 2.5D!)
    rkx = (27 if mode in ("charge", "beam") else 26) + ox
    fill_shaded_cylinder(back, rkx, 29 + by, rkx + 2, 34 + by, "g", "l", "l")
    fill_rect(back, rkx, 34 + by, rkx + 2, 36 + by, "M")
    set_px(back, rkx + 1, 35 + by, "P")
    fill_shaded_cylinder(back, rkx, 36 + by, rkx + 2, 40, "g", "l", "l")
    fill_rect(back, rkx, 40, rkx + 2, 42, "M")
    set_px(back, rkx + 1, 41, "P")
    if mode == "idle":
        # Bagian kanan cambuk energi melengkung di belakang kaki
        for wx, wy, ch in (
            (35, 27, "y"), (36, 29, "P"), (37, 31, "K"), (37, 33, "W"),
            (36, 35, "K"), (34, 36, "P"), (32, 37, "K"), (30, 37, "W"),
        ):
            set_px(back, wx + ox, wy + by, ch)
        back_prot.add((38 + ox, 31 + by))
    composite_layer(canvas, back, "k", protected=back_prot)

    # Layer 2: Lengan jauh kanan berpelindung bahu & sarung tangan (bebas lengan tumpul)
    far_arm = create_canvas()
    far_prot: set[tuple[int, int]] = set()
    fill_shaded_sphere(far_arm, 29 + ox, 18 + by, 2, 2, "g", "l", "w")
    set_px(far_arm, 30 + ox, 17 + by, "y")
    if mode == "idle":
        draw_pixel_line(far_arm, 29 + ox, 19 + by, 34 + ox, 25 + by, "l", thick=2)
        fill_rect(far_arm, 33 + ox, 25 + by, 35 + ox, 27 + by, "P")
        set_px(far_arm, 34 + ox, 25 + by, "y")
    elif mode == "swirl":
        draw_pixel_line(far_arm, 29 + ox, 19 + by, 35 + ox, 23 + by, "l", thick=2)
        fill_rect(far_arm, 34 + ox, 22 + by, 36 + ox, 24 + by, "P")
        set_px(far_arm, 35 + ox, 22 + by, "W")
    elif mode == "charge":
        fill_rect(far_arm, 29 + ox, 18 + by, 36 + ox, 20 + by, "w")
        fill_rect(far_arm, 34 + ox, 18 + by, 35 + ox, 20 + by, "P")
        put_ascii(far_arm, [".W.", "WwW", ".K."], 36 + ox, 18 + by)
    elif mode == "beam":
        fill_rect(far_arm, 28 + ox, 18 + by, 34 + ox, 20 + by, "w")
        fill_rect(far_arm, 33 + ox, 18 + by, 34 + ox, 20 + by, "P")
        fill_rect(far_arm, 35 + ox, 18 + by, 41 + ox, 20 + by, "K")
        fill_rect(far_arm, 35 + ox, 19 + by, 42 + ox, 19 + by, "w")
        put_ascii(
            far_arm,
            [
                ".K.K.",
                "KWwWK",
                "KWWWK",
                ".PKP.",
                "..P..",
            ],
            40 + ox,
            17 + by,
        )
    elif mode == "pulse":
        draw_pixel_line(far_arm, 29 + ox, 19 + by, 33 + ox, 16 + by, "l", thick=2)
        fill_rect(far_arm, 33 + ox, 14 + by, 35 + ox, 16 + by, "P")
        set_px(far_arm, 34 + ox, 14 + by, "W")
    elif mode == "wait":
        draw_pixel_line(far_arm, 29 + ox, 19 + by, 33 + ox, 17 + by, "l", thick=2)
        fill_rect(far_arm, 33 + ox, 16 + by, 35 + ox, 18 + by, "w")
        set_px(far_arm, 33 + ox, 17 + by, "P")
        hy_float = 11 + by - (1 if frame_idx == 7 else 0)
        put_ascii(far_arm, ["K.K", "KWK", ".P."], 35 + ox, hy_float)
        far_prot.update({(35 + ox, hy_float), (37 + ox, hy_float), (36 + ox, hy_float + 2)})
    else:
        draw_pixel_line(far_arm, 29 + ox, 19 + by, 33 + ox, 16 + by, "l", thick=2)
        fill_rect(far_arm, 33 + ox, 14 + by, 35 + ox, 16 + by, "w")
        set_px(far_arm, 33 + ox, 15 + by, "P")
    composite_layer(canvas, far_arm, "k", protected=far_prot)

    # Layer 3: Midground 3/4 Pearl-White Bust + Shifted Heart Core (cx=25) + Hourglass Waist
    torso = create_canvas()
    fill_shaded_cylinder(torso, 20 + ox, 16 + by, 28 + ox, 23 + by, "g", "l", "w", spec="w")
    fill_ellipse(torso, 29 + ox, 18 + by, 2, 2, "l")
    set_px(torso, 30 + ox, 17 + by, "y")
    fill_rect(torso, 21 + ox, 23 + by, 26 + ox, 25 + by, "M")
    fill_rect(torso, 22 + ox, 23 + by, 25 + ox, 25 + by, "n")
    set_px(torso, 24 + ox, 24 + by, "y")
    set_px(torso, 25 + ox, 24 + by, "P")
    if mode == "hit" and frame_idx == 9:
        put_ascii(torso, ["w.Y.w", ".KYK.", "wYwYw", ".K.K."], 22 + ox, 18 + by)
    else:
        heart_hi = "w" if mode in ("charge", "beam", "pulse") else "W"
        put_ascii(torso, [".K.K.", f"KW{heart_hi}WK", ".PKP.", "..P.."], 22 + ox, 18 + by)
    composite_layer(canvas, torso, "k")

    # Layer 4: Foreground Near Left Leg (y=44..45) + Near Flared Coat Tail overlapping hip!
    near_lower = create_canvas()
    lkx = (18 if mode in ("charge", "beam") else 19) + ox
    fill_shaded_cylinder(near_lower, lkx, 29 + by, lkx + 2, 34 + by, "l", "w", "w")
    fill_rect(near_lower, lkx, 34 + by, lkx + 2, 36 + by, "M")
    set_px(near_lower, lkx + 1, 35 + by, "K")
    fill_shaded_cylinder(near_lower, lkx, 37 + by, lkx + 2, 41, "l", "w", "w")
    fill_rect(near_lower, lkx, 42, lkx + 2, 44, "P")
    set_px(near_lower, lkx, 43, "K")
    set_px(near_lower, lkx + 1, 44, "w")
    # Mantel depan kiri berkibar menonjol di depan paha kiri
    for dy_s in range(11):
        lx_out = 19 - (dy_s * 7) // 10 + ox
        lx_in = 22 - (dy_s * 4) // 10 + ox
        y_s = 25 + by + dy_s
        fill_rect(near_lower, lx_out, y_s, lx_in, y_s, "w" if dy_s < 7 else "l")
        if lx_in >= lx_out + 1:
            set_px(near_lower, lx_in, y_s, "K" if dy_s >= 6 else "P")
        if dy_s == 10:
            set_px(near_lower, lx_out, y_s, "y")
            set_px(near_lower, lx_in, y_s, "y")
    apply_cast_shadow(canvas, near_lower, 1, 1, {"w": "l", "l": "g"})
    composite_layer(canvas, near_lower, "k")

    # Layer 5: 3/4 Angled Pearl-White Helmet + Staggered Ear-Fins + Smooth Curved Faceplate
    head = create_canvas()
    hx = ox
    hy = by
    # Sirip telinga jauh kanan (sedikit lebih kecil & redup)
    put_ascii(head, [".l", "lw", "ly", "MP"], 27 + hx, 3 + hy)
    fill_shaded_sphere(head, 25 + hx, 11 + hy, 5, 5, "g", "l", "w", spec="w")
    # Sirip telinga dekat kiri (lebih tinggi & cerah)
    put_ascii(head, ["w.", "wl", "yl", "PM"], 18 + hx, 3 + hy)
    # Wajah mutiara putih melengkung mulus 3/4 (menghilangkan tebing bayangan keras di pipi kanan)
    fill_ellipse(head, 24 + hx, 11 + hy, 4, 3, "w")
    for cy_f in (9, 10, 11, 12, 13):
        set_px(head, 28 + hx, cy_f + hy, "l" if cy_f in (10, 11, 12) else "g")
    set_px(head, 22 + hx, 14 + hy, "l")
    set_px(head, 26 + hx, 14 + hy, "l")
    eye_hi = "w" if mode in ("charge", "beam", "pulse") else ("Y" if mode == "hit" else "W")
    # Mata dekat kiri (lebih lebar/jelas)
    set_px(head, 22 + hx, 11 + hy, "M")
    set_px(head, 23 + hx, 11 + hy, eye_hi)
    set_px(head, 23 + hx, 12 + hy, "K")
    # Mata jauh kanan (di atas pipi terang agar terbaca tajam)
    set_px(head, 26 + hx, 11 + hy, eye_hi)
    set_px(head, 27 + hx, 11 + hy, "M")
    set_px(head, 26 + hx, 12 + hy, "K")
    # Poni pink tipis membingkai pelipis kiri
    set_px(head, 20 + hx, 9 + hy, "K")
    set_px(head, 19 + hx, 10 + hy, "P")
    apply_cast_shadow(canvas, head, 1, 2, {"w": "l", "l": "g", "P": "M"})
    composite_layer(canvas, head, "k")

    # Layer 6: Foreground Near Left Arm + Whip Ribbon + Sculpted Gloves
    near_arm = create_canvas()
    near_prot: set[tuple[int, int]] = set()
    fill_shaded_sphere(near_arm, 18 + ox, 18 + by, 2, 2, "l", "w", "w")
    set_px(near_arm, 17 + ox, 17 + by, "y")
    if mode == "idle":
        draw_pixel_line(near_arm, 17 + ox, 19 + by, 13 + ox, 26 + by, "w", thick=2)
        fill_rect(near_arm, 12 + ox, 25 + by, 14 + ox, 27 + by, "P")
        for wx, wy, ch in (
            (13, 27, "y"), (12, 28, "P"), (11, 29, "K"), (10, 30, "K"), (10, 31, "W"),
            (10, 32, "W"), (10, 33, "K"), (11, 34, "K"), (12, 35, "P"), (13, 36, "K"),
            (15, 37, "W"), (17, 37, "K"), (19, 37, "W" if phase % 2 == 0 else "K"),
        ):
            set_px(near_arm, wx + ox, wy + by, ch)
        near_prot.add((9 + ox, 31 + by))
    elif mode == "swirl":
        draw_pixel_line(near_arm, 17 + ox, 19 + by, 13 + ox, 23 + by, "w", thick=2)
        fill_rect(near_arm, 12 + ox, 23 + by, 14 + ox, 25 + by, "P")
        # Cambuk melengkung mulus tersambung penuh antara tangan kiri & tangan kanan!
        draw_pixel_line(near_arm, 13 + ox, 25 + by, 19 + ox, 29 + by, "P")
        draw_pixel_line(near_arm, 19 + ox, 29 + by, 28 + ox, 29 + by, "K")
        draw_pixel_line(near_arm, 28 + ox, 29 + by, 35 + ox, 24 + by, "P")
        for gx in (18, 22, 25):
            set_px(near_arm, gx + ox, 29 + by, "w" if gx == 22 else "W")
    elif mode == "wait":
        draw_pixel_line(near_arm, 17 + ox, 19 + by, 15 + ox, 23 + by, "w", thick=2)
        draw_pixel_line(near_arm, 15 + ox, 23 + by, 20 + ox, 24 + by, "w")
        set_px(near_arm, 19 + ox, 24 + by, "P")
    elif mode == "pulse":
        draw_pixel_line(near_arm, 17 + ox, 19 + by, 13 + ox, 16 + by, "w", thick=2)
        fill_rect(near_arm, 11 + ox, 14 + by, 13 + ox, 16 + by, "P")
        set_px(near_arm, 12 + ox, 14 + by, "W")
    elif mode in ("charge", "beam"):
        draw_pixel_line(near_arm, 17 + ox, 19 + by, 14 + ox, 25 + by, "w", thick=2)
        fill_rect(near_arm, 13 + ox, 25 + by, 15 + ox, 27 + by, "P")
        set_px(near_arm, 14 + ox, 26 + by, "W")
    else:
        draw_pixel_line(near_arm, 17 + ox, 19 + by, 13 + ox, 16 + by, "w", thick=2)
        fill_rect(near_arm, 11 + ox, 14 + by, 13 + ox, 16 + by, "P")
        set_px(near_arm, 12 + ox, 15 + by, "w")
    apply_cast_shadow(canvas, near_arm, 1, 1, {"w": "l", "l": "g"})
    composite_layer(canvas, near_arm, "k", protected=near_prot)

    # Layer 7: FX Charm Pulse / Hit
    if mode == "pulse":
        fx = create_canvas()
        fx_prot: set[tuple[int, int]] = set()
        for rx, ry, ch in (
            (11, 13, "W"), (15, 9, "K"), (33, 9, "K"), (37, 13, "W"),
            (9, 22, "K"), (39, 22, "K"), (11, 31, "W"), (37, 31, "W"),
            (14, 17, "w"), (34, 17, "w"), (24, 3, "Y"),
        ):
            set_px(fx, rx + ox, ry + by, ch)
            fx_prot.add((rx + ox, ry + by))
        composite_layer(canvas, fx, "k", protected=fx_prot)
    elif mode == "hit":
        fx = create_canvas()
        fx_prot = set()
        if frame_idx == 8:
            draw_popped_gear(fx, 12, 10)
            draw_popped_gear(fx, 15, 14)
        elif frame_idx == 9:
            for sx, sy in ((15, 22), (33, 22), (16, 28), (32, 28)):
                set_px(fx, sx, sy, "W")
                fx_prot.add((sx, sy))
        composite_layer(canvas, fx, "k", protected=fx_prot)

    return canvas


# ============================================================================
# 5. PRIDE ROBOT - 2.5D 3/4 GREEK EMPIRE EDITION (Ref: 20261212-035340_290a.jpg)
# ============================================================================

def draw_pride_spear_vertical(canvas: Canvas, sx: int, sy_top: int, sy_bottom: int, glint: bool = False) -> None:
    """Tombak emas berbilah daun tinggi dan tajam di sisi depan-kiri."""
    for y in range(sy_top + 10, sy_bottom + 1):
        set_px(canvas, sx, y, "p" if y % 4 != 0 else "y")
        set_px(canvas, sx + 1, y, "D")
    fill_rect(canvas, sx - 1, sy_top + 9, sx + 2, sy_top + 10, "y")
    set_px(canvas, sx, sy_top + 9, "Y")
    put_ascii(
        canvas,
        [
            "..w..",
            "..Y..",
            ".YwY.",
            ".YYy.",
            "wYYyD",
            "YYyyD",
            "wYyyD",
            ".yDy.",
            "..y..",
        ],
        sx - 2,
        sy_top,
    )
    if glint:
        set_px(canvas, sx, sy_top + 3, "w")
        set_px(canvas, sx - 1, sy_top + 4, "w")


def draw_pride_sun_shield_3d(canvas: Canvas, cx: int, cy: int, glint: bool = False) -> None:
    """Perisai bundar hoplite dimiringkan 3/4 oval dengan tepi ketebalan perunggu 3D!"""
    # Tepi belakang 3D tebal di sisi kanan (menunjukkan ketebalan perisai saat dimiringkan!)
    fill_ellipse(canvas, cx + 1, cy, 5, 7, "d")
    fill_ellipse(canvas, cx + 1, cy, 4, 6, "D")
    # Muka perisai emas oval 3/4
    fill_shaded_sphere(canvas, cx - 1, cy, 5, 7, "D", "y", "Y", spec="w")
    fill_ellipse(canvas, cx - 1, cy, 3, 5, "p")
    fill_ellipse(canvas, cx - 1, cy, 2, 4, "y")
    # Bos matahari di tengah + 8 sinar emas
    fill_rect(canvas, cx - 2, cy - 1, cx, cy + 1, "Y")
    set_px(canvas, cx - 1, cy, "w" if glint else "Y")
    for rx, ry in (
        (cx - 1, cy - 3), (cx - 1, cy + 3), (cx - 4, cy), (cx + 2, cy),
        (cx - 3, cy - 2), (cx + 1, cy - 2), (cx - 3, cy + 2), (cx + 1, cy + 2),
    ):
        set_px(canvas, rx, ry, "w" if (glint and rx < cx) else "Y")
    set_px(canvas, cx - 4, cy - 4, "w")


def render_pride_frame(frame_idx: int) -> Canvas:
    canvas = create_canvas()
    phase = frame_idx % 4

    # Frame 11: Defeat / Disconnected (2.5D 3/4 duduk terpuruk, tombak & perisai terjatuh)
    if frame_idx == 11:
        back = create_canvas()
        fill_shaded_cylinder(back, 25, 38, 32, 42, "g", "l", "l")
        fill_rect(back, 30, 40, 34, 43, "d")
        fill_ellipse(back, 38, 40, 5, 3, "d")
        fill_ellipse(back, 37, 39, 4, 3, "D")
        set_px(back, 37, 39, "y")
        draw_pixel_line(back, 29, 27, 33, 23, "u")
        draw_smoke_puff(back, 34, 20, 0, flame_mode=False)
        fill_shaded_cylinder(back, 29, 32, 33, 37, "g", "g", "l")
        composite_layer(canvas, back, "k")

        torso = create_canvas()
        fill_shaded_sphere(torso, 24, 34, 7, 5, "g", "l", "w")
        fill_rect(torso, 24, 32, 26, 34, "p")
        composite_layer(canvas, torso, "k")

        near_leg = create_canvas()
        fill_shaded_cylinder(near_leg, 15, 39, 22, 43, "l", "w", "w", vertical=False)
        fill_rect(near_leg, 14, 41, 18, 44, "D")
        # Tombak emas terjatuh di lantai depan
        draw_pixel_line(near_leg, 4, 43, 24, 43, "D")
        draw_pixel_line(near_leg, 5, 42, 22, 42, "p")
        put_ascii(near_leg, [".Y.", "wYy", ".y."], 2, 41)
        composite_layer(canvas, near_leg, "k")

        head = create_canvas()
        put_ascii(
            head,
            [
                "..wYYy.",
                ".YyyyyD",
                "DyDyDyD",
                ".DyyDp.",
            ],
            17,
            15,
        )
        fill_shaded_sphere(head, 25, 23, 6, 5, "g", "l", "w")
        fill_rect(head, 21, 22, 29, 25, "k")
        for px_x, px_y in ((22, 22), (24, 22), (23, 23), (22, 24), (24, 24), (26, 22), (28, 22), (27, 23), (26, 24), (28, 24)):
            set_px(head, px_x, px_y, "g")
        fill_rect(head, 23, 26, 27, 28, "u")
        apply_cast_shadow(canvas, head, 1, 2, {"w": "l", "l": "g"})
        composite_layer(canvas, head, "k")

        near_arm = create_canvas()
        fill_shaded_sphere(near_arm, 16, 30, 3, 2, "d", "D", "y")
        fill_shaded_cylinder(near_arm, 13, 32, 16, 38, "l", "w", "w")
        apply_cast_shadow(canvas, near_arm, 1, 1, {"w": "l", "l": "g"})
        composite_layer(canvas, near_arm, "k")
        return canvas

    ox = 0
    by = 0
    mode = "idle"

    if frame_idx in (0, 1):
        mode = "idle"
        by = 1 if frame_idx == 1 else 0
    elif frame_idx == 2:
        mode = "windup"
        ox = -1
    elif frame_idx == 3:
        mode = "thrust"
        ox = 1
    elif frame_idx == 4:
        mode = "laurel"
        by = -1
    elif frame_idx == 5:
        mode = "glory"
        by = -1
    elif frame_idx in (6, 7):
        mode = "wait"
        by = -1 if frame_idx == 7 else 0
    elif frame_idx in (8, 9, 10):
        mode = "hit"
        ox = -1 if frame_idx == 8 else (1 if frame_idx == 10 else 0)
        by = -1 if frame_idx == 9 else 0

    # Layer 1: Ventilasi uap perunggu bersih + daun salam kejayaan + kaki belakang kanan (y=42..43)
    back = create_canvas()
    back_prot: set[tuple[int, int]] = set()
    draw_pixel_line(back, 29 + ox, 20 + by, 32 + ox, 17 + by, "D")
    set_px(back, 32 + ox, 16 + by, "y")
    if mode in ("idle", "wait", "hit"):
        wy_s = 14 + by - (phase % 2)
        set_px(back, 33 + ox, wy_s, "l")
        set_px(back, 34 + ox, wy_s - 1, "w")
        back_prot.update({(33 + ox, wy_s), (34 + ox, wy_s - 1)})

    if mode in ("laurel", "glory"):
        for lx, ly in ((15, 20), (14, 18), (13, 15), (13, 12), (14, 9), (16, 7)):
            c = "w" if (mode == "glory" and ly % 2 == 1) else "Y"
            set_px(back, lx + ox, ly + by, c)
            set_px(back, lx + ox - 1, ly + by, "y")
            back_prot.add((lx + ox - 1, ly + by))
        for rx, ry in ((32, 20), (33, 18), (34, 15), (34, 12), (33, 9), (31, 7)):
            c = "w" if (mode == "glory" and ry % 2 == 1) else "Y"
            set_px(back, rx + ox, ry + by, c)
            set_px(back, rx + ox + 1, ry + by, "y")
            back_prot.add((rx + ox + 1, ry + by))
        if mode == "glory":
            for sx, sy in ((10, 14), (37, 14), (12, 6), (35, 6), (24, 2), (10, 23), (38, 19)):
                set_px(back, sx + ox, sy + by, "w" if (sx + sy) % 2 == 0 else "Y")
                back_prot.add((sx + ox, sy + by))

    # Kaki jauh kanan (2px lebih tinggi -> y=42..43, lebih gelap)
    fill_shaded_cylinder(back, 26 + ox, 34 + by, 29 + ox, 36 + by, "n", "u", "g")
    fill_shaded_cylinder(back, 26 + ox, 36 + by, 29 + ox, 38 + by, "d", "D", "y")
    fill_shaded_cylinder(back, 26 + ox, 38 + by, 29 + ox, 41, "g", "l", "l")
    fill_rect(back, 25 + ox, 40, 30 + ox, 42, "D")
    set_px(back, 26 + ox, 41, "y")
    composite_layer(canvas, back, "k", protected=back_prot)

    # Layer 2: Far Right Pauldron + 3/4 Angled Golden Sun Shield (dipegang di sisi kanan-depan)
    far_arm = create_canvas()
    fill_shaded_sphere(far_arm, 32 + ox, 21 + by, 3, 3, "d", "D", "y")
    shield_dx = 1 if mode == "hit" else 0
    shield_cx = (34 if mode in ("windup", "thrust") else 37) + ox + shield_dx
    shield_cy = (29 if mode in ("windup", "thrust") else 28) + by
    draw_pride_sun_shield_3d(
        far_arm,
        cx=shield_cx,
        cy=shield_cy,
        glint=(mode in ("windup", "thrust") or (mode in ("wait", "laurel", "glory") and frame_idx % 2 == 1)),
    )
    composite_layer(canvas, far_arm, "k")

    # Layer 3: Midground 3/4 White Cuirass + Shifted Bronze-Ringed Sun Emblem (cx=26) + Pteruges Skirt
    torso = create_canvas()
    fill_shaded_sphere(torso, 23 + ox, 24 + by, 7, 5, "g", "l", "w", spec="w")
    draw_pixel_line(torso, 18 + ox, 19 + by, 22 + ox, 22 + by, "y")
    draw_pixel_line(torso, 29 + ox, 19 + by, 27 + ox, 22 + by, "D")

    # Lambang Matahari Emas digeser ke kanan (cx=26) dengan cincin perunggu kontras
    scx = 26 + ox
    scy = 24 + by
    fill_ellipse(torso, scx, scy, 3, 3, "D")
    sun_bright = "w" if mode in ("laurel", "glory", "thrust") else "Y"
    fill_rect(torso, scx - 1, scy - 1, scx + 1, scy + 1, "y")
    set_px(torso, scx, scy, sun_bright)
    for rx, ry in ((scx - 2, scy - 2), (scx + 2, scy - 2), (scx - 2, scy + 2), (scx + 2, scy + 2), (scx, scy - 3), (scx, scy + 3)):
        set_px(torso, rx, ry, "y" if rx <= scx else "o")

    # Sabuk emas & rok pteruges Yunani melingkar 3/4
    fill_shaded_cylinder(torso, 17 + ox, 28 + by, 30 + ox, 30 + by, "D", "y", "Y", vertical=False)
    set_px(torso, 26 + ox, 29 + by, "o")
    for sx in range(17, 31, 2):
        strip_c = ("w" if sx < 26 else "l") if (sx // 2) % 2 == 0 else "D"
        fill_rect(torso, sx + ox, 30 + by, sx + ox + 1, 34 + by, strip_c)
        set_px(torso, sx + ox, 34 + by, "y")
    composite_layer(canvas, torso, "k")

    # Layer 4: Foreground Near Left Armored Greave (y=44..45, paling depan!)
    near_leg = create_canvas()
    fill_shaded_cylinder(near_leg, 16 + ox, 34 + by, 20 + ox, 36 + by, "n", "u", "g")
    fill_shaded_cylinder(near_leg, 16 + ox, 36 + by, 20 + ox, 38 + by, "D", "y", "Y", spec="w")
    fill_shaded_cylinder(near_leg, 16 + ox, 39 + by, 20 + ox, 42, "l", "w", "w")
    fill_rect(near_leg, 15 + ox, 42, 21 + ox, 44, "y")
    fill_rect(near_leg, 15 + ox, 42, 18 + ox, 43, "Y")
    set_px(near_leg, 16 + ox, 44, "w")
    composite_layer(canvas, near_leg, "k")

    # Layer 5: 3/4 Corinthian Helmet + ICONIC 3/4 SIDE-PROFILE GOLDEN CREST PLUME!
    head = create_canvas()
    hx = ox
    hy = by + (-1 if mode in ("laurel", "glory") else 0)
    # Jambul bulu emas Korintus tertanam 1px lebih rendah (aman batas atas frame + dudukan perunggu)
    put_ascii(
        head,
        [
            "....wYYYy..",
            "...wYYyYYy.",
            "..wYyYyYyDp",
            ".wYyDyyDyD.",
            "wYyDyyD....",
            "YyDyD......",
            "DyD........",
            "dD.........",
        ],
        15 + hx,
        2 + hy,
    )
    fill_shaded_sphere(head, 25 + hx, 12 + hy, 6, 5, "g", "l", "w", spec="w")
    fill_rect(head, 24 + hx, 7 + hy, 26 + hx, 8 + hy, "y")
    set_px(head, 25 + hx, 7 + hy, "Y")
    # Alis helm emas + pelindung hidung bergeser ke kanan (x=25..26)
    fill_rect(head, 20 + hx, 9 + hy, 29 + hx, 10 + hy, "y")
    fill_rect(head, 21 + hx, 9 + hy, 26 + hx, 9 + hy, "Y")
    fill_rect(head, 20 + hx, 11 + hy, 29 + hx, 14 + hy, "k")
    fill_rect(head, 25 + hx, 10 + hy, 26 + hx, 14 + hy, "y")
    set_px(head, 25 + hx, 11 + hy, "Y")
    set_px(head, 26 + hx, 14 + hy, "D")

    if mode == "hit":
        fill_rect(head, 21 + hx, 12 + hy, 23 + hx, 14 + hy, "w")
        set_px(head, 22 + hx, 13 + hy, "k")
        fill_rect(head, 27 + hx, 12 + hy, 29 + hx, 14 + hy, "w")
        set_px(head, 28 + hx, 13 + hy, "k")
    else:
        eye_c = "w" if mode in ("thrust", "laurel", "glory") else "Y"
        # Mata dekat kiri (3px lebar)
        set_px(head, 21 + hx, 12 + hy, "Y")
        set_px(head, 22 + hx, 12 + hy, eye_c)
        set_px(head, 21 + hx, 13 + hy, "o")
        set_px(head, 22 + hx, 13 + hy, "Y")
        set_px(head, 23 + hx, 13 + hy, "w")
        # Mata jauh kanan (lebih sempit di sisi lengkung visor)
        set_px(head, 28 + hx, 12 + hy, eye_c)
        set_px(head, 27 + hx, 13 + hy, "Y")
        set_px(head, 28 + hx, 13 + hy, "o")

    # Kisi mulut baja melengkung ke kanan
    fill_rect(head, 21 + hx, 15 + hy, 29 + hx, 17 + hy, "k")
    for gx in (22, 24, 26, 28):
        fill_rect(head, gx + hx, 15 + hy, gx + hx, 17 + hy, "l" if gx <= 26 else "g")
    fill_rect(head, 20 + hx, 18 + hy, 29 + hx, 18 + hy, "y")

    apply_cast_shadow(canvas, head, 1, 2, {"w": "l", "l": "g", "Y": "y", "y": "D"})
    composite_layer(canvas, head, "k")

    # Layer 6: Foreground Near Left Golden Pauldron + Arm + Tall Golden Spear (di depan dada!)
    near_arm = create_canvas()
    near_prot: set[tuple[int, int]] = set()
    fill_shaded_sphere(near_arm, 14 + ox, 21 + by, 3, 3, "D", "y", "Y", spec="w")
    if mode in ("windup", "thrust"):
        spear_x0 = 10 if mode == "windup" else 16
        spear_x1 = 35 if mode == "windup" else 42
        spear_y = 26 + by
        fill_shaded_cylinder(near_arm, 12 + ox, 24 + by, 17 + ox, 28 + by, "l", "w", "w")
        fill_shaded_cylinder(near_arm, 17 + ox, 25 + by, 22 + ox, 28 + by, "D", "y", "Y")
        draw_pixel_line(near_arm, spear_x0, spear_y, spear_x1, spear_y, "D")
        draw_pixel_line(near_arm, spear_x0, spear_y - 1, spear_x1, spear_y - 1, "p")
        put_ascii(
            near_arm,
            [
                "yY....",
                "YwwYYy",
                "yYwwY.",
            ],
            spear_x1 - 1,
            spear_y - 2,
        )
        if mode == "thrust":
            put_ascii(
                near_arm,
                [
                    ".Y.w.",
                    "wYwwY",
                    ".YwY.",
                    "Y..w.",
                ],
                41,
                spear_y - 2,
            )
            near_prot.add((43, spear_y - 2))
            near_prot.add((44, spear_y + 1))
    else:
        spear_lift = -2 if mode in ("laurel", "glory") else 0
        arm_y = 24 + by + spear_lift
        fill_shaded_cylinder(near_arm, 11 + ox, arm_y - 1, 15 + ox, arm_y + 3, "l", "w", "w")
        fill_shaded_cylinder(near_arm, 8 + ox, arm_y + 1, 12 + ox, arm_y + 4, "D", "y", "Y")
        spear_tilt_x = 5 + ox if mode == "hit" else 6 + ox
        draw_pride_spear_vertical(
            near_arm,
            sx=spear_tilt_x,
            sy_top=max(2, 3 + by + spear_lift),
            sy_bottom=44 if spear_lift == 0 else 39,
            glint=(mode in ("laurel", "glory") or (mode == "wait" and frame_idx == 7)),
        )
    apply_cast_shadow(canvas, near_arm, 1, 1, {"w": "l", "l": "g", "Y": "y", "y": "D"})
    composite_layer(canvas, near_arm, "k", protected=near_prot)

    # Layer 7: FX damage
    if mode == "hit":
        fx = create_canvas()
        fx_prot: set[tuple[int, int]] = set()
        if frame_idx == 8:
            for sx, sy in ((15, 8), (33, 8), (13, 12)):
                set_px(fx, sx, sy, "Y")
                fx_prot.add((sx, sy))
        elif frame_idx == 9:
            draw_popped_gear(fx, 14, 10)
            draw_popped_gear(fx, 33, 35)
        else:
            put_ascii(fx, [".w.", "w.Y", ".Y."], 32, 7)
            fx_prot.add((33, 7))
        composite_layer(canvas, fx, "k", protected=fx_prot)

    return canvas


def l_shift_clamp(val: int) -> int:
    return val


def build_metadata(char_id: str) -> dict:
    return {
        "schemaVersion": 1,
        "id": char_id,
        "image": "sheet.png",
        "frameWidth": FRAME_W,
        "frameHeight": FRAME_H,
        "columns": COLS,
        "anchor": {"x": ANCHOR_X, "y": ANCHOR_Y},
        "animations": {
            "idle": {
                "frames": [0, 1],
                "durationsMs": [340, 340],
                "fps": 2.94,
                "loop": True,
            },
            "working": {
                "frames": [2, 3, 4, 5],
                "durationsMs": [140, 140, 140, 140],
                "fps": 7.14,
                "loop": True,
            },
            "waiting_input": {
                "frames": [6, 7],
                "durationsMs": [280, 280],
                "fps": 3.57,
                "loop": True,
            },
            "error": {
                "frames": [8, 9, 10],
                "durationsMs": [110, 120, 110],
                "fps": 8.82,
                "loop": True,
            },
            "disconnected": {
                "frames": [11],
                "durationsMs": [500],
                "fps": 2.0,
                "loop": False,
            },
        },
        "wearables": [],
    }


def write_rgba_png(path: Path, width: int, height: int, rows: list[list[Rgba]]) -> None:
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


def render_bot(char_id: str, renderer, palette: dict[str, Rgba]) -> None:
    transparent: Rgba = (0, 0, 0, 0)
    frames_rgba: list[list[list[Rgba]]] = []
    unique_opaque: set[Rgba] = set()
    binary_alpha = True

    for idx in range(TOTAL_FRAMES):
        c = renderer(idx)
        rgba_grid = [
            [palette[c[y][x]] if c[y][x] is not None else transparent for x in range(FRAME_W)]
            for y in range(FRAME_H)
        ]
        for row in rgba_grid:
            for px in row:
                if px[3] not in (0, 255):
                    binary_alpha = False
                if px[3] == 255:
                    unique_opaque.add(px)
        frames_rgba.append(rgba_grid)

    if not binary_alpha:
        raise RuntimeError(f"{char_id}: alpha tidak biner")
    if len(unique_opaque) > 32:
        raise RuntimeError(f"{char_id}: warna ({len(unique_opaque)}) > 32")

    sheet_rows: list[list[Rgba]] = [[transparent for _ in range(SHEET_W)] for _ in range(SHEET_H)]
    for idx, frame in enumerate(frames_rgba):
        col = idx % COLS
        row = idx // COLS
        ox = col * FRAME_W
        oy = row * FRAME_H
        for fy in range(FRAME_H):
            for fx in range(FRAME_W):
                sheet_rows[oy + fy][ox + fx] = frame[fy][fx]

    out_dir = ASSETS_CHAR_DIR / char_id
    out_dir.mkdir(parents=True, exist_ok=True)
    PREVIEW_DIR.mkdir(parents=True, exist_ok=True)

    write_rgba_png(out_dir / "sheet.png", SHEET_W, SHEET_H, sheet_rows)
    write_rgba_png(out_dir / "icon.png", FRAME_W, FRAME_H, frames_rgba[0])
    (out_dir / f"{char_id}.json").write_text(
        json.dumps(build_metadata(char_id), indent=2) + "\n",
        encoding="utf-8",
    )

    scale = 2
    pw = COLS * FRAME_W * scale
    ph = ROWS * FRAME_H * scale
    tile = 16
    c_a: Rgba = (38, 30, 52, 255)
    c_b: Rgba = (28, 22, 40, 255)
    preview = [
        [c_a if ((x // tile + y // tile) % 2 == 0) else c_b for x in range(pw)]
        for y in range(ph)
    ]
    for y in range(SHEET_H):
        for x in range(SHEET_W):
            rgba = sheet_rows[y][x]
            if rgba[3] == 0:
                continue
            for dy in range(scale):
                for dx in range(scale):
                    preview[y * scale + dy][x * scale + dx] = rgba
    write_rgba_png(PREVIEW_DIR / f"preview_{char_id}.png", pw, ph, preview)
    print(f"Generated {char_id} ({SHEET_W}x{SHEET_H}, {TOTAL_FRAMES} frames, {len(unique_opaque)} colors, binary_alpha={binary_alpha})")


def main() -> int:
    palette = load_palette()
    lust_palette = dict(palette)
    for key, hex_val in LUST_PINK_OVERRIDES.items():
        lust_palette[key] = hex_to_rgba(hex_val)

    render_bot("gluttony_bot", render_gluttony_frame, palette)
    render_bot("wrath_bot", render_wrath_frame, palette)
    render_bot("envy_bot", render_envy_frame, palette)
    render_bot("lust_bot", render_lust_frame, lust_palette)
    render_bot("pride_bot", render_pride_frame, palette)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
