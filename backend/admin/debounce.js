// Debounced search with stale-response protection.
export function createSearch({ run, onResult, onError, onClear, delay = 300, minLength = 2 }) {
  let timer = null, controller = null, last = null;
  function cancel() { clearTimeout(timer); controller?.abort(); controller = null; }
  async function fire(query) {
    if (query === last) return;
    cancel();
    last = query;
    const mine = (controller = new AbortController());
    try {
      const result = await run(query, mine.signal);
      if (controller === mine) onResult(result, query);
    } catch (e) {
      if (controller === mine) { last = null; onError(e); }
    }
  }
  return {
    /** Call on every keystroke; `now` (Enter) skips the wait. */
    input(raw, now = false) {
      const query = raw.trim().toLowerCase().replace(/^@/, '');
      clearTimeout(timer);
      if (query.length < minLength) { cancel(); last = null; onClear(); return; }
      if (now) fire(query); else timer = setTimeout(() => fire(query), delay);
    },
  };
}
