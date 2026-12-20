#!/usr/bin/env python3
"""Generator sprite Ratatoskr (Royal Squirrel Butler of Yggdrasil, id=butler_npc) 48x48, 24 frame (384x144, 8x3).

Menggunakan palet kanonik art/palette.json dan menghasilkan aset produksi:
- app/src/main/assets/characters/butler_npc/sheet.png (384x144, RGBA, binary alpha, <=32 warna)
- app/src/main/assets/characters/butler_npc/icon.png (48x48)
- app/src/main/assets/characters/butler_npc/butler_npc.json (skema karakter v1, anchor 24,46)
  termasuk klip animasi `walk` (4f) dan `light_torch` (4f) untuk rutinitas menyalakan obor sore
- app/src/main/res/drawable-nodpi/ratatoskr_pet_{calm,working,alert,proud,tired}.png (192x192, 4x nearest)
"""

from __future__ import annotations

import json
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
PALETTE_PATH = ROOT / "art" / "palette.json"
OUT_DIR = ROOT / "app" / "src" / "main" / "assets" / "characters" / "butler_npc"
WIDGET_DRAWABLE_DIR = ROOT / "app" / "src" / "main" / "res" / "drawable-nodpi"
TMP_DIR = ROOT / "art" / "tmp" / "butler"

FRAME_W = 48
FRAME_H = 48
COLS = 8
ROWS = 3
TOTAL_FRAMES = COLS * ROWS
SHEET_W = FRAME_W * COLS
SHEET_H = FRAME_H * ROWS
WIDGET_SCALE = 4


def hex_to_rgba(hex_str: str) -> tuple[int, int, int, int]:
    cleaned = hex_str.lstrip("#")
    return (
        int(cleaned[0:2], 16),
        int(cleaned[2:4], 16),
        int(cleaned[4:6], 16),
        255,
    )


def load_palette() -> dict[str, tuple[int, int, int, int]]:
    raw = json.loads(PALETTE_PATH.read_text(encoding="utf-8"))["palette"]
    return {key: hex_to_rgba(val) for key, val in raw.items()}


def create_canvas(w: int = FRAME_W, h: int = FRAME_H) -> list[list[str | None]]:
    return [[None for _ in range(w)] for _ in range(h)]


def put_grid(
    canvas: list[list[str | None]],
    rows: list[str],
    ox: int,
    oy: int,
) -> None:
    """Blit ASCII pixel grid; '.' dan spasi berarti transparan."""
    for dy, line in enumerate(rows):
        for dx, ch in enumerate(line):
            if ch in (".", " "):
                continue
            x = ox + dx
            y = oy + dy
            if 0 <= x < len(canvas[0]) and 0 <= y < len(canvas):
                canvas[y][x] = ch


def apply_exterior_outline(
    canvas: list[list[str | None]],
    outline_char: str = "k",
    skip_chars: set[str] | None = None,
) -> None:
    """Tambahkan 1px outline gelap mengelilingi siluet utama."""
    h = len(canvas)
    w = len(canvas[0])
    ignored = skip_chars or set()
    to_outline: list[tuple[int, int]] = []
    for y in range(h):
        for x in range(w):
            if canvas[y][x] is not None:
                continue
            has_solid_neighbor = False
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < w and 0 <= ny < h:
                    nb = canvas[ny][nx]
                    if nb is not None and nb not in ignored:
                        has_solid_neighbor = True
                        break
            if has_solid_neighbor:
                to_outline.append((x, y))
    for x, y in to_outline:
        canvas[y][x] = outline_char


# --- Komponen Pixel Art Ratatoskr (Chibi Squirrel Royal Butler) ---

# Ekor tupai lebat melengkung ke atas di sisi kiri/belakang (14w x 19h)
# Menggunakan ramp warna bulu hangat: h -> d -> D -> S -> H + garis krim I/i
TAIL_NORMAL_GRID = [
    "...SSSHHHH....",
    "..SSHHHHHHSS..",
    ".DSHHIIIIIHS..",
    ".DSHIIiiiIHSD.",
    "dDSHIi...DSH..",
    "dDSHI....dSS..",
    "dDSHi.....d...",
    "dDDSH.........",
    "hDDSHS........",
    ".dDDSHS.......",
    ".dDDSSHS......",
    "..dDDSSHS.....",
    "..hDDDSSH.....",
    "...dDDDSHS....",
    "...hDDDDSS....",
    "....hDDDDS....",
    ".....dDDDD....",
    "......dDDD....",
    ".......dDd....",
]

