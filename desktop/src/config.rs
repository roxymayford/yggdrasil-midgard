//! Penyimpanan profil SSH, pin kunci host (Strict TOFU), dan kredensial aman per platform.
//! Tidak ada passphrase, password, atau private key yang disimpan di file JSON.

use std::collections::HashMap;
use std::fs;
use std::path::PathBuf;

use directories::{ProjectDirs, UserDirs};
use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
pub enum SshAuthMode {
    PrivateKey { key_path: String },
    Password,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
pub struct SshProfile {
    pub id: String,
    pub label: String,
    pub host: String,
    pub port: u16,
    pub username: String,
    pub auth_mode: SshAuthMode,
}

impl SshProfile {
    pub fn default_key_path() -> String {
        if let Some(ud) = UserDirs::new() {
            let ssh_dir = ud.home_dir().join(".ssh");
            for name in ["id_ed25519", "id_rsa"] {
                let candidate = ssh_dir.join(name);
                if candidate.exists() {
                    return candidate.to_string_lossy().into_owned();
                }
            }
        }
        "~/.ssh/id_ed25519".into()
    }

    pub fn validate(&self) -> Result<(), String> {
        if self.host.trim().is_empty() {
            return Err("Host SSH tidak boleh kosong.".into());
        }
        if self.port == 0 {
            return Err("Port SSH harus di antara 1 sampai 65535.".into());
        }
        if self.username.trim().is_empty() {
            return Err("Username SSH tidak boleh kosong.".into());
        }
        if let SshAuthMode::PrivateKey { key_path } = &self.auth_mode
            && key_path.trim().is_empty()
        {
            return Err("Path private key tidak boleh kosong.".into());
        }
        Ok(())
    }
}

impl Default for SshProfile {
    fn default() -> Self {
        Self {
            id: "default".into(),
            label: "Server Utama".into(),
            host: String::new(),
            port: 22,
            username: "ubuntu".into(),
            auth_mode: SshAuthMode::PrivateKey {
                key_path: Self::default_key_path(),
            },
        }
    }
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
pub struct HostKeyPin {
    pub host: String,
    pub port: u16,
    pub algorithm: String,
    pub sha256_fingerprint: String,
    pub first_seen_epoch_ms: u64,
}

#[derive(Clone, PartialEq, Eq, Debug)]
pub struct HostKeyMismatch {
    pub host: String,
    pub port: u16,
    pub expected_fingerprint: String,
    pub actual_fingerprint: String,
    pub actual_algorithm: String,
}

#[derive(Clone, PartialEq, Eq, Debug)]
pub enum HostKeyCheckResult {
    Trusted,
    FirstUse(HostKeyPin),
    Mismatch(HostKeyMismatch),
}

/// Mengevaluasi kunci publik server terhadap daftar pin TOFU tersimpan.
pub fn evaluate_tofu(
    pins: &[HostKeyPin],
    host: &str,
    port: u16,
    algorithm: &str,
    fingerprint: &str,
    now_ms: u64,
) -> HostKeyCheckResult {
    if let Some(existing) = pins.iter().find(|p| p.host == host && p.port == port) {
        if existing.sha256_fingerprint == fingerprint && existing.algorithm == algorithm {
            HostKeyCheckResult::Trusted
        } else {
            HostKeyCheckResult::Mismatch(HostKeyMismatch {
                host: host.to_owned(),
                port,
                expected_fingerprint: existing.sha256_fingerprint.clone(),
                actual_fingerprint: fingerprint.to_owned(),
                actual_algorithm: algorithm.to_owned(),
            })
        }
    } else {
        HostKeyCheckResult::FirstUse(HostKeyPin {
            host: host.to_owned(),
            port,
            algorithm: algorithm.to_owned(),
            sha256_fingerprint: fingerprint.to_owned(),
            first_seen_epoch_ms: now_ms,
        })
    }
}

/// Mengembangkan awalan `~/` menjadi direktori home pengguna lokal.
pub fn expand_tilde_path(raw: &str) -> PathBuf {
    if let Some(rest) = raw.strip_prefix("~/").or_else(|| raw.strip_prefix("~\\"))
        && let Some(ud) = UserDirs::new()
    {
        return ud.home_dir().join(rest);
    }
    PathBuf::from(raw)
}

fn default_true() -> bool {
    true
}

fn default_terminal_font_size() -> f32 {
    14.0
}

/// Profil & preferensi desktop (tersimpan di `prefs.json`, tanpa secret).
#[derive(Serialize, Deserialize, Clone, PartialEq, Debug)]
#[serde(default)]
pub struct DesktopPrefs {
    pub sfx_muted: bool,
    pub sfx_volume: f32,
    pub desktop_notifications: bool,
    #[serde(default = "default_true")]
    pub auto_connect_ssh: bool,
    pub last_profile_id: Option<String>,
    pub show_onscreen_controls: bool,
    pub world_header_hidden: bool,
    pub terminal_header_hidden: bool,
    #[serde(default = "default_true")]
    pub terminal_extra_keys_visible: bool,
    #[serde(default = "default_terminal_font_size")]
    pub terminal_font_size: f32,
    #[serde(default = "default_true")]
    pub terminal_split_view: bool,
    pub desktop_shortcut_created: bool,
    pub last_exe_path: Option<String>,
    #[serde(default)]
    pub session_skins: HashMap<String, String>,
    #[serde(default)]
    pub ratatoskr_bubble_hidden: bool,
}

impl Default for DesktopPrefs {
    fn default() -> Self {
        Self {
            sfx_muted: false,
            sfx_volume: 0.75,
            desktop_notifications: true,
            auto_connect_ssh: true,
            last_profile_id: None,
            show_onscreen_controls: false,
            world_header_hidden: false,
            terminal_header_hidden: false,
            terminal_extra_keys_visible: true,
            terminal_font_size: 14.0,
            terminal_split_view: true,
            desktop_shortcut_created: false,
            last_exe_path: None,
            session_skins: HashMap::new(),
            ratatoskr_bubble_hidden: false,
        }
    }
}

#[derive(Clone)]
pub struct ConfigStore {
    dir: PathBuf,
}

impl ConfigStore {
    pub fn default_store() -> Self {
        let dir = ProjectDirs::from("com.roxymayford", "roxterm", "Yggdrasil")
            .map(|p| p.config_dir().to_path_buf())
            .unwrap_or_else(|| PathBuf::from(".yggdrasil"));
        Self { dir }
    }

