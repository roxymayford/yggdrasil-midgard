#!/usr/bin/env python3
"""Generator deterministik 16-bit SNES/Castlevania Pixel-Art untuk:

A. FULL-BODY DRY-LAND SPRITES (4 frame animasi `idle` per boss — utuh kepala s/d ekor/jubah bawah,
   TANPA potongan garis air & TANPA buih danau, dipakai saat Devil memegang/mengangkat boss di darat!):
   1. props/umibozu_full   (288x208, 4x1 = 1152x208, anchor 144,196) — Full-Body Yokai Umibozu
      lengkap jubah biksu koyak berkibar + ekor kabut abyssal meruncing + 5 api Hitodama!
   2. props/hydra_full     (304x192, 4x1 = 1216x192, anchor 152,180) — Full-Body Hydra 5 Kepala
      lengkap torso berotot, 2 kaki naga bercakar berselaput & ekor naga melingkar bersirip crimson!
   3. props/leviathan_full (320x176, 4x1 = 1280x176, anchor 160,162) — Full-Body Leviathan utuh
      satu tubuh S-curve tak terputus, 2 sirip-cakar depan, sirip layar api sepanjang punggung & ekor kipas!

B. CINEMATIC 16-FRAME INTRO SAAT MAKAN BAIT (`4x4 = 16 frame`, 4 Babak x 4 Frame beragam):
   4. props/umibozu_intro   (320x176, 4x4 = 1280x704, anchor 160,158)
   5. props/hydra_intro     (320x160, 4x4 = 1280x640, anchor 160,144)
   6. props/leviathan_intro (320x144, 4x4 = 1280x576, anchor 160,128)
"""

from __future__ import annotations

import json
import math
import sys
from pathlib import Path

from PIL import Image

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from build_saga_mythic_bosses import (  # noqa: E402
    HYDRA_PAL,
    LEVIATHAN_PAL,
    PROPS_DIR,
    ROOT,
    UMIBOZU_PAL,
    Canvas,
    Pt,
    _draw_hitodama_flame,
    _draw_sculpted_hydra_head,
    _draw_ukiyoe_wave_crest,
    _rot_pt,
    canvas_to_image,
    commit_layer,
    draw_organic_wave_foam,
    draw_sculpted_ribbon,
    draw_webbed_fin,
    fill_line_thick,
    fill_polygon_shaded,
    new_canvas,
    put,
    sample_cubic,
)


def export_sheet(
    prop_id: str,
    fw: int,
    fh: int,
    cols: int,
    rows: int,
    anchor_x: int,
    anchor_y: int,
    frames: list[Image.Image],
    animations: dict,
) -> Path:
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
        "animations": animations,
        "wearables": [],
    }
    (out_dir / f"{prop_id}.json").write_text(json.dumps(atlas, indent=2) + "\n", encoding="utf-8")
    return sheet_path


def _draw_bait_bobber(target: Canvas, bx: float, by: float, sunk: float, glow_col: str, rim_col: str) -> None:
    """Menggambar umpan & pelampung mini di permukaan air yang menjadi target gigitan boss saat intro!"""
    if sunk >= 1.0:
        return
    layer = new_canvas(len(target[0]), len(target))
    y_pos = by + sunk * 10.0
    # Senar tipis turun dari kanan-atas (arah joran Devil)
    fill_line_thick(layer, (bx + 26, max(4.0, y_pos - 46)), (bx, y_pos - 5), "w2", radius=0.55)
    # Pelampung merah/emas + putih bulat
    top_p = [(bx - 4, y_pos - 4), (bx, y_pos - 7), (bx + 4, y_pos - 4), (bx + 4, y_pos), (bx - 4, y_pos)]
    bot_p = [(bx - 4, y_pos), (bx + 4, y_pos), (bx + 3, y_pos + 4), (bx - 3, y_pos + 4)]
    fill_polygon_shaded(layer, top_p, (rim_col, glow_col), light_dir=(-0.4, -0.8), dither=0.05)
    fill_polygon_shaded(layer, bot_p, ("w2", "w4"), light_dir=(-0.4, -0.8), dither=0.05)
    # Umpan bercahaya tergantung sedikit di bawah air
    fill_line_thick(layer, (bx, y_pos + 4), (bx, y_pos + 9), "w2", radius=0.5)
    bait_p = [(bx - 3, y_pos + 9), (bx + 3, y_pos + 9), (bx + 2, y_pos + 13), (bx - 2, y_pos + 13)]
    fill_polygon_shaded(layer, bait_p, (rim_col, glow_col), light_dir=(0.0, -1.0), dither=0.05)
    commit_layer(target, layer, outline_col="k")


def _draw_water_splash_burst(
    target: Canvas,
    cx: float,
    base_y: int,
    spread: float,
    height: float,
    cols: tuple[str, str, str],
    seed: int,
) -> None:
    """Cipratan kolom air dramatis bergaya pixel-art saat boss menerjang keluar menelan umpan!"""
    layer = new_canvas(len(target[0]), len(target))
    for k in range(-3, 4):
        ang = k * 0.28 + ((seed % 3) - 1) * 0.08
        h_k = height * (1.0 - abs(k) * 0.16)
        dx = math.sin(ang) * spread
        p0 = (cx + k * 6.0, float(base_y))
        p1 = (cx + dx * 0.55, base_y - h_k * 0.65)
        p2 = (cx + dx, base_y - h_k)
        p3 = (cx + dx * 1.18, base_y - h_k * 0.72)
        poly = [
            (p0[0] - 5, p0[1]),
            (p1[0] - 4, p1[1]),
            p2,
            p3,
            (p1[0] + 4, p1[1] + 5),
            (p0[0] + 5, p0[1]),
        ]
        fill_polygon_shaded(layer, poly, cols, light_dir=(-0.3, -0.9), dither=0.18)
        # Tetesan air terlepas di puncak cipratan
        put(layer, int(round(p2[0] + k * 2)), int(round(p2[1] - 5)), cols[-1])
        put(layer, int(round(p3[0] + k * 2)), int(round(p3[1] - 3)), cols[-1])
    commit_layer(target, layer, max_y=base_y + 4, outline_col="k")


