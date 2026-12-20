#!/usr/bin/env python3
"""Generator ikon launcher Android YGG (Yggdrasil) dari art/branding/ygg_app_icon_source.png.

Menghasilkan aset piksel tajam (nearest-neighbor) untuk 5 kepadatan layar Android
(mdpi, hdpi, xhdpi, xxhdpi, xxxhdpi):
- ic_launcher.png (48..192 px)
- ic_launcher_round.png (48..192 px, masked lingkaran)
- ic_launcher_foreground.png (108..432 px, aman di dalam zona 66dp adaptive icon)
- ic_launcher_background.png (108..432 px, edge-clamped bleed mulus di luar zona 74dp)
Serta lembar pratinjau di art/out/ygg_app_icon_preview.png.
"""

from __future__ import annotations

from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
SOURCE_PATH = ROOT / "art" / "branding" / "ygg_app_icon_source.png"
RES_DIR = ROOT / "app" / "src" / "main" / "res"
PREVIEW_PATH = ROOT / "art" / "out" / "ygg_app_icon_preview.png"

DENSITIES: dict[str, tuple[int, int]] = {
    "mdpi": (48, 108),
    "hdpi": (72, 162),
    "xhdpi": (96, 216),
    "xxhdpi": (144, 324),
    "xxxhdpi": (192, 432),
}


def build_round_icon(square_img: Image.Image) -> Image.Image:
    size = square_img.size[0]
    scale = 4
    mask_hi = Image.new("L", (size * scale, size * scale), 0)
    draw = ImageDraw.Draw(mask_hi)
    draw.ellipse((0, 0, size * scale - 1, size * scale - 1), fill=255)
    mask = mask_hi.resize((size, size), Image.Resampling.LANCZOS)
    out = square_img.copy()
    out.putalpha(mask)
    return out


def build_adaptive_layers(source: Image.Image, full_size: int) -> tuple[Image.Image, Image.Image]:
    inner_size = round(full_size * 76 / 108)
    offset = (full_size - inner_size) // 2
    inner = source.resize((inner_size, inner_size), Image.Resampling.NEAREST)

    fg = Image.new("RGBA", (full_size, full_size), (0, 0, 0, 0))
    fg.paste(inner, (offset, offset))

    # Edge-clamp background agar area bleed 16dp di luar zona 76dp menyambung mulus saat parallax.
    bg = Image.new("RGBA", (full_size, full_size), (0, 0, 0, 255))
    inner_px = inner.load()
    bg_px = bg.load()
    max_inner = inner_size - 1
    for y in range(full_size):
        sy = min(max(y - offset, 0), max_inner)
        for x in range(full_size):
            sx = min(max(x - offset, 0), max_inner)
            r, g, b, _ = inner_px[sx, sy]
            bg_px[x, y] = (r, g, b, 255)

    return fg, bg


def build_preview(source: Image.Image) -> Image.Image:
    cell = 192
    pad = 16
    adaptive_full = 288  # 108dp pada skala 2.667 -> viewport 72dp = tepat 192px!
    fg_full, bg_full = build_adaptive_layers(source, adaptive_full)
    adaptive_comp = Image.alpha_composite(bg_full, fg_full)
    crop_margin = (adaptive_full - cell) // 2
    viewport_192 = adaptive_comp.crop((crop_margin, crop_margin, crop_margin + cell, crop_margin + cell))

    square_192 = source.resize((cell, cell), Image.Resampling.NEAREST)
    round_192 = build_round_icon(viewport_192)

    squircle_mask = Image.new("L", (cell, cell), 0)
    ImageDraw.Draw(squircle_mask).rounded_rectangle((0, 0, cell - 1, cell - 1), radius=36, fill=255)
    squircle_192 = viewport_192.copy()
    squircle_192.putalpha(squircle_mask)

    preview = Image.new("RGBA", (cell * 3 + pad * 4, cell + pad * 2), (18, 13, 24, 255))
    preview.paste(square_192, (pad, pad), square_192)
    preview.paste(squircle_192, (pad * 2 + cell, pad), squircle_192)
    preview.paste(round_192, (pad * 3 + cell * 2, pad), round_192)
    return preview


def main() -> int:
    if not SOURCE_PATH.is_file():
        raise FileNotFoundError(f"Source icon tidak ditemukan: {SOURCE_PATH}")

    source = Image.open(SOURCE_PATH).convert("RGBA")
    for density, (launcher_px, adaptive_px) in DENSITIES.items():
        out_dir = RES_DIR / f"mipmap-{density}"
        out_dir.mkdir(parents=True, exist_ok=True)

        square = source.resize((launcher_px, launcher_px), Image.Resampling.NEAREST)
        square.save(out_dir / "ic_launcher.png")

        round_icon = build_round_icon(square)
        round_icon.save(out_dir / "ic_launcher_round.png")

        fg, bg = build_adaptive_layers(source, adaptive_px)
        fg.save(out_dir / "ic_launcher_foreground.png")
        bg.save(out_dir / "ic_launcher_background.png")
        print(
            f"mipmap-{density}: ic_launcher={launcher_px}x{launcher_px}, "
            f"adaptive={adaptive_px}x{adaptive_px}"
        )

    PREVIEW_PATH.parent.mkdir(parents=True, exist_ok=True)
    build_preview(source).save(PREVIEW_PATH)
    print(f"Saved preview to {PREVIEW_PATH}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
