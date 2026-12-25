//! ZIP, Zstandard and Brotli, streaming, with protection against zip-slip and decompression bombs.

use crate::control::{CancelToken, Progress, ProgressListener};
use crate::error::{EngineError, EngineResult};
use crate::storage::{AtomicFile, STREAM_BUF};
use crate::Engine;
use std::collections::HashSet;
use std::fs::{self, File};
use std::io::{BufReader, Read, Write};
use std::path::{Component, Path, PathBuf};
use std::sync::Arc;
use zip::write::SimpleFileOptions;

const MAX_ENTRIES: usize = 10_000;

#[derive(uniffi::Record, Debug, Clone)]
pub struct ZipSource {
    pub path: String,
    /// Name inside the archive (relative, forward slashes).
    pub name: String,
}

#[derive(uniffi::Enum, Debug, Clone, Copy)]
pub enum Codec {
    Zstd,
    Brotli,
}

/// Rejects absolute paths, `..`, backslashes and drive letters.
pub fn safe_entry_name(name: &str) -> EngineResult<PathBuf> {
    let bad = name.is_empty() || name.len() > 1024 || name.contains('\\') || name.contains('\0') || name.contains(':');
    let p = Path::new(name);
    if bad || !p.components().all(|c| matches!(c, Component::Normal(_))) {
        return Err(EngineError::corrupted(format!("unsafe entry name: {name:?}")));
    }
    Ok(p.to_path_buf())
}

/// Copies with cancellation and a hard cap on the number of bytes produced.
fn pump(r: &mut impl Read, w: &mut impl Write, limit: u64, cancel: &CancelToken, mut on_bytes: impl FnMut(u64)) -> EngineResult<u64> {
    let mut buf = vec![0u8; STREAM_BUF];
    let mut total = 0u64;
    loop {
        cancel.check()?;
        let n = r.read(&mut buf)?;
        if n == 0 {
            return Ok(total);
        }
        total += n as u64;
        if total > limit {
            return Err(EngineError::limit(format!("decompressed data exceeds {limit} bytes")));
        }
        w.write_all(&buf[..n])?;
        on_bytes(n as u64);
    }
}

/// Reader that reports how many input bytes have been consumed.
struct Counting<R, F: FnMut(u64)> {
    inner: R,
    on_read: F,
}
impl<R: Read, F: FnMut(u64)> Read for Counting<R, F> {
    fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
        let n = self.inner.read(buf)?;
        (self.on_read)(n as u64);
        Ok(n)
    }
}

#[uniffi::export]
impl Engine {
    /// Creates a ZIP from files on disk. Returns the archive size.
    pub fn zip_create(
        &self,
        sources: Vec<ZipSource>,
        output: String,
        level: u8,
        cancel: Arc<CancelToken>,
        progress: Option<Arc<dyn ProgressListener>>,
    ) -> Result<u64, EngineError> {
        if sources.len() > MAX_ENTRIES {
            return Err(EngineError::limit("too many files for one archive"));
        }
        let mut total = 0u64;
        let mut names = HashSet::new();
        for s in &sources {
            safe_entry_name(&s.name)?;
            if !names.insert(s.name.as_str()) {
                return Err(EngineError::invalid(format!("duplicate entry name: {}", s.name)));
            }
            total += fs::metadata(&s.path)?.len();
        }
        if total > self.cfg.max_input_bytes {
            return Err(EngineError::limit("files are larger than the engine's input limit"));
        }
        let progress = Progress::new(progress, total);
        let mut out = AtomicFile::create(Path::new(&output))?;
        {
            let mut zip = zip::ZipWriter::new(out.file());
            let opts = SimpleFileOptions::default()
                .compression_method(zip::CompressionMethod::Deflated)
                .compression_level(Some(level.clamp(1, 9) as i64));
            let mut done = 0u64;
            for s in &sources {
                zip.start_file(s.name.as_str(), opts)?;
                let mut r = BufReader::new(File::open(&s.path)?);
                pump(&mut r, &mut zip, self.cfg.max_input_bytes, &cancel, |n| {
                    done += n;
                    progress.report(done);
                })?;
            }
            zip.finish()?;
        }
        out.commit()
    }

