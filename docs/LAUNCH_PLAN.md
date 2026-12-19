# Twin Google Play Launch Plan (Personal Developer Account)

> Decision baseline: **D1** (13+ general audience), **D2** (no GPS location permission; user-editable 2-letter country flag code for World Board), **D3** (Monthly = ad-free only for v1), **D4** (Personal Play developer account — 12 opted-in testers x 14 consecutive days closed test), **D5** (single-source `TWIN_APPLICATION_ID` in `gradle.properties`).

---

## 1. Real Cost Breakdown (India / USD)

| Item | Cost | Notes |
|---|---|---|
| Google Play Console Developer Registration | **$25 USD one-time** (~INR 2,100–2,300 depending on FX/card) | Paid once per Google account; international card required |
| Android Studio + Gradle Build Tools | **Free ($0)** | Local signing + `.aab` export |
| Privacy Policy Hosting (GitHub Pages / Cloudflare Pages) | **Free ($0)** | Public static HTTPS URL for `docs/PRIVACY_POLICY.md` |
| Google Play App Signing | **Free ($0)** | Managed automatically by Google Play on first upload |
| Play Games Services v2 + Leaderboard | **Free ($0)** | Setup in Play Console (`Grow -> Play Games Services`) |
| Google Play Billing (`ad_free_monthly`, `ad_free_lifetime`) | **$0 upfront** | Google takes 15% service fee on the first USD 1M/yr revenue |
| Google AdMob + UMP Consent SDK | **Free ($0)** | Monetization + EEA/UK GDPR consent messaging |
| Firebase Auth + Cloud Firestore + App Check | **Free ($0) on Spark quota** | ~50k reads/day, ~20k writes/day free. Set budget alerts if upgrading to Blaze. |
| *Optional:* Firebase Blaze (FCM push triggers / L5 replay) | **Pay-as-you-go** | Not required for launch; inbox badge + local daily WorkManager reminders work on Spark. |
| Firebase Crashlytics (optional post-launch) | **Free ($0)** | Included on Spark plan once `google-services.json` is added |
| *Optional:* Custom Domain (instead of `github.io`) | **~INR 600–1,200 / year** | Strictly optional; `https://<user>.github.io/twin/privacy` is valid |
| *Optional:* D-U-N-S Number (only if converting to Organization) | **Free ($0)** | Not needed for a Personal Play Developer account |

> **IMPORTANT REVENUE & SPEND REALITY:** Do **NOT** buy paid user-acquisition ads at launch. Expect revenue to be modest until real Day-1 retention, session length, and eCPMs are measured over 60–90 days of organic/controlled traffic.

### WARNING: Never Buy Paid "12/20 Testers" Services
Do **NOT** pay Fiverr, Telegram groups, Reddit vendors, or "tester exchange bots" to satisfy the 12-tester closed testing requirement.
- Google Play detects clustered emulators, scripted accounts, uninstalled-after-install tester rings, and mismatched feedback.
- Result: **Production access rejected** (forcing another 14-day restart) or **permanent developer account termination** (loss of your $25 account and linked Google identity).
- Instead, invite **15–20 real friends, family, classmates, or Android developers** (giving buffer above the 12-tester minimum) who install from the Play opt-in URL and actually play a few runs across different days over 14 consecutive days.

---

## 2. Step-by-Step Timeline (Personal Account — D4)