TAIL_PERKED_GRID = [
    "...SSSHHHH....",
    "..SSHHHHHHSS..",
    ".DSHHIIIIIHS..",
    "dDSHIIiiiIHSD.",
    "dDSHIi...DSH..",
    "dDSHI....dS...",
    "dDSHi.........",
    "dDDSH.........",
    "hDDSHS........",
    ".dDDSHS.......",
    ".hDDSSHS......",
    "..dDDSSHS.....",
    "..hDDDSSH.....",
    "...dDDDSHS....",
    "...hDDDDSS....",
    "....hDDDD.....",
    ".....dDDD.....",
    "......dDd.....",
]

TAIL_DROOP_GRID = [
    "..............",
    "..............",
    "..............",
    "...dSSHHd.....",
    "..dDSHHHHd....",
    ".dDSHIIIiHd...",
    "hDDSHi..DSd...",
    "hDDSH...dD....",
    "hDDDS.........",
    "hDDDDS........",
    ".hDDDDS.......",
    ".hDDDDSS......",
    "..hDDDDSS.....",
    "..hDDDDDD.....",
    "...hDDDDDd....",
    "....hDDDDd....",
    ".....dDDDd....",
    "......dDDd....",
    ".......ddd....",
]

# Kepala Ratatoskr: telinga tupai berumbai, tunas daun Yggdrasil & pin emas,
# pipi tembam hangat, moncong krim, mata bulat berbinar & monokel emas (20w x 16h)
HEAD_CALM_GRID = [
    "...h...........h....",
    "..hd.....jjj...dh...",
    "..dS....jFFf...Sd...",
    ".dDS.....hYy..SDd...",
    ".dDIS.DDDDDD.SIDd...",
    ".dDISDDDDDDDDISDd...",
    ".dDDSSSSSSSSSSDDd...",
    "..dSSSSSSSSSSSSSd...",
    "..SSSHHHHHHyyHSSd...",
    "..SSwkkSHHywkHySd...",
    "..SSkkkSHHSkkHySd...",
    "..SSSHIIIIIISyHSd...",
    "..SSSHIIkIIIySHS....",
    "...SSSHIIwIySHS.....",
    "....SSiiiiiiSS......",
    ".....ddSSSSdd.......",
]

HEAD_LOOK_LEFT_GRID = [
    "...h...........h....",
    "..hd.....jjj...dh...",
    "..dS....jFFf...Sd...",
    ".dDS.....hYy..SDd...",
    ".dDIS.DDDDDD.SIDd...",
    ".dDISDDDDDDDDISDd...",
    ".dDDSSSSSSSSSSDDd...",
    "..dSSSSSSSSSSSSSd...",
    "..SSSHHHHHHyyHSSd...",
    "..SkwSSHHHykwHySd...",
    "..SkkSSHHHSkyHySd...",
    "..SSSHIIIIIISyHSd...",
    "..SSSHIIkIIIySHS....",
    "...SSSHIIwIySHS.....",
    "....SSiiiiiiSS......",
    ".....ddSSSSdd.......",
]

HEAD_ALERT_GRID = [
    "..h.............h...",
    ".hd......jjj....dh..",
    ".dS.....jFFf....Sd..",
    ".dDS.....hYy...SDd..",
    ".dDIS.DDDDDD..SIDd..",
    ".dDISDDDDDDDD.ISDd..",
    ".dDDSSSSSSSSSSDDd...",
    "..dSSSSSSSSSSSSSd...",
    "..SSSHHHHHHYYHSSd...",
    "..SSwkkSHHYwkYYSd...",
    "..SSkkkSHHSkkYYSd...",
    "..SSSHIIIIIISyHSd...",
    "..SSSHIIkIIIySHS....",
    "...SSSHIIwIySHS.....",
    "....SSiiiiiiSS......",
    ".....ddSSSSdd.......",
]

