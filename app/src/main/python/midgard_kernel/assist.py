"""Mesin introspeksi kode Python & panduan parameter gaya Colab/Jupyter untuk Midgard."""

import builtins
import importlib
import importlib.util
import inspect
import json
import keyword
import math
import os
import pkgutil
import re
import sys

from midgard_kernel import datasets

_SAFE_TOP_LEVEL_PACKAGES = frozenset(
    {
        "collections",
        "datetime",
        "functools",
        "itertools",
        "json",
        "math",
        "matplotlib",
        "midgard",
        "numpy",
        "os",
        "pandas",
        "pathlib",
        "random",
        "re",
        "scikit_learn",
        "scipy",
        "seaborn",
        "sklearn",
        "statistics",
        "time",
    }
)

_PRIORITY_PACKAGES = (
    "numpy",
    "pandas",
    "scipy",
    "sklearn",
    "matplotlib",
    "seaborn",
    "midgard",
    "math",
    "json",
    "re",
    "datetime",
    "pathlib",
    "collections",
    "itertools",
    "statistics",
    "random",
    "os",
)

_FROM_MODULE_DOT_RE = re.compile(
    r"^\s*from\s+([A-Za-z_][\w.]*)\.([A-Za-z_]\w*)?$"
)
_FROM_IMPORT_RE = re.compile(
    r"^\s*from\s+([A-Za-z_][\w.]*)\s+import\s+(?:\(\s*)?(?:.*,\s*)?([A-Za-z_]\w*)?$"
)
_IMPORT_RE = re.compile(
    r"^\s*import\s+(?:.*,\s*)?([A-Za-z_][\w.]*)?$"
)
_DOT_ATTR_RE = re.compile(r"([A-Za-z_][\w]*(?:\.[A-Za-z_]\w*)*)\.([A-Za-z_]\w*)?$")
_IDENT_TAIL_RE = re.compile(r"(?<![.\w])([A-Za-z_]\w*)$")
_CALLABLE_BEFORE_PAREN_RE = re.compile(r"([A-Za-z_][\w]*(?:\.[A-Za-z_]\w*)*)\s*$")
_PARAM_KW_PREFIX_RE = re.compile(r"^\s*([A-Za-z_]\w*)?$")
_PARAM_ASSIGNED_RE = re.compile(r"^\s*([A-Za-z_]\w*)\s*=")
_TAIL_EXPR_RE = re.compile(r"([A-Za-z_][\w]*(?:\.[A-Za-z_]\w*)*)\s*$")
_KW_ASSIGN_HEAD_RE = re.compile(r"^\s*([A-Za-z_]\w*)\s*=\s*$")
_DATA_KWARG_RE = re.compile(r"\bdata\s*=\s*([A-Za-z_][\w.]*)")
_FIRST_STRING_ARG_RE = re.compile(r"\(\s*['\"]([^'\"]+)['\"]")

_DATA_LOAD_CALLS = frozenset({"read_csv", "read_excel", "load_dataset"})
_FILE_PARAM_NAMES = frozenset({"filepath_or_buffer", "io", "name"})
_COLUMN_KW_NAMES = frozenset(
    {
        "columns",
        "usecols",
        "subset",
        "x",
        "y",
        "hue",
        "size",
        "style",
        "col",
        "row",
        "by",
        "on",
        "left_on",
        "right_on",
        "index",
        "values",
        "vars",
        "id_vars",
        "value_vars",
        "target",
    }
)
_FIRST_ARG_COLUMN_METHODS = frozenset(
    {
        "groupby",
        "sort_values",
        "drop",
        "set_index",
        "value_counts",
        "nlargest",
        "nsmallest",
        "pivot_table",
        "melt",
    }
)
_NON_DF_HEADS = frozenset({"np", "pd", "sns", "plt", "sp", "stats", "os", "json", "re", "math"})


