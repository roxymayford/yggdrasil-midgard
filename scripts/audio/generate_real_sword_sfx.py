#!/usr/bin/env python3
"""
Generate authentic metallic steel sword & arcane magic spell SFX WAVs.

Synthesizes 4 combat/magic SFX using physical-modeling / modal DSP (pure Python
stdlib math + optional numpy, plus ffmpeg mastering/normalization) and exports
22050 Hz, mono, 16-bit PCM (`pcm_s16le`) WAVs normalized to -1.5 dBFS with zero
clipping and click-free boundaries:

  1. app/src/main/res/raw/sfx_hell_sword_slash.wav  (~0.42s)
  2. app/src/main/res/raw/sfx_hell_shadow_slash.wav (~0.36s)
  3. app/src/main/res/raw/sfx_hell_crit_hit.wav     (~0.48s)
  4. app/src/main/res/raw/sfx_hell_magic_spell.wav  (~0.85s)

Also builds a concatenated preview WAV with 0.35s silence gaps between SFX at:
  /home/ubuntu/roxterm-outbox/yggdrasil/sfx_real_sword_and_magic_preview.wav
"""

from __future__ import annotations

import argparse
import math
import pathlib
import random
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import wave

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
RAW_DIR = REPO_ROOT / "app" / "src" / "main" / "res" / "raw"
HELTON_DIR = (
    REPO_ROOT
    / "art"
    / "tmp"
    / "gdrive_asset_game"
    / "extracted"
    / "Helton Yan's Pixel Combat - Single Files"
)
DEFAULT_PREVIEW_PATH = pathlib.Path(
    "/home/ubuntu/roxterm-outbox/yggdrasil/sfx_real_sword_and_magic_preview.wav"
)

SR = 22050
TARGET_PEAK_DBFS = -1.5
PREVIEW_GAP_SEC = 0.35


class Biquad:
    """Direct-Form-II transposed biquad supporting smooth per-sample sweeps."""

    def __init__(self) -> None:
        self.z1 = 0.0
        self.z2 = 0.0
        self.b0 = 1.0
        self.b1 = 0.0
        self.b2 = 0.0
        self.a1 = 0.0
        self.a2 = 0.0

    def set_bandpass(self, freq_hz: float, q: float, sr: int = SR) -> None:
        f = max(25.0, min(sr * 0.46, freq_hz))
        q_clamped = max(0.35, q)
        w0 = 2.0 * math.pi * f / sr
        cos_w = math.cos(w0)
        alpha = math.sin(w0) / (2.0 * q_clamped)
        a0 = 1.0 + alpha
        self.b0 = alpha / a0
        self.b1 = 0.0
        self.b2 = -alpha / a0
        self.a1 = (-2.0 * cos_w) / a0
        self.a2 = (1.0 - alpha) / a0

    def set_lowpass(self, freq_hz: float, q: float = 0.707, sr: int = SR) -> None:
        f = max(25.0, min(sr * 0.46, freq_hz))
        w0 = 2.0 * math.pi * f / sr
        cos_w = math.cos(w0)
        alpha = math.sin(w0) / (2.0 * max(0.35, q))
        a0 = 1.0 + alpha
        self.b0 = ((1.0 - cos_w) * 0.5) / a0
        self.b1 = (1.0 - cos_w) / a0
        self.b2 = self.b0
        self.a1 = (-2.0 * cos_w) / a0
        self.a2 = (1.0 - alpha) / a0

    def set_highpass(self, freq_hz: float, q: float = 0.707, sr: int = SR) -> None:
        f = max(20.0, min(sr * 0.46, freq_hz))
        w0 = 2.0 * math.pi * f / sr
        cos_w = math.cos(w0)
        alpha = math.sin(w0) / (2.0 * max(0.35, q))
        a0 = 1.0 + alpha
        self.b0 = ((1.0 + cos_w) * 0.5) / a0
        self.b1 = -(1.0 + cos_w) / a0
        self.b2 = self.b0
        self.a1 = (-2.0 * cos_w) / a0
        self.a2 = (1.0 - alpha) / a0

    def process(self, x: float) -> float:
        y = self.b0 * x + self.z1
        self.z1 = self.b1 * x - self.a1 * y + self.z2
        self.z2 = self.b2 * x - self.a2 * y
        return y


