#!/usr/bin/env python3
"""Generator deterministik sprite pixel-art 2.5D untuk ekspansi Danau, Mancing & Inventory Growtopia:
  1. characters/devil_unarmed (128x128, 51 frame 8x7, anchor 64,118) — Devil tanpa pedang default
     (dikompilasi langsung dari rig resmi `art/rig/devil96/` tanpa layer `sword_*`) agar saat pemain
     memilih Pancingan atau Ikan di Inventory, pedang tersimpan rapi dan diganti item di tangan!
  2. props/fishing_rack (48x64, 6 frame 3x2, anchor 24,60) — Rak kayu tempat menaruh & mengambil
     pancingan di sisi kiri gubuk Sarang NPC (animasi `with_rod` dan `empty`).
  3. props/lake_dock (64x48, 4 frame 4x1, anchor 48,34) — Dermaga kayu mungil tepi danau sebelah
     Tempat Makan lengkap dengan tiang kayu, tambang, dan lentera tepi air.
  4. items/inventory_items (32x32, 12 ikon 4x3 + held_rod 48x48) — Ikon pixel-art bergaya Growtopia:
     - default_swords (Excalibur + Demon Blade menyilang)
     - fishing_rod (Joran bambu + gulungan kuningan + pelampung merah-putih)
     - 8 spesies ikan pixel-art (Ikan Teri, Ikan Sarden, Ikan Lele, Ikan Mujair, Ikan Mas,
       Ikan Tuna, Hiu, dan Kraken Mythic!).

Aturan visual resmi (`art/palette.json` & `art/ATLAS_CONTRACT.md`):
- Maksimal 32 warna unik per aset dari palet resmi.
- Outline luar 1 px `#120D18` (`k`), pencahayaan 225 deg kiri-atas, alpha biner 0/255, tanpa AA.
"""

from __future__ import annotations

import json
import math
import sys
from pathlib import Path
from typing import Any

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

PALETTE_PATH = ROOT / "art" / "palette.json"
ASSETS_DIR = ROOT / "app" / "src" / "main" / "assets"
PROPS_DIR = ASSETS_DIR / "props"
CHARS_DIR = ASSETS_DIR / "characters"
ITEMS_DIR = ASSETS_DIR / "items"
PREVIEW_DIR = ROOT / "art" / "out"

RIG_DIR = ROOT / "art" / "rig" / "devil96"
PARTS_DIR = RIG_DIR / "parts"
RIG_JSON = RIG_DIR / "rig.json"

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


def fill_ellipse(canvas: Canvas, cx: float, cy: float, rx: float, ry: float, key: str) -> None:
    if rx <= 0 or ry <= 0:
        return
    for dy in range(-int(math.ceil(ry)) - 1, int(math.ceil(ry)) + 2):
        ny = dy / ry
        for dx in range(-int(math.ceil(rx)) - 1, int(math.ceil(rx)) + 2):
            nx = dx / rx
            if nx * nx + ny * ny <= 1.0:
                set_px(canvas, int(round(cx + dx)), int(round(cy + dy)), key)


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


def canvas_to_image(canvas: Canvas, palette: dict[str, Rgba]) -> Image.Image:
    h = len(canvas)
    w = len(canvas[0])
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = img.load()
    for y in range(h):
        for x in range(w):
            key = canvas[y][x]
            if key is not None:
                px[x, y] = palette[key]
    return img


def validate_image(img: Image.Image, name: str, max_colors: int = 32) -> int:
    assert img.mode == "RGBA", f"{name}: must be RGBA"
    px = img.load()
    opaque: set[Rgba] = set()
    has_transparent = False
    for y in range(img.height):
        for x in range(img.width):
            rgba = px[x, y]
            a = rgba[3]
            if a == 0:
                has_transparent = True
            elif a == 255:
                opaque.add(rgba)
            else:
                raise AssertionError(f"{name}: non-binary alpha {a} at ({x},{y})")
    assert has_transparent, f"{name}: must contain real transparent pixels"
    assert len(opaque) <= max_colors, f"{name}: {len(opaque)} colors exceeds {max_colors}"
    return len(opaque)


def pack_sheet(frames: list[Image.Image], columns: int) -> Image.Image:
    fw, fh = frames[0].size
    rows = (len(frames) + columns - 1) // columns
    sheet = Image.new("RGBA", (columns * fw, rows * fh), (0, 0, 0, 0))
    for idx, frame in enumerate(frames):
        col = idx % columns
        row = idx // columns
        sheet.paste(frame, (col * fw, row * fh))
    return sheet


# ============================================================================
# 1. DEVIL UNARMED (128x128, 51 frames — tanpa layer sword_*)
# ============================================================================

