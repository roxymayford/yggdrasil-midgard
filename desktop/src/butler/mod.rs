//! Model To-Do Royal Butler, logika gamifikasi (XP/Gems/Streak/Mood),
//! codec JSON v2 kompatibel Android (`ButlerBackupCodec`), LWW merge, dan generator `TODO.md`.

pub mod orchestrator;
pub mod store;

use std::collections::{HashMap, HashSet};
use std::sync::atomic::{AtomicU64, Ordering};

use chrono::{DateTime, Duration as ChronoDuration, Local, NaiveDate, TimeZone, Utc};
use serde::{Deserialize, Serialize};

use crate::shell_escape::validate_session_name;

pub const CURRENT_SCHEMA_VERSION: i32 = 2;
pub const MAX_BACKUP_BYTES: usize = 1_048_576;
pub const MAX_IMPORT_ITEMS: usize = 1_000;
pub const MAX_TITLE_LENGTH: usize = 100;
pub const MAX_NOTES_LENGTH: usize = 400;
pub const XP_STEP_PER_LEVEL: i32 = 100;
pub const CELEBRATION_WINDOW_MS: i64 = 20_000;
pub const DISAPPOINTED_OVERDUE_THRESHOLD: usize = 3;
pub const SNOOZE_15_MIN_MS: i64 = 15 * 60_000;

static ID_SEQ: AtomicU64 = AtomicU64::new(1);

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum TodoPriority {
    Low,
    #[default]
    Normal,
    High,
}