def _smoothstep(edge0: float, edge1: float, x: float) -> float:
    if edge1 <= edge0:
        return 1.0 if x >= edge1 else 0.0
    t = max(0.0, min(1.0, (x - edge0) / (edge1 - edge0)))
    return t * t * (3.0 - 2.0 * t)


def _pink_noise_step(state: list[float], white: float) -> float:
    """Paul Kellet 3-pole pinking approximation."""
    state[0] = 0.99765 * state[0] + white * 0.0990460
    state[1] = 0.96300 * state[1] + white * 0.2965164
    state[2] = 0.57000 * state[2] + white * 1.0526913
    return (state[0] + state[1] + state[2] + white * 0.1848) * 0.22


def _fade_envelope(i: int, total: int, fade_in_s: float, fade_out_s: float) -> float:
    fi = max(1, int(round(fade_in_s * SR)))
    fo = max(1, int(round(fade_out_s * SR)))
    gain = 1.0
    if i < fi:
        gain *= 0.5 * (1.0 - math.cos(math.pi * i / fi))
    rem = total - 1 - i
    if rem < fo:
        gain *= 0.5 * (1.0 - math.cos(math.pi * rem / fo))
    return gain


def synth_hell_sword_slash() -> list[float]:
    """
    Heavy steel greatsword air-cleave (~0.42s):
    - Sharp scabbard-draw metallic transient (0.00..0.075s)
    - Filtered Doppler wind swish 180Hz -> 900Hz -> 220Hz
    - Cold-steel inharmonic ringing partials (1.85kHz, 2.74kHz, 4.18kHz, 5.45kHz)
    """
    rng = random.Random(4101)
    dur = 0.42
    n = int(round(SR * dur))
    out = [0.0] * n

    pink_state = [0.0, 0.0, 0.0]
    doppler_bp = Biquad()
    body_bp = Biquad()
    vortex_lp = Biquad()
    vortex_lp.set_lowpass(175.0, 0.85)
    draw_hp = Biquad()
    draw_hp.set_highpass(1900.0, 0.85)
    draw_click_bp = Biquad()
    draw_click_bp.set_bandpass(540.0, 2.2)

    # Modal bandpass resonators tuned to tempered steel partials (excited by air/friction)
    steel_freqs = (1850.0, 2740.0, 4180.0, 5450.0)
    steel_qs = (44.0, 48.0, 52.0, 56.0)
    steel_weights = (0.34, 0.28, 0.22, 0.16)
    steel_decays = (7.2, 9.4, 13.0, 17.5)
    steel_res = [Biquad() for _ in steel_freqs]
    for bp, freq, q in zip(steel_res, steel_freqs, steel_qs):
        bp.set_bandpass(freq, q)

    for i in range(n):
        t = i / SR
        w = rng.uniform(-1.0, 1.0)
        pink = _pink_noise_step(pink_state, w)

        # 1. Scabbard-draw metallic transient (t=0.00..0.075s)
        draw_gate = _smoothstep(0.0, 0.004, t) * math.exp(-t * 44.0)
        draw_click = draw_click_bp.process(w) * math.exp(-t * 115.0) * 1.15
        draw_scrape = draw_hp.process(w) * draw_gate
        # Subtle steel-on-sheath micro-serration FM
        sheath_fm = math.sin(
            2.0 * math.pi * 2740.0 * t + 0.95 * math.exp(-t * 60.0) * math.sin(2.0 * math.pi * 385.0 * t)
        ) * draw_gate * 0.22
        scabbard_draw = draw_click + draw_scrape * 0.72 + sheath_fm

        # 2. Doppler wind swish: 180Hz -> 900Hz -> 220Hz
        apex_t = 0.138
        if t <= apex_t:
            u = _smoothstep(0.015, apex_t, t)
            doppler_f = 180.0 + (900.0 - 180.0) * (u ** 1.35)
        else:
            u = _smoothstep(apex_t, 0.39, t)
            doppler_f = 900.0 + (220.0 - 900.0) * (u ** 0.78)
        doppler_bp.set_bandpass(doppler_f, 2.75)

        body_f = doppler_f * 0.56
        body_bp.set_bandpass(max(110.0, body_f), 1.15)

        swish_env = _smoothstep(0.012, 0.095, t) * math.exp(-max(0.0, t - 0.10) * 9.8)
        wind_core = doppler_bp.process(pink * 1.6 + w * 0.55) * 1.55
        wind_body = body_bp.process(pink * 1.5) * 1.25
        vortex = vortex_lp.process(pink) * 0.85 * math.exp(-max(0.0, t - 0.06) * 8.0)
        doppler_swish = (wind_core + wind_body + vortex) * swish_env

        # 3. Cold-steel inharmonic ringing partials (1.85, 2.74, 4.18, 5.45 kHz)
        # Dual excitation: scabbard draw + blade edge apex cut
        excite_draw = math.exp(-t * 58.0) * _smoothstep(0.0, 0.004, t)
        excite_cut = math.exp(-((t - 0.115) / 0.036) ** 2)
        excitation = w * (excite_draw * 0.85 + excite_cut * 0.95)

        steel_modal = 0.0
        for bp, wt in zip(steel_res, steel_weights):
            steel_modal += bp.process(excitation) * wt * 3.8

        # Controlled inharmonic ringing tail with slight torsional beating (no synth flatness)
        ring_t = max(0.0, t - 0.014)
        cut_boost = 1.0 + 0.75 * _smoothstep(0.085, 0.135, t)
        steel_partials = 0.0
        for idx, (freq, wt, dec) in enumerate(zip(steel_freqs, steel_weights, steel_decays)):
            beat = 4.2 + idx * 1.7
            p = (
                math.sin(2.0 * math.pi * freq * t) * 0.65
                + math.sin(2.0 * math.pi * (freq + beat) * t + 0.4 * idx) * 0.35
            )
            steel_partials += p * wt * math.exp(-ring_t * dec)

        steel_layer = (
            steel_modal * 0.62
            + steel_partials * 0.30 * cut_boost * _smoothstep(0.006, 0.022, t)
        )

        sample = scabbard_draw * 0.78 + doppler_swish * 0.95 + steel_layer * 0.82
        out[i] = sample * _fade_envelope(i, n, 0.0025, 0.042)

    return out


