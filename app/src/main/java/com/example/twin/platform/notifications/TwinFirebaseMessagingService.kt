package com.example.twin.platform.notifications

import com.example.TwinApplication
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Optional Firebase Cloud Messaging receiver (active only when Firebase + Cloud Functions are
 * deployed by the owner on the Blaze plan). Never shows pushes during quiet hours or when the
 * corresponding local preference toggle is disabled.
 */
class TwinFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val app = applicationContext as? TwinApplication ?: return
        if (token.isBlank()) return
        app.container.appScope.launch {
            app.container.socialBackend.syncFcmToken(token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val app = applicationContext as? TwinApplication ?: return
        val data = message.data
        val type = data["type"].orEmpty().lowercase()
        val deepLink = sanitizeDeepLink(data["deepLink"], type)
        val title = message.notification?.title ?: data["title"].orEmpty()
        val body = message.notification?.body ?: data["body"].orEmpty()
        if (title.isBlank() || body.isBlank()) return

        app.container.appScope.launch {
            val state = app.container.socialStore.current()
            if (!state.notificationsEnabled) return@launch
            val nowMs = System.currentTimeMillis()
            val localHour = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), ZoneId.systemDefault()).hour
            if (TwinReminderPolicy.isQuietHour(localHour)) return@launch

            val channel = channelForType(type)
            val allowedByCategory = when (channel) {
                ReminderChannel.CHALLENGES -> state.notifyChallenges
                ReminderChannel.FRIENDS -> state.notifyFriendsSquads
                ReminderChannel.REMINDERS -> state.notifyFriendsSquads || state.notifyWorldRank
            }
            if (!allowedByCategory) return@launch

            TwinNotificationHelper.postReminder(
                context = applicationContext,
                candidate = ReminderCandidate(
                    kind = kindForType(type),
                    channel = channel,
                    title = title,
                    body = body,
                    deepLinkUri = deepLink
                )
            )
        }
    }

    companion object {
        val ALLOWED_COMPETE_TABS: Set<String> = setOf("world", "friends", "squads")

        fun channelForType(type: String): ReminderChannel = when (type.lowercase()) {
            "challenge", "challenge_created" -> ReminderChannel.CHALLENGES
            "friend_request", "friend_accepted", "friend_passed", "gift_received" -> ReminderChannel.FRIENDS
            else -> ReminderChannel.REMINDERS
        }

        fun kindForType(type: String): ReminderKind = when (type.lowercase()) {
            "challenge", "challenge_created" -> ReminderKind.CHALLENGE_EXPIRING
            "friend_request" -> ReminderKind.FRIEND_REQUESTS_WAITING
            "friend_passed" -> ReminderKind.FRIEND_PASSED
            "gift_received" -> ReminderKind.GIFT_RECEIVED
            "world_rank" -> ReminderKind.WORLD_RANK
            else -> ReminderKind.FRIEND_REQUESTS_WAITING
        }

        fun defaultDeepLinkFor(type: String): String = when (type.lowercase()) {
            "challenge", "challenge_created", "friend_request", "friend_accepted", "friend_passed", "gift_received" ->
                "twin://compete?tab=friends"
            "squad" -> "twin://compete?tab=squads"
            else -> "twin://compete?tab=world"
        }

        fun sanitizeDeepLink(raw: String?, type: String): String {
            val candidate = raw?.trim().orEmpty()
            if (candidate.isEmpty()) return defaultDeepLinkFor(type)
            val parsed = runCatching { android.net.Uri.parse(candidate) }.getOrNull()
                ?: return defaultDeepLinkFor(type)
            val scheme = parsed.scheme?.lowercase()
            val host = parsed.host?.lowercase()
            val tab = parsed.getQueryParameter("tab")?.lowercase()
            return if (scheme == "twin" && host == "compete" && tab in ALLOWED_COMPETE_TABS) {
                "twin://compete?tab=$tab"
            } else {
                defaultDeepLinkFor(type)
            }
        }
    }
}
