#!/usr/bin/env python3
"""Helper server monitoring ringan RoxTerm v2.0 (on-demand + timer 0 MB idle, stdlib-only)."""
import json, os, re, shutil, socket, subprocess, sys, time
from collections import Counter
from datetime import datetime, timedelta

SCRIPT_VERSION = "2.0.0"
HISTORY_MAX_LINES = 120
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
_RE_SENSITIVE_KV = re.compile(r"(?i)^([A-Z0-9_.-]*(?:PASS(?:WORD)?|TOKEN|SECRET|API_?KEY|AUTH|CREDENTIAL|COOKIE|SESSION|BEARER)[A-Z0-9_.-]*)=.+")
_RE_SENSITIVE_FLAG = re.compile(r"(?i)^--?(?:pass(?:word|wd)?|token|secret|api-?key|auth|bearer|key)(?:=(.+))?$")
_RE_URL_CREDS = re.compile(r"(?i)([a-z][a-z0-9+.-]*://)([^:@/\s]+):([^@/\s]+)@")


def get_state_dir():
    return os.path.join(os.path.expanduser("~"), ".local", "lib", "roxterm")


def _ip(raw):
    import ipaddress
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


def _atomic_write_text(path, text, mode=0o600):
    parent = os.path.dirname(path)
    if parent:
        os.makedirs(parent, mode=0o700, exist_ok=True)
    tmp = f"{path}.tmp.{os.getpid()}"
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, mode)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            fh.write(text)
        os.replace(tmp, path)
    except Exception:
        try:
            os.unlink(tmp)
        except OSError:
            pass
        raise


def read_self_peak_ram_mb(status_path="/proc/self/status"):
    kb = None
    try:
        with open(status_path, "r", encoding="utf-8", errors="replace") as fh:
            for ln in fh:
                if ln.startswith("VmHWM:"):
                    parts = ln.split()
                    if len(parts) >= 2 and parts[1].isdigit():
                        kb = int(parts[1])
                        break
                elif ln.startswith("VmRSS:") and kb is None:
                    parts = ln.split()
                    if len(parts) >= 2 and parts[1].isdigit():
                        kb = int(parts[1])
    except OSError:
        pass
    if kb is None:
        try:
            import resource
            kb = max(0, int(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss))
        except Exception:
            kb = 0
    return round(kb / 1024.0, 2)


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


def _stat_all_samples(path):
    samples = {}
    try:
        with open(path, "r") as fh:
            for ln in fh:
                if not ln.startswith("cpu"):
                    break
                p = ln.split()
                if len(p) >= 5:
                    v = [int(x) for x in p[1:9]]
                    samples[p[0]] = (sum(v), v[3] + (v[4] if len(v) > 4 else 0))
    except (OSError, ValueError):
        return None
    return samples or None


def read_cpu_stats(sample_sec=0.08, stat_path="/proc/stat"):
    s1 = _stat_all_samples(stat_path)
    if not s1 or "cpu" not in s1:
        return 0.0, 0.0
    if sample_sec > 0:
        time.sleep(sample_sec)
    s2 = _stat_all_samples(stat_path)
    if not s2 or "cpu" not in s2:
        return 0.0, 0.0

    def _pct(a, b):
        dt = b[0] - a[0]
        if dt <= 0:
            return 0.0
        return round(max(0.0, min(100.0, (dt - (b[1] - a[1])) * 100.0 / dt)), 1)

    cpu_avg = _pct(s1["cpu"], s2["cpu"])
    core_pcts = [_pct(s1[k], s2[k]) for k in s1 if k != "cpu" and k in s2]
    cpu_peak = max(cpu_avg, max(core_pcts)) if core_pcts else cpu_avg
    return cpu_avg, cpu_peak


def read_cpu_percent(sample_sec=0.08, stat_path="/proc/stat"):
    return read_cpu_stats(sample_sec, stat_path)[0]


def read_uptime_sec(path="/proc/uptime"):
    try:
        with open(path, "r") as fh:
            return max(0, int(float(fh.readline().split()[0])))
    except (OSError, ValueError, IndexError):
        return 0


