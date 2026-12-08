# Google Play Data Safety Questionnaire Answers — Twin

> Fill out the **App content -> Data safety** form in Play Console using the verified answers below. Before submitting, cross-check the latest official Data Safety disclosure pages for **Google AdMob (`play-services-ads:25.5.0`)**, **Play Games Services (`play-services-games-v2:22.1.0`)**, and **Google Play Billing (`billing-ktx:9.1.0`)**.

---

## 1. Overview Questions
| Question | Answer | Notes |
|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** | Via Google AdMob/UMP, Play Games Services v2, and Google Play Billing (no developer server). |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | Google Play Services, AdMob, UMP, and Play Billing communicate over HTTPS/TLS. |
| Do you allow users to create an account in your app? | **No** | Twin has no developer account system (Play Games uses the user's existing Google account). |
| Account / Data deletion URL or method | **No developer account deletion needed** (explain local reset + Google Play Games deletion in Privacy Policy) | Users can wipe local Room/DataStore data in **Settings -> Reset Local Progress** or uninstall; Play Games scores are managed via Google Account. |

---

## 2. Data Types Matrix

| Category -> Data Type | Collected | Shared | Ephemeral? | Required or Optional? | Purposes | Source in Twin |
|---|---|---|---|---|---|---|
| **Device or other IDs** -> Advertising ID (`AD_ID`) / App set ID | **Yes** | **Yes** (with Google AdMob) | No | Optional (user can opt out / go Ad-Free / UMP consent) | Advertising or marketing; Analytics; Fraud prevention, security, and compliance | `play-services-ads` + UMP |
| **App activity** -> App interactions (ad impressions/clicks, game activity) | **Yes** | **Yes** (with Google AdMob) | No | Optional / automatic when ads are shown | Advertising or marketing; Analytics | `play-services-ads` |
| **App activity / Personal info** -> Play Games User IDs / Gamertag / Submitted Scores | **Yes** | **No** *(processed by Google Play Games on your behalf; public leaderboard display is user-initiated Play Games feature)* | No | Optional (user chooses whether to sign in to Play Games) | App functionality (World Ranking leaderboard) | `play-services-games-v2` |
| **Financial info** -> Purchase history (`ad_free_monthly`, `ad_free_lifetime`) | **Yes** | **No** | No | Optional (only if user purchases Ad-Free) | App functionality (grant & restore Ad-Free entitlement) | `billing-ktx` |
| **App info and performance** -> Crash logs / Diagnostics | **Conditional** *(check AdMob SDK diagnostics!)* | **Conditional** *(AdMob SDK may collect diagnostics)* | No | Optional / SDK telemetry | Analytics; App functionality | **Note:** Developer crash SDK (`NoOpCrashReporter`) is **disabled** in v1. If you enable Firebase Crashlytics later (`docs/real_impl/RealCrashReporter.kt.txt`), mark **Crash logs = Yes (Collected, Not shared, App functionality & Analytics)**. Also check AdMob's latest SDK Data Safety guide for ad-SDK diagnostics! |
| **Location** (Approximate or Precise) | **Yes — Approximate (IP-derived by AdMob SDK only)** / **No** developer location collection | **Yes** (AdMob IP-derived region only) | Yes | Automatic if ads load | Advertising or marketing; Fraud prevention | Twin does **NOT** declare `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` and stores no country field (`D2`). Declare **Approximate location** only as required by Google AdMob's SDK Data Safety disclosure (IP-based). |

---

## 3. Items Explicitly NOT Collected or Shared
- **Data Sold:** **No** (you do not sell user data).
- **Name / Email / Address / Phone Number:** **No** collected by Twin directly (Play Games displays Google gamertag inside Play Games leaderboard only when signed in).
- **Photos / Videos / Audio / Contacts / Files:** **No**.
- **Precise Location:** **No**.

---

## 4. Before Submitting Verification Checklist
1. Open Google's official **Prepare for Google Play's Data safety section (AdMob)** documentation and confirm every data type AdMob `25.5.0` declares (`Approximate location`, `App interactions`, `Crash logs/Diagnostics`, `Device or other IDs`).
2. Confirm **Play Games Services v2** disclosure (`User IDs`, `App interactions` / scores).
3. Ensure `docs/PRIVACY_POLICY.md` is hosted at the exact `https://` URL pasted into Play Console and `gradle.properties` (`TWIN_PRIVACY_POLICY_URL`).
