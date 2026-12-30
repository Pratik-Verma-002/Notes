'use strict';
// POST /api/admin  (administrators only): releases, users, verified badge, ban.
const { cors, guard } = require('../lib/cors.js');

module.exports = async (req, res) => {
  if (cors(req, res)) return;
  try {
    const { handleAdmin } = require('../lib/admin.js');
    const { deps } = require('../lib/runtime.js');
    const r = await handleAdmin({ method: req.method, headers: req.headers, body: req.body }, deps());
    res.status(r.status).json(r.json);
  } catch (e) { guard(res, e); }
};
