#!/usr/bin/env python3
"""Deterministic 96x96 pixel-art rig compiler and QA suite for Devil player sprite.

Reads ASCII-indexed pixel parts from art/rig/devil96/parts/*.txt, compiles them to
art/rig/devil96/parts/*.png, composites frames defined in art/rig/devil96/rig.json,
validates palette & binary alpha constraints, generates review boards & onion-skin
strips, and exports production sheets + devil.json into app/src/main/assets/.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import pathlib
import shutil
import subprocess
import sys
from typing import Any

from PIL import Image, ImageDraw

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parents[1]
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from devil96_palette import ALLOWED_RGBA, PALETTE_RGBA  # noqa: E402

RIG_DIR = REPO_ROOT / "art" / "rig" / "devil96"
PARTS_DIR = RIG_DIR / "parts"
RIG_JSON = RIG_DIR / "rig.json"
REVIEW_DIR = REPO_ROOT / "art" / "out" / "devil96_review"
PROD_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "characters" / "devil"
WORLD_ASSETS_DIR = REPO_ROOT / "app" / "src" / "main" / "assets"
PREVIEW_SCRIPT = REPO_ROOT / ".agents" / "skills" / "create-game-assets" / "scripts" / "build_preview_sheet.py"


def parse_part_grid(txt_path: pathlib.Path) -> Image.Image:
    """Parse an ASCII pixel grid file into an exact RGBA Pillow image."""
    raw_lines = txt_path.read_text(encoding="utf-8").splitlines()
    rows = [line for line in raw_lines if line and not line.lstrip().startswith("#")]
    if not rows:
        raise ValueError(f"Empty pixel grid in {txt_path}")
    width = len(rows[0])
    height = len(rows)
    for row_idx, row in enumerate(rows):
        if len(row) != width:
            raise ValueError(
                f"Inconsistent row width in {txt_path.name} line {row_idx + 1}: "
                f"got {len(row)}, expected {width}"
            )
    img = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    px = img.load()
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch not in PALETTE_RGBA:
                raise ValueError(
                    f"Unknown palette symbol {ch!r} in {txt_path.name} at ({x}, {y})"
                )
            px[x, y] = PALETTE_RGBA[ch]
    return img


def compile_all_parts() -> dict[str, Image.Image]:
    """Compile all *.txt grids in parts/ into *.png and return an in-memory map."""
    PARTS_DIR.mkdir(parents=True, exist_ok=True)
    parts: dict[str, Image.Image] = {}
    for txt_path in sorted(PARTS_DIR.glob("*.txt")):
        name = txt_path.stem
        img = parse_part_grid(txt_path)
        png_path = PARTS_DIR / f"{name}.png"
        img.save(png_path, format="PNG")
        parts[name] = img
    return parts


def validate_frame(img: Image.Image, name: str) -> dict[str, Any]:
    """Verify binary alpha, palette membership, and bounding box for a frame."""
    if img.mode != "RGBA":
        raise AssertionError(f"{name}: expected RGBA, got {img.mode}")
    w, h = img.size
    px = img.load()
    colors_used: set[tuple[int, int, int, int]] = set()
    xs: list[int] = []
    ys: list[int] = []
    for y in range(h):
        for x in range(w):
            rgba = px[x, y]
            a = rgba[3]
            if a not in (0, 255):
                raise AssertionError(f"{name}: non-binary alpha {a} at ({x},{y})")
            if rgba not in ALLOWED_RGBA:
                raise AssertionError(f"{name}: color {rgba} outside palette at ({x},{y})")
            if a == 255:
                colors_used.add(rgba)
                xs.append(x)
                ys.append(y)
    bbox = (min(xs), min(ys), max(xs), max(ys)) if xs else None
    return {
        "name": name,
        "opaque_colors": len(colors_used),
        "bbox": bbox,
    }


def compose_frame(
    frame_spec: dict[str, Any],
    parts: dict[str, Image.Image],
    width: int,
    height: int,
) -> Image.Image:
    """Composite ordered part layers onto a clean width x height transparent frame."""
    canvas = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    layers = sorted(frame_spec["layers"], key=lambda item: (item.get("z", 0), item["part"]))
    for layer in layers:
        part_name = layer["part"]
        if part_name not in parts:
            raise KeyError(f"Frame {frame_spec['name']}: missing part {part_name!r}")
        part_img = parts[part_name]
        if layer.get("flipX"):
            part_img = part_img.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
        if layer.get("flipY"):
            part_img = part_img.transpose(Image.Transpose.FLIP_TOP_BOTTOM)
        ox = int(layer.get("x", 0))
        oy = int(layer.get("y", 0))
        temp = Image.new("RGBA", (width, height), (0, 0, 0, 0))
        temp.paste(part_img, (ox, oy))
        canvas = Image.alpha_composite(canvas, temp)
    return canvas


def to_silhouette(img: Image.Image, fg=(247, 248, 252, 255)) -> Image.Image:
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    src = img.load()
    dst = out.load()
    for y in range(img.height):
        for x in range(img.width):
            if src[x, y][3] > 0:
                dst[x, y] = fg
    return out


def to_grayscale(img: Image.Image) -> Image.Image:
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    src = img.load()
    dst = out.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = src[x, y]
            if a > 0:
                lum = int(round(0.299 * r + 0.587 * g + 0.114 * b))
                dst[x, y] = (lum, lum, lum, a)
    return out


def make_checker_bg(size: tuple[int, int], tile: int = 8) -> Image.Image:
    w, h = size
    bg = Image.new("RGBA", (w, h), (42, 36, 56, 255))
    px = bg.load()
    for y in range(h):
        for x in range(w):
            if ((x // tile) + (y // tile)) % 2 == 0:
                px[x, y] = (56, 48, 74, 255)
    return bg


def composite_on_bg(fg: Image.Image, bg_color: tuple[int, int, int, int] | None = None) -> Image.Image:
    if bg_color is None:
        bg = make_checker_bg(fg.size)
    else:
        bg = Image.new("RGBA", fg.size, bg_color)
    return Image.alpha_composite(bg, fg)


def build_world_mockup(
    hero_frame: Image.Image,
    scale: int = 1,
    anchor: tuple[int, int] = (64, 118),
) -> Image.Image:
    """Place the Devil hero inside a real 640x360 Hell Kingdom patch using shipped assets."""
    tiles_meta = json.loads((WORLD_ASSETS_DIR / "tiles" / "tiles.json").read_text(encoding="utf-8"))
    tiles_sheet = Image.open(WORLD_ASSETS_DIR / "tiles" / tiles_meta["tilesSheet"]).convert("RGBA")
    props_sheet = Image.open(WORLD_ASSETS_DIR / "tiles" / tiles_meta["propsSheet"]).convert("RGBA")
    sloth_sheet = Image.open(WORLD_ASSETS_DIR / "characters" / "sloth_bot" / "sheet.png").convert("RGBA")
    greed_sheet = Image.open(WORLD_ASSETS_DIR / "characters" / "greed_bot" / "sheet.png").convert("RGBA")

    cols = tiles_meta.get("columns", 8)
    tw, th = tiles_meta.get("tileWidth", 32), tiles_meta.get("tileHeight", 32)

    def tile_by_idx(idx: int) -> Image.Image:
        c = idx % cols
        r = idx // cols
        return tiles_sheet.crop((c * tw, r * th, (c + 1) * tw, (r + 1) * th))

    tiles_dict = tiles_meta["tiles"]
    bg_wall = tile_by_idx(int(tiles_dict["bg_wall"]["index"]))
    floor_idx = int(tiles_meta["autotile"]["obsidian"]["maskToIndex"]["14"])
    floor_tile = tile_by_idx(floor_idx)
    bedrock = tile_by_idx(int(tiles_dict["bedrock"]["index"]))
    platform = tile_by_idx(int(tiles_dict["platform_oneway"]["index"]))
    sign_tile = tile_by_idx(int(tiles_dict["sign"]["index"]))
    lava_tile = tile_by_idx(int(tiles_dict["lava"]["frames"][0]))
    torch_tile = tile_by_idx(int(tiles_dict["torch"]["frames"][0]))

    door = props_sheet.crop((0, 0, 32, 48))
    sloth = sloth_sheet.crop((0, 0, 48, 48))
    greed = greed_sheet.crop((0, 0, 48, 48))

    w, h = 640, 360
    scene = Image.new("RGBA", (w, h), (18, 13, 24, 255))
    for row in range(12):
        for col in range(20):
            scene.alpha_composite(bg_wall, (col * 32, row * 32))

    ground_y = 288
    for col in range(20):
        if col in (9, 10):
            scene.alpha_composite(lava_tile, (col * 32, ground_y))
        else:
            scene.alpha_composite(floor_tile, (col * 32, ground_y))
        scene.alpha_composite(bedrock, (col * 32, ground_y + 32))
        scene.alpha_composite(bedrock, (col * 32, ground_y + 64))

    for col in range(1, 8):
        scene.alpha_composite(platform, (col * 32, 224))
    scene.alpha_composite(door, (2 * 32, 224 - 48))
    scene.alpha_composite(sign_tile, (3 * 32, 224 - 32))
    scene.alpha_composite(sloth, (5 * 32 - 8, 224 - 46))
    scene.alpha_composite(torch_tile, (6 * 32 + 8, 224 - 56))

    for col in range(13, 19):
        scene.alpha_composite(platform, (col * 32, 192))
    scene.alpha_composite(door, (14 * 32, 192 - 48))
    scene.alpha_composite(greed, (16 * 32 - 8, 192 - 46))

    scene.alpha_composite(door, (1 * 32, ground_y - 48))
    scene.alpha_composite(sign_tile, (2 * 32 + 12, ground_y - 32))
    scene.alpha_composite(torch_tile, (7 * 32, ground_y - 60))

    scene.alpha_composite(hero_frame, (160 - anchor[0], ground_y - anchor[1]))

    if scale > 1:
        scene = scene.resize((w * scale, h * scale), Image.Resampling.NEAREST)
    return scene


def build_anim_strip(
    frames: list[Image.Image],
    labels: list[str],
    scale: int = 2,
    anchor_y: int = 118,
) -> Image.Image:
    """Build a strip with onion-skin overlay at the end to verify baseline & motion."""
    fw, fh = frames[0].size
    n = len(frames)
    cell_w = fw * scale + 8
    cell_h = fh * scale + 28
    # Extra slot at end for onion-skin composite
    total_w = cell_w * (n + 1) + 16
    board = Image.new("RGBA", (total_w, cell_h + 16), (24, 19, 34, 255))
    draw = ImageDraw.Draw(board)

    onion = Image.new("RGBA", (fw, fh), (33, 26, 46, 255))
    for i, (im, label) in enumerate(zip(frames, labels)):
        x = 8 + i * cell_w
        bg = composite_on_bg(im, (33, 26, 46, 255)).resize((fw * scale, fh * scale), Image.Resampling.NEAREST)
        board.alpha_composite(bg, (x, 24))
        # Draw baseline guide line at foot anchor y
        gy = 24 + anchor_y * scale
        draw.line([(x, gy), (x + fw * scale - 1, gy)], fill=(255, 200, 46, 128), width=1)
        draw.text((x + 2, 6), label, fill=(247, 248, 252, 255))

        # Accumulate faint trail into onion frame
        ghost = im.copy()
        alpha = ghost.getchannel("A")
        factor = 0.25 if i < n - 1 else 0.9
        ghost.putalpha(alpha.point(lambda a: int(a * factor)))
        onion = Image.alpha_composite(onion, ghost)

    ox = 8 + n * cell_w
    board.alpha_composite(onion.resize((fw * scale, fh * scale), Image.Resampling.NEAREST), (ox, 24))
    draw.text((ox + 2, 6), "ONION", fill=(123, 240, 140, 255))
    return board


def build_spritesheet(
    ordered_frames: list[Image.Image],
    columns: int,
    frame_w: int,
    frame_h: int,
) -> Image.Image:
    rows = (len(ordered_frames) + columns - 1) // columns
    sheet = Image.new("RGBA", (columns * frame_w, rows * frame_h), (0, 0, 0, 0))
    for idx, frame in enumerate(ordered_frames):
        col = idx % columns
        row = idx // columns
        sheet.paste(frame, (col * frame_w, row * frame_h))
    return sheet


def build_runtime_manifest(rig: dict[str, Any]) -> dict[str, Any]:
    frames_list = rig["frames"]
    name_to_idx = {f["name"]: i for i, f in enumerate(frames_list)}
    name_to_dur = {f["name"]: int(f.get("duration", 100)) for f in frames_list}
    anims: dict[str, Any] = {}
    for anim_name, anim_spec in rig["animations"].items():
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
    return {
        "schemaVersion": 1,
        "id": "devil",
        "image": "body_sheet.png",
        "compositeImage": "composite_sheet.png",
        "frameWidth": int(rig["width"]),
        "frameHeight": int(rig["height"]),
        "columns": int(rig["columns"]),
        "anchor": {"x": int(rig["anchor"][0]), "y": int(rig["anchor"][1])},
        "animations": anims,
        "wearables": [],
    }


def build_clean_checkpoint2_board(
    frames: dict[str, Image.Image],
    stats: dict[str, Any],
    anchor: tuple[int, int] = (64, 118),
) -> Image.Image:
    hero = frames["idle-0"]
    fw, fh = hero.size
    board_w, board_h = 1280, 780
    board = Image.new("RGBA", (board_w, board_h), (20, 15, 30, 255))
    draw = ImageDraw.Draw(board)

    jump_frame = frames.get("jump_up-1") or frames.get("jump_draft", hero)
    act_frame = frames.get("action-3") or frames.get("action_draft", hero)

    panel_size = 256
    panels = [
        ("HERO IDLE-0 (2x)", composite_on_bg(hero, (33, 26, 46, 255)).resize((panel_size, panel_size), Image.Resampling.NEAREST)),
        ("JUMP SPREAD (2x)", composite_on_bg(jump_frame, (33, 26, 46, 255)).resize((panel_size, panel_size), Image.Resampling.NEAREST)),
        ("CROSS SLASH PEAK (2x)", composite_on_bg(act_frame, (33, 26, 46, 255)).resize((panel_size, panel_size), Image.Resampling.NEAREST)),
    ]
    for idx, (label, im) in enumerate(panels):
        px = 20 + idx * 276
        draw.text((px, 16), label, fill=(247, 248, 252, 255))
        draw.rectangle([px - 1, 35, px + panel_size, 36 + panel_size], outline=(88, 78, 110, 255))
        board.alpha_composite(im, (px, 36))

    rx = 868
    draw.text((rx, 16), "1x NATIVE / SILHOUETTE / VALUE", fill=(255, 200, 46, 255))
    board.alpha_composite(composite_on_bg(hero, (33, 26, 46, 255)), (rx, 38))
    board.alpha_composite(composite_on_bg(jump_frame, (33, 26, 46, 255)), (rx + fw + 12, 38))
    sil2 = composite_on_bg(to_silhouette(hero), (18, 13, 24, 255))
    gray2 = composite_on_bg(to_grayscale(hero), (33, 26, 46, 255))
    board.alpha_composite(sil2, (rx, 174))
    board.alpha_composite(gray2, (rx + fw + 12, 174))
    draw.text((rx, 310), f"Colors used: {stats['idle-0']['opaque_colors']} / 64", fill=(123, 240, 140, 255))
    draw.text((rx, 326), f"Frame: {fw}x{fh} | Anchor: {anchor}", fill=(170, 182, 200, 255))

    mockup_1x = build_world_mockup(hero, scale=1, anchor=anchor)
    draw.text((20, 354), f"IN-WORLD NATIVE 1x MOCKUP (640x360: Devil {fw}x{fh} vs Bots 48x48 vs Door 32x48)", fill=(247, 248, 252, 255))
    draw.rectangle([19, 373, 660, 734], outline=(88, 78, 110, 255))
    board.alpha_composite(mockup_1x, (20, 374))

    dx = anchor[0] - 48
    dy = anchor[1] - 88
    draw.text((684, 354), "DETAIL ZOOM 4x: HEAD / FISTS OVER SWORD HILTS", fill=(255, 200, 46, 255))
    head_crop = composite_on_bg(hero, (33, 26, 46, 255)).crop((26 + dx, 11 + dy, 72 + dx, 57 + dy)).resize((230, 230), Image.Resampling.NEAREST)
    sword_l_crop = composite_on_bg(hero, (33, 26, 46, 255)).crop((8, 82, 68, 124)).resize((240, 168), Image.Resampling.NEAREST)
    sword_r_crop = composite_on_bg(hero, (33, 26, 46, 255)).crop((60, 82, 120, 124)).resize((240, 168), Image.Resampling.NEAREST)
    board.alpha_composite(head_crop, (684, 374))
    board.alpha_composite(sword_l_crop, (930, 374))
    board.alpha_composite(sword_r_crop, (930, 554))
    return board


def build_modular_parts_sheet(parts: dict[str, Image.Image]) -> Image.Image:
    """Render a 4x nearest-neighbor showcase of every standalone rebuilt body/limb/weapon item."""
    rows_spec = [
        [
            ("TORSO", "torso_idle0"),
            ("LEG_BACK", "leg_back_idle0"),
            ("LEG_FRONT", "leg_front_idle0"),
            ("ARM_BACK", "arm_back_idle0"),
            ("ARM_FRONT", "arm_front_idle0"),
            ("SWORD_DEMON", "sword_demon_idle0"),
            ("SWORD_EXCAL", "sword_excalibur_idle0"),
        ],
        [
            ("LEG_B_WALK2", "leg_back_walk_2"),
            ("LEG_F_WALK0", "leg_front_walk_0"),
            ("LEG_SLASH_F", "leg_front_slash"),
            ("ARM_B_SLASH", "arm_back_slash_high"),
            ("ARM_F_WINDUP", "arm_front_windup"),
            ("DEMON_SLASH", "sword_demon_slash_high"),
            ("EXCAL_WINDUP", "sword_excalibur_windup"),
        ],
    ]
    scale = 4
    cell_w = 204
    cell_h = 204
    pad = 12
    cols = len(rows_spec[0])
    board_w = pad + cols * (cell_w + pad)
    board_h = pad + len(rows_spec) * (cell_h + 24 + pad)
    board = Image.new("RGBA", (board_w, board_h), (20, 15, 30, 255))
    draw = ImageDraw.Draw(board)
    for r_idx, row_items in enumerate(rows_spec):
        y0 = pad + r_idx * (cell_h + 24 + pad)
        for c_idx, (label, part_name) in enumerate(row_items):
            x0 = pad + c_idx * (cell_w + pad)
            draw.text((x0 + 2, y0 + 2), label, fill=(255, 200, 46, 255))
            box_y = y0 + 20
            checker = make_checker_bg((cell_w, cell_h), tile=8)
            board.alpha_composite(checker, (x0, box_y))
            draw.rectangle([x0, box_y, x0 + cell_w - 1, box_y + cell_h - 1], outline=(88, 78, 110, 255))
            if part_name in parts:
                im = parts[part_name]
                eff_scale = scale if (im.width * scale <= cell_w and im.height * scale <= cell_h) else 3
                up = im.resize((im.width * eff_scale, im.height * eff_scale), Image.Resampling.NEAREST)
                ox = x0 + max(0, (cell_w - up.width) // 2)
                oy = box_y + max(0, (cell_h - up.height) // 2)
                board.alpha_composite(up, (ox, oy))
    return board


def build_all(checkpoint2: bool = False, prod: bool = False, check_determinism: bool = False) -> dict[str, Any]:
    parts = compile_all_parts()
    rig = json.loads(RIG_JSON.read_text(encoding="utf-8"))
    width = int(rig["width"])
    height = int(rig["height"])
    columns = int(rig["columns"])
    anchor = (int(rig["anchor"][0]), int(rig["anchor"][1]))

    REVIEW_DIR.mkdir(parents=True, exist_ok=True)
    frames_out_dir = REVIEW_DIR / "frames"
    if frames_out_dir.exists():
        shutil.rmtree(frames_out_dir)
    frames_out_dir.mkdir(parents=True, exist_ok=True)

    rendered_list: list[Image.Image] = []
    rendered_frames: dict[str, Image.Image] = {}
    stats: dict[str, Any] = {}
    all_palette_colors: set[tuple[int, int, int, int]] = set()
    indexed_paths: list[str] = []

    for idx, frame_spec in enumerate(rig["frames"]):
        fname = frame_spec["name"]
        frame_img = compose_frame(frame_spec, parts, width, height)
        fstats = validate_frame(frame_img, fname)
        out_file = frames_out_dir / f"{idx:02d}_{fname}.png"
        frame_img.save(out_file, format="PNG")
        indexed_paths.append(str(out_file))
        rendered_list.append(frame_img)
        rendered_frames[fname] = frame_img
        stats[fname] = fstats
        for rgba in frame_img.getdata():
            if rgba[3] == 255:
                all_palette_colors.add(rgba)

    if checkpoint2 or prod:
        build_modular_parts_sheet(parts).save(REVIEW_DIR / "modular_parts_sheet.png", format="PNG")

    if checkpoint2:
        board = build_clean_checkpoint2_board(rendered_frames, stats, anchor=anchor)
        board.save(REVIEW_DIR / "hero_checkpoint2.png", format="PNG")
        build_world_mockup(rendered_frames["idle-0"], scale=1, anchor=anchor).save(
            REVIEW_DIR / "world_mockup_1x.png", format="PNG"
        )
        build_world_mockup(rendered_frames["idle-0"], scale=2, anchor=anchor).save(
            REVIEW_DIR / "world_mockup_2x.png", format="PNG"
        )

    if prod:
        sheet = build_spritesheet(rendered_list, columns, width, height)
        PROD_DIR.mkdir(parents=True, exist_ok=True)
        body_path = PROD_DIR / "body_sheet.png"
        comp_path = PROD_DIR / "composite_sheet.png"
        icon_path = PROD_DIR / "icon.png"
        manifest_path = PROD_DIR / "devil.json"

        sheet.save(body_path, format="PNG")
        sheet.save(comp_path, format="PNG")
        rendered_frames["idle-0"].save(icon_path, format="PNG")
        manifest = build_runtime_manifest(rig)
        manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")

        # Also copy contact sheet, silhouette sheet, grayscale sheet, and onion-skin strips
        sil_sheet = build_spritesheet([to_silhouette(f) for f in rendered_list], columns, width, height)
        gray_sheet = build_spritesheet([to_grayscale(f) for f in rendered_list], columns, width, height)
        composite_on_bg(sil_sheet, (18, 13, 24, 255)).save(REVIEW_DIR / "silhouette_sheet.png", format="PNG")
        composite_on_bg(gray_sheet, (33, 26, 46, 255)).save(REVIEW_DIR / "grayscale_sheet.png", format="PNG")

        for anim_name in (
            "idle",
            "walk",
            "jump_up",
            "fall",
            "land",
            "action",
            "shocked",
            "angry",
            "grossed",
            "happy",
        ):
            fnames = rig["animations"][anim_name]["frames"]
            strip = build_anim_strip(
                [rendered_frames[n] for n in fnames],
                fnames,
                scale=2,
                anchor_y=anchor[1],
            )
            strip.save(REVIEW_DIR / f"onion_{anim_name}.png", format="PNG")

        # Export crisp 3x animated GIF previews for walk & action timing verification
        name_to_dur = {f["name"]: int(f.get("duration", 100)) for f in rig["frames"]}
        for gif_anim in ("walk", "action"):
            fnames = rig["animations"][gif_anim]["frames"]
            gif_frames = [
                composite_on_bg(rendered_frames[n], (33, 26, 46, 255))
                .resize((width * 3, height * 3), Image.Resampling.NEAREST)
                .convert("P", palette=Image.Palette.ADAPTIVE)
                for n in fnames
            ]
            durs = [name_to_dur[n] for n in fnames]
            gif_frames[0].save(
                REVIEW_DIR / f"preview_{gif_anim}.gif",
                save_all=True,
                append_images=gif_frames[1:],
                duration=durs,
                loop=0,
            )

        # Build dedicated reaction strip preview at 2x for quick visual inspection
        reaction_clips = ("shocked", "angry", "grossed", "happy")
        r_scale = 2
        r_pad = 8
        r_label_h = 18
        r_cell = width * r_scale
        r_w = r_pad + 4 * (r_cell + r_pad)
        r_h = r_pad + len(reaction_clips) * (r_label_h + r_cell + r_pad)
        r_sheet = Image.new("RGBA", (r_w, r_h), (24, 20, 34, 255))
        r_draw = ImageDraw.Draw(r_sheet)
        for ci, clip_name in enumerate(reaction_clips):
            ry = r_pad + ci * (r_label_h + r_cell + r_pad)
            r_draw.text((r_pad, ry + 2), f"DEVIL - {clip_name.upper()}", fill=(240, 214, 136, 255))
            for fi, fname in enumerate(rig["animations"][clip_name]["frames"]):
                rx = r_pad + fi * (r_cell + r_pad)
                r_draw.rectangle(
                    [rx, ry + r_label_h, rx + r_cell - 1, ry + r_label_h + r_cell - 1],
                    fill=(38, 34, 52, 255),
                    outline=(66, 58, 92, 255),
                )
                up = rendered_frames[fname].resize((r_cell, r_cell), Image.Resampling.NEAREST)
                r_sheet.alpha_composite(up, (rx, ry + r_label_h))
                gy = ry + r_label_h + anchor[1] * r_scale
                r_draw.line([(rx + 1, gy), (rx + r_cell - 2, gy)], fill=(74, 118, 86, 140))
        r_sheet.save(REPO_ROOT / "art" / "out" / "devil_reactions_preview.png", format="PNG")

        # Build contact sheet with build_preview_sheet.py
        contact_out = REPO_ROOT / "art" / "out" / "devil_contact_sheet.png"
        subprocess.run(
            [
                sys.executable,
                str(PREVIEW_SCRIPT),
                *indexed_paths,
                "--out",
                str(contact_out),
                "--columns",
                str(columns),
                "--cell-size",
                "192",
            ],
            check=True,
        )

        # Save world mockups too
        build_world_mockup(rendered_frames["idle-0"], scale=1, anchor=anchor).save(
            REVIEW_DIR / "world_mockup_1x.png", format="PNG"
        )
        build_world_mockup(rendered_frames["idle-0"], scale=2, anchor=anchor).save(
            REVIEW_DIR / "world_mockup_2x.png", format="PNG"
        )

    result: dict[str, Any] = {
        "frame_count": len(rendered_frames),
        "total_unique_opaque_colors": len(all_palette_colors),
        "max_frame_bbox_y": max(s["bbox"][3] for s in stats.values() if s["bbox"]),
    }

    if check_determinism:
        hashes_a = {k: hashlib.sha256(v.tobytes()).hexdigest() for k, v in rendered_frames.items()}
        for frame_spec in rig["frames"]:
            re_img = compose_frame(frame_spec, parts, width, height)
            h_b = hashlib.sha256(re_img.tobytes()).hexdigest()
            if h_b != hashes_a[frame_spec["name"]]:
                raise AssertionError(f"Non-deterministic output on {frame_spec['name']}")
        result["determinism"] = "PASS"

    return result


def main() -> int:
    parser = argparse.ArgumentParser(description="Build 96x96 Devil player sprite from rig.")
    parser.add_argument("--checkpoint2", action="store_true", help="Render Checkpoint 2 review sheets.")
    parser.add_argument("--prod", action="store_true", help="Export full 32-frame production sheets & review assets.")
    parser.add_argument("--check", action="store_true", help="Run palette, alpha, and determinism checks.")
    args = parser.parse_args()

    res = build_all(checkpoint2=args.checkpoint2, prod=args.prod, check_determinism=args.check)
    print(json.dumps(res, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
