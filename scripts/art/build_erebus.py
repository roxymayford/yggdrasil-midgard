#!/usr/bin/env python3
"""Generator sprite Erebus (erebus_npc) 48x48, 24 frame, 6 animasi (384x144, 8x3).

Menghormati siluet ikonik pilar ungu bermata dua putih terang, dengan shading ramp
ungu Yggdrasil (#2B1D42 / #5E3696 / #8F5CE6), outline 1px #120D18, dan 6 animasi:
- idle [0..5]
- greet [6..9]
- working [10..13]
- ready [14..17]
- alert [18..21]
- offline [22..23]

Mengekspor ke app/src/main/assets/characters/erebus_npc/:
- sheet.png (384x144, RGBA, binary alpha, <=32 warna)
- icon.png (48x48)
- erebus_npc.json (skema karakter v1, anchor 24,46)
"""

from __future__ import annotations

import json
import os
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
PALETTE_PATH = ROOT / "art" / "palette.json"
OUT_DIR = ROOT / "app" / "src" / "main" / "assets" / "characters" / "erebus_npc"
OUTBOX_DIR = Path.home() / "roxterm-outbox" / "yggdrasil"

FRAME_W = 48
FRAME_H = 48
COLS = 8
ROWS = 3
SHEET_W = FRAME_W * COLS
SHEET_H = FRAME_H * ROWS


def hex_to_rgba(hex_str: str) -> tuple[int, int, int, int]:
    cleaned = hex_str.lstrip("#")
    return (
        int(cleaned[0:2], 16),
        int(cleaned[2:4], 16),
        int(cleaned[4:6], 16),
        255,
    )


def load_palette() -> dict[str, tuple[int, int, int, int]]:
    raw = json.loads(PALETTE_PATH.read_text(encoding="utf-8"))["palette"]
    return {key: hex_to_rgba(val) for key, val in raw.items()}


def create_canvas(w: int = FRAME_W, h: int = FRAME_H) -> list[list[str | None]]:
    return [[None for _ in range(w)] for _ in range(h)]


def fill_rect(
    canvas: list[list[str | None]],
    x0: int,
    y0: int,
    x1: int,
    y1: int,
    ch: str | None,
) -> None:
    """Mengisi persegi panjang inklusif x0..x1, y0..y1."""
    for y in range(y0, y1 + 1):
        if 0 <= y < len(canvas):
            for x in range(x0, x1 + 1):
                if 0 <= x < len(canvas[0]):
                    canvas[y][x] = ch


def put_pixels(
    canvas: list[list[str | None]],
    points: list[tuple[int, int, str]],
) -> None:
    for x, y, ch in points:
        if 0 <= x < len(canvas[0]) and 0 <= y < len(canvas):
            canvas[y][x] = ch


def put_grid(
    canvas: list[list[str | None]],
    rows: list[str],
    ox: int,
    oy: int,
) -> None:
    for dy, line in enumerate(rows):
        for dx, ch in enumerate(line):
            if ch in (".", " "):
                continue
            x = ox + dx
            y = oy + dy
            if 0 <= x < len(canvas[0]) and 0 <= y < len(canvas):
                canvas[y][x] = ch


def apply_exterior_outline(
    canvas: list[list[str | None]],
    outline_char: str = "k",
) -> None:
    """Tambahkan 1px outline gelap mengelilingi siluet utama."""
    h = len(canvas)
    w = len(canvas[0])
    to_outline: list[tuple[int, int]] = []
    for y in range(h):
        for x in range(w):
            if canvas[y][x] is not None:
                continue
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < w and 0 <= ny < h and canvas[ny][nx] is not None:
                    to_outline.append((x, y))
                    break
    for x, y in to_outline:
        canvas[y][x] = outline_char


