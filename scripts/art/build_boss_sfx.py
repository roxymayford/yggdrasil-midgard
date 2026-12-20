#!/usr/bin/env python3
"""Pipeline audio sinematik Boss Danau & God Rod (7 file WAV 22050 Hz 16-bit PCM mono)
memadukan 2 sampel AAA milik pengguna (`0175.mp3` roar kaiju & `5e9a.mp3` chime kemenangan)
dengan sintesis DSP fisik air/gigitan/amukan + `ffmpeg` EQ, pitch-sculpting, & abyss reverb:

1. `sfx_boss_emerge.wav`     : Auman Boss MITOS (roar `0175.mp3` + letupan air laut dalam)
2. `sfx_boss_saga_roar.wav`  : Auman Kolosal Boss SAGA (roar `0175.mp3` lebih berat 0.78x + gema jurang + gempa air)
3. `sfx_boss_bite.wav`       : Gigitan rahang monster menyambar umpan (crunch + gulp + sub-thump air)
4. `sfx_boss_splash.wav`     : Tepukan ekor / tentakel kolosal menghantam air danau (slap + ombak besar + buih)
5. `sfx_boss_surge.wav`      : Pekikan amukan cepat SURGE (potongan puncak roar + geraman FM + air mendidih)
6. `sfx_boss_catch.wav`      : Fanfare tangkapan legendaris (`5e9a.mp3` + kilau harmonik hangat)
7. `sfx_god_chime.wav`       : Denting surgawi God Rod (`5e9a.mp3` + harpa Lydian surgawi + reverb katedral)
"""

from __future__ import annotations

import math
import os
import random
import shutil
import struct
import subprocess
import tempfile
import wave
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RAW_DIR = ROOT / "app" / "src" / "main" / "res" / "raw"
OUTBOX = Path("/home/ubuntu/roxterm-outbox/yggdrasil")
INBOX_ROAR = Path("/home/ubuntu/roxterm-inbox/yggdrasil/2026-12-20/20261220-091332_0175.mp3")
INBOX_CHIME = Path("/home/ubuntu/roxterm-inbox/yggdrasil/2026-12-20/20261220-091541_5e9a.mp3")
SR = 22050


def run_ffmpeg(args: list[str]) -> None:
    cmd = ["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", *args]
    subprocess.run(cmd, check=True)


def write_wav_float(path: Path, samples: list[float], peak_target: float = 0.92) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    peak = max((abs(s) for s in samples), default=1.0)
    scale = peak_target / max(peak, 1e-6)
    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(SR)
        buf = bytearray()
        for s in samples:
            v = max(-1.0, min(1.0, s * scale))
            buf.extend(struct.pack("<h", int(round(v * 32767.0))))
        wf.writeframes(bytes(buf))


def read_wav_float(path: Path) -> list[float]:
    with wave.open(str(path), "rb") as wf:
        assert wf.getnchannels() == 1 and wf.getsampwidth() == 2
        raw = wf.readframes(wf.getnframes())
    n = len(raw) // 2
    vals = struct.unpack(f"<{n}h", raw)
    return [v / 32768.0 for v in vals]


def mix_tracks(tracks: list[tuple[list[float], float, int]]) -> list[float]:
    """Mixes list of (samples, gain, offset_samples) into one normalized track."""
    total_len = max((off + len(s) for s, _, off in tracks), default=1)
    out = [0.0] * total_len
    for s, gain, off in tracks:
        for i, v in enumerate(s):
            out[off + i] += v * gain
    return out


