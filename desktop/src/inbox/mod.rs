//! Protokol upload Inbox SFTP (`~/roxterm-inbox/<agent>/<YYYY-MM-DD>/`), validasi kuota,
//! verifikasi SHA-256 + `chmod 600`, dan penyisipan aman ke sesi `tmux`.

use std::path::PathBuf;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

use chrono::{DateTime, Utc};

use crate::shell_escape::{
    escape_single_quotes, sanitize_tmux_literal, validate_safe_date_segment,
    validate_safe_inbox_agent, validate_safe_server_filename, validate_session_name,
};
use crate::ssh::tmux::AgentStatus;

pub const INBOX_DIR_NAME: &str = "roxterm-inbox";
pub const MAX_FILE_BYTES: u64 = 200 * 1024 * 1024;
pub const MAX_BATCH_FILES: usize = 10;
pub const MAX_INBOX_BYTES: u64 = 5 * 1024 * 1024 * 1024;
pub const MIN_SERVER_FREE_BYTES: u64 = 2 * 1024 * 1024 * 1024;
const MAX_CAPTION_CHARS: usize = 1000;
const MAX_TMUX_PAYLOAD_CHARS: usize = 4096;

static SUFFIX_COUNTER: AtomicU64 = AtomicU64::new(1);

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum UploadPreset {
    PlainPath,
    AtPath,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum UploadJobStatus {
    Queued,
    Preparing,
    Uploading,
    Verifying,
    Done,
    Failed,
}

impl UploadJobStatus {
    pub fn label(self) -> &'static str {
        match self {
            Self::Queued => "Antre",
            Self::Preparing => "Menyiapkan",
            Self::Uploading => "Mengunggah",
            Self::Verifying => "Verifikasi SHA-256",
            Self::Done => "Selesai",
            Self::Failed => "Gagal",
        }
    }
}

#[derive(Clone, Debug)]
pub struct UploadJob {
    pub id: u64,
    pub local_path: PathBuf,
    pub display_name: String,
    pub target_agent: String,
    pub total_bytes: u64,
    pub sent_bytes: u64,
    pub status: UploadJobStatus,
    pub remote_path: Option<String>,
    pub note: String,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct InboxStorageSnapshot {
    pub inbox_root_real: String,
    pub target_dir_real: String,
    pub fs_avail_bytes: u64,
    pub inbox_used_bytes: u64,
    pub existing_part_bytes: u64,
}

pub fn random_hex_suffix() -> String {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_nanos() as u64;
    let seq = SUFFIX_COUNTER.fetch_add(1, Ordering::Relaxed);
    let val = (nanos ^ seq.wrapping_mul(0x9E37_79B9_7F4A_7C15)) & 0xFFFF;
    format!("{val:04x}")
}

/// Menghasilkan `(date_folder, final_filename, part_filename)` dengan format aman `YYYYMMDD-HHMMSS_xxxx[.ext]`.
pub fn generate_safe_names(
    original_name: &str,
    now_utc: DateTime<Utc>,
    suffix_hex: &str,
) -> (String, String, String) {
    let date_folder = now_utc.format("%Y-%m-%d").to_string();
    let stamp = now_utc.format("%Y%m%d-%H%M%S").to_string();
    let hex: String = suffix_hex
        .chars()
        .filter(|c| c.is_ascii_hexdigit())
        .map(|c| c.to_ascii_lowercase())
        .take(4)
        .collect();
    let hex = if hex.len() == 4 { hex } else { "0000".into() };

    let ext: String = original_name
        .rsplit_once('.')
        .map(|(_, e)| {
            e.chars()
                .filter(|c| c.is_ascii_alphanumeric())
                .map(|c| c.to_ascii_lowercase())
                .take(10)
                .collect::<String>()
        })
        .unwrap_or_default();

    let final_name = if ext.is_empty() {
        format!("{stamp}_{hex}")
    } else {
        format!("{stamp}_{hex}.{ext}")
    };
    let part_name = format!("{final_name}.part");
    (date_folder, final_name, part_name)
}

fn validate_part_name(part_file: &str) -> Result<&str, String> {
    let base = part_file
        .strip_suffix(".part")
        .ok_or_else(|| "Nama berkas sementara harus berakhiran .part.".to_owned())?;
    validate_safe_server_filename(base)?;
    Ok(part_file)
}

fn validate_sha256_hex(hex: &str) -> Result<String, String> {
    let norm = hex.trim().to_ascii_lowercase();
    if norm.len() == 64 && norm.bytes().all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f')) {
        Ok(norm)
    } else {
        Err("Format hash SHA-256 tidak valid.".into())
    }
}