HEAD_PROUD_GRID = [
    "...h...........h....",
    "..hd.....jjj...dh...",
    "..dS....jFFf...Sd...",
    ".dDS.....hYy..SDd...",
    ".dDIS.DDDDDD.SIDd...",
    ".dDISDDDDDDDDISDd...",
    ".dDDSSSSSSSSSSDDd...",
    "..dSSSSSSSSSSSSSd...",
    "..SSSHHHHHHYYHSSd...",
    "..SSSHkSHHYkHYSSd...",
    "..SSHkHkSHSkHkYSd...",
    "..SSSHIIIIIISyHSd...",
    "..SSSHIIkIIIySHS....",
    "...SSSHIIwIySHS.....",
    "....SSiiiiiiSS......",
    ".....ddSSSSdd.......",
]

HEAD_TIRED_GRID = [
    "....................",
    ".........jjj........",
    ".h......jFFf.....h..",
    "hdD......hYy....Ddh.",
    "dDIS..DDDDDD...SIDd.",
    ".dDISDDDDDDDD.ISDd..",
    ".dDDSSSSSSSSSSDDd...",
    "..dSSSSSSSSSSSSSd...",
    "..SSShhHHHHyySSSd...",
    "..SSSHHHSHHyHHSSd...",
    "..SSSkkkSHHSkkySd...",
    "..SSSHIIIIIISyHSd...",
    "..SSSHIIkIIIySHS....",
    "...SSSHiiiiySHS.....",
    "....SSiiiiiiSS......",
    ".....ddSSSSdd.......",
]

# Tuxedo obsidian bangsawan, kerah putih, dasi kupu-kupu merah, kancing emas (14w x 12h)
TORSO_GRID = [
    "....wweReww...",
    "...uwweRewwu..",
    "..uuukwwwkuuu.",
    ".uunueRwuknuu.",
    ".uunnukwkunnu.",
    ".uunnkuykunnu.",
    "..unnknuknnu..",
    "..unnkuyknnu..",
    "..unnnknknnu..",
    "..unnkkkkknu..",
    "..unnnnynnnu..",
    "..nnnnnnnnnn..",
]

# Kaki celana bahan rapi + cakar/sepatu hitam mengilap (12w x 8h)
LEGS_STAND_GRID = [
    "..unununun..",
    "..unu..unu..",
    "..nnn..nnn..",
    "..nnn..nnn..",
    "..nkn..nkn..",
    "..nkn..nkn..",
    ".lkkk..kkkl.",
    ".knnn..nnnk.",
]

LEGS_STEP_GRID = [
    "..unununun..",
    "..unu..unu..",
    "..nnn..nnn..",
    ".unu....unu.",
    ".nkn....nkn.",
    ".lkkk..kkkl.",
    ".knnn..nnnk.",
]

# Papan klip To-Do kayu mini + penjepit emas + centang hijau (8w x 10h)
CLIPBOARD_GRID = [
    ".hyYyh..",
    "dDDDDDd.",
    "dIIIIIId",
    "dIIGGId.",
    "dIGggId.",
    "dIIiIId.",
    "dIGggId.",
    "dIIIIid.",
    "dDDDDDd.",
]

# Lengan kiri bersarung tangan putih memegang clipboard (4w x 4h)
LEFT_ARM_GRID = [
    ".uu.",
    "uunu",
    ".ll.",
    "wwll",
]

# Lengan kanan bersarung tangan putih + lonceng pelayanan emas (8w x 9h)
RIGHT_ARM_BELL_IDLE = [
    "uu......",
    "unu..d..",
    ".ll.yYy.",
    "wwl.yYYy",
    "..k.yyyy",
    "....yYYy",
    "...yyyyo",
    "...oYYoo",
    ".....d..",
]

RIGHT_ARM_BELL_UP_L = [
    ".....d......",
    "....yYy.....",
    "...yYYy.....",
    "...yyyyo....",
    "...yYYy.....",
    "..loYYoo....",
    ".wwl.d......",
    ".un.........",
    "uun.........",
    "un..........",
]

RIGHT_ARM_BELL_UP_R = [
    "......d.....",
    ".....yYy....",
    ".....yYYy...",
    "....oyyyy...",
    "....nyYYy...",
    "...loYYoo...",
    "..wwl..d....",
    ".uun........",
    "uun.........",
    "un..........",
]

# Tangan kanan menggenggam pena bulu emas (working)
RIGHT_ARM_QUILL_GRID = [
    "......Y.",
    ".....y..",
    "uu..yl..",
    "unuwwl..",
    ".llww...",
]