def _parse_aliases(code):
    """Mengekstrak alias `import X as Y` dan `from A import B as C` secara statis tanpa eksekusi."""
    aliases = {}
    from_aliases = {}
    for raw_line in (code or "").splitlines():
        stripped = raw_line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        if stripped.startswith("import "):
            rest = stripped[7:].split("#", 1)[0]
            for part in rest.split(","):
                item = part.strip()
                if not item:
                    continue
                if " as " in item:
                    mod_name, alias = [s.strip() for s in item.split(" as ", 1)]
                    if alias.isidentifier():
                        aliases[alias] = mod_name
                else:
                    root = item.split(".", 1)[0].strip()
                    if root.isidentifier():
                        aliases[root] = root
        elif stripped.startswith("from ") and " import " in stripped:
            header, imports_part = stripped[5:].split(" import ", 1)
            mod_name = header.strip()
            imports_part = imports_part.split("#", 1)[0]
            for part in imports_part.split(","):
                item = part.strip()
                if not item or item == "*":
                    continue
                if " as " in item:
                    orig, alias = [s.strip() for s in item.split(" as ", 1)]
                    if orig.isidentifier() and alias.isidentifier():
                        from_aliases[alias] = (mod_name, orig)
                elif item.isidentifier():
                    from_aliases[item] = (mod_name, item)
    return aliases, from_aliases


def _safe_import_module(mod_path):
    if not mod_path:
        return None
    if mod_path in sys.modules:
        return sys.modules[mod_path]
    root = mod_path.split(".", 1)[0]
    if root not in _SAFE_TOP_LEVEL_PACKAGES:
        return None
    try:
        return importlib.import_module(mod_path)
    except Exception:
        return None


def _resolve_dotted_object(expr, namespace, aliases, from_aliases):
    parts = [p for p in expr.split(".") if p]
    if not parts:
        return None

    head = parts[0]
    obj = None
    start_idx = 1

    if namespace and head in namespace:
        obj = namespace[head]
    elif head in aliases:
        mapped_path = aliases[head]
        obj = _safe_import_module(mapped_path)
    elif head in from_aliases:
        mod_path, attr_name = from_aliases[head]
        mod_obj = _safe_import_module(mod_path)
        if mod_obj is not None:
            obj = getattr(mod_obj, attr_name, None)
            if obj is None:
                obj = _safe_import_module(f"{mod_path}.{attr_name}")
    else:
        obj = _safe_import_module(head)
        if obj is None and hasattr(builtins, head):
            obj = getattr(builtins, head)

    if obj is None:
        return None

    for part in parts[start_idx:]:
        if inspect.ismodule(obj):
            next_obj = getattr(obj, part, None)
            if next_obj is None:
                mod_name = getattr(obj, "__name__", None)
                if mod_name:
                    next_obj = _safe_import_module(f"{mod_name}.{part}")
            obj = next_obj
        else:
            try:
                next_obj = inspect.getattr_static(obj, part)
            except AttributeError:
                next_obj = None
            obj = next_obj
        if obj is None:
            return None
    return obj


def _summarize_doc(obj):
    try:
        doc = inspect.getdoc(obj) or ""
    except Exception:
        doc = ""
    if not doc:
        return ""
    for paragraph in doc.split("\n\n"):
        clean = " ".join(paragraph.strip().split())
        if clean:
            if len(clean) > 180:
                return clean[:177] + "..."
            return clean
    return ""


def _classify_object(obj):
    if obj is None:
        return "var"
    if inspect.ismodule(obj):
        return "mod"
    if inspect.isclass(obj):
        return "cls"
    if callable(obj):
        return "fn"
    return "var"


def _iter_submodules(mod_path):
    try:
        spec = importlib.util.find_spec(mod_path)
    except Exception:
        return []
    if spec is None or not spec.submodule_search_locations:
        return []
    names = []
    try:
        for mod_info in pkgutil.iter_modules(spec.submodule_search_locations):
            names.append(mod_info.name)
    except Exception:
        return []
    return sorted(set(names))


def _is_dataframe_like(obj):
    if obj is None or inspect.ismodule(obj) or inspect.isclass(obj):
        return False
    try:
        cols_attr = inspect.getattr_static(obj, "columns", None)
        iloc_attr = inspect.getattr_static(obj, "iloc", None)
        if cols_attr is not None or iloc_attr is not None:
            return hasattr(obj, "columns") and hasattr(obj, "iloc")
        return hasattr(obj, "columns") and hasattr(obj, "iloc")
    except Exception:
        return False