def read_meminfo_detail(path="/proc/meminfo"):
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
        return {"memUsedMb": 0, "memTotalMb": 0, "memAvailableMb": 0, "memCachedMb": 0, "memBuffersMb": 0, "swapUsedMb": 0, "swapTotalMb": 0, "memTotalKb": 0}
    mt = kv.get("MemTotal", 0)
    avail_kb = kv.get("MemAvailable", kv.get("MemFree", 0) + kv.get("Buffers", 0) + kv.get("Cached", 0))
    mu = max(0, mt - avail_kb)
    st = kv.get("SwapTotal", 0)
    return {
        "memUsedMb": mu // 1024,
        "memTotalMb": mt // 1024,
        "memAvailableMb": max(0, avail_kb) // 1024,
        "memCachedMb": kv.get("Cached", 0) // 1024,
        "memBuffersMb": kv.get("Buffers", 0) // 1024,
        "swapUsedMb": max(0, st - kv.get("SwapFree", 0)) // 1024,
        "swapTotalMb": st // 1024,
        "memTotalKb": mt,
    }


def read_meminfo(path="/proc/meminfo"):
    d = read_meminfo_detail(path)
    return d["memUsedMb"], d["memTotalMb"], d["swapUsedMb"], d["swapTotalMb"]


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


def parse_net_dev(source):
    lines = source.splitlines() if isinstance(source, str) else source
    rx_total = 0
    tx_total = 0
    for ln in lines:
        if ":" not in ln:
            continue
        iface, rest = ln.split(":", 1)
        if iface.strip() == "lo":
            continue
        cols = rest.split()
        if len(cols) >= 9 and cols[0].isdigit() and cols[8].isdigit():
            rx_total += int(cols[0])
            tx_total += int(cols[8])
    return rx_total, tx_total


def read_net_dev(path="/proc/net/dev"):
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as fh:
            return parse_net_dev(fh)
    except OSError:
        return 0, 0


def compute_net_rates(rx_bytes, tx_bytes, state_dir=None, now_ts=None):
    sdir = state_dir or get_state_dir()
    state_path = os.path.join(sdir, "monitor_net_state.json")
    ts = float(now_ts if now_ts is not None else time.time())
    rx_bps, tx_bps = 0.0, 0.0
    try:
        with open(state_path, "r", encoding="utf-8") as fh:
            prev = json.load(fh)
        dt = ts - float(prev.get("ts", 0.0))
        prev_rx = int(prev.get("rxBytes", 0))
        prev_tx = int(prev.get("txBytes", 0))
        if 0.05 < dt < 86400.0:
            if rx_bytes >= prev_rx:
                rx_bps = round((rx_bytes - prev_rx) / dt, 1)
            if tx_bytes >= prev_tx:
                tx_bps = round((tx_bytes - prev_tx) / dt, 1)
    except (OSError, ValueError, TypeError):
        pass
    try:
        _atomic_write_text(state_path, json.dumps({"ts": ts, "rxBytes": rx_bytes, "txBytes": tx_bytes}, separators=(",", ":")))
    except OSError:
        pass
    return rx_bps, tx_bps


def _sanitize_cmdline(raw_bytes, fallback_name):
    tokens = [t for t in raw_bytes.decode("utf-8", errors="replace").split("\x00") if t]
    if not tokens:
        return fallback_name[:80]
    cleaned = []
    redact_next = False
    for idx, tok in enumerate(tokens):
        if redact_next:
            cleaned.append("***")
            redact_next = False
            continue
        if idx == 0:
            tok = os.path.basename(tok) or tok
        tok = _RE_URL_CREDS.sub(r"\1\2:***@", tok)
        if _RE_SENSITIVE_KV.match(tok):
            k, _ = tok.split("=", 1)
            cleaned.append(f"{k}=***")
            continue
        m_flag = _RE_SENSITIVE_FLAG.match(tok)
        if m_flag:
            if m_flag.group(1) is not None:
                flag_name = tok.split("=", 1)[0]
                cleaned.append(f"{flag_name}=***")
            else:
                cleaned.append(tok)
                redact_next = True
            continue
        cleaned.append(tok)
    joined = " ".join(cleaned).strip() or fallback_name
    return joined if len(joined) <= 80 else f"{joined[:77]}..."


