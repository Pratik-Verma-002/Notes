// Pure helpers for the admin panel (no DOM, no network), so they can be unit-tested with Node.
(function (root) {
  function getPath(obj, path) {
    return path.split('.').reduce((o, k) => (o == null ? undefined : o[k]), obj);
  }

  /** Returns a copy of obj with the value at `path` replaced (arrays are addressed by index: "navigation.tabs.1.label"). */
  function setPath(obj, path, value) {
    const copy = JSON.parse(JSON.stringify(obj));
    const keys = path.split('.');
    let node = copy;
    for (let i = 0; i < keys.length - 1; i++) node = node[keys[i]];
    node[keys[keys.length - 1]] = value;
    return copy;
  }

  function moveItem(list, from, to) {
    if (to < 0 || to >= list.length || from === to) return list.slice();
    const copy = list.slice();
    const [item] = copy.splice(from, 1);
    copy.splice(to, 0, item);
    return copy;
  }

  /** Finds the JSON-schema node for a config path, following $ref and array items. */
  function schemaFor(schema, path) {
    const deref = (n) => (n && n.$ref ? n.$ref.slice(2).split('/').reduce((x, k) => x[k], schema) : n);
    let node = schema;
    for (const key of path.split('.')) {
      node = deref(node);
      if (!node) return null;
      if (node.type === 'array') node = node.items;
      else node = node.properties && node.properties[key];
    }
    return deref(node) || null;
  }

  /** Undo / redo over JSON snapshots. */
  class History {
    constructor(initial, limit = 100) { this.limit = limit; this.stack = [JSON.stringify(initial)]; this.index = 0; }
    get current() { return JSON.parse(this.stack[this.index]); }
    push(state) {
      const text = JSON.stringify(state);
      if (text === this.stack[this.index]) return false;
      this.stack = this.stack.slice(0, this.index + 1);
      this.stack.push(text);
      if (this.stack.length > this.limit) this.stack.shift();
      this.index = this.stack.length - 1;
      return true;
    }
    get canUndo() { return this.index > 0; }
    get canRedo() { return this.index < this.stack.length - 1; }
    undo() { if (this.canUndo) this.index--; return this.current; }
    redo() { if (this.canRedo) this.index++; return this.current; }
    reset(state) { this.stack = [JSON.stringify(state)]; this.index = 0; }
  }

  // ---- colour maths: the same formulas as the Android app, so the preview matches the device ----
  function hexToRgb(hex) {
    const m = /^#([0-9a-f]{6})$/i.exec(hex);
    if (!m) return [0, 0, 0];
    const n = parseInt(m[1], 16);
    return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
  }
  function rgbToHex(rgb) { return '#' + rgb.map((v) => Math.round(Math.max(0, Math.min(255, v))).toString(16).padStart(2, '0')).join('').toUpperCase(); }
  function mix(a, b, f) {
    const x = hexToRgb(a), y = hexToRgb(b);
    return rgbToHex(x.map((v, i) => v + (y[i] - v) * f));
  }
  function luminance(hex) {
    const [r, g, b] = hexToRgb(hex).map((v) => { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); });
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
  }

  /** The colours the app derives from the eight palette colours (mirrors colorSchemeFor in Theme.kt). */
  function derivePalette(p, dark) {
    return {
      primary: p.primary,
      onPrimary: luminance(p.primary) > 0.55 ? '#0B1235' : '#FFFFFF',
      primaryContainer: dark ? mix(p.surfaceVariant, p.primary, 0.12) : mix(p.background, p.primary, 0.12),
      onPrimaryContainer: dark ? mix(p.primary, '#FFFFFF', 0.4) : p.primary,
      secondary: p.secondary,
      background: p.background,
      surface: p.surface,
      surfaceVariant: p.surfaceVariant,
      onBackground: p.onBackground,
      onSurfaceVariant: p.onSurfaceVariant,
      outline: dark ? mix(p.background, p.onBackground, 0.16) : mix(p.background, p.onBackground, 0.10),
      error: p.error,
      wash: dark ? mix(p.background, p.primary, 0.05) : mix(p.background, p.primary, 0.04),
    };
  }

  function activeBanners(cfg, nowMs) {
    return (cfg.banners || []).filter((b) => (!b.startAt || Date.parse(b.startAt) <= nowMs) && (!b.endAt || Date.parse(b.endAt) > nowMs));
  }
  const visibleTabs = (cfg) => cfg.navigation.tabs.filter((t) => t.visible);

  const api = { getPath, setPath, moveItem, schemaFor, History, hexToRgb, rgbToHex, mix, luminance, derivePalette, activeBanners, visibleTabs };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else root.AdminCore = api;
})(typeof globalThis !== 'undefined' ? globalThis : window);
