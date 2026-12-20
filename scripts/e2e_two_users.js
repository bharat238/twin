#!/usr/bin/env node
/**
 * Twin M0 two-user Firestore Emulator end-to-end verification script.
 * Exercises client security rules AND Admin SDK assertions for:
 *   1. userA & userB create profiles + friendCodes
 *   2. userA sends friend request -> userB accepts -> userA finalizes mutual edges
 *   3. Both read each other's scores on the friend board
 *   4. userA creates targeted challenge -> userB reads inbox, attempts, and beats score
 *   5. Score update on userA appears in userB's friend board read
 *
 * Usage (from rules-tests/ after npm install):
 *   npm run e2e
 */
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

let initializeTestEnvironment;
let assertSucceeds;
try {
  ({ initializeTestEnvironment, assertSucceeds } = require('@firebase/rules-unit-testing'));
} catch {
  ({ initializeTestEnvironment, assertSucceeds } = require(
    path.join(__dirname, '..', 'rules-tests', 'node_modules', '@firebase', 'rules-unit-testing')
  ));
}

const PROJECT_ID = 'twin-e2e-two-users';

function parseHostPort() {
  const raw = process.env.FIRESTORE_EMULATOR_HOST || '127.0.0.1:8080';
  const [host, portStr] = raw.split(':');
  return { host: host || '127.0.0.1', port: Number(portStr) || 8080 };
}

async function runStep(name, fn) {
  try {
    await fn();
    console.log(`PASS: ${name}`);
    return true;
  } catch (err) {
    console.error(`FAIL: ${name}`);
    console.error(err);
    return false;
  }
}

