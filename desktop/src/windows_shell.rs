//! Integrasi shell Windows: identitas AUMID (agar toast memakai ikon/nama Yggdrasil, bukan PowerShell),
//! ikon toast lokal, serta pembuatan shortcut Desktop & Start Menu berikon resmi.

use std::fs;
use std::path::PathBuf;

use directories::ProjectDirs;

#[cfg_attr(not(windows), allow(dead_code))]
pub const YGGDRASIL_AUMID: &str = "com.roxymayford.roxterm.yggdrasil";

/// Mengembalikan path berkas EXE yang sedang berjalan saat ini.
pub fn current_exe_string() -> Option<String> {
    std::env::current_exe()
        .ok()
        .map(|p| p.to_string_lossy().into_owned())
}

/// Memastikan file ikon PNG lokal tersedia untuk toast WinRT & registrasi AUMID.
#[cfg_attr(not(windows), allow(dead_code))]
pub fn ensure_toast_icon_file() -> Option<PathBuf> {
    let dirs = ProjectDirs::from("com.roxymayford", "roxterm", "Yggdrasil")?;
    let data_dir = dirs.data_local_dir();
    fs::create_dir_all(data_dir).ok()?;
    let icon_path = data_dir.join("yggdrasil-toast-icon.png");
    let png_bytes = crate::assets::launcher_icon_png_bytes();
    let needs_write = match fs::metadata(&icon_path) {
        Ok(meta) => meta.len() != png_bytes.len() as u64,
        Err(_) => true,
    };
    if needs_write {
        fs::write(&icon_path, png_bytes).ok()?;
    }
    Some(icon_path)
}

#[cfg(any(windows, test))]
fn encode_utf16_nul_bytes(value: &str) -> Vec<u8> {
    value
        .encode_utf16()
        .chain(std::iter::once(0u16))
        .flat_map(|unit| unit.to_le_bytes())
        .collect()
}

/// Mendaftarkan AUMID proses & registry HKCU agar notifikasi toast tidak memakai identitas PowerShell,
/// memperbarui shortcut Start Menu, dan membuat shortcut berikon resmi di Desktop saat diminta.
pub fn register_app_identity_and_shortcuts(
    create_desktop_shortcut: bool,
) -> Result<Option<PathBuf>, String> {
    #[cfg(windows)]
    {
        register_windows_impl(create_desktop_shortcut)
    }
    #[cfg(not(windows))]
    {
        let _ = create_desktop_shortcut;
        Ok(None)
    }
}

