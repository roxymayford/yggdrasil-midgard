//! Klien & parser control-plane `tmux` (port `TmuxParser`, `TmuxClientImpl`, `AnsiSanitizer`,
//! dan `AgentStatusClassifier` ke pure Rust).

use std::collections::BTreeMap;

use crate::shell_escape::{
    escape_single_quotes, format_shell_workdir_arg, validate_session_name,
};

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum AgentStatus {
    Idle,
    Working,
    WaitingApproval,
    Error,
}

impl AgentStatus {
    pub fn animation_name(self) -> &'static str {
        match self {
            Self::Idle => "idle",
            Self::Working => "working",
            Self::WaitingApproval => "waiting_input",
            Self::Error => "disappointed",
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Self::Idle => "IDLE",
            Self::Working => "WORKING",
            Self::WaitingApproval => "WAITING",
            Self::Error => "ERROR",
        }
    }
}

#[derive(Clone, PartialEq, Eq, Debug)]
pub struct ParsedPaneRow {
    pub session_name: String,
    pub window_count: u32,
    pub attached_clients: u32,
    pub last_activity_epoch_s: u64,
    pub current_command: String,
    pub is_pane_dead: bool,
    pub pane_dead_status: Option<i32>,
    pub is_pane_active: bool,
    pub is_window_active: bool,
    pub current_path: String,
}

#[derive(Clone, PartialEq, Eq, Debug)]
pub struct AgentSession {
    pub session_name: String,
    pub window_count: u32,
    pub attached_clients: u32,
    pub last_activity_epoch_s: u64,
    pub current_command: String,
    pub status: AgentStatus,
    pub last_line_snippet: String,
    pub current_path: String,
}

// ---------------------------------------------------------------- Command builders

pub fn build_list_panes_cmd() -> String {
    let format = [
        "#{session_name}",
        "#{session_windows}",
        "#{session_attached}",
        "#{session_activity}",
        "#{pane_current_command}",
        "#{pane_dead}",
        "#{pane_dead_status}",
        "#{pane_active}",
        "#{window_active}",
        "#{pane_current_path}",
    ]
    .join("\t");
    let escaped = escape_single_quotes(&format).expect("format statis valid");
    format!("tmux list-panes -a -F {escaped}")
}

pub fn build_capture_pane_cmd(session_name: &str, lines: u32) -> Result<String, String> {
    let valid = validate_session_name(session_name)?;
    let safe_lines = lines.clamp(1, 1000);
    let target = escape_single_quotes(&format!("={valid}:"))?;
    Ok(format!("tmux capture-pane -p -J -t {target} -S -{safe_lines}"))
}

pub fn build_new_session_cmd(session_name: &str, workdir: &str) -> Result<String, String> {
    let valid = validate_session_name(session_name)?;
    let escaped_session = escape_single_quotes(valid)?;
    let escaped_dir = format_shell_workdir_arg(workdir)?;
    Ok(format!("tmux new-session -d -s {escaped_session} -c {escaped_dir}"))
}

pub fn build_kill_session_cmd(session_name: &str) -> Result<String, String> {
    let valid = validate_session_name(session_name)?;
    let target = escape_single_quotes(&format!("={valid}"))?;
    Ok(format!("tmux kill-session -t {target}"))
}

pub fn build_attach_cmd(session_name: &str) -> Result<String, String> {
    let valid = validate_session_name(session_name)?;
    let target = escape_single_quotes(&format!("={valid}"))?;
    Ok(format!("exec tmux attach-session -t {target}"))
}

pub fn build_quick_reply_cmd(
    session_name: &str,
    text: &str,
    press_enter: bool,
) -> Result<String, String> {
    let valid = validate_session_name(session_name)?;
    let target = escape_single_quotes(&format!("={valid}:"))?;
    if text == "\u{0003}" {
        return Ok(format!("tmux send-keys -t {target} C-c"));
    }
    if text.is_empty() && press_enter {
        return Ok(format!("tmux send-keys -t {target} Enter"));
    }
    crate::inbox::build_send_keys_cmd(session_name, text, press_enter)
}

// ---------------------------------------------------------------- Parsers

