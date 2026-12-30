// Admin Experience Manager. Talks to the real Firebase project: Firebase Authentication (administrator sign-in),
// Firestore (drafts, history, live status) and Cloud Functions (validation and publishing). Nothing here can publish
// by itself: every publish goes through a Cloud Function that re-checks the `admin` claim and re-validates the config.
import { initializeApp } from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-app.js';
import { getAuth, onAuthStateChanged, signInWithEmailAndPassword, signOut, getIdTokenResult } from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-auth.js';
import { getFirestore, doc, getDoc, setDoc, collection, query, orderBy, limit, getDocs, serverTimestamp } from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-firestore.js';
import { firebaseConfig } from './firebase-config.js';
import { renderPreview, DEVICES } from './preview.js';
import { callApi } from './api.js';

const Core = globalThis.AdminCore;
const Validator = globalThis.UiConfigValidator;
const $ = (sel, root = document) => root.querySelector(sel);

const fbApp = initializeApp(firebaseConfig);
const auth = getAuth(fbApp);
const db = getFirestore(fbApp);

const callFn = (name, data) => callApi(auth, name, data);

// ---------------------------------------------------------------- tiny DOM helper (no innerHTML with data) ----
function h(tag, attrs = {}, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === false || v == null) continue;
    if (k === 'class') e.className = v;
    else if (k === 'text') e.textContent = v;
    else if (k.startsWith('on') && typeof v === 'function') e.addEventListener(k.slice(2), v);
    else e.setAttribute(k, v === true ? '' : v);
  }
  for (const kid of kids.flat()) if (kid != null && kid !== false) e.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
  return e;
}

// ---------------------------------------------------------------- state ----
const state = {
  user: null, schema: null, defaults: null, config: null, history: null,
  tab: 'design', screenKey: 'home', previewScreen: 'home', device: 'medium', dark: false,
  loadedFrom: '', savedAt: null, dirty: false, live: { production: null, test: null },
};
let historyTimer = null, draftTimer = null;

// ---------------------------------------------------------------- feedback ----
let toastTimer = null;
function toast(message, kind = '') {
  const t = $('#toast');
  t.textContent = message;
  t.className = kind;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => t.classList.add('hidden'), kind === 'err' ? 7000 : 3500);
}
const errText = (e) => (e && e.message ? String(e.message).replace(/^.*?:\s*/, '') : 'Something went wrong');

function askConfirm(title, text, okLabel = 'Confirm', danger = false) {
  return new Promise((resolve) => {
    const d = $('#confirm');
    d.replaceChildren(
      h('h3', { text: title }), h('p', { text }),
      h('div', { class: 'actions' },
        h('button', { class: 'btn', type: 'button', text: 'Cancel', onclick: () => d.close('no') }),
        h('button', { class: `btn ${danger ? 'danger' : 'primary'}`, type: 'button', text: okLabel, onclick: () => d.close('yes') })),
    );
    d.addEventListener('close', () => resolve(d.returnValue === 'yes'), { once: true });
    d.showModal();
  });
}

// ---------------------------------------------------------------- editor model: edits, undo/redo, draft ----
function validateLocal() { return Validator.validateUiConfig(state.schema, state.config); }

function updateChips() {
  const v = validateLocal();
  const valid = $('#chip-valid');
  valid.textContent = v.valid ? 'Valid' : `${v.errors.length} problem${v.errors.length === 1 ? '' : 's'}`;
  valid.className = 'chip ' + (v.valid ? 'ok' : 'warn');
  const s = $('#chip-state');
  s.textContent = state.dirty ? 'Unsaved draft' : state.savedAt ? `Draft saved ${state.savedAt.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}` : state.loadedFrom;
  s.className = 'chip ' + (state.dirty ? 'warn' : 'ok');
  $('#undo').disabled = !state.history.canUndo;
  $('#redo').disabled = !state.history.canRedo;
}

function flushHistory() {
  if (historyTimer) { clearTimeout(historyTimer); historyTimer = null; state.history.push(state.config); }
}

/** Applies a change: the preview updates immediately; history and the draft save follow shortly after. */
function setConfig(next, { rebuildControls = false } = {}) {
  state.config = next;
  state.dirty = true;
  clearTimeout(historyTimer);
  historyTimer = setTimeout(() => { historyTimer = null; state.history.push(state.config); updateChips(); }, 400);
  clearTimeout(draftTimer);
  draftTimer = setTimeout(saveDraft, 1500);
  if (rebuildControls) buildControls();
  renderPreviews();
  updateChips();
  try { localStorage.setItem('uiDraft:' + state.user.uid, JSON.stringify(state.config)); } catch (e) { /* storage full or blocked */ }
}
const edit = (path, value) => setConfig(Core.setPath(state.config, path, value));

function undo() { flushHistory(); state.config = state.history.undo(); afterHistoryMove(); }
function redo() { flushHistory(); state.config = state.history.redo(); afterHistoryMove(); }
function afterHistoryMove() { state.dirty = true; clearTimeout(draftTimer); draftTimer = setTimeout(saveDraft, 1500); buildControls(); renderPreviews(); updateChips(); }

