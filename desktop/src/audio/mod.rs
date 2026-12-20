//! Pemutar SFX chiptune ter-embed dari aset audio Android (`app/src/main/res/raw/sfx_*.wav`).

use std::borrow::Cow;
use std::collections::HashMap;
#[cfg(windows)]
use std::io::Cursor;
#[cfg(windows)]
use std::sync::mpsc::{self, SyncSender};
use std::time::{Duration, Instant};

#[cfg_attr(not(any(windows, test)), allow(dead_code))]
#[derive(rust_embed::RustEmbed)]
#[folder = "../app/src/main/res/raw/"]
#[include = "sfx_*.wav"]
struct RawSfxAssets;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum SfxKind {
    Jump,
    Land,
    StepA,
    StepB,
    DoorEnter,
    Interact,
    Proximity,
    PanelOpen,
    PanelClose,
    ToggleOn,
    ToggleOff,
    Connected,
    Disconnected,
    Reconnecting,
    AgentDone,
    AlertApproval,
    AlertError,
    Send,
    KeyTick,
}

impl SfxKind {
    #[cfg(test)]
    pub const ALL: [Self; 19] = [
        Self::Jump,
        Self::Land,
        Self::StepA,
        Self::StepB,
        Self::DoorEnter,
        Self::Interact,
        Self::Proximity,
        Self::PanelOpen,
        Self::PanelClose,
        Self::ToggleOn,
        Self::ToggleOff,
        Self::Connected,
        Self::Disconnected,
        Self::Reconnecting,
        Self::AgentDone,
        Self::AlertApproval,
        Self::AlertError,
        Self::Send,
        Self::KeyTick,
    ];

    #[cfg_attr(not(any(windows, test)), allow(dead_code))]
    pub const fn filename(self) -> &'static str {
        match self {
            Self::Jump => "sfx_jump.wav",
            Self::Land => "sfx_land.wav",
            Self::StepA => "sfx_step_a.wav",
            Self::StepB => "sfx_step_b.wav",
            Self::DoorEnter => "sfx_door_enter.wav",
            Self::Interact => "sfx_interact.wav",
            Self::Proximity => "sfx_proximity.wav",
            Self::PanelOpen => "sfx_panel_open.wav",
            Self::PanelClose => "sfx_panel_close.wav",
            Self::ToggleOn => "sfx_toggle_on.wav",
            Self::ToggleOff => "sfx_toggle_off.wav",
            Self::Connected => "sfx_connected.wav",
            Self::Disconnected => "sfx_disconnected.wav",
            Self::Reconnecting => "sfx_reconnecting.wav",
            Self::AgentDone => "sfx_agent_done.wav",
            Self::AlertApproval => "sfx_alert_approval.wav",
            Self::AlertError => "sfx_alert_error.wav",
            Self::Send => "sfx_send.wav",
            Self::KeyTick => "sfx_key_tick.wav",
        }
    }

    pub const fn base_gain(self) -> f32 {
        match self {
            Self::StepA | Self::StepB => 0.45,
            Self::KeyTick | Self::Proximity => 0.50,
            Self::PanelOpen | Self::PanelClose | Self::ToggleOn | Self::ToggleOff => 0.65,
            Self::Jump | Self::Land | Self::Interact | Self::DoorEnter | Self::Send => 0.80,
            Self::Connected
            | Self::Disconnected
            | Self::Reconnecting
            | Self::AgentDone
            | Self::AlertApproval
            | Self::AlertError => 0.90,
        }
    }

    pub const fn min_interval_ms(self) -> u64 {
        match self {
            Self::KeyTick => 35,
            Self::StepA | Self::StepB => 180,
            Self::Proximity => 350,
            Self::Jump
            | Self::Land
            | Self::Interact
            | Self::PanelOpen
            | Self::PanelClose
            | Self::ToggleOn
            | Self::ToggleOff => 50,
            Self::Connected
            | Self::Disconnected
            | Self::Reconnecting
            | Self::DoorEnter
            | Self::AgentDone
            | Self::AlertApproval
            | Self::AlertError
            | Self::Send => 120,
        }
    }

    #[cfg_attr(not(any(windows, test)), allow(dead_code))]
    pub fn wav_bytes(self) -> Option<Cow<'static, [u8]>> {
        RawSfxAssets::get(self.filename()).map(|f| f.data)
    }
}

