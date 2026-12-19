# Twin Google Play Policy Self-Audit

Status legend:
- **`PASS`** — Verified directly in source files, build scripts, or unit/Robolectric tests.
- **`FIX`** — Defect found and resolved in this branch.
- **`HUMAN`** — Cannot be verified offline in the build container; requires a physical Android phone, Internal testing track, or Play Console submission.

---

## 1. Ads, Consent (UMP), and Monetization Policy

| Check | Status | Code / Config Evidence |
|---|---|---|
| UMP GDPR consent runs before `MobileAds.initialize()` | `PASS` | `SplashScreen` calls `consentController.startGatherConsent(...)`; `TwinNavHost` initializes `adsManager` only when `canRequestAds && firstCheckDone && !isAdFree`. |
| Ad request configuration locks 13+ / non-child-directed (`T`-max) before init | `PASS` | `RealAdsManager.initialize()` calls `MobileAds.setRequestConfiguration(AdRequestConfigFactory.build13PlusConfig())` before `MobileAds.initialize(...)`. Tested in `AdPolicyTest`. |
| Privacy options entry point available when required by UMP | `PASS` | `SettingsScreen` renders `settings_privacy_options_button` whenever `consentController.privacyOptionsRequired` emits `true`. |
| Interstitial never shown on launch or first 2 completed runs | `PASS` | `AdPolicy.shouldShowInterstitial`: blocks when `completedRunsCount <= 2`. Tested in `AdPolicyTest`. |
| Interstitial spacing (>= 2 runs apart, >= 40s, >= 8s run, 1.2s touch grace, 10s premium grace, skipped after rewarded) | `PASS` | Enforced centrally in `AdPolicy.shouldShowInterstitial`. |
| Rewarded ad strictly opt-in & granted only on `onUserEarnedReward` | `PASS` | Triggered only from Game Over `Continue - watch ad` button inside `RealAdsManager.showRewarded`. |
| Zero banner ads (interstitial post-run & opt-in rewarded Continue only; zero ads on all social screens) | `PASS` | `AdBanner.kt`, `AdView`, and `AD_BANNER_ID` remain removed; Menu, Profile, Compete, Squads, Challenges, Leaderboard, Skins, and Settings have zero ads. |
| Sample AdMob IDs blocked in release builds | `PASS` | `:app:checkReleaseIds` fails `bundleRelease`/`assembleRelease` if any `3940256099942544` test ID remains without `-PallowTestIds=true`. |
| Real AdMob fill, UMP EEA form rendering, & zero test-policy warnings | `HUMAN` | Verify on physical phone using Internal testing build after setting live AdMob IDs and publishing UMP message. |

---

## 2. Subscriptions & In-App Products (Play Billing `9.1.0`)

| Check | Status | Code / Config Evidence |
|---|---|---|
| Subscription auto-renewal & cancellation disclosure visible before purchase | `PASS` | `PremiumScreen.kt` renders `R.string.premium_monthly_disclosure` directly above `premium_buy_monthly_button`. |
| "Manage subscription" deep-links to Google Play for final `applicationId` | `PASS` | `PremiumScreen.kt` uses `BuildConfig.APPLICATION_ID`. |
| "Restore purchases" button accessible | `PASS` | Exposed on both `PremiumScreen` and `SettingsScreen`. |
| Pending purchases (`PENDING`) never grant Ad-Free until `PURCHASED` | `PASS` | `RealBillingManager.reconcilePurchases` grants & acknowledges strictly on `Purchase.PurchaseState.PURCHASED`. |
| Live checkout, pending UPI/cash, upgrade Monthly->Lifetime, refund revocation | `HUMAN` | Verify via Play Console **License testing** on Internal testing track. |

---

## 3. Social Identity, Moderation, Privacy & Notifications

