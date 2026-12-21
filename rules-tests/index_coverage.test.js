const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const INDEXES_PATH = path.join(__dirname, '..', 'firestore.indexes.json');

function loadIndexes() {
  const raw = JSON.parse(fs.readFileSync(INDEXES_PATH, 'utf8'));
  assert.ok(Array.isArray(raw.indexes), 'firestore.indexes.json must contain an indexes array');
  return raw.indexes;
}

function signatureOf(idx) {
  const scope = idx.queryScope || 'COLLECTION';
  const fields = (idx.fields || []).map((f) => `${f.fieldPath}:${f.order || f.arrayConfig}`).join(',');
  return `${idx.collectionGroup}|${scope}|${fields}`;
}

function hasIndex(indexes, collectionGroup, fields) {
  const want = `${collectionGroup}|COLLECTION|${fields.map((f) => `${f.fieldPath}:${f.order}`).join(',')}`;
  return indexes.some((idx) => signatureOf(idx) === want);
}

test('firestore.indexes.json parses cleanly with no duplicate definitions', () => {
  const indexes = loadIndexes();
  const seen = new Set();
  const duplicates = [];

  for (const idx of indexes) {
    assert.ok(typeof idx.collectionGroup === 'string' && idx.collectionGroup.length > 0, 'Index missing collectionGroup');
    assert.ok(Array.isArray(idx.fields) && idx.fields.length >= 2, `Composite index on ${idx.collectionGroup} must have >= 2 fields`);
    for (const f of idx.fields) {
      assert.ok(typeof f.fieldPath === 'string' && f.fieldPath.length > 0, 'Field missing fieldPath');
      assert.ok(f.order === 'ASCENDING' || f.order === 'DESCENDING' || f.arrayConfig === 'CONTAINS', `Invalid order on ${idx.collectionGroup}.${f.fieldPath}`);
    }
    const sig = signatureOf(idx);
    if (seen.has(sig)) duplicates.push(sig);
    seen.add(sig);
  }

  assert.deepEqual(duplicates, [], `Duplicate indexes found:\n${duplicates.join('\n')}`);
});

