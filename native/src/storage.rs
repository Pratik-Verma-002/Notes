//! Temporary files, a size-bounded on-disk cache and streaming file operations.
//!
//! Everything works through files and fixed-size buffers, so memory use does not grow with the size of the data.

use crate::control::{CancelToken, Progress, ProgressListener};
use crate::error::{EngineError, EngineResult};
use crate::Engine;
use std::fs::{self, File};
use std::io::{BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime};

pub const STREAM_BUF: usize = 64 * 1024;

pub struct Storage {
    root: PathBuf,
    max_cache_bytes: u64,
    lock: Mutex<()>,
}

impl Storage {
    pub fn new(root: &Path, max_cache_bytes: u64) -> EngineResult<Self> {
        if root.as_os_str().is_empty() {
            return Err(EngineError::invalid("cache directory is empty"));
        }
        fs::create_dir_all(root.join("tmp"))?;
        fs::create_dir_all(root.join("cache"))?;
        Ok(Self {
            root: root.to_path_buf(),
            max_cache_bytes,
            lock: Mutex::new(()),
        })
    }

    fn tmp_dir(&self) -> PathBuf {
        self.root.join("tmp")
    }
    fn cache_dir(&self) -> PathBuf {
        self.root.join("cache")
    }

    /// Cache keys are hashed: whatever the caller passes can never address a path outside the cache folder.
    fn cache_path_for(&self, key: &str) -> PathBuf {
        self.cache_dir().join(blake3::hash(key.as_bytes()).to_hex().as_str())
    }

    pub fn new_temp_file(&self, prefix: &str, suffix: &str) -> EngineResult<PathBuf> {
        let safe = |s: &str| {
            s.chars()
                .filter(|c| c.is_ascii_alphanumeric() || *c == '.' || *c == '_' || *c == '-')
                .collect::<String>()
        };
        let f = tempfile::Builder::new()
            .prefix(&safe(prefix))
            .suffix(&safe(suffix))
            .tempfile_in(self.tmp_dir())?;
        let (_, path) = f.keep().map_err(|e| EngineError::Io { detail: e.to_string() })?;
        Ok(path)
    }

    pub fn clean_temp(&self, older_than: Duration) -> EngineResult<u64> {
        let mut removed = 0;
        for entry in fs::read_dir(self.tmp_dir())? {
            let entry = entry?;
            let meta = entry.metadata()?;
            let age = meta
                .modified()
                .ok()
                .and_then(|m| SystemTime::now().duration_since(m).ok())
                .unwrap_or(Duration::MAX);
            if meta.is_file() && age >= older_than && fs::remove_file(entry.path()).is_ok() {
                removed += 1;
            }
        }
        Ok(removed)
    }

    pub fn cache_put(&self, key: &str, bytes: &[u8]) -> EngineResult<()> {
        if bytes.len() as u64 > self.max_cache_bytes {
            return Err(EngineError::limit("item is larger than the whole cache"));
        }
        let _g = self.lock.lock().unwrap_or_else(|p| p.into_inner());
        let dest = self.cache_path_for(key);
        let tmp = self.new_temp_file("put_", ".part")?;
        fs::write(&tmp, bytes)?;
        fs::rename(&tmp, &dest).or_else(|_| fs::copy(&tmp, &dest).map(|_| ()).and_then(|_| fs::remove_file(&tmp)))?;
        self.evict_locked()
    }

    pub fn cache_get(&self, key: &str) -> EngineResult<Option<Vec<u8>>> {
        let _g = self.lock.lock().unwrap_or_else(|p| p.into_inner());
        let p = self.cache_path_for(key);
        match fs::read(&p) {
            Ok(b) => {
                touch(&p);
                Ok(Some(b))
            }
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(None),
            Err(e) => Err(e.into()),
        }
    }

    pub fn cache_remove(&self, key: &str) -> EngineResult<()> {
        let _g = self.lock.lock().unwrap_or_else(|p| p.into_inner());
        match fs::remove_file(self.cache_path_for(key)) {
            Ok(()) => Ok(()),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(()),
            Err(e) => Err(e.into()),
        }
    }

    pub fn cache_size(&self) -> EngineResult<u64> {
        let _g = self.lock.lock().unwrap_or_else(|p| p.into_inner());
        Ok(dir_entries(&self.cache_dir())?.iter().map(|(_, len, _)| *len).sum())
    }

    pub fn cache_clear(&self) -> EngineResult<()> {
        let _g = self.lock.lock().unwrap_or_else(|p| p.into_inner());
        for (p, _, _) in dir_entries(&self.cache_dir())? {
            let _ = fs::remove_file(p);
        }
        Ok(())
    }

    /// Removes the least recently used items until the cache fits its budget.
    fn evict_locked(&self) -> EngineResult<()> {
        let mut entries = dir_entries(&self.cache_dir())?;
        let mut total: u64 = entries.iter().map(|(_, l, _)| *l).sum();
        if total <= self.max_cache_bytes {
            return Ok(());
        }
        entries.sort_by_key(|(_, _, m)| *m);
        for (p, len, _) in entries {
            if total <= self.max_cache_bytes {
                break;
            }
            if fs::remove_file(&p).is_ok() {
                total = total.saturating_sub(len);
            }
        }
        Ok(())
    }
}

