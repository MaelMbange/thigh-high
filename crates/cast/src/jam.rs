//! A jam: a broadcast where every listener can add tracks to a shared pool
//! (or take them off), played by the host for everyone.
//!
//! Guests send the file of a track they add over a second connection
//! ([`crate::wire::JAM_CONTROL`]). The host keeps it in a folder of its own,
//! emptied when the track has played, is taken off or the jam ends: nothing
//! reaches its library.

use std::path::{Path, PathBuf};

use crate::wire::PoolEntry;

/// Tracks in the pool at most.
pub const MAX_POOL: usize = 200;
/// Largest file a guest may send.
pub const MAX_FILE: u64 = 150 * 1024 * 1024;
/// Guests' files kept at once, all together.
pub const MAX_STORED: u64 = 800 * 1024 * 1024;

/// Where the host reads a track of the pool from.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum JamSource {
    /// One of the host's own tracks: whatever key the host gave (a URI).
    Local(String),
    /// A guest's file, received into the jam's folder.
    File(PathBuf),
}

/// A track of the pool, as the host sees it.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct JamItem {
    pub id: u32,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
    pub added_by: String,
    /// False while a guest's file is still arriving.
    pub ready: bool,
    pub source: JamSource,
}

struct Entry {
    item: JamItem,
    cover: Option<Vec<u8>>,
    size: u64,
    received: u64,
    /// The control connection sending its file, until it is all there.
    uploader: Option<u64>,
}

pub(crate) struct Jam {
    dir: PathBuf,
    entries: Vec<Entry>,
    next: u32,
    now: u32,
}

/// Short, printable text from a guest.
fn clean(text: &str, max: usize) -> String {
    text.chars().filter(|c| !c.is_control()).take(max).collect()
}

impl Jam {
    pub(crate) fn new(dir: &Path) -> std::io::Result<Self> {
        let _ = std::fs::remove_dir_all(dir);
        std::fs::create_dir_all(dir)?;
        Ok(Self {
            dir: dir.to_path_buf(),
            entries: Vec::new(),
            next: 1,
            now: 0,
        })
    }

    fn take_id(&mut self) -> u32 {
        let id = self.next;
        self.next = self.next.wrapping_add(1).clamp(1, u32::MAX - 1);
        id
    }

    pub(crate) fn add_local(
        &mut self,
        title: &str,
        artist: &str,
        album: &str,
        duration_ms: u64,
        key: String,
        added_by: &str,
    ) -> Option<u32> {
        if self.entries.len() >= MAX_POOL {
            return None;
        }
        let id = self.take_id();
        self.entries.push(Entry {
            item: JamItem {
                id,
                title: clean(title, 200),
                artist: clean(artist, 200),
                album: clean(album, 200),
                duration_ms,
                added_by: clean(added_by, 64),
                ready: true,
                source: JamSource::Local(key),
            },
            cover: None,
            size: 0,
            received: 0,
            uploader: None,
        });
        Some(id)
    }

    fn stored(&self) -> u64 {
        self.entries
            .iter()
            .filter(|e| matches!(e.item.source, JamSource::File(_)))
            .map(|e| e.size)
            .sum()
    }

    /// A guest's track, whose file comes next. None when the pool or the
    /// folder is full, or the file too large.
    #[allow(clippy::too_many_arguments)]
    pub(crate) fn add_upload(
        &mut self,
        title: &str,
        artist: &str,
        album: &str,
        duration_ms: u64,
        size: u64,
        cover: Option<Vec<u8>>,
        added_by: &str,
        uploader: u64,
    ) -> Option<(u32, PathBuf)> {
        if self.entries.len() >= MAX_POOL
            || size == 0
            || size > MAX_FILE
            || self.stored() + size > MAX_STORED
        {
            return None;
        }
        let id = self.take_id();
        let path = self.dir.join(format!("{id}.audio"));
        self.entries.push(Entry {
            item: JamItem {
                id,
                title: clean(title, 200),
                artist: clean(artist, 200),
                album: clean(album, 200),
                duration_ms,
                added_by: clean(added_by, 64),
                ready: false,
                source: JamSource::File(path.clone()),
            },
            cover: cover.filter(|c| c.len() <= 512 * 1024),
            size,
            received: 0,
            uploader: Some(uploader),
        });
        Some((id, path))
    }

