# Twin v3 Play Store Readiness Report (Historical)

> **Historical Note:** This report documents Twin v3 (`R1–R8`). References below to `Banner` / `AdaptiveBanner` / `TWIN_AD_BANNER_ID` are historical only; all banner ads were removed in Twin v4 (Twin uses interstitial and rewarded ads only).
> Workspace notice: This AI Studio environment does not include a `.git` repository (`NO_GIT_REPO`), so no git commits were created.

---

## 1. Locked Decisions (`D1–D5`)
- **D1 (`13+` Target Audience):** Twin targets ages `13+` (`13–15`, `16–17`, `18+`) and does NOT target children under 13 or opt into Google Play Families.
- **D2 (No Country Field / No Location):** Play Games Services v2 exposes gamertags/avatars only; no country flag or GPS/location permissions were added.
- **D3 (Monthly = Ad-Free Only for v1):** Both `ad_free_monthly` and `ad_free_lifetime` remove banners/interstitials and make once-per-run Continue free.
- **D4 (Personal Developer Account):** Launch plan assumes a Personal Google Play Developer account (12+ opted-in testers x 14 consecutive days closed test).
- **D5 (Single-Source `applicationId`):** Controlled solely by `TWIN_APPLICATION_ID` in `gradle.properties` (while `namespace = "com.example"` remains fixed).

---

## 2. Phase-by-Phase Deliverables & Changed Files

- **R1 — Single-Source `applicationId` & Release Guard:**
  - `gradle.properties`, `app/build.gradle.kts`, `app/src/main/java/com/example/twin/ui/screens/PremiumScreen.kt`, `docs/STORE_LISTING.md`, `docs/RELEASE_CHECKLIST.md`
  - `TWIN_APPLICATION_ID` feeds `defaultConfig.applicationId`; `PremiumScreen` uses `BuildConfig.APPLICATION_ID`; `:app:checkReleaseIds` blocks release if `TWIN_APPLICATION_ID` contains `aistudio` or `example`.
- **R2 — 13+ Audience & AdMob Request Configuration:**
  - `app/src/main/java/com/example/twin/platform/ads/AdsAndConsent.kt`, `app/src/main/res/values/strings.xml`, `app/src/main/java/com/example/twin/ui/screens/SettingsScreen.kt`, `app/src/test/java/com/example/twin/platform/AdPolicyTest.kt`, `docs/AUDIENCE_OPTIONS.md`
  - `AdRequestConfigFactory.build13PlusConfig()` sets `TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE`, `TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE`, and `MAX_AD_CONTENT_RATING_T` before `MobileAds.initialize(...)`.
- **R3 — Privacy Policy, Data Safety, Play Console Answers & URL Guard:**
  - `gradle.properties`, `app/build.gradle.kts`, `app/src/main/java/com/example/twin/ui/screens/SettingsScreen.kt`, `docs/PRIVACY_POLICY.md`, `docs/DATA_SAFETY_ANSWERS.md`, `docs/PLAY_CONSOLE_ANSWERS.md`
  - Added `TWIN_PRIVACY_POLICY_URL` + `:app:checkReleaseIds` `https://` check; Settings opens `https://` via `Intent.ACTION_VIEW` with in-app summary dialog fallback.
- **R4 — Room Data Safety & Recovery:**
  - `app/src/main/java/com/example/twin/data/db/TwinDatabase.kt`, `app/src/main/java/com/example/twin/di/AppContainer.kt`, `app/src/test/java/com/example/twin/data/TwinMigrationAndRecoveryTest.kt`, `docs/ARCHITECTURE.md`
  - `fallbackToDestructiveMigration(dropAllTables = true)` restricted to `allowDebugDestructiveFallback = BuildConfig.DEBUG`; release open catches `IllegalStateException`/`SQLiteException` via `RecoveringOpenHelper`, reports non-fatal via `CrashReporter`, and cleanly recreates `twin.db`.
