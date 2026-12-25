//! SHA-256, BLAKE3 and AES-256-GCM, using the audited RustCrypto and BLAKE3 crates.
//!
//! Files are encrypted as an authenticated STREAM of 64 KiB chunks, so memory use is constant and any change,
//! reordering or truncation of the ciphertext is detected.

use crate::control::{CancelToken, Progress, ProgressListener};
use crate::error::{EngineError, EngineResult};
use crate::storage::{AtomicFile, STREAM_BUF};
use crate::Engine;
use aes_gcm::aead::stream::{DecryptorBE32, EncryptorBE32};
use aes_gcm::aead::{Aead, AeadCore, KeyInit, OsRng, Payload};
use aes_gcm::{Aes256Gcm, Key, Nonce};
use sha2::{Digest, Sha256};
use std::fs::File;
use std::io::{Read, Write};
use std::path::Path;
use std::sync::Arc;

const MAGIC: &[u8; 6] = b"NEAG1\0";
const CHUNK: usize = 64 * 1024;
const TAG: usize = 16;
const STREAM_NONCE: usize = 7;
const GCM_NONCE: usize = 12;

fn cipher(key: &[u8]) -> EngineResult<Aes256Gcm> {
    if key.len() != 32 {
        return Err(EngineError::invalid("key must be 32 bytes"));
    }
    Ok(Aes256Gcm::new(Key::<Aes256Gcm>::from_slice(key)))
}

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

fn for_each_block(path: &str, max: u64, cancel: &CancelToken, mut f: impl FnMut(&[u8])) -> EngineResult<()> {
    let mut file = File::open(path)?;
    if file.metadata()?.len() > max {
        return Err(EngineError::limit("file too large"));
    }
    let mut buf = vec![0u8; STREAM_BUF];
    loop {
        cancel.check()?;
        let n = file.read(&mut buf)?;
        if n == 0 {
            return Ok(());
        }
        f(&buf[..n]);
    }
}

/// Reads until `buf` is full or the input ends.
fn read_full(r: &mut impl Read, buf: &mut [u8]) -> std::io::Result<usize> {
    let mut n = 0;
    while n < buf.len() {
        match r.read(&mut buf[n..])? {
            0 => break,
            k => n += k,
        }
    }
    Ok(n)
}

fn encrypt_stream(key: &[u8], input: &Path, output: &Path, cancel: &CancelToken, progress: &Progress) -> EngineResult<u64> {
    let c = cipher(key)?;
    let mut src = File::open(input)?;
    progress.set_total(src.metadata()?.len());
    let random = Aes256Gcm::generate_nonce(&mut OsRng);
    let nonce = &random[..STREAM_NONCE];
    let mut enc = EncryptorBE32::from_aead(c, nonce.into());
    let mut out = AtomicFile::create(output)?;
    {
        let mut w = out.writer();
        w.write_all(MAGIC)?;
        w.write_all(nonce)?;
        let mut cur = vec![0u8; CHUNK];
        let mut next = vec![0u8; CHUNK];
        let mut cur_len = read_full(&mut src, &mut cur)?;
        let mut done = 0u64;
        loop {
            cancel.check()?;
            // Read one chunk ahead so the final chunk can be marked as final.
            let next_len = if cur_len == CHUNK { read_full(&mut src, &mut next)? } else { 0 };
            done += cur_len as u64;
            if next_len == 0 {
                let sealed = enc
                    .encrypt_last(&cur[..cur_len])
                    .map_err(|_| EngineError::crypto("encryption failed"))?;
                w.write_all(&sealed)?;
                progress.report(done);
                break;
            }
            let sealed = enc
                .encrypt_next(&cur[..cur_len])
                .map_err(|_| EngineError::crypto("encryption failed"))?;
            w.write_all(&sealed)?;
            progress.report(done);
            std::mem::swap(&mut cur, &mut next);
            cur_len = next_len;
        }
        w.flush()?;
    }
    out.commit()
}

