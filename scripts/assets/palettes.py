"""Official RoxTerm character color palettes (SPEC.md Section 4).

Each palette has <= 30 opaque colors so that even with transparent (0,0,0,0)
included, every single PNG and assembled character composite remains <= 32 colors.
"""

from __future__ import annotations

import numpy as np


def hex_to_rgb(hex_color: str) -> tuple[int, int, int]:
    cleaned = hex_color.strip().lstrip("#")
    if len(cleaned) != 6:
        raise ValueError(f"Invalid hex color: {hex_color}")
    return (
        int(cleaned[0:2], 16),
        int(cleaned[2:4], 16),
        int(cleaned[4:6], 16),
    )


DEVIL_PALETTE_HEX: list[str] = [
    "#080814",  # 0: Primary outline & black sclera
    "#10101C",  # 1: Deep shadow, tie, shoes
    "#181824",  # 2: Hair, suit base, pants, left iris
    "#282838",  # 3: Suit & hair highlight
    "#383848",  # 4: Lapel highlight, belt buckle
    "#E8ECF0",  # 5: White shirt
    "#F8F8F8",  # 6: Teeth, right sclera, specular dot
    "#905850",  # 7: Skin shadow
    "#C07860",  # 8: Skin midtone
    "#C88068",  # 9: Skin highlight
    "#E51A2E",  # 10: Glowing red iris & crown ruby
    "#380018",  # 11: Horn base maroon & dark stone
    "#800038",  # 12: Horn mid crimson
    "#F83000",  # 13: Horn tip fire orange-red
    "#887840",  # 14: Dark gold crown & hilt
    "#F8E858",  # 15: Bright gold crown, coins, Excalibur edge
    "#202030",  # 16: Left feather wing base & dark sword blade
    "#303040",  # 17: Left feather wing mid
    "#584868",  # 18: Left feather wing tip highlight
    "#281028",  # 19: Right bat wing bone
    "#500020",  # 20: Right bat wing dark membrane & inner cape
    "#B80848",  # 21: Right bat wing crimson & demon tail
    "#C00848",  # 22: Flame sword energy core
    "#F89000",  # 23: Flame orange & coin midtone
    "#FCF8B8",  # 24: Excalibur core & sparkle
    "#3868A8",  # 25: Excalibur sapphire hilt & grip
    "#604030",  # 26: Stone pedestal brown
    "#60F030",  # 27: Emerald gem
    "#F048E0",  # 28: Pink ruby gem
    "#28D8E0",  # 29: Cyan diamond gem
]

SLOTH_PALETTE_HEX: list[str] = [
    "#080C0C",  # 0: Primary outline
    "#182020",  # 1: Off CRT screen & deep shadow
    "#283838",  # 2: CRT shell dark teal
    "#304040",  # 3: CRT shell base teal
    "#506868",  # 4: CRT shell mid teal
    "#688078",  # 5: CRT shell highlight teal
    "#503828",  # 6: Dark rust
    "#604030",  # 7: Mid rust
    "#805838",  # 8: Bright rust
    "#203028",  # 9: Active CRT glass dark green
    "#689870",  # 10: Phosphor green mid
    "#90D088",  # 11: Phosphor green bright
    "#C04828",  # 12: SLOTH text & active blade ember
    "#585048",  # 13: Horn dark grey-brown
    "#706860",  # 14: Horn light grey-brown
    "#A89878",  # 15: Sleeping pillow cream
    "#806058",  # 16: Bronze crown
    "#181820",  # 17: Tracks dark steel
    "#282830",  # 18: Tracks mid steel
    "#383C44",  # 19: Tracks highlight steel
    "#202028",  # 20: Tattered left wing dark
    "#3C4048",  # 21: Tattered left wing edge
    "#483838",  # 22: Right bat wing dark
    "#604848",  # 23: Right bat wing mid
    "#404448",  # 24: Stone/iron sword dark
    "#787068",  # 25: Stone/iron sword mid
    "#B0A898",  # 26: Cobweb & bright blade edge
    "#F8F8F8",  # 27: Active sword white-hot core
    "#E51A2E",  # 28: Active sword red aura & red wire
]

GREED_PALETTE_HEX: list[str] = [
    "#080400",  # 0: Primary outline
    "#201810",  # 1: Deep machine cavity
    "#984800",  # 2: Gold shadow dark
    "#B06800",  # 3: Gold shadow
    "#C88808",  # 4: Gold mid
    "#F0B800",  # 5: Gold warm
    "#F8C800",  # 6: Gold bright
    "#F8E858",  # 7: Gold highlight & coins
    "#202818",  # 8: CRT dark glass
    "#2C3020",  # 9: CRT dark glass inner
    "#F8F888",  # 10: CRT glowing yellow eyes & grin
    "#50D828",  # 11: CRT green $ & LED
    "#B83020",  # 12: CRT red GREED text
    "#503020",  # 13: Money bag dark & rust
    "#704820",  # 14: Money bag mid & wheel rust
    "#886030",  # 15: Money bag light
    "#4C4C4C",  # 16: Iron wheel grey
    "#383838",  # 17: Hose arm dark
    "#585858",  # 18: Hose arm mid
    "#787874",  # 19: Hose arm highlight
    "#F850B0",  # 20: Pink ruby gem
    "#28D8E0",  # 21: Cyan diamond gem
    "#B80848",  # 22: Crown & bezel red ruby gem
    "#FCF8B8",  # 23: Sparkle coin highlight
]


def palette_array(palette_hex: list[str]) -> np.ndarray:
    return np.array([hex_to_rgb(c) for c in palette_hex], dtype=np.float32)


def assert_palette_limits() -> None:
    for name, pal in (
        ("devil", DEVIL_PALETTE_HEX),
        ("sloth_bot", SLOTH_PALETTE_HEX),
        ("greed_bot", GREED_PALETTE_HEX),
    ):
        assert len(set(pal)) == len(pal), f"Duplicate hex in {name} palette"
        assert len(pal) <= 31, f"{name} palette has {len(pal)} colors (> 31 opaque limit)"


assert_palette_limits()
