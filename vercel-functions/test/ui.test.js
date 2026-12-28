'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { handleUi } = require('../lib/ui-actions.js');
const { handleAdmin } = require('../lib/admin.js');
const { cors } = require('../lib/cors.js');
const defaults = require('../../backend/admin/default-ui-config.json');

const quiet = { error() {}, warn() {} };
const verifyIdToken = async (t) => ({ uid: t, admin: t === 'boss' });
const headers = (t = 'boss') => ({ authorization: `Bearer ${t}` });

function fakeRes() {
  const res = { headers: {}, code: 0, setHeader(k, v) { this.headers[k] = v; }, status(c) { this.code = c; return this; }, json() {}, end() {} };
  return res;
}

test('CORS allows only the admin website', () => {
  const ok = fakeRes();
  assert.equal(cors({ method: 'OPTIONS', headers: { origin: 'https://cwp-notes-admin.vercel.app' } }, ok, {}), true);
  assert.equal(ok.code, 204);
  const bad = fakeRes();
  cors({ method: 'POST', headers: { origin: 'https://evil.example' } }, bad, {});
  assert.equal(bad.code, 403);
  assert.equal(cors({ method: 'POST', headers: { origin: 'https://a.example' } }, fakeRes(), { ADMIN_ORIGIN: 'https://a.example/' }), false);
});

test('UI actions need an administrator and validate the design', async () => {
  const deps = { verifyIdToken, log: quiet };
  const call = (action, token, body) => handleUi({ method: 'POST', action, headers: headers(token), body }, deps);
  assert.equal((await call('publishUiConfig', 'someone', {})).status, 403);
  assert.equal((await call('constructor', 'boss', {})).status, 404);
  const valid = await call('validateUiConfig', 'boss', { config: defaults });
  assert.equal(valid.status, 200);
  assert.ok(valid.json.data);
});

test('ban: not yourself, admins only, ids checked', async () => {
  const calls = [];
  const deps = { verifyIdToken, log: quiet, cache: { allow: async () => true }, store: { setBanned: async (...a) => calls.push(a), findByEmail: async (e) => [{ email: e }] } };
  const call = (body, token) => handleAdmin({ method: 'POST', headers: headers(token), body }, deps);
  assert.equal((await call({ action: 'setBanned', uid: 'u1', banned: true }, 'u2')).status, 403);
  assert.equal((await call({ action: 'setBanned', uid: 'boss', banned: true })).status, 400);
  assert.equal((await call({ action: 'setBanned', uid: 'a/b', banned: true })).status, 400);
  assert.equal((await call({ action: 'setBanned', uid: 'u1', banned: true })).status, 200);
  assert.deepEqual(calls, [['u1', true, 'boss']]);
  assert.equal((await call({ action: 'searchUsers', query: 'A@b.com' })).json.data.users[0].email, 'a@b.com');
});
