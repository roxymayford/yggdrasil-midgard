//! Klien SSH async berbasis `russh`, TOFU host-key pinning, polling sesi `tmux`,
//! dan jembatan channel PTY untuk emulator terminal.

pub mod tmux;

use std::collections::HashMap;
use std::collections::hash_map::DefaultHasher;
use std::future::Future;
use std::hash::{Hash, Hasher};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use chrono::Utc;
use eframe::egui;
use russh::ChannelMsg;
use russh::client::{self, Handle};
use russh::keys::{HashAlg, PrivateKeyWithHashAlg, PublicKeyOrCertificate};
use russh_sftp::client::SftpSession;
use russh_sftp::protocol::OpenFlags;
use sha2::{Digest, Sha256};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::sync::{mpsc, oneshot};
use tokio::time::Instant;

use crate::butler::{self, ButlerBackupBundle};
use crate::config::{
    self, ConfigStore, HostKeyCheckResult, HostKeyMismatch, HostKeyPin, SshAuthMode, SshProfile,
};
use crate::inbox::{self, UploadJob, UploadJobStatus, UploadPreset};
use crate::outbox::{self, DownloadJob, DownloadJobStatus, OutboxEntry, OutboxPreview};
use tmux::{AgentSession, AgentStatus};

static NEXT_JOB_ID: AtomicU64 = AtomicU64::new(1);

const MAX_SESSIONS_ENRICHED: usize = 12;
const STATUS_TAIL_LINES: u32 = 50;
const MAX_TRANSIENT_MISSES: u8 = 2;

#[derive(Clone, PartialEq, Eq, Debug)]
pub enum ConnectionState {
    Disconnected,
    Connecting,
    Connected { host: String, port: u16, username: String },
    Reconnecting { attempt: u32, retry_in_secs: u64, reason: String },
    Failed(String),
}

pub enum SshCmd {
    Connect { profile: SshProfile, secret: Option<String>, replace_host_key: bool },
    Disconnect,
    RefreshSessions,
    CreateSession { name: String, workdir: String },
    KillSession { name: String },
    AttachPty { session_name: Option<String>, cols: u16, rows: u16 },
    PtyInput(Vec<u8>),
    PtyResize { cols: u16, rows: u16 },
    DetachPty,
    RespondHostKey { accept: bool },
    UploadFiles {
        paths: Vec<PathBuf>,
        target_agent: String,
        caption: String,
        preset: UploadPreset,
        send_to_chat: bool,
        auto_enter: bool,
        agent_status: Option<AgentStatus>,
    },
    BrowseOutbox { rel_path: String, show_hidden: bool },
    DownloadOutboxFile {
        remote_path: String,
        display_name: String,
        dest_dir: PathBuf,
        size_bytes: u64,
    },
    PreviewOutboxFile { remote_path: String, display_name: String },
    DispatchButlerTask { item_id: String, session_name: String, payload: String },
    SyncButler { local_bundle: ButlerBackupBundle },
    QuickReply { session_name: String, text: String, press_enter: bool },
}

pub enum SshEvent {
    StateChanged(ConnectionState),
    HostKeyPrompt(HostKeyPin),
    HostKeyMismatch(HostKeyMismatch),
    SessionsUpdated(Vec<AgentSession>),
    PtyOpened { title: String, session_name: Option<String> },
    PtyOutput(Vec<u8>),
    PtyClosed { reason: String },
    Toast { message: String, is_error: bool },
    UploadUpdate(UploadJob),
    OutboxListed { root_real: String, rel_path: String, entries: Vec<OutboxEntry> },
    DownloadUpdate(DownloadJob),
    OutboxPreviewReady(OutboxPreview),
    ButlerDispatched { item_id: String, session_name: String, error: Option<String> },
    ButlerSynced {
        merged_bundle: ButlerBackupBundle,
        merged_from_server: usize,
        pushed_total: usize,
        synced_at_ms: i64,
    },
}

pub struct SshClient {
    cmd_tx: mpsc::UnboundedSender<SshCmd>,
    evt_rx: mpsc::UnboundedReceiver<SshEvent>,
    _runtime: tokio::runtime::Runtime,
}

impl SshClient {
    pub fn new(ctx: egui::Context, store: ConfigStore) -> Self {
        let runtime = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
            .expect("gagal inisialisasi runtime tokio");
        let (cmd_tx, cmd_rx) = mpsc::unbounded_channel();
        let (evt_tx, evt_rx) = mpsc::unbounded_channel();

        runtime.spawn(run_supervisor(ctx, store, cmd_rx, evt_tx));
        Self { cmd_tx, evt_rx, _runtime: runtime }
    }

    pub fn send(&self, cmd: SshCmd) {
        let _ = self.cmd_tx.send(cmd);
    }

    pub fn try_recv(&mut self) -> Option<SshEvent> {
        self.evt_rx.try_recv().ok()
    }
}

// ---------------------------------------------------------------- TOFU Handler

struct TofuHandler {
    host: String,
    port: u16,
    replace_pin: bool,
    store: ConfigStore,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
    ctx: egui::Context,
    pending_tofu: Arc<Mutex<Option<oneshot::Sender<bool>>>>,
}

impl client::Handler for TofuHandler {
    type Error = russh::Error;

