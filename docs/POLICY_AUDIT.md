# Twin Google Play Policy Self-Audit (`R8`)

Status legend:
- **`PASS`** — Verified directly in source files, build scripts, or unit/Robolectric tests.
- **`FIX`** — Defect found and resolved in this branch (noted below).
- **`HUMAN`** — Cannot be verified offline in the build container; requires a physical Android phone, Internal testing track, or Play Console submission.

---

## 1. Ads, Consent (UMP), and Monetization Policy

| Check | Status | Code / Config Evidence |
|---|---|---|
| UMP GDPR consent runs before `MobileAds.initialize()` | `PASS` | `SplashScreen` calls `consentController.startGatherConsent(...)`; `TwinNavHost` initializes `adsManager` only when `canRequestAds && firstCheckDone && !isAdFree`. |
| Ad request configuration locks 13+ / non-child-directed (`T`-max) before init | `PASS` | `RealAdsManager.initialize()` calls `MobileAds.setRequestConfiguration(AdRequestConfigFactory.build13PlusConfig())` before `MobileAds.initialize(...)`. Tested in `AdPolicyTest`. |
| Privacy options entry point available when required by UMP | `PASS` | `SettingsScreen` renders `settings_privacy_options_button` whenever `consentController.privacyOptionsRequired` emits `true`. |
| Interstitial never shown on launch or first 2 completed runs | `PASS` | `AdPolicy.shouldShowInterstitial`: blocks when `completedRunsCount <= 2`. Tested in `AdPolicyTest`. |
| Interstitial spacing (>= 2 runs apart, >= 40s, >= 8s run, 1.2s touch grace, 10s premium grace, skipped after rewarded) | `PASS` | Enforced centrally in `AdPolicy.shouldShowInterstitial` (`MIN_RUNS_BETWEEN_INTERSTITIALS = 2`, `40_000 ms`, `8_000 ms`, `1_200 ms`, `10_000 ms`, `watchedRewardedThisRun`). |
| Rewarded ad strictly opt-in & granted only on `onUserEarnedReward` | `PASS` | Triggered only from Game Over `Continue - watch ad` button; `RealAdsManager.showRewarded` sets `earned = true` strictly inside `ad.show(activity) { earned = true }`. |
| Bottom banner constrained on wide screens & hidden for Ad-Free | `PASS` | `AdBanner.kt` (`AdaptiveBanner`) checks `billingFirstCheckDone && !isAdFree && canRequestAds` and applies `.widthIn(max = 480.dp)`. |
| Sample AdMob IDs blocked in release builds | `PASS` | `:app:checkReleaseIds` fails `bundleRelease`/`assembleRelease` if any `3940256099942544` test ID remains without `-PallowTestIds=true`. |
| Real AdMob fill, UMP EEA form rendering, & zero test-policy warnings | `HUMAN` | Verify on physical phone using Internal testing build after setting live AdMob IDs and publishing UMP message. |

---

## 2. Subscriptions & In-App Products (Play Billing `9.1.0`)

| Check | Status | Code / Config Evidence |
|---|---|---|
| Subscription auto-renewal & cancellation disclosure visible before purchase | `PASS` | `PremiumScreen.kt` renders `R.string.premium_monthly_disclosure` directly above `premium_buy_monthly_button`. |
| "Manage subscription" deep-links to Google Play for final `applicationId` | `PASS` | `PremiumScreen.kt` uses `BuildConfig.APPLICATION_ID` (`https://play.google.com/store/account/subscriptions?sku=ad_free_monthly&package=$packageName`). |
| "Restore purchases" button accessible | `PASS` | Exposed on both `PremiumScreen` (`premium_restore_button`) and `SettingsScreen` (`settings_restore_purchases_button`). |
| Pending purchases (`PENDING`) never grant Ad-Free until `PURCHASED` | `PASS` | `RealBillingManager.reconcilePurchases` grants entitlement & calls `acknowledgePurchase` strictly when `purchaseState == Purchase.PurchaseState.PURCHASED`. |
| Live checkout, pending UPI/cash, upgrade Monthly->Lifetime, refund revocation | `HUMAN` | Verify via Play Console **License testing** on Internal testing track. |

---

## 3. Target Audience, Deceptive Behavior & App Content

