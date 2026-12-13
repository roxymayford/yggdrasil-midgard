#!/usr/bin/env python3
"""
Deterministic production exporter for RoxTerm Hell Kingdom assets.

Reads Pixelbolt recipes from art/recipes/*.json for the Bot companions, tiles, props, UI,
and FX, and delegates Devil 96x96 single-design asset compilation & QA to
scripts/art/build_devil96.py, writing runtime PNGs and JSON manifests into
app/src/main/assets/.
"""

from __future__ import annotations

import json
import pathlib
import shutil
import subprocess
import sys
from typing import Any

from PIL import Image

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
PIXELBOLT_BIN = REPO_ROOT / "tools" / "pixelbolt" / "bin" / "pixelbolt.js"
RECIPES_DIR = REPO_ROOT / "art" / "recipes"
TMP_DIR = REPO_ROOT / "art" / "tmp" / "export_prod"
ASSETS_DIR = REPO_ROOT / "app" / "src" / "main" / "assets"

CHARACTER_IDS = ["devil", "sloth_bot", "greed_bot", "commander_bot"]


def run_pixelbolt_render(
    recipe_input: pathlib.Path | dict[str, Any],
    out_dir: pathlib.Path,
    palette_base_dir: pathlib.Path | None = None,
) -> dict[str, Any]:
    if out_dir.exists():
        shutil.rmtree(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    if isinstance(recipe_input, pathlib.Path):
        cmd = [
            "node",
            str(PIXELBOLT_BIN),
            "render",
            str(recipe_input),
            "--out",
            str(out_dir),
            "--scale",
            "1",
            "--force",
        ]
        proc = subprocess.run(cmd, cwd=str(REPO_ROOT), capture_output=True, text=True, check=False)
    else:
        cmd = [
            "node",
            str(PIXELBOLT_BIN),
            "render",
            "-",
            "--out",
            str(out_dir),
            "--scale",
            "1",
            "--force",
        ]
        # Inline palette if using stdin so $ref resolution is independent of cwd.
        payload = json.dumps(recipe_input)
        cwd = str(palette_base_dir or RECIPES_DIR)
        proc = subprocess.run(
            cmd, input=payload, cwd=cwd, capture_output=True, text=True, check=False
        )

    if proc.returncode != 0:
        raise RuntimeError(
            f"Pixelbolt render failed ({proc.returncode}):\nSTDOUT:\n{proc.stdout}\nSTDERR:\n{proc.stderr}"
        )
    return json.loads(proc.stdout)


def resolve_recipe_with_inlined_palette(recipe_path: pathlib.Path) -> dict[str, Any]:
    data = json.loads(recipe_path.read_text(encoding="utf-8"))
    palette_field = data.get("palette")
    if isinstance(palette_field, dict) and "$ref" in palette_field:
        ref_path = (recipe_path.parent / palette_field["$ref"]).resolve()
        palette_data = json.loads(ref_path.read_text(encoding="utf-8"))
        data["palette"] = palette_data["palette"]
    return data


def build_animations_manifest(recipe: dict[str, Any]) -> dict[str, Any]:
    frames_list = recipe["frames"]
    name_to_idx = {f["name"]: i for i, f in enumerate(frames_list)}
    name_to_dur = {f["name"]: int(f.get("duration", 100)) for f in frames_list}
    anims: dict[str, Any] = {}
    for anim_name, anim_spec in recipe["animations"].items():
        frame_names = anim_spec["frames"]
        indices = [name_to_idx[fn] for fn in frame_names]
        durations = [name_to_dur[fn] for fn in frame_names]
        avg_ms = sum(durations) / max(1, len(durations))
        fps = round(1000.0 / avg_ms, 2) if avg_ms > 0 else 8.0
        anims[anim_name] = {
            "frames": indices,
            "durationsMs": durations,
            "fps": fps,
            "loop": bool(anim_spec.get("loop", True)),
        }
    return anims


def crop_first_frame_icon(sheet_path: pathlib.Path, out_path: pathlib.Path, w: int, h: int) -> None:
    with Image.open(sheet_path) as im:
        rgba = im.convert("RGBA")
        icon = rgba.crop((0, 0, w, h))
        icon.save(out_path, format="PNG")


def export_devil() -> None:
    """Delegate Devil 96x96 single-design export to scripts/art/build_devil96.py."""
    devil_script = REPO_ROOT / "scripts" / "art" / "build_devil96.py"
    out_char_dir = ASSETS_DIR / "characters" / "devil"
    out_char_dir.mkdir(parents=True, exist_ok=True)
    for stale in out_char_dir.glob("wearable_*.png"):
        stale.unlink()

    proc = subprocess.run(
        [sys.executable, str(devil_script), "--prod", "--check"],
        cwd=str(REPO_ROOT),
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError(
            f"build_devil96.py failed ({proc.returncode}):\nSTDOUT:\n{proc.stdout}\nSTDERR:\n{proc.stderr}"
        )


def export_bot(bot_id: str) -> None:
    recipe_path = RECIPES_DIR / f"{bot_id}.json"
    recipe = json.loads(recipe_path.read_text(encoding="utf-8"))
    out_char_dir = ASSETS_DIR / "characters" / bot_id
    out_char_dir.mkdir(parents=True, exist_ok=True)

    render_dir = TMP_DIR / bot_id
    run_pixelbolt_render(recipe_path, render_dir)
    rendered_png = render_dir / f"{bot_id}.png"
    shutil.copy2(rendered_png, out_char_dir / "sheet.png")
    crop_first_frame_icon(rendered_png, out_char_dir / "icon.png", recipe["width"], recipe["height"])

    manifest = {
        "schemaVersion": 1,
        "id": bot_id,
        "image": "sheet.png",
        "frameWidth": recipe["width"],
        "frameHeight": recipe["height"],
        "columns": int(recipe["sheet"]["columns"]),
        "anchor": {"x": int(recipe["anchor"][0]), "y": int(recipe["anchor"][1])},
        "animations": build_animations_manifest(recipe),
        "wearables": [],
    }
    (out_char_dir / f"{bot_id}.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8"
    )


def export_tiles_and_props() -> None:
    out_tiles_dir = ASSETS_DIR / "tiles"
    out_tiles_dir.mkdir(parents=True, exist_ok=True)
    stale_hell_sheet = out_tiles_dir / "hell_tiles_sheet.png"
    if stale_hell_sheet.is_file():
        stale_hell_sheet.unlink()

    tiles_recipe_path = RECIPES_DIR / "realm_tiles.json"
    tiles_recipe = json.loads(tiles_recipe_path.read_text(encoding="utf-8"))
    tiles_render_dir = TMP_DIR / "realm_tiles"
    run_pixelbolt_render(tiles_recipe_path, tiles_render_dir)
    shutil.copy2(tiles_render_dir / "realm_tiles.png", out_tiles_dir / "realm_tiles_sheet.png")

    props_recipe_path = RECIPES_DIR / "props.json"
    props_render_dir = TMP_DIR / "props"
    run_pixelbolt_render(props_recipe_path, props_render_dir)
    shutil.copy2(props_render_dir / "props.png", out_tiles_dir / "props_sheet.png")

    tile_names = {f["name"]: i for i, f in enumerate(tiles_recipe["frames"])}
    lava_frames = [tile_names[f"lava_{i}"] for i in range(4)]
    lava_durs = [int(tiles_recipe["frames"][idx].get("duration", 180)) for idx in lava_frames]
    torch_frames = [tile_names[f"torch_{i}"] for i in range(4)]
    torch_durs = [int(tiles_recipe["frames"][idx].get("duration", 140)) for idx in torch_frames]
    lantern_frames = [tile_names[f"holy_lantern_{i}"] for i in range(4)]
    lantern_durs = [int(tiles_recipe["frames"][idx].get("duration", 140)) for idx in lantern_frames]

    obsidian_mask_to_index = {str(m): tile_names[f"obsidian_auto_{m}"] for m in range(16)}
    earth_mask_to_index = {str(m): tile_names[f"grass_auto_{m}"] for m in range(16)}
    cloud_mask_to_index = {str(m): tile_names[f"cloud_auto_{m}"] for m in range(16)}

    tiles_manifest = {
        "schemaVersion": 1,
        "tileSize": 32,
        "columns": int(tiles_recipe["sheet"]["columns"]),
        "tilesSheet": "realm_tiles_sheet.png",
        "propsSheet": "props_sheet.png",
        "tiles": {
            "bedrock": {"index": tile_names["bedrock"], "collision": "SOLID", "alpha": False},
            "obsidian_top": {"index": tile_names["obsidian_top"], "collision": "SOLID", "alpha": False},
            "obsidian_brick": {"index": tile_names["obsidian_brick"], "collision": "SOLID", "alpha": False},
            "dirt": {"index": tile_names["dirt"], "collision": "SOLID", "alpha": False},
            "grass_top": {"index": tile_names["grass_auto_14"], "collision": "SOLID", "alpha": False},
            "cloud_top": {"index": tile_names["cloud_auto_14"], "collision": "SOLID", "alpha": True},
            "marble_brick": {"index": tile_names["marble_brick"], "collision": "SOLID", "alpha": False},
            "world_lock": {"index": tile_names["world_lock"], "collision": "SOLID", "alpha": True},
            "lava": {
                "frames": lava_frames,
                "durationsMs": lava_durs,
                "loop": True,
                "collision": "DECOR_OR_HAZARD",
                "alpha": True,
            },
            "lava_deep": {"index": tile_names["lava_deep"], "collision": "DECOR_OR_HAZARD", "alpha": False},
            "platform_oneway": {
                "index": tile_names["platform_oneway"],
                "collision": "ONE_WAY",
                "alpha": True,
                "topSurfaceY": 0,
            },
            "oneway_hell": {
                "index": tile_names["oneway_hell"],
                "collision": "ONE_WAY",
                "alpha": True,
                "topSurfaceY": 0,
            },
            "oneway_cloud": {
                "index": tile_names["oneway_cloud"],
                "collision": "ONE_WAY",
                "alpha": True,
                "topSurfaceY": 0,
            },
            "bg_wall": {"index": tile_names["bg_wall"], "collision": "NONE", "alpha": False},
            "sign": {"index": tile_names["sign"], "collision": "NONE", "alpha": True},
            "sign_heaven": {"index": tile_names["sign_heaven"], "collision": "NONE", "alpha": True},
            "booth_trim": {"index": tile_names["booth_trim"], "collision": "NONE", "alpha": True},
            "booth_trim_heaven": {"index": tile_names["booth_trim_heaven"], "collision": "NONE", "alpha": True},
            "earth_bush": {"index": tile_names["earth_bush"], "collision": "NONE", "alpha": True},
            "earth_flower": {"index": tile_names["earth_flower"], "collision": "NONE", "alpha": True},
            "torch": {
                "frames": torch_frames,
                "durationsMs": torch_durs,
                "loop": True,
                "collision": "NONE",
                "alpha": True,
            },
            "holy_lantern": {
                "frames": lantern_frames,
                "durationsMs": lantern_durs,
                "loop": True,
                "collision": "NONE",
                "alpha": True,
            },
        },
        "autotile": {
            "obsidian": {
                "mode": "cardinal_4bit",
                "bitWeights": {"N": 1, "E": 2, "S": 4, "W": 8},
                "maskToIndex": obsidian_mask_to_index,
            },
            "earth": {
                "mode": "cardinal_4bit",
                "bitWeights": {"N": 1, "E": 2, "S": 4, "W": 8},
                "maskToIndex": earth_mask_to_index,
            },
            "cloud": {
                "mode": "cardinal_4bit",
                "bitWeights": {"N": 1, "E": 2, "S": 4, "W": 8},
                "maskToIndex": cloud_mask_to_index,
            },
        },
        "props": {
            "door": {
                "frames": [0, 1],
                "durationsMs": [200, 200],
                "w": 32,
                "h": 48,
                "anchor": {"x": 16, "y": 48},
                "interactive": True,
            },
            "world_lock": {
                "frames": [2],
                "durationsMs": [200],
                "w": 32,
                "h": 48,
                "anchor": {"x": 16, "y": 48},
                "interactive": False,
                "light": False,
            },
            "white_door": {
                "frames": [3],
                "durationsMs": [200],
                "w": 32,
                "h": 48,
                "anchor": {"x": 16, "y": 48},
                "interactive": True,
            },
            "pearly_door": {
                "frames": [4, 5],
                "durationsMs": [200, 200],
                "w": 32,
                "h": 48,
                "anchor": {"x": 16, "y": 48},
                "interactive": True,
            },
        },
    }
    (out_tiles_dir / "tiles.json").write_text(
        json.dumps(tiles_manifest, indent=2) + "\n", encoding="utf-8"
    )


def export_backgrounds() -> None:
    bg_script = REPO_ROOT / "scripts" / "art" / "build_backgrounds.py"
    proc = subprocess.run(
        [sys.executable, str(bg_script)],
        cwd=str(REPO_ROOT),
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError(
            f"build_backgrounds.py failed ({proc.returncode}):\nSTDOUT:\n{proc.stdout}\nSTDERR:\n{proc.stderr}"
        )


def export_ui() -> None:
    out_ui_dir = ASSETS_DIR / "ui"
    out_ui_dir.mkdir(parents=True, exist_ok=True)

    ui_recipe_path = RECIPES_DIR / "ui.json"
    ui_recipe = json.loads(ui_recipe_path.read_text(encoding="utf-8"))
    ui_render_dir = TMP_DIR / "ui"
    run_pixelbolt_render(ui_recipe_path, ui_render_dir)
    sheet_dest = out_ui_dir / "ui_sheet.png"
    shutil.copy2(ui_render_dir / "ui.png", sheet_dest)

    cols = int(ui_recipe["sheet"]["columns"])
    cw = int(ui_recipe["width"])
    ch = int(ui_recipe["height"])
    frame_idx = {f["name"]: i for i, f in enumerate(ui_recipe["frames"])}

    def cell_origin(name: str) -> tuple[int, int]:
        idx = frame_idx[name]
        return (idx % cols) * cw, (idx // cols) * ch

    hud_x, hud_y = cell_origin("hud_bar")
    pnl_x, pnl_y = cell_origin("hud_panel")
    sp_x, sp_y = cell_origin("speech_bubble")
    dlg_x, dlg_y = cell_origin("dialog_panel")
    dl_n_x, dl_n_y = cell_origin("dpad_left_normal")
    dl_p_x, dl_p_y = cell_origin("dpad_left_pressed")
    dr_n_x, dr_n_y = cell_origin("dpad_right_normal")
    dr_p_x, dr_p_y = cell_origin("dpad_right_pressed")
    bj_n_x, bj_n_y = cell_origin("btn_jump_normal")
    bj_p_x, bj_p_y = cell_origin("btn_jump_pressed")
    ba_n_x, ba_n_y = cell_origin("btn_act_normal")
    ba_p_x, ba_p_y = cell_origin("btn_act_pressed")

    ui_manifest = {
        "schemaVersion": 1,
        "image": "ui_sheet.png",
        "nineSlices": {
            "hud_bar": {
                "frame": {"x": hud_x, "y": hud_y, "w": 40, "h": 24},
                "margins": {"left": 4, "top": 4, "right": 4, "bottom": 4},
            },
            "hud_panel": {
                "frame": {"x": pnl_x, "y": pnl_y, "w": 40, "h": 24},
                "margins": {"left": 4, "top": 4, "right": 4, "bottom": 4},
            },
            "speech_bubble": {
                "frame": {"x": sp_x, "y": sp_y, "w": 40, "h": 18},
                "margins": {"left": 6, "top": 6, "right": 6, "bottom": 6},
                "tail": {"x": sp_x + 16, "y": sp_y + 20, "w": 8, "h": 6},
            },
            "dialog_panel": {
                "frame": {"x": dlg_x, "y": dlg_y, "w": 44, "h": 28},
                "margins": {"left": 5, "top": 5, "right": 5, "bottom": 5},
            },
        },
        "buttons": {
            "dpad_left": {
                "normal": {"x": dl_n_x, "y": dl_n_y, "w": 28, "h": 28},
                "pressed": {"x": dl_p_x, "y": dl_p_y, "w": 28, "h": 28},
            },
            "dpad_right": {
                "normal": {"x": dr_n_x, "y": dr_n_y, "w": 28, "h": 28},
                "pressed": {"x": dr_p_x, "y": dr_p_y, "w": 28, "h": 28},
            },
            "btn_jump": {
                "normal": {"x": bj_n_x, "y": bj_n_y, "w": 36, "h": 30},
                "pressed": {"x": bj_p_x, "y": bj_p_y, "w": 36, "h": 30},
            },
            "btn_act": {
                "normal": {"x": ba_n_x, "y": ba_n_y, "w": 36, "h": 30},
                "pressed": {"x": ba_p_x, "y": ba_p_y, "w": 36, "h": 30},
            },
        },
    }
    (out_ui_dir / "ui.json").write_text(json.dumps(ui_manifest, indent=2) + "\n", encoding="utf-8")


def export_fx() -> None:
    out_fx_dir = ASSETS_DIR / "fx"
    out_fx_dir.mkdir(parents=True, exist_ok=True)

    fx_recipe_path = RECIPES_DIR / "fx.json"
    fx_recipe = json.loads(fx_recipe_path.read_text(encoding="utf-8"))
    fx_render_dir = TMP_DIR / "fx"
    run_pixelbolt_render(fx_recipe_path, fx_render_dir)
    shutil.copy2(fx_render_dir / "fx.png", out_fx_dir / "fx_sheet.png")

    cols = int(fx_recipe["sheet"]["columns"])
    fw = int(fx_recipe["width"])
    fh = int(fx_recipe["height"])
    frames_rect = {}
    for i, f in enumerate(fx_recipe["frames"]):
        frames_rect[f["name"]] = {
            "x": (i % cols) * fw,
            "y": (i // cols) * fh,
            "w": fw,
            "h": fh,
        }

    fx_manifest = {
        "schemaVersion": 1,
        "image": "fx_sheet.png",
        "frameWidth": fw,
        "frameHeight": fh,
        "columns": cols,
        "animations": build_animations_manifest(fx_recipe),
        "frames": frames_rect,
    }
    (out_fx_dir / "fx.json").write_text(json.dumps(fx_manifest, indent=2) + "\n", encoding="utf-8")


def clean_obsolete_assets() -> None:
    for char_id in ["devil", "sloth_bot", "greed_bot", "commander_bot"]:
        cdir = ASSETS_DIR / "characters" / char_id
        for rel in ["layers_1x", "layers_4x", "manifest.json", "portrait.png"]:
            target = cdir / rel
            if target.is_dir():
                shutil.rmtree(target)
            elif target.is_file():
                target.unlink()


def main() -> int:
    if TMP_DIR.exists():
        shutil.rmtree(TMP_DIR)
    TMP_DIR.mkdir(parents=True, exist_ok=True)

    clean_obsolete_assets()
    export_tiles_and_props()
    export_backgrounds()
    export_ui()
    export_fx()
    export_devil()
    for bot_id in ["sloth_bot", "greed_bot", "commander_bot"]:
        export_bot(bot_id)

    print("Export complete! Shipped assets under", ASSETS_DIR)
    return 0


if __name__ == "__main__":
    sys.exit(main())
