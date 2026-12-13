#!/usr/bin/env python3
"""Hand-crafted modular pixel-art builder for Devil's slim torso, normal human chibi legs,
natural hanging/bent arms with clenched fists, and long maximal Excalibur & Demon Greatswords.

All parts use purely crisp pixel-art geometry and the locked 39-color palette in `devil96_palette.py`.
"""

from __future__ import annotations

import math
from typing import Callable

# ---------------------------------------------------------------------------
# Hand-crafted 18x18 slim tailored suit torso (world origin (56, 85), z = 5)
# ---------------------------------------------------------------------------
# Centered cleanly under head_idle0 (chin center at world x=65):
#   - Col 0..5  (world 56..61): sleek viewer-left charcoal jacket panel + lapel
#   - Col 6..12 (world 62..68): crisp snow-white dress shirt + slim black tie at col 9 (world 65)
#   - Col 13..17(world 69..73): sleek viewer-right charcoal jacket panel
#   - Waist hem aligns flush over the 57..72 trouser hips (ZERO boxy overhang!)
TORSO_ROWS: list[str] = [
    ".kguunkcckcckknuk.",
    "kguunnkcwwkwwcknuk",
    "kgnnunkcwwkwwcknnk",
    "kunnunkcwnknwcknnk",
    "kunnnnkwwnknwwknnk",
    "knnnunkwwnknwwknnk",
    "knnnunkwwnknwwknnk",
    "knnnunkwwnknwwknnk",
    "knnggnkwwnknwwknnk",
    "kunnunkwwnknwwknnk",
    "knnnnnkwwnknwwknnk",
    "knnnnnknwnknwnknnk",
    "knnnnnknnwkwnnknnk",
    "kunnnnknlmmmlnknnk",
    "kunnnnknnlwlnnknnk",
    "kknnnnknnnknnnknnk",
    ".knnnnknnnknnnknk.",
    "..kkkkkkkkkkkkkk..",
]


def _blank_grid(w: int, h: int) -> list[list[str]]:
    return [["." for _ in range(w)] for _ in range(h)]


def _set_px(grid: list[list[str]], x: int, y: int, ch: str) -> None:
    if 0 <= y < len(grid) and 0 <= x < len(grid[0]):
        grid[y][x] = ch


def _draw_capsule(
    grid: list[list[str]],
    p0: tuple[float, float],
    p1: tuple[float, float],
    r0: float,
    r1: float,
    shader: Callable[[float, float, float, float], str],
) -> None:
    """Fill a clean pixel capsule from p0 (radius r0) to p1 (radius r1)."""
    x0, y0 = p0
    x1, y1 = p1
    dx = x1 - x0
    dy = y1 - y0
    len_sq = dx * dx + dy * dy
    max_r = max(r0, r1) + 1.5
    min_x = max(0, int(math.floor(min(x0, x1) - max_r)))
    max_x = min(len(grid[0]) - 1, int(math.ceil(max(x0, x1) + max_r)))
    min_y = max(0, int(math.floor(min(y0, y1) - max_r)))
    max_y = min(len(grid) - 1, int(math.ceil(max(y0, y1) + max_r)))

    for py in range(min_y, max_y + 1):
        for px in range(min_x, max_x + 1):
            cx = px + 0.5
            cy = py + 0.5
            if len_sq <= 1e-6:
                t = 0.0
            else:
                t = max(0.0, min(1.0, ((cx - x0) * dx + (cy - y0) * dy) / len_sq))
            proj_x = x0 + t * dx
            proj_y = y0 + t * dy
            dist = math.hypot(cx - proj_x, cy - proj_y)
            r = r0 + (r1 - r0) * t
            if dist <= r:
                nx = (cx - proj_x) / max(r, 1e-4)
                ny = (cy - proj_y) / max(r, 1e-4)
                light = -(nx * 0.65 + ny * 0.76)
                grid[py][px] = shader(t, dist / max(r, 1e-4), light, (cx - proj_x))


def _apply_outline(
    grid: list[list[str]],
    outline_ch: str = "k",
    skip_ch: set[str] | None = None,
) -> None:
    """Add a crisp 1px 4-connected dark outline on empty pixels bordering solid fill."""
    h = len(grid)
    w = len(grid[0])
    to_mark: list[tuple[int, int]] = []
    for y in range(h):
        for x in range(w):
            if grid[y][x] != ".":
                continue
            for dy, dx in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                ny, nx = y + dy, x + dx
                if 0 <= ny < h and 0 <= nx < w:
                    nb = grid[ny][nx]
                    if nb != "." and (skip_ch is None or nb not in skip_ch):
                        to_mark.append((y, x))
                        break
    for y, x in to_mark:
        grid[y][x] = outline_ch


