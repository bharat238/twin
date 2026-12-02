package com.example.twin.domain.usecase

import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.model.TrailMilestone
import com.example.twin.engine.Config

/**
 * Rule-based contextual coaching hint for the Game Over recap (F4).
 */
object DeathHintEngine {
    fun pickHint(summary: RunSummary): String {
        val laneName = if (summary.deathLane == 0) "left" else "right"
        val laneLocalX = if (summary.deathLane == 0) summary.deathX else summary.deathX - Config.LANE
        val nearScreenEdge = laneLocalX < 9.0 || laneLocalX > Config.LANE - 9.0

        return when {
            summary.score == 0 ->
                "Remember: dragging right sends the blue orb left. Watch the incoming lane first."
            summary.requiredSlewAtDeath > 0.65 ->
                "You died on a wide swing in the $laneName lane; try leading slightly earlier."
            nearScreenEdge ->
                "You clipped near the outer edge of the $laneName lane; keep smaller thumb sweeps."
            summary.deathLane == 1 && summary.score < 12 ->
                "Watch the blue orb on the right—focus on the upcoming bar's lane rather than both orbs."
            summary.nearMisses >= 3 ->
                "Great edge saves! Tiny steady drags help lock in Perfect passes for Sync coins."
            else ->
                "Clean run! Watch the divider glow—every Perfect pass boosts your coin multiplier."
        }
    }
}

/**
 * 40-node Twin Trail milestone progression path (F6). Strictly progress-based.
 */
object TrailCatalog {
    val milestones: List<TrailMilestone> = (1..40).map { idx ->
        val passesReq = when {
            idx <= 10 -> idx * 25L
            idx <= 25 -> 250L + (idx - 10) * 60L
            else -> 1150L + (idx - 25) * 140L
        }
        when (idx) {
            3 -> TrailMilestone(idx, passesReq, "Ember & Mint Orbs", 0, 1, "orb_ember")
            7 -> TrailMilestone(idx, passesReq, "Clay & Mist Lanes", 0, 1, "lane_terracotta")
            12 -> TrailMilestone(idx, passesReq, "Mirror Ribbon Trail", 0, 2, "trail_ribbon")
            18 -> TrailMilestone(idx, passesReq, "Mirror Walker Title", 0, 2, "title_mirror")
            24 -> TrailMilestone(idx, passesReq, "Echo Rings Trail", 0, 2, "trail_rings")
            30 -> TrailMilestone(idx, passesReq, "Volt & Violet Orbs", 0, 3, "orb_electric")
            35 -> TrailMilestone(idx, passesReq, "Ochre & Navy Lanes", 0, 3, "lane_midnight")
            40 -> TrailMilestone(idx, passesReq, "Prism Pair + 500 Coins", 500, 5, "orb_prism")
            else -> TrailMilestone(
                index = idx,
                requiredPasses = passesReq,
                rewardLabel = "${40 + idx * 10} Coins" + if (idx % 5 == 0) " + 1 Shard" else "",
                rewardCoins = 40 + idx * 10,
                rewardShards = if (idx % 5 == 0) 1 else 0
            )
        }
    }
}