def draw_monolith_body(
    canvas: list[list[str | None]],
    ox: int,
    oy: int,
    eye_mode: str = "open",
    chest_accent: str = "a",
    squash_y: int = 0,
) -> None:
    """Menggambar badan pilar ungu ikonik Erebus (18w x ~32h di pusat ox, oy)."""
    left = ox - 8
    right = ox + 8
    top = oy + squash_y
    bottom = oy + 31

    # Dasar pilar ungu: C (gelap), a (tengah), v (terang kiri/atas)
    fill_rect(canvas, left, top, right, bottom, "a")
    # Chamfer halus di dua sudut atas agar siluet terasa sculpted namun tetap pilar ikonik
    canvas[top][left] = None
    canvas[top][right] = None

    # Arah cahaya konsisten kiri-atas -> tepi terang 'v' di kiri & atas, bayangan 'C' di kanan & bawah
    fill_rect(canvas, left + 1, top, right - 1, top + 1, "v")
    fill_rect(canvas, left, top + 1, left + 1, bottom - 2, "v")
    fill_rect(canvas, right - 2, top + 2, right, bottom, "C")
    fill_rect(canvas, left, bottom - 2, right, bottom, "C")
    # Kaki/dasar kecil terpisah 2px agar terbaca seperti karakter hidup yang menapak
    fill_rect(canvas, ox - 2, bottom - 1, ox + 2, bottom, "n")
    canvas[bottom][ox] = None
    canvas[bottom - 1][ox] = None

    # Segel berlian Brankas di dada (3x3 simetris tanpa tampak seperti wajah ganda)
    vault_y = top + 18
    if vault_y + 2 < bottom - 2:
        put_pixels(
            canvas,
            [
                (ox, vault_y - 1, "C"),
                (ox - 1, vault_y, "C"),
                (ox, vault_y, "v"),
                (ox + 1, vault_y, "C"),
                (ox - 2, vault_y + 1, "C"),
                (ox - 1, vault_y + 1, "v"),
                (ox, vault_y + 1, chest_accent),
                (ox + 1, vault_y + 1, "v"),
                (ox + 2, vault_y + 1, "C"),
                (ox - 1, vault_y + 2, "C"),
                (ox, vault_y + 2, "v"),
                (ox + 1, vault_y + 2, "C"),
                (ox, vault_y + 3, "C"),
            ],
        )

    # Dua mata putih terang ikonik!
    ey = top + 6
    lx = ox - 6
    rx = ox + 2
    if eye_mode == "open":
        fill_rect(canvas, lx, ey, lx + 3, ey + 3, "w")
        fill_rect(canvas, rx, ey, rx + 3, ey + 3, "w")
        # Sudut bawah lembut biru pucat agar mata bercahaya
        canvas[ey + 3][lx] = "q"
        canvas[ey + 3][rx + 3] = "q"
    elif eye_mode == "blink_half":
        fill_rect(canvas, lx, ey + 1, lx + 3, ey + 2, "w")
        fill_rect(canvas, rx, ey + 1, rx + 3, ey + 2, "w")
    elif eye_mode == "blink_shut":
        fill_rect(canvas, lx, ey + 2, lx + 3, ey + 2, "w")
        fill_rect(canvas, rx, ey + 2, rx + 3, ey + 2, "w")
    elif eye_mode == "wide":
        fill_rect(canvas, lx, ey - 1, lx + 3, ey + 3, "w")
        fill_rect(canvas, rx, ey - 1, rx + 3, ey + 3, "w")
        canvas[ey - 1][lx] = "q"
        canvas[ey - 1][rx + 3] = "q"
    elif eye_mode == "happy":
        # Mata lengkung senang ^ ^ tetap putih bersinar
        put_grid(
            canvas,
            [
                ".ww.",
                "w..w",
                "q..q",
            ],
            lx,
            ey,
        )
        put_grid(
            canvas,
            [
                ".ww.",
                "w..w",
                "q..q",
            ],
            rx,
            ey,
        )
    elif eye_mode == "scan_left":
        fill_rect(canvas, lx - 1, ey, lx + 2, ey + 3, "q")
        fill_rect(canvas, lx - 1, ey + 1, lx + 1, ey + 2, "w")
        fill_rect(canvas, rx - 1, ey, rx + 2, ey + 3, "q")
        fill_rect(canvas, rx - 1, ey + 1, rx + 1, ey + 2, "w")
    elif eye_mode == "scan_right":
        fill_rect(canvas, lx + 1, ey, lx + 4, ey + 3, "q")
        fill_rect(canvas, lx + 2, ey + 1, lx + 4, ey + 2, "w")
        fill_rect(canvas, rx + 1, ey, rx + 4, ey + 3, "q")
        fill_rect(canvas, rx + 2, ey + 1, rx + 4, ey + 2, "w")
    elif eye_mode == "ready_gold":
        fill_rect(canvas, lx, ey, lx + 3, ey + 3, "w")
        fill_rect(canvas, rx, ey, rx + 3, ey + 3, "w")
        canvas[ey][lx + 1] = "Y"
        canvas[ey][rx + 1] = "Y"
    elif eye_mode == "alert_a":
        fill_rect(canvas, lx, ey, lx + 3, ey + 3, "w")
        fill_rect(canvas, rx, ey + 1, rx + 3, ey + 3, "e")
        canvas[ey + 1][rx + 1] = "w"
        canvas[ey + 2][rx + 2] = "w"
    elif eye_mode == "alert_b":
        fill_rect(canvas, lx, ey + 1, lx + 3, ey + 3, "e")
        canvas[ey + 1][lx + 1] = "w"
        fill_rect(canvas, rx, ey, rx + 3, ey + 3, "w")
    elif eye_mode == "sleepy":
        fill_rect(canvas, lx, ey + 2, lx + 3, ey + 3, "l")
        fill_rect(canvas, rx, ey + 2, rx + 3, ey + 3, "l")
        canvas[ey + 2][lx + 1] = "q"
        canvas[ey + 2][rx + 1] = "q"
    elif eye_mode == "asleep":
        fill_rect(canvas, lx, ey + 2, lx + 3, ey + 2, "l")
        fill_rect(canvas, rx, ey + 2, rx + 3, ey + 2, "l")