def _stamp_shoe(
    grid: list[list[str]],
    ankle_xy: tuple[float, float],
    shoe_dir: int,
    grounded: bool = False,
    is_front: bool = True,
) -> None:
    """Draw a crisp 4px-tall tailored dress shoe grounded at row 15 (world y=117)."""
    ax = int(round(ankle_xy[0]))
    ay = int(round(ankle_xy[1]))
    h = len(grid)
    sole_y = (h - 1) if grounded else min(h - 1, ay + 3)

    vamp_mid = "u" if is_front else "n"
    toe_glint = "g" if is_front else "u"

    if shoe_dir >= 0:
        spans = [
            (sole_y - 3, -2, 3),
            (sole_y - 2, -2, 4),
            (sole_y - 1, -2, 5),
            (sole_y, -2, 5),
        ]
        for row_y, x_start, x_end in spans:
            for dx in range(x_start, x_end + 1):
                if row_y == sole_y:
                    ch = "k"
                elif row_y == sole_y - 1:
                    if dx in (x_start, x_end):
                        ch = "k"
                    elif dx >= x_end - 2:
                        ch = vamp_mid
                    else:
                        ch = "n"
                elif row_y == sole_y - 2:
                    if dx in (x_start, x_end):
                        ch = "k"
                    elif dx >= 1:
                        ch = toe_glint
                    else:
                        ch = vamp_mid
                else:
                    if dx in (x_start, x_end):
                        ch = "k"
                    elif dx >= 0:
                        ch = vamp_mid
                    else:
                        ch = "n"
                _set_px(grid, ax + dx, row_y, ch)
        _set_px(grid, ax + 3, sole_y - 1, toe_glint)
        _set_px(grid, ax + 1, sole_y, "n")
    else:
        spans = [
            (sole_y - 3, -3, 2),
            (sole_y - 2, -4, 2),
            (sole_y - 1, -5, 2),
            (sole_y, -5, 2),
        ]
        for row_y, x_start, x_end in spans:
            for dx in range(x_start, x_end + 1):
                if row_y == sole_y:
                    ch = "k"
                elif row_y == sole_y - 1:
                    if dx in (x_start, x_end):
                        ch = "k"
                    elif dx <= x_start + 2:
                        ch = vamp_mid
                    else:
                        ch = "n"
                elif row_y == sole_y - 2:
                    if dx in (x_start, x_end):
                        ch = "k"
                    elif dx <= -1:
                        ch = toe_glint
                    else:
                        ch = vamp_mid
                else:
                    if dx in (x_start, x_end):
                        ch = "k"
                    elif dx <= 0:
                        ch = vamp_mid
                    else:
                        ch = "n"
                _set_px(grid, ax + dx, row_y, ch)
        _set_px(grid, ax - 3, sole_y - 1, toe_glint)
        _set_px(grid, ax - 1, sole_y, "n")


def _draw_leg_item(
    hip: tuple[float, float],
    knee: tuple[float, float],
    ankle: tuple[float, float],
    shoe_dir: int,
    grounded: bool,
    is_front: bool,
) -> list[list[str]]:
    """Render one sturdy articulated chibi trouser leg + dress shoe on a 28x16 grid."""
    grid = _blank_grid(28, 16)

    def leg_shader(_t: float, rad_n: float, light: float, perp: float) -> str:
        if is_front:
            if abs(perp) < 0.7 and rad_n < 0.45 and light > -0.1:
                return "g"
            if light > 0.25 and rad_n < 0.78:
                return "g"
            if light > -0.15:
                return "u"
            return "n"
        else:
            if light > 0.22 and rad_n < 0.72:
                return "u"
            return "n"

    _draw_capsule(grid, hip, knee, 2.65, 2.40, leg_shader)
    _draw_capsule(grid, knee, ankle, 2.35, 2.10, leg_shader)
    _apply_outline(grid, "k")
    _stamp_shoe(grid, ankle, shoe_dir=shoe_dir, grounded=grounded, is_front=is_front)
    _apply_outline(grid, "k")
    return grid


