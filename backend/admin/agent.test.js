const test = require('node:test');
const assert = require('node:assert');
const load = () => import('./agent-core.js');

test('base URL handling', async () => {
  const { endpoint } = await load();
  assert.equal(endpoint('https://api.example.com/v1/'), 'https://api.example.com/v1/chat/completions');
  assert.equal(endpoint('https://api.example.com/v1/chat/completions'), 'https://api.example.com/v1/chat/completions');
  assert.throws(() => endpoint('http://api.example.com'));
  assert.throws(() => endpoint('https://user:pw@api.example.com'));
  assert.throws(() => endpoint('nonsense'));
});

test('model replies are parsed and differences listed', async () => {
  const { parseReply, changes } = await load();
  const r = parseReply('```json\n{"summary":"ok","config":{"a":2}}\n```');
  assert.deepEqual(r.config, { a: 2 });
  assert.throws(() => parseReply('sorry'));
  assert.throws(() => parseReply('{"summary":"x"}'));
  assert.deepEqual(changes({ a: 1, t: [{ v: true }] }, { a: 1, t: [{ v: false }] }), ['t.0.v: true → false']);
});
