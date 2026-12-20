#!/usr/bin/env python3
"""Organic Feathered Angel Wing (Left) & Muscular Devil Bat Wing (Right) renderer (62x54).

Preserves the exact Growtopia DaVinci animation systematics and huge jump expansion:
  - Grounded (`default`): Proud wide folded silhouette (`dx ~ 37 px` per side, `~76 px` total span)
  - Airborne (`open_wide`, `flap_mid`, `flap_low`): Expands cleanly to `dx = 57 px` (`~116 px` span)
    and cycles dynamically through the airborne flap frames.

Unlike mechanical DaVinci wooden gliders, each wing uses dedicated organic anatomy:
  - `render_angel_wing_pose`: S-curved golden shoulder bone, layered covert plumes, and
    6-7 overlapping curved white-lavender primary feathers with warm golden tips.
  - `render_demon_wing_pose`: Muscular curved bat-arm with prominent hooked thumb-claw,
    S/C-curved bat-finger phalanges, and deeply scalloped ruby-crimson leather webs.
"""

from __future__ import annotations

import math

WING_W = 62
WING_H = 54
LEFT_ROOT = (59.0, 42.0)
RIGHT_ROOT = (2.0, 42.0)

# Exact pose keys consumed by generate_devil96_rig.py
ANGEL_POSES: dict[str, dict] = {
    "default": {
        "wrist": (18.0, -25.0),
        "arm_ctrl": (8.0, -7.0),
        "crest_end": (34.0, -8.0),
        "tips": [
            (37.0, +11.0),
            (34.0, +15.0),
            (29.0, +14.0),
            (24.0, +12.0),
            (18.0, +9.0),
            (12.0, +5.0),
        ],
        "bends": [-3.0, -2.5, -2.0, -1.5, -1.0, -0.5],
        "widths": [4.3, 4.1, 3.8, 3.6, 3.4, 3.1],
        "gold_tips": [True, True, True, False, False, False],
        "sparkle": False,
    },
    "open_wide": {
        "wrist": (25.0, -23.0),
        "arm_ctrl": (12.0, -9.0),
        "crest_end": (45.0, -24.0),
        "tips": [
            (57.0, -24.0),
            (54.0, -13.0),
            (49.0, -2.0),
            (43.0, +7.0),
            (34.0, +12.0),
            (25.0, +11.0),
            (15.0, +6.0),
        ],
        "bends": [-3.5, -3.0, -2.5, -2.0, -1.5, -1.0, -0.5],
        "widths": [4.4, 4.2, 4.0, 3.8, 3.6, 3.4, 3.1],
        "gold_tips": [True, True, True, True, False, False, False],
        "sparkle": True,
    },
    "flap_mid": {
        "wrist": (22.0, -24.0),
        "arm_ctrl": (11.0, -10.0),
        "crest_end": (40.0, -14.0),
        "tips": [
            (48.0, -9.0),
            (45.0, +1.0),
            (39.0, +9.0),
            (31.0, +13.0),
            (22.0, +11.0),
            (13.0, +5.0),
        ],
        "bends": [-4.0, -3.5, -2.5, -2.0, -1.5, -0.8],
        "widths": [4.3, 4.1, 3.9, 3.6, 3.4, 3.0],
        "gold_tips": [True, True, True, False, False, False],
        "sparkle": False,
    },
    "flap_low": {
        "wrist": (20.0, -24.0),
        "arm_ctrl": (10.0, -10.0),
        "crest_end": (33.0, -7.0),
        "tips": [
            (39.0, +3.0),
            (35.0, +10.0),
            (29.0, +13.0),
            (22.0, +12.0),
            (16.0, +9.0),
            (11.0, +4.0),
        ],
        "bends": [-3.5, -3.0, -2.5, -1.8, -1.2, -0.6],
        "widths": [4.2, 4.0, 3.8, 3.5, 3.3, 3.0],
        "gold_tips": [True, True, True, False, False, False],
        "sparkle": False,
    },
}

