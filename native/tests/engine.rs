//! Behaviour tests for every engine module, including corrupted input and security limits.

use notes_engine::audio::{AudioExportRequest, AudioOp};
use notes_engine::compression::{safe_entry_name, Codec, ZipSource};
use notes_engine::image_ops::{ImageOp, ImageOutputFormat, ImageRequest, ResizeFilter};
use notes_engine::video::{FrameOp, YuvFrame};
use notes_engine::{default_config, CancelToken, Engine, EngineError, ProgressListener};
use std::fs;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;

struct Fixture {
    dir: tempfile::TempDir,
    engine: Arc<Engine>,
}

impl Fixture {
    fn new() -> Self {
        let dir = tempfile::tempdir().unwrap();
        let engine = Engine::new(default_config(dir.path().join("work").to_string_lossy().into(), true)).unwrap();
        Self { dir, engine }
    }
    fn path(&self, name: &str) -> PathBuf {
        self.dir.path().join(name)
    }
    fn s(&self, name: &str) -> String {
        self.path(name).to_string_lossy().into()
    }
    fn write(&self, name: &str, data: &[u8]) -> String {
        fs::write(self.path(name), data).unwrap();
        self.s(name)
    }
}

fn token() -> Arc<CancelToken> {
    CancelToken::new()
}

fn pattern(len: usize) -> Vec<u8> {
    (0..len).map(|i| ((i * 31 + i / 257) % 251) as u8).collect()
}

fn png(f: &Fixture, name: &str, w: u32, h: u32) -> String {
    let img = image::RgbImage::from_fn(w, h, |x, y| image::Rgb([(x % 256) as u8, (y % 256) as u8, 40]));
    img.save(f.path(name)).unwrap();
    f.s(name)
}

#[derive(Default)]
struct Recorder {
    last: AtomicU64,
    total: AtomicU64,
    calls: AtomicU64,
}
impl ProgressListener for Recorder {
    fn on_progress(&self, done: u64, total: u64) {
        self.last.store(done, Ordering::SeqCst);
        self.total.store(total, Ordering::SeqCst);
        self.calls.fetch_add(1, Ordering::SeqCst);
    }
}

// ---- images ---------------------------------------------------------------------------------------------------

#[test]
fn image_resize_crop_filters_and_formats() {
    let f = Fixture::new();
    let input = png(&f, "in.png", 320, 200);
    let info = f.engine.image_info(input.clone()).unwrap();
    assert_eq!((info.width, info.height, info.format.as_str()), (320, 200, "png"));

    for format in [ImageOutputFormat::Jpeg, ImageOutputFormat::Png, ImageOutputFormat::Webp] {
        let rec = Arc::new(Recorder::default());
        let out = f
            .engine
            .image_transform(
                ImageRequest {
                    input_path: input.clone(),
                    output_path: f.s("out.bin"),
                    ops: vec![
                        ImageOp::Crop {
                            x: 10,
                            y: 10,
                            width: 200,
                            height: 100,
                        },
                        ImageOp::FitWithin {
                            max_width: 100,
                            max_height: 100,
                        },
                        ImageOp::Grayscale,
                        ImageOp::Brightness { delta: 10 },
                        ImageOp::Contrast { factor: 1.2 },
                        ImageOp::Blur { sigma: 1.0 },
                        ImageOp::Sharpen { sigma: 1.0, threshold: 2 },
                        ImageOp::Invert,
                        ImageOp::FlipHorizontal,
                        ImageOp::FlipVertical,
                        ImageOp::Rotate { quarter_turns: 1 },
                    ],
                    format,
                    quality: 80,
                },
                token(),
                Some(rec.clone()),
            )
            .unwrap();
        assert_eq!((out.width, out.height), (50, 100));
        assert!(out.bytes_written > 0);
        let back = f.engine.image_info(f.s("out.bin")).unwrap();
        assert_eq!((back.width, back.height), (50, 100));
        assert_eq!(rec.last.load(Ordering::SeqCst), rec.total.load(Ordering::SeqCst));
    }
    let hist = f.engine.image_histogram(input.clone()).unwrap();
    assert_eq!(hist.iter().sum::<u64>(), 320 * 200);
    let up = f
        .engine
        .image_transform(
            ImageRequest {
                input_path: input,
                output_path: f.s("up.png"),
                ops: vec![ImageOp::Resize {
                    width: 640,
                    height: 400,
                    filter: ResizeFilter::Lanczos3,
                }],
                format: ImageOutputFormat::Png,
                quality: 90,
            },
            token(),
            None,
        )
        .unwrap();
    assert_eq!((up.width, up.height), (640, 400));
}