def build_devil_unarmed() -> tuple[Image.Image, dict[str, Any]]:
    from devil96_palette import PALETTE_RGBA  # noqa: PLC0415

    rig = json.loads(RIG_JSON.read_text(encoding="utf-8"))
    parts: dict[str, Image.Image] = {}
    for txt_path in sorted(PARTS_DIR.glob("*.txt")):
        raw_lines = txt_path.read_text(encoding="utf-8").splitlines()
        rows = [line for line in raw_lines if line and not line.lstrip().startswith("#")]
        w = len(rows[0])
        h = len(rows)
        im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        px = im.load()
        for y, row in enumerate(rows):
            for x, ch in enumerate(row):
                px[x, y] = PALETTE_RGBA[ch]
        parts[txt_path.stem] = im

    width = int(rig["width"])
    height = int(rig["height"])
    columns = int(rig["columns"])
    frames: list[Image.Image] = []
    for frame_spec in rig["frames"]:
        canvas = Image.new("RGBA", (width, height), (0, 0, 0, 0))
        layers = sorted(frame_spec["layers"], key=lambda item: (item.get("z", 0), item["part"]))
        for layer in layers:
            part_name: str = layer["part"]
            if part_name.startswith("sword_"):
                continue
            part_img = parts[part_name]
            if layer.get("flipX"):
                part_img = part_img.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
            if layer.get("flipY"):
                part_img = part_img.transpose(Image.Transpose.FLIP_TOP_BOTTOM)
            ox = int(layer.get("x", 0))
            oy = int(layer.get("y", 0))
            temp = Image.new("RGBA", (width, height), (0, 0, 0, 0))
            temp.paste(part_img, (ox, oy))
            canvas = Image.alpha_composite(canvas, temp)
        frames.append(canvas)

    sheet = pack_sheet(frames, columns)
    validate_image(sheet, "devil_unarmed", max_colors=48)

    devil_manifest = json.loads((CHARS_DIR / "devil" / "devil.json").read_text(encoding="utf-8"))
    unarmed_manifest = dict(devil_manifest)
    unarmed_manifest["id"] = "devil_unarmed"
    unarmed_manifest["image"] = "body_sheet.png"
    unarmed_manifest.pop("compositeImage", None)

    out_dir = CHARS_DIR / "devil_unarmed"
    out_dir.mkdir(parents=True, exist_ok=True)
    sheet.save(out_dir / "body_sheet.png", format="PNG")
    frames[0].save(out_dir / "icon.png", format="PNG")
    (out_dir / "devil_unarmed.json").write_text(
        json.dumps(unarmed_manifest, indent=2) + "\n",
        encoding="utf-8",
    )
    return frames[0], unarmed_manifest


# ============================================================================
# 2. FISHING RACK PROP (48x64, 6 frames 3x2, anchor 24,60)
# ============================================================================

def render_fishing_rack_frame(with_rod: bool, phase: int, palette: dict[str, Rgba]) -> Image.Image:
    c = create_canvas(48, 64)

    # Alas kayu 3/4 di dasar (y 54..59)
    fill_rect(c, 8, 55, 39, 59, "h")
    fill_rect(c, 9, 54, 38, 57, "d")
    fill_rect(c, 10, 54, 37, 55, "D")
    fill_rect(c, 11, 54, 24, 54, "p")

    # Dua tiang rak kayu tegak + palang atas berlekuk (y 22..55)
    fill_rect(c, 13, 24, 16, 55, "d")
    fill_rect(c, 14, 24, 15, 54, "D")
    set_px(c, 14, 25, "p")
    fill_rect(c, 31, 24, 34, 55, "d")
    fill_rect(c, 32, 24, 33, 54, "D")
    set_px(c, 32, 25, "p")

    # Palang kayu horizontal tengah & atas dengan pita besi
    fill_rect(c, 12, 26, 35, 29, "d")
    fill_rect(c, 13, 26, 34, 27, "D")
    fill_rect(c, 14, 26, 26, 26, "p")
    fill_rect(c, 12, 42, 35, 45, "d")
    fill_rect(c, 13, 42, 34, 43, "D")
    # Pengait besi penahan joran
    fill_rect(c, 22, 25, 25, 29, "u")
    fill_rect(c, 23, 26, 24, 28, "l")
    fill_rect(c, 22, 41, 25, 45, "u")
    fill_rect(c, 23, 42, 24, 44, "l")

    # Ember umpan mungil di sisi kanan alas
    fill_rect(c, 31, 46, 38, 55, "u")
    fill_rect(c, 32, 47, 37, 54, "g")
    fill_rect(c, 32, 47, 37, 48, "l")
    fill_rect(c, 33, 47, 36, 47, "Z")

    # Papan penanda ikan mungil di atas palang kiri
    fill_rect(c, 10, 19, 19, 24, "D")
    fill_rect(c, 11, 20, 18, 23, "p")
    fill_rect(c, 13, 21, 16, 22, "Z")
    set_px(c, 17, 21, "x")

    if with_rod:
        # Joran bambu miring bersandar anggun di tengah rak!
        draw_line(c, 21, 54, 27, 9, "h", thickness=2)
        draw_line(c, 21, 53, 27, 8, "p", thickness=1)
        # Pegangan gabus & gulungan kuningan (reel)
        fill_rect(c, 20, 46, 23, 53, "D")
        fill_rect(c, 20, 47, 21, 52, "p")
        fill_rect(c, 23, 42, 27, 46, "y")
        fill_rect(c, 24, 43, 26, 45, "Y")
        set_px(c, 25, 44, "u")
        # Cincin senar emas sepanjang batang
        for rx, ry in ((23, 35), (25, 25), (26, 16)):
            set_px(c, rx + 1, ry, "y")
        # Senar tipis & pelampung merah-putih menggantung bergoyang ringan
        sway = -1 if phase == 1 else (1 if phase == 3 else 0)
        draw_line(c, 27, 9, 31 + sway, 22, "q", thickness=1)
        # Pelampung merah-putih
        bx = 31 + sway
        by = 23
        fill_rect(c, bx - 1, by, bx + 1, by + 1, "e")
        fill_rect(c, bx - 1, by + 2, bx + 1, by + 3, "w")
        set_px(c, bx, by, "o")
        # Kail perak di bawah pelampung
        set_px(c, bx, by + 4, "l")
        set_px(c, bx, by + 5, "l")
        set_px(c, bx - 1, by + 5, "w")

    apply_outline(c, "k")

    if with_rod:
        if phase in (0, 2):
            draw_sparkle(c, 29, 7, "Y", cross=(phase == 0))
        if phase in (1, 3):
            draw_sparkle(c, 28, 41, "y", cross=False)

    return canvas_to_image(c, palette)


