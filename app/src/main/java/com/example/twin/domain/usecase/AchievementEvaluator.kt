package com.example.twin.domain.usecase

import com.example.twin.domain.model.AchievementDef
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.model.RunSummary
import com.example.twin.engine.Config
import com.example.twin.engine.GameMode

/**
 * Pure idempotent evaluator for all 20 local + Play Games achievements (Section 10).
 */
object AchievementEvaluator {

    val definitions: List<AchievementDef> = listOf(
        AchievementDef("first_run", "First Step", "Finish your first run.", 1),
        AchievementDef("score_10", "Warming Up", "Score 10 in Classic.", 10),
        AchievementDef("score_25", "Mirror Rhythm", "Score 25 in Classic.", 25),
        AchievementDef("score_50", "Split Focus", "Score 50 in Classic.", 50),
        AchievementDef("score_100", "Twin Master", "Score 100 in Classic.", 100),
        AchievementDef("near_5", "Razor Thin", "Get 5 near-misses in one run.", 5),
        AchievementDef("perfect_10", "Dead Centre", "Get 10 perfect passes in one run.", 10),
        AchievementDef("sync_5", "Full Resonance", "Reach Sync level 5.", 5),
        AchievementDef("daily_first", "Daily Contender", "Complete a Daily Challenge.", 1),
        AchievementDef("daily_7", "Weekly Habit", "Complete Daily 7 days in a row.", 7),
        AchievementDef("zone_3", "Neon Horizon", "Reach the Neon zone (75 passes).", 75),
        AchievementDef("zone_5", "Prism Drift", "Reach the Prism zone (125 passes).", 125),
        AchievementDef("hardcore_20", "Iron Reflex", "Score 20 in Hardcore.", 20),
        AchievementDef("zen_10min", "Still Water", "Spend 10 minutes in Zen.", 600_000),
        AchievementDef("collector_5", "Curator", "Own 5 cosmetics.", 5),
        AchievementDef("ghost_beat", "Outrun Yourself", "Beat your own ghost.", 1),
        AchievementDef("friend_seed", "Seed Racer", "Play a friend's challenge code.", 1),
        AchievementDef("passes_1000", "Kilopass", "Reach 1,000 lifetime passes.", 1000),
        AchievementDef("passes_10000", "Unstoppable", "Reach 10,000 lifetime passes.", 10000),
        AchievementDef("comeback", "Welcome Back", "Play after 14 days away.", 14)
    )

    fun evaluateNewUnlocks(
        summary: RunSummary,
        profileAfterRun: PlayerProfile,
        ownedCosmeticCount: Int,
        beatGhost: Boolean,
        daysAwayBeforeRun: Long,
        alreadyUnlockedIds: Set<String>
    ): List<String> {
        val newlyUnlocked = mutableListOf<String>()

        fun check(id: String, condition: Boolean) {
            if (condition && id !in alreadyUnlockedIds) {
                newlyUnlocked.add(id)
            }
        }

        val isClassicLike = summary.mode == GameMode.CLASSIC && !summary.continued
        check("first_run", profileAfterRun.lifetimeRuns >= 1)
        check("score_10", isClassicLike && summary.score >= 10)
        check("score_25", isClassicLike && summary.score >= 25)
        check("score_50", isClassicLike && summary.score >= 50)
        check("score_100", isClassicLike && summary.score >= 100)
        check("near_5", summary.nearMisses >= 5)
        check("perfect_10", summary.perfects >= 10)
        check("sync_5", summary.maxSync >= Config.SYNC_LEVELS)
        check("daily_first", summary.isDailyScoredAttempt)
        check("daily_7", profileAfterRun.dailyStreak >= 7)
        check("zone_3", summary.passes >= Config.ZONE_EVERY_PASSES * 2) // Dawn(0)->Dusk(25)->Neon(50)
        check("zone_5", summary.passes >= Config.ZONE_EVERY_PASSES * 4) // Prism at 100 passes
        check("hardcore_20", summary.mode == GameMode.HARDCORE && !summary.continued && summary.score >= 20)
        check("zen_10min", profileAfterRun.zenTimeMs >= 600_000L)
        check("collector_5", ownedCosmeticCount >= 5)
        check("ghost_beat", beatGhost)
        check("friend_seed", summary.mode == GameMode.PRACTICE_SEED)
        check("passes_1000", profileAfterRun.lifetimePasses >= 1000L)
        check("passes_10000", profileAfterRun.lifetimePasses >= 10_000L)
        check("comeback", daysAwayBeforeRun >= 14L)

        return newlyUnlocked
    }
}
