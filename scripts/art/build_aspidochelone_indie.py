#!/usr/bin/env python3
"""Detailed Hand-Crafted Chunky Indie Pixel-Art Generator untuk **SAGA Aspidochelone** (`160x92` / `160x112`).

Terinspirasi langsung dari 3 acuan indie pixel-art (`d010.jpg` + `9beb.jpg` + `b608.jpg`),
ditingkatkan kepadatan detailnya sambil tetap menjaga grid piksel chunky sejati & palet 25 warna:
- **Pulau Cangkang Berdetail Tinggi:** tebing batu bertingkat, reruntuhan pilar & gerbang batu kuno
  berukir rune Norse cyan, bunga emas & jamur bioluminesen mungil di sela lumut (`d010.jpg`), 4 pohon
  pinus beranting tajam, akar & sulur lumut menjuntai lepas, teritip (*barnacles*) di tepi cangkang,
  dan 2 air terjun bertingkat berbusa!
- **Tengkorak Kura-Kura Naga Tulang Berdetail:** lubang hidung gelap, jahitan retakan tulang tengkorak,
  paruh kait tajam, alis baja berduri, sirip kristal cyan berlapis menyapu ke belakang, serta rahang
  menganga eldritch (`9beb.jpg`) dengan deretan gigi tulang, lipatan tenggorokan crimson-plum dalam,
  untaian energi vertikal, & bola bara spirit cyan!
- **Sirip Dayung & Ekor Berdetail:** sisik berlian bertumpuk, teritip di tepi depan sirip, cakar
  tulang melengkung, perut plastron berretak + helai rumput laut menggantung, & ekor berduri kristal!

Output:
1. `props/aspidochelone_full`  (160x112, 4x1 = 640x112, anchor 80,104, `idle` 4 frame — Full-Body Dry-Land)
2. `props/aspidochelone_boss`  (160x92,  4x2 = 640x184, anchor 80,83,  `emerge` + `thrash` 8 frame)
3. `props/aspidochelone_intro` (160x92,  4x4 = 640x368, anchor 80,83,  `intro_bite` 16 frame — 4 Babak!)
"""

from __future__ import annotations

import json
import math
from pathlib import Path
from typing import Optional

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
PROPS_DIR = ROOT / "app" / "src" / "main" / "assets" / "props"

Rgba = tuple[int, int, int, int]
Canvas = list[list[Optional[str]]]
Pt = tuple[float, float]

# Palet 25 warna terkurasi (d010.jpg + 9beb.jpg + b608.jpg <= 32 warna!)
PAL: dict[str, Rgba] = {
    # Tinta bayangan plum pekat (selout & celah terdalam)
    "k":  (18, 14, 30, 255),
    "p0": (31, 24, 48, 255),
    "p1": (52, 38, 72, 255),
    # Rongga tenggorokan merah-plum eldritch (9beb.jpg!)
    "m0": (96, 24, 52, 255),
    "m1": (154, 42, 68, 255),
    # Kulit purba, tebing batu & pinggiran cangkang taupe-plum hangat (d010.jpg!)
    "b0": (74, 56, 74, 255),
    "b1": (112, 86, 100, 255),
    "b2": (156, 126, 130, 255),
    # Lumut & hutan pulau zamrud (5 tingkat, exact d010.jpg!)
    "g0": (26, 54, 56, 255),
    "g1": (44, 96, 66, 255),
    "g2": (76, 158, 72, 255),
    "g3": (134, 206, 86, 255),
    "g4": (204, 234, 118, 255),
    # Aksen hangat bunga lumut & mata bara emas (seperti titik kuning-oranye di d010.jpg!)
    "y0": (196, 116, 44, 255),
    "y1": (244, 198, 86, 255),
    # Tengkorak kura-kura tulang putih pucat & teritip (4 tingkat, exact d010.jpg!)
    "s0": (106, 112, 134, 255),
    "s1": (164, 178, 194, 255),
    "s2": (218, 232, 232, 255),
    "s3": (248, 252, 250, 255),
    # Kristal sirip, rune Norse & api spiritual neon cyan-mint (3 tingkat!)
    "c0": (30, 134, 146, 255),
    "c1": (74, 234, 210, 255),
    "c2": (192, 255, 246, 255),
    # Air terjun & ombak danau (3 tingkat)
    "w0": (28, 58, 112, 255),
    "w1": (62, 124, 198, 255),
    "w2": (150, 214, 246, 255),
}


def new_canvas(w: int, h: int) -> Canvas:
    return [[None for _ in range(w)] for _ in range(h)]


def put(c: Canvas, x: int, y: int, k: Optional[str]) -> None:
    if k is None:
        return
    if 0 <= x < len(c[0]) and 0 <= y < len(c):
        c[y][x] = k


def composite(dst: Canvas, src: Canvas) -> None:
    for y in range(len(dst)):
        dr, sr = dst[y], src[y]
        for x in range(len(dr)):
            if sr[x] is not None:
                dr[x] = sr[x]


def clip_below(c: Canvas, max_y: int) -> None:
    for y in range(max(0, max_y + 1), len(c)):
        row = c[y]
        for x in range(len(row)):
            row[x] = None


def selective_outline(layer: Canvas, dark_col: str = "k", bright_keys: set[str] | None = None) -> Canvas:
    h, w = len(layer), len(layer[0])
    out = [row[:] for row in layer]
    bright = bright_keys or {"c1", "c2"}
    for y in range(1, h - 1):
        for x in range(1, w - 1):
            if layer[y][x] is not None:
                continue
            nbrs = []
            for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                v = layer[y + dy][x + dx]
                if v is not None and v != dark_col:
                    nbrs.append(v)
            if not nbrs:
                continue
            if all(v in bright for v in nbrs):
                continue
            out[y][x] = dark_col
    return out


def blob(c: Canvas, cx: float, cy: float, rx: float, ry: float, col: str, jitter_seed: int = 0) -> None:
    x0 = max(1, int(math.floor(cx - rx - 1)))
    x1 = min(len(c[0]) - 2, int(math.ceil(cx + rx + 1)))
    y0 = max(1, int(math.floor(cy - ry - 1)))
    y1 = min(len(c) - 2, int(math.ceil(cy + ry + 1)))
    for y in range(y0, y1 + 1):
        ny = (y - cy) / max(0.5, ry)
        for x in range(x0, x1 + 1):
            nx = (x - cx) / max(0.5, rx)
            n = ((((x * 37 + y * 91 + jitter_seed * 17) ^ (x * 13)) & 15) / 15.0 - 0.5) * 0.24
            if nx * nx + ny * ny <= 1.0 + n:
                c[y][x] = col


