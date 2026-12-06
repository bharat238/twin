# Architecture — Twin v2

```
UI (Jetpack Compose + GameViewModel + TwinNavHost)
   │  reads RenderSnapshot inside Canvas draw phase (zero per-frame allocations)
   ▼
Platform
   ├── AudioEngine (PCM synth SFX + looping multi-voice music) & HapticsManager
   ├── AdsAndConsent (Google AdMob 25.5.0 + UMP + AdPolicy)
   ├── PlayGamesManager (Play Games Services v2 22.1.0, offline score queue, 60s cache)
   └── BillingManager (Play Billing KTX 9.1.0: ad_free_monthly & ad_free_lifetime)
   ▼
Domain (Pure Kotlin: ComputeCoins, DeathHintEngine, CosmeticCatalog, GameSettings, PlayerProfile)
   │
   ├──► Data (Room TwinDatabase v3 [runs, profile, unlocks, entitlements] + DataStore SettingsStore)
   └──► Engine (Pure Kotlin, zero Android imports: 120 Hz fixed-step Engine, Rng, FairnessGenerator)
```

## Key Design Decisions
- **Single-Game Focus:** `GameRules(fairnessEnabled = true, reducedMotion)` replaces multi-mode branches, ghosts, seed codes, missions, achievements, and trails.
- **No Custom Backend (v1 Scale Safety):** Play Games Services v2 stores worldwide rankings, AdMob serves ads (consent-gated via UMP), and Play Billing handles purchases (`ad_free_monthly`, `ad_free_lifetime`) with 60s read/restore throttles, 5s submit cooldown, and `withTimeoutOrNull(10_000)` + `runCatching` resilience.
- **Entitlement Source of Truth:** `BillingManager.adFree: StateFlow<AdFreeState>` drives UI, `RealAdsManager`, and `GameViewModel`. `RealBillingManager` grants/acknowledges only on `PurchaseState.PURCHASED`, caches to Room (`entitlements`) + DataStore, and honors a 3-day offline grace period for active monthly subscriptions (permanent offline trust for lifetime).
- **Security Note:** v1 client-side Play Billing acknowledgement + `queryPurchasesAsync` on launch and `ON_RESUME` is complete without a custom backend. Server-side token verification with Google Play Developer API + RTDN is an optional post-launch hardening step.
- **Zero-Allocation Hot Loop:** Preallocated `BarPool(16)`, `TrailBuffer(24)`, `ParticlePool(64)`, and `RenderSnapshot` in `Engine.kt`.
