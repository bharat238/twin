const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds
} = require('@firebase/rules-unit-testing');
const firebase = require('firebase/compat/app');
require('firebase/compat/firestore');

const { FieldValue, Timestamp } = firebase.firestore;

const PROJECT_ID = 'twin-rules-test';
let testEnv;

test.before(async () => {
  const rules = fs.readFileSync(path.join(__dirname, '..', 'firestore.rules'), 'utf8');
  const [host, portStr] = (process.env.FIRESTORE_EMULATOR_HOST || '127.0.0.1:8080').split(':');
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host,
      port: Number(portStr) || 8080
    }
  });
});

test.after(async () => {
  if (testEnv) await testEnv.cleanup();
});

test.beforeEach(async () => {
  await testEnv.clearFirestore();
});

function authedDb(uid) {
  return testEnv.authenticatedContext(uid).firestore();
}

test('BF2: stranger cannot write or delete users/{other}/friends/*', async () => {
  const alice = authedDb('alice');
  const bob = authedDb('bob');

  await assertFails(
    bob.doc('users/alice/friends/bob').set({ uid: 'bob', since: 123, addedAtMs: 123 })
  );
  await assertSucceeds(
    alice.doc('users/alice/friends/bob').set({ uid: 'bob', addedAtMs: 123 })
  );
  await assertFails(
    bob.doc('users/alice/friends/bob').delete()
  );
});

test('BF9: users/{uid}/blocked is strictly owner-only', async () => {
  const alice = authedDb('alice');
  const bob = authedDb('bob');

  await assertSucceeds(
    alice.doc('users/alice/blocked/bob').set({ blockedAtMs: 1000 })
  );
  await assertFails(
    bob.doc('users/alice/blocked/bob').get()
  );
  await assertFails(
    bob.doc('users/alice/blocked/charlie').set({ blockedAtMs: 1000 })
  );
});

test('P2: friendRequests enforce sender identity, reqId format, and recipient-only status transition', async () => {
  const alice = authedDb('alice');
  const bob = authedDb('bob');
  const charlie = authedDb('charlie');
  const reqId = 'alice_bob';
  const payload = {
    fromUid: 'alice',
    toUid: 'bob',
    fromName: 'Alice',
    fromOrb: 'orb_classic',
    fromBest: 42,
    source: 'CODE',
    createdAtMs: 1000,
    status: 'PENDING'
  };

  // Spoofed reqId or spoofed fromUid rejected
  await assertFails(charlie.doc(`friendRequests/${reqId}`).set(payload));
  await assertFails(alice.doc('friendRequests/wrong_id').set(payload));

  // Valid create by Alice
  await assertSucceeds(alice.doc(`friendRequests/${reqId}`).set(payload));

  // Alice cannot self-accept; Charlie cannot update
  await assertFails(alice.doc(`friendRequests/${reqId}`).update({ status: 'ACCEPTED' }));
  await assertFails(charlie.doc(`friendRequests/${reqId}`).update({ status: 'ACCEPTED' }));

  // Bob cannot alter fromBest while accepting
  await assertFails(bob.doc(`friendRequests/${reqId}`).update({ status: 'ACCEPTED', fromBest: 999 }));

  // Bob accepts cleanly
  await assertSucceeds(bob.doc(`friendRequests/${reqId}`).update({ status: 'ACCEPTED' }));
});

test('BF3: challenge immutability, attempt bounds (0..1000, max 3), and expiry', async () => {
  const futureExp = Date.now() + 3_600_000;
  const pastExp = 1_000_000;

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc('challenges/ch1').set({
      code: 'TW-CH-2345',
      fromUid: 'alice',
      fromName: 'Alice',
      fromOrb: 'orb_classic',
      targetScore: 25,
      toUid: null,
      status: 'OPEN',
      createdAtMs: 1000,
      expiresAtMs: futureExp
    });
    await db.doc('challenges/chExpired').set({
      code: 'TW-CH-9999',
      fromUid: 'alice',
      fromName: 'Alice',
      fromOrb: 'orb_classic',
      targetScore: 25,
      toUid: 'bob',
      toName: 'Bob',
      toOrb: 'orb_classic',
      status: 'ACCEPTED',
      createdAtMs: 1000,
      expiresAtMs: pastExp
    });
  });

  const bob = authedDb('bob');
  const charlie = authedDb('charlie');

  // Stranger cannot claim with modified targetScore or expiresAtMs
  await assertFails(
    bob.doc('challenges/ch1').update({
      toUid: 'bob',
      toName: 'Bob',
      toOrb: 'orb_classic',
      status: 'ACCEPTED',
      targetScore: 1
    })
  );

  // Bob claims legitimately
  await assertSucceeds(
    bob.doc('challenges/ch1').update({
      toUid: 'bob',
      toName: 'Bob',
      toOrb: 'orb_classic',
      status: 'ACCEPTED'
    })
  );

  // Non-participant Charlie cannot write attempt or overwrite claim
  await assertFails(
    charlie.doc('challenges/ch1/attempts/charlie_1').set({ uid: 'charlie', score: 30, atMs: Date.now() })
  );

  // Bob cannot write under Alice's prefix
  await assertFails(
    bob.doc('challenges/ch1/attempts/alice_1').set({ uid: 'bob', score: 30, atMs: Date.now() })
  );

  // Score 1001 rejected, 1000 accepted
  await assertFails(
    bob.doc('challenges/ch1/attempts/bob_1').set({ uid: 'bob', score: 1001, atMs: Date.now() })
  );

  // 3 valid attempts succeed (including 1000 cap), 4th rejected
  await assertSucceeds(
    bob.doc('challenges/ch1/attempts/bob_1').set({ uid: 'bob', score: 20, atMs: Date.now() })
  );
  await assertSucceeds(
    bob.doc('challenges/ch1/attempts/bob_2').set({ uid: 'bob', score: 28, atMs: Date.now() })
  );
  await assertSucceeds(
    bob.doc('challenges/ch1/attempts/bob_3').set({ uid: 'bob', score: 1000, atMs: Date.now() })
  );
  await assertFails(
    bob.doc('challenges/ch1/attempts/bob_4').set({ uid: 'bob', score: 40, atMs: Date.now() })
  );

  // Attempt after expiry rejected
  await assertFails(
    bob.doc('challenges/chExpired/attempts/bob_1').set({ uid: 'bob', score: 30, atMs: Date.now() })
  );
});

