#!/usr/bin/env python3
"""Deterministic Stringstar Fields + Fire Worm + Holy/Dark/Acid PVFX asset packer.

Generates:
1. app/src/main/assets/backgrounds/hell_{sky,far,near}.png (640x360 RGBA)
2. Hell tile indices in app/src/main/assets/tiles/realm_tiles_sheet.png (256x320 RGBA)
3. app/src/main/assets/props/stringstar/{stringstar_props.json, tree_big.png, tree_small.png,
   hanging_stars.png, moss_rock.png, moss_bush.png}
4. app/src/main/assets/hell/actors/{fire_worm.png, hell_actors.json}
5. app/src/main/assets/fx/pvfx/{11 new strips + pvfx_pack.json}
6. art/tmp/stringstar_pack_preview.png (Visual QA sheet)
"""

from __future__ import annotations

import argparse
import json
import pathlib
from typing import Any

from PIL import Image, ImageDraw

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
EXTRACTED = REPO_ROOT / "art" / "tmp" / "gdrive_asset_game" / "extracted"
STRINGSTAR_DIR = EXTRACTED / "stringstar fields"
FIRE_WORM_DIR = EXTRACTED / "Fire Worm" / "Fire Worm" / "Sprites"
HOLY_DIR = EXTRACTED / "Holy VFX 01-02"
DARK_DIR = EXTRACTED / "Dark VFX 01 - 02"
ACID_DIR = EXTRACTED / "Acid VFX 01 - 02" / "Acid VFX 01 - 02"

OUT_BG = REPO_ROOT / "app" / "src" / "main" / "assets" / "backgrounds"
OUT_TILES = REPO_ROOT / "app" / "src" / "main" / "assets" / "tiles"
OUT_PROPS = REPO_ROOT / "app" / "src" / "main" / "assets" / "props" / "stringstar"
OUT_ACTORS = REPO_ROOT / "app" / "src" / "main" / "assets" / "hell" / "actors"
OUT_PVFX = REPO_ROOT / "app" / "src" / "main" / "assets" / "fx" / "pvfx"
PREVIEW_PATH = REPO_ROOT / "art" / "tmp" / "stringstar_pack_preview.png"

# Stringstar color palette (RGBA)
C_ABYSS = (0, 27, 35, 255)         # #001B23
C_INT_BASE = (5, 20, 23, 255)      # #051417 (rich dark-emerald-black interior)
C_INT_MOSS = (14, 38, 37, 255)     # #0E2625 (subtle organic moss flecks)
C_INT_ROOT = (66, 34, 40, 255)     # #422228 (occasional warm coral root specks)
C_EARTH_DARK = (8, 27, 29, 255)    # #081B1D
C_EARTH_MID = (19, 46, 42, 255)    # #132E2A
C_MOSS_DARK = (27, 38, 30, 255)    # #1B261E
C_CREST_DARK = (26, 61, 52, 255)   # #1A3D34 (dark-emerald grass & vine moss)
C_CREST_SAGE = (43, 91, 71, 255)   # #2B5B47 (sage grass & sunlit leaf highlight)
C_MOSS_MID = (42, 62, 51, 255)     # #2A3E33
C_MOSS_HI = (59, 108, 101, 255)    # #3B6C65
C_CORAL_DARK = (47, 38, 38, 255)   # #2F2626
C_CORAL_SHD = (99, 40, 42, 255)    # #63282A
C_CORAL_MID = (114, 60, 60, 255)   # #723C3C
C_CORAL_HI = (161, 65, 74, 255)    # #A1414A
C_LEAF_DARK = (180, 79, 69, 255)   # #B44F45 (warm coral-terracotta leaf dark)
C_LEAF_MID = (220, 122, 89, 255)   # #DC7A59 (warm coral-terracotta leaf mid)
C_LEAF_HI = (240, 164, 116, 255)   # #F0A474 (warm coral-terracotta leaf highlight)
C_PLANK_SHD = (122, 51, 47, 255)   # #7A332F (cantilever plank underside shadow)
C_PLANK_MID = (166, 75, 65, 255)   # #A64B41 (cantilever plank body)
C_PLANK_HI = (223, 126, 88, 255)   # #DF7E58 (cantilever plank top highlight)
C_VINE_RAIL = (19, 43, 43, 255)    # #132B2B (dark vine under-rail & vine loops)
C_AMBER_MID = (203, 112, 83, 255)  # #CB7053
C_AMBER_HI = (218, 169, 130, 255)  # #DAA982
C_AMBER_GLOW = (225, 185, 143, 255)  # #E1B98F
C_ARCH_SHD = (16, 29, 48, 255)     # #101D30 (twilight archway recessed mortar)
C_ARCH_DARK = (23, 41, 66, 255)    # #172942 (twilight-indigo ruined archway base)
C_ARCH_MID = (34, 58, 90, 255)     # #223A5A (twilight-indigo weathered stone)
C_WALL_DARK = (22, 37, 58, 255)    # #16253A
C_WALL_MID = (30, 49, 72, 255)     # #1E3148
C_VIOLET_DARK = (38, 33, 77, 255)  # #26214D
C_VIOLET_MID = (52, 53, 95, 255)   # #34355F
C_SLATE_HI = (64, 88, 111, 255)    # #40586F
C_MIST_SOFT = (54, 82, 122, 86)    # Soft translucent twilight mist
C_MIST_LIGHT = (78, 114, 162, 68)  # Upper mist wisp
C_TRANS = (0, 0, 0, 0)


def build_backgrounds() -> dict[str, tuple[int, int]]:
    """Build 640x360 RGBA parallax layers from Stringstar background_{0,1,2}.png (288x180)."""
    OUT_BG.mkdir(parents=True, exist_ok=True)
    mapping = [
        ("background_0.png", "hell_sky.png"),
        ("background_1.png", "hell_far.png"),
        ("background_2.png", "hell_near.png"),
    ]
    results: dict[str, tuple[int, int]] = {}
    for src_name, dst_name in mapping:
        src = Image.open(STRINGSTAR_DIR / src_name).convert("RGBA")
        # 2x nearest-neighbor: 288x180 -> 576x360
        scaled = src.resize((src.width * 2, src.height * 2), Image.Resampling.NEAREST)
        out = Image.new("RGBA", (640, 360), C_TRANS)
        out.paste(scaled, (0, 0))
        # Wrap horizontally by 64px (640 - 576 = 64) for seamless 640x360 tiling
        out.paste(scaled.crop((0, 0, 64, 360)), (576, 0))
        out_path = OUT_BG / dst_name
        out.save(out_path, format="PNG", optimize=True)
        results[dst_name] = out.size
    return results


# Seamless 16x16 organic interior pattern ('.'=#051417, 'm'=#0E2625 moss fleck, 'r'=#422228 coral root speck)
_INTERIOR_16_PATTERN = (
    "..mm............",
    ".mmm............",
    "................",
    "..........mm....",
    ".........mmm....",
    "..r.............",
    "................",
    "......mmm.......",
    ".....mmmm.......",
    "................",
    "............r...",
    "...........rr...",
    "...mm...........",
    "..mmm...........",
    "................",
    "................",
)


def _make_base_earth_16(_ts: Image.Image) -> Image.Image:
    """Create a seamless 16x16 rich dark-emerald-black (#051417) interior with organic moss & coral root flecks."""
    out = Image.new("RGBA", (16, 16), C_INT_BASE)
    px = out.load()
    for y, row in enumerate(_INTERIOR_16_PATTERN):
        for x, ch in enumerate(row):
            if ch == "m":
                px[x, y] = C_INT_MOSS
            elif ch == "r":
                px[x, y] = C_INT_ROOT
            else:
                px[x, y] = C_INT_BASE
    return out