# ---------------------------------------------------------------------------
# Anatomically normal chibi legs (28x16 at leg_xy=(51, 102) -> world center 64.5)
# Hips flush under 18px torso (56..73); human knees ALWAYS bend forward (+x)!
# ---------------------------------------------------------------------------
LEG_POSES: dict[str, dict[str, tuple]] = {
    # (hip, knee, ankle, shoe_dir, grounded)
    "idle0": {
        "back": ((9.5, 2.0), (9.4, 7.2), (8.8, 12.2), -1, True),
        "front": ((17.5, 2.0), (18.0, 7.2), (18.2, 12.2), +1, True),
    },
    "walk_0": {
        # Contact R: back trailing with forward knee, front forward strike
        "back": ((11.5, 2.0), (10.5, 7.2), (7.5, 12.2), +1, True),
        "front": ((16.0, 2.0), (18.5, 7.0), (20.2, 12.2), +1, True),
    },
    "walk_1": {
        # Down R: back heel lifting, front planted with slight knee flex
        "back": ((11.8, 2.0), (11.5, 7.2), (9.0, 11.2), +1, False),
        "front": ((15.5, 2.0), (17.4, 7.2), (17.6, 12.2), +1, True),
    },
    "walk_2": {
        # Passing R: back knee lifted cleanly forward (>), front vertical support pillar
        "back": ((12.5, 2.0), (15.2, 6.4), (12.8, 10.4), +1, False),
        "front": ((14.5, 2.0), (14.8, 7.2), (14.5, 12.2), +1, True),
    },
    "walk_3": {
        # Up/Reach R: back extending forward, front pushing off with forward knee
        "back": ((13.8, 2.0), (16.8, 6.6), (18.4, 11.0), +1, False),
        "front": ((13.0, 2.0), (12.4, 7.2), (10.5, 12.2), +1, True),
    },
    "walk_4": {
        # Opposite Contact L: back forward strike, front trailing with forward knee
        "back": ((15.5, 2.0), (18.0, 7.0), (19.8, 12.2), +1, True),
        "front": ((11.8, 2.0), (10.8, 7.2), (7.8, 12.2), +1, True),
    },
    "walk_5": {
        # Opposite Down L: back planted with flex, front heel lifting
        "back": ((15.2, 2.0), (17.0, 7.2), (17.4, 12.2), +1, True),
        "front": ((12.0, 2.0), (11.8, 7.2), (9.2, 11.2), +1, False),
    },
    "walk_6": {
        # Opposite Passing L: back vertical pillar, front knee lifted cleanly forward (>)
        "back": ((14.2, 2.0), (14.5, 7.2), (14.2, 12.2), +1, True),
        "front": ((13.0, 2.0), (15.8, 6.4), (13.4, 10.4), +1, False),
    },
    "walk_7": {
        # Opposite Up/Reach L: back pushing off with forward knee, front extending forward
        "back": ((12.8, 2.0), (12.2, 7.2), (10.2, 12.2), +1, True),
        "front": ((14.0, 2.0), (17.0, 6.6), (18.6, 11.0), +1, False),
    },
    "crouch": {
        "back": ((9.8, 3.0), (10.4, 7.8), (8.2, 12.2), -1, True),
        "front": ((17.2, 3.0), (19.4, 7.8), (18.6, 12.2), +1, True),
    },
    "jump": {
        "back": ((10.0, 2.0), (9.8, 6.0), (7.2, 9.6), +1, False),
        "front": ((16.8, 2.0), (19.6, 6.6), (18.8, 11.4), +1, False),
    },
    "fall_0": {
        "back": ((10.0, 2.0), (10.2, 6.4), (7.8, 10.2), +1, False),
        "front": ((16.8, 2.0), (19.2, 6.8), (18.6, 11.6), +1, False),
    },
    "fall_1": {
        "back": ((10.0, 2.0), (9.6, 5.8), (7.0, 9.4), +1, False),
        "front": ((16.8, 2.0), (19.8, 6.2), (19.2, 10.8), +1, False),
    },
    "slash": {
        "back": ((9.6, 2.4), (9.2, 7.4), (5.8, 12.2), +1, True),
        "front": ((17.2, 2.4), (20.8, 7.4), (21.2, 12.2), +1, True),
    },
}


def render_torso() -> list[list[str]]:
    """Return the sleek 18x18 tailored suit torso with centered white shirt, black tie, and belt."""
    return [list(r) for r in TORSO_ROWS]


def render_leg_back(pose: str) -> list[list[str]]:
    """Render the independent viewer-left (back) trouser leg + shoe for `pose`."""
    hip, knee, ankle, shoe_dir, grounded = LEG_POSES[pose]["back"]
    return _draw_leg_item(hip, knee, ankle, shoe_dir, grounded, is_front=False)


def render_leg_front(pose: str) -> list[list[str]]:
    """Render the independent viewer-right (front) trouser leg + shoe for `pose`."""
    hip, knee, ankle, shoe_dir, grounded = LEG_POSES[pose]["front"]
    return _draw_leg_item(hip, knee, ankle, shoe_dir, grounded, is_front=True)


