#!/usr/bin/env python3
"""Generator 8 Chibi Pet Pixel-Art untuk seluruh spesies MYTHIC & SAGA (masing-masing 32 frame!).

Terinspirasi langsung dari gaya chibi `042e.jpg` (Forager / Mini-RPG / Celeste):
- Kanvas `32x32` per frame, sheet `8x4 = 256x128` (tepat **32 frame unik** per pet!), anchor `(16, 29)`.
- Siluet chibi imut, padat, chunky, outline 1px `#120D18` pekat, shading datar 2-3 tingkat (NOL AI slop / NOL noise!).
- Mata ekspresif khas `042e.jpg`: dot `| |` (idle/walk), kedip `- -`, senang `^ ^` (affection/eat),
  tidur `- -` + `zZ` (sleep), & garang imut `> <` (special)!

Susunan tepat 32 Frame per Pet (selaras dengan `AmbientAnimalState`):
- `idle`      : frames  0..5  (6 frame — napas squash-stretch, kedip, gerak aksesori halus)
- `walk`      : frames  6..11 (6 frame — jalan/lompat chibi memantul kiri-kanan ala `042e.jpg`!)
- `affection` : frames 12..17 (6 frame — senang `^ ^`, lompat ceria + hati/bintang berkilau!)
- `sleep`     : frames 18..21 (4 frame — meringkuk bulat imut, mata `- -`, gelembung `z`/`Z`)
- `eat`       : frames 22..25 (4 frame — mengunyah nom-nom `^ ^` + remah makanan kecil)
- `special`   : frames 26..31 (6 frame — aksi mini-boss khas masing-masing spesies!)

8 Pet (4 SAGA + 4 MYTHIC):
1. `pet_aspidochelone` (SAGA)
2. `pet_umibozu`       (SAGA)
3. `pet_hydra`         (SAGA)
4. `pet_jormungandr`   (SAGA)
5. `pet_leviathan`     (MYTHIC)
6. `pet_kraken`        (MYTHIC)
7. `pet_moby_dick`     (MYTHIC)
8. `pet_megalodon`     (MYTHIC)
"""

from __future__ import annotations

import json
import math
from pathlib import Path
from typing import Callable, Optional

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
CHARS_DIR = ROOT / "app" / "src" / "main" / "assets" / "characters"

FW, FH = 32, 32
COLS, ROWS = 8, 4
ANCHOR_X, ANCHOR_Y = 16, 29

Rgba = tuple[int, int, int, int]
Canvas = list[list[Optional[str]]]


def new_c() -> Canvas:
    return [[None for _ in range(FW)] for _ in range(FH)]


def put(c: Canvas, x: int, y: int, k: Optional[str]) -> None:
    if k is not None and 1 <= x < FW - 1 and 1 <= y < FH - 1:
        c[y][x] = k


def rect(c: Canvas, x0: int, y0: int, x1: int, y1: int, k: str) -> None:
    for y in range(min(y0, y1), max(y0, y1) + 1):
        for x in range(min(x0, x1), max(x0, x1) + 1):
            put(c, x, y, k)


def oval(c: Canvas, cx: float, cy: float, rx: float, ry: float, k: str) -> None:
    if rx <= 0 or ry <= 0:
        return
    for y in range(max(1, int(cy - ry - 1)), min(FH - 1, int(cy + ry + 2))):
        ny = (y - cy) / ry
        for x in range(max(1, int(cx - rx - 1)), min(FW - 1, int(cx + rx + 2))):
            nx = (x - cx) / rx
            if nx * nx + ny * ny <= 1.0:
                c[y][x] = k


def line(c: Canvas, x0: int, y0: int, x1: int, y1: int, k: str) -> None:
    steps = max(1, abs(x1 - x0), abs(y1 - y0))
    for i in range(steps + 1):
        t = i / float(steps)
        put(c, int(round(x0 + (x1 - x0) * t)), int(round(y0 + (y1 - y0) * t)), k)


def outline(c: Canvas, col: str = "k") -> Canvas:
    out = [row[:] for row in c]
    for y in range(1, FH - 1):
        for x in range(1, FW - 1):
            if c[y][x] is not None:
                continue
            for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                v = c[y + dy][x + dx]
                if v is not None and v != col:
                    out[y][x] = col
                    break
    return out


def composite(dst: Canvas, src: Canvas) -> None:
    for y in range(FH):
        for x in range(FW):
            if src[y][x] is not None:
                dst[y][x] = src[y][x]


def draw_chibi_eyes(c: Canvas, lx: int, rx: int, ey: int, mode: str, col: str = "k", hi: Optional[str] = None) -> None:
    """Mata ekspresif chibi persis acuan `042e.jpg` (normal `| |`, blink `- -`, happy `^ ^`, fierce `> <`)!"""
    if mode == "normal":
        put(c, lx, ey, col)
        put(c, lx, ey + 1, col)
        put(c, rx, ey, col)
        put(c, rx, ey + 1, col)
        if hi:
            put(c, lx, ey, hi)
            put(c, rx, ey, hi)
    elif mode == "blink" or mode == "sleep":
        put(c, lx - 1, ey + 1, col)
        put(c, lx, ey + 1, col)
        put(c, rx, ey + 1, col)
        put(c, rx + 1, ey + 1, col)
    elif mode == "happy":
        # Mata tersenyum `^ ^` persis frame baris bawah `042e.jpg`!
        put(c, lx - 1, ey + 1, col)
        put(c, lx, ey, col)
        put(c, lx + 1, ey + 1, col)
        put(c, rx - 1, ey + 1, col)
        put(c, rx, ey, col)
        put(c, rx + 1, ey + 1, col)
    elif mode == "fierce":
        # Alis garang imut `\ /` persis frame baris tengah `042e.jpg`!
        put(c, lx - 1, ey, col)
        put(c, lx, ey + 1, col)
        put(c, rx + 1, ey, col)
        put(c, rx, ey + 1, col)
        if hi:
            put(c, lx, ey + 1, hi)
            put(c, rx, ey + 1, hi)


