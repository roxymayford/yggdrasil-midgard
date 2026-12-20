#!/usr/bin/env python3
"""Generates all modular pixel parts and 35-frame 128x128 rig.json for Devil.

Builds cleanly upon the Checkpoint-2-approved body, hair, crown, horns, Excalibur,
and Demon Sword parts inside an expanded 128x128 canvas (anchor 64, 118) with
enlarged, true articulated 5-pose DaVinci Wings (spread -> arch -> down -> fold -> tuck).
"""

from __future__ import annotations

import json
import math
import pathlib
import sys

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from wing_artist import DAVINCI_POSES, render_angel_wing_pose, render_demon_wing_pose  # noqa: E402
from devil_body_artist import (  # noqa: E402
    ARM_BACK_SPECS,
    ARM_FRONT_SPECS,
    DEMON_SWORD_ANGLES,
    EXCALIBUR_SWORD_ANGLES,
    LEG_POSES,
    render_arm_back,
    render_arm_front,
    render_leg_back,
    render_leg_front,
    render_sword_demon,
    render_sword_excalibur,
    render_torso,
)

REPO_ROOT = SCRIPT_DIR.parents[1]
RIG_DIR = REPO_ROOT / "art" / "rig" / "devil96"
PARTS_DIR = RIG_DIR / "parts"
RIG_JSON = RIG_DIR / "rig.json"

# Shift from original 96x96 (anchor 48, 88) to expanded 128x128 (anchor 64, 118)
CANVAS_W = 128
CANVAS_H = 128
ANCHOR_X = 64
ANCHOR_Y = 118
OX = 16
OY = 30


def load_part(name: str) -> list[list[str]]:
    rows = [
        line
        for line in (PARTS_DIR / f"{name}.txt").read_text(encoding="utf-8").splitlines()
        if line and not line.lstrip().startswith("#")
    ]
    return [list(r) for r in rows]


def save_part(name: str, grid: list[list[str]], comment: str) -> None:
    lines = [f"# {comment}"] + ["".join(r) for r in grid]
    (PARTS_DIR / f"{name}.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")


def clone(grid: list[list[str]]) -> list[list[str]]:
    return [row[:] for row in grid]


def drop_small_islands(grid: list[list[str]], min_size: int = 3) -> list[list[str]]:
    """Remove stray 1-2px floating debris from rotated/sheared non-sparkle parts."""
    h, w = len(grid), len(grid[0])
    visited = [[False] * w for _ in range(h)]
    out = clone(grid)
    for y in range(h):
        for x in range(w):
            if out[y][x] != "." and not visited[y][x]:
                stack = [(y, x)]
                visited[y][x] = True
                pts = []
                while stack:
                    cy, cx = stack.pop()
                    pts.append((cy, cx))
                    for dy in (-1, 0, 1):
                        for dx in (-1, 0, 1):
                            if dy == 0 and dx == 0:
                                continue
                            ny, nx = cy + dy, cx + dx
                            if 0 <= ny < h and 0 <= nx < w and out[ny][nx] != "." and not visited[ny][nx]:
                                visited[ny][nx] = True
                                stack.append((ny, nx))
                if len(pts) < min_size:
                    for py, px in pts:
                        out[py][px] = "."
    return out


def rotate_part(
    grid: list[list[str]],
    angle_deg: float,
    pivot_xy: tuple[float, float],
    out_w: int,
    out_h: int,
    dst_pivot_xy: tuple[float, float],
    enforce_outline: bool = False,
    clean_islands: bool = True,
) -> list[list[str]]:
    """3x3 supersampled mode-vote rotation keeping crisp pixel clusters."""
    h, w = len(grid), len(grid[0])
    rad = math.radians(angle_deg)
    ca, sa = math.cos(rad), math.sin(rad)
    px0, py0 = pivot_xy
    dx0, dy0 = dst_pivot_xy
    out = [["." for _ in range(out_w)] for _ in range(out_h)]
    for y in range(out_h):
        for x in range(out_w):
            votes = []
            for sy in (-0.33, 0.0, 0.33):
                for sx in (-0.33, 0.0, 0.33):
                    vx = (x + sx) - dx0
                    vy = (y + sy) - dy0
                    ux = vx * ca + vy * sa + px0
                    uy = -vx * sa + vy * ca + py0
                    ix, iy = int(round(ux)), int(round(uy))
                    if 0 <= ix < w and 0 <= iy < h:
                        votes.append(grid[iy][ix])
                    else:
                        votes.append(".")
            non_bg = [v for v in votes if v != "."]
            if len(non_bg) >= 5:
                out[y][x] = max(sorted(set(non_bg)), key=non_bg.count)
    for y in range(1, out_h - 1):
        for x in range(1, out_w - 1):
            if out[y][x] == ".":
                n4 = [out[y - 1][x], out[y + 1][x], out[y][x - 1], out[y][x + 1]]
                if sum(1 for c in n4 if c != ".") == 4:
                    out[y][x] = max(sorted(set(n4)), key=n4.count)
    if clean_islands:
        out = drop_small_islands(out, min_size=4)
    if enforce_outline:
        for y in range(1, out_h - 1):
            for x in range(1, out_w - 1):
                if out[y][x] not in (".", "k"):
                    n4 = [out[y - 1][x], out[y + 1][x], out[y][x - 1], out[y][x + 1]]
                    if "." in n4 and x > 1:
                        out[y][x] = "k"
    return out


def build_wing_variants() -> None:
    """Compile full-scale 62x54 Growtopia DaVinci Wings (default + jump flap cycle)."""
    active_wings: set[str] = set()
    for pose_name in DAVINCI_POSES:
        a_name = f"wing_angel_davinci_{pose_name}"
        d_name = f"wing_demon_davinci_{pose_name}"
        save_part(a_name, render_angel_wing_pose(pose_name), f"62x54 DaVinci angel wing ({pose_name})")
        save_part(d_name, render_demon_wing_pose(pose_name), f"62x54 DaVinci demon wing ({pose_name})")
        active_wings.add(a_name)
        active_wings.add(d_name)

    # Keep original idle0 base files untouched for provenance, prune obsolete auto-rotated variants
    preserve = {"wing_angel_idle0", "wing_demon_idle0"} | active_wings
    for path in list(PARTS_DIR.glob("wing_*.txt")) + list(PARTS_DIR.glob("wing_*.png")):
        if path.stem not in preserve:
            path.unlink()