test('BF4: squad memberCount jump rejected and stranger cannot delete squadCodes', async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc('squads/sq1').set({
      name: 'Alpha Squad',
      code: 'TW-2345',
      ownerUid: 'alice',
      memberCount: 1,
      createdAtMs: 1000
    });
    await db.doc('squads/sq1/members/alice').set({
      uid: 'alice',
      name: 'Alice',
      avatarOrb: 'orb_classic',
      friendCode: 'TW-AAAAAA',
      best: 20,
      weekId: '2026-W50',
      weekBest: 20,
      bestAtMs: 1000
    });
    await db.doc('squadCodes/TW-2345').set({ squadId: 'sq1', createdAt: 1000 });
  });

  const bob = authedDb('bob');
  const alice = authedDb('alice');

  // Jump of 5 rejected
  await assertFails(bob.doc('squads/sq1').update({ memberCount: 6 }));

  // Bob joins atomically (+1 paired with members/bob write)
  await assertSucceeds(
    bob.runTransaction(async (tx) => {
      tx.set(bob.doc('squads/sq1/members/bob'), {
        uid: 'bob',
        name: 'Bob',
        avatarOrb: 'orb_classic',
        friendCode: 'TW-BBBBBB',
        best: 15,
        weekId: '2026-W50',
        weekBest: 15,
        bestAtMs: 1001,
        bestDurationMs: 6_000,
        bestServerAt: FieldValue.serverTimestamp()
      });
      tx.update(bob.doc('squads/sq1'), { memberCount: 2 });
    })
  );

  // Stranger cannot delete squadCode; owner can
  await assertFails(bob.doc('squadCodes/TW-2345').delete());
  await assertSucceeds(alice.doc('squadCodes/TW-2345').delete());
});

test('BF5: directory scraping list queries without tight limit fail', async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc('users/alice').set({
      uid: 'alice',
      name: 'Alice',
      nameLower: 'alice',
      discoverable: true,
      showOnWorldBoard: true,
      country: 'IN',
      best: 20,
      weekBest: 20,
      friendCode: 'TW-AAAAAA',
      weekId: '2026-W50'
    });
    await db.doc('users/hidden').set({
      uid: 'hidden',
      name: 'Hidden',
      nameLower: 'hidden',
      discoverable: false,
      showOnWorldBoard: false,
      country: 'IN',
      best: 40,
      weekBest: 40,
      friendCode: 'TW-HHHHHH',
      weekId: '2026-W50'
    });
  });

  const bob = authedDb('bob');
  await assertFails(bob.collection('users').get());
  await assertFails(bob.collection('users').limit(51).get());
  await assertFails(bob.collection('users').where('discoverable', '==', true).limit(51).get());
  await assertFails(bob.collection('users').where('discoverable', '==', false).limit(10).get());
  await assertFails(bob.collection('users').where('nameLower', '==', 'hidden').limit(10).get());
  await assertFails(bob.collection('users').where('discoverable', '==', true).limit(10).get());
  await assertSucceeds(
    bob.collection('users')
      .where('discoverable', '==', true)
      .where('nameLower', '>=', 'ali')
      .where('nameLower', '<', 'ali\uf8ff')
      .orderBy('nameLower')
      .limit(10)
      .get()
  );
  await assertFails(
    bob.collection('users')
      .where('discoverable', '==', true)
      .where('nameLower', '>=', 'ali')
      .where('nameLower', '<', 'ali\uf8ff')
      .orderBy('nameLower')
      .limit(11)
      .get()
  );
  await assertSucceeds(bob.collection('users').where('showOnWorldBoard', '==', true).orderBy('best', 'desc').limit(50).get());
  await assertSucceeds(
    bob.collection('users')
      .where('showOnWorldBoard', '==', true)
      .where('country', '==', 'IN')
      .orderBy('best', 'desc')
      .limit(50)
      .get()
  );
  await assertSucceeds(
    bob.collection('users')
      .where('showOnWorldBoard', '==', true)
      .where('weekId', '==', '2026-W50')
      .orderBy('weekBest', 'desc')
      .limit(50)
      .get()
  );
  await assertFails(bob.collection('friendCodes').limit(5).get());
});

test('F1: friend board whereIn(documentId) is DENIED, individual get() for hidden friend ALLOWED, exact query shapes enforced', async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc('users/alice').set({
      uid: 'alice',
      name: 'Alice',
      nameLower: 'alice',
      discoverable: true,
      showOnWorldBoard: true,
      country: 'IN',
      best: 50,
      weekBest: 50,
      friendCode: 'TW-AAAAAA',
      weekId: '2026-W51'
    });
    await db.doc('users/bob_private').set({
      uid: 'bob_private',
      name: 'Bob',
      nameLower: 'bob',
      discoverable: false,
      showOnWorldBoard: false,
      country: 'IN',
      best: 77,
      weekBest: 77,
      friendCode: 'TW-BBBBBB',
      weekId: '2026-W51'
    });
    await db.doc('users/alice/friends/bob_private').set({ uid: 'bob_private', addedAtMs: 1000 });
  });

  const alice = authedDb('alice');
  // Reproduces old X2 bug: whereIn(documentId) list query without discoverable filter is DENIED.
  await assertFails(
    alice.collection('users')
      .where('__name__', 'in', ['alice', 'bob_private'])
      .limit(10)
      .get()
  );
  // New access pattern: individual document get() succeeds even when friend has discoverable == false.
  const friendSnap = await assertSucceeds(alice.doc('users/bob_private').get());
  assert.equal(friendSnap.get('best'), 77);
  assert.equal(friendSnap.get('discoverable'), false);
  // World board query with showOnWorldBoard == true succeeds; without filter is DENIED.
  await assertSucceeds(
    alice.collection('users')
      .where('showOnWorldBoard', '==', true)
      .orderBy('best', 'desc')
      .limit(50)
      .get()
  );
  await assertFails(
    alice.collection('users')
      .orderBy('best', 'desc')
      .limit(50)
      .get()
  );
  // Name search with limit 10 succeeds; limit 11 is DENIED.
  await assertSucceeds(
    alice.collection('users')
      .where('discoverable', '==', true)
      .where('nameLower', '>=', 'ali')
      .where('nameLower', '<', 'ali\uf8ff')
      .orderBy('nameLower')
      .limit(10)
      .get()
  );
  await assertFails(
    alice.collection('users')
      .where('discoverable', '==', true)
      .where('nameLower', '>=', 'ali')
      .where('nameLower', '<', 'ali\uf8ff')
      .orderBy('nameLower')
      .limit(11)
      .get()
  );
});

