"""Deterministic Pillow + NumPy utilities for pixel-art extraction & cleanup."""

from __future__ import annotations

from collections import deque
from pathlib import Path
from typing import Callable, Iterable

import numpy as np
from PIL import Image

from palettes import hex_to_rgb, palette_array

# Crisp 3x5 bitmap font glyphs for 1x CRT screens (e.g. SLOTH, Zz², $, GREED)
FONT_3X5: dict[str, tuple[str, ...]] = {
    "S": ("###", "#..", "###", "..#", "###"),
    "L": ("#..", "#..", "#..", "#..", "###"),
    "O": ("###", "#.#", "#.#", "#.#", "###"),
    "T": ("###", ".#.", ".#.", ".#.", ".#."),
    "H": ("#.#", "#.#", "###", "#.#", "#.#"),
    "G": ("###", "#..", "#.#", "#.#", "###"),
    "R": ("##.", "#.#", "##.", "#.#", "#.#"),
    "E": ("###", "#..", "##.", "#..", "###"),
    "D": ("##.", "#.#", "#.#", "#.#", "##."),
    "Z": ("###", "..#", ".#.", "#..", "###"),
    "z": ("...", "###", "..#", ".#.", "###"),
    "2": ("##.", "..#", ".#.", "#..", "###"),
    "$": (".#.", "###", "#..", "###", ".#."),  # 3x5 dollar; custom 3x6 below if desired
}

DOLLAR_3X7: tuple[str, ...] = (
    ".#.",
    "###",
    "#..",
    "###",
    "..#",
    "###",
    ".#.",
)


def flood_fill_background(
    arr: np.ndarray,
    bg_colors: Iterable[tuple[int, int, int]],
    tol: int = 24,
    extra_seed_points: Iterable[tuple[int, int]] = (),
) -> np.ndarray:
    """Return boolean foreground mask by flood-filling connected background from edges."""
    h, w, _ = arr.shape
    bg_arr = np.array(list(bg_colors), dtype=np.int16)  # (N, 3)
    # Distance to closest background shade
    diff = np.abs(arr[:, :, None, :] - bg_arr[None, None, :, :]).max(axis=3)
    is_bg_color = diff.min(axis=2) <= tol

    visited = np.zeros((h, w), dtype=bool)
    queue: deque[tuple[int, int]] = deque()

    def try_seed(y: int, x: int) -> None:
        if 0 <= y < h and 0 <= x < w and not visited[y, x] and is_bg_color[y, x]:
            visited[y, x] = True
            queue.append((y, x))

    for x in range(w):
        try_seed(0, x)
        try_seed(h - 1, x)
    for y in range(h):
        try_seed(y, 0)
        try_seed(y, w - 1)
    for sy, sx in extra_seed_points:
        try_seed(sy, sx)

    while queue:
        cy, cx = queue.popleft()
        if cy > 0 and not visited[cy - 1, cx] and is_bg_color[cy - 1, cx]:
            visited[cy - 1, cx] = True
            queue.append((cy - 1, cx))
        if cy + 1 < h and not visited[cy + 1, cx] and is_bg_color[cy + 1, cx]:
            visited[cy + 1, cx] = True
            queue.append((cy + 1, cx))
        if cx > 0 and not visited[cy, cx - 1] and is_bg_color[cy, cx - 1]:
            visited[cy, cx - 1] = True
            queue.append((cy, cx - 1))
        if cx + 1 < w and not visited[cy, cx + 1] and is_bg_color[cy, cx + 1]:
            visited[cy, cx + 1] = True
            queue.append((cy, cx + 1))

    return ~visited


