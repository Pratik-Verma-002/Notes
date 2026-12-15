// Gives (or removes) the administrator role of an existing app account.
//   GOOGLE_APPLICATION_CREDENTIALS=/path/to/service-account.json node backend/scripts/set-admin.js you@example.com
//   ... node backend/scripts/set-admin.js you@example.com --remove
// The service-account key stays on YOUR computer/Termux. It is never part of the app or this repository.
const admin = require('firebase-admin');

async function main() {
  const [email, flag] = process.argv.slice(2);
  if (!email) { console.error('Usage: node set-admin.js <email> [--remove]'); process.exit(1); }
  admin.initializeApp();
  const user = await admin.auth().getUserByEmail(email);
  const claims = { ...(user.customClaims || {}) };
  if (flag === '--remove') delete claims.admin; else claims.admin = true;
  await admin.auth().setCustomUserClaims(user.uid, claims);
  console.log(`${flag === '--remove' ? 'Removed admin from' : 'Made admin:'} ${email} (uid ${user.uid}). Sign out and in again to refresh the token.`);
}
main().catch((e) => { console.error(e.message); process.exit(1); });
