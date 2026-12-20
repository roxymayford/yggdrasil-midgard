#!/usr/bin/env python3
"""Generator deterministik sprite pixel-art 12-frame (4 kolom x 3 baris) untuk SELURUH 10 spesies
ikan & monster laut berenang di Danau Bumi Yggdrasil (melengkapi Kraken Boss 8-frame):

  Baris 0 (frames 0..3)  `swim`     — siklus berenang 4-frame S-wave ekor + sirip + gelembung napas
  Baris 1 (frames 4..7)  `bite`     — antisipasi -> buka rahang lebar menerkam umpan -> gigit -> tarik!
  Baris 2 (frames 8..11) `struggle` — meronta keras saat melawan pancing & menggelepar saat tertangkap!

Spesies & resolusi frame 1:1 (tanpa anti-aliasing, outline luar 1 px #120D18, palet <= 32 warna):
  - fish_minnow     (32x24 -> 128x72)  Ikan Teri perak-biru lincah
  - fish_sardine    (32x24 -> 128x72)  Ikan Sarden bergaris hijau-biru
  - fish_catfish    (32x24 -> 128x72)  Ikan Lele berkumis lentik berombak
  - fish_carp       (32x24 -> 128x72)  Ikan Mujair bergaris oranye-perunggu
  - fish_goldfish   (32x24 -> 128x72)  Ikan Mas berekor kipas emas melambai
  - fish_tuna       (64x32 -> 256x96)  Ikan Tuna Sirip Kuning berkecepatan tinggi
  - fish_shark      (96x48 -> 384x144) Hiu Putih predator bergigi tajam
  - fish_mosasaurus (176x64 -> 704x192) Mosasaurus purba berekor S-wave & sirip dayung
  - fish_megalodon  (192x96 -> 768x288) Megalodon kolosal rahang menganga & bekas luka
  - fish_moby_dick  (224x104 -> 896x312) Moby Dick paus putih + semburan air + harpoon
  - fish_jormungandr (288x112 -> 1152x336) Jörmungandr Ular Dunia Nordik (SAGA) bersisik rune cyan & tanduk naga

Output:
  app/src/main/assets/fish/<itemId>/sheet.png
  app/src/main/assets/fish/<itemId>/<itemId>.json
"""

from __future__ import annotations

import json
import math
from pathlib import Path
from typing import Optional

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
FISH_ASSETS_DIR = ROOT / "app" / "src" / "main" / "assets" / "fish"

Rgba = tuple[int, int, int, int]
Canvas = list[list[Optional[str]]]
Pt = tuple[float, float]

