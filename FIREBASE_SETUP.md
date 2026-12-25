# Firebase setup for Login, Private Space and Private Chat

The app uses the existing Firebase project (`notes-app-bycwp`). `app/google-services.json` is included; commit it with the
project. It holds client configuration, not secrets. Restrict its API key in Google Cloud Console
(APIs & Services > Credentials) to the package `app.notes.secret.cwp` and your debug and release SHA-1.

## One-time console steps
1. **Authentication > Sign-in method:** enable **Email/Password**.
2. **Firestore Database:** create a database (production mode).
3. **Firestore > Rules:** paste `firebase/firestore.rules` and **Publish**. (Or `firebase deploy --only firestore:rules`.)
4. **Storage is not used.** Firebase carries only sign-in (Authentication) and the live chat (Firestore). Photos, videos, audio, files and all backups go through Google Drive, so you do not need to create a Storage bucket.
5. *(Recommended)* **App Check:** enable Play Integrity for the app and enforce it for Firestore and Authentication.
   This is the main protection against scripted abuse of the public username-availability lookup.

If a screen says *"The server rejected this request"*, the rules in step 3 were not published.

## Data model
| Path | Contents | Who can access |
|---|---|---|
| `usernames/{name}` | `{uid}`; claimed once at signup | single-document `get` is public (signup availability check); no listing |
| `users/{uid}` | `email`, `createdAt` | owner only |
| `profiles/{uid}` | `fullName`, `username`, `photoUrl` | signed-in users, one document at a time (no listing) |
| `chats/{uidA_uidB}` | `participants`, `lastMessage`, `unread`, pin/mute/archive lists | the two participants |
| `chats/{id}/messages/{id}` | text, reply, reactions, `deliveredAt`, `readAt` | the two participants |

The Private Space passcode is **never** sent to Firebase. It exists only on the phone (PBKDF2 verifier sealed by an
Android Keystore key).

## Manual test with two accounts
1. Install on two phones (or phone + emulator). Create accounts `alice` and `bob`.
2. On both: drawer > Fingerprint > scan fingerprint > create the 6-digit passcode.
3. On alice: **+** > search `bob` > Message > send. On bob it appears live; open it and alice sees the double tick turn blue.
4. Long-press a message: react, reply, copy; on your own messages also edit and delete.
5. Put the app in the background and return: the Private Space is locked and asks for fingerprint + passcode again.
6. Enter a wrong passcode 3 times: the keypad locks for 30 s, then longer after more mistakes.
7. "Forgot passcode?" asks for the account password, then lets you create a new passcode.

## Not built yet
Voice/video calls (WebRTC + Firebase signalling + a TURN server whose credentials are fetched from a backend, never
stored in the app), images/video/voice/documents in chat, groups, status/stories, block and report, typing and online
indicators, push notifications (FCM), Cloud Functions (server-side checks, cleanup), forwarding and multi-select, and
end-to-end encryption. Messages are protected by access rules and TLS only.
