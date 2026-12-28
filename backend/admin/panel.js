// "Users" and "Updates" sections of the admin website. All changes go through the server, which checks the admin claim.
import { getAuth } from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-auth.js';
import { createSearch } from './debounce.js';

const API = 'https://notes-functions.vercel.app/api/admin';
const $ = (id) => document.getElementById(id);

function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children.filter(Boolean));
  return node;
}
function say(message) {
  const toast = $('toast');
  toast.textContent = message;
  toast.classList.remove('hidden');
  clearTimeout(say.timer);
  say.timer = setTimeout(() => toast.classList.add('hidden'), 4000);
}
async function api(action, payload = {}, signal) {
  const user = getAuth().currentUser;
  if (!user) throw new Error('Sign in first.');
  let response;
  try {
    response = await fetch(API, {
      method: 'POST', signal,
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${await user.getIdToken()}` },
      body: JSON.stringify({ action, ...payload }),
    });
  } catch (e) {
    if (e.name === 'AbortError') throw e;
    throw new Error('Could not reach the server. Check that notes-functions is deployed.');
  }
  const body = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(body.error || `Server error ${response.status}`);
  return body.data;
}

// ---------------------------------------------------------------- users ----
let nextPage = null;

function userCard(user) {
  const name = el('b');
  const info = el('div', { className: 'note' });
  const badge = el('button', { type: 'button', className: 'btn' });
  const ban = el('button', { type: 'button', className: 'btn danger' });
  const paint = () => {
    name.textContent = `${user.fullName || 'No name'}${user.verified ? ' ✔️' : ''}${user.banned ? '  (BANNED)' : ''}`;
    info.textContent = [user.username && `@${user.username}`, user.email, user.lastSignIn && `Last sign-in: ${user.lastSignIn}`].filter(Boolean).join(' · ');
    badge.textContent = user.verified ? 'Remove blue tick' : 'Give blue tick';
    ban.textContent = user.banned ? 'Unban' : 'Ban account';
    ban.disabled = user.isAdmin;
  };
  const change = async (button, action, field) => {
    const value = !user[field];
    if (field === 'banned' && value && !confirm(`Ban ${user.fullName || user.email}? They lose access to chats and cannot sign in.`)) return;
    button.disabled = true;
    try {
      await api(action, { uid: user.uid, [field]: value });
      user[field] = value;
      say('Saved.');
    } catch (e) { say(e.message); }
    button.disabled = false;
    paint();
  };
  badge.onclick = () => change(badge, 'setVerified', 'verified');
  ban.onclick = () => change(ban, 'setBanned', 'banned');
  paint();
  return el('div', { className: 'item' }, name, info, el('div', { className: 'line-actions' }, badge, ban));
}

function showUsers(users, append = false) {
  const list = $('users-list');
  if (!append) list.replaceChildren();
  list.append(...users.map(userCard));
  if (!list.childElementCount) list.append(el('p', { className: 'note', textContent: 'No users found.' }));
}

async function loadUsers(more = false) {
  $('users-more').disabled = true;
  if (!more) $('users-list').textContent = 'Loading…';
  try {
    const page = await api('listUsers', more ? { pageToken: nextPage } : {});
    showUsers(page.users, more);
    nextPage = page.nextPageToken;
    $('users-more').classList.toggle('hidden', !nextPage);
  } catch (e) { $('users-list').textContent = e.message; }
  $('users-more').disabled = false;
}

const search = createSearch({
  run: (query, signal) => api('searchUsers', { query }, signal),
  onResult: ({ users }) => { $('users-more').classList.add('hidden'); showUsers(users); },
  onError: (e) => { $('users-list').textContent = e.message; },
  onClear: () => loadUsers(),
});

// ---------------------------------------------------------------- app updates ----
const FIELDS = ['versionName', 'versionCode', 'apkUrl', 'sha256', 'size', 'description', 'notes', 'minVersionCode'];
let editing = null;

function load(release) {
  editing = release?.id || null;
  $('release-title').textContent = editing ? `Edit ${release.versionName}` : 'New release';
  for (const f of FIELDS) $(f).value = release?.[f] || '';
  $('force').checked = !!release?.force;
  $('enabled').checked = release ? !!release.enabled : true;
  $('apk').value = '';
  drawPopup();
}
const formData = () => ({ ...Object.fromEntries(FIELDS.map((f) => [f, $(f).value])), force: $('force').checked, enabled: $('enabled').checked });
function drawPopup() {
  const r = formData();
  $('popup-title').textContent = `Update ${r.versionName || '1.0.x'}`;
  $('popup-text').textContent = [r.description, r.notes, r.force && 'This update is required to keep using the app.'].filter(Boolean).join('\n\n');
  $('popup-later').classList.toggle('hidden', r.force);
}
async function act(button, work, done) {
  button.disabled = true;
  try { await work(); say(done); await loadReleases(); } catch (e) { say(e.message); }
  button.disabled = false;
}
async function loadReleases() {
  try {
    const { releases, currentId } = await api('list');
    const current = releases.find((r) => r.id === currentId);
    $('release-current').textContent = current ? `Live now: ${current.versionName} (code ${current.versionCode})` : 'No update is published.';
    $('release-list').replaceChildren(...releases.map((r) => {
      const edit = el('button', { type: 'button', className: 'btn', textContent: 'Edit', onclick: () => { load(r); $('release-form').scrollIntoView(); } });
      const toggle = el('button', { type: 'button', className: 'btn', textContent: r.enabled ? 'Disable' : 'Publish' });
      toggle.onclick = () => act(toggle, () => api('setEnabled', { id: r.id, enabled: !r.enabled }), 'Saved.');
      const remove = el('button', { type: 'button', className: 'btn danger', textContent: 'Delete' });
      remove.onclick = () => confirm(`Delete ${r.versionName}?`) && act(remove, () => api('remove', { id: r.id }), 'Deleted.');
      return el('div', { className: 'item' }, el('b', { textContent: `${r.versionName} (${r.versionCode})` }),
        el('div', { className: 'note', textContent: r.enabled ? 'Published' : 'Disabled' }), el('div', { className: 'line-actions' }, edit, toggle, remove));
    }));
  } catch (e) { $('release-current').textContent = e.message; }
}

// ---------------------------------------------------------------- wiring ----
$('users-search').addEventListener('input', (e) => search.input(e.target.value));
$('users-search').addEventListener('keydown', (e) => { if (e.key === 'Enter') search.input(e.target.value, true); });
$('users-more').onclick = () => loadUsers(true);
$('release-form').addEventListener('input', drawPopup);
$('release-form').onsubmit = (e) => {
  e.preventDefault();
  act(e.submitter, async () => { await api('save', { id: editing, release: formData() }); load(null); }, 'Release saved.');
};
$('release-reset').onclick = () => load(null);
$('apk').onchange = async () => {
  const file = $('apk').files[0];
  if (!file) return;
  say('Reading APK…');
  const digest = await crypto.subtle.digest('SHA-256', await file.arrayBuffer());
  $('sha256').value = [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
  $('size').value = file.size;
  say('SHA-256 and size filled in.');
};
document.querySelector('nav.tabs [data-tab="users"]').addEventListener('click', () => { $('users-search').value = ''; loadUsers(); });
document.querySelector('nav.tabs [data-tab="updates"]').addEventListener('click', () => { load(null); loadReleases(); });