def keep_largest_components(
    mask: np.ndarray,
    min_rel_area: float = 0.03,
    keep_top_n: int = 1,
) -> np.ndarray:
    """Keep only major connected foreground components, dropping stray text/artifacts."""
    h, w = mask.shape
    visited = np.zeros((h, w), dtype=bool)
    components: list[tuple[int, list[tuple[int, int]]]] = []
    for y in range(h):
        for x in range(w):
            if mask[y, x] and not visited[y, x]:
                stack = [(y, x)]
                visited[y, x] = True
                pts: list[tuple[int, int]] = []
                while stack:
                    cy, cx = stack.pop()
                    pts.append((cy, cx))
                    for dy in (-1, 0, 1):
                        for dx in (-1, 0, 1):
                            if dy == 0 and dx == 0:
                                continue
                            ny, nx = cy + dy, cx + dx
                            if 0 <= ny < h and 0 <= nx < w and mask[ny, nx] and not visited[ny, nx]:
                                visited[ny, nx] = True
                                stack.append((ny, nx))
                components.append((len(pts), pts))
    if not components:
        return mask
    components.sort(key=lambda item: item[0], reverse=True)
    largest = components[0][0]
    out = np.zeros_like(mask)
    for idx, (area, pts) in enumerate(components):
        if idx < keep_top_n or area >= largest * min_rel_area:
            ys = [p[0] for p in pts]
            xs = [p[1] for p in pts]
            out[ys, xs] = True
    return out


def remove_neon_dots(
    arr: np.ndarray,
    fg_mask: np.ndarray,
    dot_predicates: Iterable[Callable[[np.ndarray], np.ndarray]],
    dilate_px: int = 4,
) -> np.ndarray:
    """Detect colored pivot guide dots and smoothly inpaint them from nearby foreground pixels."""
    out = arr.copy()
    h, w, _ = out.shape
    combined = np.zeros((h, w), dtype=bool)
    for pred in dot_predicates:
        combined |= pred(out) & fg_mask

    if not combined.any():
        return out

    # Dilate dot mask slightly to swallow anti-aliased fringe around the guide dot
    dilated = combined.copy()
    for _ in range(dilate_px):
        padded = np.pad(dilated, 1, mode="constant", constant_values=False)
        dilated = (
            padded[:-2, 1:-1]
            | padded[2:, 1:-1]
            | padded[1:-1, :-2]
            | padded[1:-1, 2:]
            | padded[1:-1, 1:-1]
        )
    dilated &= fg_mask

    valid = fg_mask & ~dilated
    # Iterative local neighborhood expansion fill so interior dot pixels fill from edges inward
    remaining = dilated.copy()
    for _ in range(20):
        if not remaining.any():
            break
        ry, rx = np.where(remaining)
        filled_any = False
        new_valid = valid.copy()
        for py, px in zip(ry, rx):
            y0, y1 = max(0, py - 3), min(h, py + 4)
            x0, x1 = max(0, px - 3), min(w, px + 4)
            patch_v = valid[y0:y1, x0:x1]
            if patch_v.any():
                out[py, px] = np.median(out[y0:y1, x0:x1][patch_v], axis=0).astype(np.int16)
                new_valid[py, px] = True
                remaining[py, px] = False
                filled_any = True
        valid = new_valid
        if not filled_any:
            break
    return out


def strip_selection_rim(
    arr: np.ndarray,
    fg_mask: np.ndarray,
    rim_predicate: Callable[[np.ndarray], np.ndarray],
    outline_rgb: tuple[int, int, int],
    max_depth: int = 8,
) -> tuple[np.ndarray, np.ndarray]:
    """Remove colored selection halos around modular sheet pieces and snap inner edge to outline."""
    out = arr.copy()
    fg = fg_mask.copy()
    h, w = fg.shape

    for _ in range(max_depth):
        # Identify current outer foreground boundary pixels
        padded = np.pad(fg, 1, mode="constant", constant_values=False)
        is_edge = fg & ~(
            padded[:-2, 1:-1] & padded[2:, 1:-1] & padded[1:-1, :-2] & padded[1:-1, 2:]
        )
        is_rim = is_edge & rim_predicate(out)
        if not is_rim.any():
            break
        fg[is_rim] = False

    # Re-outline exposed inner pixels next to background if bright/colored rim lingered
    padded = np.pad(fg, 1, mode="constant", constant_values=False)
    is_edge = fg & ~(
        padded[:-2, 1:-1] & padded[2:, 1:-1] & padded[1:-1, :-2] & padded[1:-1, 2:]
    )
    is_rim_inner = is_edge & rim_predicate(out)
    out[is_rim_inner] = np.array(outline_rgb, dtype=np.int16)
    return out, fg