def synth_water_eruption(duration_sec: float, heavy: bool = True, seed: int = 7001) -> list[float]:
    """Synthesizes realistic heavy ocean slap + tidal crash + bubbling foam tail."""
    rng = random.Random(seed)
    n = int(SR * duration_sec)
    out = [0.0] * n
    lp1 = lp2 = hp_prev = 0.0
    ph_thump = 0.0
    ph_bub = [0.0] * 5
    bub_f = [210.0, 310.0, 440.0, 580.0, 740.0]
    for i in range(n):
        t = i / SR
        # 1. Heavy slap / impact sub-thump (120Hz -> 34Hz fast drop)
        f_th = (115.0 if heavy else 150.0) * math.exp(-t * 14.0) + (34.0 if heavy else 46.0)
        ph_thump += f_th / SR
        thump_env = min(1.0, t / 0.006) * math.exp(-t * (5.5 if heavy else 8.5))
        thump = math.sin(2.0 * math.pi * ph_thump) * thump_env * (0.95 if heavy else 0.72)

        # 2. Sharp water-surface slap transient (first 45ms band-shaped noise)
        white = rng.uniform(-1.0, 1.0)
        hp = white - hp_prev * 0.65
        hp_prev = white
        slap_env = min(1.0, t / 0.003) * math.exp(-t * 28.0)
        slap = hp * slap_env * 0.85

        # 3. Crashing wave body (two-pole lowpass noise sweeping downward)
        alpha = 0.05 + 0.24 * math.exp(-t * 2.2)
        lp1 = lp1 * (1.0 - alpha) + white * alpha
        lp2 = lp2 * (1.0 - alpha * 0.7) + lp1 * (alpha * 0.7)
        crash_env = min(1.0, t / 0.03) * math.exp(-max(0.0, t - 0.10) * (2.3 if heavy else 3.4))
        crash = lp2 * crash_env * 1.65

        # 4. Turbulent rising water bubbles / foam hiss in tail
        bub = 0.0
        if t > 0.06:
            lt = t - 0.06
            b_env = math.exp(-lt * 2.8) * 0.12
            for bi in range(5):
                # Rising pitch micro-bubbles
                cycle = (lt * (6.5 + bi * 1.9) + bi * 0.37) % 1.0
                f_b = bub_f[bi] * (0.75 + 0.85 * cycle)
                ph_bub[bi] += f_b / SR
                bub += math.sin(2.0 * math.pi * ph_bub[bi]) * (1.0 - cycle) * b_env

        out[i] = thump + slap + crash + bub
    return out


def synth_boss_bite_jaw(seed: int = 7002) -> list[float]:
    """0.85s: Visceral colossal jaw-snap crunch + wet bait gulp + dark underwater bass thump!"""
    rng = random.Random(seed)
    n = int(SR * 0.85)
    out = [0.0] * n
    ph_sub = 0.0
    ph_gulp = 0.0
    lp = 0.0
    for i in range(n):
        t = i / SR
        # Phase A (0..0.14s): Massive underwater lunge whoosh
        white = rng.uniform(-1.0, 1.0)
        lp = lp * 0.84 + white * 0.16
        lunge = lp * min(1.0, t / 0.05) * math.exp(-max(0.0, t - 0.12) * 10.0) * 0.85

        # Phase B (0.09..0.24s): Sharp bone/jaw CHOMP snap + heavy crunch
        chomp = 0.0
        if 0.09 <= t < 0.28:
            lt = t - 0.09
            c_env = min(1.0, lt / 0.002) * math.exp(-lt * 24.0)
            # Layered crunchy woody/metallic bite resonances
            snap_tone = (
                math.sin(2.0 * math.pi * (420.0 * math.exp(-lt * 16.0) + 95.0) * lt) * 0.55
                + math.sin(2.0 * math.pi * (1180.0 * math.exp(-lt * 22.0) + 220.0) * lt) * 0.35
                + white * 0.65
            )
            chomp = math.tanh(snap_tone * 2.2) * c_env * 1.15

        # Phase C (0.10..0.75s): Deep gulping sub-bass drop + wet water pull-down
        f_sub = 135.0 * math.exp(-max(0.0, t - 0.09) * 8.5) + 38.0
        ph_sub += f_sub / SR
        sub_env = (min(1.0, max(0.0, t - 0.08) / 0.01) * math.exp(-max(0.0, t - 0.10) * 4.2)) if t >= 0.08 else 0.0
        sub = math.sin(2.0 * math.pi * ph_sub) * sub_env * 0.92

        # Phase D (0.20..0.60s): Underwater downward gulp bubble resonance
        gulp = 0.0
        if t >= 0.18:
            lt = t - 0.18
            f_g = 110.0 + 180.0 * math.exp(-lt * 7.0)
            ph_gulp += f_g / SR
            gulp = math.sin(2.0 * math.pi * ph_gulp) * math.exp(-lt * 6.5) * 0.32

        out[i] = lunge + chomp + sub + gulp
    return out