impl TodoPriority {
    pub fn label(self) -> &'static str {
        match self {
            Self::Low => "Rendah",
            Self::Normal => "Normal",
            Self::High => "Tinggi",
        }
    }

    pub fn short_badge(self) -> &'static str {
        match self {
            Self::Low => "LOW",
            Self::Normal => "NRM",
            Self::High => "HIGH",
        }
    }

    pub fn weight(self) -> i32 {
        match self {
            Self::Low => 1,
            Self::Normal => 2,
            Self::High => 3,
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ButlerTaskStatus {
    #[default]
    Todo,
    Queued,
    InProgress,
    WaitingApproval,
    AwaitingConfirm,
    Done,
}

impl ButlerTaskStatus {
    pub fn label(self) -> &'static str {
        match self {
            Self::Todo => "Siap",
            Self::Queued => "Antre",
            Self::InProgress => "Dikerjakan",
            Self::WaitingApproval => "Butuh Izin",
            Self::AwaitingConfirm => "Selesai?",
            Self::Done => "Selesai",
        }
    }

    pub fn short_badge(self) -> &'static str {
        match self {
            Self::Todo => "TODO",
            Self::Queued => "QUEUE",
            Self::InProgress => "RUN",
            Self::WaitingApproval => "WAIT",
            Self::AwaitingConfirm => "CEK?",
            Self::Done => "DONE",
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum ButlerMood {
    Proud,
    Alert,
    Disappointed,
    Busy,
    Calm,
}

impl ButlerMood {
    pub fn anim_name(self) -> &'static str {
        match self {
            Self::Proud => "celebrate",
            Self::Alert => "waiting_input",
            Self::Disappointed => "disappointed",
            Self::Busy => "working",
            Self::Calm => "idle",
        }
    }

    pub fn badge_text(self) -> &'static str {
        match self {
            Self::Proud => "BANGGA",
            Self::Alert => "DARURAT",
            Self::Disappointed => "KECEWA",
            Self::Busy => "SIBUK",
            Self::Calm => "SIAGA",
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum ButlerTodoFilter {
    All,
    Pending,
    Reminders,
    Queue,
    Done,
}

impl ButlerTodoFilter {
    pub fn label(self) -> &'static str {
        match self {
            Self::All => "Semua",
            Self::Pending => "Aktif",
            Self::Reminders => "Reminder",
            Self::Queue => "Antrean",
            Self::Done => "Selesai",
        }
    }
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct ButlerTodoItem {
    pub id: String,
    pub title: String,
    pub notes: String,
    pub priority: TodoPriority,
    pub due_at_epoch_ms: Option<i64>,
    pub completed: bool,
    pub completed_at_epoch_ms: Option<i64>,
    pub created_at_epoch_ms: i64,
    pub linked_agent: Option<String>,
    pub last_notified_due_at_ms: Option<i64>,
    pub task_status: ButlerTaskStatus,
    pub dispatched_at_epoch_ms: Option<i64>,
    pub queue_position: Option<i32>,
    pub agent_observed_working: bool,
    pub reward_claimed: bool,
    pub updated_at_epoch_ms: i64,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct ButlerGamificationStats {
    pub total_xp: i32,
    pub total_gems: i32,
    pub current_streak_days: i32,
    pub best_streak_days: i32,
    pub last_completion_date_iso: Option<String>,
    pub total_completed_ever: i32,
    pub last_celebration_epoch_ms: i64,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase", default)]
pub struct ButlerDailyBriefingSettings {
    pub enabled: bool,
    pub hour: i32,
    pub minute: i32,
}

impl Default for ButlerDailyBriefingSettings {
    fn default() -> Self {
        Self { enabled: true, hour: 8, minute: 0 }
    }
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase", default)]
pub struct ButlerBackupBundle {
    pub schema_version: i32,
    pub exported_at_epoch_ms: i64,
    pub items: Vec<ButlerTodoItem>,
    pub stats: ButlerGamificationStats,
    pub briefing_settings: ButlerDailyBriefingSettings,
}

impl Default for ButlerBackupBundle {
    fn default() -> Self {
        Self {
            schema_version: CURRENT_SCHEMA_VERSION,
            exported_at_epoch_ms: 0,
            items: Vec::new(),
            stats: ButlerGamificationStats::default(),
            briefing_settings: ButlerDailyBriefingSettings::default(),
        }
    }
}

#[derive(Clone, Debug)]
pub struct ButlerLevelProgress {
    pub level: i32,
    pub rank_title: &'static str,
    pub xp_in_current_level: i32,
    pub xp_for_next_level: i32,
    pub progress_fraction: f32,
}

#[derive(Clone, Debug, Default)]
pub struct ButlerRewardGrant {
    pub xp_gained: i32,
    pub gems_gained: i32,
    pub streak_days: i32,
    pub leveled_up: bool,
    pub new_level: i32,
    pub new_rank_title: &'static str,
}

#[derive(Clone, Debug)]
pub struct ButlerSummary {
    pub pending_count: usize,
    pub overdue_count: usize,
    pub completed_count: usize,
    pub headline_text: String,
    pub queued_count: usize,
    pub active_agent_task_count: usize,
    pub mood: ButlerMood,
}

pub fn now_epoch_ms() -> i64 {
    Utc::now().timestamp_millis()
}

pub fn new_todo_id(now_ms: i64) -> String {
    let seq = ID_SEQ.fetch_add(1, Ordering::Relaxed);
    format!("todo-{now_ms:x}-{seq:04x}")
}

pub fn sanitize_title(raw: &str) -> String {
    let mut out = String::with_capacity(raw.len());
    let mut prev_space = false;
    for ch in raw.chars() {
        if matches!(ch, '\r' | '\n') || ch.is_whitespace() {
            if !prev_space {
                out.push(' ');
                prev_space = true;
            }
        } else if !ch.is_control() {
            out.push(ch);
            prev_space = false;
        }
    }
    out.trim().chars().take(MAX_TITLE_LENGTH).collect()
}

pub fn sanitize_notes(raw: &str) -> String {
    raw.trim().chars().take(MAX_NOTES_LENGTH).collect()
}

pub fn sanitize_linked_agent(raw: Option<&str>) -> Option<String> {
    let clean = raw.map(str::trim).unwrap_or("");
    if clean.is_empty() {
        return None;
    }
    validate_session_name(clean).ok().map(str::to_owned)
}

pub fn resolve_agent_prompt(item: &ButlerTodoItem) -> String {
    let t = sanitize_title(&item.title);
    let n = sanitize_notes(&item.notes);
    if n.is_empty() { t } else { format!("{t}: {n}") }
}

pub fn is_overdue(item: &ButlerTodoItem, now_ms: i64) -> bool {
    !item.completed && item.due_at_epoch_ms.is_some_and(|due| due <= now_ms)
}

pub fn needs_reminder(item: &ButlerTodoItem, now_ms: i64) -> bool {
    let Some(due) = item.due_at_epoch_ms else { return false };
    if item.completed || due > now_ms {
        return false;
    }
    item.last_notified_due_at_ms.is_none_or(|n| n < due)
}

fn sort_bucket(item: &ButlerTodoItem, now_ms: i64) -> u8 {
    if item.completed {
        5
    } else if matches!(
        item.task_status,
        ButlerTaskStatus::WaitingApproval | ButlerTaskStatus::AwaitingConfirm
    ) {
        0
    } else if is_overdue(item, now_ms) {
        1
    } else if matches!(item.task_status, ButlerTaskStatus::InProgress | ButlerTaskStatus::Queued) {
        2
    } else if item.due_at_epoch_ms.is_some() {
        3
    } else {
        4
    }
}

pub fn sort_todos(items: &[ButlerTodoItem], now_ms: i64) -> Vec<ButlerTodoItem> {
    let mut out = items.to_vec();
    out.sort_by(|a, b| {
        let ba = sort_bucket(a, now_ms);
        let bb = sort_bucket(b, now_ms);
        if ba != bb {
            return ba.cmp(&bb);
        }
        match ba {
            0 => {
                let ra = i32::from(a.task_status != ButlerTaskStatus::WaitingApproval);
                let rb = i32::from(b.task_status != ButlerTaskStatus::WaitingApproval);
                ra.cmp(&rb)
                    .then_with(|| b.priority.weight().cmp(&a.priority.weight()))
                    .then_with(|| a.created_at_epoch_ms.cmp(&b.created_at_epoch_ms))
            }
            1 => b
                .priority
                .weight()
                .cmp(&a.priority.weight())
                .then_with(|| a.due_at_epoch_ms.unwrap_or(0).cmp(&b.due_at_epoch_ms.unwrap_or(0))),
            2 => {
                let ra = i32::from(a.task_status != ButlerTaskStatus::InProgress);
                let rb = i32::from(b.task_status != ButlerTaskStatus::InProgress);
                ra.cmp(&rb)
                    .then_with(|| {
                        a.queue_position
                            .unwrap_or(i32::MAX)
                            .cmp(&b.queue_position.unwrap_or(i32::MAX))
                    })
                    .then_with(|| a.created_at_epoch_ms.cmp(&b.created_at_epoch_ms))
            }
            3 => a
                .due_at_epoch_ms
                .unwrap_or(i64::MAX)
                .cmp(&b.due_at_epoch_ms.unwrap_or(i64::MAX))
                .then_with(|| b.priority.weight().cmp(&a.priority.weight())),
            4 => b
                .priority
                .weight()
                .cmp(&a.priority.weight())
                .then_with(|| a.created_at_epoch_ms.cmp(&b.created_at_epoch_ms)),
            _ => {
                let da = a.completed_at_epoch_ms.unwrap_or(a.created_at_epoch_ms);
                let db = b.completed_at_epoch_ms.unwrap_or(b.created_at_epoch_ms);
                db.cmp(&da)
            }
        }
    });
    out
}

pub fn filter_todos(items: &[ButlerTodoItem], filter: ButlerTodoFilter) -> Vec<ButlerTodoItem> {
    items
        .iter()
        .filter(|it| match filter {
            ButlerTodoFilter::All => true,
            ButlerTodoFilter::Pending => !it.completed,
            ButlerTodoFilter::Reminders => !it.completed && it.due_at_epoch_ms.is_some(),
            ButlerTodoFilter::Queue => {
                !it.completed
                    && matches!(
                        it.task_status,
                        ButlerTaskStatus::Queued
                            | ButlerTaskStatus::InProgress
                            | ButlerTaskStatus::WaitingApproval
                            | ButlerTaskStatus::AwaitingConfirm
                    )
            }
            ButlerTodoFilter::Done => it.completed,
        })
        .cloned()
        .collect()
}

pub fn compute_level_progress(total_xp: i32) -> ButlerLevelProgress {
    let mut remaining = total_xp.max(0);
    let mut level = 1i32;
    while remaining >= level * XP_STEP_PER_LEVEL {
        remaining -= level * XP_STEP_PER_LEVEL;
        level += 1;
    }
    let required = level * XP_STEP_PER_LEVEL;
    let rank_title = match level {
        15.. => "Legenda Kerajaan",
        10..=14 => "Penasihat Agung",
        6..=9 => "Kepala Butler",
        3..=5 => "Pengurus Istana",
        _ => "Pelayan Baru",
    };
    ButlerLevelProgress {
        level,
        rank_title,
        xp_in_current_level: remaining,
        xp_for_next_level: required,
        progress_fraction: (remaining as f32 / required as f32).clamp(0.0, 1.0),
    }
}

pub fn resolve_mood(
    overdue_count: usize,
    agent_attention_count: usize,
    active_count: usize,
    stats: &ButlerGamificationStats,
    now_ms: i64,
) -> ButlerMood {
    if overdue_count >= DISAPPOINTED_OVERDUE_THRESHOLD {
        return ButlerMood::Disappointed;
    }
    if overdue_count > 0 || agent_attention_count > 0 {
        return ButlerMood::Alert;
    }
    let delta = now_ms - stats.last_celebration_epoch_ms;
    let recently_celebrated = stats.last_celebration_epoch_ms > 0 && (0..=CELEBRATION_WINDOW_MS).contains(&delta);
    if recently_celebrated || (active_count == 0 && stats.current_streak_days >= 3 && stats.total_completed_ever > 0) {
        return ButlerMood::Proud;
    }
    if active_count > 0 {
        return ButlerMood::Busy;
    }
    ButlerMood::Calm
}

pub fn format_relative_due_short(due_ms: i64, now_ms: i64) -> String {
    let diff_min = (due_ms - now_ms) / 60_000;
    if diff_min <= 0 {
        "Jatuh tempo".into()
    } else if diff_min < 60 {
        format!("{diff_min}m lagi")
    } else if diff_min < 24 * 60 {
        format!("{}j lagi", diff_min / 60)
    } else {
        format!("{}h lagi", diff_min / (24 * 60))
    }
}

pub fn summarize(
    items: &[ButlerTodoItem],
    stats: &ButlerGamificationStats,
    now_ms: i64,
) -> ButlerSummary {
    let pending_count = items.iter().filter(|i| !i.completed).count();
    let overdue_count = items.iter().filter(|i| is_overdue(i, now_ms)).count();
    let completed_count = items.iter().filter(|i| i.completed).count();
    let queued_count = items
        .iter()
        .filter(|i| !i.completed && i.task_status == ButlerTaskStatus::Queued)
        .count();
    let active_agent_task_count = items
        .iter()
        .filter(|i| {
            !i.completed
                && matches!(
                    i.task_status,
                    ButlerTaskStatus::InProgress | ButlerTaskStatus::WaitingApproval
                )
        })
        .count();
    let waiting_approval = items
        .iter()
        .find(|i| !i.completed && i.task_status == ButlerTaskStatus::WaitingApproval);
    let awaiting_confirm = items
        .iter()
        .find(|i| !i.completed && i.task_status == ButlerTaskStatus::AwaitingConfirm);
    let agent_attention_count = items
        .iter()
        .filter(|i| {
            !i.completed
                && matches!(
                    i.task_status,
                    ButlerTaskStatus::WaitingApproval | ButlerTaskStatus::AwaitingConfirm
                )
        })
        .count();

    let next_due_ms = items
        .iter()
        .filter(|i| !i.completed)
        .filter_map(|i| i.due_at_epoch_ms)
        .min();

    let mood = resolve_mood(overdue_count, agent_attention_count, pending_count, stats, now_ms);

    let headline_text = if let Some(w) = waiting_approval {
        format!("@{} butuh izin!", w.linked_agent.as_deref().unwrap_or("agen"))
    } else if let Some(c) = awaiting_confirm {
        format!("@{} selesai?", c.linked_agent.as_deref().unwrap_or("agen"))
    } else if overdue_count > 0 {
        format!("{overdue_count} jatuh tempo!")
    } else if pending_count > 0 && let Some(due) = next_due_ms {
        format!("{pending_count} tugas · {}", format_relative_due_short(due, now_ms))
    } else if active_agent_task_count > 0 && queued_count > 0 {
        format!("{active_agent_task_count} jalan · {queued_count} antre")
    } else if queued_count > 0 {
        format!("{pending_count} tugas · {queued_count} antre")
    } else if pending_count > 0 {
        format!("{pending_count} tugas aktif")
    } else if mood == ButlerMood::Proud && stats.current_streak_days > 0 {
        format!("Mantap! Streak {}h!", stats.current_streak_days)
    } else {
        "Semua beres, Tuan".into()
    };

    ButlerSummary {
        pending_count,
        overdue_count,
        completed_count,
        headline_text,
        queued_count,
        active_agent_task_count,
        mood,
    }
}

pub fn apply_completion_reward(
    stats: &ButlerGamificationStats,
    item: &ButlerTodoItem,
    now_ms: i64,
    today: NaiveDate,
) -> (ButlerGamificationStats, ButlerRewardGrant) {
    if item.reward_claimed {
        return (stats.clone(), ButlerRewardGrant::default());
    }
    let (base_xp, base_gems) = match item.priority {
        TodoPriority::Low => (10, 2),
        TodoPriority::Normal => (25, 5),
        TodoPriority::High => (50, 10),
    };
    let on_time = item.due_at_epoch_ms.is_some_and(|due| now_ms <= due);
    let on_time_xp = if on_time { 10 } else { 0 };
    let on_time_gems = if on_time { 3 } else { 0 };

    let prev_date = stats
        .last_completion_date_iso
        .as_deref()
        .and_then(|s| NaiveDate::parse_from_str(s, "%Y-%m-%d").ok());
    let next_streak = match prev_date {
        None => 1,
        Some(d) if d == today => stats.current_streak_days.max(1),
        Some(d) if d + ChronoDuration::days(1) == today => stats.current_streak_days.max(1) + 1,
        Some(d) if d > today => stats.current_streak_days.max(1),
        Some(_) => 1,
    };
    let next_best = stats.best_streak_days.max(next_streak);
    let streak_bonus_xp = if next_streak >= 3 { 5 * next_streak.min(7) } else { 0 };
    let streak_bonus_gems = if next_streak >= 3 { 2 } else { 0 };

    let xp_gained = base_xp + on_time_xp + streak_bonus_xp;
    let gems_gained = base_gems + on_time_gems + streak_bonus_gems;
    let old_level = compute_level_progress(stats.total_xp).level;
    let new_total_xp = stats.total_xp + xp_gained;
    let new_info = compute_level_progress(new_total_xp);
    let next_date_iso = if prev_date.is_some_and(|d| d > today) {
        stats.last_completion_date_iso.clone()
    } else {
        Some(today.format("%Y-%m-%d").to_string())
    };

    let updated = ButlerGamificationStats {
        total_xp: new_total_xp,
        total_gems: stats.total_gems + gems_gained,
        current_streak_days: next_streak,
        best_streak_days: next_best,
        last_completion_date_iso: next_date_iso,
        total_completed_ever: stats.total_completed_ever + 1,
        last_celebration_epoch_ms: now_ms,
    };
    let grant = ButlerRewardGrant {
        xp_gained,
        gems_gained,
        streak_days: next_streak,
        leveled_up: new_info.level > old_level,
        new_level: new_info.level,
        new_rank_title: new_info.rank_title,
    };
    (updated, grant)
}

pub fn local_date_from_ms(epoch_ms: i64) -> NaiveDate {
    Local
        .timestamp_millis_opt(epoch_ms)
        .single()
        .map(|dt| dt.date_naive())
        .unwrap_or_else(|| Local::now().date_naive())
}

// ---------------------------------------------------------------- JSON v2 Codec & LWW Merge

pub fn encode_bundle(bundle: &ButlerBackupBundle) -> Result<String, String> {
    let mut normalized = bundle.clone();
    normalized.schema_version = CURRENT_SCHEMA_VERSION;
    serde_json::to_string_pretty(&normalized)
        .map_err(|e| format!("Gagal serialisasi JSON Butler: {e}"))
}

pub fn decode_bundle(raw_json: &str) -> Result<ButlerBackupBundle, String> {
    let trimmed = raw_json.trim();
    if trimmed.is_empty() {
        return Err("Berkas cadangan Butler kosong.".into());
    }
    if trimmed.len() > MAX_BACKUP_BYTES {
        return Err("Ukuran berkas cadangan melebihi batas aman 1 MB.".into());
    }

    let val: serde_json::Value = serde_json::from_str(trimmed)
        .map_err(|e| format!("Format JSON cadangan Butler tidak valid: {e}"))?;

    let parsed = match val {
        serde_json::Value::Array(_) => {
            let items: Vec<ButlerTodoItem> = serde_json::from_value(val)
                .map_err(|e| format!("Gagal mengurai array tugas Butler: {e}"))?;
            ButlerBackupBundle { schema_version: 1, items, ..Default::default() }
        }
        serde_json::Value::Object(ref map) => {
            if !map.contains_key("items") {
                return Err("JSON cadangan Butler wajib memiliki daftar 'items'.".into());
            }
            serde_json::from_value::<ButlerBackupBundle>(val)
                .map_err(|e| format!("Gagal mengurai isi tugas cadangan Butler: {e}"))?
        }
        _ => return Err("Struktur akar JSON cadangan Butler harus berupa objek atau array.".into()),
    };

    let mut seen = HashSet::new();
    let mut clean_items = Vec::new();
    for mut item in parsed.items {
        let id = item.id.trim().to_owned();
        if id.is_empty() || !seen.insert(id.clone()) {
            continue;
        }
        let title = sanitize_title(&item.title);
        if title.is_empty() {
            continue;
        }
        item.id = id;
        item.title = title;
        item.notes = sanitize_notes(&item.notes);
        item.linked_agent = sanitize_linked_agent(item.linked_agent.as_deref());
        if item.completed {
            item.task_status = ButlerTaskStatus::Done;
        }
        item.queue_position = if item.task_status == ButlerTaskStatus::Queued {
            Some(item.queue_position.unwrap_or(1))
        } else {
            None
        };
        clean_items.push(item);
        if clean_items.len() >= MAX_IMPORT_ITEMS {
            break;
        }
    }

    let mut stats = parsed.stats;
    stats.total_xp = stats.total_xp.max(0);
    stats.total_gems = stats.total_gems.max(0);
    stats.current_streak_days = stats.current_streak_days.max(0);
    stats.best_streak_days = stats.best_streak_days.max(0).max(stats.current_streak_days);
    stats.total_completed_ever = stats.total_completed_ever.max(0);
    stats.last_celebration_epoch_ms = stats.last_celebration_epoch_ms.max(0);

    let mut briefing = parsed.briefing_settings;
    briefing.hour = briefing.hour.clamp(0, 23);
    briefing.minute = briefing.minute.clamp(0, 59);

    Ok(ButlerBackupBundle {
        schema_version: parsed.schema_version,
        exported_at_epoch_ms: parsed.exported_at_epoch_ms.max(0),
        items: clean_items,
        stats,
        briefing_settings: briefing,
    })
}

fn effective_timestamp(item: &ButlerTodoItem) -> i64 {
    item.updated_at_epoch_ms
        .max(item.completed_at_epoch_ms.unwrap_or(0))
        .max(item.dispatched_at_epoch_ms.unwrap_or(0))
        .max(item.created_at_epoch_ms)
}

/// Menggabungkan daftar tugas lokal & server dengan aturan Last-Write-Wins (LWW) per `id`.
pub fn merge_items_lww(
    local: &[ButlerTodoItem],
    remote: &[ButlerTodoItem],
) -> (Vec<ButlerTodoItem>, usize) {
    let mut order: Vec<String> = Vec::with_capacity(local.len() + remote.len());
    let mut map: HashMap<String, ButlerTodoItem> = HashMap::new();
    for item in local {
        order.push(item.id.clone());
        map.insert(item.id.clone(), item.clone());
    }
    let mut changed = 0usize;
    for inc in remote {
        match map.get(&inc.id) {
            None => {
                order.push(inc.id.clone());
                map.insert(inc.id.clone(), inc.clone());
                changed += 1;
            }
            Some(existing) => {
                if effective_timestamp(inc) > effective_timestamp(existing) {
                    map.insert(inc.id.clone(), inc.clone());
                    changed += 1;
                }
            }
        }
    }
    let result = order
        .into_iter()
        .filter_map(|id| map.remove(&id))
        .take(MAX_IMPORT_ITEMS)
        .collect();
    (result, changed)
}

pub fn merge_stats_monotone(
    local: &ButlerGamificationStats,
    remote: &ButlerGamificationStats,
) -> ButlerGamificationStats {
    let (fresher_date, fresher_streak) = match (&local.last_completion_date_iso, &remote.last_completion_date_iso) {
        (l, None) => (l.clone(), local.current_streak_days),
        (None, r) => (r.clone(), remote.current_streak_days),
        (Some(l), Some(r)) if r > l => (Some(r.clone()), remote.current_streak_days),
        (Some(l), Some(r)) if l > r => (Some(l.clone()), local.current_streak_days),
        (l, _) => (l.clone(), local.current_streak_days.max(remote.current_streak_days)),
    };
    ButlerGamificationStats {
        total_xp: local.total_xp.max(remote.total_xp),
        total_gems: local.total_gems.max(remote.total_gems),
        current_streak_days: fresher_streak,
        best_streak_days: local.best_streak_days.max(remote.best_streak_days),
        last_completion_date_iso: fresher_date,
        total_completed_ever: local.total_completed_ever.max(remote.total_completed_ever),
        last_celebration_epoch_ms: local.last_celebration_epoch_ms.max(remote.last_celebration_epoch_ms),
    }
}

pub fn format_local_dt(epoch_ms: i64) -> String {
    let dt: DateTime<Local> = Local
        .timestamp_millis_opt(epoch_ms)
        .single()
        .unwrap_or_else(Local::now);
    dt.format("%Y-%m-%d %H:%M").to_string()
}

pub fn render_markdown_summary(
    items: &[ButlerTodoItem],
    stats: &ButlerGamificationStats,
    now_ms: i64,
) -> String {
    let sorted = sort_todos(items, now_ms);
    let level_info = compute_level_progress(stats.total_xp);
    let ts_text = format_local_dt(now_ms);

    let is_attention = |it: &ButlerTodoItem| {
        !it.completed
            && matches!(
                it.task_status,
                ButlerTaskStatus::WaitingApproval | ButlerTaskStatus::AwaitingConfirm
            )
    };
    let attention: Vec<&ButlerTodoItem> = sorted.iter().filter(|i| is_attention(i)).collect();
    let overdue: Vec<&ButlerTodoItem> = sorted
        .iter()
        .filter(|i| !i.completed && is_overdue(i, now_ms) && !is_attention(i))
        .collect();
    let agent_queue: Vec<&ButlerTodoItem> = sorted
        .iter()
        .filter(|i| {
            !i.completed
                && matches!(i.task_status, ButlerTaskStatus::InProgress | ButlerTaskStatus::Queued)
                && !is_attention(i)
                && !is_overdue(i, now_ms)
        })
        .collect();
    let active: Vec<&ButlerTodoItem> = sorted
        .iter()
        .filter(|i| {
            !i.completed
                && !is_attention(i)
                && !is_overdue(i, now_ms)
                && !matches!(i.task_status, ButlerTaskStatus::InProgress | ButlerTaskStatus::Queued)
        })
        .collect();
    let recent_done: Vec<&ButlerTodoItem> = sorted.iter().filter(|i| i.completed).take(20).collect();

    let mut out = String::new();
    out.push_str("# RoxTerm Royal Butler To-Do\n\n");
    out.push_str(&format!(
        "- Diperbarui: `{ts_text}` | Level {} ({}) | XP: {} | Gems: {} | Streak: {}h\n\n",
        level_info.level, level_info.rank_title, stats.total_xp, stats.total_gems, stats.current_streak_days
    ));

    let mut append_sec = |heading: &str, list: &[&ButlerTodoItem]| {
        if list.is_empty() {
            return;
        }
        out.push_str(&format!("## {heading}\n"));
        for item in list {
            let box_ch = if item.completed { 'x' } else { ' ' };
            let agent_tag = item
                .linked_agent
                .as_deref()
                .map(|a| format!(" `@{a}`"))
                .unwrap_or_default();
            let status_tag = if !item.completed && item.task_status != ButlerTaskStatus::Todo {
                let q = item.queue_position.map(|p| format!(" #{p}")).unwrap_or_default();
                format!(" `[{}{q}]`", item.task_status.short_badge())
            } else {
                String::new()
            };
            let due_tag = item
                .due_at_epoch_ms
                .map(|due| {
                    let over = if !item.completed && due <= now_ms { " (TERLAMBAT)" } else { "" };
                    format!(" (due `{}`{over})", format_local_dt(due))
                })
                .unwrap_or_default();
            out.push_str(&format!(
                "- [{box_ch}] **[{}]** {}{agent_tag}{status_tag}{due_tag}\n",
                item.priority.short_badge(),
                item.title
            ));
            if !item.notes.trim().is_empty() {
                let notes_1l = item.notes.replace(['\r', '\n'], " ");
                out.push_str(&format!("  - Catatan: {}\n", notes_1l.trim()));
            }
        }
        out.push('\n');
    };

    append_sec("Butuh Perhatian Agent", &attention);
    append_sec("Terlambat", &overdue);
    append_sec("Dikerjakan & Antrean Agent", &agent_queue);
    append_sec("Tugas Aktif", &active);
    append_sec("Selesai Terbaru", &recent_done);
    out
}

pub fn build_prepare_butler_dir_cmd() -> &'static str {
    "dir=\"$HOME/roxterm-butler\" && mkdir -p \"$dir\" && chmod 700 \"$dir\" && realpath \"$dir\""
}

pub fn validate_remote_butler_dir(raw_output: &str) -> Option<String> {
    let candidate = raw_output.trim().lines().last()?.trim();
    if !candidate.starts_with('/') || !candidate.ends_with("/roxterm-butler") {
        return None;
    }
    if candidate.contains("..") || candidate.contains('\\') || candidate.chars().any(|c| c.is_control()) {
        return None;
    }
    Some(candidate.to_owned())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn android_json_v2_compatibility_and_lww_merge() {
        let android_json = r#"{
          "schemaVersion": 2,
          "exportedAtEpochMs": 1700000000000,
          "items": [
            {
              "id": "t-1",
              "title": "Audit security",
              "notes": "Cek SSH TOFU",
              "priority": "HIGH",
              "completed": false,
              "createdAtEpochMs": 1000,
              "linkedAgent": "sloth_bot",
              "taskStatus": "WAITING_APPROVAL",
              "updatedAtEpochMs": 5000
            }
          ],
          "stats": {
            "totalXp": 120,
            "totalGems": 25,
            "currentStreakDays": 3,
            "bestStreakDays": 4,
            "totalCompletedEver": 6
          }
        }"#;

        let bundle = decode_bundle(android_json).unwrap();
        assert_eq!(bundle.items.len(), 1);
        assert_eq!(bundle.items[0].priority, TodoPriority::High);
        assert_eq!(bundle.items[0].task_status, ButlerTaskStatus::WaitingApproval);
        assert_eq!(bundle.stats.total_xp, 120);

        let local = vec![ButlerTodoItem {
            id: "t-1".into(),
            title: "Lama".into(),
            updated_at_epoch_ms: 2000,
            ..Default::default()
        }];
        let (merged, changed) = merge_items_lww(&local, &bundle.items);
        assert_eq!(changed, 1);
        assert_eq!(merged[0].title, "Audit security");

        let reencoded = encode_bundle(&bundle).unwrap();
        assert!(reencoded.contains("\"schemaVersion\": 2"));
        assert!(reencoded.contains("\"WAITING_APPROVAL\""));
    }

    #[test]
    fn gamification_rewards_and_markdown_rendering() {
        let mut item = ButlerTodoItem {
            id: "x".into(),
            title: "Build release".into(),
            priority: TodoPriority::High,
            due_at_epoch_ms: Some(10_000),
            ..Default::default()
        };
        let today = NaiveDate::from_ymd_opt(2026, 12, 10).unwrap();
        let (stats1, grant1) =
            apply_completion_reward(&ButlerGamificationStats::default(), &item, 5_000, today);
        assert_eq!(grant1.xp_gained, 60); // 50 high + 10 on-time
        assert_eq!(grant1.gems_gained, 13);
        item.reward_claimed = true;
        let (stats2, grant2) = apply_completion_reward(&stats1, &item, 6_000, today);
        assert_eq!(grant2.xp_gained, 0);
        assert_eq!(stats2.total_xp, stats1.total_xp);

        let md = render_markdown_summary(&[item], &stats2, 6_000);
        assert!(md.contains("# RoxTerm Royal Butler To-Do"));
        assert!(md.contains("**[HIGH]** Build release"));
    }

    #[test]
    fn validates_remote_butler_dir() {
        assert_eq!(
            validate_remote_butler_dir("/home/ubuntu/roxterm-butler\n").as_deref(),
            Some("/home/ubuntu/roxterm-butler")
        );
        assert!(validate_remote_butler_dir("/home/ubuntu/../etc/roxterm-butler").is_none());
        assert!(validate_remote_butler_dir("/tmp/evil").is_none());
    }
}