pub fn parse_pane_rows(raw_output: &str) -> Vec<ParsedPaneRow> {
    let mut rows = Vec::new();
    for raw_line in raw_output.lines() {
        let line = raw_line.trim_end_matches('\r');
        if line.trim().is_empty() {
            continue;
        }
        let parts: Vec<&str> = line.split('\t').collect();
        if parts.len() < 5 {
            continue;
        }
        let session_name = parts[0].trim();
        if session_name.is_empty() {
            continue;
        }
        let window_count = parts[1].trim().parse::<u32>().unwrap_or(1).max(1);
        let attached_clients = parts[2].trim().parse::<u32>().unwrap_or(0);
        let last_activity_epoch_s = parts[3].trim().parse::<u64>().unwrap_or(0);
        let cmd = parts[4].trim();
        let current_command = if cmd.is_empty() { "sh" } else { cmd }.to_owned();
        let is_pane_dead = parts.get(5).is_some_and(|s| s.trim() == "1");
        let pane_dead_status = parts.get(6).and_then(|s| s.trim().parse::<i32>().ok());
        let is_pane_active = parts.get(7).is_some_and(|s| s.trim() == "1");
        let is_window_active = parts.get(8).map(|s| s.trim() == "1").unwrap_or(true);
        let current_path = parts.get(9).map(|s| s.trim().to_owned()).unwrap_or_default();

        rows.push(ParsedPaneRow {
            session_name: session_name.to_owned(),
            window_count,
            attached_clients,
            last_activity_epoch_s,
            current_command,
            is_pane_dead,
            pane_dead_status,
            is_pane_active,
            is_window_active,
            current_path,
        });
    }
    rows
}

pub fn select_representative_pane(rows: &[ParsedPaneRow]) -> &ParsedPaneRow {
    rows.iter()
        .find(|r| r.is_window_active && r.is_pane_active)
        .or_else(|| rows.iter().find(|r| r.is_window_active))
        .or_else(|| rows.iter().find(|r| r.is_pane_active))
        .unwrap_or(&rows[0])
}

pub fn group_to_sessions(rows: &[ParsedPaneRow]) -> Vec<AgentSession> {
    if rows.is_empty() {
        return Vec::new();
    }
    let mut grouped: BTreeMap<&str, Vec<&ParsedPaneRow>> = BTreeMap::new();
    let mut order: Vec<&str> = Vec::new();
    for r in rows {
        if !grouped.contains_key(r.session_name.as_str()) {
            order.push(r.session_name.as_str());
        }
        grouped.entry(r.session_name.as_str()).or_default().push(r);
    }

    order
        .into_iter()
        .map(|name| {
            let panes: Vec<ParsedPaneRow> = grouped[name].iter().map(|&p| p.clone()).collect();
            let rep = select_representative_pane(&panes);
            let initial_status = if rep.is_pane_dead && rep.pane_dead_status.unwrap_or(0) != 0 {
                AgentStatus::Error
            } else {
                AgentStatus::Idle
            };
            AgentSession {
                session_name: name.to_owned(),
                window_count: rep.window_count,
                attached_clients: rep.attached_clients,
                last_activity_epoch_s: rep.last_activity_epoch_s,
                current_command: rep.current_command.clone(),
                status: initial_status,
                last_line_snippet: String::new(),
                current_path: rep.current_path.clone(),
            }
        })
        .collect()
}

pub fn is_no_sessions_message(message: &str) -> bool {
    let lower = message.to_lowercase();
    lower.contains("no server running")
        || lower.contains("no sessions")
        || lower.contains("failed to connect to server")
        || lower.contains("no current target")
}

// ---------------------------------------------------------------- ANSI Sanitizer & Classifier

