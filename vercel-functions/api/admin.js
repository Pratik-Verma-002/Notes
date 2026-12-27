'use strict';
// POST /api/admin  (administrators only; same origin as /admin/, so no CORS is opened)
const { handleAdmin } = require('../lib/admin.js');
const { deps } = require('../lib/runtime.js');

module.exports = async (req, res) => {
  res.setHeader('Cache-Control', 'no-store');
  const r = await handleAdmin({ method: req.method, headers: req.headers, body: req.body }, deps());
  res.status(r.status).json(r.json);
};
