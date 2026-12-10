//! Tema Growtopia *Hell Kingdom* (palet, font Pixelify Sans, bingkai 9-slice, lencana status,
//! tombol taktil kayu/emas/obsidian, dan gelembung komik putih) agar UI desktop identik dengan Android.

use std::sync::Arc;

use eframe::egui::{
    self, Align2, Color32, CornerRadius, FontData, FontDefinitions, FontFamily, FontId, Painter,
    Pos2, Rect, Response, Sense, Shape, Stroke, StrokeKind, Vec2, Visuals, pos2, vec2,
};

use crate::ssh::ConnectionState;
use crate::ssh::tmux::AgentStatus;

// ---------------------------------------------------------------- Palet warna resmi Growtopia

pub const OUTLINE: Color32 = Color32::from_rgb(0x12, 0x0D, 0x18);
pub const PANEL_BG: Color32 = Color32::from_rgb(0x21, 0x1A, 0x2E);
pub const HUD_SCRIM: Color32 = Color32::from_rgba_premultiplied(0x21, 0x1A, 0x2E, 0xEB);
pub const PANEL_BEVEL: Color32 = Color32::from_rgb(0x35, 0x2C, 0x47);
pub const PANEL_HIGHLIGHT: Color32 = Color32::from_rgb(0x58, 0x4E, 0x6E);
pub const SLOT_BG: Color32 = Color32::from_rgb(0x2B, 0x1D, 0x42);
pub const ARCANA_PURPLE: Color32 = Color32::from_rgb(0x8F, 0x5C, 0xE6);

pub const WOOD_DARK: Color32 = Color32::from_rgb(0x6A, 0x41, 0x31);
pub const WOOD_MID: Color32 = Color32::from_rgb(0x96, 0x62, 0x46);
pub const WOOD_LIGHT: Color32 = Color32::from_rgb(0xC9, 0x9D, 0x6F);

pub const GOLD_BORDER: Color32 = Color32::from_rgb(0xFF, 0xC8, 0x2E);
pub const GOLD_TRIM: Color32 = Color32::from_rgb(0xFF, 0xF3, 0x94);

pub const AMBER_ACTION: Color32 = Color32::from_rgb(0xFF, 0x6A, 0x1A);
pub const AMBER_DEEP: Color32 = Color32::from_rgb(0xB4, 0x53, 0x09);

pub const CRIMSON: Color32 = Color32::from_rgb(0xE6, 0x25, 0x3A);
pub const CRIMSON_DARK: Color32 = Color32::from_rgb(0x9E, 0x16, 0x38);

pub const SAPPHIRE: Color32 = Color32::from_rgb(0x26, 0x5B, 0xB8);
pub const SAPPHIRE_LIGHT: Color32 = Color32::from_rgb(0x54, 0xA8, 0xFF);

pub const EMERALD_ONLINE: Color32 = Color32::from_rgb(0x7B, 0xF0, 0x8C);
pub const EMERALD_DEEP: Color32 = Color32::from_rgb(0x0E, 0x4D, 0x36);

pub const TEAL_DARK: Color32 = Color32::from_rgb(0x1C, 0x3D, 0x42);
pub const TEAL_TRIM: Color32 = Color32::from_rgb(0x52, 0x99, 0x9B);

pub const BUBBLE_WHITE: Color32 = Color32::from_rgb(0xF7, 0xF8, 0xFC);
pub const BUBBLE_SHADOW: Color32 = Color32::from_rgb(0xAA, 0xB6, 0xC8);

pub const STATUS_WORKING: Color32 = Color32::from_rgb(0x4E, 0xCC, 0xA3);
pub const STATUS_APPROVAL: Color32 = Color32::from_rgb(0xF5, 0x9E, 0x0B);
pub const STATUS_ERROR: Color32 = Color32::from_rgb(0xEF, 0x44, 0x44);
pub const STATUS_IDLE: Color32 = Color32::from_rgb(0x6B, 0x72, 0x80);

pub const TEXT_PRIMARY: Color32 = Color32::from_rgb(0xF3, 0xF4, 0xF6);
pub const TEXT_SECONDARY: Color32 = Color32::from_rgb(0x9C, 0xA3, 0xAF);

const PIXEL_FONT_FAMILY: &str = "pixel";
const UI_BOLD_FONT_FAMILY: &str = "ui_bold";
const HEADING_FONT_FAMILY: &str = "heading";
const MONO_BOLD_FONT_FAMILY: &str = "mono_bold";

pub fn pixel_font(size: f32) -> FontId {
    FontId::new(size, FontFamily::Name(PIXEL_FONT_FAMILY.into()))
}

pub fn ui_bold_font(size: f32) -> FontId {
    FontId::new(size, FontFamily::Name(UI_BOLD_FONT_FAMILY.into()))
}

pub fn heading_font(size: f32) -> FontId {
    FontId::new(size, FontFamily::Name(HEADING_FONT_FAMILY.into()))
}

