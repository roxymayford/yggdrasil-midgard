#!/usr/bin/env python3
"""
Deterministic Helton Yan Pixel Combat SFX selector, converter, and QA verifier.

Inspects candidate WAV takes in:
  art/tmp/gdrive_asset_game/extracted/Helton Yan's Pixel Combat - Single Files/
using ffprobe + ffmpeg (volumedetect, silenceremove, lowpass sub-bass analysis),
selects the punchiest, cleanest, non-clipping take for each of the 17 Boss &
Battle SFX slots, trims dead silence, caps duration cleanly with anti-click
fades, normalizes peak to -1.5 dBFS, and exports 22050 Hz mono pcm_s16le WAVs
into app/src/main/res/raw/.
"""

from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor
import dataclasses
import math
import pathlib
import re
import struct
import subprocess
import sys
import wave
from typing import Callable

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
DEFAULT_SRC_DIR = (
    REPO_ROOT
    / "art"
    / "tmp"
    / "gdrive_asset_game"
    / "extracted"
    / "Helton Yan's Pixel Combat - Single Files"
)
DEFAULT_OUT_DIR = REPO_ROOT / "app" / "src" / "main" / "res" / "raw"

TARGET_SR = 22050
TARGET_CHANNELS = 1
TARGET_PEAK_DBFS = -1.5
SILENCE_FILTER = (
    "silenceremove=start_periods=1:start_threshold=-45dB:"
    "stop_periods=-1:stop_duration=0.12:stop_threshold=-45dB"
)
FADE_IN_SEC = 0.002
MIN_OUT_BYTES = 8 * 1024
MAX_OUT_BYTES = 180 * 1024
MIN_VERIFY_PEAK_DBFS = -10.0
MAX_VERIFY_PEAK_DBFS = -1.0
MAX_DC_OFFSET_PCT = 0.5
MAX_EDGE_AMP = 0.015


@dataclasses.dataclass(frozen=True)
class CandidateMetrics:
    filename: str
    path: pathlib.Path
    prefix: str
    raw_duration_s: float
    trimmed_duration_s: float
    raw_max_db: float
    trimmed_max_db: float
    trimmed_mean_db: float
    window_rms_db: float
    sub200_ratio: float
    energy_in_cap_ratio: float
    peak_offset_s: float
    clipped_samples: int


@dataclasses.dataclass(frozen=True)
class SfxSlot:
    output_name: str
    category: str
    prefixes: tuple[str, ...]
    max_duration_s: float
    min_trimmed_s: float = 0.20
    max_trimmed_s: float | None = None
    prefer_deep_long: bool = False
    prefer_early_attack: bool = True


