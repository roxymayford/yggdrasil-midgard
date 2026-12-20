//! Validasi pengidentifikasi sesi `tmux`, nama berkas aman Inbox/Outbox, path direktori kerja,
//! serta pengutipan argumen shell POSIX untuk mencegah command injection lewat SSH.

/// Memastikan nama sesi `tmux` hanya berisi `[a-zA-Z0-9_.-]` dengan panjang `1..=64` karakter.
pub fn validate_session_name(name: &str) -> Result<&str, String> {
    if name.is_empty() || name.len() > 64 {
        return Err("Nama sesi tmux harus 1..64 karakter.".into());
    }
    if !name
        .bytes()
        .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'_' | b'.' | b'-'))
    {
        return Err(
            "Nama sesi tmux tidak valid: hanya karakter [a-zA-Z0-9_.-] (1..64) yang diizinkan."
                .into(),
        );
    }
    Ok(name)
}

/// Memastikan segmen direktori agen di dalam inbox valid dan tidak berupa `.` atau `..`.
pub fn validate_safe_inbox_agent(agent: &str) -> Result<&str, String> {
    if agent == "." || agent == ".." {
        return Err("Nama folder agen pada inbox tidak valid.".into());
    }
    validate_session_name(agent)
}

/// Memastikan segmen tanggal inbox mengikuti format `YYYY-MM-DD`.
pub fn validate_safe_date_segment(date: &str) -> Result<&str, String> {
    let b = date.as_bytes();
    let valid = b.len() == 10
        && b[4] == b'-'
        && b[7] == b'-'
        && b.iter()
            .enumerate()
            .all(|(i, c)| i == 4 || i == 7 || c.is_ascii_digit());
    if !valid {
        return Err("Format folder tanggal inbox tidak valid: harus YYYY-MM-DD.".into());
    }
    Ok(date)
}

/// Memastikan nama file final di server memenuhi pola `YYYYMMDD-HHMMSS_xxxx[.ext]`.
pub fn validate_safe_server_filename(name: &str) -> Result<&str, String> {
    if name.contains('/') || name.contains('\\') || name.contains("..") {
        return Err("Nama berkas inbox tidak boleh mengandung traversal atau pemisah direktori.".into());
    }
    let (base, ext_opt) = match name.split_once('.') {
        Some((b, e)) => (b, Some(e)),
        None => (name, None),
    };
    let bb = base.as_bytes();
    let valid_base = bb.len() == 20
        && bb[8] == b'-'
        && bb[15] == b'_'
        && bb[..8].iter().all(|c| c.is_ascii_digit())
        && bb[9..15].iter().all(|c| c.is_ascii_digit())
        && bb[16..20]
            .iter()
            .all(|c| matches!(c, b'0'..=b'9' | b'a'..=b'f'));
    let valid_ext = match ext_opt {
        None => true,
        Some(ext) => {
            (1..=10).contains(&ext.len())
                && ext.bytes().all(|c| c.is_ascii_digit() || c.is_ascii_lowercase())
        }
    };
    if !valid_base || !valid_ext {
        return Err("Nama berkas inbox tidak sesuai format aman YYYYMMDD-HHMMSS_xxxx.ext.".into());
    }
    Ok(name)
}

/// Mengembalikan `true` jika karakter merupakan kode kontrol arah teks Unicode (*BiDi override/isolate*).
pub fn is_bidi_control(ch: char) -> bool {
    let code = ch as u32;
    code == 0x061C
        || code == 0x200E
        || code == 0x200F
        || (0x202A..=0x202E).contains(&code)
        || (0x2066..=0x2069).contains(&code)
}

/// Membersihkan payload literal sebelum disisipkan ke `tmux send-keys -l`:
/// menghapus karakter kontrol `< 0x20`, `\r`, `\n`, `0x7F`, BiDi override, serta merapikan spasi.
pub fn sanitize_tmux_literal(raw: &str, max_chars: usize) -> String {
    let mut cleaned = String::with_capacity(raw.len());
    let mut prev_space = false;
    for ch in raw.chars() {
        if is_bidi_control(ch) || ch == '\0' {
            continue;
        }
        if ch.is_control() || ch.is_whitespace() {
            if !prev_space {
                cleaned.push(' ');
                prev_space = true;
            }
        } else {
            cleaned.push(ch);
            prev_space = false;
        }
    }
    let trimmed = cleaned.trim();
    if trimmed.chars().count() <= max_chars {
        trimmed.to_owned()
    } else {
        trimmed.chars().take(max_chars).collect()
    }
}

