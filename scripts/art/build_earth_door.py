#!/usr/bin/env python3
"""Adds dedicated Earth wooden-mossy booth doors (frames 6 & 7) into props_sheet.png
and registers "earth_door" in app/src/main/assets/tiles/tiles.json without touching frames 0..5.
"""

from __future__ import annotations

import json
import pathlib
from typing import Any

from PIL import Image

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
PALETTE_PATH = REPO_ROOT / "art" / "palette.json"
PROPS_SHEET_PATH = REPO_ROOT / "app" / "src" / "main" / "assets" / "tiles" / "props_sheet.png"
TILES_JSON_PATH = REPO_ROOT / "app" / "src" / "main" / "assets" / "tiles" / "tiles.json"

CELL_W = 32
CELL_H = 48


def load_palette() -> dict[str, tuple[int, int, int, int]]:
    raw = json.loads(PALETTE_PATH.read_text(encoding="utf-8"))["palette"]
    pal: dict[str, tuple[int, int, int, int]] = {}
    for sym, hex_str in raw.items():
        h = hex_str.lstrip("#")
        pal[sym] = (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255)
    return pal


def render_earth_door(open_portal: bool, pal: dict[str, tuple[int, int, int, int]]) -> Image.Image:
    grid: list[list[str | None]] = [[None for _ in range(CELL_W)] for _ in range(CELL_H)]

    def px(x: int, y: int, sym: str) -> None:
        if 0 <= x < CELL_W and 0 <= y < CELL_H:
            grid[y][x] = sym

    # 1. Outer rounded-arch mossy timber portal silhouette (rows 0..47)
    for y in range(CELL_H):
        if y == 0:
            x0, x1 = 10, 21
        elif y == 1:
            x0, x1 = 8, 23
        elif y == 2:
            x0, x1 = 6, 25
        elif y == 3:
            x0, x1 = 4, 27
        elif y == 4:
            x0, x1 = 3, 28
        elif y <= 6:
            x0, x1 = 2, 29
        elif y <= 9:
            x0, x1 = 1, 30
        else:
            x0, x1 = 0, 31

        for x in range(x0, x1 + 1):
            # Exterior outline around arch & bottom stone threshold
            if (
                x == x0
                or x == x1
                or y == 0
                or y == CELL_H - 1
                or (y == 1 and (x < 10 or x > 21))
                or (y == 2 and (x < 8 or x > 23))
                or (y == 3 and (x < 6 or x > 25))
                or (y == 4 and (x < 4 or x > 27))
                or (y == 5 and (x < 3 or x > 28))
                or (y == 7 and (x < 2 or x > 29))
            ):
                px(x, y, "k")
            elif y >= 44:
                # Mossy cobblestone threshold step (anchored cleanly at y=48)
                if y == 44:
                    px(x, y, "g" if (x % 3 != 0) else "l")
                elif y == 45:
                    px(x, y, "l" if (x % 4 in (1, 2)) else ("g" if x < 24 else "u"))
                else:
                    px(x, y, "F" if ((x + y) % 5 in (0, 1)) else ("f" if x > 20 else "u"))
            elif y <= 4 or (y <= 7 and (x <= 4 or x >= 27)):
                # Mossy leafy crown draping over arch top
                if (x + y) % 4 == 0 and y <= 3:
                    px(x, y, "j")
                elif x < 16 or y <= 2:
                    px(x, y, "F")
                else:
                    px(x, y, "f")
            else:
                # Carved 2.5D oak pillars (lit left x < 16, shaded right x >= 16)
                is_left = x < 16
                in_edge = (x == 5 or x == 26)
                if in_edge:
                    px(x, y, "k")
                elif is_left:
                    px(x, y, "p" if x <= 2 else ("D" if y % 4 != 0 else "d"))
                else:
                    px(x, y, "D" if (x <= 28 and y < 22) else "d")

    # Inner arched black trim border framing the door opening (x=5..26, y=5..43)
    for x in range(6, 26):
        px(x, 5, "k")
        if x < 9 or x > 22:
            px(x, 6, "k")
        if x < 7 or x > 24:
            px(x, 7, "k")
    for y in range(6, 44):
        in_x0 = 8 if y == 6 else (7 if y in (7, 8) else 6)
        in_x1 = 23 if y == 6 else (24 if y in (7, 8) else 25)
        px(in_x0, y, "k")
        px(in_x1, y, "k")
    for x in range(7, 25):
        px(x, 43, "k")

    # Brass arch bolts / hinges & decorative moss tufts on oak pillars
    for hy in (12, 13, 24, 25, 35, 36):
        px(1, hy, "Y" if hy % 2 == 1 else "y")
        px(2, hy, "y" if hy % 2 == 0 else "D")
        px(29, hy, "y")
        px(30, hy, "D")
    for mx, my, mc in (
        (1, 17, "F"), (2, 17, "f"), (1, 18, "j"), (2, 18, "F"),
        (29, 28, "f"), (30, 28, "F"), (29, 29, "f"),
        (2, 41, "F"), (3, 42, "f"), (28, 41, "f"), (29, 42, "F"),
    ):
        px(mx, my, mc)
    # Gold keystone plaque at top center of arch
    for kx in range(14, 18):
        px(kx, 2, "Y" if kx < 16 else "y")
        px(kx, 3, "y" if kx < 17 else "D")

    # 2. Door interior (x = in_x0 + 1 .. in_x1 - 1, y = 6..42)
    for y in range(6, 43):
        in_x0 = 8 if y == 6 else (7 if y in (7, 8) else 6)
        in_x1 = 23 if y == 6 else (24 if y in (7, 8) else 25)
        for x in range(in_x0 + 1, in_x1):
            if not open_portal:
                # Warm oak vertical wooden planks with subtle seam lines
                if y in (6, 7):
                    px(x, y, "p" if x < 18 else "D")
                elif y in (21, 34):
                    px(x, y, "k")
                elif y in (22, 35):
                    # Wrought-iron cross bands
                    px(x, y, "g" if (x % 3 == 1 and x < 20) else ("u" if x < 22 else "n"))
                elif x in (11, 16, 20):
                    px(x, y, "h")
                elif x < 16:
                    px(x, y, "D" if (y % 7 != 0) else "d")
                else:
                    px(x, y, "d" if (x < 22 or y % 5 != 0) else "h")
            else:
                # Glowing emerald-gold sunlit forest portal inside Earth booth!
                dx = abs(x - 15.5) / 8.5
                dy = abs(y - 24.5) / 17.5
                dist = (dx * dx + dy * dy) ** 0.5
                shimmer = ((x + y) % 5 == 0)
                if dist < 0.24:
                    px(x, y, "w" if (y < 28 or shimmer) else "Y")
                elif dist < 0.45:
                    px(x, y, "Y" if (y % 2 == 0 or x < 16) else "G")
                elif dist < 0.68:
                    px(x, y, "G" if (x < 17 or shimmer) else "j")
                elif dist < 0.88:
                    px(x, y, "j" if (y < 26) else "F")
                else:
                    px(x, y, "F" if y < 38 else "f")

    if not open_portal:
        # Warm glowing peep-window lantern slit at upper center + brass doorknob
        for wy in range(11, 17):
            for wx in range(13, 19):
                if wx in (13, 18) or wy in (11, 16):
                    px(wx, wy, "k")
                elif wx in (15, 16) and wy in (13, 14):
                    px(wx, wy, "w")
                elif wy in (12, 13):
                    px(wx, wy, "Y")
                else:
                    px(wx, wy, "o" if wx > 15 else "y")
        # Brass door ring handle (x=21..22, y=26..28)
        px(21, 26, "Y")
        px(22, 26, "y")
        px(21, 27, "y")
        px(22, 27, "D")
        px(21, 28, "D")

    img = Image.new("RGBA", (CELL_W, CELL_H), (0, 0, 0, 0))
    im_px = img.load()
    for y in range(CELL_H):
        for x in range(CELL_W):
            sym = grid[y][x]
            if sym is not None:
                im_px[x, y] = pal[sym]
    return img