def render_frame(frame_idx: int, palette: dict[str, tuple[int, int, int, int]]) -> Image.Image:
    canvas = create_canvas()
    ox = 24
    oy = 13
    eye_mode = "open"
    chest_accent = "v"
    squash_y = 0
    fx_pixels: list[tuple[int, int, str]] = []
    prop_grid: tuple[int, int, list[str]] | None = None

    # 0..5: idle (melayang lembut + kedip alami + wisp ungu mengorbit)
    if frame_idx == 0:
        fx_pixels = [(10, 24, "v"), (11, 25, "a"), (38, 19, "v"), (37, 20, "a")]
    elif frame_idx == 1:
        oy = 12
        fx_pixels = [(10, 20, "v"), (11, 21, "w"), (38, 24, "v"), (39, 25, "a")]
    elif frame_idx == 2:
        oy = 12
        eye_mode = "blink_half"
        fx_pixels = [(12, 16, "a"), (37, 27, "v")]
    elif frame_idx == 3:
        fx_pixels = [(38, 22, "v"), (37, 23, "w"), (10, 27, "v"), (9, 28, "a")]
    elif frame_idx == 4:
        oy = 12
        chest_accent = "q"
        fx_pixels = [(11, 29, "a"), (37, 16, "v"), (38, 17, "q")]
    elif frame_idx == 5:
        eye_mode = "blink_shut"
        fx_pixels = [(10, 23, "v"), (38, 20, "v")]

    # 6..9: greet (menyapa Player Devil saat didekati)
    elif frame_idx == 6:
        oy = 14
        squash_y = 1
        eye_mode = "wide"
        chest_accent = "w"
        fx_pixels = [(10, 28, "v"), (38, 28, "v")]
    elif frame_idx == 7:
        oy = 10
        eye_mode = "happy"
        chest_accent = "Y"
        fx_pixels = [(9, 13, "w"), (11, 10, "v"), (39, 13, "w"), (37, 10, "v")]
    elif frame_idx == 8:
        oy = 9
        eye_mode = "happy"
        chest_accent = "Y"
        fx_pixels = [(10, 8, "Y"), (8, 14, "v"), (38, 8, "Y"), (40, 14, "v")]
    elif frame_idx == 9:
        oy = 12
        eye_mode = "wide"
        chest_accent = "q"
        fx_pixels = [(11, 15, "v"), (37, 15, "v")]

    # 10..13: working (transfer file SFTP / scan berkas)
    elif frame_idx in (10, 11, 12, 13):
        sub = frame_idx - 10
        oy = 12 if sub % 2 == 1 else 13
        eye_mode = "scan_left" if sub in (0, 1) else "scan_right"
        chest_accent = "Z" if sub % 2 == 0 else "q"
        crystal_y = 22 - sub * 2
        prop_grid = (
            6 if sub in (0, 3) else 7,
            crystal_y,
            [
                "..q..",
                ".qZq.",
                "qZZZq",
                ".zZz.",
                "..z..",
            ],
        )
        fx_pixels = [
            (37, 20 - sub, "x"),
            (39, 22 - sub, "q"),
            (11, 31 - sub, "v"),
        ]

    # 14..17: ready (berkas Outbox siap diunduh + permata emas brankas melayang)
    elif frame_idx in (14, 15, 16, 17):
        sub = frame_idx - 14
        oy = 13 if sub % 2 == 0 else 12
        eye_mode = "ready_gold" if sub % 2 == 0 else "happy"
        chest_accent = "Y"
        gem_y = 3 if sub in (1, 2) else 4
        prop_grid = (
            21,
            gem_y,
            [
                "..YY..",
                ".yGGy.",
                "yGwwGy",
                ".yGGy.",
                "..yy..",
            ],
        )
        fx_pixels = [
            (11, 12 + (sub % 2), "Y"),
            (37, 13 - (sub % 2), "G"),
            (13, 8, "w"),
            (35, 9, "Y"),
        ]

    # 18..21: alert (koneksi gagal / gangguan)
    elif frame_idx in (18, 19, 20, 21):
        sub = frame_idx - 18
        ox = 23 if sub % 2 == 0 else 25
        oy = 13 if sub != 1 else 12
        eye_mode = "alert_a" if sub % 2 == 0 else "alert_b"
        chest_accent = "e"
        prop_grid = (
            23,
            3 + (sub % 2),
            [
                "ee",
                "eR",
                "ee",
                "..",
                "ee",
            ],
        )
        fx_pixels = [(10, 19 + sub, "e"), (38, 22 - sub, "v"), (39, 17, "e")]

    # 22..23: offline (tertidur tenang saat SSH terputus)
    elif frame_idx == 22:
        oy = 14
        eye_mode = "sleepy"
        chest_accent = "C"
        fx_pixels = [(35, 11, "q"), (36, 11, "q"), (35, 12, "l"), (36, 13, "l")]
    elif frame_idx == 23:
        oy = 15
        eye_mode = "asleep"
        chest_accent = "C"
        fx_pixels = [(36, 8, "w"), (37, 8, "q"), (36, 9, "l"), (37, 10, "q"), (38, 10, "q")]

    draw_monolith_body(
        canvas=canvas,
        ox=ox,
        oy=oy,
        eye_mode=eye_mode,
        chest_accent=chest_accent,
        squash_y=squash_y,
    )
    if prop_grid is not None:
        px_ox, px_oy, p_rows = prop_grid
        put_grid(canvas, p_rows, px_ox, px_oy)

    apply_exterior_outline(canvas, outline_char="k")

    # Tambahkan partikel FX di luar outline agar berkilau bersih
    for x, y, ch in fx_pixels:
        if 0 <= x < FRAME_W and 0 <= y < FRAME_H and canvas[y][x] is None:
            canvas[y][x] = ch

    img = Image.new("RGBA", (FRAME_W, FRAME_H), (0, 0, 0, 0))
    px = img.load()
    for y in range(FRAME_H):
        for x in range(FRAME_W):
            key = canvas[y][x]
            if key is not None:
                px[x, y] = palette[key]
    return img