def _make_obsidian_autotile(
    base16: Image.Image,
    _ts: Image.Image,
    mask: int,
    *,
    opaque_only: bool = False,
) -> Image.Image:
    """Build 32x32 Stringstar ground/autotile cell for 4-bit cardinal mask (N=1,E=2,S=4,W=8)."""
    has_n = (mask & 1) != 0
    has_e = (mask & 2) != 0
    has_s = (mask & 4) != 0
    has_w = (mask & 8) != 0

    tile = base16.copy()
    px = tile.load()

    # Determine organic silhouette bounds in 16x16 (1x) space
    if not has_n:
        if opaque_only:
            top_y = [0] * 16
        else:
            top_y = [0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0]
            if not has_w:
                top_y[0] = 1
                top_y[1] = 0
            if not has_e:
                top_y[15] = 1
                top_y[14] = 0
    else:
        top_y = [0] * 16

    if not has_s and not opaque_only:
        # Sculpted ragged mossy underside (matches horizontally across x=0/15 at y=12; asymmetric organic lobes)
        moss_bot = [12, 12, 13, 13, 12, 11, 12, 13, 13, 12, 11, 12, 12, 13, 12, 12]
        if not has_w:
            moss_bot[0] = 10
            moss_bot[1] = 11
        if not has_e:
            moss_bot[15] = 10
            moss_bot[14] = 11
        # Asymmetric tapered vine tufts & tiny coral root tips (not evenly spaced sticks)
        vine_drops: dict[int, tuple[int, tuple[int, int, int, int]]] = {}
        if has_w:
            vine_drops[2] = (14, C_CREST_DARK)
            vine_drops[3] = (15, C_LEAF_HI)
        else:
            vine_drops[3] = (14, C_CREST_DARK)
            vine_drops[4] = (15, C_LEAF_HI)
        vine_drops[8] = (15, C_CREST_SAGE)
        if has_e:
            vine_drops[13] = (15, C_LEAF_MID)
        else:
            vine_drops[12] = (14, C_LEAF_MID)
        bot_y = [max(moss_bot[x], vine_drops[x][0] if x in vine_drops else moss_bot[x]) for x in range(16)]
    else:
        moss_bot = [15] * 16
        vine_drops = {}
        bot_y = [15] * 16

    # Organic East/West vine cliff profiles (match seamlessly at y=0 and y=15 when stacked vertically)
    if not has_w and not opaque_only:
        left_x = [0, 0, 1, 0, 0, 0, 1, 1, 0, 0, 0, 1, 0, 0, 0, 0]
        if not has_n:
            left_x[0] = 1
        if not has_s:
            left_x[11] = max(left_x[11], 1)
            left_x[12] = max(left_x[12], 2)
    else:
        left_x = [0] * 16

    if not has_e and not opaque_only:
        right_x = [15, 15, 15, 14, 15, 15, 14, 15, 15, 14, 14, 15, 15, 15, 15, 15]
        if not has_n:
            right_x[0] = 14
        if not has_s:
            right_x[11] = min(right_x[11], 14)
            right_x[12] = min(right_x[12], 13)
    else:
        right_x = [15] * 16

    # 1. Carve true alpha outside the organic silhouette
    for y in range(16):
        for x in range(16):
            if y < top_y[x] or y > bot_y[x] or x < left_x[y] or x > right_x[y]:
                px[x, y] = C_TRANS

    # 2. Exposed North grass crest + scattered warm coral-terracotta fallen leaves
    if not has_n:
        # Leaf spots (x, offset_from_top_y, color) — adjusted away from rounded outer corners
        leaf_coords: list[tuple[int, int, tuple[int, int, int, int]]] = [
            (2 if has_w else 3, 0, C_LEAF_MID),
            (3 if has_w else 4, 1, C_LEAF_DARK),
            (7, 0, C_LEAF_HI),
            (8, 0, C_LEAF_MID),
            (8, 1, C_LEAF_DARK),
            (13 if has_e else 12, 0, C_LEAF_MID),
            (14 if has_e else 13, 1, C_LEAF_DARK),
        ]
        leaf_map = {(lx, top_y[lx] + lo): lc for lx, lo, lc in leaf_coords if lx in range(16)}

        for x in range(16):
            ty = top_y[x]
            if x < left_x[ty] or x > right_x[ty]:
                continue
            # Crest thickness varies organically (2-3px)
            crest_depth = 3 if (x % 4 in (1, 2)) else 2
            for dy in range(crest_depth + 1):
                y = ty + dy
                if y > bot_y[x] or x < left_x[y] or x > right_x[y]:
                    continue
                if (x, y) in leaf_map:
                    px[x, y] = leaf_map[(x, y)]
                elif dy == 0:
                    # Top-most grass tuft: sage highlight with dark-emerald variation
                    px[x, y] = C_CREST_SAGE if (x % 3 != 1) else C_CREST_DARK
                elif dy == 1:
                    px[x, y] = C_CREST_DARK if (x % 2 == 0) else C_CREST_SAGE
                elif dy == 2:
                    px[x, y] = C_CREST_DARK if (x % 3 != 0) else C_INT_MOSS
                else:
                    px[x, y] = C_INT_MOSS

    # 3. Exposed West mossy vine cliff wall (lit from top-left)
    if not has_w and not opaque_only:
        for y in range(16):
            lx = left_x[y]
            if y < top_y[lx] or y > moss_bot[lx]:
                continue
            px[lx, y] = C_CREST_SAGE if (y % 4 in (1, 2)) else C_CREST_DARK
            if lx + 1 <= right_x[y]:
                if y in (4, 10):
                    px[lx + 1, y] = C_LEAF_DARK
                elif y % 3 != 0:
                    px[lx + 1, y] = C_CREST_DARK
                else:
                    px[lx + 1, y] = C_INT_MOSS
            if lx + 2 <= right_x[y] and y % 4 in (1, 3):
                px[lx + 2, y] = C_INT_MOSS

    # 4. Exposed East mossy vine cliff wall (cooler shaded side)
    if not has_e and not opaque_only:
        for y in range(16):
            rx = right_x[y]
            if y < top_y[rx] or y > moss_bot[rx]:
                continue
            px[rx, y] = C_CREST_DARK if (y % 3 != 0) else C_INT_MOSS
            if rx - 1 >= left_x[y]:
                if y == 6:
                    px[rx - 1, y] = C_LEAF_DARK
                elif y % 4 == 1:
                    px[rx - 1, y] = C_CREST_DARK
                else:
                    px[rx - 1, y] = C_INT_MOSS
            if rx - 2 >= left_x[y] and y % 5 == 2:
                px[rx - 2, y] = C_INT_MOSS

    # 5. Exposed South ragged mossy underside & dangling vine/root tips
    if not has_s and not opaque_only:
        for x in range(16):
            mb = moss_bot[x]
            if mb < top_y[x] or x < left_x[mb] or x > right_x[mb]:
                continue
            # Rounded mossy lobes along the bottom overhang
            if mb - 2 >= top_y[x] and x >= left_x[mb - 2] and x <= right_x[mb - 2]:
                if px[x, mb - 2] == C_INT_BASE and (x % 3 != 1):
                    px[x, mb - 2] = C_INT_MOSS
            if mb - 1 >= top_y[x] and x >= left_x[mb - 1] and x <= right_x[mb - 1]:
                px[x, mb - 1] = C_CREST_DARK if (x % 3 != 2) else C_INT_MOSS
            px[x, mb] = C_CREST_SAGE if (x in (1, 5, 6, 11)) else C_CREST_DARK

            if x in vine_drops:
                tip_y, tip_col = vine_drops[x]
                for vy in range(mb + 1, tip_y + 1):
                    if vy == tip_y:
                        px[x, vy] = tip_col
                    elif vy == tip_y - 1 and tip_col in (C_LEAF_HI, C_LEAF_DARK):
                        px[x, vy] = C_INT_ROOT
                    else:
                        px[x, vy] = C_CREST_DARK

    # 6. Rounded leafy corner highlights where N/S and E/W meet
    if not has_n and not has_w and not opaque_only:
        px[1, 1] = C_CREST_SAGE
        px[2, 1] = C_CREST_SAGE
        px[1, 2] = C_CREST_DARK
    if not has_n and not has_e and not opaque_only:
        px[14, 1] = C_CREST_SAGE
        px[13, 1] = C_CREST_DARK
        px[14, 2] = C_CREST_DARK
    if not has_s and not has_w and not opaque_only:
        px[1, 11] = C_CREST_DARK
        px[2, 12] = C_CREST_SAGE
    if not has_s and not has_e and not opaque_only:
        px[14, 11] = C_CREST_DARK
        px[13, 11] = C_CREST_DARK

    return tile.resize((32, 32), Image.Resampling.NEAREST)


def _make_obsidian_brick(base16: Image.Image) -> Image.Image:
    """Create 32x32 seamless Stringstar dark-emerald-black subsurface tile (index 2, NO brick gridlines)."""
    return base16.resize((32, 32), Image.Resampling.NEAREST)


def _make_oneway_hell(_ts: Image.Image) -> Image.Image:
    """Create 32x32 Stringstar terracotta-amber cantilever plank with delicate vine loops (index 67)."""
    tile = Image.new("RGBA", (16, 16), C_TRANS)
    px = tile.load()

    # y=0: Flush top terracotta-amber highlight (#DF7E58) with subtle specular & moss touches
    for x in range(16):
        if x in (6, 7):
            px[x, 0] = C_CREST_SAGE
        elif x in (2, 11):
            px[x, 0] = C_LEAF_HI
        else:
            px[x, 0] = C_PLANK_HI

    # y=1..2: Terracotta plank body (#A64B41) with subtle beveled grain & mossy seam
    for x in range(16):
        if x in (5, 13):
            px[x, 1] = C_PLANK_SHD
            px[x, 2] = C_PLANK_SHD
        elif x == 6:
            px[x, 1] = C_CREST_DARK
            px[x, 2] = C_PLANK_MID
        elif x in (1, 9):
            px[x, 1] = C_PLANK_HI
            px[x, 2] = C_PLANK_MID
        else:
            px[x, 1] = C_PLANK_MID
            px[x, 2] = C_PLANK_MID if (x % 3 != 0) else C_PLANK_SHD

    # y=3: Plank underside shadow (#7A332F) + dark vine under-rail prep
    for x in range(16):
        px[x, 3] = C_VINE_RAIL if x in (3, 12) else C_PLANK_SHD

    # y=4: Dark vine under-rail (#132B2B) with emerald moss nodes
    for x in range(16):
        if x in (3, 4, 11, 12):
            px[x, 4] = C_CREST_DARK
        else:
            px[x, 4] = C_VINE_RAIL

    # y=5..11: Delicate hanging vine loops under the cantilever plank (true alpha around loops)
    vine_pixels = [
        # Left delicate vine loop (x=2..5, y=5..10)
        (2, 5, C_VINE_RAIL), (5, 5, C_CREST_DARK),
        (2, 6, C_CREST_DARK), (4, 6, C_VINE_RAIL), (5, 6, C_CREST_SAGE),
        (2, 7, C_VINE_RAIL), (3, 7, C_CREST_DARK), (4, 7, C_VINE_RAIL),
        (3, 8, C_CREST_SAGE), (3, 9, C_CREST_DARK), (3, 10, C_VINE_RAIL),
        # Center tiny leaf drop
        (8, 5, C_CREST_DARK), (8, 6, C_VINE_RAIL),
        # Right delicate vine loop (x=10..13, y=5..10)
        (10, 5, C_CREST_DARK), (13, 5, C_VINE_RAIL),
        (10, 6, C_CREST_SAGE), (11, 6, C_VINE_RAIL), (13, 6, C_CREST_DARK),
        (11, 7, C_VINE_RAIL), (12, 7, C_CREST_DARK), (13, 7, C_VINE_RAIL),
        (12, 8, C_CREST_SAGE), (12, 9, C_CREST_DARK), (12, 10, C_VINE_RAIL),
    ]
    for vx, vy, vc in vine_pixels:
        px[vx, vy] = vc

    return tile.resize((32, 32), Image.Resampling.NEAREST)


def _make_bg_wall() -> Image.Image:
    """Create 32x32 low-contrast twilight-indigo ruined archway stone with subtle mossy ivy (index 9)."""
    tile = Image.new("RGBA", (16, 16), C_ARCH_DARK)
    px = tile.load()
    # Soft ruined stone courses + arched rib shadow (low contrast #101D30 / #172942 / #223A5A)
    for y in range(16):
        for x in range(16):
            if y in (0, 8) and x % 4 != 2:
                px[x, y] = C_ARCH_SHD
            elif (y < 8 and x in (0, 15) and y != 4) or (y >= 8 and x in (7, 8) and y != 12):
                px[x, y] = C_ARCH_SHD
            elif y in (1, 9) and x not in (0, 7, 8, 15):
                # Subtle top-left bevel on weathered stone blocks
                px[x, y] = C_ARCH_MID
            elif (x in (2, 3, 10, 11) and y in (2, 3, 4, 10, 11, 12)):
                px[x, y] = C_ARCH_MID if (x + y) % 2 == 0 else C_ARCH_DARK
            else:
                px[x, y] = C_ARCH_DARK

    # Subtle mossy ivy tendrils draping gently down the stone joints
    ivy_pts = [
        (1, 1, C_INT_MOSS), (2, 1, C_CREST_DARK), (3, 1, C_INT_MOSS),
        (2, 2, C_CREST_DARK), (2, 3, C_INT_MOSS), (3, 3, C_CREST_DARK), (3, 4, C_INT_MOSS),
        (12, 1, C_INT_MOSS), (13, 1, C_CREST_DARK), (13, 2, C_INT_MOSS),
        (13, 3, C_CREST_DARK), (14, 2, C_INT_MOSS),
        (6, 9, C_INT_MOSS), (7, 9, C_CREST_DARK), (7, 10, C_INT_MOSS),
        (8, 10, C_CREST_DARK), (8, 11, C_INT_MOSS),
        (14, 9, C_INT_MOSS), (15, 9, C_CREST_DARK), (15, 10, C_INT_MOSS),
    ]
    for mx, my, mc in ivy_pts:
        px[mx, my] = mc
    return tile.resize((32, 32), Image.Resampling.NEAREST)