pub fn validate_contained_inbox_dir(root_real: &str, dir_real: &str) -> Result<String, String> {
    if !root_real.starts_with('/') || root_real.contains('\0') || root_real.contains("..") {
        return Err("Path akar inbox server tidak valid.".into());
    }
    if !dir_real.starts_with('/') || dir_real.contains('\0') || dir_real.contains("..") {
        return Err("Path target inbox server tidak valid.".into());
    }
    let clean_root = root_real.trim_end_matches('/');
    let clean_dir = dir_real.trim_end_matches('/');
    if clean_dir == clean_root || clean_dir.starts_with(&format!("{clean_root}/")) {
        Ok(clean_dir.to_owned())
    } else {
        Err(format!("Path '{dir_real}' berada di luar folder inbox '{root_real}'."))
    }
}

pub fn build_prepare_inbox_cmd(
    agent: &str,
    date_folder: &str,
    part_file: &str,
) -> Result<String, String> {
    let safe_agent = validate_safe_inbox_agent(agent)?;
    let safe_date = validate_safe_date_segment(date_folder)?;
    let safe_part = validate_part_name(part_file)?;

    let q_inbox = escape_single_quotes(INBOX_DIR_NAME)?;
    let q_agent = escape_single_quotes(safe_agent)?;
    let q_date = escape_single_quotes(safe_date)?;
    let q_part = escape_single_quotes(safe_part)?;

    Ok(format!(
        "set -e; \
        ROOT_RAW=\"$HOME/\"{q_inbox}; \
        AGENT_RAW=\"$ROOT_RAW/\"{q_agent}; \
        DIR_RAW=\"$AGENT_RAW/\"{q_date}; \
        mkdir -p \"$DIR_RAW\"; \
        chmod 700 \"$ROOT_RAW\" \"$AGENT_RAW\" \"$DIR_RAW\"; \
        ROOT_REAL=$(realpath \"$ROOT_RAW\"); \
        DIR_REAL=$(realpath \"$DIR_RAW\"); \
        case \"$DIR_REAL/\" in \"$ROOT_REAL/\"*) ;; *) echo 'ROX_ERR:CONTAINMENT'; exit 41;; esac; \
        PART_PATH=\"$DIR_REAL/\"{q_part}; \
        if [ -L \"$PART_PATH\" ]; then echo 'ROX_ERR:CONTAINMENT'; exit 41; fi; \
        DF_AVAIL_KB=$(df -Pk \"$DIR_REAL\" | awk 'NR==2 {{print $4}}'); \
        INBOX_USED_KB=$(du -sk \"$ROOT_REAL\" | awk '{{print $1}}'); \
        PART_BYTES=0; if [ -f \"$PART_PATH\" ]; then PART_BYTES=$(wc -c < \"$PART_PATH\" | tr -d ' '); fi; \
        printf 'ROX_ROOT=%s\\nROX_DIR=%s\\nROX_DF_AVAIL_KB=%s\\nROX_INBOX_USED_KB=%s\\nROX_PART_BYTES=%s\\n' \
        \"$ROOT_REAL\" \"$DIR_REAL\" \"$DF_AVAIL_KB\" \"$INBOX_USED_KB\" \"$PART_BYTES\""
    ))
}