def build_fishing_rack(palette: dict[str, Rgba]) -> Image.Image:
    frames = [
        render_fishing_rack_frame(True, 0, palette),
        render_fishing_rack_frame(True, 1, palette),
        render_fishing_rack_frame(True, 2, palette),
        render_fishing_rack_frame(True, 3, palette),
        render_fishing_rack_frame(False, 0, palette),
        render_fishing_rack_frame(False, 1, palette),
    ]
    sheet = pack_sheet(frames, columns=3)
    validate_image(sheet, "fishing_rack", max_colors=32)

    out_dir = PROPS_DIR / "fishing_rack"
    out_dir.mkdir(parents=True, exist_ok=True)
    sheet.save(out_dir / "sheet.png", format="PNG")
    frames[0].save(out_dir / "icon.png", format="PNG")
    manifest = {
        "schemaVersion": 1,
        "id": "fishing_rack",
        "image": "sheet.png",
        "frameWidth": 48,
        "frameHeight": 64,
        "columns": 3,
        "anchor": {"x": 24, "y": 60},
        "animations": {
            "with_rod": {
                "frames": [0, 1, 2, 3],
                "durationsMs": [280, 280, 280, 280],
                "fps": 3.6,
                "loop": True,
            },
            "empty": {
                "frames": [4, 5],
                "durationsMs": [450, 450],
                "fps": 2.2,
                "loop": True,
            },
        },
        "wearables": [],
    }
    (out_dir / "fishing_rack.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return sheet


# ============================================================================
# 3. LAKE DOCK PROP (64x48, 4 frames 4x1, anchor 48,34)
# ============================================================================

def render_lake_dock_frame(phase: int, palette: dict[str, Rgba]) -> Image.Image:
    c = create_canvas(64, 48)

    # Tiang kayu penyangga masuk ke air di sisi kiri & tepi kanan
    for px_left in (10, 28, 48):
        fill_rect(c, px_left, 28, px_left + 4, 45, "h")
        fill_rect(c, px_left + 1, 28, px_left + 3, 44, "d")
        fill_rect(c, px_left + 1, 28, px_left + 1, 42, "D")

    # Papan dek dermaga 2.5D menjorok ke kiri atas air (x 4..58, y 28..34)
    fill_rect(c, 4, 29, 58, 34, "h")
    fill_rect(c, 5, 29, 57, 32, "d")
    fill_rect(c, 5, 29, 57, 30, "D")
    for seam_x in range(10, 56, 7):
        fill_rect(c, seam_x, 29, seam_x, 33, "h")
        set_px(c, seam_x + 1, 29, "p")

    # Tiang tambat & lentera dermaga di sisi kanan (x 46..54)
    fill_rect(c, 48, 8, 52, 29, "d")
    fill_rect(c, 49, 8, 51, 28, "D")
    set_px(c, 49, 9, "p")
    # Lengan lentera menghadap kiri ke danau
    fill_rect(c, 39, 10, 49, 12, "d")
    fill_rect(c, 40, 10, 48, 10, "p")
    # Lentera hangat berkedip halus
    fill_rect(c, 39, 13, 43, 19, "u")
    core = "Y" if phase % 2 == 0 else "y"
    rim = "o" if phase % 2 == 0 else "y"
    fill_rect(c, 40, 14, 42, 18, rim)
    set_px(c, 41, 16, core)
    # Paku & tambang melingkar di ujung kiri dermaga
    fill_rect(c, 10, 23, 14, 29, "d")
    fill_rect(c, 11, 23, 13, 28, "D")
    fill_rect(c, 10, 25, 14, 26, "i")
    set_px(c, 11, 25, "I")

    apply_outline(c, "k")

    if phase in (0, 2):
        draw_sparkle(c, 37, 15, "Y", cross=False)
    return canvas_to_image(c, palette)


def build_lake_dock(palette: dict[str, Rgba]) -> Image.Image:
    frames = [render_lake_dock_frame(i, palette) for i in range(4)]
    sheet = pack_sheet(frames, columns=4)
    validate_image(sheet, "lake_dock", max_colors=32)

    out_dir = PROPS_DIR / "lake_dock"
    out_dir.mkdir(parents=True, exist_ok=True)
    sheet.save(out_dir / "sheet.png", format="PNG")
    frames[0].save(out_dir / "icon.png", format="PNG")
    manifest = {
        "schemaVersion": 1,
        "id": "lake_dock",
        "image": "sheet.png",
        "frameWidth": 64,
        "frameHeight": 48,
        "columns": 4,
        "anchor": {"x": 48, "y": 34},
        "animations": {
            "idle": {
                "frames": [0, 1, 2, 3],
                "durationsMs": [320, 320, 320, 320],
                "fps": 3.1,
                "loop": True,
            }
        },
        "wearables": [],
    }
    (out_dir / "lake_dock.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return sheet


# ============================================================================
# 4. INVENTORY ITEMS (32x32 icons + 48x48 held fishing rod)
# ============================================================================

def draw_icon_default_swords(palette: dict[str, Rgba]) -> Image.Image:
    c = create_canvas(32, 32)
    # Demon Sword (kiri-bawah ke kanan-atas)
    draw_line(c, 6, 25, 24, 7, "R", thickness=2)
    draw_line(c, 7, 24, 23, 8, "e", thickness=1)
    draw_line(c, 11, 20, 21, 10, "o", thickness=1)
    # Crossguard Demon
    draw_line(c, 7, 19, 13, 25, "u", thickness=2)
    set_px(c, 10, 22, "y")
    # Excalibur (kanan-bawah ke kiri-atas)
    draw_line(c, 25, 25, 7, 7, "z", thickness=2)
    draw_line(c, 24, 24, 8, 8, "x", thickness=1)
    draw_line(c, 21, 21, 9, 9, "q", thickness=1)
    set_px(c, 8, 8, "w")
    # Crossguard Excalibur Emas
    draw_line(c, 18, 25, 24, 19, "y", thickness=2)
    set_px(c, 21, 22, "Y")
    # Hilts
    draw_line(c, 5, 26, 8, 23, "h", thickness=2)
    draw_line(c, 26, 26, 23, 23, "d", thickness=2)
    set_px(c, 5, 26, "e")
    set_px(c, 26, 26, "y")
    apply_outline(c, "k")
    draw_sparkle(c, 15, 5, "Y", cross=False)
    return canvas_to_image(c, palette)


def draw_icon_fishing_rod(palette: dict[str, Rgba]) -> Image.Image:
    c = create_canvas(32, 32)
    # Batang joran melengkung dari kiri-bawah ke kanan-atas
    draw_line(c, 5, 26, 24, 6, "d", thickness=2)
    draw_line(c, 6, 25, 24, 6, "p", thickness=1)
    # Pegangan gabus & gulungan emas
    draw_line(c, 4, 27, 9, 22, "h", thickness=2)
    fill_rect(c, 10, 21, 14, 24, "y")
    fill_rect(c, 11, 22, 13, 23, "Y")
    # Senar jatuh lurus ke pelampung merah-putih
    draw_line(c, 24, 7, 24, 18, "q", thickness=1)
    fill_rect(c, 22, 18, 26, 20, "e")
    fill_rect(c, 22, 21, 26, 22, "w")
    set_px(c, 23, 19, "o")
    # Kail
    set_px(c, 24, 23, "l")
    set_px(c, 24, 24, "l")
    set_px(c, 23, 25, "l")
    set_px(c, 22, 24, "w")
    apply_outline(c, "k")
    return canvas_to_image(c, palette)


def draw_fish_common(
    palette: dict[str, Rgba],
    body_dark: str,
    body_mid: str,
    body_light: str,
    belly: str,
    fin: str,
    eye: str = "k",
    rx: float = 8.0,
    ry: float = 4.6,
    stripes: list[int] | None = None,
    whiskers: bool = False,
    big_tail: bool = False,
    sparkle: str | None = None,
) -> Image.Image:
    c = create_canvas(32, 32)
    cx, cy = 17, 16
    # Ekor kiri
    tail_h = 6 if big_tail else 4
    for dy in range(-tail_h, tail_h + 1):
        span = max(1, abs(dy) // 2 + 2)
        for dx in range(span):
            tx = int(cx - rx - 1 - dx)
            ty = cy + dy
            set_px(c, tx, ty, fin if abs(dy) > 1 else body_dark)
    # Sirip punggung & sirip perut
    fill_ellipse(c, cx - 1, cy - ry - 1.2, rx * 0.42, 2.0, fin)
    fill_ellipse(c, cx - 2, cy + ry + 0.6, rx * 0.28, 1.4, fin)
    # Badan ikan
    fill_ellipse(c, cx, cy, rx, ry, body_dark)
    fill_ellipse(c, cx, cy - 0.5, rx - 0.8, ry - 0.8, body_mid)
    fill_ellipse(c, cx + 1, cy - ry * 0.42, rx * 0.68, ry * 0.42, body_light)
    fill_ellipse(c, cx + 0.5, cy + ry * 0.42, rx * 0.62, ry * 0.34, belly)
    # Garis loreng opsional
    if stripes:
        for sx in stripes:
            for dy in range(-int(ry) + 1, int(ry)):
                if c[cy + dy][sx] is not None:
                    set_px(c, sx, cy + dy, body_dark)
    # Sirip samping kecil
    fill_rect(c, cx - 1, cy + 1, cx + 1, cy + 2, fin)
    # Mata & kilau mata
    ex = int(cx + rx - 3.2)
    ey = cy - 1
    fill_rect(c, ex - 1, ey - 1, ex, ey, "w")
    set_px(c, ex, ey, eye)
    # Kumis lele opsional
    if whiskers:
        draw_line(c, int(cx + rx), cy + 1, int(cx + rx + 4), cy + 3, "h", 1)
        draw_line(c, int(cx + rx), cy + 2, int(cx + rx + 3), cy + 5, "h", 1)
    apply_outline(c, "k")
    if sparkle:
        draw_sparkle(c, 26, 7, sparkle, cross=True)
    return canvas_to_image(c, palette)


def draw_fish_shark(palette: dict[str, Rgba]) -> Image.Image:
    c = create_canvas(32, 32)
    # Ekor sabit hiu besar di kiri
    draw_line(c, 7, 16, 3, 8, "g", 2)
    draw_line(c, 7, 16, 4, 23, "u", 2)
    fill_rect(c, 6, 13, 9, 19, "g")
    # Sirip punggung tajam ikonik hiu
    draw_line(c, 14, 11, 11, 4, "u", 2)
    fill_rect(c, 12, 7, 17, 12, "g")
    set_px(c, 12, 5, "l")
    # Sirip dada bawah
    draw_line(c, 16, 20, 12, 26, "u", 2)
    # Tubuh hiu ramping & agresif
    fill_ellipse(c, 18, 16, 10.5, 5.2, "u")
    fill_ellipse(c, 18, 15, 9.8, 4.3, "g")
    fill_ellipse(c, 19, 13.5, 7.5, 2.2, "l")
    # Perut putih tajam
    fill_ellipse(c, 19, 19, 8.2, 2.2, "w")
    # Moncong & rahang bergigi
    fill_rect(c, 26, 14, 29, 16, "g")
    set_px(c, 28, 14, "l")
    fill_rect(c, 23, 18, 28, 19, "r")
    for tx in (24, 26, 28):
        set_px(c, tx, 18, "w")
    # Garis insang
    for gx in (19, 21):
        fill_rect(c, gx, 15, gx, 17, "n")
    # Mata merah menyala garang
    set_px(c, 25, 14, "e")
    set_px(c, 24, 14, "Y")
    apply_outline(c, "k")
    draw_sparkle(c, 28, 6, "q", cross=False)
    return canvas_to_image(c, palette)


def draw_fish_kraken(palette: dict[str, Rgba]) -> Image.Image:
    """Ikon 32x32 Kraken Abyssal selaras dengan sprite Kraken Boss 288x144 (mantel ungu-crimson, sirip lancip, mata emas celah vertikal, paruh gading, tentakel bersucker)."""
    c = create_canvas(32, 32)
    # 6 tentakel abyssal melengkung lebar ke kiri-kanan-bawah dengan penghisap gading ('I'/'i')
    tentacle_paths = [
        [(9, 19), (5, 22), (3, 27), (6, 29)],
        [(12, 20), (8, 25), (8, 29)],
        [(15, 21), (13, 26), (12, 29)],
        [(17, 21), (19, 26), (20, 29)],
        [(20, 20), (24, 25), (24, 29)],
        [(23, 19), (27, 22), (29, 27), (26, 29)],
    ]
    for path in tentacle_paths:
        for i in range(len(path) - 1):
            x0, y0 = path[i]
            x1, y1 = path[i + 1]
            draw_line(c, x0, y0, x1, y1, "C", thickness=2)
            draw_line(c, x0, y0, x1, y1, "R", thickness=1)
        sx, sy = path[1]
        set_px(c, sx, sy + 1, "I")
        set_px(c, path[-1][0], path[-1][1] - 1, "i")

    # Sirip lateral runcing khas cumi-cumi kolosal menyatu di puncak mantel
    draw_line(c, 12, 7, 5, 10, "a", thickness=2)
    draw_line(c, 12, 7, 6, 9, "R", thickness=1)
    draw_line(c, 20, 7, 27, 10, "a", thickness=2)
    draw_line(c, 20, 7, 26, 9, "R", thickness=1)

    # Kubah mantel kolosal ungu-crimson 2.5D dengan bintik abyssal terang
    fill_ellipse(c, 16, 12, 8.2, 8.4, "C")
    fill_ellipse(c, 16, 11.5, 7.2, 7.6, "a")
    fill_ellipse(c, 15.5, 10.5, 6.2, 6.4, "R")
    fill_ellipse(c, 14.5, 8.5, 4.0, 3.6, "e")
    set_px(c, 13, 7, "H")
    set_px(c, 18, 9, "H")
    set_px(c, 12, 11, "v")

    # Alis ganas & sepasang mata emas-oranye menyala dengan pupil celah vertikal
    fill_rect(c, 10, 13, 14, 14, "C")
    fill_rect(c, 18, 13, 22, 14, "C")
    fill_rect(c, 10, 15, 14, 17, "o")
    fill_rect(c, 11, 15, 13, 17, "y")
    set_px(c, 11, 15, "Y")
    fill_rect(c, 12, 15, 12, 17, "k")
    fill_rect(c, 18, 15, 22, 17, "o")
    fill_rect(c, 19, 15, 21, 17, "y")
    set_px(c, 19, 15, "Y")
    fill_rect(c, 20, 15, 20, 17, "k")

    # Rongga mulut gelap & paruh kait gading di tengah bawah
    fill_ellipse(c, 16, 20, 3.4, 2.0, "r")
    fill_rect(c, 15, 19, 17, 20, "I")
    set_px(c, 16, 21, "w")

    apply_outline(c, "k")
    draw_sparkle(c, 4, 4, "Y", cross=True)
    draw_sparkle(c, 27, 4, "q", cross=False)
    return canvas_to_image(c, palette)


def draw_fish_mosasaurus(palette: dict[str, Rgba]) -> Image.Image:
    """Ikon 32x32 Mosasaurus reptil laut purba hijau-teal bertaring & bersirip dayung."""
    c = create_canvas(32, 32)
    # Ekor vertikal purba di kiri
    draw_line(c, 7, 16, 3, 10, "t", 2)
    draw_line(c, 7, 17, 3, 24, "T", 2)
    # Sirip dayung depan & belakang
    draw_line(c, 19, 19, 15, 27, "t", 2)
    draw_line(c, 19, 19, 16, 26, "c", 1)
    draw_line(c, 12, 19, 9, 25, "t", 2)
    # Tubuh reptil panjang hijau-teal + perut krem gading + duri punggung
    fill_ellipse(c, 15, 16, 10.2, 4.4, "t")
    fill_ellipse(c, 15, 15, 9.4, 3.5, "T")
    fill_ellipse(c, 15, 13.5, 7.6, 1.8, "c")
    fill_ellipse(c, 15, 19, 8.0, 1.8, "I")
    for dx in (10, 13, 16, 19):
        set_px(c, dx, 11, "c")
    # Kepala buaya laut panjang & rahang terbuka bergigi tajam di kanan
    fill_rect(c, 21, 12, 29, 16, "T")
    fill_rect(c, 22, 12, 28, 13, "c")
    fill_rect(c, 22, 16, 29, 19, "r")
    fill_rect(c, 22, 19, 28, 20, "I")
    for tx in (23, 25, 27, 29):
        set_px(c, tx, 16, "w")
        set_px(c, tx, 18, "w")
    # Mata reptil emas menyala
    set_px(c, 24, 14, "y")
    set_px(c, 25, 14, "Y")
    apply_outline(c, "k")
    draw_sparkle(c, 28, 6, "q", cross=True)
    return canvas_to_image(c, palette)


def draw_fish_megalodon(palette: dict[str, Rgba]) -> Image.Image:
    """Ikon 32x32 Megalodon hiu purba kolosal abu-gelap + bekas luka + rahang raksasa menganga."""
    c = create_canvas(32, 32)
    # Ekor sabit kolosal di kiri
    draw_line(c, 7, 16, 2, 6, "n", 2)
    draw_line(c, 7, 17, 4, 26, "u", 2)
    # Sirip punggung raksasa bertakik bekas luka
    draw_line(c, 14, 10, 11, 3, "n", 2)
    fill_rect(c, 11, 5, 17, 11, "u")
    set_px(c, 12, 4, "l")
    set_px(c, 11, 7, "k")
    # Sirip dada panjang
    draw_line(c, 17, 20, 11, 28, "n", 2)
    draw_line(c, 17, 20, 12, 27, "g", 1)
    # Badan gempal masif Megalodon
    fill_ellipse(c, 17, 16, 11.2, 6.4, "n")
    fill_ellipse(c, 17, 15, 10.4, 5.4, "u")
    fill_ellipse(c, 17, 13, 8.2, 2.8, "g")
    fill_ellipse(c, 17, 20, 9.0, 2.6, "w")
    # 3 bekas luka cakaran & 4 insang
    for sx in (15, 17):
        draw_line(c, sx, 13, sx + 2, 16, "e", 1)
    for gx in (19, 21):
        fill_rect(c, gx, 15, gx, 18, "n")
    # Rahang menganga kolosal bergigi segitiga ganda
    fill_rect(c, 22, 16, 29, 21, "R")
    fill_rect(c, 23, 17, 28, 20, "e")
    for tx in (23, 25, 27, 29):
        set_px(c, tx, 16, "w")
        set_px(c, tx, 21, "w")
    # Mata merah-emas ganas
    set_px(c, 25, 13, "e")
    set_px(c, 26, 13, "Y")
    apply_outline(c, "k")
    draw_sparkle(c, 28, 5, "Y", cross=True)
    return canvas_to_image(c, palette)


def draw_fish_moby_dick(palette: dict[str, Rgba]) -> Image.Image:
    """Ikon 32x32 Moby Dick paus sperma putih raksasa berkepala kotak + harpoon + semburan air."""
    c = create_canvas(32, 32)
    # Semburan air mancur di kanan-atas kepala
    draw_line(c, 24, 10, 21, 5, "x", 1)
    draw_line(c, 25, 10, 28, 5, "q", 1)
    set_px(c, 21, 5, "w")
    set_px(c, 28, 5, "w")
    # 2 harpoon emas-kayu tertancap di punggung
    draw_line(c, 15, 12, 13, 6, "d", 1)
    set_px(c, 13, 6, "y")
    draw_line(c, 19, 11, 18, 5, "d", 1)
    set_px(c, 18, 5, "y")
    # Ekor flukes paus lebar di kiri
    draw_line(c, 8, 18, 3, 11, "g", 2)
    draw_line(c, 8, 19, 4, 26, "g", 2)
    set_px(c, 4, 12, "l")
    # Tubuh paus putih + kepala kotak spermaceti kolosal
    fill_ellipse(c, 16, 18, 9.5, 5.8, "l")
    fill_rect(c, 16, 12, 28, 22, "l")
    fill_rect(c, 15, 12, 28, 20, "w")
    fill_ellipse(c, 16, 16.5, 8.6, 4.4, "w")
    # Sirip dada & rahang bawah sempit
    draw_line(c, 18, 22, 14, 27, "l", 2)
    fill_rect(c, 21, 21, 28, 22, "n")
    for tx in (22, 24, 26):
        set_px(c, tx, 21, "w")
    # Bekas luka & mata biru-hitam penuh tekad
    draw_line(c, 20, 14, 23, 16, "g", 1)
    set_px(c, 22, 18, "n")
    set_px(c, 21, 18, "x")
    apply_outline(c, "k")
    draw_sparkle(c, 5, 5, "Y", cross=True)
    return canvas_to_image(c, palette)


def draw_held_fishing_rod(palette: dict[str, Rgba]) -> Image.Image:
    """Sprite joran di tangan Devil (48x48, pegangan di (8, 38), ujung joran di (43, 6))."""
    c = create_canvas(48, 48)
    # Pegangan gabus & gulungan emas di pangkal (x 7..16, y 32..40)
    draw_line(c, 7, 39, 14, 33, "h", thickness=3)
    draw_line(c, 8, 38, 13, 33, "D", thickness=1)
    fill_rect(c, 13, 33, 18, 37, "y")
    fill_rect(c, 14, 34, 17, 36, "Y")
    set_px(c, 15, 35, "u")
    # Batang joran ramping melengkung halus ke kanan atas
    pts = [(13, 33), (20, 26), (27, 19), (34, 13), (40, 8), (44, 6)]
    for i in range(len(pts) - 1):
        x0, y0 = pts[i]
        x1, y1 = pts[i + 1]
        thick = 2 if i < 3 else 1
        draw_line(c, x0, y0, x1, y1, "d", thickness=thick)
        draw_line(c, x0, y0, x1, y1, "p", thickness=1)
    # Cincin senar emas
    for rx, ry in ((22, 24), (31, 16), (39, 9)):
        set_px(c, rx, ry + 1, "y")
    set_px(c, 44, 6, "Y")
    apply_outline(c, "k")
    return canvas_to_image(c, palette)


def build_inventory_items(palette: dict[str, Rgba]) -> tuple[Image.Image, Image.Image]:
    item_specs: list[tuple[str, Image.Image]] = [
        ("default_swords", draw_icon_default_swords(palette)),
        ("fishing_rod", draw_icon_fishing_rod(palette)),
        # 8 spesies ikan pixel-art
        (
            "fish_minnow",
            draw_fish_common(
                palette,
                body_dark="O",
                body_mid="l",
                body_light="w",
                belly="q",
                fin="x",
                rx=6.5,
                ry=3.2,
            ),
        ),
        (
            "fish_sardine",
            draw_fish_common(
                palette,
                body_dark="t",
                body_mid="T",
                body_light="c",
                belly="q",
                fin="l",
                rx=8.2,
                ry=3.8,
                stripes=[13, 16, 19],
            ),
        ),
        (
            "fish_catfish",
            draw_fish_common(
                palette,
                body_dark="h",
                body_mid="d",
                body_light="D",
                belly="p",
                fin="u",
                rx=8.4,
                ry=4.4,
                whiskers=True,
            ),
        ),
        (
            "fish_carp",
            draw_fish_common(
                palette,
                body_dark="s",
                body_mid="S",
                body_light="o",
                belly="I",
                fin="y",
                rx=8.6,
                ry=5.2,
                stripes=[14, 18],
                big_tail=True,
            ),
        ),
        (
            "fish_goldfish",
            draw_fish_common(
                palette,
                body_dark="o",
                body_mid="y",
                body_light="Y",
                belly="w",
                fin="o",
                rx=7.8,
                ry=5.2,
                big_tail=True,
                sparkle="Y",
            ),
        ),
        (
            "fish_tuna",
            draw_fish_common(
                palette,
                body_dark="z",
                body_mid="Z",
                body_light="x",
                belly="w",
                fin="y",
                rx=9.5,
                ry=5.4,
                stripes=[13, 16, 19],
                big_tail=True,
                sparkle="q",
            ),
        ),
        ("fish_shark", draw_fish_shark(palette)),
        ("fish_kraken", draw_fish_kraken(palette)),
        ("fish_mosasaurus", draw_fish_mosasaurus(palette)),
        ("fish_megalodon", draw_fish_megalodon(palette)),
        ("fish_moby_dick", draw_fish_moby_dick(palette)),
    ]

    frames = [im for _, im in item_specs]
    sheet = pack_sheet(frames, columns=4)
    validate_image(sheet, "inventory_items_sheet", max_colors=36)

    held_rod = draw_held_fishing_rod(palette)
    validate_image(held_rod, "held_fishing_rod", max_colors=32)

    ITEMS_DIR.mkdir(parents=True, exist_ok=True)
    sheet.save(ITEMS_DIR / "items_sheet.png", format="PNG")
    held_rod.save(ITEMS_DIR / "held_fishing_rod.png", format="PNG")

    icons_map = {item_id: idx for idx, (item_id, _) in enumerate(item_specs)}
    manifest = {
        "schemaVersion": 1,
        "id": "inventory_items",
        "image": "items_sheet.png",
        "heldRodImage": "held_fishing_rod.png",
        "iconSize": 32,
        "columns": 4,
        "icons": icons_map,
    }
    (ITEMS_DIR / "inventory_items.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return sheet, held_rod


def build_preview_board(
    devil_unarmed_icon: Image.Image,
    rack_sheet: Image.Image,
    dock_sheet: Image.Image,
    items_sheet: Image.Image,
    held_rod: Image.Image,
) -> Path:
    PREVIEW_DIR.mkdir(parents=True, exist_ok=True)
    board = Image.new("RGBA", (620, 500), (26, 20, 38, 255))
    draw = ImageDraw.Draw(board)

    # Checker helper
    def paste_scaled(im: Image.Image, x: int, y: int, scale: int, label: str) -> None:
        sw, sh = im.width * scale, im.height * scale
        bg = Image.new("RGBA", (sw, sh), (40, 33, 56, 255))
        bpx = bg.load()
        for py in range(sh):
            for px_i in range(sw):
                if ((px_i // 8) + (py // 8)) % 2 == 0:
                    bpx[px_i, py] = (52, 44, 72, 255)
        scaled = im.resize((sw, sh), Image.Resampling.NEAREST)
        bg.alpha_composite(scaled)
        board.alpha_composite(bg, (x, y + 14))
        draw.text((x, y), label, fill=(247, 248, 252, 255))

    paste_scaled(items_sheet, 12, 8, 2, "INVENTORY ITEMS (32x32 @2x)")
    paste_scaled(held_rod, 286, 8, 2, "HELD ROD (48x48 @2x)")
    paste_scaled(devil_unarmed_icon, 404, 8, 1, "DEVIL UNARMED (128x128 @1x)")
    paste_scaled(rack_sheet, 12, 290, 1, "FISHING RACK (48x64 x6)")
    paste_scaled(dock_sheet, 180, 290, 1, "LAKE DOCK (64x48 x4)")

    out_path = PREVIEW_DIR / "fishing_inventory_preview.png"
    board.save(out_path, format="PNG")
    return out_path


def main() -> None:
    palette = load_palette()
    devil_unarmed_icon, _ = build_devil_unarmed()
    rack_sheet = build_fishing_rack(palette)
    dock_sheet = build_lake_dock(palette)
    items_sheet, held_rod = build_inventory_items(palette)
    preview = build_preview_board(devil_unarmed_icon, rack_sheet, dock_sheet, items_sheet, held_rod)
    print(f"Generated all fishing & inventory pixel assets successfully. Preview: {preview}")


if __name__ == "__main__":
    main()
