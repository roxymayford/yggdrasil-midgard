#!/usr/bin/env python3
"""Helper server ringan RoxTerm untuk pratinjau gambar & pemeliharaan cache outbox.

Dijalankan di bawah cgroup terbatas:
  systemd-run --user --scope -p MemoryMax=128M -p MemorySwapMax=0 --quiet \
    nice -n 19 ionice -c 3 timeout 15s python3 ~/.local/lib/roxterm/roxterm-export.py ...
"""

from __future__ import annotations

import argparse
import base64
import fcntl
import hashlib
import json
import lzma
import os
import stat
import sys
import tarfile
import time
import warnings
import zipfile
import zlib
from pathlib import Path
from typing import Any, Optional, Tuple

VERSION = "1.2.0"

MAX_IMAGE_SOURCE_BYTES = 20 * 1024 * 1024
MAX_IMAGE_PIXELS = 40_000_000
THUMB_MAX_EDGE = 512
THUMB_QUALITY = 82

MAX_ARCHIVE_ROWS = 500
MAX_ARCHIVE_SCAN_ENTRIES = 5_000
MAX_ARCHIVE_UNCOMPRESSED_BYTES = 10 * 1024 * 1024 * 1024
MAX_ARCHIVE_RATIO = 100.0
RATIO_CHECK_MIN_UNCOMPRESSED = 512 * 1024
TAR_SCAN_MAX_SEC = 4.0

MAX_ZIP_FILES = 1_000
MAX_ZIP_SOURCE_BYTES = 200 * 1024 * 1024
HEAVY_PROJECT_DIRS = {".git", "node_modules", "build", ".gradle"}

SERVER_CACHE_MAX_BYTES = 256 * 1024 * 1024
THUMB_META_TTL_SEC = 24 * 3600
ZIP_TTL_SEC = 2 * 3600
TMP_TTL_SEC = 300
MIN_FREE_DISK_BYTES = 2 * 1024 * 1024 * 1024


class ExportValidationError(Exception):
    """Error validasi keamanan atau batas sumber daya dengan kode status deterministik."""

    def __init__(self, status: str, message: str) -> None:
        super().__init__(message)
        self.status = status
        self.message = message


def _has_control_chars(value: str) -> bool:
    return any(ord(ch) < 0x20 or ord(ch) == 0x7F for ch in value)


def _ensure_safe_dir_chain(home_real: str, rel_parts: Tuple[str, ...]) -> str:
    cur = home_real
    for part in rel_parts:
        cur = os.path.join(cur, part)
        try:
            st = os.lstat(cur)
            if stat.S_ISLNK(st.st_mode):
                raise ExportValidationError("CONTAINMENT", f"Direktori sistem tidak boleh symlink: {part}")
            if not stat.S_ISDIR(st.st_mode):
                raise ExportValidationError("ERROR", f"Jalur cache bukan direktori: {part}")
        except FileNotFoundError:
            os.mkdir(cur, 0o700)
        os.chmod(cur, 0o700)
    return cur


def _resolve_cache_layout(home_real: str) -> Tuple[str, str, str, str, str]:
    cache_root = _ensure_safe_dir_chain(home_real, (".cache", "roxterm-export"))
    thumbs_dir = _ensure_safe_dir_chain(cache_root, ("thumbs",))
    archive_dir = _ensure_safe_dir_chain(cache_root, ("archive_meta",))
    zips_dir = _ensure_safe_dir_chain(cache_root, ("zips",))
    lock_path = os.path.join(cache_root, "export.lock")
    if os.path.islink(lock_path):
        raise ExportValidationError("CONTAINMENT", "Lockfile cache tidak boleh symlink.")
    return cache_root, thumbs_dir, archive_dir, zips_dir, lock_path


def _validate_normalized_path(raw: str, *, allow_leaf_controls: bool = False) -> Tuple[str, str]:
    if not raw or not raw.strip():
        raise ExportValidationError("CONTAINMENT", "Path tidak boleh kosong.")
    if "\x00" in raw or "\\" in raw:
        raise ExportValidationError("CONTAINMENT", "Path mengandung karakter terlarang.")
    cleaned = raw.strip() if not allow_leaf_controls else raw
    if not cleaned.startswith("/"):
        raise ExportValidationError("CONTAINMENT", "Path harus absolut.")

    trimmed = cleaned.rstrip("/")
    if not trimmed:
        raise ExportValidationError("CONTAINMENT", "Path akar '/' dilarang.")

    parts = trimmed.split("/")[1:]
    if not parts or any(p == "" or p in (".", "..") for p in parts):
        raise ExportValidationError("CONTAINMENT", "Traversal atau segmen kosong tidak diizinkan.")

    parent_parts = parts[:-1]
    leaf = parts[-1]
    if any(_has_control_chars(seg) for seg in parent_parts):
        raise ExportValidationError("CONTAINMENT", "Direktori induk mengandung karakter kontrol.")
    if not allow_leaf_controls and _has_control_chars(leaf):
        raise ExportValidationError("CONTAINMENT", "Path mengandung karakter kontrol.")
    if "/" in leaf or "\x00" in leaf:
        raise ExportValidationError("CONTAINMENT", "Nama leaf tidak valid.")

    norm_parent = "/" + "/".join(parent_parts) if parent_parts else "/"
    return norm_parent, trimmed


