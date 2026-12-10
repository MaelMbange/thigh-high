//! Sending and receiving the files of an offer, the same way whichever
//! side connected (a relayed track goes from the host to the client).

use std::fs::{self, File};
use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

use ring::digest;

use super::wire::{self, CHUNK, Decision, Item, Message};
use super::{Error, MAX_COVER, MAX_FILE};

/// A track of this device to send.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Track {
    pub path: PathBuf,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
    /// A small JPEG; dropped if larger than [`MAX_COVER`].
    pub cover: Option<Vec<u8>>,
}

impl Track {
    pub(crate) fn item(&self) -> io::Result<Item> {
        let size = fs::metadata(&self.path)?.len();
        Ok(Item {
            file_name: self
                .path
                .file_name()
                .map(|n| n.to_string_lossy().into_owned())
                .unwrap_or_default(),
            title: self.title.clone(),
            artist: self.artist.clone(),
            album: self.album.clone(),
            duration_ms: self.duration_ms,
            size,
            cover: self.cover.clone().filter(|c| c.len() <= MAX_COVER),
        })
    }
}

/// A track the receiver already has, to spot what needn't be sent again.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct KnownTrack {
    pub path: PathBuf,
    pub title: String,
    pub artist: String,
    pub duration_ms: u64,
}

/// Where a transfer stands, on either side.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Progress {
    /// Index in the offer of the track being sent.
    pub index: usize,
    pub title: String,
    /// Tracks finished (stored or failed) among those sent.
    pub files_done: usize,
    /// Tracks to send (those the receiver didn't have).
    pub files: usize,
    pub bytes_done: u64,
    pub bytes: u64,
}

/// How a transfer ended, on either side.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Report {
    /// Tracks sent and stored.
    pub sent: usize,
    /// Tracks the receiver already had.
    pub already: usize,
    /// Tracks that failed (hash, disk full…).
    pub failed: usize,
    pub cancelled: bool,
    /// Receiver side: where each track of the offer now is in the library
    /// (received or already there), in offer order; `None` if it failed.
    pub paths: Vec<Option<PathBuf>>,
}

/// A file name that is safe on every system, extension kept.
pub fn clean_name(name: &str) -> String {
    let base = name.rsplit(['/', '\\']).next().unwrap_or("");
    let cleaned: String = base
        .chars()
        .filter(|c| !c.is_control() && !matches!(c, '<' | '>' | ':' | '"' | '|' | '?' | '*'))
        .collect();
    let cleaned = cleaned.trim().trim_matches('.').trim().to_string();
    let mut out: String = cleaned.chars().take(150).collect();
    if out.is_empty() {
        out = "morceau".into();
    }
    out
}

/// `dir/name`, or `dir/name (2).ext`… if taken.
fn free_path(dir: &Path, name: &str) -> PathBuf {
    let first = dir.join(name);
    if !first.exists() {
        return first;
    }
    let (stem, ext) = match name.rfind('.') {
        Some(i) if i > 0 => (&name[..i], &name[i..]),
        _ => (name, ""),
    };
    (2..)
        .map(|n| dir.join(format!("{stem} ({n}){ext}")))
        .find(|p| !p.exists())
        .expect("some name is free")
}

/// Where the receiver already keeps this track, if it does.
pub(crate) fn already_have(library: &Path, item: &Item, known: &[KnownTrack]) -> Option<PathBuf> {
    let same_file = library.join(clean_name(&item.file_name));
    if fs::metadata(&same_file).is_ok_and(|m| m.is_file() && m.len() == item.size) {
        return Some(same_file);
    }
    // Same file name and size anywhere the app keeps its tracks.
    let name = clean_name(&item.file_name);
    if let Some(k) = known.iter().find(|k| {
        k.path
            .file_name()
            .is_some_and(|n| n.to_string_lossy() == name)
            && fs::metadata(&k.path).is_ok_and(|m| m.len() == item.size)
    }) {
        return Some(k.path.clone());
    }
    if item.title.is_empty() {
        return None;
    }
    known
        .iter()
        .find(|k| {
            k.title.eq_ignore_ascii_case(&item.title)
                && k.artist.eq_ignore_ascii_case(&item.artist)
                && k.duration_ms.abs_diff(item.duration_ms) <= 2_000
        })
        .map(|k| k.path.clone())
}

/// Throttles progress callbacks.
struct Every(Instant);

impl Every {
    fn due(&mut self) -> bool {
        if self.0.elapsed() >= Duration::from_millis(200) {
            self.0 = Instant::now();
            true
        } else {
            false
        }
    }
}

