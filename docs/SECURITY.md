# Twin Security & Anti-Cheat Architecture (M6 / V5)

## Honest Threat-Model Disclaimer
No client-side anti-cheat can make an Android game **unhackable**. Any check running on a player's device can be bypassed on a rooted or repackaged APK. Twin's goal is layered defense that stops casual score edits, detects statistical anomalies, enforces server-side bounds in Firestore Security Rules, and keeps moderation owner-controlled — without bloating cost or adding friction for honest players.

## Layers

### L1 — Firestore Rules & Input Bounds
Implemented in `firestore.rules` and mirrored in `FakeSocialBackend` + `ScorePlausibility.kt` (Phase F2 hardened — stops casual tampering, not a rooted modified app):
- **Score cap:** `0..1000` (`Config.SCORE_CAP`)
- **Duration plausibility (no `dur == 0` bypass):** `0..14_400_000 ms` (4 hours). Whenever `best > 0`, `bestDurationMs` must be present and `bestDurationMs >= best * 300` ms (`Config.MIN_MS_PER_POINT`).
- **Server-time rate check (`bestServerAt`):** Clients must send `bestServerAt = FieldValue.serverTimestamp()` (`request.time`) when creating a positive score or raising `best`/`weekBest` on `users/{uid}` and `squads/{squadId}/members/{uid}`. Rule enforces `(newScore - oldScore) * 300 <= request.time.toMillis() - resource.data.bestServerAt.toMillis()` (first-write allowance when old score is `0`), and prevents rewinding `bestServerAt`.
- **Monotonicity:** `best` can only increase; `weekBest` can only increase within the same `weekId` and cannot exceed `best`.
- **Mandatory `runHash` above `150`:** `runHash` (and `bestRunHash` when stored alongside `best`) must be a 64-character lowercase SHA-256 hex string (`^[0-9a-f]{64}$`). Any `best > 150` requires a valid `runHash`.
- **Admin-only `hidden` moderation flag:** clients cannot set `hidden` on create or alter `hidden` on update. Only Firebase Admin SDK (`scripts/review_reports.js`) can hide or unhide accounts.
- **Private docs & caps:** `users/{uid}/private/{docId}` allows owner read/delete on any doc, but **only** `docId == 'fcm'` may be created or updated by clients (`pushRate` and other server docs are Admin SDK only). `friends`, `squadIds` (`<= 5`), `squads` `memberCount` (`<= 500`), `users` list query limit (`<= 50` board / `<= 10` search), and `challenges` attempts (`<= 3`, 48 h expiry, server clock skew `±5 s`).
- **Non-PII `worldScores/{uid}` count index:** stores only `{best, weekBest, weekId, country, showOnWorldBoard}` (cross-checked against `users/{uid}` via `getAfter()`) so Firestore `count()` aggregation gives truthful World Rank outside Top 50 while `users/{uid}` stays locked to tight list limits and `showOnWorldBoard` stays decoupled from name-search `discoverable`.

### L2 — App Integrity & Transport Hardening
- **Network Security Config:** `app/src/main/res/xml/network_security_config.xml` forbids cleartext HTTP traffic (`cleartextTrafficPermitted="false"`), referenced from `AndroidManifest.xml`.
- **App Check (Play Integrity):** wired in `FirebaseSocialBackend` (`DebugAppCheckProviderFactory` in debug, `PlayIntegrityAppCheckProviderFactory` in release).
  - **IMPORTANT:** Keep App Check in **Monitor mode** while sharing sideloaded APKs outside Google Play (Play Integrity rejects sideloaded builds).
  - **Enable enforcement:** Only after shipping via Google Play with Play App Signing SHA-256 registered in Firebase Console -> App Check -> Firestore -> Enforce.
  - **Rollback:** If legitimate Play users hit `PERMISSION_DENIED` / App Check failures, switch Firestore enforcement back to **Unenforced (Monitor)** in Firebase Console immediately (takes effect without an app update).
- **Signing key hygiene:** Use ONE keystore for all shared APKs and never commit keystores or `google-services.json` credentials into public git. Register both debug and release/upload SHA-1 & SHA-256 (plus Play App Signing key after first upload) in Firebase and Play Games.

### L3 — Run Record & SHA-256 Hash Chain
Implemented as pure Kotlin modules outside the engine loop (`READY`/`PAUSED stepFrame(0.0, trackFps=false)` untouched):
- `RunRecorder` (`app/src/main/java/com/example/twin/domain/anticheat/RunRecorder.kt`):
  - Captures `seed`, `rulesVersion`, 30 Hz quantized 8-bit target input trace (capped at `10 KB`), and pass tick indices (capped at `1_200`).
  - Chains SHA-256 hashes over header, 64-byte trace chunks, and pass ticks into a 64-char hex `runHash`.
  - `RunRecordRingBuffer` keeps only the last 3 records and clears them on account deletion.
- `scripts/replay_check.js` reproduces the exact SHA-256 hash chain in Node.js for offline verification.

### L4 — Statistical Flags & Owner Moderation
- `ScorePlausibility.analyze()` flags suspicious runs:
  - `IMPLAUSIBLE_SCORE` (`!in 0..1000`)
  - `IMPLAUSIBLE_DURATION` (`< 300 ms/point` or `> 4 h`)
  - `HIGH_PERFECT_RATIO` (`>= 98%` perfects over `>= 100` passes)
  - `FAST_PASS_RATE` (`>= 2.8` passes/sec over `> 120 s`)
  - `LOW_INPUT_JITTER` (variance `< 0.0005` over `>= 100` passes)
  - `NO_NEAR_MISS_HIGH_SCORE` (`0` near misses over `>= 200` passes)
- Flagged bests remain saved locally (`"Score pending check"`) until 24 hours elapse or an unflagged confirming run reaches `>= 80%` of the flagged score.
- Hidden accounts (`users/{uid}.hidden == true`) are excluded from World Board, Friends, Squads (non-self), and player name search.
- Owner moderation script:
  ```bash
  node scripts/review_reports.js                      # list reports
  node scripts/review_reports.js --hide <uid>         # dry-run
  node scripts/review_reports.js --hide <uid> --apply # hide account via Admin SDK
  ```

### L5 — Optional Server-Side Physics Replay (Future / Blaze Plan)
Full authoritative anti-cheat requires re-simulating `RunRecord` (`seed`, `rulesVersion`, quantized trace) on a trusted server (Cloud Functions / Cloud Run) matching Kotlin `Engine.kt`. That requires the Firebase Blaze plan and ongoing maintenance of a second engine port, so it is **not enabled** today. `scripts/replay_check.js` provides the hash-chain & bounds foundation if L5 is added later.

## Release Hardening Checklist
- [ ] `debuggable = false` in release build (enforced by Gradle buildType).
- [ ] No sensitive tokens or keys in source code or logs.
- [ ] `network_security_config.xml` forbids cleartext traffic.
- [ ] Only strictly required permissions (`INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `AD_ID`, `POST_NOTIFICATIONS`) — no contacts or location.
- [ ] `TwinFirebaseMessagingService` and non-launcher services have `android:exported="false"`.
- [ ] `R8` / minification verified on release build before Play upload.
- [ ] App Check kept in Monitor mode for sideloaded APKs; Play Integrity enforced only for Play-distributed builds.
