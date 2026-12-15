'use strict';
const admin = require('firebase-admin');
const { setGlobalOptions } = require('firebase-functions/v2');
const { onCall, HttpsError } = require('firebase-functions/v2/https');
const { onSchedule } = require('firebase-functions/v2/scheduler');
const lib = require('./lib.js');
const { validateUiConfig } = require('./validate.js');
const schema = require('./ui-config.schema.json');

admin.initializeApp();
setGlobalOptions({ region: 'us-central1', maxInstances: 5 });

const deps = () => ({
  db: admin.firestore(),
  FieldValue: admin.firestore.FieldValue,
  Timestamp: admin.firestore.Timestamp,
  now: () => Date.now(),
  lookupUserByEmail: async (email) => {
    try { return await admin.auth().getUserByEmail(email); } catch (e) { return null; }
  },
});

// Every callable: administrator check first, then the pure logic. Only AppError details reach the client.
function guarded(handler) {
  return onCall(async (request) => {
    try {
      lib.assertAdmin(request.auth);
      return await handler(request.data || {}, request.auth.uid);
    } catch (e) {
      if (e instanceof lib.AppError) throw new HttpsError(e.code, e.message);
      console.error(e);
      throw new HttpsError('internal', 'Something went wrong.');
    }
  });
}

exports.validateUiConfig = guarded(async ({ config }) => validateUiConfig(schema, config));

exports.publishUiConfig = guarded(async ({ config, channel, note }, uid) =>
  lib.publish(deps(), { config, channel, uid, note }));

exports.rollbackUiConfig = guarded(async ({ version, channel }, uid) =>
  lib.rollback(deps(), { version, channel, uid }));

exports.scheduleUiConfig = guarded(async ({ config, channel, runAtMs, note }, uid) =>
  lib.schedule(deps(), { config, channel, runAtMs, uid, note }));

exports.cancelUiSchedule = guarded(async ({ id }) => lib.cancelSchedule(deps(), { id }));

exports.setOperationalFlags = guarded(async (data) => {
  const rc = admin.remoteConfig();
  const template = lib.applyOperational(await rc.getTemplate(), data);
  await rc.validateTemplate(template);
  await rc.publishTemplate(template);
  await admin.firestore().collection('uiMeta').doc('operational').set({
    maintenanceEnabled: data.maintenanceEnabled, maintenanceMessage: data.maintenanceMessage,
    minVersionCode: data.minVersionCode, updatedAt: admin.firestore.FieldValue.serverTimestamp(),
  });
  return { ok: true };
});

exports.addTestDevice = guarded(async ({ email }, uid) => lib.addTestDevice(deps(), { email, uid }));
exports.removeTestDevice = guarded(async ({ uid }) => lib.removeTestDevice(deps(), { uid }));

// Runs every minute (Cloud Scheduler). Publishes scheduled configurations that are due.
exports.runScheduledPublishes = onSchedule('every 1 minutes', async () => {
  const results = await lib.runDueSchedules(deps());
  if (results.length) console.log('scheduled publishes', JSON.stringify(results));
});