    fn check_server_key(
        &mut self,
        server_public_key: &PublicKeyOrCertificate,
    ) -> impl Future<Output = Result<bool, Self::Error>> + Send {
        let pk = server_public_key.public_key();
        let fingerprint = pk.fingerprint(HashAlg::Sha256).to_string();
        let algorithm = pk.algorithm().to_string();
        let host = self.host.clone();
        let port = self.port;
        let replace_pin = self.replace_pin;
        let store = self.store.clone();
        let evt_tx = self.evt_tx.clone();
        let ctx = self.ctx.clone();
        let pending = self.pending_tofu.clone();

        async move {
            let now_ms = SystemTime::now()
                .duration_since(UNIX_EPOCH)
                .unwrap_or_default()
                .as_millis() as u64;
            let pins = store.load_pins();
            match config::evaluate_tofu(&pins, &host, port, &algorithm, &fingerprint, now_ms) {
                HostKeyCheckResult::Trusted => Ok(true),
                HostKeyCheckResult::Mismatch(info) => {
                    if replace_pin {
                        let new_pin = HostKeyPin {
                            host,
                            port,
                            algorithm,
                            sha256_fingerprint: fingerprint,
                            first_seen_epoch_ms: now_ms,
                        };
                        let _ = store.upsert_pin(new_pin);
                        Ok(true)
                    } else {
                        let _ = evt_tx.send(SshEvent::HostKeyMismatch(info));
                        ctx.request_repaint();
                        Ok(false)
                    }
                }
                HostKeyCheckResult::FirstUse(pin) => {
                    let (tx, rx) = oneshot::channel();
                    if let Ok(mut slot) = pending.lock() {
                        *slot = Some(tx);
                    }
                    let _ = evt_tx.send(SshEvent::HostKeyPrompt(pin.clone()));
                    ctx.request_repaint();

                    let accepted = matches!(
                        tokio::time::timeout(Duration::from_secs(120), rx).await,
                        Ok(Ok(true))
                    );
                    if let Ok(mut slot) = pending.lock() {
                        *slot = None;
                    }
                    if accepted {
                        let _ = store.upsert_pin(pin);
                    }
                    Ok(accepted)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Supervisor

#[derive(Clone)]
struct DesiredConn {
    profile: SshProfile,
    secret: Option<String>,
    replace_host_key: bool,
}

enum ConnectOutcome {
    Connected { handle: Arc<Handle<TofuHandler>>, profile: SshProfile },
    Fatal(String),
    Transient(String),
}

enum PtyCtrl {
    Input(Vec<u8>),
    Resize { cols: u16, rows: u16 },
    Detach,
}

enum InternalMsg {
    ConnectFinished(u64, ConnectOutcome),
    PtyExited { generation: u64, reason: String, transport_broken: bool },
    RequestSessionRefresh,
}

#[derive(Clone)]
struct CachedObs {
    hash: u64,
    status: AgentStatus,
    snippet: String,
    misses: u8,
}

fn emit(ctx: &egui::Context, tx: &mpsc::UnboundedSender<SshEvent>, ev: SshEvent) {
    let _ = tx.send(ev);
    ctx.request_repaint();
}

async fn run_supervisor(
    ctx: egui::Context,
    store: ConfigStore,
    mut cmd_rx: mpsc::UnboundedReceiver<SshCmd>,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
) {
    let pending_tofu: Arc<Mutex<Option<oneshot::Sender<bool>>>> = Arc::new(Mutex::new(None));
    let (int_tx, mut int_rx) = mpsc::unbounded_channel::<InternalMsg>();

    let mut desired: Option<DesiredConn> = None;
    let mut handle: Option<Arc<Handle<TofuHandler>>> = None;
    let mut connect_task: Option<tokio::task::JoinHandle<()>> = None;
    let mut connect_gen: u64 = 0;
    let mut pty_ctrl: Option<mpsc::UnboundedSender<PtyCtrl>> = None;
    let mut pty_gen: u64 = 0;
    let mut attached_session: Option<String> = None;
    let mut prev_obs: HashMap<String, CachedObs> = HashMap::new();
    let mut reconnect_attempt: u32 = 0;
    let mut next_reconnect: Option<Instant> = None;

    let mut poll_tick = tokio::time::interval(Duration::from_secs(4));
    poll_tick.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);

    loop {
        let reconnect_sleep = async {
            if let Some(deadline) = next_reconnect {
                tokio::time::sleep_until(deadline).await;
            } else {
                std::future::pending::<()>().await;
            }
        };

        tokio::select! {
            maybe_cmd = cmd_rx.recv() => {
                let Some(cmd) = maybe_cmd else { break };
                match cmd {
                    SshCmd::Connect { profile, secret, replace_host_key } => {
                        if let Some(t) = connect_task.take() { t.abort(); }
                        if let Some(tx) = pty_ctrl.take() { let _ = tx.send(PtyCtrl::Detach); }
                        if let Some(h) = handle.take() {
                            tokio::spawn(async move {
                                let _ = h.disconnect(russh::Disconnect::ByApplication, "", "").await;
                            });
                        }
                        if let Ok(mut slot) = pending_tofu.lock() && let Some(tx) = slot.take() {
                            let _ = tx.send(false);
                        }
                        prev_obs.clear();
                        attached_session = None;
                        reconnect_attempt = 0;
                        next_reconnect = None;

                        if let Err(err) = profile.validate() {
                            desired = None;
                            emit(&ctx, &evt_tx, SshEvent::StateChanged(ConnectionState::Failed(err.clone())));
                            emit(&ctx, &evt_tx, SshEvent::Toast { message: err, is_error: true });
                            continue;
                        }

                        let req = DesiredConn { profile, secret, replace_host_key };
                        desired = Some(req.clone());
                        connect_gen += 1;
                        emit(&ctx, &evt_tx, SshEvent::StateChanged(ConnectionState::Connecting));
                        connect_task = Some(spawn_connect(
                            connect_gen, req, store.clone(), evt_tx.clone(), ctx.clone(), pending_tofu.clone(), int_tx.clone()
                        ));
                    }
                    SshCmd::Disconnect => {
                        desired = None;
                        next_reconnect = None;
                        reconnect_attempt = 0;
                        if let Some(t) = connect_task.take() { t.abort(); }
                        if let Some(tx) = pty_ctrl.take() { let _ = tx.send(PtyCtrl::Detach); }
                        if let Some(h) = handle.take() {
                            tokio::spawn(async move {
                                let _ = h.disconnect(russh::Disconnect::ByApplication, "", "").await;
                            });
                        }
                        if let Ok(mut slot) = pending_tofu.lock() && let Some(tx) = slot.take() {
                            let _ = tx.send(false);
                        }
                        prev_obs.clear();
                        attached_session = None;
                        emit(&ctx, &evt_tx, SshEvent::SessionsUpdated(Vec::new()));
                        emit(&ctx, &evt_tx, SshEvent::StateChanged(ConnectionState::Disconnected));
                    }
                    SshCmd::RespondHostKey { accept } => {
                        if let Ok(mut slot) = pending_tofu.lock() && let Some(tx) = slot.take() {
                            let _ = tx.send(accept);
                        }
                    }
                    SshCmd::RefreshSessions => {
                        if let Some(h) = &handle {
                            match poll_sessions(h, &mut prev_obs, attached_session.as_deref()).await {
                                Ok(list) => emit(&ctx, &evt_tx, SshEvent::SessionsUpdated(list)),
                                Err(err) => {
                                    if h.is_closed() {
                                        schedule_reconnect(&ctx, &evt_tx, &mut handle, &mut pty_ctrl, &mut attached_session, &desired, &mut reconnect_attempt, &mut next_reconnect, "Koneksi SSH terputus.");
                                    } else {
                                        emit(&ctx, &evt_tx, SshEvent::Toast { message: err, is_error: true });
                                    }
                                }
                            }
                        }
                    }
                    SshCmd::CreateSession { name, workdir } => {
                        let Some(h) = &handle else {
                            emit(&ctx, &evt_tx, SshEvent::Toast { message: "Belum terhubung ke SSH.".into(), is_error: true });
                            continue;
                        };
                        match tmux::build_new_session_cmd(&name, &workdir) {
                            Ok(cmd_str) => match exec_command(h, &cmd_str, 8).await {
                                Ok((_, stderr, 0)) => {
                                    emit(&ctx, &evt_tx, SshEvent::Toast { message: format!("Sesi '{name}' dibuat."), is_error: false });
                                    if let Ok(list) = poll_sessions(h, &mut prev_obs, attached_session.as_deref()).await {
                                        emit(&ctx, &evt_tx, SshEvent::SessionsUpdated(list));
                                    } else {
                                        let _ = stderr;
                                    }
                                }
                                Ok((stdout, stderr, code)) => {
                                    let msg = if !stderr.trim().is_empty() { stderr } else { stdout };
                                    emit(&ctx, &evt_tx, SshEvent::Toast { message: format!("Gagal buat sesi (exit {code}): {}", msg.trim()), is_error: true });
                                }
                                Err(e) => emit(&ctx, &evt_tx, SshEvent::Toast { message: e, is_error: true }),
                            },
                            Err(e) => emit(&ctx, &evt_tx, SshEvent::Toast { message: e, is_error: true }),
                        }
                    }
                    SshCmd::KillSession { name } => {
                        let Some(h) = &handle else { continue };
                        match tmux::build_kill_session_cmd(&name) {
                            Ok(cmd_str) => match exec_command(h, &cmd_str, 8).await {
                                Ok((_, _, 0)) => {
                                    prev_obs.remove(&name);
                                    emit(&ctx, &evt_tx, SshEvent::Toast { message: format!("Sesi '{name}' dihentikan."), is_error: false });
                                    if let Ok(list) = poll_sessions(h, &mut prev_obs, attached_session.as_deref()).await {
                                        emit(&ctx, &evt_tx, SshEvent::SessionsUpdated(list));
                                    }
                                }
                                Ok((stdout, stderr, code)) => {
                                    let msg = if !stderr.trim().is_empty() { stderr } else { stdout };
                                    emit(&ctx, &evt_tx, SshEvent::Toast { message: format!("Kill gagal (exit {code}): {}", msg.trim()), is_error: true });
                                }
                                Err(e) => emit(&ctx, &evt_tx, SshEvent::Toast { message: e, is_error: true }),
                            },
                            Err(e) => emit(&ctx, &evt_tx, SshEvent::Toast { message: e, is_error: true }),
                        }
                    }
                    SshCmd::AttachPty { session_name, cols, rows } => {
                        let Some(h) = &handle else {
                            emit(&ctx, &evt_tx, SshEvent::Toast { message: "Hubungkan SSH terlebih dahulu.".into(), is_error: true });
                            continue;
                        };
                        if let Some(tx) = pty_ctrl.take() {
                            let _ = tx.send(PtyCtrl::Detach);
                        }
                        attached_session = session_name.clone();
                        pty_gen += 1;
                        let (tx, rx) = mpsc::unbounded_channel();
                        pty_ctrl = Some(tx);
                        tokio::spawn(run_pty_channel(
                            pty_gen, h.clone(), session_name, cols, rows, rx, evt_tx.clone(), ctx.clone(), int_tx.clone()
                        ));
                    }
                    SshCmd::PtyInput(bytes) => {
                        if let Some(tx) = &pty_ctrl { let _ = tx.send(PtyCtrl::Input(bytes)); }
                    }
                    SshCmd::PtyResize { cols, rows } => {
                        if let Some(tx) = &pty_ctrl { let _ = tx.send(PtyCtrl::Resize { cols, rows }); }
                    }
                    SshCmd::DetachPty => {
                        attached_session = None;
                        if let Some(tx) = pty_ctrl.take() { let _ = tx.send(PtyCtrl::Detach); }
                    }
                    SshCmd::UploadFiles {
                        paths,
                        target_agent,
                        caption,
                        preset,
                        send_to_chat,
                        auto_enter,
                        agent_status,
                    } => {
                        let Some(h) = handle.clone() else {
                            emit(&ctx, &evt_tx, SshEvent::Toast { message: "Hubungkan SSH sebelum upload ke Inbox.".into(), is_error: true });
                            continue;
                        };
                        tokio::spawn(run_upload_batch(
                            h, paths, target_agent, caption, preset, send_to_chat, auto_enter, agent_status, evt_tx.clone(), ctx.clone()
                        ));
                    }
                    SshCmd::BrowseOutbox { rel_path, show_hidden } => {
                        let Some(h) = handle.clone() else {
                            emit(&ctx, &evt_tx, SshEvent::Toast { message: "Hubungkan SSH untuk membuka Outbox.".into(), is_error: true });
                            continue;
                        };
                        tokio::spawn(run_browse_outbox(h, rel_path, show_hidden, evt_tx.clone(), ctx.clone()));
                    }
                    SshCmd::DownloadOutboxFile { remote_path, display_name, dest_dir, size_bytes } => {
                        let Some(h) = handle.clone() else {
                            emit(&ctx, &evt_tx, SshEvent::Toast { message: "Hubungkan SSH untuk mengunduh file.".into(), is_error: true });
                            continue;
                        };
                        tokio::spawn(run_download_outbox(
                            h, remote_path, display_name, dest_dir, size_bytes, evt_tx.clone(), ctx.clone()
                        ));
                    }
                    SshCmd::PreviewOutboxFile { remote_path, display_name } => {
                        let Some(h) = handle.clone() else { continue };
                        tokio::spawn(run_preview_outbox(h, remote_path, display_name, evt_tx.clone(), ctx.clone()));
                    }
                    SshCmd::DispatchButlerTask { item_id, session_name, payload } => {
                        let Some(h) = handle.clone() else {
                            emit(&ctx, &evt_tx, SshEvent::ButlerDispatched {
                                item_id,
                                session_name,
                                error: Some("Belum terhubung ke SSH.".into()),
                            });
                            continue;
                        };
                        tokio::spawn(run_dispatch_butler(h, item_id, session_name, payload, evt_tx.clone(), ctx.clone()));
                    }
                    SshCmd::SyncButler { local_bundle } => {
                        let Some(h) = handle.clone() else {
                            emit(&ctx, &evt_tx, SshEvent::Toast { message: "Hubungkan SSH untuk sinkron Butler.".into(), is_error: true });
                            continue;
                        };
                        tokio::spawn(run_sync_butler(h, local_bundle, evt_tx.clone(), ctx.clone()));
                    }
                    SshCmd::QuickReply { session_name, text, press_enter } => {
                        let Some(h) = handle.clone() else {
                            emit(&ctx, &evt_tx, SshEvent::Toast { message: "Hubungkan SSH untuk mengirim balasan cepat.".into(), is_error: true });
                            continue;
                        };
                        tokio::spawn(run_quick_reply(
                            h, session_name, text, press_enter, evt_tx.clone(), ctx.clone(), int_tx.clone()
                        ));
                    }
                }
            }

            Some(msg) = int_rx.recv() => {
                match msg {
                    InternalMsg::ConnectFinished(conn_id, outcome) if conn_id == connect_gen => {
                        connect_task = None;
                        match outcome {
                            ConnectOutcome::Connected { handle: h, profile } => {
                                reconnect_attempt = 0;
                                next_reconnect = None;
                                // Sekali host key diganti, reset agar reconnect berikutnya tetap cek pin tersimpan.
                                if let Some(d) = &mut desired { d.replace_host_key = false; }
                                emit(&ctx, &evt_tx, SshEvent::StateChanged(ConnectionState::Connected {
                                    host: profile.host.clone(),
                                    port: profile.port,
                                    username: profile.username.clone(),
                                }));
                                match poll_sessions(&h, &mut prev_obs, attached_session.as_deref()).await {
                                    Ok(list) => emit(&ctx, &evt_tx, SshEvent::SessionsUpdated(list)),
                                    Err(e) => emit(&ctx, &evt_tx, SshEvent::Toast { message: e, is_error: true }),
                                }
                                handle = Some(h);
                            }
                            ConnectOutcome::Fatal(reason) => {
                                desired = None;
                                next_reconnect = None;
                                emit(&ctx, &evt_tx, SshEvent::StateChanged(ConnectionState::Failed(reason.clone())));
                                emit(&ctx, &evt_tx, SshEvent::Toast { message: reason, is_error: true });
                            }
                            ConnectOutcome::Transient(reason) => {
                                schedule_reconnect(&ctx, &evt_tx, &mut handle, &mut pty_ctrl, &mut attached_session, &desired, &mut reconnect_attempt, &mut next_reconnect, &reason);
                            }
                        }
                    }
                    InternalMsg::ConnectFinished(_, _) => {}
                    InternalMsg::PtyExited { generation, reason, transport_broken } => {
                        if generation == pty_gen {
                            pty_ctrl = None;
                            attached_session = None;
                            emit(&ctx, &evt_tx, SshEvent::PtyClosed { reason: reason.clone() });
                            if transport_broken || handle.as_ref().is_some_and(|h| h.is_closed()) {
                                schedule_reconnect(&ctx, &evt_tx, &mut handle, &mut pty_ctrl, &mut attached_session, &desired, &mut reconnect_attempt, &mut next_reconnect, &reason);
                            }
                        }
                    }
                    InternalMsg::RequestSessionRefresh => {
                        if let Some(h) = &handle
                            && let Ok(list) = poll_sessions(h, &mut prev_obs, attached_session.as_deref()).await
                        {
                            emit(&ctx, &evt_tx, SshEvent::SessionsUpdated(list));
                        }
                    }
                }
            }

            _ = poll_tick.tick() => {
                if let Some(h) = handle.clone() {
                    if h.is_closed() {
                        schedule_reconnect(&ctx, &evt_tx, &mut handle, &mut pty_ctrl, &mut attached_session, &desired, &mut reconnect_attempt, &mut next_reconnect, "Koneksi SSH terputus.");
                    } else if let Ok(list) = poll_sessions(&h, &mut prev_obs, attached_session.as_deref()).await {
                        emit(&ctx, &evt_tx, SshEvent::SessionsUpdated(list));
                    } else if h.is_closed() {
                        schedule_reconnect(&ctx, &evt_tx, &mut handle, &mut pty_ctrl, &mut attached_session, &desired, &mut reconnect_attempt, &mut next_reconnect, "Keepalive SSH terputus.");
                    }
                }
            }

            _ = reconnect_sleep => {
                next_reconnect = None;
                if let Some(req) = desired.clone() && handle.is_none() && connect_task.is_none() {
                    connect_gen += 1;
                    emit(&ctx, &evt_tx, SshEvent::StateChanged(ConnectionState::Connecting));
                    connect_task = Some(spawn_connect(
                        connect_gen, req, store.clone(), evt_tx.clone(), ctx.clone(), pending_tofu.clone(), int_tx.clone()
                    ));
                }
            }
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn schedule_reconnect(
    ctx: &egui::Context,
    evt_tx: &mpsc::UnboundedSender<SshEvent>,
    handle: &mut Option<Arc<Handle<TofuHandler>>>,
    pty_ctrl: &mut Option<mpsc::UnboundedSender<PtyCtrl>>,
    attached_session: &mut Option<String>,
    desired: &Option<DesiredConn>,
    attempt: &mut u32,
    next_reconnect: &mut Option<Instant>,
    reason: &str,
) {
    *handle = None;
    *attached_session = None;
    if let Some(tx) = pty_ctrl.take() {
        let _ = tx.send(PtyCtrl::Detach);
    }
    if desired.is_none() {
        emit(ctx, evt_tx, SshEvent::StateChanged(ConnectionState::Disconnected));
        return;
    }
    *attempt = (*attempt).saturating_add(1);
    let backoff_secs = match *attempt {
        1 => 2,
        2 => 4,
        3 => 8,
        4 => 16,
        _ => 30,
    };
    *next_reconnect = Some(Instant::now() + Duration::from_secs(backoff_secs));
    emit(
        ctx,
        evt_tx,
        SshEvent::StateChanged(ConnectionState::Reconnecting {
            attempt: *attempt,
            retry_in_secs: backoff_secs,
            reason: reason.to_owned(),
        }),
    );
}

#[allow(clippy::too_many_arguments)]
fn spawn_connect(
    generation: u64,
    req: DesiredConn,
    store: ConfigStore,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
    ctx: egui::Context,
    pending_tofu: Arc<Mutex<Option<oneshot::Sender<bool>>>>,
    int_tx: mpsc::UnboundedSender<InternalMsg>,
) -> tokio::task::JoinHandle<()> {
    tokio::spawn(async move {
        let outcome = connect_once(req, store, evt_tx, ctx, pending_tofu).await;
        let _ = int_tx.send(InternalMsg::ConnectFinished(generation, outcome));
    })
}

async fn connect_once(
    req: DesiredConn,
    store: ConfigStore,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
    ctx: egui::Context,
    pending_tofu: Arc<Mutex<Option<oneshot::Sender<bool>>>>,
) -> ConnectOutcome {
    let profile = req.profile;
    let loaded_key = match &profile.auth_mode {
        SshAuthMode::PrivateKey { key_path } => {
            let expanded = config::expand_tilde_path(key_path);
            let pass = req.secret.clone().filter(|s| !s.is_empty());
            match russh::keys::load_secret_key(&expanded, pass.as_deref()) {
                Ok(k) => Some(k),
                Err(e) => {
                    return ConnectOutcome::Fatal(format!(
                        "Gagal memuat private key ({}): {e}",
                        expanded.display()
                    ));
                }
            }
        }
        SshAuthMode::Password => None,
    };

    let cfg = Arc::new(client::Config {
        keepalive_interval: Some(Duration::from_secs(20)),
        keepalive_max: 3,
        nodelay: true,
        ..Default::default()
    });
    let handler = TofuHandler {
        host: profile.host.clone(),
        port: profile.port,
        replace_pin: req.replace_host_key,
        store,
        evt_tx,
        ctx,
        pending_tofu,
    };

    let addr = (profile.host.as_str(), profile.port);
    let mut handle = match tokio::time::timeout(
        Duration::from_secs(15),
        client::connect(cfg, addr, handler),
    )
    .await
    {
        Ok(Ok(h)) => h,
        Ok(Err(e)) => {
            let msg = e.to_string();
            if msg.contains("Unknown server key") || msg.contains("check_server_key") {
                return ConnectOutcome::Fatal("Koneksi dibatalkan: host key server tidak dipercaya.".into());
            }
            return ConnectOutcome::Transient(format!("Gagal terhubung ke {}:{}: {e}", profile.host, profile.port));
        }
        Err(_) => {
            return ConnectOutcome::Transient(format!(
                "Timeout saat menghubungkan ke {}:{}",
                profile.host, profile.port
            ));
        }
    };

    let auth_res = match loaded_key {
        Some(key) => {
            let hash_alg = if key.algorithm().is_rsa() {
                match handle.best_supported_rsa_hash().await {
                    Ok(Some(alg)) => alg,
                    _ => Some(HashAlg::Sha256),
                }
            } else {
                None
            };
            let pk = PrivateKeyWithHashAlg::new(Arc::new(key), hash_alg);
            handle.authenticate_publickey(&profile.username, pk).await
        }
        None => {
            let pwd = req.secret.as_deref().unwrap_or("");
            handle.authenticate_password(&profile.username, pwd).await
        }
    };

    match auth_res {
        Ok(res) if res.success() => ConnectOutcome::Connected {
            handle: Arc::new(handle),
            profile,
        },
        Ok(_) => ConnectOutcome::Fatal(format!(
            "Autentikasi ditolak untuk '{}@{}'",
            profile.username, profile.host
        )),
        Err(e) => ConnectOutcome::Transient(format!("Error autentikasi SSH: {e}")),
    }
}

async fn exec_command(
    handle: &Handle<TofuHandler>,
    cmd: &str,
    timeout_secs: u64,
) -> Result<(String, String, u32), String> {
    let fut = async {
        let mut channel = handle
            .channel_open_session()
            .await
            .map_err(|e| format!("Gagal membuka channel SSH: {e}"))?;
        channel
            .exec(true, cmd.as_bytes())
            .await
            .map_err(|e| format!("Gagal menjalankan perintah SSH: {e}"))?;

        let mut stdout = Vec::new();
        let mut stderr = Vec::new();
        let mut exit_code = 0u32;
        while let Some(msg) = channel.wait().await {
            match msg {
                ChannelMsg::Data { data } => stdout.extend_from_slice(&data),
                ChannelMsg::ExtendedData { data, ext: 1 } => stderr.extend_from_slice(&data),
                ChannelMsg::ExitStatus { exit_status } => exit_code = exit_status,
                ChannelMsg::Eof | ChannelMsg::Close => break,
                _ => {}
            }
        }
        Ok((
            String::from_utf8_lossy(&stdout).into_owned(),
            String::from_utf8_lossy(&stderr).into_owned(),
            exit_code,
        ))
    };

    tokio::time::timeout(Duration::from_secs(timeout_secs), fut)
        .await
        .map_err(|_| "Timeout menunggu respons perintah SSH.".to_owned())?
}

async fn poll_sessions(
    handle: &Handle<TofuHandler>,
    prev_obs: &mut HashMap<String, CachedObs>,
    attached_session: Option<&str>,
) -> Result<Vec<AgentSession>, String> {
    let (stdout, stderr, code) = exec_command(handle, &tmux::build_list_panes_cmd(), 8).await?;
    if code != 0 {
        let combined = if stderr.trim().is_empty() { &stdout } else { &stderr };
        if tmux::is_no_sessions_message(combined) {
            prev_obs.clear();
            return Ok(Vec::new());
        }
        return Err(format!("tmux list-panes gagal (exit {code}): {}", combined.trim()));
    }

    let rows = tmux::parse_pane_rows(&stdout);
    let mut rep_by_name: HashMap<String, tmux::ParsedPaneRow> = HashMap::new();
    for r in &rows {
        rep_by_name
            .entry(r.session_name.clone())
            .and_modify(|cur| {
                let better = (r.is_window_active && r.is_pane_active && !(cur.is_window_active && cur.is_pane_active))
                    || (r.is_window_active && !cur.is_window_active);
                if better {
                    *cur = r.clone();
                }
            })
            .or_insert_with(|| r.clone());
    }

    let mut sessions = tmux::group_to_sessions(&rows);
    sessions.truncate(MAX_SESSIONS_ENRICHED);
    prev_obs.retain(|k, _| sessions.iter().any(|s| &s.session_name == k));

    for s in &mut sessions {
        let rep = rep_by_name.get(&s.session_name);
        let prev = prev_obs.get(&s.session_name).cloned();
        let Ok(cap_cmd) = tmux::build_capture_pane_cmd(&s.session_name, STATUS_TAIL_LINES) else {
            continue;
        };
        match exec_command(handle, &cap_cmd, 6).await {
            Ok((out, _, 0)) => {
                let sanitized = tmux::strip_ansi(&out);
                let mut hasher = DefaultHasher::new();
                sanitized.hash(&mut hasher);
                let h = hasher.finish();
                let is_attached = attached_session == Some(s.session_name.as_str());
                let changing = !is_attached && prev.as_ref().is_some_and(|p| p.hash != h);
                let status = tmux::classify_status(
                    &sanitized,
                    rep.is_some_and(|r| r.is_pane_dead),
                    rep.and_then(|r| r.pane_dead_status),
                    &s.current_command,
                    changing,
                );
                let snippet = tmux::extract_last_snippet(&sanitized);
                s.status = status;
                s.last_line_snippet = snippet.clone();
                prev_obs.insert(
                    s.session_name.clone(),
                    CachedObs { hash: h, status, snippet, misses: 0 },
                );
            }
            _ => {
                if let Some(mut p) = prev
                    && p.misses < MAX_TRANSIENT_MISSES
                {
                    p.misses += 1;
                    s.status = p.status;
                    s.last_line_snippet = p.snippet.clone();
                    prev_obs.insert(s.session_name.clone(), p);
                } else {
                    prev_obs.remove(&s.session_name);
                }
            }
        }
    }

    Ok(sessions)
}

#[allow(clippy::too_many_arguments)]
async fn run_pty_channel(
    generation: u64,
    handle: Arc<Handle<TofuHandler>>,
    session_name: Option<String>,
    cols: u16,
    rows: u16,
    mut ctrl_rx: mpsc::UnboundedReceiver<PtyCtrl>,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
    ctx: egui::Context,
    int_tx: mpsc::UnboundedSender<InternalMsg>,
) {
    let channel = match handle.channel_open_session().await {
        Ok(c) => c,
        Err(e) => {
            let _ = int_tx.send(InternalMsg::PtyExited {
                generation,
                reason: format!("Gagal membuka PTY: {e}"),
                transport_broken: handle.is_closed(),
            });
            return;
        }
    };

    if let Err(e) = channel
        .request_pty(true, "xterm-256color", cols as u32, rows as u32, 0, 0, &[])
        .await
    {
        let _ = int_tx.send(InternalMsg::PtyExited {
            generation,
            reason: format!("Request PTY ditolak: {e}"),
            transport_broken: handle.is_closed(),
        });
        return;
    }

    let title = match &session_name {
        Some(name) => {
            let cmd = match tmux::build_attach_cmd(name) {
                Ok(c) => c,
                Err(e) => {
                    let _ = int_tx.send(InternalMsg::PtyExited {
                        generation,
                        reason: e,
                        transport_broken: false,
                    });
                    return;
                }
            };
            if let Err(e) = channel.exec(true, cmd.as_bytes()).await {
                let _ = int_tx.send(InternalMsg::PtyExited {
                    generation,
                    reason: format!("Gagal attach tmux '{name}': {e}"),
                    transport_broken: handle.is_closed(),
                });
                return;
            }
            format!("tmux: {name}")
        }
        None => {
            if let Err(e) = channel.request_shell(true).await {
                let _ = int_tx.send(InternalMsg::PtyExited {
                    generation,
                    reason: format!("Request shell ditolak: {e}"),
                    transport_broken: handle.is_closed(),
                });
                return;
            }
            "SSH Shell".to_owned()
        }
    };

    emit(&ctx, &evt_tx, SshEvent::PtyOpened { title, session_name });

    let (mut read_half, write_half) = channel.split();
    let mut reason = "Sesi terminal ditutup.".to_owned();
    let mut transport_broken = false;

    loop {
        tokio::select! {
            msg = read_half.wait() => {
                match msg {
                    Some(ChannelMsg::Data { data }) => {
                        emit(&ctx, &evt_tx, SshEvent::PtyOutput(data.to_vec()));
                    }
                    Some(ChannelMsg::ExtendedData { data, .. }) => {
                        emit(&ctx, &evt_tx, SshEvent::PtyOutput(data.to_vec()));
                    }
                    Some(ChannelMsg::ExitStatus { exit_status }) => {
                        reason = format!("Terminal selesai (exit {exit_status}).");
                        break;
                    }
                    Some(ChannelMsg::Eof | ChannelMsg::Close) | None => {
                        transport_broken = handle.is_closed();
                        break;
                    }
                    _ => {}
                }
            }
            ctrl = ctrl_rx.recv() => {
                match ctrl {
                    Some(PtyCtrl::Input(bytes)) => {
                        if write_half.data_bytes(bytes).await.is_err() {
                            transport_broken = handle.is_closed();
                            reason = "Gagal mengirim input ke PTY.".into();
                            break;
                        }
                    }
                    Some(PtyCtrl::Resize { cols, rows }) => {
                        let _ = write_half.window_change(cols as u32, rows as u32, 0, 0).await;
                    }
                    Some(PtyCtrl::Detach) | None => {
                        let _ = write_half.close().await;
                        reason = "Detached dari sesi terminal (tmux tetap berjalan di server).".into();
                        break;
                    }
                }
            }
        }
    }

    let _ = int_tx.send(InternalMsg::PtyExited {
        generation,
        reason,
        transport_broken,
    });
}

// ---------------------------------------------------------------- SFTP Inbox & Outbox

async fn open_sftp(handle: &Handle<TofuHandler>) -> Result<SftpSession, String> {
    let channel = handle
        .channel_open_session()
        .await
        .map_err(|e| format!("Gagal membuka channel SFTP: {e}"))?;
    channel
        .request_subsystem(true, "sftp")
        .await
        .map_err(|e| format!("Subsystem SFTP ditolak server: {e}"))?;
    SftpSession::new(channel.into_stream())
        .await
        .map_err(|e| format!("Inisialisasi sesi SFTP gagal: {e}"))
}

fn sha256_hex(hasher: Sha256) -> String {
    let mut out = String::with_capacity(64);
    for b in hasher.finalize() {
        out.push_str(&format!("{b:02x}"));
    }
    out
}

#[allow(clippy::too_many_arguments)]
async fn run_upload_batch(
    handle: Arc<Handle<TofuHandler>>,
    paths: Vec<PathBuf>,
    target_agent: String,
    caption: String,
    preset: UploadPreset,
    send_to_chat: bool,
    auto_enter: bool,
    agent_status: Option<AgentStatus>,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
    ctx: egui::Context,
) {
    if paths.len() > inbox::MAX_BATCH_FILES {
        emit(
            &ctx,
            &evt_tx,
            SshEvent::Toast {
                message: format!("Maksimal {} file per batch upload.", inbox::MAX_BATCH_FILES),
                is_error: true,
            },
        );
    }
    let batch: Vec<PathBuf> = paths.into_iter().take(inbox::MAX_BATCH_FILES).collect();
    if let Err(err) = crate::shell_escape::validate_safe_inbox_agent(&target_agent) {
        emit(&ctx, &evt_tx, SshEvent::Toast { message: err, is_error: true });
        return;
    }

    let mut jobs = Vec::with_capacity(batch.len());
    for path in batch {
        let display_name = path
            .file_name()
            .map(|n| n.to_string_lossy().into_owned())
            .unwrap_or_else(|| "file".into());
        let total_bytes = tokio::fs::metadata(&path).await.map(|m| m.len()).unwrap_or(0);
        let job = UploadJob {
            id: NEXT_JOB_ID.fetch_add(1, Ordering::Relaxed),
            local_path: path,
            display_name,
            target_agent: target_agent.clone(),
            total_bytes,
            sent_bytes: 0,
            status: UploadJobStatus::Queued,
            remote_path: None,
            note: "Dalam antrean".into(),
        };
        emit(&ctx, &evt_tx, SshEvent::UploadUpdate(job.clone()));
        jobs.push(job);
    }

    for mut job in jobs {
        job.status = UploadJobStatus::Preparing;
        job.note = "Menyiapkan folder inbox & cek kuota...".into();
        emit(&ctx, &evt_tx, SshEvent::UploadUpdate(job.clone()));

        if let Err(err) = upload_single_file(
            &handle,
            &mut job,
            &caption,
            preset,
            send_to_chat,
            auto_enter,
            agent_status,
            &evt_tx,
            &ctx,
        )
        .await
        {
            job.status = UploadJobStatus::Failed;
            job.note = err;
            emit(&ctx, &evt_tx, SshEvent::UploadUpdate(job));
        }
    }
}

#[allow(clippy::too_many_arguments)]
async fn upload_single_file(
    handle: &Handle<TofuHandler>,
    job: &mut UploadJob,
    caption: &str,
    preset: UploadPreset,
    send_to_chat: bool,
    auto_enter: bool,
    agent_status: Option<AgentStatus>,
    evt_tx: &mpsc::UnboundedSender<SshEvent>,
    ctx: &egui::Context,
) -> Result<(), String> {
    let meta = tokio::fs::metadata(&job.local_path)
        .await
        .map_err(|e| format!("Berkas lokal tidak bisa dibaca: {e}"))?;
    if !meta.is_file() {
        return Err("Target upload harus berupa berkas biasa, bukan folder.".into());
    }
    let total_bytes = meta.len();
    job.total_bytes = total_bytes;
    if total_bytes > inbox::MAX_FILE_BYTES {
        return Err(format!(
            "Ukuran {} melebihi batas 200 MB per file.",
            outbox::format_bytes(total_bytes)
        ));
    }

    let (date_folder, final_name, part_name) =
        inbox::generate_safe_names(&job.display_name, Utc::now(), &inbox::random_hex_suffix());
    let prep_cmd = inbox::build_prepare_inbox_cmd(&job.target_agent, &date_folder, &part_name)?;
    let (stdout, stderr, code) = exec_command(handle, &prep_cmd, 15).await?;
    if code != 0 {
        let msg = if !stderr.trim().is_empty() { stderr } else { stdout };
        return Err(format!("Prepare inbox ditolak (exit {code}): {}", msg.trim()));
    }
    let snap = inbox::parse_prepare_output(&stdout)?;
    inbox::validate_quota(total_bytes, &snap)?;

    let remote_part = format!("{}/{}", snap.target_dir_real.trim_end_matches('/'), part_name);
    let sftp = open_sftp(handle).await?;
    let mut local_file = tokio::fs::File::open(&job.local_path)
        .await
        .map_err(|e| format!("Gagal membuka file lokal: {e}"))?;
    let mut remote_file = sftp
        .open_with_flags(
            &remote_part,
            OpenFlags::CREATE | OpenFlags::TRUNCATE | OpenFlags::WRITE,
        )
        .await
        .map_err(|e| format!("Gagal membuka file .part di SFTP: {e}"))?;

    job.status = UploadJobStatus::Uploading;
    job.note = format!("Mengunggah ke {}...", job.target_agent);
    emit(ctx, evt_tx, SshEvent::UploadUpdate(job.clone()));

    let mut hasher = Sha256::new();
    let mut buf = vec![0u8; 64 * 1024];
    let mut sent = 0u64;
    let mut last_report = 0u64;

    loop {
        let n = match local_file.read(&mut buf).await {
            Ok(0) => break,
            Ok(n) => n,
            Err(e) => {
                let _ = remote_file.close().await;
                let _ = sftp.remove_file(&remote_part).await;
                let _ = sftp.close().await;
                return Err(format!("Gagal membaca file lokal: {e}"));
            }
        };
        hasher.update(&buf[..n]);
        if let Err(e) = remote_file.write_all(&buf[..n]).await {
            let _ = remote_file.close().await;
            let _ = sftp.remove_file(&remote_part).await;
            let _ = sftp.close().await;
            return Err(format!("Gagal menulis SFTP: {e}"));
        }
        sent += n as u64;
        if sent - last_report >= 256 * 1024 || sent == total_bytes {
            last_report = sent;
            job.sent_bytes = sent;
            emit(ctx, evt_tx, SshEvent::UploadUpdate(job.clone()));
        }
    }

    if let Err(e) = remote_file.flush().await {
        let _ = sftp.remove_file(&remote_part).await;
        let _ = sftp.close().await;
        return Err(format!("Flush SFTP gagal: {e}"));
    }
    let _ = remote_file.close().await;
    let _ = sftp.close().await;

    job.sent_bytes = total_bytes;
    job.status = UploadJobStatus::Verifying;
    job.note = "Memverifikasi SHA-256 & chmod 600...".into();
    emit(ctx, evt_tx, SshEvent::UploadUpdate(job.clone()));

    let sha_hex = sha256_hex(hasher);
    let fin_cmd = inbox::build_verify_and_finalize_cmd(
        &snap.inbox_root_real,
        &snap.target_dir_real,
        &part_name,
        &final_name,
        &sha_hex,
    )?;
    let (fin_out, fin_err, fin_code) = exec_command(handle, &fin_cmd, 45).await?;
    if fin_code != 0 {
        let msg = if !fin_err.trim().is_empty() { fin_err } else { fin_out };
        return Err(format!("Verifikasi server gagal (exit {fin_code}): {}", msg.trim()));
    }
    let final_path = inbox::parse_finalize_output(&fin_out)?;
    job.remote_path = Some(final_path.clone());

    let mut note = format!("Tersimpan: {final_path}");
    if send_to_chat {
        let payload = inbox::format_chat_payload(&final_path, caption, preset)?;
        let (press_enter, held_reason) = inbox::evaluate_auto_enter(auto_enter, agent_status);
        let tmux_cmd = inbox::build_send_keys_cmd(&job.target_agent, &payload, press_enter)?;
        match exec_command(handle, &tmux_cmd, 8).await {
            Ok((_, _, 0)) => {
                note = match (press_enter, held_reason) {
                    (true, _) => format!("Terkirim + Enter ke {}", job.target_agent),
                    (false, Some(st)) => format!(
                        "Path disisipkan ke {} (Enter ditahan: {})",
                        job.target_agent,
                        st.label()
                    ),
                    (false, None) => format!("Path disisipkan ke {}", job.target_agent),
                };
            }
            Ok((o, e, c)) => {
                let m = if !e.trim().is_empty() { e } else { o };
                note = format!("File tersimpan, tetapi send-keys gagal (exit {c}): {}", m.trim());
            }
            Err(e) => {
                note = format!("File tersimpan, tetapi gagal kirim tmux: {e}");
            }
        }
    }

    job.status = UploadJobStatus::Done;
    job.note = note;
    emit(ctx, evt_tx, SshEvent::UploadUpdate(job.clone()));
    Ok(())
}

async fn run_browse_outbox(
    handle: Arc<Handle<TofuHandler>>,
    rel_path: String,
    show_hidden: bool,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
    ctx: egui::Context,
) {
    if let Err(err) = browse_outbox_inner(&handle, &rel_path, show_hidden, &evt_tx, &ctx).await {
        emit(&ctx, &evt_tx, SshEvent::Toast { message: err, is_error: true });
    }
}

async fn browse_outbox_inner(
    handle: &Handle<TofuHandler>,
    rel_path: &str,
    show_hidden: bool,
    evt_tx: &mpsc::UnboundedSender<SshEvent>,
    ctx: &egui::Context,
) -> Result<(), String> {
    let _ = exec_command(handle, &outbox::build_ensure_outbox_cmd(), 8).await?;
    let sftp = open_sftp(handle).await?;
    let home_real = sftp
        .canonicalize(".")
        .await
        .map_err(|e| format!("SFTP canonicalize HOME gagal: {e}"))?;
    let root_real = format!("{}/{}", home_real.trim_end_matches('/'), outbox::OUTBOX_DIR_NAME);

    let clean_rel = rel_path.trim().trim_matches('/');
    if clean_rel.contains('\0') || clean_rel.contains('\\') || clean_rel.split('/').any(|s| s == "..") {
        let _ = sftp.close().await;
        return Err("Path relatif Outbox tidak valid.".into());
    }
    let raw_target = if clean_rel.is_empty() {
        root_real.clone()
    } else {
        format!("{root_real}/{clean_rel}")
    };
    let target_meta = sftp
        .symlink_metadata(&raw_target)
        .await
        .map_err(|e| format!("Gagal memeriksa folder Outbox: {e}"))?;
    if target_meta.is_symlink() {
        let _ = sftp.close().await;
        return Err("Folder target Outbox berupa symlink dan diblokir.".into());
    }
    let target_real = sftp
        .canonicalize(&raw_target)
        .await
        .map_err(|e| format!("SFTP canonicalize target gagal: {e}"))?;
    let target_real = outbox::validate_contained_path(&root_real, &target_real)?;

    let dir = sftp
        .read_dir(&target_real)
        .await
        .map_err(|e| format!("Gagal membaca isi Outbox: {e}"))?;

    let mut entries = Vec::new();
    for item in dir {
        let raw_name = item.file_name();
        if raw_name == "." || raw_name == ".." {
            continue;
        }
        let is_hidden = outbox::is_hidden_name(&raw_name);
        if !show_hidden && is_hidden {
            continue;
        }
        let remote_path = format!("{target_real}/{raw_name}");
        let Ok(meta) = sftp.symlink_metadata(&remote_path).await else {
            continue;
        };
        let is_symlink_blocked = meta.is_symlink();
        let is_dir = !is_symlink_blocked && meta.is_dir();
        entries.push(OutboxEntry {
            display_name: outbox::sanitize_display_name(&raw_name),
            is_sensitive: outbox::is_sensitive_name(&raw_name),
            is_risky: !is_dir && outbox::is_risky_extension(&raw_name),
            raw_name,
            remote_path,
            is_dir,
            is_symlink_blocked,
            size_bytes: meta.size.unwrap_or(0),
            modified_epoch_s: meta.mtime.unwrap_or(0) as u64,
        });
    }
    let _ = sftp.close().await;

    entries.sort_by(|a, b| {
        b.is_dir
            .cmp(&a.is_dir)
            .then_with(|| b.modified_epoch_s.cmp(&a.modified_epoch_s))
            .then_with(|| a.display_name.to_lowercase().cmp(&b.display_name.to_lowercase()))
    });
    entries.truncate(outbox::MAX_ENTRIES);

    let canonical_rel = target_real
        .strip_prefix(&root_real)
        .unwrap_or("")
        .trim_start_matches('/')
        .to_owned();
    emit(
        ctx,
        evt_tx,
        SshEvent::OutboxListed { root_real, rel_path: canonical_rel, entries },
    );
    Ok(())
}

async fn validate_sftp_leaf_file(
    sftp: &SftpSession,
    remote_path: &str,
) -> Result<(String, u64), String> {
    let home_real = sftp
        .canonicalize(".")
        .await
        .map_err(|e| format!("SFTP canonicalize HOME gagal: {e}"))?;
    let root_real = format!("{}/{}", home_real.trim_end_matches('/'), outbox::OUTBOX_DIR_NAME);
    outbox::validate_contained_path(&root_real, remote_path)?;

    let (parent, _) = remote_path
        .rsplit_once('/')
        .ok_or_else(|| "Path file server tidak valid.".to_owned())?;
    let parent_real = sftp
        .canonicalize(parent)
        .await
        .map_err(|e| format!("Folder induk tidak ditemukan: {e}"))?;
    outbox::validate_contained_path(&root_real, &parent_real)?;

    let meta = sftp
        .symlink_metadata(remote_path)
        .await
        .map_err(|e| format!("Berkas tidak ditemukan: {e}"))?;
    if meta.is_symlink() {
        return Err("Berkas adalah symlink dan diblokir demi keamanan.".into());
    }
    if meta.is_dir() || !meta.is_regular() {
        return Err("Target bukan berkas reguler.".into());
    }
    Ok((root_real, meta.size.unwrap_or(0)))
}

fn unique_dest_path(dir: &Path, safe_name: &str) -> PathBuf {
    let candidate = dir.join(safe_name);
    if !candidate.exists() {
        return candidate;
    }
    let (stem, ext_opt) = match safe_name.rsplit_once('.') {
        Some((s, e)) if !s.is_empty() => (s, Some(e)),
        _ => (safe_name, None),
    };
    for i in 1..10_000 {
        let name = match ext_opt {
            Some(e) => format!("{stem} ({i}).{e}"),
            None => format!("{stem} ({i})"),
        };
        let p = dir.join(name);
        if !p.exists() {
            return p;
        }
    }
    dir.join(format!("{safe_name}.dl"))
}

async fn run_download_outbox(
    handle: Arc<Handle<TofuHandler>>,
    remote_path: String,
    display_name: String,
    dest_dir: PathBuf,
    size_bytes: u64,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
    ctx: egui::Context,
) {
    let safe_name = outbox::sanitize_local_filename(&display_name);
    let dest_path = unique_dest_path(&dest_dir, &safe_name);
    let mut job = DownloadJob {
        id: NEXT_JOB_ID.fetch_add(1, Ordering::Relaxed),
        display_name: safe_name,
        remote_path,
        dest_path,
        total_bytes: size_bytes,
        recv_bytes: 0,
        status: DownloadJobStatus::Downloading,
        note: "Menghubungkan SFTP...".into(),
    };
    emit(&ctx, &evt_tx, SshEvent::DownloadUpdate(job.clone()));

    if let Err(err) = download_outbox_inner(&handle, &mut job, &dest_dir, &evt_tx, &ctx).await {
        job.status = DownloadJobStatus::Failed;
        job.note = err;
        emit(&ctx, &evt_tx, SshEvent::DownloadUpdate(job));
    }
}

async fn download_outbox_inner(
    handle: &Handle<TofuHandler>,
    job: &mut DownloadJob,
    dest_dir: &Path,
    evt_tx: &mpsc::UnboundedSender<SshEvent>,
    ctx: &egui::Context,
) -> Result<(), String> {
    tokio::fs::create_dir_all(dest_dir)
        .await
        .map_err(|e| format!("Gagal membuat folder tujuan: {e}"))?;

    let sftp = open_sftp(handle).await?;
    let (root_real, total_bytes) = match validate_sftp_leaf_file(&sftp, &job.remote_path).await {
        Ok(v) => v,
        Err(e) => {
            let _ = sftp.close().await;
            return Err(e);
        }
    };
    job.total_bytes = total_bytes;
    if total_bytes > outbox::MAX_DOWNLOAD_BYTES {
        let _ = sftp.close().await;
        return Err("Ukuran file melebihi batas unduhan 2 GB.".into());
    }

    let part_path = PathBuf::from(format!("{}.part", job.dest_path.display()));
    let mut remote_file = match sftp.open(&job.remote_path).await {
        Ok(f) => f,
        Err(e) => {
            let _ = sftp.close().await;
            return Err(format!("Gagal membuka berkas SFTP: {e}"));
        }
    };
    let mut local_file = tokio::fs::File::create(&part_path)
        .await
        .map_err(|e| format!("Gagal membuat berkas lokal: {e}"))?;

    let mut hasher = Sha256::new();
    let mut buf = vec![0u8; 64 * 1024];
    let mut recv = 0u64;
    let mut last_report = 0u64;

    loop {
        let n = match remote_file.read(&mut buf).await {
            Ok(0) => break,
            Ok(n) => n,
            Err(e) => {
                let _ = remote_file.close().await;
                let _ = sftp.close().await;
                let _ = tokio::fs::remove_file(&part_path).await;
                return Err(format!("Baca stream SFTP gagal: {e}"));
            }
        };
        hasher.update(&buf[..n]);
        if let Err(e) = local_file.write_all(&buf[..n]).await {
            let _ = remote_file.close().await;
            let _ = sftp.close().await;
            let _ = tokio::fs::remove_file(&part_path).await;
            return Err(format!("Tulis berkas lokal gagal: {e}"));
        }
        recv += n as u64;
        if recv - last_report >= 256 * 1024 || recv == total_bytes {
            last_report = recv;
            job.recv_bytes = recv;
            emit(ctx, evt_tx, SshEvent::DownloadUpdate(job.clone()));
        }
    }
    let _ = local_file.flush().await;
    drop(local_file);
    let _ = remote_file.close().await;
    let _ = sftp.close().await;

    job.recv_bytes = total_bytes;
    job.status = DownloadJobStatus::Verifying;
    job.note = "Memverifikasi SHA-256 dengan server...".into();
    emit(ctx, evt_tx, SshEvent::DownloadUpdate(job.clone()));

    let local_sha = sha256_hex(hasher);
    let sha_cmd = outbox::build_export_sha256_cmd(&root_real, &job.remote_path, total_bytes)?;
    let verified_note = match exec_command(handle, &sha_cmd, 315).await {
        Ok((out, _, 0)) => {
            if let Some(remote_sha) = outbox::parse_export_sha256_output(&out) {
                if remote_sha != local_sha {
                    let _ = tokio::fs::remove_file(&part_path).await;
                    return Err("Verifikasi SHA-256 gagal: hash file unduhan tidak cocok!".into());
                }
                format!("Terverifikasi SHA-256 → {}", job.dest_path.display())
            } else {
                format!("Tersimpan (tanpa sha256sum) → {}", job.dest_path.display())
            }
        }
        Ok((out, err, code)) => {
            let msg = format!("{out}\n{err}");
            if msg.contains("ROX_ERR:") {
                let _ = tokio::fs::remove_file(&part_path).await;
                return Err(format!("Server menolak verifikasi (exit {code})."));
            }
            format!("Tersimpan → {}", job.dest_path.display())
        }
        Err(_) => format!("Tersimpan → {}", job.dest_path.display()),
    };

    tokio::fs::rename(&part_path, &job.dest_path)
        .await
        .map_err(|e| format!("Gagal memindahkan file final: {e}"))?;
    job.status = DownloadJobStatus::Done;
    job.note = verified_note;
    emit(ctx, evt_tx, SshEvent::DownloadUpdate(job.clone()));
    Ok(())
}

async fn run_preview_outbox(
    handle: Arc<Handle<TofuHandler>>,
    remote_path: String,
    display_name: String,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
    ctx: egui::Context,
) {
    match preview_outbox_inner(&handle, &remote_path, &display_name).await {
        Ok(preview) => emit(&ctx, &evt_tx, SshEvent::OutboxPreviewReady(preview)),
        Err(err) => emit(&ctx, &evt_tx, SshEvent::Toast { message: err, is_error: true }),
    }
}

async fn preview_outbox_inner(
    handle: &Handle<TofuHandler>,
    remote_path: &str,
    display_name: &str,
) -> Result<OutboxPreview, String> {
    let sftp = open_sftp(handle).await?;
    let (_, size_bytes) = match validate_sftp_leaf_file(&sftp, remote_path).await {
        Ok(v) => v,
        Err(e) => {
            let _ = sftp.close().await;
            return Err(e);
        }
    };

    if outbox::is_text_previewable(display_name) {
        let mut f = sftp
            .open(remote_path)
            .await
            .map_err(|e| format!("Gagal membuka file teks: {e}"))?;
        let cap = outbox::MAX_TEXT_PREVIEW_BYTES + 1;
        let mut data = Vec::with_capacity(cap.min(size_bytes as usize + 1));
        let mut buf = [0u8; 16 * 1024];
        while data.len() < cap {
            let want = (cap - data.len()).min(buf.len());
            let n = f.read(&mut buf[..want]).await.map_err(|e| format!("Baca SFTP gagal: {e}"))?;
            if n == 0 {
                break;
            }
            data.extend_from_slice(&buf[..n]);
        }
        let _ = f.close().await;
        let _ = sftp.close().await;
        let truncated = data.len() > outbox::MAX_TEXT_PREVIEW_BYTES;
        if truncated {
            data.truncate(outbox::MAX_TEXT_PREVIEW_BYTES);
        }
        let content = String::from_utf8_lossy(&data).into_owned();
        return Ok(OutboxPreview::Text {
            title: outbox::sanitize_display_name(display_name),
            content,
            truncated,
        });
    }

    if outbox::is_image_previewable(display_name) {
        if size_bytes > outbox::MAX_IMAGE_PREVIEW_BYTES {
            let _ = sftp.close().await;
            return Err("Ukuran gambar > 10 MB, silakan unduh langsung.".into());
        }
        let mut f = sftp
            .open(remote_path)
            .await
            .map_err(|e| format!("Gagal membuka file gambar: {e}"))?;
        let mut raw = Vec::with_capacity(size_bytes as usize);
        f.read_to_end(&mut raw)
            .await
            .map_err(|e| format!("Baca gambar SFTP gagal: {e}"))?;
        let _ = f.close().await;
        let _ = sftp.close().await;

        let decoded = tokio::task::spawn_blocking(move || -> Result<(usize, usize, Vec<u8>), String> {
            let img = image::load_from_memory(&raw)
                .map_err(|e| format!("Decode gambar gagal: {e}"))?;
            let img = if img.width() > 1024 || img.height() > 1024 {
                img.resize(1024, 1024, image::imageops::FilterType::Triangle)
            } else {
                img
            };
            let rgba = img.to_rgba8();
            let (w, h) = rgba.dimensions();
            Ok((w as usize, h as usize, rgba.into_raw()))
        })
        .await
        .map_err(|e| format!("Decode thread panic: {e}"))??;

        return Ok(OutboxPreview::Image {
            title: outbox::sanitize_display_name(display_name),
            width: decoded.0,
            height: decoded.1,
            rgba: decoded.2,
        });
    }

    let _ = sftp.close().await;
    Err("Format file ini tidak mendukung pratinjau; gunakan Unduh.".into())
}

// ---------------------------------------------------------------- Butler Dispatch & Sync

async fn run_dispatch_butler(
    handle: Arc<Handle<TofuHandler>>,
    item_id: String,
    session_name: String,
    payload: String,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
    ctx: egui::Context,
) {
    let error = match inbox::build_send_keys_cmd(&session_name, &payload, true) {
        Ok(cmd) => match exec_command(&handle, &cmd, 8).await {
            Ok((_, _, 0)) => None,
            Ok((out, err, code)) => {
                let m = if !err.trim().is_empty() { err } else { out };
                Some(format!("send-keys gagal (exit {code}): {}", m.trim()))
            }
            Err(e) => Some(e),
        },
        Err(e) => Some(e),
    };
    emit(
        &ctx,
        &evt_tx,
        SshEvent::ButlerDispatched { item_id, session_name, error },
    );
}

async fn run_sync_butler(
    handle: Arc<Handle<TofuHandler>>,
    local_bundle: ButlerBackupBundle,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
    ctx: egui::Context,
) {
    if let Err(err) = sync_butler_inner(&handle, local_bundle, &evt_tx, &ctx).await {
        emit(&ctx, &evt_tx, SshEvent::Toast { message: err, is_error: true });
    }
}

async fn sync_butler_inner(
    handle: &Handle<TofuHandler>,
    local_bundle: ButlerBackupBundle,
    evt_tx: &mpsc::UnboundedSender<SshEvent>,
    ctx: &egui::Context,
) -> Result<(), String> {
    let (stdout, stderr, code) = exec_command(handle, butler::build_prepare_butler_dir_cmd(), 10).await?;
    if code != 0 {
        let m = if !stderr.trim().is_empty() { stderr } else { stdout };
        return Err(format!("Prepare ~/roxterm-butler gagal: {}", m.trim()));
    }
    let remote_dir = butler::validate_remote_butler_dir(&stdout)
        .ok_or_else(|| "Lokasi direktori ~/roxterm-butler di server tidak valid.".to_owned())?;

    let remote_json = format!("{remote_dir}/todos.json");
    let remote_json_tmp = format!("{remote_dir}/todos.json.tmp");
    let remote_md_tmp = format!("{remote_dir}/TODO.md.tmp");

    let sftp = open_sftp(handle).await?;
    let mut merged_from_server = 0usize;
    let mut merged_items = local_bundle.items.clone();
    let mut merged_stats = local_bundle.stats.clone();
    let mut merged_briefing = local_bundle.briefing_settings.clone();

    if let Ok(meta) = sftp.symlink_metadata(&remote_json).await {
        if meta.is_symlink() {
            let _ = sftp.close().await;
            return Err("Berkas todos.json di server adalah symlink dan diblokir.".into());
        }
        if meta.is_regular() {
            if meta.size.unwrap_or(0) > butler::MAX_BACKUP_BYTES as u64 {
                let _ = sftp.close().await;
                return Err("Ukuran todos.json di server melebihi batas 1 MB.".into());
            }
            if let Ok(mut f) = sftp.open(&remote_json).await {
                let mut raw = Vec::new();
                if f.read_to_end(&mut raw).await.is_ok() {
                    let text = String::from_utf8_lossy(&raw);
                    if !text.trim().is_empty() {
                        let remote_bundle = butler::decode_bundle(&text)?;
                        let (items, count) =
                            butler::merge_items_lww(&merged_items, &remote_bundle.items);
                        merged_items = items;
                        merged_from_server = count;
                        merged_stats =
                            butler::merge_stats_monotone(&merged_stats, &remote_bundle.stats);
                        merged_briefing = remote_bundle.briefing_settings;
                    }
                }
                let _ = f.close().await;
            }
        }
    }

    let now_ms = butler::now_epoch_ms();
    let merged_bundle = ButlerBackupBundle {
        schema_version: butler::CURRENT_SCHEMA_VERSION,
        exported_at_epoch_ms: now_ms,
        items: merged_items,
        stats: merged_stats,
        briefing_settings: merged_briefing,
    };
    let json_text = butler::encode_bundle(&merged_bundle)?;
    let md_text = butler::render_markdown_summary(&merged_bundle.items, &merged_bundle.stats, now_ms);

    for (path, content) in [(&remote_json_tmp, json_text.as_bytes()), (&remote_md_tmp, md_text.as_bytes())] {
        let mut f = sftp
            .open_with_flags(path, OpenFlags::CREATE | OpenFlags::TRUNCATE | OpenFlags::WRITE)
            .await
            .map_err(|e| format!("Gagal menulis {path}: {e}"))?;
        f.write_all(content)
            .await
            .map_err(|e| format!("Gagal menulis isi {path}: {e}"))?;
        let _ = f.flush().await;
        let _ = f.close().await;
    }
    let _ = sftp.close().await;

    let q_dir = crate::shell_escape::escape_single_quotes(&remote_dir)?;
    let finalize_cmd = format!(
        "set -e; \
        D={q_dir}; \
        if [ -L \"$D/todos.json\" ] || [ -L \"$D/TODO.md\" ]; then echo 'ROX_ERR:SYMLINK'; exit 41; fi; \
        chmod 600 \"$D/todos.json.tmp\" \"$D/TODO.md.tmp\"; \
        mv \"$D/todos.json.tmp\" \"$D/todos.json\"; \
        mv \"$D/TODO.md.tmp\" \"$D/TODO.md\"; \
        chmod 600 \"$D/todos.json\" \"$D/TODO.md\""
    );
    let (fin_out, fin_err, fin_code) = exec_command(handle, &finalize_cmd, 10).await?;
    if fin_code != 0 {
        let m = if !fin_err.trim().is_empty() { fin_err } else { fin_out };
        return Err(format!("Finalisasi file Butler di server gagal: {}", m.trim()));
    }

    let pushed_total = merged_bundle.items.len();
    emit(
        ctx,
        evt_tx,
        SshEvent::ButlerSynced {
            merged_bundle,
            merged_from_server,
            pushed_total,
            synced_at_ms: now_ms,
        },
    );
    Ok(())
}

async fn run_quick_reply(
    handle: Arc<Handle<TofuHandler>>,
    session_name: String,
    text: String,
    press_enter: bool,
    evt_tx: mpsc::UnboundedSender<SshEvent>,
    ctx: egui::Context,
    int_tx: mpsc::UnboundedSender<InternalMsg>,
) {
    match tmux::build_quick_reply_cmd(&session_name, &text, press_enter) {
        Ok(cmd) => match exec_command(&handle, &cmd, 8).await {
            Ok((_, _, 0)) => {
                emit(
                    &ctx,
                    &evt_tx,
                    SshEvent::Toast {
                        message: format!("Balasan cepat terkirim ke @{session_name}."),
                        is_error: false,
                    },
                );
                let _ = int_tx.send(InternalMsg::RequestSessionRefresh);
            }
            Ok((out, err, code)) => {
                let m = if !err.trim().is_empty() { err } else { out };
                emit(
                    &ctx,
                    &evt_tx,
                    SshEvent::Toast {
                        message: format!("Quick reply gagal (exit {code}): {}", m.trim()),
                        is_error: true,
                    },
                );
            }
            Err(e) => emit(&ctx, &evt_tx, SshEvent::Toast { message: e, is_error: true }),
        },
        Err(e) => emit(&ctx, &evt_tx, SshEvent::Toast { message: e, is_error: true }),
    }
}