# ---------------------------------------------------------------------------
# Natural Hanging & Elbow-Bent Arms with Clenched Gripping Fists
# Always drawn ON TOP OF sword handles so sword grips sit strictly BEHIND fists!
# ---------------------------------------------------------------------------
def _draw_arm_item(
    w: int,
    h: int,
    shoulder: tuple[float, float],
    elbow: tuple[float, float],
    wrist: tuple[float, float],
    fist_offset: tuple[float, float],
    is_front: bool,
) -> tuple[list[list[str]], tuple[int, int], tuple[int, int]]:
    grid = _blank_grid(w, h)

    def sleeve_shader(t: float, rad_n: float, light: float, _perp: float) -> str:
        if t > 0.87:
            return "w" if light > 0.0 else "c"
        if is_front:
            if light > 0.32 and rad_n < 0.78:
                return "g"
            if light > -0.10:
                return "u"
            return "n"
        else:
            if light > 0.22 and rad_n < 0.78:
                return "u"
            return "n"

    _draw_capsule(grid, shoulder, elbow, 2.00, 1.85, sleeve_shader)
    _draw_capsule(grid, elbow, wrist, 1.80, 1.65, sleeve_shader)

    # Crisp 1px white dress-shirt cuff band at wrist
    ux = wrist[0] - elbow[0]
    uy = wrist[1] - elbow[1]
    ulen = max(1e-4, math.hypot(ux, uy))
    ux_n, uy_n = ux / ulen, uy / ulen
    px_dir, py_dir = -uy_n, ux_n
    for s in (-1.0, 0.0, 1.0):
        cx = int(round(wrist[0] + px_dir * s))
        cy = int(round(wrist[1] + py_dir * s))
        if 0 <= cy < h and 0 <= cx < w and grid[cy][cx] != ".":
            grid[cy][cx] = "w" if s <= 0 else "c"

    # Clenched fist over sword grip axis
    fx = wrist[0] + fist_offset[0]
    fy = wrist[1] + fist_offset[1]

    def fist_shader(_t: float, rad_n: float, light: float, _perp: float) -> str:
        if light > 0.36 and rad_n < 0.70:
            return "5"
        if light > 0.04:
            return "4"
        if light > -0.28:
            return "3"
        return "2"

    _draw_capsule(
        grid,
        (fx - ux_n * 0.45, fy - uy_n * 0.45),
        (fx + ux_n * 0.45, fy + uy_n * 0.45),
        2.00,
        1.95,
        fist_shader,
    )
    _apply_outline(grid, "k")

    fx_i = int(round(fx))
    fy_i = int(round(fy))
    if 0 <= fy_i < h and 0 <= fx_i < w and grid[fy_i][fx_i] in ("3", "4", "5"):
        grid[fy_i][fx_i] = "3"
    knuckle_x = int(round(fx - ux_n * 0.8 + px_dir * 0.9))
    knuckle_y = int(round(fy - uy_n * 0.8 + py_dir * 0.9))
    if 0 <= knuckle_y < h and 0 <= knuckle_x < w and grid[knuckle_y][knuckle_x] in ("2", "3", "4"):
        grid[knuckle_y][knuckle_x] = "5"

    return (
        grid,
        (int(round(shoulder[0])), int(round(shoulder[1]))),
        (fx_i, fy_i),
    )


# Natural downward-hanging & elbow-bent arms anchored to slim 18x18 torso (57, 87) and (72, 87)
ARM_BACK_SPECS: dict[str, tuple] = {
    # (w, h, shoulder, elbow, wrist, fist_offset)
    "idle0": (13, 16, (7.0, 3.0), (4.6, 7.2), (3.8, 10.5), (-0.3, 1.2)),
    "walk_fwd_half": (13, 16, (6.2, 3.0), (4.9, 7.2), (5.0, 10.3), (+0.1, 1.1)),
    "walk_fwd_max": (13, 16, (5.5, 3.0), (5.2, 7.2), (6.2, 10.0), (+0.4, 1.0)),
    "walk_back_half": (13, 16, (7.5, 3.0), (4.4, 7.1), (3.2, 10.3), (-0.5, 1.1)),
    "walk_back_max": (14, 16, (8.2, 3.0), (4.2, 7.0), (2.6, 10.0), (-0.6, 1.0)),
    "brace": (13, 15, (7.0, 3.0), (4.4, 6.6), (3.6, 9.5), (-0.4, 1.1)),
    "air": (14, 15, (8.5, 3.0), (5.0, 6.2), (3.0, 8.8), (-0.8, 1.0)),
    "windup": (15, 15, (9.4, 3.0), (5.8, 6.0), (3.0, 8.4), (-1.0, 1.0)),
    "windup_peak": (16, 15, (10.4, 3.0), (6.2, 5.8), (3.2, 8.0), (-1.1, 0.9)),
    "slash_in": (16, 14, (5.6, 3.0), (7.6, 5.4), (10.4, 5.8), (+0.9, 0.6)),
    "slash_high": (21, 14, (3.2, 4.2), (9.0, 5.4), (15.0, 5.4), (+1.4, -0.2)),
    "slash_follow": (22, 14, (3.2, 5.2), (9.4, 5.0), (15.6, 4.4), (+1.4, -0.4)),
    "recover": (18, 15, (3.2, 3.2), (7.6, 5.8), (11.6, 7.4), (+1.2, 0.6)),
}


