package com.example.twin.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        RunEntity::class,
        BestEntity::class,
        ProfileEntity::class,
        UnlockEntity::class,
        MissionEntity::class,
        AchievementEntity::class,
        DailyEntity::class,
        TrailClaimEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class TwinDatabase : RoomDatabase() {
    abstract fun runDao(): RunDao
    abstract fun bestDao(): BestDao
    abstract fun profileDao(): ProfileDao
    abstract fun unlockDao(): UnlockDao
    abstract fun missionDao(): MissionDao
    abstract fun achievementDao(): AchievementDao
    abstract fun dailyDao(): DailyDao
    abstract fun trailClaimDao(): TrailClaimDao

    companion object {
        fun create(context: Context): TwinDatabase =
            Room.databaseBuilder(context.applicationContext, TwinDatabase::class.java, "twin.db")
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
