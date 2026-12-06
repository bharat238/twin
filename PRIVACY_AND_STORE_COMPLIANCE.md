# Privacy & Play Policy Compliance Summary

See full public policy draft in `docs/PRIVACY_POLICY.md` and store copy in `docs/STORE_LISTING.md`.

## 1. Local & Cloud Data Breakdown
- **Developer Backend:** None. No custom server or developer-hosted user accounts exist in v1.
- **Local Storage (Room + DataStore):** Best score, coins, unlocked orb skins, run stats, ad-pacing timestamps, and cached offline ad-free entitlement status stay on-device. Resettable anytime in **Settings -> Reset Local Progress** (preserving active ad-free status).
- **Third-Party Google SDKs:**
  - **Google AdMob (`play-services-ads:25.5.0`) + UMP:** Advertising ID and ad events, consent-gated before ad SDK initialization.
  - **Google Play Games Services v2 (`play-services-games-v2:22.1.0`):** Optional sign-in for worldwide leaderboard (`All time` / `Weekly` / `Today`).
  - **Google Play Billing (`billing-ktx:9.1.0`):** Handles `ad_free_monthly` subscription and `ad_free_lifetime` one-time purchase.

## 2. Play Data Safety Answers
- **Advertising ID / Device IDs:** Yes (shared with Google AdMob unless user is Ad-Free).
- **Purchase History:** Yes (Google Play Billing purchases; not shared with third parties).
- **App Activity / Game Scores:** Yes (Play Games Services when signed in).
- **Data Sold:** No.

## 3. Permissions Audit (`app/src/main/AndroidManifest.xml` & Merged Release Manifest)
- Declared: `INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `com.google.android.gms.permission.AD_ID`.
- Library-merged: `com.android.vending.BILLING` (from Billing 9.1.0), plus standard AndroidX / Play Services AdServices / WorkManager permissions.
- Zero dangerous runtime permissions requested (no camera, location, contacts, microphone, storage, or notifications).
