# Architecture

```
UI (Jetpack Compose + StateFlow ViewModel)
   │  reads RenderSnapshot in Canvas draw phase only (zero per-frame recomposition)
   ▼
Platform (AudioEngine PCM, Haptics, Share FileProvider, TrustedClock, Ads/Billing/Games Fakes)
   │
   ▼
Domain (Pure Kotlin Use Cases: ComputeCoins, AchievementEvaluator, MissionGenerator, DailySchedule)
   │
   ├──► Data (Room TwinDatabase v1 + DataStore SettingsStore)
   └──► Engine (Pure Kotlin, zero Android imports: 120 Hz fixed-step Engine, Rng, FairnessGenerator)
```

## Key Design Decisions
- **Determinism (D01, D02)**: `mulberry32` (`Rng.kt`) + 120 Hz fixed timestep + 30 Hz `FORMAT_V2` `GhostRecorder` + 7-character Crockford Base32 `SeedCode`.
- **Fairness (D03)**: `FairnessGenerator` rejects consecutive swings exceeding `maxSlewUPerSec` (6 redraws, then clamp).
- **Zero-Allocation Hot Loop (D07)**: Preallocated `BarPool(16)`, `TrailBuffer(24)`, `ParticlePool(64)`, and `RenderSnapshot`.
- **Fail-Soft Integrations**: `AppContainer` wires interfaces with offline-safe Fakes until Play Console SDKs & IDs are configured.
