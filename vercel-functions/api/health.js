'use strict';
// GET /api/health  Is the server set up? Says which Firebase project its key belongs to. No secrets are returned.
const { cors } = require('../lib/cors.js');
const { serviceAccount } = require('../lib/account.js');

module.exports = async (req, res) => {
  if (cors(req, res)) return;
  try {
    res.status(200).json({ ok: true, projectId: serviceAccount().project_id, redis: !!process.env.REDIS_URL });
  } catch (e) {
    res.status(200).json({ ok: false, error: e.message });
  }
};