def build_body_and_weapon_variants() -> dict[str, dict[str, tuple[int, int]]]:
    arm_back_anchors: dict[str, tuple[tuple[int, int], tuple[int, int]]] = {}
    arm_front_anchors: dict[str, tuple[tuple[int, int], tuple[int, int]]] = {}
    sword_demon_grips: dict[str, tuple[int, int]] = {}
    sword_excal_grips: dict[str, tuple[int, int]] = {}

    head0 = load_part("head_idle0")

    def make_head_variant(row_patches: dict[int, tuple[int, str]]) -> list[list[str]]:
        grid = clone(head0)
        for row_idx, (start_x, span) in row_patches.items():
            for offset, ch in enumerate(span):
                grid[row_idx][start_x + offset] = ch
        return grid

    # Blink expression (closed right eyelash)
    save_part(
        "head_blink",
        make_head_variant({7: (21, "3333"), 8: (21, "kkk2"), 9: (21, "3333")}),
        "27x19 head blink expression",
    )

    # Shocked expression: wide oval sclera + tiny pinpoint pupils + sweat drop + open O mouth
    save_part(
        "head_shocked",
        make_head_variant({
            6: (10, "kkkkkk3333kkkkk"),
            7: (10, "kwwwwk233kkwwwk"),
            8: (7, "x33kwwewk33kwwnk"),
            9: (7, "X33kwwwk333kwwck"),
            10: (7, "C333kkk33433kkk"),
            13: (11, "331rrr13333"),
            14: (11, "31rrrrr1333"),
            15: (12, "1rvvr13333"),
            16: (12, "3111133333"),
        }),
        "27x19 head shocked wide-eye expression",
    )

    # Angry expression: sharp V-brows, blazing glaring eyes, flushed cheeks, snarling teeth
    save_part(
        "head_angry",
        make_head_variant({
            6: (10, "kkkH333333Hkkkk"),
            7: (10, "kRRkk3333kkcckk"),
            8: (10, "kvkeok333kCwnkk"),
            9: (10, "3kRRk3343kxxkkk"),
            10: (10, "3RRRR33433RRRR3"),
            13: (11, "31111111133"),
            14: (11, "1wwwr1www13"),
            15: (12, "1ww1r1ww13"),
            16: (12, "3111111133"),
        }),
        "27x19 head angry V-brow glaring expression",
    )

    # Grossed / disgusted expression: tight > < eyes, blue sweat bead, wavy squiggly mouth
    save_part(
        "head_grossed",
        make_head_variant({
            6: (7, "k333kk3333kk333"),
            7: (6, "x3kk33k233k33kk"),
            8: (6, "X33k1k3333k1kk3"),
            9: (6, "C3kk3k3343k33kk"),
            10: (10, "R3333334333R3"),
            13: (11, "33113311333"),
            14: (11, "31331133133"),
            15: (12, "3331133333"),
            16: (12, "3333333333"),
        }),
        "27x19 head grossed/disgusted > < expression",
    )

    # Happy / petted expression: cheerful ^ ^ curved eyes, warm rosy cheeks, bright open smile
    save_part(
        "head_happy",
        make_head_variant({
            7: (10, "33333233333333"),
            8: (10, "3kHHk3343kkHHk"),
            9: (10, "k333k3343k333k"),
            10: (9, "RoR33333433RoR3"),
            13: (11, "31111111133"),
            14: (11, "1wwwwwwww13"),
            15: (12, "1weeeeew13"),
            16: (12, "3111111133"),
        }),
        "27x19 head happy ^ ^ joyful expression",
    )

    hair0 = load_part("hair_idle0")
    hair_up = clone(hair0)
    for x, ch in ((10, "H"), (16, "k"), (26, "H")):
        if hair_up[5][x] == ".":
            hair_up[5][x] = ch
    save_part("hair_wind", hair_up, "35x23 hair wind bounce")

    # Clean tail variants (purge any accidental 1-2px floating debris!)
    tail0 = load_part("tail_idle0")
    tail0_clean = drop_small_islands(tail0, min_size=4)
    save_part("tail_idle0", tail0_clean, "20x16 clean tail rest")
    tail_up = rotate_part(tail0_clean, +16, (17, 3), 22, 18, (19, 5), clean_islands=True)
    save_part("tail_up", tail_up, "22x18 tail lifted")
    tail_dn = rotate_part(tail0_clean, -14, (17, 3), 22, 18, (19, 4), clean_islands=True)
    save_part("tail_down", tail_dn, "22x18 tail relaxed low")

    # Prune stale arm/sword/leg/action FX variants before regenerating the synchronized set
    for prefix in (
        "legs_*",
        "arm_slash_*",
        "arm_back_*",
        "arm_front_*",
        "sword_demon_*",
        "sword_excalibur_*",
        "fx_slash_*",
    ):
        for path in PARTS_DIR.glob(prefix):
            path.unlink()

    # Rebuild slim torso, normalized legs, natural arms, and long maximal dual swords from scratch
    save_part("torso_idle0", render_torso(), "18x18 slim hand-crafted tailored suit torso")

    for pose_name in LEG_POSES:
        save_part(
            f"leg_back_{pose_name}",
            render_leg_back(pose_name),
            f"28x16 sturdy back trouser leg + dress shoe ({pose_name})",
        )
        save_part(
            f"leg_front_{pose_name}",
            render_leg_front(pose_name),
            f"28x16 sturdy front trouser leg + dress shoe ({pose_name})",
        )

    for arm_pose in ARM_BACK_SPECS:
        ab_grid, ab_sh, ab_fist = render_arm_back(arm_pose)
        save_part(
            f"arm_back_{arm_pose}",
            ab_grid,
            f"{len(ab_grid[0])}x{len(ab_grid)} independent back arm + fist ({arm_pose})",
        )
        arm_back_anchors[f"arm_back_{arm_pose}"] = (ab_sh, ab_fist)

    for arm_pose in ARM_FRONT_SPECS:
        af_grid, af_sh, af_fist = render_arm_front(arm_pose)
        save_part(
            f"arm_front_{arm_pose}",
            af_grid,
            f"{len(af_grid[0])}x{len(af_grid)} independent front arm + fist ({arm_pose})",
        )
        arm_front_anchors[f"arm_front_{arm_pose}"] = (af_sh, af_fist)

    for sword_pose in DEMON_SWORD_ANGLES:
        sd_grid, sd_grip = render_sword_demon(sword_pose)
        save_part(
            f"sword_demon_{sword_pose}",
            sd_grid,
            f"{len(sd_grid[0])}x{len(sd_grid)} hand-crafted maximal Demon Sword ({sword_pose})",
        )
        sword_demon_grips[f"sword_demon_{sword_pose}"] = sd_grip

    for sword_pose in EXCALIBUR_SWORD_ANGLES:
        se_grid, se_grip = render_sword_excalibur(sword_pose)
        save_part(
            f"sword_excalibur_{sword_pose}",
            se_grid,
            f"{len(se_grid[0])}x{len(se_grid)} hand-crafted maximal Excalibur ({sword_pose})",
        )
        sword_excal_grips[f"sword_excalibur_{sword_pose}"] = se_grip

    # Landing dust puffs ONLY at outer sides of boots (never obscuring shoe toes!)
    dust0 = [
        "................................",
        "....FF....................FF....",
        "..FFffF..................FffFF..",
        ".FffffFk................kFffffF.",
        "..kkkkk..................kkkkk..",
    ]
    dust1 = [
        "....................................",
        "..fF............................Ff..",
        ".Fff............................ffF.",
        "....................................",
        "....................................",
    ]
    save_part("dust_land_0", [list(r) for r in dust0], "32x5 landing dust puffs outside boots")
    save_part("dust_land_1", [list(r) for r in dust1], "36x5 landing dust dissipate")

    # Action Crescent Slash FX (modeled after dynamic sweeping crescent arcs in reference GIF)
    def build_crescent_grid(
        w: int,
        h: int,
        arcs: list[tuple[tuple[float, float], float, float, float, float, tuple[str, ...]]],
        sparkles: list[tuple[int, int, str]] | None = None,
    ) -> list[list[str]]:
        grid = [["." for _ in range(w)] for _ in range(h)]
        for (cx, cy), r_outer, r_inner_peak, a_start_deg, a_end_deg, ramp in arcs:
            span = max(1e-3, a_end_deg - a_start_deg)
            for y in range(h):
                for x in range(w):
                    dx = x - cx
                    dy = y - cy
                    dist = math.hypot(dx, dy)
                    ang = math.degrees(math.atan2(dy, dx))
                    if a_start_deg <= ang <= a_end_deg:
                        t = (ang - a_start_deg) / span
                        # Taper thin at wake tail (t=0), bold sweeping blade crescent at leading head (t~0.85)
                        taper = math.sin(min(1.0, max(0.0, t)) * math.pi * 0.88) ** 0.72
                        thick = r_inner_peak * taper
                        if r_outer - thick <= dist <= r_outer:
                            rel_r = (dist - (r_outer - thick)) / max(0.5, thick)
                            if t > 0.55 and rel_r > 0.62:
                                grid[y][x] = ramp[0]
                            elif rel_r > 0.45:
                                grid[y][x] = ramp[1]
                            elif rel_r > 0.22:
                                grid[y][x] = ramp[2]
                            else:
                                grid[y][x] = ramp[3]
        if sparkles:
            for sx, sy, sch in sparkles:
                if 0 <= sy < h and 0 <= sx < w and grid[sy][sx] == ".":
                    grid[sy][sx] = sch
        return grid

    fx_charge = [
        "...........................C....",
        "..........................CXC...",
        "...........................C....",
        "................................",
        "................................",
        "...W............................",
        "..WYW...........................",
        "...W............................",
    ]
    save_part("fx_slash_charge", [list(r) for r in fx_charge], "32x8 windup blade charge glints")

    fx_excal_arc = build_crescent_grid(
        42,
        50,
        arcs=[
            ((2.0, 26.0), 31.5, 6.2, -52.0, +20.0, ("C", "w", "X", "x")),
            ((2.0, 26.0), 23.0, 3.0, -34.0, +14.0, ("W", "W", "Y", "y")),
        ],
        sparkles=[(34, 15, "C"), (37, 29, "W"), (26, 6, "X"), (31, 37, "C")],
    )
    save_part("fx_slash_excal_arc", fx_excal_arc, "42x50 sweeping Excalibur crescent cleave arc")

    fx_cross = build_crescent_grid(
        44,
        52,
        arcs=[
            # Excalibur sweeping down-right crescent
            ((2.0, 20.0), 33.5, 6.8, -32.0, +46.0, ("C", "w", "X", "x")),
            # Demon Hellfire sweeping rising crescent intersecting the cross
            ((2.0, 34.0), 32.5, 6.4, -44.0, +24.0, ("Y", "O", "o", "e")),
        ],
        sparkles=[(29, 25, "w"), (37, 14, "O"), (35, 42, "C"), (24, 9, "e")],
    )
    save_part("fx_cross_slash", fx_cross, "44x52 dual-blade intersecting crescent X-slash wave")

    fx_follow = build_crescent_grid(
        44,
        50,
        arcs=[
            ((2.0, 34.0), 33.0, 5.2, -52.0, -6.0, ("Y", "O", "o", "R")),
            ((2.0, 20.0), 34.0, 3.2, +16.0, +48.0, ("C", "X", "x", "Z")),
        ],
        sparkles=[(35, 11, "O"), (29, 6, "e"), (34, 41, "C")],
    )
    save_part("fx_slash_follow", fx_follow, "44x50 post-impact crescent follow-through wave")

    fx_fade = [
        "...........................C....",
        ".........................CX.....",
        ".......................o........",
        "......................OY........",
        ".......................o........",
        "................................",
        ".........................W......",
        "........................WYW.....",
        ".........................W......",
        "................................",
        "....................e...........",
        ".......................C........",
    ]
    save_part("fx_slash_fade", [list(r) for r in fx_fade], "32x12 Cross Slash shatter sparks")

    def make_sparkle_grid(w: int, h: int, stars: list[tuple[int, int]], dots: list[tuple[int, int, str]]) -> list[list[str]]:
        g = [["." for _ in range(w)] for _ in range(h)]
        for sx, sy in stars:
            for dx, dy, ch in ((0, 0, "W"), (-1, 0, "Y"), (1, 0, "Y"), (0, -1, "Y"), (0, 1, "Y")):
                if 0 <= sx + dx < w and 0 <= sy + dy < h:
                    g[sy + dy][sx + dx] = ch
        for dx, dy, ch in dots:
            if 0 <= dx < w and 0 <= dy < h and g[dy][dx] == ".":
                g[dy][dx] = ch
        return g

    # Grounded external Angel Wing sparkles (30x32, placed at x=-1+dx, y=14+dy -> (15, 44) in 128x128)
    save_part(
        "fx_angel_sparkle_0",
        make_sparkle_grid(30, 32, [(11, 5), (3, 18)], [(19, 3, "W"), (7, 11, "Y")]),
        "30x32 external Angel Wing sparkles phase A",
    )
    save_part(
        "fx_angel_sparkle_1",
        make_sparkle_grid(30, 32, [(18, 4), (5, 13)], [(10, 7, "Y"), (2, 24, "W")]),
        "30x32 external Angel Wing sparkles phase B",
    )
    save_part(
        "fx_angel_sparkle_2",
        make_sparkle_grid(30, 32, [(8, 8), (2, 23)], [(16, 5, "W"), (12, 13, "Y")]),
        "30x32 external Angel Wing sparkles phase C",
    )

    # Airborne wide-wing external Angel Wing sparkles (56x36, placed at x=-12+dx, y=6+dy -> (4, 36) in 128x128)
    save_part(
        "fx_angel_sparkle_jump_0",
        make_sparkle_grid(56, 36, [(6, 9), (24, 5), (41, 10)], [(15, 4, "W"), (3, 21, "Y"), (32, 6, "W")]),
        "56x36 airborne external Angel Wing sparkles phase A",
    )
    save_part(
        "fx_angel_sparkle_jump_1",
        make_sparkle_grid(56, 36, [(11, 5), (31, 6), (4, 19)], [(21, 3, "Y"), (39, 8, "W"), (15, 14, "W")]),
        "56x36 airborne external Angel Wing sparkles phase B",
    )

    # Reaction FX overlays (strictly reusing PALETTE_HEX keys)
    fx_shock_0 = [
        "....W......kWWk..kk........W......",
        "...WYW.....kYYk.kYYk......WYW.....",
        "....k......kYYk...kYk......k......",
        "...........kYYk..kYYk.............",
        "..W........kGGk..kYk..............",
        ".WYW........kk...kk............C..",
        "..W........kWWk..kWk..........CXC.",
        "...........kkkk..kkk...........C..",
        "..................................",
        "..................................",
    ]
    fx_shock_1 = [
        "..Y.......kYYk..kWWk........Y.....",
        ".YOY......kWWk..kYYk.......YOY....",
        "..Y.......kYYk....kYk.......Y.....",
        "..........kYYk...kYYk.............",
        "..........kGGk...kYk........W.....",
        ".C.........kk....kk........WYW....",
        "CXC.......kYYk...kWk........W.....",
        ".C........kkkk...kkk..............",
        "..................................",
        "..................................",
    ]
    save_part("fx_shock_0", [list(r) for r in fx_shock_0], "34x10 anime shock burst & !? A")
    save_part("fx_shock_1", [list(r) for r in fx_shock_1], "34x10 anime shock burst & !? B")

    fx_anger_0 = [
        ".............kk..kk..............W..",
        "............keekkeek............WYW.",
        "..........kkkRokkoRkkk...........W..",
        ".........keeeeokkoeeeek.............",
        "..........kkkkk..kkkkk..............",
        ".........keeeeokkoeeeek.............",
        "..........kkkRokkoRkkk....Y.........",
        "............keekkeek.....YOY........",
        ".............kk..kk.......Y.........",
    ]
    fx_anger_1 = [
        "............kk..kk.............Y....",
        "...........koekkeok...........YOY...",
        ".........kkkWokkoWkkk..........Y....",
        "........keoeeekkkeeoek..............",
        ".........kkkkk..kkkkk......W........",
        "........keoeeekkkeeoek....WYW.......",
        ".........kkkWokkoWkkk......W........",
        "...........koekkeok.................",
        "............kk..kk..................",
    ]
    save_part("fx_anger_0", [list(r) for r in fx_anger_0], "36x9 crimson cross anger vein A")
    save_part("fx_anger_1", [list(r) for r in fx_anger_1], "36x9 crimson cross anger vein B")

    fx_pee_0 = [
        ".Y...............................W......",
        "Y.Y.............................WYW.....",
        "........................................",
        "....W..............................Y....",
        "..kGYGk........................kGGYYGk..",
        "kGYYYYWGk......kGGYYGGk......kGYYYYWWYGk",
        ".kkkkkkkk.....kGYYYYYYGk......kkkkkkkkkk",
        "...............kkkkkkkk.................",
    ]
    fx_pee_1 = [
        "..W...............................Y.....",
        ".WYW.............................Y.Y....",
        "........................................",
        "...Y..............................W.....",
        ".kGYWGk........................kGGYWGk..",
        "kGYYYYYYGk.....kGYYYYGk......kGYYYYWWYGk",
        ".kkkkkkkk.....kGYYWWYYGk......kkkkkkkkkk",
        "...............kkkkkkkk.................",
    ]
    save_part("fx_pee_0", [list(r) for r in fx_pee_0], "40x8 comic cartoon floor puddle splash A")
    save_part("fx_pee_1", [list(r) for r in fx_pee_1], "40x8 comic cartoon floor puddle splash B")

    fx_heart_0 = [
        "...kk..kk....................W....",
        "..kRekkeRk..................WYW...",
        ".kReeoeeoRk..................W....",
        ".kReeeeeeRk.......................",
        "..kReeeeRk...............Y........",
        "...kReeRk...............YOY.......",
        "....kRRk.................Y........",
        ".....kk...........................",
    ]
    fx_heart_1 = [
        "....W.....................kk..kk..",
        "...WYW...................kRekkeRk.",
        "....W...................kReoeeooRk",
        "........................kReeeeeeRk",
        "..Y......................kReeeeRk.",
        ".YOY......................kReeRk..",
        "..Y........................kRRk...",
        "............................kk....",
    ]
    save_part("fx_happy_heart_0", [list(r) for r in fx_heart_0], "34x8 floating happy heart A")
    save_part("fx_happy_heart_1", [list(r) for r in fx_heart_1], "34x8 floating happy heart B")
    return {
        "arm_back": arm_back_anchors,
        "arm_front": arm_front_anchors,
        "sword_demon": sword_demon_grips,
        "sword_excal": sword_excal_grips,
    }


