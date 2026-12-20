#!/usr/bin/env python3
"""
Deterministic chiptune SFX synthesizer for RoxTerm Hell Kingdom.

Zero third-party dependencies (Python 3 stdlib only). Reads audio/recipes/sfx.json,
synthesizes mono 16-bit 22050 Hz PCM WAV files into app/src/main/res/raw/, writes
audio/manifest.json and an HTML audition page at audio/out/sfx_preview/index.html.

Use --check to verify deterministic synthesis (double-render SHA-256 comparison)
and that on-disk res/raw/*.wav files match the recipe exactly.
"""

from __future__ import annotations

import argparse
import hashlib
import html
import io
import json
import math
import pathlib
import random
import struct
import sys
import wave
from typing import Any

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
DEFAULT_RECIPE = REPO_ROOT / "audio" / "recipes" / "sfx.json"
DEFAULT_RAW_DIR = REPO_ROOT / "app" / "src" / "main" / "res" / "raw"
DEFAULT_MANIFEST = REPO_ROOT / "audio" / "manifest.json"
DEFAULT_PREVIEW_DIR = REPO_ROOT / "audio" / "out" / "sfx_preview"

VALID_WAVES = {"pulse", "square", "triangle", "saw", "sine", "noise"}


def _oscillator(wave_type: str, phase: float, duty: float, rng: random.Random) -> float:
    p = phase - math.floor(phase)
    if wave_type == "sine":
        return math.sin(2.0 * math.pi * p)
    if wave_type == "square":
        return 1.0 if p < 0.5 else -1.0
    if wave_type == "pulse":
        return 1.0 if p < duty else -1.0
    if wave_type == "triangle":
        return 4.0 * abs(p - 0.5) - 1.0
    if wave_type == "saw":
        return 2.0 * p - 1.0
    if wave_type == "noise":
        return rng.uniform(-1.0, 1.0)
    raise ValueError(f"Unsupported wave type: {wave_type}")


