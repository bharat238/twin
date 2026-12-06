# Twin v2 Final Report

## 1. Scope Summary
Transformed Twin into a focused, single-game, Play-Store-ready arcade app built around one endlessly scaling game (`GameRules`), worldwide Google Play Games Services v2 rankings (`All time` / `Weekly` / `Today`), AdMob monetization with UMP consent, and optional Google Play Billing ad removal (`ad_free_monthly`, `ad_free_lifetime`).

### Key Additions
- **UMP Consent & First-Launch Onboarding:** `RealConsentController` (`UserMessagingPlatform`) runs during the splash transition (`3s` timeout), conditional `Privacy settings` row in Settings, and a 3-card `HowToOverlay` shown once.
- **Global Leaderboard (`PlayGamesManager`):** Play Games Services v2 (`22.1.0`) integration (`RealPlayGamesManager` + `FakePlayGamesManager`) with offline max-score queueing (`pendingLeaderboardScore`), auto-flush on sign-in, 5s submit cooldown, 60s cached `Top 25` / `Around me` / `MyRank`, rank delta / next-rank chasing on Game Over, and signed-out fallback.
- **Economy & 3-Column Orb Skins:** Automatic end-of-run quadratic coin credit inside Room `applyRunSummary` (`score + score^2 / 120 + 25 new-best bonus`), responsive 3-column (2-col on `<330dp`) `SkinsScreen` with animated preview and atomic buy-and-equip.
- **Ads & Frequency Policy (`AdsAndConsent.kt`, `AdBanner.kt`):** Google AdMob (`25.5.0`) anchored adaptive banner on non-gameplay screens only (collapsed `0.dp` when no fill or ad-free), interstitial gating (`AdPolicy.shouldShowInterstitial`), exponential load backoff (`2s..60s`), `55m` ad expiry, and once-per-run Rewarded Continue (`score >= 8`, free when ad-free).
- **Google Play Billing v9 (`BillingManager.kt`, `PremiumScreen.kt`):** Room v3 (`entitlements` table + `MIGRATION_2_3`), DataStore offline cache (permanent for `ad_free_lifetime`, 3-day grace for `ad_free_monthly`), `RealBillingManager` (`billing-ktx:9.1.0` with `enableAutoServiceReconnection()` and `PendingPurchasesParams`), `Pending` non-unlock, idempotent acknowledgement, `ON_RESUME` 60s-throttled restore, subscription disclosure, and capped Game Over upsells.
- **Balance & Game Feel:** Late-game ramp above score 150 (`SPEED_LATE_CAP = 165`, `SPAWN_LATE_MIN_SEC = 0.34`), Sync-break audio, `PERFECT`/`CLOSE` callouts, milestone banners, in-board `BEST` horizon line, pause sensitivity slider, and score share intent.

## 2. Verification Results (Directly Observed)
- **Full Unit & Robolectric Suite (`gradle :app:testDebugUnitTest --console=plain`):**
  - **Result:** `42` tests run, `0` failed, `0` skipped across `20` test classes (`BUILD SUCCESSFUL`).
- **Deterministic Bot Balance (`BalanceBotTest`, 100 seeds):**
  - `FAIR` (`1.0 * maxSlewUPerSec`, 0s delay): `deaths = 0/100` before `120s`, `minScore120s = 247`.
  - `HUMAN` (`0.75 * maxSlewUPerSec`, 0.20s delay): `died = 100/100`, `p10 = 90`, `median = 105`, `p90 = 119`.
- **Debug APK (`gradle :app:assembleDebug`):** Built (`app/build/outputs/apk/debug/app-debug.apk`, `23 MB`).
- **Release Compilation, R8, Lint Vital & Bundle Packaging:**
  - `:app:compileReleaseKotlin`, `:app:minifyReleaseWithR8`, `:app:lintVitalRelease` (`0` errors), and `:app:packageReleaseBundle` all succeeded (`intermediary-bundle.aab` generated; runtime DEX + resources payload `~7.7 MB`, with `56.8 MB` of `proguard.map` metadata stripped by Google Play at install).
  - Final signing tasks (`:app:packageRelease`, `:app:signReleaseBundle`) did not run because `my-upload-key.jks` and keystore environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) are intentionally absent from this workspace.
- **Removed-Feature Grep Audit (`app/src`):** `0` matches for `GameMode|DailyModifier|SeedCode|GhostRecorder|GhostPlayer|MissionGenerator|AchievementEvaluator|TrailCatalog|TrailScreen|ConsentGateScreen|consentStatus|ReminderScheduler|ShareManager`.
- **Merged Release Manifest Permissions Audit:** Declared: `INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `com.google.android.gms.permission.AD_ID`. Merged by Billing/Ads/AndroidX libraries: `com.android.vending.BILLING`, `ACCESS_ADSERVICES_*`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. Zero dangerous/restricted permissions.

## 3. Pinned Google SDK Versions Used
- `com.google.android.gms:play-services-ads:25.5.0` (includes `user-messaging-platform`)
- `com.google.android.gms:play-services-games-v2:22.1.0`
- `com.android.billingclient:billing-ktx:9.1.0`

## 4. What Was Compiled/Tested Offline vs. Needs Real Device Testing
- **Verified locally via Robolectric & JVM:** Core 120 Hz simulation, fairness, bot balance, Room migrations/transactions, DataStore caching, AdPolicy rules, Billing/PlayGames/Ads fake contracts, offline grace math, R8 shrinking, lintVitalRelease, and all Compose screen flows.
- **Requires real Play Store Internal Testing device:** Live AdMob ad fills, EEA UMP consent form dialog, real Google Play Games OAuth + leaderboard sync, and Play Billing license-tester purchase/subscription flows.

## 5. Remaining Human Steps Before Play Store Release
1. Swap sample IDs in `gradle.properties` (`TWIN_ADMOB_APP_ID`, `TWIN_AD_BANNER_ID`, `TWIN_AD_INTERSTITIAL_ID`, `TWIN_AD_REWARDED_ID`, `TWIN_GAME_SERVICES_PROJECT_ID`, `TWIN_LEADERBOARD_ID`).
2. Create `ad_free_monthly` (base plan `monthly`) and `ad_free_lifetime` in Play Console -> Monetize.
3. Host `docs/PRIVACY_POLICY.md` at a public URL and complete Play Console Data Safety, Content Rating, and Internal Testing setup (`docs/RELEASE_CHECKLIST.md`).
4. Provide `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` and run `gradle :app:bundleRelease` to emit the final signed `.aab`.
