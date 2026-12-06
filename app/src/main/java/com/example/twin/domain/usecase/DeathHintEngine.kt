package com.example.twin.domain.usecase

import com.example.twin.domain.model.RunSummary
import com.example.twin.engine.Config

/**
 * Rule-based contextual coaching hint for the Game Over recap.
 */
object DeathHintEngine {
    fun pickHint(summary: RunSummary): String {
        val laneName = if (summary.deathLane == 0) "left" else "right"
        val laneLocalX = if (summary.deathLane == 0) summary.deathX else summary.deathX - Config.LANE
        val nearScreenEdge = laneLocalX < 9.0 || laneLocalX > Config.LANE - 9.0

        return when {
            summary.score == 0 ->
                "Slide left to send the blue orb right. Watch the incoming bar's lane first."
            summary.requiredSlewAtDeath > 0.65 ->
                "Late by one wide swing in the $laneName lane; lead slightly earlier."
            nearScreenEdge ->
                "Clipped near the outer edge of the $laneName lane; use smaller thumb sweeps."
            summary.deathLane == 1 && summary.score < 12 ->
                "Focus on the lane of the next bar rather than watching both orbs at once."
            summary.nearMisses >= 3 ->
                "Great edge saves! Center passes through gaps spark Perfect streaks."
            else ->
                "Clean run! Stay calm as speed builds to climb the world ranking."
        }
    }
}