/// Sender side, after [`Message::Offer`] went out: waits for the answer,
/// then sends what the receiver wants. `cancelled` is checked between
/// chunks.
pub(crate) fn send_files<S: Read + Write>(
    stream: &mut S,
    tracks: &[Track],
    items: &[Item],
    progress: &mut dyn FnMut(&Progress),
    cancelled: &dyn Fn() -> bool,
) -> Result<Report, Error> {
    let want = match wire::read(stream)? {
        Message::Answer {
            decision: Decision::Accepted,
            want,
        } if want.len() == items.len() => want,
        Message::Answer {
            decision: Decision::Declined,
            ..
        } => return Err(Error::Declined),
        Message::Answer {
            decision: Decision::Timeout,
            ..
        } => return Err(Error::Timeout),
        Message::Rejected(why) => return Err(why.into()),
        Message::Cancel => return Err(Error::Cancelled),
        _ => return Err(Error::Protocol),
    };
    let mut report = Report {
        already: want.iter().filter(|w| !**w).count(),
        ..Report::default()
    };
    let mut p = Progress {
        files: want.iter().filter(|w| **w).count(),
        bytes: items
            .iter()
            .zip(&want)
            .filter(|(_, w)| **w)
            .map(|(i, _)| i.size)
            .sum(),
        ..Progress::default()
    };
    let mut every = Every(Instant::now());
    let mut buf = vec![0u8; CHUNK];
    for (index, track) in tracks.iter().enumerate() {
        if !want[index] {
            continue;
        }
        p.index = index;
        p.title = items[index].title.clone();
        progress(&p);
        let mut ctx = digest::Context::new(&digest::SHA256);
        let mut file = File::open(&track.path)?;
        let mut left = items[index].size;
        while left > 0 {
            if cancelled() {
                let _ = wire::write(stream, &Message::Cancel);
                report.cancelled = true;
                return Ok(report);
            }
            let n = file.read(&mut buf[..CHUNK.min(left as usize)])?;
            if n == 0 {
                // The file got shorter since the offer.
                break;
            }
            ctx.update(&buf[..n]);
            wire::write(
                stream,
                &Message::Chunk {
                    index: index as u32,
                    bytes: buf[..n].to_vec(),
                },
            )?;
            left -= n as u64;
            p.bytes_done += n as u64;
            if every.due() {
                progress(&p);
            }
        }
        wire::write(
            stream,
            &Message::FileEnd {
                index: index as u32,
                sha256: ctx.finish().as_ref().try_into().expect("32 bytes"),
            },
        )?;
        match wire::read(stream)? {
            Message::Stored { index: i, ok } if i == index as u32 => {
                if ok {
                    report.sent += 1;
                } else {
                    report.failed += 1;
                }
            }
            Message::Cancel => {
                report.cancelled = true;
                return Ok(report);
            }
            _ => return Err(Error::Protocol),
        }
        p.files_done += 1;
        progress(&p);
    }
    wire::write(stream, &Message::Done)?;
    Ok(report)
}

