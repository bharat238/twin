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
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object TwinNotificationHelper {

    const val CHANNEL_CHALLENGES = "twin_challenges"
    const val CHANNEL_REMINDERS = "twin_reminders"
    const val EXTRA_FROM_NOTIFICATION = "twin_from_notification"
    private const val NOTIFICATION_ID_PRIMARY = 4101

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
        val remindersChannel = NotificationChannel(
            CHANNEL_REMINDERS,
            context.getString(R.string.notif_channel_reminders),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notif_channel_reminders_desc)
        }
        nm.createNotificationChannel(challengesChannel)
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

    fun postReminder(context: Context, candidate: ReminderCandidate): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannels(context)

        val channelId = when (candidate.channel) {
            ReminderChannel.CHALLENGES -> CHANNEL_CHALLENGES
            ReminderChannel.REMINDERS -> CHANNEL_REMINDERS
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(candidate.deepLinkUri)
            putExtra(EXTRA_FROM_NOTIFICATION, true)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_PRIMARY,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(candidate.title)
            .setContentText(candidate.body)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(
                if (candidate.channel == ReminderChannel.CHALLENGES) {
                    NotificationCompat.PRIORITY_DEFAULT
                } else {
                    NotificationCompat.PRIORITY_LOW
                }
            )
            .build()

        return runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_PRIMARY, notification)
            true
        }.getOrDefault(false)
    }
}
