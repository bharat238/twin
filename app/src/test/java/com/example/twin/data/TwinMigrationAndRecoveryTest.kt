package com.example.twin.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.ChallengeStatsEntity
import com.example.twin.data.db.EntitlementEntity
import com.example.twin.data.db.TwinDatabase
import com.example.twin.platform.analytics.CrashReporter
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TwinMigrationAndRecoveryTest {

    private val dbNames = mutableListOf<String>()

    @After
    fun tearDown() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        dbNames.forEach { TwinDatabase.deleteDatabaseFiles(ctx, it) }
    }

    private fun seedV2Database(ctx: Context, dbName: String) {
        TwinDatabase.deleteDatabaseFiles(ctx, dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `runs` (`id` TEXT NOT NULL, `seed` INTEGER NOT NULL, `score` INTEGER NOT NULL, `passes` INTEGER NOT NULL, `nearMisses` INTEGER NOT NULL, `perfects` INTEGER NOT NULL, `maxSync` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `continued` INTEGER NOT NULL, `timestampUtc` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `profile` (`id` INTEGER NOT NULL, `coins` INTEGER NOT NULL, `bestScore` INTEGER NOT NULL, `lifetimePasses` INTEGER NOT NULL, `lifetimeRuns` INTEGER NOT NULL, `lifetimeNearMisses` INTEGER NOT NULL, `lifetimePerfects` INTEGER NOT NULL, `playTimeMs` INTEGER NOT NULL, `equippedOrbId` TEXT NOT NULL, PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `unlocks` (`cosmeticId` TEXT NOT NULL, `unlockedAt` INTEGER NOT NULL, PRIMARY KEY(`cosmeticId`))"
                        )
                        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                        db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'e4c0b9e0deb9c06803c955dca1c70994')")

                        db.execSQL(
                            "INSERT INTO `profile` VALUES(1, 320, 77, 150, 12, 9, 20, 180000, 'orb_teal')"
                        )
                        db.execSQL(
                            "INSERT INTO `runs` VALUES('run-v2', 42, 77, 77, 4, 8, 5, 65000, 0, 1796000000000)"
                        )
                        db.execSQL("INSERT INTO `unlocks` VALUES('orb_classic', 1000)")
                        db.execSQL("INSERT INTO `unlocks` VALUES('orb_teal', 2000)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        helper.writableDatabase.close()
        helper.close()
    }

    private fun seedV3Database(ctx: Context, dbName: String) {
        TwinDatabase.deleteDatabaseFiles(ctx, dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `runs` (`id` TEXT NOT NULL, `seed` INTEGER NOT NULL, `score` INTEGER NOT NULL, `passes` INTEGER NOT NULL, `nearMisses` INTEGER NOT NULL, `perfects` INTEGER NOT NULL, `maxSync` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `continued` INTEGER NOT NULL, `timestampUtc` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `profile` (`id` INTEGER NOT NULL, `coins` INTEGER NOT NULL, `bestScore` INTEGER NOT NULL, `lifetimePasses` INTEGER NOT NULL, `lifetimeRuns` INTEGER NOT NULL, `lifetimeNearMisses` INTEGER NOT NULL, `lifetimePerfects` INTEGER NOT NULL, `playTimeMs` INTEGER NOT NULL, `equippedOrbId` TEXT NOT NULL, PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `unlocks` (`cosmeticId` TEXT NOT NULL, `unlockedAt` INTEGER NOT NULL, PRIMARY KEY(`cosmeticId`))"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `entitlements` (`productId` TEXT NOT NULL, `state` TEXT NOT NULL, `purchaseTimeMs` INTEGER NOT NULL, `lastSeenMs` INTEGER NOT NULL, `purchaseTokenHash` TEXT NOT NULL, `acknowledged` INTEGER NOT NULL, PRIMARY KEY(`productId`))"
                        )

                        db.execSQL(
                            "INSERT INTO `profile` VALUES(1, 500, 95, 200, 15, 11, 25, 210000, 'orb_ember')"
                        )
                        db.execSQL(
                            "INSERT INTO `runs` VALUES('run-v3', 99, 95, 95, 2, 10, 7, 72000, 0, 1796500000000)"
                        )
                        db.execSQL("INSERT INTO `unlocks` VALUES('orb_classic', 1000)")
                        db.execSQL("INSERT INTO `unlocks` VALUES('orb_ember', 2500)")
                        db.execSQL("INSERT INTO `entitlements` VALUES('ad_free_lifetime', 'PURCHASED', 1000, 2000, 'hash', 1)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        helper.writableDatabase.close()
        helper.close()
    }

    @Test
    fun `migration 2 to 4 preserves profile runs unlocks and adds entitlements`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_migration_2_4.db"
        dbNames.add(dbName)
        seedV2Database(ctx, dbName)

        val migrated = Room.databaseBuilder(ctx, TwinDatabase::class.java, dbName)
            .addMigrations(TwinDatabase.MIGRATION_2_3, TwinDatabase.MIGRATION_3_4, TwinDatabase.MIGRATION_4_5, TwinDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()

        try {
            val profile = migrated.profileDao().get()!!
            assertEquals(320, profile.coins)
            assertEquals(77, profile.bestScore)
            assertEquals("orb_teal", profile.equippedOrbId)

            assertTrue(migrated.runDao().existsById("run-v2"))
            val unlocks = migrated.unlockDao().getIds().toSet()
            assertEquals(setOf("orb_classic", "orb_teal"), unlocks)

            migrated.entitlementDao().upsert(
                EntitlementEntity(
                    productId = "ad_free_lifetime",
                    state = "PURCHASED",
                    purchaseTimeMs = 1000L,
                    lastSeenMs = 2000L,
                    purchaseTokenHash = "abcd1234",
                    acknowledged = true
                )
            )
            assertEquals(1, migrated.entitlementDao().getAll().size)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun `migration 3 to 4 preserves data and adds challenge stats table`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_migration_3_4.db"
        dbNames.add(dbName)
        seedV3Database(ctx, dbName)

        val migrated = Room.databaseBuilder(ctx, TwinDatabase::class.java, dbName)
            .addMigrations(TwinDatabase.MIGRATION_2_3, TwinDatabase.MIGRATION_3_4, TwinDatabase.MIGRATION_4_5, TwinDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()

        try {
            val profile = migrated.profileDao().get()!!
            assertEquals(500, profile.coins)
            assertEquals(95, profile.bestScore)
            assertTrue(migrated.runDao().existsById("run-v3"))
            assertEquals(setOf("orb_classic", "orb_ember"), migrated.unlockDao().getIds().toSet())
            assertEquals(1, migrated.entitlementDao().getAll().size)

            migrated.challengeStatsDao().upsert(ChallengeStatsEntity(id = 1, wins = 5, updatedAtMs = 9999L))
            assertEquals(5, migrated.challengeStatsDao().get()?.wins)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun `release open recovers cleanly from schema mismatch without crashing`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_recovery_mismatch.db"
        dbNames.add(dbName)
        TwinDatabase.deleteDatabaseFiles(ctx, dbName)

        val corruptHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(99) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE bogus (x INTEGER PRIMARY KEY)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        corruptHelper.writableDatabase.close()
        corruptHelper.close()

        val recorded = mutableListOf<Throwable>()
        val spyReporter = object : CrashReporter {
            override fun recordNonFatal(throwable: Throwable) {
                recorded.add(throwable)
            }
        }

        val recovered = TwinDatabase.create(
            context = ctx,
            crashReporter = spyReporter,
            dbName = dbName,
            allowDebugDestructiveFallback = false,
            allowMainThreadQueries = true
        )
        try {
            assertEquals(null, recovered.profileDao().get())
            assertEquals(1, recorded.size)
            assertTrue(recovered.entitlementDao().getAll().isEmpty())
        } finally {
            recovered.close()
        }
    }
}