ARM_FRONT_SPECS: dict[str, tuple] = {
    "idle0": (13, 16, (3.2, 3.0), (5.4, 7.2), (6.4, 10.5), (+0.4, 1.2)),
    "walk_fwd_half": (14, 16, (3.2, 3.0), (5.8, 7.1), (7.4, 10.1), (+0.6, 1.1)),
    "walk_fwd_max": (15, 16, (3.2, 3.0), (6.2, 6.9), (8.4, 9.6), (+0.8, 1.0)),
    "walk_back_half": (13, 16, (3.2, 3.0), (4.9, 7.2), (5.6, 10.5), (+0.3, 1.2)),
    "walk_back_max": (13, 16, (3.5, 3.0), (4.4, 7.2), (4.8, 10.6), (+0.2, 1.2)),
    "brace": (13, 15, (3.2, 3.0), (5.2, 6.6), (6.2, 9.5), (+0.4, 1.1)),
    "air": (14, 15, (3.2, 3.0), (6.0, 6.2), (8.6, 8.4), (+0.8, 0.8)),
    "windup": (17, 15, (3.5, 11.2), (7.6, 7.8), (11.2, 4.2), (+0.9, -1.1)),
    "windup_peak": (17, 16, (3.5, 12.2), (7.2, 7.8), (10.2, 3.6), (+0.6, -1.2)),
    "slash_mid": (19, 14, (3.2, 3.4), (8.6, 5.0), (13.4, 6.0), (+1.4, 0.4)),
    "slash_low": (18, 14, (3.2, 3.2), (7.8, 5.8), (12.0, 7.8), (+1.3, 0.8)),
    "follow": (16, 15, (3.2, 3.2), (6.6, 6.2), (10.0, 8.4), (+1.1, 0.9)),
    "recover": (15, 15, (3.2, 3.2), (5.8, 6.4), (8.0, 9.0), (+0.8, 1.1)),
}


def render_arm_back(pose: str) -> tuple[list[list[str]], tuple[int, int], tuple[int, int]]:
    """Render viewer-left (back) suit sleeve, cuff, and gripping fist."""
    w, h, sh, el, wr, fo = ARM_BACK_SPECS[pose]
    return _draw_arm_item(w, h, sh, el, wr, fo, is_front=False)


def render_arm_front(pose: str) -> tuple[list[list[str]], tuple[int, int], tuple[int, int]]:
    """Render viewer-right (front) suit sleeve, cuff, and gripping fist."""
    w, h, sh, el, wr, fo = ARM_FRONT_SPECS[pose]
    return _draw_arm_item(w, h, sh, el, wr, fo, is_front=True)


# ---------------------------------------------------------------------------
# Long Maximal Dual Greatswords rendered directly at pose angle
# Return (grid, grip_local_xy) so grip s=0 aligns pixel-exact UNDER the fist!
# ---------------------------------------------------------------------------
def _render_oriented_sword(
    angle_deg: float,
    blade_len: float,
    grip_back: float,
    cross_half: float,
    blade_half_w: float,
    shader: Callable[[float, float, float], str],
    pad: int = 8,
    sparkle_offsets: list[tuple[float, float, str]] | None = None,
    star_offsets: list[tuple[float, float, str, str]] | None = None,
) -> tuple[list[list[str]], tuple[int, int]]:
    """Rasterize a long maximal broadsword directly at `angle_deg` (zero rotation blur)."""
    rad = math.radians(angle_deg)
    ux, uy = math.cos(rad), math.sin(rad)
    px, py = -uy, ux

    pts = [
        (-grip_back * ux, -grip_back * uy),
        (blade_len * ux, blade_len * uy),
        (4.2 * ux + cross_half * px, 4.2 * uy + cross_half * py),
        (4.2 * ux - cross_half * px, 4.2 * uy - cross_half * py),
        (blade_len * 0.5 * ux + (blade_half_w + 4.0) * px, blade_len * 0.5 * uy + (blade_half_w + 4.0) * py),
        (blade_len * 0.5 * ux - (blade_half_w + 4.0) * px, blade_len * 0.5 * uy - (blade_half_w + 4.0) * py),
    ]
    min_rx = math.floor(min(x for x, _ in pts)) - pad
    max_rx = math.ceil(max(x for x, _ in pts)) + pad
    min_ry = math.floor(min(y for _, y in pts)) - pad
    max_ry = math.ceil(max(y for _, y in pts)) + pad

    w = int(max_rx - min_rx + 1)
    h = int(max_ry - min_ry + 1)
    grip_local = (int(-min_rx), int(-min_ry))
    grid = _blank_grid(w, h)

    for iy in range(h):
        wy = float(iy - grip_local[1])
        for ix in range(w):
            wx = float(ix - grip_local[0])
            s = wx * ux + wy * uy
            d = wx * px + wy * py
            ch = shader(s, d, blade_len)
            if ch != ".":
                grid[iy][ix] = ch

    _apply_outline(grid, "k")

    if star_offsets:
        for s_off, d_off, core_ch, arm_ch in star_offsets:
            sx = int(round(grip_local[0] + s_off * ux + d_off * px))
            sy = int(round(grip_local[1] + s_off * uy + d_off * py))
            for ox, oy, ch in ((0, 0, core_ch), (-1, 0, arm_ch), (1, 0, arm_ch), (0, -1, arm_ch), (0, 1, arm_ch)):
                nx, ny = sx + ox, sy + oy
                if 0 <= ny < h and 0 <= nx < w and grid[ny][nx] == ".":
                    grid[ny][nx] = ch

    if sparkle_offsets:
        for s_off, d_off, sch in sparkle_offsets:
            sx = int(round(grip_local[0] + s_off * ux + d_off * px))
            sy = int(round(grip_local[1] + s_off * uy + d_off * py))
            if 0 <= sy < h and 0 <= sx < w and grid[sy][sx] == ".":
                grid[sy][sx] = sch

    return grid, grip_local