async function main() {
  const rulesPath = path.join(__dirname, '..', 'firestore.rules');
  const rules = fs.readFileSync(rulesPath, 'utf8');
  const { host, port } = parseHostPort();

  const testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules, host, port }
  });

  let allPassed = true;
  const now = Date.now();
  const weekId = '2026-W51';
  const uidA = 'e2e_user_a';
  const uidB = 'e2e_user_b';
  const codeA = 'TW-AAAA11';
  const codeB = 'TW-BBBB22';
  const challengeId = 'ch_e2e_ab_1';
  const challengeCode = 'TW-CH-AB11';

  try {
    await testEnv.clearFirestore();
    const dbA = testEnv.authenticatedContext(uidA).firestore();
    const dbB = testEnv.authenticatedContext(uidB).firestore();

    allPassed &= await runStep('1. userA and userB create profiles and friendCodes', async () => {
      const batchA = dbA.batch();
      batchA.set(dbA.doc(`users/${uidA}`), {
        uid: uidA,
        name: 'Alice',
        nameLower: 'alice',
        discoverable: true,
        country: 'IN',
        avatarOrb: 'orb_classic',
        friendCode: codeA,
        best: 42,
        weekId,
        weekBest: 42,
        bestDurationMs: 18000,
        bestAtMs: now,
        createdAtMs: now
      });
      batchA.set(dbA.doc(`friendCodes/${codeA}`), { uid: uidA });
      await assertSucceeds(batchA.commit());

      const batchB = dbB.batch();
      batchB.set(dbB.doc(`users/${uidB}`), {
        uid: uidB,
        name: 'Bharat',
        nameLower: 'bharat',
        discoverable: true,
        country: 'IN',
        avatarOrb: 'orb_teal',
        friendCode: codeB,
        best: 29,
        weekId,
        weekBest: 29,
        bestDurationMs: 14000,
        bestAtMs: now,
        createdAtMs: now
      });
      batchB.set(dbB.doc(`friendCodes/${codeB}`), { uid: uidB });
      await assertSucceeds(batchB.commit());
    });

    allPassed &= await runStep('2. userA sends friend request and userB accepts', async () => {
      const lookup = await assertSucceeds(dbA.doc(`friendCodes/${codeB}`).get());
      assert.equal(lookup.get('uid'), uidB);

      const reqId = `${uidA}_${uidB}`;
      await assertSucceeds(dbA.doc(`friendRequests/${reqId}`).set({
        fromUid: uidA,
        toUid: uidB,
        fromName: 'Alice',
        fromOrb: 'orb_classic',
        fromBest: 42,
        source: 'CODE',
        createdAtMs: now,
        status: 'PENDING'
      }));

      const incoming = await assertSucceeds(
        dbB.collection('friendRequests').where('toUid', '==', uidB).limit(50).get()
      );
      assert.equal(incoming.size, 1);

      const acceptBatch = dbB.batch();
      acceptBatch.set(dbB.doc(`users/${uidB}/friends/${uidA}`), { addedAtMs: now, uid: uidA });
      acceptBatch.update(dbB.doc(`friendRequests/${reqId}`), { status: 'ACCEPTED' });
      await assertSucceeds(acceptBatch.commit());
    });

    allPassed &= await runStep('3. userA finalizes mutual edge and both see each other on friend board', async () => {
      const reqId = `${uidA}_${uidB}`;
      const outgoing = await assertSucceeds(
        dbA.collection('friendRequests').where('fromUid', '==', uidA).limit(50).get()
      );
      assert.equal(outgoing.size, 1);
      assert.equal(outgoing.docs[0].get('status'), 'ACCEPTED');

      const finalizeBatch = dbA.batch();
      finalizeBatch.set(dbA.doc(`users/${uidA}/friends/${uidB}`), { addedAtMs: now, uid: uidB });
      finalizeBatch.delete(dbA.doc(`friendRequests/${reqId}`));
      await assertSucceeds(finalizeBatch.commit());

      const boardForA = await assertSucceeds(dbA.doc(`users/${uidB}`).get());
      const boardForB = await assertSucceeds(dbB.doc(`users/${uidA}`).get());
      assert.equal(boardForA.get('best'), 29);
      assert.equal(boardForB.get('best'), 42);
    });

    allPassed &= await runStep('4. userA sends targeted challenge and userB attempts & beats target', async () => {
      const chBatch = dbA.batch();
      chBatch.set(dbA.doc(`challenges/${challengeId}`), {
        code: challengeCode,
        fromUid: uidA,
        fromName: 'Alice',
        fromOrb: 'orb_classic',
        targetScore: 42,
        toUid: uidB,
        status: 'OPEN',
        createdAtMs: now,
        expiresAtMs: now + 172800000
      });
      chBatch.set(dbA.doc(`challengeCodes/${challengeCode}`), { challengeId });
      await assertSucceeds(chBatch.commit());

      const inboxB = await assertSucceeds(
        dbB.collection('challenges')
          .where('toUid', '==', uidB)
          .orderBy('createdAtMs', 'desc')
          .limit(20)
          .get()
      );
      assert.equal(inboxB.size, 1);
      assert.equal(inboxB.docs[0].id, challengeId);

      const attemptBatch = dbB.batch();
      attemptBatch.set(dbB.doc(`challenges/${challengeId}/attempts/${uidB}_1`), {
        uid: uidB,
        score: 55,
        atMs: now + 5000
      });
      attemptBatch.update(dbB.doc(`challenges/${challengeId}`), {
        toName: 'Bharat',
        toOrb: 'orb_teal',
        status: 'DONE'
      });
      await assertSucceeds(attemptBatch.commit());

      const attemptsForA = await assertSucceeds(
        dbA.collection(`challenges/${challengeId}/attempts`).limit(10).get()
      );
      assert.equal(attemptsForA.size, 1);
      assert.equal(attemptsForA.docs[0].get('score'), 55);
    });

    allPassed &= await runStep('5. New best scores sync across both friend boards via Firestore', async () => {
      await assertSucceeds(dbA.doc(`users/${uidA}`).update({ best: 88, weekBest: 88, bestAtMs: now + 10000 }));
      await assertSucceeds(dbB.doc(`users/${uidB}`).update({ best: 55, weekBest: 55, bestAtMs: now + 10000 }));

      await testEnv.withSecurityRulesDisabled(async (adminCtx) => {
        const adminDb = adminCtx.firestore();
        const aSnap = await adminDb.doc(`users/${uidA}`).get();
        const bSnap = await adminDb.doc(`users/${uidB}`).get();
        assert.equal(aSnap.get('best'), 88);
        assert.equal(bSnap.get('best'), 55);
      });

      const bSeesA = await assertSucceeds(dbB.doc(`users/${uidA}`).get());
      const aSeesB = await assertSucceeds(dbA.doc(`users/${uidB}`).get());
      assert.equal(bSeesA.get('best'), 88);
      assert.equal(aSeesB.get('best'), 55);
    });

    allPassed &= await runStep('6. Friend with discoverable=false still appears on friend board via individual get()', async () => {
      await assertSucceeds(dbB.doc(`users/${uidB}`).update({ discoverable: false }));
      const edgeIds = (await assertSucceeds(dbA.collection(`users/${uidA}/friends`).get())).docs.map((d) => d.id);
      assert.ok(edgeIds.includes(uidB));
      const docs = await Promise.all(edgeIds.slice(0, 50).map((fid) => assertSucceeds(dbA.doc(`users/${fid}`).get())));
      const bDoc = docs.find((d) => d.id === uidB);
      assert.ok(bDoc && bDoc.exists);
      assert.equal(bDoc.get('best'), 55);
      assert.equal(bDoc.get('discoverable'), false);
    });
  } finally {
    await testEnv.cleanup();
  }

  if (!allPassed) {
    console.error('E2E RESULT: FAIL');
    process.exit(1);
  }
  console.log('E2E RESULT: PASS (all 6 steps succeeded)');
}

main().catch((err) => {
  console.error('E2E CRASH:', err);
  process.exit(1);
});