pub fn strip_ansi(raw: &str) -> String {
    if raw.is_empty() {
        return String::new();
    }
    let normalized = raw.replace("\r\n", "\n").replace('\r', "\n");
    let bytes = normalized.as_bytes();
    let mut clean = String::with_capacity(bytes.len());
    let mut i = 0;

    while i < bytes.len() {
        if bytes[i] == 0x1B {
            i += 1;
            if i >= bytes.len() {
                break;
            }
            match bytes[i] {
                b'[' => {
                    // CSI: ESC [ params final (@..=~)
                    i += 1;
                    while i < bytes.len() && !(0x40..=0x7E).contains(&bytes[i]) {
                        i += 1;
                    }
                    if i < bytes.len() {
                        i += 1;
                    }
                }
                b']' => {
                    // OSC: ESC ] ... (BEL | ESC \)
                    i += 1;
                    while i < bytes.len() {
                        if bytes[i] == 0x07 {
                            i += 1;
                            break;
                        }
                        if bytes[i] == 0x1B && i + 1 < bytes.len() && bytes[i + 1] == b'\\' {
                            i += 2;
                            break;
                        }
                        i += 1;
                    }
                }
                _ => {
                    i += 1;
                }
            }
            continue;
        }
        let ch = normalized[i..].chars().next().unwrap();
        let ch_len = ch.len_utf8();
        if ch == '\t' {
            clean.push(' ');
        } else if ch == '\n' || (!ch.is_control()) {
            clean.push(ch);
        }
        i += ch_len;
    }

    let lines: Vec<&str> = clean.split('\n').map(str::trim_end).collect();
    lines.join("\n").trim_end_matches('\n').to_owned()
}

fn is_tui_chrome_line(line: &str) -> bool {
    let t = line.trim();
    if t.is_empty() {
        return true;
    }
    if t.chars().count() >= 4 && t.chars().all(|c| matches!(c, '─' | '━' | '═' | '-' | '_')) {
        return true;
    }
    if matches!(t, ">" | "❯" | "›" | ">_" | ">|" | "❯_" | "❯|" | "›_" | "›|") {
        return true;
    }
    let lower = t.to_lowercase();
    let is_model_footer = (lower.contains('·') || lower.contains('|'))
        && (lower.contains("orchestrator")
            || lower.contains("gemini")
            || lower.contains("claude")
            || lower.contains("codex")
            || lower.contains("high")
            || lower.contains("medium")
            || lower.contains("low"));
    is_model_footer
        || lower.starts_with("model:")
        || lower.contains("interrupted · what should")
        || lower.contains("for shortcuts")
        || lower.contains("for help")
        || lower.contains("shift+tab to cycle")
        || lower.contains("esc to cancel")
        || lower.contains("escape to cancel")
        || lower.contains("ctrl+c to interrupt")
        || lower.contains("ctrl-c to interrupt")
        || lower.contains("enter to select")
        || lower.contains("space to select")
        || lower.contains("to navigate")
        || lower.contains("type your answer")
        || lower.contains("tip: press shift+tab")
}

pub fn extract_last_snippet(sanitized: &str) -> String {
    let non_empty: Vec<&str> = sanitized
        .lines()
        .map(str::trim)
        .filter(|l| !l.is_empty())
        .collect();
    if non_empty.is_empty() {
        return String::new();
    }
    let meaningful = non_empty
        .iter()
        .rev()
        .copied()
        .find(|l| !is_tui_chrome_line(l))
        .unwrap_or_else(|| non_empty[non_empty.len() - 1]);

    if meaningful.chars().count() <= 80 {
        meaningful.to_owned()
    } else {
        let mut s: String = meaningful.chars().take(77).collect();
        s.push_str("...");
        s
    }
}

fn has_spinner(text: &str) -> bool {
    text.chars().any(|c| {
        ('\u{2801}'..='\u{28FF}').contains(&c)
            || matches!(c, '◐' | '◓' | '◑' | '◒' | '◴' | '◷' | '◶' | '◵' | '⏳' | '⌛')
    })
}

fn has_approval_cue(lower: &str) -> bool {
    const PATTERNS: &[&str] = &[
        "[y/n]",
        "(y/n)",
        "[yes/no]",
        "(yes/no)",
        "allow once",
        "allow for this session",
        "always allow",
        "yes, allow",
        "do you want to proceed",
        "do you want to continue",
        "do you want to allow",
        "do you want to run",
        "do you want to execute",
        "would you like to",
        "waiting for approval",
        "waiting for your approval",
        "waiting for confirmation",
        "permission required",
        "press enter",
        "enter to confirm",
        "proceed?",
        "continue?",
        "overwrite?",
        "yes / no",
        "yes/no",
        "password:",
        "passphrase:",
    ];
    PATTERNS.iter().any(|p| lower.contains(p))
}

