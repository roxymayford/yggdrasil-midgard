//! Emulator terminal VT100/xterm-256color (`vt100`) dengan bilah atas Growtopia (Inbox/Outbox/Butler),
//! zoom font, dan `ExtraKeysBar` ala Termux (`ESC`, `TAB`, sticky `CTRL`/`ALT`, panah, dll.).

use std::num::NonZeroU16;

use eframe::egui::{
    self, Align2, Color32, Event, FontId, Key, Pos2, Rect, Sense, Stroke, ViewportCommand, pos2,
    vec2,
};
use vt100::Color as VtColor;

use crate::theme;

const DEFAULT_BG: Color32 = Color32::from_rgb(0x0E, 0x0B, 0x14);
const DEFAULT_FG: Color32 = Color32::from_rgb(0xEC, 0xE6, 0xF5);
const TOOLBAR_BG: Color32 = theme::PANEL_BG;
const EXTRA_BAR_BG: Color32 = Color32::from_rgb(0x10, 0x13, 0x18);
const CURSOR_COLOR: Color32 = theme::GOLD_BORDER;

pub const MIN_FONT_SIZE: f32 = 10.0;
pub const MAX_FONT_SIZE: f32 = 24.0;

pub struct TerminalView {
    parser: vt100::Parser,
    pub title: String,
    pub session_name: Option<String>,
    pub cols: u16,
    pub rows: u16,
    pub scrollback: usize,
    scroll_accum: f32,
    pub font_size: f32,
    pub header_hidden: bool,
    pub extra_keys_visible: bool,
    pub sticky_ctrl: bool,
    pub sticky_alt: bool,
}

#[derive(Default)]
pub struct TerminalActions {
    pub input_chunks: Vec<Vec<u8>>,
    pub resized: Option<(u16, u16)>,
    pub detach: bool,
    pub toggle_split: bool,
    pub focused_clicked: bool,
    pub toggle_inbox: bool,
    pub toggle_outbox: bool,
    pub toggle_butler: bool,
    pub font_size_changed: Option<f32>,
    pub header_hidden_changed: Option<bool>,
    pub extra_keys_changed: Option<bool>,
    pub extra_key_pressed: bool,
}

impl TerminalView {
    pub fn new(
        title: String,
        session_name: Option<String>,
        cols: u16,
        rows: u16,
        font_size: f32,
        header_hidden: bool,
        extra_keys_visible: bool,
    ) -> Self {
        let cols = cols.max(20);
        let rows = rows.max(5);
        Self {
            parser: vt100::Parser::new(
                NonZeroU16::new(rows).expect("rows >= 5"),
                NonZeroU16::new(cols).expect("cols >= 20"),
                2000,
            ),
            title,
            session_name,
            cols,
            rows,
            scrollback: 0,
            scroll_accum: 0.0,
            font_size: font_size.clamp(MIN_FONT_SIZE, MAX_FONT_SIZE),
            header_hidden,
            extra_keys_visible,
            sticky_ctrl: false,
            sticky_alt: false,
        }
    }

    pub fn feed(&mut self, bytes: &[u8]) {
        self.parser.process(bytes);
        if self.scrollback > 0 {
            self.parser.screen_mut().set_scrollback(self.scrollback);
            self.scrollback = self.parser.screen().scrollback();
        }
    }

    pub fn resize(&mut self, cols: u16, rows: u16) -> bool {
        let cols = cols.max(20);
        let rows = rows.max(5);
        if cols == self.cols && rows == self.rows {
            return false;
        }
        self.cols = cols;
        self.rows = rows;
        self.parser.screen_mut().set_size(
            NonZeroU16::new(rows).expect("rows >= 5"),
            NonZeroU16::new(cols).expect("cols >= 20"),
        );
        true
    }

    pub fn visible_text(&self) -> String {
        self.parser.screen().contents()
    }

    pub fn reset_scrollback(&mut self) {
        if self.scrollback != 0 {
            self.scrollback = 0;
            self.parser.screen_mut().set_scrollback(0);
        }
    }
}

/// Mengkodekan karakter tunggal dengan modifier sticky `CTRL` / `ALT` seperti Termux.
pub fn encode_char_with_modifiers(ch: char, ctrl: bool, alt: bool) -> Vec<u8> {
    let mut code = ch as u32;
    if ctrl {
        code = match ch {
            'a'..='z' => (ch as u32) - ('a' as u32) + 1,
            'A'..='Z' => (ch as u32) - ('A' as u32) + 1,
            ' ' | '2' => 0,
            '[' | '3' => 27,
            '\\' | '4' => 28,
            ']' | '5' => 29,
            '^' | '6' => 30,
            '_' | '7' | '/' => 31,
            '8' => 127,
            _ => code,
        };
    }
    let mut out = Vec::with_capacity(6);
    if alt {
        out.push(0x1B);
    }
    if code <= 0x7F {
        out.push(code as u8);
    } else if let Some(c) = char::from_u32(code) {
        let mut buf = [0u8; 4];
        out.extend_from_slice(c.encode_utf8(&mut buf).as_bytes());
    }
    out
}

fn format_cursor_seq(final_char: char, ctrl: bool, alt: bool, app_cursor: bool) -> Vec<u8> {
    let mut xterm_mod = 1u8;
    if alt {
        xterm_mod += 2;
    }
    if ctrl {
        xterm_mod += 4;
    }
    if xterm_mod > 1 {
        format!("\x1b[1;{xterm_mod}{final_char}").into_bytes()
    } else if app_cursor {
        format!("\x1bO{final_char}").into_bytes()
    } else {
        format!("\x1b[{final_char}").into_bytes()
    }
}

