//! Decodes an audio file to interleaved stereo f32 with Symphonia.
//!
//! iOS can't play the Opus files yt-dlp usually produces, and the visuals need
//! the samples anyway, so the Flutter app decodes in Rust on every platform
//! (the Android app uses the system codecs, the terminal app ffmpeg).

use std::fs::File;
use std::path::Path;
use std::sync::LazyLock;

use eyre::{Result, WrapErr, eyre};
use symphonia::core::codecs::audio::{AudioDecoder, AudioDecoderOptions};
use symphonia::core::codecs::registry::CodecRegistry;
use symphonia::core::errors::Error;
use symphonia::core::formats::probe::Hint;
use symphonia::core::formats::{FormatOptions, FormatReader, SeekMode, SeekTo, TrackType};
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::MetadataOptions;
use symphonia::core::units::Time;
use symphonia_adapter_libopus::OpusDecoder;

/// Symphonia's own codecs plus libopus, which Symphonia lacks.
static CODECS: LazyLock<CodecRegistry> = LazyLock::new(|| {
    let mut registry = CodecRegistry::new();
    registry.register_audio_decoder::<OpusDecoder>();
    symphonia::default::register_enabled_codecs(&mut registry);
    registry
});

pub struct Decoder {
    format: Box<dyn FormatReader>,
    decoder: Box<dyn AudioDecoder>,
    track_id: u32,
    sample_rate: u32,
    /// Total length in seconds, when the container says.
    duration: Option<f64>,
    scratch: Vec<f32>,
    /// Packets read so far.
    packets: u64,
}

impl Decoder {
    pub fn open(path: &Path) -> Result<Self> {
        let file = File::open(path).wrap_err_with(|| format!("opening {}", path.display()))?;
        let stream = MediaSourceStream::new(Box::new(file), Default::default());
        let mut hint = Hint::new();
        if let Some(ext) = path.extension().and_then(|e| e.to_str()) {
            hint.with_extension(ext);
        }
        let format = symphonia::default::get_probe()
            .probe(
                &hint,
                stream,
                FormatOptions::default(),
                MetadataOptions::default(),
            )
            .wrap_err("unrecognised audio format")?;
        let track = format
            .default_track(TrackType::Audio)
            .ok_or_else(|| eyre!("no audio track"))?;
        let params = track
            .codec_params
            .as_ref()
            .and_then(|p| p.audio())
            .ok_or_else(|| eyre!("no audio parameters"))?;
        let decoder = CODECS
            .make_audio_decoder(params, &AudioDecoderOptions::default())
            .wrap_err("unsupported codec")?;
        let sample_rate = params.sample_rate.unwrap_or(48_000);
        let duration = match (track.time_base, track.num_frames) {
            (Some(base), Some(frames)) => base
                .calc_time(symphonia::core::units::Timestamp::new(frames as i64))
                .map(|t| t.as_secs_f64()),
            _ => None,
        };
        let track_id = track.id;
        Ok(Self {
            format,
            decoder,
            track_id,
            sample_rate,
            duration,
            scratch: Vec::new(),
            packets: 0,
        })
    }

    pub fn sample_rate(&self) -> u32 {
        self.sample_rate
    }

    pub fn duration(&self) -> Option<f64> {
        self.duration
    }

    /// The next block as interleaved stereo, or None at the end of the file.
    /// Mono is duplicated, extra channels are dropped.
    pub fn next_stereo(&mut self) -> Result<Option<Vec<f32>>> {
        loop {
            let packet = match self.format.next_packet() {
                Ok(Some(packet)) => packet,
                Ok(None) => return Ok(None),
                Err(Error::IoError(e)) if e.kind() == std::io::ErrorKind::UnexpectedEof => {
                    return Ok(None);
                }
                // Some MP4 files (moov after the audio) end with a parse
                // error once the last packet is read: treat it as the end.
                Err(Error::DecodeError(_)) if self.packets > 0 => return Ok(None),
                Err(e) => return Err(e.into()),
            };
            if packet.track_id != self.track_id {
                continue;
            }
            self.packets += 1;
            let buffer = match self.decoder.decode(&packet) {
                Ok(buffer) => buffer,
                // A damaged packet: skip it rather than stop the song.
                Err(Error::DecodeError(_)) => continue,
                Err(e) => return Err(e.into()),
            };
            let spec = buffer.spec();
            let channels = spec.channels().count().max(1);
            // The real rate is only known for sure once decoding starts.
            self.sample_rate = spec.rate();
            buffer.copy_to_vec_interleaved(&mut self.scratch);
            let frames = self.scratch.len() / channels;
            let mut stereo = Vec::with_capacity(frames * 2);
            for frame in self.scratch.chunks_exact(channels) {
                let left = frame[0];
                let right = if channels > 1 { frame[1] } else { left };
                stereo.push(left);
                stereo.push(right);
            }
            if stereo.is_empty() {
                continue;
            }
            return Ok(Some(stereo));
        }
    }

