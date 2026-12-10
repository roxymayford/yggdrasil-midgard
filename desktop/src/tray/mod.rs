//! Ikon System Tray & notifikasi toast WinRT native untuk Windows Desktop.

#[cfg(windows)]
use std::sync::mpsc::{self, Receiver};
use std::collections::HashMap;

use crate::ssh::tmux::AgentStatus;

pub const NOTIFY_COOLDOWN_MS: f64 = 30_000.0;
pub const MIN_WORKING_DWELL_MS: f64 = 12_000.0;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum NotifyKind {
    WaitingApproval,
    Error,
    Done,
    ButlerReminder,
    Connection,
    Transfer,
}

/// Penjaga anti-spam notifikasi desktop:
/// - Membisukan notifikasi untuk sesi yang sedang dibuka langsung di terminal.
/// - Menahan notifikasi `Done` jika sesi bekerja < 12 detik (mencegah spam saat mengetik) atau jendela sedang fokus.
/// - Menerapkan jeda cooldown 30 detik per `(target, jenis)`.
#[derive(Default)]
pub struct NotificationGuard {
    working_since_ms: HashMap<String, f64>,
    last_working_dwell_ms: HashMap<String, f64>,
    last_sent_ms: HashMap<(String, NotifyKind), f64>,
}

impl NotificationGuard {
    pub fn observe_session_status(&mut self, session: &str, status: AgentStatus, now_ms: f64) {
        match status {
            AgentStatus::Working => {
                self.working_since_ms
                    .entry(session.to_owned())
                    .or_insert(now_ms);
            }
            AgentStatus::Idle => {
                if let Some(started) = self.working_since_ms.remove(session) {
                    self.last_working_dwell_ms
                        .insert(session.to_owned(), (now_ms - started).max(0.0));
                }
            }
            AgentStatus::Error => {
                self.working_since_ms.remove(session);
                self.last_working_dwell_ms.remove(session);
            }
            AgentStatus::WaitingApproval => {}
        }
    }

    pub fn clear_sessions(&mut self) {
        self.working_since_ms.clear();
        self.last_working_dwell_ms.clear();
    }

    pub fn can_notify_session_event(
        &mut self,
        session: &str,
        kind: NotifyKind,
        attached_session: Option<&str>,
        window_focused: bool,
        now_ms: f64,
    ) -> bool {
        if attached_session == Some(session) {
            return false;
        }
        if kind == NotifyKind::Done {
            if window_focused {
                return false;
            }
            let dwell = self
                .last_working_dwell_ms
                .get(session)
                .copied()
                .or_else(|| {
                    self.working_since_ms
                        .get(session)
                        .map(|started| (now_ms - *started).max(0.0))
                })
                .unwrap_or(0.0);
            if dwell < MIN_WORKING_DWELL_MS {
                return false;
            }
        }
        self.check_and_stamp(session, kind, now_ms)
    }

    pub fn can_notify_global(
        &mut self,
        key: &str,
        kind: NotifyKind,
        window_focused: bool,
        now_ms: f64,
    ) -> bool {
        if kind == NotifyKind::Connection && window_focused {
            return false;
        }
        self.check_and_stamp(key, kind, now_ms)
    }

    fn check_and_stamp(&mut self, key: &str, kind: NotifyKind, now_ms: f64) -> bool {
        let map_key = (key.to_owned(), kind);
        if let Some(&prev) = self.last_sent_ms.get(&map_key)
            && (now_ms - prev) < NOTIFY_COOLDOWN_MS
        {
            return false;
        }
        self.last_sent_ms.insert(map_key, now_ms);
        true
    }
}

#[cfg_attr(not(windows), allow(dead_code))]
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum TrayCommand {
    ShowWindow,
    ToggleMute,
    Quit,
}

/// Membersihkan teks notifikasi dari karakter kontrol, newline, dan kode kontrol arah BiDi Unicode.
pub fn sanitize_notification_text(raw: &str, max_chars: usize) -> String {
    if max_chars == 0 {
        return String::new();
    }
    let mut cleaned = String::with_capacity(raw.len());
    let mut prev_space = false;
    for ch in raw.chars() {
        let is_bidi = matches!(
            ch,
            '\u{200E}' | '\u{200F}' | '\u{202A}'..='\u{202E}' | '\u{2066}'..='\u{2069}'
        );
        if is_bidi {
            continue;
        }
        if matches!(ch, '\r' | '\n' | '\t') || ch == ' ' {
            if !prev_space {
                cleaned.push(' ');
                prev_space = true;
            }
        } else if !ch.is_control() {
            cleaned.push(ch);
            prev_space = false;
        }
    }
    let trimmed = cleaned.trim();
    let count = trimmed.chars().count();
    if count <= max_chars {
        return trimmed.to_owned();
    }
    let keep = max_chars.saturating_sub(3);
    let mut out: String = trimmed.chars().take(keep).collect();
    if max_chars >= 3 {
        out.push_str("...");
    }
    out
}

pub struct TrayController {
    #[cfg(windows)]
    rx: Receiver<TrayCommand>,
    #[cfg(windows)]
    _tray: Option<tray_icon::TrayIcon>,
}

