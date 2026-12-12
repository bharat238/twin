# Twin v2 Fix Report (F1–F9) — Historical

> **Historical Note:** This report documents Twin v2 (`F1–F9`). Any references below to banner ads / `AdaptiveBanner` / `TWIN_AD_BANNER_ID` are historical only; all banner ads were removed in Twin v4 (Twin uses interstitial and rewarded ads only).

## Environment & Git Status Disclosure
- **No `.git` repository in workspace (`NO_GIT_REPO`)**: The AI Studio cloud container workspace contains the project source tree without a `.git` directory, so per-fix `git commit` / `git push` / `git rm` commands could not be executed locally. All source edits, file deletions (F8), builds, and unit/Robolectric tests were executed directly in `/app/applet` and verified with Gradle (`gradle ... --console=plain`; `./gradlew` is not installed in this container).
- **Guardrails Preserved**:
  - `signingConfigs` (`release`, `debugConfig`) and `signingConfig` assignments in `app/build.gradle.kts` were left completely untouched (**G1**).
  - Core game simulation rules, difficulty constants, fairness logic, `READY`/`PAUSED` `stepFrame(0.0, trackFps = false)`, and snapshot sync logic were left untouched (**G2**).
  - SDK signatures (`LeaderboardsClient.loadLeaderboardMetadata`, `LeaderboardVariant.NUM_SCORES_UNKNOWN`, `ProductDetails.SubscriptionOfferDetails`, `PricingPhase`, `ConsentInformation.canRequestAds`) were verified via `javap` against cached Gradle JARs before editing (**G5**).
  - Prior emulator error log (`E/IPCThreadState: error: -28 (No space left on device)`) originates from host/streaming-emulator storage exhaustion rather than application logic.

---

## Summary of Fixes (F1–F9)

### F1 — Continue Runs Count for Personal Best and Leaderboard
- **Confirmed Bug**: `TwinRepositoryImpl.applyRunSummary` gated `newBest` with `eligibleForBest = !summary.continued`, and `GameViewModel.syncLeaderboardAfterRun` bailed when `summary.continued` was true.
- **Fix**:
  - Added `priorNewBestBonusPaid: Boolean = false` to `RunSummary` (`app/src/main/java/com/example/twin/domain/model/Models.kt`).
  - Updated `TwinRepositoryImpl.applyRunSummary` (`app/src/main/java/com/example/twin/data/repo/TwinRepositoryImpl.kt`) so `newBest = summary.score > previousBest` for both normal and continuation runs, while awarding the 25-coin new-best bonus at most once per run (`newBest && !summary.priorNewBestBonusPaid && summary.score >= EconomyConfig.NEW_BEST_MIN_SCORE`) and keeping `coinsDeltaForContinuation` delta accounting.
  - Updated `GameViewModel` (`app/src/main/java/com/example/twin/ui/game/GameViewModel.kt`) to track `firstDeathPaidNewBestBonus` and remove `|| summary.continued` from `syncLeaderboardAfterRun`.
- **Tests**: Updated `app/src/test/java/com/example/twin/data/ContinueDeltaTest.kt` covering all cases `(a)`–`(e)` plus only-continuation-beating-old-best (6 tests passing).

### F2 — EEA/UK UMP Consent Form Must Not Be Cancelled
- **Confirmed Bug**: `SplashScreen` wrapped consent gathering in `withTimeoutOrNull(1_500)` and `RealConsentController.gatherConsent` wrapped the entire UMP flow in `withTimeoutOrNull(3_000)`, cancelling `loadAndShowConsentFormIfRequired` if a user took longer than 1.5s/3s to answer.
- **Fix**:
  - Added `UmpBridge` / `AndroidUmpBridge` and injected `appScope` into `RealConsentController` (`app/src/main/java/com/example/twin/platform/ads/AdsAndConsent.kt`, wired in `app/src/main/java/com/example/twin/di/AppContainer.kt`).
  - Applied the 3s `withTimeoutOrNull` strictly to `umpBridge.requestConsentInfoUpdate`, never to `loadAndShowConsentFormIfRequired`.
  - Re-reads `canRequestAds()` and `isPrivacyOptionsRequired()` even when info update fails, added single-flight `AtomicBoolean` guards (`isGatherRunning`, `isFormShowing`), gameplay suppression (`canShowFormNow`), and `retryIfNeededOnStart` throttled to 60s.
  - Updated `SplashScreen` (`app/src/main/java/com/example/twin/ui/screens/SplashAndConsentScreens.kt`) to start consent in `appScope` and join with a 1.5s navigation timeout without cancelling the UMP flow, and added `ON_START` retry hook in `TwinNavHost` (`app/src/main/java/com/example/twin/ui/nav/TwinNavHost.kt`).
