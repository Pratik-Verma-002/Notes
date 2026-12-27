'use strict';
// Real Firebase and Redis wiring shared by the functions.
const admin = require('firebase-admin');
const { ApiError } = require('./releases.js');
const { createCache, redisFromEnv } = require('./cache.js');

function firebase() {
  if (!admin.apps.length) {
    admin.initializeApp({ credential: admin.credential.cert(JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT)) });
  }
  return admin;
}

const db = () => firebase().firestore();
const now = () => firebase().firestore.FieldValue.serverTimestamp();
const releases = () => db().collection('releases');

const store = {
  async listReleases() {
    const snap = await releases().orderBy('versionCode', 'desc').limit(100).get();
    return snap.docs.map((d) => {
      const r = d.data();
      return { ...r, id: d.id, createdAt: r.createdAt?.toMillis() || 0, updatedAt: r.updatedAt?.toMillis() || 0 };
    });
  },
  async saveRelease(id, release, by) {
    const ref = id ? releases().doc(id) : releases().doc();
    if (id && !(await ref.get()).exists) throw new ApiError(404, 'Release not found.');
    await ref.set({ ...release, updatedAt: now(), updatedBy: by, ...(id ? {} : { createdAt: now() }) }, { merge: true });
    return ref.id;
  },
  async setEnabled(id, enabled, by) {
    const ref = releases().doc(id);
    if (!(await ref.get()).exists) throw new ApiError(404, 'Release not found.');
    await ref.update({ enabled, updatedAt: now(), updatedBy: by });
  },
  async removeRelease(id) { await releases().doc(id).delete(); },
  async searchUsers(prefix, limit) {
    const field = firebase().firestore.FieldPath.documentId();
    const names = await db().collection('usernames').orderBy(field).startAt(prefix).endAt(`${prefix}\uf8ff`).limit(limit).get();
    return Promise.all(names.docs.map(async (d) => {
      const uid = d.data().uid;
      const [profile, verified] = await Promise.all([db().collection('profiles').doc(uid).get(), db().collection('verified').doc(uid).get()]);
      return { uid, username: d.id, fullName: profile.data()?.fullName || '', verified: verified.exists };
    }));
  },
  async setVerified(uid, verified, by) {
    const ref = db().collection('verified').doc(uid);
    if (!verified) return ref.delete();
    if (!(await db().collection('profiles').doc(uid).get()).exists) throw new ApiError(404, 'User not found.');
    return ref.set({ at: now(), by });
  },
};

let cache;
function deps() {
  cache ||= createCache(redisFromEnv());
  return { store, cache, verifyIdToken: (t) => firebase().auth().verifyIdToken(t, true) };
}

module.exports = { deps };
