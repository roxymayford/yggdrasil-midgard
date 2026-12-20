#!/usr/bin/env python3
"""Curates, packs, and previews Super Pixel Effects Gigapack VFX for Yggdrasil Saga & Mythic Bosses.

Attribution (per license.txt):
  "Super Pixel Effects Gigapack - Will Tice / unTied Games"
"""

from __future__ import annotations

import json
import pathlib
from typing import Any

from PIL import Image, ImageDraw

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
GIGAPACK_PNG = pathlib.Path(
    "/home/ubuntu/.gemini/antigravity-cli/brain/ef2dd0db-b2b1-40d8-8fc6-bd7c6979387e/scratch/vfx_pack/"
    "Super Pixel Effects Gigapack (Free Version)/PNG"
)
OUT_ASSETS_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "fx" / "boss_vfx"
OUTBOX_DIR = pathlib.Path("/home/ubuntu/roxterm-outbox/yggdrasil")
ART_OUT_DIR = REPO_ROOT / "art" / "out"

# (asset_id, relative_dir_in_gigapack, fps, step_stride)
VFX_SPECS: list[tuple[str, str, float, int]] = [
    # SAGA — Aspidochelone (Ocean Runes & Eldritch Water Geyser)
    ("aspid_geyser", "Sci-fi/scifi_warp_003/scifi_warp_003_large_blue", 14.0, 1),
    ("aspid_sparkle", "Magic Bursts/round_sparkle_burst_001/round_sparkle_burst_001_large_blue", 14.0, 1),
    # SAGA — Umibozu (Eclipse Abyssal Lightning, Void Vortex & Yokai Death Kanji '死')
    ("umibozu_lightning", "Lightning/lightning_strike_001/lightning_strike_001_large_violet", 12.0, 1),
    ("umibozu_vortex", "Explosions/stylized_explosion_002/stylized_explosion_002_large_violet", 12.0, 1),
    ("umibozu_death_kanji", "Fantasy Spells/spell_death_001/spell_death_001_large_red", 12.0, 3),
    # SAGA — Hydra (Toxic Poison Clouds, Venom Splatter & Acid Shockwave)
    ("hydra_poison", "Fantasy Spells/spell_poison_001/spell_poison_001_large_green", 12.0, 1),
    ("hydra_splatter", "Splatters/burst_splatter_003/burst_splatter_003_large_green", 14.0, 1),
    ("hydra_ring", "Sci-fi/scifi_warp_001/scifi_warp_001_large_green", 13.0, 1),
    # MYTHIC — Leviathan (Volcanic Fire Pillars, Magma Explosion & Boiling Steam)
    ("leviathan_fire", "Fire/fire_looping_003A/fire_looping_003A_large_orange", 11.0, 1),
    ("leviathan_explosion", "Explosions/epic_explosion_001/epic_explosion_001_large_orange", 13.0, 1),
    ("leviathan_steam", "Smoke Bursts/looping_smoke_burst_001/looping_smoke_burst_001_large_gray", 11.0, 1),
    # MYTHIC — Kraken (Abyssal Violet Lightning Bursts & Shockwave Orb)
    ("kraken_lightning", "Lightning/lightning_burst_002/lightning_burst_002_large_violet", 14.0, 1),
    ("kraken_orb", "Lightning/lightning_burst_003/lightning_burst_003_large_violet", 13.0, 1),
    # SHARED — Colossal Water Breach Impact (Jörmungandr / Moby Dick / Megalodon / Mosasaurus) & Victory Burst
    ("boss_water_impact", "Impacts/symmetrical_impact_002/symmetrical_impact_002_large_blue", 14.0, 1),
    ("boss_catch_burst", "Magic Bursts/round_light_burst_001/round_light_burst_001_large_yellow", 14.0, 1),
]