def parse_top_ram_processes(proc_root="/proc", mem_total_kb=0, limit=10):
    import pwd
    candidates = []
    try:
        entries = os.listdir(proc_root)
    except OSError:
        return []
    for entry in entries:
        if not entry.isdigit():
            continue
        pid = int(entry)
        status_path = os.path.join(proc_root, entry, "status")
        name, uid, rss_kb = entry, 0, 0
        try:
            with open(status_path, "r", encoding="utf-8", errors="replace") as fh:
                for ln in fh:
                    if ln.startswith("Name:"):
                        name = ln.split(":", 1)[1].strip() or entry
                    elif ln.startswith("Uid:"):
                        parts = ln.split()
                        if len(parts) >= 2 and parts[1].isdigit():
                            uid = int(parts[1])
                    elif ln.startswith("VmRSS:"):
                        parts = ln.split()
                        if len(parts) >= 2 and parts[1].isdigit():
                            rss_kb = int(parts[1])
        except OSError:
            continue
        if rss_kb > 0:
            candidates.append((rss_kb, pid, name, uid))
    candidates.sort(key=lambda item: (-item[0], item[1]))
    uid_cache = {}
    out = []
    for rss_kb, pid, name, uid in candidates[:limit]:
        if uid not in uid_cache:
            try:
                uid_cache[uid] = pwd.getpwuid(uid).pw_name
            except KeyError:
                uid_cache[uid] = str(uid)
        cmd = name[:80]
        try:
            with open(os.path.join(proc_root, str(pid), "cmdline"), "rb") as fh:
                cmd = _sanitize_cmdline(fh.read(4096), name)
        except OSError:
            pass
        out.append({
            "pid": pid,
            "name": name[:48],
            "cmd": cmd,
            "rssMb": round(rss_kb / 1024.0, 1),
            "memPct": round(rss_kb * 100.0 / mem_total_kb, 1) if mem_total_kb > 0 else 0.0,
            "user": uid_cache[uid],
        })
    return out


def append_and_trim_history(point, state_dir=None, max_points=HISTORY_MAX_LINES):
    sdir = state_dir or get_state_dir()
    hist_path = os.path.join(sdir, "monitor_history.jsonl")
    items = []
    try:
        with open(hist_path, "r", encoding="utf-8", errors="replace") as fh:
            for ln in fh:
                s = ln.strip()
                if not s:
                    continue
                try:
                    obj = json.loads(s)
                    if isinstance(obj, dict) and "ts" in obj:
                        items.append(obj)
                except ValueError:
                    continue
    except OSError:
        pass
    if point is not None:
        items.append(point)
    if max_points > 0 and len(items) > max_points:
        items = items[-max_points:]
    payload = "\n".join(json.dumps(it, ensure_ascii=True, separators=(",", ":")) for it in items)
    if payload:
        payload += "\n"
    try:
        _atomic_write_text(hist_path, payload)
    except OSError:
        pass
    return items


def is_timer_active():
    if not shutil.which("systemctl"):
        return False
    rc, out, _ = _run(["systemctl", "--user", "is-active", "roxterm-monitor.timer"], 1.5)
    return rc == 0 and out.strip() == "active"


def _user_systemd_available():
    if not shutil.which("systemctl"):
        return False
    rc, _, _ = _run(["systemctl", "--user", "show-environment"], 2.0)
    return rc == 0


