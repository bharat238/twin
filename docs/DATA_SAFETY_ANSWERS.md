# Google Play Data Safety Questionnaire Answers — Twin

> Fill out the **App content -> Data safety** form in Play Console using the verified answers below. Before submitting, cross-check the latest official Data Safety disclosure pages for **Google AdMob (`play-services-ads:25.5.0`)**, **Firebase Auth & Cloud Firestore**, **Play Games Services (`play-services-games-v2:22.1.0`)**, and **Google Play Billing (`billing-ktx:9.1.0`)**.

---

## 1. Overview Questions
| Question | Answer | Notes |
|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** | Firebase Auth/Firestore (optional social profile & scores), Google AdMob/UMP, Play Games Services v2, and Google Play Billing. |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | Firebase Auth/Firestore, Play Services, AdMob, UMP, and Play Billing communicate over HTTPS/TLS. |
| Do you allow users to create an account in your app? | **Yes** *(anonymous social profile)* | Creating a **Player Profile** signs into Firebase Anonymous Auth and stores nickname, orb skin, consent-based friend requests & connections, block list, squad/challenge links, and scores. Twin also works completely without creating a profile. |
| Account / Data deletion URL & in-app path | **In-app:** **Menu -> Profile Avatar -> Delete My Profile** (2-step confirm removes Firestore `users/{uid}`, `friendCodes`, owned friend/block subcollections, outgoing friend requests, and squad memberships). **Web URL:** Host an informational page at your site (see `docs/RELEASE_CHECKLIST.md`) explaining the in-app path and `[CONTACT EMAIL]` assistance. | Local Room/DataStore data can also be wiped in **Settings -> Reset Local Progress** or by uninstalling; Play Games scores are managed via Google Account. |

---

## 2. Data Types Matrix

| Category -> Data Type | Collected | Shared | Ephemeral? | Required or Optional? | Purposes | Source in Twin |
|---|---|---|---|---|---|---|
| **Personal info -> User IDs / In-game Nickname** | **Yes** | **Yes (within app)** *(nickname, orb avatar, and best score are visible to signed-in players on lookups, squads, challenges, and friends lists)* | No | Optional (user chooses whether to create a social profile) | App functionality (Consent-based Friends, Squads, Challenges) | `firebase-auth`, `firebase-firestore` |
| **App activity -> Game scores, friend requests & challenge attempts** | **Yes** | **Yes (within app)** *(scores and friend request metadata shared with request counterparties / squad members)* | No | Optional (only when social profile or Play Games is used) | App functionality (Friends, Squads, Challenges, World Ranking) | `firebase-firestore`, `play-services-games-v2` |
| **Device or other IDs -> Advertising ID (`AD_ID`) / App set ID** | **Yes** | **Yes** (with Google AdMob) | No | Optional (user can opt out / go Ad-Free / UMP consent) | Advertising or marketing; Analytics; Fraud prevention, security, and compliance | `play-services-ads` + UMP |
| **App activity -> App interactions (ad impressions/clicks)** | **Yes** | **Yes** (with Google AdMob) | No | Optional / automatic when ads are shown | Advertising or marketing; Analytics | `play-services-ads` |
| **Financial info -> Purchase history (`ad_free_monthly`, `ad_free_lifetime`)** | **Yes** | **No** | No | Optional (only if user purchases Ad-Free) | App functionality (grant & restore Ad-Free entitlement) | `billing-ktx` |
| **App info and performance -> Crash logs / Diagnostics** | **Conditional** *(check AdMob & App Check SDK disclosures)* | **Conditional** *(AdMob SDK)* | No | Optional / SDK telemetry | Analytics; Fraud prevention (Play Integrity App Check) | `NoOpCrashReporter` is used by default; verify AdMob + Firebase App Check disclosures before submission. |
| **Location -> Approximate (IP-derived by AdMob SDK only)** | **Yes** *(AdMob IP-region only)* / **No** developer collection | **Yes** (AdMob) | Yes | Automatic if ads load | Advertising or marketing; Fraud prevention | Twin declares NO location permissions and stores no country or GPS data. |

---

## 3. Items Explicitly NOT Collected or Shared
- **Data Sold:** **No**.
- **Email / Real Legal Name / Home Address / Phone Number:** **No**.
- **Contacts / Photos / Videos / Audio / Files:** **No** (friend/squad invites use typed codes, Play Store referrer URLs, and standard Android `ACTION_SEND` share sheets).
- **Precise Location:** **No**.

---

## 4. Before Submitting Verification Checklist
1. Open Google's official **Prepare for Google Play's Data safety section (AdMob)** documentation and confirm every data type AdMob `25.5.0` declares.
2. Confirm **Firebase Authentication + Cloud Firestore + App Check** disclosures match your `google-services.json` setup.
3. Host `docs/PRIVACY_POLICY.md` and an account deletion explanation page at public `https://` URLs and paste them into Play Console (`TWIN_PRIVACY_POLICY_URL` in `gradle.properties`).
