//! Audio decoding (MP3, AAC/M4A, WAV, FLAC, OGG/Vorbis), resampling, waveform analysis and basic DSP.
//! Audio is processed packet by packet, so memory use does not grow with the length of the recording.

use crate::control::{CancelToken, Progress, ProgressListener};
use crate::error::{EngineError, EngineResult};
use crate::storage::{AtomicFile, STREAM_BUF};
use crate::Engine;
use rubato::{Resampler, SincFixedIn, SincInterpolationParameters, SincInterpolationType, WindowFunction};
use std::fs::File;
use std::io::{BufReader, BufWriter, Read, Seek, SeekFrom, Write};
use std::path::Path;
use std::sync::Arc;
use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::{DecoderOptions, CODEC_TYPE_NULL};
use symphonia::core::errors::Error as SymError;
use symphonia::core::formats::FormatOptions;
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;

/// Decoded audio longer than this (about 3 hours at 48 kHz) is refused.
const MAX_FRAMES: u64 = 520_000_000;
const PEAK_BLOCK: usize = 512;
const RESAMPLE_CHUNK: usize = 1024;

#[derive(uniffi::Record, Debug, Clone)]
pub struct AudioInfo {
    pub sample_rate: u32,
    pub channels: u32,
    pub duration_ms: u64,
}

#[derive(uniffi::Record, Debug, Clone)]
pub struct Waveform {
    /// One value 0..1 per bucket: the loudest sample in that slice of time.
    pub peaks: Vec<f32>,
    pub duration_ms: u64,
    /// Overall loudness 0..1.
    pub rms: f32,
}

#[derive(uniffi::Enum, Debug, Clone)]
pub enum AudioOp {
    Gain {
        db: f32,
    },
    /// Scales so the loudest sample reaches `peak` (0..1).
    Normalize {
        peak: f32,
    },
    LowPass {
        cutoff_hz: f32,
    },
    HighPass {
        cutoff_hz: f32,
    },
    FadeIn {
        millis: u32,
    },
    FadeOut {
        millis: u32,
    },
}

#[derive(uniffi::Record, Debug, Clone)]
pub struct AudioExportRequest {
    pub input_path: String,
    /// A 16-bit PCM WAV file is written here.
    pub output_path: String,
    /// 0 keeps the original rate.
    pub sample_rate: u32,
    pub mono: bool,
    pub ops: Vec<AudioOp>,
}

struct Chunk<'a> {
    interleaved: &'a [f32],
    channels: usize,
    rate: u32,
}

/// Streams every decoded packet to `sink`. Damaged packets are skipped; a file with no audio at all is an error.
fn decode(path: &str, max_bytes: u64, cancel: &CancelToken, mut sink: impl FnMut(Chunk) -> EngineResult<()>) -> EngineResult<()> {
    let file = File::open(path)?;
    if file.metadata()?.len() > max_bytes {
        return Err(EngineError::limit("audio file too large"));
    }
    let mut hint = Hint::new();
    if let Some(ext) = Path::new(path).extension().and_then(|e| e.to_str()) {
        hint.with_extension(ext);
    }
    let stream = MediaSourceStream::new(Box::new(file), Default::default());
    let probed = symphonia::default::get_probe()
        .format(&hint, stream, &FormatOptions::default(), &MetadataOptions::default())
        .map_err(|_| EngineError::unsupported("not a supported audio file"))?;
    let mut format = probed.format;
    let track = format
        .tracks()
        .iter()
        .find(|t| t.codec_params.codec != CODEC_TYPE_NULL)
        .ok_or_else(|| EngineError::unsupported("no audio track"))?;
    let track_id = track.id;
    let mut decoder = symphonia::default::get_codecs()
        .make(&track.codec_params, &DecoderOptions::default())
        .map_err(|_| EngineError::unsupported("audio codec not supported"))?;

    let mut buf: Option<SampleBuffer<f32>> = None;
    let mut frames = 0u64;
    let mut bad_packets = 0u32;
    loop {
        cancel.check()?;
        let packet = match format.next_packet() {
            Ok(p) => p,
            Err(SymError::IoError(e)) if e.kind() == std::io::ErrorKind::UnexpectedEof => break,
            Err(e) => return Err(e.into()),
        };
        if packet.track_id() != track_id {
            continue;
        }
        let decoded = match decoder.decode(&packet) {
            Ok(d) => d,
            Err(SymError::DecodeError(_)) if bad_packets < 64 => {
                bad_packets += 1;
                continue;
            }
            Err(e) => return Err(e.into()),
        };
        let spec = *decoded.spec();
        let channels = spec.channels.count();
        if channels == 0 || channels > 8 || spec.rate == 0 {
            return Err(EngineError::corrupted("impossible audio format"));
        }
        let needed = decoded.capacity() * channels;
        if buf.as_ref().is_none_or(|b| b.capacity() < needed) {
            buf = Some(SampleBuffer::new(decoded.capacity() as u64, spec));
        }
        let b = buf.as_mut().ok_or_else(|| EngineError::Internal {
            detail: "no sample buffer".into(),
        })?;
        b.copy_interleaved_ref(decoded);
        frames += (b.samples().len() / channels) as u64;
        if frames > MAX_FRAMES {
            return Err(EngineError::limit("audio is too long"));
        }
        sink(Chunk {
            interleaved: b.samples(),
            channels,
            rate: spec.rate,
        })?;
    }
    if frames == 0 {
        return Err(EngineError::corrupted("no audio could be decoded"));
    }
    Ok(())
}

