'use strict';
// Reads the Firebase service account from the environment and explains what is wrong with it in plain words.
const { ApiError } = require('./releases.js');

function serviceAccount(env = process.env) {
  let raw = String(env.FIREBASE_SERVICE_ACCOUNT || env.FIREBASE_SERVICE_ACCOUNT_JSON || '').trim();
  if (!raw) throw new ApiError(500, 'Server setup: add FIREBASE_SERVICE_ACCOUNT in Vercel (project notes-functions), then redeploy.');
  // Tolerate what phones often do when pasting: surrounding quotes, or a base64 copy of the file.
  if (/^['"]\{[\s\S]*\}['"]$/.test(raw)) raw = raw.slice(1, -1);
  if (!raw.startsWith('{')) raw = Buffer.from(raw, 'base64').toString('utf8');
  let account;
  try { account = JSON.parse(raw); } catch {
    throw new ApiError(500, 'Server setup: FIREBASE_SERVICE_ACCOUNT is not valid JSON. Paste the whole key file, from { to }, and redeploy.');
  }
  if (!account.project_id || !account.client_email || !account.private_key) {
    throw new ApiError(500, 'Server setup: FIREBASE_SERVICE_ACCOUNT is not a service account key (project_id, client_email or private_key is missing). google-services.json is a different file.');
  }
  account.private_key = String(account.private_key).replace(/\\n/g, '\n');
  return account;
}

/** The project a token was issued for, read without verifying it (only used to word an error). */
function tokenProject(token) {
  try { return String(JSON.parse(Buffer.from(token.split('.')[1], 'base64url').toString('utf8')).aud || ''); } catch { return ''; }
}

/** Turns a verification failure into the right message: really expired, or the server is set up wrongly. */
function explainTokenError(error, token, projectId) {
  const aud = tokenProject(token);
  if (aud && aud !== projectId) {
    return new ApiError(500, `Server setup: Vercel has the key of Firebase project "${projectId}", but this website uses "${aud}". Put the "${aud}" key in FIREBASE_SERVICE_ACCOUNT and redeploy.`);
  }
  if (['auth/id-token-expired', 'auth/id-token-revoked', 'auth/user-disabled'].includes(error && error.code)) {
    return new ApiError(401, 'Your sign-in expired. Sign in again.');
  }
  return new ApiError(500, `Server setup: Firebase rejected the check (${(error && error.code) || 'unknown error'}). Generate a new service account key, save it in Vercel and redeploy.`);
}

module.exports = { serviceAccount, explainTokenError, tokenProject };