    #[cfg(test)]
    pub fn with_dir(dir: PathBuf) -> Self {
        Self { dir }
    }

    fn ensure_dir(&self) -> Result<(), String> {
        fs::create_dir_all(&self.dir).map_err(|e| format!("Gagal membuat folder konfigurasi: {e}"))?;
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let _ = fs::set_permissions(&self.dir, fs::Permissions::from_mode(0o700));
        }
        Ok(())
    }

    fn write_json<T: Serialize + ?Sized>(&self, file: &str, value: &T) -> Result<(), String> {
        self.ensure_dir()?;
        let path = self.dir.join(file);
        let json = serde_json::to_string_pretty(value)
            .map_err(|e| format!("Gagal serialisasi {file}: {e}"))?;
        fs::write(&path, json).map_err(|e| format!("Gagal menulis {file}: {e}"))?;
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let _ = fs::set_permissions(&path, fs::Permissions::from_mode(0o600));
        }
        Ok(())
    }

    pub fn load_profiles(&self) -> Vec<SshProfile> {
        let path = self.dir.join("profiles.json");
        let Ok(data) = fs::read_to_string(path) else {
            return vec![SshProfile::default()];
        };
        let list: Vec<SshProfile> = serde_json::from_str(&data).unwrap_or_default();
        if list.is_empty() { vec![SshProfile::default()] } else { list }
    }

