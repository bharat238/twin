# Privacy Policy — Twin

**Effective Date:** `[EFFECTIVE DATE]`  
**Developer:** `[DEVELOPER NAME]`  
**Contact:** `[CONTACT EMAIL]`  

Twin is a mirrored one-finger arcade game with optional friends, squads, and score challenges. We do not sell your personal information.

**Twin is for players aged 13 and over.** It is not directed at children under 13 (or under the applicable age of digital consent in your region), and we do not knowingly collect personal information from children.

---

## 1. Data Stored Locally on Your Device
Twin stores gameplay and preference data locally using Android Room (`twin.db`) and Jetpack DataStore:
- Best score, challenge win count, total passes/runs/play time, and recent run scores (pruned locally to the top/recent 50 runs).
- Virtual in-game coin balance and unlocked/equipped orb skins (including milestone unlocks such as **Rival Slayer**; virtual cosmetic items only with zero monetary value).
- Gameplay, audio, haptic, control, accessibility, and reminder settings.
- Social profile cache (excluded from Android Auto Backup so stale anonymous identities do not transfer across devices).
- Cached offline Google Play Billing entitlement state (`ad_free_monthly` / `ad_free_lifetime`), including a short SHA-256 hash of the purchase token for local state reconciliation.

You can erase local gameplay progress at any time via **Settings -> Reset Local Progress**, or delete all local data by uninstalling Twin.

---

## 2. Optional Social Profile (Friends, Squads & Challenges)
- Creating a **Player Profile** is **optional** and is never required to play solo or view the World Ranking.
- If you create a profile, Twin uses **Firebase Anonymous Authentication**, **Cloud Firestore**, and **Firebase App Check (Play Integrity)** to store only:
  - A randomly generated anonymous User ID (`uid`)
  - Your chosen **nickname** (3–16 characters, filtered for abusive words; never an email or verified real name) and **orb avatar ID**
  - Randomly generated friend, squad, and challenge invite codes (`TW-XXXXXX`, `TW-XXXX`, `TW-CH-XXXX`)
  - Your high score, weekly score (ISO week in IST), run count milestone, consent-based friend requests and accepted friend connections, block list (`users/{uid}/blocked`), squad memberships, and challenge attempts
  - Note on visibility: When you create a profile, your chosen nickname, orb avatar, friend code, and best score are readable by other signed-in players who look up your code, view a shared squad/challenge, or load friend standings. Your private friend list edges and block list are readable only by your account.
  - Abuse reports you submit (reporter UID, target UID, reason enum, timestamp)
- Twin **never** collects or requests your email address, real name, phone number, contacts list, precise location, or country for the social backend.

---

## 3. Third-Party Services Used in Twin

### Google AdMob & User Messaging Platform (UMP)
- Free users see Interstitial ads between runs (respecting pacing rules) and optional Rewarded ads provided by **Google AdMob** (`play-services-ads`). No ads are shown on Menu, Profile, Compete, Squads, or Challenge screens.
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
- Subscriptions auto-renew until cancelled in **Google Play Store -> Payments & subscriptions -> Subscriptions**.

### Google Play Install Referrer & Invite Links
- Invite links point to Twin's Google Play listing with a referral code (`twin_*`). Once after installation, Twin reads the **Google Play Install Referrer** API solely to pre-fill an invite code if you tapped a friend, squad, or challenge link. No tracking profiles or external ad attribution chains are created.

### Crash Reporting & Diagnostics
- The current Twin build ships with `NoOpCrashReporter` and does **not** send crash telemetry to Firebase Crashlytics unless explicitly configured in a later release build.

---

## 4. Permissions & Local Notifications
Twin declares:
- `INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `com.google.android.gms.permission.AD_ID`, and Google Play `BILLING`.
- `POST_NOTIFICATIONS` (Android 13+): requested **only** after you opt into social features (sending/accepting a friend request, joining a squad, or accepting a challenge) or toggle reminders in **Settings -> Notifications**. Reminders are scheduled **locally on-device** with WorkManager using your device-local clock (maximum 1 per day, never during quiet hours `22:00 – 08:00` local time, and paused after 3 ignored reminders).

Twin **never** requests location, camera, microphone, contacts, phone/SMS, or photo/storage permissions.

---

## 5. Data Deletion, Rights, and Contact
- **Delete Social Profile (Cloud Data):** Open **Menu -> Profile icon (top bar) -> Delete My Profile** and complete the two-step confirmation. Twin deletes your anonymous user document, `friendCodes` entry, owned friend edges, owned block list, outgoing friend requests, and squad memberships from Firestore immediately.
- **Delete Local Data:** Erase anytime in **Settings -> Reset Local Progress**, or uninstall Twin.
- **Play Games Data:** Manage or delete Play Games activity directly in your **Google Account / Play Games** settings.
- **Ad Personalization:** Manage via **Settings -> Privacy settings** (where available) or your device's **Android Ads / Reset Advertising ID** settings.
- **Questions or Web Deletion Help:** Contact `[DEVELOPER NAME]` at `[CONTACT EMAIL]` or visit `[ACCOUNT DELETION HELP URL]`.