def synth_hell_shadow_slash() -> list[float]:
    """
    Razor-fast twin katana / dagger double steel swish (~0.36s):
    - High-velocity bright steel hiss
    - Crisp twin blade-slice transients at t=0.0s and t=0.11s
    """
    rng = random.Random(4202)
    dur = 0.36
    n = int(round(SR * dur))
    out = [0.0] * n

    hiss_hp = Biquad()
    hiss_hp.set_highpass(780.0, 0.75)

    swish1_bp = Biquad()
    swish2_bp = Biquad()
    slice1_bp = Biquad()
    slice1_bp.set_bandpass(4350.0, 6.5)
    slice2_bp = Biquad()
    slice2_bp.set_bandpass(5120.0, 7.0)

    # Twin katana high-steel modes
    ring_res1 = [Biquad(), Biquad(), Biquad()]
    for bp, f, q in zip(ring_res1, (3120.0, 4680.0, 6780.0), (42.0, 48.0, 52.0)):
        bp.set_bandpass(f, q)

    ring_res2 = [Biquad(), Biquad(), Biquad()]
    for bp, f, q in zip(ring_res2, (2080.0, 3420.0, 5180.0), (44.0, 50.0, 54.0)):
        bp.set_bandpass(f, q)

    for i in range(n):
        t = i / SR
        w = rng.uniform(-1.0, 1.0)
        bright = hiss_hp.process(w)

        # --- Slash 1 at t=0.00s (fast forward cut) ---
        u1 = min(1.0, t / 0.125)
        f1 = 1700.0 + 3600.0 * math.sin(math.pi * (u1 ** 0.75))
        swish1_bp.set_bandpass(f1, 2.2)
        env1 = _smoothstep(0.0, 0.006, t) * math.exp(-t * 21.0)
        trans1 = (
            slice1_bp.process(w) * 1.9 * math.exp(-t * 95.0)
            + (
                math.sin(2.0 * math.pi * 3120.0 * t) * 0.45
                + math.sin(2.0 * math.pi * 4680.0 * t) * 0.35
                + math.sin(2.0 * math.pi * 6780.0 * t) * 0.25
            )
            * math.exp(-t * 62.0)
            * 0.45
        )
        res1 = sum(bp.process(w * math.exp(-t * 48.0)) for bp in ring_res1) * 0.85
        slash1 = swish1_bp.process(bright) * 1.45 * env1 + trans1 + res1

        # --- Slash 2 at t=0.11s (razor-fast twin cross-slice) ---
        slash2 = 0.0
        t2 = t - 0.110
        if t2 >= 0.0:
            u2 = min(1.0, t2 / 0.220)
            f2 = 2200.0 + 4000.0 * math.sin(math.pi * (u2 ** 0.68))
            swish2_bp.set_bandpass(f2, 2.35)
            env2 = _smoothstep(0.0, 0.005, t2) * math.exp(-t2 * 14.5)
            trans2 = (
                slice2_bp.process(w) * 2.25 * math.exp(-t2 * 82.0)
                + (
                    math.sin(2.0 * math.pi * 3420.0 * t2) * 0.48
                    + math.sin(2.0 * math.pi * 5180.0 * t2) * 0.38
                    + math.sin(2.0 * math.pi * 7240.0 * t2) * 0.25
                )
                * math.exp(-t2 * 48.0)
                * 0.52
            )
            res2 = (
                ring_res2[0].process(w * math.exp(-t2 * 30.0)) * 0.55
                + ring_res2[1].process(w * math.exp(-t2 * 34.0)) * 0.45
                + ring_res2[2].process(w * math.exp(-t2 * 38.0)) * 0.35
            )
            tail_steel = (
                math.sin(2.0 * math.pi * 2080.0 * t2) * 0.16 * math.exp(-t2 * 14.0)
                + math.sin(2.0 * math.pi * 3420.0 * t2) * 0.12 * math.exp(-t2 * 17.0)
                + math.sin(2.0 * math.pi * 5180.0 * t2) * 0.08 * math.exp(-t2 * 22.0)
            )
            slash2 = swish2_bp.process(bright) * 1.65 * env2 + trans2 + res2 * 0.95 + tail_steel

        # Duck slash1 tail slightly as slash2 slices across
        duck1 = 1.0 - 0.55 * _smoothstep(0.105, 0.125, t)
        sample = slash1 * duck1 + slash2
        out[i] = sample * _fade_envelope(i, n, 0.0015, 0.032)

    return out


