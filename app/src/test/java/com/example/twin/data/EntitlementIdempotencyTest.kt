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
class EntitlementIdempotencyTest {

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
    fun `starter bundle applied twice grants 350 coins only once and unlocks items once`() = runTest {
        repo.ensureInitialized("2026-12-03")
        val initialCoins = repo.observeProfile().first().coins

        repo.applyPurchaseEntitlement("starter_bundle", 350)
        repo.applyPurchaseEntitlement("starter_bundle", 350)

        val profile = repo.observeProfile().first()
        assertTrue(profile.starterBundleOwned)
        assertEquals(initialCoins + 350, profile.coins)

        val unlockedIds = db.unlockDao().getIds()
        assertEquals(1, unlockedIds.count { it == "orb_gold" })
        assertEquals(1, unlockedIds.count { it == "lane_matcha" })
        assertEquals(1, unlockedIds.count { it == "trail_ribbon" })
    }
}