test('covers every Kotlin Firestore composite query shape used by Twin', () => {
  const indexes = loadIndexes();

  // Exact query shapes mirrored from FirebaseSocialBackend.kt & FirebaseSocialSquadsChallenges.kt:
  const requiredCompositeQueries = [
    // Name search: users where discoverable==true, nameLower range, orderBy nameLower ASC, limit 10
    {
      label: 'users: name search (discoverable + nameLower ASC)',
      collectionGroup: 'users',
      fields: [
        { fieldPath: 'discoverable', order: 'ASCENDING' },
        { fieldPath: 'nameLower', order: 'ASCENDING' }
      ]
    },
    // World board Top-50 (users)
    {
      label: 'users: world board ALL_TIME global (showOnWorldBoard + best DESC)',
      collectionGroup: 'users',
      fields: [
        { fieldPath: 'showOnWorldBoard', order: 'ASCENDING' },
        { fieldPath: 'best', order: 'DESCENDING' }
      ]
    },
    {
      label: 'users: world board WEEK global (showOnWorldBoard + weekId + weekBest DESC)',
      collectionGroup: 'users',
      fields: [
        { fieldPath: 'showOnWorldBoard', order: 'ASCENDING' },
        { fieldPath: 'weekId', order: 'ASCENDING' },
        { fieldPath: 'weekBest', order: 'DESCENDING' }
      ]
    },
    {
      label: 'users: world board ALL_TIME country (showOnWorldBoard + country + best DESC)',
      collectionGroup: 'users',
      fields: [
        { fieldPath: 'showOnWorldBoard', order: 'ASCENDING' },
        { fieldPath: 'country', order: 'ASCENDING' },
        { fieldPath: 'best', order: 'DESCENDING' }
      ]
    },
    {
      label: 'users: world board WEEK country (showOnWorldBoard + country + weekId + weekBest DESC)',
      collectionGroup: 'users',
      fields: [
        { fieldPath: 'showOnWorldBoard', order: 'ASCENDING' },
        { fieldPath: 'country', order: 'ASCENDING' },
        { fieldPath: 'weekId', order: 'ASCENDING' },
        { fieldPath: 'weekBest', order: 'DESCENDING' }
      ]
    },
    // World board count() aggregations (worldScores)
    {
      label: 'worldScores: count() ALL_TIME global (showOnWorldBoard + best ASC)',
      collectionGroup: 'worldScores',
      fields: [
        { fieldPath: 'showOnWorldBoard', order: 'ASCENDING' },
        { fieldPath: 'best', order: 'ASCENDING' }
      ]
    },
    {
      label: 'worldScores: count() WEEK global (showOnWorldBoard + weekId + weekBest ASC)',
      collectionGroup: 'worldScores',
      fields: [
        { fieldPath: 'showOnWorldBoard', order: 'ASCENDING' },
        { fieldPath: 'weekId', order: 'ASCENDING' },
        { fieldPath: 'weekBest', order: 'ASCENDING' }
      ]
    },
    {
      label: 'worldScores: count() ALL_TIME country (showOnWorldBoard + country + best ASC)',
      collectionGroup: 'worldScores',
      fields: [
        { fieldPath: 'showOnWorldBoard', order: 'ASCENDING' },
        { fieldPath: 'country', order: 'ASCENDING' },
        { fieldPath: 'best', order: 'ASCENDING' }
      ]
    },
    {
      label: 'worldScores: count() WEEK country (showOnWorldBoard + country + weekId + weekBest ASC)',
      collectionGroup: 'worldScores',
      fields: [
        { fieldPath: 'showOnWorldBoard', order: 'ASCENDING' },
        { fieldPath: 'country', order: 'ASCENDING' },
        { fieldPath: 'weekId', order: 'ASCENDING' },
        { fieldPath: 'weekBest', order: 'ASCENDING' }
      ]
    },
    // Challenges sent & incoming
    {
      label: 'challenges: sent (fromUid + createdAtMs DESC)',
      collectionGroup: 'challenges',
      fields: [
        { fieldPath: 'fromUid', order: 'ASCENDING' },
        { fieldPath: 'createdAtMs', order: 'DESCENDING' }
      ]
    },
    {
      label: 'challenges: incoming (toUid + createdAtMs DESC)',
      collectionGroup: 'challenges',
      fields: [
        { fieldPath: 'toUid', order: 'ASCENDING' },
        { fieldPath: 'createdAtMs', order: 'DESCENDING' }
      ]
    },
    // Friend requests (Kotlin currently uses single-field toUid/fromUid equality + client filter; keep composite coverage ready too)
    {
      label: 'friendRequests: incoming filtered (toUid + status + createdAtMs DESC)',
      collectionGroup: 'friendRequests',
      fields: [
        { fieldPath: 'toUid', order: 'ASCENDING' },
        { fieldPath: 'status', order: 'ASCENDING' },
        { fieldPath: 'createdAtMs', order: 'DESCENDING' }
      ]
    },
    {
      label: 'friendRequests: outgoing filtered (fromUid + status)',
      collectionGroup: 'friendRequests',
      fields: [
        { fieldPath: 'fromUid', order: 'ASCENDING' },
        { fieldPath: 'status', order: 'ASCENDING' }
      ]
    },
    // Squads members (Kotlin orders by best DESC or weekBest DESC; composite weekId indexes retained for weekly queries)
    {
      label: 'members: squad week leaderboard (weekId + weekBest DESC)',
      collectionGroup: 'members',
      fields: [
        { fieldPath: 'weekId', order: 'ASCENDING' },
        { fieldPath: 'weekBest', order: 'DESCENDING' }
      ]
    },
    {
      label: 'members: squad all-time scoped (weekId + best DESC)',
      collectionGroup: 'members',
      fields: [
        { fieldPath: 'weekId', order: 'ASCENDING' },
        { fieldPath: 'best', order: 'DESCENDING' }
      ]
    },
    // P6: Friend Gifts
    {
      label: 'gifts: incoming pending (toUid + status + createdAtMs DESC)',
      collectionGroup: 'gifts',
      fields: [
        { fieldPath: 'toUid', order: 'ASCENDING' },
        { fieldPath: 'status', order: 'ASCENDING' },
        { fieldPath: 'createdAtMs', order: 'DESCENDING' }
      ]
    },
    {
      label: 'gifts: outgoing today (fromUid + dayKey ASC)',
      collectionGroup: 'gifts',
      fields: [
        { fieldPath: 'fromUid', order: 'ASCENDING' },
        { fieldPath: 'dayKey', order: 'ASCENDING' }
      ]
    }
  ];

  const missing = requiredCompositeQueries
    .filter((q) => !hasIndex(indexes, q.collectionGroup, q.fields))
    .map((q) => `  - ${q.label}`);

  assert.equal(
    missing.length,
    0,
    `Missing composite indexes in firestore.indexes.json:\n${missing.join('\n')}`
  );
});

test('documents single-field / direct-get queries that do not require composite indexes', () => {
  const kotlinBackend = fs.readFileSync(
    path.join(__dirname, '..', 'app', 'src', 'main', 'java', 'com', 'example', 'twin', 'platform', 'social', 'FirebaseSocialBackend.kt'),
    'utf8'
  );
  // Friends board must never use whereIn(FieldPath.documentId())
  assert.equal(
    kotlinBackend.includes('whereIn(FieldPath.documentId()'),
    false,
    'FirebaseSocialBackend.kt must not use whereIn(FieldPath.documentId()) for friend boards'
  );
  assert.ok(
    kotlinBackend.includes('.collection("friends")'),
    'Friends board should read users/{uid}/friends edges followed by individual users/{uid}.get() calls'
  );
});