def synth_hell_crit_hit() -> list[float]:
    """
    Visceral steel-on-armor metallic clang + heavy blade crunch +
    resonant low chest thud + decaying steel ring (~0.48s).
    """
    rng = random.Random(4303)
    dur = 0.48
    n = int(round(SR * dur))
    out = [0.0] * n

    pink_state = [0.0, 0.0, 0.0]
    crunch_bp = Biquad()
    crunch_bp.set_bandpass(1950.0, 1.15)
    thud_lp = Biquad()
    thud_lp.set_lowpass(240.0, 0.9)

    # Armor plate + sword steel inharmonic modes
    clang_freqs = (695.0, 1085.0, 1590.0, 2160.0, 3190.0, 4470.0, 5890.0)
    clang_weights = (0.28, 0.34, 0.28, 0.36, 0.28, 0.20, 0.14)
    clang_decays = (15.5, 11.5, 13.0, 8.2, 9.8, 13.5, 18.0)
    clang_res = [Biquad() for _ in clang_freqs]
    for bp, f in zip(clang_res, clang_freqs):
        bp.set_bandpass(f, 42.0)

    for i in range(n):
        t = i / SR
        w = rng.uniform(-1.0, 1.0)
        pink = _pink_noise_step(pink_state, w)

        # 1. Heavy blade crunch & armor bite (0.000..0.055s)
        micro_bite = (
            1.0
            + 0.85 * math.exp(-((t - 0.002) / 0.002) ** 2)
            + 0.70 * math.exp(-((t - 0.011) / 0.0025) ** 2)
            + 0.55 * math.exp(-((t - 0.022) / 0.003) ** 2)
        )
        crunch_raw = crunch_bp.process(w * micro_bite) * math.exp(-t * 42.0)
        crunch = math.tanh(crunch_raw * 2.4) * 0.68

        # 2. Resonant low chest / armor cavity thud (0.000..0.220s)
        thud_freq = 48.0 + 135.0 * math.exp(-t * 36.0)
        chest_body = (
            math.sin(2.0 * math.pi * thud_freq * t) * math.exp(-t * 13.5) * 0.85
            + math.sin(2.0 * math.pi * 92.0 * t) * math.exp(-t * 10.5) * 0.38
            + thud_lp.process(pink) * math.exp(-t * 18.0) * 0.55
        )
        chest_thud = math.tanh(chest_body * 1.45) * 0.78

        # 3. Steel-on-armor metallic clang + decaying steel ring
        impact_burst = w * math.exp(-t * 70.0)
        modal_clang = 0.0
        for bp, wt in zip(clang_res, clang_weights):
            modal_clang += bp.process(impact_burst) * wt * 3.1

        fm_splash = 1.55 * math.exp(-t * 82.0)
        mod_sig = math.sin(2.0 * math.pi * 830.0 * t)
        steel_ring = 0.0
        for idx, (freq, wt, dec) in enumerate(zip(clang_freqs, clang_weights, clang_decays)):
            beat = 5.5 + idx * 1.9
            s1 = math.sin(2.0 * math.pi * freq * t + fm_splash * mod_sig)
            s2 = math.sin(2.0 * math.pi * (freq + beat) * t + 0.3 * idx)
            steel_ring += (s1 * 0.68 + s2 * 0.32) * wt * math.exp(-t * dec)

        # Brief metallic impact saturation for fierce steel clash
        clang_mix = math.tanh((modal_clang * 0.55 + steel_ring * 0.75) * 1.35) * 0.82

        sample = crunch * 0.80 + chest_thud * 0.90 + clang_mix * 0.92
        out[i] = sample * _fade_envelope(i, n, 0.0015, 0.050)

    return out