/// RBJ biquad, one state per channel.
#[derive(Clone, Copy)]
struct Biquad {
    b: [f32; 3],
    a: [f32; 2],
    z: [f32; 2],
}

impl Biquad {
    fn new(cutoff: f32, rate: u32, high: bool) -> EngineResult<Self> {
        if !cutoff.is_finite() || cutoff <= 0.0 || cutoff >= rate as f32 / 2.0 {
            return Err(EngineError::invalid("filter cutoff must be between 0 and half the sample rate"));
        }
        let w = 2.0 * std::f32::consts::PI * cutoff / rate as f32;
        let (s, c) = w.sin_cos();
        let alpha = s / (2.0 * std::f32::consts::FRAC_1_SQRT_2);
        let a0 = 1.0 + alpha;
        let (b0, b1, b2) = if high {
            ((1.0 + c) / 2.0, -(1.0 + c), (1.0 + c) / 2.0)
        } else {
            ((1.0 - c) / 2.0, 1.0 - c, (1.0 - c) / 2.0)
        };
        Ok(Self {
            b: [b0 / a0, b1 / a0, b2 / a0],
            a: [-2.0 * c / a0, (1.0 - alpha) / a0],
            z: [0.0; 2],
        })
    }
    #[inline]
    fn run(&mut self, x: f32) -> f32 {
        let y = self.b[0] * x + self.z[0];
        self.z[0] = self.b[1] * x - self.a[0] * y + self.z[1];
        self.z[1] = self.b[2] * x - self.a[1] * y;
        y
    }
}

/// First pass of an export: downmix, resample, filter, and spool raw f32 samples to disk.
struct Spool<'a, W: Write> {
    out: &'a mut W,
    channels: usize,
    mono: bool,
    target_rate: u32,
    source_rate: u32,
    out_channels: usize,
    resampler: Option<SincFixedIn<f32>>,
    pending: Vec<Vec<f32>>,
    skip: usize,
    frames_in: u64,
    frames_out: u64,
    filters: Vec<Vec<Biquad>>,
    gain: f32,
    peak: f32,
}

impl<'a, W: Write> Spool<'a, W> {
    fn setup(&mut self, channels: usize, rate: u32, ops: &[AudioOp]) -> EngineResult<()> {
        self.channels = channels;
        self.source_rate = rate;
        self.out_channels = if self.mono { 1 } else { channels };
        if self.target_rate == 0 {
            self.target_rate = rate;
        }
        self.pending = vec![Vec::new(); self.out_channels];
        if self.target_rate != rate {
            let params = SincInterpolationParameters {
                sinc_len: 128,
                f_cutoff: 0.95,
                oversampling_factor: 128,
                interpolation: SincInterpolationType::Linear,
                window: WindowFunction::BlackmanHarris2,
            };
            let r = SincFixedIn::<f32>::new(
                self.target_rate as f64 / rate as f64,
                1.1,
                params,
                RESAMPLE_CHUNK,
                self.out_channels,
            )
            .map_err(|e| EngineError::unsupported(e.to_string()))?;
            self.skip = r.output_delay();
            self.resampler = Some(r);
        }
        for op in ops {
            let f = match op {
                AudioOp::LowPass { cutoff_hz } => Some(Biquad::new(*cutoff_hz, self.target_rate, false)?),
                AudioOp::HighPass { cutoff_hz } => Some(Biquad::new(*cutoff_hz, self.target_rate, true)?),
                AudioOp::Gain { db } => {
                    if !db.is_finite() || db.abs() > 60.0 {
                        return Err(EngineError::invalid("gain must be between -60 and 60 dB"));
                    }
                    self.gain *= 10f32.powf(db / 20.0);
                    None
                }
                _ => None,
            };
            if let Some(f) = f {
                self.filters.push(vec![f; self.out_channels]);
            }
        }
        Ok(())
    }