### Phase A — Day 0–1: Account Setup & Internal Testing
1. **Pick permanent package ID** (`TWIN_APPLICATION_ID` in `gradle.properties`, e.g., `com.<yourhandle>.twin`). Never change it after first upload.
2. **Create Play Console Personal Account ($25 USD)** and complete identity verification.
3. **Generate Upload Keystore once** (`my-upload-key.jks` using `keytool`), back it up in **two separate safe places**, and export `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`.
4. **Publish Privacy Policy** from `docs/PRIVACY_POLICY.md` (with `[DEVELOPER NAME]`, `[CONTACT EMAIL]`, `[EFFECTIVE DATE]` filled) to an HTTPS URL and paste into `TWIN_PRIVACY_POLICY_URL` in `gradle.properties`.
5. **Create Play Console App** -> enable Play App Signing -> configure:
   - Play Games Services: create project + **World Ranking** leaderboard; add **both** upload key SHA-1 and Play App Signing SHA-1 OAuth credentials; copy Project ID & Leaderboard ID into `gradle.properties`.
   - Play Billing: create Payments Profile, activate `ad_free_lifetime` (INR 299) and `ad_free_monthly` (base plan `monthly`, INR 99); add license testers.
   - AdMob: create Android app + Interstitial and Rewarded ad units (no banners); publish **UMP European regulations consent message**; copy App ID + 2 unit IDs into `gradle.properties`.
6. **Rebuild clean release `.aab`** (`gradle :app:bundleRelease` without `-PallowTestIds=true` so `:app:checkReleaseIds` verifies all 8 properties are production values) and upload to **Internal testing**.
7. **On-device smoke test on 2 phones** via Internal testing install: gameplay, audio, rotation, ads + UMP, license-tester purchase/pending/restore/cancel, Play Games leaderboard, airplane mode.

### Phase B — Days 2 to 16: Closed Testing (12+ Testers x 14 Consecutive Days)
1. Upload Store Listing assets (`512x512` icon, `1024x500` feature graphic, `4–8` `1080x1920` screenshots), Content Rating, Data Safety (`docs/DATA_SAFETY_ANSWERS.md`), and App Content (`docs/PLAY_CONSOLE_ANSWERS.md`).
2. Promote the verified Internal build to **Closed testing** track and add **15–20 real Gmail addresses** (minimum 12 required to stay opted in continuously for 14 consecutive days).
3. Collect real tester feedback and monitor Play Console **Android vitals** & **Pre-launch report** daily.

### Phase C — Day 16+: Production Access Application & Staged Rollout
1. Apply for **Production access** in Play Console (answer the Closed Testing review questions honestly: how you recruited testers, what feedback they gave, and what bugs/tuning changed). Review typically takes **3–7 days** (sometimes longer).
2. Launch to **Production using Staged Rollout**:
   - **10%** (2–3 days): Watch crash-free sessions, ANR rate, D1/D7 retention, **Firestore reads/writes & budget**, Billing receipts, AdMob fill, and Play Games score submissions.
   - **50%** (3–4 days): Confirm stable vitals, Firestore quota headroom, and user reviews.
   - **100%**: Full availability.

### Closed Testing Tester Roster Template (12+ Continuous for 14 Days)
Keep this list privately (do **not** commit real classmates' emails to a public git repo):

| # | Name / Handle | Email (private) | Opted-In Date | Device / Android Version | Feedback Logged? |
|---|---|---|---|---|---|
| 1 | `[Tester 1]` | `[private]` | `[YYYY-MM-DD]` | `[device]` | no |
| ... | `[Invite 15–20 total for buffer above 12]` | — | — | — | — |

### Phase D — First 60 to 90 Days: Measure Before Scaling
- Monitor key KPIs (proposed evaluation benchmarks, not guarantees):
  - **Day-1 retention:** `18%` minimum / `25%` strong
  - **Day-7 retention:** `5%` minimum / `8%` strong
  - **Engagement:** `>= 6 runs per session`
  - **Stability (Android vitals):** `99%` minimum / `99.5%` strong crash-free sessions
  - **Monetization:** real AdMob eCPM, rewarded-Continue opt-in rate, and Ad-Free conversion (`ad_free_monthly` vs `ad_free_lifetime`).
- Complete **India Tax / PAN / Bank Payout Verification** in both Google Play Payments Center and Google AdMob/AdSense (verify exact current documentation inside the consoles).