def _walk_no_symlinks(start_real: str, relative_segments: Tuple[str, ...]) -> None:
    cur = start_real
    for seg in relative_segments:
        cur = os.path.join(cur, seg)
        try:
            st = os.lstat(cur)
        except FileNotFoundError as exc:
            raise ExportValidationError("NOT_FOUND", "Berkas atau direktori tidak ditemukan.") from exc
        if stat.S_ISLNK(st.st_mode):
            raise ExportValidationError("SYMLINK_BLOCKED", "Symlink diblokir tanpa diikuti demi keamanan.")


def validate_target_within_root(
    home_dir: str,
    allowed_root: str,
    target_path: str,
    *,
    expect_directory: bool = False,
) -> Tuple[str, str, os.stat_result]:
    """Memvalidasi ganda (kontainment $HOME + realpath + lstat anti-symlink tiap komponen)."""
    home_real = os.path.realpath(home_dir)
    if not home_real or home_real == "/":
        raise ExportValidationError("CONTAINMENT", "Direktori HOME tidak valid.")

    _, root_norm = _validate_normalized_path(allowed_root, allow_leaf_controls=False)
    ssh_prefix = f"{home_real}/.ssh"
    root_real_candidate = os.path.realpath(root_norm)
    if (
        root_real_candidate == home_real
        or not root_real_candidate.startswith(home_real + "/")
        or root_real_candidate == ssh_prefix
        or root_real_candidate.startswith(ssh_prefix + "/")
    ):
        raise ExportValidationError(
            "CONTAINMENT",
            "Akar harus berada di dalam subdirektori HOME (bukan HOME sendiri atau .ssh).",
        )

    rel_root = root_norm[len(home_real) :].lstrip("/") if root_norm.startswith(home_real + "/") else None
    if rel_root:
        _walk_no_symlinks(home_real, tuple(rel_root.split("/")))

    root_real = os.path.realpath(root_norm)
    _parent, target_norm = _validate_normalized_path(target_path, allow_leaf_controls=True)
    within_norm = (
        (target_norm == root_norm or target_norm.startswith(root_norm + "/"))
        if expect_directory
        else target_norm.startswith(root_norm + "/")
    )
    if not within_norm:
        raise ExportValidationError("CONTAINMENT", "Target berada di luar akar yang diizinkan.")

    if target_norm != root_norm:
        rel_target = target_norm[len(root_norm) + 1 :]
        _walk_no_symlinks(root_real, tuple(rel_target.split("/")))

    target_real = os.path.realpath(target_norm)
    within_real = (
        (target_real == root_real or target_real.startswith(root_real + "/"))
        if expect_directory
        else target_real.startswith(root_real + "/")
    )
    if not within_real:
        raise ExportValidationError("CONTAINMENT", "Resolusi realpath keluar dari akar.")

    st = os.lstat(target_norm)
    if stat.S_ISLNK(st.st_mode):
        raise ExportValidationError("SYMLINK_BLOCKED", "Entri symlink diblokir.")
    if expect_directory:
        if not stat.S_ISDIR(st.st_mode):
            raise ExportValidationError("ERROR", "Target bukan direktori.")
    elif not stat.S_ISREG(st.st_mode):
        raise ExportValidationError("ERROR", "Target bukan berkas reguler.")

    return root_real, target_real, st


def prune_cache(
    thumbs_dir: str,
    archive_dir: str,
    zips_dir: str,
    *,
    now_sec: Optional[float] = None,
    max_cache_bytes: int = SERVER_CACHE_MAX_BYTES,
) -> Tuple[int, int]:
    """Menghapus entri kedaluwarsa (24 jam / zip 2 jam) dan memangkas terlama hingga <= 256 MB."""
    now = time.time() if now_sec is None else now_sec
    deleted = 0
    retained = []

    buckets = (
        (thumbs_dir, THUMB_META_TTL_SEC),
        (archive_dir, THUMB_META_TTL_SEC),
        (zips_dir, ZIP_TTL_SEC),
    )

    for folder, ttl in buckets:
        if not os.path.isdir(folder):
            continue
        with os.scandir(folder) as it:
            for entry in it:
                try:
                    st = entry.stat(follow_symlinks=False)
                except FileNotFoundError:
                    continue
                if stat.S_ISLNK(st.st_mode):
                    os.unlink(entry.path)
                    deleted += 1
                    continue
                if not stat.S_ISREG(st.st_mode):
                    continue
                age = max(0.0, now - st.st_mtime)
                is_tmp = ".tmp." in entry.name or entry.name.endswith(".tmp")
                if (is_tmp and age > TMP_TTL_SEC) or (age > ttl):
                    os.unlink(entry.path)
                    deleted += 1
                else:
                    retained.append((st.st_mtime, st.st_size, entry.path))

    total_bytes = sum(item[1] for item in retained)
    if total_bytes > max_cache_bytes:
        retained.sort(key=lambda item: item[0])  # terlama (mtime terkecil) dihapus duluan
        for _, size_b, path in retained:
            if total_bytes <= max_cache_bytes:
                break
            try:
                os.unlink(path)
                total_bytes -= size_b
                deleted += 1
            except FileNotFoundError:
                pass

    return deleted, max(0, total_bytes)