def _format_sample_cell(val):
    if val is None:
        return ""
    if isinstance(val, float) and math.isnan(val):
        return ""
    text = " ".join(str(val).strip().split())
    if not text or text.lower() in ("nan", "nat", "<na>", "none"):
        return ""
    return text[:13] + "..." if len(text) > 16 else text


def _extract_col_detail(df_obj, col_name, prefix_label=None):
    dtype_label = ""
    samples = []
    try:
        dtypes = getattr(df_obj, "dtypes", None)
        if dtypes is not None:
            try:
                dtype_val = dtypes[col_name]
                dtype_label = str(dtype_val)
            except Exception:
                dtype_label = ""
        series = df_obj[col_name]
        head_obj = series.iloc[:3] if hasattr(series, "iloc") else series[:3]
        raw_vals = list(head_obj)
        seen_samples = set()
        for v in raw_vals:
            formatted = _format_sample_cell(v)
            if formatted and formatted not in seen_samples:
                seen_samples.add(formatted)
                samples.append(formatted)
                if len(samples) >= 2:
                    break
    except Exception:
        pass

    if dtype_label and samples:
        return f"{dtype_label} • {', '.join(samples)}"
    if samples:
        return ", ".join(samples)
    if dtype_label:
        return dtype_label
    return f"kolom {prefix_label}" if prefix_label else "kolom DataFrame"


def _scan_editor_snapshot(code, cursor):
    """Memindai stack kurung dan status kutipan string hingga `cursor` dalam satu pass."""
    stack = []
    i = 0
    limit = min(max(0, cursor), len(code))
    active_quote = None
    quote_open_pos = -1
    quote_content_start = -1
    in_triple_single = False
    in_triple_double = False
    in_comment = False

    while i < limit:
        ch = code[i]
        if in_comment:
            if ch == "\n":
                in_comment = False
            i += 1
            continue
        if in_triple_single:
            if code[i : i + 3] == "'''":
                in_triple_single = False
                i += 3
            else:
                i += 1
            continue
        if in_triple_double:
            if code[i : i + 3] == '"""':
                in_triple_double = False
                i += 3
            else:
                i += 1
            continue
        if active_quote == "'":
            if ch == "\\":
                i += 2
            elif ch == "'":
                active_quote = None
                i += 1
            else:
                i += 1
            continue
        if active_quote == '"':
            if ch == "\\":
                i += 2
            elif ch == '"':
                active_quote = None
                i += 1
            else:
                i += 1
            continue

        if ch == "#":
            in_comment = True
            i += 1
            continue
        if code[i : i + 3] == "'''":
            in_triple_single = True
            i += 3
            continue
        if code[i : i + 3] == '"""':
            in_triple_double = True
            i += 3
            continue
        if ch in ("'", '"'):
            active_quote = ch
            quote_open_pos = i
            quote_content_start = i + 1
            i += 1
            continue

        if ch in "([{":
            stack.append([ch, i, 0, i + 1])
        elif ch in ")]}" and stack:
            expected = {"(": ")", "[": "]", "{": "}"}[stack[-1][0]]
            if ch == expected:
                stack.pop()
        elif ch == "," and stack:
            stack[-1][2] += 1
            stack[-1][3] = i + 1
        i += 1

    normalized_quote = None if (in_triple_single or in_triple_double) else active_quote
    return {
        "stack": stack,
        "active_quote": normalized_quote,
        "quote_open_pos": quote_open_pos,
        "quote_content_start": quote_content_start,
        "in_comment": in_comment or in_triple_single or in_triple_double,
        "limit": limit,
    }


def _scan_call_context(code, cursor, scan=None):
    """Memindai stack kurung ke depan hingga `cursor` untuk menemukan panggilan fungsi pembungkus."""
    snap = scan if scan is not None else _scan_editor_snapshot(code, cursor)
    if snap["in_comment"]:
        return None
    call_frames = [frame for frame in snap["stack"] if frame[0] == "("]
    if not call_frames:
        return None

    _, open_pos, comma_count, last_arg_start = call_frames[-1]
    prefix_before_paren = code[:open_pos]
    m_callable = _CALLABLE_BEFORE_PAREN_RE.search(prefix_before_paren)
    if not m_callable:
        return None

    callable_name = m_callable.group(1)
    # Hindari mendeteksi header definisi fungsi `def foo(` sebagai panggilan
    line_before = prefix_before_paren[: m_callable.start(1)].rstrip()
    if line_before.endswith("def") or line_before.endswith("class"):
        return None

    arg_end = (
        snap["quote_open_pos"]
        if snap["active_quote"] is not None and snap["quote_open_pos"] >= last_arg_start
        else snap["limit"]
    )
    current_arg_slice = code[last_arg_start : max(last_arg_start, arg_end)]
    return {
        "callable_name": callable_name,
        "comma_count": comma_count,
        "arg_slice": current_arg_slice,
        "last_arg_start": last_arg_start,
    }


