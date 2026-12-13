"""Master 39-color hue-shifted palette for the 96x96 Devil player sprite.

Reuses core Hell Kingdom colors from art/palette.json (k, n, u, g, l, w, R, e, o,
y/Y, z/Z) while adding dedicated cool indigo hair, warm tan skin, sacred white-gold
angel wing, volcanic obsidian, and cyan Excalibur ramps. Total opaque colors: 39
(well within the <=64 ceiling).
"""

from __future__ import annotations

PALETTE_HEX: dict[str, str] = {
    # Universal outline & neutral metal/suit ramp
    "k": "#120D18",
    "n": "#211A2E",
    "u": "#352C47",
    "g": "#584E6E",
    "m": "#7D88A6",
    "l": "#AAB6C8",
    "c": "#DCE2EE",
    "w": "#F7F8FC",
    # Messy anime black hair with cool indigo/blue-violet highlights
    "H": "#171626",
    "i": "#252D52",
    "I": "#3B4D82",
    "B": "#6382C2",
    # Warm tan skin (hue-shifted reddish shadow -> peachy highlight)
    "1": "#5E2E2B",
    "2": "#8E4C3E",
    "3": "#B86E50",
    "4": "#D68E68",
    "5": "#F3BC91",
    # Horns, devil tail, demon wing membrane, crown ruby & lava cracks
    "v": "#33091F",
    "r": "#5E1030",
    "R": "#9E1638",
    "e": "#E6253A",
    "o": "#FF6A1A",
    "O": "#FFA834",
    # Sacred angel wing (white-lavender) + selective warm gold ramp
    "a": "#7D7A9E",
    "A": "#C7CFE3",
    "p": "#E8EDF8",
    "d": "#704514",
    "G": "#AE6D19",
    "y": "#E8A524",
    "Y": "#FFC82E",
    "W": "#FFF394",
    # Excalibur royal sapphire grip & luminous sky-blue fuller / slash arc
    "z": "#1A397A",
    "Z": "#265BB8",
    "x": "#54A8FF",
    "X": "#9AE5FF",
    "C": "#E6FBFF",
    # Demon sword warm volcanic obsidian + landing dust puff
    "q": "#2D202A",
    "f": "#543E4E",
    "F": "#8A6C7F",
}


def hex_to_rgba(hex_str: str) -> tuple[int, int, int, int]:
    cleaned = hex_str.lstrip("#")
    if len(cleaned) != 6:
        raise ValueError(f"Expected 6-digit hex color, got {hex_str!r}")
    return (
        int(cleaned[0:2], 16),
        int(cleaned[2:4], 16),
        int(cleaned[4:6], 16),
        255,
    )


PALETTE_RGBA: dict[str, tuple[int, int, int, int]] = {
    ".": (0, 0, 0, 0),
    **{k: hex_to_rgba(v) for k, v in PALETTE_HEX.items()},
}

ALLOWED_RGBA: set[tuple[int, int, int, int]] = set(PALETTE_RGBA.values())
