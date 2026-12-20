//! Protokol Outbox & Export SFTP (`~/roxterm-outbox/`): sanitasi nama berkas (anti BiDi & traversal),
//! validasi kontainment, penolakan symlink, verifikasi `sha256sum`, serta model pratinjau aman.

use std::path::PathBuf;

use crate::shell_escape::{escape_single_quotes, is_bidi_control};

pub const OUTBOX_DIR_NAME: &str = "roxterm-outbox";
pub const MAX_ENTRIES: usize = 500;
pub const MAX_DOWNLOAD_BYTES: u64 = 2 * 1024 * 1024 * 1024;
pub const MAX_TEXT_PREVIEW_BYTES: usize = 256 * 1024;
pub const MAX_IMAGE_PREVIEW_BYTES: u64 = 10 * 1024 * 1024;
const MIN_SHA256_TIMEOUT_SEC: u64 = 30;
const MAX_SHA256_TIMEOUT_SEC: u64 = 300;
const SHA256_THROUGHPUT_BPS: u64 = 20 * 1024 * 1024;
const MAX_NAME_CHARS: usize = 180;

#[derive(Clone, Debug)]
pub struct OutboxEntry {
    pub raw_name: String,
    pub display_name: String,
    pub remote_path: String,
    pub is_dir: bool,
    pub is_symlink_blocked: bool,
    pub is_sensitive: bool,
    pub is_risky: bool,
    pub size_bytes: u64,
    pub modified_epoch_s: u64,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum DownloadJobStatus {
    Downloading,
    Verifying,
    Done,
    Failed,
}

impl DownloadJobStatus {
    pub fn label(self) -> &'static str {
        match self {
            Self::Downloading => "Mengunduh",
            Self::Verifying => "Verifikasi SHA-256",
            Self::Done => "Selesai",
            Self::Failed => "Gagal",
        }
    }
}

#[derive(Clone, Debug)]
pub struct DownloadJob {
    pub id: u64,
    pub display_name: String,
    pub remote_path: String,
    pub dest_path: PathBuf,
    pub total_bytes: u64,
    pub recv_bytes: u64,
    pub status: DownloadJobStatus,
    pub note: String,
}

#[derive(Clone, Debug)]
pub enum OutboxPreview {
    Text {
        title: String,
        content: String,
        truncated: bool,
    },
    Image {
        title: String,
        width: usize,
        height: usize,
        rgba: Vec<u8>,
    },
}

/// Membersihkan nama berkas dari server agar aman tampil di UI tanpa baris baru, kontrol, atau BiDi spoofing.
pub fn sanitize_display_name(raw: &str) -> String {
    let mut buf = String::with_capacity(raw.len());
    let mut prev_space = false;
    for ch in raw.chars() {
        if is_bidi_control(ch) || ch == '\0' || ch == '\x7f' {
            continue;
        }
        if matches!(ch, '\r' | '\n' | '\t') || ch.is_whitespace() {
            if !prev_space {
                buf.push(' ');
                prev_space = true;
            }
        } else if !ch.is_control() {
            buf.push(ch);
            prev_space = false;
        }
    }
    let trimmed = buf.trim();
    if trimmed.is_empty() || trimmed == "." || trimmed == ".." {
        return "file".into();
    }
    if trimmed.chars().count() <= MAX_NAME_CHARS {
        trimmed.to_owned()
    } else {
        trimmed.chars().take(MAX_NAME_CHARS).collect::<String>().trim().to_owned()
    }
}

fn is_windows_reserved_stem(stem: &str) -> bool {
    matches!(
        stem.to_ascii_uppercase().as_str(),
        "CON"
            | "PRN"
            | "AUX"
            | "NUL"
            | "COM1"
            | "COM2"
            | "COM3"
            | "COM4"
            | "COM5"
            | "COM6"
            | "COM7"
            | "COM8"
            | "COM9"
            | "LPT1"
            | "LPT2"
            | "LPT3"
            | "LPT4"
            | "LPT5"
            | "LPT6"
            | "LPT7"
            | "LPT8"
            | "LPT9"
    )
}

