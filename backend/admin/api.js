// The one place that talks to the notes-functions server.
export const API = 'https://notes-functions.vercel.app/api';

const UNREACHABLE = 'Cannot reach the server (notes-functions.vercel.app). Check that its latest deployment succeeded in Vercel.';

export async function callApi(auth, path, body, signal) {
  const user = auth.currentUser;
  if (!user) throw new Error('Sign in first.');
  for (let attempt = 0; ; attempt++) {
    let response;
    try {
      response = await fetch(`${API}/${path}`, {
        method: 'POST', signal,
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${await user.getIdToken(attempt > 0)}` },
        body: JSON.stringify(body),
      });
    } catch (e) {
      if (e.name === 'AbortError') throw e;
      throw new Error(UNREACHABLE);
    }
    // An old token is renewed once without asking the person to sign in again.
    if (response.status === 401 && attempt === 0) continue;
    const result = await response.json().catch(() => null);
    if (!result) throw new Error(`The server answered ${response.status} without details. Check the deployment in Vercel.`);
    if (!response.ok) throw new Error(result.error || `Server error ${response.status}`);
    return result.data ?? result;
  }
}

/** Returns a message when the server is not ready for this website, else ''. */
export async function serverProblem(projectId) {
  try {
    const response = await fetch(`${API}/health`);
    if (!response.ok) return `The server has no health check yet (HTTP ${response.status}). Apply the latest patch and redeploy notes-functions with Root Directory "vercel-functions".`;
    const health = await response.json();
    if (!health.ok) return health.error;
    if (health.projectId !== projectId) return `Server setup: Vercel has the key of Firebase project "${health.projectId}", but this website uses "${projectId}". Replace FIREBASE_SERVICE_ACCOUNT and redeploy.`;
    return '';
  } catch {
    return UNREACHABLE;
  }
}
