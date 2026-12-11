//! Sending tracks to paired devices and receiving theirs
//! (thigh_high_cast::share, spec in docs/share.md), as the terminal app
//! shows them: `m` marks, `e`/`E` send, Devices under `c` → `a`, and modal
//! dialogs for what other devices ask.

use std::collections::HashMap;
use std::fs;
use std::io::Cursor;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::mpsc::Sender;
use std::thread;
use std::time::Instant;

use ratatui::widgets::ListState;
use thigh_high_cast::share::discovery::{Announcement, Browser, Found};
use thigh_high_cast::share::{
    self, Closer, Comparison, Connected, Device, Error, Host, HostConfig, Intent, KnownTrack, Link,
    Os, Pending, Report,
};
pub use thigh_high_cast::share::{Offer, Progress, RelayAsk};

use crate::app::AppEvent;
use crate::cast;
use crate::cover;
use crate::library::Track;

/// Tracks of an offer that get a cover (the receiver shows the first ones).
const COVERS: usize = 8;
/// Cover size sent with an offer.
const COVER_SIZE: u32 = 200;
const SETTINGS: &str = "share-settings.txt";

/// The name shown for a kind of device.
pub fn os_label(os: Os) -> &'static str {
    match os {
        Os::Android => "Android",
        Os::Ios => "iPhone",
        Os::Pc => "PC",
    }
}

/// "8.4 MB".
pub fn size(bytes: u64) -> String {
    format!("{:.1} MB", bytes as f64 / 1_000_000.0)
}

/// The sender's error messages (docs/share.md), naming the other device.
pub fn error_text(name: &str, err: &Error) -> String {
    let message = match err {
        Error::Failed(message) => message.as_str(),
        _ => "",
    };
    kind_text(name, err.kind(), message)
}

/// The text for an [`Error::kind`]; `message` is the downloader's, for `failed`.
pub fn kind_text(name: &str, kind: &str, message: &str) -> String {
    match kind {
        "not_paired" => {
            format!("{name} doesn't know you: open Pair a device on it, then try again.")
        }
        "wrong_code" => "Wrong code.".into(),
        "code_changed" => format!("Too many tries: a new code is shown on {name}."),
        "busy" => format!("{name} is already receiving. Try again in a moment."),
        "disabled" => format!("{name} doesn't receive tracks."),
        "declined" => format!("{name} declined."),
        "timeout" => format!("{name} didn't answer."),
        "cancelled" => "Sending cancelled.".into(),
        "failed" => format!("Download failed: {message}"),
        "too_large" => "Too many tracks (500 at most) or file too big.".into(),
        "protocol" => format!("{name} runs an incompatible version: update both apps."),
        _ => format!("Can't reach {name}. Check you're on the same Wi-Fi."),
    }
}

/// Why a transfer to this device stopped, from the receiving side.
pub fn received_error(name: &str, kind: &str) -> String {
    match kind {
        "cancelled" => "The sending was cancelled.".into(),
        kind => kind_text(name, kind, ""),
    }
}

/// The receiving side and what the network shows, for the app's lifetime.
pub struct Share {
    pub host: Option<Host>,
    announcement: Option<Announcement>,
    browser: Option<Browser>,
    /// Devices seen on the network, this one left out.
    pub found: Vec<Found>,
    /// "Receive tracks": Off / My devices, kept between runs.
    pub receive: bool,
    /// Why receiving doesn't work, if it doesn't.
    pub error: Option<String>,
    /// Relayed downloads: download id → relay id.
    pub relays: HashMap<usize, u64>,
    /// Who asked for each relay, by relay id.
    pub relay_names: HashMap<u64, String>,
    /// Announced with `relay=1` (yt-dlp is ready).
    relay: bool,
    /// This device's `id`, to leave it out of what the network shows.
    own_id: Option<String>,
    /// Fingerprint of the device `e` sends to: the last one sent to, or
    /// the one chosen with `d` on Devices (kept between runs).
    pub default: Option<String>,
}