def _draw_leviathan_head_rotated(
    target: Canvas,
    hx: float,
    hy: float,
    dir_x: float,
    pitch_deg: float,
    scale: float,
    jaw_open: float,
    ang_wave: float,
    max_y: int | None = None,
) -> None:
    """Kepala Raja Naga Laut Leviathan bersudut tajam mendukung rotasi sudut (untuk intro breach vertikal & full-body!)."""
    layer = new_canvas(len(target[0]), len(target))
    rad = math.radians(pitch_deg)

    def P(dx: float, dy: float) -> Pt:
        return _rot_pt(hx, hy, dx * scale, dy * scale, rad, dir_x)

    # 1. Sirip pipi api berselaput mengembang di belakang rahang
    cheek_specs = [
        ((-6, -8), (-28, -18)),
        ((-8, -1), (-32, -4)),
        ((-6, 6), (-26, 12)),
    ]
    for k in range(len(cheek_specs) - 1):
        b0, t0 = P(*cheek_specs[k][0]), P(*cheek_specs[k][1])
        b1, t1 = P(*cheek_specs[k + 1][0]), P(*cheek_specs[k + 1][1])
        dip = ((t0[0] + t1[0]) * 0.36 + (b0[0] + b1[0]) * 0.14, (t0[1] + t1[1]) * 0.36 + (b0[1] + b1[1]) * 0.14)
        fill_polygon_shaded(layer, [b0, t0, dip, t1, b1], ("d2", "f0", "f1", "f2"), light_dir=(-0.5, -0.85), dither=0.18)
    for b, t in cheek_specs:
        fill_line_thick(layer, P(*b), P(*t), "g2", radius=0.85 * scale)

    # 2. Rongga mulut tungku lava menyala + rahang bawah berengsel tajam
    j_drop = 3.5 + jaw_open * 16.5
    mouth_poly = [P(4, 1), P(42, -1), P(38, 8 + j_drop), P(5, 11 + j_drop * 0.3)]
    fill_polygon_shaded(layer, mouth_poly, ("f0", "f1", "f2", "f3"), light_dir=(0.0, 0.2), dither=0.14)
    lower_jaw = [
        P(-2, 8), P(12, 11 + j_drop * 0.35), P(40, 7 + j_drop),
        P(44, 10 + j_drop), P(32, 16 + j_drop * 0.88), P(12, 17 + j_drop * 0.38), P(-6, 13),
    ]
    fill_polygon_shaded(layer, lower_jaw, ("d0", "d2", "g1", "g2", "g3"), light_dir=(-0.5, 0.8), dither=0.18)

    # 3. Tengkorak & moncong naga laut runcing bertanduk hidung
    upper_skull = [
        P(-14, -4), P(-6, -14), P(14, -15), P(26, -9), P(41, -8),
        P(46, -13), P(48, -4), P(43, 2), P(27, 3), P(10, 4), P(-10, 7),
    ]
    fill_polygon_shaded(
        layer, upper_skull, ("d0", "d1", "d2", "d3", "d4", "d5"),
        light_dir=(-0.55, -0.82), dither=0.22, rim_col="f2", rim_dir=(-dir_x, -1.0),
    )
    brow_plate = [P(4, -14), P(23, -11), P(25, -6), P(8, -8)]
    fill_polygon_shaded(layer, brow_plate, ("g0", "g1", "g2", "g3"), light_dir=(-0.5, -0.85), dither=0.12)

    # 4. Sepasang Tanduk Sabit Raja Naga Beralur
    horn_main = [P(4, -13), P(-10, -25), P(-28, -33), P(-44, -26), P(-28, -25), P(-14, -18), P(-2, -9)]
    fill_polygon_shaded(layer, horn_main, ("g0", "g1", "g2", "g3"), light_dir=(-0.5, -0.88), dither=0.15)
    horn_sub = [P(-4, -10), P(-19, -17), P(-34, -14), P(-21, -10), P(-6, -5)]
    fill_polygon_shaded(layer, horn_sub, ("g0", "g1", "g2"), light_dir=(-0.5, -0.88), dither=0.15)

    # 5. Taring bergerigi & mata api celah vertikal
    for fx, fl in ((41, 7.5), (33, 6.0), (25, 5.0), (18, 4.0)):
        fill_polygon_shaded(layer, [P(fx - 1.5, 1), P(fx + 1.3, 1), P(fx - 0.5, 1 + fl)], ("g2", "g3", "f3"), dither=0.05)
    for fx, fl in ((37, 5.0), (29, 4.2), (21, 3.8)):
        u_f = (fx - 4.0) / 38.0
        by = 8.0 + u_f * j_drop
        fill_polygon_shaded(layer, [P(fx - 1.1, by), P(fx + 1.1, by), P(fx + 0.3, by - fl)], ("g2", "g3"), dither=0.05)
    eye_poly = [P(14, -6.5), P(24, -7.5), P(22, -2.5), P(15, -3.0)]
    fill_polygon_shaded(layer, eye_poly, ("f0", "f2", "f3"), light_dir=(0.0, -0.8), dither=0.05)
    fill_line_thick(layer, P(19, -6.8), P(19, -2.8), "k", radius=0.6 * scale)

    # 6. Kumis naga berkibar S-curve
    w_sw = math.sin(ang_wave) * 4.5
    whisker = sample_cubic(P(40, -2), P(32, -16 + w_sw * 0.4), P(12, -22 - w_sw * 0.5), P(-14, -17 + w_sw), steps=16)
    draw_sculpted_ribbon(layer, whisker, lambda t: 1.5 * scale * (1.0 - t * 0.55), ("f0", "f2", "f3"))

    commit_layer(target, layer, max_y=max_y, outline_col="k")


def _draw_umibozu_head(
    target: Canvas,
    cx: float,
    hy: float,
    ang: float,
    thrash: bool,
    eye_open: float = 1.0,
    max_y: int | None = None,
) -> None:
    """Kepala gundul Yokai Umibozu 32-titik halus ber-rim bulan + mata almond emas menyala."""
    w, h = len(target[0]), len(target)
    head = new_canvas(w, h)
    skull_poly: list[Pt] = []
    for k in range(32):
        th = (k / 32.0) * math.pi * 2.0
        ca, sa = math.cos(th), math.sin(th)
        rx = 34.0 if sa < 0 else (34.0 - sa * 13.5)
        ry = 35.5 if sa < 0 else 30.0
        skull_poly.append((cx + ca * rx, hy + sa * ry))
    fill_polygon_shaded(
        head, skull_poly, ("s0", "s0", "s1", "s2", "s3", "s4"),
        light_dir=(-0.66, -0.74), dither=0.28, rim_col="s5", rim_dir=(-1.0, -1.0),
    )
    for side in (-1.0, 1.0):
        cheek = [(cx + side * 22, hy + 10), (cx + side * 11, hy + 15), (cx + side * 15, hy + 22), (cx + side * 22, hy + 15)]
        fill_polygon_shaded(head, cheek, ("s0", "s0"), dither=0.0)
        ex = cx + side * 13.5
        ey = hy + 3.0
        sc_e = (1.22 if thrash else 1.0) * max(0.25, eye_open)
        sock = [
            (ex - side * 10, ey + 1.5), (ex - side * 4, ey - 5.0 * eye_open),
            (ex + side * 6, ey - 6.4 * eye_open), (ex + side * 11, ey - 3.2 * eye_open),
            (ex + side * 5, ey + 3.2 * eye_open), (ex - side * 5, ey + 4.4 * eye_open),
        ]
        fill_polygon_shaded(head, sock, ("k", "k"), dither=0.0)
        eye_poly = [
            (ex - side * 8.0 * sc_e, ey + 1.0 * sc_e), (ex - side * 2.2 * sc_e, ey - 3.0 * sc_e),
            (ex + side * 4.2 * sc_e, ey - 4.2 * sc_e), (ex + side * 9.0 * sc_e, ey - 2.2 * sc_e),
            (ex + side * 3.8 * sc_e, ey + 1.8 * sc_e), (ex - side * 2.8 * sc_e, ey + 2.8 * sc_e),
        ]
        fill_polygon_shaded(head, eye_poly, ("e0", "e1", "e2", "e3"), light_dir=(0.0, -0.5), dither=0.12)
        if not thrash:
            fill_line_thick(head, (ex + side * 0.5, ey - 2.6 * eye_open), (ex + side * 0.5, ey + 2.0 * eye_open), "e0", radius=0.6)
        else:
            flare = [
                (ex + side * 2, ey - 1.5), (ex + side * 21, ey - 9.0 + math.sin(ang) * 2.0),
                (ex + side * 13, ey - 1.0), (ex + side * 19, ey - 3.0), (ex + side * 4, ey + 2.0),
            ]
            fill_polygon_shaded(head, flare, ("e1", "e2", "e3"), light_dir=(-side, 0.0), dither=0.10)
    commit_layer(target, head, max_y=max_y, outline_col="k")


# ============================================================================
# A1. FULL-BODY UMIBOZU (288x208, 4 frames) — Utuh Kepala s/d Ekor Kabut Jubah!
# ============================================================================

