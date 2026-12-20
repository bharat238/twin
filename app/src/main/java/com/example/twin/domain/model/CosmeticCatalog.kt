package com.example.twin.domain.model

import com.example.twin.domain.social.SocialConfig

/**
 * Curated orb skin catalog featuring classic pairs, monochrome Black & White,
 * animated VIBGYOR rainbow spectrum, and multi-color palettes — plus the
 * Rival Slayer milestone skin unlocked via 5 Challenge wins (no coins).
 * Colour-only cosmetics; never alter gameplay or ranking.
 */
object CosmeticCatalog {

    val vibgyorHexes: List<Long> = listOf(
        0xFF8F00FF, // Violet
        0xFF4B0082, // Indigo
        0xFF0066FF, // Blue
        0xFF00C853, // Green
        0xFFFFD600, // Yellow
        0xFFFF6D00, // Orange
        0xFFFF1744  // Red
    )

    val orbs: List<OrbSkin> = listOf(
        OrbSkin("orb_classic", "Solar & Cobalt", 0, true, 0xFFFF5A2E, 0xFF2740FF, OrbTrailStyle.DOTS),
        OrbSkin(
            id = "orb_mono",
            name = "Black & White",
            costCoins = 0,
            colorBlindSafe = true,
            primaryHex = 0xFF101319,
            secondaryHex = 0xFFF7F9FC,
            trailStyle = OrbTrailStyle.RIBBON,
            paletteColors = listOf(0xFF101319, 0xFF6B7280, 0xFFF7F9FC)
        ),
        OrbSkin("orb_teal", "Teal & Rose", 150, true, 0xFFD81B60, 0xFF00897B, OrbTrailStyle.RIBBON),
        OrbSkin(
            id = "orb_vibgyor",
            name = "VIBGYOR Prism",
            costCoins = 200,
            colorBlindSafe = true,
            primaryHex = 0xFF8F00FF,
            secondaryHex = 0xFFFF6D00,
            trailStyle = OrbTrailStyle.RIBBON,
            paletteColors = vibgyorHexes,
            isRainbow = true
        ),
        OrbSkin("orb_ember", "Ember & Mint", 300, false, 0xFFE63946, 0xFF2A9D8F, OrbTrailStyle.RINGS),
        OrbSkin(
            id = "orb_sakura",
            name = "Sakura & Navy",
            costCoins = 350,
            colorBlindSafe = true,
            primaryHex = 0xFFFF8FAB,
            secondaryHex = 0xFF1D3557,
            trailStyle = OrbTrailStyle.DOTS,
            paletteColors = listOf(0xFFFFB3C6, 0xFFFF8FAB, 0xFF457B9D, 0xFF1D3557)
        ),
        OrbSkin(
            id = "orb_mint_noir",
            name = "Mint & Noir",
            costCoins = 450,
            colorBlindSafe = true,
            primaryHex = 0xFF00E5A3,
            secondaryHex = 0xFF12161E,
            trailStyle = OrbTrailStyle.RINGS,
            paletteColors = listOf(0xFF00E5A3, 0xFF1F2937, 0xFF12161E)
        ),
        OrbSkin("orb_gold", "Marigold & Indigo", 500, true, 0xFFF4A261, 0xFF3A0CA3, OrbTrailStyle.RIBBON),
        OrbSkin(
            id = "orb_sunset_multi",
            name = "Sunset Mosaic",
            costCoins = 600,
            colorBlindSafe = false,
            primaryHex = 0xFFFF5E7E,
            secondaryHex = 0xFFFFB703,
            trailStyle = OrbTrailStyle.RIBBON,
            paletteColors = listOf(0xFFFB5607, 0xFFFF006E, 0xFF8338EC, 0xFFFFBE0B)
        ),
        OrbSkin("orb_berry", "Plum & Jade", 800, false, 0xFFB5179E, 0xFF1B998B, OrbTrailStyle.RINGS),
        OrbSkin(
            id = "orb_aurora",
            name = "Aurora Multi",
            costCoins = 950,
            colorBlindSafe = true,
            primaryHex = 0xFF00F5D4,
            secondaryHex = 0xFF7B2CBF,
            trailStyle = OrbTrailStyle.RINGS,
            paletteColors = listOf(0xFF00F5D4, 0xFF00BBF9, 0xFF7B2CBF, 0xFF80ED99)
        ),
        OrbSkin(
            id = "orb_lava_ice",
            name = "Magma & Ice",
            costCoins = 1100,
            colorBlindSafe = true,
            primaryHex = 0xFFFF3B1F,
            secondaryHex = 0xFF00D4FF,
            trailStyle = OrbTrailStyle.RINGS,
            paletteColors = listOf(0xFFFF3B1F, 0xFFFF9E00, 0xFF00D4FF, 0xFF90E0EF)
        ),
        OrbSkin("orb_crimson", "Crimson & Sky", 1200, true, 0xFFD90429, 0xFF0077B6, OrbTrailStyle.DOTS),
        OrbSkin(
            id = "orb_ivory_ink",
            name = "Chalk & Ink",
            costCoins = 1400,
            colorBlindSafe = true,
            primaryHex = 0xFFFFFFFF,
            secondaryHex = 0xFF1A1D24,
            trailStyle = OrbTrailStyle.DOTS,
            paletteColors = listOf(0xFFFFFFFF, 0xFF9CA3AF, 0xFF1A1D24)
        ),
        OrbSkin("orb_coral", "Peach & Pine", 1800, true, 0xFFFF7F51, 0xFF1D4E3E, OrbTrailStyle.RIBBON),
        OrbSkin(
            id = "orb_cyber_neon",
            name = "Cyber Synth",
            costCoins = 2200,
            colorBlindSafe = true,
            primaryHex = 0xFFFF00A8,
            secondaryHex = 0xFF00F0FF,
            trailStyle = OrbTrailStyle.RIBBON,
            paletteColors = listOf(0xFFFF00A8, 0xFF8B5CF6, 0xFF00F0FF, 0xFFFACC15)
        ),
        OrbSkin("orb_volt", "Volt & Violet", 2600, true, 0xFFFFBE0B, 0xFF5A189A, OrbTrailStyle.RINGS),
        OrbSkin(
            id = "orb_galaxy",
            name = "Cosmic Nebula",
            costCoins = 3200,
            colorBlindSafe = true,
            primaryHex = 0xFF4CC9F0,
            secondaryHex = 0xFFB5179E,
            trailStyle = OrbTrailStyle.RINGS,
            paletteColors = listOf(0xFF3A0CA3, 0xFF7209B7, 0xFFF72585, 0xFF4CC9F0, 0xFFFFD60A)
        ),
        OrbSkin("orb_arctic", "Glacier & Rust", 3600, true, 0xFF00B4D8, 0xFF9B2226, OrbTrailStyle.RIBBON),
        OrbSkin(
            id = "orb_prism",
            name = "Prism Pair",
            costCoins = 5000,
            colorBlindSafe = true,
            primaryHex = 0xFFFF006E,
            secondaryHex = 0xFF1D3557,
            trailStyle = OrbTrailStyle.RINGS,
            paletteColors = listOf(0xFFFF006E, 0xFFFB5607, 0xFFFFBE0B, 0xFF3A86FF, 0xFF1D3557)
        )
    )

