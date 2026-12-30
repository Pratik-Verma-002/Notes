// Draws a phone preview of the Notes App from a UI configuration. Everything on screen is derived from the config
// (colours, radius, spacing, type, nav tabs, visibility, banners): nothing is hardcoded to a particular value.
const Core = globalThis.AdminCore;

export const DEVICES = {
  small: { w: 360, h: 640, label: 'Small  360 × 640' },
  medium: { w: 390, h: 844, label: 'Medium  390 × 844' },
  large: { w: 430, h: 932, label: 'Large  430 × 932' },
};

const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
// Single quotes only: these names go inside a double-quoted style="..." attribute.
const FAMILIES = {
  default: "Roboto,system-ui,-apple-system,'Segoe UI',sans-serif",
  serif: "Georgia,'Times New Roman',serif",
  monospace: 'ui-monospace,Menlo,Consolas,monospace',
  cursive: "'Comic Sans MS','Brush Script MT',cursive",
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
  { t: 'Project Ideas', b: 'Build something amazing together!', color: 0, age: '2 min ago', pinned: true },
  { t: 'Shopping List', b: '• Milk\n• Bread\n• Eggs', color: 1, age: '5 min ago' },
  { t: 'Study Plan', b: '• Kotlin\n• Compose\n• Firebase', color: 2, age: '10 min ago' },
  { t: 'Travel Plans', b: 'Explore new destinations', color: 4, age: '1 hour ago' },
];

const svg = (d, size = 16) => `<svg viewBox="0 0 24 24" width="${size}" height="${size}" fill="currentColor" aria-hidden="true"><path d="${d}"/></svg>`;
const PIN = 'M16 3l-1 1v5l3 4v2h-5v6l-1 1-1-1v-6H6v-2l3-4V4L8 3z';
const CLOCK = 'M12 2a10 10 0 100 20 10 10 0 000-20zm1 11H7v-2h4V6h2z';

function statusBar() {
  return `<div class="pv-status"><span>9:41</span><span>${svg('M2 20h3v-4H2zm5 0h3v-8H7zm5 0h3V8h-3zm5 0h3V4h-3z', 14)}${svg('M12 4C7 4 3 6 0 9l12 13L24 9c-3-3-7-5-12-5z', 14)}${svg('M4 7h14v10H4zm15 3h2v4h-2z', 16)}</span></div>`;
}

function banners(cfg) {
  return Core.activeBanners(cfg, Date.now()).slice(0, 1).map((b) => {
    const tint = b.style === 'success' ? '#1FA971' : b.style === 'warning' ? 'var(--secondary)' : 'var(--primary)';
    return `<div class="pv-banner" style="--tint:${tint}"><div><div>${esc(b.message)}</div>${b.actionLabel && b.actionUrl ? `<b>${esc(b.actionLabel)}</b>` : ''}</div>${b.dismissible ? '<span class="pv-x">✕</span>' : ''}</div>`;
  }).join('');
}

const TAB_SCREEN = { home: 'home', folders: 'folders', favorites: 'favorites', more: 'drawer' };

// The app's floating capsule bar.
function nav(cfg, selectedId) {
  const tabs = Core.visibleTabs(cfg);
  const items = tabs.map((t) => `<div data-go="${TAB_SCREEN[t.id] || 'home'}" class="pv-tab ${t.id === selectedId ? 'on' : ''}">${icon(t.icon, 23)}${cfg.navigation.showLabels ? `<small>${esc(t.label)}</small>` : ''}</div>`).join('');
  return `<div class="pv-nav ${cfg.navigation.style}">${items}</div>`;
}

function homeScreen(cfg) {
  const h = cfg.home;
  // The app's note colours (they have separate dark shades) are CSS classes c0..c5.
  const cards = SAMPLE_NOTES.map((n) => `<div data-go="editor" class="pv-card ${h.cardStyle} c${n.color}"><b>${esc(n.t)}</b><p>${esc(n.b)}</p>`
    + `<div class="pv-meta">${svg(CLOCK, 13)}<small>${n.age}</small><span class="${n.pinned ? 'pinned' : ''}">${svg(PIN, 17)}</span></div></div>`).join('');
  return `
    ${statusBar()}
    <div class="pv-body">
      ${banners(cfg)}
      <div class="pv-head"><h1>${esc(h.title)}</h1>${h.showLogo ? '<img data-go="drawer" src="logo.png" alt="Menu">' : `<span data-go="drawer" class="pv-ico">${icon('menu', 26)}</span>`}</div>
      ${h.showSearch ? `<div class="pv-search">${icon('search', 20)}<span>${esc(h.searchPlaceholder)}</span></div>` : ''}
      ${h.showFolderChips ? '<div class="pv-chips"><i class="on">All</i><i>Personal</i><i>Work</i><i>Study</i></div>' : ''}
      <div class="pv-grid ${h.layout}">${cards}</div>
    </div>
    ${h.showFab ? `<div data-go="editor" class="pv-fab">${icon('plus', 28)}</div>` : ''}
    ${nav(cfg, 'home')}`;
}

function settingsScreen(cfg) {
  const v = cfg.visibility, f = cfg.flags;
  const row = (ic, t, val = '', go = '') => `<div class="pv-row"${go ? ` data-go="${go}"` : ''}><span class="pv-tile">${icon(ic, 20)}</span><span>${t}</span><em>${val}</em><u>›</u></div>`;
  const group = (title, rows) => `<h2>${title}</h2><div class="pv-group">${rows}</div>`;
  return `
    ${statusBar()}
    <div class="pv-body">
      <div class="pv-head"><h1>Settings</h1></div>
      ${v.settingsSearch ? `<div class="pv-search">${icon('search', 20)}<span>Search settings…</span></div>` : ''}
      ${group('Account', row('settings', 'Profile & Account') + row('fingerprint', 'Privacy & Security'))}
      ${group('App Settings', row('star', 'Appearance', 'Light') + row('menu', 'Font Size', 'Medium'))}
      ${v.settingsCloudBackup && f.driveBackup ? group('Cloud & Backup', row('cloud', 'Google Drive', 'Connected', 'cloud')) : ''}
      ${v.settingsAbout ? group('About', row('info', 'About App', '1.0', 'about')) : ''}
    </div>
    ${nav(cfg, 'more')}`;
}

