package com.example.twin.domain.usecase

import com.example.twin.domain.model.Mission
import com.example.twin.domain.model.MissionTier
import com.example.twin.domain.model.MissionType
import com.example.twin.domain.model.RunSummary
import com.example.twin.engine.GameMode
import com.example.twin.engine.Rng

/**
 * Deterministic daily mission generator & progress updater (F5).
 * Rolls 3 distinct missions per UTC day (Easy, Medium, Hard).
 */
object MissionGenerator {

    private data class Template(
        val tier: MissionTier,
        val type: MissionType,
        val target: Int,
        val coins: Int,
        val shards: Int
    )

    private val easyPool = listOf(
        Template(MissionTier.EASY, MissionType.PASS_BARS, 40, 35, 0),
        Template(MissionTier.EASY, MissionType.PLAY_RUNS, 3, 30, 0),
        Template(MissionTier.EASY, MissionType.PERFECT_PASSES_TOTAL, 8, 35, 0)
    )

    private val mediumPool = listOf(
        Template(MissionTier.MEDIUM, MissionType.NEAR_MISS_SINGLE_RUN, 6, 65, 1),
        Template(MissionTier.MEDIUM, MissionType.REACH_SYNC_LEVEL, 3, 60, 1),
        Template(MissionTier.MEDIUM, MissionType.PASS_BARS, 90, 70, 1)
    )

    private val hardPool = listOf(
        Template(MissionTier.HARD, MissionType.HARDCORE_SCORE, 20, 110, 2),
        Template(MissionTier.HARD, MissionType.FINISH_DAILY, 1, 100, 2),
        Template(MissionTier.HARD, MissionType.PERFECT_PASSES_TOTAL, 25, 110, 2)
    )

    fun rollForDay(dayKey: String, salt: Int = 0): List<Mission> {
        val rng = Rng(DailySchedule.hashDayKey(dayKey) xor (salt * 0x9E3779B9.toInt()))
        val usedTypes = mutableSetOf<MissionType>()

        fun pick(pool: List<Template>): Template {
            val start = (rng.nextDouble() * pool.size).toInt().coerceIn(0, pool.lastIndex)
            for (offset in pool.indices) {
                val cand = pool[(start + offset) % pool.size]
                if (cand.type !in usedTypes) {
                    usedTypes.add(cand.type)
                    return cand
                }
            }
            val fallback = pool[start]
            usedTypes.add(fallback.type)
            return fallback
        }

        val t0 = pick(easyPool)
        val t1 = pick(mediumPool)
        val t2 = pick(hardPool)
        return listOf(
            Mission(dayKey, 0, t0.tier, t0.type, t0.target, 0, t0.coins, t0.shards, false, false),
            Mission(dayKey, 1, t1.tier, t1.type, t1.target, 0, t1.coins, t1.shards, false, false),
            Mission(dayKey, 2, t2.tier, t2.type, t2.target, 0, t2.coins, t2.shards, false, false)
        )
    }

    fun rerollMission(current: Mission, existingTypes: Set<MissionType>, rerollSalt: Int): Mission {
        val pool = when (current.tier) {
            MissionTier.EASY -> easyPool
            MissionTier.MEDIUM -> mediumPool
            MissionTier.HARD -> hardPool
        }
        val candidates = pool.filter { it.type != current.type && it.type !in existingTypes }
            .ifEmpty { pool.filter { it.type != current.type } }
            .ifEmpty { pool }
        val idx = ((rerollSalt and 0x7FFFFFFF) % candidates.size)
        val chosen = candidates[idx]
        return Mission(
            dayKey = current.dayKey,
            slot = current.slot,
            tier = chosen.tier,
            type = chosen.type,
            target = chosen.target,
            progress = 0,
            rewardCoins = chosen.coins,
            rewardShards = chosen.shards,
            claimed = false,
            rerolled = true
        )
    }

    fun applyRun(missions: List<Mission>, summary: RunSummary): List<Mission> {
        if (summary.mode == GameMode.TUTORIAL) return missions
        return missions.map { m ->
            if (m.claimed || m.completed) m
            else {
                val newProgress = when (m.type) {
                    MissionType.PASS_BARS -> m.progress + summary.passes
                    MissionType.PLAY_RUNS -> m.progress + 1
                    MissionType.PERFECT_PASSES_TOTAL -> m.progress + summary.perfects
                    MissionType.NEAR_MISS_SINGLE_RUN -> maxOf(m.progress, summary.nearMisses)
                    MissionType.HARDCORE_SCORE -> if (summary.mode == GameMode.HARDCORE) maxOf(m.progress, summary.score) else m.progress
                    MissionType.REACH_SYNC_LEVEL -> maxOf(m.progress, summary.maxSync)
                    MissionType.FINISH_DAILY -> if (summary.isDailyScoredAttempt) 1 else m.progress
                }.coerceAtMost(m.target)
                m.copy(progress = newProgress)
            }
        }
    }

    fun labelFor(m: Mission): String = when (m.type) {
        MissionType.PASS_BARS -> "Pass ${m.target} bars"
        MissionType.NEAR_MISS_SINGLE_RUN -> "Get ${m.target} near-misses in one run"
        MissionType.HARDCORE_SCORE -> "Score ${m.target} in Hardcore"
        MissionType.REACH_SYNC_LEVEL -> "Reach Sync level ${m.target}"
        MissionType.FINISH_DAILY -> "Finish today's Daily Challenge"
        MissionType.PERFECT_PASSES_TOTAL -> "Land ${m.target} perfect passes"
        MissionType.PLAY_RUNS -> "Complete ${m.target} runs"
    }
}