def _match_rank(candidate, typed):
    if not typed:
        return 0
    if candidate.startswith(typed):
        return 0
    cand_low = candidate.lower()
    typed_low = typed.lower()
    if cand_low.startswith(typed_low):
        return 1
    if typed_low in cand_low:
        return 2
    return -1


def _build_quoted_item(label, raw_value, kind, detail, quote_char, next_char):
    if quote_char is not None:
        insert_text = raw_value if next_char == quote_char else f"{raw_value}{quote_char}"
    else:
        insert_text = f"'{raw_value}'"
    return {
        "label": label,
        "insert_text": insert_text,
        "kind": kind,
        "detail": detail,
        "cursor_back": 0,
    }


def _list_dataset_candidates_for_call(method_name):
    if method_name == "read_csv":
        exts = (".csv",)
    elif method_name == "read_excel":
        exts = (".xlsx", ".xls")
    else:
        exts = datasets.SUPPORTED_EXTENSIONS

    files = list(datasets.list_dataset_files(extensions=exts))
    try:
        cwd = os.getcwd()
        data_dir = datasets.get_data_dir()
        if cwd and os.path.isdir(cwd) and (not data_dir or os.path.realpath(cwd) != os.path.realpath(data_dir)):
            seen_files = set(files)
            for entry in sorted(os.listdir(cwd)):
                if entry.startswith(".") or entry in seen_files:
                    continue
                if any(entry.lower().endswith(ext) for ext in exts) and os.path.isfile(os.path.join(cwd, entry)):
                    files.append(entry)
                    seen_files.add(entry)
    except Exception:
        pass

    results = []
    seen_vals = set()
    for fname in sorted(files, key=str.lower):
        if method_name == "load_dataset":
            stem = fname
            for ext in datasets.SUPPORTED_EXTENSIONS:
                if fname.lower().endswith(ext):
                    stem = fname[: -len(ext)]
                    break
            val = stem
        else:
            val = fname
        if val not in seen_vals:
            seen_vals.add(val)
            ext_label = fname.rsplit(".", 1)[-1].upper() if "." in fname else "DATA"
            results.append((val, f"berkas {ext_label}"))
    return results


def _try_file_suggestions(src, cur, next_char, snap):
    if snap["in_comment"] or not snap["stack"]:
        return None
    top = snap["stack"][-1]
    if top[0] != "(":
        return None

    _, open_pos, comma_count, last_arg_start = top
    m_callable = _CALLABLE_BEFORE_PAREN_RE.search(src[:open_pos])
    if not m_callable:
        return None
    method_name = m_callable.group(1).rsplit(".", 1)[-1]
    if method_name not in _DATA_LOAD_CALLS:
        return None

    quote_char = snap["active_quote"]
    if quote_char is not None:
        if snap["quote_open_pos"] < last_arg_start:
            return None
        arg_prefix = src[last_arg_start : snap["quote_open_pos"]].strip()
    else:
        arg_prefix = src[last_arg_start:cur].strip()

    if not arg_prefix:
        is_file_arg = comma_count == 0
    else:
        m_kw = _KW_ASSIGN_HEAD_RE.match(arg_prefix)
        is_file_arg = m_kw is not None and m_kw.group(1) in _FILE_PARAM_NAMES
    if not is_file_arg:
        return None

    typed = src[snap["quote_content_start"] : cur] if quote_char is not None else ""
    replace_start = snap["quote_content_start"] if quote_char is not None else cur

    candidates = _list_dataset_candidates_for_call(method_name)
    scored = []
    for val, detail in candidates:
        rank = _match_rank(val, typed)
        if rank >= 0:
            scored.append((rank, val.lower(), val, detail))
    scored.sort(key=lambda item: (item[0], item[1]))

    items = [
        _build_quoted_item(val, val, "file", detail, quote_char, next_char)
        for _, _, val, detail in scored[:32]
    ]
    return replace_start, items