pub fn mono_bold_font(size: f32) -> FontId {
    FontId::new(size, FontFamily::Name(MONO_BOLD_FONT_FAMILY.into()))
}

/// Memasang font *Plus Jakarta Sans*, *JetBrains Mono*, fallback *DejaVu Sans/Mono*, serta visual obsidian-emas Growtopia ke `egui::Context`.
pub fn install_growtopia_theme(ctx: &egui::Context) {
    let mut fonts = FontDefinitions::default();
    fonts.font_data.insert(
        "jakarta_regular".to_owned(),
        Arc::new(FontData::from_static(crate::assets::jakarta_regular_bytes())),
    );
    fonts.font_data.insert(
        "jakarta_medium".to_owned(),
        Arc::new(FontData::from_static(crate::assets::jakarta_medium_bytes())),
    );
    fonts.font_data.insert(
        "jakarta_semibold".to_owned(),
        Arc::new(FontData::from_static(crate::assets::jakarta_semibold_bytes())),
    );
    fonts.font_data.insert(
        "jakarta_bold".to_owned(),
        Arc::new(FontData::from_static(crate::assets::jakarta_bold_bytes())),
    );
    fonts.font_data.insert(
        "jetbrains_mono".to_owned(),
        Arc::new(FontData::from_static(crate::assets::jetbrains_mono_bytes())),
    );
    fonts.font_data.insert(
        "jetbrains_mono_bold".to_owned(),
        Arc::new(FontData::from_static(crate::assets::jetbrains_mono_bold_bytes())),
    );
    fonts.font_data.insert(
        "dejavu_sans".to_owned(),
        Arc::new(FontData::from_static(crate::assets::dejavu_sans_bytes())),
    );
    fonts.font_data.insert(
        "dejavu_mono".to_owned(),
        Arc::new(FontData::from_static(crate::assets::dejavu_mono_bytes())),
    );

    let default_prop = fonts
        .families
        .get(&FontFamily::Proportional)
        .cloned()
        .unwrap_or_default();
    let default_mono = fonts
        .families
        .get(&FontFamily::Monospace)
        .cloned()
        .unwrap_or_default();

    let mut prop_list = vec![
        "jakarta_medium".to_owned(),
        "jakarta_regular".to_owned(),
        "dejavu_sans".to_owned(),
    ];
    prop_list.extend(default_prop.iter().cloned());
    fonts.families.insert(FontFamily::Proportional, prop_list);

    let mut ui_bold_list = vec![
        "jakarta_semibold".to_owned(),
        "jakarta_bold".to_owned(),
        "dejavu_sans".to_owned(),
    ];
    ui_bold_list.extend(default_prop.iter().cloned());
    fonts
        .families
        .insert(FontFamily::Name(UI_BOLD_FONT_FAMILY.into()), ui_bold_list);

    let mut mono_list = vec![
        "jetbrains_mono".to_owned(),
        "dejavu_mono".to_owned(),
        "dejavu_sans".to_owned(),
    ];
    mono_list.extend(default_mono.iter().cloned());
    fonts.families.insert(FontFamily::Monospace, mono_list);

    let mut mono_bold_list = vec![
        "jetbrains_mono_bold".to_owned(),
        "jetbrains_mono".to_owned(),
        "dejavu_mono".to_owned(),
        "dejavu_sans".to_owned(),
    ];
    mono_bold_list.extend(default_mono);
    fonts
        .families
        .insert(FontFamily::Name(MONO_BOLD_FONT_FAMILY.into()), mono_bold_list);

    let mut pixel_list = vec![
        "jakarta_semibold".to_owned(),
        "jakarta_bold".to_owned(),
        "dejavu_sans".to_owned(),
        "dejavu_mono".to_owned(),
    ];
    pixel_list.extend(default_prop.iter().cloned());
    fonts
        .families
        .insert(FontFamily::Name(PIXEL_FONT_FAMILY.into()), pixel_list);

    let mut heading_list = vec![
        "jakarta_bold".to_owned(),
        "jakarta_semibold".to_owned(),
        "dejavu_sans".to_owned(),
    ];
    heading_list.extend(default_prop);
    fonts
        .families
        .insert(FontFamily::Name(HEADING_FONT_FAMILY.into()), heading_list);
    ctx.set_fonts(fonts);

    let mut visuals = Visuals::dark();
    visuals.panel_fill = PANEL_BG;
    visuals.window_fill = PANEL_BG;
    visuals.extreme_bg_color = OUTLINE;
    visuals.faint_bg_color = SLOT_BG;
    visuals.override_text_color = Some(TEXT_PRIMARY);
    visuals.window_stroke = Stroke::new(2.0, GOLD_BORDER);
    visuals.window_corner_radius = CornerRadius::same(4);
    visuals.menu_corner_radius = CornerRadius::same(4);

    visuals.widgets.noninteractive.bg_fill = PANEL_BG;
    visuals.widgets.noninteractive.weak_bg_fill = SLOT_BG;
    visuals.widgets.noninteractive.bg_stroke = Stroke::new(1.0, PANEL_HIGHLIGHT);
    visuals.widgets.noninteractive.fg_stroke = Stroke::new(1.0, TEXT_PRIMARY);
    visuals.widgets.noninteractive.corner_radius = CornerRadius::same(4);

    visuals.widgets.inactive.bg_fill = PANEL_BEVEL;
    visuals.widgets.inactive.weak_bg_fill = PANEL_BEVEL;
    visuals.widgets.inactive.bg_stroke = Stroke::new(1.0, PANEL_HIGHLIGHT);
    visuals.widgets.inactive.fg_stroke = Stroke::new(1.0, TEXT_PRIMARY);
    visuals.widgets.inactive.corner_radius = CornerRadius::same(4);

    visuals.widgets.hovered.bg_fill = SLOT_BG;
    visuals.widgets.hovered.weak_bg_fill = SLOT_BG;
    visuals.widgets.hovered.bg_stroke = Stroke::new(1.0, GOLD_BORDER);
    visuals.widgets.hovered.fg_stroke = Stroke::new(1.0, GOLD_TRIM);
    visuals.widgets.hovered.corner_radius = CornerRadius::same(4);

    visuals.widgets.active.bg_fill = CRIMSON_DARK;
    visuals.widgets.active.weak_bg_fill = CRIMSON_DARK;
    visuals.widgets.active.bg_stroke = Stroke::new(1.0, GOLD_BORDER);
    visuals.widgets.active.fg_stroke = Stroke::new(1.0, GOLD_TRIM);
    visuals.widgets.active.corner_radius = CornerRadius::same(4);

    visuals.selection.bg_fill = SAPPHIRE;
    visuals.selection.stroke = Stroke::new(1.5, GOLD_BORDER);

    ctx.set_visuals(visuals);
}

