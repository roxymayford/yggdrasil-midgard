"""Unit test CPython untuk kernel Midgard dan pemuat dataset offline."""

import json
import os
import tempfile
import unittest

from midgard_kernel import datasets, kernel


class _RecordingEmitter:
    def __init__(self):
        self.streams = []
        self.displays = []

    def emitStream(self, stream_name, text):
        self.streams.append((stream_name, text))

    def emitDisplay(self, output_json):
        self.displays.append(json.loads(output_json))


class MidgardKernelTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.plot_dir = os.path.join(self.tmp.name, "plots")
        self.data_dir = os.path.join(self.tmp.name, "data")
        self.mpl_dir = os.path.join(self.tmp.name, "mplconfig")
        kernel.init(
            plot_dir=self.plot_dir,
            data_dir=self.data_dir,
            mpl_config_dir=self.mpl_dir,
            prewarm_libs=False,
        )
        kernel.reset()

    def tearDown(self):
        self.tmp.cleanup()

    def test_persistent_namespace_and_last_expr(self):
        r1 = json.loads(kernel.run_cell("c1", "x = 5"))
        self.assertTrue(r1["ok"])
        self.assertEqual(r1["execution_count"], 1)
        self.assertIsNone(r1["result"])

        r2 = json.loads(kernel.run_cell("c2", "x * 2"))
        self.assertTrue(r2["ok"])
        self.assertEqual(r2["execution_count"], 2)
        self.assertEqual(r2["result"]["kind"], "text")
        self.assertEqual(r2["result"]["text_plain"], "10")

    def test_semicolon_suppresses_last_expression_result(self):
        res = json.loads(kernel.run_cell("c1", "a = 21\na * 2;"))
        self.assertTrue(res["ok"])
        self.assertIsNone(res["result"])

        res_comment = json.loads(kernel.run_cell("c2", "a * 2; # suppress"))
        self.assertTrue(res_comment["ok"])
        self.assertIsNone(res_comment["result"])

    def test_reset_clears_namespace_and_counter(self):
        kernel.run_cell("c1", "secret_val = 99")
        kernel.reset()
        res = json.loads(kernel.run_cell("c2", "secret_val"))
        self.assertFalse(res["ok"])
        self.assertEqual(res["execution_count"], 1)
        self.assertEqual(res["error"]["ename"], "NameError")

    def test_display_and_stdout_emitter(self):
        emitter = _RecordingEmitter()
        res = json.loads(
            kernel.run_cell(
                "c1",
                "print('halo midgard')\ndisplay({'k': 42})\n123",
                emitter=emitter,
            )
        )
        self.assertTrue(res["ok"])
        stdout_text = "".join(t for name, t in emitter.streams if name == "stdout")
        self.assertIn("halo midgard", stdout_text)
        self.assertEqual(len(emitter.displays), 1)
        self.assertEqual(emitter.displays[0]["text_plain"], "{'k': 42}")
        self.assertEqual(res["result"]["text_plain"], "123")

    def test_input_raises_clear_unsupported_error(self):
        res = json.loads(kernel.run_cell("c1", "input('Nama: ')"))
        self.assertFalse(res["ok"])
        self.assertEqual(res["error"]["ename"], "RuntimeError")
        self.assertIn("belum didukung di Midgard", res["error"]["evalue"])

    def test_stream_truncates_at_one_megabyte(self):
        emitter = _RecordingEmitter()
        code = "for _ in range(1200):\n    print('A' * 1024)"
        res = json.loads(kernel.run_cell("c_big", code, emitter=emitter))
        self.assertTrue(res["ok"])
        self.assertTrue(res["truncated"])
        joined = "".join(t for _, t in emitter.streams)
        self.assertIn("Output dipotong karena melebihi batas 1 MB", joined)

    def test_traceback_excludes_internal_kernel_frame(self):
        res = json.loads(kernel.run_cell("c_err", "1 / 0"))
        self.assertFalse(res["ok"])
        self.assertEqual(res["error"]["ename"], "ZeroDivisionError")
        tb_text = "\n".join(res["error"]["traceback"])
        self.assertIn("<cell:c_err>", tb_text)
        self.assertNotIn("kernel.py", tb_text)

    def test_dataset_path_resolution_and_validation(self):
        csv_path = os.path.join(self.data_dir, "sample.csv")
        with open(csv_path, "w", encoding="utf-8") as fh:
            fh.write("a,b\n1,2\n")

        self.assertEqual(datasets.list_datasets(), ["sample"])
        self.assertEqual(datasets.resolve_dataset_path("sample"), os.path.realpath(csv_path))
        self.assertEqual(datasets.resolve_dataset_path("sample.csv"), os.path.realpath(csv_path))

        with self.assertRaises(ValueError):
            datasets.resolve_dataset_path("../secret")
        with self.assertRaises(FileNotFoundError):
            datasets.resolve_dataset_path("tidak_ada")

    def test_seaborn_load_dataset_monkey_patch_offline(self):
        import sys
        import types

        csv_path = os.path.join(self.data_dir, "iris.csv")
        with open(csv_path, "w", encoding="utf-8") as fh:
            fh.write("sepal_length,species\n5.1,setosa\n")

        fake_sns = types.ModuleType("seaborn")
        fake_sns.load_dataset = lambda *_a, **_kw: (_ for _ in ()).throw(AssertionError("online call forbidden"))
        fake_pd = types.ModuleType("pandas")
        fake_pd.read_csv = lambda path, **_kw: f"READ:{os.path.basename(path)}"

        old_sns = sys.modules.get("seaborn")
        old_pd = sys.modules.get("pandas")
        old_flag = datasets._hooks_installed
        try:
            sys.modules["seaborn"] = fake_sns
            sys.modules["pandas"] = fake_pd
            datasets._hooks_installed = False
            self.assertTrue(datasets.install_offline_hooks())
            self.assertEqual(fake_sns.load_dataset("iris"), "READ:iris.csv")
        finally:
            datasets._hooks_installed = old_flag
            if old_sns is None:
                sys.modules.pop("seaborn", None)
            else:
                sys.modules["seaborn"] = old_sns
            if old_pd is None:
                sys.modules.pop("pandas", None)
            else:
                sys.modules["pandas"] = old_pd

    def test_import_midgard_facade_available_and_lists_datasets(self):
        csv_path = os.path.join(self.data_dir, "demo.csv")
        with open(csv_path, "w", encoding="utf-8") as fh:
            fh.write("x\n10\n")

        res = json.loads(kernel.run_cell("c_ds", "import midgard\nmidgard.list_datasets()"))
        self.assertTrue(res["ok"])
        self.assertEqual(res["result"]["text_plain"], "['demo']")

    def test_interrupt_execution_stops_busy_loop(self):
        import threading
        import time

        out = {}

        def _worker():
            out["res"] = json.loads(kernel.run_cell("c_loop", "while True:\n    pass"))

        t = threading.Thread(target=_worker, daemon=True)
        t.start()

        interrupted = False
        for _ in range(30):
            time.sleep(0.02)
            if kernel.interrupt_execution():
                interrupted = True
                break

        t.join(timeout=2.0)
        self.assertTrue(interrupted)
        self.assertFalse(t.is_alive())
        self.assertFalse(out["res"]["ok"])
        self.assertEqual(out["res"]["error"]["ename"], "KeyboardInterrupt")

    def test_code_assist_from_import_does_not_add_call_parens(self):
        code = "from math import sq"
        resp = json.loads(kernel.assist(code, len(code), request_id=7))
        self.assertEqual(resp["request_id"], 7)
        by_label = {item["label"]: item for item in resp["items"]}
        self.assertIn("sqrt", by_label)
        self.assertEqual(by_label["sqrt"]["insert_text"], "sqrt")
        self.assertEqual(by_label["sqrt"]["cursor_back"], 0)

        empty_imp = "from json import "
        resp_empty = json.loads(kernel.assist(empty_imp, len(empty_imp), request_id=8))
        labels = {item["label"] for item in resp_empty["items"]}
        self.assertIn("loads", labels)
        self.assertIn("dumps", labels)

    def test_code_assist_dot_completion_signature_and_no_side_effect(self):
        setup = (
            "import math\n"
            "side_calls = []\n"
            "class Box:\n"
            "    value = 42\n"
            "box = Box()\n"
            "def side_effect():\n"
            "    side_calls.append(1)\n"
            "    return box\n"
            "def greet(name, greeting='hi'):\n"
            "    \"\"\"Say hello to user.\"\"\"\n"
            "    return f'{greeting} {name}'\n"
        )
        setup_res = json.loads(kernel.run_cell("c_setup", setup))
        self.assertTrue(setup_res["ok"])

        dot_code = "math.sq"
        dot_resp = json.loads(kernel.assist(dot_code, len(dot_code), request_id=9))
        dot_items = {item["label"]: item for item in dot_resp["items"]}
        self.assertIn("sqrt", dot_items)
        self.assertEqual(dot_items["sqrt"]["insert_text"], "sqrt()")
        self.assertEqual(dot_items["sqrt"]["cursor_back"], 1)

        box_code = "box."
        box_resp = json.loads(kernel.assist(box_code, len(box_code), request_id=10))
        self.assertIn("value", {item["label"] for item in box_resp["items"]})

        sig_code = "greet('a', "
        sig_resp = json.loads(kernel.assist(sig_code, len(sig_code), request_id=11))
        sig = sig_resp["signature"]
        self.assertIsNotNone(sig)
        self.assertEqual(sig["callable_name"], "greet")
        self.assertEqual(sig["active_param_name"], "greeting")
        self.assertEqual(sig["parameters"], ["name", "greeting"])
        self.assertIn("Say hello", sig["summary"])
        self.assertIn("greeting=", {item["label"] for item in sig_resp["items"]})

        # Memastikan ekspresi pemanggilan sebelum titik tidak pernah dieksekusi saat autocomplete
        unsafe_code = "side_effect()."
        json.loads(kernel.assist(unsafe_code, len(unsafe_code), request_id=12))
        check_res = json.loads(kernel.run_cell("c_check", "len(side_calls)"))
        self.assertEqual(check_res["result"]["text_plain"], "0")

    def test_code_assist_foreshadowing_for_csv_excel_and_live_columns(self):
        csv_path = os.path.join(self.data_dir, "pelanggan.csv")
        with open(csv_path, "w", encoding="utf-8") as fh:
            fh.write("nama,kota\nBudi,Jakarta\n")
        xlsx_path = os.path.join(self.data_dir, "laporan_2026.xlsx")
        with open(xlsx_path, "wb") as fh:
            fh.write(b"PK\x03\x04dummy")

        self.assertEqual(datasets.list_datasets(), ["laporan_2026", "pelanggan"])
        self.assertEqual(datasets.resolve_dataset_path("laporan_2026"), os.path.realpath(xlsx_path))
        self.assertEqual(datasets.resolve_dataset_path("laporan_2026.xlsx"), os.path.realpath(xlsx_path))

        csv_assist = json.loads(kernel.assist("pd.read_csv('pel", len("pd.read_csv('pel"), request_id=13))
        self.assertEqual(csv_assist["items"][0]["label"], "pelanggan.csv")
        self.assertEqual(csv_assist["items"][0]["insert_text"], "pelanggan.csv'")
        self.assertEqual(csv_assist["items"][0]["kind"], "file")

        xlsx_quoted = "pd.read_excel('lap')"
        xlsx_assist = json.loads(kernel.assist(xlsx_quoted, len("pd.read_excel('lap"), request_id=14))
        self.assertEqual(xlsx_assist["items"][0]["label"], "laporan_2026.xlsx")
        self.assertEqual(xlsx_assist["items"][0]["insert_text"], "laporan_2026.xlsx")

        # Objek DataFrame tiruan tanpa memicu side-effect fungsi agar test lolos tanpa pandas sistem
        df_setup = (
            "class _FakeSeries:\n"
            "    def __init__(self, vals):\n"
            "        self.iloc = vals\n"
            "    def __getitem__(self, idx):\n"
            "        return self.iloc[idx]\n"
            "class _FakeDF:\n"
            "    columns = ['Produk', 'Total Harga', 'Qty']\n"
            "    dtypes = {'Produk': 'object', 'Total Harga': 'int64', 'Qty': 'int64'}\n"
            "    iloc = True\n"
            "    _data = {'Produk': _FakeSeries(['Kopi', 'Teh']), 'Total Harga': _FakeSeries([45000, 30000]), 'Qty': _FakeSeries([3, 2])}\n"
            "    def __getitem__(self, k):\n"
            "        return self._data[k]\n"
            "df = _FakeDF()\n"
        )
        setup_ok = json.loads(kernel.run_cell("c_df", df_setup))
        self.assertTrue(setup_ok["ok"])

        bracket_code = "df['Pr']"
        bracket_assist = json.loads(kernel.assist(bracket_code, len("df['Pr"), request_id=15))
        top_col = bracket_assist["items"][0]
        self.assertEqual(top_col["label"], "Produk")
        self.assertEqual(top_col["insert_text"], "Produk")
        self.assertEqual(top_col["kind"], "col")
        self.assertIn("object", top_col["detail"])
        self.assertIn("Kopi", top_col["detail"])

        sns_code = "sns.barplot(data=df, x='To"
        sns_assist = json.loads(kernel.assist(sns_code, len(sns_code), request_id=16))
        self.assertEqual(sns_assist["items"][0]["label"], "Total Harga")
        self.assertEqual(sns_assist["items"][0]["insert_text"], "Total Harga'")
        self.assertIn("45000", sns_assist["items"][0]["detail"])


if __name__ == "__main__":
    unittest.main()
