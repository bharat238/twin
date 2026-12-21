# Connect Twin to Firebase (Beginner Click-by-Click Runbook)

Follow these steps in order to connect **Twin** to your own Firebase project so two phones can see each other's scores, add friends, use Google Sign-In recovery, send challenges, receive push notifications, and host the Privacy Policy / `app-ads.txt` pages.

> **Important:** Do **not** commit `app/google-services.json`, keystores, or passwords to GitHub. Keep `app/google-services.json` in `.gitignore` and upload it as a GitHub Actions secret (`GOOGLE_SERVICES_JSON_BASE64`).

---

## Step 1: Decide Your Final `applicationId`

Before creating your Firebase Android app, pick your permanent Google Play package name (for example `com.yourname.twin`). It **must not** contain `aistudio` or `example`, and you **cannot** change it after publishing to Google Play.

Update `gradle.properties`:
```properties
TWIN_APPLICATION_ID=com.yourname.twin
```

---

## Step 2: Create the Firebase Project

1. Open [https://console.firebase.google.com](https://console.firebase.google.com).
2. Click **Add project** (or **Create a project**).
3. Name it (e.g., `twin-game-prod`).
4. Google Analytics is optional (you can disable it for now).
5. Click **Create project**. Note your **Project ID** (shown under Project settings).

---

## Step 3: Register Your Android App

1. In Firebase Console, click the **Android** icon (**Add app**).
2. **Android package name:** enter your exact final `TWIN_APPLICATION_ID` from Step 1.
3. **App nickname:** `Twin`.
4. Leave SHA-1 blank for the first save (you'll add the CI-signed APK fingerprints in Step 4).
5. Click **Register app**, then **Skip** downloading `google-services.json` for now (you must download it *after* enabling Google Sign-In and adding SHA keys!).

---

## Step 4: Add SHA-1 and SHA-256 From Your CI-Signed APK

1. First run the GitHub Actions workflow **Build Signed Release APK/AAB** (see `docs/RELEASE_PIPELINE.md`) with `build_type = apk` and `allow_test_ids = true` to get your signing certificate fingerprints from the Summary panel (or run `keytool -list -v -keystore release-upload.jks -alias upload`).
2. Copy both **SHA-1** and **SHA-256**.
3. In Firebase Console → **Project settings** (gear icon) → **General** → **Your apps** → select your Android app → **Add fingerprint**.
4. Paste **SHA-1** → Save.
5. Paste **SHA-256** → Save.
*(When you later enable Google Play App Signing, also add Google Play's **App signing key certificate** SHA-1 and SHA-256 here.)*

---

## Step 5: Enable Authentication (Anonymous + Google)

1. In Firebase Console → left menu → **Build → Authentication → Get started**.
2. Open the **Sign-in method** tab.
3. Click **Anonymous** → toggle **Enable** → **Save**.
4. Click **Google** → toggle **Enable** → pick a **Project support email** → **Save**.

---

## Step 6: Create Cloud Firestore in `asia-south1`

1. In Firebase Console → **Build → Firestore Database → Create database**.
2. **Edition:** Standard edition.
3. **Database ID:** keep `(default)`.
4. **Location:** choose **`asia-south1` (Mumbai)**. *(You cannot change the region later.)*
5. Start in **production mode** (our `firestore.rules` will replace the default rules in Step 7).
6. Click **Create**.

---

## Step 7: Deploy Firestore Rules, Indexes, and Hosting With the Firebase CLI

On your computer or Google Cloud Shell:

1. Copy `.firebaserc.example` to `.firebaserc` and replace `YOUR_FIREBASE_PROJECT_ID` with your real Firebase Project ID:
   ```bash
   cp .firebaserc.example .firebaserc
   ```
2. Log in to Firebase CLI:
   ```bash
   npm install -g firebase-tools
   firebase login
   ```
3. Verify your setup (after downloading `google-services.json` in Step 8, re-run this):
   ```bash
   ./scripts/setup_check.sh
   ```
4. Deploy **Firestore rules and indexes**:
   ```bash
   firebase deploy --only firestore:rules,firestore:indexes
   ```
   Wait in **Firestore Database → Indexes** until every index status shows **Enabled** (takes a few minutes).
5. Fill in placeholders inside `public/privacy.html`, `public/delete-account.html`, and `public/app-ads.txt`, then deploy **Firebase Hosting**:
   ```bash
   firebase deploy --only hosting
   ```
   Your live URLs will be:
   - Privacy Policy: `https://<PROJECT_ID>.web.app/privacy.html`
   - Account Deletion: `https://<PROJECT_ID>.web.app/delete-account.html`
   - `app-ads.txt`: `https://<PROJECT_ID>.web.app/app-ads.txt`

   Save the Privacy Policy URL in `gradle.properties` (`TWIN_PRIVACY_POLICY_URL`) and in Google Play Console.

---

## Step 8: Download `google-services.json` and Add It to GitHub Secrets

1. **Important:** Do this **AFTER** Step 4 (SHA keys) and Step 5 (Google Sign-In enabled), so the file contains the **Web OAuth client (`client_type: 3`)** that generates `default_web_client_id`.
2. Firebase Console → **Project settings → General → Your apps** → select your Android app → **Download `google-services.json`**.
3. Save it temporarily at `app/google-services.json` (ignored by git) and run:
   ```bash
   ./scripts/setup_check.sh
   ```
   Confirm every line prints **`[PASS]`** (especially `client_type: 3`).
4. Encode and save as GitHub Secret **`GOOGLE_SERVICES_JSON_BASE64`**:
   ```bash
   base64 -w 0 app/google-services.json > google-services.b64
   ```
   Paste the single line into GitHub → **Settings → Secrets and variables → Actions → `GOOGLE_SERVICES_JSON_BASE64`**.
5. Delete `google-services.b64` from your machine.

---

## Step 9: Turn On Firebase App Check (Monitor Mode While Sideloading)

1. Firebase Console → **Build → App Check → Get started**.
2. Register your Android app with **Play Integrity**.
3. **CRITICAL:** While sharing sideloaded APKs with friends directly (outside Google Play), keep App Check enforcement in **Monitor mode only** (do **NOT** click Enforce yet, or sideloaded APKs may be blocked).
4. Switch Cloud Firestore to **Enforced** only after shipping through Google Play / Play Integrity verification succeeds in metrics.

---

## Step 10: Blaze Plan + Budget Alert + Cloud Functions (Push Notifications)

Real-time push notifications (`onChallengeCreated`, `onFriendRequestCreated`, `onFriendRequestAccepted`, `onUserBestUpdated`) require the **Blaze (pay-as-you-go)** plan:

1. Firebase Console → bottom-left **Upgrade** → choose **Blaze**.
2. Immediately set a **Budget alert** (for example ₹100 or $2/month) in Google Cloud Billing → **Budgets & alerts** so you are notified of any unexpected usage.
3. Deploy Cloud Functions:
   ```bash
   cd functions
   npm install
   npm run build
   cd ..
   firebase deploy --only functions
   ```
4. View function logs anytime:
   ```bash
   firebase functions:log
   ```

*(If you stay on the free Spark plan, friends, squads, challenges, and local reminders still work — only remote push notifications are unavailable.)*

---

## Step 11: Ten-Step Two-Phone Test

Install the **CI-signed release APK** (built with `GOOGLE_SERVICES_JSON_BASE64` set) on **Phone A** and **Phone B**:

1. **Phone A:** Complete first run, open Profile, create nickname `AlphaOne`, pick an orb & country, note the `TW-XXXXXX` code.
2. **Phone B:** Complete first run, open Profile, create nickname `BetaTwo`, pick a different orb & country.
3. **Phone A → Phone B (Code):** On Phone B, open **Compete → Friends**, add Phone A using `TW-XXXXXX`.
4. **Phone A (Accept):** Open **Compete → Friends**, confirm incoming request from `BetaTwo`, tap **Accept**.
5. **Mutual visibility:** Confirm both phones show each other on **Friends** leaderboard (even after Phone B turns **Let people find me by name** OFF).
6. **Score sync:** On Phone A, finish a run scoring ≥ 15. Reopen **Friends** on Phone B and pull to refresh — confirm Phone A's score updates.
7. **Name search:** On Phone A, turn **Let people find me by name** ON; search `AlphaOne` from a third test profile (or before befriending) and confirm it appears; turn OFF and confirm it disappears from search while staying on Friends.
8. **World Board:** Toggle **Show me on World Board** OFF on Phone B and confirm Phone B disappears from **World** (and stays on **Friends**); toggle back ON and confirm Phone B reappears with a rank.
9. **Targeted Challenge:** On Phone A, challenge `BetaTwo` from **Friends**. On Phone B, open **Compete → Friends → Incoming** (or tap the push notification if Functions deployed), play the challenge, and confirm the result syncs on both phones.
10. **Google Sign-In Recovery:** On Phone A, tap **Link Google Account**, confirm `Google account linked`, uninstall Twin, reinstall the same signed APK, tap **Sign in with Google**, and confirm `AlphaOne`, `TW-XXXXXX`, best score, and `BetaTwo` return (while coins/orbs remain local).
