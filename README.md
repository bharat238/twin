# Twin — Native Android (Kotlin + Jetpack Compose)

Two worlds, one finger. A deterministic 120 Hz one-thumb mirrored arcade game with a worldwide Google Play Games leaderboard, AdMob monetization, and Google Play Billing Ad-Free options.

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
- Build signed release AAB (requires `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` env vars): `gradle :app:bundleRelease --console=plain`

## Single-Source SDK IDs (`gradle.properties`)
Replace Google's sample AdMob test IDs and placeholder Play Games IDs in `gradle.properties` before uploading to Play Console:
- `TWIN_ADMOB_APP_ID`, `TWIN_AD_BANNER_ID`, `TWIN_AD_INTERSTITIAL_ID`, `TWIN_AD_REWARDED_ID`
- `TWIN_GAME_SERVICES_PROJECT_ID`, `TWIN_LEADERBOARD_ID`

See `docs/RELEASE_CHECKLIST.md`, `docs/PRIVACY_POLICY.md`, and `docs/STORE_LISTING.md` for full Play Console release instructions.
