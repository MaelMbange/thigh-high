//! JNI functions for sharing tracks between paired devices
//! (`io.github.maelmbange.thighhigh.share.ShareNative`), wrapping
//! `thigh_high_cast::share` (see docs/share.md).
//!
//! Handles are boxed Rust objects passed to Kotlin as `long`; Kotlin frees
//! each one once, after its last use (see ShareController.kt). Events and
//! lists cross as text: tab-separated fields, one record per line (tabs and
//! line breaks inside names are replaced by spaces).

use std::collections::HashMap;
use std::net::{IpAddr, SocketAddr};
use std::path::PathBuf;
use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

use jni::JNIEnv;
use jni::objects::{JByteArray, JClass, JObjectArray, JString};
use jni::sys::{JNI_FALSE, JNI_TRUE, jboolean, jbyteArray, jint, jlong, jstring};
use thigh_high_cast::share::{
    self, Comparison, Connected, Device, Host, HostConfig, HostEvent, Intent, Item, KnownTrack,
    Link, Os, Pending, Progress, Report, Track,
};

fn throw(env: &mut JNIEnv, message: impl AsRef<str>) {
    let _ = env.throw_new("java/lang/RuntimeException", message.as_ref());
}

fn string(env: &mut JNIEnv, value: &JString) -> Result<String, String> {
    Ok(env.get_string(value).map_err(|e| e.to_string())?.into())
}

fn optional_string(env: &mut JNIEnv, value: &JString) -> Result<Option<String>, String> {
    if value.is_null() {
        Ok(None)
    } else {
        string(env, value).map(Some)
    }
}