def draw_umibozu_full_frame(phase: int) -> Image.Image:
    w, h = 288, 208
    c = new_canvas(w, h)
    ang = phase * (math.pi * 0.5)
    bob = math.sin(ang) * 3.0
    sway = math.cos(ang) * 4.5
    cx = 144.0

    # 1. Ekor Kabut Phantom Abyssal & Jubah Tinta Bawah (mengalir utuh ke bawah, NOL potongan datar!)
    tail_layer = new_canvas(w, h)
    # Ekor kabut wraith berliuk anggun meruncing ke ujung bawah (y = 128 -> 200)
    mist_spine = sample_cubic(
        (cx, 126 + bob),
        (cx - 12 + sway * 0.5, 152 + bob),
        (cx + 18 - sway * 0.8, 178 + bob),
        (cx - 10 + sway * 1.4, 200),
        steps=28,
    )
    draw_sculpted_ribbon(
        tail_layer, mist_spine,
        lambda t: 48.0 * (1.0 - t) ** 0.85 + 2.5,
        ("b0", "s0", "s1", "s2", "v1"),
        light_dir=(-0.6, -0.8),
    )
    # 5 lidah kain jubah koyak bergerigi berkibar mengelilingi pinggul (tattered wraith hem!)
    for side in (-1.0, 1.0):
        for idx_t, (ox, len_y, out_x) in enumerate(((46, 54, 22), (26, 66, 12))):
            fl = math.sin(ang + idx_t * 1.3 + side) * 6.0
            rag = [
                (cx + side * (ox - 10), 118 + bob),
                (cx + side * (ox + 12), 118 + bob),
                (cx + side * (ox + out_x) + fl, 118 + bob + len_y),
                (cx + side * (ox - 4) + fl * 0.6, 118 + bob + len_y - 16),
            ]
            fill_polygon_shaded(tail_layer, rag, ("s0", "v0", "v1", "s3"), light_dir=(-0.6, -0.8), dither=0.22)
    # Pita kabut cyan halus melingkar di ujung ekor roh
    wisp_t = sample_cubic((cx - 20, 154 + bob), (cx + 14 + sway, 168 + bob), (cx - 16 - sway, 184), (cx + 8 + sway, 196), steps=18)
    draw_sculpted_ribbon(tail_layer, wisp_t, lambda t: 2.6 * (1.0 - t * 0.65), ("h0", "h1", "h2"))
    commit_layer(c, tail_layer, outline_col="k")

    # 2. Mantel Bahu & Tubuh Utama + Selempang Kesa Ungu + Kalung Tasbih Juzu & Jimat Ofuda!
    torso = new_canvas(w, h)
    left_sh = sample_cubic((cx - 52, 134 + bob), (cx - 66, 102 + bob), (cx - 54, 70 + bob), (cx - 20, 62 + bob), steps=14)
    right_sh = sample_cubic((cx + 22, 62 + bob), (cx + 56, 70 + bob), (cx + 68, 102 + bob), (cx + 52, 134 + bob), steps=14)
    hem_b = sample_cubic((cx + 52, 134 + bob), (cx + 20, 146 + bob), (cx - 20, 146 + bob), (cx - 52, 134 + bob), steps=10)
    fill_polygon_shaded(
        torso, left_sh + right_sh + hem_b,
        ("s0", "s0", "s1", "s2", "s3"), light_dir=(-0.62, -0.78), dither=0.26, rim_col="s4", rim_dir=(-1.0, -1.0),
    )
    # Selempang kesa ungu diagonal + sabuk pinggang biksu (obi)
    kesa = [
        (cx - 48, 74 + bob), (cx - 20, 64 + bob), (cx + 54, 118 + bob),
        (cx + 46, 138 + bob), (cx + 12, 142 + bob), (cx - 54, 96 + bob),
    ]
    fill_polygon_shaded(torso, kesa, ("v0", "v0", "v1", "v2"), light_dir=(-0.6, -0.8), dither=0.24)
    # Sabuk pinggang biksu (obi) melengkung organik mengikuti volume tubuh + simpul tali di tengah
    obi_top = sample_cubic((cx - 50, 122 + bob), (cx - 18, 130 + bob), (cx + 18, 130 + bob), (cx + 50, 122 + bob), steps=12)
    obi_bot = sample_cubic((cx + 46, 133 + bob), (cx + 16, 141 + bob), (cx - 16, 141 + bob), (cx - 46, 133 + bob), steps=12)
    fill_polygon_shaded(torso, obi_top + obi_bot, ("o0", "o1", "o2"), light_dir=(-0.4, -0.9), dither=0.18)
    commit_layer(c, torso, outline_col="k")

    # Tasbih Juzu + Jimat Ofuda Cyan
    juzu_pts = sample_cubic((cx - 40, 68 + bob), (cx - 28, 106 + bob), (cx + 28, 106 + bob), (cx + 42, 66 + bob), steps=10)
    for bi in range(1, 10):
        bx, by = juzu_pts[bi]
        is_c = bi == 5
        bl = new_canvas(w, h)
        r = 7.0 if is_c else (5.5 - abs(bi - 5) * 0.38)
        bp = [(bx + math.cos(a) * r, by + math.sin(a) * r * 0.92) for a in (k * math.pi / 6.0 for k in range(12))]
        if is_c:
            fill_polygon_shaded(bl, bp, ("o0", "o1", "o2"), light_dir=(-0.5, -0.8), dither=0.15)
            fl_o = math.sin(ang) * 1.8
            ofuda = [(bx - 4.4, by + 3.5), (bx + 4.4, by + 3.5), (bx + 5.5 + fl_o, by + 22), (bx + fl_o, by + 26), (bx - 5.2 + fl_o, by + 21.5)]
            fill_polygon_shaded(bl, ofuda, ("h0", "h1", "h2", "h3"), light_dir=(-0.3, -0.9), dither=0.15)
            for ky in range(int(by + 7), int(by + 20), 4):
                fill_line_thick(bl, (bx - 2.0 + fl_o * 0.4, ky), (bx + 2.0 + fl_o * 0.4, ky), "k", radius=0.55)
        else:
            fill_polygon_shaded(bl, bp, ("s0", "o0", "o1", "o2"), light_dir=(-0.6, -0.78), dither=0.18)
        commit_layer(c, bl, outline_col="k")

    # 3. Kepala Yokai Umibozu
    _draw_umibozu_head(c, cx, 42.0 + bob, ang, thrash=False)

    # 4. Dua Tangan Cakar Asimetris Utuh (Kiri terangkat memanggil api, Kanan mencengkeram ke samping-bawah)
    for side, wrist, f_specs in (
        (
            -1.0,
            (cx - 94.0, 76.0 + bob - math.sin(ang) * 4.5),
            ((-11, -5, -22, -16, -26, -29), (-4, -9, -10, -23, -6, -36), (2, -9, 4, -23, 11, -33), (8, -5, 16, -14, 22, -21)),
        ),
        (
            1.0,
            (cx + 94.0, 114.0 + bob + math.cos(ang) * 4.5),
            ((-6, 6, -13, 16, -15, 26), (2, 7, 2, 19, 6, 28), (9, 5, 17, 14, 24, 21), (13, 0, 23, 4, 30, 9)),
        ),
    ):
        al = new_canvas(w, h)
        pts = sample_cubic(
            (cx + side * 48, 96 + bob),
            (cx + side * 74, (112 if side < 0 else 92) + bob),
            (cx + side * 92, (104 if side < 0 else 100) + bob),
            wrist,
            steps=22,
        )
        draw_sculpted_ribbon(al, pts, lambda t: 12.5 - t * 3.8, ("s0", "s1", "s2", "s3", "s4"), light_dir=(-0.6, -0.8))
        palm = [
            (wrist[0] - 9, wrist[1] - 7), (wrist[0] + 10, wrist[1] - 7),
            (wrist[0] + 11, wrist[1] + 7), (wrist[0] - 9, wrist[1] + 7),
        ]
        fill_polygon_shaded(al, palm, ("s0", "s1", "s2", "s4"), light_dir=(-0.6, -0.8), dither=0.18)
        for bx, by, mx, my, tx, ty in f_specs:
            fp = [
                (wrist[0] + bx - 2.0, wrist[1] + by),
                (wrist[0] + mx - 1.8, wrist[1] + my),
                (wrist[0] + tx, wrist[1] + ty),
                (wrist[0] + mx + 2.0, wrist[1] + my + 2),
                (wrist[0] + bx + 2.0, wrist[1] + by + 2),
            ]
            fill_polygon_shaded(al, fp, ("s0", "s2", "s4", "s5"), light_dir=(-0.6, -0.8), dither=0.15)
        commit_layer(c, al, outline_col="k")

    # 5. Lima Api Arwah Hitodama mengorbit bebas di sekitar tubuh utuh!
    for ox, oy, sc, off in ((44, 34, 0.95, 0.0), (242, 34, 0.92, 1.8), (94, 20, 0.80, 3.2), (196, 22, 0.82, 4.7), (222, 152, 0.78, 2.5)):
        _draw_hitodama_flame(c, ox + math.cos(ang + off) * 3.0, oy + math.sin(ang + off) * 3.5, sc, sway=math.sin(ang + off) * 2.8)

    return canvas_to_image(c, UMIBOZU_PAL)


# ============================================================================
# A2. FULL-BODY HYDRA (304x192, 4 frames) — Utuh 5 Kepala + Torso + Kaki + Ekor!
# ============================================================================

