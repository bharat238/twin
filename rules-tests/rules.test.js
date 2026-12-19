const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds
} = require('@firebase/rules-unit-testing');

const PROJECT_ID = 'twin-rules-test';
let testEnv;

test.before(async () => {
  const rules = fs.readFileSync(path.join(__dirname, '..', 'firestore.rules'), 'utf8');
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: '127.0.0.1',
      port: 8080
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
        bestAtMs: 1001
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
  await assertSucceeds(bob.collection('users').where('discoverable', '==', true).limit(10).get());
  await assertSucceeds(bob.collection('users').where('discoverable', '==', true).orderBy('best', 'desc').limit(50).get());
  await assertSucceeds(
    bob.collection('users')
      .where('discoverable', '==', true)
      .where('country', '==', 'IN')
      .orderBy('best', 'desc')
      .limit(50)
      .get()
  );
  await assertSucceeds(
    bob.collection('users')
      .where('discoverable', '==', true)
      .where('weekId', '==', '2026-W50')
      .orderBy('weekBest', 'desc')
      .limit(50)
      .get()
  );
  await assertFails(bob.collection('friendCodes').limit(5).get());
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

  // Admin hides user; client cannot unhide on update
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc('users/alice').update({ hidden: true });
  });
  await assertFails(alice.doc('users/alice').update({ hidden: false }));

  // Regular update that leaves hidden unchanged succeeds
  await assertSucceeds(alice.doc('users/alice').update({ best: 120, weekBest: 120, bestDurationMs: 45_000, hidden: true }));
});