def line_px(c: Canvas, x0: float, y0: float, x1: float, y1: float, col: str, thick: int = 1) -> None:
    steps = max(1, int(math.ceil(math.hypot(x1 - x0, y1 - y0) * 1.5)))
    for i in range(steps + 1):
        t = i / float(steps)
        px = int(round(x0 + (x1 - x0) * t))
        py = int(round(y0 + (y1 - y0) * t))
        put(c, px, py, col)
        if thick >= 2:
            put(c, px + 1, py, col)
            put(c, px, py + 1, col)


def fill_poly(c: Canvas, pts: list[Pt], col: str) -> None:
    if len(pts) < 3:
        return
    h, w = len(c), len(c[0])
    min_y = max(1, int(math.floor(min(p[1] for p in pts))))
    max_y = min(h - 2, int(math.ceil(max(p[1] for p in pts))))
    n = len(pts)
    for y in range(min_y, max_y + 1):
        py = y + 0.5
        xs: list[float] = []
        for i in range(n):
            x0, y0 = pts[i]
            x1, y1 = pts[(i + 1) % n]
            if (y0 <= py < y1) or (y1 <= py < y0):
                xs.append(x0 + (py - y0) * (x1 - x0) / (y1 - y0))
        xs.sort()
        for k in range(0, len(xs) - 1, 2):
            sx0 = max(1, int(math.ceil(xs[k])))
            sx1 = min(w - 2, int(math.floor(xs[k + 1])))
            for x in range(sx0, sx1 + 1):
                c[y][x] = col


def sample_cubic(p0: Pt, p1: Pt, p2: Pt, p3: Pt, steps: int = 20) -> list[Pt]:
    out: list[Pt] = []
    for i in range(steps + 1):
        t = i / float(steps)
        u = 1.0 - t
        out.append((
            u**3 * p0[0] + 3 * u**2 * t * p1[0] + 3 * u * t**2 * p2[0] + t**3 * p3[0],
            u**3 * p0[1] + 3 * u**2 * t * p1[1] + 3 * u * t**2 * p2[1] + t**3 * p3[1],
        ))
    return out


# ============================================================================
# DETAILED CHUNKY INDIE PIXEL-ART ASPIDOCHELONE (160x92 / 160x112)
# ============================================================================