def draw_hydra_full_frame(phase: int) -> Image.Image:
    w, h = 304, 192
    c = new_canvas(w, h)
    ang = phase * (math.pi * 0.5)
    bob = math.sin(ang) * 2.2
    cx = 152.0

    # 1. EKOR NAGA LAUT KOLOSAL MELINGKAR UTUH DI BAWAH TUBUH (bersisik berlian + sirip punggung crimson!)
    tail_layer = new_canvas(w, h)
    tail_pts = sample_cubic(
        (cx - 26, 136 + bob),
        (cx - 98, 154 + bob),
        (cx - 18, 188 + bob),
        (cx + 88, 162 + bob + math.sin(ang) * 5.0),
        steps=40,
    )
    draw_webbed_fin(
        tail_layer, tail_pts, 1.0, 6, 35, 13.0, 9,
        ("r0", "r1", "r2"), "b0", "r2", lambda t: 15.0 * (1.0 - t * 0.72),
    )
    draw_sculpted_ribbon(
        tail_layer, tail_pts, lambda t: 15.5 * (1.0 - t * 0.75) + 2.2,
        ("b0", "b1", "t2", "t3", "t4"), belly_ramp=("c0", "c1", "c2", "c3"),
        belly_side=-1.0, scale_mode="diamond", scute_step=5,
    )
    # Bilah ujung ekor berduri crimson tajam
    tx, ty = tail_pts[-1]
    spade = [(tx - 4, ty - 3), (tx + 18, ty - 11), (tx + 10, ty + 2), (tx + 16, ty + 11), (tx - 3, ty + 4)]
    fill_polygon_shaded(tail_layer, spade, ("r0", "r1", "r2"), light_dir=(-0.4, -0.8), dither=0.15)
    commit_layer(c, tail_layer, outline_col="k")

    # 2. DUA LEHER & KEPALA BELAKANG (palet bayangan dalam untuk kedalaman 2.5D!)
    back_heads = [
        ((cx - 38, 120 + bob), (cx - 68, 96 + bob), (cx - 102, 76 + bob), (46.0, 66.0 + bob), -1.0, -12.0, 0.84, 0.4),
        ((cx + 38, 120 + bob), (cx + 72, 94 + bob), (cx + 102, 72 + bob), (258.0, 58.0 + bob), 1.0, -16.0, 0.85, 2.2),
    ]
    for base, c1, c2, hpos, dir_x, pitch, sc, p_off in back_heads:
        swx = math.sin(ang + p_off) * 4.0
        swy = math.cos(ang + p_off) * 2.8
        hx, hy = hpos[0] + swx, hpos[1] + swy
        nl = new_canvas(w, h)
        pts = sample_cubic(base, (c1[0] - swx * 0.3, c1[1]), (c2[0] + swx * 0.4, c2[1]), (hx, hy), steps=28)
        draw_webbed_fin(nl, pts, -dir_x, 5, 23, 8.5 * sc, 6, ("r0", "r1"), "b0", "r2", lambda t: (10.5 - t * 3.8) * sc)
        draw_sculpted_ribbon(nl, pts, lambda t: (10.5 - t * 3.8) * sc, ("b0", "b1", "b2", "b3"), belly_ramp=("c0", "c1"), belly_side=dir_x, scale_mode="diamond")
        commit_layer(c, nl, outline_col="k")
        _draw_sculpted_hydra_head(c, hx, hy, dir_x, pitch, sc, 0.22, False, True, False, phase, h - 2)

    # 3. TORSO NAGA BEROTOT UTUH + DUA KAKI BERCALAR BERSELAPUT DI KIRI & KANAN PINGGUL!
    body = new_canvas(w, h)
    torso_poly = [
        (cx - 56, 124 + bob), (cx - 46, 102 + bob), (cx - 18, 94 + bob),
        (cx + 18, 94 + bob), (cx + 46, 102 + bob), (cx + 56, 124 + bob),
        (cx + 48, 146 + bob), (cx + 24, 156 + bob), (cx - 24, 156 + bob), (cx - 48, 146 + bob),
    ]
    fill_polygon_shaded(body, torso_poly, ("t0", "t1", "t2", "t3", "t4"), light_dir=(-0.55, -0.82), dither=0.25)
    belly_poly = [
        (cx - 28, 104 + bob), (cx + 28, 104 + bob),
        (cx + 34, 134 + bob), (cx + 18, 154 + bob),
        (cx - 18, 154 + bob), (cx - 34, 134 + bob),
    ]
    fill_polygon_shaded(body, belly_poly, ("c0", "c1", "c2", "c3"), light_dir=(-0.4, -0.9), dither=0.20)
    for sy in range(int(112 + bob), int(152 + bob), 7):
        fill_line_thick(body, (cx - 24, sy), (cx + 24, sy), "c0", radius=0.65)
    commit_layer(c, body, outline_col="k")

    # Sepasang kaki/sirip bercakar naga laut kekar di samping torso (membuat full-body Hydra berwibawa!)
    for side in (-1.0, 1.0):
        leg = new_canvas(w, h)
        l_sway = math.sin(ang + side) * 3.0
        leg_pts = sample_cubic(
            (cx + side * 40, 126 + bob),
            (cx + side * 66, 134 + bob),
            (cx + side * 78, 148 + bob + l_sway * 0.5),
            (cx + side * 74, 166 + bob + l_sway),
            steps=18,
        )
        draw_sculpted_ribbon(leg, leg_pts, lambda t: 11.0 - t * 3.5, ("t0", "t1", "t2", "t3", "t4"), scale_mode="diamond")
        fx, fy = leg_pts[-1]
        # Selaput sirip crimson di antara 3 cakar gading tajam
        claws = [(fx + side * 14, fy + 4), (fx + side * 8, fy + 14), (fx - side * 4, fy + 15)]
        fill_polygon_shaded(leg, [(fx, fy), claws[0], claws[1], claws[2]], ("r0", "r1", "r2"), dither=0.15)
        for cx_c, cy_c in claws:
            fill_line_thick(leg, (fx, fy), (cx_c, cy_c), "c3", radius=1.2)
        commit_layer(c, leg, outline_col="k")

    # 4. TIGA LEHER & KEPALA DEPAN FOKAL (termasuk ALPHA KING bermahkota emas di tengah!)
    front_heads = [
        ((cx - 22, 118 + bob), (cx - 58, 90 + bob), (cx - 24, 58 + bob), (92.0, 38.0 + bob), -1.0, -18.0, 0.94, 3.1, False),
        ((cx + 22, 118 + bob), (cx + 62, 92 + bob), (cx + 34, 62 + bob), (212.0, 44.0 + bob), 1.0, 16.0, 0.94, 4.6, False),
        ((cx - 2, 116 + bob), (cx - 26, 82 + bob), (cx + 18, 56 + bob), (150.0, 30.0 + bob), 1.0, -20.0, 1.16, 0.9, True),
    ]
    for base, c1, c2, hpos, dir_x, pitch, sc, p_off, is_alpha in front_heads:
        swx = math.sin(ang + p_off) * 4.5
        swy = math.cos(ang + p_off) * 3.0
        hx, hy = hpos[0] + swx, hpos[1] + swy
        nl = new_canvas(w, h)
        pts = sample_cubic(base, (c1[0] - swx * 0.4, c1[1]), (c2[0] + swx * 0.4, c2[1]), (hx, hy), steps=30)
        draw_webbed_fin(nl, pts, -dir_x, 4, 24, (11.5 if is_alpha else 9.0) * sc, 7, ("r0", "r1", "r2"), "t0", "r2", lambda t: (12.0 - t * 4.0) * sc)
        draw_sculpted_ribbon(nl, pts, lambda t: (12.0 - t * 4.0) * sc, ("t0", "t1", "t2", "t3", "t4"), belly_ramp=("c0", "c1", "c2", "c3"), belly_side=dir_x, scale_mode="diamond", scute_step=5)
        commit_layer(c, nl, outline_col="k")
        jaw = 0.22 + 0.20 * max(0.0, math.sin(ang + p_off))
        _draw_sculpted_hydra_head(c, hx, hy, dir_x, pitch, sc, jaw, is_alpha, False, False, phase, h - 2)

    return canvas_to_image(c, HYDRA_PAL)


# ============================================================================
# A3. FULL-BODY LEVIATHAN (320x176, 4 frames) — SATU TUBUH NAGA S-CURVE UTUH!
# ============================================================================