DEMON_POSES: dict[str, dict] = {
    "default": {
        "wrist": (19.0, -24.0),
        "arm_ctrl": (8.0, -9.0),
        "crest_mid": (31.0, -16.0),
        "outer_lead": True,
        "beak_tip": None,
        "tips": [
            (37.0, +14.0),
            (27.0, +12.0),
            (18.0, +8.0),
            (11.0, +3.0),
        ],
        "scallop": 0.27,
        "sparkle": False,
    },
    "open_wide": {
        "wrist": (26.0, -22.0),
        "arm_ctrl": (12.0, -9.0),
        "crest_mid": (43.0, -25.0),
        "outer_lead": False,
        "beak_tip": (57.0, -23.0),
        "tips": [
            (46.0, +6.0),
            (34.0, +13.0),
            (22.0, +10.0),
            (12.0, +3.0),
        ],
        "scallop": 0.28,
        "sparkle": True,
    },
    "flap_mid": {
        "wrist": (23.0, -24.0),
        "arm_ctrl": (11.0, -11.0),
        "crest_mid": (38.0, -18.0),
        "outer_lead": False,
        "beak_tip": (48.0, -9.0),
        "tips": [
            (40.0, +8.0),
            (30.0, +13.0),
            (20.0, +10.0),
            (11.0, +3.0),
        ],
        "scallop": 0.27,
        "sparkle": False,
    },
    "flap_low": {
        "wrist": (20.0, -24.0),
        "arm_ctrl": (9.0, -11.0),
        "crest_mid": (32.0, -13.0),
        "outer_lead": False,
        "beak_tip": (39.0, +3.0),
        "tips": [
            (32.0, +12.0),
            (21.0, +10.0),
            (11.0, +3.0),
        ],
        "scallop": 0.25,
        "sparkle": False,
    },
}

# Preserve DAVINCI_POSES export so generate_devil96_rig.py iterates cleanly
DAVINCI_POSES: dict[str, dict] = {k: ANGEL_POSES[k] for k in ("default", "open_wide", "flap_mid", "flap_low")}


def _qbez(p0: tuple[float, float], p1: tuple[float, float], p2: tuple[float, float], t: float) -> tuple[float, float]:
    u = 1.0 - t
    return (
        u * u * p0[0] + 2.0 * u * t * p1[0] + t * t * p2[0],
        u * u * p0[1] + 2.0 * u * t * p1[1] + t * t * p2[1],
    )


def _cbez(
    p0: tuple[float, float],
    p1: tuple[float, float],
    p2: tuple[float, float],
    p3: tuple[float, float],
    t: float,
) -> tuple[float, float]:
    u = 1.0 - t
    return (
        (u**3) * p0[0] + 3 * (u**2) * t * p1[0] + 3 * u * (t**2) * p2[0] + (t**3) * p3[0],
        (u**3) * p0[1] + 3 * (u**2) * t * p1[1] + 3 * u * (t**2) * p2[1] + (t**3) * p3[1],
    )


def _to_canvas(root: tuple[float, float], dx_out: float, dy: float, dir_sign: float) -> tuple[float, float]:
    return (root[0] + dir_sign * dx_out, root[1] + dy)


def _paint_disk(grid: list[list[str]], cx: float, cy: float, r: float, ch: str) -> None:
    h, w = len(grid), len(grid[0])
    ix0 = max(0, int(math.floor(cx - r - 1)))
    ix1 = min(w - 1, int(math.ceil(cx + r + 1)))
    iy0 = max(0, int(math.floor(cy - r - 1)))
    iy1 = min(h - 1, int(math.ceil(cy + r + 1)))
    r2 = r * r
    for y in range(iy0, iy1 + 1):
        for x in range(ix0, ix1 + 1):
            if (x - cx) ** 2 + (y - cy) ** 2 <= r2:
                grid[y][x] = ch


def _fill_poly(grid: list[list[str]], poly: list[tuple[float, float]], shade_fn) -> None:
    h, w = len(grid), len(grid[0])
    min_y = max(0, int(math.floor(min(p[1] for p in poly))))
    max_y = min(h - 1, int(math.ceil(max(p[1] for p in poly))))
    n = len(poly)
    for y in range(min_y, max_y + 1):
        sy = y + 0.21
        xs: list[float] = []
        for i in range(n):
            x0, y0 = poly[i]
            x1, y1 = poly[(i + 1) % n]
            if (y0 <= sy < y1) or (y1 <= sy < y0):
                xs.append(x0 + (sy - y0) * (x1 - x0) / (y1 - y0))
        xs.sort()
        for k in range(0, len(xs) - 1, 2):
            xa = max(0, int(math.ceil(xs[k] - 0.45)))
            xb = min(w - 1, int(math.floor(xs[k + 1] + 0.45)))
            for x in range(xa, xb + 1):
                c = shade_fn(x, y)
                if c and c != ".":
                    grid[y][x] = c


