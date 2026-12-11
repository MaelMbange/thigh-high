//! Sharing tracks between paired devices ("Partager"), in both directions,
//! and downloading a link for another device ("relais"). The reference is
//! `docs/share.md`; every app follows it.
//!
//! - A device only talks to devices it paired with once, by typing the
//!   6-digit code the other one shows in pairing mode (SPAKE2, as for the
//!   broadcast). Both sides authenticate with their key (mutual TLS 1.3),
//!   and both remember each other.
//! - The receiver ([`Host`]) asks its owner before taking any file, unless
//!   the sending device is marked "accept automatically".
//! - The sender ([`connect`]) only pushes what its owner picked: nothing
//!   here can list or fetch the other device's library.

mod client;
mod devices;
mod files;
mod host;
pub mod wire;

#[cfg(feature = "mdns")]
pub mod discovery;

use std::fmt;
use std::io;
use std::path::Path;
use std::time::Duration;

pub use client::{Closer, Comparison, Connected, Link, Pending, connect, connect_any};
pub use devices::Device;
pub use files::{KnownTrack, Progress, Report, Track, clean_name};
pub use host::{Host, HostConfig, HostEvent, Offer, RelayAsk};
pub use wire::{Intent, Item, Os, RelayState};

/// The DNS-SD service type of a device that can receive tracks.
pub const SERVICE_TYPE: &str = "_thighhigh-share._tcp";

/// Keys of the announcement's TXT record.
pub mod txt {
    /// [`super::wire::SHARE_PROTOCOL`].
    pub const VERSION: &str = "v";
    /// The first 16 hex digits of the key fingerprint ([`super::Device::short_id`]).
    pub const ID: &str = "id";
    /// `android`, `ios` or `pc` ([`super::Os::as_str`]).
    pub const OS: &str = "os";
    /// "1" while in pairing mode.
    pub const PAIR: &str = "pair";
    /// "1" if it can download links for others.
    pub const RELAY: &str = "relay";
}

/// How long pairing mode stays open.
pub const PAIRING_WINDOW: Duration = Duration::from_secs(120);
/// How long the receiver's owner has to answer a prompt.
pub const CONSENT_TIMEOUT: Duration = Duration::from_secs(60);
/// Tracks in one offer at most.
pub const MAX_ITEMS: usize = 500;
/// Largest file accepted.
pub const MAX_FILE: u64 = 1024 * 1024 * 1024;
/// Largest cover sent with an offer.
pub const MAX_COVER: usize = 64 * 1024;

/// The paired devices kept in `dir`, without starting a [`Host`] (same
/// list as [`Host::devices`]).
pub fn devices(dir: &Path) -> Vec<Device> {
    devices::Devices::new(dir).list()
}

/// [`Host::set_auto_accept`] without a host. False if no such device.
pub fn set_auto_accept(dir: &Path, id: &str, on: bool) -> io::Result<bool> {
    devices::Devices::new(dir).set_auto_accept(id, on)
}

/// [`Host::forget`] without a host.
pub fn forget(dir: &Path, id: &str) -> io::Result<()> {
    devices::Devices::new(dir).forget(id)
}

/// The 6-digit code both screens show when pairing by request: bound to
/// this TLS session (so a device in the middle gets another one) and to
/// both nonces (the host committed to its own before seeing the client's).
pub(crate) fn comparison_code(exported: &[u8; 32], client: &[u8; 32], host: &[u8; 32]) -> String {
    let key = ring::hmac::Key::new(ring::hmac::HMAC_SHA256, exported);
    let mut ctx = ring::hmac::Context::with_key(&key);
    ctx.update(b"thigh-high share comparison v1");
    ctx.update(client);
    ctx.update(host);
    let tag = ctx.sign();
    let n = u32::from_be_bytes(tag.as_ref()[..4].try_into().expect("4 bytes")) % 1_000_000;
    format!("{n:06}")
}

pub(crate) fn sha256(bytes: &[u8]) -> [u8; 32] {
    ring::digest::digest(&ring::digest::SHA256, bytes)
        .as_ref()
        .try_into()
        .expect("32 bytes")
}

#[derive(Debug)]
pub enum Error {
    Io(io::Error),
    /// The other side said something unexpected.
    Protocol,
    /// The other device doesn't know this one and isn't in pairing mode.
    NotPaired,
    WrongCode,
    /// Too many wrong codes: the other device shows a new one.
    CodeChanged,
    /// The other device is busy with another transfer or prompt.
    Busy,
    /// The other device doesn't receive tracks (or doesn't relay).
    Disabled,
    /// Its owner said no.
    Declined,
    /// Its owner didn't answer in time.
    Timeout,
    Cancelled,
    /// The relayed download failed, with the downloader's message.
    Failed(String),
    /// A file is over [`MAX_FILE`], or the offer has over [`MAX_ITEMS`] tracks.
    TooLarge,
}

impl Error {
    /// A stable name, for the apps' bindings.
    pub fn kind(&self) -> &'static str {
        match self {
            Error::Io(_) => "io",
            Error::Protocol => "protocol",
            Error::NotPaired => "not_paired",
            Error::WrongCode => "wrong_code",
            Error::CodeChanged => "code_changed",
            Error::Busy => "busy",
            Error::Disabled => "disabled",
            Error::Declined => "declined",
            Error::Timeout => "timeout",
            Error::Cancelled => "cancelled",
            Error::Failed(_) => "failed",
            Error::TooLarge => "too_large",
        }
    }
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Error::Io(err) => write!(f, "réseau : {err}"),
            Error::Protocol => f.write_str("version incompatible ou réponse inattendue"),
            Error::NotPaired => f.write_str(
                "cet appareil ne te connaît pas : ouvre « Associer un appareil » dessus",
            ),
            Error::WrongCode => f.write_str("code incorrect"),
            Error::CodeChanged => f.write_str("trop d'essais : un nouveau code est affiché"),
            Error::Busy => f.write_str("l'appareil est occupé par un autre transfert"),
            Error::Disabled => f.write_str("l'appareil ne reçoit pas de morceaux"),
            Error::Declined => f.write_str("refusé"),
            Error::Timeout => f.write_str("pas de réponse à temps"),
            Error::Cancelled => f.write_str("annulé"),
            Error::Failed(message) => write!(f, "échec du téléchargement : {message}"),
            Error::TooLarge => f.write_str("trop de morceaux ou fichier trop gros"),
        }
    }
}

impl std::error::Error for Error {}

impl From<io::Error> for Error {
    fn from(err: io::Error) -> Self {
        Error::Io(err)
    }
}

impl From<wire::Reject> for Error {
    fn from(why: wire::Reject) -> Self {
        match why {
            wire::Reject::NotPaired => Error::NotPaired,
            wire::Reject::WrongCode => Error::WrongCode,
            wire::Reject::CodeChanged => Error::CodeChanged,
            wire::Reject::Protocol => Error::Protocol,
            wire::Reject::Busy => Error::Busy,
            wire::Reject::Disabled => Error::Disabled,
            wire::Reject::Declined => Error::Declined,
            wire::Reject::Timeout => Error::Timeout,
        }
    }
}

#[cfg(test)]
mod tests;
