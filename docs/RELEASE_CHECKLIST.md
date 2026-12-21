# Twin Release Checklist (Human Play Console & Firebase Steps)

> Rollback baseline note: `TWIN_v5` social/compete release built on `37fe922` / v4 baseline (no local `.git` history in the AI Studio workspace container).

## A. Decide the permanent package name
Choose the final `applicationId` first. Once you upload a build to Google Play—even to **Internal testing**—you can **NEVER** change the `applicationId` without creating a brand new app listing.
- Set `TWIN_APPLICATION_ID` in `gradle.properties` (for example `com.<yourhandle>.twin`) **BEFORE** the first upload.
- Do **NOT** change `namespace = "com.example"` in `app/build.gradle.kts`.
- Release builds automatically fail `:app:checkReleaseIds` if `TWIN_APPLICATION_ID` still contains `aistudio` or `example`.

## B. Play Console
Create the app, upload the `.aab` to **Internal testing**, enable **Play App Signing**, and add testers.
Fill out:
- **Data safety** (see `docs/DATA_SAFETY_ANSWERS.md`):
  - Firebase social identity (optional): User IDs, nicknames, game scores (not sold, encrypted in transit, in-app deletion supported).
  - Ads: Yes (Advertising ID, Device or other IDs; data shared with Google AdMob; no data sold).
  - Purchase history: Yes (Play Billing purchases, not shared).
  - Play Games Services: App activity / game ranking when signed in.
- **Account Deletion Web URL (MANDATORY for Play review):**
  - Because users can create an optional anonymous social profile (`PlayerProfile`), Play Console **Data safety** requires both an in-app deletion option (**Menu -> Profile Avatar -> Delete My Profile**) **and** a public `https://` web URL explaining how to delete the profile and contact support.
  - Host a short static HTML/Markdown page (e.g., alongside your Privacy Policy on GitHub Pages) stating:
    1. Open **Twin -> Menu -> Tap your Orb Avatar (top bar) -> Delete My Profile -> Confirm Delete Forever**.
    2. All social data (`users/{uid}`, friend connections, squad memberships) is deleted immediately; local scores and skins on-device can be erased in **Settings -> Reset Local Progress** or by uninstalling Twin.
    3. Include your support email (`[CONTACT EMAIL]`) for manual verification requests.
- **Ads declaration**: App contains ads (interstitial & rewarded only).
- **Content rating questionnaire**: Complete (13+, user interaction via nicknames/squad names + in-app report/block).
- **Target audience**: `13+` (`13–15`, `16–17`, `18+` only).
- **Privacy policy URL**: Host `docs/PRIVACY_POLICY.md` publicly and paste the URL into `gradle.properties` (`TWIN_PRIVACY_POLICY_URL`) and Play Console.
- **Store listing assets**: Phone screenshots (`1080x1920`, at least 4), feature graphic (`1024x500`), app icon (`512x512`). See `docs/STORE_LISTING.md`.

## C. Firebase Social Backend (Friends, Squads, Challenges)
Debug and automated test builds use `FakeSocialBackend` whenever `app/google-services.json` is absent or `TWIN_ENABLE_REAL_SOCIAL=false`. **Non-debug builds NEVER instantiate `FakeSocialBackend`**: when Firebase config is missing, Compete/Friends/Challenges/Profile show `"Online features unavailable"` (`UnavailableSocialBackend`), and `:app:checkReleaseIds` blocks release builds unless `-PallowTestIds=true` is explicitly passed. To enable the real backend:
1. **Firebase Console:** Create a Firebase project and add an Android app using your **FINAL `applicationId`** (choose it now—it can never change after Play upload; remove `aistudio` / `example`).
2. **SHA Fingerprints:** Add **SHA-1 and SHA-256** of **BOTH** your debug keystore **and** your release/upload keystore (plus the **Play App Signing** SHA-1/SHA-256 after your first Play Console upload).
3. **Authentication:** Enable **Sign-in method -> Anonymous** (and **Google** for M2 account recovery).
4. **Firestore Database:** Create **Cloud Firestore** in Native Production mode in region **`asia-south1`**.
5. **Deploy Rules & Indexes:** Run `firebase deploy --only firestore:rules,firestore:indexes` and **wait until all composite indexes report `Enabled`**. Enable TTL on collection group `challenges` field `expireAt` (`Timestamp`), and verify `cd rules-tests && npm install && npm run test:all`.
6. **Add Config File:** Download `google-services.json` and save it at `app/google-services.json` (never commit unrestricted keys to public git; restrict API key in Google Cloud Console to your package + SHA-1).
7. **App Check (CRITICAL FOR APK SHARING):** Register **Play Integrity** in App Check and **keep Monitor mode**. Do **NOT** enforce App Check while friends install shared/sideloaded APKs (Play Integrity rejects sideloaded builds). Only enforce after all players install via Google Play.
8. Set Firebase / Google Cloud budget alerts and monitor Spark free quotas (~50k reads/day, ~20k writes/day).