| Check | Status | Code / Config Evidence |
|---|---|---|
| Target audience 13+ declared consistently (`D1`) | `PASS` | `Settings -> About` (`settings_age_notice`: `"Twin is for players aged 13 and over."`), `SettingsScreen` fallback privacy dialog, `docs/PRIVACY_POLICY.md`, and `AdRequestConfigFactory`. |
| No fake/forced rating prompt or deceptive system dialogs | `PASS` | Zero Play Review/rating prompts or fake notifications/alerts in codebase. |
| Virtual coins disclosed cleanly (no real-world cash value) | `PASS` | Disclosed in `docs/STORE_LISTING.md` and `docs/PRIVACY_POLICY.md`; coins are earned automatically from runs and used only for in-app orb skins. |
| Store listing title/copy free of buzzwords ("Free", "#1", "Best" claim, emojis) | `PASS` | `app_name = "Twin"` (4 chars), Store title `"Twin: Dual Orb Dodge"` (20 chars <= 30 char limit), clean description in `docs/STORE_LISTING.md`. |
| Release `applicationId` & `https://` Privacy Policy URL guarded | `PASS` | `:app:checkReleaseIds` blocks release if `TWIN_APPLICATION_ID` contains `aistudio`/`example` or `TWIN_PRIVACY_POLICY_URL` is not `https://`. |

---

## 4. Permissions, Privacy & Local Data Safety

| Check | Status | Code / Config Evidence |
|---|---|---|
| Least-privilege permissions (no Camera, Location, Contacts, Storage, Mic, Notifications) | `PASS` | `AndroidManifest.xml` declares only `INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `com.google.android.gms.permission.AD_ID` (+ Billing-merged `com.android.vending.BILLING`). |
| Auto-backup excludes `twin_settings` DataStore so UMP consent & ad pacing do not leak across devices | `PASS` | `backup_rules.xml` and `data_extraction_rules.xml` `<include domain="database" path="twin.db"/>` while excluding `-shm`/`-wal`/`-journal` and omitting `datastore/twin_settings.preferences_pb`. |
| Local progress reset works cleanly while preserving active Ad-Free entitlement | `PASS` | `SettingsScreen` 2-step confirmation wipes Room `twin.db` tables & user settings while retaining `adFreeSource` / `adFreeLastVerifiedAtMs` and calling `billingManager.refreshEntitlements(force = true)`. |
| Room release DB migration safety (no destructive drop in release; self-recovery if unreadable) | `PASS` | `TwinDatabase.kt` restricts `fallbackToDestructiveMigration(dropAllTables = true)` to `BuildConfig.DEBUG` and uses `RecoveringOpenHelperFactory` in release to record non-fatal + recreate DB without crash-looping. Tested in `TwinMigrationAndRecoveryTest`. |
| In-app Privacy Policy button opens `https://` URL (with in-app dialog fallback if blank/no browser) | `PASS` | `SettingsScreen.kt` checks `BuildConfig.PRIVACY_POLICY_URL.startsWith("https://")` and launches `Intent.ACTION_VIEW` safely via `runCatching`. |
| Data Safety & App Content Play Console forms submitted + Privacy Policy hosted publicly | `HUMAN` | Follow `docs/DATA_SAFETY_ANSWERS.md` and `docs/PLAY_CONSOLE_ANSWERS.md`. |

---

## 5. Technical Quality, Large Screens & Google Play Targets

| Check | Status | Code / Config Evidence |
|---|---|---|
| Target SDK `36` (`compileSdk 36`, `minSdk 24`) | `PASS` | Configured in `app/build.gradle.kts` (`enableEdgeToEdge()`, `android:enableOnBackInvokedCallback="true"`, `android:appCategory="game"`). |
| 64-bit native library compliance | `PASS` | Pure Kotlin / Jetpack Compose / Play Services codebase with no custom `.so` binaries; fully compatible with 64-bit Play requirement. |
| Release code shrinking & resource shrinking enabled | `PASS` | `isMinifyEnabled = true`, `isShrinkResources = true`, `isDebuggable = false` on `release` build type (`app/build.gradle.kts` & `app/proguard-rules.pro`). |
| Zero synchronous disk/network blocking in `Application.onCreate` | `PASS` | `TwinApplication.onCreate` initializes `AudioEngine` asynchronously and runs Room/DataStore/Billing connection inside `container.appScope.launch`. |
| Process death & `Activity.recreate()` score/coin preservation without double-award | `PASS` | Fixed during R5 (`GameViewModel.kt` `sessionInitialized` guard + `SavedStateHandle` persistence + Room `runDao().existsById` idempotency). Verified in `GameLifecycleAndLargeScreenTest`. |
| Tablet / wide-screen responsive layout | `PASS` | `TwinTokens.MaxContentWidth` (`560.dp`) and `AdBanner` (`widthIn(max = 480.dp)`) keep cards/banners centered. Verified at `w840dp-h600dp` in `GameLifecycleAndLargeScreenTest`. |
| Google Play Pre-launch report, real AdMob/UMP/PGS testing & 12-tester x 14-day closed test | `HUMAN` | Requires Play Console Internal/Closed testing tracks and real devices. |
