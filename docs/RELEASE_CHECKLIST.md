# Twin v2 Release Checklist (Human Play Console & SDK Steps)

> Rollback baseline note: original baseline commit `37fe922` (no local `.git` history in the AI Studio workspace container).

## A. Decide the permanent package name
Choose the final `applicationId` first. Once you upload a build to Google Play—even to **Internal testing**—you can **NEVER** change the `applicationId` without creating a brand new app listing.
- Set `TWIN_APPLICATION_ID` in `gradle.properties` (for example `com.<yourhandle>.twin`) **BEFORE** the first upload.
- Do **NOT** change `namespace = "com.example"` in `app/build.gradle.kts`.
- Release builds automatically fail `:app:checkReleaseIds` if `TWIN_APPLICATION_ID` still contains `aistudio` or `example`.

## B. Play Console
Create the app, upload the `.aab` to **Internal testing**, enable **Play App Signing**, and add testers.
Fill out:
- **Data safety**:
  - Ads: Yes (Advertising ID, Device or other IDs; data shared with Google AdMob; no data sold).
  - Purchase history: Yes (Play Billing purchases, not shared).
  - Play Games Services: App activity / game ranking when signed in.
- **Ads declaration**: App contains ads.
- **Content rating questionnaire**: Complete (Everyone / general audience).
- **Target audience**: `13+` (or `18+` to avoid children policies).
- **Privacy policy URL**: Host `docs/PRIVACY_POLICY.md` publicly (e.g., GitHub Pages) and paste the URL into Play Console.
- **Store listing assets**: Phone screenshots (`1080x1920`, at least 4), feature graphic (`1024x500`), app icon (`512x512`). See `docs/STORE_LISTING.md`.

## C. Play Games Services (Global Leaderboard)
1. In Play Console -> **Grow -> Play Games Services -> Setup and management**: create a project and link the Android app.
2. Create **ONE** leaderboard named **World Ranking**, format **Numeric**, order **Larger is better**, **All-time**, **Public**.
3. Copy the Project ID and Leaderboard ID into `gradle.properties`:
   - `TWIN_GAME_SERVICES_PROJECT_ID=...`
   - `TWIN_LEADERBOARD_ID=...`
4. Add BOTH the SHA-1 of your upload key AND the SHA-1 of the Play App Signing key (shown in Play Console) as OAuth credentials.
5. Add your Google account as a tester and publish the Play Games project. Leaderboards only work on an installed build signed with a registered key, so test via the **Internal testing** track.

## D. AdMob
1. Create an AdMob account and add the app (link it to the Play listing after it goes live).
2. Create one **Banner**, one **Interstitial**, and one **Rewarded** ad unit.
3. Copy the App ID and 3 ad unit IDs into `gradle.properties`, replacing Google's sample test IDs before production release:
   - `TWIN_ADMOB_APP_ID=...`
   - `TWIN_AD_BANNER_ID=...`
   - `TWIN_AD_INTERSTITIAL_ID=...`
   - `TWIN_AD_REWARDED_ID=...`
4. Set up payments (AdSense / AdMob payment profile) and **Privacy and messaging -> European regulations consent message (UMP)** and publish it.
5. Never tap your own live ads; keep test device IDs registered.

## D2. Premium Products (Play Console -> Monetize)
1. Create a merchant / payments profile first.
2. **Monetize -> Products -> In-app products**: create `ad_free_lifetime`, price INR 299 (and Play's suggested conversions for other countries), **Activate**.
3. **Monetize -> Subscriptions**: create `ad_free_monthly`, add base plan `monthly` (auto-renewing, 1 month, INR 99), **Activate**.
4. Add license testers (**Settings -> License testing**) with your Gmail to test purchases without real charges.
5. Billing only works on a build uploaded to a Play track and installed from Google Play (Internal testing). Google keeps 15% on subscriptions and on the first USD 1M/year; UPI and cards work automatically in India.

## D3. Optional Future Enhancements (Post-v1)
- Optional Firebase Crashlytics / Analytics / Remote Config if desired after launch (`NoOpAnalytics` and `NoOpCrashReporter` interfaces are ready).
- Optional server-side Play Billing purchase token verification with Google Play Developer API + Real-time Developer Notifications (RTDN).

## E. Signing
Create the upload keystore (`my-upload-key.jks`) once, back it up in two safe locations, and set `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` as environment variables before running:
`gradle :app:bundleRelease`

Note: Release builds (`assembleRelease` / `bundleRelease`) fail automatically if any `TWIN_*` property in `gradle.properties` still holds Google's sample AdMob IDs (`3940256099942544`), `000000000000`, or `REPLACE_WITH_*`. Replace all six values before production upload, or pass `-PallowTestIds=true` for local release-build smoke testing.

## F. Pre-Launch Checks
- Run the Play **Pre-launch report**.
- Test on one low-end phone.
- Test **airplane mode** (offline play, coins, skins, local best, 3-day monthly grace / permanent lifetime grace).
- Test first install with **no Google account**.
- Test 2 fresh installs on 2 separate accounts and confirm both appear on the leaderboard and their ranks differ.
- Test pending, cancelled, restored, upgraded (monthly -> lifetime), and refunded Play Billing purchases with a license tester account.