impl Share {
    pub fn new() -> Self {
        let settings = fs::read_to_string(cast::data_dir().join(SETTINGS)).unwrap_or_default();
        let receive = !settings.lines().any(|l| l.trim() == "receive=off");
        let default = settings
            .lines()
            .find_map(|l| l.trim().strip_prefix("default="))
            .filter(|id| !id.is_empty())
            .map(str::to_string);
        Self {
            host: None,
            announcement: None,
            browser: None,
            found: Vec::new(),
            receive,
            error: None,
            relays: HashMap::new(),
            relay_names: HashMap::new(),
            relay: false,
            own_id: None,
            default,
        }
    }

    /// Starts receiving (relaying links waits for yt-dlp: [`Self::set_relay`]).
    pub fn start(&mut self, library: &Path) {
        let relay = self.relay;
        let config = HostConfig {
            dir: cast::data_dir(),
            name: cast::device_name(),
            os: Os::Pc,
            library: library.to_path_buf(),
            relay,
        };
        match Host::start(config) {
            Ok(host) => {
                host.set_enabled(self.receive);
                self.own_id = Some(host.short_id());
                self.host = Some(host);
                self.announce();
            }
            Err(err) => self.error = Some(format!("can't receive tracks: {err}")),
        }
    }

    /// (Re)announces this device with `relay` and `pair` up to date; not
    /// announced at all while receiving is off (docs/share.md).
    fn announce(&mut self) {
        self.announcement = None;
        let Some(host) = &self.host else {
            return;
        };
        if !self.receive {
            return;
        }
        match Announcement::new(
            &cast::device_name(),
            host.port(),
            &host.short_id(),
            Os::Pc,
            self.relay,
        ) {
            Ok(mut announcement) => {
                if host.pairing().is_some() {
                    let _ = announcement.set_pairing(true);
                }
                self.announcement = Some(announcement);
            }
            Err(err) => self.error = Some(format!("not visible on the network: {err}")),
        }
    }

    /// Relays links for other devices once yt-dlp is ready.
    pub fn set_relay(&mut self, on: bool) {
        self.relay = on;
        if let Some(host) = &self.host {
            host.set_relay(on);
            self.announce();
        }
    }

    pub fn set_receive(&mut self, on: bool) {
        self.receive = on;
        if let Some(host) = &self.host {
            host.set_enabled(on);
            if !on {
                host.close_pairing();
            }
        }
        self.announce();
        self.save_settings();
    }

    fn save_settings(&self) {
        let dir = cast::data_dir();
        let _ = fs::create_dir_all(&dir);
        let mut text = format!("receive={}\n", if self.receive { "on" } else { "off" });
        if let Some(id) = &self.default {
            text += &format!("default={id}\n");
        }
        let _ = fs::write(dir.join(SETTINGS), text);
    }

    /// The device `e` sends to from now on.
    pub fn set_default(&mut self, id: &str) {
        if self.default.as_deref() != Some(id) {
            self.default = Some(id.to_string());
            self.save_settings();
        }
    }

    /// The default device, if it is paired and visible now.
    pub fn default_target(&self) -> Option<Target> {
        self.targets().into_iter().find(|t| t.default)
    }

    /// Visible devices not paired yet (Devices, "Nearby").
    pub fn nearby(&self) -> Vec<Found> {
        let devices = self.devices();
        self.found
            .iter()
            .filter(|f| !devices.iter().any(|d| d.short_id() == f.id))
            .cloned()
            .collect()
    }

    /// Opens pairing mode and announces it; returns the code.
    pub fn open_pairing(&mut self) -> Option<String> {
        if !self.receive {
            return None;
        }
        let code = self.host.as_ref()?.open_pairing();
        if let Some(announcement) = &mut self.announcement {
            let _ = announcement.set_pairing(true);
        }
        Some(code)
    }

