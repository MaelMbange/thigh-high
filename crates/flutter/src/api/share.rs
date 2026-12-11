//! Sharing tracks with paired devices ("Partager", docs/share.md) for the
//! Flutter app: the receiver ([`ShareHost`], while the app is in the
//! foreground) and the sending side ([`ShareJob`]: send tracks or ask a
//! device to download a link, the "relais").
//!
//! Discovery is Bonjour on the Dart side (iOS forbids raw multicast without
//! a special entitlement): Dart announces [`ShareHost::port`] /
//! [`ShareHost::short_id`] and resolves the other devices' addresses.

use std::io::Cursor;
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

use flutter_rust_bridge::frb;
use thigh_high_cast::share::{
    self, Connected, Error, Host, HostConfig, HostEvent, Intent, KnownTrack, Os, Progress,
    RelayState, Report, Track,
};

/// What Dart needs of a paired (or connecting) device.
pub struct ShareDevice {
    /// Fingerprint, 64 hex digits (what `set_auto_accept` / `forget` take).
    pub id: String,
    /// The 16 digits announced on the network (TXT `id`).
    pub short_id: String,
    pub name: String,
    /// `android`, `ios` or `pc`.
    pub os: String,
    pub auto_accept: bool,
}

impl From<share::Device> for ShareDevice {
    fn from(d: share::Device) -> Self {
        Self {
            short_id: d.short_id().to_string(),
            id: d.id,
            name: d.name,
            os: d.os.as_str().to_string(),
            auto_accept: d.auto_accept,
        }
    }
}

/// A track of an incoming offer.
pub struct ShareItem {
    pub file_name: String,
    pub title: String,
    pub artist: String,
    pub size: u64,
    pub duration_ms: u64,
    /// Small JPEG, for the first ones.
    pub cover: Option<Vec<u8>>,
    /// Already in the library: won't be sent.
    pub have: bool,
}

pub struct ShareProgress {
    pub index: u32,
    pub title: String,
    pub files_done: u32,
    pub files: u32,
    pub bytes_done: u64,
    pub bytes: u64,
}

impl From<&Progress> for ShareProgress {
    fn from(p: &Progress) -> Self {
        Self {
            index: p.index as u32,
            title: p.title.clone(),
            files_done: p.files_done as u32,
            files: p.files as u32,
            bytes_done: p.bytes_done,
            bytes: p.bytes,
        }
    }
}

pub struct ShareReport {
    pub sent: u32,
    pub already: u32,
    pub failed: u32,
    pub cancelled: bool,
    /// Receiver side: where each track of the offer is now (None: failed).
    pub paths: Vec<Option<String>>,
}

impl From<Report> for ShareReport {
    fn from(r: Report) -> Self {
        Self {
            sent: r.sent as u32,
            already: r.already as u32,
            failed: r.failed as u32,
            cancelled: r.cancelled,
            paths: r
                .paths
                .into_iter()
                .map(|p| p.map(|p| p.to_string_lossy().into_owned()))
                .collect(),
        }
    }
}

/// What a [`ShareEvent`] is about.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum ShareEventKind {
    /// `device` paired (pairing mode is closed now).
    Paired,
    /// Pairing mode ended without a device.
    PairingClosed,
    /// `id`, `device` (sender), `playlist`, `items`, `bytes`; `needs_answer`
    /// false for an auto-accepted device (just show it).
    Offer,
    /// Drop the prompt `id`: timeout, or the sender gave up.
    PromptClosed,
    /// `id`, `progress`.
    Progress,
    /// `id`, `index`, `path`: a track is in the library now.
    Received,
    /// `id`, `device`, `playlist`, `report`, `error`, `error_kind`.
    Finished,
    /// A device asks this one to download `url` (an iPhone announces
    /// relay=0, so this only comes from a confused sender).
    Relay,
    /// `id`, `error`, `error_kind`.
    RelayFinished,
    /// An unpaired device asks to pair: `id`, `device` (name and os only,
    /// `id`/`short_id` empty), `code` to compare. Answer with
    /// [`ShareHost::answer`]; [`ShareEventKind::Paired`] follows once both
    /// owners confirmed, [`ShareEventKind::PromptClosed`] if it timed out.
    PairRequest,
}