    /// Jumps to `seconds` and returns where decoding actually resumes.
    pub fn seek(&mut self, seconds: f64) -> Result<f64> {
        let time = Time::try_from_secs_f64(seconds.max(0.0)).unwrap_or(Time::ZERO);
        let seeked = self.format.seek(
            SeekMode::Accurate,
            SeekTo::Time {
                time,
                track_id: Some(self.track_id),
            },
        )?;
        self.decoder.reset();
        let base = self
            .format
            .tracks()
            .iter()
            .find(|t| t.id == self.track_id)
            .and_then(|t| t.time_base);
        Ok(base
            .and_then(|b| b.calc_time(seeked.actual_ts))
            .map(|t| t.as_secs_f64())
            .unwrap_or(seconds))
    }
}

/// Decodes `length` seconds from `start` as mono at `rate` Hz, for the genre
/// model (16 kHz mono excerpt from the middle of the track).
pub fn excerpt_mono(path: &Path, start: f64, length: f64, rate: u32) -> Result<Vec<f32>> {
    let mut decoder = Decoder::open(path)?;
    let mut position = if start > 0.0 {
        decoder.seek(start).unwrap_or(0.0)
    } else {
        0.0
    };
    let mut mono = Vec::new();
    let mut source_rate = decoder.sample_rate();
    while let Some(stereo) = decoder.next_stereo()? {
        source_rate = decoder.sample_rate();
        let frames = stereo.len() / 2;
        let block = frames as f64 / source_rate as f64;
        // Accurate seeks may resume a little early: drop what's before `start`.
        let skip = if position < start {
            (((start - position) * source_rate as f64) as usize).min(frames)
        } else {
            0
        };
        position += block;
        mono.extend(
            stereo[skip * 2..]
                .chunks_exact(2)
                .map(|lr| (lr[0] + lr[1]) * 0.5),
        );
        if mono.len() as f64 >= length * source_rate as f64 {
            break;
        }
    }
    mono.truncate((length * source_rate as f64) as usize);
    Ok(resample_linear(&mono, source_rate, rate))
}

/// Linear resampling; when downsampling, each output sample averages the
/// input it covers so high frequencies don't fold back (good enough for the
/// model's 16 kHz input).
fn resample_linear(input: &[f32], from: u32, to: u32) -> Vec<f32> {
    if from == to || input.is_empty() {
        return input.to_vec();
    }
    let ratio = from as f64 / to as f64;
    let len = (input.len() as f64 / ratio) as usize;
    (0..len)
        .map(|i| {
            let x = i as f64 * ratio;
            if ratio > 1.0 {
                let start = x as usize;
                let end = (((i + 1) as f64 * ratio) as usize).clamp(start + 1, input.len());
                input[start..end].iter().sum::<f32>() / (end - start) as f32
            } else {
                let i0 = x as usize;
                let i1 = (i0 + 1).min(input.len() - 1);
                let t = (x - i0 as f64) as f32;
                input[i0] * (1.0 - t) + input[i1] * t
            }
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Test files made with `ffmpeg -f lavfi -i sine=frequency=440:duration=12`;
    /// set THIGH_HIGH_TEST_AUDIO to the folder holding test.{opus,mp3,m4a,flac}.
    fn sample(ext: &str) -> Option<std::path::PathBuf> {
        let dir = std::env::var_os("THIGH_HIGH_TEST_AUDIO")?;
        let name = if ext.contains('.') {
            ext.to_string()
        } else {
            format!("test.{ext}")
        };
        Some(Path::new(&dir).join(name))
    }

    #[test]
    fn decodes_and_seeks_every_format() {
        for ext in ["opus", "mp3", "m4a", "flac", "fast.m4a"] {
            let Some(path) = sample(ext) else { return };
            let mut decoder = Decoder::open(&path).unwrap();
            let mut frames = 0;
            while let Some(block) = decoder.next_stereo().unwrap() {
                frames += block.len() / 2;
            }
            let seconds = frames as f64 / decoder.sample_rate() as f64;
            assert!((seconds - 12.0).abs() < 0.2, "{ext}: {seconds}s");
            // MP4 without faststart can't seek once read to the end: reopen.
            let mut decoder = Decoder::open(&path).unwrap();
            let at = decoder.seek(6.0).unwrap();
            assert!((at - 6.0).abs() < 0.5, "{ext}: seeked to {at}");
            assert!(
                decoder.next_stereo().unwrap().is_some(),
                "{ext}: nothing after seek"
            );
        }
    }

    #[test]
    fn excerpt_has_the_requested_length() {
        let Some(path) = sample("opus") else { return };
        let mono = excerpt_mono(&path, 2.0, 5.0, 16_000).unwrap();
        assert_eq!(mono.len(), 5 * 16_000);
        let peak = mono.iter().fold(0f32, |m, s| m.max(s.abs()));
        // lavfi sines peak at 1/8.
        assert!(peak > 0.05, "silent excerpt: {peak}");
    }
}