def draw_leviathan_full_frame(phase: int) -> Image.Image:
    w, h = 320, 176
    c = new_canvas(w, h)
    ang = phase * (math.pi * 0.5)
    bob = math.sin(ang) * 3.2
    sway = math.cos(ang) * 4.0

    # 1. SATU SPINE S-CURVE TAK TERPUTUS dari ujung ekor kiri -> lengkung bawah -> lengkung atas -> leher -> kepala kanan!
    seg1 = sample_cubic((40, 118 + bob), (64, 156 + bob), (124, 154 - bob), (154, 114 + bob * 0.5), steps=28)
    seg2 = sample_cubic((154, 114 + bob * 0.5), (184, 72 + bob), (134, 56 - bob), (176, 46 + bob), steps=26)
    seg3 = sample_cubic((176, 46 + bob), (198, 40 + bob), (218, 44 + bob * 0.6), (232, 52 + bob * 0.8), steps=14)
    full_spine = seg1[:-1] + seg2[:-1] + seg3

    # Lapisan tubuh naga + sirip layar api kontinu sepanjang punggung + ekor kipas api di pangkal kiri!
    body_layer = new_canvas(w, h)
    # Sirip layar api sepanjang lengkung punggung (selaput oranye-emas bergerigi!)
    draw_webbed_fin(
        body_layer, full_spine, -1.0, 6, len(full_spine) - 10, 20.0, 14,
        ("d2", "f0", "f1", "f2", "f3"), "d0", "f3",
        lambda t: 6.0 + math.sin(t * math.pi * 0.85) * 12.5,
    )
    draw_sculpted_ribbon(
        body_layer, full_spine,
        lambda t: 5.8 + math.sin(min(1.0, t * 1.08) * math.pi) * 13.0 + (3.2 if t > 0.72 else 0.0),
        ("d0", "d1", "d2", "d3", "d4", "d5"),
        belly_ramp=("g0", "g1", "g2", "g3"),
        belly_side=1.0,
        scale_mode="volcanic",
        glow_col="f2",
        scute_step=5,
    )
    # Ekor kipas api berselaput megah di ujung kiri (seg1[0], mengarah ke kiri-atas!)
    etx, ety = full_spine[0]
    rays = [
        (etx - 24, ety - 26 + sway * 0.4),
        (etx - 32, ety - 8 + sway * 0.3),
        (etx - 30, ety + 12 + sway * 0.2),
        (etx - 16, ety + 26 + sway * 0.2),
        (etx - 2, ety + 24),
    ]
    for k in range(len(rays) - 1):
        t0, t1 = rays[k], rays[k + 1]
        dip = ((t0[0] + t1[0]) * 0.36 + etx * 0.28, (t0[1] + t1[1]) * 0.36 + ety * 0.28)
        fill_polygon_shaded(body_layer, [(etx, ety), t0, dip, t1], ("d2", "f0", "f1", "f2", "f3"), light_dir=(-0.4, -0.9), dither=0.20)
    for rx, ry in rays:
        fill_line_thick(body_layer, (etx, ety), (rx, ry), "g2", radius=0.95)
        put(body_layer, int(round(rx)), int(round(ry)), "f3")
    commit_layer(c, body_layer, outline_col="k")

    # 2. SEPASANG KAKI-SIRIP DEPAN & SIRIP PANGGUL BERCALAR API (menyatu mulus ke bahu & pinggul!)
    for origin, end_p, sc_l in (
        ((186.0, 52.0 + bob), (214.0, 94.0 + bob + math.sin(ang) * 3.5), 1.02),  # Kaki-sirip depan menyatu bahu!
        ((106.0, 138.0 + bob), (126.0, 158.0 - bob * 0.5), 0.84),                 # Sirip-cakar panggul (aman di y<=168!)
    ):
        ll = new_canvas(w, h)
        l_pts = sample_cubic(origin, (origin[0] + 4, origin[1] + 18 * sc_l), (end_p[0] - 8, end_p[1] - 10), end_p, steps=16)
        draw_sculpted_ribbon(ll, l_pts, lambda t: (8.5 - t * 3.0) * sc_l, ("d0", "d1", "d2", "d3", "d4"), scale_mode="volcanic")
        fx, fy = end_p
        # Sirip selaput api & 3 cakar emas tajam
        claws = [(fx + 14 * sc_l, fy - 2), (fx + 10 * sc_l, fy + 10 * sc_l), (fx - 2, fy + 11 * sc_l)]
        fill_polygon_shaded(ll, [(fx, fy), claws[0], claws[1], claws[2]], ("f0", "f1", "f2"), dither=0.14)
        for cx_c, cy_c in claws:
            fill_line_thick(ll, (fx, fy), (cx_c, cy_c), "g3", radius=1.1 * sc_l)
        commit_layer(c, ll, outline_col="k")

    # 3. KEPALA RAJA NAGA LAUT LEVIATHAN DI KANAN-ATAS!
    hx, hy = full_spine[-1]
    _draw_leviathan_head_rotated(
        c, hx, hy, dir_x=1.0, pitch_deg=-8.0 + math.sin(ang) * 4.0,
        scale=1.02, jaw_open=0.28 + 0.16 * max(0.0, math.sin(ang)), ang_wave=ang,
    )

    # 4. Bara api kecil berkilau di sekitar tubuh utuh
    em = new_canvas(w, h)
    for i_e, (ex, ey) in enumerate(((72, 92), (132, 32), (264, 24), (274, 88), (88, 162))):
        if (i_e + phase) % 2 == 0:
            put(em, ex, ey - (phase * 2), "f3")
            put(em, ex + 1, ey - (phase * 2), "f1")
    commit_layer(c, em, outline_col="k")

    return canvas_to_image(c, LEVIATHAN_PAL)


# ============================================================================
# B1. UMIBOZU 16-FRAME INTRO_BITE (320x176, 4x4 = 16 frames)
#     Act 1 (0-3): Mata emas mengintip di permukaan air gelap + umpan di kanan
#     Act 2 (4-7): Kepala menjulang, Hitodama menyala, cakar kiri raksasa muncul membidik umpan
#     Act 3 (8-11): CAKAR MENYAMBAR & MEREMAS UMPAN! Cipratan air dahsyat + kilatan mata api!
#     Act 4 (12-15): Bahu kesa, tasbih juzu, ofuda menyala & ombak Hokusai bangkit penuh!
# ============================================================================