fn format_tilde_seq(code: u8, ctrl: bool, alt: bool) -> Vec<u8> {
    let mut xterm_mod = 1u8;
    if alt {
        xterm_mod += 2;
    }
    if ctrl {
        xterm_mod += 4;
    }
    if xterm_mod > 1 {
        format!("\x1b[{code};{xterm_mod}~").into_bytes()
    } else {
        format!("\x1b[{code}~").into_bytes()
    }
}

/// Mengubah `egui::Event` menjadi byte urutan VT100/xterm dengan dukungan sticky `CTRL` & `ALT`.
pub fn encode_egui_event_with_sticky(
    ev: &Event,
    app_cursor: bool,
    bracketed_paste: bool,
    sticky_ctrl: &mut bool,
    sticky_alt: &mut bool,
) -> Option<Vec<u8>> {
    match ev {
        Event::Text(text) if !text.is_empty() => {
            if *sticky_ctrl || *sticky_alt {
                let mut out = Vec::new();
                let mut chars = text.chars();
                if let Some(first) = chars.next() {
                    out.extend_from_slice(&encode_char_with_modifiers(
                        first,
                        *sticky_ctrl,
                        *sticky_alt,
                    ));
                    *sticky_ctrl = false;
                    *sticky_alt = false;
                }
                for rest in chars {
                    let mut buf = [0u8; 4];
                    out.extend_from_slice(rest.encode_utf8(&mut buf).as_bytes());
                }
                Some(out)
            } else {
                Some(text.as_bytes().to_vec())
            }
        }
        Event::Paste(text) if !text.is_empty() => {
            *sticky_ctrl = false;
            *sticky_alt = false;
            if bracketed_paste {
                let mut buf = Vec::with_capacity(text.len() + 12);
                buf.extend_from_slice(b"\x1b[200~");
                buf.extend_from_slice(text.as_bytes());
                buf.extend_from_slice(b"\x1b[201~");
                Some(buf)
            } else {
                Some(text.as_bytes().to_vec())
            }
        }
        Event::Copy => {
            *sticky_ctrl = false;
            *sticky_alt = false;
            Some(vec![0x03])
        }
        Event::Cut => {
            *sticky_ctrl = false;
            *sticky_alt = false;
            Some(vec![0x18])
        }
        Event::Key { key, pressed: true, modifiers, .. } => {
            if modifiers.ctrl && modifiers.shift {
                return None;
            }
            let eff_ctrl = modifiers.ctrl || *sticky_ctrl;
            let eff_alt = modifiers.alt || *sticky_alt;
            if eff_ctrl
                && !eff_alt
                && let Some(ctrl_byte) = key_to_ctrl_byte(*key)
            {
                *sticky_ctrl = false;
                *sticky_alt = false;
                return Some(vec![ctrl_byte]);
            }
            if eff_ctrl
                && eff_alt
                && let Some(ctrl_byte) = key_to_ctrl_byte(*key)
            {
                *sticky_ctrl = false;
                *sticky_alt = false;
                return Some(vec![0x1B, ctrl_byte]);
            }
            let bytes = match key {
                Key::Enter => Some(if eff_alt { b"\x1b\r".to_vec() } else { b"\r".to_vec() }),
                Key::Backspace => Some(if eff_alt { b"\x1b\x7f".to_vec() } else { b"\x7f".to_vec() }),
                Key::Tab => Some(if eff_alt { b"\x1b\t".to_vec() } else { b"\t".to_vec() }),
                Key::Escape => Some(b"\x1b".to_vec()),
                Key::ArrowUp => Some(format_cursor_seq('A', eff_ctrl, eff_alt, app_cursor)),
                Key::ArrowDown => Some(format_cursor_seq('B', eff_ctrl, eff_alt, app_cursor)),
                Key::ArrowRight => Some(format_cursor_seq('C', eff_ctrl, eff_alt, app_cursor)),
                Key::ArrowLeft => Some(format_cursor_seq('D', eff_ctrl, eff_alt, app_cursor)),
                Key::Home => Some(format_cursor_seq('H', eff_ctrl, eff_alt, app_cursor)),
                Key::End => Some(format_cursor_seq('F', eff_ctrl, eff_alt, app_cursor)),
                Key::Insert => Some(format_tilde_seq(2, eff_ctrl, eff_alt)),
                Key::Delete => Some(format_tilde_seq(3, eff_ctrl, eff_alt)),
                Key::PageUp => Some(format_tilde_seq(5, eff_ctrl, eff_alt)),
                Key::PageDown => Some(format_tilde_seq(6, eff_ctrl, eff_alt)),
                Key::F1 => Some(b"\x1bOP".to_vec()),
                Key::F2 => Some(b"\x1bOQ".to_vec()),
                Key::F3 => Some(b"\x1bOR".to_vec()),
                Key::F4 => Some(b"\x1bOS".to_vec()),
                Key::F5 => Some(b"\x1b[15~".to_vec()),
                Key::F6 => Some(b"\x1b[17~".to_vec()),
                Key::F7 => Some(b"\x1b[18~".to_vec()),
                Key::F8 => Some(b"\x1b[19~".to_vec()),
                Key::F9 => Some(b"\x1b[20~".to_vec()),
                Key::F10 => Some(b"\x1b[21~".to_vec()),
                Key::F11 => Some(b"\x1b[23~".to_vec()),
                Key::F12 => Some(b"\x1b[24~".to_vec()),
                _ => None,
            };
            if bytes.is_some() {
                *sticky_ctrl = false;
                *sticky_alt = false;
            }
            bytes
        }
        _ => None,
    }
}