/// A [`HostEvent`], flattened for Dart: the fields its kind uses are set.
pub struct ShareEvent {
    pub kind: ShareEventKind,
    pub id: u64,
    pub device: Option<ShareDevice>,
    pub playlist: Option<String>,
    pub items: Vec<ShareItem>,
    pub bytes: u64,
    pub needs_answer: bool,
    pub progress: Option<ShareProgress>,
    pub index: u32,
    pub path: Option<String>,
    pub report: Option<ShareReport>,
    pub error: Option<String>,
    /// `Error::kind()` of `error`, to show the text of the spec's table.
    pub error_kind: Option<String>,
    pub url: Option<String>,
    /// Pair request: the 6 digits both screens show.
    pub code: Option<String>,
}

impl ShareEvent {
    fn new(kind: ShareEventKind, id: u64) -> Self {
        Self {
            kind,
            id,
            device: None,
            playlist: None,
            items: Vec::new(),
            bytes: 0,
            needs_answer: false,
            progress: None,
            index: 0,
            path: None,
            report: None,
            error: None,
            error_kind: None,
            url: None,
            code: None,
        }
    }
}

fn event(e: HostEvent) -> Option<ShareEvent> {
    use ShareEventKind as K;
    Some(match e {
        HostEvent::Paired(d) => ShareEvent {
            device: Some(d.into()),
            ..ShareEvent::new(K::Paired, 0)
        },
        HostEvent::PairingClosed => ShareEvent::new(K::PairingClosed, 0),
        HostEvent::Offer(o) => ShareEvent {
            device: Some(o.from.into()),
            playlist: o.playlist,
            bytes: o.bytes,
            needs_answer: o.needs_answer,
            items: o
                .items
                .into_iter()
                .zip(o.have)
                .map(|(i, have)| ShareItem {
                    file_name: i.file_name,
                    title: i.title,
                    artist: i.artist,
                    size: i.size,
                    duration_ms: i.duration_ms,
                    cover: i.cover,
                    have,
                })
                .collect(),
            ..ShareEvent::new(K::Offer, o.id)
        },
        HostEvent::PromptClosed { id } => ShareEvent::new(K::PromptClosed, id),
        HostEvent::Progress { id, progress } => ShareEvent {
            progress: Some((&progress).into()),
            ..ShareEvent::new(K::Progress, id)
        },
        HostEvent::Received { id, index, path } => ShareEvent {
            index: index as u32,
            path: Some(path.to_string_lossy().into_owned()),
            ..ShareEvent::new(K::Received, id)
        },
        HostEvent::Finished {
            id,
            from,
            playlist,
            report,
            error,
            error_kind,
        } => ShareEvent {
            device: Some(from.into()),
            playlist,
            report: Some(report.into()),
            error,
            error_kind: error_kind.map(str::to_string),
            ..ShareEvent::new(K::Finished, id)
        },
        HostEvent::PairRequest { id, name, os, code } => ShareEvent {
            device: Some(ShareDevice {
                id: String::new(),
                short_id: String::new(),
                name,
                os: os.as_str().to_string(),
                auto_accept: false,
            }),
            code: Some(code),
            ..ShareEvent::new(K::PairRequest, id)
        },
        HostEvent::Relay(ask) => ShareEvent {
            device: Some(ask.from.into()),
            url: Some(ask.url),
            needs_answer: ask.needs_answer,
            ..ShareEvent::new(K::Relay, ask.id)
        },
        // An iPhone announces relay=0: a download asked anyway is refused.
        HostEvent::RelayDownload { .. } => return None,
        HostEvent::RelayFinished {
            id,
            error,
            error_kind,
        } => ShareEvent {
            error,
            error_kind: error_kind.map(str::to_string),
            ..ShareEvent::new(K::RelayFinished, id)
        },
    })
}

/// A track of the library, to spot duplicates by tags.
pub struct ShareKnown {
    pub path: String,
    pub title: String,
    pub artist: String,
    pub duration_ms: u64,
}

fn known(tracks: Vec<ShareKnown>) -> Vec<KnownTrack> {
    tracks
        .into_iter()
        .map(|k| KnownTrack {
            path: PathBuf::from(k.path),
            title: k.title,
            artist: k.artist,
            duration_ms: k.duration_ms,
        })
        .collect()
}

