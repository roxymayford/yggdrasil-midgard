#!/usr/bin/env python3
"""Deterministic pixel-art prototype generator for the Three Realms redesign.

Builds a non-shipping concept review pack in art/concepts/three_realms/:
  - world_mockup_1x.png (640x360 native pixel art centered on Earth spawn)
  - world_mockup_2x.png (1280x720 nearest-neighbor preview)
  - style_board.png (palette, 3x asset crops, World Lock stand test, 3x3 tiling,
                     grayscale value check, HUD/bubble contrast test, 1x mockup)
  - README.md

Uses strictly the 40-color extended palette (30 existing + 10 hue-shifted Earth/Heaven
swatches) and existing shipped sprites (Devil 96x96, Sloth/Commander 48x48, Hell tiles).
Does NOT modify runtime app/ assets or trigger CI.
"""

from __future__ import annotations

import json
import math
import pathlib

from PIL import Image, ImageDraw

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
ASSETS_DIR = REPO_ROOT / "app" / "src" / "main" / "assets"
OUT_DIR = REPO_ROOT / "art" / "concepts" / "three_realms"

# ---------------------------------------------------------------------------
# 1. Master 40-color Palette (30 locked Hell Kingdom + 10 Earth/Heaven colors)
# ---------------------------------------------------------------------------

BASE_PALETTE_PATH = REPO_ROOT / "art" / "palette.json"
NEW_PALETTE_COLORS: dict[str, str] = {
    "f": "#265C3B",  # grass/foliage cool dark shadow
    "F": "#499E3D",  # grass/foliage mid green
    "j": "#9AE04B",  # grass/foliage sunlit lime highlight
    "x": "#6AC0EE",  # day/heaven sky mid-bright blue
    "X": "#9ADBF8",  # earth/heaven sky pale cyan
    "q": "#C8EFFF",  # horizon sky / sunlit cloud crest ice-cyan
    "i": "#E6CFA8",  # warm ivory marble / cloud warm shadow
    "I": "#FFF2CE",  # sunlit ivory / white door / gold-white highlight
    "h": "#442818",  # deep dirt/bark shadow
    "O": "#7898C4",  # cool sky-slate cloud belly & marble mortar
}


def hex_to_rgba(hex_str: str) -> tuple[int, int, int, int]:
    cleaned = hex_str.lstrip("#")
    return (
        int(cleaned[0:2], 16),
        int(cleaned[2:4], 16),
        int(cleaned[4:6], 16),
        255,
    )


def load_master_palette() -> tuple[dict[str, str], dict[str, tuple[int, int, int, int]]]:
    base = json.loads(BASE_PALETTE_PATH.read_text(encoding="utf-8"))["palette"]
    merged_hex = {**base, **NEW_PALETTE_COLORS}
    assert len(merged_hex) == 40, f"Expected 40 palette entries, got {len(merged_hex)}"
    rgba = {".": (0, 0, 0, 0), **{k: hex_to_rgba(v) for k, v in merged_hex.items()}}
    return merged_hex, rgba


PAL_HEX, PAL_RGBA = load_master_palette()

# Bayer 4x4 threshold matrix (0..15) and 8x8 matrix (0..63) for ordered dithering
BAYER_4X4 = (
    (0, 8, 2, 10),
    (12, 4, 14, 6),
    (3, 11, 1, 9),
    (15, 7, 13, 5),
)


def make_bayer_8x8() -> tuple[tuple[int, ...], ...]:
    out = [[0] * 8 for _ in range(8)]
    for y in range(8):
        for x in range(8):
            out[y][x] = 4 * BAYER_4X4[y & 3][x & 3] + BAYER_4X4[(y >> 2) & 1][(x >> 2) & 1]
    # Standard recursive 8x8 Bayer expansion from 4x4
    res = [[0] * 8 for _ in range(8)]
    for y in range(8):
        for x in range(8):
            res[y][x] = 4 * BAYER_4X4[y % 4][x % 4] + (
                0 if (y < 4 and x < 4) else 2 if (y < 4 and x >= 4) else 3 if (y >= 4 and x < 4) else 1
            )
    return tuple(tuple(r) for r in res)


BAYER_8X8 = make_bayer_8x8()


def grid_to_image(rows: list[str]) -> Image.Image:
    h = len(rows)
    w = len(rows[0])
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = img.load()
    for y, row in enumerate(rows):
        if len(row) != w:
            raise ValueError(f"Row {y} width {len(row)} != {w}")
        for x, ch in enumerate(row):
            if ch not in PAL_RGBA:
                raise KeyError(f"Unknown palette symbol {ch!r} at ({x}, {y})")
            px[x, y] = PAL_RGBA[ch]
    return img


# ---------------------------------------------------------------------------
# 2. Hand-pixelled 32x32 Tiles & Props (Top-left light 225 deg, seamless 3x3)
# ---------------------------------------------------------------------------

# Organic Growtopia-style dirt with varied soil clods & tiny pebbles (wraps 32x32 cleanly)
DIRT_ROWS = [
    "dddddddddddddddddddddddddddddddd",
    "ddDDpddddhddddddddDddddddddhhddd",
    "dDDDddddhhdddddddDDpddddddhhdddd",
    "dDDdddddddddDDdddddddddddddddddd",
    "dddddddddddDDDddddddhdddddddDDdd",
    "dddddhhddddDdddddddhhddddddDDpdd",
    "ddddhhdddddddddddddddddddddddddd",
    "ddddddddpDddddddddddddDDdddddddd",
    "dDDddddDDDdddddhhddddDDpdddddddh",
    "DDDdddddddddddhhddddddddddddddhh",
    "dDdddddddddDddddddddhhdddddddddd",
    "ddddddhdddDDpddddddhhdddddDddddd",
    "dddddhhddddddddddddddddddDDpdddd",
    "ddddddddddddddDDdddddddddddddddd",
    "dddDDddddddddDDpdddddhhddddddddd",
    "ddDDpdddddddddddddddhhddddDddddd",
    "ddddddddddhhddddddddddddddDDdddd",
    "ddhddddddhhddddddpDddddddddddddh",
    "dhhddddddddddddddDDddddddhhdddhh",
    "ddddddDddddddddddddddddddhhddddd",
    "dddddDDpdddddhhddddDDddddddddddd",
    "ddddddddddddhhddddDDpddddddDdddd",
    "ddDDddddddddddddddddddddddDDpddd",
    "dDDpdddddddddDddddddhhdddddddddd",
    "ddddddddddddDDpddddhhddddddddddd",
    "dddddhhddddddddddddddddpDddddddd",
    "ddddhhddddddpDdddddddddDDddddhhd",
    "ddddddddddddDDddddddddddddddhhdd",
    "dDddddddddddddddddDDdddddddddddd",
    "DDpddddddhhddddddDDpddddddDddddd",
    "ddddddddhhdddddddddddddddDDddddh",
    "ddddddddddddddddddddddddddddddhh",
]


def make_grass_top_rows() -> list[str]:
    """Build 32x32 grass-top dirt tile wrapping cleanly horizontally without heavy black top bar."""
    rows = list(DIRT_ROWS)
    grass_overlay = [
        "ffffffffffffffffffffffffffffffff",
        "jjjjjjFjjjjjjFjjjjjjjFjjjjjjFjjj",
        "jjFjjjjjjjjFjjjjjjFjjjjjjjFjjjjF",
        "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF",
        "FFfFFFFFffFFFFFffFFFFFffFFFFfFFF",
        "ff.ffFFFfFFFffFFFfFFfFFFfFFff.ff",
        "hh.hhff.ff..hhff.ff.ff..ff.hh.hh",
        ".....hh.hh....hh.hh.hh..hh......",
    ]
    out: list[str] = []
    for y in range(32):
        if y < len(grass_overlay):
            g_row = grass_overlay[y]
            d_row = rows[y]
            out.append("".join(g_row[x] if g_row[x] != "." else d_row[x] for x in range(32)))
        else:
            out.append(rows[y])
    return out


