#!/usr/bin/env python3
"""Packs production-ready Hell Battleground actors & PVFX Foundry (CC0) strips into app/src/main/assets/:

1. app/src/main/assets/fx/pvfx/
   - pvfx_pack.json + 29 compact horizontal RGBA strips (Jormungandr SAGA, Leviathan MYTHIC,
     Hell Hero skills/morph, Skeleton/Wizard/Demon Lord skills & telegraphs).
2. app/src/main/assets/hell/actors/
   - hell_actors.json + 5 foot-aligned multi-row actor sprite sheets:
     * nightborne.png  (80x80)
     * hell_knight.png (120x80)
     * skeleton.png    (44x38, unified foot-aligned)
     * evil_wizard.png (200x168, trimmed & foot-aligned)
     * demon_lord.png  (288x160)
"""

from __future__ import annotations

import json
import pathlib

from PIL import Image

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
SCRATCH = pathlib.Path(
    "/home/ubuntu/.gemini/antigravity-cli/brain/ef2dd0db-b2b1-40d8-8fc6-bd7c6979387e/scratch/hell_battleground"
)
PVFX_ROOT = SCRATCH / "ui_pack" / "effects"
MOBS_ROOT = SCRATCH / "mobs"
OUT_PVFX = REPO_ROOT / "app" / "src" / "main" / "assets" / "fx" / "pvfx"
OUT_ACTORS = REPO_ROOT / "app" / "src" / "main" / "assets" / "hell" / "actors"


def load_pvfx_frames(rel_path: str) -> list[Image.Image]:
    d = PVFX_ROOT / rel_path / "lit" / "grid"
    man = json.loads((d / "manifest.json").read_text(encoding="utf-8"))
    sh = Image.open(d / "sprite-sheet.png").convert("RGBA")
    return [
        sh.crop((f["sheet"]["x"], f["sheet"]["y"], f["sheet"]["x"] + f["sheet"]["width"], f["sheet"]["y"] + f["sheet"]["height"]))
        for f in man["frames"]
    ]


def pack_pvfx_strip(effect_id: str, rel_path: str, fps: float, max_frames: int = 16) -> dict:
    frames = load_pvfx_frames(rel_path)
    # Uniformly subsample if > max_frames to keep strips crisp & lean in memory
    if len(frames) > max_frames:
        indices = [int(round(i * (len(frames) - 1) / (max_frames - 1))) for i in range(max_frames)]
        frames = [frames[i] for i in indices]

    fw, fh = frames[0].size
    strip = Image.new("RGBA", (fw * len(frames), fh), (0, 0, 0, 0))
    for i, fr in enumerate(frames):
        strip.paste(fr, (i * fw, 0))
    out_file = f"{effect_id}.png"
    strip.save(OUT_PVFX / out_file, format="PNG", optimize=True)
    return {
        "image": out_file,
        "frameWidth": fw,
        "frameHeight": fh,
        "frameCount": len(frames),
        "fps": fps,
    }


def slice_row(path: pathlib.Path, fw: int, fh: int, count: int, row: int = 0) -> list[Image.Image]:
    sh = Image.open(path).convert("RGBA")
    return [sh.crop((i * fw, row * fh, (i + 1) * fw, (row + 1) * fh)) for i in range(count)]


def pack_uniform_grid(
    actor_id: str,
    clips: list[tuple[str, list[Image.Image], float, bool]],
    fw: int,
    fh: int,
    foot_y: int,
    align_bottom: bool = False,
) -> dict:
    max_cols = max(len(frames) for _, frames, _, _ in clips)
    sheet = Image.new("RGBA", (max_cols * fw, len(clips) * fh), (0, 0, 0, 0))
    anim_meta: dict[str, dict] = {}
    for row_idx, (clip_name, frames, fps, loop) in enumerate(clips):
        for col_idx, fr in enumerate(frames):
            if align_bottom:
                # Center horizontally, snap bottom of sprite to foot_y
                bb = fr.getbbox()
                if bb is not None:
                    cr = fr.crop(bb)
                    dx = col_idx * fw + (fw - cr.width) // 2
                    dy = row_idx * fh + (foot_y - cr.height)
                    sheet.alpha_composite(cr, (max(col_idx * fw, dx), max(row_idx * fh, dy)))
            else:
                dx = col_idx * fw + (fw - fr.width) // 2
                dy = row_idx * fh + (fh - fr.height) // 2
                sheet.paste(fr, (dx, dy))
        anim_meta[clip_name] = {
            "row": row_idx,
            "frameCount": len(frames),
            "fps": fps,
            "loop": loop,
        }
    out_file = f"{actor_id}.png"
    sheet.save(OUT_ACTORS / out_file, format="PNG", optimize=True)
    return {
        "image": out_file,
        "frameWidth": fw,
        "frameHeight": fh,
        "footY": foot_y,
        "animations": anim_meta,
    }