def _close_pinholes(grid: list[list[str]]) -> None:
    h, w = len(grid), len(grid[0])
    changes: list[tuple[int, int, str]] = []
    for y in range(1, h - 1):
        for x in range(1, w - 1):
            if grid[y][x] == ".":
                n4 = [grid[y - 1][x], grid[y + 1][x], grid[y][x - 1], grid[y][x + 1]]
                occ = [c for c in n4 if c != "."]
                if len(occ) >= 3:
                    changes.append((y, x, max(sorted(set(occ)), key=occ.count)))
    for y, x, c in changes:
        grid[y][x] = c


def _remove_small_islands(grid: list[list[str]], min_size: int = 12) -> None:
    h, w = len(grid), len(grid[0])
    vis = [[False] * w for _ in range(h)]
    for y in range(h):
        for x in range(w):
            if grid[y][x] != "." and not vis[y][x]:
                stack = [(y, x)]
                vis[y][x] = True
                pts = []
                while stack:
                    cy, cx = stack.pop()
                    pts.append((cy, cx))
                    for dy in (-1, 0, 1):
                        for dx in (-1, 0, 1):
                            if dy == 0 and dx == 0:
                                continue
                            ny, nx = cy + dy, cx + dx
                            if 0 <= ny < h and 0 <= nx < w and grid[ny][nx] != "." and not vis[ny][nx]:
                                vis[ny][nx] = True
                                stack.append((ny, nx))
                if len(pts) < min_size:
                    for py, px in pts:
                        grid[py][px] = "."


def _prune_thin_spurs(grid: list[list[str]]) -> None:
    h, w = len(grid), len(grid[0])
    for _ in range(2):
        rem: list[tuple[int, int]] = []
        for y in range(1, h - 1):
            for x in range(1, w - 1):
                if grid[y][x] != ".":
                    n4 = sum(1 for dy, dx in ((-1, 0), (1, 0), (0, -1), (0, 1)) if grid[y + dy][x + dx] != ".")
                    if n4 <= 1:
                        rem.append((y, x))
        for y, x in rem:
            grid[y][x] = "."


def _outline_exterior(
    grid: list[list[str]],
    outline: str = "k",
    ignore_x_ge: int | None = None,
    ignore_x_le: int | None = None,
) -> None:
    h, w = len(grid), len(grid[0])
    rim: list[tuple[int, int]] = []
    for y in range(h):
        for x in range(w):
            if grid[y][x] == ".":
                continue
            if ignore_x_ge is not None and x >= ignore_x_ge:
                continue
            if ignore_x_le is not None and x <= ignore_x_le:
                continue
            for dy, dx in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                ny, nx = y + dy, x + dx
                if ny < 0 or ny >= h or nx < 0 or nx >= w or grid[ny][nx] == ".":
                    rim.append((y, x))
                    break
    for y, x in rim:
        grid[y][x] = outline


def _clean_doubles(grid: list[list[str]], outline: str = "k") -> None:
    h, w = len(grid), len(grid[0])
    clr: list[tuple[int, int]] = []
    for y in range(1, h - 1):
        for x in range(1, w - 1):
            if grid[y][x] != outline:
                continue
            n, s, e, w_ = grid[y - 1][x], grid[y + 1][x], grid[y][x + 1], grid[y][x - 1]
            if n == "." and w_ == "." and s == outline and e == outline and grid[y + 1][x + 1] != ".":
                clr.append((y, x))
            elif n == "." and e == "." and s == outline and w_ == outline and grid[y + 1][x - 1] != ".":
                clr.append((y, x))
            elif s == "." and w_ == "." and n == outline and e == outline and grid[y - 1][x + 1] != ".":
                clr.append((y, x))
            elif s == "." and e == "." and n == outline and w_ == outline and grid[y - 1][x - 1] != ".":
                clr.append((y, x))
    for y, x in clr:
        grid[y][x] = "."


