package com.example.twin.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class ClaimableRunTuple(
    val score: Int,
    val durationMs: Long
)

data class RunScoreTuple(
    val score: Int,
    val timestampUtc: Long
)

@Dao
interface RunDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(run: RunEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM runs WHERE id = :id)")
    suspend fun existsById(id: String): Boolean

    @Query("SELECT score, timestampUtc FROM runs ORDER BY score DESC, timestampUtc ASC LIMIT :limit")
    fun observeTopRuns(limit: Int): Flow<List<RunScoreTuple>>

    @Query("SELECT score, timestampUtc FROM runs ORDER BY timestampUtc DESC LIMIT :limit")
    fun observeRecentRuns(limit: Int): Flow<List<RunScoreTuple>>

    @Query(
        "SELECT score, durationMs FROM runs " +
            "WHERE score BETWEEN 1 AND 150 AND durationMs >= score * 300 AND durationMs <= 14400000 " +
            "ORDER BY score DESC, durationMs ASC, timestampUtc ASC LIMIT 1"
    )
    suspend fun getBestClaimableLegacyRun(): ClaimableRunTuple?

    @Query(
        "DELETE FROM runs WHERE id NOT IN (SELECT id FROM runs ORDER BY timestampUtc DESC LIMIT :keep) " +
            "AND id NOT IN (" +
            "SELECT id FROM runs " +
            "WHERE score BETWEEN 1 AND 150 AND durationMs >= score * 300 AND durationMs <= 14400000 " +
            "ORDER BY score DESC, durationMs ASC, timestampUtc ASC LIMIT 1" +
            ")"
    )
    suspend fun pruneOldRuns(keep: Int = 50)

    @Query("SELECT COUNT(*) FROM runs")
    suspend fun count(): Int

    @Query("DELETE FROM runs")
    suspend fun clearAll()
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profile WHERE id = 1")
    fun observe(): Flow<ProfileEntity?>

    @Query("SELECT bestScore FROM profile WHERE id = 1")
    fun observeBestScore(): Flow<Int?>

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
interface EntitlementDao {
    @Query("SELECT * FROM entitlements")
    fun observeAll(): Flow<List<EntitlementEntity>>

    @Query("SELECT * FROM entitlements")
    suspend fun getAll(): List<EntitlementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EntitlementEntity)

    @Query("DELETE FROM entitlements")
    suspend fun clearAll()
}

@Dao
interface ChallengeStatsDao {
    @Query("SELECT wins FROM challenge_stats WHERE id = 1")
    fun observeWins(): Flow<Int?>

    @Query("SELECT * FROM challenge_stats WHERE id = 1")
    suspend fun get(): ChallengeStatsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChallengeStatsEntity)

    @Query("DELETE FROM challenge_stats")
    suspend fun clearAll()
}

@Dao
interface WalletSyncDao {
    @Query("SELECT * FROM wallet_sync WHERE id = 1")
    suspend fun get(): WalletSyncEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WalletSyncEntity)
}

@Dao
interface WalletPendingBatchDao {
    @Query("SELECT * FROM wallet_pending_batches WHERE uid = :uid ORDER BY seq ASC LIMIT 1")
    suspend fun getOldest(uid: String): WalletPendingBatchEntity?

    @Query("SELECT SUM(delta) FROM wallet_pending_batches WHERE uid = :uid")
    suspend fun sumDeltaForUid(uid: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WalletPendingBatchEntity)

    @Query("DELETE FROM wallet_pending_batches WHERE uid = :uid AND seq = :seq")
    suspend fun delete(uid: String, seq: Long)

    @Query("DELETE FROM wallet_pending_batches WHERE uid = :uid")
    suspend fun deleteAllForUid(uid: String)
}

@Dao
interface WalletPendingCosmeticsDao {
    @Query("SELECT * FROM wallet_pending_cosmetics WHERE uid = :uid")
    suspend fun get(uid: String): WalletPendingCosmeticsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WalletPendingCosmeticsEntity)

    @Query("DELETE FROM wallet_pending_cosmetics WHERE uid = :uid")
    suspend fun delete(uid: String)
}