def synth_celestial_harp(duration_sec: float = 1.15) -> list[float]:
    """Luminous Lydian celestial harp cascade for layering with user's AAA chime."""
    n = int(SR * duration_sec)
    out = [0.0] * n
    notes = [
        (0.00, 523.25),
        (0.045, 659.25),
        (0.090, 783.99),
        (0.135, 987.77),
        (0.180, 1174.66),
        (0.225, 1479.98),
        (0.270, 1567.98),
        (0.320, 2093.00),
    ]
    ph = [0.0] * len(notes)
    for i in range(n):
        t = i / SR
        s = 0.0
        for idx, (t0, freq) in enumerate(notes):
            if t >= t0:
                lt = t - t0
                env = min(1.0, lt / 0.005) * math.exp(-lt * 4.1)
                ph[idx] += freq / SR
                s += (
                    0.65 * math.sin(2.0 * math.pi * ph[idx])
                    + 0.25 * math.sin(2.0 * math.pi * ph[idx] * 2.0)
                    + 0.10 * math.sin(2.0 * math.pi * ph[idx] * 3.0)
                ) * env * 0.28
        out[i] = s
    return out


def synth_surge_growl(duration_sec: float = 0.90, seed: int = 7003) -> list[float]:
    """Aggressive FM monster growl + boiling water spray to fuse with roar attack."""
    rng = random.Random(seed)
    n = int(SR * duration_sec)
    out = [0.0] * n
    ph_c = ph_m = 0.0
    lp = 0.0
    for i in range(n):
        t = i / SR
        f_c = 138.0 * (0.45 ** (t / duration_sec)) + 16.0 * math.sin(2.0 * math.pi * 22.0 * t)
        f_m = 36.0 + 18.0 * (1.0 - t / duration_sec)
        ph_c += f_c / SR
        ph_m += f_m / SR
        fm = math.tanh(2.1 * math.sin(2.0 * math.pi * ph_c + 2.8 * math.sin(2.0 * math.pi * ph_m)))
        env = min(1.0, t / 0.018) * math.exp(-max(0.0, t - 0.25) * 3.6)
        lp = lp * 0.72 + rng.uniform(-1.0, 1.0) * 0.28
        out[i] = fm * env * 0.65 + lp * env * 0.35
    return out


def ffmpeg_polish(src: Path, dst: Path, af: str) -> None:
    run_ffmpeg(["-i", str(src), "-ac", "1", "-ar", str(SR), "-af", af, "-sample_fmt", "s16", str(dst)])