test('M1: users create/update enforce nameLower and country format and discoverable list guard', async () => {
  const alice = authedDb('alice');
  const now = Date.now();
  await assertFails(
    alice.doc('users/alice').set({
      uid: 'alice',
      name: 'Alice',
      nameLower: 'wrong',
      discoverable: true,
      country: 'IN',
      avatarOrb: 'orb_classic',
      friendCode: 'TW-AAAAAA',
      best: 10,
      weekId: '2026-W51',
      weekBest: 10,
      bestAtMs: now,
      createdAtMs: now
    })
  );
  await assertFails(
    alice.doc('users/alice').set({
      uid: 'alice',
      name: 'Alice',
      nameLower: 'alice',
      discoverable: true,
      country: 'INDIA',
      avatarOrb: 'orb_classic',
      friendCode: 'TW-AAAAAA',
      best: 10,
      weekId: '2026-W51',
      weekBest: 10,
      bestAtMs: now,
      createdAtMs: now
    })
  );
});

test('BF6: targeted challenges require mutual friend edge, valid timestamps, and block 3rd party attempts', async () => {
  const nowMs = Date.now();
  const validExpMs = nowMs + 172_800_000;

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc('users/bob/friends/alice').set({ uid: 'alice', sinceMs: nowMs - 1000 });
    await db.doc('challenges/chExpiredTargeted').set({
      code: 'TW-CH-EXPD',
      fromUid: 'alice',
      fromName: 'Alice',
      fromOrb: 'orb_classic',
      targetScore: 30,
      toUid: 'bob',
      status: 'OPEN',
      createdAtMs: 1000,
      expiresAtMs: 1000 + 172_800_000
    });
  });

  const alice = authedDb('alice');
  const bob = authedDb('bob');
  const charlie = authedDb('charlie');

  // 1. Targeted create succeeds when receiver lists sender as friend
  await assertSucceeds(
    alice.doc('challenges/targeted_ok').set({
      code: 'TW-CH-TARG',
      fromUid: 'alice',
      fromName: 'Alice',
      fromOrb: 'orb_classic',
      targetScore: 42,
      toUid: 'bob',
      status: 'OPEN',
      createdAtMs: nowMs,
      expiresAtMs: validExpMs
    })
  );

  // 2. Targeted create fails when receiver does NOT list sender as friend
  await assertFails(
    alice.doc('challenges/targeted_nonfriend').set({
      code: 'TW-CH-NOFR',
      fromUid: 'alice',
      fromName: 'Alice',
      fromOrb: 'orb_classic',
      targetScore: 42,
      toUid: 'charlie',
      status: 'OPEN',
      createdAtMs: nowMs,
      expiresAtMs: validExpMs
    })
  );

  // 3. Targeted create fails if sender sets toName or toOrb at creation
  await assertFails(
    alice.doc('challenges/targeted_with_toname').set({
      code: 'TW-CH-NAME',
      fromUid: 'alice',
      fromName: 'Alice',
      fromOrb: 'orb_classic',
      targetScore: 42,
      toUid: 'bob',
      toName: 'Bob',
      status: 'OPEN',
      createdAtMs: nowMs,
      expiresAtMs: validExpMs
    })
  );

  // 4. Self-challenge and invalid expiry rejected
  await assertFails(
    alice.doc('challenges/targeted_self').set({
      code: 'TW-CH-SELF',
      fromUid: 'alice',
      fromName: 'Alice',
      fromOrb: 'orb_classic',
      targetScore: 42,
      toUid: 'alice',
      status: 'OPEN',
      createdAtMs: nowMs,
      expiresAtMs: validExpMs
    })
  );
  await assertFails(
    alice.doc('challenges/targeted_bad_exp').set({
      code: 'TW-CH-BEXP',
      fromUid: 'alice',
      fromName: 'Alice',
      fromOrb: 'orb_classic',
      targetScore: 42,
      toUid: 'bob',
      status: 'OPEN',
      createdAtMs: nowMs,
      expiresAtMs: nowMs + 60_000
    })
  );

  // 5. Third party cannot attempt targeted challenge, target can attempt directly, expired rejected
  await assertFails(
    charlie.doc('challenges/targeted_ok/attempts/charlie_1').set({
      uid: 'charlie',
      score: 50,
      atMs: Date.now()
    })
  );
  await assertSucceeds(
    bob.doc('challenges/targeted_ok/attempts/bob_1').set({
      uid: 'bob',
      score: 45,
      atMs: Date.now()
    })
  );
  await assertFails(
    bob.doc('challenges/chExpiredTargeted/attempts/bob_1').set({
      uid: 'bob',
      score: 45,
      atMs: Date.now()
    })
  );
});

test('M5: users/{uid}/private/fcm is strictly owner-only and validates token and tz offset', async () => {
  const alice = authedDb('alice');
  const bob = authedDb('bob');
  const validFcm = {
    token: 'fcm_token_example_123',
    tzOffsetMinutes: 330,
    notificationsEnabled: true,
    notifyFriendsSquads: true,
    notifyChallenges: true,
    notifyWorldRank: true,
    updatedAtMs: Date.now()
  };

  // Owner write succeeds
  await assertSucceeds(alice.doc('users/alice/private/fcm').set(validFcm));
  await assertSucceeds(alice.doc('users/alice/private/fcm').get());

  // Stranger cannot read, write, or delete
  await assertFails(bob.doc('users/alice/private/fcm').get());
  await assertFails(bob.doc('users/alice/private/fcm').set(validFcm));
  await assertFails(bob.doc('users/alice/private/fcm').delete());

  // Invalid tzOffsetMinutes or unexpected field rejected
  await assertFails(alice.doc('users/alice/private/fcm').set({ ...validFcm, tzOffsetMinutes: 9999 }));
  await assertFails(alice.doc('users/alice/private/fcm').set({ ...validFcm, extra: true }));

  // Owner delete succeeds
  await assertSucceeds(alice.doc('users/alice/private/fcm').delete());
});

