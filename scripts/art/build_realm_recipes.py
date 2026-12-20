#!/usr/bin/env python3
"""Deterministic recipe generator for Seven Sins Realm (3-zone tiles, props, FX).

Preserves all 32 original Hell frames from art/recipes/hell_tiles.json and extends them
into art/recipes/realm_tiles.json with:
  - Earth: dirt, 16-variant cardinal grass autotile, earth_bush, earth_flower, solid Dirt Lock
  - Heaven: marble_brick, 16-variant cardinal cloud autotile, oneway_cloud, holy_lantern (4f),
            sign_heaven, booth_trim_heaven
  - Hell: oneway_hell iron-chain platform

Also updates art/recipes/props.json (with Dirt Lock, White Door, Pearly Gate Door open/closed)
and art/recipes/fx.json (with holy_sparkle_0..2), and keeps scripts/art/build_three_realms_concept.py
in sync with the redesigned Dirt Lock.
"""

from __future__ import annotations

import json
import pathlib
from typing import Any

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
RECIPES_DIR = REPO_ROOT / "art" / "recipes"

# ---------------------------------------------------------------------------
# Tile pixel grids (32x32, 40-color art/palette.json symbols)
# ---------------------------------------------------------------------------

DIRT_BASE = [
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

GRASS_CAP = [
    "ffffffffffffffffffffffffffffffff",
    "jjjjjjFjjjjjjFjjjjjjjFjjjjjjFjjj",
    "jjFjjjjjjjjFjjjjjjFjjjjjjjFjjjjF",
    "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF",
    "FFfFFFFFffFFFFFffFFFFFffFFFFfFFF",
    "ff.ffFFFfFFFffFFFfFFfFFFfFFff.ff",
    "hh.hhff.ff..hhff.ff.ff..ff.hh.hh",
    ".....hh.hh....hh.hh.hh..hh......",
]

MARBLE_BASE = [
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

CLOUD_SURFACE_BASE = [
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

# Solid standable 32x32 Dirt Lock block (iron shackle + mossy dirt body + steel keyhole)
DIRT_LOCK_ROWS = [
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


def make_holy_lantern_rows(sparkle_frame: int) -> list[str]:
    base = [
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
    rows = [list(r) for r in base]
    if sparkle_frame == 1:
        rows[1][10] = "Y"
        rows[0][20] = "w"
        rows[12][15] = "w"
        rows[12][16] = "w"
    elif sparkle_frame == 2:
        rows[0][11] = "w"
        rows[2][23] = "Y"
        rows[11][15] = "w"
        rows[11][16] = "w"
    elif sparkle_frame == 3:
        rows[1][22] = "w"
        rows[3][8] = "Y"
        rows[13][15] = "w"
        rows[13][16] = "w"
    return ["".join(r) for r in rows]


BOOTH_TRIM_HEAVEN_ROWS = [
    "kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk",
    "wwwwwwwwwwwwwwwwwwwwwwwwwwwwwwww",
    "IIIIIIIIIIIIIIIIIIIIIIIIIIIIIIII",
    "OOyYOOiIIIIIIIIIIyYOOiIIIIIIIIII",
    "OOyyOOIIIIIIIIIIIyyOOIIIIIIIIIII",
    "kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk",
    "..kYk...kZwk...kYk...kZwk...kYk.",
    "...k.....kk.....k.....kk.....k..",
    ".........k............k.........",
    "................................",
] + ["................................"] * 22

SIGN_HEAVEN_ROWS = [
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "................................",
    "....kkkkkkkkkkkkkkkkkkkkkkkk....",
    "...kwwwwwwwwwwwwwwwwwwwwwwwwk...",
    "...kwIIIIIIIIIIIIIIIIIIIIIIwk...",
    "...kwIuuuuuuuuuIIuuuuuuuuuIwk...",
    "...kwIIIIIIIIIIIIIIIIIIIIIIwk...",
    "...kwIuuuuuIIuuuuuuuIIuuuuIwk...",
    "...kwIIIIIIIIIIIIIIIIIIIIIIwk...",
    "...kwIuuuuuuuuIIuuuuuuuuuuIwk...",
    "...kwIIIIIIIIIIIIIIIIIIIIIIwk...",
    "...kyyyyyyyyyyyyyyyyyyyyyyyyk...",
    "....kkkkkkkkkkYYYYkkkkkkkkkk....",
    ".............kYIIYk.............",
    ".............kYIIYk.............",
    ".............kYIIYk.............",
    ".............kYIIYk.............",
    ".............kYIIYk.............",
    ".............kYIIYk.............",
    ".............kYIIYk.............",
    ".............kYIIYk.............",
    ".............kYIIYk.............",
    ".............kYIIYk.............",
    ".............kYIIYk.............",
    ".............kYIIYk.............",
    ".............kddddk.............",
    "............kkddddkk............",
    "...........kkkkkkkkkk...........",
]


def make_earth_autotile_ops(mask: int) -> list[dict[str, Any]]:
    ops: list[dict[str, Any]] = [{"op": "stamp", "symbol": "dirt_base", "x": 0, "y": 0}]
    n = (mask & 1) != 0
    e = (mask & 2) != 0
    s = (mask & 4) != 0
    w = (mask & 8) != 0
    if not n:
        ops.append({"op": "stamp", "symbol": "grass_cap", "x": 0, "y": 0})
    if not w:
        ops.append({"op": "stamp", "symbol": "earth_edge_w", "x": 0, "y": 0})
        if not n:
            ops.append({"op": "stamp", "symbol": "grass_corner_nw", "x": 0, "y": 0})
    if not e:
        ops.append({"op": "stamp", "symbol": "earth_edge_e", "x": 30, "y": 0})
        if not n:
            ops.append({"op": "stamp", "symbol": "grass_corner_ne", "x": 30, "y": 0})
    if not s:
        ops.append({"op": "stamp", "symbol": "earth_edge_s", "x": 0, "y": 30})
    return ops


def make_cloud_autotile_ops(mask: int) -> list[dict[str, Any]]:
    n = (mask & 1) != 0
    e = (mask & 2) != 0
    s = (mask & 4) != 0
    w = (mask & 8) != 0
    ops: list[dict[str, Any]] = [
        {"op": "stamp", "symbol": "marble_base" if n else "cloud_surface_base", "x": 0, "y": 0}
    ]
    if not w:
        ops.append({"op": "stamp", "symbol": "cloud_edge_w", "x": 0, "y": 0})
    if not e:
        ops.append({"op": "stamp", "symbol": "cloud_edge_e", "x": 30, "y": 0})
    if not s:
        ops.append({"op": "stamp", "symbol": "cloud_edge_s", "x": 0, "y": 30})
    return ops


def build_realm_tiles_recipe() -> dict[str, Any]:
    base = json.loads((RECIPES_DIR / "hell_tiles.json").read_text(encoding="utf-8"))
    symbols = dict(base["symbols"])
    symbols.update(
        {
            "dirt_base": DIRT_BASE,
            "grass_cap": GRASS_CAP,
            "earth_edge_w": ["kh"] * 32,
            "earth_edge_e": ["hk"] * 32,
            "earth_edge_s": ["h" * 32, "k" * 32],
            "grass_corner_nw": [".k", "kj", "kF", "kF", "kf"],
            "grass_corner_ne": ["k.", "jk", "Fk", "Fk", "fk"],
            "marble_base": MARBLE_BASE,
            "cloud_surface_base": CLOUD_SURFACE_BASE,
            "cloud_edge_w": ["kw"] * 32,
            "cloud_edge_e": ["Ok"] * 32,
            "cloud_edge_s": ["O" * 32, "k" * 32],
        }
    )

    frames = list(base["frames"])  # indices 0..31 exact match!

    def add_grid_frame(name: str, rows: list[str], duration: int = 100, wrap: bool = False) -> None:
        entry: dict[str, Any] = {
            "name": name,
            "duration": duration,
            "ops": [{"op": "grid", "x": 0, "y": 0, "rows": rows}],
        }
        if wrap:
            entry["wrap"] = True
        frames.append(entry)

    # 32: dirt
    add_grid_frame("dirt", DIRT_BASE, wrap=True)

    # 33..48: grass_auto_0..15
    for m in range(16):
        frames.append({"name": f"grass_auto_{m}", "duration": 100, "ops": make_earth_autotile_ops(m)})

    # 49..64: cloud_auto_0..15
    for m in range(16):
        frames.append({"name": f"cloud_auto_{m}", "duration": 100, "ops": make_cloud_autotile_ops(m)})

    # 65: marble_brick
    add_grid_frame("marble_brick", MARBLE_BASE, wrap=True)
    # 66: world_lock (SOLID Dirt Lock)
    add_grid_frame("world_lock", DIRT_LOCK_ROWS)
    # 67: oneway_hell
    add_grid_frame("oneway_hell", ONEWAY_HELL_ROWS, wrap=True)
    # 68: oneway_cloud
    add_grid_frame("oneway_cloud", ONEWAY_CLOUD_ROWS, wrap=True)
    # 69: earth_bush
    add_grid_frame("earth_bush", EARTH_BUSH_ROWS)
    # 70: earth_flower
    add_grid_frame("earth_flower", EARTH_FLOWER_ROWS)
    # 71..74: holy_lantern_0..3
    for i in range(4):
        add_grid_frame(f"holy_lantern_{i}", make_holy_lantern_rows(i), duration=140)
    # 75: booth_trim_heaven
    add_grid_frame("booth_trim_heaven", BOOTH_TRIM_HEAVEN_ROWS, wrap=True)
    # 76: sign_heaven
    add_grid_frame("sign_heaven", SIGN_HEAVEN_ROWS)
    # 77: torch_unlit (gagang kayu, braket ungu-besi, & ujung arang dingin tanpa api — pagi/siang)
    frames.append(
        {
            "name": "torch_unlit",
            "duration": 140,
            "ops": [
                {
                    "op": "grid",
                    "x": 9,
                    "y": 2,
                    "rows": [
                        "..............",
                        "..............",
                        "..............",
                        "..............",
                        "..............",
                        "..............",
                        ".....kkkk.....",
                        "....knhhnk....",
                        "...kknuunkk...",
                        "..knggggggnk..",
                        "..kugggggguk..",
                        "...kDDdDDDk...",
                        "....kDDdDk....",
                        ".kkkCaDDaCkkk.",
                        ".kCCaaDDaaCCk.",
                        ".kkkknDDnkkkk.",
                        "....kDDdDk....",
                        "....kDDdDk....",
                        "...kugggguk...",
                        "....kDDdDk....",
                        "....kdddkk....",
                        ".....kkkk.....",
                    ],
                }
            ],
        }
    )

    anims = dict(base["animations"])
    anims["holy_lantern"] = {
        "frames": [f"holy_lantern_{i}" for i in range(4)],
        "loop": True,
    }

    return {
        "version": 1,
        "name": "realm_tiles",
        "width": 32,
        "height": 32,
        "palette": {"$ref": "../palette.json"},
        "sheet": {"columns": 8, "padding": 0, "scale": 1, "trim": False},
        "symbols": symbols,
        "frames": frames,
        "animations": anims,
    }


# ---------------------------------------------------------------------------
# Props Recipe (32x48, 4 columns)
# ---------------------------------------------------------------------------

WHITE_DOOR_32X32 = [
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

PEARLY_DOOR_CLOSED = [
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

PEARLY_DOOR_OPEN = [
    ".........kkkkkkkkkkkkkk.........",
    ".......kkYYYYwwwwwwYYYYkk.......",
    ".....kkIIyYYYYwwwwYYYYyIIkk.....",
    "....kIIiiyYYYYYYYYYYYYyiiIIk....",
    "...kIiiOOkkkkkkkkkkkkkkOOiiIk...",
    "..kIiOOkkIIyyyyyyyyyyIIkkOOiIk..",
    "..kIOOkIIwwIIIIIIIIIIwwIIkkOIk..",
    ".kIyOkIIiOOxxxxxxxxxxOOiIIkOyIk.",
    ".kIyOkIiOxxqqqqqqqqqqxxOiIkOyIk.",
    ".kIkkOIiOxqqqqwwwwwwqqqxOiIkkIk.",
    "kIIkkOIiOxxqqwIYYYYIwqqxOiIkkIIk",
    "kIikkOIiOxxqwIYwwwwYIwqxOiIkkIIk",
    "kIikkOIiOxxqwIYwwwwYIwqxOiIkkIIk",
    "kIykkOIiOxxqqwIYYYYIwqqxOiIkyyIk",
    "kIykkOIiOxxqqqwwwwwwqqqxOiIkyyIk",
    "kIIkkOIiOxxxqqqqqqqqqqxxOiIkkIIk",
    "kIikkOIiOxxqqqwwwwwwqqqxOiIkkIIk",
    "kIikkOIiOxxqqwwIIIIwwqqxOiIkkIIk",
    "kIikkOIiOxxqwIwwwwwwIwqxOiIkkIIk",
    "kIykkOIiOxxqwIwYYYYwIwqxOiIkyyIk",
    "kIykkOIiOxxqwIwwwwwwIwqxOiIkyyIk",
    "kIIkkOIiOxxqqwwIIIIwwqqxOiIkkIIk",
    "kIikkOIiOxxqqqwwwwwwqqqxOiIkkIIk",
    "kIikkOIiOxxqqwwIIIIwwqqxOiIkkIIk",
    "kIikkOIiOxxqwIYYYYYYIwqxOiIkkIIk",
    "kIykkOIiOxxqwIYwwwwYIwqxOiIkyyIk",
    "kIykkOIiOxxqwIYYYYYYIwqxOiIkyyIk",
    "kIIkkOIiOxxqqwwIIIIwwqqxOiIkkIIk",
    "kIikkOIiOxxqqqwwwwwwqqqxOiIkkIIk",
    "kIikkOIiOxxxqqqqqqqqqqxxOiIkkIIk",
    "kIikkOIiOxxxxqqqqqqqqxxxOiIkkIIk",
    "kIykkOIiOxxxqqqqqqqqqqxxOiIkyyIk",
    "kIykkOIiOxxqqqwwwwwwqqqxOiIkyyIk",
    "kIIkkOIiOxxqqwIYYYYIwqqxOiIkkIIk",
    "kIikkOIiOxxqqwIYwwYIwqqxOiIkkIIk",
    "kIikkOIiOxxqqwIYYYYIwqqxOiIkkIIk",
    "kIikkOIiOxxqqqwwwwwwqqqxOiIkkIIk",
    "kIykkOIiOxxxqqqqqqqqqqxxOiIkyyIk",
    "kIykkOIiOxxxxqqqqqqqqxxxOiIkyyIk",
    "kIIkkOIiOxxqqqwwwwwwqqqxOiIkkIIk",
    "kIikkOIiOxxxqqwwwwwwqqxxOiIkkIIk",
    "kIikkOIiOxxxxqqqqqqqqxxxOiIkkIIk",
    "kIiiikIikxxxxxxxxxxxxxxkIikiiiIk",
    "kIiiikIikqqqqqqqqqqqqqqkIikiiiIk",
    "kIIIIkIikkkkkkkkkkkkkkkkIikIIIIk",
    "kyyyykkkkkkkkkkkkkkkkkkkkkkyyyyk",
    "kYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYk",
    "kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk",
]


def build_props_recipe() -> dict[str, Any]:
    old_props = json.loads((RECIPES_DIR / "props.json").read_text(encoding="utf-8"))
    door_closed = old_props["frames"][0]
    door_open = old_props["frames"][1]
    assert len(PEARLY_DOOR_CLOSED) == 48 and all(len(r) == 32 for r in PEARLY_DOOR_CLOSED)
    assert len(PEARLY_DOOR_OPEN) == 48 and all(len(r) == 32 for r in PEARLY_DOOR_OPEN)
    pearly_open_fixed = PEARLY_DOOR_OPEN

    return {
        "version": 1,
        "name": "props",
        "width": 32,
        "height": 48,
        "anchor": [16, 48],
        "palette": {"$ref": "../palette.json"},
        "sheet": {"columns": 4, "padding": 0, "scale": 1, "trim": False},
        "frames": [
            door_closed,
            door_open,
            {
                "name": "world_lock",
                "duration": 200,
                "ops": [{"op": "grid", "x": 0, "y": 16, "rows": DIRT_LOCK_ROWS}],
            },
            {
                "name": "white_door",
                "duration": 200,
                "ops": [{"op": "grid", "x": 0, "y": 16, "rows": WHITE_DOOR_32X32}],
            },
            {
                "name": "pearly_door_closed",
                "duration": 200,
                "ops": [{"op": "grid", "x": 0, "y": 0, "rows": PEARLY_DOOR_CLOSED}],
            },
            {
                "name": "pearly_door_open",
                "duration": 200,
                "ops": [{"op": "grid", "x": 0, "y": 0, "rows": pearly_open_fixed}],
            },
        ],
    }


def update_fx_recipe() -> dict[str, Any]:
    fx = json.loads((RECIPES_DIR / "fx.json").read_text(encoding="utf-8"))
    frames = [f for f in fx["frames"] if not f["name"].startswith("holy_sparkle_")]
    frames.extend(
        [
            {
                "name": "holy_sparkle_0",
                "duration": 110,
                "ops": [
                    {
                        "op": "grid",
                        "x": 5,
                        "y": 5,
                        "rows": [
                            "..I..",
                            "..w..",
                            "IwYwI",
                            "..w..",
                            "..I..",
                        ],
                    }
                ],
            },
            {
                "name": "holy_sparkle_1",
                "duration": 110,
                "ops": [
                    {
                        "op": "grid",
                        "x": 4,
                        "y": 4,
                        "rows": [
                            "...w...",
                            "...Y...",
                            ".Y.w.Y.",
                            "wYIwwYw",
                            ".Y.w.Y.",
                            "...Y...",
                            "...w...",
                        ],
                    }
                ],
            },
            {
                "name": "holy_sparkle_2",
                "duration": 110,
                "ops": [
                    {
                        "op": "grid",
                        "x": 5,
                        "y": 5,
                        "rows": [
                            "Y...Y",
                            "..w..",
                            ".wIw.",
                            "..w..",
                            "Y...Y",
                        ],
                    }
                ],
            },
        ]
    )
    anims = dict(fx["animations"])
    anims["holy_sparkle"] = {
        "frames": ["holy_sparkle_0", "holy_sparkle_1", "holy_sparkle_2"],
        "loop": True,
    }
    fx["frames"] = frames
    fx["animations"] = anims
    return fx


def main() -> int:
    realm_tiles = build_realm_tiles_recipe()
    props = build_props_recipe()
    fx = update_fx_recipe()

    (RECIPES_DIR / "realm_tiles.json").write_text(json.dumps(realm_tiles, indent=2) + "\n", encoding="utf-8")
    (RECIPES_DIR / "props.json").write_text(json.dumps(props, indent=2) + "\n", encoding="utf-8")
    (RECIPES_DIR / "fx.json").write_text(json.dumps(fx, indent=2) + "\n", encoding="utf-8")

    print(
        json.dumps(
            {
                "realm_tiles_frames": len(realm_tiles["frames"]),
                "props_frames": len(props["frames"]),
                "fx_frames": len(fx["frames"]),
            },
            indent=2,
        )
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
