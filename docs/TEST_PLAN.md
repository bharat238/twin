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

### Consent-Based Friends & Blocks (`P2`)
- [ ] On Phone B, enter Phone A's `TW-XXXXXX` code (in **Compete -> Friends**; bare 4-char squad code should NOT resolve via generic invite parser) -> confirm card `"Add Rahul (Best X)?"` appears -> tap **Send friend request** -> sees `"Request sent. You will be friends when Rahul accepts."`
- [ ] Phone A sees COMPETE tile badge and **Home** Challenge card subtitle updating to friend request alert -> opens **Compete -> Friends -> Requests (1)** -> taps **Accept**.
- [ ] Phone A pulls to refresh / opens Home -> Phone A finalizes own friend edge and both Phone A and Phone B appear in **Compete -> Friends** with accurate rank, delta (`+N ahead` / `-N behind`), and `This week | All time` sorting.
- [ ] Phone B taps overflow (`MoreVert`) -> tests **Report**, **Remove Friend**, and **Block Player** -> confirm A is removed and cannot re-request; reinstall/clear cache on Phone B with same Firebase uid (or check Firestore `users/{B}/blocked/{A}`) and confirm block state restores cleanly.

### Twin v7 End-to-End Two-Phone Checklist (`P3` / `P4`)
- [ ] **A** creates profile, scores `>= 15`, taps **CHALLENGE A FRIEND / SEND** on Home -> Android `ACTION_SEND` chooser opens -> sends link via WhatsApp/Messages (tap SEND a second time at same score `15` -> same code is reused).
- [ ] **B** installs or opens Twin from link (or enters code), sees Challenge screen with `"Also send <A> a friend request"` checked -> taps **Play** and plays 3 attempts.
- [ ] Tap a deep link on **B** **while actively playing a run** -> confirm run is **NOT** interrupted mid-flight; Game Over shows `"Invite waiting"` chip and returning to Menu consumes the invite cleanly.
- [ ] **A** opens Compete -> sees accepted challenge result and friend request (`"via challenge"`) -> taps **Accept** -> both leaderboards list each other.
- [ ] **B** blocks **A**; **A** runs **Delete My Profile** (both confirm steps) -> **B** leaderboard prunes deleted profile; **B**'s blocks remain synced remotely.
- [ ] Turn on Airplane Mode -> tap Home Challenge card **Offline. Try again** or **SEND** -> confirm Snackbar with **Retry** (zero fake data).

### Deferred Install Referrer & Deep Links (`P2` / `P3` / `P4`)
- [ ] Generate a friend or challenge share link on Phone A. On Phone B, uninstall Twin, open the share URL (`twin_CH-XXXX` / `twin_TW-XXXXXX`), install from Play Store / Internal Testing -> first launch opens Challenge/Friend confirmation **once**, never twice.
- [ ] While Twin is **already installed** on Phone B, tap `twin://join/TW-CH-XXXX` (or `https://` App Link if configured) -> opens directly into Compete/Challenge flow when not mid-run.

### Squads (`P3`)
- [ ] Create a Squad on Phone A -> copy `TW-XXXX` code -> join from Phone B and a 3rd account (`Tester C`).
- [ ] Open Squad Detail: verify weekly countdown (`Resets in Xd Yh (IST)`), `This week | All time` toggle, `"You need +N to reach #K"`, and `#1`..`#3` badges.
- [ ] Owner flow: Phone A renames the squad and removes `Tester C`; Phone B taps **Leave Squad** cleanly.