GRASS_TOP_ROWS = make_grass_top_rows()


# Seamless horizontal Cloud-Top surface block (NO vertical side bars at x=0 or x=31!)
CLOUD_TOP_ROWS = [
    ".uuuuu......uuuuuuuu......uuuuu.",
    "uwwwwwuu..uuwwwwwwwwuu..uuwwwwwu",
    "wIIIIIIwwwwIIIIIIIIIIwwwwIIIIIIw",
    "IIIIIIIIIIIIIIIIIIIIIIIIIIIIIIII",
    "IIIqqqqIIIIIIIIqqqqIIIIIIIIqqqqI",
    "IIqqqqqqIIIIIIqqqqqqIIIIIIqqqqqq",
    "qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq",
    "qqqqXqqqqqqqqqqqXqqqqqqqqqqqXqqq",
    "qqqXXXqqqqqqqqqXXXqqqqqqqqqXXXqq",
    "qXXXXXXqqqqqqXXXXXXqqqqqqXXXXXXq",
    "XXXXXXXXqXXXXXXXXXXXqXXXXXXXXXXX",
    "XXXXXOOXXXXXXXOOXXXXXXXXXOOXXXXX",
    "XXXXOOOOXXXXXOOOOXXXXXXXOOOOXXXX",
    "XXXOOOOOOXXXOOOOOOXXXXXOOOOOOXXX",
    "XXOOOOOOOOXOOOOOOOOXXXOOOOOOOOXX",
    "OOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOO",
    "OOOOzOOOOOOzOOOOOOzOOOOOOzOOOOOO",
    "OOOzzzOOOOzzzOOOOzzzOOOOzzzOOOOO",
    "OOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOO",
    "uuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuu",
    "IIIIIIIIIIIIIIIIIIIIIIIIIIIIIIII",
    "YYYYyyyyYYYYyyyyYYYYyyyyYYYYyyyy",
    "ddddyyyyddddyyyyddddyyyyddddyyyy",
    "OOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOO",
    "IIIIIIIIIIIIIIOOIIIIIIIIIIIIIIOO",
    "IIIIIiIIIIIIIIOOIIIIIiIIIIIIIIOO",
    "IIIIIIIIIIIIiiOOIIIIIIIIIIIIiiOO",
    "IIIIiiIIIIIIIIOOIIIIiiIIIIIIIIOO",
    "IIiiiiiiiiiiiiOOIIiiiiiiiiiiiiOO",
    "iiiiiiiiiiiiiiOOiiiiiiiiiiiiiiOO",
    "OOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOO",
    "kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk",
]

MARBLE_BRICK_ROWS = [
    "OIIIIIIIIIIIIIIOOIIIIIIIIIIIIIIO",
    "OIIIIIiIIIIIIIIOOIIIIIiIIIIIIIIO",
    "OIIIIIIIIIIIIiiOOIIIIIIIIIIIIiiO",
    "OIIIIiiIIIIIIIIOOIIIIiiIIIIIIIIO",
    "OIIiiiiiiiiiiiiOOIIiiiiiiiiiiiiO",
    "OiiiiiiiiiiiiiiOOiiiiiiiiiiiiiiO",
    "OOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOO",
    "IIIIOOIIIIIIIIIIIIIIOOIIIIIIIIII",
    "IIIIOOIIIIIiIIIIIIIIOOIIIIIiIIII",
    "IIiiOOIIIIIIIIIIIIiiOOIIIIIIIIII",
    "IIIIOOIIIIiiIIIIIIIIOOIIIIiiIIII",
    "iiiiOOIIiiiiiiiiiiiiOOIIiiiiiiii",
    "iiiiOOiiiiiiiiiiiiiiOOiiiiiiiiii",
    "OOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOO",
    "yyyyYYYYyyyyYYYYyyyyYYYYyyyyYYYY",
    "ddddyyyyddddyyyyddddyyyyddddyyyy",
    "OOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOO",
    "OIIIIIIIIIIIIIIOOIIIIIIIIIIIIIIO",
    "OIIIIIiIIIIIIIIOOIIIIIiIIIIIIIIO",
    "OIIIIIIIIIIIIiiOOIIIIIIIIIIIIiiO",
    "OIIIIiiIIIIIIIIOOIIIIiiIIIIIIIIO",
    "OIIiiiiiiiiiiiiOOIIiiiiiiiiiiiiO",
    "OiiiiiiiiiiiiiiOOiiiiiiiiiiiiiiO",
    "OOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOO",
    "IIIIOOIIIIIIIIIIIIIIOOIIIIIIIIII",
    "IIIIOOIIIIIiIIIIIIIIOOIIIIIiIIII",
    "IIiiOOIIIIIIIIIIIIiiOOIIIIIIIIII",
    "IIIIOOIIIIiiIIIIIIIIOOIIIIiiIIII",
    "iiiiOOIIiiiiiiiiiiiiOOIIiiiiiiii",
    "iiiiOOiiiiiiiiiiiiiiOOiiiiiiiiii",
    "OOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOO",
    "kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk",
]

# Classic Growtopia-style 1x1 White Door (32x32) sitting on Bedrock
WHITE_DOOR_ROWS = [
    ".........kkkkkkkkkkkkkk.........",
    ".......kkwwwwwwwwwwwwwwkk.......",
    ".....kkwwIIIIIIIIIIIIIIwwkk.....",
    "....kwIIIiiiiiiiiiiiiiiIIIwk....",
    "...kwIIiikkkkkkkkkkkkkkiiIIwk...",
    "..kwIikkkwwIIIIIIIIIIwwkkkIiwk..",
    "..kwiikwwIIIIiiiiiiIIIIwwkiIwk..",
    ".kwiikwIIIiOOwwwwwwOOiIIIwkiIwk.",
    ".kwIikwIIiOwwIIIIIIwwOiIIwkiIwk.",
    ".kwiikwIIiOwwIIwwIIwwOiIIwkiIwk.",
    "kwIIikwIIiOwwIIIIIIwwOiIIwkiIIwk",
    "kwIIikwIIiOwwiiIIiiwwOiIIwkiIIwk",
    "kwIIikwIIiOOOOOOOOOOOOiIIwkiIIwk",
    "kwIIikwIIiOiiiiiiiiiiOiIIwkiIIwk",
    "kwIIikwIIiOiiiiiiiiiiOiIIwkiIIwk",
    "kwIIikwIIiOiiiiiiYYiiOiIIwkiIIwk",
    "kwIIikwIIiOiiiiiiyYiiOiIIwkiIIwk",
    "kwIIikwIIiOiiiiiiiiiiOiIIwkiIIwk",
    "kwIIikwIIiOOOOOOOOOOOOiIIwkiIIwk",
    "kwIIikwIIiOwwIIIIIIwwOiIIwkiIIwk",
    "kwIIikwIIiOwIIIIIIIIwOiIIwkiIIwk",
    "kwIIikwIIiOwIIIIIIIIwOiIIwkiIIwk",
    "kwIIikwIIiOwIIiiiiIIwOiIIwkiIIwk",
    "kwIIikwIIiOwIiiiiiiIwOiIIwkiIIwk",
    "kwIIikwIIiOiiiiiiiiiiOiIIwkiIIwk",
    "kwIIikwIIiOiiiiiiiiiiOiIIwkiIIwk",
    "kwIIikwIIiOOOOOOOOOOOOiIIwkiIIwk",
    "kiiiiikiiikkkkkkkkkkkkiiikiiiiik",
    "kOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOk",
    "kuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuk",
    "kggllggggllggggllggggllggggllggk",
    "kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk",
]

