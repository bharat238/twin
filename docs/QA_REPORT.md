# Twin QA Report (M7 / V7)

> **Honesty Rule:** Only mark a case `pass` when it was actually executed and verified. Every device, Play, billing, ad, UMP, and multi-phone check that has not been run on hardware MUST remain `not run`.

- **Build / Commit:** `<fill before release>`
- **App ID:** `<final TWIN_APPLICATION_ID>`
- **Firebase Mode:** `Fake` (sandbox) / `Real` (requires `app/google-services.json` on device)
- **Date:** `<YYYY-MM-DD>`

---

## 1. Automated & Static Checks Run in M7

| Check | Result | Device / Env | Notes |
|---|---|---|---|
| Copy jargon audit (`strings.xml`) | pass | Workspace source | Replaced `sync`/`synced`/`cached`/`Discoverable`/`google-services.json` in 8 player-facing strings; kept `Sync` mechanic name and debug-only Backend Status labels. |
| Adaptive icon & monochrome vector | pass | Workspace source | Verified `ic_launcher.xml` references background, foreground, and monochrome drawables (`res/drawable/ic_launcher_monochrome.xml`). |
| Touch target audit (`>= 48.dp`) | pass | Workspace source | Fixed `TwinSegmentedControl` (`40.dp` → `48.dp`), `menu_rival_prompt` (`36.dp` → `48.dp`), and `menu_challenge_choose_friend` (now `48.dp` minHeight). Zero sub-48dp `IconButton`s found. |
| WCAG 4.5:1 contrast math (Light & Dark tokens) | pass | Node script | `ink`/`muted` on `bg`/`card` all `6.29:1–16.89:1`. Fixed `TwinButton`, `menu_challenge_send`, and `TwinConfirmDialog` confirm button contrast via `readableOnAccent` / `orbB` (`>= 4.94:1`). |
| First-run flow & non-blocking social | pass | Workspace source | Splash → UMP consent → How-To (`!hasSeenHowTo`) → Menu; social onboarding triggers only on Compete/Challenge/Avatar, never blocks PLAY. |
| Settings Privacy options & toggles | pass | Workspace source | `settings_privacy_options_button` renders when UMP `privacyOptionsRequired` is true; haptics, mute, music, SFX toggles wired. |
| Android unit tests (`./gradlew testDebugUnitTest`) | pass | Local JVM / Robolectric | `42 suites, 193 tests, 0 failures, 0 errors` (1m 26s) after fixing `readableOnAccent` package import and `AntiCheatAndHardeningTest` constructor args. Also verified `PushAndNotificationsTest` (5/5), `AntiCheatAndHardeningTest` (6/6), and `UxAndAccessibilityAuditTest` (3/3). |
| `UxAndAccessibilityAuditTest` | pass | Local JVM | 3/3 passed (Light/Dark pairs, `TwinButton` accents via `readableOnAccent`, bar-to-lane contrast across all 5 zones). |

---

## 2. Layout, Display & Accessibility Matrix

| Case | Result | Device | Build | Notes |
|---|---|---|---|---|
| 360×640 small phone (Menu, Game Over, Compete, World, Settings) | not run | — | — | Verify no clipping, no hidden primary CTA. |
| 411×891 standard phone (Menu, Game Over, Compete, World, Settings) | not run | — | — | Verify spacing and 48 dp touch targets. |
| 800×1280 tablet / foldable (`MaxContentWidth = 440.dp`) | not run | — | — | Verify centered cards and clean margins. |
| Font scale `1.3x` (no clipped text or wrapped CTAs) | not run | — | — | Check Menu cards, segmented controls, Profile, Challenges. |
| Dark mode & Light mode switching | not run | — | — | Visually verify `TwinButton` contrast with `readableOnAccent`. |
| TalkBack navigation (Menu, Game Over, Compete, World) | not run | — | — | Verify focus order, `contentDescription`, roles. |
| Switch Access for PLAY & primary buttons | not run | — | — | Verify focus traversal and activation. |
| Reduced Motion setting enabled | not run | — | — | Confirm subtle transitions, no jarring motion. |
| Adaptive icon on Pixel/OneUI/themed monochrome launcher | not run | — | — | Check safe-zone cropping and monochrome contrast. |
| Splash screen cold start (Android 12+ and pre-12) | not run | — | — | Confirm no white flash or stuck splash. |

---

## 3. Core QA Matrix (V7)

| # | Case | Result | Device | Build | Notes |
|---|---|---|---|---|---|
| 1 | Fresh install, no network: game plays, social shows offline states, no crash | not run | — | — | Verify World/Friends/Squads/Challenges offline banners. |
| 2 | Fresh install, network, A and B phones: profile, request, accept, targeted challenge, link challenge, squads, notifications | not run | — | — | Requires real Firebase (`google-services.json`) on 2 phones. |
| 3 | Reinstall with Google sign-in restores profile; without sign-in shows new identity and honest message | not run | — | — | Requires real Firebase + Google Sign-In SHA fingerprints. |
| 4 | Score 1000 Mastery: end screen, leaderboard write, tie-break display | not run | — | — | Confirm duration tie-break and cap enforcement. |
| 5 | Process death in READY, PLAYING, PAUSED, DEAD; battery saver; Doze (reminders late, never duplicated) | not run | — | — | Verify restoration and WorkManager deduplication. |
| 6 | Ad flows: interstitial after eligible deaths only; rewarded Continue; ad-free users see none; consent denied path | not run | — | — | Use test/licensed device; verify EEA privacy options button. |
| 7 | Billing: purchase, pending, cancel, refund, restore, monthly expiry with 3-day offline grace | not run | — | — | Play Console License testing on Internal testing track. |
| 8 | Play Games: sign in, score submit, rank refresh, sign-out, account switch | not run | — | — | Requires published Play Games Services project + tester accounts. |
| 9 | Accessibility: TalkBack through Menu, Game Over, Compete; Switch Access for PLAY | not run | — | — | Record any unlabeled icons or awkward focus jumps. |
| 10 | Device spread: low-end (2 GB RAM, Android 8–10), mid-range Android 13–14, Android 15–16, tablet/foldable; 60/90/120 Hz | not run | — | — | Record frame pacing and Android 13+ notification prompt check. |
| 11 | Android vitals pre-launch report in Play Console reviewed before production | not run | — | — | Check crashes, ANRs, accessibility warnings, screenshots. |

---

## 4. Play Listing Graphics Status (`docs/STORE_LISTING.md`)

| Asset | Status | Notes |
|---|---|---|
| App Icon (`512×512` PNG) | not run | Owner export from launcher artwork before upload. |
| Feature Graphic (`1024×500` PNG/JPG) | not run | Owner design per brief in `docs/STORE_LISTING.md`. |
| Phone Screenshots (4–8 × `1080×1920`) | not run | Capture on real device/emulator once final backend & UI are live. |
| Tablet Screenshots (optional 2–4) | not run | Recommended if targeting Large Screens. |
