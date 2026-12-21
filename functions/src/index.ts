import * as admin from "firebase-admin";
import { onDocumentCreated, onDocumentUpdated } from "firebase-functions/v2/firestore";
import {
  FcmPrefsDoc,
  PushRateDoc,
  PushType,
  channelIdForType,
  collapseKeyForType,
  evaluatePushEligibility
} from "./pushPolicy";

admin.initializeApp();
const db = admin.firestore();

async function sendControlledPush(params: {
  recipientUid: string;
  actorUid: string;
  type: PushType;
  title: string;
  body: string;
  deepLink: string;
}): Promise<boolean> {
  const { recipientUid, actorUid, type, title, body, deepLink } = params;
  if (!recipientUid || actorUid === recipientUid) return false;

  const fcmRef = db.doc(`users/${recipientUid}/private/fcm`);
  const rateRef = db.doc(`users/${recipientUid}/private/pushRate`);
  const blockedRef = db.doc(`users/${recipientUid}/blocked/${actorUid}`);
  const nowMs = Date.now();

  const decision = await db.runTransaction(async (tx) => {
    const [fcmSnap, rateSnap, blockedSnap] = await Promise.all([
      tx.get(fcmRef),
      tx.get(rateRef),
      tx.get(blockedRef)
    ]);
    const prefs = fcmSnap.exists ? (fcmSnap.data() as FcmPrefsDoc) : undefined;
    const rate = rateSnap.exists ? (rateSnap.data() as PushRateDoc) : undefined;
    const result = evaluatePushEligibility({
      type,
      actorUid,
      recipientUid,
      prefs,
      rate,
      nowMs,
      isBlocked: blockedSnap.exists
    });
    if (!result.allowed || !prefs?.token) {
      return { sent: false as const, token: "" };
    }
    tx.set(rateRef, { dayKey: result.dayKey, count: result.nextCount }, { merge: true });
    return { sent: true as const, token: prefs.token };
  });

  if (!decision.sent) return false;

  try {
    await admin.messaging().send({
      token: decision.token,
      notification: { title, body },
      data: { type, deepLink },
      android: {
        collapseKey: collapseKeyForType(type),
        priority: "normal",
        notification: {
          channelId: channelIdForType(type)
        }
      }
    });
    return true;
  } catch (err: unknown) {
    const code = (err as { code?: string })?.code ?? "";
    if (
      code === "messaging/registration-token-not-registered" ||
      code === "messaging/invalid-registration-token"
    ) {
      await fcmRef.delete().catch(() => undefined);
    }
    return false;
  }
}

export const onChallengeCreated = onDocumentCreated("challenges/{challengeId}", async (event) => {
  const data = event.data?.data();
  if (!data) return;
  const toUid = typeof data.toUid === "string" ? data.toUid : "";
  const fromUid = typeof data.fromUid === "string" ? data.fromUid : "";
  if (!toUid || !fromUid || toUid === fromUid) return;

  const fromName = typeof data.fromName === "string" ? data.fromName : "A friend";
  const targetScore = typeof data.targetScore === "number" ? data.targetScore : 0;
  await sendControlledPush({
    recipientUid: toUid,
    actorUid: fromUid,
    type: "challenge_created",
    title: `${fromName} challenged you`,
    body: `Beat ${targetScore} in 3 tries.`,
    deepLink: "twin://compete?tab=friends"
  });
});

export const onFriendRequestCreated = onDocumentCreated("friendRequests/{reqId}", async (event) => {
  const data = event.data?.data();
  if (!data) return;
  const toUid = typeof data.toUid === "string" ? data.toUid : "";
  const fromUid = typeof data.fromUid === "string" ? data.fromUid : "";
  if (!toUid || !fromUid || toUid === fromUid) return;

  const fromName = typeof data.fromName === "string" ? data.fromName : "A player";
  await sendControlledPush({
    recipientUid: toUid,
    actorUid: fromUid,
    type: "friend_request",
    title: `${fromName} wants to be friends`,
    body: "Tap to accept or decline in Twin.",
    deepLink: "twin://compete?tab=friends"
  });
});

export const onFriendRequestAccepted = onDocumentUpdated("friendRequests/{reqId}", async (event) => {
  const before = event.data?.before?.data();
  const after = event.data?.after?.data();
  if (!before || !after) return;
  if (before.status === "ACCEPTED" || after.status !== "ACCEPTED") return;

  const fromUid = typeof after.fromUid === "string" ? after.fromUid : "";
  const toUid = typeof after.toUid === "string" ? after.toUid : "";
  if (!fromUid || !toUid || fromUid === toUid) return;

  const accepterSnap = await db.doc(`users/${toUid}`).get();
  const rawName = accepterSnap.data()?.name;
  const accepterName = typeof rawName === "string" && rawName.trim().length > 0 ? rawName : "Your friend";
  await sendControlledPush({
    recipientUid: fromUid,
    actorUid: toUid,
    type: "friend_accepted",
    title: `${accepterName} accepted your friend request`,
    body: "Compare scores or send a challenge!",
    deepLink: "twin://compete?tab=friends"
  });
});

export const onUserBestUpdated = onDocumentUpdated("users/{uid}", async (event) => {
  const before = event.data?.before?.data();
  const after = event.data?.after?.data();
  if (!before || !after) return;

  const prevBest = typeof before.best === "number" ? before.best : 0;
  const nextBest = typeof after.best === "number" ? after.best : 0;
  if (nextBest <= prevBest) return;

  const actorUid = event.params.uid;
  const actorName = typeof after.name === "string" ? after.name : "A friend";
  const friendsSnap = await db.collection(`users/${actorUid}/friends`).limit(50).get();
  if (friendsSnap.empty) return;

  await Promise.all(
    friendsSnap.docs.map(async (edge) => {
      const friendUid = edge.id;
      if (friendUid === actorUid) return;
      const friendSnap = await db.doc(`users/${friendUid}`).get();
      if (!friendSnap.exists) return;
      const friendBest = typeof friendSnap.data()?.best === "number" ? friendSnap.data()!.best : 0;
      if (friendBest > prevBest && friendBest < nextBest) {
        await sendControlledPush({
          recipientUid: friendUid,
          actorUid,
          type: "friend_passed",
          title: `${actorName} just beat your ${friendBest}!`,
          body: `New score: ${nextBest}. Tap to win it back.`,
          deepLink: "twin://compete?tab=friends"
        });
      }
    })
  );
});

export const onGiftCreated = onDocumentCreated("gifts/{giftId}", async (event) => {
  const data = event.data?.data();
  if (!data) return;
  const toUid = typeof data.toUid === "string" ? data.toUid : "";
  const fromUid = typeof data.fromUid === "string" ? data.fromUid : "";
  if (!toUid || !fromUid || toUid === fromUid) return;

  const fromName = typeof data.fromName === "string" && data.fromName.trim().length > 0
    ? data.fromName
    : "A friend";
  const coinAmount = typeof data.coinAmount === "number" && data.coinAmount > 0
    ? Math.trunc(data.coinAmount)
    : 25;
  await sendControlledPush({
    recipientUid: toUid,
    actorUid: fromUid,
    type: "gift_received",
    title: `${fromName} sent you a gift!`,
    body: `Open Twin to claim +${coinAmount} coins.`,
    deepLink: "twin://compete?tab=friends"
  });
});