def _get_free_bytes(path: str) -> int:
    vfs = os.statvfs(path)
    return int(vfs.f_bavail) * int(vfs.f_frsize)


def _dir_size_bytes(*dirs: str) -> int:
    total = 0
    for folder in dirs:
        if not os.path.isdir(folder):
            continue
        with os.scandir(folder) as it:
            for entry in it:
                try:
                    st = entry.stat(follow_symlinks=False)
                    if stat.S_ISREG(st.st_mode):
                        total += st.st_size
                except FileNotFoundError:
                    pass
    return total


def _decode_target_arg(target: Optional[str], target_b64: Optional[str]) -> str:
    if target_b64:
        try:
            return base64.b64decode(target_b64.encode("ascii"), validate=True).decode("utf-8")
        except Exception as exc:
            raise ExportValidationError("CONTAINMENT", "Argumen path base64 tidak valid.") from exc
    if target:
        return target
    raise ExportValidationError("CONTAINMENT", "Argumen --target wajib diisi.")


def cmd_version(home_real: str) -> dict[str, Any]:
    cache_root, thumbs_dir, archive_dir, zips_dir, _ = _resolve_cache_layout(home_real)
    try:
        from PIL import features  # type: ignore

        pillow_ok = True
        webp_ok = bool(features.check("webp"))
    except Exception:
        pillow_ok = False
        webp_ok = False

    script_sha256 = ""
    try:
        with open(__file__, "rb") as fh:
            script_sha256 = hashlib.sha256(fh.read()).hexdigest()
    except OSError:
        script_sha256 = ""

    return {
        "status": "OK",
        "version": VERSION,
        "sha256": script_sha256,
        "pillow": pillow_ok,
        "webp": webp_ok,
        "freeBytes": _get_free_bytes(cache_root),
        "cacheBytes": _dir_size_bytes(thumbs_dir, archive_dir, zips_dir),
    }


def cmd_prune(home_real: str, max_cache_bytes: int = SERVER_CACHE_MAX_BYTES) -> dict[str, Any]:
    cache_root, thumbs_dir, archive_dir, zips_dir, _ = _resolve_cache_layout(home_real)
    deleted, remaining = prune_cache(
        thumbs_dir,
        archive_dir,
        zips_dir,
        max_cache_bytes=max_cache_bytes,
    )
    return {
        "status": "OK",
        "deletedCount": deleted,
        "cacheBytes": remaining,
        "freeBytes": _get_free_bytes(cache_root),
    }


