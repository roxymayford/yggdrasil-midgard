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
C_EARTH_DARK = (8, 27, 29, 255)    # #081B1D
C_EARTH_MID = (19, 46, 42, 255)    # #132E2A
C_MOSS_DARK = (27, 38, 30, 255)    # #1B261E
C_MOSS_MID = (42, 62, 51, 255)     # #2A3E33
C_MOSS_HI = (59, 108, 101, 255)    # #3B6C65
C_CORAL_DARK = (47, 38, 38, 255)   # #2F2626
C_CORAL_SHD = (99, 40, 42, 255)    # #63282A
C_CORAL_MID = (114, 60, 60, 255)   # #723C3C
C_CORAL_HI = (161, 65, 74, 255)    # #A1414A
C_AMBER_MID = (203, 112, 83, 255)  # #CB7053
C_AMBER_HI = (218, 169, 130, 255)  # #DAA982
C_AMBER_GLOW = (225, 185, 143, 255)  # #E1B98F
C_WALL_DARK = (22, 37, 58, 255)    # #16253A
C_WALL_MID = (30, 49, 72, 255)     # #1E3148
C_VIOLET_DARK = (38, 33, 77, 255)  # #26214D
C_VIOLET_MID = (52, 53, 95, 255)   # #34355F
C_SLATE_HI = (64, 88, 111, 255)    # #40586F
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


def _make_base_earth_16(ts: Image.Image) -> Image.Image:
    """Create a seamless 16x16 dark teal-emerald mossy earth interior tile."""
    # Sample authentic moss patch from tileset.png row 9 c1..c2
    patch = ts.crop((16, 144, 32, 160)).copy()
    out = Image.new("RGBA", (16, 16), C_EARTH_DARK)
    px_src = patch.load()
    px = out.load()
    for y in range(16):
        for x in range(16):
            c = px_src[x, y]
            if c[:3] == (0, 27, 35):
                # Subtle organic variation between #081B1D and #001B23
                px[x, y] = C_EARTH_DARK if ((x * 7 + y * 13) % 5 != 0) else C_ABYSS
            elif c[:3] == (27, 38, 30):
                px[x, y] = C_EARTH_MID if ((x + y) % 3 == 0) else C_MOSS_DARK
            else:
                px[x, y] = c
    # Ensure seamless tileability across x=0/15 and y=0/15
    for i in range(16):
        if i % 4 == 0:
            px[0, i] = C_EARTH_DARK
            px[15, i] = C_EARTH_DARK
            px[i, 0] = C_EARTH_DARK
            px[i, 15] = C_EARTH_DARK
    return out