/// Membersihkan nama berkas sebelum disimpan ke direktori Windows lokal:
/// membuang pemisah direktori, karakter ilegal NTFS, BiDi override, serta nama perangkat Windows (`CON`, `NUL`, dll.).
pub fn sanitize_local_filename(raw: &str) -> String {
    let leaf = raw.rsplit(['/', '\\']).next().unwrap_or(raw);
    let mut cleaned = String::with_capacity(leaf.len());
    for ch in leaf.chars() {
        if is_bidi_control(ch)
            || ch.is_control()
            || matches!(ch, '<' | '>' | ':' | '"' | '/' | '\\' | '|' | '?' | '*')
        {
            continue;
        }
        cleaned.push(ch);
    }
    let mut trimmed = cleaned.trim().trim_end_matches('.').to_owned();
    while trimmed.contains("..") {
        trimmed = trimmed.replace("..", ".");
    }
    let trimmed = trimmed.trim().to_owned();
    if trimmed.is_empty() || trimmed == "." || trimmed == ".." {
        return "download.bin".into();
    }
    let stem = trimmed.split('.').next().unwrap_or(&trimmed);
    let safe = if is_windows_reserved_stem(stem) {
        format!("_{trimmed}")
    } else {
        trimmed
    };
    if safe.chars().count() <= MAX_NAME_CHARS {
        return safe;
    }
    match safe.rsplit_once('.') {
        Some((s, ext)) if !ext.is_empty() && ext.chars().count() <= 16 => {
            let keep = MAX_NAME_CHARS.saturating_sub(ext.chars().count() + 1).max(1);
            let s_cut: String = s.chars().take(keep).collect();
            format!("{s_cut}.{ext}")
        }
        _ => safe.chars().take(MAX_NAME_CHARS).collect(),
    }
}

pub fn is_hidden_name(raw: &str) -> bool {
    raw.starts_with('.')
}

pub fn is_sensitive_name(raw: &str) -> bool {
    let lower = raw.trim().to_ascii_lowercase();
    if matches!(
        lower.as_str(),
        ".env" | ".ssh" | "known_hosts" | "authorized_keys" | ".netrc" | ".npmrc" | ".pypirc"
    ) || lower.starts_with(".env.")
        || lower.starts_with("id_")
    {
        return true;
    }
    matches!(
        lower.rsplit_once('.').map(|(_, e)| e),
        Some("pem" | "key" | "p12" | "pfx" | "jks" | "keystore")
    )
}

pub fn is_risky_extension(raw: &str) -> bool {
    let ext = raw
        .trim()
        .rsplit_once('.')
        .map(|(_, e)| e.to_ascii_lowercase())
        .unwrap_or_default();
    matches!(
        ext.as_str(),
        "exe" | "bat" | "cmd" | "ps1" | "vbs" | "msi" | "apk" | "sh" | "dll" | "scr" | "com"
    )
}

pub fn is_text_previewable(raw: &str) -> bool {
    let ext = raw
        .trim()
        .rsplit_once('.')
        .map(|(_, e)| e.to_ascii_lowercase())
        .unwrap_or_default();
    matches!(
        ext.as_str(),
        "txt"
            | "log"
            | "md"
            | "markdown"
            | "csv"
            | "tsv"
            | "json"
            | "yaml"
            | "yml"
            | "toml"
            | "xml"
            | "html"
            | "htm"
            | "svg"
            | "rs"
            | "kt"
            | "kts"
            | "py"
            | "js"
            | "ts"
            | "tsx"
            | "jsx"
            | "sh"
            | "bash"
            | "zsh"
            | "sql"
            | "ini"
            | "conf"
            | "c"
            | "cpp"
            | "h"
            | "java"
            | "go"
    )
}

