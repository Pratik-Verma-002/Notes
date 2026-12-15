const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { validateUiConfig } = require('./validate.js');

const schema = JSON.parse(fs.readFileSync(path.join(__dirname, 'ui-config.schema.json'), 'utf8'));
const defaults = () => JSON.parse(fs.readFileSync(path.join(__dirname, 'default-ui-config.json'), 'utf8'));
const errorsOf = (mutate) => { const c = defaults(); mutate(c); return validateUiConfig(schema, c).errors; };

test('default configuration is valid', () => {
  const r = validateUiConfig(schema, defaults());
  assert.deepEqual(r.errors, []);
  assert.equal(r.valid, true);
});

test('a changed accent colour is valid; a malformed one is rejected', () => {
  assert.deepEqual(errorsOf((c) => { c.theme.light.primary = '#FF5722'; }), []);
  assert.ok(errorsOf((c) => { c.theme.light.primary = 'red'; }).some((e) => e.includes('theme.light.primary')));
  assert.ok(errorsOf((c) => { c.theme.light.primary = '#12345'; }).length > 0);
});

test('numbers must stay inside their ranges', () => {
  assert.ok(errorsOf((c) => { c.typography.fontScale = 3; }).length > 0);
  assert.ok(errorsOf((c) => { c.shapes.cornerScale = -1; }).length > 0);
  assert.ok(errorsOf((c) => { c.shapes.cardElevation = 2.5; }).length > 0);
  assert.ok(errorsOf((c) => { c.animations.speed = 0; }).length > 0);
  assert.deepEqual(errorsOf((c) => { c.shapes.cornerScale = 1.6; c.spacing.scale = 1.2; }), []);
});

test('unknown properties and wrong types are rejected', () => {
  assert.ok(errorsOf((c) => { c.script = 'alert(1)'; }).some((e) => e.includes('unknown property')));
  assert.ok(errorsOf((c) => { c.home.showFab = 'yes'; }).length > 0);
  assert.ok(errorsOf((c) => { delete c.home; }).some((e) => e.includes('home: required')));
  assert.ok(errorsOf((c) => { c.schemaVersion = 2; }).length > 0);
});

test('navigation rules: Home is mandatory, no duplicates, icons must fit the tab', () => {
  assert.ok(errorsOf((c) => { c.navigation.tabs[0].visible = false; }).some((e) => e.includes('Home tab cannot be hidden')));
  assert.ok(errorsOf((c) => { c.navigation.tabs = c.navigation.tabs.slice(1); }).some((e) => e.includes('Home tab is required')));
  assert.ok(errorsOf((c) => { c.navigation.tabs[1].id = 'home'; }).some((e) => e.includes('only once')));
  assert.ok(errorsOf((c) => { c.navigation.tabs[1].icon = 'star'; }).some((e) => e.includes('not available')));
  assert.deepEqual(errorsOf((c) => { c.navigation.tabs.reverse(); c.navigation.tabs[0].visible = false; }), []); // reordered, "More" hidden: fine
  assert.deepEqual(errorsOf((c) => { const t = c.navigation.tabs; [t[1], t[2]] = [t[2], t[1]]; t[3].visible = false; }), []);
});

test('banners: https links only, limits, unique ids, valid time window', () => {
  const banner = { id: 'welcome', message: 'Hello', style: 'info', dismissible: true };
  assert.deepEqual(errorsOf((c) => { c.banners = [banner]; }), []);
  assert.ok(errorsOf((c) => { c.banners = [{ ...banner, actionLabel: 'Open', actionUrl: 'javascript:alert(1)' }]; }).length > 0);
  assert.ok(errorsOf((c) => { c.banners = [{ ...banner, actionLabel: 'Open', actionUrl: 'http://example.com' }]; }).length > 0);
  assert.deepEqual(errorsOf((c) => { c.banners = [{ ...banner, actionLabel: 'Open', actionUrl: 'https://example.com/x' }]; }), []);
  assert.ok(errorsOf((c) => { c.banners = [banner, banner]; }).some((e) => e.includes('unique')));
  assert.ok(errorsOf((c) => { c.banners = [banner, { ...banner, id: 'b' }, { ...banner, id: 'c' }, { ...banner, id: 'd' }]; }).length > 0);
  assert.ok(errorsOf((c) => { c.banners = [{ ...banner, startAt: '2026-12-10T10:00:00Z', endAt: '2026-12-09T10:00:00Z' }]; }).some((e) => e.includes('after startAt')));
});

test('text fields are length limited', () => {
  assert.ok(errorsOf((c) => { c.home.title = 'x'.repeat(25); }).length > 0);
  assert.ok(errorsOf((c) => { c.home.title = ''; }).length > 0);
  assert.ok(errorsOf((c) => { c.splash.durationMs = 10; }).length > 0);
});
