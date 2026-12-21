package com.example.twin.platform.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import com.example.R
import java.io.File
import java.io.FileOutputStream

sealed interface ShareCardSpec {
    val fileSlug: String

    data class ScoreCard(
        val score: Int,
        val bestScore: Int = score,
        val playerName: String? = null
    ) : ShareCardSpec {
        override val fileSlug: String = "score_${score.coerceAtLeast(0)}"
    }

    data class ChallengeCard(
        val targetScore: Int,
        val code: String,
        val fromName: String? = null
    ) : ShareCardSpec {
        override val fileSlug: String = "challenge_${sanitizeSlug(code)}"
    }

    data class FriendInviteCard(
        val playerName: String,
        val friendCode: String,
        val bestScore: Int
    ) : ShareCardSpec {
        override val fileSlug: String = "friend_${sanitizeSlug(friendCode)}"
    }

    data class SquadInviteCard(
        val squadName: String,
        val squadCode: String,
        val memberCount: Int
    ) : ShareCardSpec {
        override val fileSlug: String = "squad_${sanitizeSlug(squadCode)}"
    }
}

private fun sanitizeSlug(raw: String): String =
    raw.uppercase().replace(Regex("[^A-Z0-9_-]"), "").take(24).ifBlank { "card" }

object ShareCardRenderer {
    const val CARD_WIDTH = 1080
    const val CARD_HEIGHT = 1350
    private const val SHARES_SUBDIR = "shares"
    private const val MAX_CACHED_FILES = 10

    // Fixed neo-brutalist export card palette matching Twin's frozen light look.
    private const val COLOR_LANE_LEFT = 0xFFFFF4EF.toInt()
    private const val COLOR_LANE_RIGHT = 0xFFF1F5FF.toInt()
    private const val COLOR_CARD = 0xFFFFFFFF.toInt()
    private const val COLOR_INK = 0xFF141418.toInt()
    private const val COLOR_MUTED = 0xFF52525B.toInt()
    private const val COLOR_ORANGE = 0xFFFF5A2E.toInt()
    private const val COLOR_BLUE = 0xFF2563EB.toInt()
    private const val COLOR_WHITE = 0xFFFFFFFF.toInt()
    private const val COLOR_BADGE_BG = 0xFFF4F4F5.toInt()

    fun renderBitmap(context: Context, spec: ShareCardSpec): Bitmap {
        val bitmap = Bitmap.createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBackground(canvas)
        drawBrandHeader(canvas, context)

        val cardRect = RectF(84f, 250f, CARD_WIDTH - 84f, CARD_HEIGHT - 170f)
        drawShadowCard(canvas, cardRect, 36f)

        val contentPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        when (spec) {
            is ShareCardSpec.ScoreCard -> drawScoreContent(canvas, context, cardRect, contentPaint, spec)
            is ShareCardSpec.ChallengeCard -> drawChallengeContent(canvas, context, cardRect, contentPaint, spec)
            is ShareCardSpec.FriendInviteCard -> drawFriendContent(canvas, context, cardRect, contentPaint, spec)
            is ShareCardSpec.SquadInviteCard -> drawSquadContent(canvas, context, cardRect, contentPaint, spec)
        }

        drawFooter(canvas, context)
        return bitmap
    }