# Tangan kanan mengangkat piala acorn emas & permata zamrud (celebrate)
RIGHT_ARM_CELEBRATE_GRID = [
    "....dY..",
    "...hDDh.",
    "...yYYy.",
    "...yGyy.",
    "....yy..",
    "...wwl..",
    "..lww...",
    ".uunu...",
    "uun.....",
    "un......",
]

# Kaki berjalan (4 fase siklus langkah tupai bangsawan yang terbaca tajam di 1x)
LEGS_WALK_STRIDE_A = [
    "..unununun..",
    "..unu..unu..",
    ".unu....unu.",
    ".nnn....nnn.",
    "nkn......nkn",
    "lkkk....kkkl",
    "knnn....nnnk",
    "............",
]

LEGS_WALK_PASS_A = [
    "..unununun..",
    "..unu..unu..",
    "..nnn..nnn..",
    "..nnn..unu..",
    "..nkn..nkn..",
    "..nkn.kkkl..",
    ".lkkk.nnnk..",
    ".knnn.......",
]

LEGS_WALK_STRIDE_B = [
    "..unununun..",
    "..unu..unu..",
    "..unu..unu..",
    ".nnn....nnn.",
    "nkn......nkn",
    "kkkl....lkkk",
    "nnnk....knnn",
    "............",
]

LEGS_WALK_PASS_B = [
    "..unununun..",
    "..unu..unu..",
    "..nnn..nnn..",
    "..unu..nnn..",
    "..nkn..nkn..",
    ".lkkk..nkn..",
    ".knnn..kkkl.",
    ".......nnnk.",
]

# Kepala fokus menghadap kanan saat berjalan membawa pemantik obor (20w x 16h)
HEAD_WALK_GRID = [
    "...h...........h....",
    "..hd.....jjj...dh...",
    "..dS....jFFf...Sd...",
    ".dDS.....hYy..SDd...",
    ".dDIS.DDDDDD.SIDd...",
    ".dDISDDDDDDDDISDd...",
    ".dDDSSSSSSSSSSDDd...",
    "..dSSSSSSSSSSSSSd...",
    "..SSSHHHHHHyyHSSd...",
    "..SSSHwkSHHywkHSd...",
    "..SSSHkkSHHSkkHSd...",
    "..SSSHIIIIIISyHSd...",
    "..SSSHIIkIIIySHS....",
    "...SSSHIIwIySHS.....",
    "....SSiiiiiiSS......",
    ".....ddSSSSdd.......",
]

# Tangan kanan membawa tongkat pemantik obor (taper) menyala saat berjalan (12w x 13h)
RIGHT_ARM_IGNITER_CARRY_A = [
    "........o...",
    ".......oYo..",
    "......eoYoe.",
    ".......oYo..",
    ".......yDy..",
    ".......dDd..",
    "......dDd...",
    "uu...dDd....",
    "unu.wwl.....",
    ".llwwl......",
    "..dDd.......",
    "..dD........",
]

RIGHT_ARM_IGNITER_CARRY_B = [
    ".........y..",
    "........oYo.",
    ".......oYwo.",
    ".......eooe.",
    ".......yDy..",
    ".......dDd..",
    "......dDd...",
    "uu...dDd....",
    "unu.wwl.....",
    ".llwwl......",
    "..dDd.......",
    "..dD........",
]

# Tangan kanan mengangkat tongkat pemantik ke arah obor (fase 0: bidik) (13w x 15h)
RIGHT_ARM_IGNITER_RAISE = [
    ".........o...",
    "........oYo..",
    ".......eoYoe.",
    "........oYo..",
    ".......yDy...",
    "......dDd....",
    ".....dDd.....",
    "....dDd......",
    "...wwl.......",
    "..lww........",
    ".uunu........",
    "uun..........",
    "un...........",
]

# Tangan kanan menjulurkan tongkat pemantik menyulut sumbu obor (fase 1: sulut!) (14w x 15h)
RIGHT_ARM_IGNITER_STRIKE = [
    "..........Yo..",
    ".........oYwo.",
    "........eoYwoe",
    ".........oYyo.",
    "........yDyy..",
    ".......dDd....",
    "......dDd.....",
    ".....dDd......",
    "....wwl.......",
    "...lww........",
    "..uunu........",
    ".uun..........",
    "uun...........",
]

