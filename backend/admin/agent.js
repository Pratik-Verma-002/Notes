// AI assistant: the person's own OpenAI-compatible endpoint proposes a change to the draft. Nothing is published.
import { endpoint, messages, parseReply, changes } from './agent-core.js';

const $ = (id) => document.getElementById(id);
const FIELDS = ['ai-base', 'ai-model', 'ai-key'];
let proposal = null;

// The key stays in this browser and is sent only to the chosen endpoint, never to our server.
for (const id of FIELDS) $(id).value = localStorage.getItem(id) || sessionStorage.getItem(id) || '';
$('ai-remember').checked = !!localStorage.getItem('ai-key');
function remember() {
  const keep = $('ai-remember').checked;
  for (const id of FIELDS) {
    const stores = keep ? [localStorage, sessionStorage] : [sessionStorage, localStorage];
    stores[0].setItem(id, $(id).value);
    stores[1].removeItem(id);
  }
}

function show(text, items = [], canApply = false) {
  $('ai-result').classList.remove('hidden');
  $('ai-summary').textContent = text;
  $('ai-changes').replaceChildren(...items.map((t) => Object.assign(document.createElement('li'), { textContent: t })));
  $('ai-apply').classList.toggle('hidden', !canApply);
}

$('ai-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  const editor = window.AdminEditor;
  const button = $('ai-send');
  proposal = null;
  button.disabled = true;
  button.textContent = 'Thinking…';
  try {
    if (!editor || !editor.getConfig()) throw new Error('The editor is still loading.');
    remember();
    const url = endpoint($('ai-base').value);
    const current = editor.getConfig();
    let response;
    try {
      response = await fetch(url, {
        method: 'POST', signal: AbortSignal.timeout(90000),
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${$('ai-key').value.trim()}` },
        body: JSON.stringify({ model: $('ai-model').value.trim(), messages: messages(editor.getSchema(), current, $('ai-text').value) }),
      });
    } catch {
      throw new Error('Could not reach that address. Check the base URL; some providers also block calls from a browser.');
    }
    const body = await response.json().catch(() => null);
    if (!response.ok) throw new Error(body?.error?.message || `The provider answered ${response.status}.`);
    const reply = parseReply(body?.choices?.[0]?.message?.content || '');
    const check = editor.validate(reply.config);
    if (!check.valid) { show('The suggestion is not a valid design, so it was not used.', check.errors.slice(0, 8)); return; }
    const list = changes(current, reply.config);
    proposal = list.length ? { config: reply.config, base: JSON.stringify(current) } : null;
    show(reply.summary || (list.length ? 'Suggested changes:' : 'No change suggested.'), list.slice(0, 30), !!proposal);
  } catch (err) {
    show(err.message);
  } finally {
    button.disabled = false;
    button.textContent = 'Suggest change';
  }
});

$('ai-apply').onclick = () => {
  if (!proposal) return;
  if (JSON.stringify(window.AdminEditor.getConfig()) !== proposal.base) { show('The draft changed since this suggestion. Ask again.'); return; }
  window.AdminEditor.apply(proposal.config);
  proposal = null;
  show('Applied to your draft. Check the preview, then publish. Undo on the Design page reverts it.');
};