    fn push(&mut self, chunk: Chunk, ops: &[AudioOp]) -> EngineResult<()> {
        if self.channels == 0 {
            self.setup(chunk.channels, chunk.rate, ops)?;
        }
        if chunk.channels != self.channels || chunk.rate != self.source_rate {
            return Err(EngineError::unsupported("audio format changes in the middle of the file"));
        }
        for frame in chunk.interleaved.chunks_exact(self.channels) {
            if self.mono {
                self.pending[0].push(frame.iter().sum::<f32>() / self.channels as f32);
            } else {
                for (c, s) in frame.iter().enumerate() {
                    self.pending[c].push(*s);
                }
            }
        }
        self.frames_in += (chunk.interleaved.len() / self.channels) as u64;
        if self.resampler.is_none() {
            let block = std::mem::replace(&mut self.pending, vec![Vec::new(); self.out_channels]);
            return self.write(block, u64::MAX);
        }
        while self.pending[0].len() >= RESAMPLE_CHUNK {
            let input: Vec<Vec<f32>> = self.pending.iter_mut().map(|c| c.drain(..RESAMPLE_CHUNK).collect()).collect();
            let out = match self.resampler.as_mut() {
                Some(r) => r
                    .process(&input, None)
                    .map_err(|e| EngineError::Internal { detail: e.to_string() })?,
                None => break,
            };
            self.write(out, u64::MAX)?;
        }
        Ok(())
    }

    fn finish(&mut self) -> EngineResult<()> {
        if self.resampler.is_none() {
            return Ok(());
        }
        let expected = (self.frames_in as f64 * self.target_rate as f64 / self.source_rate as f64).round() as u64;
        let tail = std::mem::replace(&mut self.pending, vec![Vec::new(); self.out_channels]);
        let mut first = Some(tail);
        // Feed the remainder, then flush the filter until every expected frame has come out.
        for _ in 0..8 {
            if self.frames_out >= expected {
                break;
            }
            let out = match self.resampler.as_mut() {
                Some(r) => match first.take() {
                    Some(t) if !t[0].is_empty() => r.process_partial(Some(&t), None),
                    _ => r.process_partial::<Vec<f32>>(None, None),
                }
                .map_err(|e| EngineError::Internal { detail: e.to_string() })?,
                None => break,
            };
            self.write(out, expected)?;
        }
        Ok(())
    }

    fn write(&mut self, block: Vec<Vec<f32>>, limit: u64) -> EngineResult<()> {
        let frames = block.first().map_or(0, |c| c.len());
        for i in 0..frames {
            if self.skip > 0 {
                self.skip -= 1;
                continue;
            }
            if self.frames_out >= limit {
                break;
            }
            for (c, channel) in block.iter().enumerate().take(self.out_channels) {
                let mut s = channel[i] * self.gain;
                for f in self.filters.iter_mut() {
                    s = f[c].run(s);
                }
                self.peak = self.peak.max(s.abs());
                self.out.write_all(&s.to_le_bytes())?;
            }
            self.frames_out += 1;
        }
        Ok(())
    }
}

#[uniffi::export]
impl Engine {
    pub fn audio_info(&self, path: String, cancel: Arc<CancelToken>) -> Result<AudioInfo, EngineError> {
        let (mut frames, mut rate, mut channels) = (0u64, 0u32, 0u32);
        decode(&path, self.cfg.max_input_bytes, &cancel, |c| {
            frames += (c.interleaved.len() / c.channels) as u64;
            rate = c.rate;
            channels = c.channels as u32;
            Ok(())
        })?;
        Ok(AudioInfo {
            sample_rate: rate,
            channels,
            duration_ms: frames * 1000 / rate as u64,
        })
    }

    /// Peak levels for drawing a waveform with `buckets` bars.
    pub fn audio_waveform(&self, path: String, buckets: u32, cancel: Arc<CancelToken>) -> Result<Waveform, EngineError> {
        if !(1..=4096).contains(&buckets) {
            return Err(EngineError::invalid("buckets must be between 1 and 4096"));
        }
        // Peaks of small fixed blocks first (a few hundred KB even for hours of audio), then reduced to `buckets`.
        let mut blocks: Vec<f32> = Vec::new();
        let (mut current, mut in_block) = (0f32, 0usize);
        let (mut square_sum, mut frames, mut rate) = (0f64, 0u64, 1u32);
        decode(&path, self.cfg.max_input_bytes, &cancel, |c| {
            rate = c.rate;
            for f in c.interleaved.chunks_exact(c.channels) {
                let s = f.iter().fold(0f32, |m, v| m.max(v.abs()));
                current = current.max(s);
                square_sum += (s as f64) * (s as f64);
                frames += 1;
                in_block += 1;
                if in_block == PEAK_BLOCK {
                    blocks.push(current);
                    current = 0.0;
                    in_block = 0;
                }
            }
            Ok(())
        })?;
        if in_block > 0 {
            blocks.push(current);
        }
        let n = buckets as usize;
        let peaks = (0..n)
            .map(|i| {
                let start = i * blocks.len() / n;
                let end = ((i + 1) * blocks.len() / n).max(start + 1).min(blocks.len());
                blocks[start.min(blocks.len() - 1)..end]
                    .iter()
                    .fold(0f32, |m, v| m.max(*v))
                    .min(1.0)
            })
            .collect();
        Ok(Waveform {
            peaks,
            duration_ms: frames * 1000 / rate as u64,
            rms: ((square_sum / frames.max(1) as f64).sqrt() as f32).min(1.0),
        })
    }

