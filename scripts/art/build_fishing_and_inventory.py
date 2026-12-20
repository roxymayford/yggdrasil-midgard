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

    def draw_devil_fishing_arm(
        img: Image.Image,
        sx: float,
        sy: float,
        hx: float,
        hy: float,
        is_front: bool,
    ) -> None:
        """Draws a crisp pixel-art tailored Devil suit arm + white cuff + clenched fist
        reaching from shoulder (sx, sy) directly to rod grip point (hx, hy)."""
        # Build on a tiny indexed buffer so exterior outline stays crisp 1px #120D18
        buf: dict[tuple[int, int], str] = {}

        def plot_disc(cx: float, cy: float, radius: float, key: str) -> None:
            r_int = int(math.ceil(radius)) + 1
            icx, icy = int(round(cx)), int(round(cy))
            for dy_p in range(-r_int, r_int + 1):
                for dx_p in range(-r_int, r_int + 1):
                    if dx_p * dx_p + dy_p * dy_p <= radius * radius + 0.15:
                        buf[(icx + dx_p, icy + dy_p)] = key

        dx_a = hx - sx
        dy_a = hy - sy
        dist = max(1.0, math.hypot(dx_a, dy_a))
        # Subtle natural elbow bend slightly downward/outward
        mx = (sx + hx) * 0.5 + (0.0 if is_front else -1.5)
        my = (sy + hy) * 0.5 + 2.8

        steps = max(12, int(dist * 2.2))
        sleeve_dark = "n" if not is_front else "u"
        sleeve_hi = "u" if not is_front else "g"
        for i in range(steps + 1):
            t = i / steps
            # Quadratic bezier from shoulder -> elbow -> wrist
            inv = 1.0 - t
            px_f = inv * inv * sx + 2.0 * inv * t * mx + t * t * hx
            py_f = inv * inv * sy + 2.0 * inv * t * my + t * t * hy
            if t < 0.72:
                plot_disc(px_f, py_f, 2.25, sleeve_dark)
                plot_disc(px_f - 0.6, py_f - 0.7, 1.25, sleeve_hi)
            elif t < 0.84:
                # Crisp white shirt cuff just before fist
                plot_disc(px_f, py_f, 1.8, "c")
                plot_disc(px_f - 0.4, py_f - 0.5, 1.0, "w")
            else:
                # Clenched tan fist wrapping directly onto rod handle!
                plot_disc(px_f, py_f, 2.35, "3")
                plot_disc(px_f - 0.5, py_f - 0.6, 1.55, "4")
                buf[(int(round(px_f - 0.7)), int(round(py_f - 0.8)))] = "5"
                buf[(int(round(px_f + 1.1)), int(round(py_f + 1.1)))] = "2"

        # Add clean 1px dark outline around arm+fist
        outline_pts: list[tuple[int, int]] = []
        for (bx, by) in list(buf.keys()):
            for nx, ny in ((bx - 1, by), (bx + 1, by), (bx, by - 1), (bx, by + 1)):
                if (nx, ny) not in buf:
                    outline_pts.append((nx, ny))
        for pt in outline_pts:
            buf[pt] = "k"

        temp = Image.new("RGBA", (width, height), (0, 0, 0, 0))
        tpx = temp.load()
        for (bx, by), key in buf.items():
            if 0 <= bx < width and 0 <= by < height:
                tpx[bx, by] = PALETTE_RGBA[key]
        img.alpha_composite(temp)

    def compose_fishing_frame(
        dx: int,
        dy: int,
        wing_pose: str,
        tail_part: str,
        leg_pose: str,
        grip_x: int,
        grip_y: int,
        two_handed: bool,
        head_part: str,
        hair_part: str,
        extra_fx: list[tuple[str, int, int, int]] | None = None,
    ) -> Image.Image:
        # Base layers BEFORE front arm (back arm goes between torso & head or over torso reaching to rod butt)
        back_layers: list[tuple[str, int, int, int]] = [
            (f"wing_demon_davinci_{wing_pose}", 61 + dx, 43 + dy, -30),
            (f"wing_angel_davinci_{wing_pose}", 6 + dx, 43 + dy, -20),
            (tail_part, 38 + dx, 99 + dy, -15),
            (f"leg_back_{leg_pose}", 51 + (dx // 2), 102 + min(0, dy), -1),
            (f"leg_front_{leg_pose}", 51 + (dx // 2), 102 + min(0, dy), 1),
            ("torso_idle0", 56 + dx, 85 + dy, 5),
            (head_part, 50 + dx, 67 + dy, 10),
            (hair_part, 47 + dx, 52 + dy, 15),
            ("horns_idle0", 43 + dx, 42 + dy, 18),
            ("crown_idle0", 57 + dx, 51 + dy, 20),
        ]
        if extra_fx:
            back_layers.extend(extra_fx)
        canvas = Image.new("RGBA", (width, height), (0, 0, 0, 0))
        for part_name, ox, oy, _ in sorted(back_layers, key=lambda item: (item[3], item[0])):
            if part_name not in parts:
                continue
            temp = Image.new("RGBA", (width, height), (0, 0, 0, 0))
            temp.paste(parts[part_name], (ox, oy))
            canvas = Image.alpha_composite(canvas, temp)

        # Back arm (left shoulder at 58+dx, 88+dy): reaches across chest to grip rod butt!
        if two_handed:
            draw_devil_fishing_arm(
                canvas,
                sx=58 + dx,
                sy=88 + dy,
                hx=grip_x - 3,
                hy=grip_y + 2,
                is_front=False,
            )
        else:
            # Victory catch frame: back arm pumps up cheerfully!
            draw_devil_fishing_arm(
                canvas,
                sx=58 + dx,
                sy=88 + dy,
                hx=50 + dx,
                hy=78 + dy,
                is_front=False,
            )

        # Front arm (right shoulder at 72+dx, 88+dy): reaches directly onto main rod handle grip!
        draw_devil_fishing_arm(
            canvas,
            sx=72 + dx,
            sy=88 + dy,
            hx=grip_x,
            hy=grip_y,
            is_front=True,
        )
        return canvas

    # --- Append 20 Dynamic Living Fishing Animation Frames (frames 51..70) ---
    # Every frame stores exact (grip_x, grip_y) & rod_angle_deg matching CharacterRenderer.kt 1:1!
    # Format: (dx, dy, wing, tail, leg, grip_x, grip_y, two_handed, head, hair, fx, rod_angle_deg)
    fishing_specs = [
        # 1) fish_cast [51..54]: windup back behind horns -> peak -> explosive forward whip -> settle!
        (-1, 1, "default", "tail_idle0", "crouch", 70, 86, True, "head_idle0", "hair_idle0", [], -38),
        (-2, 1, "open_wide", "tail_up", "crouch", 66, 81, True, "head_angry", "hair_wind", [("fx_angel_sparkle_0", 13, 46, 36)], -68),
        (2, 0, "flap_mid", "tail_down", "slash", 81, 89, True, "head_idle0", "hair_wind", [("dust_land_0", 42, 108, 34)], 24),
        (1, 0, "flap_low", "tail_idle0", "slash", 79, 93, True, "head_idle0", "hair_idle0", [("dust_land_1", 40, 108, 34)], 8),
        # 2) fish_wait [55..58]: relaxed two-handed lakeside stance, gentle breathe & blink!
        (0, 0, "default", "tail_idle0", "idle0", 78, 94, True, "head_idle0", "hair_idle0", [("fx_angel_sparkle_0", 15, 47, 36)], 0),
        (0, 1, "flap_low", "tail_down", "idle0", 78, 95, True, "head_idle0", "hair_idle0", [("fx_angel_sparkle_1", 15, 48, 36)], 2),
        (0, 1, "default", "tail_idle0", "idle0", 78, 95, True, "head_blink", "hair_idle0", [("fx_angel_sparkle_2", 15, 48, 36)], 2),
        (0, 0, "default", "tail_up", "idle0", 78, 94, True, "head_idle0", "hair_idle0", [("fx_angel_sparkle_0", 15, 47, 36)], -1),
        # 3) fish_bite [59..62]: sudden electric strike yank!
        (-1, -1, "open_wide", "tail_up", "crouch", 76, 89, True, "head_shocked", "hair_wind", [("fx_shock_0", 45, 32, 40)], -18),
        (-2, 0, "flap_mid", "tail_up", "crouch", 74, 87, True, "head_shocked", "hair_wind", [("fx_shock_1", 45, 31, 40)], -26),
        (-1, -1, "open_wide", "tail_up", "crouch", 76, 89, True, "head_shocked", "hair_wind", [("fx_shock_0", 45, 32, 40)], -16),
        (0, 0, "flap_low", "tail_up", "crouch", 77, 91, True, "head_shocked", "hair_wind", [("fx_shock_1", 45, 32, 40)], -10),
        # 4) fish_fight [63..66]: full-body two-handed tug-of-war leaning hard back + bracing dust!
        (-2, 1, "open_wide", "tail_up", "slash", 74, 93, True, "head_angry", "hair_wind", [("dust_land_0", 44, 108, 34), ("fx_anger_0", 50, 32, 40)], -18),
        (-4, 2, "flap_mid", "tail_up", "crouch", 70, 91, True, "head_angry", "hair_wind", [("dust_land_1", 42, 108, 34), ("fx_anger_1", 48, 32, 40)], -34),
        (-1, 0, "open_wide", "tail_down", "slash", 77, 95, True, "head_angry", "hair_wind", [("dust_land_0", 46, 108, 34)], 6),
        (-3, 1, "flap_mid", "tail_up", "crouch", 71, 91, True, "head_angry", "hair_wind", [("dust_land_1", 43, 108, 34), ("fx_anger_0", 49, 32, 40)], -30),
        # 5) fish_catch [67..70]: triumphant victory hop raising rod high!
        (0, 0, "default", "tail_up", "crouch", 78, 91, False, "head_happy", "hair_idle0", [("fx_happy_heart_0", 47, 34, 40)], -12),
        (0, -4, "open_wide", "tail_up", "jump", 79, 82, False, "head_happy", "hair_wind", [("fx_angel_sparkle_jump_0", 4, 38, 36), ("fx_happy_heart_1", 47, 30, 40)], -28),
        (0, -2, "flap_mid", "tail_up", "jump", 79, 84, False, "head_happy", "hair_wind", [("fx_angel_sparkle_jump_1", 4, 40, 36), ("fx_happy_heart_0", 47, 32, 40)], -24),
        (0, 0, "flap_low", "tail_idle0", "idle0", 78, 92, False, "head_happy", "hair_idle0", [("fx_angel_sparkle_0", 15, 47, 36)], -8),
    ]
    fishing_frames: list[tuple[Image.Image, int, int, int]] = []
    for spec in fishing_specs:
        *body_args, rod_ang = spec
        grip_x, grip_y = spec[5], spec[6]
        f_im = compose_fishing_frame(*body_args)
        frames.append(f_im)
        fishing_frames.append((f_im, grip_x, grip_y, rod_ang))

    sheet = pack_sheet(frames, columns)
    validate_image(sheet, "devil_unarmed", max_colors=48)

    devil_manifest = json.loads((CHARS_DIR / "devil" / "devil.json").read_text(encoding="utf-8"))
    unarmed_manifest = dict(devil_manifest)
    unarmed_manifest["id"] = "devil_unarmed"
    unarmed_manifest["image"] = "body_sheet.png"
    unarmed_manifest.pop("compositeImage", None)
    unarmed_anims = dict(unarmed_manifest["animations"])
    unarmed_anims["fish_cast"] = {
        "frames": [51, 52, 53, 54],
        "durationsMs": [90, 95, 90, 110],
        "fps": 10.4,
        "loop": False,
    }
    unarmed_anims["fish_wait"] = {
        "frames": [55, 56, 57, 58],
        "durationsMs": [260, 260, 220, 260],
        "fps": 4.0,
        "loop": True,
    }
    unarmed_anims["fish_bite"] = {
        "frames": [59, 60, 61, 62],
        "durationsMs": [110, 110, 110, 110],
        "fps": 9.1,
        "loop": True,
    }
    unarmed_anims["fish_fight"] = {
        "frames": [63, 64, 65, 66],
        "durationsMs": [105, 105, 105, 105],
        "fps": 9.5,
        "loop": True,
    }
    unarmed_anims["fish_catch"] = {
        "frames": [67, 68, 69, 70],
        "durationsMs": [140, 150, 150, 140],
        "fps": 6.9,
        "loop": True,
    }
    unarmed_manifest["animations"] = unarmed_anims

    out_dir = CHARS_DIR / "devil_unarmed"
    out_dir.mkdir(parents=True, exist_ok=True)
    sheet.save(out_dir / "body_sheet.png", format="PNG")
    frames[0].save(out_dir / "icon.png", format="PNG")
    (out_dir / "devil_unarmed.json").write_text(
        json.dumps(unarmed_manifest, indent=2) + "\n",
        encoding="utf-8",
    )
    return frames[0], unarmed_manifest, fishing_frames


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


# ============================================================================
# 4B. 7 SPECIAL FISHING RODS (32x32 ICONS + 48x48 HELD SPRITES) + GOLD COIN
# ============================================================================

ROD_STYLES: list[dict[str, Any]] = [
    {
        "id": "rod_steel",
        "label": "Steel Rod (+100%)",
        "grip_dark": "n",
        "grip_mid": "u",
        "shaft_dark": "g",
        "shaft_light": "l",
        "shaft_tip": "w",
        "reel_outer": "g",
        "reel_inner": "l",
        "reel_core": "x",
        "ring": "l",
        "bobber_top": "Z",
        "bobber_bot": "w",
        "ornament": "steel",
    },
    {
        "id": "rod_diamond",
        "label": "Diamond Rod (+120%)",
        "grip_dark": "z",
        "grip_mid": "Z",
        "shaft_dark": "Z",
        "shaft_light": "X",
        "shaft_tip": "q",
        "reel_outer": "z",
        "reel_inner": "X",
        "reel_core": "w",
        "ring": "q",
        "bobber_top": "X",
        "bobber_bot": "w",
        "ornament": "diamond",
    },
    {
        "id": "rod_zombie",
        "label": "Zombie Rod (+135%)",
        "grip_dark": "b",
        "grip_mid": "h",
        "shaft_dark": "f",
        "shaft_light": "F",
        "shaft_tip": "G",
        "reel_outer": "f",
        "reel_inner": "G",
        "reel_core": "j",
        "ring": "i",
        "bobber_top": "G",
        "bobber_bot": "i",
        "ornament": "zombie",
    },
    {
        "id": "rod_golden",
        "label": "Golden Rod (+150%)",
        "grip_dark": "r",
        "grip_mid": "R",
        "shaft_dark": "o",
        "shaft_light": "y",
        "shaft_tip": "Y",
        "reel_outer": "o",
        "reel_inner": "y",
        "reel_core": "e",
        "ring": "Y",
        "bobber_top": "y",
        "bobber_bot": "e",
        "ornament": "golden",
    },
    {
        "id": "rod_heavenly",
        "label": "Heavenly Rod (+170%)",
        "grip_dark": "z",
        "grip_mid": "x",
        "shaft_dark": "l",
        "shaft_light": "w",
        "shaft_tip": "Y",
        "reel_outer": "y",
        "reel_inner": "Y",
        "reel_core": "q",
        "ring": "Y",
        "bobber_top": "q",
        "bobber_bot": "Y",
        "ornament": "heavenly",
    },
    {
        "id": "rod_hell",
        "label": "Hell Rod (+185%)",
        "grip_dark": "n",
        "grip_mid": "r",
        "shaft_dark": "r",
        "shaft_light": "e",
        "shaft_tip": "o",
        "reel_outer": "n",
        "reel_inner": "e",
        "reel_core": "Y",
        "ring": "o",
        "bobber_top": "e",
        "bobber_bot": "y",
        "ornament": "hell",
    },
    {
        "id": "rod_yggdrasil",
        "label": "Yggdrasil Rod (+200%)",
        "grip_dark": "h",
        "grip_mid": "d",
        "shaft_dark": "f",
        "shaft_light": "G",
        "shaft_tip": "Y",
        "reel_outer": "y",
        "reel_inner": "G",
        "reel_core": "q",
        "ring": "Y",
        "bobber_top": "G",
        "bobber_bot": "Y",
        "ornament": "yggdrasil",
    },
]


def draw_icon_special_rod(palette: dict[str, Rgba], style: dict[str, Any]) -> Image.Image:
    """Draws a distinctive 32x32 Growtopia-style pixel icon for each of the 7 shop fishing rods."""
    c = create_canvas(32, 32)
    orn = style["ornament"]

    # Diagonal rod shaft from bottom-left (5, 26) to top-right (25, 5)
    draw_line(c, 5, 26, 25, 5, style["shaft_dark"], thickness=2)
    draw_line(c, 6, 25, 25, 5, style["shaft_light"], thickness=1)
    # Grip wrap at handle (5..10, 21..26)
    draw_line(c, 4, 27, 10, 21, style["grip_dark"], thickness=3)
    draw_line(c, 5, 26, 10, 21, style["grip_mid"], thickness=1)
    # Reel housing beside handle
    fill_rect(c, 10, 19, 14, 23, style["reel_outer"])
    fill_rect(c, 11, 20, 13, 22, style["reel_inner"])
    set_px(c, 12, 21, style["reel_core"])

    # Line + themed bobber dangling from rod tip (25, 5)
    draw_line(c, 25, 6, 25, 16, "l", thickness=1)
    fill_rect(c, 23, 16, 27, 18, style["bobber_top"])
    fill_rect(c, 23, 19, 27, 20, style["bobber_bot"])
    set_px(c, 25, 21, "l")

    # Signature visual ornament per rod so every single one has an unmistakable 1x silhouette!
    if orn == "steel":
        # Reinforced metallic eyelet rings & silver shine
        for rx, ry in ((14, 16), (19, 11)):
            set_px(c, rx, ry, "w")
            set_px(c, rx + 1, ry + 1, "g")
    elif orn == "diamond":
        # Faceted diamond crystal tip & twin sparkles
        fill_rect(c, 23, 4, 27, 7, "X")
        set_px(c, 25, 3, "q")
        set_px(c, 25, 5, "w")
    elif orn == "zombie":
        # Gnarled bone nubs + toxic green skull glow
        set_px(c, 15, 13, "i")
        set_px(c, 16, 13, "I")
        set_px(c, 20, 8, "i")
        set_px(c, 12, 24, "G")
        set_px(c, 25, 4, "j")
    elif orn == "golden":
        # Crown guard at reel & gleaming gold tip
        fill_rect(c, 9, 17, 14, 18, "Y")
        set_px(c, 10, 16, "Y")
        set_px(c, 13, 16, "Y")
        set_px(c, 25, 4, "w")
    elif orn == "heavenly":
        # Mini angel feather wing at the reel + golden halo tip!
        fill_rect(c, 6, 16, 10, 18, "w")
        fill_rect(c, 5, 15, 8, 16, "q")
        set_px(c, 7, 19, "l")
        fill_rect(c, 23, 4, 27, 4, "Y")
        set_px(c, 25, 3, "w")
    elif orn == "hell":
        # Curved crimson demon horns at the reel + flame tip!
        set_px(c, 9, 18, "e")
        set_px(c, 8, 17, "R")
        set_px(c, 14, 18, "e")
        set_px(c, 15, 17, "R")
        fill_rect(c, 24, 3, 26, 5, "o")
        set_px(c, 25, 2, "Y")
    elif orn == "yggdrasil":
        # Living World-Tree golden wood + emerald leaves & cyan rune orb at tip!
        draw_line(c, 11, 20, 22, 9, "D", thickness=1)
        set_px(c, 13, 15, "G")
        set_px(c, 14, 14, "j")
        set_px(c, 18, 10, "G")
        set_px(c, 19, 9, "j")
        fill_rect(c, 23, 4, 27, 7, "G")
        fill_rect(c, 24, 5, 26, 6, "q")
        set_px(c, 25, 5, "w")

    apply_outline(c, "k")
    if orn in ("diamond", "golden", "heavenly", "yggdrasil"):
        draw_sparkle(c, 8, 8, "w" if orn == "diamond" else "Y", cross=True)
    elif orn == "hell":
        draw_sparkle(c, 9, 8, "o", cross=False)
        draw_sparkle(c, 27, 8, "Y", cross=False)
    elif orn == "zombie":
        draw_sparkle(c, 9, 10, "G", cross=False)
    return canvas_to_image(c, palette)


def draw_held_special_rod(palette: dict[str, Rgba], style: dict[str, Any]) -> Image.Image:
    """48x48 held fishing rod matching each shop rod tier (handle at (8, 38), tip at (44, 6))."""
    c = create_canvas(48, 48)
    orn = style["ornament"]

    # Handle grip
    draw_line(c, 7, 39, 14, 33, style["grip_dark"], thickness=3)
    draw_line(c, 8, 38, 13, 33, style["grip_mid"], thickness=1)

    # Reel housing
    fill_rect(c, 13, 33, 18, 37, style["reel_outer"])
    fill_rect(c, 14, 34, 17, 36, style["reel_inner"])
    set_px(c, 15, 35, style["reel_core"])

    # Tapered rod shaft curving gracefully up-right
    pts = [(13, 33), (20, 26), (27, 19), (34, 13), (40, 8), (44, 6)]
    for i in range(len(pts) - 1):
        x0, y0 = pts[i]
        x1, y1 = pts[i + 1]
        thick = 2 if i < 3 else 1
        draw_line(c, x0, y0, x1, y1, style["shaft_dark"], thickness=thick)
        draw_line(c, x0, y0, x1, y1, style["shaft_light"], thickness=1)

    # Guide rings
    for rx, ry in ((22, 24), (31, 16), (39, 9)):
        set_px(c, rx, ry + 1, style["ring"])

    # Tier ornaments visible while Devil holds & swings the rod!
    if orn == "diamond":
        fill_rect(c, 42, 4, 45, 7, "X")
        set_px(c, 44, 5, "w")
    elif orn == "zombie":
        set_px(c, 24, 21, "i")
        set_px(c, 33, 13, "G")
        fill_rect(c, 42, 5, 45, 7, "G")
        set_px(c, 44, 5, "j")
    elif orn == "golden":
        fill_rect(c, 12, 31, 17, 32, "Y")
        set_px(c, 44, 5, "w")
    elif orn == "heavenly":
        fill_rect(c, 9, 29, 14, 31, "w")
        fill_rect(c, 8, 28, 12, 29, "q")
        fill_rect(c, 42, 4, 45, 6, "Y")
        set_px(c, 44, 5, "w")
    elif orn == "hell":
        draw_line(c, 12, 32, 9, 28, "e", 1)
        draw_line(c, 18, 33, 21, 30, "e", 1)
        fill_rect(c, 42, 4, 45, 7, "o")
        set_px(c, 44, 4, "Y")
    elif orn == "yggdrasil":
        # Living golden vine + emerald leaves along shaft + radiant World-Tree crystal tip!
        for lx, ly in ((18, 27), (26, 19), (34, 12)):
            set_px(c, lx - 1, ly - 1, "G")
            set_px(c, lx, ly - 2, "j")
        fill_rect(c, 12, 31, 16, 32, "y")
        fill_rect(c, 42, 4, 45, 7, "G")
        set_px(c, 43, 5, "q")
        set_px(c, 44, 5, "w")
    else:
        set_px(c, 44, 6, style["shaft_tip"])

    apply_outline(c, "k")
    return canvas_to_image(c, palette)


def draw_icon_bait_normal(palette: dict[str, Rgba]) -> Image.Image:
    """32x32 Normal Bait (classic curved terracotta earthworm on small hook)."""
    c = create_canvas(32, 32)
    pts = [(7, 22), (10, 17), (14, 15), (18, 17), (21, 13), (24, 10)]
    for i in range(len(pts) - 1):
        draw_line(c, pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1], "s", thickness=3)
        draw_line(c, pts[i][0], pts[i][1] - 1, pts[i + 1][0], pts[i + 1][1] - 1, "S", thickness=2)
    for hx, hy in ((10, 16), (14, 14), (21, 12)):
        set_px(c, hx, hy, "H")
    apply_outline(c, "k")
    return canvas_to_image(c, palette)


def draw_icon_bait_worm(palette: dict[str, Rgba]) -> Image.Image:
    """32x32 Golden Worm Bait (+100% rate): gleaming golden-amber coiled worm."""
    c = create_canvas(32, 32)
    pts = [(6, 22), (10, 16), (15, 13), (19, 17), (23, 12), (25, 9)]
    for i in range(len(pts) - 1):
        draw_line(c, pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1], "o", thickness=3)
        draw_line(c, pts[i][0], pts[i][1] - 1, pts[i + 1][0], pts[i + 1][1] - 1, "y", thickness=2)
    for hx, hy in ((10, 15), (15, 12), (23, 11)):
        set_px(c, hx, hy, "Y")
        set_px(c, hx + 1, hy, "w")
    apply_outline(c, "k")
    draw_sparkle(c, 7, 8, "Y", cross=True)
    return canvas_to_image(c, palette)


def draw_icon_bait_shrimp(palette: dict[str, Rgba]) -> Image.Image:
    """32x32 Glowing Shrimp Bait (+108% rate): bioluminescent cyan-blue shrimp."""
    c = create_canvas(32, 32)
    # Curved shrimp body & tail fan
    fill_ellipse(c, 16, 15, 7.5, 5.0, "z")
    fill_ellipse(c, 15, 14, 6.2, 4.0, "Z")
    fill_ellipse(c, 14, 13, 4.5, 2.8, "X")
    # Tail fan curled bottom-left
    fill_rect(c, 7, 19, 12, 23, "Z")
    fill_rect(c, 8, 20, 11, 22, "q")
    # Glowing eye & whiskers
    set_px(c, 21, 13, "k")
    set_px(c, 20, 12, "w")
    draw_line(c, 22, 14, 27, 10, "q", 1)
    draw_line(c, 22, 16, 27, 18, "X", 1)
    # Tiny glowing legs
    for lx in (13, 16, 19):
        set_px(c, lx, 19, "q")
    apply_outline(c, "k")
    draw_sparkle(c, 8, 8, "q", cross=True)
    return canvas_to_image(c, palette)


def draw_icon_bait_squid(palette: dict[str, Rgba]) -> Image.Image:
    """32x32 Deep Squid Bait (+115% rate): violet-amethyst deep-sea squid lure."""
    c = create_canvas(32, 32)
    # Pointed mantle top-right -> tentacles bottom-left
    fill_ellipse(c, 18, 12, 5.5, 7.2, "a")
    fill_ellipse(c, 17, 11, 4.0, 5.6, "v")
    fill_rect(c, 15, 6, 21, 9, "v")
    set_px(c, 18, 5, "w")
    # Luminous eyes
    set_px(c, 15, 15, "Y")
    set_px(c, 20, 15, "Y")
    # 4 trailing tentacles
    draw_line(c, 14, 18, 8, 25, "C", 2)
    draw_line(c, 16, 19, 12, 26, "a", 2)
    draw_line(c, 19, 19, 18, 26, "v", 2)
    draw_line(c, 21, 18, 24, 25, "a", 2)
    apply_outline(c, "k")
    draw_sparkle(c, 7, 9, "v", cross=False)
    draw_sparkle(c, 26, 8, "Y", cross=False)
    return canvas_to_image(c, palette)


def draw_icon_bait_blood(palette: dict[str, Rgba]) -> Image.Image:
    """32x32 Abyssal Meat Bait (+122% rate): crimson sea-beast chum chunk with bone core."""
    c = create_canvas(32, 32)
    fill_ellipse(c, 16, 16, 9.5, 7.5, "r")
    fill_ellipse(c, 15.5, 15.5, 8.0, 6.2, "R")
    fill_ellipse(c, 14.5, 14.2, 6.2, 4.6, "e")
    # Marbled fat & central white bone ring
    fill_ellipse(c, 14, 15, 2.8, 2.2, "I")
    fill_ellipse(c, 14, 15, 1.4, 1.1, "w")
    set_px(c, 19, 13, "o")
    set_px(c, 20, 16, "I")
    # Crimson droplets
    set_px(c, 24, 23, "e")
    set_px(c, 9, 24, "R")
    apply_outline(c, "k")
    draw_sparkle(c, 25, 7, "o", cross=True)
    return canvas_to_image(c, palette)


def draw_icon_bait_royal(palette: dict[str, Rgba]) -> Image.Image:
    """32x32 Leviathan Rune Bait (+130% MAX rate): emerald-gold World Tree rune orb lure."""
    c = create_canvas(32, 32)
    # Golden ornate rune frame
    fill_ellipse(c, 16, 16, 10.0, 10.0, "o")
    fill_ellipse(c, 16, 16, 8.8, 8.8, "y")
    # Glowing emerald-cyan core
    fill_ellipse(c, 16, 16, 6.6, 6.6, "t")
    fill_ellipse(c, 15.5, 15.5, 5.4, 5.4, "G")
    fill_ellipse(c, 15, 15, 3.4, 3.4, "q")
    set_px(c, 14, 14, "w")
    # Top golden ring eyelet & bottom royal fins
    fill_rect(c, 14, 4, 18, 6, "Y")
    fill_rect(c, 13, 25, 19, 27, "Y")
    apply_outline(c, "k")
    draw_sparkle(c, 6, 7, "Y", cross=True)
    draw_sparkle(c, 26, 24, "G", cross=False)
    return canvas_to_image(c, palette)


def draw_icon_gold_coin(palette: dict[str, Rgba]) -> Image.Image:
    """32x32 gleaming pixel gold coin icon for Bait Shop & Inventory coin counter."""
    c = create_canvas(32, 32)
    fill_ellipse(c, 16, 16, 10.5, 10.5, "o")
    fill_ellipse(c, 15.5, 15.5, 9.2, 9.2, "y")
    fill_ellipse(c, 14.5, 14.2, 7.2, 7.2, "Y")
    # Inner coin rim & embossed gold star/fish mark
    fill_ellipse(c, 16, 16, 6.2, 6.2, "y")
    fill_rect(c, 14, 12, 17, 20, "o")
    fill_rect(c, 14, 12, 16, 19, "Y")
    set_px(c, 12, 11, "w")
    set_px(c, 13, 10, "w")
    apply_outline(c, "k")
    draw_sparkle(c, 6, 7, "Y", cross=True)
    return canvas_to_image(c, palette)


def build_inventory_items(palette: dict[str, Rgba]) -> tuple[Image.Image, Image.Image, dict[str, Image.Image]]:
    item_specs: list[tuple[str, Image.Image]] = [
        ("default_swords", draw_icon_default_swords(palette)),
        ("fishing_rod", draw_icon_fishing_rod(palette)),
        # 11 spesies ikan & monster laut pixel-art (indeks 2..12 tetap sama!)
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

    # Append 7 shop fishing rods (indices 13..19) + gold_coin (index 20)
    held_rods_map: dict[str, Image.Image] = {}
    held_rods_files: dict[str, str] = {"fishing_rod": "held_fishing_rod.png"}
    for style in ROD_STYLES:
        rid = style["id"]
        item_specs.append((rid, draw_icon_special_rod(palette, style)))
        held_im = draw_held_special_rod(palette, style)
        validate_image(held_im, f"held_{rid}", max_colors=32)
        held_rods_map[rid] = held_im
        held_rods_files[rid] = f"held_{rid}.png"

    item_specs.append(("gold_coin", draw_icon_gold_coin(palette)))
    item_specs.append(("bait_normal", draw_icon_bait_normal(palette)))
    item_specs.append(("bait_worm", draw_icon_bait_worm(palette)))
    item_specs.append(("bait_shrimp", draw_icon_bait_shrimp(palette)))
    item_specs.append(("bait_squid", draw_icon_bait_squid(palette)))
    item_specs.append(("bait_blood", draw_icon_bait_blood(palette)))
    item_specs.append(("bait_royal", draw_icon_bait_royal(palette)))

    frames = [im for _, im in item_specs]
    sheet = pack_sheet(frames, columns=4)
    validate_image(sheet, "inventory_items_sheet", max_colors=42)

    held_rod = draw_held_fishing_rod(palette)
    validate_image(held_rod, "held_fishing_rod", max_colors=32)

    ITEMS_DIR.mkdir(parents=True, exist_ok=True)
    sheet.save(ITEMS_DIR / "items_sheet.png", format="PNG")
    held_rod.save(ITEMS_DIR / "held_fishing_rod.png", format="PNG")
    for rid, held_im in held_rods_map.items():
        held_im.save(ITEMS_DIR / f"held_{rid}.png", format="PNG")

    icons_map = {item_id: idx for idx, (item_id, _) in enumerate(item_specs)}
    manifest = {
        "schemaVersion": 1,
        "id": "inventory_items",
        "image": "items_sheet.png",
        "heldRodImage": "held_fishing_rod.png",
        "heldRods": held_rods_files,
        "iconSize": 32,
        "columns": 4,
        "icons": icons_map,
    }
    (ITEMS_DIR / "inventory_items.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return sheet, held_rod, held_rods_map


def build_rods_and_devil_fishing_showcases(
    palette: dict[str, Rgba],
    items_sheet: Image.Image,
    held_rods_map: dict[str, Image.Image],
    fishing_frames: list[tuple[Image.Image, int, int, int]],
) -> None:
    PREVIEW_DIR.mkdir(parents=True, exist_ok=True)

    # Exact handle-pivot compositing helper matching CharacterRenderer.drawHeldItemForDevil 1:1!
    def composite_devil_gripping_rod(
        devil_frame: Image.Image,
        rod_im: Image.Image,
        grip_x: int,
        grip_y: int,
        angle_deg: float,
    ) -> Image.Image:
        comp = Image.new("RGBA", (128, 128), (0, 0, 0, 0))
        comp.alpha_composite(devil_frame, (0, 0))
        # Rotate rod_im (48x48, grip pivot at local (10, 36)) around exact handle pivot onto (grip_x, grip_y)!
        rad = math.radians(angle_deg)
        ca, sa = math.cos(rad), math.sin(rad)
        rpx = rod_im.load()
        rod_layer = Image.new("RGBA", (128, 128), (0, 0, 0, 0))
        lpx = rod_layer.load()
        # Inverse-map every destination pixel around grip for crisp nearest-neighbor rotation with zero gaps
        for dy_d in range(-58, 58):
            for dx_d in range(-58, 58):
                # Rotate back by -angle_deg
                sx = int(round(10.0 + dx_d * ca + dy_d * sa))
                sy = int(round(36.0 - dx_d * sa + dy_d * ca))
                if 0 <= sx < 48 and 0 <= sy < 48:
                    col = rpx[sx, sy]
                    if col[3] > 0:
                        tx = grip_x + dx_d
                        ty = grip_y + dy_d
                        if 0 <= tx < 128 and 0 <= ty < 128:
                            lpx[tx, ty] = col
        comp.alpha_composite(rod_layer, (0, 0))
        # Clenched front fingers wrapping OVER the rod handle for genuine 3D hand grip!
        fg = ImageDraw.Draw(comp)
        fg.rectangle([grip_x - 1, grip_y - 2, grip_x + 2, grip_y + 1], fill=(214, 142, 104, 255), outline=(18, 13, 24, 255))
        comp.putpixel((grip_x, grip_y - 1), (243, 188, 145, 255))
        return comp

    # 1. 7 Fishing Rods Showcase Board (Icon 3x + Held Sprite 3x + Meta Labels)
    r_board = Image.new("RGBA", (1020, 560), (20, 16, 30, 255))
    rd = ImageDraw.Draw(r_board)
    rd.text((20, 14), "7 BAIT SHOP FISHING RODS | +100% TO +200% FIGHT EASE & UNIQUE META PASSIVES", fill=(255, 242, 206, 255))
    meta_notes = {
        "rod_steel": "250g | Anti-Snap (-30% surge tension)",
        "rod_diamond": "750g | +25% Zone & -20% Wait",
        "rod_zombie": "1300g | Night/Weather +35% Boss + 15% 2x",
        "rod_golden": "2000g | +50% Gold Bonus & Gleam",
        "rod_heavenly": "3500g | -35% Surge & +40% Tension Cool",
        "rod_hell": "4500g | +45% Monster Luck & Boss Pull",
        "rod_yggdrasil": "8500g | MAX +200% + All-Realm + Ice Pierce",
    }
    for idx, style in enumerate(ROD_STYLES):
        rid = style["id"]
        col = idx % 4
        row = idx // 4
        x0 = 20 + col * 246
        y0 = 48 + row * 248
        rd.rectangle([x0, y0, x0 + 234, y0 + 236], fill=(32, 27, 48, 255), outline=(88, 78, 110, 255), width=2)
        rd.text((x0 + 10, y0 + 8), style["label"], fill=(255, 243, 148, 255))
        slot_idx = 13 + idx
        sc = slot_idx % 4
        sr = slot_idx // 4
        icon_im = items_sheet.crop((sc * 32, sr * 32, (sc + 1) * 32, (sr + 1) * 32))
        r_board.alpha_composite(icon_im.resize((96, 96), Image.Resampling.NEAREST), (x0 + 10, y0 + 36))
        held_im = held_rods_map[rid]
        r_board.alpha_composite(held_im.resize((120, 120), Image.Resampling.NEAREST), (x0 + 108, y0 + 30))
        rd.text((x0 + 10, y0 + 178), meta_notes[rid][:34], fill=(154, 219, 248, 255))
        if len(meta_notes[rid]) > 34:
            rd.text((x0 + 10, y0 + 194), meta_notes[rid][34:], fill=(154, 219, 248, 255))
    r_board.save(PREVIEW_DIR / "fishing_rods_7_showcase.png")

    # 1B. Bait Showcase Board (Normal Free 07:00 + 5 Boost Baits +100%..+130%)
    bait_meta = [
        ("bait_normal", "Normal Bait (+0%)", "Gratis 10x tiap 07:00"),
        ("bait_worm", "Golden Worm (+100%)", "25g / 110g (5x)"),
        ("bait_shrimp", "Glowing Shrimp (+108%)", "45g / 200g (5x)"),
        ("bait_squid", "Deep Squid (+115%)", "75g / 340g (5x)"),
        ("bait_blood", "Abyssal Meat (+122%)", "115g / 520g (5x)"),
        ("bait_royal", "Leviathan Rune (+130%)", "165g / 750g (5x) MAX"),
    ]
    b_board = Image.new("RGBA", (820, 400), (20, 16, 30, 255))
    bd = ImageDraw.Draw(b_board)
    bd.text((20, 14), "BAIT SHOP | 10 FREE NORMAL BAIT (07:00 RESET) + 5 BOOST BAITS (+100%..+130% RATE)", fill=(255, 242, 206, 255))
    for idx, (bid, title, sub) in enumerate(bait_meta):
        col = idx % 3
        row = idx // 3
        x0 = 20 + col * 264
        y0 = 48 + row * 168
        bd.rectangle([x0, y0, x0 + 250, y0 + 156], fill=(32, 27, 48, 255), outline=(88, 78, 110, 255), width=2)
        bd.text((x0 + 10, y0 + 8), title, fill=(123, 240, 140, 255) if idx > 0 else (255, 243, 148, 255))
        slot_idx = 21 + idx
        sc = slot_idx % 4
        sr = slot_idx // 4
        icon_im = items_sheet.crop((sc * 32, sr * 32, (sc + 1) * 32, (sr + 1) * 32))
        b_board.alpha_composite(icon_im.resize((96, 96), Image.Resampling.NEAREST), (x0 + 76, y0 + 28))
        bd.text((x0 + 10, y0 + 132), sub, fill=(154, 219, 248, 255))
    b_board.save(PREVIEW_DIR / "bait_types_showcase.png")

    # 2. Devil Fishing 20-Frame Showcase Sheet (5 rows x 4 frames — Devil TWO-HAND GRIPPING THE ROD!)
    clip_names = [
        ("FISH CAST (Two-Hand Windup & Whip)", 0),
        ("FISH WAIT (Two-Hand Lakeside Stance & Blink)", 4),
        ("FISH BITE (Shock Strike Yank!)", 8),
        ("FISH FIGHT (Full-Body Tug of War + Dust)", 12),
        ("FISH CATCH (Victory Jump Raising Rod!)", 16),
    ]
    d_board = Image.new("RGBA", (880, 740), (20, 16, 30, 255))
    dd = ImageDraw.Draw(d_board)
    dd.text((20, 12), "DEVIL FISHING ANIMATIONS | 5 CLIPS (20 FRAMES) WITH TWO-HAND ROD GRIP LOCKED", fill=(255, 242, 206, 255))
    ygg_rod = held_rods_map["rod_yggdrasil"]
    for r_idx, (title, base_i) in enumerate(clip_names):
        y0 = 40 + r_idx * 138
        dd.text((20, y0), title, fill=(123, 240, 140, 255))
        for c_idx in range(4):
            x0 = 20 + c_idx * 212
            dd.rectangle([x0, y0 + 16, x0 + 200, y0 + 132], fill=(32, 46, 62, 255), outline=(72, 64, 96, 255), width=1)
            f_im, gx, gy, ang = fishing_frames[base_i + c_idx]
            comp = composite_devil_gripping_rod(f_im, ygg_rod, gx, gy, ang)
            fit = comp.crop((4, 20, 126, 124))
            d_board.alpha_composite(fit, (x0 + 38, y0 + 22))
    d_board.save(PREVIEW_DIR / "devil_fishing_showcase.png")

    # 3. Animated GIF of Devil Fishing cycling cast -> wait -> bite -> fight -> catch with Yggdrasil Rod!
    gif_frames: list[Image.Image] = []
    seq = [0, 1, 2, 3, 4, 5, 6, 7, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 12, 13, 14, 15, 16, 17, 18, 19]
    for f_i in seq:
        label = ["CASTING", "WAITING", "BITE!", "FIGHTING!", "CAUGHT!"][f_i // 4]
        canvas = Image.new("RGBA", (320, 280), (36, 56, 76, 255))
        gd = ImageDraw.Draw(canvas)
        gd.rectangle([0, 236, 320, 280], fill=(73, 158, 61, 255))
        gd.rectangle([0, 236, 320, 242], fill=(154, 224, 75, 255))
        gd.rectangle([0, 252, 320, 280], fill=(122, 78, 48, 255))
        gd.text((14, 10), f"DEVIL FISHING ANIMATION | {label}", fill=(255, 242, 206, 255))
        f_im, gx, gy, ang = fishing_frames[f_i]
        comp = composite_devil_gripping_rod(f_im, ygg_rod, gx, gy, ang)
        canvas.alpha_composite(comp.resize((256, 256), Image.Resampling.NEAREST), (32, 4))
        gif_frames.append(canvas)
    gif_frames[0].save(
        PREVIEW_DIR / "devil_fishing_animations_anim.gif",
        save_all=True,
        append_images=gif_frames[1:],
        duration=150,
        loop=0,
        disposal=2,
    )


def main() -> None:
    palette = load_palette()
    devil_unarmed_icon, _, fishing_frames = build_devil_unarmed()
    build_fishing_rack(palette)
    build_lake_dock(palette)
    items_sheet, held_rod, held_rods_map = build_inventory_items(palette)
    build_rods_and_devil_fishing_showcases(palette, items_sheet, held_rods_map, fishing_frames)
    print(f"Generated all fishing, 7-rod & Devil fishing pixel assets successfully ({len(fishing_frames)} new Devil fishing frames).")


if __name__ == "__main__":
    main()
