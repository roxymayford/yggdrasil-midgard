//! Shell aplikasi: dunia game 2D bergaya Growtopia (Android parity) + SSH + Terminal
//! (Inbox/Outbox/Butler/ExtraKeys) + Auto-Connect + Anti-Spam Toast + Desktop Shortcut.

use std::collections::HashMap;
use std::path::PathBuf;

use chrono::Timelike;

use eframe::egui::{
    self, Align2, Color32, ColorImage, FontId, Key, LayerId, Order, Rect, RichText, Sense, Stroke,
    StrokeKind, TextureHandle, TextureOptions, ViewportCommand, pos2, vec2,
};

use crate::assets::WorldAssets;
use crate::audio::{AudioEngine, SfxKind};
use crate::butler::{
    self, ButlerBackupBundle, ButlerGamificationStats, ButlerMood, ButlerTaskStatus,
    ButlerTodoFilter, ButlerTodoItem, TodoPriority, store::ButlerStore,
};
use crate::clipboard_img;
use crate::config::{
    self, ConfigStore, DesktopPrefs, HostKeyMismatch, HostKeyPin, SshAuthMode, SshProfile,
};
use crate::inbox::{self, UploadJob, UploadJobStatus, UploadPreset};
use crate::outbox::{self, DownloadJob, DownloadJobStatus, OutboxEntry, OutboxPreview};
use crate::ssh::tmux::{AgentSession, AgentStatus};
use crate::ssh::{ConnectionState, SshClient, SshCmd, SshEvent};
use crate::terminal::{self, TerminalView};
use crate::theme::{self, ButtonTone};
use crate::tray::{self, NotificationGuard, NotifyKind, TrayCommand, TrayController};
use crate::windows_shell;
use crate::world::physics::{self, Body, Input, Tuning};
use crate::world::render::{self, View};
use crate::world::{PROXIMITY_RADIUS_PX, RealmWorld, Zone};

#[derive(Clone, Copy, PartialEq, Eq)]
enum Tab {
    Ssh,
    Inbox,
    Outbox,
    Butler,
}

impl Tab {
    fn label(self) -> &'static str {
        match self {
            Tab::Ssh => "SSH",
            Tab::Inbox => "Inbox",
            Tab::Outbox => "Outbox",
            Tab::Butler => "Butler",
        }
    }
}

enum ActivePreview {
    Text {
        title: String,
        content: String,
        truncated: bool,
    },
    Image {
        title: String,
        width: usize,
        height: usize,
        tex: TextureHandle,
    },
}

enum WorldHitAction {
    OpenBotModal(String),
    EnterBoothDoor(usize),
    OpenCreateSession,
    OpenButler,
    OpenInbox,
}

struct WorldHitTarget {
    rect: Rect,
    action: WorldHitAction,
}

const BOT_IDS: [&str; 8] = [
    "sloth_bot",
    "greed_bot",
    "commander_bot",
    "gluttony_bot",
    "wrath_bot",
    "envy_bot",
    "lust_bot",
    "pride_bot",
];

const SELECTABLE_BOT_SKINS: [(&str, &str); 9] = [
    ("sloth_bot", "Sloth Bot"),
    ("greed_bot", "Greed Bot"),
    ("commander_bot", "Commander"),
    ("gluttony_bot", "Gluttony Bot"),
    ("wrath_bot", "Wrath Bot"),
    ("envy_bot", "Envy Bot"),
    ("lust_bot", "Lust Bot"),
    ("pride_bot", "Pride Bot"),
    ("devil", "Devil"),
];

fn next_selectable_skin(current: &str) -> &'static str {
    let idx = SELECTABLE_BOT_SKINS
        .iter()
        .position(|(id, _)| *id == current)
        .unwrap_or(0);
    SELECTABLE_BOT_SKINS[(idx + 1) % SELECTABLE_BOT_SKINS.len()].0
}

fn open_directory_in_os(dir: &std::path::Path) {
    #[cfg(windows)]
    let _ = std::process::Command::new("explorer").arg(dir).spawn();
    #[cfg(target_os = "linux")]
    let _ = std::process::Command::new("xdg-open").arg(dir).spawn();
    #[cfg(target_os = "macos")]
    let _ = std::process::Command::new("open").arg(dir).spawn();
}

fn draw_drawer_banner(ui: &mut egui::Ui, title: &str, pill: &str) {
    let frame = egui::Frame::NONE
        .fill(theme::SLOT_BG)
        .corner_radius(4.0)
        .stroke(Stroke::new(1.0, theme::PANEL_HIGHLIGHT))
        .inner_margin(egui::Margin::symmetric(10, 7))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.horizontal(|ui| {
                ui.label(
                    RichText::new(title)
                        .font(theme::heading_font(14.0))
                        .color(theme::GOLD_TRIM),
                );
                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    egui::Frame::NONE
                        .fill(theme::OUTLINE)
                        .corner_radius(3.0)
                        .stroke(Stroke::new(1.0, theme::GOLD_BORDER.gamma_multiply(0.45)))
                        .inner_margin(egui::Margin::symmetric(6, 2))
                        .show(ui, |ui| {
                            ui.label(
                                RichText::new(pill)
                                    .monospace()
                                    .size(10.5)
                                    .color(theme::TEXT_SECONDARY),
                            );
                        });
                });
            });
        });
    let r = frame.response.rect;
    ui.painter().line_segment(
        [pos2(r.left() + 2.0, r.top() + 1.0), pos2(r.right() - 2.0, r.top() + 1.0)],
        Stroke::new(2.0, theme::GOLD_BORDER),
    );
}

fn draw_badge_pill(ui: &mut egui::Ui, label: &str, color: Color32) {
    egui::Frame::NONE
        .fill(color.gamma_multiply(0.16))
        .corner_radius(3.0)
        .stroke(Stroke::new(1.0, color.gamma_multiply(0.85)))
        .inner_margin(egui::Margin::symmetric(5, 1))
        .show(ui, |ui| {
            ui.label(RichText::new(label).font(theme::mono_bold_font(10.0)).color(color));
        });
}

fn draw_growtopia_card(
    ui: &mut egui::Ui,
    fill: Color32,
    border: Color32,
    add_contents: impl FnOnce(&mut egui::Ui),
) {
    egui::Frame::NONE
        .fill(fill)
        .corner_radius(5.0)
        .stroke(Stroke::new(1.0, border))
        .inner_margin(egui::Margin::same(10))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            add_contents(ui);
        });
}

fn draw_field_label(ui: &mut egui::Ui, label: &str) {
    ui.label(
        RichText::new(label)
            .font(theme::ui_bold_font(11.5))
            .color(theme::TEXT_SECONDARY),
    );
}

fn truncate_ui_text(s: &str, max_chars: usize) -> String {
    let trimmed = s.trim();
    if trimmed.chars().count() <= max_chars {
        return trimmed.to_owned();
    }
    let keep = max_chars.saturating_sub(1);
    let mut out: String = trimmed.chars().take(keep).collect();
    out.push('…');
    out
}

fn shorten_display_path(path: &std::path::Path) -> String {
    let s = path.display().to_string();
    let chars: Vec<char> = s.chars().collect();
    if chars.len() <= 34 {
        return s;
    }
    let tail: String = chars[chars.len() - 31..].iter().collect();
    format!("…{tail}")
}

fn outbox_entry_badge(entry: &OutboxEntry) -> (&'static str, Color32) {
    if entry.is_dir {
        return ("[DIR]", theme::GOLD_BORDER);
    }
    let ext = entry
        .display_name
        .rsplit_once('.')
        .map(|(_, e)| e.to_ascii_lowercase())
        .unwrap_or_default();
    match ext.as_str() {
        "png" | "jpg" | "jpeg" | "webp" | "gif" | "bmp" => ("[IMG]", theme::TEAL_TRIM),
        "apk" | "exe" | "msi" => ("[BIN]", theme::AMBER_ACTION),
        "zip" | "tar" | "gz" | "xz" | "7z" => ("[ZIP]", theme::ARCANA_PURPLE),
        "txt" | "md" | "log" | "json" | "rs" | "kt" | "py" | "toml" | "yml" | "yaml" | "sh"
        | "xml" | "pdf" => ("[TXT]", theme::SAPPHIRE_LIGHT),
        _ => ("[FILE]", theme::TEXT_SECONDARY),
    }
}

fn status_color(status: AgentStatus) -> Color32 {
    match status {
        AgentStatus::Idle => theme::EMERALD_ONLINE,
        AgentStatus::Working => theme::SAPPHIRE_LIGHT,
        AgentStatus::WaitingApproval => theme::GOLD_BORDER,
        AgentStatus::Error => theme::CRIMSON,
    }
}

fn default_download_dir() -> PathBuf {
    directories::UserDirs::new()
        .and_then(|u| {
            u.download_dir()
                .map(PathBuf::from)
                .or_else(|| Some(u.home_dir().join("Downloads")))
        })
        .unwrap_or_else(|| std::env::current_dir().unwrap_or_else(|_| PathBuf::from(".")))
}

fn butler_mood_color(mood: ButlerMood) -> Color32 {
    match mood {
        ButlerMood::Proud => theme::EMERALD_ONLINE,
        ButlerMood::Alert => theme::GOLD_BORDER,
        ButlerMood::Disappointed => theme::CRIMSON,
        ButlerMood::Busy => theme::SAPPHIRE_LIGHT,
        ButlerMood::Calm => Color32::from_rgb(0xD8, 0xC8, 0xEE),
    }
}

fn task_status_color(status: ButlerTaskStatus) -> Color32 {
    match status {
        ButlerTaskStatus::Done => theme::EMERALD_ONLINE,
        ButlerTaskStatus::InProgress => theme::SAPPHIRE_LIGHT,
        ButlerTaskStatus::WaitingApproval | ButlerTaskStatus::AwaitingConfirm => theme::GOLD_BORDER,
        ButlerTaskStatus::Queued => Color32::from_rgb(0xC5, 0x9B, 0xFF),
        ButlerTaskStatus::Todo => Color32::from_rgb(0xB8, 0xB0, 0xC8),
    }
}

fn due_preset_offset_ms(preset: usize) -> Option<i64> {
    match preset {
        1 => Some(30 * 60_000),
        2 => Some(2 * 3_600_000),
        3 => Some(24 * 3_600_000),
        _ => None,
    }
}

fn due_preset_label(preset: usize) -> &'static str {
    match preset {
        1 => "+30 menit",
        2 => "+2 jam",
        3 => "+1 hari",
        _ => "Tanpa batas",
    }
}

pub struct YggApp {
    assets: Result<WorldAssets, String>,
    world: RealmWorld,
    ambient_animals: Vec<crate::world::AmbientAnimalNpc>,
    living_interaction: crate::world::LivingWorldInteraction,
    player_idle_sec: f32,
    player_anim_override: Option<&'static str>,
    body: Body,
    tuning: Tuning,
    accumulator: f32,
    elapsed_ms: f64,
    jump_latch: bool,
    cam: Option<(f32, f32)>,
    panel: Option<Tab>,
    fps: f32,

    store: ConfigStore,
    profiles: Vec<SshProfile>,
    selected_profile: usize,
    secret_input: String,
    remember_secret: bool,
    ssh: SshClient,
    conn_state: ConnectionState,
    sessions: Vec<AgentSession>,
    terminal: Option<TerminalView>,
    attached_session: Option<String>,
    terminal_focused: bool,
    last_split_active: bool,
    tofu_prompt: Option<HostKeyPin>,
    host_mismatch: Option<HostKeyMismatch>,
    new_session_name: String,
    new_session_workdir: String,
    new_session_skin: String,
    toast: Option<(String, bool, f64)>,

    menu_open: bool,
    modal_bot_session: Option<String>,
    butler_bubble_dragging: bool,
    butler_bubble_drag_dx: f32,
    kill_confirm_session: Option<String>,
    create_session_modal: bool,
    roster_modal: bool,
    quick_reply_draft: String,
    prev_zone: Option<Zone>,
    zone_banner: Option<(Zone, f64)>,

    inbox_pending_files: Vec<PathBuf>,
    inbox_target_agent: String,
    inbox_caption: String,
    inbox_preset: UploadPreset,
    inbox_send_to_chat: bool,
    inbox_auto_enter: bool,
    upload_jobs: Vec<UploadJob>,

    outbox_root: String,
    outbox_rel_path: String,
    outbox_entries: Vec<OutboxEntry>,
    outbox_show_hidden: bool,
    outbox_search: String,
    outbox_loading: bool,
    outbox_loaded_once: bool,
    download_dir: PathBuf,
    download_jobs: Vec<DownloadJob>,
    preview_modal: Option<ActivePreview>,

    butler_store: Option<ButlerStore>,
    butler_todos: Vec<ButlerTodoItem>,
    butler_stats: ButlerGamificationStats,
    butler_briefing: crate::butler::ButlerDailyBriefingSettings,
    butler_last_sync_ms: i64,
    butler_syncing: bool,
    butler_filter: ButlerTodoFilter,
    butler_new_title: String,
    butler_new_notes: String,
    butler_new_priority: TodoPriority,
    butler_new_due_preset: usize,
    butler_new_agent: String,
    butler_last_reminder_check_ms: f64,

    prefs: DesktopPrefs,
    audio: AudioEngine,
    tray: TrayController,
    notif_guard: NotificationGuard,
    window_focused: bool,
    prev_session_statuses: HashMap<String, AgentStatus>,
    was_near_interactable: bool,
    last_footstep_ms: f64,
    prev_panel: Option<Tab>,
    skip_terminal_paste_frame: bool,
}

fn local_day_seconds() -> f32 {
    let now_local = chrono::Local::now();
    (now_local.hour() * 3600 + now_local.minute() * 60 + now_local.second()) as f32
}

impl YggApp {
    pub fn new(cc: &eframe::CreationContext<'_>) -> Self {
        theme::install_growtopia_theme(&cc.egui_ctx);

        let world = RealmWorld::build(5);
        let ambient_animals = crate::world::build_ambient_animals_for_time(&world, local_day_seconds());
        let body = Body::new(world.spawn_x, world.spawn_y);
        let store = ConfigStore::default_store();
        let mut prefs = store.load_prefs();
        let audio = AudioEngine::new(prefs.sfx_muted, prefs.sfx_volume);
        let tray = TrayController::new(&cc.egui_ctx);
        let profiles = store.load_profiles();
        let selected_profile = prefs
            .last_profile_id
            .as_deref()
            .and_then(|id| profiles.iter().position(|p| p.id == id))
            .unwrap_or(0);
        let active_profile = &profiles[selected_profile];
        let saved_secret = config::load_secret(&active_profile.id).unwrap_or_default();
        let remember_secret = !saved_secret.is_empty();

        // Daftarkan identitas AUMID Windows + buat shortcut Desktop berikon resmi bila belum ada / exe pindah.
        let current_exe = windows_shell::current_exe_string();
        let need_desktop_shortcut = !prefs.desktop_shortcut_created
            || prefs.last_exe_path.as_deref() != current_exe.as_deref();
        if let Ok(Some(_)) = windows_shell::register_app_identity_and_shortcuts(need_desktop_shortcut) {
            prefs.desktop_shortcut_created = true;
            prefs.last_exe_path = current_exe;
            let _ = store.save_prefs(&prefs);
        }

        clipboard_img::cleanup_old_clipboard_screenshots();
        let ssh = SshClient::new(cc.egui_ctx.clone(), store.clone());
        let mut init_toast: Option<(String, bool, f64)> = None;

        // Sambung SSH otomatis saat aplikasi dibuka bila profil sudah valid & kredensial siap.
        if prefs.auto_connect_ssh && active_profile.validate().is_ok() {
            let creds_ready = match &active_profile.auth_mode {
                SshAuthMode::PrivateKey { key_path } => {
                    config::expand_tilde_path(key_path).exists()
                }
                SshAuthMode::Password => !saved_secret.is_empty(),
            };
            if creds_ready {
                ssh.send(SshCmd::Connect {
                    profile: active_profile.clone(),
                    secret: if saved_secret.is_empty() {
                        None
                    } else {
                        Some(saved_secret.clone())
                    },
                    replace_host_key: false,
                });
            }
        }

        let (
            butler_store,
            butler_todos,
            butler_stats,
            butler_briefing,
            butler_last_sync_ms,
            butler_err,
        ) = match ButlerStore::open_default() {
            Ok(bstore) => {
                let (items, stats, briefing, sync_ms) = bstore.load_all();
                (Some(bstore), items, stats, briefing, sync_ms, None)
            }
            Err(err) => (
                None,
                Vec::new(),
                ButlerGamificationStats::default(),
                crate::butler::ButlerDailyBriefingSettings::default(),
                0,
                Some((err, true, 6000.0)),
            ),
        };
        if butler_err.is_some() {
            init_toast = butler_err;
        }

        Self {
            assets: WorldAssets::load(&cc.egui_ctx),
            world,
            ambient_animals,
            living_interaction: crate::world::LivingWorldInteraction::default(),
            player_idle_sec: 0.0,
            player_anim_override: None,
            body,
            tuning: Tuning::default(),
            accumulator: 0.0,
            elapsed_ms: 0.0,
            jump_latch: false,
            cam: None,
            panel: None,
            fps: 60.0,
            store,
            profiles,
            selected_profile,
            secret_input: saved_secret,
            remember_secret,
            ssh,
            conn_state: ConnectionState::Disconnected,
            sessions: Vec::new(),
            terminal: None,
            attached_session: None,
            terminal_focused: true,
            last_split_active: false,
            tofu_prompt: None,
            host_mismatch: None,
            new_session_name: String::new(),
            new_session_workdir: "~".into(),
            new_session_skin: "sloth_bot".into(),
            toast: init_toast,
            menu_open: false,
            modal_bot_session: None,
            butler_bubble_dragging: false,
            butler_bubble_drag_dx: 0.0,
            kill_confirm_session: None,
            create_session_modal: false,
            roster_modal: false,
            quick_reply_draft: String::new(),
            prev_zone: None,
            zone_banner: None,
            inbox_pending_files: Vec::new(),
            inbox_target_agent: String::new(),
            inbox_caption: String::new(),
            inbox_preset: UploadPreset::PlainPath,
            inbox_send_to_chat: true,
            inbox_auto_enter: true,
            upload_jobs: Vec::new(),
            outbox_root: String::new(),
            outbox_rel_path: String::new(),
            outbox_entries: Vec::new(),
            outbox_show_hidden: false,
            outbox_search: String::new(),
            outbox_loading: false,
            outbox_loaded_once: false,
            download_dir: default_download_dir(),
            download_jobs: Vec::new(),
            preview_modal: None,
            butler_store,
            butler_todos,
            butler_stats,
            butler_briefing,
            butler_last_sync_ms,
            butler_syncing: false,
            butler_filter: ButlerTodoFilter::Pending,
            butler_new_title: String::new(),
            butler_new_notes: String::new(),
            butler_new_priority: TodoPriority::Normal,
            butler_new_due_preset: 0,
            butler_new_agent: String::new(),
            butler_last_reminder_check_ms: 0.0,
            prefs,
            audio,
            tray,
            notif_guard: NotificationGuard::default(),
            window_focused: true,
            prev_session_statuses: HashMap::new(),
            was_near_interactable: false,
            last_footstep_ms: 0.0,
            prev_panel: None,
            skip_terminal_paste_frame: false,
        }
    }

    fn save_desktop_prefs(&mut self) {
        if let Err(e) = self.store.save_prefs(&self.prefs) {
            self.set_toast(e, true);
        }
    }

    fn set_ratatoskr_bubble_hidden(&mut self, hidden: bool) {
        if self.prefs.ratatoskr_bubble_hidden != hidden {
            self.prefs.ratatoskr_bubble_hidden = hidden;
            self.save_desktop_prefs();
        }
    }

    fn toggle_mute(&mut self) {
        let next_muted = !self.prefs.sfx_muted;
        if next_muted {
            self.audio.play(SfxKind::ToggleOff);
            self.audio.set_muted(true);
            self.set_toast("Audio SFX dibisukan.", false);
        } else {
            self.audio.set_muted(false);
            self.audio.play(SfxKind::ToggleOn);
            self.set_toast("Audio SFX diaktifkan.", false);
        }
        self.prefs.sfx_muted = next_muted;
        self.save_desktop_prefs();
    }

    fn current_profile(&self) -> &SshProfile {
        &self.profiles[self.selected_profile.min(self.profiles.len() - 1)]
    }

    fn save_current_ssh_profile(&mut self) {
        let id = self.current_profile().id.clone();
        self.prefs.last_profile_id = Some(id.clone());
        self.save_desktop_prefs();
        if self.remember_secret {
            let _ = config::store_secret(&id, &self.secret_input);
        } else {
            config::delete_secret(&id);
        }
        match self.store.save_profiles(&self.profiles) {
            Ok(()) => self.set_toast("Profil SSH disimpan.", false),
            Err(e) => self.set_toast(e, true),
        }
    }