def draw_heart(c: Canvas, cx: int, cy: int, col: str = "H", hi: str = "W") -> None:
    for dx, dy in ((-1, 0), (1, 0), (-1, 1), (0, 1), (1, 1), (0, 2)):
        put(c, cx + dx, cy + dy, col)
    put(c, cx - 1, cy, hi)


def draw_sparkle(c: Canvas, cx: int, cy: int, col: str) -> None:
    put(c, cx, cy, col)
    put(c, cx - 1, cy, col)
    put(c, cx + 1, cy, col)
    put(c, cx, cy - 1, col)
    put(c, cx, cy + 1, col)


def draw_zzz(c: Canvas, x: int, y: int, big: bool, col: str = "W") -> None:
    z_layer = new_c()
    if not big:
        # 3x3 crisp 'z'
        for dx in range(3):
            put(z_layer, x + dx, y, col)
            put(z_layer, x + dx, y + 2, col)
        put(z_layer, x + 1, y + 1, col)
    else:
        # 4x4 crisp 'Z'
        for dx in range(4):
            put(z_layer, x + dx, y, col)
            put(z_layer, x + dx, y + 3, col)
        put(z_layer, x + 2, y + 1, col)
        put(z_layer, x + 1, y + 2, col)
    composite(c, outline(z_layer, "k"))


def draw_crumbs(c: Canvas, cx: int, cy: int, step: int, col: str = "E") -> None:
    put(c, cx + 2 + (step % 2), cy + (step % 2), col)
    put(c, cx - 1, cy + 1 - (step % 2), col)


def frame_motion(f: int) -> tuple[str, int, int, int, str]:
    """Mengembalikan (anim_name, sub_idx, bob_y, step_phase, eye_mode) untuk 32 frame kanonik!"""
    if f < 6:
        # idle (0..5)
        bobs = (0, 0, -1, -1, 0, 0)
        eye = "blink" if f == 4 else "normal"
        return ("idle", f, bobs[f], 0, eye)
    if f < 12:
        # walk (6..11) — 6-frame bouncy chibi waddle!
        s = f - 6
        bobs = (0, -2, -1, 0, -2, -1)
        steps = (-2, -1, 0, 2, 1, 0)
        return ("walk", s, bobs[s], steps[s], "normal")
    if f < 18:
        # affection / happy (12..17)
        s = f - 12
        bobs = (0, -3, -4, -2, 1, 0)
        return ("affection", s, bobs[s], 0, "happy")
    if f < 22:
        # sleep (18..21) — lembut di atas garis bayangan y=29 tanpa terpotong tepi bawah!
        s = f - 18
        bobs = (1, 1, 2, 1)
        return ("sleep", s, bobs[s], 0, "sleep")
    if f < 26:
        # eat (22..25)
        s = f - 22
        bobs = (0, 1, -1, 1)
        return ("eat", s, bobs[s], 0, "happy" if s in (1, 3) else "normal")
    # special (26..31)
    s = f - 26
    bobs = (1, -2, -3, -3, -1, 0)
    return ("special", s, bobs[s], 0, "fierce" if s in (1, 2, 3, 4) else "normal")


def draw_ground_shadow(c: Canvas, cx: int, y: int, half_w: int, col: str = "k") -> None:
    """Garis bayangan alas tipis 1px persis di bawah kaki chibi seperti `042e.jpg`!"""
    for x in range(cx - half_w, cx + half_w + 1):
        put(c, x, y, col)


def to_image(c: Canvas, pal: dict[str, Rgba]) -> Image.Image:
    im = Image.new("RGBA", (FW, FH), (0, 0, 0, 0))
    px = im.load()
    for y in range(FH):
        for x in range(FW):
            k = c[y][x]
            if k is not None:
                px[x, y] = pal[k]
    return im


