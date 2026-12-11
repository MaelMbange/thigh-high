use flutter_rust_bridge::frb;

use crate::player::Engine;

/// Where playback is, polled by Dart a few times a second.
pub struct PlayerStatus {
    pub path: Option<String>,
    pub position_ms: u32,
    pub duration_ms: Option<u32>,
    pub playing: bool,
    /// Changes each time a track plays to its end: time for the next one.
    pub completed: u32,
    pub error: Option<String>,
}

fn ms(seconds: f64) -> u32 {
    (seconds.max(0.0) * 1000.0).min(u32::MAX as f64) as u32
}

/// The audio engine; Dart keeps one for the app's lifetime.
#[frb(opaque)]
pub struct AudioEngine(Engine);

impl AudioEngine {
    #[frb(sync)]
    pub fn create() -> anyhow::Result<AudioEngine> {
        Engine::new()
            .map(AudioEngine)
            .map_err(|e| anyhow::anyhow!("{e:#}"))
    }

    /// Opens `path` at `start_ms`, playing right away if `play`.
    #[frb(sync)]
    pub fn load(&self, path: String, start_ms: u32, play: bool) {
        self.0.load(path, start_ms as f64 / 1000.0, play);
    }

    #[frb(sync)]
    pub fn play(&self) {
        self.0.play();
    }

    #[frb(sync)]
    pub fn pause(&self) {
        self.0.pause();
    }

    #[frb(sync)]
    pub fn seek(&self, position_ms: u32) {
        self.0.seek(position_ms as f64 / 1000.0);
    }

    #[frb(sync)]
    pub fn stop(&self) {
        self.0.stop();
    }

    #[frb(sync)]
    pub fn set_volume(&self, volume: f32) {
        self.0.set_volume(volume);
    }

    #[frb(sync)]
    pub fn status(&self) -> PlayerStatus {
        let s = self.0.status();
        PlayerStatus {
            path: s.path,
            position_ms: ms(s.position),
            duration_ms: s.duration.map(ms),
            playing: s.playing,
            completed: s.completed as u32,
            error: s.error,
        }
    }

    /// Rate of the samples [`AudioEngine::waveform`] returns.
    #[frb(sync)]
    pub fn sample_rate(&self) -> u32 {
        self.0.sample_rate()
    }

    /// The last `count` mono samples played, -1.0 to 1.0 (oscilloscope).
    #[frb(sync)]
    pub fn waveform(&self, count: u32) -> Vec<f32> {
        self.0.waveform(count as usize)
    }

    /// `count` smoothed frequency bars, 0.0 to 1.0.
    #[frb(sync)]
    pub fn spectrum(&self, count: u32) -> Vec<f32> {
        self.0.spectrum(count as usize)
    }

    /// Bass, mid and treble of the last spectrum, for the pulse effects.
    #[frb(sync)]
    pub fn bands(&self) -> Vec<f32> {
        self.0.bands().to_vec()
    }
}