- **Tests**: Created `app/src/test/java/com/example/twin/platform/ConsentControllerTest.kt` (3 tests passing).

### F3 — Block Release Builds with Sample or Placeholder IDs
- **Confirmed Bug**: `app/build.gradle.kts` had no release-build check preventing Google sample AdMob IDs (`3940256099942544`) or placeholder Play Games IDs (`000000000000`, `REPLACE_WITH_*`) from shipping.
- **Fix**:
  - Registered configuration-cache-safe `checkReleaseIds` task in `app/build.gradle.kts` validating all six `TWIN_*` properties (`TWIN_ADMOB_APP_ID`, `TWIN_AD_BANNER_ID`, `TWIN_AD_INTERSTITIAL_ID`, `TWIN_AD_REWARDED_ID`, `TWIN_GAME_SERVICES_PROJECT_ID`, `TWIN_LEADERBOARD_ID`) unless `-PallowTestIds=true` is passed.
  - Attached `dependsOn(checkReleaseIds)` to `bundleRelease`, `assembleRelease`, `packageReleaseBundle`, and `packageRelease`.
  - Documented the guard and `-PallowTestIds=true` override in `docs/RELEASE_CHECKLIST.md` Section E.
- **Verification**: Confirmed `gradle :app:bundleRelease --console=plain` fails cleanly on `checkReleaseIds` listing all 6 placeholder properties, while `gradle :app:checkReleaseIds -PallowTestIds=true` and `gradle :app:compileReleaseKotlin -PallowTestIds=true` pass.

### F4 — Leaderboard Total Player Count & Dynamic Top X%
- **Confirmed Bug**: `RealPlayGamesManager.loadMyRank` returned `totalPlayers = null`, so `"Top X%"` never appeared in stats, game over, or menu surfaces.
- **Fix**:
  - Verified `LeaderboardsClient.loadLeaderboardMetadata(String, boolean)` and `LeaderboardVariant.getNumScores()` / `NUM_SCORES_UNKNOWN` in cached `play-services-games-v2-22.1.0-api.jar`.
  - Added `RankMath.topPercent` and concurrent `loadLeaderboardMetadata` with a 5-minute `totalPlayersCache` inside `RealPlayGamesManager.loadMyRank` (`app/src/main/java/com/example/twin/platform/games/PlayGamesManager.kt`).
  - Added string resources (`app/src/main/res/values/strings.xml`) and rendered `"of N · Top X%"` (and `"World #rank · Top X%"` on Menu) in `StatsAndLeaderboardsScreens.kt`, `GameOverlays.kt`, and `MenuScreen.kt` when `totalPlayers > 0`, hiding cleanly when unknown.
- **Tests**: Added `rank math computes top percent across edge cases and hides unknown totals` in `app/src/test/java/com/example/twin/platform/PlayGamesAndLeaderboardTest.kt`.

