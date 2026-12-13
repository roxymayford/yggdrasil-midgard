#!/usr/bin/env python3
"""Generator deterministik sprite pixel-art 2.5D (perspektif 3/4) untuk dua prop Sanctuary NPC
di sebelah Pohon Dunia Yggdrasil:
  1. npc_nest   (192x72, 8 frame 4x2, anchor 96,68) — Sarang besar anyaman akar & jerami emas
     tempat semua 9 hewan NPC tidur bersama setiap pukul 23:00–06:00.
  2. npc_dining (160x64, 8 frame 4x2, anchor 80,60) — Tempat makan & palang buah gantung
     tempat semua 9 hewan NPC sarapan bersama setiap pukul 06:00–06:30.

Aturan visual:
- Palet resmi `art/palette.json` (<= 32 warna unik per prop).
- Outline luar 1 px `#120D18` (`k`), pencahayaan 225 deg kiri-atas, alpha biner 0/255, tanpa anti-aliasing.
- Output langsung ke `app/src/main/assets/props/{npc_nest,npc_dining}/` dan pratinjau 2x ke
  `art/out/sanctuary_props_preview.png`.
"""

from __future__ import annotations

import json
import math
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
PALETTE_PATH = ROOT / "art" / "palette.json"
PROPS_DIR = ROOT / "app" / "src" / "main" / "assets" / "props"
PREVIEW_PATH = ROOT / "art" / "out" / "sanctuary_props_preview.png"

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


def create_canvas(w: int, h: int) -> Canvas:
    return [[None for _ in range(w)] for _ in range(h)]


def set_px(canvas: Canvas, x: int, y: int, key: str | None) -> None:
    if key is None:
        return
    h = len(canvas)
    w = len(canvas[0])
    if 1 <= x < w - 1 and 1 <= y < h - 1:
        canvas[y][x] = key


def fill_rect(canvas: Canvas, x0: int, y0: int, x1: int, y1: int, key: str) -> None:
    for y in range(min(y0, y1), max(y0, y1) + 1):
        for x in range(min(x0, x1), max(x0, x1) + 1):
            set_px(canvas, x, y, key)


def fill_ellipse(canvas: Canvas, cx: int, cy: int, rx: float, ry: float, key: str) -> None:
    if rx <= 0 or ry <= 0:
        return
    for dy in range(-int(math.ceil(ry)), int(math.ceil(ry)) + 1):
        ny = dy / ry
        for dx in range(-int(math.ceil(rx)), int(math.ceil(rx)) + 1):
            nx = dx / rx
            if nx * nx + ny * ny <= 1.0:
                set_px(canvas, cx + dx, cy + dy, key)


def draw_line(canvas: Canvas, x0: int, y0: int, x1: int, y1: int, key: str, thickness: int = 1) -> None:
    dx = abs(x1 - x0)
    sx = 1 if x0 < x1 else -1
    dy = -abs(y1 - y0)
    sy = 1 if y0 < y1 else -1
    err = dx + dy
    cx, cy = x0, y0
    while True:
        set_px(canvas, cx, cy, key)
        if thickness >= 2:
            set_px(canvas, cx, cy + 1, key)
        if thickness >= 3:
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


def apply_outline(canvas: Canvas, outline_key: str = "k") -> None:
    h = len(canvas)
    w = len(canvas[0])
    marks: list[tuple[int, int]] = []
    for y in range(h):
        for x in range(w):
            if canvas[y][x] is not None:
                continue
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < w and 0 <= ny < h and canvas[ny][nx] is not None:
                    marks.append((x, y))
                    break
    for x, y in marks:
        canvas[y][x] = outline_key


def canvas_to_rgba(canvas: Canvas, palette: dict[str, Rgba]) -> list[list[Rgba]]:
    transparent: Rgba = (0, 0, 0, 0)
    return [[palette[cell] if cell is not None else transparent for cell in row] for row in canvas]


def draw_sparkle(canvas: Canvas, x: int, y: int, key: str, cross: bool = False) -> None:
    h = len(canvas)
    w = len(canvas[0])
    if 1 <= x < w - 1 and 1 <= y < h - 1 and canvas[y][x] is None:
        canvas[y][x] = key
    if cross:
        for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            nx, ny = x + dx, y + dy
            if 1 <= nx < w - 1 and 1 <= ny < h - 1 and canvas[ny][nx] is None:
                canvas[ny][nx] = key