def export_chibi_pet(pet_id: str, pal: dict[str, Rgba], draw_fn: Callable[[int], Canvas]) -> Path:
    frames: list[Image.Image] = []
    for f in range(32):
        frames.append(to_image(draw_fn(f), pal))

    sheet = Image.new("RGBA", (FW * COLS, FH * ROWS), (0, 0, 0, 0))
    for i, fr in enumerate(frames):
        sheet.alpha_composite(fr, ((i % COLS) * FW, (i // COLS) * FH))

    out_dir = CHARS_DIR / pet_id
    out_dir.mkdir(parents=True, exist_ok=True)
    sheet_path = out_dir / "sheet.png"
    sheet.save(sheet_path, optimize=True)
    frames[0].save(out_dir / "icon.png", optimize=True)

    atlas = {
        "schemaVersion": 1,
        "id": pet_id,
        "image": "sheet.png",
        "frameWidth": FW,
        "frameHeight": FH,
        "columns": COLS,
        "anchor": {"x": ANCHOR_X, "y": ANCHOR_Y},
        "animations": {
            "idle":          {"frames": [0, 1, 2, 3, 4, 5],       "durationsMs": [170] * 6, "fps": 5.88, "loop": True},
            "walk":          {"frames": [6, 7, 8, 9, 10, 11],     "durationsMs": [105] * 6, "fps": 9.52, "loop": True},
            "run":           {"frames": [6, 7, 8, 9, 10, 11],     "durationsMs": [80] * 6,  "fps": 12.5, "loop": True},
            "jump":          {"frames": [7, 13, 14, 15],          "durationsMs": [100] * 4, "fps": 10.0, "loop": False},
            "fly":           {"frames": [6, 7, 8, 9, 10, 11],     "durationsMs": [110] * 6, "fps": 9.09, "loop": True},
            "affection":     {"frames": [12, 13, 14, 15, 16, 17], "durationsMs": [125] * 6, "fps": 8.0,  "loop": True},
            "sleep":         {"frames": [18, 19, 20, 21],         "durationsMs": [340] * 4, "fps": 2.94, "loop": True},
            "eat":           {"frames": [22, 23, 24, 25],         "durationsMs": [140] * 4, "fps": 7.14, "loop": True},
            "special":       {"frames": [26, 27, 28, 29, 30, 31], "durationsMs": [120] * 6, "fps": 8.33, "loop": True},
            "mischief":      {"frames": [26, 27, 28, 29, 30, 31], "durationsMs": [120] * 6, "fps": 8.33, "loop": True},
            "build_snowman": {"frames": [12, 13, 14, 15, 16, 17], "durationsMs": [140] * 6, "fps": 7.14, "loop": True},
        },
        "wearables": [],
    }
    (out_dir / f"{pet_id}.json").write_text(json.dumps(atlas, indent=2) + "\n", encoding="utf-8")
    return sheet_path


# Palet bersama aksen UI/emote chibi (hati pink, bintang emas, putih)
EMOTE_PAL: dict[str, Rgba] = {
    "k": (18, 13, 24, 255),
    "W": (248, 252, 255, 255),
    "H": (255, 92, 138, 255),
    "E": (255, 212, 92, 255),
}


# ============================================================================
# 1. CHIBI ASPIDOCHELONE (SAGA) — Mini Kura-Kura Pulau Tulang Pucat & Kristal!
# ============================================================================

ASPID_PET_PAL: dict[str, Rgba] = {
    **EMOTE_PAL,
    "g0": (32, 74, 56, 255),
    "g1": (74, 156, 72, 255),
    "g2": (138, 212, 92, 255),
    "b0": (76, 56, 74, 255),
    "b1": (122, 94, 108, 255),
    "s0": (152, 164, 184, 255),
    "s1": (232, 242, 242, 255),
    "c0": (38, 154, 164, 255),
    "c1": (84, 242, 220, 255),
}


def draw_pet_aspidochelone(f: int) -> Canvas:
    anim, s, bob, step, eye = frame_motion(f)
    body = new_c()
    cy = 21 + bob

    # Ekor mungil di kiri
    if anim != "sleep":
        put(body, 6, cy + 3, "g0")
        put(body, 7, cy + 3, "g1")

    # Kaki chibi bulat menempel badan & ikut melompat saat happy/walk!
    if anim == "sleep":
        rect(body, 9, min(27, cy + 5), 12, min(28, cy + 6), "g0")
        rect(body, 17, min(27, cy + 5), 20, min(28, cy + 6), "g0")
    else:
        lf_x = 10 + (1 if step > 0 else (-1 if step < 0 else 0))
        rf_x = 18 - (1 if step > 0 else (-1 if step < 0 else 0))
        lf_y = cy + 4 - (1 if step > 0 else 0)
        rf_y = cy + 4 - (1 if step < 0 else 0)
        rect(body, lf_x, lf_y, lf_x + 2, min(28, lf_y + 3), "g0")
        put(body, lf_x, lf_y, "g1")
        rect(body, rf_x, rf_y, rf_x + 2, min(28, rf_y + 3), "g0")
        put(body, rf_x, rf_y, "g1")

    # Cangkang Pulau Lumut Bulat Chibi
    oval(body, 14, cy, 7.0, 5.2, "g0")
    oval(body, 13.5, cy - 0.8, 6.0, 4.2, "g1")
    oval(body, 12.5, cy - 2.0, 3.6, 2.2, "g2")
    # Rim cangkang taupe-plum
    rect(body, 8, cy + 3, 20, cy + 4, "b0")
    for rx in (9, 13, 17):
        put(body, rx, cy + 3, "b1")
    # 1 Pohon Pinus mungil & 1 Kristal Cyan di puncak cangkang!
    put(body, 11, cy - 5, "g0")
    rect(body, 10, cy - 7, 12, cy - 6, "g1")
    put(body, 11, cy - 8, "g2")
    line(body, 15, cy - 5, 16, cy - 9, "c0")
    put(body, 16, cy - 8, "c1")
    put(body, 16, cy - 9, "W" if (anim == "special" and s in (2, 3)) else "c1")
    # Air terjun mini 1px mengalir di cangkang
    put(body, 13, cy + 1 + (s % 2), "c1")
    put(body, 13, cy + 2 + (s % 2), "W")

    # Kepala Tengkorak Tulang Putih Chibi di kanan (masuk sedikit saat sleep!)
    hx = 21 if anim != "sleep" else 19
    hy = cy + (1 if anim != "sleep" else 3)
    oval(body, hx, hy, 4.2, 3.6, "s0")
    oval(body, hx - 0.5, hy - 0.6, 3.5, 3.0, "s1")
    put(body, hx - 3, hy - 3, "c1")  # Sirip kristal kecil di belakang kepala
    if anim == "special" and s in (2, 3, 4):
        # Mini rahang terbuka api cyan imut!
        rect(body, hx + 1, hy + 2, hx + 4, hy + 4, "k")
        put(body, hx + 2, hy + 3, "c1")
        put(body, hx + 3, hy + 3, "W")
    if anim == "eat" and s in (1, 3):
        put(body, hx + 3, hy + 2, "k")
    draw_chibi_eyes(body, hx - 1, hx + 2, hy - 1, eye, col="k", hi="c1" if eye == "fierce" else None)

    out = outline(body, "k")
    draw_ground_shadow(out, 15, 29, 7 if anim != "sleep" else 8)
    # Emote FX
    if anim == "affection" and s in (1, 2, 3, 4):
        draw_heart(out, 16, 7 - (s % 2))
    elif anim == "sleep":
        draw_zzz(out, 23, 12 - (s % 2), big=(s in (2, 3)))
    elif anim == "eat":
        draw_crumbs(out, hx + 3, hy + 2, s)
    elif anim == "special" and s in (2, 3, 4):
        draw_sparkle(out, 16, cy - 12, "c1")
        put(out, hx + 6, hy + 2, "c1")
    return out


# ============================================================================
# 2. CHIBI UMIBOZU (SAGA) — Mini Biksu Laut Bayangan + Tasbih + Api Hitodama!
# ============================================================================

UMIBOZU_PET_PAL: dict[str, Rgba] = {
    **EMOTE_PAL,
    "s0": (22, 22, 46, 255),
    "s1": (44, 46, 86, 255),
    "s2": (86, 94, 142, 255),
    "v0": (62, 32, 104, 255),
    "v1": (108, 62, 168, 255),
    "o1": (196, 184, 162, 255),
    "e0": (244, 140, 32, 255),
    "e1": (255, 232, 86, 255),
    "c0": (42, 182, 184, 255),
    "c1": (132, 252, 236, 255),
}


def draw_pet_umibozu(f: int) -> Canvas:
    anim, s, bob, step, eye = frame_motion(f)
    body = new_c()
    # Umibozu melayang-mantul lembut!
    cy = 18 + bob + (2 if anim == "sleep" else 0)

    # Ekor jubah hantu meruncing imut di bawah + 2 lengan kecil
    oval(body, 16, cy + 5, 5.5, 4.2, "s0")
    oval(body, 15.5, cy + 4, 4.5, 3.2, "s1")
    # Selempang jubah kesa ungu + tasbih + jimat ofuda cyan mini
    line(body, 12, cy + 2, 19, cy + 7, "v0")
    line(body, 12, cy + 3, 18, cy + 7, "v1")
    for bx in (13, 15, 17, 19):
        put(body, bx, cy + 3 + (1 if bx in (15, 17) else 0), "o1")
    put(body, 16, cy + 5, "c1")
    put(body, 16, cy + 6, "c0")
    # Ujung ekor roh bergoyang
    put(body, 16 + (1 if step > 0 else (-1 if step < 0 else 0)), cy + 9, "s0")

    # Dua tangan mungil terangkat saat happy/special
    l_arm_y = cy + (1 if anim in ("affection", "special") else 4)
    r_arm_y = cy + (1 if anim in ("affection", "special") else 4)
    rect(body, 9, l_arm_y, 10, l_arm_y + 2, "s1")
    rect(body, 21, r_arm_y, 22, r_arm_y + 2, "s1")

    # Kepala gundul chibi bulat mulus + rim cahaya bulan
    oval(body, 16, cy - 3, 5.8, 5.2, "s0")
    oval(body, 15.5, cy - 3.6, 4.8, 4.4, "s1")
    put(body, 12, cy - 6, "s2")
    put(body, 13, cy - 7, "s2")
    # Mata emas menyala (ekspresif `| |`, `^ ^`, `- -`, `> <`)
    draw_chibi_eyes(body, 13, 18, cy - 3, eye, col="e0", hi="e1")

    out = outline(body, "k")
    draw_ground_shadow(out, 16, 29, 5)

    # Bola api hantu Hitodama cyan mungil mengorbit!
    wisp_l = new_c()
    wx = 25 if anim != "special" else int(round(16 + math.cos(s * 1.1) * 10))
    wy = (cy - 5 + (s % 2)) if anim != "special" else int(round(cy - 3 + math.sin(s * 1.1) * 6))
    rect(wisp_l, wx, wy, wx + 1, wy + 1, "c1")
    put(wisp_l, wx, wy - 1, "c0")
    put(wisp_l, wx, wy, "W")
    if anim == "special":
        wx2 = int(round(16 - math.cos(s * 1.1) * 10))
        wy2 = int(round(cy - 3 - math.sin(s * 1.1) * 6))
        rect(wisp_l, wx2, wy2, wx2 + 1, wy2 + 1, "c1")
        put(wisp_l, wx2, wy2, "W")
    composite(out, outline(wisp_l, "k"))

    if anim == "affection" and s in (1, 2, 3, 4):
        draw_heart(out, 16, 4 - (s % 2))
    elif anim == "sleep":
        draw_zzz(out, 23, 8 - (s % 2), big=(s in (2, 3)))
    elif anim == "eat":
        draw_crumbs(out, 16, cy + 1, s)
    return out


# ============================================================================
# 3. CHIBI HYDRA (SAGA) — Mini Hydra 3-Kepala Menggemaskan + Sirip Crimson!
# ============================================================================

HYDRA_PET_PAL: dict[str, Rgba] = {
    **EMOTE_PAL,
    "t0": (22, 64, 72, 255),
    "t1": (48, 138, 120, 255),
    "t2": (118, 214, 162, 255),
    "c0": (182, 146, 98, 255),
    "c1": (244, 228, 184, 255),
    "r1": (220, 52, 74, 255),
    "y1": (255, 214, 62, 255),
    "v1": (88, 248, 168, 255),
}


def draw_pet_hydra(f: int) -> Canvas:
    anim, s, bob, step, eye = frame_motion(f)
    body = new_c()
    cy = 22 + bob

    # Ekor kecil & kaki chibi waddling
    put(body, 6, cy + 3, "t0")
    put(body, 7, cy + 3, "t1")
    if anim != "sleep":
        lx = 11 + (1 if step > 0 else (-1 if step < 0 else 0))
        rx = 18 - (1 if step > 0 else (-1 if step < 0 else 0))
        ly = cy + 4 - (1 if step > 0 else 0)
        ry = cy + 4 - (1 if step < 0 else 0)
        rect(body, lx, ly, lx + 2, min(28, ly + 2), "t0")
        rect(body, rx, ry, rx + 2, min(28, ry + 2), "t0")

    # Badan bulat chibi teal + perut gading
    oval(body, 16, cy + 1, 6.5, 4.6, "t0")
    oval(body, 15.5, cy, 5.5, 3.8, "t1")
    oval(body, 16, cy + 2, 3.6, 2.5, "c1")

    # 3 Kepala Chibi Mini (Kiri, Tengah Alpha bertanduk emas, Kanan!)
    h_bob_l = (1 if s % 2 == 0 else 0)
    h_bob_r = (0 if s % 2 == 0 else 1)
    heads = [
        (9, cy - 6 + h_bob_l, False),
        (23, cy - 6 + h_bob_r, False),
        (16, cy - 10, True),
    ]
    for hx, hy, is_alpha in heads:
        if anim == "sleep":
            hy += 4
        # Leher pendek ke tubuh
        line(body, 16 + (hx - 16) // 2, cy - 1, hx, hy + 2, "t1")
        # Sirip kerah crimson kecil
        put(body, hx - 3, hy, "r1")
        put(body, hx + 3, hy, "r1")
        # Kepala bulat imut
        rad = 3.2 if is_alpha else 2.6
        oval(body, hx, hy, rad, rad - 0.3, "t0")
        oval(body, hx, hy - 0.5, rad - 0.6, rad - 0.9, "t1")
        put(body, hx - 1, hy - 2, "t2")
        if is_alpha:
            put(body, hx, hy - 4, "y1")  # Tanduk mahkota emas kecil!
        # Mata imut
        if eye == "happy":
            put(body, hx - 1, hy, "k"); put(body, hx + 1, hy, "k")
            put(body, hx - 2, hy + 1, "H"); put(body, hx + 2, hy + 1, "H")
        elif eye in ("sleep", "blink"):
            rect(body, hx - 1, hy + 1, hx + 1, hy + 1, "k")
        else:
            put(body, hx - 1, hy, "y1" if eye == "fierce" else "k")
            put(body, hx + 1, hy, "y1" if eye == "fierce" else "k")

    out = outline(body, "k")
    draw_ground_shadow(out, 16, 29, 7)
    if anim == "affection" and s in (1, 2, 3, 4):
        draw_heart(out, 16, 4 - (s % 2))
    elif anim == "sleep":
        draw_zzz(out, 24, 11 - (s % 2), big=(s in (2, 3)))
    elif anim == "eat":
        draw_crumbs(out, 16, cy - 5, s)
    elif anim == "special" and s in (2, 3, 4):
        # 3 gelembung bisa neon-emerald imut!
        put(out, 5, cy - 8 - (s % 2), "v1")
        put(out, 16, cy - 15 - (s % 2), "v1")
        put(out, 27, cy - 8 - (s % 2), "v1")
    return out


# ============================================================================
# 4. CHIBI JORMUNGANDR (SAGA) — Mini Ular Dunia Melingkar Bertanduk Nordik!
# ============================================================================

JORM_PET_PAL: dict[str, Rgba] = {
    **EMOTE_PAL,
    "g0": (22, 72, 66, 255),
    "g1": (52, 148, 118, 255),
    "g2": (116, 218, 162, 255),
    "c1": (96, 248, 240, 255),
    "b1": (236, 224, 186, 255),
    "y1": (255, 218, 66, 255),
    "r1": (234, 62, 78, 255),
}


def draw_pet_jormungandr(f: int) -> Canvas:
    anim, s, bob, step, eye = frame_motion(f)
    body = new_c()
    cy = 21 + bob

    # Lingkaran tubuh ular gempal melingkar di bawah (memantul saat jalan!)
    coil_shift = 1 if step > 0 else (-1 if step < 0 else 0)
    oval(body, 15 + coil_shift, cy + 3, 7.6, 3.6, "g0")
    oval(body, 15 + coil_shift, cy + 2.3, 6.6, 2.8, "g1")
    # Garis rune cyan berkilau di lingkaran badan
    for rx in (10, 14, 18):
        put(body, rx + coil_shift, cy + 3, "c1")
    # Ujung ekor mencuat di kiri
    put(body, 7 + coil_shift, cy + 1, "g1")
    put(body, 6 + coil_shift, cy, "g2")

    # Leher & Kepala Naga-Ular Chibi di tengah-kanan
    hx = 17
    hy = cy - (3 if anim != "sleep" else 0)
    oval(body, hx, hy, 5.4, 4.4, "g0")
    oval(body, hx - 0.4, hy - 0.6, 4.6, 3.6, "g1")
    oval(body, hx - 1.2, hy - 1.8, 2.5, 1.5, "g2")
    # Sepasang Tanduk Nordik melengkung kecil di puncak kepala
    line(body, hx - 3, hy - 4, hx - 5, hy - 7, "b1")
    line(body, hx + 1, hy - 4, hx - 1, hy - 7, "b1")
    # Lidah merah mungil menjulur di idle/special!
    if (anim == "idle" and s == 2) or (anim == "special" and s in (1, 2, 3)):
        put(body, hx + 5, hy + 1, "r1")
        put(body, hx + 6, hy, "r1")
        put(body, hx + 6, hy + 2, "r1")
    draw_chibi_eyes(body, hx - 2, hx + 2, hy - 1, eye, col="k", hi="y1" if eye == "fierce" else None)

    out = outline(body, "k")
    draw_ground_shadow(out, 16, 29, 7)
    if anim == "affection" and s in (1, 2, 3, 4):
        draw_heart(out, 16, 6 - (s % 2))
    elif anim == "sleep":
        draw_zzz(out, 23, 11 - (s % 2), big=(s in (2, 3)))
    elif anim == "eat":
        draw_crumbs(out, hx + 4, hy + 1, s)
    elif anim == "special" and s in (2, 3, 4):
        draw_sparkle(out, 10, cy - 6, "c1")
        draw_sparkle(out, 24, cy - 5, "c1")
    return out


# ============================================================================
# 5. CHIBI LEVIATHAN (MYTHIC) — Mini Raja Naga Laut Api + Tanduk Emas!
# ============================================================================

LEVI_PET_PAL: dict[str, Rgba] = {
    **EMOTE_PAL,
    "r0": (118, 24, 44, 255),
    "r1": (208, 48, 56, 255),
    "r2": (246, 106, 72, 255),
    "f1": (255, 166, 36, 255),
    "f2": (255, 238, 122, 255),
    "g1": (222, 174, 82, 255),
}


def draw_pet_leviathan(f: int) -> Canvas:
    anim, s, bob, step, eye = frame_motion(f)
    body = new_c()
    cy = 20 + bob

    # Ekor kipas api kecil di kiri
    tw = 1 if (s % 2 == 0) else 0
    line(body, 9, cy + 2, 5, cy - 1 - tw, "r0")
    put(body, 4, cy - 2 - tw, "f1")
    put(body, 5, cy - 3 - tw, "f2")
    put(body, 3, cy - 1 - tw, "f2")

    # Kaki chibi mungil ikut melompat bersama badan!
    if anim != "sleep":
        lx = 11 + (1 if step > 0 else (-1 if step < 0 else 0))
        rx = 18 - (1 if step > 0 else (-1 if step < 0 else 0))
        ly = cy + 5 - (1 if step > 0 else 0)
        ry = cy + 5 - (1 if step < 0 else 0)
        rect(body, lx, ly, lx + 2, min(28, ly + 3), "r0")
        rect(body, rx, ry, rx + 2, min(28, ry + 3), "r0")

    # Tubuh naga chibi bulat + perut emas + surai sirip api oranye!
    oval(body, 15, cy + 2, 6.2, 4.6, "r0")
    oval(body, 14.5, cy + 1.2, 5.2, 3.8, "r1")
    oval(body, 16, cy + 3, 3.4, 2.2, "g1")
    for sy in (cy - 2, cy, cy + 2):
        put(body, 9, sy, "f1")
        put(body, 8, sy - 1, "f2")

    # Kepala naga chibi bulat + tanduk emas melengkung!
    hx, hy = 18, cy - 4
    oval(body, hx, hy, 5.2, 4.4, "r0")
    oval(body, hx - 0.5, hy - 0.6, 4.4, 3.6, "r1")
    oval(body, hx - 1.2, hy - 1.8, 2.4, 1.4, "r2")
    line(body, hx - 3, hy - 4, hx - 6, hy - 7, "g1")
    put(body, hx - 6, hy - 7, "f2")
    line(body, hx, hy - 4, hx - 2, hy - 7, "g1")
    draw_chibi_eyes(body, hx - 2, hx + 2, hy - 1, eye, col="k", hi="f2" if eye == "fierce" else None)

    out = outline(body, "k")
    draw_ground_shadow(out, 15, 29, 6)
    if anim == "affection" and s in (1, 2, 3, 4):
        draw_heart(out, 16, 5 - (s % 2))
    elif anim == "sleep":
        draw_zzz(out, 24, 10 - (s % 2), big=(s in (2, 3)))
    elif anim == "eat":
        draw_crumbs(out, hx + 4, hy + 2, s)
    elif anim == "special" and s in (2, 3, 4):
        # Bersin bola api chibi imut!
        fl = new_c()
        fx = hx + 6 + (s - 2) * 2
        oval(fl, fx, hy + 1, 2.2, 1.8, "f1")
        put(fl, fx, hy + 1, "f2")
        composite(out, outline(fl, "k"))
    return out


# ============================================================================
# 6. CHIBI KRAKEN (MYTHIC) — Mini Bayi Kraken Bulat + 4 Tentakel Memantul!
# ============================================================================

KRAKEN_PET_PAL: dict[str, Rgba] = {
    **EMOTE_PAL,
    "p0": (62, 22, 82, 255),
    "p1": (132, 42, 108, 255),
    "p2": (206, 86, 138, 255),
    "s1": (244, 220, 186, 255),
    "e0": (236, 126, 28, 255),
    "e1": (255, 232, 82, 255),
}


def draw_pet_kraken(f: int) -> Canvas:
    anim, s, bob, step, eye = frame_motion(f)
    body = new_c()
    cy = 18 + bob + (2 if anim == "sleep" else 0)

    # 4 Tentakel kaki chibi pendek menggemaskan (ikut naik saat hop, tidak melar!)
    t_off = 1 if step > 0 else (-1 if step < 0 else 0)
    for i_t, tx in enumerate((10, 14, 18, 22)):
        tent_len = 9 if anim != "sleep" else 7
        ty_end = min(28, cy + tent_len) - (1 if (i_t % 2 == 0 and t_off > 0) or (i_t % 2 == 1 and t_off < 0) else 0)
        if anim == "special" and s in (2, 3, 4) and i_t in (0, 3):
            # Tentakel samping diangkat menari!
            line(body, tx, cy + 4, tx + (-3 if i_t == 0 else 3), cy, "p0")
            put(body, tx + (-3 if i_t == 0 else 3), cy, "p1")
        else:
            rect(body, tx - 1, cy + 4, tx, ty_end, "p0")
            put(body, tx - 1, cy + 5, "p1")
            put(body, tx, ty_end - 1, "s1")

    # Sirip kuping cumi runcing di puncak kepala
    line(body, 11, cy - 4, 8, cy - 2, "p0")
    put(body, 10, cy - 3, "p1")
    line(body, 21, cy - 4, 24, cy - 2, "p0")
    put(body, 22, cy - 3, "p1")

    # Kepala mantel bulat gemoy chibi Kraken
    oval(body, 16, cy, 6.6, 6.2, "p0")
    oval(body, 15.5, cy - 0.8, 5.6, 5.2, "p1")
    oval(body, 14.2, cy - 2.6, 3.0, 2.2, "p2")
    put(body, 18, cy - 3, "p2")

    # Mata emas besar menggemaskan + paruh gading mini
    draw_chibi_eyes(body, 13, 18, cy, eye, col="e0", hi="e1")
    put(body, 16, cy + 3, "s1")

    out = outline(body, "k")
    draw_ground_shadow(out, 16, 29, 7)
    if anim == "affection" and s in (1, 2, 3, 4):
        draw_heart(out, 16, 4 - (s % 2))
    elif anim == "sleep":
        draw_zzz(out, 23, 9 - (s % 2), big=(s in (2, 3)))
    elif anim == "eat":
        draw_crumbs(out, 16, cy + 4, s)
    elif anim == "special" and s in (2, 3, 4):
        draw_sparkle(out, 7, cy - 5, "e1")
        draw_sparkle(out, 25, cy - 5, "e1")
    return out


# ============================================================================
# 7. CHIBI MOBY DICK (MYTHIC) — Mini Paus Sperma Putih Kotak + Semburan Air!
# ============================================================================

MOBY_PET_PAL: dict[str, Rgba] = {
    **EMOTE_PAL,
    "w0": (146, 172, 204, 255),
    "w1": (212, 226, 242, 255),
    "w2": (248, 252, 255, 255),
    "b1": (74, 172, 246, 255),
    "b2": (182, 236, 255, 255),
    "y1": (246, 196, 56, 255),
    "d1": (132, 84, 52, 255),
}


def draw_pet_moby_dick(f: int) -> Canvas:
    anim, s, bob, step, eye = frame_motion(f)
    body = new_c()
    cy = 20 + bob + (1 if anim == "sleep" else 0)

    # Ekor paus flukes lucu bergoyang di kiri
    tw = 1 if (step > 0 or s % 2 == 1) else 0
    line(body, 9, cy + 2, 5, cy - 1 - tw, "w0")
    line(body, 9, cy + 2, 5, cy + 4 + tw, "w0")
    put(body, 6, cy - 1 - tw, "w1")

    # Tubuh paus kotak-bulat gemoy putih (ciri khas Moby Dick!)
    rect(body, 11, cy - 4, 24, cy + 5, "w0")
    rect(body, 11, cy - 4, 24, cy + 3, "w1")
    rect(body, 12, cy - 4, 23, cy + 1, "w2")
    oval(body, 13, cy + 1, 5.2, 4.5, "w1")
    oval(body, 13, cy - 0.5, 4.4, 3.4, "w2")
    # Sirip samping mungil mengepak
    fy = cy + 4 + (1 if step < 0 else 0)
    rect(body, 15, fy, 17, fy + 2, "w0")
    put(body, 16, fy, "w1")

    # 1 Pin harpoon mini emas di punggung
    line(body, 14, cy - 5, 13, cy - 8, "d1")
    put(body, 13, cy - 8, "y1")

    # Mata chibi ekspresif + rahang bawah kecil
    draw_chibi_eyes(body, 19, 22, cy - 1, eye, col="k")
    line(body, 19, cy + 4, 23, cy + 4, "w0")

    out = outline(body, "k")
    draw_ground_shadow(out, 16, 29, 7)

    # Air mancur mungil menyembur di idle/special/affection!
    if anim in ("special", "affection") or (anim == "idle" and s in (2, 3)):
        sp = new_c()
        h_sp = 6 if anim == "special" else 3
        line(sp, 21, cy - 5, 21, cy - 5 - h_sp, "b1")
        put(sp, 19, cy - 5 - h_sp + 1, "b2")
        put(sp, 23, cy - 5 - h_sp + 1, "b2")
        put(sp, 21, cy - 5 - h_sp, "W")
        composite(out, outline(sp, "k"))

    if anim == "affection" and s in (1, 2, 3, 4):
        draw_heart(out, 14, 6 - (s % 2))
    elif anim == "sleep":
        draw_zzz(out, 24, 9 - (s % 2), big=(s in (2, 3)))
    elif anim == "eat":
        draw_crumbs(out, 24, cy + 3, s)
    return out


# ============================================================================
# 8. CHIBI MEGALODON (MYTHIC) — Mini Hiu Purba Gempal + Sirip Besar + Luka!
# ============================================================================

MEGA_PET_PAL: dict[str, Rgba] = {
    **EMOTE_PAL,
    "g0": (44, 58, 86, 255),
    "g1": (84, 108, 142, 255),
    "g2": (138, 162, 194, 255),
    "w1": (218, 230, 244, 255),
    "r1": (222, 54, 72, 255),
}


def draw_pet_megalodon(f: int) -> Canvas:
    anim, s, bob, step, eye = frame_motion(f)
    body = new_c()
    cy = 20 + bob + (1 if anim == "sleep" else 0)

    # Ekor sabit hiu di kiri
    tw = 1 if (step > 0 or s % 2 == 1) else 0
    line(body, 9, cy + 1, 4, cy - 3 - tw, "g0")
    line(body, 9, cy + 2, 5, cy + 5 + tw, "g0")
    put(body, 6, cy - 1 - tw, "g1")

    # Sirip punggung hiu BESAR ikonik!
    line(body, 15, cy - 4, 13, cy - 9, "g0")
    rect(body, 13, cy - 7, 17, cy - 4, "g1")
    put(body, 13, cy - 8, "g2")

    # Badan hiu gempal chibi + perut putih
    oval(body, 16, cy + 1, 7.6, 4.8, "g0")
    oval(body, 16, cy, 6.8, 4.0, "g1")
    oval(body, 16, cy - 1.5, 4.8, 2.0, "g2")
    oval(body, 17, cy + 3.2, 5.4, 2.0, "w1")
    # Sirip samping bawah
    rect(body, 13, cy + 4 + (1 if step < 0 else 0), 16, cy + 6 + (1 if step < 0 else 0), "g0")
    # Bekas luka merah mungil khas Megalodon di pipi!
    put(body, 16, cy, "r1")
    put(body, 17, cy + 1, "r1")

    # Mulut bergigi tajam (menganga lebar saat special chomp!)
    if anim == "special" and s in (2, 3, 4):
        rect(body, 19, cy + 1, 24, cy + 4, "r1")
        put(body, 20, cy + 1, "W"); put(body, 22, cy + 1, "W")
        put(body, 21, cy + 4, "W"); put(body, 23, cy + 4, "W")
    else:
        line(body, 19, cy + 3, 23, cy + 3, "k")
        put(body, 20, cy + 3, "W"); put(body, 22, cy + 3, "W")

    draw_chibi_eyes(body, 19, 22, cy - 1, eye, col="k", hi="r1" if eye == "fierce" else None)

    out = outline(body, "k")
    draw_ground_shadow(out, 16, 29, 7)
    if anim == "affection" and s in (1, 2, 3, 4):
        draw_heart(out, 16, 5 - (s % 2))
    elif anim == "sleep":
        draw_zzz(out, 24, 9 - (s % 2), big=(s in (2, 3)))
    elif anim == "eat":
        draw_crumbs(out, 24, cy + 3, s)
    elif anim == "special" and s in (2, 3, 4):
        draw_sparkle(out, 26, cy - 4, "E")
    return out


def main() -> None:
    specs = [
        ("pet_aspidochelone", ASPID_PET_PAL, draw_pet_aspidochelone),
        ("pet_umibozu",       UMIBOZU_PET_PAL, draw_pet_umibozu),
        ("pet_hydra",         HYDRA_PET_PAL, draw_pet_hydra),
        ("pet_jormungandr",   JORM_PET_PAL, draw_pet_jormungandr),
        ("pet_leviathan",     LEVI_PET_PAL, draw_pet_leviathan),
        ("pet_kraken",        KRAKEN_PET_PAL, draw_pet_kraken),
        ("pet_moby_dick",     MOBY_PET_PAL, draw_pet_moby_dick),
        ("pet_megalodon",     MEGA_PET_PAL, draw_pet_megalodon),
    ]
    for pid, pal, fn in specs:
        p = export_chibi_pet(pid, pal, fn)
        print(f"OK {pid:18s} -> {p.relative_to(ROOT)} (256x128, 32 frames)")


if __name__ == "__main__":
    main()
