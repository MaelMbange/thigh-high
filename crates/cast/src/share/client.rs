//! The sending side: connects to a paired device (or pairs with one in
//! pairing mode), then offers tracks or asks it to relay a link.
//!
//! Every call blocks: run it on a thread of its own, and use
//! [`Link::closer`] / [`Pending::closer`] or the `cancelled` flag to stop.

use std::io::{self, Write};
use std::net::{Shutdown, SocketAddr, TcpStream};
use std::path::{Path, PathBuf};
use std::time::Duration;

use rustls::{ClientConnection, StreamOwned};

use crate::identity::{self, Identity};
use crate::pairing;

use super::devices::{Device, Devices};
use super::files::{self, KnownTrack, Progress, Report, Track};
use super::wire::{self, Decision, Intent, Message, Os, RelayState, SHARE_PROTOCOL};
use super::{CONSENT_TIMEOUT, Error, MAX_FILE, MAX_ITEMS};

const CONNECT_TIMEOUT: Duration = Duration::from_secs(5);
const READ_TIMEOUT: Duration = Duration::from_secs(30);
/// Offers must stay under the message limit (covers are dropped past it).
const OFFER_BUDGET: usize = 1_800_000;

type Tls = StreamOwned<ClientConnection, TcpStream>;

pub enum Connected {
    Ready(Link),
    /// Pairing by request: show [`Comparison::code`], next to the other
    /// device's name ("vérifie que <nom> affiche ce code"), then
    /// [`Comparison::confirm`] once its owner saw the same code.
    Compare(Comparison),
    /// The other device is in pairing mode: ask for its code, then
    /// [`Pending::pair`].
    NeedsCode(Pending),
}

/// [`connect`] to the first of these addresses that answers.
pub fn connect_any(
    dir: &Path,
    addrs: &[SocketAddr],
    name: &str,
    os: Os,
    intent: Intent,
) -> Result<Connected, Error> {
    let mut last = Error::Io(io::Error::new(io::ErrorKind::NotFound, "no address"));
    for &addr in addrs {
        match connect(dir, addr, name, os, intent) {
            Err(Error::Io(err)) => last = Error::Io(err),
            other => return other,
        }
    }
    Err(last)
}

/// Connects to a device to send it tracks or have it relay a link. `dir`
/// is this device's data folder (key and paired devices).
pub fn connect(
    dir: &Path,
    addr: SocketAddr,
    name: &str,
    os: Os,
    intent: Intent,
) -> Result<Connected, Error> {
    let identity = Identity::load_or_create(dir)?;
    let stream = TcpStream::connect_timeout(&addr, CONNECT_TIMEOUT)?;
    stream.set_nodelay(true)?;
    stream.set_read_timeout(Some(READ_TIMEOUT))?;
    stream.set_write_timeout(Some(READ_TIMEOUT))?;
    let config = crate::tls::mutual_client_config(&identity).map_err(io::Error::other)?;
    let conn =
        ClientConnection::new(config, crate::tls::server_name()).map_err(io::Error::other)?;
    let mut tls = StreamOwned::new(conn, stream);
    while tls.conn.is_handshaking() {
        tls.conn.complete_io(&mut tls.sock)?;
    }
    let fingerprint = tls
        .conn
        .peer_certificates()
        .and_then(|certs| certs.first())
        .map(|cert| identity::fingerprint(cert))
        .ok_or(Error::Protocol)?;
    let devices = Devices::new(dir);
    if intent == Intent::Pair {
        // The other owner may take the whole prompt to answer.
        tls.sock
            .set_read_timeout(Some(CONSENT_TIMEOUT + Duration::from_secs(15)))?;
    }
    wire::write(
        &mut tls,
        &Message::Hello {
            protocol: SHARE_PROTOCOL,
            name: name.to_string(),
            os,
            intent,
            knows_you: devices.get(&fingerprint).is_some(),
        },
    )?;
    match wire::read(&mut tls)? {
        Message::Welcome { name, os } => {
            let peer = devices.remember(&fingerprint, &name, os)?;
            Ok(Connected::Ready(Link { tls, peer }))
        }
        Message::NeedCode => {
            tls.sock.set_read_timeout(Some(READ_TIMEOUT))?;
            Ok(Connected::NeedsCode(Pending {
                tls,
                fingerprint,
                dir: dir.to_path_buf(),
            }))
        }
        Message::PairCommit(commit) if intent == Intent::Pair => {
            let ours = pairing::random::<32>();
            wire::write(&mut tls, &Message::PairNonce(ours))?;
            let Message::PairReveal(theirs) = wire::read(&mut tls)? else {
                return Err(Error::Protocol);
            };
            if super::sha256(&theirs) != commit {
                return Err(Error::Protocol);
            }
            let exported: [u8; 32] = tls
                .conn
                .export_keying_material([0u8; 32], pairing::EXPORTER_LABEL, None)
                .map_err(io::Error::other)?;
            Ok(Connected::Compare(Comparison {
                code: super::comparison_code(&exported, &ours, &theirs),
                tls,
                fingerprint,
                dir: dir.to_path_buf(),
            }))
        }
        Message::Rejected(why) => Err(why.into()),
        _ => Err(Error::Protocol),
    }
}