#[cfg(windows)]
fn register_windows_impl(create_desktop_shortcut: bool) -> Result<Option<PathBuf>, String> {
    use std::path::Path;
    use directories::UserDirs;
    use windows::Win32::Foundation::ERROR_SUCCESS;
    use windows::Win32::System::Com::{
        CLSCTX_INPROC_SERVER, COINIT_APARTMENTTHREADED, CoCreateInstance, CoInitializeEx,
        CoUninitialize, IPersistFile,
    };
    use windows::Win32::System::Registry::{
        HKEY, HKEY_CURRENT_USER, KEY_WRITE, REG_OPTION_NON_VOLATILE, REG_SZ, RegCloseKey,
        RegCreateKeyExW, RegSetValueExW,
    };
    use windows::Win32::UI::Shell::{
        IShellLinkW, SHCNE_CREATE, SHCNF_PATHW, SHChangeNotify,
        SetCurrentProcessExplicitAppUserModelID, ShellLink,
    };
    use windows::core::{HSTRING, Interface, PCWSTR};

    unsafe {
        let _ = SetCurrentProcessExplicitAppUserModelID(&HSTRING::from(YGGDRASIL_AUMID));
    }

    // Daftarkan AUMID di HKCU agar Toast Notification menampilkan nama & ikon Yggdrasil.
    let subkey = format!("Software\\Classes\\AppUserModelId\\{YGGDRASIL_AUMID}");
    let mut hkey = HKEY::default();
    let create_res = unsafe {
        RegCreateKeyExW(
            HKEY_CURRENT_USER,
            &HSTRING::from(subkey),
            None,
            PCWSTR::null(),
            REG_OPTION_NON_VOLATILE,
            KEY_WRITE,
            None,
            &mut hkey,
            None,
        )
    };
    if create_res == ERROR_SUCCESS {
        let display_bytes = encode_utf16_nul_bytes("Yggdrasil");
        let bg_bytes = encode_utf16_nul_bytes("FF120D18");
        unsafe {
            let _ = RegSetValueExW(
                hkey,
                &HSTRING::from("DisplayName"),
                None,
                REG_SZ,
                Some(&display_bytes),
            );
            let _ = RegSetValueExW(
                hkey,
                &HSTRING::from("IconBackgroundColor"),
                None,
                REG_SZ,
                Some(&bg_bytes),
            );
            if let Some(icon_path) = ensure_toast_icon_file() {
                let icon_uri = encode_utf16_nul_bytes(&icon_path.to_string_lossy());
                let _ = RegSetValueExW(
                    hkey,
                    &HSTRING::from("IconUri"),
                    None,
                    REG_SZ,
                    Some(&icon_uri),
                );
            }
            let _ = RegCloseKey(hkey);
        }
    }

    let exe_path = std::env::current_exe()
        .map_err(|e| format!("Gagal menemukan lokasi yggdrasil-desktop.exe: {e}"))?;

    let create_shortcut = |lnk_path: &Path| -> Result<(), String> {
        if let Some(parent) = lnk_path.parent() {
            fs::create_dir_all(parent)
                .map_err(|e| format!("Gagal membuat folder shortcut {}: {e}", parent.display()))?;
        }

        let hr = unsafe { CoInitializeEx(None, COINIT_APARTMENTTHREADED) };
        let should_uninit = hr.is_ok();

        let result = (|| -> Result<(), String> {
            let link: IShellLinkW =
                unsafe { CoCreateInstance(&ShellLink, None, CLSCTX_INPROC_SERVER) }
                    .map_err(|e| format!("Gagal membuat COM IShellLinkW: {e}"))?;
            let exe_str = exe_path.to_string_lossy().into_owned();
            let work_dir = exe_path
                .parent()
                .map(|p| p.to_string_lossy().into_owned())
                .unwrap_or_default();

            unsafe {
                link.SetPath(&HSTRING::from(exe_str.as_str()))
                    .map_err(|e| format!("SetPath shortcut gagal: {e}"))?;
                if !work_dir.is_empty() {
                    link.SetWorkingDirectory(&HSTRING::from(work_dir.as_str()))
                        .map_err(|e| format!("SetWorkingDirectory shortcut gagal: {e}"))?;
                }
                link.SetDescription(&HSTRING::from("Yggdrasil"))
                    .map_err(|e| format!("SetDescription shortcut gagal: {e}"))?;
                link.SetIconLocation(&HSTRING::from(exe_str.as_str()), 0)
                    .map_err(|e| format!("SetIconLocation shortcut gagal: {e}"))?;
            }

            let pf: IPersistFile = link
                .cast()
                .map_err(|e| format!("Gagal cast IPersistFile: {e}"))?;
            let lnk_str = lnk_path.to_string_lossy().into_owned();
            unsafe {
                pf.Save(&HSTRING::from(lnk_str.as_str()), true)
                    .map_err(|e| format!("Gagal menyimpan shortcut {}: {e}", lnk_path.display()))?;
            }

            let wide: Vec<u16> = lnk_str.encode_utf16().chain(std::iter::once(0)).collect();
            unsafe {
                SHChangeNotify(SHCNE_CREATE, SHCNF_PATHW, Some(wide.as_ptr().cast()), None);
            }
            Ok(())
        })();

        if should_uninit {
            unsafe {
                CoUninitialize();
            }
        }
        result
    };

    // Selalu buat/perbarui shortcut Start Menu untuk integrasi taskbar & toast Windows.
    if let Some(appdata) = std::env::var_os("APPDATA") {
        let start_menu_lnk = PathBuf::from(appdata)
            .join("Microsoft")
            .join("Windows")
            .join("Start Menu")
            .join("Programs")
            .join("Yggdrasil.lnk");
        let _ = create_shortcut(&start_menu_lnk);
    }

    if !create_desktop_shortcut {
        return Ok(None);
    }

    let desktop_dir = UserDirs::new()
        .and_then(|u| u.desktop_dir().map(PathBuf::from))
        .or_else(|| UserDirs::new().map(|u| u.home_dir().join("Desktop")))
        .ok_or_else(|| "Folder Desktop Windows tidak ditemukan.".to_owned())?;
    let desktop_lnk = desktop_dir.join("Yggdrasil.lnk");
    create_shortcut(&desktop_lnk)?;
    Ok(Some(desktop_lnk))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn encodes_utf16_nul_and_aumid() {
        assert!(!YGGDRASIL_AUMID.contains("PowerShell"));
        let bytes = encode_utf16_nul_bytes("Ygg");
        assert_eq!(bytes, vec![b'Y', 0, b'g', 0, b'g', 0, 0, 0]);
    }
}
