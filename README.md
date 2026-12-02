# Twin — Native Android (Kotlin + Jetpack Compose)

Two worlds, one finger. A deterministic 120 Hz one-thumb mirrored arcade game.

## Pinned Versions (`gradle/libs.versions.toml`)
- **AGP**: `9.1.1`
- **Kotlin**: `2.4.21`
- **KSP**: `2.3.14`
- **Compose BOM**: `2024.09.00`
- **compileSdk / targetSdk**: `36` (`minSdk 24`)
- **Navigation Compose**: `2.8.9`
- **Room**: `2.7.0`
- **DataStore Preferences**: `1.1.7`
- **Robolectric**: `4.16.1`

## Build & Test Commands
- Compile debug APK: `gradle :app:assembleDebug`
- Run unit & Robolectric tests: `gradle :app:testDebugUnitTest`
- Build signed release AAB (set `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` env vars): `gradle :app:bundleRelease`

## Manual Play Console & SDK Steps Before Production Release
1. **AdMob & UMP**: Add `com.google.android.gms:play-services-ads` and `com.google.android.ump:user-messaging-platform` to `libs.versions.toml`, set your `APPLICATION_ID` meta-data in `AndroidManifest.xml`, and toggle `BuildConfig.ENABLE_REAL_ADS = true` with production ad unit IDs via Secrets / `.env`.
2. **Play Billing**: Add `com.android.billingclient:billing-ktx`, create products `remove_ads`, `starter_bundle`, `coins_small`, `coins_medium` in Play Console, and flip `BuildConfig.ENABLE_REAL_BILLING = true`.
3. **Play Games Services v2**: Add `com.google.android.gms:play-services-games-v2`, link the app in Play Console, replace IDs in `GamesIds.kt`, and flip `BuildConfig.ENABLE_REAL_PLAY_GAMES = true`.
4. **In-App Review**: Add `com.google.android.play:review-ktx` and wire `RealReviewManager`.
5. **Typography**: Bundled `Archivo Black` and `Archivo` TTF files reside in `app/src/main/res/font/`.
6. **App Signing & Testing**: Complete Play Console Data Safety, Content Rating, Privacy Policy URL, and closed testing rules (VERIFY current tester count/duration rules in Play Console for personal accounts).