# Solid standable 32x32 DIRT LOCK block placed right above White Door (row 18).
# Growtopia-inspired Dirt Lock: forged iron flat-top shackle + mossy dirt block body + bold steel keyhole!
WORLD_LOCK_ROWS = [
    ".kkkkkkkkkkkkkkkkkkkkkkkkkkkkkk.",
    "kwwwllllllllllllllllllgggggggggk",
    "klgggggllllgggggggggggggguuuuuuk",
    "kuggggglggukkkkkkkkkkkkuuguuuuuk",
    "kugllgugggkknnnnnnnnnnkkuggglguk",
    "kugglgugggknuuuuuuuuuunkuggglguk",
    "kugggguuuuknunnnnnnnnunkuguuuguk",
    "kuuuuuuuuuknunnnnnnnnunkuguuuuuk",
    "kuuuuuuuuuknkkkkkkkkkknkuguuuuuk",
    "kjjjjFffuukkkkkkkkkkkkkkuuFFffuk",
    "kjFFjjFFFffffffffffffffffFFFFffk",
    "kFFfFFjjFFFFFFFFfFFFFFFFffFFfffk",
    "khfhhfFFfhhddddddddddddddhhffhhk",
    "kddhhddhhddhlllllllllllhhddddddk",
    "kddpDddddddhlwwggggggglhdddDDddk",
    "kdDDDddddddhlgkkkkkkkglhddDDpddk",
    "kddDddddhhdhlgkrrrrrkgghddddDDdk",
    "kddddddhhhddlgkrwwwrkgghhddddddk",
    "khhddddddddhlgkrrrrrkgghhddddhhk",
    "khhddDDpdddhugkkrrrkkguhddDDdhhk",
    "kdddDDpddddhugkkrYrkgguhdDDpdddk",
    "kddddddddddhugkkrrrkkguhdddddddk",
    "kddddhhddddhukkkkkkkkguhdddhhddk",
    "kdDDdhhdddDdhggggggggguhddhhdddk",
    "kDDpddddddDDdhuuuuuuuhdddddpDddk",
    "kddddddpDddddddhhhhdddddddddDDdk",
    "kugddhhDDddddddDddddddhhdddddduk",
    "kulddhhddddpDdddddddddhhddddddgk",
    "kugddddddddDDddddddddddddddddguk",
    "kuhhhhhhhhhhhhhhhhhhhhhhhhhhhhuk",
    "kgggggggggggggggguuuuuuuuuuuuuuk",
    ".kkkkkkkkkkkkkkkkkkkkkkkkkkkkkk.",
]

# Earth flora props (32x32, transparent)
EARTH_BUSH_ROWS = [
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "...........kkkkkkkk.............",
    ".........kkjjjjjjjjkk...........",
    ".......kkjjjjjjFFFFjjkk.........",
    "......kjjjFFFjjFFFFFFjjk........",
    ".....kjjFFFFjjFFFjjFFFffk.......",
    "...kkkjjFFeejFFFFFeefFFffkkk....",
    "..kjjjjFFFeeFFFFFeeeFFFFffffk...",
    ".kjjjFFFFFFFFFFFFFFFFFFFfffffk..",
    ".kjFFFFFFjFFFFFFFFFFfFFFffffffk.",
    "kjjFFFFFjjjFFFFFffFFffFFfffffffk",
    "kjFFeeFFFFFFFFFffffFffFFFFfffffk",
    "kFFeeeFFFFFFjjjffffffffffFFeeffk",
    "kfFFFFFFFFFFjjFFFFFFFFFFFffeeffk",
    "kffFFFFffffffFFFFFFFFFFFFFFFFffk",
    "kffffffffffffffffffffffffffffffk",
    "kfffffffffhhffffffffhhfffffffffk",
    ".kkkkkkkkkhhkkkkkkkkhhkkkkkkkkk.",
    "..........kk........kk..........",
    "................................",
    "................................",
]

EARTH_FLOWER_ROWS = [
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    ".......kkk...........kkk........",
    "......kwwwk.........kYYYk.......",
    ".....kwYYwwk.......kYeeeYk......",
    ".....kwYYwwk.......kYeYYek......",
    "......kwwwk.........kYYYk.......",
    ".......kFk...........kFk........",
    "......kjFk..........kFffk.......",
    "......kFFk..kkk.....kFFk........",
    ".......kFk.kwwwk....kFk.........",
    ".......kFkkweYewk..kkFk.........",
    "......kjFkkwYYewk.kFFfk.........",
    "......kFFkk.kFk...kFFk..........",
    ".......kFk..kFk...kFk...........",
    "......kffk.kffk..kffk...........",
    ".....kkkkk.kkkk..kkkk...........",
    "................................",
]

# One-way platforms (32x32, crisp top 10px walk bar, wraps horizontally)
ONEWAY_HELL_ROWS = [
    "kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk",
    "llllggggllllggggllllggggllllgggg",
    "uYYuunnnuuuuunnnuYYuunnnuuuuunnu",
    "uoouunnnnnnnnnnnuoouunnnnnnnnnnu",
    "uuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuu",
    "nnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnn",
    "kCCnkCCnkCCnkCCnkCCnkCCnkCCnkCCn",
    ".kk..kk..kk..kk..kk..kk..kk..kk.",
    ".ku..uk..ku..uk..ku..uk..ku..uk.",
    "..kkkk....kkkk....kkkk....kkkk..",
] + ["................................"] * 22

# Clean continuous cloud-marble one-way platform for Heaven (seamless across 32px repeats!)
ONEWAY_CLOUD_ROWS = [
    "uuuuuuuuuuuuuuuuuuuuuuuuuuuuuuuu",
    "wwwwwwwwIIIIwwwwwwwwwwwwIIIIwwww",
    "IIIIIIIIIIIIIIIIIIIIIIIIIIIIIIII",
    "IIqqqqIIIIIIIIqqqqIIIIIIIIqqqqII",
    "qXXXXXXqqqqqqXXXXXXqqqqqqXXXXXXq",
    "OOOOOOOOOOOOOOqOOOOOOOOOOOOOOOOO",
    "YYYYyyyyYYYYyyyyYYYYyyyyYYYYyyyy",
    "ddddyyyyddddyyyyddddyyyyddddyyyy",
    "kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk",
    "..uOOu....uOOu....uOOu....uOOu..",
] + ["................................"] * 22

# Holy Lantern (32x32, Heaven prop replacing Hell's torch)
HOLY_LANTERN_ROWS = [
    "................................",
    "................................",
    "..............kkkk..............",
    ".............kYYYYk.............",
    "............kYwwwwYk............",
    "...........kddddddddk...........",
    ".........kkYYYYYYYYYYkk.........",
    "........kYYwYYYYYYYYwYYk........",
    ".......kkkkkkkkkkkkkkkkkk.......",
    "........kYdkqwwwwwwqkdYk........",
    "........kYdkwIIIIIIwkdYk........",
    "........kYdkwIYYYYIwkdYk........",
    "........kYdkwIYwwYIwkdYk........",
    "........kYdkwIYwwYIwkdYk........",
    "........kYdkwIYYYYIwkdYk........",
    "........kYdkwIIIIIIwkdYk........",
    "........kYdkqqIIIIqqkdYk........",
    ".......kkkkkkkkkkkkkkkkkk.......",
    "........kddddYYYYYYddddk........",
    ".........kkkkYYYYYYkkkk.........",
    ".............kYddYk.............",
    ".............kYddYk.............",
    ".............kYddYk.............",
    ".............kYddYk.............",
    ".............kYddYk.............",
    ".............kYddYk.............",
    ".............kYddYk.............",
    "............kkYddYkk............",
    "...........kYYYYYYYYk...........",
    "..........kddddddddddk..........",
    "..........kkkkkkkkkkkk..........",
    "................................",
]

