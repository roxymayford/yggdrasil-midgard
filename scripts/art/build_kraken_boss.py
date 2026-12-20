#!/usr/bin/env python3
"""Generator deterministik sprite pixel-art 2.5D skala realistis untuk:
  1. props/kraken_boss (288x144 per frame, 8 frame grid 4x2 = 1152x288, anchor 144,128):
     - Selebar penuh Danau Bumi (9 tile x 32 px = 288 px)!
     - Klip `emerge` (frames 0..3, 6.0 fps, loop): mantel raksasa bergeliat di permukaan danau,
       mata emas membara, tentakel besar melengkung di air & buih ombak berdebur.
     - Klip `thrash` (frames 4..7, 8.0 fps, loop): Kraken mengamuk dahsyat saat bertarung /
       berhasil ditangkap, paruh terbuka, mata menyala garang, tentakel menghempas & ombak tinggi.
  2. items/shark_world.png (96x48) — Hiu raksasa pixel-art resolusi penuh (skala nyata 1.5x tinggi Devil).
  3. items/tuna_world.png  (64x32) — Ikan Tuna besar pixel-art resolusi penuh (skala nyata ~0.9x Devil).

Aturan visual (`art/palette.json` & `create-game-assets`):
- Palet terkurasi <= 32 warna per aset, hue-shifted, outline luar 1 px #120D18 ('k'),
  alpha biner 0/255, tanpa anti-aliasing, pencahayaan kiri-atas 225 deg.
"""

from __future__ import annotations

import json
import math
from pathlib import Path
from typing import Optional

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
ASSETS_DIR = ROOT / "app" / "src" / "main" / "assets"
KRAKEN_DIR = ASSETS_DIR / "props" / "kraken_boss"
ITEMS_DIR = ASSETS_DIR / "items"
OUT_DIR = ROOT / "art" / "out"

FRAME_W = 288
FRAME_H = 144
COLS = 4
ROWS = 2
ANCHOR_X = 144
ANCHOR_Y = 128

Rgba = tuple[int, int, int, int]
Canvas = list[list[Optional[str]]]
Pt = tuple[float, float]

# Palet Kraken Abyssal (26 warna <= 32, harmonis dengan palette.json)
KRAKEN_PALETTE: dict[str, Rgba] = {
    "k": (18, 13, 24, 255),      # Outline luar 1 px kanonik
    # Kulit abyssal ungu-merah tua (6 tingkat hue-shifted: indigo -> plum -> crimson highlight)
    "d0": (28, 16, 44, 255),
    "d1": (48, 24, 68, 255),
    "d2": (78, 30, 88, 255),
    "d3": (118, 38, 102, 255),
    "d4": (164, 52, 108, 255),
    "d5": (212, 88, 132, 255),
    # Tentakel belakang lebih sejuk & dalam untuk kedalaman 2.5D
    "b0": (22, 15, 38, 255),
    "b1": (38, 22, 58, 255),
    "b2": (60, 30, 78, 255),
    # Bagian bawah tentakel & mangkuk pengisap (suckers) gading hangat
    "s0": (122, 86, 82, 255),
    "s1": (186, 146, 126, 255),
    "s2": (236, 206, 174, 255),
    "s3": (255, 242, 214, 255),
    # Mata monster menyala emas-oranye & rongga paruh merah gelap
    "e0": (166, 24, 48, 255),
    "e1": (238, 92, 26, 255),
    "e2": (255, 198, 42, 255),
    "e3": (255, 248, 178, 255),
    "m0": (74, 14, 34, 255),
    "m1": (128, 22, 48, 255),
    # Buih ombak & percikan air danau
    "w0": (38, 91, 184, 255),
    "w1": (84, 168, 255, 255),
    "w2": (154, 219, 248, 255),
    "w3": (200, 239, 255, 255),
    "w4": (247, 248, 252, 255),
}

# Palet ikan laut & monster purba besar (Hiu, Tuna, Megalodon, Mosasaurus, Moby Dick — 28 warna <= 32)
FISH_PALETTE: dict[str, Rgba] = {
    "k": (18, 13, 24, 255),
    # Hiu / Megalodon abu-biru baja gelap -> terang (5 tingkat)
    "g0": (26, 34, 52, 255),
    "g1": (52, 68, 94, 255),
    "g2": (88, 108, 138, 255),
    "g3": (136, 158, 184, 255),
    "g4": (186, 204, 222, 255),
    # Perut perak-putih, gigi tajam, & kulit putih Moby Dick (4 tingkat)
    "p0": (176, 198, 220, 255),
    "p1": (214, 228, 242, 255),
    "p2": (244, 248, 254, 255),
    "p3": (255, 255, 255, 255),
    # Tuna biru kobalt-cyan & semburan air
    "t0": (22, 46, 98, 255),
    "t1": (36, 84, 162, 255),
    "t2": (64, 136, 212, 255),
    "t3": (136, 206, 248, 255),
    # Mosasaurus sisik purba hijau-teal gelap -> zaitun-jade & perut gading
    "m0": (18, 52, 54, 255),
    "m1": (30, 84, 78, 255),
    "m2": (52, 126, 102, 255),
    "m3": (94, 168, 122, 255),
    "c0": (162, 146, 114, 255),
    "c1": (214, 202, 164, 255),
    # Emas sirip / mata / harpoon kayu
    "y0": (146, 96, 48, 255),
    "y1": (245, 192, 46, 255),
    "y2": (255, 242, 152, 255),
    # Mulut merah-darah, luka bekas pertempuran, insang, mata predator
    "r0": (118, 22, 42, 255),
    "r1": (208, 44, 66, 255),
    "r2": (248, 122, 132, 255),
    "ey": (255, 216, 68, 255),
}


def new_canvas(w: int, h: int) -> Canvas:
    return [[None for _ in range(w)] for _ in range(h)]


def put(c: Canvas, x: int, y: int, key: Optional[str]) -> None:
    if key is None:
        return
    h = len(c)
    w = len(c[0])
    if 1 <= x < w - 1 and 1 <= y < h - 1:
        c[y][x] = key


def composite(dst: Canvas, src: Canvas) -> None:
    for y in range(len(dst)):
        drow = dst[y]
        srow = src[y]
        for x in range(len(drow)):
            if srow[x] is not None:
                drow[x] = srow[x]


def outline_canvas(layer: Canvas, col: str = "k") -> Canvas:
    h = len(layer)
    w = len(layer[0])
    out = [row[:] for row in layer]
    for y in range(1, h - 1):
        for x in range(1, w - 1):
            if layer[y][x] is not None:
                continue
            for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                v = layer[y + dy][x + dx]
                if v is not None and v != col:
                    out[y][x] = col
                    break
    return out


def sample_cubic(p0: Pt, p1: Pt, p2: Pt, p3: Pt, steps: int = 36) -> list[Pt]:
    pts: list[Pt] = []
    for i in range(steps + 1):
        t = i / float(steps)
        u = 1.0 - t
        x = u**3 * p0[0] + 3 * u**2 * t * p1[0] + 3 * u * t**2 * p2[0] + t**3 * p3[0]
        y = u**3 * p0[1] + 3 * u**2 * t * p1[1] + 3 * u * t**2 * p2[1] + t**3 * p3[1]
        pts.append((x, y))
    return pts


def draw_shaded_disc(
    c: Canvas,
    cx: float,
    cy: float,
    rx: float,
    ry: float,
    ramp: tuple[str, ...],
    light_dir: tuple[float, float] = (-0.58, -0.58),
    speckle: bool = False,
) -> None:
    if rx <= 0.4 or ry <= 0.4:
        return
    x0 = max(1, int(math.floor(cx - rx - 1)))
    x1 = min(len(c[0]) - 2, int(math.ceil(cx + rx + 1)))
    y0 = max(1, int(math.floor(cy - ry - 1)))
    y1 = min(len(c) - 2, int(math.ceil(cy + ry + 1)))
    lx, ly = light_dir
    n_ramp = len(ramp)
    for y in range(y0, y1 + 1):
        ny = (y - cy) / ry
        for x in range(x0, x1 + 1):
            nx = (x - cx) / rx
            r2 = nx * nx + ny * ny
            if r2 > 1.0:
                continue
            nz = math.sqrt(max(0.0, 1.0 - r2))
            ndotl = max(0.0, nx * lx + ny * ly + nz * 0.68)
            if speckle and ((x * 7 + y * 13) % 19 == 0) and r2 < 0.72:
                ndotl = min(1.0, ndotl + 0.16)
            idx = min(n_ramp - 1, max(0, int(ndotl * (n_ramp - 0.15))))
            c[y][x] = ramp[idx]