pub fn parse_prepare_output(stdout: &str) -> Result<InboxStorageSnapshot, String> {
    let mut root = None;
    let mut dir = None;
    let mut df_kb = None;
    let mut used_kb = None;
    let mut part_bytes = 0u64;

    for line in stdout.lines() {
        let line = line.trim();
        if let Some(v) = line.strip_prefix("ROX_ROOT=") {
            root = Some(v.to_owned());
        } else if let Some(v) = line.strip_prefix("ROX_DIR=") {
            dir = Some(v.to_owned());
        } else if let Some(v) = line.strip_prefix("ROX_DF_AVAIL_KB=") {
            df_kb = v.parse::<u64>().ok();
        } else if let Some(v) = line.strip_prefix("ROX_INBOX_USED_KB=") {
            used_kb = v.parse::<u64>().ok();
        } else if let Some(v) = line.strip_prefix("ROX_PART_BYTES=") {
            part_bytes = v.parse::<u64>().unwrap_or(0);
        }
    }

    let root = root.ok_or_else(|| "Output prepare inbox tidak memuat ROX_ROOT.".to_owned())?;
    let dir = dir.ok_or_else(|| "Output prepare inbox tidak memuat ROX_DIR.".to_owned())?;
    validate_contained_inbox_dir(&root, &dir)?;

    Ok(InboxStorageSnapshot {
        inbox_root_real: root,
        target_dir_real: dir,
        fs_avail_bytes: df_kb.ok_or("ROX_DF_AVAIL_KB hilang")? * 1024,
        inbox_used_bytes: used_kb.ok_or("ROX_INBOX_USED_KB hilang")? * 1024,
        existing_part_bytes: part_bytes,
    })
}

pub fn validate_quota(file_size: u64, snap: &InboxStorageSnapshot) -> Result<(), String> {
    if file_size > MAX_FILE_BYTES {
        return Err(format!(
            "Ukuran file {} MB melebihi batas 200 MB per unggahan.",
            file_size / (1024 * 1024)
        ));
    }
    if snap.inbox_used_bytes.saturating_add(file_size) > MAX_INBOX_BYTES {
        return Err("Kuota total ~/roxterm-inbox (5 GB) terlampaui.".into());
    }
    if snap.fs_avail_bytes < file_size.saturating_add(MIN_SERVER_FREE_BYTES) {
        return Err("Ruang disk bebas server menipis (< 2 GB sisa setelah upload).".into());
    }
    Ok(())
}