def _paint_feather_blade(
    grid: list[list[str]],
    base_pt: tuple[float, float],
    ctrl_pt: tuple[float, float],
    tip_pt: tuple[float, float],
    half_w: float,
    top_clip_fn,
    gold_tip: bool = False,
    is_covert: bool = False,
) -> None:
    """Paint one organic curved angel feather blade with 225-deg lighting & warm gold tip."""
    h, w = len(grid), len(grid[0])
    steps = 56
    pts = [_qbez(base_pt, ctrl_pt, tip_pt, i / steps) for i in range(steps + 1)]
    x0 = max(0, int(math.floor(min(p[0] for p in pts) - half_w - 2)))
    x1 = min(w - 1, int(math.ceil(max(p[0] for p in pts) + half_w + 2)))
    y0 = max(0, int(math.floor(min(p[1] for p in pts) - half_w - 2)))
    y1 = min(h - 1, int(math.ceil(max(p[1] for p in pts) + half_w + 2)))

    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            if y < top_clip_fn(x) - 0.3:
                continue
            best_d2, best_i = 1e9, 0
            for i, (px, py) in enumerate(pts):
                d2 = (x - px) ** 2 + (y - py) ** 2
                if d2 < best_d2:
                    best_d2 = d2
                    best_i = i
            t = best_i / steps
            if t < 0.28:
                prof = 1.06
            elif t < 0.68:
                prof = 1.0 - 0.12 * ((t - 0.28) / 0.40)
            else:
                u = (t - 0.68) / 0.32
                prof = max(0.32, 0.88 * math.sqrt(max(0.0, 1.0 - u * u * 0.84)))
            r_here = half_w * prof
            d = math.sqrt(best_d2)
            if d > r_here:
                continue
            px, py = pts[best_i]
            nx, ny = x - px, y - py
            light = (nx * -0.707 + ny * -0.707) / max(0.5, r_here)
            edge = d / max(0.5, r_here)

            # Subtle feather notch separation only on outer trailing edge
            if edge > 0.78 and ny > 0.25 and t > 0.62:
                grid[y][x] = "a"
                continue

            if gold_tip and t >= 0.82:
                if t >= 0.91 and light > -0.1:
                    grid[y][x] = "W"
                elif light > 0.0:
                    grid[y][x] = "Y"
                else:
                    grid[y][x] = "y"
            else:
                if light > 0.20 and (is_covert or t < 0.84):
                    grid[y][x] = "w"
                elif light > -0.24:
                    grid[y][x] = "p"
                else:
                    grid[y][x] = "A"