fn has_working_keyword(lower: &str) -> bool {
    const WORDS: &[&str] = &[
        "thinking",
        "working",
        "running",
        "executing",
        "analyzing",
        "analysing",
        "compiling",
        "building",
        "searching",
        "reading",
        "writing",
        "editing",
        "generating",
        "planning",
        "streaming",
        "fetching",
        "installing",
        "testing",
        "checking",
        "indexing",
        "loading",
        "processing",
        "exploring",
    ];
    WORDS.iter().any(|w| lower.contains(w))
}

fn has_error_cue(lower: &str) -> bool {
    const ERRORS: &[&str] = &[
        "traceback",
        "fatal:",
        "panic:",
        "error:",
        "api error",
        "command failed",
        "command not found",
        "segmentation fault",
        "permission denied",
    ];
    ERRORS.iter().any(|e| lower.contains(e))
}

fn is_shell_prompt(line: &str) -> bool {
    let t = line.trim();
    t.len() >= 2 && (t.ends_with('$') || t.ends_with('#') || t.ends_with('❯'))
}

fn is_tui_input_prompt(line: &str) -> bool {
    let t = line.trim_start();
    t.starts_with("> ")
        || t.starts_with("❯ ")
        || t.starts_with("› ")
        || matches!(t.trim(), ">" | "❯" | "›")
}