def trim_to_foreground(
    arr: np.ndarray,
    fg_mask: np.ndarray,
    pad: int = 0,
) -> tuple[np.ndarray, np.ndarray]:
    """Crop image and mask tightly to foreground bounds."""
    ys, xs = np.where(fg_mask)
    if len(ys) == 0:
        return arr, fg_mask
    y0 = max(0, int(ys.min()) - pad)
    y1 = min(arr.shape[0], int(ys.max()) + 1 + pad)
    x0 = max(0, int(xs.min()) - pad)
    x1 = min(arr.shape[1], int(xs.max()) + 1 + pad)
    return arr[y0:y1, x0:x1], fg_mask[y0:y1, x0:x1]


def downscale_quantize_binary(
    arr: np.ndarray,
    fg_mask: np.ndarray,
    target_size: tuple[int, int],
    palette_hex: list[str],
    outline_idx: int = 0,
    coverage_threshold: float = 0.38,
    dark_outline_frac: float = 0.25,
    dark_luma_max: int = 42,
    pad_box: tuple[int, int, int, int] | None = None,
) -> Image.Image:
    """Downscale foreground region to exact 1x target_size with binary alpha (0/255) and locked palette."""
    tw, th = target_size
    if pad_box is not None:
        # Place into padded aspect-fitted sub-box inside (tw, th)
        bx, by, bw, bh = pad_box
        sub = downscale_quantize_binary(
            arr=arr,
            fg_mask=fg_mask,
            target_size=(bw, bh),
            palette_hex=palette_hex,
            outline_idx=outline_idx,
            coverage_threshold=coverage_threshold,
            dark_outline_frac=dark_outline_frac,
            dark_luma_max=dark_luma_max,
            pad_box=None,
        )
        canvas = Image.new("RGBA", (tw, th), (0, 0, 0, 0))
        canvas.paste(sub, (bx, by))
        return canvas

    sh, sw = arr.shape[:2]
    pal_rgb = palette_array(palette_hex)
    outline_rgb = pal_rgb[outline_idx].astype(np.uint8)
    weights = np.array([2.2, 4.0, 2.8], dtype=np.float32)

    out_rgba = np.zeros((th, tw, 4), dtype=np.uint8)
    for ty in range(th):
        y0 = int(ty * sh / th)
        y1 = max(y0 + 1, int((ty + 1) * sh / th))
        for tx in range(tw):
            x0 = int(tx * sw / tw)
            x1 = max(x0 + 1, int((tx + 1) * sw / tw))
            cell_fg = fg_mask[y0:y1, x0:x1]
            if float(cell_fg.mean()) < coverage_threshold:
                continue
            fg_pixels = arr[y0:y1, x0:x1][cell_fg].astype(np.float32)
            luma = fg_pixels.max(axis=1)
            if float((luma <= dark_luma_max).mean()) >= dark_outline_frac:
                out_rgba[ty, tx, :3] = outline_rgb
                out_rgba[ty, tx, 3] = 255
            else:
                rgb = np.median(fg_pixels, axis=0)
                dists = np.sum(((pal_rgb - rgb) ** 2) * weights, axis=1)
                best = pal_rgb[int(np.argmin(dists))].astype(np.uint8)
                out_rgba[ty, tx, :3] = best
                out_rgba[ty, tx, 3] = 255

    return Image.fromarray(out_rgba, "RGBA")


def clean_1x_islands(image: Image.Image, min_component_size: int = 3) -> Image.Image:
    """Remove tiny 1-2px detached floating debris from a 1x RGBA sprite."""
    arr = np.array(image, dtype=np.uint8)
    alpha = arr[:, :, 3] > 0
    h, w = alpha.shape
    visited = np.zeros((h, w), dtype=bool)
    for y in range(h):
        for x in range(w):
            if alpha[y, x] and not visited[y, x]:
                stack = [(y, x)]
                visited[y, x] = True
                pts = []
                while stack:
                    cy, cx = stack.pop()
                    pts.append((cy, cx))
                    for dy in (-1, 0, 1):
                        for dx in (-1, 0, 1):
                            if dy == 0 and dx == 0:
                                continue
                            ny, nx = cy + dy, cx + dx
                            if 0 <= ny < h and 0 <= nx < w and alpha[ny, nx] and not visited[ny, nx]:
                                visited[ny, nx] = True
                                stack.append((ny, nx))
                if len(pts) < min_component_size:
                    for py, px in pts:
                        arr[py, px] = (0, 0, 0, 0)
    return Image.fromarray(arr, "RGBA")