    fn skin_for_session<'a>(&'a self, session_name: &str, booth_idx: usize) -> &'a str {
        self.prefs
            .session_skins
            .get(session_name)
            .map(String::as_str)
            .filter(|id| SELECTABLE_BOT_SKINS.iter().any(|(k, _)| k == id))
            .unwrap_or_else(|| BOT_IDS[booth_idx % BOT_IDS.len()])
    }

    fn draw_character_portrait(&self, ui: &mut egui::Ui, skin_id: &str, px_size: f32) {
        let (rect, _) = ui.allocate_exact_size(vec2(px_size, px_size), Sense::hover());
        ui.painter().rect_filled(rect, 4.0, theme::OUTLINE);
        ui.painter().rect_stroke(
            rect,
            4.0,
            Stroke::new(1.0, theme::PANEL_HIGHLIGHT),
            StrokeKind::Inside,
        );
        if let Ok(assets) = &self.assets
            && let Some(char_atlas) = assets.characters.get(skin_id)
            && let Some(icon) = &char_atlas.icon
        {
            ui.painter().image(
                icon.tex.id(),
                rect.shrink(2.0),
                Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)),
                Color32::WHITE,
            );
        }
    }

    fn draw_skin_picker(&self, ui: &mut egui::Ui, selected: &mut String) -> bool {
        let mut changed = false;
        ui.horizontal_wrapped(|ui| {
            for (id, label) in SELECTABLE_BOT_SKINS {
                let is_sel = selected == id;
                let (rect, resp) = ui.allocate_exact_size(vec2(86.0, 58.0), Sense::click());
                if ui.is_rect_visible(rect) {
                    let hovered = resp.hovered();
                    let bg = if is_sel { theme::SLOT_BG } else { theme::PANEL_BEVEL };
                    let border = if is_sel {
                        theme::GOLD_BORDER
                    } else if hovered {
                        theme::GOLD_TRIM
                    } else {
                        theme::PANEL_HIGHLIGHT
                    };
                    let painter = ui.painter();
                    painter.rect_filled(rect, 4.0, bg);
                    painter.rect_stroke(
                        rect,
                        4.0,
                        Stroke::new(if is_sel { 1.5 } else { 1.0 }, border),
                        StrokeKind::Inside,
                    );
                    if let Ok(assets) = &self.assets
                        && let Some(char_atlas) = assets.characters.get(id)
                        && let Some(icon) = &char_atlas.icon
                    {
                        let img_rect = Rect::from_center_size(
                            pos2(rect.center().x, rect.min.y + 20.0),
                            vec2(30.0, 30.0),
                        );
                        painter.image(
                            icon.tex.id(),
                            img_rect,
                            Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)),
                            Color32::WHITE,
                        );
                    }
                    let fg = if is_sel {
                        theme::GOLD_TRIM
                    } else {
                        theme::TEXT_PRIMARY
                    };
                    let galley = painter.layout_no_wrap(label.to_owned(), theme::pixel_font(12.0), fg);
                    painter.galley(
                        pos2(
                            (rect.center().x - galley.size().x * 0.5).round(),
                            (rect.max.y - 18.0).round(),
                        ),
                        galley,
                        fg,
                    );
                }
                if resp.clicked() {
                    *selected = id.to_owned();
                    changed = true;
                }
            }
        });
        changed
    }

    fn current_profile_mut(&mut self) -> &mut SshProfile {
        let idx = self.selected_profile.min(self.profiles.len() - 1);
        &mut self.profiles[idx]
    }

    fn has_configured_profile(&self) -> bool {
        self.current_profile().validate().is_ok()
    }

    fn is_connected(&self) -> bool {
        matches!(self.conn_state, ConnectionState::Connected { .. })
    }

    fn player_display_name(&self) -> String {
        match &self.conn_state {
            ConnectionState::Connected { username, .. } if !username.trim().is_empty() => {
                username.clone()
            }
            _ => {
                let u = self.current_profile().username.trim();
                if u.is_empty() { "ygg".into() } else { u.to_owned() }
            }
        }
    }

    fn near(&self, x: f32, y: f32) -> bool {
        (self.body.x - x).abs() <= PROXIMITY_RADIUS_PX && (self.body.y - y).abs() <= 40.0
    }

    fn near_door_booth(&self) -> Option<usize> {
        self.world
            .booths
            .iter()
            .position(|b| self.near(b.door_x, b.door_y))
    }

    fn near_bot_booth(&self) -> Option<usize> {
        self.world
            .booths
            .iter()
            .position(|b| self.near(b.x, b.y) || self.near(b.door_x, b.door_y))
    }

    fn set_toast(&mut self, msg: impl Into<String>, is_error: bool) {
        self.toast = Some((msg.into(), is_error, self.elapsed_ms + 5000.0));
    }

    fn respawn_to_home(&mut self) {
        self.body.x = self.world.spawn_x;
        self.body.y = self.world.spawn_y;
        self.body.vx = 0.0;
        self.body.vy = 0.0;
        self.cam = None;
        self.audio.play(SfxKind::Interact);
        self.set_toast("Teleport kembali ke White Door (Bumi).", false);
    }

    fn attach_pty_to(&mut self, session_name: Option<String>) {
        self.audio.play(SfxKind::DoorEnter);
        self.modal_bot_session = None;
        self.roster_modal = false;
        self.menu_open = false;
        self.ssh.send(SshCmd::AttachPty {
            session_name,
            cols: 100,
            rows: 30,
        });
    }

    fn send_quick_reply(&mut self, session_name: String, text: String, press_enter: bool) {
        self.audio.play(SfxKind::Send);
        self.ssh.send(SshCmd::QuickReply {
            session_name,
            text,
            press_enter,
        });
    }

    fn open_inbox_for(&mut self, target_agent: Option<String>) {
        if let Some(agent) = target_agent.filter(|s| !s.trim().is_empty()) {
            self.inbox_target_agent = agent;
        } else if self.inbox_target_agent.trim().is_empty()
            && let Some(first) = self.sessions.first()
        {
            self.inbox_target_agent = first.session_name.clone();
        }
        self.panel = Some(Tab::Inbox);
    }

    fn open_outbox_panel(&mut self) {
        self.panel = Some(Tab::Outbox);
        if self.is_connected() {
            self.trigger_outbox_browse(self.outbox_rel_path.clone());
        }
    }

    fn connect_current(&mut self, replace_host_key: bool) {
        let profile = self.current_profile().clone();
        self.prefs.last_profile_id = Some(profile.id.clone());
        self.save_desktop_prefs();
        if let Err(err) = self.store.save_profiles(&self.profiles) {
            self.set_toast(err, true);
        }
        if self.remember_secret {
            let _ = config::store_secret(&profile.id, &self.secret_input);
        } else {
            config::delete_secret(&profile.id);
        }
        let secret = if self.secret_input.is_empty() {
            config::load_secret(&profile.id)
        } else {
            Some(self.secret_input.clone())
        };
        self.ssh.send(SshCmd::Connect {
            profile,
            secret,
            replace_host_key,
        });
    }

    fn queue_inbox_files(&mut self, paths: Vec<PathBuf>) {
        let mut added = 0usize;
        for path in paths {
            if self.inbox_pending_files.len() >= inbox::MAX_BATCH_FILES {
                self.set_toast(
                    format!(
                        "Maksimal {} file dalam satu antrean batch.",
                        inbox::MAX_BATCH_FILES
                    ),
                    true,
                );
                break;
            }
            if !self.inbox_pending_files.contains(&path) {
                self.inbox_pending_files.push(path);
                added += 1;
            }
        }
        if added > 0 {
            let preferred = self.attached_session.clone().or_else(|| {
                self.near_bot_booth()
                    .and_then(|idx| self.sessions.get(idx))
                    .map(|s| s.session_name.clone())
            });
            self.open_inbox_for(preferred);
        }
    }

    fn queue_clipboard_png_to_inbox(&mut self, path: PathBuf) {
        self.queue_inbox_files(vec![path]);
        self.audio.play(SfxKind::ToggleOn);
        self.set_toast(
            "Screenshot clipboard masuk antrean Inbox. Pilih agen lalu klik Unggah!",
            false,
        );
    }

    fn paste_clipboard_screenshot_to_inbox(&mut self, warn_if_empty: bool) -> bool {
        match clipboard_img::try_save_clipboard_image() {
            Ok(Some(path)) => {
                self.queue_clipboard_png_to_inbox(path);
                true
            }
            Ok(None) => {
                if warn_if_empty {
                    self.set_toast(
                        "Clipboard kosong atau tidak berisi gambar (ambil SS dengan Win+Shift+S dulu).",
                        false,
                    );
                }
                false
            }
            Err(e) => {
                self.set_toast(e, true);
                false
            }
        }
    }

    fn trigger_outbox_browse(&mut self, rel_path: String) {
        if !self.is_connected() {
            return;
        }
        self.outbox_loading = true;
        self.outbox_loaded_once = true;
        self.ssh.send(SshCmd::BrowseOutbox {
            rel_path,
            show_hidden: self.outbox_show_hidden,
        });
    }

    fn persist_butler_item(&mut self, item: &ButlerTodoItem) {
        if let Some(store) = &self.butler_store
            && let Err(e) = store.upsert_item(item)
        {
            self.set_toast(e, true);
        }
    }

    fn persist_butler_stats(&mut self) {
        if let Some(store) = &self.butler_store
            && let Err(e) = store.save_stats(&self.butler_stats)
        {
            self.set_toast(e, true);
        }
    }

    fn local_butler_bundle(&self, now_ms: i64) -> ButlerBackupBundle {
        ButlerBackupBundle {
            schema_version: butler::CURRENT_SCHEMA_VERSION,
            exported_at_epoch_ms: now_ms,
            items: self.butler_todos.clone(),
            stats: self.butler_stats.clone(),
            briefing_settings: self.butler_briefing.clone(),
        }
    }

    fn trigger_butler_sync(&mut self) {
        if !self.is_connected() {
            self.set_toast(
                "Hubungkan SSH dulu untuk sinkronisasi ~/roxterm-butler/.",
                true,
            );
            return;
        }
        if self.butler_syncing {
            return;
        }
        self.butler_syncing = true;
        let bundle = self.local_butler_bundle(butler::now_epoch_ms());
        self.ssh.send(SshCmd::SyncButler { local_bundle: bundle });
    }

    fn toggle_butler_complete(&mut self, id: &str) {
        let now_ms = butler::now_epoch_ms();
        let Some(pos) = self.butler_todos.iter().position(|t| t.id == id) else {
            return;
        };
        let mut updated_item = self.butler_todos[pos].clone();
        let toast_msg = if !updated_item.completed {
            updated_item.completed = true;
            updated_item.completed_at_epoch_ms = Some(now_ms);
            updated_item.task_status = ButlerTaskStatus::Done;
            updated_item.queue_position = None;
            updated_item.agent_observed_working = false;
            updated_item.updated_at_epoch_ms = now_ms;
            if !updated_item.reward_claimed {
                let (next_stats, grant) = butler::apply_completion_reward(
                    &self.butler_stats,
                    &updated_item,
                    now_ms,
                    butler::local_date_from_ms(now_ms),
                );
                updated_item.reward_claimed = true;
                self.butler_stats = next_stats;
                let lvl_note = if grant.leveled_up {
                    format!(
                        " · NAIK LEVEL {} ({})!",
                        grant.new_level, grant.new_rank_title
                    )
                } else {
                    String::new()
                };
                format!(
                    "+{} XP, +{} Gems (Streak {}h){}",
                    grant.xp_gained, grant.gems_gained, grant.streak_days, lvl_note
                )
            } else {
                "Tugas ditandai selesai.".into()
            }
        } else {
            updated_item.completed = false;
            updated_item.completed_at_epoch_ms = None;
            updated_item.task_status = ButlerTaskStatus::Todo;
            updated_item.queue_position = None;
            updated_item.agent_observed_working = false;
            updated_item.updated_at_epoch_ms = now_ms;
            "Tugas dibuka kembali.".into()
        };
        self.butler_todos[pos] = updated_item.clone();
        self.persist_butler_item(&updated_item);
        self.persist_butler_stats();
        if updated_item.completed {
            self.audio.play(SfxKind::AgentDone);
        } else {
            self.audio.play(SfxKind::ToggleOff);
        }
        self.set_toast(toast_msg, false);
    }

    fn dispatch_or_queue_butler_item(&mut self, id: &str) {
        let now_ms = butler::now_epoch_ms();
        let Some(pos) = self.butler_todos.iter().position(|t| t.id == id) else {
            return;
        };
        let Some(agent) = self.butler_todos[pos].linked_agent.clone() else {
            self.set_toast("Tugas ini belum terikat ke sesi agen tmux.", true);
            return;
        };
        if butler::orchestrator::is_agent_busy(&self.butler_todos, &self.sessions, &agent, id) {
            let qpos = butler::orchestrator::next_queue_position(&self.butler_todos, &agent);
            let item = &mut self.butler_todos[pos];
            item.task_status = ButlerTaskStatus::Queued;
            item.queue_position = Some(qpos);
            item.agent_observed_working = false;
            item.updated_at_epoch_ms = now_ms;
            let saved = item.clone();
            self.persist_butler_item(&saved);
            self.set_toast(
                format!("@{agent} sedang sibuk — tugas masuk antrean #{qpos}."),
                false,
            );
            return;
        }
        if !self.is_connected() {
            self.set_toast("Hubungkan SSH dulu untuk mengirim tugas ke agen.", true);
            return;
        }
        let payload = butler::resolve_agent_prompt(&self.butler_todos[pos]);
        let item = &mut self.butler_todos[pos];
        item.task_status = ButlerTaskStatus::InProgress;
        item.queue_position = None;
        item.dispatched_at_epoch_ms = Some(now_ms);
        item.agent_observed_working = false;
        item.updated_at_epoch_ms = now_ms;
        let saved = item.clone();
        self.persist_butler_item(&saved);
        self.ssh.send(SshCmd::DispatchButlerTask {
            item_id: id.to_owned(),
            session_name: agent.clone(),
            payload,
        });
        self.set_toast(format!("Mengirim tugas ke @{agent}..."), false);
    }

    fn check_butler_reminders(&mut self) {
        if self.elapsed_ms - self.butler_last_reminder_check_ms < 10_000.0 {
            return;
        }
        self.butler_last_reminder_check_ms = self.elapsed_ms;
        let now_ms = butler::now_epoch_ms();
        let mut fired_titles = Vec::new();
        let mut changed = Vec::new();
        for item in &mut self.butler_todos {
            if butler::needs_reminder(item, now_ms) {
                item.last_notified_due_at_ms = item.due_at_epoch_ms;
                item.updated_at_epoch_ms = now_ms;
                fired_titles.push(item.title.clone());
                changed.push(item.clone());
            }
        }
        for item in changed {
            self.persist_butler_item(&item);
        }
        if fired_titles.is_empty() {
            return;
        }
        let body = if fired_titles.len() == 1 {
            fired_titles[0].clone()
        } else {
            format!("{} tugas jatuh tempo!", fired_titles.len())
        };
        self.audio.play(SfxKind::AlertApproval);
        if self.notif_guard.can_notify_global(
            "butler",
            NotifyKind::ButlerReminder,
            self.window_focused,
            self.elapsed_ms,
        ) {
            tray::send_notification(
                self.prefs.desktop_notifications,
                "Pengingat Butler",
                &body,
            );
        }
        self.set_toast(format!("Pengingat Butler: {body}"), true);
    }

    fn drain_ssh_events(&mut self, ctx: &egui::Context) {
        while let Some(ev) = self.ssh.try_recv() {
            match ev {
                SshEvent::StateChanged(st) => {
                    match (&self.conn_state, &st) {
                        (prev, ConnectionState::Connected { host, port, .. })
                            if !matches!(prev, ConnectionState::Connected { .. }) =>
                        {
                            self.audio.play(SfxKind::Connected);
                            if self.notif_guard.can_notify_global(
                                "ssh",
                                NotifyKind::Connection,
                                self.window_focused,
                                self.elapsed_ms,
                            ) {
                                tray::send_notification(
                                    self.prefs.desktop_notifications,
                                    "SSH Terhubung",
                                    &format!("Terhubung ke {host}:{port}"),
                                );
                            }
                        }
                        (_, ConnectionState::Reconnecting { attempt: 1, .. }) => {
                            self.audio.play(SfxKind::Reconnecting);
                        }
                        (
                            ConnectionState::Connected { .. } | ConnectionState::Reconnecting { .. },
                            ConnectionState::Disconnected,
                        ) => {
                            self.audio.play(SfxKind::Disconnected);
                        }
                        (_, ConnectionState::Failed(reason)) => {
                            self.audio.play(SfxKind::AlertError);
                            if self.notif_guard.can_notify_global(
                                "ssh",
                                NotifyKind::Connection,
                                self.window_focused,
                                self.elapsed_ms,
                            ) {
                                tray::send_notification(
                                    self.prefs.desktop_notifications,
                                    "Koneksi SSH Gagal",
                                    reason,
                                );
                            }
                        }
                        _ => {}
                    }
                    if !matches!(st, ConnectionState::Connected { .. }) {
                        self.outbox_loaded_once = false;
                        self.outbox_loading = false;
                        self.butler_syncing = false;
                        self.prev_session_statuses.clear();
                        self.notif_guard.clear_sessions();
                        self.attached_session = None;
                    }
                    self.conn_state = st;
                }
                SshEvent::HostKeyPrompt(pin) => self.tofu_prompt = Some(pin),
                SshEvent::HostKeyMismatch(info) => self.host_mismatch = Some(info),
                SshEvent::SessionsUpdated(list) => {
                    if list.len() > self.world.booths.len() {
                        self.world = RealmWorld::build(list.len());
                        self.living_interaction.clear(&mut self.ambient_animals);
                        self.ambient_animals =
                            crate::world::build_ambient_animals_for_time(&self.world, local_day_seconds());
                        self.body.x = self.body.x.clamp(16.0, self.world.map.world_w() - 16.0);
                        self.body.y = self.body.y.clamp(32.0, self.world.map.world_h());
                    }
                    if self.inbox_target_agent.trim().is_empty()
                        && let Some(first) = list.first()
                    {
                        self.inbox_target_agent = first.session_name.clone();
                    }
                    if self.butler_new_agent.trim().is_empty()
                        && let Some(first) = list.first()
                    {
                        self.butler_new_agent = first.session_name.clone();
                    }
                    let tick = butler::orchestrator::reconcile_with_sessions(
                        &mut self.butler_todos,
                        &list,
                        butler::now_epoch_ms(),
                    );
                    let mut dirty = Vec::new();
                    for id in &tick.changed_ids {
                        if let Some(it) = self.butler_todos.iter().find(|t| &t.id == id) {
                            dirty.push(it.clone());
                        }
                    }
                    for it in dirty {
                        self.persist_butler_item(&it);
                    }
                    for (msg, is_err) in tick.toasts {
                        self.set_toast(msg, is_err);
                    }
                    for disp in tick.auto_dispatches {
                        self.ssh.send(SshCmd::DispatchButlerTask {
                            item_id: disp.item_id,
                            session_name: disp.session_name,
                            payload: disp.payload,
                        });
                    }

                    let had_prev = !self.prev_session_statuses.is_empty();
                    for s in &list {
                        self.notif_guard
                            .observe_session_status(&s.session_name, s.status, self.elapsed_ms);
                        if !had_prev {
                            continue;
                        }
                        let prev = self.prev_session_statuses.get(&s.session_name).copied();
                        if s.status == AgentStatus::WaitingApproval
                            && prev != Some(AgentStatus::WaitingApproval)
                        {
                            self.audio.play(SfxKind::AlertApproval);
                            if self.notif_guard.can_notify_session_event(
                                &s.session_name,
                                NotifyKind::WaitingApproval,
                                self.attached_session.as_deref(),
                                self.window_focused,
                                self.elapsed_ms,
                            ) {
                                tray::send_notification(
                                    self.prefs.desktop_notifications,
                                    &format!("@{} butuh persetujuan", s.session_name),
                                    &s.last_line_snippet,
                                );
                            }
                        } else if s.status == AgentStatus::Error
                            && prev != Some(AgentStatus::Error)
                        {
                            self.audio.play(SfxKind::AlertError);
                            if self.notif_guard.can_notify_session_event(
                                &s.session_name,
                                NotifyKind::Error,
                                self.attached_session.as_deref(),
                                self.window_focused,
                                self.elapsed_ms,
                            ) {
                                tray::send_notification(
                                    self.prefs.desktop_notifications,
                                    &format!("@{} mengalami error", s.session_name),
                                    &s.last_line_snippet,
                                );
                            }
                        } else if s.status == AgentStatus::Idle
                            && prev == Some(AgentStatus::Working)
                        {
                            self.audio.play(SfxKind::AgentDone);
                            if self.notif_guard.can_notify_session_event(
                                &s.session_name,
                                NotifyKind::Done,
                                self.attached_session.as_deref(),
                                self.window_focused,
                                self.elapsed_ms,
                            ) {
                                tray::send_notification(
                                    self.prefs.desktop_notifications,
                                    &format!("@{} selesai bertugas", s.session_name),
                                    &s.last_line_snippet,
                                );
                            }
                        }
                    }
                    self.prev_session_statuses =
                        list.iter().map(|s| (s.session_name.clone(), s.status)).collect();
                    self.sessions = list;
                }
                SshEvent::PtyOpened { title, session_name } => {
                    self.attached_session = session_name.clone();
                    if let Some(name) = session_name {
                        self.inbox_target_agent = name;
                    }
                    self.terminal = Some(TerminalView::new(
                        title,
                        self.attached_session.clone(),
                        100,
                        30,
                        self.prefs.terminal_font_size,
                        self.prefs.terminal_header_hidden,
                        self.prefs.terminal_extra_keys_visible,
                    ));
                    self.terminal_focused = true;
                    self.panel = None;
                    self.menu_open = false;
                }
                SshEvent::PtyOutput(bytes) => {
                    if let Some(term) = &mut self.terminal {
                        term.feed(&bytes);
                    }
                }
                SshEvent::PtyClosed { reason } => {
                    self.terminal = None;
                    self.attached_session = None;
                    self.set_toast(reason, false);
                }
                SshEvent::Toast { message, is_error } => {
                    self.outbox_loading = false;
                    self.set_toast(message, is_error);
                }
                SshEvent::UploadUpdate(job) => {
                    let prev_terminal = self.upload_jobs.iter().find(|j| j.id == job.id).is_some_and(
                        |j| matches!(j.status, UploadJobStatus::Done | UploadJobStatus::Failed),
                    );
                    if !prev_terminal {
                        match job.status {
                            UploadJobStatus::Done => {
                                self.audio.play(SfxKind::AgentDone);
                                if self.notif_guard.can_notify_global(
                                    "upload_done",
                                    NotifyKind::Transfer,
                                    self.window_focused,
                                    self.elapsed_ms,
                                ) {
                                    tray::send_notification(
                                        self.prefs.desktop_notifications,
                                        "Upload Inbox selesai",
                                        &job.display_name,
                                    );
                                }
                            }
                            UploadJobStatus::Failed => {
                                self.audio.play(SfxKind::AlertError);
                                if self.notif_guard.can_notify_global(
                                    "upload_err",
                                    NotifyKind::Transfer,
                                    self.window_focused,
                                    self.elapsed_ms,
                                ) {
                                    tray::send_notification(
                                        self.prefs.desktop_notifications,
                                        "Upload Inbox gagal",
                                        &format!("{}: {}", job.display_name, job.note),
                                    );
                                }
                            }
                            _ => {}
                        }
                    }
                    if let Some(pos) = self.upload_jobs.iter().position(|j| j.id == job.id) {
                        self.upload_jobs[pos] = job;
                    } else {
                        self.upload_jobs.insert(0, job);
                        self.upload_jobs.truncate(30);
                    }
                }
                SshEvent::OutboxListed {
                    root_real,
                    rel_path,
                    entries,
                } => {
                    self.outbox_loading = false;
                    self.outbox_root = root_real;
                    self.outbox_rel_path = rel_path;
                    self.outbox_entries = entries;
                }
                SshEvent::DownloadUpdate(job) => {
                    let prev_terminal = self.download_jobs.iter().find(|j| j.id == job.id).is_some_and(
                        |j| matches!(j.status, DownloadJobStatus::Done | DownloadJobStatus::Failed),
                    );
                    if !prev_terminal {
                        match job.status {
                            DownloadJobStatus::Done => {
                                self.audio.play(SfxKind::AgentDone);
                                if self.notif_guard.can_notify_global(
                                    "download_done",
                                    NotifyKind::Transfer,
                                    self.window_focused,
                                    self.elapsed_ms,
                                ) {
                                    tray::send_notification(
                                        self.prefs.desktop_notifications,
                                        "Unduhan Outbox selesai",
                                        &job.display_name,
                                    );
                                }
                            }
                            DownloadJobStatus::Failed => {
                                self.audio.play(SfxKind::AlertError);
                                if self.notif_guard.can_notify_global(
                                    "download_err",
                                    NotifyKind::Transfer,
                                    self.window_focused,
                                    self.elapsed_ms,
                                ) {
                                    tray::send_notification(
                                        self.prefs.desktop_notifications,
                                        "Unduhan Outbox gagal",
                                        &format!("{}: {}", job.display_name, job.note),
                                    );
                                }
                            }
                            _ => {}
                        }
                    }
                    if let Some(pos) = self.download_jobs.iter().position(|j| j.id == job.id) {
                        self.download_jobs[pos] = job;
                    } else {
                        self.download_jobs.insert(0, job);
                        self.download_jobs.truncate(30);
                    }
                }
                SshEvent::OutboxPreviewReady(prev) => match prev {
                    OutboxPreview::Text {
                        title,
                        content,
                        truncated,
                    } => {
                        self.preview_modal = Some(ActivePreview::Text {
                            title,
                            content,
                            truncated,
                        });
                    }
                    OutboxPreview::Image {
                        title,
                        width,
                        height,
                        rgba,
                    } => {
                        let img = ColorImage::from_rgba_unmultiplied([width, height], &rgba);
                        let tex = ctx.load_texture(
                            format!("outbox_preview_{title}"),
                            img,
                            TextureOptions::LINEAR,
                        );
                        self.preview_modal = Some(ActivePreview::Image {
                            title,
                            width,
                            height,
                            tex,
                        });
                    }
                },
                SshEvent::ButlerDispatched {
                    item_id,
                    session_name,
                    error,
                } => {
                    if let Some(err) = error {
                        if let Some(idx) = self.butler_todos.iter().position(|t| t.id == item_id)
                            && self.butler_todos[idx].task_status == ButlerTaskStatus::InProgress
                        {
                            self.butler_todos[idx].task_status = ButlerTaskStatus::Todo;
                            self.butler_todos[idx].updated_at_epoch_ms = butler::now_epoch_ms();
                            let saved = self.butler_todos[idx].clone();
                            self.persist_butler_item(&saved);
                        }
                        self.audio.play(SfxKind::AlertError);
                        self.set_toast(err, true);
                    } else {
                        self.audio.play(SfxKind::Send);
                        self.set_toast(
                            format!("Instruksi Butler terkirim ke @{session_name}."),
                            false,
                        );
                    }
                }
                SshEvent::ButlerSynced {
                    merged_bundle,
                    merged_from_server,
                    pushed_total,
                    synced_at_ms,
                } => {
                    self.butler_syncing = false;
                    self.butler_todos = merged_bundle.items;
                    self.butler_stats = merged_bundle.stats;
                    self.butler_briefing = merged_bundle.briefing_settings;
                    self.butler_last_sync_ms = synced_at_ms;
                    if let Some(store) = &mut self.butler_store {
                        if let Err(e) = store.replace_all(
                            &self.butler_todos,
                            &self.butler_stats,
                            &self.butler_briefing,
                        ) {
                            self.set_toast(e, true);
                            continue;
                        }
                        if let Err(e) = store.set_last_sync(synced_at_ms) {
                            self.set_toast(e, true);
                        }
                    }
                    self.audio.play(SfxKind::Connected);
                    self.set_toast(
                        format!(
                            "Sync Butler sukses ({merged_from_server} dari server, {pushed_total} total)."
                        ),
                        false,
                    );
                }
            }
        }
    }

    fn trigger_world_interact(&mut self) {
        if self.near(self.world.butler_x, self.world.spawn_y) {
            self.audio.play(SfxKind::Interact);
            self.panel = Some(Tab::Butler);
        } else if let Some(idx) = self.near_door_booth() {
            if self.is_connected() {
                if let Some(s) = self.sessions.get(idx).cloned() {
                    self.attach_pty_to(Some(s.session_name));
                } else {
                    self.audio.play(SfxKind::Interact);
                    self.create_session_modal = true;
                }
            } else {
                self.audio.play(SfxKind::Interact);
                self.panel = Some(Tab::Ssh);
            }
        } else if let Some(idx) = self.near_bot_booth() {
            if self.is_connected() {
                if let Some(s) = self.sessions.get(idx) {
                    self.audio.play(SfxKind::Interact);
                    self.modal_bot_session = Some(s.session_name.clone());
                    self.kill_confirm_session = None;
                } else {
                    self.audio.play(SfxKind::Interact);
                    self.create_session_modal = true;
                }
            } else {
                self.audio.play(SfxKind::Interact);
                self.panel = Some(Tab::Ssh);
            }
        } else if self.near(self.world.spawn_x, self.world.spawn_y) {
            self.audio.play(SfxKind::Interact);
            self.open_inbox_for(None);
        }
    }

    fn simulate(&mut self, ctx: &egui::Context) {
        while let Some(cmd) = self.tray.poll_command() {
            match cmd {
                TrayCommand::ShowWindow => {
                    ctx.send_viewport_cmd(ViewportCommand::Minimized(false));
                    ctx.send_viewport_cmd(ViewportCommand::Focus);
                }
                TrayCommand::ToggleMute => self.toggle_mute(),
                TrayCommand::Quit => ctx.send_viewport_cmd(ViewportCommand::Close),
            }
        }

        self.window_focused = ctx.input(|i| i.viewport().focused.unwrap_or(i.focused));

        let dt = ctx.input(|i| i.stable_dt).min(0.1);
        self.elapsed_ms += dt as f64 * 1000.0;
        if dt > 0.0 {
            self.fps = self.fps * 0.95 + (1.0 / dt) * 0.05;
        }
        if let Some((_, _, exp)) = &self.toast
            && self.elapsed_ms >= *exp
        {
            self.toast = None;
        }
        if let Some((_, exp)) = &self.zone_banner
            && self.elapsed_ms >= *exp
        {
            self.zone_banner = None;
        }

        self.drain_ssh_events(ctx);
        self.check_butler_reminders();

        self.skip_terminal_paste_frame = false;

        // Tangkap screenshot dari Ctrl+V (Win+Shift+S -> Event::PasteImage atau arboard fallback)
        let pasted_images: Vec<std::sync::Arc<egui::ColorImage>> = ctx.input(|i| {
            i.events
                .iter()
                .filter_map(|ev| match ev {
                    egui::Event::PasteImage(img) => Some(img.clone()),
                    _ => None,
                })
                .collect()
        });
        if let Some(last_img) = pasted_images.last() {
            self.skip_terminal_paste_frame = true;
            match clipboard_img::save_color_image_to_png(last_img) {
                Ok(path) => self.queue_clipboard_png_to_inbox(path),
                Err(e) => self.set_toast(e, true),
            }
        } else {
            let ctrl_v_without_text_paste = ctx.input(|i| {
                let has_text_paste = i.events.iter().any(|ev| matches!(ev, egui::Event::Paste(_)));
                let raw_ctrl_v = i.events.iter().any(|ev| {
                    matches!(
                        ev,
                        egui::Event::Key {
                            key: Key::V,
                            pressed: true,
                            modifiers,
                            ..
                        } if (modifiers.ctrl || modifiers.command) && !modifiers.alt && !modifiers.shift
                    )
                });
                !has_text_paste && raw_ctrl_v
            });
            if ctrl_v_without_text_paste && self.paste_clipboard_screenshot_to_inbox(false) {
                self.skip_terminal_paste_frame = true;
            }
        }

        // Tangkap file drag-and-drop dari Windows Explorer
        let dropped: Vec<PathBuf> = ctx.input(|i| {
            i.raw
                .dropped_files
                .iter()
                .map(|f| f.path().to_path_buf())
                .filter(|p| !p.as_os_str().is_empty())
                .collect()
        });
        if !dropped.is_empty() {
            self.queue_inbox_files(dropped);
        }

        if self.panel == Some(Tab::Outbox) && self.is_connected() && !self.outbox_loaded_once {
            self.trigger_outbox_browse(self.outbox_rel_path.clone());
        }

        let fullscreen = ctx.input(|i| i.key_pressed(Key::F11));
        if fullscreen {
            let is_full = ctx.input(|i| i.viewport().fullscreen.unwrap_or(false));
            ctx.send_viewport_cmd(ViewportCommand::Fullscreen(!is_full));
        }

        let world_visible = self.terminal.is_none() || self.last_split_active;
        let modal_or_text_blocked = self.menu_open
            || self.modal_bot_session.is_some()
            || self.create_session_modal
            || self.roster_modal
            || self.tofu_prompt.is_some()
            || self.host_mismatch.is_some()
            || self.preview_modal.is_some()
            || ctx.text_edit_focused();
        let allow_keyboard = world_visible
            && (self.terminal.is_none() || !self.terminal_focused)
            && !modal_or_text_blocked;

        if allow_keyboard && ctx.input(|i| i.key_pressed(Key::Escape)) {
            if self.preview_modal.is_some() {
                self.preview_modal = None;
            } else if self.create_session_modal {
                self.create_session_modal = false;
            } else if self.roster_modal {
                self.roster_modal = false;
            } else if self.modal_bot_session.is_some() {
                self.modal_bot_session = None;
                self.kill_confirm_session = None;
            } else if self.menu_open {
                self.menu_open = false;
            } else {
                self.panel = None;
            }
        }

        let (mut input, action_held, interact) = if allow_keyboard {
            ctx.input(|i| {
                let jump =
                    i.key_down(Key::Space) || i.key_down(Key::W) || i.key_down(Key::ArrowUp);
                (
                    Input {
                        left: i.key_down(Key::A) || i.key_down(Key::ArrowLeft),
                        right: i.key_down(Key::D) || i.key_down(Key::ArrowRight),
                        down: i.key_down(Key::S) || i.key_down(Key::ArrowDown),
                        jump_held: jump,
                        jump_pressed: false,
                    },
                    i.key_down(Key::E) || i.key_down(Key::Enter),
                    i.key_pressed(Key::E) || i.key_pressed(Key::Enter),
                )
            })
        } else {
            (Input::default(), false, false)
        };

        if input.jump_held && !self.jump_latch {
            input.jump_pressed = true;
        }
        self.jump_latch = input.jump_held;

        let grabbed_before = self.living_interaction.is_player_grabbed();
        if grabbed_before && interact {
            self.living_interaction.register_escape_tap();
        }

        self.accumulator += dt;
        let mut first = true;
        let mut any_jumped = false;
        let mut any_landed = false;
        while self.accumulator >= physics::FIXED_DT {
            if !self.living_interaction.is_player_grabbed() {
                let mut tick_input = input;
                tick_input.jump_pressed = input.jump_pressed && first;
                physics::step(&mut self.body, &tick_input, &self.world.map, &self.tuning);
                any_jumped |= self.body.just_jumped;
                any_landed |= self.body.just_landed;
            } else {
                self.body.vx = 0.0;
            }
            self.accumulator -= physics::FIXED_DT;
            first = false;
        }
        let elapsed_sec = (self.elapsed_ms / 1000.0) as f32;
        let schedule_phase = crate::world::schedule_phase_for(local_day_seconds());
        for npc in &mut self.ambient_animals {
            npc.step_with_schedule_and_map(dt, elapsed_sec, schedule_phase, Some(&self.world.map));
        }

        let has_move_input = input.left || input.right || input.down || input.jump_held || input.jump_pressed || interact;
        if self.body.grounded && !has_move_input && self.body.vx.abs() < 4.0 && !grabbed_before {
            self.player_idle_sec += dt;
        } else {
            self.player_idle_sec = 0.0;
        }

        let interaction_step = self.living_interaction.step(
            dt,
            self.body.x,
            self.body.y,
            self.body.grounded,
            self.player_idle_sec,
            input.left,
            input.right,
            input.jump_held,
            action_held,
            input.jump_pressed,
            interact,
            has_move_input,
            schedule_phase,
            &self.world,
            &mut self.ambient_animals,
        );
        if let Some(ox) = interaction_step.override_player_x {
            self.body.x = ox;
            self.body.vx = 0.0;
        }
        if let Some(oy) = interaction_step.override_player_y {
            self.body.y = oy;
            self.body.vy = 0.0;
            self.body.grounded = true;
        }
        if let Some(fr) = interaction_step.override_player_facing_right {
            self.body.facing_right = fr;
        }
        if let Some(ivx) = interaction_step.impulse_player_vx {
            self.body.vx = ivx;
        }
        if let Some(ivy) = interaction_step.impulse_player_vy {
            self.body.vy = ivy;
            self.body.grounded = false;
        }
        self.player_anim_override = if interaction_step.is_grab_locked {
            Some("shocked")
        } else {
            interaction_step.active_clip_override
        };
        if let Some(cue) = interaction_step.sound_cue {
            match cue {
                crate::world::LivingInteractionSfx::PrankStart => self.audio.play(SfxKind::Proximity),
                crate::world::LivingInteractionSfx::FriendlyChirp => self.audio.play(SfxKind::ToggleOn),
                crate::world::LivingInteractionSfx::EscapeFree => self.audio.play(SfxKind::Jump),
            }
        }
        if any_jumped {
            self.audio.play(SfxKind::Jump);
        }
        if any_landed {
            self.audio.play(SfxKind::Land);
        }
        if self.body.grounded
            && self.body.vx.abs() >= 45.0
            && self.elapsed_ms - self.last_footstep_ms >= 260.0
        {
            self.last_footstep_ms = self.elapsed_ms;
            self.audio.play_footstep();
        }

        let current_zone = self.world.zones.zone_at_world_x(self.body.x);
        if let Some(prev) = self.prev_zone
            && prev != current_zone
        {
            self.zone_banner = Some((current_zone, self.elapsed_ms + 1350.0));
        }
        self.prev_zone = Some(current_zone);

        if interact && !grabbed_before && !self.living_interaction.is_player_grabbed() {
            self.trigger_world_interact();
        }

        let is_near_now = self.near(self.world.butler_x, self.world.spawn_y)
            || self.near_bot_booth().is_some()
            || self.near(self.world.spawn_x, self.world.spawn_y);
        if is_near_now && !self.was_near_interactable && world_visible {
            self.audio.play(SfxKind::Proximity);
        }
        self.was_near_interactable = is_near_now;

        if self.panel != self.prev_panel {
            match (self.prev_panel, self.panel) {
                (None, Some(_)) => self.audio.play(SfxKind::PanelOpen),
                (Some(_), None) => self.audio.play(SfxKind::PanelClose),
                (Some(_), Some(_)) => self.audio.play(SfxKind::KeyTick),
                (None, None) => {}
            }
            self.prev_panel = self.panel;
        }
    }

    fn resolve_interact_hint(&self) -> Option<(String, Color32, Color32)> {
        if self.near(self.world.butler_x, self.world.spawn_y) {
            return Some((
                "[E] Buka To-Do Butler".into(),
                theme::GOLD_BORDER,
                theme::SLOT_BG,
            ));
        }
        if let Some(idx) = self.near_door_booth() {
            if self.is_connected() {
                if let Some(s) = self.sessions.get(idx) {
                    return Some((
                        format!("[E] Masuk Terminal: {}", s.session_name),
                        status_color(s.status),
                        Color32::from_rgb(0x4A, 0x1B, 0x28),
                    ));
                }
                return Some((
                    format!("[E] + Buat Agen Baru ({})", self.world.booths[idx].title),
                    theme::GOLD_BORDER,
                    Color32::from_rgb(0x35, 0x28, 0x14),
                ));
            }
            return Some((
                "[E] Hubungkan SSH".into(),
                theme::GOLD_BORDER,
                theme::WOOD_DARK,
            ));
        }
        if let Some(idx) = self.near_bot_booth()
            && self.sessions.get(idx).is_none()
        {
            return Some((
                if self.is_connected() {
                    format!("[E] + Buat Agen Baru ({})", self.world.booths[idx].title)
                } else {
                    "[E] Hubungkan SSH".into()
                },
                theme::GOLD_BORDER,
                Color32::from_rgb(0x35, 0x28, 0x14),
            ));
        }
        if self.near(self.world.spawn_x, self.world.spawn_y) {
            return Some((
                "[E] Lampir File (White Door)".into(),
                theme::EMERALD_ONLINE,
                theme::TEAL_DARK,
            ));
        }
        None
    }

    fn draw_hud_title_badge(ui: &mut egui::Ui, zone: Zone, compact_title: bool) {
        let zone_accent = zone.accent();
        let title_text = if compact_title {
            format!("REALM • {}", zone.hud_label())
        } else {
            format!("SEVEN SINS REALM • {}", zone.hud_label())
        };
        let title_font = theme::pixel_font(12.5);
        let galley = ui
            .painter()
            .layout_no_wrap(title_text.clone(), title_font.clone(), zone_accent);
        let (t_rect, _) = ui.allocate_exact_size(vec2(galley.size().x + 28.0, 28.0), Sense::hover());
        theme::draw_bevel_frame(
            ui.painter(),
            t_rect,
            theme::SLOT_BG,
            theme::WOOD_DARK,
            zone_accent,
            theme::OUTLINE,
            None,
            Some(zone_accent),
        );
        theme::draw_mini_crown(
            ui.painter(),
            Rect::from_min_size(pos2(t_rect.min.x + 6.0, t_rect.center().y - 6.0), vec2(12.0, 12.0)),
        );
        theme::draw_outlined_text(
            ui.painter(),
            pos2((t_rect.min.x + 22.0).round(), t_rect.center().y),
            Align2::LEFT_CENTER,
            &title_text,
            title_font,
            zone_accent,
        );
    }

    fn draw_hud_connection_pill(&mut self, ui: &mut egui::Ui, width: f32) {
        let conn_badge =
            theme::resolve_connection_badge(&self.conn_state, self.has_configured_profile());
        let (c_rect, c_resp) = ui.allocate_exact_size(vec2(width, 28.0), Sense::click());
        theme::draw_bevel_frame(
            ui.painter(),
            c_rect,
            theme::PANEL_BG,
            theme::PANEL_BEVEL,
            conn_badge.accent_color.gamma_multiply(0.85),
            theme::OUTLINE,
            None,
            if c_resp.hovered() {
                Some(theme::GOLD_TRIM)
            } else if conn_badge.is_urgent {
                Some(conn_badge.accent_color)
            } else {
                None
            },
        );
        theme::draw_status_shape(
            ui.painter(),
            pos2(c_rect.min.x + 11.0, c_rect.center().y),
            8.5,
            conn_badge.shape,
            conn_badge.accent_color,
        );
        let conn_galley = ui.painter().layout_no_wrap(
            conn_badge.label.clone(),
            theme::ui_bold_font(12.5),
            theme::TEXT_PRIMARY,
        );
        let tx = (c_rect.min.x + 20.0).round();
        let ty = (c_rect.center().y - conn_galley.size().y * 0.5).round();
        ui.painter()
            .with_clip_rect(c_rect.shrink(4.0))
            .galley(pos2(tx, ty), conn_galley, theme::TEXT_PRIMARY);
        if c_resp
            .on_hover_text("Klik untuk menyambung ulang atau membuka pengaturan SSH")
            .clicked()
        {
            if self.has_configured_profile() && !self.is_connected() {
                self.connect_current(false);
            } else {
                self.panel = if self.panel == Some(Tab::Ssh) {
                    None
                } else {
                    Some(Tab::Ssh)
                };
            }
        }
    }

    fn draw_hud_gem_counter(&mut self, ui: &mut egui::Ui, gem_txt: &str, gem_w: f32, gem_fill: Color32, wait_n: usize) {
        let (g_rect, g_resp) = ui.allocate_exact_size(vec2(gem_w, 28.0), Sense::click());
        theme::draw_bevel_frame(
            ui.painter(),
            g_rect,
            theme::SLOT_BG,
            theme::PANEL_BEVEL,
            theme::PANEL_HIGHLIGHT,
            theme::OUTLINE,
            None,
            if g_resp.hovered() {
                Some(theme::GOLD_TRIM)
            } else if wait_n > 0 {
                Some(theme::GOLD_BORDER)
            } else {
                None
            },
        );
        theme::draw_pixel_gem(
            ui.painter(),
            Rect::from_min_size(pos2(g_rect.min.x + 6.0, g_rect.center().y - 6.0), vec2(12.0, 12.0)),
            gem_fill,
            theme::TEAL_DARK,
        );
        theme::draw_outlined_text(
            ui.painter(),
            pos2((g_rect.min.x + 22.0).round(), g_rect.center().y),
            Align2::LEFT_CENTER,
            gem_txt,
            theme::pixel_font(12.5),
            theme::BUBBLE_WHITE,
        );
        if g_resp.on_hover_text("Buka Ransel Roster Agen").clicked() {
            self.roster_modal = true;
        }
    }

    fn draw_hud_hide_btn(&mut self, ui: &mut egui::Ui) {
        let (h_rect, h_resp) = ui.allocate_exact_size(vec2(30.0, 28.0), Sense::click());
        theme::draw_bevel_frame(
            ui.painter(),
            h_rect,
            theme::PANEL_BEVEL,
            theme::PANEL_BG,
            theme::PANEL_HIGHLIGHT,
            theme::OUTLINE,
            None,
            if h_resp.hovered() { Some(theme::GOLD_TRIM) } else { None },
        );
        theme::draw_pixel_chevron(
            ui.painter(),
            h_rect.shrink(7.0),
            true,
            theme::GOLD_TRIM,
        );
        if h_resp.on_hover_text("Sembunyikan header HUD").clicked() {
            self.prefs.world_header_hidden = true;
            self.save_desktop_prefs();
            self.audio.play(SfxKind::ToggleOff);
        }
    }

    fn draw_hud_burger_btn(&mut self, ui: &mut egui::Ui, has_attention: bool) {
        let (b_rect, b_resp) = ui.allocate_exact_size(vec2(34.0, 28.0), Sense::click());
        theme::draw_bevel_frame(
            ui.painter(),
            b_rect,
            if self.menu_open { theme::SLOT_BG } else { theme::WOOD_MID },
            theme::WOOD_DARK,
            if self.menu_open { theme::GOLD_BORDER } else { theme::WOOD_LIGHT },
            theme::OUTLINE,
            None,
            if b_resp.hovered() { Some(theme::GOLD_TRIM) } else { None },
        );
        theme::draw_burger_icon(
            ui.painter(),
            b_rect.shrink(6.0),
            self.menu_open,
            has_attention,
        );
        if b_resp.on_hover_text("Buka Menu Kerajaan").clicked() {
            self.menu_open = !self.menu_open;
            self.audio.play(SfxKind::KeyTick);
        }
    }

    fn draw_world(&mut self, ui: &mut egui::Ui) {
        let (rect, world_resp) = ui.allocate_exact_size(ui.available_size(), Sense::click_and_drag());
        let painter = ui.painter_at(rect);
        if let Err(e) = &self.assets {
            painter.rect_filled(rect, 0.0, theme::OUTLINE);
            painter.text(
                rect.center(),
                Align2::CENTER_CENTER,
                format!("Gagal memuat aset:\n{e}"),
                FontId::proportional(16.0),
                Color32::LIGHT_RED,
            );
            return;
        }

        let ppp = ui.ctx().pixels_per_point();
        let vw_px = (rect.width() * ppp).round();
        let vh_px = (rect.height() * ppp).round();
        let world_w = self.world.map.world_w();
        let world_h = self.world.map.world_h();
        let scale = View::integer_scale(vw_px, vh_px, world_h);
        let vis_w = vw_px / scale;
        let vis_h = vh_px / scale;

        let target_x = (self.body.x - vis_w * 0.5).clamp(0.0, (world_w - vis_w).max(0.0));
        let target_y = (self.body.y - vis_h * 0.62).clamp(0.0, (world_h - vis_h).max(0.0));
        let dt = ui.ctx().input(|i| i.stable_dt).min(0.1);
        let k = 1.0 - (-dt * 9.0).exp();
        let (cx, cy) = match self.cam {
            Some((cx, cy)) => (cx + (target_x - cx) * k, cy + (target_y - cy) * k),
            None => (target_x, target_y),
        };
        self.cam = Some((cx, cy));
        let view = View {
            origin: rect.min,
            ppp,
            scale,
            cam_x: cx.round(),
            cam_y: cy.round(),
            vw_px,
            vh_px,
        };

        let t = self.elapsed_ms as u64;
        let pulse_phase = ((self.elapsed_ms / 700.0 * std::f64::consts::PI).sin() * 0.5 + 0.5) as f32;
        let mut hit_targets: Vec<WorldHitTarget> = Vec::new();
        let near_bot_idx = self.near_bot_booth();
        let player_name = self.player_display_name();

        let now_ms = butler::now_epoch_ms();
        let use_two_row_hud = rect.width() < 580.0;
        let hud_top_inset = if self.prefs.world_header_hidden {
            16.0
        } else if use_two_row_hud {
            92.0
        } else {
            62.0
        };
        let mut placed_bubbles: Vec<Rect> = Vec::new();
        let mut butler_bubble_hit_rect: Option<Rect> = None;
        let butler_summary = butler::summarize(&self.butler_todos, &self.butler_stats, now_ms);
        let lvl = butler::compute_level_progress(self.butler_stats.total_xp);
        let mood_col = butler_mood_color(butler_summary.mood);
        let butler_header = format!("BUTLER Lv.{}", lvl.level);

        if let Ok(assets) = &self.assets {
            let day_seconds = local_day_seconds();
            let schedule_phase = crate::world::schedule_phase_for(day_seconds);
            render::draw_background(&painter, &view, &self.world, assets, day_seconds, t);
            render::draw_tiles(&painter, &view, &self.world, assets, day_seconds, t);

            let w = &self.world;
            render::draw_prop(
                &painter,
                &view,
                assets,
                "white_door",
                w.spawn_x,
                w.spawn_y,
                self.near(w.spawn_x, w.spawn_y),
            );
            hit_targets.push(WorldHitTarget {
                rect: view.world_hit_rect(w.spawn_x, w.spawn_y, 16.0, 46.0),
                action: WorldHitAction::OpenInbox,
            });

            for (i, booth) in w.booths.iter().enumerate() {
                let key = match booth.zone {
                    Zone::Heaven => "pearly_door",
                    Zone::Earth => "earth_door",
                    Zone::Hell => "door",
                };
                let open = self.near(booth.door_x, booth.door_y) || self.sessions.get(i).is_some();
                render::draw_prop(&painter, &view, assets, key, booth.door_x, booth.door_y, open);
                hit_targets.push(WorldHitTarget {
                    rect: view.world_hit_rect(booth.door_x, booth.door_y, 16.0, 46.0),
                    action: WorldHitAction::EnterBoothDoor(i),
                });
            }

            let ygg_anim = if self.near(w.yggdrasil_x, w.spawn_y) {
                "glow"
            } else {
                "idle"
            };
            render::draw_character(
                &painter,
                &view,
                &assets.yggdrasil,
                w.yggdrasil_x,
                w.spawn_y,
                true,
                ygg_anim,
                t,
                false,
                None,
            );

            let nest_anim = if schedule_phase == crate::world::AmbientSchedulePhase::NestSleep {
                "night"
            } else {
                "idle"
            };
            render::draw_character(
                &painter,
                &view,
                &assets.npc_nest,
                w.nest_x,
                w.spawn_y,
                true,
                nest_anim,
                t,
                false,
                None,
            );

            let dining_anim = if schedule_phase == crate::world::AmbientSchedulePhase::MorningMeal {
                "meal"
            } else {
                "idle"
            };
            render::draw_character(
                &painter,
                &view,
                &assets.npc_dining,
                w.dining_x,
                w.spawn_y,
                true,
                dining_anim,
                t,
                false,
                None,
            );

            // Hewan bot NPC 2.5D yang berjalan/terbang mandiri (bukan sesi SSH/tmux).
            let perched_bat_idx = self.living_interaction.perched_bat_index();
            for (idx, npc) in self.ambient_animals.iter().enumerate() {
                if Some(idx) == perched_bat_idx {
                    continue;
                }
                if let Some(atlas) = assets.characters.get(npc.sprite_id) {
                    render::draw_character(
                        &painter,
                        &view,
                        atlas,
                        npc.x,
                        npc.y,
                        npc.facing_right,
                        npc.anim_name(),
                        npc.anim_elapsed_ms,
                        !npc.is_airborne(),
                        None,
                    );
                }
            }

            // Hanya gambar sprite bot untuk bilik yang memiliki sesi tmux aktif (sama seperti Android).
            for (i, booth) in w.booths.iter().enumerate() {
                if let Some(session) = self.sessions.get(i) {
                    let anim = session.status.animation_name();
                    let ring = (session.status != AgentStatus::Idle)
                        .then(|| status_color(session.status))
                        .or_else(|| {
                            self.near(booth.door_x, booth.door_y)
                                .then_some(theme::GOLD_BORDER)
                        });
                    let skin_id = self.skin_for_session(&session.session_name, i);
                    if let Some(bot) = assets.characters.get(skin_id) {
                        render::draw_character(
                            &painter,
                            &view,
                            bot,
                            booth.x,
                            booth.y,
                            self.body.x >= booth.x,
                            anim,
                            t + i as u64 * 137,
                            true,
                            ring,
                        );
                    }
                    hit_targets.push(WorldHitTarget {
                        rect: view.world_hit_rect(booth.x, booth.y, 18.0, 44.0),
                        action: WorldHitAction::OpenBotModal(session.session_name.clone()),
                    });
                } else {
                    render::draw_empty_booth_hitbox(
                        &painter,
                        &view,
                        booth.x,
                        booth.y,
                        near_bot_idx == Some(i),
                        t,
                    );
                    hit_targets.push(WorldHitTarget {
                        rect: view.world_hit_rect(booth.x, booth.y, 18.0, 44.0),
                        action: WorldHitAction::OpenCreateSession,
                    });
                }
            }

            let near_butler = self.near(w.butler_x, w.spawn_y);
            if let Some(butler) = assets.characters.get("butler_npc") {
                let ring = if near_butler {
                    Some(theme::GOLD_BORDER)
                } else if butler_summary.mood != ButlerMood::Calm {
                    Some(mood_col)
                } else {
                    None
                };
                render::draw_character(
                    &painter,
                    &view,
                    butler,
                    w.butler_x,
                    w.spawn_y,
                    self.body.x >= w.butler_x,
                    butler_summary.mood.anim_name(),
                    t,
                    true,
                    ring,
                );
            }
            hit_targets.push(WorldHitTarget {
                rect: view.world_hit_rect(w.butler_x, w.spawn_y, 18.0, 44.0),
                action: WorldHitAction::OpenButler,
            });

            let devil_clip = self.player_anim_override.unwrap_or(self.body.anim);
            let head_clearance = if let Some(devil) = assets.characters.get("devil") {
                render::draw_character(
                    &painter,
                    &view,
                    devil,
                    self.body.x,
                    self.body.y,
                    self.body.facing_right,
                    devil_clip,
                    t,
                    self.body.grounded,
                    None,
                );
                (devil.spec.anchor.y - 6.0).clamp(38.0, 84.0)
            } else {
                84.0
            };
            if let Some(bat_idx) = self.living_interaction.perched_bat_index()
                && let Some(bat) = self.ambient_animals.get(bat_idx)
                && let Some(bat_atlas) = assets.characters.get(bat.sprite_id)
            {
                render::draw_character(
                    &painter,
                    &view,
                    bat_atlas,
                    bat.x,
                    bat.y,
                    bat.facing_right,
                    bat.anim_name(),
                    bat.anim_elapsed_ms,
                    false,
                    None,
                );
            }
            render::draw_night_and_torch_lighting(&painter, &view, &self.world, day_seconds, t);
            render::draw_player_nametag(
                &painter,
                &view,
                self.body.x,
                self.body.y,
                head_clearance,
                &player_name,
            );
            if self.living_interaction.is_player_grabbed() {
                render::draw_escape_bar(
                    &painter,
                    &view,
                    self.body.x,
                    self.body.y,
                    head_clearance,
                    self.living_interaction.escape_progress,
                );
            }

            // Gelembung Butler terlebih dahulu, lalu non-fokus, lalu bilik yang sedang difokuskan terakhir agar menonjol
            let butler_title_col = match butler_summary.mood {
                ButlerMood::Disappointed | ButlerMood::Alert => theme::CRIMSON_DARK,
                ButlerMood::Busy => theme::AMBER_DEEP,
                ButlerMood::Proud | ButlerMood::Calm => theme::EMERALD_DEEP,
            };
            let butler_rim_col = match butler_summary.mood {
                ButlerMood::Disappointed | ButlerMood::Alert => theme::CRIMSON,
                ButlerMood::Proud => theme::EMERALD_DEEP,
                ButlerMood::Busy | ButlerMood::Calm => theme::GOLD_BORDER,
            };
            let butler_alert =
                butler_summary.overdue_count > 0 || butler_summary.mood == ButlerMood::Alert;
            let butler_bounce = if butler_alert { -pulse_phase * 3.0 } else { 0.0 };
            if !self.prefs.ratatoskr_bubble_hidden {
                let drag_shift_world = if self.butler_bubble_dragging {
                    self.butler_bubble_drag_dx * view.ppp / view.scale
                } else {
                    0.0
                };
                if let Some(butler_bubble_rect) = render::draw_butler_speech_bubble(
                    &painter,
                    &view,
                    rect,
                    hud_top_inset,
                    &mut placed_bubbles,
                    w.butler_x + drag_shift_world,
                    w.spawn_y,
                    &butler_header,
                    &butler_summary.headline_text,
                    butler_title_col,
                    butler_rim_col,
                    butler_bounce,
                ) {
                    butler_bubble_hit_rect = Some(butler_bubble_rect);
                    hit_targets.push(WorldHitTarget {
                        rect: butler_bubble_rect,
                        action: WorldHitAction::OpenButler,
                    });
                }
            }

            for is_focus_pass in [false, true] {
                for (i, booth) in w.booths.iter().enumerate() {
                    let is_focused = near_bot_idx == Some(i);
                    if is_focused != is_focus_pass {
                        continue;
                    }
                    if let Some(s) = self.sessions.get(i) {
                        if let Some(bubble_rect) = render::draw_agent_speech_bubble(
                            &painter,
                            &view,
                            rect,
                            hud_top_inset,
                            &mut placed_bubbles,
                            booth.x,
                            booth.y,
                            &s.session_name,
                            s.status,
                            &s.last_line_snippet,
                            is_focused,
                            pulse_phase,
                        ) {
                            hit_targets.push(WorldHitTarget {
                                rect: bubble_rect,
                                action: WorldHitAction::OpenBotModal(s.session_name.clone()),
                            });
                        }
                    } else if is_focused
                        && let Some(empty_rect) = render::draw_empty_booth_bubble(
                            &painter,
                            &view,
                            rect,
                            hud_top_inset,
                            &mut placed_bubbles,
                            booth.x,
                            booth.y,
                            &booth.title,
                        )
                    {
                        hit_targets.push(WorldHitTarget {
                            rect: empty_rect,
                            action: WorldHitAction::OpenCreateSession,
                        });
                    }
                }
            }
        }

        // ---------------------------------------------------------------- HUD & Overlay Parity Android
        let compact = rect.width() < 680.0;
        let mut overlay_rects: Vec<Rect> = Vec::new();
        let active_bot = near_bot_idx.and_then(|idx| self.sessions.get(idx).cloned());
        let has_attention = self.sessions.iter().any(|s| {
            matches!(s.status, AgentStatus::WaitingApproval | AgentStatus::Error)
        }) || butler_summary.overdue_count > 0;

        // 1) Top HUD Bar (1 baris di viewport >= 580 px, 2 baris responsif saat sempit) atau Collapsed Header Bar
        if !self.prefs.world_header_hidden {
            let hud_h = if use_two_row_hud { 76.0 } else { 46.0 };
            let hud_rect = Rect::from_min_size(
                rect.min + vec2(8.0, 8.0),
                vec2((rect.width() - 16.0).max(200.0), hud_h),
            );
            overlay_rects.push(hud_rect);
            theme::draw_bevel_frame(
                &painter,
                hud_rect,
                theme::HUD_SCRIM,
                theme::PANEL_BEVEL,
                theme::PANEL_HIGHLIGHT,
                theme::OUTLINE,
                Some(theme::GOLD_BORDER),
                None,
            );

            let total = self.sessions.len();
            let online = total;
            let wait_n = self
                .sessions
                .iter()
                .filter(|s| s.status == AgentStatus::WaitingApproval)
                .count();
            let err_n = self
                .sessions
                .iter()
                .filter(|s| s.status == AgentStatus::Error)
                .count();
            let gem_base = format!("{online}/{total}");
            let gem_txt = if err_n > 0 {
                format!("{gem_base} !{err_n}")
            } else if wait_n > 0 {
                format!("{gem_base} +{wait_n}")
            } else {
                gem_base
            };
            let gem_fill = if err_n > 0 {
                theme::CRIMSON
            } else if wait_n > 0 {
                theme::GOLD_BORDER
            } else if online > 0 {
                theme::EMERALD_ONLINE
            } else {
                theme::TEXT_SECONDARY
            };
            let gem_galley =
                painter.layout_no_wrap(gem_txt.clone(), theme::pixel_font(12.5), theme::BUBBLE_WHITE);
            let gem_w = (gem_galley.size().x + 30.0).max(52.0);
            let sfx_lbl = if self.prefs.sfx_muted { "MUTE" } else { "SFX" };
            let sfx_bg = if self.prefs.sfx_muted {
                Some(theme::CRIMSON_DARK)
            } else {
                Some(theme::TEAL_DARK)
            };
            let zone = self.world.zones.zone_at_world_x(self.body.x);

            ui.scope_builder(
                egui::UiBuilder::new().max_rect(hud_rect.shrink2(vec2(8.0, 6.0))),
                |ui| {
                    ui.spacing_mut().item_spacing = vec2(6.0, 6.0);
                    if use_two_row_hud {
                        ui.vertical(|ui| {
                            ui.horizontal(|ui| {
                                if rect.width() >= 360.0 {
                                    Self::draw_hud_title_badge(ui, zone, true);
                                }
                                ui.with_layout(
                                    egui::Layout::right_to_left(egui::Align::Center),
                                    |ui| {
                                        self.draw_hud_burger_btn(ui, has_attention);
                                        self.draw_hud_hide_btn(ui);
                                        if theme::terminal_mini_button(
                                            ui, sfx_lbl, true, false, sfx_bg, 44.0,
                                        )
                                        .on_hover_text("Bisukan / aktifkan audio SFX chiptune")
                                        .clicked()
                                        {
                                            self.toggle_mute();
                                        }
                                        self.draw_hud_gem_counter(
                                            ui, &gem_txt, gem_w, gem_fill, wait_n,
                                        );
                                    },
                                );
                            });
                            let full_w = ui.available_width().max(120.0);
                            self.draw_hud_connection_pill(ui, full_w);
                        });
                    } else {
                        ui.horizontal(|ui| {
                            Self::draw_hud_title_badge(ui, zone, rect.width() < 760.0);
                            let right_cluster_w = gem_w + 46.0 + 30.0 + 34.0 + 28.0;
                            let conn_w = (ui.available_width() - right_cluster_w).clamp(80.0, 320.0);
                            self.draw_hud_connection_pill(ui, conn_w);

                            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                                self.draw_hud_burger_btn(ui, has_attention);
                                self.draw_hud_hide_btn(ui);
                                if theme::terminal_mini_button(
                                    ui, sfx_lbl, true, false, sfx_bg, 46.0,
                                )
                                .on_hover_text("Bisukan / aktifkan audio SFX chiptune")
                                .clicked()
                                {
                                    self.toggle_mute();
                                }
                                self.draw_hud_gem_counter(ui, &gem_txt, gem_w, gem_fill, wait_n);
                            });
                        });
                    }
                },
            );
        } else {
            let mini_rect =
                Rect::from_min_size(pos2(rect.right() - 108.0, rect.top() + 8.0), vec2(100.0, 32.0));
            overlay_rects.push(mini_rect);
            ui.scope_builder(egui::UiBuilder::new().max_rect(mini_rect), |ui| {
                ui.horizontal(|ui| {
                    if theme::terminal_mini_button(ui, "▼ HUD", true, false, None, 60.0).clicked() {
                        self.prefs.world_header_hidden = false;
                        self.save_desktop_prefs();
                        self.audio.play(SfxKind::ToggleOn);
                    }
                    self.draw_hud_burger_btn(ui, has_attention);
                });
            });
        }

        // 2) Banner Strip untuk Toast / Error / Setup SSH
        if let Some((msg, is_err, _)) = self.toast.clone() {
            let banner_y = if self.prefs.world_header_hidden {
                rect.top() + 44.0
            } else if use_two_row_hud {
                rect.top() + 90.0
            } else {
                rect.top() + 60.0
            };
            let b_rect = Rect::from_min_size(
                pos2(rect.left() + 14.0, banner_y),
                vec2((rect.width() - 28.0).clamp(240.0, 680.0), 36.0),
            );
            overlay_rects.push(b_rect);
            let accent = if is_err { theme::CRIMSON } else { theme::EMERALD_ONLINE };
            let bg = if is_err {
                Color32::from_rgb(0x38, 0x12, 0x20)
            } else {
                Color32::from_rgb(0x15, 0x2D, 0x2B)
            };
            theme::draw_bevel_frame(
                &painter,
                b_rect,
                bg,
                if is_err { theme::CRIMSON_DARK } else { theme::TEAL_DARK },
                accent,
                theme::OUTLINE,
                None,
                Some(accent),
            );
            ui.scope_builder(egui::UiBuilder::new().max_rect(b_rect.shrink(4.0)), |ui| {
                ui.horizontal(|ui| {
                    theme::draw_status_shape(
                        ui.painter(),
                        pos2(b_rect.min.x + 14.0, b_rect.center().y),
                        10.0,
                        if is_err { theme::HudShapeKind::Cross } else { theme::HudShapeKind::Diamond },
                        accent,
                    );
                    ui.add_space(16.0);
                    ui.label(RichText::new(msg).size(12.0).color(theme::BUBBLE_WHITE));
                    ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                        if theme::terminal_mini_button(ui, "OK", true, false, None, 38.0).clicked() {
                            self.toast = None;
                        }
                        if !self.has_configured_profile()
                            && theme::terminal_mini_button(
                                ui,
                                "Settings",
                                true,
                                false,
                                Some(theme::AMBER_DEEP),
                                68.0,
                            )
                            .clicked()
                        {
                            self.panel = Some(Tab::Ssh);
                        }
                    });
                });
            });
        }

        // 3) Realm Zone Transition Banner (1.35 detik saat pindah zona)
        if let Some((zone, _)) = self.zone_banner {
            let banner_center_y = if self.prefs.world_header_hidden {
                rect.top() + 56.0
            } else if use_two_row_hud {
                rect.top() + 108.0
            } else {
                rect.top() + 78.0
            };
            let z_rect = Rect::from_center_size(
                pos2(rect.center().x, banner_center_y),
                vec2((rect.width() - 24.0).clamp(240.0, 360.0), 42.0),
            );
            let accent = zone.accent();
            theme::draw_bevel_frame(
                &painter,
                z_rect,
                theme::HUD_SCRIM,
                theme::WOOD_DARK,
                accent,
                theme::OUTLINE,
                Some(accent),
                Some(accent),
            );
            let subtitle = match zone {
                Zone::Hell => "OBSIDIAN & LAVA • BILIK GANJIL",
                Zone::Earth => "WHITE DOOR LOBBY • DIRT LOCK",
                Zone::Heaven => "PEARLY GATE & AWAN • BILIK GENAP",
            };
            theme::draw_outlined_text(
                &painter,
                pos2(z_rect.center().x, z_rect.min.y + 13.0),
                Align2::CENTER_CENTER,
                &format!("SEVEN SINS REALM • {}", zone.hud_label()),
                theme::pixel_font(13.0),
                accent,
            );
            let sub_galley = painter.layout_no_wrap(
                subtitle.to_owned(),
                FontId::monospace(10.5),
                theme::BUBBLE_WHITE,
            );
            painter.galley(
                pos2(
                    (z_rect.center().x - sub_galley.size().x * 0.5).round(),
                    (z_rect.min.y + 23.0).round(),
                ),
                sub_galley,
                theme::BUBBLE_WHITE,
            );
        }

        // 4) QuickReplyOverlayBar di bagian bawah (saat berdiri dekat bot aktif)
        let any_overlay_modal = self.menu_open
            || self.modal_bot_session.is_some()
            || self.create_session_modal
            || self.roster_modal
            || self.tofu_prompt.is_some()
            || self.host_mismatch.is_some()
            || self.preview_modal.is_some();

        if let Some(agent) = active_bot
            && !any_overlay_modal
        {
            let qr_w = (rect.width() - if compact { 16.0 } else { 320.0 })
                .clamp(200.0, 480.0)
                .min((rect.width() - 12.0).max(200.0));
            let qr_rect = Rect::from_min_size(
                pos2(
                    (rect.center().x - qr_w * 0.5).round(),
                    (rect.bottom() - 32.0 - 98.0).round(),
                ),
                vec2(qr_w, 98.0),
            );
            overlay_rects.push(qr_rect);
            let cue = theme::resolve_agent_status_cue(agent.status);
            theme::draw_bevel_frame(
                &painter,
                qr_rect,
                theme::HUD_SCRIM,
                theme::WOOD_DARK,
                theme::WOOD_LIGHT,
                theme::OUTLINE,
                Some(theme::GOLD_BORDER),
                Some(cue.accent_color),
            );
            ui.scope_builder(egui::UiBuilder::new().max_rect(qr_rect.shrink(8.0)), |ui| {
                ui.vertical(|ui| {
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new(format!(
                                "{} [{}] • {}",
                                agent.session_name, cue.short_badge, agent.current_command
                            ))
                            .font(theme::pixel_font(13.0))
                            .color(theme::GOLD_TRIM),
                        );
                        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                            if theme::wood_button_styled(ui, "AKSI", ButtonTone::Sapphire, false, vec2(48.0, 24.0), 13.0).clicked() {
                                self.modal_bot_session = Some(agent.session_name.clone());
                                self.kill_confirm_session = None;
                            }
                            if qr_w >= 320.0 {
                                if theme::wood_button_styled(ui, "OUT", ButtonTone::Wood, false, vec2(40.0, 24.0), 13.0).clicked() {
                                    self.open_outbox_panel();
                                }
                                if theme::wood_button_styled(ui, "Lampir", ButtonTone::Teal, false, vec2(52.0, 24.0), 13.0).clicked() {
                                    self.open_inbox_for(Some(agent.session_name.clone()));
                                }
                            }
                        });
                    });
                    ui.horizontal(|ui| {
                        if theme::wood_button_styled(ui, "Y", ButtonTone::Emerald, false, vec2(44.0, 24.0), 13.0).clicked() {
                            self.send_quick_reply(agent.session_name.clone(), "y".into(), true);
                        }
                        if theme::wood_button_styled(ui, "N", ButtonTone::Crimson, false, vec2(44.0, 24.0), 13.0).clicked() {
                            self.send_quick_reply(agent.session_name.clone(), "n".into(), true);
                        }
                        if theme::wood_button_styled(ui, "Enter", ButtonTone::Sapphire, false, vec2(56.0, 24.0), 13.0).clicked() {
                            self.send_quick_reply(agent.session_name.clone(), String::new(), true);
                        }
                        if theme::wood_button_styled(ui, "Ctrl+C", ButtonTone::Amber, false, vec2(60.0, 24.0), 13.0).clicked() {
                            self.send_quick_reply(agent.session_name.clone(), "\u{0003}".into(), false);
                        }
                    });
                    ui.horizontal(|ui| {
                        let edit_w = (ui.available_width() - 68.0).max(120.0);
                        let edit_resp = ui.add(
                            egui::TextEdit::singleline(&mut self.quick_reply_draft)
                                .desired_width(edit_w)
                                .hint_text(format!("Ketik perintah ke {}...", agent.session_name)),
                        );
                        let enter_hit =
                            edit_resp.lost_focus() && ui.input(|i| i.key_pressed(Key::Enter));
                        let send_hit = theme::wood_button_styled(
                            ui,
                            "Kirim",
                            ButtonTone::Amber,
                            false,
                            vec2(58.0, 24.0),
                            13.0,
                        )
                        .clicked();
                        if (enter_hit || send_hit) && !self.quick_reply_draft.trim().is_empty() {
                            let text = std::mem::take(&mut self.quick_reply_draft);
                            self.send_quick_reply(agent.session_name.clone(), text, true);
                        }
                    });
                });
            });
        } else if !any_overlay_modal
            && let Some((hint_lbl, border, fill)) = self.resolve_interact_hint()
        {
            // Pill petunjuk kontekstual [E] tepat di atas petunjuk keyboard saat berdiri di dekat objek
            let hint_font = theme::pixel_font(12.5);
            let g = painter.layout_no_wrap(hint_lbl.clone(), hint_font.clone(), Color32::WHITE);
            let pill_w = (g.size().x + 24.0).clamp(140.0, (rect.width() - 24.0).max(140.0));
            let pill_rect = Rect::from_center_size(
                pos2(rect.center().x.round(), (rect.bottom() - 46.0).round()),
                vec2(pill_w.round(), 28.0),
            );
            overlay_rects.push(pill_rect);
            let pill_resp = ui.interact(
                pill_rect,
                ui.scope_id().with("context_interact_pill"),
                Sense::click(),
            );
            theme::draw_bevel_frame(
                &painter,
                pill_rect,
                fill,
                theme::PANEL_BG,
                border,
                theme::OUTLINE,
                Some(border),
                if pill_resp.hovered() {
                    Some(theme::GOLD_TRIM)
                } else {
                    Some(border)
                },
            );
            theme::draw_outlined_text(
                &painter,
                pill_rect.center(),
                Align2::CENTER_CENTER,
                &hint_lbl,
                hint_font,
                Color32::WHITE,
            );
            if pill_resp.clicked() {
                self.terminal_focused = false;
                self.trigger_world_interact();
            }
        }

        // 5) Petunjuk keyboard singkat di bagian bawah tengah dengan latar pill bersih
        let hint_text = if compact {
            format!("A/D • Space • S • E/Klik interaksi   {:.0} fps", self.fps)
        } else {
            format!(
                "A/D jalan · Space lompat · S turun · E/Klik interaksi · Drop file ke Inbox · F11 fullscreen   {:.0} fps",
                self.fps
            )
        };
        let hint_galley = painter.layout_no_wrap(
            hint_text,
            FontId::proportional(11.0),
            Color32::from_rgb(0xD8, 0xD2, 0xE5),
        );
        let hint_pos = pos2(
            (rect.center().x - hint_galley.size().x * 0.5).round(),
            (rect.bottom() - 8.0 - hint_galley.size().y).round(),
        );
        let hint_bg = Rect::from_min_size(hint_pos, hint_galley.size()).expand2(vec2(10.0, 3.0));
        painter.rect_filled(
            hint_bg,
            4.0,
            Color32::from_rgba_premultiplied(18, 13, 24, 175),
        );
        painter.galley(hint_pos, hint_galley, Color32::from_rgb(0xD8, 0xD2, 0xE5));

        // Tangani klik langsung pada sprite / pintu / gelembung dunia jika tidak tertutup modal/HUD
        if !any_overlay_modal
            && ui.input(|i| i.pointer.any_pressed())
            && let Some(pos) = ui.ctx().pointer_latest_pos()
            && rect.contains(pos)
        {
            self.terminal_focused = false;
            if !overlay_rects.iter().any(|r| r.contains(pos))
                && let Some(id) = ui.ctx().memory(|m| m.focused())
            {
                ui.ctx().memory_mut(|m| m.surrender_focus(id));
            }
        }
        // Geser kiri/kanan pada bubble chat Ratatoskr untuk menyembunyikan secara persisten
        if !any_overlay_modal
            && world_resp.drag_started()
            && let Some(pos) = world_resp.interact_pointer_pos()
            && !overlay_rects.iter().any(|r| r.contains(pos))
            && butler_bubble_hit_rect.is_some_and(|r| r.contains(pos))
        {
            self.butler_bubble_dragging = true;
            self.butler_bubble_drag_dx = 0.0;
        }
        if self.butler_bubble_dragging && world_resp.dragged() {
            self.butler_bubble_drag_dx += world_resp.drag_delta().x;
        }
        if self.butler_bubble_dragging
            && (world_resp.drag_stopped() || !ui.input(|i| i.pointer.any_down()))
        {
            if self.butler_bubble_drag_dx.abs() >= 56.0 {
                self.set_ratatoskr_bubble_hidden(true);
                self.audio.play(SfxKind::Interact);
            }
            self.butler_bubble_dragging = false;
            self.butler_bubble_drag_dx = 0.0;
        }

        if !any_overlay_modal
            && world_resp.clicked()
            && let Some(pos) = world_resp.interact_pointer_pos()
            && !overlay_rects.iter().any(|r| r.contains(pos))
            && let Some(hit) = hit_targets.iter().rev().find(|h| h.rect.contains(pos))
        {
            self.terminal_focused = false;
            match &hit.action {
                WorldHitAction::OpenBotModal(session_name) => {
                    self.audio.play(SfxKind::Interact);
                    self.modal_bot_session = Some(session_name.clone());
                    self.kill_confirm_session = None;
                }
                WorldHitAction::EnterBoothDoor(idx) => {
                    if self.is_connected() {
                        if let Some(s) = self.sessions.get(*idx).cloned() {
                            self.attach_pty_to(Some(s.session_name));
                        } else {
                            self.audio.play(SfxKind::Interact);
                            self.create_session_modal = true;
                        }
                    } else {
                        self.audio.play(SfxKind::Interact);
                        self.panel = Some(Tab::Ssh);
                    }
                }
                WorldHitAction::OpenCreateSession => {
                    self.audio.play(SfxKind::Interact);
                    if self.is_connected() {
                        self.create_session_modal = true;
                    } else {
                        self.panel = Some(Tab::Ssh);
                    }
                }
                WorldHitAction::OpenButler => {
                    self.audio.play(SfxKind::Interact);
                    self.panel = Some(Tab::Butler);
                }
                WorldHitAction::OpenInbox => {
                    self.audio.play(SfxKind::Interact);
                    self.open_inbox_for(None);
                }
            }
        }
    }

    fn draw_ssh_tab(&mut self, ui: &mut egui::Ui) {
        enum SessionCardAction {
            Attach(String),
            Kill(String),
        }

        let connected = self.is_connected();
        let connecting = matches!(
            self.conn_state,
            ConnectionState::Connecting | ConnectionState::Reconnecting { .. }
        );
        let status_pill = if connected {
            "TERHUBUNG"
        } else if connecting {
            "MENYAMBUNG"
        } else {
            "OFFLINE"
        };
        draw_drawer_banner(ui, "KONEKSI SERVER (SSH)", status_pill);
        ui.add_space(6.0);

        egui::ScrollArea::vertical()
            .id_salt("ssh_tab_scroll")
            .show(ui, |ui| {
                // 1) Kartu Ringkasan Status & Aksi Utama
                let (profile_label, target_summary, auth_lbl) = {
                    let p = self.current_profile();
                    let host = if p.host.trim().is_empty() {
                        "<host belum diisi>"
                    } else {
                        p.host.trim()
                    };
                    let user = if p.username.trim().is_empty() {
                        "<user>"
                    } else {
                        p.username.trim()
                    };
                    let auth = match &p.auth_mode {
                        SshAuthMode::PrivateKey { .. } => "Kunci SSH",
                        SshAuthMode::Password => "Password",
                    };
                    (
                        p.label.clone(),
                        format!("{user}@{host}:{}", p.port),
                        auth.to_owned(),
                    )
                };
                let conn_badge =
                    theme::resolve_connection_badge(&self.conn_state, self.has_configured_profile());
                let card_border = if connected {
                    theme::EMERALD_ONLINE.gamma_multiply(0.55)
                } else if connecting {
                    theme::GOLD_BORDER.gamma_multiply(0.75)
                } else {
                    theme::PANEL_HIGHLIGHT
                };

                draw_growtopia_card(ui, theme::SLOT_BG, card_border, |ui| {
                    ui.horizontal(|ui| {
                        let (dot_rect, _) = ui.allocate_exact_size(vec2(12.0, 14.0), Sense::hover());
                        theme::draw_status_shape(
                            ui.painter(),
                            dot_rect.center(),
                            8.5,
                            conn_badge.shape,
                            conn_badge.accent_color,
                        );
                        ui.label(
                            RichText::new(&profile_label)
                                .font(theme::ui_bold_font(13.5))
                                .color(theme::GOLD_TRIM),
                        );
                        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                            draw_badge_pill(ui, status_pill, conn_badge.accent_color);
                        });
                    });
                    ui.label(
                        RichText::new(format!("{target_summary}  •  Login: {auth_lbl}"))
                            .monospace()
                            .size(11.0)
                            .color(theme::TEXT_SECONDARY),
                    );

                    match &self.conn_state {
                        ConnectionState::Failed(msg) => {
                            ui.add_space(4.0);
                            draw_growtopia_card(
                                ui,
                                Color32::from_rgb(0x2E, 0x14, 0x1A),
                                theme::CRIMSON.gamma_multiply(0.8),
                                |ui| {
                                    ui.label(
                                        RichText::new(format!("Koneksi gagal: {msg}"))
                                            .size(11.5)
                                            .color(theme::CRIMSON),
                                    );
                                },
                            );
                        }
                        ConnectionState::Reconnecting {
                            attempt,
                            retry_in_secs,
                            reason,
                        } => {
                            ui.add_space(4.0);
                            draw_growtopia_card(
                                ui,
                                Color32::from_rgb(0x2B, 0x22, 0x14),
                                theme::GOLD_BORDER.gamma_multiply(0.7),
                                |ui| {
                                    ui.label(
                                        RichText::new(format!(
                                            "Menyambung ulang (#{attempt}) dalam {retry_in_secs} detik — {reason}"
                                        ))
                                        .size(11.5)
                                        .color(theme::GOLD_BORDER),
                                    );
                                },
                            );
                        }
                        _ => {}
                    }

                    ui.add_space(6.0);
                    ui.horizontal_wrapped(|ui| {
                        if connected {
                            if theme::wood_button_styled(
                                ui,
                                "Putuskan",
                                ButtonTone::Crimson,
                                false,
                                vec2(94.0, 28.0),
                                12.0,
                            )
                            .clicked()
                            {
                                self.ssh.send(SshCmd::Disconnect);
                            }
                            if theme::wood_button_styled(
                                ui,
                                "Segarkan Sesi",
                                ButtonTone::Teal,
                                false,
                                vec2(108.0, 28.0),
                                12.0,
                            )
                            .clicked()
                            {
                                self.ssh.send(SshCmd::RefreshSessions);
                            }
                            if theme::wood_button_styled(
                                ui,
                                "Shell Langsung",
                                ButtonTone::Sapphire,
                                false,
                                vec2(114.0, 28.0),
                                12.0,
                            )
                            .on_hover_text("Buka terminal SSH langsung tanpa masuk sesi tmux agen")
                            .clicked()
                            {
                                self.attach_pty_to(None);
                            }
                        } else if connecting {
                            if theme::wood_button_styled(
                                ui,
                                "Batalkan Koneksi",
                                ButtonTone::Crimson,
                                false,
                                vec2(138.0, 28.0),
                                12.0,
                            )
                            .clicked()
                            {
                                self.ssh.send(SshCmd::Disconnect);
                            }
                        } else {
                            if theme::wood_button_styled(
                                ui,
                                "Hubungkan SSH",
                                ButtonTone::Emerald,
                                false,
                                vec2(132.0, 30.0),
                                12.5,
                            )
                            .clicked()
                            {
                                self.connect_current(false);
                            }
                            if theme::wood_button_styled(
                                ui,
                                "Simpan Profil",
                                ButtonTone::Amber,
                                false,
                                vec2(112.0, 30.0),
                                12.5,
                            )
                            .clicked()
                            {
                                self.save_current_ssh_profile();
                            }
                        }
                    });
                });

                ui.add_space(8.0);

                // 2) Kartu Sesi Agen Aktif (tmux) — tampil di atas agar mudah diakses saat online
                draw_growtopia_card(ui, theme::OUTLINE, theme::PANEL_HIGHLIGHT, |ui| {
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new(format!("Sesi Agen Aktif ({})", self.sessions.len()))
                                .font(theme::ui_bold_font(13.0))
                                .color(theme::GOLD_TRIM),
                        );
                        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                            ui.label(
                                RichText::new("tmux")
                                    .monospace()
                                    .size(10.5)
                                    .color(theme::TEXT_SECONDARY),
                            );
                        });
                    });

                    if connected {
                        ui.label(
                            RichText::new("Klik 'Buka' untuk masuk terminal, atau buat sesi baru:")
                                .size(11.0)
                                .color(theme::TEXT_SECONDARY),
                        );
                        ui.add_space(4.0);
                        ui.horizontal(|ui| {
                            let avail = ui.available_width();
                            let name_w = (avail * 0.36).max(90.0);
                            let dir_w = (avail * 0.34).max(80.0);
                            ui.add(
                                egui::TextEdit::singleline(&mut self.new_session_name)
                                    .desired_width(name_w)
                                    .hint_text("nama_sesi"),
                            );
                            ui.add(
                                egui::TextEdit::singleline(&mut self.new_session_workdir)
                                    .desired_width(dir_w)
                                    .hint_text("~/workdir"),
                            );
                            if theme::wood_button_styled(
                                ui,
                                "+ Buat",
                                ButtonTone::Emerald,
                                false,
                                vec2(66.0, 26.0),
                                12.0,
                            )
                            .clicked()
                            {
                                let name = self.new_session_name.trim().to_owned();
                                let dir = self.new_session_workdir.trim().to_owned();
                                self.ssh.send(SshCmd::CreateSession { name, workdir: dir });
                                self.new_session_name.clear();
                            }
                        });
                        ui.add_space(6.0);

                        let session_rows: Vec<(String, AgentSession)> = self
                            .sessions
                            .iter()
                            .enumerate()
                            .map(|(i, s)| {
                                (self.skin_for_session(&s.session_name, i).to_owned(), s.clone())
                            })
                            .collect();

                        let mut pending_session_action: Option<SessionCardAction> = None;
                        if session_rows.is_empty() {
                            draw_growtopia_card(ui, theme::PANEL_BG, theme::PANEL_BEVEL, |ui| {
                                ui.label(
                                    RichText::new(
                                        "Belum ada sesi tmux berjalan. Isi nama sesi di atas lalu tekan '+ Buat' untuk memunculkan bot di Realm.",
                                    )
                                    .size(11.5)
                                    .color(theme::TEXT_SECONDARY),
                                );
                            });
                        } else {
                            for (skin_id, s) in session_rows {
                                let is_attached = self.attached_session.as_deref()
                                    == Some(s.session_name.as_str());
                                let s_col = status_color(s.status);
                                let card_outline = if is_attached {
                                    theme::GOLD_BORDER
                                } else {
                                    theme::PANEL_HIGHLIGHT
                                };
                                draw_growtopia_card(ui, theme::PANEL_BG, card_outline, |ui| {
                                    ui.horizontal(|ui| {
                                        self.draw_character_portrait(ui, &skin_id, 32.0);
                                        ui.vertical(|ui| {
                                            ui.horizontal(|ui| {
                                                ui.label(
                                                    RichText::new(&s.session_name)
                                                        .font(theme::ui_bold_font(12.5))
                                                        .color(if is_attached {
                                                            theme::GOLD_TRIM
                                                        } else {
                                                            theme::TEXT_PRIMARY
                                                        }),
                                                );
                                                draw_badge_pill(ui, s.status.label(), s_col);
                                            });
                                            ui.label(
                                                RichText::new(truncate_ui_text(
                                                    &format!(
                                                        "{} • {}",
                                                        s.current_command, s.current_path
                                                    ),
                                                    44,
                                                ))
                                                .monospace()
                                                .size(10.5)
                                                .color(theme::TEXT_SECONDARY),
                                            );
                                            if !s.last_line_snippet.is_empty() {
                                                ui.label(
                                                    RichText::new(truncate_ui_text(
                                                        &s.last_line_snippet,
                                                        52,
                                                    ))
                                                    .size(11.0)
                                                    .color(theme::TEXT_SECONDARY),
                                                );
                                            }
                                        });
                                        ui.with_layout(
                                            egui::Layout::right_to_left(egui::Align::Center),
                                            |ui| {
                                                if theme::terminal_mini_button(
                                                    ui,
                                                    "×",
                                                    true,
                                                    false,
                                                    Some(theme::CRIMSON_DARK),
                                                    26.0,
                                                )
                                                .on_hover_text("Hentikan / hapus sesi tmux ini")
                                                .clicked()
                                                {
                                                    pending_session_action = Some(
                                                        SessionCardAction::Kill(s.session_name.clone()),
                                                    );
                                                }
                                                if theme::terminal_mini_button(
                                                    ui,
                                                    "Buka",
                                                    true,
                                                    is_attached,
                                                    Some(theme::SAPPHIRE),
                                                    48.0,
                                                )
                                                .on_hover_text("Masuk ke terminal sesi ini")
                                                .clicked()
                                                {
                                                    pending_session_action =
                                                        Some(SessionCardAction::Attach(
                                                            s.session_name.clone(),
                                                        ));
                                                }
                                            },
                                        );
                                    });
                                });
                                ui.add_space(4.0);
                            }
                        }

                        match pending_session_action {
                            Some(SessionCardAction::Attach(name)) => {
                                self.attach_pty_to(Some(name));
                            }
                            Some(SessionCardAction::Kill(name)) => {
                                self.ssh.send(SshCmd::KillSession { name });
                            }
                            None => {}
                        }
                    } else {
                        ui.label(
                            RichText::new(
                                "Hubungkan SSH terlebih dahulu untuk melihat dan mengelola sesi tmux agen.",
                            )
                            .size(11.5)
                            .color(theme::TEXT_SECONDARY),
                        );
                    }
                });

                ui.add_space(8.0);

                // 3) Pengaturan Profil Server (otomatis terbuka saat belum terhubung, lipat saat online)
                draw_growtopia_card(ui, theme::SLOT_BG, theme::PANEL_HIGHLIGHT, |ui| {
                    egui::CollapsingHeader::new(
                        RichText::new(format!("Pengaturan Profil Server ({profile_label})"))
                            .font(theme::ui_bold_font(12.5))
                            .color(theme::GOLD_TRIM),
                    )
                    .id_salt(("ssh_profile_card", connected))
                    .default_open(!connected)
                    .show(ui, |ui| {
                        ui.add_space(4.0);
                        ui.horizontal_wrapped(|ui| {
                            let cur_label = self.current_profile().label.clone();
                            egui::ComboBox::from_id_salt("ssh_profile_combo")
                                .selected_text(cur_label)
                                .show_ui(ui, |ui| {
                                    for i in 0..self.profiles.len() {
                                        let lbl = format!(
                                            "{} ({})",
                                            self.profiles[i].label, self.profiles[i].host
                                        );
                                        if ui
                                            .selectable_value(&mut self.selected_profile, i, lbl)
                                            .clicked()
                                        {
                                            self.secret_input =
                                                config::load_secret(&self.profiles[i].id)
                                                    .unwrap_or_default();
                                            self.remember_secret = !self.secret_input.is_empty();
                                            self.prefs.last_profile_id =
                                                Some(self.profiles[i].id.clone());
                                            self.save_desktop_prefs();
                                        }
                                    }
                                });
                            if theme::terminal_mini_button(
                                ui,
                                "+ Baru",
                                true,
                                false,
                                Some(theme::TEAL_DARK),
                                56.0,
                            )
                            .clicked()
                            {
                                let n = self.profiles.len() + 1;
                                self.profiles.push(SshProfile {
                                    id: format!("profile_{n}"),
                                    label: format!("Server #{n}"),
                                    ..Default::default()
                                });
                                self.selected_profile = self.profiles.len() - 1;
                                self.secret_input.clear();
                            }
                            if self.profiles.len() > 1
                                && theme::terminal_mini_button(
                                    ui,
                                    "Hapus",
                                    true,
                                    false,
                                    Some(theme::CRIMSON_DARK),
                                    52.0,
                                )
                                .clicked()
                            {
                                let removed = self.profiles.remove(self.selected_profile);
                                config::delete_secret(&removed.id);
                                self.selected_profile =
                                    self.selected_profile.min(self.profiles.len() - 1);
                                let _ = self.store.save_profiles(&self.profiles);
                            }
                        });

                        ui.add_space(6.0);
                        {
                            let p = self.current_profile_mut();
                            let w_full = ui.available_width().max(180.0);

                            draw_field_label(ui, "Nama Profil (Tampilan)");
                            ui.add(
                                egui::TextEdit::singleline(&mut p.label)
                                    .desired_width(w_full)
                                    .hint_text("Contoh: Server Utama"),
                            );
                            ui.add_space(4.0);

                            ui.horizontal(|ui| {
                                let port_box_w = 74.0;
                                let host_w = (ui.available_width() - port_box_w - 10.0).max(120.0);
                                ui.vertical(|ui| {
                                    draw_field_label(ui, "Alamat IP / Host Tailscale");
                                    ui.add(
                                        egui::TextEdit::singleline(&mut p.host)
                                            .desired_width(host_w)
                                            .hint_text("100.x.x.x atau IP publik"),
                                    );
                                });
                                ui.vertical(|ui| {
                                    draw_field_label(ui, "Port");
                                    let mut port_u32 = p.port as u32;
                                    if ui
                                        .add(egui::DragValue::new(&mut port_u32).range(1..=65535))
                                        .changed()
                                    {
                                        p.port = port_u32 as u16;
                                    }
                                });
                            });
                            ui.add_space(4.0);

                            draw_field_label(ui, "Username SSH");
                            ui.add(
                                egui::TextEdit::singleline(&mut p.username)
                                    .desired_width(w_full)
                                    .hint_text("mis. ubuntu"),
                            );
                            ui.add_space(6.0);

                            draw_field_label(ui, "Metode Autentikasi");
                            let is_key = matches!(p.auth_mode, SshAuthMode::PrivateKey { .. });
                            ui.horizontal(|ui| {
                                if theme::terminal_mini_button(
                                    ui,
                                    "Kunci SSH (Disarankan)",
                                    true,
                                    is_key,
                                    Some(theme::PANEL_BEVEL),
                                    138.0,
                                )
                                .clicked()
                                    && !is_key
                                {
                                    p.auth_mode = SshAuthMode::PrivateKey {
                                        key_path: SshProfile::default_key_path(),
                                    };
                                }
                                if theme::terminal_mini_button(
                                    ui,
                                    "Password",
                                    true,
                                    !is_key,
                                    Some(theme::PANEL_BEVEL),
                                    82.0,
                                )
                                .clicked()
                                    && is_key
                                {
                                    p.auth_mode = SshAuthMode::Password;
                                }
                            });

                            if let SshAuthMode::PrivateKey { key_path } = &mut p.auth_mode {
                                ui.add_space(4.0);
                                draw_field_label(ui, "Lokasi File Private Key (~/.ssh/id_ed25519)");
                                ui.horizontal(|ui| {
                                    let edit_w = (ui.available_width() - 88.0).max(120.0);
                                    ui.add(
                                        egui::TextEdit::singleline(key_path)
                                            .desired_width(edit_w)
                                            .hint_text("~/.ssh/id_ed25519"),
                                    );
                                    if theme::terminal_mini_button(
                                        ui,
                                        "Pilih File...",
                                        true,
                                        false,
                                        Some(theme::TEAL_DARK),
                                        80.0,
                                    )
                                    .clicked()
                                        && let Some(picked) = rfd::FileDialog::new()
                                            .set_title("Pilih File Private Key SSH")
                                            .pick_file()
                                    {
                                        *key_path = picked.display().to_string();
                                    }
                                });
                            }
                        }

                        ui.add_space(4.0);
                        let secret_label = match self.current_profile().auth_mode {
                            SshAuthMode::PrivateKey { .. } => {
                                "Passphrase Key (kosongkan jika key tidak berpassword)"
                            }
                            SshAuthMode::Password => "Password SSH",
                        };
                        draw_field_label(ui, secret_label);
                        ui.add(
                            egui::TextEdit::singleline(&mut self.secret_input)
                                .desired_width(ui.available_width())
                                .password(true),
                        );

                        #[cfg(windows)]
                        ui.checkbox(
                            &mut self.remember_secret,
                            "Simpan aman di Windows Credential Manager",
                        );

                        ui.add_space(4.0);
                        ui.label(
                            RichText::new(
                                "Tip keamanan: koneksi baru akan memverifikasi sidik jari server (TOFU).",
                            )
                            .size(10.5)
                            .color(theme::TEXT_SECONDARY),
                        );
                        ui.add_space(6.0);
                        ui.horizontal_wrapped(|ui| {
                            if theme::wood_button_styled(
                                ui,
                                "Simpan Profil",
                                ButtonTone::Amber,
                                false,
                                vec2(114.0, 28.0),
                                12.0,
                            )
                            .clicked()
                            {
                                self.save_current_ssh_profile();
                            }
                            if !connected
                                && !connecting
                                && theme::wood_button_styled(
                                    ui,
                                    "Hubungkan Sekarang",
                                    ButtonTone::Emerald,
                                    false,
                                    vec2(144.0, 28.0),
                                    12.0,
                                )
                                .clicked()
                            {
                                self.connect_current(false);
                            }
                            if theme::wood_button_styled(
                                ui,
                                "Reset Pin Server",
                                ButtonTone::Panel,
                                false,
                                vec2(118.0, 28.0),
                                12.0,
                            )
                            .on_hover_text(
                                "Hapus sidik jari host tersimpan bila server baru di-install ulang",
                            )
                            .clicked()
                            {
                                let p = self.current_profile();
                                let _ = self.store.remove_pin(&p.host, p.port);
                                self.set_toast(
                                    format!("Host pin {}:{} dihapus.", p.host, p.port),
                                    false,
                                );
                            }
                        });
                    });
                });

                ui.add_space(8.0);

                // 4) Pengaturan Desktop, Audio & Shortcut (terlipat secara default)
                draw_growtopia_card(ui, theme::PANEL_BG, theme::PANEL_HIGHLIGHT, |ui| {
                    egui::CollapsingHeader::new(
                        RichText::new("Pengaturan Desktop, Audio & Shortcut")
                            .font(theme::ui_bold_font(12.5))
                            .color(theme::TEXT_PRIMARY),
                    )
                    .default_open(false)
                    .show(ui, |ui| {
                        ui.add_space(4.0);
                        if ui
                            .checkbox(
                                &mut self.prefs.auto_connect_ssh,
                                "Otomatis hubungkan SSH saat aplikasi dibuka",
                            )
                            .changed()
                        {
                            self.save_desktop_prefs();
                        }
                        let mut muted = self.prefs.sfx_muted;
                        if ui.checkbox(&mut muted, "Bisukan Audio SFX chiptune").changed() {
                            self.toggle_mute();
                        }
                        let mut vol = self.prefs.sfx_volume;
                        let slider_resp = ui.add_enabled(
                            !self.prefs.sfx_muted,
                            egui::Slider::new(&mut vol, 0.0..=1.0).text("Volume SFX"),
                        );
                        if slider_resp.changed() {
                            self.prefs.sfx_volume = vol;
                            self.audio.set_volume(vol);
                        }
                        if slider_resp.drag_stopped() {
                            self.save_desktop_prefs();
                        }
                        let prev_notif = self.prefs.desktop_notifications;
                        if ui
                            .checkbox(
                                &mut self.prefs.desktop_notifications,
                                "Notifikasi Toast Windows (Yggdrasil, anti-spam)",
                            )
                            .changed()
                        {
                            if self.prefs.desktop_notifications && !prev_notif {
                                self.audio.play(SfxKind::ToggleOn);
                            } else {
                                self.audio.play(SfxKind::ToggleOff);
                            }
                            self.save_desktop_prefs();
                        }
                        ui.add_space(4.0);
                        ui.horizontal_wrapped(|ui| {
                            if theme::terminal_mini_button(
                                ui,
                                "Perbarui Shortcut Desktop",
                                true,
                                false,
                                Some(theme::TEAL_DARK),
                                156.0,
                            )
                            .clicked()
                            {
                                match windows_shell::register_app_identity_and_shortcuts(true) {
                                    Ok(Some(path)) => {
                                        self.prefs.desktop_shortcut_created = true;
                                        self.prefs.last_exe_path = windows_shell::current_exe_string();
                                        self.save_desktop_prefs();
                                        self.set_toast(
                                            format!("Shortcut Desktop dibuat: {}", path.display()),
                                            false,
                                        );
                                    }
                                    Ok(None) => self.set_toast(
                                        "Shortcut Desktop hanya tersedia di Windows.",
                                        false,
                                    ),
                                    Err(e) => self.set_toast(e, true),
                                }
                            }
                            if theme::terminal_mini_button(ui, "Tes SFX", true, false, None, 62.0)
                                .clicked()
                            {
                                self.audio.play(SfxKind::AgentDone);
                            }
                            if theme::terminal_mini_button(
                                ui,
                                "Tes Notifikasi",
                                true,
                                false,
                                None,
                                92.0,
                            )
                            .clicked()
                            {
                                tray::send_notification(
                                    self.prefs.desktop_notifications,
                                    "Yggdrasil",
                                    "Notifikasi Yggdrasil aktif tanpa identitas PowerShell.",
                                );
                                self.set_toast("Notifikasi tes dikirim.", false);
                            }
                        });
                        ui.add_space(6.0);
                        ui.label(
                            RichText::new(
                                "Pintasan: WASD/Panah (Gerak) • Space (Lompat) • E/Klik Bot (Buka) • Ctrl+V (Tempel SS ke Inbox) • F11 (Layar Penuh)",
                            )
                            .size(10.5)
                            .color(theme::TEXT_SECONDARY),
                        );
                    });
                });
            });
    }

    fn draw_inbox_tab(&mut self, ui: &mut egui::Ui) {
        draw_drawer_banner(ui, "INBOX UPLOAD", "~/roxterm-inbox");
        ui.add_space(6.0);

        // 1) Dropzone card besar (klik untuk file picker atau drag-and-drop ke jendela)
        let drop_w = ui.available_width().max(180.0);
        let (d_rect, d_resp) = ui.allocate_exact_size(vec2(drop_w, 60.0), Sense::click());
        if ui.is_rect_visible(d_rect) {
            let hovered = d_resp.hovered();
            let p = ui.painter();
            p.rect_filled(d_rect, 4.0, theme::OUTLINE);
            p.rect_stroke(
                d_rect,
                4.0,
                Stroke::new(
                    1.5,
                    if hovered { theme::GOLD_BORDER } else { theme::TEAL_TRIM },
                ),
                StrokeKind::Inside,
            );
            let t1 = p.layout_no_wrap(
                "+ Pilih File atau Seret ke Jendela".to_owned(),
                theme::ui_bold_font(13.0),
                if hovered { theme::GOLD_TRIM } else { theme::GOLD_BORDER },
            );
            let t2 = p.layout_no_wrap(
                "Maks 10 file • 200 MB/file • Ctrl+V untuk tempel SS".to_owned(),
                FontId::proportional(11.0),
                theme::TEXT_SECONDARY,
            );
            let y1 = (d_rect.center().y - t1.size().y - 1.0).round();
            let y2 = (d_rect.center().y + 3.0).round();
            p.galley(
                pos2((d_rect.center().x - t1.size().x * 0.5).round(), y1),
                t1,
                theme::GOLD_TRIM,
            );
            p.galley(
                pos2((d_rect.center().x - t2.size().x * 0.5).round(), y2),
                t2,
                theme::TEXT_SECONDARY,
            );
        }
        if d_resp.clicked()
            && let Some(picked) = rfd::FileDialog::new().pick_files()
        {
            self.queue_inbox_files(picked);
        }

        ui.add_space(6.0);
        ui.horizontal_wrapped(|ui| {
            if theme::wood_button_styled(
                ui,
                "Tempel SS (Ctrl+V)",
                ButtonTone::Sapphire,
                false,
                vec2(138.0, 26.0),
                12.0,
            )
            .on_hover_text("Ambil screenshot dari clipboard Windows (Win+Shift+S) ke antrean Inbox")
            .clicked()
            {
                self.paste_clipboard_screenshot_to_inbox(true);
            }
            ui.label(
                RichText::new("Tips: Ctrl+V di mana saja otomatis mengirim SS ke Inbox")
                    .size(11.0)
                    .color(theme::TEXT_SECONDARY),
            );
        });
        ui.add_space(6.0);

        // 2) Chip Target Agen langsung (tanpa ComboBox + TextEdit ganda)
        ui.horizontal_wrapped(|ui| {
            ui.label(
                RichText::new("Agen Target:")
                    .font(theme::ui_bold_font(12.0))
                    .color(theme::GOLD_TRIM),
            );
            if self.sessions.is_empty() {
                ui.add(
                    egui::TextEdit::singleline(&mut self.inbox_target_agent)
                        .desired_width(ui.available_width().max(120.0))
                        .hint_text("nama_sesi"),
                );
            } else {
                let sessions = self.sessions.clone();
                for s in sessions {
                    let active = self.inbox_target_agent == s.session_name;
                    if theme::terminal_mini_button(
                        ui,
                        &s.session_name,
                        true,
                        active,
                        Some(theme::SLOT_BG),
                        56.0,
                    )
                    .clicked()
                    {
                        self.inbox_target_agent = s.session_name;
                    }
                }
            }
        });

        ui.add_space(6.0);

        // 3) Kartu Opsi Pengiriman
        egui::Frame::NONE
            .fill(theme::SLOT_BG)
            .corner_radius(4.0)
            .stroke(Stroke::new(1.0, theme::PANEL_HIGHLIGHT))
            .inner_margin(egui::Margin::same(8))
            .show(ui, |ui| {
                ui.set_min_width(ui.available_width());
                ui.label(
                    RichText::new("Caption & Format Prompt")
                        .font(theme::ui_bold_font(12.0))
                        .color(theme::TEXT_PRIMARY),
                );
                ui.add(
                    egui::TextEdit::singleline(&mut self.inbox_caption)
                        .desired_width(ui.available_width())
                        .hint_text("Catatan untuk agent (opsional)"),
                );
                ui.add_space(4.0);
                ui.horizontal(|ui| {
                    ui.label(RichText::new("Format:").size(12.0).color(theme::TEXT_SECONDARY));
                    if theme::terminal_mini_button(
                        ui,
                        "Path Polos",
                        true,
                        self.inbox_preset == UploadPreset::PlainPath,
                        None,
                        72.0,
                    )
                    .clicked()
                    {
                        self.inbox_preset = UploadPreset::PlainPath;
                    }
                    if theme::terminal_mini_button(
                        ui,
                        "@Path",
                        true,
                        self.inbox_preset == UploadPreset::AtPath,
                        None,
                        54.0,
                    )
                    .clicked()
                    {
                        self.inbox_preset = UploadPreset::AtPath;
                    }
                });
                ui.checkbox(
                    &mut self.inbox_send_to_chat,
                    "Kirim path ke chat tmux setelah selesai",
                );
                ui.add_enabled(
                    self.inbox_send_to_chat,
                    egui::Checkbox::new(
                        &mut self.inbox_auto_enter,
                        "Auto-Enter (otomatis ditahan saat agent WORKING/WAITING)",
                    ),
                );
            });

        // 4) Antrean File Siap Unggah
        if !self.inbox_pending_files.is_empty() {
            ui.add_space(6.0);
            ui.label(
                RichText::new(format!("Siap Diunggah ({})", self.inbox_pending_files.len()))
                    .font(theme::ui_bold_font(12.5))
                    .color(theme::GOLD_TRIM),
            );
            let mut remove_idx = None;
            for (i, p) in self.inbox_pending_files.iter().enumerate() {
                let name = p
                    .file_name()
                    .map(|n| n.to_string_lossy().into_owned())
                    .unwrap_or_default();
                let size_lbl = std::fs::metadata(p)
                    .map(|m| outbox::format_bytes(m.len()))
                    .unwrap_or_else(|_| "—".into());
                egui::Frame::NONE
                    .fill(theme::OUTLINE)
                    .corner_radius(4.0)
                    .stroke(Stroke::new(1.0, theme::PANEL_HIGHLIGHT))
                    .inner_margin(egui::Margin::symmetric(8, 5))
                    .show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        ui.horizontal(|ui| {
                            ui.label(
                                RichText::new(&name)
                                    .font(theme::ui_bold_font(12.0))
                                    .color(theme::TEXT_PRIMARY),
                            );
                            ui.label(RichText::new(size_lbl).size(11.0).color(theme::TEXT_SECONDARY));
                            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                                if theme::terminal_mini_button(
                                    ui,
                                    "×",
                                    true,
                                    false,
                                    Some(theme::CRIMSON_DARK),
                                    26.0,
                                )
                                .clicked()
                                {
                                    remove_idx = Some(i);
                                }
                            });
                        });
                    });
                ui.add_space(3.0);
            }
            if let Some(idx) = remove_idx {
                self.inbox_pending_files.remove(idx);
            }

            ui.add_space(2.0);
            ui.horizontal(|ui| {
                if theme::wood_button(ui, "+ Tambah", ButtonTone::Teal, vec2(88.0, 28.0)).clicked()
                    && let Some(picked) = rfd::FileDialog::new().pick_files()
                {
                    self.queue_inbox_files(picked);
                }
                if theme::wood_button(ui, "Bersihkan", ButtonTone::Panel, vec2(84.0, 28.0))
                    .clicked()
                {
                    self.inbox_pending_files.clear();
                }
                let can_upload = self.is_connected() && !self.inbox_target_agent.trim().is_empty();
                ui.add_enabled_ui(can_upload, |ui| {
                    let lbl = format!("Unggah ({} file)", self.inbox_pending_files.len());
                    if theme::wood_button(ui, &lbl, ButtonTone::Amber, vec2(114.0, 28.0))
                        .clicked()
                    {
                        let paths = std::mem::take(&mut self.inbox_pending_files);
                        let target = self.inbox_target_agent.trim().to_owned();
                        let status = self
                            .sessions
                            .iter()
                            .find(|s| s.session_name == target)
                            .map(|s| s.status);
                        self.ssh.send(SshCmd::UploadFiles {
                            paths,
                            target_agent: target,
                            caption: self.inbox_caption.clone(),
                            preset: self.inbox_preset,
                            send_to_chat: self.inbox_send_to_chat,
                            auto_enter: self.inbox_auto_enter,
                            agent_status: status,
                        });
                    }
                });
            });
        }

        // 5) Riwayat & Progress Card Modern
        ui.add_space(8.0);
        ui.label(
            RichText::new(format!("Riwayat & Progress ({})", self.upload_jobs.len()))
                .font(theme::ui_bold_font(12.5))
                .color(theme::GOLD_TRIM),
        );
        ui.add_space(4.0);
        egui::ScrollArea::vertical()
            .max_height(260.0)
            .show(ui, |ui| {
                if self.upload_jobs.is_empty() {
                    ui.weak("Belum ada riwayat unggahan di sesi ini.");
                }
                let mut copy_path = None;
                for job in &self.upload_jobs {
                    let col = match job.status {
                        UploadJobStatus::Done => theme::EMERALD_ONLINE,
                        UploadJobStatus::Failed => theme::CRIMSON,
                        _ => theme::GOLD_BORDER,
                    };
                    egui::Frame::NONE
                        .fill(theme::SLOT_BG)
                        .corner_radius(4.0)
                        .stroke(Stroke::new(1.0, theme::PANEL_HIGHLIGHT))
                        .inner_margin(egui::Margin::same(8))
                        .show(ui, |ui| {
                            ui.set_min_width(ui.available_width());
                            ui.horizontal(|ui| {
                                draw_badge_pill(ui, job.status.label(), col);
                                ui.label(
                                    RichText::new(&job.display_name)
                                        .font(theme::ui_bold_font(12.5))
                                        .color(theme::TEXT_PRIMARY),
                                );
                                ui.label(
                                    RichText::new(format!("@{}", job.target_agent))
                                        .size(11.0)
                                        .color(theme::TEXT_SECONDARY),
                                );
                            });
                            let frac = if job.total_bytes > 0 {
                                (job.sent_bytes as f32 / job.total_bytes as f32).clamp(0.0, 1.0)
                            } else if job.status == UploadJobStatus::Done {
                                1.0
                            } else {
                                0.0
                            };
                            ui.add(egui::ProgressBar::new(frac).text(format!(
                                "{} / {}",
                                outbox::format_bytes(job.sent_bytes),
                                outbox::format_bytes(job.total_bytes)
                            )));
                            ui.horizontal(|ui| {
                                ui.label(
                                    RichText::new(&job.note)
                                        .size(11.0)
                                        .color(theme::TEXT_SECONDARY),
                                );
                                if let Some(rp) = &job.remote_path {
                                    ui.with_layout(
                                        egui::Layout::right_to_left(egui::Align::Center),
                                        |ui| {
                                            if theme::terminal_mini_button(
                                                ui, "Salin Path", true, false, None, 68.0,
                                            )
                                            .clicked()
                                            {
                                                copy_path = Some(rp.clone());
                                            }
                                        },
                                    );
                                }
                            });
                        });
                    ui.add_space(4.0);
                }
                if let Some(p) = copy_path {
                    ui.ctx().copy_text(p);
                    self.set_toast("Path remote disalin ke clipboard.", false);
                }
            });
    }

    fn draw_outbox_tab(&mut self, ui: &mut egui::Ui) {
        draw_drawer_banner(ui, "OUTBOX FILE AGENT", "~/roxterm-outbox");
        ui.add_space(5.0);

        // Baris Aksi Atas & Breadcrumb Path yang dapat diklik
        ui.horizontal(|ui| {
            let can_up = self.is_connected() && !self.outbox_rel_path.is_empty();
            if theme::terminal_mini_button(ui, "↑ Naik", can_up, false, None, 54.0).clicked() {
                let parent = self
                    .outbox_rel_path
                    .rsplit_once('/')
                    .map(|(p, _)| p.to_owned())
                    .unwrap_or_default();
                self.trigger_outbox_browse(parent);
            }
            let can_refresh = self.is_connected() && !self.outbox_loading;
            if theme::terminal_mini_button(ui, "Refresh", can_refresh, false, Some(theme::TEAL_DARK), 64.0)
                .clicked()
            {
                self.trigger_outbox_browse(self.outbox_rel_path.clone());
            }
            if theme::terminal_mini_button(
                ui,
                "Hidden",
                self.is_connected(),
                self.outbox_show_hidden,
                None,
                56.0,
            )
            .clicked()
            {
                self.outbox_show_hidden = !self.outbox_show_hidden;
                self.trigger_outbox_browse(self.outbox_rel_path.clone());
            }
        });

        ui.add_space(4.0);

        // Breadcrumb bar
        let mut crumb_nav: Option<String> = None;
        egui::Frame::NONE
            .fill(theme::OUTLINE)
            .corner_radius(4.0)
            .stroke(Stroke::new(1.0, theme::PANEL_HIGHLIGHT))
            .inner_margin(egui::Margin::symmetric(8, 5))
            .show(ui, |ui| {
                ui.set_min_width(ui.available_width());
                ui.horizontal_wrapped(|ui| {
                    if ui
                        .selectable_label(self.outbox_rel_path.is_empty(), "~/roxterm-outbox")
                        .clicked()
                    {
                        crumb_nav = Some(String::new());
                    }
                    let mut prefix = String::new();
                    let rel = self.outbox_rel_path.clone();
                    for seg in rel.split('/').filter(|s| !s.is_empty()) {
                        if !prefix.is_empty() {
                            prefix.push('/');
                        }
                        prefix.push_str(seg);
                        ui.weak("/");
                        let is_last = prefix == rel;
                        if ui.selectable_label(is_last, seg).clicked() {
                            crumb_nav = Some(prefix.clone());
                        }
                    }
                });
            });
        if let Some(target_rel) = crumb_nav
            && self.is_connected()
        {
            self.trigger_outbox_browse(target_rel);
        }

        ui.add_space(4.0);

        // Pencarian & Folder Unduhan Tujuan
        ui.add(
            egui::TextEdit::singleline(&mut self.outbox_search)
                .desired_width(ui.available_width())
                .hint_text("Cari file atau folder..."),
        );
        ui.add_space(3.0);
        ui.horizontal(|ui| {
            ui.label(
                RichText::new(format!("Tujuan: {}", shorten_display_path(&self.download_dir)))
                    .size(11.0)
                    .color(theme::TEXT_SECONDARY),
            );
            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                if theme::terminal_mini_button(ui, "Ubah Folder", true, false, None, 80.0)
                    .clicked()
                    && let Some(dir) = rfd::FileDialog::new()
                        .set_directory(&self.download_dir)
                        .pick_folder()
                {
                    self.download_dir = dir;
                }
            });
        });

        if !self.is_connected() {
            ui.add_space(8.0);
            ui.weak("Hubungkan SSH untuk menjelajahi dan mengunduh Outbox dari server.");
            return;
        }
        if self.outbox_loading {
            ui.label(
                RichText::new("Memuat daftar Outbox...")
                    .font(theme::ui_bold_font(12.0))
                    .color(theme::GOLD_BORDER),
            );
        }

        ui.add_space(4.0);
        let query = self.outbox_search.trim().to_ascii_lowercase();
        let mut next_nav: Option<String> = None;
        let entries = self.outbox_entries.clone();

        egui::ScrollArea::vertical()
            .max_height(265.0)
            .show(ui, |ui| {
                let mut shown = 0usize;
                for entry in entries {
                    if !query.is_empty() && !entry.display_name.to_ascii_lowercase().contains(&query) {
                        continue;
                    }
                    shown += 1;
                    egui::Frame::NONE
                        .fill(theme::SLOT_BG)
                        .corner_radius(4.0)
                        .stroke(Stroke::new(1.0, theme::PANEL_HIGHLIGHT))
                        .inner_margin(egui::Margin::symmetric(8, 6))
                        .show(ui, |ui| {
                            ui.set_min_width(ui.available_width());
                            if entry.is_symlink_blocked {
                                ui.horizontal(|ui| {
                                    draw_badge_pill(ui, "[SYMLINK DIBLOKIR]", theme::CRIMSON);
                                    ui.weak(&entry.display_name);
                                });
                                return;
                            }

                            let (badge_lbl, badge_col) = outbox_entry_badge(&entry);
                            ui.horizontal(|ui| {
                                draw_badge_pill(ui, badge_lbl, badge_col);
                                if entry.is_dir {
                                    if ui
                                        .add(
                                            egui::Button::new(
                                                RichText::new(&entry.display_name)
                                                    .font(theme::ui_bold_font(12.5))
                                                    .color(theme::GOLD_TRIM),
                                            )
                                            .frame(false),
                                        )
                                        .clicked()
                                    {
                                        let next = if self.outbox_rel_path.is_empty() {
                                            entry.raw_name.clone()
                                        } else {
                                            format!("{}/{}", self.outbox_rel_path, entry.raw_name)
                                        };
                                        next_nav = Some(next);
                                    }
                                    ui.with_layout(
                                        egui::Layout::right_to_left(egui::Align::Center),
                                        |ui| {
                                            if theme::terminal_mini_button(
                                                ui,
                                                "Buka",
                                                true,
                                                false,
                                                Some(theme::WOOD_DARK),
                                                48.0,
                                            )
                                            .clicked()
                                            {
                                                let next = if self.outbox_rel_path.is_empty() {
                                                    entry.raw_name.clone()
                                                } else {
                                                    format!(
                                                        "{}/{}",
                                                        self.outbox_rel_path, entry.raw_name
                                                    )
                                                };
                                                next_nav = Some(next);
                                            }
                                        },
                                    );
                                    return;
                                }

                                ui.vertical(|ui| {
                                    ui.label(
                                        RichText::new(&entry.display_name)
                                            .font(theme::ui_bold_font(12.5))
                                            .color(theme::TEXT_PRIMARY),
                                    );
                                    ui.horizontal(|ui| {
                                        ui.label(
                                            RichText::new(outbox::format_bytes(entry.size_bytes))
                                                .size(11.0)
                                                .color(theme::TEXT_SECONDARY),
                                        );
                                        if entry.is_sensitive {
                                            draw_badge_pill(ui, "SENSITIF", theme::CRIMSON);
                                        } else if entry.is_risky {
                                            draw_badge_pill(ui, "BERISIKO", theme::AMBER_ACTION);
                                        }
                                    });
                                });

                                ui.with_layout(
                                    egui::Layout::right_to_left(egui::Align::Center),
                                    |ui| {
                                        if theme::terminal_mini_button(
                                            ui,
                                            "Unduh",
                                            true,
                                            false,
                                            Some(theme::EMERALD_DEEP),
                                            52.0,
                                        )
                                        .clicked()
                                        {
                                            self.ssh.send(SshCmd::DownloadOutboxFile {
                                                remote_path: entry.remote_path.clone(),
                                                display_name: entry.display_name.clone(),
                                                dest_dir: self.download_dir.clone(),
                                                size_bytes: entry.size_bytes,
                                            });
                                        }
                                        let can_prev = outbox::is_text_previewable(&entry.display_name)
                                            || outbox::is_image_previewable(&entry.display_name);
                                        if can_prev
                                            && theme::terminal_mini_button(
                                                ui,
                                                "Preview",
                                                true,
                                                false,
                                                Some(theme::SAPPHIRE),
                                                58.0,
                                            )
                                            .clicked()
                                        {
                                            self.ssh.send(SshCmd::PreviewOutboxFile {
                                                remote_path: entry.remote_path.clone(),
                                                display_name: entry.display_name.clone(),
                                            });
                                        }
                                    },
                                );
                            });
                        });
                    ui.add_space(4.0);
                }
                if shown == 0 && !self.outbox_loading {
                    ui.weak("Folder Outbox kosong (atau tidak ada yang cocok dengan filter).");
                }
            });
        if let Some(next) = next_nav {
            self.trigger_outbox_browse(next);
        }

        if !self.download_jobs.is_empty() {
            ui.add_space(6.0);
            ui.label(
                RichText::new(format!("Antrean Unduhan ({})", self.download_jobs.len()))
                    .font(theme::ui_bold_font(12.5))
                    .color(theme::GOLD_TRIM),
            );
            ui.add_space(3.0);
            egui::ScrollArea::vertical()
                .max_height(155.0)
                .show(ui, |ui| {
                    for job in &self.download_jobs {
                        let col = match job.status {
                            DownloadJobStatus::Done => theme::EMERALD_ONLINE,
                            DownloadJobStatus::Failed => theme::CRIMSON,
                            _ => theme::SAPPHIRE_LIGHT,
                        };
                        egui::Frame::NONE
                            .fill(theme::SLOT_BG)
                            .corner_radius(4.0)
                            .stroke(Stroke::new(1.0, theme::PANEL_HIGHLIGHT))
                            .inner_margin(egui::Margin::same(8))
                            .show(ui, |ui| {
                                ui.set_min_width(ui.available_width());
                                ui.horizontal(|ui| {
                                    draw_badge_pill(ui, job.status.label(), col);
                                    ui.label(
                                        RichText::new(&job.display_name)
                                            .font(theme::ui_bold_font(12.5))
                                            .color(theme::TEXT_PRIMARY),
                                    );
                                });
                                let frac = if job.total_bytes > 0 {
                                    (job.recv_bytes as f32 / job.total_bytes as f32).clamp(0.0, 1.0)
                                } else if job.status == DownloadJobStatus::Done {
                                    1.0
                                } else {
                                    0.0
                                };
                                ui.add(egui::ProgressBar::new(frac).text(format!(
                                    "{} / {}",
                                    outbox::format_bytes(job.recv_bytes),
                                    outbox::format_bytes(job.total_bytes)
                                )));
                                ui.horizontal(|ui| {
                                    ui.label(
                                        RichText::new(&job.note)
                                            .size(11.0)
                                            .color(theme::TEXT_SECONDARY),
                                    );
                                    if job.status == DownloadJobStatus::Done {
                                        ui.with_layout(
                                            egui::Layout::right_to_left(egui::Align::Center),
                                            |ui| {
                                                if theme::terminal_mini_button(
                                                    ui, "Buka Folder", true, false, None, 74.0,
                                                )
                                                .clicked()
                                                {
                                                    open_directory_in_os(&self.download_dir);
                                                }
                                            },
                                        );
                                    }
                                });
                            });
                        ui.add_space(4.0);
                    }
                });
        }
    }

    fn draw_butler_tab(&mut self, ui: &mut egui::Ui) {
        enum CardAction {
            ToggleComplete(String),
            DispatchOrQueue(String),
            Snooze15m(String),
            Delete(String),
        }

        let now_ms = butler::now_epoch_ms();
        let summary = butler::summarize(&self.butler_todos, &self.butler_stats, now_ms);
        let lvl = butler::compute_level_progress(self.butler_stats.total_xp);
        let mood_col = butler_mood_color(summary.mood);

        draw_drawer_banner(ui, "ROYAL BUTLER", &format!("LV.{}", lvl.level));
        ui.add_space(6.0);
        let bubble_hidden = self.prefs.ratatoskr_bubble_hidden;
        let (bubble_label, bubble_tone) = if bubble_hidden {
            ("Tampilkan Bubble Ratatoskr", ButtonTone::Emerald)
        } else {
            ("Sembunyikan Bubble Ratatoskr", ButtonTone::Wood)
        };
        if theme::wood_button(
            ui,
            bubble_label,
            bubble_tone,
            vec2(ui.available_width(), 28.0),
        )
        .clicked()
        {
            self.audio.play(SfxKind::Interact);
            self.set_ratatoskr_bubble_hidden(!bubble_hidden);
        }
        ui.add_space(6.0);

        let mut pending_action: Option<CardAction> = None;

        egui::ScrollArea::vertical()
            .id_salt("butler_tab_scroll")
            .show(ui, |ui| {
                // 1) Kartu Status Hero Royal Butler + 3 Statistik Cepat
                draw_growtopia_card(ui, theme::SLOT_BG, theme::GOLD_BORDER.gamma_multiply(0.55), |ui| {
                    ui.horizontal(|ui| {
                        self.draw_character_portrait(ui, "butler_npc", 38.0);
                        ui.vertical(|ui| {
                            ui.horizontal(|ui| {
                                ui.label(
                                    RichText::new(format!("Lv.{} {}", lvl.level, lvl.rank_title))
                                        .font(theme::ui_bold_font(13.0))
                                        .color(theme::GOLD_TRIM),
                                );
                                ui.with_layout(
                                    egui::Layout::right_to_left(egui::Align::Center),
                                    |ui| {
                                        draw_badge_pill(ui, summary.mood.badge_text(), mood_col);
                                    },
                                );
                            });
                            ui.add(
                                egui::ProgressBar::new(lvl.progress_fraction).text(format!(
                                    "{}/{} XP  •  {} Gems  •  Streak {} hari",
                                    lvl.xp_in_current_level,
                                    lvl.xp_for_next_level,
                                    self.butler_stats.total_gems,
                                    self.butler_stats.current_streak_days,
                                )),
                            );
                        });
                    });

                    ui.add_space(6.0);
                    ui.columns(3, |cols| {
                        let stats = [
                            ("Aktif", summary.pending_count, theme::GOLD_BORDER),
                            (
                                "Diproses",
                                summary.active_agent_task_count + summary.queued_count,
                                theme::SAPPHIRE_LIGHT,
                            ),
                            ("Selesai", summary.completed_count, theme::EMERALD_ONLINE),
                        ];
                        for (idx, (lbl, count, col)) in stats.into_iter().enumerate() {
                            draw_growtopia_card(&mut cols[idx], theme::OUTLINE, theme::PANEL_HIGHLIGHT, |ui| {
                                ui.vertical_centered(|ui| {
                                    ui.label(
                                        RichText::new(count.to_string())
                                            .font(theme::ui_bold_font(15.0))
                                            .color(col),
                                    );
                                    ui.label(
                                        RichText::new(lbl)
                                            .size(10.5)
                                            .color(theme::TEXT_SECONDARY),
                                    );
                                });
                            });
                        }
                    });

                    if summary.overdue_count > 0 {
                        ui.add_space(4.0);
                        draw_growtopia_card(
                            ui,
                            Color32::from_rgb(0x2E, 0x14, 0x1A),
                            theme::CRIMSON.gamma_multiply(0.8),
                            |ui| {
                                ui.label(
                                    RichText::new(format!(
                                        "⚠ {} tugas sudah melewati batas waktu!",
                                        summary.overdue_count
                                    ))
                                    .size(11.5)
                                    .color(theme::CRIMSON),
                                );
                            },
                        );
                    }

                    ui.add_space(6.0);
                    ui.horizontal_wrapped(|ui| {
                        let sync_lbl = if self.butler_syncing {
                            "Menyinkron..."
                        } else {
                            "Sync Server"
                        };
                        ui.add_enabled_ui(self.is_connected() && !self.butler_syncing, |ui| {
                            if theme::wood_button_styled(
                                ui,
                                sync_lbl,
                                ButtonTone::Teal,
                                false,
                                vec2(106.0, 26.0),
                                11.5,
                            )
                            .on_hover_text("Sinkronkan daftar tugas dengan ~/roxterm-butler di server")
                            .clicked()
                            {
                                self.trigger_butler_sync();
                            }
                        });
                        let sync_text = if self.butler_last_sync_ms > 0 {
                            format!("Sync: {}", butler::format_local_dt(self.butler_last_sync_ms))
                        } else if self.is_connected() {
                            "Belum sinkron ke ~/roxterm-butler".to_owned()
                        } else {
                            "Mode offline (tersimpan lokal)".to_owned()
                        };
                        ui.label(
                            RichText::new(sync_text)
                                .size(10.5)
                                .color(theme::TEXT_SECONDARY),
                        );
                    });
                });

                ui.add_space(8.0);

                // 2) Kartu Tambah Tugas Baru (cepat & ramah pengguna)
                draw_growtopia_card(ui, theme::PANEL_BG, theme::PANEL_HIGHLIGHT, |ui| {
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("Tambah Tugas Baru")
                                .font(theme::ui_bold_font(12.5))
                                .color(theme::GOLD_TRIM),
                        );
                        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                            ui.label(
                                RichText::new("To-Do atau Delegasi ke Agen")
                                    .size(10.5)
                                    .color(theme::TEXT_SECONDARY),
                            );
                        });
                    });
                    ui.add_space(4.0);

                    let w_full = ui.available_width().max(180.0);
                    draw_field_label(ui, "Judul Tugas");
                    ui.add(
                        egui::TextEdit::singleline(&mut self.butler_new_title)
                            .desired_width(w_full)
                            .hint_text("Contoh: Periksa log error server atau rapikan UI"),
                    );
                    ui.add_space(4.0);

                    draw_field_label(ui, "Instruksi Agen / Catatan Tambahan (opsional)");
                    ui.add(
                        egui::TextEdit::singleline(&mut self.butler_new_notes)
                            .desired_width(w_full)
                            .hint_text("Detail yang akan dikirim jika didelegasikan ke agen"),
                    );
                    ui.add_space(5.0);

                    ui.horizontal_wrapped(|ui| {
                        ui.label(
                            RichText::new("Prioritas:")
                                .font(theme::ui_bold_font(11.5))
                                .color(theme::TEXT_SECONDARY),
                        );
                        for (prio, tint) in [
                            (TodoPriority::Low, theme::PANEL_BEVEL),
                            (TodoPriority::Normal, theme::SAPPHIRE),
                            (TodoPriority::High, theme::CRIMSON_DARK),
                        ] {
                            let active = self.butler_new_priority == prio;
                            if theme::terminal_mini_button(
                                ui,
                                prio.label(),
                                true,
                                active,
                                Some(tint),
                                56.0,
                            )
                            .clicked()
                            {
                                self.butler_new_priority = prio;
                            }
                        }
                    });
                    ui.add_space(4.0);

                    ui.horizontal_wrapped(|ui| {
                        draw_field_label(ui, "Tempo:");
                        egui::ComboBox::from_id_salt("butler_due_combo")
                            .selected_text(due_preset_label(self.butler_new_due_preset))
                            .show_ui(ui, |ui| {
                                for idx in 0..=3 {
                                    ui.selectable_value(
                                        &mut self.butler_new_due_preset,
                                        idx,
                                        due_preset_label(idx),
                                    );
                                }
                            });
                        draw_field_label(ui, "Kirim ke Agen:");
                        let sel = if self.butler_new_agent.trim().is_empty() {
                            "(Catatan saja)".to_owned()
                        } else {
                            self.butler_new_agent.clone()
                        };
                        egui::ComboBox::from_id_salt("butler_agent_combo")
                            .selected_text(sel)
                            .show_ui(ui, |ui| {
                                ui.selectable_value(
                                    &mut self.butler_new_agent,
                                    String::new(),
                                    "(Catatan saja)",
                                );
                                for s in &self.sessions {
                                    ui.selectable_value(
                                        &mut self.butler_new_agent,
                                        s.session_name.clone(),
                                        &s.session_name,
                                    );
                                }
                            });
                    });
                    ui.add_space(6.0);

                    ui.horizontal_wrapped(|ui| {
                        let add_clicked = theme::wood_button_styled(
                            ui,
                            "+ Simpan Tugas",
                            ButtonTone::Amber,
                            false,
                            vec2(122.0, 28.0),
                            12.0,
                        )
                        .clicked();
                        let has_valid_agent =
                            butler::sanitize_linked_agent(Some(&self.butler_new_agent)).is_some();
                        let mut dispatch_clicked = false;
                        ui.add_enabled_ui(has_valid_agent, |ui| {
                            if theme::wood_button_styled(
                                ui,
                                "Simpan & Jalankan",
                                ButtonTone::Emerald,
                                false,
                                vec2(138.0, 28.0),
                                12.0,
                            )
                            .on_disabled_hover_text(
                                "Pilih sesi agen terlebih dahulu untuk mengirim tugas langsung",
                            )
                            .clicked()
                            {
                                dispatch_clicked = true;
                            }
                        });
                        if add_clicked || dispatch_clicked {
                            let title = butler::sanitize_title(&self.butler_new_title);
                            if title.is_empty() {
                                self.set_toast("Judul tugas tidak boleh kosong.", true);
                            } else {
                                let notes = butler::sanitize_notes(&self.butler_new_notes);
                                let linked_agent =
                                    butler::sanitize_linked_agent(Some(&self.butler_new_agent));
                                if dispatch_clicked && linked_agent.is_none() {
                                    self.set_toast("Nama sesi agen tmux tidak valid.", true);
                                } else {
                                    let due_at = due_preset_offset_ms(self.butler_new_due_preset)
                                        .map(|off| now_ms + off);
                                    let new_id = butler::new_todo_id(now_ms);
                                    let item = ButlerTodoItem {
                                        id: new_id.clone(),
                                        title,
                                        notes,
                                        priority: self.butler_new_priority,
                                        due_at_epoch_ms: due_at,
                                        created_at_epoch_ms: now_ms,
                                        linked_agent,
                                        task_status: ButlerTaskStatus::Todo,
                                        updated_at_epoch_ms: now_ms,
                                        ..Default::default()
                                    };
                                    self.butler_todos.insert(0, item.clone());
                                    self.persist_butler_item(&item);
                                    self.butler_new_title.clear();
                                    self.butler_new_notes.clear();
                                    self.butler_new_due_preset = 0;
                                    if dispatch_clicked {
                                        self.dispatch_or_queue_butler_item(&new_id);
                                    } else {
                                        self.set_toast("Tugas Butler ditambahkan.", false);
                                    }
                                }
                            }
                        }
                    });
                });

                ui.add_space(8.0);

                // 3) Baris Filter & Daftar Tugas
                let sorted = butler::sort_todos(&self.butler_todos, now_ms);
                let filtered = butler::filter_todos(&sorted, self.butler_filter);
                ui.horizontal_wrapped(|ui| {
                    for f in [
                        ButlerTodoFilter::Pending,
                        ButlerTodoFilter::Reminders,
                        ButlerTodoFilter::Queue,
                        ButlerTodoFilter::Done,
                        ButlerTodoFilter::All,
                    ] {
                        let active = self.butler_filter == f;
                        if theme::terminal_mini_button(
                            ui,
                            f.label(),
                            true,
                            active,
                            Some(theme::SLOT_BG),
                            54.0,
                        )
                        .clicked()
                        {
                            self.butler_filter = f;
                        }
                    }
                    ui.label(
                        RichText::new(format!("({} tugas)", filtered.len()))
                            .size(11.0)
                            .color(theme::TEXT_SECONDARY),
                    );
                });
                ui.add_space(6.0);

                if filtered.is_empty() {
                    draw_growtopia_card(ui, theme::OUTLINE, theme::PANEL_HIGHLIGHT, |ui| {
                        ui.label(
                            RichText::new(
                                "Belum ada tugas pada kategori ini. Tambahkan tugas baru di atas untuk memulai.",
                            )
                            .size(11.5)
                            .color(theme::TEXT_SECONDARY),
                        );
                    });
                } else {
                    for item in &filtered {
                        let status_col = task_status_color(item.task_status);
                        let card_border = if item.completed {
                            theme::PANEL_BEVEL
                        } else if butler::is_overdue(item, now_ms) {
                            theme::CRIMSON.gamma_multiply(0.8)
                        } else {
                            theme::PANEL_HIGHLIGHT
                        };
                        draw_growtopia_card(ui, theme::OUTLINE, card_border, |ui| {
                            ui.horizontal(|ui| {
                                let mut done = item.completed;
                                if ui.checkbox(&mut done, "").changed() {
                                    pending_action = Some(CardAction::ToggleComplete(item.id.clone()));
                                }
                                let p_col = match item.priority {
                                    TodoPriority::High => theme::CRIMSON,
                                    TodoPriority::Normal => theme::SAPPHIRE_LIGHT,
                                    TodoPriority::Low => theme::TEXT_SECONDARY,
                                };
                                draw_badge_pill(ui, item.priority.label(), p_col);
                                if item.completed {
                                    ui.label(
                                        RichText::new(&item.title)
                                            .strikethrough()
                                            .size(12.5)
                                            .color(theme::TEXT_SECONDARY),
                                    );
                                } else {
                                    ui.label(
                                        RichText::new(&item.title)
                                            .font(theme::ui_bold_font(12.5))
                                            .color(theme::TEXT_PRIMARY),
                                    );
                                }
                                ui.with_layout(
                                    egui::Layout::right_to_left(egui::Align::Center),
                                    |ui| {
                                        let badge = if item.task_status == ButlerTaskStatus::Queued
                                            && let Some(pos) = item.queue_position
                                        {
                                            format!("Antre #{pos}")
                                        } else {
                                            item.task_status.label().to_owned()
                                        };
                                        draw_badge_pill(ui, &badge, status_col);
                                    },
                                );
                            });

                            if !item.notes.is_empty() {
                                ui.add_space(2.0);
                                ui.label(
                                    RichText::new(&item.notes)
                                        .size(11.5)
                                        .color(theme::TEXT_SECONDARY),
                                );
                            }

                            if item.linked_agent.is_some() || item.due_at_epoch_ms.is_some() {
                                ui.add_space(3.0);
                                ui.horizontal_wrapped(|ui| {
                                    if let Some(agent) = &item.linked_agent {
                                        draw_badge_pill(
                                            ui,
                                            &format!("@{agent}"),
                                            theme::SAPPHIRE_LIGHT,
                                        );
                                    }
                                    if let Some(due) = item.due_at_epoch_ms {
                                        let due_col = if butler::is_overdue(item, now_ms) {
                                            theme::CRIMSON
                                        } else {
                                            theme::GOLD_BORDER
                                        };
                                        ui.label(
                                            RichText::new(format!(
                                                "Tempo: {}",
                                                butler::format_relative_due_short(due, now_ms)
                                            ))
                                            .size(11.0)
                                            .color(due_col),
                                        );
                                    }
                                });
                            }

                            ui.add_space(4.0);
                            ui.horizontal_wrapped(|ui| {
                                if !item.completed {
                                    if item.task_status == ButlerTaskStatus::AwaitingConfirm
                                        && theme::terminal_mini_button(
                                            ui,
                                            "Konfirmasi (+XP)",
                                            true,
                                            false,
                                            Some(theme::EMERALD_DEEP),
                                            110.0,
                                        )
                                        .clicked()
                                    {
                                        pending_action =
                                            Some(CardAction::ToggleComplete(item.id.clone()));
                                    }
                                    if item.linked_agent.is_some() {
                                        let send_lbl = match item.task_status {
                                            ButlerTaskStatus::InProgress => "Kirim Ulang",
                                            ButlerTaskStatus::Queued => "Coba Kirim",
                                            _ => "Kirim ke Agen",
                                        };
                                        if theme::terminal_mini_button(
                                            ui,
                                            send_lbl,
                                            true,
                                            false,
                                            Some(theme::SAPPHIRE),
                                            88.0,
                                        )
                                        .clicked()
                                        {
                                            pending_action =
                                                Some(CardAction::DispatchOrQueue(item.id.clone()));
                                        }
                                    }
                                    if theme::terminal_mini_button(
                                        ui,
                                        "Tunda +15m",
                                        true,
                                        false,
                                        None,
                                        76.0,
                                    )
                                    .on_hover_text("Tunda pengingat 15 menit lagi")
                                    .clicked()
                                    {
                                        pending_action = Some(CardAction::Snooze15m(item.id.clone()));
                                    }
                                } else if theme::terminal_mini_button(
                                    ui,
                                    "Buka Lagi",
                                    true,
                                    false,
                                    None,
                                    74.0,
                                )
                                .clicked()
                                {
                                    pending_action =
                                        Some(CardAction::ToggleComplete(item.id.clone()));
                                }
                                ui.with_layout(
                                    egui::Layout::right_to_left(egui::Align::Center),
                                    |ui| {
                                        if theme::terminal_mini_button(
                                            ui,
                                            "Hapus",
                                            true,
                                            false,
                                            Some(theme::CRIMSON_DARK),
                                            54.0,
                                        )
                                        .clicked()
                                        {
                                            pending_action = Some(CardAction::Delete(item.id.clone()));
                                        }
                                    },
                                );
                            });
                        });
                        ui.add_space(4.0);
                    }
                }

                ui.add_space(8.0);

                // 4) Pengaturan Briefing & Cadangan Data (terlipat agar panel utama ringkas)
                draw_growtopia_card(ui, theme::SLOT_BG, theme::PANEL_HIGHLIGHT, |ui| {
                    egui::CollapsingHeader::new(
                        RichText::new("Pengaturan Briefing & Cadangan JSON")
                            .font(theme::ui_bold_font(12.5))
                            .color(theme::TEXT_PRIMARY),
                    )
                    .default_open(false)
                    .show(ui, |ui| {
                        ui.add_space(4.0);
                        let mut briefing_changed = false;
                        ui.horizontal(|ui| {
                            if ui
                                .checkbox(&mut self.butler_briefing.enabled, "Briefing harian jam")
                                .changed()
                            {
                                briefing_changed = true;
                            }
                            if ui
                                .add(
                                    egui::DragValue::new(&mut self.butler_briefing.hour)
                                        .range(0..=23),
                                )
                                .changed()
                            {
                                briefing_changed = true;
                            }
                            ui.label(":");
                            if ui
                                .add(
                                    egui::DragValue::new(&mut self.butler_briefing.minute)
                                        .range(0..=59),
                                )
                                .changed()
                            {
                                briefing_changed = true;
                            }
                        });
                        if briefing_changed
                            && let Some(store) = &self.butler_store
                            && let Err(e) = store.save_briefing(&self.butler_briefing)
                        {
                            self.set_toast(e, true);
                        }

                        ui.add_space(6.0);
                        ui.horizontal_wrapped(|ui| {
                            if theme::terminal_mini_button(
                                ui,
                                "Ekspor JSON",
                                true,
                                false,
                                Some(theme::TEAL_DARK),
                                92.0,
                            )
                            .clicked()
                                && let Some(path) = rfd::FileDialog::new()
                                    .set_file_name("yggdrasil-butler-backup.json")
                                    .save_file()
                            {
                                match butler::encode_bundle(&self.local_butler_bundle(now_ms))
                                    .and_then(|json| {
                                        std::fs::write(&path, json)
                                            .map_err(|e| format!("Gagal menulis JSON: {e}"))
                                    }) {
                                    Ok(()) => self.set_toast("Cadangan JSON Butler diekspor.", false),
                                    Err(e) => self.set_toast(e, true),
                                }
                            }
                            if theme::terminal_mini_button(
                                ui,
                                "Impor JSON",
                                true,
                                false,
                                Some(theme::PANEL_BEVEL),
                                92.0,
                            )
                            .clicked()
                                && let Some(path) = rfd::FileDialog::new()
                                    .add_filter("JSON", &["json"])
                                    .pick_file()
                            {
                                match std::fs::metadata(&path)
                                    .map_err(|e| format!("Gagal membaca metadata berkas: {e}"))
                                    .and_then(|meta| {
                                        if meta.len() > butler::MAX_BACKUP_BYTES as u64 {
                                            Err("Ukuran berkas JSON melebihi batas aman 1 MB.".into())
                                        } else {
                                            std::fs::read_to_string(&path)
                                                .map_err(|e| format!("Gagal membaca berkas: {e}"))
                                        }
                                    })
                                    .and_then(|raw| butler::decode_bundle(&raw))
                                {
                                    Ok(imported) => {
                                        let (merged_items, imported_n) = butler::merge_items_lww(
                                            &self.butler_todos,
                                            &imported.items,
                                        );
                                        self.butler_todos = merged_items;
                                        self.butler_stats = butler::merge_stats_monotone(
                                            &self.butler_stats,
                                            &imported.stats,
                                        );
                                        if let Some(store) = &mut self.butler_store
                                            && let Err(e) = store.replace_all(
                                                &self.butler_todos,
                                                &self.butler_stats,
                                                &self.butler_briefing,
                                            )
                                        {
                                            self.set_toast(e, true);
                                        } else {
                                            self.set_toast(
                                                format!(
                                                    "Impor Butler sukses ({imported_n} item baru/diperbarui)."
                                                ),
                                                false,
                                            );
                                        }
                                    }
                                    Err(e) => self.set_toast(e, true),
                                }
                            }
                        });
                    });
                });
            });

        match pending_action {
            Some(CardAction::ToggleComplete(id)) => self.toggle_butler_complete(&id),
            Some(CardAction::DispatchOrQueue(id)) => self.dispatch_or_queue_butler_item(&id),
            Some(CardAction::Snooze15m(id)) => {
                if let Some(idx) = self.butler_todos.iter().position(|t| t.id == id) {
                    let base = self.butler_todos[idx]
                        .due_at_epoch_ms
                        .unwrap_or(now_ms)
                        .max(now_ms);
                    self.butler_todos[idx].due_at_epoch_ms = Some(base + butler::SNOOZE_15_MIN_MS);
                    self.butler_todos[idx].last_notified_due_at_ms = None;
                    self.butler_todos[idx].updated_at_epoch_ms = now_ms;
                    let saved = self.butler_todos[idx].clone();
                    self.persist_butler_item(&saved);
                    self.set_toast("Reminder ditunda +15 menit.", false);
                }
            }
            Some(CardAction::Delete(id)) => {
                self.butler_todos.retain(|t| t.id != id);
                if let Some(store) = &self.butler_store
                    && let Err(e) = store.delete_item(&id)
                {
                    self.set_toast(e, true);
                } else {
                    self.set_toast("Tugas Butler dihapus.", false);
                }
            }
            None => {}
        }
    }

    fn draw_panel(&mut self, ui: &mut egui::Ui) {
        let Some(tab) = self.panel else { return };
        egui::Panel::right("feature_panel")
            .resizable(true)
            .default_size(430.0)
            .frame(egui::Frame::NONE.fill(theme::PANEL_BG).inner_margin(egui::Margin::same(10)))
            .show(ui, |ui| {
                let outer_rect = ui.max_rect().expand(10.0);
                ui.painter().line_segment(
                    [outer_rect.left_top(), outer_rect.left_bottom()],
                    Stroke::new(1.5, theme::GOLD_BORDER.gamma_multiply(0.5)),
                );
                ui.horizontal(|ui| {
                    for t in [Tab::Ssh, Tab::Inbox, Tab::Outbox, Tab::Butler] {
                        if theme::terminal_mini_button(ui, t.label(), true, tab == t, None, 54.0)
                            .clicked()
                        {
                            self.panel = Some(t);
                        }
                    }
                    ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                        if theme::terminal_mini_button(ui, "×", true, false, None, 28.0)
                            .on_hover_text("Tutup panel kanan")
                            .clicked()
                        {
                            self.panel = None;
                        }
                    });
                });
                ui.add_space(6.0);
                let div_y = ui.cursor().top();
                ui.painter().line_segment(
                    [pos2(outer_rect.left() + 8.0, div_y), pos2(outer_rect.right() - 8.0, div_y)],
                    Stroke::new(1.0, theme::GOLD_BORDER.gamma_multiply(0.35)),
                );
                ui.add_space(6.0);
                match tab {
                    Tab::Ssh => self.draw_ssh_tab(ui),
                    Tab::Inbox => self.draw_inbox_tab(ui),
                    Tab::Outbox => self.draw_outbox_tab(ui),
                    Tab::Butler => self.draw_butler_tab(ui),
                }
            });
    }

    fn draw_menu_kerajaan(&mut self, ctx: &egui::Context) {
        if !self.menu_open {
            return;
        }
        let conn_badge = theme::resolve_connection_badge(&self.conn_state, self.has_configured_profile());
        let active_uploads = self
            .upload_jobs
            .iter()
            .filter(|j| !matches!(j.status, UploadJobStatus::Done | UploadJobStatus::Failed))
            .count();
        let butler_summary =
            butler::summarize(&self.butler_todos, &self.butler_stats, butler::now_epoch_ms());

        let mut close_menu = false;
        egui::Window::new("MENU KERAJAAN")
            .collapsible(false)
            .resizable(false)
            .default_width(280.0)
            .anchor(Align2::RIGHT_TOP, [-12.0, 56.0])
            .show(ctx, |ui| {
                egui::ScrollArea::vertical().max_height(460.0).show(ui, |ui| {
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new(conn_badge.label)
                                .monospace()
                                .size(11.5)
                                .color(conn_badge.accent_color),
                        );
                    });

                    if !self.sessions.is_empty() {
                        ui.separator();
                        ui.label(
                            RichText::new(format!("PINTASAN AGEN ({})", self.sessions.len()))
                                .font(theme::pixel_font(12.5))
                                .color(theme::GOLD_BORDER),
                        );
                        let sessions = self.sessions.clone();
                        for s in sessions {
                            let cue = theme::resolve_agent_status_cue(s.status);
                            let lbl = format!("[{}] {}  ({})", cue.symbol, s.session_name, cue.short_badge);
                            if theme::wood_button_styled(
                                ui,
                                &lbl,
                                ButtonTone::Slot,
                                false,
                                vec2(256.0, 28.0),
                                13.5,
                            )
                            .clicked()
                            {
                                self.modal_bot_session = Some(s.session_name);
                                self.kill_confirm_session = None;
                                close_menu = true;
                            }
                        }
                    }

                    ui.separator();
                    let w = vec2(256.0, 30.0);
                    if theme::wood_button(ui, "Home (White Door)", ButtonTone::Emerald, w).clicked() {
                        self.respawn_to_home();
                        close_menu = true;
                    }
                    if theme::wood_button(ui, "+ Agen Baru", ButtonTone::Amber, w).clicked() {
                        if self.is_connected() {
                            self.create_session_modal = true;
                        } else {
                            self.panel = Some(Tab::Ssh);
                        }
                        close_menu = true;
                    }
                    if theme::wood_button(
                        ui,
                        &format!("Ransel Roster ({})", self.sessions.len()),
                        ButtonTone::Teal,
                        w,
                    )
                    .clicked()
                    {
                        self.roster_modal = true;
                        close_menu = true;
                    }
                    let upload_lbl = if active_uploads > 0 {
                        format!("Antrean & Riwayat Upload ({active_uploads})")
                    } else {
                        "Antrean & Riwayat Upload".to_owned()
                    };
                    if theme::wood_button(ui, &upload_lbl, ButtonTone::Wood, w).clicked() {
                        self.open_inbox_for(None);
                        close_menu = true;
                    }
                    if theme::wood_button(ui, "Outbox File Agent", ButtonTone::Teal, w).clicked() {
                        self.open_outbox_panel();
                        close_menu = true;
                    }
                    let butler_lbl = if butler_summary.overdue_count > 0 {
                        format!("To-Do Butler ({} telat!)", butler_summary.overdue_count)
                    } else if butler_summary.pending_count > 0 {
                        format!("To-Do Butler ({})", butler_summary.pending_count)
                    } else {
                        "To-Do Butler".to_owned()
                    };
                    let butler_tone = if butler_summary.overdue_count > 0 {
                        ButtonTone::Crimson
                    } else {
                        ButtonTone::Slot
                    };
                    if theme::wood_button(ui, &butler_lbl, butler_tone, w).clicked() {
                        self.panel = Some(Tab::Butler);
                        close_menu = true;
                    }
                    if !self.is_connected()
                        && self.has_configured_profile()
                        && theme::wood_button(ui, "Sambung Ulang SSH", ButtonTone::Emerald, w).clicked()
                    {
                        self.connect_current(false);
                        close_menu = true;
                    }
                    if theme::wood_button(ui, "Login / Settings SSH", ButtonTone::Wood, w).clicked() {
                        self.panel = Some(Tab::Ssh);
                        close_menu = true;
                    }
                    let hdr_lbl = if self.prefs.world_header_hidden {
                        "Tampilkan Header"
                    } else {
                        "Sembunyikan Header"
                    };
                    if theme::wood_button(ui, hdr_lbl, ButtonTone::Panel, w).clicked() {
                        self.prefs.world_header_hidden = !self.prefs.world_header_hidden;
                        self.save_desktop_prefs();
                        close_menu = true;
                    }
                    if theme::wood_button(ui, "Tutup Menu", ButtonTone::Panel, w).clicked() {
                        close_menu = true;
                    }
                });
            });
        if close_menu {
            self.menu_open = false;
        }
    }

    fn draw_modals(&mut self, ctx: &egui::Context) {
        self.draw_menu_kerajaan(ctx);

        // Modal Bot Interact (parity dengan BotInteractModalDialog Android)
        if let Some(session_name) = self.modal_bot_session.clone() {
            let maybe_agent = self
                .sessions
                .iter()
                .find(|s| s.session_name == session_name)
                .cloned();
            if let Some(agent) = maybe_agent {
                let cue = theme::resolve_agent_status_cue(agent.status);
                let booth_idx = self
                    .sessions
                    .iter()
                    .position(|s| s.session_name == agent.session_name)
                    .unwrap_or(0);
                let current_skin = self.skin_for_session(&agent.session_name, booth_idx).to_owned();
                let mut draft_skin = current_skin.clone();
                let mut skin_changed = false;
                let mut dismiss = false;
                egui::Window::new(format!("{} [{}]", agent.session_name, cue.short_badge))
                    .collapsible(false)
                    .resizable(false)
                    .default_width(420.0)
                    .anchor(Align2::CENTER_CENTER, [0.0, 0.0])
                    .show(ctx, |ui| {
                        ui.horizontal(|ui| {
                            self.draw_character_portrait(ui, &current_skin, 40.0);
                            ui.vertical(|ui| {
                                ui.label(
                                    RichText::new(format!(
                                        "Status: {} • Cmd: {}",
                                        cue.semantic_label, agent.current_command
                                    ))
                                    .font(theme::ui_bold_font(12.0))
                                    .color(cue.accent_color),
                                );
                                ui.label(
                                    RichText::new(format!(
                                        "Win: {} • Client: {} • Dir: {}",
                                        agent.window_count,
                                        agent.attached_clients,
                                        agent.current_path
                                    ))
                                    .monospace()
                                    .size(11.0)
                                    .color(theme::TEXT_SECONDARY),
                                );
                            });
                        });

                        ui.add_space(4.0);
                        ui.label(
                            RichText::new("Tampilan Bot:")
                                .font(theme::ui_bold_font(11.5))
                                .color(theme::GOLD_TRIM),
                        );
                        skin_changed = self.draw_skin_picker(ui, &mut draft_skin);

                        egui::Frame::NONE
                            .fill(theme::OUTLINE)
                            .stroke(Stroke::new(1.5, cue.accent_color))
                            .inner_margin(egui::Margin::same(8))
                            .show(ui, |ui| {
                                let lines = theme::format_bubble_snippet_lines(
                                    &agent.last_line_snippet,
                                    agent.status,
                                );
                                for l in lines {
                                    ui.monospace(l);
                                }
                            });

                        ui.add_space(4.0);
                        if theme::wood_button(
                            ui,
                            "Masuk Door / Buka Terminal",
                            ButtonTone::Emerald,
                            vec2(396.0, 36.0),
                        )
                        .clicked()
                        {
                            self.attach_pty_to(Some(agent.session_name.clone()));
                            dismiss = true;
                        }

                        ui.add_space(4.0);
                        ui.horizontal(|ui| {
                            if theme::wood_button(ui, "Y", ButtonTone::Emerald, vec2(88.0, 30.0))
                                .clicked()
                            {
                                self.send_quick_reply(agent.session_name.clone(), "y".into(), true);
                            }
                            if theme::wood_button(ui, "N", ButtonTone::Crimson, vec2(88.0, 30.0))
                                .clicked()
                            {
                                self.send_quick_reply(agent.session_name.clone(), "n".into(), true);
                            }
                            if theme::wood_button(ui, "Enter", ButtonTone::Sapphire, vec2(96.0, 30.0))
                                .clicked()
                            {
                                self.send_quick_reply(
                                    agent.session_name.clone(),
                                    String::new(),
                                    true,
                                );
                            }
                            if theme::wood_button(ui, "Ctrl+C", ButtonTone::Amber, vec2(96.0, 30.0))
                                .clicked()
                            {
                                self.send_quick_reply(
                                    agent.session_name.clone(),
                                    "\u{0003}".into(),
                                    false,
                                );
                            }
                        });

                        ui.horizontal(|ui| {
                            let edit_resp = ui.add(
                                egui::TextEdit::singleline(&mut self.quick_reply_draft)
                                    .desired_width(310.0)
                                    .hint_text(format!("Kirim perintah ke {}...", agent.session_name)),
                            );
                            let enter_hit =
                                edit_resp.lost_focus() && ui.input(|i| i.key_pressed(Key::Enter));
                            let send_hit = theme::wood_button(
                                ui,
                                "Kirim",
                                ButtonTone::Amber,
                                vec2(78.0, 28.0),
                            )
                            .clicked();
                            if (enter_hit || send_hit) && !self.quick_reply_draft.trim().is_empty() {
                                let text = std::mem::take(&mut self.quick_reply_draft);
                                self.send_quick_reply(agent.session_name.clone(), text, true);
                            }
                        });

                        ui.horizontal(|ui| {
                            if theme::wood_button(
                                ui,
                                "Lampir File (Inbox)",
                                ButtonTone::Teal,
                                vec2(194.0, 30.0),
                            )
                            .clicked()
                            {
                                self.open_inbox_for(Some(agent.session_name.clone()));
                                dismiss = true;
                            }
                            if theme::wood_button(
                                ui,
                                "Outbox Agent",
                                ButtonTone::Wood,
                                vec2(194.0, 30.0),
                            )
                            .clicked()
                            {
                                self.open_outbox_panel();
                                dismiss = true;
                            }
                        });

                        ui.separator();
                        ui.horizontal(|ui| {
                            let confirming = self.kill_confirm_session.as_deref()
                                == Some(agent.session_name.as_str());
                            if confirming {
                                if theme::wood_button(
                                    ui,
                                    "Konfirmasi Hentikan Sesi!",
                                    ButtonTone::Crimson,
                                    vec2(220.0, 30.0),
                                )
                                .clicked()
                                {
                                    self.ssh.send(SshCmd::KillSession {
                                        name: agent.session_name.clone(),
                                    });
                                    dismiss = true;
                                }
                            } else if theme::wood_button(
                                ui,
                                "Hentikan Sesi (Kill)",
                                ButtonTone::Crimson,
                                vec2(180.0, 30.0),
                            )
                            .clicked()
                            {
                                self.kill_confirm_session = Some(agent.session_name.clone());
                            }
                            ui.with_layout(
                                egui::Layout::right_to_left(egui::Align::Center),
                                |ui| {
                                    if theme::wood_button(
                                        ui,
                                        "Tutup",
                                        ButtonTone::Panel,
                                        vec2(84.0, 30.0),
                                    )
                                    .clicked()
                                    {
                                        dismiss = true;
                                    }
                                },
                            );
                        });
                    });
                if skin_changed {
                    self.prefs
                        .session_skins
                        .insert(agent.session_name.clone(), draft_skin);
                    self.save_desktop_prefs();
                    self.audio.play(SfxKind::KeyTick);
                }
                if dismiss {
                    self.modal_bot_session = None;
                    self.kill_confirm_session = None;
                }
            } else {
                self.modal_bot_session = None;
                self.kill_confirm_session = None;
            }
        }

        // Modal + Agen Baru
        if self.create_session_modal {
            let mut close = false;
            let mut draft_skin = self.new_session_skin.clone();
            egui::Window::new("+ BUAT SESI AGEN TMUX BARU")
                .collapsible(false)
                .resizable(false)
                .default_width(380.0)
                .anchor(Align2::CENTER_CENTER, [0.0, 0.0])
                .show(ctx, |ui| {
                    ui.label("Nama Sesi (huruf/angka/_/-/.):");
                    ui.text_edit_singleline(&mut self.new_session_name);
                    ui.label("Direktori Kerja:");
                    ui.text_edit_singleline(&mut self.new_session_workdir);
                    ui.add_space(6.0);
                    ui.label(
                        RichText::new("Pilih Skin Bot:")
                            .font(theme::ui_bold_font(12.0))
                            .color(theme::GOLD_TRIM),
                    );
                    if self.draw_skin_picker(ui, &mut draft_skin) {
                        self.new_session_skin = draft_skin;
                    }
                    ui.add_space(8.0);
                    ui.horizontal(|ui| {
                        if theme::wood_button(
                            ui,
                            "Buat Sesi",
                            ButtonTone::Amber,
                            vec2(130.0, 30.0),
                        )
                        .clicked()
                        {
                            let name = self.new_session_name.trim().to_owned();
                            let workdir = self.new_session_workdir.trim().to_owned();
                            if !name.is_empty() {
                                self.prefs
                                    .session_skins
                                    .insert(name.clone(), self.new_session_skin.clone());
                                self.save_desktop_prefs();
                            }
                            self.ssh.send(SshCmd::CreateSession { name, workdir });
                            self.new_session_name.clear();
                            close = true;
                        }
                        if theme::wood_button(ui, "Batal", ButtonTone::Panel, vec2(96.0, 30.0))
                            .clicked()
                        {
                            close = true;
                        }
                    });
                });
            if close {
                self.create_session_modal = false;
            }
        }

        // Modal Ransel Roster
        if self.roster_modal {
            let mut close = false;
            let mut cycle_skin_for: Option<(String, String)> = None;
            egui::Window::new(format!("RANSEL ROSTER AGEN ({})", self.sessions.len()))
                .collapsible(false)
                .resizable(false)
                .default_width(460.0)
                .anchor(Align2::CENTER_CENTER, [0.0, 0.0])
                .show(ctx, |ui| {
                    ui.horizontal(|ui| {
                        if theme::wood_button(
                            ui,
                            "+ Agen Baru",
                            ButtonTone::Amber,
                            vec2(120.0, 28.0),
                        )
                        .clicked()
                        {
                            self.create_session_modal = true;
                            close = true;
                        }
                        if theme::wood_button(ui, "Refresh", ButtonTone::Teal, vec2(90.0, 28.0))
                            .clicked()
                        {
                            self.ssh.send(SshCmd::RefreshSessions);
                        }
                        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                            if theme::wood_button(ui, "Tutup", ButtonTone::Panel, vec2(80.0, 28.0))
                                .clicked()
                            {
                                close = true;
                            }
                        });
                    });
                    ui.separator();
                    let list = self.sessions.clone();
                    egui::ScrollArea::vertical()
                        .max_height(320.0)
                        .show(ui, |ui| {
                            if list.is_empty() {
                                ui.weak("Belum ada sesi tmux aktif. Tekan + Agen Baru atau hubungkan SSH.");
                            }
                            for (idx, s) in list.into_iter().enumerate() {
                                let cue = theme::resolve_agent_status_cue(s.status);
                                let skin_id = self.skin_for_session(&s.session_name, idx).to_owned();
                                egui::Frame::NONE
                                    .fill(theme::SLOT_BG)
                                    .corner_radius(4.0)
                                    .stroke(Stroke::new(1.0, theme::PANEL_HIGHLIGHT))
                                    .inner_margin(egui::Margin::same(8))
                                    .show(ui, |ui| {
                                        ui.horizontal(|ui| {
                                            self.draw_character_portrait(ui, &skin_id, 28.0);
                                            ui.colored_label(
                                                cue.accent_color,
                                                format!("[{}] {}", cue.symbol, cue.short_badge),
                                            );
                                            ui.label(
                                                RichText::new(&s.session_name)
                                                    .font(theme::ui_bold_font(13.0))
                                                    .color(theme::GOLD_TRIM),
                                            );
                                            ui.with_layout(
                                                egui::Layout::right_to_left(egui::Align::Center),
                                                |ui| {
                                                    if theme::terminal_mini_button(
                                                        ui,
                                                        "Kill",
                                                        true,
                                                        false,
                                                        Some(theme::CRIMSON_DARK),
                                                        42.0,
                                                    )
                                                    .clicked()
                                                    {
                                                        self.ssh.send(SshCmd::KillSession {
                                                            name: s.session_name.clone(),
                                                        });
                                                    }
                                                    if theme::terminal_mini_button(
                                                        ui, "Skin", true, false, None, 44.0,
                                                    )
                                                    .on_hover_text("Ganti sprite bot untuk sesi ini")
                                                    .clicked()
                                                    {
                                                        cycle_skin_for = Some((
                                                            s.session_name.clone(),
                                                            next_selectable_skin(&skin_id).to_owned(),
                                                        ));
                                                    }
                                                    if theme::terminal_mini_button(
                                                        ui, "Aksi", true, false, None, 44.0,
                                                    )
                                                    .clicked()
                                                    {
                                                        self.modal_bot_session =
                                                            Some(s.session_name.clone());
                                                        self.kill_confirm_session = None;
                                                        close = true;
                                                    }
                                                    if theme::terminal_mini_button(
                                                        ui,
                                                        "Attach",
                                                        true,
                                                        false,
                                                        Some(theme::TEAL_DARK),
                                                        54.0,
                                                    )
                                                    .clicked()
                                                    {
                                                        self.attach_pty_to(Some(
                                                            s.session_name.clone(),
                                                        ));
                                                        close = true;
                                                    }
                                                },
                                            );
                                        });
                                        ui.monospace(format!("{} · {}", s.current_command, s.current_path));
                                        if !s.last_line_snippet.is_empty() {
                                            ui.weak(&s.last_line_snippet);
                                        }
                                    });
                                ui.add_space(4.0);
                            }
                        });
                });
            if let Some((sess, next_skin)) = cycle_skin_for {
                self.prefs.session_skins.insert(sess, next_skin);
                self.save_desktop_prefs();
                self.audio.play(SfxKind::KeyTick);
            }
            if close {
                self.roster_modal = false;
            }
        }

        if let Some(pin) = self.tofu_prompt.clone() {
            egui::Window::new("Verifikasi Host Key SSH (TOFU)")
                .collapsible(false)
                .resizable(false)
                .anchor(Align2::CENTER_CENTER, [0.0, 0.0])
                .show(ctx, |ui| {
                    ui.label("Server baru belum terdaftar di known_hosts lokal:");
                    ui.monospace(format!("Host: {}:{}", pin.host, pin.port));
                    ui.monospace(format!("Algoritma: {}", pin.algorithm));
                    ui.monospace(format!("Fingerprint:\n{}", pin.sha256_fingerprint));
                    ui.add_space(8.0);
                    ui.horizontal(|ui| {
                        if ui.button("Percayai & Simpan Pin").clicked() {
                            self.ssh.send(SshCmd::RespondHostKey { accept: true });
                            self.tofu_prompt = None;
                        }
                        if ui.button("Tolak").clicked() {
                            self.ssh.send(SshCmd::RespondHostKey { accept: false });
                            self.tofu_prompt = None;
                        }
                    });
                });
        }

        if let Some(info) = self.host_mismatch.clone() {
            egui::Window::new("PERINGATAN: Host Key Berubah!")
                .collapsible(false)
                .resizable(false)
                .anchor(Align2::CENTER_CENTER, [0.0, 0.0])
                .show(ctx, |ui| {
                    ui.colored_label(
                        theme::CRIMSON,
                        "Kunci publik server TIDAK COCOK dengan pin tersimpan (potensi serangan MITM atau server baru di-reinstall).",
                    );
                    ui.monospace(format!(
                        "Host: {}:{} ({})",
                        info.host, info.port, info.actual_algorithm
                    ));
                    ui.monospace(format!("Diharapkan: {}", info.expected_fingerprint));
                    ui.monospace(format!("Diterima  : {}", info.actual_fingerprint));
                    ui.add_space(8.0);
                    ui.horizontal(|ui| {
                        if ui.button("Batalkan (Disarankan)").clicked() {
                            self.host_mismatch = None;
                        }
                        if ui.button("Ganti Pin & Sambung Ulang").clicked() {
                            self.host_mismatch = None;
                            self.connect_current(true);
                        }
                    });
                });
        }

        let mut close_preview = false;
        if let Some(prev) = &self.preview_modal {
            let title = match prev {
                ActivePreview::Text { title, .. } => {
                    format!("Pratinjau Teks Polos (Aman) — {title}")
                }
                ActivePreview::Image {
                    title,
                    width,
                    height,
                    ..
                } => {
                    format!("Pratinjau Gambar — {title} ({width}×{height})")
                }
            };
            egui::Window::new(title)
                .collapsible(false)
                .default_size([640.0, 460.0])
                .anchor(Align2::CENTER_CENTER, [0.0, 0.0])
                .show(ctx, |ui| match prev {
                    ActivePreview::Text {
                        content, truncated, ..
                    } => {
                        if *truncated {
                            ui.colored_label(
                                theme::GOLD_BORDER,
                                "Teks dipotong pada batas 256 KB; gunakan Unduh untuk isi penuh.",
                            );
                        }
                        ui.horizontal(|ui| {
                            if ui.small_button("Copy Teks").clicked() {
                                ctx.copy_text(content.clone());
                            }
                            if ui.small_button("Tutup").clicked() {
                                close_preview = true;
                            }
                        });
                        ui.separator();
                        egui::ScrollArea::both()
                            .max_height(380.0)
                            .show(ui, |ui| {
                                ui.add(
                                    egui::Label::new(RichText::new(content).monospace())
                                        .selectable(true),
                                );
                            });
                    }
                    ActivePreview::Image {
                        width, height, tex, ..
                    } => {
                        if ui.small_button("Tutup").clicked() {
                            close_preview = true;
                        }
                        ui.separator();
                        let max_w = 600.0f32;
                        let max_h = 380.0f32;
                        let scale = (max_w / (*width as f32).max(1.0))
                            .min(max_h / (*height as f32).max(1.0))
                            .min(1.0);
                        let sz = vec2(*width as f32 * scale, *height as f32 * scale);
                        ui.image(egui::load::SizedTexture::new(tex.id(), sz));
                    }
                });
        }
        if close_preview {
            self.preview_modal = None;
        }

        // Overlay drag-and-drop saat file diseret di atas jendela
        if ctx.input(|i| !i.raw.hovered_files.is_empty()) {
            let rect = ctx.content_rect().shrink(14.0);
            let painter =
                ctx.layer_painter(LayerId::new(Order::Foreground, egui::Id::unique("dnd_overlay")));
            painter.rect_filled(rect, 10.0, Color32::from_rgba_premultiplied(18, 13, 24, 210));
            painter.rect_stroke(
                rect,
                10.0,
                Stroke::new(3.0, theme::GOLD_BORDER),
                StrokeKind::Inside,
            );
            painter.text(
                rect.center(),
                Align2::CENTER_CENTER,
                "Lepaskan file untuk dimasukkan ke antrean Inbox",
                egui::FontId::proportional(20.0),
                theme::GOLD_BORDER,
            );
        }
    }
}