pub fn is_image_previewable(raw: &str) -> bool {
    let ext = raw
        .trim()
        .rsplit_once('.')
        .map(|(_, e)| e.to_ascii_lowercase())
        .unwrap_or_default();
    matches!(ext.as_str(), "png" | "jpg" | "jpeg" | "webp" | "gif")
}

pub fn validate_contained_path(root_real: &str, candidate_real: &str) -> Result<String, String> {
    for (label, p) in [("akar outbox", root_real), ("target outbox", candidate_real)] {
        if !p.starts_with('/') || p.contains('\0') || p.contains('\\') || p.contains("..") {
            return Err(format!("Path {label} tidak valid."));
        }
    }
    let clean_root = root_real.trim_end_matches('/');
    let clean_cand = candidate_real.trim_end_matches('/');
    if clean_cand == clean_root || clean_cand.starts_with(&format!("{clean_root}/")) {
        Ok(clean_cand.to_owned())
    } else {
        Err(format!("Path '{candidate_real}' ditolak karena berada di luar '$HOME/{OUTBOX_DIR_NAME}'."))
    }
}

pub fn build_ensure_outbox_cmd() -> String {
    format!("mkdir -p \"$HOME/{OUTBOX_DIR_NAME}\" && chmod 700 \"$HOME/{OUTBOX_DIR_NAME}\"")
}

/// Membangun perintah POSIX aman untuk menghitung `sha256sum` berkas Export pada server.
pub fn build_export_sha256_cmd(
    allowed_root: &str,
    remote_path: &str,
    file_size_bytes: u64,
) -> Result<String, String> {
    let clean_target = validate_contained_path(allowed_root, remote_path)?;
    let (parent_dir, leaf) = clean_target
        .rsplit_once('/')
        .ok_or_else(|| "Path berkas export tidak valid.".to_owned())?;
    if leaf.is_empty() || leaf == "." || leaf == ".." {
        return Err("Nama daun berkas export tidak valid.".into());
    }
    let parent_dir = if parent_dir.is_empty() { "/" } else { parent_dir };
    validate_contained_path(allowed_root, parent_dir)?;

    let timeout_sec = (file_size_bytes / SHA256_THROUGHPUT_BPS)
        .clamp(MIN_SHA256_TIMEOUT_SEC, MAX_SHA256_TIMEOUT_SEC);
    let q_root = escape_single_quotes(allowed_root.trim_end_matches('/'))?;
    let q_parent = escape_single_quotes(parent_dir)?;
    let q_leaf = escape_single_quotes(leaf)?;

    Ok(format!(
        "set -e; \
        ROOT_REAL=$(realpath -m -- {q_root}); \
        DIR_REAL=$(realpath -- {q_parent}); \
        case \"$DIR_REAL/\" in \"$ROOT_REAL/\"*) ;; *) echo 'ROX_ERR:CONTAINMENT'; exit 41;; esac; \
        TARGET_PATH=\"$DIR_REAL/\"{q_leaf}; \
        if [ -L \"$TARGET_PATH\" ]; then echo 'ROX_ERR:SYMLINK'; exit 41; fi; \
        if [ ! -f \"$TARGET_PATH\" ]; then echo 'ROX_ERR:NO_FILE'; exit 42; fi; \
        if ! command -v sha256sum >/dev/null 2>&1; then echo 'ROX_EXPORT_SHA256_STATUS=NO_TOOL'; exit 0; fi; \
        NICE_PREFIX=''; if command -v nice >/dev/null 2>&1; then NICE_PREFIX='nice -n 19'; fi; \
        IONICE_PREFIX=''; if command -v ionice >/dev/null 2>&1; then IONICE_PREFIX='ionice -c 3'; fi; \
        set +e; \
        OUT=$($NICE_PREFIX $IONICE_PREFIX timeout {timeout_sec}s sha256sum -- \"$TARGET_PATH\" 2>/dev/null); \
        RC=$?; \
        set -e; \
        if [ \"$RC\" -eq 124 ]; then echo 'ROX_EXPORT_SHA256_STATUS=TIMEOUT'; exit 0; fi; \
        if [ \"$RC\" -ne 0 ]; then echo 'ROX_EXPORT_SHA256_STATUS=ERR'; exit 0; fi; \
        HASH=$(printf '%s' \"$OUT\" | awk '{{print $1}}'); \
        printf 'ROX_EXPORT_SHA256_STATUS=OK\\nROX_EXPORT_SHA256=%s\\n' \"$HASH\""
    ))
}

