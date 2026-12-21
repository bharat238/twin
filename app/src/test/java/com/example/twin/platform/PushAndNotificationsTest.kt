package com.example.twin.platform

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.domain.social.FriendEntry
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.platform.notifications.ReminderChannel
import com.example.twin.platform.notifications.ReminderKind
import com.example.twin.platform.notifications.TwinFirebaseMessagingService
import com.example.twin.platform.notifications.TwinNotificationHelper
import com.example.twin.platform.notifications.TwinReminderPolicy
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import com.example.twin.platform.social.UnavailableSocialBackend
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PushAndNotificationsTest {

    @Test
    fun ensureChannels_createsChallengesFriendsAndRemindersWithExpectedImportance() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        TwinNotificationHelper.ensureChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val challenges = nm.getNotificationChannel(TwinNotificationHelper.CHANNEL_CHALLENGES)
            val friends = nm.getNotificationChannel(TwinNotificationHelper.CHANNEL_FRIENDS)
            val reminders = nm.getNotificationChannel(TwinNotificationHelper.CHANNEL_REMINDERS)

            assertNotNull(challenges)
            assertNotNull(friends)
            assertNotNull(reminders)
            assertEquals(NotificationManager.IMPORTANCE_DEFAULT, challenges.importance)
            assertEquals(NotificationManager.IMPORTANCE_DEFAULT, friends.importance)
            assertEquals(NotificationManager.IMPORTANCE_LOW, reminders.importance)
        }
    }

    @Test
    fun shouldShowSystemPermissionPrompt_capsAfterTwoDenials() {
        assertTrue(TwinNotificationHelper.shouldShowSystemPermissionPrompt(deniedCount = 0, hasPermission = false, isTiramisuPlus = true))
        assertTrue(TwinNotificationHelper.shouldShowSystemPermissionPrompt(deniedCount = 1, hasPermission = false, isTiramisuPlus = true))
        assertFalse(TwinNotificationHelper.shouldShowSystemPermissionPrompt(deniedCount = 2, hasPermission = false, isTiramisuPlus = true))
        assertFalse(TwinNotificationHelper.shouldShowSystemPermissionPrompt(deniedCount = 0, hasPermission = true, isTiramisuPlus = true))
        assertFalse(TwinNotificationHelper.shouldShowSystemPermissionPrompt(deniedCount = 0, hasPermission = false, isTiramisuPlus = false))
    }

    @Test
    fun reminderPolicy_routesFriendAlertsToFriendsChannel() {
        val nowMs = 1_766_052_000_000L
        val state = SocialLocalState(
            uid = "u1",
            friendCode = "TW-AAAAAA",
            nickname = "Hero",
            best = 50,
            friendsCache = listOf(
                FriendEntry("f1", "Rival", "orb_classic", "TW-BBBBBB", score = 60, isMe = false, deltaToMe = 10, bestAtMs = nowMs)
            ),
            friendsCacheUpdatedAtMs = nowMs - 1_000L,
            notificationsEnabled = true,
            notifyFriendsSquads = true,
            notifyChallenges = true
        )
        val passedDecision = TwinReminderPolicy.evaluate(state, localHour24 = 12, nowMs = nowMs, cachedWorldRank = 0L)
        assertEquals(ReminderChannel.FRIENDS, passedDecision.candidate?.channel)

        val requestState = state.copy(friendsCache = emptyList(), friendsCacheUpdatedAtMs = 0L, pendingRequestCount = 2)
        val requestDecision = TwinReminderPolicy.evaluate(requestState, localHour24 = 12, nowMs = nowMs, cachedWorldRank = 0L)
        assertEquals(ReminderChannel.FRIENDS, requestDecision.candidate?.channel)
    }

    @Test
    fun fcmServiceMapping_routesTypesToMatchingChannelsAndDeepLinks() {
        assertEquals(ReminderChannel.CHALLENGES, TwinFirebaseMessagingService.channelForType("challenge_created"))
        assertEquals(ReminderChannel.FRIENDS, TwinFirebaseMessagingService.channelForType("friend_request"))
        assertEquals(ReminderChannel.FRIENDS, TwinFirebaseMessagingService.channelForType("friend_accepted"))
        assertEquals(ReminderChannel.FRIENDS, TwinFirebaseMessagingService.channelForType("friend_passed"))
        assertEquals(ReminderChannel.FRIENDS, TwinFirebaseMessagingService.channelForType("gift_received"))
        assertEquals(ReminderKind.GIFT_RECEIVED, TwinFirebaseMessagingService.kindForType("gift_received"))
        assertEquals("twin://compete?tab=friends", TwinFirebaseMessagingService.defaultDeepLinkFor("challenge_created"))
        assertEquals("twin://compete?tab=friends", TwinFirebaseMessagingService.defaultDeepLinkFor("gift_received"))
        assertEquals("twin://compete?tab=squads", TwinFirebaseMessagingService.defaultDeepLinkFor("squad"))
        assertEquals("twin://compete?tab=world", TwinFirebaseMessagingService.defaultDeepLinkFor("world_rank"))
    }

    @Test
    fun fcmServiceSanitizeDeepLink_allowsOnlyValidCompeteTabs() {
        assertEquals(
            "twin://compete?tab=squads",
            TwinFirebaseMessagingService.sanitizeDeepLink("twin://compete?tab=squads", "friend_request")
        )
        assertEquals(
            "twin://compete?tab=friends",
            TwinFirebaseMessagingService.sanitizeDeepLink("twin://compete?tab=friends&extra=ignored", "world_rank")
        )
        assertEquals(
            "twin://compete?tab=friends",
            TwinFirebaseMessagingService.sanitizeDeepLink("https://evil.example/phish", "gift_received")
        )
        assertEquals(
            "twin://compete?tab=squads",
            TwinFirebaseMessagingService.sanitizeDeepLink("twin://compete?tab=unknown", "squad")
        )
        assertEquals(
            "twin://compete?tab=friends",
            TwinFirebaseMessagingService.sanitizeDeepLink("   ", "challenge_created")
        )
    }

    @Test
    fun fakeAndUnavailableBackends_enforceFcmTokenLifecycleAndValidation() = runTest {
        val world = FakeSocialWorld()
        val store = InMemorySocialStore()
        val fake = FakeSocialBackend(store = store, world = world)
        fake.createProfile("PushHero", "orb_classic", localBestScore = 25, lifetimeRuns = 1).getOrThrow()
        val uid = fake.profile.value!!.uid

        // Valid token sync stores doc in private/fcm
        fake.syncFcmToken("token_abc_123").getOrThrow()
        assertEquals("token_abc_123", world.privateFcmByUid[uid]?.token)
        assertTrue((world.privateFcmByUid[uid]?.tzOffsetMinutes ?: 9999) in -840..840)

        // Overlong token rejected (rules parity)
        val tooLong = fake.syncFcmToken("x".repeat(513))
        assertTrue(tooLong.isFailure)
        assertEquals(SocialErrorReason.PERMISSION_DENIED, (tooLong.exceptionOrNull() as? SocialException)?.reason)

        // Sign out clears private/fcm token
        fake.signOutSocial().getOrThrow()
        assertNull(world.privateFcmByUid[uid])

        // Re-create and delete profile clears private/fcm token
        fake.createProfile("PushTwo", "orb_classic", localBestScore = 30, lifetimeRuns = 2).getOrThrow()
        val uid2 = fake.profile.value!!.uid
        fake.syncFcmToken("token_xyz").getOrThrow()
        assertNotNull(world.privateFcmByUid[uid2])
        fake.deleteProfile().getOrThrow()
        assertNull(world.privateFcmByUid[uid2])

        // Unavailable backend returns NETWORK_ERROR
        val unavailable = UnavailableSocialBackend(InMemorySocialStore())
        val res = unavailable.syncFcmToken("tok")
        assertTrue(res.isFailure)
        assertEquals(SocialErrorReason.NETWORK_ERROR, (res.exceptionOrNull() as? SocialException)?.reason)
    }
}