def _resolve_df_from_call_frame(src, call_frame, arg_check_pos):
    _, open_pos, comma_count, last_arg_start = call_frame
    before_paren = src[:open_pos]
    m_callable = _CALLABLE_BEFORE_PAREN_RE.search(before_paren)
    if not m_callable:
        return False, None
    callable_name = m_callable.group(1)
    before_callable = before_paren[: m_callable.start(1)].rstrip()
    if before_callable.endswith("def") or before_callable.endswith("class"):
        return False, None

    arg_prefix = src[last_arg_start:arg_check_pos]
    m_kw = _KW_ASSIGN_HEAD_RE.match(arg_prefix)
    method_name = callable_name.rsplit(".", 1)[-1]
    receiver = callable_name.rsplit(".", 1)[0] if "." in callable_name else None
    call_body = src[open_pos + 1 : arg_check_pos]

    if m_kw is not None:
        if m_kw.group(1) in _COLUMN_KW_NAMES:
            if method_name in _DATA_LOAD_CALLS:
                return False, None
            m_data = _DATA_KWARG_RE.search(call_body)
            hint = m_data.group(1) if m_data else receiver
            return True, hint
        return False, None

    if comma_count == 0 and not arg_prefix.strip() and method_name in _FIRST_ARG_COLUMN_METHODS:
        m_data = _DATA_KWARG_RE.search(call_body)
        hint = m_data.group(1) if m_data else receiver
        return True, hint

    return False, None


def _resolve_column_context_from_stack(src, stack, arg_check_pos, has_quote):
    top = stack[-1]
    if top[0] == "[":
        if not has_quote and src[top[3] : arg_check_pos].strip():
            return False, None
        base_idx = len(stack) - 1
        while base_idx > 0 and stack[base_idx - 1][0] == "[":
            prev_end = stack[base_idx][1]
            prev_start = stack[base_idx - 1][3]
            if not src[prev_start:prev_end].strip():
                base_idx -= 1
            else:
                break
        base_bracket = stack[base_idx]
        m_tail = _TAIL_EXPR_RE.search(src[: base_bracket[1]])
        if m_tail:
            tail_expr = m_tail.group(1)
            head = tail_expr.split(".", 1)[0]
            if not keyword.iskeyword(head) and head.lower() not in _NON_DF_HEADS:
                cleaned_hint = (
                    tail_expr.rsplit(".", 1)[0]
                    if tail_expr.endswith((".loc", ".iloc"))
                    else tail_expr
                )
                return True, cleaned_hint
        if base_idx > 0 and stack[base_idx - 1][0] == "(":
            return _resolve_df_from_call_frame(src, stack[base_idx - 1], base_bracket[1])
        return False, None

    if top[0] == "(":
        return _resolve_df_from_call_frame(src, top, arg_check_pos)
    return False, None


def _resolve_dataframe_targets(hint, ns, aliases, from_aliases):
    targets = []
    if hint:
        obj = _resolve_dotted_object(hint, ns, aliases, from_aliases)
        if _is_dataframe_like(obj):
            targets.append((hint, obj))
    if not targets:
        for name, val in sorted(ns.items()):
            if not name.startswith("_") and _is_dataframe_like(val):
                targets.append((name, val))
    return targets