/// Memastikan path direktori kerja aman tanpa null byte, traversal `..`, atau metakarakter shell.
pub fn validate_workdir(path: &str) -> Result<&str, String> {
    if path.is_empty() || path.len() > 256 {
        return Err("Path direktori kerja harus 1..256 karakter.".into());
    }
    if path.contains('\0') || path.contains("..") {
        return Err("Path direktori kerja tidak valid.".into());
    }
    if !path.bytes().all(|b| {
        b.is_ascii_alphanumeric() || matches!(b, b'_' | b'.' | b'/' | b'~' | b' ' | b'-')
    }) {
        return Err("Path direktori kerja mengandung karakter yang tidak diizinkan.".into());
    }
    Ok(path)
}

/// Membungkus argumen dalam single-quote POSIX (`'...'`) dengan setiap `'` diganti `'\''`.
pub fn escape_single_quotes(input: &str) -> Result<String, String> {
    if input.contains('\0') {
        return Err("Argumen shell tidak boleh mengandung byte NUL.".into());
    }
    let mut out = String::with_capacity(input.len() + 2);
    out.push('\'');
    for ch in input.chars() {
        if ch == '\'' {
            out.push_str("'\\''");
        } else {
            out.push(ch);
        }
    }
    out.push('\'');
    Ok(out)
}

/// Memformat argumen direktori kerja agar awalan `~` atau `~/...` tetap mengembang di shell POSIX
/// tanpa membuka celah injeksi pada bagian path relatifnya.
pub fn format_shell_workdir_arg(valid_workdir: &str) -> Result<String, String> {
    let valid = validate_workdir(valid_workdir)?;
    if valid == "~" {
        return Ok("\"$HOME\"".into());
    }
    if let Some(rest) = valid.strip_prefix("~/") {
        let relative = rest.trim_end_matches('/');
        if relative.is_empty() {
            return Ok("\"$HOME\"".into());
        }
        return Ok(format!("\"$HOME\"/{}", escape_single_quotes(relative)?));
    }
    escape_single_quotes(valid)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn session_name_allows_safe_and_rejects_injection() {
        assert_eq!(validate_session_name("agent-01_dev.main").unwrap(), "agent-01_dev.main");
        assert!(validate_session_name("").is_err());
        assert!(validate_session_name("a".repeat(65).as_str()).is_err());
        assert!(validate_session_name("foo; rm -rf /").is_err());
        assert!(validate_session_name("$(whoami)").is_err());
        assert!(validate_session_name("a/b").is_err());
    }

    #[test]
    fn inbox_date_and_filename_validators() {
        assert_eq!(validate_safe_inbox_agent("sloth_bot").unwrap(), "sloth_bot");
        assert!(validate_safe_inbox_agent("..").is_err());
        assert_eq!(validate_safe_date_segment("2026-12-10").unwrap(), "2026-12-10");
        assert!(validate_safe_date_segment("2026/12/10").is_err());
        assert_eq!(
            validate_safe_server_filename("20261210-132800_a9f0.png").unwrap(),
            "20261210-132800_a9f0.png"
        );
        assert_eq!(
            validate_safe_server_filename("20261210-132800_00ff").unwrap(),
            "20261210-132800_00ff"
        );
        assert!(validate_safe_server_filename("../20261210-132800_a9f0.png").is_err());
        assert!(validate_safe_server_filename("20261210-132800_a9f0.sh;rm").is_err());
    }

    #[test]
    fn tmux_literal_sanitizer_strips_controls_and_bidi() {
        let dirty = "cek\r\n\x1b[31mfile\u{202e}   ini\x00";
        assert_eq!(sanitize_tmux_literal(dirty, 100), "cek [31mfile ini");
    }

    #[test]
    fn workdir_validation_and_formatting() {
        assert_eq!(format_shell_workdir_arg("~").unwrap(), "\"$HOME\"");
        assert_eq!(
            format_shell_workdir_arg("~/Yggdrasil/").unwrap(),
            "\"$HOME\"/'Yggdrasil'"
        );
        assert_eq!(
            format_shell_workdir_arg("/home/ubuntu/my project").unwrap(),
            "'/home/ubuntu/my project'"
        );
        assert!(validate_workdir("~/../etc").is_err());
        assert!(validate_workdir("/tmp/$(id)").is_err());
        assert!(validate_workdir("/tmp/a\0b").is_err());
    }

    #[test]
    fn single_quote_escaping_handles_quotes_and_nul() {
        assert_eq!(escape_single_quotes("a'b").unwrap(), "'a'\\''b'");
        assert_eq!(escape_single_quotes("$(rm -rf)").unwrap(), "'$(rm -rf)'");
        assert!(escape_single_quotes("bad\0str").is_err());
    }
}
