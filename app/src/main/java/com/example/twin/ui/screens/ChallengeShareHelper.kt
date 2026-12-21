package com.example.twin.ui.screens

import android.content.Context
import com.example.BuildConfig
import com.example.R
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.platform.share.ShareCardLauncher
import com.example.twin.platform.share.ShareCardSpec
import com.example.twin.platform.social.SocialBackend
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

fun shareChallengeRecord(context: Context, record: ChallengeRecord) {
    val link = CodeUtils.buildChallengeShareLink(BuildConfig.APPLICATION_ID, record.code)
    val msg = if (record.fromName.isNotBlank()) {
        context.getString(
            R.string.friend_share_message_with_score,
            record.targetScore,
            record.code,
            link,
            record.fromName
        )
    } else {
        context.getString(
            R.string.challenge_share_message,
            record.targetScore,
            record.code,
            link
        )
    }
    ShareCardLauncher.share(
        context = context,
        spec = ShareCardSpec.ChallengeCard(
            targetScore = record.targetScore,
            code = record.code,
            fromName = record.fromName.takeIf { it.isNotBlank() }
        ),
        message = msg,
        chooserTitle = context.getString(R.string.challenge_screen_title)
    )
}

suspend fun createOrReuseAndShareChallenge(
    context: Context,
    socialBackend: SocialBackend,
    score: Int,
    timeoutMs: Long = 10_000L
): Result<ChallengeRecord> {
    return try {
        val result = withTimeout(timeoutMs) {
            socialBackend.createOrReuseChallenge(score)
        }
        result.onSuccess { record ->
            shareChallengeRecord(context, record)
        }
        result
    } catch (_: TimeoutCancellationException) {
        Result.failure(
            SocialException(
                SocialErrorReason.NETWORK_ERROR,
                context.getString(R.string.menu_challenge_sub_offline)
            )
        )
    }
}
