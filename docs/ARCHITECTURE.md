# Architecture — Twin

```
UI (Jetpack Compose + GameViewModel + TwinNavHost)
   │  reads RenderSnapshot inside Canvas draw phase (zero per-frame allocations)
   ▼
Platform
   ├── AudioEngine (PCM synth SFX + looping multi-voice music) & HapticsManager
   ├── AdsAndConsent (Google AdMob 25.5.0 + 13+ RequestConfiguration + UMP + AdPolicy)
   ├── PlayGamesManager (Play Games Services v2 22.1.0, offline score queue, 60s cache)
   ├── BillingManager (Play Billing KTX 9.1.0: ad_free_monthly & ad_free_lifetime)
   └── CrashReporter (NoOpCrashReporter by default; optional Crashlytics wiring in docs/real_impl/)
   ▼
Domain (Pure Kotlin: ComputeCoins, DeathHintEngine, CosmeticCatalog, GameSettings, PlayerProfile)
   │
   ├──► Data (Room TwinDatabase v3 [runs, profile, unlocks, entitlements] + DataStore SettingsStore)
   └──► Engine (Pure Kotlin, zero Android imports: 120 Hz fixed-step Engine, Rng, FairnessGenerator)
```

---

## Data Persistence & Safety Rules

### 1. Local-Only Player Progress
- **Coins, unlocked/equipped orb skins, recent runs, best score, and lifetime stats are local-only on this device.** There is no custom cloud sync for coins or cosmetics.
- Uninstalling Twin or choosing **Settings -> Reset Local Progress** erases local coins, unlocked skins, run history, and stats.
- Ad-Free entitlements (`ad_free_monthly` and `ad_free_lifetime`) are backed by Google Play Billing (`queryPurchasesAsync`) and automatically restored on the same Google account.

### 2. Room Schema Migration Rule (Mandatory for All Future Releases)
- `TwinDatabase` (`version = 3`, `exportSchema = true`) stores `runs`, `profile`, `unlocks`, and `entitlements` in `twin.db` (`app/schemas/` tracks exported JSON schemas).
- **Rule:** Every future `TwinDatabase` schema bump (`N -> N + 1`) **MUST** ship with an explicit `Migration(N, N + 1)` registered in `TwinDatabase.create(...)` **and** a passing Robolectric migration test in `TwinMigrationAndRecoveryTest` (seeding schema `N` and verifying preserved rows at `N + 1`).
- `.fallbackToDestructiveMigration(dropAllTables = true)` is restricted strictly to `BuildConfig.DEBUG`. Release builds omit destructive fallback and wrap database opening with `RecoveringOpenHelperFactory` so an unexpected schema or SQLite corruption error on startup logs a non-fatal report via `CrashReporter` and cleanly recreates `twin.db` without crash-looping.

### 3. Single-Source Configuration (`gradle.properties`)
- `TWIN_APPLICATION_ID`, `TWIN_PRIVACY_POLICY_URL`, `TWIN_ADMOB_APP_ID`, `TWIN_AD_BANNER_ID`, `TWIN_AD_INTERSTITIAL_ID`, `TWIN_AD_REWARDED_ID`, `TWIN_GAME_SERVICES_PROJECT_ID`, and `TWIN_LEADERBOARD_ID` are read from `gradle.properties` and enforced by `:app:checkReleaseIds`.
