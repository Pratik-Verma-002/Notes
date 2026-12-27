'use strict';
// Pure release rules: validation, Google Drive link normalisation and the public update manifest.
class ApiError extends Error {
  constructor(status, message) { super(message); this.status = status; }
}

const DRIVE_HOSTS = new Set(['drive.google.com', 'drive.usercontent.google.com', 'docs.google.com']);
const DRIVE_ID = /^[A-Za-z0-9_-]{20,100}$/;

/** Turns any Google Drive sharing link into a direct download link; rejects everything else. */
function normalizeDriveUrl(input) {
  let url;
  try { url = new URL(String(input || '').trim()); } catch { throw new ApiError(400, 'Enter a valid Google Drive link.'); }
  if (url.protocol !== 'https:' || !DRIVE_HOSTS.has(url.hostname) || url.username || url.port) {
    throw new ApiError(400, 'Only https Google Drive links are accepted.');
  }
  const fromPath = url.pathname.match(/\/file\/d\/([^/]+)/);
  const id = fromPath ? fromPath[1] : url.searchParams.get('id');
  if (!id || !DRIVE_ID.test(id)) throw new ApiError(400, 'That link has no file id. Use "Share > Copy link" on the APK file.');
  return `https://drive.usercontent.google.com/download?id=${id}&export=download&confirm=t`;
}

function text(value, max, name, required = false) {
  const s = String(value ?? '').trim();
  if (required && !s) throw new ApiError(400, `${name} is required.`);
  if (s.length > max) throw new ApiError(400, `${name} is too long (max ${max}).`);
  return s;
}

function positiveInt(value, name, optional = false) {
  if (optional && (value === undefined || value === null || value === '')) return 0;
  const n = Number(value);
  if (!Number.isInteger(n) || n < 1 || n > 2100000000) throw new ApiError(400, `${name} must be a whole number above 0.`);
  return n;
}

function validateRelease(body) {
  const sha256 = text(body.sha256, 64, 'SHA-256', true).toLowerCase();
  if (!/^[0-9a-f]{64}$/.test(sha256)) throw new ApiError(400, 'SHA-256 must be 64 hex characters.');
  const versionCode = positiveInt(body.versionCode, 'Version code');
  const minVersionCode = positiveInt(body.minVersionCode, 'Minimum version code', true);
  if (minVersionCode > versionCode) throw new ApiError(400, 'Minimum version cannot be newer than this release.');
  return {
    versionName: text(body.versionName, 40, 'Version name', true),
    versionCode,
    apkUrl: normalizeDriveUrl(body.apkUrl),
    sha256,
    size: positiveInt(body.size, 'APK size', true),
    notes: text(body.notes, 4000, 'Release notes'),
    description: text(body.description, 500, 'Description'),
    minVersionCode,
    force: body.force === true,
    enabled: body.enabled === true,
  };
}

/** The enabled release with the highest version code, or null. */
function currentRelease(list) {
  return list.filter((r) => r.enabled).sort((a, b) => b.versionCode - a.versionCode)[0] || null;
}

/** Only public fields leave the server. */
function manifest(list) {
  const r = currentRelease(list);
  if (!r) return { latest: null };
  const { versionName, versionCode, apkUrl, sha256, size, notes, description, minVersionCode, force } = r;
  return { latest: { versionName, versionCode, apkUrl, sha256, size, notes, description, minVersionCode, force } };
}

module.exports = { ApiError, normalizeDriveUrl, validateRelease, currentRelease, manifest };
