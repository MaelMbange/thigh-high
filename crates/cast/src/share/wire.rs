//! The messages of a share connection (see `docs/share.md`).
//!
//! Same framing as the broadcast: one byte of kind, a 4-byte big-endian
//! length and the payload, inside TLS.

use std::io::{self, Read, Write};

use crate::wire::{In, MAX_MESSAGE, Out, invalid};

/// Bumped when the messages change in a way older apps can't read.
pub const SHARE_PROTOCOL: u16 = 1;

/// Largest piece of a file sent at once.
pub const CHUNK: usize = 512 * 1024;

/// The kind of device, shown with an icon in the device lists.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum Os {
    Android,
    Ios,
    Pc,
}

impl Os {
    fn byte(self) -> u8 {
        match self {
            Os::Android => 1,
            Os::Ios => 2,
            Os::Pc => 3,
        }
    }

    fn from_byte(b: u8) -> Self {
        match b {
            1 => Os::Android,
            2 => Os::Ios,
            _ => Os::Pc,
        }
    }

    /// The value of the `os` TXT key.
    pub fn as_str(self) -> &'static str {
        match self {
            Os::Android => "android",
            Os::Ios => "ios",
            Os::Pc => "pc",
        }
    }

    pub fn parse(text: &str) -> Self {
        match text {
            "android" => Os::Android,
            "ios" => Os::Ios,
            _ => Os::Pc,
        }
    }
}

/// Why a device connects.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Intent {
    /// To send tracks it chose.
    Send,
    /// To have a link downloaded and the track sent back.
    Relay,
    /// To pair, asking the other device's owner first (no pairing mode
    /// needed): once accepted it shows a code, typed here.
    Pair,
}

/// A track on offer. The file itself follows in [`Message::Chunk`]s.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Item {
    pub file_name: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
    pub size: u64,
    /// A small JPEG (≤ [`super::MAX_COVER`]), for the consent prompt.
    pub cover: Option<Vec<u8>>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Decision {
    Accepted,
    Declined,
    /// Nobody answered the prompt in time.
    Timeout,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Reject {
    /// Unknown device, and the receiver isn't in pairing mode.
    NotPaired,
    WrongCode,
    /// Too many wrong codes: a new one is shown.
    CodeChanged,
    /// Another protocol version.
    Protocol,
    /// Already in a transfer or a prompt.
    Busy,
    /// "Recevoir des morceaux" is off.
    Disabled,
    /// The owner refused a pairing request.
    Declined,
    /// Nobody answered a pairing request in time.
    Timeout,
}

impl Reject {
    fn byte(self) -> u8 {
        match self {
            Reject::NotPaired => 1,
            Reject::WrongCode => 2,
            Reject::CodeChanged => 3,
            Reject::Protocol => 4,
            Reject::Busy => 5,
            Reject::Disabled => 6,
            Reject::Declined => 7,
            Reject::Timeout => 8,
        }
    }

    fn from_byte(b: u8) -> Self {
        match b {
            1 => Reject::NotPaired,
            2 => Reject::WrongCode,
            3 => Reject::CodeChanged,
            5 => Reject::Busy,
            6 => Reject::Disabled,
            7 => Reject::Declined,
            8 => Reject::Timeout,
            _ => Reject::Protocol,
        }
    }
}

/// Where a relayed download stands.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum RelayState {
    /// The host's owner hasn't answered yet.
    Waiting,
    Downloading {
        percent: u8,
    },
    /// Downloaded: an [`Message::Offer`] follows.
    Ready,
    Failed {
        message: String,
    },
    Declined,
    Timeout,
}

#[derive(Debug, Clone, PartialEq)]
pub enum Message {
    // Client → host.
    Hello {
        protocol: u16,
        name: String,
        os: Os,
        intent: Intent,
        /// False if the client doesn't (or no longer) know the host: the
        /// pairing is then done again.
        knows_you: bool,
    },
    Pair(Vec<u8>),
    Confirm([u8; 32]),
    RelayRequest {
        url: String,
    },
    /// Pairing by request: the client's nonce, sent after the host's
    /// commitment, so neither side can steer the comparison code.
    PairNonce([u8; 32]),
    /// Pairing by request: its owner saw the same code on both screens.
    PairOk,

    // Host → client.
    Welcome {
        name: String,
        os: Os,
    },
    NeedCode,
    PairReply {
        spake: Vec<u8>,
        confirm: [u8; 32],
    },
    Rejected(Reject),
    RelayStatus(RelayState),
    /// Pairing by request: SHA-256 of the host's nonce.
    PairCommit([u8; 32]),
    /// Pairing by request: the host's nonce, checked against the commit.
    PairReveal([u8; 32]),

    // Sender → receiver (the client, or the host sending a relayed track).
    Offer {
        playlist: Option<String>,
        items: Vec<Item>,
    },
    Chunk {
        index: u32,
        bytes: Vec<u8>,
    },
    FileEnd {
        index: u32,
        sha256: [u8; 32],
    },
    Done,

