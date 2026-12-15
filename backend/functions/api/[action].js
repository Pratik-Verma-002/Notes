'use strict';

const admin = require('firebase-admin');
const lib = require('../lib.js');
const { validateUiConfig } = require('../validate.js');
const schema = require('../ui-config.schema.json');

const ADMIN_ORIGIN = 'https://cwp-notes-admin.vercel.app';

function getAdmin() {
  if (admin.apps.length) return admin.app();

  const raw = process.env.FIREBASE_SERVICE_ACCOUNT_JSON;
  if (!raw) throw new Error('Firebase service account is not configured.');

  const serviceAccount = JSON.parse(raw);

  return admin.initializeApp({
    credential: admin.credential.cert(serviceAccount),
    projectId: serviceAccount.project_id,
  });
}

function send(res, status, body) {
  return res.status(status).json(body);
}

function getStatus(code) {
  return ({
    'invalid-argument': 400,
    unauthenticated: 401,
    'permission-denied': 403,
    'not-found': 404,
    'failed-precondition': 409,
  })[code] || 500;
}

module.exports = async function handler(req, res) {
  const origin = req.headers.origin;

  res.setHeader('Vary', 'Origin');

  if (origin !== ADMIN_ORIGIN) {
    return send(res, 403, { error: 'Origin not allowed.' });
  }

  res.setHeader('Access-Control-Allow-Origin', ADMIN_ORIGIN);
  res.setHeader('Access-Control-Allow-Methods', 'POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type');

  if (req.method === 'OPTIONS') {
    return res.status(204).end();
  }

  if (req.method !== 'POST') {
    return send(res, 405, { error: 'Method not allowed.' });
  }

  try {
    const app = getAdmin();
    const action = req.query.action;

    const allowedActions = [
      'validateUiConfig',
      'publishUiConfig',
      'rollbackUiConfig',
      'scheduleUiConfig',
      'cancelUiSchedule',
      'setOperationalFlags',
      'addTestDevice',
      'removeTestDevice',
    ];

    if (typeof action !== 'string' || !allowedActions.includes(action)) {
      return send(res, 404, { error: 'Unknown API endpoint.' });
    }

    const authorization = req.headers.authorization || '';
    const match = authorization.match(/^Bearer (.+)$/i);

    if (!match) {
      return send(res, 401, { error: 'Sign in first.' });
    }

    const decoded = await admin.auth(app).verifyIdToken(match[1]);

    lib.assertAdmin({ token: decoded });

    const data = typeof req.body === 'string'
      ? JSON.parse(req.body || '{}')
      : (req.body || {});

    if (!data || typeof data !== 'object' || Array.isArray(data)) {
      return send(res, 400, { error: 'Request body must be an object.' });
    }

    const db = admin.firestore(app);
    const FieldValue = admin.firestore.FieldValue;
    const Timestamp = admin.firestore.Timestamp;

    const deps = {
      db,
      FieldValue,
      Timestamp,
      now: () => Date.now(),
      lookupUserByEmail: async (email) => {
        try {
          return await admin.auth(app).getUserByEmail(email);
        } catch (e) {
          if (e.code === 'auth/user-not-found') return null;
          throw e;
        }
      },
    };

    let result;

    switch (action) {
      case 'validateUiConfig':
        result = validateUiConfig(schema, data.config);
        break;

      case 'publishUiConfig':
        result = await lib.publish(deps, {
          config: data.config,
          channel: data.channel,
          uid: decoded.uid,
          note: data.note,
        });
        break;

      case 'rollbackUiConfig':
        result = await lib.rollback(deps, {
          version: data.version,
          channel: data.channel,
          uid: decoded.uid,
        });
        break;

      case 'scheduleUiConfig':
        result = await lib.schedule(deps, {
          config: data.config,
          channel: data.channel,
          runAtMs: data.runAtMs,
          uid: decoded.uid,
          note: data.note,
        });
        break;

      case 'cancelUiSchedule':
        result = await lib.cancelSchedule(deps, { id: data.id });
        break;

      case 'setOperationalFlags': {
        const rc = admin.remoteConfig(app);
        const template = lib.applyOperational(
          await rc.getTemplate(),
          data
        );

        await rc.validateTemplate(template);
        await rc.publishTemplate(template);

        await db.collection('uiMeta').doc('operational').set({
          maintenanceEnabled: data.maintenanceEnabled,
          maintenanceMessage: data.maintenanceMessage,
          minVersionCode: data.minVersionCode,
          updatedAt: FieldValue.serverTimestamp(),
        });

        result = { ok: true };
        break;
      }

      case 'addTestDevice':
        result = await lib.addTestDevice(deps, {
          email: data.email,
          uid: decoded.uid,
        });
        break;

      case 'removeTestDevice':
        result = await lib.removeTestDevice(deps, {
          uid: data.uid,
        });
        break;
    }

    return send(res, 200, { data: result });

  } catch (error) {
    if (error instanceof lib.AppError) {
      return send(res, getStatus(error.code), {
        error: error.message,
        code: error.code,
      });
    }

    if (error.code === 'auth/id-token-expired' ||
        error.code === 'auth/argument-error' ||
        error.code === 'auth/invalid-id-token') {
      return send(res, 401, { error: 'Your session has expired. Please sign in again.' });
    }

    console.error('Admin API error:', error);
    return send(res, 500, { error: 'Something went wrong. Please try again.' });
  }
};
