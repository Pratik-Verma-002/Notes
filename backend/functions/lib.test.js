const test = require('node:test');
const assert = require('node:assert/strict');
const lib = require('./lib.js');
const defaults = () => JSON.parse(require('node:fs').readFileSync(require('node:path').join(__dirname, 'default-ui-config.json'), 'utf8'));

const { makeDeps } = require('./testing.js');
const rejects = (promise, code) => assert.rejects(promise, (e) => e.code === code);

test('only administrators pass the admin check', () => {
  assert.throws(() => lib.assertAdmin(null), (e) => e.code === 'unauthenticated');
  assert.throws(() => lib.assertAdmin({ token: {} }), (e) => e.code === 'permission-denied');
  assert.throws(() => lib.assertAdmin({ token: { admin: 'true' } }), (e) => e.code === 'permission-denied');
  assert.doesNotThrow(() => lib.assertAdmin({ token: { admin: true } }));
});

test('publish stores the live config, a history entry and an increasing version', async () => {
  const d = makeDeps();
  const cfg = defaults(); cfg.theme.light.primary = '#FF5722';
  const r1 = await lib.publish(d, { config: cfg, channel: 'production', uid: 'admin1', note: 'orange accent' });
  assert.equal(r1.version, 1);
  const live = d.db.data.get('uiConfig/production');
  assert.equal(JSON.parse(live.json).theme.light.primary, '#FF5722');
  assert.equal(live.version, 1);
  assert.equal(d.db.data.get('uiVersions/1').publishedBy, 'admin1');
  const r2 = await lib.publish(d, { config: defaults(), channel: 'test', uid: 'admin1' });
  assert.equal(r2.version, 2);
  assert.equal(JSON.parse(d.db.data.get('uiConfig/test').json).theme.light.primary, '#1B5FEA');
  assert.equal(JSON.parse(d.db.data.get('uiConfig/production').json).theme.light.primary, '#FF5722'); // test publish left production alone
});

test('an invalid configuration is rejected and changes nothing', async () => {
  const d = makeDeps();
  const bad = defaults(); bad.theme.light.primary = 'orange';
  await rejects(lib.publish(d, { config: bad, channel: 'production', uid: 'a' }), 'invalid-argument');
  assert.equal(d.db.data.size, 0);
  await rejects(lib.publish(d, { config: defaults(), channel: 'staging', uid: 'a' }), 'invalid-argument');
  const extra = defaults(); extra.evil = 'eval(1)';
  await rejects(lib.publish(d, { config: extra, channel: 'production', uid: 'a' }), 'invalid-argument');
  assert.equal(d.db.data.size, 0);
});

test('rollback republishes an old version as a new one and keeps history', async () => {
  const d = makeDeps();
  const a = defaults(); a.theme.light.primary = '#112233';
  const b = defaults(); b.theme.light.primary = '#445566';
  await lib.publish(d, { config: a, channel: 'production', uid: 'a' });   // v1
  await lib.publish(d, { config: b, channel: 'production', uid: 'a' });   // v2
  const r = await lib.rollback(d, { version: 1, channel: 'production', uid: 'a' });
  assert.equal(r.version, 3);
  assert.equal(JSON.parse(d.db.data.get('uiConfig/production').json).theme.light.primary, '#112233');
  assert.equal(d.db.data.get('uiVersions/3').rollbackOf, 1);
  assert.equal(d.db.data.has('uiVersions/2'), true);
  await rejects(lib.rollback(d, { version: 99, channel: 'production', uid: 'a' }), 'not-found');
});

test('scheduled publishing: validated, runs once when due, can be cancelled', async () => {
  let clock = 1_000_000;
  const d = makeDeps(); d.now = () => clock;
  const cfg = defaults(); cfg.home.title = 'Scheduled';
  await rejects(lib.schedule(d, { config: cfg, channel: 'production', runAtMs: clock + 1000, uid: 'a' }), 'invalid-argument'); // too soon
  const { id } = await lib.schedule(d, { config: cfg, channel: 'production', runAtMs: clock + 5 * 60_000, uid: 'a' });
  assert.deepEqual(await lib.runDueSchedules(d), []);            // not due yet
  clock += 6 * 60_000;
  const first = await lib.runDueSchedules(d);
  assert.equal(first.length, 1);
  assert.equal(JSON.parse(d.db.data.get('uiConfig/production').json).home.title, 'Scheduled');
  assert.equal(d.db.data.get(`uiSchedules/${id}`).status, 'done');
  assert.deepEqual(await lib.runDueSchedules(d), []);            // never runs twice
  const second = await lib.schedule(d, { config: cfg, channel: 'test', runAtMs: clock + 5 * 60_000, uid: 'a' });
  await lib.cancelSchedule(d, { id: second.id });
  clock += 10 * 60_000;
  assert.deepEqual(await lib.runDueSchedules(d), []);            // cancelled stays cancelled
  await rejects(lib.cancelSchedule(d, { id }), 'failed-precondition');
});

test('Remote Config template gets maintenance and minimum version parameters', () => {
  const t = lib.applyOperational({ parameters: { other: { defaultValue: { value: 'keep' } } } },
    { maintenanceEnabled: true, maintenanceMessage: 'Back soon', minVersionCode: 7 });
  assert.equal(t.parameters.maintenance_enabled.defaultValue.value, 'true');
  assert.equal(t.parameters.maintenance_enabled.valueType, 'BOOLEAN');
  assert.equal(t.parameters.min_version_code.defaultValue.value, '7');
  assert.equal(t.parameters.other.defaultValue.value, 'keep');
  assert.throws(() => lib.applyOperational({}, { maintenanceEnabled: 'yes', maintenanceMessage: '', minVersionCode: 1 }));
  assert.throws(() => lib.applyOperational({}, { maintenanceEnabled: true, maintenanceMessage: '', minVersionCode: -1 }));
});

test('test devices are looked up by email and stored by uid', async () => {
  const d = makeDeps();
  const r = await lib.addTestDevice(d, { email: 'tester@example.com', uid: 'admin1' });
  assert.equal(r.uid, 'u-test');
  assert.equal(d.db.data.get('uiTestDevices/u-test').addedBy, 'admin1');
  await rejects(lib.addTestDevice(d, { email: 'nobody@example.com', uid: 'a' }), 'not-found');
  await rejects(lib.addTestDevice(d, { email: 'not an email', uid: 'a' }), 'invalid-argument');
  await lib.removeTestDevice(d, { uid: 'u-test' });
  assert.equal(d.db.data.has('uiTestDevices/u-test'), false);
});