    pub fn save_profiles(&self, profiles: &[SshProfile]) -> Result<(), String> {
        self.write_json("profiles.json", profiles)
    }

    pub fn load_pins(&self) -> Vec<HostKeyPin> {
        let path = self.dir.join("known_hosts.json");
        let Ok(data) = fs::read_to_string(path) else {
            return Vec::new();
        };
        serde_json::from_str(&data).unwrap_or_default()
    }

    pub fn save_pins(&self, pins: &[HostKeyPin]) -> Result<(), String> {
        self.write_json("known_hosts.json", pins)
    }

    pub fn upsert_pin(&self, pin: HostKeyPin) -> Result<(), String> {
        let mut pins = self.load_pins();
        pins.retain(|p| !(p.host == pin.host && p.port == pin.port));
        pins.push(pin);
        self.save_pins(&pins)
    }

    pub fn remove_pin(&self, host: &str, port: u16) -> Result<(), String> {
        let mut pins = self.load_pins();
        pins.retain(|p| !(p.host == host && p.port == port));
        self.save_pins(&pins)
    }

    pub fn load_prefs(&self) -> DesktopPrefs {
        let path = self.dir.join("prefs.json");
        let Ok(data) = fs::read_to_string(path) else {
            return DesktopPrefs::default();
        };
        let mut prefs: DesktopPrefs = serde_json::from_str(&data).unwrap_or_default();
        if !prefs.sfx_volume.is_finite() {
            prefs.sfx_volume = DesktopPrefs::default().sfx_volume;
        }
        prefs.sfx_volume = prefs.sfx_volume.clamp(0.0, 1.0);
        if !prefs.terminal_font_size.is_finite() {
            prefs.terminal_font_size = DesktopPrefs::default().terminal_font_size;
        }
        prefs.terminal_font_size = prefs.terminal_font_size.clamp(10.0, 24.0);
        prefs
    }

    pub fn save_prefs(&self, prefs: &DesktopPrefs) -> Result<(), String> {
        let mut clamped = prefs.clone();
        clamped.sfx_volume = if prefs.sfx_volume.is_finite() {
            prefs.sfx_volume.clamp(0.0, 1.0)
        } else {
            DesktopPrefs::default().sfx_volume
        };
        clamped.terminal_font_size = if prefs.terminal_font_size.is_finite() {
            prefs.terminal_font_size.clamp(10.0, 24.0)
        } else {
            DesktopPrefs::default().terminal_font_size
        };
        self.write_json("prefs.json", &clamped)
    }
}

#[cfg(windows)]
const KEYRING_SERVICE: &str = "yggdrasil-desktop-ssh";

/// Menyimpan password/passphrase di Windows Credential Manager.
#[cfg(windows)]
pub fn store_secret(profile_id: &str, secret: &str) -> Result<(), String> {
    if secret.is_empty() {
        delete_secret(profile_id);
        return Ok(());
    }
    let entry = keyring::Entry::new(KEYRING_SERVICE, profile_id)
        .map_err(|e| format!("Windows Credential Manager gagal dibuka: {e}"))?;
    entry
        .set_password(secret)
        .map_err(|e| format!("Gagal menyimpan kredensial di Windows: {e}"))
}

#[cfg(not(windows))]
pub fn store_secret(_profile_id: &str, _secret: &str) -> Result<(), String> {
    Ok(())
}

#[cfg(windows)]
pub fn load_secret(profile_id: &str) -> Option<String> {
    let entry = keyring::Entry::new(KEYRING_SERVICE, profile_id).ok()?;
    entry.get_password().ok()
}

#[cfg(not(windows))]
pub fn load_secret(_profile_id: &str) -> Option<String> {
    None
}

#[cfg(windows)]
pub fn delete_secret(profile_id: &str) {
    if let Ok(entry) = keyring::Entry::new(KEYRING_SERVICE, profile_id) {
        let _ = entry.delete_credential();
    }
}

