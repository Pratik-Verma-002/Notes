'use strict';
const lib = require('./ui.js');
const { ApiError } = require('./releases.js');
const { validateUiConfig } = require('./ui-validate.js');
const schema = require('./ui-config.schema.json');

const STATUS = { 'invalid-argument': 400, unauthenticated: 401, 'permission-denied': 403, 'not-found': 404, 'failed-precondition': 409 };

const ACTIONS = {
  validateUiConfig: (d) => validateUiConfig(schema, d.config),
  publishUiConfig: (d, x, uid) => lib.publish(x, { config: d.config, channel: d.channel, uid, note: d.note }),
  rollbackUiConfig: (d, x, uid) => lib.rollback(x, { version: d.version, channel: d.channel, uid }),
  scheduleUiConfig: (d, x, uid) => lib.schedule(x, { config: d.config, channel: d.channel, runAtMs: d.runAtMs, uid, note: d.note }),
  cancelUiSchedule: (d, x) => lib.cancelSchedule(x, { id: d.id }),
  addTestDevice: (d, x, uid) => lib.addTestDevice(x, { email: d.email, uid }),
  removeTestDevice: (d, x) => lib.removeTestDevice(x, { uid: d.uid }),
  setOperationalFlags: async (d, x) => {
    const template = lib.applyOperational(await x.remoteConfig.getTemplate(), d);
    await x.remoteConfig.validateTemplate(template);
    await x.remoteConfig.publishTemplate(template);
    await x.db.collection('uiMeta').doc('operational').set({
      maintenanceEnabled: d.maintenanceEnabled, maintenanceMessage: d.maintenanceMessage, minVersionCode: d.minVersionCode,
      updatedAt: x.FieldValue.serverTimestamp(),
    });
    return { ok: true };
  },
};

async function handleUi({ method, action, headers, body }, deps) {
  const log = deps.log || console;
  try {
    if (method !== 'POST') return { status: 405, json: { error: 'Use POST.' } };
    if (typeof action !== 'string' || !Object.hasOwn(ACTIONS, action)) return { status: 404, json: { error: 'Unknown API endpoint.' } };
    const auth = String((headers && headers.authorization) || '');
    if (!auth.startsWith('Bearer ')) return { status: 401, json: { error: 'Sign in first.' } };
    let user;
    try { user = await deps.verifyIdToken(auth.slice(7).trim()); } catch (e) {
      if (e instanceof ApiError) return { status: e.status, json: { error: e.message } };
      return { status: 401, json: { error: 'Your sign-in expired. Sign in again.' } };
    }
    if (user.admin !== true) return { status: 403, json: { error: 'This account is not an administrator.' } };
    const data = typeof body === 'string' ? JSON.parse(body || '{}') : body || {};
    return { status: 200, json: { data: await ACTIONS[action](data, deps, user.uid) } };
  } catch (e) {
    if (e instanceof lib.AppError) return { status: STATUS[e.code] || 500, json: { error: e.message, code: e.code } };
    log.error(e);
    return { status: 500, json: { error: 'Something went wrong on the server.' } };
  }
}

module.exports = { handleUi };