# Tangan kanan saat api menyala cemerlang di ujung tongkat (fase 2: kobaran!) (14w x 16h)
RIGHT_ARM_IGNITER_FLARE = [
    ".........Y....",
    "........oYo...",
    ".......oYwoY..",
    "......eoYwYoe.",
    ".......oYYyo..",
    "........yDyy..",
    ".......dDd....",
    "......dDd.....",
    ".....dDd......",
    "....wwl.......",
    "...lww........",
    "..uunu........",
    ".uun..........",
    "uun...........",
]

# Tangan kanan menarik tongkat dengan senyum puas (fase 3: selesai sulut) (13w x 14h)
RIGHT_ARM_IGNITER_CHECK = [
    "........y....",
    ".......oYo...",
    ".......oYo...",
    ".......yDy...",
    "......dDd....",
    ".....dDd.....",
    "....dDd......",
    "...wwl.......",
    "..lww........",
    ".uunu........",
    "uun..........",
    "un...........",
]

# Tangan kanan terkulai lemas memegang lonceng di bawah (disappointed / tired)
RIGHT_ARM_SLUMP_GRID = [
    "uu......",
    "unu.....",
    ".un.....",
    ".ll.....",
    "wwl.d...",
    "..k.yYy.",
    "....yyy.",
    "....oYo.",
]