test('M6: users/{uid} enforces duration plausibility, valid runHash, and admin-only hidden flag', async () => {
  const alice = authedDb('alice');
  const validHash = 'a'.repeat(64);
  const baseProfile = {
    uid: 'alice',
    name: 'Alice',
    nameLower: 'alice',
    discoverable: true,
    country: 'IN',
    best: 100,
    weekBest: 100,
    bestDurationMs: 40_000,
    bestServerAt: FieldValue.serverTimestamp(),
    runHash: validHash,
    friendCode: 'TW-ALICE1',
    weekId: '2026-W51'
  };

  // Client cannot create profile with hidden field
  await assertFails(alice.doc('users/alice').set({ ...baseProfile, hidden: true }));

  // Implausible duration (< best * 300 ms or > 4h) rejected
  await assertFails(alice.doc('users/alice').set({ ...baseProfile, bestDurationMs: 10_000 }));
  await assertFails(alice.doc('users/alice').set({ ...baseProfile, bestDurationMs: 14_400_001 }));

  // Invalid runHash rejected
  await assertFails(alice.doc('users/alice').set({ ...baseProfile, runHash: 'NOT_HEX' }));
  await assertFails(alice.doc('users/alice').set({ ...baseProfile, runHash: 'a'.repeat(63) }));

  // Valid create succeeds
  await assertSucceeds(alice.doc('users/alice').set(baseProfile));

  // Client cannot set hidden=true on update
  await assertFails(alice.doc('users/alice').update({ hidden: true }));

  // Admin hides user and sets bestServerAt 30s in the past; client cannot unhide on update
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc('users/alice').update({
      hidden: true,
      bestServerAt: Timestamp.fromMillis(Date.now() - 30_000)
    });
  });
  await assertFails(alice.doc('users/alice').update({ hidden: false }));

  // Regular update that leaves hidden unchanged succeeds
  await assertSucceeds(
    alice.doc('users/alice').update({
      best: 120,
      weekBest: 120,
      bestDurationMs: 45_000,
      bestServerAt: FieldValue.serverTimestamp(),
      hidden: true
    })
  );
});

test('F2: anti-cheat closes dur==0, server-time rate, mandatory runHash >150, private/pushRate, and attempt clock skew', async () => {
  const alice = authedDb('alice');
  const bob = authedDb('bob');
  const validHash = 'b'.repeat(64);
  const nowMs = Date.now();
  const baseUser = {
    uid: 'alice',
    name: 'Alice',
    nameLower: 'alice',
    discoverable: true,
    country: 'IN',
    best: 0,
    weekBest: 0,
    bestDurationMs: 0,
    bestServerAt: FieldValue.serverTimestamp(),
    friendCode: 'TW-ALICE2',
    weekId: '2026-W51'
  };

  // 1. dur == 0 rejected when best > 0 (create and update)
  await assertFails(alice.doc('users/alice').set({ ...baseUser, best: 1000, weekBest: 1000, bestDurationMs: 0, runHash: validHash }));
  await assertFails(alice.doc('users/alice').set({ ...baseUser, best: 50, weekBest: 50, bestDurationMs: 0 }));

  // Direct create with best = 1000 without runHash or without bestServerAt rejected
  await assertFails(alice.doc('users/alice').set({ ...baseUser, best: 1000, weekBest: 1000, bestDurationMs: 300_000 }));
  await assertFails(alice.doc('users/alice').set({ ...baseUser, best: 1000, weekBest: 1000, bestDurationMs: 300_000, runHash: validHash, bestServerAt: Timestamp.fromMillis(nowMs - 60_000) }));

  // Valid create at best = 0 succeeds
  await assertSucceeds(alice.doc('users/alice').set(baseUser));

  // Missing runHash above 150 rejected (first write from 0 -> 151)
  await assertFails(
    alice.doc('users/alice').update({
      best: 151,
      weekBest: 151,
      bestDurationMs: 60_000,
      bestServerAt: FieldValue.serverTimestamp()
    })
  );

  // First write allowance: 0 -> 50 with valid duration and serverTimestamp succeeds
  await assertSucceeds(
    alice.doc('users/alice').update({
      best: 50,
      weekBest: 50,
      bestDurationMs: 20_000,
      bestServerAt: FieldValue.serverTimestamp()
    })
  );

  // 2. Rapid jump rejected: 50 -> 1000 immediately (950 * 300 = 285000 ms required)
  await assertFails(
    alice.doc('users/alice').update({
      best: 1000,
      weekBest: 1000,
      bestDurationMs: 300_000,
      runHash: validHash,
      bestRunHash: validHash,
      bestServerAt: FieldValue.serverTimestamp()
    })
  );

  // 3. Stale/fabricated bestServerAt rejected even when elapsed time would allow the score
  await assertFails(
    alice.doc('users/alice').update({
      best: 55,
      weekBest: 55,
      bestDurationMs: 22_000,
      bestServerAt: Timestamp.fromMillis(nowMs - 60_000)
    })
  );

  // 4. Slow legitimate increase accepted when server time elapsed >= (newBest - oldBest) * 300 ms
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.doc('users/alice').update({
      bestServerAt: Timestamp.fromMillis(Date.now() - 40_000)
    });
  });
  await assertSucceeds(
    alice.doc('users/alice').update({
      best: 160,
      weekBest: 160,
      bestDurationMs: 60_000,
      runHash: validHash,
      bestRunHash: validHash,
      bestServerAt: FieldValue.serverTimestamp()
    })
  );

  // 5. Squad member docs enforce the exact same dur==0, runHash >150, and server-time rate rules
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.doc('squads/sq1').set({
      name: 'Alpha Squad',
      code: 'TW-SQ01',
      ownerUid: 'alice',
      memberCount: 1,
      createdAtMs: nowMs
    });
  });
  await assertFails(
    alice.doc('squads/sq1/members/alice').set({
      uid: 'alice',
      name: 'Alice',
      best: 200,
      weekBest: 200,
      bestDurationMs: 0,
      bestServerAt: FieldValue.serverTimestamp()
    })
  );
  await assertFails(
    alice.doc('squads/sq1/members/alice').set({
      uid: 'alice',
      name: 'Alice',
      best: 200,
      weekBest: 200,
      bestDurationMs: 70_000,
      bestServerAt: FieldValue.serverTimestamp()
    })
  );
  await assertSucceeds(
    alice.doc('squads/sq1/members/alice').set({
      uid: 'alice',
      name: 'Alice',
      best: 160,
      weekBest: 160,
      bestDurationMs: 60_000,
      runHash: validHash,
      bestRunHash: validHash,
      bestServerAt: FieldValue.serverTimestamp()
    })
  );
  await assertFails(
    alice.doc('squads/sq1/members/alice').update({
      best: 300,
      weekBest: 300,
      bestDurationMs: 100_000,
      runHash: validHash,
      bestRunHash: validHash,
      bestServerAt: FieldValue.serverTimestamp()
    })
  );

  // 6. Owner cannot create or update private/pushRate (or any doc != 'fcm'), but may read/delete
  await assertFails(alice.doc('users/alice/private/pushRate').set({ count: 0, resetAtMs: nowMs }));
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.doc('users/alice/private/pushRate').set({ count: 5, resetAtMs: nowMs });
  });
  await assertFails(alice.doc('users/alice/private/pushRate').update({ count: 0 }));
  await assertSucceeds(alice.doc('users/alice/private/pushRate').get());
  await assertSucceeds(alice.doc('users/alice/private/pushRate').delete());
  await assertFails(alice.doc('users/alice/private/otherDoc').set({ foo: 'bar' }));

  // 7. Challenge attempt atMs must be within ±10 minutes (±600s) of request.time.toMillis()
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.doc('users/bob/friends/alice').set({ uid: 'alice', sinceMs: nowMs - 1000 });
    await adminDb.doc('challenges/ch_f2').set({
      code: 'TW-CH-F2',
      fromUid: 'alice',
      fromName: 'Alice',
      fromOrb: 'orb_classic',
      targetScore: 30,
      toUid: 'bob',
      status: 'OPEN',
      createdAtMs: nowMs,
      expiresAtMs: nowMs + 172_800_000
    });
  });
  await assertFails(
    bob.doc('challenges/ch_f2/attempts/bob_1').set({
      uid: 'bob',
      score: 40,
      atMs: Date.now() - 11 * 60_000
    })
  );
  await assertFails(
    bob.doc('challenges/ch_f2/attempts/bob_1').set({
      uid: 'bob',
      score: 40,
      atMs: Date.now() + 11 * 60_000
    })
  );
  await assertSucceeds(
    bob.doc('challenges/ch_f2/attempts/bob_1').set({
      uid: 'bob',
      score: 40,
      atMs: Date.now() - 2 * 60_000
    })
  );
  await assertSucceeds(
    bob.doc('challenges/ch_f2/attempts/bob_2').set({
      uid: 'bob',
      score: 40,
      atMs: Date.now() + 2 * 60_000
    })
  );
  await assertSucceeds(
    bob.doc('challenges/ch_f2/attempts/bob_3').set({
      uid: 'bob',
      score: 40,
      atMs: Date.now()
    })
  );
});

