#!/usr/bin/env python3
"""Master 16-bit Pixel-Art Sculpting Engine untuk 3 Colossal Lake Bosses (SAGA & MYTHIC):

1. props/umibozu_boss (320x176, 4x2 = 1280x352, anchor 160,158) — SAGA (0.01%):
   - Ukiyo-e / Castlevania Abyssal Storm-Monk Colossus: siluet asimetris menjulang dibalut jubah
     badai koyak bergerigi, kepala gundul tirus ber-rim cahaya bulan, mata celah emas tajam
     menghipnotis (tanpa mulut kartun!), tasbih juzu besar berliontin segel ofuda jade, tangan
     cakar kiri menggapai langit & tangan kanan menghempas ombak Great Wave, serta 5 api Hitodama!
2. props/hydra_boss (320x160, 4x2 = 1280x320, anchor 160,144) — SAGA (0.01%):
   - 5-Headed Primordial Sea Hydra (SNES FFVI / Castlevania boss tier): 2 kepala belakang berpalet
     bayangan dalam + 3 kepala depan hidup dengan pose & sudut unik (kepala Alpha tengah terbesar
     bermahkota tanduk kembar & sirip kerah lebar), leher bersisik berlian kontinu + pelat perut
     bersegmen (nol silinder/sosis!), dan semburan lidah api racun neon-emerald saat thrash!
3. props/leviathan_boss (320x144, 4x2 = 1280x288, anchor 160,128) — MYTHIC (0.04%):
   - Primordial Volcanic Sea-Dragon Sovereign: tubuh naga laut S-curve bersisik obsidian-crimson
     dengan retakan magma emas, sirip layar berselaput bergerigi kontinu, kepala naga bersudut
     tajam (tanduk melengkung beralur, sirip pipi, janggut api, mata celah emas), ekor sabit-layar
     megah di kanan, dan semburan napas api vulkanik pekat saat thrash!

Teknik craft (`pixel-art`, `pixel-art-sprites`, `create-game-assets`):
- Per-part layered outlining (`layer -> outline_canvas -> composite`) agar setiap lipatan, kepala,
  cakar, & sirip tumpang tindih memiliki separasi kedalaman 2.5D setajam `kraken_boss`!
- Unified polygon rasterizer + continuous normal-shaded ribbon tubes + 2x2 Bayer dithering +
  diamond scale clusters (NOL balloon/sausage pillow-shading!).
- Palet <= 32 warna per aset, hue-shifted, outline kanonik 1 px #120D18 ('k'), alpha biner 0/255.
"""

from __future__ import annotations

import json
import math
from pathlib import Path
from typing import Callable, Optional

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
PROPS_DIR = ROOT / "app" / "src" / "main" / "assets" / "props"

Rgba = tuple[int, int, int, int]
Canvas = list[list[Optional[str]]]
Pt = tuple[float, float]

BAYER_2X2 = ((0.0, 0.5), (0.75, 0.25))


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
            v = srow[x]
            if v is not None:
                drow[x] = v


def clip_below_y(layer: Canvas, max_y: int) -> None:
    for y in range(max(0, max_y + 1), len(layer)):
        row = layer[y]
        for x in range(len(row)):
            row[x] = None


def outline_canvas(layer: Canvas, col: str = "k") -> Canvas:
    h = len(layer)
    w = len(layer[0])
    out = [row[:] for row in layer]
    for y in range(1, h - 1):
        row = layer[y]
        up = layer[y - 1]
        dn = layer[y + 1]
        orow = out[y]
        for x in range(1, w - 1):
            if row[x] is not None:
                continue
            if (
                (row[x - 1] is not None and row[x - 1] != col)
                or (row[x + 1] is not None and row[x + 1] != col)
                or (up[x] is not None and up[x] != col)
                or (dn[x] is not None and dn[x] != col)
            ):
                orow[x] = col
    return out


def commit_layer(target: Canvas, layer: Canvas, max_y: Optional[int] = None, outline_col: str = "k") -> None:
    if max_y is not None:
        clip_below_y(layer, max_y)
    composite(target, outline_canvas(layer, outline_col))


def sample_cubic(p0: Pt, p1: Pt, p2: Pt, p3: Pt, steps: int = 40) -> list[Pt]:
    pts: list[Pt] = []
    for i in range(steps + 1):
        t = i / float(steps)
        u = 1.0 - t
        x = u**3 * p0[0] + 3 * u**2 * t * p1[0] + 3 * u * t**2 * p2[0] + t**3 * p3[0]
        y = u**3 * p0[1] + 3 * u**2 * t * p1[1] + 3 * u * t**2 * p2[1] + t**3 * p3[1]
        pts.append((x, y))
    return pts


def pick_dithered(val: float, ramp: tuple[str, ...], x: int, y: int, strength: float = 0.28) -> str:
    n = len(ramp)
    if n == 1:
        return ramp[0]
    b = (BAYER_2X2[y & 1][x & 1] - 0.375) * strength
    pos = max(0.0, min(0.9999, val)) * (n - 1) + b
    idx = max(0, min(n - 1, int(round(pos))))
    return ramp[idx]


def fill_polygon_shaded(
    layer: Canvas,
    poly: list[Pt],
    ramp: tuple[str, ...],
    light_dir: tuple[float, float] = (-0.65, -0.76),
    dither: float = 0.25,
    rim_col: Optional[str] = None,
    rim_dir: tuple[float, float] = (-1.0, -1.0),
) -> None:
    """Meraster poligon bersudut tajam dengan pencahayaan terarah menyatu (tanpa pillow-shading!)."""
    if len(poly) < 3:
        return
    h = len(layer)
    w = len(layer[0])
    xs = [p[0] for p in poly]
    ys = [p[1] for p in poly]
    min_x = max(1, int(math.floor(min(xs))))
    max_x = min(w - 2, int(math.ceil(max(xs))))
    min_y = max(1, int(math.floor(min(ys))))
    max_y = min(h - 2, int(math.ceil(max(ys))))
    if max_x < min_x or max_y < min_y:
        return

    cx = (min(xs) + max(xs)) * 0.5
    cy = (min(ys) + max(ys)) * 0.5
    span_x = max(1.0, (max(xs) - min(xs)) * 0.5)
    span_y = max(1.0, (max(ys) - min(ys)) * 0.5)
    lx, ly = light_dir
    n_pts = len(poly)

    filled_rows: dict[int, list[tuple[int, int]]] = {}
    for y in range(min_y, max_y + 1):
        py = y + 0.5
        nodes: list[float] = []
        for i in range(n_pts):
            x0, y0 = poly[i]
            x1, y1 = poly[(i + 1) % n_pts]
            if (y0 <= py < y1) or (y1 <= py < y0):
                nodes.append(x0 + (py - y0) * (x1 - x0) / (y1 - y0))
        if len(nodes) < 2:
            continue
        nodes.sort()
        spans: list[tuple[int, int]] = []
        for k in range(0, len(nodes) - 1, 2):
            sx0 = max(min_x, int(math.ceil(nodes[k])))
            sx1 = min(max_x, int(math.floor(nodes[k + 1])))
            if sx1 >= sx0:
                spans.append((sx0, sx1))
                for x in range(sx0, sx1 + 1):
                    nx = (x - cx) / span_x
                    ny = (y - cy) / span_y
                    # Pencahayaan directional menyatu + sedikit cekungan volume tepi
                    lit = 0.52 + 0.44 * (nx * lx + ny * ly)
                    layer[y][x] = pick_dithered(lit, ramp, x, y, strength=dither)
        if spans:
            filled_rows[y] = spans

    if rim_col is not None:
        rdx, rdy = rim_dir
        for y, spans in filled_rows.items():
            for sx0, sx1 in spans:
                for x in (sx0, sx0 + 1) if rdx < 0 else (sx1, sx1 - 1):
                    if sx0 <= x <= sx1:
                        # Hanya beri rim pada sisi luar yang menghadap cahaya
                        if (rdx < 0 and x == sx0) or (rdx > 0 and x == sx1):
                            if (rdy < 0 and y < cy + span_y * 0.35) or (rdy >= 0):
                                layer[y][x] = rim_col


def fill_line_thick(layer: Canvas, p0: Pt, p1: Pt, col: str, radius: float = 0.8) -> None:
    dx = p1[0] - p0[0]
    dy = p1[1] - p0[1]
    steps = max(1, int(math.ceil(math.hypot(dx, dy) * 2.0)))
    r2 = radius * radius
    ir = int(math.ceil(radius))
    for i in range(steps + 1):
        t = i / float(steps)
        px = p0[0] + dx * t
        py = p0[1] + dy * t
        ix, iy = int(round(px)), int(round(py))
        if radius <= 0.75:
            put(layer, ix, iy, col)
        else:
            for oy in range(-ir, ir + 1):
                for ox in range(-ir, ir + 1):
                    if ox * ox + oy * oy <= r2:
                        put(layer, ix + ox, iy + oy, col)


