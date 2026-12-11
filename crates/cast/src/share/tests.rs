//! A host and clients on this machine, end to end.

use std::fs;
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::thread;
use std::time::{Duration, Instant};

use super::*;

fn temp(name: &str) -> PathBuf {
    let dir = std::env::temp_dir().join(format!("th-share-{name}-{}", std::process::id()));
    let _ = fs::remove_dir_all(&dir);
    fs::create_dir_all(&dir).unwrap();
    dir
}

struct Setup {
    host: Arc<Host>,
    addr: SocketAddr,
    library: PathBuf,
    client_dir: PathBuf,
    music: PathBuf,
    root: PathBuf,
}

fn setup(name: &str, relay: bool) -> Setup {
    let root = temp(name);
    let library = root.join("host-library");
    let host = Host::start(HostConfig {
        dir: root.join("host"),
        name: "PC de test".into(),
        os: Os::Pc,
        library: library.clone(),
        relay,
    })
    .unwrap();
    let addr: SocketAddr = format!("127.0.0.1:{}", host.port()).parse().unwrap();
    let music = root.join("music");
    fs::create_dir_all(&music).unwrap();
    Setup {
        host: Arc::new(host),
        addr,
        library,
        client_dir: root.join("client"),
        music,
        root,
    }
}

impl Drop for Setup {
    fn drop(&mut self) {
        self.host.stop();
        let _ = fs::remove_dir_all(&self.root);
    }
}

fn track(dir: &Path, name: &str, len: usize) -> Track {
    let path = dir.join(name);
    let bytes: Vec<u8> = (0..len).map(|i| (i * 7 % 251) as u8).collect();
    fs::write(&path, bytes).unwrap();
    Track {
        path,
        title: name.trim_end_matches(".opus").into(),
        artist: "Artiste".into(),
        album: "Album".into(),
        duration_ms: 180_000,
        cover: Some(vec![0xff, 0xd8, 0xff]),
    }
}

fn connect(s: &Setup, intent: Intent) -> Result<Connected, Error> {
    super::connect(&s.client_dir, s.addr, "Pixel de test", Os::Android, intent)
}

/// Pairs the client with the host through pairing mode.
fn pair(s: &Setup) {
    let code = s.host.open_pairing();
    let Connected::NeedsCode(pending) = connect(s, Intent::Send).unwrap() else {
        panic!("a code should be asked");
    };
    let link = pending.pair(&code).unwrap();
    assert_eq!(link.peer().name, "PC de test");
    assert_eq!(link.peer().os, Os::Pc);
    link.close();
    assert!(matches!(
        s.host.wait_event(Duration::from_secs(5)),
        Some(HostEvent::Paired(d)) if d.name == "Pixel de test" && d.os == Os::Android
    ));
    assert!(
        s.host.pairing().is_none(),
        "pairing mode closes once paired"
    );
}

/// Answers every prompt with `accept` and collects the events until the
/// transfer is over.
fn answer_all(host: Arc<Host>, accept: bool) -> thread::JoinHandle<Vec<HostEvent>> {
    thread::spawn(move || {
        let mut seen = Vec::new();
        let deadline = Instant::now() + Duration::from_secs(20);
        while Instant::now() < deadline {
            let Some(event) = host.wait_event(Duration::from_millis(100)) else {
                continue;
            };
            match &event {
                HostEvent::Offer(offer) if offer.needs_answer => {
                    host.answer(offer.id, accept, false)
                }
                HostEvent::Relay(ask) if ask.needs_answer => host.answer(ask.id, accept, false),
                _ => {}
            }
            let over = matches!(
                event,
                HostEvent::Finished { .. }
                    | HostEvent::RelayFinished { .. }
                    | HostEvent::PromptClosed { .. }
            );
            seen.push(event);
            if over || (!accept && seen.len() == 1) {
                break;
            }
        }
        seen
    })
}

fn ready(s: &Setup, intent: Intent) -> Link {
    match connect(s, intent).unwrap() {
        Connected::Ready(link) => link,
        _ => panic!("paired devices need no code"),
    }
}

#[test]
fn unknown_devices_are_turned_away() {
    let s = setup("unknown", false);
    assert!(matches!(connect(&s, Intent::Send), Err(Error::NotPaired)));
    s.host.set_enabled(false);
    assert!(matches!(connect(&s, Intent::Send), Err(Error::Disabled)));
}