    /// Counts `n` more bytes of `id`'s file from `uploader`; false when they
    /// don't belong there (taken off meanwhile, or more than announced).
    pub(crate) fn received(&mut self, id: u32, uploader: u64, n: u64) -> bool {
        let Some(entry) = self
            .entries
            .iter_mut()
            .find(|e| e.item.id == id && e.uploader == Some(uploader))
        else {
            return false;
        };
        if entry.received + n > entry.size {
            return false;
        }
        entry.received += n;
        true
    }

    /// The whole file is there: the track can play.
    pub(crate) fn finish(&mut self, id: u32, uploader: u64) -> bool {
        match self
            .entries
            .iter_mut()
            .find(|e| e.item.id == id && e.uploader == Some(uploader))
        {
            Some(entry) if entry.received == entry.size => {
                entry.uploader = None;
                entry.item.ready = true;
                true
            }
            _ => false,
        }
    }

    /// Takes a track off and deletes its file, if it came from a guest.
    pub(crate) fn remove(&mut self, id: u32) -> bool {
        let Some(at) = self.entries.iter().position(|e| e.item.id == id) else {
            return false;
        };
        let entry = self.entries.remove(at);
        if let JamSource::File(path) = &entry.item.source {
            let _ = std::fs::remove_file(path);
        }
        if self.now == id {
            self.now = 0;
        }
        true
    }

    /// Takes off the files a connection left half sent.
    pub(crate) fn drop_unfinished(&mut self, uploader: u64) -> bool {
        let ids: Vec<u32> = self
            .entries
            .iter()
            .filter(|e| e.uploader == Some(uploader))
            .map(|e| e.item.id)
            .collect();
        for id in &ids {
            self.remove(*id);
        }
        !ids.is_empty()
    }

    pub(crate) fn set_now(&mut self, id: u32) {
        self.now = if self.entries.iter().any(|e| e.item.id == id) {
            id
        } else {
            0
        };
    }

    pub(crate) fn items(&self) -> Vec<JamItem> {
        self.entries.iter().map(|e| e.item.clone()).collect()
    }

    pub(crate) fn cover(&self, id: u32) -> Option<Vec<u8>> {
        self.entries
            .iter()
            .find(|e| e.item.id == id)
            .and_then(|e| e.cover.clone())
    }

    /// What everyone sees: the pool in order and what plays.
    pub(crate) fn pool(&self) -> (u32, Vec<PoolEntry>) {
        let entries = self
            .entries
            .iter()
            .map(|e| PoolEntry {
                id: e.item.id,
                title: e.item.title.clone(),
                artist: e.item.artist.clone(),
                duration_ms: e.item.duration_ms,
                added_by: e.item.added_by.clone(),
                ready: e.item.ready,
            })
            .collect();
        (self.now, entries)
    }

    /// Deletes every file received.
    pub(crate) fn clear(&mut self) {
        self.entries.clear();
        self.now = 0;
        let _ = std::fs::remove_dir_all(&self.dir);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn uploads_play_once_whole_and_leave_no_file() {
        let dir = std::env::temp_dir().join(format!("thigh-high-jam-{}", std::process::id()));
        let mut jam = Jam::new(&dir).unwrap();
        let local = jam
            .add_local("A", "B", "", 1, "content://1".into(), "Hôte")
            .unwrap();
        let (id, path) = jam
            .add_upload("T", "", "", 2, 4, None, "Invité", 7)
            .unwrap();
        std::fs::write(&path, b"abcd").unwrap();
        assert!(!jam.items()[1].ready);
        // Another connection can't send that file, nor more than announced.
        assert!(!jam.received(id, 8, 4));
        assert!(!jam.received(id, 7, 5));
        assert!(jam.received(id, 7, 4));
        assert!(jam.finish(id, 7));
        assert!(jam.items()[1].ready);
        jam.set_now(local);
        assert_eq!(jam.pool().0, local);
        assert!(jam.remove(id));
        assert!(!path.exists());
        assert!(jam.remove(local));
        assert_eq!(jam.pool().0, 0);
        jam.clear();
        assert!(!dir.exists());
    }

    #[test]
    fn half_sent_files_go_with_their_connection() {
        let dir = std::env::temp_dir().join(format!("thigh-high-jam-half-{}", std::process::id()));
        let mut jam = Jam::new(&dir).unwrap();
        assert!(
            jam.add_upload("T", "", "", 2, MAX_FILE + 1, None, "x", 1)
                .is_none()
        );
        let (_, path) = jam.add_upload("T", "", "", 2, 10, None, "x", 1).unwrap();
        std::fs::write(&path, b"abc").unwrap();
        assert!(jam.drop_unfinished(1));
        assert!(jam.items().is_empty());
        assert!(!path.exists());
        jam.clear();
    }
}
