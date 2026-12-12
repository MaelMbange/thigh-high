//! Audio engine for the Flutter app: a decoder thread fills a buffer at the
//! output device's rate, the device callback drains it.
//!
//! The queue, shuffle and loop live in Dart; this only plays one file at a
//! time and reports where it is. Dart polls [`Engine::status`] a few times a
//! second, and starts the next track when `completed` changes.

use std::collections::VecDeque;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::mpsc::{self, Receiver, RecvTimeoutError, Sender};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

use audioadapter_buffers::direct::InterleavedSlice;
use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use eyre::{Result, eyre};
use rubato::{Fft, FixedSync, Resampler};
use thigh_high_core::analysis::{Spectrum, Tap};

use crate::decoder::Decoder;

/// How much decoded audio to keep ahead of the device, in seconds.
const AHEAD: f64 = 0.5;

pub struct Status {
    pub path: Option<String>,
    pub position: f64,
    pub duration: Option<f64>,
    pub playing: bool,
    /// Bumped each time a track plays to its end.
    pub completed: u64,
    pub error: Option<String>,
}

enum Command {
    Load { path: PathBuf, start: f64 },
    Seek(f64),
    Stop,
}

struct Shared {
    /// Interleaved stereo at the device rate.
    buffer: Mutex<Buffer>,
    paused: AtomicBool,
    volume: AtomicU32,
    completed: AtomicU64,
    device_rate: u32,
    tap: Tap,
    info: Mutex<Info>,
}

#[derive(Default)]
struct Buffer {
    samples: VecDeque<f32>,
    /// Track position, in seconds, of the first sample ever put in `samples`
    /// since the last load or seek.
    base: f64,
    /// Frames handed to the device since then.
    played: u64,
    /// The decoder reached the end of the file.
    drained: bool,
    /// Something is loaded (false after stop or the end of a track).
    active: bool,
}

#[derive(Default)]
struct Info {
    path: Option<String>,
    duration: Option<f64>,
    error: Option<String>,
}

pub struct Engine {
    shared: Arc<Shared>,
    commands: Sender<Command>,
    spectrum: Mutex<Spectrum>,
}

impl Engine {
    /// Opens the default output device. On iOS the app must have set its
    /// audio session to the playback category first (AppDelegate.swift).
    pub fn new() -> Result<Self> {
        let (ready_tx, ready_rx) = mpsc::channel();
        let (commands, command_rx) = mpsc::channel();
        // cpal streams aren't Send everywhere: the stream lives on its own thread.
        thread::Builder::new()
            .name("audio-output".into())
            .spawn(move || {
                let result = open_output();
                match result {
                    Ok((stream, shared)) => {
                        let _ = ready_tx.send(Ok(shared.clone()));
                        decode_loop(&shared, command_rx);
                        drop(stream);
                    }
                    Err(e) => {
                        let _ = ready_tx.send(Err(e));
                    }
                }
            })?;
        let shared = ready_rx
            .recv()
            .map_err(|_| eyre!("audio thread stopped"))??;
        Ok(Self {
            shared,
            commands,
            spectrum: Mutex::new(Spectrum::new()),
        })
    }

    pub fn load(&self, path: String, start: f64, play: bool) {
        self.shared.paused.store(!play, Ordering::Relaxed);
        let _ = self.commands.send(Command::Load {
            path: PathBuf::from(path),
            start,
        });
    }

    pub fn play(&self) {
        self.shared.paused.store(false, Ordering::Relaxed);
    }

    pub fn pause(&self) {
        self.shared.paused.store(true, Ordering::Relaxed);
    }

    pub fn seek(&self, seconds: f64) {
        let _ = self.commands.send(Command::Seek(seconds));
    }

    pub fn stop(&self) {
        let _ = self.commands.send(Command::Stop);
    }

    /// 0.0 to 1.0.
    pub fn set_volume(&self, volume: f32) {
        self.shared
            .volume
            .store(volume.clamp(0.0, 1.0).to_bits(), Ordering::Relaxed);
    }

    pub fn status(&self) -> Status {
        let (position, active) = {
            let buffer = self.shared.buffer.lock().unwrap();
            (
                buffer.base + buffer.played as f64 / self.shared.device_rate as f64,
                buffer.active,
            )
        };
        let info = self.shared.info.lock().unwrap();
        Status {
            path: info.path.clone(),
            position,
            duration: info.duration,
            playing: active && !self.shared.paused.load(Ordering::Relaxed),
            completed: self.shared.completed.load(Ordering::Relaxed),
            error: info.error.clone(),
        }
    }

    /// The output device's rate, which the waveform is sampled at.
    pub fn sample_rate(&self) -> u32 {
        self.shared.device_rate
    }

    /// The last `count` mono samples played, for the oscilloscope.
    pub fn waveform(&self, count: usize) -> Vec<f32> {
        self.shared.tap.waveform(count)
    }

    /// `count` smoothed frequency bars, 0.0 to 1.0.
    pub fn spectrum(&self, count: usize) -> Vec<f32> {
        let mut spectrum = self.spectrum.lock().unwrap();
        spectrum.update(&self.shared.tap, count).to_vec()
    }

