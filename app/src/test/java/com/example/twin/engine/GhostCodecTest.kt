package com.example.twin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class GhostCodecTest {
    private fun roundTrip(src: DoubleArray): DoubleArray {
        val rec = GhostRecorder()
        for (v in src) rec.recordSample(v)
        return GhostRecorder.decode(rec.toByteArray())
    }

    @Test
    fun centreStartSineRoundTrips() {
        val src = DoubleArray(300) { 0.5 + 0.4 * sin(it / 9.0) }
        val dec = roundTrip(src)
        assertEquals(300, dec.size)
        for (i in src.indices) assertEquals("sample $i", src[i], dec[i], 1.0 / 65535.0 + 1e-9)
    }

    @Test
    fun extremesAndJumpsRoundTrip() {
        val src = doubleArrayOf(0.0, 1.0, 0.0, 1.0, 0.25, 0.75, 1.0, 0.0, 0.5)
        val dec = roundTrip(src)
        assertEquals(src.size, dec.size)
        for (i in src.indices) assertEquals(src[i], dec[i], 1.0 / 65535.0 + 1e-9)
    }

    @Test
    fun fullNinetySecondRunFitsAndRoundTrips() {
        val n = Config.GHOST_MAX_SEC * Config.GHOST_SAMPLE_HZ
        val src = DoubleArray(n) { (it % 97) / 96.0 }
        val dec = roundTrip(src)
        assertEquals(n, dec.size)
        assertEquals(src[n - 1], dec[n - 1], 1.0 / 65535.0 + 1e-9)
    }

    @Test
    fun legacyOrGarbageBlobIsIgnoredNotCrashing() {
        assertEquals(0, GhostRecorder.decode(null).size)
        assertEquals(0, GhostRecorder.decode(ByteArray(0)).size)
        assertEquals(0, GhostRecorder.decode(ByteArray(10) { 1 }).size)
        assertEquals(0, GhostRecorder.decode(byteArrayOf(0x42, 0x00, 0x10)).size)
    }

    @Test
    fun ghostPlayerFollowsRecordedPathWithoutLag() {
        val rec = GhostRecorder()
        for (i in 0 until 40) rec.recordSample(if (i < 20) 0.2 else 0.8)
        val p = GhostPlayer()
        p.load(rec.toByteArray())
        for (t in 1L..200L) p.step(t, true)
        assertTrue(p.u > 0.7)
    }
}