#[test]
fn image_rejects_bad_input_without_leaving_output() {
    let f = Fixture::new();
    let request = |input: String, ops: Vec<ImageOp>| ImageRequest {
        input_path: input,
        output_path: f.s("never.jpg"),
        ops,
        format: ImageOutputFormat::Jpeg,
        quality: 80,
    };
    let junk = f.write("junk.jpg", b"definitely not an image");
    assert!(matches!(f.engine.image_info(junk.clone()), Err(EngineError::Unsupported { .. })));
    assert!(f.engine.image_transform(request(junk, vec![]), token(), None).is_err());

    let good = png(&f, "good.png", 64, 64);
    let bytes = fs::read(&good).unwrap();
    let cut = f.write("cut.png", &bytes[..bytes.len() / 2]);
    assert!(f.engine.image_transform(request(cut, vec![]), token(), None).is_err());
    assert!(matches!(
        f.engine.image_transform(
            request(
                good.clone(),
                vec![ImageOp::Crop {
                    x: 60,
                    y: 0,
                    width: 10,
                    height: 10
                }]
            ),
            token(),
            None
        ),
        Err(EngineError::InvalidInput { .. })
    ));
    let cancelled = token();
    cancelled.cancel();
    assert!(matches!(
        f.engine.image_transform(request(good, vec![]), cancelled, None),
        Err(EngineError::Cancelled)
    ));
    assert!(!f.path("never.jpg").exists());
}

#[test]
fn image_decompression_bomb_is_refused() {
    let f = Fixture::new();
    let mut cfg = default_config(f.s("limited"), true);
    cfg.max_image_pixels = 1000;
    let small = Engine::new(cfg).unwrap();
    let big = png(&f, "big.png", 100, 100);
    let r = small.image_transform(
        ImageRequest {
            input_path: big,
            output_path: f.s("x.jpg"),
            ops: vec![],
            format: ImageOutputFormat::Jpeg,
            quality: 80,
        },
        token(),
        None,
    );
    assert!(matches!(r, Err(EngineError::LimitExceeded { .. })), "{r:?}");
}

// ---- audio ----------------------------------------------------------------------------------------------------

fn wav(f: &Fixture, name: &str, rate: u32, channels: u16, seconds: f32) -> String {
    let spec = hound::WavSpec {
        channels,
        sample_rate: rate,
        bits_per_sample: 16,
        sample_format: hound::SampleFormat::Int,
    };
    let mut w = hound::WavWriter::create(f.path(name), spec).unwrap();
    let frames = (rate as f32 * seconds) as u32;
    for i in 0..frames {
        // Quiet first half, loud second half.
        let amp = if i < frames / 2 { 0.1 } else { 0.5 };
        let s = ((i as f32 * 440.0 * std::f32::consts::TAU / rate as f32).sin() * amp * i16::MAX as f32) as i16;
        for _ in 0..channels {
            w.write_sample(s).unwrap();
        }
    }
    w.finalize().unwrap();
    f.s(name)
}

#[test]
fn audio_info_and_waveform() {
    let f = Fixture::new();
    let p = wav(&f, "tone.wav", 44_100, 2, 1.0);
    let info = f.engine.audio_info(p.clone(), token()).unwrap();
    assert_eq!((info.sample_rate, info.channels, info.duration_ms), (44_100, 2, 1000));
    let w = f.engine.audio_waveform(p, 10, token()).unwrap();
    assert_eq!(w.peaks.len(), 10);
    assert!((w.peaks[1] - 0.1).abs() < 0.02, "{:?}", w.peaks);
    assert!((w.peaks[8] - 0.5).abs() < 0.02, "{:?}", w.peaks);
    assert!(w.rms > 0.05 && w.rms < 0.5);
}

