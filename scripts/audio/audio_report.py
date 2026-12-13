#!/usr/bin/env python3
"""
QA gate for RoxTerm WAV sound effects (audio counterpart of asset_report.py).

Validates PCM format (mono, 16-bit, 22050 Hz), per-tier duration limits, peak headroom
(<= -1.0 dBFS, zero clipping), DC offset (< 0.5%), click-free start/end boundaries,
per-tier RMS loudness window, total byte budget (<= 300 KB), and manifest consistency.
Exits 1 if any constraint fails.
"""

from __future__ import annotations

import argparse
import json
import math
import pathlib
import struct
import wave
from typing import Any

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
DEFAULT_RECIPE = REPO_ROOT / "audio" / "recipes" / "sfx.json"
DEFAULT_MANIFEST = REPO_ROOT / "audio" / "manifest.json"

MAX_TOTAL_BYTES = 300 * 1024
RMS_TOLERANCE_DB = 3.0
MAX_PEAK_DBFS = -1.0
MAX_DC_OFFSET_PCT = 0.5
MAX_EDGE_AMP = 0.015  # ~ -36 dBFS at boundary sample


def inspect_wav(path: pathlib.Path) -> dict[str, Any]:
    with wave.open(str(path), "rb") as wf:
        channels = wf.getnchannels()
        sampwidth = wf.getsampwidth()
        sample_rate = wf.getframerate()
        nframes = wf.getnframes()
        raw = wf.readframes(nframes)

    if sampwidth != 2 or channels != 1 or nframes == 0:
        return {
            "path": path.as_posix(),
            "channels": channels,
            "bit_depth": sampwidth * 8,
            "sample_rate": sample_rate,
            "samples": nframes,
            "bytes": path.stat().st_size,
        }

    pcm = struct.unpack(f"<{nframes}h", raw)
    clipped = sum(1 for v in pcm if v >= 32767 or v <= -32768)
    norm = [v / 32768.0 for v in pcm]
    peak = max(abs(x) for x in norm)
    rms = math.sqrt(sum(x * x for x in norm) / nframes)
    dc_pct = abs(sum(norm) / nframes) * 100.0

    return {
        "path": path.as_posix(),
        "channels": channels,
        "bit_depth": 16,
        "sample_rate": sample_rate,
        "samples": nframes,
        "duration_ms": round(nframes * 1000.0 / sample_rate, 2),
        "bytes": path.stat().st_size,
        "peak_dbfs": round(20.0 * math.log10(max(1e-9, peak)), 2),
        "rms_dbfs": round(20.0 * math.log10(max(1e-9, rms)), 2),
        "dc_offset_pct": round(dc_pct, 4),
        "clipped_samples": clipped,
        "edge_start_amp": round(abs(norm[0]), 5),
        "edge_end_amp": round(abs(norm[-1]), 5),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("paths", nargs="+", type=pathlib.Path, help="WAV files to inspect")
    parser.add_argument("--recipe", type=pathlib.Path, default=DEFAULT_RECIPE)
    parser.add_argument("--manifest", type=pathlib.Path, default=DEFAULT_MANIFEST)
    parser.add_argument("--max-total-bytes", type=int, default=MAX_TOTAL_BYTES)
    parser.add_argument("--json", action="store_true", dest="as_json")
    args = parser.parse_args()

    recipe = json.loads(args.recipe.read_text(encoding="utf-8"))
    tiers = recipe["tiers"]
    recipe_by_id = {s["id"]: s for s in recipe["sounds"]}

    manifest_by_id: dict[str, dict[str, Any]] = {}
    manifest_problems: list[str] = []
    if args.manifest is not None:
        if not args.manifest.is_file():
            manifest_problems.append(f"manifest missing: {args.manifest}")
        else:
            manifest = json.loads(args.manifest.read_text(encoding="utf-8"))
            for item in manifest.get("assets", []):
                manifest_by_id[item["id"]] = item

    reports: list[dict[str, Any]] = []
    failed = bool(manifest_problems)
    total_bytes = 0

    for path in args.paths:
        problems: list[str] = []
        if not path.is_file():
            reports.append({"path": path.as_posix(), "problems": ["file does not exist"]})
            failed = True
            continue

        rep = inspect_wav(path)
        total_bytes += rep["bytes"]
        sid = path.stem

        if rep["channels"] != 1:
            problems.append(f"expected mono (1 channel), got {rep['channels']}")
        if rep["bit_depth"] != 16:
            problems.append(f"expected 16-bit PCM, got {rep['bit_depth']}-bit")
        if rep["sample_rate"] != int(recipe.get("sample_rate", 22050)):
            problems.append(f"expected {recipe.get('sample_rate', 22050)} Hz, got {rep['sample_rate']} Hz")
        if rep["samples"] <= 0:
            problems.append("empty audio stream")

        if not problems:
            if rep["clipped_samples"] > 0:
                problems.append(f"{rep['clipped_samples']} clipped sample(s)")
            if rep["peak_dbfs"] > MAX_PEAK_DBFS:
                problems.append(f"peak {rep['peak_dbfs']} dBFS exceeds {MAX_PEAK_DBFS} dBFS")
            if rep["dc_offset_pct"] > MAX_DC_OFFSET_PCT:
                problems.append(f"DC offset {rep['dc_offset_pct']}% exceeds {MAX_DC_OFFSET_PCT}%")
            if rep["edge_start_amp"] > MAX_EDGE_AMP or rep["edge_end_amp"] > MAX_EDGE_AMP:
                problems.append(
                    f"non-zero boundary click (start={rep['edge_start_amp']}, end={rep['edge_end_amp']})"
                )

            sound_spec = recipe_by_id.get(sid)
            if sound_spec is None:
                problems.append(f"no recipe entry for '{sid}'")
            else:
                tier = sound_spec["tier"]
                t_spec = tiers[tier]
                max_dur = float(t_spec["max_duration_ms"])
                target_rms = float(t_spec["target_rms_dbfs"])
                if not (15.0 <= rep["duration_ms"] <= max_dur):
                    problems.append(
                        f"duration {rep['duration_ms']} ms out of [15, {max_dur}] ms for tier '{tier}'"
                    )
                if abs(rep["rms_dbfs"] - target_rms) > RMS_TOLERANCE_DB:
                    problems.append(
                        f"RMS {rep['rms_dbfs']} dBFS outside {target_rms} ± {RMS_TOLERANCE_DB} dBFS for tier '{tier}'"
                    )

        if args.manifest is not None and args.manifest.is_file():
            entry = manifest_by_id.get(sid)
            if entry is None:
                problems.append(f"missing entry '{sid}' in {args.manifest}")
            else:
                src = entry.get("source", {})
                ver = entry.get("verification", {})
                if not src.get("kind") or not src.get("license"):
                    problems.append("manifest entry missing source.kind or source.license")
                if ver.get("technical_checks_passed") is not True:
                    problems.append("manifest entry technical_checks_passed != true")

        rep["problems"] = problems
        reports.append(rep)
        if problems:
            failed = True

    budget_ok = total_bytes <= args.max_total_bytes
    if not budget_ok:
        manifest_problems.append(f"total byte size {total_bytes} exceeds budget {args.max_total_bytes}")
        failed = True

    if args.manifest is not None and args.manifest.is_file():
        seen_ids = {p.stem for p in args.paths}
        missing_files = set(manifest_by_id.keys()) - seen_ids
        if missing_files:
            manifest_problems.append(f"manifest entries not in checked batch: {sorted(missing_files)}")
            failed = True

    summary = {
        "file_count": len(reports),
        "total_bytes": total_bytes,
        "budget_bytes": args.max_total_bytes,
        "manifest_problems": manifest_problems,
        "passed": not failed,
        "files": reports,
    }

    if args.as_json:
        print(json.dumps(summary, indent=2))
    else:
        for rep in reports:
            status = "PASS" if not rep["problems"] else "FAIL"
            dur = rep.get("duration_ms", "?")
            rms = rep.get("rms_dbfs", "?")
            peak = rep.get("peak_dbfs", "?")
            print(f"[{status}] {pathlib.Path(rep['path']).name:24s} dur={dur}ms rms={rms} peak={peak} {rep['problems'] or ''}")
        print(f"Total: {len(reports)} files, {total_bytes} / {args.max_total_bytes} bytes, passed={not failed}")
        for mp in manifest_problems:
            print(f"[MANIFEST FAIL] {mp}")

    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