test('F3: decoupled showOnWorldBoard vs discoverable and non-PII worldScores count() index', async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    // Ranked on World Board, hidden from name search
    await db.doc('users/board_only').set({
      uid: 'board_only',
      name: 'BoardOnly',
      nameLower: 'boardonly',
      discoverable: false,
      showOnWorldBoard: true,
      country: 'IN',
      best: 80,
      weekBest: 80,
      friendCode: 'TW-BOARDA',
      weekId: '2026-W51'
    });
    await db.doc('worldScores/board_only').set({
      best: 80,
      weekBest: 80,
      weekId: '2026-W51',
      country: 'IN',
      showOnWorldBoard: true
    });
    // Discoverable by name search, hidden from World Board
    await db.doc('users/search_only').set({
      uid: 'search_only',
      name: 'SearchOnly',
      nameLower: 'searchonly',
      discoverable: true,
      showOnWorldBoard: false,
      country: 'IN',
      best: 90,
      weekBest: 90,
      friendCode: 'TW-SRCH01',
      weekId: '2026-W51'
    });
    await db.doc('worldScores/search_only').set({
      best: 90,
      weekBest: 90,
      weekId: '2026-W51',
      country: 'IN',
      showOnWorldBoard: false
    });
  });

  const viewer = authedDb('viewer');
  const alice = authedDb('alice');
  const bob = authedDb('bob');

  // 1. Decoupled World Board query returns board_only and excludes search_only
  const boardSnap = await assertSucceeds(
    viewer.collection('users')
      .where('showOnWorldBoard', '==', true)
      .orderBy('best', 'desc')
      .limit(50)
      .get()
  );
  assert.deepEqual(boardSnap.docs.map((d) => d.id), ['board_only']);

  // 2. Decoupled name search returns search_only and excludes board_only
  const searchSnap = await assertSucceeds(
    viewer.collection('users')
      .where('discoverable', '==', true)
      .where('nameLower', '>=', 'sea')
      .where('nameLower', '<', 'sea\uf8ff')
      .orderBy('nameLower')
      .limit(10)
      .get()
  );
  assert.deepEqual(searchSnap.docs.map((d) => d.id), ['search_only']);

  // Old discoverable-only World Board query is DENIED; users scraping stays DENIED
  await assertFails(
    viewer.collection('users')
      .where('discoverable', '==', true)
      .orderBy('best', 'desc')
      .limit(50)
      .get()
  );
  await assertFails(viewer.collection('users').where('showOnWorldBoard', '==', true).limit(51).get());
  await assertFails(viewer.collection('users').where('showOnWorldBoard', '==', true).get());

  // 3. worldScores list queries matching exact Kotlin count() shapes succeed; without filter DENIED
  const totalSnap = await assertSucceeds(
    viewer.collection('worldScores')
      .where('showOnWorldBoard', '==', true)
      .get()
  );
  assert.deepEqual(totalSnap.docs.map((d) => d.id), ['board_only']);

  await assertSucceeds(
    viewer.collection('worldScores')
      .where('showOnWorldBoard', '==', true)
      .where('country', '==', 'IN')
      .where('best', '>', 50)
      .get()
  );
  await assertSucceeds(
    viewer.collection('worldScores')
      .where('showOnWorldBoard', '==', true)
      .where('country', '==', 'IN')
      .where('weekId', '==', '2026-W51')
      .where('weekBest', '>', 50)
      .get()
  );
  await assertFails(viewer.collection('worldScores').get());
  await assertFails(viewer.collection('worldScores').where('best', '>', 50).get());

  // 4. Atomic batch creating users/alice + matching worldScores/alice succeeds
  const validBatch = alice.batch();
  validBatch.set(alice.doc('users/alice'), {
    uid: 'alice',
    name: 'Alice',
    nameLower: 'alice',
    discoverable: false,
    showOnWorldBoard: true,
    country: 'US',
    avatarOrb: 'orb_classic',
    friendCode: 'TW-ALICE1',
    best: 25,
    weekId: '2026-W51',
    weekBest: 25,
    bestDurationMs: 10_000,
    bestServerAt: FieldValue.serverTimestamp()
  });
  validBatch.set(alice.doc('worldScores/alice'), {
    best: 25,
    weekBest: 25,
    weekId: '2026-W51',
    country: 'US',
    showOnWorldBoard: true
  });
  await assertSucceeds(validBatch.commit());

  // 5. Mismatched worldScores best (cheating attempt) fails getAfter()
  await assertFails(
    alice.doc('worldScores/alice').update({ best: 999 })
  );

  // 6. Extra PII field fails keys().hasOnly()
  await assertFails(
    alice.doc('worldScores/alice').set({
      best: 25,
      weekBest: 25,
      weekId: '2026-W51',
      country: 'US',
      showOnWorldBoard: true,
      name: 'Alice'
    })
  );

  // 7. Stranger cannot get or write alice's worldScores doc; owner can get and delete
  await assertFails(bob.doc('worldScores/alice').get());
  await assertFails(bob.doc('worldScores/alice').set({
    best: 25, weekBest: 25, weekId: '2026-W51', country: 'US', showOnWorldBoard: true
  }));
  await assertSucceeds(alice.doc('worldScores/alice').get());
  await assertSucceeds(alice.doc('worldScores/alice').delete());
});