def draw_umibozu_intro_frame(f: int) -> Image.Image:
    w, h = 320, 176
    max_y = 156
    c = new_canvas(w, h)
    ang = f * (math.pi * 0.25)
    cx = 156.0
    bait_x, bait_y = 198.0, 148.0

    # Progres kemunculan bertahap di 4 babak
    if f <= 3:
        # Babak 1: Hanya riak gelap & dua mata emas perlahan naik mengintai umpan!
        t = f / 3.0
        _draw_bait_bobber(c, bait_x, bait_y + math.sin(f * 1.5) * 1.5, 0.0, "e2", "e0")
        head_y = 164.0 - t * 22.0
        _draw_umibozu_head(c, cx - 16.0, head_y, ang, thrash=False, eye_open=0.35 + t * 0.65, max_y=max_y)
        # 1-2 api arwah kecil mulai muncul di atas kepala
        if f >= 2:
            _draw_hitodama_flame(c, cx - 58, 128 - (f - 2) * 14, 0.72, sway=math.sin(ang) * 2.0)
        draw_organic_wave_foam(c, w, 158, f % 4, thrash=False, cols=("w0", "w1", "w2", "w4"))
        return canvas_to_image(c, UMIBOZU_PAL)

    if f <= 7:
        # Babak 2: Kepala naik tinggi, Hitodama menyala, CAKAR RAKSASA menerjang naik membidik umpan!
        t = (f - 4) / 3.0
        _draw_bait_bobber(c, bait_x, bait_y + math.sin(f * 2.5) * 2.5, 0.0, "e2", "e0")
        head_y = 136.0 - t * 52.0
        # Bahu kokoh menyambung mulus ke leher di bawah kepala (tanpa celah melayang di Frame 7!)
        sh = new_canvas(w, h)
        sh_p = sample_cubic((cx - 76, max_y + 2), (cx - 60, head_y + 12), (cx + 56, head_y + 12), (cx + 74, max_y + 2), steps=16)
        fill_polygon_shaded(sh, sh_p, ("s0", "s1", "s2", "s3"), light_dir=(-0.6, -0.8), dither=0.25)
        commit_layer(c, sh, max_y=max_y, outline_col="k")
        _draw_umibozu_head(c, cx - 8.0, head_y, ang, thrash=(f >= 6), eye_open=1.0, max_y=max_y)

        # Cakar raksasa melengkung naik tinggi di atas umpan (antisipasi menyambar!)
        claw_l = new_canvas(w, h)
        wx = 236.0 - t * 24.0
        wy = 152.0 - math.sin(t * math.pi * 0.65) * 86.0
        arm_pts = sample_cubic((cx + 38, max_y + 6), (cx + 78, 128 - t * 24), (wx + 24, wy + 22), (wx, wy), steps=20)
        draw_sculpted_ribbon(claw_l, arm_pts, lambda u: 13.5 - u * 4.0, ("s0", "s1", "s2", "s3", "s4"))
        palm = [(wx - 11, wy - 8), (wx + 12, wy - 7), (wx + 12, wy + 8), (wx - 10, wy + 8)]
        fill_polygon_shaded(claw_l, palm, ("s0", "s2", "s4"), dither=0.18)
        for bx, by, tx, ty in ((-8, 6, -24, 24), (-2, 8, -10, 32), (6, 8, 6, 30), (12, 4, 22, 22)):
            fill_polygon_shaded(claw_l, [(wx + bx - 2, wy + by), (wx + tx, wy + ty), (wx + bx + 2, wy + by - 2)], ("s0", "s3", "h2"), dither=0.12)
        commit_layer(c, claw_l, max_y=max_y, outline_col="k")

        for k_h in range(f - 3):
            ox, oy = ((54, 96), (262, 84), (98, 52), (218, 48))[k_h]
            _draw_hitodama_flame(c, ox, oy - t * 14, 0.85, sway=math.sin(ang + k_h) * 2.5)
        draw_organic_wave_foam(c, w, 158, f % 4, thrash=(f >= 6), cols=("w0", "w1", "w2", "w4"))
        return canvas_to_image(c, UMIBOZU_PAL)

    if f <= 11:
        # Babak 3: CAKAR MENGHANTAM & MENYAMBAR UMPAN! Ledakan cipratan air & sinar mata emas ganas!
        t = (f - 8) / 3.0
        head_y = 78.0 - t * 26.0
        if f == 8:
            _draw_bait_bobber(c, bait_x, bait_y + 4, 0.4, "e3", "e1")
        # Ombak Hokusai mulai naik mengapit
        _draw_ukiyoe_wave_crest(c, cx - 50, 96 - t * 20, -1.0, 48 + t * 20, -math.cos(ang) * 3.0, max_y)
        _draw_ukiyoe_wave_crest(c, cx + 52, 92 - t * 20, 1.0, 52 + t * 20, math.cos(ang) * 3.0, max_y)

        # Bahu & selempang kesa naik ke atas
        torso = new_canvas(w, h)
        l_sh = sample_cubic((cx - 76, max_y + 2), (cx - 78, head_y + 68), (cx - 62, head_y + 32), (cx - 22, head_y + 24), steps=14)
        r_sh = sample_cubic((cx + 24, head_y + 24), (cx + 64, head_y + 32), (cx + 80, head_y + 68), (cx + 76, max_y + 2), steps=14)
        fill_polygon_shaded(torso, l_sh + r_sh, ("s0", "s0", "s1", "s2", "s3"), light_dir=(-0.6, -0.8), dither=0.25)
        kesa = [(cx - 52, head_y + 34), (cx - 20, head_y + 26), (cx + 62, head_y + 84), (cx + 46, max_y + 2), (cx - 60, head_y + 62)]
        fill_polygon_shaded(torso, kesa, ("v0", "v1", "v2"), light_dir=(-0.6, -0.8), dither=0.22)
        commit_layer(c, torso, max_y=max_y, outline_col="k")

        _draw_umibozu_head(c, cx, head_y, ang, thrash=True, eye_open=1.0, max_y=max_y)

        # Cakar kanan menghantam titik umpan -> lalu menggenggam & menariknya ke atas!
        claw_r = new_canvas(w, h)
        gx = bait_x + t * 44.0
        gy = 144.0 - t * 22.0
        r_pts = sample_cubic((cx + 50, head_y + 52), (cx + 82, head_y + 58), (gx + 16, gy - 12), (gx, gy), steps=18)
        draw_sculpted_ribbon(claw_r, r_pts, lambda u: 14.0 - u * 4.0, ("s0", "s1", "s2", "s3", "s4"))
        palm = [(gx - 12, gy - 9), (gx + 12, gy - 9), (gx + 12, gy + 9), (gx - 12, gy + 9)]
        fill_polygon_shaded(claw_r, palm, ("s0", "s2", "s4"), dither=0.15)
        # Jari mengepal erat mencengkeram umpan bercahaya!
        for k_f in range(4):
            fx_c = gx - 9 + k_f * 6
            fill_polygon_shaded(claw_r, [(fx_c - 2, gy - 4), (fx_c + 2, gy - 4), (fx_c + 1, gy + 10), (fx_c - 2, gy + 10)], ("s1", "s3", "h2"), dither=0.1)
        if f in (8, 9):
            # Kilau sambaran di kepalan tangan!
            put(claw_r, int(gx), int(gy), "e3")
            put(claw_r, int(gx + 1), int(gy), "e2")
        commit_layer(c, claw_r, max_y=max_y, outline_col="k")

        # Cipratan kolom air besar tepat di lokasi sambaran umpan!
        _draw_water_splash_burst(c, bait_x, max_y, 38.0 + t * 18.0, 56.0 * (1.0 - t * 0.35), ("w0", "w1", "w2", "w4"), f)
        draw_organic_wave_foam(c, w, 158, f % 4, thrash=True, cols=("w0", "w1", "w2", "w4"))
        for ox, oy, off in ((48, 52, 0.0), (268, 46, 1.5), (104, 28, 3.0), (218, 30, 4.4)):
            _draw_hitodama_flame(c, ox, oy + math.sin(ang + off) * 4.0, 0.92, sway=math.sin(ang + off) * 3.0)
        return canvas_to_image(c, UMIBOZU_PAL)

    # Babak 4 (12-15): Kebangkitan Penuh Umibozu — juzu + ofuda menyala + 2 cakar terangkat mengancam!
    from build_saga_mythic_bosses import draw_umibozu_frame  # reuse exact pose continuity!
    return draw_umibozu_frame(4 + (f - 12))


# ============================================================================
# B2. HYDRA 16-FRAME INTRO_BITE (320x160, 4x4 = 16 frames)
#     Act 1 (0-3): Gelembung racun & kepala Alpha mengendap rendah di permukaan air mengintai umpan!
#     Act 2 (4-7): Antisipasi -> TERKAM & GIGIT UMPAN (CHOMP!) + cipratan emerald-putih!
#     Act 3 (8-11): Alpha menjulang tinggi mengaum -> Kepala 2 & 3 lalu 4 & 5 meledak keluar dari air!
#     Act 4 (12-15): Seluruh 5 Kepala mengembang penuh menyemburkan bisa neon-emerald!
# ============================================================================

