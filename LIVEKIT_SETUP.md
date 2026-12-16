# Calls (LiveKit Cloud + Vercel) and chat attachments: setup

No Firebase Cloud Functions / Blaze plan is needed for calls. The token service is a Vercel project in `vercel-functions/`.

## 1. LiveKit Cloud (once)
Create a project at https://cloud.livekit.io and copy the **WebSocket URL** (`wss://<name>.livekit.cloud`), **API Key** and **API Secret**.

## 2. Vercel project `notes-functions` (once)
1. Deploy the `vercel-functions/` folder (set it as the project's *Root Directory*, or run `vercel --prod` inside it). The endpoint is
   `https://notes-functions.vercel.app/api/livekit-token`.
2. Project > Settings > Environment Variables (Production), then **redeploy**:
   | Name | Value |
   |---|---|
   | `FIREBASE_SERVICE_ACCOUNT` | the whole service-account JSON (Firebase console > Project settings > Service accounts > Generate new private key) |
   | `LIVEKIT_URL` | `wss://<name>.livekit.cloud` |
   | `LIVEKIT_API_KEY` | from LiveKit |
   | `LIVEKIT_API_SECRET` | from LiveKit |
3. Quick check: `curl -i -X POST https://notes-functions.vercel.app/api/livekit-token` must answer **401** (missing sign-in), not 500/404.

## 3. Firestore + Storage rules (works on the free Spark plan)
`firebase deploy --only firestore:rules,storage`

## 4. How a call works
- Caller creates `calls/{id}` (`ringing`). The callee's phone listens for ringing calls and shows the call screen.
- Accept -> `accepted`; both phones POST `{callId}` with their Firebase ID token to the Vercel endpoint. It verifies the token, checks that the user is the caller or callee of a live call, and returns a 15-minute LiveKit token for the room named after the call.
- Hang up / decline / no answer after 45 s -> `ended` / `declined` / `missed`.

## 5. Known limits
- Ringing only works while the app is open and the Private Space is unlocked (no push notification yet; that needs FCM).
- Calls are encrypted in transit but not end-to-end encrypted; attachments likewise.
- Attachments up to 25 MB. Opening one gives another app a cached copy; the cache is wiped when you leave the conversation.
- Status/updates (stories) are not part of this change.
- The admin-panel Cloud Functions (publish UI config etc.) are unchanged and still need Firebase Functions.

## 6. Test checklist
1. Two accounts, two phones, same chat: tap the phone icon, the other phone rings, accept, talk, hang up. Repeat with video.
2. Decline once; let one ring out for 45 s.
3. Attach icon: photo, video, audio, PDF. Mic icon: record, send, play on the other phone.
4. Vercel unit tests: `cd vercel-functions && npm install && npm test`.
