"""Unit test untuk helper server monitoring ringan roxterm-monitor.py."""

import hashlib
import importlib.util
import io
import json
import os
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


EXPECTED_SNAPSHOT_KEYS = {
    "status",
    "version",
    "hostname",
    "serverIp",
    "reportDate",
    "reportTime",
    "uptimeSec",
    "cpuCores",
    "cpuPercent",
    "load1",
    "load5",
    "load15",
    "memUsedMb",
    "memTotalMb",
    "swapUsedMb",
    "swapTotalMb",
    "diskUsedGb",
    "diskTotalGb",
    "tmuxSessionCount",
    "sshClientCount",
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
    def test_script_size_under_15kb(self):
        size_bytes = os.path.getsize(_SCRIPT_PATH)
        self.assertLess(size_bytes, 15 * 1024)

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
        self.assertEqual(payload["version"], "1.0.0")
        self.assertEqual(payload["sha256"], expected_sha)

    def test_parse_auth_lines_mixed_timestamps_and_filtering(self):
        now_dt = datetime(2026, 12, 20, 23, 7, 0, tzinfo=timezone.utc)
        lines = [
            # >24h lama (harus diabaikan)
            "2026-12-19T22:59:59Z host sshd[100]: Failed password for root from 198.51.100.99 port 1111 ssh2",
            "Dec 19 22:00:00 host sshd[101]: Accepted publickey for ubuntu from 198.51.100.88 port 1112 ssh2",
            # Dalam 24 jam - berbagai pola gagal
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
            # Login sukses eksternal vs localhost
            "2026-12-20T20:00:00Z host sshd[301]: Accepted publickey for ubuntu from 100.64.12.34 port 51001 ssh2",
            "2026-12-20T21:00:00Z host sshd[302]: Accepted password for ubuntu from 100.64.12.34 port 51002 ssh2",
            "Dec 20 22:00:00 host sshd[303]: Accepted publickey for deploy from 100.64.99.1 port 51003 ssh2",
            "Dec 20 22:10:00 host sshd[304]: Accepted publickey for localuser from 127.0.0.1 port 51004 ssh2",
            "Dec 20 22:11:00 host sshd[305]: Accepted password for localuser from ::1 port 51005 ssh2",
        ]
        res = mon.parse_auth_lines(lines, now_dt=now_dt)
        self.assertEqual(res["failedLoginAttempts24h"], 10)
        # Harus dibatasi top 5 descending
        self.assertEqual(len(res["topAggressiveIps"]), 5)
        self.assertEqual(res["topAggressiveIps"][0], {"ip": "45.148.10.92", "attempts": 3})
        self.assertEqual(res["topAggressiveIps"][1]["attempts"], 2)
        self.assertIn(
            res["topAggressiveIps"][1]["ip"],
            {"91.200.12.5", "185.220.101.4"},
        )
        # Login sukses harus mengecualikan 127.0.0.1 & ::1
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

    def test_proc_parsers_meminfo_and_uptime(self):
        with tempfile.TemporaryDirectory() as tmp:
            mem_path = os.path.join(tmp, "meminfo")
            with open(mem_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "MemTotal:        2048000 kB\n"
                    "MemFree:          256000 kB\n"
                    "MemAvailable:    1024000 kB\n"
                    "SwapTotal:        524288 kB\n"
                    "SwapFree:         262144 kB\n"
                )
            up_path = os.path.join(tmp, "uptime")
            with open(up_path, "w", encoding="utf-8") as fh:
                fh.write("12345.67 23456.78\n")

            self.assertEqual(mon.read_meminfo(mem_path), (1000, 2000, 256, 512))
            self.assertEqual(mon.read_uptime_sec(up_path), 12345)

    def test_snapshot_schema_and_permission_note(self):
        now_dt = datetime(2026, 12, 20, 23, 7, 0, tzinfo=timezone.utc)
        with (
            mock.patch.object(mon, "read_cpu_percent", return_value=12.5),
            mock.patch.object(mon, "read_loadavg", return_value=(0.42, 0.35, 0.28)),
            mock.patch.object(mon, "read_meminfo", return_value=(900, 1945, 50, 512)),
            mock.patch.object(mon, "read_disk_usage", return_value=(14.5, 40.0)),
            mock.patch.object(mon, "read_uptime_sec", return_value=86400),
            mock.patch.object(mon, "get_hostname", return_value="vps-prod"),
            mock.patch.object(mon, "get_server_ip", return_value="100.64.12.34"),
            mock.patch.object(mon, "get_tmux_session_count", return_value=3),
            mock.patch.object(mon, "get_ssh_client_count", return_value=2),
            mock.patch.object(mon, "get_fail2ban_info", return_value=("active", 2, 15, True)),
            mock.patch.object(mon, "read_fail2ban_bans_24h", return_value=(5, False)),
            mock.patch.object(mon, "read_auth_logs_24h", return_value=([], True)),
        ):
            snap = mon.cmd_snapshot(now_dt=now_dt)

        self.assertEqual(set(snap.keys()), EXPECTED_SNAPSHOT_KEYS)
        self.assertEqual(snap["status"], "OK")
        self.assertEqual(snap["version"], "1.0.0")
        self.assertEqual(snap["reportDate"], "20 Dec 2026")
        self.assertEqual(snap["reportTime"], "23.07")
        self.assertEqual(snap["fail2banStatus"], "active")
        self.assertEqual(snap["currentlyBanned"], 2)
        self.assertEqual(snap["totalBanned"], 15)
        self.assertEqual(snap["bannedLast24h"], 5)
        self.assertIn("adm", snap["permissionNote"])
        self.assertIn("fail2ban", snap["permissionNote"])

    def test_cli_snapshot_single_line_json(self):
        buf = io.StringIO()
        with (
            mock.patch.object(mon, "read_cpu_percent", return_value=5.0),
            redirect_stdout(buf),
        ):
            rc = mon.main(["snapshot"])
        self.assertEqual(rc, 0)
        lines = buf.getvalue().strip().splitlines()
        self.assertEqual(len(lines), 1)
        payload = json.loads(lines[0])
        self.assertEqual(set(payload.keys()), EXPECTED_SNAPSHOT_KEYS)
        self.assertEqual(payload["status"], "OK")


if __name__ == "__main__":
    unittest.main()
