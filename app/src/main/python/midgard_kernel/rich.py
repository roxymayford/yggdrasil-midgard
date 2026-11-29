"""Formatter output kaya (tabel DataFrame/Series, teks, dan plot PNG matplotlib) untuk Midgard."""

import os
import re
import time

MAX_TABLE_ROWS = 100
MAX_TABLE_COLS = 50
MAX_TEXT_PLAIN_CHARS = 64_000


def _truncate_text(text, max_chars=MAX_TEXT_PLAIN_CHARS):
    if len(text) <= max_chars:
        return text
    return text[:max_chars] + f"\n... [dipotong, total {len(text)} karakter]"


def _format_cell_value(value):
    if value is None:
        return ""
    text = str(value)
    if len(text) > 256:
        return text[:253] + "..."
    return text


def _is_default_range_index(index, pd_mod):
    return (
        isinstance(index, pd_mod.RangeIndex)
        and index.start == 0
        and index.step == 1
        and index.name is None
    )


def format_object(obj):
    """Mengubah objek Python menjadi representasi terstruktur untuk UI dan .ipynb."""
    try:
        import pandas as pd
    except ImportError:
        pd = None

    if pd is not None and isinstance(obj, (pd.DataFrame, pd.Series)):
        if isinstance(obj, pd.Series):
            col_name = obj.name if obj.name is not None else "value"
            df = obj.to_frame(name=col_name)
        else:
            df = obj

        total_rows, total_cols = df.shape
        sub = df.iloc[:MAX_TABLE_ROWS, :MAX_TABLE_COLS]
        truncated = bool(total_rows > MAX_TABLE_ROWS or total_cols > MAX_TABLE_COLS)

        include_index = not _is_default_range_index(sub.index, pd)
        col_names = [str(c) for c in sub.columns]
        if include_index:
            idx_label = str(sub.index.name) if sub.index.name is not None else "index"
            columns = [idx_label] + col_names
            rows = [
                [_format_cell_value(idx)] + [_format_cell_value(v) for v in row]
                for idx, row in zip(sub.index, sub.itertuples(index=False, name=None))
            ]
        else:
            columns = col_names
            rows = [
                [_format_cell_value(v) for v in row]
                for row in sub.itertuples(index=False, name=None)
            ]

        text_html = None
        try:
            text_html = sub.to_html(max_rows=MAX_TABLE_ROWS, max_cols=MAX_TABLE_COLS)
        except Exception:
            text_html = None

        return {
            "kind": "table",
            "columns": columns,
            "rows": rows,
            "total_rows": int(total_rows),
            "total_cols": int(total_cols),
            "truncated": truncated,
            "text_plain": _truncate_text(repr(obj)),
            "text_html": text_html,
        }

    return {
        "kind": "text",
        "text_plain": _truncate_text(repr(obj)),
    }


def save_open_figures(plot_dir, cell_id, exec_count=0):
    """Menyimpan seluruh figure matplotlib yang terbuka sebagai PNG lalu menutupnya."""
    if not plot_dir:
        return []
    try:
        import matplotlib.pyplot as plt
    except ImportError:
        return []

    fignums = list(plt.get_fignums())
    if not fignums:
        return []

    os.makedirs(plot_dir, exist_ok=True)
    safe_cell_id = re.sub(r"[^A-Za-z0-9_-]", "_", str(cell_id or "cell"))[:48] or "cell"
    stamp = int(time.monotonic() * 1000)
    saved_paths = []
    try:
        for idx, fig_num in enumerate(fignums):
            fig = plt.figure(fig_num)
            filename = f"{safe_cell_id}_{exec_count}_{stamp}_{idx}.png"
            out_path = os.path.join(plot_dir, filename)
            fig.savefig(out_path, format="png", dpi=100, bbox_inches="tight")
            saved_paths.append(out_path)
    finally:
        plt.close("all")
    return saved_paths
