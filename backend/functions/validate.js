// Dependency-free validator for the UI configuration.
// It implements the subset of JSON Schema draft-07 used by ui-config.schema.json (type, enum, pattern, minimum, maximum,
// minLength, maxLength, minItems, maxItems, required, additionalProperties:false, items, properties, $ref) plus a few
// semantic rules. The same file runs in Node (Cloud Functions, tests) and in the browser (admin panel).
// It never evaluates any value from the configuration: data is only compared and measured.

function resolveRef(root, ref) {
  if (!ref.startsWith('#/')) throw new Error('unsupported $ref ' + ref);
  return ref.slice(2).split('/').reduce((node, key) => node[key], root);
}

function typeOk(type, value) {
  switch (type) {
    case 'object': return value !== null && typeof value === 'object' && !Array.isArray(value);
    case 'array': return Array.isArray(value);
    case 'string': return typeof value === 'string';
    case 'boolean': return typeof value === 'boolean';
    case 'integer': return typeof value === 'number' && Number.isInteger(value);
    case 'number': return typeof value === 'number' && Number.isFinite(value);
    default: return false;
  }
}

function check(root, schema, value, path, errors) {
  if (schema.$ref) schema = resolveRef(root, schema.$ref);
  if (schema.type && !typeOk(schema.type, value)) {
    errors.push(`${path || '(root)'}: expected ${schema.type}`);
    return;
  }
  if (schema.enum && !schema.enum.includes(value)) errors.push(`${path}: must be one of ${schema.enum.join(', ')}`);
  if (typeof value === 'string') {
    if (schema.minLength !== undefined && value.length < schema.minLength) errors.push(`${path}: at least ${schema.minLength} characters`);
    if (schema.maxLength !== undefined && value.length > schema.maxLength) errors.push(`${path}: at most ${schema.maxLength} characters`);
    if (schema.pattern && !new RegExp(schema.pattern).test(value)) errors.push(`${path}: invalid format`);
  }
  if (typeof value === 'number') {
    if (schema.minimum !== undefined && value < schema.minimum) errors.push(`${path}: must be >= ${schema.minimum}`);
    if (schema.maximum !== undefined && value > schema.maximum) errors.push(`${path}: must be <= ${schema.maximum}`);
  }
  if (Array.isArray(value)) {
    if (schema.minItems !== undefined && value.length < schema.minItems) errors.push(`${path}: at least ${schema.minItems} items`);
    if (schema.maxItems !== undefined && value.length > schema.maxItems) errors.push(`${path}: at most ${schema.maxItems} items`);
    if (schema.items) value.forEach((item, i) => check(root, schema.items, item, `${path}[${i}]`, errors));
  }
  if (schema.type === 'object') {
    const props = schema.properties || {};
    for (const key of schema.required || []) {
      if (!(key in value)) errors.push(`${path ? path + '.' : ''}${key}: required`);
    }
    for (const key of Object.keys(value)) {
      if (props[key]) check(root, props[key], value[key], path ? `${path}.${key}` : key, errors);
      else if (schema.additionalProperties === false) errors.push(`${path ? path + '.' : ''}${key}: unknown property`);
    }
  }
}

// Icons that make sense for each navigation tab.
const TAB_ICONS = {
  home: ['home', 'dashboard', 'notes'],
  folders: ['folder', 'folder_open', 'collections'],
  favorites: ['star', 'favorite', 'bookmark'],
  more: ['menu', 'settings', 'more_horiz'],
};

function semanticErrors(cfg) {
  const errors = [];
  const tabs = cfg && cfg.navigation && Array.isArray(cfg.navigation.tabs) ? cfg.navigation.tabs : [];
  const ids = tabs.map((t) => t && t.id);
  if (new Set(ids).size !== ids.length) errors.push('navigation.tabs: each tab may appear only once');
  const home = tabs.find((t) => t && t.id === 'home');
  if (!home) errors.push('navigation.tabs: the Home tab is required');
  else if (!home.visible) errors.push('navigation.tabs: the Home tab cannot be hidden');
  tabs.forEach((t, i) => {
    if (t && TAB_ICONS[t.id] && !TAB_ICONS[t.id].includes(t.icon)) {
      errors.push(`navigation.tabs[${i}].icon: "${t.icon}" is not available for the ${t.id} tab`);
    }
  });
  const banners = Array.isArray(cfg && cfg.banners) ? cfg.banners : [];
  const bannerIds = banners.map((b) => b && b.id);
  if (new Set(bannerIds).size !== bannerIds.length) errors.push('banners: ids must be unique');
  banners.forEach((b, i) => {
    if (b && b.startAt && b.endAt && Date.parse(b.endAt) <= Date.parse(b.startAt)) errors.push(`banners[${i}]: endAt must be after startAt`);
    if (b && b.actionUrl && !b.actionLabel) errors.push(`banners[${i}]: actionUrl needs an actionLabel`);
  });
  return errors;
}

function validateUiConfig(schema, cfg) {
  const errors = [];
  check(schema, schema, cfg, '', errors);
  if (errors.length === 0) errors.push(...semanticErrors(cfg));
  return { valid: errors.length === 0, errors };
}

const api = { validateUiConfig, TAB_ICONS };
if (typeof module !== 'undefined' && module.exports) module.exports = api;
else (typeof globalThis !== 'undefined' ? globalThis : window).UiConfigValidator = api;