// ---------------------------------------------------------------- Model status & lencana

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum HudShapeKind {
    Diamond,
    Triangle,
    Cross,
    Square,
}

#[derive(Clone, Copy, Debug)]
pub struct StatusCueSpec {
    pub symbol: &'static str,
    pub short_badge: &'static str,
    pub semantic_label: &'static str,
    pub shape: HudShapeKind,
    pub accent_color: Color32,
    pub header_on_white: Color32,
}

#[derive(Clone, Debug)]
pub struct HudConnectionBadge {
    pub label: String,
    pub shape: HudShapeKind,
    pub accent_color: Color32,
    pub is_urgent: bool,
}

pub fn resolve_agent_status_cue(status: AgentStatus) -> StatusCueSpec {
    match status {
        AgentStatus::Idle => StatusCueSpec {
            symbol: "•",
            short_badge: "IDLE",
            semantic_label: "Siaga",
            shape: HudShapeKind::Square,
            accent_color: STATUS_IDLE,
            header_on_white: Color32::from_rgb(0x38, 0x32, 0x44),
        },
        AgentStatus::Working => StatusCueSpec {
            symbol: ">",
            short_badge: "WORK",
            semantic_label: "Bekerja",
            shape: HudShapeKind::Diamond,
            accent_color: STATUS_WORKING,
            header_on_white: EMERALD_DEEP,
        },
        AgentStatus::WaitingApproval => StatusCueSpec {
            symbol: "!",
            short_badge: "WAIT !",
            semantic_label: "Butuh Persetujuan",
            shape: HudShapeKind::Triangle,
            accent_color: STATUS_APPROVAL,
            header_on_white: CRIMSON_DARK,
        },
        AgentStatus::Error => StatusCueSpec {
            symbol: "x",
            short_badge: "ERR x",
            semantic_label: "Error",
            shape: HudShapeKind::Cross,
            accent_color: STATUS_ERROR,
            header_on_white: CRIMSON_DARK,
        },
    }
}

pub fn resolve_connection_badge(
    state: &ConnectionState,
    has_configured_profile: bool,
) -> HudConnectionBadge {
    match state {
        ConnectionState::Connected { username, host, .. } => HudConnectionBadge {
            label: format!("ONLINE • {username}@{host}"),
            shape: HudShapeKind::Diamond,
            accent_color: EMERALD_ONLINE,
            is_urgent: false,
        },
        ConnectionState::Connecting => HudConnectionBadge {
            label: "SAMBUNG...".to_owned(),
            shape: HudShapeKind::Triangle,
            accent_color: GOLD_BORDER,
            is_urgent: false,
        },
        ConnectionState::Reconnecting { attempt, retry_in_secs, .. } => HudConnectionBadge {
            label: format!("ULANG #{attempt} ({retry_in_secs}s)"),
            shape: HudShapeKind::Triangle,
            accent_color: GOLD_BORDER,
            is_urgent: true,
        },
        ConnectionState::Failed(_) => HudConnectionBadge {
            label: "GAGAL • COBA".to_owned(),
            shape: HudShapeKind::Cross,
            accent_color: CRIMSON,
            is_urgent: true,
        },
        ConnectionState::Disconnected => {
            if has_configured_profile {
                HudConnectionBadge {
                    label: "PUTUS • SAMBUNG".to_owned(),
                    shape: HudShapeKind::Square,
                    accent_color: STATUS_IDLE,
                    is_urgent: false,
                }
            } else {
                HudConnectionBadge {
                    label: "ATUR SSH".to_owned(),
                    shape: HudShapeKind::Triangle,
                    accent_color: GOLD_BORDER,
                    is_urgent: true,
                }
            }
        }
    }
}