### F5 — Wait for Initial Play Billing Check Before Showing Ads
- **Confirmed Bug**: Expired monthly cache resolved to `isAdFree = false` at launch before `RealBillingManager.connect()` finished querying Play Billing, allowing early banners/interstitials before billing status was known.
- **Fix**:
  - Added `firstCheckDone: Boolean = false` to `AdFreeState`, `BillingIds.FIRST_CHECK_TIMEOUT_MS = 5_000L`, and a 5s safety timeout in `RealBillingManager.connect()` and `FakeBillingManager.connect()` (`app/src/main/java/com/example/twin/platform/billing/BillingManager.kt`).
  - Gated `AdPolicy.shouldShowInterstitial` (`AdsAndConsent.kt`), `AdaptiveBanner` (`AdBanner.kt`), and `TwinNavHost`'s `adsManager.initialize()` effect on `firstCheckDone`.
  - Updated callers in `GameViewModel.kt`, `MenuScreen.kt`, `StatsAndLeaderboardsScreens.kt`, `SkinsAndShopScreens.kt`, `GameScreen.kt`, and `GameOverlays.kt`.
- **Tests**: Added tests in `AdPolicyTest.kt` and `EntitlementAndBillingTest.kt`.

### F6 — Preserve Lifetime Entitlement on Monthly Callback & Pick Recurring Subscription Price
- **Confirmed Bug**:
  1. `reconcilePurchases(..., celebrateNewPurchase = true)` computed entitlements from the delta purchase list alone, risking temporary `LIFETIME` -> `MONTHLY` downgrade if `AD_FREE_MONTHLY` arrived incrementally.
  2. Monthly `ProductDetails` selection picked `.firstOrNull()` across offers and pricing phases, risking showing `"Free"` / `0` micros from an intro trial phase instead of the recurring price.
- **Fix**:
  - Added `EntitlementPolicy.resolveIncrementalWithStored` so incremental purchase callbacks merge against stored Room `"PURCHASED"` rows, and triggered `refreshEntitlements(force = true)` after `handleUpdatedPurchases` (`BillingManager.kt`).
  - Verified `SubscriptionOfferDetails` and `PricingPhase` in cached `billing-9.1.0-api.jar` and added `BillingOfferSelector.selectMonthlyOffer` + `BillingOfferSelector.recurringFormattedPrice` to prefer the base recurring offer and select the recurring non-zero `PricingPhase`.
- **Tests**: Added 3 tests in `EntitlementAndBillingTest.kt` (incremental monthly keeps lifetime, refunding lifetime falls back to monthly, trial-phase price skipped).

### F7 — Skip Interstitials on Back from READY or DEAD Slow-Mo
- **Confirmed Bug**: `GameScreen.kt` `BackHandler` routed `Phase.READY` and all `Phase.DEAD` (including before `showGameOverCard == true`) through `viewModel.maybeShowInterstitialBeforeExitOrRetry`.
- **Fix**: Updated `BackHandler` in `app/src/main/java/com/example/twin/ui/game/GameScreen.kt` so `Phase.READY` and `Phase.DEAD` with `!uiState.showGameOverCard` exit immediately without invoking interstitial logic, while `Phase.DEAD` with `uiState.showGameOverCard` preserves the interstitial check.
- **Tests**: Created `app/src/test/java/com/example/twin/ui/GameBackNavigationTest.kt` (3 tests passing covering READY Back, DEAD slow-mo Back, and DEAD card Back).

### F8 — Remove Unused Workspace Attachment Files
- **Confirmed Bug**: Five uploaded reference/prompt attachments lived under `/public/assets/aistudio/` unused by any Gradle/code target.
- **Fix**: Removed all 5 files:
  - `/public/assets/aistudio/Twin_Demo_86d8032b.html`
  - `/public/assets/aistudio/Paste_December_01__2026_-_8_20PM_424e6629`
  - `/public/assets/aistudio/Paste_December_03__2026_-_1_23PM_6a18fd0c`
  - `/public/assets/aistudio/Paste_December_06__2026_-_2_23PM_3ddc3799`
  - `/public/assets/aistudio/image_71427bcd.png`
- Verified `public/assets/aistudio/` is empty and no build or source code references remain.