def _try_column_suggestions(src, cur, next_char, snap, ns, aliases, from_aliases):
    if snap["in_comment"] or not snap["stack"]:
        return None
    quote_char = snap["active_quote"]
    has_quote = quote_char is not None
    typed = src[snap["quote_content_start"] : cur] if has_quote else ""
    replace_start = snap["quote_content_start"] if has_quote else cur
    arg_check_pos = snap["quote_open_pos"] if has_quote else cur

    top = snap["stack"][-1]
    is_col_ctx, hint = _resolve_column_context_from_stack(
        src=src,
        stack=snap["stack"],
        arg_check_pos=arg_check_pos,
        has_quote=has_quote,
    )
    if not is_col_ctx:
        return None

    if has_quote and top[3] <= snap["quote_open_pos"]:
        between = src[top[3] : snap["quote_open_pos"]].strip()
        if between and not (between.endswith("=") or between.endswith(":")):
            return None

    targets = _resolve_dataframe_targets(hint, ns, aliases, from_aliases)
    if not targets:
        return None

    scored = []
    seen_cols = set()
    for df_label, df_obj in targets:
        try:
            columns = list(df_obj.columns)
        except Exception:
            columns = []
        for col in columns[:120]:
            col_str = str(col)
            if col_str in seen_cols:
                continue
            rank = _match_rank(col_str, typed)
            if rank < 0:
                continue
            seen_cols.add(col_str)
            detail = _extract_col_detail(df_obj, col_str, prefix_label=df_label)
            scored.append((rank, col_str.lower(), col_str, detail))

    scored.sort(key=lambda item: (item[0], item[1]))
    items = [
        _build_quoted_item(col_str, col_str, "col", detail, quote_char, next_char)
        for _, _, col_str, detail in scored[:32]
    ]
    return replace_start, items


def _extract_signature_info(callable_name, target, comma_count, arg_slice):
    if target is None or not callable(target):
        return None
    try:
        sig = inspect.signature(target)
    except Exception:
        return None

    params = []
    param_defaults = {}
    for param_name, param in sig.parameters.items():
        if param.kind == inspect.Parameter.VAR_POSITIONAL:
            display_name = f"*{param_name}"
        elif param.kind == inspect.Parameter.VAR_KEYWORD:
            display_name = f"**{param_name}"
        else:
            display_name = param_name
        params.append(display_name)
        if param.default is not inspect.Parameter.empty:
            try:
                default_repr = repr(param.default)
                if len(default_repr) > 28:
                    default_repr = default_repr[:25] + "..."
                param_defaults[display_name] = default_repr
            except Exception:
                param_defaults[display_name] = "..."

    formatted_parts = []
    for p in params:
        if p in param_defaults:
            formatted_parts.append(f"{p}={param_defaults[p]}")
        else:
            formatted_parts.append(p)
    sig_str = f"({', '.join(formatted_parts)})"
    if len(sig_str) > 260:
        sig_str = sig_str[:257] + "...)"

    active_param = None
    explicit_kw = _PARAM_ASSIGNED_RE.match(arg_slice or "")
    if explicit_kw:
        cand = explicit_kw.group(1)
        if cand in params:
            active_param = cand
    if active_param is None and params:
        idx = min(max(0, comma_count), len(params) - 1)
        active_param = params[idx]

    return {
        "callable_name": callable_name,
        "signature": sig_str,
        "summary": _summarize_doc(target),
        "parameters": params[:24],
        "param_defaults": param_defaults,
        "active_index": comma_count,
        "active_param_name": active_param,
    }


def _make_item(label, kind, detail="", next_char="", allow_call_parens=True):
    insert_text = label
    cursor_back = 0
    if allow_call_parens and kind in ("fn", "cls") and next_char != "(":
        insert_text = f"{label}()"
        cursor_back = 1
    return {
        "label": label,
        "insert_text": insert_text,
        "kind": kind,
        "detail": detail,
        "cursor_back": cursor_back,
    }