async function saveDraft() {
  clearTimeout(draftTimer);
  try {
    await setDoc(doc(db, 'uiDrafts', state.user.uid), { json: JSON.stringify(state.config), updatedAt: serverTimestamp() });
    state.dirty = false; state.savedAt = new Date();
    updateChips();
    return true;
  } catch (e) { toast('Draft not saved: ' + errText(e), 'err'); return false; }
}

function loadConfig(cfg, label) {
  state.config = cfg; state.loadedFrom = label; state.dirty = false; state.savedAt = null;
  state.history = new Core.History(cfg);
  buildControls(); renderPreviews(); updateChips();
}

// ---------------------------------------------------------------- controls ----
const LABELS = {
  'home.layout': { masonry: 'Masonry (2 columns)', list: 'List (1 column)', compact: 'Compact (2 tight columns)' },
  'home.cardStyle': { elevated: 'Elevated (shadow)', outlined: 'Outlined', flat: 'Flat' },
  'navigation.style': { glass: 'Liquid glass', solid: 'Solid' },
  'typography.fontFamily': { default: 'Default', serif: 'Serif', monospace: 'Monospace', cursive: 'Handwriting' },
};
const COLOR_NAMES = { primary: 'Accent / primary', secondary: 'Secondary (yellow)', background: 'Background', surface: 'Cards & dialogs', surfaceVariant: 'Soft fills (search, chips)', onBackground: 'Main text', onSurfaceVariant: 'Secondary text', error: 'Error / delete' };
const pal = (mode) => Object.keys(COLOR_NAMES).map((k) => ({ type: 'color', path: `theme.${mode}.${k}`, label: COLOR_NAMES[k] }));
const tg = (path, label, note) => ({ type: 'toggle', path, label, note });

const SCREENS = {
  home: { label: 'Home screen', preview: 'home', groups: [
    { title: 'Content', controls: [{ type: 'text', path: 'home.title', label: 'Title' }, tg('home.showLogo', 'Show logo (opens menu)'), tg('home.showSearch', 'Search bar'), { type: 'text', path: 'home.searchPlaceholder', label: 'Search placeholder' }, tg('home.showFolderChips', 'Folder chips'), tg('home.showFab', 'Add-note button')] },
    { title: 'Layout', controls: [{ type: 'select', path: 'home.layout', label: 'Layout preset' }, { type: 'select', path: 'home.cardStyle', label: 'Card style' }] },
    { title: 'Accent colour', controls: [{ type: 'color', path: 'theme.light.primary', label: 'Accent (light theme)' }, { type: 'color', path: 'theme.dark.primary', label: 'Accent (dark theme)' }] },
  ] },
  navigation: { label: 'Navigation bar', preview: 'home', groups: [
    { title: 'Appearance', controls: [{ type: 'select', path: 'navigation.style', label: 'Style' }, tg('navigation.showLabels', 'Show tab labels')] },
    { title: 'Tabs (order, label, icon, visibility)', controls: [{ type: 'tabs' }] },
  ] },
  colors: { label: 'Colours & theme', preview: 'home', groups: [{ title: 'Light theme', controls: pal('light') }, { title: 'Dark theme', controls: pal('dark') }] },
  type: { label: 'Typography, shape & spacing', preview: 'home', groups: [
    { title: 'Typography', controls: [{ type: 'range', path: 'typography.fontScale', label: 'Text size', step: 0.05 }, { type: 'select', path: 'typography.fontFamily', label: 'Font style' }] },
    { title: 'Shape & depth', controls: [{ type: 'range', path: 'shapes.cornerScale', label: 'Corner roundness', step: 0.1 }, { type: 'range', path: 'shapes.cardElevation', label: 'Card shadow', step: 1 }] },
    { title: 'Spacing', controls: [{ type: 'range', path: 'spacing.scale', label: 'Spacing', step: 0.05 }] },
  ] },
  chrome: { label: 'Menu & Settings items', preview: 'drawer', groups: [
    { title: 'Side menu', controls: [tg('visibility.drawerFingerprint', 'Fingerprint'), tg('visibility.drawerCloudBackup', 'Cloud & Backup'), tg('visibility.drawerHelp', 'Help & Support'), tg('visibility.drawerAbout', 'About App')] },
    { title: 'Settings screen', controls: [tg('visibility.settingsSearch', 'Search bar'), tg('visibility.settingsCloudBackup', 'Cloud & Backup section'), tg('visibility.settingsAbout', 'About section')] },
  ] },
  banners: { label: 'Announcements', preview: 'home', groups: [{ title: 'Banners on the Home screen (max 3)', controls: [{ type: 'banners' }] }] },
  motion: { label: 'Animations', preview: 'home', groups: [{ title: 'Motion', controls: [tg('animations.enabled', 'Animations on', 'Off = instant transitions (also helps slow phones)'), { type: 'range', path: 'animations.speed', label: 'Speed', step: 0.1 }] }] },
  splash: { label: 'Splash screen', preview: 'splash', groups: [{ title: 'Branding', controls: [tg('splash.enabled', 'Show splash'), { type: 'color', path: 'splash.background', label: 'Background' }, { type: 'text', path: 'splash.title', label: 'Title' }, { type: 'text', path: 'splash.tagline', label: 'Tagline' }, { type: 'range', path: 'splash.durationMs', label: 'Duration (ms)', step: 100 }] }] },
  flags: { label: 'Feature flags', preview: 'drawer', groups: [{ title: 'Turn whole features on or off', controls: [tg('flags.privateSpace', 'Private Space (fingerprint + chat)'), tg('flags.driveBackup', 'Google Drive backup'), tg('flags.sharing', 'Sharing notes')] }] },
};
const PREVIEW_SCREENS = { home: 'Home', folders: 'Folders', favorites: 'Favorites', editor: 'Note editor', drawer: 'Side menu', settings: 'Settings', archive: 'Archive', trash: 'Trash', cloud: 'Cloud & Backup', help: 'Help', about: 'About', splash: 'Splash' };