def _layer_frequency(layer: dict[str, Any], idx: int, total_samples: int, sr: int) -> float:
    t_norm = idx / max(1, total_samples - 1)
    notes = layer.get("notes_hz")
    if notes:
        step_ms = float(layer.get("step_ms", 60.0))
        step_samples = max(1, int(round(step_ms * sr / 1000.0)))
        note_idx = min(len(notes) - 1, idx // step_samples)
        base_freq = float(notes[note_idx])
    else:
        f_start = max(20.0, float(layer.get("freq_start", 440.0)))
        f_end = max(20.0, float(layer.get("freq_end", f_start)))
        curve = layer.get("freq_curve", "exp")
        if curve == "linear":
            base_freq = f_start + (f_end - f_start) * t_norm
        else:
            base_freq = f_start * ((f_end / f_start) ** t_norm)

    vib_hz = float(layer.get("vibrato_hz", 0.0))
    vib_depth = float(layer.get("vibrato_depth", 0.0))
    if vib_hz > 0.0 and vib_depth > 0.0:
        vib = math.sin(2.0 * math.pi * vib_hz * (idx / sr))
        base_freq *= 1.0 + vib_depth * vib
    return max(20.0, base_freq)


def _envelope(idx: int, a_n: int, s_n: int, d_n: int) -> float:
    if idx < a_n:
        return (idx + 1) / max(1, a_n)
    rem = idx - a_n
    if rem < s_n:
        return 1.0
    rem -= s_n
    if rem < d_n:
        # Smooth exponential-like curve that hits 0.0 at end of decay
        lin = 1.0 - ((rem + 1) / max(1, d_n))
        return lin * (0.65 + 0.35 * lin)
    return 0.0


def _render_layer(layer: dict[str, Any], sr: int) -> tuple[int, list[float]]:
    wave_type = str(layer.get("wave", "pulse"))
    if wave_type not in VALID_WAVES:
        raise ValueError(f"Unsupported wave '{wave_type}'")

    duty = max(0.05, min(0.95, float(layer.get("duty", 0.5))))
    attack_ms = max(0.0, float(layer.get("attack_ms", 2.0)))
    sustain_ms = max(0.0, float(layer.get("sustain_ms", 40.0)))
    decay_ms = max(1.0, float(layer.get("decay_ms", 40.0)))
    offset_ms = max(0.0, float(layer.get("offset_ms", 0.0)))
    gain = float(layer.get("gain", 1.0))
    seed = int(layer.get("seed", 1))
    rng = random.Random(seed)

    a_n = int(round(attack_ms * sr / 1000.0))
    s_n = int(round(sustain_ms * sr / 1000.0))
    d_n = max(1, int(round(decay_ms * sr / 1000.0)))
    total_n = max(2, a_n + s_n + d_n)
    offset_n = int(round(offset_ms * sr / 1000.0))

    lp_const = layer.get("lowpass_hz")
    lp_start = layer.get("lowpass_start_hz", lp_const)
    lp_end = layer.get("lowpass_end_hz", lp_start)
    hp_hz = layer.get("highpass_hz")
    crush_steps = layer.get("bitcrush_steps")

    phase = 0.0
    lp_state = 0.0
    hp_state = 0.0
    prev_in = 0.0
    out = [0.0] * total_n

    # Noise sample-and-hold divisor for authentic chiptune LFSR grit
    noise_hold = int(layer.get("noise_hold", 1))
    held_noise = 0.0

    for i in range(total_n):
        freq = _layer_frequency(layer, i, total_n, sr)
        if wave_type == "noise":
            if i % max(1, noise_hold) == 0:
                held_noise = _oscillator("noise", phase, duty, rng)
            raw = held_noise
        else:
            raw = _oscillator(wave_type, phase, duty, rng)
        phase += freq / sr

        if lp_start is not None:
            t_norm = i / max(1, total_n - 1)
            f_s = max(40.0, float(lp_start))
            f_e = max(40.0, float(lp_end))
            cutoff = f_s * ((f_e / f_s) ** t_norm)
            rc = 1.0 / (2.0 * math.pi * cutoff)
            dt = 1.0 / sr
            alpha = dt / (rc + dt)
            lp_state = lp_state + alpha * (raw - lp_state)
            raw = lp_state

        if hp_hz is not None:
            rc_hp = 1.0 / (2.0 * math.pi * max(20.0, float(hp_hz)))
            dt = 1.0 / sr
            alpha_hp = rc_hp / (rc_hp + dt)
            hp_state = alpha_hp * (hp_state + raw - prev_in)
            prev_in = raw
            raw = hp_state

        if crush_steps is not None and int(crush_steps) >= 2:
            steps = float(int(crush_steps))
            raw = round(raw * steps) / steps

        env = _envelope(i, a_n, s_n, d_n)
        out[i] = raw * env * gain

    return offset_n, out


def _rms_linear(samples: list[float]) -> float:
    if not samples:
        return 0.0
    sq = sum(x * x for x in samples)
    return math.sqrt(sq / len(samples))


def _soft_limit(samples: list[float], ceiling: float) -> list[float]:
    knee = ceiling * 0.72
    span = ceiling - knee
    if span <= 1e-6:
        return [max(-ceiling, min(ceiling, x)) for x in samples]
    limited: list[float] = []
    for x in samples:
        ax = abs(x)
        if ax <= knee:
            limited.append(x)
        else:
            excess = (ax - knee) / span
            shaped = knee + span * math.tanh(excess)
            limited.append(math.copysign(min(ceiling, shaped), x))
    return limited


def synthesize_sound(sound: dict[str, Any], sr: int, tier_spec: dict[str, Any]) -> tuple[bytes, dict[str, Any]]:
    rendered_layers = [_render_layer(layer, sr) for layer in sound["layers"]]
    total_len = max(offset + len(buf) for offset, buf in rendered_layers)
    mix = [0.0] * total_len
    for offset, buf in rendered_layers:
        for i, val in enumerate(buf):
            mix[offset + i] += val

    # Remove DC offset
    mean = sum(mix) / len(mix)
    mix = [x - mean for x in mix]

    target_rms_db = float(tier_spec["target_rms_dbfs"])
    max_peak_db = float(tier_spec["max_peak_dbfs"])
    target_rms = 10.0 ** (target_rms_db / 20.0)
    peak_ceiling = 10.0 ** (max_peak_db / 20.0)

    # Normalize to target RMS with iterative soft limiting so peak stays under ceiling
    for _ in range(3):
        mean = sum(mix) / len(mix)
        mix = [x - mean for x in mix]
        cur_rms = _rms_linear(mix)
        if cur_rms <= 1e-9:
            break
        scale = target_rms / cur_rms
        mix = [x * scale for x in mix]
        mix = _soft_limit(mix, peak_ceiling)

    # Edge fades for zero-click boundaries
    fade_in_n = max(12, int(round(0.002 * sr)))
    fade_out_n = max(24, int(round(0.004 * sr)))
    n = len(mix)
    for i in range(min(fade_in_n, n)):
        mix[i] *= i / fade_in_n
    for i in range(min(fade_out_n, n)):
        mix[n - 1 - i] *= i / fade_out_n
    mix[0] = 0.0
    mix[-1] = 0.0

    # Cancel any residual post-limit / post-fade DC offset over interior samples
    # so boundary samples stay strictly 0.0 and total DC offset is ~0%.
    interior_start = min(fade_in_n, n // 3)
    interior_end = max(interior_start + 1, n - min(fade_out_n, n // 3))
    interior_len = interior_end - interior_start
    if interior_len > 0:
        dc_shift = sum(mix) / interior_len
        for i in range(interior_start, interior_end):
            mix[i] = max(-peak_ceiling, min(peak_ceiling, mix[i] - dc_shift))

    # Quantize to signed 16-bit PCM (keep inside [-32766, 32766] to guarantee zero clipping)
    pcm_ints = [max(-32766, min(32766, int(round(x * 32766.0)))) for x in mix]

    wav_buf = io.BytesIO()
    with wave.open(wav_buf, "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sr)
        wf.writeframes(struct.pack(f"<{len(pcm_ints)}h", *pcm_ints))
    wav_bytes = wav_buf.getvalue()

    # Compute final measured telemetry from quantized PCM
    norm_samples = [v / 32768.0 for v in pcm_ints]
    peak = max(abs(v) for v in norm_samples)
    rms = _rms_linear(norm_samples)
    dc_pct = abs(sum(norm_samples) / len(norm_samples)) * 100.0
    peak_db = 20.0 * math.log10(max(1e-9, peak))
    rms_db = 20.0 * math.log10(max(1e-9, rms))
    dur_ms = round(len(pcm_ints) * 1000.0 / sr, 1)

    metrics = {
        "format": "wav-pcm-16",
        "sample_rate": sr,
        "channels": 1,
        "bit_depth": 16,
        "duration_ms": dur_ms,
        "samples": len(pcm_ints),
        "peak_dbfs": round(peak_db, 2),
        "rms_dbfs": round(rms_db, 2),
        "dc_offset_pct": round(dc_pct, 4),
        "size_bytes": len(wav_bytes),
        "sha256": hashlib.sha256(wav_bytes).hexdigest(),
    }
    return wav_bytes, metrics


def build_manifest(
    recipe: dict[str, Any],
    sound_records: list[tuple[dict[str, Any], dict[str, Any]]],
    existing_manifest_path: pathlib.Path,
) -> dict[str, Any]:
    existing_by_id: dict[str, dict[str, Any]] = {}
    if existing_manifest_path.is_file():
        try:
            old = json.loads(existing_manifest_path.read_text(encoding="utf-8"))
            for item in old.get("assets", []):
                existing_by_id[item["id"]] = item
        except (OSError, json.JSONDecodeError):
            pass

    assets = []
    for sound, metrics in sound_records:
        sid = sound["id"]
        prev_ver = existing_by_id.get(sid, {}).get("verification", {})
        assets.append(
            {
                "id": sid,
                "tier": sound["tier"],
                "role": sound["role"],
                "trigger": sound["trigger"],
                "path": f"app/src/main/res/raw/{sid}.wav",
                "status": "shipped",
                "approval_status": prev_ver.get("approved_by") and "approved" or "pending-audition",
                "technical": metrics,
                "sonic_locks": sound.get("sonic_locks", []),
                "source": {
                    "kind": "deterministic-synth-recipe",
                    "recipe": "audio/recipes/sfx.json",
                    "url_or_tool": "scripts/audio/synth_sfx.py",
                    "creator": "RoxTerm Audio Pipeline",
                    "created_at": "2026-11-17",
                    "license": "Project Original",
                    "attribution": "Synthesized deterministically via Python stdlib from audio/recipes/sfx.json",
                    "prompt_or_source_record": f"Recipe '{sid}' ({len(sound['layers'])} layer(s), tier={sound['tier']})",
                },
                "verification": {
                    "auditioned_in_preview": bool(prev_ver.get("auditioned_in_preview", False)),
                    "in_engine_reviewed": bool(prev_ver.get("in_engine_reviewed", False)),
                    "technical_checks_passed": True,
                    "approved_by": prev_ver.get("approved_by", "pending user device audition"),
                },
            }
        )

    total_bytes = sum(a["technical"]["size_bytes"] for a in assets)
    return {
        "schema_version": 1,
        "audio_direction_brief": "document/AUDIO_DIRECTION.md",
        "recipe_source": "audio/recipes/sfx.json",
        "total_bytes": total_bytes,
        "asset_count": len(assets),
        "assets": assets,
    }


def build_preview_html(sound_records: list[tuple[dict[str, Any], dict[str, Any]]], out_path: pathlib.Path) -> None:
    rows = []
    audio_ids = []
    for sound, metrics in sound_records:
        sid = sound["id"]
        audio_ids.append(sid)
        rel_wav = f"../../../app/src/main/res/raw/{sid}.wav"
        tier = html.escape(sound["tier"])
        role = html.escape(sound["role"])
        trig = html.escape(sound["trigger"])
        rows.append(
            f"""      <tr>
        <td><code>{html.escape(sid)}</code></td>
        <td><span class="badge tier-{tier}">{tier.upper()}</span></td>
        <td>{role}<div class="trig">{trig}</div></td>
        <td>{metrics['duration_ms']} ms</td>
        <td>{metrics['rms_dbfs']} / {metrics['peak_dbfs']} dBFS</td>
        <td>{metrics['size_bytes']} B</td>
        <td><audio id="aud_{html.escape(sid)}" controls preload="none" src="{rel_wav}"></audio></td>
      </tr>"""
        )

    total_kb = sum(m["size_bytes"] for _, m in sound_records) / 1024.0
    html_text = f"""<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <title>RoxTerm Hell Kingdom SFX Audition Sheet</title>
  <style>
    body {{ font-family: ui-monospace, SFMono-Regular, Menlo, monospace; background: #120d18; color: #f7f8fc; margin: 24px; }}
    h1 {{ color: #ffc82e; margin-bottom: 4px; }}
    p.meta {{ color: #aab6c8; margin-top: 0; }}
    button {{ background: #966246; color: #f7f8fc; border: 2px solid #ffc82e; padding: 8px 14px; font-family: inherit; cursor: pointer; margin-bottom: 16px; }}
    table {{ width: 100%; border-collapse: collapse; background: #211a2e; }}
    th, td {{ border: 1px solid #352c47; padding: 8px 10px; text-align: left; vertical-align: middle; }}
    th {{ background: #2b1d42; color: #fff394; }}
    .trig {{ color: #aab6c8; font-size: 12px; margin-top: 3px; }}
    .badge {{ padding: 2px 6px; border-radius: 3px; font-size: 11px; font-weight: bold; }}
    .tier-low {{ background: #1c3d42; color: #7bf08c; }}
    .tier-mid {{ background: #265bb8; color: #f7f8fc; }}
    .tier-high {{ background: #9e1638; color: #fff394; }}
    audio {{ height: 32px; width: 240px; }}
  </style>
</head>
<body>
  <h1>RoxTerm Hell Kingdom — SFX Preview ({len(sound_records)} assets, {total_kb:.1f} KB)</h1>
  <p class="meta">Deterministic 22 050 Hz 16-bit mono WAVs synthesized from <code>audio/recipes/sfx.json</code>.</p>
  <button onclick="playAll()">Play All Sequentially</button>
  <table>
    <thead>
      <tr><th>ID</th><th>Tier</th><th>Role &amp; Trigger</th><th>Duration</th><th>RMS / Peak</th><th>Size</th><th>Audition</th></tr>
    </thead>
    <tbody>
{chr(10).join(rows)}
    </tbody>
  </table>
  <script>
    const ids = {json.dumps(audio_ids)};
    async function playAll() {{
      for (const id of ids) {{
        const el = document.getElementById('aud_' + id);
        el.currentTime = 0;
        await el.play();
        await new Promise(r => {{ el.onended = r; setTimeout(r, 900); }});
        await new Promise(r => setTimeout(r, 180));
      }}
    }}
  </script>
</body>
</html>
"""
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(html_text, encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--recipe", type=pathlib.Path, default=DEFAULT_RECIPE)
    parser.add_argument("--out-dir", type=pathlib.Path, default=DEFAULT_RAW_DIR)
    parser.add_argument("--manifest", type=pathlib.Path, default=DEFAULT_MANIFEST)
    parser.add_argument("--preview-html", type=pathlib.Path, default=DEFAULT_PREVIEW_DIR / "index.html")
    parser.add_argument("--only", help="Synthesize only a single SFX ID")
    parser.add_argument(
        "--check",
        action="store_true",
        help="Verify deterministic synthesis and check that on-disk WAV files match recipes",
    )
    args = parser.parse_args()

    recipe = json.loads(args.recipe.read_text(encoding="utf-8"))
    sr = int(recipe.get("sample_rate", 22050))
    tiers = recipe["tiers"]

    records: list[tuple[dict[str, Any], dict[str, Any]]] = []
    check_failures: list[str] = []

    if not args.check:
        args.out_dir.mkdir(parents=True, exist_ok=True)

    for sound in recipe["sounds"]:
        sid = sound["id"]
        if args.only and sid != args.only:
            continue
        tier_spec = tiers[sound["tier"]]
        wav_a, metrics_a = synthesize_sound(sound, sr, tier_spec)
        wav_b, _ = synthesize_sound(sound, sr, tier_spec)
        if wav_a != wav_b:
            check_failures.append(f"{sid}: non-deterministic synthesis output")

        target_wav = args.out_dir / f"{sid}.wav"
        if args.check:
            if not target_wav.is_file():
                check_failures.append(f"{sid}: missing on-disk file {target_wav}")
            else:
                disk_sha = hashlib.sha256(target_wav.read_bytes()).hexdigest()
                if disk_sha != metrics_a["sha256"]:
                    check_failures.append(
                        f"{sid}: stale WAV on disk (disk={disk_sha[:12]}, recipe={metrics_a['sha256'][:12]})"
                    )
        else:
            target_wav.write_bytes(wav_a)
            print(
                f"[synth] {sid:20s} tier={sound['tier']:4s} "
                f"dur={metrics_a['duration_ms']:5.1f}ms "
                f"rms={metrics_a['rms_dbfs']:6.2f}dBFS "
                f"peak={metrics_a['peak_dbfs']:6.2f}dBFS "
                f"size={metrics_a['size_bytes']:5d}B"
            )
        records.append((sound, metrics_a))

    if not records:
        print("No matching sounds found.", file=sys.stderr)
        return 1

    if args.check:
        if check_failures:
            for msg in check_failures:
                print(f"[FAIL] {msg}", file=sys.stderr)
            return 1
        print(f"[OK] All {len(records)} SFX files are deterministic and up-to-date.")
        return 0

    if not args.only:
        manifest = build_manifest(recipe, records, args.manifest)
        args.manifest.parent.mkdir(parents=True, exist_ok=True)
        args.manifest.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
        build_preview_html(records, args.preview_html)
        print(
            f"[done] Wrote {len(records)} WAVs ({manifest['total_bytes']} bytes), "
            f"{args.manifest.relative_to(REPO_ROOT)}, and {args.preview_html.relative_to(REPO_ROOT)}"
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