def build_metadata() -> dict:
    return {
        "schemaVersion": 1,
        "id": "erebus_npc",
        "image": "sheet.png",
        "frameWidth": FRAME_W,
        "frameHeight": FRAME_H,
        "columns": COLS,
        "anchor": {"x": 24, "y": 46},
        "animations": {
            "idle": {
                "frames": [0, 1, 2, 3, 4, 5],
                "durationsMs": [320, 320, 120, 320, 320, 110],
                "fps": 4,
                "loop": True,
            },
            "greet": {
                "frames": [6, 7, 8, 9],
                "durationsMs": [140, 140, 150, 180],
                "fps": 6,
                "loop": True,
            },
            "working": {
                "frames": [10, 11, 12, 13],
                "durationsMs": [160, 160, 160, 160],
                "fps": 6,
                "loop": True,
            },
            "ready": {
                "frames": [14, 15, 16, 17],
                "durationsMs": [200, 200, 200, 220],
                "fps": 5,
                "loop": True,
            },
            "alert": {
                "frames": [18, 19, 20, 21],
                "durationsMs": [110, 110, 110, 130],
                "fps": 8,
                "loop": True,
            },
            "offline": {
                "frames": [22, 23],
                "durationsMs": [650, 650],
                "fps": 2,
                "loop": True,
            },
        },
        "wearables": [],
    }