fn new_string(env: &mut JNIEnv, value: &str) -> jstring {
    env.new_string(value)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn new_bytes(env: &mut JNIEnv, value: Option<&[u8]>) -> jbyteArray {
    match value {
        Some(bytes) => env
            .byte_array_from_slice(bytes)
            .map(|a| a.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        None => std::ptr::null_mut(),
    }
}

/// A field of a text record: no tab or line break inside.
fn field(value: &str) -> String {
    value.replace(['\t', '\n', '\r'], " ")
}

fn flag(on: bool) -> &'static str {
    if on { "1" } else { "0" }
}

fn device_fields(device: &Device) -> String {
    format!(
        "{}\t{}\t{}\t{}",
        device.id,
        device.os.as_str(),
        flag(device.auto_accept),
        field(&device.name)
    )
}

// ------------------------------------------------------------------ Host

/// The receiver, plus the offers seen, to hand out their covers.
struct Receiver {
    host: Host,
    offers: Mutex<HashMap<u64, Vec<Item>>>,
}

/// # Safety
/// `handle` must come from `hostStart` and not be freed yet.
unsafe fn receiver<'a>(handle: jlong) -> &'a Receiver {
    unsafe { &*(handle as *const Receiver) }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostStart<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    dir: JString<'l>,
    name: JString<'l>,
    library: JString<'l>,
    relay: jboolean,
) -> jlong {
    let result = (|| -> Result<Host, String> {
        let dir = PathBuf::from(string(&mut env, &dir)?);
        let name = string(&mut env, &name)?;
        let library = PathBuf::from(string(&mut env, &library)?);
        Host::start(HostConfig {
            dir,
            name,
            os: Os::Android,
            library,
            relay: relay == JNI_TRUE,
        })
        .map_err(|e| e.to_string())
    })();
    match result {
        Ok(host) => Box::into_raw(Box::new(Receiver {
            host,
            offers: Mutex::new(HashMap::new()),
        })) as jlong,
        Err(message) => {
            throw(&mut env, message);
            0
        }
    }
}

/// Stops receiving and frees the handle.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostStop(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        // Safety: Kotlin stops the host once, after its last use.
        let receiver = unsafe { Box::from_raw(handle as *mut Receiver) };
        receiver.host.stop();
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostPort(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    unsafe { receiver(handle) }.host.port() as jint
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostId<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jstring {
    let id = unsafe { receiver(handle) }.host.short_id();
    new_string(&mut env, &id)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostSetEnabled(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    on: jboolean,
) {
    unsafe { receiver(handle) }.host.set_enabled(on == JNI_TRUE);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostOpenPairing<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jstring {
    let code = unsafe { receiver(handle) }.host.open_pairing();
    new_string(&mut env, &code)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostClosePairing(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    unsafe { receiver(handle) }.host.close_pairing();
}

/// While pairing mode is open: the code, a tab, the seconds left. Null otherwise.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostPairing<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jstring {
    match unsafe { receiver(handle) }.host.pairing() {
        Some((code, left)) => new_string(&mut env, &format!("{code}\t{}", left.as_secs())),
        None => std::ptr::null_mut(),
    }
}

/// Paired devices, one per line: id (64 hex digits), os, auto-accept (0/1), name.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostDevices<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jstring {
    let lines: Vec<String> = unsafe { receiver(handle) }
        .host
        .devices()
        .iter()
        .map(device_fields)
        .collect();
    new_string(&mut env, &lines.join("\n"))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostSetAutoAccept<
    'l,
>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    id: JString<'l>,
    on: jboolean,
) {
    let result = string(&mut env, &id).and_then(|id| {
        unsafe { receiver(handle) }
            .host
            .set_auto_accept(&id, on == JNI_TRUE)
            .map(|_| ())
            .map_err(|e| e.to_string())
    });
    if let Err(err) = result {
        throw(&mut env, err);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostForget<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    id: JString<'l>,
) {
    let result = string(&mut env, &id).and_then(|id| {
        unsafe { receiver(handle) }
            .host
            .forget(&id)
            .map_err(|e| e.to_string())
    });
    if let Err(err) = result {
        throw(&mut env, err);
    }
}

/// The library, to skip tracks it already has: one per line, path,
/// duration (ms), title, artist.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostSetKnown<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    lines: JString<'l>,
) {
    let Ok(lines) = string(&mut env, &lines) else {
        return;
    };
    let known = lines
        .lines()
        .filter_map(|line| {
            let mut f = line.split('\t');
            Some(KnownTrack {
                path: PathBuf::from(f.next()?),
                duration_ms: f.next()?.parse().unwrap_or(0),
                title: f.next()?.to_string(),
                artist: f.next().unwrap_or("").to_string(),
            })
        })
        .collect();
    unsafe { receiver(handle) }.host.set_known(known);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostAnswer(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    id: jlong,
    accept: jboolean,
    always: jboolean,
) {
    unsafe { receiver(handle) }
        .host
        .answer(id as u64, accept == JNI_TRUE, always == JNI_TRUE);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostCancel(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    id: jlong,
) {
    unsafe { receiver(handle) }.host.cancel(id as u64);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostRelayProgress(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    id: jlong,
    percent: jint,
) {
    unsafe { receiver(handle) }
        .host
        .relay_progress(id as u64, percent.clamp(0, 100) as u8);
}

/// The relayed download is in the library at `path`: send it back.
#[unsafe(no_mangle)]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostRelayDone<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    id: jlong,
    path: JString<'l>,
    title: JString<'l>,
    artist: JString<'l>,
    album: JString<'l>,
    duration_ms: jlong,
    cover: JByteArray<'l>,
) {
    let result = (|| -> Result<Track, String> {
        Ok(Track {
            path: PathBuf::from(string(&mut env, &path)?),
            title: string(&mut env, &title)?,
            artist: optional_string(&mut env, &artist)?.unwrap_or_default(),
            album: optional_string(&mut env, &album)?.unwrap_or_default(),
            duration_ms: duration_ms.max(0) as u64,
            cover: if cover.is_null() {
                None
            } else {
                Some(env.convert_byte_array(&cover).map_err(|e| e.to_string())?)
            },
        })
    })();
    let host = &unsafe { receiver(handle) }.host;
    host.relay_done(id as u64, result);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostRelayFailed<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    id: jlong,
    message: JString<'l>,
) {
    let message = string(&mut env, &message).unwrap_or_default();
    unsafe { receiver(handle) }
        .host
        .relay_done(id as u64, Err(message));
}

/// The cover sent with track `index` of offer `id`, if any.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostOfferCover<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    id: jlong,
    index: jint,
) -> jbyteArray {
    let offers = unsafe { receiver(handle) }.offers.lock().unwrap();
    let cover = offers
        .get(&(id as u64))
        .and_then(|items| items.get(index as usize))
        .and_then(|item| item.cover.clone());
    drop(offers);
    new_bytes(&mut env, cover.as_deref())
}

fn report_fields(report: &Report) -> String {
    format!(
        "{}\t{}\t{}\t{}",
        report.sent,
        report.already,
        report.failed,
        flag(report.cancelled)
    )
}

fn progress_fields(progress: &Progress) -> String {
    format!(
        "{}\t{}\t{}\t{}\t{}\t{}",
        progress.index,
        progress.files_done,
        progress.files,
        progress.bytes_done,
        progress.bytes,
        field(&progress.title)
    )
}

/// One event as text: its kind and fields on the first line, then lines
/// for each track where it has some.
///
/// - `paired` device · `pairing_closed`
/// - `offer` id needs_answer bytes playlist? device, then per track:
///   have size duration title artist album file_name
/// - `prompt_closed` id
/// - `progress` id index files_done files bytes_done bytes title
/// - `received` id index path
/// - `finished` id sent already failed cancelled error? playlist? device
///   (an error is "kind|message"),
///   then the path of each track ("" when it failed)
/// - `relay` id needs_answer url device · `relay_download` id url
/// - `relay_finished` id error?
///
/// An optional field is "" when absent, after a 0/1 telling whether it is set.
fn event_text(receiver: &Receiver, event: HostEvent) -> String {
    fn optional(value: &Option<String>) -> String {
        match value {
            Some(v) => format!("1\t{}", field(v)),
            None => "0\t".to_string(),
        }
    }
    match event {
        HostEvent::Paired(device) => format!("paired\t{}", device_fields(&device)),
        HostEvent::PairingClosed => "pairing_closed".into(),
        HostEvent::PairRequest { id, name, os, code } => format!(
            "pair_request\t{id}\t{}\t{}\t{}",
            os.as_str(),
            field(&code),
            field(&name)
        ),
        HostEvent::Offer(offer) => {
            let mut out = format!(
                "offer\t{}\t{}\t{}\t{}\t{}",
                offer.id,
                flag(offer.needs_answer),
                offer.bytes,
                optional(&offer.playlist),
                device_fields(&offer.from)
            );
            for (i, item) in offer.items.iter().enumerate() {
                out.push_str(&format!(
                    "\n{}\t{}\t{}\t{}\t{}\t{}\t{}",
                    flag(offer.have.get(i).copied().unwrap_or(false)),
                    item.size,
                    item.duration_ms,
                    field(&item.title),
                    field(&item.artist),
                    field(&item.album),
                    field(&item.file_name)
                ));
            }
            receiver
                .offers
                .lock()
                .unwrap()
                .insert(offer.id, offer.items);
            out
        }
        HostEvent::PromptClosed { id } => format!("prompt_closed\t{id}"),
        HostEvent::Progress { id, progress } => {
            format!("progress\t{id}\t{}", progress_fields(&progress))
        }
        HostEvent::Received { id, index, path } => {
            format!(
                "received\t{id}\t{index}\t{}",
                field(&path.to_string_lossy())
            )
        }
        HostEvent::Finished {
            id,
            from,
            playlist,
            report,
            error,
            error_kind,
        } => {
            let error = error.map(|e| format!("{}|{e}", error_kind.unwrap_or("io")));
            receiver.offers.lock().unwrap().remove(&id);
            let mut out = format!(
                "finished\t{id}\t{}\t{}\t{}\t{}",
                report_fields(&report),
                optional(&error),
                optional(&playlist),
                device_fields(&from)
            );
            for path in &report.paths {
                out.push('\n');
                if let Some(path) = path {
                    out.push_str(&field(&path.to_string_lossy()));
                }
            }
            out
        }
        HostEvent::Relay(ask) => format!(
            "relay\t{}\t{}\t{}\t{}",
            ask.id,
            flag(ask.needs_answer),
            field(&ask.url),
            device_fields(&ask.from)
        ),
        HostEvent::RelayDownload { id, url } => format!("relay_download\t{id}\t{}", field(&url)),
        HostEvent::RelayFinished {
            id,
            error,
            error_kind,
        } => {
            let error = error.map(|e| format!("{}|{e}", error_kind.unwrap_or("io")));
            format!("relay_finished\t{id}\t{}", optional(&error))
        }
    }
}

/// Waits up to `timeout_ms` for the next event (see [`event_text`]); null if none.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_hostWaitEvent<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    timeout_ms: jlong,
) -> jstring {
    let receiver = unsafe { receiver(handle) };
    match receiver
        .host
        .wait_event(Duration::from_millis(timeout_ms.max(0) as u64))
    {
        Some(event) => {
            let text = event_text(receiver, event);
            new_string(&mut env, &text)
        }
        None => std::ptr::null_mut(),
    }
}

// ---------------------------------------------------------------- Sender

enum Stage {
    Ready(Link),
    NeedsCode(Pending),
    /// Pairing by request: both screens show the same code.
    Compare(Comparison),
    /// Taken by the call running now (pairing or sending).
    Busy,
}

/// A connection to a device to send it tracks.
struct Outgoing {
    stage: Mutex<Stage>,
    /// Cuts the connection (the core's `Closer`).
    closer: Mutex<Option<Box<dyn Fn() + Send>>>,
    cancelled: AtomicBool,
    progress: Mutex<Option<Progress>>,
    peer: Mutex<String>,
}

/// # Safety
/// `handle` must come from `sendConnect` and not be freed yet.
unsafe fn outgoing<'a>(handle: jlong) -> &'a Outgoing {
    unsafe { &*(handle as *const Outgoing) }
}

/// The core's `Closer` type isn't nameable from here: keep it in a closure.
macro_rules! closer_of {
    ($closer:expr) => {
        $closer.map(|c| Box::new(move || c.close()) as Box<dyn Fn() + Send>)
    };
}

/// "kind|message", for the app to pick its own text by kind.
fn error_text(err: &share::Error) -> String {
    format!("{}|{err}", err.kind())
}

/// `hosts`: addresses, comma apart, tried in turn. Blocking. Throws
/// "kind|message" (kinds of `share::Error::kind`).
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendConnect<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    dir: JString<'l>,
    hosts: JString<'l>,
    port: jint,
    name: JString<'l>,
    intent: jint,
) -> jlong {
    let result = (|| -> Result<Connected, String> {
        let dir = PathBuf::from(string(&mut env, &dir)?);
        let hosts = string(&mut env, &hosts)?;
        let name = string(&mut env, &name)?;
        let addrs: Vec<SocketAddr> = hosts
            .split(',')
            .filter_map(|h| h.trim().parse::<IpAddr>().ok())
            .map(|ip| SocketAddr::new(ip, port as u16))
            .collect();
        let intent = match intent {
            1 => Intent::Relay,
            2 => Intent::Pair,
            _ => Intent::Send,
        };
        share::connect_any(&dir, &addrs, &name, Os::Android, intent)
            .map_err(|e| error_text(&e))
    })();
    match result {
        Ok(connected) => {
            let (stage, closer, peer) = match connected {
                Connected::Ready(link) => {
                    let closer = closer_of!(link.closer().ok());
                    let peer = link.peer().name.clone();
                    (Stage::Ready(link), closer, peer)
                }
                Connected::NeedsCode(pending) => {
                    let closer = closer_of!(pending.closer().ok());
                    (Stage::NeedsCode(pending), closer, String::new())
                }
                Connected::Compare(comparison) => {
                    let closer = closer_of!(comparison.closer().ok());
                    (Stage::Compare(comparison), closer, String::new())
                }
            };
            Box::into_raw(Box::new(Outgoing {
                stage: Mutex::new(stage),
                closer: Mutex::new(closer),
                cancelled: AtomicBool::new(false),
                progress: Mutex::new(None),
                peer: Mutex::new(peer),
            })) as jlong
        }
        Err(message) => {
            throw(&mut env, message);
            0
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendNeedsCode(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    match *unsafe { outgoing(handle) }.stage.lock().unwrap() {
        Stage::NeedsCode(_) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

/// 0 = paired (ready), 1 = a code to type, 2 = a code to compare
/// (pairing request), 3 = taken by a running call.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendStage(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    match *unsafe { outgoing(handle) }.stage.lock().unwrap() {
        Stage::Ready(_) => 0,
        Stage::NeedsCode(_) => 1,
        Stage::Compare(_) => 2,
        Stage::Busy => 3,
    }
}

/// The 6 digits to compare (pairing request), or null.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendCompareCode<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jstring {
    let code = match &*unsafe { outgoing(handle) }.stage.lock().unwrap() {
        Stage::Compare(comparison) => Some(comparison.code().to_string()),
        _ => None,
    };
    match code {
        Some(code) => new_string(&mut env, &code),
        None => std::ptr::null_mut(),
    }
}

/// Without blocking, while the code is shown: "kind|message" once the
/// other owner refused, let it time out or left, else null. Poll it every
/// few hundred ms.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendCompareEnded<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jstring {
    let ended = match &mut *unsafe { outgoing(handle) }.stage.lock().unwrap() {
        Stage::Compare(comparison) => comparison.ended().map(|e| error_text(&e)),
        _ => None,
    };
    match ended {
        Some(text) => new_string(&mut env, &text),
        None => std::ptr::null_mut(),
    }
}

/// This owner saw the same code on both screens: waits for the other
/// owner's answer (up to its prompt's 60 s). Blocking; stop it with
/// `sendClose`. Throws "kind|message" (`declined`, `timeout`…).
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendConfirm<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) {
    let out = unsafe { outgoing(handle) };
    let result = (|| -> Result<(), String> {
        let stage = std::mem::replace(&mut *out.stage.lock().unwrap(), Stage::Busy);
        let Stage::Compare(comparison) = stage else {
            return Err("protocol|not comparing a code".into());
        };
        let link = comparison.confirm().map_err(|e| error_text(&e))?;
        *out.closer.lock().unwrap() = closer_of!(link.closer().ok());
        *out.peer.lock().unwrap() = link.peer().name.clone();
        *out.stage.lock().unwrap() = Stage::Ready(link);
        Ok(())
    })();
    if let Err(message) = result {
        throw(&mut env, message);
    }
}

/// The other device's name, once connected (paired).
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendPeerName<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jstring {
    let name = unsafe { outgoing(handle) }.peer.lock().unwrap().clone();
    new_string(&mut env, &name)
}

/// Types the code shown on the other device. Blocking. On any error the
/// connection is spent: connect again. Throws "kind|message".
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendPair<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    code: JString<'l>,
) {
    let out = unsafe { outgoing(handle) };
    let result = (|| -> Result<(), String> {
        let code = string(&mut env, &code)?;
        let stage = std::mem::replace(&mut *out.stage.lock().unwrap(), Stage::Busy);
        let Stage::NeedsCode(pending) = stage else {
            return Err("protocol|not waiting for a code".into());
        };
        let link = pending.pair(&code).map_err(|e| error_text(&e))?;
        *out.closer.lock().unwrap() = closer_of!(link.closer().ok());
        *out.peer.lock().unwrap() = link.peer().name.clone();
        *out.stage.lock().unwrap() = Stage::Ready(link);
        Ok(())
    })();
    if let Err(message) = result {
        throw(&mut env, message);
    }
}

/// Offers the tracks and sends those the other device wants. Blocking,
/// the whole transfer long: follow it with `sendProgress`, stop it with
/// `sendClose`. `tracks`: one per line, path, duration (ms), title,
/// artist, album; `covers[i]`: track i's small JPEG or null. Returns
/// "sent already failed cancelled" (tab apart). Throws "kind|message".
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendTracks<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    playlist: JString<'l>,
    tracks: JString<'l>,
    covers: JObjectArray<'l>,
) -> jstring {
    let out = unsafe { outgoing(handle) };
    let result = (|| -> Result<Report, String> {
        let playlist = optional_string(&mut env, &playlist)?;
        let lines = string(&mut env, &tracks)?;
        let mut list = Vec::new();
        for (i, line) in lines.lines().enumerate() {
            let f: Vec<&str> = line.split('\t').collect();
            let cover = if covers.is_null() {
                None
            } else {
                let item = env
                    .get_object_array_element(&covers, i as i32)
                    .map_err(|e| e.to_string())?;
                if item.is_null() {
                    None
                } else {
                    let bytes = JByteArray::from(item);
                    Some(env.convert_byte_array(&bytes).map_err(|e| e.to_string())?)
                }
            };
            list.push(Track {
                path: PathBuf::from(f.first().copied().unwrap_or("")),
                duration_ms: f.get(1).and_then(|d| d.parse().ok()).unwrap_or(0),
                title: f.get(2).copied().unwrap_or("").to_string(),
                artist: f.get(3).copied().unwrap_or("").to_string(),
                album: f.get(4).copied().unwrap_or("").to_string(),
                cover,
            });
        }
        let stage = std::mem::replace(&mut *out.stage.lock().unwrap(), Stage::Busy);
        let Stage::Ready(link) = stage else {
            return Err("protocol|not connected".into());
        };
        if out.cancelled.load(Ordering::Relaxed) {
            return Err("cancelled|annulé".into());
        }
        link.send(
            playlist.as_deref(),
            &list,
            &mut |p| *out.progress.lock().unwrap() = Some(p.clone()),
            &|| out.cancelled.load(Ordering::Relaxed),
        )
        .map_err(|e| {
            // A connection cut by Annuler reads as a network error.
            if out.cancelled.load(Ordering::Relaxed) {
                "cancelled|annulé".to_string()
            } else {
                error_text(&e)
            }
        })
    })();
    match result {
        Ok(report) => new_string(&mut env, &report_fields(&report)),
        Err(message) => {
            throw(&mut env, message);
            std::ptr::null_mut()
        }
    }
}

/// Where the transfer stands (see `progress_fields`), null before the
/// other device accepted.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendProgress<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jstring {
    let progress = unsafe { outgoing(handle) }.progress.lock().unwrap().clone();
    match progress {
        Some(p) => new_string(&mut env, &progress_fields(&p)),
        None => std::ptr::null_mut(),
    }
}

/// Stops a pairing or a transfer, from any thread.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendClose(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    let out = unsafe { outgoing(handle) };
    out.cancelled.store(true, Ordering::Relaxed);
    if let Some(close) = out.closer.lock().unwrap().as_ref() {
        close();
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_sendFree(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        // Safety: Kotlin frees each connection once, after its last use.
        drop(unsafe { Box::from_raw(handle as *mut Outgoing) });
    }
}

/// `share::wire::SHARE_PROTOCOL`, announced as `v`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_maelmbange_thighhigh_share_ShareNative_protocol(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    share::wire::SHARE_PROTOCOL as jint
}
