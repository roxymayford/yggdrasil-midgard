"""Unit test untuk helper server monitoring ringan roxterm-monitor.py v2.0.0."""

import hashlib
import importlib.util
import io
import json
import os
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from datetime import datetime, timezone
from unittest import mock

_SCRIPT_PATH = os.path.abspath(
    os.path.join(
        os.path.dirname(__file__),
        "..",
        "..",
        "main",
        "assets",
        "server",
        "roxterm-monitor.py",
    )
)

_SPEC = importlib.util.spec_from_file_location("roxterm_monitor", _SCRIPT_PATH)
assert _SPEC is not None and _SPEC.loader is not None
mon = importlib.util.module_from_spec(_SPEC)
_SPEC.loader.exec_module(mon)


EXPECTED_SAMPLE_KEYS = {
    "status",
    "version",
    "hostname",
    "serverIp",
    "reportDate",
    "reportTime",
    "uptimeSec",
    "cpuCores",
    "cpuPercent",
    "cpuAvg",
    "cpuPeak",
    "load1",
    "load5",
    "load15",
    "memUsedMb",
    "memTotalMb",
    "memAvailableMb",
    "memCachedMb",
    "memBuffersMb",
    "swapUsedMb",
    "swapTotalMb",
    "diskUsedGb",
    "diskTotalGb",
    "netRxBps",
    "netTxBps",
    "tmuxSessionCount",
    "sshClientCount",
    "timerActive",
    "history",
    "topRamProcesses",
    "agentPeakRamMb",
}

EXPECTED_SNAPSHOT_KEYS = EXPECTED_SAMPLE_KEYS | {
    "fail2banStatus",
    "failedLoginAttempts24h",
    "bannedLast24h",
    "currentlyBanned",
    "totalBanned",
    "topAggressiveIps",
    "successfulExternalLogins",
    "permissionNote",
}


