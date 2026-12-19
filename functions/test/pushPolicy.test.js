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
});