    val rivalSlayerReward: OrbSkin = OrbSkin(
        id = SocialConfig.RIVAL_SLAYER_ORB_ID,
        name = "Rival Slayer",
        costCoins = 0,
        colorBlindSafe = true,
        primaryHex = 0xFFFFD60A,
        secondaryHex = 0xFF7209B7,
        trailStyle = OrbTrailStyle.RINGS,
        paletteColors = listOf(0xFFFFD60A, 0xFFFF6D00, 0xFF7209B7)
    )

    val starterIds: Set<String> = setOf("orb_classic", "orb_mono")

    /** Rich swatch palette exposed in the Custom Color Studio (includes Black & White + VIBGYOR + neons). */
    val customSwatches: List<Pair<String, Long>> = listOf(
        "Black" to 0xFF101319,
        "White" to 0xFFF8FAFC,
        "Silver" to 0xFF94A3B8,
        "Violet" to 0xFF8F00FF,
        "Indigo" to 0xFF4B0082,
        "Blue" to 0xFF0066FF,
        "Cyan" to 0xFF00E5FF,
        "Mint" to 0xFF00E5A3,
        "Green" to 0xFF00C853,
        "Yellow" to 0xFFFFD600,
        "Orange" to 0xFFFF6D00,
        "Red" to 0xFFFF1744,
        "Coral" to 0xFFFF5A2E,
        "Pink" to 0xFFFF00A8
    )

    fun byId(id: String): OrbSkin? =
        if (id == rivalSlayerReward.id) rivalSlayerReward else orbs.firstOrNull { it.id == id }

    fun unlockedAvatarOptions(unlockedIds: Set<String>): List<OrbSkin> =
        buildList {
            addAll(orbs.filter { it.id in unlockedIds })
            if (rivalSlayerReward.id in unlockedIds) add(rivalSlayerReward)
            if (isEmpty()) add(orbs.first())
        }
}