pub fn build_verify_and_finalize_cmd(
    inbox_root: &str,
    target_dir: &str,
    part_file: &str,
    final_file: &str,
    expected_sha256: &str,
) -> Result<String, String> {
    let clean_dir = validate_contained_inbox_dir(inbox_root, target_dir)?;
    let safe_final = validate_safe_server_filename(final_file)?;
    let safe_part = validate_part_name(part_file)?;
    if safe_part != format!("{safe_final}.part") {
        return Err("Nama .part tidak cocok dengan berkas final.".into());
    }
    let safe_sha = validate_sha256_hex(expected_sha256)?;

    let q_root = escape_single_quotes(inbox_root.trim_end_matches('/'))?;
    let q_dir = escape_single_quotes(&clean_dir)?;
    let q_part = escape_single_quotes(safe_part)?;
    let q_final = escape_single_quotes(safe_final)?;
    let q_sha = escape_single_quotes(&safe_sha)?;

    Ok(format!(
        "set -e; \
        ROOT_REAL=$(realpath {q_root}); \
        DIR_REAL=$(realpath {q_dir}); \
        case \"$DIR_REAL/\" in \"$ROOT_REAL/\"*) ;; *) echo 'ROX_ERR:CONTAINMENT'; exit 41;; esac; \
        PART_PATH=\"$DIR_REAL/\"{q_part}; \
        FINAL_PATH=\"$DIR_REAL/\"{q_final}; \
        if [ -L \"$PART_PATH\" ] || [ -L \"$FINAL_PATH\" ]; then echo 'ROX_ERR:CONTAINMENT'; exit 41; fi; \
        if [ ! -f \"$PART_PATH\" ]; then echo 'ROX_ERR:PART_MISSING'; exit 42; fi; \
        PART_SIZE=$(wc -c < \"$PART_PATH\" | tr -d ' '); \
        if [ \"$PART_SIZE\" -gt {MAX_FILE_BYTES} ]; then rm -f \"$PART_PATH\"; echo 'ROX_ERR:FILE_TOO_LARGE'; exit 43; fi; \
        INBOX_USED_KB=$(du -sk \"$ROOT_REAL\" | awk '{{print $1}}'); \
        DF_AVAIL_KB=$(df -Pk \"$DIR_REAL\" | awk 'NR==2 {{print $4}}'); \
        if [ $((INBOX_USED_KB * 1024)) -gt {MAX_INBOX_BYTES} ]; then rm -f \"$PART_PATH\"; echo 'ROX_ERR:INBOX_QUOTA'; exit 46; fi; \
        if [ $((DF_AVAIL_KB * 1024)) -lt {MIN_SERVER_FREE_BYTES} ]; then rm -f \"$PART_PATH\"; echo 'ROX_ERR:DISK_LOW'; exit 47; fi; \
        ACTUAL_SHA=$(sha256sum \"$PART_PATH\" | awk '{{print $1}}'); \
        if [ \"$ACTUAL_SHA\" != {q_sha} ]; then rm -f \"$PART_PATH\"; echo 'ROX_ERR:HASH_MISMATCH'; exit 44; fi; \
        if [ -e \"$FINAL_PATH\" ]; then echo 'ROX_ERR:TARGET_EXISTS'; exit 45; fi; \
        chmod 600 \"$PART_PATH\"; \
        mv \"$PART_PATH\" \"$FINAL_PATH\"; \
        chmod 600 \"$FINAL_PATH\"; \
        printf 'ROX_FINAL=%s\\nROX_SHA256=%s\\n' \"$FINAL_PATH\" \"$ACTUAL_SHA\""
    ))
}

pub fn parse_finalize_output(stdout: &str) -> Result<String, String> {
    stdout
        .lines()
        .find_map(|l| l.trim().strip_prefix("ROX_FINAL=").map(str::to_owned))
        .ok_or_else(|| "Output finalisasi server tidak memuat ROX_FINAL.".to_owned())
}

pub fn format_chat_payload(
    remote_path: &str,
    caption: &str,
    preset: UploadPreset,
) -> Result<String, String> {
    if !remote_path.starts_with('/')
        || remote_path.contains("..")
        || remote_path.contains('\0')
        || !remote_path.contains("/roxterm-inbox/")
    {
        return Err("Path berkas inbox server tidak valid untuk disisipkan ke chat.".into());
    }
    let clean_path = sanitize_tmux_literal(remote_path, 512);
    let clean_cap = sanitize_tmux_literal(caption, MAX_CAPTION_CHARS);
    let body = match preset {
        UploadPreset::PlainPath => {
            if clean_cap.is_empty() { clean_path } else { format!("{clean_path} {clean_cap}") }
        }
        UploadPreset::AtPath => {
            if clean_cap.is_empty() { format!("@{clean_path}") } else { format!("@{clean_path} {clean_cap}") }
        }
    };
    Ok(sanitize_tmux_literal(&body, MAX_TMUX_PAYLOAD_CHARS))
}

pub fn evaluate_auto_enter(
    auto_enter: bool,
    status: Option<AgentStatus>,
) -> (bool, Option<AgentStatus>) {
    if !auto_enter {
        return (false, None);
    }
    match status {
        Some(st @ (AgentStatus::Working | AgentStatus::WaitingApproval)) => (false, Some(st)),
        _ => (true, None),
    }
}

