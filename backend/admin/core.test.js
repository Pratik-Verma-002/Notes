const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const core = require('./core.js');
const { validateUiConfig } = require('./validate.js');
const schema = JSON.parse(fs.readFileSync(path.join(__dirname, 'ui-config.schema.json'), 'utf8'));
const defaults = () => JSON.parse(fs.readFileSync(path.join(__dirname, 'default-ui-config.json'), 'utf8'));

test('setPath changes only the addressed value and never mutates the input', () => {
  const a = defaults();
  const b = core.setPath(a, 'theme.light.primary', '#FF5722');
  assert.equal(b.theme.light.primary, '#FF5722');
  assert.equal(a.theme.light.primary, '#1B5FEA');
  const c = core.setPath(b, 'navigation.tabs.1.label', 'Boxes');
  assert.equal(c.navigation.tabs[1].label, 'Boxes');
  assert.equal(core.getPath(c, 'theme.light.primary'), '#FF5722');
});

test('every edit the editor can make keeps a valid config valid', () => {
  let cfg = defaults();
  cfg = core.setPath(cfg, 'theme.light.primary', '#FF5722');
  cfg = core.setPath(cfg, 'home.layout', 'list');
  cfg = core.setPath(cfg, 'shapes.cornerScale', 1.6);
  cfg = core.setPath(cfg, 'navigation.tabs', core.moveItem(cfg.navigation.tabs, 3, 1));
  assert.deepEqual(validateUiConfig(schema, cfg).errors, []);
});

test('schemaFor exposes ranges and options used to build the controls', () => {
  assert.equal(core.schemaFor(schema, 'typography.fontScale').maximum, 1.3);
  assert.deepEqual(core.schemaFor(schema, 'home.layout').enum, ['masonry', 'list', 'compact']);
  assert.equal(core.schemaFor(schema, 'theme.light.primary').pattern, '^#[0-9A-Fa-f]{6}$');
  assert.equal(core.schemaFor(schema, 'navigation.tabs.0.label').maxLength, 12);
  assert.equal(core.schemaFor(schema, 'nope.nothing'), null);
});

test('undo and redo walk through snapshots; a new edit clears the redo branch', () => {
  const h = new core.History(defaults());
  const a = core.setPath(h.current, 'home.title', 'One');
  const b = core.setPath(a, 'home.title', 'Two');
  assert.equal(h.push(a), true);
  assert.equal(h.push(b), true);
  assert.equal(h.push(b), false);                 // unchanged: nothing recorded
  assert.equal(h.undo().home.title, 'One');
  assert.equal(h.undo().home.title, 'Notes');
  assert.equal(h.canUndo, false);
  assert.equal(h.redo().home.title, 'One');
  h.push(core.setPath(h.current, 'home.title', 'Three'));
  assert.equal(h.canRedo, false);
  assert.equal(h.current.home.title, 'Three');
});

test('history is capped', () => {
  const h = new core.History(defaults(), 5);
  for (let i = 0; i < 20; i++) h.push(core.setPath(h.current, 'home.title', 'T' + i));
  assert.equal(h.stack.length, 5);
  assert.equal(h.current.home.title, 'T19');
});

test('moveItem reorders without losing items and ignores out-of-range moves', () => {
  assert.deepEqual(core.moveItem([1, 2, 3, 4], 0, 2), [2, 3, 1, 4]);
  assert.deepEqual(core.moveItem([1, 2, 3], 0, 9), [1, 2, 3]);
  assert.deepEqual(core.moveItem([1, 2, 3], 2, -1), [1, 2, 3]);
});

test('palette derivation matches the app: contrast colour and tinted container', () => {
  const light = core.derivePalette(defaults().theme.light, false);
  assert.equal(light.onPrimary, '#FFFFFF');
  assert.equal(core.derivePalette({ ...defaults().theme.light, primary: '#FFEB3B' }, false).onPrimary, '#0B1235');
  assert.equal(core.mix('#000000', '#FFFFFF', 0.5), '#808080');
  assert.notEqual(light.primaryContainer, light.background);
});

test('banners respect their time window; hidden tabs are skipped', () => {
  const cfg = defaults();
  cfg.banners = [
    { id: 'a', message: 'now', style: 'info', dismissible: true },
    { id: 'b', message: 'future', style: 'info', dismissible: true, startAt: '2030-01-01T00:00:00Z' },
    { id: 'c', message: 'expired', style: 'info', dismissible: true, endAt: '2020-01-01T00:00:00Z' },
  ];
  assert.deepEqual(core.activeBanners(cfg, Date.parse('2026-12-01T00:00:00Z')).map((b) => b.id), ['a']);
  cfg.navigation.tabs[3].visible = false;
  assert.equal(core.visibleTabs(cfg).length, 3);
});
