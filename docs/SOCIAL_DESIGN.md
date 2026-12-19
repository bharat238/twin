# Twin Social & Competition Design (`Twin v10`)

## Overview
Twin combines a trusted worldwide Play Games leaderboard (**World** tab) with lightweight, consent-based social competition built specifically for friends and classmates:

- **Profiles & Optional Google Backup (`M2`):** Optional player profile (nickname + unlocked orb avatar + country flag + short `TW-XXXXXX` code) created only when the player wants social features. Supports anonymous sign-in as well as optional **Sign in with Google** via Jetpack Credential Manager to preserve profile, friends, squads, and challenges across reinstalls. Solo **Play** is never blocked.
- **Nickname Search & Discovery (`M1`):** Prefix search on `nameLower` (`>= 3` chars) gated by per-user `discoverable` opt-in (`"Allow players to find me by nickname"`), showing `#XXXX` friend-code suffix and country flag to prevent ambiguity, with `NAME_SEARCH` friend request source.
- **Consent-Based Friends (`P2` / `M1`):** Send a friend request by `TW-XXXXXX` code, nickname search, challenge completion, or squad player sheet; friendship forms only after the recipient explicitly taps **Accept**.
- **Home Challenge Card & Targeted Friend Challenges (`v9`):** Challenge-a-Friend card right below the Home tiles reuses an active same-score open challenge or creates one (capped at 5 new challenges/hour), while Friends rows / View player sheets support direct targeted challenges (`toUid = friendUid`) with 5-second undo and an Incoming Challenges inbox.
- **Squads (Primary Group Feature):** Shared rooms identified by a short 4-character code (e.g., `TW-K7Q2`) for classrooms, clubs, or friend circles. One leaderboard shows the whole group with one bounded Firestore read (`limit <= 50`). Squad memberships (`squadIds`, max 5) mirror onto `users/{uid}` for reinstall restore.
- **Beat-My-Score Challenges:** Send any run (`score >= 10`) as a 48-hour, 3-attempt head-to-head challenge (`TW-CH-XXXX`) with an in-board dashed target line and `"BEATEN!"` callout.
- **Local Reminders (`P5`):** Battery-friendly daily `WorkManager` checks on cached data nudge players only when relevant, respecting device-local time for both quiet hours (`22:00–08:00`) and daily caps, plus opt-in notification permission rules.

---

## The Bridge (How Players Connect)

Two phones **never** talk directly to each other. Both talk to **one** Cloud Firestore database inside the same Firebase project:

- Each player has a Firebase Auth `uid`. Document `users/{uid}` stores `name`, `nameLower`, `discoverable`, `orb` (`avatarOrb`), `country`, `best`, `weekBest`, `bestDurationMs`, `bestAtMs`, `friendCode`, and `squadIds` (`<= 5`).
- When Player A finishes a run, the app writes `users/A.best` (and `weekBest`). When Player B opens **Friends**, the app reads `users/A` and `users/B` in bounded chunks (`<= 10`) and sorts them. That write/read path **is** the bridge.
- A friend request is `friendRequests/{A_B}`. B accepts by updating `status = "ACCEPTED"` and writing `users/B/friends/A`; A writes `users/A/friends/B` on next load (each user writes only their own `friends/` edge).
- A challenge is `challenges/{id}` with `fromUid`, `toUid`, `targetScore`, and an `attempts` subcollection.
- The world board (`M4`) is a bounded query over discoverable `users` (`limit <= 50`) ordered by `best` (All-Time) or `weekBest` (This Week), optionally filtered by `country`, with secondary tie-breaking (`bestDurationMs`, `bestAtMs`, `name`) applied client-side.
- Without `app/google-services.json`, debug builds fall back to a phone-local `FakeSocialBackend` (non-debug builds use `UnavailableSocialBackend`) so nothing crosses phones.

---

## Google Sign-In, Linking, Reinstall Restore & Account Lifecycle (`M2`)

- **Credential Manager:** `CredentialManagerGoogleIdTokenProvider` (`GoogleAuthHelper.kt`) uses a single `GetSignInWithGoogleOption` configured with `R.string.default_web_client_id`. If `app/google-services.json` is absent, `build.gradle.kts` provides an empty fallback string and the UI surfaces a clean readable configuration error without crashing or blocking Play.
- **Linking Anonymous -> Google (`linkWithCredential`):** Linking preserves the existing Firebase `uid` and keeps the local `users/{uid}`, friends, squads, and friend code intact (`GoogleSignInResult.LinkedExistingProfile` / `NeedsNewProfile`).
- **Collision Protection (`FirebaseAuthUserCollisionException`):** If an anonymous player links a Google account that already owns an existing Twin profile, Twin returns `CollisionNeedsSwitch` and prompts an explicit **"Switch Profile?"** confirmation dialog before clearing local state and signing into the existing Google-backed UID. Accounts are **never** merged silently.
- **Cross-Reinstall Restore:** Signing into an existing Google-backed profile on a fresh install hydrates `SocialIdentityStore` from `users/{uid}` (nickname, orb, country, discoverable, friend code, scores, `squadIds`), `users/{uid}/friends`, and `users/{uid}/blocked`, then refreshes friend requests, friend standings, squads, and challenges. Coins and unlocked orb skins remain device-local (`"Coins and orbs stay on this phone."`).
- **Sign Out vs. Permanent Delete:**
  - `signOutSocial` clears Credential Manager state (`clearCredentialState` inside `NonCancellable`), signs out Firebase Auth, and wipes local `SocialIdentityStore` identity/caches while keeping all Firestore cloud documents intact for later restore.
  - `deleteProfile` wipes `users/{uid}`, `friendCodes/{code}`, owned `friends` & `blocked` subcollections, outgoing `friendRequests`, and squad memberships, then deletes the Firebase Auth user. If Firebase raises `FirebaseAuthRecentLoginRequiredException`, `SocialBackend` returns `SocialErrorReason.REAUTH_REQUIRED` and the Profile screen prompts **"Confirm With Google"** -> `reauthenticateWithGoogleAndDelete(idToken)`.

