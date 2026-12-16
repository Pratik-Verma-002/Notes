'use strict';
const { authorizeJoin, CallError, HTTP_STATUS } = require('./calls.js');

const CALL_ID = /^[A-Za-z0-9_-]{8,64}$/;

/**
 * POST { callId } with `Authorization: Bearer <Firebase ID token>`  ->  { token, url }.
 * Everything that talks to Firebase or LiveKit comes in through `deps`, so this is testable without either:
 *   verifyIdToken(idToken) -> { uid }      getCall(callId) -> call data | null      mintToken(uid, room) -> { token, url }
 */
async function handle({ method, headers, body }, deps) {
  try {
    if (method !== 'POST') return { status: 405, json: { error: 'Use POST.' } };
    const auth = String((headers && (headers.authorization || headers.Authorization)) || '');
    const idToken = auth.startsWith('Bearer ') ? auth.slice(7).trim() : '';
    if (!idToken) throw new CallError('unauthenticated', 'Missing sign-in token.');

    let decoded;
    try { decoded = await deps.verifyIdToken(idToken); } catch (e) { throw new CallError('unauthenticated', 'Invalid or expired sign-in.'); }

    const callId = body && body.callId;
    if (typeof callId !== 'string' || !CALL_ID.test(callId)) throw new CallError('invalid-argument', 'Bad call id.');

    authorizeJoin(await deps.getCall(callId), decoded.uid);
    return { status: 200, json: await deps.mintToken(decoded.uid, callId) };
  } catch (e) {
    if (e instanceof CallError) return { status: HTTP_STATUS[e.code] || 400, json: { error: e.message } };
    console.error(e);
    return { status: 500, json: { error: 'Could not start the call.' } };
  }
}

module.exports = { handle };
