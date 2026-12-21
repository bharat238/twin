const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const builtPath = path.join(__dirname, '..', 'lib', 'pushPolicy.js');
const policy = fs.existsSync(builtPath) ? require(builtPath) : null;

test('pushPolicy enforces self-action, quiet hours (22..08), daily cap (3), prefs, and collapse keys', (t) => {
  if (!policy) {
    t.skip('Run npm run build inside functions/ first (TypeScript deps not installed in this environment)');
    return;
  }
  const basePrefs = {
    token: 'tok_123',
    tzOffsetMinutes: 330, // IST (+05:30)
    notificationsEnabled: true,
    notifyFriendsSquads: true,
    notifyChallenges: true,
    notifyWorldRank: true
  };
  // 2026-12-18T10:00:00Z -> 15:30 IST (daytime)
  const dayMs = Date.UTC(2026, 11, 18, 10, 0, 0);
  // 2026-12-18T18:00:00Z -> 23:30 IST (quiet hours)
  const nightMs = Date.UTC(2026, 11, 18, 18, 0, 0);

  assert.equal(policy.collapseKeyForType('challenge_created'), 'twin_challenge');
  assert.equal(policy.collapseKeyForType('friend_request'), 'twin_friend_request');
  assert.equal(policy.collapseKeyForType('friend_passed'), 'twin_friend_passed');
  assert.equal(policy.channelIdForType('challenge_created'), 'twin_challenges');
  assert.equal(policy.channelIdForType('friend_passed'), 'twin_friends');

  assert.equal(
    policy.evaluatePushEligibility({
      type: 'challenge_created',
      actorUid: 'alice',
      recipientUid: 'alice',
      prefs: basePrefs,
      rate: undefined,
      nowMs: dayMs
    }).allowed,
    false
  );

  assert.equal(
    policy.evaluatePushEligibility({
      type: 'friend_request',
      actorUid: 'alice',
      recipientUid: 'bob',
      prefs: basePrefs,
      rate: undefined,
      nowMs: nightMs
    }).reason,
    'quiet_hours'
  );

  assert.equal(
    policy.evaluatePushEligibility({
      type: 'friend_passed',
      actorUid: 'alice',
      recipientUid: 'bob',
      prefs: { ...basePrefs, notifyFriendsSquads: false },
      rate: undefined,
      nowMs: dayMs
    }).reason,
    'category_disabled'
  );

  const allowed = policy.evaluatePushEligibility({
    type: 'challenge_created',
    actorUid: 'alice',
    recipientUid: 'bob',
    prefs: basePrefs,
    rate: { dayKey: '2026-12-18', count: 2 },
    nowMs: dayMs
  });
  assert.equal(allowed.allowed, true);
  assert.equal(allowed.nextCount, 3);

  const capped = policy.evaluatePushEligibility({
    type: 'challenge_created',
    actorUid: 'alice',
    recipientUid: 'bob',
    prefs: basePrefs,
    rate: { dayKey: '2026-12-18', count: 3 },
    nowMs: dayMs
  });
  assert.equal(capped.allowed, false);
  assert.equal(capped.reason, 'daily_cap');

  assert.equal(policy.collapseKeyForType('gift_received'), 'twin_gift');
  assert.equal(policy.channelIdForType('gift_received'), 'twin_friends');
  const blocked = policy.evaluatePushEligibility({
    type: 'gift_received',
    actorUid: 'alice',
    recipientUid: 'bob',
    prefs: basePrefs,
    rate: undefined,
    nowMs: dayMs,
    isBlocked: true
  });
  assert.equal(blocked.allowed, false);
  assert.equal(blocked.reason, 'blocked');
});

test('functions sources define all 5 push triggers including onGiftCreated and blocked check', () => {
  const indexSrc = fs.readFileSync(path.join(__dirname, '..', 'src', 'index.ts'), 'utf8');
  const policySrc = fs.readFileSync(path.join(__dirname, '..', 'src', 'pushPolicy.ts'), 'utf8');

  for (const fnName of [
    'onChallengeCreated',
    'onFriendRequestCreated',
    'onFriendRequestAccepted',
    'onUserBestUpdated',
    'onGiftCreated'
  ]) {
    assert.ok(indexSrc.includes(`export const ${fnName}`), `Missing Cloud Function export: ${fnName}`);
  }
  assert.ok(indexSrc.includes('users/${recipientUid}/blocked/${actorUid}'), 'Missing blocked-user lookup in sendControlledPush');
  assert.ok(indexSrc.includes('isBlocked: blockedSnap.exists'), 'sendControlledPush must pass isBlocked into evaluatePushEligibility');
  assert.ok(policySrc.includes('"gift_received"'), 'pushPolicy.ts must support gift_received');
  assert.ok(policySrc.includes('"twin_gift"'), 'pushPolicy.ts must assign twin_gift collapse key');
  assert.ok(policySrc.includes('export const MAX_PUSHES_PER_DAY = 3'), 'Daily push cap must remain 3');
  assert.ok(policySrc.includes('export const QUIET_START_HOUR = 22'), 'Quiet hours start must remain 22');
  assert.ok(policySrc.includes('export const QUIET_END_HOUR = 8'), 'Quiet hours end must remain 8');
});