# ============================================================================
# 1. NPC NEST (192x72, anchor 96,68)
# ============================================================================

NEST_W = 192
NEST_H = 72
NEST_ANCHOR = (96, 68)


def draw_nest_leaf_cluster(canvas: Canvas, cx: int, cy: int, flip: bool = False) -> None:
    s = -1 if flip else 1
    fill_ellipse(canvas, cx, cy, 4.5, 2.5, "f")
    fill_ellipse(canvas, cx - s * 1, cy - 1, 3.0, 1.5, "F")
    set_px(canvas, cx - s * 2, cy - 1, "j")
    fill_ellipse(canvas, cx + s * 4, cy + 1, 3.5, 2.0, "f")
    set_px(canvas, cx + s * 3, cy, "F")


def draw_nest_lantern(canvas: Canvas, x: int, y: int, lit: bool, phase: int) -> None:
    # Tiang kayu kecil & kait lentera mungil
    fill_rect(canvas, x - 1, y - 6, x + 1, y - 5, "u")
    fill_rect(canvas, x - 2, y - 4, x + 2, y + 1, "n")
    core = "Y" if (lit and phase % 2 == 0) else ("y" if lit else "p")
    rim = "o" if lit else "D"
    fill_rect(canvas, x - 1, y - 3, x + 1, y, rim)
    set_px(canvas, x, y - 2, core)
    set_px(canvas, x, y - 1, "w" if (lit and phase == 1) else core)


