package com.example.twin.ui

import androidx.compose.ui.graphics.Color
import com.example.twin.ui.theme.BoardPalettes
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.readableOnAccent
import org.junit.Assert.assertTrue
import org.junit.Test

class UxAndAccessibilityAuditTest {

    @Test
    fun lightAndDarkThemePairs_meetWcagAaContrast() {
        val pairs = listOf(
            "Light ink on bg" to (TwinTokens.LightInk to TwinTokens.LightBg),
            "Light ink on card" to (TwinTokens.LightInk to TwinTokens.LightCard),
            "Light muted on bg" to (TwinTokens.LightMuted to TwinTokens.LightBg),
            "Light muted on card" to (TwinTokens.LightMuted to TwinTokens.LightCard),
            "Light orbB on card" to (TwinTokens.LightOrbB to TwinTokens.LightCard),
            "Dark ink on bg" to (TwinTokens.DarkInk to TwinTokens.DarkBg),
            "Dark ink on card" to (TwinTokens.DarkInk to TwinTokens.DarkCard),
            "Dark muted on bg" to (TwinTokens.DarkMuted to TwinTokens.DarkBg),
            "Dark muted on card" to (TwinTokens.DarkMuted to TwinTokens.DarkCard),
            "Dark orbB on card" to (TwinTokens.DarkOrbB to TwinTokens.DarkCard)
        )
        for ((label, pair) in pairs) {
            val ratio = BoardPalettes.contrastRatio(pair.first, pair.second)
            assertTrue("$label contrast $ratio < 4.5", ratio >= 4.5)
        }
    }

    @Test
    fun buttonAccents_withReadableOnAccent_meetWcagAaContrast() {
        val accents = listOf(
            "LightOrbA" to TwinTokens.LightOrbA,
            "LightOrbB" to TwinTokens.LightOrbB,
            "DarkOrbA" to TwinTokens.DarkOrbA,
            "DarkOrbB" to TwinTokens.DarkOrbB
        )
        for ((label, bg) in accents) {
            val fg: Color = readableOnAccent(bg)
            val ratio = BoardPalettes.contrastRatio(fg, bg)
            assertTrue("$label foreground contrast $ratio < 4.5", ratio >= 4.5)
        }
    }

    @Test
    fun primaryOrbA_usesReadableDarkInkWithWcagAaContrast() {
        for ((label, bg) in listOf(
            "LightOrbA" to TwinTokens.LightOrbA,
            "DarkOrbA" to TwinTokens.DarkOrbA
        )) {
            val fg = readableOnAccent(bg)
            org.junit.Assert.assertEquals(TwinTokens.LightInk, fg)
            val ratio = BoardPalettes.contrastRatio(fg, bg)
            assertTrue("$label foreground contrast $ratio < 4.5", ratio >= 4.5)
        }
    }

    @Test
    fun boardPalettes_keepBarToLaneContrastAbove45AcrossAllZones() {
        for (dark in listOf(false, true)) {
            for (colorBlind in listOf(false, true)) {
                val base = BoardPalettes.basePalette("orb_classic", dark, colorBlind)
                for (zone in 0..4) {
                    val p = BoardPalettes.forZone(base, zone, dark, colorBlind)
                    val cA = BoardPalettes.contrastRatio(p.bar, p.laneA)
                    val cB = BoardPalettes.contrastRatio(p.bar, p.laneB)
                    assertTrue("zone=$zone dark=$dark cb=$colorBlind bar/laneA=$cA < 4.5", cA >= 4.5)
                    assertTrue("zone=$zone dark=$dark cb=$colorBlind bar/laneB=$cB < 4.5", cB >= 4.5)
                }
            }
        }
    }
}
