package com.example.twin.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.RunEntity
import com.example.twin.data.db.TwinDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunDaoGhostSeedTest {

    private lateinit var db: TwinDatabase

    @Before
    fun setup() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, TwinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun entity(id: String, seed: Int, score: Int, continued: Boolean, ghost: ByteArray) = RunEntity(
        id = id,
        mode = "CLASSIC",
        seed = seed,
        score = score,
        passes = score,
        nearMisses = 0,
        perfects = 0,
        maxSync = 0,
        durationMs = 5_000L,
        continued = continued,
        modifierId = null,
        timestampUtc = 1796136800000L,
        dayKey = "2026-12-03",
        ghostBlob = ghost
    )

    @Test
    fun `getBestGhostForSeed returns best non-continued ghost on exact seed`() = runTest {
        val ghostA = byteArrayOf(0x42, 0x00, 0x01, 0x10, 0x00)
        val ghostB = byteArrayOf(0x42, 0x00, 0x01, 0x20, 0x00)
        val ghostC = byteArrayOf(0x42, 0x00, 0x01, 0x30, 0x00)
        val ghostCont = byteArrayOf(0x42, 0x00, 0x01, 0x40, 0x00)

        db.runDao().insertIfAbsent(entity("r1", seed = 5, score = 10, continued = false, ghost = ghostA))
        db.runDao().insertIfAbsent(entity("r2", seed = 5, score = 30, continued = false, ghost = ghostB))
        db.runDao().insertIfAbsent(entity("r3", seed = 5, score = 80, continued = true, ghost = ghostCont))
        db.runDao().insertIfAbsent(entity("r4", seed = 6, score = 99, continued = false, ghost = ghostC))

        assertArrayEquals(ghostB, db.runDao().getBestGhostForSeed("CLASSIC", 5))
        assertArrayEquals(ghostC, db.runDao().getBestGhostForSeed("CLASSIC", 6))
        assertNull(db.runDao().getBestGhostForSeed("CLASSIC", 7))
    }
}
