//! Helper lintas platform untuk menangkap gambar *screenshot* dari clipboard OS
//! (mis. `Win+Shift+S` / *PrintScreen* Windows) menjadi berkas PNG sementara di Inbox.

use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, SystemTime};

static CLIPBOARD_SEQ: AtomicU64 = AtomicU64::new(1);

/// Direktori sementara khusus gambar hasil tempel clipboard (`Ctrl+V`).
pub fn clipboard_temp_dir() -> PathBuf {
    std::env::temp_dir().join("yggdrasil-clipboard")
}

/// Menyimpan buffer RGBA *unmultiplied* menjadi berkas PNG di direktori `dir`.
pub fn save_rgba_to_png_in_dir(
    dir: &Path,
    width: usize,
    height: usize,
    rgba_bytes: &[u8],
) -> Result<PathBuf, String> {
    if width == 0 || height == 0 {
        return Err("Dimensi gambar clipboard tidak valid (0 piksel).".into());
    }
    let expected_len = width
        .checked_mul(height)
        .and_then(|px| px.checked_mul(4))
        .ok_or_else(|| "Ukuran gambar clipboard terlalu besar.".to_owned())?;
    if rgba_bytes.len() != expected_len {
        return Err(format!(
            "Panjang data RGBA tidak sesuai dimensi gambar ({} != {expected_len}).",
            rgba_bytes.len()
        ));
    }
    let w_u32 = u32::try_from(width).map_err(|_| "Lebar gambar terlalu besar.".to_owned())?;
    let h_u32 = u32::try_from(height).map_err(|_| "Tinggi gambar terlalu besar.".to_owned())?;

    std::fs::create_dir_all(dir)
        .map_err(|e| format!("Gagal membuat folder sementara clipboard: {e}"))?;

    let seq = CLIPBOARD_SEQ.fetch_add(1, Ordering::Relaxed);
    let stamp = chrono::Local::now().format("%Y%m%d-%H%M%S");
    let filename = format!("screenshot-{stamp}-{seq:03}.png");
    let out_path = dir.join(filename);

    let img = image::RgbaImage::from_raw(w_u32, h_u32, rgba_bytes.to_vec())
        .ok_or_else(|| "Gagal membentuk buffer gambar RGBA.".to_owned())?;
    img.save_with_format(&out_path, image::ImageFormat::Png)
        .map_err(|e| format!("Gagal menyimpan PNG screenshot: {e}"))?;
    Ok(out_path)
}

/// Mengonversi `egui::ColorImage` (*premultiplied*) dari `Event::PasteImage` menjadi berkas PNG.
pub fn save_color_image_to_png_in_dir(
    dir: &Path,
    color_img: &eframe::egui::ColorImage,
) -> Result<PathBuf, String> {
    let w = color_img.width();
    let h = color_img.height();
    let mut rgba = Vec::with_capacity(color_img.pixels().len().saturating_mul(4));
    for px in color_img.pixels() {
        rgba.extend_from_slice(&px.to_srgba_unmultiplied());
    }
    save_rgba_to_png_in_dir(dir, w, h, &rgba)
}

/// Menyimpan `egui::ColorImage` ke folder sementara clipboard aplikasi.
pub fn save_color_image_to_png(
    color_img: &eframe::egui::ColorImage,
) -> Result<PathBuf, String> {
    save_color_image_to_png_in_dir(&clipboard_temp_dir(), color_img)
}

/// Membaca gambar dari clipboard sistem via `arboard` dan menyimpannya ke folder sementara.
/// Mengembalikan `Ok(None)` jika clipboard sedang tidak berisi gambar.
pub fn try_save_clipboard_image() -> Result<Option<PathBuf>, String> {
    let mut clipboard = match arboard::Clipboard::new() {
        Ok(cb) => cb,
        Err(arboard::Error::ContentNotAvailable) => return Ok(None),
        Err(e) => return Err(format!("Tidak dapat membuka clipboard sistem: {e}")),
    };
    let img = match clipboard.get_image() {
        Ok(img) => img,
        Err(arboard::Error::ContentNotAvailable) => return Ok(None),
        Err(e) => return Err(format!("Gagal membaca gambar dari clipboard: {e}")),
    };
    let path = save_rgba_to_png_in_dir(&clipboard_temp_dir(), img.width, img.height, &img.bytes)?;
    Ok(Some(path))
}

/// Menghapus berkas screenshot sementara yang berusia lebih dari 24 jam agar disk tetap bersih.
pub fn cleanup_old_clipboard_screenshots() {
    let dir = clipboard_temp_dir();
    let Ok(entries) = std::fs::read_dir(dir) else {
        return;
    };
    let cutoff = SystemTime::now().checked_sub(Duration::from_secs(24 * 3600));
    for entry in entries.flatten() {
        let path = entry.path();
        if path.extension().and_then(|e| e.to_str()) != Some("png") {
            continue;
        }
        let Ok(meta) = entry.metadata() else { continue };
        let Ok(modified) = meta.modified() else { continue };
        if let Some(cutoff_time) = cutoff
            && modified < cutoff_time
        {
            let _ = std::fs::remove_file(path);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn saves_rgba_buffer_as_valid_png_file() {
        let dir = std::env::temp_dir().join(format!(
            "yggdrasil-clipboard-test-{}",
            std::process::id()
        ));
        let _ = std::fs::remove_dir_all(&dir);
        let rgba = vec![
            255, 0, 0, 255, // merah
            0, 255, 0, 255, // hijau
            0, 0, 255, 255, // biru
            255, 255, 255, 255, // putih
        ];
        let saved = save_rgba_to_png_in_dir(&dir, 2, 2, &rgba).expect("PNG must save");
        assert!(saved.exists());
        assert_eq!(saved.extension().and_then(|e| e.to_str()), Some("png"));
        let decoded = image::open(&saved).expect("saved PNG must decode cleanly");
        assert_eq!(decoded.width(), 2);
        assert_eq!(decoded.height(), 2);

        let cimg = eframe::egui::ColorImage::from_rgba_unmultiplied([2, 2], &rgba);
        let saved2 = save_color_image_to_png_in_dir(&dir, &cimg).expect("ColorImage must save");
        assert!(saved2.exists());
        assert_ne!(saved, saved2);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn rejects_invalid_rgba_dimensions_or_length() {
        let dir = std::env::temp_dir().join("yggdrasil-clipboard-invalid-test");
        assert!(save_rgba_to_png_in_dir(&dir, 0, 2, &[]).is_err());
        assert!(save_rgba_to_png_in_dir(&dir, 2, 2, &[1, 2, 3]).is_err());
    }
}