#[test]
fn audio_resample_downmix_and_dsp() {
    let f = Fixture::new();
    let p = wav(&f, "tone.wav", 44_100, 2, 1.0);
    let out = f
        .engine
        .audio_export_wav(
            AudioExportRequest {
                input_path: p,
                output_path: f.s("out.wav"),
                sample_rate: 16_000,
                mono: true,
                ops: vec![
                    AudioOp::HighPass { cutoff_hz: 80.0 },
                    AudioOp::LowPass { cutoff_hz: 3000.0 },
                    AudioOp::Normalize { peak: 0.9 },
                    AudioOp::FadeIn { millis: 50 },
                    AudioOp::FadeOut { millis: 50 },
                ],
            },
            token(),
            None,
        )
        .unwrap();
    assert_eq!((out.sample_rate, out.channels, out.duration_ms), (16_000, 1, 1000));
    let mut r = hound::WavReader::open(f.path("out.wav")).unwrap();
    let samples: Vec<i16> = r.samples::<i16>().map(|s| s.unwrap()).collect();
    assert_eq!(samples.len(), 16_000);
    let peak = samples.iter().map(|s| s.unsigned_abs()).max().unwrap() as f32 / i16::MAX as f32;
    assert!((peak - 0.9).abs() < 0.03, "peak {peak}");
    assert!(samples[0].abs() < 50);
}

#[test]
fn audio_rejects_corrupted_files() {
    let f = Fixture::new();
    let junk = f.write("junk.mp3", &pattern(100));
    assert!(f.engine.audio_info(junk, token()).is_err());
    let empty = f.write("empty.wav", b"");
    assert!(f.engine.audio_waveform(empty, 10, token()).is_err());
}

// ---- video frames ---------------------------------------------------------------------------------------------

fn frame(w: u32, h: u32, luma: impl Fn(u32, u32) -> u8, pixel_stride: u32, padding: u32) -> YuvFrame {
    let (cw, ch) = (w.div_ceil(2), h.div_ceil(2));
    let y_stride = w + padding;
    let uv_stride = cw * pixel_stride + padding;
    let mut y = vec![0u8; (y_stride * h) as usize];
    for r in 0..h {
        for c in 0..w {
            y[(r * y_stride + c) as usize] = luma(c, r);
        }
    }
    let chroma = vec![128u8; (uv_stride * ch) as usize];
    YuvFrame {
        width: w,
        height: h,
        y,
        u: chroma.clone(),
        v: chroma,
        y_row_stride: y_stride,
        uv_row_stride: uv_stride,
        uv_pixel_stride: pixel_stride,
    }
}

#[test]
fn video_processing_handles_android_strides() {
    let f = Fixture::new();
    let src = frame(64, 48, |x, _| (x * 4) as u8, 2, 16);
    let out = f
        .engine
        .video_process_frame(
            src.clone(),
            vec![
                FrameOp::ScaleDown { max_side: 32 },
                FrameOp::Grayscale,
                FrameOp::Brightness { delta: 5 },
                FrameOp::Contrast { factor: 1.0 },
            ],
        )
        .unwrap();
    assert_eq!((out.width, out.height, out.y.len(), out.u.len()), (32, 24, 32 * 24, 16 * 12));
    let jpeg = f.engine.video_frame_to_jpeg(src.clone(), 1, 4096, 85).unwrap();
    let img = image::load_from_memory(&jpeg).unwrap();
    assert_eq!((img.width(), img.height()), (48, 64));

    let stats = f.engine.video_analyze_frame(src.clone()).unwrap();
    assert!(!stats.is_black && stats.contrast > 20.0);
    let black = frame(64, 48, |_, _| 16, 1, 0);
    assert!(f.engine.video_analyze_frame(black.clone()).unwrap().is_black);
    assert_eq!(f.engine.video_frame_difference(src.clone(), src.clone()).unwrap(), 0.0);
    assert!(f.engine.video_frame_difference(src.clone(), black).unwrap() > 0.2);

    let mut broken = src;
    broken.u.truncate(10);
    assert!(matches!(
        f.engine.video_analyze_frame(broken),
        Err(EngineError::InvalidInput { .. })
    ));
}

// ---- compression ----------------------------------------------------------------------------------------------