def render_nest_frame(frame_idx: int) -> Canvas:
    canvas = create_canvas(NEST_W, NEST_H)
    is_night = frame_idx >= 4
    phase = frame_idx % 4
    cx = 96

    # 1. Dua cabang tenggeran melengkung di kiri-kanan untuk bat_bot (target y ~ 38 di x=52 & x=140)
    # Cabang kiri: pangkal di (22,55) melengkung naik ke tenggeran datar sekitar x=44..62, y=36..38
    for step in range(36):
        t = step / 35.0
        bx = round(20 + t * 40)
        by = round(55 - 19 * math.sin(t * math.pi * 0.62))
        fill_ellipse(canvas, bx, by, 2.8 - t * 0.9, 2.3 - t * 0.7, "d")
        set_px(canvas, bx, by - 1, "D")
        if step % 3 == 0:
            set_px(canvas, bx - 1, by - 1, "p")
    # Cabang kanan: pangkal di (172,55) melengkung naik ke tenggeran datar sekitar x=130..148, y=36..38
    for step in range(36):
        t = step / 35.0
        bx = round(172 - t * 40)
        by = round(55 - 19 * math.sin(t * math.pi * 0.62))
        fill_ellipse(canvas, bx, by, 2.8 - t * 0.9, 2.3 - t * 0.7, "d")
        set_px(canvas, bx, by - 1, "D")
        if step % 3 == 0:
            set_px(canvas, bx - 1, by - 1, "p")

    # Daun kecil di ujung tenggeran (bergoyang lembut)
    leaf_sway = 1 if phase in (1, 2) else 0
    draw_nest_leaf_cluster(canvas, 61, 37 + leaf_sway, flip=False)
    draw_nest_leaf_cluster(canvas, 131, 37 + (1 - leaf_sway), flip=True)
    draw_nest_leaf_cluster(canvas, 25, 51, flip=False)
    draw_nest_leaf_cluster(canvas, 167, 51, flip=True)

    # 2. Punggung belakang mangkuk sarang (anyaman kayu & akar yang lebih dalam)
    fill_ellipse(canvas, cx, 55, 82, 12, "h")
    fill_ellipse(canvas, cx, 54, 79, 10, "d")

    # Tekstur anyaman dinding belakang
    for rx in range(22, 171, 6):
        set_px(canvas, rx, 48, "D")
        set_px(canvas, rx + 2, 50, "h")
        set_px(canvas, rx + 3, 49, "D")

    # 3. Alas jerami emas empuk di dalam mangkuk sarang (kiri-atas lebih terang)
    fill_ellipse(canvas, cx, 56, 73, 10, "D")
    fill_ellipse(canvas, cx - 2, 55, 69, 8.5, "p")
    fill_ellipse(canvas, cx - 4, 54, 62, 6.8, "i")
    fill_ellipse(canvas, cx - 10, 53, 38, 4.5, "I")

    # Garis-garis helai jerami & bantal bulu halus
    for sx in range(36, 156, 5):
        sy = 52 + ((sx * 7) % 7)
        key = "I" if sx < 100 else "y"
        set_px(canvas, sx, sy, key)
        set_px(canvas, sx + 1, sy, "p" if sx > 110 else "i")
        if sx % 10 == 1:
            set_px(canvas, sx + 2, sy - 1, "y")

    # 4. Bibir depan mangkuk sarang (anyaman ranting depan agar NPC terlihat tenggelam nyaman di dalam)
    for x in range(12, 181):
        rel = (x - cx) / 84.0
        if abs(rel) > 1.0:
            continue
        arc = math.sqrt(max(0.0, 1.0 - rel * rel))
        top_y = round(61 + 6 * (1.0 - arc) - 4 * arc)
        # Bibir tebal 7-8 px di bagian depan-bawah
        for dy in range(0, 8):
            yy = top_y + dy
            if yy >= NEST_H - 2:
                continue
            if dy <= 1:
                col = "p" if x < cx + 25 else "D"
            elif dy <= 3:
                col = "D" if ((x + dy) % 5 != 0) else "p"
            elif dy <= 5:
                col = "d" if ((x * 3 + dy) % 4 != 0) else "D"
            else:
                col = "h"
            set_px(canvas, x, yy, col)

    # Akar penopang kiri & kanan + lumut di dasar rumput (y = 66..68)
    for rx in (24, 56, 96, 136, 168):
        fill_ellipse(canvas, rx, 66, 6, 2.2, "h")
        fill_ellipse(canvas, rx - 1, 65, 4, 1.5, "d")
    draw_nest_leaf_cluster(canvas, 34, 65, flip=False)
    draw_nest_leaf_cluster(canvas, 158, 65, flip=True)
    fill_ellipse(canvas, 80, 66, 5, 2, "f")
    set_px(canvas, 79, 65, "F")
    fill_ellipse(canvas, 114, 66, 5, 2, "f")
    set_px(canvas, 113, 65, "F")

    # 5. Dua lentera sarang mungil di pinggir cabang kiri & kanan
    draw_nest_lantern(canvas, 29, 49, lit=is_night, phase=phase)
    draw_nest_lantern(canvas, 163, 49, lit=is_night, phase=(phase + 1) % 4)

    # 6. Outline luar 1 px wajib
    apply_outline(canvas, "k")

    # 7. Efek suasana hidup tanpa merusak outline luar
    if is_night:
        # Pijar hangat kunang-kunang & bintang mimpi lembut di atas sarang (23:00–06:00)
        ff = [
            (40 + (phase % 2), 34 - (phase // 2), "Y", True),
            (150 - (phase % 2), 32 - ((phase + 1) % 2), "Y", False),
            (96 + (phase - 1), 26 - (phase % 2), "X", True),
            (74, 30 - ((phase + 2) % 3), "y", False),
            (118, 28 - ((phase + 1) % 3), "y", False),
            (29, 44, "o", False),
            (163, 44, "o", False),
        ]
        for sx, sy, col, cross in ff:
            draw_sparkle(canvas, sx, sy, col, cross=cross)
    else:
        # Siang: satu-dua debu cahaya emas & daun melayang lembut
        day_motes = [
            (72, 34 - (phase % 2), "I", False),
            (122, 36 - ((phase + 1) % 2), "j", False),
        ]
        for sx, sy, col, cross in day_motes:
            draw_sparkle(canvas, sx, sy, col, cross=cross)

    return canvas


# ============================================================================
# 2. NPC DINING AREA (160x64, anchor 80,60)
# ============================================================================

DINING_W = 160
DINING_H = 64
DINING_ANCHOR = (80, 60)


def draw_apple_or_berry(canvas: Canvas, cx: int, cy: int, color: str, hi: str) -> None:
    fill_ellipse(canvas, cx, cy, 2.2, 2.0, color)
    set_px(canvas, cx - 1, cy - 1, hi)
    set_px(canvas, cx, cy - 2, "f")


def render_dining_frame(frame_idx: int) -> Canvas:
    canvas = create_canvas(DINING_W, DINING_H)
    is_meal = frame_idx >= 4
    phase = frame_idx % 4
    cx = 80

    # 1. Dua tiang kayu penyangga palang buah atas untuk bat_bot (target y ~ 28 di x=52 & x=108)
    for post_x in (34, 126):
        fill_rect(canvas, post_x - 2, 16, post_x + 2, 59, "d")
        fill_rect(canvas, post_x - 2, 16, post_x - 1, 58, "D")
        fill_rect(canvas, post_x + 1, 18, post_x + 2, 59, "h")
        # Kaki tiang melebar di dasar rumput
        fill_rect(canvas, post_x - 4, 57, post_x + 4, 59, "h")
        fill_rect(canvas, post_x - 3, 56, post_x + 2, 57, "d")

    # 2. Palang kayu horizontal di atas (y = 18..22) tempat kelelawar bertengger & buah gantung
    fill_rect(canvas, 28, 17, 132, 21, "d")
    fill_rect(canvas, 28, 17, 132, 18, "p")
    fill_rect(canvas, 29, 19, 131, 19, "D")
    fill_rect(canvas, 29, 21, 131, 21, "h")
    # Atap kecil kayu / daun pelindung di tengah palang
    fill_rect(canvas, 62, 13, 98, 16, "f")
    fill_rect(canvas, 64, 12, 96, 14, "F")
    fill_rect(canvas, 68, 12, 90, 12, "j")

    # Buah berry & apel gantung di palang untuk bat_bot (around x=48..58 & x=102..112, y=24..28)
    for bx, col, hi in (
        (46, "e", "o"),
        (54, "v", "w"),
        (60, "y", "Y"),
        (100, "y", "Y"),
        (106, "e", "o"),
        (114, "v", "w"),
    ):
        set_px(canvas, bx, 22, "f")
        set_px(canvas, bx, 23, "F")
        draw_apple_or_berry(canvas, bx, 25, col, hi)

    # Lentera gantung di ujung kiri dan kanan palang
    for lx in (30, 130):
        set_px(canvas, lx, 22, "u")
        fill_rect(canvas, lx - 2, 23, lx + 2, 27, "n")
        glow_col = "Y" if (is_meal and phase % 2 == 0) else "y"
        fill_rect(canvas, lx - 1, 24, lx + 1, 26, "o")
        set_px(canvas, lx, 25, glow_col)

    # 3. Tong makanan kayu kecil di sisi kiri (x = 12..26, y = 42..59)
    fill_rect(canvas, 13, 43, 25, 59, "d")
    fill_rect(canvas, 14, 44, 21, 58, "D")
    fill_rect(canvas, 22, 44, 25, 59, "h")
    fill_rect(canvas, 13, 47, 25, 48, "u")  # ring besi atas
    fill_rect(canvas, 13, 54, 25, 55, "u")  # ring besi bawah
    fill_ellipse(canvas, 19, 43, 6, 2, "p")
    if is_meal:
        draw_apple_or_berry(canvas, 17, 41, "e", "o")
        draw_apple_or_berry(canvas, 21, 41, "y", "Y")

    # 4. Bak air minum batu biru sejuk di sisi kanan (x = 132..149, y = 48..59)
    fill_rect(canvas, 133, 49, 148, 59, "u")
    fill_rect(canvas, 134, 49, 144, 57, "g")
    fill_rect(canvas, 135, 49, 147, 50, "l")
    # Permukaan air berkilau
    fill_rect(canvas, 135, 50, 146, 52, "z")
    fill_rect(canvas, 136, 50, 144, 51, "Z")
    set_px(canvas, 137 + (phase % 3), 50, "q")
    set_px(canvas, 142 - (phase % 2), 51, "X")

    # 5. Meja / palung makan kayu utama rendah di tengah (x = 38..122, y = 46..59)
    # Kaki penyangga
    for leg_x in (44, 79, 114):
        fill_rect(canvas, leg_x - 2, 55, leg_x + 2, 59, "h")
        fill_rect(canvas, leg_x - 1, 55, leg_x, 58, "d")

    # Badan palung panjang
    fill_rect(canvas, 39, 47, 121, 56, "d")
    fill_rect(canvas, 40, 47, 115, 52, "D")
    fill_rect(canvas, 40, 47, 118, 48, "p")
    fill_rect(canvas, 40, 54, 121, 56, "h")
    # Ceruk bagian dalam palung
    fill_rect(canvas, 42, 46, 118, 48, "h")

    # 6. Mangkuk hewan di depan palung (untuk cat_bot & dog_bot)
    for bowl_x, rim_col in ((46, "Z"), (70, "e"), (92, "y"), (114, "G")):
        fill_rect(canvas, bowl_x - 5, 56, bowl_x + 5, 59, "u")
        fill_rect(canvas, bowl_x - 4, 56, bowl_x + 3, 57, rim_col)
        fill_rect(canvas, bowl_x - 4, 58, bowl_x + 4, 59, "n")
        if is_meal:
            fill_rect(canvas, bowl_x - 3, 55, bowl_x + 3, 56, "p")
            set_px(canvas, bowl_x - 1, 54, "I")
            set_px(canvas, bowl_x + 1, 54, "S")

    # 7. Sajian makanan di dalam palung panjang
    if is_meal:
        # Ikan biru untuk kucing (kiri), daging/paha panggang untuk naga & anjing (tengah-kanan), buah beri
        # Ikan biru 1
        fill_ellipse(canvas, 50, 46, 4.0, 2.0, "Z")
        set_px(canvas, 49, 45, "X")
        set_px(canvas, 54, 46, "z")
        # Daging / roast untuk anjing & naga
        fill_ellipse(canvas, 65, 45, 4.5, 2.5, "S")
        fill_ellipse(canvas, 64, 44, 3.0, 1.5, "H")
        set_px(canvas, 70, 45, "w")  # tulang putih
        set_px(canvas, 71, 44, "w")
        # Buah & roti keemasan di tengah
        fill_ellipse(canvas, 80, 45, 4.5, 2.5, "y")
        fill_ellipse(canvas, 79, 44, 3.0, 1.5, "Y")
        draw_apple_or_berry(canvas, 88, 45, "e", "o")
        # Daging panggang 2 & ikan 2 di sisi kanan
        fill_ellipse(canvas, 98, 45, 4.5, 2.5, "S")
        fill_ellipse(canvas, 97, 44, 3.0, 1.5, "H")
        set_px(canvas, 103, 45, "w")
        fill_ellipse(canvas, 111, 46, 3.8, 2.0, "Z")
        set_px(canvas, 110, 45, "X")
    else:
        # Sisa remah bersih / serbet kain rapi saat di luar jam makan
        fill_rect(canvas, 56, 47, 64, 48, "I")
        fill_rect(canvas, 92, 47, 100, 48, "i")
        draw_apple_or_berry(canvas, 80, 46, "e", "o")

    # Rumput/lumut pemanis di pangkal kaki kiri & kanan
    draw_nest_leaf_cluster(canvas, 33, 58, flip=False)
    draw_nest_leaf_cluster(canvas, 127, 58, flip=True)

    # 8. Outline luar 1 px wajib
    apply_outline(canvas, "k")

    # 9. Uap hangat makanan pagi & kilau segar saat 06:00–06:30 ("meal")
    if is_meal:
        steam_spots = [
            (63, 39 - phase, "w"),
            (64, 37 - ((phase + 1) % 3), "q"),
            (79, 38 - ((phase + 1) % 4), "w"),
            (81, 35 - (phase % 3), "I"),
            (97, 39 - ((phase + 2) % 4), "w"),
            (98, 36 - (phase % 3), "q"),
            (51, 41 - (phase % 2), "X"),
            (111, 41 - ((phase + 1) % 2), "X"),
        ]
        for sx, sy, col in steam_spots:
            draw_sparkle(canvas, sx, sy, col, cross=False)
        draw_sparkle(canvas, 30, 29, "Y", cross=False)
        draw_sparkle(canvas, 130, 29, "Y", cross=False)

    return canvas


# ============================================================================
# Export & QA helpers
# ============================================================================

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


def write_prop_atlas(
    prop_id: str,
    fw: int,
    fh: int,
    anchor: tuple[int, int],
    clip_names: tuple[str, str],
    durations: tuple[list[int], list[int]],
    fps_pair: tuple[float, float],
    frames: list[list[list[Rgba]]],
) -> Image.Image:
    cols = 4
    rows = 2
    out_dir = PROPS_DIR / prop_id
    out_dir.mkdir(parents=True, exist_ok=True)

    sheet = Image.new("RGBA", (fw * cols, fh * rows), (0, 0, 0, 0))
    for idx, frame in enumerate(frames):
        col = idx % cols
        row = idx // cols
        ox = col * fw
        oy = row * fh
        fim = Image.new("RGBA", (fw, fh), (0, 0, 0, 0))
        px = fim.load()
        for y in range(fh):
            for x in range(fw):
                px[x, y] = frame[y][x]
        sheet.alpha_composite(fim, (ox, oy))
        if idx == 0:
            fim.save(out_dir / "icon.png")

    sheet.save(out_dir / "sheet.png")

    meta = {
        "schemaVersion": 1,
        "id": prop_id,
        "image": "sheet.png",
        "frameWidth": fw,
        "frameHeight": fh,
        "columns": cols,
        "anchor": {"x": anchor[0], "y": anchor[1]},
        "animations": {
            clip_names[0]: {
                "frames": [0, 1, 2, 3],
                "durationsMs": durations[0],
                "fps": fps_pair[0],
                "loop": True,
            },
            clip_names[1]: {
                "frames": [4, 5, 6, 7],
                "durationsMs": durations[1],
                "fps": fps_pair[1],
                "loop": True,
            },
        },
        "wearables": [],
    }
    (out_dir / f"{prop_id}.json").write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")
    return sheet


def build_combined_preview(nest_sheet: Image.Image, dining_sheet: Image.Image) -> None:
    PREVIEW_PATH.parent.mkdir(parents=True, exist_ok=True)
    scale = 2
    gap = 16
    w = max(nest_sheet.width, dining_sheet.width) * scale + 32
    h = (nest_sheet.height + dining_sheet.height) * scale + gap + 32
    bg = Image.new("RGBA", (w, h), (30, 22, 42, 255))
    px = bg.load()
    tile = 16
    for y in range(h):
        for x in range(w):
            if (x // tile + y // tile) % 2 == 0:
                px[x, y] = (38, 30, 52, 255)
            else:
                px[x, y] = (28, 22, 40, 255)

    nest_up = nest_sheet.resize((nest_sheet.width * scale, nest_sheet.height * scale), Image.Resampling.NEAREST)
    dining_up = dining_sheet.resize((dining_sheet.width * scale, dining_sheet.height * scale), Image.Resampling.NEAREST)
    bg.alpha_composite(nest_up, (16, 16))
    bg.alpha_composite(dining_up, (16, 16 + nest_up.height + gap))
    bg.save(PREVIEW_PATH)


def main() -> int:
    palette = load_palette()

    nest_frames = [canvas_to_rgba(render_nest_frame(i), palette) for i in range(8)]
    nest_colors, nest_bin = validate_frames(nest_frames)
    if not nest_bin or nest_colors > 32:
        raise RuntimeError(f"npc_nest QA gagal: colors={nest_colors}, binary_alpha={nest_bin}")

    dining_frames = [canvas_to_rgba(render_dining_frame(i), palette) for i in range(8)]
    dining_colors, dining_bin = validate_frames(dining_frames)
    if not dining_bin or dining_colors > 32:
        raise RuntimeError(f"npc_dining QA gagal: colors={dining_colors}, binary_alpha={dining_bin}")

    nest_sheet = write_prop_atlas(
        prop_id="npc_nest",
        fw=NEST_W,
        fh=NEST_H,
        anchor=NEST_ANCHOR,
        clip_names=("idle", "night"),
        durations=([340, 340, 340, 340], [280, 280, 280, 280]),
        fps_pair=(2.9, 3.6),
        frames=nest_frames,
    )
    dining_sheet = write_prop_atlas(
        prop_id="npc_dining",
        fw=DINING_W,
        fh=DINING_H,
        anchor=DINING_ANCHOR,
        clip_names=("idle", "meal"),
        durations=([340, 340, 340, 340], [220, 220, 220, 220]),
        fps_pair=(2.9, 4.5),
        frames=dining_frames,
    )
    build_combined_preview(nest_sheet, dining_sheet)

    print(
        f"Generated npc_nest ({nest_sheet.width}x{nest_sheet.height}, {nest_colors} colors, bin={nest_bin}) "
        f"and npc_dining ({dining_sheet.width}x{dining_sheet.height}, {dining_colors} colors, bin={dining_bin})"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