# Sweeping heroic greatsword angles for 34.5..35.0 px long blades (keeps max_y <= 117 & x in 0..127!)
DEMON_SWORD_ANGLES: dict[str, float] = {
    "idle0": 150.0,
    "flicker": 150.0,
    "walk_fwd_half": 148.0,
    "walk_fwd_max": 146.0,
    "walk_back_half": 152.5,
    "walk_back_max": 155.0,
    "brace": 150.0,
    "air": 158.0,
    "windup": 168.0,
    "windup_peak": 175.0,
    "slash_in": 46.0,
    "slash_high": -28.0,
    "follow": -16.0,
    "recover": 14.0,
}


EXCALIBUR_SWORD_ANGLES: dict[str, float] = {
    "idle0": 30.0,
    "glint": 30.0,
    "walk_fwd_half": 27.0,
    "walk_fwd_max": 24.0,
    "walk_back_half": 32.0,
    "walk_back_max": 34.0,
    "brace": 30.0,
    "air": 22.0,
    "windup": -56.0,
    "windup_peak": -66.0,
    "slash_mid": 10.0,
    "slash_low": 26.0,
    "follow": 31.0,
    "recover": 32.0,
}


def render_sword_demon(pose: str) -> tuple[list[list[str]], tuple[int, int]]:
    """Long Maximal Hellfire Demon Greatsword (34.5px): horned bat-wing guard, crimson eye, 4 barbs & hellfire."""
    angle = DEMON_SWORD_ANGLES[pose]
    is_hot = pose in ("flicker", "windup_peak", "slash_in", "slash_high", "follow", "recover")

    def demon_shader(s: float, d: float, blen: float) -> str:
        ad = abs(d)
        # Compact spiked obsidian-ruby pommel flush BEHIND fist (s = -4.6..-2.6)
        if -4.6 <= s <= -2.6:
            pom_w = 1.50 if -4.2 <= s <= -3.0 else 0.95
            if ad <= pom_w:
                if math.hypot(s + 3.6, d) <= 0.80:
                    return "O" if is_hot else "e"
                return "F" if d > 0 else ("R" if ad <= 1.15 else "q")
            if -4.5 <= s <= -3.3 and 1.1 <= ad <= 1.9:
                return "R" if is_hot else "q"
            return "."

        # Charred obsidian & crimson-wrapped handle strictly BEHIND clenched fist (s = -2.6..+2.8)
        if -2.6 < s < 2.8:
            if ad <= 1.05:
                return "R" if int(math.floor(s + d)) % 2 == 0 else "q"
            return "."

        # Massive Wicked Horned Bat-Wing Obsidian Crossguard (s = 2.6..8.2, cross_half = 8.0)
        if 2.6 <= s <= 8.2:
            guard_span = 7.9
            # Swept double-curved demon wing quillons hooking forward aggressively
            horn_s = 3.6 + 0.48 * ad - 0.022 * (ad * ad)
            wing_thick = 1.75 if ad < 3.5 else (1.50 if ad < 6.0 else 1.15)
            wing_scallop = (3.8 <= ad <= 5.2 and s < horn_s - 0.75)
            if ad <= guard_span and abs(s - horn_s) <= wing_thick and not wing_scallop:
                # Blazing Crimson Demon Eye centerpiece
                eye_d = math.hypot(s - 4.1, d)
                if eye_d <= 1.65:
                    if eye_d <= 0.75:
                        return "Y" if is_hot else "O"
                    return "e" if d >= 0 else "R"
                # Glowing crimson fang horn tips
                if ad >= guard_span - 1.7:
                    return "o" if (is_hot and ad >= guard_span - 0.9) else ("e" if is_hot else "R")
                if d > 0.35:
                    return "F" if s > horn_s else "f"
                return "f" if s > horn_s else "q"
            # Forward jagged spine collar hugging base of blade
            if 5.4 <= s <= 8.0 and ad <= 2.3 * (1.0 - (s - 5.4) / 3.4):
                return "R" if ad <= 0.9 else "q"

        # Long 34.5px Forged Obsidian & Hellfire Greatsword Blade (s = 6.0..blen)
        if 6.0 <= s <= blen:
            t = (s - 6.0) / (blen - 6.0)
            # Broad intimidating greatsword body with dramatic spear-hook tip
            base_half = (
                3.20 * (1.0 - 0.14 * t)
                if t < 0.80
                else 3.20 * 0.86 * max(0.0, (1.0 - t) / 0.20)
            )
            tooth = 0.0
            if 0.08 <= t <= 0.78:
                # 4 fierce swept-back dragon-fang serrations along the full greatsword length
                phase = ((t - 0.08) / 0.70 * 4.0) % 1.0
                tooth = (phase * 2.25) if phase < 0.68 else ((1.0 - phase) / 0.32 * 2.25)
            # Executioner shoulder flare right before wicked point
            if 0.74 <= t <= 0.82:
                tooth = max(tooth, 1.65 * (1.0 - abs(t - 0.78) / 0.04))

            half_w = base_half + tooth

            # Dramatic licking hellfire flame tongues curling off the obsidian spine (enclosed in k outline!)
            flame_1 = abs(t - 0.24) < 0.075 and (base_half + 0.5 <= ad <= base_half + 3.4) and d > 0
            flame_2 = abs(t - 0.48) < 0.075 and (base_half + 0.5 <= ad <= base_half + 3.1) and d < 0
            flame_3 = abs(t - 0.68) < 0.065 and (base_half + 0.4 <= ad <= base_half + 2.8) and d > 0
            if (is_hot and (flame_1 or flame_2 or flame_3)) or (not is_hot and (flame_1 or flame_2) and ad <= base_half + 2.2):
                if ad <= base_half + 1.3:
                    return "Y" if is_hot else "O"
                if ad <= base_half + 2.2:
                    return "O" if is_hot else "o"
                if ad <= base_half + 2.9:
                    return "o" if is_hot else "e"
                return "e"

            if ad <= half_w:
                # Pulsing jagged molten hellfire rune crack down full blade center
                rune_off = 0.42 * math.sin(s * 0.75)
                core_dist = abs(d - rune_off)
                core_w = 1.05 if t < 0.80 else 0.60 * max(0.0, (1.0 - t) / 0.20)
                if core_dist <= core_w and t <= 0.91:
                    if core_dist <= 0.45:
                        return "Y" if is_hot else "O"
                    if core_dist <= 0.75:
                        return "O" if is_hot else "o"
                    return "o" if t < 0.70 else "e"
                # Molten red-hot serration fang edges
                if tooth > 0.75 and ad > base_half + 0.15:
                    return "o" if ad > base_half + 1.15 else ("e" if is_hot else "R")
                # High-contrast forged dark volcanic obsidian-steel bevels
                if d > 0.9:
                    return "F" if ad > half_w - 1.2 else "f"
                if d >= -0.9:
                    return "f" if t < 0.86 else "F"
                return "q"
        return "."

    sparks: list[tuple[float, float, str]] = (
        [(13.0, 6.0, "O"), (21.0, -5.8, "o"), (28.0, 5.2, "e"), (33.0, -3.5, "O")]
        if is_hot
        else [(17.0, 5.2, "e"), (27.0, -4.6, "o")]
    )

    return _render_oriented_sword(
        angle_deg=angle,
        blade_len=34.5,
        grip_back=4.8,
        cross_half=8.0,
        blade_half_w=4.2,
        shader=demon_shader,
        pad=6,
        sparkle_offsets=sparks,
    )