fn decrypt_stream(key: &[u8], input: &Path, output: &Path, cancel: &CancelToken, progress: &Progress) -> EngineResult<u64> {
    let c = cipher(key)?;
    let mut src = File::open(input)?;
    progress.set_total(src.metadata()?.len());
    let mut header = [0u8; MAGIC.len() + STREAM_NONCE];
    if read_full(&mut src, &mut header)? != header.len() || &header[..MAGIC.len()] != MAGIC {
        return Err(EngineError::corrupted("not an encrypted file made by this engine"));
    }
    let mut dec = DecryptorBE32::from_aead(c, header[MAGIC.len()..].into());
    let mut out = AtomicFile::create(output)?;
    {
        let mut w = out.writer();
        let mut cur = vec![0u8; CHUNK + TAG];
        let mut next = vec![0u8; CHUNK + TAG];
        let mut cur_len = read_full(&mut src, &mut cur)?;
        let mut done = header.len() as u64;
        let bad = || EngineError::crypto("wrong key, or the file is damaged");
        loop {
            cancel.check()?;
            let next_len = if cur_len == CHUNK + TAG {
                read_full(&mut src, &mut next)?
            } else {
                0
            };
            done += cur_len as u64;
            if next_len == 0 {
                let plain = dec.decrypt_last(&cur[..cur_len]).map_err(|_| bad())?;
                w.write_all(&plain)?;
                progress.report(done);
                break;
            }
            let plain = dec.decrypt_next(&cur[..cur_len]).map_err(|_| bad())?;
            w.write_all(&plain)?;
            progress.report(done);
            std::mem::swap(&mut cur, &mut next);
            cur_len = next_len;
        }
        w.flush()?;
    }
    // Nothing is published unless every chunk, including the last one, authenticated.
    out.commit()
}

#[uniffi::export]
impl Engine {
    pub fn sha256_bytes(&self, data: Vec<u8>) -> String {
        hex(&Sha256::digest(&data))
    }

    pub fn blake3_bytes(&self, data: Vec<u8>) -> String {
        blake3::hash(&data).to_hex().to_string()
    }

    pub fn sha256_file(&self, path: String, cancel: Arc<CancelToken>) -> Result<String, EngineError> {
        let mut h = Sha256::new();
        for_each_block(&path, self.cfg.max_input_bytes, &cancel, |b| h.update(b))?;
        Ok(hex(&h.finalize()))
    }

    pub fn blake3_file(&self, path: String, cancel: Arc<CancelToken>) -> Result<String, EngineError> {
        let mut h = blake3::Hasher::new();
        for_each_block(&path, self.cfg.max_input_bytes, &cancel, |b| {
            h.update(b);
        })?;
        Ok(h.finalize().to_hex().to_string())
    }

    /// A new random 256-bit key from the operating system.
    pub fn generate_key(&self) -> Vec<u8> {
        Aes256Gcm::generate_key(&mut OsRng).to_vec()
    }

    /// Returns `nonce (12) || ciphertext || tag`. A fresh random nonce is used for every call.
    pub fn aes_gcm_encrypt(&self, key: Vec<u8>, plaintext: Vec<u8>, aad: Vec<u8>) -> Result<Vec<u8>, EngineError> {
        let c = cipher(&key)?;
        let nonce = Aes256Gcm::generate_nonce(&mut OsRng);
        let sealed = c
            .encrypt(
                &nonce,
                Payload {
                    msg: &plaintext,
                    aad: &aad,
                },
            )
            .map_err(|_| EngineError::crypto("encryption failed"))?;
        let mut out = nonce.to_vec();
        out.extend_from_slice(&sealed);
        Ok(out)
    }

    pub fn aes_gcm_decrypt(&self, key: Vec<u8>, data: Vec<u8>, aad: Vec<u8>) -> Result<Vec<u8>, EngineError> {
        let c = cipher(&key)?;
        if data.len() < GCM_NONCE + TAG {
            return Err(EngineError::corrupted("ciphertext is too short"));
        }
        let (nonce, body) = data.split_at(GCM_NONCE);
        c.decrypt(Nonce::from_slice(nonce), Payload { msg: body, aad: &aad })
            .map_err(|_| EngineError::crypto("wrong key, or the data is damaged"))
    }

    pub fn encrypt_file(
        &self,
        key: Vec<u8>,
        input: String,
        output: String,
        cancel: Arc<CancelToken>,
        progress: Option<Arc<dyn ProgressListener>>,
    ) -> Result<u64, EngineError> {
        encrypt_stream(&key, Path::new(&input), Path::new(&output), &cancel, &Progress::new(progress, 0))
    }

    pub fn decrypt_file(
        &self,
        key: Vec<u8>,
        input: String,
        output: String,
        cancel: Arc<CancelToken>,
        progress: Option<Arc<dyn ProgressListener>>,
    ) -> Result<u64, EngineError> {
        decrypt_stream(&key, Path::new(&input), Path::new(&output), &cancel, &Progress::new(progress, 0))
    }
}