def _make_obsidian_autotile(base16: Image.Image, ts: Image.Image, mask: int) -> Image.Image:
    """Build 32x32 Stringstar ground/autotile cell for 4-bit cardinal mask (N=1,E=2,S=4,W=8)."""
    has_n = (mask & 1) != 0
    has_e = (mask & 2) != 0
    has_s = (mask & 4) != 0
    has_w = (mask & 8) != 0

    tile = base16.copy()
    px = tile.load()

    # Exposed North edge: lush moss-grass top & warm coral leaf accents (from tileset ground crest)
    if not has_n:
        crest = ts.crop((96, 142, 112, 147))
        coral_crest = ts.crop((224, 142, 240, 147))
        cpx = crest.load()
        crpx = coral_crest.load()
        for y in range(5):
            for x in range(16):
                mc = cpx[x, y]
                cc = crpx[x, y]
                if y == 0:
                    # Solid mossy surface top edge (alpha: false requires opaque pixels)
                    if cc[:3] in ((114, 60, 60), (161, 65, 74), (99, 40, 42)):
                        px[x, y] = C_CORAL_MID if (x % 3 == 0) else C_MOSS_MID
                    elif mc[3] > 0 and mc[:3] != (0, 27, 35):
                        px[x, y] = C_MOSS_HI if (x % 5 == 1) else C_MOSS_MID
                    else:
                        px[x, y] = C_MOSS_DARK
                elif y == 1:
                    if cc[:3] in ((161, 65, 74), (114, 60, 60)) and x in (2, 3, 10, 11):
                        px[x, y] = C_CORAL_HI if x in (3, 11) else C_CORAL_MID
                    elif mc[:3] == (42, 62, 51):
                        px[x, y] = C_MOSS_MID
                    else:
                        px[x, y] = C_MOSS_DARK
                elif y == 2:
                    if x in (3, 11, 12):
                        px[x, y] = C_CORAL_SHD
                    elif (x + y) % 2 == 0 or mc[:3] == (27, 38, 30):
                        px[x, y] = C_MOSS_DARK
                    else:
                        px[x, y] = C_EARTH_MID
                elif y == 3:
                    if x in (4, 5, 11):
                        px[x, y] = C_MOSS_DARK
                    elif x in (12,):
                        px[x, y] = C_CORAL_DARK
                elif y == 4 and x in (5, 13):
                    px[x, y] = C_MOSS_DARK

    # Exposed West edge
    if not has_w:
        for y in range(16):
            px[0, y] = C_ABYSS if y % 3 == 0 else C_MOSS_DARK
            if y % 4 in (1, 2) and (has_n or y >= 2):
                px[1, y] = C_MOSS_MID if y % 4 == 1 else C_MOSS_DARK

    # Exposed East edge
    if not has_e:
        for y in range(16):
            px[15, y] = C_ABYSS if y % 3 == 1 else C_MOSS_DARK
            if y % 4 in (0, 2) and (has_n or y >= 2):
                px[14, y] = C_MOSS_MID if y % 4 == 0 else C_MOSS_DARK

    # Exposed South edge
    if not has_s:
        for x in range(16):
            px[x, 15] = C_ABYSS if x % 3 == 2 else C_MOSS_DARK
            if x % 4 in (1, 2):
                px[x, 14] = C_MOSS_MID if x % 4 == 1 else C_MOSS_DARK

    # Subtle outer corner crispness when adjacent edges are exposed
    if not has_n and not has_w:
        px[0, 0] = C_MOSS_DARK
        px[1, 1] = C_MOSS_MID
    if not has_n and not has_e:
        px[15, 0] = C_MOSS_DARK
        px[14, 1] = C_MOSS_MID
    if not has_s and not has_w:
        px[0, 15] = C_ABYSS
    if not has_s and not has_e:
        px[15, 15] = C_ABYSS

    return tile.resize((32, 32), Image.Resampling.NEAREST)


def _make_obsidian_brick(base16: Image.Image) -> Image.Image:
    """Create 32x32 Stringstar mossy stone/earth subterranean block (index 2)."""
    tile = base16.copy()
    px = tile.load()
    # Clean 16x16 staggered mossy stone strata in Stringstar palette
    for y in range(16):
        for x in range(16):
            if y in (0, 8):
                px[x, y] = C_ABYSS
            elif (y < 8 and x in (0, 15)) or (y >= 8 and x in (7, 8)):
                px[x, y] = C_ABYSS
            elif y in (1, 9):
                px[x, y] = C_MOSS_MID if ((x + y) % 3 == 0) else C_EARTH_MID
            elif (x * 5 + y * 3) % 11 == 0:
                px[x, y] = C_CORAL_SHD
            elif (x * 3 + y * 7) % 9 == 0:
                px[x, y] = C_MOSS_DARK
            else:
                px[x, y] = C_EARTH_DARK
    return tile.resize((32, 32), Image.Resampling.NEAREST)


def _make_oneway_hell(ts: Image.Image) -> Image.Image:
    """Create 32x32 Stringstar terracotta-amber ledge with dark vine brackets (index 67)."""
    # Extract terracotta ledge + full vine bracket from tileset.png (x=96..112, y=64..80)
    # In x=96..112, the curving vine bracket occupies x=101..111 (local x=5..15, y=6..14).
    left_bracket = ts.crop((96, 64, 112, 80))
    mid_ledge = ts.crop((112, 64, 128, 80))
    tile = Image.new("RGBA", (16, 16), C_TRANS)
    mpx = mid_ledge.load()
    lpx = left_bracket.load()
    px = tile.load()

    # Flush terracotta-amber horizontal ledge at y=0..5
    for y in range(6):
        for x in range(16):
            px[x, y] = mpx[x, y]
    # Preserve authentic terracotta/moss rim + full hanging vine brackets (symmetrical pair)
    for y in range(16):
        for x in range(16):
            if y < 6:
                c_top = lpx[x, y]
                if c_top[3] > 0 and x in range(4, 12):
                    px[x, y] = c_top
            else:
                # Mirror local x=8..15 (tileset x=104..111) onto left half (x=0..7) and right half (x=8..15)
                if x >= 8:
                    c_br = lpx[x, y]
                    if c_br[3] > 0:
                        px[x, y] = c_br
                else:
                    c_br = lpx[15 - x, y]
                    if c_br[3] > 0:
                        px[x, y] = c_br
    return tile.resize((32, 32), Image.Resampling.NEAREST)


