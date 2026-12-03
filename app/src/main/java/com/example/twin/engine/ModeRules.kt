package com.example.twin.engine

/**
 * Supported game modes. Classic matches the prototype rules exactly (I4).
 */
enum class GameMode(val codeBits: Int, val leaderboardEligible: Boolean) {
    CLASSIC(0, true),
    DAILY(1, true),
    ZEN(2, false),
    HARDCORE(3, true),
    PRACTICE_SEED(4, false),
    /** TODO: colour-only; real lane swap needs requiredU mirrored in FairnessGenerator. */
    ECHO(5, true),
    TUTORIAL(6, false);

    companion object {
        fun fromCodeBits(bits: Int): GameMode = when (bits and 0x7) {
            1 -> DAILY
            2 -> ZEN
            3 -> HARDCORE
            4 -> PRACTICE_SEED
            5 -> ECHO
            6 -> TUTORIAL
            else -> CLASSIC
        }
    }
}

/**
 * Numeric-only Daily Challenge modifiers. Never alter core collision rules.
 */
enum class DailyModifier(
    val id: String,
    val gapScale: Double = 1.0,
    val speedScale: Double = 1.0,
    val spawnScaleOdd: Double = 1.0,
    val spawnScaleEven: Double = 1.0,
    val translucentBars: Boolean = false
) {
    WIDE("WIDE", gapScale = 1.10),
    BRISK("BRISK", gapScale = 1.06, speedScale = 1.12),
    NARROW("NARROW", gapScale = 0.92, speedScale = 0.94),
    FLUTTER("FLUTTER", spawnScaleOdd = 0.90, spawnScaleEven = 1.10),
    /** Intentionally neutral: balanced mirror rhythm showcase. */
    MIRROR_DAY("MIRROR_DAY"),
    GLASS("GLASS", translucentBars = true),
    MARATHON("MARATHON");

    companion object {
        fun forDateSeed(dateSeed: Int): DailyModifier {
            val idx = ((dateSeed.toLong() and 0x7FFFFFFFL) % entries.size).toInt()
            return entries[idx]
        }
    }
}

/**
 * Effective simulation parameters derived from [GameMode] and optional [DailyModifier].
 */
data class ModeRules(
    val mode: GameMode,
    val modifier: DailyModifier? = null,
    val fairnessEnabled: Boolean = true,
    val reducedMotion: Boolean = false
) {
    val canDie: Boolean
        get() = mode != GameMode.ZEN && mode != GameMode.TUTORIAL

    val maxSlewUPerSec: Double
        get() = when (mode) {
            GameMode.CLASSIC -> 2.6
            GameMode.DAILY -> 2.6
            GameMode.ZEN -> 1.8
            GameMode.HARDCORE -> 3.2
            GameMode.PRACTICE_SEED -> 2.6
            GameMode.ECHO -> 2.6
            GameMode.TUTORIAL -> 1.5
        }

    fun gapWidth(score: Int): Double {
        if (mode == GameMode.TUTORIAL) return 30.0
        val base = when (mode) {
            GameMode.HARDCORE -> maxOf(13.2, Config.classicGapWidth(score) * 0.88)
            GameMode.ZEN -> Config.classicGapWidth(score) * 1.15
            else -> Config.classicGapWidth(score)
        }
        val modScale = modifier?.gapScale ?: 1.0
        return maxOf(12.0, base * modScale)
    }

    fun speed(score: Int): Double {
        if (mode == GameMode.TUTORIAL) return 44.0
        val base = when (mode) {
            GameMode.HARDCORE -> minOf(165.0, Config.SPEED_START + 1.5 * score)
            GameMode.ZEN -> Config.classicSpeed(score) * 0.70
            else -> Config.classicSpeed(score)
        }
        val modScale = modifier?.speedScale ?: 1.0
        return base * modScale
    }

    fun spawnIntervalSec(score: Int, spawnIndex: Int): Double {
        if (mode == GameMode.TUTORIAL) return 1.15
        val base = when (mode) {
            GameMode.HARDCORE -> maxOf(0.34, Config.SPAWN_START_SEC - 0.010 * score)
            GameMode.ZEN -> Config.classicSpawnIntervalSec(score) * 1.25
            else -> Config.classicSpawnIntervalSec(score)
        }
        val modScale = if (modifier != null) {
            if (spawnIndex % 2 == 0) modifier.spawnScaleEven else modifier.spawnScaleOdd
        } else 1.0
        return base * modScale
    }
}

/**
 * 7-character Crockford Base32 challenge code encoding a full 32-bit seed + 3-bit mode id (F7).
 */
object SeedCode {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val LENGTH = 7

    /** Encodes a full 32-bit [seed] and [mode] (3 bits) into a 7-character code. */
    fun encode(seed: Int, mode: GameMode): String {
        var packed = ((seed.toLong() and 0xFFFFFFFFL) shl 3) or (mode.codeBits and 0x7).toLong()
        val chars = CharArray(LENGTH)
        for (i in LENGTH - 1 downTo 0) {
            chars[i] = ALPHABET[(packed and 0x1FL).toInt()]
            packed = packed ushr 5
        }
        return String(chars)
    }

    /** Decodes a 7-character challenge code into (seed, mode), or null if invalid. */
    fun decode(raw: String): Pair<Int, GameMode>? {
        val clean = raw.trim().uppercase()
            .replace('O', '0')
            .replace('I', '1')
            .replace('L', '1')
        if (clean.length != LENGTH) return null
        var packed = 0L
        for (ch in clean) {
            val idx = ALPHABET.indexOf(ch)
            if (idx < 0) return null
            packed = (packed shl 5) or idx.toLong()
        }
        val mode = GameMode.fromCodeBits((packed and 0x7L).toInt())
        val seed = ((packed ushr 3) and 0xFFFFFFFFL).toInt()
        return seed to mode
    }
}