- **R5 — Large Screens, API 36 Orientation Note, Lifecycle & Process Death:**
  - `app/src/main/java/com/example/twin/ui/theme/AdBanner.kt`, `app/src/main/AndroidManifest.xml`, `app/src/main/java/com/example/twin/ui/game/GameViewModel.kt`, `app/src/test/java/com/example/twin/ui/GameLifecycleAndLargeScreenTest.kt`
  - Confirmed targetSdk 36 (`Android 16`) ignores `screenOrientation="portrait"` on large screens (`>= 600dp` smallest width): `BoardCanvas` dynamically scales & centers the 100:150 logical board inside side gutters, cards cap at `440.dp`, and `AdaptiveBanner` caps at `480.dp`.
  - Fixed `initSession()` double-call guard across `recreate()` and added `SavedStateHandle` persistence so `PLAYING`/`PAUSED`/`COUNTDOWN` (`score > 0`) & `DEAD` restore/settle coins idempotently.
- **R6 — Crash Reporting (Offline-Safe Fallback + Template):**
  - `app/src/main/java/com/example/twin/platform/billing/BillingManager.kt`, `app/src/main/java/com/example/twin/platform/ads/AdsAndConsent.kt`, `app/src/main/java/com/example/twin/platform/games/PlayGamesManager.kt`, `app/src/main/java/com/example/twin/ui/game/GameViewModel.kt`, `docs/real_impl/RealCrashReporter.kt.txt`
  - Firebase Crashlytics / `google-services` artifacts are absent from the container's offline Gradle cache and `app/google-services.json` does not exist yet, so `NoOpCrashReporter` stays active while strictly non-PII error codes (`billing_connect_failed`, `billing_update_error`, `ad_*_failed`, `pgs_score_submit_failed`, DB recovery) are wired and the exact `RealCrashReporter` setup is saved in `docs/real_impl/RealCrashReporter.kt.txt`.
- **R7 — Store Listing Assets & Launch Plan:**
  - `docs/STORE_LISTING.md`, `docs/LAUNCH_PLAN.md`, `README.md`
- **R8 — Google Play Policy Self-Audit:**
  - `docs/POLICY_AUDIT.md`, plus compact scroll polish verified across `CompactQualifierUiTest` & `GameOverlays.kt`

---

## 3. Verification Results (What Ran vs Compiled-Only / Needs Phone)

### Executed & Passed
- **`gradle :app:testDebugUnitTest --console=plain`:** **66 tests completed across 24 test suites, 0 failed, 0 skipped** (including `AdPolicyTest` = 5, `TwinMigrationAndRecoveryTest` = 2, `GameLifecycleAndLargeScreenTest` = 4, `CompactQualifierUiTest` = 1, `EntitlementAndBillingTest` = 9, `ConsentControllerTest` = 3, `PlayGamesAndLeaderboardTest` = 4, `ContinueDeltaTest` = 6, engine & UI tests).
- **`gradle :app:assembleDebug --console=plain`:** **BUILD SUCCESSFUL** (`app/build/outputs/apk/debug/app-debug.apk` — `23M`).
- **`gradle :app:bundleRelease --console=plain`:** **FAILED as designed at `:app:checkReleaseIds`:**
  - `TWIN_APPLICATION_ID = com.aistudio.twin.rkvmtq`
  - `TWIN_PRIVACY_POLICY_URL = ''`
  - `TWIN_ADMOB_APP_ID = ca-app-pub-3940256099942544~3347511713`
  - `TWIN_AD_BANNER_ID = ca-app-pub-3940256099942544/9214589741`
  - `TWIN_AD_INTERSTITIAL_ID = ca-app-pub-3940256099942544/1033173712`
  - `TWIN_AD_REWARDED_ID = ca-app-pub-3940256099942544/5224354917`
  - `TWIN_GAME_SERVICES_PROJECT_ID = 000000000000`
  - `TWIN_LEADERBOARD_ID = REPLACE_WITH_LEADERBOARD_ID`
- **`gradle :app:bundleRelease -PallowTestIds=true --console=plain`:**
  - Passed `:app:compileReleaseKotlin`, `:app:lintVitalRelease`, `:app:minifyReleaseWithR8` (R8 succeeded; compiler deprecation warnings only on AdMob `TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE` / `TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE` / `getCurrentOrientationAnchoredAdaptiveBannerAdSize`), and `:app:packageReleaseBundle` produced `app/build/intermediates/intermediary_bundle/release/packageReleaseBundle/intermediary-bundle.aab` (`64,637,576` bytes total including `56.87 MB` `BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map` and `6.85 MB` `base/dex/classes.dex`).
  - Stopped at `:app:signReleaseBundle` strictly because the developer upload keystore `/app/applet/my-upload-key.jks` does not exist in this container (`signingConfigs` preserved untouched per `G1`).