pub struct PairingCode {
    pub code: String,
    pub seconds_left: u32,
}

/// The receiver ("Recevoir des morceaux"). Dart starts it when the app
/// comes to the foreground and drops it ([`ShareHost::stop`]) when it leaves.
#[frb(opaque)]
pub struct ShareHost(Host);

impl ShareHost {
    /// `dir`: the app's data folder (key, paired devices); `library`: the
    /// music folder, where received tracks go.
    pub fn start(dir: String, name: String, library: String) -> anyhow::Result<ShareHost> {
        Host::start(HostConfig {
            dir: PathBuf::from(dir),
            name,
            os: Os::Ios,
            library: PathBuf::from(library),
            relay: false,
        })
        .map(ShareHost)
        .map_err(|e| anyhow::anyhow!("{e}"))
    }

    #[frb(sync)]
    pub fn port(&self) -> u16 {
        self.0.port()
    }

    #[frb(sync)]
    pub fn short_id(&self) -> String {
        self.0.short_id()
    }

    /// Every event since the last call (Dart polls a few times a second).
    #[frb(sync)]
    pub fn poll_events(&self) -> Vec<ShareEvent> {
        let mut out = Vec::new();
        while let Some(e) = self.0.poll_event() {
            if let HostEvent::RelayDownload { id, .. } = &e {
                self.0.relay_done(*id, Err("cet appareil ne télécharge pas".into()));
            }
            out.extend(event(e));
        }
        out
    }

    #[frb(sync)]
    pub fn set_enabled(&self, on: bool) {
        self.0.set_enabled(on);
    }

    /// Opens pairing mode (2 minutes) and returns its code.
    #[frb(sync)]
    pub fn open_pairing(&self) -> String {
        self.0.open_pairing()
    }

    /// The code shown and the time left, while pairing mode is open.
    #[frb(sync)]
    pub fn pairing(&self) -> Option<PairingCode> {
        self.0.pairing().map(|(code, left)| PairingCode {
            code,
            seconds_left: left.as_secs_f64().ceil() as u32,
        })
    }

    #[frb(sync)]
    pub fn close_pairing(&self) {
        self.0.close_pairing();
    }

    #[frb(sync)]
    pub fn devices(&self) -> Vec<ShareDevice> {
        self.0.devices().into_iter().map(Into::into).collect()
    }

    #[frb(sync)]
    pub fn set_auto_accept(&self, id: String, on: bool) -> anyhow::Result<bool> {
        self.0
            .set_auto_accept(&id, on)
            .map_err(|e| anyhow::anyhow!("{e}"))
    }

    #[frb(sync)]
    pub fn forget(&self, id: String) -> anyhow::Result<()> {
        self.0.forget(&id).map_err(|e| anyhow::anyhow!("{e}"))
    }

    pub fn set_known(&self, tracks: Vec<ShareKnown>) {
        self.0.set_known(known(tracks));
    }

    #[frb(sync)]
    pub fn answer(&self, id: u64, accept: bool, always: bool) {
        self.0.answer(id, accept, always);
    }

    #[frb(sync)]
    pub fn cancel(&self, id: u64) {
        self.0.cancel(id);
    }

    #[frb(sync)]
    pub fn stop(&self) {
        self.0.stop();
    }
}

/// The paired devices, without a running receiver (app in the background,
/// or "Recevoir" off). Same file the receiver uses.
pub fn paired_devices(dir: String) -> Vec<ShareDevice> {
    share::devices(Path::new(&dir))
        .into_iter()
        .map(Into::into)
        .collect()
}

/// "Accepter automatiquement" for a paired device, without a receiver.
pub fn set_device_auto_accept(dir: String, id: String, on: bool) -> anyhow::Result<bool> {
    share::set_auto_accept(Path::new(&dir), &id, on).map_err(|e| anyhow::anyhow!("{e}"))
}

/// "Oublier" a paired device, without a receiver.
pub fn forget_device(dir: String, id: String) -> anyhow::Result<()> {
    share::forget(Path::new(&dir), &id).map_err(|e| anyhow::anyhow!("{e}"))
}

/// A track to send.
pub struct ShareTrack {
    pub path: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
}

