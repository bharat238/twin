# Twin Firestore Rules Tests

Automated security rules tests using `@firebase/rules-unit-testing` and the Firebase Firestore Emulator.

## Covered Cases (BF2, BF3, BF4, BF5, P2)
1. **BF2 (Owner-only friend edges)**: Stranger cannot create or delete `users/{other}/friends/*`; owner can write their own edge.
2. **BF9 (Owner-only blocks)**: Stranger cannot read/write `users/{other}/blocked/*`.
3. **BF3 (Challenge immutability & subcollection attempts)**:
   - Non-participant cannot claim/update an open challenge when another recipient claimed it or expired.
   - Recipient cannot tamper with `targetScore`, `fromUid`, `expiresAtMs`, or `createdAtMs`.
   - Participant cannot write an attempt doc under another player's `uid` prefix.
   - Attempt score `401` is rejected (`0..400` enforced).
   - 4th attempt (`uid_4`) is rejected.
   - Attempt after `expiresAtMs` is rejected.
4. **BF4 (Squad integrity & code ownership)**:
   - `memberCount` jump of `5` is rejected; `+1` with a matching `members/{uid}` create is allowed.
   - Stranger cannot create or delete `squadCodes/*`, `challengeCodes/*`, or `friendCodes/*`.
5. **BF5 (Directory scraping protection)**:
   - `list` on `users` without `.limit(<= 10)` is rejected.
   - `list` on `friendCodes`, `squadCodes`, `challengeCodes` is rejected.
6. **P2 (Consent friend requests)**:
   - Spoofing `fromUid` or wrong `reqId` format is rejected.
   - Sender cannot self-accept their own outgoing request; recipient can set `ACCEPTED` / `DECLINED` only without modifying other fields.

## How to Run Locally
```bash
cd rules-tests
npm install
npm test
```
Requires Node.js 18+ and Java (for the Firebase Firestore Emulator).
