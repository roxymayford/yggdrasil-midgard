#!/usr/bin/env python3
"""Helper server monitoring ringan RoxTerm (on-demand, zero daemon, stdlib-only)."""
import argparse, hashlib, ipaddress, json, os, re, shutil, socket, subprocess, sys, time
from collections import Counter
from datetime import datetime, timedelta

SCRIPT_VERSION = "1.0.0"
MONTHS = ("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
LOCALHOST = frozenset({"127.0.0.1", "::1"})
_RE_ISO = re.compile(r"^(\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}:\d{2})(?:[.,]\d+)?(Z|[+-]\d{2}:?\d{2})?")
_RE_SYS = re.compile(r"^([A-Z][a-z]{2})\s+(\d{1,2})\s+(\d{2}):(\d{2}):(\d{2})\b")
_IP = r"([0-9a-fA-F:.]*[.:][0-9a-fA-F:.]+)"
_AUTH_FAIL = (
    re.compile(rf"\bFailed (?:password|publickey|keyboard-interactive(?:/pam)?|none) for (?:invalid user )?\S+ from {_IP}(?:\s+port\s+\d+)?\b"),
    re.compile(rf"\bInvalid user\b.*?\bfrom {_IP}(?:\s+port\s+\d+)?\b"),
    re.compile(rf"\b(?:Connection (?:closed|reset)|Disconnected) (?:by|from) (?:invalid|authenticating) user\b.*?\s{_IP}(?:\s+port\s+\d+)?(?:\s+\[preauth\])?\s*$"),
)
_RE_ACC = re.compile(rf"\bAccepted (?:publickey|password|keyboard-interactive(?:/pam)?) for (\S+) from {_IP}(?:\s+port\s+\d+)?\b")
_RE_CUR = re.compile(r"Currently banned:\s*(\d+)", re.I)
_RE_TOT = re.compile(r"Total banned:\s*(\d+)", re.I)
_RE_BAN = re.compile(rf"(?<!Restore )\bBan\s+{_IP}\b")


def _ip(raw):
    s = raw.strip()
    if s.startswith("::ffff:"):
        s = s[7:]
    try:
        return str(ipaddress.ip_address(s))
    except ValueError:
        return None


def _run(args, timeout=2.0):
    try:
        p = subprocess.run(args, capture_output=True, text=True, timeout=timeout, stdin=subprocess.DEVNULL, env={**os.environ, "LC_ALL": "C"}, errors="replace")
        return p.returncode, p.stdout, p.stderr
    except (FileNotFoundError, subprocess.TimeoutExpired, OSError) as exc:
        return -1, "", str(exc)


def _run_sudo_fallback(args, timeout=2.5):
    rc, out, err = _run(args, timeout)
    if rc == 0 or not shutil.which("sudo"):
        return rc, out, err
    rc_s, out_s, err_s = _run(["sudo", "-n", *args], timeout)
    return (rc_s, out_s, err_s) if rc_s == 0 else (rc, out, err)


def parse_log_timestamp(line, now_dt=None):
    ref = now_dt or datetime.now().astimezone()
    m = _RE_ISO.match(line)
    if m:
        base, tz = m.group(1).replace(" ", "T"), m.group(2)
        try:
            if tz:
                tz = "+00:00" if tz == "Z" else (f"{tz[:3]}:{tz[3:]}" if len(tz) == 5 else tz)
                return datetime.fromisoformat(f"{base}{tz}").timestamp()
            dt = datetime.fromisoformat(base)
            return (dt.replace(tzinfo=now_dt.tzinfo) if now_dt and now_dt.tzinfo else dt).timestamp()
        except ValueError:
            return None
    m = _RE_SYS.match(line)
    if m and m.group(1) in MONTHS:
        mon, day, hh, mm, ss = MONTHS.index(m.group(1)) + 1, int(m.group(2)), int(m.group(3)), int(m.group(4)), int(m.group(5))
        for yr in (ref.year, ref.year - 1):
            try:
                dt = datetime(yr, mon, day, hh, mm, ss, tzinfo=ref.tzinfo)
                if yr != ref.year or (dt - ref) <= timedelta(days=180):
                    return dt.timestamp()
            except ValueError:
                pass
    return None


def _in_24h(ts, now_ts):
    return ts is not None and (now_ts - 86400) <= ts <= (now_ts + 300)


def _stat_sample(path):
    try:
        with open(path, "r") as fh:
            p = fh.readline().split()
    except OSError:
        return None
    if len(p) < 5 or p[0] != "cpu":
        return None
    v = [int(x) for x in p[1:9]]
    return sum(v), v[3] + (v[4] if len(v) > 4 else 0)


def read_cpu_percent(sample_sec=0.1, stat_path="/proc/stat"):
    s1 = _stat_sample(stat_path)
    if not s1:
        return 0.0
    if sample_sec > 0:
        time.sleep(sample_sec)
    s2 = _stat_sample(stat_path)
    if not s2 or s2[0] <= s1[0]:
        return 0.0
    return round(max(0.0, min(100.0, (s2[0] - s1[0] - (s2[1] - s1[1])) * 100.0 / (s2[0] - s1[0]))), 1)


def read_uptime_sec(path="/proc/uptime"):
    try:
        with open(path, "r") as fh:
            return max(0, int(float(fh.readline().split()[0])))
    except (OSError, ValueError, IndexError):
        return 0


def read_meminfo(path="/proc/meminfo"):
    kv = {}
    try:
        with open(path, "r") as fh:
            for ln in fh:
                if ":" in ln:
                    k, rest = ln.split(":", 1)
                    tok = rest.strip().split()
                    if tok and tok[0].isdigit():
                        kv[k] = int(tok[0])
    except OSError:
        return 0, 0, 0, 0
    mt = kv.get("MemTotal", 0)
    mu = max(0, mt - kv["MemAvailable"]) if "MemAvailable" in kv else max(0, mt - kv.get("MemFree", 0) - kv.get("Buffers", 0) - kv.get("Cached", 0))
    st = kv.get("SwapTotal", 0)
    return mu // 1024, mt // 1024, max(0, st - kv.get("SwapFree", 0)) // 1024, st // 1024


def read_loadavg():
    try:
        return tuple(round(x, 2) for x in os.getloadavg())
    except OSError:
        return 0.0, 0.0, 0.0


def read_disk_usage(path="/"):
    try:
        u = shutil.disk_usage(path)
        g = float(1024 ** 3)
        return round(u.used / g, 2), round(u.total / g, 2)
    except OSError:
        return 0.0, 0.0


def get_hostname():
    try:
        return socket.gethostname() or os.uname().nodename
    except OSError:
        return "unknown"


def get_server_ip():
    rc, out, _ = _run(["hostname", "-I"], 1.5)
    if rc == 0 and out.strip():
        ips = [ip for t in out.split() if (ip := _ip(t)) and ip not in LOCALHOST]
        if ips:
            return next((ip for ip in ips if ":" not in ip), ips[0])
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.settimeout(0.5)
            s.connect(("1.1.1.1", 80))
            return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"


def get_tmux_session_count():
    if not shutil.which("tmux"):
        return 0
    rc, out, _ = _run(["tmux", "list-sessions", "-F", "#{session_name}"], 2.0)
    return sum(1 for ln in out.splitlines() if ln.strip()) if rc == 0 else 0


def get_ssh_client_count():
    total, ok = 0, False
    for p in ("/proc/net/tcp", "/proc/net/tcp6"):
        try:
            with open(p, "r") as fh:
                ok = True
                next(fh, None)
                total += sum(1 for ln in fh if len(c := ln.split()) >= 4 and c[3] == "01" and c[1].endswith(":0016"))
        except OSError:
            pass
    if ok:
        return total
    if shutil.which("ss"):
        rc, out, _ = _run(["ss", "-Htn", "state", "established", "(", "sport", "=", ":22", ")"], 1.5)
        if rc == 0:
            return sum(1 for ln in out.splitlines() if ln.strip())
    rc, out, _ = _run(["who"], 1.5)
    return sum(1 for ln in out.splitlines() if ln.strip() and "tmux(" not in ln) if rc == 0 else 0


def parse_fail2ban_status(output):
    mc, mt = _RE_CUR.search(output), _RE_TOT.search(output)
    return (int(mc.group(1)) if mc else 0, int(mt.group(1)) if mt else 0)


def get_fail2ban_info():
    installed = bool(shutil.which("fail2ban-client") or shutil.which("fail2ban-server") or os.path.isdir("/etc/fail2ban"))
    _, out, _ = _run(["systemctl", "is-active", "fail2ban"], 2.0)
    raw = out.strip().lower()
    st = raw if raw in ("active", "failed") else ("inactive" if installed else "not-installed")
    if st != "active":
        return st, 0, 0, False
    rc, out_c, err_c = _run_sudo_fallback(["fail2ban-client", "status", "sshd"], 2.0)
    if rc == 0:
        return st, *parse_fail2ban_status(out_c), False
    low = f"{out_c} {err_c}".lower()
    return st, 0, 0, (any(k in low for k in ("permission", "socket", "unable to contact")) or rc in (1, 255))


def _ref(now_ts, now_dt):
    dt = now_dt if now_dt is not None else (datetime.fromtimestamp(now_ts).astimezone() if now_ts is not None else datetime.now().astimezone())
    return dt, (now_ts if now_ts is not None else dt.timestamp())


def parse_fail2ban_bans_24h(lines, now_ts=None, now_dt=None):
    ref_dt, ref_ts = _ref(now_ts, now_dt)
    return sum(1 for ln in lines if "Ban " in ln and _in_24h(parse_log_timestamp(ln, ref_dt), ref_ts) and (m := _RE_BAN.search(ln)) and _ip(m.group(1)))


def parse_auth_lines(lines, now_ts=None, now_dt=None):
    ref_dt, ref_ts = _ref(now_ts, now_dt)
    failed, ips, acc = 0, Counter(), Counter()
    for ln in lines:
        if not ln or not _in_24h(parse_log_timestamp(ln, ref_dt), ref_ts):
            continue
        if m := _RE_ACC.search(ln):
            if (ip := _ip(m.group(2))) and ip not in LOCALHOST:
                acc[(ip, m.group(1))] += 1
            continue
        for pat in _AUTH_FAIL:
            if (m := pat.search(ln)) and (ip := _ip(m.group(1))):
                failed += 1
                ips[ip] += 1
                break
    return {
        "failedLoginAttempts24h": failed,
        "topAggressiveIps": [{"ip": ip, "attempts": n} for ip, n in sorted(ips.items(), key=lambda kv: (-kv[1], kv[0]))[:5]],
        "successfulExternalLogins": [{"ip": ip, "user": u, "count": n} for (ip, u), n in sorted(acc.items(), key=lambda kv: (-kv[1], kv[0][0], kv[0][1]))[:10]],
    }


def _sudo_tail(path, max_bytes):
    if not shutil.which("sudo"):
        return None
    rc, out, _ = _run(["sudo", "-n", "tail", "-c", str(max_bytes), path], 2.5)
    return out.splitlines() if rc == 0 else None


def _iter_file_tail(path, max_bytes):
    with open(path, "rb") as fh:
        fh.seek(0, os.SEEK_END)
        start = max(0, fh.tell() - max_bytes)
        fh.seek(start)
        if start > 0:
            fh.readline()
        for raw in fh:
            yield raw.decode("utf-8", errors="replace").rstrip("\r\n")


def _tail_lines(path, max_bytes, allow_sudo=True):
    try:
        os.lstat(path)
        with open(path, "rb"):
            pass
        return _iter_file_tail(path, max_bytes), False
    except FileNotFoundError:
        return None, False
    except PermissionError:
        if allow_sudo and (lines := _sudo_tail(path, max_bytes)) is not None:
            return lines, False
        return None, True
    except OSError:
        return None, False


def _journalctl(unit_args, timeout=3.0):
    if not shutil.which("journalctl"):
        return None, False
    cmd = ["journalctl", *unit_args, "--since", "24 hours ago", "--no-pager", "-q"]
    rc, out, err = _run(cmd, timeout)
    low = err.lower()
    denied = any(k in low for k in ("not seeing messages", "insufficient permissions", "permission denied"))
    if rc == 0 and not denied:
        return out.splitlines(), False
    if shutil.which("sudo"):
        rc_s, out_s, _ = _run(["sudo", "-n", *cmd], 2.5)
        if rc_s == 0:
            return out_s.splitlines(), False
    return None, denied or rc != 0


def read_auth_logs_24h():
    denied_any = False
    for path in ("/var/log/auth.log", "/var/log/secure"):
        lines, denied = _tail_lines(path, 8 * 1024 * 1024)
        if lines is not None:
            return lines, False
        denied_any = denied_any or denied
    j_lines, j_denied = _journalctl(["-u", "ssh", "-u", "sshd"], 3.0)
    return (j_lines, False) if j_lines is not None else ([], denied_any or j_denied)


def read_fail2ban_bans_24h(f2b_status):
    if f2b_status == "not-installed":
        return 0, False
    f2b_log, f2b_max = "/var/log/fail2ban.log", 4 * 1024 * 1024
    lines, log_denied = _tail_lines(f2b_log, f2b_max, allow_sudo=False)
    if lines is not None:
        return parse_fail2ban_bans_24h(lines), False
    j_lines, j_denied = _journalctl(["-u", "fail2ban"], 2.5)
    if j_lines:
        return parse_fail2ban_bans_24h(j_lines), False
    if log_denied:
        if (s_lines := _sudo_tail(f2b_log, f2b_max)) is not None:
            return parse_fail2ban_bans_24h(s_lines), False
        return 0, True
    return 0, (j_lines is None and j_denied)


def cmd_version(script_path=__file__):
    try:
        with open(script_path, "rb") as fh:
            sha = hashlib.sha256(fh.read()).hexdigest()
    except OSError:
        sha = ""
    return {"status": "OK", "version": SCRIPT_VERSION, "sha256": sha}


def cmd_snapshot(now_dt=None):
    ref = now_dt or datetime.now().astimezone()
    cpu_pct, (l1, l5, l15) = read_cpu_percent(0.1), read_loadavg()
    mu, mt, su, st = read_meminfo()
    du, dt_gb = read_disk_usage("/")
    f2b_st, cur_ban, tot_ban, f2b_c_denied = get_fail2ban_info()
    ban_24h, f2b_l_denied = read_fail2ban_bans_24h(f2b_st)
    auth_lines, auth_denied = read_auth_logs_24h()
    auth = parse_auth_lines(auth_lines, now_dt=ref)
    notes = []
    if auth_denied:
        notes.append("Log SSH memerlukan izin baca grup 'adm'/'systemd-journal' atau sudo tanpa sandi.")
    if f2b_c_denied or f2b_l_denied:
        notes.append("Status/log fail2ban memerlukan izin sudo tanpa sandi atau grup 'adm'.")
    return {
        "status": "OK", "version": SCRIPT_VERSION,
        "hostname": get_hostname(), "serverIp": get_server_ip(),
        "reportDate": f"{ref.day:02d} {MONTHS[ref.month - 1]} {ref.year}",
        "reportTime": f"{ref.hour:02d}.{ref.minute:02d}",
        "uptimeSec": read_uptime_sec(), "cpuCores": os.cpu_count() or 1,
        "cpuPercent": cpu_pct, "load1": l1, "load5": l5, "load15": l15,
        "memUsedMb": mu, "memTotalMb": mt, "swapUsedMb": su, "swapTotalMb": st,
        "diskUsedGb": du, "diskTotalGb": dt_gb,
        "tmuxSessionCount": get_tmux_session_count(), "sshClientCount": get_ssh_client_count(),
        "fail2banStatus": f2b_st, "failedLoginAttempts24h": auth["failedLoginAttempts24h"],
        "bannedLast24h": ban_24h, "currentlyBanned": cur_ban, "totalBanned": tot_ban,
        "topAggressiveIps": auth["topAggressiveIps"],
        "successfulExternalLogins": auth["successfulExternalLogins"],
        "permissionNote": " ".join(notes),
    }


def main(argv=None):
    ap = argparse.ArgumentParser(description="RoxTerm lightweight on-demand server monitor")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("version")
    sub.add_parser("snapshot")
    args = ap.parse_args(argv)
    try:
        payload = cmd_version() if args.cmd == "version" else cmd_snapshot()
    except Exception as exc:
        payload = {"status": "ERROR", "message": f"Kesalahan server monitor: {exc}"}
    print(json.dumps(payload, ensure_ascii=True, separators=(",", ":")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