impl TrayController {
    #[cfg(windows)]
    pub fn new(ctx: &eframe::egui::Context) -> Self {
        use tray_icon::menu::{Menu, MenuEvent, MenuItem};
        use tray_icon::{Icon, MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};

        let (tx, rx) = mpsc::channel::<TrayCommand>();
        let menu = Menu::new();
        let show_item = MenuItem::new("Tampilkan Yggdrasil", true, None);
        let mute_item = MenuItem::new("Mute / Unmute SFX", true, None);
        let quit_item = MenuItem::new("Keluar", true, None);
        let _ = menu.append_items(&[&show_item, &mute_item, &quit_item]);

        let show_id = show_item.id().clone();
        let mute_id = mute_item.id().clone();
        let quit_id = quit_item.id().clone();

        let tx_menu = tx.clone();
        let ctx_menu = ctx.clone();
        MenuEvent::set_event_handler(Some(move |ev: MenuEvent| {
            let cmd = if ev.id() == &show_id {
                Some(TrayCommand::ShowWindow)
            } else if ev.id() == &mute_id {
                Some(TrayCommand::ToggleMute)
            } else if ev.id() == &quit_id {
                Some(TrayCommand::Quit)
            } else {
                None
            };
            if let Some(c) = cmd {
                let _ = tx_menu.send(c);
                ctx_menu.request_repaint();
            }
        }));

        let ctx_icon = ctx.clone();
        TrayIconEvent::set_event_handler(Some(move |ev: TrayIconEvent| {
            let clicked = matches!(
                ev,
                TrayIconEvent::Click {
                    button: MouseButton::Left,
                    button_state: MouseButtonState::Up,
                    ..
                } | TrayIconEvent::DoubleClick {
                    button: MouseButton::Left,
                    ..
                }
            );
            if clicked {
                let _ = tx.send(TrayCommand::ShowWindow);
                ctx_icon.request_repaint();
            }
        }));

        let mut builder = TrayIconBuilder::new()
            .with_menu(Box::new(menu))
            .with_menu_on_left_click(false)
            .with_tooltip("Yggdrasil");
        if let Some((rgba, w, h)) = crate::assets::window_icon_rgba()
            && let Ok(icon) = Icon::from_rgba(rgba, w, h)
        {
            builder = builder.with_icon(icon);
        }
        let tray = builder.build().ok();
        Self { rx, _tray: tray }
    }

    #[cfg(not(windows))]
    pub fn new(_ctx: &eframe::egui::Context) -> Self {
        Self {}
    }

    #[cfg(windows)]
    pub fn poll_command(&self) -> Option<TrayCommand> {
        self.rx.try_recv().ok()
    }

    #[cfg(not(windows))]
    pub fn poll_command(&self) -> Option<TrayCommand> {
        None
    }
}

/// Mengirim notifikasi desktop Windows tanpa suara tambahan sistem (SFX ditangani `AudioEngine`).
pub fn send_notification(enabled: bool, title: &str, body: &str) {
    if !enabled {
        return;
    }
    let clean_title = sanitize_notification_text(title, 80);
    let clean_body = sanitize_notification_text(body, 180);
    if clean_title.is_empty() && clean_body.is_empty() {
        return;
    }
    #[cfg(windows)]
    {
        std::thread::Builder::new()
            .name("ygg-notify".into())
            .spawn(move || {
                use tauri_winrt_notification::{IconCrop, Toast};
                let mut toast = Toast::new(crate::windows_shell::YGGDRASIL_AUMID)
                    .title(&clean_title)
                    .text1(&clean_body)
                    .sound(None);
                if let Some(icon_path) = crate::windows_shell::ensure_toast_icon_file() {
                    toast = toast.icon(&icon_path, IconCrop::Square, "Yggdrasil");
                }
                let _ = toast.show();
            })
            .ok();
    }
    #[cfg(not(windows))]
    {
        let _ = (clean_title, clean_body);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sanitizes_notification_controls_bidi_and_truncates() {
        let dirty = "  \u{202E}Butuh\r\n\tIzin\x07 Agen  ";
        assert_eq!(sanitize_notification_text(dirty, 80), "Butuh Izin Agen");

        let long = "tugas sangat panjang sekali melebihi batas karakter";
        let truncated = sanitize_notification_text(long, 15);
        assert_eq!(truncated.chars().count(), 15);
        assert!(truncated.ends_with("..."));
    }

    #[test]
    fn notification_guard_blocks_active_terminal_short_flicker_and_spam() {
        let mut g = NotificationGuard::default();

        // Menekan notifikasi saat pengguna sedang membuka terminal sesi tersebut.
        g.observe_session_status("yggdrasil", AgentStatus::Working, 1_000.0);
        g.observe_session_status("yggdrasil", AgentStatus::Idle, 20_000.0);
        assert!(!g.can_notify_session_event(
            "yggdrasil",
            NotifyKind::Done,
            Some("yggdrasil"),
            false,
            20_000.0,
        ));

        // Menahan kedipan working singkat (< 12 detik) supaya mengetik tidak memicu spam selesai.
        g.observe_session_status("sloth", AgentStatus::Working, 1_000.0);
        g.observe_session_status("sloth", AgentStatus::Idle, 5_000.0);
        assert!(!g.can_notify_session_event("sloth", NotifyKind::Done, None, false, 5_000.0));

        // Pekerjaan nyata >= 12 detik saat jendela tidak fokus diizinkan sekali per cooldown 30 detik.
        g.observe_session_status("greed", AgentStatus::Working, 1_000.0);
        g.observe_session_status("greed", AgentStatus::Idle, 16_000.0);
        assert!(g.can_notify_session_event("greed", NotifyKind::Done, None, false, 16_000.0));
        assert!(!g.can_notify_session_event("greed", NotifyKind::Done, None, false, 30_000.0));
        assert!(g.can_notify_session_event("greed", NotifyKind::Done, None, false, 50_000.0));

        // Saat jendela fokus, notifikasi Done & Connection ditekan.
        assert!(!g.can_notify_session_event("greed", NotifyKind::Done, None, true, 90_000.0));
        assert!(!g.can_notify_global("ssh", NotifyKind::Connection, true, 90_000.0));
        assert!(g.can_notify_global("ssh", NotifyKind::Connection, false, 90_000.0));
    }
}
