export type PushType =
  | "challenge_created"
  | "friend_request"
  | "friend_accepted"
  | "friend_passed"
  | "gift_received";

export interface FcmPrefsDoc {
  token?: string;
  tzOffsetMinutes?: number;
  notificationsEnabled?: boolean;
  notifyFriendsSquads?: boolean;
  notifyChallenges?: boolean;
  notifyWorldRank?: boolean;
}

export interface PushRateDoc {
  dayKey?: string;
  count?: number;
}

export const MAX_PUSHES_PER_DAY = 3;
export const QUIET_START_HOUR = 22;
export const QUIET_END_HOUR = 8;

export function localTimeInfo(nowMs: number, tzOffsetMinutes: number): {
  hour24: number;
  dayKey: string;
} {
  const clampedOffset = Math.max(-840, Math.min(840, Math.trunc(tzOffsetMinutes || 0)));
  const shifted = new Date(nowMs + clampedOffset * 60_000);
  const year = shifted.getUTCFullYear();
  const month = String(shifted.getUTCMonth() + 1).padStart(2, "0");
  const day = String(shifted.getUTCDate()).padStart(2, "0");
  return {
    hour24: shifted.getUTCHours(),
    dayKey: `${year}-${month}-${day}`
  };
}

export function isQuietHour(hour24: number): boolean {
  const h = ((hour24 % 24) + 24) % 24;
  return h >= QUIET_START_HOUR || h < QUIET_END_HOUR;
}

export function collapseKeyForType(type: PushType): string {
  switch (type) {
    case "challenge_created":
      return "twin_challenge";
    case "friend_request":
    case "friend_accepted":
      return "twin_friend_request";
    case "friend_passed":
      return "twin_friend_passed";
    case "gift_received":
      return "twin_gift";
  }
}

export function channelIdForType(type: PushType): string {
  return type === "challenge_created" ? "twin_challenges" : "twin_friends";
}

export function evaluatePushEligibility(params: {
  type: PushType;
  actorUid: string;
  recipientUid: string;
  prefs: FcmPrefsDoc | undefined;
  rate: PushRateDoc | undefined;
  nowMs: number;
  isBlocked?: boolean;
}): { allowed: boolean; reason?: string; dayKey: string; nextCount: number } {
  const { type, actorUid, recipientUid, prefs, rate, nowMs, isBlocked } = params;
  const tzOffset = prefs?.tzOffsetMinutes ?? 0;
  const { hour24, dayKey } = localTimeInfo(nowMs, tzOffset);

  if (!recipientUid || actorUid === recipientUid) {
    return { allowed: false, reason: "self_action", dayKey, nextCount: rate?.count ?? 0 };
  }
  if (isBlocked) {
    return { allowed: false, reason: "blocked", dayKey, nextCount: rate?.count ?? 0 };
  }
  if (!prefs?.token || prefs.token.trim().length === 0) {
    return { allowed: false, reason: "missing_token", dayKey, nextCount: rate?.count ?? 0 };
  }
  if (prefs.notificationsEnabled === false) {
    return { allowed: false, reason: "notifications_disabled", dayKey, nextCount: rate?.count ?? 0 };
  }
  if (type === "challenge_created" && prefs.notifyChallenges === false) {
    return { allowed: false, reason: "category_disabled", dayKey, nextCount: rate?.count ?? 0 };
  }
  if (type !== "challenge_created" && prefs.notifyFriendsSquads === false) {
    return { allowed: false, reason: "category_disabled", dayKey, nextCount: rate?.count ?? 0 };
  }
  if (isQuietHour(hour24)) {
    return { allowed: false, reason: "quiet_hours", dayKey, nextCount: rate?.count ?? 0 };
  }

  const countToday = rate?.dayKey === dayKey ? rate.count ?? 0 : 0;
  if (countToday >= MAX_PUSHES_PER_DAY) {
    return { allowed: false, reason: "daily_cap", dayKey, nextCount: countToday };
  }

  return { allowed: true, dayKey, nextCount: countToday + 1 };
}