## D. Play Games Services (Global Leaderboard)
1. In Play Console -> **Grow -> Play Games Services -> Setup and management**: create a project and link the Android app.
2. Create **ONE** leaderboard named **World Ranking**, format **Numeric**, order **Larger is better**, **All-time**, **Public**.
3. Put your real Play Games and AdMob IDs in **`~/.gradle/gradle.properties`** (or CI secrets — never commit secrets to git):
   - `TWIN_GAME_SERVICES_PROJECT_ID=...`
   - `TWIN_LEADERBOARD_ID=...`
4. Add BOTH the SHA-1 of your upload key AND the SHA-1 of the Play App Signing key as OAuth credentials.
5. Add tester Google accounts and publish the Play Games project. Verify `LeaderboardVariant.numScores` behavior on 2 real accounts and log results in `docs/V3_REPORT.md`.

## E. AdMob & Premium Products
1. Create one **Interstitial** and one **Rewarded** ad unit (no banner ads) and configure `TWIN_ADMOB_APP_ID`, `TWIN_AD_INTERSTITIAL_ID`, `TWIN_AD_REWARDED_ID` outside git (`~/.gradle/gradle.properties` or CI secrets).
2. Publish the **UMP** GDPR/US consent message in AdMob Privacy & Messaging.
3. Create `ad_free_lifetime` (in-app product) and `ad_free_monthly` (subscription) in Play Console Monetize and add **License testers**.

## F. Single Shared Keystore, Signing & Pre-Launch Checks
- **Use ONE keystore for every APK you share** (`my-upload-key.jks`), register its **SHA-1 and SHA-256** in Firebase and Play Games, and back it up in two safe locations. APKs signed with different keys break Google sign-in and Play Games.
- Set `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` before running `./gradlew :app:bundleRelease`.

**CI-Safe Production IDs (Never Commit Real Secrets/IDs):** Place production `TWIN_*` properties in `~/.gradle/gradle.properties` or pass `-PTWIN_...` / `ORG_GRADLE_PROJECT_TWIN_*`. Release builds fail `:app:checkReleaseIds` if placeholder or sample AdMob IDs (`3940256099942544`, `0000000000000000`, `REPLACE_WITH_*`) or `aistudio` / `example` package IDs are left without `-PallowTestIds=true`. Run `./scripts/verify_release.sh` against the built `.aab`/`.apk` before uploading.

Execute all items in `docs/TEST_PLAN.md` on two physical phones via Google Play Internal Testing before rolling out to Closed Testing / Production.

## G. Post-v14 Feature Verification (P5–P8)
- **PNG Share Cards (P5):** Confirm `FileProvider` (`${applicationId}.fileprovider`) shares rendered PNG cards + caption cleanly to WhatsApp/Messages on a physical phone, with `text/plain` fallback.
- **Friend Gifts (P6):** After deploying `firestore.rules` and `firestore.indexes.json`, verify two mutual friends can send/receive/claim `+25` local coins once per UTC day (`gifts` composite indexes `Enabled`).
- **Push Notifications (P7):** Only after enabling Blaze + budget alert, run `cd functions && npm install && npm run build && npm test` and manually deploy `firebase deploy --only functions` (`onChallengeCreated`, `onFriendRequestCreated`, `onFriendRequestAccepted`, `onUserBestUpdated`, `onGiftCreated`). Test foreground/background tray taps, quiet hours (`22:00–08:00`), blocked-user suppression, and the 3/day cap on two phones.
- **Score Replay Verifier (P8, optional):** Build and run `tools/verifier/VerifierCli.kt` with `kotlinc` (see `docs/SCORE_VERIFIER.md`) if you later add server-verified leaderboard rankings.

