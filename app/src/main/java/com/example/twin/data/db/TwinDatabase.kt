package com.example.twin.data.db

import android.content.Context
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.example.BuildConfig
import com.example.twin.platform.analytics.CrashReporter
import java.io.File
import kotlinx.coroutines.CancellationException

@Database(
    entities = [
        RunEntity::class,
        ProfileEntity::class,
        UnlockEntity::class,
        EntitlementEntity::class,
        ChallengeStatsEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class TwinDatabase : RoomDatabase() {
    abstract fun runDao(): RunDao
    abstract fun profileDao(): ProfileDao
    abstract fun unlockDao(): UnlockDao
    abstract fun entitlementDao(): EntitlementDao
    abstract fun challengeStatsDao(): ChallengeStatsDao

    companion object {
        private const val TAG = "TwinDatabase"
        const val DEFAULT_DB_NAME = "twin.db"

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

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `challenge_stats` (" +
                        "`id` INTEGER NOT NULL, " +
                        "`wins` INTEGER NOT NULL, " +
                        "`updatedAtMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
            }
        }

        fun create(
            context: Context,
            crashReporter: CrashReporter? = null,
            dbName: String = DEFAULT_DB_NAME,
            allowDebugDestructiveFallback: Boolean = BuildConfig.DEBUG,
            allowMainThreadQueries: Boolean = false
        ): TwinDatabase {
            val appContext = context.applicationContext
            val builder = Room.databaseBuilder(appContext, TwinDatabase::class.java, dbName)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                .openHelperFactory(RecoveringOpenHelperFactory(appContext, dbName, crashReporter))

            if (allowDebugDestructiveFallback) {
                builder.fallbackToDestructiveMigration(dropAllTables = true)
            }
            if (allowMainThreadQueries) {
                builder.allowMainThreadQueries()
            }
            return builder.build()
        }

        fun deleteDatabaseFiles(context: Context, dbName: String = DEFAULT_DB_NAME) {
            val appContext = context.applicationContext
            runCatching { appContext.deleteDatabase(dbName) }
            val dbPath = appContext.getDatabasePath(dbName)
            listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
                val f = File("${dbPath.absolutePath}$suffix")
                if (f.exists()) {
                    runCatching { f.delete() }
                }
            }
        }
    }
}

private class RecoveringOpenHelperFactory(
    private val context: Context,
    private val dbName: String,
    private val crashReporter: CrashReporter?
) : SupportSQLiteOpenHelper.Factory {
    private val delegate = FrameworkSQLiteOpenHelperFactory()

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val inner = delegate.create(configuration)
        return RecoveringOpenHelper(context, dbName, crashReporter, inner)
    }
}

private class RecoveringOpenHelper(
    private val context: Context,
    private val dbName: String,
    private val crashReporter: CrashReporter?,
    private val delegate: SupportSQLiteOpenHelper
) : SupportSQLiteOpenHelper {

    override val databaseName: String?
        get() = delegate.databaseName

    override fun setWriteAheadLoggingEnabled(enabled: Boolean) {
        delegate.setWriteAheadLoggingEnabled(enabled)
    }

    override val writableDatabase: SupportSQLiteDatabase
        get() = openWithRecovery { delegate.writableDatabase }

    override val readableDatabase: SupportSQLiteDatabase
        get() = openWithRecovery { delegate.readableDatabase }

    override fun close() {
        delegate.close()
    }

    private fun openWithRecovery(openBlock: () -> SupportSQLiteDatabase): SupportSQLiteDatabase {
        return try {
            openBlock()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t !is IllegalStateException && t !is SQLiteException) throw t
            Log.e("TwinDatabase", "Database open/migration failed; recreating cleanly", t)
            runCatching { crashReporter?.recordNonFatal(t) }
            runCatching { delegate.close() }
            TwinDatabase.deleteDatabaseFiles(context, dbName)
            openBlock()
        }
    }
}