pub fn classify_status(
    sanitized: &str,
    is_pane_dead: bool,
    pane_exit_code: Option<i32>,
    current_command: &str,
    is_output_changing: bool,
) -> AgentStatus {
    if is_pane_dead {
        return if pane_exit_code.unwrap_or(0) != 0 {
            AgentStatus::Error
        } else {
            AgentStatus::Idle
        };
    }

    let non_empty: Vec<&str> = sanitized
        .lines()
        .map(str::trim_end)
        .filter(|l| !l.trim().is_empty())
        .collect();
    if non_empty.is_empty() {
        return if is_output_changing { AgentStatus::Working } else { AgentStatus::Idle };
    }

    let tail_4 = non_empty[non_empty.len().saturating_sub(4)..].join("\n").to_lowercase();
    let tail_6 = non_empty[non_empty.len().saturating_sub(6)..].join("\n").to_lowercase();
    let has_active_cancel = tail_4.contains("esc to cancel")
        || tail_4.contains("escape to cancel")
        || tail_4.contains("ctrl+c to interrupt")
        || tail_4.contains("interrupting");
    let has_selection_footer = tail_6.contains("enter to select")
        || tail_6.contains("space to select")
        || tail_6.contains("type your answer");
    let has_idle_tui = !has_active_cancel
        && !has_selection_footer
        && (tail_4.contains("for shortcuts") || tail_4.contains("for help"));

    let mut end = non_empty.len();
    while end > 1 && is_tui_chrome_line(non_empty[end - 1]) {
        end -= 1;
    }
    let content = &non_empty[..end];
    let last_line = content[content.len() - 1];
    let bottom_2 = content[content.len().saturating_sub(2)..].join("\n");
    let bottom_3 = content[content.len().saturating_sub(3)..].join("\n");
    let spinning = has_spinner(&bottom_3);
    let has_cli_prompt = !has_active_cancel
        && !has_selection_footer
        && !spinning
        && content.iter().rev().take(3).any(|l| is_tui_input_prompt(l));
    let is_idle_prompt = ((is_shell_prompt(last_line) || has_cli_prompt)
        && !has_active_cancel
        && !has_selection_footer
        && !spinning)
        || has_idle_tui;

    let prompt_win = content[content.len().saturating_sub(8)..].join("\n").to_lowercase();
    if has_selection_footer || has_approval_cue(&prompt_win) || has_approval_cue(&tail_6) {
        return AgentStatus::WaitingApproval;
    }

    if has_active_cancel
        || spinning
        || (!is_idle_prompt
            && (has_working_keyword(&bottom_2.to_lowercase())
                || last_line.ends_with("...")
                || last_line.ends_with('…')))
    {
        return AgentStatus::Working;
    }

    let err_len = if is_idle_prompt { 3 } else { 12 };
    let err_win = content[content.len().saturating_sub(err_len)..].join("\n").to_lowercase();
    if has_error_cue(&err_win) {
        return AgentStatus::Error;
    }

    if is_idle_prompt {
        return AgentStatus::Idle;
    }

    let work_win = content[content.len().saturating_sub(6)..].join("\n").to_lowercase();
    if has_working_keyword(&work_win) || is_output_changing {
        return AgentStatus::Working;
    }

    let cmd = current_command.trim().rsplit('/').next().unwrap_or("").to_lowercase();
    const ACTIVE_CMDS: &[&str] = &[
        "make", "cmake", "ninja", "cargo", "rustc", "npm", "pnpm", "yarn", "bun", "gradle",
        "gradlew", "pytest", "go", "gcc", "clang", "docker", "apt", "apt-get", "pip", "pip3",
        "uv", "curl", "wget", "rsync", "tar", "unzip", "gzip", "sleep",
    ];
    if ACTIVE_CMDS.contains(&cmd.as_str()) {
        return AgentStatus::Working;
    }

    AgentStatus::Idle
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn command_builders_escape_safely() {
        assert_eq!(
            build_attach_cmd("sloth_bot").unwrap(),
            "exec tmux attach-session -t '=sloth_bot'"
        );
        assert_eq!(
            build_new_session_cmd("dev-1", "~/Yggdrasil").unwrap(),
            "tmux new-session -d -s 'dev-1' -c \"$HOME\"/'Yggdrasil'"
        );
        assert!(build_kill_session_cmd("bad;rm").is_err());
    }

    #[test]
    fn parse_and_group_sessions() {
        let raw = "sloth\t1\t0\t1700000\tclaude\t0\t\t1\t1\t/home/ubuntu/Yggdrasil\n\
                   greed\t2\t1\t1700005\tbash\t0\t\t1\t1\t/home/ubuntu\n";
        let rows = parse_pane_rows(raw);
        let sessions = group_to_sessions(&rows);
        assert_eq!(sessions.len(), 2);
        assert_eq!(sessions[0].session_name, "sloth");
        assert_eq!(sessions[0].current_command, "claude");
        assert_eq!(sessions[1].attached_clients, 1);
    }

    #[test]
    fn strip_ansi_and_classify_states() {
        let raw = "\x1b[32m⠋ Compiling desktop\x1b[0m\r\n\x1b]0;title\x07esc to cancel\r\n";
        let clean = strip_ansi(raw);
        assert_eq!(clean, "⠋ Compiling desktop\nesc to cancel");
        assert_eq!(
            classify_status(&clean, false, None, "claude", false),
            AgentStatus::Working
        );
        assert_eq!(
            classify_status("Allow this command? [y/n]", false, None, "claude", false),
            AgentStatus::WaitingApproval
        );
        assert_eq!(
            classify_status("error: build failed", false, None, "bash", false),
            AgentStatus::Error
        );
        assert_eq!(
            classify_status("ubuntu@vps:~/Yggdrasil$ ", false, None, "bash", false),
            AgentStatus::Idle
        );
    }

    #[test]
    fn antigravity_cli_typing_and_chrome_stay_idle() {
        let pane = "\
            Antigravity CLI 1.5.27\n\
            ~/Yggdrasil\n\
            > gua pengen di ui nya button dan ux nya sama semua\n\
              lalu gua pengen di bagian sesi\n\
            ────────────────────────────────────────\n\
            Orchestrator · Gemini 4 Neon · high";
        assert_eq!(
            classify_status(pane, false, None, "agy", true),
            AgentStatus::Idle
        );
        let snippet = extract_last_snippet(pane);
        assert!(!snippet.contains("Orchestrator"));
        assert!(snippet.contains("lalu gua pengen"));
    }

    #[test]
    fn quick_reply_command_builder_handles_enter_ctrl_c_and_text() {
        assert_eq!(
            build_quick_reply_cmd("yggdrasil", "\u{0003}", false).unwrap(),
            "tmux send-keys -t '=yggdrasil:' C-c"
        );
        assert_eq!(
            build_quick_reply_cmd("yggdrasil", "", true).unwrap(),
            "tmux send-keys -t '=yggdrasil:' Enter"
        );
        assert_eq!(
            build_quick_reply_cmd("yggdrasil", "y", true).unwrap(),
            "tmux send-keys -t '=yggdrasil:' -l -- 'y' && tmux send-keys -t '=yggdrasil:' Enter"
        );
    }
}
