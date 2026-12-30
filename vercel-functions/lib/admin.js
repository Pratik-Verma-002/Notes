'use strict';
const { ApiError, validateRelease, currentRelease } = require('./releases.js');
const { KEYS, TTL } = require('./cache.js');

const ID = /^[A-Za-z0-9_-]{1,128}$/;
const USERNAME_PREFIX = /^[a-z][a-z0-9_.]{1,19}$/;

function need(value, pattern, name) {
  if (typeof value !== 'string' || !pattern.test(value)) throw new ApiError(400, `Bad ${name}.`);
  return value;
}

/** POST { action, ... } by a signed-in administrator (custom claim admin: true). */
async function handleAdmin({ method, headers, body }, deps) {
  const { verifyIdToken, store, cache, log = console } = deps;
  try {
    if (method !== 'POST') throw new ApiError(405, 'Use POST.');
    const auth = String((headers && headers.authorization) || '');
    if (!auth.startsWith('Bearer ')) throw new ApiError(401, 'Sign in first.');
    let user;
    try { user = await verifyIdToken(auth.slice(7).trim()); } catch (e) {
      if (e instanceof ApiError) throw e;
      throw new ApiError(401, 'Your sign-in expired. Sign in again.');
    }
    if (user.admin !== true) throw new ApiError(403, 'This account is not an administrator.');
    if (!(await cache.allow(`admin:${user.uid}`, 120, 60))) throw new ApiError(429, 'Too many requests. Wait a minute.');

    const input = body && typeof body === 'object' ? body : {};
    const releaseChanged = () => cache.invalidate(KEYS.latestRelease, KEYS.releaseList);
    let data;
    switch (input.action) {
      case 'list': {
        const { value } = await cache.cached(KEYS.releaseList, TTL.releaseList, () => store.listReleases());
        data = { releases: value, currentId: currentRelease(value)?.id || null };
        break;
      }
      case 'save': {
        const release = validateRelease(input.release || {});
        const id = input.id ? need(input.id, ID, 'release id') : null;
        const others = await store.listReleases();
        if (others.some((r) => r.versionCode === release.versionCode && r.id !== id)) {
          throw new ApiError(409, 'A release with this version code already exists.');
        }
        data = { id: await store.saveRelease(id, release, user.uid) };
        await releaseChanged();
        break;
      }
      case 'setEnabled':
        await store.setEnabled(need(input.id, ID, 'release id'), input.enabled === true, user.uid);
        await releaseChanged();
        data = {};
        break;
      case 'remove':
        await store.removeRelease(need(input.id, ID, 'release id'));
        await releaseChanged();
        data = {};
        break;
      case 'listUsers': {
        const token = typeof input.pageToken === 'string' && input.pageToken.length < 2000 ? input.pageToken : null;
        data = await store.listUsers(token);
        break;
      }
      case 'searchUsers': {
        const q = String(input.query || '').trim().toLowerCase().replace(/^@/, '');
        if (/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(q)) data = { users: await store.findByEmail(q) };
        else data = { users: await store.searchUsers(need(q, USERNAME_PREFIX, 'username (type at least 2 characters)'), 20) };
        break;
      }
      case 'setBanned': {
        const uid = need(input.uid, ID, 'user id');
        if (uid === user.uid) throw new ApiError(400, 'You cannot ban yourself.');
        await store.setBanned(uid, input.banned === true, user.uid);
        data = {};
        break;
      }
      case 'setVerified':
        await store.setVerified(need(input.uid, ID, 'user id'), input.verified === true, user.uid);
        data = {};
        break;
      default:
        throw new ApiError(400, 'Unknown action.');
    }
    return { status: 200, json: { data } };
  } catch (e) {
    if (e instanceof ApiError) return { status: e.status, json: { error: e.message } };
    log.error(e);
    return { status: 500, json: { error: 'Something went wrong on the server.' } };
  }
}

/** Public GET: the update manifest. */
async function handleVersion({ method }, { store, cache, log = console }) {
  if (method !== 'GET') return { status: 405, json: { error: 'Use GET.' } };
  const { manifest } = require('./releases.js');
  try {
    const { value, hit } = await cache.cached(KEYS.latestRelease, TTL.latestRelease, async () => manifest(await store.listReleases()));
    return { status: 200, json: value, cache: hit ? 'HIT' : 'MISS' };
  } catch (e) {
    log.error(e);
    return { status: 500, json: { error: 'Update check is unavailable.' } };
  }
}

module.exports = { handleAdmin, handleVersion };