test('P3: users/{uid} rejects zero duration for positive score, spoofed uid, mutable friendCode/flagged, rewound bestServerAt, invalid lifetimeRuns, and private PII fields', async () => {
  const alice = authedDb('alice');
  const baseUser = (overrides = {}) => ({
    uid: 'alice',
    name: 'Alice',
    nameLower: 'alice',
    discoverable: false,
    showOnWorldBoard: false,
    country: 'US',
    avatarOrb: 'orb_classic',
    friendCode: 'TW-ALICE1',
    best: 10,
    weekId: '2026-W51',
    weekBest: 10,
    lifetimeRuns: 3,
    bestDurationMs: 4_000,
    bestServerAt: FieldValue.serverTimestamp(),
    ...overrides
  });

  // Positive score with duration == 0 is rejected
  await assertFails(alice.doc('users/alice').set(baseUser({ best: 10, weekBest: 10, bestDurationMs: 0 })));
  await assertFails(alice.doc('users/alice').set(baseUser({ best: 10, weekBest: 10, bestDurationMs: 2_999 })));

  // Spoofed uid on create is rejected
  await assertFails(alice.doc('users/alice').set(baseUser({ uid: 'bob' })));

  // Setting flagged on create is rejected
  await assertFails(alice.doc('users/alice').set(baseUser({ flagged: false })));
  await assertFails(alice.doc('users/alice').set(baseUser({ flagged: true })));

  // Negative or non-int lifetimeRuns is rejected
  await assertFails(alice.doc('users/alice').set(baseUser({ lifetimeRuns: -1 })));
  await assertFails(alice.doc('users/alice').set(baseUser({ lifetimeRuns: '3' })));

  // Private/PII fields on public users/{uid} are rejected on create
  await assertFails(alice.doc('users/alice').set(baseUser({ email: 'alice@example.com' })));
  await assertFails(alice.doc('users/alice').set(baseUser({ fcmToken: 'tok_123' })));
  await assertFails(alice.doc('users/alice').set(baseUser({ token: 'tok_123' })));

  // Forged bestServerAt timestamp on create is rejected
  await assertFails(
    alice.doc('users/alice').set(baseUser({ bestServerAt: Timestamp.fromMillis(Date.now() - 86_400_000) }))
  );

  // Owner mismatch on create is rejected; score == 0 with duration == 0 succeeds for owner
  await assertFails(alice.doc('users/zero').set(baseUser({
    uid: 'zero', best: 0, weekBest: 0, bestDurationMs: 0, bestServerAt: FieldValue.serverTimestamp()
  })));

  const zeroUser = authedDb('zero');
  await assertSucceeds(zeroUser.doc('users/zero').set(baseUser({
    uid: 'zero', best: 0, weekBest: 0, bestDurationMs: 0, bestServerAt: FieldValue.serverTimestamp()
  })));
  await assertSucceeds(alice.doc('users/alice').set(baseUser()));

  // Update rejections: spoofed uid, changing friendCode, setting flagged, rewinding/faking bestServerAt, PII fields
  await assertFails(alice.doc('users/alice').update({ uid: 'bob' }));
  await assertFails(alice.doc('users/alice').update({ friendCode: 'TW-OTHER1' }));
  await assertFails(alice.doc('users/alice').update({ flagged: true }));
  await assertFails(alice.doc('users/alice').update({ lifetimeRuns: -2 }));
  await assertFails(alice.doc('users/alice').update({ email: 'alice@example.com' }));
  await assertFails(alice.doc('users/alice').update({ fcmToken: 'tok_456' }));
  await assertFails(alice.doc('users/alice').update({ token: 'tok_456' }));
  await assertFails(alice.doc('users/alice').update({ bestServerAt: Timestamp.fromMillis(1_000) }));

  // Clearing a moderator-set flagged bit is rejected
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc('users/alice').update({ flagged: true });
  });
  await assertFails(alice.doc('users/alice').update({ flagged: false }));
  await assertSucceeds(alice.doc('users/alice').update({ name: 'Alice2', nameLower: 'alice2', flagged: true }));

  // worldScores rejects extra private/PII fields
  await assertFails(alice.doc('worldScores/alice').set({
    best: 10,
    weekBest: 10,
    weekId: '2026-W51',
    country: 'US',
    showOnWorldBoard: false,
    email: 'alice@example.com'
  }));
  await assertFails(alice.doc('worldScores/alice').set({
    best: 10,
    weekBest: 10,
    weekId: '2026-W51',
    country: 'US',
    showOnWorldBoard: false,
    fcmToken: 'tok_456'
  }));
});