SFX_SLOTS: tuple[SfxSlot, ...] = (
    # Boss Mitos & Saga (7)
    SfxSlot(
        output_name="sfx_boss_emerge.wav",
        category="boss_long",
        prefixes=("DSGNImpt_EXPLOSION-Eruption",),
        max_duration_s=2.80,
    ),
    SfxSlot(
        output_name="sfx_boss_saga_roar.wav",
        category="boss_long",
        prefixes=(
            "DSGNImpt_EXPLOSION-Nova Whiplash",
            "DSGNImpt_EXPLOSION-Mecha Engine Blast",
        ),
        max_duration_s=2.80,
        min_trimmed_s=1.20,
        max_trimmed_s=2.60,
        prefer_deep_long=True,
    ),
    SfxSlot(
        output_name="sfx_boss_bite.wav",
        category="boss_skill",
        prefixes=("DSGNImpt_EXPLOSION-Cruncher",),
        max_duration_s=1.20,
    ),
    SfxSlot(
        output_name="sfx_boss_splash.wav",
        category="boss_skill",
        prefixes=("DSGNMisc_SKILL RELEASE-Wet Splash",),
        max_duration_s=1.20,
    ),
    SfxSlot(
        output_name="sfx_boss_surge.wav",
        category="boss_skill",
        prefixes=(
            "DSGNImpt_EXPLOSION-Voltaic Blast",
            "DSGNMisc_PROJECTILE-Water Bolt",
        ),
        max_duration_s=1.20,
    ),
    SfxSlot(
        output_name="sfx_boss_catch.wav",
        category="boss_skill",
        prefixes=("DSGNMisc_SKILL IMPACT-Dramatic Finish",),
        max_duration_s=1.20,
    ),
    SfxSlot(
        output_name="sfx_god_chime.wav",
        category="chime",
        prefixes=(
            "DSGNTonl_SKILL IMPACT-Glistening Shimmers",
            "MAGAngl_BUFF-Shimmering Winds",
        ),
        max_duration_s=1.20,
    ),
    # Battle SFX (10)
    SfxSlot(
        output_name="sfx_hell_sword_slash.wav",
        category="slash",
        prefixes=("DSGNMisc_MELEE-Sword Slash",),
        max_duration_s=0.55,
    ),
    SfxSlot(
        output_name="sfx_hell_shadow_slash.wav",
        category="slash",
        prefixes=(
            "DSGNMisc_MELEE-Bit Sword",
            "DSGNMisc_SKILL RELEASE-Flying Blades",
        ),
        max_duration_s=0.55,
    ),
    SfxSlot(
        output_name="sfx_hell_crit_hit.wav",
        category="hit",
        prefixes=(
            "DSGNMisc_SKILL IMPACT-Critical Strike",
            "DSGNTonl_MELEE-Sword Critical",
        ),
        max_duration_s=0.55,
    ),
    SfxSlot(
        output_name="sfx_hell_dash.wav",
        category="dash",
        prefixes=("WHSH_MOVEMENT-Wind Sweep Swish",),
        max_duration_s=0.55,
        prefer_early_attack=False,
    ),
    SfxSlot(
        output_name="sfx_hell_flame_skill.wav",
        category="skill",
        prefixes=(
            "DSGNImpt_EXPLOSION-Flare Nova",
            "MAGSpel_CAST-Appear Firewall",
        ),
        max_duration_s=1.20,
    ),
    SfxSlot(
        output_name="sfx_hell_void_skill.wav",
        category="skill",
        prefixes=("DSGNTonl_SKILL RELEASE-Dark Energy Sphere",),
        max_duration_s=1.20,
    ),
    SfxSlot(
        output_name="sfx_hell_ult_impact.wav",
        category="ult",
        prefixes=("DSGNImpt_EXPLOSION-Magisplosion",),
        max_duration_s=1.20,
    ),
    SfxSlot(
        output_name="sfx_hell_morph.wav",
        category="skill",
        prefixes=("DSGNTonl_SKILL RELEASE-Transformizer",),
        max_duration_s=1.20,
    ),
    SfxSlot(
        output_name="sfx_hell_boss_slam.wav",
        category="boss_impact",
        prefixes=("DSGNImpt_EXPLOSION-Bass Hit",),
        max_duration_s=1.20,
    ),
    SfxSlot(
        output_name="sfx_hell_hero_hurt.wav",
        category="hit",
        prefixes=("FGHTImpt_HIT-Strong Smack",),
        max_duration_s=0.55,
    ),
)


def _run_cmd(cmd: list[str]) -> subprocess.CompletedProcess[bytes]:
    return subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)


def _parse_volumedetect(stderr_text: str) -> tuple[int, float, float, int]:
    n_matches = re.findall(r"n_samples:\s*(\d+)", stderr_text)
    max_matches = re.findall(r"max_volume:\s*([-\d.]+)\s*dB", stderr_text)
    mean_matches = re.findall(r"mean_volume:\s*([-\d.]+)\s*dB", stderr_text)
    clip_match = re.search(r"histogram_0db:\s*(\d+)", stderr_text)
    n_samples = int(n_matches[-1]) if n_matches else 0
    max_db = float(max_matches[-1]) if max_matches else -99.0
    mean_db = float(mean_matches[-1]) if mean_matches else -99.0
    clipped = int(clip_match.group(1)) if clip_match else 0
    return n_samples, max_db, mean_db, clipped


