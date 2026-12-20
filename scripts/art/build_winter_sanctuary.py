#!/usr/bin/env python3
"""Generator deterministik sprite pixel-art 2.5D untuk ekspansi Winter Snowstorm & Sanctuary:
  1. npc_nest_shelter (240x120, 16 frame 4x4, anchor 120,116) — Gubuk atap kayu & dinding
     pelindung di atas Sarang NPC (lapisan belakang + lapisan atap depan, varian normal & salju)
     sehingga kepingan badai salju berhenti di atap kayu dan dinding samping.
  2. hearth_bot       (48x48, 16 frame 8x2, anchor 24,46) — Bot Penghangat tungku/perapian
     bercerobong asap & syal merah-emas yang menyala hangat ketika pemain mendekat saat badai salju.

Aturan visual resmi (`art/palette.json` & `art/ATLAS_CONTRACT.md`):
- Maksimal 32 warna unik per aset dari palet resmi.
- Outline luar 1 px `#120D18` (`k`), pencahayaan 225 deg kiri-atas, alpha biner 0/255, tanpa AA.
"""

from __future__ import annotations

import json
import math
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
PALETTE_PATH = ROOT / "art" / "palette.json"
PROPS_DIR = ROOT / "app" / "src" / "main" / "assets" / "props"
CHARS_DIR = ROOT / "app" / "src" / "main" / "assets" / "characters"
PREVIEW_DIR = ROOT / "art" / "out"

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


def canvas_to_rgba(canvas: Canvas, palette: dict[str, Rgba]) -> list[list[Rgba]]:
    transparent: Rgba = (0, 0, 0, 0)
    return [[palette[cell] if cell is not None else transparent for cell in row] for row in canvas]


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


# ============================================================================
# 1. NPC NEST WOODEN SHELTER (240x120, anchor 120,116)
# ============================================================================
# Geometri atap & dinding persis selaras dengan NestShelterBounds di Kotlin:
# - anchor = (120, 116) -> groundY = 116
# - roofLeftX = 2 (dx=-118), roofRightX = 237 (dx=+117)
# - roofPeakY = 8 (dy=-108), roofEavesY = 34 (dy=-82)
# - leftWall = 12..21 (dx=-108..-99), rightWall = 218..227 (dx=+98..+107)

SHELTER_W = 240
SHELTER_H = 120
SHELTER_ANCHOR = (120, 116)
SHELTER_CX = 120
ROOF_PEAK_Y = 8
ROOF_EAVES_Y = 34
ROOF_HALF_SPAN = 118


def roof_top_y(x: int) -> int:
    dist = abs(x - SHELTER_CX)
    frac = min(1.0, dist / float(ROOF_HALF_SPAN))
    return round(ROOF_PEAK_Y + frac * (ROOF_EAVES_Y - ROOF_PEAK_Y))


def draw_cabin_window(canvas: Canvas, cx: int, cy: int, warm_lit: bool, phase: int) -> None:
    # Bingkai kayu jendela 16x14
    fill_rect(canvas, cx - 8, cy - 7, cx + 8, cy + 7, "h")
    fill_rect(canvas, cx - 7, cy - 6, cx + 7, cy + 6, "d")
    fill_rect(canvas, cx - 7, cy - 6, cx + 6, cy - 6, "p")
    # Kaca jendela (hangat menyala saat salju/badai, biru senja tenang saat normal)
    if warm_lit:
        pane_base = "o"
        pane_hi = "Y" if phase % 2 == 0 else "y"
        pane_core = "I" if phase in (1, 2) else "Y"
    else:
        pane_base = "n"
        pane_hi = "u"
        pane_core = "g"
    fill_rect(canvas, cx - 5, cy - 4, cx + 5, cy + 4, pane_base)
    fill_rect(canvas, cx - 4, cy - 3, cx + 3, cy + 2, pane_hi)
    fill_rect(canvas, cx - 3, cy - 2, cx + 1, cy, pane_core)
    # Palang kayu silang jendela
    fill_rect(canvas, cx - 5, cy, cx + 5, cy, "h")
    fill_rect(canvas, cx, cy - 4, cx, cy + 4, "h")
    # Ambang jendela bawah
    fill_rect(canvas, cx - 9, cy + 6, cx + 9, cy + 8, "d")
    fill_rect(canvas, cx - 9, cy + 6, cx + 8, cy + 6, "p")