    /// Bass, mid and treble levels of the last [`Engine::spectrum`] call.
    pub fn bands(&self) -> [f32; 3] {
        self.spectrum.lock().unwrap().bands()
    }
}

impl Drop for Engine {
    fn drop(&mut self) {
        let _ = self.commands.send(Command::Stop);
    }
}

fn open_output() -> Result<(cpal::Stream, Arc<Shared>)> {
    let host = cpal::default_host();
    let device = host
        .default_output_device()
        .ok_or_else(|| eyre!("no audio output"))?;
    let supported = device.default_output_config()?;
    let config: cpal::StreamConfig = supported.config();
    let channels = config.channels as usize;
    let shared = Arc::new(Shared {
        buffer: Mutex::new(Buffer::default()),
        paused: AtomicBool::new(true),
        volume: AtomicU32::new(1.0f32.to_bits()),
        completed: AtomicU64::new(0),
        device_rate: config.sample_rate,
        tap: Tap::new(config.sample_rate),
        info: Mutex::new(Info::default()),
    });
    let callback_shared = shared.clone();
    let mut stereo = Vec::new();
    let stream = device.build_output_stream::<f32, _, _>(
        config,
        move |out: &mut [f32], _| fill(&callback_shared, out, channels, &mut stereo),
        |err| eprintln!("audio output: {err}"),
        None,
    )?;
    stream.play()?;
    Ok((stream, shared))
}

/// The device callback: never allocates once `stereo` has grown, never blocks
/// on the decoder for long (it only holds the buffer lock briefly).
fn fill(shared: &Shared, out: &mut [f32], channels: usize, stereo: &mut Vec<f32>) {
    let frames = out.len() / channels.max(1);
    stereo.clear();
    stereo.resize(frames * 2, 0.0);
    let mut finished = false;
    if !shared.paused.load(Ordering::Relaxed) {
        if let Ok(mut buffer) = shared.buffer.lock()
            && buffer.active
        {
            {
                let available = (buffer.samples.len() / 2).min(frames);
                for (slot, sample) in stereo.iter_mut().zip(buffer.samples.drain(..available * 2)) {
                    *slot = sample;
                }
                buffer.played += available as u64;
                if buffer.drained && buffer.samples.is_empty() {
                    buffer.active = false;
                    finished = true;
                }
            }
        }
        shared.tap.push(stereo);
    }
    if finished {
        shared.completed.fetch_add(1, Ordering::Relaxed);
    }
    let volume = f32::from_bits(shared.volume.load(Ordering::Relaxed));
    for (frame, lr) in out.chunks_exact_mut(channels).zip(stereo.chunks_exact(2)) {
        match frame.len() {
            1 => frame[0] = (lr[0] + lr[1]) * 0.5 * volume,
            _ => {
                frame[0] = lr[0] * volume;
                frame[1] = lr[1] * volume;
                for extra in &mut frame[2..] {
                    *extra = 0.0;
                }
            }
        }
    }
}

/// Converts decoded blocks to the device rate, keeping what's left over
/// between calls.
struct StreamResampler {
    resampler: Option<Fft<f32>>,
    pending: Vec<f32>,
}

impl StreamResampler {
    fn new(from: u32, to: u32) -> Self {
        let resampler = (from != to)
            .then(|| Fft::<f32>::new(from as usize, to as usize, 1024, 2, FixedSync::Input).ok())
            .flatten();
        Self {
            resampler,
            pending: Vec::new(),
        }
    }

    fn process(&mut self, stereo: Vec<f32>, flush: bool) -> Vec<f32> {
        let Some(resampler) = self.resampler.as_mut() else {
            return stereo;
        };
        self.pending.extend(stereo);
        let mut out = Vec::new();
        loop {
            let needed = resampler.input_frames_next();
            let have = self.pending.len() / 2;
            if have < needed && !(flush && have > 0) {
                break;
            }
            let take = have.min(needed);
            let input = match InterleavedSlice::new(&self.pending[..take * 2], 2, take) {
                Ok(input) => input,
                Err(_) => break,
            };
            let indexing = rubato::Indexing {
                input_offset: 0,
                output_offset: 0,
                partial_len: (take < needed).then_some(take),
                active_channels_mask: None,
            };
            match resampler.process(&input, Some(&indexing)) {
                Ok(block) => out.extend(block.take_data()),
                Err(_) => break,
            }
            self.pending.drain(..take * 2);
        }
        out
    }
}