def _run_locked_target_operation(
    home_real: str,
    allowed_root: str,
    target_path: str,
    *,
    min_free_disk_bytes: int,
    max_cache_bytes: int,
    expect_directory: bool = False,
    callback: Any,
) -> dict[str, Any]:
    cache_root, thumbs_dir, archive_dir, zips_dir, lock_path = _resolve_cache_layout(home_real)
    lock_fd = os.open(lock_path, os.O_CREAT | os.O_RDWR, 0o600)
    try:
        try:
            fcntl.flock(lock_fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            return {
                "status": "BUSY",
                "message": "Server sedang memproses pratinjau/zip lain. Coba lagi sebentar.",
                "freeBytes": _get_free_bytes(cache_root),
            }

        os.chmod(lock_path, 0o600)
        prune_cache(thumbs_dir, archive_dir, zips_dir, max_cache_bytes=max_cache_bytes)

        free_bytes = _get_free_bytes(cache_root)
        if free_bytes < min_free_disk_bytes:
            return {
                "status": "NO_SPACE",
                "freeBytes": free_bytes,
                "message": "Ruang disk server di bawah batas aman 2 GB untuk cache pratinjau.",
            }

        try:
            _, target_real, st = validate_target_within_root(
                home_real,
                allowed_root,
                target_path,
                expect_directory=expect_directory,
            )
        except ExportValidationError as exc:
            return {
                "status": exc.status,
                "freeBytes": free_bytes,
                "message": exc.message,
            }

        return callback(cache_root, thumbs_dir, archive_dir, zips_dir, target_real, st, free_bytes)
    finally:
        try:
            fcntl.flock(lock_fd, fcntl.LOCK_UN)
        finally:
            os.close(lock_fd)


def cmd_thumb(
    home_real: str,
    allowed_root: str,
    target_path: str,
    *,
    min_free_disk_bytes: int = MIN_FREE_DISK_BYTES,
    max_cache_bytes: int = SERVER_CACHE_MAX_BYTES,
) -> dict[str, Any]:
    def _do_thumb(
        cache_root: str,
        thumbs_dir: str,
        _archive_dir: str,
        _zips_dir: str,
        target_real: str,
        st: os.stat_result,
        free_bytes: int,
    ) -> dict[str, Any]:
        if st.st_size > MAX_IMAGE_SOURCE_BYTES:
            return {
                "status": "TOO_LARGE",
                "sizeBytes": st.st_size,
                "freeBytes": free_bytes,
                "message": "Gambar melebihi batas pratinjau 20 MB.",
            }

        key_src = f"{target_real}|{st.st_size}|{st.st_mtime_ns}".encode("utf-8")
        cache_key = hashlib.sha256(key_src).hexdigest()

        try:
            from PIL import Image, ImageOps, UnidentifiedImageError, features  # type: ignore
        except ImportError as exc:
            return {
                "status": "ERROR",
                "freeBytes": free_bytes,
                "message": f"Pillow tidak tersedia di server: {exc}",
            }

        use_webp = bool(features.check("webp"))
        ext = "webp" if use_webp else "jpg"
        mime = "image/webp" if use_webp else "image/jpeg"
        thumb_path = os.path.join(thumbs_dir, f"{cache_key}.{ext}")

        if os.path.isfile(thumb_path) and not os.path.islink(thumb_path):
            now_ns = time.time_ns()
            os.utime(thumb_path, ns=(now_ns, now_ns))
            return {
                "status": "OK",
                "thumbPath": thumb_path,
                "mime": mime,
                "cached": True,
                "freeBytes": free_bytes,
            }

        Image.MAX_IMAGE_PIXELS = MAX_IMAGE_PIXELS
        tmp_path = os.path.join(thumbs_dir, f"{cache_key}.tmp.{os.getpid()}.{ext}")
        try:
            with warnings.catch_warnings():
                warnings.simplefilter("error", Image.DecompressionBombWarning)
                with Image.open(target_real) as opened:
                    orig_w, orig_h = opened.size
                    if (orig_w * orig_h) > MAX_IMAGE_PIXELS:
                        return {
                            "status": "TOO_LARGE",
                            "origWidth": orig_w,
                            "origHeight": orig_h,
                            "freeBytes": free_bytes,
                            "message": "Resolusi gambar melebihi batas aman 40 MP.",
                        }
                    transposed = ImageOps.exif_transpose(opened)
                    if use_webp:
                        if transposed.mode not in ("RGB", "RGBA"):
                            has_alpha = transposed.mode in ("RGBA", "LA") or "transparency" in transposed.info
                            converted = transposed.convert("RGBA" if has_alpha else "RGB")
                        else:
                            converted = transposed.copy()
                    else:
                        converted = transposed.convert("RGB")

                    try:
                        converted.thumbnail((THUMB_MAX_EDGE, THUMB_MAX_EDGE), Image.Resampling.LANCZOS)
                        thumb_w, thumb_h = converted.size
                        save_fmt = "WEBP" if use_webp else "JPEG"
                        converted.save(tmp_path, format=save_fmt, quality=THUMB_QUALITY, method=4 if use_webp else 0)
                    finally:
                        converted.close()
                        if transposed is not opened:
                            transposed.close()

            os.chmod(tmp_path, 0o600)
            os.replace(tmp_path, thumb_path)
            return {
                "status": "OK",
                "thumbPath": thumb_path,
                "mime": mime,
                "origWidth": orig_w,
                "origHeight": orig_h,
                "thumbWidth": thumb_w,
                "thumbHeight": thumb_h,
                "cached": False,
                "freeBytes": _get_free_bytes(cache_root),
            }
        except (Image.DecompressionBombError, Image.DecompressionBombWarning):
            return {
                "status": "TOO_LARGE",
                "freeBytes": free_bytes,
                "message": "Resolusi gambar melebihi batas aman 40 MP (decompression bomb).",
            }
        except (UnidentifiedImageError, OSError, SyntaxError, ValueError) as exc:
            return {
                "status": "ERROR",
                "freeBytes": free_bytes,
                "message": f"Gambar tidak dapat diproses: {exc}",
            }
        finally:
            if os.path.exists(tmp_path):
                try:
                    os.unlink(tmp_path)
                except OSError:
                    pass

    return _run_locked_target_operation(
        home_real,
        allowed_root,
        target_path,
        min_free_disk_bytes=min_free_disk_bytes,
        max_cache_bytes=max_cache_bytes,
        callback=_do_thumb,
    )


_BIDI_CHARS = {
    "\u200e",
    "\u200f",
    "\u202a",
    "\u202b",
    "\u202c",
    "\u202d",
    "\u202e",
    "\u2066",
    "\u2067",
    "\u2068",
    "\u2069",
}


def _detect_archive_kind(target_real: str) -> Optional[str]:
    lower = target_real.lower()
    if lower.endswith(".zip"):
        return "zip"
    if lower.endswith(".tar.gz") or lower.endswith(".tgz"):
        return "tar.gz"
    if lower.endswith(".tar.bz2") or lower.endswith(".tbz2"):
        return "tar.bz2"
    if lower.endswith(".tar.xz") or lower.endswith(".txz"):
        return "tar.xz"
    if lower.endswith(".tar"):
        return "tar"
    return None


def _sanitize_archive_member_name(raw_name: str) -> str:
    out_chars = []
    for ch in raw_name:
        if ch in _BIDI_CHARS:
            continue
        code = ord(ch)
        if code < 0x20 or code == 0x7F or (0x80 <= code <= 0x9F):
            out_chars.append(" ")
        else:
            out_chars.append(ch)
    return "".join(out_chars).strip()


def _is_suspicious_member_path(raw_name: str, is_symlink: bool) -> bool:
    if is_symlink:
        return True
    if not raw_name or raw_name.startswith("/") or "\\" in raw_name:
        return True
    if any(ch in _BIDI_CHARS for ch in raw_name) or _has_control_chars(raw_name):
        return True
    segments = [seg for seg in raw_name.split("/") if seg]
    return any(seg == ".." for seg in segments)


def _check_archive_safety(
    total_uncompressed: int,
    total_compressed: int,
    entry_uncompressed: int,
    entry_compressed: int,
) -> Optional[str]:
    if total_uncompressed > MAX_ARCHIVE_UNCOMPRESSED_BYTES:
        return "Ukuran total isi arsip melebihi batas aman 10 GB (zip bomb terdeteksi)."
    if entry_uncompressed >= RATIO_CHECK_MIN_UNCOMPRESSED:
        if entry_compressed <= 0 or (entry_uncompressed / entry_compressed) > MAX_ARCHIVE_RATIO:
            return "Entri arsip memiliki rasio kompresi ekstrem (> 100:1, zip bomb terdeteksi)."
    if total_uncompressed >= RATIO_CHECK_MIN_UNCOMPRESSED:
        effective_comp = max(1, total_compressed)
        if (total_uncompressed / effective_comp) > MAX_ARCHIVE_RATIO:
            return "Rasio kompresi keseluruhan arsip melebihi 100:1 (zip bomb terdeteksi)."
    return None


def _read_zip_toc(target_real: str, file_size: int) -> dict[str, Any]:
    rows: list[dict[str, Any]] = []
    total_entries = 0
    total_uncompressed = 0
    total_compressed = 0
    suspicious_count = 0
    has_encrypted = False
    truncated = False

    with zipfile.ZipFile(target_real, "r") as zf:
        for info in zf.infolist():
            total_entries += 1
            raw_name = info.filename
            is_dir = info.is_dir()
            unix_mode = stat.S_IFMT(info.external_attr >> 16)
            is_symlink = unix_mode == stat.S_IFLNK
            is_encrypted = bool(info.flag_bits & 0x1)
            if is_encrypted:
                has_encrypted = True

            entry_uncomp = max(0, int(info.file_size))
            entry_comp = max(0, int(info.compress_size))
            total_uncompressed += entry_uncomp
            total_compressed += entry_comp

            bomb_reason = _check_archive_safety(
                total_uncompressed=total_uncompressed,
                total_compressed=max(file_size, total_compressed),
                entry_uncompressed=entry_uncomp,
                entry_compressed=entry_comp if entry_comp > 0 else 0,
            )
            if bomb_reason is not None:
                return {
                    "status": "ZIP_BOMB",
                    "bombDetected": True,
                    "archiveFormat": "zip",
                    "totalEntries": total_entries,
                    "totalCompressedBytes": max(file_size, total_compressed),
                    "totalUncompressedBytes": total_uncompressed,
                    "message": bomb_reason,
                }

            suspicious = _is_suspicious_member_path(raw_name, is_symlink)
            if suspicious:
                suspicious_count += 1

            if len(rows) < MAX_ARCHIVE_ROWS:
                rows.append(
                    {
                        "name": _sanitize_archive_member_name(raw_name),
                        "sizeBytes": entry_uncomp,
                        "compressedBytes": entry_comp,
                        "isDir": is_dir,
                        "isSymlink": is_symlink,
                        "isSuspicious": suspicious,
                        "isEncrypted": is_encrypted,
                    }
                )
            else:
                truncated = True

            if total_entries >= MAX_ARCHIVE_SCAN_ENTRIES:
                truncated = True
                break

    return {
        "status": "OK",
        "archiveFormat": "zip",
        "entries": rows,
        "totalEntries": total_entries,
        "totalCompressedBytes": file_size,
        "totalUncompressedBytes": total_uncompressed,
        "truncated": truncated,
        "suspiciousCount": suspicious_count,
        "hasEncryptedEntries": has_encrypted,
        "bombDetected": False,
    }


def _read_tar_toc(target_real: str, kind: str, file_size: int) -> dict[str, Any]:
    mode_map = {
        "tar": "r:",
        "tar.gz": "r:gz",
        "tar.bz2": "r:bz2",
        "tar.xz": "r:xz",
    }
    mode = mode_map.get(kind, "r:*")
    rows: list[dict[str, Any]] = []
    total_entries = 0
    total_uncompressed = 0
    suspicious_count = 0
    truncated = False
    started = time.monotonic()

    with tarfile.open(target_real, mode) as tf:
        while True:
            member = tf.next()
            if member is None:
                break
            total_entries += 1
            is_symlink = member.issym() or member.islnk()
            entry_size = max(0, int(member.size))
            total_uncompressed += entry_size

            bomb_reason = _check_archive_safety(
                total_uncompressed=total_uncompressed,
                total_compressed=file_size,
                entry_uncompressed=entry_size,
                entry_compressed=entry_size,
            )
            if bomb_reason is not None:
                return {
                    "status": "ZIP_BOMB",
                    "bombDetected": True,
                    "archiveFormat": kind,
                    "totalEntries": total_entries,
                    "totalCompressedBytes": file_size,
                    "totalUncompressedBytes": total_uncompressed,
                    "message": bomb_reason,
                }

            suspicious = _is_suspicious_member_path(member.name, is_symlink)
            if suspicious:
                suspicious_count += 1

            rows.append(
                {
                    "name": _sanitize_archive_member_name(member.name),
                    "sizeBytes": entry_size,
                    "compressedBytes": entry_size,
                    "isDir": member.isdir(),
                    "isSymlink": is_symlink,
                    "isSuspicious": suspicious,
                    "isEncrypted": False,
                }
            )

            if len(rows) >= MAX_ARCHIVE_ROWS or (time.monotonic() - started) > TAR_SCAN_MAX_SEC:
                if tf.next() is not None:
                    truncated = True
                break

    return {
        "status": "OK",
        "archiveFormat": kind,
        "entries": rows,
        "totalEntries": total_entries,
        "totalCompressedBytes": file_size,
        "totalUncompressedBytes": total_uncompressed,
        "truncated": truncated,
        "suspiciousCount": suspicious_count,
        "hasEncryptedEntries": False,
        "bombDetected": False,
    }


def cmd_archive_list(
    home_real: str,
    allowed_root: str,
    target_path: str,
    *,
    min_free_disk_bytes: int = MIN_FREE_DISK_BYTES,
    max_cache_bytes: int = SERVER_CACHE_MAX_BYTES,
) -> dict[str, Any]:
    def _do_archive_list(
        cache_root: str,
        _thumbs_dir: str,
        archive_dir: str,
        _zips_dir: str,
        target_real: str,
        st: os.stat_result,
        free_bytes: int,
    ) -> dict[str, Any]:
        kind = _detect_archive_kind(target_real)
        if kind is None:
            return {
                "status": "UNSUPPORTED",
                "freeBytes": free_bytes,
                "message": "Format arsip ini hanya menampilkan metadata; gunakan tombol Unduh.",
            }

        key_src = f"toc|{target_real}|{st.st_size}|{st.st_mtime_ns}".encode("utf-8")
        cache_key = hashlib.sha256(key_src).hexdigest()
        cache_file = os.path.join(archive_dir, f"{cache_key}.json")

        if os.path.isfile(cache_file) and not os.path.islink(cache_file):
            try:
                with open(cache_file, "r", encoding="utf-8") as fh:
                    cached_payload = json.load(fh)
                now_ns = time.time_ns()
                os.utime(cache_file, ns=(now_ns, now_ns))
                cached_payload["cached"] = True
                cached_payload["freeBytes"] = free_bytes
                return cached_payload
            except (OSError, json.JSONDecodeError):
                pass

        try:
            payload = (
                _read_zip_toc(target_real, st.st_size)
                if kind == "zip"
                else _read_tar_toc(target_real, kind, st.st_size)
            )
        except (zipfile.BadZipFile, tarfile.TarError, EOFError, zlib.error, lzma.LZMAError, OSError, ValueError) as exc:
            return {
                "status": "ERROR",
                "archiveFormat": kind,
                "freeBytes": free_bytes,
                "message": f"Daftar isi arsip gagal dibaca: {exc}",
            }

        payload["freeBytes"] = _get_free_bytes(cache_root)
        payload["cached"] = False
        if payload.get("status") == "OK":
            tmp_path = os.path.join(archive_dir, f"{cache_key}.tmp.{os.getpid()}.json")
            try:
                with open(tmp_path, "w", encoding="utf-8") as fh:
                    json.dump(payload, fh, ensure_ascii=True, separators=(",", ":"))
                os.chmod(tmp_path, 0o600)
                os.replace(tmp_path, cache_file)
            finally:
                if os.path.exists(tmp_path):
                    try:
                        os.unlink(tmp_path)
                    except OSError:
                        pass
        return payload

    return _run_locked_target_operation(
        home_real,
        allowed_root,
        target_path,
        min_free_disk_bytes=min_free_disk_bytes,
        max_cache_bytes=max_cache_bytes,
        callback=_do_archive_list,
    )


def _collect_zip_sources(
    target_real: str,
    *,
    include_hidden: bool,
    max_files: int,
    max_source_bytes: int,
) -> Tuple[list[Tuple[str, str]], int, int]:
    """Menelusuri folder secara rekursif tanpa mengikuti symlink dengan batas jumlah & byte ketat."""
    files: list[Tuple[str, str]] = []
    total_bytes = 0
    skipped_symlinks = 0
    seen_dirs = {target_real}
    stack: list[Tuple[str, str]] = [(target_real, "")]

    while stack:
        cur_dir, rel_dir = stack.pop()
        with os.scandir(cur_dir) as it:
            entries = sorted(it, key=lambda e: e.name)
        subdirs: list[Tuple[str, str]] = []
        for entry in entries:
            name = entry.name
            if name == ".ssh":
                continue
            is_hidden = name.startswith(".")
            if not include_hidden and (is_hidden or name in HEAVY_PROJECT_DIRS):
                continue
            try:
                st = entry.stat(follow_symlinks=False)
            except FileNotFoundError:
                continue
            if stat.S_ISLNK(st.st_mode):
                skipped_symlinks += 1
                continue
            rel_posix = f"{rel_dir}/{name}" if rel_dir else name
            if stat.S_ISDIR(st.st_mode):
                real_child = os.path.realpath(entry.path)
                if real_child in seen_dirs or not real_child.startswith(target_real + "/"):
                    skipped_symlinks += 1
                    continue
                seen_dirs.add(real_child)
                subdirs.append((entry.path, rel_posix))
            elif stat.S_ISREG(st.st_mode):
                total_bytes += int(st.st_size)
                if len(files) >= max_files:
                    raise ExportValidationError(
                        "TOO_LARGE",
                        f"Jumlah file melebihi batas ZIP server ({max_files} file); gunakan unduhan rekursif.",
                    )
                if total_bytes > max_source_bytes:
                    raise ExportValidationError(
                        "TOO_LARGE",
                        "Total ukuran folder melebihi batas ZIP server 200 MB; gunakan unduhan rekursif.",
                    )
                safe_rel = "/".join(
                    _sanitize_archive_member_name(seg) or "item"
                    for seg in rel_posix.split("/")
                )
                files.append((entry.path, safe_rel))
        for child in reversed(subdirs):
            stack.append(child)

    return files, total_bytes, skipped_symlinks


def cmd_zip(
    home_real: str,
    allowed_root: str,
    target_dir: str,
    *,
    include_hidden: bool = False,
    min_free_disk_bytes: int = MIN_FREE_DISK_BYTES,
    max_cache_bytes: int = SERVER_CACHE_MAX_BYTES,
    max_files: int = MAX_ZIP_FILES,
    max_source_bytes: int = MAX_ZIP_SOURCE_BYTES,
) -> dict[str, Any]:
    def _do_zip(
        cache_root: str,
        thumbs_dir: str,
        archive_dir: str,
        zips_dir: str,
        target_real: str,
        _st: os.stat_result,
        free_bytes: int,
    ) -> dict[str, Any]:
        try:
            items, total_bytes, skipped_symlinks = _collect_zip_sources(
                target_real,
                include_hidden=include_hidden,
                max_files=max_files,
                max_source_bytes=max_source_bytes,
            )
        except ExportValidationError as exc:
            return {
                "status": exc.status,
                "freeBytes": free_bytes,
                "message": exc.message,
            }

        if not items:
            return {
                "status": "ERROR",
                "skippedSymlinks": skipped_symlinks,
                "freeBytes": free_bytes,
                "message": "Folder tidak berisi file reguler yang dapat dikemas ke ZIP.",
            }

        min_required_free = max(min_free_disk_bytes, total_bytes + (32 * 1024 * 1024))
        if free_bytes < min_required_free:
            return {
                "status": "NO_SPACE",
                "freeBytes": free_bytes,
                "message": "Ruang disk server tidak mencukupi untuk menulis file ZIP sementara.",
            }

        prune_cache(
            thumbs_dir,
            archive_dir,
            zips_dir,
            max_cache_bytes=max(0, max_cache_bytes - total_bytes),
        )

        folder_label = _sanitize_archive_member_name(os.path.basename(target_real)) or "outbox_folder"
        key_seed = f"zip|{target_real}|{time.time_ns()}|{os.getpid()}".encode("utf-8")
        zip_key = hashlib.sha256(key_seed).hexdigest()[:32]
        zip_path = os.path.join(zips_dir, f"export_{zip_key}.zip")
        tmp_path = os.path.join(zips_dir, f"export_{zip_key}.tmp.{os.getpid()}.zip")

        try:
            with zipfile.ZipFile(
                tmp_path,
                mode="w",
                compression=zipfile.ZIP_STORED,
                allowZip64=True,
            ) as zf:
                for abs_src, rel_arc in items:
                    st_live = os.lstat(abs_src)
                    if stat.S_ISLNK(st_live.st_mode) or not stat.S_ISREG(st_live.st_mode):
                        continue
                    zf.write(abs_src, arcname=f"{folder_label}/{rel_arc}")

            os.chmod(tmp_path, 0o600)
            os.replace(tmp_path, zip_path)
            zip_bytes = os.path.getsize(zip_path)
            return {
                "status": "OK",
                "zipPath": zip_path,
                "fileCount": len(items),
                "totalBytes": total_bytes,
                "zipBytes": zip_bytes,
                "skippedSymlinks": skipped_symlinks,
                "suggestedName": f"{folder_label}.zip",
                "freeBytes": _get_free_bytes(cache_root),
            }
        except OSError as exc:
            return {
                "status": "ERROR",
                "freeBytes": _get_free_bytes(cache_root),
                "message": f"Gagal membuat arsip ZIP_STORED: {exc}",
            }
        finally:
            if os.path.exists(tmp_path):
                try:
                    os.unlink(tmp_path)
                except OSError:
                    pass

    return _run_locked_target_operation(
        home_real,
        allowed_root,
        target_dir,
        min_free_disk_bytes=min_free_disk_bytes,
        max_cache_bytes=max_cache_bytes,
        expect_directory=True,
        callback=_do_zip,
    )


def cmd_cleanup_zip(home_real: str, zip_path: str) -> dict[str, Any]:
    cache_root, _, _, zips_dir, _ = _resolve_cache_layout(home_real)
    _, norm_zip = _validate_normalized_path(zip_path, allow_leaf_controls=False)
    zips_real = os.path.realpath(zips_dir)
    if os.path.dirname(norm_zip) != zips_real or not norm_zip.endswith(".zip"):
        raise ExportValidationError(
            "CONTAINMENT",
            "Penghapusan ZIP sementara hanya diizinkan di dalam ~/.cache/roxterm-export/zips/.",
        )

    try:
        st = os.lstat(norm_zip)
    except FileNotFoundError:
        return {
            "status": "OK",
            "deleted": False,
            "freeBytes": _get_free_bytes(cache_root),
        }

    if stat.S_ISLNK(st.st_mode):
        raise ExportValidationError("SYMLINK_BLOCKED", "Symlink tidak boleh dihapus oleh cleanup-zip.")
    if not stat.S_ISREG(st.st_mode):
        raise ExportValidationError("ERROR", "Target cleanup-zip bukan berkas reguler.")

    os.unlink(norm_zip)
    return {
        "status": "OK",
        "deleted": True,
        "freeBytes": _get_free_bytes(cache_root),
    }


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="RoxTerm lightweight server export helper")
    sub = parser.add_subparsers(dest="cmd", required=True)

    sub.add_parser("version")
    sub.add_parser("prune")

    p_thumb = sub.add_parser("thumb")
    p_thumb.add_argument("--root", required=True)
    p_thumb.add_argument("--target", required=False)
    p_thumb.add_argument("--target-b64", required=False)

    p_arch = sub.add_parser("archive-list")
    p_arch.add_argument("--root", required=True)
    p_arch.add_argument("--target", required=False)
    p_arch.add_argument("--target-b64", required=False)

    p_zip = sub.add_parser("zip")
    p_zip.add_argument("--root", required=True)
    p_zip.add_argument("--target", required=False)
    p_zip.add_argument("--target-b64", required=False)
    p_zip.add_argument("--include-hidden", action="store_true", default=False)

    p_clean_zip = sub.add_parser("cleanup-zip")
    p_clean_zip.add_argument("--zip-path", required=False)
    p_clean_zip.add_argument("--zip-path-b64", required=False)

    args = parser.parse_args(argv)
    home_real = os.path.realpath(Path.home())

    try:
        if args.cmd == "version":
            payload = cmd_version(home_real)
        elif args.cmd == "prune":
            payload = cmd_prune(home_real)
        elif args.cmd == "thumb":
            decoded_target = _decode_target_arg(args.target, args.target_b64)
            payload = cmd_thumb(home_real, args.root, decoded_target)
        elif args.cmd == "archive-list":
            decoded_target = _decode_target_arg(args.target, args.target_b64)
            payload = cmd_archive_list(home_real, args.root, decoded_target)
        elif args.cmd == "zip":
            decoded_target = _decode_target_arg(args.target, args.target_b64)
            payload = cmd_zip(
                home_real,
                args.root,
                decoded_target,
                include_hidden=bool(args.include_hidden),
            )
        elif args.cmd == "cleanup-zip":
            decoded_zip = _decode_target_arg(args.zip_path, args.zip_path_b64)
            payload = cmd_cleanup_zip(home_real, decoded_zip)
        else:
            payload = {"status": "ERROR", "message": f"Subperintah tidak dikenal: {args.cmd}"}
    except ExportValidationError as exc:
        payload = {"status": exc.status, "message": exc.message}
    except Exception as exc:
        payload = {"status": "ERROR", "message": f"Kesalahan server export: {exc}"}

    print(json.dumps(payload, ensure_ascii=True, separators=(",", ":")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
