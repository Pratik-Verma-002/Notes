'use strict';
// GET /api/version  (public update manifest, cached in Redis)
const { handleVersion } = require('../lib/admin.js');
const { deps } = require('../lib/runtime.js');

module.exports = async (req, res) => {
  const r = await handleVersion({ method: req.method }, deps());
  res.setHeader('Cache-Control', 'no-store');
  if (r.cache) res.setHeader('X-Cache', r.cache);
  res.status(r.status).json(r.json);
};
