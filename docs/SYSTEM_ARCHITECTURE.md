# Twin — Complete System Architecture, Gameplay & UI Design Guide

> **Document scope:** Generated from the actual Twin Android repository (`minSdk 24`, `targetSdk 36`, `versionName 1.0.0`, `TwinDatabase v4`, Twin v11 F1–F6 updates). Every package, file, constant, hex color, formula, and rule below reflects the code currently on disk.

---

## Table of Contents
1. [How It Was Built (Tech Stack & Project Structure)](#1-how-it-was-built-tech-stack--project-structure)
2. [How It Works (Runtime Architecture & Systems)](#2-how-it-works-runtime-architecture--systems)
3. [Backend, Firestore Rules & Anti-Cheat](#3-backend-firestore-rules--anti-cheat)
4. [How It Should Be Played (Gameplay Guide)](#4-how-it-should-be-played-gameplay-guide)
5. [UI Coloring & Visual System](#5-ui-coloring--visual-system)
6. [How the UI Was Built (Components, Screens & Navigation)](#6-how-the-ui-was-built-components-screens--navigation)
7. [Build Modes, Testing & Current Deployment Status](#7-build-modes-testing--current-deployment-status)

---

## 1. How It Was Built (Tech Stack & Project Structure)

### Core Platform & Build Tooling
| Layer | Choice / Version (from `gradle/libs.versions.toml` & `app/build.gradle.kts`) |
| --- | --- |
| Language & UI | **Kotlin `2.4.21`**, **Jetpack Compose** (`composeBom 2024.09.00`), **Material 3** |
| Build system | **AGP `9.1.1`**, Gradle Kotlin DSL (`.gradle.kts`), **KSP `2.3.14`** |
| Android SDK | `compileSdk 36.1`, `targetSdk 36`, `minSdk 24`, `namespace = "com.example"` |
| Navigation | **Navigation Compose `2.8.9`** (`TwinNavHost`) |
| Lifecycle & async | Lifecycle Compose `2.8.7`, Kotlin Coroutines `1.10.2`, `StateFlow` / `collectAsStateWithLifecycle` |
| Local persistence | **Room `2.7.0`** (`TwinDatabase` v4, WAL mode, `exportSchema = true`) + **DataStore Preferences `1.1.7`** |
| Background jobs | **WorkManager `2.10.0`** (daily/smart local reminders) |
| Cloud social stack | **Firebase BOM `35.1.0`** (`auth`, `firestore`, `messaging`, `appcheck-playintegrity`, `appcheck-debug`), **Google Services plugin `4.5.0`** (applied conditionally if `app/google-services.json` exists) |
| Google Sign-In | **Jetpack Credential Manager `1.3.0`** + `googleid 1.1.1` (`GetSignInWithGoogleOption`) |
| Monetization & Play | **Google AdMob `25.5.0`** + UMP consent, **Play Billing KTX `9.1.0`**, **Play Games Services v2 `22.1.0`**, **Install Referrer `2.2`** |
| Testing | JUnit `4.13.2`, Coroutines Test `1.10.2`, **Robolectric `4.16.1`**, Compose UI Test (`ui-test-junit4`), WorkManager Testing, Node.js `rules-tests/` (`@firebase/rules-unit-testing`) |
| Fonts | Local `.ttf` font files: **Archivo Black** (`R.font.archivo_black`) & **Archivo** (`R.font.archivo`) |

### Manual Dependency Injection (`AppContainer.kt`)
Twin deliberately avoids Hilt/Dagger to keep startup fast and dependencies explicit. A single `AppContainer` creates lazy singletons:
- `database` (`TwinDatabase.create(...)`), `settingsRepository` (`SettingsStore`), `twinRepository` (`TwinRepositoryImpl`), `socialStore` (`SocialIdentityStore`)
- `audioEngine` (`AudioEngine`), `hapticsManager` (`HapticsManager`)
- `socialBackend` — automatically switches at runtime:
  1. `FirebaseSocialBackend` when `HAS_GOOGLE_SERVICES_JSON && ENABLE_REAL_SOCIAL`
  2. `UnavailableSocialBackend` in **non-debug** builds when Firebase config is missing (never ships `FakeSocialBackend` in release)
  3. `FakeSocialBackend` in **debug/test** builds without Firebase config (phone-local in-memory social world)
- `billingManager` (`RealBillingManager` vs `FakeBillingManager`), `consentController` (`RealConsentController` vs `FakeConsentController`), `adsManager` (`RealAdsManager` vs `FakeAdsManager`), `playGamesManager` (`RealPlayGamesManager` vs `FakePlayGamesManager`)
- `analytics` & `crashReporter` (default `NoOpAnalytics` / `NoOpCrashReporter`; optional wiring docs live in `docs/real_impl/`)

### Single-Source Build Configuration (`gradle.properties`)
Placeholder-guarded properties read by `app/build.gradle.kts` and validated by `:app:checkReleaseIds`:
- `TWIN_APPLICATION_ID` (currently placeholder `com.aistudio.twin.rkvmtq` — must be changed before first Play upload)
- `TWIN_ADMOB_APP_ID`, `TWIN_AD_INTERSTITIAL_ID`, `TWIN_AD_REWARDED_ID`
- `TWIN_GAME_SERVICES_PROJECT_ID`, `TWIN_LEADERBOARD_ID`
- `TWIN_PRIVACY_POLICY_URL`, `TWIN_LINK_HOST` (optional App Links host)

### Package Map (`app/src/main/java/com/example/twin/`)
```text
com/example/twin/
├── di/
│   └── AppContainer.kt                    # Manual DI container & real/fake backend switching
├── engine/                                # Pure Kotlin, ZERO Android imports, zero per-frame allocs
│   ├── Config.kt                          # Logical geometry, 120 Hz step, difficulty & Overdrive curves
│   ├── Engine.kt                          # Fixed-timestep loop, pools, collision, scoring, slow-mo
│   ├── Bar.kt                             # Bar entity + BarPool(16)
│   ├── Rng.kt                             # Deterministic seeded RNG
│   ├── FairnessGenerator.kt               # Reachability-constrained gap placement
│   ├── InputMapper.kt                     # ABSOLUTE / RELATIVE drag, sensitivity, dead-zone, keyboard
│   ├── ModeRules.kt                       # Rules config container
│   ├── RenderSnapshot.kt                  # Zero-allocation snapshot read directly in Canvas draw phase
│   ├── SyncSystem.kt                      # Consecutive Perfect streak multiplier (0..5 -> x1..x3)
│   └── ZoneSystem.kt                      # Cosmetic zones: Dawn, Dusk, Neon, Void, Prism
├── domain/
│   ├── model/                             # Models.kt, CosmeticCatalog.kt (20+ skins + Rival Slayer)
│   ├── repo/                              # Repositories.kt interfaces
│   ├── usecase/                           # EconomyConfig.kt (ComputeCoins), DeathHintEngine.kt, StreakTracker.kt
│   ├── anticheat/                         # RunRecorder.kt (SHA-256 hash chain), ScorePlausibility.kt
│   └── social/                            # SocialConfig.kt, SocialModels.kt, SocialValidators.kt, ChallengeDerivedView.kt
├── data/
│   ├── db/                                # TwinDatabase.kt (v4), Entities.kt, Daos.kt
│   ├── prefs/                             # SettingsStore.kt, SocialIdentityStore.kt (DataStore)
│   └── repo/                              # TwinRepositoryImpl.kt
├── platform/
│   ├── audio/                             # AudioEngine.kt (SoundPool + AudioTrack), MusicComposer.kt (20s loop)
│   ├── haptics/                           # HapticsManager.kt
│   ├── ads/                               # AdsAndConsent.kt (AdMob + UMP + 13+ config + AdPolicy)
│   ├── billing/                           # BillingManager.kt (ad_free_monthly & ad_free_lifetime)
│   ├── games/                             # PlayGamesManager.kt (Play Games v2, offline queue)
│   ├── analytics/                         # AnalyticsAndCrash.kt
│   ├── notifications/                     # ReminderScheduler, TwinReminderWorker, TwinReminderPolicy,
│   │                                      # TwinNotificationHelper, TwinFirebaseMessagingService
│   └── social/                            # SocialBackend, FirebaseSocialBackend, FirebaseSocialSquadsChallenges,
│                                          # FakeSocialBackend, UnavailableSocialBackend, FriendProfileFetcher,
│                                          # SocialLeaderboardSorter, GoogleAuthHelper, InstallReferrerHelper
└── ui/
    ├── theme/                             # Tokens.kt, TwinTheme.kt, Typography.kt, Palettes.kt
    ├── components/                        # TwinComponents.kt (TwinCard, TwinButton, OrbPairBadge, toggles, etc.)
    ├── nav/                               # TwinNavHost.kt (all routes, deep links, lifecycle hooks)
    ├── game/                              # GameViewModel.kt, GameScreen.kt, BoardCanvas.kt, GameOverlays.kt
    └── screens/                           # SplashAndConsentScreens, MenuScreen + menu/MenuModules,
                                           # CompeteScreen, WorldBoardSection, SquadsAndChallengesScreens,
                                           # ProfileScreen, PlayerDetailSheet, SkinsAndShopScreens,
                                           # StatsAndLeaderboardsScreens, SettingsScreen, PremiumScreen,
                                           # ChallengeShareHelper
```

Additional top-level directories:
- `firestore.rules` — Firestore security rules
- `firestore.indexes.json` — composite indexes for `challenges`, `friendRequests`, `members`, `users`, and `worldScores`
- `functions/` — Cloud Functions TypeScript project (push notifications / server helpers)
- `rules-tests/` — `@firebase/rules-unit-testing` test suite (`rules.test.js`)
- `scripts/` — `e2e_two_users.js`, `replay_check.js`, `review_reports.js`, `release_gate.sh`, `verify_release.sh`
- `docs/` — architecture, security, policy, store listing, data safety, test plan, release checklist

---

## 2. How It Works (Runtime Architecture & Systems)

### High-Level Data Flow
```text
┌──────────────────────────────────────────────────────────────────────┐
│ UI Layer (Jetpack Compose + TwinNavHost + Screens + GameOverlays)    │
│   └─ BoardCanvas reads RenderSnapshot directly in Canvas draw phase  │
└───────────────┬──────────────────────────────────┬───────────────────┘
                │ StateFlow / events               │ User actions
                ▼                                  ▼
┌──────────────────────────────┐   ┌───────────────────────────────────┐
│ GameViewModel                │   │ Platform Services (AppContainer)  │
│  ├─ Drives 120 Hz Engine     │   │  ├─ AudioEngine & HapticsManager  │
│  ├─ Records runs via         │   │  ├─ AdsManager / ConsentController│
│  │  RunRecorder (sidecar)    │   │  ├─ BillingManager (Play Billing) │
│  └─ Triggers SFX/haptics/ads │   │  ├─ PlayGamesManager (v2)         │
└───────────────┬──────────────┘   │  ├─ ReminderScheduler / FCM       │
                │                  │  └─ SocialBackend (Real/Fake/Off) │
                ▼                  └───────────────┬───────────────────┘
┌──────────────────────────────┐                   │
│ Pure Kotlin Core             │                   ▼
│  ├─ Engine (0 Android deps)  │   ┌───────────────────────────────────┐
│  ├─ Fairness / Sync / Zone   │   │ Persistence & Cloud               │
│  ├─ ComputeCoins / Plausib.  │   │  ├─ Room TwinDatabase v4 (local)  │
│  └─ SocialModels / Sorter    │   │  ├─ DataStore prefs & social ID   │
└──────────────────────────────┘   │  └─ Firebase Auth/Firestore/FCM   │
                                   └───────────────────────────────────┘
```

### Fixed-Timestep Simulation Engine (`engine/Engine.kt`)
- **Zero Android imports & zero heap allocations** inside `step()` and `snapshot()`.
- **Pre-allocated object pools:** `BarPool(16)`, `TrailBuffer(24)`, `ParticlePool(64)`, `ArrayList<EngineEvent>(16)`, single mutable `RenderSnapshot`.
- **Logical coordinate space:** Width `100.0` (`LANE = 50.0` each for Lane A & Lane B), Height `150.0`, Orb vertical anchor `OY = 120.0`, Orb radius `R = 3.4`, Bar thickness `TH = 5.0`.
- **Simulation clock:** Fixed **`120 Hz`** (`STEP_SEC = 1/120`), max `6` steps per frame, frame `dt` clamped to `0.05 s` so stalls never tunnel orbs through bars.
- **Input smoothing:** Exponential smoothing with time constant `SMOOTHING_TAU_SEC = 0.035 s` (`k = 1 - exp(-STEP_SEC / τ)`).
- **Death slow-mo & flow:** On crash, simulation slows to `0.25x` for `1.2 s` (`DEATH_SLOWMO_SEC`), adds screen shake, bursts particles, then enters `GAME_OVER` with a `350 ms` input lock (`GAMEOVER_INPUT_LOCK_MS`) to prevent accidental instant restarts.
- **Continue revive:** Resumes with a 3-step countdown (`0.6 s` per step) and `1.5 s` of invulnerability (`CONTINUE_INVULN_SEC`).

### Reachability-Constrained Fairness (`FairnessGenerator.kt`)
- Converts each bar's gap centre into required normalized input `u ∈ [0, 1]`.
- Because Orb B moves **inversely** (`1.0 - u`), `requiredU(lane, gapCentre)` maps both lanes onto the same input space.
- At high speeds, it checks whether `|uReq - prevUReq|` fits within `maxSlewUPerSec * dtArriveSec + prevTolU + tolU`.
- Up to `6` random redraws are attempted; if none are reachable, the gap centre is clamped toward the previous bar's required `u` so impossible full-width consecutive jumps are prevented while preserving randomness.

### Procedural Audio Engine (`AudioEngine.kt` + `MusicComposer.kt`)
No bulky MP3 assets are bundled. Everything is synthesized procedurally at **44.1 kHz, 16-bit PCM**:
- **SFX (`SoundPool`, max 8 streams, mono):** Cached into `cacheDir/twin_sfx/`. Includes pentatonic Sync-level chimes (`C5, D5, E5, G5, A5, C6`), UI taps, unlocks, near-miss/collision cues, and countdown tones.
- **Music (`AudioTrack`, stereo):** `MusicComposer` generates a seamless, clickless **20.0-second (8-bar @ 96 BPM)** ambient-electronic loop (`Dm9 / Bbmaj7 / Fmaj9 / C6/9 / Dm9 / Gm9 / Bbmaj7 / C9`) with detuned pads, warm sub-bass, stereo Twin arpeggio bells, soft pulse, and circular stereo shimmer delay.
- **Audio focus & ad safety:** Handles `AUDIOFOCUS_LOSS`, transient ducking (`AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK`), and automatic muting during fullscreen ads (`adMuted`).

### Local Persistence (`data/`)
- **Room `TwinDatabase` (`version = 4`, WAL mode, `exportSchema = true`)** stores 5 tables in `twin.db`:
  - `runs` — recent run telemetry (`seed`, `score`, `passes`, `nearMisses`, `perfects`, `maxSync`, `durationMs`, `continued`, `timestampUtc`)
  - `profile` — local coins, best score, lifetime passes/runs/near-misses/perfects, play time, `equippedOrbId`
  - `unlocks` — unlocked cosmetic skin IDs and timestamps
  - `entitlements` — cached Play Billing entitlement state (`ad_free_monthly`, `ad_free_lifetime`), hashed purchase token, `acknowledged`
  - `challenge_stats` — persistent challenge win counter (drives **Rival Slayer** unlock at 5 wins)
- **Migrations:** Explicit `MIGRATION_2_3` (`entitlements`) and `MIGRATION_3_4` (`challenge_stats`). Destructive fallback is restricted to `BuildConfig.DEBUG`. Release builds wrap opening with `RecoveringOpenHelperFactory` so database corruption recreates `twin.db` safely without crash-looping.
- **DataStore (`SettingsStore` & `SocialIdentityStore`):** Stores theme, input mode/sensitivity/dead-zone, color-blind mode, reduced motion, custom skin colors, audio toggles, social nickname/country/`discoverable`/`showOnWorldBoard`, cached friend/squad IDs, pending best score/duration/hash for offline sync, and notification throttle state.
- **Note:** Coins, skins, local runs, and stats are **device-local**; Play Billing restores Ad-Free entitlements automatically via Google Play.

---

## 3. Backend, Firestore Rules & Anti-Cheat

### Backend Switching & Current State
- `app/google-services.json` and `.firebaserc` are **not committed** to the repo (owner setup step).
- Debug builds run `FakeSocialBackend` (in-memory, single-device) with rules parity; non-debug builds without Firebase show `UnavailableSocialBackend` (`"Online features unavailable"`).
- **Auth note:** `FirebaseSocialBackend` currently supports anonymous auth (`signInAnonymously()` at line 301) plus Google account linking/switching via Jetpack Credential Manager (`CredentialManagerGoogleIdTokenProvider` using `GetSignInWithGoogleOption`).

### Firestore Collections & Access Design
| Collection | Purpose | Access / Security Rules |
| --- | --- | --- |
| `users/{uid}` | Public profile, scores, country, `friendCode`, `discoverable`, `showOnWorldBoard`, server `bestServerAt`, optional `runHash` / `bestRunHash` | `get`: any signed-in user (enables Friend Board without failing when a friend hides from search). `list`: **only** World Board (`showOnWorldBoard == true`, `orderBy best/weekBest DESC`, `limit <= 50`) OR name search (`discoverable == true`, `orderBy nameLower ASC`, `limit <= 10`). Owner-only create/update with strict anti-cheat checks; `hidden` flag is Admin-SDK only. |
| `worldScores/{uid}` | Minimal **non-PII** index (`best`, `weekBest`, `weekId`, `country`, `showOnWorldBoard`) solely for Firestore **`count()`** world-rank aggregation | `get`: owner only. `list`: signed-in where `showOnWorldBoard == true` (enables accurate `#N of Total` rank outside Top 50 while keeping `users/{uid}` locked against scraping). Create/update validates `keys().hasOnly(...)` and cross-checks every field against `getAfter(/users/{uid})`. |
| `users/{uid}/friends/{friendUid}` | Mutual friend edges (cap `300`) | Owner read/create/delete; no update. |
| `users/{uid}/blocked/{blockedUid}` | Blocked player edges | Owner read/create/delete; no update. |
| `users/{uid}/private/{docId}` | Client FCM token & notification prefs (`fcm`) and server-only docs (`pushRate`) | Owner read/delete. **Create/update restricted strictly to `docId == 'fcm'`** with field/range validation; `pushRate` is Admin SDK only. |
| `friendCodes/{code}` | Exact lookup for `TW-XXXXXX` codes | `get` signed-in, `list: false`, create verified via `getAfter(/users/{uid}).friendCode`. |
| `friendRequests/{from_to}` | Consent-based friend requests (`CODE`, `CHALLENGE`, `SQUAD`, `NAME_SEARCH`) | Sender/recipient read & delete; recipient may only update `status` to `ACCEPTED`/`DECLINED`. |
| `squads/{squadId}` & `members/{uid}` | Squads (cap `500` members, `5` squads/user) | `members/{uid}` shares score plausibility, `runHash`, and `bestServerAt` rate checks. |
| `challenges/{id}` & `attempts/{doc}` | Head-to-head challenges (`TW-CH-XXXX`, `48 h` TTL, `3` attempts max) | Attempt `atMs` must be within `±5,000 ms` of `request.time`. |
| `reports/{reportId}` | Abuse/cheat reports | Signed-in create only; read/update/delete denied (owner reviews via `scripts/review_reports.js`). |

### Key F1–F3 Architectural Fixes
- **Friend Board (`F1`):** Replaced disallowed `whereIn(FieldPath.documentId())` list queries with bounded individual document `get()` calls (`FriendProfileFetcher.kt`, concurrency `5`, timeout `3 s`), so friends with `discoverable = false` still appear on friends' leaderboards.
- **Decoupled Visibility (`F3`):**
  - `discoverable` (*"Let people find me by name"*) controls **only** name search.
  - `showOnWorldBoard` (*"Show me on World Board"*) controls **only** World Board listings and `worldScores` rank counting.
- **Truthful World Rank (`F3`):** `FirebaseSocialBackend.loadWorldLeaderboard` fetches Top 50 from `users` and runs `AggregateSource.SERVER` `count()` on `worldScores` for `totalRankedPlayers` and exact rank when outside Top 50 (gracefully falls back to `pointsToTop50` if an index isn't deployed or offline).

### Multi-Layer Anti-Cheat (`docs/SECURITY.md`)
> **Honest limit:** No client-side check can make an APK unhackable. These layers raise the bar against casual score edits and preserve moderation control.
- **L1 (Firestore Rules):** `score ∈ [0, 1000]`, `bestDurationMs >= best * 300 ms` (no `dur == 0` bypass when `best > 0`), `bestServerAt == request.time` rate check (no rewind, `(newScore - oldScore) * 300 <= elapsed`), monotonic `best` / same-week `weekBest`, mandatory 64-char SHA-256 `runHash` above score `150`, server-only `hidden` moderation flag.
- **L2 (Transport & Integrity):** `network_security_config.xml` forbids cleartext HTTP; Firebase App Check wired with Debug (debug builds) and Play Integrity (release builds; keep in **Monitor mode** for sideloaded APKs).
- **L3 (Run Hash Chain):** `RunRecorder` captures `seed`, `rulesVersion`, 30 Hz quantized 8-bit input trace (`<= 10 KB`), and pass ticks (`<= 1,200`) into a chained SHA-256 `runHash` stored beside the run (`bestRunHash`). `scripts/replay_check.js` mirrors this chain in Node.js.
- **L4 (Statistical Anomaly Flags):** `ScorePlausibility.analyze()` flags `IMPLAUSIBLE_SCORE`, `IMPLAUSIBLE_DURATION`, `HIGH_PERFECT_RATIO` (`>= 98%` over `>= 100` passes), `FAST_PASS_RATE` (`>= 2.8/s` over `> 120 s`), `LOW_INPUT_JITTER` (variance `< 0.0005`), and `NO_NEAR_MISS_HIGH_SCORE` (`0` over `>= 200` passes). Flagged scores stay local as *"Score pending check"* until 24 hours pass or a confirming run reaches `>= 80%`.

### Notifications & Deep Links
- **Smart local reminders (`WorkManager`):** `TwinReminderPolicy` enforces quiet hours (`22:00–08:00` local), max ignored streak (`3`), stale-data suppression (`48 h`), expiring challenge alerts (`6 h`), and comeback idle reminders (`3 d`). `POST_NOTIFICATIONS` is never requested before a user creates a profile and completes a social action.
- **Push (`TwinFirebaseMessagingService`):** Receives server-triggered social pushes from `functions/` (rate-limited via server-only `users/{uid}/private/pushRate`).
- **Deep links & Install Referrer:** Handles `twin://join/...` and optional `https://<TWIN_LINK_HOST>/...` links plus Play Install Referrer (`InstallReferrerHelper`) once on first launch, deferring invites while a run is actively playing (`"Invite waiting"` chip on Game Over).

---

## 4. How It Should Be Played (Gameplay Guide)

### Core Premise: Mirrored Dual-Orb Arcade
You control **two orbs simultaneously** — **Orb A** in the left lane and **Orb B** in the right lane — as horizontal bars with narrow gaps scroll downward toward you.
- **The Twist (Mirrored Control):** Moving your finger **right** slides Orb A **right** and Orb B **left** (mirrored symmetry around the centre divider). Moving **left** slides Orb A **left** and Orb B **right**.
- **Goal:** Thread the matching orb cleanly through each bar's gap as bars alternate between Lane A and Lane B. Touching a bar ends the run!

### Controls
Configurable in **Settings**:
- **Absolute Drag (default):** The orbs track your finger's horizontal X position across the screen directly (`u ∈ [0, 1]`).
- **Relative Drag:** Sliding anywhere left/right moves the orbs by the horizontal delta from your touch-down anchor (scales with **Sensitivity** and optional edge **Dead Zone** `0..0.08`).
- **Keyboard support:** Left/Right directional stepping at `1.6 * sensitivity` per second.
- **Pause & Revive:** Pause anytime mid-run. On your first crash, optionally watch a rewarded **Continue** ad (when available) to resume with a 3-step countdown and `1.5 s` of invulnerability.

### Scoring, Skill Mechanics & Progression
- **Passing a bar:** `+1` score per bar passed (hard cap **`SCORE_CAP = 1000`**; duration tie-breaker matters at 1000).
- **Hit forgiveness:** Collision radius is forgiving (`0.35 * R`) so tight grazes feel fair.
- **Near Miss:** Clearing a bar within `0.9` logical units triggers crisp feedback and tracks lifetime near misses.
- **Perfect Pass:** Threading inside the central `18%` of the gap (`PERFECT_RATIO = 0.18`) increments your **Sync streak**.
- **Sync Streak System (`SyncSystem.kt`):** Consecutive Perfect passes level up Sync `0 -> 5` with ascending pentatonic chimes (`C5..C6`) and visual energy (resets on a non-Perfect pass). Coin multipliers scale:
  | Sync Level | 0 | 1 | 2 | 3 | 4 | 5 (Max) |
  | --- | --- | --- | --- | --- | --- | --- |
  | Coin Multiplier | `x1.0` | `x1.25` | `x1.5` | `x2.0` | `x2.5` | `x3.0` |
- **Cosmetic Zones (`ZoneSystem.kt`):** Every **`25` passes**, the board smoothly blends over **`2.0 s`** (instant if Reduced Motion is enabled) through 5 visual zones, looping forever:
  **`Dawn` → `Dusk` → `Neon` → `Void` → `Prism`**

### Difficulty & Overdrive Curve (`Config.kt`)
| Phase | Score Range | Gap Width | Bar Speed | Spawn Interval |
| --- | --- | --- | --- | --- |
| Opening | `0` | `22.0` | `56.0 u/s` | `0.74 s` |
| Standard ramp | `1..150` | shrinks `0.06/pt` (floor `12.5`) | `+0.60/pt` (cap `150`) | `-0.0025 s/pt` (floor `0.38 s`) |
| Late game | `151..250` | `12.5` | gentle ramp to `165` | tapers to `0.34 s` |
| **Overdrive** | **`250..1000`** | tightens to **`10.5`** | ramps to **`200.0 u/s`** | tapers to **`0.28 s`** |

### Coin Economy (`ComputeCoins`)
Coins are awarded automatically at the end of each run (no claim button, capped at `9,500`/run):
```text
base  = score + (score * score) / 120
bonus = +25 coins if (isNewBest && score >= 10)
```
Examples: `10 → 10` (+25 if best), `40 → 53`, `100 → 183`, `200 → 533`, `1000 → 9,333`.
Continuing a run credits only the **delta** coins gained past the pre-continue score.

### Skins & Custom Color Studio (`CosmeticCatalog.kt`)
Colour-only cosmetics — they never affect physics or leaderboard scores. Includes **20 curated skins** plus the milestone reward:
- **Free starters:** `Solar & Cobalt` (`orb_classic`), `Black & White` (`orb_mono`)
- **Coin unlocks (`150` to `5,000` coins):** `Teal & Rose`, `VIBGYOR Prism` *(animated 7-color rainbow cycle)*, `Ember & Mint`, `Sakura & Navy`, `Mint & Noir`, `Marigold & Indigo`, `Sunset Mosaic`, `Plum & Jade`, `Aurora Multi`, `Magma & Ice`, `Crimson & Sky`, `Chalk & Ink`, `Peach & Pine`, `Cyber Synth`, `Volt & Violet`, `Cosmic Nebula`, `Glacier & Rust`, `Prism Pair`
- **Milestone unlock (no coins):** **`Rival Slayer`** (`orb_rival_slayer`) — unlocked automatically after winning **5 Challenges**
- **Custom Color Studio:** Players can mix custom Orb A & Orb B colors from 14 swatches (Black, White, Silver, Violet, Indigo, Blue, Cyan, Mint, Green, Yellow, Orange, Red, Coral, Pink), adjust hue, toggle animated **VIBGYOR Rainbow Cycle**, and pick trail styles (`DOTS`, `RIBBON`, `RINGS`)

### Social & Competitive Modes
1. **World Board:** Toggle **All-Time / This Week** and **Global / Country**. Shows Top 50, your exact rank (`#N of Total`) even outside Top 50, and `+pts needed` to enter Top 50.
2. **Friends Leaderboard:** Add friends via `TW-XXXXXX` code, player name search (min 3 chars), squad roster, or challenge invite. Consent-based (request → accept/decline). Includes live in-game rival passing callouts (`PASSED <Name>!`).
3. **Squads:** Create or join via `TW-XXXX` code (up to 500 members/squad, 5 squads/user). Weekly resets (IST countdown), rank deltas, and owner management (rename/remove members).
4. **Challenges (`TW-CH-XXXX`):** Any run with score **`>= 10`** can become a 48-hour challenge (share link or send directly to a mutual friend). Challengers get **`3` attempts**, see a dashed target line & `"BEAT <NAME> N"` HUD chip, earn `"BEATEN!"` / `"YOU WIN"` banners, and can rematch. Winning 5 unlocks **Rival Slayer**.
5. **Safety controls:** In-app Report, Remove Friend, Block Player, Profile Privacy toggles (**Let people find me by name** vs **Show me on World Board**), and 2-step **Delete My Profile**.

---

## 5. UI Coloring & Visual System

Twin uses a **tactile neo-brutalist arcade aesthetic**: crisp high-contrast ink outlines (`3dp`), hard offset drop shadows (no blurry shadows), bright flat lane surfaces, and color-blind-safe shape differentiation.

### Core Theme Color Palette (`ui/theme/Tokens.kt` & `TwinTheme.kt`)
| Token | Light Theme | Dark Theme | Role |
| --- | --- | --- | --- |
| `bg` | `#F2F4F7` | `#0F1218` | Screen background |
| `card` | `#FFFFFF` | `#1C212B` | Card surfaces, Ghost button fill, modal backgrounds |
| `ink` | `#1B1F2A` | `#F1F3F8` | Primary text, 3dp outlines, hard offset shadows |
| `muted` | `#4F5666` | `#9AA2B3` | Secondary text, labels, metadata |
| `laneA` | `#FFE9A6` | `#3B3213` | Left lane warm tint |
| `laneB` | `#CADBFF` | `#16264A` | Right lane cool tint |
| `bar` | `#1B1F2A` | `#E9ECF4` | Scrolling obstacle bars (auto-swapped if contrast `< 4.5:1`) |
| `orbA` *(primary)* | `#FF5A2E` | `#FF7A52` | Vibrant Solar orange orb art, primary buttons, equipped/unlocked chips, switches, sliders, progress fill |
| `orbB` *(secondary)* | `#2740FF` | `#6C85FF` | Cobalt blue orb art, Secondary buttons, badges |
| `disabledBg` / `disabledFg` | `#E0E5EC` / `#475061` | `#282E3A` / `#B8C0D2` | Disabled buttons & badges (`>= 4.5:1` contrast) |

### Button Text Contrast
- **All buttons, chips, and badges on vibrant orange (`orbA`: `#FF5A2E` Light / `#FF7A52` Dark) and blue (`orbB`: `#2740FF` Light / `#6C85FF` Dark) backgrounds use `#FFFFFF` white text** per owner visual preference.
- Ghost buttons, disabled buttons, and tinted lane chips keep their existing foreground colors (`colors.ink`, `LightDisabledFg`/`DarkDisabledFg`).

### Color-Blind Mode & Zone Palettes (`ui/theme/Palettes.kt`)
- **Shape differentiation (always on):** Orb A carries an **arc/ring notch**; Orb B carries a **centre dot** — players never rely solely on hue to tell orbs apart.
- **Color-Blind Mode:** Switches lanes to warm cream (`#FDE2B8`) / ice blue (`#CFE8FF`) in Light (or `#1F2430` / `#131A29` in Dark) and orbs to Okabe-Ito-inspired Orange (`#E66100` / `#FF8533`) & Blue (`#005AB5` / `#3399FF`).
- **Dynamic Zones (`forZone`):**
  - `Dawn` — base palette
  - `Dusk` — blends lanes toward warm terracotta `#D97757` and slate indigo `#3E4C88`
  - `Neon` — darkens lanes toward `#121826` / `#151E33`, bright `#F3F6FF` bar, luminous `#FF7A33` / `#47C1FF` orb blend
  - `Void` — deep `#12141C` / `#181B26` lanes with `#E9ECF4` bar and lifted orbs
  - `Prism` — pastel lavender `#E0BBE4` / `#957DAD` blend
  - Every zone enforces a post-blend **bar-to-lane contrast guard `>= 4.5:1`**, auto-flipping bar ink to light `#F4F6FA` or dark `#1B1F2A` if needed.

### Typography (`ui/theme/Typography.kt`)
| Style | Family | Weight | Size / Line Height | Tracking |
| --- | --- | --- | --- | --- |
| `displayLarge` | Archivo Black | Normal | `48sp / 52sp` | `0sp` |
| `headlineLarge` | Archivo Black | Normal | `28sp / 32sp` | `0.5sp` |
| `headlineMedium` | Archivo Black | Normal | `22sp / 26sp` | `0.4sp` |
| `titleLarge` | Archivo Black | Normal | `18sp / 22sp` | `0sp` |
| `titleMedium` | Archivo | Bold | `16sp / 20sp` | `0sp` |
| `bodyLarge` | Archivo | Medium | `15sp / 21sp` | `0sp` |
| `bodyMedium` | Archivo | Medium | `13sp / 18sp` | `0sp` |
| `labelLarge` | Archivo Black | Normal | `15sp` (uppercase buttons) | `0.8sp` |
| `labelSmall` | Archivo | Bold | `11sp` | `1.2sp` |

### Adaptive App Icon (F5 Verified)
- `res/mipmap-anydpi-v26/ic_launcher.xml` & `ic_launcher_round.xml` combine:
  - **Background:** `ic_launcher_background.xml` — solid `#FFFFFF`
  - **Foreground:** `twin_app_icon_fg.png` — `512×512` RGBA, transparent exterior (floodfill-masked while preserving interior white highlights/dots), bbox `[127, 172, 385, 341]`, max pixel radius **`146.6 px`** (inside the `66dp` safe circle radius of `156.4 px`)
  - **Monochrome (Android 13+ themed icons):** `twin_app_icon_mono.png` — exact same `512×512` bbox `[127, 172, 385, 341]`, `1` opaque RGB (`#FFFFFF` + alpha)
- Legacy non-adaptive PNGs (`ic_launcher.png` square & `ic_launcher_round.png` circularly masked) across `mdpi`, `hdpi`, `xhdpi`, `xxhdpi`, and `xxxhdpi`, with zero conflicting `.webp` launcher files.

---

## 6. How the UI Was Built (Components, Screens & Navigation)

### Geometry & Spacing Tokens (`TwinTokens`)
- **4dp spacing grid**, `ScreenPadding = 16dp`, `MaxContentWidth = 440dp` (centers cleanly on tablets/foldables)
- **Outlines & hard shadows:** `OutlineWidth = 3dp`, `CardRadius = 20dp`, `CardShadowOffset = 6dp`, `ButtonRadius = 14dp`, `ButtonShadowOffset = 4dp`, `ButtonPressedShift = 3dp`

### Core Reusable Primitives (`ui/components/TwinComponents.kt`)
- **`TwinCard`** — Rounded container (`20dp`), `3dp` ink border, hard vertical offset shadow (`6dp`, solid `ink`), `16dp` default padding.
- **`TwinButton`** — Three styles:
  - `PRIMARY`: `colors.orbA` fill (`#FF5A2E` Light / `#FF7A52` Dark) + white (`#FFFFFF`) uppercase `labelLarge` text
  - `SECONDARY`: `colors.orbB` fill (`#2740FF` Light / `#6C85FF` Dark) + white (`#FFFFFF`) uppercase `labelLarge` text
  - `GHOST`: `colors.card` fill + `colors.ink` text
  - Tactile animation: depresses `3dp` (`65 ms` tween) while shadow shrinks `4dp → 1dp` on press. Minimum height `52dp` (`>= 48dp` accessibility touch target).
- **`TwinChip`** — Pill/badge with readable accent foreground (`gameover_rival_slayer_unlocked`, `btn_equipped`, `#Rank of Total`, etc.).
- **`OrbPairBadge`** — Custom Canvas rendering of Orb A (with notch arc) and Orb B (with centre dot).
- **`TwinToggleRow`, `TwinSegmentedControl`, `TwinConfirmDialog`, sliders** — Shared styling with `>= 48dp` touch targets and `testTag` hooks on every primary control for Robolectric Compose testing.

### Rendering Strategy (`BoardCanvas.kt`)
- The game loop updates `RenderSnapshot` in place at up to 120 Hz.
- `BoardCanvas` reads `RenderSnapshot` **inside the Compose `Canvas` draw phase**, avoiding Compose tree recomposition and GC allocations during gameplay.
- Draws lane fills, blended Zone backgrounds, dashed challenge target line (when in a Challenge), rounded bars, orb trails (`DOTS` / `RIBBON` / `RINGS`), Orb A (ring notch) & Orb B (dot) with live custom/VIBGYOR rainbow colors, hit particles, and screen-shake offsets.

### Navigation Routes (`TwinNavHost.kt`)
| Route | Screen | Key Features |
| --- | --- | --- |
| `splash` | `SplashScreen` | Brand intro, UMP consent check, initial audio/billing/social bootstrap (no forced login) |
| `menu` | `MenuScreen` + `MenuModules` | Top bar (profile avatar, coins, audio/settings), centered PLAY CTA, streak dots & progress bar, Home Challenge card, Compete tile with unread request/challenge badges, Skins & Premium entry points |
| `game` | `GameScreen` + `GameOverlays` | Fullscreen `BoardCanvas`, minimal HUD (score, Sync, rival/challenge chip), Pause / Countdown / Game Over / Challenge Result / Continue / Brag / Pending Invite overlays |
| `compete?tab=...` | `CompeteScreen` + `WorldBoardSection` | Tabs for **World**, **Friends**, and **Squads**; incoming/outgoing Friend Requests & Challenges; Name Search (`min 3 chars`, debounced `400 ms`); debug **LOCAL TEST MODE** banner + Self-test button when running `FakeSocialBackend` |
| `profile` | `ProfileScreen` | Create/edit nickname (validator + `blocked_words.txt`), orb avatar picker, country picker, `discoverable` & `showOnWorldBoard` toggles, Google Sign-In link/switch, `TW-XXXXXX` code share, 2-step Delete My Profile |
| `squad/{squadId}` | `SquadDetailScreen` | Squad leaderboard (Week/All-Time), IST reset countdown, owner rename & member management, Leave Squad |
| `challenge/{code}` | `ChallengeScreen` | Challenger orb, target score, 48 h expiry, `3` attempts remaining, optional friend-request checkbox, Play/Rematch |
| `skins` | `SkinsScreen` | 20+ orb skins grid, Rival Slayer milestone card, **Custom Color Studio** (swatches, hue slider, VIBGYOR rainbow toggle, trail style picker) |
| `leaderboard` | `StatsAndLeaderboardsScreens` | Local run history, lifetime stats, Play Games World Ranking entry |
| `settings` | `SettingsScreen` | Theme (`System`/`Light`/`Dark`), Input mode (`Absolute`/`Relative`), Sensitivity, Dead Zone, Color-Blind Mode, Reduced Motion, Audio & Haptics, Notifications + OS permission launcher, `discoverable` & `showOnWorldBoard` toggles, Privacy options, Reset Local Progress |
| `premium` | `PremiumScreen` | `ad_free_monthly` & `ad_free_lifetime` Play Billing purchase & restore |

### Accessibility & Platform Compliance
- **Touch targets:** All interactive controls reserve `>= 48dp` touch area.
- **Screen readers:** Content descriptions on images/icon buttons and merged semantics on streak dot rows.
- **Edge-to-edge:** Proper insets handling across bars and bottom sheets.
- **Reduced motion:** Skips slow zone-blending animation and simplifies intense motion when toggled on.
- **1.3× font scale & tablets:** Content capped cleanly to `MaxContentWidth = 440dp` centered with scrollable columns.

---

## 7. Build Modes, Testing & Current Deployment Status

### Automated Verification Present in Repo
- **JVM & Robolectric suite (`./gradlew :app:testDebugUnitTest`):** **44 suites, 202 tests passing** (0 skipped, 0 failures, 0 errors), covering engine math, fairness, sync/zone, Room migrations (`2→3`, `3→4`), WorkManager reminders, economy, anti-cheat plausibility & hash chain, friend/squad/challenge logic, decoupled World Board visibility & exact outside-Top-50 rank, `readableOnAccent` helper contrast, and Compose UI screens.
- **Firestore rules suite (`rules-tests/rules.test.js`):** Mirrors exact Kotlin query shapes for `users` (board `showOnWorldBoard` + search `discoverable`), `worldScores` `count()` index integrity (`getAfter`), `BF2/BF5/BF9`, `F1` friend-board individual `get()`, `F2` anti-cheat (`dur == 0` denial, `bestServerAt` rate, `runHash > 150`, `private/pushRate` lockdown, `±5 s` challenge `atMs`).

### Honest Status — What Still Requires Owner Setup / Real Devices
- **Firebase not yet connected:** `app/google-services.json` and `.firebaserc` are absent, so debug builds run `FakeSocialBackend` (phone-local) and release builds run `UnavailableSocialBackend`.
- **Placeholder IDs in `gradle.properties`:** `TWIN_APPLICATION_ID`, `TWIN_ADMOB_APP_ID`, `TWIN_GAME_SERVICES_PROJECT_ID`, and `TWIN_LEADERBOARD_ID` must be replaced with production values before Google Play upload.
- **Pending live verification:** Firestore Emulator execution of `rules-tests/rules.test.js`, `functions/` build/deploy, live `AggregateSource.SERVER` `count()` queries, two-phone E2E flows (`docs/TEST_PLAN.md` Section 4), Credential Manager Google Sign-In on signed builds, real FCM push delivery, and visual inspection of restored `orbA` buttons and adaptive/monochrome launcher icons on physical devices.
