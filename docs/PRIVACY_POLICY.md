# Privacy Policy — Twin

**Effective Date:** `[EFFECTIVE DATE]`  
**Developer:** `[DEVELOPER NAME]`  
**Contact:** `[CONTACT EMAIL]`  

Twin is a single-player mirrored arcade game. We do not operate a developer-hosted account server and we do not sell your personal information.

**Twin is for players aged 13 and over.** It is not directed at children under 13 (or under the applicable age of digital consent in your region), and we do not knowingly collect personal information from children.

---

## 1. Data Stored Locally on Your Device
Twin stores gameplay state locally using Android Room and Jetpack DataStore:
- Best score, total passes/runs/play time, and recent run scores (pruned locally to the top/recent 50 runs).
- Virtual in-game coin balance and unlocked/equipped orb skins (virtual cosmetic items only; no real-world monetary value).
- Gameplay, audio, haptic, control, and accessibility settings.
- Cached offline Google Play Billing entitlement state (`ad_free_monthly` / `ad_free_lifetime`), including a short SHA-256 hash of the purchase token for local state reconciliation.

You can erase local progress at any time via **Settings -> Reset Local Progress**, or delete all local data by uninstalling Twin.

---

## 2. Third-Party Services Used in Twin

### Google AdMob & User Messaging Platform (UMP)
- Free users see Interstitial ads between runs (respecting pacing rules) and optional Rewarded ads provided by **Google AdMob** (`play-services-ads`).
- AdMob may collect and process your **Advertising ID (`AD_ID`)**, IP-derived approximate location/country, device diagnostics, and ad interaction metrics to deliver and measure ads.
- Twin configures AdMob with `TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE`, `TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE`, and `MAX_AD_CONTENT_RATING_T`.
- Where required (such as EEA/UK and applicable US states), **Google UMP** presents a consent prompt before ad requests begin. You can review or update consent anytime in **Settings -> Privacy settings** (shown where required by law).
- Purchasing **Go Ad-Free** (`ad_free_monthly` or `ad_free_lifetime`) stops ad initialization and ad requests in Twin.

### Google Play Games Services (v2)
- Signing in with **Google Play Games** is optional.
- If you sign in, Twin submits your score to Google Play Games Services and displays your Play Games **gamertag** and worldwide **World Ranking** (`All time`, `Weekly`, `Today`).
- Twin does **not** request, read, or display your country or precise location.

### Google Play Billing
- Ad-free purchases (`ad_free_monthly` auto-renewing subscription and `ad_free_lifetime` one-time purchase) are processed by **Google Play Billing** using your Google Account.
- Twin receives purchase state and tokens from Google Play solely to grant, acknowledge, and restore your Ad-Free status on your device. Payment methods and billing details are never shared with us.
- Subscriptions auto-renew until cancelled in **Google Play Store -> Payments & subscriptions -> Subscriptions**.

### Crash Reporting & Diagnostics
- The current Twin build ships with `NoOpCrashReporter` and does **not** include an active third-party crash reporting SDK (such as Firebase Crashlytics).
- If you later add `app/google-services.json` and enable Firebase Crashlytics (documented in `docs/real_impl/RealCrashReporter.kt.txt`), non-fatal technical error diagnostics (without player names, email addresses, or raw purchase tokens) may be sent to Firebase Crashlytics to improve app stability. Update this paragraph and your Play Console Data Safety form before shipping any build with Crashlytics enabled.

---

## 3. Permissions
Twin declares only `INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `com.google.android.gms.permission.AD_ID`, and Google Play `BILLING`.
Twin never requests location, camera, microphone, contacts, photos/storage, or notification permissions.

---

## 4. Data Deletion, Rights, and Contact
- **Local Data:** Erase anytime in **Settings -> Reset Local Progress**, or uninstall Twin.
- **Play Games Data:** Manage or delete Play Games activity directly in your **Google Account / Play Games** settings.
- **Ad Personalization:** Manage via **Settings -> Privacy settings** (where available) or your device's **Android Ads / Reset Advertising ID** settings.
- **Questions or Requests:** Contact `[DEVELOPER NAME]` at `[CONTACT EMAIL]`.