def draw_tentacle_tube(
    target: Canvas,
    pts: list[Pt],
    r_start: float,
    r_end: float,
    ramp: tuple[str, ...],
    suckers: bool = True,
    sucker_side: float = 1.0,
) -> None:
    """Menggambar satu tentakel Kraken berotot melengkung dengan mangkuk pengisap (suckers)."""
    layer = new_canvas(len(target[0]), len(target))
    n = len(pts)
    for i, (px, py) in enumerate(pts):
        t = i / float(max(1, n - 1))
        r = r_start * (1.0 - t) ** 0.78 + r_end * t
        # Arah normal untuk shading sisi atas-kiri terang & bawah gelap
        p_prev = pts[max(0, i - 1)]
        p_next = pts[min(n - 1, i + 1)]
        tx = p_next[0] - p_prev[0]
        ty = p_next[1] - p_prev[1]
        length = max(0.001, math.hypot(tx, ty))
        nx, ny = -ty / length, tx / length
        draw_shaded_disc(layer, px, py, r, r, ramp, light_dir=(-0.55, -0.62))
        # Punggung bioluminesen halus di sepanjang sisi atas tentakel
        if i % 3 == 0 and r >= 3.2 and len(ramp) >= 5:
            ridge_x = int(round(px - nx * r * 0.45 * sucker_side))
            ridge_y = int(round(py - ny * r * 0.45 * sucker_side))
            put(layer, ridge_x, ridge_y, ramp[-1])

    if suckers:
        for i in range(4, n - 3, 4):
            t = i / float(max(1, n - 1))
            r = r_start * (1.0 - t) ** 0.78 + r_end * t
            if r < 2.2:
                continue
            px, py = pts[i]
            p_prev = pts[max(0, i - 1)]
            p_next = pts[min(n - 1, i + 1)]
            tx = p_next[0] - p_prev[0]
            ty = p_next[1] - p_prev[1]
            length = max(0.001, math.hypot(tx, ty))
            nx, ny = -ty / length, tx / length
            sx = px + nx * (r * 0.68) * sucker_side
            sy = py + ny * (r * 0.68) * sucker_side
            sr = max(1.3, r * 0.34)
            draw_shaded_disc(layer, sx, sy, sr, sr * 0.85, ("s0", "s1", "s2", "s3"))
            put(layer, int(round(sx)), int(round(sy)), "s0")

    composite(target, outline_canvas(layer, "k"))