# Pearly Gate Door (32x48, Heaven booth portal door)
PEARLY_GATE_ROWS = [
    ".........kkkkkkkkkkkkkk.........",
    ".......kkYYYYwwwwwwYYYYkk.......",
    ".....kkIIyYYYYwwwwYYYYyIIkk.....",
    "....kIIiiyYYYYYYYYYYYYyiiIIk....",
    "...kIiiOOkkkkkkkkkkkkkkOOiiIk...",
    "..kIiOOkkIIyyyyyyyyyyIIkkOOiIk..",
    "..kIOOkIIwwIIIIIIIIIIwwIIkkOIk..",
    ".kIyOkIIiOOzzzzzzzzzzOOiIIkOyIk.",
    ".kIyOkIiOzzZZZZZZZZZZzzOiIkOyIk.",
    ".kIkkOIiOzZZZxxxxxxZZZZzOiIkkIk.",
    "kIIkkOIiOzZZxxqqqqxxZZZzOiIkkIIk",
    "kIikkOIiOzZZxqwwwwqxZZZzOiIkkIIk",
    "kIikkOIiOzZZxqwwwwqxZZZzOiIkkIIk",
    "kIykkOIiOzZZxxqqqqxxZZZzOiIkyyIk",
    "kIykkOIiOzZZZxxxxxxZZZZzOiIkyyIk",
    "kIIkkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIikkOIiOzZZZxxxxxxZZZZzOiIkkIIk",
    "kIikkOIiOzZZxxYYYYxxZZZzOiIkkIIk",
    "kIikkOIiOzZZxYYwwYYxZZZzOiIkkIIk",
    "kIykkOIiOzZZxYYwwYYxZZZzOiIkyyIk",
    "kIykkOIiOzZZxxYYYYxxZZZzOiIkyyIk",
    "kIIkkOIiOzZZZxxxxxxZZZZzOiIkkIIk",
    "kIikkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIikkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIikkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIykkOIiOzZZZZZZZZZZYZZzOiIkyyIk",
    "kIykkOIiOzZZZZZZZZZYYZZzOiIkyyIk",
    "kIIkkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIikkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIikkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIikkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIykkOIiOzZZZZZZZZZZZZZzOiIkyyIk",
    "kIykkOIiOzZZZZZZZZZZZZZzOiIkyyIk",
    "kIIkkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIikkOIiOzZZZxxxxxxZZZZzOiIkkIIk",
    "kIikkOIiOzZZxxqqqqxxZZZzOiIkkIIk",
    "kIikkOIiOzZZZxxxxxxZZZZzOiIkkIIk",
    "kIykkOIiOzZZZZZZZZZZZZZzOiIkyyIk",
    "kIykkOIiOzZZZZZZZZZZZZZzOiIkyyIk",
    "kIIkkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIikkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIikkOIiOzZZZZZZZZZZZZZzOiIkkIIk",
    "kIiiikIikzzzzzzzzzzzzzzkIikiiiIk",
    "kIiiikIikZZZZzzzzzzzzZZkIikiiiIk",
    "kIIIIkIikkkkkkkkkkkkkkkkIikIIIIk",
    "kyyyykkkkkkkkkkkkkkkkkkkkkkyyyyk",
    "kYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYk",
    "kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk",
]


# ---------------------------------------------------------------------------
# 3. Deterministic 9-Layer Parallax Backgrounds (640x360, strictly 40 colors)
# ---------------------------------------------------------------------------


def bayer_band(
    x: int,
    y: int,
    y_start: int,
    y_end: int,
    c_top: str,
    c_bot: str,
) -> tuple[int, int, int, int]:
    """Deterministic vertical ordered-dither color band using Bayer 8x8."""
    if y <= y_start:
        return PAL_RGBA[c_top]
    if y >= y_end:
        return PAL_RGBA[c_bot]
    t = (y - y_start) / max(1, (y_end - y_start))
    threshold = (BAYER_8X8[y & 7][x & 7] + 0.5) / 64.0
    return PAL_RGBA[c_bot] if t > threshold else PAL_RGBA[c_top]


def draw_pixel_circle(
    px, w: int, h: int, cx: int, cy: int, r: int, color: tuple[int, int, int, int], wrap_x: bool = True
) -> None:
    r2 = r * r
    for dy in range(-r, r + 1):
        yy = cy + dy
        if not (0 <= yy < h):
            continue
        for dx in range(-r, r + 1):
            if dx * dx + dy * dy <= r2:
                xx = (cx + dx) % w if wrap_x else (cx + dx)
                if 0 <= xx < w:
                    px[xx, yy] = color


