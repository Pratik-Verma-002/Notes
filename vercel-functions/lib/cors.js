'use strict';
// The admin website lives on a different address. Access is controlled by the Bearer token (there are no cookies),
// so the calling origin is echoed back; a blocked origin would only show up as an unexplained "Failed to fetch".
/** Sets CORS headers. Returns true when the request was a preflight and is already answered. */
function cors(req, res) {
  res.setHeader('Vary', 'Origin');
  res.setHeader('Cache-Control', 'no-store');
  res.setHeader('Access-Control-Allow-Origin', req.headers.origin || '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type');
  if (req.method === 'OPTIONS') {
    res.status(204).end();
    return true;
  }
  return false;
}

/** Every failure still answers with JSON and CORS headers, so the website can show the reason. */
function guard(res, error) {
  const known = typeof error.status === 'number';
  if (!known) console.error(error);
  res.status(known ? error.status : 500).json({ error: known ? error.message : 'The server crashed. See the function log in Vercel.' });
}

module.exports = { cors, guard };