    /// Extracts into `output_dir`. Returns the written paths. On any error the files written so far are removed.
    pub fn zip_extract(
        &self,
        archive: String,
        output_dir: String,
        max_total_bytes: u64,
        cancel: Arc<CancelToken>,
        progress: Option<Arc<dyn ProgressListener>>,
    ) -> Result<Vec<String>, EngineError> {
        let mut zip = zip::ZipArchive::new(BufReader::new(File::open(&archive)?))?;
        if zip.len() > MAX_ENTRIES {
            return Err(EngineError::limit("archive has too many entries"));
        }
        let dir = PathBuf::from(&output_dir);
        fs::create_dir_all(&dir)?;
        let progress = Progress::new(progress, zip.len() as u64);
        let mut written: Vec<PathBuf> = Vec::new();
        let mut remaining = max_total_bytes;
        let result: EngineResult<()> = (|| {
            for i in 0..zip.len() {
                cancel.check()?;
                let mut entry = zip.by_index(i)?;
                let rel = safe_entry_name(entry.name().trim_end_matches('/'))?;
                let target = dir.join(rel);
                if entry.is_dir() {
                    fs::create_dir_all(&target)?;
                } else {
                    if entry.is_symlink() {
                        return Err(EngineError::unsupported("symbolic links in archives are not allowed"));
                    }
                    if target.exists() {
                        return Err(EngineError::invalid(format!("would overwrite {}", target.display())));
                    }
                    let mut out = AtomicFile::create(&target)?;
                    let n = {
                        let mut w = out.writer();
                        let n = pump(&mut entry, &mut w, remaining, &cancel, |_| {})?;
                        w.flush()?;
                        n
                    };
                    out.commit()?;
                    remaining -= n;
                    written.push(target);
                }
                progress.report(i as u64 + 1);
            }
            Ok(())
        })();
        if let Err(e) = result {
            written.iter().for_each(|p| {
                let _ = fs::remove_file(p);
            });
            return Err(e);
        }
        Ok(written.iter().map(|p| p.to_string_lossy().into_owned()).collect())
    }

    /// Compresses a file with Zstandard (level 1..19) or Brotli (level 0..11).
    pub fn compress_file(
        &self,
        input: String,
        output: String,
        codec: Codec,
        level: u8,
        cancel: Arc<CancelToken>,
        progress: Option<Arc<dyn ProgressListener>>,
    ) -> Result<u64, EngineError> {
        let src = File::open(&input)?;
        let size = src.metadata()?.len();
        if size > self.cfg.max_input_bytes {
            return Err(EngineError::limit("file too large"));
        }
        let progress = Progress::new(progress, size);
        let mut reader = BufReader::with_capacity(STREAM_BUF, src);
        let mut out = AtomicFile::create(Path::new(&output))?;
        let mut done = 0u64;
        let mut tick = |n: u64| {
            done += n;
            progress.report(done);
        };
        {
            let mut w = out.writer();
            match codec {
                Codec::Zstd => {
                    let mut enc = zstd::stream::write::Encoder::new(&mut w, level.clamp(1, 19) as i32)?;
                    enc.include_checksum(true)?;
                    pump(&mut reader, &mut enc, u64::MAX, &cancel, &mut tick)?;
                    enc.finish()?;
                }
                Codec::Brotli => {
                    let mut enc = brotli::CompressorWriter::new(&mut w, STREAM_BUF, level.min(11) as u32, 22);
                    pump(&mut reader, &mut enc, u64::MAX, &cancel, &mut tick)?;
                    enc.flush()?;
                    drop(enc);
                }
            }
            w.flush()?;
        }
        out.commit()
    }

    /// Decompresses a file, refusing to produce more than `max_output_bytes`.
    pub fn decompress_file(
        &self,
        input: String,
        output: String,
        codec: Codec,
        max_output_bytes: u64,
        cancel: Arc<CancelToken>,
        progress: Option<Arc<dyn ProgressListener>>,
    ) -> Result<u64, EngineError> {
        let src = File::open(&input)?;
        let progress = Progress::new(progress, src.metadata()?.len());
        let mut consumed = 0u64;
        let mut reader = Counting {
            inner: BufReader::with_capacity(STREAM_BUF, src),
            on_read: |n| {
                consumed += n;
                progress.report(consumed);
            },
        };
        let mut out = AtomicFile::create(Path::new(&output))?;
        {
            let mut w = out.writer();
            match codec {
                Codec::Zstd => {
                    let mut dec = zstd::stream::read::Decoder::new(&mut reader)?;
                    // Refuse frames that need more than 64 MiB of window memory.
                    dec.window_log_max(26)?;
                    pump(&mut dec, &mut w, max_output_bytes, &cancel, |_| {})?;
                }
                Codec::Brotli => {
                    let mut dec = brotli::Decompressor::new(&mut reader, STREAM_BUF);
                    pump(&mut dec, &mut w, max_output_bytes, &cancel, |_| {})?;
                }
            }
            w.flush()?;
        }
        out.commit()
    }
}
