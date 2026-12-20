#!/usr/bin/env python3
"""Generator aset pixel-art deterministik untuk **God Rod** (`rod_god` + `held_rod_god.png`)
dan **God Bait** (`bait_god`) pada `app/src/main/assets/items/`.

Desain megah & bercahaya (16-bit celestial pixel art, <= 20 warna, outline #120D18):
- **God Rod**: Tongkat pancing ilahi emas-putih dengan sayap seraphim ganda di reel,
  spiral rune cyan-prismatik sepanjang batang, serta halo cincin emas + inti bintang
  bercahaya di ujung joran (44, 6)!
- **God Bait**: Umpan ambrosia bintang ilahi berkilau cyan-putih di dalam mahkota halo emas
  bersayap malaikat mini!
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Optional

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
ITEMS_DIR = ROOT / "app" / "src" / "main" / "assets" / "items"

Rgba = tuple[int, int, int, int]
Canvas = list[list[Optional[str]]]

PAL: dict[str, Rgba] = {
    "k":  (18, 13, 24, 255),     # Deep ink outline
    "g0": (126, 72, 16, 255),    # Antique bronze gold shadow
    "g1": (208, 142, 24, 255),   # Rich royal gold
    "g2": (255, 206, 54, 255),   # Bright radiant gold
    "g3": (255, 246, 168, 255),  # Solar highlight gold
    "w0": (176, 198, 224, 255),  # Ivory pearl shadow
    "w1": (228, 240, 252, 255),  # Celestial silver-white
    "w2": (255, 255, 255, 255),  # Pure starlight white
    "c0": (28, 134, 188, 255),   # Deep celestial azure
    "c1": (74, 218, 252, 255),   # Radiant prism cyan
    "c2": (188, 252, 255, 255),  # Ice starlight core
    "m0": (132, 54, 188, 255),   # Royal amethyst rune
    "m1": (212, 118, 255, 255),  # Astral violet gleam
    "r1": (255, 112, 168, 255),  # Prismatic rose spark
}


def new_c(w: int, h: int) -> Canvas:
    return [[None for _ in range(w)] for _ in range(h)]


def put(c: Canvas, x: int, y: int, k: Optional[str]) -> None:
    if k is not None and 0 <= y < len(c) and 0 <= x < len(c[0]):
        c[y][x] = k


def rect(c: Canvas, x0: int, y0: int, x1: int, y1: int, k: str) -> None:
    for y in range(min(y0, y1), max(y0, y1) + 1):
        for x in range(min(x0, x1), max(x0, x1) + 1):
            put(c, x, y, k)


def line(c: Canvas, x0: int, y0: int, x1: int, y1: int, k: str, thick: int = 1) -> None:
    steps = max(1, abs(x1 - x0), abs(y1 - y0))
    for i in range(steps + 1):
        t = i / float(steps)
        x = int(round(x0 + (x1 - x0) * t))
        y = int(round(y0 + (y1 - y0) * t))
        if thick <= 1:
            put(c, x, y, k)
        elif thick == 2:
            put(c, x, y, k)
            put(c, x + 1, y, k)
            put(c, x, y + 1, k)
        else:
            for dy in (-1, 0, 1):
                for dx in (-1, 0, 1):
                    if abs(dx) + abs(dy) <= 1:
                        put(c, x + dx, y + dy, k)


def apply_outline(c: Canvas, col: str = "k") -> None:
    h, w = len(c), len(c[0])
    snap = [row[:] for row in c]
    for y in range(h):
        for x in range(w):
            if snap[y][x] is not None:
                continue
            for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < w and 0 <= ny < h and snap[ny][nx] is not None and snap[ny][nx] != col:
                    c[y][x] = col
                    break


def draw_star(c: Canvas, cx: int, cy: int, core: str, arm: str, big: bool = True) -> None:
    put(c, cx, cy, core)
    for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
        put(c, cx + dx, cy + dy, arm)
    if big:
        for dx, dy in ((-2, 0), (2, 0), (0, -2), (0, 2)):
            put(c, cx + dx, cy + dy, arm)


def to_image(c: Canvas) -> Image.Image:
    h, w = len(c), len(c[0])
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        for x in range(w):
            k = c[y][x]
            if k is not None:
                px[x, y] = PAL[k]
    return im


def draw_icon_god_rod() -> Image.Image:
    """Ikon 32x32 God Rod: tongkat emas-putih bersayap seraphim ganda, halo matahari, & prism bobber!"""
    c = new_c(32, 32)

    # Sayap Seraphim Kiri & Kanan di sekitar reel (x 3..18, y 12..25)
    # Sayap atas-kiri (melengkung ke kiri atas)
    line(c, 10, 18, 4, 12, "w0", 2)
    line(c, 9, 17, 4, 12, "w1", 1)
    line(c, 8, 18, 3, 15, "w1", 1)
    put(c, 4, 12, "w2")
    put(c, 5, 13, "c1")
    put(c, 6, 15, "g2")
    # Sayap bawah-kanan (melengkung ke kanan bawah dari reel)
    line(c, 13, 21, 19, 25, "w0", 2)
    line(c, 13, 21, 18, 24, "w1", 1)
    put(c, 19, 25, "w2")
    put(c, 16, 23, "c1")

    # Gagang emas-violet royal (4, 27) -> (11, 20)
    line(c, 4, 27, 10, 21, "g0", 3)
    line(c, 5, 26, 10, 21, "g2", 1)
    put(c, 4, 27, "m1")  # Pommel permata astral
    put(c, 5, 26, "g3")

    # Batang Joran Ilahi (emas + inti putih + spiral rune cyan/violet!)
    line(c, 9, 22, 24, 7, "g1", 2)
    line(c, 10, 21, 24, 7, "w1", 1)
    for rx, ry, rk in ((13, 18, "c1"), (16, 15, "m1"), (19, 12, "c2"), (22, 9, "g3")):
        put(c, rx, ry, rk)
        put(c, rx + 1, ry + 1, "g2")

    # Reel Surya Emas dengan Inti Prism Cyan
    rect(c, 9, 17, 14, 22, "g0")
    rect(c, 10, 18, 13, 21, "g2")
    rect(c, 11, 19, 12, 20, "c1")
    put(c, 11, 19, "w2")

    # Halo Mahkota Emas & Bintang di ujung joran (24, 7)!
    for hx, hy in ((21, 4), (22, 3), (24, 3), (26, 3), (27, 4), (28, 6), (27, 8), (22, 9)):
        put(c, hx, hy, "g2")
    put(c, 24, 3, "g3")
    rect(c, 23, 5, 26, 8, "c1")
    put(c, 24, 6, "w2")
    put(c, 25, 7, "c2")

    # Senar cahaya + Pelampung Prismatik Bintang menjuntai di kanan
    line(c, 25, 9, 25, 16, "c2", 1)
    rect(c, 23, 16, 27, 19, "g2")
    rect(c, 24, 17, 26, 18, "c1")
    put(c, 25, 17, "w2")
    put(c, 25, 20, "g3")
    put(c, 25, 21, "m1")

    apply_outline(c, "k")
    # Kilau bintang ilahi tanpa outline tebal agar menyala terang!
    draw_star(c, 7, 6, "w2", "g3", big=True)
    draw_star(c, 28, 13, "w2", "c1", big=False)
    put(c, 15, 6, "m1")
    put(c, 20, 26, "g3")
    return to_image(c)


def draw_held_god_rod() -> Image.Image:
    """Sprite 48x48 God Rod di tangan Devil (pegangan (8, 38), pivot (10, 36), ujung (44, 6))."""
    c = new_c(48, 48)

    # Sayap Seraphim Ganda megah mekar dari reel (15, 34)!
    # Sayap atas menjulur ke kiri-atas
    line(c, 14, 32, 6, 23, "w0", 3)
    line(c, 13, 31, 6, 23, "w1", 2)
    line(c, 12, 30, 5, 26, "w1", 1)
    line(c, 11, 32, 6, 29, "w0", 1)
    for wx, wy in ((6, 23), (7, 24), (8, 25), (9, 27)):
        put(c, wx, wy, "w2")
    put(c, 10, 27, "c1")
    put(c, 11, 29, "g2")

    # Sayap bawah kecil di sisi bawah reel
    line(c, 17, 35, 24, 39, "w0", 2)
    line(c, 17, 35, 23, 38, "w1", 1)
    put(c, 24, 39, "w2")
    put(c, 20, 37, "c1")

    # Pegangan Emas-Amethyst Royal (7, 39) -> (14, 33)
    line(c, 6, 40, 14, 33, "g0", 3)
    line(c, 7, 39, 14, 33, "g2", 1)
    rect(c, 5, 39, 7, 41, "m0")
    put(c, 6, 40, "m1")
    put(c, 6, 39, "w2")

    # Batang Joran Ilahi melengkung anggun ke (44, 6) dengan spiral emas-putih-cyan!
    pts = [(13, 33), (20, 26), (27, 19), (34, 13), (40, 8), (44, 6)]
    for i in range(len(pts) - 1):
        x0, y0 = pts[i]
        x1, y1 = pts[i + 1]
        thick = 3 if i < 2 else (2 if i < 4 else 1)
        line(c, x0, y0, x1, y1, "g1", thick=thick)
        line(c, x0, y0, x1, y1, "w1" if i % 2 == 0 else "g3", thick=1)

    # Cincin rune prismatik bercahaya sepanjang batang
    for rx, ry, rk in ((19, 27, "c1"), (24, 22, "m1"), (29, 17, "c2"), (35, 12, "g3"), (39, 9, "c1")):
        put(c, rx, ry, rk)
        put(c, rx + 1, ry + 1, "g2")
        put(c, rx - 1, ry - 1, "w2")

    # Reel Mahkota Matahari Emas + Inti Prism Cyan
    rect(c, 12, 31, 19, 38, "g0")
    rect(c, 13, 32, 18, 37, "g2")
    rect(c, 14, 33, 17, 36, "c0")
    rect(c, 15, 34, 16, 35, "c1")
    put(c, 15, 34, "w2")
    # Puncak mahkota kecil di atas reel
    put(c, 13, 30, "g3")
    put(c, 15, 29, "g3")
    put(c, 17, 30, "g3")

    # Halo Ilahi + Inti Bintang Kristal di ujung joran (44, 6)!
    halo_pts = [
        (41, 2), (43, 2), (45, 2), (46, 3),
        (46, 5), (46, 7), (45, 9), (43, 9), (41, 9), (40, 7)
    ]
    for hx, hy in halo_pts:
        put(c, hx, hy, "g2")
    put(c, 43, 2, "g3")
    put(c, 45, 2, "w2")
    rect(c, 42, 4, 45, 7, "c1")
    put(c, 43, 5, "w2")
    put(c, 44, 6, "w2")
    put(c, 44, 5, "c2")

    apply_outline(c, "k")
    # Kilau bintang surgawi halus mengorbit ujung & batang!
    draw_star(c, 36, 5, "w2", "g3", big=False)
    draw_star(c, 26, 13, "w2", "c1", big=False)
    put(c, 44, 11, "m1")
    put(c, 20, 21, "g3")
    return to_image(c)


def draw_icon_god_bait() -> Image.Image:
    """Ikon 32x32 God Bait: Bola Bintang Ambrosia Ilahi bersayap malaikat & mahkota halo emas!"""
    c = new_c(32, 32)

    # Sayap Malaikat Mini di kiri & kanan umpan (x 3..9 dan x 22..28)
    # Sayap Kiri
    line(c, 10, 15, 4, 10, "w0", 2)
    line(c, 10, 15, 4, 11, "w1", 1)
    line(c, 9, 17, 4, 15, "w1", 1)
    line(c, 10, 19, 6, 19, "w0", 1)
    put(c, 4, 10, "w2")
    put(c, 6, 13, "c2")
    # Sayap Kanan
    line(c, 21, 15, 27, 10, "w0", 2)
    line(c, 21, 15, 27, 11, "w1", 1)
    line(c, 22, 17, 27, 15, "w1", 1)
    line(c, 21, 19, 25, 19, "w0", 1)
    put(c, 27, 10, "w2")
    put(c, 25, 13, "c2")

    # Cincin Halo Emas melayang di atas umpan (y 4..7)
    for hx in range(11, 21):
        put(c, hx, 5, "g2")
    for hx in range(13, 19):
        put(c, hx, 4, "g3")
    put(c, 10, 6, "g1")
    put(c, 21, 6, "g1")
    put(c, 15, 4, "w2")
    put(c, 16, 4, "w2")

    # Kerangka Mahkota Emas & Inti Kristal Bintang Ambrosia (x 10..21, y 10..22)
    rect(c, 11, 11, 20, 21, "g1")
    rect(c, 12, 10, 19, 22, "g2")
    rect(c, 12, 12, 19, 20, "c0")
    rect(c, 13, 13, 18, 19, "c1")
    rect(c, 14, 14, 17, 18, "c2")
    # Inti Bintang 4-arah Putih di tengah kristal
    draw_star(c, 15, 16, "w2", "w2", big=False)
    put(c, 16, 16, "w2")
    # Pita emas & permata amethyst di sabuk umpan
    for gx in (11, 12, 19, 20):
        put(c, gx, 16, "g3")
    put(c, 15, 10, "m1")
    put(c, 16, 10, "m1")
    put(c, 15, 22, "r1")
    put(c, 16, 22, "r1")

    # Kail Emas Suci di bawah umpan (y 23..28)
    line(c, 15, 23, 15, 27, "g2", 1)
    line(c, 16, 23, 16, 27, "g1", 1)
    line(c, 15, 28, 19, 28, "g2", 1)
    line(c, 19, 27, 20, 25, "g3", 1)
    put(c, 20, 24, "w2")

    apply_outline(c, "k")
    # Kilau prismatik ilahi
    draw_star(c, 6, 25, "w2", "g3", big=False)
    draw_star(c, 26, 24, "w2", "c1", big=False)
    put(c, 9, 8, "m1")
    put(c, 23, 8, "g3")
    return to_image(c)


def main() -> None:
    god_rod_icon = draw_icon_god_rod()
    god_bait_icon = draw_icon_god_bait()
    held_god_rod = draw_held_god_rod()

    # 1. Simpan held_rod_god.png (48x48)
    held_path = ITEMS_DIR / "held_rod_god.png"
    held_god_rod.save(held_path, optimize=True)
    print(f"OK held_rod_god -> {held_path.relative_to(ROOT)} ({held_god_rod.size})")

    # 2. Perluas items_sheet.png secara aman ke minimal 128x288 (9 baris x 4 kolom = 36 slot)
    #    Slot 32 = rod_god (col 0, row 8 -> x=0, y=256)
    #    Slot 33 = bait_god (col 1, row 8 -> x=32, y=256)
    sheet_path = ITEMS_DIR / "items_sheet.png"
    existing = Image.open(sheet_path).convert("RGBA")
    new_h = max(existing.height, 9 * 32)
    expanded = Image.new("RGBA", (128, new_h), (0, 0, 0, 0))
    expanded.paste(existing, (0, 0))
    # Bersihkan area slot 32 & 33 dulu agar idempoten jika dijalankan ulang
    blank = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    expanded.paste(blank, (0, 8 * 32))
    expanded.paste(blank, (32, 8 * 32))
    expanded.alpha_composite(god_rod_icon, (0, 8 * 32))
    expanded.alpha_composite(god_bait_icon, (32, 8 * 32))
    expanded.save(sheet_path, optimize=True)
    print(f"OK items_sheet -> {sheet_path.relative_to(ROOT)} ({expanded.size})")

    # 3. Perbarui inventory_items.json secara idempoten
    json_path = ITEMS_DIR / "inventory_items.json"
    spec = json.loads(json_path.read_text(encoding="utf-8"))
    spec.setdefault("heldRods", {})["rod_god"] = "held_rod_god.png"
    spec.setdefault("icons", {})["rod_god"] = 32
    spec["icons"]["bait_god"] = 33
    json_path.write_text(json.dumps(spec, indent=2) + "\n", encoding="utf-8")
    print(f"OK inventory_items.json updated (rod_god=32, bait_god=33)")


if __name__ == "__main__":
    main()
