package com.example.twin.domain.model

/**
 * Full cosmetic catalog (F8):
 * 12 orb pairs, 8 lane palettes (including 2 colour-blind safe sets), 6 trail styles, 10 titles.
 */
object CosmeticCatalog {

    val orbs: List<CosmeticItem> = listOf(
        CosmeticItem("orb_classic", CosmeticType.ORB, "Solar & Cobalt", 0, true, "Starter", 0xFFFF5A2E, 0xFF2740FF),
        CosmeticItem("orb_cb_deut", CosmeticType.ORB, "Okabe Safe", 0, true, "Colour-blind safe", 0xFFE66100, 0xFF0072B2),
        CosmeticItem("orb_cb_trit", CosmeticType.ORB, "Teal & Magenta", 150, true, "Colour-blind safe", 0xFFD81B60, 0xFF00897B),
        CosmeticItem("orb_ember", CosmeticType.ORB, "Ember & Mint", 200, false, "Shop", 0xFFE63946, 0xFF2A9D8F),
        CosmeticItem("orb_gold", CosmeticType.ORB, "Marigold & Indigo", 250, true, "Shop", 0xFFF4A261, 0xFF3A0CA3),
        CosmeticItem("orb_berry", CosmeticType.ORB, "Plum & Lime", 350, false, "Shop", 0xFFB5179E, 0xFF43AA8B),
        CosmeticItem("orb_crimson", CosmeticType.ORB, "Crimson & Sky", 450, true, "Shop", 0xFFD90429, 0xFF0077B6),
        CosmeticItem("orb_coral", CosmeticType.ORB, "Peach & Pine", 550, false, "Shop", 0xFFFF7F51, 0xFF2D6A4F),
        CosmeticItem("orb_electric", CosmeticType.ORB, "Volt & Violet", 700, false, "Shop", 0xFFFFBE0B, 0xFF7209B7),
        CosmeticItem("orb_arctic", CosmeticType.ORB, "Glacier & Rust", 850, true, "Shop", 0xFF00B4D8, 0xFFBC4749),
        CosmeticItem("orb_obsidian", CosmeticType.ORB, "Amber & Slate", 1000, true, "Shop", 0xFFFF9F1C, 0xFF415A77),
        CosmeticItem("orb_prism", CosmeticType.ORB, "Prism Pair", 1200, false, "Mastery", 0xFFFF006E, 0xFF3A86FF)
    )

    val lanes: List<CosmeticItem> = listOf(
        CosmeticItem("lane_classic", CosmeticType.LANE, "Paper & Sky", 0, true, "Starter", laneAHex = 0xFFFFE9A6, laneBHex = 0xFFCADBFF),
        CosmeticItem("lane_cb_deut", CosmeticType.LANE, "Sand & Ice (CB)", 0, true, "Colour-blind safe", laneAHex = 0xFFFDE2B8, laneBHex = 0xFFCFE8FF),
        CosmeticItem("lane_cb_trit", CosmeticType.LANE, "Rose & Mint (CB)", 180, true, "Colour-blind safe", laneAHex = 0xFFFAD2E1, laneBHex = 0xFFCCEFE8),
        CosmeticItem("lane_terracotta", CosmeticType.LANE, "Clay & Mist", 250, true, "Shop", laneAHex = 0xFFFAD4C0, laneBHex = 0xFFD0E1F9),
        CosmeticItem("lane_matcha", CosmeticType.LANE, "Cream & Matcha", 400, false, "Shop", laneAHex = 0xFFFFF3B0, laneBHex = 0xFFD8F3DC),
        CosmeticItem("lane_dusk", CosmeticType.LANE, "Apricot & Lilac", 550, false, "Shop", laneAHex = 0xFFFFD6A5, laneBHex = 0xFFE2D4FA),
        CosmeticItem("lane_studio", CosmeticType.LANE, "Bone & Steel", 750, true, "Shop", laneAHex = 0xFFEDE7DC, laneBHex = 0xFFD5E1ED),
        CosmeticItem("lane_midnight", CosmeticType.LANE, "Ochre & Navy", 1000, true, "Shop", laneAHex = 0xFF4D3E18, laneBHex = 0xFF1A2B4C)
    )

    val trails: List<CosmeticItem> = listOf(
        CosmeticItem("trail_classic", CosmeticType.TRAIL, "Ghost Dots", 0, true, "Starter"),
        CosmeticItem("trail_ribbon", CosmeticType.TRAIL, "Mirror Ribbon", 300, true, "Shop"),
        CosmeticItem("trail_rings", CosmeticType.TRAIL, "Echo Rings", 450, true, "Shop"),
        CosmeticItem("trail_dash", CosmeticType.TRAIL, "Pulse Dashes", 600, true, "Shop"),
        CosmeticItem("trail_spark", CosmeticType.TRAIL, "Starlight", 700, true, "Shop"),
        CosmeticItem("trail_prism", CosmeticType.TRAIL, "Prism Wake", 800, true, "Shop")
    )

    val titles: List<CosmeticItem> = listOf(
        CosmeticItem("title_rookie", CosmeticType.TITLE, "Split Thumb", 0, true, "Starter"),
        CosmeticItem("title_steady", CosmeticType.TITLE, "Steady Hand", 100, true, "Shop"),
        CosmeticItem("title_mirror", CosmeticType.TITLE, "Mirror Walker", 150, true, "Shop"),
        CosmeticItem("title_razor", CosmeticType.TITLE, "Edge Skimmer", 200, true, "Shop"),
        CosmeticItem("title_sync", CosmeticType.TITLE, "In Sync", 250, true, "Shop"),
        CosmeticItem("title_daily", CosmeticType.TITLE, "Daily Runner", 250, true, "Shop"),
        CosmeticItem("title_zen", CosmeticType.TITLE, "Still Water", 300, true, "Shop"),
        CosmeticItem("title_hardcore", CosmeticType.TITLE, "Iron Reflex", 350, true, "Shop"),
        CosmeticItem("title_prism", CosmeticType.TITLE, "Prism Drifter", 400, true, "Shop"),
        CosmeticItem("title_twin", CosmeticType.TITLE, "Double Vision", 400, true, "Shop")
    )

    val all: List<CosmeticItem> = orbs + lanes + trails + titles

    val starterIds: Set<String> = setOf("orb_classic", "orb_cb_deut", "lane_classic", "lane_cb_deut", "trail_classic", "title_rookie")

    fun byId(id: String): CosmeticItem? = all.firstOrNull { it.id == id }
}