def render_frame(frame_idx: int, palette: dict[str, tuple[int, int, int, int]]) -> Image.Image:
    canvas = create_canvas()

    body_dy = 0
    head_dy = 0
    tail_dx = 0
    tail_dy = 0
    clipboard_dx = 10
    clipboard_dy = 27
    head_grid = HEAD_CALM_GRID
    tail_grid = TAIL_NORMAL_GRID
    legs_grid = LEGS_STAND_GRID
    bell_mode = "idle"
    bell_ox = 32
    bell_oy = 25
    fx_pixels: list[tuple[int, int, str]] = []

    if frame_idx == 0:
        pass
    elif frame_idx == 1:
        body_dy = 1
        head_dy = 1
        tail_dx = 1
        tail_dy = 1
        clipboard_dy = 28
        bell_oy = 26
    elif frame_idx in (2, 3, 4, 5):
        head_grid = HEAD_LOOK_LEFT_GRID
        sub = frame_idx - 2
        if sub in (1, 3):
            head_dy = 1
            body_dy = 1
            tail_dx = 1
            tail_dy = 1
            clipboard_dy = 26
        else:
            tail_dy = 0
            clipboard_dy = 25
        bell_mode = "quill"
        bell_ox = 30
        bell_oy = 23 + (1 if sub % 2 == 1 else 0)
        if sub in (0, 2):
            fx_pixels = [(12, 22, "G"), (13, 23, "Y"), (11, 23, "G")]
        else:
            fx_pixels = [(13, 21, "w"), (12, 22, "G"), (14, 22, "G")]
    elif frame_idx in (6, 7, 8, 9):
        head_grid = HEAD_ALERT_GRID
        tail_grid = TAIL_PERKED_GRID
        sub = frame_idx - 6
        legs_grid = LEGS_STEP_GRID if sub in (0, 2) else LEGS_STAND_GRID
        if sub == 0:
            head_dy = -1
            tail_dy = -1
            clipboard_dy = 26
            bell_mode = "up_l"
            bell_ox = 30
            bell_oy = 17
            fx_pixels = [(32, 14, "Y"), (39, 15, "Y"), (41, 18, "o")]
        elif sub == 1:
            head_dy = 0
            clipboard_dy = 27
            bell_mode = "up_r"
            bell_ox = 30
            bell_oy = 16
            fx_pixels = [(35, 13, "w"), (40, 14, "Y"), (43, 17, "Y"), (42, 20, "e")]
        elif sub == 2:
            head_dy = -1
            tail_dy = -1
            clipboard_dy = 26
            bell_mode = "up_l"
            bell_ox = 30
            bell_oy = 17
            fx_pixels = [(32, 15, "Y"), (41, 15, "w"), (42, 19, "Y")]
        else:
            head_dy = 0
            clipboard_dy = 27
            bell_mode = "idle"
            bell_ox = 32
            bell_oy = 24
            fx_pixels = [(38, 20, "Y"), (40, 21, "w")]
    elif frame_idx in (10, 11, 12):
        head_grid = HEAD_PROUD_GRID
        tail_grid = TAIL_PERKED_GRID
        sub = frame_idx - 10
        bell_mode = "celebrate"
        bell_ox = 30
        if sub in (0, 2):
            body_dy = -1
            head_dy = -1
            tail_dy = -1
            clipboard_dy = 26
            bell_oy = 15
            fx_pixels = [(11, 7, "Y"), (14, 5, "G"), (40, 11, "Y"), (42, 14, "w")]
        else:
            body_dy = 0
            head_dy = 0
            clipboard_dy = 27
            bell_oy = 16
            fx_pixels = [(10, 6, "G"), (15, 8, "Y"), (39, 10, "w"), (43, 13, "G")]
    elif frame_idx in (13, 14, 15):
        head_grid = HEAD_TIRED_GRID
        tail_grid = TAIL_DROOP_GRID
        sub = frame_idx - 13
        bell_mode = "slump"
        bell_ox = 31
        if sub == 1:
            body_dy = 2
            head_dy = 2
            tail_dy = 1
            clipboard_dy = 29
            bell_oy = 27
            fx_pixels = [(35, 16, "q"), (36, 17, "x"), (35, 18, "q")]
        else:
            body_dy = 1
            head_dy = 1
            clipboard_dy = 28
            bell_oy = 26
            fx_pixels = [(35, 14, "q"), (35, 15, "x")]
    elif frame_idx in (16, 17, 18, 19):
        # Animasi berjalan (`walk`, 4 frame) membawa tongkat pemantik obor menyala.
        head_grid = HEAD_WALK_GRID
        sub = frame_idx - 16
        if sub == 0:
            body_dy = 0
            head_dy = 0
            tail_grid = TAIL_PERKED_GRID
            tail_dx = -1
            tail_dy = -1
            legs_grid = LEGS_WALK_STRIDE_A
            clipboard_dx = 11
            clipboard_dy = 27
            bell_mode = "igniter_carry_a"
            bell_ox = 31
            bell_oy = 18
            fx_pixels = [(39, 15, "Y"), (42, 17, "o")]
        elif sub == 1:
            body_dy = 1
            head_dy = 1
            tail_grid = TAIL_NORMAL_GRID
            tail_dx = 0
            tail_dy = 1
            legs_grid = LEGS_WALK_PASS_A
            clipboard_dx = 10
            clipboard_dy = 28
            bell_mode = "igniter_carry_b"
            bell_ox = 31
            bell_oy = 19
            fx_pixels = [(40, 16, "y"), (43, 18, "Y")]
        elif sub == 2:
            body_dy = -1
            head_dy = -1
            tail_grid = TAIL_PERKED_GRID
            tail_dx = -1
            tail_dy = -1
            legs_grid = LEGS_WALK_STRIDE_B
            clipboard_dx = 11
            clipboard_dy = 26
            bell_mode = "igniter_carry_a"
            bell_ox = 32
            bell_oy = 17
            fx_pixels = [(40, 14, "w"), (43, 16, "y")]
        else:
            body_dy = 1
            head_dy = 1
            tail_grid = TAIL_NORMAL_GRID
            tail_dx = 1
            tail_dy = 1
            legs_grid = LEGS_WALK_PASS_B
            clipboard_dx = 10
            clipboard_dy = 28
            bell_mode = "igniter_carry_b"
            bell_ox = 31
            bell_oy = 19
            fx_pixels = [(41, 16, "o"), (39, 17, "Y")]
    elif frame_idx in (20, 21, 22, 23):
        # Animasi menyalakan obor (`light_torch`, 4 frame): angkat -> sulut -> kobaran -> puas.
        sub = frame_idx - 20
        if sub == 0:
            head_grid = HEAD_ALERT_GRID
            tail_grid = TAIL_PERKED_GRID
            body_dy = 0
            head_dy = 0
            tail_dy = -1
            legs_grid = LEGS_STAND_GRID
            clipboard_dx = 10
            clipboard_dy = 27
            bell_mode = "igniter_raise"
            bell_ox = 30
            bell_oy = 16
            fx_pixels = [(39, 13, "y"), (42, 14, "o"), (41, 12, "Y")]
        elif sub == 1:
            head_grid = HEAD_ALERT_GRID
            tail_grid = TAIL_PERKED_GRID
            body_dy = -1
            head_dy = -1
            tail_dx = -1
            tail_dy = -1
            legs_grid = LEGS_STEP_GRID
            clipboard_dx = 10
            clipboard_dy = 26
            bell_mode = "igniter_strike"
            bell_ox = 30
            bell_oy = 14
            fx_pixels = [
                (40, 10, "w"),
                (43, 11, "Y"),
                (45, 13, "o"),
                (44, 16, "y"),
                (38, 12, "o"),
            ]
        elif sub == 2:
            head_grid = HEAD_ALERT_GRID
            tail_grid = TAIL_PERKED_GRID
            body_dy = -1
            head_dy = -1
            tail_dx = -1
            tail_dy = -1
            legs_grid = LEGS_STEP_GRID
            clipboard_dx = 10
            clipboard_dy = 26
            bell_mode = "igniter_flare"
            bell_ox = 30
            bell_oy = 13
            fx_pixels = [
                (38, 9, "Y"),
                (42, 9, "w"),
                (45, 11, "Y"),
                (46, 14, "o"),
                (45, 17, "e"),
                (37, 13, "y"),
            ]
        else:
            head_grid = HEAD_PROUD_GRID
            tail_grid = TAIL_PERKED_GRID
            body_dy = 0
            head_dy = 0
            tail_dy = 0
            legs_grid = LEGS_STAND_GRID
            clipboard_dx = 10
            clipboard_dy = 27
            bell_mode = "igniter_check"
            bell_ox = 30
            bell_oy = 17
            fx_pixels = [(38, 13, "Y"), (41, 14, "y"), (40, 11, "w")]

    # Urutan lapisan: ekor di belakang -> kaki -> torso -> rantai monokel -> tangan & item -> kepala -> outline -> FX
    put_grid(canvas, tail_grid, 5 + tail_dx, 14 + tail_dy)

    legs_y = 37 if body_dy < 0 else 38
    if body_dy < 0 and frame_idx < 16:
        legs_grid = LEGS_STEP_GRID
    put_grid(canvas, legs_grid, 19, legs_y)
    put_grid(canvas, TORSO_GRID, 18, 25 + body_dy)

    # Rantai monokel emas tipis di sisi kanan kerah
    if body_dy == 0:
        put_grid(canvas, ["y", "y"], 30, 23 + head_dy)

    # Tangan kiri & papan klip
    put_grid(canvas, LEFT_ARM_GRID, 15, 26 + body_dy)
    put_grid(canvas, CLIPBOARD_GRID, clipboard_dx, clipboard_dy)

    # Tangan kanan & lonceng / pena / piala acorn / tongkat pemantik obor
    if bell_mode == "idle":
        put_grid(canvas, RIGHT_ARM_BELL_IDLE, bell_ox, bell_oy)
    elif bell_mode == "up_l":
        put_grid(canvas, RIGHT_ARM_BELL_UP_L, bell_ox, bell_oy)
    elif bell_mode == "up_r":
        put_grid(canvas, RIGHT_ARM_BELL_UP_R, bell_ox, bell_oy)
    elif bell_mode == "quill":
        put_grid(canvas, RIGHT_ARM_QUILL_GRID, bell_ox, bell_oy)
    elif bell_mode == "celebrate":
        put_grid(canvas, RIGHT_ARM_CELEBRATE_GRID, bell_ox, bell_oy)
    elif bell_mode == "slump":
        put_grid(canvas, RIGHT_ARM_SLUMP_GRID, bell_ox, bell_oy)
    elif bell_mode == "igniter_carry_a":
        put_grid(canvas, RIGHT_ARM_IGNITER_CARRY_A, bell_ox, bell_oy)
    elif bell_mode == "igniter_carry_b":
        put_grid(canvas, RIGHT_ARM_IGNITER_CARRY_B, bell_ox, bell_oy)
    elif bell_mode == "igniter_raise":
        put_grid(canvas, RIGHT_ARM_IGNITER_RAISE, bell_ox, bell_oy)
    elif bell_mode == "igniter_strike":
        put_grid(canvas, RIGHT_ARM_IGNITER_STRIKE, bell_ox, bell_oy)
    elif bell_mode == "igniter_flare":
        put_grid(canvas, RIGHT_ARM_IGNITER_FLARE, bell_ox, bell_oy)
    elif bell_mode == "igniter_check":
        put_grid(canvas, RIGHT_ARM_IGNITER_CHECK, bell_ox, bell_oy)

    # Kepala tupai berdaun Yggdrasil di atas kerah (tinggi penuh 16 baris -> y=8..25)
    put_grid(canvas, head_grid, 15, 9 + head_dy)

    # Outline luar 1px #120D18 di seluruh siluet
    apply_exterior_outline(canvas, outline_char="k")

    # Partikel FX bersih di luar outline
    for x, y, ch in fx_pixels:
        if 0 <= x < FRAME_W and 0 <= y < FRAME_H and canvas[y][x] is None:
            canvas[y][x] = ch

    img = Image.new("RGBA", (FRAME_W, FRAME_H), (0, 0, 0, 0))
    px = img.load()
    for y in range(FRAME_H):
        for x in range(FRAME_W):
            key = canvas[y][x]
            if key is not None:
                px[x, y] = palette[key]
    return img


