const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { pathToFileURL } = require('node:url');
globalThis.AdminCore = require('./core.js');
const defaults = () => JSON.parse(fs.readFileSync(path.join(__dirname, 'default-ui-config.json'), 'utf8'));

// preview.js is a browser ES module: load a copy as .mjs and give it a minimal fake DOM host.
async function loadPreview() {
  const tmp = path.join(os.tmpdir(), `preview-${process.pid}.mjs`);
  fs.copyFileSync(path.join(__dirname, 'preview.js'), tmp);
  return import(pathToFileURL(tmp).href);
}
function fakeHost() {
  const inner = { style: {} }; const scale = { style: {}, firstElementChild: inner };
  return { classList: { add() {} }, clientWidth: 300, innerHTML: '', firstElementChild: scale, scale, inner };
}

test('the preview is drawn from the config: accent, title, tabs, visibility, layout', async () => {
  const { renderPreview } = await loadPreview();
  const cfg = defaults();
  cfg.theme.light.primary = '#FF5722';
  cfg.home.title = 'My <Notes>';
  cfg.home.showFab = false; cfg.home.showSearch = false; cfg.home.layout = 'list'; cfg.home.cardStyle = 'outlined';
  cfg.navigation.tabs[1].label = 'Boxes'; cfg.navigation.tabs[3].visible = false;
  const host = fakeHost();
  renderPreview(host, cfg, { screen: 'home', dark: false, device: 'small' });
  const html = host.innerHTML;
  assert.match(html, /--primary:#FF5722/);
  assert.match(html, /My &lt;Notes&gt;/);              // text is escaped
  assert.doesNotMatch(html, /pv-fab/);                  // FAB hidden
  assert.doesNotMatch(html, /pv-search/);               // search hidden
  assert.match(html, /pv-grid list/);
  assert.match(html, /pv-card outlined/);
  assert.match(html, /Boxes/);
  assert.doesNotMatch(html, />More</);                  // hidden tab not drawn
  assert.match(html, /width:360px;height:640px/);       // device size
});

test('dark theme, drawer visibility, flags and banners are reflected', async () => {
  const { renderPreview } = await loadPreview();
  const cfg = defaults();
  cfg.theme.dark.primary = '#00E5FF';
  cfg.visibility.drawerHelp = false; cfg.flags.privateSpace = false;
  cfg.banners = [{ id: 'x', message: 'Maintenance tonight', style: 'warning', dismissible: true }];
  const host = fakeHost();
  renderPreview(host, cfg, { screen: 'drawer', dark: true });
  assert.match(host.innerHTML, /--primary:#00E5FF/);
  assert.doesNotMatch(host.innerHTML, /Help &amp; Support|Help & Support/);
  assert.doesNotMatch(host.innerHTML, /Fingerprint/);
  const home = fakeHost();
  renderPreview(home, cfg, { screen: 'home' });
  assert.match(home.innerHTML, /Maintenance tonight/);
});

test('every font choice keeps the phone style attribute intact (colours and corners are not lost)', async () => {
  const { renderPreview } = await loadPreview();
  for (const family of ['default', 'serif', 'monospace', 'cursive']) {
    const cfg = defaults();
    cfg.typography.fontFamily = family;
    const host = fakeHost();
    renderPreview(host, cfg, {});
    const style = host.innerHTML.match(/class="pv-phone[^"]*" style="([^"]*)"/)[1];
    assert.match(style, /--primary:/);
    assert.match(style, /--r:/);
  }
});
