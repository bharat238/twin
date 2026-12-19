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
- **Virtual coin balance and unlocked/equipped orb skins** (including milestone unlocks such as **Rival Slayer**; virtual cosmetic items only with zero monetary value). **Coins and unlocked orbs always stay on this phone** and are never synced to the social cloud database.
- Gameplay, audio, haptic, control, accessibility, and reminder settings.
- Social profile cache (excluded from Android Auto Backup so stale identities do not transfer across devices unexpectedly).
- Cached offline Google Play Billing entitlement state (`ad_free_monthly` / `ad_free_lifetime`), including a short SHA-256 hash of the purchase token for local state reconciliation.

You can erase local gameplay progress at any time via **Settings -> Reset Local Progress**, or delete all local data by uninstalling Twin.

---

## 2. Optional Social Profile & Google Sign-In Recovery (Friends, Squads & Challenges)
- Creating a **Player Profile** is **optional** and is never required to play solo (**Play** works completely offline and without an account).
- You can create a profile with **Firebase Anonymous Authentication**, or optionally use **Sign in with Google** (via Android Jetpack Credential Manager and Firebase Authentication) so your profile, friends, squads, and challenges survive app reinstalls:
  - **What Google Sign-In does:** Twin requests a Google ID token solely to sign into or link your **Firebase Authentication** account (preserving your existing UID when linking an anonymous profile). If your Google account already has a separate Twin profile, Twin asks before switching and never merges profiles silently.
  - **What Twin does NOT read or store:** Twin's application code and Firestore documents never read, request, or store your Google email address, legal name, phone number, contacts list, precise GPS location, or Google profile photo. Firebase Authentication processes the Google ID token strictly to verify your account identity (`uid`).
- Inside **Cloud Firestore** (protected by **Firebase App Check (Play Integrity)**), your profile stores:
  - Your Firebase User ID (`uid`) and Google-linked status
  - Your chosen **nickname** (`3–16` characters, filtered for abusive words) and lowercase prefix field (`nameLower`) when **Allow players to find me by nickname** is enabled, your selected **orb avatar ID**, and your selected **country flag code** (`country`, defaulting to device region and editable anytime)
  - Randomly generated friend, squad, and challenge invite codes (`TW-XXXXXX`, `TW-XXXX`, `TW-CH-XXXX`)
  - Your high score (`best`), weekly score (`weekBest`, ISO week in IST), run duration (`bestDurationMs`), optional SHA-256 run integrity hash (`runHash`), moderation visibility flag (`hidden`, set only by the app owner), run count milestone, consent-based friend requests and accepted friend connections, block list (`users/{uid}/blocked`), squad memberships (`squadIds`), and challenge attempts
  - Abuse reports you submit (reporter UID, target UID, reason category, timestamp)
- **What Other Players See:** As shown on your Profile (**Other players see** card) and in the **View player** sheet, signed-in players who look up your code, search discoverable nicknames, browse the **World Board (Top 50 Global / Country)** when **Let people find me by name** is enabled, view a shared squad/challenge, or appear on your friend list can see your nickname, orb avatar, selected country code, friend code, all-time best, and weekly best. Private friend edges (`users/{uid}/friends`), notification tokens (`users/{uid}/private/fcm`), and block lists (`users/{uid}/blocked`) remain readable only by your account.
- **Transport Security:** All network traffic uses HTTPS/TLS; cleartext HTTP is disabled via `network_security_config.xml`.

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
- Play Games does not request precise GPS location.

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
- `POST_NOTIFICATIONS` (Android 13+): requested **only** after you opt into social features (sending/accepting a friend request, joining a squad, or accepting a challenge) or toggle reminders in **Settings -> Notifications**. If you decline twice, Twin stops prompting automatically and shows a Settings link instead. Reminders are scheduled **locally on-device** with WorkManager using your device-local clock (maximum 1 per day, never during quiet hours `22:00 – 08:00` local time, and paused after 3 ignored reminders). If optional real-time push notifications are enabled on the backend (**Firebase Cloud Messaging**), Twin stores your FCM registration token, timezone offset, and notification category toggles strictly in your owner-only document (`users/{uid}/private/fcm`) and deletes it when you sign out or delete your profile.

Twin **never** requests location, camera, microphone, contacts, phone/SMS, or photo/storage permissions.

---

## 5. Sign Out, Data Deletion, Rights, and Contact
- **Sign Out (Keep Cloud Profile):** Open **Menu -> Profile icon -> Sign Out**. Twin clears Credential Manager state and local social caches on this phone while keeping your backed-up cloud profile, friends, squads, and scores intact for later sign-in.
- **Delete Social Profile (Permanent Cloud Deletion):** Open **Menu -> Profile icon -> Delete My Profile** and complete the two-step confirmation (plus Google confirmation if Firebase requires recent re-authentication). Twin deletes your user document (`users/{uid}`), notification document (`users/{uid}/private/fcm`), `friendCodes` entry, owned `friends` and `blocked` subcollections, outgoing friend requests, squad memberships, local run records, and Firebase Authentication account immediately.
- **Delete Local Data:** Erase anytime in **Settings -> Reset Local Progress**, or uninstall Twin.
- **Play Games Data:** Manage or delete Play Games activity directly in your **Google Account / Play Games** settings.
- **Ad Personalization:** Manage via **Settings -> Privacy settings** (where available) or your device's **Android Ads / Reset Advertising ID** settings.
- **Questions or Web Deletion Help:** Contact `[DEVELOPER NAME]` at `[CONTACT EMAIL]` or visit `[ACCOUNT DELETION HELP URL]`.
