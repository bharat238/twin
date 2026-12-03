package com.example.twin.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class RunStatTuple(
    val score: Int,
    val dayKey: String
)

data class RunLeaderboardTuple(
    val score: Int,
    val timestampUtc: Long
)

@Dao
interface RunDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(run: RunEntity): Long

    @Query("SELECT * FROM runs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): RunEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM runs WHERE id = :id)")
    suspend fun existsById(id: String): Boolean

    @Query("SELECT score, timestampUtc FROM runs WHERE mode = :mode AND continued = 0 ORDER BY score DESC, timestampUtc ASC LIMIT :limit")
    fun observeTopRuns(mode: String, limit: Int): Flow<List<RunLeaderboardTuple>>

    @Query("SELECT score, dayKey FROM runs ORDER BY timestampUtc DESC")
    fun observeRunStats(): Flow<List<RunStatTuple>>

    @Query("SELECT ghostBlob FROM runs WHERE mode = :mode AND dayKey = :dayKey AND ghostBlob IS NOT NULL ORDER BY score DESC LIMIT 1")
    suspend fun getBestGhostForDay(mode: String, dayKey: String): ByteArray?

    @Query("SELECT ghostBlob FROM runs WHERE mode = :mode AND seed = :seed AND continued = 0 AND ghostBlob IS NOT NULL ORDER BY score DESC LIMIT 1")
    suspend fun getBestGhostForSeed(mode: String, seed: Int): ByteArray?

    @Query("DELETE FROM runs")
    suspend fun clearAll()
}

@Dao
interface BestDao {
    @Query("SELECT * FROM bests")
    fun observeAll(): Flow<List<BestEntity>>

    @Query("SELECT score FROM bests WHERE mode = :mode LIMIT 1")
    fun observeScore(mode: String): Flow<Int?>

    @Query("SELECT * FROM bests WHERE mode = :mode LIMIT 1")
    suspend fun get(mode: String): BestEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(best: BestEntity)

    @Query("DELETE FROM bests")
    suspend fun clearAll()
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profile WHERE id = 1")
    fun observe(): Flow<ProfileEntity?>

    @Query("SELECT * FROM profile WHERE id = 1")
    suspend fun get(): ProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ProfileEntity)
}

@Dao
interface UnlockDao {
    @Query("SELECT cosmeticId FROM unlocks")
    fun observeIds(): Flow<List<String>>

    @Query("SELECT cosmeticId FROM unlocks")
    suspend fun getIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(unlocks: List<UnlockEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(unlock: UnlockEntity)

    @Query("DELETE FROM unlocks")
    suspend fun clearAll()
}

@Dao
interface MissionDao {
    @Query("SELECT * FROM missions WHERE dayKey = :dayKey ORDER BY slot ASC")
    fun observeForDay(dayKey: String): Flow<List<MissionEntity>>

    @Query("SELECT * FROM missions WHERE dayKey = :dayKey ORDER BY slot ASC")
    suspend fun getForDay(dayKey: String): List<MissionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(missions: List<MissionEntity>)

    @Query("DELETE FROM missions")
    suspend fun clearAll()
}

@Dao
interface AchievementDao {
    @Query("SELECT * FROM achievements")
    fun observeAll(): Flow<List<AchievementEntity>>

    @Query("SELECT id FROM achievements")
    suspend fun getUnlockedIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<AchievementEntity>)

    @Query("DELETE FROM achievements")
    suspend fun clearAll()
}

@Dao
interface DailyDao {
    @Query("SELECT * FROM daily_state WHERE dayKey = :dayKey")
    fun observe(dayKey: String): Flow<DailyEntity?>

    @Query("SELECT * FROM daily_state WHERE dayKey = :dayKey")
    suspend fun get(dayKey: String): DailyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DailyEntity)

    @Query("DELETE FROM daily_state")
    suspend fun clearAll()
}

@Dao
interface TrailClaimDao {
    @Query("SELECT milestoneIndex FROM trail_claims")
    fun observeClaimed(): Flow<List<Int>>

    @Query("SELECT milestoneIndex FROM trail_claims WHERE milestoneIndex = :idx")
    suspend fun isClaimed(idx: Int): Int?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(claim: TrailClaimEntity)

    @Query("DELETE FROM trail_claims")
    suspend fun clearAll()
}
