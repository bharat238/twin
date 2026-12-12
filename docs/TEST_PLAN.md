# Twin Real-Device & Two-Phone QA Test Plan (`P6`)

> Unit and Robolectric tests verify all offline business logic, state persistence, Room migrations (`2->3` and `3->4`), WorkManager reminder selection, and Compose layout sizing under `Fake*` backends. Because the AI Studio sandbox has no Android phone or Play Services/Firebase network runtime, complete the physical checks below on **two real Android phones** via **Google Play Internal Testing** before public launch.

---

## Phone Setup
- **Phone A**: Android 13+ (tests runtime `POST_NOTIFICATIONS` permission), signed into Tester Account A.
- **Phone B**: Android 12 or another Android 13+ device, signed into Tester Account B.
- **Optional Device C**: Tablet (`>= 840dp`) or foldable to confirm `TwinTokens.MaxContentWidth` centering & 1.3x font scale readability.

---

## 1. Core Gameplay, Ads, Billing & Play Games (Verified Only on Real Phones)
1. **Live Display & Refresh Rate**: Play 1 full run on a 90Hz/120Hz phone; verify smooth 120 Hz orb tracking and clean slow-mo death transition.
2. **UMP Consent & AdMob Fill**: First install in an EEA/test-UMP geography -> verify consent dialog appears on Splash; **Settings -> Privacy settings** opens privacy options. Play 3+ runs -> confirm interstitial only fires after 2+ completed runs, >= 40s apart, never on launch or social screens; verify rewarded **Continue** resumes on reward earn.
3. **Play Billing (`ad_free_monthly` / `ad_free_lifetime`)**: Test purchase, pending payment, restart restore, offline grace mode (airplane mode), monthly -> lifetime upgrade, and refund revocation via License Testing.
4. **Play Games World Ranking (`B6`)**: Play runs on both Phone A and Phone B with different scores; verify **Compete -> World** shows distinct ranks, and inspect whether `Top X%` renders cleanly or falls back gracefully to `World #N` if `numScores` is unknown.

---

## 2. Two-Phone Social Flows (`P1–P4`)

### Profile Creation & Deletion (`P1`)
- [ ] Cold launch Twin on Phone A -> confirm **no forced login prompt** at launch.
- [ ] Tap avatar circle on Menu top bar -> verify Profile opens; test nickname validation (`"ab"`, profanity from `blocked_words.txt`, `"aaaa"` rejected; `"Rahul"` accepted) and orb picker.
- [ ] Tap **Copy Code** & **Share Invite** -> verify `TW-XXXXXX` code and Play Store referrer URL are copied/shared.
- [ ] Verify new solo personal best updates **Player Profile -> Best** even offline, then syncs when reconnected.
- [ ] Verify **Delete My Profile** 2-step confirmation removes Phone A's profile from Phone B's friends/squads while keeping Phone A's local skins and best score.

### Friends by Code & Link (`P2`)
- [ ] On Phone B, enter Phone A's `TW-XXXXXX` code (with/without `TW-`, lowercase/spaces) -> confirm inline card `"Add Rahul (Best X)?"` appears -> tap **Add Friend**.
- [ ] Verify mutual visibility: Phone A and Phone B both appear in **Compete -> Friends** with accurate rank, delta (`+N ahead` / `-N behind`), and `This week | All time` sorting.
- [ ] Tap friend overflow (`MoreVert`) on Phone B -> test **Report** (`Suspicious score` / `Offensive nickname`), **Remove Friend**, and **Block Player** (confirm blocked user cannot be re-added).

### Deferred Install Referrer (`P2` / `P3` / `P4`)
- [ ] Generate a friend share link on Phone A. On Phone B, uninstall Twin, open the share URL (or simulate referrer `twin_TW-XXXXXX`), install from Play Store / Internal Testing -> first launch opens Friend confirmation once profile is ready.
- [ ] While Twin is **already installed** on Phone B, tap `twin://join/TW-XXXXXX` (or `https://` App Link if configured) -> opens directly into Compete/Challenge flow.

### Squads (`P3`)
- [ ] Create a Squad on Phone A -> copy `TW-XXXX` code -> join from Phone B and a 3rd account (`Tester C`).
- [ ] Open Squad Detail: verify weekly countdown (`Resets in Xd Yh`), `This week | All time` toggle, `"You need +N to reach #K"`, and `#1`..`#3` badges.
- [ ] Owner flow: Phone A renames the squad and removes `Tester C`; Phone B taps **Leave Squad** cleanly.

### Challenges & Rival Slayer (`P4`)
- [ ] Play a run >= 10 on Phone A -> tap **Challenge a Friend** on Game Over -> share `TW-CH-XXXX` link to Phone B.
- [ ] Phone B opens link -> **Challenge** screen shows challenger orb, `"Beat N"`, countdown, `"3 of 3 attempts left"`, and `"Also add <Name> as a friend"` checkbox -> tap **Play**.
- [ ] During gameplay on Phone B: confirm HUD shows `"BEAT <NAME> N"` chip and board shows dashed target line until score > target, then flashes `"BEATEN!"` once.
- [ ] Intentionally fail twice (< target), confirm Game Over shows `"X short — try again (2 left)"` & **Try Challenge Again**; beat target on 3rd try -> confirm `"YOU WIN"` banner and **Rematch** button.
- [ ] Win 5 distinct challenges -> confirm **Rival Slayer** unlocks cleanly on Game Over and is equippable in **Skins** without coins.

---

## 3. Notifications & Offline Sync (`P5–P6`)
- [ ] Confirm `POST_NOTIFICATIONS` is **NOT** requested until after the user creates a profile and completes a social action (`addFriend`, `joinSquad`, or `acceptChallenge`) -> pre-permission explainer dialog appears.
- [ ] On Android 13+, tap **Not Now** / Deny -> confirm app never loops the permission dialog; go to **Settings -> Notifications** -> confirm `"Open Settings"` button launches Android App Notification Settings cleanly.
- [ ] Offline score + reconnect: score a new Best in Airplane Mode, close app, turn Wi-Fi back on, reopen Twin -> verify queued best syncs automatically to Firestore & Squad/Friends boards.
- [ ] Check Dark Theme and `1.3x` System Font Scale on Menu, Compete, Squad Detail, Challenge, Profile, and Settings -> confirm zero text clipping or overlapping.