    /// Decodes, optionally resamples / downmixes / filters, and writes a WAV file.
    pub fn audio_export_wav(
        &self,
        request: AudioExportRequest,
        cancel: Arc<CancelToken>,
        progress: Option<Arc<dyn ProgressListener>>,
    ) -> Result<AudioInfo, EngineError> {
        if request.sample_rate != 0 && !(8_000..=192_000).contains(&request.sample_rate) {
            return Err(EngineError::invalid("sample rate must be 0 or between 8000 and 192000"));
        }
        let progress = Progress::new(progress, 100);
        let spool_path = self.storage.new_temp_file("pcm_", ".raw")?;
        let result = (|| {
            let (channels, rate, frames, peak) = {
                let mut w = BufWriter::with_capacity(STREAM_BUF, File::create(&spool_path)?);
                let mut spool = Spool {
                    out: &mut w,
                    channels: 0,
                    mono: request.mono,
                    target_rate: request.sample_rate,
                    source_rate: 0,
                    out_channels: 0,
                    resampler: None,
                    pending: Vec::new(),
                    skip: 0,
                    frames_in: 0,
                    frames_out: 0,
                    filters: Vec::new(),
                    gain: 1.0,
                    peak: 0.0,
                };
                decode(&request.input_path, self.cfg.max_input_bytes, &cancel, |c| {
                    spool.push(c, &request.ops)
                })?;
                spool.finish()?;
                let r = (spool.out_channels, spool.target_rate, spool.frames_out, spool.peak);
                w.flush()?;
                r
            };
            progress.report(60);

            let ms = |millis: u32| millis as u64 * rate as u64 / 1000;
            let (mut fade_in, mut fade_out, mut scale) = (0u64, 0u64, 1f32);
            for op in &request.ops {
                match op {
                    AudioOp::FadeIn { millis } => fade_in = ms(*millis),
                    AudioOp::FadeOut { millis } => fade_out = ms(*millis),
                    AudioOp::Normalize { peak: target } => {
                        if !(0.0..=1.0).contains(target) {
                            return Err(EngineError::invalid("normalize peak must be between 0 and 1"));
                        }
                        if peak > 1e-6 {
                            scale = target / peak;
                        }
                    }
                    _ => {}
                }
            }

            let mut input = BufReader::with_capacity(STREAM_BUF, File::open(&spool_path)?);
            input.seek(SeekFrom::Start(0))?;
            let mut out = AtomicFile::create(Path::new(&request.output_path))?;
            {
                let spec = hound::WavSpec {
                    channels: channels as u16,
                    sample_rate: rate,
                    bits_per_sample: 16,
                    sample_format: hound::SampleFormat::Int,
                };
                let mut wav = hound::WavWriter::new(out.writer(), spec).map_err(|e| EngineError::Io { detail: e.to_string() })?;
                let mut sample = [0u8; 4];
                for frame in 0..frames {
                    if frame % 4096 == 0 {
                        cancel.check()?;
                    }
                    let mut g = scale;
                    if frame < fade_in {
                        g *= frame as f32 / fade_in as f32;
                    }
                    if fade_out > 0 && frames - frame <= fade_out {
                        g *= (frames - frame) as f32 / fade_out as f32;
                    }
                    for _ in 0..channels {
                        input.read_exact(&mut sample)?;
                        let v = (f32::from_le_bytes(sample) * g).clamp(-1.0, 1.0);
                        wav.write_sample((v * i16::MAX as f32) as i16)
                            .map_err(|e| EngineError::Io { detail: e.to_string() })?;
                    }
                }
                wav.finalize().map_err(|e| EngineError::Io { detail: e.to_string() })?;
            }
            cancel.check()?;
            out.commit()?;
            progress.report(100);
            Ok(AudioInfo {
                sample_rate: rate,
                channels: channels as u32,
                duration_ms: frames * 1000 / rate as u64,
            })
        })();
        let _ = std::fs::remove_file(&spool_path);
        result
    }
}