/// Where a [`ShareJob`] stands, polled by Dart.
#[derive(Clone, PartialEq, Eq, Debug)]
pub enum JobPhase {
    Connecting,
    /// The other device is in pairing mode: type its code ([`ShareJob::submit_code`]).
    NeedsCode,
    /// Code sent, checking it.
    Pairing,
    /// Pairing by request: show `compare_code` next to the other device's
    /// name, then [`ShareJob::confirm_pair`] (or cancel: "les codes diffèrent").
    Compare,
    /// Code confirmed here, waiting for the other owner to touch "Associer".
    Confirmed,
    /// Offer sent (or link asked), waiting for the other owner's answer.
    Waiting,
    /// Relay: the other device downloads the link.
    Downloading,
    /// Files going (to the other device, or back from it for a relay).
    Transferring,
    Done,
    Failed,
}

#[derive(Clone, Debug)]
pub struct JobStatus {
    pub phase: JobPhase,
    /// The other device, once connected.
    pub peer: Option<String>,
    /// The code typed was wrong (`wrong_code`) or a new one is shown
    /// (`code_changed`): ask again.
    pub code_error: Option<String>,
    /// Phase `Compare`: the 6 digits to compare.
    pub compare_code: Option<String>,
    /// Relay download percent.
    pub percent: u8,
    pub index: u32,
    pub title: String,
    pub files_done: u32,
    pub files: u32,
    pub bytes_done: u64,
    pub bytes: u64,
    pub sent: u32,
    pub already: u32,
    pub failed: u32,
    /// Relay: where the track landed (None if it was already there).
    pub paths: Vec<Option<String>>,
    /// [`Error::kind`] when failed.
    pub error_kind: Option<String>,
    /// The downloader's message (`failed`) or the error's own text.
    pub error_message: Option<String>,
}

impl JobStatus {
    fn new() -> Self {
        Self {
            phase: JobPhase::Connecting,
            peer: None,
            code_error: None,
            compare_code: None,
            percent: 0,
            index: 0,
            title: String::new(),
            files_done: 0,
            files: 0,
            bytes_done: 0,
            bytes: 0,
            sent: 0,
            already: 0,
            failed: 0,
            paths: Vec::new(),
            error_kind: None,
            error_message: None,
        }
    }
}

struct JobShared {
    status: Mutex<JobStatus>,
    cancelled: AtomicBool,
    closer: Mutex<Option<share::Closer>>,
    codes: Mutex<Option<Sender<Option<String>>>>,
}

impl JobShared {
    fn set(&self, change: impl FnOnce(&mut JobStatus)) {
        change(&mut self.status.lock().unwrap());
    }

    fn progress(&self, p: &Progress) {
        self.set(|s| {
            s.phase = JobPhase::Transferring;
            s.index = p.index as u32;
            s.title = p.title.clone();
            s.files_done = p.files_done as u32;
            s.files = p.files as u32;
            s.bytes_done = p.bytes_done;
            s.bytes = p.bytes;
        });
    }

    fn fail(&self, err: &Error) {
        let cancelled = self.cancelled.load(Ordering::Relaxed);
        self.set(|s| {
            s.phase = JobPhase::Failed;
            s.error_kind = Some(if cancelled { "cancelled" } else { err.kind() }.to_string());
            s.error_message = Some(match err {
                Error::Failed(message) => message.clone(),
                other => other.to_string(),
            });
        });
    }
}

enum Work {
    Send {
        playlist: Option<String>,
        tracks: Vec<Track>,
    },
    Relay {
        url: String,
        library: PathBuf,
        known: Vec<KnownTrack>,
    },
    /// "Envoyer une demande": pair only, nothing sent.
    Pair,
}

/// Sending tracks to a device, or asking it to download a link. Runs on a
/// thread of its own; Dart polls [`ShareJob::status`].
#[frb(opaque)]
pub struct ShareJob(Arc<JobShared>);