### F9 — Replace `Build.FINGERPRINT == "robolectric"` Production Checks with Injected Flags
- **Confirmed Bug**: Seven `Build.FINGERPRINT.equals("robolectric", ...)` checks were scattered across production code (`TwinApplication.kt`, `AppContainer.kt`, `AdsAndConsent.kt`, `BillingManager.kt`, `PlayGamesManager.kt`, `AdBanner.kt`).
- **Fix**:
  - Parameterized `AppContainer` (`useRealAds`, `useRealBilling`, `useRealPlayGames`, plus `useRealSdks` convenience constructor) defaulting to `BuildConfig.ENABLE_REAL_*`.
  - Opened `TwinApplication` with `protected open fun createContainer(): AppContainer` and replaced `Build.FINGERPRINT` check with `container.useRealPlayGames`.
  - Injected `useRealAds`, `useRealBilling`, `useRealPlayGames` into `RealConsentController`, `RealAdsManager`, `RealBillingManager`, `RealPlayGamesManager`, and `AdaptiveBanner`.
  - Added `app/src/test/java/com/example/TestTwinApplication.kt` and `app/src/test/resources/robolectric.properties` so all Robolectric tests run with `useRealSdks = false`.
  - Updated `EntitlementAndBillingTest.kt` and `PlayGamesAndLeaderboardTest.kt` to use an in-memory `SettingsRepository`, and wrapped `SettingsStore` DataStore `edit` calls in `withContext(Dispatchers.IO)` (`SettingsStore.kt`) so DataStore `transactionMutex` never deadlocks on Robolectric's main thread.
- **Verification**: `grep -rnE "robolectric|FINGERPRINT" app/src/main` returns 0 matches.

---

## Container Verification Results

| Check Command | Outcome | Notes |
|---|---|---|
| `gradle :app:testDebugUnitTest :app:assembleDebug --console=plain` | **PASSED** (`BUILD SUCCESSFUL`) | **22 suites, 59 tests, 0 failures, 0 errors, 0 skipped** |
| `gradle :app:bundleRelease --console=plain` | **Blocked as designed** | `:app:checkReleaseIds FAILED` listing all 6 placeholder `TWIN_*` properties (F3) |
| `gradle :app:compileReleaseKotlin -PallowTestIds=true --console=plain` | **PASSED** (`BUILD SUCCESSFUL`) | Release Kotlin & KSP compilation verified |
| `grep -rnE "robolectric\|FINGERPRINT" app/src/main` | **PASSED** (exit 1, 0 matches) | Zero `robolectric`/`FINGERPRINT` checks in `app/src/main` (F9) |

---

## Items Requiring Physical Phone / Play Console Verification (Cannot Verify in Container)
The AI Studio container has no physical Android device, Google Play Store app, Play Services/Play Games account session, or production upload keystore. Before publishing to Production, manually verify on a real phone via **Play Console Internal testing** after setting production IDs in `gradle.properties`:
1. **Signing & Upload Bundle**: Provision `my-upload-key.jks` (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) and build/upload `gradle :app:bundleRelease` without `-PallowTestIds=true`.
2. **UMP EEA/UK Consent Form (F2)**: Test on a device in EEA/UK (or UMP debug geography) and confirm `loadAndShowConsentFormIfRequired` stays responsive beyond 3s, transitions `canRequestAds` after consent, retries offline on `ON_START` once per 60s, and never opens mid-gameplay.
3. **AdMob Ads & Adaptive Banners (F5, F7)**: Confirm banners, interstitials, and rewarded Continue ads wait for `firstCheckDone`, never show for ad-free users, and never fire when pressing Back from `READY` or `DEAD` slow-mo.
4. **Google Play Games v2 (F1, F4)**: Sign in interactively with a registered tester account, set a new personal best via a rewarded Continue run, verify leaderboard submission succeeds, and confirm `World #rank · Top X%` populates from `loadLeaderboardMetadata`.
5. **Google Play Billing 9.1.0 (F6)**: Test `ad_free_monthly` (including free-trial/intro offer price display `"$0.99"` or localized recurring price), upgrade to `ad_free_lifetime` without losing lifetime status, restore, and license-tester refund fallback.