#[cfg(not(windows))]
pub fn delete_secret(_profile_id: &str) {}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tofu_checks_first_use_trusted_and_mismatch_per_port() {
        let mut pins = Vec::new();
        let first = evaluate_tofu(&pins, "100.64.0.1", 22, "ssh-ed25519", "SHA256:abc", 1000);
        let pin = match first {
            HostKeyCheckResult::FirstUse(p) => p,
            other => panic!("expected FirstUse, got {other:?}"),
        };
        pins.push(pin);

        assert_eq!(
            evaluate_tofu(&pins, "100.64.0.1", 22, "ssh-ed25519", "SHA256:abc", 2000),
            HostKeyCheckResult::Trusted
        );

        assert!(matches!(
            evaluate_tofu(&pins, "100.64.0.1", 22, "ssh-ed25519", "SHA256:EVIL", 2000),
            HostKeyCheckResult::Mismatch(_)
        ));

        // Port berbeda dianggap entitas host-key terpisah.
        assert!(matches!(
            evaluate_tofu(&pins, "100.64.0.1", 2222, "ssh-ed25519", "SHA256:def", 2000),
            HostKeyCheckResult::FirstUse(_)
        ));
    }

    #[test]
    fn config_store_round_trip_profiles_and_pins() {
        let dir = std::env::temp_dir().join(format!("ygg_cfg_test_{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        let store = ConfigStore::with_dir(dir.clone());

        let profile = SshProfile {
            id: "prod".into(),
            label: "VPS".into(),
            host: "100.64.0.5".into(),
            port: 2222,
            username: "ubuntu".into(),
            auth_mode: SshAuthMode::Password,
        };
        store.save_profiles(std::slice::from_ref(&profile)).unwrap();
        assert_eq!(store.load_profiles(), vec![profile]);

        let pin = HostKeyPin {
            host: "100.64.0.5".into(),
            port: 2222,
            algorithm: "ssh-ed25519".into(),
            sha256_fingerprint: "SHA256:xyz".into(),
            first_seen_epoch_ms: 42,
        };
        store.upsert_pin(pin.clone()).unwrap();
        assert_eq!(store.load_pins(), vec![pin]);
        store.remove_pin("100.64.0.5", 2222).unwrap();
        assert!(store.load_pins().is_empty());

        let prefs = DesktopPrefs {
            sfx_muted: true,
            sfx_volume: 0.42,
            desktop_notifications: false,
            auto_connect_ssh: true,
            last_profile_id: Some("prod".into()),
            show_onscreen_controls: false,
            world_header_hidden: true,
            terminal_header_hidden: false,
            terminal_extra_keys_visible: true,
            terminal_font_size: 16.0,
            terminal_split_view: false,
            desktop_shortcut_created: true,
            last_exe_path: Some("C:\\Apps\\yggdrasil-desktop.exe".into()),
            session_skins: HashMap::from([("yggdrasil".into(), "greed_bot".into())]),
            ratatoskr_bubble_hidden: true,
        };
        store.save_prefs(&prefs).unwrap();
        assert_eq!(store.load_prefs(), prefs);

        // Pastikan prefs.json lama (3 field) tetap terisi nilai default baru dengan aman.
        let legacy: DesktopPrefs =
            serde_json::from_str(r#"{"sfx_muted":true,"sfx_volume":0.5,"desktop_notifications":false}"#)
                .unwrap();
        assert!(legacy.auto_connect_ssh);
        assert!(!legacy.show_onscreen_controls);
        assert!(legacy.terminal_extra_keys_visible);
        assert!(legacy.terminal_split_view);
        assert_eq!(legacy.terminal_font_size, 14.0);
        assert!(legacy.session_skins.is_empty());
        assert!(!legacy.ratatoskr_bubble_hidden);

        let _ = fs::remove_dir_all(&dir);
    }
}
