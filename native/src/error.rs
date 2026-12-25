//! One structured error type for the whole engine. Every public function returns it; nothing panics on bad input.

use std::io;

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum EngineError {
    /// The caller passed something that makes no sense (empty path, zero size, bad key length ...).
    #[error("Invalid input: {detail}")]
    InvalidInput { detail: String },
    /// A valid file, but of a type this engine does not handle.
    #[error("Unsupported format: {detail}")]
    Unsupported { detail: String },
    /// The file is damaged, truncated or not what it claims to be.
    #[error("Corrupted or unreadable data: {detail}")]
    Corrupted { detail: String },
    /// A safety limit was hit (image too large, archive too big, too many entries ...).
    #[error("Limit exceeded: {detail}")]
    LimitExceeded { detail: String },
    #[error("I/O error: {detail}")]
    Io { detail: String },
    #[error("Operation cancelled")]
    Cancelled,
    /// Wrong key, damaged ciphertext or any other cryptographic failure. Deliberately vague.
    #[error("Cryptographic failure: {detail}")]
    Crypto { detail: String },
    #[error("Internal error: {detail}")]
    Internal { detail: String },
}

pub type EngineResult<T> = Result<T, EngineError>;

impl EngineError {
    pub fn invalid(detail: impl Into<String>) -> Self {
        Self::InvalidInput { detail: detail.into() }
    }
    pub fn corrupted(detail: impl Into<String>) -> Self {
        Self::Corrupted { detail: detail.into() }
    }
    pub fn unsupported(detail: impl Into<String>) -> Self {
        Self::Unsupported { detail: detail.into() }
    }
    pub fn limit(detail: impl Into<String>) -> Self {
        Self::LimitExceeded { detail: detail.into() }
    }
    pub fn crypto(detail: impl Into<String>) -> Self {
        Self::Crypto { detail: detail.into() }
    }
}

impl From<io::Error> for EngineError {
    fn from(e: io::Error) -> Self {
        match e.kind() {
            io::ErrorKind::UnexpectedEof | io::ErrorKind::InvalidData => Self::Corrupted { detail: e.to_string() },
            _ => Self::Io { detail: e.to_string() },
        }
    }
}

impl From<image::ImageError> for EngineError {
    fn from(e: image::ImageError) -> Self {
        use image::ImageError as E;
        match e {
            E::Limits(l) => Self::LimitExceeded { detail: l.to_string() },
            E::Unsupported(u) => Self::Unsupported { detail: u.to_string() },
            E::IoError(io) => io.into(),
            E::Decoding(d) => Self::Corrupted { detail: d.to_string() },
            other => Self::Internal { detail: other.to_string() },
        }
    }
}

impl From<symphonia::core::errors::Error> for EngineError {
    fn from(e: symphonia::core::errors::Error) -> Self {
        use symphonia::core::errors::Error as E;
        match e {
            E::IoError(io) => io.into(),
            E::DecodeError(m) => Self::Corrupted { detail: m.to_string() },
            E::Unsupported(m) => Self::Unsupported { detail: m.to_string() },
            E::LimitError(m) => Self::LimitExceeded { detail: m.to_string() },
            other => Self::Corrupted { detail: other.to_string() },
        }
    }
}

impl From<zip::result::ZipError> for EngineError {
    fn from(e: zip::result::ZipError) -> Self {
        use zip::result::ZipError as Z;
        match e {
            Z::Io(io) => io.into(),
            Z::UnsupportedArchive(m) => Self::Unsupported { detail: m.to_string() },
            other => Self::Corrupted { detail: other.to_string() },
        }
    }
}