def export_outbox_previews(frames: list[Image.Image]) -> None:
    """Simpan pratinjau desain Erebus ke ~/roxterm-outbox/yggdrasil/ berizin 600."""
    OUTBOX_DIR.parent.mkdir(parents=True, exist_ok=True)
    os.chmod(OUTBOX_DIR.parent, 0o700)
    OUTBOX_DIR.mkdir(parents=True, exist_ok=True)
    os.chmod(OUTBOX_DIR, 0o700)

    closeup = frames[0].resize((FRAME_W * 8, FRAME_H * 8), Image.Resampling.NEAREST)
    closeup_path = OUTBOX_DIR / "erebus-closeup.png"
    closeup.save(closeup_path)
    os.chmod(closeup_path, 0o600)

    scale = 4
    cell_w, cell_h = FRAME_W * scale, FRAME_H * scale
    pad = 24
    gap = 12
    header_h = 54
    label_h = 24
    canvas_w = pad * 2 + COLS * cell_w + (COLS - 1) * gap
    canvas_h = pad * 2 + header_h + ROWS * (cell_h + label_h) + (ROWS - 1) * gap

    canvas = Image.new("RGBA", (canvas_w, canvas_h), (30, 34, 51, 255))
    draw = ImageDraw.Draw(canvas)
    font = ImageFont.load_default()
    draw.text(
        (pad, pad),
        "EREBUS - Void Vault Keeper (48x48 -> 4x Nearest-Neighbor, 24 Frames)",
        fill=(143, 92, 230, 255),
        font=font,
    )
    draw.text(
        (pad, pad + 20),
        "Animations: idle [0-5], greet [6-9], working [10-13], ready [14-17], alert [18-21], offline [22-23]",
        fill=(170, 182, 200, 255),
        font=font,
    )

    frame_labels = [
        "0: idle-0", "1: idle-1", "2: idle-blink", "3: idle-3",
        "4: idle-4", "5: idle-shut", "6: greet-0", "7: greet-1",
        "8: greet-2", "9: greet-3", "10: work-0", "11: work-1",
        "12: work-2", "13: work-3", "14: ready-0", "15: ready-1",
        "16: ready-2", "17: ready-3", "18: alert-0", "19: alert-1",
        "20: alert-2", "21: alert-3", "22: offline-0", "23: offline-1",
    ]
    grid_top = pad + header_h
    for idx in range(24):
        r = idx // COLS
        c = idx % COLS
        x = pad + c * (cell_w + gap)
        y = grid_top + r * (cell_h + label_h + gap)
        draw.rectangle(
            [x - 1, y - 1, x + cell_w, y + cell_h],
            fill=(24, 26, 36, 255),
            outline=(94, 54, 150, 255),
        )
        up = frames[idx].resize((cell_w, cell_h), Image.Resampling.NEAREST)
        canvas.alpha_composite(up, (x, y))
        draw.text((x + 4, y + cell_h + 5), frame_labels[idx], fill=(247, 248, 252, 255), font=font)

    sheet_preview_path = OUTBOX_DIR / "erebus-design-sheet.png"
    canvas.save(sheet_preview_path)
    os.chmod(sheet_preview_path, 0o600)


def main() -> int:
    palette = load_palette()
    OUT_DIR.mkdir(parents=True, exist_ok=True)

    sheet = Image.new("RGBA", (SHEET_W, SHEET_H), (0, 0, 0, 0))
    frames: list[Image.Image] = []
    for idx in range(24):
        frame = render_frame(idx, palette)
        frames.append(frame)
        col = idx % COLS
        row = idx // COLS
        sheet.paste(frame, (col * FRAME_W, row * FRAME_H))

    sheet.save(OUT_DIR / "sheet.png")
    frames[0].save(OUT_DIR / "icon.png")
    (OUT_DIR / "erebus_npc.json").write_text(
        json.dumps(build_metadata(), indent=2) + "\n",
        encoding="utf-8",
    )
    export_outbox_previews(frames)
    print(f"Generated erebus_npc (24 frames) in {OUT_DIR} and previews in {OUTBOX_DIR}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
