# Rust native engine

`native/` is a standalone Rust crate with no Android or UI dependencies. UniFFI generates the Kotlin API; Java uses
`NativeEngineJava` (the generated bindings use Kotlin unsigned types that Java cannot call directly).

## Modules (`native/src`)

| File | Contents |
|---|---|
| `image_ops.rs` | decode (JPEG, PNG, WebP, GIF, BMP), EXIF orientation, resize, crop, rotate, flip, filters, encode |
| `audio.rs` | decode (MP3, AAC/M4A, WAV, FLAC, OGG), waveform, resample, filters, gain, fades, WAV export |
| `video.rs` | YUV 4:2:0 frame scaling, filters, analysis, frame difference, JPEG |
| `compression.rs` | ZIP (zip-slip and bomb protection), Zstandard, Brotli |
| `crypto.rs` | SHA-256, BLAKE3, AES-256-GCM (bytes, and chunked streaming files) |
| `compute.rs` | Rayon pool, parallel hashing and pixel work |
| `storage.rs` | temp files, size-bounded LRU cache, atomic streaming file operations |
| `control.rs`, `error.rs` | cancellation, progress, structured errors |

Android side (`app/src/main/kotlin/.../nativeengine`): `NativeEngine` (lazy, low-memory aware, returns null if the
library can't load), `EngineClient` (coroutines, cancellation, progress), `VideoPipeline` (MediaExtractor,
MediaCodec, MediaMuxer with Rust frame processing), `EngineBridge` + `NativeEngineJava`.

Where the app uses it: photo downscaling before sending, compression of videos over 8 MB, video previews, real
voice-message waveforms. Each has a Kotlin/system fallback or keeps the original file.

## Building

Needs Rust (rustup), `cargo install cargo-ndk --version 4.1.2 --locked`, targets
`aarch64-linux-android armv7-linux-androideabi x86_64-linux-android`, and NDK 28.2.13676358.
Gradle runs cargo-ndk and the binding generator itself; nothing generated is committed.

    cd native && cargo test --release          # Rust tests
    cargo run --release --example bench        # benchmarks
    cd .. && ./gradlew testDebugUnitTest       # Kotlin + Java tests (desktop build of the library)
    ./gradlew assembleDebug
    scripts/verify-native.sh app/build/outputs/apk/debug/app-debug.apk

## Limits and design notes

* UniFFI copies byte arrays across the boundary. Large data is passed as file paths; video passes one frame at a time.
* No raw pointers are exposed. Panics unwind and arrive as exceptions.
* The engine's file encryption format is its own (`NEAG1`); chat attachments keep the existing format.
* Video conversion depends on the phone's codecs; on failure the original file is sent.
