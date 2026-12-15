// Draws a phone preview of the Notes App from a UI configuration. Everything on screen is derived from the config
// (colours, radius, spacing, type, nav tabs, visibility, banners): nothing is hardcoded to a particular value.
const Core = globalThis.AdminCore;

export const DEVICES = {
  small: { w: 360, h: 640, label: 'Small  360 × 640' },
  medium: { w: 390, h: 844, label: 'Medium  390 × 844' },
  large: { w: 430, h: 932, label: 'Large  430 × 932' },
};

const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const FAMILIES = {
  default: 'system-ui,-apple-system,"Segoe UI",Roboto,sans-serif',
  serif: 'Georgia,"Times New Roman",serif',
  monospace: 'ui-monospace,Menlo,Consolas,monospace',
  cursive: '"Comic Sans MS","Brush Script MT",cursive',
};

const ICONS = {
  home: '<path d="M3 11l9-8 9 8"/><path d="M5 10v10h5v-6h4v6h5V10"/>',
  dashboard: '<rect x="3" y="3" width="8" height="10" rx="1"/><rect x="13" y="3" width="8" height="6" rx="1"/><rect x="13" y="11" width="8" height="10" rx="1"/><rect x="3" y="15" width="8" height="6" rx="1"/>',
  notes: '<path d="M6 3h9l4 4v14H6z"/><path d="M9 12h7M9 16h7"/>',
  folder: '<path d="M3 6a1 1 0 0 1 1-1h5l2 2h9a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1z"/>',
  folder_open: '<path d="M3 8V6a1 1 0 0 1 1-1h5l2 2h8a1 1 0 0 1 1 1v2"/><path d="M3 19l3-9h16l-3 9z"/>',
  collections: '<rect x="3" y="7" width="14" height="14" rx="1"/><path d="M7 3h14v14"/>',
  star: '<path d="M12 3l2.8 5.8 6.2.9-4.5 4.4 1.1 6.2L12 17.3 6.4 20.3l1.1-6.2L3 9.7l6.2-.9z"/>',
  favorite: '<path d="M12 20s-8-5-8-11a4.5 4.5 0 0 1 8-2.5A4.5 4.5 0 0 1 20 9c0 6-8 11-8 11z"/>',
  bookmark: '<path d="M6 3h12v18l-6-4-6 4z"/>',
  menu: '<path d="M4 7h16M4 12h16M4 17h16"/>',
  settings: '<circle cx="12" cy="12" r="3"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3M5 5l2 2M17 17l2 2M19 5l-2 2M7 17l-2 2"/>',
  more_horiz: '<circle cx="5" cy="12" r="1.5"/><circle cx="12" cy="12" r="1.5"/><circle cx="19" cy="12" r="1.5"/>',
  search: '<circle cx="11" cy="11" r="7"/><path d="M20 20l-4-4"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  trash: '<path d="M5 7h14M9 7V4h6v3M7 7l1 13h8l1-13"/>',
  fingerprint: '<path d="M6 10a6 6 0 0 1 12 0v3M9 20c1-2 1-4 1-7a2 2 0 0 1 4 0c0 3 0 6 2 8M4 14c0 3 1 5 2 6"/>',
  cloud: '<path d="M7 18a4 4 0 0 1-.5-8A6 6 0 0 1 18 9a4.5 4.5 0 0 1-.5 9z"/>',
  help: '<circle cx="12" cy="12" r="9"/><path d="M9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.7.4-1 .9-1 1.7M12 17h.01"/>',
  info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5h.01"/>',
};
const icon = (name, size = 22) => `<svg viewBox="0 0 24 24" width="${size}" height="${size}" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${ICONS[name] || ICONS.home}</svg>`;

const SAMPLE_NOTES = [
  { t: 'Project Ideas', b: 'Build something amazing together!', bg: '#FFFFFF', age: '2 min ago' },
  { t: 'Shopping List', b: '• Milk\n• Bread\n• Eggs', bg: '#FFF4D6', age: '5 min ago' },
  { t: 'Study Plan', b: '• Kotlin\n• Compose\n• Firebase', bg: '#E5F1FF', age: '10 min ago' },
  { t: 'Travel Plans', b: 'Explore new destinations', bg: '#FFFFFF', age: '1 hour ago' },
];

function statusBar() { return '<div class="pv-status"><span>9:41</span><span>▂▄▆ ◔ ▮</span></div>'; }

function banners(cfg) {
  return Core.activeBanners(cfg, Date.now()).slice(0, 1).map((b) => {
    const tint = b.style === 'success' ? '#1FA971' : b.style === 'warning' ? 'var(--secondary)' : 'var(--primary)';
    return `<div class="pv-banner" style="--tint:${tint}"><div><div>${esc(b.message)}</div>${b.actionLabel && b.actionUrl ? `<b>${esc(b.actionLabel)}</b>` : ''}</div>${b.dismissible ? '<span class="pv-x">✕</span>' : ''}</div>`;
  }).join('');
}

function nav(cfg, selectedId) {
  const tabs = Core.visibleTabs(cfg);
  const items = tabs.map((t) => `<div class="pv-tab ${t.id === selectedId ? 'on' : ''}">${icon(t.icon, 22)}${cfg.navigation.showLabels ? `<small>${esc(t.label)}</small>` : ''}</div>`).join('');
  return `<div class="pv-nav ${cfg.navigation.style}">${items}</div>`;
}

