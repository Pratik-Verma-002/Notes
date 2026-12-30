// Pure helpers of the AI assistant (no browser or Firebase needed, so they are tested with node).
export function endpoint(baseUrl) {
  let url;
  try { url = new URL(String(baseUrl).trim()); } catch { throw new Error('Enter the base URL, for example https://api.openai.com/v1'); }
  if (url.protocol !== 'https:' && !['localhost', '127.0.0.1'].includes(url.hostname)) throw new Error('The base URL must start with https://');
  if (url.username || url.password) throw new Error('Do not put passwords in the base URL.');
  return `${url.origin}${url.pathname.replace(/\/+$/, '').replace(/\/chat\/completions$/, '')}/chat/completions`;
}

export function messages(schema, config, instruction) {
  return [
    {
      role: 'system',
      content: 'You edit the JSON design configuration of an Android notes app. Reply with ONLY a JSON object {"summary": string, "config": object}. '
        + '"config" is the COMPLETE new configuration and must satisfy the JSON schema. Change only what was asked. '
        + 'You can show, hide, reorder, rename and restyle what the schema describes and add announcement banners. '
        + 'You cannot create new kinds of screens or components; if asked, keep the configuration unchanged and say so in "summary".\n'
        + `Schema: ${JSON.stringify(schema)}`,
    },
    { role: 'user', content: `Current configuration: ${JSON.stringify(config)}\n\nChange requested: ${instruction}` },
  ];
}

export function parseReply(text) {
  const start = String(text).indexOf('{');
  const end = String(text).lastIndexOf('}');
  if (start < 0 || end <= start) throw new Error('The model did not answer with JSON. Try again or use another model.');
  let data;
  try { data = JSON.parse(text.slice(start, end + 1)); } catch { throw new Error('The model returned broken JSON. Try again.'); }
  if (!data.config || typeof data.config !== 'object') throw new Error('The model did not return a configuration.');
  return { summary: String(data.summary || ''), config: data.config };
}

/** Human-readable list of what differs. */
export function changes(before, after, path = '') {
  if (JSON.stringify(before) === JSON.stringify(after)) return [];
  const isObject = (v) => v && typeof v === 'object';
  if (!isObject(before) || !isObject(after)) {
    const show = (v) => (v === undefined ? 'nothing' : JSON.stringify(v));
    return [`${path}: ${show(before)} → ${show(after)}`];
  }
  const keys = new Set([...Object.keys(before), ...Object.keys(after)]);
  return [...keys].flatMap((k) => changes(before[k], after[k], path ? `${path}.${k}` : k));
}