test('P6: gifts enforces mutual friends, server day key, exact coinAmount 25, single daily send, and single claim by receiver', async () => {
  const alice = authedDb('alice');
  const bob = authedDb('bob');
  const charlie = authedDb('charlie');
  const now = new Date();
  const dayKey = `${now.getUTCFullYear()}-${String(now.getUTCMonth() + 1).padStart(2, '0')}-${String(now.getUTCDate()).padStart(2, '0')}`;
  const giftId = `alice_bob_${dayKey}`;

  // Seed mutual friendship between alice and bob only
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const admin = ctx.firestore();
    await admin.doc('users/alice/friends/bob').set({ uid: 'bob', addedAtMs: Date.now() });
    await admin.doc('users/bob/friends/alice').set({ uid: 'alice', addedAtMs: Date.now() });
  });

  const baseGift = (overrides = {}) => ({
    fromUid: 'alice',
    toUid: 'bob',
    fromName: 'Alice',
    fromOrb: 'orb_classic',
    dayKey,
    coinAmount: 25,
    status: 'PENDING',
    createdAtMs: Date.now(),
    ...overrides
  });

  // Non-mutual / stranger rejected
  await assertFails(alice.doc(`gifts/alice_charlie_${dayKey}`).set(baseGift({ toUid: 'charlie' })));
  // Self-gift rejected
  await assertFails(alice.doc(`gifts/alice_alice_${dayKey}`).set(baseGift({ toUid: 'alice' })));
  // Inflated coinAmount rejected
  await assertFails(alice.doc(`gifts/${giftId}`).set(baseGift({ coinAmount: 100 })));
  // Spoofed dayKey rejected
  await assertFails(alice.doc(`gifts/alice_bob_2099-01-01`).set(baseGift({ dayKey: '2099-01-01' })));
  // Extra field rejected
  await assertFails(alice.doc(`gifts/${giftId}`).set(baseGift({ extra: 'nope' })));

  // Valid mutual-friend gift succeeds
  await assertSucceeds(alice.doc(`gifts/${giftId}`).set(baseGift()));

  // Duplicate gift on same day fails (create-only doc ID)
  await assertFails(alice.doc(`gifts/${giftId}`).set(baseGift()));

  // Exact Kotlin query shapes succeed for owner/receiver; stranger denied
  await assertSucceeds(
    bob.collection('gifts')
      .where('toUid', '==', 'bob')
      .where('status', '==', 'PENDING')
      .orderBy('createdAtMs', 'desc')
      .limit(20)
      .get()
  );
  await assertSucceeds(
    alice.collection('gifts')
      .where('fromUid', '==', 'alice')
      .where('dayKey', '==', dayKey)
      .limit(50)
      .get()
  );
  await assertFails(charlie.collection('gifts').limit(20).get());

  // Sender and stranger cannot claim bob's gift
  await assertFails(alice.doc(`gifts/${giftId}`).update({ status: 'CLAIMED', claimedAtMs: Date.now() }));
  await assertFails(charlie.doc(`gifts/${giftId}`).update({ status: 'CLAIMED', claimedAtMs: Date.now() }));

  // Bob claims once; second claim fails
  await assertSucceeds(bob.doc(`gifts/${giftId}`).update({ status: 'CLAIMED', claimedAtMs: Date.now() }));
  await assertFails(bob.doc(`gifts/${giftId}`).update({ status: 'CLAIMED', claimedAtMs: Date.now() }));

  // Cleanup delete allowed for receiver/sender only
  await assertFails(charlie.doc(`gifts/${giftId}`).delete());
  await assertSucceeds(bob.doc(`gifts/${giftId}`).delete());
});

test('Part D: account deletion rules allow listing/deleting own CLAIMED gifts, deleting own attempts only, and anonymising expired incoming challenges', async () => {
  const alice = authedDb('alice');
  const bob = authedDb('bob');
  const charlie = authedDb('charlie');
  const now = new Date();
  const dayKey = `${now.getUTCFullYear()}-${String(now.getUTCMonth() + 1).padStart(2, '0')}-${String(now.getUTCDate()).padStart(2, '0')}`;
  const claimedGiftId = `bob_alice_${dayKey}`;
  const expiredChallengeId = 'ch_expired_1';

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const admin = ctx.firestore();
    await admin.doc(`gifts/${claimedGiftId}`).set({
      fromUid: 'bob',
      toUid: 'alice',
      fromName: 'Bob',
      fromOrb: 'orb_classic',
      dayKey,
      coinAmount: 25,
      status: 'CLAIMED',
      createdAtMs: Date.now() - 1000,
      claimedAtMs: Date.now() - 500
    });
    await admin.doc(`challenges/${expiredChallengeId}`).set({
      code: 'EXP123',
      fromUid: 'bob',
      fromName: 'Bob',
      fromOrb: 'orb_classic',
      targetScore: 20,
      toUid: 'alice',
      toName: 'Alice',
      toOrb: 'orb_coral',
      status: 'ACCEPTED',
      createdAtMs: Date.now() - 300_000_000,
      expiresAtMs: Date.now() - 100_000_000
    });
    await admin.doc(`challenges/${expiredChallengeId}/attempts/alice_1`).set({
      uid: 'alice',
      score: 18,
      atMs: Date.now() - 200_000_000
    });
    await admin.doc(`challenges/${expiredChallengeId}/attempts/bob_1`).set({
      uid: 'bob',
      score: 20,
      atMs: Date.now() - 200_000_000
    });
  });

  // Recipient can list and delete their own CLAIMED gift; stranger cannot.
  await assertSucceeds(
    alice.collection('gifts').where('toUid', '==', 'alice').limit(50).get()
  );
  await assertFails(
    charlie.collection('gifts').where('toUid', '==', 'alice').limit(50).get()
  );
  await assertSucceeds(alice.doc(`gifts/${claimedGiftId}`).delete());

  // User can delete ONLY their own challenge attempt doc.
  await assertFails(alice.doc(`challenges/${expiredChallengeId}/attempts/bob_1`).delete());
  await assertFails(charlie.doc(`challenges/${expiredChallengeId}/attempts/alice_1`).delete());
  await assertSucceeds(alice.doc(`challenges/${expiredChallengeId}/attempts/alice_1`).delete());

  // Recipient can anonymise an expired incoming challenge ONLY to the fixed tombstone.
  await assertFails(alice.doc(`challenges/${expiredChallengeId}`).update({
    toName: 'Still Alice',
    toOrb: 'orb_classic',
    status: 'DONE'
  }));
  await assertFails(charlie.doc(`challenges/${expiredChallengeId}`).update({
    toName: 'Deleted player',
    toOrb: 'orb_classic',
    status: 'DONE'
  }));
  await assertSucceeds(alice.doc(`challenges/${expiredChallengeId}`).update({
    toName: 'Deleted player',
    toOrb: 'orb_classic',
    status: 'DONE'
  }));
});