def build_metadata() -> dict:
    return {
        "schemaVersion": 1,
        "id": "butler_npc",
        "image": "sheet.png",
        "frameWidth": FRAME_W,
        "frameHeight": FRAME_H,
        "columns": COLS,
        "anchor": {"x": 24, "y": 46},
        "animations": {
            "idle": {
                "frames": [0, 1],
                "durationsMs": [550, 550],
                "fps": 2,
                "loop": True,
            },
            "working": {
                "frames": [2, 3, 4, 5],
                "durationsMs": [200, 200, 200, 200],
                "fps": 5,
                "loop": True,
            },
            "waiting_input": {
                "frames": [6, 7, 8, 9],
                "durationsMs": [140, 140, 140, 260],
                "fps": 6,
                "loop": True,
            },
            "celebrate": {
                "frames": [10, 11, 12],
                "durationsMs": [170, 170, 220],
                "fps": 5,
                "loop": True,
            },
            "disappointed": {
                "frames": [13, 14, 15],
                "durationsMs": [320, 380, 320],
                "fps": 3,
                "loop": True,
            },
            "walk": {
                "frames": [16, 17, 18, 19],
                "durationsMs": [125, 125, 125, 125],
                "fps": 8,
                "loop": True,
            },
            "light_torch": {
                "frames": [20, 21, 22, 23],
                "durationsMs": [160, 150, 170, 180],
                "fps": 6,
                "loop": True,
            },
        },
        "wearables": [],
    }


