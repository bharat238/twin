# Test Plan & Release Checklist

## Automated Tests (`gradle :app:testDebugUnitTest`)
- `RngTest`: mulberry32 golden sequences for seeds `1`, `42`, `123456789`.
- `ParityTest`: `ReferencePrototypeStepper` (1/60s variable dt) vs fixed 120 Hz `Engine` on scripted inputs.
- `SimulationRulesTest`, `GhostCodecTest`, `SeedCodeTest`: Difficulty curves, no tunnelling (56..112), 10,000-run fairness slew check, D05 death score freeze, determinism, ghost v2 codec/timing, 7-character 32-bit SeedCode round-trip.
- `SystemsAndDomainTest`: Sync transitions, Zone loop, 3-day casual economy simulation, 600-coin daily cap, 7-char SeedCode round-trip, Daily streak grace token, Missions, Achievements, WCAG 4.5:1 palette contrast.
- `TwinDatabaseTest`: Robolectric Room atomic `applyRunSummary` & idempotency.
- `TwinUiSmokeTest`: Robolectric Compose launch smoke test.

## Manual Pre-Release Matrix (VERIFY on real hardware)
- Small phone (360dp), tall 20:9 phone, foldable, tablet.
- API 24, 29, 36; Dark mode; Font scale 200%; TalkBack navigation.
- Interrupts: incoming call, screen lock, split-screen, airplane mode, revoked consent.
- Play Console: Data Safety, Content Rating, internal -> closed -> staged production rollout (10-20%).