def _decode_helton_mono(path: pathlib.Path, trim_start_s: float, max_dur_s: float) -> list[float] | None:
    if not path.is_file():
        return None
    cmd = [
        "ffmpeg",
        "-v",
        "error",
        "-vn",
        "-ss",
        f"{trim_start_s:.3f}",
        "-t",
        f"{max_dur_s:.3f}",
        "-i",
        str(path),
        "-ac",
        "1",
        "-ar",
        str(SR),
        "-f",
        "s16le",
        "-",
    ]
    try:
        raw = subprocess.check_output(cmd, stderr=subprocess.PIPE)
    except (subprocess.SubprocessError, OSError):
        return None
    count = len(raw) // 2
    if count <= 0:
        return None
    ints = struct.unpack(f"<{count}h", raw)
    peak = max((abs(v) for v in ints), default=1)
    scale = 1.0 / max(1, peak)
    return [v * scale for v in ints]


def synth_hell_magic_spell() -> tuple[list[float], list[str]]:
    """
    Radiant arcane/holy magic spell cast (~0.85s):
    - Blends Helton MAGSpel_CAST-Aura Rise_HY_PC-001.wav and/or MAGAngl_BUFF-Healing Gusts
      with crystalline harmonic chime shimmer (falls back gracefully to pure DSP).
    """
    rng = random.Random(4404)
    dur = 0.85
    n = int(round(SR * dur))
    out = [0.0] * n

    aura_path = HELTON_DIR / "MAGSpel_CAST-Aura Rise_HY_PC-001.wav"
    gust_candidates = sorted(HELTON_DIR.glob("MAGAngl_BUFF-Healing Gusts*.wav"))
    gust_path = gust_candidates[0] if gust_candidates else None

    aura_samples = _decode_helton_mono(aura_path, trim_start_s=0.0, max_dur_s=dur)
    gust_samples = (
        _decode_helton_mono(gust_path, trim_start_s=0.14, max_dur_s=dur)
        if gust_path is not None
        else None
    )

    used_sources: list[str] = []
    if aura_samples:
        used_sources.append(aura_path.name)
    if gust_samples:
        used_sources.append(gust_path.name)

    helton_hp = Biquad()
    helton_hp.set_highpass(135.0, 0.707)

    # Pure DSP arcane wind & radiant swell (always adds glue, acts as full fallback)
    pink_state = [0.0, 0.0, 0.0]
    arcane_bp = Biquad()
    sparkle_hp = Biquad()
    sparkle_hp.set_highpass(3200.0, 0.9)

    # Crystalline harmonic chime arpeggio (D Lydian / radiant major9 shimmer)
    chimes = [
        (0.015, 587.33, 0.24, 3.6),   # D5
        (0.055, 880.00, 0.26, 3.9),   # A5
        (0.095, 1174.66, 0.30, 4.2),  # D6
        (0.138, 1318.51, 0.28, 4.4),  # E6
        (0.180, 1479.98, 0.30, 4.6),  # F#6
        (0.225, 1760.00, 0.26, 4.9),  # A6
        (0.275, 2349.32, 0.22, 5.4),  # D7
        (0.325, 2959.96, 0.16, 6.0),  # F#7
    ]

    has_helton = bool(aura_samples or gust_samples)
    if not has_helton:
        used_sources.append("pure-DSP fallback")

    for i in range(n):
        t = i / SR
        w = rng.uniform(-1.0, 1.0)
        pink = _pink_noise_step(pink_state, w)

        # Helton bed
        helton_val = 0.0
        if aura_samples and i < len(aura_samples):
            helton_val += aura_samples[i] * 0.62
        if gust_samples and i < len(gust_samples):
            helton_val += gust_samples[i] * 0.42
        helton_val = helton_hp.process(helton_val) * _smoothstep(0.0, 0.025, t)

        # Radiant arcane gust + warm harmonic swell
        u = t / dur
        gust_f = 340.0 + 1650.0 * math.sin(math.pi * (u ** 0.72))
        arcane_bp.set_bandpass(gust_f, 2.1)
        gust_env = _smoothstep(0.0, 0.12, t) * math.exp(-max(0.0, t - 0.16) * 3.1)
        arcane_wind = arcane_bp.process(pink) * gust_env * (0.45 if has_helton else 1.10)

        swell_env = _smoothstep(0.0, 0.16, t) * math.exp(-max(0.0, t - 0.18) * 3.4)
        radiant_pad = (
            math.sin(2.0 * math.pi * 293.66 * t) * 0.22
            + math.sin(2.0 * math.pi * 440.00 * t) * 0.20
            + math.sin(2.0 * math.pi * 587.33 * t) * 0.18
            + math.sin(2.0 * math.pi * 739.99 * t) * 0.14
        ) * swell_env * (0.30 if has_helton else 0.78)

        # Crystalline harmonic chime shimmer
        chime_sum = 0.0
        for onset, freq, amp, dec in chimes:
            dt = t - onset
            if dt >= 0.0:
                shimmer_vib = 1.0 + 0.0028 * math.sin(2.0 * math.pi * 5.8 * dt)
                f_inst = freq * shimmer_vib
                atk = _smoothstep(0.0, 0.008, dt)
                body = (
                    math.sin(2.0 * math.pi * f_inst * dt) * 0.62
                    + math.sin(2.0 * math.pi * (f_inst * 2.002) * dt) * 0.24 * math.exp(-dt * 2.0)
                    + math.sin(2.0 * math.pi * (f_inst * 2.756) * dt) * 0.14 * math.exp(-dt * 4.5)
                )
                chime_sum += body * amp * atk * math.exp(-dt * dec)

        # Subtle fairy/holy air sparkle dust
        sparkle_env = _smoothstep(0.04, 0.22, t) * math.exp(-max(0.0, t - 0.22) * 3.8)
        sparkle_dust = sparkle_hp.process(w) * sparkle_env * 0.18

        sample = helton_val * 0.88 + arcane_wind + radiant_pad + chime_sum * 0.95 + sparkle_dust
        out[i] = sample * _fade_envelope(i, n, 0.006, 0.095)

    return out, used_sources


