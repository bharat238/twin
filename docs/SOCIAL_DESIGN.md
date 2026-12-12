# Twin Social & Competition Design (`Twin v5`)

## Overview
Twin combines a trusted worldwide Play Games leaderboard (**World** tab) with lightweight social competition built specifically for friends and classmates:

- **Profiles:** Optional player profile (nickname + unlocked orb avatar + short `TW-XXXXXX` code) created only when the player opens Compete or wants social features. Never forced at launch.
- **Friends:** Add friends by 6-character code or share link, view **This week** and **All time** standings against friends, and challenge friends directly.
- **Squads (Primary Group Feature):** Shared rooms identified by a short 4-character code (e.g., `TW-K7Q2`) for classrooms, clubs, or friend circles. One leaderboard shows the whole group with one bounded Firestore read.
- **Beat-My-Score Challenges:** Send any run (`score >= 10`) as a 48-hour, 3-attempt head-to-head challenge (`TW-CH-XXXX`) with an in-board dashed target line and `"BEATEN!"` callout.
- **Local Reminders:** Battery-friendly daily `WorkManager` checks on cached data nudge players only when relevant, respecting quiet hours (`22:00–08:00`), daily caps, and opt-in permission rules.

---

## Architecture & Key Decisions

### K1. Why Squads Are Primary
For classmates and groups, 1-to-1 friending scales poorly (`N * (N - 1) / 2` pairs). A **Squad** is a single room with a 4-character share code: anyone with the code joins and appears on one shared leaderboard (`squads/{squadId}/members/{uid}`). Reading the top 50 leaderboard takes **1 query**, keeping reads low and latency fast.

### K2. Cost-Control Caps (`SocialConfig`)
All social limits are centralized in `com.example.twin.domain.social.SocialConfig`:
- **Friends soft cap:** `300` (`FRIENDS_MAX`)
- **Members per Squad:** `500` (`SQUAD_MAX`)
- **Squads per player:** `5` (`SQUADS_PER_USER_MAX`)
- **Top rows fetched per Squad view:** `50` (`SQUAD_TOP_LIMIT`)
- **Friends `whereIn` batch size:** `10` (`FIRESTORE_IN_CHUNK_SIZE`)
- **Friends cache TTL:** `60s` (`FRIENDS_CACHE_TTL_MS`) in memory + persisted DataStore cache for offline viewing (`"Updated Xm ago"`).
- **No continuous real-time list listeners:** Friend and Squad lists use one-shot reads + pull-to-refresh.

### K3. Honest Backend Cost (Spark vs Blaze)
- **Phases P1–P6 run 100% on the Firebase Spark (free) tier:** Anonymous Authentication + Cloud Firestore + Firebase App Check (Play Integrity in release, Debug provider in debug). Free daily Spark quotas (~50,000 reads, ~20,000 writes) comfortably serve classroom/friend-group scale.
- **No server required for reminders:** Phases P1–P6 schedule local notifications via Android `WorkManager` from cached DataStore/Firestore reads.
- **Optional Phase P7 (Real-time push notifications):** Instant `"Rahul just beat your 87"` push alerts require Cloud Functions + FCM, which requires upgrading the Firebase project to the **Blaze** (pay-as-you-go) plan with a billing budget alert.

### K4. Cheating Mitigations & Honest Limits
Any score submitted from a mobile client can theoretically be forged by a determined attacker on a rooted/modified device. Twin applies layered mitigations:
1. **Firestore Security Rules (`firestore.rules`):**
   - Only `request.auth.uid == uid` can write `users/{uid}` and its own `squads/*/members/{uid}` docs.
   - `best` may only increase (`>= resource.data.best`) and is capped at `<= 400` (`SocialConfig.MAX_PLAUSIBLE_SCORE`).
   - `weekBest` may only increase within the same `weekId` (`YYYY-Www` in `Asia/Kolkata`), or reset when `weekId` advances.
   - Challenge attempts cannot exceed `3` entries and each score is capped at `400`.
2. **Client-Side Plausibility (`ScorePlausibility`):** Rejects impossible score-to-duration ratios before submission (including queued offline scores on flush).
3. **Firebase App Check:** Enforces Play Integrity attestation in release builds.
4. **Rate Limiting & Moderation:** 5-second write cooldown, `Block` + `Report` actions (`reports/` create-only collection), and local profanity/spam nickname filtering (`assets/blocked_words.txt`).
5. **Trusted Global Board:** Google Play Games Services remains the **World** leaderboard (`Worlds` tab).

### K5. Sharing & Deep Links Without a Paid Domain
- Because Firebase Dynamic Links is shut down, invite share sheets use the Play Store listing URL with an install referrer parameter:
  `https://play.google.com/store/apps/details?id=<APPLICATION_ID>&referrer=twin_<CODE>`
- On fresh install, `com.android.installreferrer` reads the referrer once on first launch and surfaces the pending invite once the player creates a profile.
- For already-installed users, Twin handles custom scheme links (`twin://join/<CODE>`) via `MainActivity.onNewIntent`, and optionally supports verified `https://<TWIN_LINK_HOST>/join/<CODE>` App Links when `TWIN_LINK_HOST` is configured in `gradle.properties`.

### K6. Privacy, Age Rating (13+), and Backup Safety
- **Data stored per social player:** Random anonymous Firebase `uid`, nickname (`3–16` chars), selected orb skin ID, scores/timestamps, friend/squad memberships, and optional FCM token (only if P7 is enabled later).
- **Never collected:** Email, real phone number, contacts list, GPS/precise location, or country flags.
- **Backup Isolation (`B3`):** Social identity lives in `datastore/twin_social.preferences_pb`, explicitly excluded from Android Auto Backup (`backup_rules.xml`) and device-to-device transfer (`data_extraction_rules.xml`), so restoring onto another device never leaves a stale anonymous `uid`.
- **Deletion:** In-app **Delete my profile** removes the player's `users/{uid}` doc, friend links, `friendCodes/{code}`, and `squads/*/members/{uid}` entries, and clears `twin_social` DataStore.

---

## Firestore Schema & Security Rules Summary
Root rules live in `firestore.rules`:
- `users/{uid}` — authenticated read; owner write (`uid == auth.uid`), `name` 3–16 chars, `best <= 400`, monotonic `best`, `weekBest` monotonic per `weekId`.
- `friendCodes/{code}` — authenticated read; create-only when `request.resource.data.uid == auth.uid`; owner delete on profile deletion.
- `users/{uid}/friends/{friendUid}` & `invites/{inviteId}` — supports mutual friend linking and clean removal/deletion.
- `squads/{squadId}`, `squadCodes/{code}`, `squads/{squadId}/members/{uid}` — squad metadata (name 3–24 chars, owner controls), create-only squad codes, owner-only writes to `members/{uid}`, member count bounded to `<= 500`.
- `challenges/{challengeId}` & `challengeCodes/{code}` — 48h TTL, `targetScore <= 400`, participant-only attempt updates (`<= 3` attempts, each `<= 400`).
- `reports/{reportId}` — authenticated create-only (`reporterUid == auth.uid`).