def pack_vfx_strips() -> dict[str, tuple[list[Image.Image], dict[str, Any]]]:
    OUT_ASSETS_DIR.mkdir(parents=True, exist_ok=True)
    manifest_effects: dict[str, Any] = {}
    loaded: dict[str, tuple[list[Image.Image], dict[str, Any]]] = {}
    total_bytes = 0

    for asset_id, rel_dir, fps, stride in VFX_SPECS:
        src_dir = GIGAPACK_PNG / rel_dir
        all_frames = sorted(src_dir.glob("frame*.png"))
        assert all_frames, f"Missing frames in {src_dir}"
        picked_paths = all_frames[::stride]
        frames = [Image.open(p).convert("RGBA") for p in picked_paths]
        fw, fh = frames[0].size
        strip = Image.new("RGBA", (fw * len(frames), fh), (0, 0, 0, 0))
        for i, fr in enumerate(frames):
            strip.paste(fr, (i * fw, 0))
        out_png = OUT_ASSETS_DIR / f"{asset_id}.png"
        strip.save(out_png, format="PNG", optimize=True)
        total_bytes += out_png.stat().st_size
        meta = {
            "image": f"{asset_id}.png",
            "frameWidth": fw,
            "frameHeight": fh,
            "frameCount": len(frames),
            "fps": fps,
        }
        manifest_effects[asset_id] = meta
        loaded[asset_id] = (frames, meta)

    manifest = {
        "schemaVersion": 1,
        "attribution": "Super Pixel Effects Gigapack - Will Tice / unTied Games",
        "effects": manifest_effects,
    }
    (OUT_ASSETS_DIR / "boss_vfx.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Packed {len(VFX_SPECS)} boss VFX strips -> {OUT_ASSETS_DIR} ({total_bytes / 1024:.1f} KiB total)")
    return loaded