fn touch(p: &Path) {
    if let Ok(f) = fs::OpenOptions::new().write(true).open(p) {
        let _ = f.set_modified(SystemTime::now());
    }
}

fn dir_entries(dir: &Path) -> EngineResult<Vec<(PathBuf, u64, SystemTime)>> {
    let mut out = Vec::new();
    for e in fs::read_dir(dir)? {
        let e = e?;
        let m = e.metadata()?;
        if m.is_file() {
            out.push((e.path(), m.len(), m.modified().unwrap_or(SystemTime::UNIX_EPOCH)));
        }
    }
    Ok(out)
}

/// Writes through a temporary file in the destination folder and renames it into place when finished, so a
/// crash, cancel or full disk never leaves a half-written output.
pub struct AtomicFile {
    tmp: tempfile::NamedTempFile,
    dest: PathBuf,
}

impl AtomicFile {
    pub fn create(dest: &Path) -> EngineResult<Self> {
        if dest.as_os_str().is_empty() {
            return Err(EngineError::invalid("output path is empty"));
        }
        let dir = dest
            .parent()
            .filter(|p| !p.as_os_str().is_empty())
            .unwrap_or_else(|| Path::new("."));
        fs::create_dir_all(dir)?;
        Ok(Self {
            tmp: tempfile::Builder::new().prefix(".part_").tempfile_in(dir)?,
            dest: dest.to_path_buf(),
        })
    }
    pub fn writer(&mut self) -> BufWriter<&mut File> {
        BufWriter::with_capacity(STREAM_BUF, self.tmp.as_file_mut())
    }
    pub fn file(&mut self) -> &mut File {
        self.tmp.as_file_mut()
    }
    /// Flushes to disk and moves the file to its final name.
    pub fn commit(mut self) -> EngineResult<u64> {
        self.tmp.as_file_mut().flush()?;
        self.tmp.as_file().sync_all()?;
        let len = self.tmp.as_file().metadata()?.len();
        self.tmp.persist(&self.dest).map_err(|e| EngineError::Io {
            detail: e.error.to_string(),
        })?;
        Ok(len)
    }
}

/// Copies `src` to `dst` in 64 KiB pieces with progress and cancellation. Returns the number of bytes copied.
pub fn copy_streaming(src: &Path, dst: &Path, cancel: &CancelToken, progress: &Progress, max_bytes: u64) -> EngineResult<u64> {
    let meta = fs::metadata(src)?;
    if !meta.is_file() {
        return Err(EngineError::invalid("source is not a file"));
    }
    if meta.len() > max_bytes {
        return Err(EngineError::limit(format!(
            "file is {} bytes, the limit is {max_bytes}",
            meta.len()
        )));
    }
    progress.set_total(meta.len());
    let mut input = BufReader::with_capacity(STREAM_BUF, File::open(src)?);
    let mut out = AtomicFile::create(dst)?;
    let mut buf = vec![0u8; STREAM_BUF];
    let mut done = 0u64;
    {
        let mut w = out.writer();
        loop {
            cancel.check()?;
            let n = input.read(&mut buf)?;
            if n == 0 {
                break;
            }
            w.write_all(&buf[..n])?;
            done += n as u64;
            progress.report(done);
        }
        w.flush()?;
    }
    progress.report(done);
    out.commit()
}

#[uniffi::export]
impl Engine {
    /// A new empty temporary file inside the engine's temp folder. The caller deletes it (or calls `clean_temp_files`).
    pub fn create_temp_file(&self, prefix: String, suffix: String) -> Result<String, EngineError> {
        Ok(self.storage.new_temp_file(&prefix, &suffix)?.to_string_lossy().into_owned())
    }

    /// Deletes temporary files older than `older_than_seconds`. Returns how many were removed.
    pub fn clean_temp_files(&self, older_than_seconds: u64) -> Result<u64, EngineError> {
        self.storage.clean_temp(Duration::from_secs(older_than_seconds))
    }

    pub fn cache_put(&self, key: String, bytes: Vec<u8>) -> Result<(), EngineError> {
        self.storage.cache_put(&key, &bytes)
    }

    pub fn cache_get(&self, key: String) -> Result<Option<Vec<u8>>, EngineError> {
        self.storage.cache_get(&key)
    }

    pub fn cache_remove(&self, key: String) -> Result<(), EngineError> {
        self.storage.cache_remove(&key)
    }

    pub fn cache_size_bytes(&self) -> Result<u64, EngineError> {
        self.storage.cache_size()
    }

    pub fn cache_clear(&self) -> Result<(), EngineError> {
        self.storage.cache_clear()
    }

    /// Streams `source` to `destination` (atomically) without loading it into memory.
    pub fn copy_file(
        &self,
        source: String,
        destination: String,
        cancel: Arc<CancelToken>,
        progress: Option<Arc<dyn ProgressListener>>,
    ) -> Result<u64, EngineError> {
        copy_streaming(
            Path::new(&source),
            Path::new(&destination),
            &cancel,
            &Progress::new(progress, 0),
            self.cfg.max_input_bytes,
        )
    }
}
