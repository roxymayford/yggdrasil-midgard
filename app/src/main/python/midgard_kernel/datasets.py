"""Pemuat dataset CSV lokal 100% offline dan hook seaborn.load_dataset untuk Midgard."""

import os
import re

_data_dir = None
_hooks_installed = False

_SAFE_DATASET_NAME = re.compile(r"^[A-Za-z0-9._-]+$")


def set_data_dir(data_dir):
    """Menetapkan direktori lokal dataset CSV untuk sesi kernel aktif."""
    global _data_dir
    _data_dir = data_dir
    if data_dir:
        os.makedirs(data_dir, exist_ok=True)


def get_data_dir():
    return _data_dir


def list_datasets():
    """Mengembalikan daftar nama dataset CSV lokal yang tersedia secara offline."""
    if not _data_dir or not os.path.isdir(_data_dir):
        return []
    names = []
    for entry in os.listdir(_data_dir):
        if entry.lower().endswith(".csv") and not entry.startswith("."):
            names.append(entry[:-4])
    return sorted(names)


def resolve_dataset_path(name):
    """Memvalidasi nama dataset dan mengembalikan path file CSV lokal yang aman."""
    if not _data_dir:
        raise RuntimeError("Direktori data Midgard belum diinisialisasi.")
    if not isinstance(name, str) or not name.strip():
        raise ValueError("Nama dataset tidak boleh kosong.")

    cleaned = name.strip()
    if cleaned.lower().endswith(".csv"):
        stem = cleaned[:-4]
    else:
        stem = cleaned

    if "/" in cleaned or "\\" in cleaned or ".." in cleaned or not _SAFE_DATASET_NAME.match(stem):
        raise ValueError(f"Nama dataset tidak valid: {name!r}")

    candidate = os.path.join(_data_dir, f"{stem}.csv")
    real_base = os.path.realpath(_data_dir)
    real_target = os.path.realpath(candidate)
    if not (real_target == real_base or real_target.startswith(real_base + os.sep)):
        raise ValueError(f"Path dataset berada di luar direktori data lokal: {name!r}")

    if not os.path.isfile(real_target):
        available = list_datasets()
        avail_msg = ", ".join(available) if available else "(belum ada CSV lokal)"
        raise FileNotFoundError(
            f"Dataset '{name}' tidak tersedia offline. Dataset lokal tersedia: {avail_msg}. "
            "Import CSV lewat menu SAF atau pakai midgard.load_dataset(nama)."
        )
    return real_target


def load_dataset(name, **kwargs):
    """Membaca dataset CSV lokal dari folder data Midgard menggunakan pandas.read_csv."""
    import pandas as pd

    path = resolve_dataset_path(name)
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
