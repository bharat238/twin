package com.example.twin.platform.notifications

import android.content.Context
import com.example.R

/**
 * Debug-only helper for posting a local test notification.
 * Kept in src/debug so release builds contain neither the code nor the strings.
 */
object DebugNotificationHelper {
    fun postTestNotification(context: Context): Boolean {
        val candidate = ReminderCandidate(
            kind = ReminderKind.CHALLENGE_EXPIRING,
            channel = ReminderChannel.CHALLENGES,
            title = context.getString(R.string.notif_test_title),
            body = context.getString(R.string.notif_test_body),
            deepLinkUri = "twin://compete?tab=friends"
        )
        return TwinNotificationHelper.postReminder(context, candidate)
    }
}