def _draw_crystal_spire(c: Canvas, bx: int, by: int, h: int, tilt: int, bright: bool) -> None:
    """Kristal rune cyan berlapis dengan faset gelap-terang + percikan cahaya lepas!"""
    tx = bx + tilt
    ty = by - h
    fill_poly(c, [(bx - 4, by), (bx + 3, by), (tx + 2, ty + 4), (tx, ty), (bx - 3, by - h // 2)], "p1")
    fill_poly(c, [(bx - 3, by - 1), (bx + 2, by - 1), (tx + 1, ty + 3), (tx, ty), (bx - 2, by - h // 2)], "c0")
    fill_poly(c, [(bx - 1, by - 1), (bx + 1, by - 2), (tx + 1, ty + 2), (tx, ty)], "c1")
    # Faset tajam putih-mint di sisi cahaya
    line_px(c, bx - 1, by - h // 2, tx, ty, "c2")
    put(c, tx, ty, "s3" if bright else "c2")
    if bright:
        put(c, tx + (1 if tilt >= 0 else -1), ty - 2, "c1")
        put(c, tx - (1 if tilt >= 0 else -1), ty - 3, "c2")


def _draw_rune_monolith(c: Canvas, bx: int, by: int, h: int, bright: bool) -> None:
    """Batu monolith Norse kuno berlumut dengan ukiran rune cyan menyala di tengah tebing pulau!"""
    fill_poly(c, [(bx - 4, by), (bx - 3, by - h + 2), (bx, by - h), (bx + 3, by - h + 3), (bx + 4, by)], "p0")
    fill_poly(c, [(bx - 3, by - 1), (bx - 2, by - h + 2), (bx, by - h + 1), (bx + 2, by - h + 3), (bx + 2, by - 1)], "b0")
    line_px(c, bx - 2, by - h + 2, bx - 2, by - 2, "b2")  # Bevel cahaya kiri
    # Lumut menempel di puncak & pangkal batu
    put(c, bx - 1, by - h + 1, "g2")
    put(c, bx, by - h + 1, "g3")
    put(c, bx - 3, by - 1, "g1")
    put(c, bx + 3, by - 1, "g0")
    # Ukiran rune Norse cyan vertikal
    r_col = "c2" if bright else "c1"
    line_px(c, bx, by - h + 4, bx, by - 3, r_col)
    put(c, bx - 1, by - h + 5, "c1")
    put(c, bx + 1, by - h + 6, r_col)
    put(c, bx - 1, by - 5, "c0" if not bright else "c1")
    put(c, bx + 1, by - 4, r_col)
    if bright:
        put(c, bx, by - h - 2, "c2")


def _draw_pine_cluster(c: Canvas, bx: int, by: int, height: int, phase: int) -> None:
    """Pohon pinus indie chunky berdetail ranting bertingkat + bayangan batang + pucuk terang."""
    sway = 1 if phase == 1 else (-1 if phase == 3 else 0)
    line_px(c, bx, by, bx, by - 3, "p0")
    put(c, bx - 1, by - 1, "b0")
    tiers = 4 if height >= 14 else 3
    for tier in range(tiers):
        ty = by - 3 - int(tier * (height - 3) / float(tiers))
        tw = max(1, (tiers - tier) + (1 if height >= 14 else 0))
        sx = bx + (sway if tier >= tiers - 2 else 0)
        for dx in range(-tw, tw + 1):
            col = "g0" if dx > 1 else ("g2" if dx < 0 else "g1")
            put(c, sx + dx, ty, col)
            if abs(dx) < tw:
                put(c, sx + dx, ty - 1, "g3" if dx <= 0 else "g1")
        # Ranting mencuat organik di ujung cabang
        if tier in (0, 1):
            put(c, sx - tw - 1, ty + 1, "g0")
            put(c, sx + tw + 1, ty + 1, "p0")
    put(c, bx + sway, by - height, "g4")
    put(c, bx + sway, by - height + 1, "g3")


def _draw_island_shell(
    target: Canvas,
    cx: float,
    cy: float,
    phase: int,
    boost_glow: bool,
    with_waterfall: bool = True,
    max_y: Optional[int] = None,
) -> None:
    """Cangkang Pulau Aspidochelone kaya detail (tebing batu, gerbang reruntuhan, monolith rune,
    4 pohon pinus, bunga emas lumut, teritip cangkang, akar menjuntai, & 2 air terjun bertingkat!).
    """
    w, h = len(target[0]), len(target)
    layer = new_canvas(w, h)

    # 1. Siluet gunung-pulau asimetris bergerigi bertingkat!
    blob(layer, cx - 2, cy + 3, 44, 22, "p0", jitter_seed=1)
    blob(layer, cx - 10, cy - 10, 28, 20, "p0", jitter_seed=2)
    blob(layer, cx + 13, cy - 4, 26, 17, "p1", jitter_seed=3)
    blob(layer, cx - 5, cy - 5, 35, 19, "g0", jitter_seed=4)

    # Tebing batu pucat-plum berlapis & celah karang curam di sisi gunung pulau!
    fill_poly(layer, [(cx - 30, cy - 8), (cx - 16, cy - 29), (cx - 2, cy - 26), (cx + 9, cy - 12), (cx + 12, cy + 6), (cx - 28, cy + 6)], "p1")
    fill_poly(layer, [(cx - 25, cy - 10), (cx - 14, cy - 26), (cx - 4, cy - 24), (cx + 5, cy - 12), (cx + 6, cy + 4), (cx - 22, cy + 4)], "b0")
    # Faset tebing batu terang & garis retakan vertikal
    for rx_c, ry_c, rh_c in ((-20, -14, 12), (-10, -22, 16), (2, -16, 14), (16, -8, 12)):
        line_px(layer, cx + rx_c, cy + ry_c, cx + rx_c - 1, cy + ry_c + rh_c, "b1")
        line_px(layer, cx + rx_c - 1, cy + ry_c, cx + rx_c - 2, cy + ry_c + rh_c // 2, "b2")
        line_px(layer, cx + rx_c + 2, cy + ry_c + 2, cx + rx_c + 2, cy + ry_c + rh_c, "p0")

    # 2. Pinggiran cangkang purba taupe-plum bersegmen + retakan & teritip (barnacles) putih mungil!
    rim_plates = ((-36, 10), (-26, 14), (-15, 16), (-3, 18), (9, 17), (20, 14), (30, 10), (37, 5))
    for idx_r, (rx, ry) in enumerate(rim_plates):
        blob(layer, cx + rx, cy + ry, 6.4, 4.4, "p1", jitter_seed=10 + idx_r)
        blob(layer, cx + rx, cy + ry - 0.5, 5.6, 3.6, "b0", jitter_seed=15 + idx_r)
        blob(layer, cx + rx - 1, cy + ry - 1.5, 4.0, 2.4, "b1", jitter_seed=20 + idx_r)
        put(layer, int(cx + rx - 2), int(cy + ry - 2), "b2")
        put(layer, int(cx + rx - 1), int(cy + ry - 2), "b2")
        # Garis sambungan pelat gelap
        line_px(layer, cx + rx + 5, cy + ry - 2, cx + rx + 4, cy + ry + 3, "k")
        # Teritip purba putih-abu mungil menempel di pelat cangkang
        if idx_r in (1, 3, 5):
            put(layer, int(cx + rx + 1), int(cy + ry + 1), "s1")
            put(layer, int(cx + rx + 2), int(cy + ry + 1), "s2")
            put(layer, int(cx + rx + 1), int(cy + ry + 2), "s0")

    # 3. Klaster lumut tebal bertumpuk dengan detail rumput, bunga emas & jamur bercahaya (d010.jpg!)
    moss_clusters = [
        (-30, 2, 10, 6, "g0", "g1", "g2"),
        (-21, -9, 11, 7, "g1", "g2", "g3"),
        (-10, -19, 13, 8, "g1", "g2", "g3"),
        (5, -14, 11, 7, "g1", "g2", "g3"),
        (19, -6, 10, 6, "g0", "g1", "g2"),
        (-11, 4, 13, 7, "g0", "g1", "g2"),
        (9, 4, 12, 6, "g0", "g1", "g2"),
        (25, 2, 9, 5, "g0", "g1", "g2"),
    ]
    for i_m, (mx, my, rx, ry, c_dark, c_mid, c_hi) in enumerate(moss_clusters):
        blob(layer, cx + mx, cy + my, rx, ry, c_dark, jitter_seed=30 + i_m)
        blob(layer, cx + mx - 1.5, cy + my - 1.5, rx * 0.72, ry * 0.66, c_mid, jitter_seed=40 + i_m)
        blob(layer, cx + mx - 3.0, cy + my - 2.5, rx * 0.42, ry * 0.36, c_hi, jitter_seed=50 + i_m)
        if i_m in (1, 2, 3, 5):
            put(layer, int(cx + mx - 4), int(cy + my - 3), "g4")
            put(layer, int(cx + mx - 3), int(cy + my - 4), "g4")
    # Titik bunga emas/lumut hangat (persis aksen titik kuning di d010.jpg!) & jamur cyan kecil!
    for fx, fy in ((-15, -16), (-6, -21), (8, -12), (-18, 2)):
        put(layer, int(cx + fx), int(cy + fy), "y0")
        put(layer, int(cx + fx - 1), int(cy + fy - 1), "y1")
    for mx_s, my_s in ((-25, 6), (2, 7), (21, 5)):
        put(layer, int(cx + mx_s), int(cy + my_s), "c1")
        put(layer, int(cx + mx_s), int(cy + my_s + 1), "s1")

    # 4. Gerbang Reruntuhan Batu Kuno & 2 Batu Monolith Rune Norse di atas tebing pulau!
    _draw_rune_monolith(layer, int(cx - 18), int(cy - 9), 11, boost_glow)
    _draw_rune_monolith(layer, int(cx + 10), int(cy - 11), 12, boost_glow)
    # Anak tangga batu berlumut kecil menuju monolith tengah
    for st_i in range(4):
        sx_t = int(cx - 5 + st_i * 2)
        sy_t = int(cy - 10 + st_i * 2)
        line_px(layer, sx_t - 2, sy_t, sx_t + 2, sy_t, "b2")
        line_px(layer, sx_t - 2, sy_t + 1, sx_t + 2, sy_t + 1, "p0")

    # 5. Empat Pohon Pinus Indie & Tiga Kristal Rune Cyan-Mint Menjulang Bebas di Puncak!
    _draw_pine_cluster(layer, int(cx - 28), int(cy - 5), 11, phase)
    _draw_pine_cluster(layer, int(cx - 12), int(cy - 22), 16, (phase + 1) % 4)
    _draw_pine_cluster(layer, int(cx - 3), int(cy - 20), 12, (phase + 2) % 4)
    _draw_pine_cluster(layer, int(cx + 17), int(cy - 11), 11, (phase + 3) % 4)

    _draw_crystal_spire(layer, int(cx - 22), int(cy - 13), 12, -5, boost_glow)
    _draw_crystal_spire(layer, int(cx + 2), int(cy - 21), 16, 2, boost_glow)
    _draw_crystal_spire(layer, int(cx + 24), int(cy - 6), 12, 6, boost_glow)

    # 6. Sulur akar, lumut menggantung & helai rumput lepas memecah siluet luar (d010.jpg!)
    fray_sway = 1 if phase in (1, 2) else 0
    for fx, fy, flen in ((-41, 4, 6), (-34, 14, 7), (-22, 18, 6), (-8, 21, 7), (16, 19, 6), (29, 13, 5)):
        for st in range(flen):
            put(layer, int(cx + fx + (fray_sway if st >= flen - 2 else 0)), int(cy + fy + st), "k" if st == flen - 1 else ("g0" if st % 2 == 0 else "p0"))
    for gx, gy in ((-34, -4), (-26, -15), (-16, -28), (-2, -26), (12, -20), (24, -12)):
        put(layer, int(cx + gx), int(cy + gy), "g2")
        put(layer, int(cx + gx + (1 if gx > 0 else -1)), int(cy + gy - 1), "g3")
        put(layer, int(cx + gx + (2 if gx > 0 else -2)), int(cy + gy - 2), "g4" if (gx + phase) % 2 == 0 else "g2")

    # 7. Dua Air Terjun Bertingkat Berbusa Mengalir Melewati Undakan Tebing Cangkang!
    if with_waterfall:
        streams = [
            [(-20, -4), (-21, 0), (-21, 4), (-23, 7), (-23, 12), (-24, 16)],
            [(6, -6), (7, -2), (8, 2), (8, 6), (10, 10), (10, 15), (11, 18)],
        ]
        for pts_w in streams:
            for j in range(len(pts_w) - 1):
                x0, y0 = cx + pts_w[j][0], cy + pts_w[j][1]
                x1, y1 = cx + pts_w[j + 1][0], cy + pts_w[j + 1][1]
                col = "s3" if ((j - phase) % 3 == 0) else ("c2" if ((j - phase) % 3 == 1) else "w2")
                line_px(layer, x0, y0, x1, y1, col)
                line_px(layer, x0 + 1, y0, x1 + 1, y1, "w1" if j % 2 == 0 else "w2")
            # Busa cipratan di undakan tengah & ujung bawah air terjun!
            mx_w, my_w = int(cx + pts_w[2][0]), int(cy + pts_w[2][1])
            put(layer, mx_w - 1, my_w, "s3")
            put(layer, mx_w + 2, my_w, "w2")
            ex, ey = int(cx + pts_w[-1][0]), int(cy + pts_w[-1][1])
            put(layer, ex - 2, ey, "w2")
            put(layer, ex - 1, ey, "s3")
            put(layer, ex + 1, ey, "s3")
            put(layer, ex + 2, ey, "w2")
            put(layer, ex, ey + 1, "c2" if phase % 2 == 0 else "s3")

    if max_y is not None:
        clip_below(layer, max_y)
    composite(target, selective_outline(layer, "k"))


def _draw_bone_skull_head(
    target: Canvas,
    hx: float,
    hy: float,
    phase: int,
    roar: float,
    max_y: Optional[int] = None,
) -> None:
    """Tengkorak Kura-Kura Naga Tulang Putih Berdetail Tinggi (d010.jpg skull + 9beb.jpg eldritch jaw!)."""
    w, h = len(target[0]), len(target)
    layer = new_canvas(w, h)

    # 1. Leher berotot bersisik berlian + teritip + sulur lumut menggantung
    neck_pts = sample_cubic((hx - 26, hy + 10), (hx - 18, hy + 12), (hx - 10, hy + 5), (hx - 3, hy + 2), steps=16)
    for i, (nx, ny) in enumerate(neck_pts):
        u = i / 16.0
        blob(layer, nx, ny, 9.2 - u * 1.8, 7.6 - u * 1.2, "p1" if i % 3 == 0 else "b0", jitter_seed=i)
        blob(layer, nx, ny - 2.5, 7.4 - u * 1.4, 4.4, "g0" if i % 2 == 0 else "g1", jitter_seed=i + 9)
        if i % 3 == 1:
            put(layer, int(nx), int(ny - 4), "g2")
            put(layer, int(nx - 1), int(ny + 2), "b2")  # Garis sisik leher bawah
        blob(layer, nx, ny + 4, 6.2 - u, 2.8, "b1" if i % 2 else "b2", jitter_seed=i + 17)
    # Teritip kecil & sulur lumut leher
    put(layer, int(hx - 17), int(hy + 7), "s1")
    put(layer, int(hx - 16), int(hy + 7), "s2")
    for lx, ll in ((-20, 4), (-14, 5), (-9, 3)):
        for st in range(ll):
            put(layer, int(hx + lx), int(hy + 14 + st), "k" if st == ll - 1 else "g0")

    # 2. Rahang Terbuka Eldritch (`9beb.jpg`!): rongga tenggorokan crimson-plum berlapis + untaian arwah cyan!
    j_drop = int(round(roar * 19.0))
    if j_drop >= 2:
        fill_poly(layer, [
            (hx + 2, hy + 2), (hx + 23, hy + 2),
            (hx + 22, hy + 7 + j_drop), (hx + 3, hy + 10 + j_drop * 0.72),
        ], "k")
        fill_poly(layer, [
            (hx + 4, hy + 4), (hx + 20, hy + 4),
            (hx + 18, hy + 6 + j_drop), (hx + 5, hy + 8 + j_drop * 0.72),
        ], "p0")
        # Lipatan otot tenggorokan merah-plum eldritch (`9beb.jpg`!)
        fill_poly(layer, [
            (hx + 5, hy + 5), (hx + 11, hy + 5),
            (hx + 10, hy + 5 + j_drop), (hx + 5, hy + 6 + j_drop * 0.8),
        ], "m0")
        line_px(layer, hx + 6, hy + 5, hx + 6, hy + 5 + j_drop * 0.85, "m1")
        line_px(layer, hx + 18, hy + 4, hx + 17, hy + 5 + j_drop * 0.9, "m0")
        # Inti api spiritual cyan menyilaukan jauh di tenggorokan
        if roar > 0.45:
            blob(layer, hx + 12, hy + 7 + j_drop * 0.42, 5.8, 4.5 + roar * 2.2, "c0", jitter_seed=phase)
            blob(layer, hx + 13, hy + 7 + j_drop * 0.42, 3.6, 2.8 + roar * 1.2, "c1", jitter_seed=phase + 3)
            blob(layer, hx + 13, hy + 7 + j_drop * 0.42, 1.8, 1.5, "c2", jitter_seed=phase + 5)
            put(layer, int(hx + 13), int(hy + 7 + j_drop * 0.42), "s3")
        # 3 untaian liur/energi arwah vertikal (`9beb.jpg`!)
        for sx, col_s in ((8, "m1"), (13, "c1"), (18, "c2" if roar > 0.6 else "p1")):
            line_px(layer, hx + sx, hy + 4, hx + sx, hy + 6 + j_drop, col_s)

    # Rahang bawah tulang pucat tajam berduri dagu!
    fill_poly(layer, [
        (hx - 2, hy + 6), (hx + 10, hy + 8 + j_drop * 0.55),
        (hx + 24, hy + 6 + j_drop), (hx + 21, hy + 11 + j_drop),
        (hx + 8, hy + 14 + j_drop * 0.68), (hx - 4, hy + 11),
    ], "s0")
    fill_poly(layer, [
        (hx + 5, hy + 8 + j_drop * 0.55), (hx + 23, hy + 6 + j_drop),
        (hx + 20, hy + 10 + j_drop), (hx + 8, hy + 12 + j_drop * 0.68),
    ], "s1")
    line_px(layer, hx + 10, hy + 11 + j_drop * 0.7, hx + 21, hy + 8 + j_drop, "s2")
    put(layer, int(hx + 22), int(hy + 7 + j_drop), "s3")
    # Duri dagu tulang di bawah rahang
    put(layer, int(hx + 12), int(hy + 14 + j_drop * 0.72), "s2")
    put(layer, int(hx + 6), int(hy + 13 + j_drop * 0.6), "s1")

    # 3. Tengkorak Atas Tulang Putih Berdetail: pelat alis menonjol, lubang hidung, retakan tulang & paruh kait!
    fill_poly(layer, [
        (hx - 12, hy - 3), (hx - 6, hy - 14), (hx + 8, hy - 14),
        (hx + 19, hy - 9), (hx + 29, hy - 2), (hx + 30, hy + 6),  # Paruh kait tajam!
        (hx + 25, hy + 8), (hx + 21, hy + 4), (hx + 7, hy + 5), (hx - 8, hy + 6),
    ], "s0")
    fill_poly(layer, [
        (hx - 9, hy - 5), (hx - 3, hy - 13), (hx + 9, hy - 13),
        (hx + 19, hy - 8), (hx + 28, hy - 1), (hx + 27, hy + 5),
        (hx + 20, hy + 2), (hx + 8, hy + 3), (hx - 5, hy + 3),
    ], "s1")
    fill_poly(layer, [
        (hx - 5, hy - 11), (hx + 9, hy - 12), (hx + 19, hy - 7),
        (hx + 27, hy - 1), (hx + 18, hy - 2), (hx + 3, hy - 5),
    ], "s2")
    # Puncak dahi & batang hidung tulang putih paling terang + jahitan retakan tengkorak!
    line_px(layer, hx - 2, hy - 11, hx + 18, hy - 6, "s3")
    line_px(layer, hx + 2, hy - 10, hx + 24, hy - 2, "s3")
    put(layer, int(hx + 28), int(hy + 1), "s3")
    put(layer, int(hx + 28), int(hy + 4), "s2")
    # Garis retakan jahitan tulang & lubang hidung gelap tajam
    line_px(layer, hx + 2, hy - 11, hx + 1, hy - 6, "s0")
    line_px(layer, hx + 16, hy - 7, hx + 14, hy - 3, "s0")
    put(layer, int(hx + 24), int(hy - 2), "k")
    put(layer, int(hx + 23), int(hy - 2), "p0")
    # Duri pipi tulang di samping rahang
    fill_poly(layer, [(hx - 4, hy + 3), (hx - 11, hy + 6), (hx - 6, hy + 7)], "s1")
    put(layer, int(hx - 11), int(hy + 6), "s2")

    # Deretan gigi tulang bergerigi tajam (atas & bawah)
    for tx in (9, 13, 17, 21):
        put(layer, int(hx + tx), int(hy + 5), "s3")
        if j_drop >= 4:
            put(layer, int(hx + tx), int(hy + 6), "s2")
            put(layer, int(hx + tx - 1), int(hy + 6 + j_drop), "s3")
            put(layer, int(hx + tx - 1), int(hy + 5 + j_drop), "s2")

    # 4. Sirip Mahkota Kristal Cyan-Mint Berlapis Menyapu Lebar ke Belakang (d010.jpg!)
    crest_specs = [
        ((-4, -12), (-20, -21), (-14, -12), (-5, -7)),
        ((-8, -6), (-23, -11), (-16, -4), (-7, 0)),
        ((-6, -1), (-17, 0), (-12, 4), (-5, 4)),
    ]
    for p0, p1, p2, p3 in crest_specs:
        fill_poly(layer, [(hx + p0[0], hy + p0[1]), (hx + p1[0], hy + p1[1]), (hx + p2[0], hy + p2[1]), (hx + p3[0], hy + p3[1])], "c0")
        fill_poly(layer, [(hx + p0[0] - 1, hy + p0[1]), (hx + p1[0] + 1, hy + p1[1] + 1), (hx + p2[0] + 1, hy + p2[1] - 1)], "c1")
        line_px(layer, hx + p0[0] - 1, hy + p0[1], hx + p1[0], hy + p1[1], "c2")
        put(layer, int(hx + p1[0]), int(hy + p1[1]), "s3" if roar > 0.3 else "c2")

    # Rumbai lumut gelap menyatu organik di pangkal tengkorak belakang
    for mx, my in ((-11, -8), (-13, -4), (-10, 2), (-12, 5)):
        put(layer, int(hx + mx), int(hy + my), "g1")
        put(layer, int(hx + mx - 1), int(hy + my + 1), "g0")

    # 5. Rongga Mata Miring Garang + Mata Neon Cyan-Emas Menyilaukan!
    fill_poly(layer, [(hx + 5, hy - 6), (hx + 16, hy - 4), (hx + 14, hy + 1), (hx + 6, hy - 1)], "k")
    put(layer, int(hx + 9), int(hy - 3), "c0")
    put(layer, int(hx + 10), int(hy - 3), "c1")
    put(layer, int(hx + 11), int(hy - 2), "s3")
    put(layer, int(hx + 12), int(hy - 2), "c1")
    if roar > 0.4:
        put(layer, int(hx + 8), int(hy - 3), "c2")
        put(layer, int(hx + 13), int(hy - 2), "c2")
        put(layer, int(hx + 15), int(hy - 2), "c1")

    # 6. Orb cahaya cyan + percikan energi berhamburan dari rahang saat roar!
    if roar > 0.5:
        for k_orb, (ox_o, oy_o) in enumerate(((30, 6), (37, 2), (33, 14), (27, 17))):
            sx = int(hx + ox_o + ((phase * 2 + k_orb * 3) % 7))
            sy = int(hy + oy_o + int(round(math.sin(phase * 1.57 + k_orb) * 2.5)))
            if 1 <= sx < w - 2 and 1 <= sy < h - 2:
                put(layer, sx, sy, "s3")
                put(layer, sx - 1, sy, "c1")
                put(layer, sx + 1, sy, "c1")
                put(layer, sx, sy - 1, "c0")
                put(layer, sx, sy + 1, "c0")

    if max_y is not None:
        clip_below(layer, max_y)
    composite(target, selective_outline(layer, "k"))


def _draw_flippers_and_tail(
    target: Canvas,
    cx: float,
    cy: float,
    phase: int,
    full_body: bool,
    max_y: Optional[int] = None,
) -> None:
    """Ekor berduri tulang-kristal + perut plastron retak + 4 sirip dayung bersisik berlian & bercakar!"""
    w, h = len(target[0]), len(target)
    sw = math.sin(phase * math.pi * 0.5)

    # 1. Ekor berduri panjang di kiri dengan ujung kristal cyan!
    tail = new_canvas(w, h)
    t_pts = sample_cubic(
        (cx - 35, cy + 10),
        (cx - 50, cy + 14 + sw * 2.2),
        (cx - 60, cy + 12 - sw * 1.8),
        (cx - 70, cy + 16 + sw * 3.0),
        steps=16,
    )
    for i, (tx, ty) in enumerate(t_pts):
        u = i / 16.0
        blob(tail, tx, ty, 6.2 * (1 - u * 0.65), 4.4 * (1 - u * 0.65), "p1" if i % 2 else "g0", jitter_seed=i)
        if i % 2 == 0 and u < 0.8:
            put(tail, int(tx), int(ty - 1), "g1")
        if i % 3 == 1 and u < 0.85:
            put(tail, int(tx), int(ty - 4), "s3")
            put(tail, int(tx), int(ty - 3), "s1")
    # Ujung tombak kristal cyan kecil di ujung ekor!
    etx, ety = int(t_pts[-1][0]), int(t_pts[-1][1])
    put(tail, etx - 1, ety, "c0")
    put(tail, etx - 2, ety, "c1")
    put(tail, etx - 3, ety - 1, "c2")
    if max_y is not None:
        clip_below(tail, max_y)
    composite(target, selective_outline(tail, "k"))

    # 2. Perut Plastron Bersegmen & Retak + Helai Rumput Laut (tampak utuh di Full-Body!)
    if full_body:
        belly = new_canvas(w, h)
        blob(belly, cx, cy + 18, 36, 11, "p1", jitter_seed=71)
        blob(belly, cx + 2, cy + 18, 31, 8.5, "b0", jitter_seed=72)
        blob(belly, cx + 4, cy + 17, 24, 6.0, "b1", jitter_seed=73)
        for sx in range(-24, 28, 7):
            line_px(belly, cx + sx, cy + 13, cx + sx - 2, cy + 25, "p0")
            put(belly, int(cx + sx + 2), int(cy + 17), "b2")
        # Helai rumput laut gelap menjuntai dari perut
        for kx, kl in ((-16, 6), (0, 8), (14, 5)):
            for st in range(kl):
                put(belly, int(cx + kx + (1 if (st + phase) % 3 == 0 else 0)), int(cy + 25 + st), "g0" if st < kl - 1 else "k")
        composite(target, selective_outline(belly, "k"))

        # 2 sirip sisi jauh (lebih gelap untuk kedalaman 2.5D)
        far_f = new_canvas(w, h)
        for fx0, fy0, fx1, fy1 in ((cx - 12, cy + 20, cx - 22, cy + 35), (cx + 28, cy + 17, cx + 40, cy + 35)):
            pts = sample_cubic((fx0, fy0), (fx0 + 3, fy0 + 8), (fx1 + 3, fy1 - 5), (fx1, fy1), steps=12)
            for i, (px_f, py_f) in enumerate(pts):
                blob(far_f, px_f, py_f, 5.5 - i * 0.28, 4.0 - i * 0.18, "p0" if i > 7 else "g0", jitter_seed=i)
        composite(target, selective_outline(far_f, "k"))

    # 3. Sirip Belakang & Sirip Dayung Depan Raksasa Bersisik Berlian + Teritip + Cakar Tulang!
    fl = new_canvas(w, h)
    # Sirip belakang kiri melengkung berotot
    rear_pts = sample_cubic(
        (cx - 29, cy + 15),
        (cx - 42, cy + 19 + sw * 1.5),
        (cx - 50, cy + 27 + sw * 2.4),
        (cx - 46, cy + 35 + sw * 3.0),
        steps=14,
    )
    for i, (fx, fy) in enumerate(rear_pts):
        u = i / 14.0
        blob(fl, fx, fy, 7.4 - u * 1.6, 5.6 - u * 1.0, "g0" if u > 0.55 else "g1", jitter_seed=i + 4)
        if i % 2 == 0:
            blob(fl, fx - 1, fy - 1, 3.0, 2.2, "g2", jitter_seed=i + 12)
            put(fl, int(fx - 1), int(fy - 1), "g3")
            put(fl, int(fx + 2), int(fy + 1), "p0")  # Celah sisik gelap
    rx, ry = rear_pts[-1]
    for cdx, cdy in ((-4, 0), (-1, 4), (4, 3)):
        line_px(fl, rx + cdx, ry + cdy, rx + cdx - 2, ry + cdy + 2, "s2")
        put(fl, int(rx + cdx - 2), int(ry + cdy + 2), "s3")

    # Sirip dayung depan raksasa bersisik berlian & teritip!
    front_pts = sample_cubic(
        (cx + 18, cy + 14),
        (cx + 17, cy + 28 - sw * 1.8),
        (cx + 3, cy + 39 - sw * 3.0),
        (cx - 18, cy + 46 - sw * 3.4),
        steps=18,
    )
    for i, (fx, fy) in enumerate(front_pts):
        u = i / 18.0
        bulge = math.sin(u * math.pi) * 3.4
        blob(fl, fx, fy, 7.0 + bulge - u * 3.5, 5.5 + bulge * 0.7 - u * 2.5, "g0" if u > 0.68 else "g1", jitter_seed=i + 20)
        if i % 2 == 0 and u < 0.85:
            blob(fl, fx - 1.5, fy - 1.5, 3.4 + bulge * 0.4, 2.4, "g2", jitter_seed=i + 30)
            put(fl, int(fx - 1.5), int(fy - 1.5), "g3")
            put(fl, int(fx + 2), int(fy + 1.5), "p0")
        if i in (5, 9):
            # Teritip putih mungil di tepi depan sirip
            put(fl, int(fx + 3), int(fy - 1), "s1")
            put(fl, int(fx + 4), int(fy - 1), "s2")
    fx_e, fy_e = front_pts[-1]
    line_px(fl, fx_e, fy_e, fx_e - 3, fy_e + 2, "s2")
    put(fl, int(fx_e - 3), int(fy_e + 2), "s3")
    put(fl, int(fx_e + 5), int(fy_e + 1), "s2")
    put(fl, int(fx_e + 6), int(fy_e + 1), "s3")

    if max_y is not None:
        clip_below(fl, max_y)
    composite(target, selective_outline(fl, "k"))


def _draw_chunky_wave(target: Canvas, base_y: int, phase: int, thrash: bool) -> None:
    w, h = len(target[0]), len(target)
    wl = new_canvas(w, h)
    ang = phase * (math.pi * 0.5)
    amp = 2.8 if thrash else 1.5
    for x in range(5, w - 5):
        u = (x - 5) / float(w - 10)
        edge = math.sin(u * math.pi) ** 0.35
        wy = int(round(base_y + math.sin(u * math.pi * 6.0 + ang) * amp * edge + math.cos(u * math.pi * 11.0 - ang) * (0.9 if thrash else 0.4)))
        bot = min(h - 2, base_y + 5)
        for y in range(wy, bot + 1):
            dy = y - wy
            col = "s3" if dy == 0 and ((x + phase) % 3 != 0) else ("w2" if dy <= 1 else ("w1" if dy <= 3 else "w0"))
            put(wl, x, y, col)
        if thrash and ((x + phase * 3) % 12 == 0):
            put(wl, x, wy - 2 - (x % 3), "s3")
            put(wl, x + 1, wy - 2 - (x % 3), "w2")
    composite(target, selective_outline(wl, "k", bright_keys=set()))


def _draw_mini_bobber(target: Canvas, bx: int, by: int) -> None:
    layer = new_canvas(len(target[0]), len(target))
    line_px(layer, bx + 15, max(2, by - 28), bx, by - 3, "w2")
    put(layer, bx, by - 3, "y1")
    put(layer, bx - 1, by - 2, "y0")
    put(layer, bx, by - 2, "y1")
    put(layer, bx + 1, by - 2, "y0")
    put(layer, bx - 1, by - 1, "s3")
    put(layer, bx, by - 1, "s3")
    put(layer, bx + 1, by - 1, "w2")
    put(layer, bx, by, "c1")
    composite(target, selective_outline(layer, "k", bright_keys=set()))


def _draw_chunky_splash(target: Canvas, cx: int, base_y: int, spread: int, height: int, phase: int) -> None:
    sl = new_canvas(len(target[0]), len(target))
    for k in (-3, -2, -1, 0, 1, 2, 3):
        hk = max(4, int(height * (1.0 - abs(k) * 0.16)))
        tx = cx + k * (spread // 3)
        ty = base_y - hk
        line_px(sl, cx + k * 2, base_y, tx, ty, "w2" if abs(k) > 1 else "c1", thick=2)
        put(sl, tx, ty - 1, "s3")
        put(sl, tx + (1 if k >= 0 else -1), ty - 3, "c2" if (k + phase) % 2 == 0 else "s3")
    clip_below(sl, base_y + 1)
    composite(target, selective_outline(sl, "k"))


def to_image(c: Canvas) -> Image.Image:
    h, w = len(c), len(c[0])
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        row = c[y]
        for x in range(w):
            v = row[x]
            if v is not None:
                px[x, y] = PAL[v]
    return im


def export_sheet(prop_id: str, fw: int, fh: int, cols: int, rows: int, ax: int, ay: int, frames: list[Image.Image], anims: dict) -> Path:
    sheet = Image.new("RGBA", (fw * cols, fh * rows), (0, 0, 0, 0))
    for i, fr in enumerate(frames):
        sheet.alpha_composite(fr, ((i % cols) * fw, (i // cols) * fh))
    out_dir = PROPS_DIR / prop_id
    out_dir.mkdir(parents=True, exist_ok=True)
    p = out_dir / "sheet.png"
    sheet.save(p, optimize=True)
    atlas = {
        "schemaVersion": 1,
        "id": prop_id,
        "image": "sheet.png",
        "frameWidth": fw,
        "frameHeight": fh,
        "columns": cols,
        "anchor": {"x": ax, "y": ay},
        "animations": anims,
        "wearables": [],
    }
    (out_dir / f"{prop_id}.json").write_text(json.dumps(atlas, indent=2) + "\n", encoding="utf-8")
    return p


def main() -> None:
    # 1. FULL-BODY DRY-LAND: props/aspidochelone_full (160x112, 4x1)
    fw_f, fh_f = 160, 112
    full_frames: list[Image.Image] = []
    for ph in range(4):
        c = new_canvas(fw_f, fh_f)
        bob = (0, -1, -2, -1)[ph]
        cx, cy = 74.0, 56.0 + bob
        _draw_flippers_and_tail(c, cx, cy, ph, full_body=True)
        _draw_island_shell(c, cx, cy, ph, boost_glow=(ph in (1, 2)), with_waterfall=True)
        _draw_bone_skull_head(c, cx + 48.0, cy + 3.0, ph, roar=0.0)
        full_frames.append(to_image(c))
    p1 = export_sheet(
        "aspidochelone_full", fw_f, fh_f, 4, 1, 80, 104, full_frames,
        {"idle": {"frames": [0, 1, 2, 3], "durationsMs": [180, 180, 180, 180], "fps": 5.56, "loop": True}},
    )
    print(f"OK aspidochelone_full  -> {p1.relative_to(ROOT)} ({fw_f * 4}x{fh_f}, 4 frames)")

    # 2. LAKE BOSS: props/aspidochelone_boss (160x92, 4x2 = emerge + thrash)
    fw_b, fh_b = 160, 92
    max_y = 81
    boss_frames: list[Image.Image] = []
    for idx in range(8):
        thrash = idx >= 4
        ph = idx % 4
        c = new_canvas(fw_b, fh_b)
        bob = int(round(math.sin(ph * math.pi * 0.5) * (2.4 if thrash else 1.4)))
        cx = 72.0 - (4.0 if thrash else 0.0)
        cy = (55.0 if thrash else 59.0) + bob
        _draw_flippers_and_tail(c, cx, cy, ph, full_body=False, max_y=max_y)
        _draw_island_shell(c, cx, cy, ph, boost_glow=thrash, with_waterfall=True, max_y=max_y)
        _draw_bone_skull_head(c, cx + 48.0, cy + (0.0 if thrash else 3.0), ph, roar=(1.0 if thrash else 0.0), max_y=max_y)
        _draw_chunky_wave(c, 82, ph, thrash)
        boss_frames.append(to_image(c))
    p2 = export_sheet(
        "aspidochelone_boss", fw_b, fh_b, 4, 2, 80, 83, boss_frames,
        {
            "emerge": {"frames": [0, 1, 2, 3], "durationsMs": [170, 170, 170, 170], "fps": 5.88, "loop": True},
            "thrash": {"frames": [4, 5, 6, 7], "durationsMs": [125, 125, 125, 125], "fps": 8.0, "loop": True},
        },
    )
    print(f"OK aspidochelone_boss  -> {p2.relative_to(ROOT)} ({fw_b * 4}x{fh_b * 2}, 8 frames)")

    # 3. 16-FRAME INTRO_BITE: props/aspidochelone_intro (160x92, 4x4 = 16 frames)
    intro_frames: list[Image.Image] = []
    bait_x, bait_y = 132, 78
    for f in range(16):
        ph = f % 4
        c = new_canvas(fw_b, fh_b)
        if f <= 3:
            t = f / 3.0
            _draw_mini_bobber(c, bait_x, bait_y + (1 if f % 2 else 0))
            cy = 98.0 - t * 14.0
            _draw_island_shell(c, 66.0, cy, ph, boost_glow=(f == 3), with_waterfall=False, max_y=max_y)
            _draw_chunky_wave(c, 82, ph, thrash=False)
        elif f <= 7:
            t = (f - 4) / 3.0
            _draw_mini_bobber(c, bait_x, bait_y + (2 if f % 2 else 0))
            shake = -1.5 if f % 2 == 0 else 1.5
            cx = 67.0 + shake
            cy = 81.0 - t * 21.0
            _draw_flippers_and_tail(c, cx, cy, ph, full_body=False, max_y=max_y)
            _draw_island_shell(c, cx, cy, ph, boost_glow=True, with_waterfall=(f >= 5), max_y=max_y)
            _draw_bone_skull_head(c, cx + 46.0, cy + 20.0 * (1.0 - t), ph, roar=0.18 * t, max_y=max_y)
            if f in (5, 6):
                _draw_chunky_splash(c, 118, max_y, 16, 20, ph)
            _draw_chunky_wave(c, 82, ph, thrash=(f >= 6))
        elif f <= 11:
            t = (f - 8) / 3.0
            if f == 8:
                _draw_mini_bobber(c, bait_x, bait_y + 1)
            lunge = math.sin(t * math.pi) * 7.0
            cx = 68.0 + lunge
            cy = 58.0 - t * 3.0
            roar_val = 1.0 if f in (8, 9, 11) else 0.15
            _draw_flippers_and_tail(c, cx, cy, ph, full_body=False, max_y=max_y)
            _draw_island_shell(c, cx, cy, ph, boost_glow=True, with_waterfall=True, max_y=max_y)
            _draw_bone_skull_head(c, cx + 47.0, cy + 1.0, ph, roar=roar_val, max_y=max_y)
            if f in (8, 9, 10):
                _draw_chunky_splash(c, bait_x - 5, max_y, 22, 30, ph)
            _draw_chunky_wave(c, 82, ph, thrash=True)
        else:
            intro_frames.append(boss_frames[4 + (f - 12)])
            continue
        intro_frames.append(to_image(c))

    p3 = export_sheet(
        "aspidochelone_intro", fw_b, fh_b, 4, 4, 80, 83, intro_frames,
        {"intro_bite": {"frames": list(range(16)), "durationsMs": [135] * 16, "fps": 7.4, "loop": False}},
    )
    print(f"OK aspidochelone_intro -> {p3.relative_to(ROOT)} ({fw_b * 4}x{fh_b * 4}, 16 frames)")


if __name__ == "__main__":
    main()