const DRAWER_SCREEN = { Home: 'home', Folders: 'folders', Favorites: 'favorites', Archive: 'archive', Trash: 'trash', Fingerprint: 'settings', 'Cloud & Backup': 'cloud', Settings: 'settings', 'Help & Support': 'help', 'About App': 'about' };

function drawerScreen(cfg) {
  const v = cfg.visibility, f = cfg.flags;
  const item = (ic, t, on = false) => `<div data-go="${DRAWER_SCREEN[t] || 'home'}" class="pv-ditem ${on ? 'on' : ''}">${icon(ic, 22)}<span>${t}</span></div>`;
  return `
    ${statusBar()}
    <div class="pv-drawer">
      <div class="pv-who"><div class="pv-avatar">P</div><b>Your Name</b><small>you@example.com</small></div>
      ${item('home', 'Home', true)}${item('folder', 'Folders')}${item('star', 'Favorites')}${item('folder_open', 'Archive')}${item('trash', 'Trash')}
      ${v.drawerFingerprint && f.privateSpace ? item('fingerprint', 'Fingerprint') : ''}
      <hr>
      ${v.drawerCloudBackup && f.driveBackup ? item('cloud', 'Cloud & Backup') : ''}${item('settings', 'Settings')}
      ${v.drawerHelp ? item('help', 'Help & Support') : ''}${v.drawerAbout ? item('info', 'About App') : ''}
    </div>`;
}

// Simple screens for the other places in the app.
function subScreen(cfg, title, body, tab) {
  return `${statusBar()}<div class="pv-body"><div class="pv-head"><span data-go="home" class="pv-back">${svg('M20 11H8l5-5-1.5-1.5L4 12l7.5 7.5L13 18l-5-5h12z', 24)}</span><h1>${title}</h1></div>${body}</div>${tab ? nav(cfg, tab) : ''}`;
}
const empty = (text) => `<div class="pv-empty">${text}</div>`;
const rows = (items) => `<div class="pv-group">${items.map(([ic, t]) => `<div class="pv-row"><span class="pv-tile">${icon(ic, 20)}</span><span>${t}</span><u>›</u></div>`).join('')}</div>`;

const SUB_SCREENS = {
  folders: (cfg) => subScreen(cfg, 'Folders', rows([['folder', 'Personal'], ['folder', 'Work'], ['folder', 'Study']]), 'folders'),
  favorites: (cfg) => subScreen(cfg, 'Favorites', `<div class="pv-grid ${cfg.home.layout}"><div data-go="editor" class="pv-card ${cfg.home.cardStyle} c0"><b>Project Ideas</b><p>Build something amazing together!</p></div></div>`, 'favorites'),
  editor: (cfg) => subScreen(cfg, '', '<div class="pv-note-title">Project Ideas</div><div class="pv-note-body">Build something amazing together!\n\n• Sketch the first screen\n• Ask friends for feedback</div>'),
  archive: (cfg) => subScreen(cfg, 'Archive', empty('Archived notes appear here.')),
  trash: (cfg) => subScreen(cfg, 'Trash', empty('Trash is empty.')),
  cloud: (cfg) => subScreen(cfg, 'Cloud & Backup', rows([['cloud', 'Google Drive'], ['cloud', 'Back up now'], ['folder', 'Your backups']])),
  help: (cfg) => subScreen(cfg, 'Help & Support', rows([['help', 'Common questions'], ['info', 'Contact support']])),
  about: (cfg) => subScreen(cfg, 'About', empty('Notes App<br>Version 1.0')),
};

// The app plays its splash video first; the configured splash is only shown if a phone cannot play the video.
function splashScreen() {
  return '<div data-go="home" class="pv-splash"><video src="splash.mp4" autoplay muted loop playsinline></video></div>';
}

export function renderPreview(host, cfg, { screen = 'home', dark = false, device = 'medium', maxHeight = 0, onNavigate = null } = {}) {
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
  const body = { home: homeScreen, settings: settingsScreen, drawer: drawerScreen, splash: splashScreen, ...SUB_SCREENS }[screen] || homeScreen;
  host.classList.add('pv-host');
  host.innerHTML = `<div class="pv-scale"><div class="pv-phone ${dark ? 'dark' : ''}" style="width:${dev.w}px;height:${dev.h}px;font-family:${FAMILIES[cfg.typography.fontFamily] || FAMILIES.default};${style}">${body(cfg)}</div></div>`;
  const avail = host.clientWidth ? host.clientWidth - 10 : dev.w; // 10px: the phone's frame
  let k = Math.min(1, avail / dev.w);
  if (maxHeight) k = Math.min(k, maxHeight / dev.h);
  const scaleBox = host.firstElementChild;
  scaleBox.style.width = `${dev.w * k}px`;
  scaleBox.style.height = `${dev.h * k}px`;
  scaleBox.firstElementChild.style.transform = `scale(${k})`;
  host.onclick = onNavigate && ((event) => {
    const target = event.target.closest('[data-go]');
    if (target) onNavigate(target.dataset.go);
    // Tapping beside the open side menu closes it.
    else if (screen === 'drawer' && event.target.closest('.pv-phone') && !event.target.closest('.pv-drawer')) onNavigate('home');
  });
}
