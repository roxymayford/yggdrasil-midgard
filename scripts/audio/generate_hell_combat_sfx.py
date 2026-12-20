#!/usr/bin/env python3
"""Generates punchy, layered retro-ARPG combat & boss SFX WAVs into app/src/main/res/raw/:

1. sfx_hell_sword_slash.wav  — Heavy steel greatsword whoosh + metallic ring (Hell Knight ATK)
2. sfx_hell_shadow_slash.wav — Fast dark razor void cleave (NightBorne ATK)
3. sfx_hell_crit_hit.wav     — Sharp resonant crit impact chime + crunch
4. sfx_hell_dash.wav         — Crisp air/shadow blink dash swoosh
5. sfx_hell_flame_skill.wav  — Roaring fire pillar & inferno burst
6. sfx_hell_void_skill.wav   — Deep resonant void implosion & rift tear
7. sfx_hell_ult_impact.wav   — Colossal thunder-sword / dimensional shockwave slam
8. sfx_hell_morph.wav        — Pixel-explode shatter + power-up reconstruct chord
9. sfx_hell_boss_slam.wav    — Earth-shaking Demon Lord leap slam & cleave impact
10. sfx_hell_hero_hurt.wav   — Heavy blunt impact thud when hero takes damage
"""

from __future__ import annotations

import math
import pathlib
import random
import struct
import wave

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
RAW_DIR = REPO_ROOT / "app" / "src" / "main" / "res" / "raw"
SR = 22050


def write_wav(name: str, samples: list[float]) -> None:
    path = RAW_DIR / name
    peak = max((abs(s) for s in samples), default=1.0)
    scale = 0.90 / max(peak, 1e-6)
    pcm = bytearray()
    for s in samples:
        v = max(-1.0, min(1.0, s * scale))
        pcm += struct.pack("<h", int(round(v * 32767)))
    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(SR)
        wf.writeframes(bytes(pcm))
    print(f"Generated {path.name}: {len(samples) / SR:.2f}s ({path.stat().st_size / 1024:.1f} KiB)")


def synth_sword_slash() -> list[float]:
    rng = random.Random(101)
    n = int(SR * 0.24)
    out = []
    lp = 0.0
    for i in range(n):
        t = i / SR
        env = math.exp(-t * 14.0) * min(1.0, t / 0.012)
        # Filtered noise whoosh sweeping downward
        noise = rng.uniform(-1.0, 1.0)
        cutoff = 0.35 * math.exp(-t * 8.0) + 0.06
        lp += cutoff * (noise - lp)
        # Metallic steel ring harmonic
        metal = (
            math.sin(2 * math.pi * (880 - 320 * t) * t) * 0.35
            + math.sin(2 * math.pi * (1420 - 480 * t) * t) * 0.20
        ) * math.exp(-t * 20.0)
        out.append((lp * 0.85 + metal) * env)
    return out


def synth_shadow_slash() -> list[float]:
    rng = random.Random(202)
    n = int(SR * 0.20)
    out = []
    lp = 0.0
    for i in range(n):
        t = i / SR
        env = math.exp(-t * 17.0) * min(1.0, t / 0.008)
        noise = rng.uniform(-1.0, 1.0)
        lp += 0.42 * (noise - lp)
        hp = noise - lp
        # High dark razor sweep
        freq = 1650 * math.exp(-t * 9.0) + 180
        razor = math.sin(2 * math.pi * freq * t) * 0.45 + math.sin(2 * math.pi * (freq * 0.5) * t) * 0.30
        out.append((hp * 0.55 + razor) * env)
    return out


def synth_crit_hit() -> list[float]:
    rng = random.Random(303)
    n = int(SR * 0.26)
    out = []
    for i in range(n):
        t = i / SR
        punch = math.sin(2 * math.pi * (160 * math.exp(-t * 24.0) + 45) * t) * math.exp(-t * 22.0)
        crack = rng.uniform(-1.0, 1.0) * math.exp(-t * 48.0) * 0.65
        chime = (
            math.sin(2 * math.pi * 1318.5 * t) * 0.40
            + math.sin(2 * math.pi * 1975.5 * t) * 0.28
        ) * math.exp(-t * 13.0)
        out.append(punch * 0.9 + crack + chime)
    return out


def synth_dash() -> list[float]:
    rng = random.Random(404)
    n = int(SR * 0.18)
    out = []
    lp = 0.0
    for i in range(n):
        t = i / SR
        env = math.sin(math.pi * (t / 0.18)) ** 0.7
        noise = rng.uniform(-1.0, 1.0)
        lp += (0.12 + 0.35 * (t / 0.18)) * (noise - lp)
        sweep = math.sin(2 * math.pi * (280 + 780 * (t / 0.18)) * t) * 0.25
        out.append((lp * 0.8 + sweep) * env)
    return out