impl eframe::App for YggApp {
    fn ui(&mut self, ui: &mut egui::Ui, _frame: &mut eframe::Frame) {
        let ctx = ui.ctx().clone();
        self.simulate(&ctx);
        self.draw_modals(&ctx);

        if self.terminal.is_some() {
            let split_active = self.prefs.terminal_split_view && ui.available_width() >= 760.0;
            self.last_split_active = split_active;

            let inbox_open = self.panel == Some(Tab::Inbox);
            let outbox_open = self.panel == Some(Tab::Outbox);
            let butler_open = self.panel == Some(Tab::Butler);
            let active_uploads = self
                .upload_jobs
                .iter()
                .filter(|j| !matches!(j.status, UploadJobStatus::Done | UploadJobStatus::Failed))
                .count();
            let no_modal_or_input = self.tofu_prompt.is_none()
                && self.host_mismatch.is_none()
                && self.preview_modal.is_none()
                && !self.menu_open
                && self.modal_bot_session.is_none()
                && !self.create_session_modal
                && !self.roster_modal
                && !ctx.text_edit_focused();
            let keyboard_enabled = if split_active {
                self.terminal_focused && no_modal_or_input
            } else {
                no_modal_or_input
            };

            let mut actions = terminal::TerminalActions::default();
            if split_active {
                let total_w = ui.available_width();
                let is_focused = self.terminal_focused;
                egui::Panel::left("terminal_split_pane")
                    .resizable(true)
                    .default_size((total_w * 0.50).clamp(360.0, 720.0))
                    .min_size(320.0)
                    .max_size((total_w - 300.0).max(340.0))
                    .frame(egui::Frame::NONE)
                    .show(ui, |ui| {
                        let skip_paste = self.skip_terminal_paste_frame;
                        if let Some(term) = &mut self.terminal {
                            actions = terminal::ui(
                                ui,
                                term,
                                true,
                                is_focused,
                                inbox_open,
                                outbox_open,
                                butler_open,
                                active_uploads,
                                keyboard_enabled,
                                skip_paste,
                            );
                        }
                    });
                if self.panel.is_some() {
                    self.draw_panel(ui);
                }
                egui::CentralPanel::no_frame().show(ui, |ui| self.draw_world(ui));
            } else {
                if self.panel.is_some() {
                    self.draw_panel(ui);
                }
                let skip_paste = self.skip_terminal_paste_frame;
                if let Some(term) = &mut self.terminal {
                    egui::CentralPanel::no_frame().show(ui, |ui| {
                        actions = terminal::ui(
                            ui,
                            term,
                            false,
                            true,
                            inbox_open,
                            outbox_open,
                            butler_open,
                            active_uploads,
                            keyboard_enabled,
                            skip_paste,
                        );
                    });
                }
            }

            if actions.focused_clicked {
                self.terminal_focused = true;
            }
            if actions.toggle_split {
                self.prefs.terminal_split_view = !self.prefs.terminal_split_view;
                self.save_desktop_prefs();
                self.audio.play(if self.prefs.terminal_split_view {
                    SfxKind::ToggleOn
                } else {
                    SfxKind::ToggleOff
                });
            }
            if actions.extra_key_pressed {
                self.audio.play(SfxKind::KeyTick);
            }
            for chunk in actions.input_chunks {
                self.ssh.send(SshCmd::PtyInput(chunk));
            }
            if let Some((cols, rows)) = actions.resized {
                self.ssh.send(SshCmd::PtyResize { cols, rows });
            }
            if let Some(sz) = actions.font_size_changed {
                self.prefs.terminal_font_size = sz;
                self.save_desktop_prefs();
                self.audio.play(SfxKind::KeyTick);
            }
            if let Some(hidden) = actions.header_hidden_changed {
                self.prefs.terminal_header_hidden = hidden;
                self.save_desktop_prefs();
                self.audio.play(if hidden {
                    SfxKind::ToggleOff
                } else {
                    SfxKind::ToggleOn
                });
            }
            if let Some(ek) = actions.extra_keys_changed {
                self.prefs.terminal_extra_keys_visible = ek;
                self.save_desktop_prefs();
                self.audio.play(if ek {
                    SfxKind::ToggleOn
                } else {
                    SfxKind::ToggleOff
                });
            }
            if actions.toggle_inbox {
                if self.panel == Some(Tab::Inbox) {
                    self.panel = None;
                } else {
                    let target = self.attached_session.clone();
                    self.open_inbox_for(target);
                }
            }
            if actions.toggle_outbox {
                if self.panel == Some(Tab::Outbox) {
                    self.panel = None;
                } else {
                    self.open_outbox_panel();
                }
            }
            if actions.toggle_butler {
                self.panel = if self.panel == Some(Tab::Butler) {
                    None
                } else {
                    Some(Tab::Butler)
                };
            }
            if actions.detach {
                self.ssh.send(SshCmd::DetachPty);
                self.terminal = None;
                self.attached_session = None;
                self.last_split_active = false;
            }
        } else {
            self.last_split_active = false;
            self.draw_panel(ui);
            egui::CentralPanel::no_frame().show(ui, |ui| self.draw_world(ui));
        }

        if self.terminal.is_none() || self.last_split_active || self.tofu_prompt.is_some() {
            ctx.request_repaint();
        }
    }
}