class RoxTermMonitorTest(unittest.TestCase):
    def test_script_size_under_32kb(self):
        size_bytes = os.path.getsize(_SCRIPT_PATH)
        self.assertLess(size_bytes, 32 * 1024)

    def test_version_subcommand_and_sha256(self):
        with open(_SCRIPT_PATH, "rb") as fh:
            expected_sha = hashlib.sha256(fh.read()).hexdigest()

        buf = io.StringIO()
        with redirect_stdout(buf):
            rc = mon.main(["version"])
        self.assertEqual(rc, 0)
        lines = buf.getvalue().strip().splitlines()
        self.assertEqual(len(lines), 1)
        payload = json.loads(lines[0])
        self.assertEqual(payload["status"], "OK")
        self.assertEqual(payload["version"], "2.0.0")
        self.assertEqual(payload["sha256"], expected_sha)

    def test_parse_auth_lines_mixed_timestamps_and_filtering(self):
        now_dt = datetime(2026, 12, 20, 23, 7, 0, tzinfo=timezone.utc)
        lines = [
            "2026-12-19T22:59:59Z host sshd[100]: Failed password for root from 198.51.100.99 port 1111 ssh2",
            "Dec 19 22:00:00 host sshd[101]: Accepted publickey for ubuntu from 198.51.100.88 port 1112 ssh2",
            "2026-12-20T10:00:00+00:00 host sshd[201]: Failed password for invalid user admin from 45.148.10.92 port 40001 ssh2",
            "2026-12-20T10:01:00Z host sshd[202]: Invalid user deploy from 45.148.10.92 port 40002",
            "2026-12-20T10:02:00.123456+00:00 host sshd-session[203]: Connection closed by invalid user test 45.148.10.92 port 40003 [preauth]",
            "Dec 20 11:00:00 host sshd[204]: Connection reset by authenticating user root 91.200.12.5 port 33333 [preauth]",
            "Dec 20 11:05:00 host sshd[205]: Disconnected from invalid user dead 91.200.12.5 port 33334 [preauth]",
            "Dec 20 12:00:00 host sshd[206]: Failed password for root from 185.220.101.4 port 50001 ssh2",
            "Dec 20 12:01:00 host sshd[207]: Invalid user guest from 203.0.113.10 port 50002",
            "Dec 20 12:02:00 host sshd[208]: Failed password for root from 192.0.2.44 port 50003 ssh2",
            "Dec 20 12:03:00 host sshd[209]: Failed password for root from 2001:db8::1 port 50004 ssh2",
            "Dec 20 12:04:00 host sshd[210]: Failed password for root from ::ffff:185.220.101.4 port 50005 ssh2",
            "2026-12-20T20:00:00Z host sshd[301]: Accepted publickey for ubuntu from 100.64.12.34 port 51001 ssh2",
            "2026-12-20T21:00:00Z host sshd[302]: Accepted password for ubuntu from 100.64.12.34 port 51002 ssh2",
            "Dec 20 22:00:00 host sshd[303]: Accepted publickey for deploy from 100.64.99.1 port 51003 ssh2",
            "Dec 20 22:10:00 host sshd[304]: Accepted publickey for localuser from 127.0.0.1 port 51004 ssh2",
            "Dec 20 22:11:00 host sshd[305]: Accepted password for localuser from ::1 port 51005 ssh2",
        ]
        res = mon.parse_auth_lines(lines, now_dt=now_dt)
        self.assertEqual(res["failedLoginAttempts24h"], 10)
        self.assertEqual(len(res["topAggressiveIps"]), 5)
        self.assertEqual(res["topAggressiveIps"][0], {"ip": "45.148.10.92", "attempts": 3})
        self.assertEqual(res["topAggressiveIps"][1]["attempts"], 2)
        self.assertIn(
            res["topAggressiveIps"][1]["ip"],
            {"91.200.12.5", "185.220.101.4"},
        )
        self.assertEqual(
            res["successfulExternalLogins"],
            [
                {"ip": "100.64.12.34", "user": "ubuntu", "count": 2},
                {"ip": "100.64.99.1", "user": "deploy", "count": 1},
            ],
        )

    def test_parse_auth_lines_year_rollover_syslog(self):
        now_dt = datetime(2027, 1, 1, 1, 0, 0, tzinfo=timezone.utc)
        lines = [
            "Dec 31 23:30:00 host sshd[10]: Failed password for root from 203.0.113.5 port 2222 ssh2",
            "Jan  1 00:30:00 host sshd[11]: Accepted publickey for ops from 100.64.0.9 port 2223 ssh2",
        ]
        res = mon.parse_auth_lines(lines, now_dt=now_dt)
        self.assertEqual(res["failedLoginAttempts24h"], 1)
        self.assertEqual(
            res["successfulExternalLogins"],
            [{"ip": "100.64.0.9", "user": "ops", "count": 1}],
        )

    def test_parse_fail2ban_status(self):
        sample = """Status for the jail: sshd
|- Filter
|  |- Currently failed: 2
|  |- Total failed:     145
|  `- File list:        /var/log/auth.log
`- Actions
   |- Currently banned: 4
   |- Total banned:     57
   `- Banned IP list:   45.148.10.92 91.200.12.5 185.220.101.4 203.0.113.10
"""
        self.assertEqual(mon.parse_fail2ban_status(sample), (4, 57))
        self.assertEqual(mon.parse_fail2ban_status("Error: jail not found"), (0, 0))

    def test_parse_fail2ban_bans_24h(self):
        now_dt = datetime(2026, 12, 20, 23, 7, 0, tzinfo=timezone.utc)
        lines = [
            "2026-12-19 20:00:00,100 fail2ban.actions [100]: NOTICE [sshd] Ban 198.51.100.1",
            "2026-12-20 12:00:00,123 fail2ban.actions [100]: NOTICE [sshd] Ban 45.148.10.92",
            "2026-12-20 12:05:00,456 fail2ban.actions [100]: NOTICE [sshd] Restore Ban 45.148.10.92",
            "2026-12-20 12:10:00,789 fail2ban.actions [100]: NOTICE [sshd] Unban 45.148.10.92",
            "2026-12-20T13:00:00Z host fail2ban.actions[100]: NOTICE [sshd] Ban 91.200.12.5",
            "Dec 20 14:00:00 host fail2ban.actions[100]: NOTICE [sshd] Ban 2001:db8::9",
        ]
        self.assertEqual(mon.parse_fail2ban_bans_24h(lines, now_dt=now_dt), 3)

    def test_proc_parsers_meminfo_detail_and_uptime(self):
        with tempfile.TemporaryDirectory() as tmp:
            mem_path = os.path.join(tmp, "meminfo")
            with open(mem_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "MemTotal:        2048000 kB\n"
                    "MemFree:          256000 kB\n"
                    "MemAvailable:    1024000 kB\n"
                    "Buffers:           65536 kB\n"
                    "Cached:           327680 kB\n"
                    "SwapTotal:        524288 kB\n"
                    "SwapFree:         262144 kB\n"
                )
            up_path = os.path.join(tmp, "uptime")
            with open(up_path, "w", encoding="utf-8") as fh:
                fh.write("12345.67 23456.78\n")

            self.assertEqual(mon.read_meminfo(mem_path), (1000, 2000, 256, 512))
            detail = mon.read_meminfo_detail(mem_path)
            self.assertEqual(detail["memAvailableMb"], 1000)
            self.assertEqual(detail["memBuffersMb"], 64)
            self.assertEqual(detail["memCachedMb"], 320)
            self.assertEqual(mon.read_uptime_sec(up_path), 12345)

    def test_parse_net_dev_and_compute_net_rates(self):
        net_sample = [
            "Inter-|   Receive                                                |  Transmit",
            " face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed",
            "    lo: 99999999  1000    0    0    0     0          0         0 99999999  1000    0    0    0     0       0          0",
            "  eth0:1000000    5000    0    0    0     0          0         0  250000   2000    0    0    0     0       0          0",
            "tailscale0: 500000 1000   0    0    0     0          0         0  100000   1000    0    0    0     0       0          0",
        ]
        rx, tx = mon.parse_net_dev(net_sample)
        self.assertEqual(rx, 1_500_000)
        self.assertEqual(tx, 350_000)

        with tempfile.TemporaryDirectory() as tmp:
            rx0, tx0 = mon.compute_net_rates(1_500_000, 350_000, state_dir=tmp, now_ts=1000.0)
            self.assertEqual((rx0, tx0), (0.0, 0.0))

            rx1, tx1 = mon.compute_net_rates(1_510_000, 352_000, state_dir=tmp, now_ts=1010.0)
            self.assertEqual(rx1, 1000.0)
            self.assertEqual(tx1, 200.0)

            # Counter reset (reboot) clamped to 0.0 instead of negative
            rx2, tx2 = mon.compute_net_rates(100, 50, state_dir=tmp, now_ts=1020.0)
            self.assertEqual((rx2, tx2), (0.0, 0.0))

    def test_parse_top_ram_processes_sorts_limits_and_redacts_secrets(self):
        uid = os.getuid()
        with tempfile.TemporaryDirectory() as tmp:
            # Create 12 processes + 1 kernel thread (VmRSS = 0)
            for idx in range(12):
                pdir = os.path.join(tmp, str(1000 + idx))
                os.makedirs(pdir)
                rss_kb = (idx + 1) * 10240
                with open(os.path.join(pdir, "status"), "w", encoding="utf-8") as fh:
                    fh.write(f"Name:\tproc{idx}\nUid:\t{uid}\t{uid}\t{uid}\t{uid}\nVmRSS:\t{rss_kb} kB\n")
                with open(os.path.join(pdir, "cmdline"), "wb") as fh:
                    if idx == 11:
                        fh.write(
                            b"/usr/bin/node\x00server.js\x00--token\x00supersecret123\x00"
                            b"API_KEY=mysecretkey\x00https://alice:hunter2@example.com/hook"
                        )
                    else:
                        fh.write(f"/usr/bin/worker-{idx}\x00--id={idx}".encode("utf-8"))

            kdir = os.path.join(tmp, "2")
            os.makedirs(kdir)
            with open(os.path.join(kdir, "status"), "w", encoding="utf-8") as fh:
                fh.write("Name:\tkthreadd\nUid:\t0\t0\t0\t0\n")

            top = mon.parse_top_ram_processes(proc_root=tmp, mem_total_kb=2_048_000, limit=10)
            self.assertEqual(len(top), 10)
            self.assertEqual(top[0]["pid"], 1011)
            self.assertEqual(top[0]["rssMb"], 120.0)
            self.assertGreater(top[0]["memPct"], 0.0)
            self.assertNotIn("supersecret123", top[0]["cmd"])
            self.assertNotIn("mysecretkey", top[0]["cmd"])
            self.assertNotIn("hunter2", top[0]["cmd"])
            self.assertIn("***", top[0]["cmd"])
            # Sorted strictly descending by rssMb
            for a, b in zip(top, top[1:]):
                self.assertGreaterEqual(a["rssMb"], b["rssMb"])

    def test_append_and_trim_history_keeps_latest_120_points(self):
        with tempfile.TemporaryDirectory() as tmp:
            hist_path = os.path.join(tmp, "monitor_history.jsonl")
            with open(hist_path, "w", encoding="utf-8") as fh:
                fh.write("corrupt-json-line\n")
                for i in range(125):
                    fh.write(json.dumps({"ts": 1000 + i, "label": "00:00", "cpuAvg": float(i)}) + "\n")

            history = mon.append_and_trim_history(
                {"ts": 2000, "label": "01:00", "cpuAvg": 42.0},
                state_dir=tmp,
                max_points=120,
            )
            self.assertEqual(len(history), 120)
            self.assertEqual(history[0]["ts"], 1006)
            self.assertEqual(history[-1]["ts"], 2000)

            with open(hist_path, "r", encoding="utf-8") as fh:
                disk_lines = [ln for ln in fh.read().splitlines() if ln.strip()]
            self.assertEqual(len(disk_lines), 120)

    def test_sample_skips_auth_scan_and_records_history(self):
        now_dt = datetime(2026, 12, 20, 23, 7, 15, tzinfo=timezone.utc)
        with tempfile.TemporaryDirectory() as tmp:
            with (
                mock.patch.object(mon, "read_cpu_stats", return_value=(12.4, 38.0)),
                mock.patch.object(mon, "read_loadavg", return_value=(0.42, 0.35, 0.28)),
                mock.patch.object(
                    mon,
                    "read_meminfo_detail",
                    return_value={
                        "memUsedMb": 900,
                        "memTotalMb": 1945,
                        "memAvailableMb": 1045,
                        "memCachedMb": 410,
                        "memBuffersMb": 52,
                        "swapUsedMb": 50,
                        "swapTotalMb": 512,
                        "memTotalKb": 1945 * 1024,
                    },
                ),
                mock.patch.object(mon, "read_disk_usage", return_value=(14.5, 40.0)),
                mock.patch.object(mon, "read_net_dev", return_value=(102400, 51200)),
                mock.patch.object(mon, "read_uptime_sec", return_value=86400),
                mock.patch.object(mon, "get_hostname", return_value="vps-prod"),
                mock.patch.object(mon, "get_server_ip", return_value="100.64.12.34"),
                mock.patch.object(mon, "get_tmux_session_count", return_value=3),
                mock.patch.object(mon, "get_ssh_client_count", return_value=2),
                mock.patch.object(mon, "is_timer_active", return_value=True),
                mock.patch.object(mon, "read_auth_logs_24h", side_effect=AssertionError("sample must skip auth scan")),
                mock.patch.object(mon, "get_fail2ban_info", side_effect=AssertionError("sample must skip fail2ban")),
            ):
                res = mon.cmd_sample(now_dt=now_dt, state_dir=tmp)

            self.assertEqual(set(res.keys()), EXPECTED_SAMPLE_KEYS)
            self.assertEqual(res["status"], "OK")
            self.assertEqual(res["version"], "2.0.0")
            self.assertEqual(res["cpuAvg"], 12.4)
            self.assertEqual(res["cpuPeak"], 38.0)
            self.assertTrue(res["timerActive"])
            self.assertEqual(len(res["history"]), 1)
            self.assertEqual(res["history"][0]["label"], "23:07")
            self.assertIn("20 Dec 2026", res["history"][0]["fullTime"])
            self.assertIsInstance(res["topRamProcesses"], list)
            self.assertGreater(res["agentPeakRamMb"], 0.0)
            self.assertLess(res["agentPeakRamMb"], 32.0)

    def test_snapshot_schema_and_permission_note(self):
        now_dt = datetime(2026, 12, 20, 23, 7, 0, tzinfo=timezone.utc)
        with tempfile.TemporaryDirectory() as tmp:
            with (
                mock.patch.object(mon, "read_cpu_stats", return_value=(12.5, 25.0)),
                mock.patch.object(mon, "read_loadavg", return_value=(0.42, 0.35, 0.28)),
                mock.patch.object(
                    mon,
                    "read_meminfo_detail",
                    return_value={
                        "memUsedMb": 900,
                        "memTotalMb": 1945,
                        "memAvailableMb": 1045,
                        "memCachedMb": 300,
                        "memBuffersMb": 40,
                        "swapUsedMb": 50,
                        "swapTotalMb": 512,
                        "memTotalKb": 1945 * 1024,
                    },
                ),
                mock.patch.object(mon, "read_disk_usage", return_value=(14.5, 40.0)),
                mock.patch.object(mon, "read_net_dev", return_value=(1000, 2000)),
                mock.patch.object(mon, "read_uptime_sec", return_value=86400),
                mock.patch.object(mon, "get_hostname", return_value="vps-prod"),
                mock.patch.object(mon, "get_server_ip", return_value="100.64.12.34"),
                mock.patch.object(mon, "get_tmux_session_count", return_value=3),
                mock.patch.object(mon, "get_ssh_client_count", return_value=2),
                mock.patch.object(mon, "is_timer_active", return_value=False),
                mock.patch.object(mon, "get_fail2ban_info", return_value=("active", 2, 15, True)),
                mock.patch.object(mon, "read_fail2ban_bans_24h", return_value=(5, False)),
                mock.patch.object(mon, "read_auth_logs_24h", return_value=([], True)),
            ):
                snap = mon.cmd_snapshot(now_dt=now_dt, state_dir=tmp)

        self.assertEqual(set(snap.keys()), EXPECTED_SNAPSHOT_KEYS)
        self.assertEqual(snap["status"], "OK")
        self.assertEqual(snap["version"], "2.0.0")
        self.assertEqual(snap["reportDate"], "20 Dec 2026")
        self.assertEqual(snap["reportTime"], "23.07")
        self.assertEqual(snap["fail2banStatus"], "active")
        self.assertEqual(snap["currentlyBanned"], 2)
        self.assertEqual(snap["totalBanned"], 15)
        self.assertEqual(snap["bannedLast24h"], 5)
        self.assertIn("adm", snap["permissionNote"])
        self.assertIn("fail2ban", snap["permissionNote"])
        self.assertGreater(snap["agentPeakRamMb"], 0.0)
        self.assertLess(snap["agentPeakRamMb"], 32.0)

    def test_enable_disable_timer_fallback_and_unit_generation(self):
        with tempfile.TemporaryDirectory() as tmp:
            with mock.patch.object(mon, "_user_systemd_available", return_value=False):
                res = mon.cmd_enable_timer(config_dir=tmp)
            self.assertEqual(res["status"], "OK")
            self.assertFalse(res["timerActive"])
            self.assertIn("systemd --user", res["message"])

            with (
                mock.patch.object(mon, "_user_systemd_available", return_value=True),
                mock.patch.object(mon, "_run", return_value=(0, "", "")),
                mock.patch.object(mon, "is_timer_active", return_value=True),
            ):
                enabled = mon.cmd_enable_timer(script_path="/home/u/.local/lib/roxterm/roxterm-monitor.py", config_dir=tmp)
            self.assertEqual(enabled["status"], "OK")
            self.assertTrue(enabled["timerActive"])
            svc_file = os.path.join(tmp, "systemd", "user", "roxterm-monitor.service")
            tmr_file = os.path.join(tmp, "systemd", "user", "roxterm-monitor.timer")
            self.assertTrue(os.path.exists(svc_file))
            self.assertTrue(os.path.exists(tmr_file))
            with open(svc_file, "r", encoding="utf-8") as fh:
                svc_text = fh.read()
            self.assertIn("MemoryMax=28M", svc_text)
            self.assertIn("Nice=19", svc_text)
            self.assertIn("IOSchedulingClass=idle", svc_text)
            with open(tmr_file, "r", encoding="utf-8") as fh:
                self.assertIn("OnUnitActiveSec=60s", fh.read())

            with (
                mock.patch.object(mon, "_user_systemd_available", return_value=True),
                mock.patch.object(mon, "_run", return_value=(0, "", "")),
            ):
                disabled = mon.cmd_disable_timer(config_dir=tmp)
            self.assertFalse(disabled["timerActive"])
            self.assertFalse(os.path.exists(svc_file))
            self.assertFalse(os.path.exists(tmr_file))

    def test_cli_snapshot_and_sample_single_line_json_and_peak_ram(self):
        script_dir = os.path.dirname(_SCRIPT_PATH)
        with tempfile.TemporaryDirectory() as tmp:
            env = {k: v for k, v in os.environ.items() if k != "PYTHONPATH"}
            env["HOME"] = tmp
            for subcmd, expected_keys in (
                ("sample", EXPECTED_SAMPLE_KEYS),
                ("snapshot", EXPECTED_SNAPSHOT_KEYS),
            ):
                proc = subprocess.run(
                    [sys.executable, _SCRIPT_PATH, subcmd],
                    capture_output=True,
                    text=True,
                    cwd=script_dir,
                    env=env,
                    timeout=10,
                    check=False,
                )
                self.assertEqual(proc.returncode, 0, proc.stderr)
                lines = proc.stdout.strip().splitlines()
                self.assertEqual(len(lines), 1)
                payload = json.loads(lines[0])
                self.assertEqual(set(payload.keys()), expected_keys)
                self.assertEqual(payload["status"], "OK")
                self.assertGreater(payload["agentPeakRamMb"], 0.0)
                self.assertLess(payload["agentPeakRamMb"], 25.0)


if __name__ == "__main__":
    unittest.main()