def _write_temp_float_wav(path: pathlib.Path, samples: list[float]) -> None:
    peak = max((abs(s) for s in samples), default=1.0)
    scale = 0.95 / max(1e-9, peak)
    pcm = bytearray()
    for s in samples:
        v = max(-1.0, min(1.0, s * scale))
        pcm += struct.pack("<h", int(round(v * 32767)))
    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(SR)
        wf.writeframes(bytes(pcm))


def _measure_volumedetect(path: pathlib.Path) -> tuple[float, float, int]:
    proc = subprocess.run(
        ["ffmpeg", "-hide_banner", "-vn", "-i", str(path), "-af", "volumedetect", "-f", "null", "-"],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        check=True,
    )
    max_m = re.search(r"max_volume:\s*([-\d.]+)\s*dB", proc.stderr)
    mean_m = re.search(r"mean_volume:\s*([-\d.]+)\s*dB", proc.stderr)
    clip_m = re.search(r"histogram_0db:\s*(\d+)", proc.stderr)
    max_db = float(max_m.group(1)) if max_m else -99.0
    mean_db = float(mean_m.group(1)) if mean_m else -99.0
    clipped = int(clip_m.group(1)) if clip_m else 0
    return max_db, mean_db, clipped


def _master_with_ffmpeg(samples: list[float], out_path: pathlib.Path, fade_in_s: float, fade_out_s: float) -> dict[str, float | int]:
    dur_s = len(samples) / SR
    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = pathlib.Path(tmp)
        raw_wav = tmp_dir / "raw.wav"
        shaped_wav = tmp_dir / "shaped.wav"
        _write_temp_float_wav(raw_wav, samples)

        fade_out_start = max(0.0, dur_s - fade_out_s)
        filter_chain = (
            f"highpass=f=35,"
            f"afade=t=in:st=0:d={fade_in_s:.4f},"
            f"afade=t=out:st={fade_out_start:.4f}:d={fade_out_s:.4f}"
        )
        subprocess.run(
            [
                "ffmpeg",
                "-y",
                "-v",
                "error",
                "-i",
                str(raw_wav),
                "-af",
                filter_chain,
                "-ac",
                "1",
                "-ar",
                str(SR),
                "-c:a",
                "pcm_s16le",
                "-fflags",
                "+bitexact",
                str(shaped_wav),
            ],
            check=True,
        )

        max_db, _, _ = _measure_volumedetect(shaped_wav)
        gain_db = TARGET_PEAK_DBFS - max_db
        subprocess.run(
            [
                "ffmpeg",
                "-y",
                "-v",
                "error",
                "-i",
                str(shaped_wav),
                "-af",
                f"volume={gain_db:.3f}dB,"
                f"afade=t=in:st=0:d={fade_in_s:.4f},"
                f"afade=t=out:st={fade_out_start:.4f}:d={fade_out_s:.4f}",
                "-ac",
                "1",
                "-ar",
                str(SR),
                "-c:a",
                "pcm_s16le",
                "-fflags",
                "+bitexact",
                str(out_path),
            ],
            check=True,
        )

    final_max_db, final_mean_db, final_clipped = _measure_volumedetect(out_path)
    return {
        "duration_s": round(dur_s, 3),
        "bytes": out_path.stat().st_size,
        "max_db": final_max_db,
        "mean_db": final_mean_db,
        "clipped": final_clipped,
    }


