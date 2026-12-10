use std::path::{Path, PathBuf};

use thigh_high_core::library::{self, Track};

/// A track as the Dart side sees it.
pub struct TrackInfo {
    pub path: String,
    pub title: String,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub genre: Option<String>,
    pub duration_ms: Option<u32>,
}

impl From<Track> for TrackInfo {
    fn from(track: Track) -> Self {
        Self {
            path: track.path.to_string_lossy().into_owned(),
            title: track.title,
            artist: track.artist,
            album: track.album,
            genre: track.genre,
            duration_ms: track
                .duration
                .map(|d| d.as_millis().min(u32::MAX as u128) as u32),
        }
    }
}

/// Every audio file in `dir`, read from its tags.
pub fn scan_library(dir: String) -> anyhow::Result<Vec<TrackInfo>> {
    let tracks = library::scan(Path::new(&dir)).map_err(|e| anyhow::anyhow!("{e:#}"))?;
    Ok(tracks.into_iter().map(TrackInfo::from).collect())
}

/// One file's tags (after an import or a genre change).
pub fn read_track(path: String) -> TrackInfo {
    Track::read(PathBuf::from(path)).into()
}

pub fn is_audio_file(path: String) -> bool {
    library::is_audio(Path::new(&path))
}
