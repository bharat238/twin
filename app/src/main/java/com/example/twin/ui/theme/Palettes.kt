package com.example.twin.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.example.twin.domain.model.CosmeticCatalog
import kotlin.math.pow

/**
 * Resolved per-zone board color set. Allocated once per theme/skin/zone change (D07).
 */
data class BoardPalette(
    val laneA: Color,
    val laneB: Color,
    val bar: Color,
    val orbA: Color,
    val orbB: Color,
    val dividerGlow: Color,
    val isVoidZone: Boolean = false
)

object BoardPalettes {

    fun basePalette(
        orbId: String,
        laneId: String,
        darkTheme: Boolean,
        colorBlindMode: Boolean
    ): BoardPalette {
        val effectiveOrbId = if (colorBlindMode) "orb_cb_deut" else orbId
        val effectiveLaneId = if (colorBlindMode) "lane_cb_deut" else laneId

        val orbItem = CosmeticCatalog.byId(effectiveOrbId) ?: CosmeticCatalog.orbs.first()
        val laneItem = CosmeticCatalog.byId(effectiveLaneId) ?: CosmeticCatalog.lanes.first()

        var laneA = Color(laneItem.laneAHex)
        var laneB = Color(laneItem.laneBHex)
        var orbA = Color(orbItem.primaryHex)
        var orbB = Color(orbItem.secondaryHex)
        var bar = if (darkTheme) TwinTokens.DarkBar else TwinTokens.LightBar

        if (darkTheme && effectiveLaneId == "lane_classic") {
            laneA = TwinTokens.DarkLaneA
            laneB = TwinTokens.DarkLaneB
            orbA = TwinTokens.DarkOrbA
            orbB = TwinTokens.DarkOrbB
        } else if (darkTheme && effectiveLaneId != "lane_midnight") {
            // Darken bright paper lanes smoothly for dark theme while keeping contrast >= 4.5:1
            laneA = lerp(laneA, Color(0xFF1A1E28), 0.72f)
            laneB = lerp(laneB, Color(0xFF141B2B), 0.72f)
            orbA = lerp(orbA, Color.White, 0.16f)
            orbB = lerp(orbB, Color.White, 0.18f)
        }

        // Ensure bar contrast against both lanes >= 4.5:1
        if (contrastRatio(bar, laneA) < 4.5 || contrastRatio(bar, laneB) < 4.5) {
            val lightBar = TwinTokens.DarkBar
            val darkBar = TwinTokens.LightBar
            bar = if (contrastRatio(lightBar, laneA) >= contrastRatio(darkBar, laneA)) lightBar else darkBar
        }

        return BoardPalette(
            laneA = laneA,
            laneB = laneB,
            bar = bar,
            orbA = orbA,
            orbB = orbB,
            dividerGlow = lerp(orbA, orbB, 0.5f)
        )
    }

    /** Applies Zone transformation (Dawn, Dusk, Neon, Void, Prism) preserving contrast >= 4.5:1. */
    fun forZone(base: BoardPalette, zoneIndex: Int, darkTheme: Boolean, colorBlindMode: Boolean): BoardPalette {
        val raw = when (zoneIndex % 5) {
            0 -> base // Dawn
            1 -> base.copy( // Dusk
                laneA = lerp(base.laneA, Color(0xFFD97757), if (darkTheme) 0.22f else 0.18f),
                laneB = lerp(base.laneB, Color(0xFF3E4C88), if (darkTheme) 0.28f else 0.20f)
            )
            2 -> base.copy( // Neon
                laneA = lerp(base.laneA, Color(0xFF121826), if (colorBlindMode) 0.72f else 0.85f),
                laneB = lerp(base.laneB, Color(0xFF151E33), if (colorBlindMode) 0.72f else 0.85f),
                bar = Color(0xFFF3F6FF),
                orbA = lerp(base.orbA, Color(0xFFFF7A33), 0.35f),
                orbB = lerp(base.orbB, Color(0xFF47C1FF), 0.35f)
            )
            3 -> base.copy( // Void
                laneA = Color(0xFF12141C),
                laneB = Color(0xFF181B26),
                bar = Color(0xFFE9ECF4),
                orbA = lerp(base.orbA, Color.White, 0.22f),
                orbB = lerp(base.orbB, Color.White, 0.22f),
                isVoidZone = true
            )
            else -> base.copy( // Prism
                laneA = lerp(base.laneA, Color(0xFFE0BBE4), if (darkTheme) 0.18f else 0.25f),
                laneB = lerp(base.laneB, Color(0xFF957DAD), if (darkTheme) 0.22f else 0.22f)
            )
        }
        // Validate contrast invariant >= 4.5:1 for bar vs both lanes
        val safeBar = if (contrastRatio(raw.bar, raw.laneA) < 4.5 || contrastRatio(raw.bar, raw.laneB) < 4.5) {
            if (relativeLuminance(raw.laneA) < 0.35) Color(0xFFF4F6FA) else Color(0xFF1B1F2A)
        } else {
            raw.bar
        }
        return raw.copy(bar = safeBar)
    }

    fun blend(a: BoardPalette, b: BoardPalette, t: Float): BoardPalette {
        val f = t.coerceIn(0f, 1f)
        if (f <= 0.001f) return a
        if (f >= 0.999f) return b
        return BoardPalette(
            laneA = lerp(a.laneA, b.laneA, f),
            laneB = lerp(a.laneB, b.laneB, f),
            bar = lerp(a.bar, b.bar, f),
            orbA = lerp(a.orbA, b.orbA, f),
            orbB = lerp(a.orbB, b.orbB, f),
            dividerGlow = lerp(a.dividerGlow, b.dividerGlow, f),
            isVoidZone = f > 0.5f && b.isVoidZone
        )
    }

    fun contrastRatio(c1: Color, c2: Color): Double {
        val l1 = relativeLuminance(c1)
        val l2 = relativeLuminance(c2)
        val bright = maxOf(l1, l2)
        val dark = minOf(l1, l2)
        return (bright + 0.05) / (dark + 0.05)
    }

    private fun relativeLuminance(c: Color): Double {
        fun channel(v: Float): Double =
            if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }
}