pub struct AudioEngine {
    muted: bool,
    volume: f32,
    step_toggle: bool,
    last_played: HashMap<SfxKind, Instant>,
    #[cfg(windows)]
    worker: Option<SyncSender<(SfxKind, f32)>>,
    #[cfg(windows)]
    worker_started: bool,
}

impl AudioEngine {
    pub fn new(muted: bool, volume: f32) -> Self {
        let clamped = if volume.is_finite() { volume.clamp(0.0, 1.0) } else { 0.75 };
        Self {
            muted,
            volume: clamped,
            step_toggle: false,
            last_played: HashMap::new(),
            #[cfg(windows)]
            worker: None,
            #[cfg(windows)]
            worker_started: false,
        }
    }

    pub fn set_muted(&mut self, muted: bool) {
        self.muted = muted;
    }

    pub fn set_volume(&mut self, volume: f32) {
        if volume.is_finite() {
            self.volume = volume.clamp(0.0, 1.0);
        }
    }

    pub fn should_play_at(&mut self, kind: SfxKind, now: Instant) -> Option<f32> {
        if self.muted || self.volume <= 0.005 {
            return None;
        }
        if let Some(prev) = self.last_played.get(&kind)
            && now.saturating_duration_since(*prev) < Duration::from_millis(kind.min_interval_ms())
        {
            return None;
        }
        self.last_played.insert(kind, now);
        Some((self.volume * kind.base_gain()).clamp(0.0, 1.0))
    }

    pub fn play(&mut self, kind: SfxKind) {
        if let Some(gain) = self.should_play_at(kind, Instant::now()) {
            self.emit_wav(kind, gain);
        }
    }

    pub fn play_footstep(&mut self) {
        self.step_toggle = !self.step_toggle;
        let kind = if self.step_toggle { SfxKind::StepA } else { SfxKind::StepB };
        self.play(kind);
    }

    #[cfg(windows)]
    fn ensure_worker(&mut self) -> Option<&SyncSender<(SfxKind, f32)>> {
        if !self.worker_started {
            self.worker_started = true;
            let (tx, rx) = mpsc::sync_channel::<(SfxKind, f32)>(8);
            std::thread::Builder::new()
                .name("ygg-audio".into())
                .spawn(move || {
                    let Ok((_stream, handle)) = rodio::OutputStream::try_default() else {
                        return;
                    };
                    while let Ok((kind, gain)) = rx.recv() {
                        if let Some(bytes) = kind.wav_bytes()
                            && let Ok(sink) = rodio::Sink::try_new(&handle)
                            && let Ok(src) = rodio::Decoder::new_wav(Cursor::new(bytes.into_owned()))
                        {
                            sink.set_volume(gain);
                            sink.append(src);
                            sink.detach();
                        }
                    }
                })
                .ok()?;
            self.worker = Some(tx);
        }
        self.worker.as_ref()
    }

    #[cfg(windows)]
    fn emit_wav(&mut self, kind: SfxKind, gain: f32) {
        if let Some(tx) = self.ensure_worker() {
            let _ = tx.try_send((kind, gain));
        }
    }

    #[cfg(not(windows))]
    fn emit_wav(&mut self, _kind: SfxKind, _gain: f32) {}
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn embedded_wav_assets_all_exist_and_have_valid_riff_headers() {
        for kind in SfxKind::ALL {
            let bytes = kind
                .wav_bytes()
                .unwrap_or_else(|| panic!("WAV {} tidak ter-embed", kind.filename()));
            assert!(
                bytes.len() > 44 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WAVE",
                "Header WAV {} tidak valid",
                kind.filename()
            );
            assert!(kind.base_gain() > 0.0 && kind.base_gain() <= 1.0);
        }
    }

    #[test]
    fn mute_volume_and_debounce_gate_playback() {
        let t0 = Instant::now();
        let mut engine = AudioEngine::new(true, 0.8);
        assert_eq!(engine.should_play_at(SfxKind::Jump, t0), None);

        engine.set_muted(false);
        engine.set_volume(1.8);
        let gain = engine.should_play_at(SfxKind::Jump, t0).unwrap();
        assert!((gain - SfxKind::Jump.base_gain()).abs() < 0.001);

        // Terlalu cepat: harus ditahan debounce
        assert_eq!(
            engine.should_play_at(SfxKind::Jump, t0 + Duration::from_millis(10)),
            None
        );
        // Lewat jendela debounce: boleh putar lagi
        assert!(
            engine
                .should_play_at(SfxKind::Jump, t0 + Duration::from_millis(80))
                .is_some()
        );
    }
}
