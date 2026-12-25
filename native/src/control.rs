//! Cancellation and progress reporting shared by every long-running operation.

use crate::error::{EngineError, EngineResult};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

/// Thread-safe cancellation flag. Kotlin cancels it when its coroutine is cancelled; Rust polls it between chunks.
#[derive(uniffi::Object, Default)]
pub struct CancelToken {
    flag: AtomicBool,
}

#[uniffi::export]
impl CancelToken {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        Arc::new(Self::default())
    }
    pub fn cancel(&self) {
        self.flag.store(true, Ordering::SeqCst);
    }
    pub fn is_cancelled(&self) -> bool {
        self.flag.load(Ordering::SeqCst)
    }
}

impl CancelToken {
    /// `Err(Cancelled)` once the token has been cancelled.
    pub fn check(&self) -> EngineResult<()> {
        if self.is_cancelled() {
            Err(EngineError::Cancelled)
        } else {
            Ok(())
        }
    }
}

/// Implemented in Kotlin/Java. Called from engine threads, so implementations must be quick and thread-safe.
#[uniffi::export(with_foreign)]
pub trait ProgressListener: Send + Sync {
    fn on_progress(&self, done: u64, total: u64);
}

/// Rate-limited progress reporter: at most one callback per 40 ms (always reports the final value).
pub struct Progress {
    listener: Option<Arc<dyn ProgressListener>>,
    last: LastTick,
    total: AtomicU64,
}

struct LastTick(std::sync::Mutex<Option<Instant>>);

impl LastTick {
    fn due(&self, every: Duration) -> bool {
        let mut g = self.0.lock().unwrap_or_else(|p| p.into_inner());
        let now = Instant::now();
        match *g {
            Some(t) if now.duration_since(t) < every => false,
            _ => {
                *g = Some(now);
                true
            }
        }
    }
}

impl Progress {
    pub fn new(listener: Option<Arc<dyn ProgressListener>>, total: u64) -> Self {
        Self {
            listener,
            last: LastTick(Default::default()),
            total: AtomicU64::new(total),
        }
    }
    pub fn none() -> Self {
        Self::new(None, 0)
    }
    pub fn set_total(&self, total: u64) {
        self.total.store(total, Ordering::Relaxed);
    }
    pub fn report(&self, done: u64) {
        if let Some(l) = &self.listener {
            let total = self.total.load(Ordering::Relaxed);
            if done >= total || self.last.due(Duration::from_millis(40)) {
                l.on_progress(done.min(total.max(done)), total);
            }
        }
    }
}
