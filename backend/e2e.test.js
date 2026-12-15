// End-to-end SIMULATION of the whole pipeline with the real backend code:
//   admin edits in the panel (AdminCore) -> Cloud Function logic publishes -> "installed app" receives, validates,
//   caches and applies it. The app side is a faithful port of UiConfigRepository.accept() (validate, keep last good, cache).
// It proves the logic and the data contract. It is NOT a test on a real phone (see ADMIN_PANEL.md for that).
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const core = require('./admin/core.js');
const lib = require('./functions/lib.js');
const { makeDeps } = require('./functions/testing.js');
const { validateUiConfig } = require('./shared/validate.js');
const schema = JSON.parse(fs.readFileSync(path.join(__dirname, 'shared/ui-config.schema.json'), 'utf8'));
const defaults = () => JSON.parse(fs.readFileSync(path.join(__dirname, 'shared/default-ui-config.json'), 'utf8'));

class SimulatedApp {
  constructor() { this.config = defaults(); this.cache = null; this.lastJson = null; this.version = 0; this.log = []; }
  /** Same rules as UiConfigRepository.accept(): ignore duplicates, refuse invalid, otherwise apply and cache. */
  receive(doc) {
    if (!doc || typeof doc.json !== 'string' || doc.json === this.lastJson) return false;
    let parsed;
    try { parsed = JSON.parse(doc.json); } catch (e) { this.log.push('unreadable'); return false; }
    const r = validateUiConfig(schema, parsed);
    if (!r.valid) { this.log.push('refused: ' + r.errors[0]); return false; }
    this.lastJson = doc.json; this.cache = doc.json; this.version = doc.version; this.config = parsed;
    return true;
  }
  accent() { return core.derivePalette(this.config.theme.light, false).primary; }
  restart() { const a = new SimulatedApp(); if (this.cache) { a.config = JSON.parse(this.cache); a.lastJson = this.cache; a.version = this.version; } return a; } // offline start
}
const live = (d, channel) => d.db.data.get(`uiConfig/${channel}`);

test('change the Home accent colour -> preview -> publish -> installed app shows it (no APK update)', async () => {
  const d = makeDeps();
  const app = new SimulatedApp();
  assert.equal(app.accent(), '#1B5FEA');                                   // installed app starts with the built-in blue

  // 1. admin edits in the mobile panel
  const history = new core.History(defaults());
  const draft = core.setPath(history.current, 'theme.light.primary', '#FF5722');
  history.push(draft);
  assert.equal(core.derivePalette(draft.theme.light, false).primary, '#FF5722');      // live preview uses the same value
  assert.equal(validateUiConfig(schema, draft).valid, true);

  // 2. publish to test devices first: production apps must NOT change
  await lib.publish(d, { config: draft, channel: 'test', uid: 'admin1', note: 'orange test' });
  assert.equal(app.receive(live(d, 'production')), false);
  assert.equal(app.accent(), '#1B5FEA');
  const testPhone = new SimulatedApp();
  assert.equal(testPhone.receive(live(d, 'test')), true);                              // registered test phone follows `test`
  assert.equal(testPhone.accent(), '#FF5722');

  // 3. publish to production: the installed app receives it live
  const r = await lib.publish(d, { config: draft, channel: 'production', uid: 'admin1', note: 'orange accent' });
  assert.equal(app.receive(live(d, 'production')), true);
  assert.equal(app.accent(), '#FF5722');
  assert.equal(app.version, r.version);
  assert.equal(app.receive(live(d, 'production')), false);                             // same document again: no re-apply, no flicker
});

test('an invalid or tampered configuration never reaches the UI; the last good one stays', async () => {
  const d = makeDeps();
  const app = new SimulatedApp();
  const good = defaults(); good.theme.light.primary = '#00897B';
  await lib.publish(d, { config: good, channel: 'production', uid: 'a' });
  assert.equal(app.receive(live(d, 'production')), true);
  assert.equal(app.accent(), '#00897B');

  const bad = defaults(); bad.theme.light.primary = 'not-a-colour';
  await assert.rejects(lib.publish(d, { config: bad, channel: 'production', uid: 'a' }));          // blocked server-side
  assert.equal(JSON.parse(live(d, 'production').json).theme.light.primary, '#00897B');
  // even if bad data were written some other way, the app refuses it
  assert.equal(app.receive({ version: 99, json: JSON.stringify(bad) }), false);
  assert.equal(app.receive({ version: 99, json: '{ broken' }), false);
  assert.equal(app.receive({ version: 99, json: JSON.stringify({ ...good, schemaVersion: 2 }) }), false);   // newer schema than this app knows
  assert.equal(app.receive({ version: 99, json: JSON.stringify({ ...good, script: 'alert(1)' }) }), false); // unknown field: no code, no extras
  assert.equal(app.accent(), '#00897B');
  assert.ok(app.log.length >= 4);
});

test('rollback restores the earlier design on installed apps', async () => {
  const d = makeDeps();
  const app = new SimulatedApp();
  const v1 = defaults(); v1.theme.light.primary = '#112233';
  const v2 = defaults(); v2.theme.light.primary = '#AA5500'; v2.home.layout = 'list';
  await lib.publish(d, { config: v1, channel: 'production', uid: 'a' });
  await lib.publish(d, { config: v2, channel: 'production', uid: 'a' });
  app.receive(live(d, 'production'));
  assert.equal(app.config.home.layout, 'list');
  await lib.rollback(d, { version: 1, channel: 'production', uid: 'a' });
  assert.equal(app.receive(live(d, 'production')), true);
  assert.equal(app.accent(), '#112233');
  assert.equal(app.config.home.layout, 'masonry');
  assert.equal(app.version, 3);                                                         // history is append-only
});

test('offline: the app starts from its cached design, then catches up when it reconnects', async () => {
  const d = makeDeps();
  const cfg = defaults(); cfg.theme.light.primary = '#6A1B9A'; cfg.home.title = 'My Notes';
  await lib.publish(d, { config: cfg, channel: 'production', uid: 'a' });
  const online = new SimulatedApp(); online.receive(live(d, 'production'));
  const offline = online.restart();                          // process killed, phone in airplane mode
  assert.equal(offline.accent(), '#6A1B9A');
  assert.equal(offline.config.home.title, 'My Notes');
  const next = defaults(); next.theme.light.primary = '#2E7D32';
  await lib.publish(d, { config: next, channel: 'production', uid: 'a' });                // published while the phone was offline
  assert.equal(offline.accent(), '#6A1B9A');                  // still the cached design
  assert.equal(offline.receive(live(d, 'production')), true); // reconnects: snapshot listener delivers the new doc
  assert.equal(offline.accent(), '#2E7D32');
  assert.equal(new SimulatedApp().accent(), '#1B5FEA');       // a brand-new install with no cache uses the built-in design
});

test('non-admins cannot publish', async () => {
  assert.throws(() => lib.assertAdmin({ token: { admin: false } }), (e) => e.code === 'permission-denied');
});