#[test]
fn pairs_once_then_sends_with_consent() {
    let s = setup("send", false);
    pair(&s);
    let tracks = [
        track(&s.music, "Un.opus", 1_300_000),
        track(&s.music, "Deux.opus", 10),
        track(&s.music, "Vide.opus", 0),
    ];

    let events = answer_all(s.host.clone(), true);
    let mut updates = 0;
    let report = ready(&s, Intent::Send)
        .send(Some("Été"), &tracks, &mut |_| updates += 1, &|| false)
        .unwrap();
    assert_eq!((report.sent, report.already, report.failed), (3, 0, 0));
    assert!(updates > 0);
    for t in &tracks {
        let name = t.path.file_name().unwrap();
        assert_eq!(
            fs::read(s.library.join(name)).unwrap(),
            fs::read(&t.path).unwrap()
        );
    }
    assert!(!s.library.join(".incoming").exists());
    let events = events.join().unwrap();
    let Some(HostEvent::Offer(offer)) = events.first() else {
        panic!("the offer comes first: {events:?}");
    };
    assert_eq!(offer.items.len(), 3);
    assert_eq!(offer.playlist.as_deref(), Some("Été"));
    assert_eq!(offer.bytes, 1_300_010);
    let Some(HostEvent::Finished {
        report,
        playlist,
        error,
        ..
    }) = events.last()
    else {
        panic!("the transfer ends: {events:?}");
    };
    assert_eq!(error, &None);
    assert_eq!(playlist.as_deref(), Some("Été"));
    assert_eq!(report.paths.iter().flatten().count(), 3);

    // Sent again: nothing to transfer, the playlist still gets them.
    let events = answer_all(s.host.clone(), true);
    let report = ready(&s, Intent::Send)
        .send(Some("Été"), &tracks, &mut |_| {}, &|| false)
        .unwrap();
    assert_eq!((report.sent, report.already), (0, 3));
    let events = events.join().unwrap();
    assert!(matches!(
        events.first(),
        Some(HostEvent::Offer(o)) if o.have == vec![true; 3] && !o.needs_answer
    ));
}

#[test]
fn declined_and_auto_accepted() {
    let s = setup("decline", false);
    pair(&s);
    let tracks = [track(&s.music, "Non.opus", 100)];
    let events = answer_all(s.host.clone(), false);
    let result = ready(&s, Intent::Send).send(None, &tracks, &mut |_| {}, &|| false);
    assert!(matches!(result, Err(Error::Declined)), "{result:?}");
    events.join().unwrap();
    assert!(!s.library.join("Non.opus").exists());

    let id = s.host.devices()[0].id.clone();
    s.host.set_auto_accept(&id, true).unwrap();
    let report = ready(&s, Intent::Send)
        .send(None, &tracks, &mut |_| {}, &|| false)
        .unwrap();
    assert_eq!(report.sent, 1);
    let offer = s.host.wait_event(Duration::from_secs(1));
    assert!(matches!(offer, Some(HostEvent::Offer(o)) if !o.needs_answer));
}

#[test]
fn prompt_closes_when_the_sender_leaves() {
    let s = setup("leave", false);
    pair(&s);
    let tracks = [track(&s.music, "Parti.opus", 100)];
    let link = ready(&s, Intent::Send);
    let closer = link.closer().unwrap();
    let sending = thread::spawn(move || link.send(None, &tracks, &mut |_| {}, &|| false));
    assert!(matches!(
        s.host.wait_event(Duration::from_secs(5)),
        Some(HostEvent::Offer(_))
    ));
    closer.close();
    assert!(sending.join().unwrap().is_err());
    assert!(matches!(
        s.host.wait_event(Duration::from_secs(5)),
        Some(HostEvent::PromptClosed { .. })
    ));
}

#[test]
fn wrong_codes_change_the_code() {
    let s = setup("codes", false);
    let code = s.host.open_pairing();
    let wrong = if code == "000000" { "111111" } else { "000000" };
    let mut errors = Vec::new();
    for _ in 0..3 {
        let Connected::NeedsCode(pending) = connect(&s, Intent::Send).unwrap() else {
            panic!("a code should be asked");
        };
        errors.push(pending.pair(wrong).err().unwrap().kind());
    }
    assert_eq!(errors, ["wrong_code", "wrong_code", "code_changed"]);
    let (new_code, _) = s.host.pairing().unwrap();
    assert_ne!(new_code, code);
    assert!(s.host.devices().is_empty());
}

#[test]
fn a_forgotten_device_pairs_again() {
    let s = setup("forget", false);
    pair(&s);
    // Both sides list each other, also without a host running.
    assert_eq!(super::devices(&s.client_dir)[0].name, "PC de test");
    let id = s.host.devices()[0].id.clone();
    s.host.forget(&id).unwrap();
    assert!(matches!(connect(&s, Intent::Send), Err(Error::NotPaired)));
    pair(&s);
}

