'use strict';
// Pure publishing logic. Everything that touches Firebase is passed in (`deps`), so the same code runs in Cloud
// Functions and in the local tests with an in-memory database.
const { validateUiConfig } = require('./ui-validate.js');
const schema = require('./ui-config.schema.json');

class AppError extends Error {
  constructor(code, message) { super(message); this.code = code; }
}

const CHANNELS = ['production', 'test'];

function assertAdmin(auth) {
  if (!auth) throw new AppError('unauthenticated', 'Sign in first.');
  if (!auth.token || auth.token.admin !== true) throw new AppError('permission-denied', 'Administrator access required.');
}

function parseConfigInput(config) {
  if (config === null || typeof config !== 'object' || Array.isArray(config)) throw new AppError('invalid-argument', 'config must be an object.');
  const result = validateUiConfig(schema, config);
  if (!result.valid) throw new AppError('invalid-argument', 'Invalid configuration: ' + result.errors.slice(0, 8).join('; '));
  return config;
}

function assertChannel(channel) {
  if (!CHANNELS.includes(channel)) throw new AppError('invalid-argument', 'channel must be "production" or "test".');
}

function cleanNote(note) {
  if (note === undefined || note === null) return '';
  if (typeof note !== 'string' || note.length > 200) throw new AppError('invalid-argument', 'note must be text of at most 200 characters.');
  return note;
}

/** Validates, then atomically: bumps the global version, stores it in history, and makes it the live config of a channel. */
async function publish(deps, { config, channel, uid, note, kind = 'publish', rollbackOf = null }) {
  const { db, FieldValue } = deps;
  assertChannel(channel);
  parseConfigInput(config);
  const json = JSON.stringify(config);
  const counterRef = db.collection('uiMeta').doc('counters');
  let version = 0;
  await db.runTransaction(async (tx) => {
    const counter = await tx.get(counterRef);
    version = ((counter.exists && counter.data().version) || 0) + 1;
    const entry = { version, channel, json, note: cleanNote(note), kind, rollbackOf, publishedBy: uid, publishedAt: FieldValue.serverTimestamp() };
    tx.set(db.collection('uiVersions').doc(String(version)), entry);
    tx.set(db.collection('uiConfig').doc(channel), { version, json, note: entry.note, publishedBy: uid, publishedAt: FieldValue.serverTimestamp() });
    tx.set(counterRef, { version });
  });
  return { version, channel };
}

/** Rollback never rewrites history: the old configuration is published again as a new version. */
async function rollback(deps, { version, channel, uid }) {
  assertChannel(channel);
  if (!Number.isInteger(version) || version < 1) throw new AppError('invalid-argument', 'version must be a positive integer.');
  const snap = await deps.db.collection('uiVersions').doc(String(version)).get();
  if (!snap.exists) throw new AppError('not-found', `Version ${version} does not exist.`);
  const config = JSON.parse(snap.data().json);
  return publish(deps, { config, channel, uid, note: `Rollback to version ${version}`, kind: 'rollback', rollbackOf: version });
}

async function schedule(deps, { config, channel, runAtMs, uid, note }) {
  const { db, FieldValue, Timestamp, now } = deps;
  assertChannel(channel);
  parseConfigInput(config);
  if (!Number.isFinite(runAtMs)) throw new AppError('invalid-argument', 'runAt must be a time.');
  const t = now();
  if (runAtMs < t + 60_000) throw new AppError('invalid-argument', 'Schedule at least one minute in the future.');
  if (runAtMs > t + 90 * 24 * 3600_000) throw new AppError('invalid-argument', 'Schedule at most 90 days ahead.');
  const ref = db.collection('uiSchedules').doc();
  await ref.set({
    json: JSON.stringify(config), channel, note: cleanNote(note), status: 'pending',
    runAt: Timestamp.fromMillis(runAtMs), createdBy: uid, createdAt: FieldValue.serverTimestamp(),
  });
  return { id: ref.id };
}