fn decode_loop(shared: &Shared, commands: Receiver<Command>) {
    let target = (AHEAD * shared.device_rate as f64) as usize * 2;
    let mut current: Option<(Decoder, StreamResampler)> = None;
    loop {
        let full = shared.buffer.lock().unwrap().samples.len() >= target;
        let command = if current.is_none() {
            match commands.recv() {
                Ok(command) => Some(command),
                Err(_) => return,
            }
        } else if full {
            match commands.recv_timeout(Duration::from_millis(20)) {
                Ok(command) => Some(command),
                Err(RecvTimeoutError::Timeout) => None,
                Err(RecvTimeoutError::Disconnected) => return,
            }
        } else {
            match commands.try_recv() {
                Ok(command) => Some(command),
                Err(mpsc::TryRecvError::Empty) => None,
                Err(mpsc::TryRecvError::Disconnected) => return,
            }
        };
        // A seek once the file is fully decoded (or after its end) reopens it:
        // some formats can't seek back once read to the end.
        let command = match command {
            Some(Command::Seek(seconds)) if current.is_none() => {
                let path = shared.info.lock().unwrap().path.clone();
                path.map(|path| Command::Load {
                    path: PathBuf::from(path),
                    start: seconds,
                })
            }
            other => other,
        };
        match command {
            Some(Command::Load { path, start }) => {
                current = None;
                reset(shared, 0.0, false);
                let mut info = shared.info.lock().unwrap();
                info.path = Some(path.to_string_lossy().into_owned());
                info.error = None;
                info.duration = None;
                match Decoder::open(&path) {
                    Ok(mut decoder) => {
                        info.duration = decoder.duration().or_else(|| {
                            thigh_high_core::library::Track::read(path.clone())
                                .duration
                                .map(|d| d.as_secs_f64())
                        });
                        drop(info);
                        let base = if start > 0.0 {
                            decoder.seek(start).unwrap_or(0.0)
                        } else {
                            0.0
                        };
                        let resampler =
                            StreamResampler::new(decoder.sample_rate(), shared.device_rate);
                        reset(shared, base, true);
                        current = Some((decoder, resampler));
                    }
                    Err(e) => {
                        info.error = Some(format!("{e:#}"));
                    }
                }
                continue;
            }
            Some(Command::Seek(seconds)) => {
                if let Some((decoder, resampler)) = current.as_mut() {
                    let base = decoder.seek(seconds).unwrap_or(seconds);
                    *resampler = StreamResampler::new(decoder.sample_rate(), shared.device_rate);
                    reset(shared, base, true);
                }
                continue;
            }
            Some(Command::Stop) => {
                current = None;
                reset(shared, 0.0, false);
                shared.info.lock().unwrap().path = None;
                continue;
            }
            None => {}
        }
        if full {
            continue;
        }
        let Some((decoder, resampler)) = current.as_mut() else {
            continue;
        };
        match decoder.next_stereo() {
            Ok(Some(block)) => {
                let converted = resampler.process(block, false);
                shared.buffer.lock().unwrap().samples.extend(converted);
            }
            Ok(None) => {
                let tail = resampler.process(Vec::new(), true);
                let mut buffer = shared.buffer.lock().unwrap();
                buffer.samples.extend(tail);
                buffer.drained = true;
                drop(buffer);
                current = None;
            }
            Err(e) => {
                shared.info.lock().unwrap().error = Some(format!("{e:#}"));
                let mut buffer = shared.buffer.lock().unwrap();
                buffer.drained = true;
                drop(buffer);
                current = None;
            }
        }
    }
}

fn reset(shared: &Shared, base: f64, active: bool) {
    let mut buffer = shared.buffer.lock().unwrap();
    buffer.samples.clear();
    buffer.base = base;
    buffer.played = 0;
    buffer.drained = false;
    buffer.active = active;
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Instant;

    /// Needs an output device and THIGH_HIGH_TEST_AUDIO (see decoder tests).
    /// In a container, an ALSA `type null` default device works (it plays
    /// faster than real time).
    #[test]
    fn plays_seeks_and_completes() {
        let Some(dir) = std::env::var_os("THIGH_HIGH_TEST_AUDIO") else {
            return;
        };
        let engine = Engine::new().unwrap();
        let path = std::path::Path::new(&dir).join("test.opus");
        engine.load(path.to_string_lossy().into_owned(), 0.0, true);
        let wait = |what: &str, done: &dyn Fn(&Status) -> bool| {
            let start = Instant::now();
            loop {
                let status = engine.status();
                if done(&status) {
                    return status;
                }
                assert!(start.elapsed() < Duration::from_secs(20), "{what}");
                thread::sleep(Duration::from_millis(5));
            }
        };
        let status = wait("never started", &|s| s.position > 0.5);
        assert!(status.playing);
        assert!((status.duration.unwrap() - 12.0).abs() < 0.2);
        assert!(engine.waveform(256).iter().any(|s| s.abs() > 0.01));
        engine.seek(10.0);
        wait("seek ignored", &|s| s.position >= 10.0 && s.position < 11.5);
        let status = wait("never completed", &|s| s.completed == 1);
        assert!(!status.playing);
        // Seeking after the end reopens the file.
        engine.seek(3.0);
        wait("no restart", &|s| s.playing && s.position >= 3.0);
        engine.pause();
        let paused = engine.status().position;
        thread::sleep(Duration::from_millis(100));
        assert!((engine.status().position - paused).abs() < 0.05);
        assert!(!engine.status().playing);
    }
}
