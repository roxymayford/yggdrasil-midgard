#!/usr/bin/env python3
"""Deterministic 9-layer parallax background generator for Seven Sins Realm.

Generates 640x360 pixel-art layers for HELL (left), EARTH (center), and HEAVEN (right)
using strictly the 40-color palette in art/palette.json, binary alpha (0/255), ordered
Bayer 8x8 shading bands, and seamless horizontal wrapping on all _far / _near layers.

Outputs into app/src/main/assets/backgrounds/:
  - {hell,earth,heaven}_{sky,far,near}.png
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