def enforce_1px_outline(
    image: Image.Image,
    outline_hex: str,
    avoid_palette_hex: Iterable[str] = (),
) -> Image.Image:
    """Ensure every opaque pixel bordering transparency uses dark outline (or allowed edge color)."""
    arr = np.array(image, dtype=np.uint8)
    outline_rgb = np.array(hex_to_rgb(outline_hex), dtype=np.uint8)
    avoid_set = {hex_to_rgb(c) for c in avoid_palette_hex}
    alpha = arr[:, :, 3] > 0
    padded = np.pad(alpha, 1, mode="constant", constant_values=False)
    border = alpha & ~(
        padded[:-2, 1:-1] & padded[2:, 1:-1] & padded[1:-1, :-2] & padded[1:-1, 2:]
    )
    ys, xs = np.where(border)
    for y, x in zip(ys, xs):
        rgb = (int(arr[y, x, 0]), int(arr[y, x, 1]), int(arr[y, x, 2]))
        if rgb not in avoid_set:
            arr[y, x, :3] = outline_rgb
    return Image.fromarray(arr, "RGBA")


def quantize_rgba_to_palette(image: Image.Image, palette_hex: list[str]) -> Image.Image:
    """Strictly binarize alpha (0/255) and snap every opaque pixel to the locked palette."""
    arr = np.array(image.convert("RGBA"), dtype=np.uint8)
    pal_rgb = palette_array(palette_hex)
    weights = np.array([2.2, 4.0, 2.8], dtype=np.float32)

    alpha = arr[:, :, 3] >= 128
    out = np.zeros_like(arr)
    if alpha.any():
        fg = arr[alpha][:, :3].astype(np.float32)
        dists = np.sum(((fg[:, None, :] - pal_rgb[None, :, :]) ** 2) * weights, axis=2)
        nearest = pal_rgb[np.argmin(dists, axis=1)].astype(np.uint8)
        out[alpha, :3] = nearest
        out[alpha, 3] = 255
    return Image.fromarray(out, "RGBA")


def draw_pixel_glyph(
    arr: np.ndarray,
    glyph_rows: tuple[str, ...],
    x0: int,
    y0: int,
    rgb: tuple[int, int, int],
) -> None:
    """Stamp a crisp bitmap glyph onto an RGBA NumPy array."""
    h, w, _ = arr.shape
    for dy, row in enumerate(glyph_rows):
        for dx, ch in enumerate(row):
            if ch == "#":
                yy, xx = y0 + dy, x0 + dx
                if 0 <= yy < h and 0 <= xx < w:
                    arr[yy, xx] = (rgb[0], rgb[1], rgb[2], 255)


def draw_pixel_text(
    arr: np.ndarray,
    text: str,
    x0: int,
    y0: int,
    rgb: tuple[int, int, int],
    spacing: int = 1,
) -> None:
    """Stamp crisp 3x5 bitmap pixel text onto an RGBA NumPy array."""
    cursor = x0
    for ch in text:
        glyph = FONT_3X5.get(ch)
        if glyph is not None:
            draw_pixel_glyph(arr, glyph, cursor, y0, rgb)
            cursor += len(glyph[0]) + spacing
        else:
            cursor += 2


def export_1x_and_4x(
    img_1x: Image.Image,
    out_1x: Path,
    out_4x: Path,
    palette_hex: list[str],
) -> None:
    """Save palette-locked binary-alpha 1x PNG and 4x nearest-neighbor PNG."""
    clean_1x = quantize_rgba_to_palette(img_1x, palette_hex)
    out_1x.parent.mkdir(parents=True, exist_ok=True)
    out_4x.parent.mkdir(parents=True, exist_ok=True)
    clean_1x.save(out_1x, format="PNG")
    img_4x = clean_1x.resize((clean_1x.width * 4, clean_1x.height * 4), Image.Resampling.NEAREST)
    img_4x.save(out_4x, format="PNG")