/// Pairing by request: both screens show the same code.
pub struct Comparison {
    tls: Tls,
    code: String,
    fingerprint: [u8; 32],
    dir: PathBuf,
}

impl Comparison {
    /// The 6 digits to show; the other device shows the same ones unless
    /// someone is in the middle.
    pub fn code(&self) -> &str {
        &self.code
    }

    /// This owner saw the same code on both screens: waits for the other
    /// owner's answer (up to its prompt's time).
    pub fn confirm(mut self) -> Result<Link, Error> {
        wire::write(&mut self.tls, &Message::PairOk)?;
        match wire::read(&mut self.tls)? {
            Message::Welcome { name, os } => {
                let peer = Devices::new(&self.dir).remember(&self.fingerprint, &name, os)?;
                self.tls.sock.set_read_timeout(Some(READ_TIMEOUT))?;
                Ok(Link {
                    tls: self.tls,
                    peer,
                })
            }
            Message::Rejected(why) => Err(why.into()),
            _ => Err(Error::Protocol),
        }
    }

    /// Without blocking, while the code is shown: `Some` once the other
    /// owner refused (`Declined`), let it time out, or left, so the screen
    /// can say so before this owner confirms. Poll it every few hundred ms.
    pub fn ended(&mut self) -> Option<Error> {
        if self.tls.sock.set_nonblocking(true).is_err() {
            return Some(Error::Protocol);
        }
        let mut byte = [0u8; 1];
        let peeked = self.tls.sock.peek(&mut byte);
        let _ = self.tls.sock.set_nonblocking(false);
        match peeked {
            Err(e) if e.kind() == io::ErrorKind::WouldBlock => None,
            Ok(0) | Err(_) => Some(Error::Io(io::ErrorKind::ConnectionAborted.into())),
            Ok(_) => Some(match wire::read(&mut self.tls) {
                Ok(Message::Rejected(why)) => why.into(),
                Ok(_) => Error::Protocol,
                Err(err) => Error::Io(err),
            }),
        }
    }

    /// Lets another thread give up (also how to say "the codes differ").
    pub fn closer(&self) -> io::Result<Closer> {
        Ok(Closer(self.tls.sock.try_clone()?))
    }
}

/// Connected, waiting for the code shown on the other device.
pub struct Pending {
    tls: Tls,
    fingerprint: [u8; 32],
    dir: PathBuf,
}

impl Pending {
    pub fn pair(mut self, code: &str) -> Result<Link, Error> {
        let (exchange, ours) = pairing::start(code);
        wire::write(&mut self.tls, &Message::Pair(ours))?;
        let (theirs, their_confirm) = match wire::read(&mut self.tls)? {
            Message::PairReply { spake, confirm } => (spake, confirm),
            Message::Rejected(why) => return Err(why.into()),
            _ => return Err(Error::Protocol),
        };
        let key = exchange.finish(&theirs).ok_or(Error::Protocol)?;
        let exported = self
            .tls
            .conn
            .export_keying_material([0u8; 32], pairing::EXPORTER_LABEL, None)
            .map_err(io::Error::other)?;
        let expected = pairing::confirm(&key, &exported, pairing::BROADCASTER);
        if !pairing::same(&their_confirm, &expected) {
            let _ = wire::write(&mut self.tls, &Message::Confirm([0; 32]));
            return Err(match wire::read(&mut self.tls) {
                Ok(Message::Rejected(wire::Reject::CodeChanged)) => Error::CodeChanged,
                _ => Error::WrongCode,
            });
        }
        let confirm = pairing::confirm(&key, &exported, pairing::LISTENER);
        wire::write(&mut self.tls, &Message::Confirm(confirm))?;
        match wire::read(&mut self.tls)? {
            Message::Welcome { name, os } => {
                let peer = Devices::new(&self.dir).remember(&self.fingerprint, &name, os)?;
                Ok(Link {
                    tls: self.tls,
                    peer,
                })
            }
            Message::Rejected(why) => Err(why.into()),
            _ => Err(Error::Protocol),
        }
    }

    pub fn closer(&self) -> io::Result<Closer> {
        Ok(Closer(self.tls.sock.try_clone()?))
    }
}

/// Lets another thread stop a connection (while waiting for a code or an
/// answer).
pub struct Closer(TcpStream);

impl Closer {
    pub fn close(&self) {
        let _ = self.0.shutdown(Shutdown::Both);
    }
}