def draw_hydra_intro_frame(f: int) -> Image.Image:
    w, h = 320, 160
    max_y = 142
    c = new_canvas(w, h)
    ang = f * (math.pi * 0.25)
    cx = 160.0
    bait_x, bait_y = 210.0, 134.0

    if f <= 3:
        # Babak 1: Gelembung emerald + kepala Alpha meluncur rendah di permukaan air mendekati umpan!
        t = f / 3.0
        _draw_bait_bobber(c, bait_x, bait_y + math.sin(f * 1.6) * 1.5, 0.0, "y1", "r1")
        # Riak gelembung bisa hijau di dekat umpan
        bub = new_canvas(w, h)
        for bx_b, by_b in ((124, 138), (156, 136), (186, 139), (140, 133)):
            if (bx_b + f) % 2 == 0:
                put(bub, bx_b, by_b - f * 2, "v1")
                put(bub, bx_b + 1, by_b - f * 2, "v2")
        commit_layer(c, bub, max_y=max_y, outline_col="k")
        # Kepala Alpha mengendap rendah dari kiri menuju kanan (mengintai umpan!)
        hx = 92.0 + t * 56.0
        hy = 132.0 - t * 14.0
        nl = new_canvas(w, h)
        pts = sample_cubic((54, 146), (72, 136), (hx - 24, hy + 6), (hx, hy), steps=18)
        draw_sculpted_ribbon(nl, pts, lambda u: 11.5 - u * 2.5, ("t0", "t1", "t2", "t3", "t4"), belly_ramp=("c0", "c1", "c2"), belly_side=1.0, scale_mode="diamond")
        commit_layer(c, nl, max_y=max_y, outline_col="k")
        _draw_sculpted_hydra_head(c, hx, hy, 1.0, -4.0 + t * 6.0, 1.15, 0.12 + t * 0.45, True, False, False, f % 4, max_y)
        draw_organic_wave_foam(c, w, 144, f % 4, thrash=False, cols=("w0", "w1", "w2", "w4"))
        return canvas_to_image(c, HYDRA_PAL)

    if f <= 7:
        # Babak 2: F4 mundur ancang-ancang -> F5 TERKAM UMPAN! -> F6-F7 mengoyak & mengangkat ke langit!
        if f == 4:
            _draw_bait_bobber(c, bait_x, bait_y, 0.0, "y1", "r1")
            hx, hy, pitch, jaw = 134.0, 102.0, -16.0, 0.95
        elif f == 5:
            _draw_bait_bobber(c, bait_x, bait_y + 2, 0.5, "y2", "r2")
            hx, hy, pitch, jaw = 184.0, 118.0, 18.0, 0.12  # CHOMP tepat di posisi umpan!
        elif f == 6:
            hx, hy, pitch, jaw = 176.0, 82.0, -26.0, 0.25  # Menarik ke atas!
        else:
            hx, hy, pitch, jaw = 160.0, 52.0, -24.0, 0.85  # Mengaum tinggi!

        # 2 kepala pengapit mulai menembus permukaan air pada F6-F7!
        if f >= 6:
            rise = 0.45 if f == 6 else 0.85
            for bx, thx, thy, dx_h, pt_h in ((cx - 26, 98.0, 128.0 - rise * 70.0, -1.0, -16.0), (cx + 26, 224.0, 128.0 - rise * 64.0, 1.0, 14.0)):
                nl2 = new_canvas(w, h)
                p2 = sample_cubic((bx, 144), (bx + dx_h * 22, 122), (thx - dx_h * 14, thy + 22), (thx, thy), steps=20)
                draw_sculpted_ribbon(nl2, p2, lambda u: 11.0 - u * 3.0, ("t0", "t1", "t2", "t3", "t4"), belly_ramp=("c0", "c1", "c2"), belly_side=dx_h, scale_mode="diamond")
                commit_layer(c, nl2, max_y=max_y, outline_col="k")
                _draw_sculpted_hydra_head(c, thx, thy, dx_h, pt_h, 0.94, 0.65, False, False, False, f % 4, max_y)

        # Leher & kepala Alpha
        nl = new_canvas(w, h)
        pts = sample_cubic((cx - 10, 144), (cx - 34, 112), (hx - 24, hy + 24), (hx, hy), steps=24)
        draw_webbed_fin(nl, pts, -1.0, 4, 20, 12.0, 6, ("r0", "r1", "r2"), "t0", "v1", lambda u: 12.5 - u * 3.5)
        draw_sculpted_ribbon(nl, pts, lambda u: 12.5 - u * 3.5, ("t0", "t1", "t2", "t3", "t4"), belly_ramp=("c0", "c1", "c2", "c3"), belly_side=1.0, scale_mode="diamond")
        commit_layer(c, nl, max_y=max_y, outline_col="k")
        _draw_sculpted_hydra_head(c, hx, hy, 1.0, pitch, 1.20, jaw, True, False, (f == 7), f % 4, max_y)

        if f in (5, 6):
            _draw_water_splash_burst(c, bait_x, max_y, 34.0 + (f - 5) * 16.0, 48.0, ("w0", "w1", "v1", "w4"), f)
        draw_organic_wave_foam(c, w, 144, f % 4, thrash=(f >= 5), cols=("w0", "w1", "w2", "w4"))
        return canvas_to_image(c, HYDRA_PAL)

    if f <= 11:
        # Babak 3: Kepala belakang 4 & 5 + lengkungan ekor meledak keluar dari kedua sisi danau!
        t = (f - 8) / 3.0
        # Back arches rising
        back = new_canvas(w, h)
        dy_r = (1.0 - t) * 34.0
        c_l = sample_cubic((24, 146), (44, 96 + dy_r), (92, 92 + dy_r), (118, 142), steps=24)
        c_r = sample_cubic((202, 142), (228, 90 + dy_r), (274, 94 + dy_r), (296, 146), steps=24)
        draw_sculpted_ribbon(back, c_l, lambda u: 9.5 + math.sin(u * math.pi) * 4.5, ("b0", "b1", "b2", "b3"), scale_mode="diamond")
        draw_sculpted_ribbon(back, c_r, lambda u: 9.5 + math.sin(u * math.pi) * 4.5, ("b0", "b1", "b2", "b3"), scale_mode="diamond")
        commit_layer(c, back, max_y=max_y, outline_col="k")

        # Back heads erupting
        for base, h_end, dir_x, pt_h in (((cx - 46, 142.0), (46.0, 118.0 - t * 44.0), -1.0, -14.0), ((cx + 46, 142.0), (272.0, 112.0 - t * 50.0), 1.0, -18.0)):
            nl = new_canvas(w, h)
            pts = sample_cubic(base, (base[0] + dir_x * 26, 118), (h_end[0] - dir_x * 16, h_end[1] + 20), h_end, steps=22)
            draw_sculpted_ribbon(nl, pts, lambda u: 10.5 - u * 3.5, ("b0", "b1", "b2", "b3"), belly_ramp=("c0", "c1"), belly_side=dir_x, scale_mode="diamond")
            commit_layer(c, nl, max_y=max_y, outline_col="k")
            _draw_sculpted_hydra_head(c, h_end[0], h_end[1], dir_x, pt_h, 0.88, 0.72, False, True, False, f % 4, max_y)

        # Front 3 heads roaring high!
        for base, h_pos, dir_x, pt_h, sc, alpha in (
            ((cx - 24, 138.0), (94.0, 50.0 - t * 6.0), -1.0, -18.0, 1.00, False),
            ((cx + 24, 138.0), (226.0, 56.0 - t * 4.0), 1.0, 16.0, 1.00, False),
            ((cx - 2, 136.0), (156.0, 40.0 - t * 4.0), 1.0, -24.0, 1.22, True),
        ):
            nl = new_canvas(w, h)
            pts = sample_cubic(base, (base[0] + dir_x * 32, 102), (h_pos[0] - dir_x * 18, h_pos[1] + 24), h_pos, steps=26)
            draw_webbed_fin(nl, pts, -dir_x, 4, 22, (12.0 if alpha else 9.5) * sc, 6, ("r0", "r1", "r2"), "t0", "v1", lambda u: (12.5 - u * 4.0) * sc)
            draw_sculpted_ribbon(nl, pts, lambda u: (12.5 - u * 4.0) * sc, ("t0", "t1", "t2", "t3", "t4"), belly_ramp=("c0", "c1", "c2", "c3"), belly_side=dir_x, scale_mode="diamond")
            commit_layer(c, nl, max_y=max_y, outline_col="k")
            _draw_sculpted_hydra_head(c, h_pos[0], h_pos[1], dir_x, pt_h, sc, 0.85, alpha, False, (f >= 10), f % 4, max_y)

        if f in (8, 9):
            _draw_water_splash_burst(c, 64.0, max_y, 26.0, 42.0, ("w0", "w1", "w2", "w4"), f)
            _draw_water_splash_burst(c, 256.0, max_y, 26.0, 42.0, ("w0", "w1", "w2", "w4"), f + 1)
        draw_organic_wave_foam(c, w, 144, f % 4, thrash=True, cols=("w0", "w1", "w2", "w4"))
        return canvas_to_image(c, HYDRA_PAL)

    # Babak 4 (12-15): 5 Kepala mengembang penuh menyemburkan bisa neon-emerald -> seamless ke FIGHTING!
    from build_saga_mythic_bosses import draw_hydra_frame
    return draw_hydra_frame(4 + (f - 12))


# ============================================================================
# B3. LEVIATHAN 16-FRAME INTRO_BITE (320x144, 4x4 = 16 frames)
#     Act 1 (0-3): Air membara merah-oranye, uap mendidih & sirip layar api membelah danau menuju umpan!
#     Act 2 (4-7): VERTICAL FURNACE BREACH! Rahang raksasa menyembul lurus ke atas MENELAN UMPAN!
#     Act 3 (8-11): Rahang mengatup + ledakan uap & bara -> lengkung punggung kiri & ekor kipas api keluar!
#     Act 4 (12-15): Raja Naga Laut tegak penuh menyemburkan napas api vulkanik 16-bit!
# ============================================================================