    // Receiver → sender.
    /// `want[i]` is false for a track the receiver already has.
    Answer {
        decision: Decision,
        want: Vec<bool>,
    },
    Stored {
        index: u32,
        ok: bool,
    },

    /// Either side: stop now.
    Cancel,
}

impl Message {
    fn kind(&self) -> u8 {
        match self {
            Message::Hello { .. } => 1,
            Message::Pair(_) => 2,
            Message::Confirm(_) => 3,
            Message::RelayRequest { .. } => 4,
            Message::PairNonce(_) => 5,
            Message::PairOk => 6,
            Message::Welcome { .. } => 10,
            Message::NeedCode => 11,
            Message::PairReply { .. } => 12,
            Message::Rejected(_) => 13,
            Message::RelayStatus(_) => 14,
            Message::PairCommit(_) => 15,
            Message::PairReveal(_) => 16,
            Message::Offer { .. } => 20,
            Message::Chunk { .. } => 21,
            Message::FileEnd { .. } => 22,
            Message::Done => 23,
            Message::Answer { .. } => 30,
            Message::Stored { .. } => 31,
            Message::Cancel => 40,
        }
    }

    pub fn encode(&self) -> Vec<u8> {
        let mut o = Out(Vec::new());
        match self {
            Message::Hello {
                protocol,
                name,
                os,
                intent,
                knows_you,
            } => {
                o.u16(*protocol);
                o.str(name);
                o.u8(os.byte());
                o.u8(match intent {
                    Intent::Send => 1,
                    Intent::Relay => 2,
                    Intent::Pair => 3,
                });
                o.u8(*knows_you as u8);
            }
            Message::Pair(spake) => o.bytes(spake),
            Message::Confirm(mac)
            | Message::PairNonce(mac)
            | Message::PairCommit(mac)
            | Message::PairReveal(mac) => o.0.extend_from_slice(mac),
            Message::RelayRequest { url } => o.str(url),
            Message::Welcome { name, os } => {
                o.str(name);
                o.u8(os.byte());
            }
            Message::NeedCode | Message::Done | Message::Cancel | Message::PairOk => {}
            Message::PairReply { spake, confirm } => {
                o.bytes(spake);
                o.0.extend_from_slice(confirm);
            }
            Message::Rejected(why) => o.u8(why.byte()),
            Message::RelayStatus(state) => match state {
                RelayState::Waiting => o.u8(1),
                RelayState::Downloading { percent } => {
                    o.u8(2);
                    o.u8(*percent);
                }
                RelayState::Ready => o.u8(3),
                RelayState::Failed { message } => {
                    o.u8(4);
                    o.str(message);
                }
                RelayState::Declined => o.u8(5),
                RelayState::Timeout => o.u8(6),
            },
            Message::Offer { playlist, items } => {
                o.opt_bytes(playlist.as_deref().map(str::as_bytes));
                o.u32(items.len() as u32);
                for item in items {
                    o.str(&item.file_name);
                    o.str(&item.title);
                    o.str(&item.artist);
                    o.str(&item.album);
                    o.u64(item.duration_ms);
                    o.u64(item.size);
                    o.opt_bytes(item.cover.as_deref());
                }
            }
            Message::Chunk { index, bytes } => {
                o.u32(*index);
                o.bytes(bytes);
            }
            Message::FileEnd { index, sha256 } => {
                o.u32(*index);
                o.0.extend_from_slice(sha256);
            }
            Message::Answer { decision, want } => {
                o.u8(match decision {
                    Decision::Accepted => 1,
                    Decision::Declined => 2,
                    Decision::Timeout => 3,
                });
                o.u32(want.len() as u32);
                for w in want {
                    o.u8(*w as u8);
                }
            }
            Message::Stored { index, ok } => {
                o.u32(*index);
                o.u8(*ok as u8);
            }
        }
        let mut out = Vec::with_capacity(5 + o.0.len());
        out.push(self.kind());
        out.extend_from_slice(&(o.0.len() as u32).to_be_bytes());
        out.extend_from_slice(&o.0);
        out
    }