def render_angel_wing_pose(pose_name: str) -> list[list[str]]:
    """Render 62x54 Left Angel Wing with organic curved golden wingbone & tiered white plumage."""
    spec = ANGEL_POSES[pose_name]
    grid = [["." for _ in range(WING_W)] for _ in range(WING_H)]
    s_pt = LEFT_ROOT
    w_pt = _to_canvas(LEFT_ROOT, spec["wrist"][0], spec["wrist"][1], -1.0)
    a_ctrl = _to_canvas(LEFT_ROOT, spec["arm_ctrl"][0], spec["arm_ctrl"][1], -1.0)
    c_end = _to_canvas(LEFT_ROOT, spec["crest_end"][0], spec["crest_end"][1], -1.0)
    tips = [_to_canvas(LEFT_ROOT, dx, dy, -1.0) for dx, dy in spec["tips"]]
    bends = spec["bends"]
    widths = spec["widths"]
    golds = spec["gold_tips"]

    # Build continuous upper crest boundary (S -> wrist -> leading crest/tip) so plumage stays seamlessly unified
    shoulder_arm = [_qbez(s_pt, a_ctrl, w_pt, i / 36.0) for i in range(37)]
    outer_lead_ctrl = ((w_pt[0] + c_end[0]) * 0.5, min(w_pt[1], c_end[1]) - 3.5)
    upper_crest = [_qbez(w_pt, outer_lead_ctrl, c_end, i / 36.0) for i in range(1, 37)]
    t0 = tips[0]
    if math.hypot(t0[0] - c_end[0], t0[1] - c_end[1]) > 2.0:
        tip_ctrl = ((c_end[0] + t0[0]) * 0.5, min(c_end[1], t0[1]) - 1.5)
        upper_crest.extend(_qbez(c_end, tip_ctrl, t0, i / 20.0) for i in range(1, 21))
    top_pts = shoulder_arm + upper_crest

    top_map_y: dict[int, float] = {}
    for px, py in top_pts:
        ix = int(round(px))
        if ix not in top_map_y or py < top_map_y[ix]:
            top_map_y[ix] = py

    def top_clip(x: int) -> float:
        if not top_map_y:
            return 0.0
        if x in top_map_y:
            return top_map_y[x]
        keys = sorted(top_map_y.keys())
        if x < keys[0]:
            return top_map_y[keys[0]] + 2.0
        if x > keys[-1]:
            return top_map_y[keys[-1]] + 2.0
        for k0, k1 in zip(keys, keys[1:]):
            if k0 <= x <= k1:
                f = (x - k0) / max(1, k1 - k0)
                return top_map_y[k0] * (1.0 - f) + top_map_y[k1] * f
        return 0.0

    # Solid inner wing web under primaries & coverts so zero holes show on bright clouds
    web_poly = list(shoulder_arm[::2]) + list(upper_crest[::3])
    for tp in tips:
        web_poly.append((w_pt[0] + (tp[0] - w_pt[0]) * 0.65, w_pt[1] + (tp[1] - w_pt[1]) * 0.65))
    web_poly.append((s_pt[0] - 4.0, s_pt[1] + 2.0))
    _fill_poly(grid, web_poly, lambda x, y: "p" if y < w_pt[1] + 18 else "A")

    # 1. Primary Flight Feathers (inner -> outer so outer primary blades overlap cleanly on top)
    n_f = len(tips)
    for i in range(n_f - 1, -1, -1):
        tp = tips[i]
        u = 0.25 + 0.72 * (1.0 - i / max(1, n_f - 1))
        bp = _qbez(w_pt, outer_lead_ctrl, c_end, u) if i <= 2 else _qbez(s_pt, a_ctrl, w_pt, 0.35 + 0.65 * (1.0 - i / n_f))
        cp = ((bp[0] + tp[0]) * 0.5 + 1.5, (bp[1] + tp[1]) * 0.5 + bends[i])
        _paint_feather_blade(grid, bp, cp, tp, widths[i], top_clip, gold_tip=golds[i], is_covert=False)

    # 2. Secondary & Upper Covert Plumes (warm ivory + subtle golden trim tucked cleanly below wingbone)
    for i in range(n_f - 2, -1, -1):
        tp = tips[i]
        u = 0.30 + 0.66 * (1.0 - i / max(1, n_f - 1))
        bp = _qbez(s_pt, a_ctrl, w_pt, u) if i > 1 else _qbez(w_pt, outer_lead_ctrl, c_end, (1 - i) * 0.35)
        ctp = (bp[0] + (tp[0] - bp[0]) * 0.50, bp[1] + (tp[1] - bp[1]) * 0.50)
        ccp = ((bp[0] + ctp[0]) * 0.5 + 1.0, (bp[1] + ctp[1]) * 0.5 + bends[i] * 0.6)
        _paint_feather_blade(grid, bp, ccp, ctp, max(2.6, widths[i] - 0.8), top_clip, gold_tip=False, is_covert=True)

    # 3. Sculpted S-Curved Golden Angel Wingbone along shoulder & leading crest (S -> wrist -> crest_end)
    golden_spine = shoulder_arm + upper_crest[:36]
    total_sp = max(1, len(golden_spine) - 1)
    for i, (ax, ay) in enumerate(golden_spine):
        u = i / total_sp
        rad = 2.55 if u < 0.55 else 2.55 * (1.0 - (u - 0.55) / 0.45 * 0.58)
        _paint_disk(grid, ax + 0.3, ay + 1.2, rad, "d")
        _paint_disk(grid, ax, ay + 0.6, rad * 0.86, "G")
        _paint_disk(grid, ax - 0.3, ay + 0.1, rad * 0.68, "y")
        _paint_disk(grid, ax - 0.5, ay - 0.3, max(0.7, rad * 0.44), "Y")
        if 0.15 < u < 0.72:
            _paint_disk(grid, ax - 0.7, ay - 0.5, 0.75, "W")

    # Root harness anchor behind shoulder/collar
    for y in range(int(s_pt[1]) - 5, int(s_pt[1]) + 2):
        for x in range(int(s_pt[0]) - 5, WING_W):
            grid[y][x] = "y" if y < int(s_pt[1]) - 2 else ("p" if y < int(s_pt[1]) else "A")

    _close_pinholes(grid)
    _remove_small_islands(grid, 14)
    _prune_thin_spurs(grid)
    _outline_exterior(grid, outline="k", ignore_x_ge=WING_W - 2)
    _clean_doubles(grid, outline="k")
    return grid


