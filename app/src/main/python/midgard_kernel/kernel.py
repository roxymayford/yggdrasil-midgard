"""Interpreter Python persisten Midgard dengan streaming stdout, rich output, dan interrupt."""

import ast
import contextlib
import ctypes
import io
import json
import os
import sys
import threading
import time
import traceback

from midgard_kernel import assist as code_assist
from midgard_kernel import datasets, rich

MAX_STREAM_BYTES = 1024 * 1024
FLUSH_INTERVAL_SEC = 0.15
TRUNCATION_NOTICE = "\n[Output dipotong karena melebihi batas 1 MB]\n"

_ns = {"__name__": "__main__"}
_execution_count = 0
_plot_dir = None
_data_dir = None
_mpl_config_dir = None
_active_thread_ident = None
_state_lock = threading.Lock()


class _MidgardFacade:
    """Objek bawaan `midgard` di namespace sel notebook."""

    @staticmethod
    def load_dataset(name, **kwargs):
        return datasets.load_dataset(name, **kwargs)

    @staticmethod
    def list_datasets():
        return datasets.list_datasets()


def _unsupported_input(*_args, **_kwargs):
    raise RuntimeError("input() belum didukung di Midgard")


def _install_builtins_into_ns():
    _ns["display"] = _current_display
    _ns["input"] = _unsupported_input
    _ns["midgard"] = _MidgardFacade()


_active_display_cb = None


def _current_display(obj):
    formatted = rich.format_object(obj)
    cb = _active_display_cb
    if cb is not None:
        cb(formatted)
    return None


class _StreamCoordinator:
    """Mengelola batas 1 MB gabungan stdout+stderr dan throttle flush <= 150 ms."""

    def __init__(self, emit_fn):
        self._emit_fn = emit_fn
        self._lock = threading.Lock()
        self._buffers = {"stdout": [], "stderr": []}
        self._last_flush = {"stdout": time.monotonic(), "stderr": time.monotonic()}
        self._bytes_written = 0
        self.truncated = False

    def write(self, stream_name, text):
        if not text:
            return 0
        raw_len = len(text)
        to_emit = None
        with self._lock:
            if self.truncated:
                return raw_len

            encoded = text.encode("utf-8", errors="replace")
            remaining = MAX_STREAM_BYTES - self._bytes_written
            if len(encoded) > remaining:
                clipped = encoded[:remaining].decode("utf-8", errors="ignore")
                if clipped:
                    self._buffers[stream_name].append(clipped)
                self._buffers[stream_name].append(TRUNCATION_NOTICE)
                self._bytes_written = MAX_STREAM_BYTES
                self.truncated = True
                to_emit = "".join(self._buffers[stream_name])
                self._buffers[stream_name].clear()
                self._last_flush[stream_name] = time.monotonic()
            else:
                self._buffers[stream_name].append(text)
                self._bytes_written += len(encoded)
                now = time.monotonic()
                buffered_chars = sum(len(chunk) for chunk in self._buffers[stream_name])
                if (now - self._last_flush[stream_name]) >= FLUSH_INTERVAL_SEC or buffered_chars >= 16384:
                    to_emit = "".join(self._buffers[stream_name])
                    self._buffers[stream_name].clear()
                    self._last_flush[stream_name] = now

        if to_emit:
            self._emit_fn(stream_name, to_emit)
        return raw_len

    def flush_stream(self, stream_name):
        to_emit = None
        with self._lock:
            if self._buffers[stream_name]:
                to_emit = "".join(self._buffers[stream_name])
                self._buffers[stream_name].clear()
                self._last_flush[stream_name] = time.monotonic()
        if to_emit:
            self._emit_fn(stream_name, to_emit)

    def flush_all(self):
        self.flush_stream("stdout")
        self.flush_stream("stderr")


class _ThrottledStream(io.TextIOBase):
    def __init__(self, stream_name, coordinator):
        self._stream_name = stream_name
        self._coordinator = coordinator

    def writable(self):
        return True

    def write(self, s):
        if not isinstance(s, str):
            s = str(s)
        return self._coordinator.write(self._stream_name, s)

    def flush(self):
        self._coordinator.flush_stream(self._stream_name)


def init(plot_dir, data_dir, mpl_config_dir=None, prewarm_libs=True):
    """Menginisialisasi direktori kerja, batas thread BLAS/OMP, matplotlib Agg, dan prewarm."""
    global _plot_dir, _data_dir, _mpl_config_dir

    os.environ.setdefault("OMP_NUM_THREADS", "4")
    os.environ.setdefault("OPENBLAS_NUM_THREADS", "4")
    os.environ.setdefault("LOKY_MAX_CPU_COUNT", "4")

    _plot_dir = plot_dir
    _data_dir = data_dir
    _mpl_config_dir = mpl_config_dir

    if plot_dir:
        os.makedirs(plot_dir, exist_ok=True)
    if data_dir:
        datasets.set_data_dir(data_dir)
        os.chdir(data_dir)
    if mpl_config_dir:
        os.makedirs(mpl_config_dir, exist_ok=True)
        os.environ["MPLCONFIGDIR"] = mpl_config_dir

    try:
        import matplotlib
        matplotlib.use("Agg")
    except ImportError:
        pass

    if prewarm_libs:
        prewarm()

    _install_builtins_into_ns()
    return True


def prewarm():
    """Memuat library data science inti di awal agar eksekusi sel pertama cepat."""
    for mod_name in ("numpy", "pandas", "matplotlib"):
        try:
            __import__(mod_name)
        except ImportError:
            pass
    datasets.install_offline_hooks()


