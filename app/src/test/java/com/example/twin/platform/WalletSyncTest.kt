package com.example.twin.platform

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.db.UnlockEntity
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.repo.CloudWalletSnapshot
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WalletSyncTest {

    private val openDbs = mutableListOf<TwinDatabase>()
    private val diskDbNames = mutableListOf<String>()

    @After
    fun tearDown() {
        openDbs.forEach { runCatching { it.close() } }
        openDbs.clear()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        diskDbNames.forEach { TwinDatabase.deleteDatabaseFiles(ctx, it) }
        diskDbNames.clear()
    }

    private suspend fun newDeviceDb(): Pair<TwinDatabase, TwinRepositoryImpl> {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, TwinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        openDbs.add(db)
        val repo = TwinRepositoryImpl(db)
        repo.ensureInitialized()
        return db to repo
    }

    private fun newBackend(
        world: FakeSocialWorld,
        store: InMemorySocialStore,
        repo: TwinRepositoryImpl
    ): FakeSocialBackend = FakeSocialBackend(
        store = store,
        world = world,
        onCloudBestRestored = { repo.restoreBestScore(it) },
        onLocalIdentityCleared = { repo.clearScoreAndRuns() },
        walletSyncBridge = repo
    )

    private fun seedV4Database(ctx: Context, dbName: String) {
        TwinDatabase.deleteDatabaseFiles(ctx, dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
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
                            "CREATE TABLE IF NOT EXISTS `challenge_stats` (`id` INTEGER NOT NULL, `wins` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "INSERT INTO `profile` VALUES(1, 420, 88, 190, 14, 10, 22, 195000, 'orb_ember')"
                        )
                        db.execSQL(
                            "INSERT INTO `runs` VALUES('run-v4', 11, 88, 88, 3, 9, 6, 61000, 0, 1796600000000)"
                        )
                        db.execSQL("INSERT INTO `unlocks` VALUES('orb_classic', 1000)")
                        db.execSQL("INSERT INTO `unlocks` VALUES('orb_teal', 2000)")
                        db.execSQL("INSERT INTO `unlocks` VALUES('orb_ember', 3000)")
                        db.execSQL("INSERT INTO `entitlements` VALUES('ad_free_lifetime', 'PURCHASED', 1000, 2000, 'h', 1)")
                        db.execSQL("INSERT INTO `challenge_stats` VALUES(1, 4, 4000)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        helper.writableDatabase.close()
        helper.close()
    }

    @Test
    fun `reinstall restores cloud coins owned skins and equipped orb`() = runBlocking {
        val world = FakeSocialWorld()

        // Device 1: Google sign-in, earn coins, buy & equip orb_teal.
        val (db1, repo1) = newDeviceDb()
        val store1 = InMemorySocialStore()
        val backend1 = newBackend(world, store1, repo1)

        assertTrue(backend1.signInOrLinkWithGoogle("tok_reinstall").isSuccess)
        val prof = backend1.createProfile("Alice", "orb_classic", 0, 0).getOrThrow()
        repo1.addGiftCoins(25)
        repo1.addGiftCoins(25)
        // Earn enough coins to buy orb_teal (150) via runs.
        repo1.applyRunSummary(
            RunSummary(
                runId = "r1",
                seed = 1,
                score = 100,
                passes = 100,
                nearMisses = 5,
                perfects = 5,
                maxSync = 5,
                durationMs = 40_000L,
                continued = false,
                deathLane = 0,
                deathX = 0.0,
                requiredSlewAtDeath = 0.0,
                timestampUtcMs = 1_700_000_001_000L
            )
        )
        val coinsBeforeBuy = db1.profileDao().get()!!.coins
        assertTrue(coinsBeforeBuy >= 150)
        assertTrue(repo1.purchaseOrbSkin("orb_teal"))
        val expectedCoins = db1.profileDao().get()!!.coins
        assertTrue(backend1.syncWallet().isSuccess)
        assertEquals(expectedCoins, world.walletsByUid[prof.uid]!!.coins)
        assertTrue("orb_teal" in world.walletsByUid[prof.uid]!!.ownedSkinIds)
        assertEquals("orb_teal", world.walletsByUid[prof.uid]!!.equippedOrbId)

        // Device 2 (fresh install / reinstall — empty DB, new deviceId, empty social store).
        val (db2, repo2) = newDeviceDb()
        val store2 = InMemorySocialStore()
        val backend2 = newBackend(world, store2, repo2)
        assertEquals(0, db2.profileDao().get()!!.coins)
        assertFalse("orb_teal" in db2.unlockDao().getIds())

        assertTrue(backend2.signInOrLinkWithGoogle("tok_reinstall").isSuccess)
        assertEquals(expectedCoins, db2.profileDao().get()!!.coins)
        assertTrue("orb_teal" in db2.unlockDao().getIds())
        assertEquals("orb_teal", db2.profileDao().get()!!.equippedOrbId)
    }

    @Test
    fun `retry after crash before local ack adds batch coins only once`() = runBlocking {
        val world = FakeSocialWorld()
        val (db, repo) = newDeviceDb()
        val store = InMemorySocialStore()
        val backend = newBackend(world, store, repo)

        assertTrue(backend.signInOrLinkWithGoogle("tok_crash").isSuccess)
        val prof = backend.createProfile("CrashTest", "orb_classic", 0, 0).getOrThrow()
        world.walletsByUid[prof.uid] = FakeSocialWorld.FakeWalletDoc(
            coins = 100,
            ownedSkinIds = CosmeticCatalog.starterIds,
            equippedOrbId = "orb_classic",
            applied = LinkedHashMap()
        )
        // Earn 25 coins locally, freeze batch as seq=1.
        repo.addGiftCoins(25)
        val snap = repo.prepareSyncBatch(prof.uid)
        val batch = requireNotNull(snap.pendingBatch)
        assertEquals(25L, batch.delta)

        // Simulate server committing batch seq=1, then app crashing BEFORE local ack.
        world.walletsByUid[prof.uid] = FakeSocialWorld.FakeWalletDoc(
            coins = 125,
            ownedSkinIds = CosmeticCatalog.starterIds,
            equippedOrbId = "orb_classic",
            applied = linkedMapOf(batch.deviceId to batch.seq)
        )

        // Retry syncWallet() -> sees applied[deviceId] >= batch.seq, must NOT add 25 again!
        assertTrue(backend.syncWallet().isSuccess)
        assertEquals(125, world.walletsByUid[prof.uid]!!.coins)
        assertEquals(125, db.profileDao().get()!!.coins)
    }

    @Test
    fun `guest 50 plus cloud 100 equals 150 once`() = runBlocking {
        val world = FakeSocialWorld()
        // Pre-seed cloud account with 100 coins and orb_ember.
        val seedStore = InMemorySocialStore()
        val seedBackend = FakeSocialBackend(store = seedStore, world = world)
        assertTrue(seedBackend.signInOrLinkWithGoogle("tok_merge").isSuccess)
        val prof = seedBackend.createProfile("Merger", "orb_classic", 0, 0).getOrThrow()
        world.walletsByUid[prof.uid] = FakeSocialWorld.FakeWalletDoc(
            coins = 100,
            ownedSkinIds = CosmeticCatalog.starterIds + "orb_ember",
            equippedOrbId = "orb_ember",
            applied = LinkedHashMap()
        )

        // Fresh guest phone earns 50 coins and unlocks orb_teal locally.
        val (db, repo) = newDeviceDb()
        val store = InMemorySocialStore()
        val backend = newBackend(world, store, repo)
        repo.addGiftCoins(25)
        repo.addGiftCoins(25)
        db.unlockDao().insert(UnlockEntity("orb_teal", 1_000L))
        assertEquals(50, db.profileDao().get()!!.coins)

        // First sign-in merges guest 50 + cloud 100 = 150 and unions skins.
        assertTrue(backend.signInOrLinkWithGoogle("tok_merge").isSuccess)
        assertEquals(150, world.walletsByUid[prof.uid]!!.coins)
        assertEquals(150, db.profileDao().get()!!.coins)
        val cloudSkins = world.walletsByUid[prof.uid]!!.ownedSkinIds
        assertTrue("orb_ember" in cloudSkins)
        assertTrue("orb_teal" in cloudSkins)

        // Syncing again must NOT add 50 a second time.
        assertTrue(backend.syncWallet().isSuccess)
        assertEquals(150, world.walletsByUid[prof.uid]!!.coins)
        assertEquals(150, db.profileDao().get()!!.coins)
    }

    @Test
    fun `account B gets nothing from account A and offline batch stays for A`() = runBlocking {
        val world = FakeSocialWorld()
        val (db, repo) = newDeviceDb()
        val store = InMemorySocialStore()
        val backend = newBackend(world, store, repo)

        // Account A signs in, earns 25 online, unlocks orb_teal.
        assertTrue(backend.signInOrLinkWithGoogle("tok_a").isSuccess)
        val profA = backend.createProfile("Alpha", "orb_classic", 0, 0).getOrThrow()
        repo.addGiftCoins(25)
        db.unlockDao().insert(UnlockEntity("orb_teal", 1_000L))
        assertTrue(backend.syncWallet().isSuccess)
        assertEquals(25, world.walletsByUid[profA.uid]!!.coins)

        // Account A goes offline and earns another 25, then signs out offline.
        backend.simulateNetworkError = true
        repo.addGiftCoins(25)
        assertTrue(backend.signOutSocial().isSuccess)

        // Local phone wallet is cleared (starter skins only).
        assertEquals(0, db.profileDao().get()!!.coins)
        assertEquals(CosmeticCatalog.starterIds, db.unlockDao().getIds().toSet())

        // Account B signs in online -> gets 0 coins and only starter skins (nothing from A!).
        backend.simulateNetworkError = false
        assertTrue(backend.signInOrLinkWithGoogle("tok_b").isSuccess)
        val profB = backend.createProfile("Beta", "orb_classic", 0, 0).getOrThrow()
        assertEquals(0, db.profileDao().get()!!.coins)
        assertEquals(0, world.walletsByUid[profB.uid]!!.coins)
        assertFalse("orb_teal" in db.unlockDao().getIds())
        assertFalse("orb_teal" in world.walletsByUid[profB.uid]!!.ownedSkinIds)

        // Sign out B and sign back in as A online -> A gets 25 + 25 = 50 and orb_teal back!
        assertTrue(backend.signOutSocial().isSuccess)
        assertTrue(backend.signInOrLinkWithGoogle("tok_a").isSuccess)
        assertEquals(50, world.walletsByUid[profA.uid]!!.coins)
        assertEquals(50, db.profileDao().get()!!.coins)
        assertTrue("orb_teal" in db.unlockDao().getIds())
    }

    @Test
    fun `guest makes no wallet sync calls and stores nothing in cloud`() = runBlocking {
        val world = FakeSocialWorld()
        val (db, repo) = newDeviceDb()
        val store = InMemorySocialStore()
        val backend = newBackend(world, store, repo)

        repo.addGiftCoins(25)
        repo.applyRunSummary(
            RunSummary(
                runId = "guest_r1",
                seed = 3,
                score = 20,
                passes = 20,
                nearMisses = 1,
                perfects = 1,
                maxSync = 2,
                durationMs = 10_000L,
                continued = false,
                deathLane = 0,
                deathX = 0.0,
                requiredSlewAtDeath = 0.0,
                timestampUtcMs = 1_700_000_002_000L
            )
        )
        assertTrue(backend.syncWallet().isSuccess)
        assertEquals(0, backend.walletSyncCallCount)
        assertTrue(world.walletsByUid.isEmpty())
        assertTrue(world.usersByUid.isEmpty())
        assertTrue(db.profileDao().get()!!.coins > 0)
    }

    @Test
    fun `migration 4 to 5 keeps coins best score skins and equipped orb and seeds pending delta`() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_migration_4_5.db"
        diskDbNames.add(dbName)
        seedV4Database(ctx, dbName)

        val migrated = Room.databaseBuilder(ctx, TwinDatabase::class.java, dbName)
            .addMigrations(TwinDatabase.MIGRATION_2_3, TwinDatabase.MIGRATION_3_4, TwinDatabase.MIGRATION_4_5, TwinDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        openDbs.add(migrated)

        val profile = migrated.profileDao().get()!!
        assertEquals(420, profile.coins)
        assertEquals(88, profile.bestScore)
        assertEquals("orb_ember", profile.equippedOrbId)
        assertEquals(setOf("orb_classic", "orb_teal", "orb_ember"), migrated.unlockDao().getIds().toSet())
        assertTrue(migrated.runDao().existsById("run-v4"))
        assertEquals(1, migrated.entitlementDao().getAll().size)
        assertEquals(4, migrated.challengeStatsDao().get()?.wins)

        val ws = migrated.walletSyncDao().get()!!
        assertEquals(420L, ws.pendingCoinDelta)
        assertTrue(ws.deviceId.isNotBlank())
        assertTrue(ws.equippedDirty)
    }

    @Test
    fun `deleteProfile removes cloud wallet`() = runBlocking {
        val world = FakeSocialWorld()
        val (db, repo) = newDeviceDb()
        val store = InMemorySocialStore()
        val backend = newBackend(world, store, repo)

        assertTrue(backend.signInOrLinkWithGoogle("tok_del_wallet").isSuccess)
        val prof = backend.createProfile("DelWallet", "orb_classic", 0, 0).getOrThrow()
        repo.addGiftCoins(25)
        assertTrue(backend.syncWallet().isSuccess)
        assertTrue(world.walletsByUid.containsKey(prof.uid))

        assertTrue(backend.deleteProfile().isSuccess)
        assertFalse(world.walletsByUid.containsKey(prof.uid))
        assertEquals(null, db.walletPendingBatchDao().getOldest(prof.uid))
        assertEquals(null, db.walletPendingCosmeticsDao().get(prof.uid))
    }

    @Test
    fun `resetLocalProgress clears local state without wiping cloud wallet and reconnect restores it`() = runBlocking {
        val world = FakeSocialWorld()
        val (db, repo) = newDeviceDb()
        val store = InMemorySocialStore()
        val backend = newBackend(world, store, repo)

        assertTrue(backend.signInOrLinkWithGoogle("tok_reset").isSuccess)
        val prof = backend.createProfile("ResetUser", "orb_classic", 0, 0).getOrThrow()
        repo.addGiftCoins(25)
        db.unlockDao().insert(UnlockEntity("orb_teal", 1_000L))
        repo.equipOrbSkin("orb_teal")
        assertTrue(backend.syncWallet().isSuccess)
        assertEquals(25, world.walletsByUid[prof.uid]!!.coins)

        repo.resetLocalProgress()
        assertEquals(0, db.profileDao().get()!!.coins)
        assertEquals(CosmeticCatalog.starterIds, db.unlockDao().getIds().toSet())

        assertTrue(backend.syncWallet().isSuccess)
        assertEquals(25, db.profileDao().get()!!.coins)
        assertTrue("orb_teal" in db.unlockDao().getIds())
        assertEquals("orb_teal", db.profileDao().get()!!.equippedOrbId)
    }

    @Test
    fun `coins never drop below zero even if negative batch exceeds cloud balance`() = runBlocking {
        val world = FakeSocialWorld()
        val (db, repo) = newDeviceDb()
        val store = InMemorySocialStore()
        val backend = newBackend(world, store, repo)

        assertTrue(backend.signInOrLinkWithGoogle("tok_floor").isSuccess)
        val prof = backend.createProfile("FloorUser", "orb_classic", 0, 0).getOrThrow()
        world.walletsByUid[prof.uid] = FakeSocialWorld.FakeWalletDoc(
            coins = 50,
            ownedSkinIds = CosmeticCatalog.starterIds,
            equippedOrbId = "orb_classic",
            applied = LinkedHashMap()
        )
        // Simulate offline spend exceeding cloud balance (e.g. another device already spent 100).
        db.walletSyncDao().upsert(
            db.walletSyncDao().get()!!.copy(ownerUid = prof.uid, pendingCoinDelta = -100L)
        )
        assertTrue(backend.syncWallet().isSuccess)
        assertEquals(0, world.walletsByUid[prof.uid]!!.coins)
        assertEquals(0, db.profileDao().get()!!.coins)
    }

    @Test
    fun `offline skin purchase and equip survives failed sign-out stays hidden from guest and B and restores for A`() = runBlocking {
        val world = FakeSocialWorld()
        val (db, repo) = newDeviceDb()
        val store = InMemorySocialStore()
        val backend = newBackend(world, store, repo)

        // Account A starts with 300 coins in cloud and only starter skins.
        assertTrue(backend.signInOrLinkWithGoogle("tok_offline_buy").isSuccess)
        val profA = backend.createProfile("BuyerA", "orb_classic", 0, 0).getOrThrow()
        world.walletsByUid[profA.uid] = FakeSocialWorld.FakeWalletDoc(
            coins = 300,
            ownedSkinIds = CosmeticCatalog.starterIds,
            equippedOrbId = "orb_classic",
            applied = LinkedHashMap()
        )
        assertTrue(backend.syncWallet().isSuccess)
        assertEquals(300, db.profileDao().get()!!.coins)

        // A goes offline, buys and equips orb_teal (150 coins).
        backend.simulateNetworkError = true
        val cost = CosmeticCatalog.byId("orb_teal")!!.costCoins
        assertTrue(repo.purchaseOrbSkin("orb_teal"))
        assertEquals(300 - cost, db.profileDao().get()!!.coins)
        assertEquals("orb_teal", db.profileDao().get()!!.equippedOrbId)
        assertTrue("orb_teal" in db.unlockDao().getIds())

        // A signs out offline -> syncWalletLocked() fails.
        assertTrue(backend.signOutSocial().isSuccess)

        // Guest sees cleared local wallet (no A coins, no A skin, classic orb).
        assertEquals(0, db.profileDao().get()!!.coins)
        assertEquals(CosmeticCatalog.starterIds, db.unlockDao().getIds().toSet())
        assertEquals("orb_classic", db.profileDao().get()!!.equippedOrbId)

        // Account B signs in online -> B gets nothing from A.
        backend.simulateNetworkError = false
        assertTrue(backend.signInOrLinkWithGoogle("tok_other_b").isSuccess)
        val profB = backend.createProfile("OtherB", "orb_classic", 0, 0).getOrThrow()
        assertEquals(0, db.profileDao().get()!!.coins)
        assertEquals(0, world.walletsByUid[profB.uid]!!.coins)
        assertFalse("orb_teal" in db.unlockDao().getIds())
        assertFalse("orb_teal" in world.walletsByUid[profB.uid]!!.ownedSkinIds)
        assertEquals("orb_classic", world.walletsByUid[profB.uid]!!.equippedOrbId)

        // Switch back to A online -> A gets deducted coins, orb_teal owned, AND orb_teal equipped in both Room & cloud!
        assertTrue(backend.signOutSocial().isSuccess)
        assertTrue(backend.signInOrLinkWithGoogle("tok_offline_buy").isSuccess)
        assertEquals(300 - cost, world.walletsByUid[profA.uid]!!.coins)
        assertEquals(300 - cost, db.profileDao().get()!!.coins)
        assertTrue("orb_teal" in world.walletsByUid[profA.uid]!!.ownedSkinIds)
        assertTrue("orb_teal" in db.unlockDao().getIds())
        assertEquals("orb_teal", world.walletsByUid[profA.uid]!!.equippedOrbId)
        assertEquals("orb_teal", db.profileDao().get()!!.equippedOrbId)
    }

    @Test
    fun `offline equip of already-owned skin survives failed sign-out with zero coin delta`() = runBlocking {
        val world = FakeSocialWorld()
        val (db, repo) = newDeviceDb()
        val store = InMemorySocialStore()
        val backend = newBackend(world, store, repo)

        assertTrue(backend.signInOrLinkWithGoogle("tok_equip_only").isSuccess)
        val profA = backend.createProfile("EquipA", "orb_classic", 0, 0).getOrThrow()
        world.walletsByUid[profA.uid] = FakeSocialWorld.FakeWalletDoc(
            coins = 100,
            ownedSkinIds = CosmeticCatalog.starterIds + "orb_teal",
            equippedOrbId = "orb_classic",
            applied = LinkedHashMap()
        )
        assertTrue(backend.syncWallet().isSuccess)

        // Equip orb_teal offline (delta == 0, equippedDirty == true), then sign out offline.
        backend.simulateNetworkError = true
        repo.equipOrbSkin("orb_teal")
        assertEquals("orb_teal", db.profileDao().get()!!.equippedOrbId)
        assertTrue(backend.signOutSocial().isSuccess)

        // Guest sees orb_classic.
        assertEquals("orb_classic", db.profileDao().get()!!.equippedOrbId)
        assertEquals(CosmeticCatalog.starterIds, db.unlockDao().getIds().toSet())

        // Account A signs back in online -> orb_teal equip is restored and uploaded to cloud.
        backend.simulateNetworkError = false
        assertTrue(backend.signInOrLinkWithGoogle("tok_equip_only").isSuccess)
        assertEquals("orb_teal", world.walletsByUid[profA.uid]!!.equippedOrbId)
        assertEquals("orb_teal", db.profileDao().get()!!.equippedOrbId)
    }

    @Test
    fun `offline account switch preserves A unsynced purchased and equipped skin without leaking to B`() = runBlocking {
        val world = FakeSocialWorld()
        val (db, repo) = newDeviceDb()
        val store = InMemorySocialStore()
        val backend = newBackend(world, store, repo)

        // Pre-seed Account B in cloud.
        val seedStore = InMemorySocialStore()
        val seedBackend = FakeSocialBackend(store = seedStore, world = world)
        assertTrue(seedBackend.signInOrLinkWithGoogle("tok_switch_b").isSuccess)
        val profB = seedBackend.createProfile("SwitchB", "orb_classic", 0, 0).getOrThrow()
        world.walletsByUid[profB.uid] = FakeSocialWorld.FakeWalletDoc(
            coins = 40,
            ownedSkinIds = CosmeticCatalog.starterIds,
            equippedOrbId = "orb_classic",
            applied = LinkedHashMap()
        )

        // Account A signs in with 300 coins.
        assertTrue(backend.signInOrLinkWithGoogle("tok_switch_a").isSuccess)
        val profA = backend.createProfile("SwitchA", "orb_classic", 0, 0).getOrThrow()
        world.walletsByUid[profA.uid] = FakeSocialWorld.FakeWalletDoc(
            coins = 300,
            ownedSkinIds = CosmeticCatalog.starterIds,
            equippedOrbId = "orb_classic",
            applied = LinkedHashMap()
        )
        assertTrue(backend.syncWallet().isSuccess)

        // A buys and equips orb_teal while wallet sync is failing, then directly switches to B.
        backend.simulateWalletSyncError = true
        val cost = CosmeticCatalog.byId("orb_teal")!!.costCoins
        assertTrue(repo.purchaseOrbSkin("orb_teal"))
        assertTrue(backend.signInOrLinkWithGoogle("tok_switch_b", confirmSwitch = true).isSuccess)

        // B comes online and syncs -> B must NOT get A's orb_teal, equipped orb, or coin delta.
        backend.simulateWalletSyncError = false
        assertTrue(backend.syncWallet().isSuccess)
        assertEquals(40, world.walletsByUid[profB.uid]!!.coins)
        assertEquals(40, db.profileDao().get()!!.coins)
        assertFalse("orb_teal" in world.walletsByUid[profB.uid]!!.ownedSkinIds)
        assertFalse("orb_teal" in db.unlockDao().getIds())
        assertEquals("orb_classic", world.walletsByUid[profB.uid]!!.equippedOrbId)

        // Switch back to A -> A restores deducted coins, orb_teal owned, and orb_teal equipped!
        assertTrue(backend.signInOrLinkWithGoogle("tok_switch_a", confirmSwitch = true).isSuccess)
        assertEquals(300 - cost, world.walletsByUid[profA.uid]!!.coins)
        assertEquals(300 - cost, db.profileDao().get()!!.coins)
        assertTrue("orb_teal" in world.walletsByUid[profA.uid]!!.ownedSkinIds)
        assertTrue("orb_teal" in db.unlockDao().getIds())
        assertEquals("orb_teal", world.walletsByUid[profA.uid]!!.equippedOrbId)
        assertEquals("orb_teal", db.profileDao().get()!!.equippedOrbId)
    }

    @Test
    fun `migration 5 to 6 preserves wallet tables and adds wallet_pending_cosmetics`() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_migration_5_6.db"
        diskDbNames.add(dbName)
        TwinDatabase.deleteDatabaseFiles(ctx, dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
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
                            "CREATE TABLE IF NOT EXISTS `challenge_stats` (`id` INTEGER NOT NULL, `wins` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `wallet_sync` (`id` INTEGER NOT NULL, `deviceId` TEXT NOT NULL, `ownerUid` TEXT NOT NULL, `pendingCoinDelta` INTEGER NOT NULL, `lastSyncedSeq` INTEGER NOT NULL, `equippedDirty` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `wallet_pending_batches` (`uid` TEXT NOT NULL, `deviceId` TEXT NOT NULL, `seq` INTEGER NOT NULL, `delta` INTEGER NOT NULL, PRIMARY KEY(`uid`, `seq`))"
                        )
                        db.execSQL("INSERT INTO `profile` VALUES(1, 250, 60, 120, 10, 5, 12, 90000, 'orb_teal')")
                        db.execSQL("INSERT INTO `unlocks` VALUES('orb_classic', 1000)")
                        db.execSQL("INSERT INTO `unlocks` VALUES('orb_teal', 2000)")
                        db.execSQL("INSERT INTO `wallet_sync` VALUES(1, 'dev_abc', 'uid_1', 25, 2, 1)")
                        db.execSQL("INSERT INTO `wallet_pending_batches` VALUES('uid_1', 'dev_abc', 2, -150)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(ctx, TwinDatabase::class.java, dbName)
            .addMigrations(TwinDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        openDbs.add(migrated)

        assertEquals(250, migrated.profileDao().get()!!.coins)
        assertEquals("orb_teal", migrated.profileDao().get()!!.equippedOrbId)
        assertEquals(setOf("orb_classic", "orb_teal"), migrated.unlockDao().getIds().toSet())
        val ws = migrated.walletSyncDao().get()!!
        assertEquals("dev_abc", ws.deviceId)
        assertEquals("uid_1", ws.ownerUid)
        assertEquals(25L, ws.pendingCoinDelta)
        assertEquals(2L, ws.lastSyncedSeq)
        assertTrue(ws.equippedDirty)
        val batch = migrated.walletPendingBatchDao().getOldest("uid_1")!!
        assertEquals(-150L, batch.delta)

        assertEquals(null, migrated.walletPendingCosmeticsDao().get("uid_1"))
        migrated.walletPendingCosmeticsDao().upsert(
            com.example.twin.data.db.WalletPendingCosmeticsEntity(
                uid = "uid_1",
                ownedSkinIdsCsv = "orb_teal",
                equippedOrbId = "orb_teal",
                equippedDirty = true
            )
        )
        assertEquals("orb_teal", migrated.walletPendingCosmeticsDao().get("uid_1")!!.equippedOrbId)
    }
}