/// A connection to a paired device, ready to send or to relay.
pub struct Link {
    tls: Tls,
    peer: Device,
}

impl Link {
    /// The device on the other side.
    pub fn peer(&self) -> &Device {
        &self.peer
    }

    pub fn closer(&self) -> io::Result<Closer> {
        Ok(Closer(self.tls.sock.try_clone()?))
    }

    /// Ends the connection after a pairing, without sending anything.
    pub fn close(mut self) {
        self.tls.conn.send_close_notify();
        let _ = self.tls.flush();
    }

    /// Offers `tracks` (and a playlist name to file them under), waits for
    /// the other owner's answer, sends what it doesn't have yet.
    pub fn send(
        mut self,
        playlist: Option<&str>,
        tracks: &[Track],
        progress: &mut dyn FnMut(&Progress),
        cancelled: &dyn Fn() -> bool,
    ) -> Result<Report, Error> {
        if tracks.is_empty() {
            return Ok(Report::default());
        }
        if tracks.len() > MAX_ITEMS {
            return Err(Error::TooLarge);
        }
        let mut items = tracks
            .iter()
            .map(Track::item)
            .collect::<io::Result<Vec<_>>>()?;
        if items.iter().any(|i| i.size > MAX_FILE) {
            return Err(Error::TooLarge);
        }
        let mut budget = OFFER_BUDGET;
        for item in &mut items {
            let size =
                64 + item.file_name.len() + item.title.len() + item.artist.len() + item.album.len();
            budget = budget.saturating_sub(size);
            if let Some(cover) = &item.cover {
                if cover.len() > budget {
                    item.cover = None;
                } else {
                    budget -= cover.len();
                }
            }
        }
        wire::write(
            &mut self.tls,
            &Message::Offer {
                playlist: playlist.map(str::to_string),
                items: items.clone(),
            },
        )?;
        // The answer can take the whole prompt.
        self.tls
            .sock
            .set_read_timeout(Some(CONSENT_TIMEOUT + Duration::from_secs(15)))?;
        let report = files::send_files(&mut self.tls, tracks, &items, progress, cancelled);
        self.tls.conn.send_close_notify();
        let _ = self.tls.flush();
        let report = report?;
        if report.cancelled {
            return Err(Error::Cancelled);
        }
        Ok(report)
    }

    /// Asks the other device to download `url` and send the track back
    /// into `library`. `status` follows the other side (waiting for its
    /// owner, downloading…), `progress` the transfer back.
    pub fn relay(
        mut self,
        url: &str,
        library: &Path,
        known: &[KnownTrack],
        status: &mut dyn FnMut(&RelayState),
        progress: &mut dyn FnMut(&Progress),
        cancelled: &dyn Fn() -> bool,
    ) -> Result<Report, Error> {
        wire::write(
            &mut self.tls,
            &Message::RelayRequest {
                url: url.to_string(),
            },
        )?;
        let result = (|| loop {
            if cancelled() {
                return Err(Error::Cancelled);
            }
            match wire::read(&mut self.tls)? {
                Message::RelayStatus(state) => {
                    status(&state);
                    match state {
                        RelayState::Waiting | RelayState::Downloading { .. } => {}
                        RelayState::Ready => {
                            break self.take_relayed(library, known, progress, cancelled);
                        }
                        RelayState::Failed { message } => return Err(Error::Failed(message)),
                        RelayState::Declined => return Err(Error::Declined),
                        RelayState::Timeout => return Err(Error::Timeout),
                    }
                }
                Message::Rejected(why) => return Err(why.into()),
                _ => return Err(Error::Protocol),
            }
        })();
        self.tls.conn.send_close_notify();
        let _ = self.tls.flush();
        result
    }

    fn take_relayed(
        &mut self,
        library: &Path,
        known: &[KnownTrack],
        progress: &mut dyn FnMut(&Progress),
        cancelled: &dyn Fn() -> bool,
    ) -> Result<Report, Error> {
        let Message::Offer { items, .. } = wire::read(&mut self.tls)? else {
            return Err(Error::Protocol);
        };
        if items.is_empty() || items.len() > MAX_ITEMS || items.iter().any(|i| i.size > MAX_FILE) {
            return Err(Error::Protocol);
        }
        let have: Vec<Option<PathBuf>> = items
            .iter()
            .map(|item| files::already_have(library, item, known))
            .collect();
        let want: Vec<bool> = have.iter().map(Option::is_none).collect();
        // It was asked for: no prompt.
        wire::write(
            &mut self.tls,
            &Message::Answer {
                decision: Decision::Accepted,
                want: want.clone(),
            },
        )?;
        let report = files::receive_files(
            &mut self.tls,
            library,
            &items,
            &want,
            &have,
            progress,
            &mut |_, _| {},
            cancelled,
        )?;
        if report.cancelled {
            return Err(Error::Cancelled);
        }
        Ok(report)
    }
}
