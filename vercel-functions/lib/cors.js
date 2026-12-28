'use strict';
// The admin website is hosted on its own address, so the admin APIs allow exactly that origin (and no other).
const DEFAULT_ORIGIN = 'https://cwp-notes-admin.vercel.app';

/** Sets CORS headers. Returns true when the request has already been answered (preflight or foreign origin). */
function cors(req, res, env = process.env) {
  const allowed = String(env.ADMIN_ORIGIN || DEFAULT_ORIGIN).split(',').map((s) => s.trim().replace(/\/$/, ''));
  const origin = req.headers.origin;
  res.setHeader('Vary', 'Origin');
  res.setHeader('Cache-Control', 'no-store');
  if (!allowed.includes(origin)) {
    res.status(403).json({ error: 'This website is not allowed to use the admin API. Set ADMIN_ORIGIN.' });
    return true;
  }
  res.setHeader('Access-Control-Allow-Origin', origin);
  res.setHeader('Access-Control-Allow-Methods', 'POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type');
  if (req.method === 'OPTIONS') {
    res.status(204).end();
    return true;
  }
  return false;
}

module.exports = { cors };