#[cfg(test)]
pub fn encode_egui_event(ev: &Event, app_cursor: bool, bracketed_paste: bool) -> Option<Vec<u8>> {
    let mut c = false;
    let mut a = false;
    encode_egui_event_with_sticky(ev, app_cursor, bracketed_paste, &mut c, &mut a)
}

fn key_to_ctrl_byte(key: Key) -> Option<u8> {
    Some(match key {
        Key::A => 0x01, Key::B => 0x02, Key::C => 0x03, Key::D => 0x04,
        Key::E => 0x05, Key::F => 0x06, Key::G => 0x07, Key::H => 0x08,
        Key::I => 0x09, Key::J => 0x0A, Key::K => 0x0B, Key::L => 0x0C,
        Key::M => 0x0D, Key::N => 0x0E, Key::O => 0x0F, Key::P => 0x10,
        Key::Q => 0x11, Key::R => 0x12, Key::S => 0x13, Key::T => 0x14,
        Key::U => 0x15, Key::V => 0x16, Key::W => 0x17, Key::X => 0x18,
        Key::Y => 0x19, Key::Z => 0x1A,
        Key::OpenBracket => 0x1B,
        Key::Backslash => 0x1C,
        Key::CloseBracket => 0x1D,
        _ => return None,
    })
}

fn ansi_color(idx: u8) -> Color32 {
    const ANSI16: [(u8, u8, u8); 16] = [
        (0x1E, 0x19, 0x26), (0xE6, 0x45, 0x53), (0x7B, 0xF0, 0x8C), (0xFF, 0xC8, 0x2E),
        (0x54, 0xA8, 0xFF), (0xC6, 0x78, 0xDD), (0x56, 0xD4, 0xDD), (0xD8, 0xD2, 0xE5),
        (0x6D, 0x62, 0x80), (0xFF, 0x6A, 0x7A), (0x9C, 0xF8, 0xAA), (0xFF, 0xDF, 0x6B),
        (0x82, 0xC4, 0xFF), (0xDC, 0xA3, 0xEE), (0x7E, 0xEC, 0xF2), (0xFF, 0xFF, 0xFF),
    ];
    if idx < 16 {
        let (r, g, b) = ANSI16[idx as usize];
        return Color32::from_rgb(r, g, b);
    }
    if idx < 232 {
        let n = idx - 16;
        let r = n / 36;
        let g = (n % 36) / 6;
        let b = n % 6;
        let step = |v: u8| if v == 0 { 0 } else { 55 + v * 40 };
        return Color32::from_rgb(step(r), step(g), step(b));
    }
    let gray = 8 + (idx - 232) * 10;
    Color32::from_rgb(gray, gray, gray)
}

fn resolve_color(c: VtColor, default: Color32, bold_bright: bool) -> Color32 {
    match c {
        VtColor::Default => default,
        VtColor::Idx(i) => {
            let idx = if bold_bright && i < 8 { i + 8 } else { i };
            ansi_color(idx)
        }
        VtColor::Rgb(r, g, b) => Color32::from_rgb(r, g, b),
    }
}