def synth_flame_skill() -> list[float]:
    rng = random.Random(505)
    n = int(SR * 0.48)
    out = []
    lp = 0.0
    for i in range(n):
        t = i / SR
        env = min(1.0, t / 0.025) * math.exp(-t * 5.2)
        noise = rng.uniform(-1.0, 1.0)
        lp += (0.28 * math.exp(-t * 2.5) + 0.06) * (noise - lp)
        roar = math.sin(2 * math.pi * (95 + 35 * math.sin(2 * math.pi * 18 * t)) * t) * 0.55
        crackle = (rng.uniform(-1.0, 1.0) if (i % 47 == 0) else 0.0) * 0.7
        out.append((lp * 0.95 + roar + crackle) * env)
    return out


def synth_void_skill() -> list[float]:
    rng = random.Random(606)
    n = int(SR * 0.46)
    out = []
    lp = 0.0
    for i in range(n):
        t = i / SR
        # Suck-in implosion then bass burst at t=0.14s
        if t < 0.14:
            u = t / 0.14
            freq = 180 + 540 * (u * u)
            s = math.sin(2 * math.pi * freq * t) * 0.55 * u
        else:
            u = t - 0.14
            env = math.exp(-u * 7.5)
            freq = 140 * math.exp(-u * 6.0) + 42
            noise = rng.uniform(-1.0, 1.0)
            lp += 0.22 * (noise - lp)
            wobble = math.sin(2 * math.pi * freq * u) * 0.75 + math.sin(2 * math.pi * 420 * u) * 0.22 * math.exp(-u * 14.0)
            s = (wobble + lp * 0.5) * env
        out.append(s)
    return out


def synth_ult_impact() -> list[float]:
    rng = random.Random(707)
    n = int(SR * 0.62)
    out = []
    lp = 0.0
    for i in range(n):
        t = i / SR
        sub = math.sin(2 * math.pi * (115 * math.exp(-t * 9.0) + 36) * t) * math.exp(-t * 4.5)
        noise = rng.uniform(-1.0, 1.0)
        lp += (0.34 * math.exp(-t * 4.0) + 0.04) * (noise - lp)
        chord = (
            math.sin(2 * math.pi * 523.25 * t) * 0.25
            + math.sin(2 * math.pi * 659.25 * t) * 0.22
            + math.sin(2 * math.pi * 1046.5 * t) * 0.18
        ) * math.exp(-t * 7.0)
        out.append(sub * 0.95 + lp * 0.75 * math.exp(-t * 4.2) + chord)
    return out


def synth_morph() -> list[float]:
    rng = random.Random(808)
    n = int(SR * 0.45)
    out = []
    notes = [330.0, 440.0, 554.37, 659.25, 880.0]
    for i in range(n):
        t = i / SR
        # Retro pixel-shatter crunch first half + rising power arpeggio second half
        shatter = (1.0 if rng.random() > 0.5 else -1.0) * 0.35 * math.exp(-t * 14.0) if (i % 5 == 0) else 0.0
        idx = min(len(notes) - 1, int(t / 0.085))
        f = notes[idx]
        sq = 1.0 if math.sin(2 * math.pi * f * t) >= 0 else -1.0
        arp = (sq * 0.28 + math.sin(2 * math.pi * f * 0.5 * t) * 0.40) * math.exp(-t * 3.8)
        out.append(shatter + arp)
    return out


def synth_boss_slam() -> list[float]:
    rng = random.Random(909)
    n = int(SR * 0.52)
    out = []
    lp = 0.0
    for i in range(n):
        t = i / SR
        boom = math.sin(2 * math.pi * (92 * math.exp(-t * 12.0) + 28) * t) * math.exp(-t * 5.2)
        noise = rng.uniform(-1.0, 1.0)
        lp += 0.16 * (noise - lp)
        rumble = lp * math.exp(-t * 5.8) * 0.85
        crack = rng.uniform(-1.0, 1.0) * math.exp(-t * 42.0) * 0.55
        out.append(boom + rumble + crack)
    return out


def synth_hero_hurt() -> list[float]:
    rng = random.Random(1010)
    n = int(SR * 0.22)
    out = []
    for i in range(n):
        t = i / SR
        thud = math.sin(2 * math.pi * (145 * math.exp(-t * 18.0) + 42) * t) * math.exp(-t * 14.0)
        grit = rng.uniform(-1.0, 1.0) * math.exp(-t * 28.0) * 0.40
        out.append(thud * 0.9 + grit)
    return out


def main() -> None:
    RAW_DIR.mkdir(parents=True, exist_ok=True)
    write_wav("sfx_hell_sword_slash.wav", synth_sword_slash())
    write_wav("sfx_hell_shadow_slash.wav", synth_shadow_slash())
    write_wav("sfx_hell_crit_hit.wav", synth_crit_hit())
    write_wav("sfx_hell_dash.wav", synth_dash())
    write_wav("sfx_hell_flame_skill.wav", synth_flame_skill())
    write_wav("sfx_hell_void_skill.wav", synth_void_skill())
    write_wav("sfx_hell_ult_impact.wav", synth_ult_impact())
    write_wav("sfx_hell_morph.wav", synth_morph())
    write_wav("sfx_hell_boss_slam.wav", synth_boss_slam())
    write_wav("sfx_hell_hero_hurt.wav", synth_hero_hurt())


if __name__ == "__main__":
    main()
