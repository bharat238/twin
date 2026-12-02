package com.example.twin.platform.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.example.R
import com.example.twin.engine.Config
import com.example.twin.engine.GameMode
import com.example.twin.engine.SeedCode
import java.io.File
import java.io.FileOutputStream

/**
 * Generates a branded PNG result card via Android Canvas and opens the system share sheet
 * with a FileProvider content Uri (F7).
 */
class ShareManager(private val context: Context) {

    fun shareResult(
        mode: GameMode,
        score: Int,
        seed: Int,
        deathLane: Int,
        deathX: Double
    ) {
        val code = SeedCode.encode(seed, mode)
        val storeUrl = "https://play.google.com/store/apps/details?id=${context.packageName}"
        val shareText = context.getString(R.string.share_message, score, mode.name, code, storeUrl)

        val bitmap = renderResultCard(mode, score, code, deathLane, deathX)
        val uri = runCatching {
            val dir = File(context.cacheDir, "shares").apply { mkdirs() }
            val file = File(dir, "twin_score_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_TEXT, shareText)
            if (uri != null) {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                type = "text/plain"
            }
        }
        val chooser = Intent.createChooser(sendIntent, context.getString(R.string.share_chooser_title)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    private fun renderResultCard(
        mode: GameMode,
        score: Int,
        seedCode: String,
        deathLane: Int,
        deathX: Double
    ): Bitmap {
        val w = 720
        val h = 440
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val ink = Color.parseColor("#1B1F2A")

        c.drawColor(Color.parseColor("#F2F4F7"))
        val lanePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        lanePaint.color = Color.parseColor("#FFE9A6")
        c.drawRect(24f, 24f, w / 2f, h - 24f, lanePaint)
        lanePaint.color = Color.parseColor("#CADBFF")
        c.drawRect(w / 2f, 24f, w - 24f, h - 24f, lanePaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            style = Paint.Style.STROKE
            strokeWidth = 8f
        }
        c.drawRoundRect(RectF(24f, 24f, w - 24f, h - 24f), 28f, 28f, borderPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        textPaint.textSize = 36f
        c.drawText("TWIN · ${mode.name}", w / 2f, 92f, textPaint)

        textPaint.textSize = 128f
        c.drawText(score.toString(), w / 2f, 238f, textPaint)

        textPaint.textSize = 30f
        c.drawText("SEED: $seedCode", w / 2f, 306f, textPaint)

        // Draw death spot marker in miniature
        val markerX = 24f + ((deathX / Config.W).toFloat().coerceIn(0f, 1f)) * (w - 48f)
        val markerY = 366f
        val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (deathLane == 0) Color.parseColor("#FF5A2E") else Color.parseColor("#2740FF")
        }
        c.drawCircle(markerX, markerY, 14f, orbPaint)
        c.drawCircle(markerX, markerY, 14f, borderPaint.apply { strokeWidth = 4f })

        return bmp
    }
}
