#!/usr/bin/env python3
"""
Generator 100% deterministik DARI NOL (rangka demi rangka / articulated skeletal rig)
untuk sprite pixel-art 24-frame (6 state animasi) & ikon `wild_dragon` (Wild Wyrm).

TIDAK membaca atau memotong file gambar/foto eksternal apa pun — seluruh anatomi
naga (sayap belakang, kaki belakang berotot, ekor melengkung berujung daun, tubuh
berotot & perut beruas emas, leher S kekar, kepala naga bertanduk gading melengkung,
kaki depan kokoh, sayap depan bermembran kulit perunggu bergerigi halus, serta
semburan api bergelora) digambar murni piksel-per-piksel dari kerangka tulang &
shader sisik 225° kiri-atas.

Output:
  - app/src/main/assets/characters/wild_dragon/body_sheet.png  (1536x216, 8x3 grid @ 192x72)
  - app/src/main/assets/characters/wild_dragon/wild_dragon.json
  - app/src/main/assets/characters/wild_dragon/icon.png        (48x48 portrait)
  - art/out/wild_dragon_showcase.png                           (2x preview semua 24 frame)
  - art/out/wild_dragon_closeup.png                            (4x closeup inspeksi piksel)
"""

from __future__ import annotations

import json
import math
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Optional, Tuple

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
OUT_CHAR_DIR = ROOT / "app" / "src" / "main" / "assets" / "characters" / "wild_dragon"
OUT_ART_DIR = ROOT / "art" / "out"

FRAME_W = 192
FRAME_H = 72
COLS = 8
ROWS = 5
ANCHOR_X = 68
ANCHOR_Y = 66

Pt = Tuple[float, float]
Rgba = Tuple[int, int, int, int]
Canvas = List[List[Optional[str]]]

# Palet terkurasi Wild Wyrm (27 warna, hue-shifted, kontras tajam & kaya)
PALETTE: Dict[str, Rgba] = {
    "k": (15, 21, 24, 255),
    # Sisik zamrud depan (5 tingkat: cool deep forest -> warm sunlit jade)
    "g0": (22, 54, 42, 255),
    "g1": (32, 82, 55, 255),
    "g2": (50, 122, 74, 255),
    "g3": (82, 162, 92, 255),
    "g4": (132, 206, 116, 255),
    # Sisik sisi jauh / kaki & sayap belakang (lebih gelap & sejuk untuk kedalaman 2.5D)
    "f0": (18, 42, 36, 255),
    "f1": (27, 64, 50, 255),
    "f2": (40, 92, 66, 255),
    # Perut beruas emas/oker hangat (4 tingkat)
    "b0": (86, 58, 32, 255),
    "b1": (142, 102, 54, 255),
    "b2": (198, 156, 88, 255),
    "b3": (236, 206, 138, 255),
    # Membran sayap kulit perunggu hangat (4 tingkat halus, tanpa bintik)
    "w0": (68, 42, 26, 255),
    "w1": (112, 72, 44, 255),
    "w2": (162, 110, 68, 255),
    "w3": (206, 152, 98, 255),
    # Membran sayap belakang (lebih redup)
    "wf0": (48, 30, 22, 255),
    "wf1": (82, 52, 34, 255),
    "wf2": (118, 78, 50, 255),
    # Tanduk, duri punggung, taring, cakar gading (3 tingkat)
    "h0": (118, 108, 86, 255),
    "h1": (186, 174, 144, 255),
    "h2": (240, 232, 204, 255),
    # Mata amber menyala & rongga mulut
    "ey": (254, 218, 64, 255),
    "ew": (255, 250, 212, 255),
    "mo": (146, 36, 38, 255),
    # Semburan api murni (5 tingkat incandescent)
    "fr0": (154, 34, 20, 255),
    "fr1": (224, 72, 24, 255),
    "fr2": (248, 138, 30, 255),
    "fr3": (255, 208, 56, 255),
    "fr4": (255, 248, 204, 255),
    # Salju & kristal es musim dingin (4 tingkat, selaras art/palette.json; total 31 warna <= 32)
    "sn0": (120, 152, 196, 255),
    "sn1": (154, 219, 248, 255),
    "sn2": (200, 239, 255, 255),
    "sn3": (247, 248, 252, 255),
}


# ---------------------------------------------------------------------------
# Primitif Raster Pixel-Art (Tanpa Anti-Aliasing)
# ---------------------------------------------------------------------------


def new_canvas(w: int = FRAME_W, h: int = FRAME_H) -> Canvas:
    return [[None for _ in range(w)] for _ in range(h)]


def put(c: Canvas, x: int, y: int, key: Optional[str]) -> None:
    if key is None:
        return
    h = len(c)
    w = len(c[0])
    if 1 <= x < w - 1 and 1 <= y < h - 1:
        c[y][x] = key


def get(c: Canvas, x: int, y: int) -> Optional[str]:
    if 0 <= y < len(c) and 0 <= x < len(c[0]):
        return c[y][x]
    return None


def composite(dst: Canvas, src: Canvas) -> None:
    for y in range(len(dst)):
        drow = dst[y]
        srow = src[y]
        for x in range(len(drow)):
            if srow[x] is not None:
                drow[x] = srow[x]


def outline_layer(layer: Canvas, col: str = "k") -> Canvas:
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


def quad_bezier(p0: Pt, p1: Pt, p2: Pt, t: float) -> Pt:
    u = 1.0 - t
    return (
        u * u * p0[0] + 2 * u * t * p1[0] + t * t * p2[0],
        u * u * p0[1] + 2 * u * t * p1[1] + t * t * p2[1],
    )


def sample_polyline(pts: List[Pt], steps_per_seg: int = 14) -> List[Pt]:
    """Interpolasi Catmull-Rom mulus untuk tulang belakang, ekor, leher, dan tanduk."""
    if len(pts) < 2:
        return pts[:]
    ext = [pts[0]] + pts + [pts[-1]]
    out: List[Pt] = []
    for i in range(len(pts) - 1):
        p0, p1, p2, p3 = ext[i], ext[i + 1], ext[i + 2], ext[i + 3]
        for s in range(steps_per_seg):
            t = s / float(steps_per_seg)
            t2 = t * t
            t3 = t2 * t
            x = 0.5 * (
                (2 * p1[0])
                + (-p0[0] + p2[0]) * t
                + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2
                + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3
            )
            y = 0.5 * (
                (2 * p1[1])
                + (-p0[1] + p2[1]) * t
                + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2
                + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3
            )
            out.append((x, y))
    out.append(pts[-1])
    return out


def fill_disc(c: Canvas, cx: float, cy: float, r: float, key: str) -> None:
    if r <= 0.0:
        return
    r2 = r * r
    x0 = int(math.floor(cx - r))
    x1 = int(math.ceil(cx + r))
    y0 = int(math.floor(cy - r))
    y1 = int(math.ceil(cy + r))
    for y in range(y0, y1 + 1):
        dy = y + 0.5 - cy
        for x in range(x0, x1 + 1):
            dx = x + 0.5 - cx
            if dx * dx + dy * dy <= r2:
                put(c, x, y, key)


def fill_ellipse(c: Canvas, cx: float, cy: float, rx: float, ry: float, key: str, rot: float = 0.0) -> None:
    if rx <= 0.0 or ry <= 0.0:
        return
    rad = max(rx, ry) + 1.0
    ca, sa = math.cos(-rot), math.sin(-rot)
    x0 = int(math.floor(cx - rad))
    x1 = int(math.ceil(cx + rad))
    y0 = int(math.floor(cy - rad))
    y1 = int(math.ceil(cy + rad))
    for y in range(y0, y1 + 1):
        dy = y + 0.5 - cy
        for x in range(x0, x1 + 1):
            dx = x + 0.5 - cx
            lx = dx * ca - dy * sa
            ly = dx * sa + dy * ca
            if (lx / rx) ** 2 + (ly / ry) ** 2 <= 1.0:
                put(c, x, y, key)


def fill_polygon(c: Canvas, pts: List[Pt], key: str) -> None:
    if len(pts) < 3:
        return
    h = len(c)
    min_y = max(1, int(math.floor(min(p[1] for p in pts))))
    max_y = min(h - 2, int(math.ceil(max(p[1] for p in pts))))
    n = len(pts)
    for y in range(min_y, max_y + 1):
        py = y + 0.5
        xs: List[float] = []
        for i in range(n):
            x1, y1 = pts[i]
            x2, y2 = pts[(i + 1) % n]
            if y1 == y2:
                continue
            if min(y1, y2) <= py < max(y1, y2):
                t = (py - y1) / (y2 - y1)
                xs.append(x1 + t * (x2 - x1))
        xs.sort()
        for i in range(0, len(xs) - 1, 2):
            sx = int(math.floor(xs[i]))
            ex = int(math.ceil(xs[i + 1]))
            for x in range(sx, ex + 1):
                put(c, x, y, key)


def draw_thick_line(c: Canvas, p0: Pt, p1: Pt, r0: float, r1: float, key: str) -> None:
    dist = math.hypot(p1[0] - p0[0], p1[1] - p0[1])
    steps = max(2, int(math.ceil(dist * 2.2)))
    for i in range(steps + 1):
        t = i / float(steps)
        x = p0[0] + (p1[0] - p0[0]) * t
        y = p0[1] + (p1[1] - p0[1]) * t
        r = r0 + (r1 - r0) * t
        if r <= 0.72:
            put(c, int(round(x)), int(round(y)), key)
        else:
            fill_disc(c, x, y, r, key)