def draw_hanging_lantern(canvas: Canvas, x: int, top_y: int, lit: bool, phase: int) -> None:
    # Rantai gantung
    fill_rect(canvas, x, top_y, x, top_y + 3, "u")
    # Badan lentera
    fill_rect(canvas, x - 3, top_y + 4, x + 3, top_y + 5, "n")
    fill_rect(canvas, x - 2, top_y + 6, x + 2, top_y + 11, "n")
    fill_rect(canvas, x - 3, top_y + 11, x + 3, top_y + 12, "u")
    if lit:
        fill_rect(canvas, x - 1, top_y + 6, x + 1, top_y + 10, "o")
        core_col = "Y" if phase % 2 == 0 else "y"
        set_px(canvas, x, top_y + 7, core_col)
        set_px(canvas, x, top_y + 8, "w" if phase == 1 else "Y")
        set_px(canvas, x, top_y + 9, "y")
    else:
        fill_rect(canvas, x - 1, top_y + 6, x + 1, top_y + 10, "D")
        set_px(canvas, x, top_y + 8, "y")


def render_shelter_back(is_snow: bool, phase: int) -> Canvas:
    """Lapisan belakang gubuk (digambar di BELAKANG NPC & Devil): dinding papan kayu belakang,
    tiang penyangga interior, kasau dalam, jendela hangat, dan lentera gantung."""
    canvas = create_canvas(SHELTER_W, SHELTER_H)

    # 1. Segitiga dinding gable belakang di bawah puncak atap (y = roof_top_y + 6 .. 38)
    for x in range(16, 224):
        top_y = roof_top_y(x) + 7
        for y in range(top_y, 38):
            plank_row = (y - 10) % 5
            if plank_row == 0:
                col = "k" if (x % 2 == 0) else "h"
            elif plank_row == 1:
                col = "d" if x < SHELTER_CX + 35 else "h"
            else:
                col = "h"
            set_px(canvas, x, y, col)

    # 2. Dinding papan kayu horizontal bagian belakang (x = 16..223, y = 38..115)
    # Dibuat bernuansa coklat hangat redup agar siluet semua 9 hewan NPC & Devil kontras tajam!
    for y in range(38, 116):
        plank_idx = (y - 38) // 7
        local_y = (y - 38) % 7
        for x in range(16, 224):
            # Sambungan vertikal papan kayu bergantian per baris
            joint_offset = (plank_idx % 3) * 23 + 11
            is_joint = (x + joint_offset) % 44 == 0
            if local_y == 0 or is_joint:
                col = "h"
            elif local_y == 1:
                col = "D" if (x < 95 and ((x + plank_idx) % 5 != 0)) else "d"
            elif local_y <= 5:
                col = "d" if ((x + y) % 11 != 0) else "h"
            else:
                col = "h"
            set_px(canvas, x, y, col)

    # 3. Balok penyangga vertikal belakang & palang lintang tengah (rangka kayu kokoh)
    for post_x in (17, 74, 165, 222):
        fill_rect(canvas, post_x - 3, 35, post_x + 3, 115, "h")
        fill_rect(canvas, post_x - 2, 36, post_x + 1, 115, "d")
        fill_rect(canvas, post_x - 2, 36, post_x - 1, 114, "D")
        # Paku besi kecil di balok
        set_px(canvas, post_x, 42, "u")
        set_px(canvas, post_x, 82, "u")

    # Palang kayu mendatar atas & dasar papan lantai dinding belakang
    fill_rect(canvas, 14, 34, 225, 39, "h")
    fill_rect(canvas, 15, 35, 224, 37, "d")
    fill_rect(canvas, 15, 35, 220, 35, "D")
    fill_rect(canvas, 14, 108, 225, 115, "h")
    fill_rect(canvas, 15, 109, 224, 111, "d")

    # 4. Dua jendela kayu hangat di dinding belakang (kiri & kanan tengah)
    draw_cabin_window(canvas, 48, 62, warm_lit=is_snow, phase=phase)
    draw_cabin_window(canvas, 192, 62, warm_lit=is_snow, phase=(phase + 1) % 4)

    # Rak kayu mungil & perisai kayu hias di tengah dinding belakang
    fill_rect(canvas, 104, 54, 136, 58, "h")
    fill_rect(canvas, 105, 54, 135, 56, "D")
    fill_rect(canvas, 106, 54, 132, 54, "p")
    # Lentera kecil di atas rak tengah saat snowstorm
    if is_snow:
        fill_rect(canvas, 117, 47, 123, 53, "n")
        fill_rect(canvas, 118, 48, 122, 52, "o")
        fill_rect(canvas, 119, 49, 121, 51, "Y" if phase % 2 == 0 else "y")
        set_px(canvas, 120, 49, "w")

    # 5. Dua lentera gantung hangat di bawah balok langit-langit
    draw_hanging_lantern(canvas, 84, 39, lit=is_snow, phase=phase)
    draw_hanging_lantern(canvas, 156, 39, lit=is_snow, phase=(phase + 2) % 4)

    # 6. Outline luar 1 px
    apply_outline(canvas, "k")

    # Sparkle cahaya hangat interior saat musim dingin/badai salju
    if is_snow:
        for sx, sy, col in (
            (84, 53 + (phase % 2), "Y"),
            (156, 53 + ((phase + 1) % 2), "Y"),
            (120, 44 - (phase % 2), "y"),
        ):
            draw_sparkle(canvas, sx, sy, col, cross=False)

    return canvas