def _make_booth_trim(_ts: Image.Image) -> Image.Image:
    """Create 32x32 crisp purple-indigo mossy stone & glowing coral meadow flowers, bottom-aligned at y=32 (index 11)."""
    tile = Image.new("RGBA", (16, 16), C_TRANS)
    px = tile.load()

    # Left/center sculpted purple-indigo mossy stone (x=1..9, y=8..15)
    stone_rows = [
        (8,  [(4, C_SLATE_HI), (5, C_SLATE_HI), (6, C_VIOLET_MID)]),
        (9,  [(3, C_SLATE_HI), (4, C_VIOLET_MID), (5, C_VIOLET_MID), (6, C_VIOLET_DARK), (7, C_CREST_DARK)]),
        (10, [(2, C_CREST_SAGE), (3, C_VIOLET_MID), (4, C_VIOLET_MID), (5, C_VIOLET_DARK), (6, C_VIOLET_DARK), (7, C_CREST_SAGE), (8, C_CREST_DARK)]),
        (11, [(2, C_CREST_DARK), (3, C_VIOLET_MID), (4, C_VIOLET_DARK), (5, C_VIOLET_DARK), (6, C_INT_MOSS), (7, C_VIOLET_MID), (8, C_VIOLET_DARK)]),
        (12, [(1, C_CREST_SAGE), (2, C_CREST_DARK), (3, C_VIOLET_DARK), (4, C_VIOLET_DARK), (5, C_CREST_DARK), (6, C_VIOLET_DARK), (7, C_VIOLET_DARK), (8, C_CREST_DARK), (9, C_INT_MOSS)]),
        (13, [(1, C_CREST_DARK), (2, C_INT_MOSS), (3, C_CREST_DARK), (4, C_VIOLET_DARK), (5, C_CREST_SAGE), (6, C_CREST_DARK), (7, C_VIOLET_DARK), (8, C_INT_MOSS), (9, C_CREST_DARK)]),
        (14, [(1, C_INT_MOSS), (2, C_CREST_DARK), (3, C_CREST_SAGE), (4, C_CREST_DARK), (5, C_INT_MOSS), (6, C_CREST_DARK), (7, C_CREST_DARK), (8, C_INT_MOSS), (9, C_INT_BASE)]),
        (15, [(1, C_INT_BASE), (2, C_INT_MOSS), (3, C_CREST_DARK), (4, C_INT_MOSS), (5, C_INT_BASE), (6, C_CREST_DARK), (7, C_INT_MOSS), (8, C_INT_BASE), (9, C_INT_BASE)]),
    ]
    for sy, cols in stone_rows:
        for sx, sc in cols:
            px[sx, sy] = sc

    # Right glowing coral meadow flowers rising from mossy tuft (x=10..14, y=6..15)
    flower_pts = [
        # Tall main bloom
        (12, 6, C_LEAF_HI), (13, 6, C_LEAF_MID),
        (11, 7, C_LEAF_MID), (12, 7, C_LEAF_HI), (13, 7, C_LEAF_DARK),
        (12, 8, C_LEAF_DARK),
        (12, 9, C_CREST_SAGE),
        (12, 10, C_CREST_DARK), (11, 10, C_CREST_SAGE),
        # Smaller side coral bud
        (14, 9, C_LEAF_HI), (14, 10, C_LEAF_DARK),
        (13, 11, C_CREST_SAGE), (14, 11, C_CREST_DARK),
        # Lower stems & mossy base flush at y=15
        (12, 11, C_CREST_DARK),
        (11, 12, C_CREST_SAGE), (12, 12, C_CREST_DARK), (13, 12, C_CREST_DARK),
        (10, 13, C_CREST_DARK), (11, 13, C_CREST_DARK), (12, 13, C_INT_MOSS), (13, 13, C_CREST_SAGE),
        (10, 14, C_INT_MOSS), (11, 14, C_CREST_DARK), (12, 14, C_CREST_DARK), (13, 14, C_INT_MOSS), (14, 14, C_CREST_DARK),
        (10, 15, C_INT_BASE), (11, 15, C_INT_MOSS), (12, 15, C_INT_BASE), (13, 15, C_INT_MOSS), (14, 15, C_INT_BASE),
    ]
    for fx, fy, fc in flower_pts:
        px[fx, fy] = fc

    return tile.resize((32, 32), Image.Resampling.NEAREST)


def _make_hazard_pit_frames() -> tuple[list[Image.Image], Image.Image]:
    """Build 4 animated swaying glowing coral-red meadow reeds + twilight mist (3..6) & lava_deep (7)."""
    frames: list[Image.Image] = []
    # (base_x, top_y, is_coral, phase_offset)
    stalks = [
        (1, 6, False, 0),
        (3, 4, True, 1),
        (5, 7, False, 2),
        (7, 3, True, 3),
        (9, 6, False, 0),
        (11, 4, True, 1),
        (13, 6, False, 2),
        (15, 5, True, 3),
    ]
    for f_idx in range(4):
        t = Image.new("RGBA", (16, 16), C_TRANS)
        px = t.load()

        # Organic drifting twilight mist wisps (no rectangular horizontal band; wraps seamlessly)
        mist_shift = f_idx * 2
        wisp_rows = [
            (6, (1, 2, 9, 10), C_MIST_LIGHT),
            (7, (0, 1, 2, 3, 8, 9, 10, 11), C_MIST_LIGHT),
            (8, (2, 3, 4, 5, 11, 12, 13, 14), C_MIST_SOFT),
            (9, (0, 1, 4, 5, 6, 7, 13, 14, 15), C_MIST_SOFT),
            (10, (1, 2, 3, 6, 7, 8, 9, 12, 13, 14), C_MIST_SOFT),
            (11, (0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15), C_MIST_SOFT),
        ]
        for my, cols, mcol in wisp_rows:
            for ox in cols:
                px[(ox + mist_shift) % 16, my] = mcol

        # Rising glowing twilight pollen specks (above/between reeds)
        mote_a_x = (4 + f_idx) % 16
        mote_b_x = (12 - f_idx) % 16
        px[mote_a_x, 2 + (f_idx % 2)] = (240, 164, 116, 190)
        px[mote_b_x, 3 - (f_idx % 2)] = (255, 229, 143, 180)

        # Dark mossy pit bed (y=12..15) connecting seamlessly to adjacent obsidian & lava_deep
        for y in range(12, 16):
            for x in range(16):
                if y == 12:
                    px[x, y] = C_CREST_DARK if x % 2 == 0 else C_INT_MOSS
                elif y == 13:
                    px[x, y] = C_INT_ROOT if x % 3 == 1 else C_INT_MOSS
                elif y == 14:
                    px[x, y] = C_INT_ROOT if (x + f_idx) % 5 == 0 else C_INT_BASE
                else:
                    px[x, y] = C_INT_BASE if (x + y) % 4 != 0 else C_INT_MOSS

        # Swaying glowing coral-red & emerald meadow reeds (100% opaque pixels)
        for sx, top_y, is_coral, ph in stalks:
            sway = 1 if ((f_idx + ph) % 4 in (1, 2)) else 0
            tip_x = max(0, min(15, sx + sway))
            for y in range(top_y, 13):
                cx = tip_x if y < top_y + 3 else sx
                if is_coral:
                    if y == top_y:
                        px[cx, y] = C_LEAF_HI if ((f_idx + ph) % 2 == 0) else C_LEAF_MID
                    elif y == top_y + 1:
                        px[cx, y] = C_LEAF_MID
                        if cx + 1 < 16:
                            px[cx + 1, y] = C_LEAF_DARK
                    elif y <= top_y + 3:
                        px[cx, y] = C_LEAF_DARK
                        if cx + 1 < 16 and y == top_y + 2:
                            px[cx + 1, y] = C_CORAL_SHD
                    else:
                        px[cx, y] = C_CORAL_SHD if y % 2 == 0 else C_INT_ROOT
                else:
                    if y == top_y:
                        px[cx, y] = C_CREST_SAGE if ((f_idx + ph) % 4 == 0) else C_CREST_DARK
                    elif y <= top_y + 3:
                        px[cx, y] = C_CREST_SAGE if y == top_y + 1 else C_CREST_DARK
                    else:
                        px[cx, y] = C_CREST_DARK if y % 2 == 0 else C_INT_MOSS
                if y == 11 and sx > 0:
                    px[sx - 1, y] = C_INT_ROOT if is_coral else C_CREST_DARK

        frames.append(t.resize((32, 32), Image.Resampling.NEAREST))

    # lava_deep (index 7): opaque dark abyssal bed with organic moss & glowing coral root embers
    deep = Image.new("RGBA", (16, 16), C_INT_BASE)
    dpx = deep.load()
    for y in range(16):
        for x in range(16):
            if (x, y) in ((2, 3), (3, 4), (4, 4), (10, 2), (11, 3), (6, 10), (7, 11), (13, 12), (14, 13)):
                dpx[x, y] = C_INT_ROOT
            elif (x, y) in ((3, 3), (11, 2), (7, 10), (14, 12)):
                dpx[x, y] = C_LEAF_DARK
            elif (x, y) in ((3, 2), (14, 11)):
                dpx[x, y] = C_LEAF_MID
            elif (x * 3 + y * 7) % 9 == 0:
                dpx[x, y] = C_INT_MOSS
            else:
                dpx[x, y] = C_INT_BASE
    return frames, deep.resize((32, 32), Image.Resampling.NEAREST)


def update_hell_tiles() -> dict[str, Any]:
    """Update ONLY Hell tile indices in realm_tiles_sheet.png; verify all other tiles unchanged."""
    ts = Image.open(STRINGSTAR_DIR / "tileset.png").convert("RGBA")
    sheet_path = OUT_TILES / "realm_tiles_sheet.png"
    orig = Image.open(sheet_path).convert("RGBA")
    updated = orig.copy()

    base16 = _make_base_earth_16(ts)
    lava_frames, lava_deep = _make_hazard_pit_frames()

    replacements: dict[int, Image.Image] = {
        1: _make_obsidian_autotile(base16, ts, mask=14, opaque_only=True),   # obsidian_top (alpha: false)
        2: _make_obsidian_brick(base16),                                      # obsidian_brick (alpha: false)
        3: lava_frames[0],
        4: lava_frames[1],
        5: lava_frames[2],
        6: lava_frames[3],
        7: lava_deep,
        9: _make_bg_wall(),
        11: _make_booth_trim(ts),
        67: _make_oneway_hell(ts),
    }
    for mask in range(16):
        replacements[12 + mask] = _make_obsidian_autotile(base16, ts, mask=mask)

    for idx, tile_img in replacements.items():
        assert tile_img.size == (32, 32), f"Tile {idx} size mismatch: {tile_img.size}"
        row, col = divmod(idx, 8)
        updated.paste(tile_img, (col * 32, row * 32))

    # Strict guard: verify all non-Hell tile cells are byte-for-byte identical to original
    for idx in range(80):
        if idx in replacements:
            continue
        row, col = divmod(idx, 8)
        box = (col * 32, row * 32, (col + 1) * 32, (row + 1) * 32)
        assert list(orig.crop(box).get_flattened_data()) == list(updated.crop(box).get_flattened_data()), (
            f"Non-Hell tile index {idx} was modified!"
        )

    updated.save(sheet_path, format="PNG", optimize=True)
    return {"sheetSize": updated.size, "updatedIndices": sorted(replacements.keys())}


