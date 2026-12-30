// Main menu (side drawer on phones, sidebar on wide screens) and the server status banner.
import { getAuth, onAuthStateChanged } from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-auth.js';
import { firebaseConfig } from './firebase-config.js';
import { serverProblem } from './api.js';

const $ = (id) => document.getElementById(id);
const open = (on) => { document.body.classList.toggle('menu-open', on); $('menu-btn').setAttribute('aria-expanded', String(on)); };
$('menu-btn').onclick = () => open(!document.body.classList.contains('menu-open'));
$('scrim').onclick = () => open(false);
document.addEventListener('keydown', (e) => { if (e.key === 'Escape') open(false); });
for (const button of document.querySelectorAll('nav.tabs button')) {
  button.addEventListener('click', () => { open(false); $('section-name').textContent = button.textContent; });
}

async function checkServer() {
  const banner = $('server-banner');
  const problem = await serverProblem(firebaseConfig.projectId);
  banner.classList.toggle('hidden', !problem);
  $('server-problem').textContent = problem;
}
$('server-retry').onclick = checkServer;
onAuthStateChanged(getAuth(), (user) => { if (user) checkServer(); });
