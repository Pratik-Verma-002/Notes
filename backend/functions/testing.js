'use strict';
// In-memory stand-ins for Firestore, used by the tests.
// ---- minimal in-memory Firestore (just what lib.js uses) ----
class FakeDb {
  constructor() { this.data = new Map(); this.seq = 0; }
  collection(name) {
    const db = this;
    return {
      doc: (id) => db._ref(name, id || `auto${++db.seq}`),
      where: (field, op, value) => ({
        limit: () => ({
          get: async () => {
            const docs = [...db.data.entries()].filter(([k, v]) => k.startsWith(name + '/') && op === '<=' && v[field] <= value)
              .map(([k]) => db._ref(name, k.split('/')[1]));
            return { docs: docs.map((r) => ({ id: r.id, ref: r, data: () => db.data.get(r.path) })) };
          },
        }),
      }),
    };
  }
  _ref(col, id) {
    const db = this; const path = `${col}/${id}`;
    const snap = () => ({ exists: db.data.has(path), data: () => db.data.get(path), id });
    return {
      id, path,
      get: async () => snap(),
      set: async (v) => { db.data.set(path, structuredClone(v)); },
      update: async (v) => { db.data.set(path, { ...db.data.get(path), ...v }); },
      delete: async () => { db.data.delete(path); },
    };
  }
  async runTransaction(fn) {
    const writes = [];
    const tx = {
      get: async (ref) => ref.get(),
      set: (ref, v) => writes.push(() => ref.set(v)),
      update: (ref, v) => writes.push(() => ref.update(v)),
    };
    const out = await fn(tx);
    for (const w of writes) await w();
    return out;
  }
}
const makeDeps = (now = 1_000_000) => {
  const db = new FakeDb();
  return {
    db, now: () => now,
    FieldValue: { serverTimestamp: () => 'SERVER_TS' },
    Timestamp: { fromMillis: (ms) => ms },
    lookupUserByEmail: async (e) => (e === 'tester@example.com' ? { uid: 'u-test', email: e } : null),
  };
};

module.exports = { FakeDb, makeDeps };
