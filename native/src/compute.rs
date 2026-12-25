//! Data-parallel CPU work on the engine's own Rayon pool (its size is configurable for low-memory phones).

use crate::control::CancelToken;
use crate::error::{EngineError, EngineResult};
use crate::storage::STREAM_BUF;
use crate::Engine;
use rayon::prelude::*;
use std::fs::File;
use std::io::Read;
use std::sync::Arc;

/// Applies `f` to every 4-byte RGBA pixel, splitting the buffer across the current thread pool.
pub fn par_pixels<F: Fn(&mut [u8]) + Send + Sync>(rgba: &mut [u8], f: F) {
    rgba.par_chunks_mut(64 * 1024)
        .for_each(|block| block.chunks_exact_mut(4).for_each(&f));
}

/// 256-bin luminance histogram of RGBA data.
pub fn luma_histogram(rgba: &[u8]) -> Vec<u64> {
    rgba.par_chunks(64 * 1024)
        .fold(
            || [0u64; 256],
            |mut h, block| {
                for p in block.chunks_exact(4) {
                    h[luma(p[0], p[1], p[2]) as usize] += 1;
                }
                h
            },
        )
        .reduce(
            || [0u64; 256],
            |mut a, b| {
                a.iter_mut().zip(b.iter()).for_each(|(x, y)| *x += y);
                a
            },
        )
        .to_vec()
}

/// BT.601 integer luma.
#[inline]
pub fn luma(r: u8, g: u8, b: u8) -> u8 {
    ((77 * r as u32 + 150 * g as u32 + 29 * b as u32) >> 8) as u8
}

#[derive(uniffi::Record, Debug, Clone)]
pub struct FileDigest {
    pub path: String,
    /// Hex BLAKE3 hash, or empty when `error` is set.
    pub blake3_hex: String,
    pub size: u64,
    pub error: Option<String>,
}

fn digest_one(path: &str, cancel: &CancelToken, limit: u64) -> EngineResult<(String, u64)> {
    let mut f = File::open(path)?;
    let mut hasher = blake3::Hasher::new();
    let mut buf = vec![0u8; STREAM_BUF];
    let mut total = 0u64;
    loop {
        cancel.check()?;
        let n = f.read(&mut buf)?;
        if n == 0 {
            break;
        }
        total += n as u64;
        if total > limit {
            return Err(EngineError::limit("file too large"));
        }
        hasher.update(&buf[..n]);
    }
    Ok((hasher.finalize().to_hex().to_string(), total))
}

#[uniffi::export]
impl Engine {
    /// Hashes many files in parallel. A file that fails gets an `error` entry; the others still complete.
    pub fn hash_files_parallel(&self, paths: Vec<String>, cancel: Arc<CancelToken>) -> Result<Vec<FileDigest>, EngineError> {
        if paths.len() > 10_000 {
            return Err(EngineError::limit("more than 10000 files"));
        }
        let limit = self.cfg.max_input_bytes;
        let out: Vec<FileDigest> = self.pool.install(|| {
            paths
                .par_iter()
                .map(|p| match digest_one(p, &cancel, limit) {
                    Ok((h, size)) => FileDigest {
                        path: p.clone(),
                        blake3_hex: h,
                        size,
                        error: None,
                    },
                    Err(e) => FileDigest {
                        path: p.clone(),
                        blake3_hex: String::new(),
                        size: 0,
                        error: Some(e.to_string()),
                    },
                })
                .collect()
        });
        cancel.check()?;
        Ok(out)
    }

    /// Number of worker threads the engine uses for parallel work.
    pub fn worker_threads(&self) -> u32 {
        self.pool.current_num_threads() as u32
    }
}