def export_widget_pet_drawables(frames: list[Image.Image]) -> None:
    """Ekspor 5 pose Ratatoskr berskala 4x nearest-neighbor (192x192) untuk widget home screen."""
    WIDGET_DRAWABLE_DIR.mkdir(parents=True, exist_ok=True)
    mood_frame_map = {
        "ratatoskr_pet_calm.png": 0,
        "ratatoskr_pet_working.png": 2,
        "ratatoskr_pet_alert.png": 7,
        "ratatoskr_pet_proud.png": 10,
        "ratatoskr_pet_tired.png": 14,
    }
    target_size = (FRAME_W * WIDGET_SCALE, FRAME_H * WIDGET_SCALE)
    for filename, frame_idx in mood_frame_map.items():
        scaled = frames[frame_idx].resize(target_size, Image.Resampling.NEAREST)
        scaled.save(WIDGET_DRAWABLE_DIR / filename)


def main() -> int:
    palette = load_palette()
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    TMP_DIR.mkdir(parents=True, exist_ok=True)

    sheet = Image.new("RGBA", (SHEET_W, SHEET_H), (0, 0, 0, 0))
    frames: list[Image.Image] = []
    for idx in range(TOTAL_FRAMES):
        frame = render_frame(idx, palette)
        frames.append(frame)
        frame.save(TMP_DIR / f"butler_frame_{idx:02d}.png")
        col = idx % COLS
        row = idx // COLS
        sheet.paste(frame, (col * FRAME_W, row * FRAME_H))

    sheet.save(OUT_DIR / "sheet.png")
    frames[0].save(OUT_DIR / "icon.png")
    (OUT_DIR / "butler_npc.json").write_text(
        json.dumps(build_metadata(), indent=2) + "\n",
        encoding="utf-8",
    )
    export_widget_pet_drawables(frames)
    print(
        f"Generated Ratatoskr (butler_npc) in {OUT_DIR}, "
        f"5 widget drawables in {WIDGET_DRAWABLE_DIR}, "
        f"and {len(frames)} temp frames in {TMP_DIR}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
