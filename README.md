# Twin — Native Android (Kotlin + Jetpack Compose)

Two worlds, one finger. A deterministic 120 Hz one-thumb mirrored arcade game with a worldwide Google Play Games leaderboard, AdMob monetization (UMP consent-gated), and Google Play Billing Ad-Free options.

## Start Here (Play Store Release Guide)
If you are preparing Twin for Google Play Console, read these two files first:
1. **[`docs/LAUNCH_PLAN.md`](docs/LAUNCH_PLAN.md)** — Real cost breakdown ($25 Play Console fee), 12-tester x 14-day Personal account timeline, tester-service warning, and 60–90 day post-launch metrics.
2. **[`docs/RELEASE_CHECKLIST.md`](docs/RELEASE_CHECKLIST.md)** — Exact setup steps for `TWIN_APPLICATION_ID`, upload keystore, Play Games Services v2, AdMob + UMP, Play Billing SKUs, and pre-launch device tests.

Additional Play Console & technical docs:
- [`docs/STORE_LISTING.md`](docs/STORE_LISTING.md) — Store copy, icon/feature-graphic brief, and screenshot shot list
- [`docs/PRIVACY_POLICY.md`](docs/PRIVACY_POLICY.md) — Public privacy policy draft (host at `https://` and set `TWIN_PRIVACY_POLICY_URL`)
- [`docs/DATA_SAFETY_ANSWERS.md`](docs/DATA_SAFETY_ANSWERS.md) — Play Console Data Safety questionnaire mapping
- [`docs/PLAY_CONSOLE_ANSWERS.md`](docs/PLAY_CONSOLE_ANSWERS.md) — Ads, Target Audience (`13+`), Content Rating, Financial/Health declarations
- [`docs/AUDIENCE_OPTIONS.md`](docs/AUDIENCE_OPTIONS.md) — Why `13+` (`D1`) is implemented instead of Play Families
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — Data boundaries (Room vs DataStore vs cloud) & Room migration rules
- [`docs/POLICY_AUDIT.md`](docs/POLICY_AUDIT.md) — Automated vs human Play policy audit matrix
- [`docs/V3_REPORT.md`](docs/V3_REPORT.md) — Play Store readiness verification summary & numbered launch sequence

## Pinned Versions (`gradle/libs.versions.toml`)
- **AGP**: `9.1.1`
- **Kotlin**: `2.4.21`
- **KSP**: `2.3.14`
- **Compose BOM**: `2024.09.00`
- **compileSdk / targetSdk**: `36` (`minSdk 24`)
- **Navigation Compose**: `2.8.9`
- **Room**: `2.7.0`
- **DataStore Preferences**: `1.1.7`
- **Google Play Services Ads (+ UMP)**: `25.5.0`
- **Google Play Services Games v2**: `22.1.0`
- **Google Play Billing KTX**: `9.1.0`
- **Robolectric**: `4.16.1`

## Build & Test Commands
- Run full unit & Robolectric test suite: `gradle :app:testDebugUnitTest --console=plain`
- Build debug APK: `gradle :app:assembleDebug --console=plain`
- Build signed release AAB (requires `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` env vars and production values in `gradle.properties`): `gradle :app:bundleRelease --console=plain`
- Local smoke-test release check bypassing placeholder ID guard: `gradle :app:bundleRelease -PallowTestIds=true --console=plain`

## Single-Source Configuration (`gradle.properties`)
Replace placeholder values in `gradle.properties` before uploading to Google Play Console:
- `TWIN_APPLICATION_ID` (set **before** first upload to Play Console!)
- `TWIN_PRIVACY_POLICY_URL` (public `https://` URL)
- `TWIN_ADMOB_APP_ID`, `TWIN_AD_INTERSTITIAL_ID`, `TWIN_AD_REWARDED_ID`
- `TWIN_GAME_SERVICES_PROJECT_ID`, `TWIN_LEADERBOARD_ID`

## Firebase Deployment, Indexes & TTL (`firestore.rules`, `firestore.indexes.json`)
1. Place your Firebase Android config at `app/google-services.json` (matching your final `TWIN_APPLICATION_ID`, with debug + upload + Play App Signing SHA-1 & SHA-256 registered in Firebase Project Settings, and Anonymous + Google Auth providers enabled).
2. Create Cloud Firestore in Production mode in your target region (recommended: `asia-south1` for India).
3. Deploy security rules and composite indexes together from repo root:
   ```bash
   firebase deploy --only firestore
   ```
   (`firebase.json` points `firestore.rules` and `firestore.indexes.json` for `challenges`, `friendRequests`, and `squads/*/members`).
4. **Enable Firestore TTL for expired challenges**: In Firebase Console -> **Firestore Database -> Time-to-live (TTL)** (or `gcloud firestore fields ttls update expireAt --collection-group=challenges --enable-ttl`), add a TTL policy on collection group **`challenges`**, field **`expireAt`** (`Timestamp`). Once enabled, expired challenge documents are purged automatically within ~24–72 hours at zero write cost.
5. **Debug verification**: In any debug build with `app/google-services.json` present, open **Settings -> Backend Status (Debug)** (compiled out of release builds) to confirm `Backend: REAL`, Firebase project ID, signed-in UID prefix, App Check provider, and any last Firestore error.
6. **Release verification**: Run `./scripts/verify_release.sh` on the built `.aab`/`.apk` before uploading to Play Console.
7. **Backup policy**: `android:allowBackup="false"` is set in `AndroidManifest.xml` (and `twin.db`, `twin_settings.preferences_pb`, and `twin_social.preferences_pb` are also excluded in `backup_rules.xml` / `data_extraction_rules.xml`) so tampered backups cannot restore coins, skins, consent, or anonymous identities across devices.