/// Memecah/memformat snippet output agen menjadi 1–2 baris rapi dengan teks fallback ramah.
pub fn format_bubble_snippet_lines(raw_snippet: &str, status: AgentStatus) -> Vec<String> {
    let trimmed = raw_snippet.trim();
    if trimmed.is_empty() {
        return vec![match status {
            AgentStatus::Working => "Sedang memproses perintah...".to_owned(),
            AgentStatus::WaitingApproval => "Menunggu konfirmasi Anda".to_owned(),
            AgentStatus::Error => "Terdeteksi error di terminal".to_owned(),
            AgentStatus::Idle => "Siap menerima instruksi".to_owned(),
        }];
    }

    let raw_lines: Vec<&str> = trimmed
        .lines()
        .map(str::trim)
        .filter(|l| !l.is_empty())
        .collect();

    if raw_lines.len() >= 2 {
        return raw_lines
            .into_iter()
            .take(2)
            .map(|l| clamp_chars(l, 26))
            .collect();
    }

    let single = raw_lines[0];
    let chars: Vec<char> = single.chars().collect();
    if chars.len() <= 26 {
        return vec![single.to_owned()];
    }

    // Bungkus baris panjang menjadi maksimal 2 baris agar isi gelembung lebih mudah dibaca.
    let split_at = chars[..26]
        .iter()
        .rposition(|c| *c == ' ')
        .filter(|&idx| idx >= 10)
        .unwrap_or(26);
    let line1: String = chars[..split_at].iter().collect::<String>().trim().to_owned();
    let rest: String = chars[split_at..].iter().collect::<String>().trim().to_owned();
    if rest.is_empty() {
        vec![line1]
    } else {
        vec![line1, clamp_chars(&rest, 26)]
    }
}

fn clamp_chars(s: &str, max_chars: usize) -> String {
    let count = s.chars().count();
    if count <= max_chars {
        return s.to_owned();
    }
    let mut out: String = s.chars().take(max_chars.saturating_sub(1)).collect();
    out.push('…');
    out
}

// ---------------------------------------------------------------- Primitif gambar Growtopia

#[allow(clippy::too_many_arguments)]
pub fn draw_bevel_frame(
    painter: &Painter,
    rect: Rect,
    container: Color32,
    bevel: Color32,
    highlight: Color32,
    border: Color32,
    rivet: Option<Color32>,
    accent_rim: Option<Color32>,
) {
    let step = 2.0f32;
    if rect.width() < step * 4.0 || rect.height() < step * 4.0 {
        painter.rect_filled(rect, 0.0, container);
        return;
    }

    // Bingkai luar gelap bersudut terpotong piksel
    painter.rect_filled(
        Rect::from_min_max(pos2(rect.min.x + step, rect.min.y), pos2(rect.max.x - step, rect.max.y)),
        0.0,
        border,
    );
    painter.rect_filled(
        Rect::from_min_max(pos2(rect.min.x, rect.min.y + step), pos2(rect.max.x, rect.max.y - step)),
        0.0,
        border,
    );

    let inner = rect.shrink(step);
    painter.rect_filled(inner, 0.0, bevel);

    let core = inner.shrink(step);
    if core.width() > 0.0 && core.height() > 0.0 {
        painter.rect_filled(core, 0.0, container);
    }

    // Sorotan bevel kiri-atas
    painter.rect_filled(
        Rect::from_min_size(inner.min, vec2(inner.width(), step)),
        0.0,
        highlight,
    );
    painter.rect_filled(
        Rect::from_min_size(inner.min, vec2(step, inner.height())),
        0.0,
        highlight,
    );

    // Bayangan bawah-kanan
    painter.rect_filled(
        Rect::from_min_size(pos2(inner.min.x, inner.max.y - step), vec2(inner.width(), step)),
        0.0,
        OUTLINE.gamma_multiply(0.75),
    );

    if let Some(rim) = accent_rim {
        painter.rect_stroke(inner, 0.0, Stroke::new(1.5, rim), StrokeKind::Inside);
    }

    if let Some(riv) = rivet {
        let r_sz = vec2(step, step);
        let pad = step * 1.5;
        for pt in [
            pos2(rect.min.x + pad, rect.min.y + pad),
            pos2(rect.max.x - pad - step, rect.min.y + pad),
            pos2(rect.min.x + pad, rect.max.y - pad - step),
            pos2(rect.max.x - pad - step, rect.max.y - pad - step),
        ] {
            painter.rect_filled(Rect::from_min_size(pt, r_sz), 0.0, riv);
        }
    }
}

