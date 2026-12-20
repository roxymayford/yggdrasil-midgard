// Sembunyikan jendela konsol di build release Windows.
#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]

mod app;
mod assets;
mod audio;
mod butler;
mod clipboard_img;
mod config;
mod inbox;
mod outbox;
mod shell_escape;
mod ssh;
mod terminal;
mod theme;
mod tray;
mod windows_shell;
mod world;

fn main() -> eframe::Result<()> {
    let mut viewport = eframe::egui::ViewportBuilder::default()
        .with_title("Yggdrasil")
        .with_inner_size([1280.0, 720.0])
        .with_min_inner_size([640.0, 360.0]);
    if let Some(icon) = assets::window_icon() {
        viewport = viewport.with_icon(icon);
    }
    let options = eframe::NativeOptions {
        viewport,
        // OpenGL (glow): paling stabil untuk Intel HD 4000 / GT 630M.
        renderer: eframe::Renderer::Glow,
        ..Default::default()
    };
    eframe::run_native("Yggdrasil", options, Box::new(|cc| Ok(Box::new(app::YggApp::new(cc)))))
}