def inspect_candidate(path: pathlib.Path, prefix: str, max_duration_s: float) -> CandidateMetrics:
    probe_out = _run_cmd(
        [
            "ffprobe",
            "-v",
            "error",
            "-show_entries",
            "format=duration",
            "-of",
            "default=noprint_wrappers=1:nokey=1",
            str(path),
        ]
    ).stdout.decode("utf-8").strip()
    raw_duration_s = float(probe_out)

    # Raw volumedetect (with -vn to ignore embedded album cover art)
    raw_vd = subprocess.run(
        ["ffmpeg", "-hide_banner", "-vn", "-i", str(path), "-af", "volumedetect", "-f", "null", "-"],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        check=True,
    ).stderr
    _, raw_max_db, _, raw_clipped = _parse_volumedetect(raw_vd)

    # Trimmed mono 22050 Hz PCM stream in memory for exact envelope/spectral audit
    pcm_bytes = _run_cmd(
        [
            "ffmpeg",
            "-v",
            "error",
            "-vn",
            "-i",
            str(path),
            "-af",
            SILENCE_FILTER,
            "-ar",
            str(TARGET_SR),
            "-ac",
            str(TARGET_CHANNELS),
            "-f",
            "s16le",
            "-",
        ]
    ).stdout
    samples = struct.unpack(f"<{len(pcm_bytes) // 2}h", pcm_bytes)
    n = len(samples)
    trimmed_duration_s = n / TARGET_SR

    if n == 0:
        return CandidateMetrics(
            filename=path.name,
            path=path,
            prefix=prefix,
            raw_duration_s=raw_duration_s,
            trimmed_duration_s=0.0,
            raw_max_db=raw_max_db,
            trimmed_max_db=-99.0,
            trimmed_mean_db=-99.0,
            window_rms_db=-99.0,
            sub200_ratio=0.0,
            energy_in_cap_ratio=0.0,
            peak_offset_s=0.0,
            clipped_samples=raw_clipped,
        )

    abs_vals = [abs(x) for x in samples]
    pk = max(abs_vals)
    peak_offset_s = abs_vals.index(pk) / TARGET_SR
    trimmed_max_db = 20.0 * math.log10(max(1e-9, pk / 32768.0))
    trim_clipped = max(raw_clipped, sum(1 for v in samples if v >= 32767 or v <= -32768))

    tot_sq = sum((x / 32768.0) ** 2 for x in samples)
    trimmed_mean_db = 20.0 * math.log10(max(1e-9, math.sqrt(tot_sq / n)))

    cap_n = min(n, max(1, int(round(max_duration_s * TARGET_SR))))
    cap_sq = sum((x / 32768.0) ** 2 for x in samples[:cap_n])
    window_rms_db = 20.0 * math.log10(max(1e-9, math.sqrt(cap_sq / cap_n)))
    energy_in_cap_ratio = cap_sq / max(1e-12, tot_sq)

    # First-order 200 Hz lowpass ratio for bass depth measurement
    alpha = (2.0 * math.pi * 200.0) / (TARGET_SR + 2.0 * math.pi * 200.0)
    lp = 0.0
    lp_sq = 0.0
    for x in samples[:cap_n]:
        xf = x / 32768.0
        lp += alpha * (xf - lp)
        lp_sq += lp * lp
    sub200_ratio = lp_sq / max(1e-12, cap_sq)

    return CandidateMetrics(
        filename=path.name,
        path=path,
        prefix=prefix,
        raw_duration_s=raw_duration_s,
        trimmed_duration_s=trimmed_duration_s,
        raw_max_db=raw_max_db,
        trimmed_max_db=trimmed_max_db,
        trimmed_mean_db=trimmed_mean_db,
        window_rms_db=window_rms_db,
        sub200_ratio=sub200_ratio,
        energy_in_cap_ratio=energy_in_cap_ratio,
        peak_offset_s=peak_offset_s,
        clipped_samples=trim_clipped,
    )