    fun renderToCacheFile(context: Context, spec: ShareCardSpec): File {
        val dir = File(context.cacheDir, SHARES_SUBDIR).apply { mkdirs() }
        pruneOldFiles(dir)
        val outFile = File(dir, "twin_${spec.fileSlug}.png")
        val bitmap = renderBitmap(context, spec)
        try {
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 92, fos)
                fos.flush()
            }
        } finally {
            bitmap.recycle()
        }
        return outFile
    }

    private fun pruneOldFiles(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.extension.equals("png", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        files.drop(MAX_CACHED_FILES - 1).forEach { runCatching { it.delete() } }
    }

    private fun drawBackground(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val mid = CARD_WIDTH / 2f
        paint.color = COLOR_LANE_LEFT
        canvas.drawRect(0f, 0f, mid, CARD_HEIGHT.toFloat(), paint)
        paint.color = COLOR_LANE_RIGHT
        canvas.drawRect(mid, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(), paint)

        // Subtle vertical lane tracks
        paint.color = COLOR_ORANGE
        paint.alpha = 26
        canvas.drawRect(mid * 0.48f - 4f, 0f, mid * 0.48f + 4f, CARD_HEIGHT.toFloat(), paint)
        paint.color = COLOR_BLUE
        paint.alpha = 26
        canvas.drawRect(mid + mid * 0.52f - 4f, 0f, mid + mid * 0.52f + 4f, CARD_HEIGHT.toFloat(), paint)

        // Center divider
        paint.alpha = 255
        paint.color = COLOR_INK
        paint.strokeWidth = 6f
        canvas.drawLine(mid, 0f, mid, CARD_HEIGHT.toFloat(), paint)
    }

    private fun drawBrandHeader(canvas: Canvas, context: Context) {
        val mid = CARD_WIDTH / 2f
        val cy = 148f
        val orbR = 46f

        drawOrb(canvas, mid - 190f, cy, orbR, COLOR_ORANGE)
        drawOrb(canvas, mid + 190f, cy, orbR, COLOR_BLUE)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textAlign = Paint.Align.CENTER
            textSize = 96f
            letterSpacing = 0.08f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val appName = context.getString(R.string.app_name).uppercase()
        canvas.drawText(appName, mid, cy + 32f, titlePaint)
    }

    private fun drawOrb(canvas: Canvas, cx: Float, cy: Float, radius: Float, fillColor: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = COLOR_INK
        canvas.drawCircle(cx + 6f, cy + 8f, radius, paint)

        paint.color = fillColor
        canvas.drawCircle(cx, cy, radius, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.color = COLOR_INK
        canvas.drawCircle(cx, cy, radius, paint)

        paint.style = Paint.Style.FILL
        paint.color = COLOR_WHITE
        paint.alpha = 215
        canvas.drawCircle(cx - radius * 0.30f, cy - radius * 0.30f, radius * 0.22f, paint)
        paint.alpha = 255
    }

    private fun drawShadowCard(canvas: Canvas, rect: RectF, radius: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val shadowRect = RectF(rect).apply { offset(14f, 16f) }
        paint.color = COLOR_INK
        canvas.drawRoundRect(shadowRect, radius, radius, paint)

        paint.color = COLOR_CARD
        canvas.drawRoundRect(rect, radius, radius, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 8f
        paint.color = COLOR_INK
        canvas.drawRoundRect(rect, radius, radius, paint)
    }

    private fun drawPill(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        text: String,
        bgColor: Int,
        textColor: Int = COLOR_WHITE,
        textSize: Float = 40f,
        horizontalPadding: Float = 46f,
        height: Float = 86f
    ) {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            this.textSize = textSize
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.05f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val maxTextWidth = CARD_WIDTH - 280f
        val clipped = TextUtils.ellipsize(text, tp, maxTextWidth, TextUtils.TruncateAt.END).toString()
        val width = (tp.measureText(clipped) + horizontalPadding * 2f).coerceAtLeast(240f)
        val rect = RectF(cx - width / 2f, cy - height / 2f, cx + width / 2f, cy + height / 2f)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val shadow = RectF(rect).apply { offset(8f, 8f) }
        paint.color = COLOR_INK
        canvas.drawRoundRect(shadow, height / 2f, height / 2f, paint)

        paint.color = bgColor
        canvas.drawRoundRect(rect, height / 2f, height / 2f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.color = COLOR_INK
        canvas.drawRoundRect(rect, height / 2f, height / 2f, paint)

        val baseline = cy - (tp.descent() + tp.ascent()) / 2f
        canvas.drawText(clipped, cx, baseline, tp)
    }

    private fun drawScoreContent(
        canvas: Canvas,
        context: Context,
        card: RectF,
        paint: TextPaint,
        spec: ShareCardSpec.ScoreCard
    ) {
        val cx = card.centerX()
        drawPill(canvas, cx, card.top + 115f, context.getString(R.string.share_card_score_heading), COLOR_ORANGE)

        paint.color = COLOR_INK
        paint.textSize = 260f
        canvas.drawText(spec.score.coerceAtLeast(0).toString(), cx, card.centerY() + 35f, paint)

        val best = maxOf(spec.bestScore, spec.score).coerceAtLeast(0)
        drawPill(
            canvas,
            cx,
            card.centerY() + 170f,
            context.getString(R.string.share_card_best_label, best),
            COLOR_BLUE
        )

        spec.playerName?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
            paint.color = COLOR_MUTED
            paint.textSize = 44f
            val clipped = TextUtils.ellipsize(name, paint, card.width() - 96f, TextUtils.TruncateAt.END).toString()
            canvas.drawText(clipped, cx, card.bottom - 95f, paint)
        }
    }

    private fun drawChallengeContent(
        canvas: Canvas,
        context: Context,
        card: RectF,
        paint: TextPaint,
        spec: ShareCardSpec.ChallengeCard
    ) {
        val cx = card.centerX()
        drawPill(canvas, cx, card.top + 115f, context.getString(R.string.share_card_challenge_heading), COLOR_ORANGE)

        paint.color = COLOR_INK
        paint.textSize = 240f
        canvas.drawText(spec.targetScore.coerceAtLeast(0).toString(), cx, card.centerY() + 10f, paint)

        drawCodeBox(
            canvas = canvas,
            cx = cx,
            topY = card.centerY() + 95f,
            label = context.getString(R.string.share_card_code_label),
            code = spec.code,
            accentColor = COLOR_BLUE
        )

        spec.fromName?.trim()?.takeIf { it.isNotEmpty() }?.let { from ->
            paint.color = COLOR_MUTED
            paint.textSize = 42f
            val clipped = TextUtils.ellipsize(from, paint, card.width() - 96f, TextUtils.TruncateAt.END).toString()
            canvas.drawText(clipped, cx, card.bottom - 72f, paint)
        }
    }

    private fun drawFriendContent(
        canvas: Canvas,
        context: Context,
        card: RectF,
        paint: TextPaint,
        spec: ShareCardSpec.FriendInviteCard
    ) {
        val cx = card.centerX()
        drawPill(canvas, cx, card.top + 115f, context.getString(R.string.share_card_friend_heading), COLOR_BLUE)

        val displayName = spec.playerName.trim().ifBlank { context.getString(R.string.app_name) }
        paint.color = COLOR_INK
        paint.textSize = 86f
        val clippedName = TextUtils.ellipsize(displayName, paint, card.width() - 96f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(clippedName, cx, card.top + 310f, paint)

        drawPill(
            canvas,
            cx,
            card.top + 425f,
            context.getString(R.string.share_card_best_label, spec.bestScore.coerceAtLeast(0)),
            COLOR_ORANGE,
            textSize = 38f,
            height = 78f
        )

        drawCodeBox(
            canvas = canvas,
            cx = cx,
            topY = card.top + 530f,
            label = context.getString(R.string.share_card_code_label),
            code = spec.friendCode,
            accentColor = COLOR_BLUE
        )
    }

    private fun drawSquadContent(
        canvas: Canvas,
        context: Context,
        card: RectF,
        paint: TextPaint,
        spec: ShareCardSpec.SquadInviteCard
    ) {
        val cx = card.centerX()
        drawPill(canvas, cx, card.top + 115f, context.getString(R.string.share_card_squad_heading), COLOR_BLUE)

        paint.color = COLOR_INK
        paint.textSize = 82f
        val clippedSquad = TextUtils.ellipsize(spec.squadName.trim(), paint, card.width() - 96f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(clippedSquad, cx, card.top + 310f, paint)

        drawPill(
            canvas,
            cx,
            card.top + 425f,
            context.getString(R.string.share_card_squad_members, spec.memberCount.coerceAtLeast(1)),
            COLOR_ORANGE,
            textSize = 36f,
            height = 78f
        )

        drawCodeBox(
            canvas = canvas,
            cx = cx,
            topY = card.top + 530f,
            label = context.getString(R.string.share_card_code_label),
            code = spec.squadCode,
            accentColor = COLOR_ORANGE
        )
    }

    private fun drawCodeBox(
        canvas: Canvas,
        cx: Float,
        topY: Float,
        label: String,
        code: String,
        accentColor: Int
    ) {
        val box = RectF(cx - 330f, topY, cx + 330f, topY + 210f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_BADGE_BG
        }
        canvas.drawRoundRect(box, 26f, 26f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.color = accentColor
        canvas.drawRoundRect(box, 26f, 26f, paint)

        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = COLOR_MUTED
            textSize = 34f
            letterSpacing = 0.14f
        }
        canvas.drawText(label.uppercase(), cx, topY + 62f, tp)

        tp.color = COLOR_INK
        tp.textSize = 70f
        tp.letterSpacing = 0.06f
        val clippedCode = TextUtils.ellipsize(code.uppercase(), tp, box.width() - 48f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(clippedCode, cx, topY + 158f, tp)
    }

    private fun drawFooter(canvas: Canvas, context: Context) {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textAlign = Paint.Align.CENTER
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(
            context.getString(R.string.share_card_tagline),
            CARD_WIDTH / 2f,
            CARD_HEIGHT - 86f,
            tp
        )
    }
}

object ShareCardLauncher {
    fun authority(context: Context): String = "${context.packageName}.fileprovider"

    fun buildShareIntent(
        context: Context,
        spec: ShareCardSpec,
        message: String
    ): Intent {
        val pngResult = runCatching {
            val file = ShareCardRenderer.renderToCacheFile(context, spec)
            FileProvider.getUriForFile(context, authority(context), file)
        }
        val uri = pngResult.getOrNull()
        return if (uri != null) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, message)
                clipData = ClipData.newRawUri("Twin Share Card", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
            }
        }
    }

    fun share(
        context: Context,
        spec: ShareCardSpec,
        message: String,
        chooserTitle: String
    ) {
        val intent = buildShareIntent(context, spec, message)
        runCatching {
            context.startActivity(Intent.createChooser(intent, chooserTitle))
        }
    }
}
