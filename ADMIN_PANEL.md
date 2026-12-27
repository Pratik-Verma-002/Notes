# Dynamic UI Engine and Admin Experience Manager

Change the look of the installed Notes App from a phone browser, without releasing a new APK.

```
 Admin panel (backend/admin, runs in any mobile browser)
   sign in (Firebase Auth, `admin` claim) -> edit -> live preview -> save draft
        |  callable Cloud Functions (re-check admin claim, strict validation, versioning)
        v
 Firestore  uiConfig/production | uiConfig/test   +  uiVersions/{n} history  +  uiSchedules
 Remote Config  maintenance_enabled, maintenance_message, min_version_code
        |  realtime listeners
        v
 Installed app: UiConfigRepository -> validate -> cache on disk -> LocalUiConfig -> every screen
```

Only **data** travels: colours, numbers, switches and short texts. There is no script, layout language or downloadable
code, so a configuration can only choose between looks that already exist inside the app. Anything that needs new
native code (a new screen, a new component type) still needs a normal app release.

## What can be changed remotely
| Area | Controls |
|---|---|
| Home screen | title, logo, search bar + placeholder, folder chips, add button, layout preset (masonry / list / compact), card style (elevated / outlined / flat), accent colour |
| Navigation | glass or solid style, labels on/off, tab order, tab labels, tab icons (per-tab choices), tab visibility (Home always stays) |
| Colours | 8 colours for the light theme and 8 for the dark theme; everything else is derived from them |
| Typography / shape / spacing | text size, font style, corner roundness, card shadow, spacing |
| Component visibility | side-menu items (Fingerprint, Cloud & Backup, Help, About), Settings search / Cloud & Backup / About |
| Announcements | up to 3 banners with style, time window, dismissible, optional https button |
| Animations | on/off and speed (dialogs, toasts, navigation pill) |
| Splash | on/off, colour, title, tagline, duration |
| Feature flags | Private Space, Google Drive backup, note sharing |
| Operations (Remote Config) | maintenance mode + message, minimum app version |

## One-time setup
1. **Blaze plan.** Cloud Functions and Cloud Scheduler need the pay-as-you-go plan (a small hobby app stays in the free
   monthly quota). Firebase console > Usage and billing.
2. **Authentication > Sign-in method:** Email/Password enabled (the app already needs it).
3. **Install the tools** on a PC (or Termux): Node 20+, `npm i -g firebase-tools`, `firebase login`.
4. **Deploy** from the project root:
   ```bash
   cd backend/functions && npm install && cd ../..
   firebase deploy --only firestore:rules,functions,hosting
   ```
   Hosting publishes the admin panel at `https://notes-app-bycwp.web.app`.
5. **Make yourself administrator.** Sign up once in the app with the email you want to use. Then, with a service-account
   key downloaded from Firebase console > Project settings > Service accounts (keep it on your computer only):
   ```bash
   cd backend/functions   # firebase-admin is installed here
   GOOGLE_APPLICATION_CREDENTIALS=/path/to/key.json node ../scripts/set-admin.js you@example.com
   ```
   Sign out and in again so the new `admin` claim is in your token. The key is never placed in the app or the repo.
6. **Web config.** `backend/admin/firebase-config.js` already contains the project's public config. If sign-in says the
   API key is blocked, register a *Web app* in Project settings and paste its config there.
7. In the Android build, `app/google-services.json` must be present (already included). Rebuild the APK once: this is the
   last APK you need for UI changes.

## Using the panel on a phone
* Online: open `https://notes-app-bycwp.web.app`.
* Local (Termux): `pkg install python git`, then `python -m http.server 8080 --directory backend/admin` and open
  `http://localhost:8080`. (`localhost` is an authorised Firebase Auth domain.)

1. Sign in with the administrator account.
2. **Design:** pick a screen from the list (Home, Navigation, Colours, ...). Every control updates the phone preview
   instantly. Switch preview screen (Home / Settings / Side menu / Splash), device size and Light/Dark above the preview.
   Undo/Redo covers all edits. The draft is saved automatically to Firestore (`uiDrafts`) and in the browser.
3. **Preview:** full-size preview. Nothing here touches production.
4. **Publish:** "Validate on server", "Save draft", **Publish to test devices** (only phones you added under *Devices*),
   **Publish to production**, or **Schedule** (runs within a minute of the chosen time).
5. **History:** every publish is a numbered version. *Open in editor* loads an old design as a draft;
   *Roll back* republishes it as a new version (history is never rewritten).