def reset():
    """Mengosongkan namespace user, mereset hitungan eksekusi, dan menutup figure."""
    global _execution_count
    with _state_lock:
        _ns.clear()
        _ns["__name__"] = "__main__"
        _execution_count = 0
        _install_builtins_into_ns()

    try:
        import matplotlib.pyplot as plt
        plt.close("all")
    except ImportError:
        pass
    return True


def _should_suppress_last_expr(code, last_node):
    lines = code.splitlines()
    if not lines:
        return False
    end_lineno = getattr(last_node, "end_lineno", None)
    end_col = getattr(last_node, "end_col_offset", None)
    if end_lineno is not None and end_col is not None and 1 <= end_lineno <= len(lines):
        tail = lines[end_lineno - 1][end_col:].lstrip()
        if tail.startswith(";"):
            return True
    return code.rstrip().endswith(";")


def _format_clean_traceback(exc):
    tb_frames = traceback.extract_tb(exc.__traceback__)
    kernel_file = os.path.abspath(__file__)
    filtered = [
        frame
        for frame in tb_frames
        if os.path.abspath(frame.filename) != kernel_file
    ]
    formatted_tb = []
    if filtered:
        for item in traceback.format_list(filtered):
            formatted_tb.extend(item.rstrip("\n").splitlines())
    for item in traceback.format_exception_only(type(exc), exc):
        formatted_tb.extend(item.rstrip("\n").splitlines())
    return {
        "ename": type(exc).__name__,
        "evalue": str(exc),
        "traceback": formatted_tb,
    }


def _emit_stream_via(emitter, stream_name, chunk):
    if emitter is None:
        return
    fn = getattr(emitter, "emitStream", None)
    if fn is not None:
        fn(stream_name, chunk)


def _emit_display_via(emitter, payload):
    if emitter is None:
        return
    fn = getattr(emitter, "emitDisplay", None)
    if fn is not None:
        fn(json.dumps(payload, ensure_ascii=False))


def run_cell(cell_id, code, emitter=None):
    """Menjalankan satu sel kode Python pada namespace persisten dan mengembalikan JSON hasil."""
    global _execution_count, _active_thread_ident, _active_display_cb

    with _state_lock:
        _execution_count += 1
        current_count = _execution_count
        _active_thread_ident = threading.get_ident()

    _install_builtins_into_ns()
    datasets.install_offline_hooks()

    displays = []
    plots = []
    result_payload = None
    error_payload = None
    ok = True

    def on_display(formatted):
        displays.append(formatted)
        _emit_display_via(emitter, formatted)

    _active_display_cb = on_display
    coordinator = _StreamCoordinator(lambda name, chunk: _emit_stream_via(emitter, name, chunk))
    stdout_writer = _ThrottledStream("stdout", coordinator)
    stderr_writer = _ThrottledStream("stderr", coordinator)

    try:
        with contextlib.redirect_stdout(stdout_writer), contextlib.redirect_stderr(stderr_writer):
            try:
                filename = f"<cell:{cell_id}>"
                tree = ast.parse(code or "", filename=filename, mode="exec")
                last_expr = None
                if tree.body and isinstance(tree.body[-1], ast.Expr):
                    if not _should_suppress_last_expr(code or "", tree.body[-1]):
                        last_expr = tree.body.pop()

                if tree.body:
                    exec(compile(tree, filename=filename, mode="exec"), _ns)

                if last_expr is not None:
                    expr_code = compile(ast.Expression(last_expr.value), filename=filename, mode="eval")
                    last_val = eval(expr_code, _ns)
                    if last_val is not None:
                        result_payload = rich.format_object(last_val)
            except BaseException as exc:
                ok = False
                error_payload = _format_clean_traceback(exc)
            finally:
                try:
                    plots = rich.save_open_figures(_plot_dir, cell_id, exec_count=current_count)
                except BaseException as fig_exc:
                    if ok:
                        ok = False
                        error_payload = _format_clean_traceback(fig_exc)
                for p in plots:
                    _emit_display_via(emitter, {"kind": "image", "image_path": p})
    finally:
        coordinator.flush_all()
        _active_display_cb = None
        with _state_lock:
            _active_thread_ident = None

    response = {
        "cell_id": str(cell_id),
        "execution_count": current_count,
        "ok": ok,
        "result": result_payload,
        "displays": displays,
        "plots": plots,
        "error": error_payload,
        "truncated": coordinator.truncated,
    }
    return json.dumps(response, ensure_ascii=False)


def interrupt_execution():
    """Menyuntikkan KeyboardInterrupt asinkron ke thread Python yang sedang mengeksekusi sel."""
    with _state_lock:
        tid = _active_thread_ident
    if tid is None:
        return False

    res = ctypes.pythonapi.PyThreadState_SetAsyncExc(
        ctypes.c_ulong(tid),
        ctypes.py_object(KeyboardInterrupt),
    )
    if res > 1:
        ctypes.pythonapi.PyThreadState_SetAsyncExc(ctypes.c_ulong(tid), None)
        return False
    return res == 1


def assist(code, cursor, request_id=0):
    """Memberikan saran autocomplete dan info parameter signature dari namespace tanpa eksekusi."""
    return code_assist.complete_and_inspect(
        code=code,
        cursor=cursor,
        namespace=_ns,
        request_id=request_id,
    )