pub fn parse_export_sha256_output(stdout: &str) -> Option<String> {
    let mut ok = false;
    let mut hash = None;
    for line in stdout.lines() {
        let l = line.trim();
        if l == "ROX_EXPORT_SHA256_STATUS=OK" {
            ok = true;
        } else if let Some(h) = l.strip_prefix("ROX_EXPORT_SHA256=") {
            let norm = h.trim().to_ascii_lowercase();
            if norm.len() == 64 && norm.bytes().all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f')) {
                hash = Some(norm);
            }
        }
    }
    if ok { hash } else { None }
}

pub fn format_bytes(bytes: u64) -> String {
    const KB: f64 = 1024.0;
    const MB: f64 = KB * 1024.0;
    const GB: f64 = MB * 1024.0;
    let b = bytes as f64;
    if b >= GB {
        format!("{:.2} GB", b / GB)
    } else if b >= MB {
        format!("{:.1} MB", b / MB)
    } else if b >= KB {
        format!("{:.0} KB", b / KB)
    } else {
        format!("{bytes} B")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sanitizes_bidi_spoofing_and_windows_reserved_names() {
        let spoofed = "report\u{202e}gpj.exe";
        assert_eq!(sanitize_display_name(spoofed), "reportgpj.exe");
        assert_eq!(sanitize_local_filename(spoofed), "reportgpj.exe");
        assert_eq!(sanitize_local_filename("CON.txt"), "_CON.txt");
        assert_eq!(sanitize_local_filename("nul"), "_nul");
        assert_eq!(sanitize_local_filename("../../etc/passwd?a=1"), "passwda=1");
    }

    #[test]
    fn classifies_sensitive_risky_and_previewable() {
        assert!(is_sensitive_name(".env.prod"));
        assert!(is_sensitive_name("id_ed25519"));
        assert!(is_sensitive_name("cert.pem"));
        assert!(is_risky_extension("payload.exe"));
        assert!(is_risky_extension("install.ps1"));
        assert!(is_text_previewable("page.svg"));
        assert!(is_text_previewable("index.html"));
        assert!(is_image_previewable("sprite.PNG"));
    }

    #[test]
    fn containment_and_sha256_cmd_reject_traversal() {
        assert!(
            validate_contained_path("/home/u/roxterm-outbox", "/home/u/roxterm-outbox/a/f.txt")
                .is_ok()
        );
        assert!(validate_contained_path("/home/u/roxterm-outbox", "/home/u/.ssh/id_rsa").is_err());
        assert!(
            validate_contained_path("/home/u/roxterm-outbox", "/home/u/roxterm-outbox/../x").is_err()
        );
        let cmd = build_export_sha256_cmd(
            "/home/u/roxterm-outbox",
            "/home/u/roxterm-outbox/sloth/out.png",
            1024,
        )
        .unwrap();
        assert!(cmd.contains("nice -n 19"));
        assert!(cmd.contains("ionice -c 3"));
        assert!(cmd.contains("timeout 30s sha256sum"));
        assert_eq!(
            parse_export_sha256_output(&format!(
                "ROX_EXPORT_SHA256_STATUS=OK\nROX_EXPORT_SHA256={}",
                "b".repeat(64)
            )),
            Some("b".repeat(64))
        );
    }
}