function homeScreen(cfg) {
  const h = cfg.home;
  const cards = SAMPLE_NOTES.map((n) => `<div class="pv-card ${h.cardStyle}" style="background:${n.bg}"><b>${esc(n.t)}</b><p>${esc(n.b)}</p><small>${n.age}</small></div>`).join('');
  return `
    ${statusBar()}
    <div class="pv-body">
      ${banners(cfg)}
      <div class="pv-head"><h1>${esc(h.title)}</h1>${h.showLogo ? '<img src="logo.png" alt="">' : `<span class="pv-ico">${icon('menu')}</span>`}</div>
      ${h.showSearch ? `<div class="pv-search">${icon('search', 18)}<span>${esc(h.searchPlaceholder)}</span></div>` : ''}
      ${h.showFolderChips ? '<div class="pv-chips"><i class="on">All</i><i>Personal</i><i>Work</i><i>Study</i></div>' : ''}
      <div class="pv-grid ${h.layout}">${cards}</div>
    </div>
    ${h.showFab ? `<div class="pv-fab">${icon('plus', 26)}</div>` : ''}
    ${nav(cfg, 'home')}`;
}

function settingsScreen(cfg) {
  const v = cfg.visibility, f = cfg.flags;
  const row = (ic, t, val = '') => `<div class="pv-row"><span class="pv-tile">${icon(ic, 20)}</span><span>${t}</span><em>${val}</em></div>`;
  return `
    ${statusBar()}
    <div class="pv-body">
      <div class="pv-head"><h1>Settings</h1></div>
      ${v.settingsSearch ? `<div class="pv-search">${icon('search', 18)}<span>Search settings…</span></div>` : ''}
      <h2>Account</h2>${row('settings', 'Profile & Account')}${row('fingerprint', 'Privacy & Security')}
      <h2>App Settings</h2>${row('star', 'Appearance', 'Light Mode')}${row('menu', 'Font Size', 'Medium')}
      ${v.settingsCloudBackup && f.driveBackup ? `<h2>Cloud & Backup</h2>${row('cloud', 'Google Drive', 'Connected')}${row('settings', 'Auto Sync')}` : ''}
      ${v.settingsAbout ? `<h2>About</h2>${row('info', 'About App', 'Version 1.0')}` : ''}
    </div>
    ${nav(cfg, 'more')}`;
}

function drawerScreen(cfg) {
  const v = cfg.visibility, f = cfg.flags;
  const item = (ic, t, on = false) => `<div class="pv-ditem ${on ? 'on' : ''}">${icon(ic, 22)}<span>${t}</span></div>`;
  return `
    ${statusBar()}
    <div class="pv-drawer">
      <div class="pv-who"><div class="pv-avatar">R</div><b>Rahul Sharma</b><small>rahul@example.com</small></div>
      ${item('home', 'Home', true)}${item('folder', 'Folders')}${item('star', 'Favorites')}${item('folder_open', 'Archive')}${item('trash', 'Trash')}
      ${v.drawerFingerprint && f.privateSpace ? item('fingerprint', 'Fingerprint') : ''}
      <hr>
      ${v.drawerCloudBackup && f.driveBackup ? item('cloud', 'Cloud & Backup') : ''}${item('settings', 'Settings')}
      ${v.drawerHelp ? item('help', 'Help & Support') : ''}${v.drawerAbout ? item('info', 'About App') : ''}
    </div>`;
}

function splashScreen(cfg) {
  const s = cfg.splash;
  const dark = Core.luminance(s.background) < 0.5;
  return `<div class="pv-splash" style="background:${esc(s.background)};color:${dark ? '#fff' : '#0B1235'}"><img src="logo.png" alt=""><h1>${esc(s.title)}</h1><p>${esc(s.tagline)}</p>${s.enabled ? '' : '<small>(splash is switched off)</small>'}</div>`;
}

export function renderPreview(host, cfg, { screen = 'home', dark = false, device = 'medium', maxHeight = 0 } = {}) {
  const C = Core.derivePalette(dark ? cfg.theme.dark : cfg.theme.light, dark);
  const dev = DEVICES[device] || DEVICES.medium;
  const anim = cfg.animations.enabled ? `${(0.25 / cfg.animations.speed).toFixed(2)}s` : '0s';
  const vars = {
    primary: C.primary, onPrimary: C.onPrimary, pc: C.primaryContainer, onpc: C.onPrimaryContainer, secondary: C.secondary,
    bg: C.background, surface: C.surface, variant: C.surfaceVariant, onbg: C.onBackground, onvar: C.onSurfaceVariant,
    outline: C.outline, wash: C.wash, r: cfg.shapes.cornerScale, s: cfg.spacing.scale, fs: cfg.typography.fontScale,
    elev: cfg.shapes.cardElevation, anim,
  };
  const style = Object.entries(vars).map(([k, v]) => `--${k}:${v}`).join(';');
  const body = { home: homeScreen, settings: settingsScreen, drawer: drawerScreen, splash: splashScreen }[screen] || homeScreen;
  host.classList.add('pv-host');
  host.innerHTML = `<div class="pv-scale"><div class="pv-phone ${dark ? 'dark' : ''}" style="width:${dev.w}px;height:${dev.h}px;font-family:${FAMILIES[cfg.typography.fontFamily] || FAMILIES.default};${style}">${body(cfg)}</div></div>`;
  const avail = host.clientWidth || dev.w;
  let k = Math.min(1, avail / dev.w);
  if (maxHeight) k = Math.min(k, maxHeight / dev.h);
  const scaleBox = host.firstElementChild;
  scaleBox.style.width = `${dev.w * k}px`;
  scaleBox.style.height = `${dev.h * k}px`;
  scaleBox.firstElementChild.style.transform = `scale(${k})`;
}