pub fn draw_status_shape(
    painter: &Painter,
    center: Pos2,
    size: f32,
    shape: HudShapeKind,
    color: Color32,
) {
    let half = size * 0.5;
    match shape {
        HudShapeKind::Square => {
            painter.rect_filled(Rect::from_center_size(center, vec2(size * 0.85, size * 0.85)), 0.0, color);
        }
        HudShapeKind::Diamond => {
            painter.add(Shape::convex_polygon(
                vec![
                    pos2(center.x, center.y - half),
                    pos2(center.x + half, center.y),
                    pos2(center.x, center.y + half),
                    pos2(center.x - half, center.y),
                ],
                color,
                Stroke::NONE,
            ));
        }
        HudShapeKind::Triangle => {
            painter.add(Shape::convex_polygon(
                vec![
                    pos2(center.x, center.y - half),
                    pos2(center.x + half, center.y + half),
                    pos2(center.x - half, center.y + half),
                ],
                color,
                Stroke::NONE,
            ));
        }
        HudShapeKind::Cross => {
            let stroke = Stroke::new((size * 0.24).max(1.5), color);
            let d = half * 0.8;
            painter.line_segment([pos2(center.x - d, center.y - d), pos2(center.x + d, center.y + d)], stroke);
            painter.line_segment([pos2(center.x + d, center.y - d), pos2(center.x - d, center.y + d)], stroke);
        }
    }
}

pub fn draw_mini_crown(painter: &Painter, rect: Rect) {
    let u = (rect.width().min(rect.height()) / 5.0).max(1.0);
    let o = rect.min;
    painter.rect_filled(Rect::from_min_size(pos2(o.x, o.y + u), vec2(5.0 * u, 4.0 * u)), 0.0, OUTLINE);
    painter.rect_filled(Rect::from_min_size(pos2(o.x, o.y + u), vec2(u, 3.0 * u)), 0.0, GOLD_BORDER);
    painter.rect_filled(Rect::from_min_size(pos2(o.x + 2.0 * u, o.y), vec2(u, 4.0 * u)), 0.0, GOLD_BORDER);
    painter.rect_filled(Rect::from_min_size(pos2(o.x + 4.0 * u, o.y + u), vec2(u, 3.0 * u)), 0.0, GOLD_BORDER);
    painter.rect_filled(Rect::from_min_size(pos2(o.x, o.y + 3.0 * u), vec2(5.0 * u, u)), 0.0, GOLD_BORDER);
    painter.rect_filled(Rect::from_min_size(pos2(o.x + 2.0 * u, o.y + 3.0 * u), vec2(u, u)), 0.0, CRIMSON);
}

pub fn draw_pixel_gem(painter: &Painter, rect: Rect, fill: Color32, shadow: Color32) {
    let c = rect.center();
    let r = rect.width().min(rect.height()) * 0.48;
    painter.add(Shape::convex_polygon(
        vec![
            pos2(c.x, c.y - r),
            pos2(c.x + r, c.y),
            pos2(c.x, c.y + r),
            pos2(c.x - r, c.y),
        ],
        OUTLINE,
        Stroke::NONE,
    ));
    let ri = r * 0.78;
    painter.add(Shape::convex_polygon(
        vec![
            pos2(c.x, c.y - ri),
            pos2(c.x + ri, c.y),
            pos2(c.x, c.y + ri),
            pos2(c.x - ri, c.y),
        ],
        shadow,
        Stroke::NONE,
    ));
    let rt = ri * 0.65;
    painter.add(Shape::convex_polygon(
        vec![
            pos2(c.x, c.y - rt),
            pos2(c.x + rt, c.y - rt * 0.1),
            pos2(c.x, c.y + rt * 0.45),
            pos2(c.x - rt, c.y - rt * 0.1),
        ],
        fill,
        Stroke::NONE,
    ));
}

pub fn draw_pixel_chevron(painter: &Painter, rect: Rect, pointing_up: bool, color: Color32) {
    let u = (rect.width().min(rect.height()) / 7.0).max(1.2);
    let cells = [(0, 4), (1, 3), (2, 2), (3, 1), (4, 2), (5, 3), (6, 4)];
    for (col, up_row) in cells {
        let row = if pointing_up { up_row as f32 } else { (5 - up_row) as f32 };
        let x = rect.min.x + col as f32 * u;
        let y = rect.min.y + row * u;
        painter.rect_filled(Rect::from_min_size(pos2(x - 1.0, y - 1.0), vec2(u + 2.0, 2.0 * u + 2.0)), 0.0, OUTLINE);
        painter.rect_filled(Rect::from_min_size(pos2(x, y), vec2(u, 2.0 * u)), 0.0, color);
    }
}