    pub fn close_pairing(&mut self) {
        if let Some(host) = &self.host {
            host.close_pairing();
        }
        self.pairing_closed();
    }

    /// Announces `pair=0` again.
    pub fn pairing_closed(&mut self) {
        if let Some(announcement) = &mut self.announcement {
            let _ = announcement.set_pairing(false);
        }
    }

    /// The paired devices (read from disk until receiving has started).
    pub fn devices(&self) -> Vec<Device> {
        match &self.host {
            Some(host) => host.devices(),
            None => share::devices(&cast::data_dir()),
        }
    }

    pub fn set_auto_accept(&self, id: &str, on: bool) -> std::io::Result<bool> {
        match &self.host {
            Some(host) => host.set_auto_accept(id, on),
            None => share::set_auto_accept(&cast::data_dir(), id, on),
        }
    }

    pub fn forget(&self, id: &str) -> std::io::Result<()> {
        match &self.host {
            Some(host) => host.forget(id),
            None => share::forget(&cast::data_dir(), id),
        }
    }

    /// Starts looking for devices (kept running once started).
    pub fn browse(&mut self) {
        if self.browser.is_none() {
            match Browser::new() {
                Ok(browser) => self.browser = Some(browser),
                Err(err) => self.error = Some(format!("can't look on the network: {err}")),
            }
        }
    }

    /// Every frame: what the network shows now.
    pub fn refresh(&mut self) {
        let Some(browser) = &mut self.browser else {
            return;
        };
        if self.own_id.is_none() {
            self.own_id = thigh_high_cast::Identity::load_or_create(&cast::data_dir())
                .ok()
                .map(|identity| identity.short_id());
        }
        let own = self.own_id.clone();
        let mut found: Vec<Found> = Vec::new();
        for f in browser.poll() {
            if Some(&f.id) == own.as_ref() {
                continue;
            }
            // A device that announced again can show twice for a while,
            // "Name" and "Name (2)": one row, the plain name.
            match found.iter_mut().find(|g| g.id == f.id) {
                Some(g) => {
                    g.pairing |= f.pairing;
                    if f.name.len() < g.name.len() {
                        g.name = f.name;
                    }
                }
                None => found.push(f),
            }
        }
        self.found = found;
    }

    /// The devices to send to: paired ones that are visible (v1.3: pairing
    /// only happens on Devices).
    pub fn targets(&self) -> Vec<Target> {
        let devices = self.devices();
        self.found
            .iter()
            .filter_map(|found| {
                let device = devices.iter().find(|d| d.short_id() == found.id)?;
                Some(Target {
                    found: found.clone(),
                    default: self.default.as_deref() == Some(device.id.as_str()),
                })
            })
            .collect()
    }

    /// The library index, to skip tracks sent again under another name.
    pub fn set_known(&self, tracks: &[Track]) {
        if let Some(host) = &self.host {
            host.set_known(
                tracks
                    .iter()
                    .map(|t| KnownTrack {
                        path: t.path.clone(),
                        title: t.title.clone(),
                        artist: t.artist.clone().unwrap_or_default(),
                        duration_ms: t.duration.map_or(0, |d| d.as_millis() as u64),
                    })
                    .collect(),
            );
        }
    }

    pub fn stop(&mut self) {
        if let Some(host) = &self.host {
            host.stop();
        }
        self.announcement = None;
        self.browser = None;
    }
}

/// A device in the Send to… list.
#[derive(Clone)]
pub struct Target {
    pub found: Found,
    pub default: bool,
}

/// The tracks being sent.
#[derive(Clone)]
pub struct Outgoing {
    pub tracks: Vec<Track>,
    pub bytes: u64,
    /// Sent from the marks: they're cleared once sent.
    pub marked: bool,
}