6. **Devices:** add testers by email, switch maintenance mode, set the minimum app version.

## End-to-end check on a real phone (do this once after setup)
1. Install the APK; sign in; note the Home accent (blue).
2. Admin panel > Design > *Home screen* > **Accent (light theme)** > pick orange. The preview turns orange at once.
3. Publish tab > *Publish to production*. Within a few seconds the installed app's chips, add button and active tab turn
   orange **without reopening the app or updating it**.
4. History tab > *Roll back production* on the first version. The app returns to blue.
5. Airplane mode, force-close the app, reopen it: it opens with the last design (cached). Reconnect, publish another
   colour: it updates.
6. Optional: *Devices* > add your own email, *Publish to test devices*: only that account changes.

## What was verified in development
* **Run here (Node):** 36 automated tests: JSON-schema validator, publish / rollback / schedule / test-device / Remote Config
  template logic on an in-memory Firestore, admin editor logic (undo/redo, paths, colour maths), the preview renderer
  (output derived from the config, HTML-escaped), and a simulation of the whole flow including invalid configs, rollback
  and offline start. Run them with `node --test backend/shared/validate.test.js backend/functions/lib.test.js backend/admin/core.test.js backend/admin/preview.test.js backend/e2e.test.js`.
* **Written but not run here (needs the Android toolchain and your Firebase project):** the Kotlin engine and its unit
  tests (`UiConfigCodecTest`), the deployed Cloud Functions, security rules in the live project, the real-device check above.
  Please run `./gradlew testDebugUnitTest` and the checklist above and report anything that fails.

## Security model
* Publishing only happens in Cloud Functions that require the custom claim `admin: true` (set offline with a service
  account, never from the app). Clients cannot write `uiConfig`, `uiVersions` or `uiSchedules` at all (rules).
* Every config is validated server-side against `ui-config.schema.json` (unknown fields, wrong types, out-of-range numbers,
  non-https links are rejected) and again in the app before it is applied. Invalid configs are ignored and the last good
  one stays. Newer schema versions are ignored by older apps.
* Production design is public-read (the login screen needs it); the test channel is readable only by registered test
  devices and admins. Drafts are readable only by their owner.
* No Firebase Admin credentials are in the app, the panel or the repo (`.gitignore` blocks service-account files).

## Known limitations
* Maintenance mode applies after sign-in (signed-out users still reach the login screen); admins bypass it.
* Tab icons / layouts are limited to the presets listed above. Free-form drag-and-drop layout is not offered: reordering
  uses the up/down buttons, which also work on touch screens.
* The web preview approximates the Android rendering (icons and glass blur are close, not identical). "Publish to test
  devices" shows the real thing on a real phone.
* Scheduling and the minute-by-minute scheduler need the Blaze plan.
* Version history lists the latest 30 versions in the panel (all are kept in Firestore).

## Releases and verified badge (dashboard on Vercel)

Open `https://notes-functions.vercel.app/admin/` and sign in with an administrator account (`admin` claim, set with
`backend/scripts/set-admin.js`).

**Deploy:** the Vercel project's Root Directory is `vercel-functions`. Set the variables in `vercel-functions/env.example`
(`REDIS_URL` is optional), redeploy, and publish `firebase/firestore.rules` in the Firebase console.
In Firebase console > Authentication > Settings > Authorised domains, add `notes-functions.vercel.app`.

**Publish an update**
1. Take the APK from the GitHub release ZIP (universal, or arm64 for most phones) and upload the `.apk` itself to Google Drive,
   shared as "Anyone with the link".
2. In the dashboard enter the version name and version code of that build (`1.0.N` has code `N+1`), paste the link,
   choose the same APK file (fills SHA-256 and size), and save it as published.

The app accepts the APK only if SHA-256, package name, version code and signing certificate all match.

**Cache (Redis, cache-aside)**

| Data | Key | TTL | Invalidated by |
|---|---|---|---|
| `GET /api/version` | `pinotes:v1:release:latest` | 60 s | save, publish/disable, delete |
| admin release list | `pinotes:v1:release:list` | 30 s | save, publish/disable, delete |
| admin rate limit | `pinotes:v1:rate:admin:<uid>` | 60 s window | expires |

No user data is cached. Errors are never cached. If Redis is down, requests go to Firestore and a warning is logged.
Check a hit or miss with `curl -i https://notes-functions.vercel.app/api/version` (`X-Cache: MISS`, then `HIT`).

**Tests:** `cd vercel-functions && npm install && npm test`