test('Wallet: users/{uid}/wallet/main is strictly owner-only with allowed fields and bounds', async () => {
  const alice = authedDb('alice');
  const bob = authedDb('bob');
  const unauth = testEnv.unauthenticatedContext().firestore();
  const validWallet = {
    coins: 150,
    ownedSkinIds: ['orb_classic', 'orb_teal'],
    equippedOrbId: 'orb_teal',
    applied: { dev_1: 1 }
  };

  // Owner create/read/update succeed
  await assertSucceeds(alice.doc('users/alice/wallet/main').set(validWallet));
  const snap = await assertSucceeds(alice.doc('users/alice/wallet/main').get());
  assert.equal(snap.get('coins'), 150);
  await assertSucceeds(alice.doc('users/alice/wallet/main').update({ coins: 200 }));

  // Non-owner and unauthenticated access denied
  await assertFails(bob.doc('users/alice/wallet/main').get());
  await assertFails(bob.doc('users/alice/wallet/main').set(validWallet));
  await assertFails(bob.doc('users/alice/wallet/main').update({ coins: 10 }));
  await assertFails(bob.doc('users/alice/wallet/main').delete());
  await assertFails(unauth.doc('users/alice/wallet/main').get());
  await assertFails(unauth.doc('users/alice/wallet/main').set(validWallet));

  // Non-'main' doc ID denied even for owner
  await assertFails(alice.doc('users/alice/wallet/other').set(validWallet));
  await assertFails(alice.doc('users/alice/wallet/other').get());
  await assertFails(alice.doc('users/alice/wallet/other').delete());

  // Extra field rejected
  await assertFails(alice.doc('users/alice/wallet/main').set({ ...validWallet, extra: true }));

  // Coin bounds enforced (int 0..1000000)
  await assertSucceeds(alice.doc('users/alice/wallet/main').update({ coins: 0 }));
  await assertSucceeds(alice.doc('users/alice/wallet/main').update({ coins: 1000000 }));
  await assertFails(alice.doc('users/alice/wallet/main').update({ coins: -1 }));
  await assertFails(alice.doc('users/alice/wallet/main').update({ coins: 1000001 }));
  await assertFails(alice.doc('users/alice/wallet/main').update({ coins: 12.5 }));
  await assertFails(alice.doc('users/alice/wallet/main').update({ coins: '100' }));

  // ownedSkinIds max 100 entries
  const maxSkins = Array.from({ length: 100 }, (_, i) => `orb_${i}`);
  const tooManySkins = Array.from({ length: 101 }, (_, i) => `orb_${i}`);
  await assertSucceeds(alice.doc('users/alice/wallet/main').update({ ownedSkinIds: maxSkins }));
  await assertFails(alice.doc('users/alice/wallet/main').update({ ownedSkinIds: tooManySkins }));

  // equippedOrbId validation
  await assertFails(alice.doc('users/alice/wallet/main').update({ equippedOrbId: '' }));
  await assertFails(alice.doc('users/alice/wallet/main').update({ equippedOrbId: 'a'.repeat(65) }));

  // applied map max 20 entries
  const maxApplied = Object.fromEntries(Array.from({ length: 20 }, (_, i) => [`dev_${i}`, i + 1]));
  const tooManyApplied = Object.fromEntries(Array.from({ length: 21 }, (_, i) => [`dev_${i}`, i + 1]));
  await assertSucceeds(alice.doc('users/alice/wallet/main').update({ applied: maxApplied }));
  await assertFails(alice.doc('users/alice/wallet/main').update({ applied: tooManyApplied }));

  // Owner delete succeeds
  await assertSucceeds(alice.doc('users/alice/wallet/main').delete());
});

test('Challenge attempts: owner can finalize reserved score=0 attempt once before expiry', async () => {
  const now = Date.now();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc('challenges/chReserve').set({
      fromUid: 'alice',
      toUid: 'bob',
      targetScore: 25,
      status: 'ACCEPTED',
      createdAtMs: now - 1000,
      expiresAtMs: now + 60_000,
    });
    await db.doc('challenges/chReserve/attempts/bob_1').set({
      uid: 'bob',
      score: 0,
      atMs: now - 500,
    });
    await db.doc('challenges/chReserve/attempts/bob_2').set({
      uid: 'bob',
      score: 15,
      atMs: now - 400,
    });
    await db.doc('challenges/chReserveExpired').set({
      fromUid: 'alice',
      toUid: 'bob',
      targetScore: 25,
      status: 'ACCEPTED',
      createdAtMs: now - 60_000,
      expiresAtMs: now - 1000,
    });
    await db.doc('challenges/chReserveExpired/attempts/bob_1').set({
      uid: 'bob',
      score: 0,
      atMs: now - 50_000,
    });
  });

  const alice = authedDb('alice');
  const bob = authedDb('bob');

  // Non-owner cannot update reserved slot
  await assertFails(
    alice.doc('challenges/chReserve/attempts/bob_1').update({ uid: 'bob', score: 28, atMs: Date.now() }),
  );

  // Owner cannot update an already-scored attempt (score > 0)
  await assertFails(
    bob.doc('challenges/chReserve/attempts/bob_2').update({ uid: 'bob', score: 30, atMs: Date.now() }),
  );

  // Owner cannot finalize after expiry
  await assertFails(
    bob.doc('challenges/chReserveExpired/attempts/bob_1').update({ uid: 'bob', score: 28, atMs: Date.now() }),
  );

  // Owner cannot finalize when atMs is 11 minutes off (behind or ahead)
  await assertFails(
    bob.doc('challenges/chReserve/attempts/bob_1').update({ uid: 'bob', score: 28, atMs: Date.now() - 11 * 60 * 1000 }),
  );
  await assertFails(
    bob.doc('challenges/chReserve/attempts/bob_1').update({ uid: 'bob', score: 28, atMs: Date.now() + 11 * 60 * 1000 }),
  );

  // Owner can finalize reserved score=0 slot with atMs 2 minutes off
  await assertSucceeds(
    bob.doc('challenges/chReserve/attempts/bob_1').update({ uid: 'bob', score: 28, atMs: Date.now() - 2 * 60 * 1000 }),
  );

  // Owner cannot update again once finalized (score > 0)
  await assertFails(
    bob.doc('challenges/chReserve/attempts/bob_1').update({ uid: 'bob', score: 42, atMs: Date.now() }),
  );
});


