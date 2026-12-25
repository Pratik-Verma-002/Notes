//! Simple benchmark: `cargo run --release --example bench`. Prints time and throughput of the heavy operations.

use notes_engine::compression::Codec;
use notes_engine::image_ops::{ImageOp, ImageOutputFormat, ImageRequest};
use notes_engine::video::YuvFrame;
use notes_engine::{default_config, CancelToken, Engine};
use std::time::Instant;

fn timed<T>(name: &str, mib: f64, f: impl FnOnce() -> T) -> T {
    let start = Instant::now();
    let out = f();
    let s = start.elapsed().as_secs_f64();
    if mib > 0.0 {
        println!("{name:<32} {:>8.1} ms  {:>8.0} MiB/s", s * 1000.0, mib / s);
    } else {
        println!("{name:<32} {:>8.1} ms", s * 1000.0);
    }
    out
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let dir = tempfile::tempdir()?;
    let p = |n: &str| dir.path().join(n).to_string_lossy().into_owned();
    let engine = Engine::new(default_config(p("work"), true))?;
    let t = CancelToken::new;

    let data: Vec<u8> = (0..32usize << 20).map(|i| ((i * 31 + i / 4096) % 251) as u8).collect();
    std::fs::write(p("data"), &data)?;
    timed("sha256 32 MiB", 32.0, || engine.sha256_file(p("data"), t()))?;
    timed("blake3 32 MiB", 32.0, || engine.blake3_file(p("data"), t()))?;
    let key = engine.generate_key();
    timed("aes-gcm encrypt file 32 MiB", 32.0, || {
        engine.encrypt_file(key.clone(), p("data"), p("enc"), t(), None)
    })?;
    timed("aes-gcm decrypt file 32 MiB", 32.0, || {
        engine.decrypt_file(key.clone(), p("enc"), p("dec"), t(), None)
    })?;
    timed("zstd level 3, 32 MiB", 32.0, || {
        engine.compress_file(p("data"), p("z"), Codec::Zstd, 3, t(), None)
    })?;
    timed("brotli level 4, 32 MiB", 32.0, || {
        engine.compress_file(p("data"), p("br"), Codec::Brotli, 4, t(), None)
    })?;

    let img = image::RgbImage::from_fn(4000, 3000, |x, y| {
        image::Rgb([(x % 256) as u8, (y % 256) as u8, ((x + y) % 256) as u8])
    });
    img.save(p("big.jpg"))?;
    timed("12 MP photo -> 1600 px JPEG", 0.0, || {
        engine.image_transform(
            ImageRequest {
                input_path: p("big.jpg"),
                output_path: p("small.jpg"),
                ops: vec![ImageOp::FitWithin {
                    max_width: 1600,
                    max_height: 1600,
                }],
                format: ImageOutputFormat::Jpeg,
                quality: 82,
            },
            t(),
            None,
        )
    })?;
    let frame = YuvFrame {
        width: 1920,
        height: 1080,
        y: vec![90; 1920 * 1080],
        u: vec![128; 960 * 540],
        v: vec![128; 960 * 540],
        y_row_stride: 1920,
        uv_row_stride: 960,
        uv_pixel_stride: 1,
    };
    timed("1080p frame -> 320 px JPEG", 0.0, || engine.video_frame_to_jpeg(frame, 0, 320, 80))?;
    Ok(())
}