def _scale_2x_clean(img: Image.Image) -> Image.Image:
    bb = img.getbbox()
    assert bb is not None, "Empty prop crop!"
    trimmed = img.crop(bb)
    return trimmed.resize((trimmed.width * 2, trimmed.height * 2), Image.Resampling.NEAREST)


def build_stringstar_props() -> dict[str, Any]:
    """Extract 5 clean 2x nearest-neighbor Stringstar props and write stringstar_props.json."""
    OUT_PROPS.mkdir(parents=True, exist_ok=True)
    ts = Image.open(STRINGSTAR_DIR / "tileset.png").convert("RGBA")

    # 1. tree_big (175..288, 12..144) -> clean tree silhouette + root mound ending at y=144
    tree_big_1x = ts.crop((175, 12, 288, 144)).copy()
    # Clear the stray ground grass pixels at left root tip x=0..1 if disconnected
    tree_big = _scale_2x_clean(tree_big_1x)

    # 2. tree_small (0..64, 81..144) -> y=80 is blank separator row; clear stray grass dots right of trunk
    tree_small_1x = ts.crop((0, 81, 64, 144)).copy()
    ts_px = tree_small_1x.load()
    # Clear disconnected grass tufts far from tree_small trunk (x>=44 at y>=58 in crop, i.e. y>=139)
    for y in range(58, 63):
        for x in range(44, 64):
            ts_px[x, y] = C_TRANS
    for y in range(58, 63):
        for x in range(0, 10):
            ts_px[x, y] = C_TRANS
    tree_small = _scale_2x_clean(tree_small_1x)

    # 3. hanging_stars (0..46, 32..79) -> exclude ground wildflowers (0..34, 61..79) & stray ceiling tile (16..32, 47..56)
    hanging_1x = ts.crop((0, 32, 46, 79)).copy()
    hpx = hanging_1x.load()
    for y in range(29, 47):  # y=61..79 in tileset
        for x in range(0, 34):
            hpx[x, y] = C_TRANS
    for y in range(15, 24):  # y=47..56 in tileset
        for x in range(16, 32):
            hpx[x, y] = C_TRANS
    hanging_stars = _scale_2x_clean(hanging_1x)

    # 4. moss_rock (48..80, 59..80) -> ends cleanly before floating platform at x=80
    moss_rock = _scale_2x_clean(ts.crop((48, 59, 80, 80)))

    # 5. moss_bush (116..157, 92..112) -> excludes stray grass dots at x<116
    moss_bush = _scale_2x_clean(ts.crop((116, 92, 157, 112)))

    specs = [
        ("tree_big", tree_big, "bottom"),
        ("tree_small", tree_small, "bottom"),
        ("hanging_stars", hanging_stars, "top"),
        ("moss_rock", moss_rock, "bottom"),
        ("moss_bush", moss_bush, "bottom"),
    ]
    props_meta: dict[str, dict[str, Any]] = {}
    for name, img, anchor_mode in specs:
        filename = f"{name}.png"
        img.save(OUT_PROPS / filename, format="PNG", optimize=True)
        w, h = img.size
        props_meta[name] = {
            "image": filename,
            "width": w,
            "height": h,
            "anchorX": w // 2,
            "anchorY": 0 if anchor_mode == "top" else h,
        }

    manifest = {
        "schemaVersion": 1,
        "props": props_meta,
    }
    (OUT_PROPS / "stringstar_props.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return props_meta


def build_fire_worm_actor() -> dict[str, Any]:
    """Pack Fire Worm Idle/Walk/Attack/Get Hit/Death into 1440x450 RGBA & register in hell_actors.json."""
    OUT_ACTORS.mkdir(parents=True, exist_ok=True)
    worm_dir = FIRE_WORM_DIR / "Worm"
    clips_spec = [
        ("idle", "Idle.png", 9, 10.0, True),
        ("walk", "Walk.png", 9, 11.0, True),
        ("attack", "Attack.png", 16, 15.0, False),
        ("hurt", "Get Hit.png", 3, 12.0, False),
        ("death", "Death.png", 8, 11.0, False),
    ]

    fw, fh = 90, 90
    sheet = Image.new("RGBA", (16 * fw, len(clips_spec) * fh), C_TRANS)
    anims_meta: dict[str, dict[str, Any]] = {}
    idle_bottoms: list[int] = []

    for row_idx, (clip_name, filename, expected_count, fps, loop) in enumerate(clips_spec):
        src = Image.open(worm_dir / filename).convert("RGBA")
        actual_count = src.width // fw
        assert actual_count == expected_count and src.height == fh, (
            f"{filename}: expected {expected_count}x90, got {src.size}"
        )
        for col_idx in range(expected_count):
            frame = src.crop((col_idx * fw, 0, (col_idx + 1) * fw, fh))
            bb = frame.getbbox()
            if clip_name == "idle" and bb is not None:
                idle_bottoms.append(bb[3])
            sheet.paste(frame, (col_idx * fw, row_idx * fh))
        anims_meta[clip_name] = {
            "row": row_idx,
            "frameCount": expected_count,
            "fps": fps,
            "loop": loop,
        }

    foot_y = max(idle_bottoms)
    out_png = OUT_ACTORS / "fire_worm.png"
    sheet.save(out_png, format="PNG", optimize=True)

    actors_json_path = OUT_ACTORS / "hell_actors.json"
    actors_manifest = json.loads(actors_json_path.read_text(encoding="utf-8"))
    actors_manifest["actors"]["fire_worm"] = {
        "image": "fire_worm.png",
        "frameWidth": fw,
        "frameHeight": fh,
        "footY": foot_y,
        "animations": anims_meta,
    }
    actors_json_path.write_text(json.dumps(actors_manifest, indent=2) + "\n", encoding="utf-8")
    return {"size": sheet.size, "footY": foot_y, "meta": actors_manifest["actors"]["fire_worm"]}


def _slice_horizontal(path: pathlib.Path, fw: int, fh: int, count: int, row: int = 0) -> list[Image.Image]:
    sh = Image.open(path).convert("RGBA")
    return [sh.crop((c * fw, row * fh, (c + 1) * fw, (row + 1) * fh)) for c in range(count)]


def _slice_vertical(path: pathlib.Path, fw: int, fh: int, count: int) -> list[Image.Image]:
    sh = Image.open(path).convert("RGBA")
    assert sh.width == fw and sh.height == fh * count, f"{path}: expected {fw}x{fh*count}, got {sh.size}"
    return [sh.crop((0, r * fh, fw, (r + 1) * fh)) for r in range(count)]


def _save_strip(effect_id: str, frames: list[Image.Image], fw: int, fh: int, fps: float) -> dict[str, Any]:
    strip = Image.new("RGBA", (fw * len(frames), fh), C_TRANS)
    for idx, fr in enumerate(frames):
        assert fr.size == (fw, fh)
        strip.paste(fr, (idx * fw, 0))
    filename = f"{effect_id}.png"
    strip.save(OUT_PVFX / filename, format="PNG", optimize=True)
    return {
        "image": filename,
        "frameWidth": fw,
        "frameHeight": fh,
        "frameCount": len(frames),
        "fps": fps,
    }


def build_new_pvfx() -> dict[str, Any]:
    """Pack 11 new PVFX strips into app/src/main/assets/fx/pvfx/ and register in pvfx_pack.json."""
    OUT_PVFX.mkdir(parents=True, exist_ok=True)
    pvfx_json_path = OUT_PVFX / "pvfx_pack.json"
    manifest = json.loads(pvfx_json_path.read_text(encoding="utf-8"))
    effects: dict[str, Any] = manifest["effects"]

    # Verify Dark VFX 1 row 1 exact non-empty frames
    dark1_path = DARK_DIR / "Dark VFX 1" / "Dark VFX 1 (40x32).png"
    dark1_row1_all = _slice_horizontal(dark1_path, 40, 32, 10, row=1)
    dark1_row1_non_empty = [fr for fr in dark1_row1_all if fr.getbbox() is not None]

    new_specs: list[tuple[str, list[Image.Image], int, int, float]] = [
        ("fire_worm_fireball", _slice_horizontal(FIRE_WORM_DIR / "Fire Ball" / "Move.png", 46, 46, 6), 46, 46, 14.0),
        ("fire_worm_explosion", _slice_horizontal(FIRE_WORM_DIR / "Fire Ball" / "Explosion.png", 46, 46, 7), 46, 46, 16.0),
        ("holy_vfx_01_beam", _slice_horizontal(HOLY_DIR / "Holy VFX 01" / "Holy VFX 01 Repeatable.png", 32, 32, 8), 32, 32, 16.0),
        ("holy_vfx_01_impact", _slice_horizontal(HOLY_DIR / "Holy VFX 01" / "Holy VFX 01 Impact.png", 32, 32, 7), 32, 32, 16.0),
        ("holy_vfx_02_pillar", _slice_horizontal(HOLY_DIR / "Holy VFX 02" / "Holy VFX 02.png", 48, 48, 16), 48, 48, 16.0),
        ("dark_vfx_01_bolt", _slice_horizontal(dark1_path, 40, 32, 10, row=0), 40, 32, 16.0),
        ("dark_vfx_01_impact", dark1_row1_non_empty, 40, 32, 16.0),
        ("dark_vfx_02_phantom", _slice_horizontal(DARK_DIR / "Dark VFX 2" / "Dark VFX 2 (48x64).png", 48, 64, 16), 48, 64, 15.0),
        ("acid_vfx_01_burst", _slice_horizontal(ACID_DIR / "Acid VFX 1" / "Acid VFX 01.png", 32, 32, 16), 32, 32, 15.0),
        ("acid_vfx_02_stream", _slice_vertical(ACID_DIR / "Acid VFX 2" / "Acid VFX 02Repeatable.png", 56, 32, 12), 56, 32, 16.0),
        ("acid_vfx_02_end", _slice_vertical(ACID_DIR / "Acid VFX 2" / "Acid VFX 02Ending.png", 56, 32, 6), 56, 32, 15.0),
    ]

    packed_new: dict[str, Any] = {}
    for eid, frames, fw, fh, fps in new_specs:
        meta = _save_strip(eid, frames, fw, fh, fps)
        effects[eid] = meta
        packed_new[eid] = meta

    manifest["effects"] = effects
    pvfx_json_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return {"totalEffects": len(effects), "newEffects": packed_new}


def build_preview_qa_sheet(
    props_meta: dict[str, Any],
    worm_info: dict[str, Any],
    pvfx_info: dict[str, Any],
) -> tuple[int, int]:
    """Generate art/tmp/stringstar_pack_preview.png visual QA sheet."""
    W, H = 1280, 1030
    canvas = Image.new("RGBA", (W, H), (16, 18, 28, 255))
    draw = ImageDraw.Draw(canvas)

    def box(x: int, y: int, w: int, h: int, title: str) -> None:
        draw.rectangle([x, y, x + w - 1, y + h - 1], fill=(22, 26, 40, 255), outline=(78, 108, 148, 255), width=1)
        draw.text((x + 6, y + 4), title, fill=(235, 215, 145, 255))

    # 1. Top-left: Parallax backgrounds (sky, far, near, composite)
    box(10, 10, 620, 220, "1. STRINGSTAR PARALLAX BACKGROUNDS (640x360) + COMPOSITE")
    sky = Image.open(OUT_BG / "hell_sky.png").convert("RGBA")
    far = Image.open(OUT_BG / "hell_far.png").convert("RGBA")
    near = Image.open(OUT_BG / "hell_near.png").convert("RGBA")
    comp = sky.copy()
    comp.alpha_composite(far)
    comp.alpha_composite(near)
    for i, (lbl, im) in enumerate([("sky", sky), ("far", far), ("near", near), ("comp", comp)]):
        thumb = im.resize((144, 81), Image.Resampling.NEAREST)
        tx = 20 + i * 150
        ty = 34
        # Checkerboard behind alpha layers
        for cy in range(0, 81, 9):
            for cx in range(0, 144, 9):
                c = (48, 52, 68, 255) if ((cx // 9 + cy // 9) % 2 == 0) else (36, 40, 54, 255)
                draw.rectangle([tx + cx, ty + cy, min(tx + 143, tx + cx + 8), min(ty + 80, ty + cy + 8)], fill=c)
        canvas.alpha_composite(thumb, (tx, ty))
        draw.text((tx, ty + 84), lbl, fill=(180, 200, 220, 255))

    # Seam zoom check (x=544..640 + 0..32 wrapped)
    seam_strip = Image.new("RGBA", (128, 72), C_TRANS)
    seam_strip.paste(comp.crop((544, 240, 640, 312)), (0, 0))
    seam_strip.paste(comp.crop((0, 240, 32, 312)), (96, 0))
    canvas.alpha_composite(seam_strip.resize((256, 72), Image.Resampling.NEAREST), (20, 140))
    draw.line([(20 + 192, 140), (20 + 192, 212)], fill=(255, 110, 110, 255), width=1)
    draw.text((284, 150), "Wrap Seam Check (x=576->640->0)\nRed line = 640px wrap boundary", fill=(180, 200, 220, 255))

    # 2. Top-right: Hell tileset region + mini mockup scene
    box(640, 10, 630, 360, "2. REALM TILES SHEET (HELL INDICES) + SAMPLE IN-GAME SCENE")
    sheet = Image.open(OUT_TILES / "realm_tiles_sheet.png").convert("RGBA")
    # Show top 4 rows (indices 0..31) + oneway_hell (67)
    hell_region = sheet.crop((0, 0, 256, 128))
    canvas.alpha_composite(hell_region.resize((320, 160), Image.Resampling.NEAREST), (652, 34))
    oneway = sheet.crop((3 * 32, 8 * 32, 4 * 32, 9 * 32))
    canvas.alpha_composite(oneway.resize((64, 64), Image.Resampling.NEAREST), (984, 34))
    draw.text((984, 102), "67:oneway", fill=(180, 200, 220, 255))

    # Mini scene preview (300x160) using comp + hell tiles + props + fire_worm
    scene = comp.crop((120, 140, 420, 300)).copy()
    def put_tile(idx: int, gx: int, gy: int) -> None:
        r, c = divmod(idx, 8)
        t = sheet.crop((c * 32, r * 32, (c + 1) * 32, (r + 1) * 32))
        scene.alpha_composite(t, (gx * 32, gy * 32))

    # Build a small terrain with autotiles, pit, bg_wall, oneway_hell
    for gx in range(3):
        put_tile(9, gx, 2)
    put_tile(14, 0, 3)  # N=0,E=1,S=0,W=0 -> wait mask 2+4=6 (E+S)
    put_tile(18, 0, 3)  # mask 6 (E+S)
    put_tile(26, 1, 3)  # mask 14 (E+S+W)
    put_tile(24, 2, 3)  # mask 12 (S+W)
    put_tile(13, 0, 4)
    put_tile(27, 1, 4)
    put_tile(21, 2, 4)
    for gx in range(3, 5):
        put_tile(3 + (gx % 4), gx, 3)
        put_tile(7, gx, 4)
    put_tile(18, 5, 3)
    put_tile(26, 6, 3)
    put_tile(26, 7, 3)
    put_tile(24, 8, 3)
    put_tile(67, 3, 1)
    put_tile(67, 4, 1)
    put_tile(11, 6, 2)

    # Paste tree_small + fire_worm onto scene
    tsm = Image.open(OUT_PROPS / "tree_small.png").convert("RGBA")
    scene.alpha_composite(tsm.resize((tsm.width // 2, tsm.height // 2), Image.Resampling.NEAREST), (210, 96 - tsm.height // 2))
    fw_sheet = Image.open(OUT_ACTORS / "fire_worm.png").convert("RGBA")
    fw0 = fw_sheet.crop((0, 0, 90, 90))
    scene.alpha_composite(fw0, (16, 96 - 58))
    canvas.alpha_composite(scene, (960, 198))
    canvas.alpha_composite(scene.resize((300, 150), Image.Resampling.NEAREST), (652, 206))
    draw.text((652, 358), "Sample Hell Scene (tiles + pit + oneway + tree + Fire Worm)", fill=(180, 200, 220, 255))

    # 3. Middle-left: 5 Stringstar Props
    box(10, 240, 620, 320, "3. STRINGSTAR PROPS (2x NEAREST) + ANCHOR CROSSHAIRS")
    px_cur = 20
    for pname in ["tree_big", "tree_small", "hanging_stars", "moss_rock", "moss_bush"]:
        meta = props_meta[pname]
        pim = Image.open(OUT_PROPS / meta["image"]).convert("RGBA")
        # Scale down only tree_big in preview if > 240px tall so all 5 fit cleanly
        scale = 0.85 if pim.height > 220 else 1.0
        dw, dh = int(pim.width * scale), int(pim.height * scale)
        disp = pim.resize((dw, dh), Image.Resampling.NEAREST) if scale != 1.0 else pim
        py_pos = 270 if pname == "hanging_stars" else (510 - dh)
        # Checker box
        draw.rectangle([px_cur, py_pos, px_cur + dw - 1, py_pos + dh - 1], outline=(55, 70, 95, 255))
        canvas.alpha_composite(disp, (px_cur, py_pos))
        ax = px_cur + int(meta["anchorX"] * scale)
        ay = py_pos + int(meta["anchorY"] * scale)
        draw.line([(ax - 6, ay), (ax + 6, ay)], fill=(255, 80, 120, 255), width=2)
        draw.line([(ax, ay - 6), (ax, ay + 6)], fill=(255, 80, 120, 255), width=2)
        draw.text((px_cur, 520), f"{pname}\n{meta['width']}x{meta['height']}", fill=(190, 210, 230, 255))
        px_cur += dw + 18

    # 4. Middle-right: Fire Worm rows & footY line
    box(640, 380, 630, 260, f"4. FIRE WORM (1440x450, 90x90, footY={worm_info['footY']})")
    row_labels = [("idle", 0), ("walk", 1), ("attack", 2), ("hurt", 3), ("death", 4)]
    for idx, (rname, r) in enumerate(row_labels):
        y_off = 408 + idx * 45
        draw.text((650, y_off + 12), rname, fill=(200, 220, 240, 255))
        cnt = worm_info["meta"]["animations"][rname]["frameCount"]
        sample_cols = [0, min(cnt - 1, 2), min(cnt - 1, cnt // 2), cnt - 1]
        for j, c in enumerate(sample_cols):
            fr = fw_sheet.crop((c * 90, r * 90, (c + 1) * 90, (r + 1) * 90))
            fr_half = fr.resize((45, 45), Image.Resampling.NEAREST)
            fx = 710 + j * 55
            canvas.alpha_composite(fr_half, (fx, y_off))
            fy_line = y_off + (worm_info["footY"] // 2)
            draw.line([(fx, fy_line), (fx + 45, fy_line)], fill=(255, 90, 90, 180), width=1)
        # Also show full-size 1x attack peak frame on right
        if r == 2:
            atk_peak = fw_sheet.crop((10 * 90, 2 * 90, 11 * 90, 3 * 90))
            canvas.alpha_composite(atk_peak, (960, 420))
            draw.line([(960, 420 + worm_info["footY"]), (1050, 420 + worm_info["footY"])], fill=(255, 90, 90, 255), width=1)
            draw.text((960, 515), "1x Attack Peak (footY=58)", fill=(200, 220, 240, 255))

    # 5. Bottom: All 11 new PVFX strips
    box(10, 650, 1260, 370, f"5. NEW PVFX STRIPS (11 effects; pvfx_pack.json total={pvfx_info['totalEffects']})")
    eids = list(pvfx_info["newEffects"].keys())
    for i, eid in enumerate(eids):
        col, row = divmod(i, 4)
        bx = 20 + col * 310
        by = 680 + row * 88
        meta = pvfx_info["newEffects"][eid]
        strip = Image.open(OUT_PVFX / meta["image"]).convert("RGBA")
        fw, fh = meta["frameWidth"], meta["frameHeight"]
        fc = meta["frameCount"]
        draw.text((bx, by), f"{eid} ({fw}x{fh} x{fc} @ {meta['fps']}fps)", fill=(220, 230, 245, 255))
        sample_indices = [0, fc // 3, (2 * fc) // 3, fc - 1]
        for j, fi in enumerate(sample_indices):
            fr = strip.crop((fi * fw, 0, (fi + 1) * fw, fh))
            scale = min(56.0 / fw, 56.0 / fh)
            dw = max(1, int(round(fw * scale)))
            dh = max(1, int(round(fh * scale)))
            fr_s = fr.resize((dw, dh), Image.Resampling.NEAREST)
            canvas.alpha_composite(fr_s, (bx + j * 64, by + 18))

    PREVIEW_PATH.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(PREVIEW_PATH, format="PNG", optimize=True)
    return canvas.size


CREATIVE_TILES_QA_PATH = REPO_ROOT / "art" / "tmp" / "stringstar_creative_tiles_qa.png"


def build_creative_tiles_qa() -> tuple[int, int]:
    """Render art/tmp/stringstar_creative_tiles_qa.png testing 2-tile floating island, cantilever, hill & reed pit."""
    sheet = Image.open(OUT_TILES / "realm_tiles_sheet.png").convert("RGBA")
    sky = Image.open(OUT_BG / "hell_sky.png").convert("RGBA")
    far = Image.open(OUT_BG / "hell_far.png").convert("RGBA")
    near = Image.open(OUT_BG / "hell_near.png").convert("RGBA")

    W, H = 1200, 830
    canvas = Image.new("RGBA", (W, H), (14, 18, 28, 255))
    draw = ImageDraw.Draw(canvas)

    def tile_at(idx: int) -> Image.Image:
        r, c = divmod(idx, 8)
        return sheet.crop((c * 32, r * 32, (c + 1) * 32, (r + 1) * 32))

    # ── 1. Composite World Test (640x320 scaled 1.5x -> 960x480? Use integer 1x or 2x: 640x288 at 1x + 512x256 zoomed!)
    draw.text((16, 10), "1. COMPOSITE TEST: 2-TILE FLOATING SKY-ISLAND (AUTOTILES 12..27) + CANTILEVER (67) + STEPPED HILL + REED PIT (3..6)", fill=(240, 195, 130, 255))
    comp_w, comp_h = 640, 320
    scene = Image.new("RGBA", (comp_w, comp_h), C_TRANS)
    scene.alpha_composite(sky.crop((0, 40, 640, 360)))
    scene.alpha_composite(far.crop((0, 40, 640, 360)))
    scene.alpha_composite(near.crop((0, 40, 640, 360)))

    # Build a 20x10 tile map (640x320) using real cardinal 4-bit autotile logic
    gw, gh = 20, 10
    fg = [[None for _ in range(gw)] for _ in range(gh)]
    bg = [[None for _ in range(gw)] for _ in range(gh)]

    # Ground + stepped cliff hill (left x=0..6 step row 7..9, center reed pit x=7..10 row 8, right x=11..19 row 8..9)
    for gx in range(0, 7):
        fg[7][gx] = "OBS"
        fg[8][gx] = "OBS"
        fg[9][gx] = "OBS"
    for gx in range(7, 11):
        fg[8][gx] = f"LAVA_{gx - 7}"
        fg[9][gx] = "OBS"
    for gx in range(11, 20):
        fg[8][gx] = "OBS"
        fg[9][gx] = "OBS"

    # Stepped hill on right x=15..19 row 7
    for gx in range(15, 20):
        fg[7][gx] = "OBS"

    # 2-tile-thick Floating Mossy Sky-Island at x=6..11, y=2..3
    for gy in (2, 3):
        for gx in range(6, 12):
            fg[gy][gx] = "OBS"

    # Terracotta cantilever wings (67) flanking the floating island + stepped ledge
    for gx in (4, 5, 12, 13):
        fg[2][gx] = "ONEWAY"
    for gx in (12, 13):
        fg[6][gx] = "ONEWAY"

    # Twilight archway bg_wall (9) framing left hill & pit
    for gy in (4, 5, 6):
        bg[gy][5] = 9
        bg[gy][11] = 9
    bg[4][6] = 9
    bg[4][10] = 9

    # Booth trim flowers/rocks (11)
    fg[6][4] = 11
    fg[1][12] = 11
    fg[7][12] = 11

    # Render bg first, then fg with exact N=1,E=2,S=4,W=8 autotile mask
    for gy in range(gh):
        for gx in range(gw):
            if bg[gy][gx] is not None:
                scene.alpha_composite(tile_at(bg[gy][gx]), (gx * 32, gy * 32))

    for gy in range(gh):
        for gx in range(gw):
            cell = fg[gy][gx]
            if cell is None:
                continue
            if cell == "OBS":
                m = 0
                if gy > 0 and fg[gy - 1][gx] == "OBS":
                    m |= 1
                if gx + 1 < gw and fg[gy][gx + 1] == "OBS":
                    m |= 2
                if gy + 1 < gh and fg[gy + 1][gx] == "OBS":
                    m |= 4
                if gx > 0 and fg[gy][gx - 1] == "OBS":
                    m |= 8
                idx = 12 + m
            elif cell == "ONEWAY":
                idx = 67
            elif isinstance(cell, str) and cell.startswith("LAVA_"):
                idx = 3 + (int(cell.split("_")[1]) % 4)
            else:
                idx = int(cell)
            scene.alpha_composite(tile_at(idx), (gx * 32, gy * 32))

    # Overlay Stringstar props (tree_small, moss_rock, moss_bush, hanging_stars) at 1x world scale
    moss_rock = Image.open(OUT_PROPS / "moss_rock.png").convert("RGBA")
    moss_bush = Image.open(OUT_PROPS / "moss_bush.png").convert("RGBA")
    hanging = Image.open(OUT_PROPS / "hanging_stars.png").convert("RGBA")
    tree_small = Image.open(OUT_PROPS / "tree_small.png").convert("RGBA")
    scene.alpha_composite(moss_rock, (6 * 32 + 16, 2 * 32 - moss_rock.height))
    scene.alpha_composite(moss_bush, (9 * 32, 2 * 32 - moss_bush.height))
    scene.alpha_composite(hanging, (7 * 32, 4 * 32 - 4))
    scene.alpha_composite(tree_small, (16 * 32, 7 * 32 - tree_small.height))

    canvas.alpha_composite(scene, (16, 34))
    # Zoomed 2x crop of the floating island + cantilever + reed pit (right panel)
    island_crop = scene.crop((112, 32, 368, 224))
    canvas.alpha_composite(island_crop.resize((512, 384), Image.Resampling.NEAREST), (672, 34))
    draw.text((672, 424), "2x Nearest Zoom: Sky-Island + Cantilever + Ragged Underside", fill=(190, 215, 235, 255))

    # ── 2. All 16 Autotile Masks (12..27) + Special Hell Tiles over Checkerboard
    draw.text((16, 444), "2. ALL 16 OBSIDIAN AUTOTILES (12..27) + HELL TILES OVER CHECKERBOARD (ZERO HALOS)", fill=(240, 195, 130, 255))

    def draw_checker(x0: int, y0: int, w: int, h: int, cell: int = 8) -> None:
        for cy in range(0, h, cell):
            for cx in range(0, w, cell):
                c = (52, 56, 72, 255) if ((cx // cell + cy // cell) % 2 == 0) else (38, 42, 56, 255)
                draw.rectangle([x0 + cx, y0 + cy, min(x0 + w - 1, x0 + cx + cell - 1), min(y0 + h - 1, y0 + cy + cell - 1)], fill=c)

    for m in range(16):
        col = m % 8
        row = m // 8
        bx = 16 + col * 80
        by = 468 + row * 92
        draw_checker(bx, by, 64, 64)
        t = tile_at(12 + m).resize((64, 64), Image.Resampling.NEAREST)
        canvas.alpha_composite(t, (bx, by))
        nesw = "".join(k for b, k in ((1, "N"), (2, "E"), (4, "S"), (8, "W")) if m & b) or "-"
        draw.text((bx, by + 67), f"{12 + m}:m{m}({nesw})", fill=(195, 215, 235, 255))

    special_tiles = [
        (1, "1:top"), (2, "2:int"), (67, "67:1way"), (9, "9:bg"),
        (11, "11:trim"), (3, "3:reed0"), (4, "4:reed1"), (5, "5:reed2"),
        (6, "6:reed3"), (7, "7:deep"),
    ]
    for i, (tid, lbl) in enumerate(special_tiles):
        col = i % 5
        row = i // 5
        bx = 672 + col * 102
        by = 468 + row * 92
        draw_checker(bx, by, 64, 64)
        canvas.alpha_composite(tile_at(tid).resize((64, 64), Image.Resampling.NEAREST), (bx, by))
        draw.text((bx, by + 67), lbl, fill=(195, 215, 235, 255))

    # ── 3. 3x3 Seamlessness & Edge Checks
    draw.text((16, 666), "3. 3x3 SEAMLESS TILING CHECK (INTERIOR, SKY-ISLAND 4x2, REED PIT 4-FRAME, BG ARCHWAY)", fill=(240, 195, 130, 255))

    # 3a. 3x3 Interior (idx 27 = mask 15)
    for r in range(3):
        for c in range(3):
            canvas.alpha_composite(tile_at(27), (16 + c * 32, 692 + r * 32))
    draw.text((16, 794), "3x3 Interior (27)", fill=(180, 200, 220, 255))

    # 3b. 4x2 Sky Island isolated check over twilight sky
    draw_checker(148, 692, 192, 96)
    sky_patch = sky.crop((0, 100, 192, 196))
    canvas.alpha_composite(sky_patch, (148, 692))
    island_grid = [
        [18, 26, 26, 24],
        [15, 23, 23, 21],
    ]
    for r in range(2):
        for c in range(4):
            canvas.alpha_composite(tile_at(island_grid[r][c]), (148 + 32 + c * 32, 692 + 16 + r * 32))
    canvas.alpha_composite(tile_at(67), (148, 692 + 16))
    canvas.alpha_composite(tile_at(67), (148 + 160, 692 + 16))
    draw.text((148, 794), "Cantilever + 4x2 Sky-Island", fill=(180, 200, 220, 255))

    # 3c. 3x3 BG Wall archway (idx 9)
    for r in range(3):
        for c in range(3):
            canvas.alpha_composite(tile_at(9), (370 + c * 32, 692 + r * 32))
    draw.text((370, 794), "3x3 BG Arch (9)", fill=(180, 200, 220, 255))

    # 3d. 4-frame Reed Pit strip over sky + deep floor
    for f_i in range(4):
        fx = 496 + f_i * 44
        canvas.alpha_composite(sky.crop((0, 120, 32, 184)), (fx, 692))
        canvas.alpha_composite(tile_at(3 + f_i), (fx, 692))
        canvas.alpha_composite(tile_at(7), (fx, 724))
        draw.text((fx, 760), f"f{f_i}", fill=(180, 200, 220, 255))
    draw.text((496, 794), "4-Frame Reed Pit (3..6 over 7)", fill=(180, 200, 220, 255))

    CREATIVE_TILES_QA_PATH.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(CREATIVE_TILES_QA_PATH, format="PNG", optimize=True)
    return canvas.size


NEW_BOSS_MOBS_QA_PATH = REPO_ROOT / "art" / "tmp" / "new_boss_and_mobs_qa.png"

UNDEAD_DIR = EXTRACTED / "Undead executioner" / "Undead executioner puppet" / "png"
MIMIC_DIR = EXTRACTED / "Monsters Creatures Fantasy 2" / "Monsters Creatures Fantasy 2" / "Mimic"
WIZARD3_DIR = EXTRACTED / "Evil Wizard 3" / "Evil Wizard 3" / "Sprites"
OBELISK_PATH = EXTRACTED / "FlyingObelisk_Simple" / "FlyingObelisk_no_lightnings_no_letter.png"


def _scan_non_empty_grid(path: pathlib.Path, cw: int, ch: int) -> list[Image.Image]:
    """Slice a grid in row-major order and return ONLY non-empty cells."""
    im = Image.open(path).convert("RGBA")
    assert im.width % cw == 0 and im.height % ch == 0, (
        f"{path}: size {im.size} not divisible by {cw}x{ch}"
    )
    cols = im.width // cw
    rows = im.height // ch
    frames: list[Image.Image] = []
    for r in range(rows):
        for c in range(cols):
            cell = im.crop((c * cw, r * ch, (c + 1) * cw, (r + 1) * ch))
            if cell.getbbox() is not None:
                frames.append(cell)
    return frames


def _pack_actor_rows(
    actor_id: str,
    out_filename: str,
    fw: int,
    fh: int,
    max_cols: int,
    clips: list[tuple[str, list[Image.Image], float, bool]],
    foot_y_clip: str = "idle",
) -> dict[str, Any]:
    """Pack uniform-cell actor animation rows into a sprite sheet and register in hell_actors.json."""
    OUT_ACTORS.mkdir(parents=True, exist_ok=True)
    sheet = Image.new("RGBA", (max_cols * fw, len(clips) * fh), C_TRANS)
    anims_meta: dict[str, dict[str, Any]] = {}
    foot_bottoms: list[int] = []

    for row_idx, (clip_name, frames, fps, loop) in enumerate(clips):
        assert 1 <= len(frames) <= max_cols, (
            f"{actor_id}.{clip_name}: {len(frames)} frames out of 1..{max_cols}"
        )
        for col_idx, frame in enumerate(frames):
            assert frame.size == (fw, fh), (
                f"{actor_id}.{clip_name}[{col_idx}]: expected {(fw, fh)}, got {frame.size}"
            )
            bb = frame.getbbox()
            if clip_name == foot_y_clip and bb is not None:
                foot_bottoms.append(bb[3])
            sheet.paste(frame, (col_idx * fw, row_idx * fh))
        anims_meta[clip_name] = {
            "row": row_idx,
            "frameCount": len(frames),
            "fps": fps,
            "loop": loop,
        }

    assert foot_bottoms, f"{actor_id}: no non-empty frames in {foot_y_clip}"
    foot_y = max(foot_bottoms)
    sheet.save(OUT_ACTORS / out_filename, format="PNG", optimize=True)

    actors_json_path = OUT_ACTORS / "hell_actors.json"
    actors_manifest = json.loads(actors_json_path.read_text(encoding="utf-8"))
    entry = {
        "image": out_filename,
        "frameWidth": fw,
        "frameHeight": fh,
        "footY": foot_y,
        "animations": anims_meta,
    }
    actors_manifest["actors"][actor_id] = entry
    actors_json_path.write_text(json.dumps(actors_manifest, indent=2) + "\n", encoding="utf-8")
    return {"size": sheet.size, "footY": foot_y, "meta": entry}


def build_undead_executioner_and_wraith() -> dict[str, Any]:
    """Unpack Undead Executioner (1800x600, 100x100) and Reaper Wraith (300x150, 50x50)."""
    ue_specs = [
        ("idle", "idle.png", 4, 8.0, True),
        ("idle2", "idle2.png", 8, 10.0, True),
        ("attack", "attacking.png", 13, 14.0, False),
        ("skill", "skill1.png", 12, 14.0, False),
        ("summon", "summon.png", 5, 11.0, False),
        ("death", "death.png", 18, 12.0, False),
    ]
    ue_clips: list[tuple[str, list[Image.Image], float, bool]] = []
    for clip_name, fname, expected_count, fps, loop in ue_specs:
        frames = _scan_non_empty_grid(UNDEAD_DIR / fname, 100, 100)
        assert len(frames) == expected_count, (
            f"undead_executioner.{clip_name} ({fname}): expected {expected_count}, got {len(frames)}"
        )
        ue_clips.append((clip_name, frames, fps, loop))
    ue_info = _pack_actor_rows(
        "undead_executioner",
        "undead_executioner.png",
        fw=100,
        fh=100,
        max_cols=18,
        clips=ue_clips,
        foot_y_clip="idle",
    )

    rw_specs = [
        ("appear", "summonAppear.png", 6, 12.0, False),
        ("idle", "summonIdle.png", 4, 10.0, True),
        ("death", "summonDeath.png", 5, 12.0, False),
    ]
    rw_clips: list[tuple[str, list[Image.Image], float, bool]] = []
    for clip_name, fname, expected_count, fps, loop in rw_specs:
        frames = _scan_non_empty_grid(UNDEAD_DIR / fname, 50, 50)
        assert len(frames) == expected_count, (
            f"reaper_wraith.{clip_name} ({fname}): expected {expected_count}, got {len(frames)}"
        )
        rw_clips.append((clip_name, frames, fps, loop))
    rw_info = _pack_actor_rows(
        "reaper_wraith",
        "reaper_wraith.png",
        fw=50,
        fh=50,
        max_cols=6,
        clips=rw_clips,
        foot_y_clip="idle",
    )
    return {"undead_executioner": ue_info, "reaper_wraith": rw_info}


def build_mimic_actor() -> dict[str, Any]:
    """Pack Mimic (2044x1314, 14 cols x 9 rows of 146x146) and register in hell_actors.json."""
    mimic_specs = [
        ("idle_closed", "Idle_closed.png", 1, 4.0, True),
        ("opening", "opening.png", 6, 12.0, False),
        ("transform", "transform.png", 7, 13.0, False),
        ("idle", "idle_transformed.png", 9, 10.0, True),
        ("walk", "walk.png", 6, 11.0, True),
        ("attack1", "attack_1.png", 14, 15.0, False),
        ("attack2", "attack_2.png", 13, 15.0, False),
        ("hurt", "hurt.png", 3, 12.0, False),
        ("death", "death.png", 6, 11.0, False),
    ]
    clips: list[tuple[str, list[Image.Image], float, bool]] = []
    for clip_name, fname, expected_count, fps, loop in mimic_specs:
        frames = _scan_non_empty_grid(MIMIC_DIR / fname, 146, 146)
        assert len(frames) == expected_count, (
            f"mimic.{clip_name} ({fname}): expected {expected_count}, got {len(frames)}"
        )
        clips.append((clip_name, frames, fps, loop))
    return _pack_actor_rows(
        "mimic",
        "mimic.png",
        fw=146,
        fh=146,
        max_cols=14,
        clips=clips,
        foot_y_clip="idle",
    )


def build_evil_wizard_3_actor() -> dict[str, Any]:
    """Upgrade evil_wizard in-place using Evil Wizard 3 (2520x1120, 18 cols x 8 rows of 140x140)."""
    ew_specs = [
        ("idle", "Idle.png", 10, 10.0, True),
        ("run", "Run.png", 8, 12.0, True),
        ("jump", "Jump.png", 3, 10.0, False),
        ("fall", "Fall.png", 3, 10.0, True),
        ("attack1", "Attack.png", 13, 15.0, False),
        ("attack2", "Attack.png", 13, 15.0, False),
        ("hurt", "Get hit.png", 3, 12.0, False),
        ("death", "Death.png", 18, 13.0, False),
    ]
    clips: list[tuple[str, list[Image.Image], float, bool]] = []
    for clip_name, fname, expected_count, fps, loop in ew_specs:
        frames = _scan_non_empty_grid(WIZARD3_DIR / fname, 140, 140)
        assert len(frames) == expected_count, (
            f"evil_wizard.{clip_name} ({fname}): expected {expected_count}, got {len(frames)}"
        )
        clips.append((clip_name, frames, fps, loop))
    return _pack_actor_rows(
        "evil_wizard",
        "evil_wizard.png",
        fw=140,
        fh=140,
        max_cols=18,
        clips=clips,
        foot_y_clip="idle",
    )


def build_wizard3_pvfx() -> dict[str, Any]:
    """Pack Evil Wizard 3 projectile strips (move & explode) and register in pvfx_pack.json."""
    OUT_PVFX.mkdir(parents=True, exist_ok=True)
    pvfx_json_path = OUT_PVFX / "pvfx_pack.json"
    manifest = json.loads(pvfx_json_path.read_text(encoding="utf-8"))
    effects: dict[str, Any] = manifest["effects"]

    proj_dir = WIZARD3_DIR / "Projectile"
    move_frames = _scan_non_empty_grid(proj_dir / "Moving.png", 50, 50)
    explode_frames = _scan_non_empty_grid(proj_dir / "Explode.png", 50, 50)
    assert len(move_frames) == 4, f"Moving.png expected 4 frames, got {len(move_frames)}"
    assert len(explode_frames) == 7, f"Explode.png expected 7 frames, got {len(explode_frames)}"

    new_effects = {
        "wizard3_proj_move": _save_strip("wizard3_proj_move", move_frames, 50, 50, 14.0),
        "wizard3_proj_explode": _save_strip("wizard3_proj_explode", explode_frames, 50, 50, 16.0),
    }
    effects.update(new_effects)
    manifest["effects"] = effects
    pvfx_json_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return {"totalEffects": len(effects), "newEffects": new_effects}


def build_flying_obelisk_prop() -> dict[str, Any]:
    """Copy Flying Obelisk strip (2600x400, 13 frames of 200x400) & register in stringstar_props.json."""
    OUT_PROPS.mkdir(parents=True, exist_ok=True)
    src = Image.open(OBELISK_PATH).convert("RGBA")
    assert src.size == (2600, 400), f"Flying Obelisk expected 2600x400, got {src.size}"
    out_path = OUT_PROPS / "flying_obelisk.png"
    src.save(out_path, format="PNG", optimize=True)

    props_json_path = OUT_PROPS / "stringstar_props.json"
    manifest = json.loads(props_json_path.read_text(encoding="utf-8"))
    entry = {
        "image": "flying_obelisk.png",
        "width": 200,
        "height": 400,
        "anchorX": 100,
        "anchorY": 386,
    }
    manifest["props"]["flying_obelisk"] = entry
    props_json_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return {"totalProps": len(manifest["props"]), "flying_obelisk": entry}


def build_new_boss_and_mobs_qa() -> tuple[int, int]:
    """Render art/tmp/new_boss_and_mobs_qa.png over checkerboard with footY/anchor guides."""
    W, H = 1280, 1000
    canvas = Image.new("RGBA", (W, H), (16, 18, 28, 255))
    draw = ImageDraw.Draw(canvas)

    def draw_checker(x0: int, y0: int, w: int, h: int, cell: int = 8) -> None:
        for cy in range(0, h, cell):
            for cx in range(0, w, cell):
                c = (52, 56, 72, 255) if ((cx // cell + cy // cell) % 2 == 0) else (38, 42, 56, 255)
                draw.rectangle(
                    [x0 + cx, y0 + cy, min(x0 + w - 1, x0 + cx + cell - 1), min(y0 + h - 1, y0 + cy + cell - 1)],
                    fill=c,
                )

    def panel(x: int, y: int, w: int, h: int, title: str) -> None:
        draw.rectangle([x, y, x + w - 1, y + h - 1], fill=(22, 26, 40, 255), outline=(78, 108, 148, 255), width=1)
        draw.text((x + 8, y + 5), title, fill=(240, 215, 145, 255))

    actors_manifest = json.loads((OUT_ACTORS / "hell_actors.json").read_text(encoding="utf-8"))["actors"]
    pvfx_manifest = json.loads((OUT_PVFX / "pvfx_pack.json").read_text(encoding="utf-8"))["effects"]
    props_manifest = json.loads((OUT_PROPS / "stringstar_props.json").read_text(encoding="utf-8"))["props"]

    # 1. Undead Executioner (100x100)
    ue_meta = actors_manifest["undead_executioner"]
    ue_img = Image.open(OUT_ACTORS / ue_meta["image"]).convert("RGBA")
    panel(10, 10, 620, 285, f"1. UNDEAD EXECUTIONER (1800x600, 100x100, footY={ue_meta['footY']}, native=RIGHT)")
    ue_samples = [
        ("idle[0]", 0, 0),
        ("idle2[3]", 1, 3),
        ("attack[3]", 2, 3),
        ("attack[10]", 2, 10),
        ("skill[6]", 3, 6),
        ("summon[2]", 4, 2),
        ("death[8]", 5, 8),
    ]
    for idx, (lbl, r, c) in enumerate(ue_samples):
        col_i = idx % 5
        row_i = idx // 5
        bx = 22 + col_i * 116
        by = 34 + row_i * 124
        draw_checker(bx, by, 100, 100)
        fr = ue_img.crop((c * 100, r * 100, (c + 1) * 100, (r + 1) * 100))
        canvas.alpha_composite(fr, (bx, by))
        draw.line([(bx, by + ue_meta["footY"]), (bx + 99, by + ue_meta["footY"])], fill=(255, 85, 85, 220), width=1)
        draw.text((bx, by + 103), lbl, fill=(190, 215, 235, 255))

    # 2. Reaper Wraith (50x50 -> 2x nearest = 100x100)
    rw_meta = actors_manifest["reaper_wraith"]
    rw_img = Image.open(OUT_ACTORS / rw_meta["image"]).convert("RGBA")
    panel(640, 10, 630, 285, f"2. REAPER WRAITH (300x150, 50x50 @ 2x, footY={rw_meta['footY']})")
    rw_samples = [
        ("appear[0]", 0, 0),
        ("appear[3]", 0, 3),
        ("appear[5]", 0, 5),
        ("idle[0]", 1, 0),
        ("idle[2]", 1, 2),
        ("death[1]", 2, 1),
        ("death[4]", 2, 4),
    ]
    for idx, (lbl, r, c) in enumerate(rw_samples):
        col_i = idx % 5
        row_i = idx // 5
        bx = 652 + col_i * 116
        by = 34 + row_i * 124
        draw_checker(bx, by, 100, 100)
        fr = rw_img.crop((c * 50, r * 50, (c + 1) * 50, (r + 1) * 50)).resize((100, 100), Image.Resampling.NEAREST)
        canvas.alpha_composite(fr, (bx, by))
        draw.line([(bx, by + rw_meta["footY"] * 2), (bx + 99, by + rw_meta["footY"] * 2)], fill=(255, 85, 85, 220), width=1)
        draw.text((bx, by + 103), lbl, fill=(190, 215, 235, 255))

    # 3. Mimic (146x146 full 1x cells)
    mm_meta = actors_manifest["mimic"]
    mm_img = Image.open(OUT_ACTORS / mm_meta["image"]).convert("RGBA")
    panel(10, 305, 830, 365, f"3. MIMIC (2044x1314, 146x146, footY={mm_meta['footY']}, native=RIGHT)")
    mm_samples = [
        ("idle_closed", 0, 0),
        ("opening[3]", 1, 3),
        ("transform[4]", 2, 4),
        ("idle[0]", 3, 0),
        ("walk[2]", 4, 2),
        ("attack1[3]", 5, 3),
        ("attack1[10]", 5, 10),
        ("attack2[6]", 6, 6),
        ("hurt[1]", 7, 1),
        ("death[3]", 8, 3),
    ]
    for idx, (lbl, r, c) in enumerate(mm_samples):
        col_i = idx % 5
        row_i = idx // 5
        bx = 22 + col_i * 160
        by = 328 + row_i * 166
        draw_checker(bx, by, 146, 146)
        fr = mm_img.crop((c * 146, r * 146, (c + 1) * 146, (r + 1) * 146))
        canvas.alpha_composite(fr, (bx, by))
        draw.line([(bx, by + mm_meta["footY"]), (bx + 145, by + mm_meta["footY"])], fill=(255, 85, 85, 220), width=1)
        draw.text((bx, by + 149), lbl, fill=(190, 215, 235, 255))

    # 4. Flying Obelisk (200x400 -> 3 frames)
    ob_meta = props_manifest["flying_obelisk"]
    ob_img = Image.open(OUT_PROPS / ob_meta["image"]).convert("RGBA")
    panel(850, 305, 420, 685, "5. FLYING OBELISK (2600x400, 13f of 200x400, anchor=100,386)")
    for idx, fi in enumerate([0, 6, 12]):
        bx = 860 + idx * 134
        by = 348
        fr = ob_img.crop((fi * 200 + 35, 0, fi * 200 + 165, 400))
        draw_checker(bx, by, 130, 400)
        canvas.alpha_composite(fr, (bx, by))
        ax = bx + (ob_meta["anchorX"] - 35)
        ay = by + ob_meta["anchorY"]
        draw.line([(ax - 10, ay), (ax + 10, ay)], fill=(255, 80, 120, 255), width=2)
        draw.line([(ax, ay - 10), (ax, ay + 10)], fill=(255, 80, 120, 255), width=2)
        draw.text((bx + 35, by + 408), f"frame {fi}", fill=(190, 215, 235, 255))

    # 5. Evil Wizard 3 + Projectiles
    ew_meta = actors_manifest["evil_wizard"]
    ew_img = Image.open(OUT_ACTORS / ew_meta["image"]).convert("RGBA")
    panel(10, 680, 830, 310, f"4. EVIL WIZARD 3 (2520x1120, 140x140, footY={ew_meta['footY']}, native=RIGHT) + PVFX")
    ew_samples = [
        ("idle[0]", 0, 0),
        ("run[3]", 1, 3),
        ("jump[1]", 2, 1),
        ("attack1[8]", 4, 8),
        ("death[10]", 7, 10),
    ]
    for idx, (lbl, r, c) in enumerate(ew_samples):
        bx = 22 + idx * 158
        by = 704
        draw_checker(bx, by, 140, 140)
        fr = ew_img.crop((c * 140, r * 140, (c + 1) * 140, (r + 1) * 140))
        canvas.alpha_composite(fr, (bx, by))
        draw.line([(bx, by + ew_meta["footY"]), (bx + 139, by + ew_meta["footY"])], fill=(255, 85, 85, 220), width=1)
        draw.text((bx, by + 144), lbl, fill=(190, 215, 235, 255))

    pm_meta = pvfx_manifest["wizard3_proj_move"]
    pe_meta = pvfx_manifest["wizard3_proj_explode"]
    pm_img = Image.open(OUT_PVFX / pm_meta["image"]).convert("RGBA")
    pe_img = Image.open(OUT_PVFX / pe_meta["image"]).convert("RGBA")
    draw.text((22, 872), "wizard3_proj_move (200x50, 4f @ 14fps):", fill=(210, 225, 245, 255))
    for i in range(4):
        bx = 22 + i * 58
        by = 892
        draw_checker(bx, by, 50, 50)
        canvas.alpha_composite(pm_img.crop((i * 50, 0, (i + 1) * 50, 50)), (bx, by))
    draw.text((310, 872), "wizard3_proj_explode (350x50, 7f @ 16fps):", fill=(210, 225, 245, 255))
    for i in range(7):
        bx = 310 + i * 58
        by = 892
        draw_checker(bx, by, 50, 50)
        canvas.alpha_composite(pe_img.crop((i * 50, 0, (i + 1) * 50, 50)), (bx, by))

    NEW_BOSS_MOBS_QA_PATH.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(NEW_BOSS_MOBS_QA_PATH, format="PNG", optimize=True)
    return canvas.size


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--tiles-only",
        action="store_true",
        help="Only update Hell indices in realm_tiles_sheet.png and render creative tiles QA image.",
    )
    parser.add_argument(
        "--new-bosses-only",
        action="store_true",
        help="Only pack Undead Executioner, Reaper Wraith, Mimic, Evil Wizard 3 (+proj), and Flying Obelisk.",
    )
    args = parser.parse_args()

    if args.tiles_only:
        tile_info = update_hell_tiles()
        qa_size = build_creative_tiles_qa()
        print(json.dumps({"tiles": tile_info, "creative_tiles_qa": qa_size}, indent=2))
        return

    if args.new_bosses_only:
        ue_rw = build_undead_executioner_and_wraith()
        mimic = build_mimic_actor()
        ew3 = build_evil_wizard_3_actor()
        w3_pvfx = build_wizard3_pvfx()
        obelisk = build_flying_obelisk_prop()
        qa_size = build_new_boss_and_mobs_qa()
        print(
            json.dumps(
                {
                    "undead_executioner": {"sheetSize": ue_rw["undead_executioner"]["size"], "footY": ue_rw["undead_executioner"]["footY"]},
                    "reaper_wraith": {"sheetSize": ue_rw["reaper_wraith"]["size"], "footY": ue_rw["reaper_wraith"]["footY"]},
                    "mimic": {"sheetSize": mimic["size"], "footY": mimic["footY"]},
                    "evil_wizard": {"sheetSize": ew3["size"], "footY": ew3["footY"]},
                    "pvfx": w3_pvfx,
                    "flying_obelisk": obelisk,
                    "qa_preview": qa_size,
                },
                indent=2,
            )
        )
        return

    bg_info = build_backgrounds()
    tile_info = update_hell_tiles()
    props_meta = build_stringstar_props()
    obelisk = build_flying_obelisk_prop()
    worm_info = build_fire_worm_actor()
    ue_rw = build_undead_executioner_and_wraith()
    mimic = build_mimic_actor()
    ew3 = build_evil_wizard_3_actor()
    pvfx_info = build_new_pvfx()
    w3_pvfx = build_wizard3_pvfx()
    preview_size = build_preview_qa_sheet(props_meta, worm_info, pvfx_info)
    qa_size = build_creative_tiles_qa()
    new_qa_size = build_new_boss_and_mobs_qa()

    summary = {
        "backgrounds": bg_info,
        "tiles": tile_info,
        "props": props_meta,
        "flying_obelisk": obelisk,
        "fire_worm": {
            "sheetSize": worm_info["size"],
            "footY": worm_info["footY"],
        },
        "undead_executioner": {"sheetSize": ue_rw["undead_executioner"]["size"], "footY": ue_rw["undead_executioner"]["footY"]},
        "reaper_wraith": {"sheetSize": ue_rw["reaper_wraith"]["size"], "footY": ue_rw["reaper_wraith"]["footY"]},
        "mimic": {"sheetSize": mimic["size"], "footY": mimic["footY"]},
        "evil_wizard": {"sheetSize": ew3["size"], "footY": ew3["footY"]},
        "pvfx": pvfx_info,
        "wizard3_pvfx": w3_pvfx,
        "preview": preview_size,
        "creative_tiles_qa": qa_size,
        "new_boss_and_mobs_qa": new_qa_size,
    }
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