def draw_leviathan_intro_frame(f: int) -> Image.Image:
    w, h = 320, 144
    max_y = 126
    c = new_canvas(w, h)
    ang = f * (math.pi * 0.25)
    bait_x, bait_y = 192.0, 118.0

    if f <= 3:
        # Babak 1: Sirip layar api vulkanik membelah permukaan air dari kiri menuju umpan + bara mendidih!
        t = f / 3.0
        _draw_bait_bobber(c, bait_x, bait_y + math.sin(f * 2.0) * 1.8, 0.0, "f2", "d4")
        fin_x = 58.0 + t * 92.0
        fl = new_canvas(w, h)
        # Punggung sisik merah menyembul tipis + sirip layar api bergerigi membelah air
        arch = sample_cubic((fin_x - 36, 130), (fin_x - 14, 114 - t * 4), (fin_x + 16, 114 - t * 4), (fin_x + 36, 130), steps=20)
        draw_webbed_fin(fl, arch, -1.0, 3, 17, 22.0 + t * 5.0, 7, ("d2", "f0", "f1", "f2", "f3"), "d0", "f3", lambda u: 8.0)
        draw_sculpted_ribbon(fl, arch, lambda u: 8.0 + math.sin(u * math.pi) * 3.0, ("d0", "d2", "d3", "d4"), scale_mode="volcanic", glow_col="f2")
        commit_layer(c, fl, max_y=max_y, outline_col="k")
        # Uap air & bara api kecil naik di sekitar umpan
        em = new_canvas(w, h)
        for bx_e in (bait_x - 18, bait_x + 12, fin_x + 28):
            put(em, int(bx_e), int(112 - f * 4), "f3")
            put(em, int(bx_e + 1), int(112 - f * 4), "f1")
        commit_layer(c, em, max_y=max_y, outline_col="k")
        draw_organic_wave_foam(c, w, 128, f % 4, thrash=False, cols=("w0", "w1", "w2", "w4"))
        return canvas_to_image(c, LEVIATHAN_PAL)

    if f <= 7:
        # Babak 2: LEVIATHAN MENYEMBUL VERTIKAL DARI BAWAH UMPAN & MENELANNYA BULAT-BULAT!
        t = (f - 4) / 3.0
        if f == 4:
            # Pusaran membara tepat di bawah umpan + ujung moncong mulai memecah air
            _draw_bait_bobber(c, bait_x, bait_y - 3, 0.0, "f3", "d4")
            hx, hy, pitch, jaw = bait_x - 10, 120.0, -72.0, 0.92
        elif f == 5:
            # BREACH VERTIKAL!! Rahang tungku menganga lebar tepat melahap umpan di udara!
            _draw_bait_bobber(c, bait_x, bait_y - 26, 0.2, "f3", "f1")
            hx, hy, pitch, jaw = bait_x - 14, 84.0, -68.0, 1.00
        elif f == 6:
            # CHOMP!! Rahang mengatup rapat menelan umpan sambil membungkuk ke depan!
            hx, hy, pitch, jaw = bait_x - 18, 56.0, -34.0, 0.10
        else:
            # Mengibaskan kepala & mengaum membakar udara!
            hx, hy, pitch, jaw = 166.0, 48.0, -8.0, 0.78

        neck_l = new_canvas(w, h)
        n_pts = sample_cubic((bait_x - 36, 132), (bait_x - 38, 108), (hx - 14, hy + 26), (hx, hy + 6), steps=22)
        draw_webbed_fin(neck_l, n_pts, -1.0, 3, 18, 18.0, 6, ("d2", "f0", "f1", "f2", "f3"), "d0", "f3", lambda u: 18.0 - u * 4.0)
        draw_sculpted_ribbon(neck_l, n_pts, lambda u: 18.0 - u * 4.0, ("d0", "d1", "d2", "d3", "d4", "d5"), belly_ramp=("g0", "g1", "g2", "g3"), belly_side=1.0, scale_mode="volcanic", glow_col="f3")
        commit_layer(c, neck_l, max_y=max_y, outline_col="k")
        _draw_leviathan_head_rotated(c, hx, hy, dir_x=1.0, pitch_deg=pitch, scale=1.02, jaw_open=jaw, ang_wave=ang, max_y=max_y)

        # Ledakan cipratan air mendidih + bara api saat breach!
        _draw_water_splash_burst(c, bait_x - 12, max_y, 38.0 + t * 22.0, 56.0 * (1.0 - t * 0.25), ("w0", "w1", "f2", "w4"), f)
        draw_organic_wave_foam(c, w, 128, f % 4, thrash=True, cols=("w0", "w1", "w2", "w4"))
        return canvas_to_image(c, LEVIATHAN_PAL)

    if f <= 11:
        # Babak 3: Lengkung punggung kiri & sirip layar api keluar, diikuti ekor kipas api di kanan!
        t = (f - 8) / 3.0
        drop_l = (1.0 - t) * 44.0
        # Lengkung kiri muncul dramatis
        left_l = new_canvas(w, h)
        l_arch = sample_cubic((22, 130), (38, 56 + drop_l), (96, 52 + drop_l), (118, 130), steps=28)
        draw_webbed_fin(left_l, l_arch, -1.0, 4, 24, 22.0, 8, ("d2", "f0", "f1", "f2", "f3"), "d0", "f3", lambda u: 10.5 + math.sin(u * math.pi) * 5.5)
        draw_sculpted_ribbon(left_l, l_arch, lambda u: 10.5 + math.sin(u * math.pi) * 5.8, ("b0", "b1", "b2", "d3", "d4"), belly_ramp=("g0", "g1", "g2", "g3"), belly_side=1.0, scale_mode="volcanic", glow_col="f2")
        commit_layer(c, left_l, max_y=max_y, outline_col="k")

        # Ekor kipas api di kanan menyembul pada F9-F11!
        if f >= 9:
            tt = (f - 9) / 2.0
            drop_r = (1.0 - tt) * 56.0
            tail_l = new_canvas(w, h)
            t_pts = sample_cubic((208, 128), (236, 78 + drop_r), (266, 62 + drop_r), (276, 38 + drop_r), steps=24)
            draw_sculpted_ribbon(tail_l, t_pts, lambda u: 12.5 * (1.0 - u * 0.62), ("b0", "b1", "d2", "d3", "d4"), scale_mode="volcanic", glow_col="f1")
            etx, ety = t_pts[-1]
            rays = [(etx - 10, max(10.0, ety - 24)), (etx + 12, max(10.0, ety - 26)), (etx + 28, max(14.0, ety - 12)), (etx + 26, ety + 8), (etx + 12, ety + 22)]
            for k in range(len(rays) - 1):
                t0, t1 = rays[k], rays[k + 1]
                dip = ((t0[0] + t1[0]) * 0.36 + etx * 0.28, (t0[1] + t1[1]) * 0.36 + ety * 0.28)
                fill_polygon_shaded(tail_l, [(etx, ety), t0, dip, t1], ("d2", "f0", "f1", "f2", "f3"), dither=0.20)
            commit_layer(c, tail_l, max_y=max_y, outline_col="k")

        # Leher & kepala tengah mengaum gagah
        hx, hy = 160.0, 44.0 + math.sin(ang) * 3.0
        nk = new_canvas(w, h)
        n_pts = sample_cubic((144, 130), (124, 96), (134, 62), (hx - 2, hy + 4), steps=26)
        draw_webbed_fin(nk, n_pts, -1.0, 3, 22, 20.0, 7, ("d2", "f0", "f1", "f2", "f3"), "d0", "f3", lambda u: 19.0 - u * 4.8)
        draw_sculpted_ribbon(nk, n_pts, lambda u: 19.0 - u * 4.8, ("d0", "d1", "d2", "d3", "d4", "d5"), belly_ramp=("g0", "g1", "g2", "g3"), belly_side=1.0, scale_mode="volcanic", glow_col="f3")
        commit_layer(c, nk, max_y=max_y, outline_col="k")
        _draw_leviathan_head_rotated(c, hx, hy, dir_x=1.0, pitch_deg=-4.0, scale=1.02, jaw_open=0.65 + t * 0.25, ang_wave=ang, max_y=max_y)

        if f in (8, 9):
            _draw_water_splash_burst(c, 74.0, max_y, 28.0, 42.0, ("w0", "w1", "w2", "w4"), f)
            _draw_water_splash_burst(c, 252.0, max_y, 26.0, 40.0, ("w0", "w1", "f2", "w4"), f + 2)
        draw_organic_wave_foam(c, w, 128, f % 4, thrash=True, cols=("w0", "w1", "w2", "w4"))
        return canvas_to_image(c, LEVIATHAN_PAL)

    # Babak 4 (12-15): Semburan Napas Api Vulkanik Penuh -> langsung menyambung ke FIGHTING!
    from build_saga_mythic_bosses import draw_leviathan_frame
    return draw_leviathan_frame(4 + (f - 12))


def main() -> None:
    # A. Export 3 FULL-BODY Dry-Land Boss Sprites (4x1 animated idle)
    full_specs = [
        ("umibozu_full", 288, 208, 144, 196, draw_umibozu_full_frame),
        ("hydra_full", 304, 192, 152, 180, draw_hydra_full_frame),
        ("leviathan_full", 320, 176, 160, 162, draw_leviathan_full_frame),
    ]
    for pid, fw, fh, ax, ay, fn in full_specs:
        frames = [fn(i) for i in range(4)]
        anims = {
            "idle": {
                "frames": [0, 1, 2, 3],
                "durationsMs": [175, 175, 175, 175],
                "fps": 5.71,
                "loop": True,
            }
        }
        p = export_sheet(pid, fw, fh, 4, 1, ax, ay, frames, anims)
        print(f"OK {pid:16s} -> {p.relative_to(ROOT)} ({fw * 4}x{fh}, 4 frames full-body)")

    # B. Export 3 CINEMATIC 16-FRAME INTRO_BITE Sprites (4x4 = 16 frames)
    intro_specs = [
        ("umibozu_intro", 320, 176, 160, 158, draw_umibozu_intro_frame),
        ("hydra_intro", 320, 160, 160, 144, draw_hydra_intro_frame),
        ("leviathan_intro", 320, 144, 160, 128, draw_leviathan_intro_frame),
    ]
    for pid, fw, fh, ax, ay, fn in intro_specs:
        frames = [fn(i) for i in range(16)]
        anims = {
            "intro_bite": {
                "frames": list(range(16)),
                "durationsMs": [135] * 16,
                "fps": 7.4,
                "loop": False,
            }
        }
        p = export_sheet(pid, fw, fh, 4, 4, ax, ay, frames, anims)
        print(f"OK {pid:16s} -> {p.relative_to(ROOT)} ({fw * 4}x{fh * 4}, 16 frames intro_bite)")


if __name__ == "__main__":
    main()