#[allow(clippy::too_many_arguments)]
/// Receiver side, once the answer `want` was sent: takes the files into
/// `library` (through `library/.incoming`), calls `stored` for each one.
pub(crate) fn receive_files<S: Read + Write>(
    stream: &mut S,
    library: &Path,
    items: &[Item],
    want: &[bool],
    have: &[Option<PathBuf>],
    progress: &mut dyn FnMut(&Progress),
    stored: &mut dyn FnMut(usize, &Path),
    cancelled: &dyn Fn() -> bool,
) -> Result<Report, Error> {
    let incoming = library.join(".incoming");
    fs::create_dir_all(&incoming)?;
    let mut report = Report {
        already: want.iter().filter(|w| !**w).count(),
        paths: have.to_vec(),
        ..Report::default()
    };
    let mut p = Progress {
        files: want.iter().filter(|w| **w).count(),
        bytes: items
            .iter()
            .zip(want)
            .filter(|(_, w)| **w)
            .map(|(i, _)| i.size)
            .sum(),
        ..Progress::default()
    };
    let mut every = Every(Instant::now());
    let mut order = (0..items.len()).filter(|&i| want[i]);
    let mut current: Option<(usize, PathBuf, File, digest::Context, u64)> = None;

    let result = (|| -> Result<(), Error> {
        loop {
            if cancelled() {
                let _ = wire::write(stream, &Message::Cancel);
                report.cancelled = true;
                return Ok(());
            }
            match wire::read(stream)? {
                Message::Chunk { index, bytes } => {
                    let index = index as usize;
                    if current.as_ref().is_none_or(|c| c.0 != index) {
                        if current.is_some() || order.next() != Some(index) {
                            return Err(Error::Protocol);
                        }
                        let part = incoming.join(format!("{index}.part"));
                        let file = File::create(&part)?;
                        p.index = index;
                        p.title = items[index].title.clone();
                        progress(&p);
                        current =
                            Some((index, part, file, digest::Context::new(&digest::SHA256), 0));
                    }
                    let c = current.as_mut().expect("set above");
                    c.4 += bytes.len() as u64;
                    if c.4 > items[index].size || c.4 > MAX_FILE {
                        return Err(Error::Protocol);
                    }
                    c.3.update(&bytes);
                    c.2.write_all(&bytes)?;
                    p.bytes_done += bytes.len() as u64;
                    if every.due() {
                        progress(&p);
                    }
                }
                Message::FileEnd { index, sha256 } => {
                    let index = index as usize;
                    let (i, part, mut file, ctx, received) = match current.take() {
                        Some(c) if c.0 == index => c,
                        // An empty file sends no chunk.
                        None if order.clone().next() == Some(index) && items[index].size == 0 => {
                            order.next();
                            let part = incoming.join(format!("{index}.part"));
                            let file = File::create(&part)?;
                            (index, part, file, digest::Context::new(&digest::SHA256), 0)
                        }
                        _ => return Err(Error::Protocol),
                    };
                    file.flush()?;
                    drop(file);
                    let good = received == items[i].size && ctx.finish().as_ref() == sha256;
                    let kept = if good {
                        let target = free_path(library, &clean_name(&items[i].file_name));
                        fs::rename(&part, &target).ok().map(|_| target)
                    } else {
                        None
                    };
                    let _ = fs::remove_file(&part);
                    wire::write(
                        stream,
                        &Message::Stored {
                            index: i as u32,
                            ok: kept.is_some(),
                        },
                    )?;
                    match kept {
                        Some(path) => {
                            report.sent += 1;
                            stored(i, &path);
                            report.paths[i] = Some(path);
                        }
                        None => report.failed += 1,
                    }
                    p.files_done += 1;
                    progress(&p);
                }
                Message::Done => return Ok(()),
                Message::Cancel => {
                    report.cancelled = true;
                    return Ok(());
                }
                _ => return Err(Error::Protocol),
            }
        }
    })();
    if let Some((_, part, file, _, _)) = current.take() {
        drop(file);
        let _ = fs::remove_file(part);
    }
    let _ = fs::remove_dir(&incoming);
    result.map(|_| report)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cleans_names() {
        assert_eq!(clean_name("../../etc/passwd"), "passwd");
        assert_eq!(clean_name("C:\\x\\Titre: \"live\".opus"), "Titre live.opus");
        assert_eq!(clean_name("..."), "morceau");
        assert_eq!(clean_name("a\nb.mp3"), "ab.mp3");
    }

    #[test]
    fn finds_free_names() {
        let dir = std::env::temp_dir().join(format!("th-share-free-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        assert_eq!(free_path(&dir, "a.mp3"), dir.join("a.mp3"));
        fs::write(dir.join("a.mp3"), b"x").unwrap();
        assert_eq!(free_path(&dir, "a.mp3"), dir.join("a (2).mp3"));
        let item = Item {
            file_name: "a.mp3".into(),
            size: 1,
            ..Item::default()
        };
        assert_eq!(already_have(&dir, &item, &[]), Some(dir.join("a.mp3")));
        let item = Item {
            file_name: "b.mp3".into(),
            title: "T".into(),
            artist: "A".into(),
            duration_ms: 10_000,
            size: 5,
            ..Item::default()
        };
        let known = [KnownTrack {
            path: dir.join("z.opus"),
            title: "t".into(),
            artist: "a".into(),
            duration_ms: 11_500,
        }];
        assert_eq!(already_have(&dir, &item, &known), Some(dir.join("z.opus")));
        // Kept elsewhere (Android's Music folder): found by name and size.
        let elsewhere = dir.join("music");
        fs::create_dir_all(&elsewhere).unwrap();
        fs::write(elsewhere.join("c.mp3"), b"abc").unwrap();
        let item = Item {
            file_name: "c.mp3".into(),
            size: 3,
            ..Item::default()
        };
        let known = [KnownTrack {
            path: elsewhere.join("c.mp3"),
            ..KnownTrack::default()
        }];
        assert_eq!(
            already_have(&dir, &item, &known),
            Some(elsewhere.join("c.mp3"))
        );
        let _ = fs::remove_dir_all(dir);
    }
}