---

## Consent-Based Friend Request Flow (`P2` — No Cross-User Writes)

Nobody ever writes into another user's `users/{uid}/friends/` or `blocked/` subcollection:

```
Player A (Sender)                    Firestore                         Player B (Recipient)
-----------------                    ---------                         --------------------
1. Sends request (Code / Search / Challenge / Sheet)
   -------- create (status=PENDING) --> friendRequests/{A_B}
                                        (also checks blocks & 24h decline cooldown)

2. App load / WorkManager / Pull     <-- pending query ----------------- 3. Opens Home badge or
                                         toUid == B & PENDING              Compete > Friends > Requests
                                                                           Taps Accept:
                                        friendRequests/{A_B} <-- update ---  a) sets status = ACCEPTED
                                        users/B/friends/A    <-- create ---  b) writes OWN edge only

4. Next load / Pull / 24h Worker
   <-- query fromUid == A & ACCEPTED -- friendRequests/{A_B}
   writes OWN edge users/A/friends/B
   (enforces FRIENDS_MAX cap = 300)
   -------- delete request -----------> friendRequests/{A_B}
```

- **Crossing Requests:** If `B -> A` is already `PENDING` when `A` sends to `B`, `A` automatically accepts `B`'s request cleanly under owner-only edge rules.
- **Decline & Cooldown:** Declining sets `status = DECLINED` (24-hour client cooldown before re-requesting; sender is not notified who declined).
- **Block:** Blocking writes owner-only `users/{me}/blocked/{them}`, removes any `me -> them` edge, deletes pending requests involving `them`, and syncs remote blocks across devices on session restore.

---

## Architecture & Key Decisions

### K1. Why Squads Are Primary
For classmates and groups, 1-to-1 friending scales poorly (`N * (N - 1) / 2` pairs). A **Squad** is a single room with a 4-character share code: anyone with the code joins and appears on one shared leaderboard (`squads/{squadId}/members/{uid}`). Reading the top 50 leaderboard takes **1 bounded query** (`.limit(50)`).

### K2. Cost-Control Caps (`SocialConfig`)
All social limits are centralized in `com.example.twin.domain.social.SocialConfig`:
- **Friends soft cap:** `300` (`FRIENDS_MAX`, enforced on both receiver accept and sender finalize)
- **Members per Squad:** `500` (`SQUAD_MAX`)
- **Squads per player:** `5` (`SQUADS_PER_USER_MAX`)
- **Top rows fetched per Squad view:** `50` (`SQUAD_TOP_LIMIT`)
- **Friends `whereIn` batch size:** `10` (`FIRESTORE_IN_CHUNK_SIZE`, with explicit `.limit(10)`)
- **Name prefix search cap & rate limit:** `limit <= 10` (`NAME_SEARCH_LIMIT`), `>= 3` chars, max 10 searches/min
- **World Board cap & cache TTL:** `limit <= 50` (`WORLD_BOARD_LIMIT`), `WORLD_CACHE_TTL_MS = 60_000` (one-shot reads + pull-to-refresh)
- **Challenge creation rate limit:** `5` new challenges per hour (`CHALLENGE_CREATE_RATE_LIMIT_PER_HOUR`, same-score open challenges are reused without consuming quota)
- **No continuous real-time list listeners:** Friend requests, friend standings, and squads use one-shot reads + pull-to-refresh.

### K3. Honest Backend Cost & Release Safety (`Spark` + `BF6`)
- **Firebase Spark (free tier):** Anonymous + Google Sign-In Authentication + Cloud Firestore + Firebase App Check (Play Integrity in release, Debug provider in debug).
- **Release Fail-Safe:** `:app:checkReleaseIds` fails the release build if `app/google-services.json` is missing (unless `-PallowTestIds=true`). If Firebase social is unavailable in a release build, Twin exposes `UnavailableSocialBackend` (`"Online features unavailable"`) rather than shipping `FakeSocialBackend`.