def draw_kraken_frame(frame_idx: int) -> Image.Image:
    """Merender 1 frame Kraken Raksasa (288x144) memenuhi seluruh lebar Danau Bumi."""
    is_thrash = frame_idx >= 4
    phase = frame_idx % 4
    ang = phase * (math.pi * 0.5)
    canvas = new_canvas(FRAME_W, FRAME_H)

    cx = 144.0
    water_y = 128.0
    bob = math.sin(ang) * (4.5 if is_thrash else 2.5)
    sway = math.cos(ang) * (5.5 if is_thrash else 3.0)

    # 1. Tentakel latar belakang raksasa (2 kiri + 2 kanan membentang hampir 280 px!)
    back_ramp = ("b0", "b1", "b2", "d2")
    # Kiri-luar jauh (membentang ke x ~ 12)
    draw_tentacle_tube(
        canvas,
        sample_cubic(
            (cx - 32, water_y - 4),
            (cx - 72, water_y - 54 + bob * 1.4),
            (cx - 118, water_y - 72 - sway * 1.2),
            (18.0 + sway * 1.1, water_y - 38 + bob * 1.8),
        ),
        r_start=11.5,
        r_end=2.4,
        ramp=back_ramp,
        suckers=True,
        sucker_side=-1.0,
    )
    # Kanan-luar jauh (membentang ke x ~ 274)
    draw_tentacle_tube(
        canvas,
        sample_cubic(
            (cx + 32, water_y - 4),
            (cx + 76, water_y - 58 - bob * 1.4),
            (cx + 120, water_y - 76 + sway * 1.2),
            (270.0 - sway * 1.1, water_y - 42 - bob * 1.6),
        ),
        r_start=11.5,
        r_end=2.4,
        ramp=back_ramp,
        suckers=True,
        sucker_side=1.0,
    )
    # Tentakel tinggi belakang kiri & kanan (mengapit mantel raksasa)
    draw_tentacle_tube(
        canvas,
        sample_cubic(
            (cx - 24, water_y - 8),
            (cx - 64, water_y - 86 - bob * 1.6),
            (cx - 92, 24.0 + sway * 1.4),
            (cx - 72 + sway * 1.6, 12.0 + bob * 1.4),
        ),
        r_start=9.5,
        r_end=2.2,
        ramp=back_ramp,
        suckers=True,
        sucker_side=1.0,
    )
    draw_tentacle_tube(
        canvas,
        sample_cubic(
            (cx + 24, water_y - 8),
            (cx + 66, water_y - 88 + bob * 1.6),
            (cx + 96, 22.0 - sway * 1.4),
            (cx + 76 - sway * 1.6, 11.0 - bob * 1.4),
        ),
        r_start=9.5,
        r_end=2.2,
        ramp=back_ramp,
        suckers=True,
        sucker_side=-1.0,
    )

    # 2. Kepala / Mantel Raksasa Kraken + Sirip Kolosal Lancip + Bintik Abyssal
    mantle = new_canvas(FRAME_W, FRAME_H)
    my = 64.0 + bob
    # Sirip lateral runcing khas cumi-cumi kolosal (menyatu penuh di puncak mantel tanpa lubang)
    for side in (-1.0, 1.0):
        for step in range(26):
            t = step / 25.0
            fx = cx + side * (14.0 + t * 42.0)
            fy = my - 38.0 + t * 14.0 + math.sin(ang + side * 0.8) * (2.5 * t)
            rx = (1.0 - t * 0.72) * 14.0
            ry = (1.0 - t * 0.68) * 10.5
            draw_shaded_disc(mantle, fx, fy, rx, ry, ("d0", "d1", "d2", "d3", "d4"))

    # Kubah mantel raksasa berotot (atas runcing-kubah, bawah melebar kokoh)
    draw_shaded_disc(mantle, cx, my - 34, 24.0, 22.0, ("d0", "d1", "d2", "d3", "d4", "d5"), speckle=True)
    draw_shaded_disc(mantle, cx, my - 14, 36.0, 32.0, ("d0", "d1", "d2", "d3", "d4", "d5"), speckle=True)
    draw_shaded_disc(mantle, cx, my + 12, 46.0, 34.0, ("d0", "d1", "d2", "d3", "d4", "d5"), speckle=True)
    draw_shaded_disc(mantle, cx, my + 34, 52.0, 28.0, ("d0", "d1", "d2", "d3", "d4"))

    # Puncak punggung / sisik duri bio-luminescent di atas mantel
    for ox, oy, rx, ry in (
        (-16, -24, 6.0, 4.0),
        (14, -22, 5.5, 3.8),
        (-24, -4, 7.0, 4.5),
        (22, -6, 6.5, 4.2),
        (0, -34, 8.0, 5.5),
    ):
        draw_shaded_disc(mantle, cx + ox, my + oy, rx, ry, ("d2", "d3", "d4", "d5"))

    # Tonjolan alis ganas di atas kedua mata raksasa
    for side in (-1.0, 1.0):
        bx = cx + side * 22.0
        by = my + 16.0
        draw_shaded_disc(mantle, bx, by - 5.0, 12.0, 6.5, ("d0", "d1", "d2", "d4"))
        # Rongga mata gelap
        draw_shaded_disc(mantle, bx, by + 2.0, 9.5, 7.5, ("k", "d0"))
        # Bola mata emas-api menyala
        eye_r = 7.4 if is_thrash else 6.4
        draw_shaded_disc(mantle, bx, by + 2.5, eye_r, eye_r * 0.80, ("e0", "e1", "e2", "e3"))
        # Pupil celah vertikal monster (lebih tajam & melotot saat thrash!)
        pw = 2 if is_thrash else 3
        for dy in range(-4, 5):
            for dx in range(-pw // 2, pw // 2 + 1):
                put(mantle, int(round(bx + dx)), int(round(by + 2.5 + dy)), "k")
        # Kilau spekular mata
        put(mantle, int(round(bx - 3)), int(round(by)), "e3")
        put(mantle, int(round(bx - 2)), int(round(by - 1)), "w4")

    # Rongga mulut gelap & paruh kait Kraken tajam (terbuka garang saat thrash!)
    mouth_y = my + 38.0
    mouth_ry = 11.5 if is_thrash else 7.2
    draw_shaded_disc(mantle, cx, mouth_y, 16.5, mouth_ry, ("k", "k", "m0"))
    # Paruh kait atas & bawah gading tajam di tengah mulut monster
    draw_shaded_disc(mantle, cx, mouth_y - mouth_ry * 0.45, 6.5, 4.0, ("s0", "s1", "s2"))
    for dy in range(0, 5):
        span = max(0, 3 - dy)
        for dx in range(-span, span + 1):
            put(mantle, int(round(cx + dx)), int(round(mouth_y - mouth_ry * 0.25 + dy)), "s3" if dy >= 2 else "s2")
    for gx in (-11, -7, 7, 11):
        put(mantle, int(round(cx + gx)), int(round(mouth_y - mouth_ry * 0.35)), "s2")
        put(mantle, int(round(cx + gx)), int(round(mouth_y - mouth_ry * 0.35 + 1)), "s3")
        if is_thrash:
            put(mantle, int(round(cx + gx)), int(round(mouth_y + mouth_ry * 0.45)), "s2")

    composite(canvas, outline_canvas(mantle, "k"))

    # 3. 4 Tentakel Depan Tebal Bersucker (membentuk lengkungan raksasa di kiri & kanan danau!)
    front_ramp = ("d0", "d1", "d2", "d3", "d4", "d5")
    # Depan Kiri-Tengah (melengkung gagah keluar dari air lalu melingkar ke kiri)
    draw_tentacle_tube(
        canvas,
        sample_cubic(
            (cx - 34, water_y - 2),
            (cx - 58, water_y - 34 - bob * 1.2),
            (cx - 98, water_y - 16 + sway * 1.1),
            (32.0 + sway * 1.5, water_y - 14 - bob * 1.5),
        ),
        r_start=12.0,
        r_end=3.0,
        ramp=front_ramp,
        suckers=True,
        sucker_side=1.0,
    )
    # Depan Kanan-Tengah (melengkung gagah keluar dari air ke arah dermaga kanan!)
    draw_tentacle_tube(
        canvas,
        sample_cubic(
            (cx + 34, water_y - 2),
            (cx + 60, water_y - 38 + bob * 1.2),
            (cx + 104, water_y - 18 - sway * 1.1),
            (256.0 - sway * 1.5, water_y - 16 + bob * 1.5),
        ),
        r_start=12.0,
        r_end=3.0,
        ramp=front_ramp,
        suckers=True,
        sucker_side=-1.0,
    )
    # Tentakel Depan Pendek yang mencengkeram tepat di depan paruh (kiri & kanan)
    draw_tentacle_tube(
        canvas,
        sample_cubic(
            (cx - 22, water_y + 2),
            (cx - 46, water_y - 16 + bob),
            (cx - 72, water_y - 44 - sway),
            (cx - 56 + sway, water_y - 54 + bob),
        ),
        r_start=10.5,
        r_end=2.8,
        ramp=front_ramp,
        suckers=True,
        sucker_side=-1.0,
    )
    draw_tentacle_tube(
        canvas,
        sample_cubic(
            (cx + 22, water_y + 2),
            (cx + 48, water_y - 18 - bob),
            (cx + 76, water_y - 46 + sway),
            (cx + 58 - sway, water_y - 56 - bob),
        ),
        r_start=10.5,
        r_end=2.8,
        ramp=front_ramp,
        suckers=True,
        sucker_side=1.0,
    )

    # 4. Buih Ombak Putih-Biru Besar di Sepanjang Garis Permukaan Air Danau (y ~ 124..138)
    foam = new_canvas(FRAME_W, FRAME_H)
    for i in range(28):
        fx = 16.0 + i * 9.5 + math.sin(ang + i * 0.7) * 3.0
        fy = water_y + math.cos(ang + i * 0.9) * (3.5 if is_thrash else 2.0)
        rx = 7.0 + (i % 3) * 2.5
        ry = 3.8 + (1.5 if is_thrash else 0.0)
        draw_shaded_disc(foam, fx, fy + 2.0, rx, ry, ("w0", "w1", "w2", "w3", "w4"))
    # Semburan percikan air tinggi di kiri & kanan saat thrash/emerge
    spray_count = 26 if is_thrash else 14
    for s in range(spray_count):
        sx = int(round(22 + ((s * 37 + phase * 19) % 244)))
        sy = int(round(water_y - 12 - ((s * 23 + phase * 11) % (42 if is_thrash else 24))))
        col = "w4" if s % 2 == 0 else "w3"
        put(foam, sx, sy, col)
        if s % 3 == 0:
            put(foam, sx + 1, sy, "w2")
            put(foam, sx, sy + 1, "w3")
    composite(canvas, outline_canvas(foam, "k"))

    # Konversi ke RGBA 100% alpha biner
    im = Image.new("RGBA", (FRAME_W, FRAME_H), (0, 0, 0, 0))
    px = im.load()
    for y in range(FRAME_H):
        row = canvas[y]
        for x in range(FRAME_W):
            k = row[x]
            if k is not None:
                px[x, y] = KRAKEN_PALETTE[k]
    return im


def build_shark_world() -> Image.Image:
    """Merender sprite Hiu Raksasa pixel-art resolusi penuh (96x48) mulus tanpa banding."""
    w, h = 96, 48
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    # 1. Ekor sabit asimetris (lobus atas tinggi lancip khas hiu putih besar!)
    tail_upper = sample_cubic((23, 25), (15, 17), (10, 9), (4, 3), steps=24)
    for i, (tx, ty) in enumerate(tail_upper):
        t = i / 24.0
        draw_shaded_disc(layer, tx, ty, 5.2 * (1 - t * 0.78), 3.8 * (1 - t * 0.72), ("g0", "g1", "g2", "g3"))
    tail_lower = sample_cubic((23, 27), (16, 32), (12, 37), (8, 43), steps=18)
    for i, (tx, ty) in enumerate(tail_lower):
        t = i / 18.0
        draw_shaded_disc(layer, tx, ty, 4.4 * (1 - t * 0.75), 3.2 * (1 - t * 0.70), ("g0", "g1", "g2"))

    # 2. Sirip punggung tinggi tajam khas Hiu
    for row in range(0, 17):
        t = row / 16.0
        sy = 4 + row
        x_left = int(round(41 + t * 1 - (1 - t) * 2))
        x_right = int(round(43 + t * 13))
        for sx in range(x_left, x_right + 1):
            u = (sx - x_left) / max(1.0, float(x_right - x_left))
            col = "g4" if u < 0.25 else ("g3" if u < 0.55 else ("g2" if u < 0.82 else "g1"))
            put(layer, sx, sy, col)

    # 3. Badan torpedo berotot mulus (evaluasi per piksel dari profil punggung & perut — zero vertical banding!)
    for x in range(18, 93):
        t = (x - 18.0) / 74.0  # 0 = pangkal ekor, 1 = ujung moncong lancip
        # Profil punggung melengkung halus & perut berisi
        top_y = 24.0 - math.sin(t ** 0.78 * math.pi) * 10.5
        bot_y = 26.0 + math.sin(t ** 0.72 * math.pi) * 9.8
        # Moncong atas agak menjorok di atas rahang
        if t > 0.84:
            bot_y -= (t - 0.84) * 24.0
        y0 = max(2, int(round(top_y)))
        y1 = min(h - 3, int(round(bot_y)))
        span = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / span
            # Countershading khas hiu putih: punggung abu-biru baja -> perut perak putih bersih!
            if v < 0.14:
                col = "g4" if 0.18 < t < 0.82 else "g3"
            elif v < 0.36:
                col = "g3"
            elif v < 0.58:
                col = "g2"
            elif v < 0.65:
                col = "g1"
            elif v < 0.84:
                col = "p2" if v < 0.76 else "p1"
            else:
                col = "p0"
            put(layer, x, y, col)

    # 4. Sirip dada panjang miring ke bawah-belakang
    pectoral = sample_cubic((60, 29), (56, 36), (50, 41), (42, 45), steps=18)
    for i, (px, py) in enumerate(pectoral):
        t = i / 18.0
        draw_shaded_disc(layer, px, py, 5.2 * (1 - t * 0.74), 3.2 * (1 - t * 0.68), ("g0", "g1", "g2", "g3"))

    # 5. Rahang terbuka tajam dengan rongga gelap & deretan gigi putih segitiga
    for x in range(72, 87):
        u = (x - 72.0) / 15.0
        my_top = int(round(27.0 - math.sin(u * math.pi) * 1.5))
        my_bot = int(round(29.0 + math.sin(u * math.pi) * 3.8))
        for y in range(my_top, my_bot + 1):
            put(layer, x, y, "k" if y == my_top or y == my_bot else ("r0" if y < my_top + 2 else "r1"))
    for gx in range(73, 86, 3):
        put(layer, gx, 27, "p2")
        put(layer, gx + 1, 28, "p2")
        put(layer, gx + 1, 31, "p1")

    # 6. 3 celah insang sejajar & mata predator tajam
    for gi in range(3):
        gx = 63 - gi * 3
        for gy in range(21, 28):
            put(layer, gx, gy, "g0")
    draw_shaded_disc(layer, 79.0, 20.5, 2.0, 2.0, ("k", "k"))
    put(layer, 78, 20, "ey")
    put(layer, 78, 19, "p2")

    composite(c, outline_canvas(layer, "k"))
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        for x in range(w):
            k = c[y][x]
            if k is not None:
                px[x, y] = FISH_PALETTE[k]
    return im


def build_megalodon_world() -> Image.Image:
    """Merender Megalodon prasejarah raksasa (192x96, ~3x tinggi Devil) dengan rahang menganga kolosal & bekas luka."""
    w, h = 192, 96
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    # 1. Ekor sabit raksasa kolosal
    tail_up = sample_cubic((46, 50), (30, 34), (20, 18), (6, 4), steps=36)
    for i, (tx, ty) in enumerate(tail_up):
        t = i / 36.0
        draw_shaded_disc(layer, tx, ty, 11.0 * (1 - t * 0.78), 7.5 * (1 - t * 0.72), ("g0", "g1", "g2", "g3"))
    tail_dn = sample_cubic((46, 54), (32, 65), (24, 76), (14, 88), steps=28)
    for i, (tx, ty) in enumerate(tail_dn):
        t = i / 28.0
        draw_shaded_disc(layer, tx, ty, 9.2 * (1 - t * 0.76), 6.5 * (1 - t * 0.70), ("g0", "g1", "g2"))

    # 2. Sirip punggung raksasa bergerigi bekas pertarungan
    for row in range(0, 30):
        t = row / 29.0
        sy = 4 + row
        x_left = int(round(78 + t * 2 - (1 - t) * 4))
        x_right = int(round(82 + t * 28))
        # Takik bekas luka di tepi belakang sirip punggung
        if 11 <= row <= 15:
            x_left += 4
        for sx in range(x_left, x_right + 1):
            u = (sx - x_left) / max(1.0, float(x_right - x_left))
            col = "g4" if u < 0.18 else ("g3" if u < 0.48 else ("g2" if u < 0.78 else "g1"))
            put(layer, sx, sy, col)
    # Sirip punggung kedua kecil di belakang
    for row in range(0, 9):
        t = row / 8.0
        for sx in range(int(54 + t * 2), int(58 + t * 9)):
            put(layer, sx, 34 + row, "g2" if sx < 60 else "g1")

    # 3. Tubuh Megalodon super gempal berotot (abu-biru batu tua purba -> perut putih terang)
    for x in range(36, 188):
        t = (x - 36.0) / 151.0
        top_y = 49.0 - math.sin(t ** 0.74 * math.pi) * 24.0
        bot_y = 53.0 + math.sin(t ** 0.70 * math.pi) * 21.5
        if t > 0.80:
            # Moncong atas masif menjorok di atas rahang menganga lebar
            bot_y -= (t - 0.80) * 68.0
        y0 = max(2, int(round(top_y)))
        y1 = min(h - 3, int(round(bot_y)))
        span = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / span
            if v < 0.12:
                col = "g3" if 0.16 < t < 0.84 else "g2"
            elif v < 0.34:
                col = "g2"
            elif v < 0.56:
                col = "g1"
            elif v < 0.64:
                col = "g0"
            elif v < 0.84:
                col = "p2" if v < 0.75 else "p1"
            else:
                col = "p0"
            put(layer, x, y, col)

    # 4. Sirip dada kolosal panjang miring ke bawah-belakang + sirip perut
    pec = sample_cubic((118, 58), (110, 72), (98, 82), (82, 91), steps=28)
    for i, (px, py) in enumerate(pec):
        t = i / 28.0
        draw_shaded_disc(layer, px, py, 10.5 * (1 - t * 0.72), 6.5 * (1 - t * 0.68), ("g0", "g1", "g2", "g3"))
    pelvic = sample_cubic((72, 66), (66, 74), (60, 80), (54, 83), steps=14)
    for i, (px, py) in enumerate(pelvic):
        t = i / 14.0
        draw_shaded_disc(layer, px, py, 5.2 * (1 - t * 0.68), 3.4 * (1 - t * 0.65), ("g0", "g1", "g2"))

    # 5. Rahang Megalodon raksasa menganga dengan 2 baris gigi segitiga putih tajam!
    for x in range(138, 178):
        u = (x - 138.0) / 40.0
        my_top = int(round(52.0 - math.sin(u * math.pi) * 5.0))
        my_bot = int(round(56.0 + math.sin(u * math.pi) * 12.5))
        for y in range(my_top, my_bot + 1):
            col = "k" if y == my_top or y == my_bot else ("r0" if y < my_top + 5 else "r1")
            put(layer, x, y, col)
    # Baris gigi atas & bawah besar berbentuk segitiga
    for gx in range(142, 176, 5):
        u = (gx - 138.0) / 40.0
        ty = int(round(52.0 - math.sin(u * math.pi) * 5.0))
        by = int(round(56.0 + math.sin(u * math.pi) * 12.5))
        for dx in (0, 1, 2):
            put(layer, gx + dx, ty + 1, "p3")
            put(layer, gx + dx, by - 1, "p2")
        put(layer, gx + 1, ty + 2, "p3")
        put(layer, gx + 1, ty + 3, "p2")
        put(layer, gx + 1, by - 2, "p3")
        put(layer, gx + 1, by - 3, "p2")

    # 6. 5 Celah insang purba tebal + 3 bekas luka cakaran di sisi badan + mata merah-emas ganas
    for gi in range(5):
        gx = 128 - gi * 5
        for gy in range(42, 57):
            put(layer, gx, gy, "g0")
            put(layer, gx + 1, gy, "k" if gy % 2 == 0 else "g0")
    # Bekas luka diagonal merah-pucat di lambung (battle scars!)
    for s_off in (0, 4, 8):
        for step in range(12):
            put(layer, 90 + s_off + step, 38 + step, "r2" if step % 2 == 0 else "p1")
    draw_shaded_disc(layer, 158.0, 40.0, 3.8, 3.2, ("k", "k"))
    draw_shaded_disc(layer, 158.0, 40.0, 2.2, 2.0, ("r1", "ey"))
    put(layer, 157, 39, "p3")

    composite(c, outline_canvas(layer, "k"))
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        for x in range(w):
            k = c[y][x]
            if k is not None:
                px[x, y] = FISH_PALETTE[k]
    return im


def build_mosasaurus_world() -> Image.Image:
    """Merender Mosasaurus reptil laut purba raksasa (176x64, ~2.75x Devil) bertaring & bersirip dayung."""
    w, h = 176, 64
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    # 1. Sirip ekor vertikal reptil laut (melengkung ke bawah khas Mosasaurus!)
    tail_fin_top = sample_cubic((36, 31), (22, 24), (12, 16), (4, 11), steps=22)
    for i, (tx, ty) in enumerate(tail_fin_top):
        t = i / 22.0
        draw_shaded_disc(layer, tx, ty, 4.5 * (1 - t * 0.72), 3.6 * (1 - t * 0.65), ("m0", "m1", "m2"))
    tail_fin_bot = sample_cubic((38, 33), (24, 42), (14, 52), (5, 58), steps=26)
    for i, (tx, ty) in enumerate(tail_fin_bot):
        t = i / 26.0
        draw_shaded_disc(layer, tx, ty, 5.5 * (1 - t * 0.76), 4.2 * (1 - t * 0.70), ("m0", "m1", "m2", "m3"))

    # 2. Tubuh reptil panjang ramping berotot + ekor bergelombang S-curve
    for x in range(18, 172):
        t = (x - 18.0) / 153.0
        # Gelombang tubuh reptil alami
        spine_y = 32.0 + math.sin(t * math.pi * 2.2) * 3.8 * (1.0 - t * 0.5)
        if t < 0.72:
            # Ekor -> torso tebal -> leher kekar menyatu mulus ke tengkorak
            u = t / 0.72
            half_h = 2.6 + math.sin((u ** 1.05) * math.pi * 0.88) * 11.5
        else:
            # Kepala buaya laut memanjang menyatu mulus dari leher
            ht = (t - 0.72) / 0.28
            neck_h = 2.6 + math.sin(math.pi * 0.88) * 11.5
            half_h = neck_h * (1.0 - ht * 0.42) + math.sin(ht * math.pi) * 2.2
        y0 = max(3, int(round(spine_y - half_h)))
        y1 = min(h - 3, int(round(spine_y + half_h)))
        span = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / span
            # Sisik punggung hijau-teal gelap -> bercak jade -> perut gading hangat
            speck = ((x * 5 + y * 11) % 17 == 0)
            if v < 0.16:
                col = "m3" if (speck or 0.30 < t < 0.68) else "m2"
            elif v < 0.44:
                col = "m2" if not speck else "m3"
            elif v < 0.66:
                col = "m1"
            elif v < 0.74:
                col = "m0"
            elif v < 0.90:
                col = "c1"
            else:
                col = "c0"
            put(layer, x, y, col)

    # 3. Deretan duri punggung purba di sepanjang tulang belakang
    for sx in range(36, 126, 6):
        t = (sx - 18.0) / 153.0
        spine_y = 32.0 + math.sin(t * math.pi * 2.2) * 3.8 * (1.0 - t * 0.5)
        half_h = 2.6 + math.sin((t / 0.74) ** 1.15 * math.pi) * 11.5
        top_y = int(round(spine_y - half_h))
        put(layer, sx, top_y - 1, "m3")
        put(layer, sx + 1, top_y - 1, "m2")
        put(layer, sx, top_y - 2, "c1")

    # 4. Sirip dayung depan & belakang panjang kuat khas Mosasaurus!
    front_flipper = sample_cubic((114, 38), (108, 48), (98, 55), (86, 60), steps=20)
    for i, (fx, fy) in enumerate(front_flipper):
        t = i / 20.0
        draw_shaded_disc(layer, fx, fy, 7.2 * (1 - t * 0.65), 4.2 * (1 - t * 0.60), ("m0", "m1", "m2", "m3"))
    hind_flipper = sample_cubic((72, 39), (66, 48), (58, 54), (49, 58), steps=16)
    for i, (fx, fy) in enumerate(hind_flipper):
        t = i / 16.0
        draw_shaded_disc(layer, fx, fy, 5.4 * (1 - t * 0.65), 3.4 * (1 - t * 0.60), ("m0", "m1", "m2"))

    # 5. Rahang buaya purba panjang terbuka dengan deretan taring tajam!
    for x in range(134, 171):
        u = (x - 134.0) / 37.0
        my_top = int(round(32.5 - math.sin(u * math.pi) * 2.0))
        my_bot = int(round(35.0 + math.sin(u * math.pi) * 5.8))
        for y in range(my_top, my_bot + 1):
            put(layer, x, y, "k" if y == my_top or y == my_bot else ("r0" if y < my_top + 3 else "r1"))
    for gx in range(137, 169, 4):
        u = (gx - 134.0) / 37.0
        ty = int(round(32.5 - math.sin(u * math.pi) * 2.0))
        by = int(round(35.0 + math.sin(u * math.pi) * 5.8))
        put(layer, gx, ty + 1, "p3")
        put(layer, gx, ty + 2, "p2")
        put(layer, gx + 1, by - 1, "p3")
        put(layer, gx + 1, by - 2, "p2")

    # 6. Mata reptil emas menyala dengan pupil celah vertikal & tonjolan alis
    draw_shaded_disc(layer, 144.0, 26.0, 3.0, 2.5, ("k", "k"))
    draw_shaded_disc(layer, 144.0, 26.0, 2.0, 1.8, ("y1", "ey"))
    put(layer, 144, 25, "k")
    put(layer, 144, 26, "k")
    put(layer, 143, 25, "p3")

    composite(c, outline_canvas(layer, "k"))
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        for x in range(w):
            k = c[y][x]
            if k is not None:
                px[x, y] = FISH_PALETTE[k]
    return im


def build_moby_dick_world() -> Image.Image:
    """Merender Moby Dick paus sperma putih raksasa legendaris (224x104, ~3.5x Devil) + harpoon & semburan air!"""
    w, h = 224, 104
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    # 1. Semburan air mancur (water spout) di atas lubang napas depan!
    spout_l = sample_cubic((196, 30), (194, 18), (186, 10), (176, 14), steps=18)
    spout_r = sample_cubic((198, 30), (200, 16), (208, 9), (218, 13), steps=18)
    for pts in (spout_l, spout_r):
        for i, (sx, sy) in enumerate(pts):
            t = i / 18.0
            rad = 1.6 + math.sin(t * math.pi) * 2.2
            draw_shaded_disc(layer, sx, sy, rad, rad, ("t2", "t3", "p3"))

    # 2. Ekor flukes kipas paus raksasa melengkung lebar khas paus sperma!
    fluke_up = sample_cubic((46, 56), (34, 42), (24, 24), (8, 16), steps=30)
    for i, (tx, ty) in enumerate(fluke_up):
        t = i / 30.0
        rx = 9.5 + math.sin(t * math.pi) * 5.0
        ry = 6.5 * (1 - t * 0.55)
        draw_shaded_disc(layer, tx, ty, rx, ry, ("g2", "p0", "p1", "p2"))
    fluke_dn = sample_cubic((46, 60), (34, 70), (24, 82), (10, 92), steps=26)
    for i, (tx, ty) in enumerate(fluke_dn):
        t = i / 26.0
        rx = 8.8 + math.sin(t * math.pi) * 4.5
        ry = 5.8 * (1 - t * 0.58)
        draw_shaded_disc(layer, tx, ty, rx, ry, ("g1", "g2", "p0", "p1"))

    # 3. Tubuh Paus Sperma Putih raksasa dengan kepala kotak kolosal khas Moby Dick!
    for x in range(36, 219):
        t = (x - 36.0) / 182.0
        if t < 0.56:
            # Ekor ke punggung masif berpunuk
            u = t / 0.56
            top_y = 56.0 - (u ** 0.75) * 26.0
            bot_y = 60.0 + (u ** 0.72) * 24.0
            # Punuk punggung khas paus sperma di sekitar u = 0.42
            if 0.30 < u < 0.52:
                top_y -= math.sin(((u - 0.30) / 0.22) * math.pi) * 5.0
        else:
            # Kepala kotak spermaceti raksasa di 44% bagian depan!
            u = (t - 0.56) / 0.44
            top_y = 30.0 + (u ** 2.6) * 14.0
            # Rahang bawah paus sperma lebih sempit di bawah kepala kotak
            bot_y = 84.0 - (u ** 1.35) * 20.0
        y0 = max(3, int(round(top_y)))
        y1 = min(h - 4, int(round(bot_y)))
        span = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / span
            # Kulit putih alabaster-perak raksasa dengan bayangan biru-abu halus di bawah
            if v < 0.20:
                col = "p3"
            elif v < 0.52:
                col = "p2"
            elif v < 0.74:
                col = "p1"
            elif v < 0.88:
                col = "p0"
            else:
                col = "g3"
            put(layer, x, y, col)

    # 4. Sirip dada paus kokoh
    flip = sample_cubic((136, 72), (128, 82), (118, 90), (104, 96), steps=20)
    for i, (fx, fy) in enumerate(flip):
        t = i / 20.0
        draw_shaded_disc(layer, fx, fy, 8.8 * (1 - t * 0.62), 5.6 * (1 - t * 0.58), ("g2", "p0", "p1", "p2"))

    # 5. Rahang bawah panjang sempit dengan gigi kerucut + mata tua penuh tekad
    for x in range(166, 212):
        u = (x - 166.0) / 46.0
        jy = int(round(73.0 - u * 8.0))
        for dy in range(-2, 3):
            put(layer, x, jy + dy, "k" if dy in (-2, 2) else ("r0" if dy == -1 else "g3"))
        if x % 6 == 0:
            put(layer, x, jy - 1, "p3")
    draw_shaded_disc(layer, 168.0, 62.0, 3.2, 2.8, ("k", "k"))
    put(layer, 167, 61, "t3")
    put(layer, 166, 61, "p3")

    # 6. Bekas luka goresan gurita/harpoon legendaris di kepala & lambung + 2 Harpoon tertancap di punggung!
    for sx0, sy0, length in ((174, 38, 16), (186, 44, 14), (144, 44, 18), (116, 48, 15)):
        for st in range(length):
            put(layer, sx0 + st, sy0 + (st // 2), "r2" if st % 3 == 0 else "g3")
    # 2 Harpoon kayu-baja tertancap miring di punggung Moby Dick!
    for hx0, hy0, hdx, hdy in ((124, 34, -14, -22), (148, 32, -8, -24)):
        pts = sample_cubic((hx0, hy0), (hx0 + hdx * 0.4, hy0 + hdy * 0.4), (hx0 + hdx * 0.75, hy0 + hdy * 0.75), (hx0 + hdx, hy0 + hdy), steps=16)
        for ix, iy in pts:
            put(layer, int(round(ix)), int(round(iy)), "y0")
            put(layer, int(round(ix + 1)), int(round(iy)), "y1")
        # Tali tambang melambai dari ujung harpoon
        rope = sample_cubic((hx0 + hdx, hy0 + hdy), (hx0 + hdx - 10, hy0 + hdy + 8), (hx0 + hdx - 6, hy0 + hdy + 18), (hx0 + hdx - 16, hy0 + hdy + 22), steps=14)
        for rx, ry in rope:
            put(layer, int(round(rx)), int(round(ry)), "c1")

    composite(c, outline_canvas(layer, "k"))
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        for x in range(w):
            k = c[y][x]
            if k is not None:
                px[x, y] = FISH_PALETTE[k]
    return im


def build_tuna_world() -> Image.Image:
    """Merender sprite Ikan Tuna Sirip Kuning pixel-art resolusi penuh (64x32) mulus tanpa banding."""
    w, h = 64, 32
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    # 1. Ekor garpu tajam biru gelap
    for side in (-1, 1):
        fork = sample_cubic((14, 16), (9, 16 + side * 4), (6, 16 + side * 8), (3, 16 + side * 12), steps=14)
        for i, (tx, ty) in enumerate(fork):
            t = i / 14.0
            draw_shaded_disc(layer, tx, ty, 3.0 * (1 - t * 0.68), 2.3 * (1 - t * 0.65), ("t0", "t1", "t2"))

    # 2. Sirip punggung kuning emas (Yellowfin Tuna) + finlets kuning belakang
    dorsal = sample_cubic((36, 9), (32, 5), (27, 4), (23, 3), steps=12)
    for i, (dx, dy) in enumerate(dorsal):
        t = i / 12.0
        draw_shaded_disc(layer, dx, dy, 3.2 * (1 - t * 0.65), 2.4 * (1 - t * 0.62), ("y0", "y1", "y2"))
    for fx in (17, 21, 25):
        put(layer, fx, 9, "y1")
        put(layer, fx, 23, "y1")

    # 3. Badan peluru tebal Tuna mulus (per-piksel tanpa banding vertikal)
    for x in range(12, 61):
        t = (x - 12.0) / 48.0
        half_h = 2.0 + math.sin(t ** 0.85 * math.pi) * 7.8
        y0 = max(2, int(round(16.0 - half_h)))
        y1 = min(h - 3, int(round(16.0 + half_h)))
        span = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / span
            if v < 0.18:
                col = "t0" if t > 0.72 else "t1"
            elif v < 0.44:
                col = "t2" if 0.15 < t < 0.85 else "t1"
            elif v < 0.54:
                col = "y1" if 0.18 < t < 0.82 else "t3"
            elif v < 0.64:
                col = "t3"
            elif v < 0.86:
                col = "p2" if v < 0.76 else "p1"
            else:
                col = "p0"
            put(layer, x, y, col)

    # 4. Sirip dada panjang melengkung emas-biru
    pec = sample_cubic((42, 19), (37, 23), (33, 26), (29, 28), steps=10)
    for i, (px, py) in enumerate(pec):
        t = i / 10.0
        draw_shaded_disc(layer, px, py, 2.8 * (1 - t * 0.62), 2.0 * (1 - t * 0.60), ("y0", "y1", "y2"))

    # 5. Mata emas & lengkung insang
    draw_shaded_disc(layer, 52.0, 14.5, 2.0, 2.0, ("y1", "y2"))
    put(layer, 52, 14, "k")
    put(layer, 51, 13, "p2")
    for gy in range(12, 20):
        put(layer, 46, gy, "t0")

    composite(c, outline_canvas(layer, "k"))
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        for x in range(w):
            k = c[y][x]
            if k is not None:
                px[x, y] = FISH_PALETTE[k]
    return im


def build_megalodon_world() -> Image.Image:
    """Merender Megalodon prasejarah raksasa (192x96, ~3x tinggi Devil) dengan rahang menganga kolosal & bekas luka."""
    w, h = 192, 96
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    # 1. Ekor sabit raksasa kolosal
    tail_up = sample_cubic((46, 50), (30, 34), (20, 18), (6, 4), steps=36)
    for i, (tx, ty) in enumerate(tail_up):
        t = i / 36.0
        draw_shaded_disc(layer, tx, ty, 11.0 * (1 - t * 0.78), 7.5 * (1 - t * 0.72), ("g0", "g1", "g2", "g3"))
    tail_dn = sample_cubic((46, 54), (32, 65), (24, 76), (14, 88), steps=28)
    for i, (tx, ty) in enumerate(tail_dn):
        t = i / 28.0
        draw_shaded_disc(layer, tx, ty, 9.2 * (1 - t * 0.76), 6.5 * (1 - t * 0.70), ("g0", "g1", "g2"))

    # 2. Sirip punggung raksasa bergerigi bekas pertarungan
    for row in range(0, 30):
        t = row / 29.0
        sy = 4 + row
        x_left = int(round(78 + t * 2 - (1 - t) * 4))
        x_right = int(round(82 + t * 28))
        # Takik bekas luka di tepi belakang sirip punggung
        if 11 <= row <= 15:
            x_left += 4
        for sx in range(x_left, x_right + 1):
            u = (sx - x_left) / max(1.0, float(x_right - x_left))
            col = "g4" if u < 0.18 else ("g3" if u < 0.48 else ("g2" if u < 0.78 else "g1"))
            put(layer, sx, sy, col)
    # Sirip punggung kedua kecil di belakang
    for row in range(0, 9):
        t = row / 8.0
        for sx in range(int(54 + t * 2), int(58 + t * 9)):
            put(layer, sx, 34 + row, "g2" if sx < 60 else "g1")

    # 3. Tubuh Megalodon super gempal berotot (abu-biru batu tua purba -> perut putih terang)
    for x in range(36, 188):
        t = (x - 36.0) / 151.0
        top_y = 49.0 - math.sin(t ** 0.74 * math.pi) * 24.0
        bot_y = 53.0 + math.sin(t ** 0.70 * math.pi) * 21.5
        if t > 0.80:
            # Moncong atas masif menjorok di atas rahang menganga lebar
            bot_y -= (t - 0.80) * 68.0
        y0 = max(2, int(round(top_y)))
        y1 = min(h - 3, int(round(bot_y)))
        span = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / span
            if v < 0.12:
                col = "g3" if 0.16 < t < 0.84 else "g2"
            elif v < 0.34:
                col = "g2"
            elif v < 0.56:
                col = "g1"
            elif v < 0.64:
                col = "g0"
            elif v < 0.84:
                col = "p2" if v < 0.75 else "p1"
            else:
                col = "p0"
            put(layer, x, y, col)

    # 4. Sirip dada kolosal panjang miring ke bawah-belakang + sirip perut
    pec = sample_cubic((118, 58), (110, 72), (98, 82), (82, 91), steps=28)
    for i, (px, py) in enumerate(pec):
        t = i / 28.0
        draw_shaded_disc(layer, px, py, 10.5 * (1 - t * 0.72), 6.5 * (1 - t * 0.68), ("g0", "g1", "g2", "g3"))
    pelvic = sample_cubic((72, 66), (66, 74), (60, 80), (54, 83), steps=14)
    for i, (px, py) in enumerate(pelvic):
        t = i / 14.0
        draw_shaded_disc(layer, px, py, 5.2 * (1 - t * 0.68), 3.4 * (1 - t * 0.65), ("g0", "g1", "g2"))

    # 5. Rahang Megalodon raksasa menganga dengan 2 baris gigi segitiga putih tajam!
    for x in range(138, 178):
        u = (x - 138.0) / 40.0
        my_top = int(round(52.0 - math.sin(u * math.pi) * 5.0))
        my_bot = int(round(56.0 + math.sin(u * math.pi) * 12.5))
        for y in range(my_top, my_bot + 1):
            col = "k" if y == my_top or y == my_bot else ("r0" if y < my_top + 5 else "r1")
            put(layer, x, y, col)
    # Baris gigi atas & bawah besar berbentuk segitiga
    for gx in range(142, 176, 5):
        u = (gx - 138.0) / 40.0
        ty = int(round(52.0 - math.sin(u * math.pi) * 5.0))
        by = int(round(56.0 + math.sin(u * math.pi) * 12.5))
        for dx in (0, 1, 2):
            put(layer, gx + dx, ty + 1, "p3")
            put(layer, gx + dx, by - 1, "p2")
        put(layer, gx + 1, ty + 2, "p3")
        put(layer, gx + 1, ty + 3, "p2")
        put(layer, gx + 1, by - 2, "p3")
        put(layer, gx + 1, by - 3, "p2")

    # 6. 5 Celah insang purba tebal + 3 bekas luka cakaran di sisi badan + mata merah-emas ganas
    for gi in range(5):
        gx = 128 - gi * 5
        for gy in range(42, 57):
            put(layer, gx, gy, "g0")
            put(layer, gx + 1, gy, "k" if gy % 2 == 0 else "g0")
    # Bekas luka diagonal merah-pucat di lambung (battle scars!)
    for s_off in (0, 4, 8):
        for step in range(12):
            put(layer, 90 + s_off + step, 38 + step, "r2" if step % 2 == 0 else "p1")
    draw_shaded_disc(layer, 158.0, 40.0, 3.8, 3.2, ("k", "k"))
    draw_shaded_disc(layer, 158.0, 40.0, 2.2, 2.0, ("r1", "ey"))
    put(layer, 157, 39, "p3")

    composite(c, outline_canvas(layer, "k"))
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        for x in range(w):
            k = c[y][x]
            if k is not None:
                px[x, y] = FISH_PALETTE[k]
    return im


def build_mosasaurus_world() -> Image.Image:
    """Merender Mosasaurus reptil laut purba raksasa (176x64, ~2.75x Devil) bertaring & bersirip dayung."""
    w, h = 176, 64
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    # 1. Sirip ekor vertikal reptil laut (melengkung ke bawah khas Mosasaurus!)
    tail_fin_top = sample_cubic((36, 31), (22, 24), (12, 16), (4, 11), steps=22)
    for i, (tx, ty) in enumerate(tail_fin_top):
        t = i / 22.0
        draw_shaded_disc(layer, tx, ty, 4.5 * (1 - t * 0.72), 3.6 * (1 - t * 0.65), ("m0", "m1", "m2"))
    tail_fin_bot = sample_cubic((38, 33), (24, 42), (14, 52), (5, 58), steps=26)
    for i, (tx, ty) in enumerate(tail_fin_bot):
        t = i / 26.0
        draw_shaded_disc(layer, tx, ty, 5.5 * (1 - t * 0.76), 4.2 * (1 - t * 0.70), ("m0", "m1", "m2", "m3"))

    # 2. Tubuh reptil panjang ramping berotot + ekor bergelombang S-curve
    for x in range(18, 172):
        t = (x - 18.0) / 153.0
        # Gelombang tubuh reptil alami
        spine_y = 32.0 + math.sin(t * math.pi * 2.2) * 3.8 * (1.0 - t * 0.5)
        if t < 0.72:
            # Ekor -> torso tebal -> leher kekar menyatu mulus ke tengkorak
            u = t / 0.72
            half_h = 2.6 + math.sin((u ** 1.05) * math.pi * 0.88) * 11.5
        else:
            # Kepala buaya laut memanjang menyatu mulus dari leher
            ht = (t - 0.72) / 0.28
            neck_h = 2.6 + math.sin(math.pi * 0.88) * 11.5
            half_h = neck_h * (1.0 - ht * 0.42) + math.sin(ht * math.pi) * 2.2
        y0 = max(3, int(round(spine_y - half_h)))
        y1 = min(h - 3, int(round(spine_y + half_h)))
        span = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / span
            # Sisik punggung hijau-teal gelap -> bercak jade -> perut gading hangat
            speck = ((x * 5 + y * 11) % 17 == 0)
            if v < 0.16:
                col = "m3" if (speck or 0.30 < t < 0.68) else "m2"
            elif v < 0.44:
                col = "m2" if not speck else "m3"
            elif v < 0.66:
                col = "m1"
            elif v < 0.74:
                col = "m0"
            elif v < 0.90:
                col = "c1"
            else:
                col = "c0"
            put(layer, x, y, col)

    # 3. Deretan duri punggung purba di sepanjang tulang belakang
    for sx in range(36, 126, 6):
        t = (sx - 18.0) / 153.0
        spine_y = 32.0 + math.sin(t * math.pi * 2.2) * 3.8 * (1.0 - t * 0.5)
        half_h = 2.6 + math.sin((t / 0.74) ** 1.15 * math.pi) * 11.5
        top_y = int(round(spine_y - half_h))
        put(layer, sx, top_y - 1, "m3")
        put(layer, sx + 1, top_y - 1, "m2")
        put(layer, sx, top_y - 2, "c1")

    # 4. Sirip dayung depan & belakang panjang kuat khas Mosasaurus!
    front_flipper = sample_cubic((114, 38), (108, 48), (98, 55), (86, 60), steps=20)
    for i, (fx, fy) in enumerate(front_flipper):
        t = i / 20.0
        draw_shaded_disc(layer, fx, fy, 7.2 * (1 - t * 0.65), 4.2 * (1 - t * 0.60), ("m0", "m1", "m2", "m3"))
    hind_flipper = sample_cubic((72, 39), (66, 48), (58, 54), (49, 58), steps=16)
    for i, (fx, fy) in enumerate(hind_flipper):
        t = i / 16.0
        draw_shaded_disc(layer, fx, fy, 5.4 * (1 - t * 0.65), 3.4 * (1 - t * 0.60), ("m0", "m1", "m2"))

    # 5. Rahang buaya purba panjang terbuka dengan deretan taring tajam!
    for x in range(134, 171):
        u = (x - 134.0) / 37.0
        my_top = int(round(32.5 - math.sin(u * math.pi) * 2.0))
        my_bot = int(round(35.0 + math.sin(u * math.pi) * 5.8))
        for y in range(my_top, my_bot + 1):
            put(layer, x, y, "k" if y == my_top or y == my_bot else ("r0" if y < my_top + 3 else "r1"))
    for gx in range(137, 169, 4):
        u = (gx - 134.0) / 37.0
        ty = int(round(32.5 - math.sin(u * math.pi) * 2.0))
        by = int(round(35.0 + math.sin(u * math.pi) * 5.8))
        put(layer, gx, ty + 1, "p3")
        put(layer, gx, ty + 2, "p2")
        put(layer, gx + 1, by - 1, "p3")
        put(layer, gx + 1, by - 2, "p2")

    # 6. Mata reptil emas menyala dengan pupil celah vertikal & tonjolan alis
    draw_shaded_disc(layer, 144.0, 26.0, 3.0, 2.5, ("k", "k"))
    draw_shaded_disc(layer, 144.0, 26.0, 2.0, 1.8, ("y1", "ey"))
    put(layer, 144, 25, "k")
    put(layer, 144, 26, "k")
    put(layer, 143, 25, "p3")

    composite(c, outline_canvas(layer, "k"))
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        for x in range(w):
            k = c[y][x]
            if k is not None:
                px[x, y] = FISH_PALETTE[k]
    return im


def build_moby_dick_world() -> Image.Image:
    """Merender Moby Dick paus sperma putih raksasa legendaris (224x104, ~3.5x Devil) + harpoon & semburan air!"""
    w, h = 224, 104
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    # 1. Semburan air mancur (water spout) di atas lubang napas depan!
    spout_l = sample_cubic((196, 30), (194, 18), (186, 10), (176, 14), steps=18)
    spout_r = sample_cubic((198, 30), (200, 16), (208, 9), (218, 13), steps=18)
    for pts in (spout_l, spout_r):
        for i, (sx, sy) in enumerate(pts):
            t = i / 18.0
            rad = 1.6 + math.sin(t * math.pi) * 2.2
            draw_shaded_disc(layer, sx, sy, rad, rad, ("t2", "t3", "p3"))

    # 2. Ekor flukes kipas paus raksasa melengkung lebar khas paus sperma!
    fluke_up = sample_cubic((46, 56), (34, 42), (24, 24), (8, 16), steps=30)
    for i, (tx, ty) in enumerate(fluke_up):
        t = i / 30.0
        rx = 9.5 + math.sin(t * math.pi) * 5.0
        ry = 6.5 * (1 - t * 0.55)
        draw_shaded_disc(layer, tx, ty, rx, ry, ("g2", "p0", "p1", "p2"))
    fluke_dn = sample_cubic((46, 60), (34, 70), (24, 82), (10, 92), steps=26)
    for i, (tx, ty) in enumerate(fluke_dn):
        t = i / 26.0
        rx = 8.8 + math.sin(t * math.pi) * 4.5
        ry = 5.8 * (1 - t * 0.58)
        draw_shaded_disc(layer, tx, ty, rx, ry, ("g1", "g2", "p0", "p1"))

    # 3. Tubuh Paus Sperma Putih raksasa dengan kepala kotak kolosal khas Moby Dick!
    for x in range(36, 219):
        t = (x - 36.0) / 182.0
        if t < 0.56:
            # Ekor ke punggung masif berpunuk
            u = t / 0.56
            top_y = 56.0 - (u ** 0.75) * 26.0
            bot_y = 60.0 + (u ** 0.72) * 24.0
            # Punuk punggung khas paus sperma di sekitar u = 0.42
            if 0.30 < u < 0.52:
                top_y -= math.sin(((u - 0.30) / 0.22) * math.pi) * 5.0
        else:
            # Kepala kotak spermaceti raksasa di 44% bagian depan!
            u = (t - 0.56) / 0.44
            top_y = 30.0 + (u ** 2.6) * 14.0
            # Rahang bawah paus sperma lebih sempit di bawah kepala kotak
            bot_y = 84.0 - (u ** 1.35) * 20.0
        y0 = max(3, int(round(top_y)))
        y1 = min(h - 4, int(round(bot_y)))
        span = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / span
            # Kulit putih alabaster-perak raksasa dengan bayangan biru-abu halus di bawah
            if v < 0.20:
                col = "p3"
            elif v < 0.52:
                col = "p2"
            elif v < 0.74:
                col = "p1"
            elif v < 0.88:
                col = "p0"
            else:
                col = "g3"
            put(layer, x, y, col)

    # 4. Sirip dada paus kokoh
    flip = sample_cubic((136, 72), (128, 82), (118, 90), (104, 96), steps=20)
    for i, (fx, fy) in enumerate(flip):
        t = i / 20.0
        draw_shaded_disc(layer, fx, fy, 8.8 * (1 - t * 0.62), 5.6 * (1 - t * 0.58), ("g2", "p0", "p1", "p2"))

    # 5. Rahang bawah panjang sempit dengan gigi kerucut + mata tua penuh tekad
    for x in range(166, 212):
        u = (x - 166.0) / 46.0
        jy = int(round(73.0 - u * 8.0))
        for dy in range(-2, 3):
            put(layer, x, jy + dy, "k" if dy in (-2, 2) else ("r0" if dy == -1 else "g3"))
        if x % 6 == 0:
            put(layer, x, jy - 1, "p3")
    draw_shaded_disc(layer, 168.0, 62.0, 3.2, 2.8, ("k", "k"))
    put(layer, 167, 61, "t3")
    put(layer, 166, 61, "p3")

    # 6. Bekas luka goresan gurita/harpoon legendaris di kepala & lambung + 2 Harpoon tertancap di punggung!
    for sx0, sy0, length in ((174, 38, 16), (186, 44, 14), (144, 44, 18), (116, 48, 15)):
        for st in range(length):
            put(layer, sx0 + st, sy0 + (st // 2), "r2" if st % 3 == 0 else "g3")
    # 2 Harpoon kayu-baja tertancap miring di punggung Moby Dick!
    for hx0, hy0, hdx, hdy in ((124, 34, -14, -22), (148, 32, -8, -24)):
        pts = sample_cubic((hx0, hy0), (hx0 + hdx * 0.4, hy0 + hdy * 0.4), (hx0 + hdx * 0.75, hy0 + hdy * 0.75), (hx0 + hdx, hy0 + hdy), steps=16)
        for ix, iy in pts:
            put(layer, int(round(ix)), int(round(iy)), "y0")
            put(layer, int(round(ix + 1)), int(round(iy)), "y1")
        # Tali tambang melambai dari ujung harpoon
        rope = sample_cubic((hx0 + hdx, hy0 + hdy), (hx0 + hdx - 10, hy0 + hdy + 8), (hx0 + hdx - 6, hy0 + hdy + 18), (hx0 + hdx - 16, hy0 + hdy + 22), steps=14)
        for rx, ry in rope:
            put(layer, int(round(rx)), int(round(ry)), "c1")

    composite(c, outline_canvas(layer, "k"))
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        for x in range(w):
            k = c[y][x]
            if k is not None:
                px[x, y] = FISH_PALETTE[k]
    return im


def main() -> None:
    KRAKEN_DIR.mkdir(parents=True, exist_ok=True)
    ITEMS_DIR.mkdir(parents=True, exist_ok=True)
    OUT_DIR.mkdir(parents=True, exist_ok=True)

    frames = [draw_kraken_frame(i) for i in range(COLS * ROWS)]
    sheet = Image.new("RGBA", (FRAME_W * COLS, FRAME_H * ROWS), (0, 0, 0, 0))
    for i, fr in enumerate(frames):
        col = i % COLS
        row = i // COLS
        sheet.alpha_composite(fr, (col * FRAME_W, row * FRAME_H))

    sheet_path = KRAKEN_DIR / "sheet.png"
    sheet.save(sheet_path, optimize=True)

    # Ikon 64x64 crop wajah Kraken
    icon_crop = frames[4].crop((144 - 48, 22, 144 + 48, 118)).resize((48, 48), Image.Resampling.NEAREST)
    icon_path = KRAKEN_DIR / "icon.png"
    icon_crop.save(icon_path, optimize=True)

    atlas = {
        "schemaVersion": 1,
        "id": "kraken_boss",
        "image": "sheet.png",
        "frameWidth": FRAME_W,
        "frameHeight": FRAME_H,
        "columns": COLS,
        "anchor": {"x": ANCHOR_X, "y": ANCHOR_Y},
        "animations": {
            "emerge": {
                "frames": [0, 1, 2, 3],
                "durationsMs": [167, 167, 167, 167],
                "fps": 6.0,
                "loop": True,
            },
            "thrash": {
                "frames": [4, 5, 6, 7],
                "durationsMs": [125, 125, 125, 125],
                "fps": 8.0,
                "loop": True,
            },
        },
        "wearables": [],
    }
    json_path = KRAKEN_DIR / "kraken_boss.json"
    json_path.write_text(json.dumps(atlas, indent=2) + "\n", encoding="utf-8")

    # Export sprite ikan besar resolusi asli
    shark_img = build_shark_world()
    shark_path = ITEMS_DIR / "shark_world.png"
    shark_img.save(shark_path, optimize=True)

    tuna_img = build_tuna_world()
    tuna_path = ITEMS_DIR / "tuna_world.png"
    tuna_img.save(tuna_path, optimize=True)

    mega_img = build_megalodon_world()
    mega_path = ITEMS_DIR / "megalodon_world.png"
    mega_img.save(mega_path, optimize=True)

    mosa_img = build_mosasaurus_world()
    mosa_path = ITEMS_DIR / "mosasaurus_world.png"
    mosa_img.save(mosa_path, optimize=True)

    moby_img = build_moby_dick_world()
    moby_path = ITEMS_DIR / "moby_dick_world.png"
    moby_img.save(moby_path, optimize=True)

    # Preview gabungan untuk inspeksi visual cepat
    pad = 12
    prev_w = FRAME_W * 2 + pad * 3
    prev_h = FRAME_H * 2 + 120 + pad * 4
    preview = Image.new("RGBA", (prev_w, prev_h), (14, 20, 36, 255))
    draw = ImageDraw.Draw(preview)
    draw.text((pad, 6), "KRAKEN BOSS (288x144 = FULL LAKE WIDTH) - EMERGE F0 & THRASH F5 + SHARK (96x48) & TUNA (64x32)", fill=(255, 224, 130, 255))
    for idx, (label, fr) in enumerate([("EMERGE #0", frames[0]), ("THRASH #5", frames[5])]):
        rx = pad + idx * (FRAME_W + pad)
        ry = 24
        draw.rectangle([rx, ry, rx + FRAME_W - 1, ry + FRAME_H - 1], fill=(20, 34, 62, 255), outline=(120, 178, 232, 255))
        draw.line([(rx, ry + ANCHOR_Y), (rx + FRAME_W - 1, ry + ANCHOR_Y)], fill=(84, 168, 255, 200))
        preview.alpha_composite(fr, (rx, ry))
        draw.text((rx + 4, ry + 4), label, fill=(210, 240, 255, 255))

    # Zoom 2x Hiu & Tuna di bagian bawah
    fish_y = 24 + FRAME_H + pad * 2
    draw.text((pad, fish_y - 16), "SHARK WORLD (96x48 @ 2x) & TUNA WORLD (64x32 @ 2x)", fill=(192, 232, 255, 255))
    shark_2x = shark_img.resize((shark_img.width * 2, shark_img.height * 2), Image.Resampling.NEAREST)
    tuna_2x = tuna_img.resize((tuna_img.width * 2, tuna_img.height * 2), Image.Resampling.NEAREST)
    draw.rectangle([pad, fish_y, pad + shark_2x.width + 8, fish_y + shark_2x.height + 8], fill=(24, 38, 66, 255), outline=(176, 114, 255, 255))
    preview.alpha_composite(shark_2x, (pad + 4, fish_y + 4))
    tx0 = pad + shark_2x.width + 24
    draw.rectangle([tx0, fish_y, tx0 + tuna_2x.width + 8, fish_y + tuna_2x.height + 8], fill=(24, 38, 66, 255), outline=(84, 168, 255, 255))
    preview.alpha_composite(tuna_2x, (tx0 + 4, fish_y + 4))

    prev_path = OUT_DIR / "kraken_and_big_fish_preview.png"
    preview.save(prev_path, optimize=True)
    print(f"OK kraken_boss -> {sheet_path} ({sheet.size})")
    print(f"OK shark_world -> {shark_path} ({shark_img.size})")
    print(f"OK tuna_world  -> {tuna_path} ({tuna_img.size})")
    print(f"OK megalodon   -> {mega_path} ({mega_img.size})")
    print(f"OK mosasaurus  -> {mosa_path} ({mosa_img.size})")
    print(f"OK moby_dick   -> {moby_path} ({moby_img.size})")
    print(f"OK preview     -> {prev_path}")


if __name__ == "__main__":
    main()