def render_sword_excalibur(pose: str) -> tuple[list[list[str]], tuple[int, int]]:
    """Long Maximal Sacred Excalibur (35.0px): winged golden guard, sapphire gem, 3-layer holy blade & star glints."""
    angle = EXCALIBUR_SWORD_ANGLES[pose]
    is_glint = pose in ("glint", "windup_peak", "slash_mid", "slash_low", "follow", "recover")

    def excalibur_shader(s: float, d: float, blen: float) -> str:
        ad = abs(d)
        # Faceted Golden Crown Pommel flush BEHIND fist (s = -4.6..-2.6)
        if -4.6 <= s <= -2.6:
            pom_dist = math.hypot(s + 3.6, d)
            if pom_dist <= 1.60:
                if pom_dist <= 0.65:
                    return "x" if d >= 0 else "Z"
                if d > 0.35:
                    return "W" if s <= -3.5 else "Y"
                return "y" if s <= -3.4 else "G"
            if -4.4 <= s <= -3.1 and ad <= 1.90 and d != 0:
                return "Y" if d > 0 else "d"
            return "."

        # Royal Sapphire & Gold-Filigree Grip strictly BEHIND clenched fist (s = -2.6..+2.8)
        if -2.6 < s < 2.8:
            if ad <= 1.05:
                if abs(s) <= 0.55:
                    return "Y"
                return "x" if d > 0 else ("Z" if int(math.floor(s)) % 2 == 0 else "z")
            return "."

        # Majestic Swept Double-Feathered Royal Golden Angel-Wing Crossguard (s = 2.6..8.4, cross_half = 8.0)
        if 2.6 <= s <= 8.4:
            guard_span = 8.0
            wing_s = 3.6 + 0.45 * ad - 0.020 * (ad * ad)
            wing_thick = 1.75 if ad < 3.6 else (1.50 if ad < 6.0 else 1.15)
            # Sculpted angel-wing feather notches along lower edge of quillons
            feather_notch = (
                (abs(ad - 4.3) < 0.42 and s < wing_s - 0.45)
                or (abs(ad - 6.3) < 0.38 and s < wing_s - 0.35)
            )
            if ad <= guard_span and abs(s - wing_s) <= wing_thick and not feather_notch:
                # Radiant Hexagonal Royal Sapphire Centerpiece
                gem_d = math.hypot(s - 4.2, d)
                if gem_d <= 1.65:
                    if gem_d <= 0.72:
                        return "C" if d >= 0 else "X"
                    return "x" if d > 0 else "Z"
                if d > 0.25:
                    return "W" if (ad > 5.0 or s > wing_s) else "Y"
                return "y" if s > wing_s - 0.35 else ("G" if ad < 5.5 else "d")
            # Twin ornate golden ricasso langets hugging blade base (s = 5.6..9.6)
            if 5.6 <= s <= 9.6 and ad <= 2.4 * (1.0 - (s - 5.6) / 4.8):
                return "W" if d > 0.4 else ("Y" if d >= -0.4 else "G")

        # Long 35.0px 3-Layer Heroic Sacred Broadsword Blade (s = 6.2..blen)
        # 1) Glowing Gold-White Sacred Core  2) Luminous Sky-Cyan Aura Bevel  3) Mirror Silver Cutting Edge
        if 6.2 <= s <= blen:
            t = (s - 6.2) / (blen - 6.2)
            ricasso_flare = 0.55 * max(0.0, 1.0 - t / 0.14)
            half_w = (
                3.25 + ricasso_flare - 0.55 * t
                if t < 0.81
                else (3.25 - 0.55 * 0.81) * max(0.0, (1.0 - t) / 0.19)
            )
            if ad <= half_w:
                # Layer 1: Radiant Sacred Gold-White Fuller with subtle holy rune nodes
                core_w = 0.95 if t < 0.80 else 0.50 * max(0.0, (1.0 - t) / 0.20)
                if ad <= core_w and t <= 0.92:
                    if is_glint and (0.15 <= t <= 0.82):
                        return "w" if ad <= 0.48 else "W"
                    return "W" if ad <= 0.55 else "Y"
                # Layer 2: Celestial Sky-Blue Aura Bevel
                aura_w = 1.95 if t < 0.80 else 1.45 * max(0.0, (1.0 - t) / 0.20)
                if ad <= aura_w and t <= 0.94:
                    if d >= 0.0:
                        return "C" if (is_glint or t > 0.45) else "X"
                    return "x" if t < 0.78 else "Z"
                # Layer 3: Mirror-Sharp Silver-White Steel Cutting Edge
                if d > 0.4:
                    return "w"
                if d >= -0.4:
                    return "c"
                return "l" if ad > half_w - 1.0 else "m"
        return "."

    stars: list[tuple[float, float, str, str]] = (
        [(18.0, 5.6, "W", "Y"), (28.0, -5.2, "C", "X")]
        if is_glint
        else [(23.0, 5.2, "W", "Y")]
    )
    sparks: list[tuple[float, float, str]] = (
        [(12.5, -5.0, "C"), (33.5, 3.0, "W")] if is_glint else [(31.0, -4.2, "C")]
    )

    return _render_oriented_sword(
        angle_deg=angle,
        blade_len=35.0,
        grip_back=4.8,
        cross_half=8.0,
        blade_half_w=3.6,
        shader=excalibur_shader,
        pad=6,
        sparkle_offsets=sparks,
        star_offsets=stars,
    )
