package com.example.twin.engine

import com.example.twin.domain.usecase.DailySchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class SeedCodeTest {
    @Test
    fun everyModeAndRandomSeedRoundTrips() {
        val rnd = Random(42)
        for (mode in GameMode.entries) {
            repeat(20_000) {
                val seed = rnd.nextInt()
                val code = SeedCode.encode(seed, mode)
                assertEquals(7, code.length)
                val d = SeedCode.decode(code)
                assertNotNull("code=$code", d)
                assertEquals("seed $seed mode $mode", seed, d!!.first)
                assertEquals(mode, d.second)
            }
        }
    }

    @Test
    fun edgeSeeds() {
        for (s in intArrayOf(0, 1, -1, Int.MAX_VALUE, Int.MIN_VALUE, 1 shl 28, 1 shl 29, (1 shl 30) - 1, 0x5457494E)) {
            val d = SeedCode.decode(SeedCode.encode(s, GameMode.DAILY))!!
            assertEquals(s, d.first)
            assertEquals(GameMode.DAILY, d.second)
        }
    }

    @Test
    fun lookalikeLettersAndCase() {
        val code = SeedCode.encode(123456789, GameMode.CLASSIC)
        assertEquals(SeedCode.decode(code), SeedCode.decode(" " + code.lowercase() + " "))
        assertEquals(SeedCode.decode("0000000"), SeedCode.decode("OOOOOOO"))
        assertEquals(SeedCode.decode("1111111"), SeedCode.decode("IIILLL1"))
    }

    @Test
    fun invalidInputs() {
        assertNull(SeedCode.decode(""))
        assertNull(SeedCode.decode("SHORT"))
        assertNull(SeedCode.decode("ABCDEF"))
        assertNull(SeedCode.decode("!!!!!!!"))
        assertNull(SeedCode.decode("ABCDEFGH"))
        assertNull(SeedCode.decode("UUUUUUU"))
    }

    @Test
    fun dailySeedRoundTrips() {
        val seed = DailySchedule.seedForDay("2026-12-03")
        val d = SeedCode.decode(SeedCode.encode(seed, GameMode.DAILY))!!
        assertEquals(seed, d.first)
    }
}