impl ShareJob {
    /// Sends `tracks` to the device at `addrs` ("ip:port"), under `playlist`
    /// if given (only "Envoyer la playlist" gives one).
    #[frb(sync)]
    pub fn send(
        dir: String,
        addrs: Vec<String>,
        name: String,
        playlist: Option<String>,
        tracks: Vec<ShareTrack>,
    ) -> ShareJob {
        let tracks = tracks
            .into_iter()
            .map(|t| {
                let path = PathBuf::from(t.path);
                Track {
                    cover: small_cover(&path),
                    path,
                    title: t.title,
                    artist: t.artist,
                    album: t.album,
                    duration_ms: t.duration_ms,
                }
            })
            .collect();
        Self::run(dir, addrs, name, Intent::Send, Work::Send { playlist, tracks })
    }

    /// Asks the device at `addrs` to download `url` and send the track back
    /// into `library`.
    #[frb(sync)]
    pub fn relay(
        dir: String,
        addrs: Vec<String>,
        name: String,
        url: String,
        library: String,
        known_tracks: Vec<ShareKnown>,
    ) -> ShareJob {
        Self::run(
            dir,
            addrs,
            name,
            Intent::Relay,
            Work::Relay {
                url,
                library: PathBuf::from(library),
                known: known(known_tracks),
            },
        )
    }

    /// Asks the device at `addrs` to pair ("Envoyer une demande"): phase
    /// `Compare` shows the code, then `Confirmed`, `Done` once paired. If
    /// the other device shows its code instead, phase `NeedsCode` as for a
    /// send.
    #[frb(sync)]
    pub fn pair(dir: String, addrs: Vec<String>, name: String) -> ShareJob {
        Self::run(dir, addrs, name, Intent::Pair, Work::Pair)
    }

    fn run(dir: String, addrs: Vec<String>, name: String, intent: Intent, work: Work) -> ShareJob {
        let shared = Arc::new(JobShared {
            status: Mutex::new(JobStatus::new()),
            cancelled: AtomicBool::new(false),
            closer: Mutex::new(None),
            codes: Mutex::new(None),
        });
        let job = shared.clone();
        let addrs: Vec<SocketAddr> = addrs.iter().filter_map(|a| a.parse().ok()).collect();
        let spawned = thread::Builder::new()
            .name("share-job".into())
            .spawn(move || {
                if let Err(err) = job_thread(&job, Path::new(&dir), &addrs, &name, intent, work) {
                    job.fail(&err);
                }
            });
        if let Err(e) = spawned {
            shared.fail(&Error::Io(e));
        }
        ShareJob(shared)
    }

    #[frb(sync)]
    pub fn status(&self) -> JobStatus {
        self.0.status.lock().unwrap().clone()
    }

    /// The code shown on the other device (phase `NeedsCode`).
    #[frb(sync)]
    pub fn submit_code(&self, code: String) {
        if let Some(codes) = self.0.codes.lock().unwrap().as_ref() {
            let _ = codes.send(Some(code));
        }
    }

    /// Phase `Compare`: this owner saw the same code on both screens.
    #[frb(sync)]
    pub fn confirm_pair(&self) {
        if let Some(codes) = self.0.codes.lock().unwrap().as_ref() {
            let _ = codes.send(Some(String::new()));
        }
    }

    /// Stops at once (the other side deletes the partial file).
    #[frb(sync)]
    pub fn cancel(&self) {
        self.0.cancelled.store(true, Ordering::Relaxed);
        if let Some(codes) = self.0.codes.lock().unwrap().take() {
            let _ = codes.send(None);
        }
        if let Some(closer) = self.0.closer.lock().unwrap().as_ref() {
            closer.close();
        }
    }
}