impl Outgoing {
    pub fn new(tracks: Vec<Track>, marked: bool) -> Self {
        let bytes = tracks
            .iter()
            .filter_map(|t| fs::metadata(&t.path).ok())
            .map(|m| m.len())
            .sum();
        Self {
            tracks,
            bytes,
            marked,
        }
    }
}

/// The sending dialogs and the Devices screen.
pub enum View {
    SendTo(SendTo),
    Connecting {
        name: String,
        found: Found,
        out: Outgoing,
        attempt: u64,
        /// Shown again on the code prompt (a wrong code reconnects).
        error: Option<String>,
    },
    Code(CodeEntry),
    /// The transfer in [`crate::app::App::sending`]; Esc hides it, the
    /// sending goes on.
    Sending,
    Devices(DevicesView),
    /// Pairing mode: the code is read from the host each frame.
    Pairing,
    /// "Pair <name>": send a request (r) or type its code (c).
    PairWays {
        found: Found,
    },
    PairConnecting {
        name: String,
        found: Found,
        attempt: u64,
        /// Shown again on the code prompt (a wrong code reconnects).
        error: Option<String>,
    },
    /// Pairing by request: check that both screens show this code.
    Compare {
        name: String,
        code: String,
        attempt: u64,
        since: Instant,
        comparison: Option<Box<Comparison>>,
    },
    /// Confirmed here, waiting for the other owner.
    PairWaiting {
        name: String,
        code: String,
        since: Instant,
        closer: Option<Closer>,
        attempt: u64,
    },
    PairDeclined {
        name: String,
    },
}

pub struct SendTo {
    pub out: Outgoing,
    pub state: ListState,
    pub error: Option<String>,
}

impl SendTo {
    pub fn new(out: Outgoing, error: Option<String>) -> Self {
        Self {
            out,
            state: ListState::default().with_selected(Some(0)),
            error,
        }
    }
}

pub struct CodeEntry {
    pub name: String,
    pub found: Found,
    /// None when pairing from Devices (nothing to send afterwards).
    pub out: Option<Outgoing>,
    pub input: String,
    pub error: Option<String>,
    pub attempt: u64,
    pending: Option<Box<Pending>>,
}

impl CodeEntry {
    pub fn can_submit(&self) -> bool {
        self.input.len() == 6 && self.pending.is_some()
    }
}

pub struct Sending {
    pub name: String,
    /// The other device's fingerprint (it becomes the default).
    pub peer_id: String,
    pub out: Outgoing,
    pub attempt: u64,
    /// None until the other side accepted and the first file starts.
    pub progress: Option<Progress>,
    pub cancelled: bool,
    cancel: Arc<AtomicBool>,
    closer: Option<Closer>,
}

impl Sending {
    pub fn cancel(&mut self) {
        self.cancelled = true;
        self.cancel.store(true, Ordering::Relaxed);
        if let Some(closer) = &self.closer {
            closer.close();
        }
    }
}

pub struct DevicesView {
    pub state: ListState,
}

/// What another device asks, shown over everything.
pub enum Incoming {
    Prompt {
        offer: Offer,
        since: Instant,
        always: bool,
        /// The highlighted button.
        accept: bool,
    },
    RelayPrompt {
        ask: RelayAsk,
        since: Instant,
        always: bool,
        accept: bool,
    },
    /// Another device asks to pair; both screens show `code`.
    PairRequest {
        id: u64,
        name: String,
        os: Os,
        code: String,
        since: Instant,
        accept: bool,
    },
}

/// Tracks being received, shown in the transfers panel: nothing blocks
/// the app meanwhile.
pub struct Receiving {
    pub offer: Offer,
    pub progress: Option<Progress>,
}

/// Messages from the sending threads to the app.
pub enum ShareEvent {
    Connected(u64, Box<Result<Connected, Error>>),
    Paired(u64, Box<Result<Link, Error>>),
    Progress(u64, Progress),
    Sent(u64, Result<Report, Error>),
}

