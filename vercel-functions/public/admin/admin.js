import { initializeApp } from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-app.js';
import { getAuth, setPersistence, browserSessionPersistence, onAuthStateChanged, signInWithEmailAndPassword, signOut }
  from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-auth.js';
import { firebaseConfig } from './config.js';
import { createSearch } from './debounce.js';

const auth = getAuth(initializeApp(firebaseConfig));
const $ = (id) => document.getElementById(id);
const FIELDS = ['versionName', 'versionCode', 'apkUrl', 'sha256', 'size', 'description', 'notes', 'minVersionCode'];
let editing = null;

// Data only ever goes into textContent, never into HTML.
function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children.filter(Boolean));
  return node;
}
const say = (message) => { $('status').textContent = message; };

async function api(action, payload = {}, signal) {
  const response = await fetch('/api/admin', {
    method: 'POST', signal,
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${await auth.currentUser.getIdToken()}` },
    body: JSON.stringify({ action, ...payload }),
  });
  const body = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(body.error || `Request failed (${response.status})`);
  return body.data;
}

/** Runs a button action once at a time and reports the outcome. */
async function act(button, work, done) {
  button.disabled = true;
  try { await work(); say(done); await refresh(); } catch (e) { say(e.message); } finally { button.disabled = false; }
}

function form() {
  const r = Object.fromEntries(FIELDS.map((f) => [f, $(f).value]));
  return { ...r, force: $('force').checked, enabled: $('enabled').checked };
}
function preview() {
  const r = form();
  $('preview').textContent = `Update available: ${r.versionName || '?'}\n${r.description}\n${r.notes}\n\n[ ${r.force ? 'Update now (required)' : 'Update now   Later'} ]`;
}
function load(release) {
  editing = release?.id || null;
  $('form-title').textContent = editing ? `Edit ${release.versionName}` : 'New release';
  for (const f of FIELDS) $(f).value = release?.[f] || '';
  $('force').checked = !!release?.force;
  $('enabled').checked = release ? !!release.enabled : true;
  $('apk').value = '';
  preview();
}

async function refresh() {
  const { releases, currentId } = await api('list');
  const current = releases.find((r) => r.id === currentId);
  $('current').textContent = current ? `${current.versionName} (code ${current.versionCode})${current.force ? ', forced' : ''}` : 'Nothing published.';
  $('history').replaceChildren(...(releases.length ? releases.map(item) : [el('div', { className: 'muted', textContent: 'No releases yet.' })]));
}
function item(r) {
  const toggle = el('button', { textContent: r.enabled ? 'Disable' : 'Publish' });
  toggle.onclick = () => act(toggle, () => api('setEnabled', { id: r.id, enabled: !r.enabled }), r.enabled ? 'Release disabled.' : 'Release published.');
  const remove = el('button', { textContent: 'Delete', className: 'danger' });
  remove.onclick = () => confirm(`Delete release ${r.versionName}?`) && act(remove, () => api('remove', { id: r.id }), 'Release deleted.');
  return el('div', { className: 'item row' },
    el('div', { className: 'grow' }, el('b', { textContent: `${r.versionName} (${r.versionCode})` }),
      el('div', { className: 'muted', textContent: `${r.enabled ? 'Published' : 'Disabled'} · ${r.description || 'No description'}` })),
    el('button', { textContent: 'Edit', onclick: () => { load(r); $('release').scrollIntoView(); } }), toggle, remove);
}

function userRow(user) {
  const button = el('button', {});
  const name = el('div', { className: 'grow' });
  const paint = () => {
    button.textContent = user.verified ? 'Revoke badge' : 'Grant badge';
    name.textContent = `${user.fullName} @${user.username}${user.verified ? ' ✔ verified' : ''}`;
  };
  button.onclick = async () => {
    button.disabled = true;
    try { await api('setVerified', { uid: user.uid, verified: !user.verified }); user.verified = !user.verified; paint(); say('Badge updated.'); }
    catch (e) { say(e.message); }
    finally { button.disabled = false; }
  };
  paint();
  return el('div', { className: 'item row' }, name, button);
}
const search = createSearch({
  run: (query, signal) => { $('users').textContent = 'Searching…'; return api('searchUsers', { query }, signal); },
  onResult: ({ users }) => $('users').replaceChildren(...(users.length ? users.map(userRow) : [el('div', { className: 'muted', textContent: 'No users found.' })])),
  onError: (e) => { $('users').textContent = e.message; },
  onClear: () => $('users').replaceChildren(),
});
$('search').addEventListener('input', (e) => search.input(e.target.value));
$('search').addEventListener('keydown', (e) => { if (e.key === 'Enter') search.input(e.target.value, true); });

$('release').addEventListener('input', preview);
$('reset').onclick = () => load(null);
$('apk').onchange = async () => {
  const file = $('apk').files[0];
  if (!file) return;
  say('Reading APK…');
  const digest = await crypto.subtle.digest('SHA-256', await file.arrayBuffer());
  $('sha256').value = [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
  $('size').value = file.size;
  say('SHA-256 and size filled in.');
};
$('release').onsubmit = (e) => {
  e.preventDefault();
  act(e.submitter, async () => { await api('save', { id: editing, release: form() }); load(null); }, 'Release saved.');
};

$('login').onsubmit = async (e) => {
  e.preventDefault();
  try {
    await setPersistence(auth, browserSessionPersistence); // signed out when the tab closes
    await signInWithEmailAndPassword(auth, $('email').value, $('password').value);
  } catch { say('Sign-in failed. Check the email and password.'); }
};
$('signout').onclick = () => signOut(auth);

onAuthStateChanged(auth, async (user) => {
  const isAdmin = user ? (await user.getIdTokenResult(true)).claims.admin === true : false;
  $('login').classList.toggle('hidden', isAdmin);
  $('app').classList.toggle('hidden', !isAdmin);
  $('signout').classList.toggle('hidden', !user);
  if (user && !isAdmin) say('This account is not an administrator.');
  if (isAdmin) { say(''); load(null); refresh().catch((e) => say(e.message)); }
});