def score_candidate(slot: SfxSlot, m: CandidateMetrics) -> float:
    if m.trimmed_duration_s < slot.min_trimmed_s:
        return -1e6
    if slot.max_trimmed_s is not None and m.trimmed_duration_s > slot.max_trimmed_s:
        return -1e6
    if m.clipped_samples > 0 or m.raw_max_db >= -0.1 or m.trimmed_max_db < -25.0:
        return -1e6

    if slot.prefer_deep_long:
        # Boss saga roar: prioritize deep sub-bass body, long 1.2s-2.6s presence, and clean punch
        return (
            m.sub200_ratio * 40.0
            + m.trimmed_duration_s * 3.0
            + m.window_rms_db * 0.4
            + m.trimmed_max_db * 0.3
        )

    # General combat/boss punchiness score:
    # - post-normalization loudness inside the duration cap (since output peak is normalized to -1.5 dBFS)
    # - high raw SNR / peak headroom without clipping
    # - most of the take's energy fits naturally inside max_duration_s (avoids abrupt mid-tail chop)
    # - crisp early attack when expected, and mild preference for primary prefix
    norm_win_rms = TARGET_PEAK_DBFS + (m.window_rms_db - m.trimmed_max_db)
    attack_bonus = 0.0
    if slot.prefer_early_attack:
        if 0.005 <= m.peak_offset_s <= slot.max_duration_s * 0.28:
            attack_bonus = 2.0
        elif m.peak_offset_s > slot.max_duration_s * 0.50:
            attack_bonus = -6.0
    prefix_bonus = 4.0 if m.prefix == slot.prefixes[0] else 0.0
    tail_fit_bonus = m.energy_in_cap_ratio * 20.0
    return (
        norm_win_rms * 1.1
        + m.trimmed_max_db * 0.35
        + tail_fit_bonus
        + attack_bonus
        + prefix_bonus
    )


def select_best_take(slot: SfxSlot, src_dir: pathlib.Path) -> tuple[CandidateMetrics, list[CandidateMetrics]]:
    jobs: list[tuple[pathlib.Path, str]] = []
    for prefix in slot.prefixes:
        for wav_path in sorted(src_dir.glob(f"{prefix}_HY_PC-*.wav")):
            jobs.append((wav_path, prefix))

    if not jobs:
        raise FileNotFoundError(f"No candidate WAVs found for {slot.output_name}: {slot.prefixes}")

    with ThreadPoolExecutor(max_workers=4) as pool:
        candidates = list(
            pool.map(lambda item: inspect_candidate(item[0], item[1], slot.max_duration_s), jobs)
        )

    ranked = sorted(candidates, key=lambda c: (score_candidate(slot, c), c.filename), reverse=True)
    best = ranked[0]
    if score_candidate(slot, best) <= -1e5:
        raise RuntimeError(f"All candidates failed cleanliness/duration filters for {slot.output_name}")
    return best, ranked


def build_filter_chain(trimmed_duration_s: float, max_duration_s: float) -> str:
    effective_dur = min(trimmed_duration_s, max_duration_s)
    fade_out_d = 0.12 if trimmed_duration_s > max_duration_s + 0.05 else 0.03
    fade_out_d = min(fade_out_d, max(0.015, effective_dur * 0.20))
    fade_out_st = max(0.0, effective_dur - fade_out_d)
    filters = [
        SILENCE_FILTER,
        f"atrim=0:{max_duration_s:.4f}",
        f"afade=t=in:ss=0:d={FADE_IN_SEC:.4f}",
        f"afade=t=out:st={fade_out_st:.4f}:d={fade_out_d:.4f}",
        "pan=mono|c0<c0+c1",
        f"aresample={TARGET_SR}",
        "aformat=sample_fmts=flt",
    ]
    return ",".join(filters)