def build_rig_json(anchors: dict[str, dict]) -> None:
    arm_back_anchors = anchors["arm_back"]
    arm_front_anchors = anchors["arm_front"]
    sword_demon_grips = anchors["sword_demon"]
    sword_excal_grips = anchors["sword_excal"]

    UPPER_DY = 3  # Lowers torso/head/arms +3px so chibi proportions balance over sturdy 28x16 legs

    def base_char(
        wing_pose: str,
        tail: str,
        tail_xy: tuple[int, int],
        leg_pose: str,
        leg_xy: tuple[int, int] = (51, 102),
        body_dy: int = 0,
        body_dx: int = 0,
        head: str = "head_idle0",
        hair: str = "hair_idle0",
        arm_b: str = "arm_back_idle0",
        arm_b_shoulder_xy: tuple[int, int] | None = None,
        arm_b_z: int = 8,
        sword_d: str = "sword_demon_idle0",
        sword_d_z: int = 6,
        arm_f: str = "arm_front_idle0",
        arm_f_shoulder_xy: tuple[int, int] | None = None,
        arm_f_z: int = 28,
        sword_e: str = "sword_excalibur_idle0",
        sword_e_z: int = 24,
        extra: list[dict] | None = None,
    ) -> list[dict]:
        assert sword_d_z < arm_b_z, f"Demon sword z ({sword_d_z}) must be < arm_back z ({arm_b_z})"
        assert sword_e_z < arm_f_z, f"Excalibur z ({sword_e_z}) must be < arm_front z ({arm_f_z})"

        wing_a = f"wing_angel_davinci_{wing_pose}"
        wing_d = f"wing_demon_davinci_{wing_pose}"
        # Pull wing roots tightly inward into slim 18x18 torso spine (56..73) with ZERO floating gap
        wa_xy = (6 + body_dx, 40 + UPPER_DY + body_dy)
        wd_xy = (61 + body_dx, 40 + UPPER_DY + body_dy)

        # Anchor arms flush to slim torso shoulders (57, 87) & (72, 87), sword handles strictly BEHIND fists
        ab_sh_world = arm_b_shoulder_xy if arm_b_shoulder_xy else (57 + body_dx, 84 + UPPER_DY + body_dy)
        ab_sh_local, ab_fist_local = arm_back_anchors[arm_b]
        abx = ab_sh_world[0] - ab_sh_local[0]
        aby = ab_sh_world[1] - ab_sh_local[1]
        sd_grip = sword_demon_grips[sword_d]
        sdx = (abx + ab_fist_local[0]) - sd_grip[0]
        sdy = (aby + ab_fist_local[1]) - sd_grip[1]

        af_sh_world = arm_f_shoulder_xy if arm_f_shoulder_xy else (72 + body_dx, 84 + UPPER_DY + body_dy)
        af_sh_local, af_fist_local = arm_front_anchors[arm_f]
        afx = af_sh_world[0] - af_sh_local[0]
        afy = af_sh_world[1] - af_sh_local[1]
        se_grip = sword_excal_grips[sword_e]
        sex = (afx + af_fist_local[0]) - se_grip[0]
        sey = (afy + af_fist_local[1]) - se_grip[1]

        layers = [
            {"part": wing_d, "x": wd_xy[0], "y": wd_xy[1], "z": -30},
            {"part": wing_a, "x": wa_xy[0], "y": wa_xy[1], "z": -20},
            {"part": tail, "x": tail_xy[0] + OX, "y": tail_xy[1] + OY, "z": -15},
            {"part": sword_d, "x": sdx, "y": sdy, "z": sword_d_z},
            {"part": arm_b, "x": abx, "y": aby, "z": arm_b_z},
            {"part": f"leg_back_{leg_pose}", "x": leg_xy[0], "y": leg_xy[1], "z": -1},
            {"part": f"leg_front_{leg_pose}", "x": leg_xy[0], "y": leg_xy[1], "z": 1},
            {"part": "torso_idle0", "x": 40 + OX + body_dx, "y": 52 + OY + UPPER_DY + body_dy, "z": 5},
            {"part": head, "x": 34 + OX + body_dx, "y": 34 + OY + UPPER_DY + body_dy, "z": 10},
            {"part": hair, "x": 31 + OX + body_dx, "y": 19 + OY + UPPER_DY + body_dy, "z": 15},
            {"part": "horns_idle0", "x": 27 + OX + body_dx, "y": 9 + OY + UPPER_DY + body_dy, "z": 18},
            {"part": "crown_idle0", "x": 41 + OX + body_dx, "y": 18 + OY + UPPER_DY + body_dy, "z": 20},
            {"part": sword_e, "x": sex, "y": sey, "z": sword_e_z},
            {"part": arm_f, "x": afx, "y": afy, "z": arm_f_z},
        ]
        if extra:
            for item in extra:
                shifted = dict(item)
                is_floor = str(shifted["part"]).startswith(("dust_land_", "fx_pee_"))
                shifted["x"] = int(item["x"]) + OX
                shifted["y"] = int(item["y"]) + OY + (0 if is_floor else UPPER_DY)
                layers.append(shifted)
        return layers

    frames: list[dict] = []

    # --- 1. IDLE (6 frames: 0..5, Growtopia rule: static DEFAULT wings + blink/ember/breath) ---
    idle_specs = [
        ("idle-0", 165, "default", "tail_idle0", (22, 69), 0, "head_idle0", "sword_demon_idle0", "sword_excalibur_idle0"),
        ("idle-1", 170, "default", "tail_up", (21, 68), -1, "head_idle0", "sword_demon_flicker", "sword_excalibur_glint"),
        ("idle-2", 160, "default", "tail_up", (21, 68), 0, "head_idle0", "sword_demon_flicker", "sword_excalibur_glint"),
        ("idle-3", 150, "default", "tail_idle0", (22, 69), 0, "head_blink", "sword_demon_idle0", "sword_excalibur_idle0"),
        ("idle-4", 170, "default", "tail_down", (22, 69), +1, "head_idle0", "sword_demon_idle0", "sword_excalibur_idle0"),
        ("idle-5", 155, "default", "tail_idle0", (22, 69), 0, "head_idle0", "sword_demon_flicker", "sword_excalibur_glint"),
    ]
    for idx, (name, dur, wp, tl, tlxy, dy, hd, sd, se) in enumerate(idle_specs):
        frames.append({
            "name": name,
            "duration": dur,
            "layers": base_char(
                wing_pose=wp,
                tail=tl, tail_xy=tlxy, leg_pose="idle0",
                body_dy=dy, head=hd, sword_d=sd, sword_e=se,
                extra=[{"part": f"fx_angel_sparkle_{idx % 3}", "x": -1, "y": 14 + dy, "z": 36}],
            ),
        })

    # --- 2. WALK (8 frames: 6..13, smooth sinusoidal opposite-phase arm pendulum synced with legs) ---
    walk_bobs = [0, +1, 0, -1, 0, +1, 0, -1]
    walk_arm_cycle = [
        # (arm_back, sword_demon, arm_front, sword_excalibur) synchronized to LEG_POSES walk_0..walk_7
        ("arm_back_walk_fwd_max", "sword_demon_walk_fwd_max", "arm_front_walk_back_max", "sword_excalibur_walk_back_max"),
        ("arm_back_walk_fwd_half", "sword_demon_walk_fwd_half", "arm_front_walk_back_half", "sword_excalibur_walk_back_half"),
        ("arm_back_idle0", "sword_demon_idle0", "arm_front_idle0", "sword_excalibur_idle0"),
        ("arm_back_walk_back_half", "sword_demon_walk_back_half", "arm_front_walk_fwd_half", "sword_excalibur_walk_fwd_half"),
        ("arm_back_walk_back_max", "sword_demon_walk_back_max", "arm_front_walk_fwd_max", "sword_excalibur_walk_fwd_max"),
        ("arm_back_walk_back_half", "sword_demon_walk_back_half", "arm_front_walk_fwd_half", "sword_excalibur_walk_fwd_half"),
        ("arm_back_idle0", "sword_demon_idle0", "arm_front_idle0", "sword_excalibur_idle0"),
        ("arm_back_walk_fwd_half", "sword_demon_walk_fwd_half", "arm_front_walk_back_half", "sword_excalibur_walk_back_half"),
    ]
    for i in range(8):
        bob = walk_bobs[i]
        hair_p = "hair_wind" if bob < 0 else "hair_idle0"
        tl_p = "tail_up" if i in (2, 3, 6, 7) else "tail_down"
        ab, sd, af, se = walk_arm_cycle[i]
        frames.append({
            "name": f"walk-{i}",
            "duration": 85,
            "layers": base_char(
                wing_pose="default",
                tail=tl_p, tail_xy=(22, 68 + bob),
                leg_pose=f"walk_{i}",
                body_dy=bob, hair=hair_p,
                arm_b=ab, sword_d=sd,
                arm_f=af, sword_e=se,
                extra=[{"part": f"fx_angel_sparkle_{i % 3}", "x": -1, "y": 14 + bob, "z": 36}],
            ),
        })

    # --- 3. JUMP_UP (4 frames: 14..17, wings burst OPEN WIDE & braced->flared arm sync!) ---
    jump_specs = [
        ("jump_up-0", 60, "open_wide", "tail_idle0", (22, 68), "crouch", (51, 102), +1, "hair_idle0",
         "arm_back_brace", "sword_demon_brace", "arm_front_brace", "sword_excalibur_brace"),
        ("jump_up-1", 80, "open_wide", "tail_up", (21, 66), "jump", (51, 99), -3, "hair_wind",
         "arm_back_air", "sword_demon_air", "arm_front_air", "sword_excalibur_air"),
        ("jump_up-2", 80, "flap_mid", "tail_up", (21, 63), "jump", (51, 97), -5, "hair_wind",
         "arm_back_air", "sword_demon_air", "arm_front_air", "sword_excalibur_air"),
        ("jump_up-3", 85, "flap_low", "tail_up", (21, 64), "jump", (51, 98), -4, "hair_wind",
         "arm_back_walk_back_half", "sword_demon_walk_back_half", "arm_front_walk_fwd_half", "sword_excalibur_walk_fwd_half"),
    ]
    for idx, (name, dur, wp, tl, tlxy, lg, lgxy, dy, hr, ab, sd, af, se) in enumerate(jump_specs):
        frames.append({
            "name": name,
            "duration": dur,
            "layers": base_char(
                wing_pose=wp,
                tail=tl, tail_xy=tlxy, leg_pose=lg, leg_xy=lgxy,
                body_dy=dy, hair=hr,
                arm_b=ab, sword_d=sd, arm_f=af, sword_e=se,
                extra=[{"part": f"fx_angel_sparkle_jump_{idx % 2}", "x": -12, "y": 6 + dy, "z": 36}],
            ),
        })

    # --- 4. FALL (6 frames: 18..23, buoyant airborne flap with synchronized air poise) ---
    fall_specs = [
        ("fall-0", 75, "default", "fall_0", -3, "arm_back_walk_back_half", "sword_demon_walk_back_half", "arm_front_walk_fwd_half", "sword_excalibur_walk_fwd_half"),
        ("fall-1", 75, "flap_mid", "fall_1", -4, "arm_back_air", "sword_demon_air", "arm_front_air", "sword_excalibur_air"),
        ("fall-2", 95, "open_wide", "fall_0", -5, "arm_back_air", "sword_demon_air", "arm_front_air", "sword_excalibur_air"),
        ("fall-3", 90, "open_wide", "fall_1", -4, "arm_back_air", "sword_demon_air", "arm_front_air", "sword_excalibur_air"),
        ("fall-4", 80, "flap_mid", "fall_0", -3, "arm_back_walk_back_half", "sword_demon_walk_back_half", "arm_front_walk_fwd_half", "sword_excalibur_walk_fwd_half"),
        ("fall-5", 80, "flap_low", "fall_1", -4, "arm_back_air", "sword_demon_air", "arm_front_air", "sword_excalibur_air"),
    ]
    for idx, (name, dur, wp, lg, dy, ab, sd, af, se) in enumerate(fall_specs):
        fx_layer = (
            {"part": f"fx_angel_sparkle_{idx % 3}", "x": -1, "y": 14 + dy, "z": 36}
            if wp == "default"
            else {"part": f"fx_angel_sparkle_jump_{idx % 2}", "x": -12, "y": 6 + dy, "z": 36}
        )
        frames.append({
            "name": name,
            "duration": dur,
            "layers": base_char(
                wing_pose=wp,
                tail="tail_up", tail_xy=(21, 65 + dy),
                leg_pose=lg, leg_xy=(51, 100), body_dy=dy, hair="hair_wind",
                arm_b=ab, sword_d=sd, arm_f=af, sword_e=se,
                extra=[fx_layer],
            ),
        })

    # --- 5. LAND (3 frames: 24..26, braced ground absorption -> upright recovery) ---
    frames.append({
        "name": "land-0", "duration": 60,
        "layers": base_char(
            wing_pose="default",
            tail="tail_down", tail_xy=(22, 70),
            leg_pose="crouch", leg_xy=(51, 102), body_dy=+2,
            arm_b="arm_back_brace", sword_d="sword_demon_brace",
            arm_f="arm_front_brace", sword_e="sword_excalibur_brace",
            extra=[{"part": "dust_land_0", "x": 32, "y": 83, "z": 35}],
        ),
    })
    frames.append({
        "name": "land-1", "duration": 70,
        "layers": base_char(
            wing_pose="default",
            tail="tail_idle0", tail_xy=(22, 69),
            leg_pose="idle0", leg_xy=(51, 102), body_dy=+1,
            arm_b="arm_back_walk_fwd_half", sword_d="sword_demon_walk_fwd_half",
            arm_f="arm_front_walk_fwd_half", sword_e="sword_excalibur_walk_fwd_half",
            extra=[{"part": "dust_land_1", "x": 30, "y": 83, "z": 35}],
        ),
    })
    frames.append({
        "name": "land-2", "duration": 80,
        "layers": base_char(
            wing_pose="default",
            tail="tail_idle0", tail_xy=(22, 69),
            leg_pose="idle0", leg_xy=(51, 102), body_dy=0,
        ),
    })

    # --- 6. ACTION: SYNCHRONIZED DUAL-BLADE CRESCENT CROSS SLASH (8 frames: 27..34) ---
    frames.append({
        "name": "action-0", "duration": 65,
        "layers": base_char(
            wing_pose="default",
            tail="tail_down", tail_xy=(20, 69),
            leg_pose="crouch", leg_xy=(50, 102), body_dx=-1, body_dy=+1,
            arm_b="arm_back_windup", arm_b_z=-5, sword_d="sword_demon_windup", sword_d_z=-10,
            arm_f="arm_front_windup", sword_e="sword_excalibur_windup",
        ),
    })
    frames.append({
        "name": "action-1", "duration": 60,
        "layers": base_char(
            wing_pose="default",
            tail="tail_up", tail_xy=(19, 68),
            leg_pose="crouch", leg_xy=(50, 102), body_dx=-2, body_dy=+1,
            arm_b="arm_back_windup_peak", arm_b_z=-5, sword_d="sword_demon_windup_peak", sword_d_z=-10,
            arm_f="arm_front_windup_peak", sword_e="sword_excalibur_windup_peak",
            extra=[{"part": "fx_slash_charge", "x": 16, "y": 14, "z": 38}],
        ),
    })
    frames.append({
        "name": "action-2", "duration": 50,
        "layers": base_char(
            wing_pose="default",
            tail="tail_up", tail_xy=(21, 68),
            leg_pose="slash", leg_xy=(50, 102), body_dx=+1, body_dy=0, hair="hair_wind",
            arm_b="arm_back_slash_in", arm_b_z=21, sword_d="sword_demon_slash_in", sword_d_z=19,
            arm_f="arm_front_slash_mid", sword_e="sword_excalibur_slash_mid",
            extra=[{"part": "fx_slash_excal_arc", "x": 60, "y": 30, "z": 40}],
        ),
    })
    frames.append({
        "name": "action-3", "duration": 55,
        "layers": base_char(
            wing_pose="default",
            tail="tail_idle0", tail_xy=(22, 69),
            leg_pose="slash", leg_xy=(50, 102), body_dx=+2, body_dy=0, hair="hair_wind",
            arm_b="arm_back_slash_high", arm_b_shoulder_xy=(59, 87), arm_b_z=21,
            sword_d="sword_demon_slash_high", sword_d_z=19,
            arm_f="arm_front_slash_low", sword_e="sword_excalibur_slash_low",
            extra=[{"part": "fx_cross_slash", "x": 58, "y": 30, "z": 40}],
        ),
    })
    frames.append({
        "name": "action-4", "duration": 65,
        "layers": base_char(
            wing_pose="default",
            tail="tail_up", tail_xy=(22, 68),
            leg_pose="slash", leg_xy=(50, 102), body_dx=+2, body_dy=+1, hair="hair_wind",
            arm_b="arm_back_slash_follow", arm_b_shoulder_xy=(59, 88), arm_b_z=21,
            sword_d="sword_demon_follow", sword_d_z=19,
            arm_f="arm_front_follow", sword_e="sword_excalibur_follow",
            extra=[{"part": "fx_slash_follow", "x": 54, "y": 28, "z": 38}],
        ),
    })
    frames.append({
        "name": "action-5", "duration": 65,
        "layers": base_char(
            wing_pose="default",
            tail="tail_up", tail_xy=(22, 68),
            leg_pose="slash", leg_xy=(50, 102), body_dx=+1, body_dy=0, hair="hair_wind",
            arm_b="arm_back_recover", arm_b_shoulder_xy=(58, 87), arm_b_z=21,
            sword_d="sword_demon_recover", sword_d_z=19,
            arm_f="arm_front_recover", sword_e="sword_excalibur_recover",
            extra=[{"part": "fx_slash_fade", "x": 64, "y": 34, "z": 40}],
        ),
    })
    frames.append({
        "name": "action-6", "duration": 65,
        "layers": base_char(
            wing_pose="default",
            tail="tail_idle0", tail_xy=(22, 69),
            leg_pose="idle0", leg_xy=(51, 102), body_dx=0, body_dy=0,
            arm_b="arm_back_walk_fwd_half", sword_d="sword_demon_walk_fwd_half",
            arm_f="arm_front_walk_fwd_half", sword_e="sword_excalibur_walk_fwd_half",
        ),
    })
    frames.append({
        "name": "action-7", "duration": 75,
        "layers": base_char(
            wing_pose="default",
            tail="tail_idle0", tail_xy=(22, 69),
            leg_pose="idle0", leg_xy=(51, 102), body_dx=0, body_dy=0,
            sword_d="sword_demon_flicker", sword_e="sword_excalibur_glint",
        ),
    })

    # --- 7. SHOCKED / GRABBED STRUGGLE (4 frames: 35..38) ---
    shocked_specs = [
        ("shocked-0", 105, "open_wide", -2, -1, "fall_0", "fx_shock_0", (31, 0),
         "arm_back_windup", -5, "sword_demon_windup", -10, "arm_front_windup", "sword_excalibur_windup"),
        ("shocked-1", 105, "flap_mid", +2, 0, "fall_1", "fx_shock_1", (31, 0),
         "arm_back_air", 8, "sword_demon_air", 6, "arm_front_air", "sword_excalibur_air"),
        ("shocked-2", 105, "flap_low", -1, -2, "walk_2", "fx_shock_0", (31, -1),
         "arm_back_windup", -5, "sword_demon_windup", -10, "arm_front_windup", "sword_excalibur_windup"),
        ("shocked-3", 105, "flap_mid", +2, -1, "fall_0", "fx_shock_1", (31, 0),
         "arm_back_air", 8, "sword_demon_air", 6, "arm_front_air", "sword_excalibur_air"),
    ]
    for name, dur, wp, bdx, bdy, lg, fx, fxy, ab, abz, sd, sdz, af, se in shocked_specs:
        frames.append({
            "name": name,
            "duration": dur,
            "layers": base_char(
                wing_pose=wp,
                tail="tail_up", tail_xy=(20 + bdx, 67 + bdy),
                leg_pose=lg, leg_xy=(51 + bdx, 101),
                body_dx=bdx, body_dy=bdy,
                head="head_shocked", hair="hair_wind",
                arm_b=ab, arm_b_z=abz, sword_d=sd, sword_d_z=sdz,
                arm_f=af, sword_e=se,
                extra=[{"part": fx, "x": fxy[0] + bdx, "y": fxy[1] + bdy, "z": 40}],
            ),
        })

    # --- 8. ANGRY / FLUSTERED (4 frames: 39..42) ---
    angry_specs = [
        ("angry-0", 115, -1, +1, "crouch", "fx_anger_0"),
        ("angry-1", 115, +1, 0, "slash", "fx_anger_1"),
        ("angry-2", 115, -1, +1, "crouch", "fx_anger_0"),
        ("angry-3", 115, +1, 0, "idle0", "fx_anger_1"),
    ]
    for name, dur, bdx, bdy, lg, fx in angry_specs:
        is_lash = (lg == "slash")
        frames.append({
            "name": name,
            "duration": dur,
            "layers": base_char(
                wing_pose="default",
                tail="tail_up", tail_xy=(20 + bdx, 67 + bdy),
                leg_pose=lg, leg_xy=(51 + bdx, 102),
                body_dx=bdx, body_dy=bdy,
                head="head_angry", hair="hair_wind",
                arm_b="arm_back_windup" if is_lash else "arm_back_idle0",
                arm_b_z=-5 if is_lash else 8,
                arm_f="arm_front_windup" if is_lash else "arm_front_idle0",
                sword_d="sword_demon_windup" if is_lash else "sword_demon_flicker",
                sword_d_z=-10 if is_lash else 6,
                sword_e="sword_excalibur_windup" if is_lash else "sword_excalibur_glint",
                extra=[{"part": fx, "x": 36 + bdx, "y": -2 + bdy, "z": 40}],
            ),
        })

    # --- 9. GROSSED / PEE-PRANK RECOIL (4 frames: 43..46) ---
    grossed_specs = [
        ("grossed-0", 125, -1, +1, "walk_1", "fx_pee_0"),
        ("grossed-1", 125, 0, +1, "crouch", "fx_pee_1"),
        ("grossed-2", 125, -1, +1, "walk_2", "fx_pee_0"),
        ("grossed-3", 125, 0, +1, "crouch", "fx_pee_1"),
    ]
    for name, dur, bdx, bdy, lg, fx in grossed_specs:
        frames.append({
            "name": name,
            "duration": dur,
            "layers": base_char(
                wing_pose="default",
                tail="tail_down", tail_xy=(22 + bdx, 70 + bdy),
                leg_pose=lg, leg_xy=(51 + bdx, 102),
                body_dx=bdx, body_dy=bdy,
                head="head_grossed", hair="hair_idle0",
                arm_b="arm_back_walk_back_max", sword_d="sword_demon_walk_back_max",
                arm_f="arm_front_walk_back_max", sword_e="sword_excalibur_walk_back_max",
                extra=[{"part": fx, "x": 28, "y": 80, "z": -12}],
            ),
        })

    # --- 10. HAPPY / PETTED (4 frames: 47..50) ---
    happy_specs = [
        ("happy-0", 140, 0, "tail_up", (21, 68), "idle0", "fx_happy_heart_0"),
        ("happy-1", 140, -1, "tail_idle0", (22, 69), "walk_2", "fx_happy_heart_1"),
        ("happy-2", 140, 0, "tail_up", (21, 68), "idle0", "fx_happy_heart_0"),
        ("happy-3", 140, -2, "tail_up", (21, 67), "crouch", "fx_happy_heart_1"),
    ]
    for idx, (name, dur, bdy, tl, tlxy, lg, fx) in enumerate(happy_specs):
        is_bounce = (idx % 2 == 1)
        frames.append({
            "name": name,
            "duration": dur,
            "layers": base_char(
                wing_pose="default",
                tail=tl, tail_xy=tlxy,
                leg_pose=lg, leg_xy=(51, 102),
                body_dy=bdy,
                head="head_happy", hair="hair_wind" if bdy < 0 else "hair_idle0",
                arm_b="arm_back_walk_fwd_half" if is_bounce else "arm_back_idle0",
                sword_d="sword_demon_walk_fwd_half" if is_bounce else "sword_demon_flicker",
                arm_f="arm_front_walk_fwd_half" if is_bounce else "arm_front_idle0",
                sword_e="sword_excalibur_walk_fwd_half" if is_bounce else "sword_excalibur_glint",
                extra=[{"part": fx, "x": 31, "y": 1 + bdy, "z": 40}],
            ),
        })

    rig = {
        "version": 1,
        "name": "devil",
        "width": CANVAS_W,
        "height": CANVAS_H,
        "anchor": [ANCHOR_X, ANCHOR_Y],
        "columns": 8,
        "frames": frames,
        "animations": {
            "idle": {"frames": [f"idle-{i}" for i in range(6)], "loop": True},
            "walk": {"frames": [f"walk-{i}" for i in range(8)], "loop": True},
            "jump_up": {"frames": [f"jump_up-{i}" for i in range(4)], "loop": False},
            "fall": {"frames": [f"fall-{i}" for i in range(6)], "loop": True},
            "land": {"frames": [f"land-{i}" for i in range(3)], "loop": False},
            "action": {"frames": [f"action-{i}" for i in range(8)], "loop": False},
            "shocked": {"frames": [f"shocked-{i}" for i in range(4)], "loop": True},
            "angry": {"frames": [f"angry-{i}" for i in range(4)], "loop": True},
            "grossed": {"frames": [f"grossed-{i}" for i in range(4)], "loop": True},
            "happy": {"frames": [f"happy-{i}" for i in range(4)], "loop": True},
        },
    }
    RIG_JSON.write_text(json.dumps(rig, indent=2) + "\n", encoding="utf-8")


def main() -> None:
    build_wing_variants()
    anchors = build_body_and_weapon_variants()
    build_rig_json(anchors)
    print("Generated rebuilt modular 128x128 Devil parts (torso, separate legs, arms, dual swords, 51 frames)!")


if __name__ == "__main__":
    main()