#[test]
fn relays_a_download() {
    let s = setup("relay", true);
    pair(&s);
    fs::create_dir_all(&s.library).unwrap();
    let downloaded = track(&s.library, "Relayé.opus", 700_000);
    let host = s.host.clone();
    let worker = thread::spawn(move || {
        let deadline = Instant::now() + Duration::from_secs(20);
        while Instant::now() < deadline {
            match host.wait_event(Duration::from_millis(100)) {
                Some(HostEvent::Relay(ask)) => {
                    assert_eq!(ask.url, "https://example.com/watch?v=1");
                    host.answer(ask.id, true, true);
                }
                Some(HostEvent::RelayDownload { id, .. }) => {
                    host.relay_progress(id, 50);
                    host.relay_done(id, Ok(downloaded.clone()));
                }
                Some(HostEvent::RelayFinished { error, .. }) => return error,
                _ => {}
            }
        }
        Some("no end".into())
    });
    let phone_library = s.root.join("phone");
    let mut states = Vec::new();
    let report = ready(&s, Intent::Relay)
        .relay(
            "https://example.com/watch?v=1",
            &phone_library,
            &[],
            &mut |state| states.push(state.clone()),
            &mut |_| {},
            &|| false,
        )
        .unwrap();
    assert_eq!(worker.join().unwrap(), None);
    assert_eq!(report.sent, 1);
    assert_eq!(states.first(), Some(&RelayState::Waiting));
    assert_eq!(states.last(), Some(&RelayState::Ready));
    assert_eq!(
        fs::read(phone_library.join("Relayé.opus")).unwrap(),
        fs::read(s.library.join("Relayé.opus")).unwrap()
    );
    // "Always" was ticked: the device is now accepted automatically.
    assert!(s.host.devices()[0].auto_accept);
}

/// Pairs through a request: no pairing mode, both screens compare codes.
fn request(s: &Setup, accept: bool) -> Result<Link, Error> {
    let host = s.host.clone();
    let shown = thread::spawn(move || {
        let deadline = Instant::now() + Duration::from_secs(10);
        while Instant::now() < deadline {
            if let Some(HostEvent::PairRequest { id, name, os, code }) =
                host.wait_event(Duration::from_millis(100))
            {
                assert_eq!((name.as_str(), os), ("Pixel de test", Os::Android));
                host.answer(id, accept, false);
                return Some(code);
            }
        }
        None
    });
    match connect(s, Intent::Pair)? {
        Connected::Compare(comparison) => {
            let code = comparison.code().to_string();
            let result = comparison.confirm();
            assert_eq!(shown.join().unwrap(), Some(code), "both show the same code");
            result
        }
        Connected::Ready(link) => Ok(link),
        Connected::NeedsCode(_) => panic!("no code to type when asking"),
    }
}

#[test]
fn pairs_by_request() {
    let s = setup("request", false);
    assert!(matches!(request(&s, false), Err(Error::Declined)));
    assert!(s.host.devices().is_empty());
    let link = request(&s, true).unwrap();
    assert_eq!(link.peer().name, "PC de test");
    link.close();
    assert_eq!(s.host.devices().len(), 1);
    assert_eq!(super::devices(&s.client_dir).len(), 1);
    // Already paired: nothing to ask.
    assert!(matches!(connect(&s, Intent::Pair), Ok(Connected::Ready(_))));
}

#[test]
fn the_requester_sees_a_refusal_before_confirming() {
    let s = setup("refused-early", false);
    let host = s.host.clone();
    let Connected::Compare(mut comparison) = connect(&s, Intent::Pair).unwrap() else {
        panic!("a comparison is expected");
    };
    assert!(comparison.ended().is_none());
    let Some(HostEvent::PairRequest { id, .. }) = host.wait_event(Duration::from_secs(5)) else {
        panic!("the host is asked");
    };
    host.answer(id, false, false);
    let deadline = Instant::now() + Duration::from_secs(5);
    let mut ended = None;
    while ended.is_none() && Instant::now() < deadline {
        thread::sleep(Duration::from_millis(50));
        ended = comparison.ended();
    }
    assert!(matches!(ended, Some(Error::Declined)), "{ended:?}");
}

#[test]
fn a_request_meets_pairing_mode_with_the_code() {
    let s = setup("request-mode", false);
    let code = s.host.open_pairing();
    let Connected::NeedsCode(pending) = connect(&s, Intent::Pair).unwrap() else {
        panic!("pairing mode asks for its code");
    };
    pending.pair(&code).unwrap().close();
}

#[test]
fn comparison_codes_differ_per_session() {
    let a = super::comparison_code(&[1; 32], &[2; 32], &[3; 32]);
    let b = super::comparison_code(&[9; 32], &[2; 32], &[3; 32]);
    assert_eq!(a.len(), 6);
    assert_ne!(a, b);
}

#[test]
fn relay_needs_a_relaying_host() {
    let s = setup("norelay", false);
    pair(&s);
    assert!(matches!(connect(&s, Intent::Relay), Err(Error::Disabled)));
    s.host.set_relay(true);
    assert!(matches!(
        connect(&s, Intent::Relay),
        Ok(Connected::Ready(_))
    ));
}
