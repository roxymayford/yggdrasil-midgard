#!/usr/bin/env python3
"""Generator latar diorama Yggdrasil + Bumi (Earth) untuk widget 2x2 Ratatoskr.

Menggabungkan aset kanonik gim:
- app/src/main/assets/backgrounds/earth_sky.png
- app/src/main/assets/backgrounds/earth_far.png
- app/src/main/assets/backgrounds/earth_near.png
- app/src/main/assets/props/yggdrasil/icon.png (64x96)
- app/src/main/assets/tiles/realm_tiles_sheet.png (grass_top #47, earth_flower #70)

Mengekspor PNG nearest-neighbor 3x (480x480) ke:
- app/src/main/res/drawable-nodpi/bg_ratatoskr_yggdrasil_scene.png
"""

from __future__ import annotations

from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app" / "src" / "main" / "assets"
OUT_PATH = ROOT / "app" / "src" / "main" / "res" / "drawable-nodpi" / "bg_ratatoskr_yggdrasil_scene.png"

SCENE_W = 160
SCENE_H = 160
SCALE = 3
TILE_SIZE = 32
SHEET_COLS = 8


def slice_tile(sheet: Image.Image, index: int) -> Image.Image:
    col = index % SHEET_COLS
    row = index // SHEET_COLS
    x0 = col * TILE_SIZE
    y0 = row * TILE_SIZE
    return sheet.crop((x0, y0, x0 + TILE_SIZE, y0 + TILE_SIZE))


def build_scene() -> Image.Image:
    sky = Image.open(ASSETS / "backgrounds" / "earth_sky.png").convert("RGBA")
    far = Image.open(ASSETS / "backgrounds" / "earth_far.png").convert("RGBA")
    near = Image.open(ASSETS / "backgrounds" / "earth_near.png").convert("RGBA")
    ygg_tree = Image.open(ASSETS / "props" / "yggdrasil" / "icon.png").convert("RGBA")
    tiles_sheet = Image.open(ASSETS / "tiles" / "realm_tiles_sheet.png").convert("RGBA")

    canvas = Image.new("RGBA", (SCENE_W, SCENE_H), (0, 0, 0, 255))

    # 1. Langit biru Bumi + awan piksel
    sky_crop = sky.crop((216, 30, 216 + SCENE_W, 30 + SCENE_H))
    canvas.alpha_composite(sky_crop, (0, 0))

    # 2. Bukit jauh & bukit dekat dengan pepohonan
    far_crop = far.crop((130, 178, 130 + SCENE_W, 274))
    canvas.alpha_composite(far_crop, (0, 56))

    near_crop = near.crop((24, 174, 24 + SCENE_W, 270))
    canvas.alpha_composite(near_crop, (0, 62))

    # 3. Permukaan rumput Bumi (grass_top index 47) di bagian bawah (y=136..160)
    grass_tile = slice_tile(tiles_sheet, 47)
    for tx in range(0, SCENE_W, TILE_SIZE):
        canvas.alpha_composite(grass_tile, (tx, 136))

    # 4. Bunga Bumi kecil (index 70) di antara pohon Yggdrasil & area kanan tempat Ratatoskr berdiri
    flower_tile = slice_tile(tiles_sheet, 70)
    canvas.alpha_composite(flower_tile, (74, 104))

    # 5. Pohon Dunia Yggdrasil (64x96, anchor.y=94 -> akar menapak di y=136)
    canvas.alpha_composite(ygg_tree, (6, 43))

    return canvas.resize((SCENE_W * SCALE, SCENE_H * SCALE), Image.Resampling.NEAREST)


def main() -> int:
    OUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    rendered = build_scene()
    rendered.save(OUT_PATH)
    print(f"Generated {OUT_PATH} ({rendered.size})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