def draw_sculpted_ribbon(
    layer: Canvas,
    pts: list[Pt],
    radius_fn: Callable[[float], float],
    body_ramp: tuple[str, ...],
    belly_ramp: Optional[tuple[str, ...]] = None,
    belly_side: float = 1.0,
    scale_mode: str = "smooth",  # "smooth" | "diamond" | "volcanic"
    light_dir: tuple[float, float] = (-0.58, -0.81),
    glow_col: Optional[str] = None,
    scute_step: int = 4,
) -> None:
    """Merender leher / tubuh / ekor naga sebagai PITA KONTINU bernormal mulus —
    NOL jejak lingkaran/sosis! Dilengkapi pola sisik berlian & pelat perut bersegmen.
    """
    n = len(pts)
    if n < 2:
        return
    h = len(layer)
    w = len(layer[0])

    # Hitung tangent, normal, radius & panjang busur kumulatif di setiap titik spine
    normals: list[Pt] = []
    radii: list[float] = []
    arcs: list[float] = [0.0]
    for i in range(n):
        p_prev = pts[max(0, i - 1)]
        p_next = pts[min(n - 1, i + 1)]
        tx = p_next[0] - p_prev[0]
        ty = p_next[1] - p_prev[1]
        ln = max(1e-4, math.hypot(tx, ty))
        normals.append((-ty / ln, tx / ln))
        t = i / float(n - 1)
        radii.append(max(1.0, radius_fn(t)))
        if i > 0:
            arcs.append(arcs[-1] + math.hypot(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1]))

    # Bangun poligon kiri + kanan untuk pembungkus rapat, lalu raster segmen per quad
    lx, ly = light_dir
    for i in range(n - 1):
        p0, p1 = pts[i], pts[i + 1]
        n0, n1 = normals[i], normals[i + 1]
        r0, r1 = radii[i], radii[i + 1]
        a0, a1 = arcs[i], arcs[i + 1]
        # Bounding box quad yang menutupi segmen + 1px overlap anti-celah
        q = [
            (p0[0] - n0[0] * (r0 + 0.6), p0[1] - n0[1] * (r0 + 0.6)),
            (p0[0] + n0[0] * (r0 + 0.6), p0[1] + n0[1] * (r0 + 0.6)),
            (p1[0] + n1[0] * (r1 + 0.6), p1[1] + n1[1] * (r1 + 0.6)),
            (p1[0] - n1[0] * (r1 + 0.6), p1[1] - n1[1] * (r1 + 0.6)),
        ]
        min_x = max(1, int(math.floor(min(v[0] for v in q))))
        max_x = min(w - 2, int(math.ceil(max(v[0] for v in q))))
        min_y = max(1, int(math.floor(min(v[1] for v in q))))
        max_y = min(h - 2, int(math.ceil(max(v[1] for v in q))))

        seg_dx = p1[0] - p0[0]
        seg_dy = p1[1] - p0[1]
        seg_len2 = max(1e-5, seg_dx * seg_dx + seg_dy * seg_dy)

        for y in range(min_y, max_y + 1):
            for x in range(min_x, max_x + 1):
                # Proyeksi ke segmen [0..1]
                vx = x - p0[0]
                vy = y - p0[1]
                f = (vx * seg_dx + vy * seg_dy) / seg_len2
                if f < -0.15 or f > 1.15:
                    continue
                fc = max(0.0, min(1.0, f))
                cx = p0[0] + seg_dx * fc
                cy = p0[1] + seg_dy * fc
                nx = n0[0] * (1.0 - fc) + n1[0] * fc
                ny = n0[1] * (1.0 - fc) + n1[1] * fc
                nln = max(1e-4, math.hypot(nx, ny))
                nx /= nln
                ny /= nln
                rad = r0 * (1.0 - fc) + r1 * fc
                signed_d = (x - cx) * nx + (y - cy) * ny
                u = signed_d / rad  # -1..+1 melintang tabung
                if abs(u) > 1.0:
                    continue

                arc = a0 + (a1 - a0) * fc
                # Normal permukaan 3D silinder sejati (HALUS KONTINU, bukan bola bertumpuk!)
                nz = math.sqrt(max(0.0, 1.0 - u * u))
                sx = nx * u
                sy = ny * u
                ndotl = max(0.0, sx * lx + sy * ly + nz * 0.62)

                # Pelat perut bersegmen (scutes) di sisi belly_side
                if belly_ramp is not None and u * belly_side > 0.36:
                    bu = (u * belly_side - 0.36) / 0.64  # 0..1 menuju tepi perut
                    # Garis sambungan pelat perut tajam setiap scute_step piksel
                    scute_pos = (arc % scute_step) / float(scute_step)
                    if scute_pos < 0.22:
                        layer[y][x] = belly_ramp[0]
                    elif u * belly_side < 0.46:
                        layer[y][x] = body_ramp[0]  # Garis pemisah gelap antara sisik punggung & perut!
                    else:
                        blit = max(0.0, min(1.0, ndotl * 0.85 + (1.0 - bu) * 0.25 + (0.14 if scute_pos > 0.72 else 0.0)))
                        layer[y][x] = pick_dithered(blit, belly_ramp, x, y, strength=0.22)
                    continue

                # Tekstur sisik berlian / retakan magma vulkanik yang rapi
                if scale_mode == "diamond":
                    # Pola sisik berlian diagonal berselang-seling per baris busur
                    row_idx = int(arc / 4.2)
                    col_pos = ((u * rad) + (2.1 if (row_idx & 1) else 0.0)) % 4.6
                    row_pos = arc % 4.2
                    # Tepi bawah-belakang tiap sisik lebih gelap; puncak tengah sedikit lebih terang
                    if row_pos < 0.9 or col_pos < 0.85:
                        ndotl = max(0.0, ndotl - 0.20)
                    elif 1.4 < row_pos < 2.8 and 1.4 < col_pos < 3.1:
                        ndotl = min(1.0, ndotl + 0.14)
                elif scale_mode == "volcanic":
                    row_idx = int(arc / 5.5)
                    col_pos = ((u * rad) + (2.6 if (row_idx & 1) else 0.0)) % 5.6
                    row_pos = arc % 5.5
                    # Pelat baja naga vulkanik dengan retakan magma menyala di celah tengah!
                    if glow_col is not None and abs(u) < 0.38 and row_pos < 1.05 and (row_idx % 2 == 0):
                        layer[y][x] = glow_col
                        continue
                    if row_pos < 1.05 or col_pos < 0.95:
                        ndotl = max(0.0, ndotl - 0.24)
                    elif 1.8 < row_pos < 3.8 and 1.6 < col_pos < 3.8:
                        ndotl = min(1.0, ndotl + 0.16)

                layer[y][x] = pick_dithered(ndotl, body_ramp, x, y, strength=0.26)


def draw_webbed_fin(
    layer: Canvas,
    pts: list[Pt],
    side: float,
    start_i: int,
    end_i: int,
    max_height: float,
    spine_count: int,
    web_ramp: tuple[str, ...],
    spine_col: str,
    tip_col: str,
    base_offset_fn: Callable[[float], float],
) -> None:
    """Merender sirip layar berselaput bergerigi (scalloped webbed dragon sail-fin) —
    selaput cekung terbentang mulus di antara duri-duri tajam!
    """
    n = len(pts)
    indices = [
        int(round(start_i + (end_i - start_i) * (k / float(max(1, spine_count - 1)))))
        for k in range(spine_count)
    ]
    base_pts: list[Pt] = []
    tip_pts: list[Pt] = []
    for k, idx in enumerate(indices):
        idx = max(1, min(n - 2, idx))
        p = pts[idx]
        p_prev = pts[idx - 1]
        p_next = pts[idx + 1]
        tx = p_next[0] - p_prev[0]
        ty = p_next[1] - p_prev[1]
        ln = max(1e-4, math.hypot(tx, ty))
        nx = (-ty / ln) * side
        ny = (tx / ln) * side
        t_all = idx / float(n - 1)
        u_fin = k / float(max(1, spine_count - 1))
        arch = math.sin(u_fin * math.pi)
        h_sp = max_height * (0.35 + 0.65 * arch)
        bo = base_offset_fn(t_all) * 0.72
        bx = p[0] + nx * bo
        by = p[1] + ny * bo
        # Sedikit condong ke belakang searah aliran air/angin
        tx_back = -(tx / ln) * (h_sp * 0.28)
        ty_back = -(ty / ln) * (h_sp * 0.28)
        ex = bx + nx * h_sp + tx_back
        ey = by + ny * h_sp + ty_back
        base_pts.append((bx, by))
        tip_pts.append((ex, ey))

    # Bangun poligon selaput cekung (scalloped curve antara tiap pasangan duri)
    for k in range(len(tip_pts) - 1):
        b0, b1 = base_pts[k], base_pts[k + 1]
        t0, t1 = tip_pts[k], tip_pts[k + 1]
        mid_b = ((b0[0] + b1[0]) * 0.5, (b0[1] + b1[1]) * 0.5)
        mid_t = ((t0[0] + t1[0]) * 0.5, (t0[1] + t1[1]) * 0.5)
        # Lekukan cekung ke dalam 28% di antara dua ujung duri
        dip = (mid_t[0] * 0.72 + mid_b[0] * 0.28, mid_t[1] * 0.72 + mid_b[1] * 0.28)
        poly = [b0, t0, dip, t1, b1]
        fill_polygon_shaded(layer, poly, web_ramp, light_dir=(-0.4, -0.9), dither=0.28)

    # Gambar tulang duri tajam di atas selaput + ujung menyala
    for b, t in zip(base_pts, tip_pts):
        fill_line_thick(layer, b, t, spine_col, radius=0.95)
        put(layer, int(round(t[0])), int(round(t[1])), tip_col)


def draw_organic_wave_foam(
    target: Canvas,
    w: int,
    base_y: int,
    phase: int,
    thrash: bool,
    cols: tuple[str, str, str, str] = ("w0", "w1", "w2", "w4"),
    x_margin: int = 12,
) -> None:
    """Menggambar buih ombak bergelembung organik ala `kraken_boss` (BUKAN pita lurus kaku!)."""
    layer = new_canvas(w, len(target))
    ang0 = phase * (math.pi * 0.5)
    amp = 4.6 if thrash else 2.5
    # 1. Poligon puncak ombak bergelembung tidak teratur
    top_pts: list[Pt] = []
    bot_pts: list[Pt] = []
    step = 6
    for x in range(x_margin, w - x_margin + 1, step):
        u = (x - x_margin) / float(w - 2 * x_margin)
        edge_taper = math.sin(u * math.pi) ** 0.35
        puff = (
            math.sin(u * math.pi * 7.0 + ang0) * amp
            + math.cos(u * math.pi * 13.0 - ang0 * 1.5) * (2.4 if thrash else 1.4)
        ) * edge_taper
        thick = (7.5 + abs(math.sin(u * math.pi * 5.0 + ang0)) * (4.5 if thrash else 2.2)) * edge_taper
        top_pts.append((float(x), base_y - 3.5 + puff - thick * 0.45))
        bot_pts.append((float(x), min(float(len(target) - 3), base_y + 5.5 + puff * 0.35 + thick * 0.45)))

    poly = top_pts + list(reversed(bot_pts))
    fill_polygon_shaded(layer, poly, (cols[0], cols[1], cols[2], cols[3]), light_dir=(0.0, -1.0), dither=0.22, rim_col=cols[3])

    # 2. Puncak gelembung busa putih & cipratan air kecil melompat di atas gelombang
    for k in range(1, len(top_pts) - 1, 2):
        tx, ty = top_pts[k]
        if (k + phase) % 3 == 0:
            puff_poly = [
                (tx - 5, ty + 2), (tx - 3, ty - 2.5), (tx + 1, ty - 3.2),
                (tx + 5, ty - 1), (tx + 4, ty + 3),
            ]
            fill_polygon_shaded(layer, puff_poly, (cols[1], cols[2], cols[3]), light_dir=(-0.3, -0.95), dither=0.15)
        if thrash and (k + phase) % 4 == 1:
            dx = int(round(tx + math.sin(ang0 + k) * 4))
            dy = int(round(ty - 6 - ((k * 3 + phase * 2) % 7)))
            put(layer, dx, dy, cols[3])
            put(layer, dx + 1, dy, cols[2])

    commit_layer(target, layer, outline_col="k")