def main() -> int:
    pal = load_palette()
    sheet = Image.open(PROPS_SHEET_PATH).convert("RGBA")
    if sheet.size != (128, 96):
        raise AssertionError(f"Unexpected props_sheet size: {sheet.size}")

    closed_img = render_earth_door(False, pal)
    open_img = render_earth_door(True, pal)

    blank = Image.new("RGBA", (CELL_W, CELL_H), (0, 0, 0, 0))
    sheet.paste(blank, (64, 48))
    sheet.paste(blank, (96, 48))
    sheet.paste(closed_img, (64, 48))
    sheet.paste(open_img, (96, 48))
    sheet.save(PROPS_SHEET_PATH, format="PNG")

    tiles_data: dict[str, Any] = json.loads(TILES_JSON_PATH.read_text(encoding="utf-8"))
    tiles_data["props"]["earth_door"] = {
        "frames": [6, 7],
        "durationsMs": [200, 200],
        "w": CELL_W,
        "h": CELL_H,
        "anchor": {"x": 16, "y": 48},
        "interactive": True,
    }
    TILES_JSON_PATH.write_text(json.dumps(tiles_data, indent=2) + "\n", encoding="utf-8")
    print("Updated props_sheet.png frames 6..7 and registered earth_door in tiles.json.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