def draw_shaded_tube(
    c: Canvas,
    spine: List[Pt],
    radii: List[float],
    ramp: Tuple[str, str, str, str, str],
    scale_pattern: bool = True,
    belly_ramp: Optional[Tuple[str, str, str, str]] = None,
    belly_start_t: float = 0.0,
    belly_end_t: float = 1.0,
    belly_ratio: float = 0.42,
    fire_glow: float = 0.0,
) -> None:
    """Gambar segmen tubuh/ekor/leher/tungkai berotot dengan shading 225° kiri-atas & tekstur sisik."""
    n = len(spine)
    if n < 2:
        return
    xs = [p[0] for p in spine]
    ys = [p[1] for p in spine]
    max_r = max(radii) + 1.5
    min_x = max(1, int(math.floor(min(xs) - max_r)))
    max_x = min(len(c[0]) - 2, int(math.ceil(max(xs) + max_r)))
    min_y = max(1, int(math.floor(min(ys) - max_r)))
    max_y = min(len(c) - 2, int(math.ceil(max(ys) + max_r)))

    cum_len = [0.0]
    for i in range(1, n):
        cum_len.append(cum_len[-1] + math.hypot(spine[i][0] - spine[i - 1][0], spine[i][1] - spine[i - 1][1]))
    total_len = max(1e-5, cum_len[-1])

    for y in range(min_y, max_y + 1):
        py = y + 0.5
        for x in range(min_x, max_x + 1):
            px = x + 0.5
            best_norm_d = 999.0
            best_t = 0.0
            best_side = 0.0
            best_s_len = 0.0
            best_dx = 0.0
            best_dy = 0.0
            best_r = 1.0

            for i in range(n - 1):
                ax, ay = spine[i]
                bx, by = spine[i + 1]
                vx, vy = bx - ax, by - ay
                seg_l2 = vx * vx + vy * vy
                u = 0.0 if seg_l2 < 1e-6 else max(0.0, min(1.0, ((px - ax) * vx + (py - ay) * vy) / seg_l2))
                cx = ax + vx * u
                cy = ay + vy * u
                r = radii[i] + (radii[i + 1] - radii[i]) * u
                if r <= 0.2:
                    continue
                dx = px - cx
                dy = py - cy
                nd = math.hypot(dx, dy) / r
                if nd < best_norm_d:
                    best_norm_d = nd
                    best_dx = dx
                    best_dy = dy
                    best_r = r
                    best_s_len = cum_len[i] + (cum_len[i + 1] - cum_len[i]) * u
                    best_t = best_s_len / total_len
                    seg_l = math.sqrt(seg_l2) if seg_l2 > 1e-6 else 1.0
                    tx, ty = vx / seg_l, vy / seg_l
                    nx, ny = -ty, tx
                    if ny < 0.0:
                        nx, ny = -nx, -ny
                    best_side = (dx * nx + dy * ny) / r

            if best_norm_d <= 1.0:
                if (
                    belly_ramp is not None
                    and belly_start_t <= best_t <= belly_end_t
                    and best_side > (1.0 - belly_ratio * 2.0)
                ):
                    b0, b1, b2, b3 = belly_ramp
                    rib_phase = (best_s_len % 3.6) / 3.6
                    if rib_phase < 0.22:
                        col = b0
                    elif best_side > 0.74:
                        col = b1
                    elif rib_phase < 0.56:
                        col = b3 if best_dx > -0.15 * best_r else b2
                    else:
                        col = b2
                    if fire_glow > 0.0 and best_t > 0.58 and best_side > 0.12:
                        col = "fr3" if rib_phase < 0.52 else "fr2"
                    put(c, x, y, col)
                else:
                    nx_v = best_dx / best_r
                    ny_v = best_dy / best_r
                    light = -(nx_v * 0.42 + ny_v * 0.90)
                    if scale_pattern:
                        sx_p = int(best_s_len // 3.0)
                        sy_p = int((best_side + 1.0) * 2.4)
                        light += ((sx_p + sy_p) & 1) * 0.14 - 0.07
                    if best_side < -0.58:
                        light += 0.20
                    if light > 0.56:
                        col = ramp[4]
                    elif light > 0.18:
                        col = ramp[3]
                    elif light > -0.24:
                        col = ramp[2]
                    elif light > -0.58:
                        col = ramp[1]
                    else:
                        col = ramp[0]
                    if fire_glow > 0.0 and best_t > 0.72 and best_dx > 0.22 * best_r:
                        col = "fr2" if fire_glow > 0.6 else "b2"
                    put(c, x, y, col)


def dist_point_to_seg(px: float, py: float, ax: float, ay: float, bx: float, by: float) -> float:
    vx, vy = bx - ax, by - ay
    l2 = vx * vx + vy * vy
    if l2 < 1e-6:
        return math.hypot(px - ax, py - ay)
    u = max(0.0, min(1.0, ((px - ax) * vx + (py - ay) * vy) / l2))
    return math.hypot(px - (ax + vx * u), py - (ay + vy * u))


# ---------------------------------------------------------------------------
# Penggambar Anatomi Wild Wyrm (Rangka Demi Rangka)
# ---------------------------------------------------------------------------


def draw_wing(
    target: Canvas,
    shoulder: Pt,
    elbow: Pt,
    wrist: Pt,
    finger_tips: List[Pt],
    trailing_attach: Pt,
    is_far: bool,
    scallop: float = 0.24,
    show_thumb_claw: bool = True,
) -> None:
    """
    Sayap kulit kelelawar Wild Wyrm yang mulus & gagah:
    - Gradasi kulit perunggu terarah (gelap di pangkal tulang atas/lipatan, hangat keemasan di tengah membran)
      — BERSIH tanpa bintik/polka-dot!
    - Lengan sayap zamrud berotot melengkung mulus ke puncak pergelangan + cakar ibu jari gading
    - Jari-jari tulang sayap (phalanges) rapi melengkung sampai ujung sayap
    """
    layer = new_canvas(len(target[0]), len(target))
    w_cols = ("wf0", "wf1", "wf2", "wf2") if is_far else ("w0", "w1", "w2", "w3")
    arm_ramp = ("f0", "f1", "f1", "f2", "f2") if is_far else ("g0", "g1", "g2", "g3", "g4")
    rib_col = "f0" if is_far else "w0"

    all_tips = finger_tips + [trailing_attach]
    for i in range(len(all_tips) - 1):
        t_a = all_tips[i]
        t_b = all_tips[i + 1]
        mid_x = (t_a[0] + t_b[0]) * 0.5
        mid_y = (t_a[1] + t_b[1]) * 0.5
        ctrl_x = mid_x + (wrist[0] - mid_x) * scallop
        ctrl_y = mid_y + (wrist[1] - mid_y) * scallop

        poly: List[Pt] = [wrist]
        if i == len(all_tips) - 2:
            poly.append(elbow)
        poly.append(t_a)
        for s in range(1, 10):
            poly.append(quad_bezier(t_a, (ctrl_x, ctrl_y), t_b, s / 9.0))
        poly.append(t_b)

        # Raster panel membran terlebih dahulu ke mask lokal agar gradasi halus per panel
        panel = new_canvas(len(target[0]), len(target))
        fill_polygon(panel, poly, w_cols[2])

        h = len(layer)
        w = len(layer[0])
        min_x = max(1, int(math.floor(min(p[0] for p in poly))))
        max_x = min(w - 2, int(math.ceil(max(p[0] for p in poly))))
        min_y = max(1, int(math.floor(min(p[1] for p in poly))))
        max_y = min(h - 2, int(math.ceil(max(p[1] for p in poly))))

        span_a = max(4.0, math.hypot(t_a[0] - wrist[0], t_a[1] - wrist[1]))
        span_b = max(4.0, math.hypot(t_b[0] - wrist[0], t_b[1] - wrist[1]))
        avg_span = 0.5 * (span_a + span_b)

        for y in range(min_y, max_y + 1):
            py = y + 0.5
            for x in range(min_x, max_x + 1):
                if panel[y][x] is None:
                    continue
                px = x + 0.5
                # Jarak radial dari pergelangan sayap (0 = pangkal lipatan gelap, 1 = ujung luar)
                radial = math.hypot(px - wrist[0], py - wrist[1]) / avg_span
                # Jarak ke dua tulang jari pembatas panel (untuk bayangan tipis di sisi tulang)
                d_rib = min(
                    dist_point_to_seg(px, py, wrist[0], wrist[1], t_a[0], t_a[1]),
                    dist_point_to_seg(px, py, wrist[0], wrist[1], t_b[0], t_b[1]),
                )
                # Gelapkan sedikit di pangkal wrist (lipatan dalam) & tepat di samping tulang jari
                if d_rib < 1.35:
                    col = w_cols[0]
                elif radial < 0.28:
                    col = w_cols[1]
                elif radial < 0.72 and d_rib > 2.6 and not is_far:
                    # Kilau membran kulit hangat di bagian tengah panel yang teregang tipis
                    col = w_cols[3] if ((x + y) & 3) != 0 or radial < 0.58 else w_cols[2]
                elif radial > 0.88:
                    col = w_cols[1]
                else:
                    col = w_cols[2]
                layer[y][x] = col

    # Tulang jari sayap (phalanges) melengkung mulus: jari terdepan (idx=0) berlapis sisik zamrud tebal!
    for idx, tip in enumerate(finger_tips):
        mid_ctrl = (
            (wrist[0] + tip[0]) * 0.5,
            (wrist[1] + tip[1]) * 0.5 - (3.0 if idx == 0 else 1.2),
        )
        pts = [quad_bezier(wrist, mid_ctrl, tip, s / 14.0) for s in range(15)]
        if idx == 0:
            radii = [2.2 - 1.3 * (k / 14.0) for k in range(15)]
            draw_shaded_tube(layer, pts, radii, arm_ramp, scale_pattern=False)
        else:
            for k in range(len(pts) - 1):
                rad = 1.0 - 0.5 * (k / 14.0)
                draw_thick_line(layer, pts[k], pts[k + 1], rad, rad * 0.9, rib_col)

    # Lengan utama sayap zamrud berotot (shoulder -> elbow -> wrist)
    arm_pts = sample_polyline([shoulder, elbow, wrist], steps_per_seg=10)
    arm_radii = [2.8 - 0.7 * (i / max(1, len(arm_pts) - 1)) for i in range(len(arm_pts))]
    draw_shaded_tube(layer, arm_pts, arm_radii, arm_ramp, scale_pattern=False)

    # Cakar ibu jari gading melengkung di puncak pergelangan sayap
    if show_thumb_claw:
        dx_dir = 3.0 if wrist[0] >= elbow[0] else -2.2
        dy_dir = 2.6 if wrist[1] > shoulder[1] else -3.2
        claw_tip = (wrist[0] + dx_dir, wrist[1] + dy_dir)
        draw_thick_line(layer, wrist, claw_tip, 1.2, 0.4, "h1" if is_far else "h2")
        put(layer, int(round(claw_tip[0])), int(round(claw_tip[1])), "h2")

    composite(target, outline_layer(layer, "k"))


def draw_leg(
    target: Canvas,
    hip: Pt,
    knee: Pt,
    ankle: Pt,
    paw: Pt,
    is_far: bool,
    is_hind: bool,
    tucked: bool = False,
) -> None:
    """
    Tungkai reptil Wild Wyrm yang kekar & berotot:
    - Paha segitiga berotot (hind) / bahu lebar (front)
    - Tulang kering mantap & telapak besar dengan 3 cakar gading tajam
    """
    layer = new_canvas(len(target[0]), len(target))
    ramp = ("f0", "f0", "f1", "f2", "f2") if is_far else ("g0", "g1", "g2", "g3", "g4")
    claw_hi = "h1" if is_far else "h2"
    claw_lo = "h0" if is_far else "h1"

    # Paha / bahu berotot
    if is_hind:
        # Paha belakang tebal berotot
        r_pts = [6.0, 4.0, 2.5, 2.2]
    else:
        # Bahu & lengan depan kokoh
        r_pts = [4.9, 3.4, 2.4, 2.1]

    pts = sample_polyline([hip, knee, ankle, paw], steps_per_seg=8)
    radii: List[float] = []
    m = len(pts)
    for i in range(m):
        t = i / max(1.0, m - 1.0)
        pos = t * (len(r_pts) - 1)
        idx = min(len(r_pts) - 2, int(pos))
        frac = pos - idx
        radii.append(r_pts[idx] + (r_pts[idx + 1] - r_pts[idx]) * frac)

    draw_shaded_tube(layer, pts, radii, ramp, scale_pattern=not is_far)

    # Telapak mantap + 3 cakar gading
    if not tucked:
        fill_ellipse(layer, paw[0] + 1.6, paw[1] + 0.4, 3.6, 1.9, ramp[2])
        fill_ellipse(layer, paw[0] + 1.0, paw[1] - 0.2, 2.2, 1.0, ramp[3])
        for dx, dy in ((4.2, 0.8), (2.6, 1.5), (-0.8, 1.3)):
            cx = int(round(paw[0] + dx))
            cy = int(round(paw[1] + dy))
            put(layer, cx, cy, claw_hi)
            put(layer, cx - 1, cy, claw_lo)
    else:
        for dx, dy in ((-1.6, 1.2), (0.6, 1.7), (2.2, 0.8)):
            put(layer, int(round(paw[0] + dx)), int(round(paw[1] + dy)), claw_hi)

    composite(target, outline_layer(layer, "k"))


def draw_dorsal_spines(
    layer: Canvas,
    spine: List[Pt],
    radii: List[float],
    start_t: float,
    end_t: float,
    spacing: float,
    spike_len: float,
    col_base: str = "h1",
    col_tip: str = "h2",
) -> None:
    n = len(spine)
    cum = [0.0]
    for i in range(1, n):
        cum.append(cum[-1] + math.hypot(spine[i][0] - spine[i - 1][0], spine[i][1] - spine[i - 1][1]))
    tot = max(1e-5, cum[-1])
    next_s = start_t * tot
    end_s = end_t * tot

    for i in range(n - 1):
        if cum[i + 1] < next_s:
            continue
        if cum[i] > end_s:
            break
        ax, ay = spine[i]
        bx, by = spine[i + 1]
        vx, vy = bx - ax, by - ay
        sl = max(1e-5, math.hypot(vx, vy))
        nx, ny = -vy / sl, vx / sl
        if ny > 0.0:
            nx, ny = -nx, -ny
        tx, ty = vx / sl, vy / sl
        base_x = ax + nx * (radii[i] - 0.6)
        base_y = ay + ny * (radii[i] - 0.6)
        tip_x = base_x + (nx * 0.86 - tx * 0.48) * spike_len
        tip_y = base_y + (ny * 0.86 - ty * 0.48) * spike_len
        draw_thick_line(layer, (base_x, base_y), (tip_x, tip_y), 0.95, 0.35, col_base)
        put(layer, int(round(tip_x)), int(round(tip_y)), col_tip)
        next_s += spacing


def draw_tail_and_body(
    target: Canvas,
    tail_pts: List[Pt],
    hip: Pt,
    waist: Pt,
    chest: Pt,
    neck_mid: Pt,
    head_base: Pt,
    fire_glow: float = 0.0,
) -> None:
    layer = new_canvas(len(target[0]), len(target))
    scale_ramp = ("g0", "g1", "g2", "g3", "g4")
    belly_ramp = ("b0", "b1", "b2", "b3")

    # 1. Ekor melengkung panjang berotot dengan ujung panah zamrud-perunggu
    full_tail = tail_pts + [hip]
    tail_spine = sample_polyline(full_tail, steps_per_seg=10)
    tn = len(tail_spine)
    tail_radii = [1.5 + 4.8 * ((i / max(1.0, tn - 1.0)) ** 1.15) for i in range(tn)]
    draw_shaded_tube(
        layer,
        tail_spine,
        tail_radii,
        scale_ramp,
        scale_pattern=True,
        belly_ramp=belly_ramp,
        belly_start_t=0.14,
        belly_end_t=1.0,
        belly_ratio=0.35,
    )
    draw_dorsal_spines(layer, tail_spine, tail_radii, 0.14, 0.94, spacing=4.6, spike_len=2.5)

    tip = tail_pts[0]
    nxt = tail_pts[1]
    vx, vy = tip[0] - nxt[0], tip[1] - nxt[1]
    vl = max(1e-5, math.hypot(vx, vy))
    dx, dy = vx / vl, vy / vl
    px, py = -dy, dx
    fin_poly = [
        (tip[0] - dx * 2.0, tip[1] - dy * 2.0),
        (tip[0] + dx * 1.4 + px * 3.9, tip[1] + dy * 1.4 + py * 3.9),
        (tip[0] + dx * 7.0, tip[1] + dy * 7.0),
        (tip[0] + dx * 1.4 - px * 3.9, tip[1] + dy * 1.4 - py * 3.9),
    ]
    fill_polygon(layer, fin_poly, "w2")
    inner_fin = [
        (tip[0] - dx * 1.2, tip[1] - dy * 1.2),
        (tip[0] + dx * 1.6 + px * 2.1, tip[1] + dy * 1.6 + py * 2.1),
        (tip[0] + dx * 5.2, tip[1] + dy * 5.2),
        (tip[0] + dx * 1.6 - px * 2.1, tip[1] + dy * 1.6 - py * 2.1),
    ]
    fill_polygon(layer, inner_fin, "g3")

    # 2. Torso kekar & leher S berotot
    body_ctrl = [hip, waist, chest, neck_mid, head_base]
    body_spine = sample_polyline(body_ctrl, steps_per_seg=12)
    bn = len(body_spine)
    key_r = [6.4, 6.2, 7.6, 5.1, 4.2]
    body_radii: List[float] = []
    for i in range(bn):
        t = i / max(1.0, bn - 1.0)
        pos = t * (len(key_r) - 1)
        idx = min(len(key_r) - 2, int(pos))
        frac = pos - idx
        body_radii.append(key_r[idx] + (key_r[idx + 1] - key_r[idx]) * frac)

    draw_shaded_tube(
        layer,
        body_spine,
        body_radii,
        scale_ramp,
        scale_pattern=True,
        belly_ramp=belly_ramp,
        belly_start_t=0.05,
        belly_end_t=0.98,
        belly_ratio=0.45,
        fire_glow=fire_glow,
    )
    draw_dorsal_spines(layer, body_spine, body_radii, 0.08, 0.90, spacing=4.2, spike_len=3.1)

    composite(target, outline_layer(layer, "k"))


def draw_dragon_head(
    target: Canvas,
    head_pos: Pt,
    head_angle_deg: float,
    jaw_open: float = 0.0,
    sleeping: bool = False,
    fire_glow: float = 0.0,
    happy_eyes: bool = False,
) -> Pt:
    """
    Kepala Wild Wyrm bergaya fantasi tegas:
    - Alis tajam menonjol di atas mata amber menyala
    - Moncong kuat bertingkat dengan hidung sedikit mengait (bukan pipa datar!)
    - Dua tanduk gading MELENGKUNG megah ke belakang (S-curve) + duri pipi/rahang
    - Rahang bawah kekar berengsel dengan taring tajam saat menyembur api
    """
    layer = new_canvas(len(target[0]), len(target))
    rad = math.radians(head_angle_deg)
    ca, sa = math.cos(rad), math.sin(rad)

    def xform(lx: float, ly: float) -> Pt:
        return (head_pos[0] + lx * ca - ly * sa, head_pos[1] + lx * sa + ly * ca)

    # 1. Tanduk jauh melengkung S-curve elegan ke belakang-atas
    hb_pts = sample_polyline(
        [xform(-1.5, -4.5), xform(-5.5, -7.8), xform(-9.5, -9.2), xform(-12.2, -12.0)],
        steps_per_seg=6,
    )
    for i in range(len(hb_pts) - 1):
        t = i / max(1.0, len(hb_pts) - 1.0)
        draw_thick_line(layer, hb_pts[i], hb_pts[i + 1], 1.7 * (1.0 - 0.72 * t), 1.4 * (1.0 - 0.72 * t), "h0")
    put(layer, int(round(hb_pts[-1][0])), int(round(hb_pts[-1][1])), "h1")

    # 2. Rongga mulut menyala/merah saat membuka rahang
    if jaw_open > 0.12:
        mouth_poly = [
            xform(1.0, 0.6),
            xform(10.0, 0.2),
            xform(9.2, 2.4 + jaw_open * 5.2),
            xform(1.2, 3.2 + jaw_open * 2.2),
        ]
        fill_polygon(layer, mouth_poly, "fr2" if fire_glow > 0.5 else "mo")
        if fire_glow > 0.4:
            inner_glow = [
                xform(2.5, 1.0),
                xform(9.0, 0.8),
                xform(8.4, 2.0 + jaw_open * 3.5),
                xform(2.5, 2.4 + jaw_open * 1.5),
            ]
            fill_polygon(layer, inner_glow, "fr4" if fire_glow > 0.7 else "fr3")

    # 3. Rahang bawah kuat
    jaw_drop = jaw_open * 5.4
    jaw_poly = [
        xform(-4.2, 1.8),
        xform(2.5, 2.5 + jaw_drop * 0.45),
        xform(10.2, 2.2 + jaw_drop),
        xform(9.2, 4.4 + jaw_drop),
        xform(1.8, 4.8 + jaw_drop * 0.5),
        xform(-4.4, 3.8),
    ]
    fill_polygon(layer, jaw_poly, "g1")
    draw_thick_line(
        layer,
        xform(-2.8, 4.0),
        xform(8.6, 3.8 + jaw_drop),
        0.9,
        0.7,
        "b2" if fire_glow < 0.5 else "fr3",
    )

    # 4. Tengkorak naga berotot dengan jembatan hidung & punuk alis menonjol
    skull_poly = [
        xform(-5.5, -3.2),
        xform(-1.0, -5.8),   # puncak mahkota/alis belakang
        xform(4.2, -5.0),    # tonjolan alis tegas di atas mata
        xform(6.8, -3.0),    # lekukan jembatan hidung
        xform(10.8, -2.5),   # punuk ujung hidung
        xform(12.2, -0.4),   # ujung moncong agak mengait
        xform(10.8, 1.8),    # bibir atas
        xform(3.5, 2.2),
        xform(-4.8, 2.4),
    ]
    fill_polygon(layer, skull_poly, "g2")

    # Shading sisik atas kepala & moncong (cahaya kiri-atas)
    brow_hi = [
        xform(-3.8, -3.5),
        xform(-0.5, -5.3),
        xform(4.0, -4.6),
        xform(6.6, -2.6),
        xform(10.4, -2.1),
        xform(10.8, -0.8),
        xform(4.5, -1.6),
        xform(-1.8, -2.0),
    ]
    fill_polygon(layer, brow_hi, "g3")
    draw_thick_line(layer, xform(-0.8, -5.0), xform(4.2, -4.4), 0.8, 0.7, "g4")
    draw_thick_line(layer, xform(7.2, -2.5), xform(10.6, -1.8), 0.7, 0.6, "g4")
    # Bayangan pipi & garis bibir atas
    draw_thick_line(layer, xform(-3.5, 1.4), xform(10.4, 1.3), 0.85, 0.7, "g0")

    # Taring gading tajam
    if jaw_open > 0.15:
        for tx in (4.8, 7.8, 10.0):
            ft = xform(tx, 1.8)
            put(layer, int(round(ft[0])), int(round(ft[1])), "h2")
            put(layer, int(round(ft[0])), int(round(ft[1] + 1)), "h1")
        for tx in (6.0, 8.8):
            fb = xform(tx, 1.9 + jaw_drop)
            put(layer, int(round(fb[0])), int(round(fb[1])), "h2")

    # Lubang hidung di ujung moncong
    nostril = xform(10.2, -0.9)
    put(layer, int(round(nostril[0])), int(round(nostril[1])), "k")

    # 5. Mata reptil garang dengan celah pupil vertikal (atau ^ ^ senang saat mengunyah)
    eye_c = xform(3.2, -2.3)
    ex, ey = int(round(eye_c[0])), int(round(eye_c[1]))
    if sleeping:
        put(layer, ex - 1, ey, "k")
        put(layer, ex, ey, "k")
        put(layer, ex + 1, ey, "k")
    elif happy_eyes:
        put(layer, ex - 1, ey - 1, "k")
        put(layer, ex, ey - 2, "k")
        put(layer, ex + 1, ey - 1, "k")
        put(layer, ex - 1, ey, "ey")
        put(layer, ex, ey - 1, "ew")
        put(layer, ex + 1, ey, "ey")
    else:
        put(layer, ex - 1, ey - 1, "k")
        put(layer, ex, ey - 1, "k")
        put(layer, ex + 1, ey - 1, "k")
        put(layer, ex - 1, ey, "ey")
        put(layer, ex, ey, "ew")
        put(layer, ex + 1, ey, "k")
        put(layer, ex, ey + 1, "g0")

    # 6. Rumbai duri pipi & dagu mengarah ke belakang (khas Wild Wyrm!)
    for jx, jy, l_sp in ((-3.5, -0.4, 3.8), (-4.0, 1.6, 4.0), (-3.8, 3.4, 3.2)):
        p0 = xform(jx, jy)
        p1 = xform(jx - l_sp, jy + 0.8)
        draw_thick_line(layer, p0, p1, 0.9, 0.3, "h1")
        put(layer, int(round(p1[0])), int(round(p1[1])), "h2")

    # 7. Tanduk utama depan melengkung S-curve megah (tebal di pangkal, runcing melengkung naik di ujung)
    hf_pts = sample_polyline(
        [xform(-0.8, -4.0), xform(-4.8, -6.8), xform(-9.2, -8.2), xform(-12.6, -11.4)],
        steps_per_seg=7,
    )
    for i in range(len(hf_pts) - 1):
        t = i / max(1.0, len(hf_pts) - 1.0)
        col = "h2" if t > 0.30 else "h1"
        draw_thick_line(layer, hf_pts[i], hf_pts[i + 1], 2.0 * (1.0 - 0.74 * t), 1.7 * (1.0 - 0.74 * t), col)
    put(layer, int(round(hf_pts[-1][0])), int(round(hf_pts[-1][1])), "h2")

    composite(target, outline_layer(layer, "k"))
    return xform(10.0, 1.6 + jaw_drop * 0.45)


def draw_fire_breath(target: Canvas, origin: Pt, stage: int) -> None:
    """
    Semburan api pixel-art bertekanan tinggi:
    - Inti pancaran putih-panas ramping menembak dari mulut
    - Meledak menjadi lidah-lidah api bergerigi tajam (bukan balon bulat!)
      dengan kantong kontras merah-oranye, jilatan atas-bawah, dan percikan bara!
    """
    ox, oy = origin
    if stage == 1:
        for dx, dy, r, col in (
            (3, -1, 1.6, "fr3"),
            (6, 1, 1.3, "fr2"),
            (10, -2, 0.9, "fr1"),
            (9, 3, 0.9, "fr2"),
            (4, 1, 1.0, "fr4"),
        ):
            fill_disc(target, ox + dx, oy + dy, r, col)
        return

    length = 38.0 if stage == 2 else 68.0
    steps = 44 if stage == 2 else 74

    # Bangun medan intensitas api deterministik (bertekstur jilatan lidah api tajam)
    min_x = max(1, int(math.floor(ox - 2)))
    max_x = min(len(target[0]) - 2, int(math.ceil(ox + length + 10)))
    min_y = max(1, int(math.floor(oy - 22)))
    max_y = min(len(target) - 2, int(math.ceil(oy + 22)))

    for y in range(min_y, max_y + 1):
        for x in range(min_x, max_x + 1):
            dx = x - ox
            if dx < 0.0:
                continue
            t = dx / length
            if t > 1.08:
                continue

            # Garis tengah semburan melengkung sedikit turun lalu menjilat naik di ujung
            center_y = oy + 3.2 * t - 2.6 * math.sin(t * 4.2) * (t ** 1.2)
            # Profil kerucut ramping di pangkal, meledak lebar di ujung (t=0.55..0.95)
            if stage == 2:
                half_h = (2.2 + 8.5 * (t ** 0.85)) * math.sin(min(1.0, t * 0.98) * math.pi)
            else:
                tip_taper = max(0.0, 1.0 - max(0.0, (t - 0.72) / 0.32) ** 1.6)
                half_h = (2.4 + 16.5 * (t ** 0.90) * (0.25 + 0.85 * math.sin(min(1.0, t * 0.96) * math.pi))) * tip_taper

            # Jilatan lidah api bergerigi deterministik berbasis gelombang frekuensi ganda
            jagged = (
                math.sin(x * 0.34 + y * 0.18 + stage * 1.7) * 2.4
                + math.cos(x * 0.58 - y * 0.42) * 1.6
            ) * (t ** 0.7)

            dy = abs((y - center_y) + jagged * 0.35)
            norm = (dy - jagged * 0.28) / max(1.5, half_h)

            # Tambahkan kantong lidah api melingkar di bagian belakang gumpalan
            swirl = math.sin(x * 0.28 - y * 0.36) * math.cos(x * 0.17 + y * 0.25)
            intensity = 1.0 - norm + swirl * 0.22 * (t ** 0.8)
            # Inti pancaran lurus sangat terang di t < 0.78
            beam_core = 1.0 - abs(y - center_y) / max(1.2, 2.6 + 2.8 * t)
            if t < 0.82 and beam_core > 0.35:
                intensity = max(intensity, 0.78 + beam_core * 0.45)

            if intensity > 0.92:
                put(target, x, y, "fr4")
            elif intensity > 0.64:
                put(target, x, y, "fr3")
            elif intensity > 0.36:
                put(target, x, y, "fr2")
            elif intensity > 0.14:
                put(target, x, y, "fr1")
            elif intensity > 0.0:
                put(target, x, y, "fr0")

    # Percikan bara tajam melayang di sekeliling ledakan api
    embers = (
        [(18, -7, "fr2"), (28, -10, "fr3"), (34, 9, "fr1"), (43, -2, "fr2"), (41, 6, "fr1")]
        if stage == 2
        else [
            (24, -9, "fr2"),
            (40, -15, "fr3"),
            (54, -18, "fr1"),
            (66, -13, "fr2"),
            (73, -5, "fr3"),
            (72, 6, "fr1"),
            (62, 14, "fr2"),
            (48, 15, "fr1"),
            (34, 12, "fr2"),
        ]
    )
    for dx, dy, col in embers:
        px_i, py_i = int(round(ox + dx)), int(round(oy + dy))
        put(target, px_i, py_i, col)
        if col == "fr3":
            put(target, px_i + 1, py_i, "fr2")


def draw_eat_snack(target: Canvas, origin: Pt, stage: int) -> None:
    """Menggambar potongan daging panggang & remah gigitan di depan moncong saat Wild Wyrm makan."""
    ox, oy = origin
    snack = new_canvas(len(target[0]), len(target))
    if stage == 1:
        fill_ellipse(snack, ox + 4.0, oy + 4.5, 4.2, 2.6, "mo")
        fill_ellipse(snack, ox + 3.2, oy + 3.6, 2.8, 1.4, "w2")
        put(snack, int(round(ox + 2.5)), int(round(oy + 3.0)), "w3")
        put(snack, int(round(ox + 8.5)), int(round(oy + 4.5)), "h1")
        put(snack, int(round(ox + 9.5)), int(round(oy + 4.0)), "h2")
        composite(target, outline_layer(snack, "k"))
    elif stage == 2:
        fill_ellipse(snack, ox + 1.5, oy + 2.2, 3.0, 2.0, "w2")
        put(snack, int(round(ox + 1.0)), int(round(oy + 1.5)), "w3")
        put(snack, int(round(ox + 4.5)), int(round(oy + 2.5)), "h2")
        composite(target, outline_layer(snack, "k"))
        for dx, dy, col in ((-2, 5, "b3"), (3, 6, "w3"), (6, 4, "b2")):
            put(target, int(round(ox + dx)), int(round(oy + dy)), col)
    elif stage == 3:
        for dx, dy, col in ((2, 3, "b3"), (4, 5, "w2"), (-1, 4, "h2"), (5, 1, "b2")):
            put(target, int(round(ox + dx)), int(round(oy + dy)), col)
    elif stage >= 4:
        # Kilau puas halus setelah menelan
        put(target, int(round(ox + 1)), int(round(oy - 8)), "ey")
        put(target, int(round(ox + 3)), int(round(oy - 10)), "ew")


def draw_tug_sparks(target: Canvas, origin: Pt, stage: int) -> None:
    """Menggambar kilau tarikan & garis ketegangan saat Wild Wyrm menggigit dan menarik sayap."""
    ox, oy = origin
    sparks = (
        [(4, -3, "fr4"), (7, -1, "fr3"), (6, 2, "fr2"), (2, 4, "ey"), (-14, -18, "ew")]
        if stage % 2 == 1
        else [(5, -2, "ey"), (8, 0, "ew"), (5, 3, "fr3"), (-16, -20, "fr3")]
    )
    for dx, dy, col in sparks:
        put(target, int(round(ox + dx)), int(round(oy + dy)), col)
    if stage in (2, 4):
        put(target, int(round(ox + 9)), int(round(oy - 1)), "ew")
        put(target, int(round(ox + 10)), int(round(oy + 1)), "fr3")


def draw_ember_heart(target: Canvas, origin: Pt, stage: int) -> None:
    """Menggambar hati hangat berkilau di atas moncong saat Wild Wyrm menggesekkan hidung manja."""
    cx = int(round(origin[0] + 2))
    cy = int(round(origin[1] - 13 - (stage % 2) * 2))
    pts = [
        (-2, -1), (-1, -1), (1, -1), (2, -1),
        (-2, 0), (-1, 0), (0, 0), (1, 0), (2, 0),
        (-1, 1), (0, 1), (1, 1),
        (0, 2),
    ]
    for dx, dy in pts:
        for ox, oy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            if get(target, cx + dx + ox, cy + dy + oy) is None:
                put(target, cx + dx + ox, cy + dy + oy, "k")
    for dx, dy in pts:
        put(target, cx + dx, cy + dy, "fr2" if dy <= 0 else "mo")
    put(target, cx - 1, cy - 1, "fr4")


def draw_sleep_z(target: Canvas, x: int, y: int) -> None:
    z_pts = [
        (0, 0), (1, 0), (2, 0), (3, 0),
        (2, 1),
        (1, 2),
        (0, 3), (1, 3), (2, 3), (3, 3),
    ]
    for dx, dy in z_pts:
        for ox, oy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            if get(target, x + dx + ox, y + dy + oy) is None:
                put(target, x + dx + ox, y + dy + oy, "k")
    for dx, dy in z_pts:
        put(target, x + dx, y + dy, "h2")


def draw_snowman_sculpt(target: Canvas, paw_tip: Pt, mouth_origin: Pt, stage: int) -> None:
    """Menggambar gumpalan salju yang ditepuk cakar depan Wild Wyrm, taburan salju moncong, & percikan es."""
    px, py = paw_tip
    mx, my = mouth_origin
    snow_layer = new_canvas(len(target[0]), len(target))

    # Bola salju padat yang sedang dibentuk/ditepuk tepat di depan cakar depan
    cx = px + (5.5 if stage in (2, 4) else 4.0)
    cy = py + (-0.5 if stage == 3 else 1.0)
    rx = 6.2 if stage in (2, 4) else 5.2
    ry = 4.6 if stage in (2, 4) else 5.0
    fill_ellipse(snow_layer, cx, cy, rx, ry, "sn1")
    fill_ellipse(snow_layer, cx - 1.0, cy - 1.0, rx * 0.78, ry * 0.75, "sn2")
    fill_ellipse(snow_layer, cx - 2.0, cy - 1.8, rx * 0.42, ry * 0.40, "sn3")
    # Bayangan bawah melengkung agar 2.5D menyatu dengan shading 225°
    for ix in range(int(cx - rx + 1), int(cx + rx)):
        for iy in range(int(cy + ry * 0.25), int(cy + ry + 1)):
            if get(snow_layer, ix, iy) is not None and (ix - cx) > -rx * 0.2:
                put(snow_layer, ix, iy, "sn0")
    composite(target, outline_layer(snow_layer, "k"))

    # Bintik salju lucu menempel di ujung atas moncong Wild Wyrm
    put(target, int(round(mx - 1)), int(round(my - 4)), "sn3")
    put(target, int(round(mx)), int(round(my - 4)), "sn2")
    put(target, int(round(mx + 1)), int(round(my - 3)), "sn3")

    # Percikan butiran salju & kristal es sesuai fase tepukan
    burst_sets = [
        [(cx + 7, cy - 4, "sn3"), (cx + 9, cy - 1, "sn2"), (cx + 5, cy - 7, "sn2"), (cx + 8, cy + 3, "sn1")],
        [(cx + 8, cy - 6, "sn3"), (cx + 11, cy - 2, "sn3"), (cx + 9, cy + 2, "sn2"), (cx + 5, cy - 8, "sn2"), (cx + 12, cy - 4, "sn1")],
        [(cx + 7, cy - 7, "sn3"), (cx + 10, cy - 4, "sn2"), (cx + 6, cy + 4, "sn1"), (mx + 5, my - 5, "sn3")],
        [(cx + 8, cy - 5, "sn2"), (cx + 10, cy, "sn3"), (cx + 6, cy - 7, "sn3"), (cx + 8, cy + 4, "sn1")],
    ]
    for sx, sy, col in burst_sets[(stage - 1) % 4]:
        put(target, int(round(sx)), int(round(sy)), col)


# ---------------------------------------------------------------------------
# Definisi Pose Kerangka (24 Frame = 6 State x 4 Frame)
# ---------------------------------------------------------------------------


@dataclass
class DragonPose:
    hip: Pt
    waist: Pt
    chest: Pt
    neck_mid: Pt
    head: Pt
    head_angle: float
    tail: List[Pt]
    far_hind: Tuple[Pt, Pt, Pt, Pt]
    far_front: Tuple[Pt, Pt, Pt, Pt]
    near_hind: Tuple[Pt, Pt, Pt, Pt]
    near_front: Tuple[Pt, Pt, Pt, Pt]
    near_wing: Tuple[Pt, Pt, Pt, List[Pt], Pt]
    far_wing: Tuple[Pt, Pt, Pt, List[Pt], Pt]
    jaw_open: float = 0.0
    fire_stage: int = 0
    eat_stage: int = 0
    tug_stage: int = 0
    nuzzle_stage: int = 0
    snow_stage: int = 0
    happy_eyes: bool = False
    legs_tucked: bool = False
    sleeping: bool = False
    sleep_z_pos: Optional[Tuple[int, int]] = None
    wing_scallop: float = 0.24


def standard_folded_near_wing(
    chest: Pt,
    hip: Pt,
    lift_y: float = 0.0,
    spread: float = 0.0,
) -> Tuple[Pt, Pt, Pt, List[Pt], Pt]:
    """
    Sayap depan terlipat gagah melengkung mulus ke belakang-atas (tanpa siku V kaku!)
    — persis mengikuti siluet jubah sayap Wild Wyrm pada lembar referensi.
    """
    sx, sy = chest[0] - 5.0, chest[1] - 4.0
    # Lengan melengkung mulus naik-belakang menuju puncak pergelangan tinggi
    ex, ey = sx - 5.0 - spread * 0.8, sy - 11.5 - lift_y * 0.6
    wx, wy = sx - 13.0 - spread * 1.4, sy - 19.5 - lift_y
    tips = [
        (sx - 44.0 - spread * 3.0, sy - 3.5 - lift_y * 0.4),
        (sx - 38.0 - spread * 2.0, sy + 6.5 - lift_y * 0.25),
        (sx - 25.0 - spread * 1.0, sy + 8.0 - lift_y * 0.15),
        (sx - 13.0, sy + 5.0),
    ]
    attach = (hip[0] + 5.0, hip[1] - 2.0)
    return ((sx, sy), (ex, ey), (wx, wy), tips, attach)


def standard_folded_far_wing(chest: Pt, hip: Pt, lift_y: float = 0.0) -> Tuple[Pt, Pt, Pt, List[Pt], Pt]:
    """Sayap belakang mengintip tinggi di balik bahu & leher untuk kedalaman 2.5D."""
    sx, sy = chest[0] + 1.0, chest[1] - 5.0
    ex, ey = sx + 2.0, sy - 10.5 - lift_y * 0.5
    wx, wy = sx + 6.5, sy - 16.0 - lift_y
    tips = [
        (sx - 22.0, sy - 4.5 - lift_y * 0.3),
        (sx - 15.0, sy + 2.5 - lift_y * 0.2),
        (sx - 7.0, sy + 4.0),
    ]
    attach = (hip[0] + 10.0, hip[1] - 3.5)
    return ((sx, sy), (ex, ey), (wx, wy), tips, attach)


def build_standing_pose(
    head_dx: float = 0.0,
    head_dy: float = 0.0,
    head_ang: float = 10.0,
    body_dy: float = 0.0,
    wing_lift: float = 0.0,
    wing_spread: float = 0.0,
    tail_lift: float = 0.0,
    jaw_open: float = 0.0,
    fire_stage: int = 0,
    eat_stage: int = 0,
    tug_stage: int = 0,
    nuzzle_stage: int = 0,
    happy_eyes: bool = False,
    leg_phase: Optional[Tuple[float, float, float, float]] = None,
    trot: bool = False,
) -> DragonPose:
    gy = float(ANCHOR_Y - 2)
    hip = (52.0, 44.0 + body_dy)
    waist = (63.5, 45.0 + body_dy)
    chest = (75.5, 42.0 + body_dy)
    neck_mid = (84.0 + head_dx * 0.45, 33.5 + body_dy * 0.6 + head_dy * 0.55)
    head = (91.5 + head_dx, 24.5 + body_dy * 0.5 + head_dy)

    tail = [
        (16.0, 38.0 + tail_lift),
        (20.5, 50.5 + tail_lift * 0.5),
        (31.5, 53.5 + body_dy * 0.4),
        (42.5, 49.5 + body_dy * 0.7),
    ]

    def make_leg(root: Pt, stride_x: float, lift: float, is_hind: bool) -> Tuple[Pt, Pt, Pt, Pt]:
        if is_hind:
            px = root[0] - 2.5 + stride_x
            py = gy - lift
            # Anatomi paha belakang reptil kuat: lutut maju -> pergelangan hock belakang -> telapak
            knee = (root[0] + 3.2 + stride_x * 0.35, root[1] + 7.2 - lift * 0.45)
            ankle = (root[0] - 4.2 + stride_x * 0.72, root[1] + 13.8 - lift * 0.75)
        else:
            px = root[0] + 1.0 + stride_x
            py = gy - lift
            # Anatomi kaki depan kekar: siku agak mundur -> pergelangan lurus -> telapak kokoh
            knee = (root[0] - 2.2 + stride_x * 0.35, root[1] + 8.5 - lift * 0.45)
            ankle = (root[0] + 0.5 + stride_x * 0.80, root[1] + 15.2 - lift * 0.80)
        return (root, knee, ankle, (px, py))

    if leg_phase is None:
        far_hind = make_leg((hip[0] + 5.5, hip[1] + 1.5), 4.5, 0.5, True)
        far_front = make_leg((chest[0] + 5.5, chest[1] + 2.5), 5.0, 0.5, False)
        near_hind = make_leg((hip[0] - 1.5, hip[1] + 2.0), -2.5, 0.0, True)
        near_front = make_leg((chest[0] - 1.0, chest[1] + 3.0), -1.0, 0.0, False)
    else:
        ph_nh, ph_nf, ph_fh, ph_ff = leg_phase
        amp = 9.0 if trot else 6.8
        lift_max = 6.2 if trot else 3.6

        def stride(phase: float) -> Tuple[float, float]:
            sx = math.sin(phase) * amp
            ly = max(0.0, math.cos(phase)) * lift_max
            return (sx, ly)

        sx_nh, ly_nh = stride(ph_nh)
        sx_nf, ly_nf = stride(ph_nf)
        sx_fh, ly_fh = stride(ph_fh)
        sx_ff, ly_ff = stride(ph_ff)
        far_hind = make_leg((hip[0] + 4.5, hip[1] + 1.5), sx_fh + 2.5, ly_fh, True)
        far_front = make_leg((chest[0] + 4.5, chest[1] + 2.5), sx_ff + 2.5, ly_ff, False)
        near_hind = make_leg((hip[0] - 1.5, hip[1] + 2.0), sx_nh - 1.5, ly_nh, True)
        near_front = make_leg((chest[0] - 1.0, chest[1] + 3.0), sx_nf - 0.5, ly_nf, False)

    return DragonPose(
        hip=hip,
        waist=waist,
        chest=chest,
        neck_mid=neck_mid,
        head=head,
        head_angle=head_ang,
        tail=tail,
        far_hind=far_hind,
        far_front=far_front,
        near_hind=near_hind,
        near_front=near_front,
        near_wing=standard_folded_near_wing(chest, hip, lift_y=wing_lift, spread=wing_spread),
        far_wing=standard_folded_far_wing(chest, hip, lift_y=wing_lift * 0.8),
        jaw_open=jaw_open,
        fire_stage=fire_stage,
        eat_stage=eat_stage,
        tug_stage=tug_stage,
        nuzzle_stage=nuzzle_stage,
        happy_eyes=happy_eyes,
    )


def build_fly_pose(frame_idx: int) -> DragonPose:
    """
    4-frame siklus terbang/melayang megah:
      0: downstroke penuh lebar ke bawah (sayap perunggu mengembang dramatis)
      1: sapuan bawah-belakang, tubuh aerodinamis melesat
      2: upstroke puncak — kedua sayap terkembang tinggi lebar di atas punggung!
      3: soaring glide tinggi dengan bentangan sayap lebar elegan
    """
    body_y_off = (-4.0, -2.0, 2.0, 0.5)[frame_idx]
    hip = (56.0, 39.5 + body_y_off)
    waist = (68.0, 40.0 + body_y_off)
    chest = (80.5, 39.0 + body_y_off)
    neck_mid = (91.0, 37.5 + body_y_off)
    head = (101.0, 36.0 + body_y_off)

    tail_wave = (2.5, 0.5, -2.5, -1.0)[frame_idx]
    tail = [
        (13.0, 38.0 + body_y_off + tail_wave),
        (23.0, 40.5 + body_y_off + tail_wave * 0.6),
        (35.0, 41.5 + body_y_off),
        (46.0, 41.0 + body_y_off),
    ]

    near_hind = (hip, (hip[0] - 5.0, hip[1] + 5.5), (hip[0] - 11.0, hip[1] + 7.5), (hip[0] - 15.0, hip[1] + 6.8))
    far_hind = ((hip[0] + 4.0, hip[1] + 1.0), (hip[0] - 1.0, hip[1] + 6.0), (hip[0] - 7.0, hip[1] + 7.8), (hip[0] - 10.5, hip[1] + 7.2))
    near_front = (chest, (chest[0] - 4.0, chest[1] + 5.5), (chest[0] - 9.0, chest[1] + 7.5), (chest[0] - 12.5, chest[1] + 7.0))
    far_front = ((chest[0] + 4.0, chest[1] + 1.0), (chest[0] + 0.5, chest[1] + 5.8), (chest[0] - 4.5, chest[1] + 7.5), (chest[0] - 7.5, chest[1] + 7.0))

    sx, sy = chest[0] - 4.0, chest[1] - 2.5
    attach = (hip[0] + 4.0, hip[1] - 1.0)

    if frame_idx == 0:
        # Downstroke kuat & lebar ke bawah
        near_wing = (
            (sx, sy),
            (sx - 6.0, sy + 9.0),
            (sx - 2.0, sy + 23.0),
            [(sx - 28.0, sy + 27.0), (sx - 36.0, sy + 19.0), (sx - 27.0, sy + 11.0), (sx - 14.0, sy + 6.0)],
            attach,
        )
        far_wing = (
            (sx + 6.0, sy - 2.0),
            (sx + 5.0, sy + 6.0),
            (sx + 10.0, sy + 16.0),
            [(sx - 12.0, sy + 19.0), (sx - 17.0, sy + 12.0), (sx - 8.0, sy + 5.0)],
            (hip[0] + 9.0, hip[1] - 1.0),
        )
    elif frame_idx == 1:
        # Sapuan lebar ke belakang-bawah
        near_wing = (
            (sx, sy),
            (sx - 9.0, sy + 6.0),
            (sx - 12.0, sy + 18.0),
            [(sx - 39.0, sy + 21.0), (sx - 41.0, sy + 12.0), (sx - 30.0, sy + 5.0), (sx - 16.0, sy + 2.0)],
            attach,
        )
        far_wing = (
            (sx + 6.0, sy - 2.0),
            (sx + 3.0, sy + 4.0),
            (sx + 6.0, sy + 12.0),
            [(sx - 19.0, sy + 13.0), (sx - 19.0, sy + 6.0), (sx - 9.0, sy + 1.0)],
            (hip[0] + 9.0, hip[1] - 1.0),
        )
    elif frame_idx == 2:
        # Upstroke tinggi — kedua sayap megah membentang di atas punggung!
        near_wing = (
            (sx, sy),
            (sx - 11.0, sy - 11.0),
            (sx - 27.0, sy - 27.0),
            [(sx - 46.0, sy - 25.0), (sx - 41.0, sy - 12.0), (sx - 31.0, sy - 3.0), (sx - 19.0, sy + 1.0)],
            attach,
        )
        far_wing = (
            (sx + 5.0, sy - 2.0),
            (sx + 10.0, sy - 12.0),
            (sx + 15.0, sy - 24.0),
            [(sx - 6.0, sy - 22.0), (sx - 12.0, sy - 11.0), (sx - 8.0, sy - 2.0)],
            (hip[0] + 9.0, hip[1] - 2.0),
        )
    else:
        # High glide — meluncur gagah dengan sayap terentang elegan
        near_wing = (
            (sx, sy),
            (sx - 12.0, sy - 9.0),
            (sx - 21.0, sy - 25.0),
            [(sx - 45.0, sy - 18.0), (sx - 39.0, sy - 7.0), (sx - 29.0, sy + 1.0), (sx - 17.0, sy + 2.0)],
            attach,
        )
        far_wing = (
            (sx + 5.0, sy - 2.0),
            (sx + 12.0, sy - 11.0),
            (sx + 18.0, sy - 21.0),
            [(sx - 4.0, sy - 17.0), (sx - 11.0, sy - 7.0), (sx - 7.0, sy + 0.0)],
            (hip[0] + 9.0, hip[1] - 2.0),
        )

    return DragonPose(
        hip=hip,
        waist=waist,
        chest=chest,
        neck_mid=neck_mid,
        head=head,
        head_angle=12.0 if frame_idx in (0, 1) else 8.0,
        tail=tail,
        far_hind=far_hind,
        far_front=far_front,
        near_hind=near_hind,
        near_front=near_front,
        near_wing=near_wing,
        far_wing=far_wing,
        legs_tucked=True,
    )


def build_sleep_pose(frame_idx: int) -> DragonPose:
    breath = (0.0, -1.0, -0.5, 0.5)[frame_idx]
    gy = float(ANCHOR_Y - 2)
    hip = (52.0, gy - 6.0 + breath * 0.4)
    waist = (65.0, gy - 6.5 + breath * 0.8)
    chest = (79.0, gy - 6.5 + breath)
    neck_mid = (89.5, gy - 5.5 + breath * 0.5)
    head = (98.0, gy - 4.5 + breath * 0.2)

    tail = [
        (20.0, gy - 1.5),
        (28.0, gy - 4.0),
        (37.0, gy - 5.5),
        (45.0, gy - 6.0),
    ]

    near_hind = (hip, (hip[0] + 5.0, gy - 3.5), (hip[0] - 2.0, gy - 1.5), (hip[0] + 4.0, gy - 0.8))
    far_hind = ((hip[0] + 4.0, gy - 5.0), (hip[0] + 8.0, gy - 3.0), (hip[0] + 3.0, gy - 1.5), (hip[0] + 9.0, gy - 1.0))
    near_front = (chest, (chest[0] + 3.0, gy - 3.5), (chest[0] + 9.0, gy - 1.5), (chest[0] + 14.0, gy - 0.8))
    far_front = ((chest[0] + 4.0, gy - 5.5), (chest[0] + 7.0, gy - 3.0), (chest[0] + 12.0, gy - 1.5), (chest[0] + 17.0, gy - 1.0))

    wing_drop = frame_idx * 1.3
    sx, sy = chest[0] - 4.0, chest[1] - 3.0
    near_wing = (
        (sx, sy),
        (sx - 9.0, sy - 5.5 + wing_drop * 0.5),
        (sx - 16.0, sy - 10.5 + wing_drop),
        [
            (sx - 38.0, sy + 1.0 + wing_drop * 0.3),
            (sx - 31.0, sy + 4.8),
            (sx - 21.0, sy + 5.2),
            (sx - 10.0, sy + 3.8),
        ],
        (hip[0] + 4.0, hip[1] - 1.0),
    )
    far_wing = (
        (sx + 3.0, sy - 2.0),
        (sx - 5.0, sy - 4.5 + wing_drop * 0.4),
        (sx - 10.0, sy - 8.5 + wing_drop * 0.8),
        [(sx - 25.0, sy + 1.0), (sx - 16.0, sy + 3.0), (sx - 8.0, sy + 2.5)],
        (hip[0] + 7.0, hip[1] - 1.5),
    )

    z_pos = None if frame_idx == 0 else (106, int(gy - 18 - (frame_idx % 2) * 3))
    return DragonPose(
        hip=hip,
        waist=waist,
        chest=chest,
        neck_mid=neck_mid,
        head=head,
        head_angle=16.0,
        tail=tail,
        far_hind=far_hind,
        far_front=far_front,
        near_hind=near_hind,
        near_front=near_front,
        near_wing=near_wing,
        far_wing=far_wing,
        sleeping=True,
        sleep_z_pos=z_pos,
        wing_scallop=0.16,
    )


def build_snowman_pose(frame_idx: int) -> DragonPose:
    """
    4-frame siklus Wild Wyrm membentuk & menepuk salju untuk Snowman:
      0: Membungkuk mantap, kedua cakar depan terangkat siap menepuk gumpalan salju
      1: Cakar depan menekan/mendorong kuat ke depan-bawah dengan percikan salju
      2: Cakar depan naik menepuk bagian atas torso/kepala snowman, sayap seimbang
      3: Merapikan & memadatkan salju sambil moncong bersalju mengangguk gembira
    """
    gy = float(ANCHOR_Y - 2)
    body_dy = (1.5, 2.2, 0.2, 1.0)[frame_idx]
    wing_lift = (2.0, 4.0, 5.5, 2.5)[frame_idx]
    wing_spread = (1.0, 1.8, 2.4, 1.2)[frame_idx]
    tail_lift = (1.8, -1.2, 2.4, 0.5)[frame_idx]
    head_dx = (9.0, 12.5, 8.5, 10.5)[frame_idx]
    head_dy = (8.5, 11.0, 4.5, 7.5)[frame_idx]
    head_ang = (24.0, 30.0, 16.0, 22.0)[frame_idx]

    hip = (50.0, 44.5 + body_dy)
    waist = (62.0, 45.2 + body_dy)
    chest = (74.5, 42.5 + body_dy)
    neck_mid = (84.0 + head_dx * 0.45, 34.0 + body_dy * 0.6 + head_dy * 0.55)
    head = (91.5 + head_dx, 25.0 + body_dy * 0.5 + head_dy)

    tail = [
        (15.0, 38.0 + tail_lift),
        (20.0, 50.5 + tail_lift * 0.5),
        (30.5, 53.5 + body_dy * 0.4),
        (41.0, 49.5 + body_dy * 0.7),
    ]

    # Kedua kaki belakang menjejak kokoh menahan dorongan badan ke depan
    far_hind = (
        (hip[0] + 5.0, hip[1] + 1.5),
        (hip[0] + 8.5, hip[1] + 8.5),
        (hip[0] + 1.0, hip[1] + 15.0),
        (hip[0] + 4.0, gy - 0.5),
    )
    near_hind = (
        (hip[0] - 1.5, hip[1] + 2.0),
        (hip[0] + 1.5, hip[1] + 9.2),
        (hip[0] - 6.0, hip[1] + 15.5),
        (hip[0] - 4.0, gy),
    )

    # Kaki depan artikulasi penuh menjulur & menepuk salju bergantian!
    nf_reach = [(18.0, 49.5), (24.5, 54.0), (21.5, 43.0), (20.5, 51.0)][frame_idx]
    ff_reach = [(23.0, 54.0), (19.5, 47.0), (24.0, 51.0), (22.0, 46.5)][frame_idx]

    nf_root = (chest[0] + 1.0, chest[1] + 2.5)
    nf_tip = (chest[0] + nf_reach[0], nf_reach[1])
    near_front = (
        nf_root,
        (nf_root[0] + 5.5, nf_root[1] + 4.0),
        (nf_tip[0] - 5.0, nf_tip[1] - 2.0),
        nf_tip,
    )

    ff_root = (chest[0] + 5.0, chest[1] + 1.5)
    ff_tip = (chest[0] + ff_reach[0], ff_reach[1])
    far_front = (
        ff_root,
        (ff_root[0] + 5.0, ff_root[1] + 3.5),
        (ff_tip[0] - 4.5, ff_tip[1] - 1.5),
        ff_tip,
    )

    return DragonPose(
        hip=hip,
        waist=waist,
        chest=chest,
        neck_mid=neck_mid,
        head=head,
        head_angle=head_ang,
        tail=tail,
        far_hind=far_hind,
        far_front=far_front,
        near_hind=near_hind,
        near_front=near_front,
        near_wing=standard_folded_near_wing(chest, hip, lift_y=wing_lift, spread=wing_spread),
        far_wing=standard_folded_far_wing(chest, hip, lift_y=wing_lift * 0.8),
        jaw_open=0.18 if frame_idx in (1, 2) else 0.0,
        snow_stage=frame_idx + 1,
        happy_eyes=True,
    )


def render_pose(pose: DragonPose) -> Image.Image:
    canvas = new_canvas(FRAME_W, FRAME_H)
    fire_glow = 0.0 if pose.fire_stage == 0 else (0.35 if pose.fire_stage == 1 else (0.75 if pose.fire_stage == 2 else 1.0))

    draw_wing(canvas, *pose.far_wing, is_far=True, scallop=pose.wing_scallop, show_thumb_claw=not pose.sleeping)
    draw_leg(canvas, *pose.far_hind, is_far=True, is_hind=True, tucked=pose.legs_tucked)
    draw_leg(canvas, *pose.far_front, is_far=True, is_hind=False, tucked=pose.legs_tucked)
    draw_tail_and_body(
        canvas, pose.tail, pose.hip, pose.waist, pose.chest, pose.neck_mid, pose.head, fire_glow=fire_glow
    )
    mouth_origin = draw_dragon_head(
        canvas,
        pose.head,
        pose.head_angle,
        jaw_open=pose.jaw_open,
        sleeping=pose.sleeping,
        fire_glow=fire_glow,
        happy_eyes=pose.happy_eyes,
    )
    draw_leg(canvas, *pose.near_hind, is_far=False, is_hind=True, tucked=pose.legs_tucked)
    draw_leg(canvas, *pose.near_front, is_far=False, is_hind=False, tucked=pose.legs_tucked)
    draw_wing(canvas, *pose.near_wing, is_far=False, scallop=pose.wing_scallop, show_thumb_claw=not pose.sleeping)

    if pose.fire_stage > 0:
        draw_fire_breath(canvas, mouth_origin, pose.fire_stage)
    if pose.eat_stage > 0:
        draw_eat_snack(canvas, mouth_origin, pose.eat_stage)
    if pose.tug_stage > 0:
        draw_tug_sparks(canvas, mouth_origin, pose.tug_stage)
    if pose.nuzzle_stage > 0:
        draw_ember_heart(canvas, mouth_origin, pose.nuzzle_stage)
    if pose.snow_stage > 0:
        draw_snowman_sculpt(canvas, pose.near_front[3], mouth_origin, pose.snow_stage)
    if pose.sleep_z_pos is not None:
        draw_sleep_z(canvas, pose.sleep_z_pos[0], pose.sleep_z_pos[1])

    im = Image.new("RGBA", (FRAME_W, FRAME_H), (0, 0, 0, 0))
    px = im.load()
    for y in range(FRAME_H):
        row = canvas[y]
        for x in range(FRAME_W):
            k = row[x]
            if k is not None:
                px[x, y] = PALETTE[k]
    return im


def build_all_poses() -> List[Tuple[str, float, bool, List[DragonPose]]]:
    idle_poses = [
        build_standing_pose(head_dx=0.0, head_dy=0.0, head_ang=10.0, body_dy=0.0, wing_lift=0.0, tail_lift=0.0),
        build_standing_pose(head_dx=4.5, head_dy=6.5, head_ang=24.0, body_dy=1.2, wing_lift=-1.5, tail_lift=1.8),
        build_standing_pose(head_dx=6.0, head_dy=10.0, head_ang=32.0, body_dy=2.2, wing_lift=-4.2, wing_spread=-1.2, tail_lift=2.5),
        build_standing_pose(head_dx=-1.0, head_dy=-1.5, head_ang=4.0, body_dy=-0.8, wing_lift=2.0, wing_spread=0.8, tail_lift=-1.8),
    ]

    walk_poses = [
        build_standing_pose(
            head_dx=2.0, head_dy=3.0 + math.sin(i * math.pi * 0.5) * 1.4, head_ang=14.0,
            body_dy=math.sin(i * math.pi * 0.5) * 1.4,
            wing_lift=math.cos(i * math.pi * 0.5) * 1.8,
            tail_lift=math.sin(i * math.pi * 0.5) * 2.2,
            leg_phase=(
                i * math.pi * 0.5,
                i * math.pi * 0.5 + math.pi,
                i * math.pi * 0.5 + math.pi,
                i * math.pi * 0.5,
            ),
            trot=False,
        )
        for i in range(4)
    ]

    jump_poses = [
        build_standing_pose(
            head_dx=4.0, head_dy=1.5 - math.cos(i * math.pi * 0.5) * 2.4, head_ang=10.0,
            body_dy=-1.5 - math.cos(i * math.pi * 0.5) * 2.4,
            wing_lift=4.0 + math.sin(i * math.pi * 0.5) * 3.5,
            wing_spread=2.0,
            tail_lift=-2.0 + math.cos(i * math.pi * 0.5) * 3.0,
            leg_phase=(
                i * math.pi * 0.5,
                i * math.pi * 0.5 + math.pi * 0.85,
                i * math.pi * 0.5 + math.pi * 0.35,
                i * math.pi * 0.5 + math.pi * 1.2,
            ),
            trot=True,
        )
        for i in range(4)
    ]

    fly_poses = [build_fly_pose(i) for i in range(4)]

    special_poses = [
        build_standing_pose(head_dx=-3.5, head_dy=-2.0, head_ang=-4.0, body_dy=-0.5, wing_lift=3.0, jaw_open=0.12, fire_stage=0),
        build_standing_pose(head_dx=2.0, head_dy=1.0, head_ang=8.0, body_dy=0.5, wing_lift=4.5, wing_spread=1.5, jaw_open=0.85, fire_stage=1),
        build_standing_pose(head_dx=4.5, head_dy=3.5, head_ang=14.0, body_dy=1.0, wing_lift=5.5, wing_spread=2.0, jaw_open=1.0, fire_stage=2),
        build_standing_pose(head_dx=5.5, head_dy=4.0, head_ang=12.0, body_dy=1.2, wing_lift=6.5, wing_spread=2.5, jaw_open=1.0, fire_stage=3),
    ]

    sleep_poses = [build_sleep_pose(i) for i in range(4)]

    eat_poses = [
        build_standing_pose(
            head_dx=14.0, head_dy=17.0, head_ang=38.0, body_dy=2.2, wing_lift=-1.0, tail_lift=1.5, jaw_open=0.65, eat_stage=1
        ),
        build_standing_pose(
            head_dx=15.0, head_dy=19.0, head_ang=42.0, body_dy=2.5, wing_lift=-2.0, tail_lift=2.5, jaw_open=0.15, eat_stage=2, happy_eyes=True
        ),
        build_standing_pose(
            head_dx=8.0, head_dy=10.0, head_ang=22.0, body_dy=1.2, wing_lift=0.5, tail_lift=-1.0, jaw_open=0.42, eat_stage=3, happy_eyes=True
        ),
        build_standing_pose(
            head_dx=4.0, head_dy=6.0, head_ang=14.0, body_dy=0.6, wing_lift=1.8, tail_lift=0.8, jaw_open=0.0, eat_stage=4, happy_eyes=True
        ),
    ]

    mischief_poses = [
        build_standing_pose(
            head_dx=11.0, head_dy=7.0, head_ang=20.0, body_dy=1.6, wing_lift=4.0, wing_spread=2.2, tail_lift=2.0, jaw_open=0.55, tug_stage=1
        ),
        build_standing_pose(
            head_dx=9.0, head_dy=6.5, head_ang=15.0, body_dy=1.2, wing_lift=5.5, wing_spread=2.8, tail_lift=2.6, jaw_open=0.0, tug_stage=2
        ),
        build_standing_pose(
            head_dx=-3.5, head_dy=3.0, head_ang=4.0, body_dy=0.8, wing_lift=6.5, wing_spread=3.0, tail_lift=-1.8, jaw_open=0.0, tug_stage=3
        ),
        build_standing_pose(
            head_dx=2.0, head_dy=5.0, head_ang=10.0, body_dy=1.4, wing_lift=4.8, wing_spread=2.4, tail_lift=1.0, jaw_open=0.0, tug_stage=4
        ),
    ]

    affection_poses = [
        build_standing_pose(
            head_dx=6.5, head_dy=9.0, head_ang=22.0, body_dy=1.0, wing_lift=-1.2, tail_lift=1.6, jaw_open=0.0, happy_eyes=True, nuzzle_stage=1
        ),
        build_standing_pose(
            head_dx=10.0, head_dy=11.0, head_ang=26.0, body_dy=1.5, wing_lift=-1.8, tail_lift=2.2, jaw_open=0.0, happy_eyes=True, nuzzle_stage=2
        ),
        build_standing_pose(
            head_dx=8.0, head_dy=8.5, head_ang=20.0, body_dy=0.9, wing_lift=-0.6, tail_lift=-0.8, jaw_open=0.0, happy_eyes=True, nuzzle_stage=3
        ),
        build_standing_pose(
            head_dx=9.5, head_dy=10.5, head_ang=25.0, body_dy=1.3, wing_lift=-1.4, tail_lift=1.5, jaw_open=0.0, happy_eyes=True, nuzzle_stage=4
        ),
    ]

    build_snowman_poses = [build_snowman_pose(i) for i in range(4)]

    return [
        ("idle", 4.5, True, idle_poses),
        ("walk", 8.0, True, walk_poses),
        ("jump", 9.0, False, jump_poses),
        ("fly", 9.5, True, fly_poses),
        ("special", 6.5, False, special_poses),
        ("sleep", 3.0, True, sleep_poses),
        ("eat", 5.5, True, eat_poses),
        ("mischief", 9.0, True, mischief_poses),
        ("affection", 6.0, True, affection_poses),
        ("build_snowman", 7.0, True, build_snowman_poses),
    ]


def build_native_icon() -> Image.Image:
    """Render ikon portrait 48x48 murni pada grid piksel 1:1 (tanpa resize buram/terdistorsi!)."""
    c = new_canvas(48, 48)
    # Potret heraldik Wild Wyrm: sayap terentang + leher gagah + kepala bertanduk menghadap kanan
    draw_wing(
        c,
        shoulder=(18.0, 29.0),
        elbow=(14.0, 20.0),
        wrist=(10.0, 12.0),
        finger_tips=[(2.0, 24.0), (5.0, 32.0), (11.0, 34.0), (16.0, 33.0)],
        trailing_attach=(17.0, 35.0),
        is_far=False,
        scallop=0.22,
        show_thumb_claw=True,
    )
    neck_pts = sample_polyline([(14.0, 44.0), (20.0, 36.0), (25.0, 28.0), (29.0, 21.0)], steps_per_seg=8)
    neck_r = [7.8 - 2.6 * (i / max(1, len(neck_pts) - 1)) for i in range(len(neck_pts))]
    body_layer = new_canvas(48, 48)
    draw_shaded_tube(
        body_layer,
        neck_pts,
        neck_r,
        ("g0", "g1", "g2", "g3", "g4"),
        scale_pattern=True,
        belly_ramp=("b0", "b1", "b2", "b3"),
        belly_start_t=0.05,
        belly_end_t=0.95,
        belly_ratio=0.48,
    )
    draw_dorsal_spines(body_layer, neck_pts, neck_r, 0.15, 0.88, spacing=4.2, spike_len=2.8)
    composite(c, outline_layer(body_layer, "k"))
    draw_dragon_head(c, (31.0, 20.0), head_angle_deg=10.0, jaw_open=0.0, sleeping=False, fire_glow=0.0)

    im = Image.new("RGBA", (48, 48), (0, 0, 0, 0))
    px = im.load()
    for y in range(48):
        for x in range(48):
            k = c[y][x]
            if k is not None:
                px[x, y] = PALETTE[k]
    return im


def build_json(clips: List[Tuple[str, float, bool, List[DragonPose]]]) -> dict:
    animations = {}
    idx = 0
    for clip_name, fps, loop, _ in clips:
        dur = int(round(1000.0 / fps))
        animations[clip_name] = {
            "frames": [idx, idx + 1, idx + 2, idx + 3],
            "durationsMs": [dur, dur, dur, dur],
            "fps": fps,
            "loop": loop,
        }
        if clip_name == "jump":
            animations["run"] = {
                "frames": [idx, idx + 1, idx + 2, idx + 3],
                "durationsMs": [95, 95, 95, 95],
                "fps": 10.5,
                "loop": True,
            }
        idx += 4
    return {
        "schemaVersion": 1,
        "id": "wild_dragon",
        "image": "body_sheet.png",
        "frameWidth": FRAME_W,
        "frameHeight": FRAME_H,
        "columns": COLS,
        "anchor": {"x": ANCHOR_X, "y": ANCHOR_Y},
        "animations": animations,
        "wearables": [],
    }


def main() -> None:
    OUT_CHAR_DIR.mkdir(parents=True, exist_ok=True)
    OUT_ART_DIR.mkdir(parents=True, exist_ok=True)

    clips = build_all_poses()
    sheet = Image.new("RGBA", (FRAME_W * COLS, FRAME_H * ROWS), (0, 0, 0, 0))
    frames: List[Tuple[str, Image.Image]] = []

    frame_num = 0
    for clip_name, _fps, _loop, poses in clips:
        for pose in poses:
            fim = render_pose(pose)
            col = frame_num % COLS
            row = frame_num // COLS
            sheet.alpha_composite(fim, (col * FRAME_W, row * FRAME_H))
            frames.append((clip_name, fim))
            frame_num += 1

    sheet_path = OUT_CHAR_DIR / "body_sheet.png"
    sheet.save(sheet_path, optimize=True)

    icon = build_native_icon()
    icon_path = OUT_CHAR_DIR / "icon.png"
    icon.save(icon_path, optimize=True)

    json_path = OUT_CHAR_DIR / "wild_dragon.json"
    json_path.write_text(json.dumps(build_json(clips), indent=2) + "\n", encoding="utf-8")

    # Preview 2x semua 40 frame (10 baris)
    scale_show = 2
    pad = 8
    label_h = 18
    cell_w = FRAME_W * scale_show
    cell_h = FRAME_H * scale_show
    show_w = pad + 4 * (cell_w + pad)
    show_h = pad + 10 * (label_h + cell_h + pad)
    showcase = Image.new("RGBA", (show_w, show_h), (24, 20, 34, 255))
    draw = ImageDraw.Draw(showcase)

    clip_titles = [
        "1. IDLE / ALERT",
        "2. WALK / ROAM",
        "3. JUMP / TAKEOFF TROT",
        "4. FLY / SOARING GLIDE",
        "5. SPECIAL / FIRE BREATH",
        "6. SLEEP / RESTING",
        "7. EAT / MORNING MEAL",
        "8. MISCHIEF / WING BITE & TUG",
        "9. AFFECTION / WARM NUZZLE",
        "10. BUILD SNOWMAN / PAW SCULPT",
    ]
    for ci in range(10):
        ry = pad + ci * (label_h + cell_h + pad)
        draw.text((pad, ry + 2), clip_titles[ci], fill=(235, 205, 130, 255))
        for fi in range(4):
            rx = pad + fi * (cell_w + pad)
            draw.rectangle(
                [rx, ry + label_h, rx + cell_w - 1, ry + label_h + cell_h - 1],
                fill=(38, 34, 52, 255),
                outline=(66, 58, 92, 255),
            )
            gy = ry + label_h + ANCHOR_Y * scale_show
            draw.line([(rx + 1, gy), (rx + cell_w - 2, gy)], fill=(74, 118, 86, 140))
            _, fim = frames[ci * 4 + fi]
            up = fim.resize((cell_w, cell_h), Image.Resampling.NEAREST)
            showcase.alpha_composite(up, (rx, ry + label_h))

    showcase_path = OUT_ART_DIR / "wild_dragon_showcase.png"
    showcase.save(showcase_path, optimize=True)

    # Preview strip 4x khusus 4 frame makan (frames 24..27)
    eat_scale = 3
    ew = pad + 4 * (FRAME_W * eat_scale + pad)
    eh = pad + label_h + FRAME_H * eat_scale + pad
    eat_strip = Image.new("RGBA", (ew, eh), (24, 20, 34, 255))
    edraw = ImageDraw.Draw(eat_strip)
    edraw.text((pad, pad + 2), "WILD WYRM (wild_dragon) - EAT (frames 24..27)", fill=(235, 205, 130, 255))
    for fi in range(4):
        rx = pad + fi * (FRAME_W * eat_scale + pad)
        ry = pad + label_h
        edraw.rectangle(
            [rx, ry, rx + FRAME_W * eat_scale - 1, ry + FRAME_H * eat_scale - 1],
            fill=(38, 34, 52, 255),
            outline=(66, 58, 92, 255),
        )
        gy = ry + ANCHOR_Y * eat_scale
        edraw.line([(rx + 1, gy), (rx + FRAME_W * eat_scale - 2, gy)], fill=(74, 118, 86, 140))
        up = frames[24 + fi][1].resize((FRAME_W * eat_scale, FRAME_H * eat_scale), Image.Resampling.NEAREST)
        eat_strip.alpha_composite(up, (rx, ry))
    (OUT_ART_DIR / "wild_dragon_eat_preview.png").write_bytes(b"")
    eat_strip.save(OUT_ART_DIR / "wild_dragon_eat_preview.png", optimize=True)

    # Preview 3x khusus interaksi hidup (mischief 28..31 & affection 32..35)
    lv_scale = 3
    lw = pad + 4 * (FRAME_W * lv_scale + pad)
    lh = pad + 2 * (label_h + FRAME_H * lv_scale + pad)
    lv_strip = Image.new("RGBA", (lw, lh), (24, 20, 34, 255))
    ldraw = ImageDraw.Draw(lv_strip)
    for row_idx, (title, start_idx, border_col) in enumerate([
        ("WILD WYRM - MISCHIEF (WING BITE & TUG, 28..31)", 28, (210, 120, 72, 255)),
        ("WILD WYRM - AFFECTION (WARM NUZZLE, 32..35)", 32, (120, 210, 150, 255)),
    ]):
        ry = pad + row_idx * (label_h + FRAME_H * lv_scale + pad)
        ldraw.text((pad, ry + 2), title, fill=(235, 205, 130, 255))
        for fi in range(4):
            rx = pad + fi * (FRAME_W * lv_scale + pad)
            ldraw.rectangle(
                [rx, ry + label_h, rx + FRAME_W * lv_scale - 1, ry + label_h + FRAME_H * lv_scale - 1],
                fill=(38, 34, 52, 255),
                outline=border_col,
            )
            gy = ry + label_h + ANCHOR_Y * lv_scale
            ldraw.line([(rx + 1, gy), (rx + FRAME_W * lv_scale - 2, gy)], fill=(74, 118, 86, 140))
            up = frames[start_idx + fi][1].resize((FRAME_W * lv_scale, FRAME_H * lv_scale), Image.Resampling.NEAREST)
            lv_strip.alpha_composite(up, (rx, ry + label_h))
    lv_strip.save(OUT_ART_DIR / "wild_dragon_living_preview.png", optimize=True)

    # Preview 3x khusus build_snowman (frames 36..39)
    sn_scale = 3
    snw = pad + 4 * (FRAME_W * sn_scale + pad)
    snh = pad + label_h + FRAME_H * sn_scale + pad
    sn_strip = Image.new("RGBA", (snw, snh), (18, 24, 40, 255))
    sndraw = ImageDraw.Draw(sn_strip)
    sndraw.text((pad, pad + 2), "WILD WYRM (wild_dragon) - BUILD SNOWMAN (frames 36..39)", fill=(192, 232, 255, 255))
    for fi in range(4):
        rx = pad + fi * (FRAME_W * sn_scale + pad)
        ry = pad + label_h
        sndraw.rectangle(
            [rx, ry, rx + FRAME_W * sn_scale - 1, ry + FRAME_H * sn_scale - 1],
            fill=(30, 40, 62, 255),
            outline=(116, 178, 224, 255),
        )
        gy = ry + ANCHOR_Y * sn_scale
        sndraw.line([(rx + 1, gy), (rx + FRAME_W * sn_scale - 2, gy)], fill=(214, 238, 255, 160))
        up = frames[36 + fi][1].resize((FRAME_W * sn_scale, FRAME_H * sn_scale), Image.Resampling.NEAREST)
        sn_strip.alpha_composite(up, (rx, ry))
    sn_strip.save(OUT_ART_DIR / "wild_dragon_snowman_preview.png", optimize=True)

    # Closeup 4x (Idle #0, Fly #0 downstroke, Fly #2 upstroke, Breath #3)
    close_scale = 4
    close_w = FRAME_W * close_scale + 32
    close_h = FRAME_H * close_scale * 4 + 80
    closeup = Image.new("RGBA", (close_w, close_h), (28, 24, 40, 255))
    cdraw = ImageDraw.Draw(closeup)
    for idx_i, (lbl, fidx) in enumerate([
        ("IDLE #0 (FROM SCRATCH)", 0),
        ("FLY #0 DOWNSTROKE", 12),
        ("FLY #2 UPSTROKE", 14),
        ("BREATH #3 (FROM SCRATCH)", 19),
    ]):
        oy = 16 + idx_i * (FRAME_H * close_scale + 16)
        cdraw.text((16, oy - 12), lbl, fill=(240, 214, 136, 255))
        up = frames[fidx][1].resize((FRAME_W * close_scale, FRAME_H * close_scale), Image.Resampling.NEAREST)
        closeup.alpha_composite(up, (16, oy))
    closeup_path = OUT_ART_DIR / "wild_dragon_closeup.png"
    closeup.save(closeup_path, optimize=True)

    unique_colors = set()
    spx = sheet.load()
    opaque_count = 0
    semi_alpha = 0
    for y in range(sheet.height):
        for x in range(sheet.width):
            r, g, b, a = spx[x, y]
            if a == 255:
                opaque_count += 1
                unique_colors.add((r, g, b))
            elif a > 0:
                semi_alpha += 1

    print(f"Generated FROM SCRATCH v2: {sheet_path} ({sheet.size})")
    print(f"Generated FROM SCRATCH v2: {icon_path} ({icon.size})")
    print(f"QA: opaque_px={opaque_count}, semi_alpha_px={semi_alpha}, unique_palette_colors={len(unique_colors)}")


if __name__ == "__main__":
    main()