# Palet terkurasi <= 32 warna (31 warna total, hue-shifted, arah cahaya 225 deg kiri-atas)
PALETTE: dict[str, Rgba] = {
    "k": (18, 13, 24, 255),      # Outline luar kanonik 1 px
    # Abu-biru baja (Hiu, Megalodon, bayangan Moby Dick)
    "g0": (26, 34, 52, 255),
    "g1": (52, 68, 94, 255),
    "g2": (88, 108, 138, 255),
    "g3": (136, 158, 184, 255),
    "g4": (186, 204, 222, 255),
    # Putih-perak perut, gigi, cipratan air & kulit Moby Dick
    "p0": (172, 196, 220, 255),
    "p1": (212, 228, 244, 255),
    "p2": (244, 248, 254, 255),
    "p3": (255, 255, 255, 255),
    # Biru kobalt-cyan (Tuna, Teri, air/gelembung)
    "t0": (22, 46, 98, 255),
    "t1": (36, 84, 162, 255),
    "t2": (64, 136, 212, 255),
    "t3": (136, 206, 248, 255),
    # Hijau-teal & zaitun (Mosasaurus, Sarden)
    "m0": (18, 52, 54, 255),
    "m1": (30, 84, 78, 255),
    "m2": (52, 126, 102, 255),
    "m3": (94, 168, 122, 255),
    # Krem gading & cokelat hangat (Lele, Mujair, perut Mosasaurus, harpoon)
    "c0": (84, 50, 34, 255),
    "c1": (138, 88, 54, 255),
    "c2": (196, 146, 94, 255),
    "c3": (236, 216, 174, 255),
    # Oranye-emas (Ikan Mas, sirip Tuna, Mujair, mata predator)
    "o0": (166, 66, 26, 255),
    "o1": (232, 114, 34, 255),
    "y0": (214, 152, 28, 255),
    "y1": (255, 204, 48, 255),
    "y2": (255, 244, 156, 255),
    # Merah rongga mulut, insang & luka bekas pertempuran
    "r0": (118, 22, 42, 255),
    "r1": (208, 44, 66, 255),
    "r2": (248, 122, 132, 255),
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


def sample_cubic(p0: Pt, p1: Pt, p2: Pt, p3: Pt, steps: int = 24) -> list[Pt]:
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
    light_dir: tuple[float, float] = (-0.56, -0.60),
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
            idx = min(n_ramp - 1, max(0, int(ndotl * (n_ramp - 0.15))))
            c[y][x] = ramp[idx]


def draw_spray(canvas: Canvas, pts: list[tuple[int, int, str]]) -> None:
    """Menggambar butiran gelembung & percikan air 1 px tajam tanpa outline berat."""
    for x, y, col in pts:
        put(canvas, x, y, col)


def canvas_to_image(canvas: Canvas) -> Image.Image:
    h = len(canvas)
    w = len(canvas[0])
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        row = canvas[y]
        for x in range(w):
            k = row[x]
            if k is not None:
                px[x, y] = PALETTE[k]
    return im


def anim_params(frame_idx: int) -> tuple[str, int, float, float, float, float, float]:
    """Mengembalikan parameter gerak 4-frame kunci per klip (`swim`, `bite`, `struggle`):
    (clip_name, phase, tail_wave, body_bend, lunge_x, jaw_open, fin_flap)
    """
    clip_idx = frame_idx // 4
    phase = frame_idx % 4
    if clip_idx == 0:  # swim: gelombang ekor & sirip alami berirama
        tail_wave = (-0.65, 0.25, 0.75, -0.15)[phase]
        body_bend = (-0.25, 0.15, 0.28, -0.10)[phase]
        lunge_x = (0.0, 0.4, 0.0, -0.3)[phase]
        jaw_open = (0.08, 0.12, 0.18, 0.08)[phase]
        fin_flap = (-0.5, 0.6, 0.2, -0.3)[phase]
        return ("swim", phase, tail_wave, body_bend, lunge_x, jaw_open, fin_flap)
    if clip_idx == 1:  # bite: antisipasi -> buka rahang lebar menerkam -> gigit -> tarik!
        tail_wave = (-0.95, 0.90, -0.45, 0.70)[phase]
        body_bend = (-0.35, 0.15, -0.20, 0.35)[phase]
        lunge_x = (-1.0, 1.35, 0.75, -0.55)[phase]
        jaw_open = (0.55, 1.00, 0.15, 0.35)[phase]
        fin_flap = (-0.9, 1.0, 0.4, -0.6)[phase]
        return ("bite", phase, tail_wave, body_bend, lunge_x, jaw_open, fin_flap)
    # struggle: C-bend ekstrem naik-turun + kibasan ekor liar + percikan air!
    tail_wave = (-1.35, 1.35, -1.10, 1.15)[phase]
    body_bend = (-1.00, 1.00, -0.75, 0.85)[phase]
    lunge_x = (-0.4, 0.6, -0.5, 0.5)[phase]
    jaw_open = (0.85, 0.45, 0.95, 0.55)[phase]
    fin_flap = (1.1, -1.1, 0.9, -0.9)[phase]
    return ("struggle", phase, tail_wave, body_bend, lunge_x, jaw_open, fin_flap)


# ============================================================================
# 1. IKAN KECIL & SEDANG (32x24, 5 spesies: Teri, Sarden, Lele, Mujair, Mas)
# ============================================================================

def draw_small_fish_frame(
    frame_idx: int,
    top_col: str,
    mid_col: str,
    hi_col: str,
    belly_col: str,
    fin_col: str,
    fin_hi: str,
    body_rx: float,
    body_ry: float,
    stripes: tuple[int, ...] = (),
    whiskers: bool = False,
    fan_tail: bool = False,
    eye_col: str = "y1",
) -> Image.Image:
    w, h = 32, 24
    clip, phase, tail_wave, body_bend, lunge_x, jaw_open, fin_flap = anim_params(frame_idx)
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    cx = 16.5 + lunge_x * 1.4
    cy = 12.0 + (1.0 if clip == "struggle" and phase in (1, 3) else (-0.8 if clip == "struggle" else 0.0))

    # 1. Ekor berayun hidup (kipas lebar untuk Ikan Mas, garpu untuk lainnya)
    tail_x0 = cx - body_rx + 1.0
    tail_len = 6.2 if fan_tail else 4.8
    tail_spread = 5.4 if fan_tail else 3.8
    for side in (-1.0, 1.0):
        ty_off = tail_wave * (2.6 if fan_tail else 2.2)
        p0 = (tail_x0, cy + body_bend * 1.1)
        p1 = (tail_x0 - tail_len * 0.5, cy + side * tail_spread * 0.55 + ty_off * 0.6)
        p2 = (tail_x0 - tail_len * 0.85, cy + side * tail_spread + ty_off)
        p3 = (tail_x0 - tail_len, cy + side * (tail_spread + (1.2 if fan_tail else 0.4)) + ty_off * 1.15)
        for i, (tx, ty) in enumerate(sample_cubic(p0, p1, p2, p3, steps=8)):
            t = i / 8.0
            rad = (2.1 if fan_tail else 1.5) * (1.0 - t * 0.45)
            draw_shaded_disc(layer, tx, ty, rad, rad, (fin_col, fin_hi))

    # 2. Sirip punggung (selalu menempel rapat di punggung meski melengkung saat struggle!)
    for dx in range(-3, 4):
        u = (dx + 3) / 6.0
        sx_f = cx + dx - 1
        t_pos = max(0.15, min(0.85, (sx_f - (cx - body_rx)) / max(1.0, body_rx * 2.0)))
        spine_here = cy + math.sin((t_pos - 0.5) * math.pi) * body_bend * 2.0 + (1.0 - t_pos) * tail_wave * 1.2
        half_h_here = body_ry * math.sin((t_pos ** 0.82) * math.pi)
        base_y = spine_here - half_h_here + 1.0
        dh = 2.6 * math.sin(u * math.pi) + (0.7 if clip != "swim" else 0.0)
        for dy in range(0, max(1, int(round(dh)))):
            put(layer, int(round(sx_f)), int(round(base_y - dy)), fin_hi if dy > 0 else fin_col)

    # 3. Tubuh ikan melengkung organik (C-bend saat berenang / meronta!)
    x_start = max(3, int(round(cx - body_rx)))
    x_end = min(w - 3, int(round(cx + body_rx)))
    span_x = max(1.0, float(x_end - x_start))
    for x in range(x_start, x_end + 1):
        t = (x - x_start) / span_x  # 0 = pangkal ekor, 1 = ujung moncong
        curve_y = cy + math.sin((t - 0.5) * math.pi) * body_bend * 2.0 + (1.0 - t) * tail_wave * 1.2
        half_h = body_ry * math.sin(max(0.05, t ** 0.82) * math.pi)
        y0 = max(2, int(round(curve_y - half_h)))
        y1 = min(h - 3, int(round(curve_y + half_h)))
        yspan = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / yspan
            if v < 0.24:
                col = hi_col if 0.22 < t < 0.78 else mid_col
            elif v < 0.56:
                col = mid_col
            elif v < 0.70:
                col = top_col
            else:
                col = belly_col
            put(layer, x, y, col)
        # Garis belang tubuh
        if stripes:
            for st_x in stripes:
                if abs(x - int(round(cx - 5 + st_x))) <= 0:
                    for y in range(y0 + 1, max(y0 + 2, int(round(curve_y + half_h * 0.25)))):
                        put(layer, x, y, top_col)

    # 4. Sirip dada mengepak hidup
    fx = int(round(cx + 1.0))
    fy = int(round(cy + body_ry * 0.45 + fin_flap * 1.1))
    put(layer, fx, fy, fin_col)
    put(layer, fx - 1, fy + 1, fin_hi)
    put(layer, fx - 2, fy + 1 + (1 if fin_flap > 0 else 0), fin_col)

    # 5. Mulut terbuka (jelas saat `bite` & `struggle`!) + mata ekspresif
    head_y = int(round(cy + body_bend * 1.2))
    mouth_x = min(w - 3, int(round(cx + body_rx - 1)))
    if jaw_open >= 0.45:
        open_h = 2 if jaw_open > 0.75 else 1
        for dy in range(0, open_h + 1):
            put(layer, mouth_x, head_y + 1 + dy, "r1")
            put(layer, mouth_x - 1, head_y + 1 + dy, "r0")
        put(layer, mouth_x + 1, head_y + 2, mid_col)

    # Mata (berkilau fokus saat bite/struggle)
    ex = min(w - 4, int(round(cx + body_rx - 3.6)))
    ey = max(3, head_y - 1)
    put(layer, ex, ey, "k")
    put(layer, ex - 1, ey, eye_col if clip != "struggle" else "y2")
    put(layer, ex - 1, ey - 1, "p3")

    # Kumis lentik Ikan Lele ikut melambai!
    if whiskers:
        wy_off = int(round(fin_flap * 1.4))
        put(layer, mouth_x + 1, head_y + 1, "c0")
        put(layer, mouth_x + 2, head_y + 2 + wy_off, "c0")
        put(layer, mouth_x + 1, head_y + 3, "c0")
        put(layer, mouth_x + 2, head_y + 4 - wy_off, "c0")

    composite(c, outline_canvas(layer, "k"))

    # 6. Efek gelembung / gigitan / cipratan air di luar outline!
    if clip == "swim" and phase in (2, 3):
        bx = min(w - 2, mouth_x + 2)
        by = max(2, head_y - 2 - (phase - 2) * 2)
        draw_spray(c, [(bx, by, "p3"), (bx - 1, by - 1, "t3")])
    elif clip == "bite":
        if phase == 1:
            draw_spray(c, [(mouth_x + 2, head_y - 2, "y2"), (mouth_x + 2, head_y + 3, "t3")])
        elif phase == 2:
            draw_spray(c, [(mouth_x + 2, head_y, "p3"), (mouth_x + 3, head_y - 2, "y2"), (mouth_x + 3, head_y + 2, "t3")])
        elif phase == 3:
            draw_spray(c, [(int(tail_x0 - 4), int(cy - 3), "t3"), (mouth_x + 2, head_y - 3, "p3")])
    elif clip == "struggle":
        sp = [
            [(4, 4, "p3"), (27, 4, "t3"), (28, 18, "p2")],
            [(5, 19, "p3"), (26, 3, "p3"), (3, 10, "t3")],
            [(6, 3, "t3"), (27, 19, "p3"), (29, 9, "p2")],
            [(3, 18, "p2"), (25, 4, "p3"), (28, 14, "t3")],
        ][phase]
        draw_spray(c, sp)

    return canvas_to_image(c)


# ============================================================================
# 2. IKAN TUNA SIRIP KUNING (64x32, 12 frames)
# ============================================================================

def draw_tuna_frame(frame_idx: int) -> Image.Image:
    w, h = 64, 32
    clip, phase, tail_wave, body_bend, lunge_x, jaw_open, fin_flap = anim_params(frame_idx)
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    shift_x = lunge_x * 2.2
    cy_base = 16.0 + (1.4 if clip == "struggle" and phase in (1, 3) else (-1.2 if clip == "struggle" else 0.0))

    # 1. Ekor garpu sabit berayun kencang
    tx0 = 14.0 + shift_x
    ty0 = cy_base + tail_wave * 2.8
    for side in (-1.0, 1.0):
        fork = sample_cubic(
            (tx0, ty0),
            (tx0 - 5.0, ty0 + side * 4.5 + tail_wave * 1.4),
            (tx0 - 8.5, ty0 + side * 8.5 + tail_wave * 2.2),
            (tx0 - 11.0 + abs(tail_wave) * 1.6, ty0 + side * 11.5 + tail_wave * 2.6),
            steps=14,
        )
        for i, (tx, ty) in enumerate(fork):
            t = i / 14.0
            draw_shaded_disc(layer, tx, ty, 3.0 * (1 - t * 0.68), 2.3 * (1 - t * 0.65), ("t0", "t1", "t2"))

    # 2. Sirip punggung emas & finlets
    dorsal = sample_cubic(
        (36 + shift_x, cy_base - 7 - body_bend * 1.8),
        (32 + shift_x, cy_base - 11 - body_bend * 1.4),
        (27 + shift_x, cy_base - 12 + tail_wave * 0.8),
        (23 + shift_x, cy_base - 13 + tail_wave * 1.1),
        steps=12,
    )
    for i, (dx, dy) in enumerate(dorsal):
        t = i / 12.0
        draw_shaded_disc(layer, dx, dy, 3.2 * (1 - t * 0.65), 2.4 * (1 - t * 0.62), ("y0", "y1", "y2"))

    # 3. Badan torpedo berotot dengan lengkung S-wave dinamis
    x0 = max(4, int(round(12 + shift_x)))
    x1 = min(w - 3, int(round(59 + shift_x)))
    span_x = max(1.0, float(x1 - x0))
    for x in range(x0, x1 + 1):
        t = (x - x0) / span_x
        spine_y = cy_base + math.sin((t - 0.5) * math.pi) * body_bend * 2.6 + (1.0 - t) * tail_wave * 2.6
        half_h = 2.0 + math.sin(t ** 0.85 * math.pi) * 7.8
        y0 = max(2, int(round(spine_y - half_h)))
        y1 = min(h - 3, int(round(spine_y + half_h)))
        yspan = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / yspan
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
        if x in (int(x0 + 6), int(x0 + 10), int(x0 + 14)):
            put(layer, x, y0 - 1, "y1")
            put(layer, x, y1 + 1, "y1")

    # 4. Sirip dada emas mengepak
    pec = sample_cubic(
        (42 + shift_x, cy_base + 3 + body_bend * 1.2),
        (37 + shift_x, cy_base + 7 + fin_flap * 2.2),
        (33 + shift_x, cy_base + 10 + fin_flap * 2.6),
        (29 + shift_x, cy_base + 12 + fin_flap * 2.8),
        steps=10,
    )
    for i, (px, py) in enumerate(pec):
        t = i / 10.0
        draw_shaded_disc(layer, px, py, 2.8 * (1 - t * 0.62), 2.0 * (1 - t * 0.60), ("y0", "y1", "y2"))

    # 5. Rahang membuka saat bite/struggle + mata emas & insang
    head_y = cy_base + body_bend * 2.2
    if jaw_open > 0.35:
        mh = int(round(1.5 + jaw_open * 2.6))
        for mx in range(x1 - 7, x1 + 1):
            for my in range(int(head_y + 1), int(head_y + 1 + mh)):
                put(layer, mx, my, "r0" if my == int(head_y + 1) else "r1")
    draw_shaded_disc(layer, x1 - 7.5, head_y - 1.5, 2.0, 2.0, ("y1", "y2"))
    put(layer, int(round(x1 - 7.5)), int(round(head_y - 1.5)), "k")
    put(layer, int(round(x1 - 8.5)), int(round(head_y - 2.5)), "p3")
    for gy in range(int(head_y - 3), int(head_y + 4)):
        put(layer, int(round(x1 - 13)), gy, "t0")

    composite(c, outline_canvas(layer, "k"))
    if clip == "bite" and phase in (1, 2):
        draw_spray(c, [(min(w - 2, x1 + 2), int(head_y - 2), "y2"), (min(w - 2, x1 + 3), int(head_y + 1), "p3"), (min(w - 2, x1 + 1), int(head_y + 4), "t3")])
    elif clip == "struggle":
        sp = [
            [(6, 4, "p3"), (12, 27, "t3"), (56, 5, "p3"), (60, 24, "t3")],
            [(8, 26, "p3"), (18, 4, "t3"), (58, 26, "p3"), (54, 4, "p2")],
            [(5, 10, "t3"), (20, 27, "p3"), (60, 12, "p3"), (50, 3, "t3")],
            [(10, 5, "p3"), (6, 25, "t3"), (57, 6, "p2"), (61, 22, "p3")],
        ][phase]
        draw_spray(c, sp)
    return canvas_to_image(c)


# ============================================================================
# 3. HIU PUTIH (96x48, 12 frames)
# ============================================================================

def draw_shark_frame(frame_idx: int) -> Image.Image:
    w, h = 96, 48
    clip, phase, tail_wave, body_bend, lunge_x, jaw_open, fin_flap = anim_params(frame_idx)
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    shift_x = lunge_x * 2.8
    cy_base = 24.5 + (1.8 if clip == "struggle" and phase in (1, 3) else (-1.5 if clip == "struggle" else 0.0))

    # 1. Ekor sabit asimetris mengibas lebar
    tx0 = 23.0 + shift_x
    ty0 = cy_base + tail_wave * 3.6
    tail_up = sample_cubic(
        (tx0, ty0),
        (tx0 - 8.0, ty0 - 8.0 + tail_wave * 1.5),
        (tx0 - 13.0, ty0 - 16.0 + tail_wave * 2.4),
        (tx0 - 18.0 + abs(tail_wave) * 2.2, ty0 - 21.0 + tail_wave * 3.0),
        steps=24,
    )
    for i, (tx, ty) in enumerate(tail_up):
        t = i / 24.0
        draw_shaded_disc(layer, tx, ty, 5.2 * (1 - t * 0.78), 3.8 * (1 - t * 0.72), ("g0", "g1", "g2", "g3"))
    tail_dn = sample_cubic(
        (tx0, ty0 + 2.0),
        (tx0 - 7.0, ty0 + 7.0 + tail_wave * 1.4),
        (tx0 - 11.0, ty0 + 12.0 + tail_wave * 2.2),
        (tx0 - 15.0 + abs(tail_wave) * 1.8, ty0 + 17.5 + tail_wave * 2.6),
        steps=18,
    )
    for i, (tx, ty) in enumerate(tail_dn):
        t = i / 18.0
        draw_shaded_disc(layer, tx, ty, 4.4 * (1 - t * 0.75), 3.2 * (1 - t * 0.70), ("g0", "g1", "g2"))

    # 2. Sirip punggung tajam ikut miring
    dorsal_shift_y = int(round(cy_base - 24.5 - body_bend * 2.2))
    for row in range(0, 17):
        t = row / 16.0
        sy = 4 + row + dorsal_shift_y
        x_left = int(round(41 + shift_x + t * 1 - (1 - t) * 2 - tail_wave * 1.2 * (1 - t)))
        x_right = int(round(43 + shift_x + t * 13 - tail_wave * 0.8 * (1 - t)))
        for sx in range(x_left, x_right + 1):
            u = (sx - x_left) / max(1.0, float(x_right - x_left))
            col = "g4" if u < 0.25 else ("g3" if u < 0.55 else ("g2" if u < 0.82 else "g1"))
            put(layer, sx, sy, col)

    # 3. Tubuh torpedo Hiu mulus dengan gelombang S-wave
    x0 = max(6, int(round(18 + shift_x)))
    x1 = min(w - 3, int(round(91 + shift_x)))
    span_x = max(1.0, float(x1 - x0))
    for x in range(x0, x1 + 1):
        t = (x - x0) / span_x
        spine_y = cy_base + math.sin((t - 0.5) * math.pi) * body_bend * 3.4 + (1.0 - t) * tail_wave * 3.4
        top_y = spine_y - math.sin(t ** 0.78 * math.pi) * 10.5
        bot_y = spine_y + 1.5 + math.sin(t ** 0.72 * math.pi) * 9.8
        if t > 0.84:
            bot_y -= (t - 0.84) * 24.0
        y0 = max(2, int(round(top_y)))
        y1 = min(h - 3, int(round(bot_y)))
        yspan = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / yspan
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

    # 4. Sirip dada mengepak dinamis
    pec = sample_cubic(
        (60 + shift_x, cy_base + 4 + body_bend * 1.5),
        (56 + shift_x, cy_base + 11 + fin_flap * 2.5),
        (50 + shift_x, cy_base + 16 + fin_flap * 3.2),
        (42 + shift_x, cy_base + 20 + fin_flap * 3.6),
        steps=18,
    )
    for i, (px, py) in enumerate(pec):
        t = i / 18.0
        draw_shaded_disc(layer, px, py, 5.2 * (1 - t * 0.74), 3.2 * (1 - t * 0.68), ("g0", "g1", "g2", "g3"))

    # 5. Rahang hidup (menganga lebar saat bite/struggle, mengatup rapat saat chomp!)
    head_y = cy_base + body_bend * 2.8
    jaw_h = 1.6 + jaw_open * 5.2
    mx0 = int(round(x1 - 19))
    mx1 = int(round(x1 - 4))
    for x in range(mx0, mx1 + 1):
        u = (x - mx0) / max(1.0, float(mx1 - mx0))
        my_top = int(round(head_y + 2.5 - math.sin(u * math.pi) * (1.2 + jaw_open * 1.4)))
        my_bot = int(round(head_y + 3.5 + math.sin(u * math.pi) * jaw_h))
        for y in range(my_top, my_bot + 1):
            put(layer, x, y, "k" if y == my_top or y == my_bot else ("r0" if y < my_top + 2 else "r1"))
    for gx in range(mx0 + 1, mx1, 3):
        u = (gx - mx0) / max(1.0, float(mx1 - mx0))
        ty = int(round(head_y + 2.5 - math.sin(u * math.pi) * (1.2 + jaw_open * 1.4)))
        by = int(round(head_y + 3.5 + math.sin(u * math.pi) * jaw_h))
        put(layer, gx, ty + 1, "p3")
        if jaw_open > 0.35:
            put(layer, gx + 1, ty + 2, "p2")
            put(layer, gx + 1, by - 1, "p2")

    # 6. Insang & mata predator
    for gi in range(3):
        gx = int(round(x1 - 28 - gi * 3))
        for gy in range(int(head_y - 3), int(head_y + 4)):
            put(layer, gx, gy, "g0")
    draw_shaded_disc(layer, x1 - 12.0, head_y - 3.5, 2.0, 2.0, ("k", "k"))
    put(layer, int(round(x1 - 13)), int(round(head_y - 4)), "y1" if clip != "bite" else "r1")
    put(layer, int(round(x1 - 13)), int(round(head_y - 5)), "p3")

    composite(c, outline_canvas(layer, "k"))
    if clip == "bite" and phase in (1, 2):
        draw_spray(c, [(min(w - 2, x1 + 1), int(head_y - 3), "y2"), (min(w - 2, x1 + 2), int(head_y + 3), "p3"), (min(w - 2, x1), int(head_y + 8), "t3")])
    elif clip == "struggle":
        sp = [
            [(8, 8, "p3"), (20, 42, "t3"), (88, 9, "p3"), (91, 38, "t3")],
            [(10, 40, "p3"), (30, 5, "t3"), (90, 40, "p3"), (84, 6, "p2")],
            [(6, 18, "t3"), (26, 44, "p3"), (92, 20, "p3"), (78, 4, "t3")],
            [(14, 7, "p3"), (8, 38, "t3"), (87, 10, "p2"), (92, 34, "p3")],
        ][phase]
        draw_spray(c, sp)
    return canvas_to_image(c)


# ============================================================================
# 4. MOSASAURUS PURBA (176x64, 12 frames)
# ============================================================================

def draw_mosasaurus_frame(frame_idx: int) -> Image.Image:
    w, h = 176, 64
    clip, phase, tail_wave, body_bend, lunge_x, jaw_open, fin_flap = anim_params(frame_idx)
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    shift_x = lunge_x * 3.8
    cy_base = 32.0 + (2.0 if clip == "struggle" and phase in (1, 3) else (-1.8 if clip == "struggle" else 0.0))
    phase_ang = phase * (math.pi * 0.5)

    # 1. Ekor vertikal reptil laut mengibas S-wave kuat
    tx0 = 36.0 + shift_x
    ty0 = cy_base + tail_wave * 5.2
    tail_top = sample_cubic(
        (tx0, ty0 - 1),
        (tx0 - 14.0, ty0 - 8 + tail_wave * 1.8),
        (tx0 - 24.0, ty0 - 16 + tail_wave * 2.8),
        (tx0 - 31.0 + abs(tail_wave) * 3.5, ty0 - 21 + tail_wave * 3.6),
        steps=22,
    )
    for i, (tx, ty) in enumerate(tail_top):
        t = i / 22.0
        draw_shaded_disc(layer, tx, ty, 4.5 * (1 - t * 0.72), 3.6 * (1 - t * 0.65), ("m0", "m1", "m2"))
    tail_bot = sample_cubic(
        (tx0 + 2, ty0 + 1),
        (tx0 - 14.0, ty0 + 10 + tail_wave * 1.8),
        (tx0 - 24.0, ty0 + 19 + tail_wave * 2.8),
        (tx0 - 32.0 + abs(tail_wave) * 3.5, ty0 + 25 + tail_wave * 3.6),
        steps=26,
    )
    for i, (tx, ty) in enumerate(tail_bot):
        t = i / 26.0
        draw_shaded_disc(layer, tx, ty, 5.5 * (1 - t * 0.76), 4.2 * (1 - t * 0.70), ("m0", "m1", "m2", "m3"))

    # 2. Tubuh reptil panjang menggeliat S-curve hidup!
    x0 = max(10, int(round(18 + shift_x)))
    x1 = min(w - 3, int(round(170 + shift_x)))
    span_x = max(1.0, float(x1 - x0))
    wave_amp = 6.2 if clip == "struggle" else 4.2
    for x in range(x0, x1 + 1):
        t = (x - x0) / span_x
        spine_y = (
            cy_base
            + math.sin(t * math.pi * 2.3 - phase_ang) * wave_amp * (1.0 - t * 0.48)
            + math.sin((t - 0.5) * math.pi) * body_bend * 3.2
        )
        if t < 0.72:
            u = t / 0.72
            half_h = 2.6 + math.sin((u ** 1.05) * math.pi * 0.88) * 11.5
        else:
            ht = (t - 0.72) / 0.28
            neck_h = 2.6 + math.sin(math.pi * 0.88) * 11.5
            half_h = neck_h * (1.0 - ht * 0.42) + math.sin(ht * math.pi) * 2.2
        y0 = max(3, int(round(spine_y - half_h)))
        y1 = min(h - 3, int(round(spine_y + half_h)))
        yspan = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / yspan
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
                col = "c3"
            else:
                col = "c2"
            put(layer, x, y, col)
        # Duri punggung mengikuti lekuk tulang belakang
        if 0.12 < t < 0.70 and (x - x0) % 6 == 0:
            put(layer, x, y0 - 1, "m3")
            put(layer, x + 1, y0 - 1, "m2")
            put(layer, x, y0 - 2, "c3")

    # 3. Sirip dayung depan & belakang mendayung bergantian!
    ff_sweep = fin_flap * 7.5
    hf_sweep = -fin_flap * 6.0
    front_flip = sample_cubic(
        (114 + shift_x, cy_base + 6 + body_bend * 1.5),
        (108 + shift_x + ff_sweep * 0.4, cy_base + 15 + fin_flap * 2.5),
        (98 + shift_x + ff_sweep * 0.8, cy_base + 22 + fin_flap * 3.5),
        (86 + shift_x + ff_sweep, cy_base + 27 + fin_flap * 3.0),
        steps=20,
    )
    for i, (fx, fy) in enumerate(front_flip):
        t = i / 20.0
        draw_shaded_disc(layer, fx, fy, 7.2 * (1 - t * 0.65), 4.2 * (1 - t * 0.60), ("m0", "m1", "m2", "m3"))
    hind_flip = sample_cubic(
        (72 + shift_x, cy_base + 7 - body_bend * 1.2),
        (66 + shift_x + hf_sweep * 0.4, cy_base + 15 - fin_flap * 2.0),
        (58 + shift_x + hf_sweep * 0.8, cy_base + 21 - fin_flap * 2.8),
        (49 + shift_x + hf_sweep, cy_base + 25 - fin_flap * 2.5),
        steps=16,
    )
    for i, (fx, fy) in enumerate(hind_flip):
        t = i / 16.0
        draw_shaded_disc(layer, fx, fy, 5.4 * (1 - t * 0.65), 3.4 * (1 - t * 0.60), ("m0", "m1", "m2"))

    # 4. Rahang buaya laut membuka lebar saat bite/struggle + deretan taring!
    head_y = cy_base + body_bend * 2.6
    jaw_h = 1.6 + jaw_open * 7.4
    mx0 = int(round(x1 - 36))
    mx1 = int(round(x1 - 1))
    for x in range(mx0, mx1 + 1):
        u = (x - mx0) / max(1.0, float(mx1 - mx0))
        my_top = int(round(head_y + 0.5 - math.sin(u * math.pi) * (1.2 + jaw_open * 1.8)))
        my_bot = int(round(head_y + 2.2 + math.sin(u * math.pi) * jaw_h))
        for y in range(my_top, my_bot + 1):
            put(layer, x, y, "k" if y == my_top or y == my_bot else ("r0" if y < my_top + 3 else "r1"))
    for gx in range(mx0 + 3, mx1 - 1, 4):
        u = (gx - mx0) / max(1.0, float(mx1 - mx0))
        ty = int(round(head_y + 0.5 - math.sin(u * math.pi) * (1.2 + jaw_open * 1.8)))
        by = int(round(head_y + 2.2 + math.sin(u * math.pi) * jaw_h))
        put(layer, gx, ty + 1, "p3")
        if jaw_open > 0.30:
            put(layer, gx, ty + 2, "p2")
            put(layer, gx + 1, by - 1, "p3")
            put(layer, gx + 1, by - 2, "p2")

    # 5. Mata reptil emas menyala
    ex = int(round(x1 - 26))
    ey = int(round(head_y - 5.5))
    draw_shaded_disc(layer, ex, ey, 3.0, 2.5, ("k", "k"))
    draw_shaded_disc(layer, ex, ey, 2.0, 1.8, ("y1", "y2"))
    put(layer, ex, ey - 1, "k")
    put(layer, ex, ey, "k")
    put(layer, ex - 1, ey - 1, "p3")

    composite(c, outline_canvas(layer, "k"))
    if clip == "bite" and phase in (1, 2):
        draw_spray(c, [(min(w - 2, x1 + 1), int(head_y - 5), "y2"), (min(w - 2, x1 + 2), int(head_y + 3), "p3"), (min(w - 2, x1 - 2), int(head_y + 11), "t3")])
    elif clip == "struggle":
        sp = [
            [(10, 8, "p3"), (32, 56, "t3"), (164, 10, "p3"), (170, 50, "t3")],
            [(14, 54, "p3"), (42, 6, "t3"), (168, 52, "p3"), (156, 8, "p2")],
            [(8, 22, "t3"), (36, 58, "p3"), (171, 24, "p3"), (148, 6, "t3")],
            [(18, 10, "p3"), (12, 50, "t3"), (162, 12, "p2"), (170, 44, "p3")],
        ][phase]
        draw_spray(c, sp)
    return canvas_to_image(c)


# ============================================================================
# 5. MEGALODON KOLOSAL (192x96, 12 frames)
# ============================================================================

def draw_megalodon_frame(frame_idx: int) -> Image.Image:
    w, h = 192, 96
    clip, phase, tail_wave, body_bend, lunge_x, jaw_open, fin_flap = anim_params(frame_idx)
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    shift_x = lunge_x * 4.5
    cy_base = 49.0 + (2.8 if clip == "struggle" and phase in (1, 3) else (-2.4 if clip == "struggle" else 0.0))

    # 1. Ekor sabit raksasa mengibas dahsyat
    tx0 = 46.0 + shift_x
    ty0 = cy_base + tail_wave * 6.5
    tail_up = sample_cubic(
        (tx0, ty0),
        (tx0 - 16.0, ty0 - 16.0 + tail_wave * 2.2),
        (tx0 - 26.0, ty0 - 32.0 + tail_wave * 3.8),
        (tx0 - 38.0 + abs(tail_wave) * 5.0, ty0 - 44.0 + tail_wave * 5.0),
        steps=34,
    )
    for i, (tx, ty) in enumerate(tail_up):
        t = i / 34.0
        draw_shaded_disc(layer, tx, ty, 10.8 * (1 - t * 0.78), 7.4 * (1 - t * 0.72), ("g0", "g1", "g2", "g3"))
    tail_dn = sample_cubic(
        (tx0, ty0 + 4.0),
        (tx0 - 14.0, ty0 + 15.0 + tail_wave * 2.0),
        (tx0 - 22.0, ty0 + 26.0 + tail_wave * 3.4),
        (tx0 - 31.0 + abs(tail_wave) * 4.0, ty0 + 37.0 + tail_wave * 4.5),
        steps=26,
    )
    for i, (tx, ty) in enumerate(tail_dn):
        t = i / 26.0
        draw_shaded_disc(layer, tx, ty, 9.0 * (1 - t * 0.76), 6.4 * (1 - t * 0.70), ("g0", "g1", "g2"))

    # 2. Sirip punggung kolosal bertakik bekas luka
    d_yoff = int(round(cy_base - 49.0 - body_bend * 3.2))
    for row in range(0, 30):
        t = row / 29.0
        sy = 4 + row + d_yoff
        x_left = int(round(78 + shift_x + t * 2 - (1 - t) * 4 - tail_wave * 2.2 * (1 - t)))
        x_right = int(round(82 + shift_x + t * 28 - tail_wave * 1.4 * (1 - t)))
        if 11 <= row <= 15:
            x_left += 4
        for sx in range(x_left, x_right + 1):
            u = (sx - x_left) / max(1.0, float(x_right - x_left))
            col = "g4" if u < 0.18 else ("g3" if u < 0.48 else ("g2" if u < 0.78 else "g1"))
            put(layer, sx, sy, col)

    # 3. Tubuh Megalodon kolosal berotot dengan S-wave dinamis
    x0 = max(12, int(round(36 + shift_x)))
    x1 = min(w - 3, int(round(186 + shift_x)))
    span_x = max(1.0, float(x1 - x0))
    for x in range(x0, x1 + 1):
        t = (x - x0) / span_x
        spine_y = cy_base + math.sin((t - 0.5) * math.pi) * body_bend * 4.8 + (1.0 - t) * tail_wave * 5.8
        top_y = spine_y - math.sin(t ** 0.74 * math.pi) * 24.0
        bot_y = spine_y + 4.0 + math.sin(t ** 0.70 * math.pi) * 21.5
        if t > 0.80:
            bot_y -= (t - 0.80) * 68.0
        y0 = max(2, int(round(top_y)))
        y1 = min(h - 3, int(round(bot_y)))
        yspan = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / yspan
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

    # 4. Sirip dada raksasa & sirip perut mengepak
    pec = sample_cubic(
        (118 + shift_x, cy_base + 9 + body_bend * 2.2),
        (110 + shift_x + fin_flap * 4.0, cy_base + 23 + fin_flap * 4.0),
        (98 + shift_x + fin_flap * 7.0, cy_base + 33 + fin_flap * 5.0),
        (82 + shift_x + fin_flap * 9.0, cy_base + 41 + fin_flap * 4.5),
        steps=26,
    )
    for i, (px, py) in enumerate(pec):
        t = i / 26.0
        draw_shaded_disc(layer, px, py, 10.5 * (1 - t * 0.72), 6.5 * (1 - t * 0.68), ("g0", "g1", "g2", "g3"))
    pelvic = sample_cubic(
        (72 + shift_x, cy_base + 17 - body_bend * 1.5),
        (66 + shift_x, cy_base + 25 - fin_flap * 2.5),
        (60 + shift_x, cy_base + 31 - fin_flap * 3.0),
        (54 + shift_x, cy_base + 34 - fin_flap * 3.0),
        steps=14,
    )
    for i, (px, py) in enumerate(pelvic):
        t = i / 14.0
        draw_shaded_disc(layer, px, py, 5.2 * (1 - t * 0.68), 3.4 * (1 - t * 0.65), ("g0", "g1", "g2"))

    # 5. Rahang raksasa menganga-mengatup sesuai `jaw_open` (super garang saat bite & struggle!)
    head_y = cy_base + body_bend * 4.0
    jaw_h = 4.2 + jaw_open * 13.0
    mx0 = int(round(x1 - 46))
    mx1 = int(round(x1 - 6))
    for x in range(mx0, mx1 + 1):
        u = (x - mx0) / max(1.0, float(mx1 - mx0))
        my_top = int(round(head_y + 3.0 - math.sin(u * math.pi) * (2.5 + jaw_open * 4.0)))
        my_bot = int(round(head_y + 5.5 + math.sin(u * math.pi) * jaw_h))
        for y in range(my_top, my_bot + 1):
            col = "k" if y == my_top or y == my_bot else ("r0" if y < my_top + 5 else "r1")
            put(layer, x, y, col)
    for gx in range(mx0 + 4, mx1 - 2, 5):
        u = (gx - mx0) / max(1.0, float(mx1 - mx0))
        ty = int(round(head_y + 3.0 - math.sin(u * math.pi) * (2.5 + jaw_open * 4.0)))
        by = int(round(head_y + 5.5 + math.sin(u * math.pi) * jaw_h))
        for dx in (0, 1, 2):
            put(layer, gx + dx, ty + 1, "p3")
            put(layer, gx + dx, by - 1, "p2")
        put(layer, gx + 1, ty + 2, "p3")
        if jaw_open > 0.35:
            put(layer, gx + 1, ty + 3, "p2")
            put(layer, gx + 1, by - 2, "p3")
            put(layer, gx + 1, by - 3, "p2")

    # 6. 5 insang + 3 bekas luka cakaran + mata merah-emas ganas
    for gi in range(5):
        gx = int(round(x1 - 58 - gi * 5))
        for gy in range(int(head_y - 7), int(head_y + 8)):
            put(layer, gx, gy, "g0")
            put(layer, gx + 1, gy, "k" if gy % 2 == 0 else "g0")
    for s_off in (0, 4, 8):
        for step in range(12):
            put(layer, int(round(x0 + 54 + s_off + step)), int(round(cy_base - 11 + step)), "r2" if step % 2 == 0 else "p1")
    draw_shaded_disc(layer, x1 - 28.0, head_y - 9.0, 3.8, 3.2, ("k", "k"))
    draw_shaded_disc(layer, x1 - 28.0, head_y - 9.0, 2.2, 2.0, ("r1", "y1"))
    put(layer, int(round(x1 - 29)), int(round(head_y - 10)), "p3")

    composite(c, outline_canvas(layer, "k"))
    if clip == "bite" and phase in (1, 2):
        draw_spray(c, [(min(w - 2, x1 + 1), int(head_y - 10), "y2"), (min(w - 2, x1 + 2), int(head_y + 4), "p3"), (min(w - 2, x1 - 4), int(head_y + 18), "t3")])
    elif clip == "struggle":
        sp = [
            [(10, 12, "p3"), (24, 82, "t3"), (180, 14, "p3"), (186, 76, "t3"), (96, 8, "p2")],
            [(16, 84, "p3"), (42, 10, "t3"), (184, 80, "p3"), (170, 10, "p2"), (120, 88, "t3")],
            [(8, 36, "t3"), (34, 88, "p3"), (187, 36, "p3"), (160, 8, "t3"), (80, 10, "p3")],
            [(22, 14, "p3"), (12, 74, "t3"), (178, 18, "p2"), (186, 66, "p3"), (110, 12, "t3")],
        ][phase]
        draw_spray(c, sp)
    return canvas_to_image(c)


# ============================================================================
# 6. MOBY DICK PAUS SPERMA PUTIH (224x104, 12 frames)
# ============================================================================

def draw_moby_dick_frame(frame_idx: int) -> Image.Image:
    w, h = 224, 104
    clip, phase, tail_wave, body_bend, lunge_x, jaw_open, fin_flap = anim_params(frame_idx)
    c = new_canvas(w, h)
    layer = new_canvas(w, h)

    shift_x = lunge_x * 4.5
    cy_base = 56.0 + (2.6 if clip == "struggle" and phase in (1, 3) else (-2.2 if clip == "struggle" else 0.0))

    # 1. Semburan air mancur (water spout) berdenyut & meledak tinggi saat bite/struggle!
    spout_scale = (0.75, 1.05, 1.25, 0.90)[phase] if clip == "swim" else (1.0, 1.55, 1.40, 1.15)[phase]
    sx0 = min(w - 26, 194.0 + shift_x)
    sy0 = cy_base - 26.0 + body_bend * 2.5
    spout_l = sample_cubic((sx0, sy0), (sx0 - 3, sy0 - 12 * spout_scale), (sx0 - 11, sy0 - 19 * spout_scale), (sx0 - 20, sy0 - 14 * spout_scale), steps=18)
    spout_r = sample_cubic((sx0 + 2, sy0), (sx0 + 5, sy0 - 14 * spout_scale), (sx0 + 13, sy0 - 20 * spout_scale), (sx0 + 22, sy0 - 15 * spout_scale), steps=18)
    for pts in (spout_l, spout_r):
        for i, (sx, sy) in enumerate(pts):
            t = i / 18.0
            rad = (1.5 + math.sin(t * math.pi) * 2.2) * (0.9 + spout_scale * 0.15)
            draw_shaded_disc(layer, sx, sy, rad, rad, ("t2", "t3", "p3"))

    # 2. Ekor flukes paus raksasa mengayun naik-turun vertikal kuat (khas paus!)
    tx0 = 46.0 + shift_x
    ty0 = cy_base + tail_wave * 8.0
    fluke_up = sample_cubic(
        (tx0, ty0),
        (tx0 - 12.0, ty0 - 14.0 + tail_wave * 2.5),
        (tx0 - 22.0, ty0 - 30.0 + tail_wave * 4.2),
        (tx0 - 36.0 + abs(tail_wave) * 4.0, ty0 - 38.0 + tail_wave * 5.2),
        steps=28,
    )
    for i, (tx, ty) in enumerate(fluke_up):
        t = i / 28.0
        rx = 9.5 + math.sin(t * math.pi) * 5.0
        ry = 6.5 * (1 - t * 0.55)
        draw_shaded_disc(layer, tx, ty, rx, ry, ("g2", "p0", "p1", "p2"))
    fluke_dn = sample_cubic(
        (tx0, ty0 + 4.0),
        (tx0 - 12.0, ty0 + 14.0 + tail_wave * 2.2),
        (tx0 - 22.0, ty0 + 25.0 + tail_wave * 3.8),
        (tx0 - 34.0 + abs(tail_wave) * 3.5, ty0 + 34.0 + tail_wave * 4.8),
        steps=24,
    )
    for i, (tx, ty) in enumerate(fluke_dn):
        t = i / 24.0
        rx = 8.8 + math.sin(t * math.pi) * 4.5
        ry = 5.8 * (1 - t * 0.58)
        draw_shaded_disc(layer, tx, ty, rx, ry, ("g1", "g2", "p0", "p1"))

    # 3. Tubuh Paus Sperma Putih raksasa + kepala kotak spermaceti
    x0 = max(14, int(round(36 + shift_x)))
    x1 = min(w - 4, int(round(217 + shift_x)))
    span_x = max(1.0, float(x1 - x0))
    for x in range(x0, x1 + 1):
        t = (x - x0) / span_x
        spine_off = math.sin((t - 0.5) * math.pi) * body_bend * 4.0 + (1.0 - t) * tail_wave * 6.5
        if t < 0.56:
            u = t / 0.56
            top_y = cy_base + spine_off - (u ** 0.75) * 26.0
            bot_y = cy_base + spine_off + 4.0 + (u ** 0.72) * 24.0
            if 0.30 < u < 0.52:
                top_y -= math.sin(((u - 0.30) / 0.22) * math.pi) * 5.0
        else:
            u = (t - 0.56) / 0.44
            top_y = cy_base + spine_off - 26.0 + (u ** 2.6) * 14.0
            bot_y = cy_base + spine_off + 28.0 - (u ** 1.35) * 20.0
        y0 = max(3, int(round(top_y)))
        y1 = min(h - 4, int(round(bot_y)))
        yspan = max(1.0, float(y1 - y0))
        for y in range(y0, y1 + 1):
            v = (y - y0) / yspan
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

    # 4. Sirip dada paus mengayun mantap
    flip = sample_cubic(
        (136 + shift_x, cy_base + 16 + body_bend * 1.8),
        (128 + shift_x + fin_flap * 4.0, cy_base + 26 + fin_flap * 3.5),
        (118 + shift_x + fin_flap * 6.5, cy_base + 34 + fin_flap * 4.5),
        (104 + shift_x + fin_flap * 8.5, cy_base + 40 + fin_flap * 4.0),
        steps=20,
    )
    for i, (fx, fy) in enumerate(flip):
        t = i / 20.0
        draw_shaded_disc(layer, fx, fy, 8.8 * (1 - t * 0.62), 5.6 * (1 - t * 0.58), ("g2", "p0", "p1", "p2"))

    # 5. Rahang bawah paus sperma membuka lebar saat menerkam/meronta + gigi kerucut + mata tua
    head_y = cy_base + body_bend * 3.2
    jaw_drop = jaw_open * 9.5
    mx0 = int(round(x1 - 51))
    mx1 = int(round(x1 - 5))
    for x in range(mx0, mx1 + 1):
        u = (x - mx0) / max(1.0, float(mx1 - mx0))
        jy_top = int(round(head_y + 15.0 - u * 8.0))
        jy_bot = int(round(head_y + 17.5 - u * 8.0 + u * jaw_drop))
        for y in range(jy_top, jy_bot + 1):
            put(layer, x, y, "k" if y == jy_top or y == jy_bot else ("r0" if y < jy_top + 3 else "r1"))
        if x % 6 == 0:
            put(layer, x, jy_bot - 1, "p3")
            put(layer, x, jy_bot - 2, "p2")
    draw_shaded_disc(layer, x1 - 49.0, head_y + 6.0, 3.2, 2.8, ("k", "k"))
    put(layer, int(round(x1 - 50)), int(round(head_y + 5)), "t3")
    put(layer, int(round(x1 - 51)), int(round(head_y + 5)), "p3")

    # 6. Luka bekas pertempuran + 2 Harpoon tertancap dengan tali tambang berkibar hidup!
    for sx_off, sy_off, length in ((174, -18, 16), (186, -12, 14), (144, -12, 18), (116, -8, 15)):
        for st in range(length):
            put(layer, int(round(sx_off + shift_x + st)), int(round(cy_base + sy_off + (st // 2))), "r2" if st % 3 == 0 else "g3")
    rope_flutter = math.sin(phase * (math.pi * 0.5)) * 4.5
    for hx0, hy0, hdx, hdy in ((124 + shift_x, cy_base - 22, -14, -22), (148 + shift_x, cy_base - 24, -8, -24)):
        pts = sample_cubic((hx0, hy0), (hx0 + hdx * 0.4, hy0 + hdy * 0.4), (hx0 + hdx * 0.75, hy0 + hdy * 0.75), (hx0 + hdx, hy0 + hdy), steps=16)
        for ix, iy in pts:
            put(layer, int(round(ix)), int(round(iy)), "c1")
            put(layer, int(round(ix + 1)), int(round(iy)), "y1")
        rope = sample_cubic(
            (hx0 + hdx, hy0 + hdy),
            (hx0 + hdx - 10, hy0 + hdy + 7 + rope_flutter),
            (hx0 + hdx - 7, hy0 + hdy + 16 - rope_flutter),
            (hx0 + hdx - 17, hy0 + hdy + 20 + rope_flutter * 1.3),
            steps=14,
        )
        for rx, ry in rope:
            put(layer, int(round(rx)), int(round(ry)), "c3")

    composite(c, outline_canvas(layer, "k"))
    if clip == "struggle":
        sp = [
            [(10, 14, "p3"), (26, 92, "t3"), (210, 14, "p3"), (218, 84, "t3"), (120, 8, "p2")],
            [(18, 90, "p3"), (48, 12, "t3"), (214, 88, "p3"), (196, 12, "p2"), (140, 94, "t3")],
            [(8, 42, "t3"), (40, 94, "p3"), (219, 44, "p3"), (182, 10, "t3"), (92, 14, "p3")],
            [(24, 18, "p3"), (14, 82, "t3"), (208, 22, "p2"), (216, 72, "p3"), (130, 12, "t3")],
        ][phase]
        draw_spray(c, sp)
    return canvas_to_image(c)


# ============================================================================
# 7. JÖRMUNGANDR — ULAR DUNIA NORDIK KOLOSAL (288x112, SAGA, 12 frames)
# ============================================================================

def draw_jormungandr_frame(frame_idx: int) -> Image.Image:
    """Jörmungandr (288x112, kategori SAGA di atas Mitos):
    Ular Dunia Nordik kolosal bergelombang S-coil panjang, sisik naga zamrud-teal berlapis pelat baja,
    perut gading bersegmen, selaput sirip punggung berduri menyambung utuh, simbol rune Nordik cyan
    menyala di sepanjang tubuh, mahkota tanduk raksasa, mata emas tajam & rahang bertaring pekat!
    """
    w, h = 288, 112
    c = new_canvas(w, h)
    layer = new_canvas(w, h)
    clip, phase, tail_wave, body_bend, lunge_x, jaw_open, fin_flap = anim_params(frame_idx)

    shift_x = lunge_x * 5.0
    cy_base = 59.0
    phase_ang = phase * (math.pi * 0.5)
    wave_amp = 15.0 if clip == "swim" else (17.5 if clip == "bite" else 22.0)
    rune_bright = phase in (0, 2) or clip != "swim"

    # 1. Tulang punggung S-wave sinusoidal 110 segmen dari ekor (x=18) ke pangkal kepala (x=218)
    n_seg = 110
    spine: list[tuple[float, float, float]] = []
    for i in range(n_seg + 1):
        t = i / float(n_seg)
        sx = 18.0 + t * 200.0 + shift_x * (0.25 + 0.75 * t)
        env = 0.52 + 0.48 * math.sin(t * math.pi)
        sy = (
            cy_base
            + math.sin(t * math.pi * 2.35 - phase_ang) * wave_amp * env
            + body_bend * (t - 0.45) * 8.5
        )
        if t < 0.14:
            rad = 2.6 + (t / 0.14) * 5.8
        elif t < 0.76:
            rad = 8.4 + math.sin(((t - 0.14) / 0.62) * math.pi) * 7.2 + t * 2.8
        else:
            rad = 13.0 + ((t - 0.76) / 0.24) * 2.6
        spine.append((sx, sy, rad))

    # 2. Sirip ekor ular laut bercabang lebar bergerigi (barbed sea-serpent fluke) di kiri
    tx, ty, _ = spine[0]
    for sign in (-1.0, 1.0):
        tip_pts = sample_cubic(
            (tx + 6, ty),
            (tx - 3, ty + sign * (8.0 + fin_flap * 2.5)),
            (tx - 10, ty + sign * (15.0 + tail_wave * 4.5)),
            (tx - 15, ty + sign * (18.5 + tail_wave * 5.5)),
            steps=18,
        )
        for j, (fx, fy) in enumerate(tip_pts):
            u = j / 18.0
            r_fin = max(1.3, 4.8 * (1.0 - u * 0.76))
            draw_shaded_disc(layer, fx, fy, r_fin, r_fin * 0.85, ("t0", "t1", "t2", "t3"))

    # 3. Sirip punggung bergerigi menyambung utuh (continuous scalloped Norse dragon dorsal crest!)
    for i in range(4, n_seg - 1):
        sx, sy, rad = spine[i]
        nx_p, ny_p, _ = spine[min(n_seg, i + 1)]
        dx_s = nx_p - sx
        dy_s = ny_p - sy
        slen = max(0.01, math.hypot(dx_s, dy_s))
        upx = dy_s / slen
        upy = -dx_s / slen
        if upy > 0:
            upx, upy = -upx, -upy
        t = i / float(n_seg)
        # Pola bergerigi bergelombang halus (puncak duri tiap 7 segmen, selaput melengkung di antaranya)
        tooth = (i % 7) / 7.0
        scallop = 0.45 + 0.55 * (1.0 - abs(tooth - 0.28) * 1.45)
        scallop = max(0.38, min(1.0, scallop))
        crest_h = (5.5 + 8.5 * math.sin(t * math.pi)) * scallop
        steps_c = max(3, int(round(crest_h * 1.5)))
        for st in range(1, steps_c + 1):
            u_c = st / float(steps_c)
            px_c = sx + upx * (rad * 0.72 + u_c * crest_h) - (dx_s / slen) * (u_c * crest_h * 0.32)
            py_c = sy + upy * (rad * 0.72 + u_c * crest_h) - (dy_s / slen) * (u_c * crest_h * 0.32)
            if (i % 7) == 2 and u_c > 0.72:
                col_c = "c3" if u_c > 0.88 else "c2"  # ujung duri tulang gading tajam!
            elif u_c > 0.75:
                col_c = "t3"
            elif u_c > 0.42:
                col_c = "t2"
            else:
                col_c = "t1"
            put(layer, int(round(px_c)), int(round(py_c)), col_c)
            put(layer, int(round(px_c + 1)), int(round(py_c)), col_c)

    # 4. Badan ular kolosal berlapis pelat sisik zamrud-baja + perut gading + rune Nordik cyan!
    for i, (sx, sy, rad) in enumerate(spine):
        t = i / float(n_seg)
        # Pelat baja punggung gelap di sisi atas + tubuh zamrud berlapis
        draw_shaded_disc(layer, sx, sy, rad * 1.08, rad, ("m0", "m1", "m2", "m3"))
        # Garis pelat sisik miring (armored scale plates) tiap 5 segmen
        if i % 5 == 0 and t > 0.08:
            for k in range(-int(rad * 0.7), int(rad * 0.35)):
                put(layer, int(round(sx - k * 0.45)), int(round(sy + k)), "m0")
                put(layer, int(round(sx - k * 0.45 + 1)), int(round(sy + k)), "m3")
        # Pelat perut gading-emas bersegmen di sisi bawah
        belly_y = sy + rad * 0.54
        draw_shaded_disc(layer, sx, belly_y, rad * 0.80, rad * 0.46, ("c0", "c1", "c2", "c3"))
        if i % 3 == 0:
            for by in range(int(round(sy + rad * 0.22)), int(round(sy + rad * 0.92))):
                put(layer, int(round(sx)), by, "c0")

    # 4B. Simbol Rune Nordik cyan-bifrost menyala di atas sisik (pass terpisah agar tidak tertimpa!)
    for i, (sx, sy, rad) in enumerate(spine):
        t = i / float(n_seg)
        if i % 10 == 5 and 0.12 < t < 0.92:
            rune_hi = "p3" if (rune_bright and (i // 10 + phase) % 2 == 0) else "t3"
            rune_mid = "t2"
            rx = int(round(sx))
            ry = int(round(sy - rad * 0.14))
            for ox, oy in (
                (0, -4), (-1, -3), (1, -3), (-2, -2), (2, -2),
                (-2, -1), (2, -1), (-1, 0), (1, 0), (0, 1), (-1, 2), (1, 2)
            ):
                put(layer, rx + ox, ry + oy, rune_mid)
            for ox, oy in ((0, -3), (-1, -2), (1, -2), (0, -1), (0, 0), (0, 1)):
                put(layer, rx + ox, ry + oy, rune_hi)

    # 5. Sirip kerah naga-laut di belakang kepala (mengembang dramatis saat menerkam!)
    hx, hy, _ = spine[-1]
    hx += 11.0
    hy -= 2.0
    frill_spread = 1.0 + jaw_open * 0.32
    for ang_deg in (-150, -132, -112, 134, 154):
        ang = math.radians(ang_deg)
        flen = (20.0 if ang_deg < 0 else 14.0) * frill_spread
        pts_f = sample_cubic(
            (hx - 11, hy + (4 if ang_deg > 0 else -5)),
            (hx - 11 + math.cos(ang) * flen * 0.45, hy + math.sin(ang) * flen * 0.45),
            (hx - 11 + math.cos(ang) * flen * 0.80, hy + math.sin(ang) * flen * 0.80),
            (hx - 11 + math.cos(ang) * flen, hy + math.sin(ang) * flen),
            steps=16,
        )
        for j, (fx, fy) in enumerate(pts_f):
            u = j / 16.0
            draw_shaded_disc(layer, fx, fy, 3.6 * (1 - u * 0.58), 2.8 * (1 - u * 0.58), ("t0", "t1", "t2", "t3"))

    # 6. Kepala Naga-Ular Nordik Jörmungandr (kokoh, bertanduk besar, rahang pekat solid tanpa celah!)
    # Rahang bawah & rongga mulut PEKAT SOLID digambar dulu, baru moncong atas menimpanya!
    jaw_drop = 3.0 + jaw_open * 13.5
    mx0 = int(round(hx + 4))
    mx1 = int(round(hx + 36))
    for mx in range(mx0, mx1 + 1):
        u = (mx - mx0) / max(1.0, float(mx1 - mx0))
        top_m = int(round(hy + 1.5 - u * 1.5))
        bot_m = int(round(hy + 8.5 + u * jaw_drop))
        for my in range(top_m, bot_m + 1):
            frac = (my - top_m) / max(1.0, float(bot_m - top_m))
            if jaw_open > 0.40 and u < 0.45 and 0.30 < frac < 0.72:
                mcol = "t3" if rune_bright else "t2"  # cahaya energi bisa/rune di tenggorokan!
            elif frac < 0.48:
                mcol = "r0"
            else:
                mcol = "r1"
            put(layer, mx, my, mcol)
    # Tulang rahang bawah pekat mengikuti lengkungan
    jaw_pts = sample_cubic(
        (hx + 3, hy + 8.5),
        (hx + 14, hy + 10.0 + jaw_drop * 0.45),
        (hx + 25, hy + 9.5 + jaw_drop * 0.82),
        (hx + 37, hy + 6.5 + jaw_drop),
        steps=28,
    )
    for j, (jx, jy) in enumerate(jaw_pts):
        u = j / 28.0
        draw_shaded_disc(layer, jx, jy + 2.2, 5.0 * (1 - u * 0.42), 3.8 * (1 - u * 0.42), ("m0", "m1", "c2", "c3"))

    # Tengkorak & moncong atas naga-ular berlapis baja
    draw_shaded_disc(layer, hx + 4.0, hy - 3.0, 19.0, 14.2, ("m0", "m1", "m2", "m3"))
    draw_shaded_disc(layer, hx + 20.5, hy - 4.0, 15.5, 9.2, ("m0", "m1", "m2", "m3"))
    draw_shaded_disc(layer, hx + 32.0, hy - 3.0, 8.0, 6.0, ("m1", "m2", "m3"))
    # Mahkota rune cyan-emas di dahi
    for dx_r, dy_r in ((7, -12), (11, -11), (15, -10), (11, -13), (11, -9)):
        put(layer, int(round(hx + dx_r)), int(round(hy + dy_r)), "p3" if rune_bright else "t3")

    # Tanduk Nordik raksasa melengkung megah ke belakang-atas
    horn_upper = sample_cubic(
        (hx + 3, hy - 12),
        (hx - 6, hy - 25),
        (hx - 20, hy - 31),
        (hx - 32, hy - 23),
        steps=26,
    )
    for j, (ux, uy) in enumerate(horn_upper):
        u = j / 26.0
        draw_shaded_disc(layer, ux, uy, 4.8 * (1 - u * 0.72), 3.8 * (1 - u * 0.72), ("g0", "c0", "c2", "c3"))
    horn_mid = sample_cubic(
        (hx - 2, hy - 8),
        (hx - 13, hy - 14),
        (hx - 23, hy - 15),
        (hx - 30, hy - 9),
        steps=18,
    )
    for j, (ux, uy) in enumerate(horn_mid):
        u = j / 18.0
        draw_shaded_disc(layer, ux, uy, 3.2 * (1 - u * 0.72), 2.6 * (1 - u * 0.72), ("g0", "c1", "c2", "c3"))

    # Taring ular raksasa atas & bawah putih tajam + tetes bisa cyan di ujung taring utama!
    for fx_off, flen in ((32, 7), (26, 5), (20, 4), (14, 3)):
        fx = int(round(hx + fx_off))
        fy0 = int(round(hy + 2))
        for k in range(flen):
            put(layer, fx, fy0 + k, "p3" if k < flen - 1 else "t3")
            if flen >= 5 and k < flen - 2:
                put(layer, fx - 1, fy0 + k, "p2")
    for fx_off, flen in ((30, 5), (24, 4), (18, 3)):
        u_f = (fx_off - 4.0) / 32.0
        fx = int(round(hx + fx_off))
        fy_bot = int(round(hy + 8.0 + u_f * jaw_drop))
        for k in range(flen):
            put(layer, fx, fy_bot - k, "p3")

    # Alis tulang tajam + Mata Naga Emas Menyala (SAGA) + Lubang Hidung
    draw_shaded_disc(layer, hx + 15.5, hy - 7.0, 5.8, 2.4, ("m0", "m2", "c2"))
    draw_shaded_disc(layer, hx + 15.5, hy - 4.2, 4.0, 3.0, ("o0", "y1", "y2"))
    put(layer, int(round(hx + 16)), int(round(hy - 4)), "k")
    put(layer, int(round(hx + 16)), int(round(hy - 5)), "r1")
    put(layer, int(round(hx + 14)), int(round(hy - 5)), "p3")
    put(layer, int(round(hx + 32)), int(round(hy - 5)), "k")

    # Lidah bercabang merah menjulur saat menerkam / meronta
    if jaw_open > 0.35 or phase in (1, 2):
        tongue_len = 8 + int(jaw_open * 9)
        tx0 = int(round(hx + 36))
        ty0 = int(round(hy + 4 + jaw_drop * 0.45))
        for k in range(tongue_len):
            tw = int(round(math.sin(k * 0.7 + phase_ang) * 1.4))
            put(layer, tx0 + k, ty0 + tw, "r1" if k % 2 == 0 else "r2")
        put(layer, tx0 + tongue_len, ty0 - 2, "r2")
        put(layer, tx0 + tongue_len, ty0 + 2, "r2")

    composite(c, outline_canvas(layer, "k"))

    if clip == "swim":
        aura = [
            [(46, 30, "t3"), (118, 22, "p3"), (190, 26, "t3"), (258, 34, "y2")],
            [(62, 84, "t3"), (136, 18, "y2"), (204, 86, "t3"), (266, 48, "p3")],
            [(38, 78, "p3"), (108, 88, "t3"), (178, 20, "t3"), (252, 28, "y2")],
            [(76, 24, "t3"), (152, 86, "p3"), (220, 24, "y2"), (268, 62, "t3")],
        ][phase]
        draw_spray(c, aura)
    elif clip == "bite":
        venom = [
            [(264, 50, "t3"), (270, 56, "p3"), (274, 48, "t2"), (266, 66, "t3")],
            [(268, 46, "p3"), (276, 54, "t3"), (280, 62, "p3"), (270, 72, "y2"), (262, 42, "t3")],
            [(266, 54, "t3"), (274, 60, "p3"), (278, 52, "t3"), (264, 68, "t2")],
            [(262, 52, "p3"), (272, 64, "t3"), (268, 44, "y2")],
        ][phase]
        draw_spray(c, venom)
    else:
        sp = [
            [(18, 22, "t3"), (54, 96, "p3"), (144, 14, "y2"), (238, 16, "t3"), (276, 58, "p3"), (268, 84, "t3")],
            [(26, 94, "p3"), (88, 14, "t3"), (174, 98, "t3"), (254, 18, "p3"), (280, 48, "y2"), (262, 90, "t3")],
            [(14, 48, "t3"), (66, 98, "p3"), (132, 12, "p3"), (212, 96, "y2"), (278, 66, "t3"), (258, 24, "p3")],
            [(34, 18, "p3"), (44, 92, "t3"), (160, 14, "t3"), (246, 94, "p3"), (274, 42, "t3"), (266, 76, "y2")],
        ][phase]
        draw_spray(c, sp)
    return canvas_to_image(c)


# ============================================================================
# Exporter 12-Frame Atlas JSON + Sheet PNG (4x3)
# ============================================================================

def export_animated_fish(
    fish_id: str,
    fw: int,
    fh: int,
    draw_fn,
    swim_fps: float,
    bite_fps: float,
    struggle_fps: float,
) -> Path:
    cols, rows = 4, 3
    sheet = Image.new("RGBA", (fw * cols, fh * rows), (0, 0, 0, 0))
    for i in range(12):
        fr = draw_fn(i)
        col = i % cols
        row = i // cols
        sheet.alpha_composite(fr, (col * fw, row * fh))

    out_dir = FISH_ASSETS_DIR / fish_id
    out_dir.mkdir(parents=True, exist_ok=True)
    sheet_path = out_dir / "sheet.png"
    sheet.save(sheet_path, optimize=True)

    def make_clip(start: int, fps: float) -> dict:
        dur = max(60, int(round(1000.0 / fps)))
        return {
            "frames": [start, start + 1, start + 2, start + 3],
            "durationsMs": [dur, dur, dur, dur],
            "fps": fps,
            "loop": True,
        }

    atlas = {
        "schemaVersion": 1,
        "id": fish_id,
        "image": "sheet.png",
        "frameWidth": fw,
        "frameHeight": fh,
        "columns": cols,
        "anchor": {"x": fw // 2, "y": fh // 2},
        "animations": {
            "swim": make_clip(0, swim_fps),
            "bite": make_clip(4, bite_fps),
            "struggle": make_clip(8, struggle_fps),
        },
        "wearables": [],
    }
    (out_dir / f"{fish_id}.json").write_text(json.dumps(atlas, indent=2) + "\n", encoding="utf-8")
    return sheet_path


def main() -> None:
    specs = [
        (
            "fish_minnow", 32, 24,
            lambda i: draw_small_fish_frame(i, "g2", "g3", "p2", "p3", "t2", "t3", 7.2, 3.6, eye_col="t3"),
            8.0, 11.0, 14.0,
        ),
        (
            "fish_sardine", 32, 24,
            lambda i: draw_small_fish_frame(i, "m0", "m1", "m2", "p2", "g3", "p2", 8.6, 4.0, stripes=(2, 5, 8), eye_col="p3"),
            7.5, 10.5, 13.5,
        ),
        (
            "fish_catfish", 32, 24,
            lambda i: draw_small_fish_frame(i, "c0", "c1", "c2", "c3", "g1", "g2", 8.8, 4.6, whiskers=True, eye_col="y1"),
            6.5, 9.5, 12.5,
        ),
        (
            "fish_carp", 32, 24,
            lambda i: draw_small_fish_frame(i, "o0", "o1", "y0", "c3", "y0", "y1", 8.8, 5.4, stripes=(3, 7), fan_tail=True, eye_col="y2"),
            6.5, 9.5, 12.5,
        ),
        (
            "fish_goldfish", 32, 24,
            lambda i: draw_small_fish_frame(i, "o1", "y1", "y2", "p3", "o1", "y2", 7.8, 5.2, fan_tail=True, eye_col="p3"),
            7.0, 10.0, 13.0,
        ),
        ("fish_tuna", 64, 32, draw_tuna_frame, 8.0, 10.5, 13.5),
        ("fish_shark", 96, 48, draw_shark_frame, 6.5, 9.5, 12.5),
        ("fish_mosasaurus", 176, 64, draw_mosasaurus_frame, 6.5, 9.5, 12.0),
        ("fish_megalodon", 192, 96, draw_megalodon_frame, 6.0, 9.0, 12.0),
        ("fish_moby_dick", 224, 104, draw_moby_dick_frame, 5.5, 8.5, 11.0),
        ("fish_jormungandr", 288, 112, draw_jormungandr_frame, 5.5, 9.0, 12.0),
    ]
    for fid, fw, fh, fn, sfps, bfps, stfps in specs:
        p = export_animated_fish(fid, fw, fh, fn, sfps, bfps, stfps)
        print(f"OK {fid:16s} -> {p.relative_to(ROOT)} ({fw * 4}x{fh * 3}, 12 frames)")


if __name__ == "__main__":
    main()