def _build_preview(outputs: list[pathlib.Path], preview_path: pathlib.Path) -> None:
    preview_path.parent.mkdir(parents=True, exist_ok=True)
    gap_samples = int(round(SR * PREVIEW_GAP_SEC))
    silence = b"\x00\x00" * gap_samples
    combined = bytearray()

    for idx, wav_path in enumerate(outputs):
        with wave.open(str(wav_path), "rb") as wf:
            if wf.getnchannels() != 1 or wf.getsampwidth() != 2 or wf.getframerate() != SR:
                raise RuntimeError(f"Unexpected WAV format in {wav_path}")
            combined += wf.readframes(wf.getnframes())
        if idx < len(outputs) - 1:
            combined += silence

    with wave.open(str(preview_path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(SR)
        wf.writeframes(bytes(combined))
    preview_path.chmod(0o600)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out-dir", type=pathlib.Path, default=RAW_DIR)
    parser.add_argument("--preview-path", type=pathlib.Path, default=DEFAULT_PREVIEW_PATH)
    args = parser.parse_args()

    if shutil.which("ffmpeg") is None:
        print("ERROR: ffmpeg not found on PATH", file=sys.stderr)
        return 1

    args.out_dir.mkdir(parents=True, exist_ok=True)

    sword_samples = synth_hell_sword_slash()
    shadow_samples = synth_hell_shadow_slash()
    crit_samples = synth_hell_crit_hit()
    magic_samples, magic_sources = synth_hell_magic_spell()

    specs = [
        ("sfx_hell_sword_slash.wav", sword_samples, 0.002, 0.035, "pure DSP steel greatsword"),
        ("sfx_hell_shadow_slash.wav", shadow_samples, 0.0015, 0.030, "pure DSP twin shadow blades"),
        ("sfx_hell_crit_hit.wav", crit_samples, 0.0015, 0.045, "pure DSP steel-on-armor crit"),
        ("sfx_hell_magic_spell.wav", magic_samples, 0.005, 0.085, f"blend ({', '.join(magic_sources)})"),
    ]

    generated_paths: list[pathlib.Path] = []
    for filename, samples, fi, fo, desc in specs:
        out_path = args.out_dir / filename
        stats = _master_with_ffmpeg(samples, out_path, fi, fo)
        generated_paths.append(out_path)
        print(
            f"[OK] {filename:28s} dur={stats['duration_s']:.3f}s "
            f"size={stats['bytes'] / 1024:.1f}KB max={stats['max_db']:.1f}dB "
            f"mean={stats['mean_db']:.1f}dB clipped={stats['clipped']} [{desc}]"
        )

    _build_preview(generated_paths, args.preview_path)
    p_max, p_mean, p_clip = _measure_volumedetect(args.preview_path)
    print(
        f"[PREVIEW] {args.preview_path} size={args.preview_path.stat().st_size / 1024:.1f}KB "
        f"max={p_max:.1f}dB mean={p_mean:.1f}dB clipped={p_clip}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
