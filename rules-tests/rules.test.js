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

test('BF3: challenge immutability, attempt bounds (0..400, max 3), and expiry', async () => {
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

  // Score 401 rejected
  await assertFails(
    bob.doc('challenges/ch1/attempts/bob_1').set({ uid: 'bob', score: 401, atMs: Date.now() })
  );

  // 3 valid attempts succeed, 4th rejected
  await assertSucceeds(
    bob.doc('challenges/ch1/attempts/bob_1').set({ uid: 'bob', score: 20, atMs: Date.now() })
  );
  await assertSucceeds(
    bob.doc('challenges/ch1/attempts/bob_2').set({ uid: 'bob', score: 28, atMs: Date.now() })
  );
  await assertSucceeds(
    bob.doc('challenges/ch1/attempts/bob_3').set({ uid: 'bob', score: 35, atMs: Date.now() })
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
      best: 20,
      weekBest: 20,
      friendCode: 'TW-AAAAAA',
      weekId: '2026-W50'
    });
  });

  const bob = authedDb('bob');
  await assertFails(bob.collection('users').get());
  await assertFails(bob.collection('users').limit(25).get());
  await assertSucceeds(bob.collection('users').limit(10).get());
  await assertFails(bob.collection('friendCodes').limit(5).get());
});