def canvas_to_image(canvas: Canvas, pal: dict[str, Rgba]) -> Image.Image:
    h = len(canvas)
    w = len(canvas[0])
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        row = canvas[y]
        for x in range(w):
            k = row[x]
            if k is not None:
                px[x, y] = pal[k]
    return im


def export_boss_prop(
    prop_id: str,
    fw: int,
    fh: int,
    anchor_x: int,
    anchor_y: int,
    frames: list[Image.Image],
) -> Path:
    cols, rows = 4, 2
    sheet = Image.new("RGBA", (fw * cols, fh * rows), (0, 0, 0, 0))
    for i, fr in enumerate(frames):
        sheet.alpha_composite(fr, ((i % cols) * fw, (i // cols) * fh))
    out_dir = PROPS_DIR / prop_id
    out_dir.mkdir(parents=True, exist_ok=True)
    sheet_path = out_dir / "sheet.png"
    sheet.save(sheet_path, optimize=True)
    atlas = {
        "schemaVersion": 1,
        "id": prop_id,
        "image": "sheet.png",
        "frameWidth": fw,
        "frameHeight": fh,
        "columns": cols,
        "anchor": {"x": anchor_x, "y": anchor_y},
        "animations": {
            "emerge": {
                "frames": [0, 1, 2, 3],
                "durationsMs": [170, 170, 170, 170],
                "fps": 5.88,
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
    (out_dir / f"{prop_id}.json").write_text(json.dumps(atlas, indent=2) + "\n", encoding="utf-8")
    return sheet_path


# ============================================================================
# 1. UMIBOZU BOSS (320x176, SAGA) — Ukiyo-e Abyssal Storm-Monk Colossus
# ============================================================================

UMIBOZU_PAL: dict[str, Rgba] = {
    "k": (14, 10, 22, 255),      # Outline luar & pemisah lapis pekat
    # Lapisan badai tsunami belakang (indigo kelam berjarak atmosferik)
    "b0": (14, 16, 34, 255),
    "b1": (24, 28, 58, 255),
    "b2": (38, 48, 86, 255),
    # Tubuh tinta abyssal & jubah biksu koyak (5 tingkat hue-shifted dingin -> rim perak-bulan!)
    "s0": (14, 14, 28, 255),
    "s1": (24, 24, 48, 255),
    "s2": (40, 42, 78, 255),
    "s3": (66, 72, 118, 255),
    "s4": (108, 122, 168, 255),
    "s5": (176, 198, 232, 255),  # Rim cahaya bulan tajam
    # Jubah dalam biksu (kesa) nila-ungu tua
    "v0": (34, 18, 58, 255),
    "v1": (62, 34, 102, 255),
    "v2": (102, 62, 152, 255),
    # Tasbih tulang kuno & jimat ofuda
    "o0": (86, 74, 72, 255),
    "o1": (148, 134, 122, 255),
    "o2": (214, 202, 182, 255),
    # Api arwah Hitodama & retakan arwah cyan-jade
    "h0": (18, 96, 108, 255),
    "h1": (44, 186, 184, 255),
    "h2": (122, 248, 228, 255),
    "h3": (236, 255, 252, 255),
    # Mata celah emas-api hipnotis (tajam menusuk)
    "e0": (172, 46, 24, 255),
    "e1": (244, 134, 30, 255),
    "e2": (255, 218, 72, 255),
    "e3": (255, 252, 214, 255),
    # Ombak Ukiyo-e Great Wave & busa air
    "w0": (24, 54, 114, 255),
    "w1": (56, 116, 198, 255),
    "w2": (132, 202, 242, 255),
    "w4": (242, 248, 255, 255),
}


def _draw_hitodama_flame(target: Canvas, fx: float, fy: float, scale: float, sway: float) -> None:
    """Api hantu Hitodama organik bergelombang (bulat lunak di pangkal + ekor lidah api berliuk S)."""
    layer = new_canvas(len(target[0]), len(target))
    # Kurva ekor S organik 16 titik (bukan belah ketupat kaku!)
    poly_outer = [
        (fx - 1.0 * scale, fy + 5.8 * scale),
        (fx - 4.4 * scale, fy + 4.0 * scale),
        (fx - 5.2 * scale, fy + 0.5 * scale),
        (fx - 4.0 * scale, fy - 3.5 * scale),
        (fx - 1.6 * scale + sway * 0.4, fy - 7.5 * scale),
        (fx - 2.4 * scale + sway * 0.9, fy - 11.8 * scale),
        (fx + 0.4 * scale + sway * 1.5, fy - 16.0 * scale),
        (fx + 1.4 * scale + sway * 0.9, fy - 10.5 * scale),
        (fx + 3.4 * scale + sway * 0.3, fy - 6.0 * scale),
        (fx + 5.0 * scale, fy - 1.5 * scale),
        (fx + 4.4 * scale, fy + 3.2 * scale),
        (fx + 1.8 * scale, fy + 5.5 * scale),
    ]
    fill_polygon_shaded(layer, poly_outer, ("h0", "h1", "h2"), light_dir=(-0.25, 0.75), dither=0.22)
    poly_core = [
        (fx, fy + 3.6 * scale),
        (fx - 2.6 * scale, fy + 1.8 * scale),
        (fx - 2.4 * scale, fy - 1.6 * scale),
        (fx + 0.2 * scale + sway * 0.4, fy - 6.2 * scale),
        (fx + 2.4 * scale, fy - 1.0 * scale),
        (fx + 2.2 * scale, fy + 2.2 * scale),
    ]
    fill_polygon_shaded(layer, poly_core, ("h2", "h3"), light_dir=(0.0, 1.0), dither=0.10)
    commit_layer(target, layer, outline_col="k")


def _draw_ukiyoe_wave_crest(target: Canvas, ox: float, oy: float, dir_x: float, height: float, sway: float, max_y: int) -> None:
    """Gulungan ombak Hokusai Great Wave melengkung TINGGI ke atas lalu menukik ke dalam membingkai Umibozu!"""
    layer = new_canvas(len(target[0]), len(target))
    # Kurva gelombang naik tinggi lalu menggulung melengkung kembali ke arah tengah
    pts_outer = sample_cubic(
        (ox + dir_x * 68, max_y + 2),
        (ox + dir_x * 78 + sway * 0.5, oy + height * 0.45),
        (ox + dir_x * 66 + sway, oy - height * 0.14),
        (ox + dir_x * 36 + sway * 1.2, oy - height * 0.04),
        steps=18,
    )
    pts_inner = sample_cubic(
        (ox + dir_x * 46 + sway, oy + height * 0.08),
        (ox + dir_x * 54 + sway * 0.4, oy + height * 0.34),
        (ox + dir_x * 46, oy + height * 0.68),
        (ox + dir_x * 24, max_y + 2),
        steps=14,
    )
    poly = pts_outer + pts_inner
    fill_polygon_shaded(layer, poly, ("w0", "w0", "w1", "w2"), light_dir=(-dir_x * 0.5, -0.85), dither=0.22, rim_col="w4", rim_dir=(-dir_x, -1.0))
    # Puncak buih ombak berbusa putih tebal di lengkungan puncak gelombang
    for k in range(10, 18, 2):
        px_w, py_w = pts_outer[k]
        foam = [
            (px_w - dir_x * 4, py_w + 3),
            (px_w - dir_x * 2, py_w - 4),
            (px_w + dir_x * 4, py_w - 3),
            (px_w + dir_x * 5, py_w + 3),
        ]
        fill_polygon_shaded(layer, foam, ("w2", "w4"), light_dir=(0.0, -1.0), dither=0.1)
    commit_layer(target, layer, max_y=max_y, outline_col="k")


def draw_umibozu_frame(idx: int) -> Image.Image:
    w, h = 320, 176
    max_y = 156
    c = new_canvas(w, h)
    thrash = idx >= 4
    phase = idx % 4
    ang = phase * (math.pi * 0.5)
    bob = math.sin(ang) * (4.2 if thrash else 2.2)
    sway = math.cos(ang) * (4.5 if thrash else 2.0)
    cx = 160.0

    # 1. LAPIS BELAKANG: Gulungan Ombak Great Wave Ukiyo-e biru-putih megah di kiri & kanan!
    _draw_ukiyoe_wave_crest(c, cx - 50, 74 + bob, -1.0, 68.0 + (10.0 if thrash else 0.0), -sway, max_y)
    _draw_ukiyoe_wave_crest(c, cx + 52, 68 + bob, 1.0, 72.0 + (12.0 if thrash else 0.0), sway, max_y)

    # Selendang jubah tinta berkibar lembut di belakang bahu (kurva halus mengalir, bukan tembok kaku)
    cloak_back = new_canvas(w, h)
    for side in (-1.0, 1.0):
        fl = math.sin(ang + side) * (7.0 if thrash else 3.2)
        upper = sample_cubic(
            (cx + side * 30, 70 + bob),
            (cx + side * 66, 62 + bob + fl * 0.4),
            (cx + side * 98, 76 + bob + fl),
            (cx + side * 116, 98 + bob + fl * 1.2),
            steps=14,
        )
        lower = sample_cubic(
            (cx + side * 116, 98 + bob + fl * 1.2),
            (cx + side * 94, 114 + bob + fl * 0.7),
            (cx + side * 78, 128 + bob),
            (cx + side * 62, max_y + 2),
            steps=12,
        )
        fill_polygon_shaded(
            cloak_back,
            upper + lower + [(cx + side * 26, max_y + 2)],
            ("b0", "b0", "b1", "v0", "s2"),
            light_dir=(-0.55, -0.82),
            dither=0.25,
        )
    commit_layer(c, cloak_back, max_y=max_y, outline_col="k")

    # 2. TUBUH UTAMA: Bahu kolosal melengkung mulus dibalut jubah biksu (kesa) mengalir!
    torso = new_canvas(w, h)
    left_sh = sample_cubic((cx - 74, max_y + 2), (cx - 78, 116 + bob), (cx - 64, 76 + bob), (cx - 24, 68 + bob), steps=14)
    right_sh = sample_cubic((cx + 26, 68 + bob), (cx + 66, 76 + bob), (cx + 80, 116 + bob), (cx + 76, max_y + 2), steps=14)
    fill_polygon_shaded(
        torso,
        left_sh + right_sh,
        ("s0", "s0", "s1", "s2", "s3"),
        light_dir=(-0.62, -0.78),
        dither=0.26,
        rim_col="s4",
        rim_dir=(-1.0, -1.0),
    )

    # Selempang jubah biksu (kesa) diagonal mengalir lembut dari bahu kiri ke pinggang kanan
    kesa_top = sample_cubic((cx - 54, 78 + bob), (cx - 28, 70 + bob), (cx + 20, 96 + bob), (cx + 68, 134 + bob), steps=14)
    kesa_bot = sample_cubic((cx + 22, max_y + 2), (cx - 12, 136 + bob), (cx - 42, 118 + bob), (cx - 66, 102 + bob), steps=14)
    fill_polygon_shaded(torso, kesa_top + [(cx + 64, max_y + 2)] + kesa_bot, ("v0", "v0", "v1", "v2"), light_dir=(-0.6, -0.8), dither=0.24)
    for f_off in (-12, 4, 20):
        fold = sample_cubic(
            (cx - 46 + f_off, 82 + bob),
            (cx - 20 + f_off, 102 + bob),
            (cx + 4 + f_off, 124 + bob),
            (cx + 26 + f_off, 148 + bob),
            steps=12,
        )
        for k in range(len(fold) - 1):
            fill_line_thick(torso, fold[k], fold[k + 1], "s0", radius=0.8)
            fill_line_thick(torso, (fold[k][0] + 1.5, fold[k][1] - 1.0), (fold[k + 1][0] + 1.5, fold[k + 1][1] - 1.0), "v2", radius=0.5)

    # Aura kabut arwah cyan mengalir naik dari jimat ofuda saat thrash (organik, bukan garis kaku!)
    if thrash:
        for side in (-1.0, 1.0):
            wisp = sample_cubic(
                (cx + side * 6, 128 + bob),
                (cx + side * (22 + math.sin(ang) * 4), 114 + bob),
                (cx + side * (16 - math.cos(ang) * 4), 94 + bob),
                (cx + side * 32, 76 + bob),
                steps=16,
            )
            draw_sculpted_ribbon(torso, wisp, lambda t: 3.2 * (1.0 - t * 0.72), ("h0", "h1", "h2", "h3"))
    commit_layer(c, torso, max_y=max_y, outline_col="k")

    # 3. KALUNG TASBIH TERKUTUK (JUZU) + SEGEL JIMAT OFUDA MENYALA DI TENGAH DADA!
    juzu_pts = sample_cubic(
        (cx - 44, 72 + bob),
        (cx - 32, 112 + bob),
        (cx + 32, 112 + bob),
        (cx + 46, 70 + bob),
        steps=10,
    )
    for bi in range(1, 10):
        bx, by = juzu_pts[bi]
        is_center = bi == 5
        bead_layer = new_canvas(w, h)
        r = 7.6 if is_center else (6.0 - abs(bi - 5) * 0.42)
        bead_pts = [
            (bx + math.cos(a) * r, by + math.sin(a) * r * 0.92)
            for a in (k * math.pi / 6.0 for k in range(12))
        ]
        if is_center:
            fill_polygon_shaded(bead_layer, bead_pts, ("o0", "o1", "o2"), light_dir=(-0.5, -0.8), dither=0.15)
            fl_o = math.sin(ang) * (2.5 if thrash else 1.2)
            ofuda = [
                (bx - 4.8, by + 4.0), (bx + 4.8, by + 4.0),
                (bx + 6.0 + fl_o, by + 23.0),
                (bx + fl_o, by + 27.0),
                (bx - 5.8 + fl_o, by + 22.5),
            ]
            fill_polygon_shaded(bead_layer, ofuda, ("h0", "h1", "h2", "h3"), light_dir=(-0.3, -0.9), dither=0.15)
            for ky in range(int(by + 8), int(by + 21), 4):
                fill_line_thick(bead_layer, (bx - 2.2 + fl_o * 0.4, ky), (bx + 2.2 + fl_o * 0.4, ky), "k", radius=0.55)
            fill_line_thick(bead_layer, (bx + fl_o * 0.4, by + 7), (bx + fl_o * 0.6, by + 22), "k", radius=0.55)
        else:
            fill_polygon_shaded(bead_layer, bead_pts, ("s0", "o0", "o1", "o2"), light_dir=(-0.6, -0.78), dither=0.18)
            if bi in (3, 7) or thrash:
                put(bead_layer, int(round(bx)), int(round(by)), "h2")
        commit_layer(c, bead_layer, max_y=max_y, outline_col="k")

    # 4. KEPALA GUNDUL YOKAI UMIBOZU HALUS BERKONTUR 32-TITIK (bulat kubah atas -> tirus pipi seram, NOL segi-6!)
    head = new_canvas(w, h)
    hy = 44.0 + bob
    skull_poly: list[Pt] = []
    for k in range(32):
        th = (k / 32.0) * math.pi * 2.0
        ca = math.cos(th)
        sa = math.sin(th)
        # Kubah atas lebar & megah, bagian bawah meruncing dingin seperti tengkorak bayangan
        rx = 36.0 if sa < 0 else (36.0 - sa * 14.5)
        ry = 37.5 if sa < 0 else 32.0
        skull_poly.append((cx + ca * rx, hy + sa * ry))
    fill_polygon_shaded(
        head,
        skull_poly,
        ("s0", "s0", "s1", "s2", "s3", "s4"),
        light_dir=(-0.66, -0.74),
        dither=0.28,
        rim_col="s5",
        rim_dir=(-1.0, -1.0),
    )
    # Bayangan cekungan tulang pipi halus di bawah mata
    for side in (-1.0, 1.0):
        cheek = [
            (cx + side * 24, hy + 10),
            (cx + side * 12, hy + 15),
            (cx + side * 16, hy + 23),
            (cx + side * 24, hy + 16),
        ]
        fill_polygon_shaded(head, cheek, ("s0", "s0"), dither=0.0)

    # DUA MATA ALMOND-TAJAM EMAS-API YOKAI (melengkung tajam mengintimidasi — BUKAN kotak persegi panjang!)
    for side in (-1.0, 1.0):
        ex = cx + side * 14.5
        ey = hy + 3.0
        sc_e = 1.24 if thrash else 1.0
        # Cekungan bayangan kelopak gelap
        sock = [
            (ex - side * 11, ey + 1.5),
            (ex - side * 4, ey - 5.2),
            (ex + side * 6, ey - 6.8),
            (ex + side * 12, ey - 3.5),
            (ex + side * 5, ey + 3.5),
            (ex - side * 5, ey + 4.8),
        ]
        fill_polygon_shaded(head, sock, ("k", "k"), dither=0.0)
        # Bentuk mata almond tajam melengkung ke luar-atas!
        eye_poly = [
            (ex - side * 8.5 * sc_e, ey + 1.2 * sc_e),
            (ex - side * 2.5 * sc_e, ey - 3.2 * sc_e),
            (ex + side * 4.5 * sc_e, ey - 4.4 * sc_e),
            (ex + side * 9.5 * sc_e, ey - 2.5 * sc_e),
            (ex + side * 4.0 * sc_e, ey + 2.0 * sc_e),
            (ex - side * 3.0 * sc_e, ey + 3.0 * sc_e),
        ]
        fill_polygon_shaded(head, eye_poly, ("e0", "e1", "e2", "e3"), light_dir=(0.0, -0.5), dither=0.12)
        if not thrash:
            # Pupil celah kucing vertikal tajam & kilau putih
            fill_line_thick(head, (ex + side * 0.5, ey - 3.0), (ex + side * 0.5, ey + 2.2), "e0", radius=0.65)
            put(head, int(round(ex - side * 2.5)), int(round(ey - 1.2)), "e3")
        else:
            # Lidah sinar api emas menyapu keluar dari sudut mata saat thrash (seram tanpa mulut kartun!)
            flare = [
                (ex + side * 2, ey - 1.5),
                (ex + side * 22, ey - 9.5 + math.sin(ang) * 2.0),
                (ex + side * 14, ey - 1.0),
                (ex + side * 20, ey - 3.0),
                (ex + side * 4, ey + 2.0),
            ]
            fill_polygon_shaded(head, flare, ("e1", "e2", "e3"), light_dir=(-side, 0.0), dither=0.10)
    commit_layer(c, head, max_y=max_y, outline_col="k")

    # 5. DUA TANGAN CAKAR RAKSASA ASIMETRIS (Kiri terangkat tinggi mencengkeram langit, Kanan menghantam ombak!)
    # --- Tangan Kiri: Menggapai tinggi dan lebar ke kiri-atas! ---
    l_arm = new_canvas(w, h)
    l_lift = math.sin(ang) * (10.0 if thrash else 5.0)
    l_wrist = (cx - 106.0, 82.0 + bob - l_lift)
    l_pts = sample_cubic(
        (cx - 56.0, 108.0 + bob),
        (cx - 82.0, 126.0 + bob),
        (cx - 104.0, 114.0 + bob - l_lift * 0.5),
        l_wrist,
        steps=24,
    )
    draw_sculpted_ribbon(l_arm, l_pts, lambda t: 14.0 - t * 4.5, ("s0", "s1", "s2", "s3", "s4"), light_dir=(-0.6, -0.8))
    # Telapak tajam + 4 jari cakar ramping panjang melengkung!
    palm_l = [
        (l_wrist[0] - 11, l_wrist[1] + 5),
        (l_wrist[0] - 14, l_wrist[1] - 9),
        (l_wrist[0] + 6, l_wrist[1] - 11),
        (l_wrist[0] + 10, l_wrist[1] + 4),
    ]
    fill_polygon_shaded(l_arm, palm_l, ("s0", "s1", "s2", "s4"), light_dir=(-0.6, -0.8), dither=0.18, rim_col="s5", rim_dir=(-1.0, -1.0))
    for bx, by, mx, my, tx, ty in (
        (-12, -6, -24, -18, -28, -32),
        (-5, -10, -11, -26, -7, -40),
        (2, -10, 4, -26, 12, -37),
        (8, -6, 18, -16, 25, -24),
    ):
        f_poly = [
            (l_wrist[0] + bx - 2.5, l_wrist[1] + by),
            (l_wrist[0] + mx - 2.0, l_wrist[1] + my),
            (l_wrist[0] + tx, l_wrist[1] + ty - (4.0 if thrash else 0.0)),
            (l_wrist[0] + mx + 2.2, l_wrist[1] + my + 2),
            (l_wrist[0] + bx + 2.5, l_wrist[1] + by + 2),
        ]
        fill_polygon_shaded(l_arm, f_poly, ("s0", "s2", "s4", "h2" if thrash else "s5"), light_dir=(-0.6, -0.8), dither=0.15)
    commit_layer(c, l_arm, max_y=max_y, outline_col="k")

    # --- Tangan Kanan: Menghantam & mencengkeram puncak gelombang di sisi kanan! ---
    r_arm = new_canvas(w, h)
    r_slam = math.cos(ang) * (9.5 if thrash else 4.5)
    r_wrist = (cx + 108.0, 124.0 + bob + r_slam)
    r_pts = sample_cubic(
        (cx + 58.0, 102.0 + bob),
        (cx + 88.0, 100.0 + bob),
        (cx + 108.0, 108.0 + bob + r_slam * 0.5),
        r_wrist,
        steps=24,
    )
    draw_sculpted_ribbon(r_arm, r_pts, lambda t: 14.5 - t * 4.0, ("s0", "s1", "s2", "s3", "s4"), light_dir=(-0.6, -0.8))
    palm_r = [
        (r_wrist[0] - 10, r_wrist[1] - 7),
        (r_wrist[0] + 13, r_wrist[1] - 6),
        (r_wrist[0] + 16, r_wrist[1] + 9),
        (r_wrist[0] - 8, r_wrist[1] + 10),
    ]
    fill_polygon_shaded(r_arm, palm_r, ("s0", "s1", "s2", "s4"), light_dir=(-0.5, -0.8), dither=0.18)
    for bx, by, mx, my, tx, ty in (
        (-6, 7, -14, 17, -16, 28),
        (2, 8, 2, 20, 6, 30),
        (10, 6, 18, 16, 26, 24),
        (14, 0, 26, 4, 34, 10),
    ):
        f_poly = [
            (r_wrist[0] + bx - 2.2, r_wrist[1] + by),
            (r_wrist[0] + mx - 2.0, r_wrist[1] + my),
            (r_wrist[0] + tx, r_wrist[1] + ty),
            (r_wrist[0] + mx + 2.2, r_wrist[1] + my - 2),
            (r_wrist[0] + bx + 2.2, r_wrist[1] + by - 2),
        ]
        fill_polygon_shaded(r_arm, f_poly, ("s0", "s2", "s4", "w2"), light_dir=(-0.5, -0.8), dither=0.15)
    commit_layer(c, r_arm, max_y=max_y, outline_col="k")

    # 6. BUIH OMBAK BERGELEMBUNG ORGANIK DI PANGKAL AIR (y >= 149 -> bersih dipotong saat dipegang Devil!)
    draw_organic_wave_foam(c, w, 158, phase, thrash, cols=("w0", "w1", "w2", "w4"))

    # 7. LIMA API ARWAH HITODAMA BERBENTUK LIDAH API TAJAM MELAYANG HIDUP!
    for ox, oy, sc, off in (
        (46, 36, 1.05, 0.0),
        (272, 34, 1.00, 1.7),
        (102, 24, 0.85, 3.2),
        (218, 26, 0.90, 4.6),
        (282, 86, 0.88, 2.3),
    ):
        fy = oy + math.sin(ang + off) * (6.0 if thrash else 3.2)
        fx = ox + math.cos(ang + off) * 3.0
        _draw_hitodama_flame(c, fx, fy, sc, sway=math.sin(ang + off * 1.4) * 3.2)

    return canvas_to_image(c, UMIBOZU_PAL)


# ============================================================================
# 2. HYDRA BOSS (320x160, SAGA) — Five-Headed Primordial Sea Hydra (SNES Tier)
# ============================================================================

HYDRA_PAL: dict[str, Rgba] = {
    "k": (18, 13, 24, 255),
    # Palet latar (2 kepala belakang & lengkungan tubuh belakang — lebih gelap & sejuk untuk kedalaman 2.5D!)
    "b0": (12, 26, 38, 255),
    "b1": (20, 46, 58, 255),
    "b2": (30, 74, 80, 255),
    "b3": (48, 108, 102, 255),
    # Sisik naga-ular depan abyssal emerald-teal (5 tingkat hue-shifted)
    "t0": (14, 34, 46, 255),
    "t1": (22, 64, 72, 255),
    "t2": (38, 108, 102, 255),
    "t3": (68, 160, 130, 255),
    "t4": (132, 224, 168, 255),
    # Pelat perut bersegmen & tanduk tulang gading-emas
    "c0": (88, 60, 44, 255),
    "c1": (148, 110, 74, 255),
    "c2": (210, 176, 124, 255),
    "c3": (248, 236, 198, 255),
    # Sirip mahkota royal-crimson & rongga mulut
    "r0": (86, 14, 36, 255),
    "r1": (168, 28, 56, 255),
    "r2": (236, 68, 86, 255),
    # Semburan api racun SAGA neon-emerald
    "v0": (22, 136, 108, 255),
    "v1": (68, 238, 158, 255),
    "v2": (198, 255, 224, 255),
    # Mata emas tajam menyala
    "y0": (212, 118, 20, 255),
    "y1": (255, 212, 52, 255),
    "y2": (255, 252, 196, 255),
    # Buih ombak organik
    "w0": (32, 78, 158, 255),
    "w1": (72, 152, 234, 255),
    "w2": (152, 218, 248, 255),
    "w4": (246, 250, 255, 255),
}


def _rot_pt(ox: float, oy: float, dx: float, dy: float, ang_rad: float, dir_x: float) -> Pt:
    ca = math.cos(ang_rad)
    sa = math.sin(ang_rad)
    rx = dx * dir_x
    return (ox + rx * ca - dy * sa, oy + rx * sa + dy * ca)


def _draw_sculpted_hydra_head(
    target: Canvas,
    hx: float,
    hy: float,
    dir_x: float,
    pitch_deg: float,
    scale: float,
    jaw_open: float,
    is_alpha: bool,
    is_back: bool,
    thrash: bool,
    phase: int,
    max_y: int,
) -> None:
    """Merender 1 kepala naga-ular Hydra bersudut tajam (BUKAN bola bulat!):
    rahang berengsel bertaring, moncong runcing, alis baja, sirip kerah kipas berselaput, tanduk sabit!
    """
    layer = new_canvas(len(target[0]), len(target))
    ang = math.radians(pitch_deg)
    skin_ramp = ("b0", "b1", "b2", "b3") if is_back else ("t0", "t1", "t2", "t3", "t4")
    crest_ramp = ("r0", "r1") if is_back else ("r0", "r1", "r2")
    horn_ramp = ("c0", "c1", "c2") if is_back else ("c0", "c1", "c2", "c3")

    def P(dx: float, dy: float) -> Pt:
        return _rot_pt(hx, hy, dx * scale, dy * scale, ang, dir_x)

    # 1. Sirip kerah berselaput kipas di belakang rahang (mengembang ganas saat menganga!)
    flare = 1.0 + jaw_open * 0.28
    frill_specs = [
        ((-6, -7), (-22 * flare, -18 * flare)),
        ((-8, -2), (-25 * flare, -5 * flare)),
        ((-7, 3), (-22 * flare, 9 * flare)),
        ((-5, 7), (-16 * flare, 16 * flare)),
    ]
    for k in range(len(frill_specs) - 1):
        b0, t0 = P(*frill_specs[k][0]), P(*frill_specs[k][1])
        b1, t1 = P(*frill_specs[k + 1][0]), P(*frill_specs[k + 1][1])
        dip = ((t0[0] + t1[0]) * 0.38 + (b0[0] + b1[0]) * 0.12, (t0[1] + t1[1]) * 0.38 + (b0[1] + b1[1]) * 0.12)
        fill_polygon_shaded(layer, [b0, t0, dip, t1, b1], crest_ramp, light_dir=(-0.4, -0.9), dither=0.20)
    for b_xy, t_xy in frill_specs:
        fill_line_thick(layer, P(*b_xy), P(*t_xy), "r0" if is_back else "c2", radius=0.85 * scale)

    # 2. Semburan uap bisa & percikan asam neon-emerald bergolak ala 16-bit SNES saat THRASH!
    if thrash and not is_back:
        # Klaster kepulan asap racun bertingkat + percikan asam tajam (bukan kapsul mulus!)
        for k, (dist, drop, rad) in enumerate(((24.0, 4.0, 4.6), (33.0, 6.2, 5.4), (43.0, 8.8, 4.2), (51.0, 11.5, 2.8))):
            j = math.sin(phase * 1.57 + k * 1.4) * 2.2
            pc = P(dist + j, drop + jaw_open * 3.8 + j * 0.4)
            rr = rad * scale
            puff = [
                (pc[0] + math.cos(a) * rr * (1.25 if (m % 2 == 0) else 0.78),
                 pc[1] + math.sin(a) * rr * (0.95 if (m % 2 == 0) else 0.65))
                for m, a in enumerate(i * math.pi / 4.0 for i in range(8))
            ]
            fill_polygon_shaded(layer, puff, ("v0", "v1", "v2"), light_dir=(-0.3, -0.7), dither=0.16)
        # Percikan titik bisa neon melesat
        for dx_s, dy_s in ((38, 1), (48, 4), (56, 14)):
            sp = P(dx_s + (phase % 2) * 3, dy_s + jaw_open * 4)
            put(layer, int(round(sp[0])), int(round(sp[1])), "v2")
            put(layer, int(round(sp[0] + dir_x)), int(round(sp[1])), "v1")

    # 3. Rongga mulut gelap + lidah + rahang bawah berengsel tajam
    j_drop = 3.0 + jaw_open * 11.5
    mouth_poly = [P(2, 1), P(24, 0), P(23, 5 + j_drop), P(3, 8 + j_drop * 0.35)]
    fill_polygon_shaded(layer, mouth_poly, ("r0", "r1", "v1" if thrash else "r1"), light_dir=(0.2, 0.9), dither=0.15)
    jaw_poly = [
        P(-2, 5), P(6, 7 + j_drop * 0.35), P(24, 5 + j_drop),
        P(26, 7.5 + j_drop), P(16, 11 + j_drop * 0.8), P(0, 10 + j_drop * 0.25),
    ]
    fill_polygon_shaded(layer, jaw_poly, ("c0", "c1", "c2") if not is_back else ("b0", "b1", "c0"), light_dir=(-0.5, 0.85), dither=0.18)

    # 4. Tengkorak & moncong atas naga-viper bersudut tajam (angular sculpted predator silhouette!)
    skull_poly = [
        P(-9, -4), P(-4, -10), P(7, -10.5), P(15, -6.5), P(27, -4.5),
        P(29, -0.5), P(25, 2.5), P(8, 3.0), P(-5, 5.5),
    ]
    fill_polygon_shaded(
        layer,
        skull_poly,
        skin_ramp,
        light_dir=(-0.55, -0.82),
        dither=0.22,
        rim_col="t4" if not is_back else "b3",
        rim_dir=(-dir_x, -1.0),
    )
    # Alis baja menonjol di atas mata + lubang hidung di ujung moncong
    brow_poly = [P(4, -9.5), P(14, -7.8), P(15, -4.8), P(5, -6.2)]
    fill_polygon_shaded(layer, brow_poly, ("t0", "t3", "t4") if not is_back else ("b0", "b2"), light_dir=(-0.5, -0.9), dither=0.10)
    put(layer, int(round(P(25, -2.5)[0])), int(round(P(25, -2.5)[1])), "k")

    # 5. Tanduk sabit melengkung (Alpha King punya mahkota tanduk kembar emas-gading menjulang!)
    horn_poly = [
        P(-1, -9), P(-10, -16), P(-20, -20), P(-25, -14),
        P(-17, -15), P(-8, -11), P(3, -7),
    ]
    fill_polygon_shaded(layer, horn_poly, horn_ramp, light_dir=(-0.5, -0.85), dither=0.15)
    if is_alpha:
        crown_horn = [
            P(5, -9), P(5, -18), P(-3, -24), P(-11, -22),
            P(-4, -19), P(1, -13), P(8, -8),
        ]
        fill_polygon_shaded(layer, crown_horn, ("c0", "y0", "y1", "c3"), light_dir=(-0.5, -0.85), dither=0.14)

    # 6. Taring putih-emerald tajam atas & bawah + mata emas tajam menyala
    for fx, fl in ((24, 5.2), (18, 4.0), (12, 3.2)):
        fill_line_thick(layer, P(fx, 1.5), P(fx - 0.8, 1.5 + fl), "c3", radius=0.75 * scale)
    for fx, fl in ((21, 3.5), (14, 3.0)):
        fill_line_thick(layer, P(fx, 5.2 + j_drop * 0.85), P(fx + 0.5, 5.2 + j_drop * 0.85 - fl), "c3", radius=0.65 * scale)
    eye_poly = [P(7, -5.2), P(14, -6.2), P(13, -2.2), P(7.5, -2.6)]
    fill_polygon_shaded(layer, eye_poly, ("y0", "y1", "y2"), light_dir=(0.0, -0.8), dither=0.05)
    put(layer, int(round(P(11, -4.2)[0])), int(round(P(11, -4.2)[1])), "k")

    commit_layer(target, layer, max_y=max_y, outline_col="k")


def draw_hydra_frame(idx: int) -> Image.Image:
    w, h = 320, 160
    max_y = 142
    c = new_canvas(w, h)
    thrash = idx >= 4
    phase = idx % 4
    ang = phase * (math.pi * 0.5)
    cx = 160.0

    # 1. LAPIS BELAKANG: Lengkungan tubuh ekor kolosal + 2 kepala belakang berpalet bayangan dalam!
    back_arch = new_canvas(w, h)
    coil_l = sample_cubic((24, 146), (44, 96), (92, 92), (118, 142), steps=28)
    coil_r = sample_cubic((202, 142), (228, 90), (274, 94), (296, 146), steps=28)
    draw_webbed_fin(back_arch, coil_l, -1.0, 4, 24, 15.0, 7, ("r0", "r1"), "b0", "r2", lambda t: 11.0)
    draw_sculpted_ribbon(back_arch, coil_l, lambda t: 10.0 + math.sin(t * math.pi) * 5.0, ("b0", "b1", "b2", "b3"), scale_mode="diamond")
    draw_webbed_fin(back_arch, coil_r, 1.0, 4, 24, 15.0, 7, ("r0", "r1"), "b0", "r2", lambda t: 11.0)
    draw_sculpted_ribbon(back_arch, coil_r, lambda t: 10.0 + math.sin(t * math.pi) * 5.0, ("b0", "b1", "b2", "b3"), scale_mode="diamond")
    commit_layer(c, back_arch, max_y=max_y, outline_col="k")

    # 2 Kepala Belakang (Outer-Left low lunging & Outer-Right high arching) — siluet dinamis asimetris!
    back_heads = [
        # (base, c1, c2, head_pos, dir_x, pitch_deg, scale, phase_off)
        ((cx - 46, 142.0), (cx - 72, 114.0), (cx - 114, 92.0), (46.0, 76.0), -1.0, -14.0, 0.88, 0.4),
        ((cx + 46, 142.0), (cx + 76, 108.0), (cx + 112, 80.0), (272.0, 62.0), 1.0, -18.0, 0.90, 2.2),
    ]
    for base, c1, c2, hpos, dir_x, pitch, sc, p_off in back_heads:
        swx = math.sin(ang + p_off) * (9.5 if thrash else 4.5)
        swy = math.cos(ang + p_off) * (6.5 if thrash else 3.0)
        hx, hy = hpos[0] + swx, hpos[1] + swy
        n_layer = new_canvas(w, h)
        pts = sample_cubic(base, (c1[0] - swx * 0.4, c1[1]), (c2[0] + swx * 0.5, c2[1] + swy * 0.5), (hx, hy), steps=30)
        draw_webbed_fin(n_layer, pts, -dir_x, 5, 25, 9.0 * sc, 6, ("r0", "r1"), "b0", "r2", lambda t: (11.5 - t * 4.0) * sc)
        draw_sculpted_ribbon(
            n_layer, pts, lambda t: (11.5 - t * 4.2) * sc,
            ("b0", "b1", "b2", "b3"), belly_ramp=("c0", "c1"), belly_side=dir_x, scale_mode="diamond",
        )
        commit_layer(c, n_layer, max_y=max_y, outline_col="k")
        jaw = (0.72 + 0.25 * abs(math.sin(ang + p_off))) if thrash else 0.22
        _draw_sculpted_hydra_head(c, hx, hy, dir_x, pitch, sc, jaw, False, True, thrash, phase, max_y)

    # 2. DADA BEROTOT KOLOSAL HYDRA MELENGKUNG ORGANIK (bukit dada naga bersisik + pelat perut gading!)
    chest = new_canvas(w, h)
    chest_arc = sample_cubic((cx - 72, max_y + 2), (cx - 56, 98), (cx + 56, 98), (cx + 72, max_y + 2), steps=20)
    fill_polygon_shaded(chest, chest_arc, ("t0", "t1", "t2", "t3"), light_dir=(-0.55, -0.82), dither=0.25)
    belly_arc = sample_cubic((cx - 38, max_y + 2), (cx - 28, 108), (cx + 28, 108), (cx + 38, max_y + 2), steps=16)
    fill_polygon_shaded(chest, belly_arc, ("c0", "c1", "c2", "c3"), light_dir=(-0.4, -0.9), dither=0.20)
    for sy in range(118, max_y, 7):
        fill_line_thick(chest, (cx - 28, sy), (cx + 28, sy), "c0", radius=0.65)
    commit_layer(c, chest, max_y=max_y, outline_col="k")

    # 3. TIGA KEPALA DEPAN FOKAL (S-curve berliuk liar & Alpha King mengaum megah ke atas-kanan!)
    front_heads = [
        # (base, c1, c2, head_pos, dir_x, pitch_deg, scale, phase_off, is_alpha)
        ((cx - 24, 138.0), (cx - 66, 106.0), (cx - 26, 68.0), (94.0, 44.0), -1.0, -18.0, 1.00, 3.1, False),
        ((cx + 24, 138.0), (cx + 68, 108.0), (cx + 36, 72.0), (226.0, 52.0), 1.0, 18.0, 1.00, 4.6, False),
        ((cx - 2, 136.0), (cx - 30, 96.0), (cx + 22, 66.0), (156.0, 36.0), 1.0, -24.0, 1.22, 0.9, True),
    ]
    for base, c1, c2, hpos, dir_x, pitch, sc, p_off, is_alpha in front_heads:
        swx = math.sin(ang + p_off) * (10.0 if thrash else 5.0)
        swy = math.cos(ang + p_off) * (7.0 if thrash else 3.2)
        hx, hy = hpos[0] + swx, hpos[1] + swy
        n_layer = new_canvas(w, h)
        pts = sample_cubic(base, (c1[0] - swx * 0.5, c1[1]), (c2[0] + swx * 0.5, c2[1] + swy * 0.4), (hx, hy), steps=34)
        draw_webbed_fin(
            n_layer, pts, -dir_x, 4, 28, (13.0 if is_alpha else 10.0) * sc,
            7, ("r0", "r1", "r2"), "t0", "v1" if thrash else "r2",
            lambda t: (13.2 - t * 4.4) * sc,
        )
        draw_sculpted_ribbon(
            n_layer, pts, lambda t: (13.2 - t * 4.4) * sc,
            ("t0", "t1", "t2", "t3", "t4"), belly_ramp=("c0", "c1", "c2", "c3"),
            belly_side=dir_x, scale_mode="diamond", scute_step=5,
        )
        commit_layer(c, n_layer, max_y=max_y, outline_col="k")
        jaw = (0.78 + 0.22 * abs(math.sin(ang + p_off))) if thrash else (0.20 + 0.24 * max(0.0, math.sin(ang + p_off)))
        _draw_sculpted_hydra_head(c, hx, hy, dir_x, pitch, sc, jaw, is_alpha, False, thrash, phase, max_y)

    # 4. BUIH OMBAK ORGANIK BERGELEMBUNG DI PANGKAL AIR (y >= 134 -> bersih dipotong saat dipegang Devil!)
    draw_organic_wave_foam(c, w, 144, phase, thrash, cols=("w0", "w1", "w2", "w4"))
    return canvas_to_image(c, HYDRA_PAL)


# ============================================================================
# 3. LEVIATHAN BOSS (320x144, MYTHIC) — Primordial Volcanic Sea-Dragon King
# ============================================================================

LEVIATHAN_PAL: dict[str, Rgba] = {
    "k": (18, 12, 22, 255),
    # Lapisan belakang obsidian-merah gelap untuk kedalaman 2.5D
    "b0": (22, 12, 28, 255),
    "b1": (48, 16, 36, 255),
    "b2": (86, 24, 44, 255),
    "b3": (128, 36, 52, 255),
    # Sisik naga laut vulkanik depan (obsidian-crimson -> vermilion terang)
    "d0": (30, 14, 30, 255),
    "d1": (66, 18, 38, 255),
    "d2": (118, 26, 46, 255),
    "d3": (176, 42, 52, 255),
    "d4": (226, 74, 58, 255),
    "d5": (250, 126, 82, 255),
    # Api tungku, retakan magma emas, & selaput sirip api
    "f0": (178, 52, 18, 255),
    "f1": (252, 110, 22, 255),
    "f2": (255, 198, 44, 255),
    "f3": (255, 250, 178, 255),
    # Pelat perut perunggu-emas & tanduk naga beralur
    "g0": (84, 52, 34, 255),
    "g1": (146, 98, 48, 255),
    "g2": (214, 164, 76, 255),
    "g3": (252, 232, 158, 255),
    # Ombak laut & uap air mendidih
    "w0": (32, 78, 162, 255),
    "w1": (78, 158, 238, 255),
    "w2": (162, 222, 250, 255),
    "w4": (248, 250, 255, 255),
}


def draw_leviathan_frame(idx: int) -> Image.Image:
    w, h = 320, 144
    max_y = 126
    c = new_canvas(w, h)
    thrash = idx >= 4
    phase = idx % 4
    ang = phase * (math.pi * 0.5)
    bob = math.sin(ang) * (4.8 if thrash else 2.4)
    jaw_open = (0.86 if phase in (1, 3) else 0.58) if thrash else (0.18 + 0.14 * math.sin(ang))

    # 1. LAPIS BELAKANG KIRI: Lengkungan punggung naga kolosal + SIRIP LAYAR API BERSELAPUT DI PUNCAK LUAR!
    left_layer = new_canvas(w, h)
    left_arch = sample_cubic(
        (22.0, 130.0),
        (38.0, 56.0 + bob * 1.2),
        (96.0, 52.0 - bob * 0.8),
        (118.0, 130.0),
        steps=36,
    )
    draw_webbed_fin(
        left_layer, left_arch, -1.0, 4, 31, 24.0, 9,
        ("d2", "f0", "f1", "f2", "f3"), "d0", "f3",
        lambda t: 10.5 + math.sin(t * math.pi) * 6.0,
    )
    draw_sculpted_ribbon(
        left_layer, left_arch,
        lambda t: 10.5 + math.sin(t * math.pi) * 6.2,
        ("b0", "b1", "b2", "d3", "d4"),
        belly_ramp=("g0", "g1", "g2", "g3"),
        belly_side=1.0,
        scale_mode="volcanic",
        glow_col="f2",
        scute_step=5,
    )
    commit_layer(c, left_layer, max_y=max_y, outline_col="k")

    # 2. LAPIS BELAKANG KANAN: Cambuk ekor naga + SIRIP EKOR SABIT-LAYAR ASIMETRIS ANGGUN (ala FF Leviathan!)
    tail_layer = new_canvas(w, h)
    tail_pts = sample_cubic(
        (208.0, 128.0),
        (236.0, 78.0 - bob * 1.1),
        (266.0, 62.0 + bob * 0.9),
        (276.0, 38.0 + bob * 1.2),
        steps=32,
    )
    draw_webbed_fin(
        tail_layer, tail_pts, -1.0, 4, 25, 11.5, 6,
        ("d2", "f0", "f1", "f2"), "d0", "f3",
        lambda t: 12.5 * (1.0 - t * 0.62),
    )
    draw_sculpted_ribbon(
        tail_layer, tail_pts,
        lambda t: 12.5 * (1.0 - t * 0.62),
        ("b0", "b1", "d2", "d3", "d4"),
        scale_mode="volcanic",
        glow_col="f1",
    )
    # Sirip ekor sabit-kipas melengkung organik (5 tulang sirip menyapu ke kanan-atas & kanan-bawah — NOL shuriken!)
    etx, ety = tail_pts[-1]
    rays = [
        (etx - 10, max(10.0, ety - 24)),
        (etx + 12, max(10.0, ety - 26)),
        (etx + 28, max(14.0, ety - 12)),
        (etx + 26, ety + 8),
        (etx + 12, ety + 22),
    ]
    for k in range(len(rays) - 1):
        t0, t1 = rays[k], rays[k + 1]
        dip = ((t0[0] + t1[0]) * 0.36 + etx * 0.28, (t0[1] + t1[1]) * 0.36 + ety * 0.28)
        fill_polygon_shaded(tail_layer, [(etx, ety), t0, dip, t1], ("d2", "f0", "f1", "f2", "f3"), light_dir=(-0.4, -0.9), dither=0.20)
    for rx, ry in rays:
        fill_line_thick(tail_layer, (etx, ety), (rx, ry), "g2", radius=0.95)
        put(tail_layer, int(round(rx)), int(round(ry)), "f3")
    commit_layer(c, tail_layer, max_y=max_y, outline_col="k")

    # 3. LEHER & DADA FOKAL RAJA NAGA LAUT LEVIATHAN (S-curve gagah + sirip layar api punggung!)
    hx = 160.0 + math.cos(ang) * (4.5 if thrash else 2.2)
    hy = 44.0 + bob * 1.15
    neck_layer = new_canvas(w, h)
    neck_pts = sample_cubic(
        (144.0, 130.0),
        (124.0, 96.0 + bob * 0.5),
        (134.0, 62.0 + bob * 0.9),
        (hx - 2.0, hy + 4.0),
        steps=32,
    )
    draw_webbed_fin(
        neck_layer, neck_pts, -1.0, 3, 27, 22.0, 8,
        ("d2", "f0", "f1", "f2", "f3"), "d0", "f3",
        lambda t: 19.5 - t * 5.0,
    )
    draw_sculpted_ribbon(
        neck_layer, neck_pts,
        lambda t: 19.5 - t * 5.0,
        ("d0", "d1", "d2", "d3", "d4", "d5"),
        belly_ramp=("g0", "g1", "g2", "g3"),
        belly_side=1.0,
        scale_mode="volcanic",
        glow_col="f3" if thrash else "f2",
        scute_step=5,
    )
    commit_layer(c, neck_layer, max_y=max_y, outline_col="k")

    # 4. KOBARAN NAPAS API VULKANIK 16-BIT BERGOLAK (klaster kepulan api bergerigi ala Metal Slug / FFVI!)
    if thrash:
        fire_layer = new_canvas(w, h)
        # 5 klaster gumpalan api bergerigi membesar lalu terpecah ke kanan-atas!
        puffs = [
            (40.0, 9.0, 8.5, 0.0),
            (53.0, 7.0, 11.0, 1.2),
            (68.0, 2.0, 12.8, 2.5),
            (84.0, -5.0, 10.5, 3.7),
            (98.0, -14.0, 7.2, 4.9),
        ]
        # Lapisan luar api merah-oranye bergerigi
        for ox_f, oy_f, rr, ph_o in puffs:
            jitter = math.sin(ang * 2.0 + ph_o) * 3.0
            cx_f = hx + ox_f + jitter * 0.4
            cy_f = hy + oy_f + jitter
            poly_f = [
                (cx_f + math.cos(a) * rr * (1.32 if (m % 2 == 0) else 0.72),
                 cy_f + math.sin(a) * rr * (1.10 if (m % 2 == 0) else 0.68))
                for m, a in enumerate(i * math.pi / 5.0 + ph_o * 0.2 for i in range(10))
            ]
            fill_polygon_shaded(fire_layer, poly_f, ("d3", "f0", "f1", "f2"), light_dir=(-0.4, -0.8), dither=0.20)
        # Inti putih-emas membara di bagian pangkal hingga tengah kobaran
        for ox_f, oy_f, rr, ph_o in puffs[:4]:
            jitter = math.sin(ang * 2.0 + ph_o) * 2.2
            cx_f = hx + ox_f - 1.5
            cy_f = hy + oy_f + jitter * 0.7
            rc = rr * 0.56
            poly_c = [
                (cx_f + math.cos(a) * rc * (1.22 if (m % 2 == 0) else 0.78),
                 cy_f + math.sin(a) * rc * (1.0 if (m % 2 == 0) else 0.7))
                for m, a in enumerate(i * math.pi / 4.0 for i in range(8))
            ]
            fill_polygon_shaded(fire_layer, poly_c, ("f2", "f3"), light_dir=(0.0, 0.0), dither=0.10)
        # Bara api kecil melesat di tepi luar kobaran
        for bx_f, by_f in ((76, -15), (92, 6), (108, -20), (106, -4)):
            put(fire_layer, int(round(hx + bx_f + (phase % 2) * 3)), int(round(hy + by_f)), "f3")
            put(fire_layer, int(round(hx + bx_f + (phase % 2) * 3 + 1)), int(round(hy + by_f)), "f1")
        commit_layer(c, fire_layer, max_y=max_y, outline_col="k")

    # 5. KEPALA RAJA NAGA LAUT BERSUDUT TAJAM (tapered dragon skull + tanduk sabit + sirip pipi + kumis api!)
    head_layer = new_canvas(w, h)

    # Sirip pipi berselaput mengembang di belakang rahang
    cheek_specs = [
        ((hx - 6, hy - 8), (hx - 30, hy - 18)),
        ((hx - 8, hy - 1), (hx - 34, hy - 4)),
        ((hx - 6, hy + 6), (hx - 28, hy + 12)),
    ]
    for k in range(len(cheek_specs) - 1):
        b0, t0 = cheek_specs[k]
        b1, t1 = cheek_specs[k + 1]
        dip = ((t0[0] + t1[0]) * 0.36 + (b0[0] + b1[0]) * 0.14, (t0[1] + t1[1]) * 0.36 + (b0[1] + b1[1]) * 0.14)
        fill_polygon_shaded(head_layer, [b0, t0, dip, t1, b1], ("d2", "f0", "f1", "f2"), light_dir=(-0.5, -0.85), dither=0.18)
    for b, t in cheek_specs:
        fill_line_thick(head_layer, b, t, "g2", radius=0.9)

    # Rongga mulut tungku lava membara + rahang bawah berengsel tajam
    j_drop = 4.0 + jaw_open * 16.5
    mouth_poly = [
        (hx + 4, hy + 1), (hx + 44, hy - 1),
        (hx + 40, hy + 8 + j_drop), (hx + 5, hy + 11 + j_drop * 0.3),
    ]
    fill_polygon_shaded(head_layer, mouth_poly, ("f0", "f1", "f2", "f3"), light_dir=(0.0, 0.2), dither=0.14)

    lower_jaw = [
        (hx - 2, hy + 8),
        (hx + 12, hy + 11 + j_drop * 0.35),
        (hx + 42, hy + 7 + j_drop),
        (hx + 46, hy + 10 + j_drop),
        (hx + 34, hy + 16 + j_drop * 0.88),
        (hx + 12, hy + 17 + j_drop * 0.38),
        (hx - 6, hy + 13),
    ]
    fill_polygon_shaded(head_layer, lower_jaw, ("d0", "d2", "g1", "g2", "g3"), light_dir=(-0.5, 0.8), dither=0.18)

    # Tengkorak & moncong naga laut runcing bertanduk hidung (sculpted sharp royal sea-dragon profile!)
    upper_skull = [
        (hx - 14, hy - 4),
        (hx - 6, hy - 14),
        (hx + 14, hy - 15),
        (hx + 27, hy - 9),
        (hx + 43, hy - 8),
        (hx + 48, hy - 13),  # Tanduk hidung melengkung tajam di ujung moncong!
        (hx + 50, hy - 4),
        (hx + 45, hy + 2),
        (hx + 28, hy + 3),
        (hx + 10, hy + 4),
        (hx - 10, hy + 7),
    ]
    fill_polygon_shaded(
        head_layer, upper_skull,
        ("d0", "d1", "d2", "d3", "d4", "d5"),
        light_dir=(-0.55, -0.82),
        dither=0.22,
        rim_col="f2",
        rim_dir=(-1.0, -1.0),
    )

    # Pelat mahkota alis emas-perunggu tajam di atas mata
    brow_plate = [
        (hx + 4, hy - 14), (hx + 24, hy - 11), (hx + 26, hy - 6), (hx + 8, hy - 8),
    ]
    fill_polygon_shaded(head_layer, brow_plate, ("g0", "g1", "g2", "g3"), light_dir=(-0.5, -0.85), dither=0.12)

    # Sepasang Tanduk Raja Naga Sabit Melengkung Beralur (sculpted tapered horn polygons!)
    horn_main = [
        (hx + 4, hy - 13), (hx - 10, hy - 25), (hx - 28, hy - 34), (hx - 46, hy - 27),
        (hx - 30, hy - 26), (hx - 14, hy - 18), (hx - 2, hy - 9),
    ]
    fill_polygon_shaded(head_layer, horn_main, ("g0", "g1", "g2", "g3"), light_dir=(-0.5, -0.88), dither=0.15)
    # Alur cincin tulang pada tanduk utama
    for r_i in range(1, 5):
        u = r_i / 5.0
        rx = hx + 2 - u * 34
        ry = hy - 12 - math.sin(u * math.pi * 0.78) * 18
        fill_line_thick(head_layer, (rx, ry - 2), (rx + 2, ry + 3), "d0", radius=0.6)

    horn_sub = [
        (hx - 4, hy - 10), (hx - 20, hy - 17), (hx - 36, hy - 14),
        (hx - 22, hy - 10), (hx - 6, hy - 5),
    ]
    fill_polygon_shaded(head_layer, horn_sub, ("g0", "g1", "g2"), light_dir=(-0.5, -0.88), dither=0.15)

    # Taring tajam bergerigi atas & bawah + mata celah api emas menyala!
    for fx, fl in ((43, 8.0), (35, 6.2), (27, 5.2), (19, 4.2)):
        t_poly = [(hx + fx - 1.6, hy + 1), (hx + fx + 1.4, hy + 1), (hx + fx - 0.5, hy + 1 + fl)]
        fill_polygon_shaded(head_layer, t_poly, ("g2", "g3", "f3"), light_dir=(-0.5, -0.5), dither=0.05)
    for fx, fl in ((39, 5.2), (31, 4.4), (22, 4.0)):
        u_f = (fx - 4.0) / 40.0
        by = hy + 8.0 + u_f * j_drop
        t_poly = [(hx + fx - 1.2, by), (hx + fx + 1.2, by), (hx + fx + 0.3, by - fl)]
        fill_polygon_shaded(head_layer, t_poly, ("g2", "g3"), light_dir=(-0.5, -0.5), dither=0.05)

    eye_poly = [(hx + 14, hy - 6.5), (hx + 25, hy - 7.5), (hx + 23, hy - 2.5), (hx + 15, hy - 3.0)]
    fill_polygon_shaded(head_layer, eye_poly, ("f0", "f2", "f3"), light_dir=(0.0, -0.8), dither=0.05)
    fill_line_thick(head_layer, (hx + 19.5, hy - 6.8), (hx + 19.5, hy - 2.8), "k", radius=0.65)
    put(head_layer, int(round(hx + 17)), int(round(hy - 5.5)), "f3")

    # Kumis naga S-curve berkibar anggun dari lubang hidung (bukan tongkat lurus di bawah dagu!)
    w_sway = math.sin(ang) * 5.0
    whisker = sample_cubic(
        (hx + 42, hy - 2),
        (hx + 34, hy - 18 + w_sway * 0.4),
        (hx + 12, hy - 24 - w_sway * 0.5),
        (hx - 16, hy - 18 + w_sway),
        steps=18,
    )
    draw_sculpted_ribbon(head_layer, whisker, lambda t: 1.6 * (1.0 - t * 0.55), ("f0", "f2", "f3"))

    commit_layer(c, head_layer, max_y=max_y, outline_col="k")

    # 6. BUIH OMBAK BERGELEMBUNG MENDIDIH DI PANGKAL AIR (y >= 118 -> bersih dipotong saat dipegang Devil!)
    draw_organic_wave_foam(c, w, 128, phase, thrash, cols=("w0", "w1", "w2", "w4"))

    # 7. Bara magma kecil melesat di atas ombak
    ember_layer = new_canvas(w, h)
    for i_e, (ex, ey) in enumerate(((46, 30), (96, 22), (222, 26), (254, 34), (118, 28))):
        if thrash or (i_e + phase) % 2 == 0:
            dy = -((phase * 4 + i_e * 3) % 12)
            put(ember_layer, ex, ey + dy, "f3" if i_e % 2 == 0 else "f2")
            put(ember_layer, ex + 1, ey + dy, "f1")
    commit_layer(c, ember_layer, max_y=max_y, outline_col="k")

    return canvas_to_image(c, LEVIATHAN_PAL)


def main() -> None:
    specs = [
        ("umibozu_boss", 320, 176, 160, 158, draw_umibozu_frame),
        ("hydra_boss", 320, 160, 160, 144, draw_hydra_frame),
        ("leviathan_boss", 320, 144, 160, 128, draw_leviathan_frame),
    ]
    for prop_id, fw, fh, ax, ay, fn in specs:
        frames = [fn(i) for i in range(8)]
        p = export_boss_prop(prop_id, fw, fh, ax, ay, frames)
        print(f"OK {prop_id:16s} -> {p.relative_to(ROOT)} ({fw * 4}x{fh * 2}, 8 frames)")


if __name__ == "__main__":
    main()