#[test]
fn zstd_and_brotli_round_trip_and_reject_bombs() {
    let f = Fixture::new();
    let data = b"compressible compressible compressible ".repeat(20_000);
    let input = f.write("data.txt", &data);
    for codec in [Codec::Zstd, Codec::Brotli] {
        let size = f
            .engine
            .compress_file(input.clone(), f.s("c.bin"), codec, 5, token(), None)
            .unwrap();
        assert!(size < data.len() as u64 / 10);
        f.engine
            .decompress_file(f.s("c.bin"), f.s("d.txt"), codec, 10 << 20, token(), None)
            .unwrap();
        assert_eq!(fs::read(f.path("d.txt")).unwrap(), data);
        let bomb = f.engine.decompress_file(f.s("c.bin"), f.s("bomb.txt"), codec, 1000, token(), None);
        assert!(matches!(bomb, Err(EngineError::LimitExceeded { .. })), "{bomb:?}");
        assert!(!f.path("bomb.txt").exists());
        let junk = f.write("junk.bin", &pattern(500));
        assert!(f.engine.decompress_file(junk, f.s("j.txt"), codec, 1 << 20, token(), None).is_err());
    }
}

#[test]
fn zip_round_trip() {
    let f = Fixture::new();
    let a = f.write("a.bin", &pattern(200_000));
    let b = f.write("b.txt", b"hello");
    let sources = vec![
        ZipSource {
            path: a,
            name: "a.bin".into(),
        },
        ZipSource {
            path: b,
            name: "nested/b.txt".into(),
        },
    ];
    f.engine.zip_create(sources, f.s("x.zip"), 6, token(), None).unwrap();
    let files = f.engine.zip_extract(f.s("x.zip"), f.s("out"), 10 << 20, token(), None).unwrap();
    assert_eq!(files.len(), 2);
    assert_eq!(fs::read(f.path("out/a.bin")).unwrap(), pattern(200_000));
    assert_eq!(fs::read(f.path("out/nested/b.txt")).unwrap(), b"hello");
    let limited = f.engine.zip_extract(f.s("x.zip"), f.s("out2"), 1000, token(), None);
    assert!(matches!(limited, Err(EngineError::LimitExceeded { .. })));
    assert!(!f.path("out2/a.bin").exists());
}

#[test]
fn zip_slip_and_damaged_archives_are_refused() {
    let f = Fixture::new();
    let mut w = zip::ZipWriter::new(fs::File::create(f.path("evil.zip")).unwrap());
    w.start_file("../escape.txt", zip::write::SimpleFileOptions::default()).unwrap();
    w.write_all(b"owned").unwrap();
    w.finish().unwrap();
    assert!(f.engine.zip_extract(f.s("evil.zip"), f.s("out"), 1 << 20, token(), None).is_err());
    assert!(!f.path("escape.txt").exists());
    let junk = f.write("junk.zip", &pattern(300));
    assert!(f.engine.zip_extract(junk, f.s("out"), 1 << 20, token(), None).is_err());
    for bad in ["", "/etc/passwd", "a/../../b", "c:\\x", ".."] {
        assert!(safe_entry_name(bad).is_err(), "{bad}");
    }
}

// ---- cryptography ---------------------------------------------------------------------------------------------

#[test]
fn hashes_match_known_vectors() {
    let f = Fixture::new();
    assert_eq!(
        f.engine.sha256_bytes(b"abc".to_vec()),
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    );
    assert_eq!(
        f.engine.blake3_bytes(Vec::new()),
        "af1349b9f5f9a1a6a0404dea36dcc9499bcb25c9adc112b7cc9a93cae41f3262"
    );
    let p = f.write("abc", b"abc");
    assert_eq!(
        f.engine.sha256_file(p.clone(), token()).unwrap(),
        f.engine.sha256_bytes(b"abc".to_vec())
    );
    assert_eq!(f.engine.blake3_file(p, token()).unwrap(), f.engine.blake3_bytes(b"abc".to_vec()));
}