def _make_bg_wall() -> Image.Image:
    """Create 32x32 Stringstar dark twilight mossy ruin/foliage pillar backdrop (index 9)."""
    tile = Image.new("RGBA", (16, 16), C_WALL_DARK)
    px = tile.load()
    for y in range(16):
        for x in range(16):
            # Subtle fluted twilight ruin pillars + mortar lines
            if y in (0, 8):
                px[x, y] = C_ABYSS
            elif x in (0, 8):
                px[x, y] = C_WALL_DARK
            elif x in (2, 3, 10, 11):
                px[x, y] = C_WALL_MID if (y % 4 != 0) else C_VIOLET_DARK
            elif x in (5, 13):
                px[x, y] = C_VIOLET_DARK
            else:
                px[x, y] = C_WALL_DARK
    # Hanging moss & twilight foliage accents
    moss_pts = [
        (1, 1, C_MOSS_DARK), (2, 1, C_MOSS_MID), (3, 1, C_MOSS_DARK),
        (2, 2, C_MOSS_MID), (2, 3, C_MOSS_DARK),
        (9, 1, C_MOSS_DARK), (10, 1, C_MOSS_MID), (10, 2, C_MOSS_DARK),
        (6, 9, C_MOSS_DARK), (7, 9, C_MOSS_MID), (7, 10, C_MOSS_DARK),
        (14, 9, C_MOSS_DARK), (15, 9, C_MOSS_MID), (15, 10, C_MOSS_DARK),
        (4, 12, C_VIOLET_MID), (12, 5, C_VIOLET_MID),
    ]
    for mx, my, mc in moss_pts:
        px[mx, my] = mc
    return tile.resize((32, 32), Image.Resampling.NEAREST)


def _make_booth_trim(ts: Image.Image) -> Image.Image:
    """Create 32x32 mossy purple rocks & glowing coral wildflower tuft, bottom-aligned at y=32 (index 11)."""
    tile = Image.new("RGBA", (16, 16), C_TRANS)
    # Small mossy purple rock (64..80, 86..96 -> 16x10)
    small_rock = ts.crop((64, 86, 80, 96))
    tile.alpha_composite(small_rock, (0, 6))
    # Wildflower tuft (144..160, 120..128 -> 16x8) shifted right for balanced silhouette
    flower = ts.crop((144, 120, 160, 128))
    tile.alpha_composite(flower, (2, 8))
    # Add glowing coral-amber highlights to the wildflower blooms
    px = tile.load()
    for fx, fy, fc in [
        (11, 7, C_CORAL_HI),
        (12, 7, C_AMBER_HI),
        (13, 9, C_AMBER_MID),
        (14, 10, C_CORAL_HI),
    ]:
        px[fx, fy] = fc
    return tile.resize((32, 32), Image.Resampling.NEAREST)