pub fn build_send_keys_cmd(
    session_name: &str,
    payload: &str,
    press_enter: bool,
) -> Result<String, String> {
    let valid = validate_session_name(session_name)?;
    let target = escape_single_quotes(&format!("={valid}:"))?;
    let clean = sanitize_tmux_literal(payload, MAX_TMUX_PAYLOAD_CHARS);
    if clean.is_empty() {
        return Err("Payload pesan ke tmux kosong.".into());
    }
    let escaped = escape_single_quotes(&clean)?;
    let send = format!("tmux send-keys -t {target} -l -- {escaped}");
    if press_enter {
        Ok(format!("{send} && tmux send-keys -t {target} Enter"))
    } else {
        Ok(send)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use chrono::TimeZone;

    #[test]
    fn generates_safe_names_and_commands() {
        let dt = Utc.with_ymd_and_hms(2026, 12, 10, 6, 30, 5).unwrap();
        let (date, final_n, part_n) = generate_safe_names("report final.PNG", dt, "A1b2");
        assert_eq!(date, "2026-12-10");
        assert_eq!(final_n, "20261210-063005_a1b2.png");
        assert_eq!(part_n, "20261210-063005_a1b2.png.part");

        let prep = build_prepare_inbox_cmd("sloth_bot", &date, &part_n).unwrap();
        assert!(prep.contains("chmod 700"));
        assert!(prep.contains("ROX_ERR:CONTAINMENT"));

        let sha = "a".repeat(64);
        let fin = build_verify_and_finalize_cmd(
            "/home/ubuntu/roxterm-inbox",
            "/home/ubuntu/roxterm-inbox/sloth_bot/2026-12-10",
            &part_n,
            &final_n,
            &sha,
        )
        .unwrap();
        assert!(fin.contains("chmod 600"));
        assert!(fin.contains("sha256sum"));
    }

    #[test]
    fn quota_and_auto_enter_guards() {
        let snap = InboxStorageSnapshot {
            inbox_root_real: "/home/u/roxterm-inbox".into(),
            target_dir_real: "/home/u/roxterm-inbox/a/2026-12-10".into(),
            fs_avail_bytes: 3 * 1024 * 1024 * 1024,
            inbox_used_bytes: 1024 * 1024,
            existing_part_bytes: 0,
        };
        assert!(validate_quota(10 * 1024 * 1024, &snap).is_ok());
        assert!(validate_quota(MAX_FILE_BYTES + 1, &snap).is_err());

        let low_disk = InboxStorageSnapshot { fs_avail_bytes: 500 * 1024 * 1024, ..snap };
        assert!(validate_quota(1024, &low_disk).is_err());

        assert_eq!(
            evaluate_auto_enter(true, Some(AgentStatus::Working)),
            (false, Some(AgentStatus::Working))
        );
        assert_eq!(
            evaluate_auto_enter(true, Some(AgentStatus::WaitingApproval)),
            (false, Some(AgentStatus::WaitingApproval))
        );
        assert_eq!(evaluate_auto_enter(true, Some(AgentStatus::Idle)), (true, None));
    }

    #[test]
    fn chat_payload_and_send_keys_strip_control_chars() {
        let payload = format_chat_payload(
            "/home/ubuntu/roxterm-inbox/sloth/2026-12-10/20261210-063005_a1b2.png",
            "tolong\ncek\u{202e}ini",
            UploadPreset::AtPath,
        )
        .unwrap();
        assert_eq!(
            payload,
            "@/home/ubuntu/roxterm-inbox/sloth/2026-12-10/20261210-063005_a1b2.png tolong cekini"
        );
        let cmd = build_send_keys_cmd("sloth", &payload, true).unwrap();
        assert!(cmd.contains("send-keys -t '=sloth:' -l --"));
        assert!(cmd.ends_with("Enter"));
    }
}
