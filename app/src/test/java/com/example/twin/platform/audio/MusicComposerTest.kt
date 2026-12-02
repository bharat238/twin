package com.example.twin.platform.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class MusicComposerTest {

    @Test
    fun `stereo loop has exact length, stereo separation, healthy dynamics, and seamless boundary`() {
        val pcm = MusicComposer.composeInterleavedStereo()
        assertEquals(MusicComposer.TOTAL_FRAMES * 2, pcm.size)

        var sumSq = 0.0
        var peak = 0
        var diffCount = 0
        for (i in 0 until MusicComposer.TOTAL_FRAMES) {
            val l = pcm[i * 2].toInt()
            val r = pcm[i * 2 + 1].toInt()
            val al = abs(l)
            val ar = abs(r)
            if (al > peak) peak = al
            if (ar > peak) peak = ar
            if (l != r) diffCount++
            sumSq += l.toDouble() * l + r.toDouble() * r
        }

        val rms = sqrt(sumSq / pcm.size)
        assertTrue("Peak should stay cleanly below clipping, got $peak", peak in 12000..26000)
        assertTrue("RMS should be audible and balanced, got $rms", rms > 1500.0)
        assertTrue("Stereo track should have L/R stereo width", diffCount > MusicComposer.TOTAL_FRAMES / 2)

        // Seamless loop wrap check between final frame and frame 0
        val wrapDeltaL = abs(pcm[0].toInt() - pcm[(MusicComposer.TOTAL_FRAMES - 1) * 2].toInt())
        val wrapDeltaR = abs(pcm[1].toInt() - pcm[(MusicComposer.TOTAL_FRAMES - 1) * 2 + 1].toInt())
        assertTrue("Left loop boundary click too large: $wrapDeltaL", wrapDeltaL < 1500)
        assertTrue("Right loop boundary click too large: $wrapDeltaR", wrapDeltaR < 1500)
    }
}