    pub fn decode(kind: u8, payload: &[u8]) -> io::Result<Self> {
        let mut i = In(payload);
        let message = match kind {
            1 => Message::Hello {
                protocol: i.u16()?,
                name: i.str()?,
                os: Os::from_byte(i.u8()?),
                intent: match i.u8()? {
                    1 => Intent::Send,
                    2 => Intent::Relay,
                    3 => Intent::Pair,
                    _ => return Err(invalid("unknown intent")),
                },
                knows_you: i.u8()? != 0,
            },
            2 => Message::Pair(i.bytes()?),
            3 => Message::Confirm(i.arr32()?),
            4 => Message::RelayRequest { url: i.str()? },
            5 => Message::PairNonce(i.arr32()?),
            6 => Message::PairOk,
            10 => Message::Welcome {
                name: i.str()?,
                os: Os::from_byte(i.u8()?),
            },
            11 => Message::NeedCode,
            12 => Message::PairReply {
                spake: i.bytes()?,
                confirm: i.arr32()?,
            },
            13 => Message::Rejected(Reject::from_byte(i.u8()?)),
            15 => Message::PairCommit(i.arr32()?),
            16 => Message::PairReveal(i.arr32()?),
            14 => Message::RelayStatus(match i.u8()? {
                1 => RelayState::Waiting,
                2 => RelayState::Downloading {
                    percent: i.u8()?.min(100),
                },
                3 => RelayState::Ready,
                4 => RelayState::Failed { message: i.str()? },
                5 => RelayState::Declined,
                6 => RelayState::Timeout,
                _ => return Err(invalid("unknown relay state")),
            }),
            20 => {
                let playlist = match i.opt_bytes()? {
                    Some(b) => Some(String::from_utf8(b).map_err(|_| invalid("not UTF-8"))?),
                    None => None,
                };
                let n = i.u32()? as usize;
                if n > super::MAX_ITEMS {
                    return Err(invalid("too many items"));
                }
                let mut items = Vec::with_capacity(n);
                for _ in 0..n {
                    items.push(Item {
                        file_name: i.str()?,
                        title: i.str()?,
                        artist: i.str()?,
                        album: i.str()?,
                        duration_ms: i.u64()?,
                        size: i.u64()?,
                        cover: i.opt_bytes()?,
                    });
                }
                Message::Offer { playlist, items }
            }
            21 => Message::Chunk {
                index: i.u32()?,
                bytes: i.bytes()?,
            },
            22 => Message::FileEnd {
                index: i.u32()?,
                sha256: i.arr32()?,
            },
            23 => Message::Done,
            30 => {
                let decision = match i.u8()? {
                    1 => Decision::Accepted,
                    2 => Decision::Declined,
                    _ => Decision::Timeout,
                };
                let n = i.u32()? as usize;
                if n > super::MAX_ITEMS {
                    return Err(invalid("too many items"));
                }
                let want = (0..n)
                    .map(|_| i.u8().map(|b| b != 0))
                    .collect::<io::Result<_>>()?;
                Message::Answer { decision, want }
            }
            31 => Message::Stored {
                index: i.u32()?,
                ok: i.u8()? != 0,
            },
            40 => Message::Cancel,
            _ => return Err(invalid("unknown message")),
        };
        Ok(message)
    }
}

pub fn write(stream: &mut impl Write, message: &Message) -> io::Result<()> {
    stream.write_all(&message.encode())?;
    stream.flush()
}

pub fn read(stream: &mut impl Read) -> io::Result<Message> {
    let mut header = [0u8; 5];
    stream.read_exact(&mut header)?;
    let len = u32::from_be_bytes(header[1..].try_into().unwrap()) as usize;
    if len > MAX_MESSAGE {
        return Err(invalid("message too large"));
    }
    let mut payload = vec![0u8; len];
    stream.read_exact(&mut payload)?;
    Message::decode(header[0], &payload)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trips() {
        let item = Item {
            file_name: "a/b.opus".into(),
            title: "Titre".into(),
            artist: "Artiste".into(),
            album: "Album".into(),
            duration_ms: 123_456,
            size: 7_000_000,
            cover: Some(vec![1, 2, 3]),
        };
        let messages = [
            Message::Hello {
                protocol: SHARE_PROTOCOL,
                name: "Téléphone".into(),
                os: Os::Android,
                intent: Intent::Relay,
                knows_you: true,
            },
            Message::Pair(vec![9; 33]),
            Message::Confirm([7; 32]),
            Message::RelayRequest {
                url: "https://example.com/x".into(),
            },
            Message::Welcome {
                name: "PC".into(),
                os: Os::Pc,
            },
            Message::NeedCode,
            Message::PairReply {
                spake: vec![1; 33],
                confirm: [2; 32],
            },
            Message::Rejected(Reject::Busy),
            Message::RelayStatus(RelayState::Downloading { percent: 42 }),
            Message::RelayStatus(RelayState::Failed {
                message: "nope".into(),
            }),
            Message::Offer {
                playlist: Some("Été".into()),
                items: vec![item.clone(), Item::default()],
            },
            Message::Chunk {
                index: 3,
                bytes: vec![5; 100],
            },
            Message::FileEnd {
                index: 3,
                sha256: [4; 32],
            },
            Message::Done,
            Message::Answer {
                decision: Decision::Accepted,
                want: vec![true, false],
            },
            Message::Stored { index: 1, ok: true },
            Message::Cancel,
            Message::PairNonce([1; 32]),
            Message::PairOk,
            Message::PairCommit([2; 32]),
            Message::PairReveal([3; 32]),
        ];
        for message in messages {
            let bytes = message.encode();
            let back = read(&mut &bytes[..]).unwrap();
            assert_eq!(back, message);
        }
    }
}