def cmd_enable_timer(script_path=None, config_dir=None):
    resolved_script = os.path.abspath(script_path or __file__)
    py_bin = sys.executable or shutil.which("python3") or "/usr/bin/python3"
    unit_dir = os.path.join(config_dir or os.path.join(os.path.expanduser("~"), ".config"), "systemd", "user")
    svc_path = os.path.join(unit_dir, "roxterm-monitor.service")
    tmr_path = os.path.join(unit_dir, "roxterm-monitor.timer")
    svc_unit = (
        "[Unit]\nDescription=RoxTerm Lightweight Server Metric Sample (1m)\n\n"
        "[Service]\nType=oneshot\nMemoryMax=28M\nMemorySwapMax=0\nNice=19\nIOSchedulingClass=idle\n"
        f"ExecStart={py_bin} {resolved_script} sample\n"
    )
    tmr_unit = (
        "[Unit]\nDescription=RoxTerm 60s Metric Sampler Timer\n\n"
        "[Timer]\nOnBootSec=30s\nOnUnitActiveSec=60s\nAccuracySec=5s\nUnit=roxterm-monitor.service\n\n"
        "[Install]\nWantedBy=timers.target\n"
    )
    if not _user_systemd_available():
        return {
            "status": "OK",
            "timerActive": False,
            "message": "systemd --user tidak tersedia pada sesi ini; timer riwayat 1 menit tidak dapat diaktifkan.",
        }
    os.makedirs(unit_dir, mode=0o755, exist_ok=True)
    _atomic_write_text(svc_path, svc_unit, mode=0o644)
    _atomic_write_text(tmr_path, tmr_unit, mode=0o644)
    _run(["systemctl", "--user", "daemon-reload"], 3.0)
    rc, _, err = _run(["systemctl", "--user", "enable", "--now", "roxterm-monitor.timer"], 3.0)
    active = is_timer_active()
    if rc != 0 and not active:
        return {
            "status": "OK",
            "timerActive": False,
            "message": f"Timer gagal diaktifkan: {err.strip() or 'systemd --user menolak'}",
        }
    return {
        "status": "OK",
        "timerActive": active,
        "message": "Timer riwayat 1 menit aktif (MemoryMax=28M, 0 MB saat idle)." if active else "Timer terdaftar namun belum aktif.",
    }


def cmd_disable_timer(config_dir=None):
    unit_dir = os.path.join(config_dir or os.path.join(os.path.expanduser("~"), ".config"), "systemd", "user")
    if _user_systemd_available():
        _run(["systemctl", "--user", "disable", "--now", "roxterm-monitor.timer"], 3.0)
    for fname in ("roxterm-monitor.timer", "roxterm-monitor.service"):
        try:
            os.unlink(os.path.join(unit_dir, fname))
        except FileNotFoundError:
            pass
        except OSError:
            pass
    if _user_systemd_available():
        _run(["systemctl", "--user", "daemon-reload"], 3.0)
    return {"status": "OK", "timerActive": False, "message": "Timer riwayat 1 menit dinonaktifkan."}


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
    import hashlib
    try:
        with open(script_path, "rb") as fh:
            sha = hashlib.sha256(fh.read()).hexdigest()
    except OSError:
        sha = ""
    return {"status": "OK", "version": SCRIPT_VERSION, "sha256": sha}


