package com.example.twin.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.twin.platform.share.ShareCardLauncher
import com.example.twin.platform.share.ShareCardRenderer
import com.example.twin.platform.share.ShareCardSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ShareCardRendererTest {

    @Test
    fun `renders 1080x1350 PNG files for all four card types`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val specs = listOf(
            ShareCardSpec.ScoreCard(score = 42, bestScore = 88, playerName = "Aarav"),
            ShareCardSpec.ChallengeCard(targetScore = 55, code = "TW-CH-AB12", fromName = "Maya"),
            ShareCardSpec.FriendInviteCard(playerName = "VeryLongPlayerNicknameForClip", friendCode = "TW-123456", bestScore = 99),
            ShareCardSpec.SquadInviteCard(squadName = "Night Runners Club", squadCode = "TW-SQ77", memberCount = 12)
        )
        val pngMagic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        specs.forEach { spec ->
            val bmp = ShareCardRenderer.renderBitmap(context, spec)
            assertEquals(ShareCardRenderer.CARD_WIDTH, bmp.width)
            assertEquals(ShareCardRenderer.CARD_HEIGHT, bmp.height)
            bmp.recycle()

            val file = ShareCardRenderer.renderToCacheFile(context, spec)
            assertTrue("Expected PNG file to exist: ${file.path}", file.exists())
            assertTrue("Expected non-empty PNG: ${file.length()}", file.length() > 1000L)
            val header = file.readBytes().copyOf(8)
            assertTrue("Expected valid PNG signature for ${spec.fileSlug}", header.contentEquals(pngMagic))
            assertEquals("shares", file.parentFile?.name)
        }
    }

    @Test
    fun `prunes old cached share PNG files to keep cache bounded`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = File(context.cacheDir, "shares").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        repeat(14) { idx ->
            val f = File(dir, "old_$idx.png").apply { writeText("x") }
            f.setLastModified(1_000L + idx * 100L)
        }
        ShareCardRenderer.renderToCacheFile(context, ShareCardSpec.ScoreCard(score = 77))
        val remaining = dir.listFiles { f -> f.extension == "png" }?.size ?: 0
        assertTrue("Expected <= 10 cached share PNGs, found $remaining", remaining <= 10)
    }

    @Test
    fun `buildShareIntent creates image png ACTION_SEND with FileProvider URI and caption text`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val msg = "Beat my score of 44! Code TW-CH-99AA"
        val intent = ShareCardLauncher.buildShareIntent(
            context = context,
            spec = ShareCardSpec.ChallengeCard(targetScore = 44, code = "TW-CH-99AA", fromName = "Tester"),
            message = msg
        )

        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("image/png", intent.type)
        assertEquals(msg, intent.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue((intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assertNotNull(intent.clipData)

        @Suppress("DEPRECATION")
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        assertNotNull("Expected EXTRA_STREAM URI", uri)
        assertEquals("content", uri?.scheme)
        assertEquals(ShareCardLauncher.authority(context), uri?.authority)
    }

    @Test
    fun `FileProvider is registered non-exported with grantUriPermissions true`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val providerInfo = context.packageManager.resolveContentProvider(
            ShareCardLauncher.authority(context),
            0
        )
        assertNotNull("Expected FileProvider registered for ${ShareCardLauncher.authority(context)}", providerInfo)
        assertFalse("FileProvider must not be exported", providerInfo!!.exported)
        assertTrue("FileProvider must grant temporary URI permissions", providerInfo.grantUriPermissions)
    }
}
