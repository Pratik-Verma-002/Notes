// Copies the shared schema/validator/defaults into the places that need them (functions deploy and the admin site).
// Run after editing anything in backend/shared:  node backend/scripts/sync-shared.js
const fs = require('node:fs');
const path = require('node:path');
const root = path.join(__dirname, '..');
const files = ['ui-config.schema.json', 'validate.js', 'default-ui-config.json'];
const targets = [path.join(root, 'functions'), path.join(root, 'admin'), path.join(root, '..', 'app', 'src', 'test', 'resources')];
for (const t of targets) {
  fs.mkdirSync(t, { recursive: true });
  for (const f of files) {
    if (t.endsWith('resources') && f !== 'default-ui-config.json') continue; // the Android tests only need the defaults
    fs.copyFileSync(path.join(root, 'shared', f), path.join(t, f));
  }
}
console.log('shared files synced to', targets.map((t) => path.relative(process.cwd(), t)).join(', '));
