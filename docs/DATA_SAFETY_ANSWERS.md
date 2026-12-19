# Google Play Data Safety Questionnaire Answers — Twin

> Fill out the **App content -> Data safety** form in Play Console using the verified answers below. Before submitting, cross-check the latest official Data Safety disclosure pages for **Google AdMob (`play-services-ads:25.5.0`)**, **Firebase Auth, Cloud Firestore, App Check & Messaging (`firebase-bom:35.1.0`)**, **Play Games Services (`play-services-games-v2:22.1.0`)**, and **Google Play Billing (`billing-ktx:9.1.0`)**.

---

## 1. Overview Questions
| Question | Answer | Notes |
|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** | Firebase Auth/Firestore (optional social profile, scores & optional Google Sign-In backup), Google AdMob/UMP, Play Games Services v2, and Google Play Billing. |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | Firebase Auth/Firestore/Messaging, Credential Manager, Play Services, AdMob, UMP, and Play Billing communicate over HTTPS/TLS. `network_security_config.xml` explicitly forbids cleartext HTTP traffic (`cleartextTrafficPermitted="false"`). |
| Do you allow users to create an account in your app? | **Yes** *(optional social profile via Firebase Anonymous Auth or Google Sign-In)* | Creating a **Player Profile** signs into Firebase Anonymous Auth or optional **Sign in with Google** (via Android Jetpack Credential Manager) and stores nickname, orb skin, country code, discoverability flag, consent-based friend requests & connections, block list, squad/challenge links (`squadIds`), and scores. Solo gameplay works without an account. |
| Account / Data deletion URL & in-app path | **In-app:** **Menu -> Profile Avatar -> Delete My Profile** (2-step confirm, with Google re-authentication prompt when Firebase requires a recent sign-in, removes Firestore `users/{uid}`, `users/{uid}/private/fcm`, `friendCodes`, owned `friends`/`blocked` subcollections, outgoing `friendRequests`, squad memberships, local run records, and Firebase Auth user). **Sign Out** clears device caches & FCM token while keeping cloud backup. **Web URL:** Host `docs/ACCOUNT_DELETION.md` at `[ACCOUNT DELETION HELP URL]` referencing the in-app path and `[CONTACT EMAIL]`. | Local Room/DataStore data (including coins & orb unlocks, which stay device-local) can be wiped in **Settings -> Reset Local Progress** or by uninstalling; Play Games scores are managed via Google Account. |

---

## 2. Data Types Matrix

| Category -> Data Type | Collected | Shared | Ephemeral? | Required or Optional? | Purposes | Source in Twin |
|---|---|---|---|---|---|---|
| **Personal info -> User IDs / In-game Nickname / Selected Country Code** | **Yes** | **Yes (within app)** *(nickname, orb avatar, country flag code, friend code, all-time best, and weekly best are visible to signed-in players in World Board Top 50, View player, lookups, discoverable search, squads, challenges, and friends lists)* | No | Optional (user chooses whether to create a social profile and whether to appear in nickname search / World Board) | App functionality (Consent-based Friends, Squads, Challenges, World Board, Cross-reinstall backup) | `firebase-auth`, `firebase-firestore` |
| **App activity -> Game scores, run duration/hash, friend requests & challenge attempts** | **Yes** | **Yes (within app)** *(scores and friend request metadata shared with request counterparties / squad members / World Board when discoverable)* | No | Optional (only when social profile or Play Games is used) | App functionality; Fraud prevention & anti-cheat (`bestDurationMs`, optional SHA-256 `runHash`, moderation `hidden` flag) | `firebase-firestore`, `play-services-games-v2` |
| **Device or other IDs -> Advertising ID (`AD_ID`) / App set ID** | **Yes** | **Yes** (with Google AdMob) | No | Optional (user can opt out / go Ad-Free / UMP consent) | Advertising or marketing; Analytics; Fraud prevention, security, and compliance | `play-services-ads` + UMP |
| **Device or other IDs -> Push Notification Token (FCM) & Timezone Offset** | **Conditional** *(only if optional Blaze push backend is deployed and user enables notifications)* | **No** *(stored strictly owner-only in `users/{uid}/private/fcm` for Cloud Functions delivery; deleted on Sign Out / Delete Profile)* | No | Optional (user controls notification permission & category toggles) | App functionality (optional challenge/friend push alerts honoring quiet hours) | `firebase-messaging`, `firebase-firestore` |
| **App activity -> App interactions (ad impressions/clicks)** | **Yes** | **Yes** (with Google AdMob) | No | Optional / automatic when ads are shown | Advertising or marketing; Analytics | `play-services-ads` |
| **Financial info -> Purchase history (`ad_free_monthly`, `ad_free_lifetime`)** | **Yes** | **No** | No | Optional (only if user purchases Ad-Free) | App functionality (grant & restore Ad-Free entitlement) | `billing-ktx` |
| **App info and performance -> Crash logs / Diagnostics** | **Conditional** *(check AdMob & App Check SDK disclosures)* | **Conditional** *(AdMob SDK)* | No | Optional / SDK telemetry | Analytics; Fraud prevention (Play Integrity App Check) | `NoOpCrashReporter` is used by default; verify AdMob + Firebase App Check disclosures before submission. |
| **Location -> Approximate (IP-derived by AdMob SDK only)** | **Yes** *(AdMob IP-region only)* / **No** GPS collection | **Yes** (AdMob) | Yes | Automatic if ads load | Advertising or marketing; Fraud prevention | Twin declares NO location permissions. Note: Player Profile stores user-selectable ISO 2-letter `country` flag code (`DEFAULT_COUNTRY_CODE` from device locale, user-editable). |

---

## 3. Items Explicitly NOT Collected or Stored by Twin App Code
- **Data Sold:** **No**.
- **Google Email / Legal Name / Profile Photo / Phone Number / Home Address:** **No** in Twin app code/Firestore (when users opt into **Sign in with Google**, Firebase Authentication verifies the Google ID token internally to authenticate `uid`; Twin app code never reads, requests, or stores email, legal name, or profile photo).
- **Contacts / Photos / Videos / Audio / Files:** **No** (friend/squad invites use typed codes, nickname search, Play Store referrer URLs, and standard Android `ACTION_SEND` share sheets).
- **Precise Location:** **No**.

---

## 4. Before Submitting Verification Checklist
1. Open Google's official **Prepare for Google Play's Data safety section (AdMob)** documentation and confirm every data type AdMob `25.5.0` declares.
2. Confirm **Firebase Authentication (Anonymous + Google Sign-In) + Cloud Firestore + App Check + Messaging** disclosures match your `google-services.json` and whether Blaze Cloud Functions push is enabled.
3. Host `docs/PRIVACY_POLICY.md` and `docs/ACCOUNT_DELETION.md` at public `https://` URLs and paste them into Play Console (`TWIN_PRIVACY_POLICY_URL` in `gradle.properties`).