def complete_and_inspect(code, cursor, namespace=None, request_id=0):
    """Menghasilkan JSON saran autocomplete dan info signature parameter secara read-only."""
    src = code or ""
    cur = max(0, min(int(cursor), len(src)))
    ns = namespace if isinstance(namespace, dict) else {}
    aliases, from_aliases = _parse_aliases(src)
    before = src[:cur]
    current_line = before.rsplit("\n", 1)[-1]
    next_char = src[cur : cur + 1] if cur < len(src) else ""

    replace_start = cur
    replace_end = cur
    items = []
    signature_info = None

    m_from = _FROM_IMPORT_RE.match(current_line)
    m_from_dot = _FROM_MODULE_DOT_RE.match(current_line) if m_from is None else None
    m_imp = _IMPORT_RE.match(current_line) if (m_from is None and m_from_dot is None) else None

    if m_from is not None:
        mod_path = m_from.group(1)
        partial = m_from.group(2) or ""
        replace_start = cur - len(partial)
        seen = set()

        for sub in _iter_submodules(mod_path):
            if sub.startswith(partial) and (partial.startswith("_") or not sub.startswith("_")):
                seen.add(sub)
                items.append(
                    _make_item(sub, "mod", f"{mod_path}.{sub}", next_char=next_char, allow_call_parens=False)
                )

        mod_obj = _safe_import_module(mod_path)
        if mod_obj is not None:
            for attr in sorted(dir(mod_obj)):
                if attr in seen:
                    continue
                if not partial.startswith("_") and attr.startswith("_"):
                    continue
                if not attr.startswith(partial):
                    continue
                target_attr = getattr(mod_obj, attr, None)
                kind = _classify_object(target_attr)
                items.append(
                    _make_item(
                        attr,
                        kind,
                        _summarize_doc(target_attr),
                        next_char=next_char,
                        allow_call_parens=False,
                    )
                )
                seen.add(attr)
                if len(items) >= 32:
                    break
    elif m_from_dot is not None:
        parent_mod = m_from_dot.group(1)
        partial = m_from_dot.group(2) or ""
        replace_start = cur - len(partial)
        for sub in _iter_submodules(parent_mod):
            if sub.startswith(partial) and not sub.startswith("_"):
                items.append(
                    _make_item(sub, "mod", f"{parent_mod}.{sub}", next_char=next_char, allow_call_parens=False)
                )
    elif m_imp is not None:
        raw_mod = m_imp.group(1) or ""
        if "." in raw_mod:
            parent_mod, partial = raw_mod.rsplit(".", 1)
            replace_start = cur - len(partial)
            for sub in _iter_submodules(parent_mod):
                if sub.startswith(partial) and not sub.startswith("_"):
                    items.append(
                        _make_item(
                            sub,
                            "mod",
                            f"{parent_mod}.{sub}",
                            next_char=next_char,
                            allow_call_parens=False,
                        )
                    )
        else:
            partial = raw_mod
            replace_start = cur - len(partial)
            seen = set()
            for pkg in _PRIORITY_PACKAGES:
                if pkg.startswith(partial):
                    seen.add(pkg)
                    items.append(
                        _make_item(
                            pkg,
                            "mod",
                            "package Midgard",
                            next_char=next_char,
                            allow_call_parens=False,
                        )
                    )
            for mod_name in sorted(sys.builtin_module_names):
                if mod_name not in seen and not mod_name.startswith("_") and mod_name.startswith(partial):
                    seen.add(mod_name)
                    items.append(
                        _make_item(
                            mod_name,
                            "mod",
                            "stdlib",
                            next_char=next_char,
                            allow_call_parens=False,
                        )
                    )
                    if len(items) >= 32:
                        break
    else:
        snap = _scan_editor_snapshot(src, cur)
        call_ctx = _scan_call_context(src, cur, scan=snap)
        if call_ctx is not None:
            callable_expr = call_ctx["callable_name"]
            target_fn = _resolve_dotted_object(callable_expr, ns, aliases, from_aliases)
            signature_info = _extract_signature_info(
                callable_name=callable_expr,
                target=target_fn,
                comma_count=call_ctx["comma_count"],
                arg_slice=call_ctx["arg_slice"],
            )

        file_res = _try_file_suggestions(src, cur, next_char, snap)
        if file_res is not None:
            replace_start, items = file_res
        elif snap["active_quote"] is not None:
            col_res = _try_column_suggestions(src, cur, next_char, snap, ns, aliases, from_aliases)
            if col_res is not None:
                replace_start, items = col_res
        else:
            m_dot = _DOT_ATTR_RE.search(before) if not snap["in_comment"] else None
            if m_dot is not None:
                expr = m_dot.group(1)
                partial = m_dot.group(2) or ""
                replace_start = cur - len(partial)
                target_obj = _resolve_dotted_object(expr, ns, aliases, from_aliases)
                if target_obj is not None:
                    seen = set()
                    # Kolom DataFrame jika aman tanpa eksekusi sisi efek
                    columns = None
                    if _is_dataframe_like(target_obj):
                        try:
                            columns = list(target_obj.columns)
                        except Exception:
                            columns = None
                    if columns:
                        for col in columns[:50]:
                            col_str = str(col)
                            if col_str.isidentifier() and col_str.startswith(partial) and col_str not in seen:
                                seen.add(col_str)
                                detail = _extract_col_detail(target_obj, col_str, prefix_label=expr)
                                items.append(_make_item(col_str, "col", detail, next_char=next_char))

                    if inspect.ismodule(target_obj):
                        mod_full = getattr(target_obj, "__name__", "")
                        for sub in _iter_submodules(mod_full):
                            if sub not in seen and sub.startswith(partial) and not sub.startswith("_"):
                                seen.add(sub)
                                items.append(_make_item(sub, "mod", f"{mod_full}.{sub}", next_char=next_char))

                    try:
                        raw_attrs = sorted(dir(target_obj))
                    except Exception:
                        raw_attrs = []
                    for attr in raw_attrs:
                        if attr in seen:
                            continue
                        if not partial.startswith("_") and attr.startswith("_"):
                            continue
                        if not attr.startswith(partial):
                            continue
                        if inspect.ismodule(target_obj):
                            member = getattr(target_obj, attr, None)
                        else:
                            try:
                                member = inspect.getattr_static(target_obj, attr)
                            except AttributeError:
                                member = None
                        kind = _classify_object(member)
                        detail = _summarize_doc(member) if kind in ("fn", "cls", "mod") else ""
                        items.append(_make_item(attr, kind, detail, next_char=next_char))
                        seen.add(attr)
                        if len(items) >= 32:
                            break
            else:
                col_res = _try_column_suggestions(src, cur, next_char, snap, ns, aliases, from_aliases)
                if col_res is not None:
                    replace_start, col_items = col_res
                    items.extend(col_items)

                # Jika berada di dalam fungsi & mengetik nama argumen baru, sarankan parameter=
                if signature_info is not None and call_ctx is not None:
                    m_kw_prefix = _PARAM_KW_PREFIX_RE.match(call_ctx["arg_slice"])
                    if m_kw_prefix is not None:
                        kw_partial = m_kw_prefix.group(1) or ""
                        if not items:
                            replace_start = cur - len(kw_partial)
                        existing_labels = {it["label"] for it in items}
                        for param in signature_info["parameters"]:
                            clean_param = param.lstrip("*")
                            label = f"{clean_param}="
                            if (
                                clean_param.startswith(kw_partial)
                                and not param.startswith("*")
                                and label not in existing_labels
                            ):
                                default_val = signature_info["param_defaults"].get(param)
                                detail = f"default={default_val}" if default_val is not None else "required"
                                items.append(
                                    {
                                        "label": label,
                                        "insert_text": label,
                                        "kind": "param",
                                        "detail": detail,
                                        "cursor_back": 0,
                                    }
                                )

                m_ident = _IDENT_TAIL_RE.search(before) if not snap["in_comment"] else None
                if m_ident is not None:
                    partial = m_ident.group(1)
                    if not items:
                        replace_start = cur - len(partial)
                    seen_ident = {it["label"] for it in items}
                    candidates = []
                    for name, val in sorted(ns.items()):
                        if name.startswith("_") or name in seen_ident or not name.startswith(partial):
                            continue
                        candidates.append(_make_item(name, _classify_object(val), "", next_char=next_char))
                        seen_ident.add(name)
                    for alias_name in sorted(aliases):
                        if alias_name not in seen_ident and alias_name.startswith(partial):
                            candidates.append(_make_item(alias_name, "mod", aliases[alias_name], next_char=next_char))
                            seen_ident.add(alias_name)
                    for b_name in sorted(dir(builtins)):
                        if not b_name.startswith("_") and b_name not in seen_ident and b_name.startswith(partial):
                            b_obj = getattr(builtins, b_name, None)
                            candidates.append(_make_item(b_name, _classify_object(b_obj), "builtin", next_char=next_char))
                            seen_ident.add(b_name)
                    for kw in sorted(keyword.kwlist):
                        if kw not in seen_ident and kw.startswith(partial):
                            candidates.append(_make_item(kw, "kw", "keyword", next_char=next_char))
                            seen_ident.add(kw)
                    items.extend(candidates[: max(0, 32 - len(items))])

    payload = {
        "request_id": int(request_id),
        "replace_start": replace_start,
        "replace_end": replace_end,
        "items": items[:32],
        "signature": signature_info,
    }
    return json.dumps(payload, ensure_ascii=False)