| Check | Status | Code / Config Evidence |
|---|---|---|
| Optional social profile (never forced at launch, no email/real name/phone/contacts/location) | `PASS` | Anonymous Firebase Auth (`ensureSignedIn`) triggered only when user creates a `PlayerProfile` in `ProfileScreen` or inline bottom sheet. `FakeSocialBackend` works offline when Firebase is unconfigured. |
| Nickname & squad name profanity/repetition filtering | `PASS` | `NicknameValidator` + `assets/blocked_words.txt` (English, Hindi, Kannada transliterations) checked client-side and length/charset enforced in `firestore.rules`. |
| Report & Block player controls for social interactions | `PASS` | `CompeteScreen` Friends overflow menu (`Remove Friend`, `Block Player`, `Report` -> `OFFENSIVE_NAME`, `CHEATING_SCORE`, `SPAM`). Writes create-only `reports/{id}` doc and filters blocked UIDs across Friends/Squads. |
| In-app Account / Social Profile Deletion | `PASS` | `ProfileScreen` 2-step confirmation (`Delete My Profile` -> `Delete Forever`) deletes `users/{uid}`, friend edges, and squad memberships in `SocialBackend.deleteProfile()`. Local progress reset preserved on `SettingsScreen`. |
| Notification permission (`POST_NOTIFICATIONS`) gated behind social action + explainer sheet | `PASS` | `ProfileScreen` / `SettingsScreen` show explainer sheet; after 2 denials Twin never auto-prompts again and links to Android Settings. 3 channels (`challenges`, `friends`, `reminders`); optional FCM token stored owner-only in `users/{uid}/private/fcm` and deleted on sign-out/delete. |
| Local notification safeguards (quiet hours 22:00–08:00, 1/day cap, 3-ignored backoff, played-today suppression, stale >48h suppression) | `PASS` | Enforced in `TwinReminderPolicy` and `TwinReminderWorker`, using WorkManager periodic 24h job (no exact alarms). |
| Score plausibility, RunRecord hash chain & transport hardening (`M6` / `V5`) | `PASS` | `ScorePlausibility` (`0..1000`, `>= 300 ms/pt`, `<= 4 h`, statistical flags), `RunRecorder` (SHA-256 hash chain, max 3 records), `firestore.rules` (admin-only `hidden` flag, optional `runHash`), `network_security_config.xml` (`cleartextTrafficPermitted="false"`). |

---

## 4. Permissions, Backup Exclusion, Accessibility & Release Gate

| Check | Status | Code / Config Evidence |
|---|---|---|
| Least-privilege permissions (no Camera, Location, Contacts, Storage, Mic) | `PASS` | `AndroidManifest.xml` declares only `INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `POST_NOTIFICATIONS` (optional explainer flow), `AD_ID`, and Billing. `TwinFirebaseMessagingService` has `android:exported="false"`. |
| Backup disabled (`allowBackup="false"`) and `twin.db` / DataStore files excluded (`B3` / `V0`) | `PASS` | `AndroidManifest.xml` sets `android:allowBackup="false"`, and `backup_rules.xml` / `data_extraction_rules.xml` exclude `twin.db`, `twin_settings.preferences_pb`, and `twin_social.preferences_pb`. |
| Room `version = 4` explicit migration safety (no destructive drop in release) | `PASS` | `TwinDatabase.kt` includes `MIGRATION_2_3` and `MIGRATION_3_4` (`challenge_stats` table); destructive fallback restricted to `BuildConfig.DEBUG`. |
| Touch targets (`>= 48.dp`), WCAG `4.5:1` contrast & jargon-free copy (`M7`) | `PASS` | Fixed `TwinSegmentedControl`, `menu_rival_prompt`, `menu_challenge_choose_friend` to `48.dp`; `readableOnAccent` + `orbB` confirm text verified in `UxAndAccessibilityAuditTest` (3/3); 407 strings audited cleanly. |
| Release gate & account deletion page (`M8`) | `PASS` | `docs/ACCOUNT_DELETION.md` ready to host; `scripts/release_gate.sh` checks static rules, permissions, JS syntax, unit tests, and invokes `scripts/verify_release.sh` when an AAB/APK is built. |
| Google Play Pre-launch report, signed AAB gate, real Firebase rules/App Check, PGS/Billing/AdMob, 12-tester closed test | `HUMAN` | Follow `docs/RELEASE_CHECKLIST.md`, `docs/LAUNCH_PLAN.md`, and `docs/QA_REPORT.md`. |