def cmd_sample(now_dt=None, state_dir=None):
    ref = now_dt or datetime.now().astimezone()
    sdir = state_dir or get_state_dir()
    cpu_avg, cpu_peak = read_cpu_stats(0.08)
    l1, l5, l15 = read_loadavg()
    mem = read_meminfo_detail()
    du, dt_gb = read_disk_usage("/")
    rx_bytes, tx_bytes = read_net_dev()
    net_rx_bps, net_tx_bps = compute_net_rates(rx_bytes, tx_bytes, state_dir=sdir, now_ts=ref.timestamp())
    mem_pct = round(mem["memUsedMb"] * 100.0 / mem["memTotalMb"], 1) if mem["memTotalMb"] > 0 else 0.0
    disk_pct = round(du * 100.0 / dt_gb, 1) if dt_gb > 0 else 0.0
    point = {
        "ts": int(ref.timestamp()),
        "label": f"{ref.hour:02d}:{ref.minute:02d}",
        "fullTime": f"{ref.day:02d} {MONTHS[ref.month - 1]} {ref.year} {ref.hour:02d}:{ref.minute:02d}:{ref.second:02d}",
        "cpuAvg": cpu_avg,
        "cpuPeak": cpu_peak,
        "memPct": mem_pct,
        "load1": l1,
        "diskPct": disk_pct,
        "netRxBps": net_rx_bps,
        "netTxBps": net_tx_bps,
    }
    history = append_and_trim_history(point, state_dir=sdir)
    top_procs = parse_top_ram_processes("/proc", mem_total_kb=mem["memTotalKb"], limit=10)
    return {
        "status": "OK",
        "version": SCRIPT_VERSION,
        "hostname": get_hostname(),
        "serverIp": get_server_ip(),
        "reportDate": f"{ref.day:02d} {MONTHS[ref.month - 1]} {ref.year}",
        "reportTime": f"{ref.hour:02d}.{ref.minute:02d}",
        "uptimeSec": read_uptime_sec(),
        "cpuCores": os.cpu_count() or 1,
        "cpuPercent": cpu_avg,
        "cpuAvg": cpu_avg,
        "cpuPeak": cpu_peak,
        "load1": l1,
        "load5": l5,
        "load15": l15,
        "memUsedMb": mem["memUsedMb"],
        "memTotalMb": mem["memTotalMb"],
        "memAvailableMb": mem["memAvailableMb"],
        "memCachedMb": mem["memCachedMb"],
        "memBuffersMb": mem["memBuffersMb"],
        "swapUsedMb": mem["swapUsedMb"],
        "swapTotalMb": mem["swapTotalMb"],
        "diskUsedGb": du,
        "diskTotalGb": dt_gb,
        "netRxBps": net_rx_bps,
        "netTxBps": net_tx_bps,
        "tmuxSessionCount": get_tmux_session_count(),
        "sshClientCount": get_ssh_client_count(),
        "timerActive": is_timer_active(),
        "history": history,
        "topRamProcesses": top_procs,
        "agentPeakRamMb": read_self_peak_ram_mb(),
    }


def cmd_snapshot(now_dt=None, state_dir=None):
    ref = now_dt or datetime.now().astimezone()
    base = cmd_sample(now_dt=ref, state_dir=state_dir)
    f2b_st, cur_ban, tot_ban, f2b_c_denied = get_fail2ban_info()
    ban_24h, f2b_l_denied = read_fail2ban_bans_24h(f2b_st)
    auth_lines, auth_denied = read_auth_logs_24h()
    auth = parse_auth_lines(auth_lines, now_dt=ref)
    notes = []
    if auth_denied:
        notes.append("Log SSH memerlukan izin baca grup 'adm'/'systemd-journal' atau sudo tanpa sandi.")
    if f2b_c_denied or f2b_l_denied:
        notes.append("Status/log fail2ban memerlukan izin sudo tanpa sandi atau grup 'adm'.")
    base.update({
        "fail2banStatus": f2b_st,
        "failedLoginAttempts24h": auth["failedLoginAttempts24h"],
        "bannedLast24h": ban_24h,
        "currentlyBanned": cur_ban,
        "totalBanned": tot_ban,
        "topAggressiveIps": auth["topAggressiveIps"],
        "successfulExternalLogins": auth["successfulExternalLogins"],
        "permissionNote": " ".join(notes),
        "agentPeakRamMb": read_self_peak_ram_mb(),
    })
    return base


def main(argv=None):
    args_list = list(sys.argv[1:] if argv is None else argv)
    valid = ("version", "sample", "snapshot", "enable-timer", "disable-timer")
    if len(args_list) != 1 or args_list[0] not in valid:
        sys.stderr.write(f"usage: roxterm-monitor.py {{{'|'.join(valid)}}}\n")
        return 2
    cmd = args_list[0]
    try:
        if cmd == "version":
            payload = cmd_version()
        elif cmd == "sample":
            payload = cmd_sample()
        elif cmd == "snapshot":
            payload = cmd_snapshot()
        elif cmd == "enable-timer":
            payload = cmd_enable_timer()
        else:
            payload = cmd_disable_timer()
    except Exception as exc:
        payload = {"status": "ERROR", "message": f"Kesalahan server monitor: {exc}"}
    print(json.dumps(payload, ensure_ascii=True, separators=(",", ":")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