def convert_take(
    slot: SfxSlot,
    selected: CandidateMetrics,
    out_dir: pathlib.Path,
) -> dict[str, object]:
    out_path = out_dir / slot.output_name
    base_af = build_filter_chain(selected.trimmed_duration_s, slot.max_duration_s)

    # Pass 1: measure exact peak after silence trim + duration cap + fades + 22050Hz mono resample
    pass1 = subprocess.run(
        [
            "ffmpeg",
            "-hide_banner",
            "-vn",
            "-i",
            str(selected.path),
            "-af",
            f"{base_af},volumedetect",
            "-f",
            "null",
            "-",
        ],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        check=True,
    ).stderr
    _, pass1_max_db, _, _ = _parse_volumedetect(pass1)
    gain_db = TARGET_PEAK_DBFS - pass1_max_db

    # Pass 2: apply exact peak normalization and write clean 22050 Hz mono pcm_s16le WAV
    subprocess.run(
        [
            "ffmpeg",
            "-v",
            "error",
            "-y",
            "-vn",
            "-i",
            str(selected.path),
            "-map_metadata",
            "-1",
            "-af",
            f"{base_af},volume={gain_db:.4f}dB",
            "-c:a",
            "pcm_s16le",
            "-ar",
            str(TARGET_SR),
            "-ac",
            str(TARGET_CHANNELS),
            "-f",
            "wav",
            str(out_path),
        ],
        check=True,
    )
    return verify_output_wav(slot, out_path, selected.filename)


