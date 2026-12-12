use std::path::Path;
use std::sync::Mutex;
use std::time::Duration;

use thigh_high_core::genre::{self, Classifier};

use crate::decoder;

/// Loading the model takes a moment: done once, on first use.
static CLASSIFIER: Mutex<Option<Classifier>> = Mutex::new(None);

/// Listens to the middle of the track and returns its most likely genre, or
/// None if none stands out. Slow (a second or two): call it off the UI.
pub fn detect_genre(path: String, duration_ms: Option<u32>) -> anyhow::Result<Option<String>> {
    let duration = duration_ms.map(|ms| Duration::from_millis(ms as u64));
    let start = genre::excerpt_start(duration);
    let audio = decoder::excerpt_mono(
        Path::new(&path),
        start,
        genre::EXCERPT_SECONDS,
        genre::SAMPLE_RATE,
    )
    .map_err(|e| anyhow::anyhow!("{e:#}"))?;
    let mut guard = CLASSIFIER.lock().map_err(|e| anyhow::anyhow!("{e}"))?;
    if guard.is_none() {
        *guard = Some(Classifier::new().map_err(|e| anyhow::anyhow!("{e:#}"))?);
    }
    guard
        .as_ref()
        .expect("just loaded")
        .detect(&audio)
        .map_err(|e| anyhow::anyhow!("{e:#}"))
}

/// Writes the genre into the file's tags.
pub fn save_genre(path: String, genre_name: String) -> anyhow::Result<()> {
    genre::save_genre(Path::new(&path), &genre_name).map_err(|e| anyhow::anyhow!("{e:#}"))
}