def build_pvfx_pack() -> None:
    OUT_PVFX.mkdir(parents=True, exist_ok=True)
    specs = [
        # Jormungandr (SAGA) Lake VFX
        ("jorm_storm_field", "lightning/storm-field", 14.0, 14),
        ("jorm_lightning_strike", "lightning/lightning-strike", 15.0, 14),
        ("jorm_water_geyser", "water/water-geyser", 14.0, 14),
        ("jorm_tidal_wave", "water/tidal-wave", 14.0, 14),
        ("jorm_toxic_explosion", "explosions/toxic-explosion", 14.0, 14),
        # Leviathan (MYTHIC) Lake VFX (also reused by Hell Knight & Demon Lord!)
        ("levi_fire_nova", "explosions/fire-nova", 14.0, 14),
        ("levi_lava_geyser", "hazards/lava-geyser", 13.0, 14),
        ("levi_fire_pillar", "fire/fire-pillar", 14.0, 14),
        ("levi_fire_breath", "fire/fire-breath", 15.0, 14),
        ("levi_lava_burst", "fire/lava-burst", 14.0, 14),
        # Hell Battleground Hero & Morph VFX
        ("hell_shadow_explosion", "explosions/shadow-explosion", 15.0, 14),
        ("hell_void_implosion", "shadow/void-implosion", 15.0, 14),
        ("hell_void_rift", "shadow/void-rift", 15.0, 14),
        ("hell_shadow_step", "shadow/shadow-step", 16.0, 12),
        ("hell_x_slash", "melee/x-slash", 16.0, 12),
        ("hell_fire_dash", "fire/fire-dash", 16.0, 12),
        ("hell_greatsword_sweep", "melee/greatsword-sweep", 16.0, 12),
        ("hell_holy_sword_fall", "holy/holy-sword-fall", 14.0, 14),
        # Hell Battleground Mob/Boss Skills & Telegraphs
        ("hell_attack_glint", "telegraphs/attack-glint", 16.0, 10),
        ("hell_ground_crack_warn", "telegraphs/ground-crack-warn", 14.0, 12),
        ("hell_boss_roar_wave", "telegraphs/boss-roar-wave", 14.0, 12),
        ("hell_meteor_shadow", "telegraphs/meteor-shadow", 14.0, 12),
        ("hell_bone_spike_erupt", "shadow/bone-spike-erupt", 14.0, 14),
        ("hell_shadow_bolt", "shadow/shadow-bolt", 15.0, 12),
        ("hell_shadow_spikes", "shadow/shadow-spikes", 14.0, 14),
        ("hell_blink_out", "arcane/blink-out", 16.0, 10),
        ("hell_teleport_in", "arcane/teleport-in", 16.0, 10),
        ("hell_meteor_strike", "fire/meteor-strike", 14.0, 14),
        ("hell_fire_tornado", "fire/fire-tornado", 14.0, 14),
    ]
    effects = {}
    for eid, rel, fps, mf in specs:
        effects[eid] = pack_pvfx_strip(eid, rel, fps, mf)

    manifest = {
        "schemaVersion": 1,
        "attribution": "PVFX Foundry (CC0 1.0 Universal)",
        "effects": effects,
    }
    (OUT_PVFX / "pvfx_pack.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    total_kb = sum(p.stat().st_size for p in OUT_PVFX.glob("*.png")) / 1024.0
    print(f"Packed {len(effects)} PVFX strips into {OUT_PVFX} ({total_kb:.1f} KiB)")


def build_knight_armed_frames(base_frames: list[Image.Image], is_run: bool) -> list[Image.Image]:
    """Composites Hero Knight's authentic steel greatsword (exact atk0 palette & 1px outline) into his hand."""
    # Exact palette sampled from Hero Knight Colour1 _Attack.png frame 0
    OUTLINE = (24, 20, 37, 255)
    STEEL_HI = (232, 232, 224, 255)
    STEEL_MID = (192, 194, 184, 255)
    STEEL_SHD = (132, 138, 134, 255)
    GOLD_HI = (214, 166, 78, 255)
    GOLD_SHD = (140, 96, 44, 255)

    def draw_greatsword(frame: Image.Image, grip_x: int, grip_y: int, angle_deg: float) -> Image.Image:
        out = frame.copy()
        sw = Image.new("RGBA", frame.size, (0, 0, 0, 0))
        px = sw.load()
        import math
        rad = math.radians(angle_deg)
        ca, sa = math.cos(rad), math.sin(rad)
        nx, ny = -sa, ca

        # Inverse-mapped pixel-perfect rasterizer (ZERO interior holes / speckles!)
        blade_mask: set[tuple[int, int]] = set()
        for iy in range(max(0, grip_y - 32), min(sw.height, grip_y + 32)):
            for ix in range(max(0, grip_x - 32), min(sw.width, grip_x + 32)):
                dx = ix - grip_x
                dy = iy - grip_y
                u = dx * ca + dy * sa
                v = dx * nx + dy * ny
                col = None
                if -3.2 <= u < 1.6 and abs(v) <= 0.85:
                    col = GOLD_HI if u < -1.8 else GOLD_SHD
                elif 1.6 <= u < 3.4 and abs(v) <= 3.1:
                    col = GOLD_HI if v <= 0.2 else GOLD_SHD
                elif 3.4 <= u <= 25.5:
                    taper = 2.1 if u < 20.5 else max(0.35, 2.1 * (1.0 - (u - 20.5) / 5.5))
                    if abs(v) <= taper:
                        if v < -0.55:
                            col = STEEL_HI
                        elif v <= 0.55:
                            col = STEEL_MID
                        else:
                            col = STEEL_SHD
                if col is not None:
                    px[ix, iy] = col
                    blade_mask.add((ix, iy))

        # Crisp 1px outer silhouette around exact filled pixels
        for ix, iy in list(blade_mask):
            for ox, oy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                nxp, nyp = ix + ox, iy + oy
                if (nxp, nyp) not in blade_mask and 0 <= nxp < sw.width and 0 <= nyp < sw.height:
                    px[nxp, nyp] = OUTLINE

        res = Image.new("RGBA", frame.size, (0, 0, 0, 0))
        res.alpha_composite(sw)
        res.alpha_composite(out)
        # Re-stamp crossguard + grip in front of hand for crisp hold readability
        for iy in range(max(0, grip_y - 6), min(sw.height, grip_y + 6)):
            for ix in range(max(0, grip_x - 6), min(sw.width, grip_x + 6)):
                if (ix, iy) in blade_mask:
                    dx = ix - grip_x
                    dy = iy - grip_y
                    u = dx * ca + dy * sa
                    if -2.8 <= u <= 3.3:
                        res.putpixel((ix, iy), px[ix, iy])
        return res

    armed: list[Image.Image] = []
    for idx, fr in enumerate(base_frames):
        if is_run:
            # Battle sprint carry: broad sword angled cleanly back & slightly upward from trailing hand!
            bob = -1 if idx in (1, 2, 6, 7) else 0
            sway = -1 if idx in (0, 1, 2, 3, 4) else 1
            armed.append(draw_greatsword(fr, grip_x=48 + sway, grip_y=63 + bob, angle_deg=194.0))
        else:
            # Combat ready idle: broad sword held firmly forward-right & angled slightly down-forward!
            bob = 1 if idx in (4, 5, 6, 7) else 0
            armed.append(draw_greatsword(fr, grip_x=61, grip_y=62 + bob, angle_deg=24.0))
    return armed


def build_actors_pack() -> None:
    OUT_ACTORS.mkdir(parents=True, exist_ok=True)
    actors: dict[str, dict] = {}

    # 1. NightBorne (80x80 native)
    nb_sh = SCRATCH / "char1" / "NightBorne.png"
    actors["nightborne"] = pack_uniform_grid(
        "nightborne",
        [
            ("idle", slice_row(nb_sh, 80, 80, 9, 0), 10.0, True),
            ("run", slice_row(nb_sh, 80, 80, 6, 1), 12.0, True),
            ("attack", slice_row(nb_sh, 80, 80, 12, 2), 18.0, False),
            ("hurt", slice_row(nb_sh, 80, 80, 5, 3), 12.0, False),
            ("death", slice_row(nb_sh, 80, 80, 23, 4), 14.0, False),
        ],
        fw=80, fh=80, foot_y=64, align_bottom=False,
    )

    # 2. Hell Knight (Hero Knight Colour1/Outline, 120x80 native + idle_armed & run_armed!)
    kn_dir = SCRATCH / "char2" / "Colour1" / "Outline" / "120x80_PNGSheets"
    kn_idle = slice_row(kn_dir / "_Idle.png", 120, 80, 10)
    kn_run = slice_row(kn_dir / "_Run.png", 120, 80, 10)
    kn_idle_armed = build_knight_armed_frames(kn_idle, is_run=False)
    kn_run_armed = build_knight_armed_frames(kn_run, is_run=True)
    actors["hell_knight"] = pack_uniform_grid(
        "hell_knight",
        [
            ("idle", kn_idle, 10.0, True),
            ("run", kn_run, 13.0, True),
            ("jump", slice_row(kn_dir / "_Jump.png", 120, 80, 3), 10.0, False),
            ("fall", slice_row(kn_dir / "_Fall.png", 120, 80, 3), 10.0, True),
            ("dash", slice_row(kn_dir / "_Dash.png", 120, 80, 2), 12.0, True),
            ("attack", slice_row(kn_dir / "_Attack.png", 120, 80, 4), 14.0, False),
            ("combo", slice_row(kn_dir / "_AttackCombo2hit.png", 120, 80, 10), 15.0, False),
            ("hurt", slice_row(kn_dir / "_Hit.png", 120, 80, 1), 8.0, False),
            ("death", slice_row(kn_dir / "_Death.png", 120, 80, 10), 11.0, False),
            ("idle_armed", kn_idle_armed, 10.0, True),
            ("run_armed", kn_run_armed, 13.0, True),
        ],
        fw=120, fh=80, foot_y=80, align_bottom=False,
    )

    # 3. Skeleton Minion (foot-aligned 44x38 across all 6 animations!)
    sk_dir = MOBS_ROOT / "pack3" / "Skeleton" / "Sprite Sheets"
    actors["skeleton"] = pack_uniform_grid(
        "skeleton",
        [
            ("idle", slice_row(sk_dir / "Skeleton Idle.png", 24, 32, 11), 10.0, True),
            ("walk", slice_row(sk_dir / "Skeleton Walk.png", 22, 33, 13), 12.0, True),
            ("react", slice_row(sk_dir / "Skeleton React.png", 22, 32, 4), 10.0, False),
            ("attack", slice_row(sk_dir / "Skeleton Attack.png", 43, 37, 18), 15.0, False),
            ("hurt", slice_row(sk_dir / "Skeleton Hit.png", 30, 32, 8), 14.0, False),
            ("death", slice_row(sk_dir / "Skeleton Dead.png", 33, 32, 15), 12.0, False),
        ],
        fw=44, fh=38, foot_y=37, align_bottom=True,
    )

    # 4. Evil Wizard 2 Elite (crop consistent 200x168 window around native 250x250 frames to keep exact pivot!)
    wz_dir = MOBS_ROOT / "pack1" / "EVil Wizard 2" / "Sprites"
    def crop_wz(frames: list[Image.Image]) -> list[Image.Image]:
        # Native 250x250 has feet at y=168 and center around x=125 -> crop x=[25..225], y=[10..178] => 200x168!
        return [fr.crop((25, 10, 225, 178)) for fr in frames]

    actors["evil_wizard"] = pack_uniform_grid(
        "evil_wizard",
        [
            ("idle", crop_wz(slice_row(wz_dir / "Idle.png", 250, 250, 8)), 10.0, True),
            ("run", crop_wz(slice_row(wz_dir / "Run.png", 250, 250, 8)), 12.0, True),
            ("jump", crop_wz(slice_row(wz_dir / "Jump.png", 250, 250, 2)), 10.0, False),
            ("fall", crop_wz(slice_row(wz_dir / "Fall.png", 250, 250, 2)), 10.0, True),
            ("attack1", crop_wz(slice_row(wz_dir / "Attack1.png", 250, 250, 8)), 13.0, False),
            ("attack2", crop_wz(slice_row(wz_dir / "Attack2.png", 250, 250, 8)), 13.0, False),
            ("hurt", crop_wz(slice_row(wz_dir / "Take hit.png", 250, 250, 3)), 12.0, False),
            ("death", crop_wz(slice_row(wz_dir / "Death.png", 250, 250, 7)), 10.0, False),
        ],
        fw=200, fh=168, foot_y=158, align_bottom=False,
    )

    # 5. Demon Lord Overlord Boss (288x160 native)
    dm_sh = MOBS_ROOT / "pack2" / "boss_demon_slime_FREE_v1.0" / "spritesheets" / "demon_slime_FREE_v1.0_288x160_spritesheet.png"
    actors["demon_lord"] = pack_uniform_grid(
        "demon_lord",
        [
            ("idle", slice_row(dm_sh, 288, 160, 6, 0), 9.0, True),
            ("walk", slice_row(dm_sh, 288, 160, 12, 1), 11.0, True),
            ("cleave", slice_row(dm_sh, 288, 160, 15, 2), 14.0, False),
            ("hurt", slice_row(dm_sh, 288, 160, 5, 3), 12.0, False),
            ("death", slice_row(dm_sh, 288, 160, 22, 4), 11.0, False),
        ],
        fw=288, fh=160, foot_y=160, align_bottom=False,
    )

    manifest = {
        "schemaVersion": 1,
        "actors": actors,
    }
    (OUT_ACTORS / "hell_actors.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    total_kb = sum(p.stat().st_size for p in OUT_ACTORS.glob("*.png")) / 1024.0
    print(f"Packed {len(actors)} Hell actors into {OUT_ACTORS} ({total_kb:.1f} KiB)")


def main() -> None:
    build_pvfx_pack()
    build_actors_pack()


if __name__ == "__main__":
    main()
