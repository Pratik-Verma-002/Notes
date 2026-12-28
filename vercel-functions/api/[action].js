'use strict';
// Dynamic UI engine actions used by the admin website (publish, rollback, schedule, test devices ...).
// Files with their own name in this folder (admin, version, livekit-token) take priority over this route.
const { cors } = require('../lib/cors.js');
const { handleUi } = require('../lib/ui-actions.js');
const { uiDeps } = require('../lib/runtime.js');

module.exports = async (req, res) => {
  if (cors(req, res)) return;
  const r = await handleUi({ method: req.method, action: req.query.action, headers: req.headers, body: req.body }, uiDeps());
  res.status(r.status).json(r.json);
};
