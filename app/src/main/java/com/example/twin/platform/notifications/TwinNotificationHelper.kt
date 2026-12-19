package com.example.twin.platform.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.util.TimeZone

object TwinNotificationHelper {

    const val CHANNEL_CHALLENGES = "twin_challenges"
    const val CHANNEL_FRIENDS = "twin_friends"
    const val CHANNEL_REMINDERS = "twin_reminders"
    const val EXTRA_FROM_NOTIFICATION = "twin_from_notification"
    const val EXTRA_DEEP_LINK = "deepLink"
    const val EXTRA_CHANNEL_TAG = "twin_channel_tag"

    const val NOTIFICATION_ID_CHALLENGES = 4101
    const val NOTIFICATION_ID_FRIENDS = 4102
    const val NOTIFICATION_ID_REMINDERS = 4103
    const val MAX_DENIALS_BEFORE_SETTINGS_ONLY = 2

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val challengesChannel = NotificationChannel(
            CHANNEL_CHALLENGES,
            context.getString(R.string.notif_channel_challenges),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_challenges_desc)
        }
        val friendsChannel = NotificationChannel(
            CHANNEL_FRIENDS,
            context.getString(R.string.notif_channel_friends),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_friends_desc)
        }
        val remindersChannel = NotificationChannel(
            CHANNEL_REMINDERS,
            context.getString(R.string.notif_channel_reminders),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notif_channel_reminders_desc)
        }
        nm.createNotificationChannel(challengesChannel)
        nm.createNotificationChannel(friendsChannel)
        nm.createNotificationChannel(remindersChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun shouldShowSystemPermissionPrompt(
        deniedCount: Int,
        hasPermission: Boolean,
        isTiramisuPlus: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    ): Boolean = isTiramisuPlus && !hasPermission && deniedCount < MAX_DENIALS_BEFORE_SETTINGS_ONLY

    fun openAppNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun currentTzOffsetMinutes(nowMs: Long = System.currentTimeMillis()): Int {
        val offsetMs = TimeZone.getDefault().getOffset(nowMs)
        return (offsetMs / 60_000).coerceIn(-840, 840)
    }

    fun channelIdFor(channel: ReminderChannel): String = when (channel) {
        ReminderChannel.CHALLENGES -> CHANNEL_CHALLENGES
        ReminderChannel.FRIENDS -> CHANNEL_FRIENDS
        ReminderChannel.REMINDERS -> CHANNEL_REMINDERS
    }

    fun notificationIdFor(channel: ReminderChannel): Int = when (channel) {
        ReminderChannel.CHALLENGES -> NOTIFICATION_ID_CHALLENGES
        ReminderChannel.FRIENDS -> NOTIFICATION_ID_FRIENDS
        ReminderChannel.REMINDERS -> NOTIFICATION_ID_REMINDERS
    }

    fun postReminder(context: Context, candidate: ReminderCandidate): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannels(context)

        val channelId = channelIdFor(candidate.channel)
        val notificationId = notificationIdFor(candidate.channel)
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(candidate.deepLinkUri)
            putExtra(EXTRA_FROM_NOTIFICATION, true)
            putExtra(EXTRA_CHANNEL_TAG, candidate.channel.name)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val priority = when (candidate.channel) {
            ReminderChannel.CHALLENGES, ReminderChannel.FRIENDS -> NotificationCompat.PRIORITY_DEFAULT
            ReminderChannel.REMINDERS -> NotificationCompat.PRIORITY_LOW
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(candidate.title)
            .setContentText(candidate.body)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(priority)
            .build()

        return runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            true
        }.getOrDefault(false)
    }

    fun postTestNotification(context: Context): Boolean {
        val candidate = ReminderCandidate(
            kind = ReminderKind.CHALLENGE_EXPIRING,
            channel = ReminderChannel.CHALLENGES,
            title = context.getString(R.string.notif_test_title),
            body = context.getString(R.string.notif_test_body),
            deepLinkUri = "twin://compete?tab=friends"
        )
        return postReminder(context, candidate)
    }

    fun cancelChannelNotification(context: Context, channel: ReminderChannel) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationIdFor(channel))
        }
    }

    fun cancelChallengeNotification(context: Context) = cancelChannelNotification(context, ReminderChannel.CHALLENGES)

    fun cancelFriendNotification(context: Context) = cancelChannelNotification(context, ReminderChannel.FRIENDS)

    fun cancelRemindersNotification(context: Context) = cancelChannelNotification(context, ReminderChannel.REMINDERS)

    fun cancelAllSocialNotifications(context: Context) {
        cancelChallengeNotification(context)
        cancelFriendNotification(context)
        cancelRemindersNotification(context)
    }
}