#[allow(clippy::too_many_arguments)]
pub fn ui(
    ui: &mut egui::Ui,
    term: &mut TerminalView,
    split_active: bool,
    is_focused: bool,
    inbox_open: bool,
    outbox_open: bool,
    butler_open: bool,
    active_uploads: usize,
    keyboard_enabled: bool,
    skip_paste_this_frame: bool,
) -> TerminalActions {
    let mut actions = TerminalActions::default();
    let panel_rect = ui.max_rect();
    if ui.input(|i| i.pointer.any_pressed())
        && let Some(pos) = ui.ctx().pointer_latest_pos()
        && panel_rect.contains(pos)
    {
        actions.focused_clicked = true;
        if let Some(id) = ui.ctx().memory(|m| m.focused()) {
            ui.ctx().memory_mut(|m| m.surrender_focus(id));
        }
    }

    // 1. Bilah atas Growtopia selaras dengan `TerminalTopBar` versi Android
    if !term.header_hidden {
        let compact = panel_rect.width() < 860.0;
        let session_display = term
            .session_name
            .as_deref()
            .filter(|s| !s.is_empty())
            .unwrap_or(&term.title)
            .to_owned();
        let dims_text = format!("{}×{} • {:.0}pt", term.cols, term.rows, term.font_size);

        let top_bar = egui::Frame::NONE
            .fill(TOOLBAR_BG)
            .inner_margin(egui::Margin::symmetric(8, 5))
            .show(ui, |ui| {
                ui.set_min_width(ui.available_width());
                ui.spacing_mut().item_spacing = vec2(5.0, 5.0);

                if compact {
                    ui.vertical(|ui| {
                        ui.horizontal(|ui| {
                            if theme::terminal_detach_button(ui, "← Lepas")
                                .on_hover_text(
                                    "Kembali ke dunia tanpa menghentikan sesi tmux (Ctrl+Shift+Q)",
                                )
                                .clicked()
                            {
                                actions.detach = true;
                            }

                            let (dot_rect, _) = ui.allocate_exact_size(vec2(10.0, 28.0), Sense::hover());
                            ui.painter()
                                .circle_filled(dot_rect.center(), 4.0, theme::STATUS_WORKING);

                            ui.label(
                                egui::RichText::new(&session_display)
                                    .font(theme::pixel_font(15.0))
                                    .color(theme::GOLD_TRIM),
                            );
                            ui.label(
                                egui::RichText::new(&dims_text)
                                    .font(FontId::monospace(11.0))
                                    .color(theme::TEXT_SECONDARY),
                            );

                            if term.scrollback > 0 {
                                ui.colored_label(
                                    theme::GOLD_BORDER,
                                    format!("-{}", term.scrollback),
                                );
                                if theme::terminal_mini_button(
                                    ui,
                                    "Ke Bawah",
                                    true,
                                    false,
                                    Some(theme::SLOT_BG),
                                    58.0,
                                )
                                .clicked()
                                {
                                    term.reset_scrollback();
                                }
                            }

                            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                                if theme::terminal_mini_button(
                                    ui,
                                    "Hide",
                                    true,
                                    false,
                                    None,
                                    40.0,
                                )
                                .on_hover_text("Sembunyikan header terminal agar layar lebih luas")
                                .clicked()
                                {
                                    term.header_hidden = true;
                                    actions.header_hidden_changed = Some(true);
                                }

                                let split_lbl = if split_active { "Full" } else { "Split" };
                                if theme::terminal_mini_button(
                                    ui,
                                    split_lbl,
                                    true,
                                    split_active,
                                    Some(theme::SLOT_BG),
                                    44.0,
                                )
                                .on_hover_text(
                                    "Beralih tampilan 2 panel (Terminal + Dunia) / layar penuh",
                                )
                                .clicked()
                                {
                                    actions.toggle_split = true;
                                }
                            });
                        });

                        ui.horizontal_wrapped(|ui| {
                            draw_terminal_action_buttons(
                                ui,
                                term,
                                inbox_open,
                                outbox_open,
                                butler_open,
                                active_uploads,
                                &mut actions,
                            );
                        });
                    });
                } else {
                    ui.horizontal(|ui| {
                        if theme::terminal_detach_button(ui, "← Lepas")
                            .on_hover_text(
                                "Kembali ke dunia tanpa menghentikan sesi tmux (Ctrl+Shift+Q)",
                            )
                            .clicked()
                        {
                            actions.detach = true;
                        }

                        let (dot_rect, _) = ui.allocate_exact_size(vec2(10.0, 28.0), Sense::hover());
                        ui.painter()
                            .circle_filled(dot_rect.center(), 4.0, theme::STATUS_WORKING);

                        ui.label(
                            egui::RichText::new(&session_display)
                                .font(theme::pixel_font(15.0))
                                .color(theme::GOLD_TRIM),
                        );
                        ui.label(
                            egui::RichText::new(&dims_text)
                                .font(FontId::monospace(11.0))
                                .color(theme::TEXT_SECONDARY),
                        );

                        if term.scrollback > 0 {
                            ui.colored_label(
                                theme::GOLD_BORDER,
                                format!("Scroll -{}", term.scrollback),
                            );
                            if theme::terminal_mini_button(
                                ui,
                                "Ke Bawah",
                                true,
                                false,
                                Some(theme::SLOT_BG),
                                62.0,
                            )
                            .clicked()
                            {
                                term.reset_scrollback();
                            }
                        }

                        ui.separator();

                        draw_terminal_action_buttons(
                            ui,
                            term,
                            inbox_open,
                            outbox_open,
                            butler_open,
                            active_uploads,
                            &mut actions,
                        );

                        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                            if theme::terminal_mini_button(ui, "Hide", true, false, None, 40.0)
                                .on_hover_text("Sembunyikan header terminal agar layar lebih luas")
                                .clicked()
                            {
                                term.header_hidden = true;
                                actions.header_hidden_changed = Some(true);
                            }

                            let split_lbl = if split_active { "Full" } else { "Split" };
                            if theme::terminal_mini_button(
                                ui,
                                split_lbl,
                                true,
                                split_active,
                                Some(theme::SLOT_BG),
                                44.0,
                            )
                            .on_hover_text(
                                "Beralih tampilan 2 panel (Terminal + Dunia) / layar penuh",
                            )
                            .clicked()
                            {
                                actions.toggle_split = true;
                            }
                        });
                    });
                }
            });
        let bar_rect = top_bar.response.rect;
        ui.painter().line_segment(
            [bar_rect.left_bottom(), bar_rect.right_bottom()],
            Stroke::new(1.0, theme::GOLD_BORDER.gamma_multiply(0.5)),
        );
    }

    // 2. Hitung tinggi ruang kanvas terminal & sisakan ruang ExtraKeysBar di bawah
    let narrow_extra_keys = panel_rect.width() < 600.0;
    let extra_bar_h = if term.extra_keys_visible {
        if narrow_extra_keys { 70.0 } else { 40.0 }
    } else {
        0.0
    };
    let canvas_h = (ui.available_height() - extra_bar_h).max(60.0);
    let (rect, resp) = ui.allocate_exact_size(vec2(ui.available_width(), canvas_h), Sense::click_and_drag());
    if resp.clicked() {
        actions.focused_clicked = true;
    }
    let painter = ui.painter_at(rect);
    painter.rect_filled(rect, 0.0, DEFAULT_BG);
    if split_active {
        let border_col = if is_focused {
            theme::GOLD_BORDER
        } else {
            theme::PANEL_BEVEL
        };
        painter.rect_stroke(rect, 0.0, Stroke::new(2.0, border_col), egui::StrokeKind::Inside);
    }

    let pad = 8.0;
    let font = FontId::monospace(term.font_size);
    let sample = painter.layout_no_wrap("M".to_owned(), font.clone(), DEFAULT_FG);
    let cell_w = sample.size().x.max(6.0);
    let cell_h = (sample.size().y * 1.12).max(12.0);

    let inner_w = (rect.width() - pad * 2.0).max(cell_w * 20.0);
    let inner_h = (rect.height() - pad * 2.0).max(cell_h * 5.0);
    let target_cols = (inner_w / cell_w).floor().clamp(20.0, 400.0) as u16;
    let target_rows = (inner_h / cell_h).floor().clamp(5.0, 200.0) as u16;
    if term.resize(target_cols, target_rows) {
        actions.resized = Some((target_cols, target_rows));
    }

    // Scroll wheel mouse untuk scrollback
    let wheel_y = ui.ctx().input(|i| i.smooth_scroll_delta.y);
    if wheel_y.abs() > 0.1 && rect.contains(ui.ctx().pointer_latest_pos().unwrap_or(Pos2::ZERO)) {
        term.scroll_accum += wheel_y / cell_h;
        let step = term.scroll_accum.trunc() as isize;
        if step != 0 {
            term.scroll_accum -= step as f32;
            let next = (term.scrollback as isize + step).max(0) as usize;
            term.parser.screen_mut().set_scrollback(next);
            term.scrollback = term.parser.screen().scrollback();
        }
    }

    // Input keyboard hanya diproses jika tidak ada panel/modal lain yang memegang fokus teks
    let app_cursor = term.parser.screen().application_cursor();
    let bracketed_paste = term.parser.screen().bracketed_paste();
    if keyboard_enabled {
        let events = ui.ctx().input(|i| i.events.clone());
        for ev in &events {
            if skip_paste_this_frame {
                if matches!(ev, Event::Paste(_) | Event::PasteImage(_)) {
                    continue;
                }
                if let Event::Key {
                    key: Key::V,
                    pressed: true,
                    modifiers,
                    ..
                } = ev
                    && (modifiers.ctrl || modifiers.command)
                    && !modifiers.alt
                    && !modifiers.shift
                {
                    continue;
                }
            }
            if let Event::Key { key, pressed: true, modifiers, .. } = ev
                && modifiers.ctrl
                && modifiers.shift
            {
                match key {
                    Key::C => {
                        ui.ctx().copy_text(term.visible_text());
                        continue;
                    }
                    Key::V => {
                        ui.ctx().send_viewport_cmd(ViewportCommand::RequestPaste);
                        continue;
                    }
                    Key::Q => {
                        actions.detach = true;
                        continue;
                    }
                    _ => {}
                }
            }
            if let Some(bytes) = encode_egui_event_with_sticky(
                ev,
                app_cursor,
                bracketed_paste,
                &mut term.sticky_ctrl,
                &mut term.sticky_alt,
            ) {
                term.reset_scrollback();
                actions.input_chunks.push(bytes);
            }
        }
    }

    // Gambar grid sel VT100 secara batch per run gaya
    let screen = term.parser.screen();
    let origin_x = rect.min.x + pad;
    let origin_y = rect.min.y + pad;

    for r in 0..term.rows {
        let y = origin_y + r as f32 * cell_h;
        let mut c = 0u16;
        while c < term.cols {
            let Some(cell) = screen.cell(r, c) else {
                c += 1;
                continue;
            };
            if cell.is_wide_continuation() {
                c += 1;
                continue;
            }
            let (fg, bg) = cell_colors(cell);
            let underline = cell.underline();
            let mut run_text = String::new();
            let start_c = c;
            let mut span_cols = 0u16;

            while c < term.cols {
                let Some(cur) = screen.cell(r, c) else { break };
                if cur.is_wide_continuation() {
                    c += 1;
                    continue;
                }
                let (cfg, cbg) = cell_colors(cur);
                if cfg != fg || cbg != bg || cur.underline() != underline {
                    break;
                }
                let txt = cur.contents();
                if txt.is_empty() {
                    run_text.push(' ');
                } else {
                    run_text.push_str(txt);
                }
                let w_cols = if cur.is_wide() { 2 } else { 1 };
                span_cols += w_cols;
                c += w_cols;
            }

            let run_x = origin_x + start_c as f32 * cell_w;
            let run_w = span_cols as f32 * cell_w;
            if bg != DEFAULT_BG {
                painter.rect_filled(
                    Rect::from_min_size(pos2(run_x, y), vec2(run_w, cell_h)),
                    0.0,
                    bg,
                );
            }
            if !run_text.trim().is_empty() {
                painter.text(
                    pos2(run_x, y),
                    Align2::LEFT_TOP,
                    run_text,
                    font.clone(),
                    fg,
                );
            }
            if underline {
                let uy = y + cell_h - 1.5;
                painter.line_segment([pos2(run_x, uy), pos2(run_x + run_w, uy)], Stroke::new(1.0, fg));
            }
        }
    }

    if term.scrollback == 0 && !screen.hide_cursor() {
        let (cr, cc) = screen.cursor_position();
        if cr < term.rows && cc < term.cols {
            let cur_rect = Rect::from_min_size(
                pos2(origin_x + cc as f32 * cell_w, origin_y + cr as f32 * cell_h),
                vec2(cell_w, cell_h),
            );
            painter.rect_filled(cur_rect, 1.0, CURSOR_COLOR.gamma_multiply(0.38));
            painter.rect_stroke(cur_rect, 1.0, Stroke::new(1.0, CURSOR_COLOR), egui::StrokeKind::Inside);
        }
    }

    // Pill mengambang pojok kanan atas untuk memunculkan kembali header jika disembunyikan
    if term.header_hidden {
        let pill_rect = Rect::from_min_size(pos2(rect.right() - 88.0, rect.top() + 8.0), vec2(80.0, 28.0));
        let pill_resp = ui.interact(pill_rect, ui.scope_id().with("term_show_header"), Sense::click());
        let pill_border = if pill_resp.hovered() {
            theme::GOLD_TRIM
        } else {
            theme::GOLD_BORDER.gamma_multiply(0.8)
        };
        painter.rect_filled(pill_rect, 6.0, theme::PANEL_BG.gamma_multiply(0.9));
        painter.rect_stroke(
            pill_rect,
            6.0,
            Stroke::new(1.0, pill_border),
            egui::StrokeKind::Inside,
        );
        let pill_galley =
            painter.layout_no_wrap("▼ Header".to_owned(), theme::pixel_font(13.0), theme::GOLD_TRIM);
        let pill_pos = pos2(
            (pill_rect.center().x - pill_galley.size().x * 0.5).round(),
            (pill_rect.center().y - pill_galley.size().y * 0.5).round(),
        );
        painter.galley(pill_pos, pill_galley, theme::GOLD_TRIM);
        if pill_resp.clicked() {
            term.header_hidden = false;
            actions.header_hidden_changed = Some(false);
        }
    }

    // 3. ExtraKeysBar ala Termux (`ExtraKeysBar.kt` Android) di bagian bawah
    if term.extra_keys_visible {
        let bar_frame = egui::Frame::NONE
            .fill(EXTRA_BAR_BG)
            .inner_margin(egui::Margin::symmetric(6, 5))
            .show(ui, |ui| {
                ui.set_min_width(ui.available_width());
                ui.spacing_mut().item_spacing = vec2(4.0, 4.0);
                let mut pending_seq: Option<Vec<u8>> = None;

                if narrow_extra_keys {
                    ui.vertical(|ui| {
                        ui.horizontal(|ui| {
                            if draw_extra_key_chip(ui, "ESC", false, false, 34.0).clicked() {
                                pending_seq = Some(b"\x1b".to_vec());
                            }
                            for ch in ['/', '-'] {
                                if draw_extra_key_chip(ui, &ch.to_string(), false, true, 30.0)
                                    .clicked()
                                {
                                    pending_seq = Some(encode_char_with_modifiers(
                                        ch,
                                        term.sticky_ctrl,
                                        term.sticky_alt,
                                    ));
                                }
                            }
                            if draw_extra_key_chip(ui, "Ctrl+C", false, false, 48.0).clicked() {
                                pending_seq = Some(vec![0x03]);
                            }
                            for (lbl, final_ch, is_sym) in [
                                ("HOME", 'H', false),
                                ("↑", 'A', true),
                                ("END", 'F', false),
                            ] {
                                if draw_extra_key_chip(ui, lbl, false, is_sym, if is_sym { 30.0 } else { 42.0 }).clicked() {
                                    pending_seq = Some(format_cursor_seq(
                                        final_ch,
                                        term.sticky_ctrl,
                                        term.sticky_alt,
                                        app_cursor,
                                    ));
                                }
                            }
                            if draw_extra_key_chip(ui, "PgUp", false, false, 38.0).clicked() {
                                pending_seq = Some(format_tilde_seq(
                                    5,
                                    term.sticky_ctrl,
                                    term.sticky_alt,
                                ));
                            }
                        });
                        ui.horizontal(|ui| {
                            if draw_extra_key_chip(ui, "TAB", false, false, 34.0).clicked() {
                                let seq = if term.sticky_alt {
                                    b"\x1b\t".to_vec()
                                } else {
                                    b"\t".to_vec()
                                };
                                pending_seq = Some(seq);
                            }
                            if draw_extra_key_chip(ui, "CTRL", term.sticky_ctrl, false, 40.0)
                                .clicked()
                            {
                                term.sticky_ctrl = !term.sticky_ctrl;
                                actions.extra_key_pressed = true;
                            }
                            if draw_extra_key_chip(ui, "ALT", term.sticky_alt, false, 34.0)
                                .clicked()
                            {
                                term.sticky_alt = !term.sticky_alt;
                                actions.extra_key_pressed = true;
                            }
                            for (lbl, final_ch) in [("←", 'D'), ("↓", 'B'), ("→", 'C')] {
                                if draw_extra_key_chip(ui, lbl, false, true, 30.0).clicked() {
                                    pending_seq = Some(format_cursor_seq(
                                        final_ch,
                                        term.sticky_ctrl,
                                        term.sticky_alt,
                                        app_cursor,
                                    ));
                                }
                            }
                            if draw_extra_key_chip(ui, "PgDn", false, false, 38.0).clicked() {
                                pending_seq = Some(format_tilde_seq(
                                    6,
                                    term.sticky_ctrl,
                                    term.sticky_alt,
                                ));
                            }
                        });
                    });
                } else {
                    ui.horizontal(|ui| {
                        if draw_extra_key_chip(ui, "ESC", false, false, 36.0).clicked() {
                            pending_seq = Some(b"\x1b".to_vec());
                        }
                        if draw_extra_key_chip(ui, "TAB", false, false, 36.0).clicked() {
                            let seq = if term.sticky_alt {
                                b"\x1b\t".to_vec()
                            } else {
                                b"\t".to_vec()
                            };
                            pending_seq = Some(seq);
                        }
                        if draw_extra_key_chip(ui, "CTRL", term.sticky_ctrl, false, 42.0).clicked()
                        {
                            term.sticky_ctrl = !term.sticky_ctrl;
                            actions.extra_key_pressed = true;
                        }
                        if draw_extra_key_chip(ui, "ALT", term.sticky_alt, false, 36.0).clicked() {
                            term.sticky_alt = !term.sticky_alt;
                            actions.extra_key_pressed = true;
                        }
                        if draw_extra_key_chip(ui, "Ctrl+C", false, false, 50.0).clicked() {
                            pending_seq = Some(vec![0x03]);
                        }
                        for ch in ['-', '/'] {
                            if draw_extra_key_chip(ui, &ch.to_string(), false, true, 28.0).clicked()
                            {
                                pending_seq = Some(encode_char_with_modifiers(
                                    ch,
                                    term.sticky_ctrl,
                                    term.sticky_alt,
                                ));
                            }
                        }
                        for (lbl, final_ch, is_sym) in [
                            ("←", 'D', true),
                            ("↓", 'B', true),
                            ("↑", 'A', true),
                            ("→", 'C', true),
                            ("HOME", 'H', false),
                            ("END", 'F', false),
                        ] {
                            if draw_extra_key_chip(
                                ui,
                                lbl,
                                false,
                                is_sym,
                                if is_sym { 30.0 } else { 44.0 },
                            )
                            .clicked()
                            {
                                pending_seq = Some(format_cursor_seq(
                                    final_ch,
                                    term.sticky_ctrl,
                                    term.sticky_alt,
                                    app_cursor,
                                ));
                            }
                        }
                        for (lbl, code) in [("PgUp", 5u8), ("PgDn", 6u8)] {
                            if draw_extra_key_chip(ui, lbl, false, false, 40.0).clicked() {
                                pending_seq = Some(format_tilde_seq(
                                    code,
                                    term.sticky_ctrl,
                                    term.sticky_alt,
                                ));
                            }
                        }
                    });
                }

                if let Some(seq) = pending_seq {
                    term.sticky_ctrl = false;
                    term.sticky_alt = false;
                    term.reset_scrollback();
                    actions.extra_key_pressed = true;
                    actions.input_chunks.push(seq);
                }
            });
        let bar_rect = bar_frame.response.rect;
        ui.painter().line_segment(
            [bar_rect.left_top(), bar_rect.right_top()],
            Stroke::new(1.0, Color32::from_rgb(0x34, 0x34, 0x4A).gamma_multiply(0.6)),
        );
    }

    actions
}