async function cancelSchedule(deps, { id }) {
  const ref = deps.db.collection('uiSchedules').doc(String(id));
  await deps.db.runTransaction(async (tx) => {
    const s = await tx.get(ref);
    if (!s.exists) throw new AppError('not-found', 'Schedule not found.');
    if (s.data().status !== 'pending') throw new AppError('failed-precondition', 'Only pending schedules can be cancelled.');
    tx.update(ref, { status: 'cancelled' });
  });
  return { ok: true };
}

/** Called every minute by Cloud Scheduler. Publishes everything that is due; each schedule runs at most once. */
async function runDueSchedules(deps) {
  const { db, Timestamp, now } = deps;
  const due = await db.collection('uiSchedules').where('runAt', '<=', Timestamp.fromMillis(now())).limit(20).get();
  const results = [];
  for (const doc of due.docs) {
    if (doc.data().status !== 'pending') continue;
    let claimed = false;
    await db.runTransaction(async (tx) => {
      const fresh = await tx.get(doc.ref);
      if (fresh.exists && fresh.data().status === 'pending') { tx.update(doc.ref, { status: 'publishing' }); claimed = true; }
    });
    if (!claimed) continue;
    const data = doc.data();
    try {
      const out = await publish(deps, { config: JSON.parse(data.json), channel: data.channel, uid: data.createdBy, note: data.note, kind: 'scheduled' });
      await doc.ref.update({ status: 'done', publishedVersion: out.version });
      results.push({ id: doc.id, version: out.version });
    } catch (e) {
      await doc.ref.update({ status: 'failed', error: String(e.message || e).slice(0, 300) });
      results.push({ id: doc.id, error: e.message });
    }
  }
  return results;
}

/** Operational switches live in Firebase Remote Config. This only edits the template object; index.js publishes it. */
function applyOperational(template, { maintenanceEnabled, maintenanceMessage, minVersionCode }) {
  if (typeof maintenanceEnabled !== 'boolean') throw new AppError('invalid-argument', 'maintenanceEnabled must be true or false.');
  if (typeof maintenanceMessage !== 'string' || maintenanceMessage.length > 200) throw new AppError('invalid-argument', 'maintenanceMessage must be text of at most 200 characters.');
  if (!Number.isInteger(minVersionCode) || minVersionCode < 0 || minVersionCode > 1_000_000_000) throw new AppError('invalid-argument', 'minVersionCode must be a whole number.');
  template.parameters = template.parameters || {};
  template.parameters.maintenance_enabled = { defaultValue: { value: String(maintenanceEnabled) }, valueType: 'BOOLEAN' };
  template.parameters.maintenance_message = { defaultValue: { value: maintenanceMessage }, valueType: 'STRING' };
  template.parameters.min_version_code = { defaultValue: { value: String(minVersionCode) }, valueType: 'NUMBER' };
  return template;
}

async function addTestDevice(deps, { email, uid }) {
  if (typeof email !== 'string' || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) throw new AppError('invalid-argument', 'Enter a valid email.');
  const user = await deps.lookupUserByEmail(email.trim());
  if (!user) throw new AppError('not-found', 'No app account uses that email. The tester must sign up first.');
  await deps.db.collection('uiTestDevices').doc(user.uid).set({ email: user.email || email, addedBy: uid, addedAt: deps.FieldValue.serverTimestamp() });
  return { uid: user.uid, email: user.email || email };
}

async function removeTestDevice(deps, { uid }) {
  if (typeof uid !== 'string' || !uid) throw new AppError('invalid-argument', 'uid is required.');
  await deps.db.collection('uiTestDevices').doc(uid).delete();
  return { ok: true };
}

module.exports = { AppError, assertAdmin, publish, rollback, schedule, cancelSchedule, runDueSchedules, applyOperational, addTestDevice, removeTestDevice, parseConfigInput };