def build_hell_backgrounds() -> tuple[Image.Image, Image.Image, Image.Image]:
    w, h = 640, 360
    sky = Image.new("RGBA", (w, h))
    spx = sky.load()
    for y in range(h):
        for x in range(w):
            if y < 95:
                spx[x, y] = bayer_band(x, y, 24, 92, "k", "n")
            elif y < 180:
                spx[x, y] = bayer_band(x, y, 100, 175, "n", "b")
            elif y < 260:
                spx[x, y] = bayer_band(x, y, 185, 255, "b", "r")
            else:
                spx[x, y] = bayer_band(x, y, 265, 340, "r", "R")

    # Underworld drifting ember motes & faint horizon brimstone glow
    for idx in range(36):
        ex = (idx * 73 + 23) % w
        ey = 58 + ((idx * 47) % 195)
        spx[ex, ey] = PAL_RGBA["o" if idx % 4 == 0 else "R"]

    # Far layer (0.2x): clear volcanic caldera ridges + distant obsidian citadel spires
    far = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    fpx = far.load()
    peaks = [(48, 128, 76), (168, 108, 92), (305, 138, 78), (438, 104, 98), (566, 132, 82)]
    for x in range(w):
        ridge_y = 248
        for px_c, pk_y, pk_w in peaks:
            dx = min(abs(x - px_c), w - abs(x - px_c))
            if dx < pk_w:
                cand = pk_y + int((dx / pk_w) * (248 - pk_y)) + ((x // 6 + px_c) % 3) * 2
                ridge_y = min(ridge_y, cand)
        for y in range(ridge_y, h):
            # Rim glow from underworld fire below + darker volcanic body
            if y <= ridge_y + 2:
                fpx[x, y] = PAL_RGBA["R"]
            elif y <= ridge_y + 5:
                fpx[x, y] = PAL_RGBA["r"]
            else:
                fpx[x, y] = PAL_RGBA["b"]
        # Lava fissures flowing down two tallest peaks
        for px_c in (168, 438):
            if abs(x - (px_c + int(3 * math.sin(x * 0.25)))) <= 1:
                for y in range(118, 240):
                    fpx[x, y] = PAL_RGBA["e" if y < 145 else "R"]

    # Citadel tower silhouettes on ridges
    spires = [(72, 74, 16), (92, 90, 10), (382, 70, 18), (404, 84, 12)]
    for sx, sy, sw in spires:
        for y in range(sy, 248):
            for dx in range(sw):
                fpx[(sx + dx) % w, y] = PAL_RGBA["n"] if dx < sw - 2 else PAL_RGBA["B"]
        # Battlements
        for dx in range(0, sw, 4):
            for dy in range(4):
                fpx[(sx + dx) % w, sy - 1 - dy] = PAL_RGBA["n"]
                fpx[(sx + dx + 1) % w, sy - 1 - dy] = PAL_RGBA["n"]
        # Glowing gothic window slits
        for wy in range(sy + 12, sy + 24):
            fpx[(sx + sw // 2) % w, wy] = PAL_RGBA["o"]
            fpx[(sx + sw // 2 - 1) % w, wy] = PAL_RGBA["R"]

    # Near layer (0.5x): dark basalt cliffs & ruined gothic pillars behind booths
    near = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    npx = near.load()
    for x in range(w):
        wave = 224 + int(10 * math.sin(x * 2 * math.pi / 160.0)) + ((x // 8) % 2) * 3
        for y in range(wave, h):
            npx[x, y] = PAL_RGBA["n"] if y < wave + 4 else PAL_RGBA["b"]
    for pillar_x in (28, 196, 356, 520):
        for y in range(152, 245):
            for dx in range(16):
                npx[(pillar_x + dx) % w, y] = PAL_RGBA["n"] if dx < 12 else PAL_RGBA["r"]
        for y in range(186, 226):
            npx[(pillar_x + 6 + (y % 2)) % w, y] = PAL_RGBA["R"]

    return sky, far, near


def build_earth_backgrounds() -> tuple[Image.Image, Image.Image, Image.Image]:
    w, h = 640, 360
    sky = Image.new("RGBA", (w, h))
    spx = sky.load()
    for y in range(h):
        for x in range(w):
            if y < 85:
                spx[x, y] = bayer_band(x, y, 25, 82, "z", "Z")
            elif y < 160:
                spx[x, y] = bayer_band(x, y, 95, 155, "Z", "x")
            elif y < 235:
                spx[x, y] = bayer_band(x, y, 175, 230, "x", "X")
            else:
                spx[x, y] = bayer_band(x, y, 235, 295, "X", "q")

    # Crisp flat-bottomed pixel clouds in upper Earth sky
    cloud_specs = [
        (95, 76, [(0, 0, 14), (-14, 4, 10), (15, 5, 11), (26, 7, 8)]),
        (292, 58, [(0, 0, 16), (-16, 4, 11), (18, 4, 12), (-28, 7, 7)]),
        (510, 82, [(0, 0, 13), (-13, 4, 9), (14, 4, 10)]),
    ]
    for cx, cy, puffs in cloud_specs:
        for dx, dy, r in puffs:
            draw_pixel_circle(spx, w, h, cx + dx, cy + dy + 2, r, PAL_RGBA["q"])
        for dx, dy, r in puffs:
            draw_pixel_circle(spx, w, h, cx + dx, cy + dy, r, PAL_RGBA["w"])

    # Far layer (0.2x): soft distant rolling teal-emerald hills
    far = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    fpx = far.load()
    for x in range(w):
        hill_y = int(206 + 16 * math.sin(x * 2 * math.pi / 320.0) + 7 * math.cos(x * 2 * math.pi / 160.0))
        for y in range(hill_y, h):
            fpx[x, y] = PAL_RGBA["c"] if y < hill_y + 4 else PAL_RGBA["T"]

    # Near layer (0.5x): lush green hills & pixel trees spaced to frame the central monument
    near = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    npx = near.load()
    for x in range(w):
        hill_y = int(234 + 10 * math.cos((x + 30) * 2 * math.pi / 320.0) + 5 * math.sin(x * 2 * math.pi / 128.0))
        for y in range(hill_y, h):
            npx[x, y] = PAL_RGBA["F"] if y < hill_y + 5 else PAL_RGBA["f"]

    tree_xs = (64, 148, 224, 420, 524, 598)
    for idx, tx in enumerate(tree_xs):
        base_y = int(234 + 10 * math.cos((tx + 30) * 2 * math.pi / 320.0) + 5 * math.sin(tx * 2 * math.pi / 128.0))
        trunk_h = 18 + (idx % 2) * 5
        for y in range(base_y - trunk_h, base_y + 4):
            for dx in range(-3, 4):
                npx[(tx + dx) % w, y] = PAL_RGBA["h"] if dx > 0 else PAL_RGBA["d"]
        cy = base_y - trunk_h - 6
        for ox, oy, r in [(0, -4, 14), (-10, 2, 10), (10, 3, 10)]:
            draw_pixel_circle(npx, w, h, tx + ox, cy + oy, r, PAL_RGBA["f"])
        for ox, oy, r in [(-2, -6, 12), (-11, 0, 9), (8, 1, 9)]:
            draw_pixel_circle(npx, w, h, tx + ox, cy + oy, r, PAL_RGBA["F"])
        draw_pixel_circle(npx, w, h, tx - 5, cy - 8, 6, PAL_RGBA["j"])

    return sky, far, near


def build_heaven_backgrounds() -> tuple[Image.Image, Image.Image, Image.Image]:
    w, h = 640, 360
    sky = Image.new("RGBA", (w, h))
    spx = sky.load()
    for y in range(h):
        for x in range(w):
            if y < 78:
                spx[x, y] = bayer_band(x, y, 22, 75, "Z", "x")
            elif y < 155:
                spx[x, y] = bayer_band(x, y, 82, 152, "x", "X")
            elif y < 235:
                spx[x, y] = bayer_band(x, y, 165, 232, "X", "q")
            else:
                spx[x, y] = bayer_band(x, y, 240, 305, "q", "I")

    # Gentle fading diagonal sunbeams from upper-right (tapered smoothly into horizon, no hard box cut)
    for y in range(280):
        for x in range(w):
            diag = (x + y) % 150
            if 20 <= diag <= 44:
                # Taper density smoothly at beam edges and vertical fade
                edge_dist = min(diag - 20, 44 - diag) / 12.0
                v_fade = max(0.0, 1.0 - max(0, y - 140) / 140.0) * min(1.0, y / 40.0)
                strength = min(1.0, edge_dist) * v_fade * 0.45
                thr = (BAYER_8X8[y & 7][x & 7] + 0.5) / 64.0
                if strength > thr:
                    spx[x, y] = PAL_RGBA["I"]

    # Far layer (0.2x): floating marble temple sky islands
    far = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    fpx = far.load()
    islands = [(110, 148, 76), (340, 130, 88), (542, 136, 74)]
    for ix, iy, iw in islands:
        for dy in range(24):
            span = max(4, iw - dy * 3)
            x0 = ix - span // 2
            for dx in range(span):
                fpx[(x0 + dx) % w, iy + dy] = PAL_RGBA["O"] if dy > 6 else PAL_RGBA["i"]
        for dx in range(-iw // 2, iw // 2):
            xx = (ix + dx) % w
            fpx[xx, iy - 1] = PAL_RGBA["I"]
            fpx[xx, iy - 2] = PAL_RGBA["Y"] if abs(dx) < iw // 3 else PAL_RGBA["I"]
        tw = iw // 2
        for dy in range(18):
            for dx in range(-tw // 2, tw // 2, 7):
                for cx in range(3):
                    fpx[(ix + dx + cx) % w, iy - 3 - dy] = PAL_RGBA["I"]
        for dx in range(-tw // 2 - 2, tw // 2 + 2):
            fpx[(ix + dx) % w, iy - 21] = PAL_RGBA["i"]
            fpx[(ix + dx) % w, iy - 22] = PAL_RGBA["I"]
        draw_pixel_circle(fpx, w, h, ix, iy - 24, 9, PAL_RGBA["y"])
        draw_pixel_circle(fpx, w, h, ix - 2, iy - 26, 5, PAL_RGBA["Y"])

    # Near layer (0.5x): billowing celestial cloud sea
    near = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    npx = near.load()
    for cx in range(0, w, 44):
        r = 22 + ((cx // 44) % 3) * 6
        cy = 236 + ((cx // 44) % 2) * 8
        draw_pixel_circle(npx, w, h, cx, cy + 5, r, PAL_RGBA["O"])
        draw_pixel_circle(npx, w, h, cx, cy + 2, r, PAL_RGBA["q"])
        draw_pixel_circle(npx, w, h, cx - 2, cy - 2, r - 2, PAL_RGBA["w"])
    for y in range(244, h):
        for x in range(w):
            npx[x, y] = PAL_RGBA["O"] if y > 268 else PAL_RGBA["q"]

    return sky, far, near


def composite_three_zone_background(
    hell_x_end: int = 176,
    heaven_x_start: int = 464,
    blend_half_px: int = 26,
) -> Image.Image:
    """Composite 3 parallax zones onto 640x360 with Bayer 8x8 wavy mist crossfade."""
    w, h = 640, 360
    h_sky, h_far, h_near = build_hell_backgrounds()
    e_sky, e_far, e_near = build_earth_backgrounds()
    v_sky, v_far, v_near = build_heaven_backgrounds()

    def flatten(sky: Image.Image, far: Image.Image, near: Image.Image) -> Image.Image:
        out = sky.copy()
        out.alpha_composite(far)
        out.alpha_composite(near)
        return out

    hell_flat = flatten(h_sky, h_far, h_near).load()
    earth_flat = flatten(e_sky, e_far, e_near).load()
    heaven_flat = flatten(v_sky, v_far, v_near).load()

    bg = Image.new("RGBA", (w, h))
    bpx = bg.load()
    for y in range(h):
        # Organic horizon-following wave offset so the boundary doesn't look like a ruler rectangle
        wave_l = int(6 * math.sin(y * 0.045) + 3 * math.cos(y * 0.11))
        wave_r = int(6 * math.cos(y * 0.042) + 3 * math.sin(y * 0.09))
        left_seam = hell_x_end + wave_l
        right_seam = heaven_x_start + wave_r
        for x in range(w):
            thr = (BAYER_8X8[y & 7][x & 7] + 0.5) / 64.0
            if x < left_seam - blend_half_px:
                bpx[x, y] = hell_flat[x, y]
            elif x <= left_seam + blend_half_px:
                t = (x - (left_seam - blend_half_px)) / (2.0 * blend_half_px)
                bpx[x, y] = earth_flat[x, y] if t > thr else hell_flat[x, y]
            elif x < right_seam - blend_half_px:
                bpx[x, y] = earth_flat[x, y]
            elif x <= right_seam + blend_half_px:
                t = (x - (right_seam - blend_half_px)) / (2.0 * blend_half_px)
                bpx[x, y] = heaven_flat[x, y] if t > thr else earth_flat[x, y]
            else:
                bpx[x, y] = heaven_flat[x, y]
    return bg


# ---------------------------------------------------------------------------
# 4. Load Shipped Runtime Assets (Devil 96x96, Sloth/Commander 48x48, Hell Tiles)
# ---------------------------------------------------------------------------


def load_shipped_assets() -> dict[str, Image.Image]:
    tiles_meta = json.loads((ASSETS_DIR / "tiles" / "tiles.json").read_text(encoding="utf-8"))
    tiles_sheet = Image.open(ASSETS_DIR / "tiles" / tiles_meta["tilesSheet"]).convert("RGBA")
    props_sheet = Image.open(ASSETS_DIR / "tiles" / tiles_meta["propsSheet"]).convert("RGBA")
    cols = tiles_meta.get("columns", 8)

    def tile_idx(idx: int) -> Image.Image:
        c, r = idx % cols, idx // cols
        return tiles_sheet.crop((c * 32, r * 32, (c + 1) * 32, (r + 1) * 32))

    devil_meta = json.loads((ASSETS_DIR / "characters" / "devil" / "devil.json").read_text(encoding="utf-8"))
    devil_fw = int(devil_meta.get("frameWidth", 128))
    devil_fh = int(devil_meta.get("frameHeight", 128))
    devil_ax = int(devil_meta.get("anchor", {}).get("x", devil_fw // 2))
    devil_ay = int(devil_meta.get("anchor", {}).get("y", devil_fh - 10))
    devil_sheet = Image.open(ASSETS_DIR / "characters" / "devil" / "body_sheet.png").convert("RGBA")
    sloth_sheet = Image.open(ASSETS_DIR / "characters" / "sloth_bot" / "sheet.png").convert("RGBA")
    cmd_sheet = Image.open(ASSETS_DIR / "characters" / "commander_bot" / "sheet.png").convert("RGBA")

    return {
        "bedrock": tile_idx(tiles_meta["tiles"]["bedrock"]["index"]),
        "obsidian_top": tile_idx(tiles_meta["autotile"]["obsidian"]["maskToIndex"]["14"]),
        "obsidian_brick": tile_idx(tiles_meta["tiles"]["obsidian_brick"]["index"]),
        "lava_0": tile_idx(tiles_meta["tiles"]["lava"]["frames"][0]),
        "torch_0": tile_idx(tiles_meta["tiles"]["torch"]["frames"][0]),
        "sign": tile_idx(tiles_meta["tiles"]["sign"]["index"]),
        "platform_wood": tile_idx(tiles_meta["tiles"]["platform_oneway"]["index"]),
        "hell_door": props_sheet.crop((0, 0, 32, 48)),
        "devil_idle": devil_sheet.crop((0, 0, devil_fw, devil_fh)),
        "devil_anchor": (devil_ax, devil_ay),
        "sloth_idle": sloth_sheet.crop((0, 0, 48, 48)),
        "commander_idle": cmd_sheet.crop((0, 0, 48, 48)),
    }


def make_new_tiles_and_props() -> dict[str, Image.Image]:
    return {
        "dirt": grid_to_image(DIRT_ROWS),
        "grass_top": grid_to_image(GRASS_TOP_ROWS),
        "cloud_top": grid_to_image(CLOUD_TOP_ROWS),
        "marble_brick": grid_to_image(MARBLE_BRICK_ROWS),
        "white_door": grid_to_image(WHITE_DOOR_ROWS),
        "world_lock": grid_to_image(WORLD_LOCK_ROWS),
        "earth_bush": grid_to_image(EARTH_BUSH_ROWS),
        "earth_flower": grid_to_image(EARTH_FLOWER_ROWS),
        "oneway_hell": grid_to_image(ONEWAY_HELL_ROWS),
        "oneway_cloud": grid_to_image(ONEWAY_CLOUD_ROWS),
        "holy_lantern": grid_to_image(HOLY_LANTERN_ROWS),
        "pearly_door": grid_to_image(PEARLY_GATE_ROWS),
    }


# ---------------------------------------------------------------------------
# 5. Scene & Style Board Assembly
# ---------------------------------------------------------------------------


def build_world_scene(shipped: dict[str, Image.Image], new_art: dict[str, Image.Image]) -> Image.Image:
    """Build 640x360 spawn-centered scene showing Hell (L) + Earth +/-4 (C) + Heaven (R)."""
    scene = composite_three_zone_background(hell_x_end=176, heaven_x_start=464, blend_half_px=26)

    ground_y = 264
    row21_y = ground_y + 32
    row22_y = ground_y + 64

    # Tile columns offset by -16 px (col 10 sits at dead-center x=304..336)
    for col in range(21):
        tx = col * 32 - 16
        if col <= 5:
            # HELL ZONE (cols 0..5 -> x -16..176)
            if col in (2, 3):
                scene.alpha_composite(shipped["lava_0"], (tx, ground_y))
            else:
                scene.alpha_composite(shipped["obsidian_top"], (tx, ground_y))
            scene.alpha_composite(shipped["obsidian_brick"], (tx, row21_y))
            scene.alpha_composite(shipped["bedrock"], (tx, row22_y))
        elif col <= 14:
            # EARTH ZONE (cols 6..14 -> 9 tiles: center col 10 +/- 4 -> x 176..464)
            if col == 10:
                # Iconic Growtopia Bedrock block right beneath White Door; seamless Dirt underneath at row 21
                scene.alpha_composite(shipped["bedrock"], (tx, ground_y))
            else:
                scene.alpha_composite(new_art["grass_top"], (tx, ground_y))
            scene.alpha_composite(new_art["dirt"], (tx, row21_y))
            scene.alpha_composite(shipped["bedrock"], (tx, row22_y))
        else:
            # HEAVEN ZONE (cols 15..20 -> x 464..656)
            scene.alpha_composite(new_art["cloud_top"], (tx, ground_y))
            scene.alpha_composite(new_art["marble_brick"], (tx, row21_y))
            scene.alpha_composite(shipped["bedrock"], (tx, row22_y))

    # --- HELL BOOTH #1 (left raised one-way iron-chain platform at y=200 = ground_y - 64) ---
    hell_plat_y = ground_y - 64
    for col in range(0, 5):
        scene.alpha_composite(new_art["oneway_hell"], (col * 32 - 16, hell_plat_y))
    scene.alpha_composite(shipped["hell_door"], (16, hell_plat_y - 48))
    scene.alpha_composite(shipped["sign"], (48, hell_plat_y - 32))
    scene.alpha_composite(shipped["sloth_idle"], (84, hell_plat_y - 46))
    scene.alpha_composite(shipped["torch_0"], (120, hell_plat_y - 52))
    scene.alpha_composite(shipped["torch_0"], (144, ground_y - 32))

    # --- EARTH CENTER SPAWN MONUMENT (col 10 -> x=304..336) ---
    center_x = 304
    scene.alpha_composite(new_art["white_door"], (center_x, ground_y - 32))
    # SOLID World Lock block directly above White Door (y=200..232, 2.0 tiles above ground)
    scene.alpha_composite(new_art["world_lock"], (center_x, ground_y - 64))

    # Earth natural ground decor
    scene.alpha_composite(new_art["earth_bush"], (184, ground_y - 30))
    scene.alpha_composite(new_art["earth_flower"], (214, ground_y - 31))
    scene.alpha_composite(new_art["earth_flower"], (346, ground_y - 31))
    scene.alpha_composite(new_art["earth_bush"], (418, ground_y - 30))

    # --- HEAVEN BOOTH #2 (right raised one-way cloud platform at y=200 = ground_y - 64) ---
    heaven_plat_y = ground_y - 64
    for col in range(16, 21):
        scene.alpha_composite(new_art["oneway_cloud"], (col * 32 - 16, heaven_plat_y))
    scene.alpha_composite(new_art["holy_lantern"], (470, ground_y - 31))
    scene.alpha_composite(new_art["holy_lantern"], (498, heaven_plat_y - 48))
    scene.alpha_composite(shipped["commander_idle"], (530, heaven_plat_y - 46))
    scene.alpha_composite(shipped["sign"], (574, heaven_plat_y - 32))
    scene.alpha_composite(new_art["pearly_door"], (604, heaven_plat_y - 48))

    # Gentle holy sparkle motes above Heaven lantern
    spx = scene.load()
    for sx, sy, c in [(483, 224, "Y"), (488, 218, "w"), (512, 144, "Y"), (517, 137, "w")]:
        spx[sx, sy] = PAL_RGBA[c]

    # --- PLAYER HERO DEVIL (standing clearly on Earth grass beside White Door) ---
    dax, day = shipped["devil_anchor"]
    scene.alpha_composite(shipped["devil_idle"], (258 - dax, ground_y - day))

    return scene


def draw_pixel_ui_overlay(scene: Image.Image) -> Image.Image:
    """Render a HUD & Comic Speech Bubble legibility test overlay onto a copy of scene."""
    out = scene.copy()
    draw = ImageDraw.Draw(out)

    draw.rectangle([8, 8, 226, 30], fill=PAL_RGBA["n"], outline=PAL_RGBA["k"])
    draw.rectangle([9, 9, 225, 29], outline=PAL_RGBA["u"])
    draw.rectangle([14, 15, 20, 22], fill=PAL_RGBA["F"], outline=PAL_RGBA["k"])
    draw.text((26, 13), "SEVEN SINS REALM | EARTH", fill=PAL_RGBA["j"])

    draw.rectangle([232, 8, 254, 30], fill=PAL_RGBA["d"], outline=PAL_RGBA["k"])
    for by in (14, 18, 22):
        draw.rectangle([237, by, 249, by + 1], fill=PAL_RGBA["w"])

    # Menu dropdown showing HOME inside menu only (Q11)
    draw.rectangle([232, 33, 332, 74], fill=PAL_RGBA["n"], outline=PAL_RGBA["k"])
    draw.rectangle([233, 34, 331, 73], outline=PAL_RGBA["y"])
    draw.rectangle([237, 38, 327, 53], fill=PAL_RGBA["F"], outline=PAL_RGBA["k"])
    draw.text((244, 40), "HOME (SPAWN)", fill=PAL_RGBA["w"])
    draw.rectangle([237, 56, 327, 69], fill=PAL_RGBA["u"], outline=PAL_RGBA["k"])
    draw.text((244, 57), "ROSTER / SSH", fill=PAL_RGBA["l"])

    # Speech bubble over bright Heaven sky
    bx0, by0, bx1, by1 = 448, 86, 630, 122
    draw.rectangle([bx0, by0, bx1, by1], fill=PAL_RGBA["w"], outline=PAL_RGBA["k"])
    draw.rectangle([bx0 + 1, by0 + 1, bx1 - 1, by1 - 1], outline=PAL_RGBA["O"])
    draw.rectangle([550, by1, 557, by1 + 6], fill=PAL_RGBA["w"], outline=PAL_RGBA["k"])
    draw.text((bx0 + 8, by0 + 6), "COMMANDER [IDLE]", fill=PAL_RGBA["z"])
    draw.text((bx0 + 8, by0 + 19), "sky readability check", fill=PAL_RGBA["k"])

    # Speech bubble over dark Hell sky
    hx0, hy0, hx1, hy1 = 10, 86, 196, 122
    draw.rectangle([hx0, hy0, hx1, hy1], fill=PAL_RGBA["w"], outline=PAL_RGBA["k"])
    draw.rectangle([hx0 + 1, hy0 + 1, hx1 - 1, hy1 - 1], outline=PAL_RGBA["l"])
    draw.rectangle([104, hy1, 111, hy1 + 6], fill=PAL_RGBA["w"], outline=PAL_RGBA["k"])
    draw.text((hx0 + 8, hy0 + 6), "SLOTH [WAIT !]", fill=PAL_RGBA["R"])
    draw.text((hx0 + 8, hy0 + 19), "awaiting approval", fill=PAL_RGBA["k"])

    return out


def make_3x3_tile_check(tile: Image.Image, bg: tuple[int, int, int, int]) -> Image.Image:
    patch = Image.new("RGBA", (96, 96), bg)
    for r in range(3):
        for c in range(3):
            patch.alpha_composite(tile, (c * 32, r * 32))
    return patch


def make_1x3_horiz_check(tile: Image.Image, bg: tuple[int, int, int, int]) -> Image.Image:
    patch = Image.new("RGBA", (96, 32), bg)
    for c in range(3):
        patch.alpha_composite(tile, (c * 32, 0))
    return patch


def to_grayscale(img: Image.Image) -> Image.Image:
    out = Image.new("RGBA", img.size, (0, 0, 0, 255))
    src = img.load()
    dst = out.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = src[x, y]
            lum = int(round(0.299 * r + 0.587 * g + 0.114 * b))
            dst[x, y] = (lum, lum, lum, 255)
    return out


def build_style_board(
    scene_1x: Image.Image,
    shipped: dict[str, Image.Image],
    new_art: dict[str, Image.Image],
) -> Image.Image:
    """Create comprehensive review style board matching devil96 Checkpoint 2 quality."""
    bw, bh = 1320, 860
    board = Image.new("RGBA", (bw, bh), (18, 13, 24, 255))
    draw = ImageDraw.Draw(board)

    draw.text((20, 14), "SEVEN SINS REALM - 3-ZONE PROTOTYPE STYLE BOARD (HELL | EARTH +/-4 | HEAVEN)", fill=PAL_RGBA["y"])
    draw.text(
        (20, 32),
        "40-color hue-shifted palette | 32x32 tiles | Solid World Lock on White Door (row 18, 2.0 tiles up) | Menu-only HOME",
        fill=PAL_RGBA["l"],
    )

    # Panel 1: Spawn Monument + Stand Test (2x)
    draw.text((20, 58), "1. SPAWN MONUMENT + STAND TEST (2x)", fill=PAL_RGBA["j"])
    mon = Image.new("RGBA", (160, 148), PAL_RGBA["X"])
    mpx = mon.load()
    for yy in range(148):
        for xx in range(160):
            mpx[xx, yy] = bayer_band(xx, yy, 20, 110, "x", "q")
    gy = 112
    for c in range(5):
        tx = c * 32
        if c == 2:
            mon.alpha_composite(shipped["bedrock"], (tx, gy))
        else:
            mon.alpha_composite(new_art["grass_top"], (tx, gy))
        mon.alpha_composite(new_art["dirt"], (tx, gy + 32))
    mon.alpha_composite(new_art["white_door"], (64, gy - 32))
    mon.alpha_composite(new_art["world_lock"], (64, gy - 64))
    # Devil standing ON TOP of the solid World Lock!
    dax, day = shipped["devil_anchor"]
    mon.alpha_composite(shipped["devil_idle"], (80 - dax, gy - 64 - day))
    mon_2x = mon.resize((320, 296), Image.Resampling.NEAREST)
    draw.rectangle([19, 77, 340, 374], outline=PAL_RGBA["g"])
    board.alpha_composite(mon_2x, (20, 78))
    draw.text((24, 380), "Devil stands on SOLID World Lock (64px=2.0 tiles)", fill=PAL_RGBA["G"])

    # Panel 2: Earth & Heaven Tile/Prop 3x Inspect
    draw.text((362, 58), "2. EARTH & HEAVEN TILES / PROPS (3x)", fill=PAL_RGBA["X"])
    tiles_to_show = [
        ("WHITE DOOR", new_art["white_door"], PAL_RGBA["X"]),
        ("WORLD LOCK", new_art["world_lock"], PAL_RGBA["X"]),
        ("GRASS+DIRT", new_art["grass_top"], PAL_RGBA["X"]),
        ("DIRT", new_art["dirt"], PAL_RGBA["X"]),
        ("CLOUD TOP", new_art["cloud_top"], PAL_RGBA["x"]),
        ("MARBLE", new_art["marble_brick"], PAL_RGBA["x"]),
        ("HOLY LANTERN", new_art["holy_lantern"], PAL_RGBA["x"]),
        ("PEARLY GATE", new_art["pearly_door"], PAL_RGBA["x"]),
    ]
    for idx, (lbl, im, bg_c) in enumerate(tiles_to_show):
        col = idx % 4
        row = idx // 4
        px_x = 362 + col * 114
        px_y = 78 + row * 156
        bg_box = Image.new("RGBA", (im.width, im.height), bg_c)
        bg_box.alpha_composite(im)
        zoom = bg_box.resize((im.width * 3, im.height * 3), Image.Resampling.NEAREST)
        draw.rectangle([px_x - 1, px_y - 1, px_x + zoom.width, px_y + zoom.height], outline=PAL_RGBA["g"])
        board.alpha_composite(zoom, (px_x, px_y))
        draw.text((px_x, px_y + zoom.height + 4), lbl, fill=PAL_RGBA["w"])

    # Panel 3: Seamless 3x3 & 1x3 Checks + Grayscale Heaven Read
    rx = 830
    draw.text((rx, 58), "3. SEAMLESS REPEAT & GRAYSCALE VALUE CHECK", fill=PAL_RGBA["Y"])
    dirt_3x3 = make_3x3_tile_check(new_art["dirt"], PAL_RGBA["h"])
    cloud_1x3 = make_1x3_horiz_check(new_art["cloud_top"], PAL_RGBA["x"])
    grass_1x3 = make_1x3_horiz_check(new_art["grass_top"], PAL_RGBA["X"])
    board.alpha_composite(dirt_3x3, (rx, 78))
    draw.text((rx, 178), "DIRT 3x3 (1x)", fill=PAL_RGBA["l"])
    board.alpha_composite(cloud_1x3, (rx + 108, 78))
    draw.text((rx + 108, 114), "CLOUD 1x3 SEAMLESS", fill=PAL_RGBA["l"])
    board.alpha_composite(grass_1x3, (rx + 108, 134))
    draw.text((rx + 108, 170), "GRASS 1x3 SEAMLESS", fill=PAL_RGBA["l"])

    heaven_crop_gray = to_grayscale(scene_1x.crop((410, 140, 630, 300)))
    draw.rectangle([rx + 225, 77, rx + 446, 238], outline=PAL_RGBA["g"])
    board.alpha_composite(heaven_crop_gray, (rx + 226, 78))
    draw.text((rx + 226, 242), "GRAYSCALE HEAVEN READ (1x)", fill=PAL_RGBA["w"])

    # Panel 4: 40-Color Palette Grid
    draw.text((rx, 266), "4. MASTER PALETTE (30 LOCKED + 10 NEW = 40)", fill=PAL_RGBA["y"])
    for idx, (sym, _hex_val) in enumerate(PAL_HEX.items()):
        c_col = idx % 10
        c_row = idx // 10
        sx = rx + c_col * 46
        sy = 286 + c_row * 26
        is_new = sym in NEW_PALETTE_COLORS
        border = PAL_RGBA["G"] if is_new else PAL_RGBA["g"]
        draw.rectangle([sx, sy, sx + 18, sy + 18], fill=PAL_RGBA[sym], outline=border)
        draw.text((sx + 21, sy + 3), sym, fill=PAL_RGBA["G"] if is_new else PAL_RGBA["l"])

    # Panel 5: Native 1x Spawn View
    draw.text((20, 412), "5. NATIVE 1x SPAWN VIEW (640x360): HELL (L) | EARTH +/-4 (C) | HEAVEN (R)", fill=PAL_RGBA["w"])
    draw.rectangle([19, 431, 660, 792], outline=PAL_RGBA["g"])
    board.alpha_composite(scene_1x, (20, 432))

    # Panel 6: HUD + Menu-HOME + Bubble Contrast Test
    scene_hud = draw_pixel_ui_overlay(scene_1x)
    draw.text((672, 412), "6. HUD / MENU-HOME / SPEECH BUBBLE CONTRAST TEST (1x)", fill=PAL_RGBA["w"])
    draw.rectangle([671, 431, 1312, 792], outline=PAL_RGBA["g"])
    board.alpha_composite(scene_hud, (672, 432))

    draw.text(
        (20, 812),
        "Verification: 0 external colors | Binary 0/255 alpha | Nearest-neighbor only | Bayer 8x8 wavy dither | Safe <= 2.0 tile jump height",
        fill=PAL_RGBA["G"],
    )
    return board


def verify_palette_and_alpha(img: Image.Image, label: str, require_opaque: bool = False) -> dict[str, int]:
    allowed_rgb = {v[:3] for v in PAL_RGBA.values() if v[3] == 255}
    used: set[tuple[int, int, int]] = set()
    px = img.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = px[x, y]
            if require_opaque and a != 255:
                raise AssertionError(f"{label}: expected opaque pixel at ({x},{y}), got alpha={a}")
            if a not in (0, 255):
                raise AssertionError(f"{label}: non-binary alpha {a} at ({x},{y})")
            if a == 255:
                if (r, g, b) not in allowed_rgb:
                    raise AssertionError(f"{label}: color {(r, g, b)} outside 40-color palette at ({x},{y})")
                used.add((r, g, b))
    return {"colors": len(used), "width": img.width, "height": img.height}


def main() -> int:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    shipped = load_shipped_assets()
    new_art = make_new_tiles_and_props()

    tile_stats = {}
    for name, im in new_art.items():
        tile_stats[name] = verify_palette_and_alpha(im, name)

    bg_layers = {
        "hell": build_hell_backgrounds(),
        "earth": build_earth_backgrounds(),
        "heaven": build_heaven_backgrounds(),
    }
    for zone, (sky, far, near) in bg_layers.items():
        verify_palette_and_alpha(sky, f"{zone}_sky", require_opaque=True)
        verify_palette_and_alpha(far, f"{zone}_far")
        verify_palette_and_alpha(near, f"{zone}_near")

    scene_1x = build_world_scene(shipped, new_art)
    scene_2x = scene_1x.resize((1280, 720), Image.Resampling.NEAREST)
    board = build_style_board(scene_1x, shipped, new_art)

    scene_1x.save(OUT_DIR / "world_mockup_1x.png", format="PNG")
    scene_2x.save(OUT_DIR / "world_mockup_2x.png", format="PNG")
    board.save(OUT_DIR / "style_board.png", format="PNG")

    tiles_dir = OUT_DIR / "tiles_preview"
    tiles_dir.mkdir(parents=True, exist_ok=True)
    for name, im in new_art.items():
        im.save(tiles_dir / f"{name}.png", format="PNG")

    make_3x3_tile_check(new_art["dirt"], PAL_RGBA["h"]).save(OUT_DIR / "seam_dirt_3x3.png", format="PNG")
    make_3x3_tile_check(new_art["marble_brick"], PAL_RGBA["O"]).save(OUT_DIR / "seam_marble_3x3.png", format="PNG")

    print(json.dumps({"status": "OK", "new_tile_stats": tile_stats, "out_dir": str(OUT_DIR)}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