fn draw_terminal_action_buttons(
    ui: &mut egui::Ui,
    term: &mut TerminalView,
    inbox_open: bool,
    outbox_open: bool,
    butler_open: bool,
    active_uploads: usize,
    actions: &mut TerminalActions,
) {
    if theme::terminal_mini_button(
        ui,
        "A-",
        term.font_size > MIN_FONT_SIZE,
        false,
        None,
        30.0,
    )
    .on_hover_text("Perkecil huruf terminal")
    .clicked()
    {
        term.font_size = (term.font_size - 1.0).clamp(MIN_FONT_SIZE, MAX_FONT_SIZE);
        actions.font_size_changed = Some(term.font_size);
    }

    if theme::terminal_mini_button(
        ui,
        "A+",
        term.font_size < MAX_FONT_SIZE,
        false,
        None,
        30.0,
    )
    .on_hover_text("Perbesar huruf terminal")
    .clicked()
    {
        term.font_size = (term.font_size + 1.0).clamp(MIN_FONT_SIZE, MAX_FONT_SIZE);
        actions.font_size_changed = Some(term.font_size);
    }

    if theme::terminal_mini_button(ui, "Salin", true, false, None, 44.0)
        .on_hover_text("Salin teks layar terminal (Ctrl+Shift+C)")
        .clicked()
    {
        ui.ctx().copy_text(term.visible_text());
    }

    if theme::terminal_mini_button(ui, "Tempel", true, false, None, 50.0)
        .on_hover_text("Tempel teks dari clipboard (Ctrl+Shift+V)")
        .clicked()
    {
        ui.ctx().send_viewport_cmd(ViewportCommand::RequestPaste);
    }

    let session_label = term.session_name.as_deref().unwrap_or("shell");
    let inbox_lbl = if active_uploads > 0 {
        format!("Inbox({active_uploads})")
    } else {
        "Inbox".to_owned()
    };
    if theme::terminal_mini_button(
        ui,
        &inbox_lbl,
        true,
        inbox_open,
        Some(theme::AMBER_DEEP.gamma_multiply(0.85)),
        50.0,
    )
    .on_hover_text(format!(
        "Lampirkan & unggah file ke ~/roxterm-inbox/ untuk sesi {session_label}"
    ))
    .clicked()
    {
        actions.toggle_inbox = true;
    }

    if theme::terminal_mini_button(
        ui,
        "Outbox",
        true,
        outbox_open,
        Some(theme::TEAL_DARK),
        52.0,
    )
    .on_hover_text(format!(
        "Jelajahi & unduh file hasil kerja dari ~/roxterm-outbox/ (sesi {session_label})"
    ))
    .clicked()
    {
        actions.toggle_outbox = true;
    }

    if theme::terminal_mini_button(
        ui,
        "Butler",
        true,
        butler_open,
        Some(theme::SLOT_BG),
        48.0,
    )
    .on_hover_text("Buka papan To-Do & Orchestrator Royal Butler")
    .clicked()
    {
        actions.toggle_butler = true;
    }

    if theme::terminal_mini_button(ui, "Keys", true, term.extra_keys_visible, None, 40.0)
        .on_hover_text("Tampilkan/sembunyikan bilah tombol ExtraKeys Termux")
        .clicked()
    {
        term.extra_keys_visible = !term.extra_keys_visible;
        actions.extra_keys_changed = Some(term.extra_keys_visible);
    }
}