static ATTEMPTS: AtomicU64 = AtomicU64::new(1);

/// Connects to `found` in the background; the result comes as `Connected`
/// with the returned attempt number.
pub fn spawn_connect(found: &Found, intent: Intent, tx: Sender<AppEvent>) -> u64 {
    let attempt = ATTEMPTS.fetch_add(1, Ordering::Relaxed);
    let addrs = found.addrs.clone();
    thread::spawn(move || {
        let result = share::connect_any(
            &cast::data_dir(),
            &addrs,
            &cast::device_name(),
            Os::Pc,
            intent,
        );
        let _ = tx.send(AppEvent::Share(ShareEvent::Connected(
            attempt,
            Box::new(result),
        )));
    });
    attempt
}

/// Connects to send `out`, showing "Connecting to…".
pub fn connect(found: &Found, out: Outgoing, error: Option<String>, tx: Sender<AppEvent>) -> View {
    let attempt = spawn_connect(found, Intent::Send, tx);
    View::Connecting {
        name: found.name.clone(),
        found: found.clone(),
        out,
        attempt,
        error,
    }
}

/// Connects to pair with `found` (a request, or its code if it shows one).
pub fn pair(found: &Found, error: Option<String>, tx: Sender<AppEvent>) -> View {
    View::PairConnecting {
        name: found.name.clone(),
        found: found.clone(),
        attempt: spawn_connect(found, Intent::Pair, tx),
        error,
    }
}

/// Confirms the compared code in the background; the end comes as `Paired`.
pub fn confirm(comparison: Comparison, attempt: u64, tx: Sender<AppEvent>) -> Option<Closer> {
    let closer = comparison.closer().ok();
    thread::spawn(move || {
        let result = comparison.confirm();
        let _ = tx.send(AppEvent::Share(ShareEvent::Paired(
            attempt,
            Box::new(result),
        )));
    });
    closer
}

pub fn ask_code(
    name: String,
    found: Found,
    out: Option<Outgoing>,
    pending: Pending,
    error: Option<String>,
    attempt: u64,
) -> View {
    View::Code(CodeEntry {
        name,
        found,
        out,
        input: String::new(),
        error,
        attempt,
        pending: Some(Box::new(pending)),
    })
}

/// Sends the typed code in the background; the answer comes as `Paired`.
pub fn submit_code(entry: &mut CodeEntry, tx: Sender<AppEvent>) {
    let Some(pending) = entry.pending.take() else {
        return;
    };
    let code = entry.input.clone();
    let attempt = entry.attempt;
    thread::spawn(move || {
        let result = pending.pair(&code);
        let _ = tx.send(AppEvent::Share(ShareEvent::Paired(
            attempt,
            Box::new(result),
        )));
    });
}

/// Offers the tracks on `link` and sends what the other side wants.
pub fn send(link: Link, out: Outgoing, attempt: u64, tx: Sender<AppEvent>) -> Sending {
    let name = link.peer().name.clone();
    let peer_id = link.peer().id.clone();
    let closer = link.closer().ok();
    let cancel = Arc::new(AtomicBool::new(false));
    let cancelled = cancel.clone();
    let tracks = out.tracks.clone();
    thread::spawn(move || {
        let tracks: Vec<share::Track> = tracks
            .iter()
            .enumerate()
            .map(|(i, t)| share_track(t, i < COVERS))
            .collect();
        let progress_tx = tx.clone();
        let mut progress = |p: &Progress| {
            let _ = progress_tx.send(AppEvent::Share(ShareEvent::Progress(attempt, p.clone())));
        };
        let result = link.send(None, &tracks, &mut progress, &|| {
            cancelled.load(Ordering::Relaxed)
        });
        let _ = tx.send(AppEvent::Share(ShareEvent::Sent(attempt, result)));
    });
    Sending {
        name,
        peer_id,
        out,
        attempt,
        progress: None,
        cancelled: false,
        cancel,
        closer,
    }
}

