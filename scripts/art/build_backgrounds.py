#!/usr/bin/env python3
"""Deterministic parallax background generator for Seven Sins Realm.

Generates 640x360 pixel-art layers for HELL (left), EARTH (center + 4 seasonal themes),
and HEAVEN (right) with binary alpha (0/255), ordered Bayer 8x8 shading bands, and
seamless horizontal wrapping on all _far / _near layers.

Outputs into app/src/main/assets/backgrounds/:
  - {hell,earth,heaven}_{sky,far,near}.png
  - earth_{spring,summer,autumn,winter}_{sky,far,near}.png
  - backgrounds.json
"""

from __future__ import annotations

import json
import math
import pathlib
from typing import Any

from PIL import Image

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
PALETTE_PATH = REPO_ROOT / "art" / "palette.json"
OUT_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "backgrounds"

WIDTH = 640
HEIGHT = 360

BAYER_4X4 = (
    (0, 8, 2, 10),
    (12, 4, 14, 6),
    (3, 11, 1, 9),
    (15, 7, 13, 5),
)


def _make_bayer_8x8() -> tuple[tuple[int, ...], ...]:
    res = [[0] * 8 for _ in range(8)]
    for y in range(8):
        for x in range(8):
            quad = (
                0 if (y < 4 and x < 4)
                else 2 if (y < 4 and x >= 4)
                else 3 if (y >= 4 and x < 4)
                else 1
            )
            res[y][x] = 4 * BAYER_4X4[y % 4][x % 4] + quad
    return tuple(tuple(r) for r in res)


BAYER_8X8 = _make_bayer_8x8()


def load_palette_rgba() -> tuple[dict[str, tuple[int, int, int, int]], set[tuple[int, int, int]]]:
    raw = json.loads(PALETTE_PATH.read_text(encoding="utf-8"))["palette"]
    rgba: dict[str, tuple[int, int, int, int]] = {".": (0, 0, 0, 0)}
    allowed_rgb: set[tuple[int, int, int]] = set()
    for sym, hex_str in raw.items():
        h = hex_str.lstrip("#")
        rgb = (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16))
        rgba[sym] = (*rgb, 255)
        allowed_rgb.add(rgb)
    return rgba, allowed_rgb


def bayer_band(
    x: int,
    y: int,
    y_start: int,
    y_end: int,
    c_top: str,
    c_bot: str,
    pal: dict[str, tuple[int, int, int, int]],
) -> tuple[int, int, int, int]:
    if y <= y_start:
        return pal[c_top]
    if y >= y_end:
        return pal[c_bot]
    t = (y - y_start) / max(1, (y_end - y_start))
    threshold = (BAYER_8X8[y & 7][x & 7] + 0.5) / 64.0
    return pal[c_bot] if t > threshold else pal[c_top]


def draw_pixel_circle(
    px: Any,
    w: int,
    h: int,
    cx: int,
    cy: int,
    r: int,
    color: tuple[int, int, int, int],
) -> None:
    r2 = r * r
    for dy in range(-r, r + 1):
        yy = cy + dy
        if not (0 <= yy < h):
            continue
        for dx in range(-r, r + 1):
            if dx * dx + dy * dy <= r2:
                px[(cx + dx) % w, yy] = color