def render_shelter_roof(is_snow: bool, phase: int) -> Canvas:
    """Lapisan depan/atap gubuk (digambar DI DEPAN NPC & Devil agar mereka benar-benar berteduh
    di bawah atap kayu & terlindung dinding samping): atap sirap kayu miring + tiang dinding samping
    kanan/kiri + lapisan salju tebal menumpuk di atap & dinding kanan saat musim salju."""
    canvas = create_canvas(SHELTER_W, SHELTER_H)

    # 1. Dua dinding pilar kayu samping depan (kiri x=11..19 & kanan x=220..228) penahan badai angin
    for side_idx, (wx0, wx1) in enumerate(((11, 19), (220, 228))):
        for y in range(34, 116):
            for x in range(wx0, wx1 + 1):
                if x == wx0:
                    col = "p" if side_idx == 0 else "D"
                elif x <= wx0 + 2:
                    col = "D" if (y % 6 != 0) else "p"
                elif x <= wx1 - 2:
                    col = "d" if (y % 5 != 0) else "h"
                else:
                    col = "h"
                set_px(canvas, x, y, col)
        # Pengikat besi & umpak batu/kayu di dasar tiang
        fill_rect(canvas, wx0 - 1, 56, wx1 + 1, 58, "u")
        fill_rect(canvas, wx0 - 1, 90, wx1 + 1, 92, "u")
        fill_rect(canvas, wx0 - 2, 111, wx1 + 2, 115, "h")
        fill_rect(canvas, wx0 - 1, 111, wx1 + 1, 113, "d")
        # Penopang siku diagonal kayu ke atap (bracing)
        for step in range(12):
            bx = (wx1 + 1 + step) if side_idx == 0 else (wx0 - 1 - step)
            by = 49 - step
            fill_rect(canvas, bx - 1, by, bx + 1, by + 2, "d")
            set_px(canvas, bx, by, "p")

    # 2. Balok lisplang / tritisan kayu di bawah atap (x = 8..231, y = 33..38)
    fill_rect(canvas, 8, 33, 231, 38, "h")
    fill_rect(canvas, 9, 34, 230, 36, "d")
    fill_rect(canvas, 9, 34, 228, 34, "p")
    # Deretan ujung kasau kayu menonjol kecil tiap 16 px
    for rx in range(20, 225, 16):
        fill_rect(canvas, rx - 1, 36, rx + 1, 39, "h")
        set_px(canvas, rx, 37, "D")

    # 3. Atap sirap kayu miring (pitched wooden shingle roof) dari puncak (120, 8) ke tepi (2 & 237, 34)
    for x in range(2, 238):
        top_y = roof_top_y(x)
        # Ketebalan atap sirap 12 px mengikuti sudut kemiringan
        bottom_y = min(37, top_y + 12)
        is_left_slope = x <= SHELTER_CX
        for y in range(top_y, bottom_y + 1):
            depth = y - top_y
            # Pola genteng/sirap kayu bertingkat
            shingle_tier = depth // 4
            shingle_edge = (depth % 4 == 3)
            shingle_gap = ((x + shingle_tier * 5) % 10 == 0)
            if depth == 0:
                col = "p" if is_left_slope else "D"
            elif depth == bottom_y - top_y:
                col = "h"
            elif shingle_edge or shingle_gap:
                col = "h"
            else:
                if is_left_slope:
                    col = "p" if (depth <= 2 or (x + depth) % 7 == 0) else "D"
                else:
                    col = "D" if (depth <= 2) else "d"
            set_px(canvas, x, y, col)

    # Bubungan kayu kokoh di puncak atap (cx = 120)
    fill_rect(canvas, SHELTER_CX - 6, ROOF_PEAK_Y - 2, SHELTER_CX + 6, ROOF_PEAK_Y + 3, "h")
    fill_rect(canvas, SHELTER_CX - 5, ROOF_PEAK_Y - 1, SHELTER_CX + 5, ROOF_PEAK_Y + 1, "D")
    fill_rect(canvas, SHELTER_CX - 4, ROOF_PEAK_Y - 1, SHELTER_CX + 2, ROOF_PEAK_Y - 1, "p")

    # 4. Lapisan salju tebal & es menggantung saat musim Salju / Snowstorm!
    if is_snow:
        for x in range(3, 237):
            top_y = roof_top_y(x)
            # Kontur tumpukan salju lembut bergelombang (lebih tebal di sisi kanan tempat angin menabrak)
            wind_drift = 2 if x > SHELTER_CX else 0
            wave = round(1.5 * math.sin(x * 0.14) + 1.0 * math.cos(x * 0.27))
            snow_thick = max(4, 6 + wind_drift + wave)
            for dy in range(-2, snow_thick):
                yy = top_y + dy
                if yy < 2 or yy > 37:
                    continue
                if dy <= 0:
                    col = "w"
                elif dy <= snow_thick - 3:
                    col = "q" if ((x + dy) % 4 != 0) else "w"
                elif dy == snow_thick - 2:
                    col = "X"
                else:
                    col = "x"
                set_px(canvas, x, yy, col)

        # Es kristal kecil (icicles) menggantung rapi di sepanjang tepi tritisan atap
        for ix in (14, 32, 56, 80, 162, 188, 210, 228):
            eave_y = min(37, roof_top_y(ix) + 12)
            icicle_len = 3 + ((ix * 7) % 4)
            for dy in range(1, icicle_len + 1):
                col = "w" if dy == 1 else ("q" if dy <= icicle_len - 1 else "X")
                set_px(canvas, ix, eave_y + dy, col)
                if dy <= 2:
                    set_px(canvas, ix + 1, eave_y + dy, "X")

        # Tumpukan salju menempel di sisi luar dinding kanan (menahan angin badai dari kanan ke kiri!)
        for y in range(42, 115):
            # Makin tebal di dasar dinding kanan tempat salju jatuh & berhenti
            base_pile = max(0, (y - 84) // 4)
            drift_w = 2 + ((y * 5) % 2) + base_pile
            for dx in range(0, min(9, drift_w)):
                sx = 228 + dx
                if sx < SHELTER_W - 2:
                    col = "w" if dx == 0 else ("q" if dx <= 2 else "X")
                    set_px(canvas, sx, y, col)
        # Gundukan kecil di luar dinding kiri bawah
        for y in range(98, 115):
            pile_w = max(1, (y - 96) // 3)
            for dx in range(pile_w):
                sx = 10 - dx
                if sx >= 2:
                    set_px(canvas, sx, y, "w" if dx == 0 else "q")

    # 5. Outline luar 1 px wajib
    apply_outline(canvas, "k")

    # Kilau lembut kristal salju di atas atap saat musim dingin
    if is_snow:
        shimmers = [
            (48 + (phase % 2), roof_top_y(48) - 2, "w"),
            (120, ROOF_PEAK_Y - 3, "q" if phase % 2 == 0 else "w"),
            (188 - (phase % 2), roof_top_y(188) - 2, "w"),
            (231, 68 + phase * 3, "q"),
        ]
        for sx, sy, col in shimmers:
            draw_sparkle(canvas, sx, sy, col, cross=(sx == 120))

    return canvas


# ============================================================================
# 2. HEARTH BOT — BOT PENGHANGAT MUSIM DINGIN (48x48, 16 frame 8x2, anchor 24,46)
# ============================================================================

BOT_W = 48
BOT_H = 48
BOT_ANCHOR = (24, 46)


def render_hearth_bot_frame(frame_idx: int) -> Canvas:
    """Menggambar 1 frame Hearth Bot 48x48:
    - frame 0..7 : `idle` (siaga hangat saat badai salju)
    - frame 8..15: `warming` (aktif memancarkan kehangatan maksimal saat pemain mendekat!)
    """
    canvas = create_canvas(BOT_W, BOT_H)
    is_warming = frame_idx >= 8
    local = frame_idx % 8
    cx = 24

    # Bounce vertikal halus
    if is_warming:
        bob = -2 if local in (1, 2, 5, 6) else (-1 if local in (3, 7) else 0)
    else:
        bob = -1 if local in (2, 3, 6, 7) else 0

    # 1. Kaki bot logam mungil (tetap menapak kuat di y = 41..45)
    left_foot_y = 42 + (1 if (is_warming and local in (1, 2)) else 0)
    right_foot_y = 42 + (1 if (is_warming and local in (5, 6)) else 0)
    for fx, fy in ((cx - 5, left_foot_y), (cx + 5, right_foot_y)):
        fill_rect(canvas, fx - 3, fy, fx + 3, 45, "u")
        fill_rect(canvas, fx - 2, fy, fx + 1, 44, "g")
        fill_rect(canvas, fx - 2, fy, fx, fy + 1, "l")
        fill_rect(canvas, fx - 3, 45, fx + 3, 45, "n")

    # 2. Cerobong asap tungku mungil di puncak kiri kepala
    chim_x = cx - 6
    chim_top = 8 + bob
    fill_rect(canvas, chim_x - 2, chim_top, chim_x + 2, chim_top + 6, "u")
    fill_rect(canvas, chim_x - 2, chim_top + 1, chim_x, chim_top + 6, "g")
    fill_rect(canvas, chim_x - 3, chim_top - 1, chim_x + 3, chim_top, "D")
    fill_rect(canvas, chim_x - 3, chim_top - 1, chim_x + 1, chim_top - 1, "p")

    # 3. Badan utama tungku perapian bundar (warm cast-iron + tembaga hangat)
    body_top = 24 + bob
    body_bot = 42 + bob
    fill_rect(canvas, cx - 9, body_top, cx + 9, body_bot, "d")
    fill_rect(canvas, cx - 8, body_top - 1, cx + 8, body_bot + 1, "d")
    # Pencahayaan kiri-atas (tembaga/perunggu hangat)
    fill_rect(canvas, cx - 8, body_top, cx + 4, body_top + 2, "p")
    fill_rect(canvas, cx - 8, body_top + 1, cx - 6, body_bot - 1, "D")
    fill_rect(canvas, cx + 6, body_top + 2, cx + 8, body_bot, "h")
    fill_rect(canvas, cx - 7, body_bot - 1, cx + 7, body_bot + 1, "h")
    # Sabuk besi penguat tungku
    fill_rect(canvas, cx - 9, body_top + 1, cx + 9, body_top + 2, "u")
    fill_rect(canvas, cx - 8, body_top + 1, cx + 2, body_top + 1, "g")

    # 4. Ruang perapian menyala (arched firebox window di tengah perut!)
    fx0, fx1 = cx - 5, cx + 5
    fy0, fy1 = body_top + 5, body_bot - 2
    fill_rect(canvas, fx0 - 1, fy0 - 1, fx1 + 1, fy1 + 1, "n")
    fill_rect(canvas, fx0, fy0, fx1, fy1, "r")
    fill_rect(canvas, fx0 + 1, fy0 + 1, fx1 - 1, fy1, "R")

    # Api perapian beranimasi
    flame_shift = 1 if (local % 2 == 0) else 0
    if is_warming:
        # Kobaran api hangat membesar & terang keemasan!
        fill_rect(canvas, fx0, fy0 + 2, fx1, fy1, "e")
        fill_rect(canvas, fx0 + 1, fy0 + 1, fx1 - 1, fy1, "o")
        fill_rect(canvas, fx0 + 2, fy0 + 2 - flame_shift, fx1 - 2, fy1, "y")
        fill_rect(canvas, cx - 2, fy0 + 4 - flame_shift, cx + 2, fy1, "Y")
        fill_rect(canvas, cx - 1, fy1 - 2, cx + 1, fy1, "w")
    else:
        # Api unggun lembut menyala stabil
        fill_rect(canvas, fx0 + 1, fy0 + 4, fx1 - 1, fy1, "e")
        fill_rect(canvas, fx0 + 2, fy0 + 3 + flame_shift, fx1 - 2, fy1, "o")
        fill_rect(canvas, cx - 2, fy0 + 5 + flame_shift, cx + 2, fy1, "y")
        set_px(canvas, cx, fy1 - 1, "Y")

    # Jeruji besi tipis tungku di depan api
    for gx in (cx - 3, cx + 3):
        fill_rect(canvas, gx, fy0, gx, fy1, "u")

    # 5. Kepala retro bundar tembaga & layar visor mata hangat (y = 13..23)
    head_top = 13 + bob
    head_bot = 23 + bob
    fill_rect(canvas, cx - 8, head_top + 1, cx + 8, head_bot - 1, "D")
    fill_rect(canvas, cx - 7, head_top, cx + 7, head_bot, "D")
    fill_rect(canvas, cx - 6, head_top, cx + 3, head_top + 1, "p")
    fill_rect(canvas, cx + 5, head_top + 2, cx + 8, head_bot - 1, "d")
    # Kubah tembaga kecil & penutup telinga hangat (earmuff)
    fill_rect(canvas, cx - 10, head_top + 3, cx - 9, head_bot - 2, "R")
    set_px(canvas, cx - 10, head_top + 4, "e")
    fill_rect(canvas, cx + 9, head_top + 3, cx + 10, head_bot - 2, "R")
    set_px(canvas, cx + 9, head_top + 4, "e")

    # Layar visor muka gelap
    fill_rect(canvas, cx - 6, head_top + 2, cx + 6, head_bot - 2, "n")
    fill_rect(canvas, cx - 5, head_top + 3, cx + 5, head_bot - 3, "k")

    # Mata ekspresif hangat
    ey = head_top + 5
    if is_warming:
        # Mata bahagia melengkung ^ ^ terpisah jelas + pipi merona hangat!
        for ex in (cx - 3, cx + 3):
            set_px(canvas, ex - 1, ey, "y")
            set_px(canvas, ex, ey - 1, "w" if local % 2 == 0 else "Y")
            set_px(canvas, ex + 1, ey, "y")
        set_px(canvas, cx - 5, ey + 1, "o")
        set_px(canvas, cx + 5, ey + 1, "o")
        # Titik senyum mungil terpisah di bawah tengah
        set_px(canvas, cx - 1, ey + 2, "y")
        set_px(canvas, cx, ey + 2, "Y")
        set_px(canvas, cx + 1, ey + 2, "y")
    else:
        is_blink = local == 7
        for ex in (cx - 3, cx + 3):
            if is_blink:
                fill_rect(canvas, ex - 1, ey, ex + 1, ey, "y")
            else:
                fill_rect(canvas, ex - 1, ey - 1, ex + 1, ey + 1, "y")
                set_px(canvas, ex, ey - 1, "Y")
                set_px(canvas, ex - 1, ey - 1, "w")

    # 6. Syal rajut musim dingin merah-emas di leher (y = 22..25)
    scarf_y = 22 + bob
    fill_rect(canvas, cx - 8, scarf_y, cx + 8, scarf_y + 2, "R")
    fill_rect(canvas, cx - 7, scarf_y, cx + 5, scarf_y + 1, "e")
    # Garis aksen emas syal
    for sx in (cx - 5, cx - 1, cx + 3):
        set_px(canvas, sx, scarf_y + 1, "y")
    # Ujung syal berkibar di sisi kanan leher
    tail_wave = 1 if local in (1, 2, 5, 6) else 0
    fill_rect(canvas, cx + 6, scarf_y + 2, cx + 9 + tail_wave, scarf_y + 4, "R")
    fill_rect(canvas, cx + 7, scarf_y + 2, cx + 8 + tail_wave, scarf_y + 3, "e")
    set_px(canvas, cx + 8 + tail_wave, scarf_y + 4, "y")

    # 7. Kedua lengan bot dengan bola lentera/koil penghangat!
    if is_warming:
        arm_lift = -5 - (1 if local in (1, 2, 5, 6) else 0)
        # Lengan terangkat ceria memancarkan kehangatan
        fill_rect(canvas, cx - 13, body_top + 2 + arm_lift, cx - 10, body_top + 6 + arm_lift, "u")
        fill_rect(canvas, cx + 10, body_top + 2 + arm_lift, cx + 13, body_top + 6 + arm_lift, "u")
        # Bola penghangat menyala terang di kedua tangan
        for hx in (cx - 13, cx + 13):
            hy = body_top + 1 + arm_lift
            fill_ellipse(canvas, hx, hy, 2.4, 2.4, "o")
            fill_rect(canvas, hx - 1, hy - 1, hx + 1, hy + 1, "y")
            set_px(canvas, hx, hy, "w" if local % 2 == 0 else "Y")
    else:
        sway = 1 if local in (2, 3) else 0
        fill_rect(canvas, cx - 12, body_top + 4 + sway, cx - 10, body_top + 10 + sway, "u")
        fill_rect(canvas, cx + 10, body_top + 4 - sway, cx + 12, body_top + 10 - sway, "u")
        # Sarung tangan tembaga hangat
        fill_rect(canvas, cx - 13, body_top + 9 + sway, cx - 10, body_top + 12 + sway, "D")
        set_px(canvas, cx - 12, body_top + 10 + sway, "o")
        fill_rect(canvas, cx + 10, body_top + 9 - sway, cx + 13, body_top + 12 - sway, "D")
        set_px(canvas, cx + 11, body_top + 10 - sway, "o")

    # 8. Outline 1 px wajib
    apply_outline(canvas, "k")

    # 9. Kepulan uap hangat dari cerobong + percikan bara & hati hangat saat aktif!
    puff_rise = local % 4
    draw_sparkle(canvas, chim_x - (puff_rise // 2), max(2, chim_top - 3 - puff_rise), "w", cross=False)
    draw_sparkle(canvas, chim_x + 1 - (puff_rise // 2), max(2, chim_top - 5 - (puff_rise // 2)), "I", cross=False)

    if is_warming:
        # Percikan emas & gelombang kehangatan di sekitar Hearth Bot
        orb_spots = [
            (cx - 16, 16 - (local % 4), "Y", True),
            (cx + 16, 15 - ((local + 2) % 4), "Y", True),
            (cx - 12, 8 - (local % 3), "o", False),
            (cx + 12, 9 - ((local + 1) % 3), "y", False),
            (cx + 3, 5 - (local % 3), "e", False),
            (cx + 5, 5 - (local % 3), "e", False),
            (cx + 4, 6 - (local % 3), "e", False),
        ]
        for sx, sy, col, cross in orb_spots:
            draw_sparkle(canvas, sx, max(2, sy), col, cross=cross)
    else:
        draw_sparkle(canvas, cx + 10, 12 - (local % 3), "y", cross=False)

    return canvas


# ============================================================================
# Export & Preview
# ============================================================================

def write_atlas(
    out_dir: Path,
    atlas_id: str,
    fw: int,
    fh: int,
    cols: int,
    rows: int,
    anchor: tuple[int, int],
    animations: dict[str, dict[str, object]],
    frames: list[list[list[Rgba]]],
    icon_frame_index: int = 0,
) -> Image.Image:
    out_dir.mkdir(parents=True, exist_ok=True)
    sheet = Image.new("RGBA", (fw * cols, fh * rows), (0, 0, 0, 0))
    for idx, frame in enumerate(frames):
        col = idx % cols
        row = idx // cols
        fim = Image.new("RGBA", (fw, fh), (0, 0, 0, 0))
        px = fim.load()
        for y in range(fh):
            for x in range(fw):
                px[x, y] = frame[y][x]
        sheet.alpha_composite(fim, (col * fw, row * fh))
        if idx == icon_frame_index:
            fim.save(out_dir / "icon.png")

    sheet.save(out_dir / "sheet.png")
    meta = {
        "schemaVersion": 1,
        "id": atlas_id,
        "image": "sheet.png",
        "frameWidth": fw,
        "frameHeight": fh,
        "columns": cols,
        "anchor": {"x": anchor[0], "y": anchor[1]},
        "animations": animations,
        "wearables": [],
    }
    (out_dir / f"{atlas_id}.json").write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")
    return sheet


def save_checker_preview(img: Image.Image, path: Path, scale: int) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    up = img.resize((img.width * scale, img.height * scale), Image.Resampling.NEAREST)
    bg = Image.new("RGBA", (up.width + 24, up.height + 24), (26, 20, 38, 255))
    px = bg.load()
    for y in range(bg.height):
        for x in range(bg.width):
            if (x // 16 + y // 16) % 2 == 0:
                px[x, y] = (34, 28, 48, 255)
    bg.alpha_composite(up, (12, 12))
    bg.save(path)


def main() -> int:
    palette = load_palette()

    # 1. Build npc_nest_shelter (16 frames: 0..3 back_normal, 4..7 back_snow, 8..11 roof_normal, 12..15 roof_snow)
    shelter_frames: list[list[list[Rgba]]] = []
    for phase in range(4):
        shelter_frames.append(canvas_to_rgba(render_shelter_back(is_snow=False, phase=phase), palette))
    for phase in range(4):
        shelter_frames.append(canvas_to_rgba(render_shelter_back(is_snow=True, phase=phase), palette))
    for phase in range(4):
        shelter_frames.append(canvas_to_rgba(render_shelter_roof(is_snow=False, phase=phase), palette))
    for phase in range(4):
        shelter_frames.append(canvas_to_rgba(render_shelter_roof(is_snow=True, phase=phase), palette))

    sh_colors, sh_bin = validate_frames(shelter_frames)
    if not sh_bin or sh_colors > 32:
        raise RuntimeError(f"npc_nest_shelter QA gagal: colors={sh_colors}, binary_alpha={sh_bin}")

    shelter_sheet = write_atlas(
        out_dir=PROPS_DIR / "npc_nest_shelter",
        atlas_id="npc_nest_shelter",
        fw=SHELTER_W,
        fh=SHELTER_H,
        cols=4,
        rows=4,
        anchor=SHELTER_ANCHOR,
        animations={
            "back_normal": {
                "frames": [0, 1, 2, 3],
                "durationsMs": [320, 320, 320, 320],
                "fps": 3.1,
                "loop": True,
            },
            "back_snow": {
                "frames": [4, 5, 6, 7],
                "durationsMs": [260, 260, 260, 260],
                "fps": 3.8,
                "loop": True,
            },
            "roof_normal": {
                "frames": [8, 9, 10, 11],
                "durationsMs": [320, 320, 320, 320],
                "fps": 3.1,
                "loop": True,
            },
            "roof_snow": {
                "frames": [12, 13, 14, 15],
                "durationsMs": [260, 260, 260, 260],
                "fps": 3.8,
                "loop": True,
            },
        },
        frames=shelter_frames,
        icon_frame_index=12,
    )

    # 2. Build hearth_bot (16 frames: 0..7 idle, 8..15 warming)
    bot_frames = [canvas_to_rgba(render_hearth_bot_frame(i), palette) for i in range(16)]
    bot_colors, bot_bin = validate_frames(bot_frames)
    if not bot_bin or bot_colors > 32:
        raise RuntimeError(f"hearth_bot QA gagal: colors={bot_colors}, binary_alpha={bot_bin}")

    bot_sheet = write_atlas(
        out_dir=CHARS_DIR / "hearth_bot",
        atlas_id="hearth_bot",
        fw=BOT_W,
        fh=BOT_H,
        cols=8,
        rows=2,
        anchor=BOT_ANCHOR,
        animations={
            "idle": {
                "frames": [0, 1, 2, 3, 4, 5, 6, 7],
                "durationsMs": [180, 170, 180, 170, 180, 170, 180, 170],
                "fps": 5.7,
                "loop": True,
            },
            "warming": {
                "frames": [8, 9, 10, 11, 12, 13, 14, 15],
                "durationsMs": [110, 110, 110, 110, 110, 110, 110, 110],
                "fps": 9.1,
                "loop": True,
            },
        },
        frames=bot_frames,
        icon_frame_index=8,
    )

    # Simpan pratinjau pembesaran untuk inspeksi visual QA
    save_checker_preview(shelter_sheet, PREVIEW_DIR / "npc_nest_shelter_preview.png", scale=1)
    save_checker_preview(bot_sheet, PREVIEW_DIR / "hearth_bot_preview.png", scale=3)

    # Simpan komposit contoh (back_snow + npc_nest night + hearth_bot warming + roof_snow)
    nest_sheet_path = PROPS_DIR / "npc_nest" / "sheet.png"
    if nest_sheet_path.is_file():
        comp = Image.new("RGBA", (SHELTER_W, SHELTER_H), (0, 0, 0, 0))
        back_im = shelter_sheet.crop((0, SHELTER_H, SHELTER_W, SHELTER_H * 2))
        roof_im = shelter_sheet.crop((0, SHELTER_H * 3, SHELTER_W, SHELTER_H * 4))
        nest_im = Image.open(nest_sheet_path).crop((0, 72, 192, 144))
        bot_im = bot_sheet.crop((0, BOT_H, BOT_W, BOT_H * 2))
        comp.alpha_composite(back_im, (0, 0))
        comp.alpha_composite(nest_im, (SHELTER_CX - 96, SHELTER_ANCHOR[1] - 68))
        comp.alpha_composite(bot_im, (SHELTER_CX + 86 - BOT_ANCHOR[0], SHELTER_ANCHOR[1] - BOT_ANCHOR[1]))
        comp.alpha_composite(roof_im, (0, 0))
        save_checker_preview(comp, PREVIEW_DIR / "winter_sanctuary_composite_preview.png", scale=3)

    print(
        f"Generated npc_nest_shelter ({shelter_sheet.width}x{shelter_sheet.height}, {sh_colors} colors, bin={sh_bin}) "
        f"and hearth_bot ({bot_sheet.width}x{bot_sheet.height}, {bot_colors} colors, bin={bot_bin})"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
