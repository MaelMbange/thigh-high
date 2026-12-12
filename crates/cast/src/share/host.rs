//! The receiving side ("Recevoir des morceaux"): listens for paired
//! devices, asks its owner before taking anything, downloads links for
//! them when asked to relay.
//!
//! The app drives it by polling [`Host::poll_event`] and answering with
//! [`Host::answer`], [`Host::relay_progress`] and [`Host::relay_done`].

use std::collections::{HashMap, HashSet};
use std::io::{self, Write};
use std::net::{TcpListener, TcpStream};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::sync::mpsc::{self, Receiver, RecvTimeoutError, Sender};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, Instant};

use rustls::{ServerConfig, ServerConnection, StreamOwned};

use crate::identity::{self, Identity};
use crate::pairing;

use super::devices::{Device, Devices};
use super::files::{self, KnownTrack, Progress, Report, Track};
use super::wire::{self, Decision, Intent, Item, Message, Os, Reject, RelayState, SHARE_PROTOCOL};
use super::{CONSENT_TIMEOUT, Error, MAX_FILE, MAX_ITEMS, PAIRING_WINDOW};

/// Connections served at once.
const MAX_CONNECTIONS: usize = 8;
const WRONG_CODES: u32 = 3;
const HANDSHAKE_TIMEOUT: Duration = Duration::from_secs(10);
/// Time the other side has to type the code.
const CODE_TIMEOUT: Duration = Duration::from_secs(120);
/// Silence allowed while a transfer runs.
const TRANSFER_TIMEOUT: Duration = Duration::from_secs(30);
/// A relay status is sent at least this often.
const RELAY_KEEPALIVE: Duration = Duration::from_secs(10);
/// A relayed download may take this long at most.
const RELAY_LIMIT: Duration = Duration::from_secs(15 * 60);

pub struct HostConfig {
    /// The device's data folder: its key and its paired devices.
    pub dir: PathBuf,
    /// The name shown to other devices.
    pub name: String,
    pub os: Os,
    /// Where received tracks go.
    pub library: PathBuf,
    /// Whether this device downloads links for others.
    pub relay: bool,
}

