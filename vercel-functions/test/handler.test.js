'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { handle } = require('../lib/handler.js');

const live = { callerId: 'a', calleeId: 'b', status: 'ringing' };
const deps = (call = live) => ({
  verifyIdToken: async (t) => { if (t === 'bad') throw new Error('x'); return { uid: t }; },
  getCall: async () => call,
  mintToken: async (uid, room) => ({ token: `tok-${uid}-${room}`, url: 'wss://x.livekit.cloud' }),
});
const req = (over = {}) => ({ method: 'POST', headers: { authorization: 'Bearer a' }, body: { callId: 'call-12345678' }, ...over });

test('caller and callee get a token for the call room', async () => {
  const r = await handle(req(), deps());
  assert.strictEqual(r.status, 200); assert.strictEqual(r.json.token, 'tok-a-call-12345678');
  assert.strictEqual((await handle(req({ headers: { authorization: 'Bearer b' } }), deps())).status, 200);
});
test('missing or bad sign-in is 401', async () => {
  assert.strictEqual((await handle(req({ headers: {} }), deps())).status, 401);
  assert.strictEqual((await handle(req({ headers: { authorization: 'Bearer bad' } }), deps())).status, 401);
});
test('stranger is 403, missing call 404, finished call 409', async () => {
  assert.strictEqual((await handle(req({ headers: { authorization: 'Bearer c' } }), deps())).status, 403);
  assert.strictEqual((await handle(req(), deps(null))).status, 404);
  assert.strictEqual((await handle(req(), deps({ ...live, status: 'ended' }))).status, 409);
});
test('bad call id is 400 and only POST is allowed', async () => {
  assert.strictEqual((await handle(req({ body: { callId: '../x' } }), deps())).status, 400);
  assert.strictEqual((await handle(req({ body: undefined }), deps())).status, 400);
  assert.strictEqual((await handle(req({ method: 'GET' }), deps())).status, 405);
});
test('unexpected errors never leak details', async () => {
  const d = deps(); d.mintToken = async () => { throw new Error('secret stack'); };
  const r = await handle(req(), d);
  assert.strictEqual(r.status, 500); assert.ok(!JSON.stringify(r.json).includes('secret'));
});