function ctlRow(label, note, ...inputs) {
  return h('div', { class: 'ctl' }, h('div', { class: 'lab' }, label, note ? h('small', { text: note }) : null), ...inputs);
}

function buildControl(spec) {
  if (spec.type === 'tabs') return buildTabs();
  if (spec.type === 'banners') return buildBanners();
  const value = Core.getPath(state.config, spec.path);
  const sch = Core.schemaFor(state.schema, spec.path) || {};
  if (spec.type === 'toggle') {
    const cb = h('input', { type: 'checkbox', 'aria-label': spec.label, onchange: (e) => edit(spec.path, e.target.checked) });
    cb.checked = !!value;
    return ctlRow(spec.label, spec.note, h('label', { class: 'switch' }, cb));
  }
  if (spec.type === 'text') {
    const input = h('input', { type: 'text', maxlength: sch.maxLength || 80, 'aria-label': spec.label, oninput: (e) => { if (e.target.value.length >= (sch.minLength || 0)) edit(spec.path, e.target.value); } });
    input.value = value;
    return ctlRow(spec.label, spec.note, input);
  }
  if (spec.type === 'select') {
    const labels = LABELS[spec.path] || {};
    const select = h('select', { 'aria-label': spec.label, onchange: (e) => edit(spec.path, e.target.value) }, (sch.enum || []).map((v) => h('option', { value: v, text: labels[v] || v })));
    select.value = value;
    return ctlRow(spec.label, spec.note, select);
  }
  if (spec.type === 'range') {
    const val = h('span', { class: 'val', text: String(value) });
    const r = h('input', { type: 'range', min: sch.minimum, max: sch.maximum, step: spec.step || 0.05, 'aria-label': spec.label, oninput: (e) => { const n = Number(e.target.value); val.textContent = String(n); edit(spec.path, sch.type === 'integer' ? Math.round(n) : n); } });
    r.value = value;
    return ctlRow(spec.label, spec.note, r, val);
  }
  if (spec.type === 'color') {
    const hex = h('input', { type: 'text', class: 'hex', maxlength: 7, 'aria-label': spec.label + ' hex', spellcheck: 'false' });
    const pick = h('input', { type: 'color', 'aria-label': spec.label });
    hex.value = value; pick.value = value.toLowerCase();
    pick.addEventListener('input', () => { hex.value = pick.value.toUpperCase(); edit(spec.path, pick.value.toUpperCase()); });
    hex.addEventListener('input', () => { if (/^#[0-9a-fA-F]{6}$/.test(hex.value)) { pick.value = hex.value.toLowerCase(); edit(spec.path, hex.value.toUpperCase()); } });
    return ctlRow(spec.label, spec.note, hex, pick);
  }
  return h('div');
}

function buildTabs() {
  const tabs = state.config.navigation.tabs;
  const write = (arr) => setConfig(Core.setPath(state.config, 'navigation.tabs', arr), { rebuildControls: true });
  return h('div', {}, tabs.map((t, i) => {
    const sw = h('input', { type: 'checkbox', 'aria-label': 'Visible', disabled: t.id === 'home', onchange: (e) => write(tabs.map((x, j) => (j === i ? { ...x, visible: e.target.checked } : x))) });
    sw.checked = t.visible;
    const icon = h('select', { 'aria-label': 'Icon', onchange: (e) => write(tabs.map((x, j) => (j === i ? { ...x, icon: e.target.value } : x))) }, (Validator.TAB_ICONS[t.id] || []).map((n) => h('option', { value: n, text: n.replace('_', ' ') })));
    icon.value = t.icon;
    const label = h('input', { type: 'text', maxlength: 12, 'aria-label': 'Label', oninput: (e) => { if (e.target.value) setConfig(Core.setPath(state.config, `navigation.tabs.${i}.label`, e.target.value)); } });
    label.value = t.label;
    return h('div', { class: 'rowcard' },
      h('div', { class: 'line' }, h('b', { text: `${i + 1}. ${t.id}` }),
        h('button', { class: 'icon-btn', type: 'button', 'aria-label': 'Move up', disabled: i === 0, onclick: () => write(Core.moveItem(tabs, i, i - 1)), text: '▲' }),
        h('button', { class: 'icon-btn', type: 'button', 'aria-label': 'Move down', disabled: i === tabs.length - 1, onclick: () => write(Core.moveItem(tabs, i, i + 1)), text: '▼' }),
        h('label', { class: 'switch' }, sw)),
      h('div', { class: 'line' }, label, icon),
      t.id === 'home' ? h('div', { class: 'note', text: 'The Home tab is always visible.' }) : null);
  }), h('div', { class: 'note', text: 'Order, labels and icons apply to the app\'s bottom navigation. At least the Home tab must stay.' }));
}

const toLocalInput = (iso) => { if (!iso) return ''; const d = new Date(iso); const p = (n) => String(n).padStart(2, '0'); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`; };

function buildBanners() {
  const banners = state.config.banners;
  const write = (arr, rebuild = false) => setConfig(Core.setPath(state.config, 'banners', arr), { rebuildControls: rebuild });
  const patch = (i, key, value) => write(banners.map((b, j) => { if (j !== i) return b; const n = { ...b }; if (value === '' || value == null) delete n[key]; else n[key] = value; return n; }));
  const list = banners.map((b, i) => {
    const style = h('select', { 'aria-label': 'Style', onchange: (e) => patch(i, 'style', e.target.value) }, ['info', 'success', 'warning'].map((s) => h('option', { value: s, text: s })));
    style.value = b.style;
    const dis = h('input', { type: 'checkbox', 'aria-label': 'Dismissible', onchange: (e) => patch(i, 'dismissible', e.target.checked) }); dis.checked = b.dismissible;
    const msg = h('input', { type: 'text', maxlength: 160, 'aria-label': 'Message', placeholder: 'Message (max 160)', oninput: (e) => { if (e.target.value) patch(i, 'message', e.target.value); } }); msg.value = b.message;
    const start = h('input', { type: 'datetime-local', 'aria-label': 'Show from', onchange: (e) => patch(i, 'startAt', e.target.value ? new Date(e.target.value).toISOString() : '') }); start.value = toLocalInput(b.startAt);
    const end = h('input', { type: 'datetime-local', 'aria-label': 'Show until', onchange: (e) => patch(i, 'endAt', e.target.value ? new Date(e.target.value).toISOString() : '') }); end.value = toLocalInput(b.endAt);
    const label = h('input', { type: 'text', maxlength: 20, 'aria-label': 'Button label', placeholder: 'Button label', oninput: (e) => patch(i, 'actionLabel', e.target.value) }); label.value = b.actionLabel || '';
    const url = h('input', { type: 'text', maxlength: 200, 'aria-label': 'Button link', placeholder: 'https://…', oninput: (e) => patch(i, 'actionUrl', e.target.value) }); url.value = b.actionUrl || '';
    return h('div', { class: 'rowcard' },
      h('div', { class: 'line' }, msg),
      h('div', { class: 'line' }, style, h('label', { class: 'f' }, 'Dismissible ', h('span', { class: 'switch' }, dis)), h('button', { class: 'btn danger', type: 'button', text: 'Remove', onclick: () => write(banners.filter((_, j) => j !== i), true) })),
      h('div', { class: 'line' }, h('label', { class: 'f' }, 'Show from', start), h('label', { class: 'f' }, 'Show until', end)),
      h('div', { class: 'line' }, label, url),
      h('div', { class: 'note', text: 'Links must start with https://. Times use this browser\'s time zone.' }));
  });
  const add = h('button', { class: 'btn primary', type: 'button', disabled: banners.length >= 3, text: 'Add announcement', onclick: () => write([...banners, { id: 'b' + Date.now().toString(36), message: 'New announcement', style: 'info', dismissible: true }], true) });
  return h('div', {}, list, add, banners.length === 0 ? h('div', { class: 'note', text: 'No announcements. Add one to show a banner at the top of the Home screen.' }) : null);
}

function buildControls() {
  const host = $('#controls');
  const screen = SCREENS[state.screenKey];
  host.replaceChildren(h('h2', { text: screen.label, style: 'margin:0 0 4px;font-size:18px' }),
    ...screen.groups.flatMap((g) => [h('div', { class: 'group', text: g.title }), ...g.controls.map(buildControl)]));
}

// ---------------------------------------------------------------- previews ----
function renderPreviews() {
  if (!state.config) return;
  // Tapping inside the phone moves between screens, like in the app.
  const onNavigate = (screen) => { state.previewScreen = screen; syncPreviewControls(); renderPreviews(); };
  const opts = { screen: state.previewScreen, dark: state.dark, device: state.device, onNavigate };
  if (state.tab === 'design') renderPreview($('#pv-design'), state.config, { ...opts, maxHeight: Math.max(320, window.innerHeight * 0.55) });
  if (state.tab === 'preview') renderPreview($('#pv-main'), state.config, { ...opts, maxHeight: Math.max(380, window.innerHeight * 0.72) });
}
function syncPreviewControls() {
  for (const id of ['pv-screen', 'pv-screen-d']) $('#' + id).value = state.previewScreen;
  for (const id of ['pv-device', 'pv-device-d']) $('#' + id).value = state.device;
  document.querySelectorAll('.seg button').forEach((b) => b.classList.toggle('on', (b.dataset.dark === '1') === state.dark));
}

// ---------------------------------------------------------------- publish tab ----
const fmtTime = (ts) => (ts && ts.toDate ? ts.toDate().toLocaleString() : '—');

async function loadLive() {
  for (const channel of ['production', 'test']) {
    try { const s = await getDoc(doc(db, 'uiConfig', channel)); state.live[channel] = s.exists() ? s.data() : null; } catch (e) { state.live[channel] = null; }
  }
}

async function buildPublish() {
  const host = $('#tab-publish');
  host.replaceChildren(h('div', { class: 'card', text: 'Loading…' }));
  await loadLive();
  const v = validateLocal();
  const liveCard = (channel, title) => {
    const d = state.live[channel];
    return h('li', {}, h('div', { class: 'grow' }, h('b', { text: title }), h('small', { text: d ? `Version ${d.version} · ${fmtTime(d.publishedAt)}${d.note ? ' · ' + d.note : ''}` : 'Nothing published yet (apps use the built-in design)' })));
  };
  const note = h('input', { type: 'text', id: 'note', maxlength: 200, placeholder: 'What changed? (optional)' });
  const run = async (btn, label, fn) => {
    btn.disabled = true; const old = btn.textContent; btn.textContent = label + '…';
    try { await fn(); } catch (e) { toast(errText(e), 'err'); } finally { btn.disabled = false; btn.textContent = old; }
  };
  const bValidate = h('button', { class: 'btn', type: 'button', text: 'Validate on server' });
  const bDraft = h('button', { class: 'btn', type: 'button', text: 'Save draft' });
  const bTest = h('button', { class: 'btn', type: 'button', text: 'Publish to test devices' });
  const bProd = h('button', { class: 'btn primary', type: 'button', text: 'Publish to production' });
  bValidate.onclick = () => run(bValidate, 'Validating', async () => {
    const r = await callFn('validateUiConfig', { config: state.config });
    toast(r.valid ? 'Server says: configuration is valid' : `${r.errors.length} problem(s): ${r.errors[0]}`, r.valid ? 'ok' : 'err');
  });
  bDraft.onclick = () => run(bDraft, 'Saving', async () => { if (await saveDraft()) toast('Draft saved', 'ok'); });
  bTest.onclick = () => run(bTest, 'Publishing', async () => {
    flushHistory();
    const r = await callFn('publishUiConfig', { config: state.config, channel: 'test', note: note.value });
    toast(`Test devices now use version ${r.version}`, 'ok'); await buildPublish();
  });
  bProd.onclick = () => run(bProd, 'Publishing', async () => {
    if (!(await askConfirm('Publish to production?', 'Every installed copy of the app will switch to this design within seconds. You can roll back from the History tab.', 'Publish'))) return;
    flushHistory();
    const r = await callFn('publishUiConfig', { config: state.config, channel: 'production', note: note.value });
    state.dirty = false; updateChips(); toast(`Published version ${r.version} to production`, 'ok'); await buildPublish();
  });

  const when = h('input', { type: 'datetime-local', id: 'when' });
  const ch = h('select', { id: 'sched-channel' }, h('option', { value: 'production', text: 'Production' }), h('option', { value: 'test', text: 'Test devices' }));
  const bSched = h('button', { class: 'btn', type: 'button', text: 'Schedule' });
  bSched.onclick = () => run(bSched, 'Scheduling', async () => {
    if (!when.value) throw new Error('Pick a date and time first.');
    flushHistory();
    await callFn('scheduleUiConfig', { config: state.config, channel: ch.value, runAtMs: new Date(when.value).getTime(), note: note.value });
    toast('Scheduled', 'ok'); await buildPublish();
  });

  let schedules = [];
  try { schedules = (await getDocs(query(collection(db, 'uiSchedules'), orderBy('runAt', 'desc'), limit(15)))).docs; } catch (e) { /* none */ }
  const schedList = schedules.length ? h('ul', { class: 'plain' }, schedules.map((s) => {
    const d = s.data();
    return h('li', {}, h('div', { class: 'grow' }, h('b', { text: `${d.channel} · ${d.status}` }), h('small', { text: `${fmtTime(d.runAt)}${d.note ? ' · ' + d.note : ''}${d.error ? ' · ' + d.error : ''}` })),
      d.status === 'pending' ? h('button', { class: 'btn danger', type: 'button', text: 'Cancel', onclick: async () => { try { await callFn('cancelUiSchedule', { id: s.id }); toast('Schedule cancelled', 'ok'); buildPublish(); } catch (e) { toast(errText(e), 'err'); } } }) : null);
  })) : h('div', { class: 'note', text: 'No schedules yet.' });

  host.replaceChildren(
    h('div', { class: 'card' }, h('h3', { text: 'Live now', style: 'margin:0 0 6px' }), h('ul', { class: 'plain' }, liveCard('production', 'Production (all users)'), liveCard('test', 'Test devices'))),
    h('div', { class: 'card', style: 'margin-top:12px' }, h('h3', { text: 'Publish this draft', style: 'margin:0 0 6px' }),
      v.valid ? h('div', { class: 'note', text: '✔ The draft passes validation.' }) : h('div', { class: 'errlist' }, h('b', { text: 'Fix these before publishing:' }), h('ul', {}, v.errors.slice(0, 12).map((e) => h('li', { text: e })))),
      h('label', { class: 'f', for: 'note', text: 'Release note' }), note,
      h('div', { class: 'toolbar', style: 'margin-top:12px' }, bValidate, bDraft, bTest, bProd),
      h('div', { class: 'note', text: '"Publish to test devices" updates only the phones you added under Devices, so you can check the result on a real phone first.' })),
    h('div', { class: 'card', style: 'margin-top:12px' }, h('h3', { text: 'Schedule', style: 'margin:0 0 6px' }),
      h('div', { class: 'toolbar' }, h('div', { class: 'grow' }, when), h('div', {}, ch), bSched),
      h('div', { class: 'note', text: 'Runs within about a minute of the chosen time (browser time zone). The draft as it is now is what gets published.' }), schedList),
  );
}

// ---------------------------------------------------------------- history tab ----
async function buildHistory() {
  const host = $('#tab-history');
  host.replaceChildren(h('div', { class: 'card', text: 'Loading…' }));
  let docs = [];
  try { docs = (await getDocs(query(collection(db, 'uiVersions'), orderBy('version', 'desc'), limit(30)))).docs; } catch (e) { toast('Could not load history: ' + errText(e), 'err'); }
  await loadLive();
  const rb = (d, channel, btn) => async () => {
    if (!(await askConfirm(`Roll back ${channel}?`, `${channel === 'production' ? 'All users' : 'Test devices'} will switch to version ${d.version}. This is published as a new version, so nothing is lost.`, 'Roll back', true))) return;
    btn.disabled = true;
    try { const r = await callFn('rollbackUiConfig', { version: d.version, channel }); toast(`${channel} now uses version ${r.version} (a copy of v${d.version})`, 'ok'); buildHistory(); } catch (e) { toast(errText(e), 'err'); btn.disabled = false; }
  };
  host.replaceChildren(h('div', { class: 'card' }, h('h3', { text: 'Version history', style: 'margin:0 0 6px' }),
    docs.length === 0 ? h('div', { class: 'note', text: 'Nothing published yet.' }) : h('ul', { class: 'plain' }, docs.map((s) => {
      const d = s.data();
      const live = [state.live.production && state.live.production.version === d.version ? 'production' : '', state.live.test && state.live.test.version === d.version ? 'test' : ''].filter(Boolean);
      const bLoad = h('button', { class: 'btn', type: 'button', text: 'Open in editor' });
      bLoad.onclick = async () => {
        if (state.dirty && !(await askConfirm('Replace your draft?', 'The editor currently has unsaved changes.', 'Replace', true))) return;
        try { loadConfig(JSON.parse(d.json), `Opened v${d.version}`); state.dirty = true; updateChips(); showTab('design'); toast(`Version ${d.version} opened as a new draft`, 'ok'); } catch (e) { toast('That version could not be read', 'err'); }
      };
      const bProd = h('button', { class: 'btn danger', type: 'button', text: 'Roll back production' }); bProd.onclick = rb(d, 'production', bProd);
      const bTest = h('button', { class: 'btn', type: 'button', text: 'Roll back test' }); bTest.onclick = rb(d, 'test', bTest);
      return h('li', {}, h('div', { class: 'grow' }, h('b', { text: `v${d.version} · ${d.channel} · ${d.kind}${live.length ? ' · LIVE on ' + live.join(' + ') : ''}` }), h('small', { text: `${fmtTime(d.publishedAt)}${d.note ? ' · ' + d.note : ''}` })), bLoad, bProd, bTest);
    }))));
}

// ---------------------------------------------------------------- devices & operations tab ----
async function buildOps() {
  const host = $('#tab-ops');
  host.replaceChildren(h('div', { class: 'card', text: 'Loading…' }));
  let devices = [], op = {};
  try { devices = (await getDocs(collection(db, 'uiTestDevices'))).docs; } catch (e) { /* none */ }
  try { const s = await getDoc(doc(db, 'uiMeta', 'operational')); op = s.exists() ? s.data() : {}; } catch (e) { /* none */ }

  const email = h('input', { type: 'email', placeholder: 'tester@example.com', 'aria-label': 'Tester email' });
  const bAdd = h('button', { class: 'btn primary', type: 'button', text: 'Add test device' });
  bAdd.onclick = async () => { bAdd.disabled = true; try { const r = await callFn('addTestDevice', { email: email.value }); toast(`${r.email} added`, 'ok'); buildOps(); } catch (e) { toast(errText(e), 'err'); bAdd.disabled = false; } };

  const maint = h('input', { type: 'checkbox', 'aria-label': 'Maintenance mode' }); maint.checked = !!op.maintenanceEnabled;
  const msg = h('input', { type: 'text', maxlength: 200, placeholder: 'Message shown to users', 'aria-label': 'Maintenance message' }); msg.value = op.maintenanceMessage || '';
  const minv = h('input', { type: 'number', min: 0, step: 1, 'aria-label': 'Minimum version code' }); minv.value = op.minVersionCode || 0;
  const bOps = h('button', { class: 'btn primary', type: 'button', text: 'Apply to all apps' });
  bOps.onclick = async () => {
    if (!(await askConfirm('Apply operational switches?', maint.checked ? 'Maintenance mode will block the app for everyone except administrators.' : 'Changes reach installed apps within seconds.', 'Apply', maint.checked))) return;
    bOps.disabled = true;
    try { await callFn('setOperationalFlags', { maintenanceEnabled: maint.checked, maintenanceMessage: msg.value, minVersionCode: Number(minv.value) }); toast('Applied. Installed apps pick it up in real time.', 'ok'); } catch (e) { toast(errText(e), 'err'); } finally { bOps.disabled = false; }
  };

  host.replaceChildren(
    h('div', { class: 'card' }, h('h3', { text: 'Test devices', style: 'margin:0 0 6px' }),
      h('div', { class: 'note', text: 'These accounts see "Publish to test devices" before everyone else. The person must have signed up in the app.' }),
      devices.length ? h('ul', { class: 'plain' }, devices.map((d) => h('li', {}, h('div', { class: 'grow' }, h('b', { text: d.data().email || d.id }), h('small', { text: d.id })),
        h('button', { class: 'btn danger', type: 'button', text: 'Remove', onclick: async () => { try { await callFn('removeTestDevice', { uid: d.id }); buildOps(); } catch (e) { toast(errText(e), 'err'); } } })))) : h('div', { class: 'note', text: 'No test devices yet.' }),
      h('div', { class: 'toolbar', style: 'margin-top:10px' }, h('div', { class: 'grow' }, email), bAdd)),
    h('div', { class: 'card', style: 'margin-top:12px' }, h('h3', { text: 'Maintenance & app version', style: 'margin:0 0 6px' }),
      h('div', { class: 'ctl' }, h('div', { class: 'lab', text: 'Maintenance mode' }), h('label', { class: 'switch' }, maint)),
      h('label', { class: 'f', text: 'Maintenance message' }), msg,
      h('label', { class: 'f', text: 'Minimum app version code' }), minv,
      h('div', { class: 'note', text: 'Apps with a lower version code show an "Update required" screen. The version code is the number in app/build.gradle.kts (versionCode). Set 0 to allow every version.' }),
      h('div', { class: 'toolbar', style: 'margin-top:10px' }, bOps),
      h('div', { class: 'note', text: 'These two switches use Firebase Remote Config, so they reach installed apps in real time.' })),
    h('div', { class: 'card', style: 'margin-top:12px' }, h('h3', { text: 'Starting points', style: 'margin:0 0 6px' }),
      h('div', { class: 'toolbar' },
        h('button', { class: 'btn', type: 'button', text: 'Load production design', onclick: async () => { await loadLive(); if (!state.live.production) return toast('Nothing is published yet', 'err'); loadConfig(JSON.parse(state.live.production.json), `Production v${state.live.production.version}`); showTab('design'); } }),
        h('button', { class: 'btn danger', type: 'button', text: 'Reset to built-in defaults', onclick: async () => { if (await askConfirm('Reset the editor?', 'Your current draft will be replaced with the app\'s built-in design (nothing is published).', 'Reset', true)) { loadConfig(JSON.parse(JSON.stringify(state.defaults)), 'Built-in defaults'); state.dirty = true; updateChips(); showTab('design'); } } }))),
  );
}

// ---------------------------------------------------------------- tabs / wiring ----
function showTab(name) {
  state.tab = name;
  document.querySelectorAll('main > section').forEach((s) => s.classList.toggle('hidden', s.id !== 'tab-' + name));
  document.querySelectorAll('nav.tabs button').forEach((b) => b.classList.toggle('on', b.dataset.tab === name));
  if (name === 'publish') buildPublish();
  if (name === 'history') buildHistory();
  if (name === 'ops') buildOps();
  renderPreviews();
  window.scrollTo({ top: 0 });
}

function fillSelect(sel, entries) { sel.replaceChildren(...entries.map(([v, l]) => h('option', { value: v, text: l }))); }

function wireShell() {
  fillSelect($('#screen'), Object.entries(SCREENS).map(([k, s]) => [k, s.label]));
  for (const id of ['pv-screen', 'pv-screen-d']) fillSelect($('#' + id), Object.entries(PREVIEW_SCREENS));
  for (const id of ['pv-device', 'pv-device-d']) fillSelect($('#' + id), Object.entries(DEVICES).map(([k, d]) => [k, d.label]));
  $('#screen').onchange = (e) => { state.screenKey = e.target.value; state.previewScreen = SCREENS[state.screenKey].preview; syncPreviewControls(); buildControls(); renderPreviews(); };
  for (const id of ['pv-screen', 'pv-screen-d']) $('#' + id).onchange = (e) => { state.previewScreen = e.target.value; syncPreviewControls(); renderPreviews(); };
  for (const id of ['pv-device', 'pv-device-d']) $('#' + id).onchange = (e) => { state.device = e.target.value; syncPreviewControls(); renderPreviews(); };
  document.querySelectorAll('.seg button').forEach((b) => { b.onclick = () => { state.dark = b.dataset.dark === '1'; syncPreviewControls(); renderPreviews(); }; });
  document.querySelectorAll('nav.tabs button').forEach((b) => { b.onclick = () => showTab(b.dataset.tab); });
  $('#undo').onclick = undo; $('#redo').onclick = redo;
  $('#signout').onclick = () => signOut(auth);
  let resizeTimer;
  window.addEventListener('resize', () => { clearTimeout(resizeTimer); resizeTimer = setTimeout(renderPreviews, 150); });
  document.addEventListener('keydown', (e) => {
    if ((e.ctrlKey || e.metaKey) && !e.shiftKey && e.key.toLowerCase() === 'z') { e.preventDefault(); undo(); }
    if ((e.ctrlKey || e.metaKey) && (e.key.toLowerCase() === 'y' || (e.shiftKey && e.key.toLowerCase() === 'z'))) { e.preventDefault(); redo(); }
  });
  window.addEventListener('beforeunload', (e) => { if (state.dirty) { e.preventDefault(); e.returnValue = ''; } });
}

// Used by the AI assistant: it reads the draft and can replace it (undo works as usual).
window.AdminEditor = {
  getConfig: () => state.config,
  getSchema: () => state.schema,
  validate: (config) => Validator.validateUiConfig(state.schema, config),
  apply: (config) => { setConfig(config, { rebuildControls: true }); },
};

async function initEditor() {
  state.schema = await (await fetch('ui-config.schema.json')).json();
  state.defaults = await (await fetch('default-ui-config.json')).json();
  wireShell();
  // Start from the saved draft, else the live production design, else the built-in defaults.
  let cfg = null, label = '';
  try { const d = await getDoc(doc(db, 'uiDrafts', state.user.uid)); if (d.exists()) { cfg = JSON.parse(d.data().json); label = 'Loaded saved draft'; } } catch (e) { /* no draft */ }
  if (!cfg) { await loadLive(); if (state.live.production) { cfg = JSON.parse(state.live.production.json); label = `Production v${state.live.production.version}`; } }
  if (!cfg) { cfg = JSON.parse(JSON.stringify(state.defaults)); label = 'Built-in defaults'; }
  if (!Validator.validateUiConfig(state.schema, cfg).valid) { cfg = JSON.parse(JSON.stringify(state.defaults)); label = 'Defaults (saved draft was invalid)'; }
  state.previewScreen = SCREENS[state.screenKey].preview;
  syncPreviewControls();
  loadConfig(cfg, label);
}

// ---------------------------------------------------------------- sign-in ----
$('#login-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  const btn = $('#login-btn'); btn.disabled = true; $('#login-error').textContent = '';
  try { await signInWithEmailAndPassword(auth, $('#email').value.trim(), $('#password').value); } catch (err) {
    $('#login-error').textContent = /invalid-credential|wrong-password|user-not-found|invalid-email/.test(err.code || '') ? 'Email or password is incorrect.' : /api-key|referer|blocked/i.test(err.message || '') ? 'The Firebase web API key is restricted. See backend/admin/firebase-config.js.' : (err.message || 'Sign-in failed');
  } finally { btn.disabled = false; }
});

let started = false;
onAuthStateChanged(auth, async (user) => {
  if (!user) { state.user = null; started = false; $('#app').classList.add('hidden'); $('#login').classList.remove('hidden'); return; }
  const token = await getIdTokenResult(user, true);
  if (token.claims.admin !== true) {
    $('#login-error').textContent = 'This account is not an administrator. Ask the project owner to run set-admin.js for your email.';
    await signOut(auth); return;
  }
  state.user = user;
  $('#login').classList.add('hidden'); $('#app').classList.remove('hidden');
  if (!started) { started = true; try { await initEditor(); } catch (e) { toast('Could not start the editor: ' + errText(e), 'err'); } }
});