fn draw_extra_key_chip(
    ui: &mut egui::Ui,
    label: &str,
    active: bool,
    is_symbol: bool,
    min_w: f32,
) -> egui::Response {
    const KEY_BG: Color32 = Color32::from_rgb(0x19, 0x1D, 0x24);
    const KEY_PRESSED: Color32 = Color32::from_rgb(0x2B, 0x32, 0x40);
    const KEY_BORDER: Color32 = Color32::from_rgb(0x26, 0x2C, 0x37);
    const KEY_PRESSED_BORDER: Color32 = Color32::from_rgb(0x53, 0x5E, 0x73);
    const KEY_ACTIVE_BG: Color32 = Color32::from_rgb(0x16, 0x33, 0x2D);
    const KEY_ACTIVE_PRESSED: Color32 = Color32::from_rgb(0x1D, 0x43, 0x3B);
    const WORD_TEXT: Color32 = Color32::from_rgb(0xD5, 0xDC, 0xE6);

    let font = if is_symbol {
        FontId::monospace(14.0)
    } else {
        FontId::monospace(11.0)
    };
    let fg_color = if active {
        theme::STATUS_WORKING
    } else if is_symbol {
        theme::TEXT_PRIMARY
    } else {
        WORD_TEXT
    };
    let galley = ui.painter().layout_no_wrap(label.to_owned(), font, fg_color);
    let desired = vec2((galley.size().x + 12.0).max(min_w), 28.0);
    let (rect, resp) = ui.allocate_exact_size(desired, Sense::click());
    if ui.is_rect_visible(rect) {
        let down = resp.is_pointer_button_down_on();
        let hovered = resp.hovered();
        let bg = match (active, down || hovered) {
            (true, true) => KEY_ACTIVE_PRESSED,
            (true, false) => KEY_ACTIVE_BG,
            (false, true) => KEY_PRESSED,
            (false, false) => KEY_BG,
        };
        let border = if active {
            theme::STATUS_WORKING
        } else if down || hovered {
            KEY_PRESSED_BORDER
        } else {
            KEY_BORDER
        };
        let painter = ui.painter();
        painter.rect_filled(rect, 5.0, bg);
        painter.rect_stroke(
            rect,
            5.0,
            Stroke::new(1.0, border),
            egui::StrokeKind::Inside,
        );
        let center = rect.center();
        let text_pos = pos2(
            (center.x - galley.size().x * 0.5).round(),
            (center.y - galley.size().y * 0.5).round(),
        );
        painter.galley(text_pos, galley, fg_color);
        if active {
            let ind = Rect::from_min_size(
                pos2((center.x - 7.0).round(), rect.bottom() - 4.0),
                vec2(14.0, 2.0),
            );
            painter.rect_filled(ind, 1.0, theme::STATUS_WORKING);
        }
    }
    resp
}