/// Connects (pairing first if the other device asks for a code: a wrong
/// code reconnects and asks again), then sends or relays.
fn job_thread(
    job: &Arc<JobShared>,
    dir: &Path,
    addrs: &[SocketAddr],
    name: &str,
    intent: Intent,
    work: Work,
) -> Result<(), Error> {
    let (codes_in, codes) = mpsc::channel::<Option<String>>();
    *job.codes.lock().unwrap() = Some(codes_in);
    let link = loop {
        if job.cancelled.load(Ordering::Relaxed) {
            return Err(Error::Cancelled);
        }
        job.set(|s| s.phase = JobPhase::Connecting);
        match share::connect_any(dir, addrs, name, Os::Ios, intent)? {
            Connected::Ready(link) => break link,
            Connected::Compare(mut comparison) => {
                *job.closer.lock().unwrap() = comparison.closer().ok();
                let code = comparison.code().to_string();
                job.set(|s| {
                    s.phase = JobPhase::Compare;
                    s.compare_code = Some(code);
                });
                // Waits for Confirmer, and says at once if the other owner
                // refused or left meanwhile.
                loop {
                    if job.cancelled.load(Ordering::Relaxed) {
                        return Err(Error::Cancelled);
                    }
                    match codes.recv_timeout(Duration::from_millis(300)) {
                        Ok(Some(_)) => break,
                        Ok(None) | Err(mpsc::RecvTimeoutError::Disconnected) => {
                            return Err(Error::Cancelled);
                        }
                        Err(mpsc::RecvTimeoutError::Timeout) => {
                            if let Some(err) = comparison.ended() {
                                return Err(err);
                            }
                        }
                    }
                }
                job.set(|s| s.phase = JobPhase::Confirmed);
                break comparison.confirm()?;
            }
            Connected::NeedsCode(pending) => {
                *job.closer.lock().unwrap() = pending.closer().ok();
                job.set(|s| s.phase = JobPhase::NeedsCode);
                let Some(code) = wait_code(&codes, job) else {
                    return Err(Error::Cancelled);
                };
                job.set(|s| {
                    s.phase = JobPhase::Pairing;
                    s.code_error = None;
                });
                match pending.pair(&code) {
                    Ok(link) => break link,
                    Err(e @ (Error::WrongCode | Error::CodeChanged)) => {
                        // The connection is over: connect again and ask anew.
                        job.set(|s| s.code_error = Some(e.kind().to_string()));
                    }
                    Err(e) => return Err(e),
                }
            }
        }
    };
    *job.codes.lock().unwrap() = None;
    *job.closer.lock().unwrap() = link.closer().ok();
    let peer = link.peer().name.clone();
    job.set(|s| {
        s.peer = Some(peer);
        s.phase = JobPhase::Waiting;
    });
    let cancelled = || job.cancelled.load(Ordering::Relaxed);
    let mut progress = |p: &Progress| job.progress(p);
    let report = match work {
        Work::Pair => {
            link.close();
            job.set(|s| s.phase = JobPhase::Done);
            return Ok(());
        }
        Work::Send { playlist, tracks } => {
            link.send(playlist.as_deref(), &tracks, &mut progress, &cancelled)?
        }
        Work::Relay {
            url,
            library,
            known,
        } => {
            let mut status = |state: &RelayState| {
                job.set(|s| match state {
                    RelayState::Waiting => s.phase = JobPhase::Waiting,
                    RelayState::Downloading { percent } => {
                        s.phase = JobPhase::Downloading;
                        s.percent = *percent;
                    }
                    RelayState::Ready => {
                        s.phase = JobPhase::Transferring;
                        s.percent = 100;
                    }
                    _ => {}
                })
            };
            link.relay(
                &url,
                &library,
                &known,
                &mut status,
                &mut progress,
                &cancelled,
            )?
        }
    };
    job.set(|s| {
        s.phase = JobPhase::Done;
        s.sent = report.sent as u32;
        s.already = report.already as u32;
        s.failed = report.failed as u32;
        s.paths = report
            .paths
            .iter()
            .map(|p| p.as_ref().map(|p| p.to_string_lossy().into_owned()))
            .collect();
    });
    Ok(())
}

/// Waits for the code typed, without holding the connection forever.
fn wait_code(codes: &Receiver<Option<String>>, job: &JobShared) -> Option<String> {
    // The other device's pairing mode lasts 2 minutes at most.
    for _ in 0..(share::PAIRING_WINDOW.as_secs() * 2) {
        if job.cancelled.load(Ordering::Relaxed) {
            return None;
        }
        match codes.recv_timeout(Duration::from_millis(500)) {
            Ok(code) => return code,
            Err(mpsc::RecvTimeoutError::Timeout) => {}
            Err(mpsc::RecvTimeoutError::Disconnected) => return None,
        }
    }
    None
}