pub fn draw_burger_icon(painter: &Painter, rect: Rect, is_open: bool, has_attention: bool) {
    let u = (rect.width().min(rect.height()) / 9.0).max(1.4);
    let bar = if is_open { GOLD_TRIM } else { BUBBLE_WHITE };
    for row in [1.0, 3.8, 6.6] {
        let top = rect.min.y + row * u;
        painter.rect_filled(Rect::from_min_size(pos2(rect.min.x, top), vec2(9.0 * u, 2.0 * u)), 0.0, OUTLINE);
        painter.rect_filled(Rect::from_min_size(pos2(rect.min.x + u, top + 0.35 * u), vec2(7.0 * u, 1.2 * u)), 0.0, bar);
    }
    if has_attention {
        painter.rect_filled(
            Rect::from_min_size(pos2(rect.min.x + 6.5 * u, rect.min.y), vec2(2.6 * u, 2.6 * u)),
            0.0,
            OUTLINE,
        );
        painter.rect_filled(
            Rect::from_min_size(pos2(rect.min.x + 7.0 * u, rect.min.y + 0.3 * u), vec2(1.6 * u, 1.6 * u)),
            0.0,
            AMBER_ACTION,
        );
    }
}

/// Menggambar gelembung percakapan komik putih Growtopia (`#F7F8FC`) lengkap dengan bevel `#AAB6C8`,
/// outline gelap `#120D18`, garis penekanan status opsional, dan ekor piksel mengarah ke bawah.
pub fn draw_white_speech_bubble(
    painter: &Painter,
    rect: Rect,
    tail_height: f32,
    rim_color: Option<Color32>,
) {
    let w = rect.width();
    let body_h = (rect.height() - tail_height).max(14.0);
    if w <= 8.0 {
        return;
    }
    let step = 2.0f32;
    let x0 = rect.min.x;
    let y0 = rect.min.y;

    // Bingkai luar gelap bersudut terpotong piksel
    painter.rect_filled(Rect::from_min_size(pos2(x0 + step, y0), vec2(w - step * 2.0, body_h)), 0.0, OUTLINE);
    painter.rect_filled(Rect::from_min_size(pos2(x0, y0 + step), vec2(w, body_h - step * 2.0)), 0.0, OUTLINE);

    let inner_x = x0 + step;
    let inner_y = y0 + step;
    let inner_w = (w - step * 2.0).max(2.0);
    let inner_h = (body_h - step * 2.0).max(2.0);
    painter.rect_filled(Rect::from_min_size(pos2(inner_x, inner_y), vec2(inner_w, inner_h)), 0.0, BUBBLE_SHADOW);
    painter.rect_filled(
        Rect::from_min_size(pos2(inner_x, inner_y), vec2((inner_w - step).max(2.0), (inner_h - step).max(2.0))),
        0.0,
        BUBBLE_WHITE,
    );

    if let Some(rim) = rim_color
        && inner_w > step * 4.0
        && inner_h > step * 4.0
    {
        painter.rect_filled(Rect::from_min_size(pos2(inner_x, inner_y), vec2(inner_w, step)), 0.0, rim);
        painter.rect_filled(
            Rect::from_min_size(pos2(inner_x, y0 + body_h - step * 2.0), vec2(inner_w, step)),
            0.0,
            rim,
        );
    }

    // Ekor piksel putih ber-outline #120D18 mengarah ke kepala karakter
    let tail_cx = rect.center().x.round();
    let stem_half = 3.0f32;
    let tip_half = 2.0f32;
    let tail_top = y0 + body_h - step;
    let tail_mid_h = (tail_height * 0.65).max(step);

    painter.rect_filled(
        Rect::from_min_size(pos2(tail_cx - stem_half - step, tail_top), vec2((stem_half + step) * 2.0, tail_mid_h + step)),
        0.0,
        OUTLINE,
    );
    painter.rect_filled(
        Rect::from_min_size(
            pos2(tail_cx - tip_half - step, tail_top + tail_mid_h),
            vec2((tip_half + step) * 2.0, (tail_height + step - tail_mid_h).max(step)),
        ),
        0.0,
        OUTLINE,
    );
    painter.rect_filled(
        Rect::from_min_size(pos2(tail_cx - stem_half, tail_top - step), vec2(stem_half * 2.0, tail_mid_h + step)),
        0.0,
        BUBBLE_WHITE,
    );
    painter.rect_filled(
        Rect::from_min_size(pos2(tail_cx - tip_half, tail_top + tail_mid_h - step * 0.5), vec2(tip_half * 2.0, step * 1.5)),
        0.0,
        BUBBLE_WHITE,
    );
}

// ---------------------------------------------------------------- Tombol taktil Growtopia

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum ButtonTone {
    Wood,
    Amber,
    Emerald,
    Teal,
    Sapphire,
    Crimson,
    Panel,
    Slot,
}

