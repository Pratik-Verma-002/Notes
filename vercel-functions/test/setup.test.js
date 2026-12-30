'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { serviceAccount, explainTokenError } = require('../lib/account.js');
const health = require('../api/health.js');
const { cors } = require('../lib/cors.js');

const key = { project_id: 'new-proj', client_email: 'a@b.c', private_key: 'line1\\nline2' };
const token = (aud) => `x.${Buffer.from(JSON.stringify({ aud })).toString('base64url')}.y`;
const res = () => ({ headers: {}, code: 0, body: null, setHeader(k, v) { this.headers[k] = v; }, status(c) { this.code = c; return this; }, json(b) { this.body = b; }, end() {} });

test('service account problems are named', () => {
  assert.throws(() => serviceAccount({}), /add FIREBASE_SERVICE_ACCOUNT/);
  assert.throws(() => serviceAccount({ FIREBASE_SERVICE_ACCOUNT: '{"a":' }), /not valid JSON/);
  assert.throws(() => serviceAccount({ FIREBASE_SERVICE_ACCOUNT: '{"project_info":{}}' }), /not a service account key/);
  for (const raw of [JSON.stringify(key), `'${JSON.stringify(key)}'`, Buffer.from(JSON.stringify(key)).toString('base64')]) {
    assert.equal(serviceAccount({ FIREBASE_SERVICE_ACCOUNT: raw }).private_key, 'line1\nline2');
  }
});

test('a key from the wrong project is not reported as an expired sign-in', () => {
  const wrong = explainTokenError({ code: 'auth/argument-error' }, token('new-proj'), 'old-proj');
  assert.equal(wrong.status, 500);
  assert.match(wrong.message, /old-proj.*new-proj/);
  assert.equal(explainTokenError({ code: 'auth/id-token-expired' }, token('p'), 'p').status, 401);
});

test('health and CORS always answer the website', async () => {
  const r = res();
  await health({ method: 'GET', headers: { origin: 'https://panel.example' } }, r);
  assert.equal(r.body.ok, false);
  assert.equal(r.headers['Access-Control-Allow-Origin'], 'https://panel.example');
  const pre = res();
  assert.equal(cors({ method: 'OPTIONS', headers: {} }, pre), true);
  assert.equal(pre.code, 204);
});
