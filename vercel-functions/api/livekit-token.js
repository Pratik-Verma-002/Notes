'use strict';
// Vercel serverless function:  https://notes-functions.vercel.app/api/livekit-token
// Environment variables (Vercel > Project > Settings > Environment Variables):
//   FIREBASE_SERVICE_ACCOUNT   the whole service-account JSON (Firebase console > Project settings > Service accounts)
//   LIVEKIT_URL                wss://<your-project>.livekit.cloud
//   LIVEKIT_API_KEY, LIVEKIT_API_SECRET
const admin = require('firebase-admin');
const { AccessToken } = require('livekit-server-sdk');
const { handle } = require('../lib/handler.js');

function firebase() {
  if (!admin.apps.length) {
    admin.initializeApp({ credential: admin.credential.cert(JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT)) });
  }
  return admin;
}

const deps = {
  verifyIdToken: (t) => firebase().auth().verifyIdToken(t),
  getCall: async (id) => {
    const snap = await firebase().firestore().collection('calls').doc(id).get();
    return snap.exists ? snap.data() : null;
  },
  mintToken: async (uid, room) => {
    const at = new AccessToken(process.env.LIVEKIT_API_KEY, process.env.LIVEKIT_API_SECRET, { identity: uid, ttl: '15m' });
    at.addGrant({ roomJoin: true, room, canPublish: true, canSubscribe: true });
    return { token: await at.toJwt(), url: String(process.env.LIVEKIT_URL || '').trim() };
  },
};

module.exports = async (req, res) => {
  res.setHeader('Cache-Control', 'no-store');
  const r = await handle({ method: req.method, headers: req.headers, body: req.body }, deps);
  res.status(r.status).json(r.json);
};
