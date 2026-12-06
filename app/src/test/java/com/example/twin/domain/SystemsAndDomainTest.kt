package com.example.twin.domain

import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.usecase.ComputeCoins
import com.example.twin.engine.SyncSystem
import com.example.twin.engine.ZoneId
import com.example.twin.engine.ZoneSystem
import com.example.twin.ui.theme.BoardPalettes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemsAndDomainTest {

    @Test
    fun `sync system transitions, resets, and maps multipliers`() {
        val sync = SyncSystem()
        assertEquals(0, sync.level)
        assertEquals(1.0, sync.coinMultiplier(), 1e-6)

        assertTrue(sync.onPass(true))
        assertEquals(1, sync.level)
        assertEquals(1.25, sync.coinMultiplier(), 1e-6)

        repeat(4) { sync.onPass(true) }
        assertEquals(5, sync.level)
        assertEquals(3.0, sync.coinMultiplier(), 1e-6)

        assertFalse(sync.onPass(false))
        assertEquals(0, sync.level)
        assertEquals(5, sync.maxLevelReached)
    }

    @Test
    fun `zone system transitions at 25 50 75 100 and loops after Prism`() {
        val zs = ZoneSystem()
        assertNull(zs.onPassesChanged(24))
        assertEquals(ZoneId.DUSK, zs.onPassesChanged(25))
        assertEquals(ZoneId.NEON, zs.onPassesChanged(50))
        assertEquals(ZoneId.VOID, zs.onPassesChanged(75))
        assertEquals(ZoneId.PRISM, zs.onPassesChanged(100))
        assertEquals(ZoneId.DAWN, zs.onPassesChanged(125))
        assertEquals(1, zs.loopCycle)
    }

    @Test
    fun `coin formula awards quadratic curve plus new best bonus when score at least 10`() {
        assertEquals(0, ComputeCoins.coinsForRun(0, isNewBest = false))
        assertEquals(10, ComputeCoins.coinsForRun(10, isNewBest = false))
        assertEquals(35, ComputeCoins.coinsForRun(10, isNewBest = true))
        assertEquals(53, ComputeCoins.coinsForRun(40, isNewBest = false))
        assertEquals(183, ComputeCoins.coinsForRun(100, isNewBest = false))
        assertEquals(533, ComputeCoins.coinsForRun(200, isNewBest = false))
        assertEquals(9, ComputeCoins.coinsForRun(9, isNewBest = true))
    }

    @Test
    fun `orb catalog has 10 skins and palettes maintain bar contrast at least 4_5 to 1`() {
        assertEquals(10, CosmeticCatalog.orbs.size)
        for (dark in listOf(false, true)) {
            for (cb in listOf(false, true)) {
                for (orb in CosmeticCatalog.orbs) {
                    val base = BoardPalettes.basePalette(orb.id, dark, cb)
                    for (z in 0..4) {
                        val zp = BoardPalettes.forZone(base, z, dark, cb)
                        assertTrue("Contrast A failed for ${orb.id} z=$z dark=$dark", BoardPalettes.contrastRatio(zp.bar, zp.laneA) >= 4.5)
                        assertTrue("Contrast B failed for ${orb.id} z=$z dark=$dark", BoardPalettes.contrastRatio(zp.bar, zp.laneB) >= 4.5)
                    }
                }
            }
        }
    }
}
