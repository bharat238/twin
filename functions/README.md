# Twin Optional Push Functions (M5)

These Cloud Functions send optional real-time FCM pushes when:
- A targeted challenge is created (`challenges/{challengeId}`)
- A friend request is sent (`friendRequests/{reqId}`)
- A friend request is accepted (`friendRequests/{reqId}`)
- A friend's best score passes yours (`users/{uid}`)
- A friend sends a coin gift (`gifts/{giftId}`)

## Cost & Plan Notice
- **Requires Firebase Blaze (pay-as-you-go) plan** and a configured budget alert.
- **Do NOT deploy automatically.** Twin works fully on the free Spark plan using local daily WorkManager reminders and inbox badges.

## Guardrails Enforced
- Max **3 pushes per recipient per local day** (`users/{uid}/private/pushRate`)
- Quiet hours: **22:00 – 08:00 recipient local time** (using `tzOffsetMinutes` in `users/{uid}/private/fcm`)
- Collapse key per notification type (`twin_challenge`, `twin_friend_request`, `twin_friend_passed`, `twin_gift`)
- Never sends pushes for self actions, blocked actors (`users/{recipientUid}/blocked/{actorUid}`), or disabled categories
- Removes unregistered/invalid FCM tokens automatically

## Commands
```bash
cd functions
npm install
npm run build
npm test
```

## Manual Deploy (only after enabling Blaze + budget alert)
```bash
firebase deploy --only functions
```

## Emulator Test
```bash
firebase emulators:start --only firestore,functions
```
