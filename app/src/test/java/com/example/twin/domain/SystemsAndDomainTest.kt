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
    fun `coin formula clamps negative and huge scores safely without Int overflow and caps at 9500`() {
        assertEquals(0, ComputeCoins.coinsForRun(-5, isNewBest = false))
        assertEquals(0, ComputeCoins.coinsForRun(-5, isNewBest = true))
        assertEquals(1, ComputeCoins.coinsForRun(1, isNewBest = false))
        assertEquals(9333, ComputeCoins.coinsForRun(1000, isNewBest = false))
        assertEquals(9358, ComputeCoins.coinsForRun(1000, isNewBest = true))
        assertEquals(9333, ComputeCoins.coinsForRun(46341, isNewBest = false))
        assertEquals(9358, ComputeCoins.coinsForRun(46341, isNewBest = true))
        assertEquals(9333, ComputeCoins.coinsForRun(2_000_000_000, isNewBest = false))
        assertEquals(9358, ComputeCoins.coinsForRun(2_000_000_000, isNewBest = true))
        assertTrue(ComputeCoins.coinsForRun(2_000_000_000, isNewBest = true) <= com.example.twin.domain.usecase.EconomyConfig.MAX_COINS_PER_RUN)
    }

    @Test
    fun `orb catalog includes monochrome, vibgyor, multi-color skins and maintains bar contrast at least 4_5 to 1`() {
        assertTrue(CosmeticCatalog.orbs.size >= 20)
        assertTrue(CosmeticCatalog.byId("orb_mono") != null)
        assertTrue(CosmeticCatalog.byId("orb_vibgyor")?.isRainbow == true)
        assertTrue(CosmeticCatalog.vibgyorHexes.size == 7)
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
        val customBase = BoardPalettes.basePalette(
            orbId = "orb_classic",
            darkTheme = true,
            colorBlindMode = false,
            customEnabled = true,
            customOrbAHex = 0xFF101319,
            customOrbBHex = 0xFFF8FAFC
        )
        assertTrue(BoardPalettes.contrastRatio(customBase.bar, customBase.laneA) >= 4.5)
        assertTrue(BoardPalettes.contrastRatio(customBase.bar, customBase.laneB) >= 4.5)
    }

    @Test
    fun `muted, ink, and disabled button text maintain at least 4_5 to 1 contrast on all light and dark surfaces`() {
        val lightSurfaces = listOf(
            "LightBg" to com.example.twin.ui.theme.TwinTokens.LightBg,
            "LightCard" to com.example.twin.ui.theme.TwinTokens.LightCard,
            "LightLaneA" to com.example.twin.ui.theme.TwinTokens.LightLaneA,
            "LightLaneB" to com.example.twin.ui.theme.TwinTokens.LightLaneB
        )
        for ((name, bg) in lightSurfaces) {
            val mutedRatio = BoardPalettes.contrastRatio(com.example.twin.ui.theme.TwinTokens.LightMuted, bg)
            val inkRatio = BoardPalettes.contrastRatio(com.example.twin.ui.theme.TwinTokens.LightInk, bg)
            assertTrue("LightMuted on $name contrast $mutedRatio < 4.5", mutedRatio >= 4.5)
            assertTrue("LightInk on $name contrast $inkRatio < 4.5", inkRatio >= 4.5)
        }

        val darkSurfaces = listOf(
            "DarkBg" to com.example.twin.ui.theme.TwinTokens.DarkBg,
            "DarkCard" to com.example.twin.ui.theme.TwinTokens.DarkCard,
            "DarkLaneA" to com.example.twin.ui.theme.TwinTokens.DarkLaneA,
            "DarkLaneB" to com.example.twin.ui.theme.TwinTokens.DarkLaneB
        )
        for ((name, bg) in darkSurfaces) {
            val mutedRatio = BoardPalettes.contrastRatio(com.example.twin.ui.theme.TwinTokens.DarkMuted, bg)
            val inkRatio = BoardPalettes.contrastRatio(com.example.twin.ui.theme.TwinTokens.DarkInk, bg)
            assertTrue("DarkMuted on $name contrast $mutedRatio < 4.5", mutedRatio >= 4.5)
            assertTrue("DarkInk on $name contrast $inkRatio < 4.5", inkRatio >= 4.5)
        }

        val lightDisabledContrast = BoardPalettes.contrastRatio(
            com.example.twin.ui.theme.TwinTokens.LightDisabledFg,
            com.example.twin.ui.theme.TwinTokens.LightDisabledBg
        )
        val darkDisabledContrast = BoardPalettes.contrastRatio(
            com.example.twin.ui.theme.TwinTokens.DarkDisabledFg,
            com.example.twin.ui.theme.TwinTokens.DarkDisabledBg
        )
        assertTrue("Light disabled button contrast $lightDisabledContrast < 4.5", lightDisabledContrast >= 4.5)
        assertTrue("Dark disabled button contrast $darkDisabledContrast < 4.5", darkDisabledContrast >= 4.5)
    }
}