def main() -> None:
    RAW_DIR.mkdir(parents=True, exist_ok=True)
    OUTBOX.mkdir(parents=True, exist_ok=True)
    os.chmod(OUTBOX, 0o700)

    with tempfile.TemporaryDirectory(prefix="ygg_boss_sfx_") as tmp:
        td = Path(tmp)
        has_roar = INBOX_ROAR.is_file()
        has_chime = INBOX_CHIME.is_file()

        # Decode user's 2 AAA MP3s to clean 22050Hz mono PCM if present
        roar_base: list[float] = []
        chime_base: list[float] = []
        if has_roar:
            roar_wav = td / "roar_raw.wav"
            run_ffmpeg(["-i", str(INBOX_ROAR), "-ac", "1", "-ar", str(SR), "-t", "2.6", "-sample_fmt", "s16", str(roar_wav)])
            roar_base = read_wav_float(roar_wav)
        if has_chime:
            chime_wav = td / "chime_raw.wav"
            run_ffmpeg(["-i", str(INBOX_CHIME), "-ac", "1", "-ar", str(SR), "-t", "2.0", "-sample_fmt", "s16", str(chime_wav)])
            chime_base = read_wav_float(chime_wav)

        # 1. sfx_boss_emerge.wav (MYTHIC Boss Emerge: AAA Kaiju Roar + Heavy Tidal Eruption!)
        splash_big = synth_water_eruption(1.35, heavy=True, seed=7101)
        emerge_raw = td / "emerge_raw.wav"
        if roar_base:
            mixed = mix_tracks([(splash_big, 0.72, 0), (roar_base, 1.05, int(SR * 0.08))])
        else:
            mixed = mix_tracks([(splash_big, 0.9, 0), (synth_surge_growl(1.6), 1.0, 0)])
        write_wav_float(emerge_raw, mixed)
        ffmpeg_polish(
            emerge_raw,
            RAW_DIR / "sfx_boss_emerge.wav",
            "equalizer=f=65:width_type=h:width=60:g=5,aecho=0.8:0.7:55|110:0.28|0.16,afade=t=out:st=2.05:d=0.55,alimiter=limit=0.95",
        )

        # 2. sfx_boss_saga_roar.wav (SAGA Colossal Titan Roar: deeper 0.76x pitch roar + abyss cavern echo + tidal wave!)
        saga_raw = td / "saga_raw.wav"
        if has_roar:
            roar_deep = td / "roar_deep.wav"
            # Pitch down cleanly using asetrate + aresample for authentic colossal kaiju resonance!
            run_ffmpeg([
                "-i", str(INBOX_ROAR),
                "-ac", "1",
                "-af", f"atrim=0:2.6,asetrate={int(SR * 0.76)},aresample={SR},equalizer=f=55:width_type=h:width=50:g=7",
                "-t", "2.8",
                "-sample_fmt", "s16",
                str(roar_deep),
            ])
            deep_samples = read_wav_float(roar_deep)
            splash_colossal = synth_water_eruption(1.75, heavy=True, seed=7102)
            mixed_saga = mix_tracks([(splash_colossal, 0.85, 0), (deep_samples, 1.15, int(SR * 0.05))])
        else:
            mixed_saga = mix_tracks([(synth_water_eruption(1.7, True, 7102), 0.9, 0), (synth_surge_growl(1.9, 7109), 1.0, 0)])
        write_wav_float(saga_raw, mixed_saga)
        ffmpeg_polish(
            saga_raw,
            RAW_DIR / "sfx_boss_saga_roar.wav",
            "aecho=0.85:0.75:75|150|230:0.35|0.22|0.12,afade=t=out:st=2.20:d=0.60,alimiter=limit=0.95",
        )

        # 3. sfx_boss_bite.wav (Boss Bait Chomp: visceral jaw crunch + wet gulp + splash!)
        bite_raw = td / "bite_raw.wav"
        bite_s = synth_boss_bite_jaw(7103)
        bite_splash = synth_water_eruption(0.65, heavy=False, seed=7104)
        write_wav_float(bite_raw, mix_tracks([(bite_s, 1.0, 0), (bite_splash, 0.45, int(SR * 0.08))]))
        ffmpeg_polish(
            bite_raw,
            RAW_DIR / "sfx_boss_bite.wav",
            "equalizer=f=85:width_type=h:width=70:g=5,aecho=0.85:0.65:35:0.20,afade=t=out:st=0.68:d=0.18,alimiter=limit=0.95",
        )

        # 4. sfx_boss_splash.wav (Boss Water Slap / Tail Slam / Tentacle Thrash!)
        splash_raw = td / "splash_raw.wav"
        slap1 = synth_water_eruption(1.15, heavy=True, seed=7105)
        slap2 = synth_water_eruption(0.75, heavy=False, seed=7106)
        write_wav_float(splash_raw, mix_tracks([(slap1, 1.0, 0), (slap2, 0.55, int(SR * 0.18))]))
        ffmpeg_polish(
            splash_raw,
            RAW_DIR / "sfx_boss_splash.wav",
            "equalizer=f=90:width_type=h:width=80:g=4,aecho=0.85:0.68:45|95:0.24|0.12,afade=t=out:st=0.90:d=0.30,alimiter=limit=0.95",
        )

        # 5. sfx_boss_surge.wav (Boss SURGE Rage Snarl: sharp peak slice of roar + FM growl + boiling water!)
        surge_raw = td / "surge_raw.wav"
        growl_s = synth_surge_growl(0.95, seed=7107)
        if has_roar:
            roar_peak = td / "roar_peak.wav"
            run_ffmpeg([
                "-i", str(INBOX_ROAR),
                "-ac", "1",
                "-af", f"atrim=0.45:1.45,asetrate={int(SR * 1.12)},aresample={SR},afade=t=in:st=0:d=0.05,afade=t=out:st=0.62:d=0.26",
                "-sample_fmt", "s16",
                str(roar_peak),
            ])
            peak_s = read_wav_float(roar_peak)
            mixed_surge = mix_tracks([(peak_s, 1.05, 0), (growl_s, 0.55, 0)])
        else:
            mixed_surge = growl_s
        write_wav_float(surge_raw, mixed_surge)
        ffmpeg_polish(
            surge_raw,
            RAW_DIR / "sfx_boss_surge.wav",
            "equalizer=f=110:width_type=h:width=90:g=4,aecho=0.85:0.65:40:0.22,alimiter=limit=0.95",
        )

        # 6. sfx_boss_catch.wav (Legendary Boss Catch Victory: user's crisp AAA chime + warm sparkle!)
        catch_raw = td / "catch_raw.wav"
        harp_warm = synth_celestial_harp(1.30)
        if chime_base:
            mixed_catch = mix_tracks([(chime_base, 1.15, 0), (harp_warm, 0.25, int(SR * 0.04))])
        else:
            mixed_catch = harp_warm
        write_wav_float(catch_raw, mixed_catch)
        ffmpeg_polish(
            catch_raw,
            RAW_DIR / "sfx_boss_catch.wav",
            "aecho=0.88:0.72:50|105:0.22|0.12,afade=t=out:st=1.25:d=0.35,alimiter=limit=0.95",
        )

        # 7. sfx_god_chime.wav (God Rod Celestial Blessing: bright ethereal chime + heavenly Lydian harp!)
        god_raw = td / "god_raw.wav"
        harp_god = synth_celestial_harp(1.15)
        if has_chime:
            chime_hi = td / "chime_hi.wav"
            run_ffmpeg([
                "-i", str(INBOX_CHIME),
                "-ac", "1",
                "-af", f"atrim=0:1.3,asetrate={int(SR * 1.18)},aresample={SR}",
                "-sample_fmt", "s16",
                str(chime_hi),
            ])
            hi_s = read_wav_float(chime_hi)
            mixed_god = mix_tracks([(hi_s, 0.78, 0), (harp_god, 0.65, 0)])
        else:
            mixed_god = harp_god
        write_wav_float(god_raw, mixed_god)
        ffmpeg_polish(
            god_raw,
            RAW_DIR / "sfx_god_chime.wav",
            "aecho=0.88:0.75:60|130:0.30|0.16,afade=t=out:st=0.95:d=0.35,alimiter=limit=0.95",
        )

    all_names = [
        "sfx_boss_bite.wav",
        "sfx_boss_emerge.wav",
        "sfx_boss_saga_roar.wav",
        "sfx_boss_splash.wav",
        "sfx_boss_surge.wav",
        "sfx_boss_catch.wav",
        "sfx_god_chime.wav",
    ]
    combined = bytearray()
    silence = b"\x00\x00" * int(SR * 0.45)
    for idx, name in enumerate(all_names):
        src = RAW_DIR / name
        dst = OUTBOX / name
        shutil.copy2(src, dst)
        os.chmod(dst, 0o600)
        with wave.open(str(src), "rb") as wf:
            dur = wf.getnframes() / float(SR)
            combined.extend(wf.readframes(wf.getnframes()))
        if idx < len(all_names) - 1:
            combined.extend(silence)
        print(f"OK {name:24s} ({src.stat().st_size:6d} bytes, {dur:.2f}s)")

    demo_path = OUTBOX / "sfx_boss_all_preview.wav"
    with wave.open(str(demo_path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(SR)
        wf.writeframes(bytes(combined))
    os.chmod(demo_path, 0o600)
    print(f"OK Outbox full demo -> {demo_path} ({demo_path.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