def render_demon_wing_pose(pose_name: str) -> list[list[str]]:
    """Render 62x54 Right Demon Bat Wing with curved phalanges, thumb-claw & scalloped crimson web."""
    spec = DEMON_POSES[pose_name]
    grid = [["." for _ in range(WING_W)] for _ in range(WING_H)]
    s_pt = RIGHT_ROOT
    w_pt = _to_canvas(RIGHT_ROOT, spec["wrist"][0], spec["wrist"][1], +1.0)
    a_ctrl = _to_canvas(RIGHT_ROOT, spec["arm_ctrl"][0], spec["arm_ctrl"][1], +1.0)
    c_mid = _to_canvas(RIGHT_ROOT, spec["crest_mid"][0], spec["crest_mid"][1], +1.0)
    tips = [_to_canvas(RIGHT_ROOT, dx, dy, +1.0) for dx, dy in spec["tips"]]

    arm_curve = [_qbez(s_pt, a_ctrl, w_pt, i / 36.0) for i in range(37)]
    ribs: list[list[tuple[float, float]]] = []

    if spec["outer_lead"]:
        # Default gothic bat cape: leading rib sweeps gracefully from wrist -> c_mid -> lowest outer claw tips[0]
        lead_curve = [_qbez(w_pt, c_mid, tips[0], i / 40.0) for i in range(41)]
        ribs.append(lead_curve)
        for idx, tp in enumerate(tips[1:], start=1):
            if idx < len(tips) - 1:
                ctrl = ((w_pt[0] + tp[0]) * 0.5 + 2.8, (w_pt[1] + tp[1]) * 0.5 - 1.5)
                ribs.append([_qbez(w_pt, ctrl, tp, i / 40.0) for i in range(41)])
            else:
                s_in = (s_pt[0] + 4.5, s_pt[1] - 2.5)
                ctrl = ((s_in[0] + tp[0]) * 0.5 + 1.5, (s_in[1] + tp[1]) * 0.5 - 1.0)
                ribs.append([_qbez(s_in, ctrl, tp, i / 40.0) for i in range(41)])
    else:
        # Airborne bat glider wing: muscular leading bat spar W -> crest_mid -> far outer beak_tip,
        # concave crescent outer web to tips[0], and curved phalanges fanning across tips[0..n]!
        beak_pt = _to_canvas(RIGHT_ROOT, spec["beak_tip"][0], spec["beak_tip"][1], +1.0)
        lead_curve = [_qbez(w_pt, c_mid, beak_pt, i / 40.0) for i in range(41)]
        outer_trail_ctrl = (beak_pt[0] - 6.8, (beak_pt[1] + tips[0][1]) * 0.5 - 1.8)
        outer_trail_curve = [_qbez(beak_pt, outer_trail_ctrl, tips[0], i / 36.0) for i in range(37)]

        for idx, tp in enumerate(tips):
            if idx < len(tips) - 1:
                # Curved C/S bat-finger contour instead of stiff straight spokes
                swell = 3.2 if idx == 0 else (2.4 if idx == 1 else 1.5)
                ctrl = ((w_pt[0] + tp[0]) * 0.5 + swell, (w_pt[1] + tp[1]) * 0.5 - 2.2)
                ribs.append([_qbez(w_pt, ctrl, tp, i / 40.0) for i in range(41)])
            else:
                s_in = (s_pt[0] + 5.0, s_pt[1] - 2.0)
                ctrl = ((s_in[0] + tp[0]) * 0.5 + 1.2, (s_in[1] + tp[1]) * 0.5 - 1.0)
                ribs.append([_qbez(s_in, ctrl, tp, i / 40.0) for i in range(41)])

        # Outer crescent leather web
        outer_sail = list(lead_curve) + list(outer_trail_curve[1:]) + list(reversed(ribs[0]))
        _fill_poly(
            grid,
            outer_sail,
            lambda x, y: "e" if y < w_pt[1] + 9 else ("R" if y < tips[0][1] - 4 else "r"),
        )

    # Interior deeply-scalloped crimson bat membrane panels between curved bat-fingers
    scallop = float(spec["scallop"])
    for pi in range(len(ribs) - 1):
        ra, rb = ribs[pi], ribs[pi + 1]
        poly = list(ra[:39])
        ma, mb = ra[38], rb[38]
        span = math.hypot(mb[0] - ma[0], mb[1] - ma[1])
        mid = ((ma[0] + mb[0]) * 0.5, (ma[1] + mb[1]) * 0.5)
        to_w = (w_pt[0] - mid[0], w_pt[1] - mid[1])
        tw = math.hypot(to_w[0], to_w[1]) or 1.0
        ux, uy = to_w[0] / tw, to_w[1] / tw
        for j in range(1, 16):
            u = j / 16.0
            bx = ma[0] + (mb[0] - ma[0]) * u
            by = ma[1] + (mb[1] - ma[1]) * u
            lift = span * scallop * math.sin(math.pi * u)
            poly.append((bx + ux * lift, by + uy * lift))
        poly.extend(reversed(rb[:39]))

        def _bat_shade(x: int, y: int, _pi=pi) -> str:
            d_w = math.hypot(x - w_pt[0], y - w_pt[1])
            if y > tips[min(1, len(tips) - 1)][1] - 3:
                return "r"
            if d_w < 13.0 or (_pi == 0 and y < w_pt[1] + 10.0):
                return "e"
            return "R"

        _fill_poly(grid, poly, _bat_shade)

    # Inner shoulder leather fold
    inner_poly = list(arm_curve) + list(ribs[-2][:26:2]) + list(reversed(ribs[-1][:26:2])) + [s_pt]
    _fill_poly(grid, inner_poly, lambda x, y: "e" if y < w_pt[1] + 10 else ("R" if y < s_pt[1] - 4 else "r"))

    # Paint curved muscular bat-arm (S -> wrist), prominent hooked thumb-claw & curved finger bones
    for i, (bx, by) in enumerate(arm_curve):
        u = i / 36.0
        rad = 2.4 - 0.15 * u
        _paint_disk(grid, bx + 0.3, by + 0.6, rad, "v")
        _paint_disk(grid, bx, by + 0.2, rad * 0.78, "r")
        _paint_disk(grid, bx - 0.2, by - 0.4, rad * 0.54, "R")
        if 0.18 < u < 0.88:
            _paint_disk(grid, bx - 0.4, by - 0.6, 0.75, "e")

    # Prominent 2-segment hooked thumb-claw at wrist apex W
    claw_mid = (w_pt[0] + 1.0, w_pt[1] - 3.6)
    claw_tip = (w_pt[0] + 3.2, w_pt[1] - 6.2)
    claw_pts = [_qbez(w_pt, claw_mid, claw_tip, i / 12.0) for i in range(13)]
    for i, (cx, cy) in enumerate(claw_pts):
        u = i / 12.0
        _paint_disk(grid, cx + 0.2, cy + 0.3, 1.55 * (1.0 - 0.42 * u), "v" if u < 0.35 else "r")
        _paint_disk(grid, cx - 0.2, cy - 0.2, 1.0 * (1.0 - 0.35 * u), "R" if u < 0.55 else "e")

    # Leading bat-wing spar & curved interior bat-finger phalanges
    if not spec["outer_lead"]:
        for i, (lx, ly) in enumerate(lead_curve):
            u = i / 40.0
            rad = 2.15 * (1.0 - 0.34 * u)
            _paint_disk(grid, lx + 0.25, ly + 0.55, rad, "v" if u < 0.45 else "r")
            _paint_disk(grid, lx, ly + 0.15, rad * 0.75, "r" if u > 0.7 else "R")
            _paint_disk(grid, lx - 0.25, ly - 0.35, max(0.65, rad * 0.5), "e" if u < 0.72 else "R")

    for idx, rib in enumerate(ribs):
        is_main = idx == 0
        for i, (rx, ry) in enumerate(rib[:-2]):
            u = i / max(1, len(rib) - 3)
            rad = (1.95 if is_main else 1.45) * (1.0 - 0.32 * u)
            _paint_disk(grid, rx + 0.25, ry + 0.3, rad, "r")
            if u < 0.78:
                _paint_disk(grid, rx - 0.25, ry - 0.25, max(0.65, rad * 0.6), "R" if not is_main else "e")

    # Solid root anchor behind collar/torso
    for y in range(int(s_pt[1]) - 5, int(s_pt[1]) + 2):
        for x in range(0, int(s_pt[0]) + 5):
            grid[y][x] = "R" if y < int(s_pt[1]) - 1 else "r"

    _close_pinholes(grid)
    _remove_small_islands(grid, 14)
    _prune_thin_spurs(grid)
    _outline_exterior(grid, outline="k", ignore_x_le=1)
    _clean_doubles(grid, outline="k")
    return grid
