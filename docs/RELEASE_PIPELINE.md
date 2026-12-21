# Twin Release Pipeline (GitHub Actions)

This guide explains how to build a **signed, non-debuggable release APK** (for sharing with friends) or a **release AAB** (for Google Play) in GitHub Actions without needing a laptop or local Android Studio.

---

## Important Note About `signingConfigs.release`

`app/build.gradle.kts` already defines `signingConfigs.release`, which reads:
- `KEYSTORE_PATH` (defaults to `<root>/my-upload-key.jks`)
- `STORE_PASSWORD`
- `KEY_PASSWORD`
- `keyAlias = "upload"`

Because the project keeps `signingConfigs` unchanged for AI Studio build compatibility:
- **Generate your upload keystore with `-alias upload`.**
- In GitHub Actions, the `KEYSTORE_PASSWORD` secret is passed to `STORE_PASSWORD`.
- The workflow checks `KEY_ALIAS`: if set, it must equal `upload`.

---

## 1. Create Your Upload Keystore (One Time)

Run this in any terminal with Java installed (or Google Cloud Shell in your browser):

```bash
keytool -genkeypair \
  -v \
  -storetype PKCS12 \
  -keystore release-upload.jks \
  -alias upload \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

Save the password in a password manager. **Never commit `release-upload.jks` to GitHub.** If you lose this keystore, you cannot update an existing sideloaded app without uninstalling it first (for Google Play, enable Play App Signing).

Encode the keystore to Base64:
- **Linux / Cloud Shell / Git Bash:**
  ```bash
  base64 -w 0 release-upload.jks > keystore.b64
  ```
- **macOS:**
  ```bash
  base64 -i release-upload.jks | tr -d '\n' > keystore.b64
  ```

---

## 2. Add Secrets in GitHub

Go to your repository on GitHub:
**Settings → Secrets and variables → Actions → New repository secret**

Add these secrets:

| Secret Name | Value | Required For |
| --- | --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Full contents of `keystore.b64` (one line) | All builds |
| `KEYSTORE_PASSWORD` | Password you chose for `release-upload.jks` | All builds |
| `KEY_PASSWORD` | Same password (with PKCS12 keystores, store and key passwords match) | All builds |
| `KEY_ALIAS` | `upload` | Optional (checked to match `upload`) |
| `GOOGLE_SERVICES_JSON_BASE64` | Base64 of `app/google-services.json` from Firebase Console | Production builds (optional only for `allow_test_ids=true` friends-beta APK) |

To encode `google-services.json`:
```bash
base64 -w 0 app/google-services.json > google-services.b64
```

Delete `keystore.b64` and `google-services.b64` after pasting them into GitHub Secrets. Keep a safe offline backup of `release-upload.jks` and its password.

---

## 3. Run the Workflow

1. Open the repository on GitHub → **Actions** tab.
2. Select **Build Signed Release APK/AAB** on the left.
3. Click **Run workflow**.
4. Choose inputs:
   - **Sharing with friends before AdMob/Play setup is complete:**
     - `build_type`: `apk`
     - `allow_test_ids`: `true`
     - Produces artifact **`twin-friends-beta-release-apk`** (`twin-friends-beta-release.apk`).
     - **Never upload this APK to Google Play.**
   - **Production APK (final AdMob IDs + `google-services.json`):**
     - `build_type`: `apk`
     - `allow_test_ids`: `false`
     - Produces artifact **`twin-release-apk`** (`app-release.apk`) and runs `scripts/release_gate.sh`.
   - **Google Play Store bundle:**
     - `build_type`: `aab`
     - `allow_test_ids`: `false` (workflow refuses `aab` + `allow_test_ids=true`)
     - Produces artifact **`twin-release-aab`** (`app-release.aab`) and runs `scripts/release_gate.sh`.
5. Pushing a git tag like `v1.0.0` automatically triggers a production `aab` build (`allow_test_ids=false`).

---

## 4. Download the APK & Copy Certificate Fingerprints

1. Click the completed workflow run in the **Actions** tab.
2. In the **Summary** panel, copy:
   - **Artifact SHA-256** (for verifying the download)
   - **Signing certificate SHA-1 and SHA-256** (register both in **Firebase Console → Project settings → Your Android app** so Google Sign-In works on the CI-signed APK; then re-download `google-services.json` and update `GOOGLE_SERVICES_JSON_BASE64`).
3. Scroll down to **Artifacts** and click **`twin-friends-beta-release-apk`**, **`twin-release-apk`**, or **`twin-release-aab`** to download the `.zip`.
4. Extract the `.apk` and install/share it with friends.

---

## 5. Release Hygiene Guarantees

- `isDebuggable = false`, `isMinifyEnabled = true`, `isShrinkResources = true` in `app/build.gradle.kts`.
- Developer tools and debug strings live in `app/src/debug/` and are excluded from release builds (P0).
- `app/src/release/AndroidManifest.xml` explicitly removes `androidx.compose.ui.tooling.PreviewActivity`.
- `app/proguard-rules.pro` keeps entry points, Room, WorkManager, Coroutines, Firebase (Auth, Firestore, Messaging, App Check, Installations), Credential Manager, Google ID, Play Games v2, AdMob, UMP, Billing, Install Referrer, and social DTO models.
- `scripts/release_gate.sh` and `scripts/verify_release.sh` fail any production AAB/APK that contains test AdMob IDs, placeholder IDs, `debuggable=true`, `PreviewActivity`, or `friends-beta` AAB naming.