impl ButtonTone {
    fn palette(self) -> (Color32, Color32, Color32, Color32, Option<Color32>) {
        match self {
            ButtonTone::Wood => (WOOD_MID, WOOD_LIGHT, WOOD_DARK, BUBBLE_WHITE, Some(GOLD_BORDER)),
            ButtonTone::Amber => (AMBER_ACTION, GOLD_BORDER, CRIMSON_DARK, BUBBLE_WHITE, Some(GOLD_TRIM)),
            ButtonTone::Emerald => (EMERALD_DEEP, EMERALD_ONLINE, TEAL_DARK, BUBBLE_WHITE, Some(GOLD_BORDER)),
            ButtonTone::Teal => (TEAL_DARK, TEAL_TRIM, PANEL_BG, BUBBLE_WHITE, Some(GOLD_BORDER)),
            ButtonTone::Sapphire => (SAPPHIRE, SAPPHIRE_LIGHT, PANEL_BG, BUBBLE_WHITE, Some(GOLD_BORDER)),
            ButtonTone::Crimson => (CRIMSON_DARK, CRIMSON, OUTLINE, BUBBLE_WHITE, Some(GOLD_BORDER)),
            ButtonTone::Panel => (PANEL_BEVEL, PANEL_HIGHLIGHT, PANEL_BG, GOLD_TRIM, None),
            ButtonTone::Slot => (SLOT_BG, ARCANA_PURPLE, OUTLINE, GOLD_TRIM, Some(GOLD_BORDER)),
        }
    }
}

pub fn wood_button(ui: &mut egui::Ui, label: &str, tone: ButtonTone, min_size: Vec2) -> Response {
    wood_button_styled(ui, label, tone, false, min_size, 12.5)
}

pub fn wood_button_styled(
    ui: &mut egui::Ui,
    label: &str,
    tone: ButtonTone,
    highlighted: bool,
    min_size: Vec2,
    font_size: f32,
) -> Response {
    let font = pixel_font(font_size.clamp(11.5, 14.0));
    let galley = ui.painter().layout_no_wrap(label.to_owned(), font, TEXT_PRIMARY);
    let desired = vec2(
        (galley.size().x + 20.0).max(min_size.x),
        (galley.size().y + 12.0).max(min_size.y),
    );
    let (rect, resp) = ui.allocate_exact_size(desired, Sense::click());
    if ui.is_rect_visible(rect) {
        let enabled = ui.is_enabled();
        let pressed = enabled && resp.is_pointer_button_down_on();
        let hovered = enabled && resp.hovered();
        let (base, hi, lo, text_col, rivet) = tone.palette();

        let (container, top_hi, bot_lo) = if !enabled {
            (base.gamma_multiply(0.45), hi.gamma_multiply(0.3), lo.gamma_multiply(0.4))
        } else if pressed {
            (base, lo, hi.gamma_multiply(0.5))
        } else {
            (base, hi, lo)
        };
        let rim = if highlighted || hovered {
            Some(GOLD_TRIM)
        } else {
            None
        };
        let draw_rect = if pressed {
            rect.translate(vec2(0.0, 1.5))
        } else {
            rect
        };

        let painter = ui.painter();
        draw_bevel_frame(
            painter,
            draw_rect,
            container,
            bot_lo,
            top_hi,
            OUTLINE,
            if enabled { rivet } else { None },
            rim,
        );
        let fg = if enabled { text_col } else { text_col.gamma_multiply(0.55) };
        let center = draw_rect.center();
        let text_pos = pos2(
            (center.x - galley.size().x * 0.5).round(),
            (center.y - galley.size().y * 0.5).round(),
        );
        painter.galley(text_pos, galley, fg);
    }
    resp
}

/// Tombol `← Lepas` ramping ala `TerminalDetachButton` Android (tanpa paku keling).
pub fn terminal_detach_button(ui: &mut egui::Ui, label: &str) -> Response {
    let font = FontId::monospace(12.0);
    let galley = ui.painter().layout_no_wrap(label.to_owned(), font, GOLD_TRIM);
    let desired = vec2((galley.size().x + 18.0).max(68.0), 28.0);
    let (rect, resp) = ui.allocate_exact_size(desired, Sense::click());
    if ui.is_rect_visible(rect) {
        let hovered = resp.hovered();
        let pressed = resp.is_pointer_button_down_on();
        let fill = if pressed {
            WOOD_DARK
        } else if hovered {
            WOOD_MID.gamma_multiply(0.9)
        } else {
            WOOD_DARK.gamma_multiply(0.85)
        };
        let border = if hovered || pressed {
            GOLD_TRIM
        } else {
            GOLD_BORDER.gamma_multiply(0.75)
        };
        let painter = ui.painter();
        painter.rect_filled(rect, 4.0, fill);
        painter.rect_stroke(rect, 4.0, Stroke::new(1.0, border), StrokeKind::Inside);
        let center = rect.center();
        let text_pos = pos2(
            (center.x - galley.size().x * 0.5).round(),
            (center.y - galley.size().y * 0.5).round(),
        );
        painter.galley(text_pos, galley, GOLD_TRIM);
    }
    resp
}