def _make_hazard_pit_frames() -> tuple[list[Image.Image], Image.Image]:
    """Build 4 animated coral-amber Stringstar reeds/brambles hazard tiles (3..6) & lava_deep (7)."""
    # Inspired directly by stringstar fields/example.png bottom-center pit
    frames: list[Image.Image] = []
    # Stalk positions in 16x16 grid: (x, top_y, has_coral_tip, phase_offset)
    stalks = [
        (1, 5, False, 0),
        (3, 3, True, 1),
        (5, 6, False, 2),
        (7, 4, True, 3),
        (9, 6, False, 0),
        (11, 3, True, 1),
        (13, 5, False, 2),
        (15, 4, True, 3),
    ]
    for f_idx in range(4):
        t = Image.new("RGBA", (16, 16), C_TRANS)
        px = t.load()
        # Dark mossy pit floor bed (y=11..15)
        for y in range(11, 16):
            for x in range(16):
                if y == 11:
                    px[x, y] = C_MOSS_DARK if x % 2 == 0 else C_CORAL_DARK
                elif y == 12:
                    px[x, y] = C_CORAL_SHD if x % 3 == 1 else C_MOSS_MID
                elif y == 13:
                    px[x, y] = C_CORAL_MID if (x + f_idx) % 4 == 0 else C_EARTH_MID
                else:
                    px[x, y] = C_ABYSS if (x + y) % 3 != 0 else C_EARTH_DARK

        # Reeds & glowing coral-amber brambles swaying gently across 4 frames
        for sx, top_y, is_coral, ph in stalks:
            sway = (1 if ((f_idx + ph) % 4 in (1, 2)) else 0)
            tip_x = max(0, min(15, sx + sway))
            for y in range(top_y, 13):
                cx = tip_x if y < top_y + 3 else sx
                if is_coral:
                    if y == top_y:
                        # Animated sparkle pulse on coral-amber tips
                        px[cx, y] = C_AMBER_GLOW if ((f_idx + ph) % 2 == 0) else C_AMBER_MID
                    elif y == top_y + 1:
                        px[cx, y] = C_CORAL_HI
                    elif y <= top_y + 3:
                        px[cx, y] = C_CORAL_MID
                        if cx + 1 < 16 and y == top_y + 2:
                            px[cx + 1, y] = C_CORAL_SHD
                    else:
                        px[cx, y] = C_CORAL_SHD if y % 2 == 0 else C_CORAL_DARK
                else:
                    if y == top_y:
                        px[cx, y] = C_MOSS_HI if ((f_idx + ph) % 4 == 0) else C_MOSS_MID
                    elif y <= top_y + 3:
                        px[cx, y] = C_MOSS_MID
                    else:
                        px[cx, y] = C_MOSS_DARK
                # Thorny base clusters
                if y == 10 and sx > 0:
                    px[sx - 1, y] = C_CORAL_SHD if is_coral else C_MOSS_DARK

        frames.append(t.resize((32, 32), Image.Resampling.NEAREST))

    # lava_deep (index 7): opaque dark abyssal pit floor with organic coral-amber root embers
    deep = Image.new("RGBA", (16, 16), C_ABYSS)
    dpx = deep.load()
    for y in range(16):
        for x in range(16):
            if (x, y) in ((2, 3), (3, 4), (4, 4), (10, 2), (11, 3), (6, 10), (7, 11), (13, 12), (14, 13)):
                dpx[x, y] = C_CORAL_SHD
            elif (x, y) in ((3, 3), (11, 2), (7, 10), (14, 12)):
                dpx[x, y] = C_CORAL_HI
            elif (x, y) in ((3, 2), (14, 11)):
                dpx[x, y] = C_AMBER_MID
            elif (x * 3 + y * 7) % 9 == 0:
                dpx[x, y] = C_MOSS_DARK
            elif (x * 5 + y * 2) % 11 == 0:
                dpx[x, y] = C_EARTH_DARK
            else:
                dpx[x, y] = C_ABYSS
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
        1: _make_obsidian_autotile(base16, ts, mask=14),  # obsidian_top (N exposed, E/S/W connected)
        2: _make_obsidian_brick(base16),                  # obsidian_brick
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


def main() -> None:
    bg_info = build_backgrounds()
    tile_info = update_hell_tiles()
    props_meta = build_stringstar_props()
    worm_info = build_fire_worm_actor()
    pvfx_info = build_new_pvfx()
    preview_size = build_preview_qa_sheet(props_meta, worm_info, pvfx_info)

    summary = {
        "backgrounds": bg_info,
        "tiles": tile_info,
        "props": props_meta,
        "fire_worm": {
            "sheetSize": worm_info["size"],
            "footY": worm_info["footY"],
        },
        "pvfx": pvfx_info,
        "preview": preview_size,
    }
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
