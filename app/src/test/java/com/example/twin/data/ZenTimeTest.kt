package com.example.twin.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.repo.TwinRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ZenTimeTest {

    private lateinit var db: TwinDatabase
    private lateinit var repo: TwinRepositoryImpl

    @Before
    fun setup() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, TwinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TwinRepositoryImpl(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `addZenTime accumulates zen and play time and unlocks still water once`() = runTest {
        repo.ensureInitialized("2026-12-03")

        val u1 = repo.addZenTime(300_000L)
        assertTrue(u1.isEmpty())
        val p1 = repo.observeProfile().first()
        assertEquals(300_000L, p1.zenTimeMs)
        assertEquals(300_000L, p1.playTimeMs)

        val u2 = repo.addZenTime(300_000L)
        assertEquals(listOf("zen_10min"), u2)
        val p2 = repo.observeProfile().first()
        assertEquals(600_000L, p2.zenTimeMs)
        assertEquals(600_000L, p2.playTimeMs)
        assertTrue("zen_10min" in db.achievementDao().getUnlockedIds())

        val u3 = repo.addZenTime(1_000L)
        assertTrue(u3.isEmpty())
        assertEquals(1, db.achievementDao().getUnlockedIds().count { it == "zen_10min" })

        val u0 = repo.addZenTime(0L)
        val uNeg = repo.addZenTime(-5L)
        assertTrue(u0.isEmpty())
        assertTrue(uNeg.isEmpty())
        assertEquals(601_000L, repo.observeProfile().first().zenTimeMs)
    }
}
