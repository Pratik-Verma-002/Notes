'use strict';
// POST /api/admin  (administrators only): releases, users, verified badge, ban.
const { handleAdmin } = require('../lib/admin.js');
const { cors } = require('../lib/cors.js');
const { deps } = require('../lib/runtime.js');

module.exports = async (req, res) => {
  if (cors(req, res)) return;
  const r = await handleAdmin({ method: req.method, headers: req.headers, body: req.body }, deps());
  res.status(r.status).json(r.json);
};