fn cell_colors(cell: &vt100::Cell) -> (Color32, Color32) {
    let mut fg = resolve_color(cell.fgcolor(), DEFAULT_FG, cell.bold());
    let mut bg = resolve_color(cell.bgcolor(), DEFAULT_BG, false);
    if cell.inverse() {
        std::mem::swap(&mut fg, &mut bg);
    }
    if cell.dim() {
        fg = fg.gamma_multiply(0.65);
    }
    (fg, bg)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn encode_keys_ctrl_arrows_and_paste() {
        let ctrl_c = encode_egui_event(&Event::Copy, false, false).unwrap();
        assert_eq!(ctrl_c, vec![0x03]);

        let up_normal = encode_egui_event(
            &Event::Key {
                key: Key::ArrowUp,
                physical_key: None,
                pressed: true,
                repeat: false,
                modifiers: egui::Modifiers::NONE,
            },
            false,
            false,
        )
        .unwrap();
        assert_eq!(up_normal, b"\x1b[A");

        let up_app = encode_egui_event(
            &Event::Key {
                key: Key::ArrowUp,
                physical_key: None,
                pressed: true,
                repeat: false,
                modifiers: egui::Modifiers::NONE,
            },
            true,
            false,
        )
        .unwrap();
        assert_eq!(up_app, b"\x1bOA");

        let pasted = encode_egui_event(&Event::Paste("ls -la".into()), false, true).unwrap();
        assert_eq!(pasted, b"\x1b[200~ls -la\x1b[201~");
    }

    #[test]
    fn sticky_ctrl_and_alt_modifiers_encode_and_reset() {
        let mut ctrl = true;
        let mut alt = false;
        let bytes = encode_egui_event_with_sticky(
            &Event::Text("c".into()),
            false,
            false,
            &mut ctrl,
            &mut alt,
        )
        .unwrap();
        assert_eq!(bytes, vec![0x03]);
        assert!(!ctrl);

        let mut ctrl2 = true;
        let mut alt2 = true;
        let arrow = encode_egui_event_with_sticky(
            &Event::Key {
                key: Key::ArrowRight,
                physical_key: None,
                pressed: true,
                repeat: false,
                modifiers: egui::Modifiers::NONE,
            },
            false,
            false,
            &mut ctrl2,
            &mut alt2,
        )
        .unwrap();
        assert_eq!(arrow, b"\x1b[1;7C");
        assert!(!ctrl2 && !alt2);
    }

    #[test]
    fn vt100_feed_and_resize() {
        let mut t = TerminalView::new("test".into(), Some("yggdrasil".into()), 40, 10, 14.0, false, true);
        t.feed(b"\x1b[32mhello\x1b[0m world");
        assert!(t.visible_text().contains("hello world"));
        assert!(t.resize(80, 24));
        assert!(!t.resize(80, 24));
    }
}
