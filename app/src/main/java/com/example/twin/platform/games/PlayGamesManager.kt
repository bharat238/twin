package com.example.twin.platform.games

import com.example.twin.domain.model.LeaderboardEntry
import com.example.twin.engine.GameMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Centralised Play Games Services v2 IDs. Replace placeholders before release.
 */
object GamesIds {
    const val LEADERBOARD_CLASSIC = "REPLACE_CLASSIC_LB_ID"
    const val LEADERBOARD_HARDCORE = "REPLACE_HARDCORE_LB_ID"
    const val LEADERBOARD_DAILY = "REPLACE_DAILY_LB_ID"
}

interface PlayGamesManager {
    val isSignedIn: StateFlow<Boolean>
    val playerName: StateFlow<String?>
    suspend fun signIn(): Boolean
    suspend fun submitScore(mode: GameMode, score: Int)
    suspend fun unlockAchievement(id: String)
    suspend fun loadLeaderboard(mode: GameMode): List<LeaderboardEntry>
}

class FakePlayGamesManager : PlayGamesManager {
    private val _signedIn = MutableStateFlow(false)
    override val isSignedIn: StateFlow<Boolean> = _signedIn
    private val _name = MutableStateFlow<String?>(null)
    override val playerName: StateFlow<String?> = _name

    override suspend fun signIn(): Boolean {
        _signedIn.value = false
        return false
    }

    override suspend fun submitScore(mode: GameMode, score: Int) {
        // Offline safe no-op; local Room database persists top runs
    }

    override suspend fun unlockAchievement(id: String) {
        // Offline safe no-op
    }

    override suspend fun loadLeaderboard(mode: GameMode): List<LeaderboardEntry> = emptyList()
}