/// A library track as the share core sends it.
pub fn share_track(track: &Track, with_cover: bool) -> share::Track {
    share::Track {
        path: track.path.clone(),
        title: track.title.clone(),
        artist: track.artist.clone().unwrap_or_default(),
        album: track.album.clone().unwrap_or_default(),
        duration_ms: track.duration.map_or(0, |d| d.as_millis() as u64),
        cover: with_cover
            .then(|| cover::cover_art(&track.path))
            .flatten()
            .and_then(|art| small_cover(&art)),
    }
}

/// A JPEG thumbnail small enough for an offer.
fn small_cover(art: &[u8]) -> Option<Vec<u8>> {
    let image = image::load_from_memory(art).ok()?;
    let mut jpeg = Vec::new();
    image
        .thumbnail(COVER_SIZE, COVER_SIZE)
        .to_rgb8()
        .write_to(&mut Cursor::new(&mut jpeg), image::ImageFormat::Jpeg)
        .ok()?;
    (jpeg.len() <= share::MAX_COVER).then_some(jpeg)
}

/// A relayed download, as the core sends it back.
pub fn relayed_track(path: PathBuf) -> share::Track {
    share_track(&Track::read(path), true)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::net::SocketAddr;
    use std::time::Duration;
    use thigh_high_cast::share::HostEvent;

    #[test]
    fn errors_name_the_device() {
        assert_eq!(
            error_text("Galaxy de Léa", &Error::NotPaired),
            "Galaxy de Léa doesn't know you: open Pair a device on it, then try again."
        );
        assert_eq!(error_text("X", &Error::Declined), "X declined.");
        assert_eq!(size(8_400_000), "8.4 MB");
    }

    /// The terminal app pairs with a device in pairing mode, then sends it a
    /// track, which lands in the other library.
    #[test]
    fn pairs_and_sends_a_track() {
        let root =
            std::env::temp_dir().join(format!("thigh-high-tui-share-{}", std::process::id()));
        let _ = fs::remove_dir_all(&root);
        let (mine, theirs) = (root.join("me"), root.join("phone"));
        let (library, received) = (root.join("lib"), root.join("phone-lib"));
        fs::create_dir_all(&library).unwrap();
        fs::create_dir_all(&received).unwrap();
        let file = library.join("Song.opus");
        fs::write(&file, vec![7u8; 300_000]).unwrap();

        let host = Host::start(HostConfig {
            dir: theirs,
            name: "Phone".into(),
            os: Os::Android,
            library: received.clone(),
            relay: false,
        })
        .unwrap();
        let code = host.open_pairing();
        let addr = SocketAddr::from(([127, 0, 0, 1], host.port()));
        let Ok(Connected::NeedsCode(pending)) =
            share::connect(&mine, addr, "PC", Os::Pc, Intent::Send)
        else {
            panic!("expected a code");
        };
        let link = pending.pair(&code).unwrap();
        assert_eq!(link.peer().name, "Phone");

        let track = Track::read(file);
        let sender = thread::spawn(move || {
            link.send(None, &[share_track(&track, true)], &mut |_| {}, &|| false)
        });
        let deadline = Instant::now() + Duration::from_secs(10);
        let mut done = None;
        while done.is_none() {
            assert!(Instant::now() < deadline, "no transfer");
            match host.wait_event(Duration::from_millis(100)) {
                Some(HostEvent::Offer(offer)) if offer.needs_answer => {
                    assert_eq!(offer.items.len(), 1);
                    host.answer(offer.id, true, false);
                }
                Some(HostEvent::Finished { report, .. }) => done = Some(report),
                _ => {}
            }
        }
        let report = sender.join().unwrap().unwrap();
        assert_eq!(report.sent, 1);
        assert!(received.join("Song.opus").exists());
        host.stop();
        let _ = fs::remove_dir_all(root);
    }
}
