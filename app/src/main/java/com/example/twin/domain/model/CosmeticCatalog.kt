package com.example.twin.domain.model

import com.example.twin.domain.social.SocialConfig

/**
 * 10 visually distinct orb skins priced 0 / 150 / 300 / 500 / 800 / 1200 / 1800 / 2600 / 3600 / 5000,
 * plus the Rival Slayer milestone skin unlocked via 5 Challenge wins (no coins).
 * Colour-only cosmetics; never alter gameplay or ranking.
 */
object CosmeticCatalog {

    val orbs: List<OrbSkin> = listOf(
        OrbSkin("orb_classic", "Solar & Cobalt", 0, true, 0xFFFF5A2E, 0xFF2740FF, OrbTrailStyle.DOTS),
        OrbSkin("orb_teal", "Teal & Rose", 150, true, 0xFFD81B60, 0xFF00897B, OrbTrailStyle.RIBBON),
        OrbSkin("orb_ember", "Ember & Mint", 300, false, 0xFFE63946, 0xFF2A9D8F, OrbTrailStyle.RINGS),
        OrbSkin("orb_gold", "Marigold & Indigo", 500, true, 0xFFF4A261, 0xFF3A0CA3, OrbTrailStyle.RIBBON),
        OrbSkin("orb_berry", "Plum & Jade", 800, false, 0xFFB5179E, 0xFF1B998B, OrbTrailStyle.RINGS),
        OrbSkin("orb_crimson", "Crimson & Sky", 1200, true, 0xFFD90429, 0xFF0077B6, OrbTrailStyle.DOTS),
        OrbSkin("orb_coral", "Peach & Pine", 1800, true, 0xFFFF7F51, 0xFF1D4E3E, OrbTrailStyle.RIBBON),
        OrbSkin("orb_volt", "Volt & Violet", 2600, true, 0xFFFFBE0B, 0xFF5A189A, OrbTrailStyle.RINGS),
        OrbSkin("orb_arctic", "Glacier & Rust", 3600, true, 0xFF00B4D8, 0xFF9B2226, OrbTrailStyle.RIBBON),
        OrbSkin("orb_prism", "Prism Pair", 5000, true, 0xFFFF006E, 0xFF1D3557, OrbTrailStyle.RINGS)
    )

    val rivalSlayerReward: OrbSkin = OrbSkin(
        id = SocialConfig.RIVAL_SLAYER_ORB_ID,
        name = "Rival Slayer",
        costCoins = 0,
        colorBlindSafe = true,
        primaryHex = 0xFFFFD60A,
        secondaryHex = 0xFF7209B7,
        trailStyle = OrbTrailStyle.RINGS
    )

    val starterIds: Set<String> = setOf("orb_classic")

    fun byId(id: String): OrbSkin? =
        if (id == rivalSlayerReward.id) rivalSlayerReward else orbs.firstOrNull { it.id == id }

    fun unlockedAvatarOptions(unlockedIds: Set<String>): List<OrbSkin> =
        buildList {
            addAll(orbs.filter { it.id in unlockedIds })
            if (rivalSlayerReward.id in unlockedIds) add(rivalSlayerReward)
            if (isEmpty()) add(orbs.first())
        }
}