- **Codebase Grep Checks:**
  - Zero remaining hardcoded `com.aistudio.twin.rkvmtq` inside `app/src/`, `docs/`, or `README.md`.
  - Zero `robolectric` or `FINGERPRINT` runtime checks inside `app/src/main`.

### Requires Physical Android Phone + Play Console Internal Testing
- Live AdMob ad rendering & fill (`Interstitial`, `Rewarded` — no banners), plus EEA/UK UMP GDPR consent & Privacy Options forms.
- Live Google Play Games Services v2 OAuth sign-in, interactive prompt, and global `World Ranking` leaderboard read/write.
- **B6 Real-Device Check (`LeaderboardVariant.numScores`):** `Top X%` depends on `LeaderboardVariant.numScores` returned by `loadLeaderboardMetadata` (documented by Google as potentially returning `NUM_SCORES_UNKNOWN`). Code safely hides `"Top X%"` when unknown; verify with **2 real tester accounts** once the Play Console leaderboard is live and record the observed `numScores` behavior here.
- Live Google Play Billing checkout (`ad_free_monthly`, `ad_free_lifetime`), pending purchase flow, restore, cancellation, and refund revocation via License Testing.

---

## 4. Human Launch Order of Work (15 Steps)
1. **Decide Play Console account type** (Personal account assumed per `D4`; requires 12 opted-in testers x 14 days).
2. **Choose final `TWIN_APPLICATION_ID`** (e.g., `com.<yourhandle>.twin` — permanent before first Play upload).
3. **Create Google Play Console account** ($25 USD one-time) and verify identity.
4. **Create the Twin app listing** in Play Console using that exact `applicationId`.
5. **Configure Google Play Games Services v2:** create project + **World Ranking** leaderboard (`Numeric`, `Larger is better`, `All-time`, `Public`), and register both upload key SHA-1 and Play App Signing SHA-1 credentials.
6. **Configure AdMob:** add Android app, create Banner, Interstitial, and Rewarded ad units, and publish your UMP European regulations consent message.
7. **Configure Play Billing products:** activate `ad_free_monthly` (base plan `monthly`, INR 99) and `ad_free_lifetime` (INR 299) after setting up Play Payments Profile; add Gmail license testers.
8. **Host `docs/PRIVACY_POLICY.md`** publicly (fill `[DEVELOPER NAME]`, `[CONTACT EMAIL]`, `[EFFECTIVE DATE]`) and set `TWIN_PRIVACY_POLICY_URL` (`https://...`).
9. **Put all final production values into `gradle.properties`** (`TWIN_APPLICATION_ID`, `TWIN_PRIVACY_POLICY_URL`, 4 AdMob IDs, 2 Play Games IDs).
10. **Generate upload keystore (`my-upload-key.jks`) once**, back it up in two safe locations, and export `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`.
11. **Build the signed release `.aab`:** `gradle :app:bundleRelease --console=plain` (without `-PallowTestIds=true`).
12. **Internal Testing on real phones:** install via Play Store link using a license-tester account and verify ads, UMP, Play Billing purchase/pending/restore/upgrade, Play Games leaderboard, rotation, and offline play.
13. **Closed Testing (12+ real testers x 14 consecutive days):** invite 15–20 real testers via Play Console Closed Testing, verify Play Android vitals & Pre-launch report, and avoid paid tester-mill services.
14. **Complete Play Console Store Listing & App Content:** upload `512x512` icon, `1024x500` feature graphic, `4–8` `1080x1920` screenshots (`docs/STORE_LISTING.md`), Data Safety (`docs/DATA_SAFETY_ANSWERS.md`), IARC Content Rating, `13+` Target Audience, and Ads/Advertising ID declarations (`docs/PLAY_CONSOLE_ANSWERS.md`).
15. **Apply for Production access & launch with Staged Rollout** (`10%` -> `50%` -> `100%`), monitoring D1/D7 retention and crash-free sessions for 60–90 days (`docs/LAUNCH_PLAN.md`).