def build_hell_layers(pal: dict[str, tuple[int, int, int, int]]) -> tuple[Image.Image, Image.Image, Image.Image]:
    sky = Image.new("RGBA", (WIDTH, HEIGHT))
    spx = sky.load()
    for y in range(HEIGHT):
        for x in range(WIDTH):
            if y < 95:
                spx[x, y] = bayer_band(x, y, 24, 92, "k", "n", pal)
            elif y < 180:
                spx[x, y] = bayer_band(x, y, 100, 175, "n", "b", pal)
            elif y < 260:
                spx[x, y] = bayer_band(x, y, 185, 255, "b", "r", pal)
            else:
                spx[x, y] = bayer_band(x, y, 265, 340, "r", "R", pal)

    for idx in range(36):
        ex = (idx * 73 + 23) % WIDTH
        ey = 58 + ((idx * 47) % 195)
        spx[ex, ey] = pal["o" if idx % 4 == 0 else "R"]

    far = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
    fpx = far.load()
    peaks = [(48, 128, 76), (168, 108, 92), (305, 138, 78), (438, 104, 98), (566, 132, 82)]
    for x in range(WIDTH):
        ridge_y = 248
        for px_c, pk_y, pk_w in peaks:
            dx = min(abs(x - px_c), WIDTH - abs(x - px_c))
            if dx < pk_w:
                cand = pk_y + int((dx / pk_w) * (248 - pk_y)) + ((x // 6 + px_c) % 3) * 2
                ridge_y = min(ridge_y, cand)
        for y in range(ridge_y, HEIGHT):
            if y <= ridge_y + 2:
                fpx[x, y] = pal["R"]
            elif y <= ridge_y + 5:
                fpx[x, y] = pal["r"]
            else:
                fpx[x, y] = pal["b"]
        for px_c in (168, 438):
            if abs(x - (px_c + int(3 * math.sin(x * 0.25)))) <= 1:
                for y in range(118, 240):
                    fpx[x, y] = pal["e" if y < 145 else "R"]

    spires = [(72, 74, 16), (92, 90, 10), (382, 70, 18), (404, 84, 12)]
    for sx, sy, sw in spires:
        for y in range(sy, 248):
            for dx in range(sw):
                fpx[(sx + dx) % WIDTH, y] = pal["n"] if dx < sw - 2 else pal["B"]
        for dx in range(0, sw, 4):
            for dy in range(4):
                fpx[(sx + dx) % WIDTH, sy - 1 - dy] = pal["n"]
                fpx[(sx + dx + 1) % WIDTH, sy - 1 - dy] = pal["n"]
        for wy in range(sy + 12, sy + 24):
            fpx[(sx + sw // 2) % WIDTH, wy] = pal["o"]
            fpx[(sx + sw // 2 - 1) % WIDTH, wy] = pal["R"]

    near = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
    npx = near.load()
    for x in range(WIDTH):
        wave = 224 + int(10 * math.sin(x * 2 * math.pi / 160.0)) + ((x // 8) % 2) * 3
        for y in range(wave, HEIGHT):
            npx[x, y] = pal["n"] if y < wave + 4 else pal["b"]
    for pillar_x in (28, 196, 356, 520):
        for y in range(152, 245):
            for dx in range(16):
                npx[(pillar_x + dx) % WIDTH, y] = pal["n"] if dx < 12 else pal["r"]
        for y in range(186, 226):
            npx[(pillar_x + 6 + (y % 2)) % WIDTH, y] = pal["R"]

    return sky, far, near


def build_earth_layers(pal: dict[str, tuple[int, int, int, int]]) -> tuple[Image.Image, Image.Image, Image.Image]:
    sky = Image.new("RGBA", (WIDTH, HEIGHT))
    spx = sky.load()
    for y in range(HEIGHT):
        for x in range(WIDTH):
            if y < 85:
                spx[x, y] = bayer_band(x, y, 25, 82, "z", "Z", pal)
            elif y < 160:
                spx[x, y] = bayer_band(x, y, 95, 155, "Z", "x", pal)
            elif y < 235:
                spx[x, y] = bayer_band(x, y, 175, 230, "x", "X", pal)
            else:
                spx[x, y] = bayer_band(x, y, 235, 295, "X", "q", pal)

    cloud_specs = [
        (95, 76, [(0, 0, 14), (-14, 4, 10), (15, 5, 11), (26, 7, 8)]),
        (292, 58, [(0, 0, 16), (-16, 4, 11), (18, 4, 12), (-28, 7, 7)]),
        (510, 82, [(0, 0, 13), (-13, 4, 9), (14, 4, 10)]),
    ]
    for cx, cy, puffs in cloud_specs:
        for dx, dy, r in puffs:
            draw_pixel_circle(spx, WIDTH, HEIGHT, cx + dx, cy + dy + 2, r, pal["q"])
        for dx, dy, r in puffs:
            draw_pixel_circle(spx, WIDTH, HEIGHT, cx + dx, cy + dy, r, pal["w"])

    far = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
    fpx = far.load()
    for x in range(WIDTH):
        hill_y = int(206 + 16 * math.sin(x * 2 * math.pi / 320.0) + 7 * math.cos(x * 2 * math.pi / 160.0))
        for y in range(hill_y, HEIGHT):
            fpx[x, y] = pal["c"] if y < hill_y + 4 else pal["T"]

    near = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
    npx = near.load()
    for x in range(WIDTH):
        hill_y = int(234 + 10 * math.cos((x + 30) * 2 * math.pi / 320.0) + 5 * math.sin(x * 2 * math.pi / 128.0))
        for y in range(hill_y, HEIGHT):
            npx[x, y] = pal["F"] if y < hill_y + 5 else pal["f"]

    tree_xs = (64, 148, 224, 420, 524, 598)
    for idx, tx in enumerate(tree_xs):
        base_y = int(234 + 10 * math.cos((tx + 30) * 2 * math.pi / 320.0) + 5 * math.sin(tx * 2 * math.pi / 128.0))
        trunk_h = 18 + (idx % 2) * 5
        for y in range(base_y - trunk_h, base_y + 4):
            for dx in range(-3, 4):
                npx[(tx + dx) % WIDTH, y] = pal["h"] if dx > 0 else pal["d"]
        cy = base_y - trunk_h - 6
        for ox, oy, r in [(0, -4, 14), (-10, 2, 10), (10, 3, 10)]:
            draw_pixel_circle(npx, WIDTH, HEIGHT, tx + ox, cy + oy, r, pal["f"])
        for ox, oy, r in [(-2, -6, 12), (-11, 0, 9), (8, 1, 9)]:
            draw_pixel_circle(npx, WIDTH, HEIGHT, tx + ox, cy + oy, r, pal["F"])
        draw_pixel_circle(npx, WIDTH, HEIGHT, tx - 5, cy - 8, 6, pal["j"])

    return sky, far, near


def hex_rgba(hex_str: str) -> tuple[int, int, int, int]:
    h = hex_str.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255)


def bayer_band_rgba(
    x: int,
    y: int,
    y_start: int,
    y_end: int,
    c_top: tuple[int, int, int, int],
    c_bot: tuple[int, int, int, int],
) -> tuple[int, int, int, int]:
    if y <= y_start:
        return c_top
    if y >= y_end:
        return c_bot
    t = (y - y_start) / max(1, (y_end - y_start))
    threshold = (BAYER_8X8[y & 7][x & 7] + 0.5) / 64.0
    return c_bot if t > threshold else c_top


def _build_sky_from_stops(
    stops: list[tuple[int, int, tuple[int, int, int, int], tuple[int, int, int, int], int]],
    clouds: list[tuple[int, int, list[tuple[int, int, int]]]],
    cloud_shadow: tuple[int, int, int, int],
    cloud_body: tuple[int, int, int, int],
    cloud_rim: tuple[int, int, int, int] | None = None,
) -> Image.Image:
    sky = Image.new("RGBA", (WIDTH, HEIGHT))
    spx = sky.load()
    for y in range(HEIGHT):
        chosen = stops[-1]
        for entry in stops:
            if y < entry[4]:
                chosen = entry
                break
        y0, y1, c_top, c_bot, _ = chosen
        for x in range(WIDTH):
            spx[x, y] = bayer_band_rgba(x, y, y0, y1, c_top, c_bot)
    for cx, cy, puffs in clouds:
        for dx, dy, r in puffs:
            draw_pixel_circle(spx, WIDTH, HEIGHT, cx + dx, cy + dy + 2, r, cloud_shadow)
        if cloud_rim is not None:
            for dx, dy, r in puffs:
                draw_pixel_circle(spx, WIDTH, HEIGHT, cx + dx, cy + dy - 1, r, cloud_rim)
        for dx, dy, r in puffs:
            draw_pixel_circle(spx, WIDTH, HEIGHT, cx + dx, cy + dy, r, cloud_body)
    return sky


def _near_hill_y(x: int) -> int:
    return int(
        234
        + 10 * math.cos((x + 30) * 2 * math.pi / 320.0)
        + 5 * math.sin(x * 2 * math.pi / 128.0)
    )


def _far_hill_y(x: int) -> int:
    return int(
        206
        + 16 * math.sin(x * 2 * math.pi / 320.0)
        + 7 * math.cos(x * 2 * math.pi / 160.0)
    )


def _draw_deciduous_tree(
    px: Any,
    tx: int,
    base_y: int,
    trunk_h: int,
    trunk_dark: tuple[int, int, int, int],
    trunk_light: tuple[int, int, int, int],
    canopy_shadow: tuple[int, int, int, int],
    canopy_mid: tuple[int, int, int, int],
    canopy_hi: tuple[int, int, int, int],
    radius_scale: float = 1.0,
) -> None:
    for y in range(base_y - trunk_h, base_y + 4):
        for dx in range(-3, 4):
            px[(tx + dx) % WIDTH, y] = trunk_light if dx > 0 else trunk_dark
    cy = base_y - trunk_h - 6
    s_puffs = [
        (0, -4, max(4, round(14 * radius_scale))),
        (-round(10 * radius_scale), 2, max(4, round(10 * radius_scale))),
        (round(10 * radius_scale), 3, max(4, round(10 * radius_scale))),
    ]
    m_puffs = [
        (-2, -6, max(4, round(12 * radius_scale))),
        (-round(11 * radius_scale), 0, max(4, round(9 * radius_scale))),
        (round(8 * radius_scale), 1, max(4, round(9 * radius_scale))),
    ]
    for ox, oy, r in s_puffs:
        draw_pixel_circle(px, WIDTH, HEIGHT, tx + ox, cy + oy, r, canopy_shadow)
    for ox, oy, r in m_puffs:
        draw_pixel_circle(px, WIDTH, HEIGHT, tx + ox, cy + oy, r, canopy_mid)
    draw_pixel_circle(
        px, WIDTH, HEIGHT, tx - 5, cy - 8, max(3, round(6 * radius_scale)), canopy_hi
    )


def build_earth_season_layers(season: str) -> tuple[Image.Image, Image.Image, Image.Image]:
    if season == "spring":
        sky = _build_sky_from_stops(
            stops=[
                (18, 84, hex_rgba("#265BB8"), hex_rgba("#54A8FF"), 85),
                (94, 158, hex_rgba("#54A8FF"), hex_rgba("#6AC0EE"), 160),
                (172, 232, hex_rgba("#6AC0EE"), hex_rgba("#9ADBF8"), 235),
                (238, 300, hex_rgba("#9ADBF8"), hex_rgba("#C8EFFF"), HEIGHT + 1),
            ],
            clouds=[
                (92, 74, [(0, 0, 14), (-14, 4, 10), (15, 5, 11), (26, 7, 8)]),
                (292, 58, [(0, 0, 16), (-16, 4, 11), (18, 4, 12), (-28, 7, 7)]),
                (508, 80, [(0, 0, 13), (-13, 4, 9), (14, 4, 10)]),
            ],
            cloud_shadow=hex_rgba("#C8EFFF"),
            cloud_body=hex_rgba("#F7F8FC"),
            cloud_rim=hex_rgba("#FFEAF4"),
        )

        far = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
        fpx = far.load()
        far_dark = hex_rgba("#2E666B")
        far_rim = hex_rgba("#52999B")
        sakura_far_dark = hex_rgba("#C98AA8")
        sakura_far_hi = hex_rgba("#EAA8C4")
        for x in range(WIDTH):
            hy = _far_hill_y(x)
            for y in range(hy, HEIGHT):
                fpx[x, y] = far_rim if y < hy + 4 else far_dark
        for sx in (52, 134, 212, 344, 446, 568):
            sy = _far_hill_y(sx) - 4
            for ox, oy, r in [(0, -2, 7), (-6, 1, 5), (6, 1, 5)]:
                draw_pixel_circle(fpx, WIDTH, HEIGHT, sx + ox, sy + oy, r, sakura_far_dark)
            draw_pixel_circle(fpx, WIDTH, HEIGHT, sx - 2, sy - 4, 4, sakura_far_hi)

        near = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
        npx = near.load()
        grass_dark = hex_rgba("#265C3B")
        grass_rim = hex_rgba("#499E3D")
        grass_hi = hex_rgba("#9AE04B")
        blossom_pink = hex_rgba("#F6A6C1")
        blossom_cream = hex_rgba("#FFF2CE")
        trunk_dark = hex_rgba("#442818")
        trunk_light = hex_rgba("#6A4131")
        sakura_shadow = hex_rgba("#C85A82")
        sakura_mid = hex_rgba("#F29AB8")
        sakura_hi = hex_rgba("#FFD4E4")

        for x in range(WIDTH):
            hy = _near_hill_y(x)
            for y in range(hy, HEIGHT):
                npx[x, y] = grass_rim if y < hy + 5 else grass_dark
            if x % 17 == 3:
                npx[x, hy + 2] = blossom_pink
                npx[(x + 1) % WIDTH, hy + 2] = blossom_pink
            elif x % 23 == 11:
                npx[x, hy + 3] = blossom_cream
                npx[(x + 1) % WIDTH, hy + 4] = grass_hi

        tree_xs = (64, 148, 224, 346, 434, 524, 598)
        for idx, tx in enumerate(tree_xs):
            base_y = _near_hill_y(tx)
            trunk_h = 18 + (idx % 2) * 5
            if idx % 2 == 0:
                _draw_deciduous_tree(
                    npx, tx, base_y, trunk_h, trunk_dark, trunk_light,
                    sakura_shadow, sakura_mid, sakura_hi, radius_scale=1.05,
                )
            else:
                _draw_deciduous_tree(
                    npx, tx, base_y, trunk_h, trunk_dark, trunk_light,
                    grass_dark, grass_rim, grass_hi,
                )
        return sky, far, near

    if season == "summer":
        sky = _build_sky_from_stops(
            stops=[
                (18, 86, hex_rgba("#1C4BA8"), hex_rgba("#358CEB"), 86),
                (92, 162, hex_rgba("#358CEB"), hex_rgba("#67C6F5"), 165),
                (170, 238, hex_rgba("#67C6F5"), hex_rgba("#A8E6FA"), 240),
                (242, 315, hex_rgba("#A8E6FA"), hex_rgba("#FFF0C2"), HEIGHT + 1),
            ],
            clouds=[
                (88, 66, [(0, 0, 17), (-17, 5, 12), (18, 5, 13), (30, 8, 9), (-2, -8, 11)]),
                (300, 52, [(0, 0, 19), (-18, 6, 13), (20, 5, 14), (-31, 8, 8), (3, -9, 12)]),
                (520, 74, [(0, 0, 16), (-15, 5, 11), (16, 5, 12), (2, -7, 10)]),
            ],
            cloud_shadow=hex_rgba("#BCE4FA"),
            cloud_body=hex_rgba("#FFFFFF"),
            cloud_rim=hex_rgba("#FFF3B8"),
        )

        far = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
        fpx = far.load()
        far_base = hex_rgba("#2C5E54")
        far_mid = hex_rgba("#589368")
        far_crest = hex_rgba("#86B86C")
        for x in range(WIDTH):
            hy = _far_hill_y(x) - 4
            for y in range(hy, HEIGHT):
                if y < hy + 3:
                    fpx[x, y] = far_crest
                elif y < hy + 8:
                    fpx[x, y] = far_mid
                else:
                    fpx[x, y] = far_base

        near = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
        npx = near.load()
        meadow_deep = hex_rgba("#2F6638")
        meadow_mid = hex_rgba("#5FA63A")
        meadow_crest = hex_rgba("#B8D64B")
        sun_tuft = hex_rgba("#E0C258")
        trunk_dark = hex_rgba("#442818")
        trunk_light = hex_rgba("#6A4131")
        oak_shadow = hex_rgba("#214F30")
        oak_mid = hex_rgba("#3E8A38")
        oak_hi = hex_rgba("#82C944")

        for x in range(WIDTH):
            hy = _near_hill_y(x)
            for y in range(hy, HEIGHT):
                if y < hy + 3:
                    npx[x, y] = meadow_crest
                elif y < hy + 8:
                    npx[x, y] = meadow_mid
                else:
                    npx[x, y] = meadow_deep
            if x % 19 == 5:
                npx[x, hy + 2] = sun_tuft
                npx[(x + 1) % WIDTH, hy + 2] = sun_tuft

        for idx, tx in enumerate((58, 152, 240, 356, 444, 538, 608)):
            base_y = _near_hill_y(tx)
            _draw_deciduous_tree(
                npx, tx, base_y, 20 + (idx % 2) * 5, trunk_dark, trunk_light,
                oak_shadow, oak_mid, oak_hi, radius_scale=1.18,
            )
            draw_pixel_circle(npx, WIDTH, HEIGHT, tx - 3, base_y - 29 - (idx % 2) * 5, 5, meadow_crest)
        return sky, far, near

    if season == "autumn":
        sky = _build_sky_from_stops(
            stops=[
                (16, 86, hex_rgba("#2F426E"), hex_rgba("#5E759E"), 88),
                (92, 166, hex_rgba("#5E759E"), hex_rgba("#9AA8BE"), 170),
                (174, 242, hex_rgba("#9AA8BE"), hex_rgba("#E8C08E"), 244),
                (246, 318, hex_rgba("#E8C08E"), hex_rgba("#F7DFB2"), HEIGHT + 1),
            ],
            clouds=[
                (100, 74, [(0, 0, 14), (-15, 4, 10), (15, 5, 11), (26, 7, 8)]),
                (298, 60, [(0, 0, 15), (-15, 4, 10), (16, 4, 11), (-27, 7, 7)]),
                (516, 82, [(0, 0, 13), (-13, 4, 9), (14, 4, 10)]),
            ],
            cloud_shadow=hex_rgba("#D9B29C"),
            cloud_body=hex_rgba("#FFF0DC"),
            cloud_rim=hex_rgba("#FFE0B0"),
        )

        far = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
        fpx = far.load()
        far_plum = hex_rgba("#5A3A48")
        far_bronze = hex_rgba("#8C5446")
        far_amber = hex_rgba("#C47C48")
        for x in range(WIDTH):
            hy = _far_hill_y(x)
            for y in range(hy, HEIGHT):
                if y < hy + 3:
                    fpx[x, y] = far_amber
                elif y < hy + 8:
                    fpx[x, y] = far_bronze
                else:
                    fpx[x, y] = far_plum

        near = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
        npx = near.load()
        soil_ochre = hex_rgba("#6E4528")
        russet_grass = hex_rgba("#A66A32")
        gold_crest = hex_rgba("#D99A42")
        trunk_dark = hex_rgba("#442818")
        trunk_light = hex_rgba("#6A4131")
        birch_bark = hex_rgba("#E6E2D8")
        birch_shade = hex_rgba("#9A958E")
        maple_dark = hex_rgba("#9E2432")
        maple_mid = hex_rgba("#DE4B2A")
        maple_hi = hex_rgba("#FF8C36")
        birch_dark = hex_rgba("#A86420")
        birch_mid = hex_rgba("#E6A22E")
        birch_hi = hex_rgba("#FFE066")

        for x in range(WIDTH):
            hy = _near_hill_y(x)
            for y in range(hy, HEIGHT):
                if y < hy + 3:
                    npx[x, y] = gold_crest
                elif y < hy + 8:
                    npx[x, y] = russet_grass
                else:
                    npx[x, y] = soil_ochre
            if x % 13 == 2:
                npx[x, hy + 2] = maple_mid
                npx[(x + 1) % WIDTH, hy + 3] = birch_hi
            elif x % 21 == 9:
                npx[x, hy + 4] = birch_hi

        for idx, tx in enumerate((64, 148, 232, 344, 428, 520, 598)):
            base_y = _near_hill_y(tx)
            trunk_h = 19 + (idx % 2) * 5
            mode = idx % 3
            if mode == 0:
                _draw_deciduous_tree(
                    npx, tx, base_y, trunk_h, trunk_dark, trunk_light,
                    maple_dark, maple_mid, maple_hi, radius_scale=1.08,
                )
            elif mode == 1:
                _draw_deciduous_tree(
                    npx, tx, base_y, trunk_h, birch_shade, birch_bark,
                    birch_dark, birch_mid, birch_hi, radius_scale=1.02,
                )
            else:
                _draw_deciduous_tree(
                    npx, tx, base_y, trunk_h, trunk_dark, trunk_light,
                    soil_ochre, birch_mid, maple_hi, radius_scale=1.04,
                )
        return sky, far, near

    # WINTER ("winter"): crisp alpine twilight sky, jagged snow-capped peaks, & snow-laden evergreens.
    sky = _build_sky_from_stops(
        stops=[
            (18, 92, hex_rgba("#1D3354"), hex_rgba("#3E5F8A"), 92),
            (96, 174, hex_rgba("#3E5F8A"), hex_rgba("#779EC2"), 176),
            (180, 250, hex_rgba("#779EC2"), hex_rgba("#B6D3EB"), 252),
            (254, 326, hex_rgba("#B6D3EB"), hex_rgba("#E3F0FA"), HEIGHT + 1),
        ],
        clouds=[
            (94, 78, [(0, 0, 13), (-13, 4, 9), (14, 4, 10)]),
            (296, 62, [(0, 0, 15), (-15, 4, 10), (16, 4, 11), (-26, 6, 7)]),
            (512, 84, [(0, 0, 12), (-12, 3, 8), (13, 4, 9)]),
        ],
        cloud_shadow=hex_rgba("#9CBAD6"),
        cloud_body=hex_rgba("#C4DBEE"),
        cloud_rim=hex_rgba("#F2F8FF"),
    )

    far = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
    fpx = far.load()
    rock_shadow = hex_rgba("#3A5678")
    rock_face = hex_rgba("#6889AD")
    snow_shadow = hex_rgba("#C8E2F5")
    snow_bright = hex_rgba("#F2F9FF")
    # Seamless jagged alpine peaks wrapping around WIDTH = 640
    alpine_peaks = [
        (56, 118, 94),
        (172, 92, 116),
        (294, 124, 92),
        (424, 88, 122),
        (556, 114, 98),
    ]
    ridge_y = [228] * WIDTH
    nearest_peak = [alpine_peaks[0]] * WIDTH
    for x in range(WIDTH):
        best_y = 228
        best_pk = alpine_peaks[0]
        for pk in alpine_peaks:
            cx_p, pk_y, half_w = pk
            dx = min(abs(x - cx_p), WIDTH - abs(x - cx_p))
            if dx < half_w:
                crag = int(4 * math.sin(dx * 0.23 + cx_p * 0.1)) + ((dx // 7) % 2) * 2
                cand = pk_y + int((dx / half_w) * (228 - pk_y)) + crag
                if cand < best_y:
                    best_y = cand
                    best_pk = pk
        ridge_y[x] = best_y
        nearest_peak[x] = best_pk

    for x in range(WIDTH):
        top_y = ridge_y[x]
        cx_p, pk_y, half_w = nearest_peak[x]
        signed_dx = ((x - cx_p + WIDTH // 2) % WIDTH) - WIDTH // 2
        snow_depth = max(12, 42 - int(abs(signed_dx) * 0.42) + int(6 * math.sin(x * 0.12)))
        is_sun_side = signed_dx <= 2
        for y in range(top_y, HEIGHT):
            dy = y - top_y
            gully_offset = int(6 * math.sin((y - top_y) * 0.14 + x * 0.08))
            if dy < snow_depth + (4 if is_sun_side else -3) + gully_offset // 2:
                fpx[x, y] = snow_bright if (is_sun_side or dy < 4) else snow_shadow
            elif is_sun_side and dy < snow_depth + 26:
                fpx[x, y] = rock_face
            elif (x + y // 3) % 13 == 0 and dy < 64:
                fpx[x, y] = rock_face
            else:
                fpx[x, y] = rock_shadow

    near = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
    npx = near.load()
    hill_shadow = hex_rgba("#8BB0CF")
    snow_drift = hex_rgba("#C9E3F5")
    snow_crest = hex_rgba("#F4FAFF")
    pine_trunk = hex_rgba("#3A2524")
    pine_dark = hex_rgba("#1B3B46")
    pine_mid = hex_rgba("#2A5C60")
    pine_snow_shade = hex_rgba("#D2E9FA")
    pine_snow_hi = hex_rgba("#F7FBFF")

    for x in range(WIDTH):
        hy = _near_hill_y(x) - 2
        drift_thick = 7 + int(2 * math.sin(x * 2 * math.pi / 160.0))
        for y in range(hy, HEIGHT):
            dy = y - hy
            if dy < drift_thick:
                npx[x, y] = snow_crest
            elif dy < drift_thick + 7:
                npx[x, y] = snow_drift
            else:
                npx[x, y] = hill_shadow

    pine_xs = (48, 128, 214, 326, 412, 502, 588)
    for idx, px_c in enumerate(pine_xs):
        base_y = _near_hill_y(px_c) - 1
        tree_h = 34 + (idx % 3) * 6
        # Trunk
        for y in range(base_y - 8, base_y + 3):
            for dx in range(-2, 3):
                npx[(px_c + dx) % WIDTH, y] = pine_trunk
        # 3 layered conical pine bough tiers with thick snow caps
        tiers = [
            (base_y - 18, 13, 12),
            (base_y - 28, 10, 11),
            (base_y - tree_h - 4, 7, max(10, tree_h - 24)),
        ]
        for tier_top, half_span, tier_h in tiers:
            for dy in range(tier_h):
                yy = tier_top + dy
                if not (0 <= yy < HEIGHT):
                    continue
                span = max(1, int(((dy + 1) / tier_h) * half_span))
                for dx in range(-span, span + 1):
                    col_x = (px_c + dx) % WIDTH
                    is_edge = abs(dx) >= span - 1 or dy < 2
                    is_snow_cap = dy <= max(2, tier_h // 3) or (
                        dy <= tier_h // 2 and abs(dx) <= max(1, span - 2) and (dx + dy) % 2 == 0
                    )
                    if is_snow_cap and dy <= tier_h // 2 + 1:
                        npx[col_x, yy] = pine_snow_hi if (dx <= 1 and dy <= 3) else pine_snow_shade
                    else:
                        npx[col_x, yy] = pine_mid if (dx < 0 and not is_edge) else pine_dark

    return sky, far, near


def build_heaven_layers(pal: dict[str, tuple[int, int, int, int]]) -> tuple[Image.Image, Image.Image, Image.Image]:
    sky = Image.new("RGBA", (WIDTH, HEIGHT))
    spx = sky.load()
    for y in range(HEIGHT):
        for x in range(WIDTH):
            if y < 78:
                spx[x, y] = bayer_band(x, y, 22, 75, "Z", "x", pal)
            elif y < 155:
                spx[x, y] = bayer_band(x, y, 82, 152, "x", "X", pal)
            elif y < 235:
                spx[x, y] = bayer_band(x, y, 165, 232, "X", "q", pal)
            else:
                spx[x, y] = bayer_band(x, y, 240, 305, "q", "I", pal)

    for y in range(280):
        for x in range(WIDTH):
            diag = (x + y) % 150
            if 20 <= diag <= 44:
                edge_dist = min(diag - 20, 44 - diag) / 12.0
                v_fade = max(0.0, 1.0 - max(0, y - 140) / 140.0) * min(1.0, y / 40.0)
                strength = min(1.0, edge_dist) * v_fade * 0.45
                thr = (BAYER_8X8[y & 7][x & 7] + 0.5) / 64.0
                if strength > thr:
                    spx[x, y] = pal["I"]

    far = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
    fpx = far.load()
    islands = [(110, 148, 76), (340, 130, 88), (542, 136, 74)]
    for ix, iy, iw in islands:
        for dy in range(24):
            span = max(4, iw - dy * 3)
            x0 = ix - span // 2
            for dx in range(span):
                fpx[(x0 + dx) % WIDTH, iy + dy] = pal["O"] if dy > 6 else pal["i"]
        for dx in range(-iw // 2, iw // 2):
            xx = (ix + dx) % WIDTH
            fpx[xx, iy - 1] = pal["I"]
            fpx[xx, iy - 2] = pal["Y"] if abs(dx) < iw // 3 else pal["I"]
        tw = iw // 2
        for dy in range(18):
            for dx in range(-tw // 2, tw // 2, 7):
                for cx in range(3):
                    fpx[(ix + dx + cx) % WIDTH, iy - 3 - dy] = pal["I"]
        for dx in range(-tw // 2 - 2, tw // 2 + 2):
            fpx[(ix + dx) % WIDTH, iy - 21] = pal["i"]
            fpx[(ix + dx) % WIDTH, iy - 22] = pal["I"]
        draw_pixel_circle(fpx, WIDTH, HEIGHT, ix, iy - 24, 9, pal["y"])
        draw_pixel_circle(fpx, WIDTH, HEIGHT, ix - 2, iy - 26, 5, pal["Y"])

    near = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
    npx = near.load()
    for cx in range(0, WIDTH, 44):
        r = 22 + ((cx // 44) % 3) * 6
        cy = 236 + ((cx // 44) % 2) * 8
        draw_pixel_circle(npx, WIDTH, HEIGHT, cx, cy + 5, r, pal["O"])
        draw_pixel_circle(npx, WIDTH, HEIGHT, cx, cy + 2, r, pal["q"])
        draw_pixel_circle(npx, WIDTH, HEIGHT, cx - 2, cy - 2, r - 2, pal["w"])
    for y in range(244, HEIGHT):
        for x in range(WIDTH):
            npx[x, y] = pal["O"] if y > 268 else pal["q"]

    return sky, far, near


def validate_layer(
    img: Image.Image,
    name: str,
    allowed_rgb: set[tuple[int, int, int]],
    require_opaque: bool,
) -> dict[str, Any]:
    if img.size != (WIDTH, HEIGHT):
        raise AssertionError(f"{name}: expected {WIDTH}x{HEIGHT}, got {img.size}")
    px = img.load()
    colors: set[tuple[int, int, int]] = set()
    for y in range(HEIGHT):
        for x in range(WIDTH):
            r, g, b, a = px[x, y]
            if require_opaque and a != 255:
                raise AssertionError(f"{name}: non-opaque pixel at ({x},{y}), alpha={a}")
            if a not in (0, 255):
                raise AssertionError(f"{name}: non-binary alpha {a} at ({x},{y})")
            if a == 255:
                if (r, g, b) not in allowed_rgb:
                    raise AssertionError(f"{name}: color {(r, g, b)} outside palette at ({x},{y})")
                colors.add((r, g, b))
    return {"colors": len(colors), "width": WIDTH, "height": HEIGHT}


def validate_seasonal_layer(
    img: Image.Image,
    name: str,
    require_opaque: bool,
    max_colors: int = 24,
) -> dict[str, Any]:
    if img.size != (WIDTH, HEIGHT):
        raise AssertionError(f"{name}: expected {WIDTH}x{HEIGHT}, got {img.size}")
    px = img.load()
    colors: set[tuple[int, int, int]] = set()
    for y in range(HEIGHT):
        for x in range(WIDTH):
            r, g, b, a = px[x, y]
            if require_opaque and a != 255:
                raise AssertionError(f"{name}: non-opaque pixel at ({x},{y}), alpha={a}")
            if a not in (0, 255):
                raise AssertionError(f"{name}: non-binary alpha {a} at ({x},{y})")
            if a == 255:
                colors.add((r, g, b))
    if len(colors) > max_colors:
        raise AssertionError(f"{name}: {len(colors)} colors exceeds budget {max_colors}")
    return {"colors": len(colors), "width": WIDTH, "height": HEIGHT}


def export_backgrounds(out_dir: pathlib.Path = OUT_DIR) -> dict[str, Any]:
    pal, allowed_rgb = load_palette_rgba()
    out_dir.mkdir(parents=True, exist_ok=True)

    zones = {
        "hell": build_hell_layers(pal),
        "earth": build_earth_layers(pal),
        "heaven": build_heaven_layers(pal),
    }

    report: dict[str, Any] = {}
    for zone_name, (sky, far, near) in zones.items():
        for suffix, img, opaque in (
            ("sky", sky, True),
            ("far", far, False),
            ("near", near, False),
        ):
            fname = f"{zone_name}_{suffix}.png"
            stats = validate_layer(img, fname, allowed_rgb, require_opaque=opaque)
            img.save(out_dir / fname, format="PNG")
            report[fname] = stats

    earth_seasons_manifest: dict[str, dict[str, str]] = {}
    for season in ("spring", "summer", "autumn", "winter"):
        s_sky, s_far, s_near = build_earth_season_layers(season)
        layer_files: dict[str, str] = {}
        for suffix, img, opaque in (
            ("sky", s_sky, True),
            ("far", s_far, False),
            ("near", s_near, False),
        ):
            fname = f"earth_{season}_{suffix}.png"
            stats = validate_seasonal_layer(img, fname, require_opaque=opaque)
            img.save(out_dir / fname, format="PNG")
            report[fname] = stats
            layer_files[suffix] = fname
        earth_seasons_manifest[season] = layer_files

    manifest = {
        "schemaVersion": 1,
        "width": WIDTH,
        "height": HEIGHT,
        "transitionWidthPx": 48,
        "parallaxSpeeds": {
            "sky": 0.0,
            "far": 0.2,
            "near": 0.5,
        },
        "zones": {
            "hell": {"sky": "hell_sky.png", "far": "hell_far.png", "near": "hell_near.png"},
            "earth": {"sky": "earth_sky.png", "far": "earth_far.png", "near": "earth_near.png"},
            "heaven": {"sky": "heaven_sky.png", "far": "heaven_far.png", "near": "heaven_near.png"},
        },
        "earthSeasons": earth_seasons_manifest,
    }
    (out_dir / "backgrounds.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8"
    )
    return report


def main() -> int:
    stats = export_backgrounds()
    print(json.dumps({"status": "OK", "backgrounds": stats}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