/// Tombol chip header ramping ala `HeaderMiniButton` Android (`A-`, `A+`, `Salin`, `Inbox`, dll.).
pub fn terminal_mini_button(
    ui: &mut egui::Ui,
    label: &str,
    enabled: bool,
    highlighted: bool,
    accent_bg: Option<Color32>,
    min_w: f32,
) -> Response {
    let font = ui_bold_font(12.0);
    let galley = ui.painter().layout_no_wrap(label.to_owned(), font, TEXT_PRIMARY);
    let desired = vec2((galley.size().x + 14.0).max(min_w), 28.0);
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, resp) = ui.allocate_exact_size(desired, sense);
    if ui.is_rect_visible(rect) {
        let hovered = enabled && resp.hovered();
        let pressed = enabled && resp.is_pointer_button_down_on();
        let base_bg = if highlighted {
            CRIMSON_DARK
        } else {
            accent_bg.unwrap_or(PANEL_BEVEL)
        };
        let fill = if !enabled {
            base_bg.gamma_multiply(0.45)
        } else if pressed {
            base_bg.gamma_multiply(0.8)
        } else if hovered {
            if highlighted {
                CRIMSON
            } else {
                SLOT_BG
            }
        } else {
            base_bg
        };
        let border = if highlighted || hovered {
            GOLD_BORDER
        } else if !enabled {
            PANEL_HIGHLIGHT.gamma_multiply(0.45)
        } else {
            PANEL_HIGHLIGHT
        };
        let fg = if !enabled {
            TEXT_SECONDARY.gamma_multiply(0.45)
        } else if highlighted || hovered {
            GOLD_TRIM
        } else {
            TEXT_PRIMARY
        };
        let painter = ui.painter();
        painter.rect_filled(rect, 4.0, fill);
        painter.rect_stroke(rect, 4.0, Stroke::new(1.0, border), StrokeKind::Inside);
        let center = rect.center();
        let text_pos = pos2(
            (center.x - galley.size().x * 0.5).round(),
            (center.y - galley.size().y * 0.5).round(),
        );
        painter.galley(text_pos, galley, fg);
    }
    resp
}

/// Menggambar teks piksel dengan bayangan/outline tajam bebas-buram sesuai ukuran huruf.
pub fn draw_outlined_text(
    painter: &Painter,
    pos: Pos2,
    align: Align2,
    text: &str,
    font: FontId,
    color: Color32,
) {
    let font_size = font.size;
    let galley = painter.layout_no_wrap(text.to_owned(), font, color);
    let raw_rect = align.anchor_size(pos, galley.size());
    let base_pos = pos2(raw_rect.min.x.round(), raw_rect.min.y.round());
    if font_size >= 16.0 {
        painter.galley(
            base_pos + vec2(0.0, 1.0),
            galley.clone(),
            OUTLINE.gamma_multiply(0.5),
        );
    }
    painter.galley(base_pos, galley, color);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolves_status_cues_and_connection_badges() {
        let wait = resolve_agent_status_cue(AgentStatus::WaitingApproval);
        assert_eq!(wait.short_badge, "WAIT !");
        assert_eq!(wait.shape, HudShapeKind::Triangle);

        let work = resolve_agent_status_cue(AgentStatus::Working);
        assert_eq!(work.short_badge, "WORK");
        assert_eq!(work.shape, HudShapeKind::Diamond);

        let online = resolve_connection_badge(
            &ConnectionState::Connected {
                host: "100.64.0.1".into(),
                port: 22,
                username: "ubuntu".into(),
            },
            true,
        );
        assert_eq!(online.label, "ONLINE • ubuntu@100.64.0.1");
        assert!(!online.is_urgent);

        let missing = resolve_connection_badge(&ConnectionState::Disconnected, false);
        assert_eq!(missing.label, "ATUR SSH");
        assert!(missing.is_urgent);
    }

    #[test]
    fn formats_bubble_lines_with_wrap_and_fallbacks() {
        assert_eq!(
            format_bubble_snippet_lines("", AgentStatus::Idle),
            vec!["Siap menerima instruksi".to_owned()]
        );
        assert_eq!(
            format_bubble_snippet_lines("", AgentStatus::WaitingApproval),
            vec!["Menunggu konfirmasi Anda".to_owned()]
        );

        let wrapped = format_bubble_snippet_lines(
            "Sedang memeriksa file desktop/src/app.rs untuk perbaikan",
            AgentStatus::Working,
        );
        assert_eq!(wrapped.len(), 2);
        assert!(wrapped.iter().all(|l| l.chars().count() <= 26));
    }

    #[test]
    fn installed_fonts_lay_out_unicode_and_symbols() {
        let ctx = egui::Context::default();
        install_growtopia_theme(&ctx);
        let mut out = ctx.run_ui(egui::RawInput::default(), |ui| {
            let sample = "←→↑↓▼●•";
            for font in [
                FontId::monospace(12.0),
                FontId::proportional(13.0),
                ui_bold_font(12.5),
                mono_bold_font(11.0),
                pixel_font(14.0),
                heading_font(14.0),
            ] {
                let galley = ui.painter().layout_no_wrap(sample.to_owned(), font, TEXT_PRIMARY);
                assert!(galley.size().x > 10.0 && galley.size().y > 5.0);
            }
        });
        out.textures_delta.clear();
    }
}
