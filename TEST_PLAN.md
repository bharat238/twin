# Test Plan — Twin v2

## Automated JVM & Robolectric Suite (`gradle :app:testDebugUnitTest --console=plain`)
42 tests across 20 test classes (`0` failed, `0` skipped):
- **Engine & Fairness (`15` tests):**
  - `RngTest` (`3`): mulberry32 deterministic golden vectors.
  - `ParityTest` (`3`): variable frame step parity vs fixed 120 Hz `Engine`.
  - `SimulationRulesTest` (`5`): curve formulas, no tunnelling, 10,000-step fairness slew check, death score freeze, determinism.
  - `BalanceBotTest` (`2`): 100-seed `FAIR` (`0/100` deaths, `minScore120s=247`) and `HUMAN` (`100/100` deaths, `p10=90, median=105, p90=119`).
  - `EngineInvulnTest` (`1`): invulnerability frame safety after Continue.
  - `PhaseStateFuzzTest` (`1`): 1,000 randomized Pause/Resume/Die/Continue/Restart state transitions.
- **Data & Economy (`8` tests):**
  - `TwinDatabaseTest` (`3`): Room atomic `applyRunSummary`, idempotency, skin purchases.
  - `ContinueDeltaTest` (`1`): continuation delta coin credit.
  - `SystemsAndDomainTest` (`4`): Sync transitions, Zone loop, `ComputeCoins` quadratic formula & continuation delta, WCAG 4.5:1 palette contrast.
- **Platform: Ads, Leaderboard & Billing (`11` tests):**
  - `AdPolicyTest` (`3`): all 7 interstitial suppression rules + Continue score floor (`>= 8`).
  - `PlayGamesAndLeaderboardTest` (`3`): score plausibility, offline queue + sign-in flush, signed-out fallback.
  - `EntitlementAndBillingTest` (`5`): `PENDING` non-unlock, `PURCHASED` monthly -> lifetime upgrade + idempotent acknowledgement, refund revocation, 3-day monthly offline grace vs permanent lifetime offline grace, ad-free & post-Premium-exit interstitial suppression.
- **Audio & Compose UI (`8` tests):**
  - `MusicComposerTest` (`1`): multi-voice PCM music synthesizer output check.
  - `TwinUiSmokeTest` (`1`): first-launch UMP/How-To 3-card walkthrough + Menu -> Play -> Ready.
  - `TwinUiPlayabilityTest` (`1`): touch-to-start, active simulation, Pause/Resume countdown, Game Over -> Play Again.
  - `SkinsGridAndEconomyTest` (`1`): locked shortfall banner + automatic coin earn + atomic buy & equip.
  - `CompactQualifierUiTest` (`1`): `w320dp-h480dp` compact screen scrollable overlays.
  - `PremiumUiTest` (`1`): `PremiumScreen` Monthly & Lifetime prices, Play subscription disclosure, Lifetime purchase celebration, Menu chip removal.
  - `ExampleUnitTest` (`1`), `ExampleRobolectricTest` (`1`).

## Manual Device Verification Matrix (Release Sign-off)
- Real Play Internal Testing track with upload keystore + Play App Signing SHA-1 linked in Play Games Services.
- Verify live AdMob banner/interstitial/rewarded IDs, EEA/UK UMP privacy form, and Play Billing license-tester purchase/cancel/restore/refund flows.
- Test offline airplane mode, two separate Google Play Games accounts on World Ranking, and TalkBack accessibility traversal.
