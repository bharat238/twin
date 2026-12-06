package com.example.twin.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RunEntity::class,
        ProfileEntity::class,
        UnlockEntity::class,
        EntitlementEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class TwinDatabase : RoomDatabase() {
    abstract fun runDao(): RunDao
    abstract fun profileDao(): ProfileDao
    abstract fun unlockDao(): UnlockDao
    abstract fun entitlementDao(): EntitlementDao

    companion object {
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `entitlements` (" +
                        "`productId` TEXT NOT NULL, " +
                        "`state` TEXT NOT NULL, " +
                        "`purchaseTimeMs` INTEGER NOT NULL, " +
                        "`lastSeenMs` INTEGER NOT NULL, " +
                        "`purchaseTokenHash` TEXT NOT NULL, " +
                        "`acknowledged` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`productId`))"
                )
            }
        }

        fun create(context: Context): TwinDatabase =
            Room.databaseBuilder(context.applicationContext, TwinDatabase::class.java, "twin.db")
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(MIGRATION_2_3)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}