### K4. Cheating Mitigations, Data Visibility & Known Limits
- **Public Profile Fields (Visible to Signed-In Players):** Nickname (`3–16` chars), `orb` avatar ID, selected `country` code, `friendCode`, all-time `best` (`bestDurationMs`), and weekly `weekBest` (`YYYY-Www` in `Asia/Kolkata`, labeled `(IST)` in UI). Summarized in-app via the Profile **Other players see** card and **View player** modal sheet (`PlayerDetailBottomSheet`).
- **Owner-Only Private Data:** `users/{uid}/friends/{friendUid}` and `users/{uid}/blocked/{blockedUid}` are readable and writable **only** by `uid`. Google email, legal name, and profile photos are never read or stored in Twin app code or Firestore.
- **Known Limit — Client-Submitted Scores:** Game physics run offline-first on the device, so scores uploaded to Firestore come from the client (`validScore` bounds `0..1000` matching `Config.SCORE_CAP` / `SocialConfig.MAX_PLAUSIBLE_SCORE`, monotonic `best` with `bestDurationMs` tie-break, `weekBest` monotonic per `weekId`, client `ScorePlausibility` requiring `>= 300 ms/point` and `<= 4 h`). A determined attacker with a compromised/rooted binary can forge plausible scores up to `1000`. Google Play Games Services remains the primary trusted global **World** leaderboard (`World` tab), supplemented by in-app **Report** + **Block** + App Check Play Integrity.

---

## Firestore Schema & Security Rules Summary (`P1`..`M5`)
Root rules live in `firestore.rules` (covered by `@firebase/rules-unit-testing` in `rules-tests/`):
- `users/{uid}` — `allow get: if signedIn()`; `allow list: if signedIn() && request.query.limit <= 50 && resource.data.discoverable == true`; owner write with monotonic `best`/`weekBest` (`0..1000`), `bestDurationMs` tie-break (`score desc, bestDurationMs asc, bestAtMs asc`), valid nickname, `nameLower` matching lowercased `name`, `discoverable` boolean, 2-letter uppercase `country`, optional `squadIds` list (`<= 5`), and immutable `friendCode` / `createdAtMs` on update.
- `users/{uid}/friends/{friendUid}` — strictly owner-only (`isOwner(uid)`) for `read, create, delete`; `update: if false`.
- `users/{uid}/blocked/{blockedUid}` — strictly owner-only (`isOwner(uid)`).
- `users/{uid}/private/{docId}` — strictly owner-only (`isOwner(uid)`); for `fcm`, enforces `token` (`<= 512`), `tzOffsetMinutes` (`-840..840`), preference booleans, and `updatedAtMs` int (deleted on sign-out/profile delete; optional Cloud Functions push triggers live in `functions/` and require Blaze).
- `friendRequests/{reqId}` (`{fromUid}_{toUid}`) — `get`/`delete` limited to `fromUid` or `toUid`; `list` requires `limit <= 50`; `create` forces `status == "PENDING"`, `fromUid == auth.uid`, non-self, strict key allowlist; `update` allowed only for `toUid` changing only `status` to `"ACCEPTED"` or `"DECLINED"`.
- `friendCodes/{code}` — `get` only (`list: false`), `create` verified against the caller's `users/{uid}.friendCode`, `update` false, owner `delete` on profile deletion.
- `squads/{squadId}` — `get` only; `update` restricted to owner renaming (`name`) OR `memberCount` moving by exact `±1` (`<= 500`) verified against `getAfter`/`get` of `members/{auth.uid}`.
- `squads/{squadId}/members/{uid}` — `get` signed-in, `list` requires `limit <= 50`, owner writes (or squad owner removal).
- `squadCodes/{code}` — `get` only (`list: false`), `create`/`delete` verified against `squads/{squadId}.ownerUid == auth.uid`.
- `challenges/{id}` & `challenges/{id}/attempts/{uid}_{n}` — `get` signed-in, `list` limited to 20 where `fromUid == auth.uid || toUid == auth.uid`; challenge `create` enforces `targetScore in 10..1000`, `createdAtMs` within 10 minutes of `request.time`, `expiresAtMs == createdAtMs + 48h`, no `toName`/`toOrb` on create, and either `toUid == null` (open) OR mutual-friend targeted (`toUid != auth.uid && exists(users/{toUid}/friends/{auth.uid})`); `update` allows unclaimed `toUid == null` claim OR targeted receiver metadata/status update (`ACCEPTED`/`DONE`) before expiry; `attempts/{uid}_{n}` (`n in 1..3`) is create-only per participant (`score in 0..1000`).
- `challengeCodes/{code}` — `get` only, `create`/`delete` limited to challenge owner (`fromUid == auth.uid`).
- `reports/{reportId}` — authenticated create-only (`reporterUid == auth.uid`).

### K5. Deferred to Later Phases
- **Server-Side Daily Challenge Counter Doc:** Targeted challenge creation currently relies on the client-side 5/hour rate limit in `SocialIdentityStore`. Server-enforced counters and anti-cheat functions belong to later phases.
