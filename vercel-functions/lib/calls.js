'use strict';
// Call authorisation. Pure (no Firebase / LiveKit imports) so it is unit-tested locally.
class CallError extends Error {
  constructor(code, message) { super(message); this.code = code; }
}

const LIVE_STATUSES = ['ringing', 'accepted'];
const HTTP_STATUS = {
  'invalid-argument': 400, unauthenticated: 401, 'permission-denied': 403,
  'not-found': 404, 'failed-precondition': 409,
};

/** Only the caller and callee of a call that is still ringing or accepted may join its LiveKit room. */
function authorizeJoin(call, uid) {
  if (!uid) throw new CallError('unauthenticated', 'Sign in first.');
  if (!call) throw new CallError('not-found', 'Call not found.');
  if (call.callerId !== uid && call.calleeId !== uid) throw new CallError('permission-denied', 'Not part of this call.');
  if (!LIVE_STATUSES.includes(call.status)) throw new CallError('failed-precondition', 'This call has ended.');
}

module.exports = { authorizeJoin, CallError, HTTP_STATUS };
