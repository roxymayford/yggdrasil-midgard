"""Pemuat dataset CSV dan Excel lokal 100% offline serta hook seaborn.load_dataset untuk Midgard."""

import os
import re

_data_dir = None
_hooks_installed = False

SUPPORTED_EXTENSIONS = (".csv", ".xlsx", ".xls")
_SAFE_DATASET_NAME = re.compile(r"^[A-Za-z0-9._-]+$")


def set_data_dir(data_dir):
    """Menetapkan direktori lokal dataset CSV/Excel untuk sesi kernel aktif."""
    global _data_dir
    _data_dir = data_dir
    if data_dir:
        os.makedirs(data_dir, exist_ok=True)


def get_data_dir():
    return _data_dir


def list_dataset_files(extensions=None):
    """Mengembalikan daftar nama berkas dataset lokal (beserta ekstensi) yang tersedia."""
    if not _data_dir or not os.path.isdir(_data_dir):
        return []
    allowed = tuple(ext.lower() for ext in (extensions or SUPPORTED_EXTENSIONS))
    files = []
    for entry in os.listdir(_data_dir):
        if entry.startswith("."):
            continue
        lower = entry.lower()
        if any(lower.endswith(ext) for ext in allowed):
            files.append(entry)
    return sorted(files)


def list_datasets():
    """Mengembalikan daftar stem nama dataset lokal (CSV/Excel) yang tersedia secara offline."""
    stems = set()
    for entry in list_dataset_files():
        lower = entry.lower()
        for ext in SUPPORTED_EXTENSIONS:
            if lower.endswith(ext):
                stems.add(entry[: -len(ext)])
                break
    return sorted(stems)


def _split_name_and_ext(cleaned):
    lower = cleaned.lower()
    for ext in SUPPORTED_EXTENSIONS:
        if lower.endswith(ext):
            return cleaned[: -len(ext)], ext
    return cleaned, None


def resolve_dataset_path(name):
    """Memvalidasi nama dataset dan mengembalikan path berkas CSV/Excel lokal yang aman."""
    if not _data_dir:
        raise RuntimeError("Direktori data Midgard belum diinisialisasi.")
    if not isinstance(name, str) or not name.strip():
        raise ValueError("Nama dataset tidak boleh kosong.")

    cleaned = name.strip()
    stem, explicit_ext = _split_name_and_ext(cleaned)

    if "/" in cleaned or "\\" in cleaned or ".." in cleaned or not _SAFE_DATASET_NAME.match(stem):
        raise ValueError(f"Nama dataset tidak valid: {name!r}")

    candidates = (
        [f"{stem}{explicit_ext}"]
        if explicit_ext is not None
        else [f"{stem}{ext}" for ext in SUPPORTED_EXTENSIONS]
    )

    real_base = os.path.realpath(_data_dir)
    first_real_target = None
    for candidate_name in candidates:
        candidate = os.path.join(_data_dir, candidate_name)
        real_target = os.path.realpath(candidate)
        if not (real_target == real_base or real_target.startswith(real_base + os.sep)):
            raise ValueError(f"Path dataset berada di luar direktori data lokal: {name!r}")
        if first_real_target is None:
            first_real_target = real_target
        if os.path.isfile(real_target):
            return real_target

    available = list_dataset_files()
    avail_msg = ", ".join(available) if available else "(belum ada dataset lokal)"
    raise FileNotFoundError(
        f"Dataset '{name}' tidak tersedia offline. Dataset lokal tersedia: {avail_msg}. "
        "Import CSV/Excel lewat menu SAF atau pakai midgard.load_dataset(nama)."
    )


def load_dataset(name, **kwargs):
    """Membaca dataset CSV atau Excel lokal dari folder data Midgard."""
    import pandas as pd

    path = resolve_dataset_path(name)
    lower = path.lower()
    if lower.endswith((".xlsx", ".xls")):
        return pd.read_excel(path, **kwargs)
    return pd.read_csv(path, **kwargs)


def _offline_seaborn_load_dataset(name, cache=True, data_home=None, **kws):
    return load_dataset(name, **kws)


def install_offline_hooks():
    """Mengganti seaborn.load_dataset agar membaca dataset lokal tanpa akses internet."""
    global _hooks_installed
    if _hooks_installed:
        return True
    try:
        import seaborn as sns
    except ImportError:
        return False

    if not hasattr(sns, "_midgard_orig_load_dataset"):
        sns._midgard_orig_load_dataset = sns.load_dataset
    sns.load_dataset = _offline_seaborn_load_dataset
    _hooks_installed = True
    return True