def verify_output_wav(
    slot: SfxSlot,
    out_path: pathlib.Path,
    source_filename: str = "-",
) -> dict[str, object]:
    problems: list[str] = []
    if not out_path.is_file():
        raise FileNotFoundError(f"Missing output WAV: {out_path}")

    raw_header = out_path.read_bytes()[:12]
    if raw_header[:4] != b"RIFF" or raw_header[8:12] != b"WAVE":
        problems.append("invalid RIFF/WAVE header")

    size_bytes = out_path.stat().st_size
    if not (MIN_OUT_BYTES <= size_bytes <= MAX_OUT_BYTES):
        problems.append(f"size {size_bytes} bytes outside [{MIN_OUT_BYTES}, {MAX_OUT_BYTES}]")

    with wave.open(str(out_path), "rb") as wf:
        channels = wf.getnchannels()
        sampwidth = wf.getsampwidth()
        sample_rate = wf.getframerate()
        nframes = wf.getnframes()
        raw = wf.readframes(nframes)

    if channels != TARGET_CHANNELS:
        problems.append(f"channels={channels}, expected {TARGET_CHANNELS}")
    if sampwidth != 2:
        problems.append(f"bit_depth={sampwidth * 8}, expected 16")
    if sample_rate != TARGET_SR:
        problems.append(f"sample_rate={sample_rate}, expected {TARGET_SR}")
    if nframes == 0:
        problems.append("empty WAV")

    duration_s = nframes / float(sample_rate or TARGET_SR)
    if duration_s > slot.max_duration_s + 0.005:
        problems.append(f"duration {duration_s:.3f}s exceeds cap {slot.max_duration_s:.2f}s")

    pcm = struct.unpack(f"<{nframes}h", raw) if nframes > 0 else ()
    clipped = sum(1 for v in pcm if v >= 32767 or v <= -32768)
    norm = [v / 32768.0 for v in pcm]
    peak = max((abs(x) for x in norm), default=0.0)
    rms = math.sqrt(sum(x * x for x in norm) / max(1, nframes))
    dc_pct = abs(sum(norm) / max(1, nframes)) * 100.0
    peak_dbfs = 20.0 * math.log10(max(1e-9, peak))
    rms_dbfs = 20.0 * math.log10(max(1e-9, rms))
    edge_start = abs(norm[0]) if norm else 0.0
    edge_end = abs(norm[-1]) if norm else 0.0

    # Also cross-check with ffmpeg volumedetect
    vd_err = subprocess.run(
        ["ffmpeg", "-hide_banner", "-i", str(out_path), "-af", "volumedetect", "-f", "null", "-"],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        check=True,
    ).stderr
    _, ff_max_db, _, ff_clipped = _parse_volumedetect(vd_err)

    if clipped > 0 or ff_clipped > 0:
        problems.append(f"clipped samples detected (wave={clipped}, ffmpeg={ff_clipped})")
    if not (MIN_VERIFY_PEAK_DBFS < ff_max_db <= MAX_VERIFY_PEAK_DBFS):
        problems.append(f"ffmpeg max_volume {ff_max_db:.1f} dB outside (-10.0, -1.0]")
    if dc_pct > MAX_DC_OFFSET_PCT:
        problems.append(f"DC offset {dc_pct:.4f}% exceeds {MAX_DC_OFFSET_PCT}%")
    if edge_start > MAX_EDGE_AMP or edge_end > MAX_EDGE_AMP:
        problems.append(f"boundary click start={edge_start:.4f} end={edge_end:.4f}")

    return {
        "output": out_path.name,
        "source": source_filename,
        "duration_s": round(duration_s, 3),
        "peak_dbfs": round(peak_dbfs, 2),
        "ffmpeg_max_db": round(ff_max_db, 1),
        "rms_dbfs": round(rms_dbfs, 2),
        "bytes": size_bytes,
        "sample_rate": sample_rate,
        "channels": channels,
        "problems": problems,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--src-dir", type=pathlib.Path, default=DEFAULT_SRC_DIR)
    parser.add_argument("--out-dir", type=pathlib.Path, default=DEFAULT_OUT_DIR)
    parser.add_argument("--dry-run", action="store_true", help="Inspect and rank takes without writing WAVs")
    parser.add_argument("--verify-only", action="store_true", help="Verify existing output WAVs only")
    args = parser.parse_args(argv)

    if args.verify_only:
        failed = False
        for slot in SFX_SLOTS:
            rep = verify_output_wav(slot, args.out_dir / slot.output_name)
            status = "PASS" if not rep["problems"] else "FAIL"
            print(
                f"[{status}] {rep['output']:26s} dur={rep['duration_s']:.3f}s "
                f"peak={rep['peak_dbfs']:.2f}dBFS (ff={rep['ffmpeg_max_db']:.1f}dB) "
                f"rms={rep['rms_dbfs']:.2f}dBFS bytes={rep['bytes']} {rep['problems'] or ''}"
            )
            if rep["problems"]:
                failed = True
        return 1 if failed else 0

    if not args.src_dir.is_dir():
        print(f"ERROR: Source directory not found: {args.src_dir}", file=sys.stderr)
        return 2
    args.out_dir.mkdir(parents=True, exist_ok=True)

    failed = False
    for slot in SFX_SLOTS:
        best, ranked = select_best_take(slot, args.src_dir)
        if args.dry_run:
            print(
                f"[SELECT] {slot.output_name:26s} <- {best.filename:48s} "
                f"trim={best.trimmed_duration_s:.3f}s raw_pk={best.trimmed_max_db:.1f}dB "
                f"win_rms={best.window_rms_db:.1f}dB cap_fit={best.energy_in_cap_ratio*100:.0f}% "
                f"sub200={best.sub200_ratio*100:.0f}%"
            )
            continue

        rep = convert_take(slot, best, args.out_dir)
        status = "PASS" if not rep["problems"] else "FAIL"
        print(
            f"[{status}] {rep['output']:26s} <- {rep['source']:48s} "
            f"dur={rep['duration_s']:.3f}s peak={rep['peak_dbfs']:.2f}dBFS "
            f"ff_max={rep['ffmpeg_max_db']:.1f}dB rms={rep['rms_dbfs']:.2f}dBFS "
            f"bytes={rep['bytes']} {rep['problems'] or ''}"
        )
        if rep["problems"]:
            failed = True

    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