/// The track's cover as a small JPEG for the offer (≤ 64 KiB).
fn small_cover(path: &Path) -> Option<Vec<u8>> {
    let bytes = thigh_high_core::cover::cover_art(path)?;
    let image = image::load_from_memory(&bytes).ok()?;
    let thumb = image.thumbnail(160, 160).to_rgb8();
    let mut out = Cursor::new(Vec::new());
    image::codecs::jpeg::JpegEncoder::new_with_quality(&mut out, 80)
        .encode_image(&thumb)
        .ok()?;
    let out = out.into_inner();
    (out.len() <= share::MAX_COVER).then_some(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    use std::time::Instant;

    fn temp(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("thigh-flutter-share-{name}-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn wait_job(job: &ShareJob, until: impl Fn(&JobStatus) -> bool) -> JobStatus {
        let start = Instant::now();
        loop {
            let s = job.status();
            if until(&s) {
                return s;
            }
            assert!(start.elapsed() < Duration::from_secs(20), "stuck at {s:?}");
            thread::sleep(Duration::from_millis(20));
        }
    }

    fn wait_event(host: &ShareHost, pick: impl Fn(&ShareEvent) -> bool) -> ShareEvent {
        let start = Instant::now();
        loop {
            for e in host.poll_events() {
                if pick(&e) {
                    return e;
                }
            }
            assert!(start.elapsed() < Duration::from_secs(20), "no event");
            thread::sleep(Duration::from_millis(20));
        }
    }

    /// Pairing with a wrong code first, then sending a playlist with consent.
    #[test]
    fn pairs_then_sends() {
        let receiver_dir = temp("rx");
        let library = temp("rx-lib");
        let sender_dir = temp("tx");
        let music = temp("tx-music");
        let file = music.join("Soul.mp3");
        fs::write(&file, vec![7u8; 300_000]).unwrap();

        let host = ShareHost::start(
            receiver_dir.to_string_lossy().into(),
            "Wetwork".into(),
            library.to_string_lossy().into(),
        )
        .unwrap();
        let code = host.open_pairing();
        let addr = format!("127.0.0.1:{}", host.port());
        let track = || ShareTrack {
            path: file.to_string_lossy().into(),
            title: "Soul".into(),
            artist: "Puggy".into(),
            album: String::new(),
            duration_ms: 200_000,
        };
        let job = ShareJob::send(
            sender_dir.to_string_lossy().into(),
            vec![addr.clone()],
            "iPhone".into(),
            Some("Gang Gang".into()),
            vec![track()],
        );
        wait_job(&job, |s| s.phase == JobPhase::NeedsCode);
        let wrong = if code == "000000" { "111111" } else { "000000" };
        job.submit_code(wrong.into());
        let s = wait_job(&job, |s| s.code_error.is_some() && s.phase == JobPhase::NeedsCode);
        assert_eq!(s.code_error.as_deref(), Some("wrong_code"));
        job.submit_code(code);
        let offer = wait_event(&host, |e| e.kind == ShareEventKind::Offer);
        assert!(offer.needs_answer);
        assert_eq!(offer.device.as_ref().unwrap().name, "iPhone");
        assert_eq!(offer.playlist.as_deref(), Some("Gang Gang"));
        assert_eq!(offer.items.len(), 1);
        assert!(!offer.items[0].have);
        host.answer(offer.id, true, false);
        let s = wait_job(&job, |s| matches!(s.phase, JobPhase::Done | JobPhase::Failed));
        assert_eq!(s.phase, JobPhase::Done, "{s:?}");
        assert_eq!(s.peer.as_deref(), Some("Wetwork"));
        assert_eq!(s.sent, 1);
        let finished = wait_event(&host, |e| e.kind == ShareEventKind::Finished);
        assert!(finished.error.is_none());
        assert_eq!(finished.report.unwrap().sent, 1);
        assert!(library.join("Soul.mp3").exists());
        assert_eq!(host.devices().len(), 1);
        assert_eq!(paired_devices(sender_dir.to_string_lossy().into()).len(), 1);

        // Paired now: no code. A second file, the first one already there.
        let other = music.join("Tidal.mp3");
        fs::write(&other, vec![9u8; 1000]).unwrap();
        let again = ShareJob::send(
            sender_dir.to_string_lossy().into(),
            vec![addr],
            "iPhone".into(),
            None,
            vec![
                track(),
                ShareTrack {
                    path: other.to_string_lossy().into(),
                    title: "Tidal".into(),
                    ..track()
                },
            ],
        );
        let offer = wait_event(&host, |e| e.kind == ShareEventKind::Offer);
        assert!(offer.items[0].have && !offer.items[1].have);
        host.answer(offer.id, false, false);
        let s = wait_job(&again, |s| matches!(s.phase, JobPhase::Done | JobPhase::Failed));
        assert_eq!(s.error_kind.as_deref(), Some("declined"));
        host.stop();
    }

    #[test]
    fn cancel_while_waiting_for_code() {
        let host_dir = temp("c-rx");
        let library = temp("c-lib");
        let host = ShareHost::start(
            host_dir.to_string_lossy().into(),
            "PC".into(),
            library.to_string_lossy().into(),
        )
        .unwrap();
        host.open_pairing();
        // A relay to a device that doesn't download is turned away at once.
        let relay = ShareJob::relay(
            temp("c-tx").to_string_lossy().into(),
            vec![format!("127.0.0.1:{}", host.port())],
            "iPhone".into(),
            "https://example.com/x".into(),
            library.to_string_lossy().into(),
            vec![],
        );
        let s = wait_job(&relay, |s| s.phase == JobPhase::Failed);
        assert_eq!(s.error_kind.as_deref(), Some("disabled"));
        let job = ShareJob::send(
            temp("c-tx").to_string_lossy().into(),
            vec![format!("127.0.0.1:{}", host.port())],
            "iPhone".into(),
            None,
            vec![],
        );
        wait_job(&job, |s| s.phase == JobPhase::NeedsCode);
        job.cancel();
        let s = wait_job(&job, |s| s.phase == JobPhase::Failed);
        assert_eq!(s.error_kind.as_deref(), Some("cancelled"));
        host.stop();
    }

    /// "Envoyer une demande": same code on both sides, both confirm.
    #[test]
    fn pairs_by_request() {
        let host = ShareHost::start(
            temp("r-rx").to_string_lossy().into(),
            "PC".into(),
            temp("r-lib").to_string_lossy().into(),
        )
        .unwrap();
        let tx = temp("r-tx");
        let addr = format!("127.0.0.1:{}", host.port());
        let job = ShareJob::pair(tx.to_string_lossy().into(), vec![addr.clone()], "iPhone".into());
        let s = wait_job(&job, |s| s.phase == JobPhase::Compare);
        let ask = wait_event(&host, |e| e.kind == ShareEventKind::PairRequest);
        assert_eq!(ask.code, s.compare_code);
        assert_eq!(ask.device.as_ref().unwrap().name, "iPhone");
        job.confirm_pair();
        wait_job(&job, |s| s.phase == JobPhase::Confirmed);
        host.answer(ask.id, true, false);
        let s = wait_job(&job, |s| matches!(s.phase, JobPhase::Done | JobPhase::Failed));
        assert_eq!(s.phase, JobPhase::Done, "{s:?}");
        wait_event(&host, |e| e.kind == ShareEventKind::Paired);
        assert_eq!(paired_devices(tx.to_string_lossy().into()).len(), 1);

        // Refused by the other owner.
        let tx2 = temp("r-tx2");
        let job = ShareJob::pair(tx2.to_string_lossy().into(), vec![addr], "iPad".into());
        wait_job(&job, |s| s.phase == JobPhase::Compare);
        let ask = wait_event(&host, |e| e.kind == ShareEventKind::PairRequest);
        // Refused before this side confirms: known at once.
        host.answer(ask.id, false, false);
        let s = wait_job(&job, |s| s.phase == JobPhase::Failed);
        assert_eq!(s.error_kind.as_deref(), Some("declined"));
        host.stop();
    }

    #[test]
    fn unknown_device_rejected_outside_pairing() {
        let host = ShareHost::start(
            temp("n-rx").to_string_lossy().into(),
            "PC".into(),
            temp("n-lib").to_string_lossy().into(),
        )
        .unwrap();
        let job = ShareJob::send(
            temp("n-tx").to_string_lossy().into(),
            vec![format!("127.0.0.1:{}", host.port())],
            "iPhone".into(),
            None,
            vec![],
        );
        let s = wait_job(&job, |s| s.phase == JobPhase::Failed);
        assert_eq!(s.error_kind.as_deref(), Some("not_paired"));
        host.stop();
    }
}
