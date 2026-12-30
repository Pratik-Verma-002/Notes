'use strict';
// Real Firebase and Redis wiring shared by the functions.
const admin = require('firebase-admin');
const { ApiError } = require('./releases.js');
const { serviceAccount, explainTokenError } = require('./account.js');
const { createCache, redisFromEnv } = require('./cache.js');

let projectId = '';
function firebase() {
  if (!admin.apps.length) {
    const account = serviceAccount();
    try { admin.initializeApp({ credential: admin.credential.cert(account), projectId: account.project_id }); } catch {
      throw new ApiError(500, 'Server setup: the private key in FIREBASE_SERVICE_ACCOUNT is damaged. Paste the key file again and redeploy.');
    }
    projectId = account.project_id;
  }
  return admin;
}

/** Checks the caller's sign-in, with an error message that says what is actually wrong. */
async function verifyIdToken(token) {
  const app = firebase();
  try { return await app.auth().verifyIdToken(token, true); } catch (e) { throw explainTokenError(e, token, projectId || serviceAccount().project_id); }
}

const db = () => firebase().firestore();
const now = () => firebase().firestore.FieldValue.serverTimestamp();
const releases = () => db().collection('releases');

/** What the admin website shows about one account. */
async function describeUser(user, username) {
  const [profile, verified] = await Promise.all([db().collection('profiles').doc(user.uid).get(), db().collection('verified').doc(user.uid).get()]);
  return {
    uid: user.uid, email: user.email || '', username: username || profile.data()?.username || '',
    fullName: profile.data()?.fullName || user.displayName || '', verified: verified.exists, banned: user.disabled,
    isAdmin: user.customClaims?.admin === true, created: user.metadata.creationTime || '', lastSignIn: user.metadata.lastSignInTime || '',
  };
}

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
      try { return await describeUser(await firebase().auth().getUser(uid), d.id); } catch { return null; }
    })).then((list) => list.filter(Boolean));
  },
  async listUsers(pageToken) {
    const page = await firebase().auth().listUsers(30, pageToken || undefined);
    return { users: await Promise.all(page.users.map(describeUser)), nextPageToken: page.pageToken || null };
  },
  async findByEmail(email) {
    try { return [await describeUser(await firebase().auth().getUserByEmail(email))]; }
    catch (e) { if (e.code === 'auth/user-not-found') return []; throw e; }
  },
  async setBanned(uid, banned, by) {
    const auth = firebase().auth();
    let user;
    try { user = await auth.getUser(uid); } catch { throw new ApiError(404, 'User not found.'); }
    if (banned && user.customClaims?.admin === true) throw new ApiError(400, 'An administrator cannot be banned.');
    const ref = db().collection('banned').doc(uid);
    // The `banned` document makes the database rules refuse the account at once; disabling stops new sign-ins.
    if (banned) await ref.set({ at: now(), by });
    await auth.updateUser(uid, { disabled: banned });
    if (banned) await auth.revokeRefreshTokens(uid);
    else await ref.delete();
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
  return { store, cache, verifyIdToken };
}

function uiDeps() {
  const app = firebase();
  return {
    db: app.firestore(), FieldValue: app.firestore.FieldValue, Timestamp: app.firestore.Timestamp, now: () => Date.now(),
    remoteConfig: app.remoteConfig(), verifyIdToken,
    lookupUserByEmail: async (email) => {
      try { return await app.auth().getUserByEmail(email); } catch (e) { if (e.code === 'auth/user-not-found') return null; throw e; }
    },
  };
}

module.exports = { deps, uiDeps };