/// A transfer waiting for (or already given) the owner's consent.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Offer {
    pub id: u64,
    pub from: Device,
    pub playlist: Option<String>,
    pub items: Vec<Item>,
    /// `have[i]`: already in the library, won't be sent.
    pub have: Vec<bool>,
    /// Bytes to receive (tracks not already there).
    pub bytes: u64,
    /// False when the device is marked "accept automatically": the
    /// transfer starts at once, the event is only for showing it.
    pub needs_answer: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RelayAsk {
    pub id: u64,
    pub from: Device,
    pub url: String,
    pub needs_answer: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum HostEvent {
    /// A new device paired (pairing mode is closed now).
    Paired(Device),
    /// Pairing mode ended without a device.
    PairingClosed,
    /// An unpaired device asks to pair. Show "<name> veut s'associer",
    /// with `code`, which the other device shows too: the owner checks
    /// both are the same, then [`Host::answer`] (`always` is ignored).
    /// Paired once both owners confirmed ([`HostEvent::Paired`]).
    PairRequest {
        id: u64,
        name: String,
        os: Os,
        code: String,
    },
    Offer(Offer),
    /// Drop the prompt of this offer or relay: nobody answered in time,
    /// or the other device gave up.
    PromptClosed {
        id: u64,
    },
    Progress {
        id: u64,
        progress: Progress,
    },
    /// A track is in the library now.
    Received {
        id: u64,
        index: usize,
        path: PathBuf,
    },
    /// The offer is over (done, cancelled or failed). `report.paths` lists
    /// where each of its tracks is, to fill the playlist if there is one.
    Finished {
        id: u64,
        from: Device,
        playlist: Option<String>,
        report: Report,
        /// Why it stopped early (French text), if it did.
        error: Option<String>,
        /// [`Error::kind`] of `error`, to show the app's own text.
        error_kind: Option<&'static str>,
    },
    Relay(RelayAsk),
    /// The relay is accepted: download `url`, report with
    /// [`Host::relay_progress`], end with [`Host::relay_done`].
    RelayDownload {
        id: u64,
        url: String,
    },
    /// The relay is over: `error` is None if the track reached the device.
    RelayFinished {
        id: u64,
        error: Option<String>,
        /// [`Error::kind`] of `error`: `failed` (the downloader's message),
        /// `io` (the device left), `cancelled`, …
        error_kind: Option<&'static str>,
    },
}

enum RelayUpdate {
    Percent(u8),
    Done(Result<Track, String>),
}

struct PairingMode {
    code: String,
    until: Instant,
    wrong: u32,
}

struct Shared {
    name: String,
    os: Os,
    library: PathBuf,
    relay: AtomicBool,
    tls: Arc<ServerConfig>,
    devices: Devices,
    enabled: AtomicBool,
    pairing: Mutex<Option<PairingMode>>,
    busy: AtomicBool,
    connections: AtomicUsize,
    next_id: AtomicU64,
    answers: Mutex<HashMap<u64, Sender<(bool, bool)>>>,
    relays: Mutex<HashMap<u64, Sender<RelayUpdate>>>,
    cancels: Mutex<HashSet<u64>>,
    known: Mutex<Vec<KnownTrack>>,
    events: Mutex<Sender<HostEvent>>,
    stopped: AtomicBool,
}

impl Shared {
    fn emit(&self, event: HostEvent) {
        let _ = self.events.lock().unwrap().send(event);
    }

    fn cancelled(&self, id: u64) -> bool {
        self.stopped.load(Ordering::Relaxed) || self.cancels.lock().unwrap().contains(&id)
    }

    fn open_pairing(&self) -> String {
        let code = pairing::new_code();
        *self.pairing.lock().unwrap() = Some(PairingMode {
            code: code.clone(),
            until: Instant::now() + PAIRING_WINDOW,
            wrong: 0,
        });
        code
    }

    fn pairing_open(&self) -> bool {
        let mut pairing = self.pairing.lock().unwrap();
        match pairing.as_ref() {
            Some(mode) if mode.until > Instant::now() => true,
            Some(_) => {
                *pairing = None;
                drop(pairing);
                self.emit(HostEvent::PairingClosed);
                false
            }
            None => false,
        }
    }
}

pub struct Host {
    shared: Arc<Shared>,
    events: Mutex<Receiver<HostEvent>>,
    port: u16,
    fingerprint: [u8; 32],
}

impl Host {
    /// Starts listening on a free port. Announce it with mDNS
    /// ([`super::SERVICE_TYPE`]) using [`Self::port`] and [`Self::short_id`].
    pub fn start(config: HostConfig) -> io::Result<Self> {
        let identity = Identity::load_or_create(&config.dir)?;
        let tls = crate::tls::mutual_server_config(&identity).map_err(io::Error::other)?;
        let socket = TcpListener::bind(("0.0.0.0", 0))?;
        socket.set_nonblocking(true)?;
        let port = socket.local_addr()?.port();
        let (events_in, events) = mpsc::channel();
        let shared = Arc::new(Shared {
            name: config.name,
            os: config.os,
            library: config.library,
            relay: AtomicBool::new(config.relay),
            tls,
            devices: Devices::new(&config.dir),
            enabled: AtomicBool::new(true),
            pairing: Mutex::new(None),
            busy: AtomicBool::new(false),
            connections: AtomicUsize::new(0),
            next_id: AtomicU64::new(1),
            answers: Mutex::new(HashMap::new()),
            relays: Mutex::new(HashMap::new()),
            cancels: Mutex::new(HashSet::new()),
            known: Mutex::new(Vec::new()),
            events: Mutex::new(events_in),
            stopped: AtomicBool::new(false),
        });
        let accepting = shared.clone();
        thread::Builder::new()
            .name("share-accept".into())
            .spawn(move || accept_loop(accepting, socket))?;
        Ok(Self {
            shared,
            events: Mutex::new(events),
            port,
            fingerprint: identity.fingerprint,
        })
    }

    pub fn port(&self) -> u16 {
        self.port
    }

    /// The `id` to announce.
    pub fn short_id(&self) -> String {
        identity::hex(&self.fingerprint[..8])
    }

    /// The next event, if any.
    pub fn poll_event(&self) -> Option<HostEvent> {
        // Also closes an expired pairing mode.
        self.shared.pairing_open();
        self.events.lock().unwrap().try_recv().ok()
    }

    /// Waits up to `timeout` for the next event.
    pub fn wait_event(&self, timeout: Duration) -> Option<HostEvent> {
        self.shared.pairing_open();
        self.events.lock().unwrap().recv_timeout(timeout).ok()
    }

    /// "Recevoir des morceaux": when off, every device is turned away.
    pub fn set_enabled(&self, on: bool) {
        self.shared.enabled.store(on, Ordering::Relaxed);
    }

    /// Whether this device downloads links for others (announce `relay`
    /// accordingly), e.g. once yt-dlp is found.
    pub fn set_relay(&self, on: bool) {
        self.shared.relay.store(on, Ordering::Relaxed);
    }

    pub fn is_enabled(&self) -> bool {
        self.shared.enabled.load(Ordering::Relaxed)
    }

    /// Opens pairing mode for [`PAIRING_WINDOW`] and returns its code
    /// (a new one each time). Announce `pair=1` meanwhile.
    pub fn open_pairing(&self) -> String {
        self.shared.open_pairing()
    }

    pub fn close_pairing(&self) {
        *self.shared.pairing.lock().unwrap() = None;
    }

    /// The code to show and the time left, while pairing mode is open
    /// (the code changes after 3 wrong ones).
    pub fn pairing(&self) -> Option<(String, Duration)> {
        if !self.shared.pairing_open() {
            return None;
        }
        let pairing = self.shared.pairing.lock().unwrap();
        pairing.as_ref().map(|m| {
            (
                m.code.clone(),
                m.until.saturating_duration_since(Instant::now()),
            )
        })
    }

    pub fn devices(&self) -> Vec<Device> {
        self.shared.devices.list()
    }

    pub fn set_auto_accept(&self, id: &str, on: bool) -> io::Result<bool> {
        self.shared.devices.set_auto_accept(id, on)
    }

    pub fn forget(&self, id: &str) -> io::Result<()> {
        self.shared.devices.forget(id)
    }

    /// The tracks already in the library, to skip those sent again under
    /// another file name.
    pub fn set_known(&self, tracks: Vec<KnownTrack>) {
        *self.shared.known.lock().unwrap() = tracks;
    }

    /// Answers the prompt of an offer or a relay. `always` also marks the
    /// device "accept automatically" (only with `accept`).
    pub fn answer(&self, id: u64, accept: bool, always: bool) {
        if let Some(answer) = self.shared.answers.lock().unwrap().remove(&id) {
            let _ = answer.send((accept, always));
        }
    }

    /// Stops a transfer or a relay; the partial file is deleted.
    pub fn cancel(&self, id: u64) {
        self.shared.cancels.lock().unwrap().insert(id);
        self.answer(id, false, false);
        self.relay_done(id, Err("annulé".into()));
    }

    pub fn relay_progress(&self, id: u64, percent: u8) {
        if let Some(relay) = self.shared.relays.lock().unwrap().get(&id) {
            let _ = relay.send(RelayUpdate::Percent(percent.min(100)));
        }
    }

    /// The relayed download is over: the track to send back, or why not.
    pub fn relay_done(&self, id: u64, result: Result<Track, String>) {
        if let Some(relay) = self.shared.relays.lock().unwrap().remove(&id) {
            let _ = relay.send(RelayUpdate::Done(result));
        }
    }

    pub fn stop(&self) {
        self.shared.stopped.store(true, Ordering::Relaxed);
        self.shared.answers.lock().unwrap().clear();
        self.shared.relays.lock().unwrap().clear();
    }
}

impl Drop for Host {
    fn drop(&mut self) {
        self.stop();
    }
}

fn accept_loop(shared: Arc<Shared>, socket: TcpListener) {
    while !shared.stopped.load(Ordering::Relaxed) {
        match socket.accept() {
            Ok((stream, _)) => {
                if shared.connections.fetch_add(1, Ordering::Relaxed) >= MAX_CONNECTIONS {
                    shared.connections.fetch_sub(1, Ordering::Relaxed);
                    continue;
                }
                let shared = shared.clone();
                let spawned = thread::Builder::new().name("share-conn".into()).spawn({
                    let shared = shared.clone();
                    move || {
                        let _ = serve(&shared, stream);
                        shared.connections.fetch_sub(1, Ordering::Relaxed);
                    }
                });
                if spawned.is_err() {
                    shared.connections.fetch_sub(1, Ordering::Relaxed);
                }
            }
            Err(_) => thread::sleep(Duration::from_millis(100)),
        }
    }
}

type Tls = StreamOwned<ServerConnection, TcpStream>;

fn reject(tls: &mut Tls, why: Reject) -> io::Result<()> {
    wire::write(tls, &Message::Rejected(why))?;
    tls.conn.send_close_notify();
    tls.flush()
}

fn serve(shared: &Shared, stream: TcpStream) -> io::Result<()> {
    stream.set_nonblocking(false)?;
    stream.set_nodelay(true)?;
    stream.set_read_timeout(Some(HANDSHAKE_TIMEOUT))?;
    stream.set_write_timeout(Some(HANDSHAKE_TIMEOUT))?;
    let conn = ServerConnection::new(shared.tls.clone()).map_err(io::Error::other)?;
    let mut tls = StreamOwned::new(conn, stream);
    while tls.conn.is_handshaking() {
        tls.conn.complete_io(&mut tls.sock)?;
    }
    let Some(fingerprint) = tls
        .conn
        .peer_certificates()
        .and_then(|certs| certs.first())
        .map(|cert| identity::fingerprint(cert))
    else {
        return reject(&mut tls, Reject::Protocol);
    };

    let Message::Hello {
        protocol,
        name,
        os,
        intent,
        knows_you,
    } = wire::read(&mut tls)?
    else {
        return reject(&mut tls, Reject::Protocol);
    };
    if protocol != SHARE_PROTOCOL {
        return reject(&mut tls, Reject::Protocol);
    }
    if !shared.enabled.load(Ordering::Relaxed)
        || (intent == Intent::Relay && !shared.relay.load(Ordering::Relaxed))
    {
        return reject(&mut tls, Reject::Disabled);
    }

    let device = match shared.devices.get(&fingerprint) {
        Some(_) if knows_you => shared.devices.remember(&fingerprint, &name, os)?,
        _ => {
            if shared.pairing_open() {
                if !pair(shared, &mut tls)? {
                    return Ok(());
                }
            } else {
                if intent != Intent::Pair {
                    return reject(&mut tls, Reject::NotPaired);
                }
                match pair_request(shared, &mut tls, &name, os)? {
                    Consent::Yes => {}
                    Consent::No => return reject(&mut tls, Reject::Declined),
                    Consent::Timeout => return reject(&mut tls, Reject::Timeout),
                    Consent::Gone => return Ok(()),
                }
            }
            let device = shared.devices.remember(&fingerprint, &name, os)?;
            *shared.pairing.lock().unwrap() = None;
            shared.emit(HostEvent::Paired(device.clone()));
            device
        }
    };
    wire::write(
        &mut tls,
        &Message::Welcome {
            name: shared.name.clone(),
            os: shared.os,
        },
    )?;
    tls.sock.set_read_timeout(Some(TRANSFER_TIMEOUT))?;
    tls.sock.set_write_timeout(Some(TRANSFER_TIMEOUT))?;

    let first = match wire::read(&mut tls) {
        Ok(message) => message,
        // Only pairing was wanted, or the sender gave up.
        Err(_) => return Ok(()),
    };
    if shared
        .busy
        .compare_exchange(false, true, Ordering::AcqRel, Ordering::Relaxed)
        .is_err()
    {
        return reject(&mut tls, Reject::Busy);
    }
    let id = shared.next_id.fetch_add(1, Ordering::Relaxed);
    let result = match (intent, first) {
        (Intent::Send, Message::Offer { playlist, items }) => {
            receive(shared, &mut tls, id, device, playlist, items)
        }
        (Intent::Relay, Message::RelayRequest { url }) => relay(shared, &mut tls, id, device, url),
        _ => reject(&mut tls, Reject::Protocol),
    };
    shared.cancels.lock().unwrap().remove(&id);
    shared.answers.lock().unwrap().remove(&id);
    shared.relays.lock().unwrap().remove(&id);
    shared.busy.store(false, Ordering::Release);
    tls.conn.send_close_notify();
    let _ = tls.flush();
    result
}

/// The code exchange; true once both sides proved they have the same code.
fn pair(shared: &Shared, tls: &mut Tls) -> io::Result<bool> {
    wire::write(tls, &Message::NeedCode)?;
    tls.sock.set_read_timeout(Some(CODE_TIMEOUT))?;
    let Ok(Message::Pair(theirs)) = wire::read(tls) else {
        return Ok(false);
    };
    tls.sock.set_read_timeout(Some(HANDSHAKE_TIMEOUT))?;
    let Some(code) = shared
        .pairing
        .lock()
        .unwrap()
        .as_ref()
        .filter(|m| m.until > Instant::now())
        .map(|m| m.code.clone())
    else {
        // Pairing mode closed while the code was typed.
        reject(tls, Reject::NotPaired)?;
        return Ok(false);
    };
    let (exchange, ours) = pairing::start(&code);
    let Some(key) = exchange.finish(&theirs) else {
        reject(tls, Reject::Protocol)?;
        return Ok(false);
    };
    let exported = tls
        .conn
        .export_keying_material([0u8; 32], pairing::EXPORTER_LABEL, None)
        .map_err(io::Error::other)?;
    wire::write(
        tls,
        &Message::PairReply {
            spake: ours,
            confirm: pairing::confirm(&key, &exported, pairing::BROADCASTER),
        },
    )?;
    let expected = pairing::confirm(&key, &exported, pairing::LISTENER);
    let proven = matches!(wire::read(tls), Ok(Message::Confirm(theirs)) if pairing::same(&theirs, &expected));
    if proven {
        return Ok(true);
    }
    let why = {
        let mut pairing = shared.pairing.lock().unwrap();
        match pairing.as_mut() {
            Some(mode) => {
                mode.wrong += 1;
                if mode.wrong >= WRONG_CODES {
                    mode.wrong = 0;
                    mode.code = pairing::new_code();
                    Reject::CodeChanged
                } else {
                    Reject::WrongCode
                }
            }
            None => Reject::NotPaired,
        }
    };
    thread::sleep(Duration::from_secs(1));
    let _ = reject(tls, why);
    Ok(false)
}

enum Consent {
    Yes,
    No,
    Timeout,
    /// The other side left or cancelled.
    Gone,
}

/// Where [`Host::answer`] will send the owner's answer: registered before
/// the prompt is shown, so a quick answer isn't lost.
fn expect_answer(shared: &Shared, id: u64) -> Receiver<(bool, bool)> {
    let (answer_in, answer) = mpsc::channel();
    shared.answers.lock().unwrap().insert(id, answer_in);
    answer
}

/// Waits for the owner's answer; `alive` is called every half second and
/// returns false once the other side is gone.
/// Pairing by request, without typing a code: both sides show the same
/// 6-digit code (commit, nonce, reveal, then derived from the TLS session),
/// and both owners confirm. `Yes` once both did.
fn pair_request(shared: &Shared, tls: &mut Tls, name: &str, os: Os) -> io::Result<Consent> {
    if shared
        .busy
        .compare_exchange(false, true, Ordering::AcqRel, Ordering::Relaxed)
        .is_err()
    {
        reject(tls, Reject::Busy)?;
        return Ok(Consent::Gone);
    }
    let result = compare_codes(shared, tls, name, os);
    shared.busy.store(false, Ordering::Release);
    result
}

fn compare_codes(shared: &Shared, tls: &mut Tls, name: &str, os: Os) -> io::Result<Consent> {
    let ours = pairing::random::<32>();
    wire::write(tls, &Message::PairCommit(super::sha256(&ours)))?;
    let Message::PairNonce(theirs) = wire::read(tls)? else {
        reject(tls, Reject::Protocol)?;
        return Ok(Consent::Gone);
    };
    wire::write(tls, &Message::PairReveal(ours))?;
    let exported: [u8; 32] = tls
        .conn
        .export_keying_material([0u8; 32], pairing::EXPORTER_LABEL, None)
        .map_err(io::Error::other)?;
    let code = super::comparison_code(&exported, &theirs, &ours);

    let id = shared.next_id.fetch_add(1, Ordering::Relaxed);
    let answer = expect_answer(shared, id);
    shared.emit(HostEvent::PairRequest {
        id,
        name: name.to_string(),
        os,
        code,
    });
    tls.sock.set_read_timeout(Some(HANDSHAKE_TIMEOUT))?;
    let deadline = Instant::now() + CONSENT_TIMEOUT;
    let (mut owner, mut other) = (false, false);
    let result = loop {
        if owner && other {
            break Consent::Yes;
        }
        if !owner {
            match answer.recv_timeout(Duration::from_millis(300)) {
                Ok((true, _)) => {
                    owner = true;
                    continue;
                }
                Ok((false, _)) | Err(RecvTimeoutError::Disconnected) => break Consent::No,
                Err(RecvTimeoutError::Timeout) => {}
            }
        } else {
            thread::sleep(Duration::from_millis(100));
        }
        if shared.stopped.load(Ordering::Relaxed) {
            break Consent::No;
        }
        if Instant::now() >= deadline {
            break Consent::Timeout;
        }
        if !other && !still_there(&tls.sock) {
            // Something came in: the other owner confirmed, or left.
            match wire::read(tls) {
                Ok(Message::PairOk) => other = true,
                _ => break Consent::Gone,
            }
        }
    };
    shared.answers.lock().unwrap().remove(&id);
    if matches!(result, Consent::Timeout | Consent::Gone) {
        shared.emit(HostEvent::PromptClosed { id });
    }
    Ok(result)
}

fn consent(
    shared: &Shared,
    id: u64,
    device: Option<&Device>,
    answer: Receiver<(bool, bool)>,
    alive: &mut dyn FnMut() -> bool,
) -> Consent {
    let deadline = Instant::now() + CONSENT_TIMEOUT;
    let result = loop {
        match answer.recv_timeout(Duration::from_millis(500)) {
            Ok((true, always)) => {
                if let (true, Some(device)) = (always, device) {
                    let _ = shared.devices.set_auto_accept(&device.id, true);
                }
                break Consent::Yes;
            }
            Ok((false, _)) => break Consent::No,
            Err(RecvTimeoutError::Disconnected) => break Consent::No,
            Err(RecvTimeoutError::Timeout) => {
                if shared.stopped.load(Ordering::Relaxed) {
                    break Consent::No;
                }
                if Instant::now() >= deadline {
                    break Consent::Timeout;
                }
                if !alive() {
                    break Consent::Gone;
                }
            }
        }
    };
    shared.answers.lock().unwrap().remove(&id);
    if matches!(result, Consent::Timeout | Consent::Gone) {
        shared.emit(HostEvent::PromptClosed { id });
    }
    result
}

/// True while the socket is open and nothing came in (the sender only
/// waits during the prompt: anything it sends is a cancel).
fn still_there(sock: &TcpStream) -> bool {
    if sock.set_nonblocking(true).is_err() {
        return false;
    }
    let mut byte = [0u8; 1];
    let there = matches!(sock.peek(&mut byte), Err(ref e) if e.kind() == io::ErrorKind::WouldBlock);
    let _ = sock.set_nonblocking(false);
    there
}

fn receive(
    shared: &Shared,
    tls: &mut Tls,
    id: u64,
    device: Device,
    playlist: Option<String>,
    items: Vec<Item>,
) -> io::Result<()> {
    if items.is_empty() || items.len() > MAX_ITEMS || items.iter().any(|i| i.size > MAX_FILE) {
        return reject(tls, Reject::Protocol);
    }
    let playlist = playlist
        .map(|p| {
            p.chars()
                .filter(|c| !c.is_control())
                .take(100)
                .collect::<String>()
        })
        .filter(|p| !p.trim().is_empty());
    let have: Vec<Option<PathBuf>> = {
        let known = shared.known.lock().unwrap();
        items
            .iter()
            .map(|item| files::already_have(&shared.library, item, &known))
            .collect()
    };
    let want: Vec<bool> = have.iter().map(Option::is_none).collect();
    let offer = Offer {
        id,
        from: device.clone(),
        playlist: playlist.clone(),
        bytes: items
            .iter()
            .zip(&want)
            .filter(|(_, w)| **w)
            .map(|(i, _)| i.size)
            .sum(),
        have: have.iter().map(Option::is_some).collect(),
        items: items.clone(),
        // Nothing to receive: no reason to ask.
        needs_answer: !device.auto_accept && want.iter().any(|w| *w),
    };
    let ask = offer.needs_answer;
    let answer = expect_answer(shared, id);
    shared.emit(HostEvent::Offer(offer));
    let decision = if !ask {
        Decision::Accepted
    } else {
        let sock = tls.sock.try_clone()?;
        match consent(shared, id, Some(&device), answer, &mut || {
            still_there(&sock)
        }) {
            Consent::Yes => Decision::Accepted,
            Consent::No => Decision::Declined,
            Consent::Timeout => Decision::Timeout,
            Consent::Gone => return Ok(()),
        }
    };
    wire::write(
        tls,
        &Message::Answer {
            decision,
            want: want.clone(),
        },
    )?;
    if decision != Decision::Accepted {
        return Ok(());
    }
    let result = files::receive_files(
        tls,
        &shared.library,
        &items,
        &want,
        &have,
        &mut |progress| {
            shared.emit(HostEvent::Progress {
                id,
                progress: progress.clone(),
            })
        },
        &mut |index, path| {
            shared.emit(HostEvent::Received {
                id,
                index,
                path: path.to_path_buf(),
            })
        },
        &|| shared.cancelled(id),
    );
    let (report, error, error_kind) = match result {
        Ok(report) => {
            let kind = report.cancelled.then(|| Error::Cancelled.kind());
            (report, kind.map(|_| Error::Cancelled.to_string()), kind)
        }
        Err(err) => (
            Report {
                paths: have,
                ..Report::default()
            },
            Some(err.to_string()),
            Some(err.kind()),
        ),
    };
    shared.emit(HostEvent::Finished {
        id,
        from: device,
        playlist,
        report,
        error,
        error_kind,
    });
    Ok(())
}

fn relay(shared: &Shared, tls: &mut Tls, id: u64, device: Device, url: String) -> io::Result<()> {
    let url: String = url.chars().filter(|c| !c.is_control()).take(2048).collect();
    if !(url.starts_with("https://") || url.starts_with("http://")) {
        return reject(tls, Reject::Protocol);
    }
    let answer = expect_answer(shared, id);
    shared.emit(HostEvent::Relay(RelayAsk {
        id,
        from: device.clone(),
        url: url.clone(),
        needs_answer: !device.auto_accept,
    }));
    if !device.auto_accept {
        wire::write(tls, &Message::RelayStatus(RelayState::Waiting))?;
        let mut last = Instant::now();
        let answer = consent(shared, id, Some(&device), answer, &mut || {
            // Writing is how a departure shows here.
            if last.elapsed() < RELAY_KEEPALIVE {
                return true;
            }
            last = Instant::now();
            wire::write(&mut *tls, &Message::RelayStatus(RelayState::Waiting)).is_ok()
        });
        let state = match answer {
            Consent::Yes => None,
            Consent::No => Some(RelayState::Declined),
            Consent::Timeout => Some(RelayState::Timeout),
            Consent::Gone => return Ok(()),
        };
        if let Some(state) = state {
            return wire::write(tls, &Message::RelayStatus(state));
        }
    }

    let (updates_in, updates) = mpsc::channel();
    shared.relays.lock().unwrap().insert(id, updates_in);
    shared.emit(HostEvent::RelayDownload {
        id,
        url: url.clone(),
    });
    let finish = |error: Option<(&'static str, String)>| {
        let (error_kind, error) = error.unzip();
        shared.emit(HostEvent::RelayFinished {
            id,
            error,
            error_kind,
        })
    };
    let deadline = Instant::now() + RELAY_LIMIT;
    let mut percent = 0u8;
    let track = loop {
        match updates.recv_timeout(RELAY_KEEPALIVE) {
            Ok(RelayUpdate::Percent(p)) => percent = p,
            Ok(RelayUpdate::Done(Ok(track))) => break track,
            Ok(RelayUpdate::Done(Err(message))) => {
                let _ = wire::write(
                    tls,
                    &Message::RelayStatus(RelayState::Failed {
                        message: message.clone(),
                    }),
                );
                finish(Some(("failed", message)));
                return Ok(());
            }
            Err(RecvTimeoutError::Timeout) if Instant::now() < deadline => {}
            Err(_) => {
                let message = "téléchargement interrompu".to_string();
                let _ = wire::write(
                    tls,
                    &Message::RelayStatus(RelayState::Failed {
                        message: message.clone(),
                    }),
                );
                finish(Some(("failed", message)));
                return Ok(());
            }
        }
        if wire::write(
            tls,
            &Message::RelayStatus(RelayState::Downloading { percent }),
        )
        .is_err()
        {
            finish(Some(("io", "l'appareil s'est déconnecté".into())));
            return Ok(());
        }
    };

    let sent = (|| -> Result<Report, Error> {
        let item = track.item()?;
        wire::write(tls, &Message::RelayStatus(RelayState::Ready))?;
        wire::write(
            tls,
            &Message::Offer {
                playlist: None,
                items: vec![item.clone()],
            },
        )?;
        files::send_files(
            tls,
            std::slice::from_ref(&track),
            &[item],
            &mut |progress| {
                shared.emit(HostEvent::Progress {
                    id,
                    progress: progress.clone(),
                })
            },
            &|| shared.cancelled(id),
        )
    })();
    finish(match sent {
        Ok(report) if report.cancelled => {
            Some((Error::Cancelled.kind(), Error::Cancelled.to_string()))
        }
        Ok(report) if report.sent == 0 && report.already == 0 => {
            Some(("io", "le fichier n'a pas pu être enregistré".into()))
        }
        Ok(_) => None,
        Err(err) => Some((err.kind(), err.to_string())),
    });
    Ok(())
}