### Challenges & Rival Slayer (`P4`)
- [ ] Play a run `>= 10` on Phone A -> tap **Challenge a Friend** on Game Over or Home **SEND** -> share `TW-CH-XXXX` link to Phone B.
- [ ] Phone B opens link -> **Challenge** screen shows challenger orb, `"Beat N"`, countdown, `"3 of 3 attempts left"`, and `"Also send <Name> a friend request"` checkbox -> tap **Play**.
- [ ] During gameplay on Phone B: confirm HUD shows `"BEAT <NAME> N"` chip and board shows dashed target line until score > target, then flashes `"BEATEN!"` once.
- [ ] Intentionally fail twice (< target), confirm Game Over shows `"%1$d short, 2 tries left"` & **Try Challenge Again**; beat target on 3rd try -> confirm `"YOU WIN"` banner and targeted **Rematch** button.
- [ ] **Targeted Friend Challenge & Inbox (`v9`):** With Phone A and Phone B already mutual friends (`score >= 10` on A), open **Compete -> Friends** (or long-press / tap **Choose a friend** on Home Challenge card) on Phone A -> tap **Challenge** next to Phone B -> confirm `"Challenge sent to <B>"` banner appears with **Undo** and **Also share a link** -> test Undo removes it; send again and resume Phone B -> confirm Menu COMPETE tile badge & Challenge card update, open **Compete -> Friends -> Challenges -> Incoming**, tap **Play**, and verify both phones move the card to **Finished** once complete.
- [ ] Win 5 distinct challenges -> confirm **Rival Slayer** unlocks cleanly on Game Over and is equippable in **Skins** without coins.

---

## 3. Notifications & Offline Sync (`P5–P6`)
- [ ] Confirm `POST_NOTIFICATIONS` is **NOT** requested until after the user creates a profile and completes a social action (`sendFriendRequest`, `joinSquad`, or `acceptChallenge`) -> pre-permission explainer dialog appears.
- [ ] On Android 13+, tap **Not Now** / Deny -> confirm app never loops the permission dialog; go to **Settings -> Notifications** -> confirm `"Open Settings"` button launches Android App Notification Settings cleanly.
- [ ] Offline score + reconnect: score a new Best in Airplane Mode, close app, turn Wi-Fi back on, reopen Twin -> verify queued best syncs automatically to Firestore & Squad/Friends boards.
- [ ] Check Dark Theme and `1.3x` System Font Scale on Menu, Compete, Squad Detail, Challenge, Profile, and Settings -> confirm `PLAY` remains near vertical center and zero text clipping or overlapping occurs.

---

## 4. Twin v11 (`F1–F6`) Real-Firebase & Device Verification Checklist
- [ ] **X1 / Backend Connect**: Place real `app/google-services.json` and `.firebaserc`, replace `gradle.properties` placeholders (`TWIN_APPLICATION_ID`, `TWIN_ADMOB_APP_ID`, `TWIN_GAME_SERVICES_PROJECT_ID`, `TWIN_LEADERBOARD_ID`), and confirm the debug **LOCAL TEST MODE** banner disappears once real Firebase connects.
- [ ] **F1 / Friend Board**: With Phone A and Phone B mutual friends, set Phone B's **Let people find me by name** OFF (`discoverable = false`) -> confirm Phone B still appears on Phone A's Friends leaderboard (fetched via individual `get()` calls, no `PERMISSION_DENIED`).
- [ ] **F2 / Anti-Cheat & `private/pushRate`**: After deploying `firestore.rules`, run `cd rules-tests && npm install && npm run test:all` against the Firestore Emulator -> verify `dur == 0` for `best > 0` fails, `bestServerAt` rate checks hold, `runHash` is required above `150`, and client writes to `users/{uid}/private/pushRate` are denied.
- [ ] **F3 / World Rank & Visibility**: After deploying `firestore.rules` and `firestore.indexes.json` (wait for all `users` + `worldScores` composite indexes to report `Enabled`), verify toggling **Let people find me by name** OFF keeps the player on World Board while hiding from name search; toggling **Show me on World Board** OFF hides from World Board while keeping name search active; and confirm truthful `count()` rank (`#N of Total`) renders outside the Top 50.
- [ ] **F4 / Orange Button Contrast**: On a real device in both Light and Dark themes, visually confirm primary orange buttons (`#FF5A2E` Light / `#FF7A52` Dark) and equipped/unlocked orange chips show crisp white text with no legibility issues.
- [ ] **F5 / Adaptive & Monochrome Icon**: On Android 12/13+ launchers, check circle, squircle, and teardrop icon masks plus themed monochrome mode -> verify the `TWIN` logo stays uncropped inside the safe zone.
- [ ] **X8 / Credential Manager & FCM (Unverified on Device)**: Confirm Google Sign-In via `CredentialManagerGoogleIdTokenProvider` links/switches accounts with real release/debug SHA-1/SHA-256 registered, and verify `TwinFirebaseMessagingService` receives real push notifications after deploying `functions/`.

