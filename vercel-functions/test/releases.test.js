'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { normalizeDriveUrl, validateRelease, manifest } = require('../lib/releases.js');
const { createCache, KEYS } = require('../lib/cache.js');
const { handleAdmin, handleVersion } = require('../lib/admin.js');

const quiet = { warn() {}, error() {} };
const ID = 'abcdefghijklmnopqrstuvwxyz12345';
const release = (over = {}) => ({ versionName: '1.0.5', versionCode: 5, apkUrl: `https://drive.google.com/file/d/${ID}/view?usp=sharing`, sha256: 'a'.repeat(64), enabled: true, ...over });

function fakes() {
  const data = new Map();
  let reads = 0;
  const store = {
    listReleases: async () => { reads++; return [...data.values()]; },
    saveRelease: async (id, r) => { const key = id || `r${data.size + 1}`; data.set(key, { ...r, id: key }); return key; },
    setEnabled: async (id, enabled) => { data.get(id).enabled = enabled; },
    removeRelease: async (id) => { data.delete(id); },
    searchUsers: async (p) => [{ uid: 'u1', username: `${p}ya`, verified: false }],
    setVerified: async () => {},
  };
  const mem = new Map();
  const redis = {
    get: async (k) => mem.get(k) ?? null, set: async (k, v) => { mem.set(k, v); }, del: async (...k) => k.forEach((x) => mem.delete(x)),
    incr: async (k) => { const n = Number(mem.get(k) || 0) + 1; mem.set(k, String(n)); return n; }, expire: async () => {},
  };
  const verifyIdToken = async (t) => { if (t === 'bad') throw new Error('x'); return { uid: t, admin: t === 'boss' }; };
  return { store, redis, mem, reads: () => reads, deps: { store, cache: createCache(redis, quiet), verifyIdToken, log: quiet } };
}
const call = (deps, body, token = 'boss') => handleAdmin({ method: 'POST', headers: { authorization: `Bearer ${token}` }, body }, deps);

test('drive links are normalised and anything else refused', () => {
  const want = `https://drive.usercontent.google.com/download?id=${ID}&export=download&confirm=t`;
  for (const u of [`https://drive.google.com/file/d/${ID}/view`, `https://drive.google.com/open?id=${ID}`, want]) assert.equal(normalizeDriveUrl(u), want);
  for (const u of [`http://drive.google.com/file/d/${ID}`, `https://evil.com/file/d/${ID}`, `https://drive.google.com.evil.com/file/d/${ID}`, 'https://drive.google.com/drive/folders', 'x']) {
    assert.throws(() => normalizeDriveUrl(u));
  }
});

test('release validation', () => {
  assert.throws(() => validateRelease(release({ sha256: 'zz' })));
  assert.throws(() => validateRelease(release({ versionCode: 0 })));
  assert.throws(() => validateRelease(release({ minVersionCode: 6 })));
  assert.equal(manifest([validateRelease(release()), { ...validateRelease(release({ versionCode: 9 })), enabled: false }]).latest.versionCode, 5);
});

test('only administrators can use the admin API', async () => {
  const { deps } = fakes();
  assert.equal((await handleAdmin({ method: 'POST', headers: {}, body: {} }, deps)).status, 401);
  assert.equal((await call(deps, { action: 'list' }, 'bad')).status, 401);
  assert.equal((await call(deps, { action: 'setVerified', uid: 'u1', verified: true }, 'u1')).status, 403);
  assert.equal((await call(deps, { action: 'setVerified', uid: '../x', verified: true })).status, 400);
});

test('version API caches, and every write invalidates', async () => {
  const f = fakes();
  const get = () => handleVersion({ method: 'GET' }, f.deps);
  assert.equal((await get()).cache, 'MISS');
  assert.equal((await get()).cache, 'HIT');
  const saved = await call(f.deps, { action: 'save', release: release() });
  assert.equal(saved.status, 200);
  const after = await get();
  assert.equal(after.cache, 'MISS');
  assert.equal(after.json.latest.versionCode, 5);
  assert.equal((await call(f.deps, { action: 'save', release: release() })).status, 409);
  await call(f.deps, { action: 'setEnabled', id: saved.json.data.id, enabled: false });
  assert.equal((await get()).json.latest, null);
});

test('a broken Redis never breaks requests, and errors are not cached', async () => {
  const f = fakes();
  const down = () => Promise.reject(new Error('down'));
  const deps = { ...f.deps, cache: createCache({ get: down, set: down, del: down, incr: down, expire: down }, quiet) };
  assert.equal((await handleVersion({ method: 'GET' }, deps)).status, 200);
  assert.equal((await call(deps, { action: 'list' })).status, 200);
  const failing = { ...f.deps, store: { listReleases: async () => { throw new Error('db'); } } };
  assert.equal((await handleVersion({ method: 'GET' }, failing)).status, 500);
  assert.equal(f.mem.has(KEYS.latestRelease), false);
});