def load_boss_frame(prop_id: str, frame_idx: int = 2) -> Image.Image:
    base = REPO_ROOT / "app" / "src" / "main" / "assets" / "props" / prop_id
    meta = json.loads((base / f"{prop_id}.json").read_text(encoding="utf-8"))
    img_path = base / meta.get("image", "body_sheet.png")
    sheet = Image.open(img_path).convert("RGBA")
    fw, fh = int(meta["frameWidth"]), int(meta["frameHeight"])
    cols = int(meta.get("columns", max(1, sheet.width // fw)))
    idx = min(frame_idx, max(0, (sheet.width // fw) * (sheet.height // fh) - 1))
    r, c = divmod(idx, cols)
    return sheet.crop((c * fw, r * fh, (c + 1) * fw, (r + 1) * fh))


def paste_centered(dst: Image.Image, src: Image.Image, cx: int, cy: int, scale: float = 1.0) -> None:
    if abs(scale - 1.0) > 0.02:
        nw = max(1, int(round(src.width * scale)))
        nh = max(1, int(round(src.height * scale)))
        src = src.resize((nw, nh), Image.Resampling.NEAREST)
    x = int(round(cx - src.width / 2))
    y = int(round(cy - src.height / 2))
    # Safe alpha_composite even when partially outside bounds
    tmp = Image.new("RGBA", dst.size, (0, 0, 0, 0))
    tmp.paste(src, (x, y))
    dst.alpha_composite(tmp)


def render_boss_panel(
    boss_name: str,
    boss_img: Image.Image,
    vfx: dict[str, tuple[list[Image.Image], dict[str, Any]]],
    t_idx: int,
) -> Image.Image:
    pw, ph = 380, 210
    sky_col = {
        "ASPIDOCHELONE": (18, 34, 52, 255),
        "UMIBOZU": (11, 10, 24, 255),
        "HYDRA": (14, 34, 34, 255),
        "LEVIATHAN": (34, 16, 20, 255),
        "KRAKEN": (24, 16, 38, 255),
        "VICTORY": (26, 24, 44, 255),
    }[boss_name]
    water_col = {
        "ASPIDOCHELONE": (20, 74, 108, 255),
        "UMIBOZU": (14, 20, 44, 255),
        "HYDRA": (18, 66, 62, 255),
        "LEVIATHAN": (62, 26, 24, 255),
        "KRAKEN": (28, 34, 72, 255),
        "VICTORY": (24, 62, 98, 255),
    }[boss_name]

    panel = Image.new("RGBA", (pw, ph), sky_col)
    draw = ImageDraw.Draw(panel)
    water_y = 158
    draw.rectangle([0, water_y, pw, ph], fill=water_col)
    draw.rectangle([0, water_y, pw, water_y + 3], fill=(150, 215, 245, 255))

    def vf(key: str, offset: int = 0) -> Image.Image:
        frs = vfx[key][0]
        return frs[(t_idx + offset) % len(frs)]

    cx = pw // 2

    # Back-layer VFX (behind boss!)
    if boss_name == "ASPIDOCHELONE":
        paste_centered(panel, vf("aspid_geyser", 0), cx - 105, water_y - 36, 1.0)
        paste_centered(panel, vf("aspid_geyser", 5), cx + 105, water_y - 36, 1.0)
    elif boss_name == "UMIBOZU":
        paste_centered(panel, vf("umibozu_death_kanji", 0), cx, 66, 1.8)
        paste_centered(panel, vf("umibozu_lightning", 0), cx - 110, 92, 1.2)
        paste_centered(panel, vf("umibozu_lightning", 3), cx + 110, 92, 1.2)
    elif boss_name == "HYDRA":
        paste_centered(panel, vf("hydra_ring", 0), cx, water_y - 38, 1.25)
    elif boss_name == "LEVIATHAN":
        paste_centered(panel, vf("leviathan_steam", 0), cx - 115, water_y - 26, 1.1)
        paste_centered(panel, vf("leviathan_steam", 7), cx + 115, water_y - 26, 1.1)
    elif boss_name == "KRAKEN":
        paste_centered(panel, vf("kraken_orb", 0), cx, water_y - 44, 1.35)
    elif boss_name == "VICTORY":
        paste_centered(panel, vf("boss_catch_burst", 0), cx, water_y - 54, 1.25)

    # Colossal Boss Sprite emerging from lake
    boss_scale = min(280.0 / boss_img.width, 130.0 / boss_img.height)
    paste_centered(panel, boss_img, cx, water_y - 42, boss_scale)

    # Front-layer VFX (in front of boss / along lake surface!)
    if boss_name == "ASPIDOCHELONE":
        paste_centered(panel, vf("aspid_sparkle", 2), cx - 55, 86, 1.1)
        paste_centered(panel, vf("aspid_sparkle", 8), cx + 65, 92, 1.0)
        paste_centered(panel, vf("boss_water_impact", 0), cx, water_y - 2, 1.1)
    elif boss_name == "UMIBOZU":
        paste_centered(panel, vf("umibozu_vortex", 2), cx, water_y - 14, 1.15)
    elif boss_name == "HYDRA":
        paste_centered(panel, vf("hydra_poison", 0), cx - 90, water_y - 18, 0.95)
        paste_centered(panel, vf("hydra_poison", 8), cx + 90, water_y - 18, 0.95)
        paste_centered(panel, vf("hydra_splatter", 2), cx, water_y - 22, 1.1)
    elif boss_name == "LEVIATHAN":
        paste_centered(panel, vf("leviathan_fire", 0), cx - 102, water_y - 34, 0.9)
        paste_centered(panel, vf("leviathan_fire", 2), cx + 102, water_y - 34, 0.9)
        paste_centered(panel, vf("leviathan_explosion", 3), cx, water_y - 22, 1.05)
    elif boss_name == "KRAKEN":
        paste_centered(panel, vf("kraken_lightning", 0), cx - 95, water_y - 20, 1.1)
        paste_centered(panel, vf("kraken_lightning", 4), cx + 95, water_y - 20, 1.1)
        paste_centered(panel, vf("boss_water_impact", 3), cx, water_y, 1.1)
    elif boss_name == "VICTORY":
        paste_centered(panel, vf("boss_water_impact", 2), cx, water_y, 1.25)

    return panel


def main() -> None:
    vfx = pack_vfx_strips()

    boss_sprites = {
        "ASPIDOCHELONE": load_boss_frame("aspidochelone_boss", 2),
        "UMIBOZU": load_boss_frame("umibozu_boss", 2),
        "HYDRA": load_boss_frame("hydra_boss", 2),
        "LEVIATHAN": load_boss_frame("leviathan_boss", 2),
        "KRAKEN": load_boss_frame("kraken_boss", 2),
        "VICTORY": load_boss_frame("umibozu_boss", 1),
    }

    titles = [
        ("ASPIDOCHELONE", "SAGA: ASPIDOCHELONE (Geyser + Norse Sparkle + Breach)"),
        ("UMIBOZU", "SAGA: UMIBOZU (Death Kanji '死' + Abyssal Lightning + Vortex)"),
        ("HYDRA", "SAGA: HYDRA (Poison Clouds + Acid Splatter + Toxic Ring)"),
        ("LEVIATHAN", "MYTHIC: LEVIATHAN (Fire Pillars + Magma Blast + Steam)"),
        ("KRAKEN", "MYTHIC: KRAKEN (Violet Lightning + Shock Orb + Slam)"),
        ("VICTORY", "SHARED: BOSS CATCH BURST + WATER BREACH IMPACT"),
    ]

    pw, ph = 380, 210
    pad = 12
    lbl_h = 24
    cols, rows = 2, 3
    W = cols * (pw + pad) + pad
    H = rows * (ph + lbl_h + pad) + pad

    # 1. High-impact static showcase PNG (peak frame t=4)
    def build_board(t_idx: int) -> Image.Image:
        board = Image.new("RGBA", (W, H), (14, 13, 22, 255))
        draw = ImageDraw.Draw(board)
        for i, (bkey, title) in enumerate(titles):
            r, c = divmod(i, cols)
            x = pad + c * (pw + pad)
            y = pad + r * (ph + lbl_h + pad)
            draw.rectangle([x - 2, y - 2, x + pw + 1, y + ph + lbl_h + 1], fill=(24, 22, 38, 255), outline=(92, 132, 198, 255), width=2)
            draw.text((x + 8, y + 6), title, fill=(255, 226, 130, 255))
            panel = render_boss_panel(bkey, boss_sprites[bkey], vfx, t_idx)
            board.alpha_composite(panel, (x, y + lbl_h))
        return board

    showcase = build_board(4)
    ART_OUT_DIR.mkdir(parents=True, exist_ok=True)
    OUTBOX_DIR.mkdir(parents=True, exist_ok=True)
    showcase_path = OUTBOX_DIR / "boss_saga_mythic_vfx_showcase.png"
    showcase.save(showcase_path, format="PNG")
    showcase.save(ART_OUT_DIR / "boss_saga_mythic_vfx_showcase.png", format="PNG")

    # 2. Animated 14-frame preview GIF showing EVERY boss VFX moving live!
    gif_frames = [build_board(t).convert("P", palette=Image.Palette.ADAPTIVE, colors=255) for t in range(14)]
    gif_path = OUTBOX_DIR / "boss_saga_mythic_vfx_anim.gif"
    gif_frames[0].save(
        gif_path,
        save_all=True,
        append_images=gif_frames[1:],
        duration=95,
        loop=0,
        optimize=True,
    )
    print(f"Saved preview PNG: {showcase_path} ({showcase.size})")
    print(f"Saved animated GIF: {gif_path} ({gif_path.stat().st_size / 1024:.1f} KiB)")


if __name__ == "__main__":
    main()
