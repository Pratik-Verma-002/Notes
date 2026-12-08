# Empty Activity

A minimal, clean, and modern **Jetpack Compose** starter template for Android development. This repository is designed to jumpstart new projects with a robust foundation and the latest Android standards.


## Tech Stack

- **Language**: [Kotlin](https://kotlinlang.org/)
- **UI Framework**: [Jetpack Compose](https://developer.android.com/jetpack/compose)
- **Minimum SDK**: 31 (Android 12)
- **Target/Compile SDK**: 36 (Android 15 / Vanilla Ice Cream)
- **Dependency Management**: Gradle Version Catalog
- **Architecture Components**: ViewModel, Lifecycle, Navigation

## Project Structure

```text
app/
├── src/main/kotlin/io/github/ttnguyen2505/emptyactivity/
│   ├── MainActivity.kt      # Entry point with a sample Compose UI
└── build.gradle.kts         # App-level build configuration
```

## Getting Started

1. **Clone the repository:**
   ```bash
   git clone https://github.com/ttnguyen2505/EmptyActivity.git
   ```
2. **Open in Android Studio**:
   Use **Android Studio Ladybug** or newer for full compatibility.
3. **Build and Run**:
   Sync Gradle and run the `:app` module on an emulator or physical device.

## Testing

The project includes basic setups for both unit and instrumented tests:
- **Unit Tests**: Located in `app/src/test`.
- **Instrumented Tests**: Located in `app/src/androidTest` (including Compose UI tests).

## License

This project is open-source. Feel free to use it as a base for your own applications.


## Google Drive Integration Setup

Code lives in `app/src/main/kotlin/app/notes/secret/cwp/drive/`. Scope used: `drive.file` only.

### 1. Google Cloud Console (project `notes-app-by-cwp`)
1. **APIs & Services > Library**: enable **Google Drive API**.
2. **OAuth consent screen**: set app name and support email, add scope `.../auth/drive.file`. While in *Testing*, add every test Google account under **Test users**.
3. **Credentials > Create credentials > OAuth client ID > Android**:
   - Package name: `app.notes.secret.cwp`
   - SHA-1: one client for the **debug** keystore, one for the **release** keystore.
   - If you use Play App Signing, add a client for Play's app-signing SHA-1 as well.
4. Get fingerprints with `./gradlew signingReport`. For CI, use the keystore your workflow signs with.
5. Do **not** create or embed a client secret. The Android client is matched by package name + SHA-1.

`google-services.json` only has a web client (type 3). It does not configure Drive authorization; the Android client from step 3 does.

### 2. Troubleshooting
| Symptom | Cause |
|---|---|
| Error code 10 on connect | No Android OAuth client for this package + signing SHA-1 |
| "Access blocked" / 403 `access_denied` | Account not listed as a test user, or consent screen not published |
| `accessNotConfigured` | Drive API not enabled in the project |
| Works in debug, fails in release | Release SHA-1 not registered |

### 3. Backup passphrase
Backups are encrypted on device (AES-256-GCM, key from PBKDF2-HMAC-SHA256, random salt). The passphrase is never stored or uploaded. If it is lost, backups cannot be recovered. Do not reuse the app password or Private Space PIN.


## Release Signing

Release APKs and AABs are signed in GitHub Actions with a JKS keystore stored as encrypted GitHub Secrets. No password, keystore or Base64 blob is ever committed. Debug builds need no secrets.

### 1. Create a keystore (once; skip if you already have one)
```bash
keytool -genkeypair -v -keystore release.jks -storetype JKS -keyalg RSA -keysize 2048 \
  -validity 10000 -alias notes-release
```
Back up `release.jks` and both passwords somewhere safe (password manager). If you lose the key you cannot publish updates to an existing app. If you use Play App Signing, this becomes your *upload* key.

### 2. Encode it
```bash
base64 -w0 release.jks > keystore.b64        # Linux
base64 -i release.jks | tr -d '\n' > keystore.b64   # macOS
```
Copy the file's contents into the secret below, then delete `keystore.b64` (it is git-ignored, but don't leave it around).

### 3. Add GitHub Secrets
Repository > **Settings > Secrets and variables > Actions > New repository secret**:

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | contents of `keystore.b64` |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | alias, e.g. `notes-release` |
| `KEY_PASSWORD` | key password |

For extra protection, move them to an **Environment** (e.g. `release`) with required reviewers and add `environment: release` to the job in `.github/workflows/android-release.yml`.

### 4. Build a signed release
- **Tag:** `git tag v1.0.0 && git push origin v1.0.0`. Builds, verifies, uploads the artifacts, and attaches the APK and AAB to a GitHub Release.
- **Manual:** Actions > *Android Release* > *Run workflow*. Download `signed-release` from the run's artifacts.

Trailing spaces/newlines in secrets and CRLF or line breaks in `KEYSTORE_BASE64` are tolerated (trimmed). The release build runs with `--no-configuration-cache` so credentials never enter a cache entry.

The workflow decodes the keystore into the runner's temp directory, checks it opens, builds `assembleRelease bundleRelease`, verifies the APK's certificate matches your keystore, uploads only the APK/AAB, then deletes the keystore (even on failure).

### 5. Local release build (optional)
```bash
export KEYSTORE_FILE=/path/to/release.jks KEYSTORE_PASSWORD=... KEY_ALIAS=... KEY_PASSWORD=...
./gradlew assembleRelease bundleRelease
```
Without these variables, any task whose name contains "release" fails with a clear message instead of producing an unsigned or debug-signed build. `assembleDebug` is unaffected.

### Troubleshooting
| Message | Fix |
|---|---|
| `GitHub secret X is not set` | Add the secret (names are case-sensitive) |
| `Cannot open keystore or alias` | Wrong `KEYSTORE_PASSWORD` or `KEY_ALIAS` |
| `Decoded keystore is empty` | `KEYSTORE_BASE64` truncated or has wrong content; re-encode with `-w0` |
| `KEY_PASSWORD cannot unlock the key` | Key password differs from the store password. Set `KEY_PASSWORD` to the *key* password (the one asked for after the alias) |
| `KEY_ALIAS does not exist` | Alias typo. Names in the keystore are printed in the log (run `keytool -list -keystore release-key.jks`) |
| Build fails right after "verified" | Open the Gradle step; `--stacktrace` is on. Send the first `What went wrong` block |
| `Release signing is not configured` (local) | Export the four variables, `KEYSTORE_FILE` must point to an existing file |


## Accounts, Private Space and Private Chat
Login/signup uses Firebase Authentication; the Private Space needs a fingerprint plus a 6-digit passcode; the chat uses
Cloud Firestore. See [FIREBASE_SETUP.md](FIREBASE_SETUP.md) for the console steps, security rules (`firebase/`), data
model, manual test plan and the list of features that are not built yet.
