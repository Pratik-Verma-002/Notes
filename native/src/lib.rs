//! Notes native processing engine.
//!
//! Pure processing logic with no Android or UI dependencies, so it can be reused by other apps or on a server.
//! Kotlin and Java use it through the UniFFI bindings generated from the annotations in this crate.

pub mod audio;
pub mod compression;
pub mod compute;
pub mod control;
pub mod crypto;
pub mod error;
pub mod image_ops;
pub mod storage;
pub mod video;

pub use control::{CancelToken, ProgressListener};
pub use error::{EngineError, EngineResult};

use std::path::Path;
use std::sync::Arc;

uniffi::setup_scaffolding!();

#[derive(uniffi::Record, Debug, Clone)]
pub struct EngineConfig {
    /// Folder the engine may use for its temporary files and cache.
    pub work_dir: String,
    /// Threads used for parallel work, 1..=8.
    pub worker_threads: u32,
    /// Largest image (width x height) that will be decoded.
    pub max_image_pixels: u64,
    /// Largest input file any operation will read.
    pub max_input_bytes: u64,
    /// Size budget of the on-disk cache.
    pub max_cache_bytes: u64,
}

/// Sensible limits. `low_memory` is meant for phones with about 4 GB of RAM or less.
#[uniffi::export]
pub fn default_config(work_dir: String, low_memory: bool) -> EngineConfig {
    let cpus = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(2) as u32;
    EngineConfig {
        work_dir,
        worker_threads: if low_memory { cpus.clamp(1, 2) } else { cpus.clamp(1, 4) },
        max_image_pixels: if low_memory { 24_000_000 } else { 64_000_000 },
        max_input_bytes: if low_memory { 256 << 20 } else { 1 << 30 },
        max_cache_bytes: if low_memory { 64 << 20 } else { 256 << 20 },
    }
}

#[uniffi::export]
pub fn engine_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}

/// The entry point. Create one per process and share it; all methods are thread-safe and blocking, so call them
/// off the main thread.
#[derive(uniffi::Object)]
pub struct Engine {
    pub(crate) cfg: EngineConfig,
    pub(crate) pool: rayon::ThreadPool,
    pub(crate) storage: storage::Storage,
}

#[uniffi::export]
impl Engine {
    #[uniffi::constructor]
    pub fn new(config: EngineConfig) -> Result<Arc<Self>, EngineError> {
        if !(1..=8).contains(&config.worker_threads) {
            return Err(EngineError::invalid("worker_threads must be between 1 and 8"));
        }
        if config.max_image_pixels == 0 || config.max_input_bytes == 0 {
            return Err(EngineError::invalid("limits must be larger than zero"));
        }
        let storage = storage::Storage::new(Path::new(&config.work_dir), config.max_cache_bytes)?;
        let pool = rayon::ThreadPoolBuilder::new()
            .num_threads(config.worker_threads as usize)
            .thread_name(|i| format!("notes-engine-{i}"))
            .build()
            .map_err(|e| EngineError::Internal { detail: e.to_string() })?;
        Ok(Arc::new(Self {
            cfg: config,
            pool,
            storage,
        }))
    }
}