#[test]
fn aes_gcm_bytes_detect_tampering() {
    let f = Fixture::new();
    let key = f.engine.generate_key();
    let sealed = f.engine.aes_gcm_encrypt(key.clone(), b"secret".to_vec(), b"aad".to_vec()).unwrap();
    assert_eq!(
        f.engine.aes_gcm_decrypt(key.clone(), sealed.clone(), b"aad".to_vec()).unwrap(),
        b"secret"
    );
    assert!(f.engine.aes_gcm_decrypt(key.clone(), sealed.clone(), b"other".to_vec()).is_err());
    assert!(f
        .engine
        .aes_gcm_decrypt(f.engine.generate_key(), sealed.clone(), b"aad".to_vec())
        .is_err());
    let mut bad = sealed;
    *bad.last_mut().unwrap() ^= 1;
    assert!(matches!(
        f.engine.aes_gcm_decrypt(key, bad, b"aad".to_vec()),
        Err(EngineError::Crypto { .. })
    ));
    assert!(f.engine.aes_gcm_encrypt(vec![1; 5], vec![], vec![]).is_err());
}

#[test]
fn file_encryption_streams_and_rejects_truncation() {
    let f = Fixture::new();
    let key = f.engine.generate_key();
    for len in [0usize, 1, 65_535, 65_536, 65_537, 200_000] {
        let input = f.write("plain", &pattern(len));
        f.engine.encrypt_file(key.clone(), input, f.s("enc"), token(), None).unwrap();
        f.engine.decrypt_file(key.clone(), f.s("enc"), f.s("dec"), token(), None).unwrap();
        assert_eq!(fs::read(f.path("dec")).unwrap(), pattern(len), "len {len}");
    }
    let enc = fs::read(f.path("enc")).unwrap();
    // Cut exactly after the first full chunk: the missing "last chunk" marker must be noticed.
    for cut in [enc.len() - 1, 13 + 65_552, 20, 3] {
        let p = f.write("cut", &enc[..cut]);
        assert!(
            f.engine.decrypt_file(key.clone(), p, f.s("never"), token(), None).is_err(),
            "cut {cut}"
        );
        assert!(!f.path("never").exists());
    }
}

// ---- storage and compute --------------------------------------------------------------------------------------

#[test]
fn cache_evicts_oldest_and_keys_cannot_escape() {
    let f = Fixture::new();
    let mut cfg = default_config(f.s("c"), true);
    cfg.max_cache_bytes = 250;
    let e = Engine::new(cfg).unwrap();
    e.cache_put("../../one".into(), vec![1; 100]).unwrap();
    std::thread::sleep(std::time::Duration::from_millis(30));
    e.cache_put("two".into(), vec![2; 100]).unwrap();
    std::thread::sleep(std::time::Duration::from_millis(30));
    e.cache_put("three".into(), vec![3; 100]).unwrap();
    assert!(e.cache_size_bytes().unwrap() <= 250);
    assert_eq!(e.cache_get("../../one".into()).unwrap(), None);
    assert_eq!(e.cache_get("three".into()).unwrap(), Some(vec![3; 100]));
    e.cache_remove("three".into()).unwrap();
    assert_eq!(e.cache_get("three".into()).unwrap(), None);
    assert!(e.cache_put("big".into(), vec![0; 1000]).is_err());
    e.cache_clear().unwrap();
    assert_eq!(e.cache_size_bytes().unwrap(), 0);
    let tmp = e.create_temp_file("../x".into(), ".bin".into()).unwrap();
    assert!(Path::new(&tmp).starts_with(f.path("c/tmp")));
    assert!(e.clean_temp_files(0).unwrap() >= 1);
}

#[test]
fn copy_reports_progress_and_parallel_hashing_reports_errors() {
    let f = Fixture::new();
    let a = f.write("a", &pattern(300_000));
    let rec = Arc::new(Recorder::default());
    let n = f.engine.copy_file(a.clone(), f.s("b"), token(), Some(rec.clone())).unwrap();
    assert_eq!(n, 300_000);
    assert_eq!(rec.last.load(Ordering::SeqCst), 300_000);
    assert!(rec.calls.load(Ordering::SeqCst) >= 1);
    let out = f.engine.hash_files_parallel(vec![a, f.s("b"), f.s("missing")], token()).unwrap();
    assert_eq!(out[0].blake3_hex, out[1].blake3_hex);
    assert!(out[2].error.is_some());
    assert!((1..=2).contains(&f.engine.worker_threads()));
}

#[test]
fn invalid_config_is_refused() {
    let f = Fixture::new();
    let mut cfg = default_config(f.s("w"), false);
    cfg.worker_threads = 0;
    assert!(Engine::new(cfg).is_err());
}
